package vn.foursync.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import android.provider.MediaStore.MediaColumns
import vn.foursync.sync.ErrorCode
import vn.foursync.sync.Folder
import vn.foursync.sync.Group
import vn.foursync.sync.LocalItem
import vn.foursync.sync.PhotoLibrary
import vn.foursync.sync.SyncError
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Photos and videos on the phone, through MediaStore. */
class MediaLibrary(context: Context) : PhotoLibrary {
    private val resolver: ContentResolver = context.contentResolver

    /**
     * Folders with the number of files in each. Android's index can still list files that were removed
     * from the phone; a folder in which no listed file exists gets the count 0.
     */
    fun folders(): List<Folder> {
        val found = LinkedHashMap<String, Folder>()
        val withFiles = HashSet<String>()
        query(MEDIA_ONLY, emptyList()) { c ->
            val id = c.text(MediaColumns.BUCKET_ID) ?: return@query
            val inVolume = c.text(MediaColumns.RELATIVE_PATH).orEmpty().trimEnd('/')
            val volume = c.text(MediaColumns.VOLUME_NAME)
            val onCard = volume != null && volume != MediaStore.VOLUME_EXTERNAL_PRIMARY
            val path = if (onCard) "Thẻ nhớ $volume/$inVolume".trimEnd('/') else inVolume
            val name = c.text(MediaColumns.BUCKET_DISPLAY_NAME) ?: path.ifEmpty { "Bộ nhớ trong" }
            val seen = found[id]
            found[id] = seen?.copy(count = seen.count + 1) ?: Folder(id, name, path, 1)
            // One existing file per folder is enough, so large folders cost nothing extra.
            if (id !in withFiles && c.text(MediaColumns.DATA)?.let { File(it).length() > 0 } != false) withFiles += id
        }
        return found.values.map { if (it.id in withFiles) it else it.copy(count = 0) }.sortedBy { it.name.lowercase() }
    }

    override fun items(group: Group): List<LocalItem> {
        if (group.folders.isEmpty()) return emptyList()
        val marks = group.folders.joinToString(",") { "?" }
        return items("$MEDIA_ONLY AND ${MediaColumns.BUCKET_ID} IN ($marks)", group.folders.map { it.id })
    }

    override fun current(uris: Collection<String>): Map<String, LocalItem> =
        uris.chunked(QUERY_SIZE).flatMap { part ->
            val ids = part.map { ContentUris.parseId(Uri.parse(it)).toString() }
            items("$MEDIA_ONLY AND ${MediaColumns._ID} IN (${ids.joinToString(",") { "?" }})", ids)
        }.associateBy { it.uri }

    override fun open(item: LocalItem): InputStream = try {
        // Without setRequireOriginal Android removes GPS data, and the uploaded copy would lose it.
        resolver.openInputStream(MediaStore.setRequireOriginal(Uri.parse(item.uri)))
            ?: throw SyncError(ErrorCode.FILE_UNREADABLE)
    } catch (e: IOException) {
        throw SyncError(ErrorCode.FILE_UNREADABLE, e.toString(), e)
    } catch (e: SecurityException) {
        throw SyncError(ErrorCode.FILE_UNREADABLE, e.toString(), e)
    } catch (e: UnsupportedOperationException) {
        throw SyncError(ErrorCode.FILE_UNREADABLE, e.toString(), e)
    }

    private fun items(where: String, args: List<String>): List<LocalItem> {
        val out = mutableListOf<LocalItem>()
        query(where, args) { c ->
            val volume = c.text(MediaColumns.VOLUME_NAME) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY
            val collection = if (c.number(FileColumns.MEDIA_TYPE) == FileColumns.MEDIA_TYPE_VIDEO.toLong()) {
                MediaStore.Video.Media.getContentUri(volume)
            } else {
                MediaStore.Images.Media.getContentUri(volume)
            }
            val modified = c.number(MediaColumns.DATE_MODIFIED) * 1000
            out += LocalItem(
                uri = ContentUris.withAppendedId(collection, c.number(MediaColumns._ID)).toString(),
                name = c.text(MediaColumns.DISPLAY_NAME).orEmpty(),
                size = c.number(MediaColumns.SIZE),
                takenAt = c.number(MediaColumns.DATE_TAKEN).takeIf { it > 0 } ?: modified,
                modifiedAt = modified,
                version = c.number(MediaColumns.GENERATION_MODIFIED),
            )
        }
        return out
    }

    private fun query(where: String, args: List<String>, row: (Cursor) -> Unit) {
        val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        resolver.query(files, COLUMNS, where, args.toTypedArray(), "${MediaColumns.DATE_MODIFIED} ASC")?.use { c ->
            while (c.moveToNext()) row(c)
        }
    }

    private fun Cursor.text(column: String): String? = getString(getColumnIndexOrThrow(column))
    private fun Cursor.number(column: String): Long = getLong(getColumnIndexOrThrow(column))

    private companion object {
        const val QUERY_SIZE = 500 // SQLite limits the number of "?" in one query
        const val MEDIA_ONLY =
            "${FileColumns.MEDIA_TYPE} IN (${FileColumns.MEDIA_TYPE_IMAGE}, ${FileColumns.MEDIA_TYPE_VIDEO})"
        val COLUMNS = arrayOf(
            MediaColumns._ID, FileColumns.MEDIA_TYPE, MediaColumns.VOLUME_NAME, MediaColumns.DISPLAY_NAME,
            MediaColumns.SIZE, MediaColumns.DATE_TAKEN, MediaColumns.DATE_MODIFIED, MediaColumns.GENERATION_MODIFIED,
            MediaColumns.BUCKET_ID, MediaColumns.BUCKET_DISPLAY_NAME, MediaColumns.RELATIVE_PATH,
            MediaColumns.DATA,
        )
    }
}
