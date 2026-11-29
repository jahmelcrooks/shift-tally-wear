package com.shifttally.wear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.shifttally.wear.ShiftNotification
import com.shifttally.wear.data.Store
import com.shifttally.wear.data.Weeks

@Composable
fun WeekScreen(nav: NavHostController, weekKey: String) {
    val state by Store.state.collectAsState()
    val now by rememberNow()
    if (weekKey.isBlank()) return
    val rec = Weeks.buildRecord(state, weekKey, now)
    val shifts = Weeks.shiftsInWeek(state, weekKey)
    val synced = weekKey !in state.dirtyWeeks && state.history.any { it.weekStart == weekKey }

    ListScreen {
        item { ListHeader { Text(Weeks.rangeLabel(weekKey)) } }
        item { Text(Weeks.money(rec.totalPay), style = MaterialTheme.typography.display3) }
        item { Caption(Weeks.hm(rec.totalHours)) }
        item {
            Caption(
                when {
                    weekKey in state.dirtyWeeks -> "Not on Drive yet"
                    synced -> "Saved to Drive ✓"
                    else -> "No shifts"
                }
            )
        }
        items(rec.jobs) { j ->
            Text(
                "${j.jobName}: ${Weeks.hm(j.hours)} · ${Weeks.money(j.pay)}",
                style = MaterialTheme.typography.caption1,
                textAlign = TextAlign.Center,
            )
        }
        if (shifts.isNotEmpty()) {
            item { ListHeader { Text("Shifts (tap to fix)") } }
        }
        items(shifts, key = { it.id }) { s ->
            FullChip(
                Weeks.shiftLabel(s),
                "${Weeks.jobName(state, s)} · ${Weeks.hm(Weeks.hours(s, now))} · ${Weeks.money(Weeks.pay(s, now))}",
                colors = SecondaryChipColors(),
            ) { nav.navigate("shift/${s.id}") }
        }
        if (shifts.isEmpty() && rec.shifts.isNotEmpty()) {
            item { Caption("Shift-by-shift details for older weeks are in your Drive backup.") }
        }
    }
}

@Composable
fun ShiftEditScreen(nav: NavHostController, shiftId: String) {
    val ctx = LocalContext.current
    val state by Store.state.collectAsState()
    val now by rememberNow()
    var confirmDelete by remember { mutableStateOf(false) }
    val s = state.shifts.firstOrNull { it.id == shiftId }
    if (s == null) {
        ListScreen { item { Caption("Shift not found") } }
        return
    }
    val end = s.end

    fun adjust(startMin: Int, endMin: Int) {
        Store.adjustShift(shiftId, startMin, endMin)
        ShiftNotification.refresh(ctx)
    }

    ListScreen {
        item { ListHeader { Text(Weeks.jobName(state, s)) } }
        item {
            Text(
                "${Weeks.hm(Weeks.hours(s, now))} · ${Weeks.money(Weeks.pay(s, now))}",
                style = MaterialTheme.typography.title3,
            )
        }
        item { Caption("In: ${Weeks.dayTime(s.start)}") }
        item { AdjustRow(onMinus = { adjust(-15, 0) }, onPlus = { adjust(15, 0) }) }
        if (end != null) {
            item { Caption("Out: ${Weeks.dayTime(end)}") }
            item { AdjustRow(onMinus = { adjust(0, -15) }, onPlus = { adjust(0, 15) }) }
        } else {
            item {
                FullChip("Clock out now") {
                    Store.clockOut()
                    ShiftNotification.refresh(ctx)
                }
            }
        }
        item {
            FullChip(if (confirmDelete) "Tap again to delete" else "Delete shift", colors = SecondaryChipColors()) {
                if (confirmDelete) {
                    Store.deleteShift(shiftId)
                    ShiftNotification.refresh(ctx)
                    nav.popBackStack()
                } else {
                    confirmDelete = true
                }
            }
        }
    }
}

@Composable
private fun AdjustRow(onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CompactChip(onClick = onMinus, label = { Text("−15 min") }, colors = ChipDefaults.secondaryChipColors())
        CompactChip(onClick = onPlus, label = { Text("+15 min") }, colors = ChipDefaults.secondaryChipColors())
    }
}

@Composable
fun HistoryScreen(nav: NavHostController) {
    val state by Store.state.collectAsState()
    val now by rememberNow()
    val weeks = Weeks.allWeeks(state, now)
    val year = Weeks.yearOf(now)
    val thisYear = weeks.filter { it.weekStart.startsWith("$year-") }

    ListScreen {
        item { ListHeader { Text("$year so far") } }
        item { Text(Weeks.money(thisYear.sumOf { it.totalPay }), style = MaterialTheme.typography.display3) }
        item { Caption("${Weeks.hm(thisYear.sumOf { it.totalHours })} · ${thisYear.count { it.totalHours > 0 }} weeks worked") }
        items(weeks, key = { it.weekStart }) { w ->
            val pending = if (w.weekStart in state.dirtyWeeks) " · not synced" else ""
            FullChip(
                Weeks.rangeLabel(w.weekStart),
                "${Weeks.money(w.totalPay)} · ${Weeks.hm(w.totalHours)}$pending",
                colors = SecondaryChipColors(),
            ) { nav.navigate("week/${w.weekStart}") }
        }
    }
}
