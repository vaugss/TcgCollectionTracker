package app.cardvault.game.mtg

import app.cardvault.domain.card.CardDataSource
import app.cardvault.domain.card.CardPage
import app.cardvault.domain.model.Card
import app.cardvault.domain.model.GameId
import app.cardvault.domain.model.Lang

class ScryfallCardDataSource(private val client: ScryfallClient) : CardDataSource {
    override val game = GameId.MTG

    override suspend fun search(query: String, page: Int): CardPage {
        if (query.isBlank()) return CardPage(emptyList(), 0, false)
        val list = client.search(query.trim(), page) ?: return CardPage(emptyList(), 0, false)
        val cards = list.data.map(ScryfallMapper::toCard)
        return CardPage(cards, list.totalCards ?: cards.size, list.hasMore)
    }

    override suspend fun byPrinting(setCode: String, collectorNumber: String, lang: Lang?): Card? =
        client.cardBySetNumber(setCode, collectorNumber, lang?.takeIf { it != Lang.OTHER }?.code)
            ?.let(ScryfallMapper::toCard)

    override suspend fun byId(printingId: String): Card? = client.card(printingId)?.let(ScryfallMapper::toCard)

    override suspend fun fuzzyNamed(name: String): Card? {
        if (name.isBlank()) return null
        return client.named(name.trim())?.let(ScryfallMapper::toCard) ?: search(name).cards.firstOrNull()
    }

    override suspend fun printingsOf(name: String): List<Card> {
        val escaped = name.replace("\"", "")
        return search("!\"$escaped\"").cards
    }
}
