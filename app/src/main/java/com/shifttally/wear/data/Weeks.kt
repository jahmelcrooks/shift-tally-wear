package com.shifttally.wear.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Week math, money math and formatting. */
object Weeks {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val rowFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
    private val dayTimeFmt = DateTimeFormatter.ofPattern("EEE MMM d, h:mm a", Locale.US)
    private val shortTime = DateTimeFormatter.ofPattern("h:mma", Locale.US)
    private val shortDay = DateTimeFormatter.ofPattern("EEE", Locale.US)
    private val monthDay = DateTimeFormatter.ofPattern("MMM d", Locale.US)

    private fun local(millis: Long): ZonedDateTime = Instant.ofEpochMilli(millis).atZone(zone)

    fun weekStart(millis: Long, monday: Boolean): LocalDate =
        local(millis).toLocalDate().with(
            TemporalAdjusters.previousOrSame(if (monday) DayOfWeek.MONDAY else DayOfWeek.SUNDAY)
        )

    /** A shift belongs to the week it started in. */
    fun key(millis: Long, monday: Boolean): String = weekStart(millis, monday).toString()

    fun currentKey(monday: Boolean): String = key(System.currentTimeMillis(), monday)

    fun yearOf(millis: Long): Int = local(millis).year

    fun hours(s: Shift, now: Long): Double = ((s.end ?: now) - s.start).coerceAtLeast(0L) / 3_600_000.0

    fun pay(s: Shift, now: Long): Double = hours(s, now) * s.rate

    fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

    fun jobName(state: AppState, s: Shift): String =
        state.jobs.firstOrNull { it.id == s.jobId }?.name ?: s.jobName

    fun shiftsInWeek(state: AppState, weekKey: String): List<Shift> =
        state.shifts.filter { key(it.start, state.weekStartsMonday) == weekKey }.sortedBy { it.start }

    fun buildRecord(state: AppState, weekKey: String, now: Long): WeekRecord {
        val shifts = shiftsInWeek(state, weekKey)
        if (shifts.isEmpty()) {
            state.history.firstOrNull { it.weekStart == weekKey }?.let { return it }
        }
        val jobs = shifts.groupBy { it.jobId }.map { (_, list) ->
            JobWeekTotal(
                jobId = list.first().jobId,
                jobName = jobName(state, list.first()),
                hours = round2(list.sumOf { hours(it, now) }),
                pay = round2(list.sumOf { pay(it, now) }),
            )
        }
        val rows = shifts.map { s ->
            ShiftRow(
                job = jobName(state, s),
                rate = s.rate,
                start = rowFmt.format(local(s.start)),
                end = s.end?.let { e -> rowFmt.format(local(e)) } ?: "in progress",
                hours = round2(hours(s, now)),
                pay = round2(pay(s, now)),
            )
        }
        return WeekRecord(
            weekStart = weekKey,
            weekEnd = LocalDate.parse(weekKey).plusDays(6).toString(),
            totalHours = round2(shifts.sumOf { hours(it, now) }),
            totalPay = round2(shifts.sumOf { pay(it, now) }),
            jobs = jobs,
            shifts = rows,
        )
    }

    /** Every week we know about, newest first (local weeks + synced history + this week). */
    fun allWeeks(state: AppState, now: Long): List<WeekRecord> {
        val keys = state.shifts.map { key(it.start, state.weekStartsMonday) }.toSet() +
            state.history.map { it.weekStart } +
            key(now, state.weekStartsMonday)
        return keys.sortedDescending().map { buildRecord(state, it, now) }
    }

    /** One week as a spreadsheet (opens in Google Sheets from Drive). */
    fun csv(rec: WeekRecord): String = buildString {
        appendLine("Week,${rec.weekStart} to ${rec.weekEnd}")
        appendLine()
        appendLine("Job,Rate,Clock in,Clock out,Hours,Pay")
        rec.shifts.forEach {
            appendLine(listOf(cell(it.job), num(it.rate), it.start, it.end, num(it.hours), num(it.pay)).joinToString(","))
        }
        appendLine()
        appendLine("Job totals,,,,Hours,Pay")
        rec.jobs.forEach { appendLine("${cell(it.jobName)},,,,${num(it.hours)},${num(it.pay)}") }
        appendLine("TOTAL,,,,${num(rec.totalHours)},${num(rec.totalPay)}")
    }

    private fun cell(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    private fun num(v: Double): String = String.format(Locale.US, "%.2f", v)

    // ---- display ----

    fun money(v: Double): String = String.format(Locale.US, "\$%,.2f", v)

    fun plainRate(v: Double): String = String.format(Locale.US, "%.2f", v)

    fun hm(hours: Double): String {
        val m = Math.round(hours * 60)
        return "${m / 60}h ${m % 60}m"
    }

    fun stopwatch(ms: Long): String {
        val t = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%d:%02d:%02d", t / 3600, (t % 3600) / 60, t % 60)
    }

    fun rangeLabel(weekKey: String): String {
        val s = LocalDate.parse(weekKey)
        return "${monthDay.format(s)} – ${monthDay.format(s.plusDays(6))}"
    }

    fun shiftLabel(s: Shift): String {
        val start = local(s.start)
        val end = s.end?.let { shortTime.format(local(it)).lowercase(Locale.US) } ?: "now"
        return "${shortDay.format(start)} ${shortTime.format(start).lowercase(Locale.US)}–$end"
    }

    fun dayTime(millis: Long): String = dayTimeFmt.format(local(millis))

    fun isoNow(): String = OffsetDateTime.now().toString()
}
