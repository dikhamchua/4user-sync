package vn.foursync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SyncEngineTest {
    private val library = FakeLibrary()
    private val server = FakeServer()
    private val digests = FakeDigests()
    private val deletes = FakeDeletes()
    private val log = FakeLog()
    private var stop = false
    private val group = Group("g", "album", "A", listOf(Folder("1", "f", "f")), deleteAfter = true)

    private fun files(vararg names: String) = names.map { n -> item(n).also { library.files[it] = n.toByteArray() } }
    /** One file at a time unless a test is about several. */
    private fun run(g: Group = group, parallel: Int = 1) = SyncEngine(library, server, digests, deletes, log, { stop }, {}, {}, parallel).run(listOf(g))

    @Test fun `uploads, adds to the album and allows deletion`() {
        files("a", "b")
        val s = run()
        assertEquals(Summary(uploaded = 2), s)
        assertEquals(2, server.album.size)
        assertEquals(2, deletes.queue.size)
    }

    @Test fun `upload only never allows deletion`() {
        files("a")
        assertEquals(1, run(group.copy(deleteAfter = false)).uploaded)
        assertTrue(deletes.queue.isEmpty())
    }

    @Test fun `a file already on the server is not sent again but joins the album`() {
        files("a")
        server.stored[sha1("a".toByteArray())] = Stored("old", false)
        server.beforeUpload = { error("must not upload") }
        assertEquals(Summary(existing = 1), run())
        assertEquals(setOf("old"), server.album)
        assertEquals(1, deletes.queue.size)
    }

    @Test fun `the same picture in two folders is sent once and both copies count`() {
        library.files[item("x")] = byteArrayOf(1)
        library.files[item("y")] = byteArrayOf(1)
        var uploads = 0
        server.beforeUpload = { uploads++ }
        run()
        assertEquals(1, uploads)
        assertEquals(2, deletes.queue.size)
    }

    @Test fun `no deletion when the server does not confirm`() {
        files("a")
        server.keepsFiles = false
        assertEquals(1, run().failed)
        assertEquals(ErrorCode.NOT_CONFIRMED, log.errors.single().first)
        assertTrue(deletes.queue.isEmpty())
    }

    @Test fun `no deletion when the server copy is in the trash`() {
        files("a")
        server.stored[sha1("a".toByteArray())] = Stored("old", true)
        run()
        assertEquals(ErrorCode.IN_TRASH, log.errors.single().first)
        assertTrue(deletes.queue.isEmpty())
    }

    @Test fun `no deletion when the album refuses the file`() {
        files("a")
        server.acceptsIntoAlbum = false
        run()
        assertEquals(ErrorCode.NOT_IN_ALBUM, log.errors.single().first)
        assertTrue(deletes.queue.isEmpty())
    }

    @Test fun `a short network drop is retried`() {
        files("a")
        var drops = 3
        server.beforeUpload = { if (drops-- > 0) throw SyncError(ErrorCode.NETWORK_LOST) }
        assertEquals(Summary(uploaded = 1), run())
    }

    @Test fun `says it waits for the network until the server answers again`() {
        files("a")
        var drops = 2
        server.beforeUpload = { if (drops-- > 0) throw SyncError(ErrorCode.NETWORK_LOST) }
        val seen = mutableListOf<Boolean>()
        SyncEngine(library, server, digests, deletes, log, { false }, { p -> seen += p.waiting }, {}, parallel = 1).run(listOf(group))
        val changes = seen.filterIndexed { i, waiting -> i == 0 || waiting != seen[i - 1] }
        assertEquals(listOf(false, true, false), changes)
    }

    @Test fun `a long network loss stops the run and the next run continues without reading files again`() {
        files("a", "b")
        server.beforeUpload = { if (it.name == "b") throw SyncError(ErrorCode.NETWORK_LOST) }
        assertEquals(ErrorCode.NETWORK_LOST, run().stopped?.code)
        assertTrue(deletes.queue.isEmpty())
        server.beforeUpload = { assertEquals("b", it.name) }
        library.opened = 0
        assertEquals(Summary(uploaded = 1, existing = 1), run())
        assertEquals(1, library.opened) // only to send b
        assertEquals(2, deletes.queue.size)
    }

    @Test fun `one unreadable file does not stop the others`() {
        val (a, _) = files("a", "b")
        server.beforeUpload = { if (it == a) throw SyncError(ErrorCode.FILE_CHANGED) }
        val s = run()
        assertEquals(1 to 1, s.uploaded to s.failed)
        assertNull(s.stopped)
        assertEquals("b", deletes.queue.values.single().item.name)
    }

    @Test fun `many failures in a row stop the run`() {
        files("a", "b", "c", "d", "e", "f", "g")
        server.beforeUpload = { throw SyncError(ErrorCode.SERVER_ERROR) }
        val s = run()
        assertEquals(ErrorCode.TOO_MANY_ERRORS, s.stopped?.code)
        assertEquals(5, s.failed)
    }

    @Test fun `a wrong key stops at once`() {
        files("a", "b")
        server.beforeUpload = { throw SyncError(ErrorCode.BAD_KEY) }
        assertEquals(ErrorCode.BAD_KEY, run().stopped?.code)
        assertEquals(0, server.stored.size)
    }

    @Test fun `stopping in the middle allows no deletion of unconfirmed files`() {
        files("a", "b")
        server.beforeUpload = { stop = true }
        assertEquals(ErrorCode.CANCELLED, run().stopped?.code)
        assertTrue(deletes.queue.isEmpty())
    }

    @Test fun `a missing album is reported and nothing is uploaded`() {
        files("a")
        server.albumExists = false
        assertEquals(1, run().failed)
        assertEquals(ErrorCode.ALBUM_GONE, log.errors.single().first)
        assertTrue(server.stored.isEmpty())
    }

    @Test fun `an empty file is an error`() {
        library.files[item("e")] = ByteArray(0)
        run()
        assertEquals(ErrorCode.FILE_EMPTY, log.errors.single().first)
    }

    @Test fun `more files than one batch all arrive`() {
        files(*Array(SyncEngine.BATCH * 2 + 3) { "f$it" })
        assertEquals(SyncEngine.BATCH * 2 + 3, run().uploaded)
    }

    @Test fun `the percentage moves inside one large file, never goes back, and ends at 100`() {
        library.files[item("small", 10)] = ByteArray(10)
        library.files[item("big", 1_000_000)] = ByteArray(1_000_000) { 1 }
        server.chunk = 100_000
        val seen = mutableListOf<Progress>()
        SyncEngine(library, server, digests, deletes, log, { false }, { seen += it }, {}, parallel = 1).run(listOf(group))
        val overall = seen.map { it.percent }
        assertEquals(overall.sorted(), overall)
        assertTrue("$overall", overall.containsAll(listOf(0, 10, 50, 90, 100)))
        assertTrue(seen.any { it.checking && it.files.single().percent in 1..99 })
        assertTrue(seen.any { !it.checking && it.files.any { f -> f.name == "big" && f.percent == 50 } })
        assertEquals(2, seen.last().done)
    }

    @Test fun `several files are sent at the same time, never more than allowed`() {
        files(*Array(40) { "f$it" })
        val now = AtomicInteger()
        val most = AtomicInteger()
        val together = CountDownLatch(4)
        server.beforeUpload = {
            most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
            together.countDown()
            assertTrue(together.await(5, TimeUnit.SECONDS))
            now.decrementAndGet()
        }
        assertEquals(Summary(uploaded = 40), run(parallel = 4))
        assertEquals(4, most.get())
        assertEquals(40, deletes.queue.size)
    }

    @Test fun `in parallel a picture in two folders is still sent once, and a bad file fails alone`() {
        repeat(20) { n -> repeat(2) { library.files[item("x$n-$it")] = byteArrayOf(n.toByte()) } }
        files("bad")
        val uploads = AtomicInteger()
        server.beforeUpload = { if (it.name == "bad") throw SyncError(ErrorCode.FILE_CHANGED) else uploads.incrementAndGet() }
        val s = run(parallel = 5)
        assertEquals(20, uploads.get())
        assertEquals(Summary(uploaded = 40, failed = 1), s)
        assertEquals(40, deletes.queue.size)
    }

    @Test fun `an error that ends the run stops the other uploads and allows no deletion`() {
        files(*Array(30) { "f$it" })
        server.beforeUpload = { if (it.name == "f3") throw SyncError(ErrorCode.BAD_KEY) else Thread.sleep(20) }
        assertEquals(ErrorCode.BAD_KEY, run(parallel = 5).stopped?.code)
        assertTrue("${server.stored.size}", server.stored.size < 15)
        assertTrue(deletes.queue.isEmpty())
    }

    @Test fun `in parallel the count and the percentage end complete`() {
        files(*Array(120) { "file-$it" })
        val seen = mutableListOf<Progress>()
        SyncEngine(library, server, digests, deletes, log, { false }, { seen += it }, {}, parallel = 5).run(listOf(group))
        assertEquals(120, seen.last().done)
        assertEquals(100, seen.last().percent)
        assertEquals(seen.map { it.done }.sorted(), seen.map { it.done })
        assertTrue(seen.all { it.files.size <= 5 })
    }
}
