package app.tcgcollectiontracker.domain.limits

import kotlinx.serialization.json.Json
import app.tcgcollectiontracker.domain.sync.SyncEntry
import app.tcgcollectiontracker.domain.sync.SyncCollection
import app.tcgcollectiontracker.domain.model.Lang
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.CardSnapshot
import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.Card

/**
 * Checks on data that arrives from outside the phone's own typing: backup files and the cloud.
 * Card data from the card sources passes them too, so they only refuse what no real card has.
 */
object StoredData {
    const val MAX_ID = 64
    const val MAX_PRINTING_ID = 128
    /**
     * Card names as the card sources write them. Typed and searched names stop at
     * [Limits.SEARCH]; a few real cards have longer names (the longest Magic name has 141).
     */
    const val CARD_NAME = 200
    const val MAX_TEXT = 4_000
    const val MAX_SHORT_TEXT = 200
    const val MAX_URL = 2_048
    const val MAX_ATTRIBUTES = 64
    const val MAX_LIST = 64
    /** The stored JSON of one card. */
    const val MAX_CARD_JSON = 64 * 1024

    private val ID = Regex("[A-Za-z0-9_-]{1,$MAX_ID}")

    /** Ids the app makes (UUIDs): letters, digits, '-' and '_'. */
    fun isId(id: String) = ID.matches(id)

    /** Throws [IllegalArgumentException] when [card] holds something no real card has. */
    fun checkCard(card: Card) {
        require(card.printingId.length in 1..MAX_PRINTING_ID && plain(card.printingId)) { "bad printing id" }
        require(card.name.isNotBlank() && card.name.length <= CARD_NAME && plain(card.name)) { "bad card name" }
        listOfNotNull(card.printedName).forEach { require(it.length <= CARD_NAME && plain(it)) { "bad printed name" } }
        for (t in listOfNotNull(card.setCode, card.setName, card.collectorNumber, card.rarity)) {
            require(t.length <= MAX_SHORT_TEXT && plain(t)) { "bad card field" }
        }
        with(card.images) {
            listOfNotNull(small, normal, large, artCrop, backNormal).forEach {
                require(it.length <= MAX_URL && it.startsWith("https://")) { "image address must be https" }
            }
            artId?.let { require(it.length <= MAX_PRINTING_ID) { "bad art id" } }
        }
        require(card.attributes.size <= MAX_ATTRIBUTES) { "too many attributes" }
        for ((key, value) in card.attributes) {
            require(key.length <= MAX_SHORT_TEXT) { "bad attribute key" }
            when (value) {
                is AttrValue.Text -> require(value.value.length <= MAX_TEXT) { "attribute too long" }
                is AttrValue.TextList -> require(value.values.size <= MAX_LIST && value.values.all { it.length <= MAX_TEXT }) { "attribute too long" }
                is AttrValue.Number -> require(value.value.isFinite()) { "bad number" }
            }
        }
    }

    /** A collection from the cloud that is safe to store: our id, a known game, a name within the limit. */
    fun isValid(c: SyncCollection): Boolean =
        isId(c.id) && (c.deleted || (c.name.length <= Limits.COLLECTION_NAME && plain(c.name) && GameId.entries.any { it.name == c.game }))

    /** A stack from the cloud that is safe to store: our ids, known values, a card that passes [checkCard]. */
    fun isValid(e: SyncEntry): Boolean {
        if (!isId(e.id) || !isId(e.collectionId)) return false
        if (e.deleted) return true
        if (e.quantity !in 1..Limits.STACK_QUANTITY) return false
        if (Lang.entries.none { it.name == e.language } || Condition.entries.none { it.name == e.condition } ||
            Finish.entries.none { it.name == e.finish }) return false
        if (e.cardJson.length > MAX_CARD_JSON || e.cardName.length > CARD_NAME) return false
        return runCatching { checkCard(CARD_JSON.decodeFromString(CardSnapshot.serializer(), e.cardJson)) }.isSuccess
    }

    private val CARD_JSON = Json { ignoreUnknownKeys = true }

    /** No control characters (line breaks are allowed in long texts only, not in these fields). */
    private fun plain(text: String) = text.none { Character.isISOControl(it) }
}
