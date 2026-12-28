package vn.foursync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.foursync.sync.DeleteGuard
import vn.foursync.sync.ErrorCode
import vn.foursync.sync.FakeDeletes
import vn.foursync.sync.FakeDigests
import vn.foursync.sync.FakeLibrary
import vn.foursync.sync.FakeLog
import vn.foursync.sync.Folder
import vn.foursync.sync.Group
import vn.foursync.sync.Summary
import vn.foursync.sync.SyncEngine
import vn.foursync.sync.SyncError
import vn.foursync.sync.item
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.random.Random

/** Runs against real Immich servers named in IMMICH_TEST_SERVERS; skipped without them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImmichServerTest {
    private val servers = System.getenv("IMMICH_TEST_SERVERS").orEmpty().split(",").filter { it.isNotBlank() }
        .map { it.split("|") }.map { (url, key) -> url to key }

    private fun onEachServer(block: (url: String, key: String) -> Unit) {
        assumeTrue("no test servers", servers.isNotEmpty())
        servers.forEach { (url, key) -> println("== $url"); block(url, key) }
    }

    private class Phone(vararg files: Pair<String, ByteArray>) {
        val library = FakeLibrary(files.associateTo(linkedMapOf()) { (n, b) -> item(n, b.size.toLong()) to b })
        val deletes = FakeDeletes()
        val log = FakeLog()
        fun sync(client: ImmichClient, group: Group) =
            SyncEngine(library, client, FakeDigests(), deletes, log, { false }, {}, { Thread.sleep(minOf(it, 50)) }).run(listOf(group))
    }

    private fun newGroup(client: ImmichClient) = client.createAlbum("Test ${Random.nextInt()}")
        .let { Group("g", it.id, it.name, listOf(Folder("1", "f", "f")), deleteAfter = true) }

    private fun count(client: ImmichClient, group: Group) = client.albums().single { it.id == group.albumId }.count

    @Test fun `full round with Vietnamese names, a second run and the delete check`() = onEachServer { url, key ->
        val client = ImmichClient("$url/api/", key)
        println("version ${ConnectionTest.run(client)}")
        val group = newGroup(client)
        val phone = Phone("Ảnh \"Tết\" đẹp.jpg" to Random.nextBytes(300_000), "video.mp4" to Random.nextBytes(5_000_000))
        assertEquals(phone.log.errors.toString(), Summary(uploaded = 2), phone.sync(client, group))
        assertEquals(Summary(existing = 2), phone.sync(client, group))
        assertEquals(2, count(client, group))
        assertEquals(2, DeleteGuard(phone.library, client, phone.deletes, phone.log).deletable(listOf(group)).size)
    }

    @Test fun `connections cut in the middle while several files are sent`() = onEachServer { url, key ->
        val direct = ImmichClient(url, key)
        val group = newGroup(direct)
        val phone = Phone(*Array(7) { "cut$it.mp4" to Random.nextBytes(8_000_000) })
        CuttingProxy(URL(url).port, cutAfter = 3_000_000, cuts = 3).use { proxy ->
            assertEquals(Summary(uploaded = 7), phone.sync(ImmichClient("http://127.0.0.1:${proxy.port}", key), group))
            assertEquals("all cuts happened", 0, proxy.cutsLeft.get())
        }
        assertEquals(7, count(direct, group))
    }

    @Test fun `errors carry the right code`() = onEachServer { url, key ->
        val client = ImmichClient(url, key)
        val group = newGroup(client)
        fun code(block: () -> Unit) = assertThrows(SyncError::class.java, block).code
        assertEquals(ErrorCode.BAD_KEY, code { ConnectionTest.run(ImmichClient(url, "wrong")) })
        assertEquals(ErrorCode.NETWORK_LOST, code { ImmichClient("http://127.0.0.1:1", key).albums() })
        val phone = Phone("notes.xyz" to byteArrayOf(1, 2), "ok.jpg" to Random.nextBytes(1000))
        val summary = phone.sync(client, group)
        assertEquals(1 to 1, summary.uploaded to summary.failed)
        assertEquals(listOf(ErrorCode.BAD_REQUEST to "notes.xyz"), phone.log.errors)
        assertEquals("ok.jpg", phone.deletes.queue.values.single().item.name)
    }

    @Test fun `a large video is not held in memory`() {
        assumeTrue(servers.isNotEmpty())
        val (url, key) = servers.last()
        val length = 700L * 1024 * 1024
        System.gc()
        val runtime = Runtime.getRuntime()
        val before = runtime.totalMemory() - runtime.freeMemory()
        val peak = AtomicLong()
        ImmichClient(url, key).upload(item("big-${Random.nextInt()}.mp4"), length, { Generated(length) }) {
            peak.accumulateAndGet(runtime.totalMemory() - runtime.freeMemory(), ::maxOf)
        }
        println("peak heap growth ${(peak.get() - before) / 1024 / 1024} MB for ${length / 1024 / 1024} MB")
        assertTrue("grew by ${peak.get() - before}", peak.get() - before < 200L * 1024 * 1024)
    }

    private class Generated(private var left: Long) : InputStream() {
        private val seed = Random.nextInt().toByte()
        override fun read(): Int = if (left-- > 0) seed.toInt() and 0xff else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = minOf(len.toLong(), left).toInt()
            b.fill(seed, off, off + n)
            left -= n
            return n
        }
    }

    /** Forwards to a local port and resets the connection after [cutAfter] bytes, [cuts] times. */
    private class CuttingProxy(target: Int, cutAfter: Int, cuts: Int) : AutoCloseable {
        private val socket = ServerSocket(0)
        val port = socket.localPort
        val cutsLeft = AtomicInteger(cuts)

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val phone = runCatching { socket.accept() }.getOrNull() ?: break
                    val server = Socket("127.0.0.1", target)
                    thread(isDaemon = true) { runCatching { server.getInputStream().copyTo(phone.getOutputStream()) }; phone.close() }
                    thread(isDaemon = true) {
                        runCatching {
                            val buffer = ByteArray(16384)
                            var seen = 0
                            while (true) {
                                val n = phone.getInputStream().read(buffer)
                                if (n < 0) break
                                server.getOutputStream().write(buffer, 0, n)
                                seen += n
                                if (seen > cutAfter && cutsLeft.get() > 0) {
                                    cutsLeft.decrementAndGet()
                                    phone.setSoLinger(true, 0)
                                    server.setSoLinger(true, 0)
                                    break
                                }
                            }
                        }
                        phone.close()
                        server.close()
                    }
                }
            }
        }

        override fun close() = socket.close()
    }
}
