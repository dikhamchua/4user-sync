package vn.foursync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteGuardTest {
    private val a = item("a")
    private val library = FakeLibrary(linkedMapOf(a to byteArrayOf(1)))
    private val server = FakeServer().apply { stored["s"] = Stored("asset", false) }
    private val deletes = FakeDeletes().apply { add(listOf(DeleteCandidate("g", a, "s"))) }
    private val guard = DeleteGuard(library, server, deletes, FakeLog())
    private val groups = listOf(Group("g", "album", "A", emptyList(), deleteAfter = true))

    @Test fun `allows a file that is unchanged and still stored`() = assertEquals(listOf(a), guard.deletable(groups))

    @Test fun `refuses when the server lost the file or moved it to the trash`() {
        server.stored["s"] = Stored("asset", true)
        assertTrue(guard.deletable(groups).isEmpty())
        assertTrue(deletes.queue.isEmpty())
    }

    @Test fun `refuses a file edited after the upload`() {
        library.files.clear()
        library.files[a.copy(version = 2)] = byteArrayOf(2)
        assertTrue(guard.deletable(groups).isEmpty())
    }

    @Test fun `refuses after the group was switched to upload only or removed`() {
        assertTrue(guard.deletable(groups.map { it.copy(deleteAfter = false) }).isEmpty())
        assertTrue(guard.deletable(emptyList()).isEmpty())
    }

    @Test fun `without a server nothing may be deleted and the queue stays`() {
        server.beforeCheck = { throw SyncError(ErrorCode.NETWORK_LOST) }
        assertThrows(SyncError::class.java) { guard.deletable(groups) }
        assertEquals(1, deletes.queue.size)
    }

    @Test fun `a declined dialog keeps the queue, a deleted file leaves it`() {
        assertEquals(0, guard.recordDeleted(listOf(a)))
        assertEquals(1, deletes.queue.size)
        library.files.clear()
        assertEquals(1, guard.recordDeleted(listOf(a)))
        assertTrue(deletes.queue.isEmpty())
    }
}
