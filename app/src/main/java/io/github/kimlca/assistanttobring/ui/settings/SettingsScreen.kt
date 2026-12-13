package io.github.kimlca.assistanttobring.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.kimlca.assistanttobring.AssistantToBringApp
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.update.UpdateClient
import io.github.kimlca.assistanttobring.update.Version
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Version, license, links to the source code, and the diagnostic report. */
@Composable
fun AboutSection(installed: Version?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val open = { url: String -> context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.about_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.about_version, installed?.toString() ?: "?"),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(stringResource(R.string.about_text), style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.about_license),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { open(SOURCE) }) { Text(stringResource(R.string.about_source)) }
            TextButton(onClick = { open("$SOURCE/issues") }) { Text(stringResource(R.string.about_issues)) }
            TextButton(onClick = { open("$SOURCE/blob/main/THIRD_PARTY_NOTICES.md") }) {
                Text(stringResource(R.string.about_notices))
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            Text(stringResource(R.string.diagnosis_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.diagnosis_text), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = {
                scope.launch {
                    val report = withContext(Dispatchers.IO) {
                        runCatching { (context.applicationContext as AssistantToBringApp).container.diagnosticReport(context) }
                    }
                    report.onSuccess { text ->
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("AssistantToBring diagnostic report", text))
                    }
                    copied = report.isSuccess
                }
            }) { Text(stringResource(R.string.diagnosis_copy)) }
            if (copied) {
                Text(
                    stringResource(R.string.diagnosis_copied),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private const val SOURCE = "https://github.com/${UpdateClient.REPOSITORY}"
