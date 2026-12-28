package vn.foursync.background

import android.annotation.SuppressLint
import android.app.job.JobParameters
import android.app.job.JobService
import vn.foursync.sync.Progress

/** Android 14 and later: a user-initiated transfer, paused without network and resumed by the system. */
@SuppressLint("NewApi") // Sync only schedules it from Android 14 on
class SyncJob : JobService() {
    private var listener: ((Progress?) -> Unit)? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val notifications = Notifications(this)
        notifications.hideWaiting()
        setNotification(params, Notifications.RUNNING_ID, notifications.running(null), JOB_END_NOTIFICATION_POLICY_REMOVE)
        listener = { p: Progress? -> if (p != null) notifications.updateRunning(p) }.also(SyncRunner::listen)
        val groups = params.extras.getStringArray(Sync.GROUPS).orEmpty().toSet()
        SyncRunner.start(this, groups) { summary ->
            if (summary == null) return@start // stopped by the system or the person; onStopJob decided what is next
            stopListening()
            Sync.finish(this, summary)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        stopListening()
        SyncRunner.cancel()
        val resumes = params.stopReason != JobParameters.STOP_REASON_CANCELLED_BY_APP &&
            params.stopReason != JobParameters.STOP_REASON_USER
        if (resumes) Notifications(this).showWaiting()
        return resumes
    }

    private fun stopListening() {
        listener?.let(SyncRunner::unlisten)
        listener = null
    }
}
