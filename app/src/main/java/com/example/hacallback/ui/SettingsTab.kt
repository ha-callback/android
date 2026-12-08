package com.example.hacallback.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.hacallback.R
import com.example.hacallback.auth.ServerAddress
import com.example.hacallback.call.CallManager

private val Orange = Color(0xFFFB8C00)

/**
 * The Settings tab, like iOS: this device, the Home Assistant connection,
 * what calls need allowed, and signing out. The bug button opens Debug.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsTab(model: AppViewModel, push: (Route) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val session by model.session.collectAsStateWithLifecycle()
    val registration by model.registration.collectAsStateWithLifecycle()
    val registering by model.registering.collectAsStateWithLifecycle()
    val name by model.deviceName.collectAsStateWithLifecycle()
    var confirmingSignOut by remember { mutableStateOf(false) }
    var showsInCallLog by remember { mutableStateOf(CallManager.settings.showsCallsInCallLog) }
    var savesAudio by remember { mutableStateOf(CallManager.settings.savesCallAudio) }
    val records by CallManager.history.records.collectAsStateWithLifecycle()
    val savedAudioBytes = remember(records) { CallManager.history.totalAudioBytes }
    val baseUrl = session?.baseUrl.orEmpty()
    val insecure = ServerAddress.isInsecure(baseUrl)

    // Re-check permissions whenever we come back from Android's settings.
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }

    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                actions = {
                    IconButton(onClick = { push(Route.Debug) }) {
                        Icon(painterResource(R.drawable.mdi_bug), contentDescription = "Debug")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Section(
                "This device",
                footer = if (CallManager.callLogSupported) {
                    "Use the entity ID to call this phone from automations. With \"Show calls in call log\" on, " +
                        "calls with Home Assistant appear in the Phone app."
                } else {
                    "Use the entity ID to call this phone from automations. This phone's Phone app doesn't " +
                        "list calls from other apps."
                },
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = model::setDeviceName,
                    label = { Text("Name in Home Assistant") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus(); model.register() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row("Entity ID") {
                    SelectionContainer { Text(registration.entityId ?: "Not added yet") }
                }
                if (CallManager.callLogSupported) {
                    SwitchRow("Show calls in call log", showsInCallLog) {
                        showsInCallLog = it
                        CallManager.setShowsCallsInCallLog(it)
                    }
                } else {
                    SwitchRow("Show calls in call log", checked = false, enabled = false, note = "Unsupported") {}
                }
            }

            Section(
                "Calls",
                footer = "Keeps a recording of what's said on each call, encrypted and on this phone only, so you " +
                    "can tap a line in Calls to hear it again. Recordings are deleted with their call.",
            ) {
                SwitchRow("Save call audio", savesAudio) {
                    savesAudio = it
                    CallManager.settings.savesCallAudio = it
                }
                if (savedAudioBytes > 0) {
                    Row("Saved audio") { Text(CallFormat.size(savedAudioBytes)) }
                }
            }

            Section(
                "Home Assistant",
                footer = if (insecure) {
                    "This server uses http, which isn't encrypted. People on the same network could see what's " +
                        "said on calls. Use https if you can, for example Home Assistant Cloud or a reverse " +
                        "proxy, then sign out and log in with the https address."
                } else {
                    null
                },
            ) {
                Row("Server") { Text(ServerAddress.host(baseUrl)) }
                Row("Connection") {
                    val colour = if (insecure) Orange else MaterialTheme.colorScheme.onSurfaceVariant
                    Icon(
                        painterResource(if (insecure) R.drawable.mdi_alert else R.drawable.mdi_lock),
                        contentDescription = null,
                        tint = colour,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(if (insecure) "Not encrypted" else "Encrypted", color = colour)
                }
                Row("Status") {
                    Text(
                        registration.text,
                        color = if (registration.failed) MaterialTheme.colorScheme.error else Color.Unspecified,
                    )
                }
                if (registration.failed) {
                    OutlinedButton(onClick = model::register, enabled = !registering) {
                        Text("Retry")
                        if (registering) {
                            Spacer(Modifier.size(8.dp))
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }

            androidx.compose.runtime.key(refresh) { Permissions(context) }

            Section(
                null,
                footer = "Use the \"Test call\" button on this phone's device page in Home Assistant to try it.",
            ) {
                TextButton(onClick = { confirmingSignOut = true }) {
                    Text("Sign out", color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.size(16.dp))
        }
    }

    if (confirmingSignOut) {
        AlertDialog(
            onDismissRequest = { confirmingSignOut = false },
            title = { Text("Sign out of Home Assistant?") },
            text = {
                Text("This phone is removed from Home Assistant, so it can't be called, and its call history is deleted.")
            },
            confirmButton = {
                TextButton(onClick = { confirmingSignOut = false; model.signOut() }) {
                    Text("Sign out", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmingSignOut = false }) { Text("Cancel") } },
        )
    }
}

/** A grouped section: an optional header, a card, and an optional footer. */
@Composable
fun Section(header: String?, footer: String? = null, content: @Composable () -> Unit) {
    Column {
        header?.let { SectionHeader(it) }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        }
        footer?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
    }
}

/** A label on the left, a switch on the right. */
@Composable
internal fun SwitchRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    note: String? = null,
    onChange: (Boolean) -> Unit,
) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(
                label,
                color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            note?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** A label on the left, its value on the right. */
@Composable
private fun Row(label: String, value: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.padding(end = 16.dp))
        androidx.compose.foundation.layout.Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
            modifier = Modifier.weight(1f, fill = false),
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant,
            ) { value() }
        }
    }
}
