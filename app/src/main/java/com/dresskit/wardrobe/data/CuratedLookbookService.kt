package com.dresskit.wardrobe.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import com.dresskit.wardrobe.model.GarmentColor
import com.dresskit.wardrobe.model.Season
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.net.URI
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs

enum class LookbookCatalogOrigin {
    LIVE,
    CACHE,
    BUILTIN_FALLBACK
}

data class CuratedQueryParseResult(
    val validResponse: Boolean,
    val items: List<LookbookItem>
)

data class CuratedCachePayload(
    val fetchedAtMs: Long,
    val hasLiveSync: Boolean,
    val items: List<LookbookItem>,
    val catalogVersion: Long = 0L
)

enum class MetaFetchStatus {
    OK,
    NOT_FOUND,
    ERROR
}

data class CuratedCatalogMetaResult(
    val status: MetaFetchStatus,
    val version: Long = 0L
)

data class ResolvedLookbookCatalog(
    val items: List<LookbookItem>,
    val origin: LookbookCatalogOrigin,
    val fetchedAtMs: Long,
    val catalogVersion: Long = 0L
)

/**
 * Read-only Firestore REST client, parser, and persistent version-controlled disk cache
 * for the live `curated_outfits` lookbook.
 * - Checks `GET .../documents/curated_catalog_meta/current` at most once per app session
 *   (`metaCheckedThisSession`), retrying only when a previous attempt failed offline/with error.
 * - Uses single-field structuredQuery (`where isHidden == false`, `limit: 500`, NO `orderBy`)
 *   only when server version differs from local `catalogVersion` or local live cache is empty.
 * - Sorts client-side by `sortOrder ASC`, then `updatedAtMs DESC`, then `id ASC`.
 * - Live response is sole source of truth so hidden/deleted entries disappear immediately.
 * - Offline priority: last successful local disk cache -> built-in LookbookCatalog fallback.
 * - Uses pure-Kotlin JSON parsing/serialization so all parsing & query builders run identically
 *   on Android devices and local JVM unit tests.
 */
object CuratedLookbookService {

    private const val FIREBASE_PROJECT_ID = "dolabim-stats"
    private const val FS_BASE =
        "https://firestore.googleapis.com/v1/projects/$FIREBASE_PROJECT_ID/databases/(default)/documents"
    private val ALLOWED_HOSTS = setOf("firestore.googleapis.com")
    private const val COLLECTION_ID = "curated_outfits"
    private const val META_COLLECTION_ID = "curated_catalog_meta"
    private const val META_DOC_ID = "current"
    const val QUERY_LIMIT = 500
    private const val CACHE_FILE_NAME = "curated_lookbook_cache_v1.json"
    private const val MAX_DATA_URL_CHARS = 3_000_000
    private const val MAX_HTTPS_URL_CHARS = 1_000
    private const val MAX_RESPONSE_BYTES = 16 * 1024 * 1024

    private val SAFE_DATA_IMAGE_REGEX =
        Regex("^data:image/(?:jpeg|jpg|png|webp);base64,[A-Za-z0-9+/=]+$", RegexOption.IGNORE_CASE)
    private val DISALLOWED_URL_EXT_REGEX =
        Regex("\\.(?:svgz?|xhtml|html?|xml|m?js|cjs|php|phtml|exe|dll|bat|cmd|sh|ps1|pdf|zip|apk)(?:[?#].*)?$", RegexOption.IGNORE_CASE)
    private val HEX_COLOR_6_REGEX = Regex("^#([0-9a-fA-F]{6})$")
    private val HEX_COLOR_3_REGEX = Regex("^#([0-9a-fA-F])([0-9a-fA-F])([0-9a-fA-F])$")

    private val cacheLock = Any()
    private val syncMutex = Mutex()

    @Volatile
    private var memoryCache: CuratedCachePayload? = null

    @Volatile
    var metaCheckedThisSession: Boolean = false
        private set

    private val decodedBitmapCache: LruCache<String, Bitmap> by lazy {
        val maxKb = ((Runtime.getRuntime().maxMemory() / 1024L) / 16L).toInt().coerceIn(4 * 1024, 24 * 1024)
        object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    // ==================== Pure-Kotlin Minimal JSON Parser & Writer ====================

    private class SimpleJsonParser(private val s: String) {
        private var pos = 0

        fun parseRoot(): Any? {
            skipWs()
            if (pos >= s.length) return null
            val v = parseValue()
            skipWs()
            return if (pos == s.length) v else null
        }

        private fun skipWs() {
            while (pos < s.length) {
                val c = s[pos]
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') pos++ else break
            }
        }

        private fun parseValue(): Any? {
            skipWs()
            if (pos >= s.length) throw IllegalArgumentException("Unexpected EOF")
            return when (val c = s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { expectLiteral("true"); true }
                'f' -> { expectLiteral("false"); false }
                'n' -> { expectLiteral("null"); null }
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected char '$c' at $pos")
            }
        }

        private fun expectLiteral(lit: String) {
            if (!s.startsWith(lit, pos)) throw IllegalArgumentException("Expected $lit at $pos")
            pos += lit.length
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                if (pos >= s.length || s[pos] != '"') throw IllegalArgumentException("Expected string key at $pos")
                val key = parseString()
                skipWs()
                if (pos >= s.length || s[pos] != ':') throw IllegalArgumentException("Expected ':' at $pos")
                pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos >= s.length) throw IllegalArgumentException("Unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWs()
                if (pos >= s.length) throw IllegalArgumentException("Unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw IllegalArgumentException("Bad unicode escape")
                                val code = s.substring(pos, pos + 4).toInt(16)
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && s[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < s.length && s[pos] == '.') {
                isFloat = true
                pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            val token = s.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLong()
        }
    }

    private fun parseJsonAny(raw: String): Any? = runCatching { SimpleJsonParser(raw).parseRoot() }.getOrNull()

    private fun escapeJsonStr(raw: String): String = buildString(raw.length + 4) {
        for (ch in raw) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (ch.code < 0x20) append(String.format(Locale.US, "\\u%04x", ch.code)) else append(ch)
            }
        }
    }

    private fun appendJsonStringArray(sb: StringBuilder, list: List<String>) {
        sb.append('[')
        list.forEachIndexed { idx, s ->
            if (idx > 0) sb.append(',')
            sb.append('"').append(escapeJsonStr(s)).append('"')
        }
        sb.append(']')
    }

    // ==================== Query Builder & Security Validation ====================

    /**
     * Builds the exact Firestore `runQuery` JSON string:
     * single-field `where isHidden == false`, `limit: 300`, strictly NO `orderBy`.
     */
    fun buildCuratedOutfitsQueryJsonString(): String =
        "{\"structuredQuery\":{\"from\":[{\"collectionId\":\"$COLLECTION_ID\"}],\"where\":{\"fieldFilter\":{\"field\":{\"fieldPath\":\"isHidden\"},\"op\":\"EQUAL\",\"value\":{\"booleanValue\":false}}},\"limit\":$QUERY_LIMIT}}"

    /**
     * Validates both `data:image/(jpeg|jpg|png|webp);base64,...` (including genuine raster magic bytes)
     * and safe public `https://` URLs (including percent-decoded path checks).
     * Rejects `.svg`, `.html`, `javascript:`, cleartext `http:`, private hosts, etc.
     */
    fun isSafeLookbookImageSource(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val trimmed = raw.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("javascript:") ||
            lower.startsWith("vbscript:") ||
            lower.startsWith("file:") ||
            lower.startsWith("data:image/svg") ||
            lower.startsWith("data:text/")
        ) {
            return false
        }
        if (lower.startsWith("data:image/")) {
            if (trimmed.length > MAX_DATA_URL_CHARS || !SAFE_DATA_IMAGE_REGEX.matches(trimmed)) return false
            return hasValidDataUrlRasterMagic(trimmed)
        }
        if (!SecurityGuards.isSafePublicHttpsUrl(trimmed, maxLen = MAX_HTTPS_URL_CHARS)) {
            return false
        }
        val rawPath = runCatching { URI(trimmed).rawPath.orEmpty() }.getOrDefault("")
        val decodedPath = runCatching { java.net.URLDecoder.decode(rawPath, "UTF-8") }.getOrDefault(rawPath)
        val decodedFull = runCatching { java.net.URLDecoder.decode(trimmed, "UTF-8") }.getOrDefault(trimmed)
        if (DISALLOWED_URL_EXT_REGEX.containsMatchIn(rawPath) ||
            DISALLOWED_URL_EXT_REGEX.containsMatchIn(decodedPath) ||
            DISALLOWED_URL_EXT_REGEX.containsMatchIn(trimmed) ||
            DISALLOWED_URL_EXT_REGEX.containsMatchIn(decodedFull)
        ) return false
        return true
    }

    private fun hasValidDataUrlRasterMagic(dataUrl: String): Boolean {
        val comma = dataUrl.indexOf(',')
        if (comma <= 0 || comma >= dataUrl.length - 8) return false
        val header = dataUrl.substring(0, comma).lowercase(Locale.ROOT)
        val b64Sample = dataUrl.substring(comma + 1, minOf(dataUrl.length, comma + 1 + 24))
        val bytes = decodeBase64PrefixPure(b64Sample) ?: return false
        if (bytes.size < 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        // Explicitly reject markup / archives / PDFs
        if (b0 == 0x3C || (b0 == 0x50 && b1 == 0x4B) || (b0 == 0x25 && b1 == 0x50)) return false
        return when {
            header.contains("image/jpeg") || header.contains("image/jpg") ->
                b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF
            header.contains("image/png") ->
                bytes.size >= 8 &&
                    b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47 &&
                    (bytes[4].toInt() and 0xFF) == 0x0D && (bytes[5].toInt() and 0xFF) == 0x0A &&
                    (bytes[6].toInt() and 0xFF) == 0x1A && (bytes[7].toInt() and 0xFF) == 0x0A
            header.contains("image/webp") ->
                bytes.size >= 12 &&
                    b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
                    (bytes[8].toInt() and 0xFF) == 0x57 && (bytes[9].toInt() and 0xFF) == 0x45 &&
                    (bytes[10].toInt() and 0xFF) == 0x42 && (bytes[11].toInt() and 0xFF) == 0x50
            else -> false
        }
    }

    private fun decodeBase64PrefixPure(b64: String): ByteArray? {
        val clean = b64.trim()
        val usableLen = (clean.length / 4) * 4
        if (usableLen < 4) return null
        val out = ByteArray((usableLen / 4) * 3)
        var outIdx = 0
        fun valOf(c: Char): Int = when (c) {
            in 'A'..'Z' -> c.code - 'A'.code
            in 'a'..'z' -> c.code - 'a'.code + 26
            in '0'..'9' -> c.code - '0'.code + 52
            '+' -> 62
            '/' -> 63
            '=' -> -2
            else -> -1
        }
        var i = 0
        while (i < usableLen) {
            val c0 = valOf(clean[i])
            val c1 = valOf(clean[i + 1])
            val c2 = valOf(clean[i + 2])
            val c3 = valOf(clean[i + 3])
            if (c0 < 0 || c1 < 0 || c2 == -1 || c3 == -1) return null
            val triple = (c0 shl 18) or (c1 shl 12) or ((if (c2 >= 0) c2 else 0) shl 6) or (if (c3 >= 0) c3 else 0)
            out[outIdx++] = ((triple shr 16) and 0xFF).toByte()
            if (c2 >= 0) out[outIdx++] = ((triple shr 8) and 0xFF).toByte()
            if (c3 >= 0) out[outIdx++] = (triple and 0xFF).toByte()
            i += 4
        }
        return out.copyOf(outIdx)
    }

    fun decodeDataUrlBitmapCached(cacheKey: String, dataUrl: String): Bitmap? {
        if (!isSafeLookbookImageSource(dataUrl)) return null
        if (!dataUrl.startsWith("data:image/", ignoreCase = true)) return null
        val key = "${cacheKey}_${dataUrl.length}_${dataUrl.hashCode()}"
        decodedBitmapCache.get(key)?.let { cached ->
            if (!cached.isRecycled) return cached
        }
        val comma = dataUrl.indexOf(',')
        if (comma <= 0 || comma >= dataUrl.length - 4) return null
        val bmp = runCatching {
            val bytes = Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT)
            if (bytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (maxSide / sampleSize > 1280) sampleSize *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }.getOrNull()
        if (bmp != null && !bmp.isRecycled) {
            decodedBitmapCache.put(key, bmp)
        }
        return bmp
    }

    fun parseStyleTag(raw: String?): InspirationCategory {
        val norm = raw.orEmpty().trim().lowercase(Locale.ROOT)
            .replace('-', '_')
            .replace(' ', '_')
        return when (norm) {
            "smart_casual", "old_money", "oldmoney", "smart", "classic", "business_casual" ->
                InspirationCategory.SMART_CASUAL
            "minimal", "minimalist", "clean", "casual", "daily", "gunluk", "günlük", "basic" ->
                InspirationCategory.MINIMALIST
            "streetwear", "street", "urban" ->
                InspirationCategory.STREETWEAR
            "vintage", "vintage_y2k", "y2k", "retro", "90s" ->
                InspirationCategory.VINTAGE_Y2K
            "sport", "sporty", "sporty_chic", "athleisure", "athletic" ->
                InspirationCategory.SPORTY_CHIC
            "evening", "evening_date", "date", "night", "formal", "chic" ->
                InspirationCategory.EVENING_DATE
            else -> InspirationCategory.MINIMALIST
        }
    }

    fun parseSeason(raw: String?): Season {
        val norm = raw.orEmpty().trim().lowercase(Locale.ROOT)
            .replace('ı', 'i')
            .replace('ş', 's')
            .replace('ö', 'o')
            .replace('ü', 'u')
            .replace('ç', 'c')
            .replace('ğ', 'g')
            .replace('-', '_')
            .replace(' ', '_')
        return when (norm) {
            "ilkbahar", "spring" -> Season.SPRING
            "yaz", "summer" -> Season.SUMMER
            "sonbahar", "autumn", "fall" -> Season.AUTUMN
            "kis", "winter" -> Season.WINTER
            "dort_mevsim", "all", "all_seasons", "all_season", "4_mevsim" -> Season.ALL
            else -> Season.ALL
        }
    }

    /**
     * Maps Firestore gender (`erkek` | `kadin` | `unisex`) to `(LookbookGender, isUnisex)`,
     * returning `null` if the gender value is missing or unrecognized.
     */
    fun parseGenderOrNull(raw: String?): Pair<LookbookGender, Boolean>? {
        val norm = raw.orEmpty().trim().lowercase(Locale.ROOT)
            .replace('ı', 'i')
            .replace('ş', 's')
        return when (norm) {
            "kadin", "women", "woman", "female" -> LookbookGender.WOMEN to false
            "erkek", "men", "man", "male" -> LookbookGender.MEN to false
            "unisex", "all", "both" -> LookbookGender.MEN to true
            else -> null
        }
    }

    fun parseGender(raw: String?): Pair<LookbookGender, Boolean> =
        parseGenderOrNull(raw) ?: (LookbookGender.MEN to true)

    private fun parseHexColorToArgbLong(raw: String?): Long? {
        val trimmed = raw.orEmpty().trim()
        HEX_COLOR_6_REGEX.matchEntire(trimmed)?.let { m ->
            val rgb = m.groupValues[1].toLongOrNull(16) ?: return null
            return 0xFF000000L or rgb
        }
        HEX_COLOR_3_REGEX.matchEntire(trimmed)?.let { m ->
            val r = m.groupValues[1]
            val g = m.groupValues[2]
            val b = m.groupValues[3]
            val rgb = "$r$r$g$g$b$b".toLongOrNull(16) ?: return null
            return 0xFF000000L or rgb
        }
        return null
    }

    private fun argbLongToHexString(argb: Long): String =
        String.format(Locale.US, "#%06X", (argb and 0xFFFFFFL).toInt())

    private fun parseGarmentColor(raw: String?): GarmentColor? {
        val norm = raw.orEmpty().trim().uppercase(Locale.ROOT).replace('-', '_').replace(' ', '_')
        if (norm.isEmpty()) return null
        return runCatching { GarmentColor.valueOf(norm) }.getOrNull()
    }

    private fun nearestGarmentColor(argb: Long): GarmentColor {
        val r = ((argb shr 16) and 0xFF).toInt()
        val g = ((argb shr 8) and 0xFF).toInt()
        val b = (argb and 0xFF).toInt()
        var best = GarmentColor.BLACK
        var bestDist = Int.MAX_VALUE
        for (gc in GarmentColor.entries) {
            val gr = ((gc.hex shr 16) and 0xFF).toInt()
            val gg = ((gc.hex shr 8) and 0xFF).toInt()
            val gb = (gc.hex and 0xFF).toInt()
            val d = abs(r - gr) + abs(g - gg) + abs(b - gb)
            if (d < bestDist) {
                bestDist = d
                best = gc
            }
        }
        return best
    }

    @Suppress("UNCHECKED_CAST")
    private fun asMap(v: Any?): Map<String, Any?>? = v as? Map<String, Any?>

    @Suppress("UNCHECKED_CAST")
    private fun asList(v: Any?): List<Any?>? = v as? List<Any?>

    private fun fsString(fields: Map<String, Any?>, key: String): String =
        (asMap(fields[key])?.get("stringValue") as? String).orEmpty().trim()

    private fun fsIntOrNull(fields: Map<String, Any?>, key: String): Int? {
        val obj = asMap(fields[key]) ?: return null
        if (obj.containsKey("integerValue")) {
            return when (val raw = obj["integerValue"]) {
                is Number -> raw.toInt()
                is String -> raw.trim().toLongOrNull()?.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())?.toInt()
                else -> null
            }
        }
        if (obj.containsKey("doubleValue")) {
            val d = (obj["doubleValue"] as? Number)?.toDouble()
            if (d != null && !d.isNaN()) return d.toInt()
        }
        return null
    }

    private fun fsLongOrZero(fields: Map<String, Any?>, key: String): Long {
        val obj = asMap(fields[key]) ?: return 0L
        if (obj.containsKey("integerValue")) {
            return when (val raw = obj["integerValue"]) {
                is Number -> raw.toLong()
                is String -> raw.trim().toLongOrNull() ?: 0L
                else -> 0L
            }
        }
        if (obj.containsKey("doubleValue")) {
            val d = (obj["doubleValue"] as? Number)?.toDouble()
            if (d != null && !d.isNaN()) return d.toLong()
        }
        return 0L
    }

    private fun fsBoolOrNull(fields: Map<String, Any?>, key: String): Boolean? {
        val obj = asMap(fields[key]) ?: return null
        return obj["booleanValue"] as? Boolean
    }

    private fun fsStringList(fields: Map<String, Any?>, key: String): List<String> {
        val vals = asList(asMap(asMap(fields[key])?.get("arrayValue"))?.get("values")) ?: return emptyList()
        return vals.mapNotNull { el ->
            (asMap(el)?.get("stringValue") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    private fun fsPiecesList(fields: Map<String, Any?>): List<String> {
        val piecesObj = asMap(fields["pieces"]) ?: return emptyList()
        val mapFields = asMap(asMap(piecesObj["mapValue"])?.get("fields"))
        if (mapFields != null) {
            val out = ArrayList<String>(4)
            for (k in listOf("top", "bottom", "outerwear", "shoes")) {
                val v = fsString(mapFields, k)
                if (v.isNotEmpty()) out.add(v)
            }
            if (out.isNotEmpty()) return out
        }
        val arrValues = asList(asMap(piecesObj["arrayValue"])?.get("values"))
        if (arrValues != null) {
            return arrValues.mapNotNull { el ->
                (asMap(el)?.get("stringValue") as? String)?.trim()?.takeIf { it.isNotEmpty() }
            }
        }
        return emptyList()
    }

    private fun defaultPaletteText(paletteColors: List<GarmentColor>, category: InspirationCategory, isEn: Boolean): String {
        if (paletteColors.isNotEmpty()) {
            return paletteColors.take(3).joinToString(" + ") { if (isEn) it.labelEn else it.label }
        }
        return if (isEn) category.enLabel else category.trLabel
    }

    private fun parseCuratedOutfitDocMap(docMap: Map<String, Any?>?): LookbookItem? {
        if (docMap == null) return null
        val fields = asMap(docMap["fields"]) ?: return null

        // Enforce required 14 schema fields cleanly
        val isHidden = fsBoolOrNull(fields, "isHidden") ?: return null
        if (isHidden) return null

        val outfitId = fsString(fields, "outfitId").take(80)
        if (outfitId.isBlank()) return null

        val photoRaw = fsString(fields, "photoBase64")
        if (!isSafeLookbookImageSource(photoRaw)) return null

        val trTitle = fsString(fields, "title").take(140)
        if (trTitle.isBlank()) return null
        val enTitle = fsString(fields, "enTitle").ifBlank { trTitle }.take(140)

        if (!fields.containsKey("description")) return null
        val trDescription = fsString(fields, "description").take(400)
        val enDescription = fsString(fields, "enDescription").ifBlank { trDescription }.take(400)

        val rawStyleTag = fsString(fields, "styleTag").take(40)
        if (rawStyleTag.isBlank()) return null
        val category = parseStyleTag(rawStyleTag)

        val rawSeason = fsString(fields, "season")
        if (rawSeason.isBlank()) return null
        val season = parseSeason(rawSeason)

        val (gender, isUnisex) = parseGenderOrNull(fsString(fields, "gender")) ?: return null

        val rawMinTemp = fsIntOrNull(fields, "minTempC") ?: return null
        val rawMaxTemp = fsIntOrNull(fields, "maxTempC") ?: return null
        val minTempC = minOf(rawMinTemp, rawMaxTemp).coerceIn(-40, 55)
        val maxTempC = maxOf(rawMinTemp, rawMaxTemp).coerceIn(-40, 55)

        val trPieces = fsPiecesList(fields)
        val enPieces = fsStringList(fields, "enPieces").ifEmpty { trPieces }
        if (trPieces.isEmpty() && enPieces.isEmpty()) return null

        val sortOrder = fsIntOrNull(fields, "sortOrder") ?: return null
        val createdAtMs = fsLongOrZero(fields, "createdAtMs")
        val updatedAtMs = fsLongOrZero(fields, "updatedAtMs")
        if (!fields.containsKey("createdAtMs") || !fields.containsKey("updatedAtMs")) return null

        val parsedColorDots = fsStringList(fields, "colorDots").mapNotNull { parseHexColorToArgbLong(it) }
        val parsedPaletteColors = fsStringList(fields, "paletteColors").mapNotNull { parseGarmentColor(it) }.distinct()

        val paletteColors = when {
            parsedPaletteColors.isNotEmpty() -> parsedPaletteColors
            parsedColorDots.isNotEmpty() -> parsedColorDots.map { nearestGarmentColor(it) }.distinct()
            else -> listOf(GarmentColor.BLACK, GarmentColor.ECRU)
        }
        val colorDotHexes = when {
            parsedColorDots.isNotEmpty() -> parsedColorDots
            else -> paletteColors.take(4).map { it.hex }
        }

        val trPalette = fsString(fields, "trPalette").ifBlank {
            defaultPaletteText(paletteColors, category, isEn = false)
        }.take(120)
        val enPalette = fsString(fields, "enPalette").ifBlank {
            defaultPaletteText(paletteColors, category, isEn = true)
        }.take(120)

        val harmonyPercent = (fsIntOrNull(fields, "harmonyPercent") ?: 91).coerceIn(50, 99)
        val sourceId = fsString(fields, "sourceId").take(80)

        return LookbookItem(
            id = outfitId,
            imageUrl = photoRaw,
            category = category,
            gender = gender,
            season = season,
            harmonyPercent = harmonyPercent,
            trTitle = trTitle,
            enTitle = enTitle,
            trPalette = trPalette,
            enPalette = enPalette,
            trPieces = trPieces.ifEmpty { enPieces },
            enPieces = enPieces,
            trTip = trDescription,
            enTip = enDescription,
            colorDotHexes = colorDotHexes,
            paletteColors = paletteColors,
            isUnisex = isUnisex,
            minTempC = minTempC,
            maxTempC = maxTempC,
            sortOrder = sortOrder,
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs,
            sourceId = sourceId,
            rawStyleTag = rawStyleTag
        )
    }

    fun sortCuratedItems(items: List<LookbookItem>): List<LookbookItem> =
        items.sortedWith(
            compareBy<LookbookItem> { it.sortOrder }
                .thenByDescending { it.updatedAtMs }
                .thenBy { it.id }
        )

    /**
     * Parses a Firestore `:runQuery` JSON array response and applies deterministic client-side sorting:
     * `sortOrder ASC`, then `updatedAtMs DESC`, then `id ASC`.
     */
    fun parseCuratedOutfitsRunQueryResponse(rawJson: String?): CuratedQueryParseResult {
        if (rawJson.isNullOrBlank()) return CuratedQueryParseResult(validResponse = false, items = emptyList())
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("[")) return CuratedQueryParseResult(validResponse = false, items = emptyList())
        val rows = asList(parseJsonAny(trimmed))
            ?: return CuratedQueryParseResult(validResponse = false, items = emptyList())
        if (rows.isEmpty()) return CuratedQueryParseResult(validResponse = false, items = emptyList())

        val seen = HashSet<String>()
        val parsed = ArrayList<LookbookItem>()
        var sawValidFirestoreRow = false
        var sawDocumentRow = false
        for (rowAny in rows) {
            val row = asMap(rowAny) ?: return CuratedQueryParseResult(validResponse = false, items = emptyList())
            val isFsRow = row.containsKey("document") ||
                row.containsKey("readTime") ||
                row.containsKey("skippedResults") ||
                row.containsKey("done")
            if (!isFsRow) return CuratedQueryParseResult(validResponse = false, items = emptyList())
            sawValidFirestoreRow = true
            if (row.containsKey("document")) {
                sawDocumentRow = true
                val doc = asMap(row["document"])
                    ?: return CuratedQueryParseResult(validResponse = false, items = emptyList())
                val item = parseCuratedOutfitDocMap(doc) ?: continue
                if (seen.add(item.id)) {
                    parsed.add(item)
                }
            }
        }
        if (!sawValidFirestoreRow) return CuratedQueryParseResult(validResponse = false, items = emptyList())
        if (sawDocumentRow && parsed.isEmpty()) return CuratedQueryParseResult(validResponse = false, items = emptyList())
        return CuratedQueryParseResult(
            validResponse = true,
            items = sortCuratedItems(parsed)
        )
    }

    private fun parseNonNegativeLong(raw: Any?): Long? = when (raw) {
        is Number -> {
            val d = raw.toDouble()
            if (d.isFinite() && d >= 0.0 && d == kotlin.math.floor(d) && d <= Long.MAX_VALUE.toDouble()) {
                raw.toLong()
            } else {
                null
            }
        }
        is String -> {
            val trimmed = raw.trim()
            if (trimmed.isNotEmpty() && trimmed.all { it in '0'..'9' }) trimmed.toLongOrNull() else null
        }
        else -> null
    }

    fun parseCuratedCatalogMetaResponse(statusCode: Int, rawJson: String?): CuratedCatalogMetaResult {
        if (statusCode == 404) return CuratedCatalogMetaResult(MetaFetchStatus.NOT_FOUND)
        if (statusCode !in 200..299 || rawJson.isNullOrBlank()) {
            return CuratedCatalogMetaResult(MetaFetchStatus.ERROR)
        }
        val doc = asMap(parseJsonAny(rawJson.trim())) ?: return CuratedCatalogMetaResult(MetaFetchStatus.ERROR)
        val fields = asMap(doc["fields"]) ?: return CuratedCatalogMetaResult(MetaFetchStatus.ERROR)
        val verObj = asMap(fields["version"]) ?: return CuratedCatalogMetaResult(MetaFetchStatus.ERROR)
        val version = when {
            verObj.containsKey("integerValue") -> parseNonNegativeLong(verObj["integerValue"])
            verObj.containsKey("doubleValue") -> parseNonNegativeLong(verObj["doubleValue"])
            verObj.containsKey("stringValue") -> parseNonNegativeLong(verObj["stringValue"])
            else -> null
        } ?: return CuratedCatalogMetaResult(MetaFetchStatus.ERROR)
        return CuratedCatalogMetaResult(MetaFetchStatus.OK, version = version)
    }

    /**
     * Pure catalog resolution priority:
     * 1. Valid live response -> live items are sole source of truth (never merged with built-in).
     * 2. Local cache from a prior successful live sync -> used when version matches or offline/error.
     * 3. Built-in LookbookCatalog -> only when first launch fails with no prior cache.
     */
    fun resolveCatalogSource(
        liveResult: CuratedQueryParseResult?,
        cached: CuratedCachePayload?,
        fallbackItems: List<LookbookItem> = LookbookCatalog.ALL_LOOKS,
        nowMs: Long = System.currentTimeMillis(),
        liveCatalogVersion: Long = 0L
    ): ResolvedLookbookCatalog {
        if (liveResult != null && liveResult.validResponse) {
            return ResolvedLookbookCatalog(
                items = liveResult.items,
                origin = LookbookCatalogOrigin.LIVE,
                fetchedAtMs = nowMs,
                catalogVersion = liveCatalogVersion.coerceAtLeast(0L)
            )
        }
        if (cached != null && cached.hasLiveSync) {
            return ResolvedLookbookCatalog(
                items = cached.items,
                origin = LookbookCatalogOrigin.CACHE,
                fetchedAtMs = cached.fetchedAtMs,
                catalogVersion = cached.catalogVersion.coerceAtLeast(0L)
            )
        }
        return ResolvedLookbookCatalog(
            items = fallbackItems,
            origin = LookbookCatalogOrigin.BUILTIN_FALLBACK,
            fetchedAtMs = 0L,
            catalogVersion = 0L
        )
    }

    fun serializeCachePayload(payload: CuratedCachePayload): String {
        val sb = StringBuilder(payload.items.size * 256 + 128)
        sb.append("{\"version\":1,\"catalogVersion\":").append(payload.catalogVersion.coerceAtLeast(0L))
        sb.append(",\"fetchedAtMs\":").append(payload.fetchedAtMs)
        sb.append(",\"hasLiveSync\":").append(payload.hasLiveSync)
        sb.append(",\"items\":[")
        payload.items.forEachIndexed { idx, it ->
            if (idx > 0) sb.append(',')
            sb.append("{\"id\":\"").append(escapeJsonStr(it.id)).append('"')
            sb.append(",\"imageUrl\":\"").append(escapeJsonStr(it.imageUrl)).append('"')
            sb.append(",\"category\":\"").append(it.category.name).append('"')
            sb.append(",\"gender\":\"").append(it.gender.name).append('"')
            sb.append(",\"isUnisex\":").append(it.isUnisex)
            sb.append(",\"season\":\"").append(it.season.name).append('"')
            sb.append(",\"harmonyPercent\":").append(it.harmonyPercent)
            sb.append(",\"trTitle\":\"").append(escapeJsonStr(it.trTitle)).append('"')
            sb.append(",\"enTitle\":\"").append(escapeJsonStr(it.enTitle)).append('"')
            sb.append(",\"trPalette\":\"").append(escapeJsonStr(it.trPalette)).append('"')
            sb.append(",\"enPalette\":\"").append(escapeJsonStr(it.enPalette)).append('"')
            sb.append(",\"trPieces\":")
            appendJsonStringArray(sb, it.trPieces)
            sb.append(",\"enPieces\":")
            appendJsonStringArray(sb, it.enPieces)
            sb.append(",\"trTip\":\"").append(escapeJsonStr(it.trTip)).append('"')
            sb.append(",\"enTip\":\"").append(escapeJsonStr(it.enTip)).append('"')
            sb.append(",\"colorDots\":")
            appendJsonStringArray(sb, it.colorDotHexes.map { hex -> argbLongToHexString(hex) })
            sb.append(",\"paletteColors\":")
            appendJsonStringArray(sb, it.paletteColors.map { c -> c.name })
            sb.append(",\"sortOrder\":").append(it.sortOrder)
            sb.append(",\"createdAtMs\":").append(it.createdAtMs)
            sb.append(",\"updatedAtMs\":").append(it.updatedAtMs)
            sb.append(",\"sourceId\":\"").append(escapeJsonStr(it.sourceId)).append('"')
            sb.append(",\"rawStyleTag\":\"").append(escapeJsonStr(it.rawStyleTag)).append('"')
            it.minTempC?.let { v -> sb.append(",\"minTempC\":").append(v) }
            it.maxTempC?.let { v -> sb.append(",\"maxTempC\":").append(v) }
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    fun deserializeCachePayload(rawJson: String?): CuratedCachePayload? {
        if (rawJson.isNullOrBlank()) return null
        val root = asMap(parseJsonAny(rawJson.trim())) ?: return null
        val hasLiveSync = (root["hasLiveSync"] as? Boolean) ?: false
        val fetchedAtMs = (root["fetchedAtMs"] as? Number)?.toLong() ?: 0L
        val catalogVersion = parseNonNegativeLong(root["catalogVersion"]) ?: 0L
        val arr = asList(root["items"]) ?: return null
        val items = ArrayList<LookbookItem>(arr.size)
        for (el in arr) {
            val o = asMap(el) ?: continue
            val id = (o["id"] as? String).orEmpty().trim()
            val imageUrl = (o["imageUrl"] as? String).orEmpty().trim()
            val trTitle = (o["trTitle"] as? String).orEmpty().trim()
            if (id.isEmpty() || trTitle.isEmpty() || !isSafeLookbookImageSource(imageUrl)) continue
            val category = runCatching { InspirationCategory.valueOf((o["category"] as? String).orEmpty()) }
                .getOrDefault(InspirationCategory.MINIMALIST)
            val gender = runCatching { LookbookGender.valueOf((o["gender"] as? String).orEmpty()) }
                .getOrDefault(LookbookGender.MEN)
            val season = runCatching { Season.valueOf((o["season"] as? String).orEmpty()) }
                .getOrDefault(Season.ALL)
            val trPieces = mapStringList(o["trPieces"])
            val enPieces = mapStringList(o["enPieces"]).ifEmpty { trPieces }
            val dots = mapStringList(o["colorDots"]).mapNotNull { parseHexColorToArgbLong(it) }
            val pColors = mapStringList(o["paletteColors"]).mapNotNull { parseGarmentColor(it) }
            val safePalette = pColors.ifEmpty { listOf(GarmentColor.BLACK, GarmentColor.ECRU) }
            val safeDots = dots.ifEmpty { safePalette.take(4).map { it.hex } }
            items.add(
                LookbookItem(
                    id = id,
                    imageUrl = imageUrl,
                    category = category,
                    gender = gender,
                    season = season,
                    harmonyPercent = ((o["harmonyPercent"] as? Number)?.toInt() ?: 90).coerceIn(50, 99),
                    trTitle = trTitle,
                    enTitle = (o["enTitle"] as? String).orEmpty().ifBlank { trTitle },
                    trPalette = (o["trPalette"] as? String).orEmpty(),
                    enPalette = (o["enPalette"] as? String).orEmpty(),
                    trPieces = trPieces,
                    enPieces = enPieces,
                    trTip = (o["trTip"] as? String).orEmpty(),
                    enTip = (o["enTip"] as? String).orEmpty(),
                    colorDotHexes = safeDots,
                    paletteColors = safePalette,
                    isUnisex = (o["isUnisex"] as? Boolean) ?: false,
                    minTempC = (o["minTempC"] as? Number)?.toInt(),
                    maxTempC = (o["maxTempC"] as? Number)?.toInt(),
                    sortOrder = (o["sortOrder"] as? Number)?.toInt() ?: 0,
                    createdAtMs = (o["createdAtMs"] as? Number)?.toLong() ?: 0L,
                    updatedAtMs = (o["updatedAtMs"] as? Number)?.toLong() ?: 0L,
                    sourceId = (o["sourceId"] as? String).orEmpty(),
                    rawStyleTag = (o["rawStyleTag"] as? String).orEmpty()
                )
            )
        }
        return CuratedCachePayload(
            fetchedAtMs = fetchedAtMs,
            hasLiveSync = hasLiveSync,
            items = sortCuratedItems(items),
            catalogVersion = catalogVersion
        )
    }

    private fun mapStringList(raw: Any?): List<String> =
        asList(raw).orEmpty().mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }

    fun peekMemoryCache(): CuratedCachePayload? = memoryCache

    fun readDiskCache(context: Context): CuratedCachePayload? {
        memoryCache?.let { return it }
        return synchronized(cacheLock) {
            memoryCache?.let { return it }
            val file = File(context.applicationContext.filesDir, CACHE_FILE_NAME)
            if (!file.exists()) return null
            val parsed = runCatching { deserializeCachePayload(file.readText(Charsets.UTF_8)) }.getOrNull()
            if (parsed != null) memoryCache = parsed
            parsed
        }
    }

    private fun writeDiskCache(context: Context, payload: CuratedCachePayload) {
        synchronized(cacheLock) {
            memoryCache = payload
            val dir = context.applicationContext.filesDir
            val target = File(dir, CACHE_FILE_NAME)
            val tmp = File(dir, "$CACHE_FILE_NAME.tmp")
            runCatching {
                tmp.writeText(serializeCachePayload(payload), Charsets.UTF_8)
                try {
                    Files.move(
                        tmp.toPath(),
                        target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(
                        tmp.toPath(),
                        target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING
                    )
                }
            }.onFailure { err ->
                runCatching { tmp.delete() }
                android.util.Log.w("CuratedLookbookService", "Failed to atomically write disk cache", err)
            }
        }
    }

    internal fun resetSessionStateForTesting() {
        metaCheckedThisSession = false
        synchronized(cacheLock) {
            memoryCache = null
        }
    }

    /**
     * Pure version-controlled catalog sync flow:
     * - Checks `curated_catalog_meta/current` at most once per session (`metaCheckedThisSession`).
     * - Skips `runQuery` when local live cache exists and `catalogVersion == serverVersion`.
     * - On `404`: reuses existing local live cache without `runQuery`; if none, runs `runQuery` once
     *   and persists with `catalogVersion = 0`.
     * - On offline / `429` / network error: never overwrites local cache and allows retry later.
     */
    internal fun syncCatalog(
        readCache: () -> CuratedCachePayload?,
        writeCache: (CuratedCachePayload) -> Unit,
        fetchMeta: () -> CuratedCatalogMetaResult,
        fetchLiveOutfits: () -> CuratedQueryParseResult?,
        fallbackItems: List<LookbookItem> = LookbookCatalog.ALL_LOOKS,
        nowProvider: () -> Long = { System.currentTimeMillis() }
    ): ResolvedLookbookCatalog {
        val cached = readCache()
        val hasLiveCache = cached != null && cached.hasLiveSync
        if (metaCheckedThisSession) {
            return resolveCatalogSource(
                liveResult = null,
                cached = cached,
                fallbackItems = fallbackItems,
                nowMs = nowProvider()
            )
        }

        val meta = fetchMeta()
        when (meta.status) {
            MetaFetchStatus.ERROR -> {
                return resolveCatalogSource(
                    liveResult = null,
                    cached = cached,
                    fallbackItems = fallbackItems,
                    nowMs = nowProvider()
                )
            }
            MetaFetchStatus.NOT_FOUND -> {
                if (hasLiveCache) {
                    metaCheckedThisSession = true
                    return resolveCatalogSource(
                        liveResult = null,
                        cached = cached,
                        fallbackItems = fallbackItems,
                        nowMs = nowProvider()
                    )
                }
                val live = fetchLiveOutfits()
                if (live != null && live.validResponse) {
                    val now = nowProvider()
                    val payload = CuratedCachePayload(
                        fetchedAtMs = now,
                        hasLiveSync = true,
                        items = live.items,
                        catalogVersion = 0L
                    )
                    writeCache(payload)
                    metaCheckedThisSession = true
                    return resolveCatalogSource(
                        liveResult = live,
                        cached = payload,
                        fallbackItems = fallbackItems,
                        nowMs = now,
                        liveCatalogVersion = 0L
                    )
                }
                return resolveCatalogSource(
                    liveResult = null,
                    cached = cached,
                    fallbackItems = fallbackItems,
                    nowMs = nowProvider()
                )
            }
            MetaFetchStatus.OK -> {
                val serverVersion = meta.version.coerceAtLeast(0L)
                if (hasLiveCache && cached!!.catalogVersion == serverVersion) {
                    metaCheckedThisSession = true
                    return resolveCatalogSource(
                        liveResult = null,
                        cached = cached,
                        fallbackItems = fallbackItems,
                        nowMs = nowProvider()
                    )
                }
                val live = fetchLiveOutfits()
                if (live != null && live.validResponse) {
                    val now = nowProvider()
                    val payload = CuratedCachePayload(
                        fetchedAtMs = now,
                        hasLiveSync = true,
                        items = live.items,
                        catalogVersion = serverVersion
                    )
                    writeCache(payload)
                    metaCheckedThisSession = true
                    return resolveCatalogSource(
                        liveResult = live,
                        cached = payload,
                        fallbackItems = fallbackItems,
                        nowMs = now,
                        liveCatalogVersion = serverVersion
                    )
                }
                return resolveCatalogSource(
                    liveResult = null,
                    cached = cached,
                    fallbackItems = fallbackItems,
                    nowMs = nowProvider()
                )
            }
        }
    }

    /**
     * Loads the active lookbook catalog using persistent version-controlled caching:
     * - Checks `GET .../documents/curated_catalog_meta/current` at most once per session.
     * - Executes read-only Firestore `:runQuery` (`isHidden == false`, `limit: 300`, no `orderBy`)
     *   only when version differs or local live cache is empty.
     * - Never overwrites local cache on offline / `429` / network errors.
     */
    suspend fun loadCatalog(context: Context): ResolvedLookbookCatalog = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        syncMutex.withLock {
            syncCatalog(
                readCache = { readDiskCache(appCtx) },
                writeCache = { payload -> writeDiskCache(appCtx, payload) },
                fetchMeta = { fetchCatalogMetaFromFirestore(appCtx) },
                fetchLiveOutfits = { fetchLiveFromFirestore(appCtx) }
            )
        }
    }

    private fun fetchCatalogMetaFromFirestore(context: Context): CuratedCatalogMetaResult {
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return CuratedCatalogMetaResult(MetaFetchStatus.ERROR)
        val url = "$FS_BASE/$META_COLLECTION_ID/$META_DOC_ID"
        var (code, body) = execFsRequest("GET", url, creds.second)
        if (code == 401) {
            val refreshed = AnalyticsService.forceRefreshAuthCredentials(context)
                ?: return CuratedCatalogMetaResult(MetaFetchStatus.ERROR)
            val retry = execFsRequest("GET", url, refreshed.second)
            code = retry.first
            body = retry.second
        }
        return parseCuratedCatalogMetaResponse(code, body)
    }

    private fun fetchLiveFromFirestore(context: Context): CuratedQueryParseResult? {
        val creds = AnalyticsService.getOrCreateAuthCredentials(context) ?: return null
        val payloadStr = buildCuratedOutfitsQueryJsonString()
        val url = "$FS_BASE:runQuery"
        var (code, body) = execFsRequest("POST", url, creds.second, payloadStr)
        if (code == 401) {
            val refreshed = AnalyticsService.forceRefreshAuthCredentials(context) ?: return null
            val retry = execFsRequest("POST", url, refreshed.second, payloadStr)
            code = retry.first
            body = retry.second
        }
        if (code !in 200..299) return null
        val parsed = parseCuratedOutfitsRunQueryResponse(body)
        return if (parsed.validResponse) parsed else null
    }

    fun lookIdentityKeys(item: LookbookItem): Set<String> = buildSet {
        val cleanId = item.id.trim()
        val cleanSource = item.sourceId.trim()
        if (cleanId.isNotEmpty()) add(cleanId)
        if (cleanSource.isNotEmpty()) {
            add(cleanSource)
            if (!cleanSource.startsWith("seed_")) add("seed_$cleanSource")
        } else if (cleanId.isNotEmpty() && !cleanId.startsWith("seed_")) {
            add("seed_$cleanId")
        }
    }

    fun isLookInIdSet(item: LookbookItem, storedIds: Set<String>): Boolean {
        if (storedIds.isEmpty()) return false
        return lookIdentityKeys(item).any { it in storedIds }
    }

    fun filterLooksMatchingIds(looks: List<LookbookItem>, storedIds: Set<String>): List<LookbookItem> {
        if (storedIds.isEmpty() || looks.isEmpty()) return emptyList()
        return looks.filter { isLookInIdSet(it, storedIds) }
    }

    fun applyLookSwipeToSets(
        lookId: String,
        liked: Boolean?,
        allLooks: List<LookbookItem>,
        currentLiked: Set<String>,
        currentDisliked: Set<String>
    ): Pair<Set<String>, Set<String>> {
        val cleanId = lookId.trim()
        val matched = allLooks.firstOrNull { it.id == cleanId || cleanId in lookIdentityKeys(it) }
        val keysToClear = buildSet {
            if (cleanId.isNotEmpty()) {
                add(cleanId)
                if (cleanId.startsWith("seed_")) add(cleanId.removePrefix("seed_"))
                else add("seed_$cleanId")
            }
            if (matched != null) addAll(lookIdentityKeys(matched))
        }
        val nextLiked = currentLiked.toMutableSet().apply { removeAll(keysToClear) }
        val nextDisliked = currentDisliked.toMutableSet().apply { removeAll(keysToClear) }
        val canonicalId = matched?.id ?: cleanId
        if (canonicalId.isNotEmpty()) {
            when (liked) {
                true -> nextLiked.add(canonicalId)
                false -> nextDisliked.add(canonicalId)
                null -> Unit
            }
        }
        return nextLiked.toSet() to nextDisliked.toSet()
    }

    private fun execFsRequest(
        method: String,
        url: String,
        bearer: String,
        jsonBody: String? = null
    ): Pair<Int, String> {
        val uri = runCatching { URI(url) }.getOrNull() ?: return 0 to ""
        val host = uri.host?.lowercase(Locale.ROOT) ?: return 0 to ""
        if (!uri.scheme.equals("https", ignoreCase = true) || host !in ALLOWED_HOSTS) return 0 to ""
        var conn: HttpsURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpsURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 18_000
                useCaches = false
                instanceFollowRedirects = false
                requestMethod = method
                setRequestProperty("Authorization", "Bearer $bearer")
                if (jsonBody != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }
            }
            if (jsonBody != null) {
                BufferedWriter(OutputStreamWriter(conn.outputStream, Charsets.UTF_8)).use { it.write(jsonBody) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = if (stream != null) {
                stream.use { ins ->
                    val buf = ByteArray(8192)
                    val out = java.io.ByteArrayOutputStream()
                    var total = 0
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_RESPONSE_BYTES) return 0 to ""
                        out.write(buf, 0, n)
                    }
                    out.toString("UTF-8")
                }
            } else {
                ""
            }
            code to body
        } catch (_: Exception) {
            0 to ""
        } finally {
            conn?.disconnect()
        }
    }
}
