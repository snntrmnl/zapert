package app.zapert.core

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * Boot: only schedules [AutostartJob]. Root checks and starting can take longer than a broadcast is
 * allowed to run, a job has minutes and is not tied to the receiver.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = Prefs(context)
        if (!prefs.autostart || !prefs.wantRunning) return
        val job = JobInfo.Builder(AutostartJob.ID, ComponentName(context, AutostartJob::class.java))
            .setOverrideDeadline(0)
            .build()
        context.getSystemService(JobScheduler::class.java).schedule(job)
    }
}
