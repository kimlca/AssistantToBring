package io.github.kimlca.keeptobring

import android.app.Application

class KeepToBringApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
