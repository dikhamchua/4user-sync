package vn.foursync.background

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.PersistableBundle
import vn.foursync.data.Database
import vn.foursync.data.Settings
import vn.foursync.sync.Summary

/** Starts and stops a sync in whichever way this Android version keeps alive in the background. */
object Sync {
    const val GROUPS = "groups"
    private const val JOB_ID = 1

    /** Android keeps listing a finished job for a moment; without this it would look like a job on hold. */
    private var finished = false

    /** Must be called while the app is on screen. Returns false if Android refused. */
    fun start(context: Context, groupIds: List<String>): Boolean {
        finished = false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            context.startForegroundService(
                Intent(context, SyncService::class.java).putExtra(GROUPS, groupIds.toTypedArray()),
            )
            return true
        }
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, SyncJob::class.java))
            .setUserInitiated(true)
            .setRequiredNetwork(anyNetwork())
            .setExtras(PersistableBundle().apply { putStringArray(GROUPS, groupIds.toTypedArray()) })
            .build()
        val accepted = scheduler(context).schedule(job) == JobScheduler.RESULT_SUCCESS
        val offline = context.getSystemService(ConnectivityManager::class.java).activeNetwork == null
        if (accepted && offline) Notifications(context).showWaiting()
        return accepted
    }

    /** Also drops a job that Android put on hold until the network returns. */
    fun stop(context: Context) {
        SyncRunner.cancel()
        scheduler(context).cancel(JOB_ID)
        Notifications(context).hideWaiting()
        context.stopService(Intent(context, SyncService::class.java))
    }

    /** True when a sync waits for the network and Android will start it again by itself. */
    fun isOnHold(context: Context) =
        SyncRunner.progress == null && !finished && scheduler(context).getPendingJob(JOB_ID) != null

    /** Stores the result for the main screen and tells the person. */
    internal fun finish(context: Context, summary: Summary) {
        finished = true
        val settings = Settings(context)
        val deletable = settings.groups.any { it.deleteAfter }
        val waiting = if (deletable) Database.get(context).deletes.all().size else 0
        val counts = "${summary.uploaded} file mới, ${summary.existing} đã có sẵn, ${summary.failed} lỗi."
        val stopped = summary.stopped?.let { "${it.code.text} (mã ${it.code.id}) Bấm đồng bộ lại để làm tiếp. " }.orEmpty()
        val ask = if (waiting > 0) " Bấm vào đây để xóa $waiting file đã lưu khỏi điện thoại." else ""
        settings.lastResult = stopped + counts
        val title = when {
            summary.stopped != null -> "Chưa tải xong"
            summary.failed > 0 -> "Đã tải xong, có lỗi"
            else -> "Đã tải xong"
        }
        Notifications(context).finished(title, stopped + counts + ask, askDelete = waiting > 0)
    }

    /**
     * Any connection, VPN included. JobInfo.NETWORK_TYPE_ANY would also demand proven internet
     * access, so a home Wi-Fi without internet would never start although Immich is reachable.
     */
    private fun anyNetwork() = NetworkRequest.Builder()
        .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        .build()

    private fun scheduler(context: Context) = context.getSystemService(JobScheduler::class.java)
}
