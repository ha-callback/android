package com.example.hacallback.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.hacallback.R
import com.example.hacallback.call.AssistantActivity
import com.example.hacallback.call.CallUiState
import com.example.hacallback.call.SpeechProgress
import kotlinx.coroutines.delay

// Same look as the iOS app's InCallView: dark, with who it's with, how long
// it's been, what Home Assistant is doing, what's been said, and the controls.
private val Orange = Color(0xFFFF9500)
private val Green = Color(0xFF34C759)
private val Red = Color(0xFFFF3B30)
private val Blue = Color(0xFF0A84FF)
private val Secondary = Color(0x99EBEBF5)

@Composable
fun CallScreen(
    state: CallUiState,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onHangUp: () -> Unit,
    onMute: (Boolean) -> Unit,
    onSpeaker: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF292929), Color.Black)))
            .safeDrawingPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Header(state, Modifier.padding(top = 48.dp))
        Transcript(state, Modifier.weight(1f))
        if (state.phase == CallUiState.Phase.RINGING) {
            Row(horizontalArrangement = Arrangement.spacedBy(64.dp)) {
                RoundButton("Decline", R.drawable.mdi_phone_hangup, Red, onDecline)
                RoundButton("Answer", R.drawable.mdi_phone, Green, onAnswer)
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(32.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                    ToggleButton("Mute", R.drawable.mdi_microphone_off, state.muted) { onMute(!state.muted) }
                    ToggleButton("Speaker", R.drawable.mdi_volume_high, state.speaker, onSpeaker)
                }
                Box(
                    Modifier
                        .size(76.dp)
                        .background(Red, CircleShape)
                        .clickable(role = Role.Button, onClick = onHangUp)
                        .semantics { contentDescription = "Hang up" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.mdi_phone_hangup), null, Modifier.size(32.dp), tint = Color.White)
                }
            }
        }
        Spacer(Modifier.height(8.dp)) // with the spacing above: 32 dp under the controls
    }
}

@Composable
private fun Header(state: CallUiState, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(80.dp).background(Orange, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.mdi_home), null, Modifier.size(40.dp), tint = Color.White)
        }
        Text(
            state.caller,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        state.subject?.let { subject ->
            Text(subject, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.8f))
        }
        Text(
            status(state),
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            color = Secondary,
        )
        Box(Modifier.height(32.dp), contentAlignment = Alignment.Center) {
            AnimatedContent(
                state.activity to state.muted,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
                label = "activity",
            ) { (activity, muted) -> Activity(activity, muted) }
        }
    }
}

/** "Incoming call", "Connecting…", or how long the call has been on (m:ss). */
@Composable
private fun status(state: CallUiState): String {
    val connectedAt = state.connectedAt
    return when {
        state.phase == CallUiState.Phase.RINGING -> "Incoming call"
        connectedAt == null -> "Connecting…"
        else -> {
            var now by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
            LaunchedEffect(connectedAt) {
                while (true) {
                    now = SystemClock.uptimeMillis()
                    delay(1000 - (now - connectedAt) % 1000)
                }
            }
            CallFormat.elapsed(now - connectedAt)
        }
    }
}

/** A microphone while Home Assistant listens; a spinner while it speaks. */
@Composable
private fun Activity(activity: AssistantActivity, muted: Boolean) {
    when (activity) {
        AssistantActivity.LISTENING -> {
            val colour = if (muted) Red else Green
            val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
                initialValue = 1f,
                targetValue = if (muted) 1f else 0.35f,
                animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
                label = "pulse",
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                    painterResource(if (muted) R.drawable.mdi_microphone_off else R.drawable.mdi_microphone),
                    null,
                    Modifier.size(20.dp).alpha(pulse),
                    tint = colour,
                )
                Text(
                    if (muted) "Listening, but you're muted" else "Listening",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colour,
                )
            }
        }
        AssistantActivity.SPEAKING -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircularProgressIndicator(Modifier.size(16.dp), color = Orange, strokeWidth = 2.dp)
            Text("Speaking", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Orange)
        }
        AssistantActivity.IDLE -> Spacer(Modifier)
    }
}

@Composable
private fun Transcript(state: CallUiState, modifier: Modifier) {
    val list = rememberLazyListState()
    LaunchedEffect(state.transcript.size) {
        if (state.transcript.isNotEmpty()) list.animateScrollToItem(state.transcript.size - 1)
    }
    Box(modifier.widthIn(max = 480.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (state.transcript.isEmpty()) {
            Text("What's said appears here.", color = Secondary)
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(state.transcript) { index, line ->
                TranscriptLine(line, state.speech?.takeIf { it.lineIndex == index })
            }
        }
    }
}

/** Home Assistant on the left; what you said on the right, icon trailing. */
@Composable
private fun TranscriptLine(line: CallUiState.Line, speech: SpeechProgress?) {
    if (line.role == "user") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            Spacer(Modifier.width(30.dp))
            Text(line.text, color = Color.White, textAlign = TextAlign.End, modifier = Modifier.weight(1f, fill = false))
            Icon(painterResource(R.drawable.mdi_account), "You", Modifier.size(20.dp), tint = Blue)
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(R.drawable.mdi_home), "Home Assistant", Modifier.size(20.dp), tint = Orange)
            Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(line.text, color = Color.White)
                AnimatedVisibility(speech != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
                    var now by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
                    LaunchedEffect(Unit) { while (true) withFrameMillis { now = SystemClock.uptimeMillis() } }
                    LinearProgressIndicator(
                        progress = { speech?.fraction(now) ?: 1f },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Reading out" },
                        color = Orange,
                        trackColor = Color.White.copy(alpha = 0.2f),
                        drawStopIndicator = {},
                    )
                }
            }
            Spacer(Modifier.width(30.dp))
        }
    }
}

/** A large round button with its name underneath. */
@Composable
private fun RoundButton(label: String, icon: Int, colour: Color, onClick: () -> Unit) {
    Column(
        Modifier
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(76.dp).background(colour, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(32.dp), tint = Color.White)
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = Color.White)
    }
}

/** A round button that turns white while on, like the iPhone's Phone app. */
@Composable
private fun ToggleButton(label: String, icon: Int, on: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .clickable(role = Role.Switch, onClick = onClick)
            .semantics { contentDescription = label; selected = on },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(76.dp).background(if (on) Color.White else Color.White.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, Modifier.size(28.dp), tint = if (on) Color.Black else Color.White)
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = Color.White)
    }
}
