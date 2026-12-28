package vn.foursync.sync

import java.io.InputStream
import java.security.MessageDigest

fun sha1(bytes: ByteArray) = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }

fun item(name: String, size: Long = 1) = LocalItem("content://$name", name, size, 1_700_000_000_000, 1_700_000_000_000, 1)

class FakeLibrary(val files: MutableMap<LocalItem, ByteArray> = linkedMapOf()) : PhotoLibrary {
    var opened = 0
    override fun items(group: Group) = files.keys.toList()
    override fun current(uris: Collection<String>) = files.keys.filter { it.uri in uris }.associateBy { it.uri }
    override fun open(item: LocalItem): InputStream {
        opened++
        return (files[item] ?: throw SyncError(ErrorCode.FILE_UNREADABLE)).inputStream()
    }
}

class FakeServer : PhotoServer {
    val stored = LinkedHashMap<String, Stored>()
    val album = LinkedHashSet<String>()
    var albumExists = true
    var beforeUpload: (LocalItem) -> Unit = {}
    var beforeCheck: () -> Unit = {}
    var keepsFiles = true
    var acceptsIntoAlbum = true
    var chunk = Int.MAX_VALUE

    override fun albums() = if (albumExists) listOf(Album("album", "A", 0)) else emptyList()

    override fun check(sha1s: Collection<String>): Map<String, Stored> {
        beforeCheck()
        return sha1s.associateWith { stored[it] ?: Stored(null, false) }
    }

    override fun upload(item: LocalItem, length: Long, open: () -> InputStream, onBytes: (Int) -> Unit) {
        beforeUpload(item)
        val bytes = open().readBytes()
        bytes.indices.step(minOf(chunk, bytes.size)).forEach { onBytes(minOf(chunk, bytes.size - it)) }
        if (keepsFiles) sha1(bytes).let { synchronized(stored) { stored[it] = Stored("asset-$it", false) } }
    }

    override fun addToAlbum(albumId: String, assetIds: Collection<String>): Set<String> {
        if (!acceptsIntoAlbum) return emptySet()
        album += assetIds
        return assetIds.toSet()
    }
}

class FakeDigests : DigestCache {
    private val known = HashMap<LocalItem, Digest>()
    override fun find(item: LocalItem) = known[item]
    override fun save(item: LocalItem, digest: Digest) { known[item] = digest }
}

class FakeDeletes : DeleteQueue {
    val queue = LinkedHashMap<String, DeleteCandidate>()
    override fun add(candidates: List<DeleteCandidate>) = candidates.forEach { queue[it.item.uri] = it }
    override fun all() = queue.values.toList()
    override fun remove(uris: Collection<String>) = uris.forEach { queue.remove(it) }
}

class FakeLog : SyncLog {
    val errors = mutableListOf<Pair<ErrorCode, String>>()
    override fun info(message: String, file: String) = Unit
    override fun error(error: SyncError, file: String) { errors += error.code to file }
}
