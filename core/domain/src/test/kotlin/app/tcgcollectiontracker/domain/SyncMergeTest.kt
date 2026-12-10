package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.sync.SyncMerge
import app.tcgcollectiontracker.domain.sync.SyncMerge.Action.*
import kotlin.test.Test
import kotlin.test.assertEquals

class SyncMergeTest {
    private fun decide(local: Long?, remote: Long, deleted: Boolean = false, tombstone: Long? = null) =
        SyncMerge.decide(local, tombstone, remote, deleted)

    @Test fun `a record this phone doesn't have is stored`() = assertEquals(SAVE, decide(null, 5))

    @Test fun `the later change wins`() {
        assertEquals(SAVE, decide(local = 5, remote = 6))
        assertEquals(KEEP_LOCAL, decide(local = 7, remote = 6))
    }

    @Test fun `on a tie this phone's version stays`() = assertEquals(KEEP_LOCAL, decide(local = 6, remote = 6))

    @Test fun `a remote delete newer than the local edit deletes here`() {
        assertEquals(DELETE, decide(local = 5, remote = 6, deleted = true))
        assertEquals(DELETE, decide(local = 6, remote = 6, deleted = true))
    }

    @Test fun `a local edit newer than the remote delete survives`() =
        assertEquals(KEEP_LOCAL, decide(local = 7, remote = 6, deleted = true))

    @Test fun `a remote delete of something this phone never had changes nothing`() =
        assertEquals(KEEP_LOCAL, decide(local = null, remote = 6, deleted = true))

    @Test fun `a local delete newer than the remote edit wins`() =
        assertEquals(KEEP_LOCAL, decide(local = null, remote = 6, tombstone = 8))

    @Test fun `a remote edit newer than the local delete brings the record back`() =
        assertEquals(SAVE, decide(local = null, remote = 9, tombstone = 8))
}
