package app.tcgcollectiontracker.domain.sync

import kotlinx.coroutines.flow.Flow

/**
 * The sync side of the local database (Room on Android). Collections belong to an account
 * ("owner") once they are synced; collections without one stay on this phone.
 */
interface SyncStore {
    /** Runs [block] as one database transaction. */
    suspend fun <T> transaction(block: suspend () -> T): T

    /** When the local collection [id] last changed, or null if there is none. */
    suspend fun collectionUpdatedAt(id: String): Long?
    suspend fun entryUpdatedAt(id: String): Long?
    /** When [id] was deleted here, if that deletion hasn't been pushed yet. */
    suspend fun tombstoneAt(id: String): Long?

    /** Stores a collection that came from the cloud for [uid]; it isn't pushed back. */
    suspend fun saveRemoteCollection(uid: String, collection: SyncCollection)
    /** Stores an entry that came from the cloud, keeping this phone's scan photos for it. */
    suspend fun saveRemoteEntry(entry: SyncEntry)
    /** Deletes because the cloud did; returns the scan photos that are no longer used. */
    suspend fun deleteCollection(id: String): List<String>
    suspend fun deleteEntry(id: String): List<String>
    suspend fun clearTombstone(id: String)

    /** Changes made here to [uid]'s collections that the cloud doesn't have yet. */
    suspend fun pending(uid: String): PendingChanges
    /** How many changes are waiting, updated as they happen. */
    fun observePendingCount(uid: String): Flow<Int>
    /** Marks [pushed] as sent, except rows changed again since. */
    suspend fun markPushed(pushed: PendingChanges)

    /** Collections on this phone with no account that the user hasn't chosen to keep local. */
    fun observeUnclaimedCount(): Flow<Int>
    /** Gives those collections to [uid], so they upload. */
    suspend fun claimUnclaimed(uid: String)
    /** Keeps them on this phone only; the question isn't asked again for them. */
    suspend fun keepUnclaimedLocal()

    /** [uid] is gone (account deleted): its collections stay on this phone, unclaimed again. */
    suspend fun releaseAccount(uid: String)
}
