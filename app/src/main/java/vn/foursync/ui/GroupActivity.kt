package vn.foursync.ui

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import vn.foursync.R
import vn.foursync.data.MediaLibrary
import vn.foursync.data.Settings
import vn.foursync.sync.Album
import vn.foursync.sync.Folder
import vn.foursync.sync.Group
import java.util.UUID

/** Creates or edits one group: album, folders, and what happens after the upload. */
class GroupActivity : Screen(R.layout.group) {
    private val settings by lazy { Settings(this) }
    private val old: Group? by lazy { settings.groups.find { it.id == intent.getStringExtra(GROUP_ID) } }
    private val chosen = LinkedHashMap<String, Folder>()
    private var albumId = ""
    private var albumName = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        old?.let { group ->
            find<TextView>(R.id.title).text = "Sửa nhóm"
            setAlbum(group.albumId, group.albumName)
            group.folders.forEach { chosen[it.id] = it }
            find<RadioButton>(if (group.deleteAfter) R.id.delete else R.id.keep).isChecked = true
        }
        savedInstanceState?.let(::restore)
        find<View>(R.id.album).setOnClickListener { pickAlbum() }
        find<View>(R.id.save).setOnClickListener { save() }
        find<View>(R.id.remove).apply {
            showIf(old != null)
            setOnClickListener { confirmRemove() }
        }
        find<View>(R.id.browse).setOnClickListener { browse() }
        showFolders()
        if (Permissions.granted(this)) load({ MediaLibrary(this).folders() }) { result ->
            result.orReport(emptyList()).filter { it.id in chosen }.forEach { chosen[it.id] = it } // fresh file counts
            showFolders()
        }
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putString("albumId", albumId)
        state.putString("albumName", albumName)
        state.putStringArray("folders", chosen.values.pack())
    }

    private fun restore(state: Bundle) {
        setAlbum(state.getString("albumId").orEmpty(), state.getString("albumName").orEmpty())
        choose(state.getStringArray("folders").unpackFolders())
    }

    private fun setAlbum(id: String, name: String) {
        albumId = id
        albumName = name
        find<TextView>(R.id.album).text = name
    }

    private fun pickAlbum() {
        if (!settings.hasServer) return message("Hãy kết nối Immich trong Cài đặt trước.")
        load({ settings.client().albums().sortedBy { it.name.lowercase() } }) { result ->
            result.onSuccess(::showAlbums).onFailure { report(it) }
        }
    }

    private fun showAlbums(albums: List<Album>) {
        val labels = listOf("Tạo album mới") + albums.map { "${it.name} (${it.count})" }
        AlertDialog.Builder(this).setTitle("Chọn album").setItems(labels.toTypedArray()) { _, i ->
            if (i == 0) createAlbum() else albums[i - 1].let { setAlbum(it.id, it.name) }
        }.show()
    }

    private fun createAlbum() {
        val field = layoutInflater.inflate(R.layout.album_name, null)
        AlertDialog.Builder(this).setTitle("Tạo album mới").setView(field)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Tạo") { _, _ ->
                val name = field.findViewById<EditText>(R.id.name).text.toString().trim()
                if (name.isNotEmpty()) load({ settings.client().createAlbum(name) }) { result ->
                    result.onSuccess { setAlbum(it.id, it.name) }.onFailure { report(it) }
                }
            }.show()
    }

    private fun browse() {
        if (!Permissions.granted(this)) return requestPermissions(Permissions.toRequest, REQUEST_PERMISSIONS)
        val intent = Intent(this, FolderActivity::class.java)
            .putExtra(FolderActivity.CHOSEN, chosen.values.pack())
            .putExtra(GROUP_ID, old?.id)
        startActivityForResult(intent, REQUEST_FOLDERS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        if (Permissions.granted(this)) browse() else message("Hãy cho phép xem tất cả ảnh và video để chọn thư mục.")
    }

    @Deprecated("Activity result without extra libraries")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_FOLDERS || data == null) return
        choose(data.getStringArrayExtra(FolderActivity.CHOSEN).unpackFolders())
        showFolders()
    }

    private fun choose(folders: List<Folder>) {
        chosen.clear()
        folders.forEach { chosen[it.id] = it }
    }

    private fun showFolders() {
        val list = find<LinearLayout>(R.id.folders)
        list.removeAllViews()
        for (folder in chosen.values) {
            val row = layoutInflater.inflate(R.layout.chosen_folder_row, list, false)
            row.findViewById<TextView>(R.id.name).text = folder.name
            row.findViewById<TextView>(R.id.detail).text = "${folder.path}, ${folder.count} file"
            row.findViewById<View>(R.id.drop).apply {
                contentDescription = "Bỏ ${folder.name}"
                setOnClickListener {
                    chosen.remove(folder.id)
                    showFolders()
                }
            }
            list.addView(row)
        }
        find<View>(R.id.no_folders).showIf(chosen.isEmpty())
    }

    private fun save() {
        if (albumId.isEmpty()) return message("Hãy chọn album.")
        if (chosen.isEmpty()) return message("Hãy chọn ít nhất một thư mục.")
        settings.saveGroup(
            Group(
                id = old?.id ?: UUID.randomUUID().toString(),
                albumId = albumId,
                albumName = albumName,
                folders = chosen.values.toList(),
                deleteAfter = find<RadioButton>(R.id.delete).isChecked,
            ),
        )
        finish()
    }

    private fun confirmRemove() {
        AlertDialog.Builder(this).setTitle("Bỏ nhóm này?")
            .setMessage("Ảnh trên điện thoại và trên Immich vẫn giữ nguyên.")
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Bỏ nhóm") { _, _ ->
                old?.let { settings.removeGroup(it.id) }
                finish()
            }.show()
    }

    companion object {
        const val GROUP_ID = "groupId"
        private const val REQUEST_FOLDERS = 20
        private const val REQUEST_PERMISSIONS = 21
    }
}
