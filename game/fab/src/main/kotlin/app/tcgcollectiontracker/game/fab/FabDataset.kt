package app.tcgcollectiontracker.game.fab

import app.tcgcollectiontracker.domain.limits.TextInput
import app.tcgcollectiontracker.domain.limits.Limits
import app.tcgcollectiontracker.domain.card.CardDataSource
import app.tcgcollectiontracker.domain.card.CardPage
import app.tcgcollectiontracker.domain.card.CardSourceException
import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.CardImages
import app.tcgcollectiontracker.domain.model.CardSnapshot
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.utils.io.jvm.javaio.toInputStream
import java.io.File
import java.io.IOException
import java.text.Normalizer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

/**
 * The Flesh and Blood card list kept by the-fab-cube on GitHub
 * (https://github.com/the-fab-cube/flesh-and-blood-cards): every card and printing in English,
 * with images, but no prices and no API. The app downloads one tagged release once (about 1.5 MB
 * compressed), keeps the fields it uses in a file of its own and searches it on the device.
 */
object FabDataset {
    /** A release of the list; a newer one is a new file, downloaded again. */
    const val TAG = "v8.2.0"
    const val BASE_URL = "https://raw.githubusercontent.com/the-fab-cube/flesh-and-blood-cards/$TAG/json/english/"
    internal val JSON = Json { ignoreUnknownKeys = true; explicitNulls = false }
}

@Serializable
internal data class FabCardDto(
    val name: String,
    val color: String = "",
    val pitch: String = "",
    val cost: String = "",
    val power: String = "",
    val defense: String = "",
    val health: String = "",
    val intelligence: String = "",
    @SerialName("type_text") val typeText: String = "",
    @SerialName("functional_text_plain") val text: String = "",
    val printings: List<FabPrintingDto> = emptyList(),
)

@Serializable
internal data class FabPrintingDto(
    @SerialName("unique_id") val uniqueId: String,
    val id: String,
    @SerialName("set_id") val setId: String,
    val edition: String = "N",
    val foiling: String = "S",
    val rarity: String = "",
    val artists: List<String> = emptyList(),
    @SerialName("art_variations") val artVariations: List<String> = emptyList(),
    @SerialName("flavor_text_plain") val flavor: String = "",
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("double_sided_card_info") val faces: List<Face>? = null,
) {
    @Serializable data class Face(
        @SerialName("other_face_unique_id") val otherFace: String,
        @SerialName("is_front") val isFront: Boolean = true,
    )
}

@Serializable
internal data class FabSetDto(val id: String, val name: String, val printings: List<Edition> = emptyList()) {
    @Serializable data class Edition(
        val edition: String = "N",
        @SerialName("initial_release_date") val released: String? = null,
    )
}

/** What the app keeps of a release: the fields it uses, a fraction of the 23 MB list. */
@Serializable
internal data class FabData(val cards: List<FabCardDto>, val sets: List<FabSetDto>)

internal object FabMapper {
    /**
     * Printings as a collector sees them: one per code, edition (alpha, first, unlimited) and art,
     * its foilings as finishes. The back of a double-faced card shows on its front; a face that
     * is only ever a back (a token such as Inner Chi) is not listed on its own.
     */
    fun toCards(data: FabData): List<CardSnapshot> {
        val sets = data.sets.associateBy { it.id }
        val images = data.cards.flatMap { it.printings }.associate { it.uniqueId to it.imageUrl?.let(::imageUrl) }
        val seen = HashSet<String>()
        return data.cards.flatMap { card ->
            card.printings
                .filter { p -> p.faces.isNullOrEmpty() || p.faces.any { it.isFront } }
                .groupBy { p -> printingId(p) }
                .mapNotNull { (id, prints) -> if (seen.add(id)) toCard(card, id, prints, sets, images) else null }
        }
    }

    fun printingId(p: FabPrintingDto) = buildString {
        append(p.id).append('-').append(p.edition)
        p.artVariations.forEach { append('-').append(it) }
    }

    private fun toCard(
        c: FabCardDto,
        id: String,
        prints: List<FabPrintingDto>,
        sets: Map<String, FabSetDto>,
        images: Map<String, String?>,
    ): CardSnapshot {
        val p = prints.minBy { FOILINGS.keys.indexOf(it.foiling).let { i -> if (i < 0) 9 else i } }
        val set = sets[p.setId]
        val released = set?.printings?.firstOrNull { it.edition == p.edition }?.released
            ?: set?.printings?.firstOrNull()?.released
        val image = prints.firstNotNullOfOrNull { it.imageUrl }?.let(::imageUrl)
        val back = prints.firstNotNullOfOrNull { pr -> pr.faces?.firstNotNullOfOrNull { images[it.otherFace] } }
        val attrs = buildMap {
            fun stat(key: String, v: String) {
                if (v.isBlank()) return
                put(key, v.toDoubleOrNull()?.let { AttrValue.Number(it) } ?: AttrValue.Text(v))
            }
            fun text(key: String, v: String?) { if (!v.isNullOrBlank()) put(key, AttrValue.Text(v.trim())) }
            text(FabAttributes.TYPE, c.typeText)
            stat(FabAttributes.PITCH, c.pitch)
            stat(FabAttributes.COST, c.cost)
            stat(FabAttributes.POWER, c.power)
            stat(FabAttributes.DEFENSE, c.defense)
            stat(FabAttributes.LIFE, c.health)
            stat(FabAttributes.INTELLECT, c.intelligence)
            text(FabAttributes.TEXT, c.text)
            text(FabAttributes.FLAVOR, p.flavor)
            text(FabAttributes.PRINT_RUN, (listOfNotNull(EDITIONS[p.edition]) + p.artVariations.mapNotNull { ART[it] }).joinToString(" · "))
            p.artists.takeIf { it.isNotEmpty() }?.let { put(FabAttributes.ARTIST, AttrValue.TextList(it)) }
            text(FabAttributes.RELEASED, released?.take(10))
        }
        return CardSnapshot(
            game = GameId.FAB,
            printingId = id,
            name = name(c),
            lang = Lang.EN,
            setCode = p.setId,
            setName = set?.name ?: p.setId,
            collectorNumber = p.id.removePrefix(p.setId),
            rarity = RARITIES[p.rarity],
            images = CardImages(small = image, normal = image, large = image, backNormal = back),
            finishes = prints.mapNotNull { FOILINGS[it.foiling] }.toSet().ifEmpty { setOf(Finish.NONFOIL) },
            attributes = attrs,
        )
    }

    /**
     * Two CloudFront hosts in the list no longer answer; Legend Story's S3 bucket behind them
     * still serves the same scans ("…/media/cards/large/ASR013.webp").
     */
    fun imageUrl(url: String): String {
        if (url.startsWith("https://$OLD_CARDS/")) return url.replace(OLD_CARDS, S3)
        if (url.startsWith("https://$OLD_IMAGES/media/images/")) {
            return "https://$S3/media/cards/large/" + url.substringAfterLast('/').substringBefore('.') + ".webp"
        }
        return url
    }

    private const val OLD_CARDS = "d2wlb52bya4y8z.cloudfront.net"
    private const val OLD_IMAGES = "dhhim4ltzu1pj.cloudfront.net"
    private const val S3 = "legendstory-production-s3-public.s3.amazonaws.com"

    /** Cards that come in three pitches share a name; players tell them apart by color. */
    fun name(c: FabCardDto) = if (c.color.isBlank()) c.name else "${c.name} (${c.color})"

    private val FOILINGS = linkedMapOf(
        "S" to Finish.NONFOIL, "R" to Finish.FOIL, "C" to Finish.COLD_FOIL, "G" to Finish.GOLD_FOIL,
    )
    private val EDITIONS = mapOf("A" to "Alpha", "F" to "1st Edition", "U" to "Unlimited")
    private val ART = mapOf(
        "EA" to "Extended Art", "FA" to "Full Art", "AA" to "Alternate Art",
        "AB" to "Alternate Border", "AT" to "Alternate Text", "HS" to "Half-size",
    )
    private val RARITIES = mapOf(
        "C" to "Common", "R" to "Rare", "S" to "Super Rare", "M" to "Majestic", "L" to "Legendary",
        "F" to "Fabled", "T" to "Token", "B" to "Basic", "V" to "Marvel", "P" to "Promo",
    )
}

/**
 * Flesh and Blood cards from the-fab-cube's list, downloaded on first use into [dir] and
 * searched on the device from then on.
 */
class FabCardDataSource(
    private val http: HttpClient,
    private val userAgent: String,
    private val dir: File,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : CardDataSource {
    override val game = GameId.FAB

    private class Index(val cards: List<CardSnapshot>) {
        val byId = cards.associateBy { it.printingId }
        val names = cards.map { normalized(it.name) }
    }

    private val lock = Mutex()
    private var index: Index? = null

    private suspend fun index(): Index = lock.withLock {
        index ?: withContext(io) { Index(FabMapper.toCards(load())) }.also { index = it }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun load(): FabData {
        val file = File(dir, "fab-${FabDataset.TAG}.json")
        if (file.isFile) {
            runCatching { file.inputStream().buffered().use { FabDataset.JSON.decodeFromStream<FabData>(it) } }
                .getOrNull()?.let { return it }
        }
        val data = try {
            FabData(cards = download("card.json"), sets = download("set.json"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: CardSourceException) {
            throw e
        } catch (e: Exception) {
            throw CardSourceException("Couldn't download the Flesh and Blood card list", e)
        }
        dir.mkdirs()
        val tmp = File(dir, file.name + ".tmp")
        try {
            tmp.outputStream().buffered().use { FabDataset.JSON.encodeToStream(data, it) }
            if (tmp.renameTo(file)) {
                dir.listFiles { f -> f.name.startsWith("fab-") && f != file }?.forEach { it.delete() }
            }
        } catch (_: IOException) {
            tmp.delete() // Searched from memory this time; downloaded again next time.
        }
        return data
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend inline fun <reified T> download(name: String): T =
        http.prepareGet(FabDataset.BASE_URL + name) { header(HttpHeaders.UserAgent, userAgent) }.execute { r ->
            if (!r.status.isSuccess()) throw CardSourceException("The Flesh and Blood card list answered ${r.status.value}")
            r.bodyAsChannel().toInputStream().use { FabDataset.JSON.decodeFromStream<T>(it) }
        }

    /** Every word of [query] in the name, punctuation and accents aside; newest first. */
    override suspend fun search(query: String, page: Int): CardPage {
        val query = TextInput.clean(query, Limits.SEARCH)
        val words = normalized(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return CardPage(emptyList(), 0, false)
        val idx = index()
        val all = idx.cards.indices.filter { i -> words.all { it in idx.names[i] } }.map { idx.cards[it] }
            .sortedWith(NEWEST_FIRST)
        val from = (page - 1) * PAGE
        return CardPage(all.drop(from).take(PAGE), all.size, all.size > from + PAGE)
    }

    /**
     * The card named exactly so, whatever its pitch ("Snatch" finds "Snatch (Red)" before
     * "Snatch Away"), else the newest whose name has the words.
     */
    override suspend fun fuzzyNamed(name: String): Card? {
        val n = normalized(name)
        val all = search(name).cards
        return all.firstOrNull { normalized(it.name.substringBefore(" (")) == n } ?: all.firstOrNull()
    }

    /** The code printed bottom left, "WTR159": the plain printing before alternate arts. */
    override suspend fun byPrinting(setCode: String, collectorNumber: String, lang: Lang?): Card? {
        val number = collectorNumber.trim().trimStart('0').padStart(3, '0')
        return index().cards
            .filter { it.setCode.equals(setCode.trim(), true) && it.collectorNumber.trimStart('0').padStart(3, '0') == number }
            .minByOrNull { it.printingId.count { c -> c == '-' } * 10 + "NUFA".indexOf(it.printingId.substringAfter('-').take(1)) }
    }

    override suspend fun byId(printingId: String): Card? = index().byId[printingId]

    override suspend fun printingsOf(name: String): List<Card> {
        val n = normalized(name)
        val idx = index()
        return idx.cards.indices.filter { idx.names[it] == n }.map { idx.cards[it] }.sortedWith(NEWEST_FIRST)
    }

    private companion object {
        const val PAGE = 60
        val NEWEST_FIRST = compareByDescending<CardSnapshot> { (it.attributes[FabAttributes.RELEASED] as? AttrValue.Text)?.value ?: "" }
            .thenBy { it.setCode }.thenBy { it.collectorNumber }.thenBy { it.printingId }

        /** "Snatch (Red)" → "snatch red", "Mjölnir" → "mjolnir". */
        fun normalized(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("""\p{M}"""), "").replace(Regex("""[^\p{L}\p{N} ]"""), "").replace(Regex("""\s+"""), " ").trim()
    }
}
