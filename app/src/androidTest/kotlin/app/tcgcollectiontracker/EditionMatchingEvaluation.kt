package app.tcgcollectiontracker

import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.tcgcollectiontracker.domain.model.CardImages
import app.tcgcollectiontracker.domain.model.CardSnapshot
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.scan.CardImageSource
import app.tcgcollectiontracker.domain.scan.HashArtMatcher
import app.tcgcollectiontracker.domain.scan.RecognitionResult
import app.tcgcollectiontracker.domain.scan.ScanCandidate
import app.tcgcollectiontracker.domain.scan.WholeCardSimilarity
import app.tcgcollectiontracker.feature.scan.BitmapScanImage
import app.tcgcollectiontracker.feature.scan.EmbeddingSimilarity
import app.tcgcollectiontracker.feature.scan.IntBox
import app.tcgcollectiontracker.feature.scan.ScanBitmaps
import app.tcgcollectiontracker.game.mtg.MtgRecognizerHints
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end check of edition matching as the app does it (straighten, art, whole-card looks,
 * image model, review rule) on the edition test set, with the name read and the info line not:
 * every printing of the card is a candidate with the same text score. Same set-up as
 * [EmbeddingEvaluation] (also needs cands/<id>_art.jpg). Logs the accuracy and timings, and writes
 * eval/matching.csv.
 */
@RunWith(AndroidJUnit4::class)
class EditionMatchingEvaluation {
    @Test fun matchTestSet(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.filesDir, "eval")
        assumeTrue("no test set in $dir", File(dir, "printings.json").exists())
        val cards = JSONArray(File(dir, "printings.json").readText()).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .filter { File(dir, "scans/${it.getString("id")}.jpg").exists() && File(dir, "cands/${it.getString("id")}_art.jpg").exists() }
            .map {
                val id = it.getString("id")
                CardSnapshot(
                    GameId.MTG, id, it.getString("name"), setCode = it.getString("set"), setName = it.getString("set"),
                    collectorNumber = it.getString("num"),
                    images = CardImages(normal = "cands/${id}_normal.jpg", artCrop = "cands/${id}_art.jpg", artId = it.getString("ill")),
                )
            }
        val images = CardImageSource { path -> BitmapFactory.decodeFile(File(dir, path).path)?.let(::BitmapScanImage) }
        // -e looks all (default) | whole | model | none: which comparisons to use, to measure each one's part.
        val which = InstrumentationRegistry.getArguments().getString("looks") ?: "all"
        val looks = listOfNotNull(
            HashArtMatcher.Look(WholeCardSimilarity(images), 0.82).takeIf { which == "all" || which == "whole" },
            HashArtMatcher.Look(EmbeddingSimilarity(context, images), 0.13).takeIf { which == "all" || which == "model" },
        )
        val matcher = HashArtMatcher(images, looks = looks, artShare = 0.05)
        val ill = cards.groupingBy { it.images.artId }.eachCount()
        val out = StringBuilder("scan,best,correct,sameArt,needsReview,ms\n")
        val times = ArrayList<Long>()
        var correct = 0; var sharedCorrect = 0; var shared = 0; var flagged = 0; var wrongFlagged = 0; var wrong = 0
        for (card in cards) {
            val shot = BitmapFactory.decodeFile(File(dir, "scans/${card.printingId}.jpg").path)
            val m = 0.12f / 1.24f
            val inner = IntBox((shot.width * m).toInt(), (shot.height * m).toInt(), (shot.width * (1 - m)).toInt(), (shot.height * (1 - m)).toInt())
            val t0 = SystemClock.elapsedRealtime()
            val scan = BitmapScanImage(ScanBitmaps.straighten(shot, inner))
            val candidates = cards.filter { it.name == card.name }.map { ScanCandidate(it, 0.45) }
            val r = matcher.rerank(scan, MtgRecognizerHints, RecognitionResult(card.name, null, candidates, needsReview = true))
            val ms = SystemClock.elapsedRealtime() - t0
            times += ms
            val best = r.best!!.card
            val ok = best.printingId == card.printingId
            val isShared = (ill[card.images.artId] ?: 0) > 1
            if (ok) correct++
            if (isShared) { shared++; if (ok) sharedCorrect++ }
            if (r.needsReview) flagged++
            if (!ok) { wrong++; if (r.needsReview) wrongFlagged++ }
            out.append("${card.printingId},${best.printingId},$ok,${best.images.artId == card.images.artId},${r.needsReview},$ms\n")
        }
        File(dir, "matching.csv").writeText(out.toString())
        times.sort()
        Log.i(
            "EditionMatching",
            "looks=$which scans ${cards.size}: exact $correct (${100 * correct / cards.size}%), shared-art exact $sharedCorrect/$shared; " +
                "flagged for review $flagged; wrong $wrong of which flagged $wrongFlagged; " +
                "time per scan median ${times[times.size / 2]} ms, max ${times.last()} ms (first scans include loading catalog images)",
        )
    }
}
