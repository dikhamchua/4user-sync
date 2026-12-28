package vn.foursync.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Turns the log into a text file in Downloads that can be sent to someone. */
class LogExport(private val context: Context) {

    fun save(): Uri {
        val name = "4user-sync-nhat-ky-${LocalDateTime.now().format(FILE_TIME)}.txt"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore did not create $name")
        val out = context.contentResolver.openOutputStream(uri) ?: throw IOException("Cannot write $name")
        out.bufferedWriter().use { it.write(text()) }
        return uri
    }

    /** Leaves out the API key and the server address: this text leaves the phone. */
    fun text(): String {
        val settings = Settings(context)
        val app = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        val header = listOf(
            "4user Sync $app",
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}",
            "Immich ${settings.serverVersion.ifEmpty { "chưa kết nối" }}, ${settings.url.substringBefore("://")}",
            "",
        )
        val lines = Database.get(context).logEntries(errorsOnly = false).reversed().map { entry ->
            val time = Instant.ofEpochMilli(entry.time).atZone(ZoneId.systemDefault()).format(LINE_TIME)
            listOf(time, entry.code.ifEmpty { "OK" }, entry.file, entry.message).filter { it.isNotEmpty() }.joinToString(" | ")
        }
        return (header + lines).joinToString("\n").let(::withoutSecrets)
    }

    private fun withoutSecrets(text: String): String {
        val settings = Settings(context)
        val host = settings.url.substringAfter("://").substringBefore("/").substringBeforeLast(":")
        return listOf(settings.apiKey, host).filter { it.length > 3 }.fold(text) { t, secret -> t.replace(secret, "***") }
    }

    private companion object {
        val FILE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
        val LINE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}
