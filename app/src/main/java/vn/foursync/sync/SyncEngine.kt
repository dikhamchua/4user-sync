package vn.foursync.sync

import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference

/**
 * Uploads groups, several files at a time. A file counts as saved only after the server, asked again by
 * the checksum computed on the phone, reports it as stored, not in the trash, and in the album.
 */
class SyncEngine(
    private val library: PhotoLibrary,
    private val server: PhotoServer,
    private val digests: DigestCache,
    private val deletes: DeleteQueue,
    private val log: SyncLog,
    private val cancelled: () -> Boolean,
    private val onProgress: (Progress) -> Unit,
    private val sleep: (Long) -> Unit = Thread::sleep,
    private val parallel: Int = PARALLEL,
) {
    // The upload threads share what is below; [lock] guards it.
    private val lock = Any()
    private var progress = Progress()
    private val slots = arrayOfNulls<FileProgress>(parallel)
    private var uploaded = 0
    private var existing = 0
    private var failed = 0
    private var failuresInARow = 0

    @Volatile
    private var aborted = false

    fun run(groups: List<Group>): Summary {
        val stopped = try {
            syncAll(groups)
            null
        } catch (e: SyncError) {
            if (e.code == ErrorCode.CANCELLED) log.info(e.code.text) else log.error(e)
            e
        }
        return Summary(uploaded, existing, failed, stopped)
    }

    private fun syncAll(groups: List<Group>) {
        val albumIds = retry { server.albums() }.map { it.id }.toSet()
        val work = groups.filter { group ->
            (group.albumId in albumIds).also { found ->
                if (!found) {
                    log.error(SyncError(ErrorCode.ALBUM_GONE), group.albumName)
                    failed++
                }
            }
        }.map { it to library.items(it) }

        show { Progress(total = work.sumOf { it.second.size }, totalBytes = work.sumOf { (_, items) -> items.sumOf { it.size } }) }
        for ((group, items) in work) {
            log.info("Bắt đầu album \"${group.albumName}\": ${items.size} file")
            show { it.copy(album = group.albumName) }
            items.chunked(BATCH).forEach { syncBatch(group, it) }
        }
    }

    private fun syncBatch(group: Group, batch: List<LocalItem>) {
        val before = progress
        val known = LinkedHashMap<LocalItem, Digest>()
        for (item in batch) {
            show { it.copy(files = listOf(FileProgress(item.name, 0, item.size)), checking = true) }
            attempt(item) { known[item] = digests.find(item) ?: digest(item).also { digests.save(item, it) } }
        }
        show { it.copy(files = emptyList(), checking = false) }
        val sentNow = uploadMissing(known)
        confirm(group, known, sentNow)
        show { before.copy(done = before.done + batch.size, doneBytes = before.doneBytes + batch.sumOf { it.size }) }
    }

    /** Uploads what the server lacks, drops failed files from [known], returns the checksums sent. */
    private fun uploadMissing(known: MutableMap<LocalItem, Digest>): Set<String> {
        if (known.isEmpty()) return emptySet()
        val stored = retry { server.check(known.values.map { it.sha1 }) }
        val (present, missing) = known.toList().partition { (_, digest) -> stored[digest.sha1]?.assetId != null }
        present.forEach { (item, _) -> showDone(item) }

        val sent = ConcurrentHashMap.newKeySet<String>()
        val dropped = ConcurrentHashMap.newKeySet<LocalItem>()
        // Copies of one picture stay together, so that it is sent once.
        inParallel(missing.groupBy { (_, digest) -> digest.sha1 }.values) { slot, copies ->
            for ((item, digest) in copies) {
                if (digest.sha1 !in sent) {
                    if (attempt(item) { upload(slot, item, digest) }) sent += digest.sha1 else dropped += item
                }
                showDone(item, slot)
            }
        }
        known -= dropped
        return sent
    }

    private fun upload(slot: Int, item: LocalItem, digest: Digest) = retry {
        var sent = 0L
        showFile(slot, FileProgress(item.name, 0, digest.length))
        server.upload(item, digest.length, { library.open(item) }) { bytes ->
            stopIfCancelled()
            sent += bytes
            showFile(slot, FileProgress(item.name, sent, digest.length), moving = true)
        }
    }

    /**
     * Runs [block] for all [work] on up to [parallel] threads and waits for them. The first error
     * that must end the run stops the other threads too and is thrown here.
     */
    private fun <T> inParallel(work: Collection<T>, block: (slot: Int, T) -> Unit) {
        val queue = ConcurrentLinkedQueue(work)
        val problem = AtomicReference<Throwable>()
        val workers = List(minOf(parallel, work.size)) { slot ->
            Thread {
                try {
                    while (problem.get() == null) block(slot, queue.poll() ?: break)
                } catch (e: Throwable) {
                    if (problem.compareAndSet(null, e)) aborted = true
                }
            }.apply {
                priority = Thread.NORM_PRIORITY - 1 // Android runs this as background work
                start()
            }
        }
        workers.forEach { it.join() }
        problem.get()?.let { throw it }
    }

    private fun confirm(group: Group, known: Map<LocalItem, Digest>, sentNow: Set<String>) {
        if (known.isEmpty()) return
        val stored = retry { server.check(known.values.map { it.sha1 }) }
        val assetIds = stored.values.filter { it.isSafe }.mapNotNull { it.assetId }
        val inAlbum = if (assetIds.isEmpty()) emptySet() else addToAlbum(group, assetIds)

        val saved = mutableListOf<DeleteCandidate>()
        for ((item, digest) in known) {
            val found = stored[digest.sha1]
            val problem = when {
                found?.assetId == null -> ErrorCode.NOT_CONFIRMED
                found.trashed -> ErrorCode.IN_TRASH
                found.assetId !in inAlbum -> ErrorCode.NOT_IN_ALBUM
                else -> null
            }
            if (problem != null) {
                fail(item, SyncError(problem))
                continue
            }
            if (digest.sha1 in sentNow) {
                uploaded++
                log.info("Đã tải lên và xác nhận (${digest.length / 1024} KB)", item.name)
            } else {
                existing++
                log.info("Đã có sẵn trên Immich", item.name)
            }
            saved += DeleteCandidate(group.id, item, digest.sha1)
        }
        if (group.deleteAfter) deletes.add(saved)
    }

    private fun addToAlbum(group: Group, assetIds: List<String>): Set<String> = try {
        retry { server.addToAlbum(group.albumId, assetIds) }
    } catch (e: SyncError) {
        if (e.code.reach != Reach.FILE) throw e
        log.error(e, group.albumName)
        emptySet()
    }

    private fun digest(item: LocalItem): Digest {
        val sha = MessageDigest.getInstance("SHA-1")
        val buffer = ByteArray(64 * 1024)
        var length = 0L
        try {
            library.open(item).use { input ->
                while (true) {
                    stopIfCancelled()
                    val n = input.read(buffer)
                    if (n < 0) break
                    sha.update(buffer, 0, n)
                    length += n
                    show { it.copy(files = listOf(FileProgress(item.name, length, item.size))) }
                }
            }
        } catch (e: IOException) {
            throw SyncError(ErrorCode.FILE_UNREADABLE, e.toString(), e)
        }
        if (length == 0L) throw SyncError(ErrorCode.FILE_EMPTY)
        return Digest(sha.digest().joinToString("") { "%02x".format(it) }, length)
    }

    /** Runs [block]; an error that concerns only this file is recorded and the run goes on. */
    private fun attempt(item: LocalItem, block: () -> Unit): Boolean {
        stopIfCancelled()
        try {
            block()
            synchronized(lock) { failuresInARow = 0 }
            return true
        } catch (e: SyncError) {
            if (e.code.reach != Reach.FILE) throw e
            fail(item, e)
            if (synchronized(lock) { ++failuresInARow } >= MAX_FAILURES_IN_A_ROW) throw SyncError(ErrorCode.TOO_MANY_ERRORS)
            return false
        }
    }

    private fun fail(item: LocalItem, error: SyncError) {
        synchronized(lock) { failed++ }
        log.error(error, item.name)
    }

    /** Waits out short network drops, such as moving from Wi-Fi to mobile data. */
    private fun <T> retry(block: () -> T): T {
        for (wait in RETRY_WAITS) {
            stopIfCancelled()
            try {
                return block().also { showConnected() }
            } catch (e: SyncError) {
                stopIfCancelled() // stopping closes the connection, which looks like a network error
                if (e.code.reach != Reach.RETRY) throw e
                log.info("Thử lại sau ${wait / 1000} giây: ${e.message}")
                pause(wait)
            }
        }
        return block().also { showConnected() }
    }

    private fun showConnected() {
        show { it.copy(waiting = false) }
    }

    private fun pause(ms: Long) {
        show { it.copy(waiting = true) }
        var left = ms
        while (left > 0) {
            stopIfCancelled()
            sleep(minOf(left, 500))
            left -= 500
        }
    }

    private fun stopIfCancelled() {
        if (aborted || cancelled()) throw SyncError(ErrorCode.CANCELLED)
    }

    private fun showFile(slot: Int, file: FileProgress, moving: Boolean = false) = synchronized(lock) {
        slots[slot] = file
        show { it.copy(files = slots.filterNotNull(), waiting = it.waiting && !moving) }
    }

    private fun showDone(item: LocalItem, slot: Int? = null) = synchronized(lock) {
        if (slot != null) slots[slot] = null
        show { it.copy(done = it.done + 1, doneBytes = it.doneBytes + item.size, files = slots.filterNotNull()) }
    }

    private fun show(change: (Progress) -> Progress) = synchronized(lock) {
        val next = change(progress)
        if (next != progress) {
            progress = next
            onProgress(next)
        }
    }

    companion object {
        const val BATCH = 50
        const val PARALLEL = 5
        const val MAX_FAILURES_IN_A_ROW = 5
        val RETRY_WAITS = listOf(2_000L, 5_000L, 15_000L, 30_000L)
    }
}
