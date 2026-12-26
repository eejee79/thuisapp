package nl.ejvegt.hawerkplek

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.text.InputType
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.widget.Toast
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.KeyStore
import java.time.Instant
import java.time.OffsetDateTime
import java.security.MessageDigest
import java.security.cert.Certificate
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

class MainActivity : Activity() {

    /**
     * Een app op de Google TV-box. [link] = deeplink (betrouwbaarst volgens Home Assistant);
     * zonder link wordt de app via zijn pakketnaam gestart.
     */
    class MediaApp(
        val name: String,
        val pkg: String,
        val color: Int,
        val link: String? = null,
        val scheme: String? = null,
        /** Eigen logo voor de tegel (drawable); zonder logo toont de tegel de naam. */
        val logo: Int? = null,
        /** Extra links om te proberen (bijv. de website, die de app soms zelf opent). */
        val alt: List<String> = emptyList(),
    )

    /** Een zender op KPN TV+: kanaalnummer, naam, kleur van het nummerblokje. */
    class TvChannel(val num: Int, val name: String, val color: Int)
    class TvGroup(val title: String, val open: Boolean, val channels: List<TvChannel>)

    companion object {
        /** De schakelaars op het Home Assistant-tabblad, met de exacte lampen (entity-ID's) per groep. */
        val LIGHT_GROUPS = listOf(
            "Eettafel" to listOf(
                "light.signify_netherlands_b_v_lwo001_light",    // Eettafel1
                "light.signify_netherlands_b_v_lwo001_light_2",  // Eettafel2
                "light.signify_netherlands_b_v_lwv001_light",    // Eettafel3
                "light.signify_netherlands_b_v_lwv001_light_2",  // Eettafel4
            ),
            "Werkplek" to listOf(
                "light.werkplek1_light",
                "light.werkplek2_light_2",
                "light.werkplek3_light_3",
            ),
            "Woonkamer" to listOf(
                "light.dressoir_light",
                "light.hanglamp1_light_2",
                "light.hanglamp2_light_3",
                "light.hanglamp3_light_4",
                "light.tv_lamp1_light",
                "light.tv_lamp2_light",
            ),
            // "~woord": alle lampen in HA met dat woord in de naam of het id (nog niet in een andere groep)
            "Overloop" to listOf("~overloop"),
            // Slimme stekker (switch); lege titel = de naam uit Home Assistant
            "" to listOf("switch.tz3000_gvn91tmx_ts011f"),
            // Buitenstopcontact (switch) met de lichtslang
            "Lichtslang voortuin" to listOf("switch.outdoor_stopcontact_socket_1"),
        )

        /** Dashboard: entiteiten in Home Assistant. */
        /** CV-thermostaat: OpenTherm Master-board (ESPHome), vervangt de Honeywell T6. */
        const val DASH_THERMOSTAT = "climate.opentherm_woonkamer"
        const val DASH_HEATER = "climate.hombli_smart_convection_heater"
        const val DASH_RECEIVER = "media_player.denon_avc_x3800h"
        /** Dezelfde Denon via de HEOS-integratie: speelt HEOS-favorieten (radio) af. */
        const val DASH_HEOS = "media_player.denon_avc_x3800h_2"
        /** Bij bron "HEOS Music" automatisch deze HEOS-favoriet starten (deel van de naam). */
        const val HEOS_RADIO = "joe"
        /** Zenders op de HEOS-tegel: naam in de lijst → (deel van) de naam van de HEOS-favoriet. */
        val HEOS_STATIONS = listOf(
            "Absolut relax" to "absolut",
            "Sky Radio 90's Hits" to "90",
            "Sky Radio 101 FM" to "101",
            "Qmusic" to "qmusic",
            "JOE Nederland" to "joe",
        )
        const val DASH_POWER = "sensor.p1_meter_3c39e72f3c6a_active_power"
        const val DASH_PRICE = "sensor.zonneplan_current_electricity_tariff"
        const val DASH_CHARGE_LIMIT = "number.skoda_elroq_charge_limit"
        const val DASH_CAR_BATTERY = "sensor.skoda_elroq_battery_percentage"
        /** Accu-% uit de Škoda-integratie (MySkoda is verwijderd). */
        const val DASH_CAR_BATTERY_NEW = "sensor.voortuin_elroq_laadtoestand_batterij"

        /** Bronnen van de receiver die de app toont: naam in de Denon → naam in de app (in deze volgorde). */
        val RECEIVER_SOURCES = listOf(
            "AUX1" to "Chromecast Audio",
            "GoogleTV Box" to "GoogleTV Box",
            "KPN Hangplek" to "TV+ woonkamer",
            "TV Audio" to "TV Audio",
            "Xbox" to "Xbox",
            "HEOS Music" to "HEOS Music",
        )

        /** Eigen bitcoinsaldo voor de cryptokaart. */
        const val BTC_AMOUNT = 0.00945966

        /** Interne nummers van de tabbladen. */
        const val TAB_DASH = 3
        const val TAB_MEDIA = 4
        const val TAB_NET = 5
        const val TAB_CAM = 6
        const val TAB_OV = 7

        /** Multimedia: Google TV-box (Android TV Remote-integratie). */
        const val MEDIA_REMOTE = "remote.googletv_box"
        const val MEDIA_PLAYER = "media_player.googletv_box"
        /** Dezelfde box via de Android Debug Bridge-integratie: start elke app betrouwbaar. */
        const val MEDIA_ADB = "media_player.android_tv_192_168_50_140"
        /** De LG-tv in de woonkamer (via HomeKit) en zijn MAC-adres voor Wake on LAN. */
        const val MEDIA_TV = "media_player.lg_webos_tv_5581"
        const val TV_MAC = "44:27:45:29:30:14"
        const val TV_BROADCAST = "192.168.50.255"
        /** Ingangen van de Denon (interne namen): apps via de Google TV-box, tv kijken via TV+. */
        const val SOURCE_APPS = "GoogleTV Box"
        const val SOURCE_TV = "KPN Hangplek"
        /** De TV+-box achter die Denon-ingang ("KPN Hangplek" in HA). */
        const val TVPLUS_REMOTE = "remote.kpn_diw7022"
        const val TVPLUS_PLAYER = "media_player.kpn_diw7022"
        /** Dezelfde TV+-box via de Android Debug Bridge-integratie (Kodi geforceerd stoppen/starten). */
        const val TVPLUS_ADB = "media_player.tv_woonkamer"
        /** Tweede TV+-ontvanger (werkplek; geluid via optisch, dus geen volumeregeling). */
        const val TVPLUS2_REMOTE = "remote.tv_werkplek"
        const val TVPLUS2_PLAYER = "media_player.tv_werkplek"
        /** TV+-ontvangers: remote → kamernaam, kleur. */
        val TV_BOXES = listOf(
            Triple(TVPLUS_REMOTE, "Woonkamer", 0xFF18BCF2.toInt()),
            Triple(TVPLUS2_REMOTE, "Werkplek", 0xFFFFB74D.toInt()),
        )
        private const val KEY_TV_BOX = "tv_box"
        const val CHROMECAST_AUDIO = "media_player.chromecastaudio8913"
        /** Spotify-integratie: weet altijd welk nummer er speelt (de cast-bridge geeft dat niet door). */
        const val SPOTIFY = "media_player.spotify_ejvegt"
        /** Muziek op de netwerkmap (SMB). Wachtwoord vul je in de app in, het staat niet in de code. */
        const val SMB_DEFAULT_PATH = "\\\\192.168.50.208\\NextcloudFiles\\music"
        const val SMB_DEFAULT_USER = "ejvegt"
        private const val KEY_SMB_PATH = "smb_path"
        private const val KEY_SMB_USER = "smb_user"
        private const val KEY_SMB_PASS = "smb_pass"
        private const val KEY_MA_LAST_PLAYER = "ma_last_player"
        /** Kodi op de GoogleTV-box (JSON-RPC via http). Wachtwoord vul je in de app in. */
        const val KODI_PKG = "org.xbmc.kodi"
        const val YOUTUBE_PKG = "com.google.android.youtube.tv"
        private const val KEY_TILE_ORDER = "tile_order"
        private const val KEY_ZONE_UP = "zone_up"
        private const val KEY_KPN_INFO_KEY = "kpn_info_key"
        private const val KEY_KPN_SKIP_SEC = "kpn_skip_sec_v2"
        private const val KEY_TMDB = "tmdb_key"
        private const val KEY_T_MUSIC = "target_music"
        private const val KEY_CAR_SWITCH = "car_charge_switch"
        private const val KEY_CAR_SWITCH_MANUAL = "car_charge_switch_manual"
        private const val KEY_T_MA = "target_ma"
        private const val KEY_T_SPOTIFY = "target_spotify"
        const val KODI_DEFAULT_HOST = "192.168.50.140"
        private const val KEY_KODI_HOST = "kodi_host"
        private const val KEY_KODI_PORT = "kodi_port"
        private const val KEY_KODI_USER = "kodi_user"
        private const val KEY_KODI_PASS = "kodi_pass"
        private const val KEY_OS_KEY = "os_key"
        private const val KEY_OS_USER = "os_user"
        private const val KEY_OS_PASS = "os_pass"
        private const val KEY_OS_LANG = "os_lang"
        /** Cast-apparaten waarop muziek van de netwerkmap kan spelen: naam → (entity, bron Denon). */
        val MUSIC_TARGETS = listOf(
            Triple("Chromecast Audio", "media_player.chromecastaudio8913", "AUX1"),
            Triple("GoogleTV Box", "media_player.tv_in_woonkamer", "GoogleTV Box"),
        )

        private val C_NPO = 0xFFE65100.toInt()
        private val C_RTL = 0xFFC62828.toInt()
        private val C_TALPA = 0xFF283593.toInt()
        private val C_SPORT = 0xFF2E7D32.toInt()
        private val C_ETC = 0xFF455A64.toInt()
        private val C_FILM = 0xFF6D4C41.toInt()
        private val C_DOC = 0xFF558B2F.toInt()
        private val C_MUSIC = 0xFFAD1457.toInt()
        private val C_KIDS = 0xFF6A1B9A.toInt()
        private val C_NEWS = 0xFF00838F.toInt()
        private val C_INTL = 0xFF37474F.toInt()

        /** Alle zenders per soort (KPN-zenderoverzicht 1 april 2026). Open = standaard uitgeklapt. */
        val TV_GROUPS = listOf(
            TvGroup("Nederlands", true, listOf(
                TvChannel(1, "NPO 1", C_NPO),
                TvChannel(2, "NPO 2", C_NPO),
                TvChannel(3, "NPO 3", C_NPO),
                TvChannel(4, "RTL 4", C_NPO),
                TvChannel(5, "RTL 5", C_NPO),
                TvChannel(6, "SBS6", C_NPO),
                TvChannel(7, "RTL 7", C_NPO),
                TvChannel(8, "NET5", C_NPO),
                TvChannel(9, "Veronica", C_NPO),
                TvChannel(10, "RTL 8", C_NPO),
                TvChannel(11, "RTL Z", C_NPO),
                TvChannel(19, "SBS9", C_NPO),
                TvChannel(81, "NPO 1 Extra", C_NPO),
                TvChannel(82, "NPO 2 Extra", C_NPO),
                TvChannel(83, "NPO Nieuws & Politiek", C_NPO),
                TvChannel(538, "TV 538", C_NPO),
                TvChannel(73, "RTL Lounge", C_NPO),
                TvChannel(74, "RTL Crime", C_NPO),
                TvChannel(89, "ONS", C_NPO),
                TvChannel(78, "Family7", C_NPO),
                TvChannel(38, "InPlus", C_NPO),
                TvChannel(41, "Beleef KPN", C_NPO),
                TvChannel(42, "Zender van de maand", C_NPO),
            )),
            TvGroup("Sport", true, listOf(
                TvChannel(14, "ESPN", C_SPORT),
                TvChannel(222, "ESPN 2", C_SPORT),
                TvChannel(223, "ESPN 3", C_SPORT),
                TvChannel(224, "ESPN 4", C_SPORT),
                TvChannel(233, "Ziggo Sport", C_SPORT),
                TvChannel(234, "Ziggo Sport 2", C_SPORT),
                TvChannel(235, "Ziggo Sport 3", C_SPORT),
                TvChannel(236, "Ziggo Sport 4", C_SPORT),
                TvChannel(237, "Ziggo Sport 5", C_SPORT),
                TvChannel(238, "Ziggo Sport 6", C_SPORT),
                TvChannel(35, "Eurosport 1", C_SPORT),
                TvChannel(36, "Eurosport 2", C_SPORT),
                TvChannel(37, "W-Sport", C_SPORT),
                TvChannel(230, "Viaplay TV+", C_SPORT),
            )),
            TvGroup("Film & series", false, listOf(
                TvChannel(12, "Comedy Central", C_FILM),
                TvChannel(13, "Paramount Network", C_FILM),
                TvChannel(16, "STAR Channel", C_FILM),
                TvChannel(51, "Viaplay TV", C_FILM),
                TvChannel(50, "FilmBox", C_FILM),
                TvChannel(245, "Film1 Premiere", C_FILM),
                TvChannel(246, "Film1 Action", C_FILM),
                TvChannel(247, "Film1 Family", C_FILM),
                TvChannel(248, "Film1 Drama", C_FILM),
                TvChannel(71, "E! Entertainment", C_FILM),
            )),
            TvGroup("Documentaire & lifestyle", false, listOf(
                TvChannel(15, "Discovery", C_DOC),
                TvChannel(84, "Discovery Science", C_DOC),
                TvChannel(17, "TLC", C_DOC),
                TvChannel(18, "National Geographic", C_DOC),
                TvChannel(87, "Nat Geo Wild", C_DOC),
                TvChannel(85, "Animal Planet", C_DOC),
                TvChannel(21, "ID", C_DOC),
                TvChannel(32, "History", C_DOC),
                TvChannel(44, "Crime & Investigation", C_DOC),
                TvChannel(34, "Love Nature", C_DOC),
                TvChannel(24, "24Kitchen", C_DOC),
                TvChannel(39, "Njam!", C_DOC),
                TvChannel(43, "HGTV", C_DOC),
                TvChannel(77, "OUTtv", C_DOC),
            )),
            TvGroup("Muziek", false, listOf(
                TvChannel(20, "MTV", C_MUSIC),
                TvChannel(22, "XITE", C_MUSIC),
                TvChannel(115, "XITE Klassiek", C_MUSIC),
                TvChannel(111, "SLAM! TV", C_MUSIC),
                TvChannel(112, "TV Oranje", C_MUSIC),
                TvChannel(113, "192TV", C_MUSIC),
                TvChannel(114, "Top40 TV", C_MUSIC),
            )),
            TvGroup("Kinderen", false, listOf(
                TvChannel(28, "Disney Channel", C_KIDS),
                TvChannel(33, "Nickelodeon", C_KIDS),
                TvChannel(52, "Nicktoons", C_KIDS),
                TvChannel(53, "Nick Jr.", C_KIDS),
                TvChannel(60, "Cartoon Network", C_KIDS),
                TvChannel(55, "Cartoonito", C_KIDS),
                TvChannel(23, "DreamWorks", C_KIDS),
                TvChannel(59, "RTL Telekids", C_KIDS),
                TvChannel(57, "BabyTV", C_KIDS),
                TvChannel(31, "Ketnet", C_KIDS),
            )),
            TvGroup("Nieuws & Engelstalig", false, listOf(
                TvChannel(25, "BBC NL", C_NEWS),
                TvChannel(26, "BBC One", C_NEWS),
                TvChannel(27, "BBC Two", C_NEWS),
                TvChannel(40, "BBC News", C_NEWS),
                TvChannel(61, "CNN", C_NEWS),
                TvChannel(62, "Euronews", C_NEWS),
                TvChannel(63, "Al Jazeera", C_NEWS),
            )),
            TvGroup("Vlaams", false, listOf(
                TvChannel(29, "VRT 1", C_ETC),
                TvChannel(30, "VRT Canvas", C_ETC),
            )),
            TvGroup("Duits", false, listOf(
                TvChannel(45, "Das Erste", C_INTL),
                TvChannel(46, "ZDF", C_INTL),
                TvChannel(47, "RTL Television", C_INTL),
                TvChannel(48, "WDR", C_INTL),
                TvChannel(120, "NDR", C_INTL),
                TvChannel(49, "ARTE", C_INTL),
                TvChannel(119, "VOX", C_INTL),
                TvChannel(121, "Sat.1", C_INTL),
                TvChannel(124, "ProSieben", C_INTL),
                TvChannel(127, "RTL II", C_INTL),
                TvChannel(128, "Super RTL", C_INTL),
                TvChannel(122, "tagesschau24", C_INTL),
                TvChannel(123, "3sat", C_INTL),
                TvChannel(125, "KiKA", C_INTL),
                TvChannel(126, "ONE", C_INTL),
            )),
            TvGroup("Regionaal", false, listOf(
                TvChannel(501, "TV Noord", C_ETC),
                TvChannel(502, "Omrop Fryslân", C_ETC),
                TvChannel(503, "RTV Drenthe", C_ETC),
                TvChannel(504, "Oost", C_ETC),
                TvChannel(505, "Omroep Flevoland", C_ETC),
                TvChannel(506, "Omroep Gelderland", C_ETC),
                TvChannel(507, "Omroep Brabant", C_ETC),
                TvChannel(508, "L1", C_ETC),
                TvChannel(509, "NH", C_ETC),
                TvChannel(510, "AT5", C_ETC),
                TvChannel(511, "RTV Utrecht", C_ETC),
                TvChannel(512, "Omroep West", C_ETC),
                TvChannel(513, "Rijnmond", C_ETC),
                TvChannel(514, "Omroep Zeeland", C_ETC),
            )),
            TvGroup("4K", false, listOf(
                TvChannel(692, "InUltra 4K", C_ETC),
                TvChannel(693, "Love Nature 4K", C_ETC),
                TvChannel(694, "ESPN 4K", C_ETC),
            )),
            TvGroup("Anderstalig", false, listOf(
                TvChannel(92, "France 2", C_INTL),
                TvChannel(96, "Mediaset Italia", C_INTL),
                TvChannel(93, "RTV-7", C_INTL),
                TvChannel(140, "TRT Türk", C_INTL),
                TvChannel(141, "TRT Haber", C_INTL),
                TvChannel(142, "ATV Avrupa", C_INTL),
                TvChannel(143, "Euro D", C_INTL),
                TvChannel(144, "Euro Star", C_INTL),
                TvChannel(145, "Show Türk", C_INTL),
                TvChannel(146, "TV8", C_INTL),
                TvChannel(147, "TRT Çocuk", C_INTL),
                TvChannel(148, "TRT Spor", C_INTL),
                TvChannel(129, "Utsav Bharat", C_INTL),
                TvChannel(130, "Zee Cinema", C_INTL),
                TvChannel(131, "Zee TV", C_INTL),
                TvChannel(132, "Sony TV Asia", C_INTL),
                TvChannel(133, "Sony MAX", C_INTL),
                TvChannel(134, "Utsav Plus", C_INTL),
                TvChannel(135, "Colors", C_INTL),
                TvChannel(136, "Utsav Gold", C_INTL),
            )),
            TvGroup("Live sport (260–283)", false, listOf(
                TvChannel(260, "Live sport", C_SPORT),
                TvChannel(261, "Live sport", C_SPORT),
                TvChannel(262, "Live sport", C_SPORT),
                TvChannel(263, "Live sport", C_SPORT),
                TvChannel(264, "Live sport", C_SPORT),
                TvChannel(265, "Live sport", C_SPORT),
                TvChannel(266, "Live sport", C_SPORT),
                TvChannel(267, "Live sport", C_SPORT),
                TvChannel(268, "Live sport", C_SPORT),
                TvChannel(269, "Live sport", C_SPORT),
                TvChannel(270, "Live sport", C_SPORT),
                TvChannel(271, "Live sport", C_SPORT),
                TvChannel(272, "Live sport", C_SPORT),
                TvChannel(273, "Live sport", C_SPORT),
                TvChannel(274, "Live sport", C_SPORT),
                TvChannel(275, "Live sport", C_SPORT),
                TvChannel(276, "Live sport", C_SPORT),
                TvChannel(277, "Live sport", C_SPORT),
                TvChannel(278, "Live sport", C_SPORT),
                TvChannel(279, "Live sport", C_SPORT),
                TvChannel(280, "Live sport", C_SPORT),
                TvChannel(281, "Live sport", C_SPORT),
                TvChannel(282, "Live sport", C_SPORT),
                TvChannel(283, "Live sport", C_SPORT),
            )),
        )
        val TV_CHANNELS = TV_GROUPS.flatMap { it.channels }

        /** Zenderlogo's uit de openbare verzameling tv-logo/tv-logos (GitHub), pad onder countries/. */
        private const val LOGO_BASE = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/"
        val TV_LOGOS = mapOf(
            1 to "netherlands/npo1-nl",
            2 to "netherlands/npo2-nl",
            3 to "netherlands/npo3-nl",
            4 to "netherlands/rtl4-nl",
            5 to "netherlands/rtl5-nl",
            6 to "netherlands/sbs6-nl",
            7 to "netherlands/rtl7-nl",
            8 to "netherlands/net5-nl",
            9 to "netherlands/veronica-nl",
            10 to "netherlands/rtl8-nl",
            11 to "netherlands/rtlz-nl",
            12 to "netherlands/comedy-central-nl",
            13 to "netherlands/paramount-network-nl",
            14 to "netherlands/espn-nl",
            15 to "netherlands/discovery-channel-nl",
            16 to "netherlands/star-channel-nl",
            17 to "netherlands/tlc-nl",
            18 to "netherlands/national-geographic-nl",
            19 to "netherlands/sbs9-nl",
            20 to "netherlands/mtv-nl",
            21 to "netherlands/id-investigation-discovery-nl",
            22 to "netherlands/xite-nl",
            23 to "netherlands/dreamworks-channel-nl",
            24 to "netherlands/24-kitchen-nl",
            25 to "netherlands/bbc-nl-nl",
            26 to "united-kingdom/bbc-one-uk",
            27 to "united-kingdom/bbc-two-uk",
            28 to "netherlands/disney-channel-nl",
            29 to "belgium/vrt-1-be",
            30 to "belgium/vrt-canvas-be",
            31 to "belgium/ketnet-be",
            32 to "netherlands/history-channel-nl",
            33 to "netherlands/nickelodeon-nl",
            34 to "netherlands/love-nature-nl",
            35 to "netherlands/eurosport-1-nl",
            36 to "netherlands/eurosport-2-nl",
            39 to "netherlands/njam-nl",
            40 to "united-kingdom/bbc-news-uk",
            43 to "united-kingdom/hgtv-uk",
            44 to "netherlands/crime-and-investigation-nl",
            45 to "germany/das-erste-de",
            46 to "germany/zdf-de",
            47 to "germany/rtl-de",
            48 to "germany/wdr-de",
            49 to "germany/arte-de",
            50 to "international/filmbox-int",
            51 to "netherlands/viaplay-tv-nl",
            52 to "netherlands/nick-toons-nl",
            53 to "netherlands/nick-jr-nl",
            55 to "united-kingdom/cartoonito-uk",
            57 to "netherlands/baby-tv-nl",
            59 to "netherlands/rtl-telekids-nl",
            60 to "netherlands/cartoon-network-nl",
            61 to "international/cnn-international-int",
            71 to "netherlands/e-entertainment-nl",
            73 to "netherlands/rtl-lounge-nl",
            74 to "netherlands/rtl-crime-nl",
            77 to "netherlands/out-tv-nl",
            78 to "netherlands/family7-nl",
            81 to "netherlands/npo1-extra-nl",
            82 to "netherlands/npo2-extra-nl",
            83 to "netherlands/npo-politiek-en-nieuws-nl",
            84 to "netherlands/discovery-science-nl",
            85 to "netherlands/animal-planet-nl",
            87 to "netherlands/national-geographic-wild-nl",
            89 to "netherlands/ons-nl",
            92 to "france/france-2-fr",
            93 to "netherlands/rtv7-nl",
            111 to "netherlands/slam-tv-nl",
            112 to "netherlands/tv-oranje-nl",
            113 to "netherlands/192-tv-nl",
            119 to "germany/vox-de",
            120 to "germany/ndr-de",
            121 to "germany/sat-1-de",
            122 to "germany/tagesschau24-de",
            123 to "germany/3sat-de",
            124 to "germany/pro-sieben-de",
            125 to "germany/kika-de",
            126 to "germany/one-de",
            127 to "germany/rtl-zwei-de",
            128 to "germany/rtl-super-de",
            129 to "united-kingdom/utsav-bharat-uk",
            130 to "india/zee-cinema-in",
            131 to "india/zee-tv-in",
            132 to "india/sony-entertainment-television-in",
            133 to "india/sony-max-in",
            134 to "netherlands/utsav-plus-nl",
            135 to "india/colors-in",
            136 to "netherlands/utsav-gold-nl",
            140 to "turkey/trt-turk-tr",
            141 to "turkey/trt-haber-tr",
            142 to "turkey/atv-avrupa-tr",
            143 to "turkey/euro-d-tr",
            144 to "turkey/euro-star-tr",
            145 to "turkey/show-turk-tr",
            146 to "turkey/tv8-int-tr",
            147 to "turkey/trt-cocuk-tr",
            148 to "turkey/trt-spor-tr",
            222 to "netherlands/espn-2-nl",
            223 to "netherlands/espn-3-nl",
            224 to "netherlands/espn-4-nl",
            230 to "netherlands/viaplay-tv-nl",
            233 to "netherlands/ziggo-sport-nl",
            234 to "netherlands/ziggo-sport-2-nl",
            235 to "netherlands/ziggo-sport-3-nl",
            236 to "netherlands/ziggo-sport-4-nl",
            237 to "netherlands/ziggo-sport-5-nl",
            238 to "netherlands/ziggo-sport-6-nl",
            245 to "netherlands/film1-premiere-nl",
            246 to "netherlands/film1-action-nl",
            247 to "netherlands/film1-family-nl",
            248 to "netherlands/film1-drama-nl",
            501 to "netherlands/rtv-noord-nl",
            502 to "netherlands/omrop-fryslan-nl",
            503 to "netherlands/rtv-drenthe-nl",
            504 to "netherlands/rtv-oost-nl",
            505 to "netherlands/omroep-flevoland-nl",
            506 to "netherlands/omroep-gelderland-nl",
            507 to "netherlands/omroep-brabant-nl",
            508 to "netherlands/l1-tv-nl",
            509 to "netherlands/nh-nl",
            510 to "netherlands/at5-nl",
            511 to "netherlands/rtv-utrecht-nl",
            512 to "netherlands/omroep-west-nl",
            513 to "netherlands/rtv-rijnmond-nl",
            514 to "netherlands/omroep-zeeland-nl",
            538 to "netherlands/tv-538-nl",
            693 to "united-kingdom/love-nature-4k-uk",
            694 to "netherlands/espn-ultra-hd-nl",
        )
        private const val KEY_LAST_CHANNEL = "last_tv_channel"

        /** App-tegels: naam, pakketnaam op de Google TV, kleur van de tegel. */
        val MEDIA_APPS = listOf(
            MediaApp("Netflix", "com.netflix.ninja", 0xFF000000.toInt(), "netflix://", logo = R.drawable.logo_netflix),
            MediaApp("Prime Video", "com.amazon.amazonvideo.livingroom", 0xFF0F171E.toInt(), "https://app.primevideo.com", logo = R.drawable.logo_prime),
            MediaApp("YouTube", "com.google.android.youtube.tv", 0xFFFFFFFF.toInt(), "https://www.youtube.com", logo = R.drawable.logo_youtube),
            MediaApp("NLziet", "nl.nlziet", 0xFF000000.toInt(), scheme = "nlziet://", logo = R.drawable.logo_nlziet),
            MediaApp("Videoland", "nl.rtl.videoland.v2", 0xFFFF3746.toInt(), "https://v2.videoland.com", logo = R.drawable.logo_videoland),
            MediaApp("Viaplay", "com.viaplay.android", 0xFF1D1D27.toInt(), scheme = "viaplay://", logo = R.drawable.logo_viaplay, alt = listOf("https://viaplay.nl/", "https://viaplay.com/")),
            MediaApp("F1 TV", "com.formulaone.production", 0xFFCE2C1D.toInt(), scheme = "f1tv://", logo = R.drawable.logo_f1tv, alt = listOf("https://f1tv.formula1.com/")),
            MediaApp("Kodi", "org.xbmc.kodi", 0xFF121212.toInt(), logo = R.drawable.logo_kodi),
        )

        /** De Proxmox VM's/containers (VMID) die op het Proxmox-tabblad staan. */
        val PVE_VMIDS = listOf(103)

        /** Hoe vaak het zichtbare tabblad ververst wordt. */
        const val POLL_INTERVAL_MS = 3_000L

        private const val PREFS = "ha_settings"
        private const val KEY_URL = "url"
        private const val KEY_URL_LOCAL = "url_local"
        private const val KEY_TOKEN = "token"
        private const val KEY_PVE_URL = "pve_url"
        private const val KEY_PVE_TOKEN_ID = "pve_token_id"
        private const val KEY_PVE_SECRET = "pve_secret"
        private const val KEY_PVE_PIN = "pve_cert_pin"
        private const val KEY_FRITZ_URL = "fritz_url"
        private const val KEY_FRITZ_USER = "fritz_user"
        private const val KEY_FRITZ_PASS = "fritz_pass"
        private const val KEY_FRITZ_PIN = "fritz_cert_pin"
        private const val KEY_TAB = "tab"
        private const val KEY_GH_TOKEN = "gh_update_token"
        private const val KEY_AUTO_UPDATE = "auto_update"

        /** GitHub-repository waar de nieuwe versies (Releases) staan. */
        private const val UPDATE_REPO = "eejee79/thuisapp"
        private const val ACTION_INSTALL_DONE = "nl.ejvegt.hawerkplek.INSTALL_DONE"

        /** Fritzbox niet elke 3 s bevragen; 15 s is ruim genoeg. */
        const val FRITZ_REFRESH_MS = 15_000L

        private val NL: Locale = Locale.forLanguageTag("nl-NL")
        private val GREEN = 0xFF4CAF50.toInt()
        private val AMBER = 0xFFFFB300.toInt()
        private val RED = 0xFFE53935.toInt()
        private val GREY = 0xFF757575.toInt()
    }

    private lateinit var haPanel: View
    private lateinit var pvePanel: View
    private lateinit var settingsPanel: View
    private lateinit var tabHa: View
    private lateinit var tabPve: View
    private lateinit var statusText: TextView
    private lateinit var groupList: LinearLayout
    private lateinit var vmList: LinearLayout
    private lateinit var pveStatus: TextView
    private lateinit var urlInput: EditText
    private lateinit var localUrlInput: EditText
    private lateinit var tokenInput: EditText
    private lateinit var pveUrlInput: EditText
    private lateinit var pveTokenIdInput: EditText
    private lateinit var pveSecretInput: EditText
    private lateinit var fritzPanel: View
    private lateinit var tabFritz: View
    private lateinit var fritzList: LinearLayout
    private lateinit var fritzStatus: TextView
    private lateinit var fritzUrlInput: EditText
    private lateinit var fritzUserInput: EditText
    private lateinit var fritzPassInput: EditText
    private lateinit var dashPanel: View
    private lateinit var tabDash: View
    private lateinit var dashList: LinearLayout
    private lateinit var dashStatus: TextView
    private lateinit var mediaPanel: View
    private lateinit var tabMedia: View
    private lateinit var mediaList: LinearLayout
    private lateinit var mediaStatus: TextView
    private lateinit var settingsTitle: TextView
    private lateinit var settingsMenu: View
    private lateinit var apiMenu: View
    private lateinit var haSection: View
    private lateinit var pveSection: View
    private lateinit var fritzSection: View
    private lateinit var spotifySection: View
    private lateinit var spClientIdInput: EditText
    private lateinit var spStatus: TextView
    private val spotify by lazy { SpotifyApi(this) }
    private lateinit var musicSection: View
    private lateinit var smbPathInput: EditText
    private lateinit var smbUserInput: EditText
    private lateinit var smbPassInput: EditText
    private lateinit var smbStatus: TextView
    private val smb by lazy { SmbMusic() }
    private lateinit var kodiSection: View
    private lateinit var kodiHostInput: EditText
    private lateinit var kodiPortInput: EditText
    private lateinit var kodiUserInput: EditText
    private lateinit var kodiPassInput: EditText
    private lateinit var kodiStatus: TextView
    private lateinit var osKeyInput: EditText
    private lateinit var tmdbSection: View
    private lateinit var tmdbKeyInput: EditText
    private lateinit var tmdbStatus: TextView
    private val tmdb by lazy { TmdbApi { prefs().getString(KEY_TMDB, "") ?: "" } }
    private lateinit var osUserInput: EditText
    private lateinit var osPassInput: EditText
    private lateinit var osLangInput: EditText
    private val openSubs by lazy {
        OpenSubs(
            { prefs().getString(KEY_OS_KEY, "")!!.trim() },
            { prefs().getString(KEY_OS_USER, "")!!.trim() },
            { prefs().getString(KEY_OS_PASS, "") ?: "" },
        )
    }
    private fun osLangs() = prefs().getString(KEY_OS_LANG, "")!!.trim().ifEmpty { "nl,en" }
    /** Kodi draait op twee apparaten: de GoogleTV-box en (sinds 3.22) de TV+-ontvanger in de woonkamer. */
    private var kodiOnTv: Boolean
        get() = prefs().getBoolean("kodi_target_tv", false)
        set(v) { prefs().edit().putBoolean("kodi_target_tv", v).apply() }
    private fun kodiTvConfigured() = (prefs().getString("kodi_tv_pass", "") ?: "").isNotEmpty()
    /** De afstandsbediening die bij de Kodi hoort die nu gekozen is. */
    private fun kodiRemote() = if (kodiOnTv) TVPLUS_REMOTE else MEDIA_REMOTE

    /** Vaste Kodi-verbindingen per ontvanger (voor de voortgangsbalk, los van de keuze bovenaan). */
    private val kodiBox by lazy {
        KodiApi({ prefs().getString(KEY_KODI_HOST, "")!!.trim().ifEmpty { KODI_DEFAULT_HOST } },
            { prefs().getString(KEY_KODI_PORT, "")!!.trim().ifEmpty { "8080" } },
            { prefs().getString(KEY_KODI_USER, "")!!.trim().ifEmpty { "kodi" } },
            { prefs().getString(KEY_KODI_PASS, "") ?: "" })
    }
    private val kodiTvPlus by lazy {
        KodiApi({ prefs().getString("kodi_tv_host", "")!!.trim().ifEmpty { "192.168.7.15" } },
            { prefs().getString("kodi_tv_port", "")!!.trim().ifEmpty { "8080" } },
            { prefs().getString("kodi_tv_user", "")!!.trim().ifEmpty { "kodi" } },
            { prefs().getString("kodi_tv_pass", "") ?: "" })
    }
    private val kodi by lazy {
        KodiApi(
            { if (kodiOnTv) prefs().getString("kodi_tv_host", "")!!.trim().ifEmpty { "192.168.7.15" }
              else prefs().getString(KEY_KODI_HOST, "")!!.trim().ifEmpty { KODI_DEFAULT_HOST } },
            { (if (kodiOnTv) prefs().getString("kodi_tv_port", "") else prefs().getString(KEY_KODI_PORT, ""))!!.trim().ifEmpty { "8080" } },
            { (if (kodiOnTv) prefs().getString("kodi_tv_user", "") else prefs().getString(KEY_KODI_USER, ""))!!.trim().ifEmpty { "kodi" } },
            { (if (kodiOnTv) prefs().getString("kodi_tv_pass", "") else prefs().getString(KEY_KODI_PASS, "")) ?: "" },
        )
    }
    private lateinit var updateSection: View
    private lateinit var updateVersion: TextView
    private lateinit var ghTokenInput: EditText
    private lateinit var autoUpdateSwitch: Switch
    private lateinit var updateStatus: TextView
    private lateinit var updateBanner: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var currentTab = 0

    @Volatile private var haBusy = false
    @Volatile private var pveBusy = false

    /** Elke minuut kijken of er een nieuwe versie op GitHub staat (alleen als de app open is). */
    private val updatePoller = object : Runnable {
        override fun run() {
            if (prefs().getBoolean(KEY_AUTO_UPDATE, true) && ghToken().isNotEmpty() && !downloadBusy) {
                checkForUpdate(manual = false)
            }
            handler.postDelayed(this, 60_000L)
        }
    }

    private val poller = object : Runnable {
        override fun run() {
            refreshCurrentTab()
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashLogger()
        setContentView(R.layout.activity_main)
        buildNetTab()
        buildCamTab()
        buildOvTab()
        if (isTablet) applyTabletLayout()

        haPanel = findViewById(R.id.haPanel)
        pvePanel = findViewById(R.id.pvePanel)
        settingsPanel = findViewById(R.id.settingsPanel)
        tabHa = findViewById(R.id.tabHa)
        tabPve = findViewById(R.id.tabPve)
        statusText = findViewById(R.id.statusText)
        groupList = findViewById(R.id.groupList)
        vmList = findViewById(R.id.vmList)
        pveStatus = findViewById(R.id.pveStatus)
        urlInput = findViewById(R.id.urlInput)
        localUrlInput = findViewById(R.id.localUrlInput)
        tokenInput = findViewById(R.id.tokenInput)
        pveUrlInput = findViewById(R.id.pveUrlInput)
        pveTokenIdInput = findViewById(R.id.pveTokenIdInput)
        pveSecretInput = findViewById(R.id.pveSecretInput)
        fritzPanel = findViewById(R.id.fritzPanel)
        tabFritz = findViewById(R.id.tabFritz)
        fritzList = findViewById(R.id.fritzList)
        fritzStatus = findViewById(R.id.fritzStatus)
        fritzUrlInput = findViewById(R.id.fritzUrlInput)
        fritzUserInput = findViewById(R.id.fritzUserInput)
        fritzPassInput = findViewById(R.id.fritzPassInput)
        dashPanel = findViewById(R.id.dashPanel)
        tabDash = findViewById(R.id.tabDash)
        dashList = findViewById(R.id.dashList)
        dashStatus = findViewById(R.id.dashStatus)
        mediaPanel = findViewById(R.id.mediaPanel)
        tabMedia = findViewById(R.id.tabMedia)
        mediaList = findViewById(R.id.mediaList)
        mediaStatus = findViewById(R.id.mediaStatus)
        settingsTitle = findViewById(R.id.settingsTitle)
        settingsMenu = findViewById(R.id.settingsMenu)
        apiMenu = findViewById(R.id.apiMenu)
        haSection = findViewById(R.id.haSection)
        pveSection = findViewById(R.id.pveSection)
        fritzSection = findViewById(R.id.fritzSection)
        spotifySection = findViewById(R.id.spotifySection)
        spClientIdInput = findViewById(R.id.spClientIdInput)
        spStatus = findViewById(R.id.spStatus)
        musicSection = findViewById(R.id.musicSection)
        smbPathInput = findViewById(R.id.smbPathInput)
        smbUserInput = findViewById(R.id.smbUserInput)
        smbPassInput = findViewById(R.id.smbPassInput)
        smbStatus = findViewById(R.id.smbStatus)
        kodiSection = findViewById(R.id.kodiSection)
        kodiHostInput = findViewById(R.id.kodiHostInput)
        kodiPortInput = findViewById(R.id.kodiPortInput)
        kodiUserInput = findViewById(R.id.kodiUserInput)
        kodiPassInput = findViewById(R.id.kodiPassInput)
        kodiStatus = findViewById(R.id.kodiStatus)
        osKeyInput = findViewById(R.id.osKeyInput)
        tmdbSection = findViewById(R.id.tmdbSection)
        tmdbKeyInput = findViewById(R.id.tmdbKeyInput)
        tmdbStatus = findViewById(R.id.tmdbStatus)
        osUserInput = findViewById(R.id.osUserInput)
        osPassInput = findViewById(R.id.osPassInput)
        osLangInput = findViewById(R.id.osLangInput)
        updateSection = findViewById(R.id.updateSection)
        updateVersion = findViewById(R.id.updateVersion)
        ghTokenInput = findViewById(R.id.ghTokenInput)
        autoUpdateSwitch = findViewById(R.id.autoUpdateSwitch)
        updateStatus = findViewById(R.id.updateStatus)
        updateBanner = findViewById(R.id.updateBanner)

        // Android 15+: app loopt door achter status- en navigatiebalk; ruimte vrijhouden
        findViewById<View>(R.id.root).setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(0, i.top, 0, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            }
            insets
        }

        tabHa.setOnClickListener { selectTab(0) }
        tabPve.setOnClickListener { selectTab(1) }
        tabFritz.setOnClickListener { selectTab(2) }
        tabDash.setOnClickListener { selectTab(TAB_DASH) }
        tabMedia.setOnClickListener { selectTab(TAB_MEDIA) }
        findViewById<Button>(R.id.settingsButton).setOnClickListener { showSettings(true) }
        findViewById<View>(R.id.powerButton).setOnClickListener { confirmAllOff() }
        addSoundModeChip()
        listOf(R.id.saveHa, R.id.savePve, R.id.saveFritz).forEach { id ->
            findViewById<Button>(id).setOnClickListener { saveSettings() }
        }
        menuItem(R.id.menuApi, R.drawable.ic_key, PAGE_API)
        menuItem(R.id.menuHa, R.drawable.ic_tab_ha, PAGE_HA)
        menuItem(R.id.menuPve, R.drawable.ic_tab_pve, PAGE_PVE)
        menuItem(R.id.menuFritz, R.drawable.ic_tab_fritz, PAGE_FRITZ)
        findViewById<View>(R.id.menuFritz).visibility = View.GONE   // Fritzbox-tab is vervangen door Auto
        menuItem(R.id.menuSpotify, R.drawable.ic_music, PAGE_SPOTIFY)
        menuItem(R.id.menuMusic, R.drawable.ic_folder_music, PAGE_MUSIC)
        findViewById<Button>(R.id.saveMusic).setOnClickListener { saveMusicSettings() }
        menuItem(R.id.menuKodi, R.drawable.logo_kodi, PAGE_KODI)
        // Sonarr & Radarr bij de andere API's (zelfde scherm als het tandwiel in Series & Films)
        (findViewById<View>(R.id.menuKodi).parent as? LinearLayout)?.let { menu ->
            val kodiItem = findViewById<TextView>(R.id.menuKodi)
            menu.addView(TextView(this).apply {
                text = "Sonarr & Radarr"
                textSize = 17f
                setTextColor(Color.WHITE)
                setBackgroundColor(0xFF1E1E1E.toInt())
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(18), dp(18), dp(18), dp(18))
                compoundDrawablePadding = dp(16)
                getDrawable(R.drawable.logo_kodi)?.mutate()?.let { d ->
                    val h = dp(28); val w = if (d.intrinsicHeight > 0) h * d.intrinsicWidth / d.intrinsicHeight else h
                    d.setBounds(0, 0, w, h); setCompoundDrawablesRelative(d, null, null, null)
                }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(12) }
                isClickable = true
                setOnClickListener { showArrSettings { } }
            }, menu.indexOfChild(kodiItem) + 1)
        }
        findViewById<Button>(R.id.saveKodi).setOnClickListener { saveKodiSettings() }
        menuItem(R.id.menuTmdb, R.drawable.ic_search, PAGE_TMDB)
        findViewById<Button>(R.id.saveTmdb).setOnClickListener { saveTmdbSettings() }
        findViewById<Button>(R.id.spLoginButton).setOnClickListener { spotifyLogin() }
        findViewById<Button>(R.id.spLogoutButton).setOnClickListener {
            spotify.logout()
            spStatus.text = "Uitgelogd."
        }
        menuItem(R.id.menuUpdate, R.drawable.ic_update, PAGE_UPDATE)
        // Instellingen meenemen naar een ander toestel (versleuteld met een pincode)
        (findViewById<View>(R.id.menuUpdate).parent as? LinearLayout)?.let { menu ->
            fun row(t: String, onTap: () -> Unit) = menu.addView(TextView(this).apply {
                text = t; textSize = 17f; setTextColor(Color.WHITE)
                setBackgroundColor(0xFF1E1E1E.toInt()); setPadding(dp(18), dp(18), dp(18), dp(18))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(12) }
                isClickable = true; setOnClickListener { onTap() }
            })
            row("🗂   Tabbladen tonen") { chooseTabs() }
            row("⇪   Instellingen exporteren") { exportSettings() }
            row("⇩   Instellingen importeren") { importSettings() }
            row("⇄   Overzetten naar ander toestel") { qrTransfer() }
            row("🖥   Kioskmodus (vast toestel)") { showKioskSettings() }
        }
        findViewById<Button>(R.id.updateSaveButton).setOnClickListener { saveUpdateSettings() }
        findViewById<Button>(R.id.checkUpdateButton).setOnClickListener {
            saveUpdateSettings(close = false)
            checkForUpdate(manual = true)
        }
        updateBanner.setOnClickListener { pendingRelease?.let { startUpdate(it) } }

        buildFritzRows()
        buildDashboard()
        buildMedia()
        buildGroupCards()
        applyTabVisibility()
        selectTab(prefs().getInt(KEY_TAB, 0).let { if (it in hiddenTabs()) visibleTabs().first() else it })

        // Meldingen voor nieuwe versies (achtergrond) + toestemming voor meldingen (Android 13+)
        UpdateCheckJob.ensureChannel(this)
        UpdateCheckJob.schedule(this)
        CameraAlertService.start(this)   // camerameldingen (als aangezet)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        handleInstallIntent(intent)
        handleSpotifyCallback(intent)
        handler.postDelayed({ handleCamLink(intent) }, 300)
        // Gedraaid terwijl een camera groot open stond: weer openen
        savedInstanceState?.getString("cam_full")?.let { e ->
            val n = savedInstanceState.getString("cam_full_name") ?: "Camera"
            handler.postDelayed({ if (!isFinishing) openCamFull(e, n) }, 200)
        }
    }

    /** Onverwacht gestopt? Dan de foutmelding bewaren en bij de volgende start tonen (om te kopiëren). */
    private fun installCrashLogger() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        if (prev?.javaClass?.name?.contains("ThuisbasisCrash") == true) return
        Thread.setDefaultUncaughtExceptionHandler(object : Thread.UncaughtExceptionHandler {
            override fun uncaughtException(t: Thread, e: Throwable) {
                runCatching {
                    val sw = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(sw))
                    val ver = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString("last_crash", "Thuisbasis $ver · ${java.util.Date()} · thread ${t.name}\n${sw.toString().take(6000)}").commit()
                }
                prev?.uncaughtException(t, e)
            }
            override fun toString() = "ThuisbasisCrash"
        })
        val last = getSharedPreferences(PREFS, MODE_PRIVATE).getString("last_crash", null) ?: return
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove("last_crash").apply()
        handler.postDelayed({
            if (isFinishing) return@postDelayed
            SheetAlert(this).setTitle("Thuisbasis stopte onverwacht")
                .setMessage("Kopieer de foutmelding en stuur hem door, dan kan het opgelost worden.\n\n" + last.take(1500))
                .setPositiveButton("Kopiëren") { _, _ ->
                    (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                        .setPrimaryClip(android.content.ClipData.newPlainText("Thuisbasis fout", last))
                    Toast.makeText(this, "Gekopieerd", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Sluiten", null).show()
        }, 1_200)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        camFullOpen?.let { outState.putString("cam_full", it.first); outState.putString("cam_full_name", it.second) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleInstallIntent(intent)
        handleSpotifyCallback(intent)
        handleCamLink(intent)
    }

    /** Geopend via de update-melding: meteen controleren en bijwerken. */
    private fun handleInstallIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(UpdateCheckJob.EXTRA_INSTALL, false) == true) {
            intent.removeExtra(UpdateCheckJob.EXTRA_INSTALL)
            installWhenFound = true
            checkForUpdate(manual = false)
        }
    }

    override fun onDestroy() {
        stopAllCamPlayers()
        installReceiver?.let { runCatching { unregisterReceiver(it) } }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        applyKioskWindow()
        updateKioskMotion(true)
        handler.removeCallbacks(kioskTick); handler.post(kioskTick)
        handler.post(poller)
        handler.post(updatePoller)
        handler.post(receiverPoller)
    }

    // ================= Volumetoetsen → receiver =================
    // Zolang de app open is regelen de volumetoetsen van de telefoon de Denon (als die aan staat).

    @Volatile private var recOn: Boolean? = null
    @Volatile private var recVol: Double? = null
    private var volPendingUntil = 0L
    private var volToast: Toast? = null

    /** Stand van de receiver bijhouden (niet overschrijven vlak na een eigen wijziging). */
    private fun noteReceiver(on: Boolean, vol: Double) {
        recOn = on
        if (!vol.isNaN() && System.currentTimeMillis() > volPendingUntil) recVol = vol
    }

    private val receiverPoller = object : Runnable {
        override fun run() {
            thread {
                val o = runCatching { JSONObject(haRequest("GET", "/api/states/$DASH_RECEIVER", null)) }.getOrNull()
                if (o != null) {
                    val st = o.optString("state")
                    val on = st != "off" && st != "standby" && st != "unavailable"
                    noteReceiver(on, o.optJSONObject("attributes")?.optDouble("volume_level", Double.NaN) ?: Double.NaN)
                }
            }
            handler.postDelayed(this, 15_000L)
        }
    }

    private val sendVolume = Runnable {
        val v = recVol ?: return@Runnable
        thread {
            quietService("media_player/volume_set", JSONObject().put("entity_id", DASH_RECEIVER).put("volume_level", v))
        }
    }

    // ================= Tablet (Tab S10+ e.d.): navigatie links, kaarten in kolommen, smallere bladen =================

    /**
     * Schakelaars altijd in de kleuren van de app (aan = amber), niet in de accentkleur van het toestel.
     * Anders ziet een schakelaar er op de tablet anders uit dan op de telefoon.
     */
    private fun styleSwitch(sw: Switch) {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = ColorStateList(states, intArrayOf(AMBER, 0xFFE0E0E0.toInt()))
        sw.trackTintList = ColorStateList(states, intArrayOf((AMBER and 0x00FFFFFF) or 0x80000000.toInt(), 0xFF5A5A5A.toInt()))
    }

    // ================= Geluidsmodus van de receiver (klein knopje bovenin) =================

    /** Naam in de app → namen zoals de Denon ze kan noemen (eerste = opdracht als hij niet in de lijst staat). */
    private val SOUND_MODES = listOf(
        "Dolby Digital" to listOf("DOLBY DIGITAL", "DOLBY SURROUND", "DOLBY AUDIO"),
        "Dolby Atmos" to listOf("DOLBY ATMOS"),
        "Stereo" to listOf("STEREO"),
        "Multi Ch Stereo" to listOf("MCH STEREO", "MULTI CH STEREO"),
        "Pure Direct" to listOf("PURE DIRECT"),
    )
    private lateinit var soundChip: TextView

    private fun addSoundModeChip() {
        val power = findViewById<View>(R.id.powerButton)
        soundChip = TextView(this).apply {
            text = "♫"
            textSize = 11f
            setTextColor(0xFFCFCFCF.toInt())
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            minWidth = dp(40)
            setPadding(dp(8), dp(5), dp(8), dp(5))
            background = GradientDrawable().apply { setStroke(dp(1), 0xFF555555.toInt()); cornerRadius = dp(12).toFloat() }
            contentDescription = "Geluidsmodus receiver"
            isClickable = true
            setOnClickListener { chooseSoundMode() }
        }
        val parent = power.parent as ViewGroup
        parent.addView(soundChip, parent.indexOfChild(power) + 1, android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END
        ).apply { topMargin = dp(19); marginEnd = dp(108) })
    }

    private fun shortSoundMode(raw: String): String {
        val u = raw.uppercase(NL)
        return when {
            "ATMOS" in u -> "Atmos"
            "PURE" in u -> "Pure"
            "CH IN" in u -> "Multi In"   // MULTI CH IN: meerkanaals-PCM zoals het binnenkomt (bijv. uit Kodi), géén MCH Stereo
            "MCH" in u || "MULTI" in u -> "MCH"
            "DOLBY" in u -> "Dolby"
            "DTS" in u -> "DTS"
            u == "DIRECT" -> "Direct"
            "STEREO" in u -> "Stereo"
            u.isBlank() || u == "NULL" -> "♫"
            else -> raw.take(7)
        }
    }

    private fun showSoundMode(rec: JSONObject?) {
        if (!::soundChip.isInitialized) return
        val on = isOn(rec)
        soundChip.text = if (on) shortSoundMode(attr(rec, "sound_mode_raw", "sound_mode").orEmpty()) else "♫"
        soundChip.alpha = if (on) 1f else 0.4f
    }

    private fun chooseSoundMode() {
        thread {
            val rec = stateOf(DASH_RECEIVER)
            runOnUiThread {
                showSoundMode(rec)
                if (!isOn(rec)) { Toast.makeText(this, "De receiver staat uit", Toast.LENGTH_SHORT).show(); return@runOnUiThread }
                val cur = attr(rec, "sound_mode_raw", "sound_mode").orEmpty().uppercase(NL)
                val idx = SOUND_MODES.indexOfFirst { (_, names) -> names.any { it == cur || (it == "DOLBY ATMOS" && "ATMOS" in cur) } }
                SheetAlert(this)
                    .setTitle("Geluidsmodus" + (attr(rec, "sound_mode_raw", "sound_mode")?.let { " · nu: $it" } ?: ""))
                    .setSingleChoiceItems(SOUND_MODES.map { it.first }.toTypedArray(), idx) { d, i ->
                        d.dismiss()
                        setSoundMode(i, rec)
                    }
                    .setNegativeButton("Annuleren", null)
                    .show()
            }
        }
    }

    private fun setSoundMode(i: Int, rec: JSONObject?) {
        val (label, names) = SOUND_MODES[i]
        val list = rec?.optJSONObject("attributes")?.optJSONArray("sound_mode_list")
            ?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        val inList = list.firstOrNull { m -> names.any { it.equals(m, true) } }
        soundChip.text = "…"
        thread {
            val r = runCatching {
                if (inList != null) {
                    haRequest("POST", "/api/services/media_player/select_sound_mode",
                        JSONObject().put("entity_id", DASH_RECEIVER).put("sound_mode", inList).toString())
                } else {
                    // Niet in de lijst van de integratie: rechtstreeks als Denon-opdracht (MS…)
                    val cmd = "/goform/formiPhoneAppDirect.xml?MS" + java.net.URLEncoder.encode(names.first(), "UTF-8").replace("+", "%20")
                    haRequest("POST", "/api/services/denonavr/get_command",
                        JSONObject().put("entity_id", DASH_RECEIVER).put("command", cmd).toString())
                }
            }
            Thread.sleep(2_500)
            val now = stateOf(DASH_RECEIVER)
            runOnUiThread {
                showSoundMode(now)
                val got = attr(now, "sound_mode_raw", "sound_mode").orEmpty()
                val msg = r.exceptionOrNull()?.let { "$label lukt niet: ${it.message}" }
                    ?: if (got.isNotEmpty() && names.none { got.uppercase(NL).contains(it.substringBefore(' ')) })
                        "$label gevraagd; de receiver staat op $got (hangt af van het geluid dat binnenkomt)"
                    else "Geluidsmodus: $label"
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private val isTablet get() = resources.configuration.smallestScreenWidthDp >= 600

    /** Onderbladen op een tablet niet over de hele breedte, maar gecentreerd en max. 720 dp breed. */
    private fun sheetWidth(): Int =
        if (isTablet) minOf(resources.displayMetrics.widthPixels, dp(720)) else ViewGroup.LayoutParams.MATCH_PARENT

    private fun applyTabletLayout() {
        val root = findViewById<LinearLayout>(R.id.root)
        val tabBar = findViewById<View>(R.id.tabHa).parent as LinearLayout
        val content = root.getChildAt(1)
        // Lijnen en kaartenlijsten vervangen door kolom-lijsten (zelfde id, dus de rest van de app merkt niets)
        listOf(R.id.dashList, R.id.groupList, R.id.vmList, R.id.fritzList).forEach { id ->
            val old = findViewById<LinearLayout>(id)
            val parent = old.parent as ViewGroup
            val i = parent.indexOfChild(old)
            val m = ColumnLayout(this, dp(10)).apply {
                this.id = id
                orientation = LinearLayout.VERTICAL
                setPadding(old.paddingLeft, old.paddingTop, old.paddingRight, old.paddingBottom)
            }
            parent.removeViewAt(i)
            parent.addView(m, i, old.layoutParams)
        }
        // Tabbladen als smalle balk links i.p.v. onderin
        root.removeView(tabBar)
        root.removeViewAt(2)   // de lijn boven de tabbladen
        root.removeView(content)
        tabBar.orientation = LinearLayout.VERTICAL
        tabBar.setPadding(0, dp(12), 0, dp(12))
        for (i in 0 until tabBar.childCount) {
            val c = tabBar.getChildAt(i)
            c.layoutParams = if (c is LinearLayout) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(84)).apply { bottomMargin = dp(4) }
            else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0)   // scheidingslijntjes weg
        }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(tabBar, LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(View(this@MainActivity).apply { setBackgroundColor(0xFF2A2A2A.toInt()) },
                LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(content, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /**
     * Gewone vensters (keuzelijsten, vragen, invulvensters) als onderblad: onderaan het scherm,
     * met een streepje bovenaan, en omlaag te vegen om te sluiten, net als de andere bladen.
     */
    inner class SheetAlert(c: Context) : AlertDialog.Builder(c) {
        private var cancelable = true
        override fun setCancelable(cancelable: Boolean): AlertDialog.Builder { this.cancelable = cancelable; return super.setCancelable(cancelable) }
        override fun create(): AlertDialog {
            val d = super.create()
            d.window?.let { w ->
                w.setBackgroundDrawable(GradientDrawable().apply {
                    setColor(0xFF1E1E1E.toInt())
                    cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f)
                })
                w.setGravity(Gravity.BOTTOM)
                w.setLayout(sheetWidth(), ViewGroup.LayoutParams.WRAP_CONTENT)
                if (cancelable) {
                    (w.decorView as? android.widget.FrameLayout)?.addView(View(this@MainActivity).apply {
                        background = GradientDrawable().apply { setColor(0xFF555555.toInt()); cornerRadius = dp(2).toFloat() }
                    }, android.widget.FrameLayout.LayoutParams(dp(40), dp(4), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(8) })
                    w.callback = DialogSwipe(d, w.callback)
                }
            }
            return d
        }
    }

    /** Dialoog/onderblad waarin de volumeknoppen van de telefoon gewoon de receiver blijven regelen. */
    private fun sheet(): Dialog = object : Dialog(this) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                return this@MainActivity.dispatchKeyEvent(event)
            }
            return super.dispatchKeyEvent(event)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val up = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        val down = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        // Speelt er muziek op deze telefoon zelf, dan regelen de knoppen gewoon het telefoonvolume
        val phonePlaying = runCatching { localPlayer?.isPlaying == true }.getOrDefault(false)
        if ((up || down) && !phonePlaying && settingsPanel.visibility != View.VISIBLE && recOn == true && recVol != null) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val v = ((recVol ?: 0.0) + if (up) 0.02 else -0.02).coerceIn(0.0, 1.0)
                recVol = v
                volPendingUntil = System.currentTimeMillis() + 4_000
                volToast?.cancel()
                volToast = Toast.makeText(this, "Receiver: ${Math.round(v * 100)}%", Toast.LENGTH_SHORT).also { it.show() }
                // Even wachten zodat ingedrukt houden niet tientallen opdrachten stuurt
                handler.removeCallbacks(sendVolume)
                handler.postDelayed(sendVolume, 250)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onPause() {
        super.onPause()
        // Camerabeeld en -geluid nooit op de achtergrond laten doorspelen (o.a. kiosk: scherm uit/dimmen)
        if (!isChangingConfigurations) stopAllCamPlayers() else camPlayers.toList().forEach { runCatching { it.release() } }.also { camPlayers.clear() }
        handler.removeCallbacks(kioskTick)
        updateKioskMotion(false)
        handler.removeCallbacks(poller)
        handler.removeCallbacks(updatePoller)
        handler.removeCallbacks(receiverPoller)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (settingsPanel.visibility == View.VISIBLE) {
            when (settingsPage) {
                PAGE_MENU -> showSettings(false)
                PAGE_HA, PAGE_PVE, PAGE_FRITZ, PAGE_SPOTIFY, PAGE_MUSIC, PAGE_KODI, PAGE_TMDB -> showSettingsPage(PAGE_API)
                else -> showSettingsPage(PAGE_MENU)
            }
        } else if (kioskOn()) {
            // Kioskmodus: op het hoofdscherm doet Terug niets (vensters en menu's sluiten wel gewoon)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    // ================= Kioskmodus (vast toestel aan de muur) =================
    private fun kioskOn() = prefs().getBoolean("kiosk", false)
    /** Dimmen: 0 = uit, 1 = alleen 's nachts (23–7 u), 2 = altijd na 1 minuut zonder aanraking. */
    private fun kioskDimMode() = prefs().getInt("kiosk_dim_mode", if (prefs().getBoolean("kiosk_dim", true)) 1 else 0)
    /** Oplichten als de telefoon bewogen wordt (bewegingssensor). */
    private fun kioskMotion() = prefs().getBoolean("kiosk_motion", true)
    private var kioskAccel: android.hardware.SensorEventListener? = null

    /** Bewegingssensor aan zolang de kioskmodus aan staat (en de optie gekozen is). */
    private fun updateKioskMotion(active: Boolean) {
        val sm = getSystemService(Context.SENSOR_SERVICE) as android.hardware.SensorManager
        kioskAccel?.let { sm.unregisterListener(it) }; kioskAccel = null
        if (!active || !kioskOn() || !kioskMotion() || kioskDimMode() == 0) return
        val acc = sm.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER) ?: return
        var base = -1f
        kioskAccel = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(e: android.hardware.SensorEvent) {
                val mag = kotlin.math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
                if (base < 0) { base = mag; return }
                // Rust = alleen zwaartekracht; een duidelijke afwijking = de telefoon wordt bewogen of aangetikt
                if (kotlin.math.abs(mag - base) > 0.7f) {
                    kioskLastTouch = System.currentTimeMillis()
                    if (kioskDimmed) runOnUiThread { setKioskBrightness(false) }
                }
                base = base * 0.9f + mag * 0.1f
            }
            override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
        }
        sm.registerListener(kioskAccel, acc, android.hardware.SensorManager.SENSOR_DELAY_UI)
    }
    @Volatile private var kioskLastTouch = System.currentTimeMillis()
    private var kioskDimmed = false

    /** Thuisbasis wel/niet als startscherm aanbieden (thuisknop → Thuisbasis, en starten na een herstart). */
    private fun setKioskHome(on: Boolean) {
        packageManager.setComponentEnabledSetting(
            android.content.ComponentName(this, "$packageName.KioskHome"),
            if (on) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            android.content.pm.PackageManager.DONT_KILL_APP,
        )
    }

    private fun isCharging(): Boolean {
        val i = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (i?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    /** Statusbalk weg (navigatieknoppen blijven), scherm aan tijdens laden. */
    private fun applyKioskWindow() {
        val on = kioskOn()
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let { c ->
                if (on) {
                    c.hide(android.view.WindowInsets.Type.statusBars())
                    c.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else c.show(android.view.WindowInsets.Type.statusBars())
            }
        } else {
            @Suppress("DEPRECATION")
            if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
            else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
        if (on && isCharging()) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Elke 5 s: scherm-aan bijwerken (lader erin/eruit) en dimmen na 1 minuut zonder aanraking of beweging. */
    private val kioskTick: Runnable = object : Runnable {
        override fun run() {
            if (!kioskOn()) { if (kioskDimmed) setKioskBrightness(false); return }
            applyKioskWindow()
            val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            val night = h >= 23 || h < 7
            val idle = System.currentTimeMillis() - kioskLastTouch > 60_000
            val mode = kioskDimMode()
            setKioskBrightness(idle && (mode == 2 || (mode == 1 && night)))
            handler.postDelayed(this, 5_000)
        }
    }

    /** Hoe donker: 0 = donker, 1 = zeer donker, 2 = bijna zwart (zwarte laag over het beeld). */
    private fun kioskDarkness() = prefs().getInt("kiosk_darkness", 1)
    private var kioskOverlay: View? = null

    private fun setKioskBrightness(dim: Boolean) {
        if (dim == kioskDimmed) return
        kioskDimmed = dim
        window.attributes = window.attributes.apply {
            // 0 = laagste stand die het scherm aankan
            screenBrightness = if (dim) 0f else android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        val decor = window.decorView as ViewGroup
        if (dim) {
            val alpha = when (kioskDarkness()) { 0 -> 0.45f; 2 -> 0.93f; else -> 0.78f }
            val o = kioskOverlay ?: View(this).apply {
                setBackgroundColor(Color.BLACK)
                isClickable = true
                // Eerste aanraking maakt alleen helder; drukt niet per ongeluk op een knop eronder
                setOnTouchListener { _, ev ->
                    if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                        kioskLastTouch = System.currentTimeMillis(); setKioskBrightness(false)
                    }
                    true
                }
            }.also { kioskOverlay = it }
            o.alpha = alpha
            if (o.parent == null) decor.addView(o, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        } else kioskOverlay?.let { decor.removeView(it) }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        kioskLastTouch = System.currentTimeMillis()
        if (kioskDimmed) setKioskBrightness(false)
    }

    private fun showKioskSettings() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(TextView(this).apply {
            text = "Voor een toestel dat vast aan de muur of op de kast staat:\n" +
                "• Thuisbasis wordt het startscherm: de thuisknop brengt je terug, en na een herstart start hij vanzelf\n" +
                "• Statusbalk weg; de navigatieknoppen (ook Terug) blijven\n" +
                "• Scherm blijft aan zolang het toestel laadt\n" +
                "• Terug op het hoofdscherm sluit de app niet\n" +
                "• Na 1 minuut zonder aanraking flink gedimd; aanraken of de telefoon bewegen maakt hem weer helder"
            textSize = 13f; setTextColor(0xFFB0B0B0.toInt())
        })
        box.addView(TextView(this).apply {
            text = "Dimmen na 1 minuut zonder aanraking"; textSize = 14f; setTextColor(Color.WHITE); setPadding(0, dp(14), 0, 0)
        })
        val dimGroup = android.widget.RadioGroup(this)
        listOf("Niet dimmen", "Alleen 's nachts (23–7 u)", "Altijd").forEachIndexed { i, t ->
            dimGroup.addView(android.widget.RadioButton(this).apply { id = 100 + i; text = t; setTextColor(0xFFDDDDDD.toInt()) })
        }
        dimGroup.check(100 + kioskDimMode())
        box.addView(dimGroup)
        box.addView(TextView(this).apply {
            text = "Hoe donker"; textSize = 14f; setTextColor(Color.WHITE); setPadding(0, dp(10), 0, 0)
        })
        val darkGroup = android.widget.RadioGroup(this).apply { orientation = android.widget.RadioGroup.HORIZONTAL }
        listOf("Donker", "Zeer donker", "Bijna zwart").forEachIndexed { i, t ->
            darkGroup.addView(android.widget.RadioButton(this).apply { id = 200 + i; text = t; setTextColor(0xFFDDDDDD.toInt()) })
        }
        darkGroup.check(200 + kioskDarkness())
        box.addView(darkGroup)
        val motion = android.widget.CheckBox(this).apply {
            text = "Oplichten als de telefoon bewogen of aangetikt wordt"
            isChecked = kioskMotion(); setTextColor(Color.WHITE); setPadding(0, dp(6), 0, 0)
        }
        box.addView(motion)
        val on = kioskOn()
        SheetAlert(this).setTitle("Kioskmodus · ${if (on) "aan" else "uit"}").setView(box)
            .setPositiveButton(if (on) "Instellingen opslaan" else "Aanzetten") { _, _ ->
                prefs().edit().putBoolean("kiosk", true)
                    .putInt("kiosk_dim_mode", (dimGroup.checkedRadioButtonId - 100).coerceIn(0, 2))
                    .putBoolean("kiosk_motion", motion.isChecked)
                    .putInt("kiosk_darkness", (darkGroup.checkedRadioButtonId - 200).coerceIn(0, 2)).apply()
                setKioskHome(true)
                applyKioskWindow()
                updateKioskMotion(true)
                handler.removeCallbacks(kioskTick); handler.post(kioskTick)
                if (!on) SheetAlert(this).setTitle("Nog één stap")
                    .setMessage("Kies in het volgende scherm Thuisbasis als startscherm (standaard-app voor ‘Startscherm’).")
                    .setPositiveButton("Verder") { _, _ ->
                        runCatching { startActivity(Intent(android.provider.Settings.ACTION_HOME_SETTINGS)) }
                            .onFailure { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) }
                    }.show()
            }
            .setNegativeButton(if (on) "Uitzetten" else "Annuleren") { _, _ ->
                if (!on) return@setNegativeButton
                prefs().edit().putBoolean("kiosk", false).apply()
                setKioskHome(false)
                setKioskBrightness(false)
                updateKioskMotion(false)
                applyKioskWindow()
                Toast.makeText(this, "Kioskmodus uit. Kies eventueel je gewone startscherm weer.", Toast.LENGTH_LONG).show()
                runCatching { startActivity(Intent(android.provider.Settings.ACTION_HOME_SETTINGS)) }
            }
            .show()
    }

    // ================= Tabbladen =================

    // ================= Netwerk (UniFi): alle apparaten met IP, wifi-band en snelheid =================
    private lateinit var netPanel: View
    private lateinit var tabNet: View
    private lateinit var netList: LinearLayout
    private lateinit var netStatus: TextView
    private var netFilter = 0            // 0 = alles, 1 = wifi, 2 = kabel
    private var netSort = 0              // 0 = naam, 1 = IP, 2 = snelheid
    @Volatile private var netBusy = false
    private var netLoadedAt = 0L
    private var netClients: List<UnifiApi.Client> = emptyList()
    private var netLive: List<TextView> = emptyList()
    private var netListAt = 0L
    private val unifi by lazy {
        UnifiApi({ prefs().getString("unifi_host", "")!! }, { prefs().getString("unifi_user", "")!! }, { prefs().getString("unifi_pass", "")!! })
    }

    /** Tabblad + paneel in code (zelfde opmaak als de andere), en de instelling onder ⚙ → API's. */
    private fun buildNetTab() {
        val bar = findViewById<View>(R.id.tabHa).parent as LinearLayout
        bar.addView(View(this).apply { setBackgroundColor(0xFF333333.toInt()) }, LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT))
        tabNet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            isClickable = true; isFocusable = true
            addView(ImageView(this@MainActivity).apply { setImageResource(R.drawable.ic_tab_net); contentDescription = "Netwerk" },
                LinearLayout.LayoutParams(dp(34), dp(34)))
            addView(TextView(this@MainActivity).apply { text = "Netwerk"; textSize = 11f; setTextColor(Color.WHITE); setPadding(0, dp(2), 0, 0); gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setOnClickListener { selectTab(TAB_NET) }
        }
        bar.addView(tabNet, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        val content = findViewById<View>(R.id.settingsButton).parent as ViewGroup
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(16)) }
        inner.addView(TextView(this).apply {
            text = "Netwerk"; textSize = 28f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(12))
        })
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, dp(6)) }
        inner.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        val chipViews = mutableListOf<TextView>()
        fun paint() {
            val sel = listOf(netFilter == 0, netFilter == 1, netFilter == 2, netSort == 1, netSort == 2)
            chipViews.forEachIndexed { i, c ->
                c.setTextColor(if (sel[i]) 0xFF0B2430.toInt() else Color.WHITE)
                (c.background as GradientDrawable).setColor(if (sel[i]) 0xFF18BCF2.toInt() else 0xFF2A2A2A.toInt())
            }
        }
        listOf("Alles", "Wifi", "Kabel", "Op IP", "Op snelheid").forEachIndexed { i, t ->
            val c = TextView(this).apply {
                text = t; textSize = 13f; setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = GradientDrawable().apply { cornerRadius = dp(16).toFloat() }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
                isClickable = true
                setOnClickListener {
                    when (i) { 0, 1, 2 -> netFilter = i; 3 -> netSort = if (netSort == 1) 0 else 1; else -> netSort = if (netSort == 2) 0 else 2 }
                    paint(); showNet()
                }
            }
            chipViews.add(c); chips.addView(c)
        }
        paint()
        // Live verkeer: internet (WAN) en tv (apparaten in het TV-netwerk, VLAN 7)
        netLive = List(2) { idx ->
            TextView(this).apply {
                textSize = 13f; setTextColor(Color.WHITE); maxLines = 3
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply { setColor(0xFF1E1E1E.toInt()); cornerRadius = dp(12).toFloat() }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (idx > 0) marginStart = dp(8) }
                text = if (idx == 0) "🌐 Internet\n—" else "📺 TV (VLAN 7)\n—"
                // Lang drukken: wat UniFi precies meldt (om te zien waar de snelheden staan)
                setOnLongClickListener {
                    thread {
                        val r = runCatching { unifi.rateDiagnose() }
                        runOnUiThread {
                            SheetAlert(this@MainActivity).setTitle("UniFi-snelheden (B/s)")
                                .setMessage(r.getOrElse { "Mislukt: ${it.message}" }).setPositiveButton("OK", null).show()
                        }
                    }
                    true
                }
            }
        }
        inner.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, dp(4))
            netLive.forEach { addView(it) }
        })
        netStatus = TextView(this).apply { textSize = 13f; setTextColor(0xFFB0B0B0.toInt()); setPadding(0, dp(4), 0, dp(6)) }
        inner.addView(netStatus)
        netList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        inner.addView(netList)
        netPanel = ScrollView(this).apply { visibility = View.GONE; addView(inner) }
        content.addView(netPanel, content.indexOfChild(findViewById(R.id.settingsButton)),
            android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // ⚙ → API's → gezien-status van de gedeelde Kodi-bibliotheek op de NAS
        findViewById<LinearLayout>(R.id.apiMenu).addView(TextView(this).apply {
            text = "Kodi-bibliotheek op NAS"; textSize = 17f; setTextColor(Color.WHITE)
            setBackgroundColor(0xFF1E1E1E.toInt()); setPadding(dp(18), dp(18), dp(18), dp(18))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
            isClickable = true; setOnClickListener { showKodiLibSettings() }
        })
        // ⚙ → API's → Kodi op de TV+-ontvanger
        findViewById<LinearLayout>(R.id.apiMenu).addView(TextView(this).apply {
            text = "Kodi op TV+ woonkamer"; textSize = 17f; setTextColor(Color.WHITE)
            setBackgroundColor(0xFF1E1E1E.toInt()); setPadding(dp(18), dp(18), dp(18), dp(18))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
            isClickable = true; setOnClickListener { showKodiTvSettings() }
        })
        // ⚙ → API's → UniFi
        findViewById<LinearLayout>(R.id.apiMenu).addView(TextView(this).apply {
            text = "UniFi (netwerk)"; textSize = 17f; setTextColor(Color.WHITE)
            setBackgroundColor(0xFF1E1E1E.toInt()); setPadding(dp(18), dp(18), dp(18), dp(18))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
            isClickable = true; setOnClickListener { showUnifiSettings() }
        })
    }

    // ================= Camera's (via Home Assistant: Reolink, Dahua, en straks Frigate) =================
    private lateinit var camPanel: View
    private lateinit var tabCam: View
    private lateinit var camList: LinearLayout
    private lateinit var camStatus: TextView
    private lateinit var camNotifyBtn: TextView
    private lateinit var camEvents: LinearLayout
    private val camPortraitOnly = mutableListOf<View>()
    private var camFullOpen: Pair<String, String>? = null
    private fun landscape() = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    /** Eén camera (per apparaat): klein beeld van de lichte stream, groot beeld van de scherpe. */
    private class CamSensor(val id: String, val name: String, val kind: String, val on: Boolean)
    private class Cam(val dev: String, val name: String, val thumb: String, val full: String, val sensors: List<CamSensor>,
                      val frigateId: String = "", val frigateCam: String = "")
    private class CamCard(val img: ImageView, val sub: TextView)
    @Volatile private var cams: List<Cam> = emptyList()
    private val camCards = HashMap<String, CamCard>()
    @Volatile private var camBusy = false
    private var camListAt = 0L
    private var camEventsAt = 0L
    private val camLastSeen = HashMap<String, Long>()   // sensor → laatste keer "aan"

    /** Soort detectie uit de naam/het id van een sensor. Null = niet interessant. */
    private fun camKind(text: String): String? {
        val t = text.lowercase(NL)
        return when {
            listOf("person", "persoon", "human", "mens").any { it in t } -> "persoon"
            listOf("vehicle", "voertuig", "auto ").any { it in t } -> "voertuig"
            listOf("animal", "dier", "dog", "hond", "cat ", "kat", "bird", "vogel").any { it in t } -> "dier"
            listOf("package", "pakket").any { it in t } -> "pakket"
            listOf("motion", "beweging").any { it in t } -> "beweging"
            else -> null
        }
    }
    private fun camIcon(kind: String) = when (kind) { "persoon" -> "👤"; "voertuig" -> "🚗"; "dier" -> "🐾"; "pakket" -> "📦"; else -> "〰" }

    private fun buildCamTab() {
        // Oude rechtstreekse Reolink-instellingen (met camerawachtwoord) opruimen: beeld komt nu uit Frigate
        prefs().all.keys.filter { k -> listOf("cam_host_", "cam_user_", "cam_pass_", "cam_main_").any { k.startsWith(it) } }
            .takeIf { it.isNotEmpty() }?.let { ks -> prefs().edit().apply { ks.forEach { remove(it) } }.apply() }
        val bar = findViewById<View>(R.id.tabHa).parent as LinearLayout
        bar.addView(View(this).apply { setBackgroundColor(0xFF333333.toInt()) }, LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT))
        tabCam = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            isClickable = true; isFocusable = true
            addView(ImageView(this@MainActivity).apply { setImageResource(R.drawable.ic_tab_cam); contentDescription = "Camera's" },
                LinearLayout.LayoutParams(dp(34), dp(34)))
            addView(TextView(this@MainActivity).apply { text = "Camera's"; textSize = 11f; setTextColor(Color.WHITE); setPadding(0, dp(2), 0, 0); gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setOnClickListener { selectTab(TAB_CAM) }
        }
        bar.addView(tabCam, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        val content = findViewById<View>(R.id.settingsButton).parent as ViewGroup
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(16)) }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(12)) }
        head.addView(TextView(this).apply {
            text = "Camera's"; textSize = 28f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        camNotifyBtn = TextView(this).apply {
            text = "🔔 Meldingen"; textSize = 14f; setTextColor(Color.WHITE)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xFF2A2A2A.toInt()) }
            isClickable = true
            setOnClickListener { showCamNotifySettings() }
        }
        inner.addView(head)
        // Meldingen-knop onder de titel (rechtsboven staan de algemene knoppen van de app)
        camStatus = TextView(this).apply {
            textSize = 13f; setTextColor(0xFFB0B0B0.toInt())
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(10))
            addView(camStatus); addView(camNotifyBtn)
        }
        inner.addView(statusRow)
        camList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        inner.addView(camList)
        val evTitle = TextView(this).apply {
            text = "Recente detecties"; textSize = 18f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(18), 0, dp(6))
        }
        inner.addView(evTitle)
        camEvents = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        inner.addView(camEvents)
        camPortraitOnly.addAll(listOf(head, statusRow, evTitle, camEvents))
        if (landscape()) {
            camPortraitOnly.forEach { it.visibility = View.GONE }
            inner.setPadding(0, 0, 0, 0)
        }
        camPanel = ScrollView(this).apply { visibility = View.GONE; addView(inner) }
        content.addView(camPanel, content.indexOfChild(findViewById(R.id.settingsButton)),
            android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** Beeld van een HA-camera (camera_proxy), met dezelfde route/token als de rest. */
    private fun haBitmap(path: String, maxW: Int): android.graphics.Bitmap? {
        fun at(base: String): android.graphics.Bitmap? {
            val c = URL(base + path).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 5_000; c.readTimeout = 10_000
                c.setRequestProperty("Authorization", "Bearer ${haToken()}")
                if (c.responseCode !in 200..299) return null
                val bytes = c.inputStream.use { it.readBytes() }
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                var sample = 1
                while (o.outWidth / (sample * 2) >= maxW) sample *= 2
                return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            } finally { c.disconnect() }
        }
        val base = haBase()
        return try { at(base) } catch (e: java.io.IOException) {
            listOf(haLocalUrl(), haUrl()).firstOrNull { it.isNotEmpty() && it != base }?.let { runCatching { at(it) }.getOrNull() }
        }
    }

    private fun refreshCams(force: Boolean) {
        if (haToken().isEmpty()) { camStatus.text = "Vul de Home Assistant-gegevens in via ⚙"; return }
        if (camBusy) return
        camBusy = true
        val now = System.currentTimeMillis()
        val reloadList = force || cams.isEmpty() || now - camListAt > 15_000
        val reloadEvents = force || now - camEventsAt > 60_000
        thread {
            try {
                if (reloadList) {
                    cams = loadCams(); camListAt = System.currentTimeMillis()
                    runOnUiThread { showCams() }
                }
                if (reloadEvents) {
                    val ev = loadCamEvents(); camEventsAt = System.currentTimeMillis()
                    camEventBase = haBase()
                    runOnUiThread { showCamEvents(ev); updateCamSubs() }
                }
                // Beelden verversen (klein, lichte stream)
                val w = resources.displayMetrics.widthPixels
                cams.forEach { c ->
                    val bmp = runCatching { haBitmap("/api/camera_proxy/${c.thumb}", w) }.getOrNull()
                    if (bmp != null) runOnUiThread { camCards[c.dev]?.img?.setImageBitmap(bmp) }
                }
                runOnUiThread { camStatus.text = if (cams.isEmpty()) "Geen camera's gevonden in Home Assistant" else haRouteLabel() }
            } catch (e: Exception) {
                runOnUiThread { camStatus.text = "Geen verbinding:\n${e.message ?: e.javaClass.simpleName}" }
            } finally { camBusy = false }
        }
    }

    /** Alle camera's in HA, per apparaat samengevoegd, met hun detectiesensoren. */
    private fun loadCams(): List<Cam> {
        val tpl = """
            {%- set ns = namespace(out=[]) -%}
            {%- set only = integration_entities('frigate') -%}
            {#- Kopieën voor het Pi-schermpje (camera.*_pi) niet tonen -#}
            {%- for c in states.camera if c.entity_id in only and 'birdseye' not in c.entity_id and not c.entity_id.endswith('_pi') -%}
              {%- set dev = device_id(c.entity_id) -%}
              {%- set s = namespace(l=[]) -%}
              {%- if dev -%}
                {%- for e in device_entities(dev) if e.startswith('binary_sensor.') -%}
                  {%- set s.l = s.l + [{'id': e, 'name': state_attr(e, 'friendly_name') or e, 'dc': state_attr(e, 'device_class') or '', 'state': states(e)}] -%}
                {%- endfor -%}
              {%- endif -%}
              {%- set ns.out = ns.out + [{'id': c.entity_id, 'name': c.attributes.friendly_name or c.entity_id, 'dev': dev or c.entity_id,
                   'devname': ((device_attr(dev, 'name_by_user') or device_attr(dev, 'name')) if dev else '') or '', 'state': c.state, 'sensors': s.l,
                   'cid': c.attributes.client_id or '', 'cname': c.attributes.camera_name or ''}] -%}
            {%- endfor -%}
            {{ ns.out | to_json }}
        """.trimIndent()
        val arr = JSONArray(haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString()))
        data class Raw(val id: String, val name: String, val dev: String, val devName: String, val sensors: List<CamSensor>, val ok: Boolean,
                       val cid: String = "", val cname: String = "")
        val raws = (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
            val ss = o.optJSONArray("sensors") ?: JSONArray()
            val sens = (0 until ss.length()).mapNotNull { i ->
                val s = ss.getJSONObject(i)
                val id = s.optString("id")
                // Alleen echte detecties (geen "video verloren", "sabotage" e.d.)
                val kind = camKind(id + " " + s.optString("name") + " " + s.optString("dc")) ?: return@mapNotNull null
                if (listOf("loss", "blind", "tamper", "audio", "alarm_local").any { it in id }) return@mapNotNull null
                CamSensor(id, s.optString("name"), kind, s.optString("state") == "on")
            }
            Raw(o.optString("id"), o.optString("name"), o.optString("dev"), o.optString("devname"), sens, o.optString("state") != "unavailable",
                o.optString("cid"), o.optString("cname"))
        }
        val hidden = prefs().getString("cam_hidden", "")!!.split(',').filter { it.isNotEmpty() }.toSet()
        return raws.groupBy { it.dev }.mapNotNull { (dev, list) ->
            val avail = list.filter { it.ok }.ifEmpty { list }
            val light = Regex("sub|vloeiend|fluent|low|klein")
            val sharp = Regex("main|helder|clear|high|hoofd")
            val thumb = avail.firstOrNull { light.containsMatchIn(it.id) } ?: avail.first()
            val full = avail.firstOrNull { sharp.containsMatchIn(it.id) } ?: avail.firstOrNull { it !== thumb } ?: thumb
            val name = list.first().devName.ifEmpty { list.first().name }
            if (thumb.id in hidden) null
            else Cam(dev, name, thumb.id, full.id, list.flatMap { it.sensors }.distinctBy { it.id },
                list.firstOrNull { it.cid.isNotEmpty() }?.cid ?: "", list.firstOrNull { it.cname.isNotEmpty() }?.cname ?: "")
        }.sortedBy { it.name.lowercase(NL) }
    }

    private fun showCams() {
        val keep = cams.map { it.dev }.toSet()
        if (camCards.keys != keep) {
            camList.removeAllViews(); camCards.clear()
            cams.forEach { c ->
                val land = landscape()
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    if (land) setBackgroundColor(Color.BLACK)
                    else background = GradientDrawable().apply { setColor(0xFF1E1E1E.toInt()); cornerRadius = dp(16).toFloat() }
                    if (!land) setPadding(dp(10), dp(10), dp(10), dp(12))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = if (land) dp(4) else dp(12) }
                    isClickable = true
                }
                val img = ImageView(this).apply {
                    // Staand: kaart 16:9; liggend: het hele beeld in de beschikbare hoogte
                    scaleType = if (land) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply { setColor(Color.BLACK); cornerRadius = if (land) 0f else dp(12).toFloat() }
                    clipToOutline = true
                }
                val h = if (land) {
                    // schermhoogte min de tabbladbalk (liggend op een telefoon) en de statusbalk
                    val bar = (tabHa.parent as View).height.takeIf { it > 0 && !isTablet } ?: if (isTablet) 0 else dp(70)
                    resources.displayMetrics.heightPixels - bar - dp(28)
                } else (resources.displayMetrics.widthPixels - dp(52)) * 9 / 16
                card.addView(img, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h))
                val nameView = TextView(this).apply {
                    text = c.name; textSize = 18f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                    setPadding(dp(4), dp(8), dp(4), 0)
                }
                val sub = TextView(this).apply { textSize = 13f; setTextColor(0xFF9A9A9A.toInt()); setPadding(dp(4), dp(2), dp(4), 0) }
                if (!land) { card.addView(nameView); card.addView(sub) }
                card.setOnClickListener { openCamFull(c.full, c.name) }
                card.setOnLongClickListener { camMenu(c); true }
                camList.addView(card)
                camCards[c.dev] = CamCard(img, sub)
            }
        }
        updateCamSubs()
    }

    /** Onder elk beeld: wat er nu gedetecteerd wordt, anders de laatste detectie. */
    private fun updateCamSubs() {
        val fmt = java.text.SimpleDateFormat("HH:mm", NL)
        val day = java.text.SimpleDateFormat("EEE HH:mm", NL)
        cams.forEach { c ->
            val card = camCards[c.dev] ?: return@forEach
            val smart = c.sensors.filter { it.kind != "beweging" }.ifEmpty { c.sensors }
            val now = smart.filter { it.on }
            if (now.isNotEmpty()) {
                card.sub.text = now.joinToString("  ") { "${camIcon(it.kind)} ${it.kind}" } + "  ·  nu"
                card.sub.setTextColor(0xFFEF5350.toInt())
            } else {
                val last = smart.mapNotNull { s -> camLastSeen[s.id]?.let { s to it } }.maxByOrNull { it.second }
                card.sub.setTextColor(0xFF9A9A9A.toInt())
                card.sub.text = last?.let { (s, t) ->
                    val today = android.text.format.DateUtils.isToday(t)
                    "Laatst: ${camIcon(s.kind)} ${s.kind} om ${(if (today) fmt else day).format(java.util.Date(t))}"
                } ?: if (smart.isEmpty()) "Geen detectiesensoren" else "Geen detecties in de afgelopen 24 uur"
            }
        }
    }

    /** Alle camera-videospelers en -vensters: altijd stoppen als de app niet meer op de voorgrond is. */
    private val camPlayers = mutableSetOf<androidx.media3.exoplayer.ExoPlayer>()
    private val camDialogs = mutableSetOf<Dialog>()
    private fun stopAllCamPlayers() {
        camPlayers.toList().forEach { runCatching { it.release() } }
        camPlayers.clear()
        camDialogs.toList().forEach { runCatching { it.dismiss() } }
        camDialogs.clear()
    }

    /** Geluid bij camerabeeld: standaard uit, één tik zet het aan (geldt zolang de app open is). */
    private var camSoundOn = false
    private fun soundButton(getPlayer: () -> androidx.media3.exoplayer.ExoPlayer?) = TextView(this).apply {
        val bg = GradientDrawable().apply { cornerRadius = dp(24).toFloat() }
        fun paint() {
            text = if (camSoundOn) "🔊  Geluid aan" else "🔇  Geluid uit"
            bg.setColor(if (camSoundOn) 0xCC2E7D32.toInt() else 0xCC333333.toInt())
        }
        background = bg
        paint(); textSize = 16f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(18), dp(10), dp(20), dp(10))
        isClickable = true
        setOnClickListener {
            camSoundOn = !camSoundOn
            getPlayer()?.volume = if (camSoundOn) 1f else 0f
            paint()
        }
    }

    private class CamEvent(val time: Long, val cam: Cam, val sensor: CamSensor,
                           val frigateEvent: String? = null, val hasClip: Boolean = false, val thumb: android.graphics.Bitmap? = null,
                           val endTime: Long = 0L)

    /** Frigate-gebeurtenissen (afgelopen 24 uur) via de Frigate-integratie in HA: met miniatuur, clip en snapshot. */
    private fun loadFrigateEvents(): List<CamEvent>? {
        val fc = cams.filter { it.frigateId.isNotEmpty() && it.frigateCam.isNotEmpty() }
        if (fc.isEmpty()) return null
        val after = System.currentTimeMillis() / 1000 - 24 * 3600
        val out = ArrayList<CamEvent>()
        fc.groupBy { it.frigateId }.forEach { (cid, list) ->
            val res = HaStats(haBase(), haToken()).ws(JSONObject().put("type", "frigate/events/get").put("instance_id", cid)
                .put("cameras", JSONArray(list.map { it.frigateCam })).put("after", after).put("limit", 40))
            val arr = when (val r = res.opt("result")) {
                is JSONArray -> r
                is String -> JSONArray(r)
                else -> JSONArray()
            }
            for (i in 0 until arr.length()) {
                val e = arr.getJSONObject(i)
                val cam = list.firstOrNull { it.frigateCam == e.optString("camera") } ?: continue
                val label = e.optString("label")
                val kind = camKind(label) ?: label
                val thumb = e.optString("thumbnail").takeIf { it.isNotEmpty() }?.let { b ->
                    runCatching { android.util.Base64.decode(b, android.util.Base64.DEFAULT).let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()
                }
                val t = (e.optDouble("start_time", 0.0) * 1000).toLong()
                out.add(CamEvent(t, cam, CamSensor("frigate:${e.optString("id")}", label, kind, false), e.optString("id"),
                    e.optBoolean("has_clip"), thumb, (e.optDouble("end_time", 0.0).takeIf { !it.isNaN() } ?: 0.0).times(1000).toLong()))
                cam.sensors.firstOrNull { it.kind == kind }?.let { s -> if ((camLastSeen[s.id] ?: 0L) < t) camLastSeen[s.id] = t }
            }
        }
        return out.sortedByDescending { it.time }.take(40)
    }

    /** Detecties van de afgelopen 24 uur: uit Frigate als die er is, anders uit de HA-geschiedenis. */
    private fun loadCamEvents(): List<CamEvent> {
        runCatching { loadFrigateEvents() }.getOrNull()?.let { return it }
        val pairs = cams.flatMap { c ->
            val smart = c.sensors.filter { it.kind != "beweging" }.ifEmpty { c.sensors }
            smart.map { c to it }
        }
        if (pairs.isEmpty()) return emptyList()
        val start = java.time.Instant.now().minus(java.time.Duration.ofHours(24))
        val ids = pairs.joinToString(",") { it.second.id }
        val arr = JSONArray(haRequest("GET", "/api/history/period/${start}?filter_entity_id=$ids&minimal_response&no_attributes", null))
        val out = ArrayList<CamEvent>()
        for (i in 0 until arr.length()) {
            val list = arr.getJSONArray(i)
            if (list.length() == 0) continue
            val id = list.getJSONObject(0).optString("entity_id")
            val (cam, sensor) = pairs.firstOrNull { it.second.id == id } ?: continue
            for (k in 0 until list.length()) {
                val s = list.getJSONObject(k)
                if (s.optString("state") != "on") continue
                val t = runCatching { OffsetDateTime.parse(s.optString("last_changed")).toInstant().toEpochMilli() }.getOrNull() ?: continue
                if (k == 0 && t <= start.toEpochMilli() + 1_000) continue   // stond al aan bij het begin
                out.add(CamEvent(t, cam, sensor))
                if ((camLastSeen[id] ?: 0L) < t) camLastSeen[id] = t
            }
        }
        return out.sortedByDescending { it.time }.take(40)
    }

    @Volatile private var camEventBase = ""
    private val frigate by lazy {
        FrigateApi({ prefs().getString("frigate_url", "")!!.trim().ifEmpty { "https://192.168.50.208:8971" } },
            { prefs().getString("frigate_user", "")!! }, { prefs().getString("frigate_pass", "")!! })
    }
    /** Selecteren om te verwijderen (lang drukken op een detectie). */
    private val camSelected = LinkedHashSet<String>()
    private var camSelecting = false
    private var camShown: List<CamEvent> = emptyList()
    private val camRows = HashMap<String, View>()
    private var camSelBar: LinearLayout? = null

    private fun paintCamRow(id: String) {
        val v = camRows[id] ?: return
        (v.background as GradientDrawable).setColor(if (id in camSelected) 0xFF3A1E1E.toInt() else 0xFF1E1E1E.toInt())
        (v.background as GradientDrawable).setStroke(dp(2), if (id in camSelected) 0xFFEF5350.toInt() else Color.TRANSPARENT)
    }

    private fun toggleCamSel(id: String) {
        if (id in camSelected) camSelected.remove(id) else camSelected.add(id)
        paintCamRow(id)
        if (camSelected.isEmpty()) stopCamSelecting() else updateCamSelBar()
    }

    private fun stopCamSelecting() {
        camSelecting = false
        val ids = camSelected.toList(); camSelected.clear()
        ids.forEach { paintCamRow(it) }
        camSelBar?.visibility = View.GONE
    }

    private fun updateCamSelBar() {
        val bar = camSelBar ?: LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply { setColor(0xFF2A1A1A.toInt()); cornerRadius = dp(10).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
            addView(TextView(this@MainActivity).apply { textSize = 15f; setTextColor(Color.WHITE); tag = "count"
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
            fun btn(t: String, bg: Int, f: () -> Unit) = TextView(this@MainActivity).apply {
                text = t; textSize = 14f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = GradientDrawable().apply { setColor(bg); cornerRadius = dp(16).toFloat() }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) }
                isClickable = true; setOnClickListener { f() }
            }
            addView(btn("Alles", 0xFF333333.toInt()) {
                camShown.mapNotNull { it.frigateEvent }.forEach { camSelected.add(it) }
                camShown.mapNotNull { it.frigateEvent }.forEach { paintCamRow(it) }; updateCamSelBar()
            })
            addView(btn("Annuleren", 0xFF333333.toInt()) { stopCamSelecting() })
            addView(btn("🗑 Verwijderen", 0xFFC62828.toInt()) { confirmCamDelete() })
        }.also { b -> camSelBar = b; (camEvents.parent as ViewGroup).let { it.addView(b, it.indexOfChild(camEvents)) } }
        bar.visibility = View.VISIBLE
        bar.findViewWithTag<TextView>("count").text = "${camSelected.size} geselecteerd"
    }

    private fun confirmCamDelete() {
        if (camSelected.isEmpty()) return
        if (!frigate.configured()) { showFrigateLogin { confirmCamDelete() }; return }
        val n = camSelected.size
        SheetAlert(this).setTitle("$n ${if (n == 1) "opname" else "opnames"} verwijderen?")
            .setMessage("De ${if (n == 1) "detectie wordt" else "detecties worden"} met clip en snapshot definitief uit Frigate verwijderd. Dit kan niet ongedaan worden gemaakt.")
            .setPositiveButton("Verwijderen") { _, _ -> deleteCamSelected() }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    private fun deleteCamSelected() {
        val ids = camSelected.toList()
        camSelBar?.findViewWithTag<TextView>("count")?.text = "Verwijderen…"
        thread {
            var ok = 0; var err: String? = null
            for (id in ids) {
                val r = runCatching { frigate.deleteEvent(id) }
                if (r.isSuccess) ok++ else { err = r.exceptionOrNull()?.message; if (err?.contains("inlog") == true) break }
            }
            runOnUiThread {
                stopCamSelecting()
                Toast.makeText(this, if (err == null) "$ok verwijderd" else "$ok verwijderd · $err", Toast.LENGTH_LONG).show()
                if (err?.contains("inlog") == true) showFrigateLogin(null)
                camEventsAt = 0; refreshCams(true)
            }
        }
    }

    /** Frigate-inlog voor verwijderen (alleen in deze app op dit toestel bewaard). */
    private fun showFrigateLogin(then: (() -> Unit)?) {
        val p = prefs()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(4), dp(20), dp(4)) }
        fun field(hint: String, v: String, pw: Boolean = false) = EditText(this).apply {
            this.hint = hint; setText(v); setTextColor(Color.WHITE); setHintTextColor(0xFF777777.toInt()); isSingleLine = true
            inputType = if (pw) android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                else android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }.also { box.addView(it) }
        val url = field("Adres, bijv. https://192.168.50.208:8971", p.getString("frigate_url", "")!!.ifEmpty { "https://192.168.50.208:8971" })
        val user = field("Gebruikersnaam (Frigate)", p.getString("frigate_user", "")!!)
        val pass = field("Wachtwoord (Frigate)", "", pw = true)
        box.addView(TextView(this).apply {
            text = "Home Assistant kan Frigate-opnames niet verwijderen; daarvoor praat Thuisbasis rechtstreeks met Frigate (alleen thuis of via VPN). " +
                "Tip: maak in Frigate een aparte gebruiker voor Thuisbasis (rol admin)."
            textSize = 12f; setTextColor(0xFF9A9A9A.toInt()); setPadding(0, dp(10), 0, 0)
        })
        SheetAlert(this).setTitle("Frigate-inlog")
            .setView(box)
            .setPositiveButton("Opslaan") { _, _ ->
                val e = p.edit().putString("frigate_url", url.text.toString().trim().trimEnd('/')).putString("frigate_user", user.text.toString().trim())
                if (pass.text.isNotEmpty()) e.putString("frigate_pass", pass.text.toString())
                e.apply()
                then?.invoke()
            }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    private fun showCamEvents(ev: List<CamEvent>) {
        if (camSelecting) return   // niet verversen tijdens selecteren
        camShown = ev
        camRows.clear()
        camEvents.removeAllViews()
        if (ev.isEmpty()) {
            camEvents.addView(TextView(this).apply { text = "Geen detecties in de afgelopen 24 uur"; textSize = 14f; setTextColor(0xFF9A9A9A.toInt()) })
            return
        }
        val fmt = java.text.SimpleDateFormat("HH:mm", NL)
        val day = java.text.SimpleDateFormat("EEE HH:mm", NL)
        ev.forEach { e ->
            camEvents.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply { setColor(0xFF1E1E1E.toInt()); cornerRadius = dp(10).toFloat() }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                if (e.frigateEvent != null) addView(ImageView(this@MainActivity).apply {
                    // Miniatuur via de Frigate-integratie in HA (dit adres werkt zonder inlog, zoals in meldingen)
                    loadImage(this, "${camEventBase}/api/frigate/${e.cam.frigateId}/notifications/${e.frigateEvent}/thumbnail.jpg")
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply { setColor(Color.BLACK); cornerRadius = dp(8).toFloat() }; clipToOutline = true
                }, LinearLayout.LayoutParams(dp(64), dp(48)).apply { marginEnd = dp(12) })
                else addView(TextView(this@MainActivity).apply { text = camIcon(e.sensor.kind); textSize = 20f; setPadding(0, 0, dp(12), 0) })
                addView(TextView(this@MainActivity).apply {
                    text = "${e.sensor.kind.replaceFirstChar { it.uppercase() }}  ·  ${e.cam.name}"
                    textSize = 15f; setTextColor(Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(TextView(this@MainActivity).apply {
                    text = (if (android.text.format.DateUtils.isToday(e.time)) fmt else day).format(java.util.Date(e.time))
                    textSize = 14f; setTextColor(0xFF9A9A9A.toInt())
                })
                isClickable = true
                setOnClickListener {
                    val fid = e.frigateEvent
                    if (camSelecting && fid != null) toggleCamSel(fid)
                    else if (fid != null) openCamEvent(e) else openCamFull(e.cam.full, e.cam.name)
                }
                e.frigateEvent?.let { fid ->
                    camRows[fid] = this
                    setOnLongClickListener {
                        camSelecting = true
                        if (fid !in camSelected) toggleCamSel(fid)
                        true
                    }
                }
            })
        }
    }

    /** Eén Frigate-gebeurtenis: de opgenomen clip (herhaalt), anders de snapshot. Tik om te sluiten. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun openCamEvent(e: CamEvent) {
        val id = e.frigateEvent ?: return
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = android.widget.FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            // Niet onder de status- en navigatiebalk van Android tekenen
            setOnApplyWindowInsetsListener { v, ins ->
                @Suppress("DEPRECATION")
                v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
                ins
            }
        }
        // Bediening alleen op verzoek: tik op het beeld om te tonen/verbergen; knijpen/dubbeltik = zoomen
        val controls = androidx.media3.ui.PlayerControlView(this).apply { showTimeoutMs = 3_000; hide() }
        val video = ZoomVideoView(this) { if (controls.isVisible) controls.hide() else controls.show() }
        val img = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(Color.BLACK) }
        root.addView(video, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(img, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(controls, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
            .apply { bottomMargin = dp(64) })
        // Vaste spoelbalk onderaan (altijd zichtbaar bij een clip): dikke balk met bolletje, verstreken en totale tijd
        val accent = 0xFF4FC3F7.toInt()
        val posText = TextView(this).apply { textSize = 15f; setTextColor(Color.WHITE); setTypeface(Typeface.MONOSPACE, Typeface.BOLD); setPadding(dp(14), 0, dp(6), 0); text = "0:00" }
        val durText = TextView(this).apply { textSize = 15f; setTextColor(0xFFBBBBBB.toInt()); typeface = Typeface.MONOSPACE; setPadding(dp(6), 0, dp(14), 0); text = "0:00" }
        val seek = android.widget.SeekBar(this).apply {
            max = 1000
            splitTrack = false
            fun track(c: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(4).toFloat() }
            progressDrawable = android.graphics.drawable.LayerDrawable(arrayOf(
                track(0x55FFFFFF),
                android.graphics.drawable.ClipDrawable(track(0x99FFFFFF.toInt()), Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL),
                android.graphics.drawable.ClipDrawable(track(accent), Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL),
            )).apply {
                setId(0, android.R.id.background); setId(1, android.R.id.secondaryProgress); setId(2, android.R.id.progress)
                for (i in 0 until 3) setLayerHeight(i, dp(8)); for (i in 0 until 3) setLayerGravity(i, Gravity.CENTER_VERTICAL)
            }
            thumb = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.WHITE); setStroke(dp(3), accent); setSize(dp(26), dp(26))
            }
            setPadding(dp(14), 0, dp(14), 0)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xAA000000.toInt()); visibility = View.GONE
            addView(posText)
            addView(seek, LinearLayout.LayoutParams(0, dp(64), 1f))
            addView(durText)
        }
        root.addView(bar, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64), Gravity.BOTTOM))
        // Tijdens slepen groot in beeld: naar welke tijd en hoeveel seconden terug/vooruit
        val seekHint = TextView(this).apply {
            textSize = 26f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(dp(22), dp(14), dp(22), dp(14)); visibility = View.GONE
            background = GradientDrawable().apply { setColor(0xCC000000.toInt()); cornerRadius = dp(16).toFloat() }
        }
        root.addView(seekHint, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        val fmt = java.text.SimpleDateFormat("EEE d MMM HH:mm:ss", NL)
        val label = TextView(this).apply {
            text = "${camIcon(e.sensor.kind)} ${e.sensor.kind}  ·  ${e.cam.name}  ·  ${fmt.format(java.util.Date(e.time))}"
            textSize = 15f; setTextColor(Color.WHITE)
            setPadding(dp(16), dp(14), dp(16), dp(14)); setShadowLayer(6f, 0f, 0f, Color.BLACK)
        }
        // Onder de knoppenrij (geluid, sluiten), zodat de tekst er niet onder door loopt
        root.addView(label, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START)
            .apply { topMargin = dp(52) })
        val close = TextView(this).apply {
            text = "✕"; textSize = 22f; setTextColor(Color.WHITE); setPadding(dp(18), dp(10), dp(18), dp(10)); setShadowLayer(6f, 0f, 0f, Color.BLACK)
            isClickable = true
        }
        root.addView(close, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END))
        close.setOnClickListener { d.dismiss() }
        img.setOnClickListener { d.dismiss() }
        d.setContentView(root)
        var player: androidx.media3.exoplayer.ExoPlayer? = null
        root.addView(soundButton { player }, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END).apply { setMargins(0, dp(4), dp(64), 0) })
        d.setOnDismissListener { camDialogs.remove(d); player?.let { camPlayers.remove(it); it.release() }; player = null }
        camDialogs.add(d)
        // Snapshot als eerste beeld (en als er geen clip is)
        e.thumb?.let { img.setImageBitmap(it) }
        val base = haBase()
        val notif = "/api/frigate/${e.cam.frigateId}/notifications/$id"
        thread {
            val snap = runCatching { haBitmap("$notif/snapshot.jpg", resources.displayMetrics.widthPixels) }.getOrNull()
            runOnUiThread { if (snap != null && img.visibility == View.VISIBLE) img.setImageBitmap(snap) }
        }
        if (e.hasClip) {
            val p = androidx.media3.exoplayer.ExoPlayer.Builder(this).build()
            camPlayers.add(p)
            player = p
            video.attach(p); controls.player = p
            p.volume = if (camSoundOn) 1f else 0f
            p.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ALL
            // Spoelbaar afspelen via Frigate's VOD (HLS) over de HA-koppeling; lukt dat niet (of loopt de
            // gebeurtenis nog), dan de losse clip.mp4 (die heeft geen vaste lengte, dus spoelen gaat daar niet)
            val vodUrl = if (e.endTime > 0) {
                val st = e.time / 1000 - 5; val en = e.endTime / 1000 + 5
                "$base/api/frigate/${e.cam.frigateId}/vod/${Uri.encode(e.cam.frigateCam)}/start/$st/end/$en/index.m3u8"
            } else null
            var onVod = vodUrl != null
            fun playClip() {
                p.setMediaItem(androidx.media3.common.MediaItem.fromUri("$base$notif/clip.mp4"))
                p.prepare()
            }
            p.addListener(object : androidx.media3.common.Player.Listener {
                override fun onRenderedFirstFrame() { img.visibility = View.GONE }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    if (onVod) { onVod = false; playClip(); return }
                    label.text = label.text.toString() + "  ·  clip niet beschikbaar"
                }
            })
            p.playWhenReady = true
            if (vodUrl != null) {
                val ds = androidx.media3.datasource.DefaultHttpDataSource.Factory()
                    .setDefaultRequestProperties(mapOf("Authorization" to "Bearer ${haToken()}"))
                    .setAllowCrossProtocolRedirects(true)
                p.setMediaSource(androidx.media3.exoplayer.hls.HlsMediaSource.Factory(ds)
                    .createMediaSource(androidx.media3.common.MediaItem.fromUri(vodUrl)))
                p.prepare()
            } else playClip()
            bar.visibility = View.VISIBLE
            fun mmss(ms: Long) = (ms / 1000).let { "${it / 60}:${String.format(NL, "%02d", it % 60)}" }
            var dragging = false
            var dragFrom = 0L
            seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, v: Int, fromUser: Boolean) {
                    if (!fromUser || p.duration <= 0) return
                    val to = p.duration * v / 1000
                    posText.text = mmss(to)
                    val diff = (to - dragFrom) / 1000
                    seekHint.text = mmss(to) + "\n" + when {
                        diff < 0 -> "◀◀  ${-diff} s terug"
                        diff > 0 -> "${diff} s vooruit  ▶▶"
                        else -> "—"
                    }
                }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {
                    dragging = true; dragFrom = p.currentPosition
                    seekHint.text = mmss(dragFrom); seekHint.visibility = View.VISIBLE
                }
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {
                    dragging = false; seekHint.visibility = View.GONE
                    if (p.duration > 0) p.seekTo(p.duration * seek.progress / 1000)
                }
            })
            val tick = object : Runnable {
                override fun run() {
                    if (player !== p) return
                    val dur = p.duration
                    if (!dragging && dur > 0) {
                        seek.progress = (p.currentPosition * 1000 / dur).toInt()
                        seek.secondaryProgress = (p.bufferedPosition * 1000 / dur).toInt()
                        posText.text = mmss(p.currentPosition); durText.text = mmss(dur)
                    }
                    handler.postDelayed(this, 250)
                }
            }
            handler.post(tick)
        } else label.text = label.text.toString() + "  ·  geen clip, alleen foto"
        d.show()
    }

    private fun camMenu(c: Cam) = askHideCam(c)

    /** Frigate-server (go2rtc-restream op poort 8554): thuis vloeiend live beeld zonder camerawachtwoord. */
    private fun frigateHost() = prefs().getString("frigate_host", "")!!.trim().ifEmpty { "192.168.50.208" }

    private fun askHideCam(c: Cam) {
        val hidden = prefs().getString("cam_hidden", "")!!.split(',').filter { it.isNotEmpty() }
        val allHidden = hidden.isNotEmpty()
        SheetAlert(this).setTitle(c.name)
            .setMessage("Deze camera verbergen in Thuisbasis?" + if (allHidden) "\n\nVerborgen camera's komen terug via \"Alles tonen\"." else "")
            .setPositiveButton("Verbergen") { _, _ ->
                prefs().edit().putString("cam_hidden", (hidden + c.thumb).distinct().joinToString(",")).apply()
                refreshCams(true)
            }
            .apply { if (allHidden) setNeutralButton("Alles tonen") { _, _ -> prefs().edit().remove("cam_hidden").apply(); refreshCams(true) } }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    /**
     * Groot beeld op het hele scherm: echte live video via de HLS-stream van Home Assistant.
     * Tot de video loopt (of als streamen niet lukt) een foto die elke seconde ververst. Tik om te sluiten.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun openCamFull(entity: String, name: String) {
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = android.widget.FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        // Eén tik sluit; knijpen/slepen/dubbeltik = zoomen
        val video = ZoomVideoView(this) { camFullOpen = null; d.dismiss() }
        root.addView(video, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val img = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(Color.BLACK) }
        root.addView(img, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val label = TextView(this).apply {
            text = "$name  ·  laden…"; textSize = 15f; setTextColor(Color.WHITE)
            setPadding(dp(16), dp(14), dp(16), dp(14)); setShadowLayer(6f, 0f, 0f, Color.BLACK)
        }
        root.addView(label, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
        var livePlayer: () -> androidx.media3.exoplayer.ExoPlayer? = { null }
        root.addView(soundButton { livePlayer() }, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(20), dp(40)) })
        d.setOnCancelListener { camFullOpen = null }
        d.setContentView(root)
        camFullOpen = entity to name
        var open = true
        var live = false
        var busy = false
        var player: androidx.media3.exoplayer.ExoPlayer? = null
        livePlayer = { player }
        val fmt = java.text.SimpleDateFormat("HH:mm:ss", NL)
        val w = maxOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        // Foto's zolang de video nog niet loopt
        val tick = object : Runnable {
            override fun run() {
                if (!open || live) return
                if (!busy) {
                    busy = true
                    thread {
                        val bmp = runCatching { haBitmap("/api/camera_proxy/$entity", w) }.getOrNull()
                        runOnUiThread {
                            busy = false
                            if (open && !live && bmp != null) img.setImageBitmap(bmp)
                        }
                    }
                }
                handler.postDelayed(this, 1_000)
            }
        }
        // Live video: thuis rechtstreeks bij de camera (RTSP, vloeiend), anders de HLS-stream via Home Assistant
        // Frigate-cameranaam = het deel na "camera." (go2rtc-stream met dezelfde naam)
        val stream = entity.substringAfter("camera.")
        fun startPlayer(how: String, src: androidx.media3.exoplayer.source.MediaSource, onFail: (String) -> Unit) {
            player?.release()
            // Kleine buffer: zo dicht mogelijk op live
            val lc = androidx.media3.exoplayer.DefaultLoadControl.Builder().setBufferDurationsMs(500, 4_000, 250, 500).build()
            player?.let { camPlayers.remove(it) }
            val p = androidx.media3.exoplayer.ExoPlayer.Builder(this).setLoadControl(lc).build()
            camPlayers.add(p)
            player = p
            video.attach(p)
            p.volume = if (camSoundOn) 1f else 0f
            p.setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), false)
            var audioInfo = ""
            p.addListener(object : androidx.media3.common.Player.Listener {
                override fun onRenderedFirstFrame() {
                    live = true
                    img.visibility = View.GONE
                    label.text = "$name  ·  live ($how)"
                }
                override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                    // Tijdelijk: laten zien of er geluid in de stream zit en of de telefoon het kan afspelen
                    val audio = tracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }
                    audioInfo = if (audio.isEmpty()) "\ngeen geluid in de stream" else "\ngeluid: " + audio.joinToString(", ") { g ->
                        val f = g.getTrackFormat(0)
                        "${(f.sampleMimeType ?: f.codecs ?: "?").substringAfter('/')} ${f.sampleRate}Hz" +
                            (if (!g.isSupported) " (niet ondersteund)" else if (g.isSelected) " ✓" else "")
                    }
                    // (alleen intern bijgehouden; niet meer tonen)
                }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    if (live) { p.prepare(); return }   // even weggevallen: opnieuw
                    onFail(error.errorCodeName)
                }
            })
            p.setMediaSource(src)
            p.playWhenReady = true
            p.prepare()
            label.text = "$name  ·  video starten ($how)…"
        }
        fun viaHa(reason: String?) {
            thread {
                val base = haBase()
                val r = runCatching { HaStats(base, haToken()).cameraStream(entity) }
                runOnUiThread {
                    if (!open) return@runOnUiThread
                    r.onFailure { label.text = "$name  ·  geen live video (${it.message}), foto elke seconde" }
                    r.onSuccess { path ->
                        val item = androidx.media3.common.MediaItem.Builder().setUri(base + path)
                            .setLiveConfiguration(androidx.media3.common.MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(2_000).build()).build()
                        val src = androidx.media3.exoplayer.hls.HlsMediaSource.Factory(androidx.media3.datasource.DefaultHttpDataSource.Factory()).createMediaSource(item)
                        startPlayer(if (reason != null) "via HA" else "via HA", src) { e ->
                            label.text = "$name  ·  live video lukt niet ($e), foto elke seconde"
                        }
                    }
                }
            }
        }
        run {
            fun rtsp(name: String) = androidx.media3.exoplayer.rtsp.RtspMediaSource.Factory()
                .setForceUseRtpTcp(true)          // TCP: geen haperingen door verloren UDP-pakketjes op wifi
                .setTimeoutMs(5_000)
                .createMediaSource(androidx.media3.common.MediaItem.fromUri("rtsp://${frigateHost()}:8554/$name"))
            // Thuis (of via VPN): rechtstreeks uit Frigate (go2rtc), beeld en geluid ongewijzigd.
            // Eerst snel kijken of Frigate bereikbaar is; zo niet (buitenshuis): meteen via Home Assistant.
            label.text = "$name  ·  verbinden…"
            thread {
                val reachable = runCatching {
                    java.net.Socket().use { it.connect(java.net.InetSocketAddress(frigateHost(), 8554), 1_200) }; true
                }.getOrDefault(false)
                runOnUiThread {
                    if (!open) return@runOnUiThread
                    if (!reachable) { viaHa(null); return@runOnUiThread }
                    var switched = false
                    startPlayer("Frigate", rtsp(stream)) { e -> if (open && !live && !switched) { switched = true; viaHa(e) } }
                    // Vangnet: na 8 s nog geen beeld → alsnog via HA
                    handler.postDelayed({ if (open && !live && !switched) { switched = true; viaHa("time-out") } }, 8_000)
                }
            }
        }
        d.setOnDismissListener { open = false; camDialogs.remove(d); player?.let { camPlayers.remove(it); it.release() }; player = null }
        camDialogs.add(d)
        d.show()
        handler.post(tick)
    }

    /** Thuisbasis geopend via een melding: thuisbasis://camera/<entiteit> of thuisbasis://event/<instantie>/<camera>/<id>?label=… */
    private fun handleCamLink(intent: Intent?) {
        val u = intent?.data ?: return
        if (u.scheme != "thuisbasis" || (u.host != "camera" && u.host != "event")) return
        intent.data = null
        selectTab(TAB_CAM)
        if (u.host == "event") {
            val seg = u.pathSegments
            if (seg.size < 3) return
            val (cid, camName, id) = Triple(seg[0], seg[1], seg[2])
            val label = u.getQueryParameter("label") ?: "person"
            thread {
                if (cams.isEmpty()) runCatching { cams = loadCams() }
                val cam = cams.firstOrNull { it.frigateCam == camName }
                    ?: Cam(camName, camName.replace('_', ' ').replaceFirstChar { it.uppercase() }, "camera.$camName", "camera.$camName", emptyList(), cid, camName)
                val t = (id.substringBefore('-').toDoubleOrNull()?.times(1000))?.toLong() ?: System.currentTimeMillis()
                val ev = CamEvent(t, cam, CamSensor("frigate:$id", label, camKind(label) ?: label, false), id, hasClip = true)
                runOnUiThread { if (!isFinishing) openCamEvent(ev) }
            }
            return
        }
        val ent = u.lastPathSegment ?: return
        val cam = cams.firstOrNull { it.thumb == ent || it.full == ent }
        openCamFull(cam?.full ?: ent, cam?.name ?: "Camera")
    }

    // ---------- Meldingen bij detectie: rechtstreeks in Thuisbasis (CameraAlertService) ----------
    private val FRIGATE_LABELS = listOf("person" to "👤  Persoon", "car" to "🚗  Auto", "bicycle" to "🚲  Fiets", "motorcycle" to "🏍  Motor",
        "dog" to "🐕  Hond", "cat" to "🐈  Kat", "bird" to "🐦  Vogel", "package" to "📦  Pakket")

    private fun showCamNotifySettings() {
        val p = prefs()
        val fc = cams.filter { it.frigateCam.isNotEmpty() }
        if (fc.isEmpty()) {
            SheetAlert(this).setTitle("Meldingen bij detectie")
                .setMessage("Er zijn nog geen Frigate-camera's gevonden in Home Assistant.").setPositiveButton("OK", null).show()
            return
        }
        val on0 = p.getBoolean(CameraAlertService.KEY_ON, false)
        val labels0 = p.getString(CameraAlertService.KEY_LABELS, "person")!!.split(',').toSet()
        val cams0 = p.getString(CameraAlertService.KEY_CAMS, "")!!.split(',').filter { it.isNotEmpty() }.toSet()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(4), dp(20), dp(4)) }
        fun label(t: String) = TextView(this).apply { text = t; textSize = 13f; setTextColor(0xFF9A9A9A.toInt()); setPadding(0, dp(12), 0, dp(4)) }
        fun check(t: String, c: Boolean) = android.widget.CheckBox(this).apply { text = t; isChecked = c; setTextColor(Color.WHITE) }
        val enable = android.widget.Switch(this).apply { text = "Meldingen op deze telefoon"; isChecked = on0; setTextColor(Color.WHITE); textSize = 16f }
        box.addView(enable)
        box.addView(label("Bij"))
        val labelBoxes = FRIGATE_LABELS.map { (k, t) -> k to check(t, k in labels0).also { box.addView(it) } }
        box.addView(label("Camera's"))
        val camBoxes = fc.map { c -> c to check(c.name, if (cams0.isEmpty()) c.frigateCam !in CameraAlertService.DEFAULT_MUTED else "*" in cams0 || c.frigateCam in cams0).also { box.addView(it) } }
        box.addView(TextView(this).apply {
            text = "Thuisbasis houdt een zuinige verbinding met Home Assistant open en meldt direct wat Frigate ziet, met foto. " +
                "Een tik op de melding opent de opname. Hooguit één melding per minuut per camera. " +
                "Frigate herkent alleen wat in zijn configuratie onder 'objects' staat (nu: personen)."
            textSize = 12f; setTextColor(0xFF9A9A9A.toInt()); setPadding(0, dp(12), 0, 0)
        })
        box.addView(TextView(this).apply {
            text = "Vaste melding \"Thuisbasis let op je camera's\" verbergen…"
            textSize = 14f; setTextColor(0xFF4FC3F7.toInt()); setPadding(0, dp(14), 0, dp(4))
            isClickable = true
            setOnClickListener {
                // Android vereist de melding, maar je mag hem uitzetten: de bewaking blijft dan gewoon werken
                CameraAlertService.channels(this@MainActivity)
                runCatching {
                    startActivity(Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                        .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, "camera_watch"))
                }
                Toast.makeText(this@MainActivity, "Zet \"Camera's bewaken\" uit; detectiemeldingen blijven komen", Toast.LENGTH_LONG).show()
            }
        })
        val dlg = SheetAlert(this).setTitle("Meldingen bij detectie")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton("Opslaan", null)
            .setNegativeButton("Annuleren", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val labels = labelBoxes.filter { it.second.isChecked }.map { it.first }
                val sel = camBoxes.filter { it.second.isChecked }.map { it.first }
                if (enable.isChecked && (labels.isEmpty() || sel.isEmpty())) {
                    Toast.makeText(this, "Kies minstens één soort en één camera", Toast.LENGTH_SHORT).show(); return@setOnClickListener
                }
                dlg.dismiss()
                p.edit()
                    .putBoolean(CameraAlertService.KEY_ON, enable.isChecked)
                    .putString(CameraAlertService.KEY_LABELS, labels.joinToString(","))
                    .putString(CameraAlertService.KEY_CAMS, if (sel.size == fc.size) "*" else sel.joinToString(",") { it.frigateCam })
                    .putString(CameraAlertService.KEY_CID, fc.first().frigateId)
                    .apply()
                if (enable.isChecked) {
                    CameraAlertService.start(this)
                    askBatteryExemption()
                    Toast.makeText(this, "Meldingen aan", Toast.LENGTH_SHORT).show()
                } else {
                    CameraAlertService.stop(this)
                    Toast.makeText(this, "Meldingen uit", Toast.LENGTH_SHORT).show()
                }
            }
        }
        dlg.show()
    }

    /** Zonder uitzondering op accubesparing kan Android de verbinding 's nachts verbreken. */
    private fun askBatteryExemption() {
        val pm = getSystemService(android.os.PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) return
        SheetAlert(this).setTitle("Accubesparing")
            .setMessage("Zodat meldingen ook binnenkomen als de telefoon een tijd stil ligt, kan Thuisbasis worden uitgezonderd van accubesparing. Dat kost weinig accu.")
            .setPositiveButton("Uitzonderen") { _, _ ->
                runCatching {
                    startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:$packageName")))
                }
            }
            .setNegativeButton("Niet nu", null)
            .show()
    }

    // ---- Gezien-status rechtstreeks uit de gedeelde Kodi-database op de NAS (kleine dienst op de Mint-pc) ----
    private fun nasWatchedConfigured() = (prefs().getString("kodi_lib_token", "") ?: "").isNotBlank()
    @Volatile private var nasWatchedCache: Map<String, Triple<Int, Double, Double>>? = null
    @Volatile private var nasWatchedAt = 0L

    /** Bestandsnaam → (aantal keer bekeken, hervatpunt s, totale duur s). null = dienst niet ingesteld/bereikbaar. */
    private fun nasWatched(): Map<String, Triple<Int, Double, Double>>? {
        if (!nasWatchedConfigured()) return null
        nasWatchedCache?.let { if (System.currentTimeMillis() - nasWatchedAt < 30_000) return it }
        val r = runCatching {
            val host = prefs().getString("kodi_lib_url", "")!!.trim().ifEmpty { "192.168.50.208:8095" }
                .removePrefix("http://").trimEnd('/')
            val c = URL("http://$host/watched").openConnection() as HttpURLConnection
            c.connectTimeout = 4_000; c.readTimeout = 10_000
            c.setRequestProperty("X-Token", prefs().getString("kodi_lib_token", "")!!.trim())
            if (c.responseCode != 200) throw IOException("fout ${c.responseCode}")
            val files = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONObject("files") ?: JSONObject()
            val m = HashMap<String, Triple<Int, Double, Double>>()
            for (k in files.keys()) files.optJSONArray(k)?.let { a -> m[k.lowercase()] = Triple(a.optInt(0), a.optDouble(1, 0.0), a.optDouble(2, 0.0)) }
            m as Map<String, Triple<Int, Double, Double>>
        }.getOrNull()
        if (r != null) { nasWatchedCache = r; nasWatchedAt = System.currentTimeMillis() }
        return r ?: nasWatchedCache
    }

    /** Kijkstatus van een bestand van Sonarr/Radarr (op bestandsnaam), als KodiApi.Entry; null = niet bekend via de NAS. */
    private fun nasWatchedEntry(arrPath: String): KodiApi.Entry? {
        val m = nasWatched() ?: return null
        val name = arrPath.replace('\\', '/').substringAfterLast('/')
        val w = m[name.lowercase()]
        return KodiApi.Entry(name, arrPath, false, (w?.first ?: 0) > 0, w?.second ?: 0.0, w?.third ?: 0.0)
    }

    private fun showKodiLibSettings() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(TextView(this).apply {
            text = "Kleine dienst op de Mint-pc die de gezien-status uit de gedeelde Kodi-database doorgeeft, zodat Kodi niet open hoeft te staan. Sleutel staat op de Mint-pc in /etc/kodi-watched.token."
            textSize = 13f; setTextColor(0xFF9A9A9A.toInt())
        })
        val h = EditText(this).apply { hint = "Adres, bijv. 192.168.50.208:8095"; setText(prefs().getString("kodi_lib_url", "")!!.ifEmpty { "192.168.50.208:8095" }); setSingleLine(); box.addView(this) }
        val t = EditText(this).apply {
            hint = "Sleutel (token)"; setText(prefs().getString("kodi_lib_token", "")); setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            box.addView(this)
        }
        val status = TextView(this).apply { textSize = 13f; setTextColor(0xFFB0B0B0.toInt()); setPadding(0, dp(8), 0, 0) }
        box.addView(status)
        val d = SheetAlert(this).setTitle("Kodi-bibliotheek op NAS").setView(box)
            .setPositiveButton("Opslaan en testen", null).setNegativeButton("Sluiten", null).show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            prefs().edit().putString("kodi_lib_url", h.text.toString().trim()).putString("kodi_lib_token", t.text.toString().trim()).apply()
            nasWatchedCache = null; nasWatchedAt = 0L
            status.text = "Testen…"
            thread {
                val m = nasWatched()
                runOnUiThread { status.text = if (m == null) "Geen antwoord (draait de dienst, en klopt de sleutel?)" else "Werkt ✓ · ${m.values.count { it.first > 0 }} bestanden bekeken" }
            }
        }
    }

    private fun showKodiTvSettings() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        fun field(hint: String, key: String, def: String, secret: Boolean) = EditText(this).apply {
            this.hint = hint; setText(prefs().getString(key, "")!!.ifEmpty { def }); setSingleLine()
            if (secret) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            box.addView(this)
        }
        box.addView(TextView(this).apply {
            text = "Kodi op de TV+-ontvanger (Instellingen → Diensten → Bediening → HTTP aan). Blijft alleen op dit toestel."
            textSize = 13f; setTextColor(0xFF9A9A9A.toInt())
        })
        val h = field("IP-adres", "kodi_tv_host", "192.168.7.15", false)
        val p = field("Poort", "kodi_tv_port", "8080", false)
        val u = field("Gebruikersnaam", "kodi_tv_user", "kodi", false)
        val pw = field("Wachtwoord", "kodi_tv_pass", "", true)
        val status = TextView(this).apply { textSize = 13f; setTextColor(0xFFB0B0B0.toInt()); setPadding(0, dp(8), 0, 0) }
        box.addView(status)
        val d = SheetAlert(this)
            .setTitle("Kodi op TV+ woonkamer")
            .setView(box)
            .setPositiveButton("Opslaan en testen", null)
            .setNegativeButton("Sluiten", null)
            .show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            prefs().edit().putString("kodi_tv_host", h.text.toString().trim()).putString("kodi_tv_port", p.text.toString().trim())
                .putString("kodi_tv_user", u.text.toString().trim()).putString("kodi_tv_pass", pw.text.toString())
                .remove("arr_map_tv").apply()
            status.text = "Testen…"
            thread {
                val was = kodiOnTv
                kodiOnTv = true
                val ok = kodi.ping()
                kodiOnTv = was
                runOnUiThread { status.text = if (ok) "Werkt ✓" else "Geen antwoord. Staat Kodi open op de ontvanger, met HTTP-bediening aan?" }
            }
        }
    }

    private fun showUnifiSettings() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        fun field(hint: String, key: String, secret: Boolean) = EditText(this).apply {
            this.hint = hint; setText(prefs().getString(key, "")); setSingleLine()
            if (secret) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            box.addView(this)
        }
        box.addView(TextView(this).apply {
            text = "Gebruik het lokale UniFi-account zonder MFA (zoals voor Home Assistant). Blijft alleen op dit toestel."
            textSize = 13f; setTextColor(0xFF9A9A9A.toInt())
        })
        val h = field("Adres gateway, bijv. 192.168.50.1", "unifi_host", false)
        val u = field("Gebruikersnaam", "unifi_user", false)
        val p = field("Wachtwoord", "unifi_pass", true)
        SheetAlert(this)
            .setTitle("UniFi")
            .setView(box)
            .setPositiveButton("Opslaan") { _, _ ->
                prefs().edit().putString("unifi_host", h.text.toString().trim()).putString("unifi_user", u.text.toString().trim())
                    .putString("unifi_pass", p.text.toString()).apply()
                netLoadedAt = 0L
                Toast.makeText(this, "Opgeslagen", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    private fun refreshNet(force: Boolean) {
        if (!unifi.configured()) {
            netStatus.text = "Vul eerst je UniFi-gegevens in via ⚙ → API's → UniFi (netwerk)."
            netList.removeAllViews(); return
        }
        startNetLive()
        // De lijst met apparaten elke 20 s; de live-cijfers lopen apart, elke seconde
        if (netBusy || (!force && System.currentTimeMillis() - netLoadedAt < 20_000)) return
        if (force && System.currentTimeMillis() - netLoadedAt < 3_000) return
        netBusy = true
        if (netClients.isEmpty()) netStatus.text = "Apparaten ophalen…"
        thread {
            val r = runCatching { unifi.clients() }
            runOnUiThread {
                netBusy = false
                netLoadedAt = System.currentTimeMillis()
                r.getOrNull()?.let {
                    netClients = it
                    netListAt = System.currentTimeMillis(); showNet()
                }
                    ?: run { netStatus.text = "UniFi niet bereikbaar: ${r.exceptionOrNull()?.message}" }
            }
        }
    }

    private fun mbit(bytesPerS: Double) = bytesPerS * 8 / 1_000_000

    // Live-cijfers: elke seconde zolang het tabblad Netwerk open is
    @Volatile private var netLiveBusy = false
    private val netLiveTick = object : Runnable {
        override fun run() {
            if (currentTab != TAB_NET || !unifi.configured() || isFinishing) return
            if (!netLiveBusy) {
                netLiveBusy = true
                thread {
                    val l = runCatching { unifi.live() }.getOrNull()
                    runOnUiThread {
                        netLiveBusy = false
                        if (l != null) showNetLive(l.down to l.up, netClients, l.ports, l.tvPorts)
                    }
                }
            }
            handler.postDelayed(this, 1_000)
        }
    }
    private fun startNetLive() { handler.removeCallbacks(netLiveTick); handler.post(netLiveTick) }

    private fun showNetLive(wan: Pair<Double?, Double?>?, clients: List<UnifiApi.Client>, ports: Map<Pair<String, Int>, Double> = emptyMap(),
                            tvPorts: Set<Pair<String, Int>> = emptySet()) {
        if (netLive.size < 2) return
        val (down, up) = wan ?: (null to null)
        netLive[0].text = if (down == null && up == null) "🌐 Internet\n—" else
            String.format(NL, "🌐 Internet\n↓ %.1f Mbit/s\n↑ %.1f Mbit/s", mbit(down ?: 0.0), mbit(up ?: 0.0))
        val tv = clients.filter { c -> c.network?.let { "tv" in it.lowercase(NL) || "vlan 7" in it.lowercase(NL) } == true }
        netLive[1].text = if (tv.isEmpty() && tvPorts.isEmpty()) "📺 TV (VLAN 7)\ngeen ontvangers gezien" else
            run {
                // Per switchpoort meten (daar telt de multicast van de zenders mee): poorten van de ontvangers
                // plus alle poorten die in UniFi op het tv-netwerk staan; anders per apparaat
                val keys = (tv.mapNotNull { c -> val m = c.swMac; val p = c.port; if (m != null && p != null) m to p else null } + tvPorts).toSet()
                val viaPorts = keys.mapNotNull { ports[it] }
                val bps = if (viaPorts.isNotEmpty()) viaPorts.sum() else tv.sumOf { it.rateBps }
                String.format(NL, "📺 TV (VLAN 7)\n%.1f Mbit/s\n%d ontvanger%s", mbit(bps), maxOf(tv.size, tvPorts.size), if (maxOf(tv.size, tvPorts.size) == 1) "" else "s")
            }
    }

    private fun ipKey(ip: String) = ip.split('.').mapNotNull { it.toIntOrNull() }.fold(0L) { a, b -> a * 256 + b }

    private fun showNet() {
        val all = netClients
        val list = all.filter { netFilter == 0 || (netFilter == 1 && !it.wired) || (netFilter == 2 && it.wired) }
            .let { l ->
                when (netSort) {
                    1 -> l.sortedBy { ipKey(it.ip) }
                    2 -> l.sortedByDescending { it.txMbit ?: -1 }
                    else -> l.sortedBy { it.name.lowercase(NL) }
                }
            }
        val wifi = all.count { !it.wired }
        val t = java.text.SimpleDateFormat("HH:mm:ss", NL).format(java.util.Date())
        netStatus.text = "${all.size} apparaten · $wifi wifi · ${all.size - wifi} kabel · bijgewerkt $t"
        netList.removeAllViews()
        list.forEach { c -> netList.addView(netRow(c)) }
    }

    private fun netRow(c: UnifiApi.Client): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(9), dp(12), dp(9))
        background = GradientDrawable().apply { setColor(0xFF1E1E1E.toInt()); cornerRadius = dp(12).toFloat() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
        // Band als gekleurd blokje
        val (lbl, col) = when {
            c.wired -> "LAN" to 0xFF616161.toInt()
            c.band == "2,4 GHz" -> "2,4" to 0xFFE57000.toInt()
            c.band == "5 GHz" -> "5" to 0xFF1565C0.toInt()
            c.band == "6 GHz" -> "6" to 0xFF7B1FA2.toInt()
            else -> "?" to 0xFF424242.toInt()
        }
        addView(TextView(this@MainActivity).apply {
            text = lbl; textSize = 12f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(col); cornerRadius = dp(8).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(34)).apply { marginEnd = dp(10) }
        })
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@MainActivity).apply {
                text = c.name; textSize = 14f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(TextView(this@MainActivity).apply {
                text = if (c.wired) listOfNotNull("Kabel", c.port?.let { "poort $it" }, c.network).joinToString(" · ")
                else listOfNotNull(
                    c.band, c.channel?.let { "kanaal $it" },
                    c.txMbit?.let { tx -> "$tx/${c.rxMbit ?: "?"} Mbit/s" },
                    c.signal?.let { "$it dBm" },
                    c.ssid,
                ).joinToString(" · ")
                textSize = 12f; setTextColor(0xFFA8A8A8.toInt()); maxLines = 2
            })
        })
        // Rechts: IP-adres, met daaronder het access point (bij wifi)
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            setPadding(dp(8), 0, 0, 0)
            addView(TextView(this@MainActivity).apply {
                text = c.ip; textSize = 13f; setTextColor(0xFFCFCFCF.toInt()); gravity = Gravity.END
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.END })
            c.apName?.let { ap ->
                addView(TextView(this@MainActivity).apply {
                    text = "📡 $ap"; textSize = 11f; setTextColor(0xFF8FB8C6.toInt()); gravity = Gravity.END
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                    maxWidth = dp(130)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.END; topMargin = dp(2) })
            }
        })
        isClickable = true
        setOnClickListener {
            val up = c.uptimeS?.let { s -> if (s > 86_400) "${s / 86_400} d ${(s % 86_400) / 3600} u" else "${s / 3600} u ${(s % 3600) / 60} min" }
            SheetAlert(this@MainActivity)
                .setTitle(c.name)
                .setMessage(listOfNotNull(
                    "IP: ${c.ip}", "MAC: ${c.mac}", c.vendor.takeIf { it.isNotBlank() }?.let { "Fabrikant: $it" },
                    c.network?.let { "Netwerk: $it" },
                    if (c.wired) "Kabel" + (c.port?.let { ", poort $it" } ?: "") else listOfNotNull(c.ssid, c.band, c.proto?.let { "wifi-$it".uppercase(NL).replace("WIFI-", "802.11") }).joinToString(" · "),
                    c.apName?.let { "Access point: $it" },
                    c.channel?.let { "Kanaal: $it" },
                    c.txMbit?.let { "Snelheid: $it Mbit/s naar apparaat, ${c.rxMbit ?: "?"} Mbit/s terug" },
                    c.signal?.let { "Signaal: $it dBm" + when { it >= -60 -> " (goed)"; it >= -70 -> " (redelijk)"; else -> " (zwak)" } },
                    c.satisfaction?.let { "Tevredenheid (UniFi): $it%" },
                    up?.let { "Verbonden: $it" },
                ).joinToString("\n"))
                .setPositiveButton("OK", null)
                .show()
        }
    }

    // ---------- Welke tabbladen zichtbaar zijn ----------
    /** Volgorde zoals in de balk: (tab-nummer, naam). */
    private fun tabOrder() = listOf(TAB_DASH to "Klimaat & energie", TAB_MEDIA to "Multimedia", 0 to "Lampen", 1 to "Proxmox", 2 to "Škoda", TAB_NET to "Netwerk", TAB_CAM to "Camera's", TAB_OV to "OV")
    private fun tabView(t: Int): View = when (t) { 0 -> tabHa; 1 -> tabPve; 2 -> tabFritz; TAB_DASH -> tabDash; TAB_NET -> tabNet; TAB_CAM -> tabCam; TAB_OV -> tabOv; else -> tabMedia }
    private fun hiddenTabs(): Set<Int> = prefs().getString("hidden_tabs", "")!!.split(',').mapNotNull { it.toIntOrNull() }.toSet()
    private fun visibleTabs(): List<Int> = tabOrder().map { it.first }.filter { it !in hiddenTabs() }.ifEmpty { listOf(TAB_DASH) }

    private fun applyTabVisibility() {
        val hidden = hiddenTabs()
        val bar = tabHa.parent as ViewGroup
        for (i in 0 until bar.childCount) {
            val c = bar.getChildAt(i)
            if (c !is LinearLayout) c.visibility = View.GONE   // scheidingslijntjes eerst weg
        }
        var first = true
        for (i in 0 until bar.childCount) {
            val c = bar.getChildAt(i)
            if (c !is LinearLayout) continue
            val t = tabOrder().map { it.first }.firstOrNull { tabView(it) === c } ?: continue
            c.visibility = if (t in hidden) View.GONE else View.VISIBLE
            if (t !in hidden) {
                // lijntje vóór dit tabblad alleen als er links al een zichtbaar tabblad staat
                if (!first && i > 0 && bar.getChildAt(i - 1) !is LinearLayout) bar.getChildAt(i - 1).visibility = View.VISIBLE
                first = false
            }
        }
    }

    private fun chooseTabs() {
        val order = tabOrder()
        val hidden = hiddenTabs().toMutableSet()
        val checked = order.map { it.first !in hidden }.toBooleanArray()
        SheetAlert(this)
            .setTitle("Tabbladen tonen")
            .setMultiChoiceItems(order.map { it.second }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Opslaan") { _, _ ->
                if (checked.none { it }) { Toast.makeText(this, "Laat minstens één tabblad zien", Toast.LENGTH_SHORT).show(); return@setPositiveButton }
                val h = order.filterIndexed { i, _ -> !checked[i] }.map { it.first }
                prefs().edit().putString("hidden_tabs", h.joinToString(",")).apply()
                applyTabVisibility()
                if (currentTab in h) selectTab(visibleTabs().first())
            }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    private fun selectTab(tab: Int) {
        if (tab != TAB_CAM) stopAllCamPlayers()   // ander tabblad: geen camerageluid meer
        if (tab != TAB_OV) { ovTabStop?.invoke(); ovTabStop = null }
        currentTab = tab
        settingsPanel.visibility = View.GONE
        val panels = listOf(haPanel, pvePanel, fritzPanel, dashPanel, mediaPanel, netPanel, camPanel, ovPanel)
        val tabs = listOf(tabHa, tabPve, tabFritz, tabDash, tabMedia, tabNet, tabCam, tabOv)
        panels.forEachIndexed { i, p -> p.visibility = if (i == tab) View.VISIBLE else View.GONE }
        tabs.forEachIndexed { i, t ->
            t.alpha = if (i == tab) 1f else 0.35f
            t.setBackgroundColor(if (i == tab) 0xFF242424.toInt() else Color.TRANSPARENT)
        }
        prefs().edit().putInt(KEY_TAB, tab).apply()
        refreshCurrentTab(force = true)
    }

    private fun refreshCurrentTab(force: Boolean = false) {
        when (currentTab) {
            0 -> refreshLights()
            1 -> refreshPve()
            TAB_DASH -> refreshDashboard()
            TAB_MEDIA -> refreshMedia()
            TAB_NET -> refreshNet(force)
            TAB_CAM -> refreshCams(force)
            TAB_OV -> ensureOvTab()
            else -> refreshCar()
        }
    }

    // ================= Instellingen =================

    private fun prefs() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Waarde uit de app-instellingen; leeg = ingebouwde waarde uit local.properties. */
    private fun setting(key: String, builtIn: String) =
        prefs().getString(key, "")!!.trim().ifEmpty { builtIn.trim() }

    private fun haUrl() = setting(KEY_URL, BuildConfig.HA_URL).trimEnd('/')
    private fun haLocalUrl() = setting(KEY_URL_LOCAL, BuildConfig.HA_URL_LOCAL).trimEnd('/')
    private fun haToken() = setting(KEY_TOKEN, BuildConfig.HA_TOKEN)
    private fun pveUrl() = setting(KEY_PVE_URL, BuildConfig.PVE_URL).trimEnd('/')
    private fun pveTokenId() = setting(KEY_PVE_TOKEN_ID, BuildConfig.PVE_TOKEN_ID)
    private fun pveSecret() = setting(KEY_PVE_SECRET, BuildConfig.PVE_SECRET)
    private fun fritzUrl() = setting(KEY_FRITZ_URL, BuildConfig.FRITZ_URL).trimEnd('/')
    private fun fritzUser() = setting(KEY_FRITZ_USER, BuildConfig.FRITZ_USER)
    private fun fritzPass() = setting(KEY_FRITZ_PASS, BuildConfig.FRITZ_PASS)
    private fun ghToken() = setting(KEY_GH_TOKEN, BuildConfig.GH_UPDATE_TOKEN)

    private val PAGE_MENU = 0
    private val PAGE_HA = 1
    private val PAGE_PVE = 2
    private val PAGE_FRITZ = 3
    private val PAGE_UPDATE = 4
    private val PAGE_API = 5
    private val PAGE_SPOTIFY = 6
    private val PAGE_MUSIC = 7
    private val PAGE_KODI = 8
    private val PAGE_TMDB = 9
    private var settingsPage = PAGE_MENU

    /** Instellingen: menu, of één van de twee onderdelen. */
    private fun showSettingsPage(page: Int) {
        settingsPage = page
        settingsMenu.visibility = if (page == PAGE_MENU) View.VISIBLE else View.GONE
        apiMenu.visibility = if (page == PAGE_API) View.VISIBLE else View.GONE
        haSection.visibility = if (page == PAGE_HA) View.VISIBLE else View.GONE
        pveSection.visibility = if (page == PAGE_PVE) View.VISIBLE else View.GONE
        fritzSection.visibility = if (page == PAGE_FRITZ) View.VISIBLE else View.GONE
        spotifySection.visibility = if (page == PAGE_SPOTIFY) View.VISIBLE else View.GONE
        musicSection.visibility = if (page == PAGE_MUSIC) View.VISIBLE else View.GONE
        kodiSection.visibility = if (page == PAGE_KODI) View.VISIBLE else View.GONE
        tmdbSection.visibility = if (page == PAGE_TMDB) View.VISIBLE else View.GONE
        updateSection.visibility = if (page == PAGE_UPDATE) View.VISIBLE else View.GONE
        settingsTitle.text = when (page) {
            PAGE_API -> "API's"
            PAGE_HA -> "Home Assistant"
            PAGE_PVE -> "Proxmox"
            PAGE_FRITZ -> "Fritzbox"
            PAGE_SPOTIFY -> "Spotify"
            PAGE_MUSIC -> "Muziek (netwerkmap)"
            PAGE_KODI -> "Kodi"
            PAGE_TMDB -> "Films & series (TMDB)"
            PAGE_UPDATE -> "Updates"
            else -> "Instellingen"
        }
        if (page == PAGE_TMDB) {
            tmdbKeyInput.setText(prefs().getString(KEY_TMDB, ""))
            tmdbStatus.text = ""
        }
        if (page == PAGE_KODI) {
            kodiHostInput.setText(prefs().getString(KEY_KODI_HOST, KODI_DEFAULT_HOST))
            kodiPortInput.setText(prefs().getString(KEY_KODI_PORT, "8080"))
            kodiUserInput.setText(prefs().getString(KEY_KODI_USER, "kodi"))
            kodiPassInput.setText(prefs().getString(KEY_KODI_PASS, ""))
            osKeyInput.setText(prefs().getString(KEY_OS_KEY, ""))
            osUserInput.setText(prefs().getString(KEY_OS_USER, ""))
            osPassInput.setText(prefs().getString(KEY_OS_PASS, ""))
            osLangInput.setText(osLangs())
            kodiStatus.text = ""
        }
        if (page == PAGE_MUSIC) {
            smbPathInput.setText(smbPath())
            smbUserInput.setText(prefs().getString(KEY_SMB_USER, SMB_DEFAULT_USER))
            smbPassInput.setText(prefs().getString(KEY_SMB_PASS, ""))
            smbStatus.text = ""
        }
        if (page == PAGE_SPOTIFY) {
            spClientIdInput.setText(spotify.clientId())
            spStatus.text = if (spotify.isLoggedIn()) "Ingelogd ✓" else "Nog niet ingelogd."
        }
        if (page == PAGE_UPDATE) {
            updateVersion.text = "Geïnstalleerd: versie ${BuildConfig.VERSION_NAME}"
            ghTokenInput.setText(ghToken())
            autoUpdateSwitch.isChecked = prefs().getBoolean(KEY_AUTO_UPDATE, true)
            if (updateStatus.text.isEmpty()) {
                updateStatus.text = if (ghToken().isEmpty()) "Vul eerst het GitHub-token in." else ""
            }
        }
    }

    /** Menu-item met het logo van het tabblad ervoor (hoogte 28dp, breedte naar verhouding). */
    // ---------- Instellingen exporteren / importeren ----------

    private var pendingExport: String? = null
    private var pendingImportPin: String? = null
    private val REQ_EXPORT = 7101
    private val REQ_IMPORT = 7102

    private fun pinDialog(title: String, twice: Boolean, onPin: (String) -> Unit) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        fun field(h: String) = EditText(this).apply {
            hint = h
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            box.addView(this)
        }
        val a = field("Pincode (minstens 4 cijfers)")
        val b = if (twice) field("Pincode nog een keer") else null
        val msg = TextView(this).apply { setPadding(0, dp(8), 0, 0); setTextColor(0xFFFF8A80.toInt()) }
        box.addView(msg)
        val d = SheetAlert(this).setTitle(title).setView(box)
            .setPositiveButton("OK", null).setNegativeButton("Annuleren", null).show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val p = a.text.toString()
            when {
                p.length < 4 -> msg.text = "Minstens 4 cijfers"
                b != null && b.text.toString() != p -> msg.text = "De pincodes zijn niet gelijk"
                else -> { d.dismiss(); onPin(p) }
            }
        }
    }

    private fun exportSettings() {
        pinDialog("Instellingen exporteren", twice = true) { pin ->
            mediaStatus.text = "Versleutelen…"
            thread {
                val r = runCatching { SettingsBackup.export(prefs(), pin) }
                runOnUiThread {
                    val data = r.getOrNull() ?: run { Toast.makeText(this, "Mislukt: ${r.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                    pendingExport = data
                    val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date())
                    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/octet-stream"
                        putExtra(Intent.EXTRA_TITLE, "thuisbasis-instellingen-$day.tbk")
                    }, REQ_EXPORT)
                }
            }
        }
    }

    // ---- Overzetten via QR-code (zelfde versleuteling met pincode als het bestand) ----
    private fun qrTransfer() {
        SheetAlert(this).setTitle("Overzetten naar ander toestel")
            .setItems(arrayOf(
                "Versturen via wifi  (dit toestel heeft de instellingen)",
                "Ontvangen via wifi  (dit is het nieuwe toestel)",
                "QR-code tonen", "QR-code scannen", "Code plakken  (als tekst ontvangen)")) { _, w ->
                when (w) { 0 -> sendSettingsLan(); 1 -> receiveSettingsLan(); 2 -> showSettingsQr(); 3 -> scanSettingsQr(); else -> pasteSettingsCode() }
            }.setNegativeButton("Annuleren", null).show()
    }

    // ---- Overzetten via wifi: het oude toestel wacht, het nieuwe vindt het vanzelf (mDNS) en vraagt met een code ----
    private val LAN_TYPE = "_thuisbasis._tcp"

    private fun localIp(): String? = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<java.net.Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    private fun sendSettingsLan() {
        val payload = runCatching { SettingsBackup.exportQr(prefs()) }.getOrElse {
            Toast.makeText(this, "Mislukt: ${it.message}", Toast.LENGTH_LONG).show(); return
        }
        val code = (1000..9999).random().toString()
        val server = runCatching { java.net.ServerSocket(0) }.getOrElse {
            Toast.makeText(this, "Mislukt: ${it.message}", Toast.LENGTH_LONG).show(); return
        }
        val nsd = getSystemService(Context.NSD_SERVICE) as android.net.nsd.NsdManager
        val reg = object : android.net.nsd.NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: android.net.nsd.NsdServiceInfo) {}
            override fun onRegistrationFailed(i: android.net.nsd.NsdServiceInfo, e: Int) {}
            override fun onServiceUnregistered(i: android.net.nsd.NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: android.net.nsd.NsdServiceInfo, e: Int) {}
        }
        runCatching {
            nsd.registerService(android.net.nsd.NsdServiceInfo().apply {
                serviceName = "Thuisbasis ${Build.MODEL}"; serviceType = LAN_TYPE; port = server.localPort
            }, android.net.nsd.NsdManager.PROTOCOL_DNS_SD, reg)
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(TextView(this).apply {
            text = "Op het andere toestel: ⚙ → Overzetten naar ander toestel → Ontvangen via wifi. Kies daar dit toestel en vul deze code in:"
            textSize = 14f; setTextColor(0xFFB0B0B0.toInt())
        })
        box.addView(TextView(this).apply {
            text = code.toCharArray().joinToString(" "); textSize = 40f; setTextColor(Color.WHITE)
            gravity = android.view.Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)); typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        val status = TextView(this).apply { text = "Wachten op het andere toestel…"; textSize = 14f; setTextColor(0xFF9A9A9A.toInt()) }
        box.addView(status)
        box.addView(TextView(this).apply {
            text = "Niet gevonden? Kies daar ‘Handmatig’ en vul in: ${localIp() ?: "?"}:${server.localPort}"
            textSize = 12f; setTextColor(0xFF777777.toInt()); setPadding(0, dp(10), 0, 0)
        })
        SheetAlert(this).setTitle("Instellingen versturen").setView(box)
            .setPositiveButton("Sluiten", null)
            .setOnDismissListener { runCatching { nsd.unregisterService(reg) }; runCatching { server.close() } }
            .show()
        thread {
            var wrong = 0
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                runCatching {
                    sock.use { so ->
                        so.soTimeout = 20_000
                        val r = so.getInputStream().bufferedReader(); val w = so.getOutputStream().bufferedWriter()
                        if (r.readLine()?.trim() == code) {
                            w.write(payload); w.write("\n"); w.flush()
                            runOnUiThread { status.text = "Verstuurd ✓  Je kunt dit venster sluiten."; status.setTextColor(0xFF81C784.toInt()) }
                        } else {
                            w.write("ERR\n"); w.flush(); wrong++
                            runOnUiThread { status.text = "Verkeerde code ingevuld op het andere toestel" }
                            if (wrong >= 5) { runCatching { server.close() }; runOnUiThread { status.text = "Te vaak een verkeerde code; opnieuw beginnen." } }
                        }
                    }
                }
            }
        }
    }

    private fun receiveSettingsLan() {
        val nsd = getSystemService(Context.NSD_SERVICE) as android.net.nsd.NsdManager
        val found = mutableListOf<android.net.nsd.NsdServiceInfo>()
        val adapter = android.widget.ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, mutableListOf())
        val hintTv = TextView(this).apply { text = "Zoeken naar toestellen op de wifi…"; textSize = 14f; setTextColor(0xFF9A9A9A.toInt()); setPadding(dp(20), dp(8), dp(20), dp(8)) }
        val disc = object : android.net.nsd.NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { runOnUiThread { hintTv.text = "Zoeken lukt niet (fout $e). Kies ‘Handmatig’." } }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceFound(si: android.net.nsd.NsdServiceInfo) {
                if (!si.serviceType.contains("_thuisbasis")) return
                runOnUiThread {
                    if (found.none { it.serviceName == si.serviceName }) { found.add(si); adapter.add(si.serviceName.removePrefix("Thuisbasis ")) }
                    hintTv.text = "Tik op het toestel dat de instellingen verstuurt:"
                }
            }
            override fun onServiceLost(si: android.net.nsd.NsdServiceInfo) {
                runOnUiThread {
                    val i = found.indexOfFirst { it.serviceName == si.serviceName }
                    if (i >= 0) { found.removeAt(i); adapter.remove(adapter.getItem(i)) }
                }
            }
        }
        runCatching { nsd.discoverServices(LAN_TYPE, android.net.nsd.NsdManager.PROTOCOL_DNS_SD, disc) }
        val list = android.widget.ListView(this).apply { this.adapter = adapter }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(hintTv); addView(list) }
        val d = SheetAlert(this).setTitle("Instellingen ontvangen").setView(box)
            .setNegativeButton("Annuleren", null)
            .setNeutralButton("Handmatig") { _, _ ->
                val input = EditText(this).apply { hint = "IP-adres:poort (staat op het andere toestel)"; setSingleLine() }
                SheetAlert(this).setTitle("Handmatig verbinden")
                    .setView(LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) })
                    .setPositiveButton("Verder") { _, _ ->
                        val t = input.text.toString().trim()
                        val port = t.substringAfterLast(':', "").toIntOrNull()
                        if (port == null) Toast.makeText(this, "Vul in als 192.168.50.12:40123", Toast.LENGTH_LONG).show()
                        else askLanCode(t.substringBeforeLast(':'), port)
                    }.setNegativeButton("Annuleren", null).show()
            }
            .setOnDismissListener { runCatching { nsd.stopServiceDiscovery(disc) } }
            .show()
        list.setOnItemClickListener { _, _, i, _ ->
            val si = found.getOrNull(i) ?: return@setOnItemClickListener
            d.dismiss()
            @Suppress("DEPRECATION")
            nsd.resolveService(si, object : android.net.nsd.NsdManager.ResolveListener {
                override fun onResolveFailed(s: android.net.nsd.NsdServiceInfo, e: Int) {
                    runOnUiThread { Toast.makeText(this@MainActivity, "Toestel niet bereikbaar (fout $e). Probeer ‘Handmatig’.", Toast.LENGTH_LONG).show() }
                }
                @Suppress("DEPRECATION")
                override fun onServiceResolved(s: android.net.nsd.NsdServiceInfo) {
                    val host = s.host?.hostAddress ?: return
                    runOnUiThread { askLanCode(host, s.port) }
                }
            })
        }
    }

    private fun askLanCode(host: String, port: Int) {
        val input = EditText(this).apply {
            hint = "Code van 4 cijfers"; setSingleLine(); textSize = 24f
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        val msg = TextView(this).apply { setTextColor(0xFFFF8A80.toInt()); setPadding(0, dp(8), 0, 0) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0); addView(input); addView(msg) }
        val d = SheetAlert(this).setTitle("Code van het andere toestel").setView(box)
            .setPositiveButton("Ophalen", null).setNegativeButton("Annuleren", null).show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val code = input.text.toString().trim()
            msg.text = "Ophalen…"
            thread {
                val r = runCatching {
                    java.net.Socket().use { so ->
                        so.connect(java.net.InetSocketAddress(host, port), 5_000); so.soTimeout = 15_000
                        val w = so.getOutputStream().bufferedWriter(); w.write(code + "\n"); w.flush()
                        so.getInputStream().bufferedReader().readLine()?.trim().orEmpty()
                    }
                }
                runOnUiThread {
                    val text = r.getOrNull()
                    when {
                        text == null -> msg.text = "Geen verbinding: ${r.exceptionOrNull()?.message}"
                        !SettingsBackup.isCode(text) -> msg.text = "Code klopt niet"
                        else -> { d.dismiss(); importSettingsCode(text) }
                    }
                }
            }
        }
    }

    private fun qrBitmap(text: String): android.graphics.Bitmap {
        val hints = mapOf(
            com.google.zxing.EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.L,
            com.google.zxing.EncodeHintType.MARGIN to 2,
        )
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, hints)
        val scale = 8
        val w = m.width * scale; val h = m.height * scale
        val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) px[y * w + x] = if (m.get(x / scale, y / scale)) Color.BLACK else Color.WHITE
        return android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888)
    }

    private fun showSettingsQr() {
        run {
            thread {
                val r = runCatching { val code = SettingsBackup.exportQr(prefs()); code to qrBitmap(code) }
                runOnUiThread {
                    val (code, bmp) = r.getOrNull() ?: run {
                        SheetAlert(this).setTitle("QR-code maken mislukt")
                            .setMessage("Te veel gegevens voor één QR-code (${r.exceptionOrNull()?.message ?: ""}). Gebruik ‘Instellingen exporteren’ als bestand.")
                            .setPositiveButton("OK", null).show()
                        return@runOnUiThread
                    }
                    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), 0) }
                    box.addView(android.widget.ImageView(this).apply {
                        setImageBitmap(bmp); adjustViewBounds = true; setBackgroundColor(Color.WHITE)
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    box.addView(TextView(this).apply {
                        text = "Op het andere toestel: ⚙ → Overzetten via QR-code → QR-code scannen. Let op: de code bevat je wachtwoorden en sleutels, laat hem niet door anderen fotograferen."
                        textSize = 13f; setTextColor(0xFF9A9A9A.toInt()); setPadding(0, dp(10), 0, 0)
                    })
                    val lp = window.attributes; val oldBright = lp.screenBrightness
                    window.attributes = lp.apply { screenBrightness = 1f }   // helderder scherm scant makkelijker
                    SheetAlert(this).setTitle("Scan met het andere toestel").setView(ScrollView(this).apply { addView(box) })
                        .setPositiveButton("Klaar", null)
                        .setNeutralButton("Als tekst delen") { _, _ ->
                            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, code) }, "Instellingencode delen"))
                        }
                        .setOnDismissListener { window.attributes = window.attributes.apply { screenBrightness = oldBright } }
                        .show()
                }
            }
        }
    }

    private fun scanSettingsQr() {
        val opts = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE).build()
        com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(this, opts).startScan()
            .addOnSuccessListener { b -> importSettingsCode(b.rawValue ?: "") }
            .addOnFailureListener { e ->
                SheetAlert(this).setTitle("Scannen lukt niet")
                    .setMessage("${e.message ?: "Onbekende fout"}\n\nProbeer het zo nog eens (de scanner wordt de eerste keer door Google Play gedownload), of kies ‘Code plakken’.")
                    .setPositiveButton("OK", null).show()
            }
    }

    private fun pasteSettingsCode() {
        val clip = (getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip
            ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        val input = EditText(this).apply {
            hint = "Plak hier de code (begint met ${SettingsBackup.QR_PREFIX_OPEN})"
            if (SettingsBackup.isCode(clip)) setText(clip.trim())
            maxLines = 4
        }
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        SheetAlert(this).setTitle("Code plakken").setView(box)
            .setPositiveButton("Verder") { _, _ -> importSettingsCode(input.text.toString()) }
            .setNegativeButton("Annuleren", null).show()
    }

    private fun importSettingsCode(code: String) {
        if (!SettingsBackup.isCode(code)) {
            Toast.makeText(this, "Dit is geen instellingencode van Thuisbasis", Toast.LENGTH_LONG).show(); return
        }
        fun go(pin: String?) {
            thread {
                val r = runCatching { SettingsBackup.import(prefs(), code, pin) }
                runOnUiThread {
                    if (r.isSuccess) {
                        Toast.makeText(this, "${r.getOrNull()} instellingen overgenomen", Toast.LENGTH_LONG).show()
                        recreate()
                    } else SheetAlert(this).setTitle("Overzetten mislukt")
                        .setMessage(r.exceptionOrNull()?.message ?: "Onbekende fout").setPositiveButton("OK", null).show()
                }
            }
        }
        if (SettingsBackup.needsPin(code)) pinDialog("Pincode van de QR-code", twice = false) { go(it) }
        else SheetAlert(this).setTitle("Instellingen overnemen?")
            .setMessage("De instellingen van het andere toestel komen in plaats van die op dit toestel.")
            .setPositiveButton("Overnemen") { _, _ -> go(null) }.setNegativeButton("Annuleren", null).show()
    }

    private fun importSettings() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }, REQ_IMPORT)
    }

    @Deprecated("Activity-resultaat voor het opslaan/openen van het instellingenbestand")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) { pendingExport = null; return }
        when (requestCode) {
            REQ_EXPORT -> {
                val text = pendingExport ?: return
                pendingExport = null
                val ok = runCatching { contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } }.isSuccess
                SheetAlert(this)
                    .setTitle(if (ok) "Opgeslagen" else "Opslaan mislukt")
                    .setMessage(if (ok) "Stuur dit bestand naar het nieuwe toestel (WhatsApp, mail, Drive) en kies daar ⚙ → Instellingen importeren. Zonder de pincode is het onleesbaar."
                        else "Het bestand kon niet worden geschreven.")
                    .setPositiveButton("OK", null).show()
            }
            REQ_IMPORT -> {
                val text = runCatching { contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
                if (text.isNullOrBlank()) { Toast.makeText(this, "Bestand kon niet worden gelezen", Toast.LENGTH_LONG).show(); return }
                pinDialog("Pincode van het bestand", twice = false) { pin ->
                    thread {
                        val r = runCatching { SettingsBackup.import(prefs(), text, pin) }
                        runOnUiThread {
                            if (r.isSuccess) {
                                Toast.makeText(this, "${r.getOrNull()} instellingen teruggezet", Toast.LENGTH_LONG).show()
                                recreate()   // alles opnieuw opbouwen met de nieuwe instellingen
                            } else SheetAlert(this).setTitle("Importeren mislukt")
                                .setMessage(r.exceptionOrNull()?.message ?: "Onbekende fout").setPositiveButton("OK", null).show()
                        }
                    }
                }
            }
        }
    }

    private fun menuItem(viewId: Int, iconRes: Int, page: Int) {
        val item = findViewById<TextView>(viewId)
        getDrawable(iconRes)?.let { d ->
            val h = dp(28)
            val w = if (d.intrinsicHeight > 0) h * d.intrinsicWidth / d.intrinsicHeight else h
            d.setBounds(0, 0, w, h)
            item.setCompoundDrawablesRelative(d, null, null, null)
        }
        item.setOnClickListener { showSettingsPage(page) }
    }

    private fun saveUpdateSettings(close: Boolean = true) {
        prefs().edit()
            .putString(KEY_GH_TOKEN, ghTokenInput.text.toString().trim())
            .putBoolean(KEY_AUTO_UPDATE, autoUpdateSwitch.isChecked)
            .apply()
        if (close) showSettingsPage(PAGE_MENU)
    }

    private fun showSettings(show: Boolean) {
        if (show) {
            urlInput.setText(haUrl())
            localUrlInput.setText(haLocalUrl())
            tokenInput.setText(haToken())
            pveUrlInput.setText(pveUrl())
            pveTokenIdInput.setText(pveTokenId())
            pveSecretInput.setText(pveSecret())
            fritzUrlInput.setText(fritzUrl())
            fritzUserInput.setText(fritzUser())
            fritzPassInput.setText(fritzPass())
            showSettingsPage(PAGE_MENU)
        }
        settingsPanel.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun saveSettings() {
        prefs().edit()
            .putString(KEY_URL, urlInput.text.toString().trim().trimEnd('/'))
            .putString(KEY_URL_LOCAL, localUrlInput.text.toString().trim().trimEnd('/'))
            .putString(KEY_TOKEN, tokenInput.text.toString().trim())
            .putString(KEY_PVE_URL, pveUrlInput.text.toString().trim().trimEnd('/'))
            .putString(KEY_PVE_TOKEN_ID, pveTokenIdInput.text.toString().trim())
            .putString(KEY_PVE_SECRET, pveSecretInput.text.toString().trim())
            .putString(KEY_FRITZ_URL, fritzUrlInput.text.toString().trim().trimEnd('/'))
            .putString(KEY_FRITZ_USER, fritzUserInput.text.toString().trim())
            .putString(KEY_FRITZ_PASS, fritzPassInput.text.toString())
            // Opslaan = zelfondertekende certificaten opnieuw leren (bijv. na vernieuwen)
            .remove(KEY_PVE_PIN)
            .remove(KEY_FRITZ_PIN)
            .apply()
        vmInfo.clear()
        pveNodes.clear()
        haActiveUntil = 0L
        fritzPossibleChannels.clear()
        showSettingsPage(PAGE_API)
        refreshCurrentTab(force = true)
    }

    // ================= Updates via GitHub Releases =================
    // Haalt de nieuwste release op, downloadt de APK en laat Android hem installeren.

    private class Release(val version: String, val tag: String, val apiUrl: String, val size: Long)

    @Volatile private var pendingRelease: Release? = null
    @Volatile private var updateBusy = false
    @Volatile private var downloadBusy = false
    @Volatile private var installWhenFound = false
    private var installReceiver: BroadcastReceiver? = null

    /** "1.15" > "1.9": per onderdeel numeriek vergelijken. */
    private fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split('.', '-').map { it.toIntOrNull() ?: 0 }
        val l = local.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    private fun githubGet(url: String, accept: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = false
        conn.setRequestProperty("Accept", accept)
        conn.setRequestProperty("Authorization", "Bearer ${ghToken()}")
        conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        conn.setRequestProperty("User-Agent", "thuisapp")
        return conn
    }

    private fun setUpdateStatus(text: String) = runOnUiThread { updateStatus.text = text }

    private fun checkForUpdate(manual: Boolean) {
        if (ghToken().isEmpty()) {
            if (manual) setUpdateStatus("Vul eerst het GitHub-token in.")
            return
        }
        if (updateBusy) return
        updateBusy = true
        if (manual) setUpdateStatus("Controleren…")
        thread {
            try {
                val conn = githubGet("https://api.github.com/repos/$UPDATE_REPO/releases/latest", "application/vnd.github+json")
                val code = conn.responseCode
                if (code != 200) {
                    val msg = when (code) {
                        401 -> "GitHub-token ongeldig of verlopen."
                        403 -> "GitHub weigert toegang (rechten van het token?)."
                        404 -> "Geen release gevonden, of het token heeft geen toegang tot $UPDATE_REPO."
                        else -> "GitHub gaf fout $code."
                    }
                    if (manual) setUpdateStatus(msg)
                    return@thread
                }
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val tag = json.optString("tag_name")
                val version = tag.removePrefix("v").substringBefore('-')
                val assets = json.optJSONArray("assets") ?: JSONArray()
                var apk: JSONObject? = null
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) { apk = a; break }
                }
                if (!isNewer(version, BuildConfig.VERSION_NAME)) {
                    pendingRelease = null
                    installWhenFound = false
                    runOnUiThread { updateBanner.visibility = View.GONE }
                    if (manual) setUpdateStatus("Je hebt de nieuwste versie (${BuildConfig.VERSION_NAME}).")
                    return@thread
                }
                if (apk == null) {
                    if (manual) setUpdateStatus("Versie $version gevonden, maar zonder APK.")
                    return@thread
                }
                val rel = Release(version, tag, apk.optString("url"), apk.optLong("size"))
                pendingRelease = rel
                runOnUiThread {
                    updateBanner.text = "⬆  Versie $version beschikbaar – tik om bij te werken"
                    updateBanner.visibility = View.VISIBLE
                    updateStatus.text = "Versie $version beschikbaar."
                    if (manual || installWhenFound) {
                        installWhenFound = false
                        startUpdate(rel)
                    }
                }
            } catch (e: Exception) {
                if (manual) setUpdateStatus("Kan GitHub niet bereiken: ${e.message}")
            } finally {
                updateBusy = false
            }
        }
    }

    private fun startUpdate(rel: Release) {
        // Android vraagt eenmalig toestemming om apps te installeren vanuit deze app
        if (!packageManager.canRequestPackageInstalls()) {
            SheetAlert(this)
                .setTitle("Toestemming nodig")
                .setMessage("Sta in het volgende scherm 'Deze bron toestaan' aan, ga terug en tik nogmaals op bijwerken.")
                .setPositiveButton("Openen") { _, _ ->
                    startActivity(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                    )
                }
                .setNegativeButton("Annuleren", null)
                .show()
            return
        }
        if (downloadBusy) return
        downloadBusy = true
        runOnUiThread {
            updateBanner.text = "Versie ${rel.version} downloaden…"
            updateStatus.text = "Versie ${rel.version} downloaden…"
        }
        thread {
            try {
                val file = downloadApk(rel)
                runOnUiThread {
                    updateBanner.text = "Versie ${rel.version} installeren…"
                    updateStatus.text = "Installeren…"
                }
                installApk(file)
            } catch (e: Exception) {
                runOnUiThread {
                    updateBanner.text = "⬆  Bijwerken mislukt – tik om opnieuw te proberen"
                    updateStatus.text = "Bijwerken mislukt: ${e.message}"
                }
            } finally {
                downloadBusy = false
            }
        }
    }

    /** Download via de GitHub-API; die verwijst door naar een tijdelijke link zonder token. */
    private fun downloadApk(rel: Release): File {
        var conn = githubGet(rel.apiUrl, "application/octet-stream")
        var code = conn.responseCode
        if (code in 300..399) {
            val location = conn.getHeaderField("Location") ?: throw IOException("Geen downloadlink")
            conn.disconnect()
            conn = URL(location).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", "thuisapp")
            code = conn.responseCode
        }
        if (code != 200) throw IOException("download gaf fout $code")
        val file = File(cacheDir, "update.apk")
        var done = 0L
        var lastShown = 0L
        conn.inputStream.use { input ->
            file.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (rel.size > 0 && done - lastShown > 512 * 1024) {
                        lastShown = done
                        val pct = (done * 100 / rel.size).toInt()
                        runOnUiThread { updateBanner.text = "Versie ${rel.version} downloaden… $pct%" }
                    }
                }
            }
        }
        if (rel.size > 0 && file.length() != rel.size) throw IOException("download onvolledig")
        return file
    }

    private fun installApk(file: File) {
        val installer = packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(packageName)
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            file.inputStream().use { input ->
                session.openWrite("thuisapp.apk", 0, file.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            registerInstallReceiver()
            val intent = Intent(ACTION_INSTALL_DONE).setPackage(packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(this, sessionId, intent, flags)
            session.commit(pi.intentSender)
        }
    }

    private fun registerInstallReceiver() {
        if (installReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION")
                        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        if (confirm != null) startActivity(confirm)
                    }
                    PackageInstaller.STATUS_SUCCESS -> {
                        updateStatus.text = "Bijgewerkt."
                    }
                    else -> {
                        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "onbekende fout"
                        updateBanner.text = "⬆  Installeren mislukt – tik om opnieuw te proberen"
                        updateStatus.text = "Installeren mislukt: $msg"
                    }
                }
            }
        }
        val filter = IntentFilter(ACTION_INSTALL_DONE)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(receiver, filter)
        }
        installReceiver = receiver
    }

    // ================= Home Assistant: schakelaars per ruimte =================
    // Elke schakelaar bedient een vaste lijst lampen (LIGHT_GROUPS bovenaan).

    private class HaLight(val id: String, val name: String, val state: String, val brightness: Int? = null, val dimmable: Boolean = false)
    private class GroupCard(val root: LinearLayout, val name: TextView, val sub: TextView, val sw: Switch, val seek: SeekBar) { var dragging = false }

    private val groupCards = mutableListOf<GroupCard>()
    private val groupMembers = MutableList(LIGHT_GROUPS.size) { emptyList<HaLight>() }
    private var updatingGroupSwitches = false

    private fun buildGroupCards() {
        LIGHT_GROUPS.forEachIndexed { index, (title, _) ->
            // Kaart: bovenaan naam + schakelaar, daaronder een schuif voor de helderheid
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = dp(88)
                setPadding(dp(20), dp(14), dp(20), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val name = TextView(this).apply {
                text = title.ifEmpty { "Stekker" }
                textSize = 21f
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
            }
            val sub = TextView(this).apply {
                text = "Laden…"
                textSize = 14f
                setTextColor(0xFFB0B0B0.toInt())
            }
            val sw = Switch(this).apply {
            styleSwitch(this)
                scaleX = 1.3f
                scaleY = 1.3f
            }
            texts.addView(name)
            texts.addView(sub)
            top.addView(texts)
            top.addView(sw)
            root.addView(top)
            val seek = SeekBar(this).apply {
                max = 100
                visibility = View.GONE
                progressTintList = ColorStateList.valueOf(AMBER)
                thumbTintList = ColorStateList.valueOf(AMBER)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
            }
            root.addView(seek)

            sw.setOnCheckedChangeListener { _, checked -> if (!updatingGroupSwitches) setGroup(index, checked) }
            root.setOnClickListener { if (sw.isEnabled) sw.toggle() }
            groupList.addView(root)
            val gc = GroupCard(root, name, sub, sw, seek)
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) sub.text = "Helderheid ${p.coerceAtLeast(1)}%"
                }
                override fun onStartTrackingTouch(sb: SeekBar) { gc.dragging = true }
                override fun onStopTrackingTouch(sb: SeekBar) {
                    gc.dragging = false
                    setGroupBrightness(index, sb.progress.coerceAtLeast(1))
                }
            })
            groupCards.add(gc)
            styleGroupCard(index, null)
        }
    }

    private fun styleGroupCard(index: Int, on: Boolean?) {
        groupCards[index].root.background = GradientDrawable().apply {
            setColor(if (on == true) 0xFF3A2E10.toInt() else 0xFF1E1E1E.toInt())
            cornerRadius = dp(14).toFloat()
            if (on == true) setStroke(dp(1), AMBER)
        }
    }

    private fun refreshLights() {
        if ((haUrl().isEmpty() && haLocalUrl().isEmpty()) || haToken().isEmpty()) {
            statusText.text = "Vul de Home Assistant-gegevens in via ⚙"
            return
        }
        if (haBusy) return
        thread {
            try {
                val arr = JSONArray(haRequest("GET", "/api/states", null))
                val byId = mutableMapOf<String, HaLight>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.optString("entity_id")
                    // Lampen, plus schakelaars (stekkers) die met naam in een groep staan
                    if (!id.startsWith("light.") && !(id.startsWith("switch.") && LIGHT_GROUPS.any { g -> id in g.second })) continue
                    val name = o.optJSONObject("attributes")?.optString("friendly_name")
                        ?.takeIf { it.isNotBlank() } ?: id.removePrefix("light.")
                    val at = o.optJSONObject("attributes")
                    val modes = at?.optJSONArray("supported_color_modes")
                        ?.let { m -> (0 until m.length()).map { m.optString(it) } }.orEmpty()
                    val dim = modes.any { it != "onoff" } || at?.has("brightness") == true
                    val br = at?.optInt("brightness", -1)?.takeIf { it >= 0 }
                    byId[id] = HaLight(id, name, o.optString("state"), br, dim)
                }
                // Lamp die niet (meer) in Home Assistant bestaat → tonen als "niet gevonden"
                val fixed = LIGHT_GROUPS.flatMap { it.second }.filter { !it.startsWith("~") }.toSet()
                val members = LIGHT_GROUPS.map { (_, ids) ->
                    ids.flatMap { id ->
                        if (id.startsWith("~")) {
                            val w = id.drop(1)
                            byId.values.filter { l -> l.id.startsWith("light.") && l.id !in fixed &&
                                (w in l.id.lowercase(NL) || w in l.name.lowercase(NL)) }.sortedBy { it.name }
                        } else listOf(byId[id] ?: HaLight(id, id.substringAfter('.'), "not_found"))
                    }
                }
                runOnUiThread { showGroups(members) }
            } catch (e: Exception) {
                runOnUiThread {
                    groupCards.forEachIndexed { i, c ->
                        c.sub.text = "—"
                        styleGroupCard(i, null)
                    }
                    statusText.text = "Geen verbinding:\n${e.message ?: e.javaClass.simpleName}"
                }
            }
        }
    }

    private fun showGroups(members: List<List<HaLight>>) {
        updatingGroupSwitches = true
        members.forEachIndexed { i, list ->
            groupMembers[i] = list
            val card = groupCards[i]
            val usable = list.filter { it.state == "on" || it.state == "off" }
            val onCount = usable.count { it.state == "on" }
            card.sw.isEnabled = usable.isNotEmpty()
            if (LIGHT_GROUPS[i].first.isEmpty()) list.firstOrNull { it.state != "not_found" }?.let { card.name.text = it.name }
            card.sw.isChecked = onCount > 0
            // Helderheid: gemiddelde van de dimbare lampen die aan staan
            val dims = usable.filter { it.dimmable }
            val onDims = dims.filter { it.state == "on" && it.brightness != null }
            val pct = if (onDims.isEmpty()) null else Math.round(onDims.sumOf { it.brightness!! } / onDims.size / 2.55).toInt().coerceIn(1, 100)
            card.seek.visibility = if (dims.isEmpty()) View.GONE else View.VISIBLE
            if (!card.dragging) card.seek.progress = pct ?: 0
            if (!card.dragging) card.sub.text = when {
                list.isEmpty() -> "Geen lampen gevonden"
                usable.isEmpty() -> "Niet bereikbaar"
                usable.size == 1 -> if (onCount > 0) "Aan" else "Uit"
                onCount == 0 -> "Uit  ·  ${usable.size} lampen"
                onCount == usable.size -> "Aan  ·  ${usable.size} lampen"
                else -> "$onCount van ${usable.size} aan"
            } + (pct?.let { "  ·  $it%" } ?: "")
            card.sub.setTextColor(if (onCount > 0) AMBER else 0xFFB0B0B0.toInt())
            styleGroupCard(i, if (usable.isEmpty()) null else onCount > 0)
        }
        updatingGroupSwitches = false
        statusText.text = haRouteLabel()
    }

    /** Schuif: alle dimbare lampen van de groep op deze helderheid (zet ze ook aan). */
    private fun setGroupBrightness(index: Int, pct: Int) {
        val ids = groupMembers[index].filter { it.dimmable && it.state != "not_found" }.map { it.id }
        if (ids.isEmpty()) return
        haBusy = true
        thread {
            try {
                haRequest("POST", "/api/services/light/turn_on",
                    JSONObject().put("entity_id", JSONArray(ids)).put("brightness_pct", pct).toString())
            } catch (e: Exception) {
                runOnUiThread { statusText.text = "Dimmen mislukt:\n${e.message}" }
            } finally {
                haBusy = false
                handler.postDelayed({ refreshLights() }, 700)
            }
        }
    }

    /** Aan = alle lampen van de groep aan; uit = allemaal uit. */
    private fun setGroup(index: Int, on: Boolean) {
        val ids = groupMembers[index].filter { it.state != "not_found" }.map { it.id }
        if (ids.isEmpty()) return
        haBusy = true
        thread {
            try {
                // Per soort: lampen via light.*, stekkers via switch.*
                ids.groupBy { it.substringBefore('.') }.forEach { (domain, list) ->
                    haRequest(
                        "POST", "/api/services/$domain/${if (on) "turn_on" else "turn_off"}",
                        JSONObject().put("entity_id", JSONArray(list)).toString()
                    )
                }
            } catch (e: Exception) {
                runOnUiThread { statusText.text = "Schakelen mislukt:\n${e.message}" }
            } finally {
                Thread.sleep(500)
                runOnUiThread {
                    haBusy = false
                    refreshLights()
                }
            }
        }
    }

    /** Lang indrukken: laat zien welke lampen onder deze schakelaar vallen. */
    private fun showGroupMembers(index: Int) {
        val list = groupMembers[index]
        val text = list.joinToString("\n") { l ->
            val st = when (l.state) {
                "on" -> "aan"
                "off" -> "uit"
                "not_found" -> "niet gevonden in Home Assistant"
                else -> "niet bereikbaar"
            }
            "• ${l.name} ($st)\n   ${l.id}"
        }
        SheetAlert(this)
            .setTitle(LIGHT_GROUPS[index].first)
            .setMessage(text)
            .setPositiveButton("OK", null)
            .show()
    }

    // ---------- Thuis lokaal, onderweg via Nabu Casa ----------
    // De app probeert eerst het lokale adres (kort, 1,5 s). Lukt dat, dan gaat alles lokaal;
    // anders via het externe adres. De keuze wordt 60 s onthouden en direct herzien als een
    // verzoek mislukt (bijvoorbeeld als je de deur uit loopt).

    @Volatile private var haActiveBase: String? = null
    @Volatile private var haActiveUntil = 0L

    @Synchronized
    private fun haBase(): String {
        val cached = haActiveBase
        if (cached != null && System.currentTimeMillis() < haActiveUntil) return cached
        val local = haLocalUrl()
        val chosen = if (local.isNotEmpty() && probeHa(local)) local else haUrl().ifEmpty { local }
        haActiveBase = chosen
        haActiveUntil = System.currentTimeMillis() + 60_000
        return chosen
    }

    private fun probeHa(base: String): Boolean = try {
        val c = URL("$base/api/").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 1_500
            c.readTimeout = 2_500
            c.setRequestProperty("Authorization", "Bearer ${haToken()}")
            c.responseCode in 200..299
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        false
    }

    /** "thuis" of "Nabu Casa", voor de statusregel. */
    private fun haRouteLabel(): String {
        val base = haActiveBase ?: return ""
        return if (base == haLocalUrl() && base.isNotEmpty()) "via thuisnetwerk" else "via Nabu Casa"
    }

    private fun haRequest(method: String, path: String, json: String?): String {
        val base = haBase()
        return try {
            haRequestAt(base, method, path, json)
        } catch (e: java.io.IOException) {
            // Netwerk gewisseld? Andere route proberen.
            val other = listOf(haLocalUrl(), haUrl()).firstOrNull { it.isNotEmpty() && it != base } ?: throw e
            val result = haRequestAt(other, method, path, json)
            haActiveBase = other
            haActiveUntil = System.currentTimeMillis() + 60_000
            result
        }
    }

    private fun haRequestAt(base: String, method: String, path: String, json: String?): String {
        val conn = URL(base + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 5_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("Authorization", "Bearer ${haToken()}")
            conn.setRequestProperty("Content-Type", "application/json")
            if (json != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(json.toByteArray()) }
            }
            val code = conn.responseCode
            if (code == 401) throw Exception("Token ongeldig (401)")
            if (code == 404) throw Exception("Niet gevonden (404)")
            if (code !in 200..299) throw Exception("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    // ================= Verbruik (HomeWizard via HA-statistieken), van–tot =================

    private class UsageIds(val import: List<String>, val export: List<String>, val gas: List<String>, val price: String?, val charger: List<String>,
                           val solar: List<String> = emptyList())
    @Volatile private var usageIds: UsageIds? = null

    private fun haStats(): HaStats = HaStats(haBase(), haToken())

    /** Welke statistieken horen bij de P1-meter: afname, teruglevering, gas; plus de uurprijs. */
    @Volatile private var usageKwhSeen: List<String> = emptyList()

    private fun findUsageIds(): UsageIds {
        usageIds?.let { return it }
        val all = haStats().listIds()
        val kwh = all.filter { it.value.equals("kWh", true) || it.value.equals("Wh", true) }.keys.toList()
        usageKwhSeen = kwh
        // Eerst de statistieken van dezelfde P1-meter als "Stroom nu" (zelfde voorvoegsel)
        val prefix = DASH_POWER.substringBeforeLast("_active_power").substringBeforeLast("_")
        val p1 = kwh.filter { it.startsWith(prefix) || "p1" in it }.ifEmpty { kwh }
        val tariff = Regex("tarif|tariff|_t1|_t2|_t_1|_t_2|_dal|_piek|_normaal")
        fun pick(words: List<String>): List<String> {
            val hits = p1.filter { id -> words.any { it in id } }
            hits.filter { !tariff.containsMatchIn(it) }.let { if (it.isNotEmpty()) return listOf(it.minByOrNull { s -> s.length }!!) }
            return hits   // alleen per tarief beschikbaar: dan alle tarieven optellen
        }
        val imp = pick(listOf("energy_import", "power_import", "energie_import", "import", "afname", "verbruik", "consumption"))
        val exp = pick(listOf("energy_export", "power_export", "energie_export", "export", "teruglever", "production", "productie"))
            .filter { it !in imp }
        // Gas: oude sensor bij de P1-meter én de nieuwe op het aparte apparaat "Gasmeter" (na een update van HomeWizard)
        val gas = all.filter { (id, u) -> "gas" in id && (u.contains("m³") || u.contains("m3")) }.keys
            .let { g -> g.filter { Regex("total|totaal|gas_meter").containsMatchIn(it) }.ifEmpty { g.toList() } }
        // Laadpaal (Peblar): de totale meterstand, niet die van één laadsessie
        // Alle totaalmeters van de laadpaal (oud én nieuw, na opnieuw toevoegen van de integratie)
        val charger = kwh.filter { "peblar" in it && !Regex("sessie|session").containsMatchIn(it) }
            .let { c -> c.filter { Regex("levensduur|lifetime|totaal|total").containsMatchIn(it) }.ifEmpty { c.take(1) } }
        // Opgewekt: totaalmeter van de omvormer (GoodWe eerst; anders op naam, niet "vandaag", geen verwachting)
        val solar = goodweIds().third?.takeIf { it in kwh }?.let { listOf(it) } ?: kwh.filter { id -> SOLAR_RX.containsMatchIn(id) && !SOLAR_NOT.containsMatchIn(id) &&
            !Regex("today|vandaag|daily|_dag|_day").containsMatchIn(id) && id !in imp && id !in exp }
            .let { s -> s.filter { Regex("total|totaal|lifetime|energy|energie|production|opgewekt").containsMatchIn(it) }.ifEmpty { s }.take(1) }
        val r = UsageIds(imp, exp, gas, DASH_PRICE.takeIf { it in all.keys }, charger, solar)
        if (imp.isNotEmpty()) usageIds = r
        return r
    }

    private fun buildUsageCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(14))
            background = GradientDrawable().apply { setColor(0xFF1E1E1E.toInt()); cornerRadius = dp(14).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        card.addView(TextView(this).apply { text = "📈  Verbruik"; textSize = 13f; setTextColor(0xFFB0B0B0.toInt()) })
        // Live: zon, net en huis (wordt bijgewerkt met "Stroom nu")
        usageLive = List(3) {
            TextView(this).apply {
                textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; maxLines = 2
                setPadding(dp(6), dp(7), dp(6), dp(7))
                background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(10).toFloat() }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (it > 0) marginStart = dp(6) }
            }
        }
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, dp(2))
            usageLive.forEach { addView(it) }
        })
        updateUsageLive()
        val cal = java.util.Calendar.getInstance()
        fun dayStart(c: java.util.Calendar) = (c.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }
        var from = dayStart(cal).apply { set(java.util.Calendar.DAY_OF_MONTH, 1) }.timeInMillis
        var to = dayStart(cal).apply { add(java.util.Calendar.DAY_OF_YEAR, 1) }.timeInMillis   // tot = einde van de dag (exclusief)
        val dFmt = java.text.SimpleDateFormat("d MMM yyyy", NL)
        fun dateBtn() = TextView(this).apply {
            textSize = 15f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(12).toFloat() }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val fromBtn = dateBtn(); val toBtn = dateBtn()
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(4))
            addView(TextView(this@MainActivity).apply { text = "van"; textSize = 12f; setTextColor(0xFF9A9A9A.toInt()); setPadding(0, 0, dp(8), 0) })
            addView(fromBtn)
            addView(TextView(this@MainActivity).apply { text = "tot"; textSize = 12f; setTextColor(0xFF9A9A9A.toInt()); setPadding(dp(10), 0, dp(8), 0) })
            addView(toBtn)
        })
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, dp(6)) }
        card.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        val big = TextView(this).apply { textSize = 26f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD); text = "…" }
        val cmp = TextView(this).apply { textSize = 12f; setTextColor(0xFF9A9A9A.toInt()) }
        val details = TextView(this).apply { textSize = 12f; setTextColor(0xFFFFC94D.toInt()); setPadding(0, dp(6), 0, 0) }
        // Kerncijfers als tegels, twee per rij
        val tiles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
        fun fillTiles(list: List<Triple<String, String, Int>>) {
            tiles.removeAllViews()
            list.chunked(2).forEach { pair ->
                tiles.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                    pair.forEachIndexed { i, (label, value, color) ->
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(10), dp(8), dp(10), dp(8))
                            background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(10).toFloat() }
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) marginStart = dp(6) }
                            addView(TextView(this@MainActivity).apply { text = label; textSize = 11f; setTextColor(0xFF9A9A9A.toInt()) })
                            addView(TextView(this@MainActivity).apply { text = value; textSize = 16f; setTextColor(color); setTypeface(typeface, Typeface.BOLD) })
                        })
                    }
                    if (pair.size == 1) addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(6) })
                })
            }
        }
        val bars = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(90)).apply { topMargin = dp(10) }
        }
        val axis = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val axisL = TextView(this).apply { textSize = 11f; setTextColor(0xFF8A8A8A.toInt()); layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        val axisR = TextView(this).apply { textSize = 11f; setTextColor(0xFF8A8A8A.toInt()) }
        axis.addView(axisL); axis.addView(axisR)
        card.addView(big); card.addView(cmp); card.addView(tiles); card.addView(details); card.addView(bars); card.addView(axis)
        var seq = 0

        fun fmt(v: Double, dec: Int = 1) = String.format(NL, "%,.${dec}f", v)
        fun load() {
            fromBtn.text = dFmt.format(java.util.Date(from))
            toBtn.text = dFmt.format(java.util.Date(to - 1))
            val my = ++seq
            big.text = "…"; cmp.text = ""; details.text = "Laden…"; details.visibility = View.VISIBLE; tiles.removeAllViews()
            thread {
                val r = runCatching {
                    val ids = findUsageIds()
                    if (ids.import.isEmpty()) throw IOException("geen meterstand voor afname gevonden. Energie-statistieken in HA: " +
                        usageKwhSeen.take(12).joinToString(", ").ifEmpty { "geen (staat de P1-meter in het Energie-dashboard?)" })
                    val span = to - from
                    val period = when { span <= 2 * 86_400_000L -> "hour"; span <= 62 * 86_400_000L -> "day"; else -> "month" }
                    val st = haStats()
                    val wanted = ids.import + ids.export + ids.gas + ids.charger + ids.solar
                    val sums = st.during(wanted, from, to, period, "change")
                    val prev = st.during(wanted, from - span, from, if (period == "hour") "day" else period, "change")
                    // Kosten: per uur afname × uurprijs (alleen bij een redelijke periode)
                    var cost: Double? = null
                    if (ids.price != null && span <= 400 * 86_400_000L) {
                        val hourly = st.during(ids.import + ids.charger, from, to, "hour", "change")
                        val price = st.during(listOf(ids.price), from, to, "hour", "mean")[ids.price].orEmpty().associate { it.start to it.value }
                        if (price.isNotEmpty()) {
                            var c = 0.0
                            val byHour = HashMap<Long, Double>()
                            ids.import.forEach { id -> hourly[id].orEmpty().forEach { byHour[it.start] = (byHour[it.start] ?: 0.0) + it.value } }
                            // Laadpaal betalen we niet: per uur aftrekken (niet onder nul, bijv. bij laden op zonnestroom)
                            val ch = HashMap<Long, Double>()
                            ids.charger.forEach { c -> hourly[c].orEmpty().forEach { ch[it.start] = (ch[it.start] ?: 0.0) + it.value } }
                            ch.forEach { (t, v) -> byHour[t]?.let { byHour[t] = (it - v).coerceAtLeast(0.0) } }
                            byHour.forEach { (t, kwh) -> price[t]?.let { p -> c += kwh * (if (p > 10) p / 10_000_000.0 else p) } }
                            cost = c
                        }
                    }
                    Triple(ids, Triple(sums, prev, cost), period)
                }
                runOnUiThread {
                    if (my != seq) return@runOnUiThread
                    val res = r.getOrNull() ?: run { big.text = "—"; details.visibility = View.VISIBLE; details.text = "Niet beschikbaar: ${r.exceptionOrNull()?.message}"; return@runOnUiThread }
                    val (ids, data, period) = res
                    val (sums, prev, cost) = data
                    fun total(m: Map<String, List<HaStats.Point>>, l: List<String>) = l.sumOf { id -> m[id].orEmpty().sumOf { it.value } }
                    // Afname per tijdvak, min wat de laadpaal in dat tijdvak gebruikte (niet onder nul)
                    fun netBuckets(m: Map<String, List<HaStats.Point>>): java.util.TreeMap<Long, Double> {
                        val b = java.util.TreeMap<Long, Double>()
                        ids.import.forEach { id -> m[id].orEmpty().forEach { b[it.start] = (b[it.start] ?: 0.0) + it.value } }
                        val ch = HashMap<Long, Double>()
                        ids.charger.forEach { c -> m[c].orEmpty().forEach { ch[it.start] = (ch[it.start] ?: 0.0) + it.value } }
                        ch.forEach { (t, v) -> b[t]?.let { b[t] = (it - v).coerceAtLeast(0.0) } }
                        return b
                    }
                    val buckets = netBuckets(sums)
                    val imp = buckets.values.sum(); val exp = total(sums, ids.export)
                    // Gas: per periode de nieuwe gasmeter als die er al was, anders de oude; nooit negatief
                    // (de oude sensor maakte een terugsprong toen HomeWizard hem afschafte)
                    val gas = if (ids.gas.isEmpty()) null else {
                        val (newIds, oldIds) = ids.gas.partition { "gas_meter" in it }
                        fun perBucket(l: List<String>) = HashMap<Long, Double>().also { m ->
                            l.forEach { id -> sums[id].orEmpty().forEach { p -> m[p.start] = (m[p.start] ?: 0.0) + p.value.coerceAtLeast(0.0) } }
                        }
                        val nw = perBucket(newIds); val od = perBucket(oldIds)
                        (nw.keys + od.keys).sumOf { t -> nw[t] ?: od[t] ?: 0.0 }
                    }
                    val car = if (ids.charger.isEmpty()) null else total(sums, ids.charger)
                    // Vanaf wanneer meet HA de laadpaal? (eerste tijdvak met gegevens)
                    val carFirst = ids.charger.mapNotNull { c -> sums[c]?.minOfOrNull { it.start } }.minOrNull()
                    val pImp = netBuckets(prev).values.sum()
                    big.text = "${fmt(imp)} kWh"
                    cmp.text = if (pImp > 0) "afgenomen · vorige periode ${fmt(pImp)} kWh (${if (imp >= pImp) "+" else ""}${fmt((imp - pImp) / pImp * 100, 0)}%)" else "afgenomen"
                    val pv = ids.solar.sumOf { id -> sums[id].orEmpty().sumOf { it.value.coerceAtLeast(0.0) } }
                    val white = Color.WHITE
                    fillTiles(listOfNotNull(
                        if (ids.export.isNotEmpty()) Triple("Teruggeleverd", "${fmt(exp)} kWh", GREEN) else null,
                        if (ids.export.isNotEmpty()) Triple("Netto van het net", "${fmt(imp - exp)} kWh", white) else null,
                        if (pv > 0.05) Triple("☀ Opgewekt", "${fmt(pv)} kWh", 0xFFFFC94D.toInt()) else null,
                        if (pv > 0.05) Triple("Zelf gebruikt", "${fmt((pv - exp).coerceAtLeast(0.0))} kWh", 0xFFFFC94D.toInt()) else null,
                        gas?.let { Triple("Gas", "${fmt(it, 2)} m³", 0xFF4FC3F7.toInt()) },
                        cost?.let { Triple("Stroomkosten (Zonneplan)", "€ ${fmt(it, 2)}", white) },
                        car?.takeIf { it > 0.05 }?.let { Triple("Laadpaal (niet meegeteld)", "${fmt(it)} kWh", 0xFFB0B0B0.toInt()) },
                    ))
                    details.text = listOfNotNull(
                        carFirst?.takeIf { it > from + 86_400_000L }?.let {
                            "⚠ Laadpaal pas gemeten vanaf ${java.text.SimpleDateFormat("d MMM yyyy", NL).format(java.util.Date(it))}; daarvoor zit de auto nog in de afname"
                        },
                        if (ids.charger.isNotEmpty() && carFirst == null) "⚠ Geen laadpaalgegevens in deze periode; laden zit nog in de afname" else null,
                    ).joinToString("\n")
                    details.visibility = if (details.text.isEmpty()) View.GONE else View.VISIBLE
                    // Staafjes: afname per uur/dag/maand (zonder laadpaal)
                    bars.removeAllViews()
                    val max = (buckets.values.maxOrNull() ?: 0.0).coerceAtLeast(0.001)
                    val lbl = java.text.SimpleDateFormat(when (period) { "hour" -> "EEE HH:mm"; "day" -> "EEE d MMM"; else -> "MMMM yyyy" }, NL)
                    buckets.forEach { (t, v) ->
                        bars.addView(View(this).apply {
                            background = GradientDrawable().apply { setColor(0xFF26A69A.toInt()); cornerRadius = dp(2).toFloat() }
                            layoutParams = LinearLayout.LayoutParams(0, (dp(90) * (v / max)).toInt().coerceAtLeast(dp(2)), 1f).apply { marginEnd = dp(1) }
                            isClickable = true
                            setOnClickListener { Toast.makeText(this@MainActivity, "${lbl.format(java.util.Date(t))}: ${fmt(v, 2)} kWh", Toast.LENGTH_SHORT).show() }
                        })
                    }
                    val axFmt = java.text.SimpleDateFormat(when (period) { "hour" -> "EEE HH:mm"; "day" -> "d MMM"; else -> "MMM yyyy" }, NL)
                    axisL.text = if (buckets.isEmpty()) "" else axFmt.format(java.util.Date(buckets.firstKey()))
                    axisR.text = if (buckets.isEmpty()) "" else "${axFmt.format(java.util.Date(buckets.lastKey()))} · per ${when (period) { "hour" -> "uur"; "day" -> "dag"; else -> "maand" }}"
                }
            }
        }
        fun pickDate(isFrom: Boolean) {
            val c = java.util.Calendar.getInstance().apply { timeInMillis = if (isFrom) from else to - 1 }
            android.app.DatePickerDialog(this, { _, y, m, d ->
                val picked = java.util.Calendar.getInstance().apply { set(y, m, d, 0, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
                if (isFrom) { from = picked; if (to <= from) to = from + 86_400_000L }
                else { to = picked + 86_400_000L; if (from >= to) from = to - 86_400_000L }
                load()
            }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show()
        }
        fromBtn.isClickable = true; fromBtn.setOnClickListener { pickDate(true) }
        toBtn.isClickable = true; toBtn.setOnClickListener { pickDate(false) }
        fun chip(label: String, set: () -> Unit) = chips.addView(TextView(this).apply {
            text = label; textSize = 12f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(14).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
            isClickable = true; setOnClickListener { set(); load() }
        })
        val today = { dayStart(java.util.Calendar.getInstance()) }
        chip("Vandaag") { from = today().timeInMillis; to = from + 86_400_000L }
        chip("Gisteren") { to = today().timeInMillis; from = to - 86_400_000L }
        chip("7 dagen") { to = today().timeInMillis + 86_400_000L; from = to - 7 * 86_400_000L }
        chip("Deze maand") { from = today().apply { set(java.util.Calendar.DAY_OF_MONTH, 1) }.timeInMillis; to = today().timeInMillis + 86_400_000L }
        chip("Vorige maand") {
            val s = today().apply { set(java.util.Calendar.DAY_OF_MONTH, 1); add(java.util.Calendar.MONTH, -1) }
            from = s.timeInMillis; to = (s.clone() as java.util.Calendar).apply { add(java.util.Calendar.MONTH, 1) }.timeInMillis
        }
        chip("Dit jaar") { from = today().apply { set(java.util.Calendar.DAY_OF_YEAR, 1) }.timeInMillis; to = today().timeInMillis + 86_400_000L }
        chip("12 maanden") { to = today().timeInMillis + 86_400_000L; from = today().apply { add(java.util.Calendar.YEAR, -1) }.timeInMillis }
        card.post { load() }
        return card
    }

    // ================= Proxmox =================

    private class VmInfo(val node: String, val type: String, val name: String)

    private class VmCard(
        val title: TextView,
        val status: TextView,
        val cpuText: TextView,
        val cpuBar: ProgressBar,
        val netText: TextView,
        val memText: TextView,
        val btnShutdown: Button,
        val btnReboot: Button,
        val btnStart: Button,
    )

    private class NetSample(val netIn: Long, val netOut: Long, val timeMs: Long)

    private val vmInfo = ConcurrentHashMap<Int, VmInfo>()
    private val vmCards = mutableMapOf<Int, VmCard>()
    private val prevNet = ConcurrentHashMap<Int, NetSample>()
    private var pveMessageUntil = 0L

    private fun refreshPve() {
        if (pveUrl().isEmpty() || pveTokenId().isEmpty() || pveSecret().isEmpty()) {
            pveStatus.text = "Vul de Proxmox-gegevens in via ⚙"
            return
        }
        if (pveBusy) return
        pveBusy = true
        thread {
            try {
                if (PVE_VMIDS.any { !vmInfo.containsKey(it) }) discoverVms()
                refreshPveHosts()
                for (vmid in PVE_VMIDS) {
                    val info = vmInfo[vmid]
                    if (info == null) {
                        runOnUiThread { showVmMissing(vmid) }
                        continue
                    }
                    val d = JSONObject(pveRequest("GET", "/nodes/${info.node}/${info.type}/$vmid/status/current"))
                        .getJSONObject("data")

                    // Netwerk: Proxmox geeft totalen; snelheid = verschil sinds vorige meting
                    val now = System.currentTimeMillis()
                    val netIn = d.optLong("netin")
                    val netOut = d.optLong("netout")
                    val prev = prevNet[vmid]
                    prevNet[vmid] = NetSample(netIn, netOut, now)
                    var rateIn: Double? = null
                    var rateOut: Double? = null
                    if (prev != null && now > prev.timeMs && netIn >= prev.netIn && netOut >= prev.netOut) {
                        val sec = (now - prev.timeMs) / 1000.0
                        rateIn = (netIn - prev.netIn) / sec
                        rateOut = (netOut - prev.netOut) / sec
                    }
                    runOnUiThread { showVm(vmid, info, d, rateIn, rateOut) }
                }
                runOnUiThread { if (System.currentTimeMillis() > pveMessageUntil) pveStatus.text = "" }
            } catch (e: Exception) {
                runOnUiThread {
                    pveStatus.text = "Geen verbinding met Proxmox:\n${e.message ?: e.javaClass.simpleName}"
                }
            } finally {
                pveBusy = false
            }
        }
    }

    // ---------- Host (de mini-pc zelf): temperatuur, CPU, geheugen ----------
    // Proxmox geeft standaard geen temperaturen via de API. Met de bekende "sensors"-aanpassing
    // (lm-sensors + mod in Nodes.pm, zoals PVE-mods) staat de uitvoer van `sensors` in
    // /nodes/<node>/status als "sensorsOutput" (JSON) of "thermalstate" (tekst of JSON).

    private class HostCard(val title: TextView, val temp: TextView, val extra: TextView)
    private class Temps(val cpu: Double?, val nvme: Double?)

    private val hostCards = mutableMapOf<String, HostCard>()
    private val pveNodes = mutableListOf<String>()

    /** Wordt op de achtergrond-thread aangeroepen vanuit refreshPve(). */
    private fun refreshPveHosts() {
        if (pveNodes.isEmpty()) {
            runCatching {
                val arr = JSONObject(pveRequest("GET", "/nodes")).getJSONArray("data")
                for (i in 0 until arr.length()) arr.getJSONObject(i).optString("node").takeIf { it.isNotEmpty() }
                    ?.let { pveNodes.add(it) }
            }
            if (pveNodes.isEmpty()) pveNodes.addAll(vmInfo.values.map { it.node }.distinct())
        }
        for (node in pveNodes.toList()) {
            val result = runCatching {
                JSONObject(pveRequest("GET", "/nodes/$node/status")).getJSONObject("data")
            }
            runOnUiThread { showHost(node, result) }
        }
    }

    private fun showHost(node: String, result: Result<JSONObject>) {
        val card = hostCards.getOrPut(node) { createHostCard() }
        card.title.text = "Host  ·  $node"
        val d = result.getOrNull()
        if (d == null) {
            val msg = result.exceptionOrNull()?.message ?: "onbekende fout"
            card.temp.text = "—"
            card.temp.setTextColor(GREY)
            card.extra.text = if (msg.contains("403")) {
                "Geen rechten voor de host. Geef het token ook de rol PVEAuditor (path /)."
            } else "Hostgegevens niet beschikbaar: $msg"
            return
        }

        val temps = parseTemps(d)
        val cpuTemp = temps?.cpu
        val nvmeTemp = temps?.nvme
        if (cpuTemp != null) {
            card.temp.text = String.format(NL, "%.0f °C", cpuTemp)
            card.temp.setTextColor(
                when {
                    cpuTemp >= 80 -> RED
                    cpuTemp >= 65 -> AMBER
                    else -> GREEN
                }
            )
        } else {
            card.temp.text = "— °C"
            card.temp.setTextColor(GREY)
        }

        val parts = mutableListOf<String>()
        if (nvmeTemp != null) parts.add(String.format(NL, "NVMe %.0f °C", nvmeTemp))
        val cpuPct = d.optDouble("cpu", Double.NaN)
        if (!cpuPct.isNaN()) parts.add(String.format(NL, "CPU %.0f%%", cpuPct * 100))
        d.optJSONObject("memory")?.let { m ->
            val total = m.optLong("total")
            if (total > 0) parts.add("RAM ${formatGb(m.optLong("used"))} / ${formatGb(total)} GB")
        }
        if (temps == null) parts.add(0, "Temperatuur niet zichtbaar in de Proxmox-API")
        card.extra.text = parts.joinToString("  ·  ")
    }

    private fun createHostCard(): HostCard {
        val ctx = this
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt())
                cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val texts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val title = TextView(ctx).apply {
            textSize = 20f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        }
        val extra = TextView(ctx).apply {
            textSize = 13f
            setTextColor(0xFFB0B0B0.toInt())
            setPadding(0, dp(4), dp(8), 0)
        }
        val temp = TextView(ctx).apply {
            textSize = 34f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(GREY)
            text = "…"
        }
        texts.addView(title)
        texts.addView(extra)
        root.addView(texts)
        root.addView(temp)
        vmList.addView(root, 0)
        return HostCard(title, temp, extra)
    }

    /** Leest CPU- en NVMe-temperatuur uit de sensors-uitvoer (JSON van `sensors -j`, of gewone tekst). */
    private fun parseTemps(d: JSONObject): Temps? {
        val raw = d.optString("sensorsOutput", "").ifBlank { d.optString("thermalstate", "") }
        if (raw.isBlank()) return null

        val json = runCatching { JSONObject(raw) }.getOrNull()
        if (json != null) {
            var cpuMain: Double? = null
            var cpuAny: Double? = null
            var nvme: Double? = null
            for (chip in json.keys()) {
                val c = json.optJSONObject(chip) ?: continue
                val isCpu = listOf("coretemp", "k10temp", "zenpower", "cpu_thermal", "acpitz")
                    .any { chip.startsWith(it) }
                val isNvme = chip.startsWith("nvme")
                for (label in c.keys()) {
                    val f = c.optJSONObject(label) ?: continue
                    val key = f.keys().asSequence().firstOrNull { it.startsWith("temp") && it.endsWith("_input") }
                        ?: continue
                    val v = f.optDouble(key, Double.NaN)
                    if (v.isNaN()) continue
                    if (isCpu) {
                        if (label.startsWith("Package") || label == "Tctl" || label == "Tdie") cpuMain = cpuMain ?: v
                        cpuAny = maxOf(cpuAny ?: v, v)
                    }
                    if (isNvme && (label == "Composite" || nvme == null)) nvme = v
                }
            }
            val cpu = cpuMain ?: cpuAny
            return if (cpu == null && nvme == null) null else Temps(cpu, nvme)
        }

        fun find(re: String) = Regex(re).find(raw)?.groupValues?.get(1)?.toDoubleOrNull()
        val cpu = find("""(?:Package id \d+|Tctl|Tdie):\s*\+?([\d.]+)""")
            ?: find("""Core \d+:\s*\+?([\d.]+)""")
            ?: find("""temp1:\s*\+?([\d.]+)""")
        val nvme = find("""Composite:\s*\+?([\d.]+)""")
        return if (cpu == null && nvme == null) null else Temps(cpu, nvme)
    }

    /** Zoekt op welke node elke VM draait en of het een VM (qemu) of container (lxc) is. */
    private fun discoverVms() {
        val list = JSONObject(pveRequest("GET", "/cluster/resources?type=vm")).getJSONArray("data")
        for (i in 0 until list.length()) {
            val o = list.getJSONObject(i)
            val vmid = o.optInt("vmid", -1)
            if (vmid in PVE_VMIDS) {
                vmInfo[vmid] = VmInfo(
                    node = o.getString("node"),
                    type = o.optString("type", "qemu"),
                    name = o.optString("name", "VM $vmid"),
                )
            }
        }
    }

    private fun showVmMissing(vmid: Int) {
        val card = vmCards.getOrPut(vmid) { createVmCard(vmid) }
        card.title.text = "VM $vmid"
        card.status.text = "Niet gevonden. Bestaat de VM, en heeft het token rechten (rol PVEVMUser)?"
        card.status.setTextColor(RED)
        card.btnShutdown.visibility = View.GONE
        card.btnReboot.visibility = View.GONE
        card.btnStart.visibility = View.GONE
    }

    private fun showVm(vmid: Int, info: VmInfo, d: JSONObject, rateIn: Double?, rateOut: Double?) {
        val card = vmCards.getOrPut(vmid) { createVmCard(vmid) }
        val running = d.optString("status") == "running"
        val label = if (info.type == "lxc") "CT" else "VM"

        card.title.text = "${d.optString("name", info.name)}  ·  $label $vmid"
        if (running) {
            card.status.text = "● Actief  ·  up ${formatUptime(d.optLong("uptime"))}  ·  node ${info.node}"
            card.status.setTextColor(GREEN)
        } else {
            card.status.text = "● Uit  ·  node ${info.node}"
            card.status.setTextColor(GREY)
        }

        val cpuPct = d.optDouble("cpu", 0.0) * 100
        val cpus = d.optInt("cpus", 1)
        card.cpuBar.progress = if (running) cpuPct.toInt().coerceIn(0, 100) else 0
        card.cpuText.text = if (running) {
            String.format(NL, "CPU  %.1f%%  (%d cores)", cpuPct, cpus)
        } else "CPU  —"

        card.netText.text = when {
            !running -> "Netwerk  —"
            rateIn == null || rateOut == null -> "Netwerk  meten…"
            else -> "Netwerk  ↓ ${formatRate(rateIn)}   ↑ ${formatRate(rateOut)}"
        }

        val mem = d.optLong("mem")
        val maxMem = d.optLong("maxmem")
        card.memText.text = if (running && maxMem > 0) {
            "Geheugen  ${formatGb(mem)} / ${formatGb(maxMem)} GB"
        } else "Geheugen  —"

        card.btnShutdown.visibility = if (running) View.VISIBLE else View.GONE
        card.btnReboot.visibility = if (running) View.VISIBLE else View.GONE
        card.btnStart.visibility = if (running) View.GONE else View.VISIBLE
    }

    private fun createVmCard(vmid: Int): VmCard {
        val ctx = this
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt())
                cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

        fun text(size: Float, color: Int, topMargin: Int = 0, bold: Boolean = false) =
            TextView(ctx).apply {
                textSize = size
                setTextColor(color)
                if (bold) setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { this.topMargin = dp(topMargin) }
            }

        fun button(label: String, color: Int) = Button(ctx).apply {
            text = label
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            }
        }

        val title = text(20f, Color.WHITE, bold = true).apply { text = "VM $vmid" }
        val status = text(14f, GREY, topMargin = 4).apply { text = "Laden…" }
        val cpuText = text(15f, Color.WHITE, topMargin = 16)
        val cpuBar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8)
            ).apply { topMargin = dp(6) }
        }
        val netText = text(15f, Color.WHITE, topMargin = 12)
        val memText = text(15f, Color.WHITE, topMargin = 8)

        val btnShutdown = button("Afsluiten", 0xFFB71C1C.toInt())
        val btnReboot = button("Herstarten", 0xFFE57000.toInt())
        val btnStart = button("Starten", 0xFF2E7D32.toInt())
        btnShutdown.setOnClickListener { confirmPveAction(vmid, "shutdown", "Afsluiten") }
        btnReboot.setOnClickListener { confirmPveAction(vmid, "reboot", "Herstarten") }
        btnStart.setOnClickListener { confirmPveAction(vmid, "start", "Starten") }
        btnStart.visibility = View.GONE

        val buttons = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
            addView(btnShutdown)
            addView(btnReboot)
            addView(btnStart)
        }

        listOf(title, status, cpuText, cpuBar, netText, memText, buttons).forEach { root.addView(it) }
        vmList.addView(root)
        return VmCard(title, status, cpuText, cpuBar, netText, memText, btnShutdown, btnReboot, btnStart)
    }

    private fun confirmPveAction(vmid: Int, action: String, label: String) {
        val info = vmInfo[vmid] ?: return
        SheetAlert(this)
            .setTitle("$label?")
            .setMessage("Weet je zeker dat je ${info.name} (${vmid}) wilt ${label.lowercase(NL)}?")
            .setPositiveButton(label) { _, _ -> runPveAction(vmid, info, action, label) }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    /** POST /nodes/<node>/<qemu|lxc>/<vmid>/status/<shutdown|reboot|start> */
    private fun runPveAction(vmid: Int, info: VmInfo, action: String, label: String) {
        showPveMessage("$label: bezig…")
        thread {
            try {
                pveRequest("POST", "/nodes/${info.node}/${info.type}/$vmid/status/$action")
                runOnUiThread { showPveMessage("$label: opdracht verstuurd naar ${info.name}") }
            } catch (e: Exception) {
                runOnUiThread { showPveMessage("$label mislukt:\n${e.message}") }
            }
        }
    }

    private fun showPveMessage(msg: String) {
        pveStatus.text = msg
        pveMessageUntil = System.currentTimeMillis() + 10_000
    }

    private fun pveRequest(method: String, path: String): String {
        val conn = URL(pveUrl() + "/api2/json" + path).openConnection() as HttpURLConnection
        if (conn is HttpsURLConnection) {
            conn.sslSocketFactory = pveSslFactory
            conn.hostnameVerifier = pinningHostnameVerifier(KEY_PVE_PIN)
        }
        try {
            conn.requestMethod = method
            conn.connectTimeout = 5_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("Authorization", "PVEAPIToken=${pveTokenId()}=${pveSecret()}")
            if (method == "POST") {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                conn.outputStream.use { }
            }
            val code = conn.responseCode
            if (code == 401) throw Exception("Token ID of secret ongeldig (401)")
            if (code == 403) throw Exception("Token heeft onvoldoende rechten (403)")
            if (code !in 200..299) throw Exception("HTTP $code ${conn.responseMessage ?: ""}".trim())
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    // ---------- Certificaat van Proxmox ----------
    // Proxmox gebruikt standaard een zelfondertekend certificaat. Een certificaat dat Android
    // zelf vertrouwt (bijv. Let's Encrypt via nginx) wordt gewoon geaccepteerd. Anders onthoudt
    // de app bij de eerste verbinding de vingerafdruk en accepteert daarna alleen dat certificaat.

    private fun fingerprint(cert: Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            .joinToString(":") { "%02X".format(it) }

    private inner class PinningTrustManager(private val pinKey: String) : X509TrustManager {
        private val system: X509TrustManager =
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).run {
                init(null as KeyStore?)
                trustManagers.filterIsInstance<X509TrustManager>().first()
            }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
            system.checkClientTrusted(chain, authType)

        override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            try {
                system.checkServerTrusted(chain, authType)
                return
            } catch (e: CertificateException) {
                // niet door Android vertrouwd → vingerafdruk controleren
            }
            val fp = fingerprint(chain[0])
            val pinned = prefs().getString(pinKey, "")!!
            if (pinned.isEmpty()) {
                prefs().edit().putString(pinKey, fp).commit()
            } else if (!pinned.equals(fp, ignoreCase = true)) {
                throw CertificateException(
                    "Certificaat is veranderd. Open ⚙ en tik Opslaan om het nieuwe te accepteren."
                )
            }
        }
    }

    private fun pinningSslFactory(pinKey: String) =
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(PinningTrustManager(pinKey)), null)
        }.socketFactory

    private val pveSslFactory by lazy { pinningSslFactory(KEY_PVE_PIN) }
    private val fritzSslFactory by lazy { pinningSslFactory(KEY_FRITZ_PIN) }

    private fun pinningHostnameVerifier(pinKey: String) = HostnameVerifier { host, session ->
        val pinned = prefs().getString(pinKey, "")!!
        val leaf = session.peerCertificates.firstOrNull()
        (pinned.isNotEmpty() && leaf != null && fingerprint(leaf).equals(pinned, ignoreCase = true)) ||
            HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)
    }

    // ================= Fritzbox (TR-064) =================
    // wlanconfig1 = 2,4 GHz, wlanconfig2 = 5 GHz (gastnetwerk = 3, laten we met rust)

    private class WifiBand(val label: String, val service: Int)
    private class FritzRow(val title: TextView, val sub: TextView, val value: TextView?)

    private val bands = listOf(WifiBand("2,4 GHz", 1), WifiBand("5 GHz", 2))
    private lateinit var rowReboot: FritzRow
    private lateinit var rowWifi: FritzRow
    private lateinit var wifiSwitch: Switch
    private val rowChannels = mutableListOf<FritzRow>()

    @Volatile private var fritzBusy = false
    @Volatile private var lastFritzRefresh = 0L
    private var wifiEnabled: Boolean? = null
    private val currentChannel = arrayOfNulls<String>(2)
    private val fritzPossibleChannels = ConcurrentHashMap<Int, List<String>>()
    private var fritzMessageUntil = 0L
    private var updatingSwitch = false

    private fun buildFritzRows() {
        val rebootBtn = Button(this).apply {
            text = "Reboot"
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(0xFFB71C1C.toInt())
                cornerRadius = dp(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(dp(110), dp(44))
            setOnClickListener { confirmFritzReboot() }
        }
        rowReboot = fritzRow("Fritzbox herstarten", "Internet is ±2–3 minuten weg", rebootBtn)

        wifiSwitch = Switch(this).apply {
            styleSwitch(this)
            setOnCheckedChangeListener { _, checked -> if (!updatingSwitch) onWifiSwitch(checked) }
        }
        rowWifi = fritzRow("WiFi", "Laden…", wifiSwitch)

        bands.forEachIndexed { i, band ->
            val value = TextView(this).apply {
                text = "…  ›"
                textSize = 18f
                setTextColor(Color.WHITE)
            }
            val row = fritzRow("WiFi-kanaal ${band.label}", "Tik om te wijzigen", value) { chooseChannel(i) }
            rowChannels.add(row)
        }
    }

    private fun fritzRow(title: String, sub: String, trailing: View, onClick: (() -> Unit)? = null): FritzRow {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(76)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt())
                cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val t = TextView(this).apply {
            text = title
            textSize = 17f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        }
        val s = TextView(this).apply {
            text = sub
            textSize = 13f
            setTextColor(0xFFB0B0B0.toInt())
        }
        texts.addView(t)
        texts.addView(s)
        root.addView(texts)
        root.addView(trailing)
        if (onClick != null) root.setOnClickListener { onClick() }
        fritzList.addView(root)
        return FritzRow(t, s, trailing as? TextView)
    }

    // ================= Auto: laden alleen binnen een tijdvenster =================
    //
    // De regel draait als automatisering in Home Assistant (ook als de app dicht is):
    //  - op de begintijd: laden aan
    //  - op de eindtijd: laden uit
    //  - gaat laden buiten het venster toch aan (bijv. na insteken): meteen weer uit
    //  - stekker erin binnen het venster: laden aan

    private val CAR_AUTOMATION_ID = "thuisbasis_laadvenster"
    private val CAR_AUTOMATION_ENTITY = "automation.thuisbasis_laadvenster"
    @Volatile private var carBuilt = false
    private lateinit var carBattery: TextView
    private lateinit var carState: TextView
    private lateinit var carSwitchLabel: TextView
    private lateinit var carEnabled: Switch
    private lateinit var carFrom: Button
    private lateinit var carTo: Button
    private lateinit var carSave: Button
    private lateinit var carArm: Button
    private var carArmed = false
    private lateinit var carInfo: TextView
    private var carFromMin = 23 * 60
    private lateinit var carPrices: LinearLayout
    private var carPricesKey: String? = null
    private var carToMin = 7 * 60
    private var carDirty = false      // tijden gewijzigd maar nog niet opgeslagen
    @Volatile private var carNeedsRewrite = false   // automatisering gebruikte de verkeerde schakelaar
    private var carUpdating = false   // schakelaar wordt door de app zelf gezet

    private fun hhmm(m: Int) = "%02d:%02d".format(m / 60, m % 60)

    /** Entiteiten van de auto in de Škoda-integratie, gevonden via het apparaat van de "…_laadstatus"-sensor. */
    private val SKODA_ENTS = "{% set s = states | selectattr('entity_id','search','(elroq|skoda|enyaq).*(_laadstatus|_charging_state|_charge_state|_aan_het_laden|_batterijniveau|_laadtoestand_batterij)$') | map(attribute='entity_id') | list %}" +
        "{% set ents = device_entities(device_id(s[0])) if s else [] %}"

    /** Škoda: (schakelaar "laden" van de auto, knop "wakker maken"), als de integratie die heeft. MySkoda wordt niet meer gebruikt. */
    private fun skodaEntities(): Pair<String?, String?> {
        val tpl = SKODA_ENTS + "{% for e in ents %}{{ e }}\n{% endfor %}"
        val ids = runCatching {
            haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString()).lines().map { it.trim() }.filter { it.isNotEmpty() }
        }.getOrDefault(emptyList())
        val sw = ids.firstOrNull { it.startsWith("switch.") && (it.endsWith("_charging") || it.endsWith("_laden")) }
            ?: ids.firstOrNull { it.startsWith("switch.") && "charg" in it && listOf("care", "reduced", "unlock", "auto").none { x -> x in it } }
        val wake = ids.firstOrNull { it.startsWith("button.") && ("wake" in it || "wakker" in it) }
        // Laadlimiet (number) als de integratie die heeft: officieel vanaf HA 2026.12, onofficieel al eerder
        carLimitEntity = ids.firstOrNull { it.startsWith("number.") && listOf("limit", "limiet", "target_soc", "target_state").any { k -> k in it } }
        // Airco/voorverwarmen (climate) en de resterende airco-tijd, als de integratie die heeft
        carClimateEntity = ids.firstOrNull { it.startsWith("climate.") }
        carAircoLeftEntity = ids.firstOrNull { it.startsWith("sensor.") && ("resterende_tijd_airco" in it || "climatisation_time_left" in it || "air_conditioning_time" in it) }
        return sw to wake
    }
    @Volatile private var carClimateEntity: String? = null
    private lateinit var preheatRow: LinearLayout
    private lateinit var preheatInfo: TextView
    private lateinit var preheatTemp: TextView
    private lateinit var preheatBtn: TextView
    private var preheatOn = false
    private fun preheatTempPref() = prefs().getFloat("car_preheat_temp", 20f).toDouble()

    private fun buildPreheatRow(): LinearLayout {
        fun roundBtn(t: String, onTap: () -> Unit) = TextView(this).apply {
            text = t; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF2A2A2A.toInt()) }
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            isClickable = true; setOnClickListener { onTap() }
        }
        preheatTemp = TextView(this).apply {
            textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(58), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        fun setT(v: Double) {
            val t = v.coerceIn(16.0, 29.5)
            prefs().edit().putFloat("car_preheat_temp", t.toFloat()).apply()
            preheatTemp.text = String.format(java.util.Locale("nl", "NL"), "%.1f°", t)
            // Staat hij al aan: nieuwe temperatuur meteen doorgeven
            if (preheatOn) carClimateEntity?.let { e ->
                thread { quietService("climate/set_temperature", JSONObject().put("entity_id", e).put("temperature", t)) }
            }
            // Staat er een planning: die krijgt de nieuwe temperatuur ook
            preheatPlan?.takeIf { it.active }?.let { savePreheatPlan(it.copy(temp = t), quiet = true) }
        }
        preheatBtn = TextView(this).apply {
            textSize = 14f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xFFFF8A50.toInt()) }
            setTextColor(Color.BLACK)
            isClickable = true
            setOnClickListener { togglePreheat() }
        }
        preheatInfo = TextView(this).apply { textSize = 12f; setTextColor(0xFF9A9A9A.toInt()); setPadding(0, dp(2), 0, 0) }
        preheatPlanView = TextView(this).apply {
            textSize = 13f; setTextColor(0xFFFFB74D.toInt())
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0xFF242424.toInt()) }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
            isClickable = true
            setOnClickListener { showPreheatPlanDialog() }
        }
        skodaTimersView = TextView(this).apply {
            textSize = 13f; setTextColor(0xFF4FC3F7.toInt())
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0xFF242424.toInt()) }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
            visibility = View.GONE
            isClickable = true
            setOnClickListener { showSkodaTimersDialog() }
        }
        showPreheatPlan(null)
        preheatRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
            visibility = View.GONE
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = "🔥  Voorverwarmen"; textSize = 15f; setTextColor(Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(roundBtn("−") { setT(preheatTempPref() - 0.5) })
                addView(preheatTemp)
                addView(roundBtn("+") { setT(preheatTempPref() + 0.5) })
                addView(View(this@MainActivity), LinearLayout.LayoutParams(dp(10), 1))
                addView(preheatBtn)
            })
            addView(preheatInfo)
            addView(skodaTimersView)
            addView(preheatPlanView)
        }
        preheatTemp.text = String.format(java.util.Locale("nl", "NL"), "%.1f°", preheatTempPref())
        showPreheat(false, null)
        return preheatRow
    }

    private fun showPreheat(on: Boolean, minutesLeft: Int?) {
        preheatOn = on
        preheatBtn.text = if (on) "■  Stop" else "Start"
        (preheatBtn.background as GradientDrawable).setColor(if (on) 0xFF3A3A3A.toInt() else 0xFFFF8A50.toInt())
        preheatBtn.setTextColor(if (on) Color.WHITE else Color.BLACK)
        preheatInfo.text = when {
            on && minutesLeft != null -> "Airco staat aan · nog $minutesLeft min"
            on -> "Airco staat aan"
            else -> "Verwarmt (of koelt) de auto naar de ingestelde temperatuur"
        }
    }

    /**
     * Na een opdracht: wat de auto zou moeten doen, en tot wanneer we daarop wachten. Home Assistant hoort pas
     * na een paar minuten van de auto of de airco echt aan staat; tot dan niet terugspringen naar "uit".
     */
    private var preheatPending: Boolean? = null
    private var preheatPendingUntil = 0L
    private var preheatErrUntil = 0L

    private fun togglePreheat() {
        val e = carClimateEntity ?: return
        val turnOn = !preheatOn
        preheatInfo.text = if (turnOn) "Opdracht naar de auto sturen…" else "Airco uitzetten…"
        thread {
            val r = runCatching {
                if (turnOn) {
                    // Eerst alleen de temperatuur onthouden (stuurt nog niets), dan één startopdracht.
                    // (Beide tegelijk liet de integratie twee startopdrachten vlak na elkaar sturen.)
                    haRequest("POST", "/api/services/climate/set_temperature", JSONObject().put("entity_id", e)
                        .put("temperature", preheatTempPref()).toString())
                    haRequest("POST", "/api/services/climate/set_hvac_mode", JSONObject().put("entity_id", e).put("hvac_mode", "heat_cool").toString())
                } else haRequest("POST", "/api/services/climate/set_hvac_mode", JSONObject().put("entity_id", e).put("hvac_mode", "off").toString())
            }
            runOnUiThread {
                if (r.isSuccess) {
                    preheatPending = turnOn
                    preheatPendingUntil = System.currentTimeMillis() + 5 * 60_000L
                    showPreheat(turnOn, null)
                    preheatInfo.text = if (turnOn) "Opdracht verstuurd · de auto bevestigt binnen een paar minuten"
                        else "Opdracht verstuurd · airco gaat uit"
                } else {
                    preheatErrUntil = System.currentTimeMillis() + 60_000L
                    val msg = r.exceptionOrNull()?.message ?: "onbekende fout"
                    preheatInfo.text = "Mislukt: " + Regex("\"message\"\\s*:\\s*\"([^\"]+)\"").find(msg)?.groupValues?.get(1).let { it ?: msg }
                }
            }
        }
    }
    @Volatile private var carAircoLeftEntity: String? = null
    @Volatile private var carLimitEntity: String? = null

    // ── Voorverwarmen inplannen (automatisering in HA, werkt ook als de app dicht is) ──
    private val PREHEAT_AUTOMATION_ID = "thuisbasis_voorverwarmen"
    private val PREHEAT_AUTOMATION_ENTITY = "automation.thuisbasis_voorverwarmen"
    private val PLAN_DAYS = listOf("mon" to "ma", "tue" to "di", "wed" to "wo", "thu" to "do", "fri" to "vr", "sat" to "za", "sun" to "zo")
    private data class PreheatPlan(val days: List<String>, val minute: Int, val repeat: Boolean, val temp: Double, val active: Boolean)
    private lateinit var preheatPlanView: TextView
    private var preheatPlan: PreheatPlan? = null

    /** Planning uit de HA-automatisering lezen (beschrijving bevat de instellingen). Op een achtergrondthread aanroepen. */
    private fun loadPreheatPlan(): PreheatPlan? {
        val cfg = runCatching { JSONObject(haRequest("GET", "/api/config/automation/config/$PREHEAT_AUTOMATION_ID", null)) }.getOrNull() ?: return null
        val d = cfg.optString("description")
        val m = Regex("PLAN days=([a-z,]+) time=(\\d{2}):(\\d{2}) repeat=([01]) temp=([0-9.]+)").find(d) ?: return null
        val (days, h, mi, rep, t) = m.destructured
        val active = stateOf(PREHEAT_AUTOMATION_ENTITY)?.optString("state") == "on"
        return PreheatPlan(days.split(",").filter { it.isNotEmpty() }, h.toInt() * 60 + mi.toInt(), rep == "1", t.toDoubleOrNull() ?: 20.0, active)
    }

    private fun planDaysText(days: List<String>): String {
        val order = PLAN_DAYS.map { it.first }
        val sorted = days.sortedBy { order.indexOf(it) }
        return when (sorted) {
            order -> "elke dag"
            order.take(5) -> "ma t/m vr"
            order.takeLast(2) -> "za en zo"
            else -> sorted.joinToString(", ") { d -> PLAN_DAYS.first { it.first == d }.second }
        }
    }

    /** Eerstvolgende moment waarop de planning afgaat. */
    private fun nextPlanTime(p: PreheatPlan): java.util.Calendar? {
        val map = mapOf("mon" to java.util.Calendar.MONDAY, "tue" to java.util.Calendar.TUESDAY, "wed" to java.util.Calendar.WEDNESDAY,
            "thu" to java.util.Calendar.THURSDAY, "fri" to java.util.Calendar.FRIDAY, "sat" to java.util.Calendar.SATURDAY, "sun" to java.util.Calendar.SUNDAY)
        val wanted = p.days.mapNotNull { map[it] }.toSet()
        val now = java.util.Calendar.getInstance()
        for (i in 0..7) {
            val c = java.util.Calendar.getInstance().apply {
                add(java.util.Calendar.DAY_OF_YEAR, i)
                set(java.util.Calendar.HOUR_OF_DAY, p.minute / 60); set(java.util.Calendar.MINUTE, p.minute % 60)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            }
            if (c.get(java.util.Calendar.DAY_OF_WEEK) in wanted && c.after(now)) return c
        }
        return null
    }

    private fun showPreheatPlan(p: PreheatPlan?) {
        preheatPlan = p
        if (!::preheatPlanView.isInitialized) return
        val tempTxt = { t: Double -> String.format(java.util.Locale("nl", "NL"), "%.1f°", t) }
        preheatPlanView.text = if ((p == null || !p.active) && skodaTimers != null) "＋  Extra planning via Home Assistant"
        else if (p == null || !p.active) "⏰  Geen planning · tik om voorverwarmen in te plannen"
        else {
            val next = nextPlanTime(p)
            val nextTxt = next?.let {
                val today = java.util.Calendar.getInstance()
                val tomorrow = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, 1) }
                val sameDay = { a: java.util.Calendar, b: java.util.Calendar -> a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) && a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR) }
                when {
                    sameDay(it, today) -> "vandaag"
                    sameDay(it, tomorrow) -> "morgen"
                    else -> java.text.SimpleDateFormat("EEEE d MMM", NL).format(it.time)
                } + " " + hhmm(p.minute)
            }
            if (p.repeat) "⏰  ${planDaysText(p.days)} om ${hhmm(p.minute)} naar ${tempTxt(p.temp)}" + (nextTxt?.let { "\nVolgende keer: $it" } ?: "")
            else "⏰  Eenmalig: ${nextTxt ?: hhmm(p.minute)} naar ${tempTxt(p.temp)}"
        }
        preheatPlanView.setTextColor(if (p?.active == true) 0xFFFFB74D.toInt() else 0xFF9A9A9A.toInt())
    }

    private fun showPreheatPlanDialog() {
        val cur = preheatPlan?.takeIf { it.active }
        val sel = (cur?.days ?: listOf("mon", "tue", "wed", "thu", "fri")).toMutableSet()
        var minute = cur?.minute ?: (7 * 60 + 30)
        var repeat = cur?.repeat ?: true
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(4)) }
        fun label(t: String) = TextView(this).apply { text = t; textSize = 13f; setTextColor(0xFF9A9A9A.toInt()); setPadding(0, dp(10), 0, dp(6)) }

        box.addView(label("Dagen"))
        val dayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chips = PLAN_DAYS.map { (key, short) ->
            TextView(this).apply {
                text = short; textSize = 14f; gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL }
                fun paint() {
                    val on = key in sel
                    (background as GradientDrawable).setColor(if (on) 0xFFFF8A50.toInt() else 0xFF2A2A2A.toInt())
                    setTextColor(if (on) Color.BLACK else Color.WHITE)
                }
                paint()
                isClickable = true
                setOnClickListener { if (key in sel) sel.remove(key) else sel.add(key); paint() }
            }
        }
        chips.forEach { dayRow.addView(it) }
        box.addView(dayRow)

        box.addView(label("Starttijd"))
        val timeBtn = TextView(this).apply {
            text = hhmm(minute); textSize = 26f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0xFF2A2A2A.toInt()) }
            isClickable = true
        }
        timeBtn.setOnClickListener {
            android.app.TimePickerDialog(this, { _, h, m -> minute = h * 60 + m; timeBtn.text = hhmm(minute) }, minute / 60, minute % 60, true).show()
        }
        box.addView(timeBtn)

        val rep = android.widget.CheckBox(this).apply {
            text = "Elke week herhalen"; isChecked = repeat; setTextColor(Color.WHITE)
            setPadding(dp(4), dp(10), 0, dp(4))
            setOnCheckedChangeListener { _, c -> repeat = c }
        }
        box.addView(rep)
        box.addView(TextView(this).apply {
            text = "De airco gaat op de starttijd aan en verwarmt naar ${String.format(java.util.Locale("nl", "NL"), "%.1f°", preheatTempPref())} " +
                "(de temperatuur op de regel hierboven). Zonder herhalen gebeurt het één keer, op de eerstvolgende gekozen dag. " +
                "Home Assistant regelt dit, ook als de app dicht is."
            textSize = 12f; setTextColor(0xFF9A9A9A.toInt()); setPadding(0, dp(8), 0, 0)
        })

        val b = SheetAlert(this)
            .setTitle("Voorverwarmen inplannen")
            .setView(box)
            .setPositiveButton("Opslaan", null)
            .setNegativeButton("Annuleren", null)
        if (cur != null) b.setNeutralButton("Planning wissen") { _, _ -> clearPreheatPlan() }
        val dlg = b.create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (sel.isEmpty()) { Toast.makeText(this, "Kies minstens één dag", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
                savePreheatPlan(PreheatPlan(sel.toList(), minute, repeat, preheatTempPref(), true), quiet = false)
                dlg.dismiss()
            }
        }
        dlg.show()
    }

    /** Automatisering in HA schrijven en aanzetten. */
    private fun savePreheatPlan(p: PreheatPlan, quiet: Boolean) {
        val e = carClimateEntity ?: run { if (!quiet) Toast.makeText(this, "Geen airco gevonden bij de auto", Toast.LENGTH_SHORT).show(); return }
        val order = PLAN_DAYS.map { it.first }
        val days = p.days.sortedBy { order.indexOf(it) }
        if (!quiet) preheatPlanView.text = "⏰  Planning opslaan…"
        thread {
            val r = runCatching {
                val actions = JSONArray()
                    .put(JSONObject().put("action", "climate.set_temperature").put("target", JSONObject().put("entity_id", e))
                        .put("data", JSONObject().put("temperature", p.temp).put("hvac_mode", "heat_cool")))
                // Eenmalig: na afgaan zet de planning zichzelf uit
                if (!p.repeat) actions.put(JSONObject().put("action", "automation.turn_off")
                    .put("target", JSONObject().put("entity_id", PREHEAT_AUTOMATION_ENTITY)))
                val cfg = JSONObject()
                    .put("id", PREHEAT_AUTOMATION_ID)
                    .put("alias", "Thuisbasis voorverwarmen")
                    .put("description", "Auto voorverwarmen, ingepland in de Thuisbasis-app. PLAN days=${days.joinToString(",")} time=${hhmm(p.minute)} repeat=${if (p.repeat) 1 else 0} temp=${p.temp}")
                    .put("mode", "single")
                    .put("triggers", JSONArray().put(JSONObject().put("trigger", "time").put("at", hhmm(p.minute) + ":00")))
                    .put("conditions", JSONArray().put(JSONObject().put("condition", "time").put("weekday", JSONArray(days))))
                    .put("actions", actions)
                haRequest("POST", "/api/config/automation/config/$PREHEAT_AUTOMATION_ID", cfg.toString())
                Thread.sleep(1_200)   // HA laadt de automatiseringen opnieuw
                haRequest("POST", "/api/services/automation/turn_on", JSONObject().put("entity_id", PREHEAT_AUTOMATION_ENTITY).toString())
            }
            runOnUiThread {
                if (r.isSuccess) showPreheatPlan(p.copy(days = days, active = true))
                else if (!quiet) preheatPlanView.text = "⏰  Opslaan mislukt: ${r.exceptionOrNull()?.message ?: "onbekende fout"}"
            }
        }
    }

    // ── Vertrektijden uit de auto zelf (Škoda API Connect: sensor "Laadlocatie", attribuut timers) ──
    private data class SkodaTimer(val id: Int, val enabled: Boolean, val time: String, val oneOff: Boolean, val days: List<String>)
    private data class SkodaTimers(val profile: String, val target: String?, val timers: List<SkodaTimer>)
    private lateinit var skodaTimersView: TextView
    private var skodaTimers: SkodaTimers? = null
    private val SK_DAYS = listOf("MONDAY" to "ma", "TUESDAY" to "di", "WEDNESDAY" to "wo", "THURSDAY" to "do", "FRIDAY" to "vr", "SATURDAY" to "za", "SUNDAY" to "zo")

    /** Op een achtergrondthread: vertrektijden van het laadprofiel waar de auto nu staat. Kost geen Škoda-API-verzoeken. */
    private fun loadSkodaTimers(): SkodaTimers? {
        val tpl = """
            {%- set ns = namespace(s=none, t=none) -%}
            {%- for e in states.sensor if e.attributes.profiles is defined and e.attributes.profiles is list and device_id(e.entity_id) is not none -%}
              {%- if ns.s is none -%}{%- set ns.s = e.entity_id -%}{%- endif -%}
            {%- endfor -%}
            {%- if ns.s is not none -%}
              {%- set p = states(ns.s) -%}
              {%- for e in device_entities(device_id(ns.s)) if e.split('.')[0] in ['select','number','switch'] and (p ~ ':') in (state_attr(e, 'friendly_name') or '') -%}
                {%- if ns.t is none -%}{%- set ns.t = e -%}{%- endif -%}
              {%- endfor -%}
              {{ {'profile': p, 'target': ns.t, 'timers': state_attr(ns.s, 'timers') or []} | to_json }}
            {%- endif -%}
        """.trimIndent()
        val txt = runCatching { haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString()).trim() }.getOrNull()
        if (txt.isNullOrEmpty()) return null
        return runCatching {
            val o = JSONObject(txt)
            val arr = o.optJSONArray("timers") ?: JSONArray()
            val list = (0 until arr.length()).mapNotNull { i ->
                val t = arr.optJSONObject(i) ?: return@mapNotNull null
                val d = t.opt("days")
                val days = when (d) {
                    is JSONArray -> (0 until d.length()).map { d.optString(it) }
                    is String -> listOf(d)
                    else -> emptyList()
                }
                SkodaTimer(t.optInt("id"), t.optBoolean("enabled"), t.optString("time").take(5), t.optString("type") == "ONE_OFF", days)
            }
            val prof = o.optString("profile")
            if (list.isEmpty() || prof in listOf("unknown", "unavailable", "")) null
            else SkodaTimers(prof, o.optString("target").takeIf { it.isNotEmpty() && it != "null" }, list)
        }.getOrNull()
    }

    private fun skDayShort(d: String): String = SK_DAYS.firstOrNull { it.first == d }?.second
        ?: runCatching { java.text.SimpleDateFormat("EEE d MMM", NL).format(java.text.SimpleDateFormat("yyyy-MM-dd", NL).parse(d.take(10))!!) }.getOrDefault(d)

    private fun skDaysText(t: SkodaTimer): String {
        if (t.oneOff) return "eenmalig " + (t.days.firstOrNull()?.let { skDayShort(it) } ?: "")
        val order = SK_DAYS.map { it.first }
        val sorted = t.days.sortedBy { order.indexOf(it) }
        return when (sorted) {
            order -> "elke dag"
            order.take(5) -> "ma t/m vr"
            order.takeLast(2) -> "za en zo"
            else -> sorted.joinToString(", ") { skDayShort(it) }
        }
    }

    private fun showSkodaTimers(st: SkodaTimers?) {
        skodaTimers = st
        if (!::skodaTimersView.isInitialized) return
        if (st == null) { skodaTimersView.visibility = View.GONE; showPreheatPlan(preheatPlan); return }
        skodaTimersView.visibility = View.VISIBLE
        val on = st.timers.filter { it.enabled }
        skodaTimersView.text = "🚗  Vertrektijden in de auto (${st.profile})\n" + (
            if (on.isEmpty()) "Geen actief · tik om in te stellen"
            else on.joinToString("\n") { "${it.time}  ·  ${skDaysText(it)}" })
        skodaTimersView.setTextColor(if (on.isEmpty()) 0xFF9A9A9A.toInt() else 0xFF4FC3F7.toInt())
        showPreheatPlan(preheatPlan)
    }

    private fun showSkodaTimersDialog() {
        val st = skodaTimers ?: return
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(4)) }
        data class Edit(var enabled: Boolean, var minute: Int, var repeat: Boolean, val days: MutableSet<String>)
        val edits = st.timers.map { t ->
            val m = t.time.split(":").let { (it.getOrNull(0)?.toIntOrNull() ?: 7) * 60 + (it.getOrNull(1)?.toIntOrNull() ?: 0) }
            // Eenmalig met een datum i.p.v. een dag: als dag van die datum tonen
            val days = t.days.map { d ->
                if (SK_DAYS.any { it.first == d }) d else runCatching {
                    val c = java.util.Calendar.getInstance().apply { time = java.text.SimpleDateFormat("yyyy-MM-dd", NL).parse(d.take(10))!! }
                    SK_DAYS[(c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7].first
                }.getOrDefault("MONDAY")
            }
            Edit(t.enabled, m, !t.oneOff, days.toMutableSet())
        }
        st.timers.forEachIndexed { i, _ ->
            val ed = edits[i]
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0xFF242424.toInt()) }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
            }
            val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val timeBtn = TextView(this).apply {
                text = hhmm(ed.minute); textSize = 22f; setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                isClickable = true
            }
            timeBtn.setOnClickListener {
                android.app.TimePickerDialog(this, { _, h, m -> ed.minute = h * 60 + m; timeBtn.text = hhmm(ed.minute) }, ed.minute / 60, ed.minute % 60, true).show()
            }
            val sw = android.widget.Switch(this).apply { isChecked = ed.enabled; setOnCheckedChangeListener { _, c -> ed.enabled = c } }
            head.addView(TextView(this).apply { text = "Vertrektijd ${i + 1}   "; textSize = 13f; setTextColor(0xFF9A9A9A.toInt()) })
            head.addView(timeBtn); head.addView(sw)
            card.addView(head)
            val dayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
            val chips = mutableListOf<() -> Unit>()
            SK_DAYS.forEach { (key, short) ->
                val c = TextView(this).apply {
                    text = short; textSize = 13f; gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(3) }
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL }
                    isClickable = true
                }
                val paint = {
                    val on = key in ed.days
                    (c.background as GradientDrawable).setColor(if (on) 0xFF4FC3F7.toInt() else 0xFF333333.toInt())
                    c.setTextColor(if (on) Color.BLACK else Color.WHITE)
                }
                chips += paint; paint()
                c.setOnClickListener {
                    if (ed.repeat) { if (key in ed.days) ed.days.remove(key) else ed.days.add(key) }
                    else { ed.days.clear(); ed.days.add(key) }   // eenmalig: één dag
                    chips.forEach { it() }
                }
                dayRow.addView(c)
            }
            card.addView(dayRow)
            card.addView(android.widget.CheckBox(this).apply {
                text = "Elke week herhalen"; isChecked = ed.repeat; setTextColor(Color.WHITE)
                setOnCheckedChangeListener { _, ch ->
                    ed.repeat = ch
                    if (!ch && ed.days.size > 1) { val f = SK_DAYS.map { it.first }.first { it in ed.days }; ed.days.clear(); ed.days.add(f); chips.forEach { it() } }
                }
            })
            box.addView(card)
        }
        box.addView(TextView(this).apply {
            text = "Dit zijn de vertrektijden die in de auto staan (laadprofiel ${st.profile}), dezelfde als in de MyŠkoda-app. " +
                "De auto zorgt dat hij op die tijd klaar is; of hij dan ook voorverwarmt, stel je per vertrektijd in de MyŠkoda-app in. " +
                "Opslaan kost 2–3 van de 20 Škoda-verzoeken per uur."
            textSize = 12f; setTextColor(0xFF9A9A9A.toInt()); setPadding(0, dp(10), 0, 0)
        })
        val scroll = android.widget.ScrollView(this).apply { addView(box) }
        val dlg = SheetAlert(this)
            .setTitle("Vertrektijden in de auto")
            .setView(scroll)
            .setPositiveButton("Opslaan", null)
            .setNegativeButton("Annuleren", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (edits.any { it.enabled && it.days.isEmpty() }) {
                    Toast.makeText(this, "Kies voor elke actieve vertrektijd minstens één dag", Toast.LENGTH_SHORT).show(); return@setOnClickListener
                }
                val order = SK_DAYS.map { it.first }
                val changes = JSONArray()
                st.timers.forEachIndexed { i, t ->
                    val ed = edits[i]
                    val days = ed.days.sortedBy { order.indexOf(it) }
                    val same = ed.enabled == t.enabled && hhmm(ed.minute) == t.time && ed.repeat == !t.oneOff &&
                        (if (ed.repeat) days == t.days.sortedBy { order.indexOf(it) } else days.firstOrNull() == t.days.firstOrNull())
                    if (same) return@forEachIndexed
                    val c = JSONObject().put("id", t.id).put("enabled", ed.enabled).put("time", hhmm(ed.minute))
                    if (days.isNotEmpty()) { if (ed.repeat) c.put("days", JSONArray(days)) else c.put("one_off_day", days.first()) }
                    changes.put(c)
                }
                dlg.dismiss()
                if (changes.length() > 0) saveSkodaTimers(st, changes)
            }
        }
        dlg.show()
    }

    private fun saveSkodaTimers(st: SkodaTimers, changes: JSONArray) {
        val target = st.target ?: run {
            Toast.makeText(this, "Geen entiteit van het laadprofiel gevonden om naar te sturen", Toast.LENGTH_LONG).show(); return
        }
        skodaTimersView.text = "🚗  Vertrektijden naar de auto sturen…"
        thread {
            val r = runCatching {
                haRequest("POST", "/api/services/skoda_api_connect/update_charging_profile",
                    JSONObject().put("entity_id", target).put("timers", changes).toString())
            }
            runOnUiThread {
                if (r.isSuccess) {
                    Toast.makeText(this, "Vertrektijden opgeslagen in de auto", Toast.LENGTH_SHORT).show()
                    handler.postDelayed({ refreshCar() }, 4_000)
                } else {
                    skodaTimersView.text = "🚗  Opslaan mislukt: ${r.exceptionOrNull()?.message ?: "onbekende fout"}"
                }
            }
        }
    }

    private fun clearPreheatPlan() {
        preheatPlanView.text = "⏰  Planning wissen…"
        thread {
            quietService("automation/turn_off", JSONObject().put("entity_id", PREHEAT_AUTOMATION_ENTITY))
            runOnUiThread { showPreheatPlan(preheatPlan?.copy(active = false)) }
        }
    }

    private lateinit var carLocation: TextView
    @Volatile private var carLatLon: Pair<Double, Double>? = null
    @Volatile private var carAddrCache: Triple<Double, Double, String>? = null

    /** Positie van de auto via een device_tracker van de Škoda-integratie (als die er is): "Thuis", een zone, of het adres. */
    private fun carWhere(): String? {
        val tpl = SKODA_ENTS + "{% for e in ents if e.startswith('device_tracker.') %}" +
            "{{ states(e) }}|{{ state_attr(e, 'latitude') }}|{{ state_attr(e, 'longitude') }}|{{ as_timestamp(states[e].last_changed) | int(0) }}\n{% endfor %}"
        val row = haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString())
            .lines().firstOrNull { it.count { c -> c == '|' } >= 3 }?.split('|') ?: return null
        val state = row[0].trim()
        val la = row[1].trim().toDoubleOrNull(); val lo = row[2].trim().toDoubleOrNull()
        carLatLon = if (la != null && lo != null) la to lo else null
        val since = row[3].trim().toLongOrNull()?.takeIf { it > 0 }?.let {
            val d = java.util.Date(it * 1000)
            val today = android.text.format.DateUtils.isToday(it * 1000)
            " · sinds " + java.text.SimpleDateFormat(if (today) "HH:mm" else "d MMM HH:mm", NL).format(d)
        }.orEmpty()
        if (state == "home") return "📍 Thuis$since"
        // Adres alleen opnieuw opzoeken als de auto echt verplaatst is (> 50 m)
        val addr = if (la != null && lo != null) {
            carAddrCache?.takeIf { ChargeMap.distance(it.first, it.second, la, lo) < 50 }?.third ?: runCatching {
                @Suppress("DEPRECATION")
                val a = android.location.Geocoder(this, NL).getFromLocation(la, lo, 1)?.firstOrNull()
                listOfNotNull(
                    listOfNotNull(a?.thoroughfare, a?.subThoroughfare).joinToString(" ").ifBlank { null },
                    a?.locality,
                ).joinToString(", ").ifBlank { null }
            }.getOrNull()?.also { carAddrCache = Triple(la, lo, it) }
        } else null
        val zone = state.takeIf { it.isNotBlank() && it != "not_home" && it != "unknown" && it != "unavailable" }
        return "📍 " + (zone?.replaceFirstChar { it.uppercase() } ?: addr ?: carLatLon?.let { String.format(java.util.Locale.ROOT, "%.4f, %.4f", it.first, it.second) } ?: "onbekend") +
            (if (zone != null && addr != null) " · $addr" else "") + since + (if (carLatLon != null) "  ›" else "")
    }

    /** Laadstatus volgens de auto zelf (Škoda-integratie), los van welke laadpaal. */
    private class SkodaCharge(val charging: Boolean, val kw: Double?, val minutesLeft: Int?, val type: String?,
                              val plugged: Boolean?, val state: String, val battery: Double? = null, val rangeKm: Double? = null)

    private fun skodaCharging(): SkodaCharge {
        // Nieuwe Škoda-integratie (Nederlandse namen, bijv. sensor.voortuin_elroq_laadstatus): gevonden via het apparaat
        // van de "…_laadstatus"-sensor (MySkoda is verwijderd).
        val tplNew = SKODA_ENTS + "{% for e in ents %}" +
            "N|{{ e }}|{{ states(e) }}|{{ state_attr(e, 'unit_of_measurement') }}\n{% endfor %}"
        val tpl = tplNew
        val all = runCatching {
            haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString())
                .lines().filter { it.count { c -> c == '|' } >= 3 }.map { it.split('|') }
        }.getOrDefault(emptyList())
        fun ok(v: String?) = v != null && v != "unknown" && v != "unavailable" && v.isNotBlank()
        val nRows = all.filter { it[0] == "N" }.map { it.drop(1) }
        val rows = all.filter { it[0] == "M" }.map { it.drop(1) }
        fun nrow(vararg keys: String) = nRows.firstOrNull { r -> keys.any { it in r[0] } && ok(r.getOrNull(1)) }
        fun row(vararg keys: String) = rows.firstOrNull { r -> keys.any { it in r[0] } }
        val stateRow = nrow("_laadstatus", "_charging_state", "_charge_state", "_charging_status") ?: row("charging_state", "charging_status", "charge_state")
        // Geen laadstatus-sensor (Škoda API Connect): afleiden uit "aan het laden" en de laadkabel
        val chargingBin = nRows.firstOrNull { it[0].startsWith("binary_sensor.") && (it[0].endsWith("_aan_het_laden") || it[0].endsWith("_charging")) }
            ?.getOrNull(1)?.let { it == "on" }
        val cableBin = nRows.firstOrNull { it[0].startsWith("binary_sensor.") && (it[0].endsWith("_laadkabel") || it[0].endsWith("_charging_cable")) }
            ?.getOrNull(1)?.let { it == "on" }
        val st = stateRow?.getOrNull(1).orEmpty().lowercase(NL).ifEmpty {
            when {
                chargingBin == true -> "charging"
                cableBin == true -> "connected"
                cableBin == false -> "disconnected"
                else -> ""
            }
        }
        val charging = st == "charging" || (st.contains("charging") && listOf("ready", "not", "conserv", "connect").none { it in st })
        val kw = (nrow("_laadvermogen", "charging_power", "charge_power") ?: row("charging_power", "charge_power"))?.let { r ->
            r[1].toDoubleOrNull()?.let { if (r.getOrNull(2) == "W") it / 1000 else it }
        }
        // Nieuwe integratie: tijdstip "volledig geladen" (ISO-tijd) → minuten vanaf nu
        // Eindtijd: als tijdstip (ISO) of als resterende minuten/uren
        val leftRow = nrow("tot_volledig_geladen", "_volledig_geladen", "resterende_laadtijd", "time_to_full", "remaining_charging_time", "remaining_charge_time")
        val leftNew = leftRow?.let { r ->
            runCatching { java.time.OffsetDateTime.parse(r[1]).toInstant().toEpochMilli() }.getOrNull()
                ?.let { ((it - System.currentTimeMillis()) / 60_000).toInt() }
                ?: r[1].toDoubleOrNull()?.let { v -> when (r.getOrNull(2)) { "h" -> (v * 60).toInt(); "s" -> (v / 60).toInt(); else -> v.toInt() } }
        }?.takeIf { it > 0 }
        val left = leftNew ?: row("remaining_charging_time", "remaining_charge_time", "charging_time_left", "time_to_full")?.let { r ->
            r[1].toDoubleOrNull()?.let { v -> when (r.getOrNull(2)) { "h" -> (v * 60).toInt(); "s" -> (v / 60).toInt(); else -> v.toInt() } }
        }
        val type = (nrow("_laadtype", "charge_type", "charging_type") ?: row("charge_type", "charging_type"))?.getOrNull(1)?.uppercase(NL)?.takeIf { it == "AC" || it == "DC" }
        val battery = (nrow("laadtoestand_batterij", "_batterijniveau", "battery_percentage", "state_of_charge", "battery_level", "_soc") ?: row("battery_percentage"))?.getOrNull(1)?.toDoubleOrNull()
        val rangeKm = (nrow("elektrisch_bereik", "actieradius_batterij", "electric_range", "_range") ?: row("_range"))?.getOrNull(1)?.toDoubleOrNull()
        // Stekker in de auto (los van welke laadpaal): binaire sensor, anders afgeleid van de laadstatus
        val plugRow = (nRows + rows).firstOrNull { r -> r[0].startsWith("binary_sensor.") &&
            listOf("charger_connected", "plugged", "cable_connected", "charging_cable", "plug_connected", "laadkabel", "stekker").any { it in r[0] } }
        val plugged = cableBin ?: plugRow?.getOrNull(1)?.let { it == "on" }
            ?: when {
                st.isEmpty() || st == "unknown" || st == "unavailable" -> null
                "connect_cable" in st || "disconnected" in st -> false
                charging || "conserv" in st || "ready" in st -> true
                else -> null
            }
        return SkodaCharge(charging, kw, left, type, plugged, st, battery, rangeKm)
    }

    /** Keuzelijst "Slim laden" van de Peblar (eigen laadschema van de paal); null = niet gevonden. */
    @Volatile private var peblarSmart: String? = null
    @Volatile private var carSkoda: Pair<String?, String?> = null to null

    private fun isPhaseSwitch(e: String) = listOf("phase", "fase", "single", "enkel").any { it in e.lowercase(NL) }

    /** Entiteiten van de Peblar-laadpaal: (schakelaar laden, status-sensor, vermogen-sensor). */
    private fun peblarEntities(): Triple<String?, String?, String?> {
        val tpl = "{% for e in integration_entities('peblar') %}{{ e }}|{{ state_attr(e, 'unit_of_measurement') }}|{{ states(e) }}\n{% endfor %}"
        val rows = runCatching {
            haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString())
                .lines().filter { it.contains('|') }.map { it.split('|') }
        }.getOrDefault(emptyList())
        // Fase-schakelaar ("dwing enkelvoudige fase af" / force single phase) NOOIT gebruiken
        val sw = rows.map { it[0] }.firstOrNull { it.startsWith("switch.") && !isPhaseSwitch(it) }
        // Status: de sensor met waarden als charging / suspended / no_ev_connected
        val st = rows.firstOrNull {
            it[0].startsWith("sensor.") && (it.getOrNull(2) in listOf("charging", "suspended", "no_ev_connected", "error", "fault", "invalid")
                || it[0].endsWith("_state") || "cp_state" in it[0])
        }?.get(0)
        val pw = rows.firstOrNull {
            it[0].startsWith("sensor.") && ("power" in it[0] || "vermogen" in it[0]) && it.getOrNull(1) in listOf("W", "kW") && !isPhaseSwitch(it[0])
        }?.get(0)
        peblarSmart = rows.map { it[0] }.firstOrNull { it.startsWith("select.") && ("slim" in it || "smart" in it) }
        return Triple(sw, st, pw)
    }

    /** Schakelaar waarmee laden aan/uit gaat (zelf gezocht, of eerder gekozen). */
    private fun carChargeSwitch(): String? = prefs().getString(KEY_CAR_SWITCH, null)?.ifBlank { null }

    private fun buildCar() {
        if (carBuilt) return
        carBuilt = true
        fritzList.removeAllViews()
        fun card() = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            background = GradientDrawable().apply { setColor(0xFF1E1E1E.toInt()); cornerRadius = dp(14).toFloat() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        fun label(t: String) = TextView(this).apply { text = t; textSize = 13f; setTextColor(0xFFB0B0B0.toInt()) }

        // Status + laadlimiet, compact in één kaart
        val status = card().apply { setPadding(dp(16), dp(14), dp(16), dp(8)) }
        carBattery = TextView(this).apply {
            textSize = 32f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD); text = "—"
            setPadding(0, 0, dp(12), 0)
        }
        carState = TextView(this).apply {
            textSize = 14f; setTextColor(0xFFB0B0B0.toInt())
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        // Waar staat de auto (Škoda-integratie, als die een positie geeft): thuis, of het adres; tik = Google Maps
        carLocation = TextView(this).apply {
            textSize = 14f; setTextColor(0xFFE0E0E0.toInt()); text = "📍 Locatie ophalen…"
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(10).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8); bottomMargin = dp(4) }
            isClickable = true
            setOnClickListener {
                carLatLon?.let { (la, lo) ->
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$la,$lo?q=$la,$lo(Škoda Elroq)"))) }
                }
            }
        }
        (chargeCard.root.parent as? ViewGroup)?.removeView(chargeCard.root)
        (chargeCard.big.parent as? ViewGroup)?.removeView(chargeCard.big)
        (chargeSlider.seek.parent as? ViewGroup)?.removeView(chargeSlider.seek)
        chargeCard.big.textSize = 14f
        // Had nog de volle breedte van de oude kaart: daardoor werd de naam ernaast 0 breed (en heel hoog)
        chargeCard.big.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        chargeCard.big.setTypeface(chargeCard.big.typeface, Typeface.BOLD)
        // Regel 1: naam … limiet 80%
        status.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label("🚗  Škoda Elroq").apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
            carLimitLabel = label("limiet ").apply { textSize = 12f }
            addView(carLimitLabel)
            addView(chargeCard.big)
        })
        // Regel 2: accu-% met de status ernaast
        status.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(carBattery)
            addView(carState)
        })
        status.addView(carLocation)
        // Regel 3: schuif voor de laadlimiet
        chargeSlider.seek.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        status.addView(chargeSlider.seek)
        // Regel 4: voorverwarmen (airco van de auto), alleen als de integratie dat kan
        status.addView(buildPreheatRow())
        fritzList.addView(status)

        // Laadvenster
        val win = card()
        win.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = "Laden tussen"
                textSize = 15f
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            carEnabled = Switch(this@MainActivity).apply {
            styleSwitch(this); visibility = View.GONE }
            addView(carEnabled)
        })
        fun timeBtn(onPick: (Int) -> Unit, get: () -> Int) = Button(this).apply {
            textSize = 19f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 0); minHeight = 0; minimumHeight = 0
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(10).toFloat() }
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f)
            setOnClickListener {
                val m = get()
                android.app.TimePickerDialog(this@MainActivity, { _, h, min -> onPick(h * 60 + min) }, m / 60, m % 60, true).show()
            }
        }
        carFrom = timeBtn({ carFromMin = it; carFrom.text = hhmm(it); carDirty = true; carInfo.text = "Nog niet opgeslagen" }) { carFromMin }
        carTo = timeBtn({ carToMin = it; carTo.text = hhmm(it); carDirty = true; carInfo.text = "Nog niet opgeslagen" }) { carToMin }
        win.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(2))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(label("van").apply { textSize = 12f })
                addView(carFrom.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)) })
            })
            addView(View(this@MainActivity), LinearLayout.LayoutParams(dp(10), 1))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(label("tot").apply { textSize = 12f })
                addView(carTo.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)) })
            })
        })
        carInfo = TextView(this).apply { textSize = 12f; setTextColor(0xFF9A9A9A.toInt()); setPadding(0, dp(6), 0, dp(6)) }
        win.addView(carInfo)
        // Grote knop: laadopdracht geven of intrekken. Zonder opdracht laadt de paal niet.
        carArm = Button(this).apply {
            textSize = 15f
            setTextColor(Color.BLACK)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, 0); minHeight = 0; minimumHeight = 0
            background = GradientDrawable().apply { setColor(0xFF4FC3F7.toInt()); cornerRadius = dp(12).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(2) }
            text = "⚡  Laden in dit tijdvak"
            setOnClickListener { if (carArmed) disarmCar() else saveCarWindow(arm = true) }
        }
        win.addView(carArm)
        carSave = Button(this).apply {
            text = "Alleen tijden opslaan"
            textSize = 13f
            setPadding(0, 0, 0, 0); minHeight = 0; minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(6) }
            setOnClickListener { saveCarWindow(arm = carArmed) }
        }
        win.addView(carSave)
        carSwitchLabel = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF777777.toInt())
            setPadding(0, dp(6), 0, 0)
            isClickable = true
            setOnClickListener { chooseCarSwitch {} }
        }
        win.addView(carSwitchLabel)
        fritzList.addView(win)

        // Openbare laadpalen in de buurt (NDW, alle aanbieders)
        val near = card()
        // Ingeklapt tot je erop tikt (scheelt ruimte en zoekopdrachten); de keuze wordt onthouden
        nearOpen = prefs().getBoolean("near_open", false)
        val nearBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val nearHead = TextView(this).apply {
            textSize = 15f; setTextColor(Color.WHITE); isClickable = true
            setPadding(0, dp(2), 0, dp(2))
        }
        fun paintNearHead() {
            nearHead.text = (if (nearOpen) "▾  " else "▸  ") + "🔌  Laadpalen in de buurt"
            nearBody.visibility = if (nearOpen) View.VISIBLE else View.GONE
        }
        nearHead.setOnClickListener {
            nearOpen = !nearOpen
            prefs().edit().putBoolean("near_open", nearOpen).apply()
            paintNearHead()
            if (nearOpen) loadChargers()
        }
        near.addView(nearHead)
        near.addView(nearBody)
        val nearChips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(4)) }
        nearBody.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(nearChips) })
        nearStatus = TextView(this).apply { textSize = 12f; setTextColor(0xFF9A9A9A.toInt()); setPadding(0, dp(4), 0, dp(4)) }
        nearBody.addView(nearStatus)
        nearList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        nearBody.addView(nearList)
        paintNearHead()
        val chipViews = mutableListOf<TextView>()
        fun paintNearChips() {
            val sel = listOf(nearMode == 0, nearMode == 1, nearMode == 2, nearMode == 3, nearFast, nearBelgium)
            chipViews.getOrNull(3)?.text = nearSearch?.let { "🔍 ${it.third}" } ?: "🔍 Zoeken"
            chipViews.forEachIndexed { i, c ->
                c.setTextColor(if (sel[i]) 0xFF0B2430.toInt() else Color.WHITE)
                (c.background as GradientDrawable).setColor(if (sel[i]) 0xFF18BCF2.toInt() else 0xFF2A2A2A.toInt())
            }
        }
        listOf("Rond mij", "Rond de auto", "Rond huis", "🔍 Zoeken", "Alleen snelladers", "België").forEachIndexed { i, t ->
            val c = TextView(this).apply {
                text = t; textSize = 13f; setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = GradientDrawable().apply { cornerRadius = dp(16).toFloat() }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
                isClickable = true
                setOnClickListener {
                    when (i) {
                        3 -> {
                            // Zoeken op postcode of plaats
                            askNearSearch { nearMode = 3; paintNearChips(); loadChargers() }
                            return@setOnClickListener
                        }
                        4 -> nearFast = !nearFast
                        5 -> {
                            if (!nearBelgium && prefs().getString(KEY_OCM, "").isNullOrBlank()) {
                                askOcmKey { nearBelgium = true; paintNearChips(); loadChargers() }
                                return@setOnClickListener
                            }
                            nearBelgium = !nearBelgium
                        }
                        else -> nearMode = i
                    }
                    paintNearChips(); loadChargers()
                }
            }
            chipViews.add(c); nearChips.addView(c)
        }
        paintNearChips()
        fritzList.addView(near)
        loadChargers()

        // Uurprijzen van Zonneplan staan nu op Klimaat & energie (tik op de prijskaart); de lijst wordt daar getoond
        carPrices = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }

        carFrom.text = hhmm(carFromMin)
        carTo.text = hhmm(carToMin)
    }

    // ---------- Openbare laadpalen (NDW) ----------
    private lateinit var nearList: LinearLayout
    private lateinit var nearStatus: TextView
    private var nearMode = 0          // 0 = rond mij (telefoon), 1 = rond de auto, 2 = rond huis, 3 = gezochte plek
    /** Gezochte plek: (lat, lon, omschrijving). */
    private var nearSearch: Triple<Double, Double, String>? = null

    /** Postcode, plaats of adres opzoeken (NL via PDOK, anders Android-geocoder) en daarna [onFound]. */
    private fun askNearSearch(onFound: () -> Unit) {
        val input = EditText(this).apply {
            hint = "Postcode of plaats, bijv. 1338 MB of Utrecht"
            setSingleLine(); imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            nearSearch?.let { setText(it.third); selectAll() }
        }
        val msg = TextView(this).apply { textSize = 13f; setTextColor(0xFFFF8A80.toInt()); setPadding(0, dp(6), 0, 0) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0); addView(input); addView(msg) }
        val d = SheetAlert(this).setTitle("Laadpalen zoeken bij…").setView(box)
            .setPositiveButton("Zoeken", null).setNegativeButton("Annuleren", null).show()
        fun go() {
            val q = input.text.toString().trim()
            if (q.isEmpty()) return
            msg.setTextColor(0xFF9A9A9A.toInt()); msg.text = "Zoeken…"
            thread {
                val hit = geocodePlace(q)
                runOnUiThread {
                    if (hit == null) { msg.setTextColor(0xFFFF8A80.toInt()); msg.text = "Niet gevonden. Probeer een postcode (1338 MB) of plaatsnaam." }
                    else { nearSearch = hit; d.dismiss(); onFound() }
                }
            }
        }
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { go() }
        input.setOnEditorActionListener { _, _, _ -> go(); true }
    }

    private fun geocodePlace(q: String): Triple<Double, Double, String>? {
        // Nederland: PDOK Locatieserver (gratis, kent alle postcodes en adressen)
        if (!nearBelgium) runCatching {
            val url = "https://api.pdok.nl/bzk/locatieserver/search/v3_1/free?rows=1&fl=weergavenaam,centroide_ll&q=" +
                java.net.URLEncoder.encode(q, "UTF-8")
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 6_000; c.readTimeout = 8_000
            val doc = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                .getJSONObject("response").getJSONArray("docs").optJSONObject(0)
            val m = Regex("POINT\\(([-\\d.]+) ([-\\d.]+)\\)").find(doc?.optString("centroide_ll").orEmpty())
            if (doc != null && m != null) return Triple(m.groupValues[2].toDouble(), m.groupValues[1].toDouble(), doc.optString("weergavenaam", q))
        }
        // Anders (of België): de geocoder van Android
        return runCatching {
            @Suppress("DEPRECATION")
            android.location.Geocoder(this, java.util.Locale("nl", "NL"))
                .getFromLocationName(if (nearBelgium && !q.contains("belg", true)) "$q, België" else q, 1)
                ?.firstOrNull()?.let { a -> Triple(a.latitude, a.longitude, q) }
        }.getOrNull()
    }
    private val REQ_LOCATION = 7201

    /** Huidige locatie van de telefoon (snel: netwerk, anders GPS); null = geen toestemming of niet bekend. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun phoneLocation(cb: (android.location.Location?) -> Unit) {
        val fine = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
            cb(null); return
        }
        val lm = getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
        val providers = listOf(android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.GPS_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val recent = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        if (recent != null && System.currentTimeMillis() - recent.time < 3 * 60_000) { cb(recent); return }
        val p = providers.firstOrNull() ?: run { cb(recent); return }
        var done = false
        val finish = { l: android.location.Location? -> if (!done) { done = true; cb(l ?: recent) } }
        handler.postDelayed({ finish(null) }, 12_000)
        if (Build.VERSION.SDK_INT >= 30) {
            lm.getCurrentLocation(p, null, mainExecutor) { finish(it) }
        } else {
            @Suppress("DEPRECATION")
            lm.requestSingleUpdate(p, { l: android.location.Location -> finish(l) }, mainLooper)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION && grantResults.any { it == android.content.pm.PackageManager.PERMISSION_GRANTED }) loadChargers()
    }
    private var nearFast = false
    /** België-knop: staat bij elke start weer uit (standaard Nederland via NDW). */
    private var nearBelgium = false
    private val KEY_OCM = "ocm_key"

    private fun askOcmKey(onSaved: () -> Unit) {
        val input = EditText(this).apply {
            hint = "API-sleutel van Open Charge Map"
            setSingleLine()
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }
        SheetAlert(this)
            .setTitle("Laadpalen in België")
            .setMessage("Voor België gebruikt de app Open Charge Map. Maak gratis een account op openchargemap.org, " +
                "ga naar Mijn profiel → API-sleutels, maak een sleutel en plak hem hier. (Eenmalig; blijft op dit toestel.)")
            .setView(input)
            .setPositiveButton("Opslaan") { _, _ ->
                val k = input.text.toString().trim()
                if (k.isNotEmpty()) { prefs().edit().putString(KEY_OCM, k).apply(); onSaved() }
            }
            .setNeutralButton("Site openen") { _, _ ->
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://openchargemap.org"))) }
            }
            .setNegativeButton("Annuleren", null)
            .show()
    }
    @Volatile private var nearSeq = 0

    /** Positie van de auto (Škoda-integratie, als die een positie geeft) of van huis (HA-instellingen): (lat, lon, omschrijving). */
    private fun nearOrigin(): Triple<Double, Double, String>? {
        if (nearMode == 1) {
            val tpl = SKODA_ENTS + "{% for e in ents if e.startswith('device_tracker.') %}" +
                "{{ state_attr(e, 'latitude') }}|{{ state_attr(e, 'longitude') }}\n{% endfor %}"
            runCatching {
                haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString()).lines()
                    .mapNotNull { l -> l.split('|').takeIf { it.size == 2 }?.let { p -> p[0].trim().toDoubleOrNull()?.let { a -> p[1].trim().toDoubleOrNull()?.let { b -> a to b } } } }
                    .firstOrNull()
            }.getOrNull()?.let { return Triple(it.first, it.second, "de auto") }
        }
        val cfg = runCatching { JSONObject(haRequest("GET", "/api/config", null)) }.getOrNull() ?: return null
        val la = cfg.optDouble("latitude", Double.NaN); val lo = cfg.optDouble("longitude", Double.NaN)
        if (la.isNaN() || lo.isNaN()) return null
        return Triple(la, lo, if (nearMode == 1) "huis (auto-locatie niet bekend)" else "huis")
    }

    private var nearOpen = false

    private fun loadChargers() {
        if (!nearOpen) return   // ingeklapt: niets ophalen
        val my = ++nearSeq
        if (nearMode == 0) {
            nearStatus.text = "Locatie bepalen…"
            phoneLocation { loc ->
                if (my != nearSeq) return@phoneLocation
                if (loc == null) {
                    nearList.removeAllViews()
                    nearStatus.text = "Locatie van de telefoon niet bekend: geef de app toestemming voor locatie en zet locatie aan."
                } else loadChargersAt(my, Triple(loc.latitude, loc.longitude, "jou"))
            }
        } else if (nearMode == 3 && nearSearch != null) loadChargersAt(my, nearSearch)
        else loadChargersAt(my, null)
    }

    private fun loadChargersAt(my: Int, fixed: Triple<Double, Double, String>?) {
        nearStatus.text = "Laadpalen zoeken…"
        thread {
            val r = runCatching {
                val o = fixed ?: nearOrigin() ?: throw IOException("Geen locatie van auto of huis in Home Assistant")
                val be = nearBelgium
                val key = prefs().getString(KEY_OCM, "").orEmpty()
                fun fetch(rad: Double) = if (be) ChargeMap.nearOcm(o.first, o.second, rad, key, nearFast) else ChargeMap.near(o.first, o.second, rad)
                var radius = if (nearFast) 15.0 else 2.0
                var list = fetch(radius).filter { !nearFast || it.dc }
                if (list.size < 3 && !nearFast) { radius = 5.0; list = fetch(radius) }
                Triple(o, radius, list)
            }
            runOnUiThread {
                if (my != nearSeq) return@runOnUiThread
                nearList.removeAllViews()
                val res = r.getOrNull() ?: run { nearStatus.text = "Niet gelukt: ${r.exceptionOrNull()?.message}"; return@runOnUiThread }
                val (o, radius, list) = res
                nearStatus.text = if (list.isEmpty()) "Geen laadpalen gevonden binnen ${radius.toInt()} km van ${o.third}"
                    else "${list.size} locaties binnen ${radius.toInt()} km van ${o.third} · bron: ${if (nearBelgium) "Open Charge Map" else "NDW"} · tik voor route"
                // Eerst 15, met "meer tonen" voor de rest
                fun addFrom(start: Int) {
                    list.drop(start).take(15).forEach { st -> nearList.addView(chargerRow(st)) }
                    if (list.size > start + 15) nearList.addView(TextView(this).apply {
                        text = "Meer tonen (${list.size - start - 15})"
                        textSize = 14f; setTextColor(0xFF4FC3F7.toInt()); setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
                        setPadding(0, dp(12), 0, dp(12))
                        isClickable = true
                        setOnClickListener { nearList.removeView(this); addFrom(start + 15) }
                    })
                }
                addFrom(0)
            }
        }
    }

    private fun chargerRow(st: ChargeMap.Station): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(9), dp(10), dp(9))
        background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(12).toFloat() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
        // Vrij/bezet als bolletje, anders het vermogen
        addView(TextView(this@MainActivity).apply {
            val f = st.free
            text = when { f == null -> st.maxKw?.let { "${it.toInt()}" } ?: "?"; else -> "$f/${st.total}" }
            textSize = 12f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setTextColor(if (f != null && f == 0) Color.WHITE else 0xFF0B1F12.toInt())
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(when { f == null -> 0xFF4FC3F7.toInt(); f > 0 -> 0xFF43A047.toInt(); else -> 0xFFC62828.toInt() })
            }
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(36)).apply { marginEnd = dp(10) }
        })
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@MainActivity).apply {
                text = listOf(st.name, st.address, st.operator).firstOrNull { it.isNotBlank() } ?: "Laadpunt"
                textSize = 14f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(TextView(this@MainActivity).apply {
                val km = if (st.distanceM < 1000) "${(st.distanceM / 10).toInt() * 10} m" else String.format(NL, "%.1f km", st.distanceM / 1000)
                text = listOfNotNull(
                    km,
                    st.maxKw?.let { String.format(NL, "%.0f kW %s", it, if (st.dc) "DC" else "AC") },
                    st.connectors.joinToString("/").ifEmpty { null },
                    st.free?.let { if (it > 0) "$it vrij" else "bezet" },
                    st.price,
                    st.operator.takeIf { it.isNotBlank() && it != st.name },
                ).joinToString(" · ")
                textSize = 12f; setTextColor(0xFFA8A8A8.toInt()); maxLines = 2
            })
        })
        isClickable = true
        setOnClickListener {
            val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${st.lat},${st.lon}"))
            runCatching { startActivity(nav) }.onFailure {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${st.lat},${st.lon}?q=${st.lat},${st.lon}"))) }
            }
        }
    }

    /** Tik op de prijskaart: alle bekende uurprijzen van Zonneplan (vandaag en morgen) in een blad. */
    private fun showPriceSheet() {
        thread {
            val o = stateOf(DASH_PRICE)
            runOnUiThread {
                buildCar()   // de uurlijst kan de begintijd van het laadvenster zetten
                carPricesKey = null
                showCarPrices(o)
                (carPrices.parent as? ViewGroup)?.removeView(carPrices)
                val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(16)) }
                content.addView(TextView(this).apply {
                    text = "Stroomprijs per uur (Zonneplan)"; textSize = 19f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                })
                content.addView(TextView(this).apply {
                    text = "Goedkoopste uren groen · tik op een uur om daar het laden van de auto te laten beginnen"
                    textSize = 12f; setTextColor(0xFF9A9A9A.toInt()); setPadding(0, dp(4), 0, dp(4))
                })
                content.addView(ScrollView(this).apply {
                    addView(carPrices)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.7).toInt())
                })
                sheetDialog(content).show()
            }
        }
    }

    /** Alle bekende uurprijzen van Zonneplan vanaf dit uur, per dag, met balkjes. */
    private fun showCarPrices(o: JSONObject?) {
        val fc = o?.optJSONObject("attributes")?.optJSONArray("forecast")
        val hourStart = System.currentTimeMillis() / 3_600_000 * 3_600_000
        val list = mutableListOf<Pair<Long, Double>>()
        if (fc != null) for (i in 0 until fc.length()) {
            val p = fc.optJSONObject(i) ?: continue
            val ts = parseIsoMillis(p.optString("datetime")) ?: continue
            if (ts < hourStart) continue
            var v = p.optDouble("electricity_price", Double.NaN)
            if (v.isNaN()) continue
            if (v > 10) v /= 10_000_000.0
            list.add(ts to v)
        }
        val pts = list.distinctBy { it.first }.sortedBy { it.first }
        val key = (if (o == null) "x" else "o") + pts.joinToString { "${it.first}:${it.second}" }
        if (key == carPricesKey) return
        carPricesKey = key
        carPrices.removeAllViews()
        if (pts.isEmpty()) {
            carPrices.addView(TextView(this).apply {
                text = if (o == null) "Zonneplan niet bereikbaar" else "Geen uurprijzen van Zonneplan ontvangen (${o.optString("entity_id")}: ${o.optString("state")}, ${fc?.length() ?: 0} in de verwachting). Herlaad de Zonneplan-integratie in HA."
                setTextColor(0xFF9A9A9A.toInt())
            })
            return
        }
        val maxP = pts.maxOf { it.second }.coerceAtLeast(0.01)
        // Goedkoopste kwart groen, duurste kwart oranje
        val sorted = pts.map { it.second }.sorted()
        val cheap = sorted[(sorted.size - 1) / 4]
        val dear = sorted[sorted.size - 1 - (sorted.size - 1) / 4]
        val zone = java.time.ZoneId.systemDefault()
        val dayFmt = java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", NL)
        var lastDay = ""
        for ((ts, v) in pts) {
            val t = java.time.Instant.ofEpochMilli(ts).atZone(zone)
            val day = t.format(dayFmt).replaceFirstChar { it.uppercase() }
            if (day != lastDay) {
                lastDay = day
                carPrices.addView(TextView(this).apply {
                    text = day
                    textSize = 13f
                    setTextColor(0xFF4FC3F7.toInt())
                    setTypeface(typeface, Typeface.BOLD)
                    setPadding(0, dp(10), 0, dp(4))
                })
            }
            val color = when {
                v <= cheap -> 0xFF43A047.toInt()
                v >= dear -> 0xFFE57000.toInt()
                else -> 0xFF6B6B6B.toInt()
            }
            val now = ts == hourStart
            val frac = (v.coerceAtLeast(0.0) / maxP).toFloat().coerceIn(0.02f, 1f)
            carPrices.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(30)
                setPadding(dp(4), dp(2), dp(4), dp(2))
                if (now) background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(6).toFloat() }
                addView(TextView(this@MainActivity).apply {
                    text = if (now) "nu" else "%02d:00".format(t.hour)
                    textSize = 13f
                    setTextColor(Color.WHITE)
                    if (now) setTypeface(typeface, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(0, dp(12), 1f)
                    addView(View(this@MainActivity).apply {
                        background = GradientDrawable().apply { setColor(color); cornerRadius = dp(3).toFloat() }
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, frac))
                    addView(View(this@MainActivity), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - frac + 0.0001f))
                })
                addView(TextView(this@MainActivity).apply {
                    text = String.format(NL, "€ %.3f", v)
                    textSize = 13f
                    setTextColor(if (v <= cheap) 0xFF7CE38A.toInt() else 0xFFCFCFCF.toInt())
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(dp(72), ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                isClickable = true
                setOnClickListener {
                    carFromMin = t.hour * 60
                    carFrom.text = hhmm(carFromMin)
                    carDirty = true
                    carInfo.text = "Begintijd ${hhmm(carFromMin)} gekozen – tik op Laden of Alleen tijden opslaan"
                }
            })
        }
    }

    /** Laad-schakelaars in HA zoeken; bij precies één (van de Škoda) die nemen, anders laten kiezen. */
    private fun chooseCarSwitch(onChosen: (String) -> Unit) {
        thread {
            val tpl = "{% set p = integration_entities('peblar') %}" +
                "{% for s in states.switch if s.entity_id in p or 'peblar' in s.entity_id or 'charg' in s.entity_id or 'laad' in s.entity_id %}" +
                "{{ s.entity_id }}|{{ s.name }}\n{% endfor %}"
            val found = runCatching {
                haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString())
                    .lines().filter { it.contains('|') }.map { it.substringBefore('|') to it.substringAfter('|') }
                    .filterNot { isPhaseSwitch(it.first) }
            }.getOrDefault(emptyList())
            runOnUiThread {
                if (found.isEmpty()) {
                    SheetAlert(this).setTitle("Geen laadschakelaar gevonden")
                        .setMessage("In Home Assistant staat geen schakelaar van de Peblar-laadpaal. Staat de Peblar-integratie aan?")
                        .setPositiveButton("OK", null).show()
                    return@runOnUiThread
                }
                SheetAlert(this)
                    .setTitle("Welke schakelaar zet het laden aan/uit?")
                    .setItems(found.map { "${it.second}\n${it.first}" }.toTypedArray()) { _, i ->
                        prefs().edit().putString(KEY_CAR_SWITCH, found[i].first).putBoolean(KEY_CAR_SWITCH_MANUAL, true).apply()
                        carSwitchLabel.visibility = View.GONE
                        onChosen(found[i].first)
                    }
                    .setNegativeButton("Annuleren", null)
                    .show()
            }
        }
    }

    private fun refreshCar() {
        buildCar()
        thread {
            // Laden gaat via de Peblar-laadpaal: die schakelaar nemen (ook als eerder iets anders gekozen was)
            val (pSw, pState, pPower) = peblarEntities()
            carSkoda = skodaEntities()
            val saved = carChargeSwitch()
            if (saved != null && isPhaseSwitch(saved)) {
                // Eerder per ongeluk de fase-schakelaar gekozen: terug naar 3 fasen en die nooit meer gebruiken
                quietService("switch/turn_off", JSONObject().put("entity_id", saved))
                prefs().edit().remove(KEY_CAR_SWITCH).remove(KEY_CAR_SWITCH_MANUAL).apply()
                carNeedsRewrite = true
            }
            if (pSw != null && (carChargeSwitch() == null || !carChargeSwitch()!!.contains("peblar") && !prefs().getBoolean(KEY_CAR_SWITCH_MANUAL, false))) {
                prefs().edit().putString(KEY_CAR_SWITCH, pSw).apply()
            }
            val sw = carChargeSwitch()
            val pst = pState?.let { stateOf(it) }?.optString("state")
            val pkw = pPower?.let { stateOf(it) }?.let { o ->
                val v = o.optString("state").toDoubleOrNull()
                val unit = o.optJSONObject("attributes")?.optString("unit_of_measurement")
                v?.let { if (unit == "W") it / 1000 else it }
            }
            val bat = stateOf(DASH_CAR_BATTERY_NEW)
            val swState = sw?.let { stateOf(it) }
            val sk = skodaCharging()
            val loc = runCatching { carWhere() }.getOrNull()
            val limit = carLimitEntity?.let { stateOf(it) }?.takeIf { it.optString("state").toDoubleOrNull() != null }
            val price = stateOf(DASH_PRICE)
            val clim = carClimateEntity?.let { stateOf(it) }
            val aircoLeft = carAircoLeftEntity?.let { stateOf(it) }?.optString("state")?.toDoubleOrNull()?.toInt()
            val plan = if (clim != null) loadPreheatPlan() else null
            val skTimers = if (clim != null) loadSkodaTimers() else null
            runOnUiThread {
                showCharge(limit, sk.battery?.let { JSONObject().put("state", it.toString()) } ?: bat); showCarPrices(price)
                // Voorverwarmen alleen tonen als de integratie een airco heeft
                preheatRow.visibility = if (clim == null || clim.optString("state") == "unavailable") View.GONE else View.VISIBLE
                if (clim != null) {
                    val haOn = clim.optString("state").let { it != "off" && it != "unavailable" }
                    val now = System.currentTimeMillis()
                    val pend = preheatPending
                    when {
                        now < preheatErrUntil -> {}   // foutmelding laten staan
                        pend != null && now < preheatPendingUntil && haOn != pend -> {}   // wachten op de auto
                        else -> { preheatPending = null; showPreheat(haOn, aircoLeft) }
                    }
                }
                if (clim != null) { preheatPlan = plan; showSkodaTimers(skTimers) }
            }
            val auto = stateOf(CAR_AUTOMATION_ENTITY)
            val cfg = runCatching {
                JSONObject(haRequest("GET", "/api/config/automation/config/$CAR_AUTOMATION_ID", null))
            }.getOrNull()
            runOnUiThread {
                val b = sk.battery ?: bat?.optString("state")?.toDoubleOrNull()
                carBattery.text = if (b != null) "${b.toInt()}%" else "—"
                // Geen positie beschikbaar (de Škoda-integratie geeft er geen): regel verbergen
                carLocation.text = loc ?: ""
                carLocation.visibility = if (loc == null) View.GONE else View.VISIBLE
                // Status van de laadpaal zelf (Peblar): laden / gepauzeerd / geen auto
                val charging = if (pst != null) pst == "charging" else swState?.optString("state") == "on"
                // Eindtijd volgens de auto (Škoda-integratie: tijd tot volledig geladen)
                val endTxt = sk.minutesLeft?.takeIf { it > 0 && (charging || sk.charging) }?.let {
                    val end = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MINUTE, it) }
                    val sameDay = end.get(java.util.Calendar.DAY_OF_YEAR) == java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR)
                    "klaar ±" + (if (sameDay) "" else java.text.SimpleDateFormat("EEE ", NL).format(end.time)) +
                        java.text.SimpleDateFormat("HH:mm", NL).format(end.time)
                }
                // Laadt de auto, maar niet aan de Peblar? Dan aan een andere laadpaal (onderweg, werk, snellader)
                if (sk.charging && pst != "charging") {
                    carState.text = listOfNotNull(
                        "⚡ Laadt elders",
                        sk.type,
                        sk.kw?.takeIf { it > 0.05 }?.let { String.format(NL, "%.1f kW", it) },
                        endTxt,
                    ).joinToString("  ·  ")
                } else if (sk.plugged == true && pst != "charging" && pst != "suspended") {
                    // Stekker in de auto, maar niet in de Peblar: aangesloten aan een andere paal
                    val b = bat?.optString("state")?.toDoubleOrNull()
                    val lim = limit?.optString("state")?.toDoubleOrNull()
                    val full = "conserv" in sk.state || (b != null && lim != null && b >= lim - 0.5)
                    carState.text = listOf(
                        "🔌 Aangesloten elders",
                        if (full) "klaar met laden" else "laadt niet",
                    ).joinToString("  ·  ")
                } else carState.text = listOfNotNull(
                    when (pst) {
                        "charging" -> "⚡ Laadt" + (pkw?.takeIf { it > 0.05 }?.let { String.format(NL, " met %.1f kW", it) } ?: "")
                        "suspended" -> "Stekker erin, laadt niet"
                        "no_ev_connected" -> "Geen auto aangesloten"
                        "error", "fault", "invalid" -> "⚠ Laadpaal meldt een fout ($pst)"
                        null -> if (charging) "⚡ Aan het laden" else "Laadt niet"
                        else -> pst
                    },
                    "Peblar".takeIf { pst != null },
                    endTxt.takeIf { charging },
                    swState?.optString("state")?.let { if (it == "on") "laden toegestaan" else "laden uit" },
                ).joinToString("  ·  ")
                // Alleen tonen als er nog geen laadschakelaar gekozen is
                carSwitchLabel.text = "Laadschakelaar kiezen…"
                carSwitchLabel.visibility = if (sw != null) View.GONE else View.VISIBLE
                // Opgeslagen venster uit de automatisering halen
                if (!carDirty) cfg?.optString("description")?.let { d ->
                    Regex("(\\d{2}):(\\d{2})-(\\d{2}):(\\d{2})").find(d)?.let { m ->
                        val (h1, m1, h2, m2) = m.destructured
                        carFromMin = h1.toInt() * 60 + m1.toInt(); carToMin = h2.toInt() * 60 + m2.toInt()
                        carFrom.text = hhmm(carFromMin); carTo.text = hhmm(carToMin)
                    }
                }
                val active = auto?.optString("state") == "on"
                carArmed = active
                // Automatisering bevat nog MySkoda-acties (wekken/laden) die niet meer bestaan: opnieuw schrijven
                // Automatisering gebruikt een andere (of verdwenen) Škoda-schakelaar dan de huidige integratie: opnieuw schrijven
                val cfgS = cfg?.toString().orEmpty()
                if (cfg != null && ((carSkoda.first == null && carSkoda.second == null && "skoda_elroq" in cfgS) ||
                        (carSkoda.first != null && carSkoda.first!! !in cfgS))) carNeedsRewrite = true
                if (carNeedsRewrite) {
                    carNeedsRewrite = false
                    // Automatisering opnieuw schrijven met de juiste laadschakelaar (of uitzetten)
                    if (carChargeSwitch() != null) saveCarWindow(arm = active)
                    else quietService("automation/turn_off", JSONObject().put("entity_id", CAR_AUTOMATION_ENTITY))
                }
                carArm.text = if (active) "■  Laadopdracht intrekken" else "⚡  Laden in dit tijdvak"
                (carArm.background as? GradientDrawable)?.setColor(if (active) 0xFFFFB300.toInt() else 0xFF4FC3F7.toInt())
                if (!carDirty) carInfo.text = when {
                    active && charging -> "Laadopdracht actief: laadt nu, stopt om ${hhmm(carToMin)}."
                    active -> "Laadopdracht actief: laadt tussen ${hhmm(carFromMin)} en ${hhmm(carToMin)} en stopt daarna vanzelf. Dit regelt Home Assistant, ook als de app dicht is."
                    else -> "Geen laadopdracht: de laadpaal laadt niet. Tik op de knop om binnen het tijdvak te laden."
                }
            }
        }
    }

    /** Automatisering in HA aanmaken/bijwerken en aanzetten. */
    /**
     * Bewaker (staat altijd aan): gaat "Opladen" aan of begint de paal te laden terwijl er geen
     * laadopdracht is (of buiten het tijdvak), dan meteen weer uit. Zo laadt hij nooit zonder jouw opdracht.
     */
    private fun writeCarGuard(sw: String, from: String, to: String) {
        val status = peblarEntities().second
        val triggers = JSONArray()
            .put(JSONObject().put("trigger", "state").put("entity_id", sw).put("to", "on"))
            .put(JSONObject().put("trigger", "homeassistant").put("event", "start"))
            .put(JSONObject().put("trigger", "time_pattern").put("minutes", "/15"))
        if (status != null) triggers.put(JSONObject().put("trigger", "state").put("entity_id", status).put("to", "charging"))
        val allowed = JSONObject().put("condition", "and").put("conditions", JSONArray()
            .put(JSONObject().put("condition", "state").put("entity_id", CAR_AUTOMATION_ENTITY).put("state", "on"))
            .put(JSONObject().put("condition", "time").put("after", from).put("before", to)))
        val cfg = JSONObject()
            .put("id", "thuisbasis_laadbewaker")
            .put("alias", "Thuisbasis laadbewaker")
            .put("description", "Laadpaal alleen laten laden met een laadopdracht uit de Thuisbasis-app, binnen het tijdvak.")
            .put("mode", "single")
            .put("triggers", triggers)
            .put("conditions", JSONArray()
                .put(JSONObject().put("condition", "state").put("entity_id", sw).put("state", "on"))
                .put(JSONObject().put("condition", "not").put("conditions", JSONArray().put(allowed))))
            .put("actions", JSONArray().put(JSONObject().put("action", "switch.turn_off").put("target", JSONObject().put("entity_id", sw))))
        haRequest("POST", "/api/config/automation/config/thuisbasis_laadbewaker", cfg.toString())
        quietService("automation/turn_on", JSONObject().put("entity_id", "automation.thuisbasis_laadbewaker"))
    }

    /** Laadopdracht intrekken: automatisering uit en laadpaal uit. */
    private fun disarmCar() {
        val sw = carChargeSwitch()
        carInfo.text = "Laadopdracht intrekken…"
        thread {
            quietService("automation/turn_off", JSONObject().put("entity_id", CAR_AUTOMATION_ENTITY))
            sw?.let { quietService("switch/turn_off", JSONObject().put("entity_id", it)) }
            runOnUiThread { handler.postDelayed({ refreshCar() }, 1_200) }
        }
    }

    /**
     * Automatisering in HA aanmaken/bijwerken. [arm] = laadopdracht geven: binnen het tijdvak laden,
     * daarbuiten niet; na de eindtijd vervalt de opdracht vanzelf.
     */
    private fun saveCarWindow(arm: Boolean) {
        val sw = carChargeSwitch()
        if (sw == null) { chooseCarSwitch { saveCarWindow(arm) }; return }
        val from = hhmm(carFromMin) + ":00"
        val to = hhmm(carToMin) + ":00"
        val inWindow = JSONObject().put("condition", "time").put("after", from).put("before", to)
        val smart = peblarSmart
        val turnOn = JSONArray()
        // Eigen laadschema van de Peblar uitzetten ("Standaard" = gewoon laden), anders blijft hij gepauzeerd
        if (smart != null) turnOn.put(JSONObject().put("action", "select.select_option").put("continue_on_error", true)
            .put("target", JSONObject().put("entity_id", smart)).put("data", JSONObject().put("option", "default")))
        turnOn.put(JSONObject().put("action", "switch.turn_on").put("target", JSONObject().put("entity_id", sw)))
        // Slapende Škoda wekken en laden laten starten (anders merkt hij niet dat de paal stroom geeft)
        val (skSw, skWake) = carSkoda
        if (skWake != null || skSw != null) {
            turnOn.put(JSONObject().put("delay", JSONObject().put("seconds", 30)))
            if (skWake != null) turnOn.put(JSONObject().put("action", "button.press").put("continue_on_error", true)
                .put("target", JSONObject().put("entity_id", skWake)))
            if (skSw != null) {
                turnOn.put(JSONObject().put("delay", JSONObject().put("seconds", 45)))
                turnOn.put(JSONObject().put("action", "switch.turn_on").put("continue_on_error", true)
                    .put("target", JSONObject().put("entity_id", skSw)))
            }
        }
        val turnOff = JSONArray().put(JSONObject().put("action", "switch.turn_off").put("target", JSONObject().put("entity_id", sw)))
        fun trig(id: String) = JSONObject().put("condition", "trigger").put("id", id)
        carInfo.text = "Opslaan…"
        thread {
            val r = runCatching {
                // Status van de laadpaal: auto aangesloten binnen het venster = laden aan
                val plug = peblarEntities().second
                val triggers = JSONArray()
                    .put(JSONObject().put("trigger", "time").put("at", from).put("id", "start"))
                    .put(JSONObject().put("trigger", "time").put("at", to).put("id", "stop"))
                    .put(JSONObject().put("trigger", "state").put("entity_id", sw).put("to", "on").put("id", "aan"))
                    .put(JSONObject().put("trigger", "homeassistant").put("event", "start").put("id", "herstart"))
                if (plug != null) triggers.put(JSONObject().put("trigger", "state").put("entity_id", plug)
                    .put("from", "no_ev_connected").put("for", JSONObject().put("seconds", 30)).put("id", "stekker"))
                // Begint de laadpaal buiten het venster toch te laden: ook dan meteen uit
                if (plug != null) triggers.put(JSONObject().put("trigger", "state").put("entity_id", plug)
                    .put("to", "charging").put("id", "laadt"))
                val choose = JSONArray()
                    .put(JSONObject().put("conditions", JSONArray().put(trig("start"))).put("sequence", turnOn))
                    .put(JSONObject().put("conditions", JSONArray().put(trig("stop"))).put("sequence", JSONArray(turnOff.toString())
                        // Eindtijd: laden uit en de opdracht vervalt (volgende keer opnieuw op de knop)
                        .put(JSONObject().put("action", "automation.turn_off").put("target", JSONObject().put("entity_id", CAR_AUTOMATION_ENTITY)))))
                    .put(JSONObject().put("conditions", JSONArray().put(trig("stekker")).put(inWindow)).put("sequence", turnOn))
                    .put(JSONObject().put("conditions", JSONArray().put(
                        JSONObject().put("condition", "not").put("conditions", JSONArray().put(inWindow))
                    )).put("sequence", turnOff))
                val cfg = JSONObject()
                    .put("id", CAR_AUTOMATION_ID)
                    .put("alias", "Thuisbasis laadvenster")
                    .put("description", "Laadopdracht ${hhmm(carFromMin)}-${hhmm(carToMin)} via de Peblar-laadpaal (Thuisbasis-app). Aan = opdracht actief; na de eindtijd gaat hij vanzelf uit.")
                    .put("mode", "queued")
                    .put("triggers", triggers)
                    .put("conditions", JSONArray())
                    .put("actions", JSONArray().put(JSONObject().put("choose", choose)))
                haRequest("POST", "/api/config/automation/config/$CAR_AUTOMATION_ID", cfg.toString())
                writeCarGuard(sw, from, to)
                Thread.sleep(1_500)   // HA laadt de automatiseringen opnieuw
                val nowMin = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
                val inside = if (carFromMin <= carToMin) nowMin in carFromMin until carToMin
                    else nowMin >= carFromMin || nowMin < carToMin
                if (arm) {
                    quietService("automation/turn_on", JSONObject().put("entity_id", CAR_AUTOMATION_ENTITY))
                    // Meteen toepassen: binnen het tijdvak nu laden, erbuiten (nog) niet
                    if (inside) peblarSmart?.let {
                        quietService("select/select_option", JSONObject().put("entity_id", it).put("option", "default"))
                    }
                    quietService(if (inside) "switch/turn_on" else "switch/turn_off", JSONObject().put("entity_id", sw))
                    if (inside) {
                        // Auto wekken en laten starten (op de achtergrond, duurt ruim een minuut)
                        val (skSw, skWake) = carSkoda
                        thread {
                            Thread.sleep(30_000)
                            skWake?.let { quietService("button/press", JSONObject().put("entity_id", it)) }
                            Thread.sleep(45_000)
                            skSw?.let { quietService("switch/turn_on", JSONObject().put("entity_id", it)) }
                        }
                    }
                } else {
                    // Alleen tijden opgeslagen: geen opdracht, dus niet laden
                    quietService("automation/turn_off", JSONObject().put("entity_id", CAR_AUTOMATION_ENTITY))
                }
            }
            runOnUiThread {
                if (r.isSuccess) carDirty = false
                carInfo.text = r.exceptionOrNull()?.let { "Opslaan mislukt: ${it.message}" }
                    ?: if (arm) "Laadopdracht gegeven ✓ Laadt tussen ${hhmm(carFromMin)} en ${hhmm(carToMin)}." else "Tijden opgeslagen ✓"
                handler.postDelayed({ refreshCar() }, 1_500)
            }
        }
    }

    private fun refreshFritz() {
        if (fritzUrl().isEmpty() || fritzUser().isEmpty() || fritzPass().isEmpty()) {
            fritzStatus.text = "Vul de Fritzbox-gegevens in via ⚙"
            return
        }
        if (fritzBusy) return
        fritzBusy = true
        lastFritzRefresh = System.currentTimeMillis()
        thread {
            try {
                val infos = bands.map { tr064Wlan(it.service, "GetInfo") }
                bands.forEachIndexed { i, band ->
                    if (!fritzPossibleChannels.containsKey(i)) {
                        runCatching { tr064Wlan(band.service, "GetChannelInfo") }.getOrNull()
                            ?.get("NewPossibleChannels")
                            ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
                            ?.let { fritzPossibleChannels[i] = it }
                    }
                }
                runOnUiThread { showFritz(infos) }
            } catch (e: Exception) {
                runOnUiThread {
                    if (System.currentTimeMillis() > fritzMessageUntil) {
                        fritzStatus.text = "Geen verbinding met de Fritzbox:\n${e.message ?: e.javaClass.simpleName}"
                    }
                }
            } finally {
                fritzBusy = false
            }
        }
    }

    private fun showFritz(infos: List<Map<String, String>>) {
        val enabled = infos.map { it["NewEnable"] == "1" }
        wifiEnabled = enabled.any { it }
        updatingSwitch = true
        wifiSwitch.isChecked = wifiEnabled == true
        updatingSwitch = false

        val ssid = infos.firstNotNullOfOrNull { it["NewSSID"]?.takeIf { s -> s.isNotEmpty() } }
        rowWifi.sub.text = when {
            enabled.all { it } -> "Aan" + (if (ssid != null) "  ·  $ssid" else "")
            enabled.none { it } -> "Uit"
            else -> "Alleen " + bands.filterIndexed { i, _ -> enabled[i] }.joinToString { it.label } + " aan"
        }

        bands.forEachIndexed { i, _ ->
            val ch = infos[i]["NewChannel"]
            currentChannel[i] = ch
            rowChannels[i].value?.text = if (ch.isNullOrEmpty()) "?  ›" else "$ch  ›"
            rowChannels[i].sub.text = if (enabled[i]) "Huidig kanaal $ch · tik om te wijzigen" else "Band staat uit"
        }
        if (System.currentTimeMillis() > fritzMessageUntil) fritzStatus.text = ""
    }

    private fun onWifiSwitch(on: Boolean) {
        if (on) {
            setWifi(true)
            return
        }
        SheetAlert(this)
            .setTitle("WiFi uitzetten?")
            .setMessage(
                "Alle apparaten op WiFi (2,4 en 5 GHz) verliezen hun verbinding. " +
                    "Zit je telefoon zelf op deze WiFi, dan kun je hem daarna alleen via mobiel internet weer aanzetten."
            )
            .setPositiveButton("Uitzetten") { _, _ -> setWifi(false) }
            .setNegativeButton("Annuleren") { _, _ -> revertWifiSwitch() }
            .setOnCancelListener { revertWifiSwitch() }
            .show()
    }

    private fun revertWifiSwitch() {
        updatingSwitch = true
        wifiSwitch.isChecked = wifiEnabled == true
        updatingSwitch = false
    }

    private fun setWifi(on: Boolean) {
        showFritzMessage(if (on) "WiFi wordt aangezet…" else "WiFi wordt uitgezet…")
        fritzAction(if (on) "WiFi aangezet" else "WiFi uitgezet") {
            bands.forEach { tr064Wlan(it.service, "SetEnable", mapOf("NewEnable" to if (on) "1" else "0")) }
        }
    }

    private fun chooseChannel(i: Int) {
        val options = fritzPossibleChannels[i]
        if (options.isNullOrEmpty()) {
            showFritzMessage("Kanalenlijst is nog niet geladen; probeer het zo opnieuw.")
            refreshFritz()
            return
        }
        val labels = options.map { "Kanaal $it" }.toTypedArray()
        SheetAlert(this)
            .setTitle("WiFi-kanaal ${bands[i].label}")
            .setSingleChoiceItems(labels, options.indexOf(currentChannel[i])) { d, which ->
                d.dismiss()
                val ch = options[which]
                if (ch != currentChannel[i]) {
                    showFritzMessage("Kanaal ${bands[i].label} wordt $ch… (WiFi kan even wegvallen)")
                    fritzAction("Kanaal ${bands[i].label} ingesteld op $ch") {
                        tr064Wlan(bands[i].service, "SetChannel", mapOf("NewChannel" to ch))
                    }
                }
            }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    private fun confirmFritzReboot() {
        SheetAlert(this)
            .setTitle("Fritzbox herstarten?")
            .setMessage("Internet, WiFi en alles via de Fritzbox is ±2–3 minuten weg. Ook deze app verliest even de verbinding.")
            .setPositiveButton("Herstarten") { _, _ ->
                fritzAction("Fritzbox herstart; over ±3 minuten is hij terug") {
                    tr064("/upnp/control/deviceconfig", "urn:dslforum-org:service:DeviceConfig:1", "Reboot")
                }
                fritzMessageUntil = System.currentTimeMillis() + 180_000
            }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    /** Voert een Fritzbox-opdracht uit op de achtergrond en ververst daarna de status. */
    private fun fritzAction(doneMessage: String, block: () -> Unit) {
        thread {
            val error = runCatching { block() }.exceptionOrNull()
            runOnUiThread {
                if (error == null) showFritzMessage(doneMessage)
                else showFritzMessage("Mislukt:\n${error.message ?: error.javaClass.simpleName}")
                handler.postDelayed({ if (currentTab == 2) refreshFritz() }, 3_000)
            }
        }
    }

    private fun showFritzMessage(msg: String) {
        fritzStatus.text = msg
        fritzMessageUntil = maxOf(fritzMessageUntil, System.currentTimeMillis() + 12_000)
    }

    private fun tr064Wlan(service: Int, action: String, args: Map<String, String> = emptyMap()) =
        tr064("/upnp/control/wlanconfig$service", "urn:dslforum-org:service:WLANConfiguration:$service", action, args)

    /** TR-064 SOAP-aanroep met Digest-login. Geeft de <NewXxx>-waarden uit het antwoord terug. */
    private fun tr064(
        controlPath: String,
        serviceType: String,
        action: String,
        args: Map<String, String> = emptyMap(),
    ): Map<String, String> {
        val argXml = args.entries.joinToString("") { (k, v) -> "<$k>${xmlEscape(v)}</$k>" }
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>" +
            "<u:$action xmlns:u=\"$serviceType\">$argXml</u:$action>" +
            "</s:Body></s:Envelope>"
        val url = URL(fritzUrl() + controlPath)
        var auth: String? = null

        for (attempt in 0..1) {
            val conn = url.openConnection() as HttpURLConnection
            if (conn is HttpsURLConnection) {
                conn.sslSocketFactory = fritzSslFactory
                conn.hostnameVerifier = pinningHostnameVerifier(KEY_FRITZ_PIN)
            }
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 6_000
                conn.readTimeout = 15_000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
                conn.setRequestProperty("SOAPAction", "\"$serviceType#$action\"")
                auth?.let { conn.setRequestProperty("Authorization", it) }
                conn.outputStream.use { it.write(body.toByteArray()) }

                val code = conn.responseCode
                if (code == 401) {
                    if (attempt == 1) throw Exception("Gebruikersnaam of wachtwoord onjuist, of de gebruiker mist rechten (401)")
                    val challenge = conn.getHeaderField("WWW-Authenticate")
                        ?: throw Exception("Fritzbox vraagt om login, maar zonder Digest (401)")
                    auth = digestHeader(challenge, "POST", url.file.ifEmpty { "/" })
                    continue
                }
                if (code == 500) {
                    val err = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                    val desc = Regex("<errorDescription>(.*?)</errorDescription>").find(err)?.groupValues?.get(1)
                    throw Exception("Fritzbox weigert $action: ${desc ?: "fout 500"}")
                }
                if (code == 404) throw Exception("Niet gevonden (404). Klopt de Fritzbox-URL?")
                if (code !in 200..299) throw Exception("HTTP $code")

                val xml = conn.inputStream.bufferedReader().use { it.readText() }
                return Regex("<(New\\w+)>(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL)
                    .findAll(xml)
                    .associate { it.groupValues[1] to xmlUnescape(it.groupValues[2]) }
            } finally {
                conn.disconnect()
            }
        }
        throw Exception("Inloggen bij de Fritzbox mislukt")
    }

    private fun digestHeader(challenge: String, method: String, uri: String): String {
        val params = Regex("(\\w+)=(?:\"([^\"]*)\"|([^,\\s]+))")
            .findAll(challenge.removePrefix("Digest").trim())
            .associate { it.groupValues[1].lowercase() to it.groupValues[2].ifEmpty { it.groupValues[3] } }
        val realm = params["realm"] ?: ""
        val nonce = params["nonce"] ?: ""
        val qop = params["qop"]?.split(",")?.map { it.trim() }?.firstOrNull { it == "auth" }
        val opaque = params["opaque"]
        val user = fritzUser()
        val ha1 = md5("$user:$realm:${fritzPass()}")
        val ha2 = md5("$method:$uri")
        val nc = "00000001"
        val cnonce = md5(System.nanoTime().toString()).take(16)
        val response = if (qop != null) md5("$ha1:$nonce:$nc:$cnonce:$qop:$ha2") else md5("$ha1:$nonce:$ha2")
        return buildString {
            append("Digest username=\"$user\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", ")
            append("algorithm=MD5, response=\"$response\"")
            if (qop != null) append(", qop=$qop, nc=$nc, cnonce=\"$cnonce\"")
            if (opaque != null) append(", opaque=\"$opaque\"")
        }
    }

    private fun md5(s: String) =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun xmlEscape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    private fun xmlUnescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&amp;", "&")

    // ================= Dashboard =================
    // Thermostaat, verwarming werkplek, receiver, stroom nu, crypto, stroomprijs en laadlimiet.
    // Alles via Home Assistant (zelfde URL + token), behalve de bitcoinkoers (CoinGecko).

    /** Schuifje dat een SeekBar (alleen gehele stappen) omrekent naar min/max/stap. */
    private inner class DashSlider(
        val seek: SeekBar,
        val label: TextView,
        val fmt: (Double) -> String,
        val onCommit: (Double) -> Unit,
    ) {
        var min = 0.0
        var max = 100.0
        var step = 1.0
        private var dragging = false
        private var lastCommit = 0L

        init {
            seek.progressTintList = ColorStateList.valueOf(AMBER)
            seek.thumbTintList = ColorStateList.valueOf(AMBER)
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) label.text = fmt(value(p))
                }

                override fun onStartTrackingTouch(sb: SeekBar) {
                    dragging = true
                }

                override fun onStopTrackingTouch(sb: SeekBar) {
                    dragging = false
                    lastCommit = System.currentTimeMillis()
                    onCommit(value(sb.progress))
                }
            })
        }

        private fun busy() = dragging || System.currentTimeMillis() - lastCommit < 5_000

        /** Wijziging geannuleerd: meteen weer de echte waarde laten zien. */
        fun release() { lastCommit = 0L }

        fun value(p: Int) = min + p * step

        fun setRange(mn: Double, mx: Double, st: Double) {
            if (busy() || st <= 0 || mx <= mn) return
            if (mn == min && mx == max && st == step) return
            min = mn
            max = mx
            step = st
            seek.max = Math.round((mx - mn) / st).toInt()
        }

        fun show(v: Double?) {
            if (busy()) return
            if (v == null) {
                label.text = "—"
                return
            }
            seek.progress = Math.round((v - min) / step).toInt().coerceIn(0, seek.max)
            label.text = fmt(v)
        }
    }

    /** Kaart met kopregel (titel + rechts een waarde of knoppen), grote waarde en subregel. */
    private inner class DashCard(title: String, half: Boolean = false) {
        val root = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt())
                cornerRadius = dp(14).toFloat()
            }
            layoutParams = if (half) {
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            } else {
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }
        }
        val header = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(this@MainActivity).apply {
            text = title
            textSize = 13f
            setTextColor(0xFFB0B0B0.toInt())
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val right = TextView(this@MainActivity).apply {
            textSize = 13f
            setTextColor(0xFFB0B0B0.toInt())
        }
        val big = TextView(this@MainActivity).apply {
            textSize = 26f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            text = "…"
        }
        val sub = TextView(this@MainActivity).apply {
            textSize = 12f
            setTextColor(0xFF888888.toInt())
        }

        init {
            header.addView(titleView)
            header.addView(right)
            root.addView(header)
            root.addView(big)
            root.addView(sub)
        }

        fun addSeek(): SeekBar = SeekBar(this@MainActivity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            root.addView(this)
        }
    }

    private lateinit var thermoCard: DashCard
    private lateinit var thermoSlider: DashSlider
    private lateinit var thermoSwitch: Switch
    private lateinit var heaterCard: DashCard
    private lateinit var heaterSlider: DashSlider
    private lateinit var heaterSwitch: Switch
    private lateinit var receiverCard: DashCard
    private lateinit var receiverSwitch: Switch
    private lateinit var volumeSlider: DashSlider
    private lateinit var powerCard: DashCard
    private lateinit var cryptoCard: DashCard
    private lateinit var priceCard: DashCard
    private lateinit var priceBars: LinearLayout
    private lateinit var chargeCard: DashCard
    private lateinit var chargeSlider: DashSlider

    private val dashAttrs = ConcurrentHashMap<String, JSONObject>()
    private val dashStates = ConcurrentHashMap<String, String>()
    @Volatile private var dashBusy = false
    private var updatingDash = false
    @Volatile private var btcEur: Double? = null
    @Volatile private var lastBtcFetch = 0L

    private fun smallSwitch(onChange: (Boolean) -> Unit) = Switch(this).apply {
            styleSwitch(this)
        setOnCheckedChangeListener { _, checked -> if (!updatingDash) onChange(checked) }
    }

    private fun buildDashboard() {
        // Thermostaat
        thermoCard = DashCard("🌡  Thermostaat · woonkamer")
        thermoSwitch = smallSwitch { on -> setHvac(DASH_THERMOSTAT, on) }
        thermoCard.header.addView(thermoSwitch)
        thermoSlider = DashSlider(thermoCard.addSeek(), thermoCard.big, ::fmtTemp) { v ->
            val data = JSONObject().put("entity_id", DASH_THERMOSTAT).put("temperature", v)
            if (dashStates[DASH_THERMOSTAT] == "off") data.put("hvac_mode", heatMode(DASH_THERMOSTAT))
            haService("climate", "set_temperature", data)
        }
        dashList.addView(thermoCard.root)

        // Verwarming werkplek
        heaterCard = DashCard("🔥  Verwarming werkplek")
        heaterSwitch = smallSwitch { on -> setHvac(DASH_HEATER, on) }
        heaterCard.header.addView(heaterSwitch)
        heaterSlider = DashSlider(heaterCard.addSeek(), heaterCard.big, ::fmtTemp) { v ->
            val data = JSONObject().put("entity_id", DASH_HEATER).put("temperature", v)
            if (dashStates[DASH_HEATER] == "off") data.put("hvac_mode", heatMode(DASH_HEATER))
            haService("climate", "set_temperature", data)
        }
        heaterCard.root.setOnLongClickListener { chooseHeaterMode(); true }
        dashList.addView(heaterCard.root)

        // Receiver: aan/uit, bronknop en volume
        receiverCard = DashCard("🔊  Receiver")
        receiverCard.big.textSize = 18f
        receiverSwitch = smallSwitch { on ->
            haService("media_player", if (on) "turn_on" else "turn_off", JSONObject().put("entity_id", DASH_RECEIVER))
        }
        receiverCard.header.addView(receiverSwitch)
        volumeSlider = DashSlider(receiverCard.addSeek(), receiverCard.sub, { "Volume ${it.toInt()}%" }) { v ->
            haService(
                "media_player", "volume_set",
                JSONObject().put("entity_id", DASH_RECEIVER).put("volume_level", v / 100.0)
            )
        }
        volumeSlider.setRange(0.0, 100.0, 1.0)
        // Receiver-blok staat niet meer op het Dashboard: bron via Multimedia, volume via de volumeknoppen

        // Stroom nu + crypto naast elkaar
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        powerCard = DashCard("⚡  Stroom nu", half = true)
        cryptoCard = DashCard("₿  Crypto", half = true)
        (cryptoCard.root.layoutParams as LinearLayout.LayoutParams).marginStart = dp(10)
        cryptoCard.sub.text = "${fmtNumber(BTC_AMOUNT, 8)} BTC"
        row.addView(powerCard.root)
        row.addView(cryptoCard.root)
        dashList.addView(row)

        // Stroomprijs komende uren
        priceCard = DashCard("📊  Stroomprijs komende 3 uur")
        priceCard.right.text = "€/kWh · meer ›"
        priceCard.root.removeView(priceCard.big)
        priceCard.root.removeView(priceCard.sub)
        priceBars = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        priceCard.root.addView(priceBars)
        priceCard.root.addView(priceCard.sub)
        priceCard.root.isClickable = true
        priceCard.root.setOnClickListener { showPriceSheet() }
        dashList.addView(priceCard.root)
        // Verbruik over een zelf gekozen periode (HomeWizard-meterstanden uit HA)
        dashList.addView(buildUsageCard())

        // Laadlimiet auto
        chargeCard = DashCard("🚗  Škoda Elroq · laadlimiet")
        chargeSlider = DashSlider(chargeCard.addSeek(), chargeCard.big, { "${it.toInt()}%" }) { v ->
            // Eerst bevestigen: een per ongeluk aangeraakte schuif (bijv. tijdens scrollen) verandert zo niets
            SheetAlert(this)
                .setTitle("Laadlimiet naar ${v.toInt()}%?")
                .setPositiveButton("Ja, wijzigen") { _, _ ->
                    carLimitEntity?.let { haService("number", "set_value", JSONObject().put("entity_id", it).put("value", v)) }
                }
                .setNegativeButton("Annuleren") { _, _ -> chargeSlider.release(); refreshCar() }
                .setOnCancelListener { chargeSlider.release(); refreshCar() }
                .show()
        }
        chargeSlider.setRange(50.0, 100.0, 10.0)
        // De laadlimiet staat op het tabblad Auto (zie buildCar)
    }

    private fun refreshDashboard() {
        if ((haUrl().isEmpty() && haLocalUrl().isEmpty()) || haToken().isEmpty()) {
            dashStatus.text = "Vul de Home Assistant-gegevens in via ⚙"
            return
        }
        if (dashBusy) return
        dashBusy = true
        thread {
            try {
                val ids = listOf(
                    DASH_THERMOSTAT, DASH_HEATER, DASH_RECEIVER, DASH_POWER,
                    DASH_PRICE,
                )
                val results = ids.map { id ->
                    id to runCatching { JSONObject(haRequest("GET", "/api/states/$id", null)) }
                }
                runCatching { refreshSolar() }
                // Ketelinfo van het OpenTherm-board in één keer: brander|aanvoer|modulatie|storing|tapwater|waterdruk
                otInfo = runCatching {
                    haRequest("POST", "/api/template", JSONObject().put("template",
                        "{{ states('binary_sensor.opentherm_brander_aan') }}|{{ states('sensor.opentherm_aanvoertemperatuur') }}|" +
                        "{{ states('sensor.opentherm_modulatie') }}|{{ states('binary_sensor.opentherm_storing') }}|" +
                        "{{ states('binary_sensor.opentherm_tapwater_actief') }}|{{ states('sensor.opentherm_waterdruk') }}").toString()).trim()
                }.getOrNull()
                if (System.currentTimeMillis() - lastBtcFetch > 60_000) {
                    lastBtcFetch = System.currentTimeMillis()
                    runCatching { fetchBtcEur() }.getOrNull()?.let { btcEur = it }
                }
                runOnUiThread { showDashboard(results) }
            } finally {
                dashBusy = false
            }
        }
    }

    private fun showDashboard(results: List<Pair<String, Result<JSONObject>>>) {
        val ok = results.mapNotNull { (id, r) -> r.getOrNull()?.let { id to it } }.toMap()
        if (ok.isEmpty()) {
            val err = results.first().second.exceptionOrNull()
            dashStatus.text = "Geen verbinding met Home Assistant:\n${err?.message ?: err?.javaClass?.simpleName}"
            return
        }
        for ((id, o) in ok) {
            dashStates[id] = o.optString("state")
            dashAttrs[id] = o.optJSONObject("attributes") ?: JSONObject()
        }
        updatingDash = true
        try {
            showClimate(DASH_THERMOSTAT, ok[DASH_THERMOSTAT], thermoCard, thermoSlider, thermoSwitch)
            showBoilerInfo(ok[DASH_THERMOSTAT])
            showClimate(DASH_HEATER, ok[DASH_HEATER], heaterCard, heaterSlider, heaterSwitch)
            showReceiver(ok[DASH_RECEIVER])
            showPower(ok[DASH_POWER])
            showCrypto()
            showPrice(ok[DASH_PRICE])
        } finally {
            updatingDash = false
        }
        val missing = results.filter { it.second.isFailure }.map { it.first }
        dashStatus.text = if (missing.isEmpty()) haRouteLabel() else "Niet bereikbaar: ${missing.joinToString()}"
    }

    @Volatile private var otInfo: String? = null

    /** Onder de thermostaat: wat de ketel doet (OpenTherm), bijv. "Verwarmen · 🔥 brander aan · aanvoer 35° · 40%". */
    private fun showBoilerInfo(o: JSONObject?) {
        val mode = o?.optString("state") ?: return
        if (mode == "unavailable") return
        val action = o.optJSONObject("attributes")?.optString("hvac_action").orEmpty()
        val p = otInfo?.split('|') ?: emptyList()
        fun num(i: Int) = p.getOrNull(i)?.toDoubleOrNull()
        val burner = p.getOrNull(0) == "on"
        val fault = p.getOrNull(3) == "on"
        val dhw = p.getOrNull(4) == "on"
        val base = when {
            mode == "off" -> "Uit"
            action == "heating" -> "Verwarmen"
            action == "idle" -> "Op temperatuur"
            else -> thermoCard.sub.text.toString()
        }
        val parts = mutableListOf(base)
        if (fault) parts += "⚠ storing ketel"
        if (dhw) parts += "🚿 warm water"
        else if (burner) parts += "🔥 brander aan"
        num(1)?.let { parts += "aanvoer ${Math.round(it)}°" }
        num(2)?.takeIf { burner && it > 0 }?.let { parts += "${Math.round(it)}%" }
        num(5)?.takeIf { it > 0.05 }?.let { parts += String.format(java.util.Locale("nl", "NL"), "%.1f bar", it) }
        thermoCard.sub.text = parts.joinToString(" · ")
    }

    private fun showClimate(id: String, o: JSONObject?, card: DashCard, slider: DashSlider, sw: Switch) {
        if (o == null) {
            card.big.text = "—"
            card.sub.text = "Niet bereikbaar"
            sw.isEnabled = false
            return
        }
        val a = o.optJSONObject("attributes") ?: JSONObject()
        val mode = o.optString("state")
        val cur = a.optDouble("current_temperature", Double.NaN)
        val set = a.optDouble("temperature", Double.NaN)
        slider.setRange(a.optDouble("min_temp", 5.0), a.optDouble("max_temp", 30.0), a.optDouble("target_temp_step", 0.5))
        slider.show(if (set.isNaN()) null else set)
        card.right.text = if (cur.isNaN()) "" else "nu ${fmtTemp(cur)}  "
        card.sub.text = when (mode) {
            "heat" -> "Verwarmen"
            "off" -> "Uit"
            "auto" -> "Automatisch"
            "cool" -> "Koelen"
            "unavailable" -> "Niet bereikbaar"
            else -> mode
        }
        sw.isEnabled = mode != "unavailable"
        sw.isChecked = mode != "off" && mode != "unavailable"
    }

    private fun showReceiver(o: JSONObject?) {
        if (o == null) {
            receiverCard.big.text = "Niet bereikbaar"
            receiverSwitch.isEnabled = false
            volumeSlider.seek.isEnabled = false
            return
        }
        val a = o.optJSONObject("attributes") ?: JSONObject()
        val state = o.optString("state")
        val on = state != "off" && state != "standby" && state != "unavailable"
        val src = a.optString("source", "")
        receiverCard.big.text = if (on && src.isNotEmpty()) sourceLabel(src) else a.optString("friendly_name", "Receiver")
        receiverSwitch.isEnabled = state != "unavailable"
        receiverSwitch.isChecked = on
        volumeSlider.seek.isEnabled = on
        val vol = a.optDouble("volume_level", Double.NaN)
        noteReceiver(on, vol)
        if (on && !vol.isNaN()) {
            volumeSlider.show(vol * 100)
            if (a.optBoolean("is_volume_muted", false)) receiverCard.sub.append("  ·  gedempt")
        } else {
            volumeSlider.show(null)
            receiverCard.sub.text = if (on) "Volume —" else "Uit"
        }
    }

    /**
     * Start de HEOS-favoriet met [HEOS_RADIO] in de naam (JOE Nederland). HEOS hervat bij het
     * omschakelen eerst de vorige bron (bijv. Spotify), dus even wachten, starten en controleren.
     */
    private fun playHeosRadio(match: String = HEOS_RADIO, label: String = "JOE", status: TextView = dashStatus) {
        runOnUiThread { status.text = "$label starten…" }
        val switched = receiverJustSwitched
        val prepMs = receiverPrepMs; receiverPrepMs = 0
        val tStart = System.currentTimeMillis()
        thread {
            // Receiver net aangezet/omgeschakeld: HEOS laten bijkomen. Stond hij al goed, dan meteen door.
            Thread.sleep(if (switched) 4_000 else 300)
            var heosState = ""
            heosEntityCache = null   // altijd vers opzoeken bij het starten van een zender
            val heos = heosEntity()
            fun favs(): List<String> {
                val st = stateOf(heos)
                heosState = st?.optString("state").orEmpty()
                return st?.optJSONObject("attributes")?.optJSONArray("source_list")
                    ?.let { arr -> (0 until arr.length()).map { arr.optString(it) } } ?: emptyList()
            }
            /** Lijst ophalen; is hij (tijdelijk) leeg, bijv. tijdens omschakelen of herladen, dan tot [maxMs] blijven proberen. */
            fun favsWait(maxMs: Long): List<String> {
                val t0 = System.currentTimeMillis()
                var n = favs()
                while (n.none { it.contains(match, ignoreCase = true) } && System.currentTimeMillis() - t0 < maxMs) {
                    Thread.sleep(1_500); n = favs()
                }
                return n
            }
            val tList0 = System.currentTimeMillis()
            var names = favsWait(8_000)
            var fav = names.firstOrNull { it.contains(match, ignoreCase = true) }
            if (fav == null) {
                // HA kent de favorieten van het moment dat de HEOS-integratie laadde: even herladen en opnieuw kijken
                runOnUiThread { status.text = "$label niet gevonden, HEOS-favorieten verversen…" }
                quietService("homeassistant/reload_config_entry", JSONObject().put("entity_id", heos))
                Thread.sleep(3_000)
                names = favsWait(25_000)
                fav = names.firstOrNull { it.contains(match, ignoreCase = true) }
            }
            if (fav == null) {
                // Laatste redmiddel: de favoriet rechtstreeks op naam laten afspelen door HEOS
                runOnUiThread { status.text = "$label rechtstreeks via HEOS starten…" }
                quietService("media_player/play_media", JSONObject().put("entity_id", heos)
                    .put("media_content_type", "favorite").put("media_content_id", match))
                Thread.sleep(4_000)
                val a2 = stateOf(heos)?.optJSONObject("attributes")
                val now2 = listOf("source", "media_title", "media_artist", "media_album_name", "media_station")
                    .joinToString(" ") { a2?.optString(it).orEmpty() }
                runOnUiThread {
                    status.text = when {
                        now2.contains(match, ignoreCase = true) || now2.contains(label, ignoreCase = true) -> "$label wordt afgespeeld"
                        names.isEmpty() -> "Geen HEOS-favorieten van Home Assistant ontvangen ($heos: ${heosState.ifEmpty { "geen antwoord" }})."
                        else -> "$label staat niet tussen de HEOS-favorieten die Home Assistant ziet: " + names.take(12).joinToString(", ")
                    }
                }
                return@thread
            }
            val tList = System.currentTimeMillis() - tList0
            var tCmd = 0L
            val tPlay0 = System.currentTimeMillis()
            var ok = false
            for (attempt in 0 until 2) {
                val c0 = System.currentTimeMillis()
                quietService("media_player/select_source", JSONObject().put("entity_id", heos).put("source", fav))
                tCmd += System.currentTimeMillis() - c0
                // Elke seconde kijken (max 10 s) i.p.v. vast wachten; niet te snel opnieuw starten (dat begint de stream opnieuw)
                val t0 = System.currentTimeMillis()
                while (System.currentTimeMillis() - t0 < 10_000) {
                    Thread.sleep(1_000)
                    val st = stateOf(heos)
                    val a = st?.optJSONObject("attributes")
                    val now = listOf("source", "media_title", "media_artist", "media_album_name", "media_station")
                        .joinToString(" ") { a?.optString(it).orEmpty() }
                    if (now.contains(match, ignoreCase = true) || now.contains(fav, ignoreCase = true) ||
                        (st?.optString("state") == "playing" && System.currentTimeMillis() - t0 > 3_000)) { ok = true; break }
                }
                if (ok) break
            }
            runOnUiThread {
                status.text = if (ok) "$fav wordt afgespeeld" else "$label kon niet worden gestart (HEOS speelt iets anders)"
            }
        }
    }

    /** Naam zoals de app hem toont (bijv. "AUX1" → "Chromecast Audio"). */
    private fun sourceLabel(source: String) =
        RECEIVER_SOURCES.firstOrNull { it.first == source }?.second ?: source

    private fun chooseSource() {
        // Alleen de gekozen bronnen, en alleen als de receiver ze ook echt kent
        val attrs = recState?.optJSONObject("attributes") ?: dashAttrs[DASH_RECEIVER]
        val known = attrs?.optJSONArray("source_list")
            ?.let { arr -> (0 until arr.length()).map { arr.optString(it) }.toSet() }
        val options = RECEIVER_SOURCES.filter { known == null || it.first in known }
        if (options.isEmpty()) {
            mediaStatus.text = "Geen van de ingestelde bronnen gevonden op de receiver."
            return
        }
        val current = if (zoneUp) options.size else options.indexOfFirst { it.first == attrs?.optString("source") }
        SheetAlert(this)
            .setTitle("Bron kiezen")
            .setSingleChoiceItems((options.map { it.second } + "Boven (AUX-2)").toTypedArray(), current) { d, which ->
                d.dismiss()
                if (which == options.size) {
                    zoneUp = true
                    nowTitle.text = "Boven (AUX-2)"
                    mediaStatus.text = "Bron: boven (AUX-2)"
                    refreshMedia()
                    return@setSingleChoiceItems
                }
                zoneUp = false
                val (denonName, label) = options[which]
                nowTitle.text = "$label ▾"
                mediaStatus.text = "Bron: $label"
                haService(
                    "media_player", "select_source",
                    JSONObject().put("entity_id", DASH_RECEIVER).put("source", denonName)
                )
                if (denonName == "HEOS Music") { receiverJustSwitched = true; playHeosRadio(status = mediaStatus) }
            }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    private fun showPower(o: JSONObject?) {
        val w = o?.optString("state")?.toDoubleOrNull()
        if (w == null) {
            powerCard.big.text = "—"
            powerCard.sub.text = "Niet bereikbaar"
            return
        }
        powerCard.big.text = String.format(NL, "%.0f W", w).replace("-", "−")
        powerCard.big.setTextColor(if (w < 0) GREEN else AMBER)
        powerCard.sub.text = (if (w < 0) "teruglevering" else "verbruik") + (solarNowText?.let { "\n$it" } ?: "")
        gridW = w
        updateUsageLive()
    }

    // ---------- Live-strook op de kaart Verbruik ----------
    private var usageLive: List<TextView> = emptyList()
    @Volatile private var gridW: Double? = null
    @Volatile private var solarNowKw: Double? = null

    private fun updateUsageLive() {
        if (usageLive.size < 3) return
        val g = gridW; val sol = solarNowKw
        usageLive[0].text = sol?.let { String.format(NL, "☀ Opwek\n%.1f kW", it) } ?: "☀ Opwek\n—"
        usageLive[0].setTextColor(if ((sol ?: 0.0) > 0.05) 0xFFFFC94D.toInt() else 0xFFB0B0B0.toInt())
        usageLive[1].text = when {
            g == null -> "Net\n—"
            g < 0 -> String.format(NL, "⇡ Terug\n%.1f kW", -g / 1000)
            else -> String.format(NL, "⇣ Afname\n%.1f kW", g / 1000)
        }
        usageLive[1].setTextColor(if (g != null && g < 0) GREEN else AMBER)
        // Huis = wat binnenkomt van het net + wat de panelen leveren
        val house = if (g != null) g / 1000 + (sol ?: 0.0) else null
        usageLive[2].text = house?.let { String.format(NL, "🏠 Huis\n%.1f kW", it.coerceAtLeast(0.0)) } ?: "🏠 Huis\n—"
    }

    // ---------- Zonnepanelen (omvormer in HA, op naam gevonden) ----------
    @Volatile private var solarNowText: String? = null
    @Volatile private var solarIds: Pair<String?, String?>? = null   // (vermogen nu, opgewekt vandaag)
    @Volatile private var solarIdsAt = 0L
    private val SOLAR_RX = Regex("solar|zonne|zonnepan|_zon_|^sensor\\.zon|pv_|_pv|omvormer|inverter|opwek|solaredge|enphase|envoy|growatt|goodwe|fronius|solis|hoymiles|apsystems|sungrow|huawei_solar|sma_")
    private val SOLAR_NOT = Regex("forecast|verwacht|voorspel|estimat|p1_meter|peblar|zonneplan|tarif|price|prijs|battery|accu")

    /**
     * GoodWe-omvormer (integratie "goodwe"): (PV-vermogen nu, opgewekt vandaag, opgewekt totaal).
     * Namen in HA: "PV power" (ppv), "Today's PV generation" (e_day), "Total PV generation" (e_total).
     */
    @Volatile private var goodweCache: Triple<String?, String?, String?>? = null
    private fun goodweIds(): Triple<String?, String?, String?> {
        goodweCache?.let { return it }
        val tpl = "{% for e in integration_entities('goodwe') if e.startswith('sensor.') %}" +
            "{{ e }}|{{ state_attr(e, 'unit_of_measurement') }}|{{ state_attr(e, 'friendly_name') }}\n{% endfor %}"
        val rows = runCatching {
            haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString())
                .lines().filter { it.contains('|') }.map { it.split('|') }
        }.getOrDefault(emptyList())
        fun key(r: List<String>) = (r[0] + " " + r.getOrElse(2) { "" }).lowercase(NL).replace("'", "")
        val power = rows.filter { it.getOrNull(1) in listOf("W", "kW") }.let { w ->
            w.firstOrNull { Regex("ppv|pv_power|pv power").containsMatchIn(key(it)) && !Regex("pv\\d").containsMatchIn(key(it)) }
                ?: w.firstOrNull { "pv" in key(it) && !Regex("pv\\d").containsMatchIn(key(it)) }
        }?.get(0)
        val kwhRows = rows.filter { it.getOrNull(1) in listOf("kWh", "Wh") }
        val today = kwhRows.firstOrNull { Regex("e_day|todays pv|today_s_pv|today.*pv|pv.*today").containsMatchIn(key(it)) }?.get(0)
        val total = kwhRows.firstOrNull { Regex("e_total|total pv|total_pv|total.*pv").containsMatchIn(key(it)) }?.get(0)
        return Triple(power, today, total).also { if (rows.isNotEmpty()) goodweCache = it }
    }

    /** Huidig zonnevermogen en wat er vandaag is opgewekt, als HA een omvormer kent. */
    private fun refreshSolar() {
        val now = System.currentTimeMillis()
        if (solarIds == null || (solarIds?.first == null && now - solarIdsAt > 30 * 60_000)) {
            solarIdsAt = now
            val gw = goodweIds()
            if (gw.first != null || gw.second != null) { solarIds = gw.first to gw.second; return refreshSolar() }
            val tpl = "{% for s in states.sensor if s.attributes.unit_of_measurement in ['W','kW','kWh','Wh'] %}" +
                "{{ s.entity_id }}|{{ s.name }}|{{ s.attributes.unit_of_measurement }}\n{% endfor %}"
            val rows = runCatching {
                haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString())
                    .lines().filter { it.contains('|') }.map { it.split('|') }
            }.getOrDefault(emptyList())
                .filter { r -> (r[0] + " " + r.getOrElse(1) { "" }).lowercase(NL).let { SOLAR_RX.containsMatchIn(it) && !SOLAR_NOT.containsMatchIn(it) } }
            val power = rows.filter { it.getOrNull(2) in listOf("W", "kW") }
                .sortedBy { r -> if (Regex("power|vermogen|production|productie|output|ac_").containsMatchIn(r[0])) 0 else 1 }
                .firstOrNull()?.get(0)
            val today = rows.filter { it.getOrNull(2) in listOf("kWh", "Wh") && Regex("today|vandaag|daily|dag|day").containsMatchIn(it[0].lowercase(NL)) }
                .firstOrNull()?.get(0)
            solarIds = power to today
        }
        val (p, t) = solarIds ?: return
        if (p == null && t == null) { solarNowText = null; return }
        fun kw(id: String?): Double? = id?.let { stateOf(it) }?.let { o ->
            val v = o.optString("state").toDoubleOrNull() ?: return@let null
            when (o.optJSONObject("attributes")?.optString("unit_of_measurement")) { "W", "Wh" -> v / 1000; else -> v }
        }
        val nowKw = kw(p); val dayKwh = kw(t)
        solarNowKw = nowKw?.coerceAtLeast(0.0)
        solarNowText = listOfNotNull(
            nowKw?.let { String.format(NL, "☀ %.1f kW", it.coerceAtLeast(0.0)) },
            dayKwh?.let { String.format(NL, "%.1f kWh vandaag", it) },
        ).joinToString(" · ").ifEmpty { null }
    }

    private fun showCrypto() {
        val price = btcEur
        if (price == null) {
            cryptoCard.big.text = "€ ···"
            return
        }
        cryptoCard.big.text = "€ " + fmtNumber(price * BTC_AMOUNT, 2)
        cryptoCard.sub.text = "${fmtNumber(BTC_AMOUNT, 8)} BTC\nkoers € ${fmtNumber(price, 0)}"
    }

    /** Bitcoinkoers in euro via CoinGecko (gratis, geen account). */
    private fun fetchBtcEur(): Double {
        val conn = URL("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin&vs_currencies=eur")
            .openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 5_000
            conn.readTimeout = 5_000
            conn.setRequestProperty("Accept", "application/json")
            if (conn.responseCode !in 200..299) throw Exception("HTTP ${conn.responseCode}")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(body).getJSONObject("bitcoin").getDouble("eur")
        } finally {
            conn.disconnect()
        }
    }

    private fun showPrice(o: JSONObject?) {
        priceBars.removeAllViews()
        if (o == null) {
            priceCard.sub.text = "Niet bereikbaar"
            return
        }
        val current = o.optString("state").toDoubleOrNull()
        val points = priceForecast(o.optJSONObject("attributes") ?: JSONObject(), current)
        if (points.isEmpty()) {
            priceCard.sub.text = "Geen prijsgegevens"
            return
        }
        val maxP = points.maxOf { it.second }.coerceAtLeast(0.01)
        val ranked = points.map { it.second }.sorted()
        for ((label, p) in points) {
            val rank = ranked.indexOf(p)
            val color = when {
                points.size == 1 -> AMBER
                rank == 0 -> GREEN
                rank == ranked.size - 1 -> RED
                rank * 2 < ranked.size -> AMBER
                else -> 0xFFE57000.toInt()
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, dp(78), 1f).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
            }
            val bar = TextView(this).apply {
                text = String.format(NL, "%.2f", p)
                textSize = 11f
                gravity = Gravity.CENTER_HORIZONTAL
                setTextColor(Color.BLACK)
                setPadding(0, dp(2), 0, 0)
                background = GradientDrawable().apply {
                    setColor(color)
                    cornerRadii = floatArrayOf(
                        dp(4).toFloat(), dp(4).toFloat(), dp(4).toFloat(), dp(4).toFloat(), 0f, 0f, 0f, 0f
                    )
                }
                val h = (dp(56) * (p / maxP)).toInt().coerceAtLeast(dp(18))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h)
            }
            val lbl = TextView(this).apply {
                text = label
                textSize = 10f
                gravity = Gravity.CENTER_HORIZONTAL
                setTextColor(0xFF888888.toInt())
            }
            col.addView(bar)
            col.addView(lbl)
            priceBars.addView(col)
        }
        priceCard.sub.text = if (points.size == 1) "Verwachting voor de komende uren niet beschikbaar" else ""
    }

    /** Zonneplan geeft de komende uren als 'forecast'-lijst; neemt nu + 3 uur. */
    private fun priceForecast(a: JSONObject, current: Double?): List<Pair<String, Double>> {
        val hourStart = System.currentTimeMillis() / 3_600_000 * 3_600_000
        val list = mutableListOf<Pair<Long, Double>>()
        val fc = a.optJSONArray("forecast")
        if (fc != null) {
            for (i in 0 until fc.length()) {
                val o = fc.optJSONObject(i) ?: continue
                val ts = parseIsoMillis(o.optString("datetime")) ?: continue
                if (ts < hourStart) continue
                var p = o.optDouble("electricity_price", Double.NaN)
                if (p.isNaN()) continue
                if (p > 10) p /= 10_000_000.0   // Zonneplan geeft soms 2813779 i.p.v. 0,2813779
                list.add(ts to p)
            }
        }
        val points = list.sortedBy { it.first }.take(4).map { (ts, p) ->
            val h = ((ts - hourStart) / 3_600_000).toInt()
            (if (h <= 0) "nu" else "+$h u") to p
        }.toMutableList()
        if (current != null) {
            if (points.isEmpty()) {
                points.add("nu" to current)
            } else if (points[0].first == "nu") {
                points[0] = "nu" to current
            }
        }
        return points
    }

    private fun parseIsoMillis(s: String): Long? =
        runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()

    private var carLimitLabel: TextView? = null

    private fun showCharge(o: JSONObject?, battery: JSONObject?) {
        // Geen laadlimiet beschikbaar (MySkoda verwijderd): limiet en schuif verbergen; instellen kan in de Škoda-app
        val has = o != null
        carLimitLabel?.visibility = if (has) View.VISIBLE else View.GONE
        chargeCard.big.visibility = if (has) View.VISIBLE else View.GONE
        chargeSlider.seek.visibility = if (has) View.VISIBLE else View.GONE
        if (o == null) {
            chargeCard.big.text = "—"
            chargeCard.sub.text = "Niet bereikbaar"
            return
        }
        val a = o.optJSONObject("attributes") ?: JSONObject()
        chargeSlider.setRange(a.optDouble("min", 50.0), a.optDouble("max", 100.0), a.optDouble("step", 10.0))
        chargeSlider.show(o.optString("state").toDoubleOrNull())
        val bat = battery?.optString("state")?.toDoubleOrNull()
        chargeCard.right.text = if (bat != null) "accu ${bat.toInt()}%" else ""
    }

    /** Eerste verwarmstand die het apparaat kent (meestal 'heat'). */
    private fun heatMode(id: String): String {
        val modes = dashAttrs[id]?.optJSONArray("hvac_modes") ?: return "heat"
        val list = (0 until modes.length()).map { modes.optString(it) }
        return if ("heat" in list) "heat" else list.firstOrNull { it != "off" } ?: "heat"
    }

    private fun setHvac(id: String, on: Boolean) {
        haService(
            "climate", "set_hvac_mode",
            JSONObject().put("entity_id", id).put("hvac_mode", if (on) heatMode(id) else "off")
        )
        // De Hombli-kachel kan na aanzetten op "antivorst" blijven staan: dan direct naar comfort
        if (on && id == DASH_HEATER) thread {
            Thread.sleep(2_000)
            val m = heaterModes() ?: return@thread
            val comfort = m.options.firstOrNull { "comfort" in it.lowercase(NL) } ?: return@thread
            if (m.current.equals(comfort, true)) return@thread
            m.set(comfort)
            runOnUiThread { dashStatus.text = "Verwarming werkplek: ${m.current ?: "?"} → $comfort" }
        }
    }

    /** Hoe de stand (comfort / eco / antivorst) van de kachel in HA te zetten is, als dat kan. */
    private class HeaterModes(val source: String, val current: String?, val options: List<String>, val set: (String) -> Unit)

    private fun heaterModes(): HeaterModes? {
        // 1. Voorinstellingen van de climate-entiteit zelf
        val st = stateOf(DASH_HEATER)?.optJSONObject("attributes")
        st?.optJSONArray("preset_modes")?.let { arr ->
            val opts = (0 until arr.length()).map { arr.optString(it) }
            if (opts.isNotEmpty()) return HeaterModes("voorinstelling", st.optString("preset_mode").takeIf { it.isNotEmpty() && it != "null" }, opts) { v ->
                quietService("climate/set_preset_mode", JSONObject().put("entity_id", DASH_HEATER).put("preset_mode", v))
            }
        }
        // 2. Een keuzelijst (select) van hetzelfde apparaat, bijv. "Modus"
        val tpl = "{% for e in device_entities(device_id('$DASH_HEATER')) if e.startswith('select.') %}" +
            "{{ e }}|{{ states(e) }}|{{ state_attr(e, 'options') | join(';') }}\n{% endfor %}"
        val rows = runCatching {
            haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString()).lines().filter { it.contains('|') }.map { it.split('|') }
        }.getOrDefault(emptyList())
        rows.firstOrNull { r -> r.getOrNull(2).orEmpty().lowercase(NL).let { "comfort" in it || "eco" in it || "frost" in it || "vorst" in it } }?.let { r ->
            return HeaterModes("keuzelijst ${r[0]}", r[1], r[2].split(';').filter { it.isNotBlank() }) { v ->
                quietService("select/select_option", JSONObject().put("entity_id", r[0]).put("option", v))
            }
        }
        // 3. Smart Life-scènes ("Tap-to-Run") die HA als scene.* kent, met comfort/eco/antivorst in de naam
        val sc = runCatching {
            val t = "{% for s in states.scene %}{{ s.entity_id }}|{{ s.name }}\n{% endfor %}"
            haRequest("POST", "/api/template", JSONObject().put("template", t).toString()).lines().filter { it.contains('|') }.map { it.split('|') }
        }.getOrDefault(emptyList()).filter { r -> r[1].lowercase(NL).let { n -> listOf("comfort", "eco", "antivorst", "antifrost").any { it in n } } }
        if (sc.isNotEmpty()) return HeaterModes("Smart Life-scène", null, sc.map { it[1] }) { v ->
            sc.firstOrNull { it[1] == v }?.let { quietService("scene/turn_on", JSONObject().put("entity_id", it[0])) }
        }
        return null
    }

    /** Lang drukken op de kaart "Verwarming werkplek": stand kiezen. */
    private fun chooseHeaterMode() {
        dashStatus.text = "Standen van de kachel opvragen…"
        thread {
            val m = heaterModes()
            runOnUiThread {
                if (m == null) {
                    dashStatus.text = ""
                    SheetAlert(this)
                        .setTitle("Stand van de kachel")
                        .setMessage("Home Assistant kent de stand (comfort / eco / antivorst) van deze kachel niet. " +
                            "Maak in Smart Life een Tap-to-Run-scène met in de naam 'Comfort' die de kachel op comfort zet; " +
                            "HA neemt die over en de app gebruikt hem dan vanzelf bij aanzetten.")
                        .setPositiveButton("OK", null).show()
                    return@runOnUiThread
                }
                dashStatus.text = ""
                SheetAlert(this)
                    .setTitle("Stand van de kachel" + (m.current?.let { " · nu: $it" } ?: ""))
                    .setItems(m.options.toTypedArray()) { _, i ->
                        val v = m.options[i]
                        dashStatus.text = "Verwarming werkplek → $v"
                        thread { m.set(v); Thread.sleep(1_500); runOnUiThread { refreshCurrentTab(force = true) } }
                    }
                    .setNegativeButton("Annuleren", null).show()
            }
        }
    }

    /** Roept een Home Assistant-service aan en ververst daarna het dashboard. */
    private fun haService(domain: String, service: String, data: JSONObject) {
        thread {
            val err = runCatching { haRequest("POST", "/api/services/$domain/$service", data.toString()) }
                .exceptionOrNull()
            runOnUiThread {
                val status = if (currentTab == TAB_MEDIA) mediaStatus else dashStatus
                if (err != null) status.text = "Mislukt: ${err.message ?: err.javaClass.simpleName}"
                handler.postDelayed({ if (currentTab == TAB_DASH || currentTab == TAB_MEDIA) refreshCurrentTab(force = true) }, 1_500)
            }
        }
    }

    private fun fmtTemp(v: Double) = String.format(NL, if (v % 1.0 == 0.0) "%.0f °C" else "%.1f °C", v)

    private fun fmtNumber(v: Double, decimals: Int): String =
        java.text.NumberFormat.getNumberInstance(NL).apply {
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
        }.format(v)

    // ================= Multimedia (Google TV-box) =================
    // Apps starten via de Android TV Remote-integratie: remote.turn_on met activity = pakketnaam.
    // De box gaat daarbij vanzelf aan.

    // Informatiebalk bovenaan: welk apparaat er via de Denon speelt en wat er te zien/horen is
    private lateinit var nowBar: LinearLayout
    private lateinit var nowIcon: ImageView
    private lateinit var nowTitle: TextView
    private lateinit var nowSub: TextView
    private lateinit var nowPlayPause: Button
    @Volatile private var nowEntity: String? = null
    /** Laatst opgehaalde stand van de receiver (voor de bronkeuze). */
    @Volatile private var recState: JSONObject? = null
    private lateinit var nowChannelBtn: TextView
    private lateinit var nowRemoteBtn: ImageView
    private lateinit var nowKeyboardBtn: ImageView
    private lateinit var nowSubsBtn: ImageView
    private lateinit var nowGuideBtn: TextView
    @Volatile private var nowRemote: String? = null
    @Volatile private var mediaBusy = false

    /** Wat de balk toont. [entity] = mediaspeler voor de pauzeknop (null = geen knop). */
    private lateinit var werkBar: LinearLayout
    private lateinit var werkText: TextView

    private class NowInfo(
        val title: String, val sub: String, val icon: Int?, val iconBg: Int,
        val entity: String?, val playing: Boolean, val tv: Boolean = false,
        /** Remote-entiteit voor de afstandsbediening (null = geen knop). */
        val remote: String? = null,
    )

    private fun buildMedia() {
        nowBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(8), dp(10))
            background = GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt())
                cornerRadius = dp(14).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            visibility = View.GONE
        }
        nowIcon = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(35)).apply { marginEnd = dp(12) }
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        nowTitle = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        nowSub = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFB0B0B0.toInt())
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        texts.addView(nowTitle)
        texts.addView(nowSub)
        // Tik op de naam of het logo: bron van de receiver kiezen
        texts.isClickable = true
        texts.setOnClickListener { chooseSource() }
        nowIcon.setOnClickListener { chooseSource() }
        nowPlayPause = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            textSize = 22f
            setTextColor(Color.WHITE)
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener {
                val e = nowEntity ?: return@setOnClickListener
                text = if (text.toString() == "❚❚") "▶" else "❚❚"
                if (e == "local") toggleLocal()
                else haService("media_player", "media_play_pause", JSONObject().put("entity_id", e))
            }
        }
        nowBar.addView(nowIcon)
        nowBar.addView(texts)
        nowChannelBtn = TextView(this).apply {
            text = "Zender ▾"
            textSize = 14f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply {
                setColor(0xFF2E7D32.toInt())
                cornerRadius = dp(16).toFloat()
            }
            visibility = View.GONE
            setOnClickListener { showChannelSheet() }
        }
        nowRemoteBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_remote)
            contentDescription = "Afstandsbediening"
            setPadding(dp(10), dp(6), dp(6), dp(6))
            visibility = View.GONE
            isClickable = true
            setOnClickListener {
                val r = nowRemote
                // TV+ met Kodi voorop: dezelfde bediening als bij de GoogleTV-box (typen i.p.v. gids)
                if (r != null) showRemoteSheet(r, (r == TVPLUS_REMOTE && tvApp != KODI_PKG) || r == TVPLUS2_REMOTE)
                else nowEntity?.let { showMediaSheet(it, nowTitle.text.toString().removeSuffix(" ▾")) }
            }
        }
        nowKeyboardBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_keyboard)
            contentDescription = "Tekst typen"
            setPadding(dp(10), dp(6), dp(6), dp(6))
            visibility = View.GONE
            isClickable = true
            setOnClickListener { typeOnTv(nowRemote) }
        }
        nowSubsBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_subtitles)
            contentDescription = "Ondertitels en audio"
            setPadding(dp(10), dp(6), dp(6), dp(6))
            visibility = View.GONE
            isClickable = true
            setOnClickListener {
                // Ondertitels van de Kodi die nu speelt (TV+ of GoogleTV-box)
                kodiOnTv = nowRemote == TVPLUS_REMOTE && kodiTvConfigured()
                showKodiSubsSheet()
            }
        }
        nowGuideBtn = TextView(this).apply {
            text = "Gids"
            textSize = 14f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply {
                setColor(0xFF1565C0.toInt())
                cornerRadius = dp(16).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
            visibility = View.GONE
            // Gids openen op TV+ en meteen de afstandsbediening erbij
            setOnClickListener { tvBox = TVPLUS_REMOTE; showGuideSheet() }
        }
        nowBar.addView(nowChannelBtn)
        nowBar.addView(nowGuideBtn)
        nowBar.addView(nowSubsBtn)
        nowBar.addView(nowKeyboardBtn)
        nowBar.addView(nowRemoteBtn)
        nowBar.addView(nowPlayPause)
        mediaList.addView(nowBar)

        // Tweede TV+ (werkplek): eigen compacte rij zodra die box aan staat
        werkBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt()); cornerRadius = dp(14).toFloat(); setStroke(dp(1), 0xFF5A4320.toInt())
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(12) }
            visibility = View.GONE
            addView(TextView(this@MainActivity).apply {
                text = "WERKPLEK"; textSize = 10f; setTypeface(typeface, Typeface.BOLD); setTextColor(0xFF2B1A00.toInt())
                setPadding(dp(6), dp(2), dp(6), dp(2))
                background = GradientDrawable().apply { setColor(boxColor(TVPLUS2_REMOTE)); cornerRadius = dp(6).toFloat() }
            })
            werkText = TextView(this@MainActivity).apply {
                textSize = 14f; setTextColor(Color.WHITE); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(10), 0, dp(6), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            addView(werkText)
            addView(TextView(this@MainActivity).apply {
                text = "Gids"; textSize = 13f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(11), dp(6), dp(11), dp(6))
                background = GradientDrawable().apply { setColor(0xFF1565C0.toInt()); cornerRadius = dp(15).toFloat() }
                isClickable = true
                setOnClickListener { tvBox = TVPLUS2_REMOTE; showGuideSheet() }
            })
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_remote)
                contentDescription = "Afstandsbediening werkplek"
                setPadding(dp(10), dp(4), dp(4), dp(4))
                isClickable = true
                setOnClickListener { showRemoteSheet(TVPLUS2_REMOTE, true) }
            })
        }
        mediaList.addView(werkBar)

        tileGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mediaList.addView(tileGrid)
        buildTiles()
    }

    private lateinit var tileGrid: LinearLayout

    /** Alle tegels met een vaste sleutel (voor de eigen volgorde). */
    private fun tileMakers(): List<Pair<String, (Boolean) -> View>> =
        listOf<Pair<String, (Boolean) -> View>>(
            "tv" to { second -> watchTvTile(second) },
            "heos" to { second -> heosTile(second) },
            "spotify" to { second -> spotifyTile(second) },
            "music" to { second -> musicTile(second) },
            "films" to { second -> searchTile(second) },
            "library" to { second -> libraryTile(second) },
            "downloads" to { second -> downloadsTile(second) },
        ) + MEDIA_APPS.filter { it.pkg != KODI_PKG && it.pkg != "com.netflix.ninja" }.map { app -> app.pkg to { second: Boolean -> appTile(app, second) } }

    private fun tileOrder(): List<String> {
        val all = tileMakers().map { it.first }
        val saved = prefs().getString(KEY_TILE_ORDER, "")!!.split(',').filter { it in all }
        return saved + all.filter { it !in saved }   // nieuwe tegels achteraan
    }

    /** Tegels (opnieuw) opbouwen; ingedrukt houden en slepen verplaatst een tegel. */
    private fun buildTiles() {
        tileGrid.removeAllViews()
        val makers = tileMakers().toMap()
        tileOrder().chunked(TILE_COLS).forEach { keys ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(TILE_GAP) }
            }
            keys.forEachIndexed { i, key ->
                val v = makers.getValue(key)(i > 0)
                makeDraggable(v, key)
                row.addView(v)
            }
            repeat(TILE_COLS - keys.size) {
                row.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(TILE_H), 1f).apply { marginStart = dp(TILE_GAP) }
                })
            }
            tileGrid.addView(row)
        }
    }

    @Volatile private var tileMoved = false

    /** YouTube-tegel: zoekterm intypen en de resultaten meteen op de tv openen (of gewoon YouTube openen). */
    private fun showYoutubeSearch(app: MediaApp) {
        val input = EditText(this).apply {
            hint = "Zoeken op YouTube"
            setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }
        val d = SheetAlert(this)
            .setTitle("YouTube")
            .setView(input)
            .setPositiveButton("Zoeken op tv", null)
            .setNeutralButton("Alleen openen") { _, _ -> launchApp(app) }
            .setNegativeButton("Annuleren", null)
            .create()
        fun go() {
            val q = input.text.toString().trim()
            if (q.isEmpty()) return
            d.dismiss()
            youtubeSearchOnTv(q)
        }
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { go() }
            input.requestFocus()
        }
        input.setOnEditorActionListener { _, _, _ -> go(); true }
        d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.show()
    }

    private fun youtubeSearchOnTv(query: String) {
        val clean = query.replace(Regex("[\\\\'\"`$;&|<>()]"), " ").replace(Regex("\\s+"), " ").trim()
        mediaStatus.text = "\"$clean\" zoeken op YouTube…"
        thread { prepareWatching(SOURCE_APPS) }
        thread {
            quietService("remote/turn_on", JSONObject().put("entity_id", MEDIA_REMOTE))
            Thread.sleep(1_500)
            // Zoekopdracht rechtstreeks in de YouTube-app op de box (twee manieren; de werkende wint)
            quietService("androidtv/adb_command", JSONObject().put("entity_id", MEDIA_ADB).put("command",
                "am start -a android.intent.action.SEARCH --es query '$clean' $YOUTUBE_PKG"))
            Thread.sleep(1_200)
            quietService("androidtv/adb_command", JSONObject().put("entity_id", MEDIA_ADB).put("command",
                "am start -a android.intent.action.VIEW -d 'https://www.youtube.com/results?search_query=${Uri.encode(clean)}' $YOUTUBE_PKG"))
            runOnUiThread {
                mediaStatus.text = "\"$clean\" staat klaar op YouTube"
                handler.postDelayed({ refreshMedia() }, 2_500)
            }
        }
    }

    /** Kodi vastgelopen? Geforceerd stoppen (en desgewenst opnieuw starten) via ADB. */
    private fun kodiTileMenu() {
        val launch = "monkey -p $KODI_PKG -c android.intent.category.LEANBACK_LAUNCHER -c android.intent.category.LAUNCHER 1"
        // Per ontvanger kiezen; 0-2 = GoogleTV-box, 3-5 = TV+ woonkamer, 6 = mappen
        val items = arrayOf(
            "⏹  Stoppen · GoogleTV-box", "↻  Herstarten · GoogleTV-box", "▶  Openen · GoogleTV-box",
            "⏹  Stoppen · TV+ woonkamer", "↻  Herstarten · TV+ woonkamer", "▶  Openen · TV+ woonkamer",
            "📁  Mappen bladeren",
        )
        SheetAlert(this)
            .setTitle("Kodi")
            .setItems(items) { _, i ->
                if (i == 6) { showKodiSheet(); return@setItems }
                val tv = i >= 3
                val action = i % 3   // 0 stoppen, 1 herstarten, 2 openen
                val adbEntity = if (tv) TVPLUS_ADB else MEDIA_ADB
                val where = if (tv) "TV+ woonkamer" else "GoogleTV-box"
                if (action == 2 && !tv) { MEDIA_APPS.firstOrNull { it.pkg == KODI_PKG }?.let { launchApp(it) }; return@setItems }
                mediaStatus.text = when (action) { 0 -> "Kodi stoppen op $where…"; 1 -> "Kodi herstarten op $where…"; else -> "Kodi openen op $where…" }
                thread {
                    if (action == 2) {
                        prepareWatching(SOURCE_TV)
                        quietService("remote/turn_on", JSONObject().put("entity_id", TVPLUS_REMOTE))
                        Thread.sleep(1_500)
                    } else {
                        quietService("androidtv/adb_command", JSONObject().put("entity_id", adbEntity)
                            .put("command", "am force-stop $KODI_PKG"))
                    }
                    if (action != 0) {
                        if (action == 1) Thread.sleep(1_500)
                        quietService("androidtv/adb_command", JSONObject().put("entity_id", adbEntity).put("command", launch))
                    }
                    runOnUiThread {
                        mediaStatus.text = when (action) { 0 -> "Kodi is gestopt op $where"; 1 -> "Kodi is opnieuw gestart op $where"; else -> "Kodi is geopend op $where" }
                        handler.postDelayed({ refreshMedia() }, 2_000)
                    }
                }
            }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    private fun makeDraggable(v: View, key: String) {
        v.setOnLongClickListener {
            tileMoved = false
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            v.startDragAndDrop(android.content.ClipData.newPlainText("tegel", key), View.DragShadowBuilder(v), key, 0)
            v.alpha = 0.3f
            true
        }
        v.setOnDragListener { target, e ->
            when (e.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED -> true
                android.view.DragEvent.ACTION_DRAG_ENTERED -> {
                    if (e.localState != key) { target.scaleX = 0.9f; target.scaleY = 0.9f }
                    true
                }
                android.view.DragEvent.ACTION_DRAG_EXITED -> { target.scaleX = 1f; target.scaleY = 1f; true }
                android.view.DragEvent.ACTION_DROP -> {
                    val from = e.localState as? String
                    if (from != null && from != key) {
                        tileMoved = true
                        val order = tileOrder().toMutableList()
                        val toIdx = order.indexOf(key)
                        val fromIdx = order.indexOf(from)
                        order.removeAt(fromIdx)
                        order.add(toIdx, from)   // op de plek van de tegel waar je hem loslaat
                        prefs().edit().putString(KEY_TILE_ORDER, order.joinToString(",")).apply()
                    }
                    true
                }
                android.view.DragEvent.ACTION_DRAG_ENDED -> {
                    target.scaleX = 1f; target.scaleY = 1f
                    if (target === v && e.localState == key) {
                        // Kodi ingedrukt gehouden en losgelaten zonder te verslepen: Kodi-menu
                        if (!tileMoved && (key == KODI_PKG || key == "library")) tileGrid.post { kodiTileMenu() }
                        // Na het slepen alles opnieuw tekenen in de nieuwe volgorde
                        v.alpha = 1f
                        tileGrid.post { buildTiles() }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun appTile(app: MediaApp, second: Boolean): View {
        val tile: View = if (app.logo != null) {
            ImageView(this).apply {
                setImageResource(app.logo)
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = app.name
                clipToOutline = true  // ronde hoeken van de achtergrond ook voor het logo
            }
        } else {
            TextView(this).apply {
                text = app.name
                textSize = 14f
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
            }
        }
        return tile.apply {
            setupTile(app.color, second) {
                when (app.pkg) {
                    KODI_PKG -> showKodiSheet()
                    YOUTUBE_PKG -> showYoutubeSearch(app)
                    else -> launchApp(app)
                }
            }
        }
    }

    /** Tegel "TV kijken": tv en receiver aan, receiver op TV+ woonkamer. */
    private fun watchTvTile(second: Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.ic_tv_watch)
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
        })
        addView(TextView(this@MainActivity).apply {
            text = "TV kijken"
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        setupTile(0xFF1565C0.toInt(), second) { showChannelSheet() }
    }

    /** Tegel "Radio": kies een zender en daarna waar: woonkamer (Denon via HEOS) of PiCore boven. */
    private fun heosTile(second: Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        contentDescription = "Radio"
        addView(ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.ic_radio)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        })
        addView(TextView(this@MainActivity).apply {
            text = "Radio"
            textSize = 13f
            setTextColor(0xFFFF8A3D.toInt())
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, 0)
        })
        setupTile(0xFF1A1410.toInt(), second) { chooseStation() }
        background = GradientDrawable().apply { setColor(0xFF1A1410.toInt()); cornerRadius = dp(16).toFloat(); setStroke(dp(2), 0xFFFF8A3D.toInt()) }
    }

    /** Radio-blad: zenders bovenaan, onderaan per kamer een afspeelbalk (pauze / stop). */
    private fun chooseStation() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(20)) }
        val dialog = sheetDialog(box)
        box.addView(TextView(this).apply {
            text = "Radio"; textSize = 20f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD); setPadding(dp(4), dp(4), 0, dp(10))
        })
        // Zenders uit de bibliotheek van Music Assistant: zet je daar een zender bij, dan staat hij hier ook
        val stations = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(stations)
        fun showStations(list: List<Pair<String, SpotifyApi.Item?>>, note: String?) {
            stations.removeAllViews()
            list.forEach { (n, item) ->
                stations.addView(sheetRow(n) { pickRadioRoom(n, item) }.apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                })
            }
            note?.let { stations.addView(TextView(this).apply { text = it; textSize = 12f; setTextColor(0xFF8A8A8A.toInt()); setPadding(dp(4), dp(2), 0, dp(6)) }) }
        }
        maRadioCache?.let { c -> showStations(c.map { it.name to it }, null) }
            ?: stations.addView(TextView(this).apply { text = "Zenders laden uit Music Assistant…"; textSize = 13f; setTextColor(0xFF8A8A8A.toInt()); setPadding(dp(4), dp(4), 0, dp(8)) })
        thread {
            val r = runCatching {
                maList(maCall("get_library", JSONObject().put("media_type", "radio").put("order_by", "name").put("limit", 200)), "items")
            }
            runOnUiThread {
                if (!dialog.isShowing) return@runOnUiThread
                val items = r.getOrNull().orEmpty()
                if (items.isNotEmpty()) { maRadioCache = items; showStations(items.map { it.name to it }, null) }
                else if (maRadioCache == null) showStations(HEOS_STATIONS.map { it.first to null },
                    if (r.isFailure) "Music Assistant niet bereikbaar: HEOS-favorieten getoond."
                    else "Nog geen zenders in de bibliotheek van Music Assistant: HEOS-favorieten getoond.")
            }
        }
        val bars = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
        box.addView(bars)
        // Kamers: woonkamer (HEOS) + boven (AUX-2) en Kamer Denise uit Music Assistant
        fun rooms(): List<Pair<String, String>> = listOf(woonkamerEntity() to "Woonkamer") + upstairsPlayers() +
            maPlayers().filter { (_, n) -> "denise" in n.lowercase(NL) }
        fun barBtn(label: String, desc: String, white: Boolean, onTap: () -> Unit) = TextView(this).apply {
            text = label; textSize = if (white) 15f else 14f; gravity = Gravity.CENTER; contentDescription = desc
            setTextColor(if (white) Color.BLACK else Color.WHITE); setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                if (white) { setColor(Color.WHITE); shape = GradientDrawable.OVAL } else { setColor(0xFF3A3026.toInt()); cornerRadius = dp(22).toFloat() }
            }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(8) }
            isClickable = true; setOnClickListener { onTap() }
        }
        fun render(list: List<Triple<String, String, JSONObject?>>) {
            bars.removeAllViews()
            val active = list.filter { it.third?.optString("state") in listOf("playing", "paused") }
            if (active.isEmpty()) {
                bars.addView(TextView(this).apply { text = "Er speelt nu nergens radio of muziek."; textSize = 13f; setTextColor(0xFF8A8A8A.toInt()); setPadding(dp(4), dp(6), 0, 0) })
                return
            }
            active.forEach { (entity, room, st) ->
                val playing = isPlaying(st)
                bars.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(8), dp(8), dp(8))
                    background = GradientDrawable().apply { setColor(0xFF2A1F16.toInt()); setStroke(dp(1), 0xFF6B4320.toInt()); cornerRadius = dp(14).toFloat() }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        // Bovenste regel: de zender; onderste regel: kamer · artiest – titel
                        val station = attr(st, "media_station", "media_album_name") ?: maRadioName(st)
                        val song = listOfNotNull(attr(st, "media_artist"), attr(st, "media_title")).joinToString(" – ").ifEmpty { null }
                        addView(TextView(this@MainActivity).apply {
                            text = station ?: attr(st, "media_title") ?: "Speelt"
                            textSize = 14f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                        })
                        addView(TextView(this@MainActivity).apply {
                            text = joinNonEmpty(room, if (playing) null else "gepauzeerd", if (station != null) song else attr(st, "media_artist"))
                            textSize = 12f; setTextColor(0xFFC9A98A.toInt())
                            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                        })
                    })
                    addView(barBtn("■", "Stoppen op $room", false) {
                        thread { quietService("media_player/media_stop", JSONObject().put("entity_id", entity)) }
                        this@apply.visibility = View.GONE
                    })
                    var pp: TextView? = null
                    pp = barBtn(if (playing) "❚❚" else "▶", "Afspelen of pauzeren op $room", true) {
                        thread { quietService("media_player/media_play_pause", JSONObject().put("entity_id", entity)) }
                        pp?.let { b -> b.text = if (b.text == "▶") "❚❚" else "▶" }
                    }
                    addView(pp)
                })
            }
        }
        lateinit var tick: Runnable
        tick = Runnable {
            if (!dialog.isShowing) return@Runnable
            thread {
                val list = rooms().map { (e, n) -> Triple(e, n, stateOf(e)) }
                runOnUiThread { if (dialog.isShowing) { render(list); handler.postDelayed(tick, 3_000) } }
            }
        }
        dialog.setOnShowListener { handler.post(tick) }
        dialog.show()
    }

    /**
     * Welke speler toont wat er in de woonkamer speelt: de Denon in Music Assistant als die speelt (HEOS zelf
     * zegt dan alleen "URL Stream"), anders de HEOS-speler.
     */
    private fun woonkamerEntity(): String {
        val ma = runCatching { maDenonPlayer()?.first }.getOrNull()
        if (ma != null && stateOf(ma)?.optString("state") in listOf("playing", "paused", "buffering")) return ma
        return heosEntity()
    }

    /** Naam van de zender die Music Assistant speelt (uit de bibliotheek), aan de hand van de media-ID. */
    private fun maRadioName(st: JSONObject?): String? {
        val id = attr(st, "media_content_id") ?: return null
        return maRadioCache?.firstOrNull { it.uri == id }?.name
    }

    /** Zenders uit de bibliotheek van Music Assistant (onthouden zodat de lijst direct verschijnt). */
    @Volatile private var maRadioCache: List<SpotifyApi.Item>? = null

    /** De Denon als speler in Music Assistant (via HEOS/DLNA/AirPlay), of null. */
    private fun maDenonPlayer(): Pair<String, String>? = maPlayers().firstOrNull { (_, n) ->
        n.lowercase(NL).let { ("denon" in it || "x3800" in it || "avc" in it || "woonkamer" in it) && !isUpstairs(n) }
    }

    private fun pickRadioRoom(name: String, item: SpotifyApi.Item?) {
        val match = HEOS_STATIONS.firstOrNull { it.first.equals(name, true) }?.second ?: name
        run {
            run {
                mediaStatus.text = "Spelers zoeken…"
                thread {
                    // Alle kamers via Music Assistant (woonkamer = de Denon); lukt dat niet, woonkamer via HEOS-favorieten
                    val denon = maDenonPlayer()
                    val others = upstairsPlayers() + maPlayers().filter { (_, n) -> "denise" in n.lowercase(NL) }
                    runOnUiThread {
                        mediaStatus.text = ""
                        val rooms = listOf((denon?.first ?: "WOONKAMER") to "Woonkamer (Denon)") + others
                        val last = rooms.indexOfFirst { it.first == prefs().getString("radio_room_id", "WOONKAMER") }.coerceAtLeast(0)
                        SheetAlert(this)
                            .setTitle("$name afspelen op")
                            .setSingleChoiceItems(rooms.map { it.second }.toTypedArray(), last) { d, i ->
                                d.dismiss()
                                val (id, room) = rooms[i]
                                prefs().edit().putString("radio_room_id", id).apply()
                                if (id != "WOONKAMER") {
                                    if (item != null) playOnMa(item, id, room) else playRadioOnMa(name, id, room)
                                    if (id == denon?.first) zoneUp = false
                                } else {
                                    zoneUp = false
                                    mediaStatus.text = "$name: receiver aanzetten…"
                                    thread {
                                        prepareReceiver("HEOS Music")
                                        playHeosRadio(match, name, mediaStatus)
                                    }
                                }
                            }
                            .setNegativeButton("Annuleren", null)
                            .show()
                    }
                }
            }
        }
    }

    /** Zender via Music Assistant (radio-provider, bijv. Radio Browser of TuneIn) op een speler afspelen. */
    private fun playRadioOnMa(name: String, entity: String, room: String) {
        mediaStatus.text = "$name zoeken voor $room…"
        thread {
            val p = entity to room
            val hit = runCatching {
                val r = maCall("search", JSONObject().put("name", name).put("media_type", JSONArray().put("radio")).put("limit", 8))
                val items = maList(r, "radio")
                val words = name.lowercase(NL).split(' ').filter { it.length > 1 }
                items.firstOrNull { it.name.equals(name, true) }
                    ?: items.maxByOrNull { i -> words.count { it in i.name.lowercase(NL) } }
            }
            runOnUiThread {
                when {
                    hit.isFailure -> mediaStatus.text = "Zoeken mislukt: ${hit.exceptionOrNull()?.message}"
                    hit.getOrNull() == null -> mediaStatus.text =
                        "$name niet gevonden. Zet in Music Assistant een radio-provider aan (Radio Browser of TuneIn)."
                    else -> playOnMa(hit.getOrNull()!!, p.first, p.second)
                }
            }
        }
    }

    // ================= Films & series zoeken (TMDB) en op de tv openen =================

    private fun saveTmdbSettings() {
        prefs().edit().putString(KEY_TMDB, tmdbKeyInput.text.toString().trim()).apply()
        tmdbStatus.text = "Testen…"
        thread {
            val r = runCatching { tmdb.trending().size }
            runOnUiThread {
                tmdbStatus.text = r.exceptionOrNull()?.let { "Lukt niet: ${it.message}" } ?: "Werkt ✓"
            }
        }
    }

    private fun searchTile(second: Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.ic_search)
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
        })
        addView(TextView(this@MainActivity).apply {
            text = "Films & series"
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        setupTile(0xFF01414F.toInt(), second) { showStreamBrowser() }
    }

    /** De drie diensten: naam, TMDB-aanbieder(s), kleur, pakket op de box. */
    private class StreamSvc(val key: String, val name: String, val providers: String, val color: Int, val pkg: String?)
    private val STREAM_SVCS = listOf(
        StreamSvc("netflix", "Netflix", "8|1796", 0xFFE50914.toInt(), "com.netflix.ninja"),
        StreamSvc("prime", "Prime Video", "119", 0xFF1A98FF.toInt(), "com.amazon.amazonvideo.livingroom"),
        StreamSvc("hbo", "HBO Max", "1899|384", 0xFF2E5BFF.toInt(), "com.wbd.stream"),
        StreamSvc("videoland", "Videoland", "72", 0xFFE4007C.toInt(), "nl.rtl.videoland.v2"),
        StreamSvc("disney", "Disney+", "337", 0xFF113CCF.toInt(), "com.disney.disneyplus"),
        StreamSvc("skyshowtime", "SkyShowtime", "1773", 0xFF6A2BD9.toInt(), null),
        StreamSvc("appletv", "Apple TV+", "350", 0xFF555555.toInt(), null),
        StreamSvc("viaplay", "Viaplay", "76", 0xFFE0115F.toInt(), "com.viaplay.android"),
    )
    /** Talen die je in Films & series kunt verbergen (oorspronkelijke taal van de titel, ISO 639-1). */
    private val STREAM_LANGS = listOf("ko" to "Koreaans", "tr" to "Turks", "ja" to "Japans", "zh" to "Chinees", "hi" to "Hindi",
        "te" to "Telugu", "ta" to "Tamil", "th" to "Thais", "id" to "Indonesisch", "tl" to "Filipijns", "es" to "Spaans", "pt" to "Portugees",
        "ar" to "Arabisch", "pl" to "Pools", "fr" to "Frans", "de" to "Duits", "it" to "Italiaans")
    private fun hiddenLangs(): Set<String> = prefs().getString("stream_hide_langs", "")!!.split(',').filter { it.isNotBlank() }.toSet()
    private val GENRES_TV = listOf("Actie & avontuur" to 10759, "Komedie" to 35, "Drama" to 18, "Misdaad" to 80, "Sci-fi & fantasy" to 10765,
        "Mysterie" to 9648, "Documentaire" to 99, "Animatie" to 16, "Reality" to 10764, "Familie" to 10751, "Oorlog & politiek" to 10768)
    private val GENRES_MOVIE = listOf("Actie" to 28, "Komedie" to 35, "Drama" to 18, "Thriller" to 53, "Misdaad" to 80, "Sci-fi" to 878,
        "Horror" to 27, "Romantiek" to 10749, "Avontuur" to 12, "Fantasy" to 14, "Animatie" to 16, "Documentaire" to 99, "Familie" to 10751, "Oorlog" to 10752)
    /** Diensten zonder abonnement: wel bladeren, geen "Kijk op"-knop. */
    private val NO_SUB_SVCS = setOf("netflix", "hbo", "disney", "skyshowtime", "appletv")
    private fun svcForProvider(id: Int) = STREAM_SVCS.firstOrNull { s -> s.providers.split('|').any { it.toInt() == id } }

    /** Films & series: per dienst wat populair is, plus zoeken. Tik = details en openen op de tv. */
    private fun showStreamBrowser() {
        if (prefs().getString(KEY_TMDB, "").isNullOrBlank()) {
            SheetAlert(this)
                .setTitle("Films & series")
                .setMessage("Hiervoor is een gratis sleutel van TMDB (themoviedb.org) nodig. Vul die in via ⚙ → API's → Films & series.")
                .setPositiveButton("Naar instellingen") { _, _ -> showSettings(true); showSettingsPage(PAGE_TMDB) }
                .setNegativeButton("Annuleren", null)
                .show()
            return
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        val dialog = sheetDialog(content)
        var type = prefs().getString("stream_type", "tv") ?: "tv"
        val input = EditText(this).apply {
            hint = "Zoek een film of serie"
            setHintTextColor(0xFF777777.toInt())
            setTextColor(Color.WHITE)
            setSingleLine()
            textSize = 16f
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(20).toFloat() }
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        content.addView(input)
        // Tabjes: Overzicht + per dienst de hele catalogus
        var tab: StreamSvc? = STREAM_SVCS.firstOrNull { it.key == prefs().getString("stream_tab", "") }
        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        content.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabRow) })
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(4)) }
        content.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        val genreRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, dp(4)) }
        val genreScroll = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(genreRow) }
        content.addView(genreScroll)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var more: (() -> Unit)? = null
        content.addView(ScrollView(this).apply {
            addView(body)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.62).toInt())
            setOnScrollChangeListener { v, _, y, _, _ -> if (body.height - (y + v.height) < dp(700)) more?.invoke() }
        })
        var seq = 0
        var sort = prefs().getString("stream_sort", "pop") ?: "pop"
        var genre = 0
        fun poster(t: TmdbApi.Title, svc: StreamSvc?): View = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(104), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(10) }
            isClickable = true
            setOnClickListener { showStreamTitle(t, svc) }
            addView(ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                background = GradientDrawable().apply { setColor(0xFF1A1A1A.toInt()); cornerRadius = dp(8).toFloat() }
                layoutParams = LinearLayout.LayoutParams(dp(104), dp(156))
                t.poster?.let { loadImage(this, it) }
            })
            addView(TextView(this@MainActivity).apply {
                text = t.name
                textSize = 12f
                setTextColor(0xFFDDDDDD.toInt())
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(2), dp(4), dp(2), 0)
            })
        }
        var selectTab: (StreamSvc?) -> Unit = {}
        fun loadCatalog(svc: StreamSvc) {
            val my = ++seq
            body.removeAllViews()
            val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
            body.addView(grid)
            val status = TextView(this).apply { textSize = 13f; setTextColor(0xFF888888.toInt()); gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(16)) }
            body.addView(status)
            var page = 0; var total = 1; var loading = false
            val seen = HashSet<Int>()
            var row: LinearLayout? = null; var inRow = 0
            fun next() {
                if (loading || page >= total || my != seq) return
                loading = true; status.text = "Laden…"
                val p = page + 1
                thread {
                    val r = runCatching { tmdb.browse(type, svc.providers, sort, genre, p) }
                    runOnUiThread {
                        if (my != seq) return@runOnUiThread
                        loading = false
                        val (items, pages) = r.getOrNull() ?: run { status.text = "Mislukt: ${r.exceptionOrNull()?.message} · tik om opnieuw te proberen"; status.setOnClickListener { next() }; return@runOnUiThread }
                        page = p; total = minOf(pages, 500)
                        val hide = hiddenLangs()
                        val shown = items.filter { seen.add(it.id) && it.lang !in hide }
                        shown.forEach {
                            if (row == null || inRow == 3) {
                                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, dp(12)) }
                                grid.addView(row); inRow = 0
                            }
                            row!!.addView(poster(it, svc)); inRow++
                        }
                        status.text = when {
                            seen.isEmpty() -> "Niets gevonden bij ${svc.name}"
                            page >= total -> "Dat was alles · ${seen.size} titels"
                            else -> ""
                        }
                        if (seen.isNotEmpty() && grid.childCount == 0 && page >= total) status.text = "Niets over na het verbergen van talen"
                        // Tweede pagina meteen (scherm vol); ook doorladen als er door het taalfilter weinig overbleef
                        if (page < total && (page == 1 || shown.size < 8)) next()
                    }
                }
            }
            more = { next() }
            next()
        }
        fun loadRows() {
            val my = ++seq
            more = null
            body.removeAllViews()
            tab?.let { loadCatalog(it); return }
            for (svc in STREAM_SVCS) {
                body.addView(TextView(this).apply {
                    isClickable = true
                    setOnClickListener { selectTab(svc) }
                    text = svc.name.uppercase(NL) + "  ·  POPULAIR  ›"
                    textSize = 12f
                    letterSpacing = 0.06f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(svc.color)
                    setPadding(dp(2), dp(14), 0, dp(8))
                })
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                body.addView(android.widget.HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(row)
                })
                val wait = TextView(this).apply { text = "Laden…"; textSize = 13f; setTextColor(0xFF888888.toInt()) }
                row.addView(wait)
                thread {
                    val r = runCatching { tmdb.discover(type, svc.providers) + tmdb.discover(type, svc.providers, 2) }
                    runOnUiThread {
                        if (my != seq) return@runOnUiThread
                        row.removeAllViews()
                        val items = r.getOrNull()
                        if (items == null) { row.addView(wait.apply { text = "Mislukt: ${r.exceptionOrNull()?.message}" }); return@runOnUiThread }
                        val hide = hiddenLangs()
                        items.distinctBy { it.id }.filter { it.lang !in hide }.forEach { row.addView(poster(it, svc)) }
                    }
                }
            }
        }
        fun search(q: String) {
            val my = ++seq
            more = null
            body.removeAllViews()
            val status = TextView(this).apply { text = "Zoeken…"; textSize = 13f; setTextColor(0xFFAAAAAA.toInt()); setPadding(dp(2), dp(10), 0, dp(8)) }
            body.addView(status)
            val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            body.addView(grid)
            thread {
                val r = runCatching { tmdb.search(q) }
                runOnUiThread {
                    if (my != seq) return@runOnUiThread
                    val items = r.getOrNull()
                    if (items == null) { status.text = "Mislukt: ${r.exceptionOrNull()?.message}"; return@runOnUiThread }
                    status.text = if (items.isEmpty()) "Niets gevonden" else "${items.size} resultaten · tik voor waar het te zien is"
                    items.chunked(3).forEach { chunk ->
                        grid.addView(LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            setPadding(0, 0, 0, dp(12))
                            chunk.forEach { addView(poster(it, null)) }
                        })
                    }
                }
            }
        }
        fun chip(label: String, value: String) = TextView(this).apply {
            text = label
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(8) }
            isClickable = true
        }
        val chipSeries = chip("Series", "tv")
        val chipFilms = chip("Films", "movie")
        fun paintChips() {
            for ((c, v) in listOf(chipSeries to "tv", chipFilms to "movie")) {
                val on = v == type
                c.setTextColor(if (on) 0xFF0B2430.toInt() else Color.WHITE)
                c.background = GradientDrawable().apply { setColor(if (on) 0xFF4FC3F7.toInt() else 0xFF2A2A2A.toInt()); cornerRadius = dp(16).toFloat() }
            }
        }
        val sortChips = listOf("pop" to chip("Populair", "pop"), "new" to chip("Nieuwste", "new"), "top" to chip("Best beoordeeld", "top"))
        fun pill(c: TextView, on: Boolean, color: Int = 0xFF4FC3F7.toInt()) {
            c.setTextColor(if (on) 0xFF0B1A22.toInt() else Color.WHITE)
            c.background = GradientDrawable().apply { setColor(if (on) color else 0xFF2A2A2A.toInt()); cornerRadius = dp(16).toFloat() }
        }
        fun paintSort() { sortChips.forEach { (v, c) -> pill(c, v == sort, 0xFFB0BEC5.toInt()); c.visibility = if (tab != null) View.VISIBLE else View.GONE } }
        fun buildGenres() {
            genreRow.removeAllViews()
            genreScroll.visibility = if (tab != null) View.VISIBLE else View.GONE
            val list = listOf("Alle genres" to 0) + if (type == "tv") GENRES_TV else GENRES_MOVIE
            for ((label, id) in list) genreRow.addView(chip(label, id.toString()).apply {
                textSize = 12f
                pill(this, id == genre, 0xFFB0BEC5.toInt())
                setOnClickListener { genre = id; buildGenres(); input.setText(""); loadRows() }
            })
        }
        val langBtn = chip("", "langs").apply { textSize = 12f }
        fun paintLangBtn() {
            val n = hiddenLangs().size
            langBtn.text = if (n == 0) "🌐  Talen verbergen" else "🌐  $n talen verborgen"
            pill(langBtn, n > 0, 0xFFFFB74D.toInt())
        }
        langBtn.setOnClickListener {
            val cur = hiddenLangs()
            val checked = BooleanArray(STREAM_LANGS.size) { STREAM_LANGS[it].first in cur }
            SheetAlert(this).setTitle("Talen verbergen")
                .setMultiChoiceItems(STREAM_LANGS.map { it.second }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                .setPositiveButton("Opslaan") { _, _ ->
                    prefs().edit().putString("stream_hide_langs", STREAM_LANGS.filterIndexed { i, _ -> checked[i] }.joinToString(",") { it.first }).apply()
                    paintLangBtn(); input.setText(""); loadRows()
                }
                .setNegativeButton("Annuleren", null).show()
        }
        for ((c, v) in listOf(chipSeries to "tv", chipFilms to "movie")) {
            c.setOnClickListener {
                type = v; prefs().edit().putString("stream_type", v).apply(); paintChips()
                genre = 0; buildGenres()
                input.setText("")
                loadRows()
            }
            chips.addView(c)
        }
        chips.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(8), 1) })
        for ((v, c) in sortChips) {
            c.setOnClickListener { sort = v; prefs().edit().putString("stream_sort", v).apply(); paintSort(); input.setText(""); loadRows() }
            chips.addView(c)
        }
        val tabChips = (listOf<StreamSvc?>(null) + STREAM_SVCS).map { svc -> svc to chip(svc?.name ?: "Overzicht", svc?.key ?: "") }
        fun paintTabs() { tabChips.forEach { (svc, c) -> pill(c, svc == tab, svc?.color ?: 0xFF4FC3F7.toInt()); if (svc != null && svc == tab) c.setTextColor(Color.WHITE) } }
        selectTab = { svc ->
            tab = svc; genre = 0
            prefs().edit().putString("stream_tab", svc?.key ?: "").apply()
            paintTabs(); paintSort(); buildGenres()
            input.setText("")
            loadRows()
        }
        tabChips.forEach { (svc, c) -> c.setOnClickListener { selectTab(svc) }; tabRow.addView(c) }
        chips.addView(langBtn); paintLangBtn()
        paintChips(); paintSort(); paintTabs(); buildGenres()
        val typed = Runnable { val q = input.text.toString().trim(); if (q.isEmpty()) loadRows() else search(q) }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) {
                handler.removeCallbacks(typed)
                handler.postDelayed(typed, 450)
            }
        })
        dialog.setOnDismissListener { handler.removeCallbacks(typed) }
        dialog.show()
        loadRows()
    }
    /** Welke van mijn app-tegels hoort bij deze aanbieder (Netflix, Prime, …)? */
    private fun appForProvider(name: String): MediaApp? {
        val n = name.lowercase(NL)
        return MEDIA_APPS.firstOrNull { app ->
            val a = app.name.lowercase(NL)
            when {
                "netflix" in n -> a == "netflix"
                "prime" in n || "amazon" in n -> a.startsWith("prime")
                "viaplay" in n -> a == "viaplay"
                "nlziet" in n || "nl ziet" in n -> a == "nlziet"
                "youtube" in n -> a == "youtube"
                else -> false
            }
        }
    }

    /** Details van een titel, met per dienst een knop die hem op de tv opent. */
    private fun showStreamTitle(t: TmdbApi.Title, from: StreamSvc?) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(18))
        }
        val dialog = sheetDialog(ScrollView(this).apply { addView(content) })  // afleveringen kunnen lang worden
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val img = ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                background = GradientDrawable().apply { setColor(0xFF1A1A1A.toInt()); cornerRadius = dp(8).toFloat() }
                layoutParams = LinearLayout.LayoutParams(dp(100), dp(150)).apply { marginEnd = dp(14) }
            }
            t.poster?.let { loadImage(img, it) }
            addView(img)
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply {
                    text = t.name; textSize = 19f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                })
                addView(TextView(this@MainActivity).apply {
                    text = listOf(if (t.type == "tv") "Serie" else "Film", t.year,
                        if (t.rating > 0) "★ " + String.format(NL, "%.1f", t.rating) else "").filter { it.isNotEmpty() }.joinToString("  ·  ")
                    textSize = 13f; setTextColor(0xFF4FC3F7.toInt()); setPadding(0, dp(2), 0, dp(6))
                })
                addView(TextView(this@MainActivity).apply {
                    text = t.overview.ifEmpty { "Geen beschrijving." }
                    textSize = 13f; setTextColor(0xFFCCCCCC.toInt()); maxLines = 8
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            })
        })
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(14), 0, 0) }
        content.addView(buttons)
        val note = TextView(this).apply { textSize = 12f; setTextColor(0xFF888888.toInt()); setPadding(dp(2), dp(6), 0, 0); text = "Kijken waar het te zien is…" }
        content.addView(note)
        fun svcButton(svc: StreamSvc) { if (svc.key in NO_SUB_SVCS) return; buttons.addView(TextView(this).apply {
            text = "▶  Kijk op ${svc.name}"
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(14), dp(12), dp(14))
            background = GradientDrawable().apply { setColor(svc.color); cornerRadius = dp(14).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) }
            isClickable = true
            setOnClickListener { dialog.dismiss(); openStreamOnTv(t, svc) }
            setOnLongClickListener { svc.pkg?.let { showAppLinks(it) }; true }
        }) }
        // Komt de titel uit een dienst-rij, dan staat die knop er meteen
        from?.let { svcButton(it) }
        if (arrConfigured()) arrStatusFor(t, content, dialog)
        // Hoofdrolspelers
        val castHeader = TextView(this).apply {
            text = "HOOFDROLSPELERS"; textSize = 12f; letterSpacing = 0.06f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFF9A9A9A.toInt()); setPadding(dp(2), dp(14), 0, dp(8)); visibility = View.GONE
        }
        content.addView(castHeader)
        val castRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        content.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(castRow) })
        thread {
            val people = runCatching { tmdb.cast(t.type, t.id) }.getOrNull().orEmpty()
            runOnUiThread {
                if (people.isEmpty()) return@runOnUiThread
                castHeader.visibility = View.VISIBLE
                people.forEach { p ->
                    castRow.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(dp(78), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
                        addView(ImageView(this@MainActivity).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(32).toFloat() }
                            layoutParams = LinearLayout.LayoutParams(dp(64), dp(64))
                            p.photo?.let { loadImage(this, it) }
                        })
                        addView(TextView(this@MainActivity).apply {
                            text = p.name; textSize = 11f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; maxLines = 2
                            ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(4), 0, 0)
                        })
                        if (p.role.isNotEmpty()) addView(TextView(this@MainActivity).apply {
                            text = p.role; textSize = 10f; setTextColor(0xFF9A9A9A.toInt()); gravity = Gravity.CENTER; maxLines = 2
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        })
                    })
                }
            }
        }
        var openSvc: StreamSvc? = from
        // Serie: seizoenen en afleveringen
        if (t.type == "tv") {
            val seasonRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, dp(6)) }
            content.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(seasonRow) })
            val epList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            content.addView(epList)
            val dateFmtIn = java.text.SimpleDateFormat("yyyy-MM-dd", NL)
            val dateFmtOut = java.text.SimpleDateFormat("d MMM yyyy", NL)
            fun showSeason(n: Int, chips: List<Pair<Int, TextView>>) {
                chips.forEach { (num, c) ->
                    val on = num == n
                    c.setTextColor(if (on) 0xFF0B2430.toInt() else Color.WHITE)
                    c.background = GradientDrawable().apply { setColor(if (on) 0xFF4FC3F7.toInt() else 0xFF2A2A2A.toInt()); cornerRadius = dp(16).toFloat() }
                }
                epList.removeAllViews()
                epList.addView(TextView(this).apply { text = "Afleveringen laden…"; textSize = 13f; setTextColor(0xFF888888.toInt()) })
                thread {
                    val r = runCatching { tmdb.episodes(t.id, n) }
                    runOnUiThread {
                        epList.removeAllViews()
                        val eps = r.getOrNull()
                        if (eps.isNullOrEmpty()) {
                            epList.addView(TextView(this).apply { text = "Geen afleveringen gevonden"; textSize = 13f; setTextColor(0xFF888888.toInt()) })
                            return@runOnUiThread
                        }
                        val today = dateFmtIn.format(java.util.Date())
                        eps.forEach { e ->
                            val future = e.air.isNotEmpty() && e.air > today
                            val row = LinearLayout(this).apply {
                                orientation = LinearLayout.HORIZONTAL
                                setPadding(dp(8), dp(8), dp(8), dp(8))
                                background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(12).toFloat() }
                                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                                    .apply { bottomMargin = dp(6) }
                                alpha = if (future) 0.55f else 1f
                            }
                            row.addView(ImageView(this).apply {
                                scaleType = ImageView.ScaleType.CENTER_CROP
                                clipToOutline = true
                                background = GradientDrawable().apply { setColor(0xFF1A1A1A.toInt()); cornerRadius = dp(8).toFloat() }
                                layoutParams = LinearLayout.LayoutParams(dp(112), dp(63)).apply { marginEnd = dp(10) }
                                e.still?.let { loadImage(this, it) }
                            })
                            val desc = TextView(this).apply {
                                text = e.overview.ifEmpty { "Geen beschrijving." }
                                textSize = 12f; setTextColor(0xFFA8A8A8.toInt()); maxLines = 2
                                ellipsize = android.text.TextUtils.TruncateAt.END
                            }
                            row.addView(LinearLayout(this).apply {
                                orientation = LinearLayout.VERTICAL
                                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                                addView(TextView(this@MainActivity).apply {
                                    text = "${e.number}. ${e.name}"
                                    textSize = 14f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                                    maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                                })
                                addView(TextView(this@MainActivity).apply {
                                    val d = runCatching { dateFmtOut.format(dateFmtIn.parse(e.air)!!) }.getOrNull()
                                    text = listOfNotNull(d, if (e.runtime > 0) "${e.runtime} min" else null, if (future) "nog niet uit" else null).joinToString(" · ")
                                    textSize = 11f; setTextColor(0xFF4FC3F7.toInt()); setPadding(0, dp(2), 0, dp(2))
                                })
                                addView(desc)
                            })
                            // Tik = hele beschrijving; lang indrukken = serie openen op de tv
                            var open = false
                            row.isClickable = true
                            row.setOnClickListener { open = !open; desc.maxLines = if (open) 30 else 2 }
                            row.setOnLongClickListener {
                                openSvc?.let { svc -> dialog.dismiss(); openStreamOnTv(t, svc) }
                                true
                            }
                            epList.addView(row)
                        }
                        epList.addView(TextView(this).apply {
                            text = "Tik = hele beschrijving · lang indrukken = serie openen op de tv (de aflevering kies je daar)"
                            textSize = 11f; setTextColor(0xFF777777.toInt()); setPadding(dp(2), dp(4), 0, 0)
                        })
                    }
                }
            }
            thread {
                val seasons = runCatching { tmdb.seasons(t.id) }.getOrNull().orEmpty()
                runOnUiThread {
                    if (seasons.isEmpty()) return@runOnUiThread
                    val chips = seasons.map { se ->
                        se.number to TextView(this).apply {
                            text = if (se.number == 0) "Specials" else "Seizoen ${se.number}"
                            textSize = 13f; setTypeface(typeface, Typeface.BOLD)
                            setPadding(dp(14), dp(7), dp(14), dp(7))
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                                .apply { marginEnd = dp(8) }
                        }
                    }
                    chips.forEach { (n, c) -> c.setOnClickListener { showSeason(n, chips) }; seasonRow.addView(c) }
                    showSeason(seasons.first().number, chips)
                }
            }
        }
        dialog.show()
        thread {
            val ids = runCatching { tmdb.providerIds(t) }.getOrNull()
            runOnUiThread {
                if (ids == null) { note.text = "Kon niet ophalen waar het te zien is"; return@runOnUiThread }
                val svcs = ids.mapNotNull { svcForProvider(it) }.distinct()
                if (openSvc == null) openSvc = svcs.firstOrNull()
                svcs.filter { it != from }.forEach { svcButton(it) }
                val all = (svcs + listOfNotNull(from)).distinct()
                val watchable = all.filter { it.key !in NO_SUB_SVCS }
                val noSub = all.filter { it.key in NO_SUB_SVCS }
                note.text = when {
                    watchable.isEmpty() && noSub.isNotEmpty() -> "Alleen te zien op ${noSub.joinToString(" en ") { it.name }} (geen abonnement)."
                    watchable.isEmpty() -> "Niet bij ${STREAM_SVCS.filter { it.key !in NO_SUB_SVCS }.joinToString(", ") { it.name }}. Zoeken op de tv kan wel:"
                    else -> "De app opent de titel direct als het ID bekend is, anders zoekt hij hem op in de app."
                }
                if (watchable.isEmpty() && noSub.isEmpty()) content.addView(sheetRow("🔍   Zoeken op de tv (Google TV)", 0xFF18BCF2.toInt(), dark = true) {
                    dialog.dismiss(); searchOnTv(t.name, null)
                })
            }
        }
    }

    /** ADB-opdracht op de GoogleTV-box en het antwoord lezen (attribuut adb_response). Blokkeert. */
    private fun adbAsk(cmd: String): String {
        quietService("androidtv/adb_command", JSONObject().put("entity_id", MEDIA_ADB).put("command", cmd))
        Thread.sleep(1_200)
        return attr(stateOf(MEDIA_ADB), "adb_response").orEmpty()
    }

    /** Diagnose: welke links/zoekacties de app van een dienst op de box zegt te begrijpen. */
    private fun showAppLinks(pkg: String) {
        mediaStatus.text = "Links van $pkg opvragen…"
        thread {
            val out = runCatching {
                adbAsk("dumpsys package $pkg | grep -iE 'Scheme:|Authority:|Path|SEARCH|VIEW' | sort -u | head -60")
            }.getOrElse { "Mislukt: ${it.message}" }
            runOnUiThread {
                SheetAlert(this)
                    .setTitle(pkg)
                    .setMessage(out.ifBlank { "Geen antwoord van de box (staat ADB aan?)" })
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    /**
     * Titel openen in de app van de dienst op de GoogleTV-box. Eerst het ID bij de dienst zoeken (Wikidata);
     * gevonden: rechtstreeks naar de titel. Anders: zoeken in die app (of in Google TV).
     */
    private fun openStreamOnTv(t: TmdbApi.Title, svc: StreamSvc) {
        mediaStatus.text = "${t.name} openen op ${svc.name}…"
        thread { prepareWatching(SOURCE_APPS) }
        thread {
            quietService("remote/turn_on", JSONObject().put("entity_id", MEDIA_REMOTE))
            val id = runCatching { tmdb.serviceIds(t)[svc.key] }.getOrNull()?.replace(Regex("[^A-Za-z0-9._-]"), "")
            val q = t.name.replace(Regex("[\\\\'\"`$;&|<>()]"), " ").replace(Regex("\\s+"), " ").trim()
            val direct = !id.isNullOrEmpty()
            val cmd = when (svc.key) {
                "netflix" -> if (direct) "am start -a android.intent.action.VIEW -d 'https://www.netflix.com/title/$id?source=30' com.netflix.ninja"
                    else "am start -a android.intent.action.VIEW -d 'https://www.netflix.com/search?q=${Uri.encode(q)}' com.netflix.ninja"
                "prime" -> if (direct) {
                    val param = if (id!!.startsWith("amzn1.")) "gti" else "asin"
                    "am start -a android.intent.action.VIEW -d 'https://app.primevideo.com/detail?$param=$id' ${svc.pkg}"
                } else "am start -a android.search.action.GLOBAL_SEARCH --es query '$q'"
                // Videoland: eerst de app zelf openen, dan (als de app dat kent) de titel of het zoekscherm erin
                "videoland" -> if (direct) "am start -a android.intent.action.VIEW -d 'https://v2.videoland.com/$id' ${svc.pkg}" else ""
                else -> "am start -a android.search.action.GLOBAL_SEARCH --es query '$q'"
            }
            Thread.sleep(600)
            fun adb(c: String) = quietService("androidtv/adb_command", JSONObject().put("entity_id", MEDIA_ADB).put("command", c))
            var how = ""
            if (svc.key == "videoland") {
                if (cmd.isNotEmpty()) { adb(cmd); how = "ok" }   // titel-ID bekend: rechtstreeks
                else {
                    // Zoekscherm van Videoland openen (pad dat de app kent), dan zelf de titel intypen:
                    // ▲ naar de zoekbalk, ▶ (vanaf de microfoon) en OK, tekst, Enter, ▼ naar het eerste resultaat, OK
                    adb("am start -a android.intent.action.VIEW -d 'https://v2.videoland.com/zoeken' ${svc.pkg}")
                    Thread.sleep(3_500)
                    adb("input keyevent 19 && sleep 0.3 && input keyevent 22 && sleep 0.3 && input keyevent 23")
                    Thread.sleep(1_000)
                    val typed = java.text.Normalizer.normalize(q, java.text.Normalizer.Form.NFD).replace(Regex("[^A-Za-z0-9 ]"), " ").trim().replace(Regex(" +"), "%s")
                    adb("input text '$typed' && sleep 0.4 && input keyevent 66")
                    Thread.sleep(2_000)
                    adb("input keyevent 20 && sleep 0.4 && input keyevent 23")
                    // Titelpagina: Afspelen staat geselecteerd → bevestigen
                    Thread.sleep(2_500)
                    adb("input keyevent 23")
                    how = "ok"
                }
            } else adb(cmd)
            if (svc.key == "prime") {
                // Prime Video toont bij elke link "Wie kijkt er?": profiel kiezen (OK), link opnieuw,
                // en het profielscherm dat dan wéér komt ook met OK bevestigen → titelpagina
                Thread.sleep(5_000)
                adb("input keyevent 23")
                Thread.sleep(3_500)
                adb(cmd)
                Thread.sleep(5_000)
                adb("input keyevent 23")
            }
            if (svc.key == "netflix" && direct) {
                // Netflix staat op de titelpagina met Afspelen geselecteerd: bevestigen
                Thread.sleep(3_000)
                adb("input keyevent 23")
            }
            runOnUiThread {
                mediaStatus.text = when {
                    direct -> "${t.name} staat open in ${svc.name}"
                    svc.key == "videoland" && how == "ok" -> "Videoland: ${t.name} opgezocht"
                    svc.key == "videoland" -> "Videoland staat open; zoeken lukte niet (houd de Videoland-knop lang ingedrukt voor diagnose)"
                    else -> "${t.name}: opgezocht op de tv (geen direct ID bekend)"
                }
                handler.postDelayed({ refreshMedia() }, 2_500)
            }
        }
    }
    /**
     * Titel op de tv zoeken: tv, receiver en box aan; dan via ADB het zoeken van Google TV met de titel.
     * Met [app]: eerst die app openen (zo zie je meteen de juiste dienst), daarna zoeken.
     */
    private fun searchOnTv(title: String, app: MediaApp?) {
        val q = title.replace(Regex("[\\\\'\"`$;&|<>()]"), " ").replace(Regex("\\s+"), " ").trim()
        mediaStatus.text = "\"$title\" zoeken op de tv…"
        thread { prepareWatching(SOURCE_APPS) }
        thread {
            quietService("remote/turn_on", JSONObject().put("entity_id", MEDIA_REMOTE))
            Thread.sleep(1_500)
            val cmd = if (app?.pkg == "com.netflix.ninja")
                // Netflix: rechtstreeks het zoekscherm van Netflix met de titel
                "am start -a android.intent.action.VIEW -d 'https://www.netflix.com/search?q=${Uri.encode(q)}' com.netflix.ninja"
            else
                "am start -a android.search.action.GLOBAL_SEARCH --es query '$q'"
            quietService("androidtv/adb_command", JSONObject().put("entity_id", MEDIA_ADB).put("command", cmd))
            runOnUiThread {
                mediaStatus.text = "\"$title\" staat klaar op de tv"
                handler.postDelayed({ refreshMedia() }, 2_500)
            }
        }
    }

    // ================= Bibliotheek: Sonarr + Radarr, afspelen via Kodi =================

    private val sonarr by lazy { ArrApi({ prefs().getString("arr_sonarr_url", "") ?: "" }, { prefs().getString("arr_sonarr_key", "") ?: "" }, 8989) }
    private val radarr by lazy { ArrApi({ prefs().getString("arr_radarr_url", "") ?: "" }, { prefs().getString("arr_radarr_key", "") ?: "" }, 7878) }
    private fun arrConfigured() = sonarr.configured() || radarr.configured()

    /** Tegel "Series & Films": Kodi-logo (de bestaande afbeelding) met de tekst eronder. */
    private fun libraryTile(second: Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.logo_kodi)
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(30))
            contentDescription = "Kodi"
        })
        addView(TextView(this@MainActivity).apply {
            text = "Series & Films"
            textSize = 12f
            setTextColor(0xFF18BCF2.toInt())
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, 0)
        })
        setupTile(0xFF131313.toInt(), second) { showLibrary() }
        background = GradientDrawable().apply { setColor(0xFF131313.toInt()); cornerRadius = dp(16).toFloat(); setStroke(dp(2), 0xFF18BCF2.toInt()) }
    }

    /** Adres + sleutel van Sonarr en Radarr invullen (blijft alleen op dit toestel). */
    private fun showArrSettings(onSaved: () -> Unit) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        fun field(hint: String, key: String, secret: Boolean) = EditText(this).apply {
            this.hint = hint
            setText(prefs().getString(key, ""))
            setSingleLine()
            if (secret) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            box.addView(this)
        }
        fun label(t: String) = box.addView(TextView(this).apply { text = t; setPadding(0, dp(12), 0, 0); setTypeface(typeface, Typeface.BOLD) })
        label("Sonarr")
        val su = field("Adres, bijv. 192.168.50.10:8989", "arr_sonarr_url", false)
        val sk = field("API-sleutel (Settings → General)", "arr_sonarr_key", true)
        label("Radarr")
        val ru = field("Adres, bijv. 192.168.50.10:7878", "arr_radarr_url", false)
        val rk = field("API-sleutel (Settings → General)", "arr_radarr_key", true)
        val status = TextView(this).apply { setPadding(0, dp(10), 0, 0) }
        box.addView(status)
        val d = SheetAlert(this)
            .setTitle("Sonarr & Radarr")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Opslaan en testen", null)
            .setNegativeButton("Sluiten", null)
            .show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            prefs().edit()
                .putString("arr_sonarr_url", su.text.toString().trim()).putString("arr_sonarr_key", sk.text.toString().trim())
                .putString("arr_radarr_url", ru.text.toString().trim()).putString("arr_radarr_key", rk.text.toString().trim())
                .remove("arr_map").remove("arr_map_tv").apply()
            status.text = "Testen…"
            thread {
                fun t(a: ArrApi) = if (!a.configured()) "niet ingevuld" else runCatching { "werkt ✓ (v${a.ping()})" }.getOrElse { "lukt niet: ${it.message}" }
                val msg = "Sonarr: ${t(sonarr)}\nRadarr: ${t(radarr)}"
                runOnUiThread { status.text = msg; onSaved() }
            }
        }
    }

    // ---- Pad van Sonarr/Radarr → pad in Kodi (automatisch gevonden via mapnamen) ----

    @Volatile private var arrRoots: List<String>? = null

    private fun arrRootFolders(): List<String> {
        arrRoots?.let { return it }
        val r = (listOf(sonarr, radarr).filter { it.configured() }.flatMap { a ->
            runCatching { a.arr("/rootfolder") }.getOrNull()?.let { arr -> (0 until arr.length()).map { arr.getJSONObject(it).optString("path") } }.orEmpty()
        }).filter { it.isNotEmpty() }.map { it.replace('\\', '/').trimEnd('/') + "/" }.sortedByDescending { it.length }
        arrRoots = r
        return r
    }

    /** Vertaalt bijv. /tv/Yellowstone/Season 5/x.mkv naar smb://…/series/Yellowstone/Season 5/x.mkv. Blokkeert. */
    private fun kodiPathFor(arrPath: String): String? {
        val p = arrPath.replace('\\', '/')
        val root = arrRootFolders().firstOrNull { p.startsWith(it) } ?: (p.substringBeforeLast('/').substringBeforeLast('/') + "/")
        val rel = p.removePrefix(root)
        val mapKey = if (kodiOnTv) "arr_map_tv" else "arr_map"
        val map = runCatching { JSONObject(prefs().getString(mapKey, "{}") ?: "{}") }.getOrDefault(JSONObject())
        map.optString(root).takeIf { it.isNotEmpty() }?.let { return it + rel }
        if (!kodiConfigured()) return null
        val first = rel.substringBefore('/')
        val candidates = (runCatching { kodiRoot() }.getOrNull().orEmpty() + runCatching { kodi.sources() }.getOrNull().orEmpty())
            .filter { it.isDir }.distinctBy { it.file.trimEnd('/') }
        for (c in candidates) {
            val items = runCatching { kodi.list(c.file) }.getOrNull() ?: continue
            if (items.any { it.isDir && it.file.trimEnd('/').substringAfterLast('/').equals(first, true) }) {
                val base = c.file.trimEnd('/') + "/"
                map.put(root, base)
                prefs().edit().putString(mapKey, map.toString()).apply()
                return base + rel
            }
        }
        return null
    }

    /** Bestand via Kodi afspelen (met kijkstatus/verder kijken). */
    private fun playArrFile(arrPath: String, label: String, onStarted: () -> Unit) {
        // Waar: de keuze bovenin de Bibliotheek / Kodi ("Kodi op GoogleTV-box | Kodi op TV+ woonkamer")
        if (!kodiTvConfigured()) kodiOnTv = false
        playArrFileOn(arrPath, label, onStarted)
    }

    /** Keuzebalk: Kodi op de GoogleTV-box of op de TV+-ontvanger in de woonkamer. */
    private fun kodiTargetBar(onChange: () -> Unit): View {
        if (!kodiTvConfigured()) return TextView(this).apply {
            text = "Kodi op de TV+ woonkamer gebruiken? Vul het wachtwoord in via ⚙ → API's → Kodi op TV+ woonkamer ›"
            textSize = 12f; setTextColor(0xFF8FB8C6.toInt()); setPadding(dp(2), dp(8), dp(2), dp(4))
            isClickable = true; setOnClickListener { showKodiTvSettings() }
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply { setColor(0xFF121212.toInt()); cornerRadius = dp(14).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10); bottomMargin = dp(4) }
        }
        val opts = listOf(false to "GoogleTV-box", true to "TV+ woonkamer")
        fun paint() {
            for (i in 0 until bar.childCount) {
                val v = bar.getChildAt(i) as TextView
                val on = opts[i].first == kodiOnTv
                v.setTextColor(if (on) 0xFF0B2430.toInt() else Color.WHITE)
                (v.background as GradientDrawable).setColor(if (on) 0xFF18BCF2.toInt() else Color.TRANSPARENT)
            }
        }
        opts.forEach { (tv, name) ->
            bar.addView(TextView(this).apply {
                text = name; textSize = 13f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
                setPadding(dp(6), dp(9), dp(6), dp(9))
                background = GradientDrawable().apply { cornerRadius = dp(11).toFloat() }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                isClickable = true
                setOnClickListener { if (kodiOnTv != tv) { kodiOnTv = tv; paint(); onChange() } }
            })
        }
        paint()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply { text = "Afspelen met Kodi op"; textSize = 12f; setTextColor(0xFF9A9A9A.toInt()); setPadding(dp(2), dp(8), 0, 0) })
            addView(bar)
        }
    }

    private fun playArrFileOn(arrPath: String, label: String, onStarted: () -> Unit) {
        mediaStatus.text = "$label zoeken in Kodi (${if (kodiOnTv) "TV+ woonkamer" else "GoogleTV-box"})…"
        // Kodi alvast opstarten terwijl we het bestand opzoeken en eventueel "verder kijken?" vragen
        if (System.currentTimeMillis() - kodiLaunchAt > 20_000) kodiLaunch()
        thread {
            val kp = runCatching { kodiPathFor(arrPath) }.getOrNull()
            // Hervatpunt eerst uit de gedeelde bibliotheek op de NAS (direct, ook als Kodi nog opstart)
            val nas = nasWatchedEntry(arrPath)
            val e = kp?.let { f ->
                if (nas != null) KodiApi.Entry(label, f, false, nas.played, nas.resumeSec, nas.totalSec)
                else runCatching { kodi.details(KodiApi.Entry(label, f, false, false, 0.0, 0.0)) }.getOrElse { KodiApi.Entry(label, f, false, false, 0.0, 0.0) }
            }
            runOnUiThread {
                if (e == null) { mediaStatus.text = "Kan $label niet vinden in de Kodi-bronnen"; return@runOnUiThread }
                kodiPlay(KodiApi.Entry(label, e.file, false, e.played, e.resumeSec, e.totalSec), onStarted)
            }
        }
    }

    // ---- Het overzicht ----

    private fun showLibrary() {
        if (!arrConfigured()) { showArrSettings { if (arrConfigured()) showLibrary() }; return }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(16)) }
        val dialog = sheetDialog(content)
        val disk = TextView(this).apply { textSize = 12f; setTextColor(0xFFA8A8A8.toInt()) }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = "Bibliotheek"; textSize = 20f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(disk)
            addView(TextView(this@MainActivity).apply {
                text = "⚙"; textSize = 20f; setTextColor(0xFFB0B0B0.toInt()); setPadding(dp(14), dp(4), dp(4), dp(4))
                isClickable = true
                setOnClickListener { dialog.dismiss(); showArrSettings { } }
            })
        })
        content.addView(kodiTargetBar { })
        val diskBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply { setColor(0xFF333333.toInt()); cornerRadius = dp(3).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6)).apply { topMargin = dp(8) }
            visibility = View.GONE
        }
        content.addView(diskBar)
        val searchInput = EditText(this).apply {
            hint = "Zoek een nieuwe film of serie"
            setHintTextColor(0xFF777777.toInt())
            setTextColor(Color.WHITE)
            setSingleLine()
            textSize = 15f
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(20).toFloat() }
            setPadding(dp(16), dp(9), dp(16), dp(9))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        }
        content.addView(searchInput)
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, dp(4)) }
        content.addView(tabs)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(ScrollView(this).apply {
            addView(body)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.64).toInt())
        })
        if (kodiConfigured() || kodiTvConfigured() || (prefs().getString(KEY_KODI_PASS, "") ?: "").isNotEmpty()) content.addView(kodiMiniBar(dialog))
        var seq = 0
        fun header(t: String) = body.addView(TextView(this).apply {
            text = t.uppercase(NL); textSize = 12f; letterSpacing = 0.06f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFFCCCCCC.toInt()); setPadding(dp(2), dp(14), 0, dp(8))
        })
        fun note(t: String) = body.addView(TextView(this).apply { text = t; textSize = 13f; setTextColor(0xFF888888.toInt()); setPadding(dp(2), 0, 0, dp(4)) })
        fun badge(kind: String) = TextView(this).apply {
            text = if (kind == "s") "SONARR" else "RADARR"
            textSize = 9f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (kind == "s") 0xFF06222C.toInt() else 0xFF2B1E00.toInt())
            setPadding(dp(5), dp(1), dp(5), dp(1))
            background = GradientDrawable().apply { setColor(if (kind == "s") 0xFF35C5F4.toInt() else 0xFFFFC230.toInt()); cornerRadius = dp(5).toFloat() }
        }
        fun row(kind: String, title: String, sub: String, poster: String?, progress: Float?, onTap: (() -> Unit)?) {
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(9), dp(10), dp(9))
                background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(12).toFloat() }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                addView(ImageView(this@MainActivity).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                    background = GradientDrawable().apply { setColor(0xFF1A1A1A.toInt()); cornerRadius = dp(5).toFloat() }
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(54)).apply { marginEnd = dp(10) }
                    poster?.let { loadImage(this, it) }
                })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        addView(badge(kind))
                        addView(TextView(this@MainActivity).apply {
                            text = title; textSize = 14f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(6), 0, 0, 0)
                        })
                    })
                    if (progress != null) addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        background = GradientDrawable().apply { setColor(0xFF3A3A3A.toInt()); cornerRadius = dp(2).toFloat() }
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)).apply { topMargin = dp(6); bottomMargin = dp(4) }
                        addView(View(this@MainActivity).apply {
                            background = GradientDrawable().apply { setColor(if (kind == "s") 0xFF35C5F4.toInt() else 0xFFFFC230.toInt()); cornerRadius = dp(2).toFloat() }
                        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, progress + 0.0001f))
                        addView(View(this@MainActivity), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - progress + 0.0001f))
                    })
                    addView(TextView(this@MainActivity).apply { text = sub; textSize = 12f; setTextColor(0xFFA8A8A8.toInt()); setPadding(0, dp(2), 0, 0) })
                })
                if (onTap != null) { isClickable = true; setOnClickListener { onTap() } }
            })
        }
        val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        fun parseIso(s: String): Long? = runCatching { iso.parse(s.substringBefore('.').removeSuffix("Z") + "Z")?.time }.getOrNull()
        val dayFmt = java.text.SimpleDateFormat("EEE d MMM", NL)
        val hmFmt = java.text.SimpleDateFormat("HH:mm", NL)
        fun ep(e: JSONObject?) = if (e == null) "" else "S%02dE%02d".format(e.optInt("seasonNumber"), e.optInt("episodeNumber"))

        fun overview() {
            val my = ++seq
            body.removeAllViews()
            note("Laden…")
            thread {
                val qS = if (sonarr.configured()) runCatching { sonarr.records("/queue?pageSize=50&includeSeries=true&includeEpisode=true") }.getOrNull() else null
                val qR = if (radarr.configured()) runCatching { radarr.records("/queue?pageSize=50&includeMovie=true") }.getOrNull() else null
                val hS = if (sonarr.configured()) runCatching { sonarr.records("/history?pageSize=40&sortKey=date&sortDirection=descending&eventType=3&includeSeries=true&includeEpisode=true") }.getOrNull() else null
                val hR = if (radarr.configured()) runCatching { radarr.records("/history?pageSize=20&sortKey=date&sortDirection=descending&eventType=3&includeMovie=true") }.getOrNull() else null
                val now = System.currentTimeMillis()
                val start = iso.format(java.util.Date(now - 6 * 3_600_000L))
                val end = iso.format(java.util.Date(now + 8 * 86_400_000L))
                val cS = if (sonarr.configured()) runCatching { sonarr.arr("/calendar?start=$start&end=$end&includeSeries=true") }.getOrNull() else null
                val cR = if (radarr.configured()) runCatching { radarr.arr("/calendar?start=$start&end=$end") }.getOrNull() else null
                val dk = (if (sonarr.configured()) runCatching { sonarr.arr("/diskspace") }.getOrNull() else null)
                    ?: (if (radarr.configured()) runCatching { radarr.arr("/diskspace") }.getOrNull() else null)
                val err = listOfNotNull(
                    if (sonarr.configured() && qS == null && hS == null) "Sonarr niet bereikbaar" else null,
                    if (radarr.configured() && qR == null && hR == null) "Radarr niet bereikbaar" else null,
                )
                runOnUiThread {
                    if (my != seq) return@runOnUiThread
                    body.removeAllViews()
                    err.forEach { note("⚠ $it (⚙ om te controleren)") }
                    // Schijfruimte: de grootste schijf
                    dk?.let { arr ->
                        val d = (0 until arr.length()).map { arr.getJSONObject(it) }.maxByOrNull { it.optLong("totalSpace") }
                        if (d != null && d.optLong("totalSpace") > 0) {
                            val free = d.optLong("freeSpace"); val tot = d.optLong("totalSpace")
                            disk.text = String.format(NL, "%.1f TB vrij", free / 1e12)
                            val used = (1f - free.toFloat() / tot).coerceIn(0f, 1f)
                            diskBar.removeAllViews()
                            diskBar.addView(View(this).apply { background = GradientDrawable().apply { setColor(if (used > 0.9f) 0xFFE57000.toInt() else 0xFF7E9BAA.toInt()); cornerRadius = dp(3).toFloat() } },
                                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, used + 0.0001f))
                            diskBar.addView(View(this), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - used + 0.0001f))
                            diskBar.visibility = View.VISIBLE
                        }
                    }
                    // Downloaden
                    val queue = ArrayList<Triple<String, JSONObject, String>>()
                    qS?.let { a -> for (i in 0 until a.length()) queue.add(Triple("s", a.getJSONObject(i), "")) }
                    qR?.let { a -> for (i in 0 until a.length()) queue.add(Triple("r", a.getJSONObject(i), "")) }
                    header("Bezig met downloaden · ${queue.size}")
                    if (queue.isEmpty()) note("Niets in de wachtrij")
                    queue.forEach { (k, q, _) ->
                        val size = q.optDouble("size", 0.0); val left = q.optDouble("sizeleft", 0.0)
                        val frac = if (size > 0) ((size - left) / size).toFloat().coerceIn(0f, 1f) else 0f
                        val title = if (k == "s") "${q.optJSONObject("series")?.optString("title") ?: q.optString("title")} · ${ep(q.optJSONObject("episode"))}"
                            else q.optJSONObject("movie")?.let { "${it.optString("title")} (${it.optInt("year")})" } ?: q.optString("title")
                        val tl = q.optString("timeleft").takeIf { it.isNotEmpty() && it != "null" }?.let { t ->
                            val p = t.split(':'); runCatching { val h = p[0].substringAfterLast('.').toInt(); val m = p[1].toInt(); if (h > 0) "nog $h u $m min" else "nog $m min" }.getOrNull()
                        }
                        val st = q.optString("trackedDownloadState").ifEmpty { q.optString("status") }
                        row(k, title, listOfNotNull("${(frac * 100).toInt()}%", tl, st.takeIf { it.isNotEmpty() && it != "downloading" }).joinToString(" · "),
                            ArrApi.poster(q.optJSONObject(if (k == "s") "series" else "movie")), frac, null)
                    }
                    // Net binnen
                    header("Net binnen · tik = afspelen op Kodi")
                    val recent = ArrayList<Pair<Long, () -> Unit>>()
                    var shown = 0
                    val seen = HashSet<String>()
                    fun addRecent(k: String, h: JSONObject) {
                        val path = h.optJSONObject("data")?.optString("importedPath").orEmpty()
                        val title: String; val poster: String?
                        if (k == "s") {
                            val s = h.optJSONObject("series"); val e = h.optJSONObject("episode")
                            title = "${s?.optString("title").orEmpty()} · ${ep(e)}"; poster = ArrApi.poster(s)
                        } else {
                            val m = h.optJSONObject("movie")
                            title = m?.let { "${it.optString("title")} (${it.optInt("year")})" } ?: h.optString("sourceTitle"); poster = ArrApi.poster(m)
                        }
                        if (!seen.add(title) || shown >= 12) return
                        shown++
                        val t = parseIso(h.optString("date"))
                        val ago = t?.let { val d = (now - it) / 86_400_000L; when (d) { 0L -> "vandaag"; 1L -> "gisteren"; else -> "$d dagen geleden" } }.orEmpty()
                        row(k, title, ago, poster, null, if (path.isNotEmpty()) ({ playArrFile(path, title) { dialog.dismiss() } }) else null)
                    }
                    val all = ArrayList<Pair<String, JSONObject>>()
                    hS?.let { a -> for (i in 0 until a.length()) all.add("s" to a.getJSONObject(i)) }
                    hR?.let { a -> for (i in 0 until a.length()) all.add("r" to a.getJSONObject(i)) }
                    all.sortedByDescending { parseIso(it.second.optString("date")) ?: 0L }.forEach { (k, h) -> addRecent(k, h) }
                    if (shown == 0) note("Nog niets binnengekomen")
                    // Komt eraan
                    header("Komt eraan")
                    val upcoming = ArrayList<Triple<Long, String, Pair<String, String?>>>()
                    cS?.let { a -> for (i in 0 until a.length()) { val e = a.getJSONObject(i)
                        if (e.optBoolean("hasFile")) continue
                        val t = parseIso(e.optString("airDateUtc")) ?: continue
                        upcoming.add(Triple(t, "s", "${e.optJSONObject("series")?.optString("title").orEmpty()} · ${ep(e)}" to ArrApi.poster(e.optJSONObject("series"))))
                    } }
                    cR?.let { a -> for (i in 0 until a.length()) { val m = a.getJSONObject(i)
                        if (m.optBoolean("hasFile")) continue
                        val t = listOf("digitalRelease", "physicalRelease", "inCinemas").mapNotNull { k -> parseIso(m.optString(k)) }.filter { it >= now - 86_400_000L }.minOrNull() ?: continue
                        upcoming.add(Triple(t, "r", "${m.optString("title")} (${m.optInt("year")})" to ArrApi.poster(m)))
                    } }
                    if (upcoming.isEmpty()) note("Niets gepland deze week")
                    upcoming.sortedBy { it.first }.forEach { (t, k, tp) ->
                        val d = java.util.Date(t)
                        row(k, tp.first, (if (k == "s") "${dayFmt.format(d)} · ${hmFmt.format(d)}" else "${dayFmt.format(d)} · digitaal uit"), tp.second, null, null)
                    }
                }
            }
        }

        // Posters: op de tablet 5 per rij; hoogte altijd in posterverhouding 2:3 zodat er niets wordt afgekapt
        val cols = if (isTablet) 5 else 3
        val sheetDp = if (isTablet) minOf(resources.configuration.screenWidthDp, 720) else resources.configuration.screenWidthDp
        val posterH = (((sheetDp - 32) / cols - 8) * 1.5f).toInt().coerceIn(120, 260)
        fun grid(items: List<JSONObject>, onTap: (JSONObject) -> Unit, onLong: ((JSONObject) -> Unit)? = null, sub: (JSONObject) -> String) {
            items.chunked(cols).forEach { chunk ->
                body.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, dp(12))
                    chunk.forEach { o ->
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
                            isClickable = true
                            setOnClickListener { onTap(o) }
                            if (onLong != null) setOnLongClickListener { onLong(o); true }
                            addView(ImageView(this@MainActivity).apply {
                                scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                                background = GradientDrawable().apply { setColor(0xFF1A1A1A.toInt()); cornerRadius = dp(8).toFloat() }
                                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(posterH))
                                ArrApi.poster(o)?.let { loadImage(this, it) }
                            })
                            addView(TextView(this@MainActivity).apply {
                                text = o.optString("title"); textSize = 12f; setTextColor(0xFFDDDDDD.toInt()); maxLines = 2
                                ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(2), dp(4), dp(2), 0)
                            })
                            addView(TextView(this@MainActivity).apply { text = sub(o); textSize = 11f; setTextColor(0xFF9A9A9A.toInt()); setPadding(dp(2), 0, 0, 0) })
                        })
                    }
                    repeat(cols - chunk.size) { addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f).apply { marginEnd = dp(8) }) }
                })
            }
        }
        fun seriesList() {
            val my = ++seq
            body.removeAllViews(); note("Laden…")
            thread {
                val r = runCatching { sonarr.arr("/series") }
                runOnUiThread {
                    if (my != seq) return@runOnUiThread
                    body.removeAllViews()
                    val a = r.getOrNull() ?: run { note("Sonarr: ${r.exceptionOrNull()?.message}"); return@runOnUiThread }
                    val items = (0 until a.length()).map { a.getJSONObject(it) }.sortedBy { it.optString("sortTitle", it.optString("title")) }
                    grid(items, { s -> showArrSeries(s) }, { s -> arrManage("s", s) { seriesList() } }) { s ->
                        val st = s.optJSONObject("statistics")
                        val have = st?.optInt("episodeFileCount") ?: 0; val tot = st?.optInt("episodeCount") ?: 0
                        if (tot > have) "$have/$tot · ${tot - have} ontbreken" else "$have afl."
                    }
                }
            }
        }
        fun movieList() {
            val my = ++seq
            body.removeAllViews(); note("Laden…")
            thread {
                val r = runCatching { radarr.arr("/movie") }
                runOnUiThread {
                    if (my != seq) return@runOnUiThread
                    body.removeAllViews()
                    val a = r.getOrNull() ?: run { note("Radarr: ${r.exceptionOrNull()?.message}"); return@runOnUiThread }
                    val items = (0 until a.length()).map { a.getJSONObject(it) }
                        .sortedWith(compareBy<JSONObject>({ if (it.optBoolean("hasFile")) 0 else 1 }, { it.optString("sortTitle", it.optString("title")) }))
                    grid(items, { m -> showArrMovie(m) }, { m -> arrManage("r", m) { movieList() } }) { m -> "${m.optInt("year")} · ${if (m.optBoolean("hasFile")) "binnen" else "ontbreekt"}" }
                }
            }
        }
        fun lookup(q: String) {
            val my = ++seq
            body.removeAllViews(); note("Zoeken naar \"$q\"…")
            thread {
                val enc = Uri.encode(q)
                val sr = if (sonarr.configured()) runCatching { sonarr.arr("/series/lookup?term=$enc") } else null
                val mr = if (radarr.configured()) runCatching { radarr.arr("/movie/lookup?term=$enc") } else null
                runOnUiThread {
                    if (my != seq) return@runOnUiThread
                    body.removeAllViews()
                    fun section(title: String, kind: String, r: Result<JSONArray>?) {
                        if (r == null) return
                        header(title)
                        val a = r.getOrNull() ?: run { note("Mislukt: ${r.exceptionOrNull()?.message}"); return }
                        val items = (0 until minOf(a.length(), 18)).map { a.getJSONObject(it) }
                        if (items.isEmpty()) { note("Niets gevonden"); return }
                        grid(items, { o -> showLookupDetail(kind, o) { dialog.dismiss() } }) { o ->
                            listOfNotNull(o.optInt("year").takeIf { it > 0 }?.toString(),
                                if (o.optInt("id") > 0) "✓ in bibliotheek" else "＋ toevoegen").joinToString(" · ")
                        }
                    }
                    section("Series (Sonarr)", "s", sr)
                    section("Films (Radarr)", "r", mr)
                }
            }
        }
        var lastTab = 0
        val tabNames = listOfNotNull("Overzicht", if (sonarr.configured()) "Series" else null, if (radarr.configured()) "Films" else null,
            if (kodiConfigured()) "Mappen" else null)
        val tabViews = ArrayList<TextView>()
        fun select(i: Int) {
            tabViews.forEachIndexed { j, v ->
                v.setTextColor(if (i == j) 0xFF0B2430.toInt() else Color.WHITE)
                v.background = GradientDrawable().apply { setColor(if (i == j) 0xFF4FC3F7.toInt() else 0xFF2A2A2A.toInt()); cornerRadius = dp(16).toFloat() }
            }
            lastTab = i
            when (tabNames[i]) { "Series" -> seriesList(); "Films" -> movieList(); else -> overview() }
        }
        tabNames.forEachIndexed { i, n ->
            val v = TextView(this).apply {
                text = n; textSize = 13f; setTypeface(typeface, Typeface.BOLD); setPadding(dp(14), dp(7), dp(14), dp(7))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
                isClickable = true
                // Mappen = de mappenweergave van Kodi (losse bestanden, downloads) als eigen blad
                setOnClickListener { if (n == "Mappen") showKodiSheet() else select(i) }
            }
            tabViews.add(v); tabs.addView(v)
        }
        val typed = Runnable {
            val q = searchInput.text.toString().trim()
            if (q.length >= 2) lookup(q) else select(lastTab)
        }
        searchInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(x: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(x: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) { handler.removeCallbacks(typed); handler.postDelayed(typed, 500) }
        })
        dialog.setOnDismissListener { handler.removeCallbacks(typed) }
        dialog.show()
        select(tabNames.indexOf("Series").takeIf { it >= 0 } ?: 0)   // standaard op Series
    }

    /** Speelbalk onderin: wat Kodi nu afspeelt, met voortgang, pauze en ondertitels. Ververst elke 2 s. */
    private fun kodiMiniBar(dialog: Dialog): View {
        val title = TextView(this).apply {
            textSize = 14f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val sub = TextView(this).apply { textSize = 12f; setTextColor(0xFFA8A8A8.toInt()) }
        val prog = View(this).apply { background = GradientDrawable().apply { setColor(0xFF18BCF2.toInt()); cornerRadius = dp(2).toFloat() } }
        val track = android.widget.FrameLayout(this).apply {
            background = GradientDrawable().apply { setColor(0xFF444444.toInt()); cornerRadius = dp(2).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)).apply { topMargin = dp(6) }
            addView(prog, android.widget.FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        var pid = -1
        var playing = false
        // Welke ontvanger speelt er nu af? Eerst de gekozen, anders de andere (GoogleTV-box of TV+ woonkamer).
        var activeTv = kodiOnTv
        fun api(tv: Boolean) = if (tv) kodiTvPlus else kodiBox
        fun usable(tv: Boolean) = if (tv) kodiTvConfigured() else (prefs().getString(KEY_KODI_PASS, "") ?: "").isNotEmpty()
        fun btn(label: String, desc: String, white: Boolean, onTap: () -> Unit) = TextView(this).apply {
            text = label; textSize = if (white) 15f else 13f; gravity = Gravity.CENTER; contentDescription = desc
            setTextColor(if (white) Color.BLACK else Color.WHITE); setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                if (white) { setColor(Color.WHITE); shape = GradientDrawable.OVAL } else { setColor(0xFF333333.toInt()); cornerRadius = dp(18).toFloat() }
            }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(8) }
            isClickable = true; setOnClickListener { onTap() }
        }
        val playBtn = btn("❚❚", "Afspelen of pauzeren", true) {
            if (pid < 0) return@btn
            playing = !playing
            val a = api(activeTv)
            thread { runCatching { a.rpc("Player.PlayPause", JSONObject().put("playerid", pid)) } }
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply { setColor(0xFF13303A.toInt()); setStroke(dp(1), 0xFF1E5A6E.toInt()); cornerRadius = dp(14).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
            visibility = View.GONE
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(title); addView(sub)
                })
                addView(btn("CC", "Ondertitels en audio", false) { kodiOnTv = activeTv; showKodiSubsSheet() })
                addView(btn("⌖", "Afstandsbediening", false) { showRemoteSheet(if (activeTv) TVPLUS_REMOTE else MEDIA_REMOTE, false) })
                addView(playBtn)
            })
            addView(track)
            isClickable = true
            setOnClickListener { showRemoteSheet(kodiRemote(), false) }
        }
        // De lijst erboven inkorten zolang de balk zichtbaar is, anders valt hij onder het scherm weg
        fun fit(show: Boolean) {
            val parent = bar.parent as? ViewGroup ?: return
            val sv = parent.getChildAt(parent.indexOfChild(bar) - 1) as? ScrollView ?: return
            val base = (sv.getTag(R.id.settingsMenu) as? Int) ?: sv.layoutParams.height.also { sv.setTag(R.id.settingsMenu, it) }
            if (base <= 0) return
            val want = if (show) base - dp(90) else base
            if (sv.layoutParams.height != want) { sv.layoutParams.height = want; sv.requestLayout() }
        }
        lateinit var tick: Runnable
        tick = Runnable {
            if (!dialog.isShowing) return@Runnable
            thread {
                var p: Triple<Int, Pair<Double, Double>, Boolean>? = null
                var tvNow = activeTv
                // Alleen de ontvanger die bovenaan gekozen is (GoogleTV-box of TV+ woonkamer)
                for (tv in listOf(kodiOnTv).filter { usable(it) }) {
                    p = runCatching { api(tv).progress() }.getOrNull()
                    if (p != null) { tvNow = tv; break }
                }
                val switched = tvNow != activeTv
                val st = if (p != null && (switched || title.text.isNullOrEmpty() || System.currentTimeMillis() % 10_000 < 2_100))
                    runCatching { api(tvNow).state() }.getOrNull() else null
                runOnUiThread {
                    if (p == null || tvNow != kodiOnTv) { bar.visibility = View.GONE; title.text = ""; fit(false) }
                    else {
                        activeTv = tvNow
                        pid = p.first; playing = p.third
                        st?.let { title.text = it.title }
                        val (pos, dur) = p.second
                        sub.text = "${fmtSec(pos)} / ${fmtSec(dur)} · Kodi" + if (tvNow) " op TV+" else " op GoogleTV-box"
                        playBtn.text = if (playing) "❚❚" else "▶"
                        val w = track.width
                        if (w > 0 && dur > 0) prog.layoutParams = (prog.layoutParams as android.widget.FrameLayout.LayoutParams).apply { width = (w * (pos / dur)).toInt() }
                        prog.requestLayout()
                        bar.visibility = View.VISIBLE
                        fit(true)
                    }
                    handler.postDelayed(tick, 2_000)
                }
            }
        }
        handler.post(tick)
        // Gewisseld van ontvanger? Meteen weghalen, niet wachten op het antwoord van de andere Kodi.
        lateinit var guard: Runnable
        guard = Runnable {
            if (!dialog.isShowing) return@Runnable
            if (bar.visibility == View.VISIBLE && activeTv != kodiOnTv) { bar.visibility = View.GONE; title.text = ""; fit(false) }
            handler.postDelayed(guard, 400)
        }
        handler.post(guard)
        return bar
    }

    /** Serie uit Sonarr: seizoenen, per aflevering de status uit Sonarr én de kijkstatus uit Kodi. */
    private fun showArrSeries(s: JSONObject) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(16)) }
        val dialog = sheetDialog(ScrollView(this).apply { addView(content) })
        val id = s.optInt("id")
        val st = s.optJSONObject("statistics")
        val missing = (st?.optInt("episodeCount") ?: 0) - (st?.optInt("episodeFileCount") ?: 0)
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                background = GradientDrawable().apply { setColor(0xFF1A1A1A.toInt()); cornerRadius = dp(6).toFloat() }
                layoutParams = LinearLayout.LayoutParams(dp(60), dp(90)).apply { marginEnd = dp(12) }
                ArrApi.poster(s)?.let { loadImage(this, it) }
            })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@MainActivity).apply { text = s.optString("title"); textSize = 19f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD) })
                addView(TextView(this@MainActivity).apply {
                    text = listOf(s.optInt("year").takeIf { it > 0 }?.toString(), if (s.optString("status") == "continuing") "lopend" else "afgelopen",
                        if (s.optBoolean("monitored")) "gevolgd" else "niet gevolgd").filterNotNull().joinToString(" · ")
                    textSize = 12f; setTextColor(0xFFA8A8A8.toInt())
                })
                if (missing > 0) addView(TextView(this@MainActivity).apply { text = "$missing afleveringen ontbreken"; textSize = 12f; setTextColor(0xFFFFC966.toInt()) })
            })
        })
        content.addView(sheetRow("🔍   Ontbrekende zoeken", 0xFF35C5F4.toInt(), dark = true) {
            thread {
                val r = runCatching { sonarr.post("/command", JSONObject().put("name", "SeriesSearch").put("seriesId", id)) }
                runOnUiThread { mediaStatus.text = if (r.isSuccess) "Sonarr zoekt naar ${s.optString("title")}" else "Zoeken mislukt: ${r.exceptionOrNull()?.message}" }
            }
        }.apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(12) })
        val seasonRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, dp(6)) }
        content.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(seasonRow) })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)
        list.addView(TextView(this).apply { text = "Afleveringen laden…"; textSize = 13f; setTextColor(0xFF888888.toInt()) })
        dialog.show()
        thread {
            val eps = runCatching { sonarr.arr("/episode?seriesId=$id") }.getOrNull()
            val files = runCatching { sonarr.arr("/episodefile?seriesId=$id") }.getOrNull()
            val queue = runCatching { sonarr.records("/queue?pageSize=50&seriesId=$id&includeEpisode=true") }.getOrNull()
            val fileById = HashMap<Int, JSONObject>()
            files?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { fileById[it.optInt("id")] = it } }
            val dl = HashMap<Int, Float>()
            queue?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { q ->
                val size = q.optDouble("size", 0.0); val left = q.optDouble("sizeleft", 0.0)
                dl[q.optInt("episodeId")] = if (size > 0) ((size - left) / size).toFloat() else 0f
            } }
            val all = eps?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
            val seasons = all.map { it.optInt("seasonNumber") }.distinct().sortedBy { if (it == 0) 999 else it }
            runOnUiThread {
                if (!dialog.isShowing) return@runOnUiThread
                list.removeAllViews()
                if (all.isEmpty()) { list.addView(TextView(this).apply { text = "Geen afleveringen"; setTextColor(0xFF888888.toInt()) }); return@runOnUiThread }
                val chips = ArrayList<Pair<Int, TextView>>()
                val dateFmt = java.text.SimpleDateFormat("d MMM yyyy", NL)
                val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                var currentSeason = -1
                fun showSeason(n: Int) {
                    currentSeason = n
                    chips.forEach { (num, c) ->
                        val on = num == n
                        c.setTextColor(if (on) 0xFF0B2430.toInt() else Color.WHITE)
                        c.background = GradientDrawable().apply { setColor(if (on) 0xFF4FC3F7.toInt() else 0xFF2A2A2A.toInt()); cornerRadius = dp(16).toFloat() }
                    }
                    list.removeAllViews()
                    val now = System.currentTimeMillis()
                    // Zelf een release kiezen voor het hele seizoen (seasonpack); per aflevering: lang indrukken
                    list.addView(sheetRow("🎯   Releases kiezen voor ${if (n == 0) "specials" else "seizoen $n"} (seasonpack)", 0xFF0E2A2E.toInt()) {
                        showReleasePicker("s", "${s.optString("title")} · ${if (n == 0) "specials" else "seizoen $n"}", "/release?seriesId=$id&seasonNumber=$n")
                    })
                    all.filter { it.optInt("seasonNumber") == n }.sortedBy { it.optInt("episodeNumber") }.forEach { e ->
                        val f = fileById[e.optInt("episodeFileId")]
                        val air = runCatching { iso.parse(e.optString("airDateUtc").take(19))?.time }.getOrNull()
                        val label = "${e.optInt("episodeNumber")}. ${e.optString("title")}"
                        val status = TextView(this).apply { textSize = 11f; setPadding(0, dp(2), 0, 0) }
                        val icon = TextView(this).apply { textSize = 15f; setPadding(0, 0, dp(10), 0); setTypeface(typeface, Typeface.BOLD) }
                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(10), dp(10), dp(10), dp(10))
                            background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(12).toFloat() }
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                            addView(icon)
                            addView(LinearLayout(this@MainActivity).apply {
                                orientation = LinearLayout.VERTICAL
                                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                                addView(TextView(this@MainActivity).apply {
                                    text = label; textSize = 14f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                                    maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                                })
                                addView(status)
                            })
                        }
                        val q = dl[e.optInt("id")]
                        row.setOnLongClickListener {
                            showReleasePicker("s", "${s.optString("title")} ${"S%02dE%02d".format(n, e.optInt("episodeNumber"))}", "/release?episodeId=${e.optInt("id")}")
                            true
                        }
                        when {
                            f != null -> {
                                val quality = f.optJSONObject("quality")?.optJSONObject("quality")?.optString("name").orEmpty()
                                icon.text = "✓"; icon.setTextColor(0xFF7CE38A.toInt())
                                status.text = quality; status.setTextColor(0xFFA8A8A8.toInt())
                                val path = f.optString("path")
                                row.isClickable = true
                                row.setOnClickListener { playArrFile(path, "${s.optString("title")} ${"S%02dE%02d".format(n, e.optInt("episodeNumber"))}") { dialog.dismiss() } }
                                // Kijkstatus erbij: uit de gedeelde Kodi-bibliotheek op de NAS (Kodi hoeft niet open), anders uit Kodi zelf
                                thread {
                                    val k = nasWatchedEntry(path) ?: runCatching { kodiPathFor(path)?.let { kodi.details(KodiApi.Entry(label, it, false, false, 0.0, 0.0)) } }.getOrNull()
                                    if (k != null) runOnUiThread {
                                        when {
                                            k.played -> { status.text = "$quality · bekeken"; icon.text = "✓" }
                                            k.resumeSec > 0 -> { status.text = "$quality · verder bij ${fmtSec(k.resumeSec)}"; status.setTextColor(0xFFFFC966.toInt()); icon.text = "◐"; icon.setTextColor(0xFFFFC966.toInt()) }
                                            else -> { status.text = "$quality · nieuw"; icon.text = "▶"; icon.setTextColor(0xFF18BCF2.toInt()) }
                                        }
                                    }
                                }
                            }
                            q != null -> { icon.text = "↓"; icon.setTextColor(0xFF35C5F4.toInt()); status.text = "downloaden · ${(q * 100).toInt()}%"; status.setTextColor(0xFF35C5F4.toInt()) }
                            air != null && air > now -> { icon.text = "◷"; icon.setTextColor(0xFF9A9A9A.toInt()); status.text = "verwacht ${dateFmt.format(java.util.Date(air))}"; status.setTextColor(0xFF9A9A9A.toInt()); row.alpha = 0.6f }
                            else -> {
                                icon.text = "!"; icon.setTextColor(0xFFFFC966.toInt())
                                status.text = "ontbreekt" + (air?.let { " · uitgezonden ${dateFmt.format(java.util.Date(it))}" } ?: ""); status.setTextColor(0xFFFFC966.toInt())
                                row.addView(TextView(this).apply {
                                    text = "Zoek"; textSize = 13f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                                    setPadding(dp(12), dp(7), dp(12), dp(7))
                                    background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); setStroke(dp(1), 0xFF555555.toInt()); cornerRadius = dp(15).toFloat() }
                                    isClickable = true
                                    setOnClickListener {
                                        text = "…"
                                        thread {
                                            val r = runCatching { sonarr.post("/command", JSONObject().put("name", "EpisodeSearch").put("episodeIds", JSONArray().put(e.optInt("id")))) }
                                            runOnUiThread { text = if (r.isSuccess) "Zoekt" else "Mislukt" }
                                        }
                                    }
                                })
                            }
                        }
                        list.addView(row)
                    }
                }
                seasons.forEach { n ->
                    val inS = all.filter { it.optInt("seasonNumber") == n }
                    val have = inS.count { fileById.containsKey(it.optInt("episodeFileId")) }
                    val c = TextView(this).apply {
                        text = (if (n == 0) "Specials" else "Seizoen $n") + " · $have/${inS.size}"
                        textSize = 13f; setTypeface(typeface, Typeface.BOLD); setPadding(dp(14), dp(7), dp(14), dp(7))
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
                        isClickable = true; setOnClickListener { showSeason(n) }
                    }
                    chips.add(n to c); seasonRow.addView(c)
                }
                // Beginnen waar je gebleven bent: eerst wat de app onthouden heeft, daarna bij Kodi nagaan
                val seasonKey = "arr_season_$id"
                val remembered = prefs().getInt(seasonKey, -1).takeIf { it in seasons }
                val start = remembered ?: seasons.firstOrNull { it != 0 } ?: seasons.first()
                showSeason(start)
                if (kodiConfigured() || nasWatchedConfigured()) thread {
                    // Eerste aflevering (op volgorde) die binnen is maar nog niet (helemaal) bekeken
                    val ordered = all.filter { it.optInt("seasonNumber") != 0 && fileById.containsKey(it.optInt("episodeFileId")) }
                        .sortedWith(compareBy({ it.optInt("seasonNumber") }, { it.optInt("episodeNumber") }))
                    var found: Int? = null
                    var anyWatched = false
                    for (e in ordered) {
                        val path = fileById[e.optInt("episodeFileId")]?.optString("path") ?: continue
                        val k = nasWatchedEntry(path)
                            ?: runCatching { kodiPathFor(path)?.let { kodi.details(KodiApi.Entry("", it, false, false, 0.0, 0.0)) } }.getOrNull() ?: break
                        if (k.played) { anyWatched = true; continue }
                        if (k.resumeSec > 0 || anyWatched) found = e.optInt("seasonNumber")
                        break
                    }
                    // Nog niets gekeken: bij het begin; alles gekeken: bij het laatste seizoen
                    val target = found ?: if (anyWatched) ordered.lastOrNull()?.optInt("seasonNumber") else ordered.firstOrNull()?.optInt("seasonNumber")
                    if (target != null) runOnUiThread {
                        prefs().edit().putInt(seasonKey, target).apply()
                        if (dialog.isShowing && currentSeason == start && target != start) showSeason(target)
                    }
                }
            }
        }
    }

    /** Film uit Radarr: afspelen via Kodi of zoeken. */
    private fun showArrMovie(m: JSONObject) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(14), dp(18), dp(18)) }
        val dialog = sheetDialog(content)
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                background = GradientDrawable().apply { setColor(0xFF1A1A1A.toInt()); cornerRadius = dp(8).toFloat() }
                layoutParams = LinearLayout.LayoutParams(dp(100), dp(150)).apply { marginEnd = dp(14) }
                ArrApi.poster(m)?.let { loadImage(this, it) }
            })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply { text = m.optString("title"); textSize = 19f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD) })
                addView(TextView(this@MainActivity).apply {
                    val q = m.optJSONObject("movieFile")?.optJSONObject("quality")?.optJSONObject("quality")?.optString("name")
                    text = listOfNotNull(m.optInt("year").takeIf { it > 0 }?.toString(), if (m.optBoolean("hasFile")) "binnen" else "ontbreekt", q).joinToString(" · ")
                    textSize = 13f; setTextColor(0xFF4FC3F7.toInt()); setPadding(0, dp(2), 0, dp(6))
                })
                addView(TextView(this@MainActivity).apply {
                    text = m.optString("overview").ifEmpty { "Geen beschrijving." }; textSize = 13f; setTextColor(0xFFCCCCCC.toInt()); maxLines = 8
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            })
        })
        content.addView(View(this), LinearLayout.LayoutParams(1, dp(12)))
        val path = m.optJSONObject("movieFile")?.optString("path").orEmpty()
        if (m.optBoolean("hasFile") && path.isNotEmpty()) {
            content.addView(sheetRow("▶   Afspelen op Kodi", 0xFF18BCF2.toInt(), dark = true) {
                playArrFile(path, m.optString("title")) { dialog.dismiss() }
            })
        }
        content.addView(sheetRow("🎯   Releases kiezen", 0xFF0E2A2E.toInt()) {
            showReleasePicker("m", m.optString("title") + (m.optInt("year").takeIf { it > 0 }?.let { " ($it)" } ?: ""), "/release?movieId=${m.optInt("id")}")
        })
        if (!(m.optBoolean("hasFile") && path.isNotEmpty())) {
            content.addView(sheetRow("🔍   Nu zoeken in Radarr", 0xFFFFC230.toInt(), dark = true) {
                thread {
                    val r = runCatching { radarr.post("/command", JSONObject().put("name", "MoviesSearch").put("movieIds", JSONArray().put(m.optInt("id")))) }
                    runOnUiThread { dialog.dismiss(); mediaStatus.text = if (r.isSuccess) "Radarr zoekt naar ${m.optString("title")}" else "Zoeken mislukt: ${r.exceptionOrNull()?.message}" }
                }
            })
        }
        dialog.show()
    }

    // ================= Downloads: SABnzbd / NZBGet + releases zelf kiezen (Sonarr/Radarr) =================
    private val downloader by lazy {
        DownloaderApi({ prefs().getString("dl_type", "sab") ?: "sab" }, { prefs().getString("dl_url", "") ?: "" },
            { prefs().getString("dl_key", "") ?: "" }, { prefs().getString("dl_user", "") ?: "" }, { prefs().getString("dl_pass", "") ?: "" })
    }

    private fun fmtMb(mb: Double): String = if (mb >= 1024) String.format(NL, "%.1f GB", mb / 1024) else String.format(NL, "%.0f MB", mb)
    private fun fmtSpeed(bps: Double): String = when {
        bps >= 1048576 -> String.format(NL, "%.1f MB/s", bps / 1048576)
        bps >= 1024 -> String.format(NL, "%.0f KB/s", bps / 1024)
        else -> "0 KB/s"
    }

    /** Tegel "Downloads" op Multimedia. */
    private fun downloadsTile(second: Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        contentDescription = "Downloads"
        addView(ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.ic_downloads)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
        })
        addView(TextView(this@MainActivity).apply {
            text = "Downloads"; textSize = 13f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
        })
        setupTile(0xFF0E2A2E.toInt(), second) { showDownloads() }
    }

    /** Adres en sleutel van SABnzbd of NZBGet (blijft alleen in de app op dit toestel). */
    private fun showDownloaderSettings(onSaved: () -> Unit) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        var type = prefs().getString("dl_type", "sab") ?: "sab"
        val typeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, dp(4)) }
        box.addView(typeRow)
        fun field(hint: String, key: String, secret: Boolean) = EditText(this).apply {
            this.hint = hint; setText(prefs().getString(key, "")); setSingleLine()
            if (secret) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            box.addView(this)
        }
        val url = field("Adres, bijv. 192.168.50.10:8080", "dl_url", false)
        val key = field("API-sleutel (Config → General)", "dl_key", true)
        val user = field("Gebruiker (NZBGet: Settings → Security)", "dl_user", false)
        val pass = field("Wachtwoord", "dl_pass", true)
        val status = TextView(this).apply { setPadding(0, dp(10), 0, 0); textSize = 13f }
        box.addView(status)
        fun paintType() {
            typeRow.removeAllViews()
            listOf("sab" to "SABnzbd", "nzbget" to "NZBGet").forEach { (k, t) ->
                typeRow.addView(TextView(this).apply {
                    text = t; textSize = 14f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
                    setTextColor(if (k == type) 0xFF062430.toInt() else Color.WHITE)
                    background = GradientDrawable().apply { setColor(if (k == type) 0xFF4DD0E1.toInt() else 0xFF2A2A2A.toInt()); cornerRadius = dp(10).toFloat() }
                    layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) }
                    isClickable = true
                    setOnClickListener { type = k; paintType() }
                })
            }
            key.visibility = if (type == "sab") View.VISIBLE else View.GONE
            user.visibility = if (type == "nzbget") View.VISIBLE else View.GONE
            pass.visibility = if (type == "nzbget") View.VISIBLE else View.GONE
            url.hint = if (type == "sab") "Adres, bijv. 192.168.50.10:8080" else "Adres, bijv. 192.168.50.10:6789"
        }
        paintType()
        val d = SheetAlert(this).setTitle("Downloadprogramma").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Opslaan en testen", null).setNegativeButton("Sluiten", null).show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            prefs().edit().putString("dl_type", type).putString("dl_url", url.text.toString().trim())
                .putString("dl_key", key.text.toString().trim()).putString("dl_user", user.text.toString().trim())
                .apply { if (pass.text.isNotEmpty()) putString("dl_pass", pass.text.toString()) }.apply()
            status.text = "Testen…"; status.setTextColor(0xFFB0B0B0.toInt())
            thread {
                val r = runCatching { downloader.ping() }
                runOnUiThread {
                    if (r.isSuccess) { status.text = "Werkt ✓ · ${r.getOrNull()}"; status.setTextColor(0xFF7CE38A.toInt()); onSaved() }
                    else { status.text = "Geen verbinding: ${r.exceptionOrNull()?.message}"; status.setTextColor(0xFFFF8A80.toInt()) }
                }
            }
        }
    }

    /** Downloads-scherm: status en bediening van de downloader, wachtrij, binnenkort, klaar. */
    private fun showDownloads() {
        if (!downloader.configured()) { showDownloaderSettings { if (downloader.configured()) showDownloads() }; return }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(16)) }
        val dialog = sheetDialog(content)
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = "Downloads"; textSize = 20f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(this@MainActivity).apply {
                text = "Bibliotheek ›"; textSize = 14f; setTextColor(0xFF4DD0E1.toInt()); setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(10), dp(8), dp(10), dp(8)); isClickable = true
                setOnClickListener { dialog.dismiss(); showLibrary() }
            })
            addView(TextView(this@MainActivity).apply {
                text = "⚙"; textSize = 20f; setTextColor(0xFFB0B0B0.toInt()); setPadding(dp(10), dp(4), dp(4), dp(4)); isClickable = true
                contentDescription = "Instellingen downloadprogramma"
                setOnClickListener { dialog.dismiss(); showDownloaderSettings { } }
            })
        })
        // Statuskaart
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(14).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
        }
        val stateLine = TextView(this).apply { textSize = 14f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD) }
        val speed = TextView(this).apply { textSize = 30f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD) }
        val sub = TextView(this).apply { textSize = 13f; setTextColor(0xFFA8A8A8.toInt()) }
        card.addView(stateLine); card.addView(speed); card.addView(sub)
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        fun btn(t: String) = TextView(this).apply {
            text = t; textSize = 14f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(0xFF3A3A3A.toInt()); cornerRadius = dp(12).toFloat() }
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(6) }
            isClickable = true
        }
        val pauseBtn = btn("❚❚  Pauzeren"); val limitBtn = btn("Snelheid: max"); val laterBtn = btn("Pauze voor…")
        btnRow.addView(pauseBtn); btnRow.addView(limitBtn); btnRow.addView(laterBtn)
        card.addView(btnRow)
        content.addView(card)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(ScrollView(this).apply {
            addView(body)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.55).toInt())
        })
        var last: DownloaderApi.Status? = null
        var open = true
        fun act(what: String, f: () -> Unit) = thread {
            val r = try { Result.success(f()) } catch (e: Throwable) { Result.failure(e) }
            runOnUiThread { if (r.isFailure) Toast.makeText(this, "$what mislukt: ${r.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show() }
        }
        var refresh: () -> Unit = {}
        pauseBtn.setOnClickListener { val paused = last?.paused == true; act("Pauzeren") { if (paused) downloader.resumeAll() else downloader.pauseAll() }; handler.postDelayed({ refresh() }, 600) }
        limitBtn.setOnClickListener {
            if (downloader.isNzbget()) {
                val opts = listOf("Geen limiet" to 0, "50 MB/s" to 51200, "20 MB/s" to 20480, "5 MB/s" to 5120)
                SheetAlert(this).setTitle("Snelheid").setItems(opts.map { it.first }.toTypedArray()) { _, i ->
                    act("Snelheid") { downloader.setLimit(null, opts[i].second) }; handler.postDelayed({ refresh() }, 600)
                }.show()
            } else {
                val opts = listOf("Geen limiet" to 100, "75%" to 75, "50%" to 50, "25%" to 25)
                SheetAlert(this).setTitle("Snelheid (van je maximum)").setItems(opts.map { it.first }.toTypedArray()) { _, i ->
                    act("Snelheid") { downloader.setLimit(opts[i].second) }; handler.postDelayed({ refresh() }, 600)
                }.show()
            }
        }
        laterBtn.setOnClickListener {
            val c = java.util.Calendar.getInstance()
            val toSeven = ((24 * 60 - (c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE))) + 7 * 60) % (24 * 60)
            val opts = listOf("30 minuten" to 30, "1 uur" to 60, "3 uur" to 180, "Tot 07:00" to toSeven)
            SheetAlert(this).setTitle("Pauzeren voor").setItems(opts.map { it.first }.toTypedArray()) { _, i ->
                act("Pauzeren") { downloader.pauseFor(opts[i].second) }; handler.postDelayed({ refresh() }, 600)
            }.show()
        }
        fun header(t: String) = body.addView(TextView(this).apply {
            text = t.uppercase(NL); textSize = 12f; letterSpacing = 0.06f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFFCCCCCC.toInt()); setPadding(dp(2), dp(16), 0, dp(8))
        })
        fun rowBox() = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(12).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
        }
        fun bar(pct: Int, color: Int) = LinearLayout(this).apply {
            background = GradientDrawable().apply { setColor(0xFF3A3A3A.toInt()); cornerRadius = dp(3).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(5)).apply { topMargin = dp(6); bottomMargin = dp(4) }
            addView(View(this@MainActivity).apply { background = GradientDrawable().apply { setColor(color); cornerRadius = dp(3).toFloat() } },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, pct.coerceIn(0, 100).toFloat()))
            addView(View(this@MainActivity), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, (100 - pct.coerceIn(0, 100)).toFloat()))
        }
        val clock = java.text.SimpleDateFormat("HH:mm", NL)
        val dayClock = java.text.SimpleDateFormat("EEE HH:mm", NL)
        var upcoming: List<Triple<Long, String, String>>? = null
        refresh = refresh@{
            if (!open) return@refresh
            thread {
                val st = runCatching { downloader.status() }
                val hist = runCatching { downloader.history(6) }.getOrNull()
                if (upcoming == null) upcoming = runCatching {
                    val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
                    val start = fmt.format(java.util.Date()); val end = fmt.format(java.util.Date(System.currentTimeMillis() + 8 * 86_400_000L))
                    val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                    val out = ArrayList<Triple<Long, String, String>>()
                    if (sonarr.configured()) sonarr.arr("/calendar?start=$start&end=$end&includeSeries=true").let { a ->
                        for (i in 0 until a.length()) a.getJSONObject(i).let { e ->
                            if (e.optBoolean("hasFile")) return@let
                            val t = runCatching { iso.parse(e.optString("airDateUtc").take(19))?.time }.getOrNull() ?: return@let
                            out.add(Triple(t, e.optJSONObject("series")?.optString("title").orEmpty(), "S%02dE%02d · %s".format(e.optInt("seasonNumber"), e.optInt("episodeNumber"), e.optString("title"))))
                        }
                    }
                    if (radarr.configured()) radarr.arr("/calendar?start=$start&end=$end").let { a ->
                        for (i in 0 until a.length()) a.getJSONObject(i).let { m ->
                            if (m.optBoolean("hasFile")) return@let
                            val d = m.optString("digitalRelease").ifEmpty { m.optString("physicalRelease") }.take(19)
                            val t = runCatching { iso.parse(d)?.time }.getOrNull() ?: return@let
                            out.add(Triple(t, m.optString("title"), "Film · verwacht"))
                        }
                    }
                    out.sortedBy { it.first }.take(6)
                }.getOrNull() ?: emptyList()
                runOnUiThread { try {
                    if (!open) return@runOnUiThread
                    val s = st.getOrNull()
                    if (s == null) {
                        stateLine.text = "${downloader.name()} niet bereikbaar"; stateLine.setTextColor(0xFFFF8A80.toInt())
                        speed.text = "—"; sub.text = st.exceptionOrNull()?.message ?: ""
                    } else {
                        last = s
                        stateLine.setTextColor(Color.WHITE)
                        stateLine.text = "${downloader.name()} · " + when {
                            s.paused && s.pausedUntil != null -> "gepauzeerd tot ${clock.format(java.util.Date(s.pausedUntil))}"
                            s.paused -> "gepauzeerd"
                            s.items.isEmpty() -> "niets in de wachtrij"
                            else -> "aan het downloaden"
                        }
                        speed.text = if (s.paused) "❚❚" else fmtSpeed(s.bytesPerSec)
                        sub.text = listOfNotNull(
                            "${s.items.size} in wachtrij",
                            s.leftMb.takeIf { it > 0 }?.let { "nog ${fmtMb(it)}" },
                            s.secondsLeft?.takeIf { !s.paused }?.let { "klaar ${clock.format(java.util.Date(System.currentTimeMillis() + it * 1000))}" },
                        ).joinToString(" · ")
                        pauseBtn.text = if (s.paused) "▶  Hervatten" else "❚❚  Pauzeren"
                        limitBtn.text = s.limitPct?.let { "Snelheid: $it%" } ?: "Snelheid: max"
                    }
                    body.removeAllViews()
                    header("Wachtrij")
                    val items = s?.items.orEmpty()
                    if (items.isEmpty()) body.addView(TextView(this).apply { text = "Leeg"; textSize = 13f; setTextColor(0xFF888888.toInt()) })
                    items.forEach { item ->
                        body.addView(rowBox().apply {
                            addView(TextView(this@MainActivity).apply {
                                text = item.name; textSize = 14f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                            })
                            addView(bar(item.pct, if (item.paused) 0xFF777777.toInt() else 0xFF4DD0E1.toInt()))
                            addView(TextView(this@MainActivity).apply {
                                text = "${item.status} · ${fmtMb(item.sizeMb - item.leftMb)} van ${fmtMb(item.sizeMb)} · ${item.pct}%"
                                textSize = 12f; setTextColor(0xFFA8A8A8.toInt())
                            })
                            isClickable = true
                            setOnClickListener {
                                SheetAlert(this@MainActivity).setTitle(item.name)
                                    .setItems(arrayOf(if (item.paused) "▶  Hervatten" else "❚❚  Pauzeren", "🗑  Verwijderen")) { _, i ->
                                        if (i == 0) { act("Wijzigen") { if (item.paused) downloader.resumeItem(item.id) else downloader.pauseItem(item.id) }; this@MainActivity.handler.postDelayed({ refresh() }, 600) }
                                        else SheetAlert(this@MainActivity).setTitle("Verwijderen?")
                                            .setMessage("${item.name}\n\nDe download en de al binnengehaalde delen worden verwijderd.")
                                            .setPositiveButton("Verwijderen") { _, _ -> act("Verwijderen") { downloader.deleteItem(item.id) }; this@MainActivity.handler.postDelayed({ refresh() }, 800) }
                                            .setNegativeButton("Annuleren", null).show()
                                    }.show()
                            }
                        })
                    }
                    upcoming?.takeIf { it.isNotEmpty() }?.let { up ->
                        header("Binnenkort")
                        up.forEach { (t, title, what) ->
                            body.addView(rowBox().apply {
                                addView(TextView(this@MainActivity).apply { text = title; textSize = 14f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                                addView(TextView(this@MainActivity).apply {
                                    text = "${if (android.text.format.DateUtils.isToday(t)) "vandaag " + clock.format(java.util.Date(t)) else dayClock.format(java.util.Date(t))} · $what"
                                    textSize = 12f; setTextColor(0xFFA8A8A8.toInt()); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                                })
                            })
                        }
                    }
                    hist?.takeIf { it.isNotEmpty() }?.let { h ->
                        header("Klaar")
                        h.forEach { d ->
                            body.addView(rowBox().apply {
                                addView(TextView(this@MainActivity).apply {
                                    text = (if (d.ok) "✓  " else "✕  ") + d.name; textSize = 14f; setTypeface(typeface, Typeface.BOLD)
                                    setTextColor(if (d.ok) Color.WHITE else 0xFFFF8A80.toInt()); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                                })
                                addView(TextView(this@MainActivity).apply {
                                    text = "${if (android.text.format.DateUtils.isToday(d.time)) "vandaag " + clock.format(java.util.Date(d.time)) else dayClock.format(java.util.Date(d.time))} · ${fmtMb(d.sizeMb)}" + if (d.ok) "" else " · mislukt"
                                    textSize = 12f; setTextColor(0xFFA8A8A8.toInt())
                                })
                            })
                        }
                    }
                } catch (e: Exception) { stateLine.text = "Fout bij tonen: ${e.message}" } }
            }
        }
        val tick = object : Runnable { override fun run() { if (!open) return; refresh(); handler.postDelayed(this, 3_000) } }
        dialog.setOnDismissListener { open = false }
        dialog.show()
        handler.post(tick)
    }

    /**
     * Releases zelf kiezen (interactief zoeken in Sonarr/Radarr): alle releases die de indexers vinden,
     * met naam, grootte, leeftijd en kwaliteit; filteren op een woord, sorteren, en de gekozen downloaden.
     * [path] bijv. "/release?movieId=5", "/release?seriesId=3&seasonNumber=2" (seasonpack) of "/release?episodeId=9".
     */
    private fun showReleasePicker(kind: String, title: String, path: String) {
        val api = if (kind == "s") sonarr else radarr
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(16)) }
        val dialog = sheetDialog(content)
        content.addView(TextView(this).apply { text = "Releases kiezen"; textSize = 20f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD) })
        content.addView(TextView(this).apply { text = title; textSize = 13f; setTextColor(0xFFA8A8A8.toInt()); setPadding(0, dp(2), 0, dp(8)) })
        val filter = EditText(this).apply {
            hint = "Filter op naam, bijv. 2160p, remux, NL"; setHintTextColor(0xFF777777.toInt()); setTextColor(Color.WHITE); setSingleLine(); textSize = 15f
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(20).toFloat() }
            setPadding(dp(16), dp(9), dp(16), dp(9))
        }
        content.addView(filter)
        val sortRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(6)) }
        content.addView(sortRow)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(ScrollView(this).apply {
            addView(list)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.62).toInt())
        })
        list.addView(TextView(this).apply { text = "Zoeken bij alle indexers… dit kan even duren"; textSize = 13f; setTextColor(0xFF888888.toInt()) })
        var all: List<JSONObject> = emptyList()
        var sort = "score"
        var hideRejected = false
        fun render() {
            list.removeAllViews()
            val q = filter.text.toString().trim().lowercase(NL).split(Regex("\\s+")).filter { it.isNotEmpty() }
            val shown = all.filter { r -> val t = r.optString("title").lowercase(NL); q.all { t.contains(it) } }
                .filter { !hideRejected || !it.optBoolean("rejected") }
                .let { l ->
                    when (sort) {
                        "size" -> l.sortedByDescending { it.optLong("size") }
                        "age" -> l.sortedBy { it.optDouble("ageMinutes", it.optDouble("ageHours", 0.0) * 60) }
                        else -> l.sortedWith(compareBy<JSONObject> { it.optBoolean("rejected") }
                            .thenByDescending { it.optInt("qualityWeight") }.thenByDescending { it.optInt("customFormatScore") })
                    }
                }
            if (shown.isEmpty()) { list.addView(TextView(this).apply { text = if (all.isEmpty()) "Niets gevonden" else "Niets dat aan het filter voldoet"; textSize = 13f; setTextColor(0xFF888888.toInt()) }); return }
            shown.take(150).forEach { r ->
                val rejected = r.optBoolean("rejected")
                val quality = r.optJSONObject("quality")?.optJSONObject("quality")?.optString("name").orEmpty()
                val ageH = r.optDouble("ageHours", 0.0)
                val age = if (ageH < 48) "${ageH.toInt()} u" else "${r.optInt("age")} d"
                val reasons = r.optJSONArray("rejections")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                list.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(12).toFloat() }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                    addView(TextView(this@MainActivity).apply {
                        text = r.optString("title"); textSize = 13f; setTypeface(typeface, Typeface.BOLD)
                        setTextColor(if (rejected) 0xFFB0B0B0.toInt() else Color.WHITE)
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = listOfNotNull(quality.ifEmpty { null }, fmtMb(r.optLong("size") / 1048576.0), age, r.optString("indexer").ifEmpty { null },
                            r.optInt("customFormatScore").takeIf { it != 0 }?.let { "score $it" },
                            if (r.optBoolean("fullSeason")) "heel seizoen" else null).joinToString(" · ")
                        textSize = 12f; setTextColor(0xFF4DD0E1.toInt()); setPadding(0, dp(3), 0, 0)
                    })
                    if (rejected && reasons.isNotEmpty()) addView(TextView(this@MainActivity).apply {
                        text = "⚠ " + reasons.joinToString(" · "); textSize = 11f; setTextColor(0xFFFFC966.toInt()); setPadding(0, dp(3), 0, 0)
                    })
                    isClickable = true
                    setOnClickListener {
                        SheetAlert(this@MainActivity).setTitle("Deze downloaden?")
                            .setMessage(r.optString("title") + "\n\n" + listOf(quality, fmtMb(r.optLong("size") / 1048576.0), r.optString("indexer")).filter { it.isNotEmpty() }.joinToString(" · ") +
                                (if (rejected) "\n\n⚠ ${if (kind == "s") "Sonarr" else "Radarr"} zou deze zelf niet kiezen:\n• " + reasons.joinToString("\n• ") else ""))
                            .setPositiveButton("Downloaden") { _, _ ->
                                thread {
                                    val res = runCatching { api.post("/release", JSONObject().put("guid", r.optString("guid")).put("indexerId", r.optInt("indexerId"))) }
                                    runOnUiThread {
                                        Toast.makeText(this@MainActivity, if (res.isSuccess) "Naar ${downloader.name()} gestuurd" else "Mislukt: ${res.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                                        if (res.isSuccess) dialog.dismiss()
                                    }
                                }
                            }
                            .setNegativeButton("Annuleren", null).show()
                    }
                })
            }
        }
        fun paintSort() {
            sortRow.removeAllViews()
            listOf("score" to "Beste eerst", "size" to "Grootste", "age" to "Nieuwste", "rej" to "Alleen geschikt").forEach { (k, t) ->
                val on = if (k == "rej") hideRejected else sort == k
                sortRow.addView(TextView(this).apply {
                    text = t; textSize = 12f; setTypeface(typeface, Typeface.BOLD)
                    setTextColor(if (on) 0xFF062430.toInt() else Color.WHITE)
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    background = GradientDrawable().apply { setColor(if (on) 0xFF4DD0E1.toInt() else 0xFF2A2A2A.toInt()); cornerRadius = dp(14).toFloat() }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
                    isClickable = true
                    setOnClickListener { if (k == "rej") hideRejected = !hideRejected else sort = k; paintSort(); render() }
                })
            }
        }
        paintSort()
        filter.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { if (all.isNotEmpty()) render() }
        })
        dialog.show()
        thread {
            val r = runCatching { api.arr(path) }
            runOnUiThread {
                if (!dialog.isShowing) return@runOnUiThread
                r.onFailure { list.removeAllViews(); list.addView(TextView(this).apply { text = "Zoeken mislukt: ${it.message}"; textSize = 13f; setTextColor(0xFFFF8A80.toInt()) }) }
                r.onSuccess { a -> all = (0 until a.length()).map { a.getJSONObject(it) }; render() }
            }
        }
    }

    /** Lang indrukken in de bibliotheek: volgen aan/uit, kwaliteit wijzigen of verwijderen. */
    private fun arrManage(kind: String, o: JSONObject, refresh: () -> Unit) {
        val api = if (kind == "s") sonarr else radarr
        val name = if (kind == "s") "Sonarr" else "Radarr"
        val path = if (kind == "s") "/series/${o.optInt("id")}" else "/movie/${o.optInt("id")}"
        val title = o.optString("title")
        fun save(change: (JSONObject) -> Unit, msg: String) = thread {
            val r = runCatching { val full = api.obj(path); change(full); api.put(path, full) }
            runOnUiThread {
                mediaStatus.text = if (r.isSuccess) "$title: $msg" else "$name: ${r.exceptionOrNull()?.message}"
                if (r.isSuccess) refresh()
            }
        }
        val monitored = o.optBoolean("monitored")
        val items = listOfNotNull(
            if (monitored) "Niet meer volgen" else "Weer volgen",
            if (kind == "s") "Welke afleveringen volgen…" else null,
            "Kwaliteitsprofiel wijzigen",
            if (kind == "s") "Alles opnieuw zoeken" else "Opnieuw zoeken",
            "Verwijderen…",
        ).toTypedArray()
        SheetAlert(this).setTitle(title).setItems(items) { _, w0 ->
            // Films hebben geen afleveringskeuze: dan schuift alles één op
            val w = if (kind != "s" && w0 >= 1) w0 + 1 else w0
            when (w) {
                0 -> save({ it.put("monitored", !monitored) }, if (monitored) "wordt niet meer gevolgd" else "wordt weer gevolgd")
                1 -> SheetAlert(this).setTitle("Welke afleveringen volgen?")
                    .setItems(SONARR_MONITOR.map { it.second }.toTypedArray()) { _, p ->
                        val mon = SONARR_MONITOR[p].first
                        thread {
                            val body = JSONObject()
                                .put("series", JSONArray().put(JSONObject().put("id", o.optInt("id")).put("monitored", mon != "none")))
                                .put("monitoringOptions", JSONObject().put("monitor", mon))
                            val r = runCatching { sonarr.post("/seasonpass", body) }
                            runOnUiThread {
                                mediaStatus.text = if (r.isSuccess) "$title: ${SONARR_MONITOR[p].second.lowercase(NL)}" else "Sonarr: ${r.exceptionOrNull()?.message}"
                                if (r.isSuccess) refresh()
                            }
                        }
                    }.show()
                2 -> thread {
                    val profiles = runCatching { api.arr("/qualityprofile").let { a -> (0 until a.length()).map { a.getJSONObject(it) } } }.getOrNull().orEmpty()
                    runOnUiThread {
                        if (profiles.isEmpty()) { mediaStatus.text = "$name: geen profielen"; return@runOnUiThread }
                        val cur = profiles.indexOfFirst { it.optInt("id") == o.optInt("qualityProfileId") }
                        SheetAlert(this).setTitle("Kwaliteit voor $title")
                            .setSingleChoiceItems(profiles.map { it.optString("name") }.toTypedArray(), cur) { d, p ->
                                d.dismiss()
                                save({ it.put("qualityProfileId", profiles[p].optInt("id")) }, "kwaliteit nu ${profiles[p].optString("name")}")
                            }
                            .setNegativeButton("Annuleren", null).show()
                    }
                }
                3 -> thread {
                    val cmd = if (kind == "s") JSONObject().put("name", "SeriesSearch").put("seriesId", o.optInt("id"))
                        else JSONObject().put("name", "MoviesSearch").put("movieIds", JSONArray().put(o.optInt("id")))
                    val r = runCatching { api.post("/command", cmd) }
                    runOnUiThread { mediaStatus.text = if (r.isSuccess) "$name zoekt naar $title" else "Zoeken mislukt: ${r.exceptionOrNull()?.message}" }
                }
                4 -> {
                    val opts = booleanArrayOf(true, false)
                    SheetAlert(this).setTitle("$title verwijderen?")
                        .setMultiChoiceItems(arrayOf("Lopende downloads stoppen en weggooien", "Ook de bestanden van de schijf verwijderen"), opts) { _, i, c -> opts[i] = c }
                        .setPositiveButton("Verwijderen") { _, _ ->
                            thread {
                                val id = o.optInt("id")
                                // 1. Eerst de downloads in de wachtrij (anders gaan die gewoon door)
                                var stopped = 0
                                if (opts[0]) runCatching {
                                    val recs = api.records(if (kind == "s") "/queue?pageSize=200&seriesId=$id" else "/queue?pageSize=200&movieId=$id")
                                    for (i in 0 until recs.length()) {
                                        val rec = recs.getJSONObject(i)
                                        val mine = if (kind == "s") rec.optInt("seriesId") == id else rec.optInt("movieId") == id
                                        if (!mine) continue
                                        runCatching { api.delete("/queue/${rec.optInt("id")}?removeFromClient=true&blocklist=false") }.onSuccess { stopped++ }
                                    }
                                }
                                // 2. Dan de serie/film zelf
                                val q = if (kind == "s") "?deleteFiles=${opts[1]}" else "?deleteFiles=${opts[1]}&addImportExclusion=false"
                                val r = runCatching { api.delete(path + q) }
                                // 3. Controleren of hij echt weg is
                                val gone = r.isSuccess && runCatching { api.obj(path) }.isFailure
                                runOnUiThread {
                                    mediaStatus.text = when {
                                        r.isFailure -> "Verwijderen mislukt: ${r.exceptionOrNull()?.message}"
                                        !gone -> "$title lijkt nog in $name te staan, probeer het opnieuw"
                                        else -> "$title verwijderd uit $name" + listOfNotNull(
                                            if (stopped > 0) "$stopped download(s) gestopt" else null,
                                            if (opts[1]) "bestanden gewist" else null,
                                        ).joinToString(", ", " (", ")").let { if (it == " ()") "" else it }
                                    }
                                    if (r.isSuccess) refresh()
                                }
                            }
                        }
                        .setNegativeButton("Annuleren", null).show()
                }
            }
        }.show()
    }

    /** Zoekresultaat uit Sonarr/Radarr: al in de bibliotheek → openen, anders toevoegen. */
    private fun openLookup(kind: String, o: JSONObject, closeParent: () -> Unit) {
        val api = if (kind == "s") sonarr else radarr
        val id = o.optInt("id")
        if (id > 0) {
            thread {
                val full = runCatching { api.obj(if (kind == "s") "/series/$id" else "/movie/$id") }.getOrDefault(o)
                runOnUiThread { if (kind == "s") showArrSeries(full) else showArrMovie(full) }
            }
            return
        }
        showLookupDetail(kind, o, closeParent)
    }

    /** Details van een zoekresultaat: data, ratings, acteurs (TMDB) en waar te streamen; dan toevoegen. */
    private fun showLookupDetail(kind: String, o: JSONObject, closeParent: () -> Unit) {
        val name = if (kind == "s") "Sonarr" else "Radarr"
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(14), dp(18), dp(18)) }
        val dialog = sheetDialog(ScrollView(this).apply { addView(content) })
        val dateFmt = java.text.SimpleDateFormat("d MMM yyyy", NL)
        fun date(k: String) = o.optString(k).takeIf { it.length >= 10 && it != "null" }?.let { s ->
            runCatching { dateFmt.format(java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).parse(s.take(10))!!) }.getOrNull()
        }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                background = GradientDrawable().apply { setColor(0xFF1A1A1A.toInt()); cornerRadius = dp(8).toFloat() }
                layoutParams = LinearLayout.LayoutParams(dp(100), dp(150)).apply { marginEnd = dp(14) }
                ArrApi.poster(o)?.let { loadImage(this, it) }
            })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply { text = o.optString("title"); textSize = 19f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD) })
                // Kerngegevens
                val genres = o.optJSONArray("genres")?.let { g -> (0 until minOf(g.length(), 3)).joinToString(", ") { g.optString(it) } }
                val lines = ArrayList<String>()
                if (kind == "s") {
                    lines.add(listOfNotNull(o.optString("network").takeIf { it.isNotEmpty() && it != "null" },
                        when (o.optString("status")) { "continuing" -> "lopend"; "ended" -> "afgelopen"; "upcoming" -> "binnenkort"; else -> null },
                        o.optInt("runtime").takeIf { it > 0 }?.let { "$it min" }).joinToString(" · "))
                    date("firstAired")?.let { lines.add("Eerste uitzending: $it") }
                    date("lastAired")?.let { lines.add("Laatste uitzending: $it") }
                    o.optJSONArray("seasons")?.let { se -> (0 until se.length()).count { se.getJSONObject(it).optInt("seasonNumber") > 0 } }
                        ?.takeIf { it > 0 }?.let { lines.add("$it seizoenen") }
                } else {
                    lines.add(listOfNotNull(o.optInt("year").takeIf { it > 0 }?.toString(), o.optString("studio").takeIf { it.isNotEmpty() && it != "null" },
                        o.optInt("runtime").takeIf { it > 0 }?.let { "${it / 60} u ${it % 60} min" }).joinToString(" · "))
                    date("inCinemas")?.let { lines.add("In de bioscoop: $it") }
                    date("digitalRelease")?.let { lines.add("Digitaal: $it") }
                }
                genres?.takeIf { it.isNotEmpty() }?.let { lines.add(it) }
                o.optString("certification").takeIf { it.isNotEmpty() && it != "null" }?.let { lines.add("Leeftijd: $it") }
                addView(TextView(this@MainActivity).apply {
                    text = lines.filter { it.isNotBlank() }.joinToString("\n"); textSize = 12f; setTextColor(0xFFB8B8B8.toInt()); setPadding(0, dp(4), 0, 0)
                })
                // Ratings
                val r = o.optJSONObject("ratings")
                val rt = ArrayList<String>()
                if (kind == "s") r?.optDouble("value", 0.0)?.takeIf { it > 0 }?.let { rt.add(String.format(NL, "★ %.1f", it) + (r.optInt("votes").takeIf { v -> v > 0 }?.let { v -> " ($v stemmen)" } ?: "")) }
                else {
                    r?.optJSONObject("imdb")?.optDouble("value", 0.0)?.takeIf { it > 0 }?.let { rt.add(String.format(NL, "IMDb %.1f", it)) }
                    r?.optJSONObject("tmdb")?.optDouble("value", 0.0)?.takeIf { it > 0 }?.let { rt.add(String.format(NL, "TMDB %.1f", it)) }
                    r?.optJSONObject("rottenTomatoes")?.optInt("value")?.takeIf { it > 0 }?.let { rt.add("RT $it%") }
                    r?.optJSONObject("metacritic")?.optInt("value")?.takeIf { it > 0 }?.let { rt.add("MC $it") }
                }
                if (rt.isNotEmpty()) addView(TextView(this@MainActivity).apply {
                    text = rt.joinToString("  ·  "); textSize = 13f; setTextColor(0xFFFFC966.toInt()); setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(6), 0, 0)
                })
            })
        })
        content.addView(TextView(this).apply {
            text = o.optString("overview").ifEmpty { "Geen beschrijving." }; textSize = 13f; setTextColor(0xFFCCCCCC.toInt()); setPadding(0, dp(12), 0, 0)
        })
        val stream = TextView(this).apply { textSize = 13f; setTextColor(0xFF7CE38A.toInt()); setPadding(0, dp(10), 0, 0); visibility = View.GONE }
        content.addView(stream)
        val castHeader = TextView(this).apply {
            text = "ACTEURS"; textSize = 12f; letterSpacing = 0.06f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFFCCCCCC.toInt()); setPadding(dp(2), dp(14), 0, dp(8)); visibility = View.GONE
        }
        content.addView(castHeader)
        val castRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        content.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(castRow) })
        val inLib = o.optInt("id") > 0
        content.addView(View(this), LinearLayout.LayoutParams(1, dp(14)))
        content.addView(if (inLib) sheetRow("✓   Al in $name · openen", 0xFF1F3A2A.toInt()) {
            dialog.dismiss(); openLookup(kind, o, closeParent)
        } else sheetRow("＋   Toevoegen aan $name", if (kind == "s") 0xFF35C5F4.toInt() else 0xFFFFC230.toInt(), dark = true) {
            dialog.dismiss(); addArrObject(kind, o, closeParent)
        })
        dialog.show()
        // Acteurs + streamingdiensten via TMDB (als er een sleutel is)
        if (!prefs().getString(KEY_TMDB, "").isNullOrBlank()) thread {
            val tmdbId = if (kind == "s") (o.optInt("tmdbId").takeIf { it > 0 } ?: runCatching { tmdb.findByTvdb(o.optInt("tvdbId")) }.getOrNull())
                else o.optInt("tmdbId").takeIf { it > 0 }
            if (tmdbId == null) return@thread
            val type = if (kind == "s") "tv" else "movie"
            val people = runCatching { tmdb.cast(type, tmdbId) }.getOrNull().orEmpty()
            val svcs = runCatching { tmdb.providerIds(TmdbApi.Title(tmdbId, type, o.optString("title"), "", "", null, 0.0)) }.getOrNull()
                .orEmpty().mapNotNull { svcForProvider(it) }.distinct()
            runOnUiThread {
                if (!dialog.isShowing) return@runOnUiThread
                if (svcs.isNotEmpty()) { stream.text = "Ook te zien op " + svcs.joinToString(", ") { it.name }; stream.visibility = View.VISIBLE }
                if (people.isNotEmpty()) castHeader.visibility = View.VISIBLE
                people.forEach { p ->
                    castRow.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(dp(78), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
                        addView(ImageView(this@MainActivity).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(32).toFloat() }
                            layoutParams = LinearLayout.LayoutParams(dp(64), dp(64))
                            p.photo?.let { loadImage(this, it) }
                        })
                        addView(TextView(this@MainActivity).apply {
                            text = p.name; textSize = 11f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; maxLines = 2
                            ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(4), 0, 0)
                        })
                        if (p.role.isNotEmpty()) addView(TextView(this@MainActivity).apply {
                            text = p.role; textSize = 10f; setTextColor(0xFF9A9A9A.toInt()); gravity = Gravity.CENTER; maxLines = 2
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        })
                    })
                }
            }
        }
    }

    /**
     * Na het toevoegen van een serie: wachten tot Sonarr de afleveringen heeft opgehaald, dan het seizoen
     * kiezen (bij "laatste/eerste seizoen" meteen dat seizoen) en de releases van dat seizoen tonen.
     */
    private fun pickSeasonForReleases(seriesId: Int, title: String, monitor: String) {
        mediaStatus.text = "$title: afleveringen ophalen in Sonarr…"
        thread {
            var eps: List<JSONObject> = emptyList()
            for (attempt in 0 until 15) {   // Sonarr haalt na het toevoegen eerst de gegevens op (paar seconden)
                eps = runCatching { sonarr.arr("/episode?seriesId=$seriesId").let { a -> (0 until a.length()).map { a.getJSONObject(it) } } }.getOrNull().orEmpty()
                if (eps.isNotEmpty()) break
                Thread.sleep(2_000)
            }
            val seasons = eps.map { it.optInt("seasonNumber") }.filter { it > 0 }.distinct().sorted()
            runOnUiThread {
                if (seasons.isEmpty()) { mediaStatus.text = "$title: nog geen afleveringen in Sonarr; kies straks zelf via de bibliotheek"; return@runOnUiThread }
                mediaStatus.text = "$title toegevoegd aan Sonarr"
                fun open(n: Int) = showReleasePicker("s", "$title · seizoen $n", "/release?seriesId=$seriesId&seasonNumber=$n")
                when (monitor) {
                    "lastSeason" -> open(seasons.last())
                    "firstSeason", "pilot" -> open(seasons.first())
                    else -> if (seasons.size == 1) open(seasons.first()) else SheetAlert(this)
                        .setTitle("Releases kiezen voor welk seizoen?")
                        .setItems(seasons.map { "Seizoen $it" }.toTypedArray()) { _, i -> open(seasons[i]) }
                        .setNegativeButton("Later", null).show()
                }
            }
        }
    }

    /** Welke afleveringen Sonarr moet volgen (waarde voor addOptions.monitor / seasonpass). */
    private val SONARR_MONITOR = listOf(
        "all" to "Alle afleveringen",
        "future" to "Alleen nieuwe afleveringen (vanaf nu)",
        "missing" to "Ontbrekende afleveringen",
        "existing" to "Alleen al uitgezonden afleveringen",
        "recent" to "Recente afleveringen (laatste 90 dagen)",
        "firstSeason" to "Alleen het eerste seizoen",
        "lastSeason" to "Alleen het laatste seizoen",
        "pilot" to "Alleen de pilot",
        "none" to "Niets volgen (alleen toevoegen)",
    )

    /** Lookup-object toevoegen aan Sonarr/Radarr met gekozen kwaliteitsprofiel, en meteen zoeken. */
    private fun addArrObject(kind: String, o: JSONObject, done: () -> Unit) {
        val api = if (kind == "s") sonarr else radarr
        val name = if (kind == "s") "Sonarr" else "Radarr"
        thread {
            val r = runCatching {
                val profiles = api.arr("/qualityprofile").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
                val roots = api.arr("/rootfolder").let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("path") } }
                profiles to roots
            }
            runOnUiThread {
                val (profiles, roots) = r.getOrNull() ?: run { mediaStatus.text = "$name: ${r.exceptionOrNull()?.message}"; return@runOnUiThread }
                if (profiles.isEmpty() || roots.isEmpty()) { mediaStatus.text = "$name: geen kwaliteitsprofiel of map ingesteld"; return@runOnUiThread }
                val lastKey = "arr_profile_$kind"
                var pick = profiles.indexOfFirst { it.optInt("id") == prefs().getInt(lastKey, -1) }.coerceAtLeast(0)
                SheetAlert(this)
                    .setTitle("Kwaliteit voor ${o.optString("title")}")
                    .setSingleChoiceItems(profiles.map { it.optString("name") }.toTypedArray(), pick) { _, w -> pick = w }
                    .setPositiveButton("Verder") { _, _ ->
                        val prof = profiles[pick].optInt("id")
                        prefs().edit().putInt(lastKey, prof).apply()
                        // mode: "auto" = meteen automatisch zoeken, "manual" = daarna zelf een release kiezen, "none" = niet zoeken
                        fun go(monitor: String, mode: String) {
                        val search = mode == "auto"
                        mediaStatus.text = "${o.optString("title")} toevoegen aan $name…"
                        thread {
                            val add = runCatching {
                                o.put("qualityProfileId", prof).put("rootFolderPath", roots.first()).put("monitored", monitor != "none")
                                if (kind == "s") {
                                    o.put("seasonFolder", true).put("addOptions", JSONObject().put("searchForMissingEpisodes", search).put("monitor", monitor))
                                    runCatching { sonarr.arr("/languageprofile").optJSONObject(0)?.optInt("id") }.getOrNull()?.let { o.put("languageProfileId", it) }
                                    sonarr.post("/series", o)
                                } else {
                                    o.put("addOptions", JSONObject().put("searchForMovie", search))
                                    radarr.post("/movie", o)
                                }
                            }
                            runOnUiThread {
                                mediaStatus.text = if (add.isSuccess) "${o.optString("title")} toegevoegd aan $name" + (if (search) ", zoeken gestart" else "")
                                    else "Toevoegen mislukt: ${add.exceptionOrNull()?.message}"
                                if (add.isSuccess) {
                                    done(); Toast.makeText(this, "Toegevoegd aan $name", Toast.LENGTH_SHORT).show()
                                    if (mode == "manual") runCatching { JSONObject(add.getOrThrow()).optInt("id") }.getOrNull()?.takeIf { it > 0 }?.let { newId ->
                                        if (kind == "s") pickSeasonForReleases(newId, o.optString("title"), monitor)
                                        else showReleasePicker("m", o.optString("title") + (o.optInt("year").takeIf { it > 0 }?.let { " ($it)" } ?: ""), "/release?movieId=$newId")
                                    }
                                }
                            }
                        }
                        }
                        if (kind != "s") {
                            // Film: automatisch zoeken of zelf een release kiezen
                            val opts = listOf("auto" to "Automatisch zoeken (Radarr kiest)", "manual" to "Zelf een release kiezen", "none" to "Nog niet zoeken")
                            SheetAlert(this).setTitle("Hoe downloaden?")
                                .setItems(opts.map { it.second }.toTypedArray()) { _, i -> go("all", opts[i].first) }
                                .setNegativeButton("Annuleren", null).show()
                            return@setPositiveButton
                        }
                        // Series: welke afleveringen volgen, en meteen zoeken?
                        val monKey = "arr_monitor"
                        var mPick = SONARR_MONITOR.indexOfFirst { it.first == prefs().getString(monKey, "all") }.coerceAtLeast(0)
                        var mode = prefs().getString("arr_add_mode", "auto") ?: "auto"
                        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), 0) }
                        val group = android.widget.RadioGroup(this)
                        SONARR_MONITOR.forEachIndexed { i, (_, label) ->
                            group.addView(android.widget.RadioButton(this).apply { text = label; id = 1000 + i; isChecked = i == mPick })
                        }
                        group.setOnCheckedChangeListener { _, cid -> mPick = cid - 1000 }
                        box.addView(group)
                        // Daarna: automatisch zoeken, zelf een release kiezen (bijv. een seasonpack), of nog niet
                        box.addView(TextView(this).apply { text = "Daarna"; setTypeface(typeface, Typeface.BOLD); setPadding(dp(4), dp(14), 0, dp(2)) })
                        val modes = listOf("auto" to "Automatisch zoeken (Sonarr kiest)", "manual" to "Zelf een release kiezen", "none" to "Nog niet zoeken")
                        val mg = android.widget.RadioGroup(this)
                        modes.forEachIndexed { i, (k, label) -> mg.addView(android.widget.RadioButton(this).apply { text = label; id = 2000 + i; isChecked = k == mode }) }
                        mg.setOnCheckedChangeListener { _, cid -> mode = modes[cid - 2000].first }
                        box.addView(mg)
                        SheetAlert(this)
                            .setTitle("Welke afleveringen?")
                            .setView(ScrollView(this).apply { addView(box) })
                            .setPositiveButton("Toevoegen") { _, _ ->
                                val mon = SONARR_MONITOR[mPick].first
                                prefs().edit().putString(monKey, mon).putString("arr_add_mode", mode).apply()
                                go(mon, if (mode == "auto" && (mon == "none" || mon == "future")) "none" else mode)
                            }
                            .setNegativeButton("Annuleren", null)
                            .show()
                    }
                    .setNegativeButton("Annuleren", null)
                    .show()
            }
        }
    }

    /** Vanuit Films & series: staat hij al in Sonarr/Radarr, en anders toevoegen (met kwaliteitsprofiel). */
    private fun arrStatusFor(t: TmdbApi.Title, into: LinearLayout, parent: Dialog) {
        val api = if (t.type == "tv") sonarr else radarr
        if (!api.configured()) return
        val name = if (t.type == "tv") "Sonarr" else "Radarr"
        val color = if (t.type == "tv") 0xFF35C5F4.toInt() else 0xFFFFC230.toInt()
        val holder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, 0) }
        into.addView(holder)
        holder.addView(TextView(this).apply { text = "$name controleren…"; textSize = 12f; setTextColor(0xFF888888.toInt()) })
        thread {
            val r = runCatching {
                if (t.type == "tv") {
                    val tvdb = tmdb.tvdbId(t.id) ?: throw IOException("geen TVDB-nummer bij TMDB")
                    val have = sonarr.arr("/series?tvdbId=$tvdb").let { if (it.length() > 0) it.getJSONObject(0) else null }
                    Triple(have, tvdb, null as JSONObject?)
                } else {
                    val have = radarr.arr("/movie?tmdbId=${t.id}").let { if (it.length() > 0) it.getJSONObject(0) else null }
                    Triple(have, 0, null as JSONObject?)
                }
            }
            runOnUiThread {
                holder.removeAllViews()
                val res = r.getOrNull() ?: run {
                    holder.addView(TextView(this).apply { text = "$name: ${r.exceptionOrNull()?.message}"; textSize = 12f; setTextColor(0xFF888888.toInt()) })
                    return@runOnUiThread
                }
                val have = res.first
                if (have != null) {
                    holder.addView(sheetRow("✓   Al in $name · openen", 0xFF1F3A2A.toInt()) {
                        parent.dismiss()
                        if (t.type == "tv") showArrSeries(have) else showArrMovie(have)
                    })
                } else {
                    holder.addView(sheetRow("＋   Toevoegen aan $name", color, dark = true) { addToArr(t, res.second) { parent.dismiss() } })
                }
            }
        }
    }

    private fun addToArr(t: TmdbApi.Title, tvdb: Int, done: () -> Unit) {
        val kind = if (t.type == "tv") "s" else "r"
        mediaStatus.text = "${t.name} opzoeken…"
        thread {
            val r = runCatching {
                if (kind == "s") sonarr.arr("/series/lookup?term=tvdb:$tvdb").getJSONObject(0)
                else radarr.obj("/movie/lookup/tmdb?tmdbId=${t.id}")
            }
            runOnUiThread {
                val o = r.getOrNull() ?: run { mediaStatus.text = "Opzoeken mislukt: ${r.exceptionOrNull()?.message}"; return@runOnUiThread }
                addArrObject(kind, o, done)
            }
        }
    }

    // ================= Kodi: bibliotheek bladeren, afspelen, ondertitels =================

    private fun kodiConfigured() = if (kodiOnTv) kodiTvConfigured() else (prefs().getString(KEY_KODI_PASS, "") ?: "").isNotEmpty()

    private fun saveKodiSettings() {
        prefs().edit()
            .putString(KEY_KODI_HOST, kodiHostInput.text.toString().trim())
            .putString(KEY_KODI_PORT, kodiPortInput.text.toString().trim())
            .putString(KEY_KODI_USER, kodiUserInput.text.toString().trim())
            .putString(KEY_KODI_PASS, kodiPassInput.text.toString())
            .putString(KEY_OS_KEY, osKeyInput.text.toString().trim())
            .putString(KEY_OS_USER, osUserInput.text.toString().trim())
            .putString(KEY_OS_PASS, osPassInput.text.toString())
            .putString(KEY_OS_LANG, osLangInput.text.toString().trim())
            .apply()
        kodiStatus.text = "Verbinden met Kodi…"
        thread {
            val r = runCatching { kodi.sources() }
            runOnUiThread {
                kodiStatus.text = r.exceptionOrNull()?.let {
                    "Lukt niet: ${it.message ?: it.javaClass.simpleName}\n(Staat Kodi open op de box en is http-bediening aan?)"
                } ?: "Verbonden ✓  Bronnen: ${r.getOrNull()!!.joinToString { it.label }}"
            }
        }
    }

    private fun kodiNorm(l: String) = l.lowercase(NL).replace(Regex("[^a-z0-9]"), "")
    private fun kodiWanted(l: String) = kodiNorm(l) in setOf("series", "movies", "films")
    /** Echte mappen op schijf/netwerk; geen add-ons of bibliotheek-lijsten (plugin://, videodb:// …). */
    private fun kodiRealPath(f: String) =
        listOf("plugin://", "videodb://", "library://", "addons://", "special://", "sources://").none { f.startsWith(it, true) }

    /**
     * Alleen Series en Movies tonen (Series 2 niet). Staan ze niet als bron in Kodi, dan zoeken we
     * ze één en twee niveaus diep in de bronnen (bijv. Download/Series).
     */
    private fun kodiRoot(): List<KodiApi.Entry> {
        fun seg(f: String) = f.trimEnd('/').substringAfterLast('/')
        // Mooie naam uit de map zelf: "series (2)" in Kodi wordt gewoon "Series"
        fun nice(e: KodiApi.Entry) = KodiApi.Entry(
            seg(e.file).replaceFirstChar { it.uppercase() }, e.file, true, false, 0.0, 0.0,
        )
        fun wanted(e: KodiApi.Entry) = kodiWanted(seg(e.file)) || kodiWanted(e.label)
        val all = kodi.sources().filter { kodiRealPath(it.file) }
        val found = LinkedHashMap<String, KodiApi.Entry>()
        all.filter { wanted(it) }.forEach { found[it.file.trimEnd('/')] = nice(it) }
        // Ook naast de bronnen kijken: …/NextcloudFiles/movies naast …/NextcloudFiles/series
        all.map { it.file.trimEnd('/').substringBeforeLast('/') + "/" }.distinct()
            .filter { it.count { c -> c == '/' } > 3 }
            .forEach { parent ->
                runCatching { kodi.list(parent) }.getOrNull()
                    ?.filter { it.isDir && kodiRealPath(it.file) && wanted(it) }
                    ?.forEach { found.putIfAbsent(it.file.trimEnd('/'), nice(it)) }
            }
        if (found.isNotEmpty()) return found.values.sortedBy { if (kodiNorm(it.label) == "series") 0 else 1 }
        // Anders één en twee niveaus diep in de bronnen zoeken
        var level = all
        repeat(2) {
            if (found.isNotEmpty()) return@repeat
            val next = ArrayList<KodiApi.Entry>()
            level.forEach { src ->
                runCatching { kodi.list(src.file) }.getOrNull()?.filter { it.isDir && kodiRealPath(it.file) }?.forEach { d ->
                    if (wanted(d)) found.putIfAbsent(d.file.trimEnd('/'), nice(d)) else next.add(d)
                }
            }
            level = next.take(40)
        }
        return found.values.toList().ifEmpty { all }
    }

    /** Onderblad-dialoog in dezelfde stijl als Mijn muziek. */
    // ================= OV: reis plannen (9292 via Home Assistant) en vertrektijden (OVapi) =================

    private fun ovTile(second: Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        contentDescription = "OV"
        addView(ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.ic_ov)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
        })
        addView(TextView(this@MainActivity).apply {
            text = "OV"; textSize = 13f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
        })
        setupTile(0xFF7A1F3D.toInt(), second) { showOv() }
    }

    private class OvLoc(val id: String, val label: String, val lat: Double, val lon: Double, val sub: String) {
        fun json(): JSONObject = JSONObject().put("id", id).put("label", label).put("latlong", JSONArray().put(lat).put(lon))
        fun store(): JSONObject = json().put("sub", sub)
        companion object {
            fun from(o: JSONObject?): OvLoc? {
                if (o == null || o.optString("id").isEmpty()) return null
                val ll = o.optJSONArray("latlong")
                return OvLoc(o.optString("id"), o.optString("label"), ll?.optDouble(0) ?: 0.0, ll?.optDouble(1) ?: 0.0,
                    o.optString("sub").ifEmpty { listOf(o.optString("category"), o.optString("place")).filter { it.isNotEmpty() }.joinToString(" · ") })
            }
        }
    }

    private fun ovLocations(q: String): List<OvLoc> {
        val arr = haStats().ws(JSONObject().put("type", "ov_9292/locations").put("query", q)).optJSONArray("result") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { OvLoc.from(arr.optJSONObject(it)) }
    }

    /** Route opslaan in de 9292-koppeling (nieuw als id null is); geeft het route-id. */
    private fun ovSaveRoute(id: String?, name: String, from: OvLoc, to: OvLoc, timing: String, time: String?): String {
        val route = JSONObject().put("name", name).put("from", from.json()).put("to", to.json()).put("timing", timing)
        if (id != null) route.put("id", id)
        if (timing != "now" && time != null) route.put("time", time)
        val r = haStats().ws(JSONObject().put("type", "ov_9292/save_route").put("route", route))
        return r.optJSONObject("result")?.optString("id")?.takeIf { it.isNotEmpty() } ?: id ?: throw IOException("Geen route-id")
    }

    /** Een route uit het 9292-abonnement omzetten naar de vorm die de schermen gebruiken. */
    private fun ovRouteJson(r: JSONObject): JSONObject = JSONObject()
        .put("route_id", r.optString("id")).put("name", r.optString("name"))
        .put("from", r.optJSONObject("from")?.optString("label") ?: "").put("to", r.optJSONObject("to")?.optString("label") ?: "")
        .put("timing", r.optJSONObject("timing")?.optString("mode") ?: "now")
        .put("target_time", r.optJSONObject("timing")?.optString("target") ?: "")
        .put("upcoming", r.optJSONArray("upcoming") ?: JSONArray()).put("earlier", r.optJSONArray("earlier") ?: JSONArray())
        .put("error", r.optBoolean("error"))

    /** Alle 9292-routes met hun komende reizen (direct uit de koppeling, niet via de sensoren). */
    private fun ovRoutes(): List<JSONObject> {
        val ev = haStats().subscribeUntil(JSONObject().put("type", "ov_9292/subscribe"), null, 10_000) { true } ?: throw IOException("Geen antwoord van 9292")
        val arr = ev.optJSONArray("routes") ?: JSONArray()
        return (0 until arr.length()).map { ovRouteJson(arr.getJSONObject(it)) }
    }

    private fun ovTime(iso: String?): java.time.ZonedDateTime? = runCatching {
        java.time.OffsetDateTime.parse(iso!!.trim().replace(' ', 'T')).atZoneSameInstant(java.time.ZoneId.systemDefault())
    }.getOrNull()
    private fun ovHm(iso: String?) = ovTime(iso)?.let { String.format(NL, "%02d:%02d", it.hour, it.minute) } ?: "–"
    private fun ovModeIcon(mode: String) = when (mode.lowercase()) {
        "fasttrain", "train", "sprinter", "intercity", "rail" -> "🚆"
        "bus" -> "🚌"; "tram" -> "🚊"; "subway", "metro" -> "🚇"; "ferry", "boat" -> "⛴"
        "walking", "walk" -> "🚶"; "bike", "cycling" -> "🚲"; "ondemand", "on_demand", "taxi" -> "🚕"
        else -> "•"
    }
    /** Logo bij een soort vervoer: NS-logo voor treinen, blauwe bustegel voor bussen; anders null. */
    private fun ovModeLogo(mode: String): Int? = when (mode.lowercase()) {
        "fasttrain", "train", "sprinter", "intercity", "rail" -> R.drawable.logo_ns
        "bus" -> R.drawable.ic_bus_badge
        "tram" -> R.drawable.ic_tram_badge
        "subway", "metro" -> R.drawable.ic_metro_badge
        "ferry", "boat" -> R.drawable.ic_ferry_badge
        else -> null
    }
    /** Lijnlabel met logo ervoor (trein/bus), of het symbool voor tram, metro, veer. */
    private fun ovModePill(mode: String, line: String, color: Int, big: Boolean = false): View {
        val logo = ovModeLogo(mode) ?: return ovPill("${ovModeIcon(mode)} $line".trim(), color).apply { if (big) textSize = 16f }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(3), if (line.isEmpty()) dp(3) else dp(9), dp(3))
            background = GradientDrawable().apply { setColor(color); cornerRadius = dp(8).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
            val sz = if (big) dp(26) else dp(22)
            addView(ImageView(this@MainActivity).apply {
                setImageResource(logo); clipToOutline = true
                background = GradientDrawable().apply { cornerRadius = dp(5).toFloat(); setColor(Color.TRANSPARENT) }
                contentDescription = when (logo) { R.drawable.logo_ns -> "Trein"; R.drawable.ic_tram_badge -> "Tram"; R.drawable.ic_metro_badge -> "Metro"; R.drawable.ic_ferry_badge -> "Veerboot"; else -> "Bus" }
            }, LinearLayout.LayoutParams(sz, sz).apply { if (line.isNotEmpty()) marginEnd = dp(6) })
            if (line.isNotEmpty()) addView(TextView(this@MainActivity).apply {
                text = line; textSize = if (big) 16f else 13f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
            })
        }
    }
    private fun ovPill(text: String, color: Int, textColor: Int = Color.WHITE) = TextView(this).apply {
        this.text = text; textSize = 13f; setTextColor(textColor); setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(8), dp(3), dp(8), dp(3))
        background = GradientDrawable().apply { setColor(color); cornerRadius = dp(8).toFloat() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
    }
    private fun ovText(t: String, size: Float = 14f, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    /** Eén reis als kaart: tijden, vertraging, reisduur, overstappen en de lijnen. Tik = alle stappen. */
    private fun ovJourneyCard(j: JSONObject, routeId: String, tag: String? = null): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(14).toFloat() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
        val cancelled = j.optBoolean("cancelled")
        val delay = j.optInt("delay_min")
        val dep = j.optString("departure_actual").ifEmpty { j.optString("departure") }
        val top = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(ovText("${ovHm(dep)}  →  ${ovHm(j.optString("arrival"))}", 20f, if (cancelled) 0xFF888888.toInt() else Color.WHITE, true).apply {
            if (cancelled) paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
        })
        if (delay > 0) top.addView(ovText("  +$delay", 16f, 0xFFFF6B6B.toInt(), true))
        top.addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f))
        ovTime(dep)?.let { t ->
            val mins = java.time.Duration.between(java.time.ZonedDateTime.now(), t).toMinutes()
            if (mins in 0..90) top.addView(ovText(if (mins == 0L) "nu" else "over $mins min", 13f, 0xFF4FC3F7.toInt(), true))
        }
        addView(top)
        val transfers = j.optInt("transfers")
        addView(ovText(listOfNotNull(tag, "${j.optInt("duration_min")} min",
            if (transfers == 0) "direct" else "$transfers overstap" + if (transfers > 1) "pen" else "",
            if (cancelled) "VERVALLEN" else null).joinToString("  ·  "), 13f, if (cancelled) 0xFFFF6B6B.toInt() else 0xFFAAAAAA.toInt()).apply {
            setPadding(0, dp(2), 0, dp(8))
        })
        val legs = j.optJSONArray("legs") ?: JSONArray()
        addView(android.widget.HorizontalScrollView(this@MainActivity).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                for (i in 0 until legs.length()) {
                    val l = legs.getJSONObject(i)
                    val mode = l.optString("mode")
                    if (mode.equals("Walking", true)) { addView(ovText("🚶", 14f).apply { setPadding(0, 0, dp(6), 0) }); continue }
                    val line = l.optString("line").takeIf { it.isNotEmpty() && it != "null" } ?: ""
                    addView(ovModePill(mode, line, if (l.optBoolean("cancelled")) 0xFF5A2A2A.toInt() else 0xFF3A3A3A.toInt()))
                }
            })
        })
        isClickable = true
        setOnClickListener { showOvJourney(j.optString("id"), routeId) }
    }

    /** Alle stappen van een reis: lopen, voertuig, perron, tussenstops en storingen. */
    private fun showOvJourney(journeyId: String, routeId: String) {
        if (journeyId.isEmpty()) return
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(16)) }
        content.addView(ovText("Reisdetails", 19f, Color.WHITE, true).apply { setPadding(0, 0, 0, dp(10)) })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(body)
        body.addView(ovText("Laden…", 13f, 0xFF888888.toInt()))
        val dlg = sheetDialog(ScrollView(this).apply {
            addView(content)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.8).toInt())
        })
        dlg.show()
        thread {
            val r = runCatching { haStats().ws(JSONObject().put("type", "ov_9292/journey").put("journey_id", journeyId).put("route_id", routeId)).optJSONObject("result") }
            runOnUiThread {
                body.removeAllViews()
                val j = r.getOrNull() ?: run { body.addView(ovText("Kon de reis niet ophalen: ${r.exceptionOrNull()?.message}", 13f, 0xFFFF6B6B.toInt())); return@runOnUiThread }
                val legs = j.optJSONArray("legs") ?: JSONArray()
                fun stopLine(s: JSONObject?, bold: Boolean): View = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(3), 0, dp(3))
                    val planned = s?.optString("time"); val real = s?.optString("real")?.takeIf { it.isNotEmpty() && it != "null" } ?: planned
                    val late = ovTime(planned)?.let { p -> ovTime(real)?.let { java.time.Duration.between(p, it).toMinutes() } } ?: 0L
                    addView(ovText(ovHm(real), 15f, if (late > 0) 0xFFFF6B6B.toInt() else Color.WHITE, true).apply { minWidth = dp(56) })
                    addView(ovText((s?.optString("name") ?: "").replace(Regex("^Station "), ""), 15f, Color.WHITE, bold).apply {
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    s?.optString("platform")?.takeIf { it.isNotEmpty() && it != "null" }?.let { addView(ovPill("spoor $it", 0xFF0B4F8A.toInt())) }
                }
                for (i in 0 until legs.length()) {
                    val l = legs.getJSONObject(i)
                    val mode = l.optString("mode")
                    val from = l.optJSONObject("from"); val to = l.optJSONObject("to")
                    if (mode.equals("Walking", true)) {
                        val mins = ovTime(from?.optString("time"))?.let { a -> ovTime(to?.optString("time"))?.let { b -> java.time.Duration.between(a, b).toMinutes() } }
                        val m = l.optInt("distance_m")
                        val fl = from?.optJSONArray("latlong"); val tl = to?.optJSONArray("latlong")
                        body.addView(LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(4), dp(4), 0, dp(8))
                            addView(ovText("🚶  Lopen" + listOfNotNull(mins?.let { " $it min" }, if (m > 0) " ($m m)" else null).joinToString(""), 13f, 0xFFAAAAAA.toInt()).apply {
                                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                            })
                            // Looproute in Google Maps (lopen, van punt A naar B)
                            if (fl != null && tl != null && fl.length() >= 2 && tl.length() >= 2) addView(ovText("🗺  Looproute", 13f, 0xFF4FC3F7.toInt(), true).apply {
                                setPadding(dp(12), dp(8), dp(12), dp(8)); isClickable = true
                                background = GradientDrawable().apply { setColor(0xFF1E2A33.toInt()); cornerRadius = dp(14).toFloat() }
                                setOnClickListener {
                                    val url = "https://www.google.com/maps/dir/?api=1&origin=${fl.optDouble(0)},${fl.optDouble(1)}" +
                                        "&destination=${tl.optDouble(0)},${tl.optDouble(1)}&travelmode=walking"
                                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.google.android.apps.maps")) }
                                        .onFailure { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
                                }
                            })
                        })
                        continue
                    }
                    body.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                        background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(12).toFloat() }
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) }
                        val line = l.optString("line").takeIf { it.isNotEmpty() && it != "null" } ?: ""
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                            addView(ovModePill(mode, line, 0xFF7A1F3D.toInt(), big = true))
                            addView(ovText(listOf(l.optString("description"), l.optString("destination").takeIf { it.isNotEmpty() }?.let { "richting $it" })
                                .filterNotNull().filter { it.isNotEmpty() }.joinToString(" · "), 13f, 0xFFCCCCCC.toInt()))
                        })
                        if (l.optBoolean("cancelled")) addView(ovText("Deze rit vervalt", 13f, 0xFFFF6B6B.toInt(), true))
                        // Live kaart voor een rit die onderweg is of binnenkort vertrekt
                        val depT = ovTime(from?.optString("real")?.takeIf { it.isNotEmpty() && it != "null" } ?: from?.optString("time"))
                        val arrT = ovTime(to?.optString("real")?.takeIf { it.isNotEmpty() && it != "null" } ?: to?.optString("time"))
                        val nowZ = java.time.ZonedDateTime.now()
                        if (depT != null && arrT != null && nowZ.isBefore(arrT) && nowZ.isAfter(depT.minusMinutes(90)) && line.isNotEmpty()) {
                            addView(ovText(if (nowZ.isAfter(depT)) "📡  Rijdt nu · bekijk op de live kaart" else "📡  Live kaart van deze rit", 13f, 0xFF69F0AE.toInt(), true).apply {
                                setPadding(dp(10), dp(7), dp(10), dp(7)); isClickable = true
                                background = GradientDrawable().apply { setColor(0xFF1B3326.toInt()); cornerRadius = dp(12).toFloat() }
                                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
                                setOnClickListener { ovOpenLegLive(l) }
                            })
                        }
                        addView(View(this@MainActivity), LinearLayout.LayoutParams(1, dp(6)))
                        addView(stopLine(from, true))
                        val stops = l.optJSONArray("stops") ?: JSONArray()
                        if (stops.length() > 0) {
                            val list = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(dp(56), 0, 0, 0) }
                            for (k in 0 until stops.length()) list.addView(stopLine(stops.getJSONObject(k), false).apply { alpha = 0.75f })
                            addView(ovText("   ⋮  ${stops.length()} tussenstop" + (if (stops.length() > 1) "s" else "") + "  ▾", 12f, 0xFF4FC3F7.toInt()).apply {
                                setPadding(dp(4), dp(2), 0, dp(2)); isClickable = true
                                setOnClickListener { list.visibility = if (list.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
                            })
                            addView(list)
                        }
                        addView(stopLine(to, true))
                        val dis = l.optJSONArray("disruptions") ?: JSONArray()
                        for (k in 0 until dis.length()) {
                            val d = dis.opt(k)
                            val txt = (d as? JSONObject)?.let { o -> listOf("title", "text", "description", "message").map { o.optString(it) }.firstOrNull { it.isNotEmpty() } } ?: d?.toString().orEmpty()
                            if (txt.isNotEmpty()) addView(ovText("⚠  $txt", 13f, 0xFFFFB74D.toInt()).apply { setPadding(0, dp(6), 0, 0) })
                        }
                    })
                }
                j.optDouble("price", 0.0).takeIf { it > 0 }?.let { body.addView(ovText(String.format(NL, "Prijs ongeveer € %.2f", it), 13f, 0xFFAAAAAA.toInt()).apply { setPadding(0, dp(10), 0, 0) }) }
            }
        }
    }

    /** Een stap uit een 9292-reis openen in de live ritweergave (trein via NS, bus/tram/metro via OVapi). */
    private fun ovOpenLegLive(l: JSONObject) {
        val mode = l.optString("mode"); val line = l.optString("line")
        val from = l.optJSONObject("from")
        val fromName = (from?.optString("name") ?: "").replace(Regex("^Station "), "")
        val dest = l.optString("destination")
        if (ovModeLogo(mode) == R.drawable.logo_ns) {
            if (nsKey().isEmpty()) { Toast.makeText(this, "Vul eerst je NS-sleutel in (OV → Vertrektijden)", Toast.LENGTH_LONG).show(); return }
            showOvRide(OvPass(line, dest, "TRAIN", null, null, "", "NS", "ns:$line", fromName), fromName)
            return
        }
        val ll = from?.optJSONArray("latlong")
        if (ll == null || ll.length() < 2) { Toast.makeText(this, "Geen ligging van de halte bekend", Toast.LENGTH_SHORT).show(); return }
        val planned = ovTime(from.optString("time"))?.toLocalDateTime()
        Toast.makeText(this, "Rit zoeken…", Toast.LENGTH_SHORT).show()
        thread {
            // Halte → haltecodes (OpenStreetMap) → vertrekken (OVapi) → de rit met dit lijnnummer en deze tijd
            val r = runCatching {
                val stops = ovNearby(ll.optDouble(0), ll.optDouble(1), 200)
                val codes = stops.flatMap { it.first.codes }.distinct().take(12)
                if (codes.isEmpty()) throw IOException("Halte niet gevonden")
                ovDepartures(codes).filter { it.line.equals(line, true) }
                    .minByOrNull { pp -> planned?.let { pl -> pp.planned?.let { kotlin.math.abs(java.time.Duration.between(pl, it).toMinutes()) } } ?: 999L }
                    ?.takeIf { pp -> planned == null || pp.planned == null || kotlin.math.abs(java.time.Duration.between(planned, pp.planned).toMinutes()) <= 5 }
                    ?: throw IOException("Deze rit staat (nog) niet in de live gegevens")
            }
            runOnUiThread {
                val pp = r.getOrNull() ?: run { Toast.makeText(this, r.exceptionOrNull()?.message ?: "Niet gevonden", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                showOvRide(pp, pp.stopName.ifEmpty { fromName })
            }
        }
    }

    /**
     * OV-scherm (Plannen · Mijn routes · Vertrektijden) in [into] opbouwen. [scrollHeight] > 0: met eigen ScrollView
     * (blad); 0: zonder (in het tabblad Onderweg, dat zelf scrolt). Geeft een functie die timers stopt.
     */
    private fun buildOv(into: LinearLayout, scrollHeight: Int): () -> Unit {
        into.removeAllViews()
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, dp(10)) }
        into.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs) })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (scrollHeight > 0) into.addView(ScrollView(this).apply {
            addView(body)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scrollHeight)
        }) else into.addView(body)
        var seq = 0
        var stopTimer: (() -> Unit)? = null
        val names = listOf("plan" to "🧭 Plannen", "routes" to "⭐ Mijn routes", "dep" to "🚏 Vertrektijden")
        var cur = prefs().getString("ov_tab", "plan") ?: "plan"
        val chips = names.map { (k, label) ->
            k to TextView(this).apply {
                text = label; textSize = 14f; setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
                isClickable = true
            }
        }
        fun paint() = chips.forEach { (k, c) ->
            val on = k == cur
            c.setTextColor(if (on) Color.WHITE else 0xFFCCCCCC.toInt())
            c.background = GradientDrawable().apply { setColor(if (on) 0xFF7A1F3D.toInt() else 0xFF2A2A2A.toInt()); cornerRadius = dp(16).toFloat() }
        }
        lateinit var show: (String) -> Unit
        show = { k ->
            cur = k; prefs().edit().putString("ov_tab", k).apply(); paint()
            stopTimer?.invoke(); stopTimer = null
            body.removeAllViews(); seq++
            when (k) {
                "plan" -> ovPlanTab(body, { seq })
                "routes" -> ovRoutesTab(body, { seq })
                else -> stopTimer = ovDeparturesTab(body, { seq })
            }
        }
        chips.forEach { (k, c) -> c.setOnClickListener { show(k) }; tabs.addView(c) }
        show(cur)
        return { stopTimer?.invoke(); stopTimer = null; seq++ }
    }

    /** OV als blad (los te openen). */
    private fun showOv() {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12)) }
        val dlg = sheetDialog(content)
        val stop = buildOv(content, (resources.displayMetrics.heightPixels * 0.74).toInt())
        dlg.setOnDismissListener { stop() }
        dlg.show()
    }

    // ================= Tabblad OV =================
    private var ovTabContainer: LinearLayout? = null
    private var ovTabStop: (() -> Unit)? = null
    private lateinit var ovPanel: View
    private lateinit var tabOv: View

    /** Eigen tabblad OV in de balk onderin (zelfde opbouw als Camera's). */
    private fun buildOvTab() {
        val bar = findViewById<View>(R.id.tabHa).parent as LinearLayout
        bar.addView(View(this).apply { setBackgroundColor(0xFF333333.toInt()) }, LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT))
        tabOv = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            isClickable = true; isFocusable = true
            addView(ImageView(this@MainActivity).apply { setImageResource(R.drawable.ic_ov); contentDescription = "OV" },
                LinearLayout.LayoutParams(dp(30), dp(30)))
            addView(TextView(this@MainActivity).apply { text = "OV"; textSize = 11f; setTextColor(Color.WHITE); setPadding(0, dp(2), 0, 0); gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setOnClickListener { selectTab(TAB_OV) }
        }
        bar.addView(tabOv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        val content = findViewById<View>(R.id.settingsButton).parent as ViewGroup
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(16)) }
        inner.addView(TextView(this).apply {
            text = "OV"; textSize = 28f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(8), 0, dp(12))
        })
        val ov = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        inner.addView(ov)
        ovTabContainer = ov
        ovPanel = ScrollView(this).apply { visibility = View.GONE; addView(inner) }
        content.addView(ovPanel, content.indexOfChild(findViewById(R.id.settingsButton)),
            android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** OV in het tabblad opbouwen (eenmalig zolang het tabblad open is). */
    private fun ensureOvTab() {
        val c = ovTabContainer ?: return
        if (ovTabStop != null) return
        ovTabStop = buildOv(c, 0)
    }

    /** Huidige locatie (vers, max. 8 s; anders laatst bekend). Vraagt zo nodig toestemming en geeft dan null. */
    private fun ovLocate(cb: (android.location.Location?) -> Unit) {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
            Toast.makeText(this, "Geef toegang tot je locatie en tik nog eens", Toast.LENGTH_SHORT).show()
            cb(null); return
        }
        val lm = getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
        fun lastKnown() = listOf(android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }.maxByOrNull { it.time }
        val provider = listOf(android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.GPS_PROVIDER).firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        if (provider == null || android.os.Build.VERSION.SDK_INT < 30) { cb(lastKnown()); return }
        var done = false
        val cancel = android.os.CancellationSignal()
        handler.postDelayed({ if (!done) { done = true; cancel.cancel(); cb(lastKnown()) } }, 8_000)
        runCatching { lm.getCurrentLocation(provider, cancel, mainExecutor) { l -> if (!done) { done = true; cb(l ?: lastKnown()) } } }
            .onFailure { if (!done) { done = true; cb(lastKnown()) } }
    }

    /**
     * Een 9292-plek bij een coördinaat: adres opzoeken bij PDOK (kadaster), dat adres bij 9292 zoeken en de
     * dichtstbijzijnde treffer nemen (9292 zoekt niet op coördinaten).
     */
    private fun ovPlaceAt(lat: Double, lon: Double): OvLoc {
        val c = java.net.URL("https://api.pdok.nl/bzk/locatieserver/search/v3_1/reverse?lat=$lat&lon=$lon&rows=3&type=adres")
            .openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 8_000; c.readTimeout = 10_000
        val docs = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONObject("response")?.optJSONArray("docs") ?: JSONArray()
        val d0 = docs.optJSONObject(0) ?: throw IOException("Geen adres gevonden bij je locatie")
        val street = d0.optString("straatnaam"); val nr = d0.optString("huis_nlt").ifEmpty { d0.optString("huisnummer") }
        val town = d0.optString("woonplaatsnaam")
        val queries = listOf("$street $nr $town", "$street $town", d0.optString("weergavenaam")).filter { it.isNotBlank() }.distinct()
        for (q in queries) {
            val hits = runCatching { ovLocations(q) }.getOrDefault(emptyList())
            val best = hits.map { h -> val r = FloatArray(1); android.location.Location.distanceBetween(lat, lon, h.lat, h.lon, r); h to r[0] }
                .filter { it.second < 600 }.minByOrNull { it.second }?.first
            if (best != null) return best
        }
        throw IOException("9292 kent geen plek bij ${listOf(street, nr).joinToString(" ").trim()}, $town")
    }

    private fun ovPlanTab(body: LinearLayout, seqNow: () -> Int) {
        val mySeq = seqNow()
        var from = OvLoc.from(runCatching { JSONObject(prefs().getString("ov_from", "")!!) }.getOrNull())
        var to = OvLoc.from(runCatching { JSONObject(prefs().getString("ov_to", "")!!) }.getOrNull())
        var timing = "now"
        var time: String? = null
        var date: java.time.LocalDate? = null      // null = eerstvolgende keer
        var day: String? = null                    // weekdag voor 9292 (mon..sun), afgeleid van de datum
        fun field(hint: String, init: OvLoc?, onPick: (OvLoc) -> Unit): Pair<EditText, LinearLayout> {
            val input = EditText(this).apply {
                this.hint = hint; setHintTextColor(0xFF777777.toInt()); setTextColor(Color.WHITE); setSingleLine(); textSize = 16f
                setText(init?.label ?: "")
                background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(14).toFloat() }
                setPadding(dp(14), dp(10), dp(14), dp(10))
            }
            val sugg = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(6), dp(2), dp(6), dp(4)) }
            var picking = false
            var q = 0
            val run = Runnable {
                val text = input.text.toString().trim()
                if (text.length < 2 || !input.hasFocus()) { sugg.removeAllViews(); return@Runnable }
                val my = ++q
                thread {
                    val r = runCatching { ovLocations(text) }
                    runOnUiThread {
                        if (my != q || mySeq != seqNow()) return@runOnUiThread
                        sugg.removeAllViews()
                        val list = r.getOrNull() ?: run { sugg.addView(ovText("Zoeken mislukt: ${r.exceptionOrNull()?.message}", 12f, 0xFFFF6B6B.toInt())); return@runOnUiThread }
                        list.take(7).forEach { l ->
                            sugg.addView(LinearLayout(this).apply {
                                orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8)); isClickable = true
                                addView(ovText(l.label, 15f))
                                if (l.sub.isNotEmpty()) addView(ovText(l.sub, 12f, 0xFF999999.toInt()))
                                setOnClickListener {
                                    picking = true; input.setText(l.label); input.setSelection(l.label.length); picking = false
                                    sugg.removeAllViews(); input.clearFocus(); onPick(l)
                                    (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
                                }
                            })
                        }
                    }
                }
            }
            input.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) { if (picking) return; handler.removeCallbacks(run); handler.postDelayed(run, 350) }
            })
            return input to sugg
        }
        val (fromIn, fromSugg) = field("Van: station, halte of adres", from) { from = it; prefs().edit().putString("ov_from", it.store().toString()).apply() }
        val (toIn, toSugg) = field("Naar: station, halte of adres", to) { to = it; prefs().edit().putString("ov_to", it.store().toString()).apply() }
        val fromRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fromRow.addView(fromIn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fromRow.addView(TextView(this).apply {
            text = "📍"; textSize = 20f; gravity = Gravity.CENTER; contentDescription = "Huidige locatie als vertrekpunt"
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(14).toFloat() }
            isClickable = true
            setOnClickListener {
                fromIn.hint = "Locatie bepalen…"; fromIn.setText("")
                ovLocate { loc ->
                    if (loc == null) { fromIn.hint = "Van: station, halte of adres"; return@ovLocate }
                    fromIn.hint = "Adres zoeken…"
                    thread {
                        val r = runCatching { ovPlaceAt(loc.latitude, loc.longitude) }
                        runOnUiThread {
                            if (mySeq != seqNow()) return@runOnUiThread
                            fromIn.hint = "Van: station, halte of adres"
                            val l = r.getOrNull() ?: run { Toast.makeText(this@MainActivity, r.exceptionOrNull()?.message ?: "Mislukt", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                            val here = OvLoc(l.id, l.label, l.lat, l.lon, "Huidige locatie")
                            from = here
                            prefs().edit().putString("ov_from", here.store().toString()).apply()
                            fromIn.setText("📍 ${l.label}"); fromIn.clearFocus(); fromSugg.removeAllViews()
                        }
                    }
                }
            }
        }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
        body.addView(fromRow); body.addView(fromSugg)
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END
            addView(ovText("⇅  omdraaien", 13f, 0xFF4FC3F7.toInt(), true).apply {
                setPadding(dp(8), dp(2), dp(8), dp(6)); isClickable = true
                setOnClickListener {
                    val a = from; from = to; to = a
                    fromIn.setText(from?.label ?: ""); toIn.setText(to?.label ?: "")
                    fromSugg.removeAllViews(); toSugg.removeAllViews()
                    prefs().edit().putString("ov_from", from?.store()?.toString() ?: "").putString("ov_to", to?.store()?.toString() ?: "").apply()
                }
            })
        })
        body.addView(toIn); body.addView(toSugg)
        // Wanneer: nu, vertrek om, aankomst om
        val whenRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
        body.addView(whenRow)
        val timeBtn = ovPill("", 0xFF3A3A3A.toInt()).apply { textSize = 14f; setPadding(dp(12), dp(7), dp(12), dp(7)); visibility = View.GONE; isClickable = true }
        val dateBtn = ovPill("", 0xFF3A3A3A.toInt()).apply { textSize = 14f; setPadding(dp(12), dp(7), dp(12), dp(7)); visibility = View.GONE; isClickable = true }
        val modes = listOf("now" to "Nu", "departure" to "Vertrek", "arrival" to "Aankomst")
        val modeChips = modes.map { (k, l) -> k to ovPill(l, 0xFF2A2A2A.toInt()).apply { textSize = 14f; setPadding(dp(12), dp(7), dp(12), dp(7)); isClickable = true } }
        fun paintWhen() {
            modeChips.forEach { (k, c) -> c.background = GradientDrawable().apply { setColor(if (k == timing) 0xFF7A1F3D.toInt() else 0xFF2A2A2A.toInt()); cornerRadius = dp(14).toFloat() } }
            timeBtn.visibility = if (timing == "now") View.GONE else View.VISIBLE
            dateBtn.visibility = timeBtn.visibility
            timeBtn.text = "🕒 ${time ?: "--:--"}"
            val today = java.time.LocalDate.now()
            dateBtn.text = "📅 " + when (date) {
                null, today -> "vandaag"
                today.plusDays(1) -> "morgen"
                else -> date!!.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, NL) + " " + date!!.dayOfMonth + " " +
                    date!!.month.getDisplayName(java.time.format.TextStyle.SHORT, NL)
            }
            day = date?.dayOfWeek?.let { listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")[it.value - 1] }
        }
        modeChips.forEach { (k, c) ->
            c.setOnClickListener {
                timing = k
                if (k == "now") date = null
                if (k != "now" && time == null) {
                    val t = java.time.LocalTime.now().plusMinutes(15)
                    time = String.format(NL, "%02d:%02d", t.hour, t.minute / 5 * 5)
                }
                paintWhen()
            }
            whenRow.addView(c)
        }
        val whenRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(10)) }
        body.addView(whenRow2)
        whenRow2.addView(dateBtn); whenRow2.addView(timeBtn)
        dateBtn.setOnClickListener {
            // 9292 plant op weekdag + tijd: kiezen kan tot een week vooruit
            val today = java.time.LocalDate.now()
            val d0 = date ?: today
            android.app.DatePickerDialog(this, { _, y, m, dd ->
                date = java.time.LocalDate.of(y, m + 1, dd).let { if (it == today) null else it }
                paintWhen()
            }, d0.year, d0.monthValue - 1, d0.dayOfMonth).apply {
                datePicker.minDate = System.currentTimeMillis() - 1000
                datePicker.maxDate = System.currentTimeMillis() + 6L * 86_400_000L
            }.show()
        }
        timeBtn.setOnClickListener {
            val (h, m) = (time ?: "08:00").split(":").map { it.toInt() }
            android.app.TimePickerDialog(this, { _, hh, mm -> time = String.format(NL, "%02d:%02d", hh, mm); paintWhen() }, h, m, true).show()
        }
        paintWhen()
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        /** Eén keer plannen via de hulproute; blokkeert. Geeft route-id en reizen. */
        fun planOnce(a: OvLoc, b: OvLoc, tm: String, t: String?, dy: String?): Pair<String, JSONObject> {
            var id = prefs().getString("ov_planner_id", "")!!.ifEmpty { null }
            if (id != null && runCatching { ovRoutes().none { it.optString("route_id") == id } }.getOrDefault(false)) id = null
            val route = JSONObject().put("name", "Thuisbasis planner").put("from", a.json()).put("to", b.json()).put("timing", tm)
            if (id != null) route.put("id", id)
            if (tm != "now" && t != null) route.put("time", t)
            if (tm != "now" && dy != null) route.put("weekdays", JSONArray().put(dy))
            fun matches(r: JSONObject) = r.optString("name") == "Thuisbasis planner" &&
                r.optJSONObject("to")?.optString("label") == b.label && r.optJSONObject("from")?.optString("label") == a.label &&
                (tm == "now" || (r.optJSONObject("timing")?.optString("mode") == tm && t != null && r.optJSONObject("timing")?.optString("target")?.contains("T$t:") == true))
            // Opslaan en meteen luisteren: de koppeling plant direct en stuurt het resultaat via het abonnement
            val ev = haStats().subscribeUntil(JSONObject().put("type", "ov_9292/subscribe"),
                JSONObject().put("type", "ov_9292/save_route").put("route", route), 25_000) { e ->
                val rs = e.optJSONArray("routes") ?: JSONArray()
                (0 until rs.length()).map { rs.getJSONObject(it) }.any { r -> matches(r) && (r.optBoolean("error") || (r.optJSONArray("upcoming")?.length() ?: 0) > 0) }
            } ?: throw IOException("Geen antwoord van 9292")
            val rs = ev.optJSONArray("routes") ?: JSONArray()
            val r = (0 until rs.length()).map { rs.getJSONObject(it) }.firstOrNull { matches(it) } ?: throw IOException("Geen reizen ontvangen")
            val newId = r.optString("id")
            prefs().edit().putString("ov_planner_id", newId).apply()
            if (r.optBoolean("error")) throw IOException("9292 kon deze reis niet plannen")
            return newId to ovRouteJson(r)
        }
        body.addView(sheetRow("🔎   Reis plannen", 0xFF4FC3F7.toInt(), dark = true) {
            val a = from; val b = to
            if (a == null || b == null) { Toast.makeText(this, "Kies eerst Van en Naar uit de lijst", Toast.LENGTH_SHORT).show(); return@sheetRow }
            results.removeAllViews()
            results.addView(ovText("Reis plannen bij 9292…", 13f, 0xFFAAAAAA.toInt()).apply { setPadding(0, dp(8), 0, dp(8)) })
            val tm0 = timing; val t0 = time; val d0 = day
            thread {
                val r = runCatching { planOnce(a, b, tm0, t0, d0) }
                runOnUiThread {
                    if (mySeq != seqNow()) return@runOnUiThread
                    results.removeAllViews()
                    val (id, rt) = r.getOrNull() ?: run { results.addView(ovText("Plannen mislukt: ${r.exceptionOrNull()?.message}", 13f, 0xFFFF6B6B.toInt())); return@runOnUiThread }
                    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    results.addView(list)
                    ovShowJourneys(list, rt, id)
                    val seen = HashSet<String>()
                    var lastDep: java.time.ZonedDateTime? = null
                    fun track(arr: JSONArray?) {
                        for (i in 0 until (arr?.length() ?: 0)) {
                            val j = arr!!.getJSONObject(i); seen.add(j.optString("id"))
                            ovTime(j.optString("departure_actual").ifEmpty { j.optString("departure") })?.let { if (lastDep == null || it.isAfter(lastDep)) lastDep = it }
                        }
                    }
                    track(rt.optJSONArray("upcoming"))
                    // "Later": steeds de reizen na de laatst getoonde, zonder einde
                    lateinit var laterBtn: TextView
                    laterBtn = ovText("Later  ▾", 15f, 0xFF4FC3F7.toInt(), true).apply {
                        gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)); isClickable = true
                        background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(12).toFloat() }
                        setOnClickListener {
                            val from1 = lastDep ?: return@setOnClickListener
                            val next = from1.plusMinutes(1)
                            val t1 = String.format(NL, "%02d:%02d", next.hour, next.minute)
                            val d1 = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")[next.dayOfWeek.value - 1]
                            laterBtn.text = "Later reizen zoeken…"; laterBtn.isEnabled = false
                            thread {
                                val rr = runCatching { planOnce(a, b, "departure", t1, d1) }
                                runOnUiThread {
                                    if (mySeq != seqNow()) return@runOnUiThread
                                    laterBtn.isEnabled = true; laterBtn.text = "Later  ▾"
                                    val (id2, rt2) = rr.getOrNull() ?: run { Toast.makeText(this@MainActivity, "Mislukt: ${rr.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                                    val up = rt2.optJSONArray("upcoming") ?: JSONArray()
                                    var added = 0
                                    for (i in 0 until up.length()) {
                                        val j = up.getJSONObject(i)
                                        if (!seen.add(j.optString("id"))) continue
                                        list.addView(ovJourneyCard(j, id2)); added++
                                    }
                                    track(up)
                                    if (added == 0) { lastDep = lastDep?.plusMinutes(30); Toast.makeText(this@MainActivity, "Geen nieuwe reizen; tik nog eens voor later", Toast.LENGTH_SHORT).show() }
                                }
                            }
                        }
                    }
                    results.addView(laterBtn)
                    results.addView(ovText("☆  Bewaar als vaste route", 14f, 0xFF4FC3F7.toInt(), true).apply {
                        setPadding(dp(4), dp(10), 0, dp(10)); isClickable = true
                        setOnClickListener {
                            val name = EditText(this@MainActivity).apply { setText("${a.label} – ${b.label}"); setTextColor(Color.WHITE) }
                            SheetAlert(this@MainActivity).setTitle("Naam van de route").setView(name)
                                .setPositiveButton("Bewaren") { _, _ ->
                                    val n = name.text.toString().trim().ifEmpty { "${a.label} – ${b.label}" }
                                    thread {
                                        val ok = runCatching { ovSaveRoute(null, n, a, b, tm0, t0) }
                                        runOnUiThread { Toast.makeText(this@MainActivity, if (ok.isSuccess) "Bewaard onder Mijn routes" else "Bewaren mislukt: ${ok.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show() }
                                    }
                                }.setNegativeButton("Annuleren", null).show()
                        }
                    })
                }
            }
        })
        body.addView(results)
    }

    /** Reizen van een route tonen (eerdere, en dan de komende). */
    private fun ovShowJourneys(into: LinearLayout, rt: JSONObject, routeId: String) {
        val target = rt.optString("target_time").takeIf { it.isNotEmpty() && it != "None" && it != "null" }
        val timing = rt.optString("timing")
        if (target != null && timing != "now") into.addView(ovText((if (timing == "arrival") "Aankomst uiterlijk " else "Vertrek vanaf ") +
            ovTime(target)?.let { String.format(NL, "%s %02d:%02d", it.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, NL), it.hour, it.minute) }, 13f, 0xFFAAAAAA.toInt()).apply { setPadding(0, dp(4), 0, dp(6)) })
        val earlier = rt.optJSONArray("earlier") ?: JSONArray()
        for (i in 0 until earlier.length()) into.addView(ovJourneyCard(earlier.getJSONObject(i), routeId, "eerder").apply { alpha = 0.7f })
        val up = rt.optJSONArray("upcoming") ?: JSONArray()
        if (up.length() == 0) into.addView(ovText("Geen reizen gevonden.", 13f, 0xFFAAAAAA.toInt()))
        for (i in 0 until up.length()) into.addView(ovJourneyCard(up.getJSONObject(i), routeId))
        into.addView(ovText("Tik op een reis voor alle stappen, perrons en tussenstops.", 12f, 0xFF777777.toInt()).apply { setPadding(0, dp(4), 0, 0) })
    }

    private fun ovRoutesTab(body: LinearLayout, seqNow: () -> Int) {
        val mySeq = seqNow()
        body.addView(ovText("Laden…", 13f, 0xFF888888.toInt()))
        thread {
            val r = runCatching { ovRoutes() }
            runOnUiThread {
                if (mySeq != seqNow()) return@runOnUiThread
                body.removeAllViews()
                val planner = prefs().getString("ov_planner_id", "")
                val list = r.getOrNull()?.filter { it.optString("route_id") != planner } ?: run {
                    body.addView(ovText("Ophalen mislukt: ${r.exceptionOrNull()?.message}", 13f, 0xFFFF6B6B.toInt())); return@runOnUiThread
                }
                if (list.isEmpty()) {
                    body.addView(ovText("Nog geen vaste routes. Plan een reis en tik op ☆ Bewaar als vaste route.", 14f, 0xFFAAAAAA.toInt()))
                    return@runOnUiThread
                }
                for (rt in list) {
                    val id = rt.optString("route_id")
                    val name = rt.optString("name").removePrefix("9292 ").trim()
                    val detail = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
                    val next = rt.optJSONArray("upcoming")?.optJSONObject(0)
                    body.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(14), dp(12), dp(14), dp(12))
                        background = GradientDrawable().apply { setColor(0xFF2E1B24.toInt()); cornerRadius = dp(14).toFloat() }
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                        addView(ovText(name, 16f, Color.WHITE, true))
                        addView(ovText("${rt.optString("from")} → ${rt.optString("to")}", 13f, 0xFFBBBBBB.toInt()))
                        if (next != null) {
                            val d = next.optInt("delay_min")
                            addView(ovText("Volgende: ${ovHm(next.optString("departure_actual"))} → ${ovHm(next.optString("arrival"))}" +
                                (if (d > 0) "  (+$d)" else "") + (if (next.optBoolean("cancelled")) "  · vervallen" else ""), 14f,
                                if (d > 0 || next.optBoolean("cancelled")) 0xFFFF8A80.toInt() else 0xFF4FC3F7.toInt(), true).apply { setPadding(0, dp(4), 0, 0) })
                        }
                        isClickable = true
                        setOnClickListener {
                            if (detail.visibility == View.VISIBLE) { detail.visibility = View.GONE; return@setOnClickListener }
                            detail.removeAllViews(); ovShowJourneys(detail, rt, id); detail.visibility = View.VISIBLE
                        }
                        setOnLongClickListener {
                            SheetAlert(this@MainActivity).setTitle(name).setMessage("Deze route verwijderen uit 9292?")
                                .setPositiveButton("Verwijderen") { _, _ ->
                                    thread {
                                        val ok = runCatching { haStats().ws(JSONObject().put("type", "ov_9292/delete_route").put("route_id", id)) }
                                        runOnUiThread {
                                            if (ok.isFailure) Toast.makeText(this@MainActivity, "Verwijderen mislukt", Toast.LENGTH_SHORT).show()
                                            else if (mySeq == seqNow()) { body.removeAllViews(); ovRoutesTab(body, seqNow) }
                                        }
                                    }
                                }.setNegativeButton("Annuleren", null).show()
                            true
                        }
                    })
                    body.addView(detail)
                }
                body.addView(ovText("Tik op een route voor de komende reizen; ingedrukt houden = verwijderen.", 12f, 0xFF777777.toInt()).apply { setPadding(0, dp(6), 0, 0) })
            }
        }
    }

    // ---------- Vertrektijden per halte (OVapi: bus, tram, metro, veer) ----------

    private class OvStop(val code: String, val name: String, val town: String, val lat: Double, val lon: Double, val codes: List<String> = listOf(code))
    @Volatile private var ovStopsCache: List<OvStop>? = null

    private fun ovGet(path: String): String {
        val c = java.net.URL("http://v0.ovapi.nl$path").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "Thuisbasis (prive)")
        c.setRequestProperty("Accept-Encoding", "gzip")
        if (c.responseCode !in 200..299) throw IOException("OVapi gaf ${c.responseCode}")
        val stream = if (c.contentEncoding == "gzip") java.util.zip.GZIPInputStream(c.inputStream) else c.inputStream
        return stream.bufferedReader().use { it.readText() }
    }

    /**
     * Alle haltepunten (TPC's) van OVapi, samengevoegd per naam + plaats (beide richtingen = één halte);
     * een week bewaard op het toestel. De lijst met haltegebieden mist veel haltes, deze niet.
     */
    private fun ovStops(): List<OvStop> {
        ovStopsCache?.let { return it }
        class P(val code: String, val name: String, val town: String, val lat: Double, val lon: Double)
        fun parse(text: String, prefix: String): List<P> {
            val o = JSONObject(text)
            val pts = ArrayList<P>(o.length())
            for (k in o.keys()) {
                val t = o.optJSONObject(k) ?: continue
                val name = t.optString("TimingPointName")
                val lat = t.optDouble("Latitude", 0.0); val lon = t.optDouble("Longitude", 0.0)
                if (name.isEmpty() || lat == 0.0 || lat.isNaN()) continue
                pts.add(P(prefix + k, name, t.optString("TimingPointTown"), lat, lon))
            }
            return pts
        }
        fun cached(file: String, path: String): String {
            val f = java.io.File(filesDir, file)
            return if (f.exists() && f.length() > 1000 && System.currentTimeMillis() - f.lastModified() < 7 * 86_400_000L) f.readText()
                else ovGet(path).also { f.writeText(it) }
        }
        // Haltepunten (TPC) hebben de meeste haltes; geeft OVapi daar geen naam/ligging bij, dan haltegebieden
        var pts = runCatching { parse(cached("ovapi_tpc.json", "/tpc/"), "") }.getOrDefault(emptyList())
        ovStopsSource = "haltepunten"
        if (pts.size < 500) {
            pts = parse(cached("ovapi_stopareas.json", "/stopareacode/"), "sa:")
            ovStopsSource = "haltegebieden"
        }
        val merged = pts.groupBy { (it.town + "|" + it.name).lowercase(NL) }.map { (_, g) ->
            OvStop(g.first().code, g.first().name, g.first().town, g.map { it.lat }.average(), g.map { it.lon }.average(), g.map { it.code })
        }
        ovStopsCache = merged
        return merged
    }
    @Volatile private var ovStopsSource = ""

    /**
     * Haltes rond een punt uit OpenStreetMap (Overpass). Nederlandse haltes hebben daar ref:IFOPT = NL:Q:<code>;
     * dat nummer is de haltecode (TPC) waarmee OVapi de vertrektijden geeft. Per naam samengevoegd (beide richtingen).
     */
    private fun ovNearby(lat: Double, lon: Double, radius: Int = 700): List<Pair<OvStop, Float>> {
        val q = "[out:json][timeout:20];(" +
            "node(around:$radius,$lat,$lon)[highway=bus_stop];" +
            "node(around:$radius,$lat,$lon)[public_transport=platform];" +
            "node(around:$radius,$lat,$lon)[railway=tram_stop];" +
            "node(around:$radius,$lat,$lon)[public_transport=stop_position];" +
            ");out tags center;"
        val c = java.net.URL("https://overpass-api.de/api/interpreter").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 30_000; c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("User-Agent", "Thuisbasis (prive Android-app)")
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.outputStream.use { it.write(("data=" + java.net.URLEncoder.encode(q, "UTF-8")).toByteArray()) }
        if (c.responseCode !in 200..299) throw IOException("OpenStreetMap gaf ${c.responseCode}")
        val els = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONArray("elements") ?: JSONArray()
        class E(val name: String, val town: String, val codes: List<String>, val lat: Double, val lon: Double)
        val list = ArrayList<E>()
        for (i in 0 until els.length()) {
            val e = els.getJSONObject(i)
            val t = e.optJSONObject("tags") ?: continue
            val name = t.optString("name")
            if (name.isEmpty()) continue
            val codes = (t.optString("ref:IFOPT") + ";" + t.optString("ref:IFOPT:quay")).split(';', ',')
                .map { it.trim() }.filter { it.startsWith("NL:Q:") }.map { it.removePrefix("NL:Q:") }.filter { it.isNotEmpty() }
            list.add(E(name, t.optString("addr:city"), codes, e.optDouble("lat"), e.optDouble("lon")))
        }
        return list.groupBy { it.name.lowercase(NL) }.map { (_, g) ->
            val la = g.map { it.lat }.average(); val lo = g.map { it.lon }.average()
            val d = FloatArray(1); android.location.Location.distanceBetween(lat, lon, la, lo, d)
            val codes = g.flatMap { it.codes }.distinct()
            OvStop(codes.firstOrNull() ?: "", g.first().name, g.firstOrNull { it.town.isNotEmpty() }?.town ?: "", la, lo, codes) to d[0]
        }.filter { it.first.codes.isNotEmpty() }.sortedBy { it.second }.take(10)
    }

    /** Eén rit (OVapi): alle haltes met tijden, live waar de bus/tram nu is; ververst elke 30 s. */
    private fun showOvRide(p: OvPass, fromStop: String) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(16)) }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ovModePill(p.type, p.line, 0xFF7A1F3D.toInt(), big = true))
            addView(ovText("richting ${p.dest}", 16f, Color.WHITE, true).apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        })
        if (p.operator.isNotEmpty()) content.addView(ovText(p.operator, 12f, 0xFF999999.toInt()).apply { setPadding(0, dp(4), 0, dp(8)) })
        // Live kaart: route, jouw halte en waar de bus/trein nu is
        val (mapView, js) = ovMap()
        content.addView(android.widget.FrameLayout(this).apply {
            clipToOutline = true
            background = GradientDrawable().apply { setColor(0xFF1E1E1E.toInt()); cornerRadius = dp(14).toFloat() }
            addView(mapView, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(240)).apply { topMargin = dp(6); bottomMargin = dp(4) })
        val liveText = ovText("Live positie zoeken…", 12f, 0xFF999999.toInt()).apply { setPadding(dp(2), 0, 0, dp(8)) }
        content.addView(liveText)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(body)
        body.addView(ovText("Laden…", 13f, 0xFF888888.toInt()))
        val dlg = sheetDialog(ScrollView(this).apply {
            addView(content)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.8).toInt())
        })
        var open = true
        var followed = false
        fun t(x: String) = runCatching { java.time.LocalDateTime.parse(x) }.getOrNull()
        val tick = object : Runnable {
            override fun run() {
                if (!open) return
                thread {
                    val r = runCatching {
                        if (p.journey.startsWith("ns:")) return@runCatching nsRideStops(p.journey.removePrefix("ns:"))
                        val o = JSONObject(ovGet("/journey/" + Uri.encode(p.journey)))
                        val j = o.optJSONObject(p.journey) ?: o.keys().asSequence().firstOrNull()?.let { o.optJSONObject(it) } ?: JSONObject()
                        val st = j.optJSONObject("Stops") ?: JSONObject()
                        st.keys().asSequence().mapNotNull { k -> st.optJSONObject(k)?.let { (k.toIntOrNull() ?: it.optInt("UserStopOrderNumber")) to it } }.sortedBy { it.first }.map { it.second }.toList()
                    }
                    runOnUiThread {
                        if (!open) return@runOnUiThread
                        body.removeAllViews()
                        val stops = r.getOrNull() ?: run { body.addView(ovText("Rit ophalen mislukt: ${r.exceptionOrNull()?.message}", 13f, 0xFFFF6B6B.toInt())); return@runOnUiThread }
                        if (stops.isEmpty()) { body.addView(ovText("Geen haltes bekend voor deze rit.", 13f, 0xFFAAAAAA.toInt())); return@runOnUiThread }
                        // Waar is het voertuig? Laatste halte met status PASSED/ARRIVED
                        val lastPassed = stops.indexOfLast { it.optString("TripStopStatus") == "PASSED" || it.optString("TripStopStatus") == "ARRIVED" }
                        // Haltes op de kaart (met ligging)
                        val pts = JSONArray()
                        stops.forEachIndexed { i, x ->
                            val la = x.optDouble("Latitude", x.optDouble("lat", 0.0)); val lo = x.optDouble("Longitude", x.optDouble("lon", 0.0))
                            if (la != 0.0 && !la.isNaN()) pts.put(JSONObject().put("lat", la).put("lon", lo).put("name", x.optString("TimingPointName"))
                                .put("mine", x.optString("TimingPointName") == fromStop).put("passed", i <= lastPassed))
                        }
                        js("setStops($pts)")
                        stops.forEachIndexed { i, x ->
                            val status = x.optString("TripStopStatus")
                            val planned = t(x.optString("TargetDepartureTime").ifEmpty { x.optString("TargetArrivalTime") })
                            val expected = t(x.optString("ExpectedDepartureTime").ifEmpty { x.optString("ExpectedArrivalTime") }) ?: planned
                            val late = if (planned != null && expected != null) java.time.Duration.between(planned, expected).toMinutes() else 0L
                            val passed = i <= lastPassed && status != "ARRIVED"
                            val here = x.optString("TimingPointName") == fromStop
                            body.addView(LinearLayout(this@MainActivity).apply {
                                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                                setPadding(dp(6), dp(7), dp(6), dp(7))
                                if (here) background = GradientDrawable().apply { setColor(0xFF3A2430.toInt()); cornerRadius = dp(10).toFloat() }
                                alpha = if (passed) 0.45f else 1f
                                // tijdlijn-bolletje: groen = hier is hij nu
                                addView(ovText(when { i == lastPassed -> "🟢"; passed -> "●"; else -> "○" }, 12f, if (passed) 0xFF888888.toInt() else 0xFF4FC3F7.toInt()).apply { minWidth = dp(26) })
                                addView(ovText(expected?.let { String.format(NL, "%02d:%02d", it.hour, it.minute) } ?: "–", 15f,
                                    if (late > 0) 0xFFFF6B6B.toInt() else Color.WHITE, true).apply { minWidth = dp(58) })
                                addView(LinearLayout(this@MainActivity).apply {
                                    orientation = LinearLayout.VERTICAL
                                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                                    addView(ovText(x.optString("TimingPointName"), 15f, Color.WHITE, here))
                                    val sub = listOfNotNull(x.optString("TimingPointTown").takeIf { it.isNotEmpty() }, if (late > 0) "+$late min" else null,
                                        if (status == "CANCEL") "vervalt" else null).joinToString(" · ")
                                    if (sub.isNotEmpty()) addView(ovText(sub, 12f, if (late > 0 || status == "CANCEL") 0xFFFF8A80.toInt() else 0xFF999999.toInt()))
                                })
                            })
                        }
                        body.addView(ovText("🟢 = hier is hij nu · ververst elke 30 s", 11f, 0xFF777777.toInt()).apply { setPadding(0, dp(8), 0, 0) })
                    }
                }
                thread {
                    val v = runCatching { if (p.journey.startsWith("ns:")) { val nr = p.journey.removePrefix("ns:"); nsVehicles().firstOrNull { it.id == "ns:$nr" || it.trip == nr } } else ovVehicleFor(p) }
                    runOnUiThread {
                        if (!open) return@runOnUiThread
                        val veh = v.getOrNull()
                        if (veh != null) {
                            js("setVehicles(" + ovVehJson(listOf(veh), { if (p.journey.startsWith("ns:")) "#003082" else "#7A1F3D" }, { p.line }, big = true) + "," + (if (!followed) "true" else "false") + ")")
                            followed = true
                            val now = java.time.LocalTime.now()
                            liveText.text = listOfNotNull("📡 Live", ovSpeed(veh).takeIf { it.isNotEmpty() }?.let { "rijdt $it" },
                                String.format(NL, "bijgewerkt %02d:%02d:%02d", now.hour, now.minute, now.second)).joinToString(" · ")
                            liveText.setTextColor(0xFF69F0AE.toInt()); liveText.textSize = 14f
                        } else liveText.text = v.exceptionOrNull()?.let { "Live positie ophalen mislukt: ${it.message}" } ?: "Geen live positie voor deze rit (nog niet vertrokken of geen gps-gegevens)"
                    }
                }
                handler.postDelayed(this, 30_000)
            }
        }
        dlg.setOnDismissListener { open = false; handler.removeCallbacks(tick); mapView.destroy() }
        dlg.show()
        handler.post(tick)
    }

    // ---------- NS (treinen): eigen sleutel van apiportal.ns.nl, alleen in de app op dit toestel ----------

    private fun nsKey() = prefs().getString("ns_key", "")!!.trim()
    private fun nsGet(path: String): JSONObject {
        val k = nsKey()
        if (k.isEmpty()) throw IOException("Geen NS-sleutel ingesteld")
        val c = java.net.URL("https://gateway.apiportal.ns.nl$path").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 20_000
        c.setRequestProperty("Ocp-Apim-Subscription-Key", k)
        c.setRequestProperty("Accept", "application/json")
        val code = c.responseCode
        if (code == 401 || code == 403) throw IOException("NS-sleutel klopt niet (fout $code)")
        if (code !in 200..299) throw IOException("NS gaf fout $code")
        return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    }
    private fun nsTime(x: String?): java.time.LocalDateTime? = runCatching {
        java.time.OffsetDateTime.parse(x!!, java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ"))
            .atZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDateTime()
    }.getOrNull() ?: runCatching { java.time.OffsetDateTime.parse(x!!).atZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDateTime() }.getOrNull()

    @Volatile private var nsStationsCache: List<OvStop>? = null
    /** Alle NS-stations in Nederland (code, naam, ligging); een week bewaard. */
    private fun nsStations(): List<OvStop> {
        nsStationsCache?.let { return it }
        val f = java.io.File(filesDir, "ns_stations.json")
        val text = if (f.exists() && f.length() > 1000 && System.currentTimeMillis() - f.lastModified() < 7 * 86_400_000L) f.readText()
            else nsGet("/reisinformatie-api/api/v2/stations").toString().also { f.writeText(it) }
        val arr = JSONObject(text).optJSONArray("payload") ?: JSONArray()
        val out = (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            if (o.optString("land", "NL") != "NL") return@mapNotNull null
            val code = o.optString("code").ifEmpty { return@mapNotNull null }
            val name = o.optJSONObject("namen")?.optString("lang")?.takeIf { it.isNotEmpty() } ?: code
            OvStop("ns:$code", name, "Station", o.optDouble("lat"), o.optDouble("lng"), listOf("ns:$code"))
        }
        nsStationsCache = out
        return out
    }

    /** Vertrekkende treinen van een station. */
    private fun nsDepartures(code: String): List<OvPass> {
        val arr = nsGet("/reisinformatie-api/api/v2/departures?station=${Uri.encode(code)}&maxJourneys=40")
            .optJSONObject("payload")?.optJSONArray("departures") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val d = arr.getJSONObject(i)
            val prod = d.optJSONObject("product")
            val cat = prod?.optString("shortCategoryName")?.takeIf { it.isNotEmpty() } ?: d.optString("trainCategory")
            val track = d.optString("actualTrack").ifEmpty { d.optString("plannedTrack") }
            val trackChanged = d.optString("actualTrack").isNotEmpty() && d.optString("plannedTrack").isNotEmpty() && d.optString("actualTrack") != d.optString("plannedTrack")
            val msgs = d.optJSONArray("messages")
            val note = (0 until (msgs?.length() ?: 0)).joinToString(" · ") { msgs!!.getJSONObject(it).optString("message") }
            val number = prod?.optString("number")?.takeIf { it.isNotEmpty() } ?: d.optString("name").filter { it.isDigit() }
            OvPass(listOf(cat, number).filter { it.isNotEmpty() }.joinToString(" "), d.optString("direction"), "TRAIN", nsTime(d.optString("plannedDateTime")), nsTime(d.optString("actualDateTime")),
                if (d.optBoolean("cancelled")) "CANCEL" else d.optString("departureStatus"), prod?.optString("operatorName") ?: "NS",
                "ns:" + (prod?.optString("number") ?: d.optString("name").filter { it.isDigit() }), code,
                if (track.isEmpty()) "" else (if (trackChanged) "spoor $track (gewijzigd)" else "spoor $track"), note)
        }.filter { (it.expected ?: it.planned)?.isAfter(java.time.LocalDateTime.now().minusMinutes(1)) == true }
    }

    /** Haltes van een trein, omgezet naar dezelfde vorm als een OVapi-rit (zodat de ritweergave hetzelfde is). */
    private fun nsRideStops(train: String): List<JSONObject> {
        val stops = nsGet("/reisinformatie-api/api/v2/journey?train=${Uri.encode(train)}").optJSONObject("payload")?.optJSONArray("stops") ?: JSONArray()
        val now = java.time.LocalDateTime.now()
        val out = ArrayList<JSONObject>()
        for (i in 0 until stops.length()) {
            val st = stops.getJSONObject(i)
            if (st.optString("status") == "PASSING") continue
            val dep = st.optJSONArray("departures")?.optJSONObject(0)
            val arr = st.optJSONArray("arrivals")?.optJSONObject(0)
            val ev = dep ?: arr ?: continue
            val planned = nsTime(ev.optString("plannedTime")); val actual = nsTime(ev.optString("actualTime")) ?: planned
            val track = ev.optString("actualTrack").ifEmpty { ev.optString("plannedTrack") }
            out.add(JSONObject()
                .put("TimingPointName", st.optJSONObject("stop")?.optString("name") ?: "")
                .put("Latitude", st.optJSONObject("stop")?.optDouble("lat", 0.0) ?: 0.0)
                .put("Longitude", st.optJSONObject("stop")?.optDouble("lng", 0.0) ?: 0.0)
                .put("TimingPointTown", if (track.isEmpty()) "" else "spoor $track")
                .put("TargetDepartureTime", planned?.toString() ?: "")
                .put("ExpectedDepartureTime", actual?.toString() ?: "")
                .put("TripStopStatus", when { ev.optBoolean("cancelled") -> "CANCEL"; actual != null && actual.isBefore(now) -> "PASSED"; else -> "PLANNED" }))
        }
        return out
    }

    /** NS-sleutel invullen (blijft alleen in de app op dit toestel). */
    private fun askNsKey(done: () -> Unit) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(ovText("Maak een gratis account op apiportal.ns.nl, vraag het product \"Ns-App\" aan en plak hier de Primary key.", 13f, 0xFFBBBBBB.toInt()))
        val input = EditText(this).apply {
            hint = "NS Primary key"; setHintTextColor(0xFF777777.toInt()); setTextColor(Color.WHITE); setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setText(nsKey())
        }
        box.addView(input)
        SheetAlert(this).setTitle("NS-treinen").setView(box)
            .setPositiveButton("Opslaan") { _, _ ->
                prefs().edit().putString("ns_key", input.text.toString().trim()).apply()
                nsStationsCache = null; java.io.File(filesDir, "ns_stations.json").delete()
                done()
            }
            .setNegativeButton("Annuleren", null).show()
    }

    // ---------- Live posities: OVapi GTFS-realtime (bus/tram/metro) en NS Virtual Train (treinen) ----------

    private class OvVehicle(val id: String, val trip: String, val route: String, val label: String, val lat: Double, val lon: Double, val time: Long, val speedKmh: Double = -1.0, val heading: Double = -1.0)

    /** Minimale protobuf-lezer (alleen wat GTFS-realtime nodig heeft). */
    private class Pb(val b: ByteArray, var p: Int, val end: Int) {
        fun more() = p < end
        fun varint(): Long { var r = 0L; var sh = 0; while (true) { val x = b[p++].toInt() and 0xff; r = r or ((x and 0x7f).toLong() shl sh); if (x and 0x80 == 0) return r; sh += 7 } }
        fun f32(): Float { val v = (b[p].toInt() and 0xff) or ((b[p + 1].toInt() and 0xff) shl 8) or ((b[p + 2].toInt() and 0xff) shl 16) or ((b[p + 3].toInt() and 0xff) shl 24); p += 4; return java.lang.Float.intBitsToFloat(v) }
        fun sub(): Pb { val l = varint().toInt(); val s = Pb(b, p, p + l); p += l; return s }
        fun str(): String { val l = varint().toInt(); val s = String(b, p, l, Charsets.UTF_8); p += l; return s }
        fun skip(wt: Int) { when (wt) { 0 -> varint(); 1 -> p += 8; 2 -> { val l = varint().toInt(); p += l }; 5 -> p += 4; else -> throw IOException("protobuf") } }
    }

    @Volatile private var ovVehCache: Pair<Long, List<OvVehicle>>? = null
    /** Alle voertuigen die nu rijden (landelijk bestand, 20 s bewaard). */
    private fun ovVehicles(): List<OvVehicle> {
        ovVehCache?.let { if (System.currentTimeMillis() - it.first < 20_000) return it.second }
        val c = java.net.URL("https://gtfs.ovapi.nl/nl/vehiclePositions.pb").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "Thuisbasis (prive)")
        if (c.responseCode !in 200..299) throw IOException("OVapi live gaf ${c.responseCode}")
        val bytes = c.inputStream.use { it.readBytes() }
        val out = ArrayList<OvVehicle>()
        val feed = Pb(bytes, 0, bytes.size)
        while (feed.more()) {
            val t = feed.varint().toInt()
            if (t ushr 3 != 2 || t and 7 != 2) { feed.skip(t and 7); continue }
            val ent = feed.sub()
            var id = ""; var trip = ""; var route = ""; var label = ""; var lat = 0.0; var lon = 0.0; var ts = 0L; var brg = -1.0; var spd = -1.0
            while (ent.more()) {
                val et = ent.varint().toInt()
                when {
                    et ushr 3 == 1 && et and 7 == 2 -> id = ent.str()
                    et ushr 3 == 4 && et and 7 == 2 -> {
                        val v = ent.sub()
                        while (v.more()) {
                            val vt = v.varint().toInt()
                            when {
                                vt ushr 3 == 1 && vt and 7 == 2 -> { val tr = v.sub(); while (tr.more()) { val x = tr.varint().toInt(); when { x ushr 3 == 1 && x and 7 == 2 -> trip = tr.str(); x ushr 3 == 5 && x and 7 == 2 -> route = tr.str(); else -> tr.skip(x and 7) } } }
                                vt ushr 3 == 2 && vt and 7 == 2 -> { val ps = v.sub(); while (ps.more()) { val x = ps.varint().toInt(); when { x ushr 3 == 1 && x and 7 == 5 -> lat = ps.f32().toDouble(); x ushr 3 == 2 && x and 7 == 5 -> lon = ps.f32().toDouble(); x ushr 3 == 3 && x and 7 == 5 -> brg = ps.f32().toDouble(); x ushr 3 == 5 && x and 7 == 5 -> spd = ps.f32().toDouble() * 3.6; else -> ps.skip(x and 7) } } }
                                vt ushr 3 == 8 && vt and 7 == 2 -> { val vd = v.sub(); while (vd.more()) { val x = vd.varint().toInt(); when { x ushr 3 == 2 && x and 7 == 2 -> label = vd.str(); else -> vd.skip(x and 7) } } }
                                vt ushr 3 == 5 && vt and 7 == 0 -> ts = v.varint()
                                else -> v.skip(vt and 7)
                            }
                        }
                    }
                    else -> ent.skip(et and 7)
                }
            }
            if (lat != 0.0 && lon != 0.0) out.add(OvVehicle(id, trip, route, label, lat, lon, ts, spd, brg))
        }
        ovVehCache = System.currentTimeMillis() to out
        return out
    }

    /** Het voertuig van deze rit (zelfde vervoerder, lijn- en ritnummer in de sleutel van OVapi). */
    private fun ovVehicleFor(p: OvPass): OvVehicle? {
        if (p.jn.isEmpty()) return null
        return ovVehicles().firstOrNull { v ->
            val tokens = (v.id + ":" + v.trip + ":" + v.label).split(Regex("[^A-Za-z0-9]+")).toSet()
            p.jn in tokens && (p.lpn.isEmpty() || p.lpn in tokens) && (p.owner.isEmpty() || tokens.any { it.equals(p.owner, true) })
        }
    }

    /** Treinen die nu rijden (NS Virtual Train), met treinnummer als label. */
    private fun nsVehicles(): List<OvVehicle> {
        var o: JSONObject? = null
        for (path in listOf("/virtual-train-api/vehicle", "/virtual-train-api/api/vehicle", "/virtual-train-api/v1/vehicle")) {
            o = runCatching { nsGet(path) }.getOrNull()
            if (o != null) break
        }
        val arr = o?.optJSONObject("payload")?.optJSONArray("treinen") ?: o?.optJSONArray("payload") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val t = arr.optJSONObject(i) ?: return@mapNotNull null
            val nr = t.optString("treinNummer").ifEmpty { t.optString("ritId") }
            val lat = t.optDouble("lat", 0.0); val lng = t.optDouble("lng", 0.0)
            if (lat == 0.0) null else OvVehicle("ns:$nr", t.optString("ritId", nr), t.optString("type"), listOf(t.optString("type"), nr).filter { it.isNotEmpty() }.joinToString(" "), lat, lng, 0L,
                t.optDouble("snelheid", -1.0), t.optDouble("richting", -1.0))
        }
    }

    /** Kaart (OpenStreetMap via Leaflet) in een WebView; geeft de view en een functie om JavaScript uit te voeren. */
    @android.annotation.SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun ovMap(): Pair<android.webkit.WebView, (String) -> Unit> {
        val queue = ArrayList<String>()
        var ready = false
        val wv = android.webkit.WebView(this)
        wv.settings.javaScriptEnabled = true
        wv.tag = NO_SWIPE
        wv.setBackgroundColor(0xFF1E1E1E.toInt())
        wv.setOnTouchListener { v, _ -> v.parent?.requestDisallowInterceptTouchEvent(true); false }
        wv.webViewClient = object : android.webkit.WebViewClient() {
            override fun onPageFinished(view: android.webkit.WebView?, url: String?) { ready = true; queue.forEach { wv.evaluateJavascript(it, null) }; queue.clear() }
        }
        val html = """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<link rel="stylesheet" href="https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.css">
<script src="https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.js"></script>
<style>html,body,#m{margin:0;height:100%;background:#1e1e1e}.lbl{color:#fff;border-radius:8px;padding:2px 6px;font:bold 12px sans-serif;white-space:nowrap;border:2px solid #fff;box-shadow:0 1px 4px #000}</style></head>
<body><div id="m"></div><script>
var map=L.map('m',{zoomControl:false}).setView([52.2,5.3],12);
L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19,attribution:'&copy; OpenStreetMap'}).addTo(map);
var stopsL=L.layerGroup().addTo(map),vehL=L.layerGroup().addTo(map),meL=L.layerGroup().addTo(map),fitted=false;
function setStops(a){stopsL.clearLayers();var pts=[];a.forEach(function(s){pts.push([s.lat,s.lon]);L.circleMarker([s.lat,s.lon],{radius:s.mine?8:4,color:s.mine?'#FFD54F':(s.passed?'#777':'#4FC3F7'),weight:2,fillOpacity:1,fillColor:s.mine?'#FFD54F':'#1e1e1e'}).bindTooltip(s.name).addTo(stopsL);});if(pts.length>1)L.polyline(pts,{color:'#4FC3F7',weight:3,opacity:.6}).addTo(stopsL);if(pts.length&&!fitted){map.fitBounds(pts,{padding:[24,24]});fitted=true;}}
function setVehicles(a,follow){vehL.clearLayers();a.forEach(function(v){var big=v.big?1:0;var sz=big?40:22;var arrow=(v.heading>=0)?'<div style="position:absolute;left:0;top:0;width:'+sz+'px;height:'+sz+'px;transform:rotate('+v.heading+'deg)"><div style="margin:-9px auto 0;width:0;height:0;border-left:7px solid transparent;border-right:7px solid transparent;border-bottom:11px solid '+v.color+'"></div></div>':'';var dot='<div style="position:relative;width:'+sz+'px;height:'+sz+'px">'+arrow+'<div style="width:'+sz+'px;height:'+sz+'px;border-radius:50%;background:'+v.color+';border:3px solid '+(big?'#FFC917':'#fff')+';box-sizing:border-box;box-shadow:0 0 0 '+(big?'6px rgba(255,201,23,.35)':'0')+',0 2px 6px #000"></div></div>';var lab='<div class="lbl" style="background:'+v.color+';margin-left:4px">'+v.label+(v.speed?'<br><span style="font-size:'+(big?14:11)+'px">'+v.speed+'</span>':'')+'</div>';L.marker([v.lat,v.lon],{zIndexOffset:big?1000:0,icon:L.divIcon({className:'',html:'<div style="display:flex;align-items:center">'+dot+lab+'</div>',iconSize:null,iconAnchor:[sz/2,sz/2]})}).bindPopup(v.info||v.label).addTo(vehL);});if(follow&&a.length)map.panTo([a[0].lat,a[0].lon]);}
function setMe(lat,lon,zoom){meL.clearLayers();L.circleMarker([lat,lon],{radius:8,color:'#fff',weight:3,fillColor:'#2196F3',fillOpacity:1}).addTo(meL);if(zoom)map.setView([lat,lon],zoom);}
</script></body></html>"""
        wv.loadDataWithBaseURL("https://thuisbasis.app/", html, "text/html", "utf-8", null)
        val run: (String) -> Unit = { js -> if (ready) wv.evaluateJavascript(js, null) else queue.add(js) }
        return wv to run
    }
    private fun ovEsc(x: String) = x.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun ovSpeed(v: OvVehicle) = if (v.speedKmh >= 0) "${v.speedKmh.roundToIntSafe()} km/u" else ""
    private fun Double.roundToIntSafe() = if (isNaN()) 0 else Math.round(this).toInt()
    private fun ovVehJson(list: List<OvVehicle>, color: (OvVehicle) -> String, label: (OvVehicle) -> String, big: Boolean = false): String =
        JSONArray(list.map { v -> JSONObject().put("lat", v.lat).put("lon", v.lon).put("label", ovEsc(label(v))).put("color", color(v))
            .put("speed", ovSpeed(v)).put("heading", if (v.heading >= 0) v.heading else -1.0).put("big", big)
            .put("info", ovEsc(listOf(label(v), ovSpeed(v), v.id).filter { it.isNotEmpty() }.distinct().joinToString(" · "))) }).toString()

    /** OV-radar: alle bussen, trams, metro's en treinen rond je locatie, live. Alleen zolang hij open staat. */
    private fun showOvRadar() {
        val root = android.widget.FrameLayout(this).apply { setBackgroundColor(0xFF121212.toInt()) }
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val (wv, js) = ovMap()
        root.addView(wv, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val status = ovText("Locatie bepalen…", 13f, Color.WHITE, true).apply {
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply { setColor(0xCC000000.toInt()); cornerRadius = dp(16).toFloat() }
        }
        root.addView(status, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { setMargins(dp(12), dp(40), 0, 0) })
        root.addView(ovText("✕", 22f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; isClickable = true; contentDescription = "Sluiten"
            background = GradientDrawable().apply { setColor(0xCC000000.toInt()); cornerRadius = dp(22).toFloat() }
            setOnClickListener { d.dismiss() }
        }, android.widget.FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(36), dp(12), 0) })
        d.setContentView(root)
        var open = true
        var here: android.location.Location? = null
        val tick = object : Runnable {
            override fun run() {
                if (!open) return
                val loc = here ?: return
                status.text = "Live posities ophalen…"
                thread {
                    val buses = runCatching {
                        ovVehicles().filter { v -> val r = FloatArray(1); android.location.Location.distanceBetween(loc.latitude, loc.longitude, v.lat, v.lon, r); r[0] < 4_000 }
                    }
                    val trains = if (nsKey().isEmpty()) Result.success(emptyList()) else runCatching {
                        nsVehicles().filter { v -> val r = FloatArray(1); android.location.Location.distanceBetween(loc.latitude, loc.longitude, v.lat, v.lon, r); r[0] < 15_000 }
                    }
                    runOnUiThread {
                        if (!open) return@runOnUiThread
                        val b = buses.getOrDefault(emptyList()); val t = trains.getOrDefault(emptyList())
                        js("setVehicles(" + ovVehJson(b + t, { if (it.id.startsWith("ns:")) "#003082" else "#1565C0" },
                            { v -> if (v.id.startsWith("ns:")) v.label else v.label.ifEmpty { v.id.split(':', '_').firstOrNull { p -> p.any { it.isLetter() } } ?: "•" } }) + ",false)")
                        val now = java.time.LocalTime.now()
                        status.text = listOfNotNull("${b.size} bus/tram/metro", if (nsKey().isNotEmpty()) "${t.size} treinen" else null,
                            String.format(NL, "%02d:%02d:%02d", now.hour, now.minute, now.second),
                            buses.exceptionOrNull()?.let { "fout: ${it.message}" }).joinToString(" · ")
                    }
                }
                handler.postDelayed(this, 30_000)
            }
        }
        d.setOnDismissListener { open = false; handler.removeCallbacks(tick); wv.destroy() }
        d.show()
        ovLocate { loc ->
            if (loc == null) { status.text = "Locatie niet bekend"; return@ovLocate }
            here = loc
            js("setMe(${loc.latitude},${loc.longitude},14)")
            handler.post(tick)
        }
    }

    /** TPC's van een halte; bij een oude favoriet (alleen naam) opzoeken in de lijst. */
    private fun ovCodesFor(s: OvStop): List<String> =
        if (s.code.startsWith("ns:")) listOf(s.code)
        else if (s.codes.any { c -> c.isNotEmpty() && c.all { it.isDigit() } }) s.codes
        else ovStops().firstOrNull { it.name == s.name && it.town == s.town }?.codes ?: s.codes

    private class OvPass(val line: String, val dest: String, val type: String, val planned: java.time.LocalDateTime?, val expected: java.time.LocalDateTime?, val status: String, val operator: String, val journey: String = "", val stopName: String = "", val track: String = "", val note: String = "", val owner: String = "", val lpn: String = "", val jn: String = "")

    /** Vertrekken van een of meer haltepunten (TPC's). */
    private fun ovDepartures(codes: List<String>): List<OvPass> {
        val out = ArrayList<OvPass>()
        fun t(s: String) = runCatching { java.time.LocalDateTime.parse(s) }.getOrNull()
        fun collect(o: JSONObject, depth: Int) {
            o.optJSONObject("Passes")?.let { passes ->
                for (pk in passes.keys()) {
                    val p = passes.optJSONObject(pk) ?: continue
                    val st = p.optString("TripStopStatus")
                    if (st == "PASSED") continue
                    out.add(OvPass(p.optString("LinePublicNumber"), p.optString("DestinationName50"), p.optString("TransportType"),
                        t(p.optString("TargetDepartureTime")), t(p.optString("ExpectedDepartureTime")), st, p.optString("OperatorCode"),
                        pk, p.optString("TimingPointName"), owner = p.optString("DataOwnerCode"), lpn = p.optString("LinePlanningNumber"),
                        jn = p.optString("JourneyNumber")))
                }
                return
            }
            if (depth < 3) for (k in o.keys()) o.optJSONObject(k)?.let { collect(it, depth + 1) }
        }
        val (areas, tpcs) = codes.distinct().partition { it.startsWith("sa:") }
        tpcs.chunked(10).forEach { chunk -> collect(JSONObject(ovGet("/tpc/" + chunk.joinToString(","))), 0) }
        areas.map { it.removePrefix("sa:") }.chunked(10).forEach { chunk -> collect(JSONObject(ovGet("/stopareacode/" + chunk.joinToString(","))), 0) }
        val now = java.time.LocalDateTime.now().minusMinutes(1)
        return out.filter { (it.expected ?: it.planned)?.isAfter(now) == true }.sortedBy { it.expected ?: it.planned }
    }

    /** Geeft een functie terug die het automatisch verversen stopt. */
    private fun ovDeparturesTab(body: LinearLayout, seqNow: () -> Int): () -> Unit {
        val mySeq = seqNow()
        var stopped = false
        var refresh: Runnable? = null
        val stop = { stopped = true; refresh?.let { handler.removeCallbacks(it) }; Unit }
        val input = EditText(this).apply {
            hint = "Zoek een halte (bijv. Amersfoort Centraal)"; setHintTextColor(0xFF777777.toInt()); setTextColor(Color.WHITE); setSingleLine(); textSize = 16f
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(14).toFloat() }
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        body.addView(input)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
        body.addView(list)
        fun favs(): MutableList<JSONObject> = runCatching { JSONArray(prefs().getString("ov_fav_stops", "[]")) }.getOrDefault(JSONArray())
            .let { a -> (0 until a.length()).map { a.getJSONObject(it) }.toMutableList() }
        fun saveFavs(l: List<JSONObject>) = prefs().edit().putString("ov_fav_stops", JSONArray(l).toString()).apply()
        lateinit var showHome: () -> Unit
        fun stopRow(s: OvStop, star: Boolean, onClick: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(12), dp(10)); isClickable = true
            background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(12).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
            // Logo: NS voor treinstations, blauwe bustegel voor haltes
            addView(ImageView(this@MainActivity).apply {
                setImageResource(if (s.code.startsWith("ns:")) R.drawable.logo_ns else R.drawable.ic_bus_badge)
                clipToOutline = true
                background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(Color.TRANSPARENT) }
                contentDescription = if (s.code.startsWith("ns:")) "Treinstation" else "Bushalte"
            }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(ovText(s.name, 15f, Color.WHITE, true))
                if (s.town.isNotEmpty()) addView(ovText(s.town, 12f, 0xFF999999.toInt()))
            })
            if (star) addView(ovText("★", 18f, 0xFFFFD54F.toInt()))
            setOnClickListener { onClick() }
        }
        fun showStop(s: OvStop) {
            refresh?.let { handler.removeCallbacks(it) }
            list.removeAllViews()
            val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(ovText("‹", 26f, 0xFF4FC3F7.toInt(), true).apply { setPadding(dp(4), 0, dp(12), 0); isClickable = true; setOnClickListener { showHome() } })
            head.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(ovText(s.name, 18f, Color.WHITE, true)); addView(ovText(s.town, 12f, 0xFF999999.toInt()))
            })
            val isFav = favs().any { it.optString("name") == s.name && it.optString("town") == s.town }
            head.addView(ovText(if (isFav) "★" else "☆", 26f, 0xFFFFD54F.toInt()).apply {
                setPadding(dp(12), 0, dp(4), 0); isClickable = true
                setOnClickListener {
                    val f = favs()
                    if (f.removeAll { it.optString("name") == s.name && it.optString("town") == s.town }) { text = "☆" }
                    else { f.add(JSONObject().put("code", s.code).put("codes", JSONArray(s.codes)).put("name", s.name).put("town", s.town).put("lat", s.lat).put("lon", s.lon)); text = "★" }
                    saveFavs(f)
                }
            })
            list.addView(head)
            val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
            list.addView(rows)
            rows.addView(ovText("Laden…", 13f, 0xFF888888.toInt()))
            val r = object : Runnable {
                override fun run() {
                    if (stopped || mySeq != seqNow()) return
                    thread {
                        val res = runCatching { if (s.code.startsWith("ns:")) nsDepartures(s.code.removePrefix("ns:")) else ovDepartures(ovCodesFor(s)) }
                        // Hoe ver is een rijdende bus nog? Voor de eerste paar: haltes tot hier
                        val remaining = HashMap<String, Int>()
                        if (!s.code.startsWith("ns:")) res.getOrNull()?.filter { it.status == "DRIVING" && it.journey.isNotEmpty() }?.take(4)?.forEach { pp ->
                            runCatching {
                                val o = JSONObject(ovGet("/journey/" + Uri.encode(pp.journey)))
                                val j = o.optJSONObject(pp.journey) ?: o.keys().asSequence().firstOrNull()?.let { o.optJSONObject(it) } ?: return@runCatching
                                val st = j.optJSONObject("Stops") ?: return@runCatching
                                val list = st.keys().asSequence().mapNotNull { k -> st.optJSONObject(k)?.let { (k.toIntOrNull() ?: 0) to it } }.sortedBy { it.first }.map { it.second }.toList()
                                val last = list.indexOfLast { it.optString("TripStopStatus") == "PASSED" || it.optString("TripStopStatus") == "ARRIVED" }
                                val mine = list.indexOfFirst { it.optString("TimingPointName") == pp.stopName }
                                if (mine > last && last >= 0) remaining[pp.journey] = mine - last - 1
                            }
                        }
                        runOnUiThread {
                            if (stopped || mySeq != seqNow() || rows.parent == null) return@runOnUiThread
                            rows.removeAllViews()
                            val ps = res.getOrNull() ?: run { rows.addView(ovText("Ophalen mislukt: ${res.exceptionOrNull()?.message}", 13f, 0xFFFF6B6B.toInt())); return@runOnUiThread }
                            if (ps.isEmpty()) rows.addView(ovText("Geen vertrekken in de komende tijd.", 13f, 0xFFAAAAAA.toInt()))
                            val now = java.time.LocalDateTime.now()
                            ps.take(40).forEach { p ->
                                val t = p.expected ?: p.planned
                                val late = if (p.planned != null && p.expected != null) java.time.Duration.between(p.planned, p.expected).toMinutes() else 0L
                                val mins = t?.let { java.time.Duration.between(now, it).toMinutes() } ?: 0L
                                val cancelled = p.status == "CANCEL"
                                rows.addView(LinearLayout(this@MainActivity).apply {
                                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                                    setPadding(dp(4), dp(8), dp(4), dp(8))
                                    if (p.journey.isNotEmpty()) { isClickable = true; setOnClickListener { showOvRide(p, s.name) } }
                                    addView(ovModePill(p.type, p.line, 0xFF7A1F3D.toInt()).apply { minimumWidth = dp(76) })
                                    addView(LinearLayout(this@MainActivity).apply {
                                        orientation = LinearLayout.VERTICAL
                                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                                        addView(ovText(p.dest, 15f, if (cancelled) 0xFF888888.toInt() else Color.WHITE).apply {
                                            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                                            if (cancelled) paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                                        })
                                        addView(ovText(listOfNotNull(p.planned?.let { String.format(NL, "%02d:%02d", it.hour, it.minute) },
                                            if (late > 0) "+$late min" else null, if (cancelled) "vervalt" else null, p.track.takeIf { it.isNotEmpty() },
                                            remaining[p.journey]?.let { n -> if (n == 0) "volgende halte is hier" else "nog $n halte" + (if (n > 1) "s" else "") },
                                            p.operator.takeIf { it.isNotEmpty() }).joinToString(" · "),
                                            12f, if (late > 0 || cancelled || p.track.contains("gewijzigd")) 0xFFFF8A80.toInt() else 0xFF999999.toInt()))
                                        if (p.note.isNotEmpty()) addView(ovText("⚠ ${p.note}", 12f, 0xFFFFB74D.toInt()))
                                    })
                                    addView(ovText(when { cancelled -> "–"; mins <= 0 -> "nu"; mins < 60 -> "$mins min"; else -> String.format(NL, "%02d:%02d", t!!.hour, t.minute) },
                                        16f, if (p.status == "DRIVING" || p.status == "ARRIVED") 0xFF69F0AE.toInt() else Color.WHITE, true))
                                })
                            }
                            rows.addView(ovText(if (s.code.startsWith("ns:")) "Ververst elke 30 s · bron: NS · tik op een trein voor alle stations" else "🟢 = rijdt al (live) · ververst elke 30 s · bron: OVapi · tik op een rit voor alle haltes", 11f, 0xFF777777.toInt()).apply { setPadding(0, dp(8), 0, 0) })
                        }
                    }
                    handler.postDelayed(this, 30_000)
                }
            }
            refresh = r
            handler.post(r)
        }
        showHome = {
            refresh?.let { handler.removeCallbacks(it) }
            list.removeAllViews()
            val f = favs()
            if (f.isNotEmpty()) {
                list.addView(ovText("FAVORIETEN", 12f, 0xFF999999.toInt(), true).apply { letterSpacing = 0.06f; setPadding(dp(2), dp(4), 0, dp(6)) })
                f.forEach { o ->
                    val cs = o.optJSONArray("codes")?.let { a -> (0 until a.length()).map { a.optString(it) } }?.filter { it.isNotEmpty() } ?: listOf(o.optString("code"))
                    val s = OvStop(o.optString("code"), o.optString("name"), o.optString("town"), o.optDouble("lat"), o.optDouble("lon"), cs)
                    list.addView(stopRow(s, true) { showStop(s) })
                }
            }
            val nearBtn = ovText("📍  Haltes in de buurt", 15f, 0xFF4FC3F7.toInt(), true).apply {
                setPadding(dp(4), dp(10), 0, dp(10)); isClickable = true
                setOnClickListener {
                    if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                        checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
                        Toast.makeText(this@MainActivity, "Geef toegang tot je locatie en tik nog eens", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    val lm = getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
                    val label = this
                    label.text = "📍  Locatie bepalen…"
                    // Eerst een verse locatie vragen (max. 8 s); anders de laatst bekende
                    fun lastKnown() = listOf(android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.PASSIVE_PROVIDER)
                        .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }.maxByOrNull { it.time }
                    fun withLocation(cb: (android.location.Location?) -> Unit) {
                        val provider = listOf(android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.GPS_PROVIDER).firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
                        if (provider == null || android.os.Build.VERSION.SDK_INT < 30) { cb(lastKnown()); return }
                        var done = false
                        val cancel = android.os.CancellationSignal()
                        this@MainActivity.handler.postDelayed({ if (!done) { done = true; cancel.cancel(); cb(lastKnown()) } }, 8_000)
                        runCatching {
                            lm.getCurrentLocation(provider, cancel, mainExecutor) { l -> if (!done) { done = true; cb(l ?: lastKnown()) } }
                        }.onFailure { if (!done) { done = true; cb(lastKnown()) } }
                    }
                    withLocation { loc -> if (loc == null) { label.text = "📍  Haltes in de buurt"; Toast.makeText(this@MainActivity, "Locatie niet bekend; staat locatie aan?", Toast.LENGTH_LONG).show(); return@withLocation }
                    label.text = "📍  Haltes zoeken…"
                    thread {
                        val r = runCatching {
                            // Zoekgebied vergroten tot er 10 haltes zijn (700 m → 1,5 km → 3 km)
                            var near = ovNearby(loc.latitude, loc.longitude, 700)
                            if (near.size < 10) near = ovNearby(loc.latitude, loc.longitude, 1500)
                            if (near.size < 10) near = ovNearby(loc.latitude, loc.longitude, 3000)
                            // Treinstations (NS) erbij: de 3 dichtstbijzijnde binnen 15 km
                            val trains = if (nsKey().isEmpty()) emptyList() else runCatching {
                                nsStations().map { st -> val d = FloatArray(1); android.location.Location.distanceBetween(loc.latitude, loc.longitude, st.lat, st.lon, d); st to d[0] }
                                    .filter { it.second < 15_000 }.sortedBy { it.second }.take(3)
                            }.getOrDefault(emptyList())
                            // Stations en haltes door elkaar, op afstand
                            (trains + near).sortedBy { it.second }
                        }
                        runOnUiThread {
                            if (mySeq != seqNow()) return@runOnUiThread
                            label.text = "📍  Haltes in de buurt"
                            val near = r.getOrNull() ?: run { Toast.makeText(this@MainActivity, "Mislukt: ${r.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                            (list.findViewWithTag<View>("ov_near"))?.let { list.removeView(it) }
                            val box = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; tag = "ov_near" }
                            near.forEach { (s, d) -> box.addView(stopRow(OvStop(s.code, s.name, listOf(s.town, if (d >= 1000) String.format(NL, "%.1f km", d / 1000) else "${d.toInt()} m").filter { it.isNotEmpty() }.joinToString(" · "), s.lat, s.lon, s.codes), false) { showStop(s) }) }
                            if (near.isEmpty()) box.addView(ovText("Geen haltes gevonden.", 13f, 0xFFFF8A80.toInt()))
                            box.addView(ovText(String.format(NL, "Je locatie: ±%d m nauwkeurig, %d min oud · haltes uit OpenStreetMap", loc.accuracy.toInt(),
                                (System.currentTimeMillis() - loc.time) / 60_000), 11f, 0xFF777777.toInt()).apply { setPadding(dp(4), 0, 0, dp(6)) })
                            list.addView(box, list.indexOfChild(label) + 1)
                        }
                    }
                    }
                }
            }
            list.addView(nearBtn)
            list.addView(ovText("🛰  OV-radar: live kaart van alles om je heen", 14f, 0xFF4FC3F7.toInt(), true).apply {
                setPadding(dp(4), dp(4), 0, dp(10)); isClickable = true
                setOnClickListener { showOvRadar() }
            })
            // Haltes in de buurt meteen tonen (als locatie al mag)
            if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) nearBtn.performClick()
            list.addView(ovText("Typ een haltenaam om te zoeken. Tik op ☆ bij een halte om hem hier te bewaren.", 12f, 0xFF777777.toInt()).apply { setPadding(dp(4), dp(4), 0, 0) })
            list.addView(ovText(if (nsKey().isEmpty()) "🚆  Treinen toevoegen (NS-sleutel invullen)" else "🚆  NS-sleutel wijzigen", 13f,
                if (nsKey().isEmpty()) 0xFF4FC3F7.toInt() else 0xFF777777.toInt(), nsKey().isEmpty()).apply {
                setPadding(dp(4), dp(12), 0, dp(4)); isClickable = true
                setOnClickListener { askNsKey { showHome() } }
            })
        }
        val search = Runnable {
            val q = input.text.toString().trim()
            if (q.length < 2) { showHome(); return@Runnable }
            refresh?.let { handler.removeCallbacks(it) }
            list.removeAllViews(); list.addView(ovText("Zoeken…", 13f, 0xFF888888.toInt()))
            thread {
                val r = runCatching {
                    val words = q.lowercase(NL).split(Regex("\\s+")).filter { it.isNotEmpty() }
                    val trains = if (nsKey().isEmpty()) emptyList() else runCatching { nsStations() }.getOrDefault(emptyList())
                    (trains + ovStops()).filter { s -> val hay = (s.town + " " + s.name).lowercase(NL); words.all { it in hay } }
                        .sortedWith(compareBy<OvStop>({ !it.code.startsWith("ns:") }, { !it.name.lowercase(NL).startsWith(words.first()) && !it.town.lowercase(NL).startsWith(words.first()) }, { it.name.length })).take(30)
                }
                runOnUiThread {
                    if (mySeq != seqNow() || input.text.toString().trim() != q) return@runOnUiThread
                    list.removeAllViews()
                    val found = r.getOrNull() ?: run { list.addView(ovText("Haltes ophalen mislukt: ${r.exceptionOrNull()?.message}", 13f, 0xFFFF6B6B.toInt())); return@runOnUiThread }
                    if (found.isEmpty()) list.addView(ovText("Geen halte gevonden.", 13f, 0xFFAAAAAA.toInt()))
                    found.forEach { s -> list.addView(stopRow(s, false) { showStop(s) }) }
                }
            }
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) { handler.removeCallbacks(search); handler.postDelayed(search, 400) }
        })
        showHome()
        return { stop(); handler.removeCallbacks(search) }
    }

    private fun sheetDialog(content: View): Dialog {
        val dialog = sheet()
        // Omlaag vegen sluit het blad (zoals bij de andere bladen); de lijst erin scrollt eerst zelf
        dialog.setContentView(SwipeSheet(this, content, noIntercept = null, onUp = {}, onDown = { dialog.dismiss() },
            scroller = null, canSwipeUp = false))
        dialog.window?.apply {
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt())
                cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f)
            })
            setGravity(Gravity.BOTTOM)
            setLayout(sheetWidth(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        return dialog
    }

    private fun sheetRow(text: String, color: Int = 0xFF2A2A2A.toInt(), dark: Boolean = false, onClick: () -> Unit) =
        TextView(this).apply {
            this.text = text
            textSize = 15f
            setTextColor(if (dark) Color.BLACK else Color.WHITE)
            if (dark) setTypeface(typeface, Typeface.BOLD)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(12), dp(14), dp(12), dp(14))
            background = GradientDrawable().apply { setColor(color); cornerRadius = dp(10).toFloat() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun fmtSec(sec: Double): String {
        val t = sec.toLong()
        return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
    }

    private fun showKodiSheet() {
        if (!kodiConfigured()) {
            SheetAlert(this)
                .setTitle("Kodi")
                .setMessage(
                    "Zet in Kodi aan: Instellingen → Diensten → Bediening → \"Bediening via HTTP toestaan\" " +
                        "(poort 8080, kies een gebruikersnaam en wachtwoord).\n\nVul daarna het wachtwoord in via ⚙ → API's → Kodi."
                )
                .setPositiveButton("Naar instellingen") { _, _ -> showSettings(true); showSettingsPage(PAGE_KODI) }
                .setNeutralButton("Alleen Kodi openen") { _, _ -> MEDIA_APPS.firstOrNull { it.pkg == KODI_PKG }?.let { launchApp(it) } }
                .setNegativeButton("Annuleren", null)
                .show()
            return
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        val dialog = sheetDialog(content)
        val title = TextView(this).apply {
            text = "Kodi"
            textSize = 19f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        }
        val status = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(0, dp(4), 0, dp(8))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            addView(list)
            isScrollbarFadingEnabled = false
            if (Build.VERSION.SDK_INT >= 29) {
                scrollBarSize = dp(8)
                verticalScrollbarThumbDrawable = GradientDrawable().apply {
                    setColor(0xFF8D8D8D.toInt()); cornerRadius = dp(4).toFloat()
                }
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        val letters = listOf("#") + ('A'..'Z').map { it.toString() }
        val firstRow = HashMap<String, View>()
        val bubble = TextView(this).apply {
            textSize = 28f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(0xCC333333.toInt()); cornerRadius = dp(14).toFloat() }
            visibility = View.GONE
        }
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            tag = NO_SWIPE   // letterbalk: slepen kiest een letter, niet het blad sluiten
            layoutParams = LinearLayout.LayoutParams(dp(28), ViewGroup.LayoutParams.MATCH_PARENT).apply { marginStart = dp(4) }
            background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(14).toFloat() }
            letters.forEach { l ->
                addView(TextView(this@MainActivity).apply {
                    text = l
                    textSize = 10f
                    setTextColor(0xFFBBBBBB.toInt())
                    setTypeface(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                })
            }
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE -> {
                        val i = (ev.y / v.height * letters.size).toInt().coerceIn(0, letters.size - 1)
                        val target = letters.drop(i).firstNotNullOfOrNull { firstRow[it] }
                            ?: letters.take(i).reversed().firstNotNullOfOrNull { firstRow[it] }
                        target?.let { scroll.scrollTo(0, it.top) }
                        bubble.text = letters[i]
                        bubble.visibility = View.VISIBLE
                        true
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        bubble.postDelayed({ bubble.visibility = View.GONE }, 400)
                        true
                    }
                    else -> false
                }
            }
        }
        content.addView(title)
        content.addView(kodiTargetBar { dialog.dismiss(); showKodiSheet() })
        content.addView(status)
        content.addView(android.widget.FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(460))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(scroll)
                addView(strip)
            }, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(bubble, android.widget.FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER))
        })

        // Pad als stapel (bestand, naam); leeg = de bronnen. Scrollpositie per map onthouden.
        val stack = ArrayList<Pair<String, String>>()
        var showAll = false
        val scrollPos = HashMap<String, Int>()
        var seq = 0
        lateinit var load: () -> Unit
        fun go(push: Pair<String, String>?) {
            scrollPos[stack.lastOrNull()?.first ?: ""] = scroll.scrollY
            if (push != null) stack.add(push) else if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
            load()
        }
        load = {
            val my = ++seq
            val dir = stack.lastOrNull()
            title.text = dir?.second ?: "Kodi"
            status.text = "Laden…"
            list.removeAllViews()
            firstRow.clear()
            thread {
                if (dir == null && !kodi.ping()) {
                    runOnUiThread { if (my == seq) status.text = "GoogleTV-box en Kodi aanzetten…" }
                    kodiEnsureRunning()
                }
                val r = runCatching {
                    if (dir == null) (if (showAll) kodi.sources() else kodiRoot()) else kodi.list(dir.first)
                }
                val playing = if (dir == null) runCatching { kodi.state() }.getOrNull() else null
                runOnUiThread {
                    if (my != seq) return@runOnUiThread
                    val entries = r.getOrNull()
                    if (entries == null) {
                        status.text = "Kodi niet bereikbaar: ${r.exceptionOrNull()?.message}"
                        list.addView(sheetRow("▶   Kodi openen op de tv", 0xFF17B2E7.toInt(), dark = true) {
                            status.text = "Kodi starten…"
                            thread { kodiEnsureRunning(); runOnUiThread { load() } }
                        })
                        return@runOnUiThread
                    }
                    if (dir != null) list.addView(sheetRow("←   Terug") { go(null) })
                    if (dir == null) list.addView(sheetRow(if (showAll) "↺   Alleen Series en Movies" else "☰   Alle bronnen in Kodi tonen") {
                        showAll = !showAll; load()
                    })
                    playing?.let { st ->
                        list.addView(sheetRow("💬   Ondertitels & audio · ${st.title}", 0xFF17B2E7.toInt(), dark = true) {
                            showKodiSubsSheet()
                        })
                    }
                    val files = entries.count { !it.isDir }
                    status.text = if (dir == null) "Kies een map" else
                        listOfNotNull(
                            entries.count { it.isDir }.takeIf { it > 0 }?.let { "$it mappen" },
                            files.takeIf { it > 0 }?.let { "$it video's" },
                        ).joinToString(" · ").ifEmpty { "Lege map" }
                    val toCheck = ArrayList<Pair<KodiApi.Entry, (KodiApi.Entry) -> Unit>>()
                    entries.forEach { e ->
                        val label = if (e.isDir) e.label else e.label.substringBeforeLast('.').ifEmpty { e.label }
                        val pathHint = if (dir == null) "\n" + e.file.replace(Regex("//[^/@]*@"), "//") else ""
                        var cur = e
                        val labelView = TextView(this).apply {
                            textSize = 15f
                            setTextColor(Color.WHITE)
                            maxLines = 2
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        val badge = TextView(this).apply {
                            textSize = 12f
                            setTypeface(typeface, Typeface.BOLD)
                            setPadding(dp(8), dp(3), dp(8), dp(3))
                            visibility = View.GONE
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { marginStart = dp(8) }
                        }
                        val bg = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(10).toFloat() }
                        val v = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(12), dp(14), dp(12), dp(14))
                            background = bg
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = dp(6) }
                            isClickable = true
                            addView(labelView)
                            addView(badge)
                            setOnClickListener { if (cur.isDir) go(cur.file to cur.label) else kodiPlay(cur) { dialog.dismiss() } }
                        }
                        fun show(x: KodiApi.Entry) {
                            cur = x
                            labelView.text = "${if (x.isDir) "📁" else "🎬"}   $label$pathHint"
                            labelView.setTextColor(if (x.played) 0xFF9E9E9E.toInt() else Color.WHITE)
                            bg.setColor(if (x.played) 0xFF232323.toInt() else 0xFF2A2A2A.toInt())
                            when {
                                x.isDir -> badge.visibility = View.GONE
                                x.played -> {
                                    badge.text = "✓ Bekeken"
                                    badge.setTextColor(Color.BLACK)
                                    badge.background = GradientDrawable().apply { setColor(0xFF4CAF50.toInt()); cornerRadius = dp(10).toFloat() }
                                    badge.visibility = View.VISIBLE
                                }
                                x.resumeSec > 0 -> {
                                    val pct = if (x.totalSec > 0) " · ${(x.resumeSec * 100 / x.totalSec).toInt()}%" else ""
                                    badge.text = "◐ ${fmtSec(x.resumeSec)}$pct"
                                    badge.setTextColor(Color.BLACK)
                                    badge.background = GradientDrawable().apply { setColor(0xFFFFB300.toInt()); cornerRadius = dp(10).toFloat() }
                                    badge.visibility = View.VISIBLE
                                }
                                else -> badge.visibility = View.GONE
                            }
                        }
                        show(e)
                        if (!e.isDir && !e.hasInfo) toCheck.add(e to { x: KodiApi.Entry -> show(x) })
                        list.addView(v)
                        val c = label.firstOrNull()?.uppercaseChar()
                        firstRow.putIfAbsent(if (c != null && c in 'A'..'Z') c.toString() else "#", v)
                    }
                    val y = scrollPos[dir?.first ?: ""] ?: 0
                    scroll.post { scroll.scrollTo(0, y) }
                    // Kijkstatus los ophalen als Kodi die niet in de maplijst meegaf
                    if (toCheck.isNotEmpty()) thread {
                        for ((entry, update) in toCheck.take(150)) {
                            if (my != seq || !dialog.isShowing) break
                            val d = runCatching { kodi.details(entry) }.getOrNull() ?: continue
                            if (d.played || d.resumeSec > 0) runOnUiThread { if (my == seq) update(d) }
                        }
                    }
                }
            }
        }
        // Terug-knop van de telefoon: eerst een map omhoog
        dialog.setOnKeyListener { _, keyCode, ev ->
            if (keyCode == KeyEvent.KEYCODE_BACK && ev.action == KeyEvent.ACTION_UP && stack.isNotEmpty()) {
                go(null); true
            } else keyCode == KeyEvent.KEYCODE_BACK && stack.isNotEmpty()
        }
        dialog.show()
        // Meteen tv en receiver klaarzetten, zodat je kunt kiezen en kijken
        thread { prepareWatching(SOURCE_APPS) }
        load()
    }

    /** Kodi draait en luistert? Zo niet: box aan en Kodi starten, dan wachten tot hij antwoordt. */
    @Volatile private var kodiLaunchAt = 0L
    @Volatile private var kodiLaunchThreads: List<Thread> = emptyList()
    /** Foutmelding van de laatste ADB-startopdracht (null = gelukt). */
    @Volatile private var kodiLaunchError: String? = null

    /**
     * Kodi openen op de gekozen ontvanger: aanzetten en Kodi naar voren halen, tegelijk (niet na elkaar)
     * en zonder te wachten. Een al draaiende Kodi komt zo ook naar voren (anders speelt hij zonder beeld).
     */
    private fun kodiLaunch() {
        kodiLaunchAt = System.currentTimeMillis()
        val launch = "monkey -p $KODI_PKG -c android.intent.category.LEANBACK_LAUNCHER -c android.intent.category.LAUNCHER 1"
        val remote = if (kodiOnTv) TVPLUS_REMOTE else MEDIA_REMOTE
        val adb = if (kodiOnTv) TVPLUS_ADB else MEDIA_ADB
        kodiLaunchError = null
        // Twee wegen tegelijk: de Android TV-afstandsbediening (app openen) én ADB. Werkt er één niet, dan de ander.
        kodiLaunchThreads = listOf(
            thread {
                quietService("remote/turn_on", JSONObject().put("entity_id", remote))
                quietService("remote/turn_on", JSONObject().put("entity_id", remote).put("activity", KODI_PKG))
            },
            thread {
                kodiLaunchError = runCatching {
                    haRequest("POST", "/api/services/androidtv/adb_command", JSONObject().put("entity_id", adb).put("command", launch).toString())
                }.exceptionOrNull()?.let { it.message ?: "onbekende fout" }
            },
        )
    }

    /** Wacht (max ~30 s) tot Kodi antwoordt; start hem zo nodig (nog een keer). [progress] krijgt de huidige stap. */
    private fun kodiEnsureRunning(progress: (String) -> Unit = {}): Boolean {
        val where = if (kodiOnTv) "TV+ woonkamer" else "GoogleTV-box"
        // Al gestart door het opwarmen (bij het aantikken)? Dan niet nog eens.
        if (System.currentTimeMillis() - kodiLaunchAt > 20_000) { progress("Kodi openen op $where…"); kodiLaunch() }
        val t0 = System.currentTimeMillis()
        var relaunched = false
        var first = true
        while (System.currentTimeMillis() - t0 < 30_000) {
            if (kodi.ping()) {
                // Antwoordde hij meteen, dan liep hij al: wacht even tot hij echt voorop staat
                if (first) kodiLaunchThreads.forEach { runCatching { it.join(6_000) } }
                if (kodiOnTv) tvApp = KODI_PKG else boxApp = KODI_PKG
                return true
            }
            first = false
            val sec = (System.currentTimeMillis() - t0) / 1000
            progress("Wachten tot Kodi klaar is op $where… ${sec} s" +
                (kodi.lastError?.takeIf { sec >= 5 }?.let { "\nKodi (${kodi.address()}): $it" } ?: "") +
                (kodiLaunchError?.let { "\nADB-opdracht mislukt: $it" } ?: ""))
            if (!relaunched && sec >= 8) {
                // Na 8 s nog geen antwoord: Kodi hangt vaak half op de achtergrond (draait wel, maar de
                // bediening reageert niet). Dan helpt alleen opnieuw starten: geforceerd stoppen en weer openen.
                relaunched = true
                progress("Kodi reageert niet, Kodi opnieuw opstarten op $where…")
                quietService("androidtv/adb_command", JSONObject().put("entity_id", if (kodiOnTv) TVPLUS_ADB else MEDIA_ADB)
                    .put("command", "am force-stop $KODI_PKG"))
                Thread.sleep(1_500)
                kodiLaunch()
            }
            Thread.sleep(500)
        }
        return false
    }

    private fun kodiPlay(e: KodiApi.Entry, onStarted: () -> Unit) {
        fun start(resume: Boolean) {
            onStarted()
            val name = e.label.substringBeforeLast('.').ifEmpty { e.label }
            mediaStatus.text = "$name starten in Kodi…"
            // Laten zien wat er gebeurt, i.p.v. stil wachten
            val stepText = TextView(this).apply { textSize = 14f; setTextColor(0xFFCFCFCF.toInt()); text = "Tv en receiver aanzetten…" }
            val spin = android.widget.ProgressBar(this).apply { isIndeterminate = true }
            val pbox = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(16), dp(20), dp(8))
                addView(spin, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(14) })
                addView(stepText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            val pd = SheetAlert(this).setTitle(name).setView(pbox).setNegativeButton("Verbergen", null).show()
            fun step(t: String) = runOnUiThread { stepText.text = t; mediaStatus.text = t }
            thread { prepareWatching(if (kodiOnTv) "KPN Hangplek" else SOURCE_APPS) }   // tv + receiver klaarzetten
            thread {
                val r = runCatching {
                    if (!kodiEnsureRunning { step(it) }) throw IOException("Kodi op ${kodi.address()} reageert niet: ${kodi.lastError ?: "onbekend"}")
                    step("Afspelen…")
                    kodi.play(e.file, resume)
                    if (kodiOnTv) tvApp = KODI_PKG else boxApp = KODI_PKG
                }
                runOnUiThread {
                    mediaStatus.text = r.exceptionOrNull()?.let { "Afspelen mislukt: ${it.message}" } ?: "▶ $name"
                    r.exceptionOrNull()?.let { ex ->
                        spin.visibility = View.GONE; stepText.text = "Afspelen mislukt: ${ex.message}"
                    } ?: runCatching { pd.dismiss() }
                    handler.postDelayed({ refreshMedia() }, 3_000)
                }
                // Zodra de video echt loopt (en de sporen bekend zijn): meteen ondertitels & audio tonen
                if (r.isSuccess) {
                    for (i in 0 until 15) {
                        Thread.sleep(1_000)
                        val st = runCatching { kodi.state() }.getOrNull() ?: continue
                        if (st.total.isNotEmpty() && st.total != "0:00") {
                            runOnUiThread { if (!isFinishing) showKodiSubsSheet() }
                            break
                        }
                    }
                }
            }
        }
        if (e.resumeSec > 0 && !e.played) {
            SheetAlert(this)
                .setTitle(e.label.substringBeforeLast('.'))
                .setItems(arrayOf("Verder kijken vanaf ${fmtSec(e.resumeSec)}", "Vanaf het begin")) { _, i -> start(i == 0) }
                .setNegativeButton("Annuleren", null)
                .show()
        } else start(false)
    }

    private fun kodiSearchOnTv() {
        thread {
            val res = runCatching { kodi.searchSubtitles() }
            runOnUiThread {
                if (res.isFailure) { mediaStatus.text = "Mislukt: ${res.exceptionOrNull()?.message}"; return@runOnUiThread }
                Toast.makeText(this, "Kies de ondertitel op de tv", Toast.LENGTH_LONG).show()
                showRemoteSheet(kodiRemote(), false)
            }
        }
    }

    /** Ondertitels zoeken op OpenSubtitles.com en direct in Kodi laden. */
    private fun showSubSearchSheet(st: KodiApi.PlayerState) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        val dialog = sheetDialog(content)
        val q = OpenSubs.parse(st.file.ifEmpty { st.title })
        content.addView(TextView(this).apply {
            text = "Ondertitels zoeken"
            textSize = 19f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        })
        val input = EditText(this).apply {
            setText(q.text)
            setTextColor(Color.WHITE)
            setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val se = EditText(this).apply {
            setText(listOfNotNull(q.season?.let { "S%02d".format(it) }, q.episode?.let { "E%02d".format(it) }).joinToString(""))
            hint = "S01E01"
            setHintTextColor(0xFF666666.toInt())
            setTextColor(Color.WHITE)
            setSingleLine()
            layoutParams = LinearLayout.LayoutParams(dp(90), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) }
        }
        val go = Button(this).apply { text = "Zoek" }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(input); addView(se); addView(go)
        })
        val status = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(0, dp(4), 0, dp(8))
        }
        content.addView(status)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(ScrollView(this).apply {
            addView(list)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(420))
        })
        var busy = false
        fun applySub(r: OpenSubs.Result) {
            if (busy) return
            busy = true
            status.text = "Downloaden en in Kodi laden…"
            thread {
                val res = runCatching {
                    val (bytes, remaining) = openSubs.download(r)
                    val lang = r.lang.lowercase().ifEmpty { "nl" }
                    // Video op de netwerkmap? Dan de ondertitel ernaast zetten (blijft ook voor later bewaard)
                    val file = st.file.replace(Regex("^smb://[^/@]*@"), "smb://")
                    val m = Regex("^smb://([^/]+)/([^/]+)/(.+)$").find(file)
                    smbConfigure()
                    val (host, share, _) = SmbMusic.parseUnc(smbPath()) ?: Triple("", "", "")
                    if (m == null || !m.groupValues[1].equals(host, true) || !m.groupValues[2].equals(share, true)) {
                        throw IOException("De video staat niet op de netwerkmap \\\\$host\\$share, dus de ondertitel kan er niet naast")
                    }
                    val rel = java.net.URLDecoder.decode(m.groupValues[3].replace("+", "%2B"), "UTF-8")
                    val subRel = rel.substringBeforeLast('.') + ".$lang.srt"
                    smb.write(subRel.replace('/', '\\'), bytes)
                    val kodiPath = st.file.substringBeforeLast('.') + ".$lang.srt"
                    val how = try {
                        kodi.addSubtitle(st.playerId, kodiPath)
                        "geladen"
                    } catch (e: IOException) {
                        // Oudere Kodi zonder AddSubtitle: opnieuw starten op dezelfde plek, dan ziet hij het bestand
                        kodi.play(st.file, true)
                        "geladen (video kort opnieuw gestart)"
                    }
                    how to remaining
                }
                runOnUiThread {
                    busy = false
                    val e = res.exceptionOrNull()
                    if (e != null) { status.text = "Mislukt: ${e.message}"; return@runOnUiThread }
                    val (how, remaining) = res.getOrNull()!!
                    dialog.dismiss()
                    Toast.makeText(
                        this, "Ondertitel $how ✓" + (if (remaining >= 0) " · nog $remaining downloads vandaag" else ""),
                        Toast.LENGTH_LONG,
                    ).show()
                    handler.postDelayed({ showKodiSubsSheet() }, 1_500)
                }
            }
        }
        var seq = 0
        fun search() {
            val my = ++seq
            val m = Regex("(?i)S?(\\d{1,2})\\s*[Ex](\\d{1,3})").find(se.text.toString())
            val query = OpenSubs.Query(
                input.text.toString().trim(),
                m?.groupValues?.get(1)?.toInt(), m?.groupValues?.get(2)?.toInt(),
                if (m == null) q.year else null,
            )
            status.text = "Zoeken…"
            list.removeAllViews()
            thread {
                val res = runCatching { openSubs.search(query, osLangs()) }
                runOnUiThread {
                    if (my != seq) return@runOnUiThread
                    val items = res.getOrNull()
                    if (items == null) { status.text = "Mislukt: ${res.exceptionOrNull()?.message}"; return@runOnUiThread }
                    // Gesorteerd op taalvoorkeur, daarna populariteit
                    val order = osLangs().lowercase().split(',').map { it.trim() }
                    val sorted = items.sortedWith(compareBy<OpenSubs.Result>({ order.indexOf(it.lang.lowercase()).let { i -> if (i < 0) 99 else i } }, { -it.downloads }))
                    status.text = if (sorted.isEmpty()) "Niets gevonden. Pas de zoekterm aan." else "${sorted.size} gevonden · tik om te laden"
                    sorted.forEach { r ->
                        list.addView(sheetRow(
                            "${OpenSubs.langName(r.lang)}  ·  ⬇ ${r.downloads}" + (if (r.impaired) "  ·  doven/slechthorenden" else "") + "\n" + r.release
                        ) { applySub(r) })
                    }
                }
            }
        }
        go.setOnClickListener { search() }
        input.setOnEditorActionListener { _, _, _ -> search(); true }
        content.addView(sheetRow("📺   Toch op de tv zoeken") { dialog.dismiss(); kodiSearchOnTv() })
        dialog.show()
        search()
    }

    /** Ondertitels en audiospoor van wat Kodi nu afspeelt; ook online ondertitels zoeken. */
    private fun showKodiSubsSheet() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        val dialog = sheetDialog(content)
        val title = TextView(this).apply {
            text = "Ondertitels & audio"
            textSize = 19f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        }
        val status = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(0, dp(4), 0, dp(8))
            text = "Laden…"
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(title)
        content.addView(status)
        content.addView(ScrollView(this).apply {
            addView(list)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        fun header(t: String) = TextView(this).apply {
            text = t
            textSize = 13f
            setTextColor(0xFF17B2E7.toInt())
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(4), dp(10), 0, dp(6))
        }
        fun pill(t: String, onClick: () -> Unit) = TextView(this).apply {
            text = t
            textSize = 15f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(12), dp(8), dp(12))
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(10).toFloat() }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
            isClickable = true
            setOnClickListener { onClick() }
        }
        lateinit var load: () -> Unit
        fun act(f: () -> Unit) {
            thread {
                val r = runCatching(f)
                runOnUiThread {
                    r.exceptionOrNull()?.let { status.text = "Mislukt: ${it.message}" }
                    handler.postDelayed({ if (dialog.isShowing) load() }, 600)
                }
            }
        }
        load = {
            thread {
                val r = runCatching { kodi.state() }
                runOnUiThread {
                    list.removeAllViews()
                    val st = r.getOrNull()
                    if (st == null) {
                        status.text = r.exceptionOrNull()?.let { "Kodi niet bereikbaar: ${it.message}" }
                            ?: "Kodi speelt nu geen video af."
                        return@runOnUiThread
                    }
                    title.text = st.title
                    status.text = if (st.total.isNotEmpty()) "${st.time} / ${st.total}" else ""
                    list.addView(header("ONDERTITELS"))
                    list.addView(sheetRow((if (!st.subOn) "✓   " else "      ") + "Uit") {
                        act { kodi.setSubtitle(st.playerId, null) }
                    })
                    st.subtitles.forEach { s ->
                        val on = st.subOn && s.index == st.currentSub
                        list.addView(sheetRow((if (on) "✓   " else "      ") + s.label, if (on) 0xFF1F4E5F.toInt() else 0xFF2A2A2A.toInt()) {
                            act { kodi.setSubtitle(st.playerId, s.index) }
                        })
                    }
                    list.addView(sheetRow("🔍   Online ondertitels zoeken…", 0xFF17B2E7.toInt(), dark = true) {
                        if (prefs().getString(KEY_OS_KEY, "").isNullOrBlank() || prefs().getString(KEY_OS_USER, "").isNullOrBlank()) {
                            // Zoeken in de app staat voorlopig uit: gewoon op de tv zoeken
                            dialog.dismiss(); kodiSearchOnTv()
                        } else if (false) {
                            SheetAlert(this)
                                .setTitle("Ondertitels zoeken")
                                .setMessage("Om in de app te zoeken heb je een (gratis) OpenSubtitles.com-account en API-sleutel nodig. Vul die in via ⚙ → API's → Kodi.\n\nOf zoek nu op de tv met de afstandsbediening.")
                                .setPositiveButton("Naar instellingen") { _, _ -> dialog.dismiss(); showSettings(true); showSettingsPage(PAGE_KODI) }
                                .setNeutralButton("Op de tv zoeken") { _, _ -> dialog.dismiss(); kodiSearchOnTv() }
                                .setNegativeButton("Annuleren", null)
                                .show()
                        } else {
                            dialog.dismiss(); showSubSearchSheet(st)
                        }
                    })
                    if (st.subOn) {
                        list.addView(header("ONDERTITELS LOPEN NIET GELIJK?"))
                        list.addView(LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = dp(6) }
                            addView(pill("− eerder") { act { kodi.action("subtitledelayminus") } })
                            addView(pill("+ later") { act { kodi.action("subtitledelayplus") } })
                        })
                    }
                    if (st.audio.size > 1) {
                        list.addView(header("AUDIO"))
                        st.audio.forEach { a ->
                            val on = a.index == st.currentAudio
                            list.addView(sheetRow((if (on) "✓   " else "      ") + a.label, if (on) 0xFF1F4E5F.toInt() else 0xFF2A2A2A.toInt()) {
                                act { kodi.setAudio(st.playerId, a.index) }
                            })
                        }
                    }
                }
            }
        }
        dialog.show()
        load()
    }

    // ================= Vaste speler per bron + mini-speler in de bladerschermen =================

    /** Waar muziek speelt: "phone" (deze telefoon), "ma" (Music Assistant-speler) of "sp" (Spotify Connect). */
    private class Target(val kind: String, val id: String, val name: String) {
        fun save() = "$kind|$id|$name"
        companion object {
            fun load(s: String?): Target? {
                val p = s?.split('|') ?: return null
                return if (p.size >= 3) Target(p[0], p[1], p.drop(2).joinToString("|")) else null
            }
        }
    }

    private fun savedTarget(key: String) = Target.load(prefs().getString(key, null))
    private fun saveTarget(key: String, t: Target) = prefs().edit().putString(key, t.save()).apply()

    /**
     * Speler kiezen (lijst met ✓ bij de huidige). [spotify]: ook Spotify Connect-apparaten;
     * [phone]: "Deze telefoon" aanbieden.
     */
    private fun pickTarget(key: String, withSp: Boolean, phone: Boolean, onChosen: (Target) -> Unit) {
        mediaStatus.text = "Spelers zoeken…"
        thread {
            val ma = runCatching {
                val tpl = "{% for e in integration_entities('music_assistant') if e.startswith('media_player.') %}" +
                    "{{ e }}|{{ state_attr(e, 'friendly_name') }}|{{ states(e) }}\n{% endfor %}"
                haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString())
                    .lines().filter { it.contains('|') }.map { it.split('|') }
                    .filter { it.getOrNull(2) != "unavailable" }
                    .map { Triple(it[0], it[1], it.getOrNull(2) ?: "") }
            }.getOrDefault(emptyList())
            val sp = if (withSp) runCatching { spotify.devices() }.getOrDefault(emptyList()).filterNot { isThisPhone(it) } else emptyList()
            // Music Assistant-spelers die Spotify zelf ook al kent niet dubbel tonen
            val maShown = if (withSp) ma.filter { (_, n, _) ->
                sp.none { d -> d.name.equals(n, true) || d.name.contains(n, true) || n.contains(d.name, true) }
            } else ma
            val options = ArrayList<Target>()
            val labels = ArrayList<String>()
            val cur = savedTarget(key)
            fun add(t: Target, label: String) {
                options.add(t)
                labels.add((if (cur != null && cur.kind == t.kind && cur.id == t.id) "✓  " else "     ") + label)
            }
            if (phone) add(Target("phone", "", "Deze telefoon"), "📱  Deze telefoon")
            sp.forEach { add(Target("sp", it.id, it.name), it.name + if (it.active) "  (speelt)" else "") }
            maShown.forEach { (e, n, st) ->
                add(Target("ma", e, n), n + (if (withSp) "  (via Music Assistant)" else "") + if (st == "playing") "  (speelt)" else "")
            }
            runOnUiThread {
                mediaStatus.text = ""
                if (options.isEmpty()) {
                    SheetAlert(this).setTitle("Afspelen op").setMessage("Geen spelers gevonden.")
                        .setPositiveButton("OK", null).show()
                    return@runOnUiThread
                }
                SheetAlert(this)
                    .setTitle("Afspelen op")
                    .setItems(labels.toTypedArray()) { _, i ->
                        saveTarget(key, options[i])
                        onChosen(options[i])
                    }
                    .setNegativeButton("Annuleren", null)
                    .show()
            }
        }
    }

    /** Knop "Afspelen op: … ▾" bovenin een bladerscherm. */
    private fun targetButton(key: String, withSp: Boolean, phone: Boolean, accent: Int): TextView {
        val b = TextView(this)
        fun refresh() {
            val t = savedTarget(key)
            b.text = "Afspelen op:  " + (t?.name ?: "kies een speler") + "  ▾"
        }
        b.apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(44)
            setPadding(dp(14), 0, dp(14), 0)
            background = GradientDrawable().apply {
                setColor(0xFF262626.toInt()); cornerRadius = dp(22).toFloat(); setStroke(dp(1), accent)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8); bottomMargin = dp(4) }
            isClickable = true
            setOnClickListener { pickTarget(key, withSp, phone) { refresh() } }
        }
        refresh()
        return b
    }

    /** Gekozen speler gebruiken, of eerst laten kiezen als er nog geen is. */
    private fun withTarget(key: String, withSp: Boolean, phone: Boolean, button: TextView?, go: (Target) -> Unit) {
        val t = savedTarget(key)
        if (t != null && (phone || t.kind != "phone")) go(t)
        else pickTarget(key, withSp, phone) { chosen ->
            button?.text = "Afspelen op:  ${chosen.name}  ▾"
            go(chosen)
        }
    }

    /**
     * Mini-speler onderin een bladerscherm: wat er op de gekozen speler speelt, met ⏯ en ⏭.
     * Tik erop voor de volledige bediening.
     */
    /**
     * Status van een speler. Voor Spotify ververst Home Assistant maar eens per ±30 s; daarom vragen we het
     * dan rechtstreeks aan Spotify als HA verouderd lijkt (nummer zou al afgelopen moeten zijn), vlak na een
     * knop (volgende/pauze) en verder hooguit eens per 10 s. Geeft een HA-achtige status terug.
     */
    @Volatile private var spForceUntil = 0L
    @Volatile private var spLastCheck = 0L
    @Volatile private var spCache: Pair<Long, JSONObject?>? = null
    private fun playerState(ent: String): JSONObject? {
        val ha = stateOf(ent)
        if (ent != SPOTIFY || !spotify.isLoggedIn() || spotify.blockedFor() > 0) return ha
        val now = System.currentTimeMillis()
        spCache?.let { (t, o) -> if (now - t < 2_000) return o ?: ha }
        val a = ha?.optJSONObject("attributes")
        val dur = a?.optDouble("media_duration", 0.0)?.takeIf { !it.isNaN() } ?: 0.0
        var pos = a?.optDouble("media_position", 0.0)?.takeIf { !it.isNaN() } ?: 0.0
        if (ha?.optString("state") == "playing") runCatching {
            pos += (now - OffsetDateTime.parse(a!!.optString("media_position_updated_at")).toInstant().toEpochMilli()) / 1000.0
        }
        val stale = ha?.optString("state") == "playing" && dur > 0 && pos >= dur - 1.5
        if (!stale && now > spForceUntil && now - spLastCheck < 10_000) return ha
        spLastCheck = now
        val np = runCatching { spotify.nowPlaying() }.getOrNull() ?: return ha
        val o = JSONObject().put("entity_id", ent).put("state", if (np.playing) "playing" else "paused")
            .put("attributes", JSONObject()
                .put("media_title", np.title).put("media_artist", np.artist).put("media_album_name", np.album)
                .put("media_duration", np.durSec).put("media_position", np.posSec)
                .put("media_position_updated_at", Instant.ofEpochMilli(now).toString())
                .apply { np.image?.let { put("entity_picture", it) } }
                .put("friendly_name", a?.optString("friendly_name") ?: "Spotify"))
        spCache = now to o
        return o
    }

    private fun miniPlayer(dialog: Dialog, key: String, accent: Int): View {
        val title = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val sub = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFFA8A8A8.toInt())
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val art = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            background = GradientDrawable().apply { setColor(0xFF3A3A3A.toInt()); cornerRadius = dp(8).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(10) }
        }
        val prog = View(this).apply { background = GradientDrawable().apply { setColor(accent); cornerRadius = dp(2).toFloat() } }
        val progTrack = android.widget.FrameLayout(this).apply {
            background = GradientDrawable().apply { setColor(0xFF444444.toInt()); cornerRadius = dp(2).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)).apply {
                topMargin = dp(6); marginStart = dp(4); marginEnd = dp(4)
            }
            addView(prog, android.widget.FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        var entity: String? = null     // HA-entiteit, of "local" voor deze telefoon
        var playing = false
        var pos = 0.0
        var dur = 0.0
        var lastArt: String? = null
        var lastFetch = 0L
        val playBtn = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(Color.WHITE); shape = GradientDrawable.OVAL }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            contentDescription = "Afspelen of pauzeren"
            isClickable = true
        }
        val nextBtn = TextView(this).apply {
            text = "⏭︎"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            contentDescription = "Volgende"
            isClickable = true
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            // Licht getint met de kleur van de bron, zodat hij zich onderscheidt van de lijst
            fun mix(c: Int, base: Int, f: Double) = (base + (c - base) * f).toInt().coerceIn(0, 255)
            val tint = Color.rgb(
                mix(Color.red(accent), 0x1E, 0.13), mix(Color.green(accent), 0x1E, 0.13), mix(Color.blue(accent), 0x1E, 0.13),
            )
            background = GradientDrawable().apply {
                setColor(tint); cornerRadius = dp(14).toFloat()
                setStroke(dp(1), (accent and 0x00FFFFFF) or 0x55000000)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            visibility = View.GONE
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(art)
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(title)
                    addView(sub)
                })
                addView(playBtn)
                addView(nextBtn)
            })
            addView(progTrack)
        }
        fun render() {
            playBtn.text = if (playing) "❚❚" else "▶︎"
            val w = progTrack.width
            (prog.layoutParams as android.widget.FrameLayout.LayoutParams).width =
                if (dur > 0 && w > 0) (w * (pos / dur).coerceIn(0.0, 1.0)).toInt() else 0
            prog.requestLayout()
        }
        fun svc(service: String) {
            val e = entity ?: return
            if (e == "local") {
                if (service == "media_play_pause") toggleLocal()
                else if (localIndex + 1 < localQueue.size) playLocalAt(localIndex + 1)
            } else thread { quietService("media_player/$service", JSONObject().put("entity_id", e)) }
            spForceUntil = System.currentTimeMillis() + 8_000; spCache = null
            lastFetch = System.currentTimeMillis() - 1_500   // zo meteen opnieuw ophalen
        }
        playBtn.setOnClickListener { playing = !playing; render(); svc("media_play_pause") }
        nextBtn.setOnClickListener { svc("media_next_track") }
        box.setOnClickListener {
            val e = entity ?: return@setOnClickListener
            if (e == "local") showLocalSheet() else showMediaSheet(e, savedTarget(key)?.name ?: "Speler")
        }
        fun fetch() {
            val t = savedTarget(key)
            thread {
                // Deze telefoon met muziek van de netwerkmap: de eigen speler
                val lp = localPlayer
                if ((t == null || t.kind == "phone") && lp != null) {
                    val e = localQueue.getOrNull(localIndex)
                    val pl = runCatching { lp.isPlaying }.getOrDefault(false)
                    val p = runCatching { lp.currentPosition / 1000.0 }.getOrDefault(0.0)
                    val d = runCatching { lp.duration / 1000.0 }.getOrDefault(0.0)
                    runOnUiThread {
                        entity = "local"
                        box.visibility = if (e != null) View.VISIBLE else View.GONE
                        val tg = e?.let { tagCache[it.path] }
                        if (e != null && tg == null) readTags(e) {}
                        title.text = tg?.title ?: e?.name?.substringBeforeLast('.') ?: ""
                        sub.text = joinNonEmpty(tg?.artist, "Deze telefoon · ${localIndex + 1}/${localQueue.size}")
                        if (tg?.art != null) art.setImageBitmap(tg.art) else art.setImageDrawable(null)
                        playing = pl; pos = p; dur = d
                        render()
                    }
                    return@thread
                }
                val ent = when (t?.kind) {
                    "ma" -> t.id
                    "sp", "phone" -> SPOTIFY
                    else -> null
                } ?: run { runOnUiThread { box.visibility = View.GONE }; return@thread }
                val st = playerState(ent)
                val a = st?.optJSONObject("attributes")
                val s = st?.optString("state")
                val active = s == "playing" || s == "paused"
                var p = a?.optDouble("media_position", 0.0) ?: 0.0
                if (s == "playing") runCatching {
                    p += (System.currentTimeMillis() - OffsetDateTime.parse(a!!.optString("media_position_updated_at"))
                        .toInstant().toEpochMilli()) / 1000.0
                }
                val pic = attr(st, "entity_picture")?.let { if (it.startsWith("http")) it else haBase() + it }
                runOnUiThread {
                    if (!dialog.isShowing) return@runOnUiThread
                    entity = ent
                    box.visibility = if (active) View.VISIBLE else View.GONE
                    title.text = attr(st, "media_title") ?: ""
                    sub.text = joinNonEmpty(attr(st, "media_artist"), t?.name)
                    playing = s == "playing"
                    pos = if (p.isNaN()) 0.0 else p
                    dur = a?.optDouble("media_duration", 0.0)?.takeIf { !it.isNaN() } ?: 0.0
                    val tKey = "cover:" + (attr(st, "media_title") ?: "")
                    if (pic != null && pic != lastArt && lastArt != tKey) {
                        lastArt = pic
                        val ar0 = attr(st, "media_artist"); val al0 = attr(st, "media_album_name"); val ti0 = attr(st, "media_title")
                        loadImage(art, pic) {
                            lastArt = tKey
                            if (ti0 != null) thread {
                                val bmp = coverForPlaying(ent, ar0, al0, ti0)
                                runOnUiThread { if (bmp != null && lastArt == tKey) { art.tag = null; art.setImageBitmap(bmp) } }
                            }
                        }
                    }
                    if (pic == null && lastArt != tKey) {
                        lastArt = tKey
                        art.setImageDrawable(null)
                        val ar = attr(st, "media_artist"); val al = attr(st, "media_album_name"); val ti = attr(st, "media_title")
                        if (ti != null) thread {
                            val bmp = coverForPlaying(ent, ar, al, ti)
                            runOnUiThread { if (bmp != null && lastArt == tKey) art.setImageBitmap(bmp) }
                        }
                    }
                    render()
                }
            }
        }
        val ticker = object : Runnable {
            override fun run() {
                if (playing && entity != "local") pos += 1.0
                render()
                val now = System.currentTimeMillis()
                if (now - lastFetch > 2_500) { lastFetch = now; fetch() }
                handler.postDelayed(this, 1_000)
            }
        }
        handler.post(ticker)
        box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { handler.removeCallbacks(ticker) }
        })
        return box
    }

    // ================= Muziek van de netwerkmap (SMB) =================

    private fun smbPath() = prefs().getString(KEY_SMB_PATH, null)?.ifBlank { null } ?: SMB_DEFAULT_PATH

    /** Instellingen doorgeven aan de SMB-verbinding; geeft de map binnen de share terug. */
    private fun smbConfigure(): String? {
        val (host, share, base) = SmbMusic.parseUnc(smbPath()) ?: return null
        smb.configure(
            host, share,
            prefs().getString(KEY_SMB_USER, SMB_DEFAULT_USER) ?: SMB_DEFAULT_USER,
            prefs().getString(KEY_SMB_PASS, "") ?: "",
        )
        return base
    }

    private fun saveMusicSettings() {
        prefs().edit()
            .putString(KEY_SMB_PATH, smbPathInput.text.toString().trim())
            .putString(KEY_SMB_USER, smbUserInput.text.toString().trim())
            .putString(KEY_SMB_PASS, smbPassInput.text.toString())
            .apply()
        smbStatus.text = "Verbinden…"
        thread {
            val r = runCatching {
                val base = smbConfigure() ?: throw IllegalArgumentException("Netwerkmap klopt niet, bijv. \\\\server\\share\\map")
                smb.list(base).size
            }
            runOnUiThread {
                smbStatus.text = r.exceptionOrNull()?.let { "Lukt niet: ${it.message ?: it.javaClass.simpleName}" }
                    ?: "Verbonden ✓  ${r.getOrNull()} mappen/nummers gevonden."
            }
        }
    }

    private fun musicTile(second: Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.ic_folder_music)
            setColorFilter(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
        })
        addView(TextView(this@MainActivity).apply {
            text = "Mijn muziek"
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        setupTile(0xFF6D4C41.toInt(), second) { showMusicSheet() }
    }

    /** Bladeren door de netwerkmap: mappen openen, op een nummer tikken speelt de map vanaf daar. */
    private fun showMusicSheet() {
        if ((prefs().getString(KEY_SMB_PASS, "") ?: "").isEmpty()) {
            SheetAlert(this)
                .setTitle("Mijn muziek")
                .setMessage("Vul eerst het wachtwoord van de netwerkmap in via ⚙ → API's → Muziek (netwerkmap).")
                .setPositiveButton("Naar instellingen") { _, _ -> showSettings(true); showSettingsPage(PAGE_MUSIC) }
                .setNegativeButton("Annuleren", null)
                .show()
            return
        }
        val dialog = sheet()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        val title = TextView(this).apply {
            text = "Mijn muziek"
            textSize = 19f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        }
        val status = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(0, dp(4), 0, dp(8))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(title)
        val tBtn = targetButton(KEY_T_MUSIC, false, true, 0xFFFFB300.toInt())
        content.addView(tBtn)
        content.addView(status)
        val scroll = ScrollView(this).apply {
            addView(list)
            isScrollbarFadingEnabled = false
            if (Build.VERSION.SDK_INT >= 29) {
                // Bredere, beter zichtbare schuifbalk
                scrollBarSize = dp(8)
                verticalScrollbarThumbDrawable = GradientDrawable().apply {
                    setColor(0xFF8D8D8D.toInt()); cornerRadius = dp(4).toFloat()
                }
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        // Rechts een letterbalk: tik of sleep naar een letter om er direct heen te springen
        val letters = listOf("#") + ('A'..'Z').map { it.toString() }
        val firstRow = HashMap<String, View>()
        val bubble = TextView(this).apply {
            textSize = 28f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(0xCC333333.toInt()); cornerRadius = dp(14).toFloat() }
            visibility = View.GONE
        }
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            tag = NO_SWIPE   // letterbalk: slepen kiest een letter, niet het blad sluiten
            layoutParams = LinearLayout.LayoutParams(dp(28), ViewGroup.LayoutParams.MATCH_PARENT).apply { marginStart = dp(4) }
            background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(14).toFloat() }
            letters.forEach { l ->
                addView(TextView(this@MainActivity).apply {
                    text = l
                    textSize = 10f
                    setTextColor(0xFFBBBBBB.toInt())
                    setTypeface(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                })
            }
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE -> {
                        val i = (ev.y / v.height * letters.size).toInt().coerceIn(0, letters.size - 1)
                        // Deze letter, of anders de eerstvolgende die wel voorkomt
                        val target = letters.drop(i).firstNotNullOfOrNull { firstRow[it] }
                            ?: letters.take(i).reversed().firstNotNullOfOrNull { firstRow[it] }
                        target?.let { scroll.scrollTo(0, it.top) }
                        bubble.text = letters[i]
                        bubble.visibility = View.VISIBLE
                        true
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        bubble.postDelayed({ bubble.visibility = View.GONE }, 400)
                        true
                    }
                    else -> false
                }
            }
        }
        val listArea = android.widget.FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(400))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(scroll)
                addView(strip)
            }, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(bubble, android.widget.FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER))
        }
        content.addView(listArea)
        content.addView(miniPlayer(dialog, KEY_T_MUSIC, 0xFFFFB300.toInt()))
        // Het nummer dat je net startte oplichten; je blijft gewoon in de map
        val trackRows = HashMap<String, TextView>()
        fun styleRow(v: TextView, on: Boolean) {
            v.setTextColor(if (on) 0xFFFFB300.toInt() else Color.WHITE)
            v.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
            v.background = GradientDrawable().apply {
                setColor(if (on) 0xFF2E2610.toInt() else 0xFF2A2A2A.toInt()); cornerRadius = dp(10).toFloat()
                if (on) setStroke(dp(1), 0xFFFFB300.toInt())
            }
        }
        fun markPlaying(path: String) {
            musicPlayingPath = path
            trackRows.forEach { (p, v) -> styleRow(v, p == path) }
        }

        fun row(icon: String, text: String, accent: Boolean = false, onClick: () -> Unit) = TextView(this).apply {
            this.text = "$icon   $text"
            textSize = 15f
            setTextColor(if (accent) Color.BLACK else Color.WHITE)
            if (accent) setTypeface(typeface, Typeface.BOLD)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(12), dp(14), dp(12), dp(14))
            background = GradientDrawable().apply {
                setColor(if (accent) 0xFFFFB300.toInt() else 0xFF2A2A2A.toInt()); cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
            isClickable = true
            setOnClickListener { onClick() }
        }

        var seq = 0
        // Scrollpositie per map onthouden, zodat "Omhoog" terugkomt op dezelfde plek
        val scrollPos = HashMap<String, Int>()
        var current = ""
        lateinit var open: (String) -> Unit
        open = { path ->
            scrollPos[current] = scroll.scrollY
            current = path
            val my = ++seq
            status.text = "Laden…"
            list.removeAllViews()
            firstRow.clear()
            trackRows.clear()
            thread {
                val base = smbConfigure()
                val r = runCatching { smb.list(path) }
                runOnUiThread {
                    if (my != seq) return@runOnUiThread
                    val entries = r.getOrNull()
                    title.text = if (path == base || path.isEmpty()) "Mijn muziek" else path.substringAfterLast('\\')
                    if (entries == null) {
                        status.text = "Netwerkmap niet bereikbaar: ${r.exceptionOrNull()?.message}"
                        return@runOnUiThread
                    }
                    if (path == base) {
                        list.addView(row("🔍", "Zoeken op artiest of album") { dialog.dismiss(); showMusicSearch(maSource) })
                    }
                    if (path != base) {
                        val up = if (path.contains('\\')) path.substringBeforeLast('\\') else ""
                        list.addView(row("←", "Omhoog") { open(up) })
                    }
                    val tracks = entries.filter { !it.isDir }
                    status.text = "${entries.count { it.isDir }} mappen · ${tracks.size} nummers"
                    val y = scrollPos[path] ?: 0
                    scroll.post { scroll.scrollTo(0, y) }
                    if (tracks.isNotEmpty()) {
                        list.addView(row("▶", "Speel deze map af (${tracks.size} nummers)", accent = true) {
                            playMusicFolder(tracks, 0, tBtn); markPlaying(tracks[0].path)
                        })
                    }
                    entries.forEach { e ->
                        val v = if (e.isDir) row("📁", e.name) { open(e.path) }
                        else row("🎵", e.name.substringBeforeLast('.')) {
                            playMusicFolder(tracks, tracks.indexOf(e), tBtn); markPlaying(e.path)
                        }
                        if (!e.isDir) {
                            trackRows[e.path] = v
                            if (e.path == musicPlayingPath) styleRow(v, true)
                        }
                        list.addView(v)
                        val c = e.name.firstOrNull()?.uppercaseChar()
                        val key = if (c != null && c in 'A'..'Z') c.toString() else "#"
                        firstRow.putIfAbsent(key, v)
                    }
                }
            }
        }

        // Omlaag vegen sluit; de letterbalk rechts blijft gewoon sleepbaar
        dialog.setContentView(SwipeSheet(this, content, noIntercept = strip, onUp = {}, onDown = { dialog.dismiss() },
            scroller = scroll, canSwipeUp = false))
        dialog.window?.apply {
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt())
                cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f)
            })
            setGravity(Gravity.BOTTOM)
            setLayout(sheetWidth(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
        thread {
            val base = smbConfigure() ?: ""
            runOnUiThread { open(base) }
        }
    }

    @Volatile private var musicPlayingPath: String? = null
    /** Laatste map die naar een Music Assistant-speler ging: (speler, naam, nummers), voor de wachtrij. */
    @Volatile private var maFolder: Triple<String, String, List<SmbMusic.Entry>>? = null
    /** Laatste album/playlist (Spotify) dat naar een Music Assistant-speler ging: (speler, naam, item). */
    private var maStarted: Triple<String, String, SpotifyApi.Item>?
        get() = runCatching {
            val o = JSONObject(prefs().getString("ma_started", null) ?: return null)
            Triple(o.getString("e"), o.getString("n"),
                SpotifyApi.Item(o.getString("name"), "", o.getString("uri"), o.optString("type")))
        }.getOrNull()
        // Bewaard, zodat de wachtrij ook na een app-update of herstart nog klopt
        set(v) {
            prefs().edit().putString("ma_started", v?.let {
                JSONObject().put("e", it.first).put("n", it.second).put("name", it.third.name)
                    .put("uri", it.third.uri).put("type", it.third.type).toString()
            }).apply()
        }

    /** Nummers uit de map afspelen op de vaste speler van Mijn muziek (eerst kiezen als die er nog niet is). */
    private fun playMusicFolder(tracks: List<SmbMusic.Entry>, startAt: Int, btn: TextView?) {
        withTarget(KEY_T_MUSIC, false, true, btn) { t ->
            when (t.kind) {
                "phone" -> playLocal(tracks, startAt)
                else -> playFolderOnMa(tracks.drop(startAt), t.id, t.name)
            }
        }
    }

    /** Uit een zoekscherm afspelen op de vaste speler van die bron. */
    private fun playFromSearch(src: MusicSource, item: SpotifyApi.Item, btn: TextView?) {
        if (src === spotifySource) withTarget(KEY_T_SPOTIFY, true, true, btn) { t ->
            when (t.kind) {
                "phone" -> playSpotifyHere(item)
                "sp" -> playSpotify(item, SpotifyApi.Device(t.id, t.name, "", false))
                else -> playOnMa(item, t.id, t.name)
            }
        } else withTarget(KEY_T_MA, false, false, btn) { t -> playOnMa(item, t.id, t.name) }
    }

    /** Map afspelen via Music Assistant op een gekozen speler (mappen zoals op schijf, geen tags). */
    private fun chooseMusicTarget(tracks: List<SmbMusic.Entry>, startAt: Int) {
        val label = if (startAt == 0) tracks.firstOrNull()?.path?.substringBeforeLast('\\')?.substringAfterLast('\\') ?: "Map"
        else tracks[startAt].name.substringBeforeLast('.')
        chooseMaPlayer(label, phone = { playLocal(tracks, startAt) }) { entity, name ->
            playFolderOnMa(tracks.drop(startAt), entity, name)
        }
    }

    private fun playFolderOnMa(tracks: List<SmbMusic.Entry>, entity: String, name: String) {
        silencePhone()
        maFolder = Triple(entity, name, tracks)
        maStarted = null
        zoneUp = isUpstairs(name)
        musicRun++   // oude wachtrij via de telefoon stoppen
        mediaStatus.text = "${tracks.size} nummers op $name…"
        thread {
            val n = name.lowercase(NL)
            when {
                "chromecast" in n || "audio woonkamer" in n -> prepareReceiver("AUX1")
                "googletv" in n || "google tv" in n || "tv in woonkamer" in n -> prepareWatching(SOURCE_APPS)
                "denon" in n || "heos" in n -> prepareReceiver("HEOS Music")
            }
            // Music Assistant leest dezelfde netwerkmap; het pad t.o.v. de muziekmap wijst het bestand aan
            val base = smbConfigure().orEmpty()
            fun rel(e: SmbMusic.Entry) =
                (if (base.isNotEmpty() && e.path.startsWith("$base\\")) e.path.removePrefix("$base\\") else e.path)
                    .replace('\\', '/')
            fun play(ids: List<String>) = haRequest(
                "POST", "/api/services/music_assistant/play_media",
                JSONObject().put("entity_id", entity).put("media_id", JSONArray(ids))
                    .put("media_type", "track").put("enqueue", "replace").toString(),
            )
            var how = ""
            val r = runCatching {
                try {
                    play(tracks.map { "filesystem_smb://track/" + rel(it) })
                } catch (e: Exception) {
                    // Reserve: de telefoon geeft de bestanden zelf door (alleen thuis, app open laten)
                    play(tracks.map { smb.urlFor(it.path) })
                    how = " (via de telefoon)"
                }
            }
            runOnUiThread {
                mediaStatus.text = r.exceptionOrNull()?.let { "Afspelen mislukt: ${it.message}" }
                    ?: "${tracks.size} nummers spelen op $name$how"
                handler.postDelayed({ refreshMedia() }, 2_000)
            }
        }
    }

    /** Oude manier: rechtstreeks casten vanaf de telefoon (niet meer standaard). */
    private fun chooseMusicTargetDirect(tracks: List<SmbMusic.Entry>, startAt: Int) {
        SheetAlert(this)
            .setTitle("Afspelen op")
            .setItems(MUSIC_TARGETS.map { it.first }.toTypedArray()) { _, i ->
                startMusicQueue(tracks, startAt, MUSIC_TARGETS[i].second, MUSIC_TARGETS[i].third)
            }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    // Wachtrij: de app speelt het volgende nummer af zodra de Chromecast klaar is met het vorige
    @Volatile private var musicQueue: List<SmbMusic.Entry> = emptyList()
    @Volatile private var musicIndex = 0
    @Volatile private var musicTarget = ""
    @Volatile private var musicUrl: String? = null
    @Volatile private var musicRun = 0

    private fun startMusicQueue(tracks: List<SmbMusic.Entry>, startAt: Int, entity: String, source: String) {
        musicQueue = tracks
        musicIndex = startAt
        musicTarget = entity
        val run = ++musicRun
        mediaStatus.text = "Muziek klaarzetten…"
        thread {
            if (source == "GoogleTV Box") prepareWatching(SOURCE_APPS) else prepareReceiver(source)
            playMusicTrack(run)
            // Volgen: is het nummer afgelopen (idle), dan het volgende
            var started = false
            while (run == musicRun) {
                Thread.sleep(2_500)
                val st = stateOf(musicTarget)
                val state = st?.optString("state")
                val id = attr(st, "media_content_id")
                if (state == "playing" || state == "paused" || state == "buffering") {
                    if (id != null && musicUrl != null && id != musicUrl) { musicRun++; break }  // iets anders gestart
                    started = true
                } else if (started && (state == "idle" || state == "off")) {
                    started = false
                    if (musicIndex + 1 < musicQueue.size) {
                        musicIndex++
                        playMusicTrack(run)
                    } else {
                        runOnUiThread { mediaStatus.text = "Klaar met afspelen" }
                        musicRun++
                    }
                }
            }
        }
    }

    private fun playMusicTrack(run: Int) {
        if (run != musicRun) return
        val e = musicQueue.getOrNull(musicIndex) ?: return
        val r = runCatching {
            val url = smb.urlFor(e.path)
            musicUrl = url
            quietService(
                "media_player/play_media",
                JSONObject().put("entity_id", musicTarget)
                    .put("media_content_id", url)
                    .put("media_content_type", SmbMusic.mimeOf(e.name) ?: "music")
                    .put("extra", JSONObject().put("metadata", JSONObject()
                        .put("metadataType", 3)
                        .put("title", e.name.substringBeforeLast('.'))
                        .put("albumName", e.path.substringBeforeLast('\\').substringAfterLast('\\'))))
            )
        }
        runOnUiThread {
            mediaStatus.text = r.exceptionOrNull()?.let { "Afspelen mislukt: ${it.message}" }
                ?: "🎵 ${e.name.substringBeforeLast('.')} (${musicIndex + 1}/${musicQueue.size})"
        }
    }

    // ================= Music Assistant (eigen muziek + Spotify, via Home Assistant) =================

    @Volatile private var maEntryId: String? = null

    /** De config-entry van Music Assistant (nodig voor zoeken/bibliotheek). */
    private fun maEntry(): String {
        maEntryId?.let { return it }
        val arr = JSONArray(haRequest("GET", "/api/config/config_entries/entry", null))
        val id = (0 until arr.length()).map { arr.getJSONObject(it) }
            .firstOrNull { it.optString("domain") == "music_assistant" }?.optString("entry_id")
            ?: throw IOException("Music Assistant-integratie niet gevonden in Home Assistant")
        maEntryId = id
        return id
    }

    /** Een Music Assistant-actie uitvoeren en het antwoord teruggeven. */
    private fun maCall(service: String, data: JSONObject): JSONObject {
        data.put("config_entry_id", maEntry())
        val r = JSONObject(haRequest("POST", "/api/services/music_assistant/$service?return_response", data.toString()))
        return r.optJSONObject("service_response") ?: JSONObject()
    }

    @Volatile private var maPlayerCache: List<Pair<String, String>> = emptyList()
    @Volatile private var maPlayerCacheAt = 0L

    /** Music Assistant-spelers (entity, naam), 10 minuten onthouden. */
    /** Music Assistant-speler die nu op deze box speelt (of gepauzeerd staat), anders null. */
    private fun maPlayerOnBox(remote: String): String? {
        if (remote != MEDIA_REMOTE) return null
        val tpl = "{% for e in integration_entities('music_assistant') if e.startswith('media_player.') " +
            "and states(e) in ['playing','paused'] %}{{ e }}|{{ state_attr(e, 'friendly_name') }}\n{% endfor %}"
        val active = runCatching {
            haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString())
                .lines().filter { it.contains('|') }.map { it.substringBefore('|') to it.substringAfter('|').lowercase(NL) }
        }.getOrDefault(emptyList())
        // Staat er een gewone app open op de box (YouTube, Netflix, Kodi…), dan speelt Music Assistant daar niet
        val app = boxApp
        if (app != null && MEDIA_APPS.any { it.pkg == app }) return null
        // Alleen de speler van de box zelf, niet bijv. "Audio Woonkamer" (de Chromecast Audio)
        return active.firstOrNull { (_, n) -> ("google" in n || Regex("\\btv\\b").containsMatchIn(n)) && "audio" !in n && "chromecast" !in n }?.first
    }

    private fun maPlayers(): List<Pair<String, String>> {
        if (System.currentTimeMillis() - maPlayerCacheAt < 600_000) return maPlayerCache
        maPlayerCacheAt = System.currentTimeMillis()
        maPlayerCache = runCatching {
            val tpl = "{% for e in integration_entities('music_assistant') if e.startswith('media_player.') %}" +
                "{{ e }}|{{ state_attr(e, 'friendly_name') }}\n{% endfor %}"
            haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString())
                .lines().filter { it.contains('|') }.map { it.substringBefore('|') to it.substringAfter('|') }
        }.getOrDefault(maPlayerCache)
        return maPlayerCache
    }

    private fun maItem(o: JSONObject): SpotifyApi.Item {
        val type = o.optString("media_type")
        val artists = o.optJSONArray("artists")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name") }.joinToString(", ")
        }.orEmpty()
        val year = o.optInt("year", 0).takeIf { it > 0 }?.toString().orEmpty()
        val sub = when (type) {
            "artist" -> "Artiest"
            "album" -> listOf(year, o.optString("album_type").replaceFirstChar { it.uppercase() }.ifEmpty { "Album" }, artists)
                .filter { it.isNotEmpty() }.joinToString(" · ")
            "track" -> artists
            "radio" -> "Radio"
            else -> "Playlist"
        }
        val image = o.optString("image").takeIf { it.startsWith("http") }
        val albumType = o.optString("album_type")
        val itemType = if (type == "album" && (albumType == "single" || albumType == "ep")) "single" else type
        return SpotifyApi.Item(o.optString("name"), sub, o.optString("uri"), itemType, year, image)
    }

    private fun maList(resp: JSONObject, key: String): List<SpotifyApi.Item> {
        val arr = resp.optJSONArray(key) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { maItem(it) }
    }

    private val maSource = object : MusicSource {
        override val title = "Mijn muziek"

        override fun search(q: String): List<SpotifyApi.Item> {
            val r = maCall("search", JSONObject().put("name", q).put("limit", 6))
            return maList(r, "artists") + maList(r, "albums") + maList(r, "tracks") +
                maList(r, "playlists") + maList(r, "radio")
        }

        private fun library(type: String, order: String, limit: Int): List<SpotifyApi.Item> {
            val r = maCall("get_library", JSONObject().put("media_type", type).put("order_by", order).put("limit", limit))
            return maList(r, "items")
        }

        override fun recent(): Pair<List<SpotifyApi.Item>, List<SpotifyApi.Item>> {
            fun lib(type: String, limit: Int) = runCatching { library(type, "last_played_desc", limit) }
                .getOrElse { library(type, "timestamp_added_desc", limit) }
            return lib("artist", 10) to lib("album", 5)
        }

        override fun artistReleases(artist: SpotifyApi.Item): List<SpotifyApi.Item> {
            val r = maCall(
                "search",
                JSONObject().put("name", artist.name).put("media_type", JSONArray().put("album")).put("limit", 50),
            )
            // Alleen albums waar deze artiest bij staat; nieuw → oud
            val arr = r.optJSONArray("albums") ?: JSONArray()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .filter { o ->
                    val a = o.optJSONArray("artists") ?: return@filter true
                    (0 until a.length()).any { a.optJSONObject(it)?.optString("name").equals(artist.name, true) }
                }
                .map { maItem(it) }
                .sortedByDescending { it.date }
                .distinctBy { it.type + it.name.lowercase() }
        }

        override fun artistPlaylists(artist: SpotifyApi.Item): List<SpotifyApi.Item> =
            maList(
                maCall("search", JSONObject().put("name", artist.name).put("media_type", JSONArray().put("playlist")).put("limit", 10)),
                "playlists",
            )

        override fun pick(item: SpotifyApi.Item) = chooseMaPlayer(item)
    }

    /** Kies een Music Assistant-speler (Chromecast, Denon/HEOS, GoogleTV, piCorePlayer…). */
    private fun chooseMaPlayer(item: SpotifyApi.Item) =
        chooseMaPlayer(item.name) { entity, name -> playOnMa(item, entity, name) }

    private fun chooseMaPlayer(label: String, phone: (() -> Unit)? = null, onChosen: (String, String) -> Unit) {
        mediaStatus.text = "Spelers zoeken…"
        thread {
            val r = runCatching {
                val tpl = "{% for e in integration_entities('music_assistant') if e.startswith('media_player.') %}" +
                    "{{ e }}|{{ state_attr(e, 'friendly_name') }}|{{ states(e) }}\n{% endfor %}"
                haRequest("POST", "/api/template", JSONObject().put("template", tpl).toString())
                    .lines().filter { it.contains('|') }
                    .map { it.split('|') }
                    .filter { it.getOrNull(2) != "unavailable" }
                    .map { Triple(it[0], it[1], it.getOrNull(2) ?: "") }
            }
            runOnUiThread {
                val players = r.getOrNull().orEmpty()
                if (players.isEmpty() && phone == null) {
                    mediaStatus.text = "Geen Music Assistant-spelers gevonden" +
                        (r.exceptionOrNull()?.message?.let { ": $it" } ?: "")
                    return@runOnUiThread
                }
                mediaStatus.text = ""
                val last = prefs().getString(KEY_MA_LAST_PLAYER, null)
                val sorted = players.sortedBy { if (it.first == last) 0 else 1 }
                val labels = (if (phone != null) listOf("📱  Deze telefoon") else emptyList()) +
                    sorted.map { it.second + if (it.third == "playing") "  (speelt nu)" else "" }
                val off = if (phone != null) 1 else 0
                SheetAlert(this)
                    .setTitle("$label afspelen op")
                    .setItems(labels.toTypedArray()) { _, i ->
                        if (phone != null && i == 0) { phone(); return@setItems }
                        val p = sorted[i - off]
                        prefs().edit().putString(KEY_MA_LAST_PLAYER, p.first).apply()
                        onChosen(p.first, p.second)
                    }
                    .setNegativeButton("Annuleren", null)
                    .show()
            }
        }
    }

    private fun playOnMa(item: SpotifyApi.Item, entity: String, name: String) {
        silencePhone()
        maStarted = Triple(entity, name, item)
        maFolder = null
        zoneUp = isUpstairs(name)
        prefs().edit().putString(KEY_MA_LAST_PLAYER, entity).apply()
        musicRun++   // eventuele oude wachtrij van de netwerkmap stoppen
        mediaStatus.text = "${item.name} op $name…"
        thread {
            val n = name.lowercase(NL)
            when {
                "chromecast" in n || "audio woonkamer" in n -> prepareReceiver("AUX1")
                "googletv" in n || "google tv" in n || "tv in woonkamer" in n -> prepareWatching(SOURCE_APPS)
                "denon" in n || "heos" in n -> prepareReceiver("HEOS Music")
            }
            val type = if (item.type == "single") "album" else item.type
            val r = runCatching {
                haRequest(
                    "POST", "/api/services/music_assistant/play_media",
                    JSONObject().put("entity_id", entity).put("media_id", item.uri)
                        .put("media_type", type).put("enqueue", "replace").toString(),
                )
            }
            runOnUiThread {
                r.exceptionOrNull()?.let { showPlayError(name, it.message, viaMa = true) }
                mediaStatus.text = r.exceptionOrNull()?.let { "Afspelen mislukt: ${it.message}" }
                    ?: "${item.name} speelt op $name"
                handler.postDelayed({ refreshMedia() }, 2_000)
            }
        }
    }

    // ================= Spotify (zoeken en afspelen op een apparaat) =================

    private fun spotifyLogin() {
        val id = spClientIdInput.text.toString().trim()
        prefs().edit().putString(SpotifyApi.KEY_CLIENT_ID, id).apply()
        if (id.isEmpty()) {
            spStatus.text = "Vul eerst de Client ID in."
            return
        }
        spStatus.text = "Inloggen in de browser…"
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(spotify.authorizeUrl())))
    }

    /** Terug uit de browser na inloggen: code omwisselen voor een token. */
    private fun handleSpotifyCallback(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "thuisbasis" || data.host != "spotify-callback") return
        intent.data = null
        val code = data.getQueryParameter("code")
        showSettings(true)
        showSettingsPage(PAGE_SPOTIFY)
        if (code == null) {
            spStatus.text = "Inloggen afgebroken: ${data.getQueryParameter("error") ?: "onbekend"}"
            return
        }
        spStatus.text = "Bezig met inloggen…"
        thread {
            val r = runCatching { spotify.exchangeCode(code) }
            runOnUiThread {
                spStatus.text = r.exceptionOrNull()?.let { "Inloggen mislukt: ${it.message}" }
                    ?: "Ingelogd ✓  Je vindt Spotify nu bij Multimedia."
            }
        }
    }

    private fun spotifyTile(second: Boolean): View = ImageView(this).apply {
        setImageResource(R.drawable.logo_spotify)
        scaleType = ImageView.ScaleType.CENTER_CROP
        contentDescription = "Spotify"
        clipToOutline = true
        setupTile(0xFF191414.toInt(), second) { showSpotifySheet() }
    }

    // Hoesjes laden zonder extra bibliotheek: eenvoudige cache in het geheugen
    private val imageCache = object : android.util.LruCache<String, android.graphics.Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.byteCount
    }
    private val imagePool = java.util.concurrent.Executors.newFixedThreadPool(4)

    private fun loadImage(view: ImageView, url: String, onFail: (() -> Unit)? = null) {
        view.tag = url
        imageCache.get(url)?.let { view.setImageBitmap(it); return }
        imagePool.execute {
            val bmp = runCatching {
                (URL(url).openConnection() as HttpURLConnection).run {
                    connectTimeout = 8_000
                    readTimeout = 10_000
                    inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
                }
            }.getOrNull() ?: run { onFail?.let { runOnUiThread { if (view.tag == url) it() } }; return@execute }
            imageCache.put(url, bmp)
            runOnUiThread { if (view.tag == url) view.setImageBitmap(bmp) }
        }
    }

    /** Zoekscherm: typ een artiest, nummer, album of playlist en kies wat je wilt horen. */
    /** Een muziekbron voor het zoekscherm (Spotify of Music Assistant). */
    interface MusicSource {
        val title: String
        fun search(q: String): List<SpotifyApi.Item>
        fun recent(): Pair<List<SpotifyApi.Item>, List<SpotifyApi.Item>>
        fun artistReleases(artist: SpotifyApi.Item): List<SpotifyApi.Item>
        fun artistPlaylists(artist: SpotifyApi.Item): List<SpotifyApi.Item>
        fun pick(item: SpotifyApi.Item)
    }

    private val spotifySource = object : MusicSource {
        override val title = "Spotify"
        override fun search(q: String) = spotify.search(q)
        override fun recent() = spotify.recent()
        override fun artistReleases(artist: SpotifyApi.Item) = spotify.artistReleases(artist.uri)
        override fun artistPlaylists(artist: SpotifyApi.Item) = spotify.artistPlaylists(artist.name)
        override fun pick(item: SpotifyApi.Item) = chooseSpotifyDevice(item)
    }

    private fun showSpotifySheet() {
        if (!spotify.isLoggedIn()) {
            SheetAlert(this)
                .setTitle("Spotify")
                .setMessage("Log eerst in bij Spotify via ⚙ → API's → Spotify.")
                .setPositiveButton("Naar instellingen") { _, _ -> showSettings(true); showSettingsPage(PAGE_SPOTIFY) }
                .setNegativeButton("Annuleren", null)
                .show()
            return
        }
        val blocked = spotify.blockedFor()
        if (blocked > 0) {
            // Spotify remt de app af: zoeken via Music Assistant (die heeft een eigen tegoed bij Spotify)
            Toast.makeText(this, "Spotify remt de app nog ${if (blocked > 3600) "${blocked / 3600} uur" else "${blocked / 60 + 1} min"} af; zoeken via Music Assistant", Toast.LENGTH_LONG).show()
            showMusicSearch(maSource)
            return
        }
        showMusicSearch(spotifySource)
    }

    /** Zoekscherm voor een muziekbron: eerst recent, dan zoeken tijdens het typen, artiestpagina's. */
    private fun showMusicSearch(src: MusicSource) {
        val dialog = sheet()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        content.addView(TextView(this).apply {
            text = src.title
            textSize = 19f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        })
        val isSp = src === spotifySource
        val tKey = if (isSp) KEY_T_SPOTIFY else KEY_T_MA
        val tAccent = if (isSp) 0xFF1DB954.toInt() else 0xFFFFB300.toInt()
        val tBtn = targetButton(tKey, isSp, isSp, tAccent)
        content.addView(tBtn)
        val input = EditText(this).apply {
            hint = "Artiest, nummer, album of playlist"
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF777777.toInt())
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setSingleLine()
        }
        content.addView(input)
        val status = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(0, dp(6), 0, dp(6))
        }
        content.addView(status)
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            addView(results)
            // Neemt de ruimte die overblijft: met toetsenbord kleiner, zodat de mini-speler zichtbaar blijft
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        content.addView(scroll)
        content.addView(miniPlayer(dialog, tKey, tAccent))
        // Wat je net startte licht op; het scherm blijft open
        val pickedRows = HashMap<String, View>()
        var pickedUri: String? = null
        fun stylePicked(v: View, on: Boolean) {
            v.background = GradientDrawable().apply {
                setColor(if (on) 0xFF13301F.toInt() else 0xFF2A2A2A.toInt()); cornerRadius = dp(12).toFloat()
                if (on) setStroke(dp(1), tAccent)
            }
        }
        fun markPicked(uri: String) {
            pickedUri = uri
            pickedRows.forEach { (u, v) -> stylePicked(v, u == uri) }
        }

        var searchSeq = 0
        lateinit var showArtist: (SpotifyApi.Item) -> Unit
        lateinit var showRecent: () -> Unit

        fun row(title: String, sub: String?, accent: Boolean = false, image: String? = null, round: Boolean = false,
                 art: Boolean = false, onClick: () -> Unit) =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(8), dp(10), dp(8))
                minimumHeight = if (art) dp(72) else dp(52)
                background = GradientDrawable().apply {
                    setColor(if (accent) 0xFF1DB954.toInt() else 0xFF2A2A2A.toInt()); cornerRadius = dp(12).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                if (art) addView(ImageView(this@MainActivity).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply {
                        setColor(0xFF3A3A3A.toInt())
                        if (round) shape = GradientDrawable.OVAL else cornerRadius = dp(6).toFloat()
                    }
                    clipToOutline = true
                    layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(12) }
                    if (image != null) loadImage(this, image)
                })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(this@MainActivity).apply {
                        text = title
                        textSize = 16f
                        setTextColor(if (accent) Color.BLACK else Color.WHITE)
                        setTypeface(typeface, Typeface.BOLD)
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                    if (!sub.isNullOrEmpty()) addView(TextView(this@MainActivity).apply {
                        text = sub
                        textSize = 13f
                        setTextColor(0xFFAAAAAA.toInt())
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                })
                isClickable = true
                setOnClickListener { onClick() }
            }

        /** Lijst tonen met kopjes; [section] bepaalt onder welk kopje een item valt. */
        fun render(items: List<SpotifyApi.Item>, section: (SpotifyApi.Item) -> String) {
            var last = ""
            items.forEach { item ->
                val sec = section(item)
                if (sec != last) {
                    last = sec
                    results.addView(TextView(this).apply {
                        text = sec
                        textSize = 12f
                        setTextColor(0xFF1DB954.toInt())
                        setPadding(0, dp(12), 0, dp(4))
                    })
                }
                val v = row(
                    item.name, if (item.type == "artist") "Artiest" else item.sub,
                    image = item.image, round = item.type == "artist", art = true,
                ) {
                    if (item.type == "artist") showArtist(item)
                    else { playFromSearch(src, item, tBtn); markPicked(item.uri) }
                }
                if (item.type != "artist") {
                    pickedRows[item.uri] = v
                    if (item.uri == pickedUri) stylePicked(v, true)
                }
                results.addView(v)
            }
        }

        fun doSearch() {
            val q = input.text.toString().trim()
            if (q.isEmpty()) return
            val seq = ++searchSeq
            status.text = "Zoeken…"
            thread {
                val r = runCatching { src.search(q) }
                runOnUiThread {
                    if (seq != searchSeq) return@runOnUiThread  // er is intussen verder getypt
                    results.removeAllViews()
                    val items = r.getOrNull()
                    if (items == null) {
                        status.text = "Zoeken mislukt: ${r.exceptionOrNull()?.message}"
                        return@runOnUiThread
                    }
                    status.text = if (items.isEmpty()) "Niets gevonden." else "Tik om af te spelen, of op een artiest voor zijn albums"
                    render(items) {
                        when (it.type) {
                            "artist" -> "ARTIESTEN"; "track" -> "NUMMERS"; "album" -> "ALBUMS"; "radio" -> "RADIO"; else -> "PLAYLISTS"
                        }
                    }
                }
            }
        }

        // Artiestpagina: albums (nieuw → oud), dan singles/EP's, dan playlists
        showArtist = { artist ->
            val seq = ++searchSeq
            (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .hideSoftInputFromWindow(input.windowToken, 0)
            status.text = "${artist.name} laden…"
            results.removeAllViews()
            thread {
                val rel = runCatching { src.artistReleases(artist) }
                val pls = runCatching { src.artistPlaylists(artist) }.getOrDefault(emptyList())
                runOnUiThread {
                    if (seq != searchSeq) return@runOnUiThread
                    results.removeAllViews()
                    status.text = artist.name
                    results.addView(row("← Terug", null) {
                        if (input.text.isNullOrBlank()) showRecent() else doSearch()
                    })
                    results.addView(row("▶  Alles van ${artist.name} afspelen", null, accent = true) {
                        playFromSearch(src, artist, tBtn)
                    })
                    val releases = rel.getOrNull()
                    if (releases == null) {
                        status.text = "Laden mislukt: ${rel.exceptionOrNull()?.message}"
                    }
                    val albums = releases.orEmpty().filter { it.type == "album" }
                    val singles = releases.orEmpty().filter { it.type == "single" }
                    render(albums + singles + pls) {
                        when (it.type) { "album" -> "ALBUMS"; "single" -> "SINGLES & EP'S"; else -> "PLAYLISTS" }
                    }
                }
            }
        }
        // Voordat je zoekt: recent beluisterde artiesten en albums
        showRecent = {
            val seq = ++searchSeq
            status.text = "Recent beluisterd laden…"
            results.removeAllViews()
            thread {
                val r = runCatching { src.recent() }
                runOnUiThread {
                    if (seq != searchSeq) return@runOnUiThread
                    results.removeAllViews()
                    val (artists, albums) = r.getOrNull() ?: run {
                        val e = r.exceptionOrNull()
                        status.text = if ((e as? SpotifyApi.ApiException)?.code == 403 ||
                            e?.message?.contains("scope", ignoreCase = true) == true
                        ) "Voor 'recent beluisterd' moet je één keer opnieuw inloggen (⚙ → API's → ${src.title})."
                        else "Typ om te zoeken"
                        return@runOnUiThread
                    }
                    status.text = "Recent beluisterd · typ om te zoeken"
                    render(artists + albums) { if (it.type == "artist") "RECENTE ARTIESTEN" else "RECENTE ALBUMS" }
                }
            }
        }

        input.setOnEditorActionListener { _, _, _ -> doSearch(); true }
        // Zoeken tijdens het typen: kort wachten tot je even stopt, vanaf 2 tekens
        val typed = Runnable { doSearch() }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) {
                handler.removeCallbacks(typed)
                val len = e?.trim()?.length ?: 0
                if (len >= 2) handler.postDelayed(typed, 350)
                else if (len == 0) showRecent()
            }
        })
        dialog.setOnDismissListener { handler.removeCallbacks(typed) }

        // Blad over (bijna) het hele scherm; met het toetsenbord open krimpt alleen de lijst,
        // zodat de mini-speler gewoon boven het toetsenbord blijft staan
        content.background = GradientDrawable().apply {
            setColor(0xFF1E1E1E.toInt())
            cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f)
        }
        val topGap = (resources.displayMetrics.heightPixels * 0.12).toInt()
        dialog.setContentView(android.widget.FrameLayout(this).apply {
            setOnClickListener { dialog.dismiss() }   // tik boven het blad = sluiten
            // Omlaag vegen sluit (als de lijst bovenaan staat)
            addView(SwipeSheet(this@MainActivity, content, noIntercept = null, onUp = {}, onDown = { dialog.dismiss() },
                scroller = scroll, canSwipeUp = false), android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ).apply { topMargin = topGap })
            content.isClickable = true
        })
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        input.requestFocus()
        showRecent()
    }

    /** Kies waar het moet spelen (Spotify Connect-apparaten); het laatst gebruikte staat bovenaan. */
    private fun chooseSpotifyDevice(item: SpotifyApi.Item) {
        mediaStatus.text = "Apparaten zoeken…"
        thread {
            val r = runCatching { spotify.devices() }
            // Spelers van Music Assistant (bijv. piCorePlayer) die Spotify zelf niet kent
            val maExtra = runCatching { maPlayers() }.getOrDefault(emptyList()).filter { (_, n) ->
                r.getOrNull().orEmpty().none { d -> d.name.equals(n, true) || d.name.contains(n, true) || n.contains(d.name, true) }
            }
            runOnUiThread {
                val err = r.exceptionOrNull()
                // Afgeremd door Spotify? Dan alleen de spelers van Music Assistant aanbieden
                val devices = r.getOrNull() ?: if ((err as? SpotifyApi.ApiException)?.code == 429 && maExtra.isNotEmpty()) {
                    Toast.makeText(this, "Spotify remt de app af; kies een speler via Music Assistant", Toast.LENGTH_LONG).show()
                    emptyList()
                } else null
                if (devices == null) {
                    mediaStatus.text = "Spotify: ${err?.message}"
                    showPlayError("Spotify", err?.message, viaMa = false)
                    return@runOnUiThread
                }
                val last = prefs().getString(SpotifyApi.KEY_LAST_DEVICE, null)
                // Deze telefoon staat apart bovenaan; die zelf dus niet nog eens in de lijst
                val sorted = devices.filterNot { isThisPhone(it) }
                    .sortedBy { if (it.id == last) 0 else if (it.active) 1 else 2 }
                val labels = listOf("📱  Deze telefoon") + sorted.map { it.name + if (it.active) "  (speelt nu)" else "" } +
                    maExtra.map { "${it.second}  (via Music Assistant)" }
                SheetAlert(this)
                    .setTitle("${item.name} afspelen op")
                    .setItems(labels.toTypedArray()) { _, i ->
                        when {
                            i == 0 -> playSpotifyHere(item)
                            i <= sorted.size -> playSpotify(item, sorted[i - 1])
                            else -> maExtra[i - 1 - sorted.size].let { (entity, name) -> playOnMa(item, entity, name) }
                        }
                    }
                    .setNegativeButton("Annuleren", null)
                    .show()
                mediaStatus.text = ""
            }
        }
    }

    /** Foutmelding bij afspelen duidelijk in beeld (de statusregel valt vaak buiten beeld). */
    private fun showPlayError(device: String, msg: String?, viaMa: Boolean) {
        val hint = when {
            viaMa -> "\n\nAfspelen via Music Assistant lukt alleen als in Music Assistant de Spotify-provider is toegevoegd (Instellingen → Providers → Spotify) en de speler aan staat."
            msg?.contains("not found", true) == true || msg?.contains("404") == true ->
                "\n\nSpotify kan dit apparaat nu niet bereiken. Cast-apparaten (Nest, Chromecast, tv) werken vaak pas nadat je ze één keer vanuit de Spotify-app hebt gekozen. Of kies dezelfde speler \"via Music Assistant\"."
            msg?.contains("restricted", true) == true ->
                "\n\nDit apparaat laat zich niet op afstand bedienen door Spotify."
            else -> ""
        }
        SheetAlert(this)
            .setTitle("Afspelen op $device mislukt")
            .setMessage((msg ?: "Onbekende fout") + hint)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun isThisPhone(d: SpotifyApi.Device) = d.type.equals("Smartphone", true) &&
        (d.name.equals(Build.MODEL, true) || d.name.contains(Build.MODEL, true) ||
            d.name.equals(Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME) ?: "-", true))

    /** Afspelen in Spotify op deze telefoon; staat Spotify nog niet klaar, dan eerst de app openen. */
    private fun playSpotifyHere(item: SpotifyApi.Item) {
        stopLocal()
        mediaStatus.text = "${item.name} op deze telefoon…"
        thread {
            fun findPhone() = runCatching { spotify.devices() }.getOrDefault(emptyList()).let { list ->
                list.firstOrNull { isThisPhone(it) } ?: list.firstOrNull { it.type.equals("Smartphone", true) }
            }
            var phone = findPhone()
            var openedApp = false
            if (phone == null) {
                // Spotify op de achtergrond wekken met een "afspelen"-knopdruk (zoals een koptelefoonknop):
                // de app komt dan niet in beeld, maar meldt zich wel als apparaat
                for (code in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                    runCatching {
                        sendBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage("com.spotify.music")
                            .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(code, KeyEvent.KEYCODE_MEDIA_PLAY)))
                    }
                }
                for (t in 0 until 6) {
                    Thread.sleep(1_000)
                    phone = findPhone()
                    if (phone != null) break
                }
            }
            if (phone == null) {
                // Lukt dat niet: de app toch even openen, en daarna Thuisbasis weer naar voren halen
                openedApp = true
                runOnUiThread {
                    runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.uri)).setPackage("com.spotify.music"))
                    }.onFailure { mediaStatus.text = "Spotify-app niet gevonden op deze telefoon" }
                }
                for (t in 0 until 8) {
                    Thread.sleep(1_000)
                    phone = findPhone()
                    if (phone != null) break
                }
            }
            if (openedApp) runOnUiThread {
                runCatching {
                    startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                }
            }
            val dev = phone
            if (dev == null) {
                runOnUiThread { mediaStatus.text = "Spotify is geopend: tik daar op afspelen" }
                return@thread
            }
            val r = runCatching { spotify.play(dev.id, item) }
            runOnUiThread {
                mediaStatus.text = r.exceptionOrNull()?.let { "Afspelen mislukt: ${it.message}" }
                    ?: "${item.name} speelt op deze telefoon"
            }
        }
    }

    // ---------- Eigen muziek afspelen op deze telefoon ----------

    private var localPlayer: android.media.MediaPlayer? = null
    @Volatile private var localQueue: List<SmbMusic.Entry> = emptyList()
    @Volatile private var localIndex = 0

    // ---------- Tags (titel, artiest, album, hoes) uit de muziekbestanden zelf ----------

    private class Tags(val title: String?, val artist: String?, val album: String?, val art: android.graphics.Bitmap?)
    private val tagCache = ConcurrentHashMap<String, Tags>()
    private val tagPool = java.util.concurrent.Executors.newFixedThreadPool(2)

    /** Tags van een nummer op de netwerkmap lezen (alleen het begin van het bestand wordt opgehaald). */
    private fun readTags(e: SmbMusic.Entry, cb: (Tags) -> Unit) {
        tagCache[e.path]?.let { cb(it); return }
        tagPool.execute {
            val t = runCatching {
                smbConfigure()
                val url = smb.urlFor(e.path)
                val mmr = android.media.MediaMetadataRetriever()
                try {
                    mmr.setDataSource(url, HashMap())
                    val pic = mmr.embeddedPicture?.let { bytes ->
                        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                        var sample = 1
                        while (o.outWidth / (sample * 2) >= 160) sample *= 2
                        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                    }
                    val title = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.ifEmpty { null }
                    val artist = (mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?: mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))?.trim()?.ifEmpty { null }
                    val album = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()?.ifEmpty { null }
                    // Geen hoes in het bestand: cover.jpg in de map, anders online opzoeken
                    Tags(title, artist, album, pic ?: findCover(e, artist, album, title))
                } finally {
                    runCatching { mmr.release() }
                }
            }.getOrElse { Tags(null, null, null, null) }
            tagCache[e.path] = t
            runOnUiThread { cb(t) }
        }
    }

    /**
     * Songtekst bij een eigen nummer op de netwerkmap, in deze volgorde:
     * 1. een .lrc (of .txt) met dezelfde naam naast het nummer, 2. tekst in het bestand zelf (tags),
     * 3. online (LRCLIB) op de tags, of anders op de bestandsnaam ("Artiest - Titel").
     */
    private fun smbLyrics(e: SmbMusic.Entry, durSec: Double?, hintArtist: String? = null, hintTitle: String? = null, hintAlbum: String? = null): LyricsApi.Lyrics? {
        runCatching { smbConfigure() }
        val stem = e.path.substringBeforeLast('.')
        for (ext in listOf(".lrc", ".LRC", ".txt")) {
            runCatching { smb.readSmall(stem + ext, 400_000) }.getOrNull()?.let { bytes ->
                val txt = String(bytes, Charsets.UTF_8).let { if ('\uFFFD' in it) String(bytes, Charsets.ISO_8859_1) else it }.removePrefix("\uFEFF")
                LyricsApi.parseLrc(txt)?.let { return it }
            }
        }
        // Begin van het bestand (tags staan vooraan) via de eigen doorgeefserver
        runCatching {
            val c = URL(smb.urlFor(e.path)).openConnection() as HttpURLConnection
            c.connectTimeout = 5_000; c.readTimeout = 10_000
            c.setRequestProperty("Range", "bytes=0-1499999")
            val head = c.inputStream.use { ins ->
                val buf = java.io.ByteArrayOutputStream()
                val tmp = ByteArray(65_536)
                while (buf.size() < 1_500_000) { val n = ins.read(tmp); if (n < 0) break; buf.write(tmp, 0, n) }
                buf.toByteArray()
            }
            LyricsApi.embedded(head)?.let { LyricsApi.parseLrc(it) }
        }.getOrNull()?.let { return it }
        val tg = tagCache[e.path]
        // Wat de speler zelf meldt (Music Assistant leest de tags) gaat voor de bestandsnaam
        var artist = tg?.artist ?: hintArtist?.ifBlank { null }
        var title = tg?.title ?: hintTitle?.ifBlank { null }
        if (artist == null || title == null) {
            // "01 - Artiest - Titel" of "Artiest - Titel"; anders de map als artiest
            val parts = e.name.substringBeforeLast('.').replace(Regex("""^\d{1,3}[.\s_-]+"""), "").split(" - ").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size >= 2) { artist = artist ?: parts[parts.size - 2]; title = title ?: parts.last() }
            else {
                title = title ?: parts.firstOrNull()
                artist = artist ?: e.path.substringBeforeLast('\\', "").split('\\').filter { it.isNotEmpty() }.let { d -> d.getOrNull(d.size - 2) ?: d.lastOrNull() }
            }
        }
        if (artist.isNullOrBlank() || title.isNullOrBlank()) return null
        return LyricsApi.find(artist, title, tg?.album ?: hintAlbum, durSec)
    }

    /** Gevonden hoesjes per map en per album (null = gezocht, niets gevonden). */
    private val coverCache = ConcurrentHashMap<String, java.util.Optional<android.graphics.Bitmap>>()

    private fun decodeCover(bytes: ByteArray): android.graphics.Bitmap? {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (o.outWidth / (sample * 2) >= 160) sample *= 2
        return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** Hoes zoeken: eerst cover.jpg/folder.jpg in de map, anders online (iTunes) op artiest + album. */
    private fun findCover(e: SmbMusic.Entry?, artist: String?, album: String?, title: String?): android.graphics.Bitmap? {
        val dir = e?.path?.substringBeforeLast('\\', "")
        if (dir != null) coverCache["dir:$dir"]?.let { if (it.isPresent) return it.get() }
        if (dir != null && !coverCache.containsKey("dir:$dir")) {
            val names = listOf("cover.jpg", "folder.jpg", "front.jpg", "Cover.jpg", "Folder.jpg", "Front.jpg", "cover.png", "folder.png", "AlbumArt.jpg")
            val found = names.firstNotNullOfOrNull { n ->
                smb.readSmall(if (dir.isEmpty()) n else "$dir\\$n")?.let { decodeCover(it) }
            }
            coverCache["dir:$dir"] = java.util.Optional.ofNullable(found)
            if (found != null) return found
        }
        if (artist == null) return null
        val key = "web:${artist.lowercase(NL)}|${(album ?: title ?: "").lowercase(NL)}"
        coverCache[key]?.let { return if (it.isPresent) it.get() else null }
        val bmp = runCatching {
            val term = java.net.URLEncoder.encode("$artist ${album ?: title ?: ""}".trim(), "UTF-8")
            val entity = if (album != null) "album" else "song"
            val conn = URL("https://itunes.apple.com/search?term=$term&entity=$entity&limit=15&country=NL").openConnection() as HttpURLConnection
            conn.connectTimeout = 6_000; conn.readTimeout = 8_000
            val res = JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).optJSONArray("results")
            val items = (0 until (res?.length() ?: 0)).mapNotNull { res!!.optJSONObject(it) }
            // Het album dat echt zo heet (anders zou bijv. een ander album van dezelfde artiest gekozen kunnen worden)
            fun norm(x: String) = x.lowercase(NL).replace(Regex("[^a-z0-9]"), "")
            val best = album?.let { al -> items.firstOrNull { norm(it.optString("collectionName")) == norm(al) }
                ?: items.firstOrNull { norm(it.optString("collectionName")).startsWith(norm(al)) } } ?: items.firstOrNull()
            val art = best?.optString("artworkUrl100")?.takeIf { it.startsWith("http") }
                ?.replace("100x100bb", "300x300bb") ?: return@runCatching null
            val c2 = URL(art).openConnection() as HttpURLConnection
            c2.connectTimeout = 6_000; c2.readTimeout = 10_000
            decodeCover(c2.inputStream.use { it.readBytes() })
        }.getOrNull()
        coverCache[key] = java.util.Optional.ofNullable(bmp)
        return bmp
    }

    /**
     * Hoes voor wat een speler (bijv. Music Assistant op de Chromecast) nu speelt als die zelf geen
     * plaatje meegeeft: via de map die we daar afspelen, anders online op artiest/album/titel.
     */
    private fun coverForPlaying(entity: String, artist: String?, album: String?, title: String?): android.graphics.Bitmap? {
        val f = maFolder
        val entry = if (f != null && f.first == entity && title != null) {
            val t = title.lowercase(NL)
            f.third.firstOrNull { e -> tagCache[e.path]?.title?.equals(title, true) == true }
                ?: f.third.firstOrNull { e -> e.name.lowercase(NL).contains(t) }
        } else null
        entry?.let { tagCache[it.path]?.art }?.let { return it }
        return findCover(entry, artist, album, title)
    }

    /**
     * Regel in een wachtrij voor een nummer van de netwerkmap: eerst de bestandsnaam, zodra de tags
     * binnen zijn titel, artiest en hoes. [now] = speelt nu; [curTitle] = titel die de speler meldt.
     */
    private fun tagRow(e: SmbMusic.Entry, nr: Int, now: Boolean, curTitle: String?, done: Boolean, onClick: () -> Unit): View {
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            background = GradientDrawable().apply { setColor(0xFF3A3A3A.toInt()); cornerRadius = dp(6).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) }
        }
        val t = TextView(this).apply {
            text = "$nr.  " + e.name.substringBeforeLast('.')
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val sub = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFFA0A0A0.toInt())
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        val bg = GradientDrawable().apply { cornerRadius = dp(10).toFloat() }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = bg
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(5) }
            addView(img)
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(t)
                addView(sub)
            })
            isClickable = true
            setOnClickListener { onClick() }
        }
        fun style(on: Boolean) {
            bg.setColor(if (on) 0xFF2E2610.toInt() else 0xFF262626.toInt())
            t.setTextColor(if (on) 0xFFFFB300.toInt() else if (done) 0xFF8A8A8A.toInt() else Color.WHITE)
        }
        style(now)
        readTags(e) { tags ->
            tags.title?.let { t.text = "$nr.  $it" }
            val s2 = joinNonEmpty(tags.artist, tags.album)
            if (s2.isNotEmpty()) { sub.text = s2; sub.visibility = View.VISIBLE }
            tags.art?.let { img.setImageBitmap(it) }
            if (!now && curTitle != null && tags.title != null && tags.title.equals(curTitle, true)) style(true)
        }
        return row
    }

    // ---------- Geluid op deze telefoon: andere apps stil zetten ----------

    private val audioManager by lazy { getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager }
    private var focusReq: android.media.AudioFocusRequest? = null

    private fun dropAudioFocus() {
        focusReq?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        focusReq = null
    }

    /**
     * Audiofocus pakken: andere apps op deze telefoon (bijv. Spotify) stoppen dan met spelen.
     * [keep] = we spelen zelf af en houden de focus; anders even pakken en weer loslaten.
     */
    private fun takeAudioFocus(keep: Boolean) {
        dropAudioFocus()
        val req = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build()
            )
            .setOnAudioFocusChangeListener { change ->
                // Een andere app gaat spelen: wij pauzeren (bij een korte melding hervatten we daarna)
                runOnUiThread {
                    val lp = localPlayer ?: return@runOnUiThread
                    when (change) {
                        android.media.AudioManager.AUDIOFOCUS_LOSS,
                        android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ->
                            if (runCatching { lp.isPlaying }.getOrDefault(false)) {
                                lp.pause(); pausedByFocus = change == android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                            }
                        android.media.AudioManager.AUDIOFOCUS_GAIN ->
                            if (pausedByFocus) { pausedByFocus = false; lp.start() }
                    }
                }
            }
            .build()
        runCatching { audioManager.requestAudioFocus(req) }
        focusReq = req
        if (!keep) handler.postDelayed({ if (focusReq === req && localPlayer == null) dropAudioFocus() }, 1_500)
    }

    @Volatile private var pausedByFocus = false

    /** Iets elders laten spelen: geluid op deze telefoon (eigen speler én andere apps) stoppen. */
    private fun silencePhone() {
        stopLocal()
        takeAudioFocus(keep = false)
    }

    private fun playLocal(tracks: List<SmbMusic.Entry>, startAt: Int) {
        musicRun++   // eventuele cast-wachtrij stoppen
        localQueue = tracks
        playLocalAt(startAt)
    }

    private fun playLocalAt(i: Int) {
        localPlayer?.let { runCatching { it.release() } }
        localPlayer = null
        val e = localQueue.getOrNull(i) ?: run { mediaStatus.text = "Klaar met afspelen"; localQueue = emptyList(); return }
        localIndex = i
        mediaStatus.text = "📱 ${e.name.substringBeforeLast('.')} laden…"
        thread {
            val url = runCatching { smbConfigure(); smb.urlFor(e.path) }
            runOnUiThread {
                val u = url.getOrNull() ?: run { mediaStatus.text = "Afspelen mislukt: ${url.exceptionOrNull()?.message}"; return@runOnUiThread }
                localPlayer = android.media.MediaPlayer().apply {
                    setAudioAttributes(
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build()
                    )
                    setWakeMode(this@MainActivity, android.os.PowerManager.PARTIAL_WAKE_LOCK)
                    setOnPreparedListener {
                        takeAudioFocus(keep = true)
                        it.start()
                        mediaStatus.text = "📱 ${e.name.substringBeforeLast('.')} (${i + 1}/${localQueue.size})"
                        refreshMedia()
                    }
                    setOnCompletionListener { playLocalAt(localIndex + 1) }
                    setOnErrorListener { _, what, _ -> mediaStatus.text = "Afspelen mislukt (fout $what)"; true }
                    setDataSource(u)
                    prepareAsync()
                }
            }
        }
    }

    private fun toggleLocal() {
        val p = localPlayer ?: return
        if (p.isPlaying) p.pause() else p.start()
        refreshMedia()
    }

    private fun stopLocal() {
        val had = localPlayer != null
        localPlayer?.let { runCatching { it.release() } }
        localPlayer = null
        localQueue = emptyList()
        if (had) dropAudioFocus()
    }

    /** Hele songtekst in een scrollbaar venster. */
    private fun showLyricsText(title: String, text: String) {
        SheetAlert(this)
            .setTitle(title)
            .setView(ScrollView(this).apply {
                addView(TextView(this@MainActivity).apply {
                    this.text = text
                    textSize = 16f
                    setTextColor(Color.WHITE)
                    setLineSpacing(0f, 1.2f)
                    setPadding(dp(22), dp(8), dp(22), dp(16))
                })
            })
            .setPositiveButton("Sluiten", null)
            .show()
    }

    /** Bediening voor muziek van de netwerkmap op deze telefoon: voortgang, spoelen, wachtrij (veegbaar). */
    private fun showLocalSheet() {
        val dialog = sheet()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(22))
        }
        content.addView(View(this).apply {
            background = GradientDrawable().apply { setColor(0xFF555555.toInt()); cornerRadius = dp(2).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12) }
        })
        content.addView(TextView(this).apply {
            text = "Deze telefoon"
            textSize = 19f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        })
        val cover = TextView(this).apply {
            text = "♫"
            textSize = 64f
            setTextColor(0xFFFFB300.toInt())
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(0xFF2E2610.toInt()); cornerRadius = dp(12).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(160), dp(160)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(12) }
        }
        content.addView(cover)
        val title = TextView(this).apply {
            textSize = 17f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(12), 0, 0)
        }
        val sub = TextView(this).apply {
            textSize = 14f; setTextColor(0xFFB0B0B0.toInt()); gravity = Gravity.CENTER; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, 0, 0, dp(8))
        }
        content.addView(title)
        content.addView(sub)
        val lyricsBar = LyricsBar(this, 0xFFFFC94D.toInt()) { showLyricsText(title.text.toString(), it) }
        content.addView(lyricsBar)
        val bar = SeekBar(this).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(0xFFFFB300.toInt())
            thumbTintList = ColorStateList.valueOf(0xFFFFB300.toInt())
        }
        val pos = TextView(this).apply { textSize = 12f; setTextColor(0xFF999999.toInt()) }
        val dur = TextView(this).apply { textSize = 12f; setTextColor(0xFF999999.toInt()); gravity = Gravity.END }
        content.addView(bar)
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), 0, dp(14), dp(8))
            addView(pos, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(dur, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
        var dragging = false
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, v: Int, fromUser: Boolean) {
                val d = runCatching { localPlayer?.duration ?: 0 }.getOrDefault(0)
                if (fromUser && d > 0) pos.text = fmtSec(d / 1000.0 * v / 1000)
            }
            override fun onStartTrackingTouch(sb: SeekBar) { dragging = true }
            override fun onStopTrackingTouch(sb: SeekBar) {
                dragging = false
                localPlayer?.let { lp -> runCatching { lp.seekTo((lp.duration.toLong() * sb.progress / 1000).toInt()) } }
            }
        })
        fun seekBy(sec: Int) {
            localPlayer?.let { lp -> runCatching { lp.seekTo((lp.currentPosition + sec * 1000).coerceIn(0, lp.duration)) } }
        }
        fun ctl(label: String, size: Float = 24f, onTap: () -> Unit) = TextView(this).apply {
            text = label; textSize = size; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(14).toFloat() }
            isClickable = true
            setOnClickListener { alpha = 0.5f; postDelayed({ alpha = 1f }, 150); onTap() }
            layoutParams = LinearLayout.LayoutParams(0, dp(58), 1f).apply { marginStart = dp(6); marginEnd = dp(6) }
        }
        val playBtn = ctl("❚❚", 22f) { toggleLocal() }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
            addView(ctl("⏮\uFE0E") {
                // Na 3 s: terug naar het begin van dit nummer, anders het vorige
                val lp = localPlayer
                if (lp != null && runCatching { lp.currentPosition }.getOrDefault(0) > 3_000) runCatching { lp.seekTo(0) }
                else if (localIndex > 0) playLocalAt(localIndex - 1)
            })
            addView(ctl("−15", 16f) { seekBy(-15) })
            addView(playBtn)
            addView(ctl("+30", 16f) { seekBy(30) })
            addView(ctl("⏭\uFE0E") { if (localIndex + 1 < localQueue.size) playLocalAt(localIndex + 1) })
        })
        val queueHint = TextView(this).apply {
            text = "▲  Wachtrij"; textSize = 13f; setTextColor(0xFF9A9A9A.toInt()); gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(4)); isClickable = true
        }
        content.addView(queueHint)
        val queueList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val queueScroll = ScrollView(this).apply {
            addView(queueList)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320))
        }
        content.addView(queueScroll)
        var shownIndex = -1
        fun fillQueue() {
            queueList.removeAllViews()
            shownIndex = localIndex
            localQueue.forEachIndexed { i, e ->
                queueList.addView(tagRow(e, i + 1, i == localIndex, null, i < localIndex) { playLocalAt(i) })
            }
        }
        var queueOpen = false
        fun setQueue(open: Boolean) {
            queueOpen = open
            queueScroll.visibility = if (open) View.VISIBLE else View.GONE
            cover.visibility = if (open) View.GONE else View.VISIBLE
            queueHint.text = if (open) "▼  Wachtrij inklappen" else "▲  Wachtrij"
            if (open) fillQueue()
        }
        queueHint.setOnClickListener { setQueue(!queueOpen) }
        val ticker = object : Runnable {
            override fun run() {
                val lp = localPlayer
                val e = localQueue.getOrNull(localIndex)
                if (e == null) { title.text = "Niets aan het spelen"; sub.text = "" }
                else {
                    val tg = tagCache[e.path]
                    if (tg == null) readTags(e) {}
                    title.text = tg?.title ?: e.name.substringBeforeLast('.')
                    sub.text = (joinNonEmpty(tg?.artist, tg?.album).ifEmpty { e.path.substringBeforeLast('\\').substringAfterLast('\\') }) +
                        "  ·  ${localIndex + 1}/${localQueue.size}"
                    if (tg?.art != null && cover.tag !== tg.art) {
                        cover.tag = tg.art
                        cover.text = ""
                        cover.background = android.graphics.drawable.BitmapDrawable(resources, tg.art)
                        cover.clipToOutline = true
                    }
                }
                val p = runCatching { lp?.currentPosition ?: 0 }.getOrDefault(0)
                val d = runCatching { lp?.duration ?: 0 }.getOrDefault(0)
                if (!dragging && d > 0) { bar.progress = (p.toLong() * 1000 / d).toInt(); pos.text = fmtSec(p / 1000.0) }
                // Songtekst: .lrc naast het nummer, tekst in het bestand, of online (zodra de tags gelezen zijn)
                if (e != null && tagCache.containsKey(e.path)) {
                    val ds = if (d > 0) d / 1000.0 else null
                    lyricsBar.loadWith("smb:" + e.path) { smbLyrics(e, ds) }
                }
                lyricsBar.update(p / 1000.0)
                dur.text = if (d > 0) fmtSec(d / 1000.0) else ""
                playBtn.text = if (runCatching { lp?.isPlaying == true }.getOrDefault(false)) "❚❚" else "▶\uFE0E"
                if (queueOpen && shownIndex != localIndex) fillQueue()
                handler.postDelayed(this, 500)
            }
        }
        dialog.setContentView(SwipeSheet(this, content, noIntercept = null,
            onUp = { if (!queueOpen) setQueue(true) },
            onDown = { if (queueOpen) setQueue(false) else dialog.dismiss() }))
        dialog.setOnKeyListener { _, _, event ->
            if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) dispatchKeyEvent(event) else false
        }
        dialog.window?.apply {
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt())
                cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f)
            })
            setGravity(Gravity.BOTTOM)
            setLayout(sheetWidth(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.setOnDismissListener { handler.removeCallbacks(ticker) }
        dialog.show()
        handler.post(ticker)
    }

    private fun playSpotify(item: SpotifyApi.Item, device: SpotifyApi.Device) {
        silencePhone()
        if (isUpstairs(device.name)) zoneUp = true
        mediaStatus.text = "${item.name} op ${device.name}…"
        thread {
            // Receiver aan en op de juiste ingang, afhankelijk van het apparaat
            val n = device.name.lowercase(NL)
            when {
                "chromecast" in n || "audio woonkamer" in n -> prepareReceiver("AUX1")
                "googletv" in n || "google tv" in n || "tv in woonkamer" in n -> prepareWatching(SOURCE_APPS)
                "denon" in n || "heos" in n -> prepareReceiver("HEOS Music")
            }
            val r = runCatching { spotify.play(device.id, item) }
            runOnUiThread {
                r.exceptionOrNull()?.let { showPlayError(device.name, it.message, viaMa = false) }
                mediaStatus.text = r.exceptionOrNull()?.let { "Afspelen mislukt: ${it.message}" }
                    ?: "${item.name} speelt op ${device.name}"
                handler.postDelayed({ refreshMedia() }, 2_000)
            }
        }
    }

    /** Tegels: 3 naast elkaar, verhouding past precies bij de logo's (480×300). */
    private val TILE_COLS get() = if (isTablet) 5 else 3
    /** Tegelhoogte in dp. Op de tablet in de verhouding van de logo's (480×300 = 1,6), zodat er niets wordt afgekapt. */
    private val TILE_H: Int get() {
        if (!isTablet) return 72
        val wDp = resources.configuration.screenWidthDp - 97 - 32   // navigatiebalk links + marges
        val tileW = (wDp - TILE_GAP * (TILE_COLS - 1)) / TILE_COLS
        return (tileW / 1.6f).toInt().coerceIn(80, 160)
    }
    private val TILE_GAP = 10

    private fun View.setupTile(color: Int, second: Boolean, onTap: () -> Unit) {
        background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(16).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(0, dp(TILE_H), 1f).apply { if (second) marginStart = dp(TILE_GAP) }
        isClickable = true
        isFocusable = true
        setOnClickListener {
            alpha = 0.6f
            postDelayed({ alpha = 1f }, 250)
            onTap()
        }
    }

    // ---------- Alles uit ----------

    private fun confirmAllOff() {
        SheetAlert(this)
            .setTitle("Alles uit?")
            .setMessage("Alle lampen, de tv en de receiver gaan uit. De GoogleTV-box en TV+ blijven aan.")
            .setPositiveButton("Alles uit") { _, _ -> allOff() }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    private fun allOff() {
        stopLocal()
        val status = when (currentTab) {
            TAB_DASH -> dashStatus
            TAB_MEDIA -> mediaStatus
            1 -> pveStatus
            2 -> fritzStatus
            else -> statusText
        }
        status.text = "Alles uitzetten…"
        thread {
            val allIds = (LIGHT_GROUPS.flatMap { it.second }.filter { !it.startsWith("~") } +
                groupMembers.flatten().filter { it.state != "not_found" }.map { it.id }).distinct()
            val lights = JSONArray().apply { allIds.filter { it.startsWith("light.") }.forEach { put(it) } }
            // Stekkers op het Lampen-tabblad gaan ook uit
            val plugs = JSONArray().apply { allIds.filter { it.startsWith("switch.") }.forEach { put(it) } }
            val calls = listOfNotNull(
                "light/turn_off" to JSONObject().put("entity_id", lights),
                if (plugs.length() > 0) "switch/turn_off" to JSONObject().put("entity_id", plugs) else null,
                "media_player/turn_off" to JSONObject().put("entity_id", MEDIA_TV),
                "media_player/turn_off" to JSONObject().put("entity_id", DASH_RECEIVER),
                // GoogleTV-box en TV+ blijven aan (uit = standby, en dan reageren ze traag/niet)
            )
            // Wel stoppen met afspelen op de box, zodat Kodi e.d. niet doorspelen
            quietService("media_player/media_stop", JSONObject().put("entity_id", MEDIA_PLAYER))
            val failed = calls.count { (service, data) ->
                runCatching { haRequest("POST", "/api/services/$service", data.toString()) }.isFailure
            }
            runOnUiThread {
                status.text = if (failed == 0) "Alles is uit" else "Niet alles ging uit ($failed van ${calls.size} mislukt)"
                handler.postDelayed({ refreshCurrentTab(force = true) }, 1_500)
            }
        }
    }

    // ---------- Automatisch: tv en receiver klaarzetten ----------

    /**
     * De HEOS-speler van de Denon, opgezocht in de HEOS-integratie (de entiteit-ID kan veranderen na opnieuw
     * instellen). Valt terug op [DASH_HEOS]. Wordt 10 minuten onthouden.
     */
    @Volatile private var heosEntityCache: Pair<String, Long>? = null
    private fun heosEntity(): String {
        heosEntityCache?.let { (e, t) -> if (System.currentTimeMillis() - t < 600_000) return e }
        val found = runCatching {
            haRequest("POST", "/api/template", JSONObject().put("template",
                "{{ integration_entities('heos') | select('match', 'media_player\\.') | list | join(',') }}").toString())
                .trim().split(',').map { it.trim() }.filter { it.startsWith("media_player.") }
        }.getOrDefault(emptyList())
        // Meerdere HEOS-spelers? Dan die van de Denon, anders de eerste
        val e = found.firstOrNull { it == DASH_HEOS } ?: found.firstOrNull { "denon" in it || "avc" in it || "avr" in it }
            ?: found.firstOrNull() ?: DASH_HEOS
        if (found.isNotEmpty()) heosEntityCache = e to System.currentTimeMillis()
        return e
    }

    private fun stateOf(entity: String): JSONObject? =
        runCatching { JSONObject(haRequest("GET", "/api/states/$entity", null)) }.getOrNull()

    /** Stilletjes een dienst aanroepen (geen foutmelding in beeld). */
    private fun quietService(service: String, data: JSONObject) {
        runCatching { haRequest("POST", "/api/services/$service", data.toString()) }
    }

    /**
     * Zet de LG-tv aan en de receiver aan op [source]. Draait op de achtergrond en blokkeert niets.
     */
    private fun prepareWatching(source: String) {
        // LG-tv aan (staat hij uit, dan is hij in HA vaak 'unavailable')
        if (stateOf(MEDIA_TV)?.optString("state") != "on") {
            // Wekpakket rechtstreeks (werkt ook als de tv helemaal slaapt) + aan via HomeKit
            quietService(
                "wake_on_lan/send_magic_packet",
                JSONObject().put("mac", TV_MAC).put("broadcast_address", TV_BROADCAST)
            )
            quietService("media_player/turn_on", JSONObject().put("entity_id", MEDIA_TV))
        }
        prepareReceiver(source)
    }

    /** Receiver aan en op de juiste bron. */
    /** Receiver aan en op [source]. Geeft true als er iets omgeschakeld moest worden (dan even laten bijkomen). */
    private var receiverJustSwitched = false
    /** Hoe lang het klaarzetten van de receiver duurde (ms), voor de tijdsmelding bij de radio. */
    private var receiverPrepMs = 0L
    private fun prepareReceiver(source: String) {
        val t0 = System.currentTimeMillis()
        try { prepareReceiverInner(source) } finally { receiverPrepMs = System.currentTimeMillis() - t0 }
    }
    /** De Denon meldt "HEOS Music" na het omschakelen vaak als "NET" (of "Online Music"): dat is dezelfde bron. */
    private fun sameReceiverSource(current: String?, wanted: String): Boolean {
        if (current == null) return false
        if (current.equals(wanted, ignoreCase = true)) return true
        val heos = listOf("heos music", "heos", "net", "online music", "network")
        return wanted.lowercase(NL) in heos && current.lowercase(NL) in heos
    }

    private fun prepareReceiverInner(source: String) {
        zoneUp = false   // iets beneden gestart: balk toont weer de woonkamer
        receiverJustSwitched = false
        val rec = stateOf(DASH_RECEIVER)
        if (rec?.optString("state") in listOf(null, "off", "standby", "unavailable")) {
            quietService("media_player/turn_on", JSONObject().put("entity_id", DASH_RECEIVER))
            receiverJustSwitched = true
            Thread.sleep(3_000)
        }
        for (attempt in 0 until 3) {
            val current = stateOf(DASH_RECEIVER)?.optJSONObject("attributes")?.optString("source")
            if (sameReceiverSource(current, source)) break
            quietService("media_player/select_source", JSONObject().put("entity_id", DASH_RECEIVER).put("source", source))
            receiverJustSwitched = true
            Thread.sleep(2_000)
        }
    }

    // ---------- Zenders kiezen (KPN TV+) ----------

    /** Welke TV+-ontvanger de zenderkeuze, gids en afstandsbediening nu bedienen. */
    private var tvBox: String
        get() = prefs().getString(KEY_TV_BOX, TVPLUS_REMOTE).takeIf { b -> TV_BOXES.any { it.first == b } } ?: TVPLUS_REMOTE
        set(v) { prefs().edit().putString(KEY_TV_BOX, v).apply() }
    private fun boxName(b: String) = TV_BOXES.firstOrNull { it.first == b }?.second ?: "TV+"
    private fun boxColor(b: String) = TV_BOXES.firstOrNull { it.first == b }?.third ?: 0xFF18BCF2.toInt()
    private fun lastChannelKey(b: String) = if (b == TVPLUS_REMOTE) KEY_LAST_CHANNEL else KEY_LAST_CHANNEL + "_" + b.substringAfter('.')
    private fun lastChannelNum(b: String) = prefs().getInt(lastChannelKey(b), -1)
    private fun lastChannelOf(b: String) = lastChannelNum(b).let { n -> TV_CHANNELS.firstOrNull { it.num == n } }

    /** Kiezer "Kijken op: Woonkamer ▾" — wisselt de ontvanger; [onChange] tekent opnieuw. */
    private fun boxChip(onChange: () -> Unit): TextView = TextView(this).apply {
        textSize = 14f
        setTextColor(Color.WHITE)
        setPadding(dp(14), dp(9), dp(14), dp(9))
        fun paint() {
            val c = boxColor(tvBox)
            text = "Kijken op  ${boxName(tvBox)}  ▾"
            background = GradientDrawable().apply {
                setColor((c and 0x00FFFFFF) or 0x33000000); setStroke(dp(1), c); cornerRadius = dp(18).toFloat()
            }
        }
        paint()
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(8) }
        isClickable = true
        setOnClickListener {
            val i = TV_BOXES.indexOfFirst { it.first == tvBox }
            tvBox = TV_BOXES[(i + 1) % TV_BOXES.size].first
            paint(); onChange()
        }
    }

    /** Klein label met de kamer waar deze zender nu op staat (of null). */
    private fun onBoxBadge(num: Int): TextView? {
        val boxes = TV_BOXES.filter { lastChannelNum(it.first) == num }
        if (boxes.isEmpty()) return null
        return TextView(this).apply {
            text = boxes.joinToString(" · ") { it.second.uppercase(NL) }
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFF111111.toInt())
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = GradientDrawable().apply { setColor(boxes.first().third); cornerRadius = dp(6).toFloat() }
        }
    }

    private fun lastChannel(): TvChannel? {
        val n = prefs().getInt(KEY_LAST_CHANNEL, -1)
        return TV_CHANNELS.firstOrNull { it.num == n }
    }

    private val logoMem = android.util.LruCache<String, android.graphics.Bitmap>(120)

    /** Zenderlogo laden: eenmalig downloaden naar de cache-map, verkleind decoderen. */
    private fun loadLogo(view: ImageView, path: String, onFail: () -> Unit) {
        view.tag = path
        logoMem.get(path)?.let { view.setImageBitmap(it); return }
        imagePool.execute {
            val bmp = runCatching {
                val dir = java.io.File(cacheDir, "logos").apply { mkdirs() }
                val file = java.io.File(dir, path.replace('/', '_') + ".png")
                if (!file.exists() || file.length() == 0L) {
                    val c = URL(LOGO_BASE + path + ".png").openConnection() as HttpURLConnection
                    c.connectTimeout = 8_000; c.readTimeout = 10_000
                    if (c.responseCode !in 200..299) throw java.io.IOException("logo ${c.responseCode}")
                    val tmp = java.io.File(dir, file.name + ".tmp")
                    c.inputStream.use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
                    tmp.renameTo(file)
                }
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(file.path, o)
                var sample = 1
                while (o.outWidth / (sample * 2) >= 160) sample *= 2
                android.graphics.BitmapFactory.decodeFile(file.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            }.getOrNull()
            runOnUiThread {
                if (view.tag != path) return@runOnUiThread
                if (bmp == null) onFail() else { logoMem.put(path, bmp); view.setImageBitmap(bmp) }
            }
        }
    }

    /** Logo van een zender (of null als er geen is); bij mislukken wordt [fallback] zichtbaar. */
    private fun channelLogo(ch: TvChannel, w: Int, h: Int, fallback: View): ImageView? {
        val path = TV_LOGOS[ch.num] ?: return null
        fallback.visibility = View.GONE
        return ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = false
            layoutParams = LinearLayout.LayoutParams(w, h)
            contentDescription = ch.name
            loadLogo(this, path) { visibility = View.GONE; fallback.visibility = View.VISIBLE }
        }
    }

    /** Inklapbare groepskop; stand wordt onthouden. Geeft de container voor de inhoud terug. */
    private fun tvGroup(parent: LinearLayout, title: String, count: Int, defaultOpen: Boolean): LinearLayout {
        val key = "tvgrp_" + title
        var open = prefs().getBoolean(key, defaultOpen)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = if (open) View.VISIBLE else View.GONE }
        val head = TextView(this).apply {
            textSize = 12f
            letterSpacing = 0.05f
            setTextColor(0xFFCCCCCC.toInt())
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(4), dp(12), dp(4), dp(10))
            fun label() { text = (if (open) "▾  " else "▸  ") + title.uppercase(NL) + "  ·  " + count }
            label()
            isClickable = true
            setOnClickListener {
                open = !open
                prefs().edit().putBoolean(key, open).apply()
                body.visibility = if (open) View.VISIBLE else View.GONE
                label()
            }
        }
        parent.addView(head)
        parent.addView(body)
        return body
    }

    /** Keuzescherm dat van onderen omhoog komt: favorieten, alle zenders, zappen en nummer. */
    /** Tv-gids in de app: per zender wat er nu loopt (met voortgang) en wat er straks komt. Tik = overschakelen. */
    private fun showGuideSheet() {
        val dialog = sheet()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(18))
        }
        content.addView(View(this).apply {
            background = GradientDrawable().apply { setColor(0xFF555555.toInt()); cornerRadius = dp(2).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12) }
        })
        // Kop: titel met een klein zoek-icoon; tik = titel wordt een zoekveld
        var query = ""
        lateinit var renderRef: () -> Unit
        val guideTitle = TextView(this).apply {
            text = "Tv-gids"
            textSize = 19f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val searchField = EditText(this).apply {
            hint = "Zoek programma of zender"
            textSize = 16f
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF777777.toInt())
            setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(18).toFloat() }
            setPadding(dp(14), dp(8), dp(14), dp(8))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val searchIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_search)
            setColorFilter(0xFF9A9A9A.toInt())
            setPadding(dp(10), dp(8), dp(4), dp(8))
            contentDescription = "Zoeken in de gids"
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        }
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        val searchDelay = Runnable { renderRef() }
        searchField.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) {
                query = e?.toString()?.trim().orEmpty()
                handler.removeCallbacks(searchDelay)
                handler.postDelayed(searchDelay, 250)
            }
        })
        searchField.setOnEditorActionListener { v, _, _ -> imm.hideSoftInputFromWindow(v.windowToken, 0); true }
        searchIcon.setOnClickListener {
            if (searchField.visibility == View.VISIBLE) {
                searchField.setText("")
                query = ""
                imm.hideSoftInputFromWindow(searchField.windowToken, 0)
                searchField.visibility = View.GONE
                guideTitle.visibility = View.VISIBLE
                searchIcon.setImageResource(R.drawable.ic_search)
                renderRef()
            } else {
                guideTitle.visibility = View.GONE
                searchField.visibility = View.VISIBLE
                searchIcon.setImageDrawable(null)
                searchIcon.setImageDrawable(TextDrawableX("✕"))
                searchField.requestFocus()
                imm.showSoftInput(searchField, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(guideTitle)
            addView(searchField)
            addView(searchIcon)
        })
        val status = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(0, dp(6), 0, dp(6))
            text = "Gids laden…"
        }
        content.addView(status)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)
        val timeFmt = java.text.SimpleDateFormat("HH:mm", NL)
        fun hm(t: Long) = timeFmt.format(java.util.Date(t))
        val current = prefs().getInt(KEY_LAST_CHANNEL, -1)
        // Tijdstip in de gids: null = nu (live), anders een gekozen dag/tijd (terugkijken)
        var at: Long? = null
        // Bladeren per programma: 0 = wat er op dat moment loopt, +1 = volgende, -1 = vorige, ...
        var shift = 0
        val atFmt = java.text.SimpleDateFormat("EEE d MMM HH:mm", NL)
        lateinit var render: () -> Unit
        val atLabel = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(16).toFloat() }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8); marginEnd = dp(8) }
        }
        fun updateLabel() {
            val base = at?.let { "↺  " + atFmt.format(java.util.Date(it)) }
            val step = when {
                shift == 0 -> null
                shift == 1 -> "Volgende"
                shift == -1 -> "Vorige"
                shift > 0 -> "+$shift programma's"
                else -> "${shift} programma's"
            }
            atLabel.text = listOfNotNull(base, step).joinToString("  ·  ").ifEmpty { "Nu" }
            atLabel.background = GradientDrawable().apply {
                setColor(when { at != null -> 0xFF4A3A10.toInt(); shift > 0 -> 0xFF10344A.toInt(); shift < 0 -> 0xFF4A3A10.toInt(); else -> 0xFF2A2A2A.toInt() })
                cornerRadius = dp(16).toFloat()
            }
        }
        fun setAt(t: Long?) {
            val nowMs = System.currentTimeMillis()
            at = t?.takeIf { it < nowMs - 60_000L || it > nowMs + 60_000L }
            shift = 0
            updateLabel()
            render()
        }
        fun setShift(k: Int) { shift = k.coerceIn(-40, 40); updateLabel(); render() }
        fun stepBtn(label: String, onTap: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(16).toFloat() }
            isClickable = true
            setOnClickListener { onTap() }
        }
        val stepRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(2))
            addView(stepBtn("◀ vorige") { setShift(shift - 1) })
            addView(atLabel)
            addView(stepBtn("volgende ▶") { setShift(shift + 1) })
        }
        content.addView(stepRow, 2)  // direct onder de titel
        content.addView(boxChip { render() }, 2)
        atLabel.setOnClickListener {
            // Dag kiezen (7 dagen terug), daarna het tijdstip
            val dayFmt = java.text.SimpleDateFormat("EEEE d MMMM", NL)
            val cal = java.util.Calendar.getInstance()
            val days = (0..7).map { back ->
                (cal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -back) }
            }
            val names = arrayOf("Nu (live)") + days.mapIndexed { i, c ->
                when (i) { 0 -> "Vandaag"; 1 -> "Gisteren"; else -> dayFmt.format(c.time) }
            }
            SheetAlert(this).setTitle("Terug naar nu, of terugkijken vanaf…").setItems(names) { _, which ->
                if (which == 0) { setAt(null); return@setItems }
                val c = days[which - 1]
                android.app.TimePickerDialog(this, { _, h, m ->
                    c.set(java.util.Calendar.HOUR_OF_DAY, h); c.set(java.util.Calendar.MINUTE, m)
                    c.set(java.util.Calendar.SECOND, 0)
                    setAt(c.timeInMillis)
                }, 20, 30, true).show()
            }.show()
        }
        atLabel.text = "Nu"
        renderRef = { render() }
        render = fun() {
            list.removeAllViews()
            stepRow.visibility = if (query.isEmpty()) View.VISIBLE else View.GONE
            if (query.isNotEmpty()) { renderGuideSearch(query, list, status, dialog); return }
            var missing = 0
            fun header(t: String) = list.addView(TextView(this).apply {
                text = t.uppercase(NL)
                textSize = 12f
                letterSpacing = 0.05f
                setTextColor(0xFFAAAAAA.toInt())
                setPadding(0, dp(12), 0, dp(6))
            })
            fun rows(chs: List<TvChannel>, into: LinearLayout) = chs.forEach { ch ->
                val t = at ?: System.currentTimeMillis()
                val realNow = System.currentTimeMillis()
                val (now, next) = TvGuide.relative(ch.name, t, shift)
                if (now == null && next == null) missing++
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    background = GradientDrawable().apply {
                        setColor(0xFF262626.toInt()); cornerRadius = dp(12).toFloat()
                        if (ch.num == lastChannelNum(tvBox)) setStroke(dp(2), boxColor(tvBox))
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                    isClickable = true
                    // Afgelopen of gekozen-in-het-verleden programma = terugkijken vanaf het begin; loopt het nu of komt het nog = live
                    setOnClickListener {
                        dialog.dismiss()
                        val p = now
                        val nowMs = System.currentTimeMillis()
                        val replay = p != null && p.start < nowMs && (p.stop <= nowMs || at != null)
                        tuneChannel(ch.num, ch.name, if (replay) p!!.start else null)
                    }
                }
                row.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(10) }
                    isClickable = true
                    setOnClickListener { showChannelDaySheet(ch, now?.start ?: at ?: System.currentTimeMillis()) }
                    addView(TextView(this@MainActivity).apply {
                        text = ch.num.toString()
                        textSize = 12f
                        setTextColor(Color.WHITE)
                        setTypeface(typeface, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        setPadding(dp(6), dp(3), dp(6), dp(3))
                        background = GradientDrawable().apply { setColor(ch.color); cornerRadius = dp(7).toFloat() }
                    })
                    val nameView = TextView(this@MainActivity).apply {
                        text = ch.name
                        textSize = 11f
                        setTextColor(0xFFCFCFCF.toInt())
                        gravity = Gravity.CENTER
                        maxLines = 2
                        setPadding(0, dp(3), 0, 0)
                    }
                    channelLogo(ch, dp(60), dp(30), nameView)?.let {
                        (it.layoutParams as LinearLayout.LayoutParams).topMargin = dp(4)
                        addView(it)
                    }
                    addView(nameView)
                })
                row.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(this@MainActivity).apply {
                        text = now?.title ?: if (next == null) "Geen gidsgegevens" else "—"
                        textSize = 15f
                        setTextColor(if (now != null) Color.WHITE else 0xFF8A8A8A.toInt())
                        setTypeface(typeface, Typeface.BOLD)
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                    // Loopt dit programma nu (of is het het "nu" van de gekozen tijd): voortgangsbalk; anders alleen de tijden
                    val ref = if (shift == 0) t else realNow
                    if (now != null && (now.start > ref || now.stop <= ref)) {
                        addView(TextView(this@MainActivity).apply {
                            text = "${hm(now.start)} – ${hm(now.stop)}" + if (now.stop <= realNow) "  ·  terugkijken" else ""
                            textSize = 11f; setTextColor(0xFF9A9A9A.toInt()); setPadding(0, dp(4), 0, dp(2))
                        })
                    } else if (now != null) {
                        val frac = ((ref - now.start).toFloat() / (now.stop - now.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(0, dp(4), 0, dp(2))
                            addView(TextView(this@MainActivity).apply {
                                text = hm(now.start); textSize = 11f; setTextColor(0xFF9A9A9A.toInt())
                            })
                            addView(LinearLayout(this@MainActivity).apply {
                                orientation = LinearLayout.HORIZONTAL
                                background = GradientDrawable().apply { setColor(0xFF3A3A3A.toInt()); cornerRadius = dp(2).toFloat() }
                                layoutParams = LinearLayout.LayoutParams(0, dp(4), 1f).apply { marginStart = dp(6); marginEnd = dp(6) }
                                addView(View(this@MainActivity).apply {
                                    background = GradientDrawable().apply { setColor(0xFF18BCF2.toInt()); cornerRadius = dp(2).toFloat() }
                                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, frac + 0.0001f))
                                addView(View(this@MainActivity), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - frac + 0.0001f))
                            })
                            addView(TextView(this@MainActivity).apply {
                                text = hm(now.stop); textSize = 11f; setTextColor(0xFF9A9A9A.toInt())
                            })
                        })
                    }
                    if (next != null) addView(TextView(this@MainActivity).apply {
                        text = "${hm(next.start)}  ${next.title}"
                        textSize = 12f
                        setTextColor(0xFFA8A8A8.toInt())
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                })
                onBoxBadge(ch.num)?.let { b -> row.addView(b) }
                into.addView(row)
            }
            for (grp in TV_GROUPS) rows(grp.channels, tvGroup(list, grp.title, grp.channels.size, grp.open))
            status.text = if (TvGuide.data.isEmpty()) status.text
                else if (shift > 0 && at == null) "Wat er hierna komt · tik = zender live · logo = dagoverzicht"
                else if (shift < 0 || at != null) "Wat er eerder liep · tik = terugkijken vanaf het begin · logo = dagoverzicht"
                else "Tik op een zender om over te schakelen · tik op het logo voor het dagoverzicht"
        }
        render()
        thread {
            TvGuide.histDir = filesDir
            val err = TvGuide.ensure(cacheDir, TV_CHANNELS.map { it.name })
            runOnUiThread {
                if (!dialog.isShowing) return@runOnUiThread
                if (err != null && TvGuide.data.isEmpty()) status.text = "Gids niet beschikbaar: $err"
                render()
            }
        }
        val sheetScroll = ScrollView(this).apply { addView(content) }
        dialog.setContentView(SwipeSheet(this, sheetScroll, noIntercept = null, onUp = {}, onDown = { dialog.dismiss() },
            scroller = sheetScroll, canSwipeUp = false))
        dialog.window?.apply {
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt())
                cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f)
            })
            setGravity(Gravity.BOTTOM)
            setLayout(sheetWidth(), (resources.displayMetrics.heightPixels * 0.85).toInt())
        }
        dialog.show()
    }

    /** Klein tekst-icoon (✕) voor een ImageView. */
    private inner class TextDrawableX(val t: String) : android.graphics.drawable.Drawable() {
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF9A9A9A.toInt(); textSize = dp(18).toFloat(); textAlign = android.graphics.Paint.Align.CENTER
        }
        override fun draw(c: android.graphics.Canvas) {
            val b = bounds
            c.drawText(t, b.exactCenterX(), b.exactCenterY() - (p.descent() + p.ascent()) / 2, p)
        }
        override fun setAlpha(a: Int) { p.alpha = a }
        override fun setColorFilter(cf: android.graphics.ColorFilter?) { p.colorFilter = cf }
        @Deprecated("") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        override fun getIntrinsicWidth() = dp(20)
        override fun getIntrinsicHeight() = dp(20)
    }

    /** Zoeken in de gids (7 dagen terug t/m vooruit): zenders en programma's op titel. */
    private fun renderGuideSearch(q: String, list: LinearLayout, status: TextView, dialog: Dialog) {
        val needle = q.lowercase(NL)
        val now = System.currentTimeMillis()
        val dayFmt = java.text.SimpleDateFormat("EEE d MMM HH:mm", NL)
        val hmFmt = java.text.SimpleDateFormat("HH:mm", NL)
        fun header(t: String) = list.addView(TextView(this).apply {
            text = t.uppercase(NL); textSize = 12f; letterSpacing = 0.05f
            setTextColor(0xFFAAAAAA.toInt()); setPadding(dp(4), dp(12), 0, dp(6))
        })
        fun row(ch: TvChannel, line1: String, line2: String, mark: String?, markColor: Int, onTap: () -> Unit) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(9), dp(10), dp(9))
                background = GradientDrawable().apply { setColor(0xFF262626.toInt()); cornerRadius = dp(12).toFloat() }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(6) }
                isClickable = true
                setOnClickListener { onTap() }
            }
            val num = TextView(this).apply {
                text = ch.num.toString(); textSize = 12f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER; setPadding(dp(6), dp(3), dp(6), dp(3))
                background = GradientDrawable().apply { setColor(ch.color); cornerRadius = dp(7).toFloat() }
            }
            r.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(10) }
                channelLogo(ch, dp(52), dp(26), View(this@MainActivity))?.let { addView(it) }
                addView(num)
            })
            r.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply {
                    text = line1; textSize = 15f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                })
                addView(TextView(this@MainActivity).apply { text = line2; textSize = 12f; setTextColor(0xFFA8A8A8.toInt()) })
            })
            if (mark != null) r.addView(TextView(this).apply {
                text = mark; textSize = 12f; setTextColor(markColor); setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(8), 0, 0, 0)
            })
            list.addView(r)
        }
        // Zenders op naam of nummer
        val chans = TV_CHANNELS.filter { it.name.lowercase(NL).contains(needle) || it.num.toString() == q }.take(6)
        if (chans.isNotEmpty()) {
            header("Zenders")
            chans.forEach { ch ->
                val (n, _) = TvGuide.nowNext(ch.name)
                row(ch, ch.name, n?.let { "Nu: ${it.title}" } ?: "Kanaal ${ch.num}", null, 0) {
                    dialog.dismiss(); tuneChannel(ch.num, ch.name)
                }
            }
        }
        // Programma's
        class Hit(val ch: TvChannel, val p: TvGuide.Prog)
        val hits = ArrayList<Hit>()
        val seen = HashSet<String>()
        for (ch in TV_CHANNELS) {
            if (!seen.add(ch.name)) continue
            TvGuide.data[ch.name]?.forEach { p -> if (p.title.lowercase(NL).contains(needle)) hits.add(Hit(ch, p)) }
        }
        val live = hits.filter { it.p.start <= now && it.p.stop > now }.sortedBy { it.ch.num }
        val later = hits.filter { it.p.start > now }.sortedBy { it.p.start }.take(40)
        val past = hits.filter { it.p.stop <= now }.sortedByDescending { it.p.start }.take(40)
        if (live.isNotEmpty()) {
            header("Nu bezig")
            live.forEach { h -> row(h.ch, h.p.title, "${h.ch.name} · tot ${hmFmt.format(java.util.Date(h.p.stop))}", "● live", 0xFF18BCF2.toInt()) {
                dialog.dismiss(); tuneChannel(h.ch.num, h.ch.name)
            } }
        }
        if (later.isNotEmpty()) {
            header("Straks")
            later.forEach { h -> row(h.ch, h.p.title, "${dayFmt.format(java.util.Date(h.p.start))} · ${h.ch.name}", null, 0) {
                showChannelDaySheet(h.ch, h.p.start)
            } }
        }
        if (past.isNotEmpty()) {
            header("Terugkijken")
            past.forEach { h -> row(h.ch, h.p.title, "${dayFmt.format(java.util.Date(h.p.start))} · ${h.ch.name}", "↺", 0xFFFFC966.toInt()) {
                dialog.dismiss(); tuneChannel(h.ch.num, h.ch.name, h.p.start)
            } }
        }
        status.text = if (chans.isEmpty() && hits.isEmpty()) "Niets gevonden voor \"$q\""
            else "${hits.size} programma's gevonden · tik ↺ = terugkijken, straks = dagoverzicht"
    }

    /** Dagoverzicht van één zender: 7 dagen terug t/m morgen, met beschrijving. Tik = overschakelen. */
    private fun showChannelDaySheet(ch: TvChannel, around: Long) {
        val dialog = sheet()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(18))
        }
        content.addView(View(this).apply {
            background = GradientDrawable().apply { setColor(0xFF555555.toInt()); cornerRadius = dp(2).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12) }
        })
        val title = TextView(this).apply {
            text = "${ch.num}  ${ch.name}"
            textSize = 19f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(8), 0, 0, 0)
        }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            channelLogo(ch, dp(64), dp(32), View(this@MainActivity))?.let { addView(it) }
            addView(title)
        })
        val dayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(8)) }
        content.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(dayRow)
        })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)
        val sheetScroll = ScrollView(this).apply { addView(content) }
        val hmFmt = java.text.SimpleDateFormat("HH:mm", NL)
        val dayFmt = java.text.SimpleDateFormat("EEE d", NL)
        fun dayStart(back: Int) = java.util.Calendar.getInstance().apply {
            add(java.util.Calendar.DAY_OF_YEAR, -back)
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val chips = ArrayList<TextView>()
        fun showDay(back: Int, focus: Long?) {
            chips.forEachIndexed { i, c ->
                c.background = GradientDrawable().apply {
                    setColor(if (7 - i == back) 0xFF18BCF2.toInt() else 0xFF2A2A2A.toInt()); cornerRadius = dp(14).toFloat()
                }
                c.setTextColor(if (7 - i == back) 0xFF0B2430.toInt() else Color.WHITE)
            }
            list.removeAllViews()
            val from = dayStart(back)
            val progs = TvGuide.range(ch.name, from, from + 24 * 3_600_000L)
            val now = System.currentTimeMillis()
            if (progs.isEmpty()) list.addView(TextView(this).apply {
                text = if (back > 0) "Geen gidsgegevens voor deze dag. De app bewaart de gids vanaf nu zelf, dus dit vult zich de komende dagen."
                    else "Geen gidsgegevens voor deze zender."
                textSize = 14f
                setTextColor(0xFFAAAAAA.toInt())
                setPadding(dp(4), dp(10), dp(4), dp(10))
            })
            var focusView: View? = null
            for (p in progs) {
                val live = p.start <= now && p.stop > now
                val past = p.stop <= now
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    background = GradientDrawable().apply {
                        setColor(if (live) 0xFF13303A.toInt() else 0xFF262626.toInt()); cornerRadius = dp(12).toFloat()
                        if (live) setStroke(dp(1), 0xFF18BCF2.toInt())
                    }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { bottomMargin = dp(6) }
                    isClickable = true
                    setOnClickListener {
                        dialog.dismiss()
                        when {
                            p.start > System.currentTimeMillis() -> tuneChannel(ch.num, ch.name)
                            else -> tuneChannel(ch.num, ch.name, p.start)
                        }
                    }
                }
                row.addView(TextView(this).apply {
                    text = hmFmt.format(java.util.Date(p.start))
                    textSize = 14f
                    setTextColor(if (live) 0xFF18BCF2.toInt() else 0xFFCFCFCF.toInt())
                    setTypeface(typeface, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(dp(54), ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                row.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(this@MainActivity).apply {
                        text = (if (past) "↺ " else if (live) "● " else "") + p.title
                        textSize = 15f
                        setTextColor(if (past) 0xFFD8D8D8.toInt() else Color.WHITE)
                        setTypeface(typeface, Typeface.BOLD)
                    })
                    p.desc?.let { d ->
                        addView(TextView(this@MainActivity).apply {
                            text = d
                            textSize = 12f
                            setTextColor(0xFF9A9A9A.toInt())
                            maxLines = 2
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setPadding(0, dp(2), 0, 0)
                            var open = false
                            isClickable = true
                            setOnClickListener { open = !open; maxLines = if (open) 50 else 2 }
                        })
                    }
                })
                list.addView(row)
                if (focus != null && p.start <= focus && p.stop > focus) focusView = row
            }
            val fv = focusView
            sheetScroll.post { sheetScroll.scrollTo(0, if (fv != null) (fv.top + list.top - dp(80)).coerceAtLeast(0) else 0) }
        }
        val todayStart = dayStart(0)
        val aroundBack = if (around >= todayStart) 0 else (((todayStart - around) / (24 * 3_600_000L)) + 1).toInt().coerceIn(0, 7)
        for (back in 7 downTo -1) {
            val c = TextView(this).apply {
                text = when (back) { 0 -> "Vandaag"; 1 -> "Gisteren"; -1 -> "Morgen"; else -> dayFmt.format(java.util.Date(dayStart(back))) }
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginEnd = dp(6) }
                isClickable = true
                setOnClickListener { showDay(back, null) }
            }
            chips.add(c); dayRow.addView(c)
        }
        showDay(aroundBack, around)
        (dayRow.parent as? android.widget.HorizontalScrollView)?.post {
            (dayRow.parent as android.widget.HorizontalScrollView).scrollTo(chips[7 - aroundBack].left - dp(60), 0)
        }
        dialog.setContentView(SwipeSheet(this, sheetScroll, noIntercept = null, onUp = {}, onDown = { dialog.dismiss() },
            scroller = sheetScroll, canSwipeUp = false))
        dialog.window?.apply {
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt())
                cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f)
            })
            setGravity(Gravity.BOTTOM)
            setLayout(sheetWidth(), (resources.displayMetrics.heightPixels * 0.85).toInt())
        }
        dialog.show()
    }

    private fun showChannelSheet() {
        val dialog = sheet()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(18))
        }
        content.addView(View(this).apply {
            background = GradientDrawable().apply { setColor(0xFF555555.toInt()); cornerRadius = dp(2).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12)
            }
        })
        content.addView(TextView(this).apply {
            text = "Zender kiezen"
            textSize = 19f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        })
        content.addView(boxChip { dialog.dismiss(); showChannelSheet() })

        fun section(title: String) = TextView(this).apply {
            text = title.uppercase(NL)
            textSize = 12f
            letterSpacing = 0.05f
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(0, dp(14), 0, dp(8))
        }

        fun grid(list: List<TvChannel>, into: LinearLayout) {
            list.chunked(3).forEach { rowList ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }
                for (i in 0 until 3) {
                    val ch = rowList.getOrNull(i)
                    val cell = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(8), dp(9), dp(6), dp(9))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                            .apply { if (i > 0) marginStart = dp(8) }
                    }
                    if (ch != null) {
                        cell.background = GradientDrawable().apply {
                            setColor(0xFF2A2A2A.toInt())
                            cornerRadius = dp(12).toFloat()
                            TV_BOXES.firstOrNull { lastChannelNum(it.first) == ch.num }?.let { setStroke(dp(2), it.third) }
                        }
                        cell.addView(TextView(this).apply {
                            text = ch.num.toString()
                            textSize = 12f
                            setTextColor(Color.WHITE)
                            setTypeface(typeface, Typeface.BOLD)
                            gravity = Gravity.CENTER
                            minWidth = dp(28)
                            setPadding(dp(4), dp(3), dp(4), dp(3))
                            background = GradientDrawable().apply { setColor(ch.color); cornerRadius = dp(7).toFloat() }
                        })
                        val nameView = TextView(this).apply {
                            text = ch.name
                            textSize = 13f
                            setTextColor(Color.WHITE)
                            setTypeface(typeface, Typeface.BOLD)
                            maxLines = 2
                            setPadding(dp(7), 0, 0, 0)
                        }
                        channelLogo(ch, 0, dp(28), nameView)?.let {
                            it.layoutParams = LinearLayout.LayoutParams(0, dp(28), 1f).apply { marginStart = dp(6) }
                            cell.addView(it)
                        }
                        cell.addView(nameView)
                        cell.isClickable = true
                        cell.setOnClickListener { dialog.dismiss(); tuneChannel(ch.num, ch.name) }
                    }
                    row.addView(cell)
                }
                into.addView(row)
            }
        }

        for (grp in TV_GROUPS) grid(grp.channels, tvGroup(content, grp.title, grp.channels.size, grp.open))

        // Onderaan: aanzetten, zappen, nummer intikken
        val keys = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        fun key(label: String, action: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(11), dp(4), dp(11))
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(12).toFloat() }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { if (keys.childCount > 0) marginStart = dp(8) }
            setOnClickListener { action() }
        }
        keys.addView(key("Aan") { dialog.dismiss(); watchTv() })
        keys.addView(key("▲ CH+") { sendTvKeys(listOf("CHANNEL_UP"), "Volgende zender") })
        keys.addView(key("▼ CH−") { sendTvKeys(listOf("CHANNEL_DOWN"), "Vorige zender") })
        keys.addView(key("⌨ Nummer") { dialog.dismiss(); askChannelNumber() })
        content.addView(keys)

        val sheetScroll = ScrollView(this).apply { addView(content) }
        dialog.setContentView(SwipeSheet(this, sheetScroll, noIntercept = null, onUp = {}, onDown = { dialog.dismiss() },
            scroller = sheetScroll, canSwipeUp = false))
        dialog.window?.apply {
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt())
                cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f)
            })
            setGravity(Gravity.BOTTOM)
            setLayout(sheetWidth(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    /** Afstandsbediening voor de GoogleTV-box of de TV+-box (via remote.send_command). */
    /** Bediening voor een mediaspeler in HA (Chromecast Audio, PiCore, Spotify…): voortgang, spoelen, vorige/volgende. */
    private fun showMediaSheet(entity: String, label: String) {
        val dialog = sheet()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(22))
        }
        content.addView(View(this).apply {
            background = GradientDrawable().apply { setColor(0xFF555555.toInt()); cornerRadius = dp(2).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12)
            }
        })
        content.addView(TextView(this).apply {
            text = label
            textSize = 19f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        })
        val art = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(12).toFloat() }
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(160), dp(160)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(12)
            }
        }
        content.addView(art)
        val title = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(12), 0, 0)
        }
        val artist = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFFB0B0B0.toInt())
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, 0, 0, dp(8))
        }
        content.addView(title)
        content.addView(artist)
        val lyricsBar = LyricsBar(this, 0xFF7CE3A0.toInt()) { showLyricsText(title.text.toString(), it) }
        content.addView(lyricsBar)
        val bar = SeekBar(this).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(0xFF1DB954.toInt())
            thumbTintList = ColorStateList.valueOf(0xFF1DB954.toInt())
        }
        val pos = TextView(this).apply { textSize = 12f; setTextColor(0xFF999999.toInt()) }
        val dur = TextView(this).apply { textSize = 12f; setTextColor(0xFF999999.toInt()); gravity = Gravity.END }
        val progBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(bar)
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(14), 0, dp(14), dp(8))
                addView(pos, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(dur, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
        content.addView(progBox)

        var curPos = 0.0
        var curDur = 0.0
        var playing = false
        var dragging = false
        var lastFetch = 0L
        var curAlbumName: String? = null
        var curArtistName: String? = null
        var albumTried = ""
        var lastArt: String? = null
        fun render() {
            if (curDur <= 0) { progBox.visibility = View.GONE; return }
            progBox.visibility = View.VISIBLE
            dur.text = fmtSec(curDur)
            if (!dragging) {
                bar.progress = (curPos.coerceIn(0.0, curDur) * 1000 / curDur).toInt()
                pos.text = fmtSec(curPos.coerceIn(0.0, curDur))
            }
        }
        fun call(service: String, extra: JSONObject.() -> Unit = {}) {
            thread {
                quietService("media_player/$service", JSONObject().put("entity_id", entity).apply(extra))
                spForceUntil = System.currentTimeMillis() + 8_000; spCache = null
                Thread.sleep(700)
                runOnUiThread { lastFetch = 0 }
            }
        }
        fun seekTo(sec: Double) {
            curPos = sec.coerceIn(0.0, curDur.takeIf { it > 0 } ?: sec)
            render()
            call("media_seek") { put("seek_position", curPos) }
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, v: Int, fromUser: Boolean) {
                if (fromUser) pos.text = fmtSec(curDur * v / 1000)
            }
            override fun onStartTrackingTouch(sb: SeekBar) { dragging = true }
            override fun onStopTrackingTouch(sb: SeekBar) { dragging = false; seekTo(curDur * sb.progress / 1000) }
        })

        fun ctl(label: String, size: Float = 24f, onTap: () -> Unit) = TextView(this).apply {
            text = label
            textSize = size
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(14).toFloat() }
            isClickable = true
            setOnClickListener { alpha = 0.5f; postDelayed({ alpha = 1f }, 150); onTap() }
            layoutParams = LinearLayout.LayoutParams(0, dp(58), 1f).apply { marginStart = dp(6); marginEnd = dp(6) }
        }
        val playBtn = ctl("⏯\uFE0E", 26f) {
            playing = !playing
            call("media_play_pause")
        }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
            addView(ctl("⏮\uFE0E") { call("media_previous_track") })
            addView(ctl("−15", 16f) { seekTo(curPos - 15) })
            addView(playBtn)
            addView(ctl("+30", 16f) { seekTo(curPos + 30) })
            addView(ctl("⏭\uFE0E") { call("media_next_track") })
        })

        // Wachtrij: omhoog vegen (of tikken) klapt hem uit, omlaag vegen klapt in / sluit
        val queueHint = TextView(this).apply {
            text = "▲  Wachtrij"
            textSize = 13f
            setTextColor(0xFF9A9A9A.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(4))
            isClickable = true
        }
        content.addView(queueHint)
        val queueList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val queueScroll = ScrollView(this).apply {
            addView(queueList)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320))
        }
        content.addView(queueScroll)
        fun queueRow(t: String, sub: String, img: String?, now: Boolean) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = GradientDrawable().apply {
                setColor(if (now) 0xFF1F3326.toInt() else 0xFF262626.toInt()); cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(5) }
            val iv = ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                background = GradientDrawable().apply { setColor(0xFF3A3A3A.toInt()); cornerRadius = dp(6).toFloat() }
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) }
            }
            img?.let { loadImage(iv, it) }
            addView(iv)
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply {
                    text = t
                    textSize = 14f
                    setTextColor(if (now) 0xFF7CE3A0.toInt() else Color.WHITE)
                    setTypeface(typeface, Typeface.BOLD)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                if (sub.isNotEmpty()) addView(TextView(this@MainActivity).apply {
                    text = sub
                    textSize = 12f
                    setTextColor(0xFFA0A0A0.toInt())
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            })
        }
        var queueOpen = false
        fun loadQueue() {
            // Map van Mijn muziek op deze speler: de hele map als wachtrij, tik = vanaf daar spelen
            val folder = maFolder
            if (folder != null && folder.first == entity) {
                queueList.removeAllViews()
                val cur = title.text.toString().lowercase(NL)
                folder.third.forEachIndexed { i, e ->
                    val stem = e.name.substringBeforeLast('.')
                    val now = cur.isNotEmpty() && (stem.lowercase(NL).contains(cur) || cur.contains(stem.lowercase(NL)))
                    queueList.addView(tagRow(e, i + 1, now, title.text.toString().ifEmpty { null }, false) {
                        playFolderOnMa(folder.third.drop(i), folder.first, folder.second)
                    })
                }
                return
            }
            // Spotify-album of -playlist via Music Assistant: de hele lijst ophalen bij Spotify
            val started = maStarted
            val startedOk = started != null && started.first == entity && started.third.uri.startsWith("spotify:")
            // Niet via de app gestart (of onbekend)? Album van het huidige nummer bij Spotify opzoeken
            val curAlbum = curAlbumName
            if (!startedOk && entity != SPOTIFY && curAlbum != null && spotify.isLoggedIn() && spotify.blockedFor() == 0L &&
                albumTried != "$entity|$curAlbum") {
                albumTried = "$entity|$curAlbum"
                val ar = curArtistName
                thread {
                    val uri = runCatching { spotify.findAlbumUri(curAlbum, ar) }.getOrNull()
                    if (uri != null) runOnUiThread {
                        // "guess": door de app geraden, wordt hieronder nog gecontroleerd
                        maStarted = Triple(entity, label, SpotifyApi.Item(curAlbum, "guess", uri, "album"))
                        if (queueOpen) loadQueue()
                    }
                }
            }
            if (started != null && started.first == entity && started.third.uri.startsWith("spotify:") &&
                (started.third.uri.contains(":album:") || started.third.uri.contains(":playlist:"))) {
                queueList.removeAllViews()
                queueList.addView(TextView(this).apply { text = "Laden…"; setTextColor(0xFF9A9A9A.toInt()); setPadding(dp(4), dp(8), 0, dp(8)) })
                thread {
                    val r = runCatching { spotify.contextTracks(started.third.uri) }
                    // Geraden album controleren: klopt het volgende nummer van Music Assistant met het album?
                    // Zo niet (bijv. een playlist of jaaroverzicht), dan is het geen album en tonen we alleen "volgende".
                    if (started.third.sub == "guess") {
                        val tracks = r.getOrNull().orEmpty()
                        fun norm(x: String) = x.lowercase(NL).replace(Regex("\\s+-\\s+.*$"), "").replace(Regex("[^a-z0-9]"), "")
                        val cur = norm(title.text.toString())
                        val idx = tracks.indexOfFirst { norm(it.name) == cur }
                        val maNext = runCatching {
                            val resp = JSONObject(haRequest("POST", "/api/services/music_assistant/get_queue?return_response",
                                JSONObject().put("entity_id", entity).toString()))
                            val n = resp.optJSONObject("service_response")?.optJSONObject(entity)?.optJSONObject("next_item")
                            n?.optJSONObject("media_item")?.optString("name")?.ifEmpty { null } ?: n?.optString("name")
                        }.getOrNull()
                        val albumNext = tracks.getOrNull(idx + 1)?.name
                        val fits = idx >= 0 && (maNext == null || albumNext == null || norm(maNext) == norm(albumNext))
                        if (!fits) {
                            runOnUiThread {
                                maStarted = null
                                if (queueOpen) loadQueue()
                            }
                            return@thread
                        }
                    }
                    runOnUiThread {
                        queueList.removeAllViews()
                        val tracks = r.getOrNull()
                        if (tracks.isNullOrEmpty()) {
                            queueList.addView(TextView(this).apply {
                                text = r.exceptionOrNull()?.message?.let { "Wachtrij niet beschikbaar ($it)" } ?: "Geen nummers gevonden"
                                setTextColor(0xFF9A9A9A.toInt()); setPadding(dp(4), dp(8), 0, dp(8))
                            })
                            return@runOnUiThread
                        }
                        queueList.addView(TextView(this).apply {
                            text = started.third.name.uppercase(NL)
                            textSize = 12f
                            setTextColor(0xFF1DB954.toInt())
                            setTypeface(typeface, Typeface.BOLD)
                            setPadding(dp(2), dp(4), 0, dp(6))
                        })
                        val cur = title.text.toString()
                        tracks.forEachIndexed { i, t ->
                            val now = t.name.equals(cur, true)
                            val v = queueRow("${i + 1}.  ${t.name}", t.artists, t.image, now)
                            v.isClickable = true
                            v.setOnClickListener {
                                // Vanaf dit nummer verder spelen (rest van het album/de playlist erachter)
                                thread {
                                    quietService("music_assistant/play_media", JSONObject().put("entity_id", entity)
                                        .put("media_id", JSONArray(tracks.drop(i).map { it.uri }))
                                        .put("media_type", "track").put("enqueue", "replace"))
                                }
                            }
                            queueList.addView(v)
                        }
                    }
                }
                return
            }
            queueList.removeAllViews()
            queueList.addView(TextView(this).apply { text = "Laden…"; setTextColor(0xFF9A9A9A.toInt()); setPadding(dp(4), dp(8), 0, dp(8)) })
            thread {
                // Spotify: volledige wachtrij via de Web API; Music Assistant: huidig en volgend nummer
                val r: Result<List<Triple<String, String, String?>>> = runCatching {
                    if (entity == SPOTIFY) spotify.queue()
                    else {
                        val resp = JSONObject(haRequest("POST", "/api/services/music_assistant/get_queue?return_response",
                            JSONObject().put("entity_id", entity).toString()))
                        val q = resp.optJSONObject("service_response")?.optJSONObject(entity) ?: JSONObject()
                        fun item(o: JSONObject?): Triple<String, String, String?>? {
                            if (o == null) return null
                            val mi = o.optJSONObject("media_item")
                            val name = mi?.optString("name")?.ifEmpty { null } ?: o.optString("name")
                            val artists = mi?.optJSONArray("artists")?.let { a ->
                                (0 until a.length()).joinToString(", ") { a.optJSONObject(it)?.optString("name").orEmpty() }
                            }.orEmpty()
                            val image = mi?.optString("image")?.takeIf { it.startsWith("http") }
                                ?: o.optString("image").takeIf { it.startsWith("http") }
                            return Triple(name, artists, image)
                        }
                        listOfNotNull(item(q.optJSONObject("next_item"))).ifEmpty { throw IOException("Geen volgend nummer bekend") }
                    }
                }
                runOnUiThread {
                    queueList.removeAllViews()
                    val items = r.getOrNull()
                    if (items.isNullOrEmpty()) {
                        queueList.addView(TextView(this).apply {
                            text = r.exceptionOrNull()?.message?.let { "Wachtrij niet beschikbaar ($it)" } ?: "De wachtrij is leeg"
                            setTextColor(0xFF9A9A9A.toInt()); setPadding(dp(4), dp(8), 0, dp(8))
                        })
                        return@runOnUiThread
                    }
                    queueList.addView(TextView(this).apply {
                        text = if (entity == SPOTIFY) "HIERNA" else "VOLGENDE"
                        textSize = 12f
                        setTextColor(0xFF1DB954.toInt())
                        setTypeface(typeface, Typeface.BOLD)
                        setPadding(dp(2), dp(4), 0, dp(6))
                    })
                    items.forEachIndexed { i, (t, a, img) ->
                        val v = queueRow(t, a, img, false)
                        v.isClickable = true
                        v.setOnClickListener {
                            // Direct naar dit nummer: net als in de Spotify-app vervallen de nummers ervoor
                            Toast.makeText(this, "▶ $t", Toast.LENGTH_SHORT).show()
                            thread {
                                val ok = runCatching {
                                    if (entity == SPOTIFY && spotify.isLoggedIn()) {
                                        repeat(i + 1) { k -> spotify.next(); if (k < i) Thread.sleep(250) }
                                    } else repeat(i + 1) { k ->
                                        quietService("media_player/media_next_track", JSONObject().put("entity_id", entity))
                                        if (k < i) Thread.sleep(400)
                                    }
                                }
                                spForceUntil = System.currentTimeMillis() + 8_000; spCache = null
                                Thread.sleep(1_200)
                                runOnUiThread {
                                    lastFetch = 0
                                    if (ok.isFailure) Toast.makeText(this, "Overslaan mislukt: ${ok.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                                    if (queueOpen) loadQueue()
                                }
                            }
                        }
                        queueList.addView(v)
                    }
                }
            }
        }
        fun setQueue(open: Boolean) {
            queueOpen = open
            queueScroll.visibility = if (open) View.VISIBLE else View.GONE
            art.visibility = if (open || lastArt == null) View.GONE else View.VISIBLE
            queueHint.text = if (open) "▼  Wachtrij inklappen" else "▲  Wachtrij"
            if (open) loadQueue()
        }
        queueHint.setOnClickListener { setQueue(!queueOpen) }

        val ticker = object : Runnable {
            override fun run() {
                if (playing && !dragging) curPos += 1.0
                lyricsBar.update(curPos)
                render()
                playBtn.text = if (playing) "❚❚" else "▶\uFE0E"
                val now = System.currentTimeMillis()
                if (now - lastFetch > 4_000) {
                    lastFetch = now
                    thread {
                        val st = playerState(entity) ?: return@thread
                        val a = st.optJSONObject("attributes") ?: JSONObject()
                        var p = a.optDouble("media_position", 0.0)
                        val isPl = st.optString("state") == "playing"
                        if (isPl) runCatching {
                            p += (System.currentTimeMillis() - OffsetDateTime.parse(a.optString("media_position_updated_at"))
                                .toInstant().toEpochMilli()) / 1000.0
                        }
                        val pic = attr(st, "entity_picture")?.let { if (it.startsWith("http")) it else haBase() + it }
                        runOnUiThread {
                            if (!dialog.isShowing) return@runOnUiThread
                            val newTitle = attr(st, "media_title") ?: "Niets aan het spelen"
                            val changed = newTitle != title.text.toString()
                            title.text = newTitle
                            // Ander nummer terwijl de wachtrij open staat: wachtrij opnieuw laden
                            curAlbumName = attr(st, "media_album_name")
                            curArtistName = attr(st, "media_artist")
                            if (changed && queueOpen) loadQueue()
                            // Eigen map van de netwerkmap op deze speler: songtekst van het bestand zelf (.lrc/tags), anders online
                            val mf = maFolder
                            val ttl = attr(st, "media_title")?.lowercase(NL)
                            val smbEntry = if (mf != null && mf.first == entity && !ttl.isNullOrEmpty()) mf.third.firstOrNull { en ->
                                val stem = en.name.substringBeforeLast('.').lowercase(NL)
                                stem.contains(ttl) || (tagCache[en.path]?.title?.lowercase(NL) == ttl)
                            } else null
                            val mDur = a.optDouble("media_duration", 0.0).takeIf { !it.isNaN() && it > 0 }
                            if (smbEntry != null) {
                                val ha = attr(st, "media_artist"); val ht = attr(st, "media_title"); val hal = attr(st, "media_album_name")
                                lyricsBar.loadWith("smb:" + smbEntry.path) { smbLyrics(smbEntry, mDur, ha, ht, hal) }
                            }
                            else lyricsBar.load(attr(st, "media_artist"), attr(st, "media_title"), attr(st, "media_album_name"), mDur)
                            artist.text = joinNonEmpty(attr(st, "media_artist"), attr(st, "media_album_name"))
                            playing = isPl
                            curDur = a.optDouble("media_duration", 0.0).takeIf { !it.isNaN() } ?: 0.0
                            if (!dragging) curPos = if (p.isNaN()) 0.0 else p
                            val tKey = "cover:" + title.text
                            val ar = attr(st, "media_artist"); val al = attr(st, "media_album_name"); val ti = attr(st, "media_title")
                            fun lookup() {
                                lastArt = tKey
                                thread {
                                    val bmp = coverForPlaying(entity, ar, al, ti)
                                    runOnUiThread {
                                        if (bmp != null && lastArt == tKey) {
                                            art.tag = null
                                            art.setImageBitmap(bmp)
                                            if (!queueOpen) art.visibility = View.VISIBLE
                                        }
                                    }
                                }
                            }
                            if (pic != null && pic != lastArt && lastArt != tKey) {
                                lastArt = pic
                                if (!queueOpen) art.visibility = View.VISIBLE
                                // Plaatje van de speler laadt niet (bijv. geen hoes in het bestand): zelf zoeken
                                loadImage(art, pic) { lookup() }
                            }
                            // Geen plaatje van de speler: zelf zoeken (map of online), één keer per nummer
                            if (pic == null && lastArt != tKey && title.text.isNotEmpty()) {
                                lastArt = tKey
                                thread {
                                    val bmp = coverForPlaying(entity, ar, al, ti)
                                    runOnUiThread {
                                        if (bmp != null && lastArt == tKey) {
                                            art.setImageBitmap(bmp)
                                            if (!queueOpen) art.visibility = View.VISIBLE
                                        }
                                    }
                                }
                            }
                            render()
                        }
                    }
                }
                handler.postDelayed(this, 1_000)
            }
        }
        dialog.setContentView(SwipeSheet(this, content, noIntercept = null,
            onUp = { if (!queueOpen) setQueue(true) },
            onDown = { if (queueOpen) setQueue(false) else dialog.dismiss() }))
        dialog.setOnKeyListener { _, _, event ->
            if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                dispatchKeyEvent(event)
            } else false
        }
        dialog.window?.apply {
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt())
                cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f)
            })
            setGravity(Gravity.BOTTOM)
            setLayout(sheetWidth(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.setOnDismissListener { handler.removeCallbacks(ticker) }
        dialog.show()
        handler.post(ticker)
    }

    private fun showRemoteSheet(remote: String, kpn: Boolean) {
        val dialog = sheet()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(22))
        }
        content.addView(View(this).apply {
            background = GradientDrawable().apply { setColor(0xFF555555.toInt()); cornerRadius = dp(2).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12)
            }
        })
        if (kpn) {
            tvBox = remote
            // Wissel tussen de TV+-ontvangers: elke kamer zijn eigen kleur, met wat er nu op staat
            content.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(4), dp(4), dp(4), dp(4))
                background = GradientDrawable().apply { setColor(0xFF121212.toInt()); cornerRadius = dp(14).toFloat() }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(12) }
                TV_BOXES.forEach { (r, name, color) ->
                    val on = r == remote
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(0, dp(7), 0, dp(7))
                        background = GradientDrawable().apply { setColor(if (on) color else Color.TRANSPARENT); cornerRadius = dp(11).toFloat() }
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        addView(TextView(this@MainActivity).apply {
                            text = name; textSize = 15f; setTypeface(typeface, Typeface.BOLD)
                            setTextColor(if (on) 0xFF111111.toInt() else Color.WHITE)
                        })
                        addView(TextView(this@MainActivity).apply {
                            text = lastChannelOf(r)?.let { c -> c.name + (TvGuide.nowNext(c.name).first?.let { " · ${it.title}" } ?: "") } ?: "TV+"
                            textSize = 11f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                            setTextColor(if (on) 0xFF222222.toInt() else 0xFFB0B0B0.toInt())
                            setPadding(dp(6), 0, dp(6), 0)
                        })
                        if (!on) {
                            isClickable = true
                            setOnClickListener { dialog.dismiss(); showRemoteSheet(r, true) }
                        }
                    })
                }
            })
        } else content.addView(TextView(this).apply {
            text = if (remote == TVPLUS_REMOTE) "TV+ woonkamer · Kodi" else "GoogleTV Box"
            textSize = 19f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, dp(12))
        })

        fun send(key: String) = sendRemoteKey(remote, key)

        fun btn(label: String, key: String?, color: Int = 0xFF2A2A2A.toInt(), round: Boolean = false, size: Float = 16f) =
            TextView(this).apply {
                text = label
                textSize = size
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                if (key != null) {
                    background = GradientDrawable().apply {
                        setColor(color)
                        if (round) shape = GradientDrawable.OVAL else cornerRadius = dp(14).toFloat()
                    }
                    isClickable = true
                    setOnClickListener {
                        alpha = 0.5f
                        postDelayed({ alpha = 1f }, 150)
                        send(key)
                    }
                }
            }

        fun row(vararg views: View, height: Int = 52) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(height))
                .apply { bottomMargin = dp(10) }
            views.forEachIndexed { i, v ->
                v.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    .apply { if (i > 0) marginStart = dp(10) }
                addView(v)
            }
        }

        // Bovenste rij: terug, home, en bij KPN de gids (anders menu)
        content.addView(row(
            btn("↩ Terug", "BACK"),
            btn("⌂ Home", "HOME"),
            // Gids-toets van de box springt naar het beginscherm; daarom de gids in de app openen
            if (kpn) btn("Gids", null).apply {
                background = GradientDrawable().apply { setColor(0xFF1565C0.toInt()); cornerRadius = dp(14).toFloat() }
                isClickable = true
                setOnClickListener { dialog.dismiss(); showGuideSheet() }
            }
            else btn("⌨ Typen", null).apply {
                background = GradientDrawable().apply { setColor(0xFF1565C0.toInt()); cornerRadius = dp(14).toFloat() }
                isClickable = true
                setOnClickListener { typeOnTv(remote) }
            },
            // Standby: het Android TV-apparaat (TV+-ontvanger of GoogleTV-box) uit via de integratie.
            // Echt aan/uit-icoon (het ⏻-teken staat niet in elk lettertype)
            ImageView(this).apply {
                setImageResource(R.drawable.ic_power)
                setColorFilter(0xFFFF8A80.toInt())
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(12), dp(12), dp(12), dp(12))
                contentDescription = "Standby"
                background = GradientDrawable().apply { setColor(0xFF5A1E1E.toInt()); cornerRadius = dp(14).toFloat() }
                isClickable = true
                setOnClickListener {
                    alpha = 0.5f; postDelayed({ alpha = 1f }, 150)
                    thread { quietService("remote/turn_off", JSONObject().put("entity_id", remote)) }
                    Toast.makeText(this@MainActivity, "Standby", Toast.LENGTH_SHORT).show()
                }
            },
        ))
        // Pijltjes met OK in het midden
        val dark = 0xFF333333.toInt()
        content.addView(row(btn("", null), btn("▲", "DPAD_UP", dark, size = 22f), btn("", null), height = 64))
        content.addView(row(
            btn("◀", "DPAD_LEFT", dark, size = 22f),
            btn("OK", "DPAD_CENTER", 0xFF18BCF2.toInt(), round = true, size = 18f),
            btn("▶", "DPAD_RIGHT", dark, size = 22f),
            height = 64,
        ))
        content.addView(row(btn("", null), btn("▼", "DPAD_DOWN", dark, size = 22f), btn("", null), height = 64))
        // Afspelen. \uFE0E = gewoon symbool, geen (gele) emoji.
        // Vorige/volgende/pauze: speelt Music Assistant op deze box, dan via MA (de box kent de wachtrij niet)
        fun mediaBtn(label: String, service: String, key: String) = btn(label, null).apply {
            background = GradientDrawable().apply { setColor(0xFF2A2A2A.toInt()); cornerRadius = dp(14).toFloat() }
            isClickable = true
            setOnClickListener {
                alpha = 0.5f
                postDelayed({ alpha = 1f }, 150)
                thread {
                    val ma = maPlayerOnBox(remote)
                    if (ma != null) quietService("media_player/$service", JSONObject().put("entity_id", ma))
                    else runOnUiThread { send(key) }
                }
            }
        }
        content.addView(row(
            mediaBtn("⏮\uFE0E", "media_previous_track", "MEDIA_PREVIOUS"),
            btn("⏪\uFE0E", "MEDIA_REWIND"),
            mediaBtn("⏯\uFE0E", "media_play_pause", "MEDIA_PLAY_PAUSE"),
            btn("⏩\uFE0E", "MEDIA_FAST_FORWARD"),
            mediaBtn("⏭\uFE0E", "media_next_track", "MEDIA_NEXT"),
        ))
        if (kpn) {
            // Gekleurde knoppen (rood, groen, geel, blauw)
            content.addView(row(
                btn("", "PROG_RED", 0xFFD32F2F.toInt()),
                btn("", "PROG_GREEN", 0xFF388E3C.toInt()),
                btn("", "PROG_YELLOW", 0xFFFBC02D.toInt()),
                btn("", "PROG_BLUE", 0xFF1976D2.toInt()),
                height = 40,
            ))
            // Spoelen bij terugkijken zoals op de KPN-afstandsbediening: tijd intoetsen (mmss, 600 = 6 min)
            // en dan ⏪/⏩. Meerdere tikken tellen op (2× "3 min" = 6 min); verstuurd na een korte pauze.
            val jumpPending = intArrayOf(0, 0)   // minuten terug, vooruit
            var jumpStatus: TextView? = null
            val jumpSend = arrayOfNulls<Runnable>(2)
            fun jumpBtn(minutes: Int, forward: Boolean) = btn((if (forward) "+" else "−") + "$minutes min", null, size = 15f).apply {
                background = GradientDrawable().apply {
                    setColor(if (forward) 0xFF1E4D3A.toInt() else 0xFF33414A.toInt()); cornerRadius = dp(12).toFloat()
                }
                isClickable = true
                val d = if (forward) 1 else 0
                setOnClickListener {
                    alpha = 0.5f; postDelayed({ alpha = 1f }, 200)
                    jumpPending[d] += minutes
                    jumpStatus?.text = (if (forward) "⏩ vooruit " else "⏪ terug ") + "${jumpPending[d]} min…"
                    jumpStatus?.setTextColor(if (forward) 0xFF7CE3A0.toInt() else 0xFFB0C4CE.toInt())
                    jumpSend[d]?.let { handler.removeCallbacks(it) }
                    val r = Runnable {
                        val total = jumpPending[d]
                        jumpPending[d] = 0
                        if (total <= 0) return@Runnable
                        val digits = "${total}00".map { it.toString() }
                        val keys = JSONArray(digits).put(if (forward) "MEDIA_FAST_FORWARD" else "MEDIA_REWIND")
                        jumpStatus?.text = (if (forward) "⏩ " else "⏪ ") + "$total min verstuurd"
                        jumpStatus?.postDelayed({ jumpStatus?.text = "Tik vaker om op te tellen"; jumpStatus?.setTextColor(0xFF9FB7C2.toInt()) }, 3_000)
                        thread {
                            quietService("remote/send_command", JSONObject().put("entity_id", remote)
                                .put("command", keys).put("delay_secs", 0.3))
                        }
                    }
                    jumpSend[d] = r
                    handler.postDelayed(r, 1_200)
                }
            }
            // Blok "Spoelen bij terugkijken": per richting een rij met label en drie knoppen
            val jumpInfo = TextView(this).apply {
                textSize = 12f
                setTextColor(0xFF9FB7C2.toInt())
                text = "Tik vaker om op te tellen"
            }
            jumpStatus = jumpInfo
            fun jumpRow(label: String, forward: Boolean) = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(8) }
                addView(TextView(this@MainActivity).apply {
                    text = label
                    textSize = 14f
                    setTextColor(Color.WHITE)
                    setTypeface(typeface, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(dp(78), ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                listOf(1, 3, 10).forEachIndexed { k, m ->
                    addView(jumpBtn(m, forward).apply {
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                            .apply { if (k > 0) marginStart = dp(8) }
                    })
                }
            }
            content.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(14))
                background = GradientDrawable().apply { setColor(0xFF1B262C.toInt()); cornerRadius = dp(16).toFloat() }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(this@MainActivity).apply {
                        text = "Spoelen bij terugkijken"
                        textSize = 15f
                        setTextColor(Color.WHITE)
                        setTypeface(typeface, Typeface.BOLD)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    addView(jumpInfo)
                })
                addView(jumpRow("⏪  Terug", false))
                addView(jumpRow("⏩  Vooruit", true))
            })
            content.addView(row(
                btn("▼ CH−", "CHANNEL_DOWN"),
                btn("▲ CH+", "CHANNEL_UP"),
            ))
        }
        // Voortgang van wat er speelt (Kodi, Music Assistant of de box zelf); verslepen = spoelen
        val progTitle = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFCCCCCC.toInt())
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        val progBar = SeekBar(this).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(0xFF18BCF2.toInt())
            thumbTintList = ColorStateList.valueOf(0xFF18BCF2.toInt())
        }
        val progPos = TextView(this).apply { textSize = 12f; setTextColor(0xFF999999.toInt()) }
        val progDur = TextView(this).apply { textSize = 12f; setTextColor(0xFF999999.toInt()); gravity = Gravity.END }
        val progBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(progTitle)
            addView(progBar)
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(14), 0, dp(14), 0)
                addView(progPos, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(progDur, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
        content.addView(progBox)
        // Wat er nu speelt: (bron, positie, duur, speelt, titel); bron = "kodi:<id>" of een HA-entiteit
        class Prog(val src: String, var pos: Double, val dur: Double, val playing: Boolean, val title: String)
        var prog: Prog? = null
        var dragging = false
        var lastFetch = 0L
        fun render() {
            val p = prog
            if (p == null || p.dur <= 0) { progBox.visibility = View.GONE; return }
            progBox.visibility = View.VISIBLE
            progTitle.text = p.title
            progDur.text = fmtSec(p.dur)
            if (!dragging) {
                progBar.progress = (p.pos.coerceIn(0.0, p.dur) * 1000 / p.dur).toInt()
                progPos.text = fmtSec(p.pos.coerceIn(0.0, p.dur))
            }
        }
        progBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, v: Int, fromUser: Boolean) {
                val p = prog ?: return
                if (fromUser) progPos.text = fmtSec(p.dur * v / 1000)
            }
            override fun onStartTrackingTouch(sb: SeekBar) { dragging = true }
            override fun onStopTrackingTouch(sb: SeekBar) {
                val p = prog ?: run { dragging = false; return }
                val frac = sb.progress / 1000.0
                p.pos = p.dur * frac
                thread {
                    runCatching {
                        if (p.src.startsWith("kodi:")) kodiBox.seekPercent(p.src.removePrefix("kodi:").toInt(), frac * 100)
                        else if (p.src.startsWith("koditv:")) kodiTvPlus.seekPercent(p.src.removePrefix("koditv:").toInt(), frac * 100)
                        else haRequest("POST", "/api/services/media_player/media_seek",
                            JSONObject().put("entity_id", p.src).put("seek_position", p.dur * frac).toString())
                    }
                    Thread.sleep(800)
                    runOnUiThread { dragging = false; lastFetch = 0 }
                }
            }
        })
        fun fetch(): Prog? {
            if (remote == MEDIA_REMOTE && boxApp == KODI_PKG && (prefs().getString(KEY_KODI_PASS, "") ?: "").isNotEmpty()) {
                runCatching { kodiBox.progress() }.getOrNull()?.let { (pid, pd, playing) ->
                    val title = runCatching { kodiBox.state()?.title }.getOrNull() ?: "Kodi"
                    return Prog("kodi:$pid", pd.first, pd.second, playing, title)
                }
            }
            // TV+ woonkamer: speelt Kodi daar iets af, dan de voortgang uit Kodi zelf
            if (remote == TVPLUS_REMOTE && kodiTvConfigured()) {
                runCatching { kodiTvPlus.progress() }.getOrNull()?.let { (pid, pd, playing) ->
                    val title = runCatching { kodiTvPlus.state()?.title }.getOrNull() ?: "Kodi"
                    return Prog("koditv:$pid", pd.first, pd.second, playing, title)
                }
            }
            val entity = maPlayerOnBox(remote) ?: if (remote == MEDIA_REMOTE) MEDIA_PLAYER else if (remote == TVPLUS2_REMOTE) TVPLUS2_PLAYER else TVPLUS_PLAYER
            val st = stateOf(entity) ?: return null
            val a = st.optJSONObject("attributes") ?: return null
            val dur = a.optDouble("media_duration", 0.0)
            if (dur <= 0 || !a.has("media_position")) return null
            val playing = st.optString("state") == "playing"
            var pos = a.optDouble("media_position", 0.0)
            if (playing) runCatching {
                pos += (System.currentTimeMillis() - OffsetDateTime.parse(a.optString("media_position_updated_at"))
                    .toInstant().toEpochMilli()) / 1000.0
            }
            val title = listOf(a.optString("media_title"), a.optString("media_artist")).filter { it.isNotEmpty() }.joinToString(" · ")
            return Prog(entity, pos, dur, playing, title)
        }
        val ticker = object : Runnable {
            override fun run() {
                if (!dialog.isShowing && lastFetch != 0L) return
                prog?.let { if (it.playing && !dragging) it.pos += 1.0 }
                render()
                val now = System.currentTimeMillis()
                if (now - lastFetch > 5_000) {
                    lastFetch = now
                    thread { val p = fetch(); runOnUiThread { if (!dragging) { prog = p; render() } } }
                }
                handler.postDelayed(this, 1_000)
            }
        }
        handler.post(ticker)
        dialog.setOnDismissListener { handler.removeCallbacks(ticker) }

        val sheetScroll = ScrollView(this).apply { addView(content) }
        dialog.setContentView(SwipeSheet(this, sheetScroll, noIntercept = null, onUp = {}, onDown = { dialog.dismiss() },
            scroller = sheetScroll, canSwipeUp = false))
        // Volumeknoppen blijven de receiver regelen terwijl de afstandsbediening open is
        dialog.setOnKeyListener { _, _, event ->
            if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                dispatchKeyEvent(event)
            } else false
        }
        dialog.window?.apply {
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(0xFF1E1E1E.toInt())
                cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f)
            })
            setGravity(Gravity.BOTTOM)
            setLayout(sheetWidth(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    /**
     * Tekst typen op de GoogleTV-box met het toetsenbord van de telefoon. De tekst gaat via ADB
     * ("input text") naar het zoekveld dat op de tv openstaat.
     */
    private fun typeOnTv(remote: String? = MEDIA_REMOTE) {
        val input = EditText(this).apply {
            hint = "Bijv. Yellowstone"
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setSingleLine()
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
            addView(TextView(this@MainActivity).apply {
                text = "Zet op de tv eerst de cursor in het zoekveld."
                textSize = 12f
                setTextColor(0xFF888888.toInt())
                setPadding(0, dp(6), 0, 0)
            })
        }
        val dialog = SheetAlert(this)
            .setTitle("Typen op de tv")
            .setView(box)
            .setPositiveButton("Zoeken") { _, _ -> sendTextToTv(input.text.toString(), enter = true, remote = remote) }
            .setNeutralButton("Alleen typen") { _, _ -> sendTextToTv(input.text.toString(), enter = false, remote = remote) }
            .setNegativeButton("Annuleren", null)
            .create()
        input.setOnEditorActionListener { _, _, _ ->
            sendTextToTv(input.text.toString(), enter = true, remote = remote)
            dialog.dismiss()
            true
        }
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
    }

    private fun sendTextToTv(text: String, enter: Boolean, remote: String? = MEDIA_REMOTE) {
        if (text.isBlank()) return
        // "input text" kent geen spaties (→ %s) en de tekst moet veilig tussen enkele aanhalingstekens
        val escaped = text.replace("%", "\\%").replace(" ", "%s").replace("'", "'\\''")
        var cmd = "input text '$escaped'"
        if (enter) cmd += " && input keyevent 66"
        mediaStatus.text = "Typen: $text"
        thread {
            quietService("androidtv/adb_command", JSONObject().put("entity_id", adbFor(remote)).put("command", cmd))
        }
    }

    private fun askChannelNumber() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "Kanaalnummer"
        }
        SheetAlert(this)
            .setTitle("Kanaal kiezen")
            .setView(input)
            .setPositiveButton("Kijken") { _, _ ->
                val n = input.text.toString().toIntOrNull() ?: return@setPositiveButton
                val name = TV_CHANNELS.firstOrNull { it.num == n }?.name ?: "Kanaal $n"
                tuneChannel(n, name)
            }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    /** Alles aan (indien nodig) en het kanaalnummer als cijfertoetsen naar de TV+-box sturen. */
    /** Overschakelen; met [rewindTo] daarna terugspoelen naar dat tijdstip (KPN: minuten intoetsen + ⏪). */
    private fun tuneChannel(num: Int, name: String, rewindTo: Long? = null, box: String = tvBox) {
        prefs().edit().putInt(lastChannelKey(box), num).apply()
        mediaStatus.text = "$name kiezen…"
        showRemoteSheet(box, true)  // na zappen direct de afstandsbediening
        thread {
            val boxWasOff = stateOf(box)?.optString("state") != "on"
            if (boxWasOff) quietService("remote/turn_on", JSONObject().put("entity_id", box))
            if (box == TVPLUS_REMOTE) prepareWatching(SOURCE_TV)  // werkplek: eigen tv, geen receiver
            if (boxWasOff) Thread.sleep(6_000)  // box laten opstarten
            else {
                // Bij terugkijken zou het zendernummer als spoeltijd gelden: eerst naar het beginscherm (Home)
                quietService("remote/send_command", JSONObject().put("entity_id", box).put("command", "HOME"))
                Thread.sleep(2_000)
            }
            val digits = num.toString().map { it.toString() }
            quietService(
                "remote/send_command",
                JSONObject().put("entity_id", box).put("command", JSONArray(digits)).put("delay_secs", 0.3)
            )
            if (rewindTo != null) {
                // Terugkijken zoals op de afstandsbediening: Gids, zendernummer, ◀ naar het programma, OK, OK.
                // In de KPN-gids: ⏪ = 24 uur terug, ⏩ = 24 uur vooruit. Eerst zoveel dagen terug springen
                // dat we dichtbij zitten, dan met ◀/▶ het aantal programma's tussen dat moment en het gekozen.
                val now = System.currentTimeMillis()
                val day = 24 * 3_600_000L
                val days = ((now - rewindTo + day / 2) / day).toInt().coerceIn(0, 7)
                val ref = now - days * day
                val progs = TvGuide.range(name, minOf(rewindTo, ref) - 1, maxOf(rewindTo, ref) + 1)
                val refStart = progs.lastOrNull { it.start <= ref }?.start ?: ref
                val left = progs.count { it.start > rewindTo && it.start <= refStart }
                val right = if (rewindTo > refStart) progs.count { it.start > refStart && it.start <= rewindTo } else 0
                Thread.sleep(3_000)  // zender eerst laten starten
                fun send(cmd: Any, delay: Double = 0.3) = quietService("remote/send_command",
                    JSONObject().put("entity_id", box).put("command", cmd).put("delay_secs", delay))
                // De Gids-toets (172) komt via de koppeling niet aan; vanuit live tv opent ▲ + OK de gids
                send("DPAD_UP")
                Thread.sleep(800)
                send("DPAD_CENTER")
                Thread.sleep(2_000)
                // In de gids het zendernummer intoetsen = naar die zender in de gids
                send(JSONArray(num.toString().map { it.toString() }), 0.25)
                Thread.sleep(1_500)
                if (days > 0) { send(JSONArray(List(days) { "MEDIA_REWIND" }), 0.6); Thread.sleep(1_500) }
                if (left > 0) send(JSONArray(List(left) { "DPAD_LEFT" }), 0.35)
                if (right > 0) send(JSONArray(List(right) { "DPAD_RIGHT" }), 0.35)
                Thread.sleep(800)
                send("DPAD_CENTER")
                Thread.sleep(1_500)
                send("DPAD_CENTER")
            }
            runOnUiThread {
                mediaStatus.text = "$name (kanaal $num) · ${boxName(box)}"
                if (rewindTo != null) mediaStatus.text = "$name: terugkijken gestart via de gids"
                refreshMedia()
            }
        }
    }

    private fun sendTvKeys(keys: List<String>, label: String) {
        mediaStatus.text = label
        keys.forEach { sendRemoteKey(tvBox, it) }
    }

    /**
     * Toetsen gaan één voor één in volgorde naar de box (niet allemaal tegelijk), zodat snel
     * achter elkaar drukken de box niet overspoelt. Loopt de wachtrij te ver achter, dan vervallen
     * de oudste toetsen in plaats van dat de box nog seconden blijft doorschuiven.
     */
    private val keyQueue = java.util.concurrent.LinkedBlockingDeque<Pair<String, JSONObject>>()
    private val keyWorker = thread(isDaemon = true, name = "toetsen") {
        while (true) {
            val (service, data) = keyQueue.take()
            quietService(service, data)
        }
    }

    /** In Kodi deze toetsen via ADB sturen (Android-keycodes): OK, Terug, Pauze. */
    private val KODI_ADB_KEYS = mapOf("DPAD_CENTER" to 23, "BACK" to 4, "MEDIA_PLAY_PAUSE" to 85)

    /** App die nu op de GoogleTV-box openstaat (bijgewerkt door de infobalk). */
    @Volatile private var boxApp: String? = null
    /** App die nu op de TV+ woonkamer openstaat (Kodi of de KPN-app). */
    @Volatile private var tvApp: String? = null
    /** ADB-entiteit bij een afstandsbediening: TV+ woonkamer of GoogleTV-box. */
    private fun adbFor(remote: String?) = if (remote == TVPLUS_REMOTE) TVPLUS_ADB else MEDIA_ADB

    private fun sendRemoteKey(remote: String, key: String) {
        while (keyQueue.size >= 4) keyQueue.pollFirst()
        val kodiCode = KODI_ADB_KEYS[key]
        val kodiFront = (remote == MEDIA_REMOTE && boxApp == KODI_PKG) || (remote == TVPLUS_REMOTE && tvApp == KODI_PKG)
        val item = if (kodiCode != null && kodiFront) {
            // Kodi reageert op OK/Terug via de Remote-integratie anders dan op de echte afstandsbediening.
            // Via ADB komen ze binnen zoals een fysieke toets (GoogleTV-box én TV+ woonkamer).
            "androidtv/adb_command" to JSONObject().put("entity_id", adbFor(remote)).put("command", "input keyevent $kodiCode")
        } else {
            "remote/send_command" to JSONObject().put("entity_id", remote).put("command", key).put("delay_secs", 0)
        }
        keyQueue.offerLast(item)
    }

    private fun watchTv() {
        mediaStatus.text = "TV kijken: tv en receiver aanzetten…"
        val box = tvBox
        thread {
            // TV+-box aan (alleen als hij uit staat; aan/uit is bij deze box een schakelknop)
            if (stateOf(box)?.optString("state") != "on") {
                quietService("remote/turn_on", JSONObject().put("entity_id", box))
            }
            if (box == TVPLUS_REMOTE) prepareWatching(SOURCE_TV)
            runOnUiThread {
                mediaStatus.text = if (box == TVPLUS_REMOTE) "TV kijken: receiver staat op TV+ woonkamer" else "TV+ ${boxName(box)} staat aan"
                refreshMedia()
            }
        }
    }

    /**
     * Start een app en controleert of hij echt opent. Werkt een methode niet, dan probeert hij de
     * volgende; de methode die werkt wordt per app onthouden en de volgende keer meteen gebruikt.
     */
    private fun launchApp(app: MediaApp) {
        mediaStatus.text = "${app.name} openen…"
        val remote = { activity: String -> JSONObject().put("entity_id", MEDIA_REMOTE).put("activity", activity) }
        val all = buildList {
            // 1. Via ADB: precies wat de box doet als je de app-tegel kiest (TV- of gewone app)
            add(Triple("adb", "androidtv/adb_command", JSONObject().put("entity_id", MEDIA_ADB).put(
                "command",
                "monkey -p ${app.pkg} -c android.intent.category.LEANBACK_LAUNCHER -c android.intent.category.LAUNCHER 1"
            )))
            // 2. Reserve via de Remote-integratie (alleen manieren zonder meldingen op de tv)
            app.link?.let { add(Triple("link", "remote/turn_on", remote(it))) }
            add(Triple("market", "remote/turn_on", remote("market://launch?id=${app.pkg}")))
            add(
                Triple(
                    "play", "media_player/play_media",
                    JSONObject().put("entity_id", MEDIA_PLAYER)
                        .put("media_content_type", "app").put("media_content_id", app.pkg)
                )
            )
            add(Triple("pkg", "remote/turn_on", remote(app.pkg)))
        }
        val prefKey = "launch_${app.pkg}"
        val known = prefs().getString(prefKey, null)
        val attempts = all.sortedBy { if (it.first == "adb") 0 else if (it.first == known) 1 else 2 }

        thread { prepareWatching(SOURCE_APPS) }  // tv + receiver tegelijk klaarzetten
        thread {
            // Box eerst aan (nodig voor de mediaspeler-methode)
            if (currentMediaState() != "on") {
                runCatching { haRequest("POST", "/api/services/remote/turn_on", JSONObject().put("entity_id", MEDIA_REMOTE).toString()) }
                Thread.sleep(2_500)
            }
            for ((i, attempt) in attempts.withIndex()) {
                val (kind, service, data) = attempt
                if (i > 0) runOnUiThread { mediaStatus.text = "${app.name} openen… (andere manier, ${i + 1}/${attempts.size})" }
                runCatching { haRequest("POST", "/api/services/$service", data.toString()) }
                // Tot 6 s wachten: sommige apps starten traag
                var opened = false
                for (t in 0 until 6) {
                    Thread.sleep(1_000)
                    if (currentAppId() == app.pkg) { opened = true; break }
                }
                if (opened) {
                    prefs().edit().putString(prefKey, kind).apply()
                    runOnUiThread {
                        mediaStatus.text = "${app.name} geopend"
                        refreshMedia()
                    }
                    return@thread
                }
            }
            runOnUiThread {
                mediaStatus.text = "${app.name} kon niet worden gestart. Open hem één keer handmatig en probeer het opnieuw."
                refreshMedia()
            }
        }
    }

    private fun currentMediaState(): String? =
        runCatching { JSONObject(haRequest("GET", "/api/states/$MEDIA_REMOTE", null)).optString("state") }.getOrNull()

    /** Welke app er nu op de box openstaat (pakketnaam). */
    private fun currentAppId(): String? {
        val p = runCatching { JSONObject(haRequest("GET", "/api/states/$MEDIA_PLAYER", null)) }.getOrNull()
        p?.optJSONObject("attributes")?.optString("app_id")?.takeIf { it.isNotEmpty() }?.let { return it }
        val r = runCatching { JSONObject(haRequest("GET", "/api/states/$MEDIA_REMOTE", null)) }.getOrNull()
        return r?.optJSONObject("attributes")?.optString("current_activity")?.takeIf { it.isNotEmpty() }
    }

    private fun refreshMedia() {
        if ((haUrl().isEmpty() && haLocalUrl().isEmpty()) || haToken().isEmpty()) {
            mediaStatus.text = "Vul de Home Assistant-gegevens in via ⚙"
            return
        }
        if (mediaBusy) return
        mediaBusy = true
        thread {
            try {
                val info = runCatching { nowPlaying() }
                val werkOn = runCatching { isOn(stateOf(TVPLUS2_REMOTE)) }.getOrDefault(false)
                runOnUiThread {
                    showNowBar(info)
                    werkBar.visibility = if (werkOn) View.VISIBLE else View.GONE
                    if (werkOn) werkText.text = lastChannelOf(TVPLUS2_REMOTE)?.let { c ->
                        c.name + (TvGuide.nowNext(c.name).first?.let { " · ${it.title}" } ?: "")
                    } ?: "TV+ werkplek"
                }
            } finally {
                mediaBusy = false
            }
        }
    }

    private fun attr(o: JSONObject?, vararg keys: String): String? {
        val a = o?.optJSONObject("attributes") ?: return null
        return keys.firstNotNullOfOrNull { k -> a.optString(k).takeIf { it.isNotEmpty() && it != "null" } }
    }

    private fun isOn(o: JSONObject?) = o != null && o.optString("state") !in listOf("off", "standby", "unavailable", "unknown", "")
    private fun isPlaying(o: JSONObject?) = o?.optString("state") == "playing"
    private fun joinNonEmpty(vararg parts: String?) = parts.filterNot { it.isNullOrEmpty() }.joinToString(" · ")

    /** Bepaalt via de bron van de Denon welk apparaat speelt, en wat. */
    private fun nowPlaying(): NowInfo? {
        // Speelt er muziek op deze telefoon zelf? Dan die eerst
        localPlayer?.let { p ->
            val e = localQueue.getOrNull(localIndex)
            if (e != null) return NowInfo(
                title = "Deze telefoon",
                sub = "${e.name.substringBeforeLast('.')} (${localIndex + 1}/${localQueue.size})",
                icon = R.drawable.ic_folder_music, iconBg = 0xFF6D4C41.toInt(),
                entity = "local", playing = runCatching { p.isPlaying }.getOrDefault(false),
            )
        }
        val rec = stateOf(DASH_RECEIVER)
        recState = rec
        runOnUiThread { showSoundMode(rec) }
        if (zoneUp) return picoreInfo()
        val recOn = isOn(rec)
        val source = if (recOn) attr(rec, "source") else null
        val box = stateOf(MEDIA_REMOTE)

        // GoogleTV Box (via de Denon, of de box staat aan terwijl de Denon uit is)
        if (source == SOURCE_APPS || (!recOn && isOn(box))) {
            val p = stateOf(MEDIA_PLAYER)
            val appId = attr(p, "app_id") ?: attr(box, "current_activity")
            boxApp = appId
            val app = MEDIA_APPS.firstOrNull { it.pkg == appId }
            val appName = app?.name ?: attr(p, "app_name") ?: appId
            return NowInfo(
                title = appName ?: "GoogleTV Box",
                sub = joinNonEmpty("GoogleTV Box", attr(p, "media_title"), attr(p, "media_artist")),
                icon = app?.logo ?: R.drawable.ic_tv_watch, iconBg = app?.color ?: 0xFF1565C0.toInt(),
                entity = MEDIA_PLAYER, playing = isPlaying(p), remote = MEDIA_REMOTE,
            )
        }
        if (!recOn) return null
        return when (source) {
            SOURCE_TV -> {
                val p = stateOf(TVPLUS_PLAYER)
                val appId = attr(p, "app_id") ?: attr(stateOf(TVPLUS_REMOTE), "current_activity")
                tvApp = appId
                // Kodi op de TV+: net als bij de GoogleTV-box de app tonen (met ondertitels/typen/bediening)
                if (appId == KODI_PKG) {
                    val app = MEDIA_APPS.firstOrNull { it.pkg == KODI_PKG }
                    return NowInfo(
                        title = app?.name ?: "Kodi",
                        sub = joinNonEmpty("TV+ woonkamer", attr(p, "media_title"), attr(p, "media_artist")),
                        icon = app?.logo ?: R.drawable.ic_tv_watch, iconBg = app?.color ?: 0xFF1565C0.toInt(),
                        entity = TVPLUS_PLAYER, playing = isPlaying(p), remote = TVPLUS_REMOTE,
                    )
                }
                val last = lastChannel()
                NowInfo(
                    title = "TV+ woonkamer",
                    sub = last?.let { "${it.name} · kanaal ${it.num}" } ?: "KPN",
                    icon = R.drawable.ic_tv_watch, iconBg = 0xFF1565C0.toInt(),
                    entity = null, playing = isPlaying(p), tv = true, remote = TVPLUS_REMOTE,
                )
            }
            "HEOS Music", "NET", "Online Music" -> {
                // Speelt Music Assistant op de Denon, dan geeft HEOS alleen "URL Stream": gebruik dan de speler van Music Assistant
                val e = woonkamerEntity()
                val h = stateOf(e)
                val viaMa = e != heosEntity()
                NowInfo(
                    title = if (viaMa) attr(h, "media_album_name", "media_station") ?: maRadioName(h) ?: "Music Assistant"
                            else attr(h, "media_station", "media_album_name") ?: "HEOS",
                    sub = joinNonEmpty(attr(h, "media_artist"), attr(h, "media_title")).ifEmpty { if (viaMa) "via de Denon" else "HEOS" },
                    icon = R.drawable.logo_heos, iconBg = 0xFF000000.toInt(),
                    entity = e, playing = isPlaying(h),
                )
            }
            "AUX1" -> {
                val c = stateOf(CHROMECAST_AUDIO)
                // Speelt Music Assistant op de Chromecast? Dan die gegevens (staat los van Spotify)
                val ma = maPlayers().firstOrNull { (_, name) ->
                    val n = name.lowercase(NL)
                    "chromecast" in n || "audio woonkamer" in n
                }?.let { stateOf(it.first) }
                val sp = stateOf(SPOTIFY)
                // Speelt Spotify via een omweg (bijv. Lyrion → Chromecast), dan kennen MA en de Chromecast
                // zelf de titel niet; Spotify weet hem wel
                val maTitle = ma?.let { attr(it, "media_title") }.orEmpty()
                val spPlaying = sp?.optString("state") == "playing"
                if (ma != null && (isPlaying(ma) || (ma.optString("state") == "paused" && !isPlaying(c))) &&
                    !(maTitle.isEmpty() && spPlaying)) {
                    return NowInfo(
                        title = "Chromecast Audio",
                        sub = joinNonEmpty(attr(ma, "media_artist"), attr(ma, "media_title")).ifEmpty { "Music Assistant" },
                        icon = null, iconBg = 0xFF455A64.toInt(),
                        entity = ma.optString("entity_id"), playing = isPlaying(ma),
                    )
                }
                // Speelt Spotify? Dan die gegevens gebruiken; anders wat de Chromecast zelf meldt
                // Speelt de Chromecast zelf (bijv. muziek van de netwerkmap), dan heeft die voorrang
                // Spotify alleen als die echt op de Chromecast speelt (niet op een ander apparaat)
                val castTitle = attr(c, "media_title").orEmpty()
                val spOnCast = attr(sp, "source")?.lowercase(NL)?.let { "chromecast" in it || "audio woonkamer" in it } ?: true ||
                    (spPlaying && castTitle.isEmpty() && isPlaying(c))
                val spActive = spOnCast && (sp?.optString("state") == "playing" ||
                    (sp?.optString("state") == "paused" && !isPlaying(c)))
                if (spActive) NowInfo(
                    title = "Chromecast Audio",
                    sub = joinNonEmpty(attr(sp, "media_artist"), attr(sp, "media_title")).ifEmpty { "Spotify" },
                    icon = null, iconBg = 0xFF455A64.toInt(),
                    entity = SPOTIFY, playing = isPlaying(sp),
                ) else NowInfo(
                    title = "Chromecast Audio",
                    sub = joinNonEmpty(attr(c, "media_artist"), attr(c, "media_title")).ifEmpty { "Klaar om te casten" },
                    icon = null, iconBg = 0xFF455A64.toInt(),
                    entity = if (isOn(c)) CHROMECAST_AUDIO else null, playing = isPlaying(c),
                )
            }
            else -> NowInfo(
                title = sourceLabel(source ?: ""), sub = "via de Denon",
                icon = null, iconBg = 0xFF455A64.toInt(), entity = null, playing = false,
            )
        }
    }

    // ---------- Zone boven: PiCore (via Music Assistant) als "bron" in de balk ----------

    /** true = de balk toont PiCore boven i.p.v. de receiver beneden. */
    private var zoneUp: Boolean
        get() = prefs().getBoolean(KEY_ZONE_UP, false)
        set(v) { prefs().edit().putBoolean(KEY_ZONE_UP, v).apply() }

    /** Speler boven: de HA Connect AUX-2 (vroeger PiCore op de Raspberry Pi). */
    private fun isUpstairs(name: String) = name.lowercase(NL).let { n ->
        "aux-2" in n || "aux 2" in n || "aux_2" in n || "boven" in n || "picore" in n
    }
    private fun isAux(name: String) = name.lowercase(NL).let { "aux-2" in it || "aux 2" in it || "aux_2" in it }
    /** Korte naam voor in de app i.p.v. "Home Assistant Connect AUX-2 1757e0". */
    private fun upstairsLabel(name: String?) = when {
        name == null -> "Boven"
        isAux(name) -> "Boven (AUX-2)"
        else -> "$name (boven)"
    }
    /** Spelers boven uit Music Assistant; staat de AUX-2 erin, dan telt de oude PiCore niet meer mee. */
    private fun upstairsPlayers(): List<Pair<String, String>> {
        val all = maPlayers().filter { (_, n) -> isUpstairs(n) }
        val aux = all.filter { (_, n) -> isAux(n) }
        return (aux.ifEmpty { all }).map { (id, n) -> id to upstairsLabel(n) }
    }

    private fun picorePlayer(): Pair<String, String>? = upstairsPlayers().firstOrNull()

    private fun picoreInfo(): NowInfo {
        val p = picorePlayer()
        val st = p?.let { stateOf(it.first) }
        val active = st?.optString("state") in listOf("playing", "paused")
        return NowInfo(
            title = p?.second ?: "Boven (AUX-2)",
            sub = when {
                p == null -> "Niet gevonden in Music Assistant"
                active -> joinNonEmpty(attr(st, "media_artist"), attr(st, "media_title")).ifEmpty { "Music Assistant" }
                else -> "Speelt niets · kies muziek via Spotify of Mijn muziek"
            },
            icon = R.drawable.ic_folder_music, iconBg = 0xFF6D4C41.toInt(),
            entity = if (p != null && active) p.first else null, playing = isPlaying(st),
        )
    }

    private fun showNowBar(result: Result<NowInfo?>) {
        val info = result.getOrNull()
        if (result.isFailure) {
            mediaStatus.text = "Home Assistant niet bereikbaar: ${result.exceptionOrNull()?.message}"
        } else if (mediaStatus.text.startsWith("Home Assistant niet") || mediaStatus.text.isEmpty()) {
            mediaStatus.text = haRouteLabel()
        }
        if (info == null) {
            nowBar.visibility = View.GONE
            nowEntity = null
            return
        }
        nowBar.visibility = View.VISIBLE
        nowTitle.text = "${info.title} ▾"
        nowSub.text = info.sub
        nowIcon.background = GradientDrawable().apply {
            setColor(info.iconBg)
            cornerRadius = dp(8).toFloat()
        }
        if (info.icon != null) {
            nowIcon.setImageResource(info.icon)
            nowIcon.scaleType = if (info.icon == R.drawable.ic_tv_watch) ImageView.ScaleType.CENTER_INSIDE
            else ImageView.ScaleType.CENTER_CROP
            nowIcon.setPadding(if (info.icon == R.drawable.ic_tv_watch) dp(6) else 0, 0, 0, 0)
            nowIcon.visibility = View.VISIBLE
        } else {
            nowIcon.visibility = View.GONE
        }
        nowEntity = info.entity
        nowPlayPause.visibility = if (info.entity != null) View.VISIBLE else View.GONE
        nowChannelBtn.visibility = View.GONE  // zender kiezen gaat via de gids
        nowGuideBtn.visibility = if (info.tv) View.VISIBLE else View.GONE
        nowRemote = info.remote
        // Afstandsbediening: box/TV+ met pijltjes, of bij muziek (Chromecast Audio, PiCore…) een speler-bediening
        val musicEntity = info.remote == null && info.entity != null && info.entity != "local"
        nowRemoteBtn.visibility = if (info.remote != null || musicEntity) View.VISIBLE else View.GONE
        // Typen (via ADB): GoogleTV-box altijd, TV+ woonkamer als Kodi openstaat
        val kodiOnTvPlus = info.remote == TVPLUS_REMOTE && tvApp == KODI_PKG
        nowKeyboardBtn.visibility = if (info.remote == MEDIA_REMOTE || kodiOnTvPlus) View.VISIBLE else View.GONE
        nowSubsBtn.visibility = if ((info.remote == MEDIA_REMOTE && boxApp == KODI_PKG) || (kodiOnTvPlus && kodiTvConfigured())) View.VISIBLE else View.GONE
        nowPlayPause.text = if (info.playing) "❚❚" else "▶"
    }

    // ================= Hulpjes =================

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun formatRate(bytesPerSec: Double): String {
        val bits = bytesPerSec * 8
        return if (bits >= 1_000_000) String.format(NL, "%.1f Mbit/s", bits / 1_000_000)
        else String.format(NL, "%.0f kbit/s", bits / 1_000)
    }

    private fun formatGb(bytes: Long) = String.format(NL, "%.1f", bytes / 1_073_741_824.0)

    private fun formatUptime(sec: Long): String {
        val d = sec / 86_400
        val h = (sec % 86_400) / 3_600
        val m = (sec % 3_600) / 60
        return when {
            d > 0 -> "${d}d ${h}u"
            h > 0 -> "${h}u ${m}m"
            else -> "${m}m"
        }
    }
}

/** Tag voor een strook waarin slepen niet het blad mag bewegen (bijv. de letterbalk). */
const val NO_SWIPE = "noSwipe"

/**
 * Hoort een veeg vanaf dit punt (schermcoördinaten) bij iets in het blad zelf? Dat is zo als een lijst of
 * tekstvak onder de vinger nog die kant op kan scrollen, of als er een [NO_SWIPE]-strook ligt.
 */
fun swipeBlockedAt(root: View, rx: Float, ry: Float, down: Boolean): Boolean {
    val loc = IntArray(2)
    fun walk(v: View): Boolean {
        if (v.visibility != View.VISIBLE || v.width == 0 || v.height == 0) return false
        v.getLocationOnScreen(loc)
        if (rx < loc[0] || rx > loc[0] + v.width || ry < loc[1] || ry > loc[1] + v.height) return false
        if (v.tag == NO_SWIPE) return true
        if (v.canScrollVertically(if (down) -1 else 1)) return true
        if (v is android.view.ViewGroup) for (i in v.childCount - 1 downTo 0) if (walk(v.getChildAt(i))) return true
        return false
    }
    return walk(root)
}

/**
 * Omlaag vegen voor een gewoon venster (AlertDialog als onderblad): het venster schuift mee en sluit
 * bij een flinke of snelle veeg. Lijsten in het venster scrollen eerst zelf.
 */
class DialogSwipe(private val dlg: Dialog, private val base: android.view.Window.Callback) : android.view.Window.Callback by base {
    private val density = dlg.context.resources.displayMetrics.density
    private val slop = android.view.ViewConfiguration.get(dlg.context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private var dragging = false
    private var velocity: android.view.VelocityTracker? = null

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        val decor = dlg.window?.decorView ?: return base.dispatchTouchEvent(ev)
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX; downY = ev.rawY; dragging = false
                val loc = IntArray(2); decor.getLocationOnScreen(loc)
                // Alleen gebaren die in het venster beginnen (buiten tikken sluit zoals altijd)
                tracking = downY >= loc[1] && downY <= loc[1] + decor.height
                velocity?.recycle(); velocity = if (tracking) android.view.VelocityTracker.obtain().also { it.addMovement(ev) } else null
            }
            android.view.MotionEvent.ACTION_MOVE -> if (tracking) {
                velocity?.addMovement(ev)
                val dy = ev.rawY - downY
                val dx = ev.rawX - downX
                if (!dragging && kotlin.math.abs(dy) > slop && kotlin.math.abs(dy) > kotlin.math.abs(dx)) {
                    if (dy > 0 && !swipeBlockedAt(decor, downX, downY, true)) {
                        dragging = true
                        val cancel = android.view.MotionEvent.obtain(ev).apply { action = android.view.MotionEvent.ACTION_CANCEL }
                        base.dispatchTouchEvent(cancel)
                        cancel.recycle()
                    } else tracking = false   // omhoog, of de lijst scrolt: niet ons gebaar
                }
                if (dragging) { decor.translationY = maxOf(0f, dy); return true }
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> if (dragging) {
                velocity?.addMovement(ev)
                velocity?.computeCurrentVelocity(1000)
                val vy = velocity?.yVelocity ?: 0f
                val dy = ev.rawY - downY
                dragging = false; tracking = false
                velocity?.recycle(); velocity = null
                if (ev.actionMasked == android.view.MotionEvent.ACTION_UP && (dy > 90 * density || (dy > 24 * density && vy > 900 * density))) {
                    decor.animate().translationY(decor.height.toFloat()).setDuration(120).withEndAction { dlg.cancel() }.start()
                } else decor.animate().translationY(0f).setDuration(150).start()
                return true
            }
        }
        return base.dispatchTouchEvent(ev)
    }
}

/**
 * Onderblad dat je kunt vegen: omhoog = [onUp], omlaag = [onDown]. Tijdens omlaag vegen schuift het mee.
 * Het vegen wordt hier vóór de knoppen en de scroll-lijst afgehandeld (dispatchTouchEvent), zodat een
 * ScrollView of knop het gebaar niet kan "inpikken". Omlaag vegen gaat pas als [scroller] bovenaan staat;
 * in [noIntercept] (bijv. de wachtrij) wordt niet geveegd.
 */
class SwipeSheet(
    ctx: Context, child: View, private val noIntercept: View?,
    private val onUp: () -> Unit, private val onDown: () -> Unit,
    private val scroller: View? = null,
    private val canSwipeUp: Boolean = true,
) : android.widget.FrameLayout(ctx) {
    private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
    private val density = ctx.resources.displayMetrics.density
    private var downX = 0f
    private var downY = 0f
    private var downRawX = 0f
    private var downRawY = 0f
    private var dragging = false
    private var blocked = false     // dit gebaar hoort bij de lijst/knoppen, niet bij het vegen
    private var velocity: android.view.VelocityTracker? = null
    private val content = child

    /** Streepje bovenaan als teken dat het blad omlaag te vegen is (alleen als het blad er zelf geen heeft). */
    private val handle = View(ctx).apply {
        background = GradientDrawable().apply { setColor(0xFF555555.toInt()); cornerRadius = 2 * density }
        layoutParams = LayoutParams((40 * density).toInt(), (4 * density).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            .apply { topMargin = (6 * density).toInt() }
    }
    private var handleChecked = false

    init { addView(child); addView(handle) }

    /** Heeft het blad al een eigen streepje (40×4 dp) in de bovenste rand? */
    private fun hasOwnHandle(v: View, depth: Int = 0): Boolean {
        if (depth > 4) return false
        if (v !is android.view.ViewGroup && kotlin.math.abs(v.width - 40 * density) < 2 && kotlin.math.abs(v.height - 4 * density) < 2) {
            val loc = IntArray(2); v.getLocationInWindow(loc)
            val me = IntArray(2); getLocationInWindow(me)
            return loc[1] - me[1] < 40 * density
        }
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) if (hasOwnHandle(v.getChildAt(i), depth + 1)) return true
        return false
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (!handleChecked && content.width > 0) {
            handleChecked = true
            if (hasOwnHandle(content)) post { handle.visibility = View.GONE }
        }
    }

    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        handle.translationY = content.translationY   // streepje beweegt mee met het blad
        super.dispatchDraw(canvas)
    }

    /** Eerste verticale scroller in het blad (voor bladen die zelf geen scroller opgeven). */
    private fun findVScroll(v: View): View? {
        if (v is android.widget.ScrollView || v is android.widget.ListView) return v
        if (v is android.view.ViewGroup && v !is android.widget.HorizontalScrollView) {
            for (i in 0 until v.childCount) findVScroll(v.getChildAt(i))?.let { return it }
        }
        return null
    }

    private fun inNoIntercept(x: Float, y: Float): Boolean {
        val v = noIntercept ?: return false
        if (v.visibility != View.VISIBLE) return false
        val loc = IntArray(2); v.getLocationOnScreen(loc)
        val me = IntArray(2); getLocationOnScreen(me)
        val ax = x + me[0]; val ay = y + me[1]
        return ax >= loc[0] && ax <= loc[0] + v.width && ay >= loc[1] && ay <= loc[1] + v.height
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; dragging = false
                downRawX = ev.rawX; downRawY = ev.rawY
                blocked = inNoIntercept(ev.x, ev.y)
                velocity?.recycle(); velocity = android.view.VelocityTracker.obtain()
                velocity?.addMovement(ev)
                super.dispatchTouchEvent(ev)
                return true   // altijd de rest van het gebaar blijven ontvangen
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(ev)
                val dy = ev.y - downY
                val dx = ev.x - downX
                if (!dragging && !blocked && kotlin.math.abs(dy) > slop && kotlin.math.abs(dy) > kotlin.math.abs(dx)) {
                    val down = dy > 0
                    // Alleen de lijst waar je vinger op staat telt: kan die nog die kant op scrollen, dan scrolt de lijst
                    val ok = (down || canSwipeUp) && !swipeBlockedAt(content, downRawX, downRawY, down)
                    if (ok) {
                        dragging = true
                        // Knoppen/lijst laten weten dat dit gebaar niet voor hen is
                        val cancel = android.view.MotionEvent.obtain(ev).apply { action = android.view.MotionEvent.ACTION_CANCEL }
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                    } else blocked = true   // bijv. lijst scrollt: die mag het gebaar hebben
                }
                if (dragging) {
                    content.translationY = if (dy > 0) dy else dy / 4
                    return true
                }
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    velocity?.addMovement(ev)
                    velocity?.computeCurrentVelocity(1000)
                    val vy = velocity?.yVelocity ?: 0f
                    val dy = ev.y - downY
                    dragging = false
                    val fling = 900 * density
                    when {
                        ev.actionMasked == android.view.MotionEvent.ACTION_UP && (dy > 90 * density || (dy > 24 * density && vy > fling)) -> {
                            onDown()   // sluiten (of de wachtrij inklappen)
                            content.animate().translationY(0f).setDuration(150).start()
                        }
                        ev.actionMasked == android.view.MotionEvent.ACTION_UP && (dy < -40 * density || (dy < -16 * density && vy < -fling)) -> {
                            content.animate().translationY(0f).setDuration(150).start()
                            onUp()
                        }
                        else -> content.animate().translationY(0f).setDuration(150).start()
                    }
                    velocity?.recycle(); velocity = null
                    return true
                }
                velocity?.recycle(); velocity = null
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}


/**
 * Kaartenlijst die op een brede (tablet)scherm de kaarten naast elkaar zet: 2 of 3 kolommen,
 * links-naar-rechts op volgorde. Op een smal scherm gewoon een verticale lijst.
 */
class ColumnLayout(ctx: Context, private val gap: Int) : LinearLayout(ctx) {
    private val minCol = (330 * ctx.resources.displayMetrics.density).toInt()
    private fun cols(w: Int) = ((w + gap) / (minCol + gap)).coerceIn(1, 3)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val n = cols(w)
        if (n == 1 || MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec); return
        }
        val colW = (w - gap * (n - 1)) / n
        val heights = IntArray(n)
        var k = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            val lp = c.layoutParams as LayoutParams
            val cw = colW - lp.leftMargin - lp.rightMargin
            val hs = if (lp.height >= 0) MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY)
                else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            c.measure(MeasureSpec.makeMeasureSpec(cw.coerceAtLeast(0), MeasureSpec.EXACTLY), hs)
            heights[k % n] += lp.topMargin + c.measuredHeight + lp.bottomMargin
            k++
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (heights.maxOrNull() ?: 0) + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l - paddingLeft - paddingRight
        val n = cols(w)
        if (n == 1) { super.onLayout(changed, l, t, r, b); return }
        val colW = (w - gap * (n - 1)) / n
        val y = IntArray(n) { paddingTop }
        var k = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            val lp = c.layoutParams as LayoutParams
            val col = k % n
            val x = paddingLeft + col * (colW + gap) + lp.leftMargin
            val top = y[col] + lp.topMargin
            c.layout(x, top, x + c.measuredWidth, top + c.measuredHeight)
            y[col] = top + c.measuredHeight + lp.bottomMargin
            k++
        }
    }
}
