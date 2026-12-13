package io.github.kimlca.assistanttobring.ui.home

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.alexa.auth.AlexaAccountStore
import io.github.kimlca.assistanttobring.bring.auth.BringAccountStore
import io.github.kimlca.assistanttobring.health.Service
import io.github.kimlca.assistanttobring.keep.auth.KeepAccountStore
import io.github.kimlca.assistanttobring.ui.alexa.AlexaUiState
import io.github.kimlca.assistanttobring.ui.bring.BringUiState
import io.github.kimlca.assistanttobring.ui.common.failureText
import io.github.kimlca.assistanttobring.ui.common.listName
import io.github.kimlca.assistanttobring.ui.common.serviceName
import io.github.kimlca.assistanttobring.ui.health.ConnectionsUiState
import io.github.kimlca.assistanttobring.ui.setup.KeepSetupUiState
import io.github.kimlca.assistanttobring.ui.sync.TransferSection
import io.github.kimlca.assistanttobring.ui.sync.TransferUiState

/** How a connection is doing, in one line, for the overview. */
data class ServiceStatus(val service: Service, val name: String, val kind: Kind, val text: String) {
    enum class Kind { OK, ACTION, ERROR, OFF }
}

/** Start page: the transfer, anything that needs attention, and one line per connection. */
@Composable
fun OverviewScreen(
    transfer: TransferUiState,
    targetList: String?,
    onTransfer: () -> Unit,
    statuses: List<ServiceStatus>,
    onOpenService: (Service) -> Unit,
    notificationsOff: Boolean,
    backgroundRestricted: Boolean,
    updateVersion: String?,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (updateVersion != null) {
            Notice(
                icon = R.drawable.ic_update,
                text = stringResource(R.string.overview_update, updateVersion),
                action = stringResource(R.string.overview_update_action),
                onAction = onOpenSettings,
                error = false,
            )
        }
        if (notificationsOff) {
            Notice(
                icon = R.drawable.ic_status_error,
                text = stringResource(R.string.overview_notifications_off),
                action = stringResource(R.string.overview_open_settings),
                onAction = onOpenSettings,
                error = true,
            )
        }
        if (backgroundRestricted) {
            Notice(
                icon = R.drawable.ic_status_error,
                text = stringResource(R.string.overview_background_restricted),
                action = stringResource(R.string.overview_open_settings),
                onAction = onOpenSettings,
                error = true,
            )
        }
        TransferSection(transfer, targetList, onTransfer)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                Text(
                    stringResource(R.string.overview_connections),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                statuses.forEachIndexed { index, status ->
                    if (index > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    StatusRow(status) { onOpenService(status.service) }
                }
            }
        }
    }
}

@Composable
private fun StatusRow(status: ServiceStatus, onClick: () -> Unit) {
    val (icon, tint) = when (status.kind) {
        ServiceStatus.Kind.OK -> R.drawable.ic_status_ok to OK_GREEN
        ServiceStatus.Kind.ACTION -> R.drawable.ic_status_error to MaterialTheme.colorScheme.tertiary
        ServiceStatus.Kind.ERROR -> R.drawable.ic_status_error to MaterialTheme.colorScheme.error
        ServiceStatus.Kind.OFF -> R.drawable.ic_status_off to MaterialTheme.colorScheme.outline
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
            Text(status.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                status.text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (status.kind == ServiceStatus.Kind.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun Notice(@DrawableRes icon: Int, text: String, action: String, onAction: () -> Unit, error: Boolean) {
    val colors = if (error) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    } else {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    }
    Card(modifier = Modifier.fillMaxWidth(), colors = colors) {
        Row(modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

/** A green that reads on light and dark surfaces. */
private val OK_GREEN = Color(0xFF2E7D32)

/** One status line per connection, from what the cards and the last check know. */
fun serviceStatuses(
    res: Resources,
    keep: KeepSetupUiState,
    alexa: AlexaUiState,
    bring: BringUiState,
    connections: ConnectionsUiState,
): List<ServiceStatus> {
    val alerts = connections.alerts?.alerts.orEmpty()

    fun status(service: Service, signedIn: Boolean?, needsLogin: Boolean, listName: String?, listMissing: Boolean, ready: () -> String): ServiceStatus {
        val name = serviceName(res, service)
        val alert = alerts[service]
        return when {
            signedIn == null -> ServiceStatus(service, name, ServiceStatus.Kind.OFF, res.getString(R.string.status_loading))
            needsLogin -> ServiceStatus(service, name, ServiceStatus.Kind.ERROR, res.getString(R.string.status_sign_in_again))
            !signedIn -> ServiceStatus(service, name, ServiceStatus.Kind.OFF, res.getString(R.string.status_not_set_up))
            alert != null -> ServiceStatus(service, name, ServiceStatus.Kind.ERROR, failureText(res, alert.failure))
            listMissing -> ServiceStatus(service, name, ServiceStatus.Kind.ACTION, res.getString(R.string.status_list_missing))
            listName == null -> ServiceStatus(service, name, ServiceStatus.Kind.ACTION, res.getString(R.string.status_choose_list))
            else -> ServiceStatus(service, name, ServiceStatus.Kind.OK, ready())
        }
    }

    val keepOverview = keep.overview
    val alexaOverview = alexa.overview
    val bringOverview = bring.overview
    return listOf(
        status(
            Service.KEEP,
            signedIn = keep.account?.let { it is KeepAccountStore.State.Ready },
            needsLogin = keep.account is KeepAccountStore.State.NeedsLogin,
            listName = keepOverview?.selected?.let { listName(res, it) },
            listMissing = keepOverview?.selectedMissing == true,
        ) { res.getQuantityString(R.plurals.status_source, keepOverview!!.open.size, listName(res, keepOverview.selected!!), keepOverview.open.size) },
        status(
            Service.ALEXA,
            signedIn = alexa.account?.let { it is AlexaAccountStore.State.Ready },
            needsLogin = alexa.account is AlexaAccountStore.State.NeedsLogin,
            listName = alexaOverview?.selected?.let { listName(res, it) },
            listMissing = alexaOverview?.selectedMissing == true,
        ) { res.getQuantityString(R.plurals.status_source, alexaOverview!!.open.size, listName(res, alexaOverview.selected!!), alexaOverview.open.size) },
        status(
            Service.BRING,
            signedIn = bring.account?.let { it is BringAccountStore.State.Ready },
            needsLogin = bring.account is BringAccountStore.State.NeedsLogin,
            listName = bringOverview?.selected?.let { listName(res, it) },
            listMissing = bringOverview?.selectedMissing == true,
        ) { res.getString(R.string.status_target, listName(res, bringOverview!!.selected!!)) },
    )
}
