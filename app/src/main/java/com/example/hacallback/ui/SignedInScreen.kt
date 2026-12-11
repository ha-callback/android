package com.example.hacallback.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.hacallback.R
import com.example.hacallback.status.ServiceStatus

/** The three tabs, as on iOS. */
enum class Tab(val title: String, val icon: Int) {
    CALL("Call", R.drawable.mdi_phone),
    CALLS("Calls", R.drawable.mdi_history),
    HOMES("Homes", R.drawable.mdi_home),
}

/** A screen pushed over a tab. */
sealed interface Route {
    data class Call(val id: String) : Route
    /** One home's settings, by local home id. */
    data class Home(val id: String) : Route
    data object AppSettings : Route
    data object Debug : Route
    data object DebugLog : Route
}

/** Signed in: Call, Calls and Homes, each with its own stack of screens. */
@Composable
fun SignedInScreen(model: AppViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.CALL) }
    val stacks = remember { Tab.entries.associateWith { mutableStateListOf<Route>() } }
    val stack = stacks.getValue(tab)
    val push: (Route) -> Unit = { stack.add(it) }
    val back: () -> Unit = { stack.removeAt(stack.lastIndex) }
    BackHandler(enabled = stack.isNotEmpty(), onBack = back)
    val outage by ServiceStatus.shared.relayOutage.collectAsStateWithLifecycle()

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = t == tab,
                        onClick = { if (t == tab) stacks.getValue(t).clear() else tab = t },
                        icon = {
                            BadgedBox(badge = { if (t == Tab.HOMES && outage) Badge { Text("!") } }) {
                                Icon(painterResource(t.icon), contentDescription = null)
                            }
                        },
                        label = { Text(t.title) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(bottom = padding.calculateBottomPadding())
        when (val route = stack.lastOrNull()) {
            is Route.Call -> CallDetailScreen(route.id, back, modifier)
            is Route.Home -> HomeDetailScreen(model, route.id, back, modifier)
            Route.AppSettings -> AppSettingsScreen(push, back, modifier)
            Route.Debug -> DebugScreen(model, push, back, modifier)
            Route.DebugLog -> DebugLogScreen(back, modifier)
            null -> when (tab) {
                Tab.CALL -> CallTab(model, modifier)
                Tab.CALLS -> CallsTab(push, modifier)
                Tab.HOMES -> HomesTab(model, push, modifier)
            }
        }
    }
}
