package com.example.hacallback.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.hacallback.auth.Home
import com.example.hacallback.call.CallManager
import com.example.hacallback.status.ServiceStatus

private val Red = Color(0xFFE53935)

/** The Call tab: pick a home, then one big button to call it (or hang up). */
@Composable
fun CallTab(model: AppViewModel, modifier: Modifier = Modifier) {
    val call by CallManager.state.collectAsStateWithLifecycle()
    val error by CallManager.callError.collectAsStateWithLifecycle()
    val homes by model.homes.collectAsStateWithLifecycle()
    val selectedId by model.selectedHomeId.collectAsStateWithLifecycle()
    val home = model.selectedHome(homes, selectedId)
    val onCall = call != null
    // Home Assistant needs to hear you, so ask for the microphone first.
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) home?.let(CallManager::callHome)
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
                HomePicker(homes, home, enabled = !onCall, onPick = { model.selectHome(it.id) })
                Button(
                    onClick = {
                        when {
                            onCall -> CallManager.hangUp()
                            home == null -> {}
                            CallManager.microphoneAllowed -> CallManager.callHome(home)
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

/** Which home to call: a menu with several homes; the choice is remembered. */
@Composable
private fun HomePicker(homes: List<Home>, selected: Home?, enabled: Boolean, onPick: (Home) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    if (homes.size <= 1) {
        selected?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(painterResource(R.drawable.mdi_home), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(it.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    Box {
        TextButton(onClick = { expanded = true }, enabled = enabled) {
            Icon(painterResource(R.drawable.mdi_home), contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(selected?.title ?: "Pick a home", style = MaterialTheme.typography.titleMedium)
            Icon(painterResource(R.drawable.mdi_menu_down), contentDescription = "Pick a home")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            homes.forEach { home ->
                DropdownMenuItem(
                    text = { Text(home.title) },
                    onClick = {
                        onPick(home)
                        expanded = false
                    },
                )
            }
        }
    }
}

private val Orange = Color(0xFFFB8C00)

/** The relay outage message, above the list of homes. */
@Composable
internal fun OutageBanner(modifier: Modifier = Modifier) {
    Row(
        modifier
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
