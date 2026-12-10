package app.tcgcollectiontracker.game.mtg

/**
 * Scryfall's symbol images (https://api.scryfall.com/symbology): the file is the symbol without
 * braces and slashes ({W/U} is WU.svg, {2/W} is 2W.svg), except {½} and {∞}.
 */
object MtgSymbols {
    private const val BASE = "https://svgs.scryfall.io/card-symbols/"
    private val special = mapOf("½" to "HALF", "∞" to "INFINITY")
    private val plain = Regex("""[A-Z0-9]+""")

    fun imageUrl(token: String): String? {
        val name = special[token] ?: token.uppercase().replace("/", "")
        return if (name in special.values || plain.matches(name)) "$BASE$name.svg" else null
    }
}
