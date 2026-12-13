package io.github.kimlca.assistanttobring

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kimlca.assistanttobring.ui.alexa.AlexaSection
import io.github.kimlca.assistanttobring.ui.alexa.AlexaUiState
import io.github.kimlca.assistanttobring.ui.alexa.AlexaViewModel
import io.github.kimlca.assistanttobring.ui.alexa.AmazonLoginScreen
import io.github.kimlca.assistanttobring.ui.bring.BringSection
import io.github.kimlca.assistanttobring.ui.bring.BringUiState
import io.github.kimlca.assistanttobring.ui.bring.BringViewModel
import io.github.kimlca.assistanttobring.ui.health.ConnectionsSection
import io.github.kimlca.assistanttobring.ui.health.ConnectionsUiState
import io.github.kimlca.assistanttobring.ui.health.ConnectionsViewModel
import io.github.kimlca.assistanttobring.ui.sync.TransferSection
import io.github.kimlca.assistanttobring.ui.sync.TransferUiState
import io.github.kimlca.assistanttobring.ui.sync.TransferViewModel
import io.github.kimlca.assistanttobring.ui.setup.GoogleLoginScreen
import io.github.kimlca.assistanttobring.ui.setup.KeepSection
import io.github.kimlca.assistanttobring.ui.setup.KeepSetupUiState
import io.github.kimlca.assistanttobring.ui.setup.KeepSetupViewModel
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kimlca.assistanttobring.ui.theme.AssistantToBringTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AssistantToBringTheme {
                val keepSetup: KeepSetupViewModel = viewModel()
                val state by keepSetup.state.collectAsStateWithLifecycle()
                val alexa: AlexaViewModel = viewModel()
                val alexaState by alexa.state.collectAsStateWithLifecycle()
                val bring: BringViewModel = viewModel()
                val bringState by bring.state.collectAsStateWithLifecycle()
                val transfer: TransferViewModel = viewModel()
                val transferState by transfer.state.collectAsStateWithLifecycle()
                val connections: ConnectionsViewModel = viewModel()
                val connectionsState by connections.state.collectAsStateWithLifecycle()
                // Back from the permission dialog, the Android settings or a notification,
                // or after background runs: show what changed meanwhile.
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    connections.reload()
                    transfer.reload()
                    keepSetup.reload()
                    alexa.reload()
                    bring.reload()
                }
                // Another list chosen or a card refreshed (or signed in): counts and alerts may have changed.
                LaunchedEffect(state.overview, alexaState.overview, bringState.overview) {
                    transfer.reload()
                    connections.reload()
                }
                val onTransfer = {
                    transfer.transferNow {
                        keepSetup.reload()
                        alexa.reload()
                        bring.reload()
                        connections.reload()
                    }
                }
                val onCheckNow = {
                    connections.checkNow {
                        keepSetup.reload()
                        alexa.reload()
                        bring.reload()
                        transfer.reload()
                    }
                }
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    val content = Modifier
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .imePadding()
                    val amazonLogin = alexaState.login
                    if (amazonLogin != null) {
                        AmazonLoginScreen(
                            url = amazonLogin.request.url,
                            device = amazonLogin.device,
                            onCode = alexa::onCode,
                            onCancel = alexa::closeLogin,
                            modifier = content,
                        )
                    } else if (state.loginOpen) {
                        GoogleLoginScreen(
                            onToken = keepSetup::onLoginToken,
                            onCancel = keepSetup::closeLogin,
                            modifier = content,
                        )
                    } else {
                        HomeScreen(
                            state, keepSetup, alexaState, alexa, bringState, bring, transferState, transfer, onTransfer,
                            connectionsState, connections, onCheckNow, modifier = content,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HomeScreen(
    state: KeepSetupUiState,
    keepSetup: KeepSetupViewModel,
    alexaState: AlexaUiState,
    alexa: AlexaViewModel,
    bringState: BringUiState,
    bring: BringViewModel,
    transferState: TransferUiState,
    transfer: TransferViewModel,
    onTransfer: () -> Unit,
    connectionsState: ConnectionsUiState,
    connections: ConnectionsViewModel,
    onCheckNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            text = stringResource(R.string.home_tagline),
            style = MaterialTheme.typography.bodyLarge,
        )
        TransferSection(transferState, onTransfer, transfer::setClearMode, transfer::setAutomatic)
        ConnectionsSection(connectionsState, onCheckNow, connections::sendTest, connections::reload)
        KeepSection(state, keepSetup)
        AlexaSection(alexaState, alexa)
        BringSection(bringState, bring)
    }
}

