package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.handler.AddressChange
import com.v2ray.ang.ui.mobile.compose.pixelDialogBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Two steps in one window: which servers, then the address they all get. */
@Composable
fun ChangeAddressDialog(onConfirm: (guids: List<String>, address: String) -> Unit, onDismiss: () -> Unit) {
    val servers by produceState<List<AddressChange.Candidate>?>(null) {
        value = withContext(Dispatchers.IO) { AddressChange.candidates() }
    }
    var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var typing by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    var refused by rememberSaveable { mutableStateOf(false) }

    fun confirm() {
        val address = AddressChange.parse(input)
        if (address == null) refused = true else onConfirm(picked, address)
    }

    AlertDialog(
        modifier = Modifier.pixelDialogBorder(),
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.change_address_title)) },
        text = {
            val shown = servers
            when {
                typing -> AddressField(picked.size, input, refused, { input = it; refused = false }, ::confirm)
                shown == null -> Unit
                shown.isEmpty() -> Text(stringResource(R.string.change_address_none))
                else -> ServerPicker(shown, picked.toSet()) { picked = it.toList() }
            }
        },
        confirmButton = {
            if (typing) {
                TextButton(onClick = ::confirm) { Text(stringResource(R.string.change_address_confirm)) }
            } else {
                TextButton(onClick = { typing = true }, enabled = picked.isNotEmpty()) {
                    Text(stringResource(R.string.change_address_next, picked.size))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (typing) typing = false else onDismiss() }) {
                Text(stringResource(if (typing) R.string.acc_back else R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun ServerPicker(servers: List<AddressChange.Candidate>, picked: Set<String>, onPicked: (Set<String>) -> Unit) {
    val (main, others) = remember(servers) { servers.partition { it.isMain } }
    val mainTitle = stringResource(R.string.change_address_main)
    val othersTitle = stringResource(R.string.change_address_others)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.change_address_pick), style = MaterialTheme.typography.bodyMedium)
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            section(mainTitle, main, picked, onPicked)
            section(othersTitle, others, picked, onPicked)
        }
    }
}

/** A heading that ticks everything below it, then the servers. */
private fun LazyListScope.section(
    title: String,
    servers: List<AddressChange.Candidate>,
    picked: Set<String>,
    onPicked: (Set<String>) -> Unit
) {
    if (servers.isEmpty()) return
    item(key = title) {
        val all = servers.map { it.guid }
        val state = when (all.count { it in picked }) {
            0 -> ToggleableState.Off
            all.size -> ToggleableState.On
            else -> ToggleableState.Indeterminate
        }
        PickRow(
            Modifier.triStateToggleable(state, role = Role.Checkbox) {
                onPicked(if (state == ToggleableState.On) picked - all.toSet() else picked + all)
            }
        ) {
            TriStateCheckbox(state, onClick = null)
            Text("$title (${servers.size})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
    items(servers, key = { it.guid }) { server ->
        val on = server.guid in picked
        PickRow(
            Modifier.toggleable(on, role = Role.Checkbox) {
                onPicked(if (it) picked + server.guid else picked - server.guid)
            }
        ) {
            Checkbox(on, onCheckedChange = null)
            Column(Modifier.weight(1f)) {
                Text(server.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(server.address, server.group).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!server.isMain) {
                    Text(server.type, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun PickRow(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) = Row(
    modifier = modifier
        .fillMaxWidth()
        .padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    content = content
)

@Composable
private fun AddressField(count: Int, input: String, refused: Boolean, onInput: (String) -> Unit, onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.change_address_enter, count), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = input,
            onValueChange = onInput,
            placeholder = { Text("www.speedtest.net") },
            leadingIcon = { Icon(painterResource(R.drawable.ic_link_24dp), contentDescription = null, modifier = Modifier.size(24.dp)) },
            isError = refused,
            supportingText = if (refused) ({ Text(stringResource(R.string.change_address_invalid)) }) else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
        )
    }
}
