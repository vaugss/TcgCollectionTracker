package app.tcgcollectiontracker.game.fab

import app.tcgcollectiontracker.domain.card.CardDataSource
import app.tcgcollectiontracker.domain.game.AttributeDef
import app.tcgcollectiontracker.domain.game.CardGame
import app.tcgcollectiontracker.domain.game.CardRecognizerHints
import app.tcgcollectiontracker.domain.game.SymbolBadge
import app.tcgcollectiontracker.domain.game.WebLink
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.GameId
import java.net.URLEncoder

object FabAttributes {
    const val TYPE = "type"
    const val PITCH = "pitch"
    const val COST = "cost"
    const val POWER = "power"
    const val DEFENSE = "defense"
    const val LIFE = "life"
    const val INTELLECT = "intellect"
    const val TEXT = "text"
    const val FLAVOR = "flavor_text"
    const val PRINT_RUN = "print_run"
    const val ARTIST = "artist"
    const val RELEASED = "released_at"
}

class FabGame(override val cardDataSource: CardDataSource) : CardGame {
    override val id = GameId.FAB
    override val displayName = "Flesh and Blood"
    override val attributeSchema = listOf(
        AttributeDef(FabAttributes.TYPE, "attr_type_line"),
        AttributeDef(FabAttributes.PITCH, "attr_pitch"),
        AttributeDef(FabAttributes.COST, "attr_cost"),
        AttributeDef(FabAttributes.POWER, "attr_power"),
        AttributeDef(FabAttributes.DEFENSE, "attr_defense"),
        AttributeDef(FabAttributes.LIFE, "attr_life"),
        AttributeDef(FabAttributes.INTELLECT, "attr_intellect"),
        AttributeDef(FabAttributes.TEXT, "attr_oracle_text", textWithSymbols = true),
        AttributeDef(FabAttributes.FLAVOR, "attr_flavor_text"),
        AttributeDef(FabAttributes.PRINT_RUN, "attr_print_run"),
        AttributeDef(FabAttributes.ARTIST, "attr_artist"),
        AttributeDef(FabAttributes.RELEASED, "attr_released"),
    )
    override val exportAttributes = listOf(
        AttributeDef(FabAttributes.TYPE, "attr_type_line", "Type"),
        AttributeDef(FabAttributes.PITCH, "attr_pitch", "Pitch"),
        AttributeDef(FabAttributes.PRINT_RUN, "attr_print_run", "Print run"),
    )
    override val recognizerHints: CardRecognizerHints = FabRecognizerHints

    /** Resource, power, defense, life, intellect, tap and untap, as small discs. */
    override fun symbolBadge(token: String): SymbolBadge? = SYMBOLS[token]

    /** Fabrary's card search for the name, without the pitch color the app adds. */
    override fun webPage(card: Card) = WebLink(
        "Fabrary",
        "https://fabrary.net/cards?query=" + URLEncoder.encode(card.name.substringBefore(" ("), "UTF-8").replace("+", "%20"),
    )

    private companion object {
        val SYMBOLS = mapOf(
            "r" to SymbolBadge("●", 0xFFC9302C),
            "p" to SymbolBadge("⚔", 0xFFD4A017, textColor = 0xFF222222),
            "d" to SymbolBadge("⛨", 0xFF5B6770),
            "h" to SymbolBadge("♥", 0xFF2E7D32),
            "I" to SymbolBadge("✦", 0xFF1F5FA8),
            "t" to SymbolBadge("↷", 0xFF4A4A4A),
            "u" to SymbolBadge("↶", 0xFF4A4A4A),
        )
    }
}

/**
 * Flesh and Blood prints the name across the top and its code, set and number in one ("WTR159"),
 * bottom left beside the rarity.
 */
object FabRecognizerHints : CardRecognizerHints {
    override val nameRegion = CardRecognizerHints.Region(0.18f, 0.035f, 0.82f, 0.11f)
    override val infoLineRegion = CardRecognizerHints.Region(0.04f, 0.935f, 0.55f, 0.99f)
    override val artRegion = CardRecognizerHints.Region(0.06f, 0.11f, 0.94f, 0.55f)

    private val code = Regex("""\b([A-Z0-9]{3}) ?([0-9OD]{3})\b""")

    override fun parseInfoLine(text: String): CardRecognizerHints.InfoLine? {
        val m = code.findAll(text.uppercase()).firstOrNull { it.groupValues[1].any(Char::isLetter) } ?: return null
        return CardRecognizerHints.InfoLine(
            setCode = m.groupValues[1],
            collectorNumber = m.groupValues[2].replace('O', '0').replace('D', '0'),
            langCode = null,
        )
    }
}
