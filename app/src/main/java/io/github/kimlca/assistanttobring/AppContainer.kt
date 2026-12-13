package io.github.kimlca.assistanttobring

import android.content.Context
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import io.github.kimlca.assistanttobring.alexa.AlexaInbox
import io.github.kimlca.assistanttobring.alexa.AlexaSetup
import io.github.kimlca.assistanttobring.alexa.api.AlexaListsApi
import io.github.kimlca.assistanttobring.alexa.auth.AlexaAccountStore
import io.github.kimlca.assistanttobring.alexa.auth.AmazonAuthClient
import io.github.kimlca.assistanttobring.bring.BringCatalog
import io.github.kimlca.assistanttobring.bring.BringSetup
import io.github.kimlca.assistanttobring.bring.BringTarget
import io.github.kimlca.assistanttobring.bring.api.BringApi
import io.github.kimlca.assistanttobring.bring.auth.BringAccountStore
import io.github.kimlca.assistanttobring.bring.auth.BringAuthClient
import io.github.kimlca.assistanttobring.core.SecretStore
import io.github.kimlca.assistanttobring.health.BackgroundHealth
import io.github.kimlca.assistanttobring.health.ConnectionAlerts
import io.github.kimlca.assistanttobring.health.ConnectionCheck
import io.github.kimlca.assistanttobring.health.DiagnosticReport
import io.github.kimlca.assistanttobring.health.Health
import io.github.kimlca.assistanttobring.health.Service
import io.github.kimlca.assistanttobring.health.SystemAlertNotifier
import io.github.kimlca.assistanttobring.health.TransferWatch
import io.github.kimlca.assistanttobring.sync.Failure
import io.github.kimlca.assistanttobring.sync.AlexaTransferSource
import io.github.kimlca.assistanttobring.sync.KeepTransferSource
import io.github.kimlca.assistanttobring.sync.Transfer
import io.github.kimlca.assistanttobring.sync.TransferJournal
import io.github.kimlca.assistanttobring.sync.TransferSettings
import io.github.kimlca.assistanttobring.update.UpdateClient
import io.github.kimlca.assistanttobring.update.UpdateManager
import io.github.kimlca.assistanttobring.keep.KeepInbox
import io.github.kimlca.assistanttobring.keep.KeepSetup
import io.github.kimlca.assistanttobring.keep.KeepStateStore
import io.github.kimlca.assistanttobring.keep.api.KeepApi
import io.github.kimlca.assistanttobring.keep.auth.AndroidTls
import io.github.kimlca.assistanttobring.keep.auth.GoogleAuthClient
import io.github.kimlca.assistanttobring.keep.auth.KeepAccountStore
import io.github.kimlca.assistanttobring.keep.auth.TlsSocketAuthTransport
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import java.time.Instant
import java.time.ZoneId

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

    val bringAccounts = BringAccountStore(secrets)

    private val bringTarget = BringTarget(File(context.applicationContext.noBackupFilesDir, "bring_state.json"))

    val bringSetup = BringSetup(
        accounts = bringAccounts,
        auth = BringAuthClient(httpClient),
        target = bringTarget,
        catalog = BringCatalog(
            File(context.applicationContext.noBackupFilesDir, "bring_articles"),
            BringCatalog.downloader(httpClient),
        ),
        apiFactory = { account, tokens -> BringApi(httpClient, account, tokens) },
    )

    val transferSettings = TransferSettings(File(context.applicationContext.noBackupFilesDir, "transfer_settings.json"))

    val transfer = Transfer(
        sources = listOf(
            KeepTransferSource(keepAccounts, keepSetup, keepInbox),
            AlexaTransferSource(alexaAccounts, alexaSetup, alexaInbox),
        ),
        destination = bringSetup::destination,
        journal = TransferJournal(File(context.applicationContext.noBackupFilesDir, "transfer_journal.json")),
        clearMode = { transferSettings.load().clearMode },
        targetListUuid = { bringTarget.load().selectedListUuid },
    )

    val notifier = SystemAlertNotifier(context)

    /** Background check of every connection; reads afresh, transfers nothing. */
    val connectionCheck = ConnectionCheck(
        checks = mapOf(
            Service.KEEP to {
                when (keepAccounts.load()) {
                    KeepAccountStore.State.NotSetUp -> Health.NotSetUp
                    is KeepAccountStore.State.NeedsLogin -> SIGN_IN_NEEDED
                    is KeepAccountStore.State.Ready -> keepSetup.refresh().let { Health.Ok }
                }
            },
            Service.ALEXA to {
                when (alexaAccounts.load()) {
                    AlexaAccountStore.State.NotSetUp -> Health.NotSetUp
                    AlexaAccountStore.State.NeedsLogin -> SIGN_IN_NEEDED
                    is AlexaAccountStore.State.Ready -> alexaSetup.refresh().let { Health.Ok }
                }
            },
            Service.BRING to {
                when (bringAccounts.load()) {
                    BringAccountStore.State.NotSetUp -> Health.NotSetUp
                    is BringAccountStore.State.NeedsLogin -> SIGN_IN_NEEDED
                    is BringAccountStore.State.Ready -> bringSetup.refresh().let { Health.Ok }
                }
            },
        ),
        alerts = ConnectionAlerts(File(context.applicationContext.noBackupFilesDir, "connection_alerts.json")),
        notifier = notifier,
    )

    private val transferWatch = TransferWatch(
        File(context.applicationContext.noBackupFilesDir, "transfer_watch.json"),
        notifier,
    )

    /** Notifies if the automatic transfer stopped running or items hang; after background work only. */
    fun watchTransfer() {
        val settings = transferSettings.load()
        transferWatch.check(settings.automatic, settings.automaticSince, transfer.status())
    }

    /** See [DiagnosticReport]; reads local state only, no network. */
    fun diagnosticReport(context: Context): String {
        val app = context.applicationContext
        val info = runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull()
        fun <T> safe(block: () -> T): T? = runCatching(block).getOrNull()
        val keep = when (safe { keepAccounts.load() }) {
            null -> DiagnosticReport.Account("unreadable")
            KeepAccountStore.State.NotSetUp -> DiagnosticReport.Account("not set up")
            is KeepAccountStore.State.NeedsLogin -> DiagnosticReport.Account("NEEDS SIGN-IN")
            is KeepAccountStore.State.Ready -> DiagnosticReport.Account("signed in", safe { keepInbox.overview() }?.let { listState(it.selected != null, it.selectedMissing) })
        }
        val alexa = when (safe { alexaAccounts.load() }) {
            null -> DiagnosticReport.Account("unreadable")
            AlexaAccountStore.State.NotSetUp -> DiagnosticReport.Account("not set up")
            AlexaAccountStore.State.NeedsLogin -> DiagnosticReport.Account("NEEDS SIGN-IN")
            is AlexaAccountStore.State.Ready -> DiagnosticReport.Account("signed in", safe { alexaInbox.overview() }?.let { listState(it.selected != null, it.selectedMissing) })
        }
        val bring = when (safe { bringAccounts.load() }) {
            null -> DiagnosticReport.Account("unreadable")
            BringAccountStore.State.NotSetUp -> DiagnosticReport.Account("not set up")
            is BringAccountStore.State.NeedsLogin -> DiagnosticReport.Account("NEEDS SIGN-IN")
            is BringAccountStore.State.Ready -> DiagnosticReport.Account("signed in", safe { bringSetup.overview() }?.let { listState(it.selected != null, it.selectedMissing) })
        }
        val updateSettings = safe { updates.settings() }
        return DiagnosticReport.build(
            DiagnosticReport.Input(
                now = Instant.now(),
                zone = ZoneId.systemDefault(),
                appVersion = info?.versionName ?: "?",
                appVersionCode = info?.let { PackageInfoCompat.getLongVersionCode(it) } ?: -1,
                androidRelease = Build.VERSION.RELEASE,
                sdk = Build.VERSION.SDK_INT,
                device = "${Build.MANUFACTURER} ${Build.MODEL}",
                language = app.resources.configuration.locales[0].toLanguageTag(),
                background = BackgroundHealth.status(app),
                notifications = notifier.enabled(),
                accounts = mapOf(Service.KEEP to keep, Service.ALEXA to alexa, Service.BRING to bring),
                settings = transferSettings.load(),
                status = transfer.status(),
                alerts = connectionCheck.state(),
                includePrereleases = updateSettings?.includePrereleases,
                lastUpdateCheck = updateSettings?.lastCheck,
            ),
        )
    }

    private fun listState(chosen: Boolean, missing: Boolean) = when {
        missing -> "MISSING"
        chosen -> "chosen"
        else -> "NOT CHOSEN"
    }

    /** In-app updates from the GitHub releases. */
    val updates = UpdateManager(
        context = context,
        client = UpdateClient(httpClient),
        stateFile = File(context.applicationContext.noBackupFilesDir, "update_state.json"),
        notify = { version -> notifier.showUpdate(version.toString()) },
    )

    private companion object {
        val SIGN_IN_NEEDED = Health.Broken(Failure(Failure.Kind.SIGN_IN))
    }
}
