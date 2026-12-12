package io.github.kimlca.keeptobring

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kimlca.keeptobring.ui.setup.GoogleLoginScreen
import io.github.kimlca.keeptobring.ui.setup.KeepSection
import io.github.kimlca.keeptobring.ui.setup.KeepSetupUiState
import io.github.kimlca.keeptobring.ui.setup.KeepSetupViewModel
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kimlca.keeptobring.ui.theme.KeepToBringTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KeepToBringTheme {
                val keepSetup: KeepSetupViewModel = viewModel()
                val state by keepSetup.state.collectAsStateWithLifecycle()
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    val content = Modifier
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .imePadding()
                    if (state.loginOpen) {
                        GoogleLoginScreen(
                            onToken = keepSetup::onLoginToken,
                            onCancel = keepSetup::closeLogin,
                            modifier = content,
                        )
                    } else {
                        HomeScreen(state, keepSetup, modifier = content)
                    }
                }
            }
        }
    }
}

@Composable
fun HomeScreen(state: KeepSetupUiState, keepSetup: KeepSetupViewModel, modifier: Modifier = Modifier) {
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
        KeepSection(state, keepSetup)
    }
}

