package vn.foursync.background

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import vn.foursync.data.Database
import vn.foursync.data.ImmichClient
import vn.foursync.data.MediaLibrary
import vn.foursync.data.Settings
import vn.foursync.sync.ErrorCode
import vn.foursync.sync.Progress
import vn.foursync.sync.Summary
import vn.foursync.sync.SyncEngine
import vn.foursync.sync.SyncError
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Runs one sync at a time on a low-priority thread and tells the screens how it goes. */
object SyncRunner {
    /** Null while nothing runs. Read and changed on the main thread only. */
    var progress: Progress? = null
        private set

    private class Run(val cancelled: AtomicBoolean = AtomicBoolean(false), @Volatile var client: ImmichClient? = null)

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(Progress?) -> Unit>()

    @Volatile
    private var current: Run? = null

    fun listen(listener: (Progress?) -> Unit) {
        listeners += listener
        listener(progress)
    }

    fun unlisten(listener: (Progress?) -> Unit) {
        listeners -= listener
    }

    /** [onDone] gets null when the run was cancelled through [cancel]. Called on the main thread. */
    fun start(context: Context, groupIds: Set<String>, onDone: (Summary?) -> Unit) {
        val app = context.applicationContext
        val run = Run()
        current = run
        publish(Progress())
        executor.execute {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val summary = sync(app, groupIds, run)
            main.post {
                // The result is stored before the screens hear that the run is over and read it.
                onDone(summary.takeIf { it.stopped?.code != ErrorCode.CANCELLED })
                if (current === run) {
                    current = null
                    publish(null)
                }
            }
        }
    }

    fun cancel() {
        val run = current ?: return
        run.cancelled.set(true)
        // Closing a socket is network work, which Android forbids on the main thread.
        Thread { run.client?.abort() }.start()
    }

    private fun sync(app: Context, groupIds: Set<String>, run: Run): Summary {
        val database = Database.get(app)
        return try {
            val settings = Settings(app)
            val client = settings.client().also { run.client = it }
            val engine = SyncEngine(
                MediaLibrary(app), client, database.digests, database.deletes, database.log,
                cancelled = run.cancelled::get, onProgress = throttled(run),
            )
            engine.run(settings.groups.filter { it.id in groupIds })
        } catch (e: Exception) {
            val error = SyncError(ErrorCode.UNEXPECTED, e.stackTraceToString().take(1500), e)
            database.log.error(error)
            Summary(stopped = error)
        } finally {
            database.trimLog()
        }
    }

    /** The engine reports every 64 KB; the screen and the notification need far less. */
    private fun throttled(run: Run): (Progress) -> Unit {
        var last = 0L
        var shown = Progress()
        return { value ->
            val now = SystemClock.elapsedRealtime()
            val newPhase = value.waiting != shown.waiting || value.total != shown.total
            if (newPhase || now - last >= PROGRESS_INTERVAL_MS) {
                last = now
                shown = value
                main.post { if (current === run) publish(value) }
            }
        }
    }

    private fun publish(value: Progress?) {
        progress = value
        listeners.forEach { it(value) }
    }

    private const val PROGRESS_INTERVAL_MS = 700L
}
