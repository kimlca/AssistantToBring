package io.github.kimlca.assistanttobring.ui.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.health.TransferWatch
import io.github.kimlca.assistanttobring.sync.ClearMode
import io.github.kimlca.assistanttobring.sync.TransferJournal
import io.github.kimlca.assistanttobring.sync.TransferSettings
import io.github.kimlca.assistanttobring.ui.common.ChoiceRow
import io.github.kimlca.assistanttobring.ui.common.failureText
import io.github.kimlca.assistanttobring.ui.common.stuckLine
import io.github.kimlca.assistanttobring.ui.setup.formatTime
import java.time.Instant

/**
 * The main card: where items go, what is waiting, "Transfer now", whether the
 * automatic run is on, and the last runs. The options live in the settings.
 */
@Composable
fun TransferSection(
    state: TransferUiState,
    /** Name of the Bring! target list, null if none is chosen. */
    targetList: String?,
    onTransfer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var history by rememberSaveable { mutableStateOf(false) }
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.transfer_title), style = MaterialTheme.typography.titleLarge)
            if (targetList != null) {
                Text(stringResource(R.string.transfer_target, targetList), style = MaterialTheme.typography.bodyMedium)
            }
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
            Button(onClick = onTransfer, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.transfer_now))
            }
            if (state.busy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.transfer_working))
                }
            }
            state.crash?.let { Text(failureText(it), color = MaterialTheme.colorScheme.error) }
            state.settings?.let { settings ->
                val mode = when (settings.clearMode) {
                    ClearMode.CHECK -> R.string.transfer_summary_check
                    ClearMode.DELETE -> R.string.transfer_summary_delete
                    ClearMode.OFF -> R.string.transfer_summary_off
                }
                val automatic = if (settings.automatic) R.string.transfer_summary_auto_on else R.string.transfer_summary_auto_off
                Text(
                    stringResource(mode) + " · " + stringResource(automatic),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                if (settings.automatic) {
                    // Sign of life: also runs that had nothing to do.
                    val last = status?.lastAutomatic
                    Text(
                        if (last != null) stringResource(R.string.transfer_last_automatic, formatTime(last))
                        else stringResource(R.string.transfer_no_automatic_yet),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    val reference = TransferWatch.reference(settings.automaticSince, last)
                    if (TransferWatch.stalled(Instant.now(), reference)) {
                        Text(stringResource(R.string.transfer_stalled), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            val stuck = status?.stuck.orEmpty()
            if (stuck.isNotEmpty()) {
                val res = LocalResources.current
                Text(stringResource(R.string.transfer_stuck_title), color = MaterialTheme.colorScheme.error)
                stuck.forEach { (source, s) ->
                    Text(stuckLine(res, source, s), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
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

/** What happens in the sources, and the automatic run: on the settings page. */
@Composable
fun TransferOptions(
    settings: TransferSettings.Values,
    onClearMode: (ClearMode) -> Unit,
    onAutomatic: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.transfer_options_title), style = MaterialTheme.typography.titleLarge)
            TransferOptionsContent(settings, enabled = true, onClearMode, onAutomatic)
        }
    }
}

@Composable
private fun TransferOptionsContent(
    settings: TransferSettings.Values,
    enabled: Boolean,
    onClearMode: (ClearMode) -> Unit,
    onAutomatic: (Boolean) -> Unit,
) {
    Text(stringResource(R.string.transfer_clear_title), style = MaterialTheme.typography.titleSmall)
    listOf(
        Triple(ClearMode.CHECK, R.string.transfer_clear_check, R.string.transfer_clear_check_details),
        Triple(ClearMode.DELETE, R.string.transfer_clear_delete, R.string.transfer_clear_delete_details),
        Triple(ClearMode.OFF, R.string.transfer_clear_off, R.string.transfer_clear_off_details),
    ).forEach { (mode, title, details) ->
        ChoiceRow(stringResource(title), stringResource(details), settings.clearMode == mode, enabled) { onClearMode(mode) }
    }
    Text(
        stringResource(R.string.transfer_clear_rule),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = settings.automatic, role = Role.Switch, onValueChange = onAutomatic),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.transfer_automatic), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.transfer_automatic_details),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = settings.automatic, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp))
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
                    if (result.cleared > 0) {
                        val plural = if (run.clearMode == ClearMode.DELETE) R.plurals.transfer_deleted else R.plurals.transfer_checked
                        add(pluralStringResource(plural, result.cleared, result.cleared))
                    }
                    if (result.notCleared > 0) add(pluralStringResource(R.plurals.transfer_not_cleared, result.notCleared, result.notCleared))
                    if (result.keptInSource > 0) add(pluralStringResource(R.plurals.transfer_kept, result.keptInSource, result.keptInSource))
                    if (isEmpty()) add(stringResource(R.string.transfer_nothing_new))
                }
                "$name: " + parts.joinToString(", ") to (result.unconfirmed > 0)
            }
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (error) MaterialTheme.colorScheme.error else LocalContentColor.current)
        result.clearFailure?.let {
            Text(
                stringResource(R.string.transfer_clear_failed, name, failureText(it)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun sourceName(source: String) = when (source) {
    "keep" -> stringResource(R.string.keep_title)
    "alexa" -> stringResource(R.string.alexa_title)
    else -> source
}
