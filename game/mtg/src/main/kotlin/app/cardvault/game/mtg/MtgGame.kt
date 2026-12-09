package app.cardvault.game.mtg

import app.cardvault.domain.card.CardDataSource
import app.cardvault.domain.game.AttributeDef
import app.cardvault.domain.game.CardGame
import app.cardvault.domain.game.CardRecognizerHints
import app.cardvault.domain.model.GameId

object MtgAttributes {
    const val MANA_COST = "mana_cost"
    const val TYPE_LINE = "type_line"
    const val ORACLE_TEXT = "oracle_text"
    const val POWER = "power"
    const val TOUGHNESS = "toughness"
    const val LOYALTY = "loyalty"
    const val COLORS = "colors"
    const val ARTIST = "artist"
    const val RELEASED = "released_at"
}

class MtgGame(override val cardDataSource: CardDataSource) : CardGame {
    override val id = GameId.MTG
    override val displayName = "Magic: The Gathering"
    override val attributeSchema = listOf(
        AttributeDef(MtgAttributes.MANA_COST, "attr_mana_cost"),
        AttributeDef(MtgAttributes.TYPE_LINE, "attr_type_line"),
        AttributeDef(MtgAttributes.ORACLE_TEXT, "attr_oracle_text"),
        AttributeDef(MtgAttributes.POWER, "attr_power"),
        AttributeDef(MtgAttributes.TOUGHNESS, "attr_toughness"),
        AttributeDef(MtgAttributes.LOYALTY, "attr_loyalty"),
        AttributeDef(MtgAttributes.COLORS, "attr_colors"),
        AttributeDef(MtgAttributes.ARTIST, "attr_artist"),
        AttributeDef(MtgAttributes.RELEASED, "attr_released"),
    )
    override val recognizerHints: CardRecognizerHints = MtgRecognizerHints
}

/**
 * Magic cards since 2020 print "collector number, rarity, set code, language" bottom left,
 * e.g. "0123 R" over "ONE • EN". Older cards only give the name reliably.
 */
object MtgRecognizerHints : CardRecognizerHints {
    override val nameRegion = CardRecognizerHints.Region(0.06f, 0.04f, 0.80f, 0.10f)
    override val infoLineRegion = CardRecognizerHints.Region(0.04f, 0.90f, 0.55f, 0.98f)

    private val number = Regex("""\b0*(\d{1,4}[a-z★]?)(?:/\d{1,4})?\b""")
    private val setAndLang = Regex("""\b([A-Z0-9]{3,5})\s*[•·.\-*]?\s*(EN|PT|ES|DE|FR|IT|JA|KO|RU|ZHS|ZHT)\b""")

    override fun parseInfoLine(text: String): CardRecognizerHints.InfoLine? {
        val upper = text.uppercase()
        val sl = setAndLang.find(upper)
        val num = number.find(text)?.groupValues?.get(1)
        if (sl == null && num == null) return null
        return CardRecognizerHints.InfoLine(
            setCode = sl?.groupValues?.get(1),
            collectorNumber = num,
            langCode = sl?.groupValues?.get(2)?.lowercase(),
        )
    }
}
