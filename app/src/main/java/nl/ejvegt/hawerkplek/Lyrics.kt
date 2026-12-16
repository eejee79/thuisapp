package nl.ejvegt.hawerkplek

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/** Songteksten van LRCLIB (gratis, vaak met tijden per regel). */
object LyricsApi {
    class Lyrics(val lines: List<Pair<Double, String>>, val plain: String?)

    private val cache = ConcurrentHashMap<String, java.util.Optional<Lyrics>>()
    private class NotFound : java.io.IOException("niet gevonden")
    /** Laatste zoekopdracht en wat er misging, om te tonen als er niets gevonden is. */
    @Volatile var lastInfo: String = ""

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6_000
        c.readTimeout = 10_000
        c.setRequestProperty("User-Agent", "Thuisbasis (prive app)")
        if (c.responseCode == 404) throw NotFound()
        if (c.responseCode !in 200..299) throw java.io.IOException("lrclib ${c.responseCode}")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    private fun parse(o: JSONObject): Lyrics? {
        val synced = o.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
        val plain = o.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        val lines = synced?.lines()?.mapNotNull { l ->
            val m = Regex("""^\[(\d+):(\d+(?:\.\d+)?)]\s?(.*)$""").find(l.trim()) ?: return@mapNotNull null
            (m.groupValues[1].toInt() * 60 + m.groupValues[2].toDouble()) to m.groupValues[3]
        }.orEmpty()
        if (lines.isEmpty() && plain == null) return null
        return Lyrics(lines, plain)
    }

    /** Tekst uit een .lrc-bestand of een tag: met [mm:ss.xx]-tijden = meelopend, anders gewone tekst. */
    fun parseLrc(text: String): Lyrics? {
        val clean = text.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (clean.isEmpty()) return null
        val stamp = Regex("""\[(\d+):(\d+(?:[.:]\d+)?)]""")
        val lines = ArrayList<Pair<Double, String>>()
        val plain = StringBuilder()
        for (raw in clean.lines()) {
            val l = raw.trim()
            if (Regex("""^\[[a-zA-Z]+:.*]$""").matches(l)) continue   // [ar:...], [ti:...], [length:...]
            val stamps = stamp.findAll(l).toList()
            val textPart = l.replace(stamp, "").trim()
            if (stamps.isNotEmpty() && l.startsWith("[")) {
                stamps.forEach { m -> lines.add((m.groupValues[1].toInt() * 60 + m.groupValues[2].replace(':', '.').toDouble()) to textPart) }
            }
            plain.append(textPart).append('\n')
        }
        lines.sortBy { it.first }
        val p = plain.toString().trim().ifEmpty { null }
        if (lines.isEmpty() && p == null) return null
        return Lyrics(lines, p)
    }

    /**
     * Songtekst die in het muziekbestand zelf zit, uit het begin van het bestand:
     * MP3 (ID3v2 USLT), FLAC/OGG (Vorbis-tag LYRICS/UNSYNCEDLYRICS) en M4A (©lyr).
     */
    fun embedded(b: ByteArray): String? = runCatching { id3(b) ?: vorbis(b) ?: mp4(b) }.getOrNull()?.trim()?.ifEmpty { null }

    private fun id3(b: ByteArray): String? {
        if (b.size < 10 || b[0] != 'I'.code.toByte() || b[1] != 'D'.code.toByte() || b[2] != '3'.code.toByte()) return null
        val ver = b[3].toInt()
        fun syncsafe(i: Int) = ((b[i].toInt() and 0x7F) shl 21) or ((b[i + 1].toInt() and 0x7F) shl 14) or ((b[i + 2].toInt() and 0x7F) shl 7) or (b[i + 3].toInt() and 0x7F)
        fun be(i: Int) = ((b[i].toInt() and 0xFF) shl 24) or ((b[i + 1].toInt() and 0xFF) shl 16) or ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
        val end = minOf(b.size, 10 + syncsafe(6))
        var p = 10
        if ((b[5].toInt() and 0x40) != 0 && ver >= 3) p += if (ver == 4) syncsafe(10) else be(10) + 4   // extended header
        while (p + 10 <= end) {
            val id = String(b, p, 4, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') break
            val size = if (ver == 4) syncsafe(p + 4) else be(p + 4)
            if (size <= 0 || p + 10 + size > end) break
            if (id == "USLT") {
                val f = b.copyOfRange(p + 10, p + 10 + size)
                val enc = f[0].toInt()
                // encoding(1) + taal(3) + beschrijving (eindigt op 0 of 00 00) + tekst
                var i = 4
                if (enc == 1 || enc == 2) { while (i + 1 < f.size && !(f[i].toInt() == 0 && f[i + 1].toInt() == 0)) i += 2; i += 2 }
                else { while (i < f.size && f[i].toInt() != 0) i++; i++ }
                val cs = when (enc) { 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; else -> Charsets.ISO_8859_1 }
                if (i < f.size) return String(f, i, f.size - i, cs).trimEnd('\u0000')
            }
            p += 10 + size
        }
        return null
    }

    private fun vorbis(b: ByteArray): String? {
        // Zoek "LYRICS=" (of UNSYNCEDLYRICS=) als Vorbis-commentaar: 4 bytes lengte (little endian) ervoor
        val s = String(b, Charsets.ISO_8859_1)
        for (key in listOf("LYRICS=", "UNSYNCEDLYRICS=", "SYNCEDLYRICS=", "lyrics=", "Lyrics=", "unsyncedlyrics=")) {
            var i = s.indexOf(key)
            while (i >= 4) {
                val len = (b[i - 4].toInt() and 0xFF) or ((b[i - 3].toInt() and 0xFF) shl 8) or ((b[i - 2].toInt() and 0xFF) shl 16) or ((b[i - 1].toInt() and 0xFF) shl 24)
                if (len > key.length && i + len <= b.size) return String(b, i + key.length, len - key.length, Charsets.UTF_8)
                i = s.indexOf(key, i + 1)
            }
        }
        return null
    }

    private fun mp4(b: ByteArray): String? {
        val s = String(b, Charsets.ISO_8859_1)
        val i = s.indexOf("\u00A9lyr")
        if (i < 0) return null
        val d = s.indexOf("data", i)
        if (d < 4 || d > i + 16) return null
        val len = ((b[d - 4].toInt() and 0xFF) shl 24) or ((b[d - 3].toInt() and 0xFF) shl 16) or ((b[d - 2].toInt() and 0xFF) shl 8) or (b[d - 1].toInt() and 0xFF)
        val start = d + 12
        val n = len - 16
        if (n <= 0 || start + n > b.size) return null
        return String(b, start, n, Charsets.UTF_8)
    }

    /** Zoekt de tekst; null = niets gevonden. Blokkeert (aanroepen in een achtergrondthread). */
    /**
     * Tekst naar gewone letters: sommige (scene)releases gebruiken in de tags letters die op Latijnse
     * lijken maar het niet zijn (brede of "wiskundige" letters, Cyrillisch/Grieks), of rare spaties.
     */
    fun plainText(s: String): String {
        val n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC)
        val map = mapOf(
            'А' to 'A', 'В' to 'B', 'Е' to 'E', 'К' to 'K', 'М' to 'M', 'Н' to 'H', 'О' to 'O', 'Р' to 'P', 'С' to 'C', 'Т' to 'T', 'Х' to 'X',
            'а' to 'a', 'е' to 'e', 'о' to 'o', 'р' to 'p', 'с' to 'c', 'у' to 'y', 'х' to 'x', 'і' to 'i', 'І' to 'I', 'ј' to 'j', 'ѕ' to 's',
            'Α' to 'A', 'Β' to 'B', 'Ε' to 'E', 'Ζ' to 'Z', 'Η' to 'H', 'Ι' to 'I', 'Κ' to 'K', 'Μ' to 'M', 'Ν' to 'N', 'Ο' to 'O', 'Ρ' to 'P',
            'Τ' to 'T', 'Υ' to 'Y', 'Χ' to 'X', 'ο' to 'o', 'ι' to 'i', 'κ' to 'k', 'ν' to 'v',
        )
        return n.map { c -> map[c] ?: if (Character.isSpaceChar(c)) ' ' else c }
            .filter { Character.getType(it) != Character.FORMAT.toInt() && Character.getType(it) != Character.NON_SPACING_MARK.toInt() || it.isLetterOrDigit() }
            .joinToString("").replace(Regex("""\s+"""), " ").trim()
    }

    fun find(artist0: String, title0: String, album0: String?, durationSec: Double?): Lyrics? {
        val artist = plainText(artist0)
        val title = plainText(title0)
        val album = album0?.let { plainText(it) }?.ifEmpty { null }
        // Spotify-stijl opschonen: "Song - Remastered 2011", "Song (feat. X)", "A, B" of "A & B" als artiest
        val clean = title
            .replace(Regex("""\s+-\s+.*\b(remaster(ed)?|live|version|mix|edit|mono|stereo|radio|single|acoustic|demo|bonus)\b.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*[(\[].*?(feat\.?|ft\.|with |remaster|live|version|mix|edit).*?[)\]]""", RegexOption.IGNORE_CASE), "")
            .trim()
        val mainArtist = artist.split(Regex(""",|&| feat\.? | ft\. | x | and """, RegexOption.IGNORE_CASE)).first().trim().ifEmpty { artist }
        val key = "${mainArtist.lowercase()}|${clean.lowercase()}"
        cache[key]?.let { lastInfo = "gezocht op: $mainArtist – $clean"; return if (it.isPresent) it.get() else null }
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        var netError = false
        var errMsg: String? = null
        fun <T> tryNet(f: () -> T?): T? = try { f() } catch (e: NotFound) { null } catch (e: Exception) { netError = true; errMsg = e.message ?: e.javaClass.simpleName; null }
        fun search(url: String): Lyrics? = tryNet {
            val arr = JSONArray(get(url))
            val list = (0 until arr.length()).map { arr.getJSONObject(it) }
            // Liefst een treffer met tijden per regel en ongeveer dezelfde duur
            fun synced(o: JSONObject) = o.optString("syncedLyrics").let { it.isNotBlank() && it != "null" }
            fun durOk(o: JSONObject) = durationSec == null || durationSec <= 0 || kotlin.math.abs(o.optDouble("duration", 0.0) - durationSec) < 4
            (list.firstOrNull { synced(it) && durOk(it) } ?: list.firstOrNull { synced(it) } ?: list.firstOrNull())?.let { parse(it) }
        }
        val r = tryNet {
            var url = "https://lrclib.net/api/get?artist_name=${enc(mainArtist)}&track_name=${enc(clean)}"
            if (album != null) url += "&album_name=${enc(album)}"
            if (durationSec != null && durationSec > 0) url += "&duration=${durationSec.toInt()}"
            parse(JSONObject(get(url)))
        }
            ?: search("https://lrclib.net/api/search?artist_name=${enc(mainArtist)}&track_name=${enc(clean)}")
            ?: search("https://lrclib.net/api/search?q=${enc("$mainArtist $clean")}")
            // Laatste poging: alleen op titel, en dan een treffer met (bijna) dezelfde duur en een gelijkende artiest
            ?: tryNet {
                fun key(x: String) = x.lowercase().replace(Regex("[^a-z0-9]"), "")
                val arr = JSONArray(get("https://lrclib.net/api/search?track_name=${enc(clean)}"))
                val list = (0 until arr.length()).map { arr.getJSONObject(it) }
                val a = key(mainArtist)
                list.firstOrNull { o ->
                    val oa = key(o.optString("artistName"))
                    (a.isNotEmpty() && (oa.contains(a) || a.contains(oa))) &&
                        (durationSec == null || durationSec <= 0 || kotlin.math.abs(o.optDouble("duration", 0.0) - durationSec) < 3)
                }?.let { parse(it) }
            }
        // Alleen onthouden als LRCLIB echt antwoordde (bij een netwerkfout later opnieuw proberen)
        if (r != null || !netError) cache[key] = java.util.Optional.ofNullable(r)
        lastInfo = if (netError && r == null) "LRCLIB niet bereikbaar ($errMsg)" else "gezocht op: $mainArtist – $clean"
        return r
    }
}

/**
 * Rollende songtekst: vorige, huidige (groot) en volgende regel, meelopend met de afspeeltijd.
 * Zonder tijden per regel: een tik toont de hele tekst.
 */
class LyricsBar(ctx: Context, private val accent: Int, private val onShowAll: (String) -> Unit) : LinearLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val prev = line(13f, 0xFF8A8A8A.toInt(), false)
    private val cur = line(17f, Color.WHITE, true)
    private val next = line(13f, 0xFF8A8A8A.toInt(), false)
    private var lyrics: LyricsApi.Lyrics? = null
    private var key = ""
    private var shownIdx = -2

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, (6 * d).toInt(), 0, (6 * d).toInt())
        addView(prev); addView(cur); addView(next)
        visibility = GONE
        isClickable = true
        setOnClickListener {
            val l = lyrics ?: return@setOnClickListener
            onShowAll(l.plain ?: l.lines.joinToString("\n") { it.second })
        }
    }

    private fun line(size: Float, color: Int, bold: Boolean) = TextView(context).apply {
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        maxLines = 2
        setPadding((8 * d).toInt(), (2 * d).toInt(), (8 * d).toInt(), (2 * d).toInt())
    }

    /** Nieuw nummer: tekst opzoeken (alleen als het een ander nummer is). */
    fun load(artist: String?, title: String?, album: String?, duration: Double?) {
        if (artist.isNullOrBlank() || title.isNullOrBlank()) { key = ""; lyrics = null; visibility = GONE; return }
        loadWith("$artist|$title") { LyricsApi.find(artist, title, album, duration) }
    }

    /** Nieuw nummer met een eigen zoekfunctie (bijv. .lrc of tekst in het bestand). [k] = welk nummer. */
    private var retryAt = 0L
    fun loadWith(k: String, finder: () -> LyricsApi.Lyrics?) {
        if (k == key && (lyrics != null || System.currentTimeMillis() < retryAt)) return
        key = k
        retryAt = Long.MAX_VALUE   // bezig met zoeken
        lyrics = null
        visibility = GONE
        shownIdx = -2
        thread {
            val l = runCatching { finder() }.getOrNull()
            post {
                if (key != k) return@post
                lyrics = l
                if (l == null) {
                    retryAt = System.currentTimeMillis() + 30_000
                    visibility = VISIBLE
                    prev.text = ""; next.text = ""
                    cur.text = "Geen songtekst gevonden"
                    cur.setTextColor(0xFF8A8A8A.toInt())
                    next.text = LyricsApi.lastInfo
                    return@post
                }
                visibility = VISIBLE
                if (l.lines.isEmpty()) {
                    prev.text = ""; next.text = ""
                    cur.text = "Songtekst"
                    cur.setTextColor(accent)
                    next.text = "tik om te lezen"
                }
            }
        }
    }

    /** Afspeeltijd in seconden: de juiste regel tonen. */
    fun update(pos: Double) {
        val l = lyrics ?: return
        if (l.lines.isEmpty()) return
        val idx = l.lines.indexOfLast { it.first <= pos + 0.3 }
        if (idx == shownIdx) return
        shownIdx = idx
        fun t(i: Int) = l.lines.getOrNull(i)?.second?.ifBlank { "♪" } ?: ""
        prev.text = t(idx - 1)
        cur.text = if (idx < 0) "♪" else t(idx)
        cur.setTextColor(accent)
        next.text = t(idx + 1)
    }
}
