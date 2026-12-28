package vn.foursync.background

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import vn.foursync.sync.Progress

/** Android 11 to 13: a foreground service, because user-initiated transfer jobs do not exist there. */
class SyncService : Service() {
    private var listener: ((Progress?) -> Unit)? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notifications = Notifications(this)
        startForeground(Notifications.RUNNING_ID, notifications.running(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (listener != null) return START_NOT_STICKY // already running

        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "4user-sync:upload")
            .apply { acquire(MAX_RUN_MS) }
        listener = { p: Progress? -> if (p != null) notifications.updateRunning(p) }.also(SyncRunner::listen)
        val groups = intent?.getStringArrayExtra(Sync.GROUPS).orEmpty().toSet()
        SyncRunner.start(this, groups) { summary ->
            if (summary != null) Sync.finish(this, summary)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        listener?.let(SyncRunner::unlisten)
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private companion object {
        const val MAX_RUN_MS = 12 * 60 * 60 * 1000L
    }
}
