package com.example.hacallback.ui

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.example.hacallback.R

/** What Android must allow for Home Assistant's calls to ring and work. */
enum class CallPermission(val label: String, val purpose: String, val icon: Int, val neededForCalls: Boolean) {
    NOTIFICATIONS("Notifications", "Shows incoming calls.", R.drawable.mdi_bell, true),
    FULL_SCREEN("Full-screen calls", "Shows the answer screen on the lock screen.", R.drawable.mdi_fullscreen, true),
    MICROPHONE("Microphone", "Lets Home Assistant hear your answers.", R.drawable.mdi_microphone, true),
    BATTERY(
        "Unrestricted battery",
        "Calls ring without this. On Samsung and some other phones it helps them ring straight away: in " +
            "App info, tap Battery and choose Unrestricted.",
        R.drawable.mdi_battery,
        // Recommended, not required: calls still ring, maybe a little late.
        false,
    ),
}


/** Whether something calls need is still off (Unrestricted battery is only recommended). */
internal fun callsNeedPermission(allowed: Set<CallPermission>): Boolean =
    CallPermission.entries.any { it.neededForCalls && it !in allowed }

/** For the Settings tab's badge: re-checked whenever the app comes back to the front. */
@Composable
fun rememberCallsNeedPermission(): Boolean {
    val context = LocalContext.current
    var needed by remember { mutableStateOf(callsNeedPermission(allowed(context))) }
    LifecycleResumeEffect(Unit) {
        needed = callsNeedPermission(allowed(context))
        onPauseOrDispose { }
    }
    return needed
}

private fun allowed(context: Context): Set<CallPermission> = buildSet {
    if (NotificationManagerCompat.from(context).areNotificationsEnabled()) add(CallPermission.NOTIFICATIONS)
    if (Build.VERSION.SDK_INT < 34 ||
        context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    ) {
        add(CallPermission.FULL_SCREEN)
    }
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    ) {
        add(CallPermission.MICROPHONE)
    }
    if (context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)) {
        add(CallPermission.BATTERY)
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private fun settingsIntent(context: Context, permission: CallPermission): Intent = when (permission) {
    CallPermission.NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    CallPermission.FULL_SCREEN ->
        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
    CallPermission.MICROPHONE, CallPermission.BATTERY ->
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
}

/**
 * The permission rows, re-checked whenever the app comes back to the front
 * (after Android's settings, say). "Allow" asks with Android's prompt where it
 * still can; once someone has said no for good, Android stops showing the
 * prompt, so it opens the right settings page instead.
 */
@Composable
private fun PermissionRows() {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(allowed(context)) }
    LifecycleResumeEffect(Unit) {
        granted = allowed(context)
        onPauseOrDispose { }
    }

    fun openSettings(permission: CallPermission) = context.startActivity(settingsIntent(context, permission))

    var asking by remember { mutableStateOf<CallPermission?>(null) }
    val prompt = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val permission = asking ?: return@rememberLauncherForActivityResult
        asking = null
        granted = allowed(context)
        if (ok) return@rememberLauncherForActivityResult
        // No rationale after a refusal means Android won't ask again: go to settings.
        val name = if (permission == CallPermission.MICROPHONE) {
            Manifest.permission.RECORD_AUDIO
        } else {
            Manifest.permission.POST_NOTIFICATIONS
        }
        if (context.activity()?.shouldShowRequestPermissionRationale(name) == false) openSettings(permission)
    }

    fun allow(permission: CallPermission) {
        val runtime = when (permission) {
            CallPermission.MICROPHONE -> Manifest.permission.RECORD_AUDIO
            CallPermission.NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                Manifest.permission.POST_NOTIFICATIONS
            } else {
                null // Allowed but switched off in settings: only settings can turn it back on.
            }
            else -> null
        }
        if (runtime == null) {
            openSettings(permission)
        } else {
            asking = permission
            prompt.launch(runtime)
        }
    }

    CallPermission.entries.forEachIndexed { index, permission ->
        if (index > 0) HorizontalDivider()
        PermissionRow(permission, permission in granted) { allow(permission) }
    }
}

@Composable
private fun PermissionRow(permission: CallPermission, on: Boolean, allow: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(permission.icon), contentDescription = null)
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(permission.label)
                if (!permission.neededForCalls) OptionalTag()
            }
            Text(
                permission.purpose,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (on) {
            Icon(
                painterResource(R.drawable.mdi_check_circle),
                contentDescription = "On",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        } else {
            TextButton(onClick = allow) { Text(if (permission.neededForCalls) "Allow" else "Open") }
        }
    }
}

/** Marks a permission calls work without. */
@Composable
private fun OptionalTag() {
    Text(
        "Optional",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** Settings tab: every permission, on or off, so they're easy to check and change. */
@Composable
fun PermissionsSection() {
    Section(
        "Permissions",
        footer = "Tap Allow to turn one on. If Android no longer asks, Allow opens the right settings page. " +
            "Battery is optional: calls ring without it.",
    ) {
        PermissionRows()
    }
}
