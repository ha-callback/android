package com.example.hacallback.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.hacallback.R
import com.example.hacallback.call.CallManager
import com.example.hacallback.call.CallRecord
import com.example.hacallback.call.CallUiState
import java.text.DateFormat
import java.util.Date

/** The Calls tab: the call in progress and past calls, newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallsTab(push: (Route) -> Unit, modifier: Modifier = Modifier) {
    val history = CallManager.history
    val current by history.current.collectAsStateWithLifecycle()
    val records by history.records.collectAsStateWithLifecycle()
    var confirmingClear by remember { mutableStateOf(false) }

    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                title = { Text("Calls") },
                actions = {
                    if (records.isNotEmpty()) {
                        TextButton(onClick = { confirmingClear = true }) {
                            Text("Clear", color = MaterialTheme.colorScheme.error)
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (current == null && records.isEmpty()) {
            Empty(
                R.drawable.mdi_phone_outline,
                "No calls yet",
                "Calls with Home Assistant appear here, with what was said.",
                Modifier.padding(padding),
            )
        } else {
            LazyColumn(Modifier.padding(padding)) {
                current?.let { call ->
                    item { SectionHeader("Now") }
                    item { CallRow(call, live = true) { push(Route.Call(call.id)) } }
                }
                if (records.isNotEmpty()) {
                    item { SectionHeader("Earlier") }
                    items(records, key = { it.id }) { call ->
                        CallRow(call, live = false) { push(Route.Call(call.id)) }
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    if (confirmingClear) {
        AlertDialog(
            onDismissRequest = { confirmingClear = false },
            title = { Text("Delete all calls?") },
            text = { Text("What was said on past calls is removed from this phone.") },
            confirmButton = {
                TextButton(onClick = { history.clear(); confirmingClear = false }) {
                    Text("Delete all", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmingClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

/** A big icon with a title and a line of text, for empty screens. */
@Composable
fun Empty(icon: Int, title: String, text: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.size(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.size(8.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A call in the list: who, when, how long, and the first thing said. */
@Composable
private fun CallRow(call: CallRecord, live: Boolean, onClick: () -> Unit) {
    val summary = listOfNotNull(
        call.durationMillis?.let(CallFormat::duration),
        call.lines.firstOrNull()?.text ?: "Nothing was said.",
    ).joinToString(" · ")
    ListItem(
        headlineContent = { Text(call.caller, fontWeight = FontWeight.SemiBold) },
        supportingContent = { Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            if (live) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.mdi_phone), null, Modifier.size(14.dp), tint = Color(0xFF43A047))
                    Spacer(Modifier.size(4.dp))
                    Text("On call", style = MaterialTheme.typography.labelMedium, color = Color(0xFF43A047))
                }
            } else {
                Text(
                    DateUtils.getRelativeTimeSpanString(call.startedAt).toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** What was said on one call, as a conversation. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallDetailScreen(id: String, back: () -> Unit, modifier: Modifier = Modifier) {
    val history = CallManager.history
    // Re-read when the call changes (a new line, or the call ending).
    val current by history.current.collectAsStateWithLifecycle()
    val records by history.records.collectAsStateWithLifecycle()
    val call = remember(current, records, id) { history.record(id) }

    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                title = { Text(call?.caller ?: "Call") },
                navigationIcon = { BackButton(back) },
            )
        },
    ) { padding ->
        if (call == null) {
            Empty(R.drawable.mdi_delete_outline, "Call deleted", "", Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                val start = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(call.startedAt))
                Text(
                    "$start · ${call.durationMillis?.let(CallFormat::duration) ?: "in progress"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            if (call.lines.isEmpty()) {
                item {
                    Text(
                        "Nothing was said on this call.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
            items(call.lines) { Bubble(it) }
        }
    }
}

/** The person on the phone on the right in blue; Home Assistant on the left. */
@Composable
fun Bubble(line: CallUiState.Line) {
    val fromCaller = line.role == "user"
    Box(Modifier.fillMaxWidth(), contentAlignment = if (fromCaller) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            line.text,
            color = if (fromCaller) Color.White else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .padding(start = if (fromCaller) 48.dp else 0.dp, end = if (fromCaller) 0.dp else 48.dp)
                .widthIn(max = 480.dp)
                .background(
                    if (fromCaller) Color(0xFF1E88E5) else MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(18.dp),
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@Composable
fun BackButton(back: () -> Unit) {
    IconButton(onClick = back) { Icon(painterResource(R.drawable.mdi_arrow_left), contentDescription = "Back") }
}
