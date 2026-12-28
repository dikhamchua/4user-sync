package vn.foursync.sync

import java.io.InputStream

// What the sync rules need from the outside. The data package implements these; tests use fakes.
// Every implementation reports problems as SyncError.

interface PhotoLibrary {
    fun items(group: Group): List<LocalItem>

    /** Opens the original bytes, with GPS data intact. */
    fun open(item: LocalItem): InputStream

    /** The current state of these files; files that no longer exist are left out. */
    fun current(uris: Collection<String>): Map<String, LocalItem>
}

interface PhotoServer {
    fun albums(): List<Album>
    fun check(sha1s: Collection<String>): Map<String, Stored>
    fun upload(item: LocalItem, length: Long, open: () -> InputStream, onBytes: (Int) -> Unit)

    /** Returns the assets that are in the album afterwards, just added or there before. */
    fun addToAlbum(albumId: String, assetIds: Collection<String>): Set<String>
}

interface DigestCache {
    fun find(item: LocalItem): Digest?
    fun save(item: LocalItem, digest: Digest)
}

interface DeleteQueue {
    fun add(candidates: List<DeleteCandidate>)
    fun all(): List<DeleteCandidate>
    fun remove(uris: Collection<String>)
}

interface SyncLog {
    fun info(message: String, file: String = "")
    fun error(error: SyncError, file: String = "")
}
