package app.tcgcollectiontracker.domain.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * The cloud copy of one account's collections. Implemented with Firestore in backend:firebase;
 * [None] when the build has no backend.
 */
interface SyncBackend {
    /** False for [None]: there is nowhere to sync to. */
    val available: Boolean get() = true

    /**
     * Sends [changes] for account [uid]. Returns once the backend has them; it may still be
     * delivering them to the server (Firestore keeps them on disk while offline).
     */
    suspend fun push(uid: String, changes: PendingChanges)

    /** Everything the cloud holds for [uid], asked from the server (fails offline). */
    suspend fun fetch(uid: String): RemoteSnapshot

    /** The cloud copy for [uid]: first all of it, then again whenever it changes. */
    fun observe(uid: String): Flow<RemoteSnapshot>

    object None : SyncBackend {
        override val available = false
        override suspend fun push(uid: String, changes: PendingChanges) = Unit
        override suspend fun fetch(uid: String) = RemoteSnapshot()
        override fun observe(uid: String): Flow<RemoteSnapshot> = emptyFlow()
    }
}
