package app.tcgcollectiontracker

import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.tcgcollectiontracker.domain.scan.CardImageSource
import app.tcgcollectiontracker.feature.scan.BitmapScanImage
import app.tcgcollectiontracker.feature.scan.EmbeddingSimilarity
import app.tcgcollectiontracker.feature.scan.IntBox
import app.tcgcollectiontracker.feature.scan.ScanBitmaps
import com.google.mediapipe.tasks.vision.imageembedder.ImageEmbedder
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Offline evaluation of the image model on the edition test set (made by the desktop
 * EditionEvaluation): only runs when the set has been copied to the app's files folder, eval/
 * (printings.json, scans/, cands/), e.g. pushed to /data/local/tmp/eval, then
 * `adb shell run-as app.tcgcollectiontracker cp -r /data/local/tmp/eval files/`. Straightens each scan the way the app does, then
 * writes the cosine similarity of the scan to every printing of the same card to eval/embedding.csv.
 */
@RunWith(AndroidJUnit4::class)
class EmbeddingEvaluation {
    @Test fun embedTestSet(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.filesDir, "eval")
        assumeTrue("no test set in $dir", File(dir, "printings.json").exists())
        val printings = JSONArray(File(dir, "printings.json").readText()).let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map { Triple(it.getString("id"), it.getString("name"), it.getString("set")) }
        }.filter { File(dir, "scans/${it.first}.jpg").exists() && File(dir, "cands/${it.first}_normal.jpg").exists() }
        val sim = EmbeddingSimilarity(context, CardImageSource { null })
        val times = ArrayList<Long>()
        val catalog = printings.associate { (id, _, _) ->
            val img = BitmapScanImage(BitmapFactory.decodeFile(File(dir, "cands/${id}_normal.jpg").path))
            val t = SystemClock.elapsedRealtime()
            val e = checkNotNull(sim.embed(img)) { "embedding failed for $id" }
            times += SystemClock.elapsedRealtime() - t
            id to e
        }
        val out = StringBuilder("scan,cand,cos\n")
        var straightenMs = 0L
        for ((id, name, _) in printings) {
            val shot = BitmapFactory.decodeFile(File(dir, "scans/$id.jpg").path)
            // The app's single-card shot: the guide plus 12% of it on every side.
            val m = 0.12f / 1.24f
            val inner = IntBox((shot.width * m).toInt(), (shot.height * m).toInt(), (shot.width * (1 - m)).toInt(), (shot.height * (1 - m)).toInt())
            val t0 = SystemClock.elapsedRealtime()
            val card = ScanBitmaps.straighten(shot, inner)
            straightenMs += SystemClock.elapsedRealtime() - t0
            val mine = checkNotNull(sim.embed(BitmapScanImage(card)))
            for ((cid, cname, _) in printings) if (cname == name) {
                out.append("$id,$cid,${"%.5f".format(ImageEmbedder.cosineSimilarity(mine, catalog.getValue(cid)))}\n")
            }
        }
        File(dir, "embedding.csv").writeText(out.toString())
        times.sort()
        Log.i("EmbeddingEvaluation", "embedded ${times.size} images; median ${times[times.size / 2]} ms, max ${times.last()} ms; straighten ${straightenMs / printings.size} ms per scan")
    }
}
