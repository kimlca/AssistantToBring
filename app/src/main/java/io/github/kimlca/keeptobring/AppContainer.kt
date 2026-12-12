package io.github.kimlca.keeptobring

import android.content.Context
import io.github.kimlca.keeptobring.alexa.AlexaInbox
import io.github.kimlca.keeptobring.alexa.AlexaSetup
import io.github.kimlca.keeptobring.alexa.api.AlexaListsApi
import io.github.kimlca.keeptobring.alexa.auth.AlexaAccountStore
import io.github.kimlca.keeptobring.alexa.auth.AmazonAuthClient
import io.github.kimlca.keeptobring.core.SecretStore
import io.github.kimlca.keeptobring.keep.KeepInbox
import io.github.kimlca.keeptobring.keep.KeepSetup
import io.github.kimlca.keeptobring.keep.KeepStateStore
import io.github.kimlca.keeptobring.keep.api.KeepApi
import io.github.kimlca.keeptobring.keep.auth.AndroidTls
import io.github.kimlca.keeptobring.keep.auth.GoogleAuthClient
import io.github.kimlca.keeptobring.keep.auth.KeepAccountStore
import io.github.kimlca.keeptobring.keep.auth.TlsSocketAuthTransport
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Wires the app's objects together, once per process. */
class AppContainer(context: Context) {
    private val secrets = SecretStore.create(context.applicationContext)

    val keepAccounts = KeepAccountStore(secrets)

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    private val googleAuth = GoogleAuthClient(
        TlsSocketAuthTransport(configureSocket = AndroidTls::enableSessionTickets),
    )

    val keepInbox = KeepInbox(KeepStateStore(File(context.applicationContext.noBackupFilesDir, "keep_state.json")))

    val keepSetup = KeepSetup(keepAccounts, googleAuth, keepInbox) { tokens -> KeepApi(httpClient, tokens) }

    /** Amazon calls must see redirects and Set-Cookie headers themselves. */
    private val amazonClient: OkHttpClient = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    val alexaAccounts = AlexaAccountStore(secrets)

    val alexaInbox = AlexaInbox(File(context.applicationContext.noBackupFilesDir, "alexa_state.json"))

    val alexaSetup = AlexaSetup(alexaAccounts, AmazonAuthClient(amazonClient), alexaInbox) { sessions ->
        AlexaListsApi(amazonClient, sessions)
    }
}
