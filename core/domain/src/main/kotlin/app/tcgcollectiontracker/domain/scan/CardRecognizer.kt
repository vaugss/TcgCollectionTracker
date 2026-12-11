package app.tcgcollectiontracker.domain.scan

import app.tcgcollectiontracker.domain.card.CardDataSource
import app.tcgcollectiontracker.domain.game.CardRecognizerHints
import app.tcgcollectiontracker.domain.game.CardRecognizerHints.InfoLine
import app.tcgcollectiontracker.domain.game.CardRecognizerHints.Region
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.Lang

/** A printing the scan may show, with how sure the recognizer is (0..1). */
data class ScanCandidate(
    val card: Card,
    val textScore: Double,
    /** Hamming distance between the scan's art and this printing's art (0..64), if compared. */
    val artDistance: Int? = null,
    /** How alike the whole card looks to this printing (0..1), if compared. */
    val lookScore: Double? = null,
    val confidence: Double = textScore,
)

data class RecognitionResult(
    /** The card name as read from the scan, if any. */
    val readName: String?,
    val readInfo: InfoLine?,
    /** Best first. */
    val candidates: List<ScanCandidate>,
    /** The best match is uncertain: the user should check it. */
    val needsReview: Boolean,
    /** Nothing that looks like a card (an empty binder pocket, for example). */
    val looksEmpty: Boolean = false,
    /** Every line of text read, for diagnostics. */
    val text: List<String> = emptyList(),
) {
    val best: ScanCandidate? get() = candidates.firstOrNull()
}

/**
 * Turns a card scan into ranked candidate printings: reads the name and the info line (set code,
 * collector number, language) where the game prints them, looks those up in the game's card
 * database, and scores each printing against what was read. [ArtMatcher] can then re-rank by art.
 */
class CardRecognizer(
    private val hints: CardRecognizerHints,
    private val source: CardDataSource,
    private val reader: CardTextReader,
    private val artMatcher: ArtMatcher? = null,
    /** Enough for every printing of the most reprinted cards (Sol Ring has 135 in English). */
    private val maxCandidates: Int = 200,
) {
    suspend fun recognize(image: ScanImage): RecognitionResult {
        val lines = reader.read(image)
        var read = readText(lines)
        var sideText: List<TextLine> = emptyList()
        if (!read.nameFromNameRegion && read.letters >= MIN_LETTERS) {
            // On a card with text both ways up (flip cards: Akki Lavarunner // Tok-Tok) the reader
            // can settle on the upside-down half and miss the name: read the name band alone.
            val band = image.crop(hints.nameRegion.expand(0.02f)).upscaled(INFO_LINE_WIDTH)
            runCatching { reader.read(band) }.getOrDefault(emptyList())
                // Only text running across: a split card's sideways rule text also starts here.
                .filter { (it.box.right - it.box.left) * band.width > (it.box.bottom - it.box.top) * band.height }
                .firstNameLike()?.let { read = read.copy(name = cleanName(it), nameFromNameRegion = true) }
        }
        if (!read.nameFromNameRegion && read.letters >= MIN_LETTERS) {
            // Split cards (Rough // Tumble, Commit // Memory's other half...) print their names
            // sideways along the left edge, where an upright read finds rule text instead. Read
            // the card turned so that edge is on top: the halves' names, left to right, name it.
            sideText = runCatching { reader.read(image.turnedClockwise()) }.getOrDefault(emptyList())
            sideNames(sideText)?.let { read = read.copy(name = it) }
        }
        var infoText: String? = null
        if (read.letters >= MIN_LETTERS) {
            // The info line is the smallest print on the card: read it again, enlarged, and
            // prefer what that finds.
            val crop = image.crop(hints.infoLineRegion.expand(0.02f)).upscaled(INFO_LINE_WIDTH)
            val text = runCatching { reader.read(crop) }.getOrDefault(emptyList()).sortedBy { it.box.top }.joinToString(" ") { it.text }
            infoText = text
            hints.parseInfoLine(text)?.let { close ->
                val far = read.info
                read = read.copy(info = InfoLine(
                    setCode = close.setCode ?: far?.setCode,
                    collectorNumber = close.collectorNumber ?: far?.collectorNumber,
                    langCode = close.langCode ?: far?.langCode,
                ))
            }
        }
        if (read.letters < MIN_LETTERS) return RecognitionResult(null, null, emptyList(), needsReview = true, looksEmpty = true)

        val found = LinkedHashMap<String, Card>()
        val info = read.info?.let(::plausible)
        if (info?.setCode != null && info.collectorNumber != null) {
            val lang = info.langCode?.let(Lang::fromCode)?.takeIf { it != Lang.OTHER }
            val exact = runCatching { source.byPrinting(info.setCode, info.collectorNumber, lang) }.getOrNull()
                ?: if (lang != null) runCatching { source.byPrinting(info.setCode, info.collectorNumber, null) }.getOrNull() else null
            exact?.let { found[it.printingId] = it }
        }
        // The printing found by set and number already names the card when its name matches what
        // was read: no need for a name lookup (card sources limit those, Scryfall to 2 a second).
        val exactNamed = found.values.firstOrNull()?.takeIf { c -> read.name != null && nameScore(read.name, c) >= SAME_NAME }
        val nameHit = if (exactNamed != null) null else read.name?.let { runCatching { source.fuzzyNamed(it) }.getOrNull() }
        val name = nameHit?.name ?: found.values.firstOrNull()?.name
        if (name != null) {
            runCatching { source.printingsOf(name) }.getOrDefault(emptyList()).forEach { found.putIfAbsent(it.printingId, it) }
        }
        nameHit?.let { found.putIfAbsent(it.printingId, it) }

        val ranked = found.values
            .map { ScanCandidate(it, score(it, read)) }
            .sortedByDescending { it.textScore }
            .take(maxCandidates)
        val result = RecognitionResult(
            read.name, info, ranked, needsReview = needsReview(ranked),
            text = lines.map { it.text } + listOfNotNull(infoText?.let { "[info line] $it" }) + sideText.map { "[sideways] ${it.text}" },
        )
        return artMatcher?.rerank(image, hints, result) ?: result
    }

    internal data class Read(val name: String?, val info: InfoLine?, val letters: Int, val nameFromNameRegion: Boolean = false)

    internal fun readText(lines: List<TextLine>): Read {
        val letters = lines.sumOf { l -> l.text.count(Char::isLetter) }
        val nameRegion = hints.nameRegion.expand(0.04f)
        val inRegion = lines.filter { nameRegion.contains(it) }.firstNameLike()
        val nameLine = inRegion ?: lines.sortedBy { it.box.top }.firstNameLike()
        val infoRegion = hints.infoLineRegion.expand(0.02f)
        val infoText = lines.filter { infoRegion.contains(it) }.sortedBy { it.box.top }.joinToString(" ") { it.text }
        val info = hints.parseInfoLine(infoText)
            ?: hints.parseInfoLine(lines.filter { it.centerY > 0.85f }.joinToString(" ") { it.text })
        return Read(nameLine?.let(::cleanName), info, letters, nameFromNameRegion = inRegion != null)
    }

    /**
     * The names along the top edge of a card read turned a quarter turn clockwise, as a split
     * card's full name ("Rough // Tumble"); null when there are none.
     */
    internal fun sideNames(lines: List<TextLine>): String? = lines
        // Lines in the band along the top, not ones running down the card (rule text turned).
        .filter { it.box.top < SIDE_NAME_BAND && it.box.bottom < SIDE_NAME_BAND + 0.08f }
        .filter { cleanName(it).count(Char::isLetter) >= 3 }
        // The halves are side by side once turned: the first name in each, left half first.
        .groupBy { it.centerX >= 0.5f }.toSortedMap().values
        .map { half -> cleanName(half.minBy { it.box.top }) }
        .takeIf { it.isNotEmpty() }?.joinToString(" // ")

    private fun List<TextLine>.firstNameLike(): TextLine? =
        sortedBy { it.box.top }.firstOrNull { cleanName(it).count(Char::isLetter) >= 3 }

    /** Keeps what can be part of a card name; drops mana symbols and other OCR noise at the ends. */
    private fun cleanName(line: TextLine): String =
        line.text.replace(Regex("""[^\p{L}\p{N} ',\-]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            // A mana cost read as text ("1WU", "2 G") after the name.
            .replace(Regex("""(\s+[0-9WUBRGCX]{1,6})+$"""), "")
            .trimEnd { it.isDigit() || it == ' ' }

    /**
     * How close [name] is to the card's name, English or printed: to the whole name or to one of
     * its faces, as a card with two names (split, adventure, flip, double-faced) may show either.
     */
    /**
     * How well [name] matches the card's name, or the part of it a card prints as its name: one
     * face of a double-faced card ("A // B"), the name without the pitch Flesh and Blood names
     * add ("Snatch (Red)"), or a Lorcana character without its version, which is printed on a
     * line of its own ("Elsa - Spirit of Winter").
     */
    private fun nameScore(name: String, card: Card) = listOfNotNull(card.name, card.printedName)
        .flatMap { full -> listOf(full, full.substringBefore(" ("), full.substringBefore(" - ")) + full.split(" // ") }
        .distinct()
        .maxOf { TextSimilarity.similarity(name, it) }

    internal fun score(card: Card, read: Read): Double {
        val info = read.info
        val nameSim = read.name?.let { n -> nameScore(n, card) } ?: NO_NAME_SIMILARITY
        val setMatch = info?.setCode?.equals(card.setCode, ignoreCase = true) == true
        val numberMatch = info?.collectorNumber?.let { number(it) == number(card.collectorNumber) } == true
        val langMatch = info?.langCode != null && info.langCode == card.lang.code
        return 0.45 * nameSim + (if (setMatch) 0.25 else 0.0) + (if (numberMatch) 0.25 else 0.0) + (if (langMatch) 0.05 else 0.0)
    }

    private fun number(s: String) = s.trimStart('0').lowercase()

    companion object {
        /** What a printed set code, collector number or language code can look like in any game. */
        private val PRINTED_CODE = Regex("""[A-Za-z0-9★]{1,8}""")

        /**
         * Read text is untrusted: keeps only set codes, numbers and language codes shaped like
         * printed ones before they go into a lookup (each game's parser should already ensure it).
         */
        internal fun plausible(info: InfoLine) = InfoLine(
            setCode = info.setCode?.takeIf(PRINTED_CODE::matches),
            collectorNumber = info.collectorNumber?.takeIf(PRINTED_CODE::matches),
            langCode = info.langCode?.takeIf(PRINTED_CODE::matches),
        )

        private const val MIN_LETTERS = 4
        /** How far down a card turned sideways its split halves' names reach (fraction of height). */
        private const val SIDE_NAME_BAND = 0.16f
        private const val INFO_LINE_WIDTH = 1200
        private const val NO_NAME_SIMILARITY = 0.6
        /** Name similarity at which the read name is taken to be that card's. */
        private const val SAME_NAME = 0.85
        const val CONFIDENT = 0.7
        /** Text score of a printing whose name, set code and collector number all matched. */
        const val EXACT_TEXT = 0.95

        fun needsReview(ranked: List<ScanCandidate>): Boolean {
            val best = ranked.firstOrNull() ?: return true
            val second = ranked.getOrNull(1)
            return best.confidence < CONFIDENT || (second != null && best.confidence - second.confidence < 0.05)
        }
    }
}

internal fun Region.expand(by: Float) =
    Region((left - by).coerceAtLeast(0f), (top - by).coerceAtLeast(0f), (right + by).coerceAtMost(1f), (bottom + by).coerceAtMost(1f))

internal fun Region.contains(line: TextLine) = line.centerX in left..right && line.centerY in top..bottom
