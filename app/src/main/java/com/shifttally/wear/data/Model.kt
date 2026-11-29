package com.shifttally.wear.data

import kotlinx.serialization.Serializable

/** A job you work, with its hourly rate. Up to [Store.MAX_JOBS]. */
@Serializable
data class Job(
    val id: String,
    val name: String,
    val rate: Double,
)

/**
 * One clock-in / clock-out. The job name and rate are copied in when the shift starts,
 * so changing a job's rate later doesn't rewrite what past shifts paid.
 * [end] is null while you're still on the clock.
 */
@Serializable
data class Shift(
    val id: String,
    val jobId: String,
    val jobName: String,
    val rate: Double,
    val start: Long,
    val end: Long? = null,
)

@Serializable
data class JobWeekTotal(
    val jobId: String,
    val jobName: String,
    val hours: Double,
    val pay: Double,
)

@Serializable
data class ShiftRow(
    val job: String,
    val rate: Double,
    val start: String,
    val end: String,
    val hours: Double,
    val pay: Double,
)

/** A finished (or in-progress) week, the unit that gets uploaded. Key = first day, yyyy-MM-dd. */
@Serializable
data class WeekRecord(
    val weekStart: String,
    val weekEnd: String,
    val totalHours: Double,
    val totalPay: Double,
    val jobs: List<JobWeekTotal>,
    val shifts: List<ShiftRow>,
)

/** The big yearly file on Google Drive: up to 52/53 weeks, a new file each calendar year. */
@Serializable
data class YearBackup(
    val year: Int,
    val updatedAt: String,
    val totalHours: Double,
    val totalPay: Double,
    val weeks: List<WeekRecord>,
)

@Serializable
data class DriveAuth(
    val refreshToken: String,
    val accessToken: String? = null,
    val accessExpiresAt: Long = 0,
)

@Serializable
data class AppState(
    val jobs: List<Job> = emptyList(),
    /** Raw shifts kept on the watch: the current week plus about a month back (longer if unsynced). */
    val shifts: List<Shift> = emptyList(),
    val weekStartsMonday: Boolean = false,
    /** Summaries of synced weeks for this calendar year (what the History screen shows). */
    val history: List<WeekRecord> = emptyList(),
    /** Weeks changed since their last upload. */
    val dirtyWeeks: Set<String> = emptySet(),
    val auth: DriveAuth? = null,
    /** Cached Google Drive file/folder ids, e.g. "root", "year:2026", "backup:2026", "week:2026-11-22". */
    val driveIds: Map<String, String> = emptyMap(),
    val lastSyncAt: Long = 0,
    val lastSyncError: String? = null,
)
