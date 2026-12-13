package io.github.kimlca.assistanttobring.ui.settings

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.update.UpdateClient
import io.github.kimlca.assistanttobring.update.Version

/** Version, license and links to the source code. */
@Composable
fun AboutSection(installed: Version?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val open = { url: String -> context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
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
            TextButton(onClick = { open("$SOURCE/blob/main/THIRD_PARTY_NOTICES.md") }) {
                Text(stringResource(R.string.about_notices))
            }
        }
    }
}

private const val SOURCE = "https://github.com/${UpdateClient.REPOSITORY}"
