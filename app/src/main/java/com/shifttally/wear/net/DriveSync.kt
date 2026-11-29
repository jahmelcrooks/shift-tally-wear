package com.shifttally.wear.net

import com.shifttally.wear.data.Store
import com.shifttally.wear.data.WeekRecord
import com.shifttally.wear.data.Weeks
import com.shifttally.wear.data.YearBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Uploads to Google Drive:
 *
 *   My Drive/Shift Tally/
 *       backup-2026.json        <- every week of 2026 (up to 52/53), rewritten each sync
 *       2026/
 *           week-2026-11-22.csv <- one spreadsheet per week
 *
 * A new year starts a new backup file and folder; old years stay on Drive untouched.
 */
object DriveSync {
    private const val FILES = "https://www.googleapis.com/drive/v3/files"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
    private const val FOLDER_MIME = "application/vnd.google-apps.folder"
    private const val ROOT_NAME = "Shift Tally"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val mutex = Mutex()

    data class Outcome(val weeksUploaded: Int, val error: String? = null)

    /** @param includeCurrentWeek false = only finished weeks (automatic sync); true = "Sync now". */
    suspend fun sync(includeCurrentWeek: Boolean): Outcome = mutex.withLock {
        withContext(Dispatchers.IO) { runSync(includeCurrentWeek) }
    }

    private suspend fun runSync(includeCurrent: Boolean): Outcome {
        val now = System.currentTimeMillis()
        val start = Store.state.value
        if (start.auth == null) return Outcome(0, "Not connected to Google Drive")
        val current = Weeks.currentKey(start.weekStartsMonday)
        val todo = start.dirtyWeeks.filter { includeCurrent || it < current }.sorted()
        if (todo.isEmpty()) {
            Store.prune(now)
            Store.update { it.copy(lastSyncAt = now, lastSyncError = null) }
            return Outcome(0)
        }
        return try {
            val token = GoogleAuth.accessToken()
            val rootId = ensureFolder(token, "root", ROOT_NAME, null)
            val records = todo.map { Weeks.buildRecord(Store.state.value, it, now) }

            for (rec in records) {
                val year = rec.weekStart.take(4)
                val yearFolder = ensureFolder(token, "year:$year", year, rootId)
                upsertFile(
                    token, "week:${rec.weekStart}", "week-${rec.weekStart}.csv", "text/csv",
                    Weeks.csv(rec).toByteArray(), yearFolder,
                )
            }
            records.groupBy { it.weekStart.take(4) }.forEach { (year, recs) ->
                mergeYearBackup(token, year, recs, rootId)
            }

            val done = todo.toSet()
            Store.update { s ->
                s.copy(
                    dirtyWeeks = s.dirtyWeeks - done,
                    history = (s.history.filterNot { it.weekStart in done } + records).sortedBy { it.weekStart },
                    lastSyncAt = now,
                    lastSyncError = null,
                )
            }
            Store.prune(now)
            Outcome(records.size)
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            Store.update { it.copy(lastSyncError = msg) }
            Outcome(0, msg)
        }
    }

    private fun mergeYearBackup(token: String, year: String, recs: List<WeekRecord>, rootId: String) {
        val key = "backup:$year"
        val name = "backup-$year.json"
        val id = knownId(token, key) ?: find(token, name, rootId, null)
        val onDrive: List<WeekRecord> = if (id == null) emptyList() else {
            val r = Http.request("$FILES/$id?alt=media", headers = bearer(token))
            if (r.code == 404) emptyList()
            else {
                check(r, "Download $name")
                // If this fails we stop rather than overwrite the backup with less data.
                json.decodeFromString(YearBackup.serializer(), r.body).weeks
            }
        }
        val localYear = Store.state.value.history.filter { it.weekStart.startsWith("$year-") }
        val merged = (onDrive + localYear + recs).associateBy { it.weekStart }.values.sortedBy { it.weekStart }
        val backup = YearBackup(
            year = year.toInt(),
            updatedAt = Weeks.isoNow(),
            totalHours = Weeks.round2(merged.sumOf { it.totalHours }),
            totalPay = Weeks.round2(merged.sumOf { it.totalPay }),
            weeks = merged,
        )
        upsertFile(
            token, key, name, "application/json",
            json.encodeToString(YearBackup.serializer(), backup).toByteArray(), rootId,
        )
    }

    // ---- Drive REST helpers ----

    private fun bearer(token: String) = mapOf("Authorization" to "Bearer $token")

    private fun check(r: Http.Resp, what: String): Http.Resp {
        if (!r.ok) {
            val msg = runCatching { JSONObject(r.body).getJSONObject("error").getString("message") }
                .getOrDefault(r.body.take(120))
            throw IOException("$what failed (${r.code}): $msg")
        }
        return r
    }

    private fun exists(token: String, id: String): Boolean {
        val r = Http.request("$FILES/$id?fields=id,trashed", headers = bearer(token))
        if (r.code == 404) return false
        check(r, "Drive lookup")
        return !JSONObject(r.body).optBoolean("trashed", false)
    }

    private fun knownId(token: String, key: String): String? =
        Store.state.value.driveIds[key]?.takeIf { exists(token, it) }

    private fun rememberId(key: String, id: String) =
        Store.update { it.copy(driveIds = it.driveIds + (key to id)) }

    private fun find(token: String, name: String, parent: String?, mime: String?): String? {
        val safe = name.replace("\\", "\\\\").replace("'", "\\'")
        val q = buildString {
            append("name = '").append(safe).append("' and trashed = false")
            if (parent != null) append(" and '").append(parent).append("' in parents")
            if (mime != null) append(" and mimeType = '").append(mime).append("'")
        }
        val r = check(
            Http.request("$FILES?q=${Http.enc(q)}&fields=files(id)&pageSize=1&spaces=drive", headers = bearer(token)),
            "Drive search",
        )
        val arr = JSONObject(r.body).optJSONArray("files") ?: return null
        return if (arr.length() > 0) arr.getJSONObject(0).getString("id") else null
    }

    private fun ensureFolder(token: String, key: String, name: String, parent: String?): String {
        knownId(token, key)?.let { return it }
        val id = find(token, name, parent, FOLDER_MIME) ?: run {
            val meta = JSONObject().put("name", name).put("mimeType", FOLDER_MIME)
            if (parent != null) meta.put("parents", JSONArray().put(parent))
            val r = check(
                Http.request("$FILES?fields=id", "POST", bearer(token), meta.toString().toByteArray(), "application/json; charset=UTF-8"),
                "Create folder $name",
            )
            JSONObject(r.body).getString("id")
        }
        rememberId(key, id)
        return id
    }

    private fun upsertFile(token: String, key: String, name: String, mime: String, bytes: ByteArray, parent: String): String {
        val existing = knownId(token, key) ?: find(token, name, parent, null)
        val id = if (existing != null) {
            check(
                Http.request("$UPLOAD/$existing?uploadType=media&fields=id", "PATCH", bearer(token), bytes, mime),
                "Update $name",
            )
            existing
        } else {
            val boundary = "shifttally" + System.nanoTime()
            val meta = JSONObject().put("name", name).put("mimeType", mime).put("parents", JSONArray().put(parent))
            val out = ByteArrayOutputStream()
            out.write("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n".toByteArray())
            out.write("--$boundary\r\nContent-Type: $mime\r\n\r\n".toByteArray())
            out.write(bytes)
            out.write("\r\n--$boundary--\r\n".toByteArray())
            val r = check(
                Http.request("$UPLOAD?uploadType=multipart&fields=id", "POST", bearer(token), out.toByteArray(), "multipart/related; boundary=$boundary"),
                "Upload $name",
            )
            JSONObject(r.body).getString("id")
        }
        rememberId(key, id)
        return id
    }
}
