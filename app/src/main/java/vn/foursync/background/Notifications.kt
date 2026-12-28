package vn.foursync.background

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import vn.foursync.R
import vn.foursync.sync.Progress
import vn.foursync.ui.MainActivity

class Notifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(
            NotificationChannel(RUNNING, "Đang tải lên", NotificationManager.IMPORTANCE_LOW),
        )
        manager.createNotificationChannel(
            NotificationChannel(FINISHED, "Đã tải xong", NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    /** Android's own page where the person picks the sound of the "finished" notification or mutes it. */
    fun soundSettings(): Intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, FINISHED)

    /** Shows and plays the notification the person will get after a sync. */
    fun sample() = finished("Đã tải xong (thử)", "Đây là thông báo bạn sẽ thấy khi tải xong.", askDelete = false)

    fun running(progress: Progress?): Notification {
        val p = progress ?: Progress()
        return Notification.Builder(context, RUNNING)
            .setSmallIcon(R.drawable.ic_up)
            .setContentTitle(if (p.waiting || p.total == 0) p.summary() else "Đang tải lên Immich: ${p.percent}%")
            .setContentText(p.fileLines().singleOrNull() ?: p.countLine())
            .setStyle(Notification.BigTextStyle().bigText((listOf(p.countLine()) + p.fileLines()).joinToString("\n").trim()))
            .setProgress(100, p.percent, p.total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .apply {
                // Android 12 and later may otherwise hide it for the first 10 seconds.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
            .setContentIntent(openApp(askDelete = false))
            .build()
    }

    fun areEnabled(): Boolean = manager.areNotificationsEnabled()

    fun updateRunning(progress: Progress) = manager.notify(RUNNING_ID, running(progress))

    /** Android shows nothing by itself while a paused job waits for the network. */
    fun showWaiting() = manager.notify(WAITING_ID, running(Progress(waiting = true)))

    fun hideWaiting() = manager.cancel(WAITING_ID)

    fun finished(title: String, text: String, askDelete: Boolean) = manager.notify(
        FINISHED_ID,
        Notification.Builder(context, FINISHED)
            .setSmallIcon(R.drawable.ic_up)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(askDelete))
            .build(),
    )

    private fun openApp(askDelete: Boolean): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.ASK_DELETE, askDelete)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context, if (askDelete) 1 else 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        const val RUNNING_ID = 1
        private const val FINISHED_ID = 2
        private const val WAITING_ID = 3
        private const val RUNNING = "running"
        private const val FINISHED = "finished"
    }
}
