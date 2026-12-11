package com.example.hacallback.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.hacallback.R
import com.example.hacallback.call.CallManager
import com.example.hacallback.status.ServiceStatus

private val Red = Color(0xFFE53935)

/** The Home tab: one big button to call Home Assistant (or hang up). */
@Composable
fun HomeTab(modifier: Modifier = Modifier) {
    val call by CallManager.state.collectAsStateWithLifecycle()
    val error by CallManager.callError.collectAsStateWithLifecycle()
    val outage by ServiceStatus.shared.relayOutage.collectAsStateWithLifecycle()
    val onCall = call != null
    // Home Assistant needs to hear you, so ask for the microphone first.
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) CallManager.callHome()
    }

    Scaffold(modifier) { padding ->
        BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
            // Centred on the screen; scrolls if it doesn't fit.
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .fillMaxWidth()
                    .heightIn(min = maxHeight)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterVertically),
            ) {
                if (outage) OutageBanner()
                Button(
                    onClick = {
                        when {
                            onCall -> CallManager.hangUp()
                            CallManager.microphoneAllowed -> CallManager.callHome()
                            else -> micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = if (onCall) Red else CallGreen, contentColor = Color.White),
                    modifier = Modifier
                        .size(220.dp)
                        .shadow(16.dp, CircleShape, ambientColor = if (onCall) Red else CallGreen, spotColor = if (onCall) Red else CallGreen),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            painterResource(if (onCall) R.drawable.mdi_phone_hangup else R.drawable.mdi_phone),
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (onCall) "Hang up" else "Call home",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Text(
                    call?.let { "On a call with ${it.caller}. What's said appears in Calls." }
                        ?: "Talk to your Home Assistant's assistant. Ask anything it can do, like \"How many lights " +
                        "are on?\" The call stays open until you hang up or stay quiet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 360.dp),
                )
            }
        }
    }

    error?.let { message ->
        AlertDialog(
            onDismissRequest = { CallManager.callError.value = null },
            title = { Text("Couldn't start the call") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { CallManager.callError.value = null }) { Text("OK") } },
        )
    }
}

private val Orange = Color(0xFFFB8C00)

/** The relay outage message, at the top of Home. */
@Composable
private fun OutageBanner() {
    Row(
        Modifier
            .widthIn(max = 360.dp)
            .fillMaxWidth()
            .background(Orange.copy(alpha = 0.15f), RoundedCornerShape(14.dp))
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(R.drawable.mdi_alert), contentDescription = null, tint = Orange)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(ServiceStatus.OUTAGE_TITLE, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(ServiceStatus.OUTAGE_MESSAGE, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
