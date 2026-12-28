package vn.foursync.ui

import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import vn.foursync.R
import vn.foursync.data.Database
import vn.foursync.data.LogEntry
import vn.foursync.data.LogExport

/** Every file's result with its error code, and a button to send it all. */
class LogActivity : Screen(R.layout.log) {
    private var errorsOnly = false
    private val entries = Entries()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        errorsOnly = savedInstanceState?.getBoolean("errorsOnly") ?: false
        find<ListView>(R.id.entries).adapter = entries
        find<View>(R.id.filter).setOnClickListener {
            errorsOnly = !errorsOnly
            refresh()
        }
        find<View>(R.id.share).setOnClickListener { share() }
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putBoolean("errorsOnly", errorsOnly)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        find<Button>(R.id.filter).text = if (errorsOnly) "Xem tất cả" else "Chỉ xem lỗi"
        load({ Database.get(this).logEntries(errorsOnly) }) { result ->
            entries.items = result.orReport(emptyList())
            find<View>(R.id.empty).showIf(entries.items.isEmpty())
            find<View>(R.id.entries).showIf(entries.items.isNotEmpty())
        }
    }

    private fun share() = load({ LogExport(this).save() }) { result ->
        result.onSuccess { uri ->
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            message("Đã lưu nhật ký vào thư mục Tải xuống.")
            startActivity(Intent.createChooser(send, "Gửi nhật ký"))
        }.onFailure { report(it) }
    }

    private inner class Entries : BaseAdapter() {
        var items: List<LogEntry> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, reused: View?, parent: ViewGroup): View {
            val view = reused ?: layoutInflater.inflate(R.layout.log_row, parent, false)
            val entry = items[position]
            view.findViewById<TextView>(R.id.time).text = buildString {
                append(DateFormat.format("dd/MM HH:mm:ss", entry.time))
                if (entry.isError) append(" · Lỗi ${entry.code}")
            }
            view.findViewById<TextView>(R.id.time).setTextColor(getColor(if (entry.isError) R.color.danger else R.color.muted))
            view.findViewById<TextView>(R.id.file).apply {
                text = entry.file
                showIf(entry.file.isNotEmpty())
            }
            view.findViewById<TextView>(R.id.message).text = entry.message
            return view
        }
    }
}
