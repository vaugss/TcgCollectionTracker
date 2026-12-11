package app.tcgcollectiontracker.domain.sync

import app.tcgcollectiontracker.domain.limits.StoredData
import app.tcgcollectiontracker.domain.storage.ImageStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where syncing stands, for the screens. */
sealed interface SyncStatus {
    /** The build has no cloud backend. */
    data object Unavailable : SyncStatus
    data object SignedOut : SyncStatus
    data object Syncing : SyncStatus
    /** Everything is up to date as of [at] (epoch millis). */
    data class Synced(val at: Long) : SyncStatus
    /** No connection; changes wait. [lastSynced] is null if this session hasn't synced yet. */
    data class Offline(val lastSynced: Long?) : SyncStatus
}

/**
 * Keeps the signed-in account's collections in step with the cloud, offline-first: the local
 * database is what the app shows and edits, and this pushes its changes up and stores the
 * cloud's changes locally ([SyncMerge] settles conflicts). While someone is signed in it listens
 * to the cloud, so other devices' changes arrive on their own, and pushes local changes shortly
 * after they're made.
 */
class SyncEngine(
    private val store: SyncStore,
    private val backend: SyncBackend,
    /** The signed-in account's id, null when signed out. */
    private val account: Flow<String?>,
    private val images: ImageStore,
    /** Called with the collections the cloud changed, e.g. to fold duplicate entries together. */
    private val afterRemoteChange: suspend (Set<String>) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    private val pushDelayMillis: Long = 1_500,
) {
    private val _status = MutableStateFlow<SyncStatus>(if (backend.available) SyncStatus.SignedOut else SyncStatus.Unavailable)
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    @Volatile private var uid: String? = null
    private var lastSynced: Long? = null
    /** Held while pushing, applying remote changes, or while something else must not be synced half-done. */
    private val pushing = Mutex()

    /** Follows the signed-in account until [scope] ends. */
    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope): Job = scope.launch {
        if (!backend.available) return@launch
        account.distinctUntilChanged().collectLatest { id ->
            uid = id
            lastSynced = null
            if (id == null) {
                _status.value = SyncStatus.SignedOut
                return@collectLatest
            }
            _status.value = SyncStatus.Syncing
            coroutineScope {
                launch {
                    backend.observe(id)
                        .catch { e -> if (e is CancellationException) throw e; _status.value = SyncStatus.Offline(lastSynced) }
                        .collect { snapshot ->
                            applyRemote(id, snapshot)
                            _status.value = when {
                                snapshot.fromCache -> SyncStatus.Offline(lastSynced)
                                snapshot.hasPendingWrites -> SyncStatus.Syncing
                                else -> SyncStatus.Synced(clock()).also { lastSynced = it.at }
                            }
                        }
                }
                launch {
                    store.observePendingCount(id).debounce(pushDelayMillis).filter { it > 0 }.collect {
                        try { push(id) } catch (e: CancellationException) { throw e } catch (_: Exception) {
                            _status.value = SyncStatus.Offline(lastSynced)
                        }
                    }
                }
            }
        }
    }

    /**
     * Pushes what's waiting and fetches everything from the server. Returns false when that
     * couldn't be done (signed out, no backend or no connection).
     */
    suspend fun syncNow(): Boolean {
        val id = uid ?: return false
        if (!backend.available) return false
        _status.value = SyncStatus.Syncing
        return try {
            push(id)
            applyRemote(id, backend.fetch(id))
            _status.value = SyncStatus.Synced(clock()).also { lastSynced = it.at }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _status.value = SyncStatus.Offline(lastSynced)
            false
        }
    }

    /** Collections on this phone that no account has yet, and the user hasn't kept local. */
    fun unclaimedCount(): Flow<Int> = store.observeUnclaimedCount()

    /** Uploads the unclaimed collections to the signed-in account. */
    suspend fun uploadLocalCollections() {
        val id = uid ?: return
        store.claimUnclaimed(id)
    }

    suspend fun keepLocalCollections() = store.keepUnclaimedLocal()

    /** After [uid]'s account is deleted, its collections on this phone no longer belong to it. */
    suspend fun forgetAccount(uid: String) = store.releaseAccount(uid)

    /**
     * Runs [block] with sync on hold: nothing is pushed and no remote change is applied until it
     * ends. For work that passes through states the cloud must never see, like a restore that
     * deletes collections and then puts them back.
     */
    suspend fun <T> pauseWhile(block: suspend () -> T): T = pushing.withLock { block() }

    internal suspend fun push(uid: String) = pushing.withLock {
        val changes = store.pending(uid)
        if (changes.isEmpty) return@withLock
        backend.push(uid, changes)
        store.markPushed(changes)
    }

    /** Stores [snapshot]'s changes locally; returns the ids of the collections that changed. */
    suspend fun applyRemote(uid: String, snapshot: RemoteSnapshot): Set<String> = pushing.withLock { applyRemoteLocked(uid, snapshot) }

    private suspend fun applyRemoteLocked(uid: String, snapshot: RemoteSnapshot): Set<String> {
        val unusedPhotos = mutableListOf<String>()
        val changed = mutableSetOf<String>()
        store.transaction {
            // Anything the cloud holds that this app couldn't have written is left out.
            for (remote in snapshot.collections) {
                if (!StoredData.isValid(remote)) continue
                val tombstone = store.tombstoneAt(remote.id)
                val action = SyncMerge.decide(store.collectionUpdatedAt(remote.id), tombstone, remote.updatedAt, remote.deleted)
                when (action) {
                    SyncMerge.Action.SAVE -> store.saveRemoteCollection(uid, remote)
                    SyncMerge.Action.DELETE -> unusedPhotos += store.deleteCollection(remote.id)
                    SyncMerge.Action.KEEP_LOCAL -> continue
                }
                if (tombstone != null) store.clearTombstone(remote.id)
                changed += remote.id
            }
            for (remote in snapshot.entries) {
                if (!StoredData.isValid(remote)) continue
                // Entries of a collection this phone doesn't have (deleted, or not arrived) wait.
                if (store.collectionUpdatedAt(remote.collectionId) == null) continue
                val tombstone = store.tombstoneAt(remote.id)
                val action = SyncMerge.decide(store.entryUpdatedAt(remote.id), tombstone, remote.updatedAt, remote.deleted)
                when (action) {
                    SyncMerge.Action.SAVE -> store.saveRemoteEntry(remote)
                    SyncMerge.Action.DELETE -> unusedPhotos += store.deleteEntry(remote.id)
                    SyncMerge.Action.KEEP_LOCAL -> continue
                }
                if (tombstone != null) store.clearTombstone(remote.id)
                changed += remote.collectionId
            }
        }
        for (path in unusedPhotos.distinct()) {
            try { images.delete(path) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
        if (changed.isNotEmpty()) afterRemoteChange(changed)
        return changed
    }
}
