package nl.ejvegt.hawerkplek

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.IBinder
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Meldingen bij camera-detecties, rechtstreeks in Thuisbasis (zonder pushdienst van Google):
 * houdt een websocket naar Home Assistant open en luistert naar de Frigate-gebeurtenissen (MQTT "frigate/events").
 * Draait als voorgronddienst met een stille, vaste melding, zodat Android hem niet stopt.
 */
class CameraAlertService : Service() {

    companion object {
        private const val PREFS = "ha_settings"
        const val KEY_ON = "cam_alerts_on"
        const val KEY_LABELS = "cam_alert_labels"      // Frigate-labels, bijv. person,car,dog
        const val KEY_CAMS = "cam_alert_cams"          // Frigate-cameranamen; leeg = alle behalve DEFAULT_MUTED, "*" = alle
        /** Camera's die standaard geen meldingen geven (alleen opnemen). */
        val DEFAULT_MUTED = setOf("voordeur")
        const val KEY_CID = "cam_alert_cid"            // Frigate-instantie in HA (voor de foto)
        private const val CH_WATCH = "camera_watch"
        private const val CH_ALERT = "camera_alert"
        private const val ID_WATCH = 7301

        fun enabled(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, false)

        fun start(c: Context) {
            if (!enabled(c)) return
            runCatching {
                val i = Intent(c, CameraAlertService::class.java)
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
            }
        }

        fun stop(c: Context) { c.stopService(Intent(c, CameraAlertService::class.java)) }

        fun channels(c: Context) {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_WATCH, "Camera's bewaken", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Vaste, stille melding zolang Thuisbasis op je camera's let"; setShowBadge(false)
            })
            nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Camera-detecties", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Melding met foto als een camera iets ziet"
            })
        }

        fun labelNl(l: String) = when (l) {
            "person" -> "👤 Persoon"; "car" -> "🚗 Auto"; "motorcycle" -> "🏍 Motor"; "bicycle" -> "🚲 Fiets"
            "dog" -> "🐕 Hond"; "cat" -> "🐈 Kat"; "bird" -> "🐦 Vogel"; "package" -> "📦 Pakket"
            else -> l.replaceFirstChar { it.uppercase() }
        }
    }

    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(30, TimeUnit.SECONDS).build()
    @Volatile private var running = false
    @Volatile private var socket: WebSocket? = null
    private val notified = LinkedHashSet<String>()
    private val lastPerCam = HashMap<String, Long>()

    private fun prefs() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun setting(k: String, builtIn: String) = prefs().getString(k, "")!!.trim().ifEmpty { builtIn.trim() }.trimEnd('/')

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        channels(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .setData(Uri.parse("thuisbasis://camera/")), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CH_WATCH)
            .setSmallIcon(R.drawable.ic_notify_watch)
            .setContentTitle("Thuisbasis let op je camera's")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID_WATCH, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID_WATCH, n)
        if (!enabled(this)) { stopSelf(); return START_NOT_STICKY }
        if (!running) { running = true; thread(name = "camera-alerts") { loop() } }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        runCatching { socket?.close(1000, null) }
        super.onDestroy()
    }

    /** Eerst het thuisadres, anders het adres van buitenaf. */
    private fun pickBase(): String? {
        val local = setting("url_local", BuildConfig.HA_URL_LOCAL)
        val remote = setting("url", BuildConfig.HA_URL)
        for (b in listOf(local, remote).filter { it.isNotEmpty() }) {
            val ok = runCatching {
                val c = URL("$b/api/").openConnection() as HttpURLConnection
                c.connectTimeout = 2_500; c.readTimeout = 2_500
                c.setRequestProperty("Authorization", "Bearer ${setting("token", BuildConfig.HA_TOKEN)}")
                val code = c.responseCode; c.disconnect(); code in 200..299
            }.getOrDefault(false)
            if (ok) return b
        }
        return null
    }

    private fun loop() {
        var backoff = 5_000L
        while (running && enabled(this)) {
            val base = pickBase()
            if (base == null) { Thread.sleep(backoff); backoff = minOf(backoff * 2, 120_000L); continue }
            val closed = java.util.concurrent.CountDownLatch(1)
            val ws = base.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/api/websocket"
            socket = client.newWebSocket(Request.Builder().url(ws).build(), object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val o = runCatching { JSONObject(text) }.getOrNull() ?: return
                    when (o.optString("type")) {
                        "auth_required" -> webSocket.send(JSONObject().put("type", "auth").put("access_token", setting("token", BuildConfig.HA_TOKEN)).toString())
                        "auth_ok" -> {
                            backoff = 5_000L
                            webSocket.send(JSONObject().put("id", 1).put("type", "subscribe_trigger")
                                .put("trigger", JSONObject().put("platform", "mqtt").put("topic", "frigate/events")).toString())
                        }
                        "auth_invalid" -> { webSocket.close(1000, null) }
                        "event" -> runCatching { onFrigate(base, o) }
                    }
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { closed.countDown() }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { closed.countDown() }
            })
            // Wacht tot de verbinding wegvalt; daarna opnieuw (eventueel via het andere adres)
            while (running && closed.count > 0) closed.await(30, TimeUnit.SECONDS)
            runCatching { socket?.cancel() }
            if (running) { Thread.sleep(backoff); backoff = minOf(backoff * 2, 120_000L) }
        }
        running = false
        stopSelf()
    }

    private fun onFrigate(base: String, msg: JSONObject) {
        val trig = msg.optJSONObject("event")?.optJSONObject("variables")?.optJSONObject("trigger") ?: return
        val p = trig.optJSONObject("payload_json") ?: runCatching { JSONObject(trig.optString("payload")) }.getOrNull() ?: return
        val type = p.optString("type")
        if (type == "end") return
        val a = p.optJSONObject("after") ?: return
        if (a.optBoolean("false_positive", false)) return
        val id = a.optString("id"); val cam = a.optString("camera"); val label = a.optString("label")
        if (id.isEmpty() || id in notified) return
        val labels = prefs().getString(KEY_LABELS, "person")!!.split(',').filter { it.isNotEmpty() }
        val cams = prefs().getString(KEY_CAMS, "")!!.split(',').filter { it.isNotEmpty() }
        if (label !in labels) return
        if (cams.isEmpty()) { if (cam in DEFAULT_MUTED) return }
        else if (cams != listOf("*") && cam !in cams) return
        notified.add(id); if (notified.size > 200) notified.remove(notified.first())
        val now = System.currentTimeMillis()
        if (now - (lastPerCam[cam] ?: 0L) < 60_000L) return   // hooguit één melding per minuut per camera
        lastPerCam[cam] = now
        val cid = prefs().getString(KEY_CID, "")!!
        val camName = cam.replace('_', ' ').replaceFirstChar { it.uppercase() }
        // Foto: snapshot (of anders de miniatuur) van deze gebeurtenis via de Frigate-integratie
        var pic: android.graphics.Bitmap? = null
        if (cid.isNotEmpty()) for (attempt in 0 until 3) {
            for (kind in listOf("snapshot.jpg", "thumbnail.jpg")) {
                pic = runCatching {
                    val c = URL("$base/api/frigate/$cid/notifications/$id/$kind").openConnection() as HttpURLConnection
                    c.connectTimeout = 4_000; c.readTimeout = 6_000
                    if (c.responseCode in 200..299) c.inputStream.use { BitmapFactory.decodeStream(it) } else null
                }.getOrNull()
                if (pic != null) break
            }
            if (pic != null) break
            Thread.sleep(1_000)
        }
        val tap = PendingIntent.getActivity(this, id.hashCode(), Intent(this, MainActivity::class.java)
            .setData(Uri.parse("thuisbasis://event/${Uri.encode(cid)}/${Uri.encode(cam)}/${Uri.encode(id)}?label=${Uri.encode(label)}"))
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale("nl", "NL")).format(java.util.Date(now))
        val b = Notification.Builder(this, CH_ALERT)
            .setSmallIcon(R.drawable.ic_notify_cctv)
            .setColor(0xFFEF5350.toInt())
            .setContentTitle("${labelNl(label)} · $camName")
            .setContentText("Gezien om $time")
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_EVENT)
        if (pic != null) b.setLargeIcon(pic).setStyle(Notification.BigPictureStyle().bigPicture(pic).bigLargeIcon(null as android.graphics.Bitmap?))
        getSystemService(NotificationManager::class.java).notify(("cam:$cam").hashCode(), b.build())
    }
}

/** Na het opstarten van de telefoon (of een app-update) de camerabewaking weer starten. */
class CameraAlertBoot : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) CameraAlertService.start(context)
    }
}
