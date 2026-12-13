package io.github.kimlca.assistanttobring

import android.app.Application
import io.github.kimlca.assistanttobring.health.ConnectionCheckWorker

class AssistantToBringApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        ConnectionCheckWorker.schedule(this)
    }
}
