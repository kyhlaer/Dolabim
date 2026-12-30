package com.dresskit.wardrobe.data

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import com.dresskit.wardrobe.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Anonymous, strict-allowlist Firestore REST usage telemetry client.
 * Collects session counts, active status, tab/feature durations, coarse IP region,
 * device metadata, and sanitized errors without ever reading photos, garment names, or GPS.
 */
object AnalyticsService {

    private const val FIREBASE_PROJECT_ID = "dolabim-stats"
    private const val FIREBASE_API_KEY = "AIzaSyDcAnCMY6oXLShrR36brMLr6_d7Dhu1DGQ"
    private const val APP_VERSION = "1.43.312"
    const val PRIMARY_GEO_ENDPOINT = "https://dolabim-moderation.dolabim-api.workers.dev/geo"
    const val FALLBACK_GEO_ENDPOINT = "https://ipwho.is/"
    private const val GEO_SCHEMA_VERSION = 2
    private const val MAX_STARTUP_MS = 60_000
    private const val PREFS_NAME = "dolabim_telemetry"
    private const val KEY_ENABLED = "analytics_enabled"
    private const val KEY_UID = "auth_uid"
    private const val KEY_EXPIRES_AT = "auth_expires_ms"
    private const val KEY_AUTH_EMAIL = "auth_email"
    private const val KEY_EMAIL_VERIFIED = "auth_email_verified"
    private const val KEY_FIRST_SEEN = "first_seen_ms"
    private const val KEY_LAST_SENT_SEEN = "last_sent_seen_ms"
    private const val KEY_SESSION_COUNT = "session_count"
    private const val KEY_TOTAL_DURATION = "total_duration_sec"
    private const val KEY_ERROR_COUNT = "error_count"
    private const val KEY_LAST_ERROR = "last_error"
    private const val KEY_LIFE_FEAT_COUNTS = "lifetime_feature_counts_json"
    private const val KEY_LIFE_TAB_SECS = "lifetime_tab_seconds_json"
    private const val KEY_LIFE_FEAT_SECS = "lifetime_feature_seconds_json"
    private const val KEY_GEO_COUNTRY = "geo_country"
    private const val KEY_GEO_CITY = "geo_city"
    private const val KEY_GEO_REGION = "geo_region"
    private const val KEY_GEO_TS = "geo_fetched_ms"
    private const val KEY_GEO_SCHEMA_VER = "geo_schema_ver"
    private const val KEY_LAST_ITEM_COUNT = "last_wardrobe_item_count"
    private const val KEY_LAST_WISHLIST_COUNT = "last_wishlist_count"
    private const val KEY_LAST_OUTFIT_COUNT = "last_outfit_count"
    private const val KEY_PROF_USER = "profile_username"
    private const val KEY_PROF_DISPLAY = "profile_display_name"
    private const val KEY_PROF_AVATAR = "profile_avatar_thumb"

    private const val MIN_VALID_EPOCH_MS = 1700000000001L
    private const val MAX_VALID_EPOCH_MS = 4102444800000L
    private val UID_REGEX = Regex("^[A-Za-z0-9_-]{1,128}$")

    private val FIREBASE_ALLOWED_HOSTS = setOf(
        "identitytoolkit.googleapis.com",
        "securetoken.googleapis.com",
        "firestore.googleapis.com"
    )

    internal val EXTENDED_TELEMETRY_KEYS = setOf(
        "distributionChannel",
        "trafficSource",
        "startupMs",
        "formFactor"
    )

    private val TR_PROVINCE_MAP = mapOf(
        "adana" to "Adana",
        "adiyaman" to "Adıyaman",
        "afyon" to "Afyonkarahisar",
        "afyonkarahisar" to "Afyonkarahisar",
        "agri" to "Ağrı",
        "aksaray" to "Aksaray",
        "amasya" to "Amasya",
        "ankara" to "Ankara",
        "antalya" to "Antalya",
        "ardahan" to "Ardahan",
        "artvin" to "Artvin",
        "aydin" to "Aydın",
        "balikesir" to "Balıkesir",
        "bartin" to "Bartın",
        "batman" to "Batman",
        "bayburt" to "Bayburt",
        "bilecik" to "Bilecik",
        "bingol" to "Bingöl",
        "bitlis" to "Bitlis",
        "bolu" to "Bolu",
        "burdur" to "Burdur",
        "bursa" to "Bursa",
        "canakkale" to "Çanakkale",
        "cankiri" to "Çankırı",
        "corum" to "Çorum",
        "denizli" to "Denizli",
        "diyarbakir" to "Diyarbakır",
        "duzce" to "Düzce",
        "edirne" to "Edirne",
        "elazig" to "Elazığ",
        "erzincan" to "Erzincan",
        "erzurum" to "Erzurum",
        "eskisehir" to "Eskişehir",
        "gaziantep" to "Gaziantep",
        "antep" to "Gaziantep",
        "giresun" to "Giresun",
        "gumushane" to "Gümüşhane",
        "hakkari" to "Hakkâri",
        "hatay" to "Hatay",
        "igdir" to "Iğdır",
        "isparta" to "Isparta",
        "istanbul" to "İstanbul",
        "izmir" to "İzmir",
        "kahramanmaras" to "Kahramanmaraş",
        "maras" to "Kahramanmaraş",
        "karabuk" to "Karabük",
        "karaman" to "Karaman",
        "kars" to "Kars",
        "kastamonu" to "Kastamonu",
        "kayseri" to "Kayseri",
        "kilis" to "Kilis",
        "kirikkale" to "Kırıkkale",
        "kirklareli" to "Kırklareli",
        "kirsehir" to "Kırşehir",
        "kocaeli" to "Kocaeli",
        "izmit" to "Kocaeli",
        "konya" to "Konya",
        "kutahya" to "Kütahya",
        "malatya" to "Malatya",
        "manisa" to "Manisa",
        "mardin" to "Mardin",
        "mersin" to "Mersin",
        "icel" to "Mersin",
        "mugla" to "Muğla",
        "mus" to "Muş",
        "nevsehir" to "Nevşehir",
        "nigde" to "Niğde",
        "ordu" to "Ordu",
        "osmaniye" to "Osmaniye",
        "rize" to "Rize",
        "sakarya" to "Sakarya",
        "adapazari" to "Sakarya",
        "samsun" to "Samsun",
        "sanliurfa" to "Şanlıurfa",
        "urfa" to "Şanlıurfa",
        "siirt" to "Siirt",
        "sinop" to "Sinop",
        "sirnak" to "Şırnak",
        "sivas" to "Sivas",
        "tekirdag" to "Tekirdağ",
        "tokat" to "Tokat",
        "trabzon" to "Trabzon",
        "tunceli" to "Tunceli",
        "usak" to "Uşak",
        "van" to "Van",
        "yalova" to "Yalova",
        "yozgat" to "Yozgat",
        "zonguldak" to "Zonguldak"
    )

    private val TR_DISTRICT_TO_PROVINCE_MAP = mapOf(
        "kadikoy" to "İstanbul", "besiktas" to "İstanbul", "sisli" to "İstanbul",
        "uskudar" to "İstanbul", "umraniye" to "İstanbul", "bakirkoy" to "İstanbul",
        "beyoglu" to "İstanbul", "fatih" to "İstanbul", "atasehir" to "İstanbul",
        "basaksehir" to "İstanbul", "kucukcekmece" to "İstanbul", "buyukcekmece" to "İstanbul",
        "bagcilar" to "İstanbul", "bahcelievler" to "İstanbul", "eyupsultan" to "İstanbul",
        "eyup" to "İstanbul", "maltepe" to "İstanbul", "kartal" to "İstanbul",
        "pendik" to "İstanbul", "tuzla" to "İstanbul", "sariyer" to "İstanbul",
        "beylikduzu" to "İstanbul", "esenyurt" to "İstanbul", "avcilar" to "İstanbul",
        "zeytinburnu" to "İstanbul", "kagithane" to "İstanbul", "sultangazi" to "İstanbul",
        "gaziosmanpasa" to "İstanbul", "sancaktepe" to "İstanbul", "cekmekoy" to "İstanbul",
        "beykoz" to "İstanbul", "sile" to "İstanbul", "silivri" to "İstanbul",
        "arnavutkoy" to "İstanbul", "esenler" to "İstanbul", "gungoren" to "İstanbul",
        "bayrampasa" to "İstanbul", "catalca" to "İstanbul", "sultanbeyli" to "İstanbul",
        "adalar" to "İstanbul",
        "cankaya" to "Ankara", "kecioren" to "Ankara", "yenimahalle" to "Ankara",
        "mamak" to "Ankara", "etimesgut" to "Ankara", "sincan" to "Ankara",
        "altindag" to "Ankara", "pursaklar" to "Ankara", "golbasi" to "Ankara",
        "polatli" to "Ankara",
        "bornova" to "İzmir", "karsiyaka" to "İzmir", "konak" to "İzmir",
        "buca" to "İzmir", "cigli" to "İzmir", "bayrakli" to "İzmir",
        "gaziemir" to "İzmir", "cesme" to "İzmir", "karabaglar" to "İzmir",
        "narlidere" to "İzmir", "urla" to "İzmir", "menemen" to "İzmir",
        "torbali" to "İzmir", "odemis" to "İzmir", "balcova" to "İzmir",
        "kepez" to "Antalya", "muratpasa" to "Antalya", "konyaalti" to "Antalya",
        "alanya" to "Antalya", "manavgat" to "Antalya", "serik" to "Antalya",
        "kemer" to "Antalya", "dosemealti" to "Antalya", "aksu" to "Antalya",
        "sehzadeler" to "Manisa", "yunusemre" to "Manisa", "turgutlu" to "Manisa",
        "akhisar" to "Manisa", "salihli" to "Manisa", "soma" to "Manisa",
        "alasehir" to "Manisa",
        "kocasinan" to "Kayseri", "melikgazi" to "Kayseri", "talas" to "Kayseri",
        "nilufer" to "Bursa", "osmangazi" to "Bursa", "yildirim" to "Bursa",
        "inegol" to "Bursa", "gemlik" to "Bursa", "mudanya" to "Bursa",
        "seyhan" to "Adana", "yuregir" to "Adana", "cukurova" to "Adana",
        "saricam" to "Adana", "ceyhan" to "Adana",
        "sahinbey" to "Gaziantep", "sehitkamil" to "Gaziantep", "nizip" to "Gaziantep",
        "selcuklu" to "Konya", "meram" to "Konya", "karatay" to "Konya",
        "mezitli" to "Mersin", "toroslar" to "Mersin", "akdeniz" to "Mersin",
        "tarsus" to "Mersin", "erdemli" to "Mersin", "silifke" to "Mersin",
        "gebze" to "Kocaeli", "darica" to "Kocaeli", "korfez" to "Kocaeli",
        "golcuk" to "Kocaeli", "derince" to "Kocaeli", "cayirova" to "Kocaeli",
        "kartepe" to "Kocaeli", "basiskele" to "Kocaeli",
        "odunpazari" to "Eskişehir", "tepebasi" to "Eskişehir",
        "ilkadim" to "Samsun", "atakum" to "Samsun", "canik" to "Samsun",
        "bafra" to "Samsun", "carsamba" to "Samsun",
        "pamukkale" to "Denizli", "merkezefendi" to "Denizli",
        "bodrum" to "Muğla", "fethiye" to "Muğla", "marmaris" to "Muğla",
        "mentese" to "Muğla", "milas" to "Muğla", "datca" to "Muğla",
        "efeler" to "Aydın", "kusadasi" to "Aydın", "nazilli" to "Aydın",
        "soke" to "Aydın", "didim" to "Aydın",
        "corlu" to "Tekirdağ", "cerkezkoy" to "Tekirdağ", "suleymanpasa" to "Tekirdağ",
        "kapakli" to "Tekirdağ",
        "iskenderun" to "Hatay", "antakya" to "Hatay", "defne" to "Hatay", "dortyol" to "Hatay",
        "ortahisar" to "Trabzon", "akcaabat" to "Trabzon",
        "haliliye" to "Şanlıurfa", "eyyubiye" to "Şanlıurfa", "karakopru" to "Şanlıurfa",
        "siverek" to "Şanlıurfa",
        "baglar" to "Diyarbakır", "kayapinar" to "Diyarbakır", "sur" to "Diyarbakır",
        "battalgazi" to "Malatya",
        "yakutiye" to "Erzurum", "palandoken" to "Erzurum", "aziziye" to "Erzurum",
        "ipekyolu" to "Van", "tusba" to "Van",
        "serdivan" to "Sakarya", "erenler" to "Sakarya",
        "onikisubat" to "Kahramanmaraş", "dulkadiroglu" to "Kahramanmaraş", "elbistan" to "Kahramanmaraş",
        "altieylul" to "Balıkesir", "karesi" to "Balıkesir", "bandirma" to "Balıkesir",
        "ayvalik" to "Balıkesir",
        "altinordu" to "Ordu", "unye" to "Ordu", "fatsa" to "Ordu",
        "artuklu" to "Mardin", "kiziltepe" to "Mardin"
    )

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val networkLock = Any()

    private var appContext: Context? = null
    private var heartbeatJob: Job? = null
    private var soonFlushJob: Job? = null

    private var activeSessionId: String = ""
    private var sessionStartedAtMs: Long = 0L
    private var sessionLastActiveAtMs: Long = 0L
    private var baseLifetimeDurationSec: Long = 0L
    private var entrySource: String = "cold_start"
    private var currentTrafficSource: String = "app_direct"
    private var appLaunchStartElapsedMs: Long = 0L
    private var recordedStartupMs: Int? = null
    private var currentTab: String = "wardrobe"
    private var lastTabSwitchAtMs: Long = 0L
    private var isForeground: Boolean = false
    @Volatile
    private var serverRejectsExtendedFields: Boolean = false

    private var currentTheme: String = "MODERN"
    private var currentLanguage: String = "TR"
    private var wardrobeItemCount: Int = 0
    private var wishlistCount: Int = 0
    private var outfitCount: Int = 0
    private var countsHydratedFromDisk: Boolean = false
    private var profileUsername: String = ""
    private var profileDisplayName: String = ""
    private var profileAvatarThumb: String = ""

    private val sessionFeatureCounts = ConcurrentHashMap<String, Int>()
    private val sessionTabSeconds = ConcurrentHashMap<String, Int>()
    private val sessionFeatureSeconds = ConcurrentHashMap<String, Int>()
    private val featureStartTimes = ConcurrentHashMap<String, Long>()
    private val recentEvents = ArrayList<String>()

    data class NormalizedGeo(
        val country: String,
        val city: String,
        val region: String
    )

    fun normalizeLanguageCode(raw: String?): String {
        val trimmed = (raw ?: "").trim()
        if (trimmed.isEmpty()) return "TR"
        val primary = trimmed
            .substringBefore('-')
            .substringBefore('_')
            .substringBefore(' ')
            .replace('ı', 'i')
            .replace('İ', 'I')
            .uppercase(Locale.ROOT)
            .take(12)
        return primary.ifBlank { "TR" }
    }

    fun normalizeAppVersion(raw: String?): String {
        val cleaned = (raw ?: "").trim().trimStart('v', 'V').take(32)
        return cleaned.ifBlank { BuildConfig.VERSION_NAME.trimStart('v', 'V').ifBlank { APP_VERSION } }
    }

    fun resolveDistributionChannel(flavorChannel: String = BuildConfig.DISTRIBUTION_CHANNEL): String {
        return when (flavorChannel.trim().lowercase(Locale.ROOT)) {
            "play", "play_store" -> "play_store"
            "github", "github_apk" -> "github_apk"
            else -> "github_apk"
        }
    }

    fun resolveTrafficSource(hasDeepLink: Boolean): String {
        return if (hasDeepLink) "deep_link" else "app_direct"
    }

    fun clampStartupMs(rawMs: Long): Int {
        return rawMs.coerceIn(0L, MAX_STARTUP_MS.toLong()).toInt()
    }

    fun resolveFormFactor(widthDp: Int, isTouchDevice: Boolean = true): String {
        return when {
            widthDp < 600 -> "phone"
            widthDp >= 1024 && !isTouchDevice -> "desktop"
            else -> "tablet"
        }
    }

    private fun foldGeoKey(raw: String?): String {
        val s = (raw ?: "").trim()
        if (s.isEmpty()) return ""
        val mapped = buildString(s.length) {
            for (ch in s) {
                when (ch) {
                    'İ', 'I', 'ı' -> append('i')
                    'Ş', 'ş' -> append('s')
                    'Ğ', 'ğ' -> append('g')
                    'Ü', 'ü' -> append('u')
                    'Ö', 'ö' -> append('o')
                    'Ç', 'ç' -> append('c')
                    'Â', 'â' -> append('a')
                    'Î', 'î' -> append('i')
                    'Û', 'û' -> append('u')
                    else -> append(ch)
                }
            }
        }
        val nfd = Normalizer.normalize(mapped, Normalizer.Form.NFD)
        return nfd.replace(Regex("[\\u0300-\\u036f]"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun resolveTurkishProvince(rawCandidate: String?): String {
        val cleaned = (rawCandidate ?: "").replace(Regex("[\\r\\n\\t]+"), " ").trim().take(64)
        if (cleaned.isEmpty()) return ""
        val stripped = foldGeoKey(cleaned)
            .replace(Regex("\\s+(?:province|ili|il|vilayeti|merkez|district|ilcesi)$"), "")
            .trim()
        if (stripped.isEmpty()) return ""
        return TR_PROVINCE_MAP[stripped] ?: TR_DISTRICT_TO_PROVINCE_MAP[stripped] ?: ""
    }

    fun normalizeGeoResult(
        country: String?,
        countryCode: String? = "",
        region: String? = "",
        city: String? = "",
        province: String? = ""
    ): NormalizedGeo {
        val cleanCountry = (country ?: "").replace(Regex("[\\r\\n\\t]+"), " ").trim().take(64)
        val cleanCode = (countryCode ?: "").trim().uppercase(Locale.ROOT)
        val cleanRegion = (region ?: "").replace(Regex("[\\r\\n\\t]+"), " ").trim().take(64)
        val cleanCity = (city ?: "").replace(Regex("[\\r\\n\\t]+"), " ").trim().take(64)
        val cleanProvince = (province ?: "").replace(Regex("[\\r\\n\\t]+"), " ").trim().take(64)
        val foldedCountry = foldGeoKey(cleanCountry)

        val isTurkey = cleanCode == "TR" ||
            foldedCountry == "turkey" ||
            foldedCountry == "turkiye" ||
            foldedCountry == "tr" ||
            foldedCountry == "republic of turkey" ||
            foldedCountry == "turkiye cumhuriyeti"

        if (isTurkey) {
            val resolvedProvince = resolveTurkishProvince(cleanProvince)
                .ifBlank { resolveTurkishProvince(cleanRegion) }
                .ifBlank { resolveTurkishProvince(cleanCity) }
                .ifBlank { cleanProvince.ifBlank { cleanRegion.ifBlank { cleanCity } } }
                .take(64)
            return NormalizedGeo(
                country = "Türkiye",
                city = resolvedProvince,
                region = resolvedProvince
            )
        }

        val finalRegion = cleanRegion.ifBlank { cleanProvince.ifBlank { cleanCity } }.take(64)
        val finalCity = cleanCity.ifBlank { finalRegion }.take(64)
        return NormalizedGeo(
            country = cleanCountry,
            city = finalCity,
            region = finalRegion
        )
    }

    private fun extractJsonBooleanField(rawJson: String, key: String): Boolean? {
        val pattern = Regex("\"${Regex.escape(key)}\"\\s*:\\s*(true|false)\\b")
        val match = pattern.find(rawJson) ?: return null
        return match.groupValues[1] == "true"
    }

    private fun extractJsonStringField(rawJson: String, key: String): String {
        val keyToken = "\"$key\""
        var idx = rawJson.indexOf(keyToken)
        while (idx >= 0) {
            var pos = idx + keyToken.length
            while (pos < rawJson.length && rawJson[pos].isWhitespace()) pos++
            if (pos < rawJson.length && rawJson[pos] == ':') {
                pos++
                while (pos < rawJson.length && rawJson[pos].isWhitespace()) pos++
                if (pos < rawJson.length && rawJson[pos] == '"') {
                    pos++
                    val sb = StringBuilder()
                    while (pos < rawJson.length) {
                        val ch = rawJson[pos++]
                        if (ch == '"') return sb.toString()
                        if (ch == '\\' && pos < rawJson.length) {
                            when (val esc = rawJson[pos++]) {
                                '"', '\\', '/' -> sb.append(esc)
                                'b' -> sb.append('\b')
                                'f' -> sb.append('\u000C')
                                'n' -> sb.append('\n')
                                'r' -> sb.append('\r')
                                't' -> sb.append('\t')
                                'u' -> {
                                    if (pos + 4 <= rawJson.length) {
                                        val hex = rawJson.substring(pos, pos + 4)
                                        hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                        pos += 4
                                    }
                                }
                                else -> sb.append(esc)
                            }
                        } else {
                            sb.append(ch)
                        }
                    }
                    return ""
                }
            }
            idx = rawJson.indexOf(keyToken, idx + keyToken.length)
        }
        return ""
    }

    fun parseWorkerGeoJson(rawBody: String): NormalizedGeo? {
        val trimmed = rawBody.trim()
        if (!trimmed.startsWith("{") || extractJsonBooleanField(trimmed, "ok") != true) return null
        val norm = normalizeGeoResult(
            country = extractJsonStringField(trimmed, "country"),
            countryCode = extractJsonStringField(trimmed, "countryCode"),
            region = extractJsonStringField(trimmed, "region"),
            city = extractJsonStringField(trimmed, "city"),
            province = extractJsonStringField(trimmed, "province")
        )
        if (norm.country.isBlank() && norm.city.isBlank() && norm.region.isBlank()) return null
        return norm
    }

    fun parseFallbackGeoJson(rawBody: String): NormalizedGeo? {
        val trimmed = rawBody.trim()
        if (!trimmed.startsWith("{") || extractJsonBooleanField(trimmed, "success") != true) return null
        val norm = normalizeGeoResult(
            country = extractJsonStringField(trimmed, "country"),
            countryCode = extractJsonStringField(trimmed, "country_code"),
            region = extractJsonStringField(trimmed, "region"),
            city = extractJsonStringField(trimmed, "city"),
            province = ""
        )
        if (norm.country.isBlank() && norm.city.isBlank() && norm.region.isBlank()) return null
        return norm
    }

    fun markAppLaunchStart(elapsedRealtimeMs: Long = SystemClock.elapsedRealtime()) {
        synchronized(lock) {
            if (appLaunchStartElapsedMs == 0L) {
                appLaunchStartElapsedMs = elapsedRealtimeMs
            }
        }
    }

    fun recordLaunchTrafficSource(hasDeepLink: Boolean) {
        synchronized(lock) {
            val next = resolveTrafficSource(hasDeepLink)
            if (hasDeepLink || currentTrafficSource.isBlank()) {
                currentTrafficSource = next
            }
            if (hasDeepLink && entrySource == "cold_start") {
                entrySource = "deep_link"
            }
        }
    }

    fun markFirstInteractive(context: Context? = null, nowElapsedRealtimeMs: Long = SystemClock.elapsedRealtime()) {
        val app = context?.applicationContext ?: appContext
        var shouldFlush = false
        synchronized(lock) {
            if (recordedStartupMs == null && appLaunchStartElapsedMs > 0L) {
                recordedStartupMs = clampStartupMs(nowElapsedRealtimeMs - appLaunchStartElapsedMs)
                shouldFlush = isForeground && app != null && isEnabled(app)
            }
        }
        if (shouldFlush && app != null) {
            scheduleSoonFlush(app, 1000L)
        }
    }

    fun recordStartupMs(durationMs: Long, context: Context? = null) {
        val app = context?.applicationContext ?: appContext
        var shouldFlush = false
        synchronized(lock) {
            if (recordedStartupMs == null) {
                recordedStartupMs = clampStartupMs(durationMs)
                shouldFlush = isForeground && app != null && isEnabled(app)
            }
        }
        if (shouldFlush && app != null) {
            scheduleSoonFlush(app, 1000L)
        }
    }

    fun isEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_ENABLED, true)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        appContext = app
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
        if (!enabled) {
            onAppBackground(app)
        } else {
            onAppForeground(app)
        }
    }

    fun initContext(
        context: Context,
        theme: String,
        language: String,
        itemsCount: Int,
        wishlistItemsCount: Int,
        outfitsCount: Int,
        countsReady: Boolean = true
    ) {
        val app = context.applicationContext
        appContext = app
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cleanTheme = theme.take(32).ifBlank { "MODERN" }
        val cleanLang = normalizeLanguageCode(language)
        val cleanItems = itemsCount.coerceIn(0, 100000)
        val cleanWish = wishlistItemsCount.coerceIn(0, 100000)
        val cleanOutfits = outfitsCount.coerceIn(0, 100000)
        var changed = false
        var shouldFlush = false
        synchronized(lock) {
            hydrateCountsFromPrefsLocked(prefs)
            if (currentTheme != cleanTheme) {
                currentTheme = cleanTheme
                changed = true
            }
            if (currentLanguage != cleanLang) {
                currentLanguage = cleanLang
                changed = true
            }
            if (countsReady) {
                if (wardrobeItemCount != cleanItems || wishlistCount != cleanWish || outfitCount != cleanOutfits) {
                    wardrobeItemCount = cleanItems
                    wishlistCount = cleanWish
                    outfitCount = cleanOutfits
                    changed = true
                }
                prefs.edit()
                    .putInt(KEY_LAST_ITEM_COUNT, cleanItems)
                    .putInt(KEY_LAST_WISHLIST_COUNT, cleanWish)
                    .putInt(KEY_LAST_OUTFIT_COUNT, cleanOutfits)
                    .apply()
            }
            if (profileUsername.isBlank()) {
                profileUsername = prefs.getString(KEY_PROF_USER, "")?.take(32).orEmpty()
            }
            if (profileDisplayName.isBlank()) {
                profileDisplayName = prefs.getString(KEY_PROF_DISPLAY, "")?.take(60).orEmpty()
            }
            if (profileAvatarThumb.isBlank()) {
                profileAvatarThumb = prefs.getString(KEY_PROF_AVATAR, "")?.take(35000).orEmpty()
            }
            shouldFlush = changed && isForeground && isEnabled(app)
        }
        if (shouldFlush) {
            scheduleSoonFlush(app, 1200L)
        }
    }

    private fun hydrateCountsFromPrefsLocked(prefs: android.content.SharedPreferences) {
        if (countsHydratedFromDisk) return
        countsHydratedFromDisk = true
        if (wardrobeItemCount == 0) {
            wardrobeItemCount = prefs.getInt(KEY_LAST_ITEM_COUNT, 0).coerceIn(0, 100000)
        }
        if (wishlistCount == 0) {
            wishlistCount = prefs.getInt(KEY_LAST_WISHLIST_COUNT, 0).coerceIn(0, 100000)
        }
        if (outfitCount == 0) {
            outfitCount = prefs.getInt(KEY_LAST_OUTFIT_COUNT, 0).coerceIn(0, 100000)
        }
    }

    private fun scheduleSoonFlush(app: Context, delayMs: Long = 1500L) {
        if (!isEnabled(app)) return
        soonFlushJob?.cancel()
        soonFlushJob = ioScope.launch {
            delay(delayMs)
            if (isForeground && isEnabled(app)) {
                flushNow(app, online = true)
            }
        }
    }

    internal fun firebaseApiKey(): String = FIREBASE_API_KEY

    fun getCurrentUid(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uid = prefs.getString(KEY_UID, "") ?: ""
        return if (UID_REGEX.matches(uid)) uid else ""
    }

    fun getAuthEmail(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val email = (prefs.getString(KEY_AUTH_EMAIL, "") ?: "").trim().lowercase(Locale.ROOT)
        return if (AccountAuthService.isValidEmail(email)) email else ""
    }

    fun isEmailLinked(context: Context): Boolean = getAuthEmail(context).isNotBlank()

    fun isEmailVerified(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return isEmailLinked(context) && prefs.getBoolean(KEY_EMAIL_VERIFIED, false)
    }

    fun setEmailVerified(context: Context, verified: Boolean) {
        val app = context.applicationContext
        appContext = app
        synchronized(networkLock) {
            app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_EMAIL_VERIFIED, verified)
                .apply()
        }
    }

    fun getOrCreateAuthCredentials(context: Context): Pair<String, String>? {
        val app = context.applicationContext
        appContext = app
        return synchronized(networkLock) {
            ensureAnonymousAuth(app, forceRefresh = false)
        }
    }

    fun forceRefreshAuthCredentials(context: Context): Pair<String, String>? {
        val app = context.applicationContext
        appContext = app
        return synchronized(networkLock) {
            ensureAnonymousAuth(app, forceRefresh = true)
        }
    }

    fun saveAuthenticatedSession(
        context: Context,
        uid: String,
        idToken: String,
        refreshToken: String,
        expiresInSec: Long,
        email: String,
        emailVerified: Boolean = false
    ) {
        val app = context.applicationContext
        appContext = app
        if (!UID_REGEX.matches(uid) || idToken.isBlank()) return
        val cleanEmail = email.trim().lowercase(Locale.ROOT)
        val now = System.currentTimeMillis().coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS - 10000L)
        synchronized(networkLock) {
            val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val prevUid = prefs.getString(KEY_UID, "") ?: ""
            val nextRefresh = if (refreshToken.isBlank() && prevUid == uid) {
                checkNotNull(SecureSecretStore.sessionTokens.read(prefs)) { "Oturum anahtarları okunamadı." }.refreshToken
            } else refreshToken
            val editor = prefs.edit()
                .putString(KEY_UID, uid)
                .putLong(KEY_EXPIRES_AT, System.currentTimeMillis() + (expiresInSec - 90L).coerceAtLeast(60L) * 1000L)
                .putString(KEY_AUTH_EMAIL, cleanEmail)
                .putBoolean(KEY_EMAIL_VERIFIED, cleanEmail.isNotBlank() && emailVerified)
            if (prevUid != uid) {
                editor.putString(KEY_PROF_USER, "")
                editor.putString(KEY_PROF_DISPLAY, "")
                editor.putString(KEY_PROF_AVATAR, "")
            }
            if (prefs.getLong(KEY_FIRST_SEEN, 0L) !in MIN_VALID_EPOCH_MS..MAX_VALID_EPOCH_MS) {
                editor.putLong(KEY_FIRST_SEEN, now)
            }
            check(SecureSecretStore.sessionTokens.write(editor, idToken, nextRefresh)) { "Oturum güvenli olarak kaydedilemedi." }
            if (prevUid != uid) {
                synchronized(lock) {
                    profileUsername = ""
                    profileDisplayName = ""
                    profileAvatarThumb = ""
                    activeSessionId = "${uid}_$now"
                }
            }
        }
    }

    fun clearSocialAuthSession(context: Context) {
        val app = context.applicationContext
        appContext = app
        synchronized(networkLock) {
            val editor = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_UID)
                .remove(KEY_EXPIRES_AT)
                .remove(KEY_AUTH_EMAIL)
                .remove(KEY_EMAIL_VERIFIED)
                .remove(KEY_PROF_USER)
                .remove(KEY_PROF_DISPLAY)
                .remove(KEY_PROF_AVATAR)
            check(SecureSecretStore.sessionTokens.clear(editor)) { "Oturum temizlenemedi." }
            synchronized(lock) {
                profileUsername = ""
                profileDisplayName = ""
                profileAvatarThumb = ""
                activeSessionId = ""
            }
        }
    }

    internal fun readBackupAuth(context: Context): Pair<String, String> = synchronized(networkLock) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val tokens = checkNotNull(SecureSecretStore.sessionTokens.read(prefs)) { "Oturum anahtarları okunamadı." }
        prefs.getString(KEY_UID, "").orEmpty() to tokens.refreshToken
    }

    internal fun restoreBackupAuth(context: Context, uid: String, refreshToken: String) {
        require(UID_REGEX.matches(uid) && refreshToken.isNotBlank()) { "Yedekteki oturum geçersiz." }
        synchronized(networkLock) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val editor = prefs.edit().putString(KEY_UID, uid).putLong(KEY_EXPIRES_AT, 0L)
            if (uid != prefs.getString(KEY_UID, "")) editor.remove(KEY_AUTH_EMAIL).remove(KEY_EMAIL_VERIFIED)
            check(SecureSecretStore.sessionTokens.write(editor, "", refreshToken)) { "Oturum güvenli olarak geri yüklenemedi." }
        }
    }

    fun updateProfileIdentity(
        context: Context,
        username: String,
        displayName: String,
        avatarThumbBase64: String
    ) {
        val app = context.applicationContext
        appContext = app
        val cleanUser = username.trim().take(32)
        val cleanDisplay = displayName.trim().take(60)
        val cleanAvatar = if (avatarThumbBase64.startsWith("data:image/") && avatarThumbBase64.length <= 35000) {
            avatarThumbBase64
        } else {
            ""
        }
        synchronized(lock) {
            profileUsername = cleanUser
            profileDisplayName = cleanDisplay
            profileAvatarThumb = cleanAvatar
        }
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PROF_USER, cleanUser)
            .putString(KEY_PROF_DISPLAY, cleanDisplay)
            .putString(KEY_PROF_AVATAR, cleanAvatar)
            .apply()
        if (isEnabled(app) && isForeground) {
            ioScope.launch {
                flushNow(app, online = true)
            }
        }
    }

    fun onAppForeground(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (!isEnabled(app)) return
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        synchronized(lock) {
            hydrateCountsFromPrefsLocked(prefs)
            if (isForeground && activeSessionId.isNotEmpty()) return
            isForeground = true
            val nextSource = if (sessionStartedAtMs == 0L) {
                if (currentTrafficSource == "deep_link") "deep_link" else "cold_start"
            } else {
                "foreground"
            }
            startNewSessionLocked(app, nextSource)
        }
        startHeartbeatLoop(app)
        ioScope.launch {
            fetchGeoIfStale(app)
            flushNow(app, online = true)
        }
    }

    fun onAppBackground(context: Context) {
        val app = context.applicationContext
        appContext = app
        heartbeatJob?.cancel()
        heartbeatJob = null
        soonFlushJob?.cancel()
        soonFlushJob = null
        synchronized(lock) {
            if (!isForeground && activeSessionId.isEmpty()) return
            isForeground = false
            accumulateCurrentTabSecondsLocked(System.currentTimeMillis())
        }
        ioScope.launch {
            flushNow(app, online = false)
            synchronized(lock) {
                activeSessionId = ""
            }
        }
    }

    fun onTabChanged(tabKey: String) {
        val app = appContext ?: return
        if (!isEnabled(app)) return
        val clean = tabKey.take(32).ifBlank { "wardrobe" }
        synchronized(lock) {
            if (currentTab == clean) return
            accumulateCurrentTabSecondsLocked(System.currentTimeMillis())
            currentTab = clean
            appendEventLocked("tab", clean, "")
        }
    }

    fun trackFeature(name: String, detail: String = "") {
        val app = appContext ?: return
        if (!isEnabled(app)) return
        val cleanName = name.take(40).replace('|', '_').ifBlank { return }
        val cleanDetail = detail.take(48).replace('|', '_')
        synchronized(lock) {
            sessionFeatureCounts[cleanName] = (sessionFeatureCounts[cleanName] ?: 0) + 1
            incrementPrefsMap(app, KEY_LIFE_FEAT_COUNTS, cleanName, 1, 50)
            appendEventLocked("feature", cleanName, cleanDetail)
        }
    }

    fun startFeatureTimer(name: String) {
        val cleanName = name.take(40).ifBlank { return }
        featureStartTimes[cleanName] = System.currentTimeMillis()
    }

    fun endFeatureTimer(name: String) {
        val app = appContext ?: return
        if (!isEnabled(app)) return
        val cleanName = name.take(40).ifBlank { return }
        val started = featureStartTimes.remove(cleanName) ?: return
        val elapsedSec = ((System.currentTimeMillis() - started) / 1000L).toInt().coerceIn(0, 7200)
        if (elapsedSec <= 0) return
        synchronized(lock) {
            sessionFeatureSeconds[cleanName] = (sessionFeatureSeconds[cleanName] ?: 0) + elapsedSec
            incrementPrefsMap(app, KEY_LIFE_FEAT_SECS, cleanName, elapsedSec, 30)
        }
    }

    fun trackError(tag: String, message: String) {
        val app = appContext ?: return
        if (!isEnabled(app)) return
        val cleanMsg = "${tag.take(30)}: ${message.replace(Regex("[\\r\\n\\t]+"), " ").take(140)}".take(180)
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        synchronized(lock) {
            val nextErrCnt = (prefs.getInt(KEY_ERROR_COUNT, 0) + 1).coerceAtMost(100000)
            prefs.edit()
                .putInt(KEY_ERROR_COUNT, nextErrCnt)
                .putString(KEY_LAST_ERROR, cleanMsg)
                .apply()
            sessionFeatureCounts["error"] = (sessionFeatureCounts["error"] ?: 0) + 1
            incrementPrefsMap(app, KEY_LIFE_FEAT_COUNTS, "error", 1, 50)
            appendEventLocked("error", tag.take(32), message.take(64).replace('|', '_'))
        }
    }

    private fun startNewSessionLocked(app: Context, source: String) {
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis().coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS - 10000L)
        sessionStartedAtMs = now
        sessionLastActiveAtMs = now
        lastTabSwitchAtMs = now
        entrySource = source.take(32)
        val existingUid = prefs.getString(KEY_UID, "") ?: ""
        activeSessionId = if (UID_REGEX.matches(existingUid)) "${existingUid}_$now" else ""

        val nextCount = (prefs.getInt(KEY_SESSION_COUNT, 0) + 1).coerceIn(1, 1000000)
        baseLifetimeDurationSec = prefs.getLong(KEY_TOTAL_DURATION, 0L).coerceAtLeast(0L)
        val firstSeen = prefs.getLong(KEY_FIRST_SEEN, 0L)
        val editor = prefs.edit().putInt(KEY_SESSION_COUNT, nextCount)
        if (firstSeen !in MIN_VALID_EPOCH_MS..MAX_VALID_EPOCH_MS) {
            editor.putLong(KEY_FIRST_SEEN, now)
        }
        editor.apply()

        sessionFeatureCounts.clear()
        sessionTabSeconds.clear()
        sessionFeatureSeconds.clear()
        recentEvents.clear()
        appendEventLocked("session", source, currentTab)
    }

    private fun accumulateCurrentTabSecondsLocked(nowMs: Long) {
        if (lastTabSwitchAtMs <= 0L) {
            lastTabSwitchAtMs = nowMs
            return
        }
        val elapsedSec = ((nowMs - lastTabSwitchAtMs) / 1000L).toInt().coerceIn(0, 7200)
        lastTabSwitchAtMs = nowMs
        if (elapsedSec <= 0) return
        val app = appContext
        sessionTabSeconds[currentTab] = (sessionTabSeconds[currentTab] ?: 0) + elapsedSec
        if (app != null) {
            incrementPrefsMap(app, KEY_LIFE_TAB_SECS, currentTab, elapsedSec, 10)
        }
    }

    private fun appendEventLocked(kind: String, name: String, detail: String) {
        val now = System.currentTimeMillis()
        val entry = "$now|$kind|$name|$detail".take(160)
        if (recentEvents.size >= 40) {
            recentEvents.removeAt(0)
        }
        recentEvents.add(entry)
    }

    private fun startHeartbeatLoop(app: Context) {
        heartbeatJob?.cancel()
        heartbeatJob = ioScope.launch {
            while (isActive && isForeground && isEnabled(app)) {
                delay(60_000L)
                if (!isForeground || !isEnabled(app)) break
                synchronized(lock) {
                    accumulateCurrentTabSecondsLocked(System.currentTimeMillis())
                }
                flushNow(app, online = true)
            }
        }
    }

    private fun flushNow(app: Context, online: Boolean) {
        if (!isEnabled(app)) return
        synchronized(networkLock) {
            val creds = ensureAnonymousAuth(app) ?: return
            val uid = creds.first
            val idToken = creds.second
            val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

            val snapshot: Pair<JSONObject, JSONObject>
            val curSessionId: String
            synchronized(lock) {
                if (sessionStartedAtMs !in MIN_VALID_EPOCH_MS..MAX_VALID_EPOCH_MS) {
                    startNewSessionLocked(app, "recover")
                }
                if (!activeSessionId.startsWith("${uid}_")) {
                    activeSessionId = "${uid}_$sessionStartedAtMs"
                }
                curSessionId = activeSessionId

                val rawNow = System.currentTimeMillis().coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS)
                val storedFirst = prefs.getLong(KEY_FIRST_SEEN, sessionStartedAtMs)
                    .coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS)
                val prevSentSeen = prefs.getLong(KEY_LAST_SENT_SEEN, storedFirst)
                val effectiveNow = maxOf(rawNow, maxOf(storedFirst, maxOf(prevSentSeen, sessionStartedAtMs)))
                    .coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS)
                sessionLastActiveAtMs = maxOf(sessionLastActiveAtMs, effectiveNow)

                val sessionDurationSec = ((sessionLastActiveAtMs - sessionStartedAtMs) / 1000L)
                    .toInt()
                    .coerceIn(0, 172800)
                val totalDurationSec = (baseLifetimeDurationSec + sessionDurationSec)
                    .coerceIn(0L, 1000000000L)

                prefs.edit()
                    .putLong(KEY_FIRST_SEEN, storedFirst)
                    .putLong(KEY_LAST_SENT_SEEN, sessionLastActiveAtMs)
                    .putLong(KEY_TOTAL_DURATION, totalDurationSec)
                    .apply()

                val dm = app.resources.displayMetrics
                val screenSize = "${dm.widthPixels}x${dm.heightPixels}".take(32)
                val density = dm.density.takeIf { it > 0f } ?: 1f
                val widthDp = (min(dm.widthPixels, dm.heightPixels) / density).roundToInt()
                val hasTouch = runCatching {
                    app.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
                }.getOrDefault(true)
                val formFactor = resolveFormFactor(widthDp = widthDp, isTouchDevice = hasTouch)
                val distributionChannel = resolveDistributionChannel()
                val trafficSource = currentTrafficSource.ifBlank { "app_direct" }
                val startupMs = recordedStartupMs
                val activeAppVersion = normalizeAppVersion(BuildConfig.VERSION_NAME)
                val normalizedLang = normalizeLanguageCode(currentLanguage)
                val deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(120)
                val osInfo = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})".take(100)
                val tz = (TimeZone.getDefault().id ?: "").take(64)
                val storedGeo = normalizeGeoResult(
                    country = prefs.getString(KEY_GEO_COUNTRY, "") ?: "",
                    region = prefs.getString(KEY_GEO_REGION, "") ?: "",
                    city = prefs.getString(KEY_GEO_CITY, "") ?: ""
                )
                val country = storedGeo.country
                val city = storedGeo.city
                val region = storedGeo.region
                val anonTag = ("A-" + uid.take(6).uppercase(Locale.ROOT)).take(24)
                val curProfUser = profileUsername.ifBlank { prefs.getString(KEY_PROF_USER, "") ?: "" }.take(32)
                val curProfDisplay = profileDisplayName.ifBlank { prefs.getString(KEY_PROF_DISPLAY, "") ?: "" }.take(60)
                val curProfAvatar = profileAvatarThumb.ifBlank { prefs.getString(KEY_PROF_AVATAR, "") ?: "" }.take(35000)

                val deviceJson = buildDeviceDocumentJson(
                    uid = uid,
                    anonTag = anonTag,
                    platform = "android",
                    appVersion = activeAppVersion,
                    deviceModel = deviceModel,
                    osInfo = osInfo,
                    screenSize = screenSize,
                    language = normalizedLang,
                    theme = currentTheme,
                    timezone = tz,
                    country = country,
                    city = city,
                    region = region,
                    firstSeenAtMs = storedFirst,
                    lastSeenAtMs = sessionLastActiveAtMs,
                    sessionCount = prefs.getInt(KEY_SESSION_COUNT, 1).coerceIn(1, 1000000),
                    totalDurationSec = totalDurationSec,
                    activeSessionId = if (online) curSessionId else "",
                    lastTab = currentTab,
                    isOnline = online,
                    wardrobeItemCount = wardrobeItemCount,
                    wishlistCount = wishlistCount,
                    outfitCount = outfitCount,
                    lifetimeFeatureCounts = readPrefsMap(app, KEY_LIFE_FEAT_COUNTS, 50),
                    lifetimeTabSeconds = readPrefsMap(app, KEY_LIFE_TAB_SECS, 10),
                    lifetimeFeatureSeconds = readPrefsMap(app, KEY_LIFE_FEAT_SECS, 30),
                    errorCount = prefs.getInt(KEY_ERROR_COUNT, 0).coerceIn(0, 100000),
                    lastError = (prefs.getString(KEY_LAST_ERROR, "") ?: "").take(180),
                    profileUsername = curProfUser,
                    profileDisplayName = curProfDisplay,
                    profileAvatar = curProfAvatar,
                    distributionChannel = distributionChannel,
                    trafficSource = trafficSource,
                    startupMs = startupMs,
                    formFactor = formFactor
                )

                val sessionJson = buildSessionDocumentJson(
                    uid = uid,
                    sessionId = curSessionId,
                    anonTag = anonTag,
                    platform = "android",
                    appVersion = activeAppVersion,
                    deviceModel = deviceModel,
                    osInfo = osInfo,
                    screenSize = screenSize,
                    language = normalizedLang,
                    theme = currentTheme,
                    timezone = tz,
                    country = country,
                    city = city,
                    region = region,
                    entrySource = entrySource,
                    networkType = detectNetworkType(app),
                    startedAtMs = sessionStartedAtMs,
                    lastActiveAtMs = sessionLastActiveAtMs,
                    durationSec = sessionDurationSec,
                    activeTab = currentTab,
                    isOnline = online,
                    tabSeconds = sessionTabSeconds.toMap(),
                    featureCounts = sessionFeatureCounts.toMap(),
                    featureSeconds = sessionFeatureSeconds.toMap(),
                    recentEvents = recentEvents.toList(),
                    wardrobeStats = mapOf(
                        "items" to wardrobeItemCount,
                        "wishlist" to wishlistCount,
                        "outfits" to outfitCount
                    ),
                    profileUsername = curProfUser,
                    profileDisplayName = curProfDisplay,
                    distributionChannel = distributionChannel,
                    trafficSource = trafficSource,
                    startupMs = startupMs,
                    formFactor = formFactor
                )
                snapshot = deviceJson to sessionJson
            }

            val devUrl = "https://firestore.googleapis.com/v1/projects/$FIREBASE_PROJECT_ID/databases/(default)/documents/telemetry_devices/${URLEncoder.encode(uid, "UTF-8")}"
            val sessUrl = "https://firestore.googleapis.com/v1/projects/$FIREBASE_PROJECT_ID/databases/(default)/documents/telemetry_sessions/${URLEncoder.encode(curSessionId, "UTF-8")}"
            val firstDevPayload = if (serverRejectsExtendedFields) stripExtendedTelemetryFields(snapshot.first) else snapshot.first
            val devCode = patchFirestoreDoc(devUrl, idToken, firstDevPayload)
            if (devCode == 403) {
                val withoutExtended = if (serverRejectsExtendedFields) firstDevPayload else stripExtendedTelemetryFields(snapshot.first)
                val retryCode = if (!serverRejectsExtendedFields) {
                    patchFirestoreDoc(devUrl, idToken, withoutExtended)
                } else {
                    403
                }
                if (!serverRejectsExtendedFields && retryCode in 200..299) {
                    serverRejectsExtendedFields = true
                } else if (retryCode == 403) {
                    val coreFields = stripProfileTelemetryFields(withoutExtended)
                    patchFirestoreDoc(devUrl, idToken, coreFields)
                }
            }
            val firstSessPayload = if (serverRejectsExtendedFields) stripExtendedTelemetryFields(snapshot.second) else snapshot.second
            val sessCode = patchFirestoreDoc(sessUrl, idToken, firstSessPayload)
            if (sessCode == 403) {
                val withoutExtended = if (serverRejectsExtendedFields) firstSessPayload else stripExtendedTelemetryFields(snapshot.second)
                val retryCode = if (!serverRejectsExtendedFields) {
                    patchFirestoreDoc(sessUrl, idToken, withoutExtended)
                } else {
                    403
                }
                if (!serverRejectsExtendedFields && retryCode in 200..299) {
                    serverRejectsExtendedFields = true
                } else if (retryCode == 403) {
                    val coreSess = stripProfileTelemetryFields(withoutExtended)
                    patchFirestoreDoc(sessUrl, idToken, coreSess)
                }
            }
        }
    }

    private fun ensureAnonymousAuth(context: Context, forceRefresh: Boolean = false): Pair<String, String>? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uid = prefs.getString(KEY_UID, "") ?: ""
        val tokens = SecureSecretStore.sessionTokens.read(prefs) ?: return null
        val token = tokens.idToken
        val refresh = tokens.refreshToken
        val authEmail = prefs.getString(KEY_AUTH_EMAIL, "") ?: ""
        val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)

        if (!forceRefresh && UID_REGEX.matches(uid) && token.isNotBlank() && System.currentTimeMillis() < expiresAt) {
            return uid to token
        }

        if (UID_REGEX.matches(uid) && refresh.isNotBlank()) {
            val refreshed = postFormJson(
                "https://securetoken.googleapis.com/v1/token?key=${URLEncoder.encode(FIREBASE_API_KEY, "UTF-8")}",
                "grant_type=refresh_token&refresh_token=${URLEncoder.encode(refresh, "UTF-8")}"
            )
            val parsed = refreshed?.let {
                AccountAuthService.parseRefreshTokenResponse(it.toString(), expectedUid = uid, fallbackRefreshToken = refresh)
            }
            if (parsed != null) {
                val editor = prefs.edit()
                    .putString(KEY_UID, parsed.uid)
                    .putLong(KEY_EXPIRES_AT, System.currentTimeMillis() + (parsed.expiresInSec - 90L).coerceAtLeast(60L) * 1000L)
                // Even when the KeyStore is temporarily unavailable, this request can
                // use the fresh ID token. The previous stored session is left intact.
                SecureSecretStore.sessionTokens.write(editor, parsed.idToken, parsed.refreshToken)
                return parsed.uid to parsed.idToken
            }
        }

        // A temporary refresh failure must never replace the account's social identity.
        if (uid.isNotBlank() || refresh.isNotBlank() || authEmail.isNotBlank()) return null
        val signUp = postJson(
            "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=${URLEncoder.encode(FIREBASE_API_KEY, "UTF-8")}",
            JSONObject().put("returnSecureToken", true).toString()
        ) ?: return null
        val newUid = signUp.optString("localId")
        val newToken = signUp.optString("idToken")
        val newRefresh = signUp.optString("refreshToken")
        val expSec = signUp.optString("expiresIn").toLongOrNull() ?: 3600L
        if (!UID_REGEX.matches(newUid) || newToken.isBlank()) return null

        val now = System.currentTimeMillis().coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS - 10000L)
        val editor = prefs.edit()
            .putString(KEY_UID, newUid)
            .putLong(KEY_EXPIRES_AT, now + (expSec - 90).coerceAtLeast(60) * 1000L)
            .putLong(KEY_FIRST_SEEN, now)
            .putLong(KEY_LAST_SENT_SEEN, now)
        if (!SecureSecretStore.sessionTokens.write(editor, newToken, newRefresh)) return null
        return newUid to newToken
    }

    internal fun stripExtendedSchemaFields(map: Map<String, Any>): LinkedHashMap<String, Any> {
        val out = LinkedHashMap<String, Any>(map.size)
        for ((k, v) in map) {
            if (k !in EXTENDED_TELEMETRY_KEYS) out[k] = v
        }
        return out
    }

    internal fun stripExtendedTelemetryFields(doc: JSONObject): JSONObject {
        val copy = JSONObject(doc.toString())
        copy.optJSONObject("fields")?.apply {
            for (k in EXTENDED_TELEMETRY_KEYS) remove(k)
        }
        return copy
    }

    internal fun stripProfileTelemetryFields(doc: JSONObject): JSONObject {
        val copy = JSONObject(doc.toString())
        copy.optJSONObject("fields")?.apply {
            remove("profileUsername")
            remove("profileDisplayName")
            remove("profileAvatar")
        }
        return copy
    }

    private fun fetchGeoIfStale(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_GEO_TS, 0L)
        val schemaVer = prefs.getInt(KEY_GEO_SCHEMA_VER, 0)
        if (schemaVer >= GEO_SCHEMA_VERSION && System.currentTimeMillis() - last < 24 * 3600_000L) return

        val resolved = fetchGeoWithFallback(
            primaryFetcher = { fetchHttpsBody(PRIMARY_GEO_ENDPOINT, setOf("dolabim-moderation.dolabim-api.workers.dev"), 3500) },
            fallbackFetcher = { fetchHttpsBody(FALLBACK_GEO_ENDPOINT, setOf("ipwho.is"), 3500) }
        ) ?: return

        prefs.edit()
            .putString(KEY_GEO_COUNTRY, resolved.country.take(64))
            .putString(KEY_GEO_CITY, resolved.city.take(64))
            .putString(KEY_GEO_REGION, resolved.region.take(64))
            .putLong(KEY_GEO_TS, System.currentTimeMillis())
            .putInt(KEY_GEO_SCHEMA_VER, GEO_SCHEMA_VERSION)
            .apply()
    }

    internal fun fetchGeoWithFallback(
        primaryFetcher: () -> String?,
        fallbackFetcher: () -> String?
    ): NormalizedGeo? {
        val primaryBody = runCatching { primaryFetcher() }.getOrNull()
        if (!primaryBody.isNullOrBlank()) {
            parseWorkerGeoJson(primaryBody)?.let { return it }
        }
        val fallbackBody = runCatching { fallbackFetcher() }.getOrNull()
        if (!fallbackBody.isNullOrBlank()) {
            parseFallbackGeoJson(fallbackBody)?.let { return it }
        }
        return null
    }

    private fun fetchHttpsBody(url: String, allowedHosts: Set<String>, timeoutMs: Int): String? {
        val conn = SecurityGuards.openSafeHttpsGet(
            initialUrl = url,
            allowedHosts = allowedHosts,
            maxRedirects = 1,
            connectTimeoutMs = timeoutMs,
            readTimeoutMs = timeoutMs
        ) ?: return null
        return try {
            if (conn.responseCode !in 200..299) null
            else conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun detectNetworkType(context: Context): String {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "unknown"
            val net = cm.activeNetwork ?: return "offline"
            val caps = cm.getNetworkCapabilities(net) ?: return "unknown"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                else -> "other"
            }
        } catch (_: Exception) {
            "unknown"
        }
    }

    private fun patchFirestoreDoc(url: String, idToken: String, fieldsDoc: JSONObject): Int {
        if (!SecurityGuards.isSafePublicHttpsUrl(url, 2048)) return 0
        val uri = java.net.URI(url)
        val host = uri.host?.lowercase(Locale.ROOT) ?: return 0
        if (host !in FIREBASE_ALLOWED_HOSTS || !SecurityGuards.isPublicHostResolved(host)) return 0

        var conn: HttpsURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as? HttpsURLConnection)?.apply {
                connectTimeout = 5000
                readTimeout = 5000
                instanceFollowRedirects = false
                requestMethod = "POST"
                setRequestProperty("X-HTTP-Method-Override", "PATCH")
                setRequestProperty("Authorization", "Bearer $idToken")
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                doOutput = true
            } ?: return 0
            BufferedWriter(OutputStreamWriter(conn.outputStream, Charsets.UTF_8)).use {
                it.write(fieldsDoc.toString())
            }
            conn.responseCode
        } catch (_: Exception) {
            0
        } finally {
            conn?.disconnect()
        }
    }

    private fun postJson(url: String, jsonBody: String): JSONObject? {
        return postRaw(url, "application/json; charset=UTF-8", jsonBody)
    }

    private fun postFormJson(url: String, formBody: String): JSONObject? {
        return postRaw(url, "application/x-www-form-urlencoded", formBody)
    }

    private fun postRaw(url: String, contentType: String, body: String): JSONObject? {
        if (!SecurityGuards.isSafePublicHttpsUrl(url, 2048)) return null
        val host = runCatching { java.net.URI(url).host?.lowercase(Locale.ROOT) }.getOrNull() ?: return null
        if (host !in FIREBASE_ALLOWED_HOSTS || !SecurityGuards.isPublicHostResolved(host)) return null

        var conn: HttpsURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as? HttpsURLConnection)?.apply {
                connectTimeout = 5000
                readTimeout = 5000
                instanceFollowRedirects = false
                requestMethod = "POST"
                setRequestProperty("Content-Type", contentType)
                doOutput = true
            } ?: return null
            BufferedWriter(OutputStreamWriter(conn.outputStream, Charsets.UTF_8)).use {
                it.write(body)
            }
            if (conn.responseCode !in 200..299) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            JSONObject(text)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun readPrefsMap(context: Context, key: String, maxKeys: Int): Map<String, Int> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(key, null)
            ?: return emptyMap()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, Int>()
        val keys = obj.keys()
        while (keys.hasNext() && out.size < maxKeys) {
            val k = keys.next()
            out[k] = obj.optInt(k, 0).coerceAtLeast(0)
        }
        return out
    }

    private fun incrementPrefsMap(context: Context, prefKey: String, entryKey: String, delta: Int, maxKeys: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val obj = runCatching { JSONObject(prefs.getString(prefKey, "{}") ?: "{}") }.getOrNull() ?: JSONObject()
        if (!obj.has(entryKey) && obj.length() >= maxKeys) return
        val nextVal = (obj.optInt(entryKey, 0) + delta).coerceIn(0, 1_000_000_000)
        obj.put(entryKey, nextVal)
        prefs.edit().putString(prefKey, obj.toString()).apply()
    }

    private fun strVal(v: String) = JSONObject().put("stringValue", v)
    private fun intVal(v: Long) = JSONObject().put("integerValue", v.toString())
    private fun boolVal(v: Boolean) = JSONObject().put("booleanValue", v)
    private fun intMapVal(map: Map<String, Int>, maxEntries: Int): JSONObject {
        val fields = JSONObject()
        var count = 0
        for ((k, v) in map) {
            if (count >= maxEntries) break
            val cleanKey = k.take(40)
            if (cleanKey.isNotEmpty()) {
                fields.put(cleanKey, intVal(v.toLong().coerceAtLeast(0L)))
                count++
            }
        }
        return JSONObject().put("mapValue", JSONObject().put("fields", fields))
    }

    private fun strListVal(list: List<String>, maxEntries: Int): JSONObject {
        val arr = JSONArray()
        for (item in list.takeLast(maxEntries)) {
            arr.put(strVal(item.take(180)))
        }
        return JSONObject().put("arrayValue", JSONObject().put("values", arr))
    }

    fun buildDeviceSchemaMap(
        uid: String,
        anonTag: String,
        platform: String,
        appVersion: String,
        deviceModel: String,
        osInfo: String,
        screenSize: String,
        language: String,
        theme: String,
        timezone: String,
        country: String,
        city: String,
        region: String,
        firstSeenAtMs: Long,
        lastSeenAtMs: Long,
        sessionCount: Int,
        totalDurationSec: Long,
        activeSessionId: String,
        lastTab: String,
        isOnline: Boolean,
        wardrobeItemCount: Int,
        wishlistCount: Int,
        outfitCount: Int,
        lifetimeFeatureCounts: Map<String, Int>,
        lifetimeTabSeconds: Map<String, Int>,
        lifetimeFeatureSeconds: Map<String, Int>,
        errorCount: Int,
        lastError: String,
        profileUsername: String = "",
        profileDisplayName: String = "",
        profileAvatar: String = "",
        distributionChannel: String = "",
        trafficSource: String = "",
        startupMs: Int? = null,
        formFactor: String = ""
    ): LinkedHashMap<String, Any> {
        val first = firstSeenAtMs.coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS)
        val last = maxOf(first, lastSeenAtMs).coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS)
        val safePlatform = if (platform in setOf("android", "web_pwa", "web_browser")) platform else "android"
        val map = linkedMapOf<String, Any>(
            "uid" to uid.take(128),
            "anonTag" to anonTag.take(24).ifBlank { "A-USER" },
            "platform" to safePlatform,
            "appVersion" to normalizeAppVersion(appVersion),
            "deviceModel" to deviceModel.take(120),
            "osInfo" to osInfo.take(100),
            "screenSize" to screenSize.take(32),
            "language" to normalizeLanguageCode(language),
            "theme" to theme.take(32).ifBlank { "MODERN" },
            "timezone" to timezone.take(64),
            "country" to country.take(64),
            "city" to city.take(64),
            "region" to region.take(64),
            "firstSeenAtMs" to first,
            "lastSeenAtMs" to last,
            "sessionCount" to sessionCount.coerceIn(1, 1000000).toLong(),
            "totalDurationSec" to totalDurationSec.coerceIn(0L, 1000000000L),
            "activeSessionId" to activeSessionId.take(160),
            "lastTab" to lastTab.take(32),
            "isOnline" to isOnline,
            "wardrobeItemCount" to wardrobeItemCount.coerceIn(0, 100000).toLong(),
            "wishlistCount" to wishlistCount.coerceIn(0, 100000).toLong(),
            "outfitCount" to outfitCount.coerceIn(0, 100000).toLong(),
            "lifetimeFeatureCounts" to lifetimeFeatureCounts.entries.take(50).associate { it.key.take(40) to it.value.coerceAtLeast(0) },
            "lifetimeTabSeconds" to lifetimeTabSeconds.entries.take(10).associate { it.key.take(40) to it.value.coerceAtLeast(0) },
            "lifetimeFeatureSeconds" to lifetimeFeatureSeconds.entries.take(30).associate { it.key.take(40) to it.value.coerceAtLeast(0) },
            "errorCount" to errorCount.coerceIn(0, 100000).toLong(),
            "lastError" to lastError.take(180)
        )
        if (profileUsername.isNotBlank()) map["profileUsername"] = profileUsername.take(32)
        if (profileDisplayName.isNotBlank()) map["profileDisplayName"] = profileDisplayName.take(60)
        if (profileAvatar.isNotBlank()) map["profileAvatar"] = profileAvatar.take(35000)
        if (distributionChannel.isNotBlank()) map["distributionChannel"] = distributionChannel.take(32)
        if (trafficSource.isNotBlank()) map["trafficSource"] = trafficSource.take(32)
        if (startupMs != null) map["startupMs"] = clampStartupMs(startupMs.toLong()).toLong()
        if (formFactor.isNotBlank()) map["formFactor"] = formFactor.take(16)
        return map
    }

    fun buildSessionSchemaMap(
        uid: String,
        sessionId: String,
        anonTag: String,
        platform: String,
        appVersion: String,
        deviceModel: String,
        osInfo: String,
        screenSize: String,
        language: String,
        theme: String,
        timezone: String,
        country: String,
        city: String,
        region: String,
        entrySource: String,
        networkType: String,
        startedAtMs: Long,
        lastActiveAtMs: Long,
        durationSec: Int,
        activeTab: String,
        isOnline: Boolean,
        tabSeconds: Map<String, Int>,
        featureCounts: Map<String, Int>,
        featureSeconds: Map<String, Int>,
        recentEvents: List<String>,
        wardrobeStats: Map<String, Int>,
        profileUsername: String = "",
        profileDisplayName: String = "",
        distributionChannel: String = "",
        trafficSource: String = "",
        startupMs: Int? = null,
        formFactor: String = ""
    ): LinkedHashMap<String, Any> {
        val start = startedAtMs.coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS)
        val last = maxOf(start, lastActiveAtMs).coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS)
        val safePlatform = if (platform in setOf("android", "web_pwa", "web_browser")) platform else "android"
        return linkedMapOf(
            "uid" to uid.take(128),
            "sessionId" to sessionId.take(160),
            "anonTag" to anonTag.take(24).ifBlank { "A-USER" },
            "platform" to safePlatform,
            "appVersion" to normalizeAppVersion(appVersion),
            "deviceModel" to deviceModel.take(120),
            "osInfo" to osInfo.take(100),
            "screenSize" to screenSize.take(32),
            "language" to normalizeLanguageCode(language),
            "theme" to theme.take(32).ifBlank { "MODERN" },
            "timezone" to timezone.take(64),
            "country" to country.take(64),
            "city" to city.take(64),
            "region" to region.take(64),
            "entrySource" to entrySource.take(32).ifBlank { "cold_start" },
            "networkType" to networkType.take(32),
            "startedAtMs" to start,
            "lastActiveAtMs" to last,
            "durationSec" to durationSec.coerceIn(0, 172800).toLong(),
            "activeTab" to activeTab.take(32),
            "isOnline" to isOnline,
            "tabSeconds" to tabSeconds.entries.take(10).associate { it.key.take(40) to it.value.coerceAtLeast(0) },
            "featureCounts" to featureCounts.entries.take(50).associate { it.key.take(40) to it.value.coerceAtLeast(0) },
            "featureSeconds" to featureSeconds.entries.take(30).associate { it.key.take(40) to it.value.coerceAtLeast(0) },
            "recentEvents" to recentEvents.takeLast(50).map { it.take(180) },
            "wardrobeStats" to wardrobeStats.entries.take(10).associate { it.key.take(40) to it.value.coerceAtLeast(0) }
        ).apply {
            if (profileUsername.isNotBlank()) put("profileUsername", profileUsername.take(32))
            if (profileDisplayName.isNotBlank()) put("profileDisplayName", profileDisplayName.take(60))
            if (distributionChannel.isNotBlank()) put("distributionChannel", distributionChannel.take(32))
            if (trafficSource.isNotBlank()) put("trafficSource", trafficSource.take(32))
            if (startupMs != null) put("startupMs", clampStartupMs(startupMs.toLong()).toLong())
            if (formFactor.isNotBlank()) put("formFactor", formFactor.take(16))
        }
    }

    fun isValidSessionDocId(sessionId: String, uid: String): Boolean {
        return UID_REGEX.matches(uid) &&
            sessionId.length <= 160 &&
            Regex("^${Regex.escape(uid)}_[0-9]{10,16}$").matches(sessionId)
    }

    fun buildDeviceDocumentJson(
        uid: String,
        anonTag: String,
        platform: String,
        appVersion: String,
        deviceModel: String,
        osInfo: String,
        screenSize: String,
        language: String,
        theme: String,
        timezone: String,
        country: String,
        city: String,
        region: String,
        firstSeenAtMs: Long,
        lastSeenAtMs: Long,
        sessionCount: Int,
        totalDurationSec: Long,
        activeSessionId: String,
        lastTab: String,
        isOnline: Boolean,
        wardrobeItemCount: Int,
        wishlistCount: Int,
        outfitCount: Int,
        lifetimeFeatureCounts: Map<String, Int>,
        lifetimeTabSeconds: Map<String, Int>,
        lifetimeFeatureSeconds: Map<String, Int>,
        errorCount: Int,
        lastError: String,
        profileUsername: String = "",
        profileDisplayName: String = "",
        profileAvatar: String = "",
        distributionChannel: String = "",
        trafficSource: String = "",
        startupMs: Int? = null,
        formFactor: String = ""
    ): JSONObject {
        val first = firstSeenAtMs.coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS)
        val last = maxOf(first, lastSeenAtMs).coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS)
        val safePlatform = if (platform in setOf("android", "web_pwa", "web_browser")) platform else "android"
        val fields = JSONObject()
            .put("uid", strVal(uid.take(128)))
            .put("anonTag", strVal(anonTag.take(24).ifBlank { "A-USER" }))
            .put("platform", strVal(safePlatform))
            .put("appVersion", strVal(normalizeAppVersion(appVersion)))
            .put("deviceModel", strVal(deviceModel.take(120)))
            .put("osInfo", strVal(osInfo.take(100)))
            .put("screenSize", strVal(screenSize.take(32)))
            .put("language", strVal(normalizeLanguageCode(language)))
            .put("theme", strVal(theme.take(32).ifBlank { "MODERN" }))
            .put("timezone", strVal(timezone.take(64)))
            .put("country", strVal(country.take(64)))
            .put("city", strVal(city.take(64)))
            .put("region", strVal(region.take(64)))
            .put("firstSeenAtMs", intVal(first))
            .put("lastSeenAtMs", intVal(last))
            .put("sessionCount", intVal(sessionCount.toLong().coerceIn(1L, 1000000L)))
            .put("totalDurationSec", intVal(totalDurationSec.coerceIn(0L, 1000000000L)))
            .put("activeSessionId", strVal(activeSessionId.take(160)))
            .put("lastTab", strVal(lastTab.take(32)))
            .put("isOnline", boolVal(isOnline))
            .put("wardrobeItemCount", intVal(wardrobeItemCount.toLong().coerceIn(0L, 100000L)))
            .put("wishlistCount", intVal(wishlistCount.toLong().coerceIn(0L, 100000L)))
            .put("outfitCount", intVal(outfitCount.toLong().coerceIn(0L, 100000L)))
            .put("lifetimeFeatureCounts", intMapVal(lifetimeFeatureCounts, 50))
            .put("lifetimeTabSeconds", intMapVal(lifetimeTabSeconds, 10))
            .put("lifetimeFeatureSeconds", intMapVal(lifetimeFeatureSeconds, 30))
            .put("errorCount", intVal(errorCount.toLong().coerceIn(0L, 100000L)))
            .put("lastError", strVal(lastError.take(180)))
        if (profileUsername.isNotBlank()) fields.put("profileUsername", strVal(profileUsername.take(32)))
        if (profileDisplayName.isNotBlank()) fields.put("profileDisplayName", strVal(profileDisplayName.take(60)))
        if (profileAvatar.isNotBlank()) fields.put("profileAvatar", strVal(profileAvatar.take(35000)))
        if (distributionChannel.isNotBlank()) fields.put("distributionChannel", strVal(distributionChannel.take(32)))
        if (trafficSource.isNotBlank()) fields.put("trafficSource", strVal(trafficSource.take(32)))
        if (startupMs != null) fields.put("startupMs", intVal(clampStartupMs(startupMs.toLong()).toLong()))
        if (formFactor.isNotBlank()) fields.put("formFactor", strVal(formFactor.take(16)))
        return JSONObject().put("fields", fields)
    }

    fun buildSessionDocumentJson(
        uid: String,
        sessionId: String,
        anonTag: String,
        platform: String,
        appVersion: String,
        deviceModel: String,
        osInfo: String,
        screenSize: String,
        language: String,
        theme: String,
        timezone: String,
        country: String,
        city: String,
        region: String,
        entrySource: String,
        networkType: String,
        startedAtMs: Long,
        lastActiveAtMs: Long,
        durationSec: Int,
        activeTab: String,
        isOnline: Boolean,
        tabSeconds: Map<String, Int>,
        featureCounts: Map<String, Int>,
        featureSeconds: Map<String, Int>,
        recentEvents: List<String>,
        wardrobeStats: Map<String, Int>,
        profileUsername: String = "",
        profileDisplayName: String = "",
        distributionChannel: String = "",
        trafficSource: String = "",
        startupMs: Int? = null,
        formFactor: String = ""
    ): JSONObject {
        val start = startedAtMs.coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS)
        val last = maxOf(start, lastActiveAtMs).coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS)
        val safePlatform = if (platform in setOf("android", "web_pwa", "web_browser")) platform else "android"
        val fields = JSONObject()
            .put("uid", strVal(uid.take(128)))
            .put("sessionId", strVal(sessionId.take(160)))
            .put("anonTag", strVal(anonTag.take(24).ifBlank { "A-USER" }))
            .put("platform", strVal(safePlatform))
            .put("appVersion", strVal(normalizeAppVersion(appVersion)))
            .put("deviceModel", strVal(deviceModel.take(120)))
            .put("osInfo", strVal(osInfo.take(100)))
            .put("screenSize", strVal(screenSize.take(32)))
            .put("language", strVal(normalizeLanguageCode(language)))
            .put("theme", strVal(theme.take(32).ifBlank { "MODERN" }))
            .put("timezone", strVal(timezone.take(64)))
            .put("country", strVal(country.take(64)))
            .put("city", strVal(city.take(64)))
            .put("region", strVal(region.take(64)))
            .put("entrySource", strVal(entrySource.take(32).ifBlank { "cold_start" }))
            .put("networkType", strVal(networkType.take(32)))
            .put("startedAtMs", intVal(start))
            .put("lastActiveAtMs", intVal(last))
            .put("durationSec", intVal(durationSec.toLong().coerceIn(0L, 172800L)))
            .put("activeTab", strVal(activeTab.take(32)))
            .put("isOnline", boolVal(isOnline))
            .put("tabSeconds", intMapVal(tabSeconds, 10))
            .put("featureCounts", intMapVal(featureCounts, 50))
            .put("featureSeconds", intMapVal(featureSeconds, 30))
            .put("recentEvents", strListVal(recentEvents, 50))
            .put("wardrobeStats", intMapVal(wardrobeStats, 10))
        if (profileUsername.isNotBlank()) fields.put("profileUsername", strVal(profileUsername.take(32)))
        if (profileDisplayName.isNotBlank()) fields.put("profileDisplayName", strVal(profileDisplayName.take(60)))
        if (distributionChannel.isNotBlank()) fields.put("distributionChannel", strVal(distributionChannel.take(32)))
        if (trafficSource.isNotBlank()) fields.put("trafficSource", strVal(trafficSource.take(32)))
        if (startupMs != null) fields.put("startupMs", intVal(clampStartupMs(startupMs.toLong()).toLong()))
        if (formFactor.isNotBlank()) fields.put("formFactor", strVal(formFactor.take(16)))
        return JSONObject().put("fields", fields)
    }
}
