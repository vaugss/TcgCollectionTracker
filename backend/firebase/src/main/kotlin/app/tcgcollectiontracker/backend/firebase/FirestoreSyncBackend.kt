package app.tcgcollectiontracker.backend.firebase

import android.util.Log
import app.tcgcollectiontracker.domain.sync.PendingChanges
import app.tcgcollectiontracker.domain.sync.RemoteSnapshot
import app.tcgcollectiontracker.domain.sync.SyncBackend
import app.tcgcollectiontracker.domain.sync.SyncCollection
import app.tcgcollectiontracker.domain.sync.SyncEntry
import app.tcgcollectiontracker.domain.sync.Tombstone
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * Collections in Firestore:
 * - users/{uid}/collections/{collectionId}: name, game, createdAt, updatedAt, deleted
 * - users/{uid}/collections/{collectionId}/entries/{entryId}: the stack (printing, language,
 *   condition, finish, quantity, addedAt), the card data (cardJson, cardName), updatedAt, deleted
 *
 * Deleted records stay as documents with deleted = true, so every device learns of the deletion.
 * The security rules for users/{uid}/... (docs/firebase-setup.md) let only that user at them.
 */
class FirestoreSyncBackend internal constructor(private val db: FirebaseFirestore) : SyncBackend {
    constructor() : this(FirebaseFirestore.getInstance())

    private fun collections(uid: String) = db.collection("users").document(uid).collection("collections")
    private fun entries(uid: String, collectionId: String) = collections(uid).document(collectionId).collection("entries")

    /**
     * Writes in batches without waiting for the server: Firestore keeps the writes on disk and
     * sends them when there's a connection, so this works offline too.
     */
    override suspend fun push(uid: String, changes: PendingChanges) {
        val writes = buildList<(com.google.firebase.firestore.WriteBatch) -> Unit> {
            changes.collections.forEach { c -> add { it.set(collections(uid).document(c.id), c.toMap()) } }
            changes.entries.forEach { e -> add { it.set(entries(uid, e.collectionId).document(e.id), e.toMap()) } }
            changes.deletions.forEach { t ->
                val doc = when (t.kind) {
                    Tombstone.Kind.COLLECTION -> collections(uid).document(t.id)
                    Tombstone.Kind.ENTRY -> entries(uid, t.collectionId).document(t.id)
                }
                add { it.set(doc, mapOf("deleted" to true, "updatedAt" to t.deletedAt), SetOptions.merge()) }
            }
        }
        // Firestore takes at most 500 writes per batch.
        for (chunk in writes.chunked(400)) {
            val batch = db.batch()
            chunk.forEach { it(batch) }
            batch.commit().addOnFailureListener { Log.w(TAG, "Sync write refused", it) }
        }
    }

    override suspend fun fetch(uid: String): RemoteSnapshot {
        val cols = collections(uid).get(Source.SERVER).await().documents.map { it.toCollection() }
        val ents = cols.filterNot { it.deleted }.flatMap { c ->
            entries(uid, c.id).get(Source.SERVER).await().documents.map { it.toEntry(c.id) }
        }
        return RemoteSnapshot(cols, ents)
    }

    /**
     * Listens to the collections, and to the entries of each collection that isn't deleted.
     * Each snapshot carries only what changed (everything, the first time).
     */
    override fun observe(uid: String): Flow<RemoteSnapshot> = callbackFlow {
        val entryListeners = mutableMapOf<String, ListenerRegistration>()
        val collectionListener = collections(uid).addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
            if (error != null) { close(error); return@addSnapshotListener }
            if (snap == null) return@addSnapshotListener
            val all = snap.documents.map { it.toCollection() }
            trySend(RemoteSnapshot(collections = snap.changed().map { it.toCollection() }, fromCache = snap.metadata.isFromCache,
                hasPendingWrites = snap.metadata.hasPendingWrites()))
            val live = all.filterNot { it.deleted }.map { it.id }.toSet()
            (entryListeners.keys - live).forEach { entryListeners.remove(it)?.remove() }
            (live - entryListeners.keys).forEach { id ->
                entryListeners[id] = entries(uid, id).addSnapshotListener(MetadataChanges.INCLUDE) { es, e ->
                    if (e != null) { Log.w(TAG, "Entries listener failed", e); return@addSnapshotListener }
                    if (es == null) return@addSnapshotListener
                    trySend(RemoteSnapshot(entries = es.changed().map { it.toEntry(id) }, fromCache = es.metadata.isFromCache,
                        hasPendingWrites = es.metadata.hasPendingWrites()))
                }
            }
        }
        awaitClose {
            collectionListener.remove()
            entryListeners.values.forEach { it.remove() }
        }
    }

    private fun QuerySnapshot.changed() =
        documentChanges.filter { it.type != DocumentChange.Type.REMOVED }.map { it.document }

    companion object {
        private const val TAG = "FirestoreSync"

        /** Deletes everything stored for [uid]'s collections (used when the account is deleted). */
        internal suspend fun deleteAll(db: FirebaseFirestore, uid: String) {
            val cols: CollectionReference = db.collection("users").document(uid).collection("collections")
            for (c in cols.get(Source.SERVER).await().documents) {
                val docs = c.reference.collection("entries").get(Source.SERVER).await().documents.map { it.reference } + c.reference
                for (chunk in docs.chunked(400)) {
                    val batch = db.batch()
                    chunk.forEach(batch::delete)
                    batch.commit().await()
                }
            }
        }
    }
}

private fun SyncCollection.toMap() = mapOf(
    "name" to name, "game" to game, "createdAt" to createdAt, "updatedAt" to updatedAt, "deleted" to false,
)

private fun SyncEntry.toMap() = mapOf(
    "printingId" to printingId, "language" to language, "condition" to condition, "finish" to finish,
    "quantity" to quantity, "addedAt" to addedAt, "updatedAt" to updatedAt, "cardJson" to cardJson,
    "cardName" to cardName, "deleted" to false,
)

/** A deleted record may hold only deleted and updatedAt: everything else has a default. */
private fun DocumentSnapshot.toCollection() = SyncCollection(
    id = id,
    name = getString("name").orEmpty(),
    game = getString("game") ?: "MTG",
    createdAt = getLong("createdAt") ?: 0,
    updatedAt = getLong("updatedAt") ?: 0,
    deleted = getBoolean("deleted") ?: false,
)

private fun DocumentSnapshot.toEntry(collectionId: String) = SyncEntry(
    id = id,
    collectionId = collectionId,
    printingId = getString("printingId").orEmpty(),
    language = getString("language") ?: "EN",
    condition = getString("condition") ?: "NEAR_MINT",
    finish = getString("finish") ?: "NONFOIL",
    quantity = (getLong("quantity") ?: 1).toInt().coerceAtLeast(1),
    addedAt = getLong("addedAt") ?: 0,
    updatedAt = getLong("updatedAt") ?: 0,
    cardJson = getString("cardJson") ?: "{}",
    cardName = getString("cardName").orEmpty(),
    deleted = getBoolean("deleted") ?: false,
)
