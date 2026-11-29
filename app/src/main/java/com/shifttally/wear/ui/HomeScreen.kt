package com.shifttally.wear.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.navigation.NavHostController
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.shifttally.wear.ShiftNotification
import com.shifttally.wear.data.AppState
import com.shifttally.wear.data.Store
import com.shifttally.wear.data.Weeks

@Composable
fun HomeScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val state by Store.state.collectAsState()
    val now by rememberNow()
    val active = Store.activeShift(state)
    val weekKey = Weeks.currentKey(state.weekStartsMonday)
    val week = Weeks.buildRecord(state, weekKey, now)

    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        ShiftNotification.refresh(ctx)
    }

    fun clockIn(jobId: String) {
        Store.clockIn(jobId) ?: return
        if (Build.VERSION.SDK_INT >= 33 && !ShiftNotification.canPost(ctx)) {
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            ShiftNotification.refresh(ctx)
        }
    }

    ListScreen {
        item { Caption("This week") }
        item { Text(Weeks.money(week.totalPay), style = MaterialTheme.typography.display3) }
        item { Caption("${Weeks.hm(week.totalHours)} worked") }

        if (active != null) {
            item {
                Text(
                    "On the clock: ${Weeks.jobName(state, active)}",
                    style = MaterialTheme.typography.caption1,
                    color = MaterialTheme.colors.secondary,
                    textAlign = TextAlign.Center,
                )
            }
            item { Text(Weeks.stopwatch(now - active.start), style = MaterialTheme.typography.title1) }
            item { Caption("${Weeks.money(Weeks.pay(active, now))} this shift") }
            item {
                FullChip(
                    "Clock out",
                    colors = ChipDefaults.primaryChipColors(backgroundColor = Color(0xFFB3261E), contentColor = Color.White),
                ) {
                    Store.clockOut()
                    ShiftNotification.refresh(ctx)
                }
            }
        }

        item { ListHeader { Text(if (active == null) "Tap a job to clock in" else "Switch job") } }

        if (state.jobs.isEmpty()) {
            item { FullChip("Add your first job") { nav.navigate("job/new") } }
        }

        items(state.jobs, key = { it.id }) { job ->
            val onIt = active?.jobId == job.id
            val jobPay = week.jobs.firstOrNull { it.jobId == job.id }?.pay ?: 0.0
            FullChip(
                job.name,
                secondary = if (onIt) "On the clock now" else "${Weeks.money(job.rate)}/hr · ${Weeks.money(jobPay)} wk",
                colors = if (onIt) SecondaryChipColors() else ChipDefaults.primaryChipColors(),
            ) {
                if (!onIt) clockIn(job.id)
            }
        }

        item { FullChip("This week's shifts", colors = SecondaryChipColors()) { nav.navigate("week/$weekKey") } }
        item { FullChip("History", "Year to date", colors = SecondaryChipColors()) { nav.navigate("history") } }
        item { FullChip("Jobs & rates", "${state.jobs.size}/${Store.MAX_JOBS}", colors = SecondaryChipColors()) { nav.navigate("jobs") } }
        item { FullChip("Sync & settings", syncStatus(state), colors = SecondaryChipColors()) { nav.navigate("sync") } }
    }
}

private fun syncStatus(state: AppState): String {
    val current = Weeks.currentKey(state.weekStartsMonday)
    val waiting = state.dirtyWeeks.count { it < current }
    return when {
        state.auth == null -> "Drive not connected"
        state.lastSyncError != null -> "Last sync failed"
        waiting > 0 -> "$waiting finished week(s) waiting"
        else -> "Up to date"
    }
}
