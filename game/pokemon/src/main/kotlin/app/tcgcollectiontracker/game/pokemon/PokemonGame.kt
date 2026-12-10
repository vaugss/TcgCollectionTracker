package app.tcgcollectiontracker.game.pokemon

import app.tcgcollectiontracker.domain.card.CardDataSource
import app.tcgcollectiontracker.domain.game.AttributeDef
import app.tcgcollectiontracker.domain.game.CardGame
import app.tcgcollectiontracker.domain.game.CardRecognizerHints
import app.tcgcollectiontracker.domain.game.SymbolBadge
import app.tcgcollectiontracker.domain.game.WebLink
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang
import app.tcgcollectiontracker.domain.model.Money
import app.tcgcollectiontracker.domain.model.PriceQuote
import app.tcgcollectiontracker.domain.pricing.PriceBroker
import java.math.BigDecimal
import java.net.URLEncoder
import java.time.Clock
import java.time.Instant

object PokemonAttributes {
    const val CATEGORY = "category"
    const val HP = "hp"
    const val TYPES = "types"
    const val STAGE = "stage"
    const val EVOLVES_FROM = "evolves_from"
    const val ATTACKS = "attacks"
    /** A Trainer's or Energy's text. */
    const val TEXT = "text"
    const val WEAKNESS = "weakness"
    const val RESISTANCE = "resistance"
    const val RETREAT = "retreat"
    const val REGULATION_MARK = "regulation_mark"
    const val ARTIST = "artist"
    const val RELEASED = "released_at"
}

class PokemonGame(override val cardDataSource: CardDataSource) : CardGame {
    override val id = GameId.POKEMON
    override val displayName = "Pokémon TCG"
    override val attributeSchema = listOf(
        AttributeDef(PokemonAttributes.CATEGORY, "attr_category"),
        AttributeDef(PokemonAttributes.HP, "attr_hp"),
        AttributeDef(PokemonAttributes.TYPES, "attr_energy_type"),
        AttributeDef(PokemonAttributes.STAGE, "attr_stage"),
        AttributeDef(PokemonAttributes.EVOLVES_FROM, "attr_evolves_from"),
        AttributeDef(PokemonAttributes.ATTACKS, "attr_attacks", textWithSymbols = true),
        AttributeDef(PokemonAttributes.TEXT, "attr_oracle_text", textWithSymbols = true),
        AttributeDef(PokemonAttributes.WEAKNESS, "attr_weakness"),
        AttributeDef(PokemonAttributes.RESISTANCE, "attr_resistance"),
        AttributeDef(PokemonAttributes.RETREAT, "attr_retreat"),
        AttributeDef(PokemonAttributes.REGULATION_MARK, "attr_regulation_mark"),
        AttributeDef(PokemonAttributes.ARTIST, "attr_artist"),
        AttributeDef(PokemonAttributes.RELEASED, "attr_released"),
    )
    override val exportAttributes = listOf(
        AttributeDef(PokemonAttributes.CATEGORY, "attr_category", "Category"),
        AttributeDef(PokemonAttributes.TYPES, "attr_energy_type", "Type"),
    )
    override val recognizerHints: CardRecognizerHints = PokemonRecognizerHints
    override val priceSource = "TCGdex"

    /** Energy as the colored discs the cards print, with the type's initial. */
    override fun symbolBadge(token: String): SymbolBadge? = ENERGY[token]

    /** PkmnCards' search for the card's name: it lists every printing, with large scans. */
    override fun webPage(card: Card) = WebLink("PkmnCards", "https://pkmncards.com/?s=" + URLEncoder.encode(card.name, "UTF-8"))

    private companion object {
        val ENERGY = mapOf(
            "Grass" to SymbolBadge("G", 0xFF3FA34D),
            "Fire" to SymbolBadge("R", 0xFFE24A2B),
            "Water" to SymbolBadge("W", 0xFF2F8FD8),
            "Lightning" to SymbolBadge("L", 0xFFF5C518, textColor = 0xFF222222),
            "Psychic" to SymbolBadge("P", 0xFF9B4DB5),
            "Fighting" to SymbolBadge("F", 0xFFB5622B),
            "Darkness" to SymbolBadge("D", 0xFF2E3A40),
            "Metal" to SymbolBadge("M", 0xFF8E979C),
            "Fairy" to SymbolBadge("Y", 0xFFE0609A),
            "Dragon" to SymbolBadge("N", 0xFFB59A2A),
            "Colorless" to SymbolBadge("C", 0xFFE8E8E8, textColor = 0xFF222222),
        )
    }
}

/**
 * Pokémon cards print the name top left and, bottom left, the regulation mark, the set's code,
 * the language and "number/set size": "G MEW EN 025/165". Older cards print only the number.
 */
object PokemonRecognizerHints : CardRecognizerHints {
    override val nameRegion = CardRecognizerHints.Region(0.15f, 0.025f, 0.70f, 0.095f)
    override val infoLineRegion = CardRecognizerHints.Region(0.03f, 0.925f, 0.60f, 0.985f)
    override val artRegion = CardRecognizerHints.Region(0.08f, 0.10f, 0.93f, 0.47f)

    private const val LANGS = "EN|DE|FR|IT|ES|PT|JA|KO"
    /** Regulation mark, set code, language: "G MEW EN", which OCR also reads as "GMEWEN". */
    private val markSetLang = Regex("""\b[D-J] ?([A-Z]{3}) ?($LANGS)(?![A-Z])""")
    private val setLang = Regex("""\b([A-Z]{3}) ($LANGS)\b""")
    /** "025/165", "TG05/TG30"; what follows the set size is often misread ("165O"). */
    private val number = Regex("""\b([A-Z]{0,3}[\dO]{1,3}[a-z]?)\s*/\s*[A-Z]{0,3}\d""")

    override fun parseInfoLine(text: String): CardRecognizerHints.InfoLine? {
        val num = number.find(text)?.groupValues?.get(1)?.let { n -> if (n.all { it.isDigit() || it == 'O' }) n.replace('O', '0') else n }
        val upper = text.uppercase()
        val sl = markSetLang.find(upper) ?: setLang.findAll(upper).lastOrNull { it.groupValues[1] !in LANGS.split('|') }
        if (num == null && sl == null) return null
        return CardRecognizerHints.InfoLine(
            setCode = sl?.groupValues?.get(1),
            collectorNumber = num,
            langCode = sl?.groupValues?.get(2)?.lowercase(),
        )
    }
}

/** TCGdex's daily prices: TCGplayer's market price in USD, Cardmarket's trend in EUR. */
class TcgdexPriceBroker(
    private val source: TcgdexCardDataSource,
    private val market: Market,
    private val clock: Clock = Clock.systemUTC(),
) : PriceBroker {
    enum class Market(val brokerId: String, val label: String, val currency: String) {
        TCGPLAYER_USD("tcgdex-tcgplayer", "TCGplayer", "USD"),
        CARDMARKET_EUR("tcgdex-cardmarket", "Cardmarket", "EUR"),
    }

    override val id = market.brokerId
    override val displayName = market.label
    override val currency = market.currency
    override val supportedGames = setOf(GameId.POKEMON)
    override val conditionAware = false

    override suspend fun quote(card: Card, lang: Lang, condition: Condition, finish: Finish): PriceQuote? {
        val c = source.raw("en/cards/${card.printingId}") ?: return null
        val (value, url) = when (market) {
            Market.TCGPLAYER_USD -> TcgdexPricing.tcgplayer(c.pricing, finish) ?: return null
            Market.CARDMARKET_EUR -> (TcgdexPricing.cardmarket(c.pricing, finish, TcgdexMapper.finishes(c.variants)) ?: return null) to null
        }
        val money = Money.parse(BigDecimal.valueOf(value).toPlainString(), currency) ?: return null
        return PriceQuote(id, money, conditionSpecific = false, fetchedAt = Instant.now(clock), url = url)
    }
}
