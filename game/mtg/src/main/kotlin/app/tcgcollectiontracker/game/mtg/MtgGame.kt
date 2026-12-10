package app.tcgcollectiontracker.game.mtg

import app.tcgcollectiontracker.domain.card.CardDataSource
import app.tcgcollectiontracker.domain.game.AttributeDef
import app.tcgcollectiontracker.domain.game.CardGame
import app.tcgcollectiontracker.domain.game.CardRecognizerHints
import app.tcgcollectiontracker.domain.game.WebLink
import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.GameId

object MtgAttributes {
    const val MANA_COST = "mana_cost"
    const val TYPE_LINE = "type_line"
    const val CARD_TYPES = "card_types"
    const val SUPERTYPES = "supertypes"
    const val SUBTYPES = "subtypes"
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
        AttributeDef(MtgAttributes.MANA_COST, "attr_mana_cost", renderAsSymbols = true),
        AttributeDef(MtgAttributes.CARD_TYPES, "attr_type_line"),
        AttributeDef(MtgAttributes.SUPERTYPES, "attr_supertype"),
        AttributeDef(MtgAttributes.ORACLE_TEXT, "attr_oracle_text", textWithSymbols = true),
        AttributeDef(MtgAttributes.POWER, "attr_power"),
        AttributeDef(MtgAttributes.TOUGHNESS, "attr_toughness"),
        AttributeDef(MtgAttributes.LOYALTY, "attr_loyalty"),
        AttributeDef(MtgAttributes.COLORS, "attr_colors"),
        AttributeDef(MtgAttributes.ARTIST, "attr_artist"),
        AttributeDef(MtgAttributes.RELEASED, "attr_released"),
    )
    /** Exports carry the full type line ("Legendary Creature — Elf Druid"). */
    override val exportAttributes = listOf(AttributeDef(MtgAttributes.TYPE_LINE, "attr_type_line", "Type"))
    override val recognizerHints: CardRecognizerHints = MtgRecognizerHints

    /** Cards saved before the type line was split only have type_line; derive the parts from it. */
    override fun symbolImageUrl(token: String): String? = MtgSymbols.imageUrl(token)

    override val priceSource = "Scryfall"

    override fun webPage(card: Card) = WebLink(
        "Scryfall",
        "https://scryfall.com/card/${card.setCode.lowercase()}/${java.net.URLEncoder.encode(card.collectorNumber, "UTF-8")}",
    )

    override fun displayAttributes(card: Card): Map<String, AttrValue> {
        if (MtgAttributes.CARD_TYPES in card.attributes) return card.attributes
        val typeLine = (card.attributes[MtgAttributes.TYPE_LINE] as? AttrValue.Text)?.value
        return card.attributes + typeAttributes(MtgTypeLine.parse(typeLine))
    }
}

/** Type line parts as attributes, each joined the way the card prints them ("Artifact Creature"). */
internal fun typeAttributes(t: MtgTypeLine?): Map<String, AttrValue> = buildMap {
    if (t == null) return@buildMap
    if (t.cardTypes.isNotEmpty()) put(MtgAttributes.CARD_TYPES, AttrValue.Text(t.cardTypes.joinToString(" ")))
    if (t.supertypes.isNotEmpty()) put(MtgAttributes.SUPERTYPES, AttrValue.Text(t.supertypes.joinToString(" ")))
    if (t.subtypes.isNotEmpty()) put(MtgAttributes.SUBTYPES, AttrValue.Text(t.subtypes.joinToString(" ")))
}

/**
 * Magic cards since 2020 print "collector number, rarity, set code, language" bottom left,
 * e.g. "0123 R" over "ONE • EN". Older cards only give the name reliably.
 */
object MtgRecognizerHints : CardRecognizerHints {
    override val nameRegion = CardRecognizerHints.Region(0.06f, 0.04f, 0.80f, 0.10f)
    override val infoLineRegion = CardRecognizerHints.Region(0.04f, 0.90f, 0.55f, 0.98f)
    override val artRegion = CardRecognizerHints.Region(0.08f, 0.11f, 0.92f, 0.55f)
    /** Right end of the type line; wide enough for the old (1993–2003) and modern frames. */
    override val setSymbolRegion = CardRecognizerHints.Region(0.78f, 0.535f, 0.95f, 0.625f)

    private val number = Regex("""\b0*(\d{1,4}[a-z★]?)(?:/\d{1,4})?\b""")
    private const val LANGS = "EN|PT|ES|DE|FR|IT|JA|KO|RU|ZHS|ZHT"
    /** "NEO • EN": the bullet makes it unmistakable. */
    private val setBulletLang = Regex("""\b([A-Z0-9]{3,5})\s*[•·*]\s*($LANGS)\b""")
    /** OCR sometimes drops the bullet; then take the last match (the info line is the lowest text). */
    private val setAndLang = Regex("""\b([A-Z0-9]{3,5})\s*[.\-]?\s*($LANGS)\b""")
    /** "0226/302": the collector number followed by the set's card count. */
    private val numberOfTotal = Regex("""\b0*(\d{1,4}[a-z★]?)\s*/\s*\d{1,4}\b""")

    /** A token that is a number apart from letter O's that OCR read for zeros ("O01/287"). */
    private val numberLike = Regex("""^[O0-9]*[0-9][O0-9]*(/[O0-9]+)?$""")

    override fun parseInfoLine(raw: String): CardRecognizerHints.InfoLine? {
        val text = raw.split(' ').joinToString(" ") { if (numberLike.matches(it)) it.replace('O', '0') else it }
        val upper = text.uppercase()
        val sl = setBulletLang.find(upper) ?: setAndLang.findAll(upper).lastOrNull()
        val num = (numberOfTotal.find(text) ?: number.find(text))?.groupValues?.get(1)
        if (sl == null && num == null) return null
        return CardRecognizerHints.InfoLine(
            setCode = sl?.groupValues?.get(1),
            collectorNumber = num,
            langCode = sl?.groupValues?.get(2)?.lowercase(),
        )
    }
}
