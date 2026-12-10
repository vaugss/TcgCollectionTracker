package app.tcgcollectiontracker.domain.sync

/**
 * A collection as it travels to and from the cloud. [updatedAt] (epoch millis, set by the device
 * that made the change) decides conflicts: the later change wins. A deleted collection stays as
 * a record with [deleted] set, so other devices learn to delete it too.
 */
data class SyncCollection(
    val id: String,
    val name: String,
    val game: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
)

/**
 * One owned stack as it travels to and from the cloud. Scan photos stay on the phone that took
 * them and prices are fetched by each phone, so neither is part of it. [cardJson] is the card's
 * catalog data, so another phone can show the card before it has looked it up.
 */
data class SyncEntry(
    val id: String,
    val collectionId: String,
    val printingId: String,
    val language: String,
    val condition: String,
    val finish: String,
    val quantity: Int,
    val addedAt: Long,
    val updatedAt: Long,
    val cardJson: String,
    val cardName: String,
    val deleted: Boolean = false,
)

/** A local deletion that the cloud doesn't know about yet. */
data class Tombstone(val id: String, val kind: Kind, val collectionId: String, val deletedAt: Long) {
    enum class Kind { COLLECTION, ENTRY }
}

/** Local changes waiting to go up for one account. */
data class PendingChanges(
    val collections: List<SyncCollection> = emptyList(),
    val entries: List<SyncEntry> = emptyList(),
    val deletions: List<Tombstone> = emptyList(),
) {
    val isEmpty get() = collections.isEmpty() && entries.isEmpty() && deletions.isEmpty()
    val size get() = collections.size + entries.size + deletions.size
}

/**
 * What the cloud holds, or what changed there. [fromCache] is true when it came from the
 * backend's offline copy (no connection); [hasPendingWrites] when some of our pushes haven't
 * reached the server yet.
 */
data class RemoteSnapshot(
    val collections: List<SyncCollection> = emptyList(),
    val entries: List<SyncEntry> = emptyList(),
    val fromCache: Boolean = false,
    val hasPendingWrites: Boolean = false,
)
