package com.shifttally.wear.net

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Tiny blocking HTTP helper (call from Dispatchers.IO). No extra libraries needed. */
object Http {
    const val FORM = "application/x-www-form-urlencoded"

    class Resp(val code: Int, val body: String) {
        val ok: Boolean get() = code in 200..299
    }

    fun request(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        contentType: String? = null,
    ): Resp {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            // HttpURLConnection can't send PATCH; Google APIs accept this override instead.
            if (method == "PATCH") {
                c.requestMethod = "POST"
                c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
            } else {
                c.requestMethod = method
            }
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                if (contentType != null) c.setRequestProperty("Content-Type", contentType)
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return Resp(code, text)
        } finally {
            c.disconnect()
        }
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun form(fields: Map<String, String>): ByteArray =
        fields.entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }.toByteArray()
}
