package nl.ejvegt.hawerkplek

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Films en series opzoeken via TMDB (themoviedb.org): hoes, beschrijving en waar het te zien is. */
class TmdbApi(private val key: () -> String) {

    class Title(
        val id: Int, val type: String, val name: String, val year: String,
        val overview: String, val poster: String?, val rating: Double,
        val lang: String = "",
    )

    class Provider(val name: String, val logo: String?, val kind: String)
    class Season(val number: Int, val name: String, val episodes: Int)
    class Episode(val number: Int, val name: String, val overview: String, val air: String, val still: String?, val runtime: Int)

    companion object {
        const val IMG = "https://image.tmdb.org/t/p/"
    }

    private fun get(path: String): JSONObject {
        val k = key().trim()
        if (k.isEmpty()) throw IOException("Geen TMDB-sleutel ingesteld")
        // Lange sleutel = "API Read Access Token" (Bearer), korte = v3 api_key
        val bearer = k.length > 40
        val sep = if ('?' in path) '&' else '?'
        val url = "https://api.themoviedb.org/3$path" + if (bearer) "" else "${sep}api_key=$k"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 12_000
        conn.setRequestProperty("Accept", "application/json")
        if (bearer) conn.setRequestProperty("Authorization", "Bearer $k")
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code == 401) throw IOException("TMDB-sleutel klopt niet")
        if (code !in 200..299) throw IOException("TMDB gaf fout $code")
        return JSONObject(text)
    }

    private fun titles(o: JSONObject): List<Title> {
        val arr = o.optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val r = arr.getJSONObject(i)
            val type = r.optString("media_type").ifEmpty { if (r.has("title")) "movie" else "tv" }
            if (type != "movie" && type != "tv") return@mapNotNull null
            Title(
                r.optInt("id"), type,
                r.optString(if (type == "movie") "title" else "name"),
                r.optString(if (type == "movie") "release_date" else "first_air_date").take(4),
                r.optString("overview"),
                r.optString("poster_path").takeIf { it.startsWith("/") }?.let { "${IMG}w185$it" },
                r.optDouble("vote_average", 0.0),
                r.optString("original_language"),
            )
        }
    }

    fun search(q: String): List<Title> =
        titles(get("/search/multi?language=nl-NL&region=NL&include_adult=false&query=" + URLEncoder.encode(q, "UTF-8")))

    fun trending(): List<Title> = titles(get("/trending/all/week?language=nl-NL"))

    /** Populair bij één dienst in Nederland (abonnement), films of series. */
    fun discover(type: String, providers: String, page: Int = 1): List<Title> = titles(get(
        "/discover/$type?language=nl-NL&watch_region=NL&with_watch_providers=" + URLEncoder.encode(providers, "UTF-8") +
            "&with_watch_monetization_types=flatrate%7Cads&sort_by=popularity.desc&vote_count.gte=20&page=$page"
    )).map { Title(it.id, type, it.name, it.year, it.overview, it.poster, it.rating, it.lang) }

    /** De hele catalogus van een dienst in NL, per pagina (20 titels): sorteren en op genre filteren. Geeft ook het aantal pagina's. */
    fun browse(type: String, providers: String, sort: String, genre: Int, page: Int): Pair<List<Title>, Int> {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val dateField = if (type == "movie") "primary_release_date" else "first_air_date"
        val order = when (sort) {
            "new" -> "$dateField.desc&$dateField.lte=$today&vote_count.gte=3"
            "top" -> "vote_average.desc&vote_count.gte=300"
            else -> "popularity.desc"
        }
        val o = get("/discover/$type?language=nl-NL&watch_region=NL&with_watch_providers=" + URLEncoder.encode(providers, "UTF-8") +
            "&with_watch_monetization_types=flatrate%7Cads&include_adult=false&sort_by=$order" +
            (if (genre > 0) "&with_genres=$genre" else "") + "&page=$page")
        return titles(o).map { Title(it.id, type, it.name, it.year, it.overview, it.poster, it.rating, it.lang) } to o.optInt("total_pages", 1)
    }

    class Person(val name: String, val role: String, val photo: String?)

    /** TMDB-nummer van een serie via het TVDB-nummer. */
    fun findByTvdb(tvdb: Int): Int? = get("/find/$tvdb?external_source=tvdb_id").optJSONArray("tv_results")
        ?.optJSONObject(0)?.optInt("id")?.takeIf { it > 0 }

    /** Belangrijkste acteurs (max. 12). */
    fun cast(type: String, id: Int): List<Person> {
        val o = get(if (type == "tv") "/tv/$id/aggregate_credits" else "/movie/$id/credits")
        val arr = o.optJSONArray("cast") ?: return emptyList()
        return (0 until minOf(arr.length(), 12)).map { arr.getJSONObject(it) }.map { c ->
            val role = c.optString("character").ifEmpty { c.optJSONArray("roles")?.optJSONObject(0)?.optString("character").orEmpty() }
            Person(c.optString("name"), role, c.optString("profile_path").takeIf { it.startsWith("/") }?.let { "${IMG}w185$it" })
        }
    }

    /** TVDB-nummer van een serie (Sonarr werkt daarmee). */
    fun tvdbId(id: Int): Int? = get("/tv/$id/external_ids").optInt("tvdb_id").takeIf { it > 0 }

    /** Seizoenen van een serie (specials achteraan). */
    fun seasons(id: Int): List<Season> {
        val arr = get("/tv/$id?language=nl-NL").optJSONArray("seasons") ?: return emptyList()
        return (0 until arr.length()).map { arr.getJSONObject(it) }
            .map { Season(it.optInt("season_number"), it.optString("name"), it.optInt("episode_count")) }
            .filter { it.episodes > 0 }
            .sortedBy { if (it.number == 0) 9_999 else it.number }
    }

    /** Afleveringen van één seizoen; lege Nederlandse tekst valt terug op Engels. */
    fun episodes(id: Int, season: Int): List<Episode> {
        fun load(lang: String) = get("/tv/$id/season/$season?language=$lang").optJSONArray("episodes")
        val nl = load("nl-NL") ?: return emptyList()
        val en = if ((0 until nl.length()).any { nl.getJSONObject(it).optString("overview").isEmpty() }) runCatching { load("en-US") }.getOrNull() else null
        return (0 until nl.length()).map { i ->
            val e = nl.getJSONObject(i)
            val alt = en?.optJSONObject(i)
            Episode(
                e.optInt("episode_number"),
                e.optString("name").ifEmpty { alt?.optString("name").orEmpty() },
                e.optString("overview").ifEmpty { alt?.optString("overview").orEmpty() },
                e.optString("air_date"),
                e.optString("still_path").takeIf { it.startsWith("/") }?.let { "${IMG}w300$it" },
                e.optInt("runtime"),
            )
        }
    }

    /** Aanbieder-id's (abonnement/gratis) van een titel in Nederland. */
    fun providerIds(t: Title): Set<Int> {
        val nl = get("/${t.type}/${t.id}/watch/providers").optJSONObject("results")?.optJSONObject("NL") ?: return emptySet()
        val out = HashSet<Int>()
        for (key in listOf("flatrate", "ads", "free")) {
            val arr = nl.optJSONArray(key) ?: continue
            for (i in 0 until arr.length()) out.add(arr.getJSONObject(i).optInt("provider_id"))
        }
        return out
    }

    /**
     * ID's bij de streamingdiensten zelf (Netflix, Prime Video, Videoland) via Wikidata,
     * gekoppeld op het TMDB-nummer. Geeft bijv. {"netflix": "80057281"}; leeg als onbekend.
     */
    fun serviceIds(t: Title): Map<String, String> {
        val prop = if (t.type == "tv") "P4983" else "P4947"
        val q = """SELECT ?l ?v WHERE { ?i wdt:$prop "${t.id}" . ?i ?p ?v . ?pr wikibase:directClaim ?p ; rdfs:label ?l .
            FILTER(LANG(?l) = "en") FILTER(REGEX(?l, "Netflix|Prime Video|Videoland", "i")) } LIMIT 20"""
        val conn = URL("https://query.wikidata.org/sparql?format=json&query=" + URLEncoder.encode(q, "UTF-8"))
            .openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 12_000
        conn.setRequestProperty("Accept", "application/sparql-results+json")
        conn.setRequestProperty("User-Agent", "Thuisbasis/2 (prive Android-app)")
        if (conn.responseCode !in 200..299) return emptyMap()
        val rows = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            .optJSONObject("results")?.optJSONArray("bindings") ?: return emptyMap()
        val out = HashMap<String, String>()
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val label = r.optJSONObject("l")?.optString("value")?.lowercase().orEmpty()
            val v = r.optJSONObject("v")?.optString("value").orEmpty()
            if (v.isEmpty() || v.startsWith("http")) continue
            val key = when {
                "netflix" in label -> "netflix"
                "prime video" in label -> "prime"
                "videoland" in label -> "videoland"
                else -> continue
            }
            out.putIfAbsent(key, v)
        }
        return out
    }

    /** Waar is het in Nederland te zien: abonnement, gratis (met reclame), huren of kopen. */
    fun providers(t: Title): List<Provider> {
        val nl = get("/${t.type}/${t.id}/watch/providers").optJSONObject("results")?.optJSONObject("NL") ?: return emptyList()
        val out = ArrayList<Provider>()
        for ((key, kind) in listOf("flatrate" to "abonnement", "free" to "gratis", "ads" to "gratis", "rent" to "huren", "buy" to "kopen")) {
            val arr = nl.optJSONArray(key) ?: continue
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                val name = p.optString("provider_name")
                if (out.none { it.name == name }) {
                    out.add(Provider(name, p.optString("logo_path").takeIf { it.startsWith("/") }?.let { "${IMG}w92$it" }, kind))
                }
            }
        }
        return out
    }
}
