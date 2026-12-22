package nl.ejvegt.hawerkplek

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Downloadprogramma bedienen: SABnzbd (API-sleutel) of NZBGet (JSON-RPC met gebruiker/wachtwoord).
 * Adres, sleutel en wachtwoord komen uit de instellingen van de app, nooit uit de code.
 */
class DownloaderApi(
    private val type: () -> String,          // "sab" of "nzbget"
    private val base: () -> String,
    private val key: () -> String,            // SABnzbd: API-sleutel
    private val user: () -> String,           // NZBGet: gebruiker
    private val pass: () -> String,           // NZBGet: wachtwoord
) {
    data class Item(val id: String, val name: String, val pct: Int, val sizeMb: Double, val leftMb: Double, val status: String, val paused: Boolean)
    data class Done(val name: String, val time: Long, val sizeMb: Double, val ok: Boolean)
    data class Status(
        val paused: Boolean, val bytesPerSec: Double, val leftMb: Double, val secondsLeft: Long?,
        val limitPct: Int?, val items: List<Item>, val pausedUntil: Long?,
    )

    fun isNzbget() = type() == "nzbget"
    fun name() = if (isNzbget()) "NZBGet" else "SABnzbd"
    fun configured() = base().isNotBlank() && (if (isNzbget()) user().isNotBlank() else key().isNotBlank())

    private fun root(): String {
        var b = base().trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" }
        val hostPart = b.substringAfter("://").substringBefore('/')
        if (!hostPart.contains(':')) b = b.replaceFirst(hostPart, "$hostPart:${if (isNzbget()) 6789 else 8080}")
        return b
    }

    private fun read(c: HttpURLConnection): String {
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code == 401 || code == 403) throw IOException("inloggegevens kloppen niet")
        if (code !in 200..299) throw IOException("fout $code")
        return text
    }

    // ---------------- SABnzbd ----------------
    private fun sab(mode: String, extra: Map<String, String> = emptyMap()): JSONObject {
        val q = (mapOf("mode" to mode, "output" to "json", "apikey" to key().trim()) + extra)
            .entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
        val c = URL("${root()}/api?$q").openConnection() as HttpURLConnection
        c.connectTimeout = 5_000; c.readTimeout = 10_000
        val o = JSONObject(read(c).ifBlank { "{}" })
        o.optString("error").takeIf { it.isNotEmpty() }?.let { throw IOException(if (it.contains("API Key", true)) "API-sleutel klopt niet" else it) }
        return o
    }

    // ---------------- NZBGet ----------------
    private fun rpc(method: String, params: JSONArray = JSONArray()): Any? {
        val c = URL("${root()}/jsonrpc").openConnection() as HttpURLConnection
        c.connectTimeout = 5_000; c.readTimeout = 10_000
        c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        val auth = Base64.encodeToString("${user().trim()}:${pass()}".toByteArray(), Base64.NO_WRAP)
        c.setRequestProperty("Authorization", "Basic $auth")
        c.outputStream.use { it.write(JSONObject().put("method", method).put("params", params).put("id", 1).toString().toByteArray()) }
        val o = JSONObject(read(c))
        o.optJSONObject("error")?.let { throw IOException(it.optString("message", "fout")) }
        return o.opt("result")
    }

    fun ping(): String = if (isNzbget()) "NZBGet ${rpc("version")}" else "SABnzbd ${sab("version").optString("version")}"

    fun status(): Status {
        if (isNzbget()) {
            val s = rpc("status") as JSONObject
            val groups = rpc("listgroups", JSONArray().put(0)) as? JSONArray ?: JSONArray()
            val items = (0 until groups.length()).map { groups.getJSONObject(it) }.map { g ->
                val size = g.optDouble("FileSizeMB", 0.0); val left = g.optDouble("RemainingSizeMB", 0.0)
                val st = g.optString("Status")
                Item(g.optInt("NZBID").toString(), g.optString("NZBName"), if (size > 0) ((size - left) / size * 100).toInt() else 0,
                    size, left, nzbStatus(st), st.contains("PAUSED"))
            }
            val rate = s.optDouble("DownloadRate", 0.0)
            val left = s.optDouble("RemainingSizeMB", 0.0)
            return Status(s.optBoolean("DownloadPaused"), rate, left,
                if (rate > 0) (left * 1024 * 1024 / rate).toLong() else null,
                null, items, null)
        }
        val q = sab("queue").optJSONObject("queue") ?: JSONObject()
        val slots = q.optJSONArray("slots") ?: JSONArray()
        val items = (0 until slots.length()).map { slots.getJSONObject(it) }.map { s ->
            Item(s.optString("nzo_id"), s.optString("filename"), s.optString("percentage").toIntOrNull() ?: 0,
                s.optString("mb").toDoubleOrNull() ?: 0.0, s.optString("mbleft").toDoubleOrNull() ?: 0.0,
                sabStatus(s.optString("status")), s.optString("status") == "Paused")
        }
        val tl = q.optString("timeleft").split(':').mapNotNull { it.toLongOrNull() }
        val secs = if (tl.size == 3) tl[0] * 3600 + tl[1] * 60 + tl[2] else if (tl.size == 4) tl[0] * 86400 + tl[1] * 3600 + tl[2] * 60 + tl[3] else null
        val limit = q.optString("speedlimit").toIntOrNull()?.takeIf { it in 1..99 }
        val pausedUntil = q.optString("pause_int").split(':').mapNotNull { it.toLongOrNull() }
            .takeIf { it.size == 2 && (it[0] > 0 || it[1] > 0) }?.let { System.currentTimeMillis() + (it[0] * 60 + it[1]) * 1000 }
        return Status(q.optBoolean("paused"), (q.optString("kbpersec").toDoubleOrNull() ?: 0.0) * 1024,
            q.optString("mbleft").toDoubleOrNull() ?: 0.0, secs?.takeIf { it > 0 }, limit, items, pausedUntil)
    }

    private fun sabStatus(s: String) = when (s) {
        "Downloading" -> "downloaden"; "Queued" -> "wachtend"; "Paused" -> "gepauzeerd"; "Fetching" -> "ophalen"
        "Grabbing" -> "ophalen"; "Propagating" -> "wachten op server"; else -> s.lowercase()
    }
    private fun nzbStatus(s: String) = when {
        s.startsWith("DOWNLOADING") -> "downloaden"; s.startsWith("QUEUED") -> "wachtend"; s.contains("PAUSED") -> "gepauzeerd"
        s.startsWith("UNPACKING") -> "uitpakken"; s.startsWith("PP_") || s.startsWith("POST") -> "nabewerken"; else -> s.lowercase()
    }

    fun history(limit: Int = 8): List<Done> {
        if (isNzbget()) {
            val h = rpc("history", JSONArray().put(false)) as? JSONArray ?: JSONArray()
            return (0 until minOf(h.length(), limit)).map { h.getJSONObject(it) }.map {
                Done(it.optString("NZBName"), it.optLong("HistoryTime") * 1000, it.optDouble("FileSizeMB", 0.0), it.optString("Status").startsWith("SUCCESS"))
            }
        }
        val s = sab("history", mapOf("limit" to limit.toString())).optJSONObject("history")?.optJSONArray("slots") ?: JSONArray()
        return (0 until s.length()).map { s.getJSONObject(it) }.map {
            Done(it.optString("name"), it.optLong("completed") * 1000, it.optDouble("bytes", 0.0) / 1048576.0, it.optString("status") == "Completed")
        }
    }

    fun pauseAll() { if (isNzbget()) rpc("pausedownload") else sab("pause") }
    fun resumeAll() { if (isNzbget()) rpc("resumedownload") else sab("resume") }

    /** Pauzeren voor een aantal minuten; daarna gaat het vanzelf verder. */
    fun pauseFor(minutes: Int) {
        if (isNzbget()) { rpc("pausedownload"); rpc("scheduleresume", JSONArray().put(minutes * 60)) }
        else sab("config", mapOf("name" to "set_pause", "value" to minutes.toString()))
    }

    /** Snelheid beperken in procenten van het maximum (null of 100 = geen limiet). NZBGet: in KB/s. */
    fun setLimit(pct: Int?, nzbKbps: Int? = null) {
        if (isNzbget()) rpc("rate", JSONArray().put(nzbKbps ?: 0))
        else sab("config", mapOf("name" to "speedlimit", "value" to (pct ?: 100).toString()))
    }

    fun pauseItem(id: String) { if (isNzbget()) rpc("editqueue", JSONArray().put("GroupPause").put("").put(JSONArray().put(id.toInt()))) else sab("queue", mapOf("name" to "pause", "value" to id)) }
    fun resumeItem(id: String) { if (isNzbget()) rpc("editqueue", JSONArray().put("GroupResume").put("").put(JSONArray().put(id.toInt()))) else sab("queue", mapOf("name" to "resume", "value" to id)) }
    fun deleteItem(id: String) { if (isNzbget()) rpc("editqueue", JSONArray().put("GroupDelete").put("").put(JSONArray().put(id.toInt()))) else sab("queue", mapOf("name" to "delete", "value" to id, "del_files" to "1")) }
}
