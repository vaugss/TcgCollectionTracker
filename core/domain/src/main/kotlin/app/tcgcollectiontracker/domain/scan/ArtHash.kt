package app.tcgcollectiontracker.domain.scan

import app.tcgcollectiontracker.domain.game.CardRecognizerHints
import kotlin.math.PI
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.cos

/**
 * 64-bit perceptual fingerprints of an image: a difference hash (dHash, gradients of a 9×8
 * thumbnail) and a DCT hash (pHash, low frequencies of a 32×32 thumbnail). Both ignore
 * brightness, contrast and size changes, so a phone photo of a card's art lands close to the
 * catalog's art image, while a different illustration lands far away.
 */
data class ArtHash(val d: Long, val p: Long) {
    /** 0 (same picture) .. 64 (opposite): the mean of the two hashes' bit differences. */
    fun distance(other: ArtHash): Int =
        (java.lang.Long.bitCount(d xor other.d) + java.lang.Long.bitCount(p xor other.p) + 1) / 2

    companion object {
        fun of(image: ScanImage): ArtHash = ArtHash(dHash(image.gray(9, 8)), pHash(image.gray(32, 32)))

        fun dHash(g: GrayImage): Long {
            require(g.width == 9 && g.height == 8)
            var bits = 0L
            for (y in 0 until 8) for (x in 0 until 8) {
                bits = (bits shl 1) or (if (g[x, y] < g[x + 1, y]) 1L else 0L)
            }
            return bits
        }

        private val cosTable = Array(8) { u -> DoubleArray(32) { x -> cos((2 * x + 1) * u * PI / 64) } }

        fun pHash(g: GrayImage): Long {
            require(g.width == 32 && g.height == 32)
            // 2-D DCT-II, keeping only the 8×8 lowest frequencies.
            val rows = Array(32) { y -> DoubleArray(8) { u -> (0 until 32).sumOf { x -> g[x, y] * cosTable[u][x] } } }
            val coeffs = DoubleArray(64)
            for (v in 0 until 8) for (u in 0 until 8) {
                coeffs[v * 8 + u] = (0 until 32).sumOf { y -> rows[y][u] * cosTable[v][y] }
            }
            // The DC term is just mean brightness: leave it out of the median.
            val median = coeffs.drop(1).sorted().let { (it[31] + it[32]) / 2 }
            var bits = 0L
            for (i in 0 until 64) bits = (bits shl 1) or (if (i > 0 && coeffs[i] > median) 1L else 0L)
            return bits
        }
    }
}

/** Loads a printing's image (its art or the whole card) by URL: downloaded once, then from a cache. */
fun interface CardImageSource {
    suspend fun load(url: String): ScanImage?
}

/**
 * [ArtMatcher] that hashes the art region of the scan and of the candidates' art images, and
 * blends how close the art is into each candidate's confidence. Printings that share an
 * illustration are downloaded and compared once.
 *
 * With [looks], the likeliest printings are then also compared as whole cards (frame, set symbol,
 * layout; an image model): that is what tells apart reprints that share their art. The picture
 * score is then the art's share plus each look's share, and when the name was read but not the
 * set and number, only a close call between the top two printings asks for a check.
 */
class HashArtMatcher(
    private val images: CardImageSource,
    private val looks: List<Look> = emptyList(),
    /** The art's share of the picture score when [looks] are used; the looks' weights make up the rest. */
    private val artShare: Double = 0.05,
    /**
     * How many different illustrations (best candidates by text first) get compared. With only the
     * name read, all of a card's illustrations are equally likely (Sol Ring has 72).
     */
    private val maxArts: Int = 80,
    /** How many printings (best by text and art) get compared as whole cards (Sol Ring's most common art has 41). */
    private val maxPrintings: Int = 44,
    private val parallel: Int = 4,
) : ArtMatcher {
    override suspend fun rerank(image: ScanImage, hints: CardRecognizerHints, result: RecognitionResult): RecognitionResult {
        val region = hints.artRegion ?: return result
        if (result.candidates.isEmpty()) return result
        // Name, set and number all read and no other printing ties: pictures would not change
        // the pick (see needsReview below), so none are downloaded.
        val (first, runnerUp) = result.candidates.let { it[0] to it.getOrNull(1) }
        if (first.textScore >= CardRecognizer.EXACT_TEXT && (runnerUp == null || runnerUp.textScore < first.textScore - 0.001)) {
            return result.copy(needsReview = false)
        }
        val scans = scanHashes(image, region)
        // The art image where the source has one (Scryfall); else the small card image, cropped
        // where the game prints its art, as the scan is.
        val arts = result.candidates
            .mapNotNull { c ->
                c.card.images.artCrop?.let { url -> Triple(artKey(c), url, false) }
                    ?: c.card.images.small?.let { url -> Triple(artKey(c), url, true) }
            }
            .distinctBy { it.first }
            .take(maxArts)
        val gate = Semaphore(parallel)
        val distances: Map<String, Int> = coroutineScope {
            arts.map { (key, url, wholeCard) ->
                async {
                    gate.withPermit {
                        runCatching { images.load(url)?.let { if (wholeCard) scanHashes(it, region) else variants(it) } }.getOrNull()
                    }?.let { hashes -> key to distance(scans, hashes) }
                }
            }.awaitAll().filterNotNull().toMap()
        }
        val byArt = result.candidates.map { c ->
            val d = distances[artKey(c)]
            // Candidates that were not compared get an in-between art score.
            c.copy(artDistance = d, confidence = blend(c.textScore, d ?: NEUTRAL_DISTANCE))
        }.sortedByDescending { it.confidence }
        val top = byArt.take(maxPrintings).map { it.card }
        val scores = looks.mapNotNull { look ->
            runCatching { look.similarity.similarity(image, hints, top) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { look to it }
        }
        val ranked = if (scores.isEmpty()) byArt else {
            val compared = top.map { it.printingId }.toSet()
            val weight = artShare + scores.sumOf { it.first.weight }
            byArt.map { c ->
                val art = artScore(c.artDistance ?: NEUTRAL_DISTANCE)
                val visual = if (c.card.printingId in compared) {
                    // A printing one look could not compare gets that look's lowest score.
                    (artShare * art + scores.sumOf { (look, s) -> look.weight * (s[c.card.printingId] ?: s.values.min()) }) / weight
                } else {
                    // Printings outside the compared few rank below them.
                    art - UNCOMPARED_PENALTY
                }
                val lookScore = scores.sumOf { (look, s) -> look.weight * (s[c.card.printingId] ?: 0.0) } / (weight - artShare)
                c.copy(lookScore = lookScore.takeIf { c.card.printingId in compared }, confidence = TEXT_WEIGHT * c.textScore + ART_WEIGHT * visual)
            }.sortedByDescending { it.confidence }
        }
        val best = ranked.first()
        val second = ranked.getOrNull(1)
        val needsReview = when {
            // Name, set and number all read: that settles it, even when the photo's art crop is off
            // (a card sitting loose in a binder pocket, say). Only a real tie (the same set and
            // number in two languages, with no language read) needs a check.
            best.textScore >= CardRecognizer.EXACT_TEXT -> second != null && second.textScore >= best.textScore - 0.001
            // The art has to agree in any case.
            best.artDistance == null || best.artDistance > MAX_DISTANCE -> true
            // Compared as whole cards: the name has to be right, and the runner-up clearly behind.
            best.lookScore != null ->
                best.textScore < NAME_READ || (second != null && best.confidence - second.confidence < LOOK_MARGIN)
            else -> CardRecognizer.needsReview(ranked)
        }
        return result.copy(candidates = ranked, needsReview = needsReview)
    }

    /**
     * The card frame shows only part of the illustration, and which part depends on the frame
     * (planeswalkers and sagas show more, some showcase frames less): hash a few likely crops of
     * the printing's art and keep the closest.
     */
    private fun variants(art: ScanImage): List<ArtHash> = artHashes(art)

    /** A whole-card comparison and how much it counts. */
    data class Look(val similarity: PrintingSimilarity, val weight: Double)

    private fun artKey(c: ScanCandidate) = c.card.images.artId ?: c.card.images.artCrop ?: c.card.printingId

    companion object {
        /** Above this many differing bits (of 64) the art is probably not the same picture. */
        const val MAX_DISTANCE = 18
        private const val NEUTRAL_DISTANCE = 16
        private const val TEXT_WEIGHT = 0.6
        private const val ART_WEIGHT = 0.4
        private const val UNCOMPARED_PENALTY = 0.3
        /** Text score of a well-read name with no set or number (name similarity about 0.9 or better). */
        private const val NAME_READ = 0.4
        /**
         * Below this confidence gap the top two printings are a close call. In picture-score terms
         * 0.01: on the test set this flags 31% of scans, catches 93% of the wrong picks, and
         * the picks it lets through are right 98.7% of the time.
         */
        private const val LOOK_MARGIN = ART_WEIGHT * 0.01
        private val ART_CROPS = listOf(
            CardRecognizerHints.Region(0f, 0f, 1f, 1f),
            CardRecognizerHints.Region(0f, 0f, 1f, 0.8f),
            CardRecognizerHints.Region(0f, 0f, 1f, 0.62f),
            CardRecognizerHints.Region(0.06f, 0.06f, 0.94f, 0.94f),
        )

        /** Hashes of the scan's art: the art box, and a shorter crop for frames whose art ends higher (planeswalkers, sagas). */
        fun scanHashes(image: ScanImage, region: CardRecognizerHints.Region): List<ArtHash> {
            val shorter = region.copy(bottom = region.top + (region.bottom - region.top) * 0.85f)
            return listOf(region, shorter).map { ArtHash.of(image.crop(it)) }
        }

        /** Hashes of a few likely crops of a printing's art image. */
        fun artHashes(art: ScanImage): List<ArtHash> = ART_CROPS.map { ArtHash.of(art.crop(it)) }

        /** The closest pair: how far the scan's art is from the printing's art. */
        fun distance(scan: List<ArtHash>, art: List<ArtHash>): Int = scan.minOf { s -> art.minOf(s::distance) }

        fun artScore(distance: Int) = (1.0 - distance / 32.0).coerceIn(0.0, 1.0)
        fun blend(text: Double, distance: Int) = TEXT_WEIGHT * text + ART_WEIGHT * artScore(distance)
    }
}
