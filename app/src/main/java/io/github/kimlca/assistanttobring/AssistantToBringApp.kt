package io.github.kimlca.assistanttobring

import android.app.Application
import io.github.kimlca.assistanttobring.health.ConnectionCheckWorker
import io.github.kimlca.assistanttobring.sync.TransferWorker

class AssistantToBringApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        ConnectionCheckWorker.schedule(this)
        TransferWorker.schedule(this, container.transferSettings.load().automatic)
    }
}
