package app.tcgcollectiontracker.domain.scan

import app.tcgcollectiontracker.domain.game.CardRecognizerHints
import app.tcgcollectiontracker.domain.model.Card
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * How alike a scanned card looks to each of a few printings, as a whole: what tells apart
 * reprints that share their illustration (frame, border, set symbol, layout). Swappable: a
 * hand-made comparison of regions, an image model, or both.
 */
interface PrintingSimilarity {
    /**
     * Higher is closer (0..1), by printing id. Printings that could not be compared are left out.
     * [hints] say where things are on this game's cards.
     */
    suspend fun similarity(scan: ScanImage, hints: CardRecognizerHints, printings: List<Card>): Map<String, Double>
}

/**
 * A card picture summarised region by region, for comparing a scan with catalog images. Colours
 * are relative to the card's own average and spread, so a photo's white balance and exposure
 * matter less than what is printed.
 */
class CardSignature(
    /** The whole card as a [GRID_W] × [GRID_H] colour grid: frame colour, border, text box, layout. */
    val layout: FloatArray,
    /** Gradients of the whole card (256 bits): where the frame's lines and boxes are. */
    val shape: LongArray,
    /** The set symbol area as a small colour grid (the symbol's shape and its rarity colour). */
    val symbol: FloatArray,
) {
    /** Distances per region: 0 is identical, about 1 is unrelated. */
    data class Distances(val layout: Double, val shape: Double, val symbol: Double)

    fun distances(o: CardSignature) = Distances(
        layout = meanAbs(layout, o.layout) / LAYOUT_SCALE,
        shape = o.shape.indices.sumOf { java.lang.Long.bitCount(shape[it] xor o.shape[it]) } / 128.0,
        symbol = meanAbs(symbol, o.symbol) / LAYOUT_SCALE,
    )

    companion object {
        const val GRID_W = 12
        const val GRID_H = 17
        private const val LAYOUT_SCALE = 1.2

        fun of(card: ScanImage, hints: CardRecognizerHints): CardSignature {
            val norm = Normalizer(card.rgb(24, 34))
            return CardSignature(
                layout = norm.grid(card.rgb(GRID_W, GRID_H)),
                shape = wideDHash(card.gray(17, 16)),
                symbol = hints.setSymbolRegion?.let { norm.grid(card.crop(it).rgb(8, 4)) } ?: FloatArray(96),
            )
        }

        /** dHash of a 17 × 16 thumbnail: 256 bits in four longs. */
        fun wideDHash(g: GrayImage): LongArray {
            require(g.width == 17 && g.height == 16)
            val out = LongArray(4)
            for (y in 0 until 16) for (x in 0 until 16) {
                val bit = y * 16 + x
                if (g[x, y] < g[x + 1, y]) out[bit / 64] = out[bit / 64] or (1L shl (bit % 64))
            }
            return out
        }

        private fun meanAbs(a: FloatArray, b: FloatArray): Double {
            var s = 0.0
            for (i in a.indices) s += abs(a[i] - b[i])
            return s / a.size
        }
    }

    /** Per-channel mean and spread of a card picture, to express its colours relative to them. */
    private class Normalizer(img: RgbImage) {
        private val m = FloatArray(3); private val sd = FloatArray(3)
        init {
            listOf(img.r, img.g, img.b).forEachIndexed { c, ch ->
                val mean = ch.average().toFloat()
                m[c] = mean
                sd[c] = sqrt(ch.map { (it - mean) * (it - mean) }.average().toFloat()).coerceAtLeast(0.05f)
            }
        }
        fun r(v: Float) = (v - m[0]) / sd[0]
        fun g(v: Float) = (v - m[1]) / sd[1]
        fun b(v: Float) = (v - m[2]) / sd[2]
        fun grid(img: RgbImage) = FloatArray(img.r.size * 3) { i ->
            val p = i / 3
            when (i % 3) { 0 -> r(img.r[p]); 1 -> g(img.g[p]); else -> b(img.b[p]) }
        }
    }
}

/**
 * [PrintingSimilarity] that compares the scanned card with each printing's catalog image region
 * by region ([CardSignature]). Catalog signatures are kept in memory by printing.
 */
class WholeCardSimilarity(
    private val images: CardImageSource,
    private val weights: Weights = Weights(),
    private val parallel: Int = 4,
    private val cacheSize: Int = 300,
) : PrintingSimilarity {
    /**
     * How much each region counts; they add up to 1. Tuned on photo-like scans of 433 printings
     * (5 cards with many reprints): the overall colour layout carries most of it, the set symbol
     * area and the frame's lines settle close calls. Border colour and the info line area were
     * measured too and added nothing beyond the layout (the info line is read as text anyway).
     */
    data class Weights(val layout: Double = 0.756, val shape: Double = 0.122, val symbol: Double = 0.122)

    private val cache = object : LinkedHashMap<String, CardSignature>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CardSignature>?) = size > cacheSize
    }
    private val lock = Mutex()

    override suspend fun similarity(scan: ScanImage, hints: CardRecognizerHints, printings: List<Card>): Map<String, Double> {
        val mine = CardSignature.of(scan, hints)
        return signatures(printings, hints).mapValues { (_, theirs) -> score(mine.distances(theirs)) }
    }

    fun score(d: CardSignature.Distances): Double = 1.0 - (
        weights.layout * d.layout.coerceAtMost(1.0) + weights.shape * d.shape.coerceAtMost(1.0) +
            weights.symbol * d.symbol.coerceAtMost(1.0)
        )

    /** Catalog signatures of [printings] (downloading their images as needed), by printing id. */
    suspend fun signatures(printings: List<Card>, hints: CardRecognizerHints): Map<String, CardSignature> {
        val gate = Semaphore(parallel)
        return coroutineScope {
            printings.distinctBy { it.printingId }.map { card ->
                async {
                    lock.withLock { cache[card.printingId] }?.let { return@async card.printingId to it }
                    val url = card.images.normal ?: return@async null
                    val sig = gate.withPermit { runCatching { images.load(url)?.let { CardSignature.of(it, hints) } }.getOrNull() }
                        ?: return@async null
                    lock.withLock { cache[card.printingId] = sig }
                    card.printingId to sig
                }
            }.awaitAll().filterNotNull().toMap()
        }
    }
}
