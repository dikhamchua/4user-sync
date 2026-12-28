package vn.foursync.ui

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import android.view.View
import android.widget.ListView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import vn.foursync.R
import vn.foursync.background.fileLines
import vn.foursync.background.summary
import vn.foursync.data.Database
import vn.foursync.data.MediaLibrary
import vn.foursync.data.Settings
import vn.foursync.sync.DeleteCandidate
import vn.foursync.sync.ErrorCode
import vn.foursync.sync.FileProgress
import vn.foursync.sync.Folder
import vn.foursync.sync.Group
import vn.foursync.sync.Progress
import vn.foursync.sync.SyncError
import vn.foursync.sync.item
import java.io.File

/** Opens every screen with sample data and saves pictures to build/screens for review. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
class ScreenshotTest {
    private val app = RuntimeEnvironment.getApplication()

    @Before fun sampleData() {
        shadowOf(app).grantPermissions(*Permissions.toRequest)
        Robolectric.buildContentProvider(FakeMedia::class.java).create("media")
        val settings = Settings(app)
        settings.saveServer("http://100.64.0.2:2283", "key-for-pictures", "3.4.3")
        settings.saveGroup(Group("1", "a", "Bé Na", listOf(Folder("11", "Camera", "DCIM/Camera"), Folder("12", "Zalo", "Pictures/Zalo"), Folder("13", "Sinh nhật bé Na", "Pictures/Sinh nhật bé Na")), true))
        settings.saveGroup(Group("2", "b", "Gia đình", listOf(Folder("14", "Messenger", "Pictures/Messenger")), false))
        settings.saveGroup(Group("3", "c", "BTM", listOf(Folder("15", "Đã dọn", "Pictures/Đã dọn")), true))
        settings.lastResult = "38 file mới, 12 đã có sẵn, 1 lỗi."
        val db = Database.get(app)
        db.deletes.add(listOf(DeleteCandidate("1", item("a.jpg"), "x"), DeleteCandidate("1", item("b.jpg"), "y")))
        db.log.info("Bắt đầu album \"Bé Na\": 51 file")
        db.log.info("Đã tải lên và xác nhận (3421 KB)", "20261224_190233.jpg")
        db.log.info("Đã có sẵn trên Immich", "20261224_190240.jpg")
        db.log.error(SyncError(ErrorCode.TOO_LARGE, "HTTP 413 POST /api/assets"), "20261224_201500.mp4")
    }

    @Test fun main() = shoot("main", Intent(app, MainActivity::class.java), MainActivity::class.java)
    @Test @Config(qualifiers = "+night") fun mainDark() = shoot("main-dark", Intent(app, MainActivity::class.java), MainActivity::class.java)
    @Test @Config(qualifiers = "w320dp-h640dp") fun mainNarrow() = shoot("main-narrow", Intent(app, MainActivity::class.java), MainActivity::class.java)
    @Test fun mainRunning() = shoot("main-running", Intent(app, MainActivity::class.java), MainActivity::class.java) {
        val files = List(5) { n -> FileProgress("2026122${n}_190233.mp4", 10L + n * 17, 100) }
        val progress = Progress("Bé Na", done = 10, total = 466, doneBytes = 20, totalBytes = 1000, files = files)
        it.findViewById<View>(R.id.running).visibility = View.VISIBLE
        it.findViewById<TextView>(R.id.running_text).text = progress.summary()
        it.findViewById<TextView>(R.id.running_file).text = progress.fileLines().joinToString("\n")
    }
    @Test fun settings() = shoot("settings", Intent(), SettingsActivity::class.java) {
        it.findViewById<TextView>(R.id.result).text = "API key thiếu quyền. Cần thêm: albumAsset.create (mã IMMICH-403)"
    }
    @Test fun group() = shoot("group", Intent().putExtra(GroupActivity.GROUP_ID, "1"), GroupActivity::class.java)
    @Test fun folders() = shoot("folders", Intent().putExtra(GroupActivity.GROUP_ID, "1").putExtra(FolderActivity.CHOSEN, arrayOf("12", "Zalo", "Pictures/Zalo", "1")), FolderActivity::class.java) {
        it.findViewById<ListView>(R.id.entries).run { performItemClick(getChildAt(0), 0, 0) }
    }
    @Test fun foldersWithEmpty() = shoot("folders-with-empty", Intent().putExtra(GroupActivity.GROUP_ID, "1"), FolderActivity::class.java) {
        it.findViewById<View>(R.id.hide_empty).performClick()
        it.findViewById<ListView>(R.id.entries).run { performItemClick(getChildAt(0), 0, 0) }
    }
    @Test fun foldersTop() = shoot("folders-top", Intent().putExtra(GroupActivity.GROUP_ID, "1"), FolderActivity::class.java)
    @Test fun log() = shoot("log", Intent(), LogActivity::class.java)
    @Test fun message() = shoot("message", Intent(), GroupActivity::class.java) { it.findViewById<View>(R.id.save).performClick() }

    @Test fun `folders are counted, and those whose files are gone count as empty`() =
        assertEquals(listOf("Camera" to 2, "Messenger" to 1, "Sinh nhật bé Na" to 1, "Zalo" to 1, "Đã dọn" to 0), MediaLibrary(app).folders().map { it.name to it.count })

    private fun <T : Activity> shoot(name: String, intent: Intent, type: Class<T>, before: (T) -> Unit = {}) {
        val activity = Robolectric.buildActivity(type, intent).setup().visible().get()
        repeat(5) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idle() }
        before(activity)
        shadowOf(Looper.getMainLooper()).idle()
        val view = activity.window.decorView
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(picture))
        File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    class FakeMedia : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor {
            val names = listOf("11" to "Camera", "11" to "Camera", "12" to "Zalo", "13" to "Sinh nhật bé Na", "14" to "Messenger", "15" to "Đã dọn")
            return MatrixCursor(projection!!).apply {
                names.forEachIndexed { i, (bucket, name) ->
                    val row = mapOf("_id" to i + 1, "media_type" to 1, "bucket_id" to bucket, "bucket_display_name" to name, "relative_path" to "Pictures/$name/", "_data" to "/gone/$name.jpg".takeIf { bucket == "15" })
                    addRow(projection.map { row[it] })
                }
            }
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    }
}
