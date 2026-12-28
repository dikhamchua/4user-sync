package vn.foursync.data

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import vn.foursync.sync.DeleteCandidate
import vn.foursync.sync.Digest
import vn.foursync.sync.ErrorCode
import vn.foursync.sync.Folder
import vn.foursync.sync.Group
import vn.foursync.sync.SyncError
import vn.foursync.sync.item

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorageTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Test fun `groups survive a restart`() {
        val group = Group("g", "a", "Gia đình", listOf(Folder("1", "Zalo", "Pictures/Zalo")), deleteAfter = true)
        Settings(context).saveGroup(group)
        assertEquals(listOf(group), Settings(context).groups)
        Settings(context).removeGroup("g")
        assertTrue(Settings(context).groups.isEmpty())
    }

    @Test fun `a checksum is forgotten when the file changes`() {
        val digests = Database.get(context).digests
        val a = item("a")
        digests.save(a, Digest("x", 5))
        assertEquals(Digest("x", 5), digests.find(a))
        assertNull(digests.find(a.copy(version = 2)))
        assertNull(digests.find(a.copy(size = 9)))
    }

    @Test fun `the delete queue keeps every detail`() {
        val deletes = Database.get(context).deletes
        val candidate = DeleteCandidate("g", item("q"), "sha")
        deletes.add(listOf(candidate))
        assertEquals(listOf(candidate), deletes.all())
        deletes.remove(listOf(candidate.item.uri))
        assertTrue(deletes.all().isEmpty())
    }

    @Test fun `the shared log has codes but neither key nor server address`() {
        Settings(context).saveServer("http://nas.example.ts.net:2283", "SECRETKEY123", "3.4.3")
        Database.get(context).log.error(SyncError(ErrorCode.TIMEOUT, "failed nas.example.ts.net SECRETKEY123"), "a.jpg")
        val text = LogExport(context).text()
        assertTrue(text, "NET-02 | a.jpg" in text)
        assertFalse(text, "SECRETKEY123" in text || "nas.example" in text)
    }
}
