package io.github.kimlca.assistanttobring

import android.app.Application
import io.github.kimlca.assistanttobring.health.ConnectionCheckWorker
import io.github.kimlca.assistanttobring.sync.TransferWorker
import io.github.kimlca.assistanttobring.update.UpdateCheckWorker

class AssistantToBringApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        ConnectionCheckWorker.schedule(this)
        TransferWorker.schedule(this, container.transferSettings.load().automatic)
        UpdateCheckWorker.schedule(this)
    }
}
