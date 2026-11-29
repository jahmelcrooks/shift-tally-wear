package com.shifttally.wear.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import androidx.wear.remote.interactions.RemoteActivityHelper
import com.shifttally.wear.data.Store
import com.shifttally.wear.data.Weeks
import com.shifttally.wear.net.DriveSync
import com.shifttally.wear.net.GoogleAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

@Composable
fun SyncScreen() {
    val ctx = LocalContext.current
    val state by Store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf<GoogleAuth.DeviceCode?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }

    KeepScreenOn(code != null)

    // While a sign-in code is showing, keep asking Google whether you've approved it.
    LaunchedEffect(code) {
        val c = code ?: return@LaunchedEffect
        var interval = c.intervalSec.coerceAtLeast(5)
        val deadline = System.currentTimeMillis() + c.expiresInSec * 1000L
        while (isActive && System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            when (val r = GoogleAuth.poll(c)) {
                GoogleAuth.PollResult.Pending -> Unit
                GoogleAuth.PollResult.SlowDown -> interval += 5
                is GoogleAuth.PollResult.Done -> {
                    Store.update { it.copy(auth = r.auth, lastSyncError = null) }
                    message = "Connected! Finished weeks upload automatically."
                    code = null
                    return@LaunchedEffect
                }
                is GoogleAuth.PollResult.Failed -> {
                    message = r.message
                    code = null
                    return@LaunchedEffect
                }
            }
        }
        message = "Code expired, try again"
        code = null
    }

    ListScreen {
        item { ListHeader { Text("Google Drive") } }
        val pending = code
        when {
            !GoogleAuth.isConfigured() -> item {
                Caption("Add your Google client ID and secret to local.properties, then rebuild. See README.")
            }

            state.auth == null && pending == null -> item {
                FullChip(if (busy) "Getting code…" else "Connect Google Drive", enabled = !busy) {
                    busy = true
                    message = null
                    scope.launch {
                        try {
                            code = GoogleAuth.requestDeviceCode()
                        } catch (e: Exception) {
                            message = e.message ?: "Couldn't reach Google"
                        }
                        busy = false
                    }
                }
            }

            state.auth == null && pending != null -> {
                item { Caption("On your phone, go to") }
                item {
                    Text(
                        pending.verificationUrl.removePrefix("https://").removePrefix("http://"),
                        style = MaterialTheme.typography.title3,
                        textAlign = TextAlign.Center,
                    )
                }
                item { Caption("and enter this code:") }
                item { Text(pending.userCode, style = MaterialTheme.typography.title1, color = MaterialTheme.colors.primary) }
                item {
                    FullChip("Open on phone", colors = SecondaryChipColors()) {
                        message = if (openOnPhone(ctx, pending.verificationUrl)) "Check your phone" else "Open the link on any device"
                    }
                }
                item { CompactChip(onClick = { code = null }, label = { Text("Cancel") }) }
            }

            else -> {
                item { Text("Connected ✓", color = MaterialTheme.colors.secondary) }
                item {
                    Caption(if (state.lastSyncAt == 0L) "Never synced" else "Last sync: ${Weeks.dayTime(state.lastSyncAt)}")
                }
                state.lastSyncError?.let { e ->
                    item {
                        Text(e, style = MaterialTheme.typography.caption3, color = MaterialTheme.colors.error, textAlign = TextAlign.Center)
                    }
                }
                item { Caption("${state.dirtyWeeks.size} week(s) not on Drive yet") }
                item {
                    FullChip(
                        if (busy) "Syncing…" else "Sync now",
                        "Includes this week so far",
                        enabled = !busy,
                    ) {
                        busy = true
                        message = null
                        scope.launch {
                            val r = DriveSync.sync(includeCurrentWeek = true)
                            message = r.error ?: "Uploaded ${r.weeksUploaded} week(s)"
                            busy = false
                        }
                    }
                }
                item {
                    FullChip(
                        if (confirmDisconnect) "Tap again to disconnect" else "Disconnect Drive",
                        colors = SecondaryChipColors(),
                    ) {
                        if (confirmDisconnect) {
                            Store.disconnectDrive()
                            confirmDisconnect = false
                        } else {
                            confirmDisconnect = true
                        }
                    }
                }
            }
        }
        message?.let { m -> item { Caption(m) } }

        item { ListHeader { Text("Settings") } }
        item {
            FullChip(
                "Week starts ${if (state.weekStartsMonday) "Monday" else "Sunday"}",
                "Tap to change",
                colors = SecondaryChipColors(),
            ) { Store.setWeekStartsMonday(!state.weekStartsMonday) }
        }
    }
}

/** Opens a link in the paired phone's browser. Returns false if that's not possible. */
private fun openOnPhone(context: Context, url: String): Boolean = try {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    RemoteActivityHelper(context, Executors.newSingleThreadExecutor()).startRemoteActivity(intent, null)
    true
} catch (e: Exception) {
    false
}
