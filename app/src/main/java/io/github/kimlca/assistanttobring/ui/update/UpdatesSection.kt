package io.github.kimlca.assistanttobring.ui.update

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.ui.setup.formatTime
import io.github.kimlca.assistanttobring.update.UpdateClient
import io.github.kimlca.assistanttobring.update.UpdateException
import io.github.kimlca.assistanttobring.update.UpdateManager

/** Installed version, "Check for updates", and installing a newer release from GitHub. */
@Composable
fun UpdatesSection(
    state: UpdatesUiState,
    onCheck: () -> Unit,
    onInstall: () -> Unit,
    onIncludePrereleases: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val busy = state.checking || state.downloading
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.updates_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.updates_installed, state.installed?.toString() ?: "?"),
                style = MaterialTheme.typography.bodyMedium,
            )
            val available = state.available
            if (available != null) {
                Text(
                    stringResource(R.string.updates_available, available.version.toString()),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                val notes = releaseNotes(available.notes)
                if (notes.isNotEmpty()) {
                    Text(notes, style = MaterialTheme.typography.bodySmall, maxLines = 12, overflow = TextOverflow.Ellipsis)
                }
                if (state.needsPermission) {
                    Text(stringResource(R.string.updates_permission), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()),
                        )
                    }) { Text(stringResource(R.string.updates_permission_button)) }
                } else {
                    Button(onClick = onInstall, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        if (state.downloading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(stringResource(R.string.updates_downloading), modifier = Modifier.padding(start = 8.dp))
                        } else {
                            Text(stringResource(R.string.updates_install))
                        }
                    }
                    Text(
                        stringResource(R.string.updates_install_details),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (state.upToDate) {
                Text(stringResource(R.string.updates_up_to_date), style = MaterialTheme.typography.bodyMedium)
            }
            state.installResult?.let { result ->
                val (text, error) = when (result) {
                    UpdateManager.InstallResult.Installed -> stringResource(R.string.updates_installed_ok) to false
                    UpdateManager.InstallResult.Cancelled -> stringResource(R.string.updates_cancelled) to false
                    is UpdateManager.InstallResult.Failed -> stringResource(R.string.updates_install_failed, result.status) to true
                }
                Text(text, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            }
            state.error?.let { Text(updateErrorText(it), color = MaterialTheme.colorScheme.error) }
            OutlinedButton(onClick = onCheck, enabled = !busy) {
                if (state.checking) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.updates_checking), modifier = Modifier.padding(start = 8.dp))
                } else {
                    Text(stringResource(R.string.updates_check))
                }
            }
            val settings = state.settings
            Text(
                settings?.lastCheck?.let { stringResource(R.string.updates_last_check, formatTime(it)) }
                    ?: stringResource(R.string.updates_never_checked),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (settings != null) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = settings.includePrereleases,
                            enabled = !busy,
                            role = Role.Switch,
                            onValueChange = onIncludePrereleases,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.updates_prereleases), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.updates_prereleases_details),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.includePrereleases,
                        onCheckedChange = null,
                        enabled = !busy,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
            TextButton(onClick = {
                context.startActivity(Intent(Intent.ACTION_VIEW, UpdateClient.RELEASES_PAGE.toUri()))
            }) { Text(stringResource(R.string.updates_releases_page)) }
        }
    }
}

@Composable
private fun updateErrorText(e: Throwable): String = when (e) {
    is UpdateException.NotFound -> stringResource(R.string.updates_error_not_found)
    is UpdateException.Network -> stringResource(R.string.updates_error_network)
    is UpdateException.RateLimited -> stringResource(R.string.updates_error_rate_limited)
    is UpdateException.Mismatch -> stringResource(R.string.updates_error_mismatch)
    is UpdateException.Http -> stringResource(R.string.updates_error_other, "HTTP ${e.code}")
    else -> stringResource(R.string.updates_error_other, e.javaClass.simpleName)
}

/** The release notes without Markdown headings and link syntax, for a short preview. */
internal fun releaseNotes(markdown: String): String = markdown.lines()
    .map { it.trimEnd() }
    .filterNot { it.startsWith("#") }
    .map { line ->
        line.replace(Regex("\\[([^]]+)]\\([^)]+\\)"), "$1")
            .replace("**", "")
            .replace("`", "")
            .replace(Regex("^(\\s*)[-*] "), "$1• ")
    }
    .dropWhile { it.isBlank() }
    .joinToString("\n")
    .replace(Regex("\n{3,}"), "\n\n")
    .trim()
