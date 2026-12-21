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
import androidx.compose.runtime.mutableLongStateOf
import kotlinx.coroutines.delay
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
import com.example.hacallback.status.ServiceStatus
import com.example.hacallback.auth.RegistrationStatus
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.clickable

private val Orange = Color(0xFFFB8C00)

/**
 * The Homes tab, like iOS: the homes this phone is signed in to. "+" adds one
 * (the same sign-in as the first time); a home opens its settings. The gear
 * opens settings for the app as a whole.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomesTab(model: AppViewModel, push: (Route) -> Unit, modifier: Modifier = Modifier) {
    val homes by model.homes.collectAsStateWithLifecycle()
    val statuses by model.statuses.collectAsStateWithLifecycle()
    val outage by ServiceStatus.shared.relayOutage.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    // Signed in to another home: close the sheet.
    var count by remember { mutableIntStateOf(homes.size) }
    LaunchedEffect(homes.size) {
        if (homes.size > count) adding = false
        count = homes.size
    }

    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                title = { Text("Homes") },
                navigationIcon = {
                    IconButton(onClick = { push(Route.AppSettings) }) {
                        Icon(painterResource(R.drawable.mdi_cog), contentDescription = "Settings")
                    }
                },
                actions = {
                    IconButton(onClick = { adding = true }) {
                        Icon(painterResource(R.drawable.mdi_plus), contentDescription = "Add home")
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
            if (outage) OutageBanner(Modifier.padding(top = 8.dp))
            Section(
                null,
                footer = "Home Assistant calls this phone through any of these homes. Tap a home to change how " +
                    "this phone appears in it.",
            ) {
                homes.forEachIndexed { index, home ->
                    if (index > 0) HorizontalDivider()
                    val status = statuses[home.id] ?: RegistrationStatus.NOT_REGISTERED
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { push(Route.Home(home.id)) },
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(home.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            ServerAddress.host(home.session.baseUrl),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            status.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (status.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.size(16.dp))
        }
    }

    if (adding) {
        ModalBottomSheet(
            onDismissRequest = { adding = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            LoginScreen(model)
        }
    }
}

/** One home: how this phone appears in it, and signing out of it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeDetailScreen(model: AppViewModel, homeId: String, back: () -> Unit, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    val homes by model.homes.collectAsStateWithLifecycle()
    val statuses by model.statuses.collectAsStateWithLifecycle()
    val registering by model.registering.collectAsStateWithLifecycle()
    val home = homes.firstOrNull { it.id == homeId }
    var name by remember(home?.deviceName) { mutableStateOf(home?.deviceName.orEmpty()) }
    var entityId by remember(home?.entityId) { mutableStateOf(home?.entityId.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmingRemove by remember { mutableStateOf(false) }
    // When the test call Home Assistant was asked for should ring (ms since the epoch).
    var testCallAt by remember { mutableStateOf<Long?>(null) }
    var testCallError by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }

    Scaffold(
        modifier,
        topBar = { TopAppBar(title = { Text(home?.title ?: "Home") }, navigationIcon = { BackButton(back) }) },
    ) { padding ->
        if (home == null) return@Scaffold
        val status = statuses[home.id] ?: RegistrationStatus.NOT_REGISTERED
        val baseUrl = home.session.baseUrl
        val insecure = ServerAddress.isInsecure(baseUrl)
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Section(
                "This phone",
                footer = "Automations call this phone by its entity ID, or by the person you're signed in as. " +
                    "Press done on the keyboard to save a change.",
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name in Home Assistant") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus(); model.rename(homeId, name) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = entityId,
                    onValueChange = { entityId = it },
                    label = { Text("Entity ID") },
                    singleLine = true,
                    enabled = home.entityId != null,
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Done,
                        autoCorrectEnabled = false,
                        capitalization = KeyboardCapitalization.None,
                    ),
                    keyboardActions = KeyboardActions(onDone = {
                        focus.clearFocus()
                        model.setEntityId(homeId, entityId) { message ->
                            error = message
                            entityId = home.entityId.orEmpty()
                        }
                    }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Section(
                "Home Assistant",
                footer = if (insecure) {
                    "This server uses http, which isn't encrypted. People on the same network could see what's " +
                        "said on calls. Use https if you can, for example Home Assistant Cloud or a reverse " +
                        "proxy, then sign out and add the home again with the https address."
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
                home.userName?.let { user -> Row("Signed in as") { Text(user) } }
                Row("Status") {
                    Text(status.text, color = if (status.failed) MaterialTheme.colorScheme.error else Color.Unspecified)
                }
                status.relay?.let { relay -> Row("Push relay") { Text(relay) } }
                if (status.failed) {
                    val busy = homeId in registering
                    OutlinedButton(onClick = { model.register(homeId) }, enabled = !busy) {
                        Text("Retry")
                        if (busy) {
                            Spacer(Modifier.size(8.dp))
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }

            if (status.registered) {
                Section(
                    "Test call",
                    footer = "Home Assistant rings this phone in $TEST_CALL_DELAY_SECONDS seconds, so you can lock " +
                        "it first and check it rings like a real call. There's also a \"Test call\" button on " +
                        "this phone's device page in Home Assistant.",
                ) {
                    TestCallButton(testCallAt, enabled = !asking) {
                        asking = true
                        model.scheduleTestCall(
                            homeId,
                            onScheduled = {
                                asking = false
                                testCallAt = System.currentTimeMillis() + TEST_CALL_DELAY_SECONDS * 1000L
                            },
                            onError = {
                                asking = false
                                testCallError = it
                            },
                        )
                    }
                }
            }

            Section(null) {
                TextButton(onClick = { confirmingRemove = true }) {
                    Text("Sign out of ${home.title}", color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.size(16.dp))
        }
    }

    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("Couldn't save") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } },
        )
    }
    testCallError?.let { message ->
        AlertDialog(
            onDismissRequest = { testCallError = null },
            title = { Text("Couldn't ask for a test call") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { testCallError = null }) { Text("OK") } },
        )
    }
    if (confirmingRemove) {
        AlertDialog(
            onDismissRequest = { confirmingRemove = false },
            title = { Text("Sign out of ${home?.title ?: "this home"}?") },
            text = { Text("This phone is removed from that Home Assistant, so it can't call this phone any more.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmingRemove = false
                    model.remove(homeId)
                    back()
                }) {
                    Text("Sign out", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmingRemove = false }) { Text("Cancel") } },
        )
    }
}

/** Whole seconds until a test call rings (rounded up), or 0 once it's due or none is waiting. */
internal fun testCallSecondsLeft(ringAt: Long?, now: Long): Int =
    ringAt?.let { ((it - now + 999) / 1000).toInt().coerceAtLeast(0) } ?: 0

/** "Ring me in 30 seconds", then a countdown until it rings. */
@Composable
private fun TestCallButton(ringAt: Long?, enabled: Boolean, onClick: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ringAt) {
        while (ringAt != null && now < ringAt) {
            delay(250)
            now = System.currentTimeMillis()
        }
    }
    val left = testCallSecondsLeft(ringAt, now)
    OutlinedButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(R.drawable.mdi_phone_incoming), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text(if (left > 0) "Ringing in $left s" else "Ring me in $TEST_CALL_DELAY_SECONDS seconds")
    }
}

/** Settings for the app as a whole, on every home: call log, call audio, permissions and Debug. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSettingsScreen(push: (Route) -> Unit, back: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var showsInCallLog by remember { mutableStateOf(CallManager.settings.showsCallsInCallLog) }
    var savesAudio by remember { mutableStateOf(CallManager.settings.savesCallAudio) }
    val records by CallManager.history.records.collectAsStateWithLifecycle()
    val savedAudioBytes = remember(records) { CallManager.history.totalAudioBytes }

    // Re-check permissions whenever we come back from Android's settings.
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }

    Scaffold(
        modifier,
        topBar = { TopAppBar(title = { Text("Settings") }, navigationIcon = { BackButton(back) }) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Section(
                null,
                footer = if (CallManager.callLogSupported) {
                    "With this on, calls with Home Assistant appear in the Phone app."
                } else {
                    "This phone's Phone app doesn't list calls from other apps."
                },
            ) {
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

            androidx.compose.runtime.key(refresh) { Permissions(context) }

            Section(null) {
                Column(Modifier.fillMaxWidth().clickable { push(Route.Debug) }) {
                    androidx.compose.foundation.layout.Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(painterResource(R.drawable.mdi_bug), contentDescription = null)
                        Text("Debug")
                    }
                }
            }
            Spacer(Modifier.size(16.dp))
        }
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
