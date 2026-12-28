package vn.foursync.ui

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import vn.foursync.R
import vn.foursync.background.Notifications
import vn.foursync.data.ConnectionTest
import vn.foursync.data.ImmichClient
import vn.foursync.data.Settings

class SettingsActivity : Screen(R.layout.settings) {
    private val settings by lazy { Settings(this) }
    private val url by lazy { find<EditText>(R.id.url) }
    private val key by lazy { find<EditText>(R.id.key) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            url.setText(settings.url)
            key.setText(settings.apiKey)
        }
        find<View>(R.id.test).setOnClickListener { test { version -> show("Kết nối tốt. Immich $version.") } }
        val notifications = Notifications(this)
        find<View>(R.id.sound).setOnClickListener { openAndroidSettings(notifications.soundSettings()) }
        find<View>(R.id.sample).setOnClickListener { notifications.sample() }
        find<View>(R.id.manage_media).showIf(Permissions.canOfferSilentDelete)
        find<View>(R.id.manage_media_open).setOnClickListener { openAndroidSettings(Permissions.silentDeletePage(this)) }
        find<View>(R.id.save).setOnClickListener {
            test { version ->
                settings.saveServer(ImmichClient.normalizeUrl(url.text.toString()), keyText(), version)
                finish()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        find<TextView>(R.id.manage_media_state).text = if (Permissions.deletesSilently(this)) {
            "Đang bật. File đã được Immich xác nhận sẽ bị xóa ngay, Android không hỏi lại."
        } else {
            "Đang tắt. Mỗi lần xóa, Android sẽ hỏi bạn. Muốn bỏ bước này, hãy bật quyền quản lý ảnh và video cho 4user Sync."
        }
    }

    private fun test(onSuccess: (version: String) -> Unit) {
        val address = url.text.toString().trim()
        if (address.isEmpty() || keyText().isEmpty()) return show("Hãy nhập cả địa chỉ và API key.")
        val client = ImmichClient(address, keyText())
        setBusy(true)
        show("Đang kiểm tra...")
        load({ ConnectionTest.run(client) }) { result ->
            setBusy(false)
            result.onSuccess(onSuccess).onFailure { show(record(it)) }
        }
    }

    private fun keyText() = key.text.toString().trim()

    private fun setBusy(busy: Boolean) {
        find<View>(R.id.test).isEnabled = !busy
        find<View>(R.id.save).isEnabled = !busy
    }

    private fun show(text: String) {
        find<TextView>(R.id.result).text = text
    }
}
