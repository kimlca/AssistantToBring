package io.github.kimlca.assistanttobring

import android.app.Application

class AssistantToBringApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
