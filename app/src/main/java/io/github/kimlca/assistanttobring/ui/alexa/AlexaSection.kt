package io.github.kimlca.assistanttobring.ui.alexa

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.alexa.AlexaInbox
import io.github.kimlca.assistanttobring.alexa.AlexaNodes
import io.github.kimlca.assistanttobring.alexa.auth.AlexaAccountStore
import io.github.kimlca.assistanttobring.ui.common.ChoiceRow
import io.github.kimlca.assistanttobring.ui.setup.formatTime

/** Amazon login and the Alexa inbox list, for the home screen. */
@Composable
fun AlexaSection(state: AlexaUiState, viewModel: AlexaViewModel, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        AccountCard(state, viewModel)
        val overview = state.overview
        if (state.account is AlexaAccountStore.State.Ready && overview?.fetchedAt != null) {
            InboxCard(overview, state.busy, viewModel::selectList)
        }
    }
}

@Composable
private fun AccountCard(state: AlexaUiState, viewModel: AlexaViewModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.alexa_title), style = MaterialTheme.typography.titleLarge)
            when (val account = state.account) {
                null -> CircularProgressIndicator()
                is AlexaAccountStore.State.Ready -> {
                    Text(stringResource(R.string.alexa_connected, account.account.amazonPage))
                    state.overview?.fetchedAt?.let { fetchedAt ->
                        Text(
                            pluralStringResource(R.plurals.keep_status, state.overview.lists.size, state.overview.lists.size, formatTime(fetchedAt)),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::refresh, enabled = !state.busy) { Text(stringResource(R.string.keep_refresh)) }
                        OutlinedButton(onClick = viewModel::signOut, enabled = !state.busy) { Text(stringResource(R.string.keep_sign_out)) }
                    }
                }
                AlexaAccountStore.State.NeedsLogin, AlexaAccountStore.State.NotSetUp -> {
                    if (account == AlexaAccountStore.State.NeedsLogin) {
                        Text(stringResource(R.string.alexa_needs_login), color = MaterialTheme.colorScheme.error)
                    }
                    Text(stringResource(R.string.alexa_sign_in_intro), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = viewModel::openLogin, enabled = !state.busy) { Text(stringResource(R.string.alexa_sign_in)) }
                }
            }
            when {
                state.busy -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.alexa_working))
                }
                state.error != null -> Text(
                    stringResource(state.error.res, *state.error.args.toTypedArray()),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun InboxCard(overview: AlexaInbox.Overview, busy: Boolean, onSelect: (String?) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val selected = overview.selected
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.alexa_inbox_title), style = MaterialTheme.typography.titleLarge)
            if (overview.selectedMissing) {
                Text(stringResource(R.string.inbox_missing), color = MaterialTheme.colorScheme.error)
            }
            if (selected == null || choosing) {
                Text(stringResource(R.string.alexa_inbox_choose), style = MaterialTheme.typography.bodyMedium)
                overview.lists.forEach { list ->
                    val details = buildList {
                        add(pluralStringResource(R.plurals.inbox_open_count, list.openCount, list.openCount))
                        if (list.preview.isNotEmpty()) add(list.preview.joinToString(", "))
                    }.joinToString(" · ")
                    ChoiceRow(listName(list), details, list.id == selected?.id, enabled = !busy) {
                        onSelect(list.id)
                        choosing = false
                    }
                }
                if (choosing) TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.login_cancel)) }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(listName(selected), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { choosing = true }, enabled = !busy) { Text(stringResource(R.string.inbox_change)) }
                }
                Text(
                    pluralStringResource(R.plurals.inbox_would_transfer, overview.open.size, overview.open.size),
                    style = MaterialTheme.typography.bodyMedium,
                )
                overview.open.forEach { item ->
                    Text("• " + stringResource(R.string.quoted_item, item.text) + (item.details?.let { "  ($it)" } ?: ""), style = MaterialTheme.typography.bodyLarge)
                }
                if (selected.incomplete) {
                    Text(stringResource(R.string.alexa_incomplete), color = MaterialTheme.colorScheme.error)
                }
                if (overview.completedCount > 0) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        pluralStringResource(R.plurals.alexa_completed, overview.completedCount, overview.completedCount),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    stringResource(R.string.alexa_read_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun listName(list: AlexaInbox.ListSummary): String = list.name.ifEmpty {
    when {
        AlexaNodes.isShopping(list.type) -> stringResource(R.string.alexa_shopping_list)
        list.type == AlexaNodes.TO_DO -> stringResource(R.string.alexa_todo_list)
        // An unknown built-in type: show it as alexa-remote does (`listName || listType`).
        else -> list.type?.trim()?.ifEmpty { null } ?: stringResource(R.string.inbox_untitled)
    }
}
