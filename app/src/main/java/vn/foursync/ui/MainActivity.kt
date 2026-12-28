package vn.foursync.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import vn.foursync.R
import vn.foursync.background.Notifications
import vn.foursync.background.Sync
import vn.foursync.background.SyncRunner
import vn.foursync.background.fileLines
import vn.foursync.background.summary
import vn.foursync.data.MediaLibrary
import vn.foursync.data.Settings
import vn.foursync.sync.Group
import vn.foursync.sync.Progress

class MainActivity : Screen(R.layout.main) {
    private val settings by lazy { Settings(this) }
    private val deleteFlow by lazy { DeleteFlow(this) }
    private var folderCounts: Map<String, Int>? = null // null until counted
    private val syncButtons = LinkedHashMap<Group, Button>()
    private var wasRunning = false
    private var stoppedByPerson = false
    private var checkingDeletes = false

    private val onProgress = { progress: Progress? ->
        showProgress(progress)
        if (progress == null && wasRunning) {
            refresh()
            if (!stoppedByPerson && !Sync.isOnHold(this)) askDelete()
        }
        wasRunning = progress != null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        find<View>(R.id.open_settings).setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        find<View>(R.id.open_log).setOnClickListener { startActivity(Intent(this, LogActivity::class.java)) }
        find<View>(R.id.add_group).setOnClickListener { startActivity(Intent(this, GroupActivity::class.java)) }
        find<View>(R.id.pending_action).setOnClickListener { askDelete() }
        find<View>(R.id.sync_all).setOnClickListener {
            if (isBusy()) stopSync() else startSync(settings.groups)
        }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        if (intent.getBooleanExtra(ASK_DELETE, false)) {
            intent.removeExtra(ASK_DELETE)
            askDelete()
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        SyncRunner.listen(onProgress)
    }

    override fun onPause() {
        SyncRunner.unlisten(onProgress)
        super.onPause()
    }

    private fun refresh() {
        showNotice()
        showGroups()
        find<View>(R.id.last).showIf(settings.lastResult.isNotEmpty())
        find<TextView>(R.id.last_text).text = settings.lastResult
        load(deleteFlow::pendingCount) { result ->
            val count = result.orReport(0)
            find<View>(R.id.pending).showIf(count > 0)
            find<TextView>(R.id.pending_text).text = "$count file đã lưu xong trên Immich và vẫn còn trên điện thoại."
        }
        if (Permissions.granted(this)) load({ MediaLibrary(this).folders() }) { result ->
            folderCounts = result.getOrElse {
                report(it)
                null
            }?.associate { it.id to it.count }
            showGroups()
        }
    }

    /** The one thing that needs the person now, most important first. */
    private fun showNotice() {
        find<View>(R.id.notice).showIf(true)
        when {
            !Permissions.granted(this) -> notice(
                "Ứng dụng cần quyền xem tất cả ảnh và video, kèm vị trí chụp. Thiếu quyền vị trí thì ảnh tải lên sẽ mất thông tin nơi chụp.",
                "Cấp quyền",
            ) { requestPermissions(Permissions.toRequest, REQUEST_PERMISSIONS) }
            !settings.hasServer -> notice("Nhập địa chỉ Immich và API key để bắt đầu.", "Kết nối Immich") {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            asksBeforeDelete() -> notice(
                "Android đang hỏi lại mỗi lần xóa ảnh. Bật quyền quản lý ảnh và video một lần để ảnh tự xóa sau khi Immich xác nhận đã lưu.",
                "Bật tự động xóa",
            ) { openAndroidSettings(Permissions.silentDeletePage(this)) }
            else -> find<View>(R.id.notice).showIf(false)
        }
    }

    private fun asksBeforeDelete() =
        Permissions.canOfferSilentDelete && !Permissions.deletesSilently(this) && settings.groups.any { it.deleteAfter }

    private fun notice(text: String, action: String, onClick: () -> Unit) {
        find<TextView>(R.id.notice_text).text = text
        find<Button>(R.id.notice_action).apply {
            this.text = action
            setOnClickListener { onClick() }
        }
    }

    private fun showGroups() {
        val groups = settings.groups
        find<View>(R.id.empty).showIf(groups.isEmpty())
        find<View>(R.id.table).showIf(groups.isNotEmpty())
        find<View>(R.id.edit_hint).showIf(groups.isNotEmpty())
        find<View>(R.id.sync_all).isEnabled = groups.isNotEmpty()
        val list = find<LinearLayout>(R.id.groups)
        list.removeAllViews()
        syncButtons.clear()
        for (group in groups) {
            val row = layoutInflater.inflate(R.layout.group_row, list, false)
            row.findViewById<TextView>(R.id.album).text = group.albumName
            row.findViewById<TextView>(R.id.folders).text = group.folders.joinToString(", ") { it.name }
            row.findViewById<TextView>(R.id.mode).text = if (group.deleteAfter) "Xóa sau khi tải" else "Giữ trên máy"
            row.findViewById<TextView>(R.id.count).text = fileCount(group)?.toString().orEmpty()
            syncButtons[group] = row.findViewById<Button>(R.id.sync).apply {
                contentDescription = "Đồng bộ ${group.albumName}"
                setOnClickListener { startSync(listOf(group)) }
            }
            row.setOnClickListener {
                startActivity(Intent(this, GroupActivity::class.java).putExtra(GroupActivity.GROUP_ID, group.id))
            }
            list.addView(row)
        }
        showSyncButtons()
    }

    private fun fileCount(group: Group): Int? = folderCounts?.let { counts -> group.folders.sumOf { counts[it.id] ?: 0 } }

    /** One sync runs at a time, and a group without files has nothing to sync. */
    private fun showSyncButtons() {
        val busy = isBusy()
        val album = SyncRunner.progress?.album
        for ((group, button) in syncButtons) {
            button.isEnabled = !busy && fileCount(group) != 0
            button.alpha = if (button.isEnabled) 1f else 0.45f
            button.text = if (busy && group.albumName == album) "Đang tải" else "Đồng bộ"
        }
    }

    private fun startSync(groups: List<Group>) {
        when {
            isBusy() -> message("Đang tải rồi, hãy đợi xong hoặc bấm Dừng.")
            !Permissions.granted(this) -> requestPermissions(Permissions.toRequest, REQUEST_PERMISSIONS)
            !settings.hasServer -> startActivity(Intent(this, SettingsActivity::class.java))
            !Sync.start(this, groups.map { it.id }) -> message("Android chưa cho chạy nền. Hãy thử lại.")
            else -> {
                stoppedByPerson = false
                showProgress(Progress())
                if (!Notifications(this).areEnabled()) message("Thông báo đang tắt, nên kéo màn hình xuống sẽ không thấy tiến trình. Hãy bật trong cài đặt của Android.")
            }
        }
    }

    private fun stopSync() {
        stoppedByPerson = true
        Sync.stop(this)
        settings.lastResult = "Đã dừng. Bấm đồng bộ lại để làm tiếp phần còn lại."
        showProgress(SyncRunner.progress)
        refresh()
    }

    private fun isBusy() = SyncRunner.progress != null || Sync.isOnHold(this)

    private fun showProgress(progress: Progress?) {
        val onHold = Sync.isOnHold(this)
        find<View>(R.id.running).showIf(progress != null || onHold)
        find<Button>(R.id.sync_all).text = if (progress != null || onHold) "Dừng" else "Đồng bộ tất cả"
        val p = progress ?: Progress(waiting = onHold)
        find<TextView>(R.id.running_text).text = p.summary()
        find<ProgressBar>(R.id.running_bar).apply {
            isIndeterminate = p.total == 0
            setProgress(p.percent, false)
        }
        find<TextView>(R.id.running_file).text = p.fileLines().joinToString("\n")
        showSyncButtons()
    }

    /** Checks with the server, then hands the files to Android, which asks the person if it has to. */
    private fun askDelete() {
        if (checkingDeletes || !settings.hasServer || !Permissions.granted(this)) return
        checkingDeletes = true
        load({ if (deleteFlow.pendingCount() == 0) emptyList() else deleteFlow.findDeletable() }) { result ->
            checkingDeletes = false
            result.onSuccess { items ->
                if (items.isNotEmpty()) runCatching { deleteFlow.request(items) }.onFailure { report(it) } else refresh()
            }.onFailure { report(it, "Chưa xóa gì.") }
        }
    }

    @Deprecated("Activity result without extra libraries")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != DeleteFlow.REQUEST) return
        load(deleteFlow::recordDeleted) { result ->
            val count = result.orReport(0)
            if (count > 0) message("Đã xóa $count file khỏi điện thoại.")
            refresh()
            if (resultCode == RESULT_OK && count > 0) askDelete() // the next part of a long list
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        refresh()
        val blocked = !Permissions.granted(this) && Permissions.toRequest.none(::shouldShowRequestPermissionRationale)
        if (blocked && results.isNotEmpty()) {
            message("Hãy bật quyền Ảnh và video, chọn cho phép tất cả.")
            openAndroidSettings(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    companion object {
        const val ASK_DELETE = "askDelete"
        private const val REQUEST_PERMISSIONS = 11
    }
}
