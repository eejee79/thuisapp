package nl.ejvegt.hawerkplek

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Rechtstreeks met Frigate praten (alleen voor wat de HA-integratie niet kan, zoals opnames verwijderen).
 * Frigate gebruikt een eigen (zelfondertekend) certificaat: dat wordt alleen voor dit ene, zelf ingevulde
 * adres in je thuisnetwerk geaccepteerd.
 */
class FrigateApi(private val base: () -> String, private val user: () -> String, private val pass: () -> String) {

    @Volatile private var token: String? = null

    fun configured() = base().isNotBlank() && user().isNotBlank() && pass().isNotEmpty()

    private val trustAll: SSLContext by lazy {
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
            }), null)
        }
    }

    private fun open(path: String, method: String): HttpURLConnection {
        val c = URL(base().trimEnd('/') + path).openConnection() as HttpURLConnection
        if (c is HttpsURLConnection) { c.sslSocketFactory = trustAll.socketFactory; c.hostnameVerifier = HostnameVerifier { _, _ -> true } }
        c.requestMethod = method
        c.connectTimeout = 5_000; c.readTimeout = 10_000
        c.setRequestProperty("X-CSRF-TOKEN", "1")
        token?.let { c.setRequestProperty("Cookie", "frigate_token=$it") }
        return c
    }

    private fun login() {
        val c = open("/api/login", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(JSONObject().put("user", user()).put("password", pass()).toString().toByteArray()) }
        val code = c.responseCode
        if (code == 401) throw IOException("Frigate-inlog klopt niet")
        if (code !in 200..299) throw IOException("Frigate-inlog mislukt (HTTP $code)")
        token = c.headerFields.entries.filter { it.key.equals("Set-Cookie", true) }.flatMap { it.value }
            .firstNotNullOfOrNull { Regex("frigate_token=([^;]+)").find(it)?.groupValues?.get(1) }
            ?: throw IOException("Geen sessie van Frigate ontvangen")
        c.disconnect()
    }

    /** Eén gebeurtenis (met clip en snapshot) definitief verwijderen. */
    fun deleteEvent(id: String) {
        if (token == null) login()
        var c = open("/api/events/$id", "DELETE")
        var code = c.responseCode
        if (code == 401 || code == 403) { c.disconnect(); token = null; login(); c = open("/api/events/$id", "DELETE"); code = c.responseCode }
        c.disconnect()
        if (code == 404) return   // al weg
        if (code !in 200..299) throw IOException("Verwijderen mislukt (HTTP $code)")
    }
}
