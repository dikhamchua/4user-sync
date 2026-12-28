package vn.foursync.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.TextView
import vn.foursync.R
import vn.foursync.data.Database
import vn.foursync.sync.ErrorCode
import vn.foursync.sync.SyncError
import java.util.concurrent.Executors

/** Shared by all screens: safe margins around system bars, messages, and work off the main thread. */
abstract class Screen(private val layout: Int) : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(layout)
        find<View>(R.id.root).setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsets.CONSUMED
        }
        @Suppress("DEPRECATION") // needed up to Android 14; later versions always draw this way
        window.setDecorFitsSystemWindows(false)
    }

    /**
     * Shows a message inside the screen, above the keyboard and the navigation bar. Android's own
     * Toast cuts text after two lines, too short for an error with its cause and code.
     */
    protected fun message(text: String) {
        val root = find<LinearLayout>(R.id.root)
        val bar = root.findViewById<TextView>(R.id.message_bar)
            ?: layoutInflater.inflate(R.layout.message_bar, root, false).also { root.addView(it) } as TextView
        bar.text = text
        bar.showIf(true)
        bar.setOnClickListener { it.showIf(false) }
        main.removeCallbacksAndMessages(bar)
        main.postDelayed({ bar.showIf(false) }, bar, MESSAGE_MS)
    }

    /** Keeps an error in the log and returns the text to show for it. */
    protected fun record(error: Throwable): String {
        val known = error as? SyncError ?: SyncError(ErrorCode.UNEXPECTED, error.toString(), error)
        executor.execute { Database.get(this).log.error(known) }
        return known.forPerson()
    }

    /** Tells the person what went wrong and keeps it in the log. */
    protected fun report(error: Throwable, before: String = "") = message("$before ${record(error)}".trim())

    /** The loaded value, or [default] after reporting why there is none. */
    protected fun <T> Result<T>.orReport(default: T): T = getOrElse {
        report(it)
        default
    }

    /** Opens one of Android's settings pages. A phone without that page gets the page of this app instead. */
    protected fun openAndroidSettings(page: Intent) = try {
        startActivity(page)
    } catch (e: ActivityNotFoundException) {
        record(e)
        val appPage = Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        runCatching { startActivity(appPage) }.onFailure { report(it) }.getOrDefault(Unit)
    }

    protected fun <T : View> find(id: Int): T = findViewById(id)

    /** Runs [work] in the background, then [done] on screen unless the screen is gone. */
    protected fun <T> load(work: () -> T, done: (Result<T>) -> Unit) {
        executor.execute {
            val result = runCatching(work)
            main.post { if (!isDestroyed) done(result) }
        }
    }

    protected fun View.showIf(visible: Boolean) {
        visibility = if (visible) View.VISIBLE else View.GONE
    }

    private companion object {
        const val MESSAGE_MS = 8_000L
        val executor = Executors.newCachedThreadPool()
        val main = Handler(Looper.getMainLooper())
    }
}
