package io.github.kimlca.assistanttobring.health

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.kimlca.assistanttobring.AssistantToBringApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Checks every connection in the background (see [ConnectionCheck]). Only runs
 * with a network connection, so a phone without signal does not cause alerts.
 */
class ConnectionCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as AssistantToBringApp).container
        withContext(Dispatchers.IO) {
            container.connectionCheck.run()
            // Also notices when the automatic transfer has stopped running.
            runCatching { container.watchTransfer() }
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "connection-check"
        const val INTERVAL_HOURS = 6L

        /** Once per app start; keeps the existing schedule. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<ConnectionCheckWorker>(INTERVAL_HOURS, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
