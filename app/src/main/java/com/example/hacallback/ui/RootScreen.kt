package com.example.hacallback.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.hacallback.call.CallManager
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import com.example.hacallback.R
import kotlinx.coroutines.launch
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

@Composable
fun RootScreen(model: AppViewModel) {
    val session by model.session.collectAsStateWithLifecycle()
    if (session == null) LoginScreen(model) else SignedInScreen(model)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SignedInScreen(model: AppViewModel) {
    Scaffold(topBar = { TopAppBar(title = { Text("Callback") }) }) { padding ->
        Column(
            Modifier
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            HomeScreen(model)
            Spacer(Modifier.size(16.dp))
        }
    }
}

/** Same as the iOS app: scan the pairing QR code, or log in on Home Assistant's own page. */
@Composable
private fun LoginScreen(model: AppViewModel) {
    val context = LocalContext.current
    val login = model.login
    val scope = rememberCoroutineScope()
    val signingIn by login.signingIn.collectAsStateWithLifecycle()
    val finishing by model.finishingSignIn.collectAsStateWithLifecycle()
    val busy = signingIn || finishing

    val loginPage by model.loginPage.collectAsStateWithLifecycle()
    LaunchedEffect(loginPage) {
        val url = loginPage ?: return@LaunchedEffect
        model.loginPage.value = null
        CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
    }

    Scaffold { padding ->
        Column(
            Modifier
                .padding(padding)
                .padding(24.dp)
                .fillMaxSize()
                .widthIn(max = 480.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Icon(
                painterResource(R.drawable.mdi_phone_in_talk),
                contentDescription = null,
                tint = Color(0xFFFB8C00),
                modifier = Modifier.size(64.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text("Callback", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            Text(
                "Home Assistant calls you, asks a question and acts on your answer.",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(1f))
            Button(onClick = { scanQr(context, model) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                ButtonLabel(R.drawable.mdi_qrcode_scan, "Scan QR code", busy = finishing)
            }
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(
                onClick = model::logInWithHomeAssistant,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                ButtonLabel(R.drawable.mdi_account_key, "Log in with Home Assistant", busy = signingIn)
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "To get a QR code, open the Callback device in Home Assistant and press \"New pairing code\".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }

    LoginDialogs(login) { scope.launch { login.signIn() } }
}

@Composable
private fun ButtonLabel(icon: Int, text: String, busy: Boolean) {
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
    Spacer(Modifier.size(8.dp))
    Text(text)
    if (busy) {
        Spacer(Modifier.size(8.dp))
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
    }
}

/** The address prompt, the http warning and sign-in errors. */
@Composable
private fun LoginDialogs(login: LoginModel, signIn: () -> Unit) {
    val asking by login.askingForServer.collectAsStateWithLifecycle()
    val serverText by login.serverText.collectAsStateWithLifecycle()
    val insecure by login.insecureServer.collectAsStateWithLifecycle()
    val error by login.error.collectAsStateWithLifecycle()

    if (asking) {
        AlertDialog(
            onDismissRequest = { login.askingForServer.value = false },
            title = { Text("Log in with Home Assistant") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Enter your Home Assistant's address. Without http:// or https://, https is tried " +
                            "first. Its own login page opens next.",
                    )
                    OutlinedTextField(
                        value = serverText,
                        onValueChange = { login.serverText.value = it },
                        placeholder = { Text(LoginModel.EXAMPLE) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { signIn() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = { TextButton(onClick = signIn) { Text("Continue") } },
            dismissButton = { TextButton(onClick = { login.askingForServer.value = false }) { Text("Cancel") } },
        )
    }

    insecure?.let { url ->
        AlertDialog(
            onDismissRequest = login::cancelInsecure,
            title = { Text("Log in without encryption?") },
            text = { Text(LoginModel.insecureWarning(url)) },
            confirmButton = {
                TextButton(onClick = { login.continueInsecure(url) }) {
                    Text("Continue with http", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = login::cancelInsecure) { Text("Cancel") } },
        )
    }

    error?.let { message ->
        AlertDialog(
            onDismissRequest = { login.error.value = null },
            title = { Text("Couldn't log in") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { login.error.value = null }) { Text("OK") } },
        )
    }
}

/** Google's code scanner: no camera permission or camera code needed. */
private fun scanQr(context: Context, model: AppViewModel) {
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    GmsBarcodeScanning.getClient(context, options).startScan()
        .addOnSuccessListener { barcode -> barcode.rawValue?.let(model::pair) }
        .addOnFailureListener { model.login.error.value = "Scanner unavailable: ${it.message}" }
}

@Composable
private fun HomeScreen(model: AppViewModel) {
    val context = LocalContext.current
    val session by model.session.collectAsStateWithLifecycle()
    val registration by model.registration.collectAsStateWithLifecycle()
    val registering by model.registering.collectAsStateWithLifecycle()
    val name by model.deviceName.collectAsStateWithLifecycle()
    val transcript by CallManager.lastTranscript.collectAsStateWithLifecycle()

    // Re-check permissions whenever we come back from Settings.
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }

    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Home Assistant", style = MaterialTheme.typography.titleMedium)
            Text(Uri.parse(session?.baseUrl ?: "").host ?: "", style = MaterialTheme.typography.bodyMedium)
            Text(
                registration.text,
                style = MaterialTheme.typography.bodySmall,
                color = if (registration.failed) MaterialTheme.colorScheme.error else Color.Unspecified,
            )
            if (registration.failed) {
                OutlinedButton(onClick = model::register, enabled = !registering) {
                    Text("Retry")
                    if (registering) {
                        Spacer(Modifier.size(8.dp))
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                }
            }
            OutlinedTextField(
                value = name,
                onValueChange = model::setDeviceName,
                label = { Text("Name in Home Assistant") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            FilledTonalButton(onClick = model::register) { Text("Save and register again") }
        }
    }

    androidx.compose.runtime.key(refresh) { Permissions(context) }

    if (transcript.isNotEmpty()) {
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Last call", style = MaterialTheme.typography.titleMedium)
                transcript.forEach { TranscriptLine(it.role, it.text) }
            }
        }
    }

    HorizontalDivider()
    Text(
        "Use the \"Test call\" button on this phone's device page in Home Assistant to try it.",
        style = MaterialTheme.typography.bodySmall,
    )
    OutlinedButton(onClick = { model.signOut() }) { Text("Sign out", color = MaterialTheme.colorScheme.error) }
}

/** The three things that must be allowed for calls to ring and work. */
@Composable
private fun Permissions(context: Context) {
    val granted = { permission: String ->
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
    var mic by remember { mutableStateOf(granted(Manifest.permission.RECORD_AUDIO)) }
    var notifications by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS))
    }
    val fullScreen = Build.VERSION.SDK_INT < 34 ||
        context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mic = it }
    val notificationLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifications = it }

    if (mic && notifications && fullScreen) return
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Allow these so calls can ring", style = MaterialTheme.typography.titleMedium)
            if (!notifications && Build.VERSION.SDK_INT >= 33) {
                Button(onClick = { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                    Text("Allow notifications")
                }
            }
            if (!fullScreen) {
                Button(onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}")),
                    )
                }) { Text("Allow full-screen calls") }
            }
            if (!mic) {
                Button(onClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                    Text("Allow microphone")
                }
            }
            Text(
                "Some phones also stop apps in the background. If calls don't ring, set Callback's " +
                    "battery usage to \"Unrestricted\".",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
fun TranscriptLine(role: String, text: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            painterResource(if (role == "user") R.drawable.mdi_account else R.drawable.mdi_home),
            contentDescription = role,
            tint = if (role == "user") Color(0xFF1E88E5) else Color(0xFFFB8C00),
        )
        Text(text)
    }
}
