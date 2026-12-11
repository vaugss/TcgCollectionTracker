package app.tcgcollectiontracker.game.pokemon

import app.tcgcollectiontracker.domain.limits.TextInput
import app.tcgcollectiontracker.domain.limits.Limits
import app.tcgcollectiontracker.domain.net.UrlPath
import app.tcgcollectiontracker.domain.card.CardDataSource
import app.tcgcollectiontracker.domain.card.CardPage
import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.CardImages
import app.tcgcollectiontracker.domain.model.CardSnapshot
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang
import app.tcgcollectiontracker.game.common.PacedHttpClient
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * TCGdex (https://tcgdex.dev), an open (MIT) Pokémon TCG database with images and daily
 * Cardmarket and TCGplayer prices, no key needed. It publishes no rate limit but asks apps to be
 * considerate and cache: requests go one at a time, 150 ms apart, and answers are kept a day.
 */
object Tcgdex {
    const val BASE_URL = "https://api.tcgdex.net/v2/"
    val PACING = PacedHttpClient.Pacing(gapMillis = 150, cooldownMillis = 45_000)
    internal val JSON = Json { ignoreUnknownKeys = true; explicitNulls = false }

    /**
     * The code each set prints on its cards since Lost Origin (2022), for TCGdex's ids: TCGdex
     * keeps these codes only in each set's own details. Sets newer than this list are looked up.
     */
    internal val PRINTED_CODES = mapOf(
        "LOR" to "swsh11", "SIT" to "swsh12", "CRZ" to "swsh12.5", "SVP" to "svp", "SVE" to "sve",
        "SVI" to "sv01", "PAL" to "sv02", "OBF" to "sv03", "MEW" to "sv03.5", "MFB" to "mfb", "PAR" to "sv04",
        "PAF" to "sv04.5", "TEF" to "sv05", "TWM" to "sv06", "SFA" to "sv06.5", "SCR" to "sv07", "SSP" to "sv08",
        "PRE" to "sv08.5", "JTG" to "sv09", "DRI" to "sv10", "BLK" to "sv10.5b", "WHT" to "sv10.5w",
        "MEE" to "mee", "MEP" to "mep", "MEG" to "me01", "PFL" to "me02", "ASC" to "me02.5", "POR" to "me03",
        "CRI" to "me04", "PBL" to "me05", "30C" to "30th", "DLR" to "me06",
    )

    /** Pokémon TCG Pocket, the digital game: its cards are not on paper. */
    internal const val DIGITAL_SERIE = "tcgp"
}

@Serializable
internal data class TcgdexCard(
    val id: String,
    val localId: String,
    val name: String,
    val image: String? = null,
    val category: String? = null,
    val rarity: String? = null,
    val hp: Int? = null,
    val types: List<String>? = null,
    val stage: String? = null,
    val evolveFrom: String? = null,
    val illustrator: String? = null,
    val regulationMark: String? = null,
    val retreat: Int? = null,
    val effect: String? = null,
    val trainerType: String? = null,
    val energyType: String? = null,
    val variants: Variants? = null,
    val set: SetRef,
    val attacks: List<Attack>? = null,
    val abilities: List<Ability>? = null,
    val weaknesses: List<TypeValue>? = null,
    val resistances: List<TypeValue>? = null,
    /** Only in REST answers: { cardmarket: {...}, tcgplayer: {...} }. */
    val pricing: JsonObject? = null,
) {
    @Serializable data class Variants(
        val normal: Boolean? = null,
        val reverse: Boolean? = null,
        val holo: Boolean? = null,
        val firstEdition: Boolean? = null,
    )
    @Serializable data class SetRef(val id: String, val name: String)
    @Serializable data class Attack(val name: String, val cost: List<String>? = null, val damage: JsonElement? = null, val effect: String? = null)
    @Serializable data class Ability(val name: String, val effect: String? = null, val type: String? = null)
    @Serializable data class TypeValue(val type: String, val value: String? = null)
}

@Serializable
internal data class TcgdexSet(
    val id: String,
    val name: String,
    val tcgOnline: String? = null,
    val releaseDate: String? = null,
    val serie: Serie? = null,
    val abbreviation: Abbreviation? = null,
) {
    @Serializable data class Serie(val id: String)
    @Serializable data class Abbreviation(val official: String? = null)
}

@Serializable internal data class GqlCards(val data: Data? = null) { @Serializable data class Data(val cards: List<TcgdexCard> = emptyList()) }
@Serializable internal data class GqlSets(val data: Data? = null) { @Serializable data class Data(val sets: List<TcgdexSet> = emptyList()) }

internal object TcgdexMapper {
    fun toCard(c: TcgdexCard, set: TcgdexSet?): CardSnapshot {
        val attrs = buildMap {
            fun text(key: String, v: String?) { if (!v.isNullOrBlank()) put(key, AttrValue.Text(v)) }
            text(PokemonAttributes.CATEGORY, listOfNotNull(c.category?.replace("Pokemon", "Pokémon"), c.trainerType ?: c.energyType).joinToString(" · ").ifBlank { null })
            c.hp?.let { put(PokemonAttributes.HP, AttrValue.Number(it.toDouble())) }
            c.types?.takeIf { it.isNotEmpty() }?.let { put(PokemonAttributes.TYPES, AttrValue.TextList(it)) }
            text(PokemonAttributes.STAGE, c.stage?.let(::stage))
            text(PokemonAttributes.EVOLVES_FROM, c.evolveFrom)
            text(PokemonAttributes.ATTACKS, attacksText(c))
            text(PokemonAttributes.TEXT, c.effect)
            text(PokemonAttributes.WEAKNESS, c.weaknesses?.joinToString(", ") { typeValue(it) })
            text(PokemonAttributes.RESISTANCE, c.resistances?.joinToString(", ") { typeValue(it) })
            c.retreat?.let { put(PokemonAttributes.RETREAT, AttrValue.Number(it.toDouble())) }
            text(PokemonAttributes.REGULATION_MARK, c.regulationMark)
            text(PokemonAttributes.ARTIST, c.illustrator)
            text(PokemonAttributes.RELEASED, set?.releaseDate)
        }
        return CardSnapshot(
            game = GameId.POKEMON,
            printingId = c.id,
            name = c.name,
            lang = Lang.EN,
            setCode = printedCode(c.set.id, set),
            setName = c.set.name,
            collectorNumber = c.localId,
            rarity = c.rarity?.takeIf { it != "None" },
            images = c.image?.let { CardImages(small = "$it/low.webp", normal = "$it/high.webp", large = "$it/high.webp") } ?: CardImages(),
            finishes = finishes(c.variants),
            attributes = attrs,
        )
    }

    /** The set's code as printed on its cards ("MEW"), its online code for older sets, else TCGdex's id. */
    fun printedCode(setId: String, set: TcgdexSet?): String = PRINTED_BY_ID[setId] ?: set?.tcgOnline ?: setId

    private val PRINTED_BY_ID = Tcgdex.PRINTED_CODES.entries.associate { (code, id) -> id to code }

    /** Weakness or resistance as printed: "Fighting ×2", "Metal -30". */
    private fun typeValue(t: TcgdexCard.TypeValue) = listOfNotNull(t.type, t.value?.replace("x", "×")).joinToString(" ")

    /** "Stage1" as printed: "Stage 1". */
    private fun stage(s: String) = s.replace(Regex("""(\D)(\d)"""), "$1 $2")

    /**
     * Abilities, then attacks, one per paragraph, energy costs as {Type} symbols:
     * "{Lightning}{Lightning}{Colorless} Pika Punch: 50".
     */
    fun attacksText(c: TcgdexCard): String? = buildList {
        c.abilities.orEmpty().forEach { a -> add("[${a.type ?: "Ability"}] ${a.name}" + (a.effect?.let { ": $it" } ?: "")) }
        c.attacks.orEmpty().forEach { a ->
            val damage = (a.damage as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            add(buildString {
                a.cost.orEmpty().forEach { append('{').append(it).append('}') }
                if (!a.cost.isNullOrEmpty()) append(' ')
                append(a.name)
                if (damage != null) append(": ").append(damage)
                a.effect?.takeIf { it.isNotBlank() }?.let { append("\n").append(it) }
            })
        }
    }.joinToString("\n").ifBlank { null }

    /** Variants as finishes: normal, holo (foil) and reverse holo; a card with none is normal. */
    fun finishes(v: TcgdexCard.Variants?): Set<Finish> = buildSet {
        if (v?.normal == true) add(Finish.NONFOIL)
        if (v?.holo == true) add(Finish.FOIL)
        if (v?.reverse == true) add(Finish.REVERSE_HOLO)
    }.ifEmpty { setOf(Finish.NONFOIL) }
}

/** Pokémon cards from TCGdex. English for now: TCGdex's search (GraphQL) answers in English only. */
class TcgdexCardDataSource(private val http: PacedHttpClient) : CardDataSource {
    override val game = GameId.POKEMON

    private val setsLock = Mutex()
    private var sets: Map<String, TcgdexSet>? = null

    /** Every set (a day's cache): names, release dates, online codes, and which are digital. */
    private suspend fun sets(): Map<String, TcgdexSet> = setsLock.withLock {
        sets ?: run {
            val body = http.postJson("graphql", gql("{ sets { id name tcgOnline releaseDate serie { id } } }"))
            (body?.let { Tcgdex.JSON.decodeFromString<GqlSets>(it).data?.sets }.orEmpty()).associateBy { it.id }
                .also { if (it.isNotEmpty()) sets = it }
        }
    }

    /**
     * TCGdex pages its search but doesn't sort it by release: every match is fetched in one
     * request (a day's cache), sorted newest first, and paged here.
     */
    override suspend fun search(query: String, page: Int): CardPage {
        val query = TextInput.clean(query, Limits.SEARCH)
        if (query.isBlank()) return CardPage(emptyList(), 0, false)
        // TCGdex matches the name as one string ("professor research" finds nothing): ask for the
        // longest word, then keep the cards whose name has every word, punctuation and accents aside.
        val all = matching(query)
        val from = (page - 1) * PAGE
        return CardPage(all.drop(from).take(PAGE), all.size, all.size > from + PAGE)
    }

    private suspend fun matching(query: String): List<Card> {
        val words = normalized(query).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return find(words.maxBy { it.length }, exact = false).filter { c -> normalized(c.name).let { n -> words.all { it in n } } }
    }

    /** The card named exactly so ("Pikachu", not "Pikachu ex"), else the newest whose name has the words. */
    override suspend fun fuzzyNamed(name: String): Card? {
        val name = TextInput.clean(name, Limits.SEARCH)
        val all = matching(name)
        val n = normalized(name)
        return all.firstOrNull { normalized(it.name) == n } ?: all.firstOrNull()
    }

    private suspend fun find(name: String, exact: Boolean): List<Card> {
        val filter = (if (exact) "eq:" else "") + name
        val query = """{ cards(filters:{name:${JsonPrimitive(filter)}}, pagination:{page:1,itemsPerPage:$MAX_MATCHES}) { $FIELDS } }"""
        val body = http.postJson("graphql", gql(query)) ?: return emptyList()
        val cards = Tcgdex.JSON.decodeFromString<GqlCards>(body).data?.cards.orEmpty()
        val sets = sets()
        return cards
            .filter { sets[it.set.id]?.serie?.id != Tcgdex.DIGITAL_SERIE }
            .sortedWith(compareByDescending<TcgdexCard> { sets[it.set.id]?.releaseDate ?: "" }.thenBy { it.localId.padStart(4, '0') })
            .map { TcgdexMapper.toCard(it, sets[it.set.id]) }
    }

    /**
     * [setCode] as printed (the set's code, "MEW", or its online code, "DAA") or TCGdex's id; the
     * number with or without leading zeros ("25" finds "025").
     */
    override suspend fun byPrinting(setCode: String, collectorNumber: String, lang: Lang?): Card? {
        val setId = setIdFor(setCode) ?: return null
        val n = collectorNumber.trim()
        for (local in listOf(n, n.trimStart('0').padStart(3, '0'), n.trimStart('0')).distinct()) {
            UrlPath.of("en/sets", setId, local)?.let { raw(it) }?.let { return TcgdexMapper.toCard(it, sets()[setId]) }
        }
        return null
    }

    private suspend fun setIdFor(code: String): String? {
        val sets = sets()
        Tcgdex.PRINTED_CODES[code.uppercase()]?.takeIf { it in sets }?.let { return it }
        sets.values.firstOrNull { it.id.equals(code, true) || it.tcgOnline.equals(code, true) }?.let { return it.id }
        // Newer sets print a code TCGdex keeps only in each set's own details (a day's cache).
        val known = Tcgdex.PRINTED_CODES.values.toSet()
        val newer = sets.values
            .filter { it.id !in known && it.tcgOnline == null && it.serie?.id != Tcgdex.DIGITAL_SERIE && (it.releaseDate ?: "") >= "2022-09" }
            .sortedByDescending { it.releaseDate }
        for (s in newer) {
            val details = UrlPath.of("en/sets", s.id)?.let { http.get(it) }?.let { Tcgdex.JSON.decodeFromString<TcgdexSet>(it) }
            if (details?.abbreviation?.official.equals(code, true)) return s.id
        }
        return null
    }

    override suspend fun byId(printingId: String): Card? =
        UrlPath.of("en/cards", printingId)?.let { raw(it) }?.let { TcgdexMapper.toCard(it, sets()[it.set.id]) }

    internal suspend fun raw(path: String): TcgdexCard? = http.get(path)?.let { Tcgdex.JSON.decodeFromString<TcgdexCard>(it) }

    override suspend fun printingsOf(name: String): List<Card> = find(name.replace("\"", ""), exact = true)

    /** "Professor's Research" → "professors research", "Flabébé" → "flabebe". */
    private fun normalized(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("""\p{M}"""), "").replace(Regex("""[^\p{L}\p{N} ]"""), "").replace(Regex("""\s+"""), " ").trim()

    private fun gql(query: String) = buildJsonObject { put("query", query) }.toString()

    private companion object {
        const val PAGE = 60
        /** More than any card's printings (Pikachu has about 250 cards with its name in it). */
        const val MAX_MATCHES = 500
        const val FIELDS = "id localId name image category rarity hp types stage evolveFrom illustrator regulationMark retreat effect trainerType energyType " +
            "variants { normal reverse holo firstEdition } set { id name } attacks { name cost damage effect } abilities { name effect type } " +
            "weaknesses { type value } resistances { type value }"
    }
}

/** A price in TCGdex's pricing block: TCGplayer's market price per variant, Cardmarket's trend. */
internal object TcgdexPricing {
    fun tcgplayer(pricing: JsonObject?, finish: Finish): Pair<Double, String?>? {
        val tp = pricing?.get("tcgplayer") as? JsonObject ?: return null
        val keys = when (finish) {
            Finish.NONFOIL -> listOf("normal", "unlimited")
            Finish.FOIL -> listOf("holofoil", "unlimitedHolofoil", "1stEditionHolofoil")
            Finish.REVERSE_HOLO -> listOf("reverse-holofoil", "reverseHolofoil")
            else -> return null
        }
        val v = keys.firstNotNullOfOrNull { tp[it] as? JsonObject } ?: return null
        val price = (v["marketPrice"] as? JsonPrimitive)?.doubleOrNull ?: (v["midPrice"] as? JsonPrimitive)?.doubleOrNull ?: return null
        val product = (v["productId"] as? JsonPrimitive)?.content
        return price to product?.let { "https://www.tcgplayer.com/product/$it" }
    }

    /** Cardmarket's trend: "-holo" is the reverse holo of a card that also comes plain. */
    fun cardmarket(pricing: JsonObject?, finish: Finish, finishes: Set<Finish>): Double? {
        val cm = pricing?.get("cardmarket") as? JsonObject ?: return null
        val key = when (finish) {
            Finish.NONFOIL -> "trend"
            Finish.REVERSE_HOLO -> "trend-holo"
            Finish.FOIL -> if (Finish.NONFOIL in finishes) "trend-holo" else "trend"
            else -> return null
        }
        return (cm[key] as? JsonPrimitive)?.doubleOrNull?.takeIf { it > 0 }
    }
}
