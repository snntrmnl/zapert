package app.zapert.core

import android.app.job.JobParameters
import android.app.job.JobService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Starts zapert after boot if it was on. Retried by the system once if it fails for a temporary reason. */
class AutostartJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = scope.launch {
            // null from withTimeoutOrNull = timed out; Controller's null (nothing to do) becomes DONE
            val result = withTimeoutOrNull(3 * 60_000L) { Controller.autostart(applicationContext) ?: DONE }
            ZapretTileService.requestUpdate(applicationContext)
            // root not granted yet, a busy lock or a timeout right after boot: the system retries with backoff
            val retry = result == null || result.failure == Zapret.Failure.Busy || result.failure == Zapret.Failure.Root
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        const val ID = 7301
        private val DONE = Zapret.Outcome(true)
    }
}
