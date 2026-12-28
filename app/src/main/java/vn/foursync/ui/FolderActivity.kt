package vn.foursync.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.ListView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import vn.foursync.R
import vn.foursync.data.MediaLibrary
import vn.foursync.data.Settings
import vn.foursync.sync.Folder

/** Browses the phone's photo folders and ticks any number of them. Every tick is kept, also on Back. */
class FolderActivity : Screen(R.layout.folders) {
    private var folders: List<Folder> = emptyList()
    private var tree = FolderTree(emptyList())
    private val chosen = LinkedHashMap<String, Folder>()
    private var path = ""
    private val entries = Entries()
    private var backCallback: OnBackInvokedCallback? = null

    /** Folders of other groups: a photo belongs to one album, so they cannot be ticked here. */
    private val takenBy: Map<String, String> by lazy {
        Settings(this).groups.filter { it.id != intent.getStringExtra(GroupActivity.GROUP_ID) }
            .flatMap { group -> group.folders.map { it.id to group.albumName } }.toMap()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ticked = savedInstanceState?.getStringArray(CHOSEN) ?: intent.getStringArrayExtra(CHOSEN)
        ticked.unpackFolders().forEach { chosen[it.id] = it }
        find<ListView>(R.id.entries).apply {
            adapter = entries
            setOnItemClickListener { _, _, i, _ -> entries.items[i].let { if (it.canOpen) open(it.path) else toggle(it) } }
        }
        find<View>(R.id.up).setOnClickListener { open(FolderTree.parent(path)) }
        find<View>(R.id.done).setOnClickListener { finish() }
        find<CheckBox>(R.id.hide_empty).setOnCheckedChangeListener { _, _ -> showFolders() }
        open(savedInstanceState?.getString(PATH).orEmpty())
        load({ MediaLibrary(this).folders() }) { result ->
            val found = result.orReport(emptyList())
            // Folders of a group stay known after their last file was uploaded and deleted.
            val emptied = (Settings(this).groups.flatMap { it.folders } + chosen.values)
                .distinctBy { it.id }.filter { known -> found.none { it.id == known.id } }.map { it.copy(count = 0) }
            folders = found + emptied
            find<CheckBox>(R.id.hide_empty).text = "Ẩn thư mục rỗng (${folders.count { it.count == 0 }})"
            showFolders()
            find<TextView>(R.id.empty).text = "Không thấy thư mục nào có ảnh hoặc video."
        }
    }

    private fun showFolders() {
        val hideEmpty = find<CheckBox>(R.id.hide_empty).isChecked
        tree = FolderTree(folders.filter { it.count > 0 || !hideEmpty })
        while (path.isNotEmpty() && tree.entries(path).isEmpty()) path = FolderTree.parent(path)
        open(path)
        find<TextView>(R.id.empty).showIf(entries.items.isEmpty())
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putStringArray(CHOSEN, chosen.values.pack())
        state.putString(PATH, path)
    }

    private fun open(newPath: String) {
        path = newPath
        entries.items = tree.entries(path)
        find<ListView>(R.id.entries).setSelection(0)
        find<View>(R.id.up).showIf(path.isNotEmpty())
        find<TextView>(R.id.path).text = (listOf("Điện thoại") + path.split("/").filter { it.isNotEmpty() }).joinToString(" › ")
        followBack()
        showChosen()
    }

    private fun toggle(entry: FolderTree.Entry) {
        val free = entry.inside.filter { it.id !in takenBy }
        if (free.all { it.id in chosen }) free.forEach { chosen.remove(it.id) } else free.forEach { chosen[it.id] = it }
        entries.notifyDataSetChanged()
        showChosen()
    }

    private fun showChosen() {
        find<Button>(R.id.done).text = if (chosen.isEmpty()) "Xong" else "Xong, đã chọn ${chosen.size} thư mục"
        setResult(RESULT_OK, Intent().putExtra(CHOSEN, chosen.values.pack()))
    }

    /** Back goes up one level first. Android 16 only honours the callback, older versions only onBackPressed. */
    private fun followBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        backCallback?.let(onBackInvokedDispatcher::unregisterOnBackInvokedCallback)
        backCallback = if (path.isEmpty()) null else OnBackInvokedCallback { open(FolderTree.parent(path)) }
            .also { onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it) }
    }

    @Deprecated("Used up to Android 15")
    @Suppress("DEPRECATION")
    @SuppressLint("GestureBackNavigation") // newer versions use the callback above
    override fun onBackPressed() {
        if (path.isEmpty()) super.onBackPressed() else open(FolderTree.parent(path))
    }

    private inner class Entries : BaseAdapter() {
        var items: List<FolderTree.Entry> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, reused: View?, parent: ViewGroup): View {
            val view = reused ?: layoutInflater.inflate(R.layout.folder_row, parent, false)
            val entry = items[position]
            val free = entry.inside.filter { it.id !in takenBy }
            val ticked = free.count { it.id in chosen }
            view.findViewById<TextView>(R.id.name).text = entry.name
            view.findViewById<TextView>(R.id.detail).text = when {
                free.isEmpty() -> "Đã thuộc nhóm ${takenBy[entry.inside.first().id]}"
                entry.canOpen -> "${entry.files} file, ${entry.inside.size} thư mục" + if (ticked > 0) ", đã chọn $ticked" else ""
                entry.files == 0 -> "Rỗng"
                else -> "${entry.files} file"
            }
            view.findViewById<View>(R.id.open).showIf(entry.canOpen)
            view.findViewById<CheckBox>(R.id.tick).apply {
                isEnabled = free.isNotEmpty()
                isChecked = free.isNotEmpty() && ticked == free.size
                contentDescription = "Chọn ${entry.name}"
                setOnClickListener { toggle(entry) }
            }
            return view
        }
    }

    companion object {
        const val CHOSEN = "chosen"
        private const val PATH = "path"
    }
}
