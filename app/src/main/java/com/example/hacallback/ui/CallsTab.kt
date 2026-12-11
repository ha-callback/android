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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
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
import com.example.hacallback.call.CallInfo
import com.example.hacallback.call.CallManager
import com.example.hacallback.call.CallRecord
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
                        SwipeToDelete(onDelete = { history.delete(call.id) }) {
                            CallRow(call, live = false) { push(Route.Call(call.id)) }
                        }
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

/** Swipe a row to the left to delete it; a red strip with a bin shows behind it. */
@Composable
private fun SwipeToDelete(onDelete: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state,
        enableDismissFromStartToEnd = false,
        onDismiss = { if (it == SwipeToDismissBoxValue.EndToStart) onDelete() },
        backgroundContent = {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.error)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    painterResource(R.drawable.mdi_delete_outline),
                    contentDescription = "Delete",
                    tint = MaterialTheme.colorScheme.onError,
                )
            }
        },
    ) { content() }
}

/** A call in the list: who, when, how long, and the first thing said. */
@Composable
private fun CallRow(call: CallRecord, live: Boolean, onClick: () -> Unit) {
    val summary = listOfNotNull(
        // The call's subject ("Question"), if Home Assistant sent one.
        call.info?.subject,
        call.durationMillis?.let(CallFormat::duration),
        call.lines.firstOrNull()?.text ?: "Nothing was said.",
    ).joinToString(" · ")
    ListItem(
        leadingContent = { DirectionIcon(call.isOutgoing) },
        headlineContent = { Text(call.caller, fontWeight = FontWeight.SemiBold) },
        supportingContent = { Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            if (live) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.mdi_phone), null, Modifier.size(14.dp), tint = CallGreen)
                    Spacer(Modifier.size(4.dp))
                    Text("On call", style = MaterialTheme.typography.labelMedium, color = CallGreen)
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

/** An arrow into or out of a phone: who placed the call. */
@Composable
private fun DirectionIcon(outgoing: Boolean) {
    Icon(
        painterResource(if (outgoing) R.drawable.mdi_phone_outgoing else R.drawable.mdi_phone_incoming),
        contentDescription = if (outgoing) "Outgoing call" else "Incoming call",
        modifier = Modifier.size(22.dp),
        tint = if (outgoing) CallGreen else HomeAssistantBlue,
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
    val playing by CallManager.clips.playing.collectAsStateWithLifecycle()
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { CallManager.clips.stop() } }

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
            item {
                AudioCard(call, history.totalAudioBytes, live = current?.id == call.id)
            }
            call.info?.let { info -> item { InfoCard(info) } }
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
            items(call.lines, key = { it.id }) { line ->
                val progress = playing?.takeIf { it.lineId == line.id }?.progress
                Bubble(
                    line,
                    progress = progress,
                    onPlay = if (line.audioBytes != null) {
                        { CallManager.clips.toggle(line, history::audio) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

/** A grey card under the call's date, as on iOS. */
@Composable
private fun Card(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) { content() }
}

/** How much audio this call kept, and all calls together. */
@Composable
private fun AudioCard(call: CallRecord, totalBytes: Int, live: Boolean) = Card {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            painterResource(if (call.linesWithAudio > 0) R.drawable.mdi_waveform else R.drawable.mdi_volume_off),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp).padding(top = 1.dp),
        )
        Text(
            CallFormat.savedAudio(call.linesWithAudio, call.audioBytes, totalBytes, live),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** How the call started and which assistant answered. */
@Composable
private fun InfoCard(info: CallInfo) = Card {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        InfoRow("Started by", "${info.triggerDescription} (${info.trigger})")
        info.assistant?.let { a ->
            InfoRow("Assistant", a.name)
            a.conversationAgent?.let { InfoRow("Conversation agent", it) }
            a.speechToText?.let { InfoRow("Speech to text", it) }
            a.textToSpeech?.let { InfoRow("Text to speech", it) }
            a.language?.let { InfoRow("Language", it) }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * The person on the phone on the right in blue; Home Assistant on the left.
 * A line with saved audio plays when tapped ([onPlay]); while it plays,
 * a bar under the bubble shows how far through it is ([progress]).
 */
@Composable
fun Bubble(line: CallRecord.Line, progress: Float? = null, onPlay: (() -> Unit)? = null) {
    val fromCaller = line.role == "user"
    val colour = if (fromCaller) Color(0xFF1E88E5) else MaterialTheme.colorScheme.surfaceVariant
    Box(Modifier.fillMaxWidth(), contentAlignment = if (fromCaller) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier
                .padding(start = if (fromCaller) 48.dp else 0.dp, end = if (fromCaller) 0.dp else 48.dp)
                .widthIn(max = 480.dp)
                .width(androidx.compose.foundation.layout.IntrinsicSize.Max),
            horizontalAlignment = if (fromCaller) Alignment.End else Alignment.Start,
        ) {
            Row(
                Modifier
                    .background(colour, RoundedCornerShape(18.dp))
                    .then(if (onPlay != null) Modifier.clickable(onClick = onPlay) else Modifier)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val textColour = if (fromCaller) Color.White else MaterialTheme.colorScheme.onSurface
                if (onPlay != null) {
                    Icon(
                        painterResource(if (progress != null) R.drawable.mdi_stop else R.drawable.mdi_play),
                        contentDescription = if (progress != null) "Stop" else "Play",
                        tint = textColour,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                }
                Text(line.text, color = textColour)
            }
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    color = if (fromCaller) Color(0xFF1E88E5) else MaterialTheme.colorScheme.primary,
                    drawStopIndicator = {},
                )
            }
        }
    }
}

@Composable
fun BackButton(back: () -> Unit) {
    IconButton(onClick = back) { Icon(painterResource(R.drawable.mdi_arrow_left), contentDescription = "Back") }
}
