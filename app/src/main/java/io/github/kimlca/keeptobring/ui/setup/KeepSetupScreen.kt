package io.github.kimlca.keeptobring.ui.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.kimlca.keeptobring.R
import io.github.kimlca.keeptobring.keep.KeepInbox
import io.github.kimlca.keeptobring.keep.auth.KeepAccountStore
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Login state and the inbox list, for the home screen. */
@Composable
fun KeepSection(state: KeepSetupUiState, viewModel: KeepSetupViewModel, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        AccountCard(state, viewModel)
        val overview = state.overview
        if (state.account is KeepAccountStore.State.Ready && overview != null && overview.fetchedAt != null) {
            InboxCard(overview, state.busy, viewModel::selectList)
        }
    }
}

@Composable
private fun AccountCard(state: KeepSetupUiState, viewModel: KeepSetupViewModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.keep_title), style = MaterialTheme.typography.titleLarge)
            when (val account = state.account) {
                null -> CircularProgressIndicator()
                is KeepAccountStore.State.Ready -> {
                    Text(stringResource(R.string.keep_connected_as, account.account.email))
                    state.overview?.fetchedAt?.let { fetchedAt ->
                        Text(
                            pluralStringResource(
                                R.plurals.keep_status, state.overview.lists.size,
                                state.overview.lists.size, formatTime(fetchedAt),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::refresh, enabled = !state.busy) {
                            Text(stringResource(R.string.keep_refresh))
                        }
                        OutlinedButton(onClick = viewModel::signOut, enabled = !state.busy) {
                            Text(stringResource(R.string.keep_sign_out))
                        }
                    }
                }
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
private fun InboxCard(overview: KeepInbox.Overview, busy: Boolean, onSelect: (String?) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val selected = overview.selected
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.inbox_title), style = MaterialTheme.typography.titleLarge)
            if (overview.selectedMissing) {
                Text(stringResource(R.string.inbox_missing), color = MaterialTheme.colorScheme.error)
            }
            if (selected == null || choosing) {
                Text(stringResource(R.string.inbox_choose), style = MaterialTheme.typography.bodyMedium)
                overview.lists.forEach { list ->
                    ListChoice(list, list.id == selected?.id, enabled = !busy) {
                        onSelect(list.id)
                        choosing = false
                    }
                }
                if (choosing) TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.login_cancel)) }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        listTitle(selected),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { choosing = true }, enabled = !busy) {
                        Text(stringResource(R.string.inbox_change))
                    }
                }
                InboxPreview(overview)
            }
        }
    }
}

@Composable
private fun ListChoice(list: KeepInbox.ListSummary, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(modifier = Modifier.padding(start = 12.dp)) {
            Text(listTitle(list), style = MaterialTheme.typography.bodyLarge)
            val details = buildList {
                add(pluralStringResource(R.plurals.inbox_open_count, list.openCount, list.openCount))
                if (list.archived) add(stringResource(R.string.inbox_archived))
                if (list.preview.isNotEmpty()) add(list.preview.joinToString(", "))
            }
            Text(
                details.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun InboxPreview(overview: KeepInbox.Overview) {
    Text(
        pluralStringResource(R.plurals.inbox_would_transfer, overview.open.size, overview.open.size),
        style = MaterialTheme.typography.bodyMedium,
    )
    overview.open.forEach { item ->
        // Shown exactly as stored in Keep (in quotes), to see how Gemini writes entries.
        Text(
            (if (item.indented) "    ↳ " else "• ") + "„${item.text}“",
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    if (overview.checked.isNotEmpty()) {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            pluralStringResource(R.plurals.inbox_checked, overview.checked.size, overview.checked.size),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Text(
        stringResource(R.string.inbox_read_only),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun listTitle(list: KeepInbox.ListSummary): String =
    list.title.ifEmpty { stringResource(R.string.inbox_untitled) }

private fun formatTime(instant: Instant): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(instant)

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
    }
}
