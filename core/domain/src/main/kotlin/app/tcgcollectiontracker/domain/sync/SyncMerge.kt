package app.tcgcollectiontracker.domain.sync

/**
 * Last write wins, per collection and per entry: of a local and a remote version of the same
 * record, the one changed later is kept. Deletions count as changes (tombstones), so a delete
 * newer than an edit removes the record everywhere, and an edit newer than a delete brings it back.
 */
object SyncMerge {
    enum class Action {
        /** Store the remote version here. */
        SAVE,
        /** Delete the record here too. */
        DELETE,
        /** Keep what this phone has; if it is newer it will be pushed. */
        KEEP_LOCAL,
    }

    /**
     * What to do with a remote record changed at [remoteUpdatedAt], given the local one's
     * [localUpdatedAt] (null when there is none) and [tombstoneAt] when this phone deleted it and
     * hasn't told the cloud yet. On a tie the local version stays.
     */
    fun decide(localUpdatedAt: Long?, tombstoneAt: Long?, remoteUpdatedAt: Long, remoteDeleted: Boolean): Action {
        if (tombstoneAt != null && tombstoneAt >= remoteUpdatedAt) return Action.KEEP_LOCAL
        if (remoteDeleted) {
            return if (localUpdatedAt != null && localUpdatedAt <= remoteUpdatedAt) Action.DELETE else Action.KEEP_LOCAL
        }
        return if (localUpdatedAt == null || remoteUpdatedAt > localUpdatedAt) Action.SAVE else Action.KEEP_LOCAL
    }
}
