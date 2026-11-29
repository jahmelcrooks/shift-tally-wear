package com.shifttally.wear.ui

import android.app.RemoteInput
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import androidx.wear.input.RemoteInputIntentHelper
import com.shifttally.wear.ShiftNotification
import com.shifttally.wear.data.Store
import com.shifttally.wear.data.Weeks

@Composable
fun JobsScreen(nav: NavHostController) {
    val state by Store.state.collectAsState()
    ListScreen {
        item { ListHeader { Text("Jobs ${state.jobs.size}/${Store.MAX_JOBS}") } }
        items(state.jobs, key = { it.id }) { job ->
            FullChip(job.name, "${Weeks.money(job.rate)}/hr") { nav.navigate("job/${job.id}") }
        }
        if (state.jobs.size < Store.MAX_JOBS) {
            item { FullChip("+ Add job", colors = SecondaryChipColors()) { nav.navigate("job/new") } }
        }
    }
}

private const val NAME_KEY = "job_name"

private val KEYPAD = listOf(
    listOf("1", "2", "3"),
    listOf("4", "5", "6"),
    listOf("7", "8", "9"),
    listOf(".", "0", "⌫"),
)

/** Rate entry: up to 4 dollar digits and 2 cent digits. */
private fun pressKey(current: String, key: String): String = when (key) {
    "⌫" -> current.dropLast(1)
    "." -> when {
        "." in current -> current
        current.isEmpty() -> "0."
        else -> "$current."
    }
    else -> {
        val parts = current.split(".")
        when {
            parts.size == 2 && parts[1].length >= 2 -> current
            parts.size == 1 && parts[0].length >= 4 -> current
            current == "0" -> key
            else -> current + key
        }
    }
}

@Composable
fun JobEditScreen(nav: NavHostController, jobId: String) {
    val ctx = LocalContext.current
    val state by Store.state.collectAsState()
    val existing = state.jobs.firstOrNull { it.id == jobId }
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var rate by rememberSaveable { mutableStateOf(existing?.rate?.let { Weeks.plainRate(it) } ?: "") }
    var problem by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    // Opens the watch keyboard / voice input for the job name.
    val keyboard = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data ?: return@rememberLauncherForActivityResult
        val typed = RemoteInput.getResultsFromIntent(data)?.getCharSequence(NAME_KEY)?.toString()?.trim()
        if (!typed.isNullOrEmpty()) name = typed.take(30)
    }

    fun openKeyboard() {
        val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
        val input = RemoteInput.Builder(NAME_KEY).setLabel("Job name").build()
        RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(input))
        keyboard.launch(intent)
    }

    fun save() {
        val r = rate.toDoubleOrNull()?.takeIf { it > 0.0 }
        if (r == null) {
            problem = "Enter an hourly rate"
            return
        }
        val finalName = name.trim().ifBlank { "Job ${state.jobs.size + if (existing == null) 1 else 0}" }
        if (existing == null) {
            if (Store.addJob(finalName, r)) nav.popBackStack() else problem = "You already have ${Store.MAX_JOBS} jobs"
        } else {
            Store.updateJob(existing.id, finalName, r)
            nav.popBackStack()
        }
    }

    ListScreen {
        item { ListHeader { Text(if (existing == null) "New job" else "Edit job") } }
        item { FullChip(name.ifBlank { "Tap to name it" }, "Name", colors = SecondaryChipColors()) { openKeyboard() } }
        item { Caption("Hourly rate") }
        item { Text("\$" + rate.ifEmpty { "0" }, style = MaterialTheme.typography.display3) }
        KEYPAD.forEach { row ->
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { k ->
                        Button(
                            onClick = { rate = pressKey(rate, k); problem = null },
                            modifier = Modifier.size(ButtonDefaults.SmallButtonSize),
                            colors = ButtonDefaults.secondaryButtonColors(),
                        ) { Text(k) }
                    }
                }
            }
        }
        problem?.let { p ->
            item { Text(p, color = MaterialTheme.colors.error, textAlign = TextAlign.Center) }
        }
        item { FullChip("Save") { save() } }
        if (existing != null) {
            item { Caption("A new rate applies to shifts started after saving.") }
            item {
                FullChip(if (confirmDelete) "Tap again to delete" else "Delete job", colors = SecondaryChipColors()) {
                    if (confirmDelete) {
                        Store.deleteJob(existing.id)
                        ShiftNotification.refresh(ctx)
                        nav.popBackStack()
                    } else {
                        confirmDelete = true
                    }
                }
            }
        }
    }
}
