package io.github.kimlca.assistanttobring.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.health.BackgroundHealth

/** Battery optimisation and "pause if unused", with links to Android's settings. */
@Composable
fun BackgroundSection(status: BackgroundHealth.Status, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.background_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.background_intro), style = MaterialTheme.typography.bodyMedium)
            SettingRow(
                title = R.string.background_battery,
                ok = status.batteryUnrestricted,
                text = if (status.batteryUnrestricted) R.string.background_battery_ok else R.string.background_battery_restricted,
                action = R.string.background_battery_allow.takeUnless { status.batteryUnrestricted },
                onAction = { BackgroundHealth.requestBatteryUnrestricted(context) },
            )
            Text(
                stringResource(R.string.background_samsung),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { BackgroundHealth.openAppDetails(context) }) {
                Text(stringResource(R.string.background_app_info))
            }
            val pause = status.pauseExempt
            if (pause != null) {
                HorizontalDivider()
                SettingRow(
                    title = R.string.background_pause,
                    ok = pause,
                    text = if (pause) R.string.background_pause_ok else R.string.background_pause_on,
                    action = R.string.background_pause_open.takeUnless { pause },
                    onAction = { BackgroundHealth.openPauseSettings(context) },
                )
            }
        }
    }
}

@Composable
private fun SettingRow(@StringRes title: Int, ok: Boolean, @StringRes text: Int, @StringRes action: Int?, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            painterResource(if (ok) R.drawable.ic_status_ok else R.drawable.ic_status_error),
            contentDescription = null,
            tint = if (ok) OK_GREEN else MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 2.dp).size(20.dp),
        )
        Column(modifier = Modifier.padding(start = 12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(text),
                style = MaterialTheme.typography.bodyMedium,
                color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
            if (action != null) OutlinedButton(onClick = onAction) { Text(stringResource(action)) }
        }
    }
}

private val OK_GREEN = Color(0xFF2E7D32)
