package app.tcgcollectiontracker.game.mtg

import app.tcgcollectiontracker.domain.limits.StoredData
import app.tcgcollectiontracker.domain.limits.TextInput
import app.tcgcollectiontracker.domain.limits.Limits
import app.tcgcollectiontracker.domain.card.CardDataSource
import app.tcgcollectiontracker.domain.card.CardPage
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang

class ScryfallCardDataSource(private val client: ScryfallClient) : CardDataSource {
    override val game = GameId.MTG

    override suspend fun search(query: String, page: Int): CardPage {
        val query = TextInput.clean(query, Limits.SEARCH)
        if (query.isBlank()) return CardPage(emptyList(), 0, false)
        val list = client.search(query.trim(), page) ?: return CardPage(emptyList(), 0, false)
        val cards = list.data.filter { it.isPaper }.map(ScryfallMapper::toCard)
        return CardPage(cards, list.totalCards ?: cards.size, list.hasMore)
    }

    override suspend fun byPrinting(setCode: String, collectorNumber: String, lang: Lang?): Card? =
        client.cardBySetNumber(setCode, collectorNumber, lang?.takeIf { it != Lang.OTHER }?.code)
            ?.takeIf { it.isPaper }?.let(ScryfallMapper::toCard)

    override suspend fun byId(printingId: String): Card? = client.card(printingId)?.takeIf { it.isPaper }?.let(ScryfallMapper::toCard)

    override suspend fun fuzzyNamed(name: String): Card? {
        val name = TextInput.clean(name, Limits.SEARCH)
        if (name.isBlank()) return null
        val named = client.named(name)
        return when {
            named == null -> search(name).cards.firstOrNull()
            named.isPaper -> ScryfallMapper.toCard(named)
            // Scryfall picked a digital-only printing: take a paper printing of that card instead.
            else -> printingsOf(named.name).firstOrNull()
        }
    }

    override suspend fun printingsOf(name: String): List<Card> {
        val escaped = TextInput.clean(name, StoredData.CARD_NAME).replace("\"", "")
        return search("!\"$escaped\"").cards
    }
}
