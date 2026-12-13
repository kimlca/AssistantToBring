package io.github.kimlca.assistanttobring.ui.health

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.health.Health
import io.github.kimlca.assistanttobring.health.Service
import io.github.kimlca.assistanttobring.ui.common.failureText
import io.github.kimlca.assistanttobring.ui.common.serviceName
import io.github.kimlca.assistanttobring.ui.setup.formatTime

/** Notification permission, what the last background check found, "Check now" and a test notification. */
@Composable
fun ConnectionsSection(
    state: ConnectionsUiState,
    onCheckNow: () -> Unit,
    onTest: () -> Unit,
    onPermissionChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val res = LocalResources.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        asked = true
        onPermissionChanged()
    }
    val openSettings = {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.connections_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.connections_intro), style = MaterialTheme.typography.bodyMedium)
            if (!state.notificationsEnabled) {
                Text(stringResource(R.string.connections_notifications_off), color = MaterialTheme.colorScheme.error)
                val canAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !asked &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                if (canAsk) {
                    Button(onClick = { request.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                        Text(stringResource(R.string.connections_allow))
                    }
                } else {
                    Button(onClick = openSettings) { Text(stringResource(R.string.connections_settings)) }
                }
            }
            val alerts = state.alerts
            val lastCheck = alerts?.lastCheck
            Text(
                if (lastCheck == null) stringResource(R.string.connections_no_check) else stringResource(R.string.connections_last_check, formatTime(lastCheck)),
                style = MaterialTheme.typography.titleSmall,
            )
            if (alerts != null && lastCheck != null) {
                Service.entries.forEach { service ->
                    val name = serviceName(res, service)
                    val health = alerts.lastResults[service] ?: return@forEach
                    val since = alerts.alerts[service]?.since
                    val (text, error) = when (health) {
                        Health.Ok -> stringResource(R.string.connections_ok, name) to false
                        Health.NotSetUp -> stringResource(R.string.connections_not_set_up, name) to false
                        is Health.Broken -> (
                            if (since == null) stringResource(R.string.connections_broken, name, failureText(health.failure))
                            else stringResource(R.string.connections_broken_since, name, failureText(health.failure), formatTime(since))
                            ) to true
                    }
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onCheckNow, enabled = !state.busy) { Text(stringResource(R.string.connections_check_now)) }
                OutlinedButton(onClick = onTest, enabled = state.notificationsEnabled) { Text(stringResource(R.string.connections_test)) }
            }
            if (state.busy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.connections_checking))
                }
            }
        }
    }
}
