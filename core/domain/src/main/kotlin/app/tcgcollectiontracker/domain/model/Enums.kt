package app.tcgcollectiontracker.domain.model

import kotlinx.serialization.Serializable

/** Card games the app knows about. A game is only usable once a [app.tcgcollectiontracker.domain.game.CardGame] is registered for it. */
@Serializable
enum class GameId { MTG, POKEMON, FAB, LORCANA }

/**
 * Card condition on the European (Cardmarket) scale, the finest-grained scale in common use.
 * [usGrade] maps it to the TCGplayer scale for US price brokers.
 */
@Serializable
enum class Condition(val code: String, val usGrade: String) {
    MINT("M", "NM"),
    NEAR_MINT("NM", "NM"),
    EXCELLENT("EX", "LP"),
    GOOD("GD", "LP"),
    LIGHT_PLAYED("LP", "MP"),
    PLAYED("PL", "HP"),
    POOR("PO", "DMG"),
}

/**
 * How a copy is printed. Games name them their own way: Pokémon's holo is [FOIL], Flesh and
 * Blood's rainbow foil is [FOIL]; [REVERSE_HOLO] is Pokémon's, [COLD_FOIL] and [GOLD_FOIL] are
 * Flesh and Blood's. New values go at the end: the name is what's stored and synced.
 */
@Serializable
enum class Finish { NONFOIL, FOIL, ETCHED, REVERSE_HOLO, COLD_FOIL, GOLD_FOIL }

/** Printed language of a physical card. [code] follows Scryfall's language codes. */
@Serializable
enum class Lang(val code: String) {
    EN("en"), PT("pt"), ES("es"), DE("de"), FR("fr"), IT("it"),
    JA("ja"), KO("ko"), RU("ru"), ZHS("zhs"), ZHT("zht"), OTHER("other");

    companion object {
        fun fromCode(code: String?): Lang = entries.firstOrNull { it.code == code } ?: OTHER
    }
}
