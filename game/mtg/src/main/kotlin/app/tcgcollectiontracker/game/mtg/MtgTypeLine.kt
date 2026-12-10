package app.tcgcollectiontracker.game.mtg

/**
 * Splits a Scryfall type line such as "Legendary Planeswalker — Teferi" into supertypes
 * (Legendary), card types (Planeswalker) and subtypes (Teferi). Multi-face cards
 * ("Creature — Human // Land") use the front face.
 */
data class MtgTypeLine(
    val supertypes: List<String>,
    val cardTypes: List<String>,
    val subtypes: List<String>,
) {
    companion object {
        private val SUPERTYPES = setOf("Basic", "Legendary", "Ongoing", "Snow", "World", "Elite", "Host")

        fun parse(typeLine: String?): MtgTypeLine? {
            val front = typeLine?.substringBefore("//")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val dash = Regex("""\s+[—-]\s+""").find(front)
            val left = if (dash != null) front.substring(0, dash.range.first) else front
            val right = if (dash != null) front.substring(dash.range.last + 1) else ""
            val words = left.split(Regex("""\s+""")).filter(String::isNotBlank)
            return MtgTypeLine(
                supertypes = words.filter { it in SUPERTYPES },
                cardTypes = words.filterNot { it in SUPERTYPES },
                subtypes = right.split(Regex("""\s+""")).filter(String::isNotBlank),
            )
        }
    }
}
