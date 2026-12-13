package io.github.kimlca.assistanttobring

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kimlca.assistanttobring.health.BackgroundHealth
import io.github.kimlca.assistanttobring.health.Service
import io.github.kimlca.assistanttobring.ui.alexa.AlexaSection
import io.github.kimlca.assistanttobring.ui.alexa.AlexaViewModel
import io.github.kimlca.assistanttobring.ui.alexa.AmazonLoginScreen
import io.github.kimlca.assistanttobring.ui.bring.BringSection
import io.github.kimlca.assistanttobring.ui.bring.BringViewModel
import io.github.kimlca.assistanttobring.ui.common.serviceName
import io.github.kimlca.assistanttobring.ui.health.ConnectionsSection
import io.github.kimlca.assistanttobring.ui.health.ConnectionsViewModel
import io.github.kimlca.assistanttobring.ui.home.ConnectionsScreen
import io.github.kimlca.assistanttobring.ui.home.OverviewScreen
import io.github.kimlca.assistanttobring.ui.home.serviceStatuses
import io.github.kimlca.assistanttobring.ui.settings.AboutSection
import io.github.kimlca.assistanttobring.ui.settings.BackgroundSection
import io.github.kimlca.assistanttobring.ui.setup.GoogleLoginScreen
import io.github.kimlca.assistanttobring.ui.setup.KeepSection
import io.github.kimlca.assistanttobring.ui.setup.KeepSetupViewModel
import io.github.kimlca.assistanttobring.ui.sync.TransferOptions
import io.github.kimlca.assistanttobring.ui.sync.TransferViewModel
import io.github.kimlca.assistanttobring.ui.theme.AssistantToBringTheme
import io.github.kimlca.assistanttobring.ui.update.UpdatesSection
import io.github.kimlca.assistanttobring.ui.update.UpdatesUiState
import io.github.kimlca.assistanttobring.ui.update.UpdatesViewModel
import io.github.kimlca.assistanttobring.update.Version

/** The three pages at the bottom of the screen. */
enum class Tab(@param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    OVERVIEW(R.string.tab_overview, R.drawable.ic_tab_home),
    CONNECTIONS(R.string.tab_connections, R.drawable.ic_tab_connections),
    SETTINGS(R.string.tab_settings, R.drawable.ic_tab_settings),
}

class MainActivity : ComponentActivity() {

    /** A page asked for by a notification; read once by the UI. */
    private var requestedTab by mutableStateOf<Tab?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) requestedTab = tabOf(intent)
        enableEdgeToEdge()
        setContent {
            AssistantToBringTheme {
                App(requestedTab = requestedTab, onTabHandled = { requestedTab = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestedTab = tabOf(intent)
    }

    private fun tabOf(intent: Intent?): Tab? = when (intent?.getStringExtra(EXTRA_OPEN)) {
        OPEN_SETTINGS -> Tab.SETTINGS
        OPEN_CONNECTIONS -> Tab.CONNECTIONS
        else -> null
    }

    companion object {
        /** Extra for notifications: which page to show. */
        const val EXTRA_OPEN = "io.github.kimlca.assistanttobring.OPEN"
        const val OPEN_SETTINGS = "settings"
        const val OPEN_CONNECTIONS = "connections"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(requestedTab: Tab?, onTabHandled: () -> Unit) {
    val keepSetup: KeepSetupViewModel = viewModel()
    val keepState by keepSetup.state.collectAsStateWithLifecycle()
    val alexa: AlexaViewModel = viewModel()
    val alexaState by alexa.state.collectAsStateWithLifecycle()
    val bring: BringViewModel = viewModel()
    val bringState by bring.state.collectAsStateWithLifecycle()
    val transfer: TransferViewModel = viewModel()
    val transferState by transfer.state.collectAsStateWithLifecycle()
    val connections: ConnectionsViewModel = viewModel()
    val connectionsState by connections.state.collectAsStateWithLifecycle()
    val updates: UpdatesViewModel = viewModel()
    val updatesState by updates.state.collectAsStateWithLifecycle()

    val context = LocalContext.current
    var background by remember { mutableStateOf(BackgroundHealth.status(context)) }
    var tab by rememberSaveable { mutableStateOf(Tab.OVERVIEW) }
    var service by rememberSaveable { mutableStateOf(Service.KEEP) }
    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            tab = requestedTab
            onTabHandled()
        }
    }
    // Back from the permission dialog, the Android settings or a notification,
    // or after background runs: show what changed meanwhile.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        connections.reload()
        transfer.reload()
        keepSetup.reload()
        alexa.reload()
        bring.reload()
        updates.reload()
        background = BackgroundHealth.status(context)
    }
    // Another list chosen or a card refreshed (or signed in): counts and alerts may have changed.
    LaunchedEffect(keepState.overview, alexaState.overview, bringState.overview) {
        transfer.reload()
        connections.reload()
    }
    val reloadSources = {
        keepSetup.reload()
        alexa.reload()
        bring.reload()
    }
    val onTransfer = {
        transfer.transferNow {
            reloadSources()
            connections.reload()
        }
    }
    val onCheckNow = {
        connections.checkNow {
            reloadSources()
            transfer.reload()
        }
    }

    // The sign-in pages take the whole screen.
    val amazonLogin = alexaState.login
    if (amazonLogin != null || keepState.loginOpen) {
        Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
            val content = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).imePadding()
            if (amazonLogin != null) {
                AmazonLoginScreen(
                    url = amazonLogin.request.url,
                    device = amazonLogin.device,
                    onCode = alexa::onCode,
                    onCancel = alexa::closeLogin,
                    modifier = content,
                )
            } else {
                GoogleLoginScreen(onToken = keepSetup::onLoginToken, onCancel = keepSetup::closeLogin, modifier = content)
            }
        }
        return
    }

    BackHandler(enabled = tab != Tab.OVERVIEW) { tab = Tab.OVERVIEW }
    val res = LocalResources.current
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = { TopAppBar(title = { Text(stringResource(if (tab == Tab.OVERVIEW) R.string.app_name else tab.label)) }) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { entry ->
                    NavigationBarItem(
                        selected = tab == entry,
                        onClick = { tab = entry },
                        icon = { Icon(painterResource(entry.icon), contentDescription = null) },
                        label = { Text(stringResource(entry.label)) },
                    )
                }
            }
        },
    ) { innerPadding ->
        val content = Modifier
            .padding(innerPadding)
            .consumeWindowInsets(innerPadding)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
        when (tab) {
            Tab.OVERVIEW -> OverviewScreen(
                transfer = transferState,
                targetList = bringState.overview?.selected?.name,
                onTransfer = onTransfer,
                statuses = serviceStatuses(res, keepState, alexaState, bringState, connectionsState),
                onOpenService = {
                    service = it
                    tab = Tab.CONNECTIONS
                },
                notificationsOff = !connectionsState.notificationsEnabled,
                backgroundRestricted = !background.ready,
                updateVersion = newerVersion(updatesState)?.toString(),
                onOpenSettings = { tab = Tab.SETTINGS },
                modifier = content,
            )
            Tab.CONNECTIONS -> ConnectionsScreen(
                selected = service,
                names = Service.entries.associateWith { serviceName(res, it) },
                onSelect = { service = it },
                modifier = content,
            ) { selected ->
                when (selected) {
                    Service.KEEP -> KeepSection(keepState, keepSetup)
                    Service.ALEXA -> AlexaSection(alexaState, alexa)
                    Service.BRING -> BringSection(bringState, bring)
                }
            }
            Tab.SETTINGS -> Column(modifier = content, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                transferState.settings?.let { TransferOptions(it, transfer::setClearMode, transfer::setAutomatic) }
                BackgroundSection(background)
                ConnectionsSection(connectionsState, onCheckNow, connections::sendTest, connections::reload)
                UpdatesSection(updatesState, updates::check, updates::install, updates::setIncludePrereleases)
                AboutSection(updatesState.installed)
            }
        }
    }
}

/** A newer version found now or by the daily background check. */
private fun newerVersion(state: UpdatesUiState): Version? {
    state.available?.let { return it.version }
    val installed = state.installed ?: return null
    val notified = Version.parse(state.settings?.notifiedVersion) ?: return null
    return notified.takeIf { it > installed }
}
