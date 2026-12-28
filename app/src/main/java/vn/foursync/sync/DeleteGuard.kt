package vn.foursync.sync

/** The last check before Android is asked to delete anything. */
class DeleteGuard(
    private val library: PhotoLibrary,
    private val server: PhotoServer,
    private val deletes: DeleteQueue,
    private val log: SyncLog,
) {
    /**
     * Returns the queued files that may be deleted now: unchanged on the phone since they were
     * confirmed, and still stored on the server. The rest leave the queue; the next sync
     * confirms them again. Throws, and so allows nothing, when the server cannot be asked.
     */
    fun deletable(groups: List<Group>): List<LocalItem> {
        val allowedGroups = groups.filter { it.deleteAfter }.map { it.id }.toSet()
        val queue = deletes.all()
        val current = library.current(queue.map { it.item.uri })
        val unchanged = queue.filter { it.groupId in allowedGroups && current[it.item.uri] == it.item }
        val stored = unchanged.map { it.sha1 }.distinct().chunked(CHECK_SIZE)
            .fold(emptyMap<String, Stored>()) { all, part -> all + server.check(part) }
        val safe = unchanged.filter { stored[it.sha1]?.isSafe == true }

        val dropped = queue - safe.toSet()
        if (dropped.isNotEmpty()) {
            deletes.remove(dropped.map { it.item.uri })
            dropped.filter { it.item.uri in current }.forEach { log.info("Giữ lại trên máy, chưa đủ điều kiện xóa", it.item.name) }
        }
        return safe.map { it.item }
    }

    /** Clears files that are gone from the phone after the Android dialog. Returns how many. */
    fun recordDeleted(asked: List<LocalItem>): Int {
        val left = library.current(asked.map { it.uri }).keys
        val gone = asked.filter { it.uri !in left }
        deletes.remove(gone.map { it.uri })
        gone.forEach { log.info("Đã xóa khỏi điện thoại", it.name) }
        return gone.size
    }

    private companion object {
        const val CHECK_SIZE = 500
    }
}
