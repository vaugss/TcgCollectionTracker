package app.tcgcollectiontracker.game.mtg

import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.CardImages
import app.tcgcollectiontracker.domain.model.CardSnapshot
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang

internal object ScryfallMapper {
    /** How Scryfall's "Rotate" turns a card of [layout] to read its other half. */
    fun turnFor(layout: String?): Int = when (layout) {
        "split", "planar" -> 90
        "aftermath" -> -90
        "flip" -> 180
        else -> 0
    }

    fun toCard(c: ScryfallCard): CardSnapshot {
        val faces = c.cardFaces.orEmpty()
        val front = c.imageUris ?: faces.firstOrNull()?.imageUris
        // Double-faced cards keep images per face; the second face is the real back.
        val back = if (c.imageUris == null) faces.getOrNull(1)?.imageUris else null

        val attrs = buildMap {
            fun text(key: String, v: String?) { if (!v.isNullOrBlank()) put(key, AttrValue.Text(v)) }
            text(MtgAttributes.MANA_COST, c.manaCost ?: faces.mapNotNull { it.manaCost?.takeIf(String::isNotBlank) }.joinToString(" // ").ifBlank { null })
            text(MtgAttributes.TYPE_LINE, c.typeLine)
            putAll(typeAttributes(MtgTypeLine.parse(c.typeLine ?: faces.firstOrNull()?.typeLine)))
            text(MtgAttributes.ORACLE_TEXT, c.oracleText ?: faces.mapNotNull { it.oracleText }.joinToString("\n//\n").ifBlank { null })
            text(MtgAttributes.POWER, c.power)
            text(MtgAttributes.TOUGHNESS, c.toughness)
            text(MtgAttributes.LOYALTY, c.loyalty)
            text(MtgAttributes.ARTIST, c.artist)
            text(MtgAttributes.RELEASED, c.releasedAt)
            c.colors?.takeIf { it.isNotEmpty() }?.let { put(MtgAttributes.COLORS, AttrValue.TextList(it)) }
        }

        return CardSnapshot(
            game = GameId.MTG,
            printingId = c.id,
            name = c.name,
            printedName = c.printedName,
            lang = Lang.fromCode(c.lang),
            setCode = c.set.uppercase(),
            setName = c.setName,
            collectorNumber = c.collectorNumber,
            rarity = c.rarity,
            images = CardImages(
                small = front?.small,
                normal = front?.normal,
                large = front?.large,
                artCrop = front?.artCrop,
                artId = c.illustrationId ?: faces.firstOrNull()?.illustrationId,
                backNormal = back?.normal,
                turn = turnFor(c.layout),
            ),
            finishes = c.finishes.mapNotNull(::finish).toSet().ifEmpty { setOf(Finish.NONFOIL) },
            attributes = attrs,
        )
    }

    private fun finish(s: String): Finish? = when (s) {
        "nonfoil" -> Finish.NONFOIL
        "foil", "glossy" -> Finish.FOIL
        "etched" -> Finish.ETCHED
        else -> null
    }
}
