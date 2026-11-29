package com.shifttally.wear.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** All app data lives in one small JSON file on the watch. */
object Store {
    const val MAX_JOBS = 10

    /** Raw shifts older than this many weeks are dropped once they're safely on Drive. */
    private const val KEEP_WEEKS = 4L

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private var file: File? = null
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (file != null) return
            val f = File(context.applicationContext.filesDir, "state.json")
            file = f
            if (f.exists()) {
                runCatching { json.decodeFromString(AppState.serializer(), f.readText()) }
                    .onSuccess { _state.value = it }
            }
        }
    }

    fun update(change: (AppState) -> AppState) {
        synchronized(lock) {
            val old = _state.value
            val next = change(old)
            if (next == old) return
            _state.value = next
            persist(next)
        }
    }

    private fun persist(s: AppState) {
        val f = file ?: return
        val tmp = File(f.parentFile, "state.json.tmp")
        tmp.writeText(json.encodeToString(AppState.serializer(), s))
        if (!tmp.renameTo(f)) {
            f.writeText(tmp.readText())
            tmp.delete()
        }
    }

    fun activeShift(s: AppState = state.value): Shift? = s.shifts.firstOrNull { it.end == null }

    private fun AppState.markDirty(vararg times: Long): AppState =
        copy(dirtyWeeks = dirtyWeeks + times.map { Weeks.key(it, weekStartsMonday) })

    private fun closeActive(s: AppState, now: Long, only: (Shift) -> Boolean = { true }): AppState {
        val a = activeShift(s) ?: return s
        if (!only(a)) return s
        return s.copy(shifts = s.shifts.map { if (it.id == a.id) it.copy(end = now) else it })
            .markDirty(a.start)
    }

    // ---- Jobs ----

    fun addJob(name: String, rate: Double): Boolean {
        var added = false
        update { s ->
            if (s.jobs.size >= MAX_JOBS) s
            else {
                added = true
                s.copy(jobs = s.jobs + Job(UUID.randomUUID().toString(), name, rate))
            }
        }
        return added
    }

    fun updateJob(id: String, name: String, rate: Double) = update { s ->
        s.copy(jobs = s.jobs.map { if (it.id == id) it.copy(name = name, rate = rate) else it })
    }

    /** Past shifts for the job are kept (they carry their own name and rate). */
    fun deleteJob(id: String) = update { s ->
        val closed = closeActive(s, System.currentTimeMillis()) { it.jobId == id }
        closed.copy(jobs = closed.jobs.filterNot { it.id == id })
    }

    // ---- Clock ----

    /** Starts a shift. If you're on the clock for another job, that shift ends now. */
    fun clockIn(jobId: String): Shift? {
        var started: Shift? = null
        update { s0 ->
            val job = s0.jobs.firstOrNull { it.id == jobId } ?: return@update s0
            val now = System.currentTimeMillis()
            val s = closeActive(s0, now)
            val shift = Shift(UUID.randomUUID().toString(), job.id, job.name, job.rate, now)
            started = shift
            s.copy(shifts = s.shifts + shift).markDirty(now)
        }
        return started
    }

    fun clockOut() = update { closeActive(it, System.currentTimeMillis()) }

    /** Nudge a shift's start and/or end, e.g. if you forgot to clock out. */
    fun adjustShift(id: String, startMinutes: Int, endMinutes: Int) = update { s ->
        val sh = s.shifts.firstOrNull { it.id == id } ?: return@update s
        val now = System.currentTimeMillis()
        var end = sh.end?.plus(endMinutes * 60_000L)?.coerceAtMost(now)
        var start = sh.start + startMinutes * 60_000L
        start = start.coerceAtMost(end ?: now)
        if (end != null) end = end.coerceAtLeast(start)
        val updated = sh.copy(start = start, end = end)
        s.copy(shifts = s.shifts.map { if (it.id == id) updated else it }).markDirty(sh.start, start)
    }

    fun deleteShift(id: String) = update { s ->
        val sh = s.shifts.firstOrNull { it.id == id } ?: return@update s
        s.copy(shifts = s.shifts.filterNot { it.id == id }).markDirty(sh.start)
    }

    fun setWeekStartsMonday(monday: Boolean) = update { s ->
        if (s.weekStartsMonday == monday) s
        else s.copy(
            weekStartsMonday = monday,
            // Week boundaries moved, so every local week needs re-uploading.
            dirtyWeeks = s.shifts.map { Weeks.key(it.start, monday) }.toSet(),
        )
    }

    fun disconnectDrive() = update { it.copy(auth = null, driveIds = emptyMap(), lastSyncError = null) }

    /**
     * Keeps the watch light: drops raw shifts older than ~a month once synced, and keeps
     * history for the current calendar year only (the yearly "reset"). Unsynced data is never dropped.
     */
    fun prune(now: Long) = update { s ->
        val cutoff = Weeks.weekStart(now, s.weekStartsMonday).minusWeeks(KEEP_WEEKS).toString()
        val year = Weeks.yearOf(now)
        s.copy(
            shifts = s.shifts.filter { sh ->
                val k = Weeks.key(sh.start, s.weekStartsMonday)
                sh.end == null || k >= cutoff || k in s.dirtyWeeks
            },
            history = s.history.filter { it.weekStart >= cutoff || it.weekStart.startsWith("$year-") },
        )
    }
}
