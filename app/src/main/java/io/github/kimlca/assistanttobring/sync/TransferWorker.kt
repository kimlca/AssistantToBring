package io.github.kimlca.assistanttobring.sync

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
 * Step W: the same run as "Transfer now", every 15 minutes (Android's shortest
 * interval) while the phone is online. [Transfer.run] is synchronized, and the
 * work is unique, so two runs never overlap.
 */
class TransferWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as AssistantToBringApp).container
        withContext(Dispatchers.IO) {
            val run = container.transfer.run(automatic = true)
            runCatching { container.connectionCheck.afterTransfer(run) }
            runCatching { container.watchTransfer() }
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "transfer"
        const val INTERVAL_MINUTES = 15L

        /** Starts or stops the automatic transfer; keeps the schedule if it is already running. */
        fun schedule(context: Context, enabled: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!enabled) {
                work.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<TransferWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            work.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
