package vn.foursync.sync

/** A phone folder. [id] is the MediaStore bucket id. */
data class Folder(val id: String, val name: String, val path: String, val count: Int = 0)

/** Several phone folders that all go into one Immich album. */
data class Group(
    val id: String,
    val albumId: String,
    val albumName: String,
    val folders: List<Folder>,
    val deleteAfter: Boolean,
)

data class Album(val id: String, val name: String, val count: Int)

/** One photo or video on the phone. [version] changes whenever the file or its MediaStore row changes. */
data class LocalItem(
    val uri: String,
    val name: String,
    val size: Long,
    val takenAt: Long,
    val modifiedAt: Long,
    val version: Long,
)

/** SHA-1 (hex) and real byte length of a file. */
data class Digest(val sha1: String, val length: Long)

/** What the server knows about a checksum. [assetId] is null when it does not hold the file. */
data class Stored(val assetId: String?, val trashed: Boolean) {
    val isSafe get() = assetId != null && !trashed
}

/** A phone file whose copy was confirmed on the server. */
data class DeleteCandidate(val groupId: String, val item: LocalItem, val sha1: String)

data class Progress(
    val album: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val doneBytes: Long = 0,
    val totalBytes: Long = 0,
    /** The files being read ([checking]) or sent right now. */
    val files: List<FileProgress> = emptyList(),
    val checking: Boolean = false,
    val waiting: Boolean = false,
) {
    /** Share of the whole run by size, so that one large video moves it too. 100 only when all is done. */
    val percent: Int
        get() = when {
            total == 0 || totalBytes == 0L -> 0
            done >= total -> 100
            else -> ((doneBytes + if (checking) 0 else files.sumOf { it.sent }) * 100 / totalBytes).toInt().coerceIn(0, 99)
        }
}

data class FileProgress(val name: String, val sent: Long, val size: Long) {
    val percent: Int get() = if (size == 0L) 0 else (sent * 100 / size).toInt().coerceIn(0, 100)
}

data class Summary(
    val uploaded: Int = 0,
    val existing: Int = 0,
    val failed: Int = 0,
    val stopped: SyncError? = null,
)
