package io.github.kimlca.assistanttobring.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.kimlca.assistanttobring.health.Service

/** One connection at a time: Keep, Alexa or Bring!, chosen at the top. */
@Composable
fun ConnectionsScreen(
    selected: Service,
    names: Map<Service, String>,
    onSelect: (Service) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Service) -> Unit,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            Service.entries.forEachIndexed { index, service ->
                SegmentedButton(
                    selected = service == selected,
                    onClick = { onSelect(service) },
                    shape = SegmentedButtonDefaults.itemShape(index, Service.entries.size),
                ) {
                    Text(names.getValue(service), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        content(selected)
    }
}
