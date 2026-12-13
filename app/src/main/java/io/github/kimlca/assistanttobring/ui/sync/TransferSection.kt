package io.github.kimlca.assistanttobring.ui.sync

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
import io.github.kimlca.assistanttobring.sync.Failure
import io.github.kimlca.assistanttobring.sync.TransferJournal
import io.github.kimlca.assistanttobring.ui.setup.formatTime

/** "Transfer now", what is waiting, and the last runs. */
@Composable
fun TransferSection(state: TransferUiState, onTransfer: () -> Unit, modifier: Modifier = Modifier) {
    var history by rememberSaveable { mutableStateOf(false) }
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.transfer_title), style = MaterialTheme.typography.titleLarge)
            val status = state.status
            if (status != null && status.waiting.isNotEmpty()) {
                status.waiting.forEach { (source, count) ->
                    Text(
                        stringResource(R.string.transfer_waiting_line, sourceName(source), pluralStringResource(R.plurals.transfer_waiting, count, count)),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            } else if (status != null) {
                Text(stringResource(R.string.transfer_no_source), style = MaterialTheme.typography.bodyMedium)
            }
            Button(onClick = onTransfer, enabled = !state.busy) { Text(stringResource(R.string.transfer_now)) }
            if (state.busy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.transfer_working))
                }
            }
            state.crash?.let { Text(failureText(it), color = MaterialTheme.colorScheme.error) }
            Text(
                stringResource(R.string.transfer_no_delete),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val runs = status?.runs.orEmpty()
            runs.firstOrNull()?.let { last ->
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(stringResource(R.string.transfer_last_run, formatTime(last.at)), style = MaterialTheme.typography.titleSmall)
                RunDetails(last)
            }
            if (runs.size > 1) {
                TextButton(onClick = { history = !history }) {
                    Text(stringResource(if (history) R.string.transfer_history_hide else R.string.transfer_history_show))
                }
                if (history) {
                    runs.drop(1).forEach { run ->
                        Text(formatTime(run.at), style = MaterialTheme.typography.labelLarge)
                        RunDetails(run)
                    }
                }
            }
        }
    }
}

@Composable
private fun RunDetails(run: TransferJournal.Run) {
    run.bringFailure?.let {
        Text(stringResource(R.string.transfer_bring_failed, failureText(it)), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
    run.sources.forEach { result ->
        val name = sourceName(result.source)
        val (text, error) = when {
            result.failure != null -> stringResource(R.string.transfer_source_failed, name, failureText(result.failure)) to true
            result.skipped -> stringResource(R.string.transfer_source_skipped, name) to false
            else -> {
                val parts = buildList {
                    if (result.sent > 0) add(pluralStringResource(R.plurals.transfer_sent, result.sent, result.sent))
                    if (result.alreadyOnList > 0) add(pluralStringResource(R.plurals.transfer_already_on_list, result.alreadyOnList, result.alreadyOnList))
                    if (result.unconfirmed > 0) add(pluralStringResource(R.plurals.transfer_unconfirmed, result.unconfirmed, result.unconfirmed))
                    if (isEmpty()) add(stringResource(R.string.transfer_nothing_new))
                }
                "$name: " + parts.joinToString(", ") to (result.unconfirmed > 0)
            }
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun sourceName(source: String) = when (source) {
    "keep" -> stringResource(R.string.keep_title)
    "alexa" -> stringResource(R.string.alexa_title)
    else -> source
}

@Composable
private fun failureText(f: Failure): String = when (f.kind) {
    Failure.Kind.NETWORK -> stringResource(R.string.failure_network)
    Failure.Kind.SIGN_IN -> stringResource(R.string.failure_sign_in)
    Failure.Kind.RATE_LIMITED -> stringResource(R.string.failure_rate_limited)
    Failure.Kind.HTTP -> stringResource(R.string.failure_http, f.detail.orEmpty())
    Failure.Kind.CHANGED -> stringResource(R.string.failure_changed, f.detail.orEmpty())
    Failure.Kind.NOT_READY -> stringResource(R.string.failure_not_ready)
    Failure.Kind.INTERNAL -> stringResource(R.string.error_internal, f.detail.orEmpty())
}
