package io.github.kimlca.keeptobring.ui.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kimlca.keeptobring.R
import io.github.kimlca.keeptobring.keep.auth.KeepAccountStore

@Composable
fun KeepSetupCard(
    modifier: Modifier = Modifier,
    viewModel: KeepSetupViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.keep_title), style = MaterialTheme.typography.titleLarge)
            when (val account = state.account) {
                null -> CircularProgressIndicator()
                is KeepAccountStore.State.Ready -> ConnectedAccount(
                    email = account.account.email,
                    busy = state.busy,
                    onTest = viewModel::testStored,
                    onSignOut = viewModel::signOut,
                )
                is KeepAccountStore.State.NeedsLogin -> {
                    Text(stringResource(R.string.keep_needs_login), color = MaterialTheme.colorScheme.error)
                    SignIn(state, account.email.orEmpty(), viewModel)
                }
                KeepAccountStore.State.NotSetUp -> SignIn(state, "", viewModel)
            }
            Status(state)
        }
    }
}

@Composable
private fun ConnectedAccount(email: String, busy: Boolean, onTest: () -> Unit, onSignOut: () -> Unit) {
    Text(stringResource(R.string.keep_connected_as, email))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onTest, enabled = !busy) { Text(stringResource(R.string.keep_test)) }
        OutlinedButton(onClick = onSignOut, enabled = !busy) { Text(stringResource(R.string.keep_sign_out)) }
    }
}

@Composable
private fun SignIn(state: KeepSetupUiState, knownEmail: String, viewModel: KeepSetupViewModel) {
    if (state.askEmail) {
        AskEmail(knownEmail, state.busy, viewModel::submitEmail)
        return
    }
    var manual by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(R.string.keep_sign_in_intro), style = MaterialTheme.typography.bodyMedium)
    Button(onClick = viewModel::openLogin, enabled = !state.busy) {
        Text(stringResource(R.string.keep_sign_in_google))
    }
    TextButton(onClick = { manual = !manual }) {
        Text(stringResource(if (manual) R.string.keep_manual_hide else R.string.keep_manual_show))
    }
    if (manual) ManualTokenForm(knownEmail, state.busy, viewModel::connect)
}

@Composable
private fun AskEmail(initialEmail: String, busy: Boolean, onSubmit: (String) -> Unit) {
    var email by rememberSaveable(initialEmail) { mutableStateOf(initialEmail) }
    Text(stringResource(R.string.keep_ask_email), style = MaterialTheme.typography.bodyMedium)
    EmailField(email) { email = it }
    Button(onClick = { onSubmit(email.trim()) }, enabled = !busy && email.contains('@')) {
        Text(stringResource(R.string.keep_continue))
    }
}

@Composable
private fun EmailField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.keep_email)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ManualTokenForm(initialEmail: String, busy: Boolean, onConnect: (String, String) -> Unit) {
    var email by rememberSaveable(initialEmail) { mutableStateOf(initialEmail) }
    // Deliberately not rememberSaveable: the token must not go into saved instance state.
    var token by remember { mutableStateOf("") }

    // Drop the token from memory once the attempt is over, whatever the outcome.
    LaunchedEffect(busy) { if (!busy) token = "" }

    Text(stringResource(R.string.keep_token_help), style = MaterialTheme.typography.bodySmall)
    EmailField(email) { email = it }
    OutlinedTextField(
        value = token,
        onValueChange = { token = it },
        label = { Text(stringResource(R.string.keep_token)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { onConnect(email, token) },
        enabled = !busy && email.isNotBlank() && token.isNotBlank(),
    ) { Text(stringResource(R.string.keep_connect)) }
}

@Composable
private fun Status(state: KeepSetupUiState) {
    when {
        state.busy -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.keep_working))
        }
        state.error != null -> Text(
            stringResource(state.error.res, *state.error.args.toTypedArray()),
            color = MaterialTheme.colorScheme.error,
        )
        state.connected != null -> {
            val titles = state.connected.listTitles
            Text(pluralStringResource(R.plurals.keep_lists_found, titles.size, titles.size))
            if (titles.isNotEmpty()) {
                Text(titles.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
