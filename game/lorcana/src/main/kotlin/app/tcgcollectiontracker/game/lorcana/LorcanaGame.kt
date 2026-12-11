package app.tcgcollectiontracker.game.lorcana

import app.tcgcollectiontracker.domain.net.PriceLinks
import app.tcgcollectiontracker.domain.card.CardDataSource
import app.tcgcollectiontracker.domain.game.AttributeDef
import app.tcgcollectiontracker.domain.game.CardGame
import app.tcgcollectiontracker.domain.game.CardRecognizerHints
import app.tcgcollectiontracker.domain.game.SymbolBadge
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang
import app.tcgcollectiontracker.domain.model.Money
import app.tcgcollectiontracker.domain.model.PriceQuote
import app.tcgcollectiontracker.domain.pricing.PriceBroker
import java.time.Clock
import java.time.Instant

object LorcanaAttributes {
    const val INK = "ink"
    const val COST = "cost"
    const val INKWELL = "inkwell"
    const val TYPE = "type"
    const val CLASSIFICATIONS = "classifications"
    const val TEXT = "text"
    const val STRENGTH = "strength"
    const val WILLPOWER = "willpower"
    const val LORE = "lore"
    const val MOVE_COST = "move_cost"
    const val FLAVOR = "flavor_text"
    const val ARTIST = "artist"
    const val RELEASED = "released_at"
}

class LorcanaGame(override val cardDataSource: CardDataSource) : CardGame {
    override val id = GameId.LORCANA
    override val displayName = "Disney Lorcana"
    override val attributeSchema = listOf(
        AttributeDef(LorcanaAttributes.INK, "attr_ink"),
        AttributeDef(LorcanaAttributes.COST, "attr_cost"),
        AttributeDef(LorcanaAttributes.INKWELL, "attr_inkwell"),
        AttributeDef(LorcanaAttributes.TYPE, "attr_type_line"),
        AttributeDef(LorcanaAttributes.CLASSIFICATIONS, "attr_classifications"),
        AttributeDef(LorcanaAttributes.TEXT, "attr_oracle_text", textWithSymbols = true),
        AttributeDef(LorcanaAttributes.STRENGTH, "attr_strength"),
        AttributeDef(LorcanaAttributes.WILLPOWER, "attr_willpower"),
        AttributeDef(LorcanaAttributes.LORE, "attr_lore"),
        AttributeDef(LorcanaAttributes.MOVE_COST, "attr_move_cost"),
        AttributeDef(LorcanaAttributes.FLAVOR, "attr_flavor_text"),
        AttributeDef(LorcanaAttributes.ARTIST, "attr_artist"),
        AttributeDef(LorcanaAttributes.RELEASED, "attr_released"),
    )
    override val exportAttributes = listOf(
        AttributeDef(LorcanaAttributes.INK, "attr_ink", "Ink"),
        AttributeDef(LorcanaAttributes.TYPE, "attr_type_line", "Type"),
    )
    override val recognizerHints: CardRecognizerHints = LorcanaRecognizerHints
    override val traits = LorcanaTraits

    /** Lorcast has no symbol images: ink, exert, lore, strength and willpower are drawn as discs. */
    override fun symbolBadge(token: String): SymbolBadge? = BADGES[token.uppercase()]

    override val priceSource = "TCGplayer"

    private companion object {
        val BADGES = mapOf(
            "I" to SymbolBadge("⬡", 0xFF3B3B3B),
            "E" to SymbolBadge("↷", 0xFF5A5A5A),
            "L" to SymbolBadge("◆", 0xFF1E3A5F),
            "S" to SymbolBadge("✦", 0xFFB23A2E),
            "W" to SymbolBadge("⛨", 0xFF2E5EAA),
        )
    }
}

/**
 * Lorcana cards print the name in caps over the version, on the band under the art, and bottom
 * left "number/set size • language • set number", e.g. "9/204 • EN • 9".
 */
object LorcanaRecognizerHints : CardRecognizerHints {
    override val nameRegion = CardRecognizerHints.Region(0.04f, 0.53f, 0.70f, 0.62f)
    override val infoLineRegion = CardRecognizerHints.Region(0.02f, 0.955f, 0.40f, 0.995f)
    override val artRegion = CardRecognizerHints.Region(0.04f, 0.03f, 0.96f, 0.52f)

    /** "9/204 • EN • 9"; OCR reads the dots as "·", ".", "*" or "-" too. */
    private val info = Regex("""\b0*(\d{1,3}[a-z]?)\s*/\s*[A-Z0-9]{1,4}\s*[•·.*\-–]?\s*([A-Z]{2})\s*[•·.*\-–]?\s*([A-Z0-9]{1,4})\b""")
    private val numberOnly = Regex("""\b0*(\d{1,3}[a-z]?)\s*/\s*\d{1,3}\b""")

    override fun parseInfoLine(text: String): CardRecognizerHints.InfoLine? {
        val t = text.replace('O', '0').let { fixed ->
            // Only digits were meant to become zeros: put letters back in the language code.
            Regex("""([•·.*\-–]\s*)([A-Z0-9]{2})(\s*[•·.*\-–])""").replace(fixed) { m ->
                m.groupValues[1] + m.groupValues[2].replace('0', 'O') + m.groupValues[3]
            }
        }
        info.find(t)?.let { m ->
            return CardRecognizerHints.InfoLine(setCode = m.groupValues[3], collectorNumber = m.groupValues[1], langCode = m.groupValues[2].lowercase())
        }
        return numberOnly.find(t)?.let { CardRecognizerHints.InfoLine(setCode = null, collectorNumber = it.groupValues[1], langCode = null) }
    }
}

/** Lorcast's daily TCGplayer market price in USD, for normal and foil. */
class LorcastPriceBroker(
    private val source: LorcastCardDataSource,
    private val clock: Clock = Clock.systemUTC(),
) : PriceBroker {
    override val id = "lorcast-tcgplayer"
    override val displayName = "TCGplayer"
    override val currency = "USD"
    override val supportedGames = setOf(GameId.LORCANA)
    override val conditionAware = false

    override suspend fun quote(card: Card, lang: Lang, condition: Condition, finish: Finish): PriceQuote? {
        val c = source.raw(card.printingId) ?: return null
        val value = when (finish) {
            Finish.NONFOIL -> c.price("usd")
            Finish.FOIL -> c.price("usd_foil")
            else -> null
        } ?: return null
        val money = Money.parse("%.2f".format(java.util.Locale.ROOT, value), currency) ?: return null
        return PriceQuote(id, money, conditionSpecific = false, fetchedAt = Instant.now(clock), url = PriceLinks.clean(c.purchaseUris?.get("tcgplayer")))
    }
}
