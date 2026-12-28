package vn.foursync.ui

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.READ_EXTERNAL_STORAGE
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings.ACTION_REQUEST_MANAGE_MEDIA

/** What the app needs before it may sync. Without the location permission photos would lose their GPS data. */
object Permissions {
    private val required: List<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        listOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, ACCESS_MEDIA_LOCATION)
    } else {
        listOf(READ_EXTERNAL_STORAGE, ACCESS_MEDIA_LOCATION)
    }

    /** Notifications are asked for as well, but syncing works without them. */
    val toRequest: Array<String> =
        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) required + POST_NOTIFICATIONS else required).toTypedArray()

    fun granted(context: Context) = required.all { context.checkSelfPermission(it) == PERMISSION_GRANTED }

    /** Android 11 has no such permission: there it asks before every deletion. */
    val canOfferSilentDelete = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun deletesSilently(context: Context) =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && MediaStore.canManageMedia(context)

    /** Android's page with the switch that lets this app delete media without a dialog each time. */
    @SuppressLint("InlinedApi") // only opened when [canOfferSilentDelete]
    fun silentDeletePage(context: Context) =
        Intent(ACTION_REQUEST_MANAGE_MEDIA, Uri.fromParts("package", context.packageName, null))
}
