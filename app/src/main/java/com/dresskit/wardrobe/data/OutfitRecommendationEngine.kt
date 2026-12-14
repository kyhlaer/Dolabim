package com.dresskit.wardrobe.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.ClothingCategory
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.ClothingSubCategory
import com.dresskit.wardrobe.model.ColorHueGroup
import com.dresskit.wardrobe.model.GarmentColor
import com.dresskit.wardrobe.model.GenderPreference
import com.dresskit.wardrobe.model.Season
import com.dresskit.wardrobe.model.StyleTag
import com.dresskit.wardrobe.model.localizedText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

enum class WeatherCondition(
    val label: String,
    val enLabel: String,
    val zhLabel: String,
    val tempRange: String,
    val enTempRange: String,
    val sampleTemp: Int,
    val emoji: String,
    val hint: String,
    val enHint: String,
    val zhHint: String,
    val preferredSeason: Season
) {
    HOT(
        "Güneşli & Sıcak", "Sunny & Hot", "晴热高温",
        "25°C+", "25°C+",
        27, "☀️",
        "İnce ve nefes alan parçalar", "Light & breathable pieces", "轻薄透气的单品",
        Season.SUMMER
    ),
    WARM(
        "Ilık & Açık", "Warm & Mild", "温暖晴朗",
        "18–24°C", "18–24°C",
        21, "🌤️",
        "Tişört, polo veya hafif gömlek", "T-shirt, polo or light shirt", "T恤、Polo衫或轻薄衬衫",
        Season.SPRING
    ),
    COOL(
        "Serin", "Cool", "微凉",
        "11–17°C", "11–17°C",
        14, "🌥️",
        "Hoodie, sweatshirt, hırka veya ceket", "Hoodie, sweatshirt, cardigan or jacket", "卫衣、开衫或轻薄夹克",
        Season.AUTUMN
    ),
    RAINY(
        "Yağmurlu & Rüzgarlı", "Rainy & Windy", "阴雨多风",
        "9–15°C", "9–15°C",
        12, "🌧️",
        "Koruyucu ceket/trençkot ve kapalı ayakkabı", "Protective jacket/trench & closed shoes", "防风夹克/风衣与防水鞋履",
        Season.AUTUMN
    ),
    COLD(
        "Soğuk", "Cold", "寒冷",
        "10°C altı", "Below 10°C",
        5, "❄️",
        "Kazak, mont/kaban ve sıcak katmanlar", "Sweater, coat & warm layers", "毛衣、大衣/羽绒服与保暖内搭",
        Season.WINTER
    );

    fun displayLabel(lang: AppLanguage): String = when (lang) {
        AppLanguage.TR -> label
        AppLanguage.ZH -> zhLabel
        else -> enLabel
    }

    fun displayTempRange(lang: AppLanguage): String = when (lang) {
        AppLanguage.TR -> tempRange
        AppLanguage.ZH -> if (this == COLD) "10°C 以下" else tempRange
        else -> enTempRange
    }

    fun displayHint(lang: AppLanguage): String = when (lang) {
        AppLanguage.TR -> hint
        AppLanguage.ZH -> zhHint
        else -> enHint
    }
}

enum class TurkishCity(val label: String, val lat: Double, val lon: Double) {
    ISTANBUL("İstanbul", 41.0082, 28.9784),
    ANKARA("Ankara", 39.9334, 32.8597),
    IZMIR("İzmir", 38.4192, 27.1287),
    BURSA("Bursa", 40.1885, 29.0610),
    ANTALYA("Antalya", 36.8969, 30.7133),
    ADANA("Adana", 37.0000, 35.3213),
    KONYA("Konya", 37.8746, 32.4932),
    ESKISEHIR("Eskişehir", 39.7767, 30.5206),
    GAZIANTEP("Gaziantep", 37.0662, 37.3833),
    TRABZON("Trabzon", 41.0027, 39.7168)
}

data class HourlyForecast(
    val hourLabel: String,
    val isoTime: String,
    val hourOfDay: Int,
    val tempC: Int,
    val feelsLikeC: Int,
    val precipitationProb: Int,
    val windKmh: Int,
    val weatherCode: Int,
    val condition: WeatherCondition,
    val isCurrentHour: Boolean = false,
    val isNextDay: Boolean = false
)

data class DailyForecast(
    val dayIndex: Int,
    val label: String,
    val dateText: String,
    val maxTempC: Int,
    val minTempC: Int,
    val condition: WeatherCondition,
    val isLive: Boolean,
    val hourly: List<HourlyForecast> = emptyList()
)

data class DetectedLocationForecast(
    val label: String,
    val lat: Double,
    val lon: Double,
    val days: List<DailyForecast>
)

enum class OutfitVetoReason {
    FORMALITY_CLASH,
    WEATHER_MISMATCH,
    SEASON_CLASH,
    CATEGORY_CONFLICT,
    UNLAYERED_OPEN_LAYER,
    INCOMPLETE_OUTFIT,
    COLOR_CHAOS,
    PATTERN_CLASH
}

enum class OutfitStyleTemplate(
    val trLabel: String,
    val enLabel: String,
    val deLabel: String,
    val frLabel: String,
    val esLabel: String,
    val zhLabel: String
) {
    MINIMAL_CLEAN("Minimal & Temiz", "Minimal & Clean", "Minimal & Clean", "Minimaliste", "Minimalista", "极简干净"),
    LAYERED("Katmanlı Stil", "Layered Look", "Layering-Look", "Superposé", "En Capas", "层次叠穿"),
    SMART_CASUAL("Smart Casual", "Smart Casual", "Smart Casual", "Chic Décontracté", "Smart Casual", "轻熟商务"),
    STREETWEAR("Streetwear / Rahat", "Streetwear / Relaxed", "Streetwear", "Streetwear", "Streetwear", "街头休闲"),
    EVENING_CHIC("Akşam / Şık", "Evening & Chic", "Abend & Chic", "Soirée & Chic", "Noche & Chic", "晚间精致"),
    MONOCHROME("Monokrom / Ton Sür Ton", "Monochrome / Tone-on-Tone", "Monochrom", "Monochrome", "Monocromático", "同色系穿搭"),
    EARTH_TONES("Toprak Tonları", "Earth Tones", "Erdtöne", "Tons Terre", "Tonos Tierra", "大地色系"),
    WEATHER_SPECIAL("Hava Durumuna Özel", "Weather-Tailored", "Wetter-Spezial", "Spécial Météo", "Especial Clima", "天气专属");

    fun label(lang: AppLanguage): String =
        localizedText(lang, trLabel, enLabel, deLabel, frLabel, esLabel, zhLabel)
}

data class MissingPieceDiagnosis(
    val title: String,
    val message: String,
    val missingCategories: List<ClothingCategory>
)

data class OutfitSuggestion(
    val title: String,
    val items: List<ClothingItem>,
    val harmonyScore: Int,
    val harmonyNote: String,
    val weatherReason: String,
    val styleTemplate: OutfitStyleTemplate = OutfitStyleTemplate.MINIMAL_CLEAN
)

data class DestinationPlace(
    val name: String,
    val country: String,
    val lat: Double,
    val lon: Double
) {
    val displayLabel: String get() = if (country.isNotBlank()) "$name, $country" else name
}

data class TravelDayPlan(
    val dayNumber: Int,
    val forecast: DailyForecast,
    val outfit: OutfitSuggestion
)

data class TravelPackingPlan(
    val destinationLabel: String,
    val dayPlans: List<TravelDayPlan>,
    val packingChecklist: List<ClothingItem>
)

object OutfitRecommendationEngine {

    private const val FORECAST_CACHE_TTL_MS = 20 * 60 * 1000L
    private const val MAX_JSON_BYTES = 262_144

    private data class CachedForecast(
        val timestampMs: Long,
        val days: List<DailyForecast>
    )

    private val forecastCache = ConcurrentHashMap<String, CachedForecast>()

    private fun readBoundedUtf8(conn: HttpsURLConnection): String {
        val buf = CharArray(MAX_JSON_BYTES)
        var total = 0
        conn.inputStream.bufferedReader().use { reader ->
            while (total < MAX_JSON_BYTES) {
                val n = reader.read(buf, total, MAX_JSON_BYTES - total)
                if (n <= 0) break
                total += n
            }
        }
        return String(buf, 0, total)
    }

    fun buildFallbackHourly(
        dayIndex: Int,
        maxTempC: Int,
        minTempC: Int,
        condition: WeatherCondition,
        currentHour: Int = LocalTime.now().hour
    ): List<HourlyForecast> {
        val span = (maxTempC - minTempC).coerceAtLeast(2)
        val startHour = if (dayIndex == 0) currentHour.coerceIn(0, 23) else 0
        return (0..23).map { step ->
            val rawHour = startHour + step
            val hour = rawHour % 24
            val nextDay = dayIndex == 0 && rawHour >= 24
            val factor = kotlin.math.sin(((hour - 5) / 19.0) * Math.PI).coerceIn(0.0, 1.0)
            val temp = (minTempC + span * factor).roundToInt()
            val wind = when (condition) {
                WeatherCondition.RAINY -> 18 + (hour % 6)
                WeatherCondition.COLD -> 14 + (hour % 5)
                else -> 8 + (hour % 6)
            }
            val rainProb = when (condition) {
                WeatherCondition.RAINY -> 60 + ((hour * 7) % 30)
                WeatherCondition.COOL -> if (hour in 15..19) 20 else 10
                else -> 5
            }.coerceIn(0, 100)
            val hCond = if (condition == WeatherCondition.RAINY && hour in 9..20) {
                WeatherCondition.RAINY
            } else {
                mapWeatherCondition(if (condition == WeatherCondition.RAINY) 61 else 1, temp)
            }
            HourlyForecast(
                hourLabel = String.format(Locale.US, "%02d:00", hour),
                isoTime = String.format(Locale.US, "T%02d:00", hour),
                hourOfDay = hour,
                tempC = temp,
                feelsLikeC = if (wind >= 16) temp - 2 else temp,
                precipitationProb = rainProb,
                windKmh = wind,
                weatherCode = if (hCond == WeatherCondition.RAINY) 61 else 1,
                condition = hCond,
                isCurrentHour = (dayIndex == 0 && step == 0),
                isNextDay = nextDay
            )
        }
    }

    fun parseHourlyForDate(
        hourlyJson: JSONObject?,
        dateIso: String,
        isToday: Boolean,
        currentHour: Int = LocalTime.now().hour
    ): List<HourlyForecast> {
        hourlyJson ?: return emptyList()
        val timesArr = hourlyJson.optJSONArray("time") ?: return emptyList()
        val tempsArr = hourlyJson.optJSONArray("temperature_2m") ?: return emptyList()
        val apparentArr = hourlyJson.optJSONArray("apparent_temperature")
        val rainProbsArr = hourlyJson.optJSONArray("precipitation_probability")
        val codesArr = hourlyJson.optJSONArray("weathercode")
        val windsArr = hourlyJson.optJSONArray("windspeed_10m")

        val n = minOf(timesArr.length(), tempsArr.length())
        val times = (0 until n).map { timesArr.optString(it, "") }
        val temps = (0 until n).map { tempsArr.optDouble(it, 16.0) }
        val apparent = (0 until n).map { apparentArr?.optDouble(it, temps[it]) ?: temps[it] }
        val rainProbs = (0 until n).map { rainProbsArr?.optInt(it, 0) ?: 0 }
        val codes = (0 until n).map { codesArr?.optInt(it, 0) ?: 0 }
        val winds = (0 until n).map { windsArr?.optDouble(it, 8.0) ?: 8.0 }
        return parseHourlyArrays(
            times = times,
            temps = temps,
            apparent = apparent,
            rainProbs = rainProbs,
            codes = codes,
            winds = winds,
            dateIso = dateIso,
            isToday = isToday,
            currentHour = currentHour
        )
    }

    fun parseHourlyArrays(
        times: List<String>,
        temps: List<Double>,
        apparent: List<Double>,
        rainProbs: List<Int>,
        codes: List<Int>,
        winds: List<Double>,
        dateIso: String,
        isToday: Boolean,
        currentHour: Int = LocalTime.now().hour
    ): List<HourlyForecast> {
        val out = ArrayList<HourlyForecast>(24)
        val n = minOf(times.size, temps.size)
        if (n == 0) return out
        if (isToday) {
            val targetH = currentHour.coerceIn(0, 23)
            var startIdx = (0 until n).firstOrNull { i ->
                val iso = times[i]
                iso.startsWith("${dateIso}T") &&
                    (iso.substringAfter('T').substringBefore(':').toIntOrNull() ?: -1) >= targetH
            } ?: -1
            if (startIdx < 0) {
                startIdx = (0 until n).firstOrNull { times[it].startsWith("${dateIso}T") } ?: 0
            }
            val endIdx = minOf(n, startIdx + 24)
            for (i in startIdx until endIdx) {
                val iso = times[i]
                val hour = iso.substringAfter('T').substringBefore(':').toIntOrNull() ?: continue
                val tempC = temps[i].roundToInt()
                val feelsC = apparent.getOrElse(i) { tempC.toDouble() }.roundToInt()
                val rainProb = rainProbs.getOrElse(i) { 0 }.coerceIn(0, 100)
                val code = codes.getOrElse(i) { 0 }
                val wind = winds.getOrElse(i) { 8.0 }.roundToInt().coerceAtLeast(0)
                val cond = mapWeatherCondition(code, tempC)
                out.add(
                    HourlyForecast(
                        hourLabel = String.format(Locale.US, "%02d:00", hour),
                        isoTime = iso,
                        hourOfDay = hour,
                        tempC = tempC,
                        feelsLikeC = feelsC,
                        precipitationProb = rainProb,
                        windKmh = wind,
                        weatherCode = code,
                        condition = cond,
                        isCurrentHour = (i == startIdx),
                        isNextDay = !iso.startsWith("${dateIso}T")
                    )
                )
            }
            return out
        }

        for (i in 0 until n) {
            val iso = times[i]
            if (!iso.startsWith("${dateIso}T")) continue
            val hour = iso.substringAfter('T').substringBefore(':').toIntOrNull() ?: continue
            val tempC = temps[i].roundToInt()
            val feelsC = apparent.getOrElse(i) { tempC.toDouble() }.roundToInt()
            val rainProb = rainProbs.getOrElse(i) { 0 }.coerceIn(0, 100)
            val code = codes.getOrElse(i) { 0 }
            val wind = winds.getOrElse(i) { 8.0 }.roundToInt().coerceAtLeast(0)
            val cond = mapWeatherCondition(code, tempC)
            out.add(
                HourlyForecast(
                    hourLabel = String.format(Locale.US, "%02d:00", hour),
                    isoTime = iso,
                    hourOfDay = hour,
                    tempC = tempC,
                    feelsLikeC = feelsC,
                    precipitationProb = rainProb,
                    windKmh = wind,
                    weatherCode = code,
                    condition = cond,
                    isCurrentHour = false,
                    isNextDay = false
                )
            )
        }
        return out
    }

    fun generateFallbackWeeklyForecast(lang: AppLanguage = AppLanguage.TR): List<DailyForecast> {
        val today = LocalDate.now()
        val defaults = listOf(
            WeatherCondition.COOL to (16 to 10),
            WeatherCondition.WARM to (20 to 12),
            WeatherCondition.RAINY to (13 to 9),
            WeatherCondition.COOL to (15 to 9),
            WeatherCondition.WARM to (19 to 11),
            WeatherCondition.COLD to (9 to 4),
            WeatherCondition.HOT to (26 to 16)
        )
        return (0..6).map { offset ->
            val date = today.plusDays(offset.toLong())
            val (cond, temps) = defaults[offset]
            DailyForecast(
                dayIndex = offset,
                label = dayLabel(offset, date, lang),
                dateText = date.format(DateTimeFormatter.ofPattern("dd.MM")),
                maxTempC = temps.first,
                minTempC = temps.second,
                condition = cond,
                isLive = false,
                hourly = buildFallbackHourly(offset, temps.first, temps.second, cond)
            )
        }
    }

    suspend fun fetchWeeklyForecast(
        city: TurkishCity,
        lang: AppLanguage = AppLanguage.TR
    ): List<DailyForecast>? {
        return fetchWeeklyForecastForCoords(city.lat, city.lon, lang)
    }

    suspend fun fetchWeeklyForecastForCoords(
        lat: Double,
        lon: Double,
        lang: AppLanguage = AppLanguage.TR
    ): List<DailyForecast>? =
        withContext(Dispatchers.IO) {
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0 || lat.isNaN() || lon.isNaN()) {
                return@withContext null
            }
            val cacheKey = "${String.format(Locale.US, "%.2f,%.2f", lat, lon)}_${lang.code}"
            val cached = forecastCache[cacheKey]
            val now = System.currentTimeMillis()
            if (cached != null && now - cached.timestampMs < FORECAST_CACHE_TTL_MS) {
                return@withContext cached.days
            }

            val endpoint =
                "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current_weather=true&daily=weathercode,temperature_2m_max,temperature_2m_min&hourly=temperature_2m,apparent_temperature,precipitation_probability,weathercode,windspeed_10m&timezone=auto&forecast_days=7"
            val conn = SecurityGuards.openSafeHttpsGet(
                initialUrl = endpoint,
                allowedHosts = setOf("api.open-meteo.com"),
                maxRedirects = 1,
                connectTimeoutMs = 5500,
                readTimeoutMs = 5500
            ) ?: return@withContext null

            try {
                val body = readBoundedUtf8(conn)

                val root = JSONObject(body)
                val current = root.optJSONObject("current_weather")
                val daily = root.optJSONObject("daily") ?: return@withContext null
                val hourlyJson = root.optJSONObject("hourly")
                val currentHour = current?.optString("time", "")
                    ?.substringAfter('T', "")
                    ?.substringBefore(':')
                    ?.toIntOrNull()
                    ?: LocalTime.now().hour

                val dates = daily.optJSONArray("time") ?: return@withContext null
                val codes = daily.optJSONArray("weathercode") ?: return@withContext null
                val maxTemps = daily.optJSONArray("temperature_2m_max") ?: return@withContext null
                val minTemps = daily.optJSONArray("temperature_2m_min") ?: return@withContext null

                val list = mutableListOf<DailyForecast>()
                val count = minOf(dates.length(), codes.length(), maxTemps.length(), minTemps.length(), 7)
                for (i in 0 until count) {
                    val dateStr = dates.optString(i)
                    val parsedDate = runCatching { LocalDate.parse(dateStr) }.getOrElse {
                        LocalDate.now().plusDays(i.toLong())
                    }
                    val maxT = if (i == 0 && current != null) {
                        current.optDouble("temperature", maxTemps.optDouble(i, 18.0)).roundToInt()
                    } else {
                        maxTemps.optDouble(i, 18.0).roundToInt()
                    }
                    val minT = minTemps.optDouble(i, 10.0).roundToInt()
                    val code = if (i == 0 && current != null) {
                        current.optInt("weathercode", codes.optInt(i, 0))
                    } else {
                        codes.optInt(i, 0)
                    }

                    val avgFeel = if (i == 0 && current != null) maxT else ((maxT * 2 + minT) / 3.0).roundToInt()
                    val condition = mapWeatherCondition(code, avgFeel)
                    val parsedHourly = parseHourlyForDate(
                        hourlyJson = hourlyJson,
                        dateIso = dateStr.ifBlank { parsedDate.toString() },
                        isToday = i == 0,
                        currentHour = currentHour
                    ).ifEmpty {
                        buildFallbackHourly(i, maxT, minT, condition, currentHour)
                    }

                    list.add(
                        DailyForecast(
                            dayIndex = i,
                            label = dayLabel(i, parsedDate, lang),
                            dateText = parsedDate.format(DateTimeFormatter.ofPattern("dd.MM")),
                            maxTempC = maxT,
                            minTempC = minT,
                            condition = condition,
                            isLive = true,
                            hourly = parsedHourly
                        )
                    )
                }
                if (list.isNotEmpty()) {
                    forecastCache[cacheKey] = CachedForecast(now, list)
                    list
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            } finally {
                conn.disconnect()
            }
        }

    @SuppressLint("MissingPermission")
    suspend fun detectUserLocationAndForecast(
        context: Context,
        hasLocationPermission: Boolean,
        lang: AppLanguage = AppLanguage.TR
    ): DetectedLocationForecast? = withContext(Dispatchers.IO) {
        var lat: Double? = null
        var lon: Double? = null
        var resolvedName: String? = null
        var countryCode: String? = null

        if (hasLocationPermission) {
            try {
                val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                val candidates = listOfNotNull(
                    runCatching { lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull(),
                    runCatching { lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull(),
                    runCatching { lm?.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER) }.getOrNull()
                )
                val best: Location? = candidates.maxByOrNull { it.time }
                if (best != null) {
                    lat = best.latitude
                    lon = best.longitude
                    @Suppress("DEPRECATION")
                    val addresses = runCatching {
                        Geocoder(context, Locale.forLanguageTag("tr-TR")).getFromLocation(lat, lon, 1)
                    }.getOrNull()
                    val addr = addresses?.firstOrNull()
                    countryCode = addr?.countryCode
                    resolvedName = addr?.locality ?: addr?.adminArea ?: addr?.subAdminArea
                }
            } catch (_: Exception) {
                // Fall through to IP geolocation
            }
        }

        // Fallback to IP-based location when GPS has no fix (e.g., indoors / emulator)
        if (lat == null || lon == null) {
            val conn = SecurityGuards.openSafeHttpsGet(
                initialUrl = "https://ipwho.is/?lang=tr",
                allowedHosts = setOf("ipwho.is"),
                maxRedirects = 1,
                connectTimeoutMs = 4000,
                readTimeoutMs = 4000
            )
            if (conn != null) {
                try {
                    val json = JSONObject(readBoundedUtf8(conn))
                    if (json.optBoolean("success", true)) {
                        val ipLat = json.optDouble("latitude", Double.NaN)
                        val ipLon = json.optDouble("longitude", Double.NaN)
                        if (!ipLat.isNaN() && !ipLon.isNaN() && ipLat in -90.0..90.0 && ipLon in -180.0..180.0) {
                            lat = ipLat
                            lon = ipLon
                            countryCode = json.optString("country_code")
                            resolvedName = json.optString("city").take(64).takeIf { it.isNotBlank() }
                        }
                    }
                } catch (_: Exception) {
                    // Offline
                } finally {
                    conn.disconnect()
                }
            }
        }

        if (lat == null || lon == null) return@withContext null
        val forecast = fetchWeeklyForecastForCoords(lat, lon, lang) ?: return@withContext null
        val fallbackLabel = localizedText(lang, "Konumum", "My Location", "Mein Standort", "Ma position", "Mi ubicación", "我的位置")
        DetectedLocationForecast(
            label = resolvedName?.let { TurkishPlaceNames.display(context, it, countryCode, lat, lon) } ?: fallbackLabel,
            lat = lat,
            lon = lon,
            days = forecast
        )
    }

    private fun mapWeatherCondition(code: Int, tempC: Int): WeatherCondition {
        return when {
            code in 51..67 || code in 80..99 -> WeatherCondition.RAINY
            tempC <= 10 -> WeatherCondition.COLD
            tempC in 11..17 -> WeatherCondition.COOL
            tempC in 18..24 -> WeatherCondition.WARM
            else -> WeatherCondition.HOT
        }
    }

    fun dayLabel(offset: Int, date: LocalDate, lang: AppLanguage = AppLanguage.TR): String {
        if (offset == 0) return localizedText(lang, "Bugün", "Today", "Heute", "Aujourd'hui", "Hoy", "今天")
        if (offset == 1) return localizedText(lang, "Yarın", "Tomorrow", "Morgen", "Demain", "Mañana", "明天")
        return when (date.dayOfWeek) {
            DayOfWeek.MONDAY -> localizedText(lang, "Pazartesi", "Monday", "Montag", "Lundi", "Lunes", "星期一")
            DayOfWeek.TUESDAY -> localizedText(lang, "Salı", "Tuesday", "Dienstag", "Mardi", "Martes", "星期二")
            DayOfWeek.WEDNESDAY -> localizedText(lang, "Çarşamba", "Wednesday", "Mittwoch", "Mercredi", "Miércoles", "星期三")
            DayOfWeek.THURSDAY -> localizedText(lang, "Perşembe", "Thursday", "Donnerstag", "Jeudi", "Jueves", "星期四")
            DayOfWeek.FRIDAY -> localizedText(lang, "Cuma", "Friday", "Freitag", "Vendredi", "Viernes", "星期五")
            DayOfWeek.SATURDAY -> localizedText(lang, "Cumartesi", "Saturday", "Samstag", "Samedi", "Sábado", "星期六")
            DayOfWeek.SUNDAY -> localizedText(lang, "Pazar", "Sunday", "Sonntag", "Dimanche", "Domingo", "星期日")
        }
    }

    fun sortTopToBottom(items: List<ClothingItem>): List<ClothingItem> {
        return items.sortedBy {
            when (it.category) {
                ClothingCategory.ACCESSORY -> 0
                ClothingCategory.OUTERWEAR -> 1
                ClothingCategory.TOP -> 2
                ClothingCategory.SUIT -> 3
                ClothingCategory.BOTTOM -> 4
                ClothingCategory.SHOES -> 5
            }
        }
    }

    /**
     * Computes realistic color-theory harmony (25..98%) from garment colors and extracted pixels.
     */
    fun calculateColorHarmony(
        items: List<ClothingItem>,
        lang: AppLanguage = AppLanguage.TR
    ): Pair<Int, String> {
        if (items.isEmpty()) {
            return 80 to localizedText(lang, "Parça Seçilmedi", "No Pieces Selected", "Keine Teile", "Aucune pièce", "Sin prendas", "未选择单品")
        }
        val primaryColors = items.mapNotNull { it.colors.firstOrNull() }
        if (primaryColors.size <= 1) {
            return 94 to localizedText(lang, "Monokrom Ton Uyumu", "Monochrome Tone Harmony", "Monochrome Harmonie", "Harmonie monochrome", "Armonía monocromática", "单色和谐搭配")
        }

        val distinctColors = primaryColors.distinct()
        if (distinctColors.size == 1) {
            return 95 to localizedText(lang, "Tek Renk Ton Uyumu", "Single-Tone Harmony", "Einton-Harmonie", "Harmonie ton sur ton", "Armonía de un tono", "同色系和谐搭配")
        }

        // Pairwise color matrix averaging across every item pair in the outfit
        var totalPairScore = 0
        var pairCount = 0
        var minPairScore = 100
        for (i in primaryColors.indices) {
            for (j in i + 1 until primaryColors.size) {
                val pScore = pairHarmonyScore(primaryColors[i], primaryColors[j])
                totalPairScore += pScore
                pairCount++
                if (pScore < minPairScore) minPairScore = pScore
            }
        }

        var score = if (pairCount > 0) {
            // Weight worst clashing pair heavily so clashing colors visibly drop the score
            ((totalPairScore.toFloat() / pairCount) * 0.65f + minPairScore * 0.35f).roundToInt()
        } else {
            85
        }

        // Penalize >2 distinct chromatic (non-neutral) colors competing together
        val saturatedCount = distinctColors.count { !it.isNeutral }
        if (saturatedCount >= 3) {
            score -= (saturatedCount - 2) * 14
        }

        // Check extracted pixel brightness contrast if available
        val hexMeans = items.mapNotNull { item ->
            item.extractedHexes.firstOrNull()?.let { rgbBrightness(it.toInt()) }
        }
        if (hexMeans.size >= 2) {
            val spread = (hexMeans.max() - hexMeans.min())
            if (spread in 0.25f..0.75f) {
                score += 2
            } else if (spread < 0.08f && distinctColors.any { !it.isNeutral }) {
                score -= 3
            }
        }

        // Style coherence adjustment
        val styles = items.map { it.styleTag }.distinct()
        if (styles.size == 1) {
            score += 2
        } else if (styles.contains(StyleTag.SPORT) && styles.contains(StyleTag.FORMAL)) {
            score -= 8
        }

        val finalScore = score.coerceIn(26, 98)
        val note = when {
            finalScore >= 90 -> localizedText(lang, "Yüksek Renk Uyumu", "High Color Harmony", "Hohe Farbharmonie", "Forte harmonie", "Alta armonía", "高度色彩和谐")
            finalScore >= 78 -> localizedText(lang, "Dengeli Kombin Uyumu", "Balanced Outfit Harmony", "Ausgewogene Harmonie", "Harmonie équilibrée", "Armonía equilibrada", "均衡穿搭协调")
            finalScore >= 64 -> localizedText(lang, "Orta Düzey Kontrast", "Moderate Contrast", "Mittlerer Kontrast", "Contraste modéré", "Contraste moderado", "适度色彩对比")
            finalScore >= 48 -> localizedText(lang, "Zorlayıcı Renk Eşleşmesi", "Challenging Color Pairing", "Mutige Kombination", "Association audacieuse", "Combinación atrevida", "个性撞色搭配")
            else -> localizedText(lang, "Çarpışan Renk Tonları", "Clashing Color Tones", "Starker Farbkontrast", "Couleurs contrastées", "Tonos en contraste", "色调冲突较强")
        }
        return finalScore to note
    }

    private fun pairHarmonyScore(c1: GarmentColor, c2: GarmentColor): Int {
        if (c1 == c2) return 93

        val pair = setOf(c1, c2)

        // Specific classic / awkward pairs
        if (pair == setOf(GarmentColor.NAVY, GarmentColor.BLACK)) return 58
        if (pair == setOf(GarmentColor.BROWN, GarmentColor.BLACK)) return 54
        if (pair == setOf(GarmentColor.BROWN, GarmentColor.GRAY)) return 62
        if (pair == setOf(GarmentColor.RED, GarmentColor.GREEN)) return 32
        if (pair == setOf(GarmentColor.PINK, GarmentColor.ORANGE)) return 35
        if (pair == setOf(GarmentColor.PINK, GarmentColor.RED)) return 38
        if (pair == setOf(GarmentColor.YELLOW, GarmentColor.PINK)) return 41
        if (pair == setOf(GarmentColor.PURPLE, GarmentColor.ORANGE)) return 36
        if (pair == setOf(GarmentColor.PURPLE, GarmentColor.YELLOW)) return 42
        if (pair == setOf(GarmentColor.BURGUNDY, GarmentColor.GREEN)) return 44
        if (pair == setOf(GarmentColor.ORANGE, GarmentColor.COBALT)) return 52
        if (pair == setOf(GarmentColor.TERRACOTTA, GarmentColor.PINK)) return 45

        // High classic pairings
        if (pair == setOf(GarmentColor.NAVY, GarmentColor.BEIGE) ||
            pair == setOf(GarmentColor.NAVY, GarmentColor.ECRU) ||
            pair == setOf(GarmentColor.NAVY, GarmentColor.WHITE) ||
            pair == setOf(GarmentColor.NAVY, GarmentColor.CAMEL)
        ) return 95

        if (pair == setOf(GarmentColor.BLACK, GarmentColor.WHITE) ||
            pair == setOf(GarmentColor.BLACK, GarmentColor.ECRU) ||
            pair == setOf(GarmentColor.BLACK, GarmentColor.GRAY) ||
            pair == setOf(GarmentColor.BLACK, GarmentColor.BEIGE) ||
            pair == setOf(GarmentColor.BLACK, GarmentColor.OLIVE)
        ) return 94

        if (pair == setOf(GarmentColor.DENIM, GarmentColor.WHITE) ||
            pair == setOf(GarmentColor.DENIM, GarmentColor.ECRU) ||
            pair == setOf(GarmentColor.DENIM, GarmentColor.CAMEL) ||
            pair == setOf(GarmentColor.DENIM, GarmentColor.BLACK)
        ) return 92

        if (pair == setOf(GarmentColor.BLUSH, GarmentColor.GRAY) ||
            pair == setOf(GarmentColor.BLUSH, GarmentColor.LIGHT_GRAY) ||
            pair == setOf(GarmentColor.BLUSH, GarmentColor.WHITE) ||
            pair == setOf(GarmentColor.BLUSH, GarmentColor.NAVY) ||
            pair == setOf(GarmentColor.PINK, GarmentColor.LIGHT_GRAY) ||
            pair == setOf(GarmentColor.PINK, GarmentColor.DENIM)
        ) return 89

        // General rule based on neutral + hue groups
        if (c1.isNeutral && c2.isNeutral) return 86
        if (c1.isNeutral || c2.isNeutral) {
            val neutral = if (c1.isNeutral) c1 else c2
            val chrom = if (c1.isNeutral) c2 else c1
            return when {
                neutral == GarmentColor.WHITE || neutral == GarmentColor.ECRU ||
                    neutral == GarmentColor.LIGHT_GRAY || neutral == GarmentColor.GRAY -> 88
                neutral == GarmentColor.BLACK || neutral == GarmentColor.CHARCOAL ->
                    if (chrom.hueGroup == ColorHueGroup.BLUE && chrom == GarmentColor.COBALT) 76 else 85
                neutral == GarmentColor.BEIGE || neutral == GarmentColor.STONE ->
                    if (chrom.hueGroup == ColorHueGroup.WARM_ACCENT && chrom == GarmentColor.PINK) 68 else 86
                else -> 78
            }
        }

        // Two chromatic (non-neutral) colors together
        return when {
            c1.hueGroup == c2.hueGroup -> 74
            (c1.hueGroup == ColorHueGroup.BLUE && c2.hueGroup == ColorHueGroup.EARTH) ||
                (c2.hueGroup == ColorHueGroup.BLUE && c1.hueGroup == ColorHueGroup.EARTH) -> 84
            (c1.hueGroup == ColorHueGroup.GREEN && c2.hueGroup == ColorHueGroup.EARTH) ||
                (c2.hueGroup == ColorHueGroup.GREEN && c1.hueGroup == ColorHueGroup.EARTH) -> 83
            (c1.hueGroup == ColorHueGroup.BLUE && c2 == GarmentColor.MUSTARD) ||
                (c2.hueGroup == ColorHueGroup.BLUE && c1 == GarmentColor.MUSTARD) -> 82
            else -> 52
        }
    }

    private fun rgbBrightness(rgb: Int): Float {
        val r = ((rgb shr 16) and 0xFF) / 255f
        val g = ((rgb shr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        return (0.299f * r + 0.587f * g + 0.114f * b)
    }

    /**
     * Infers likely wardrobe style gender preference from subcategories, names, notes, and tones.
     */
    fun inferWardrobeGender(items: List<ClothingItem>): GenderPreference {
        if (items.isEmpty()) return GenderPreference.UNISEX
        var femScore = 0
        var mascScore = 0
        val femKeywords = listOf("etek", "elbise", "bluz", "crop", "topuklu", "babet", "tayt", "askılı", "straplez", "kadın", "mini")
        val mascKeywords = listOf("kravat", "erkek", "damatlık", "oxford", "klasik kesim", "kargo", "bomber")

        for (item in items) {
            val text = "${item.name} ${item.notes}".lowercase(Locale.ROOT)
            if (item.subCategory in setOf(
                    ClothingSubCategory.SKIRT,
                    ClothingSubCategory.DRESS,
                    ClothingSubCategory.HEELS,
                    ClothingSubCategory.CROP_TOP
                ) || femKeywords.any { text.contains(it) }
            ) {
                femScore += 2
            }
            if (item.subCategory in setOf(
                    ClothingSubCategory.SUIT_SET,
                    ClothingSubCategory.POLO,
                    ClothingSubCategory.CHINO
                ) || mascKeywords.any { text.contains(it) }
            ) {
                mascScore += 2
            }
            if (item.colors.contains(GarmentColor.BLUSH) || item.colors.contains(GarmentColor.PINK)) {
                femScore += 1
            }
        }

        return when {
            femScore >= mascScore + 2 -> GenderPreference.FEMALE
            mascScore >= femScore + 2 -> GenderPreference.MALE
            else -> GenderPreference.UNISEX
        }
    }

    private val SAFE_NEUTRAL_GROUND_COLORS = setOf(
        GarmentColor.BLACK,
        GarmentColor.WHITE,
        GarmentColor.ECRU,
        GarmentColor.CHAMPAGNE,
        GarmentColor.LIGHT_GRAY,
        GarmentColor.GRAY,
        GarmentColor.CHARCOAL,
        GarmentColor.BEIGE,
        GarmentColor.STONE,
        GarmentColor.SAND,
        GarmentColor.NAVY,
        GarmentColor.BROWN,
        GarmentColor.CHOCOLATE,
        GarmentColor.DENIM,
        GarmentColor.CAMEL
    )

    private val EARTH_TONE_COLORS = setOf(
        GarmentColor.BEIGE,
        GarmentColor.STONE,
        GarmentColor.SAND,
        GarmentColor.CAMEL,
        GarmentColor.BROWN,
        GarmentColor.CHOCOLATE,
        GarmentColor.OLIVE,
        GarmentColor.SAGE,
        GarmentColor.FOREST,
        GarmentColor.TERRACOTTA,
        GarmentColor.RUST,
        GarmentColor.ECRU,
        GarmentColor.OCHRE
    )

    private val PATTERN_KEYWORD_REGEX = Regex(
        """\b(?:desenli|cicekli|ekose|kareli|cizgili|leopar|zebra|kamuflaj|camo|puantiyeli|grafik|baskili|logolu|batik|tie[- ]dye|paisley|sal desen|plaid|striped|floral|printed|graphic|checkered|polka|animal print|houndstooth|kazayagi|argyle|jacquard|jakarli)\b"""
    )
    private val ATHLETIC_BOTTOM_REGEX = Regex(
        """\b(?:esofman|jogger|tayt|legging|tracksuit|sweatpants|pijama)\b"""
    )
    private val SPORT_SHORTS_REGEX = Regex(
        """\b(?:spor|esofman|jogger|basket|kosu|gym|fitness|training|athletic|sweat|deniz|mayo)\b"""
    )
    private val CLASSIC_SHIRT_REGEX = Regex(
        """\b(?:klasik|takim|smoking|oxford|poplin|resmi|ofis|formal|dress shirt)\b"""
    )
    private val FORMAL_JACKET_REGEX = Regex(
        """\b(?:klasik ceket|takim ceket|blazer|smoking)\b"""
    )
    private val TAILORED_TROUSER_REGEX = Regex(
        """\b(?:kumas|klasik|takim|pilili|pileli|ofis|formal|tailored|dress pants|trouser)\b"""
    )
    private val RUNNING_SHOE_REGEX = Regex(
        """\b(?:kosu|running|spor ayakkab|trainer|trail|basket|krampon|hali saha|gym|athletic)\b"""
    )
    private val SPORT_TOP_REGEX = Regex(
        """\b(?:esofman ust|kapusonlu spor|forma|jersey|gym|training)\b"""
    )
    private val WINTER_HEAVY_REGEX = Regex(
        """\b(?:kaban|sisme mont|sisme|puffer|kislik|kar botu|kurklu|pelus|polar|yun kazak|kalin kazak)\b"""
    )
    private val SUMMER_LIGHT_REGEX = Regex(
        """\b(?:sandalet|parmak arasi|terlik|askili|straplez|kolsuz|yazlik|keten sort|mayo)\b"""
    )
    private val JUMPSUIT_REGEX = Regex("""\b(?:tulum|jumpsuit|romper)\b""")

    private fun foldedItemText(item: ClothingItem): String {
        val raw = "${item.name} ${item.notes}"
        return buildString(raw.length) {
            for (ch in raw) {
                when (ch) {
                    'ı', 'İ', 'I' -> append('i')
                    'ş', 'Ş' -> append('s')
                    'ö', 'Ö' -> append('o')
                    'ü', 'Ü' -> append('u')
                    'ç', 'Ç' -> append('c')
                    'ğ', 'Ğ' -> append('g')
                    '\u0307' -> {}
                    else -> append(ch.lowercaseChar())
                }
            }
        }
    }

    fun isSafeNeutralGround(color: GarmentColor): Boolean = color in SAFE_NEUTRAL_GROUND_COLORS

    fun isPatternedItem(item: ClothingItem): Boolean = PATTERN_KEYWORD_REGEX.containsMatchIn(foldedItemText(item))

    private fun isAthleticBottom(item: ClothingItem): Boolean {
        val sub = item.subCategory
        if (sub == ClothingSubCategory.SWEATPANTS || sub == ClothingSubCategory.TRACKSUIT) return true
        val txt = foldedItemText(item)
        if (sub == ClothingSubCategory.SHORTS && (item.styleTag == StyleTag.SPORT || SPORT_SHORTS_REGEX.containsMatchIn(txt))) {
            return true
        }
        return item.category == ClothingCategory.BOTTOM && ATHLETIC_BOTTOM_REGEX.containsMatchIn(txt)
    }

    private fun isFormalUpperOrShoe(item: ClothingItem): Boolean {
        val sub = item.subCategory
        if (sub == ClothingSubCategory.BLAZER ||
            sub == ClothingSubCategory.SUIT_SET ||
            sub == ClothingSubCategory.LOAFER ||
            sub == ClothingSubCategory.HEELS
        ) return true
        val txt = foldedItemText(item)
        if (sub == ClothingSubCategory.SHIRT &&
            (item.styleTag == StyleTag.FORMAL || item.styleTag == StyleTag.SMART || CLASSIC_SHIRT_REGEX.containsMatchIn(txt))
        ) return true
        if (item.category == ClothingCategory.OUTERWEAR &&
            (item.styleTag == StyleTag.FORMAL || FORMAL_JACKET_REGEX.containsMatchIn(txt))
        ) return true
        return false
    }

    private fun isTailoredTrouserOrSuit(item: ClothingItem): Boolean {
        val sub = item.subCategory
        if (sub == ClothingSubCategory.SUIT_SET) return true
        val txt = foldedItemText(item)
        if (sub == ClothingSubCategory.PANTS &&
            (item.styleTag == StyleTag.FORMAL || TAILORED_TROUSER_REGEX.containsMatchIn(txt))
        ) return true
        if (sub == ClothingSubCategory.CHINO &&
            (item.styleTag == StyleTag.FORMAL || TAILORED_TROUSER_REGEX.containsMatchIn(txt))
        ) return true
        return false
    }

    private fun isRunningOrSlipperShoe(item: ClothingItem): Boolean {
        if (item.subCategory == ClothingSubCategory.SLIPPER) return true
        if (item.subCategory == ClothingSubCategory.SNEAKER) {
            if (item.styleTag == StyleTag.SPORT) return true
            return RUNNING_SHOE_REGEX.containsMatchIn(foldedItemText(item))
        }
        return false
    }

    private fun isSportHoodieOrTrackTop(item: ClothingItem): Boolean {
        val sub = item.subCategory
        if (sub == ClothingSubCategory.TRACKSUIT || sub == ClothingSubCategory.HOODIE) return true
        val txt = foldedItemText(item)
        if (sub == ClothingSubCategory.SWEATSHIRT && (item.styleTag == StyleTag.SPORT || SPORT_TOP_REGEX.containsMatchIn(txt))) {
            return true
        }
        return item.category == ClothingCategory.TOP && SPORT_TOP_REGEX.containsMatchIn(txt)
    }

    private fun isInnerBaseTop(item: ClothingItem): Boolean =
        item.category == ClothingCategory.TOP && item.subCategory != ClothingSubCategory.CARDIGAN

    private fun isValidTopLayerPair(inner: ClothingItem, over: ClothingItem): Boolean {
        if (inner.id == over.id) return false
        if (inner.category != ClothingCategory.TOP || over.category != ClothingCategory.TOP) return false
        val iSub = inner.subCategory
        val oSub = over.subCategory
        if (iSub == oSub) return false
        if (iSub in setOf(ClothingSubCategory.TSHIRT, ClothingSubCategory.TANK, ClothingSubCategory.POLO, ClothingSubCategory.CROP_TOP) &&
            oSub in setOf(ClothingSubCategory.CARDIGAN, ClothingSubCategory.SHIRT)
        ) return true
        if (iSub == ClothingSubCategory.SHIRT &&
            oSub in setOf(ClothingSubCategory.CARDIGAN, ClothingSubCategory.SWEATER)
        ) return true
        return false
    }

    private fun isWinterOnlyItem(item: ClothingItem): Boolean {
        if (item.seasons.isNotEmpty() && item.seasons.all { it == Season.WINTER }) return true
        val sub = item.subCategory
        if (sub == ClothingSubCategory.COAT || sub == ClothingSubCategory.SCARF) return true
        if (sub == ClothingSubCategory.BOOT && !item.seasons.contains(Season.SUMMER)) return true
        val txt = foldedItemText(item)
        if (sub == ClothingSubCategory.SWEATER && WINTER_HEAVY_REGEX.containsMatchIn(txt)) return true
        return WINTER_HEAVY_REGEX.containsMatchIn(txt)
    }

    private fun isSummerOnlyItem(item: ClothingItem): Boolean {
        if (item.seasons.isNotEmpty() && item.seasons.all { it == Season.SUMMER }) return true
        val sub = item.subCategory
        if (sub == ClothingSubCategory.SHORTS || sub == ClothingSubCategory.SLIPPER || sub == ClothingSubCategory.TANK) return true
        return SUMMER_LIGHT_REGEX.containsMatchIn(foldedItemText(item))
    }

    private fun isDisallowedInHot(item: ClothingItem): Boolean {
        if (item.category == ClothingCategory.OUTERWEAR) return true
        if (item.subCategory in setOf(
                ClothingSubCategory.SWEATER,
                ClothingSubCategory.HOODIE,
                ClothingSubCategory.SWEATSHIRT,
                ClothingSubCategory.CARDIGAN,
                ClothingSubCategory.BOOT,
                ClothingSubCategory.SCARF
            )
        ) return true
        return isWinterOnlyItem(item)
    }

    private fun isDisallowedInWarm(item: ClothingItem): Boolean {
        if (item.subCategory in setOf(
                ClothingSubCategory.COAT,
                ClothingSubCategory.BOOT,
                ClothingSubCategory.SCARF,
                ClothingSubCategory.VEST
            )
        ) return true
        if (item.seasons.isNotEmpty() && item.seasons.all { it == Season.WINTER }) return true
        return WINTER_HEAVY_REGEX.containsMatchIn(foldedItemText(item))
    }

    private fun isDisallowedInCoolOrRainy(item: ClothingItem): Boolean {
        if (item.subCategory in setOf(
                ClothingSubCategory.SHORTS,
                ClothingSubCategory.SLIPPER,
                ClothingSubCategory.TANK
            )
        ) return true
        if (item.seasons.isNotEmpty() && item.seasons.all { it == Season.SUMMER }) return true
        return SUMMER_LIGHT_REGEX.containsMatchIn(foldedItemText(item))
    }

    private fun isDisallowedInCold(item: ClothingItem, hasWarmOrOuterLayer: Boolean): Boolean {
        if (isDisallowedInCoolOrRainy(item)) return true
        if (!hasWarmOrOuterLayer &&
            (item.subCategory == ClothingSubCategory.TSHIRT ||
                item.subCategory == ClothingSubCategory.CROP_TOP ||
                item.subCategory == ClothingSubCategory.POLO)
        ) return true
        return false
    }

    /**
     * Hard-veto validator for candidate outfits. Returns `null` if the outfit passes every
     * real-world styling, weather, layering, color, and pattern rule, or the first [OutfitVetoReason].
     */
    fun findOutfitVetoReason(
        items: List<ClothingItem>,
        weather: WeatherCondition? = null
    ): OutfitVetoReason? {
        val unique = items.distinctBy { it.id }
        if (unique.size < 2) return OutfitVetoReason.INCOMPLETE_OUTFIT

        val tops = unique.filter { it.category == ClothingCategory.TOP }
        val bottoms = unique.filter { it.category == ClothingCategory.BOTTOM }
        val outerwear = unique.filter { it.category == ClothingCategory.OUTERWEAR }
        val shoes = unique.filter { it.category == ClothingCategory.SHOES }
        val suits = unique.filter { it.category == ClothingCategory.SUIT }

        // 1. Category & Layering Conflicts
        if (outerwear.size > 1 || shoes.size > 1 || bottoms.size > 1 || suits.size > 1) {
            return OutfitVetoReason.CATEGORY_CONFLICT
        }

        if (suits.isNotEmpty()) {
            val suit = suits.first()
            if (bottoms.isNotEmpty()) return OutfitVetoReason.CATEGORY_CONFLICT
            val isDressOrJumpsuit = suit.subCategory == ClothingSubCategory.DRESS ||
                JUMPSUIT_REGEX.containsMatchIn(foldedItemText(suit))
            if (isDressOrJumpsuit && tops.isNotEmpty()) {
                return OutfitVetoReason.CATEGORY_CONFLICT
            }
            if (suit.subCategory == ClothingSubCategory.TRACKSUIT && tops.isNotEmpty()) {
                return OutfitVetoReason.CATEGORY_CONFLICT
            }
            if (suit.subCategory == ClothingSubCategory.SUIT_SET) {
                if (tops.size > 1) return OutfitVetoReason.CATEGORY_CONFLICT
                if (tops.any {
                        it.subCategory !in setOf(
                            ClothingSubCategory.SHIRT,
                            ClothingSubCategory.TSHIRT,
                            ClothingSubCategory.SWEATER
                        )
                    }
                ) return OutfitVetoReason.CATEGORY_CONFLICT
                if (outerwear.any { it.subCategory == ClothingSubCategory.BLAZER }) {
                    return OutfitVetoReason.CATEGORY_CONFLICT
                }
            }
        } else {
            if (tops.isEmpty() && outerwear.isNotEmpty()) {
                return OutfitVetoReason.UNLAYERED_OPEN_LAYER
            }
            if (bottoms.size != 1 || tops.isEmpty()) {
                return OutfitVetoReason.INCOMPLETE_OUTFIT
            }
            if (tops.size == 1 && tops.first().subCategory == ClothingSubCategory.CARDIGAN) {
                return OutfitVetoReason.UNLAYERED_OPEN_LAYER
            }
            if (tops.size == 2) {
                val ok = isValidTopLayerPair(tops[0], tops[1]) || isValidTopLayerPair(tops[1], tops[0])
                if (!ok) return OutfitVetoReason.CATEGORY_CONFLICT
            } else if (tops.size > 2) {
                return OutfitVetoReason.CATEGORY_CONFLICT
            }
            if (outerwear.isNotEmpty() && tops.none { isInnerBaseTop(it) }) {
                return OutfitVetoReason.UNLAYERED_OPEN_LAYER
            }
        }

        // 2. Formality / Style Clashes
        val hasAthleticBot = unique.any { isAthleticBottom(it) }
        val hasFormalUpperOrShoe = unique.any { isFormalUpperOrShoe(it) }
        if (hasAthleticBot && (hasFormalUpperOrShoe || unique.any { it.styleTag == StyleTag.FORMAL })) {
            return OutfitVetoReason.FORMALITY_CLASH
        }

        val hasTailoredTrouser = unique.any { isTailoredTrouserOrSuit(it) }
        if (hasTailoredTrouser && (unique.any { isRunningOrSlipperShoe(it) } || unique.any { isSportHoodieOrTrackTop(it) })) {
            return OutfitVetoReason.FORMALITY_CLASH
        }

        if (unique.any { it.subCategory == ClothingSubCategory.SLIPPER } &&
            unique.any {
                it.subCategory in setOf(
                    ClothingSubCategory.BLAZER,
                    ClothingSubCategory.SUIT_SET,
                    ClothingSubCategory.COAT,
                    ClothingSubCategory.TRENCH
                ) || it.styleTag == StyleTag.FORMAL || it.styleTag == StyleTag.SMART
            }
        ) {
            return OutfitVetoReason.FORMALITY_CLASH
        }

        if (unique.any { it.subCategory == ClothingSubCategory.TRACKSUIT } &&
            unique.any {
                it.subCategory in setOf(
                    ClothingSubCategory.BLAZER,
                    ClothingSubCategory.LOAFER,
                    ClothingSubCategory.HEELS,
                    ClothingSubCategory.TRENCH
                ) || it.styleTag == StyleTag.FORMAL
            }
        ) {
            return OutfitVetoReason.FORMALITY_CLASH
        }

        if (unique.any { it.styleTag == StyleTag.FORMAL } && unique.any { it.styleTag == StyleTag.SPORT }) {
            return OutfitVetoReason.FORMALITY_CLASH
        }

        // 3. Opposite Season Clash
        if (unique.any { isWinterOnlyItem(it) } && unique.any { isSummerOnlyItem(it) }) {
            return OutfitVetoReason.SEASON_CLASH
        }

        // 4. Weather Appropriateness
        if (weather != null) {
            when (weather) {
                WeatherCondition.HOT -> {
                    if (unique.any { isDisallowedInHot(it) }) return OutfitVetoReason.WEATHER_MISMATCH
                }
                WeatherCondition.WARM -> {
                    if (unique.any { isDisallowedInWarm(it) }) return OutfitVetoReason.WEATHER_MISMATCH
                }
                WeatherCondition.COOL, WeatherCondition.RAINY -> {
                    if (unique.any { isDisallowedInCoolOrRainy(it) }) return OutfitVetoReason.WEATHER_MISMATCH
                }
                WeatherCondition.COLD -> {
                    val hasWarmOrOuter = outerwear.isNotEmpty() || tops.any {
                        it.subCategory in setOf(
                            ClothingSubCategory.SWEATER,
                            ClothingSubCategory.HOODIE,
                            ClothingSubCategory.SWEATSHIRT,
                            ClothingSubCategory.CARDIGAN
                        )
                    }
                    if (unique.any { isDisallowedInCold(it, hasWarmOrOuter) }) {
                        return OutfitVetoReason.WEATHER_MISMATCH
                    }
                }
            }
        }

        // 5. Color Chaos (>2 clashing/unrelated vivid colors or 2 clashing vivid colors)
        val primaryColors = unique.mapNotNull { it.colors.firstOrNull() }
        val vividColors = primaryColors.distinct().filter { !isSafeNeutralGround(it) }
        if (vividColors.size >= 3) {
            val allSameToneFamily = isTonalFamilyMatch(vividColors) ||
                vividColors.map { it.hueGroup }.distinct().size == 1
            if (!allSameToneFamily) {
                return OutfitVetoReason.COLOR_CHAOS
            }
        }
        if (vividColors.size >= 2) {
            for (i in vividColors.indices) {
                for (j in i + 1 until vividColors.size) {
                    if (pairHarmonyScore(vividColors[i], vividColors[j]) < 50) {
                        return OutfitVetoReason.COLOR_CHAOS
                    }
                }
            }
        }

        // 6. Pattern Clash (>= 2 heavily patterned garments)
        if (unique.count { isPatternedItem(it) } >= 2) {
            return OutfitVetoReason.PATTERN_CLASH
        }

        return null
    }

    /**
     * Explains cleanly what piece or category is missing when no valid outfit can be produced
     * without violating hard rules (never forces nonsensical combinations).
     */
    fun diagnoseMissingPieces(
        items: List<ClothingItem>,
        weather: WeatherCondition,
        mood: OutfitMood? = null,
        lang: AppLanguage = AppLanguage.TR,
        genderPref: GenderPreference = GenderPreference.UNISEX
    ): MissingPieceDiagnosis {
        val eligible = items.filter { !it.isWishlist && !it.excludeFromOutfits }
        if (eligible.size < 2) {
            return MissingPieceDiagnosis(
                title = localizedText(
                    lang,
                    "Kombin için en az 2 parça gerekli",
                    "Add at least 2 pieces for outfits",
                    "Mindestens 2 Teile für Outfits nötig",
                    "Ajoutez au moins 2 pièces",
                    "Añade al menos 2 prendas",
                    "至少需要 2 件单品才能搭配"
                ),
                message = localizedText(
                    lang,
                    "Dolabına bir üst giyim ve bir alt giyim (veya tek parça elbise + ayakkabı) eklediğinde uyumlu kombinler otomatik oluşur.",
                    "Add a top and bottom (or a dress + shoes) to your closet to unlock clean outfit recommendations.",
                    "Füge ein Oberteil und eine Hose hinzu, um passende Outfits zu erhalten.",
                    "Ajoutez un haut et un bas pour recevoir des tenues cohérentes.",
                    "Añade una prenda superior e inferior para ver combinaciones limpias.",
                    "添加上装和下装后即可自动生成协调穿搭。"
                ),
                missingCategories = listOf(ClothingCategory.TOP, ClothingCategory.BOTTOM)
            )
        }

        val femaleOnlySubs = setOf(
            ClothingSubCategory.SKIRT,
            ClothingSubCategory.DRESS,
            ClothingSubCategory.HEELS,
            ClothingSubCategory.CROP_TOP
        )
        val pool = if (genderPref == GenderPreference.MALE) {
            eligible.filter { it.subCategory !in femaleOnlySubs }
        } else {
            eligible
        }

        val baseTops = pool.filter { isInnerBaseTop(it) }
        val cardigansOrOuter = pool.filter {
            it.category == ClothingCategory.OUTERWEAR || it.subCategory == ClothingSubCategory.CARDIGAN
        }
        val bottoms = pool.filter { it.category == ClothingCategory.BOTTOM }
        val suits = pool.filter { it.category == ClothingCategory.SUIT }
        val shoes = pool.filter { it.category == ClothingCategory.SHOES }
        val accessories = pool.filter { it.category == ClothingCategory.ACCESSORY }

        if (suits.isNotEmpty() && (baseTops.isEmpty() || bottoms.isEmpty()) &&
            shoes.isEmpty() && cardigansOrOuter.isEmpty() && accessories.isEmpty()
        ) {
            return MissingPieceDiagnosis(
                title = localizedText(
                    lang,
                    "Ayakkabı veya tamamlayıcı parça eksik",
                    "Missing shoes or finishing layer",
                    "Schuhe oder Ergänzungsteil fehlen",
                    "Chaussures ou pièce complémentaire manquantes",
                    "Falta calzado o prenda complementaria",
                    "缺少鞋履或搭配单品"
                ),
                message = localizedText(
                    lang,
                    "Elbise veya takımlarını tamamlayacak bir ayakkabı, dış giyim ya da aksesuar eklediğinde kombinlerin otomatik oluşur.",
                    "Add shoes, outerwear, or an accessory to pair cleanly with your dresses or suits."
                ),
                missingCategories = listOf(ClothingCategory.SHOES)
            )
        }

        if (baseTops.isEmpty() && suits.isEmpty()) {
            val hasOpenLayer = cardigansOrOuter.isNotEmpty()
            return MissingPieceDiagnosis(
                title = localizedText(
                    lang,
                    if (hasOpenLayer) "İç katman üst giyim eksik" else "Üst giyim eksik",
                    if (hasOpenLayer) "Missing inner base top" else "Missing tops",
                    if (hasOpenLayer) "Basis-Oberteil fehlt" else "Oberteil fehlt",
                    if (hasOpenLayer) "Haut de base manquant" else "Haut manquant",
                    if (hasOpenLayer) "Falta prenda superior base" else "Falta parte superior",
                    if (hasOpenLayer) "缺少内搭上装" else "缺少上装"
                ),
                message = localizedText(
                    lang,
                    if (hasOpenLayer) "Ceket, blazer veya hırkanın içine giyebileceğin bir tişört, gömlek ya da triko eklediğinde kombinlerin hazır olur."
                    else "Dolabına tişört, gömlek veya kazak eklediğinde alt parçalarınla uyumlu kombinler üretilir.",
                    if (hasOpenLayer) "Add a T-shirt, shirt, or knit to wear under your jacket, blazer, or cardigan."
                    else "Add a T-shirt, shirt, or knit top to pair cleanly with your bottoms.",
                    "Füge ein T-Shirt, Hemd oder Pullover hinzu.",
                    "Ajoutez un t-shirt, une chemise ou un pull.",
                    "Añade una camiseta, camisa o suéter.",
                    "添加 T恤、衬衫或毛衣即可生成完整穿搭。"
                ),
                missingCategories = listOf(ClothingCategory.TOP)
            )
        }

        if (bottoms.isEmpty() && suits.isEmpty()) {
            return MissingPieceDiagnosis(
                title = localizedText(
                    lang,
                    "Alt giyim eksik",
                    "Missing bottoms",
                    "Hose oder Rock fehlt",
                    "Bas manquant",
                    "Falta parte inferior",
                    "缺少下装"
                ),
                message = localizedText(
                    lang,
                    "Pantolon, jean, chino veya etek eklediğinde üst parçalarınla uyumlu kombinler otomatik hazırlanır.",
                    "Add jeans, trousers, chinos, or a skirt to generate clean combinations with your tops.",
                    "Füge Jeans, Hosen oder einen Rock hinzu.",
                    "Ajoutez un jean, un pantalon ou une jupe.",
                    "Añade jeans, pantalón o falda.",
                    "添加牛仔裤、长裤或半身裙即可生成搭配。"
                ),
                missingCategories = listOf(ClothingCategory.BOTTOM)
            )
        }

        val weatherFitTops = baseTops.filter {
            when (weather) {
                WeatherCondition.HOT -> !isDisallowedInHot(it)
                WeatherCondition.WARM -> !isDisallowedInWarm(it)
                WeatherCondition.COOL, WeatherCondition.RAINY -> !isDisallowedInCoolOrRainy(it)
                WeatherCondition.COLD -> !isDisallowedInCoolOrRainy(it)
            }
        }
        val weatherFitBottoms = bottoms.filter {
            when (weather) {
                WeatherCondition.HOT -> !isDisallowedInHot(it)
                WeatherCondition.WARM -> !isDisallowedInWarm(it)
                WeatherCondition.COOL, WeatherCondition.RAINY, WeatherCondition.COLD -> !isDisallowedInCoolOrRainy(it)
            }
        }
        if (weatherFitTops.isEmpty() || weatherFitBottoms.isEmpty()) {
            val missingCats = buildList {
                if (weatherFitTops.isEmpty()) add(ClothingCategory.TOP)
                if (weatherFitBottoms.isEmpty()) add(ClothingCategory.BOTTOM)
                if (weather == WeatherCondition.COLD && pool.none { it.category == ClothingCategory.OUTERWEAR }) {
                    add(ClothingCategory.OUTERWEAR)
                }
            }
            val hintTr = when (weather) {
                WeatherCondition.HOT -> "Sıcak hava (25°C+) için ince bir tişört/gömlek ve şort, etek ya da hafif pantolon ekle."
                WeatherCondition.COLD -> "Soğuk hava (10°C altı) için kazak/hoodie, uzun pantolon veya dış giyim katmanı ekle."
                WeatherCondition.RAINY -> "Yağmurlu hava için uzun pantolon ve kapalı üst/dış giyim ekle."
                else -> "${weather.displayLabel(lang)} havasına uygun üst ve alt parçalar eklediğinde temiz kombinler oluşur."
            }
            val hintEn = when (weather) {
                WeatherCondition.HOT -> "Add breathable tops and shorts, skirts, or light trousers for hot weather (25°C+)."
                WeatherCondition.COLD -> "Add a warm sweater/hoodie, long trousers, or outerwear for cold weather (<10°C)."
                WeatherCondition.RAINY -> "Add long trousers and a protective top or jacket for rainy weather."
                else -> "Add weather-appropriate tops and bottoms for ${weather.displayLabel(lang)}."
            }
            return MissingPieceDiagnosis(
                title = localizedText(
                    lang,
                    "${weather.displayLabel(lang)} için uygun parça eksik",
                    "Missing pieces for ${weather.displayLabel(lang)}",
                    "Passende Teile für ${weather.displayLabel(lang)} fehlen",
                    "Pièces adaptées à la météo manquantes",
                    "Faltan prendas para este clima",
                    "缺少适合当前天气的单品"
                ),
                message = localizedText(lang, hintTr, hintEn),
                missingCategories = missingCats
            )
        }

        val moodSuffixTr = mood?.let { " (${it.label(lang)})" }.orEmpty()
        val moodSuffixEn = mood?.let { " (${it.label(lang)})" }.orEmpty()
        return MissingPieceDiagnosis(
            title = localizedText(
                lang,
                "Uyumlu eşleşme için tamamlayıcı parça eksik$moodSuffixTr",
                "Add a matching piece for clean combos$moodSuffixEn",
                "Passendes Ergänzungsteil fehlt",
                "Pièce complémentaire manquante",
                "Falta una prenda compatible",
                "缺少风格或色系协调的单品"
            ),
            message = localizedText(
                lang,
                "Mevcut parçalar stil, mevsim veya renk uyumu açısından çakışıyor. Nötr tonlu (siyah, beyaz, ekru, bej, lacivert) temel bir üst, jean veya sneaker ekle.",
                "Current pieces clash in formality, season, or color. Adding a neutral staple (black, white, ecru, beige, or navy) top, jeans, or clean sneakers unlocks harmonious looks.",
                "Aktuelle Teile passen stilistisch oder farblich nicht zusammen. Ein neutrales Basic löst dies sofort.",
                "Les pièces actuelles s'opposent en style ou en couleur. Ajoutez un basique neutre.",
                "Las prendas actuales chocan en estilo o color. Añade un básico neutro.",
                "现有单品在风格、季节或配色上有冲突，添加中性色基础款即可解锁和谐穿搭。"
            ),
            missingCategories = listOf(ClothingCategory.TOP, ClothingCategory.BOTTOM)
        )
    }

    private fun isTonalFamilyMatch(colors: List<GarmentColor>): Boolean {
        if (colors.size < 2) return false
        val distinct = colors.distinct()
        if (distinct.size == 1) return true
        val families = listOf(
            setOf(GarmentColor.BLACK, GarmentColor.CHARCOAL, GarmentColor.GRAY),
            setOf(GarmentColor.WHITE, GarmentColor.ECRU, GarmentColor.LIGHT_GRAY, GarmentColor.CHAMPAGNE),
            setOf(GarmentColor.BEIGE, GarmentColor.SAND, GarmentColor.STONE, GarmentColor.CAMEL, GarmentColor.BROWN, GarmentColor.CHOCOLATE),
            setOf(GarmentColor.NAVY, GarmentColor.SLATE_BLUE, GarmentColor.DENIM, GarmentColor.ICE_BLUE, GarmentColor.SKY),
            setOf(GarmentColor.OLIVE, GarmentColor.SAGE, GarmentColor.FOREST, GarmentColor.GREEN)
        )
        return families.any { fam -> distinct.all { it in fam } }
    }

    private fun matchingStyleTemplates(
        items: List<ClothingItem>,
        weather: WeatherCondition
    ): List<OutfitStyleTemplate> {
        val tops = items.filter { it.category == ClothingCategory.TOP }
        val outerwear = items.filter { it.category == ClothingCategory.OUTERWEAR }
        val primaryColors = items.mapNotNull { it.colors.firstOrNull() }
        val result = mutableListOf<OutfitStyleTemplate>()

        val hasLayering = tops.size >= 2 || (outerwear.isNotEmpty() && tops.isNotEmpty())
        if (hasLayering) result.add(OutfitStyleTemplate.LAYERED)

        if (isTonalFamilyMatch(primaryColors)) {
            result.add(OutfitStyleTemplate.MONOCHROME)
        }

        val earthCount = primaryColors.count { it in EARTH_TONE_COLORS }
        if (earthCount >= 2 && primaryColors.all { it in EARTH_TONE_COLORS || isSafeNeutralGround(it) }) {
            result.add(OutfitStyleTemplate.EARTH_TONES)
        }

        val hasEvening = items.any {
            it.subCategory in setOf(
                ClothingSubCategory.DRESS,
                ClothingSubCategory.SUIT_SET,
                ClothingSubCategory.HEELS
            )
        } || (
            items.any { it.subCategory in setOf(ClothingSubCategory.BLAZER, ClothingSubCategory.SHIRT) } &&
                items.any { it.subCategory in setOf(ClothingSubCategory.LOAFER, ClothingSubCategory.BOOT, ClothingSubCategory.PANTS, ClothingSubCategory.SKIRT) } &&
                items.any { it.colors.firstOrNull() in setOf(GarmentColor.BLACK, GarmentColor.NAVY, GarmentColor.BURGUNDY, GarmentColor.WINE, GarmentColor.CHAMPAGNE, GarmentColor.CHOCOLATE) }
            )
        if (hasEvening) result.add(OutfitStyleTemplate.EVENING_CHIC)

        val hasSmart = items.any {
            it.subCategory in setOf(
                ClothingSubCategory.SHIRT,
                ClothingSubCategory.POLO,
                ClothingSubCategory.BLAZER,
                ClothingSubCategory.CHINO,
                ClothingSubCategory.LOAFER,
                ClothingSubCategory.TRENCH
            ) || it.styleTag == StyleTag.SMART || it.styleTag == StyleTag.FORMAL
        } && items.none { isAthleticBottom(it) || it.subCategory == ClothingSubCategory.HOODIE }
        if (hasSmart) result.add(OutfitStyleTemplate.SMART_CASUAL)

        val hasStreet = items.any {
            it.subCategory in setOf(
                ClothingSubCategory.HOODIE,
                ClothingSubCategory.SWEATSHIRT,
                ClothingSubCategory.CARGO,
                ClothingSubCategory.SWEATPANTS,
                ClothingSubCategory.TRACKSUIT
            )
        } || (items.any { it.subCategory == ClothingSubCategory.SNEAKER } && items.any { it.subCategory == ClothingSubCategory.JEANS || it.subCategory == ClothingSubCategory.CAP })
        if (hasStreet) result.add(OutfitStyleTemplate.STREETWEAR)

        val isWeatherSpecial = when (weather) {
            WeatherCondition.RAINY -> items.any { it.subCategory in setOf(ClothingSubCategory.TRENCH, ClothingSubCategory.JACKET, ClothingSubCategory.BOOT) }
            WeatherCondition.COLD -> items.any { it.subCategory in setOf(ClothingSubCategory.COAT, ClothingSubCategory.SCARF, ClothingSubCategory.BOOT, ClothingSubCategory.SWEATER) }
            WeatherCondition.HOT -> items.any { it.subCategory in setOf(ClothingSubCategory.SHORTS, ClothingSubCategory.DRESS, ClothingSubCategory.SKIRT, ClothingSubCategory.TANK, ClothingSubCategory.SLIPPER) }
            else -> items.count { it.seasons.contains(weather.preferredSeason) } >= 2
        }
        if (isWeatherSpecial) result.add(OutfitStyleTemplate.WEATHER_SPECIAL)

        val allNeutral = primaryColors.all { isSafeNeutralGround(it) }
        if (allNeutral || result.isEmpty()) {
            result.add(OutfitStyleTemplate.MINIMAL_CLEAN)
        }
        return result.distinct()
    }

    private fun buildPieceSpecificStyleNote(
        items: List<ClothingItem>,
        template: OutfitStyleTemplate,
        harmonyNote: String,
        lang: AppLanguage
    ): String {
        val sorted = sortTopToBottom(items)
        val outer = sorted.firstOrNull { it.category == ClothingCategory.OUTERWEAR }
        val tops = sorted.filter { it.category == ClothingCategory.TOP }
        val bottom = sorted.firstOrNull { it.category == ClothingCategory.BOTTOM }
        val suit = sorted.firstOrNull { it.category == ClothingCategory.SUIT }
        val shoe = sorted.firstOrNull { it.category == ClothingCategory.SHOES }

        fun pieceLabel(it: ClothingItem): String {
            val col = it.colors.firstOrNull()?.display(lang)?.substringBefore(" /")?.trim().orEmpty()
            val sub = it.subCategory.display(lang)
            return if (col.isNotEmpty()) "$col $sub" else sub
        }

        val summaryTr: String
        val summaryEn: String
        if (suit != null) {
            val sLbl = pieceLabel(suit)
            val finish = outer?.let { pieceLabel(it) } ?: shoe?.let { pieceLabel(it) }
            summaryTr = if (finish != null) "$sLbl ve $finish ile dengeli ${template.trLabel.lowercase(Locale.forLanguageTag("tr"))}"
            else "$sLbl merkezli temiz ${template.trLabel.lowercase(Locale.forLanguageTag("tr"))}"
            summaryEn = if (finish != null) "$sLbl finished with $finish for a clean ${template.enLabel.lowercase(Locale.US)}"
            else "$sLbl anchored ${template.enLabel.lowercase(Locale.US)}"
        } else if (tops.size >= 2) {
            val inner = tops.firstOrNull { it.subCategory in setOf(ClothingSubCategory.TSHIRT, ClothingSubCategory.TANK, ClothingSubCategory.POLO, ClothingSubCategory.CROP_TOP) } ?: tops[0]
            val over = tops.first { it.id != inner.id }
            val bLbl = bottom?.let { pieceLabel(it) }.orEmpty()
            summaryTr = "${pieceLabel(inner)} üstüne ${pieceLabel(over)} katmanı ve $bLbl dengesi"
            summaryEn = "${pieceLabel(inner)} layered under ${pieceLabel(over)} with $bLbl"
        } else if (outer != null && tops.isNotEmpty() && bottom != null) {
            summaryTr = "${pieceLabel(tops.first())} + ${pieceLabel(outer)} katmanı ve ${pieceLabel(bottom)} uyumu"
            summaryEn = "${pieceLabel(tops.first())} under ${pieceLabel(outer)} paired with ${pieceLabel(bottom)}"
        } else if (tops.isNotEmpty() && bottom != null) {
            val shPartTr = shoe?.let { " · ${pieceLabel(it)}" }.orEmpty()
            val shPartEn = shoe?.let { " · ${pieceLabel(it)}" }.orEmpty()
            summaryTr = "${pieceLabel(tops.first())} ve ${pieceLabel(bottom)}$shPartTr"
            summaryEn = "${pieceLabel(tops.first())} paired with ${pieceLabel(bottom)}$shPartEn"
        } else {
            summaryTr = template.trLabel
            summaryEn = template.enLabel
        }

        val detail = localizedText(lang, summaryTr, summaryEn)
        return "$detail · $harmonyNote"
    }

    private fun generateValidCandidatesForWeather(
        pool: List<ClothingItem>,
        weather: WeatherCondition,
        recentSignatures: List<String>,
        lastUsedPrimaryIds: Set<String>,
        lang: AppLanguage,
        genderPref: GenderPreference,
        flatteringColors: Set<GarmentColor>
    ): List<ScoredCandidate> {
        val tops = pool.filter { it.category == ClothingCategory.TOP }
        val baseTops = tops.filter { isInnerBaseTop(it) }
        val overTops = tops.filter { it.subCategory in setOf(ClothingSubCategory.CARDIGAN, ClothingSubCategory.SHIRT, ClothingSubCategory.SWEATER) }
        val bottoms = pool.filter { it.category == ClothingCategory.BOTTOM }
        val outerwear = pool.filter { it.category == ClothingCategory.OUTERWEAR }
        val shoes = pool.filter { it.category == ClothingCategory.SHOES }
        val accessories = pool.filter { it.category == ClothingCategory.ACCESSORY }
        val suits = pool.filter { it.category == ClothingCategory.SUIT }

        val candidatesBySig = LinkedHashMap<String, ScoredCandidate>()

        fun consider(rawList: List<ClothingItem>) {
            val sortedItems = sortTopToBottom(rawList.distinctBy { it.id })
            if (findOutfitVetoReason(sortedItems, weather) != null) return
            val sig = sortedItems.joinToString("-") { it.id }
            if (candidatesBySig.containsKey(sig)) return
            candidatesBySig[sig] = scoreCandidate(
                items = sortedItems,
                weather = weather,
                recentSignatures = recentSignatures,
                lastUsedPrimaryIds = lastUsedPrimaryIds,
                lang = lang,
                genderPref = genderPref,
                flatteringColors = flatteringColors
            )
        }

        fun pickBestCompatibleShoe(base: List<ClothingItem>, preferAltIdx: Int = 0): ClothingItem? {
            val validShoes = shoes
                .filter { s -> findOutfitVetoReason(base + s, weather) == null }
                .sortedByDescending { s ->
                    calculateColorHarmony(base + s, lang).first + weatherScore(s, weather)
                }
            if (validShoes.isEmpty()) return null
            return validShoes[preferAltIdx % validShoes.size]
        }

        fun pickBestCompatibleOuter(base: List<ClothingItem>, preferAltIdx: Int = 0): ClothingItem? {
            if (weather == WeatherCondition.HOT) return null
            val validOuter = outerwear
                .filter { o -> findOutfitVetoReason(base + o, weather) == null }
                .sortedByDescending { o ->
                    calculateColorHarmony(base + o, lang).first + weatherScore(o, weather)
                }
            if (validOuter.isEmpty()) return null
            return validOuter[preferAltIdx % validOuter.size]
        }

        fun pickOptionalAccessory(base: List<ClothingItem>): ClothingItem? {
            return accessories
                .filter { a -> weatherScore(a, weather) >= 0 && findOutfitVetoReason(base + a, weather) == null }
                .maxByOrNull { a -> calculateColorHarmony(base + a, lang).first + weatherScore(a, weather) }
        }

        fun stratifiedPool(source: List<ClothingItem>, maxTotal: Int): List<ClothingItem> {
            if (source.size <= maxTotal) return source.sortedByDescending { weatherScore(it, weather) }
            val byGroup = source.groupBy { it.styleTag to it.subCategory }
                .values
                .map { grp -> grp.sortedByDescending { weatherScore(it, weather) } }
                .sortedByDescending { weatherScore(it.first(), weather) }
            val picked = ArrayList<ClothingItem>(maxTotal)
            var depth = 0
            while (picked.size < maxTotal) {
                var added = false
                for (grp in byGroup) {
                    if (depth < grp.size) {
                        picked.add(grp[depth])
                        added = true
                        if (picked.size >= maxTotal) break
                    }
                }
                if (!added) break
                depth++
            }
            return picked
        }

        if (baseTops.isNotEmpty() && bottoms.isNotEmpty()) {
            val topPool = stratifiedPool(baseTops, 36)
            val bottomPool = stratifiedPool(bottoms, 28)

            topPool.forEachIndexed { tIdx, top ->
                bottomPool.forEachIndexed { bIdx, bottom ->
                    // Quick pair check before adding outer/shoes
                    val pairBase = listOf(top, bottom)
                    val pairHasValidCore = findOutfitVetoReason(pairBase, null) == null
                    if (!pairHasValidCore) return@forEachIndexed

                    // Variant A: Clean base (top + bottom + compatible shoe)
                    val cleanList = mutableListOf(top, bottom)
                    pickBestCompatibleShoe(cleanList, tIdx + bIdx)?.let { cleanList.add(it) }
                    consider(cleanList)

                    // Variant B: Outer-layered variant (when weather != HOT and outerwear exists)
                    val bestOuter = pickBestCompatibleOuter(pairBase, tIdx + bIdx)
                    if (bestOuter != null) {
                        val layeredOuter = mutableListOf(top, bottom, bestOuter)
                        pickBestCompatibleShoe(layeredOuter, bIdx)?.let { layeredOuter.add(it) }
                        pickOptionalAccessory(layeredOuter)?.let { acc ->
                            if ((tIdx + bIdx) % 2 == 0) layeredOuter.add(acc)
                        }
                        consider(layeredOuter)
                    }

                    // Variant C: 2-top layered template (inner base top + open shirt / cardigan / knit over shirt)
                    if (weather != WeatherCondition.HOT && overTops.isNotEmpty()) {
                        val validOver = overTops.firstOrNull { ov ->
                            isValidTopLayerPair(top, ov) && findOutfitVetoReason(listOf(top, ov, bottom), weather) == null
                        }
                        if (validOver != null) {
                            val topLayered = mutableListOf(top, validOver, bottom)
                            pickBestCompatibleShoe(topLayered, tIdx)?.let { topLayered.add(it) }
                            consider(topLayered)
                        }
                    }
                }
            }
        }

        // One-piece suits / dresses / tracksuits
        suits.forEachIndexed { sIdx, suit ->
            val base = mutableListOf(suit)
            val bestOuter = if (weather != WeatherCondition.HOT) {
                outerwear
                    .filter { o -> findOutfitVetoReason(base + o, weather) == null }
                    .maxByOrNull { o -> calculateColorHarmony(base + o, lang).first + weatherScore(o, weather) }
            } else null

            val bestShoe = shoes
                .filter { sh -> findOutfitVetoReason(base + sh, weather) == null }
                .maxByOrNull { sh -> calculateColorHarmony(base + sh, lang).first + weatherScore(sh, weather) }

            if (bestShoe != null) {
                val simpleSuit = mutableListOf(suit, bestShoe)
                if (genderPref == GenderPreference.FEMALE) {
                    accessories.firstOrNull {
                        it.subCategory == ClothingSubCategory.BAG && findOutfitVetoReason(simpleSuit + it, weather) == null
                    }?.let { simpleSuit.add(it) }
                }
                consider(simpleSuit)

                if (bestOuter != null) {
                    val layeredSuit = mutableListOf(suit, bestOuter, bestShoe)
                    consider(layeredSuit)
                }
            } else if (bestOuter != null) {
                consider(listOf(suit, bestOuter))
            } else {
                val acc = pickOptionalAccessory(listOf(suit))
                if (acc != null && sIdx >= 0) consider(listOf(suit, acc))
            }
        }

        return candidatesBySig.values.toList()
    }

    fun suggestOutfits(
        items: List<ClothingItem>,
        weather: WeatherCondition,
        targetDayLabel: String,
        recentSignatures: MutableList<String>,
        lastUsedPrimaryIds: MutableSet<String>,
        count: Int = 3,
        lang: AppLanguage = AppLanguage.TR,
        genderPref: GenderPreference = GenderPreference.UNISEX,
        flatteringColors: Set<GarmentColor> = emptySet()
    ): List<OutfitSuggestion> {
        val eligibleItems = items.filter { !it.isWishlist && !it.excludeFromOutfits }
        if (eligibleItems.size < 2) return emptyList()

        val femaleOnlySubs = setOf(
            ClothingSubCategory.SKIRT,
            ClothingSubCategory.DRESS,
            ClothingSubCategory.HEELS,
            ClothingSubCategory.CROP_TOP
        )
        val filteredPool = if (genderPref == GenderPreference.MALE) {
            eligibleItems.filter { it.subCategory !in femaleOnlySubs }
        } else {
            eligibleItems
        }
        if (filteredPool.size < 2) return emptyList()

        // Generate valid outfits strictly obeying ALL hard vetos for the requested weather (never bypass weather vetos)
        val effectiveWeather = weather
        val candidates = generateValidCandidatesForWeather(
            pool = filteredPool,
            weather = weather,
            recentSignatures = recentSignatures,
            lastUsedPrimaryIds = lastUsedPrimaryIds,
            lang = lang,
            genderPref = genderPref,
            flatteringColors = flatteringColors
        )

        // Never force nonsensical fallback outfits when closet cannot form a clean combo
        if (candidates.isEmpty()) return emptyList()

        val remaining = candidates.toMutableList()
        val chosen = mutableListOf<Pair<ScoredCandidate, OutfitStyleTemplate>>()
        val chosenSignatures = mutableSetOf<String>()
        val chosenTopBottomPairs = mutableSetOf<String>()
        val chosenTemplates = mutableSetOf<OutfitStyleTemplate>()
        val usedItemIdsInBatch = mutableMapOf<String, Int>()

        fun topBottomPairKey(list: List<ClothingItem>): String {
            val suit = list.firstOrNull { it.category == ClothingCategory.SUIT }
            if (suit != null) return "suit:${suit.id}"
            val topIds = list.filter { it.category == ClothingCategory.TOP }.map { it.id }.sorted().joinToString(",")
            val botId = list.firstOrNull { it.category == ClothingCategory.BOTTOM }?.id.orEmpty()
            return "$topIds|$botId"
        }

        while (chosen.size < count && remaining.isNotEmpty()) {
            val ranked = remaining.mapNotNull { cand ->
                if (cand.signature in chosenSignatures) return@mapNotNull null
                val tbKey = topBottomPairKey(cand.items)
                val samePairPenalty = if (tbKey in chosenTopBottomPairs) 120 else 0
                val sharedPiecePenalty = cand.items.sumOf { (usedItemIdsInBatch[it.id] ?: 0) * 16 }
                val bestTemplate = cand.matchingTemplates.firstOrNull { it !in chosenTemplates }
                    ?: cand.primaryTemplate
                val templateBonus = if (bestTemplate !in chosenTemplates) 14 else 0
                val dynamicScore = cand.totalScore + templateBonus - samePairPenalty - sharedPiecePenalty
                Triple(cand, bestTemplate, dynamicScore)
            }.sortedByDescending { it.third }

            val pick = ranked.firstOrNull() ?: break
            val (cand, chosenTemplate, _) = pick
            val tbKey = topBottomPairKey(cand.items)
            // If we already have >= 1 outfit and every remaining candidate repeats the exact same top+bottom pair
            // AND shares >= 2 core pieces, skip adding redundant duplicates unless only 1 unique pair exists
            if (chosen.isNotEmpty() && tbKey in chosenTopBottomPairs && ranked.size == 1) {
                remaining.remove(cand)
                continue
            }
            if (chosen.isNotEmpty() && tbKey in chosenTopBottomPairs) {
                val hasFreshPair = ranked.any { topBottomPairKey(it.first.items) !in chosenTopBottomPairs }
                if (hasFreshPair) {
                    remaining.remove(cand)
                    continue
                }
            }

            chosen.add(cand to chosenTemplate)
            chosenSignatures.add(cand.signature)
            chosenTopBottomPairs.add(tbKey)
            chosenTemplates.add(chosenTemplate)
            cand.items.forEach { itItem ->
                usedItemIdsInBatch[itItem.id] = (usedItemIdsInBatch[itItem.id] ?: 0) + 1
            }
            remaining.remove(cand)
        }

        lastUsedPrimaryIds.clear()
        chosen.forEach { (cand, _) ->
            recentSignatures.add(cand.signature)
            cand.items.take(2).forEach { lastUsedPrimaryIds.add(it.id) }
        }
        while (recentSignatures.size > 18) {
            recentSignatures.removeAt(0)
        }

        return chosen.map { (cand, template) ->
            val sortedItems = sortTopToBottom(cand.items)
            val title = "${effectiveWeather.emoji} $targetDayLabel · ${template.label(lang)}"
            val richNote = buildPieceSpecificStyleNote(
                items = sortedItems,
                template = template,
                harmonyNote = cand.harmonyNote,
                lang = lang
            )
            OutfitSuggestion(
                title = title,
                items = sortedItems,
                harmonyScore = cand.harmonyScore,
                harmonyNote = richNote,
                weatherReason = effectiveWeather.displayHint(lang),
                styleTemplate = template
            )
        }
    }

    suspend fun searchDestinations(
        query: String,
        lang: AppLanguage = AppLanguage.TR
    ): List<DestinationPlace> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext emptyList()

        val presets = buildList {
            TurkishCity.entries.forEach { add(DestinationPlace(it.label, "Türkiye", it.lat, it.lon)) }
            add(DestinationPlace("Muğla / Bodrum", "Türkiye", 37.0344, 27.4305))
            add(DestinationPlace("Çeşme", "Türkiye", 38.3228, 26.3025))
            add(DestinationPlace("Kapadokya / Nevşehir", "Türkiye", 38.6244, 34.7239))
            add(DestinationPlace("Paris", "France", 48.8566, 2.3522))
            add(DestinationPlace("London", "UK", 51.5072, -0.1276))
            add(DestinationPlace("Berlin", "Germany", 52.5200, 13.4050))
            add(DestinationPlace("Barcelona", "Spain", 41.3874, 2.1686))
            add(DestinationPlace("Madrid", "Spain", 40.4168, -3.7038))
            add(DestinationPlace("Rome", "Italy", 41.9028, 12.4964))
            add(DestinationPlace("Amsterdam", "Netherlands", 52.3676, 4.9041))
            add(DestinationPlace("Bakü", "Azerbaijan", 40.4093, 49.8671))
            add(DestinationPlace("Dubai", "UAE", 25.2048, 55.2708))
            add(DestinationPlace("New York", "USA", 40.7128, -74.0060))
        }

        val results = mutableListOf<DestinationPlace>()
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val endpoint = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=5&language=${lang.code}&format=json"
        val conn = SecurityGuards.openSafeHttpsGet(
            initialUrl = endpoint,
            allowedHosts = setOf("geocoding-api.open-meteo.com"),
            maxRedirects = 1,
            connectTimeoutMs = 4500,
            readTimeoutMs = 4500
        )
        if (conn != null) {
            try {
                val body = readBoundedUtf8(conn)
                val arr = JSONObject(body).optJSONArray("results")
                if (arr != null) {
                    for (i in 0 until minOf(arr.length(), 5)) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val name = obj.optString("name").trim()
                        val country = obj.optString("country").trim()
                        val lat = obj.optDouble("latitude", Double.NaN)
                        val lon = obj.optDouble("longitude", Double.NaN)
                        if (name.isNotBlank() && !lat.isNaN() && !lon.isNaN()) {
                            results.add(DestinationPlace(name, country, lat, lon))
                        }
                    }
                }
            } catch (_: Exception) {
                // Fall through to local city presets
            } finally {
                conn.disconnect()
            }
        }

        if (results.isEmpty()) {
            val lower = clean.lowercase(Locale.ROOT)
            presets.filter { it.name.lowercase(Locale.ROOT).contains(lower) || it.country.lowercase(Locale.ROOT).contains(lower) }
        } else {
            results
        }
    }

    fun generateTravelPlan(
        items: List<ClothingItem>,
        destinationLabel: String,
        forecasts: List<DailyForecast>,
        tripDays: Int,
        lang: AppLanguage = AppLanguage.TR,
        genderPref: GenderPreference = GenderPreference.UNISEX,
        flatteringColors: Set<GarmentColor> = emptySet()
    ): TravelPackingPlan {
        val eligibleItems = items.filter { !it.isWishlist && !it.excludeFromOutfits }
        if (eligibleItems.size < 2 || forecasts.isEmpty()) {
            return TravelPackingPlan(destinationLabel, emptyList(), emptyList())
        }
        val daysCount = tripDays.coerceIn(2, 7)
        val activeDays = (0 until daysCount).map { idx ->
            forecasts.getOrElse(idx) { forecasts.last() }
        }

        // Keep bottoms, outerwear, and shoes realistic like a true capsule suitcase
        val dominantCondition = activeDays
            .groupingBy { it.condition }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key ?: activeDays.first().condition

        val bottomBudget = if (daysCount <= 3) 2 else 3
        val outerBudget = if (activeDays.all { it.condition == WeatherCondition.HOT }) 0 else 2
        val shoeBudget = if (daysCount >= 5) 2 else 1

        val capsuleBottoms = eligibleItems.filter { it.category == ClothingCategory.BOTTOM }
            .sortedByDescending { weatherScore(it, dominantCondition) }
            .take(bottomBudget)
        val capsuleOuterwear = eligibleItems.filter { it.category == ClothingCategory.OUTERWEAR }
            .sortedByDescending { weatherScore(it, dominantCondition) }
            .take(outerBudget)
        val capsuleShoes = eligibleItems.filter { it.category == ClothingCategory.SHOES }
            .sortedByDescending { weatherScore(it, dominantCondition) }
            .take(shoeBudget)

        val travelPool = (
            eligibleItems.filter { it.category == ClothingCategory.TOP || it.category == ClothingCategory.SUIT || it.category == ClothingCategory.ACCESSORY } +
                capsuleBottoms + capsuleOuterwear + capsuleShoes
            ).distinctBy { it.id }
            .let { if (it.size >= 2) it else eligibleItems }

        val usedSignatures = mutableListOf<String>()
        val lastPrimary = mutableSetOf<String>()
        val dayPlans = mutableListOf<TravelDayPlan>()

        activeDays.forEachIndexed { idx, dayForecast ->
            val dayName = localizedText(
                lang,
                "${idx + 1}. Gün",
                "Day ${idx + 1}",
                "Tag ${idx + 1}",
                "Jour ${idx + 1}",
                "Día ${idx + 1}",
                "第${idx + 1}天"
            )
            val pick = suggestOutfits(
                items = travelPool,
                weather = dayForecast.condition,
                targetDayLabel = "$dayName · ${dayForecast.maxTempC}°C",
                recentSignatures = usedSignatures,
                lastUsedPrimaryIds = lastPrimary,
                count = 1,
                lang = lang,
                genderPref = genderPref,
                flatteringColors = flatteringColors
            ).firstOrNull()

            if (pick != null) {
                dayPlans.add(
                    TravelDayPlan(
                        dayNumber = idx + 1,
                        forecast = dayForecast,
                        outfit = pick
                    )
                )
            }
        }

        val checklist = sortTopToBottom(
            dayPlans.flatMap { it.outfit.items }.distinctBy { it.id }
        )

        return TravelPackingPlan(
            destinationLabel = destinationLabel,
            dayPlans = dayPlans,
            packingChecklist = checklist
        )
    }

    private fun scoreCandidate(
        items: List<ClothingItem>,
        weather: WeatherCondition,
        recentSignatures: List<String>,
        lastUsedPrimaryIds: Set<String>,
        lang: AppLanguage = AppLanguage.TR,
        genderPref: GenderPreference = GenderPreference.UNISEX,
        flatteringColors: Set<GarmentColor> = emptySet()
    ): ScoredCandidate {
        val signature = items.map { it.id }.sorted().joinToString("-")
        val (harmony, harmonyNote) = calculateColorHarmony(items, lang)
        val avgWeatherFit = items.sumOf { weatherScore(it, weather) } / items.size.coerceAtLeast(1)

        var bonus = 0
        if (genderPref == GenderPreference.MALE) {
            val hasMenTop = items.any {
                it.subCategory in setOf(
                    ClothingSubCategory.HOODIE, ClothingSubCategory.SWEATSHIRT,
                    ClothingSubCategory.TSHIRT, ClothingSubCategory.SHIRT, ClothingSubCategory.POLO
                )
            }
            val hasMenBottom = items.any {
                it.subCategory in setOf(
                    ClothingSubCategory.JEANS, ClothingSubCategory.CARGO,
                    ClothingSubCategory.CHINO, ClothingSubCategory.PANTS
                )
            }
            if (hasMenTop && hasMenBottom) bonus += 4
        } else if (genderPref == GenderPreference.FEMALE) {
            val hasFemCoord = items.any {
                it.subCategory in setOf(
                    ClothingSubCategory.CROP_TOP, ClothingSubCategory.BLAZER,
                    ClothingSubCategory.TRENCH, ClothingSubCategory.CARDIGAN,
                    ClothingSubCategory.SKIRT, ClothingSubCategory.DRESS, ClothingSubCategory.JEANS
                )
            }
            if (hasFemCoord) bonus += 4
        }

        if (flatteringColors.isNotEmpty()) {
            bonus += items.count { it.colors.firstOrNull() in flatteringColors } * 3
        }

        var penalty = 0
        if (recentSignatures.contains(signature)) {
            penalty += 38
        }
        val overlapWithLast = items.count { it.id in lastUsedPrimaryIds }
        penalty += overlapWithLast * 11

        val jitter = Random.nextInt(0, 5)
        val total = harmony + avgWeatherFit + bonus + jitter - penalty
        val templates = matchingStyleTemplates(items, weather)

        return ScoredCandidate(
            items = items,
            signature = signature,
            harmonyScore = harmony,
            harmonyNote = harmonyNote,
            totalScore = total,
            primaryTemplate = templates.firstOrNull() ?: OutfitStyleTemplate.MINIMAL_CLEAN,
            matchingTemplates = templates
        )
    }

    private fun weatherScore(item: ClothingItem, weather: WeatherCondition): Int {
        val sub = item.subCategory
        val warmth = sub.defaultWarmth
        var score = when (weather) {
            WeatherCondition.HOT -> when (sub) {
                ClothingSubCategory.TSHIRT, ClothingSubCategory.POLO, ClothingSubCategory.TANK,
                ClothingSubCategory.CROP_TOP, ClothingSubCategory.SKIRT, ClothingSubCategory.DRESS,
                ClothingSubCategory.SHORTS, ClothingSubCategory.SLIPPER, ClothingSubCategory.GLASSES -> 16
                ClothingSubCategory.SHIRT, ClothingSubCategory.SNEAKER, ClothingSubCategory.HEELS -> 8
                ClothingSubCategory.COAT, ClothingSubCategory.SWEATER, ClothingSubCategory.BOOT,
                ClothingSubCategory.SCARF, ClothingSubCategory.HOODIE -> -25
                else -> if (warmth <= 2) 6 else -10
            }
            WeatherCondition.WARM -> when (sub) {
                ClothingSubCategory.TSHIRT, ClothingSubCategory.POLO, ClothingSubCategory.SHIRT,
                ClothingSubCategory.CROP_TOP, ClothingSubCategory.SKIRT, ClothingSubCategory.DRESS,
                ClothingSubCategory.CHINO, ClothingSubCategory.JEANS, ClothingSubCategory.SNEAKER,
                ClothingSubCategory.LOAFER, ClothingSubCategory.HEELS -> 14
                ClothingSubCategory.SWEATSHIRT, ClothingSubCategory.CARDIGAN -> 6
                ClothingSubCategory.COAT, ClothingSubCategory.BOOT, ClothingSubCategory.SCARF -> -20
                else -> 4
            }
            WeatherCondition.COOL -> when (sub) {
                ClothingSubCategory.HOODIE, ClothingSubCategory.SWEATSHIRT, ClothingSubCategory.CARDIGAN,
                ClothingSubCategory.JACKET, ClothingSubCategory.VEST, ClothingSubCategory.PANTS,
                ClothingSubCategory.JEANS, ClothingSubCategory.CARGO, ClothingSubCategory.SWEATPANTS,
                ClothingSubCategory.SNEAKER -> 15
                ClothingSubCategory.SHIRT, ClothingSubCategory.BLAZER, ClothingSubCategory.TRENCH -> 10
                ClothingSubCategory.SHORTS, ClothingSubCategory.SLIPPER, ClothingSubCategory.TANK -> -22
                else -> 4
            }
            WeatherCondition.RAINY -> when (sub) {
                ClothingSubCategory.JACKET, ClothingSubCategory.TRENCH, ClothingSubCategory.COAT,
                ClothingSubCategory.BOOT, ClothingSubCategory.HOODIE, ClothingSubCategory.SWEATSHIRT,
                ClothingSubCategory.JEANS, ClothingSubCategory.PANTS -> 16
                ClothingSubCategory.SHORTS, ClothingSubCategory.SLIPPER, ClothingSubCategory.TANK -> -28
                else -> 5
            }
            WeatherCondition.COLD -> when (sub) {
                ClothingSubCategory.SWEATER, ClothingSubCategory.HOODIE, ClothingSubCategory.CARDIGAN,
                ClothingSubCategory.COAT, ClothingSubCategory.JACKET, ClothingSubCategory.VEST,
                ClothingSubCategory.BOOT, ClothingSubCategory.SCARF, ClothingSubCategory.PANTS,
                ClothingSubCategory.JEANS -> 18
                ClothingSubCategory.SHORTS, ClothingSubCategory.SLIPPER, ClothingSubCategory.TANK -> -32
                ClothingSubCategory.TSHIRT -> -4
                else -> 4
            }
        }

        if (item.seasons.contains(weather.preferredSeason)) {
            score += 6
        }
        return score
    }

    private data class ScoredCandidate(
        val items: List<ClothingItem>,
        val signature: String,
        val harmonyScore: Int,
        val harmonyNote: String,
        val totalScore: Int,
        val primaryTemplate: OutfitStyleTemplate = OutfitStyleTemplate.MINIMAL_CLEAN,
        val matchingTemplates: List<OutfitStyleTemplate> = listOf(OutfitStyleTemplate.MINIMAL_CLEAN)
    )

    enum class OutfitMood(
        val id: String,
        val trLabel: String,
        val enLabel: String,
        val deLabel: String,
        val frLabel: String,
        val esLabel: String,
        val zhLabel: String
    ) {
        CHILL("chill", "Rahat & Chill", "Chill & Relaxed", "Entspannt & Chill", "Cool & Détente", "Relax & Chill", "慵懒休闲"),
        CONFIDENT("confident", "İddialı & Şık", "Bold & Chic", "Selbstbewusst & Chic", "Audacieux & Chic", "Atrevido & Chic", "气场时髦"),
        CAMPUS("campus", "Kampüs / Odaklı", "Campus / Focused", "Campus & Fokus", "Campus & Focus", "Campus & Enfoque", "学院通勤"),
        DATE("date", "Date & Gece", "Date & Evening", "Date & Abend", "Date & Soirée", "Cita y Noche", "约会之夜"),
        ENERGETIC("energetic", "Enerjik & Renkli", "Energetic & Bright", "Lebendig & Farbig", "Énergique & Coloré", "Enérgico & Vivo", "活力彩色"),
        DARK_MINIMAL("dark_minimal", "Karanlık & Cool", "Dark & Cool", "Dark & Minimal", "Sombre & Cool", "Oscuro & Cool", "暗黑酷感");

        fun label(lang: AppLanguage): String =
            localizedText(lang, trLabel, enLabel, deLabel, frLabel, esLabel, zhLabel)
    }

    data class MoodOutfitSuggestion(
        val mood: OutfitMood,
        val items: List<ClothingItem>,
        val signature: String,
        val matchScore: Int,
        val harmonyScore: Int,
        val reasonNote: String
    )

    fun suggestMoodOutfit(
        items: List<ClothingItem>,
        mood: OutfitMood,
        weather: WeatherCondition = WeatherCondition.COOL,
        excludeSignature: String? = null,
        recentSignatures: List<String> = emptyList(),
        lang: AppLanguage = AppLanguage.TR,
        genderPref: GenderPreference = GenderPreference.UNISEX,
        flatteringColors: Set<GarmentColor> = emptySet()
    ): MoodOutfitSuggestion? {
        val closet = items.filter { !it.isWishlist && !it.excludeFromOutfits }
        if (closet.size < 2) return null

        val filteredPool = if (genderPref == GenderPreference.MALE) {
            val femSubs = setOf(
                ClothingSubCategory.SKIRT, ClothingSubCategory.DRESS,
                ClothingSubCategory.HEELS, ClothingSubCategory.CROP_TOP
            )
            closet.filter { it.subCategory !in femSubs }
        } else {
            closet
        }
        if (filteredPool.size < 2) return null

        val tops = filteredPool.filter { it.category == ClothingCategory.TOP }
        val baseTops = tops.filter { isInnerBaseTop(it) }
        val overTops = tops.filter { it.subCategory in setOf(ClothingSubCategory.CARDIGAN, ClothingSubCategory.SHIRT, ClothingSubCategory.SWEATER) }
        val bottoms = filteredPool.filter { it.category == ClothingCategory.BOTTOM }
        val outerwear = filteredPool.filter { it.category == ClothingCategory.OUTERWEAR }
        val shoes = filteredPool.filter { it.category == ClothingCategory.SHOES }
        val accessories = filteredPool.filter { it.category == ClothingCategory.ACCESSORY }
        val suits = filteredPool.filter { it.category == ClothingCategory.SUIT }

        fun buildMoodCandidates(targetWeather: WeatherCondition): List<List<ClothingItem>> {
            val out = mutableListOf<List<ClothingItem>>()
            if (baseTops.isNotEmpty() && bottoms.isNotEmpty()) {
                val topPool = baseTops.sortedByDescending { moodItemScore(it, mood) + weatherScore(it, targetWeather) }.take(24)
                val bottomPool = bottoms.sortedByDescending { moodItemScore(it, mood) + weatherScore(it, targetWeather) }.take(20)
                val outerPool = outerwear.sortedByDescending { moodItemScore(it, mood) + weatherScore(it, targetWeather) }.take(10)
                val shoePool = shoes.sortedByDescending { moodItemScore(it, mood) + weatherScore(it, targetWeather) }.take(10)
                val accPool = accessories.sortedByDescending { moodItemScore(it, mood) }.take(5)

                for (t in topPool) {
                    for (b in bottomPool) {
                        if (findOutfitVetoReason(listOf(t, b), null) != null) continue
                        val base = mutableListOf(t, b)
                        if (outerPool.isNotEmpty() && targetWeather != WeatherCondition.HOT && (
                                targetWeather == WeatherCondition.COOL ||
                                    targetWeather == WeatherCondition.RAINY ||
                                    targetWeather == WeatherCondition.COLD ||
                                    mood == OutfitMood.CONFIDENT ||
                                    mood == OutfitMood.DATE ||
                                    mood == OutfitMood.DARK_MINIMAL
                                )
                        ) {
                            val bestOuter = outerPool
                                .filter { cand -> findOutfitVetoReason(base + cand, targetWeather) == null }
                                .maxByOrNull { cand ->
                                    calculateColorHarmony(base + cand, lang).first + moodItemScore(cand, mood)
                                }
                            if (bestOuter != null && (
                                    moodItemScore(bestOuter, mood) >= 0 ||
                                        mood == OutfitMood.CONFIDENT ||
                                        mood == OutfitMood.DATE ||
                                        mood == OutfitMood.DARK_MINIMAL ||
                                        targetWeather == WeatherCondition.COLD
                                    )
                            ) {
                                base.add(bestOuter)
                            }
                        }
                        if (shoePool.isNotEmpty()) {
                            val bestShoe = shoePool
                                .filter { cand -> findOutfitVetoReason(base + cand, targetWeather) == null }
                                .maxByOrNull { cand ->
                                    calculateColorHarmony(base + cand, lang).first + moodItemScore(cand, mood)
                                }
                            if (bestShoe != null) base.add(bestShoe)
                        }
                        if (accPool.isNotEmpty() && (mood == OutfitMood.CONFIDENT || mood == OutfitMood.DATE || mood == OutfitMood.ENERGETIC || mood == OutfitMood.CAMPUS)) {
                            val bestAcc = accPool.firstOrNull {
                                moodItemScore(it, mood) >= 6 && findOutfitVetoReason(base + it, targetWeather) == null
                            }
                            if (bestAcc != null) base.add(bestAcc)
                        }
                        if (findOutfitVetoReason(base, targetWeather) == null) {
                            out.add(base)
                        }

                        // Also add unlayered clean variant + 2-top layered variant for diversity
                        val cleanPair = mutableListOf(t, b)
                        shoePool.firstOrNull { findOutfitVetoReason(cleanPair + it, targetWeather) == null }?.let { cleanPair.add(it) }
                        if (findOutfitVetoReason(cleanPair, targetWeather) == null) {
                            out.add(cleanPair)
                        }
                        if (targetWeather != WeatherCondition.HOT && overTops.isNotEmpty()) {
                            overTops.firstOrNull { ov ->
                                isValidTopLayerPair(t, ov) && findOutfitVetoReason(listOf(t, ov, b), targetWeather) == null
                            }?.let { ov ->
                                val layeredTop = mutableListOf(t, ov, b)
                                shoePool.firstOrNull { findOutfitVetoReason(layeredTop + it, targetWeather) == null }?.let { layeredTop.add(it) }
                                if (findOutfitVetoReason(layeredTop, targetWeather) == null) out.add(layeredTop)
                            }
                        }
                    }
                }
            }

            for (suit in suits) {
                val base = mutableListOf(suit)
                if (targetWeather != WeatherCondition.HOT) {
                    outerwear
                        .filter { findOutfitVetoReason(base + it, targetWeather) == null }
                        .maxByOrNull { moodItemScore(it, mood) + weatherScore(it, targetWeather) }
                        ?.let {
                            if (mood == OutfitMood.CONFIDENT || mood == OutfitMood.DATE || targetWeather == WeatherCondition.COLD) {
                                base.add(it)
                            }
                        }
                }
                shoes
                    .filter { findOutfitVetoReason(base + it, targetWeather) == null }
                    .maxByOrNull { calculateColorHarmony(base + it, lang).first + moodItemScore(it, mood) }
                    ?.let { base.add(it) }
                if (base.size >= 2 && findOutfitVetoReason(base, targetWeather) == null) {
                    out.add(base)
                }
            }
            return out
        }

        val effectiveWeather = weather
        val candidateLists = buildMoodCandidates(weather)
        if (candidateLists.isEmpty()) return null

        data class RankedMoodCandidate(
            val items: List<ClothingItem>,
            val signature: String,
            val matchScore: Int,
            val harmonyScore: Int,
            val harmonyNote: String,
            val rankScore: Int
        )

        val deduped = linkedMapOf<String, RankedMoodCandidate>()
        for (rawList in candidateLists) {
            val sortedItems = sortTopToBottom(rawList.distinctBy { it.id })
            if (sortedItems.size < 2) continue
            val signature = sortedItems.joinToString("-") { it.id }
            if (deduped.containsKey(signature)) continue

            val (harmonyScore, harmonyNote) = calculateColorHarmony(sortedItems, lang)
            val avgItemMood = sortedItems.sumOf { moodItemScore(it, mood) }.toFloat() / sortedItems.size
            val comboBonus = moodComboCoherenceBonus(sortedItems, mood)
            val moodFitPct = (((avgItemMood + 12f) / 50f) * 100f + comboBonus).roundToInt().coerceIn(32, 99)
            val matchScore = (harmonyScore * 0.48f + moodFitPct * 0.52f).roundToInt().coerceIn(48, 99)
            val avgWeatherFit = sortedItems.sumOf { weatherScore(it, effectiveWeather) } / sortedItems.size
            val skinBonus = if (flatteringColors.isNotEmpty()) {
                sortedItems.count { it.colors.firstOrNull() in flatteringColors } * 2
            } else {
                0
            }
            val recentPenalty = when {
                excludeSignature != null && signature == excludeSignature -> 1000
                signature in recentSignatures -> 28
                else -> 0
            }
            val rank = matchScore * 2 + avgWeatherFit + skinBonus - recentPenalty
            deduped[signature] = RankedMoodCandidate(
                items = sortedItems,
                signature = signature,
                matchScore = matchScore,
                harmonyScore = harmonyScore,
                harmonyNote = harmonyNote,
                rankScore = rank
            )
        }

        val ordered = deduped.values.sortedByDescending { it.rankScore }
        val nonRepeated = if (excludeSignature != null) {
            ordered.firstOrNull { it.signature != excludeSignature } ?: ordered.firstOrNull()
        } else {
            ordered.firstOrNull()
        } ?: return null

        val reason = buildMoodReasonNote(nonRepeated.items, mood, nonRepeated.harmonyNote, lang)
        return MoodOutfitSuggestion(
            mood = mood,
            items = nonRepeated.items,
            signature = nonRepeated.signature,
            matchScore = nonRepeated.matchScore,
            harmonyScore = nonRepeated.harmonyScore,
            reasonNote = reason
        )
    }

    private fun moodItemScore(item: ClothingItem, mood: OutfitMood): Int {
        val sub = item.subCategory
        val style = item.styleTag
        val primaryColor = item.colors.firstOrNull()
        var score = 0

        score += when (mood) {
            OutfitMood.CHILL -> when (sub) {
                ClothingSubCategory.HOODIE, ClothingSubCategory.SWEATSHIRT, ClothingSubCategory.SWEATPANTS,
                ClothingSubCategory.TRACKSUIT, ClothingSubCategory.TSHIRT, ClothingSubCategory.SNEAKER -> 20
                ClothingSubCategory.JEANS, ClothingSubCategory.CARGO, ClothingSubCategory.CARDIGAN,
                ClothingSubCategory.SHORTS, ClothingSubCategory.CAP, ClothingSubCategory.SLIPPER, ClothingSubCategory.TANK -> 11
                ClothingSubCategory.SUIT_SET, ClothingSubCategory.BLAZER, ClothingSubCategory.HEELS, ClothingSubCategory.LOAFER -> -10
                else -> 3
            } + when (style) {
                StyleTag.CASUAL, StyleTag.SPORT -> 10
                StyleTag.SMART -> -4
                StyleTag.FORMAL -> -14
            } + when (primaryColor) {
                GarmentColor.BEIGE, GarmentColor.ECRU, GarmentColor.LIGHT_GRAY, GarmentColor.GRAY,
                GarmentColor.STONE, GarmentColor.SAND, GarmentColor.WHITE, GarmentColor.SKY,
                GarmentColor.ICE_BLUE, GarmentColor.MINT, GarmentColor.SAGE, GarmentColor.LAVENDER,
                GarmentColor.BLUSH, GarmentColor.DENIM -> 10
                GarmentColor.NAVY, GarmentColor.OLIVE, GarmentColor.CAMEL -> 4
                else -> 0
            }

            OutfitMood.CONFIDENT -> when (sub) {
                ClothingSubCategory.BLAZER, ClothingSubCategory.COAT, ClothingSubCategory.JACKET,
                ClothingSubCategory.TRENCH, ClothingSubCategory.SHIRT, ClothingSubCategory.SUIT_SET,
                ClothingSubCategory.DRESS, ClothingSubCategory.BOOT, ClothingSubCategory.LOAFER, ClothingSubCategory.HEELS -> 20
                ClothingSubCategory.PANTS, ClothingSubCategory.SKIRT, ClothingSubCategory.GLASSES,
                ClothingSubCategory.WATCH, ClothingSubCategory.BAG, ClothingSubCategory.CHINO -> 10
                ClothingSubCategory.SWEATPANTS, ClothingSubCategory.TRACKSUIT, ClothingSubCategory.SLIPPER -> -10
                else -> 2
            } + when (style) {
                StyleTag.FORMAL -> 12
                StyleTag.SMART -> 11
                StyleTag.CASUAL -> 1
                StyleTag.SPORT -> -10
            } + when (primaryColor) {
                GarmentColor.BLACK, GarmentColor.WHITE, GarmentColor.BURGUNDY, GarmentColor.RED,
                GarmentColor.COBALT, GarmentColor.WINE, GarmentColor.CAMEL, GarmentColor.CHOCOLATE,
                GarmentColor.CHARCOAL, GarmentColor.EMERALD -> 10
                else -> 2
            }

            OutfitMood.CAMPUS -> when (sub) {
                ClothingSubCategory.SHIRT, ClothingSubCategory.SWEATER, ClothingSubCategory.CARDIGAN,
                ClothingSubCategory.POLO, ClothingSubCategory.CHINO, ClothingSubCategory.JEANS,
                ClothingSubCategory.LOAFER, ClothingSubCategory.SNEAKER, ClothingSubCategory.JACKET, ClothingSubCategory.VEST -> 19
                ClothingSubCategory.TSHIRT, ClothingSubCategory.SWEATSHIRT, ClothingSubCategory.PANTS,
                ClothingSubCategory.TRENCH, ClothingSubCategory.BAG, ClothingSubCategory.WATCH -> 11
                ClothingSubCategory.HEELS, ClothingSubCategory.SLIPPER, ClothingSubCategory.TRACKSUIT -> -9
                else -> 3
            } + when (style) {
                StyleTag.SMART -> 12
                StyleTag.CASUAL -> 10
                StyleTag.FORMAL -> 2
                StyleTag.SPORT -> 1
            } + when (primaryColor) {
                GarmentColor.NAVY, GarmentColor.BEIGE, GarmentColor.ECRU, GarmentColor.DENIM,
                GarmentColor.OLIVE, GarmentColor.CAMEL, GarmentColor.LIGHT_GRAY, GarmentColor.GRAY,
                GarmentColor.WHITE, GarmentColor.SLATE_BLUE, GarmentColor.FOREST, GarmentColor.BROWN -> 9
                else -> 2
            }

            OutfitMood.DATE -> when (sub) {
                ClothingSubCategory.DRESS, ClothingSubCategory.SKIRT, ClothingSubCategory.BLAZER,
                ClothingSubCategory.SHIRT, ClothingSubCategory.CROP_TOP, ClothingSubCategory.COAT,
                ClothingSubCategory.TRENCH, ClothingSubCategory.SWEATER, ClothingSubCategory.BOOT,
                ClothingSubCategory.HEELS, ClothingSubCategory.LOAFER, ClothingSubCategory.SUIT_SET -> 20
                ClothingSubCategory.PANTS, ClothingSubCategory.JACKET, ClothingSubCategory.WATCH, ClothingSubCategory.BAG -> 10
                ClothingSubCategory.SWEATPANTS, ClothingSubCategory.TRACKSUIT, ClothingSubCategory.SLIPPER,
                ClothingSubCategory.SHORTS, ClothingSubCategory.CAP -> -14
                else -> 2
            } + when (style) {
                StyleTag.SMART -> 12
                StyleTag.FORMAL -> 11
                StyleTag.CASUAL -> 2
                StyleTag.SPORT -> -14
            } + when (primaryColor) {
                GarmentColor.BURGUNDY, GarmentColor.WINE, GarmentColor.NAVY, GarmentColor.BLACK,
                GarmentColor.ECRU, GarmentColor.CHAMPAGNE, GarmentColor.CHOCOLATE, GarmentColor.PLUM,
                GarmentColor.ROSEWOOD, GarmentColor.CHARCOAL, GarmentColor.EMERALD -> 11
                else -> 1
            }

            OutfitMood.ENERGETIC -> when (sub) {
                ClothingSubCategory.TSHIRT, ClothingSubCategory.POLO, ClothingSubCategory.SWEATSHIRT,
                ClothingSubCategory.CROP_TOP, ClothingSubCategory.SHORTS, ClothingSubCategory.SKIRT,
                ClothingSubCategory.SNEAKER, ClothingSubCategory.JACKET, ClothingSubCategory.TRACKSUIT, ClothingSubCategory.GLASSES -> 18
                ClothingSubCategory.JEANS, ClothingSubCategory.CARGO, ClothingSubCategory.DRESS,
                ClothingSubCategory.SWEATPANTS, ClothingSubCategory.CAP -> 10
                ClothingSubCategory.SUIT_SET, ClothingSubCategory.COAT -> -6
                else -> 3
            } + when (style) {
                StyleTag.SPORT -> 11
                StyleTag.CASUAL -> 10
                StyleTag.SMART -> 2
                StyleTag.FORMAL -> -8
            } + when (primaryColor) {
                GarmentColor.YELLOW, GarmentColor.MUSTARD, GarmentColor.ORANGE, GarmentColor.CORAL,
                GarmentColor.TERRACOTTA, GarmentColor.RED, GarmentColor.PINK, GarmentColor.COBALT,
                GarmentColor.TURQUOISE, GarmentColor.MINT, GarmentColor.GREEN, GarmentColor.EMERALD,
                GarmentColor.LAVENDER, GarmentColor.SKY, GarmentColor.OCHRE, GarmentColor.RUST -> 14
                else -> if (primaryColor != null && !primaryColor.isNeutral) 6 else 0
            }

            OutfitMood.DARK_MINIMAL -> when (sub) {
                ClothingSubCategory.JACKET, ClothingSubCategory.COAT, ClothingSubCategory.HOODIE,
                ClothingSubCategory.SWEATER, ClothingSubCategory.TSHIRT, ClothingSubCategory.PANTS,
                ClothingSubCategory.JEANS, ClothingSubCategory.CARGO, ClothingSubCategory.BOOT, ClothingSubCategory.SNEAKER -> 17
                ClothingSubCategory.BLAZER, ClothingSubCategory.SHIRT, ClothingSubCategory.SWEATSHIRT,
                ClothingSubCategory.GLASSES, ClothingSubCategory.WATCH -> 9
                ClothingSubCategory.POLO, ClothingSubCategory.SHORTS -> -6
                else -> 3
            } + when (style) {
                StyleTag.CASUAL -> 9
                StyleTag.SMART -> 8
                StyleTag.SPORT, StyleTag.FORMAL -> 5
            } + when (primaryColor) {
                GarmentColor.BLACK -> 18
                GarmentColor.CHARCOAL -> 16
                GarmentColor.NAVY -> 11
                GarmentColor.GRAY -> 10
                GarmentColor.SLATE_BLUE, GarmentColor.PLUM, GarmentColor.CHOCOLATE -> 8
                GarmentColor.WHITE -> 3
                GarmentColor.PINK, GarmentColor.YELLOW, GarmentColor.ORANGE, GarmentColor.CORAL -> -12
                else -> -2
            }
        }
        return score
    }

    private fun moodComboCoherenceBonus(items: List<ClothingItem>, mood: OutfitMood): Int {
        val darkSet = setOf(GarmentColor.BLACK, GarmentColor.CHARCOAL, GarmentColor.NAVY, GarmentColor.CHOCOLATE, GarmentColor.PLUM)
        val brightSet = setOf(
            GarmentColor.YELLOW, GarmentColor.MUSTARD, GarmentColor.ORANGE, GarmentColor.CORAL,
            GarmentColor.TERRACOTTA, GarmentColor.RED, GarmentColor.PINK, GarmentColor.COBALT,
            GarmentColor.TURQUOISE, GarmentColor.MINT, GarmentColor.GREEN, GarmentColor.EMERALD, GarmentColor.SKY, GarmentColor.LAVENDER
        )
        return when (mood) {
            OutfitMood.CHILL -> if (items.all { it.styleTag == StyleTag.CASUAL || it.styleTag == StyleTag.SPORT }) 8 else 0
            OutfitMood.CONFIDENT -> if (items.any {
                    it.subCategory in setOf(ClothingSubCategory.BLAZER, ClothingSubCategory.COAT, ClothingSubCategory.SHIRT, ClothingSubCategory.SUIT_SET, ClothingSubCategory.BOOT, ClothingSubCategory.LOAFER)
                }) 8 else 0
            OutfitMood.CAMPUS -> if (items.any {
                    it.subCategory in setOf(ClothingSubCategory.SHIRT, ClothingSubCategory.SWEATER, ClothingSubCategory.CARDIGAN, ClothingSubCategory.CHINO, ClothingSubCategory.JEANS)
                }) 8 else 0
            OutfitMood.DATE -> {
                val hasDatePiece = items.any {
                    it.subCategory in setOf(ClothingSubCategory.DRESS, ClothingSubCategory.SKIRT, ClothingSubCategory.BLAZER, ClothingSubCategory.SHIRT, ClothingSubCategory.HEELS, ClothingSubCategory.LOAFER, ClothingSubCategory.BOOT)
                }
                val hasEveningTone = items.any { c -> c.colors.any { it in setOf(GarmentColor.BURGUNDY, GarmentColor.WINE, GarmentColor.NAVY, GarmentColor.BLACK, GarmentColor.ECRU, GarmentColor.CHAMPAGNE) } }
                (if (hasDatePiece) 5 else 0) + (if (hasEveningTone) 4 else 0)
            }
            OutfitMood.ENERGETIC -> if (items.any { it.colors.any { c -> c in brightSet } }) 10 else 0
            OutfitMood.DARK_MINIMAL -> {
                val darkCount = items.count { it.colors.firstOrNull() in darkSet }
                if (darkCount >= 2) 11 else if (darkCount == 1) 4 else -6
            }
        }
    }

    private fun buildMoodReasonNote(
        items: List<ClothingItem>,
        mood: OutfitMood,
        harmonyNote: String,
        lang: AppLanguage
    ): String {
        val leadColor = items.firstNotNullOfOrNull { it.colors.firstOrNull()?.display(lang) }
            ?: localizedText(lang, "Dengeli", "Balanced", "Ausgewogen", "Équilibré", "Equilibrado", "协调")
        val keyPiece = items.firstOrNull {
            it.category == ClothingCategory.OUTERWEAR || it.category == ClothingCategory.TOP || it.category == ClothingCategory.SUIT
        }?.subCategory?.display(lang) ?: items.firstOrNull()?.subCategory?.display(lang).orEmpty()

        return when (mood) {
            OutfitMood.CHILL -> localizedText(
                lang,
                "$leadColor tonlu $keyPiece ile yumuşak ve rahat siluet · $harmonyNote",
                "Soft $leadColor $keyPiece anchors an effortless relaxed silhouette · $harmonyNote",
                "Weiches $leadColor mit $keyPiece für einen entspannten Look · $harmonyNote",
                "$keyPiece $leadColor doux pour une allure décontractée · $harmonyNote",
                "$keyPiece en $leadColor para un estilo relajado · $harmonyNote",
                "柔和${leadColor}${keyPiece}打造轻松自在造型 · $harmonyNote"
            )
            OutfitMood.CONFIDENT -> localizedText(
                lang,
                "Net hatlı $keyPiece ve $leadColor vurgusuyla güçlü duruş · $harmonyNote",
                "Structured $keyPiece and crisp $leadColor contrast project confidence · $harmonyNote",
                "Klar geschnittenes $keyPiece in $leadColor für starken Auftritt · $harmonyNote",
                "$keyPiece structuré et contraste $leadColor affirmé · $harmonyNote",
                "$keyPiece estructurado y tono $leadColor con presencia · $harmonyNote",
                "利落${keyPiece}与${leadColor}撞色尽显自信气场 · $harmonyNote"
            )
            OutfitMood.CAMPUS -> localizedText(
                lang,
                "Düzenli $keyPiece ve $leadColor tonuyla pratik kampüs dengesi · $harmonyNote",
                "Smart-casual $keyPiece in $leadColor keeps you focused all day · $harmonyNote",
                "Alltagstaugliches $keyPiece in $leadColor für Campus & Fokus · $harmonyNote",
                "$keyPiece soigné en $leadColor idéal pour le campus · $harmonyNote",
                "$keyPiece práctico en $leadColor para tu jornada · $harmonyNote",
                "${leadColor}${keyPiece}利落百搭，适合校园通勤 · $harmonyNote"
            )
            OutfitMood.DATE -> localizedText(
                lang,
                "$leadColor akşam tonu ve şık $keyPiece ile zarif gece uyumu · $harmonyNote",
                "Refined $keyPiece paired with deep/warm $leadColor evening tones · $harmonyNote",
                "Elegantes $keyPiece in abendlichen $leadColor-Nuancen · $harmonyNote",
                "$keyPiece raffiné aux nuances $leadColor du soir · $harmonyNote",
                "$keyPiece elegante en tonos $leadColor de noche · $harmonyNote",
                "${leadColor}${keyPiece}勾勒柔和晚间约会格调 · $harmonyNote"
            )
            OutfitMood.ENERGETIC -> localizedText(
                lang,
                "Canlı $leadColor enerjisi ve dinamik $keyPiece katmanıyla ferah görünüm · $harmonyNote",
                "Lively $leadColor energy and dynamic $keyPiece silhouette · $harmonyNote",
                "Frische $leadColor-Energie mit dynamischem $keyPiece · $harmonyNote",
                "Énergie $leadColor vive et coupe dynamique ($keyPiece) · $harmonyNote",
                "Energía $leadColor fresca y $keyPiece dinámico · $harmonyNote",
                "鲜活${leadColor}与动感${keyPiece}注入满满活力 · $harmonyNote"
            )
            OutfitMood.DARK_MINIMAL -> localizedText(
                lang,
                "$leadColor ağırlıklı monokrom koyu katmanlarla minimal & cool çizgi · $harmonyNote",
                "Monochrome dark $leadColor layers build a sleek minimal edge · $harmonyNote",
                "Dunkle $leadColor-Schichten für minimalistischen Cool-Look · $harmonyNote",
                "Superpositions sombres $leadColor pour un style minimaliste · $harmonyNote",
                "Capas oscuras $leadColor de corte minimal y cool · $harmonyNote",
                "深邃${leadColor}单色调叠穿打造冷感极简风 · $harmonyNote"
            )
        }
    }
}
