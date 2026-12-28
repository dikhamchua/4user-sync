package vn.foursync.ui

import android.app.Activity
import android.net.Uri
import android.provider.MediaStore
import vn.foursync.data.Database
import vn.foursync.data.MediaLibrary
import vn.foursync.data.Settings
import vn.foursync.sync.DeleteGuard
import vn.foursync.sync.ErrorCode
import vn.foursync.sync.LocalItem
import vn.foursync.sync.SyncError

/**
 * Asks Android to delete what [DeleteGuard] allows. Android shows its own dialog, unless the person
 * let this app manage media in Android's settings.
 */
class DeleteFlow(private val activity: Activity) {
    private val settings = Settings(activity)
    private val database = Database.get(activity)
    private val library = MediaLibrary(activity)
    private var asked: List<LocalItem> = emptyList()

    fun pendingCount(): Int {
        val groups = settings.groups.filter { it.deleteAfter }.map { it.id }.toSet()
        return database.deletes.all().count { it.groupId in groups }
    }

    /** Blocking: asks the server again which files are safe. */
    fun findDeletable(): List<LocalItem> = guard().deletable(settings.groups)

    fun request(items: List<LocalItem>) {
        asked = items.take(DIALOG_SIZE)
        try {
            val request = MediaStore.createDeleteRequest(activity.contentResolver, asked.map { Uri.parse(it.uri) })
            activity.startIntentSenderForResult(request.intentSender, REQUEST, null, 0, 0, 0)
        } catch (e: Exception) {
            throw SyncError(ErrorCode.DELETE_FAILED, e.toString(), e)
        }
    }

    /** Blocking: looks at what is really gone, whatever the dialog answered. */
    fun recordDeleted(): Int {
        val items = asked.ifEmpty { database.deletes.all().map { it.item } } // the screen may have been rebuilt meanwhile
        return guard().recordDeleted(items)
    }

    private fun guard() = DeleteGuard(library, settings.client(), database.deletes, database.log)

    companion object {
        const val REQUEST = 10
        private const val DIALOG_SIZE = 1000 // keeps the request well under Android's message size limit
    }
}
