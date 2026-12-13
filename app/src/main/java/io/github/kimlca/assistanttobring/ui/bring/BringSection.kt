package io.github.kimlca.assistanttobring.ui.bring

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.bring.BringItemMapper
import io.github.kimlca.assistanttobring.bring.BringSetup
import io.github.kimlca.assistanttobring.bring.auth.BringAccountStore
import io.github.kimlca.assistanttobring.ui.common.listName
import io.github.kimlca.assistanttobring.ui.common.ChoiceRow
import io.github.kimlca.assistanttobring.ui.setup.formatTime

/** Bring! sign-in, target list and test item, for the home screen. */
@Composable
fun BringSection(state: BringUiState, viewModel: BringViewModel, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        AccountCard(state, viewModel)
        val overview = state.overview
        if (state.account is BringAccountStore.State.Ready && overview?.fetchedAt != null) {
            TargetCard(overview, state.busy, viewModel::selectList)
            if (overview.selected != null) TestCard(state, overview, viewModel::addTestItem)
        }
    }
}

@Composable
private fun AccountCard(state: BringUiState, viewModel: BringViewModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.bring_title), style = MaterialTheme.typography.titleLarge)
            when (val account = state.account) {
                null -> CircularProgressIndicator()
                is BringAccountStore.State.Ready -> {
                    Text(stringResource(R.string.keep_connected_as, account.account.email))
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
                is BringAccountStore.State.NeedsLogin -> {
                    Text(stringResource(R.string.bring_needs_login), color = MaterialTheme.colorScheme.error)
                    SignInForm(account.email.orEmpty(), state.busy, viewModel::signIn)
                }
                BringAccountStore.State.NotSetUp -> SignInForm("", state.busy, viewModel::signIn)
            }
            when {
                state.busy -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.bring_working))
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
private fun SignInForm(knownEmail: String, busy: Boolean, onSignIn: (String, String) -> Unit) {
    var email by rememberSaveable(knownEmail) { mutableStateOf(knownEmail) }
    // Not rememberSaveable: the password must not end up in the saved instance state.
    var password by remember { mutableStateOf("") }
    Text(stringResource(R.string.bring_sign_in_intro), style = MaterialTheme.typography.bodyMedium)
    OutlinedTextField(
        value = email,
        onValueChange = { email = it },
        label = { Text(stringResource(R.string.bring_email)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = password,
        onValueChange = { password = it },
        label = { Text(stringResource(R.string.bring_password)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = {
            onSignIn(email, password)
            password = ""
        },
        enabled = !busy && email.isNotBlank() && password.isNotEmpty(),
    ) { Text(stringResource(R.string.bring_sign_in)) }
    Text(
        stringResource(R.string.bring_no_password_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TargetCard(overview: BringSetup.Overview, busy: Boolean, onSelect: (String) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val selected = overview.selected
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.bring_target_title), style = MaterialTheme.typography.titleLarge)
            if (overview.selectedMissing) {
                Text(stringResource(R.string.bring_target_missing), color = MaterialTheme.colorScheme.error)
            }
            if (selected == null || choosing) {
                Text(stringResource(R.string.bring_target_choose), style = MaterialTheme.typography.bodyMedium)
                overview.lists.forEach { list ->
                    val details = if (list.isDefault) stringResource(R.string.bring_target_default) else ""
                    ChoiceRow(listName(list), details, list.uuid == selected?.uuid, enabled = !busy) {
                        onSelect(list.uuid)
                        choosing = false
                    }
                }
                if (choosing) TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.login_cancel)) }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(listName(selected), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { choosing = true }, enabled = !busy) { Text(stringResource(R.string.inbox_change)) }
                }
                overview.locale?.let { locale ->
                    val words = if (overview.dictionary.size > 0) {
                        pluralStringResource(R.plurals.bring_catalog_size, overview.dictionary.size, overview.dictionary.size)
                    } else {
                        stringResource(R.string.bring_catalog_missing)
                    }
                    Text(stringResource(R.string.bring_language, locale, words), style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    pluralStringResource(R.plurals.bring_on_list, overview.purchase.size, overview.purchase.size),
                    style = MaterialTheme.typography.bodyMedium,
                )
                overview.purchase.take(MAX_SHOWN).forEach { item ->
                    Text("• " + item.name + (item.spec.takeIf { it.isNotEmpty() }?.let { "  ($it)" } ?: ""), style = MaterialTheme.typography.bodyLarge)
                }
                if (overview.purchase.size > MAX_SHOWN) {
                    val more = overview.purchase.size - MAX_SHOWN
                    Text(pluralStringResource(R.plurals.bring_more, more, more), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun TestCard(state: BringUiState, overview: BringSetup.Overview, onAdd: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.bring_test_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.bring_test_intro), style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.bring_test_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (text.isNotBlank()) {
                val mapped = BringItemMapper.map(text, null, overview.dictionary)
                Text(mappingText(mapped, overview.dictionary.display(mapped.itemId)), style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = { onAdd(text) },
                enabled = !state.busy && text.isNotBlank(),
            ) { Text(stringResource(R.string.bring_test_add, overview.selected?.let { listName(it) }.orEmpty())) }
            state.testResult?.let { result ->
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    stringResource(
                        if (result.confirmed) R.string.bring_test_confirmed else R.string.bring_test_not_found,
                        mappingText(result.mapped, result.shownAs),
                        result.listName,
                    ),
                    color = if (result.confirmed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun mappingText(mapped: BringItemMapper.Mapped, shownAs: String): String {
    val name = stringResource(R.string.quoted_item, shownAs)
    val withSpec = if (mapped.spec.isEmpty()) name else stringResource(R.string.bring_with_spec, name, mapped.spec)
    return stringResource(if (mapped.catalog) R.string.bring_mapped_catalog else R.string.bring_mapped_free, withSpec)
}

@Composable
private fun listName(list: BringSetup.ListSummary): String = listName(LocalResources.current, list)

private const val MAX_SHOWN = 15
