package nl.ejvegt.hawerkplek

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread

/**
 * Reis volgen: controleert elke 90 s de ritten van een gevolgde reis (trein via NS, bus/tram/metro via OVapi)
 * en meldt vertraging, uitval en spoorwijzigingen bij je opstaphaltes. Stopt vanzelf na aankomst.
 */
class OvFollowService : Service() {

    companion object {
        private const val PREFS = "ha_settings"
        const val KEY = "ov_follow"
        private const val CH_FOLLOW = "ov_follow"
        private const val CH_ALERT = "ov_alert"
        private const val ID_FOLLOW = 7401
        private const val ACTION_STOP = "nl.ejvegt.hawerkplek.OV_FOLLOW_STOP"

        fun start(c: Context, trip: JSONObject) {
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, trip.toString()).apply()
            runCatching {
                val i = Intent(c, OvFollowService::class.java)
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
            }
        }
        fun stop(c: Context) {
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
            c.stopService(Intent(c, OvFollowService::class.java))
        }
        fun active(c: Context): JSONObject? = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?.takeIf { it.optLong("end") > System.currentTimeMillis() }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val last = HashMap<Int, String>()    // per stap: laatst gemelde toestand
    private var first = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stop(this); stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_FOLLOW, "Reis volgen", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Reiswijzigingen", NotificationManager.IMPORTANCE_HIGH))
        val trip = active(this) ?: run { stopSelf(); return START_NOT_STICKY }
        val n = ongoing(trip.optString("title"), "Reis wordt gevolgd")
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID_FOLLOW, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID_FOLLOW, n)
        last.clear(); first = true
        handler.removeCallbacksAndMessages(null)
        handler.post(tick)
        return START_STICKY
    }

    override fun onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy() }

    private val tick = object : Runnable {
        override fun run() {
            val trip = active(this@OvFollowService) ?: run { stop(this@OvFollowService); stopSelf(); return }
            thread { check(trip) }
            handler.postDelayed(this, 90_000)
        }
    }

    private fun prefs() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun get(url: String, ns: Boolean): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 20_000
        if (ns) c.setRequestProperty("Ocp-Apim-Subscription-Key", prefs().getString("ns_key", "")!!.trim())
        c.setRequestProperty("User-Agent", "Thuisbasis (prive)")
        if (c.responseCode !in 200..299) throw java.io.IOException("fout ${c.responseCode}")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    private fun nsT(x: String?): LocalDateTime? = runCatching {
        OffsetDateTime.parse(x!!, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ")).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
    }.getOrNull()

    private class LegState(val planned: LocalDateTime?, val expected: LocalDateTime?, val cancelled: Boolean, val track: String, val plannedTrack: String)

    /** Toestand bij de opstaphalte van één stap. */
    private fun legState(l: JSONObject): LegState? {
        val stop = l.optString("stop")
        fun same(a: String) = a.equals(stop, true) || a.replace(Regex("^Station "), "").equals(stop.replace(Regex("^Station "), ""), true)
        return if (l.optString("kind") == "ns") {
            val stops = JSONObject(get("https://gateway.apiportal.ns.nl/reisinformatie-api/api/v2/journey?train=${l.optString("key")}", true))
                .optJSONObject("payload")?.optJSONArray("stops") ?: return null
            val st = (0 until stops.length()).map { stops.getJSONObject(it) }.firstOrNull { same(it.optJSONObject("stop")?.optString("name") ?: "") } ?: return null
            val d = st.optJSONArray("departures")?.optJSONObject(0) ?: return null
            LegState(nsT(d.optString("plannedTime")), nsT(d.optString("actualTime")) ?: nsT(d.optString("plannedTime")), d.optBoolean("cancelled"),
                d.optString("actualTrack").ifEmpty { d.optString("plannedTrack") }, d.optString("plannedTrack"))
        } else {
            val key = l.optString("key")
            val o = JSONObject(get("http://v0.ovapi.nl/journey/" + android.net.Uri.encode(key), false))
            val j = o.optJSONObject(key) ?: o.keys().asSequence().firstOrNull()?.let { o.optJSONObject(it) } ?: return null
            val st = j.optJSONObject("Stops") ?: return null
            val x = st.keys().asSequence().mapNotNull { st.optJSONObject(it) }.firstOrNull { same(it.optString("TimingPointName")) } ?: return null
            fun t(s: String) = runCatching { LocalDateTime.parse(s) }.getOrNull()
            LegState(t(x.optString("TargetDepartureTime")), t(x.optString("ExpectedDepartureTime")) ?: t(x.optString("TargetDepartureTime")),
                x.optString("TripStopStatus") == "CANCEL", "", "")
        }
    }

    private fun check(trip: JSONObject) {
        val legs = trip.optJSONArray("legs") ?: JSONArray()
        val summary = ArrayList<String>()
        for (i in 0 until legs.length()) {
            val l = legs.getJSONObject(i)
            val s = runCatching { legState(l) }.getOrNull() ?: continue
            val delay = if (s.planned != null && s.expected != null) Duration.between(s.planned, s.expected).toMinutes() else 0L
            val trackChanged = s.track.isNotEmpty() && s.plannedTrack.isNotEmpty() && s.track != s.plannedTrack
            val state = "${s.cancelled}|${delay / 2}|${s.track}"
            val name = l.optString("line")
            val at = l.optString("stop")
            val msg = when {
                s.cancelled -> "$name vanaf $at vervalt"
                trackChanged -> "$name vertrekt nu van spoor ${s.track}" + (if (delay > 0) " (+$delay min)" else "")
                delay >= 2 -> "$name vanaf $at heeft $delay min vertraging"
                else -> null
            }
            if (msg != null) summary.add(msg)
            val prev = last[i]
            last[i] = state
            // Melden bij een wijziging (eerste keer alleen als er al iets is)
            if ((prev == null && msg != null) || (prev != null && prev != state)) {
                alert(1000 + i, trip.optString("title"), msg ?: "$name vanaf $at rijdt weer volgens plan")
            }
        }
        first = false
        getSystemService(NotificationManager::class.java).notify(ID_FOLLOW,
            ongoing(trip.optString("title"), if (summary.isEmpty()) "Alles op tijd" else summary.joinToString(" · ")))
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)

    private fun ongoing(title: String, text: String): Notification {
        val stopPi = PendingIntent.getService(this, 1, Intent(this, OvFollowService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CH_FOLLOW)
            .setSmallIcon(R.drawable.ic_ov)
            .setContentTitle("Reis volgen: $title")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setContentIntent(openApp())
            .addAction(Notification.Action.Builder(null, "Stoppen", stopPi).build())
            .build()
    }

    private fun alert(id: Int, title: String, text: String) {
        getSystemService(NotificationManager::class.java).notify(id, Notification.Builder(this, CH_ALERT)
            .setSmallIcon(R.drawable.ic_ov)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build())
    }
}
