package com.example.hacallback.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.hacallback.BuildConfig
import com.example.hacallback.R
import com.example.hacallback.auth.ServerAddress
import com.example.hacallback.debug.DebugLog
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect

/** Troubleshooting tools, opened from the bug button in Settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugScreen(model: AppViewModel, push: (Route) -> Unit, back: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var fullUntil by remember { mutableStateOf(DebugLog.fullLogging.until) }
    // Turn the switch off when the 30 minutes are up.
    LaunchedEffect(fullUntil) {
        val until = fullUntil ?: return@LaunchedEffect
        delay(until - System.currentTimeMillis() + 500)
        fullUntil = DebugLog.fullLogging.until
    }
    Scaffold(
        modifier,
        topBar = { TopAppBar(title = { Text("Debug") }, navigationIcon = { BackButton(back) }) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Section("Debug log", footer = "The log covers calls, push and sign-in. It contains no passwords or tokens.") {
                Column {
                    LinkRow(R.drawable.mdi_file_search_outline, "View debug log") { push(Route.DebugLog) }
                    HorizontalDivider()
                    LinkRow(R.drawable.mdi_export_variant, "Share debug log") { shareLog(context, model) }
                }
            }
            Section(
                "Full logging",
                footer = "Normally the log only says how long each line on a call was. Turn this on to log exactly " +
                    "what was transcribed, word for word, so anyone you share the log with can read it. " +
                    "It turns itself off after 30 minutes.",
            ) {
                SwitchRow(
                    "Full logging for 30 minutes",
                    checked = fullUntil != null,
                    note = fullUntil?.let { "Until ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it))}" },
                ) { on ->
                    if (on) {
                        DebugLog.fullLogging.turnOn()
                        DebugLog.log("debug", "full logging on for 30 minutes")
                    } else {
                        DebugLog.fullLogging.turnOff()
                        DebugLog.log("debug", "full logging off")
                    }
                    fullUntil = DebugLog.fullLogging.until
                }
            }
            CrashTestSection()
        }
    }
}

/** "Test crash reporting": crashes the app on purpose, to check reports reach Firebase Crashlytics. */
@Composable
private fun CrashTestSection() {
    var confirming by remember { mutableStateOf(false) }
    Section(
        "Crash reporting",
        footer = if (BuildConfig.FIREBASE) {
            "Reports are sent the next time the app opens and show in Firebase Crashlytics within a few minutes."
        } else {
            "Crash reporting is off in this build: it has no Firebase config."
        },
    ) {
        LinkRow(R.drawable.mdi_bug, "Test crash reporting") { if (BuildConfig.FIREBASE) confirming = true }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Crash Callback now?") },
            text = { Text("The app closes. Open it again to send the report.") },
            confirmButton = {
                TextButton(onClick = { throw RuntimeException("Test crash from Settings > Debug") }) { Text("Crash") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LinkRow(icon: Int, text: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(text) },
        leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** Writes the log to a file and opens the share sheet. */
private fun shareLog(context: Context, model: AppViewModel) {
    val homes = model.homes.value
    val header = mapOf(
        "App" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        "Device" to "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
        "Homes" to if (homes.isEmpty()) "none" else "${homes.size}",
    ) + homes.mapIndexed { index, home ->
        "Home ${index + 1}" to "${ServerAddress.host(home.session.baseUrl)}: ${model.status(home).text}; " +
            "entity ${home.entityId ?: "none"}"
    }
    val dir = File(context.cacheDir, "debug").apply { mkdirs() }
    val file = File(dir, "Callback debug log.txt").apply { writeText(DebugLog.export(header)) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, "Callback debug log")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Share debug log"))
}

/** Every line, newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugLogScreen(back: () -> Unit, modifier: Modifier = Modifier) {
    var lines by remember { mutableStateOf(DebugLog.entries) }
    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                title = { Text("Debug log") },
                navigationIcon = { BackButton(back) },
                actions = {
                    TextButton(onClick = { lines = DebugLog.entries }) { Text("Refresh") }
                    TextButton(onClick = { DebugLog.clear(); lines = emptyList() }) {
                        Text("Clear", color = MaterialTheme.colorScheme.error)
                    }
                },
            )
        },
    ) { padding ->
        if (lines.isEmpty()) {
            Text(
                "Nothing logged yet.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(padding).padding(16.dp),
            )
        } else {
            SelectionContainer(Modifier.padding(padding)) {
                LazyColumn(contentPadding = PaddingValues(16.dp)) {
                    items(lines.asReversed()) { line ->
                        Text(
                            line,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
