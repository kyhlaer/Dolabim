package com.dresskit.wardrobe.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.util.Base64
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.localizedText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStreamWriter
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class MediaModerationException(
    val code: String,
    val reason: String,
    val httpStatus: Int = 0,
    override val message: String
) : IllegalStateException(message)

data class MediaModerationHttpResult(
    val httpCode: Int,
    val body: String,
    val transportError: Throwable? = null
)

data class MediaModerationVerdict(
    val allowed: Boolean,
    val code: String,
    val reason: String,
    val message: String = ""
)

/**
 * Fail-Closed Edge Visual & Video-Frame Moderation Client (Android).
 * Exact 1:1 parity with Web `docs/js/media-moderation.js` and `moderation-worker/src/index.js`.
 */
object MediaModerationClient {

    const val DEFAULT_MODERATION_ENDPOINT =
        "https://dolabim-moderation.dolabim-api.workers.dev/moderate"
    const val MAX_IMAGES_PER_BATCH = 4
    const val SCAN_MAX_SIDE_PX = 512
    const val SCAN_JPEG_QUALITY = 72
    const val SCAN_MAX_DATA_URI_CHARS = 450_000
    const val MODERATION_TIMEOUT_MS = 15_000
    const val TRANSIENT_RETRY_DELAY_MS = 800L

    val TRANSIENT_RETRY_HTTP_STATUSES: Set<Int> = setOf(502, 503, 504)
    val VIDEO_FRAME_RATIOS: DoubleArray = doubleArrayOf(0.10, 0.50, 0.85)

    val POLICY_REJECTION_REASONS: Set<String> = setOf(
        "nudity",
        "violence",
        "hate_or_weapon",
        "child_safety",
        "graphic",
        "safety_blocked"
    )

    private val DATA_URI_IMAGE_REGEX =
        Regex("^data:image/(?:jpeg|jpg|png|webp|gif);base64,([A-Za-z0-9+/=\\r\\n\\s]+)$", RegexOption.IGNORE_CASE)

    // Session-only in-memory cache (never written to disk) to avoid redundant rescans on repeated profile edits.
    private val sessionApprovedDigests = ConcurrentHashMap<String, MutableSet<String>>()

    fun getStatusLabel(lang: AppLanguage = AppLanguage.TR): String = localizedText(
        lang,
        "İçerik güvenlik kontrolünden geçiriliyor...",
        "Checking media safety..."
    )

    fun getPolicyRejectionMessage(lang: AppLanguage = AppLanguage.TR): String = localizedText(
        lang,
        "Bu görsel topluluk kurallarına aykırı içerik barındırdığı için yüklenemedi.",
        "This media could not be uploaded because it violates our community guidelines."
    )

    fun getServiceUnavailableMessage(lang: AppLanguage = AppLanguage.TR): String = localizedText(
        lang,
        "Güvenlik kontrolü tamamlanamadığı için görsel yüklenemedi. İnternet bağlantını kontrol edip tekrar dene.",
        "Media could not be uploaded because the safety check could not be completed. Please check your connection and try again."
    )

    fun clearSessionCache() {
        sessionApprovedDigests.clear()
    }

    private fun digestString(raw: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun isApprovedInSession(uid: String, dataUrl: String): Boolean {
        val cleanUid = uid.trim()
        if (cleanUid.isEmpty() || dataUrl.isBlank()) return false
        return sessionApprovedDigests[cleanUid]?.contains(digestString(dataUrl)) == true
    }

    private fun markApprovedInSession(uid: String, dataUrls: List<String>) {
        val cleanUid = uid.trim()
        if (cleanUid.isEmpty() || dataUrls.isEmpty()) return
        val set = sessionApprovedDigests.getOrPut(cleanUid) {
            Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
        }
        dataUrls.forEach { url ->
            if (url.isNotBlank()) set.add(digestString(url))
        }
        if (set.size > 400) {
            set.clear()
            dataUrls.forEach { url ->
                if (url.isNotBlank()) set.add(digestString(url))
            }
        }
    }

    // ==================== Video Sample Timestamps (10%, 50%, 85%) ====================

    fun computeVideoSampleTimesUs(durationMs: Long): List<Long> {
        if (durationMs <= 50L) {
            return listOf(50_000L, 250_000L, 500_000L)
        }
        val maxSafeMs = max(50L, durationMs - 50L)
        return VIDEO_FRAME_RATIOS.map { ratio ->
            val rawMs = (durationMs.toDouble() * ratio).roundToInt().toLong()
            val clampedMs = rawMs.coerceIn(0L, maxSafeMs)
            clampedMs * 1000L
        }
    }

    // ==================== Lightweight 512px JPEG Scan Encoding ====================

    private fun encodeBitmapForModeration(source: Bitmap, maxSide: Int = SCAN_MAX_SIDE_PX): String? {
        val srcW = source.width
        val srcH = source.height
        if (srcW <= 0 || srcH <= 0) return null
        val scale = min(1f, maxSide.toFloat() / max(srcW, srcH).toFloat())
        val targetW = max(1, (srcW * scale).roundToInt())
        val targetH = max(1, (srcH * scale).roundToInt())

        val scaled = if (targetW != srcW || targetH != srcH) {
            Bitmap.createScaledBitmap(source, targetW, targetH, true)
        } else {
            source
        }
        val rgbCanvasBmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(rgbCanvasBmp)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(scaled, 0f, 0f, null)

            for (quality in intArrayOf(SCAN_JPEG_QUALITY, 60, 48, 38)) {
                val baos = ByteArrayOutputStream()
                rgbCanvasBmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                val dataUri = "data:image/jpeg;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                if (dataUri.length <= SCAN_MAX_DATA_URI_CHARS) {
                    return dataUri
                }
            }
            return null
        } finally {
            rgbCanvasBmp.recycle()
            if (scaled !== source) scaled.recycle()
        }
    }

    fun prepareImageForModeration(dataUrl: String): String {
        val trimmed = dataUrl.trim()
        val match = DATA_URI_IMAGE_REGEX.matchEntire(trimmed)
            ?: throw IllegalArgumentException("Invalid image data URI")
        val rawB64 = match.groupValues[1].replace(Regex("\\s+"), "")
        val decodedBytes = Base64.decode(rawB64, Base64.DEFAULT)
        if (decodedBytes.isEmpty()) throw IllegalArgumentException("Empty image bytes")

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IllegalArgumentException("Undecodable image")
        }

        var sampleSize = 1
        while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > SCAN_MAX_SIDE_PX * 2) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bmp = BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.size, decodeOpts)
            ?: throw IllegalArgumentException("Bitmap decode failed")
        return try {
            encodeBitmapForModeration(bmp)
                ?: throw IllegalStateException("Could not encode moderation scan thumbnail")
        } finally {
            bmp.recycle()
        }
    }

    fun extractVideoModerationFrames(videoFile: File?, posterBase64: String = ""): List<String> {
        if (videoFile == null || !videoFile.exists() || videoFile.length() <= 0L) {
            return emptyList()
        }
        val retriever = MediaMetadataRetriever()
        val frames = ArrayList<String>(MAX_IMAGES_PER_BATCH)
        try {
            retriever.setDataSource(videoFile.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val sampleTimesUs = computeVideoSampleTimesUs(durationMs)

            for (timeUs in sampleTimesUs) {
                val frameBmp = runCatching {
                    retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                }.getOrNull()
                if (frameBmp != null) {
                    try {
                        val encoded = encodeBitmapForModeration(frameBmp)
                        if (!encoded.isNullOrBlank()) {
                            frames.add(encoded)
                        }
                    } finally {
                        frameBmp.recycle()
                    }
                }
            }

            if (frames.isEmpty()) {
                val fallbackBmp = runCatching { retriever.getFrameAtTime(0L) }.getOrNull()
                if (fallbackBmp != null) {
                    try {
                        encodeBitmapForModeration(fallbackBmp)?.let { frames.add(it) }
                    } finally {
                        fallbackBmp.recycle()
                    }
                }
            }

            if (posterBase64.isNotBlank() && frames.size < MAX_IMAGES_PER_BATCH) {
                runCatching { prepareImageForModeration(posterBase64) }.getOrNull()?.let { posterThumb ->
                    if (posterThumb.isNotBlank()) frames.add(posterThumb)
                }
            }
        } catch (_: Throwable) {
            return emptyList()
        } finally {
            runCatching { retriever.release() }
        }
        return frames.take(MAX_IMAGES_PER_BATCH)
    }

    // ==================== Pure-Kotlin Strict JSON Codec (Android + JVM Unit-Test Safe) ====================

    private fun escapeJsonString(raw: String): String {
        val sb = StringBuilder(raw.length + 8)
        sb.append('"')
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u%04x".format(ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    internal fun buildModerationRequestJson(
        preparedImages: List<String>,
        contextTag: String,
        text: String
    ): String {
        val sb = StringBuilder(256 + preparedImages.sumOf { it.length })
        sb.append("{\"images\":[")
        preparedImages.forEachIndexed { idx, img ->
            if (idx > 0) sb.append(',')
            sb.append(escapeJsonString(img))
        }
        sb.append("],\"context\":")
        sb.append(escapeJsonString(contextTag.trim().lowercase(Locale.ROOT).ifBlank { "post" }))
        sb.append(",\"text\":")
        sb.append(escapeJsonString(text.trim().take(1000)))
        sb.append('}')
        return sb.toString()
    }

    private class StrictJsonParser(private val src: String) {
        private var pos = 0

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        fun parseRootObject(): Map<String, Any?>? {
            skipWs()
            if (pos >= src.length || src[pos] != '{') return null
            val obj = parseObject() ?: return null
            skipWs()
            return if (pos == src.length) obj else null
        }

        private fun parseValue(): Any? {
            skipWs()
            if (pos >= src.length) throw IllegalArgumentException("Unexpected EOF")
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> if (src.startsWith("true", pos)) { pos += 4; true } else throw IllegalArgumentException("Bad token")
                'f' -> if (src.startsWith("false", pos)) { pos += 5; false } else throw IllegalArgumentException("Bad token")
                'n' -> if (src.startsWith("null", pos)) { pos += 4; null } else throw IllegalArgumentException("Bad token")
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected char ${src[pos]}")
            }
        }

        private fun parseObject(): Map<String, Any?>? {
            if (pos >= src.length || src[pos] != '{') return null
            pos++
            skipWs()
            val map = LinkedHashMap<String, Any?>()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                if (pos >= src.length || src[pos] != '"') return null
                val key = parseString()
                skipWs()
                if (pos >= src.length || src[pos] != ':') return null
                pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos >= src.length) return null
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> return null
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            skipWs()
            val list = ArrayList<Any?>()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWs()
                if (pos >= src.length) throw IllegalArgumentException("Unterminated array")
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> throw IllegalArgumentException("Expected ',' or ']'")
                }
            }
        }

        private fun parseString(): String {
            pos++ // opening '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Bad unicode escape")
                                val hex = src.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Bad escape \\$esc")
                        }
                    }
                    else -> {
                        if (c.code < 0x20) throw IllegalArgumentException("Control char in string")
                        sb.append(c)
                    }
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (src[pos] == '-') pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val token = src.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLong()
        }
    }

    internal fun parseStrictJsonObject(rawBody: String): Map<String, Any?>? =
        runCatching { StrictJsonParser(rawBody).parseRootObject() }.getOrNull()

    // ==================== Response Parsing (Strictly Fail-Closed) ====================

    fun parseModerationHttpResponse(
        httpCode: Int,
        rawBody: String,
        lang: AppLanguage = AppLanguage.TR
    ): MediaModerationVerdict {
        if (httpCode !in 200..299 || rawBody.isBlank()) {
            return MediaModerationVerdict(
                allowed = false,
                code = "service_unavailable",
                reason = "http_$httpCode",
                message = getServiceUnavailableMessage(lang)
            )
        }

        val json = parseStrictJsonObject(rawBody)
            ?: return MediaModerationVerdict(
                allowed = false,
                code = "service_unavailable",
                reason = "invalid_json",
                message = getServiceUnavailableMessage(lang)
            )

        val allowedAny = json["allowed"]
        if (allowedAny !is Boolean) {
            return MediaModerationVerdict(
                allowed = false,
                code = "service_unavailable",
                reason = "missing_allowed_flag",
                message = getServiceUnavailableMessage(lang)
            )
        }

        if (allowedAny) {
            return MediaModerationVerdict(
                allowed = true,
                code = "clean",
                reason = "clean",
                message = ""
            )
        }

        val reason = (json["reason"] as? String).orEmpty().trim().lowercase(Locale.ROOT)
        return if (reason in POLICY_REJECTION_REASONS) {
            MediaModerationVerdict(
                allowed = false,
                code = "policy_rejected",
                reason = reason,
                message = getPolicyRejectionMessage(lang)
            )
        } else {
            MediaModerationVerdict(
                allowed = false,
                code = "service_unavailable",
                reason = reason.ifBlank { "service_unavailable" },
                message = getServiceUnavailableMessage(lang)
            )
        }
    }

    // ==================== Default HTTPS Transport ====================

    private fun executeHttpsPost(
        endpoint: String,
        idToken: String,
        payloadJson: String
    ): MediaModerationHttpResult {
        val uri = runCatching { URI(endpoint) }.getOrNull()
            ?: return MediaModerationHttpResult(0, "", IllegalArgumentException("Invalid moderation endpoint"))
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            return MediaModerationHttpResult(0, "", SecurityException("Moderation endpoint must use HTTPS"))
        }
        var conn: HttpsURLConnection? = null
        return try {
            conn = (URL(endpoint).openConnection() as HttpsURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = MODERATION_TIMEOUT_MS
                readTimeout = MODERATION_TIMEOUT_MS
                instanceFollowRedirects = false
                doInput = true
                doOutput = true
                setRequestProperty("Authorization", "Bearer $idToken")
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
            }
            BufferedWriter(OutputStreamWriter(conn.outputStream, Charsets.UTF_8)).use { writer ->
                writer.write(payloadJson)
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            MediaModerationHttpResult(code, body, null)
        } catch (err: Throwable) {
            MediaModerationHttpResult(0, "", err)
        } finally {
            conn?.disconnect()
        }
    }

    internal fun isTransientModerationStatus(httpCode: Int): Boolean =
        httpCode in TRANSIENT_RETRY_HTTP_STATUSES

    private fun defaultSleep(delayMs: Long) {
        if (delayMs <= 0L) return
        try {
            Thread.sleep(delayMs)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    internal fun moderatePreparedBatchSync(
        preparedImages: List<String>,
        contextTag: String,
        text: String = "",
        idToken: String,
        lang: AppLanguage = AppLanguage.TR,
        endpoint: String = DEFAULT_MODERATION_ENDPOINT,
        httpExecutor: (endpoint: String, token: String, payloadJson: String) -> MediaModerationHttpResult = ::executeHttpsPost,
        retryDelayMs: Long = TRANSIENT_RETRY_DELAY_MS,
        sleepImpl: (Long) -> Unit = ::defaultSleep
    ): MediaModerationVerdict {
        val cleanToken = idToken.trim()
        if (cleanToken.isEmpty()) {
            throw MediaModerationException(
                code = "service_unavailable",
                reason = "missing_auth_token",
                httpStatus = 401,
                message = getServiceUnavailableMessage(lang)
            )
        }
        if (preparedImages.isEmpty() || preparedImages.size > MAX_IMAGES_PER_BATCH) {
            throw MediaModerationException(
                code = "service_unavailable",
                reason = "invalid_batch_size",
                httpStatus = 400,
                message = getServiceUnavailableMessage(lang)
            )
        }

        val payload = buildModerationRequestJson(preparedImages, contextTag, text)

        for (attempt in 0..1) {
            val httpRes = try {
                httpExecutor(endpoint, cleanToken, payload)
            } catch (err: Throwable) {
                MediaModerationHttpResult(0, "", err)
            }

            if (httpRes.transportError != null) {
                if (attempt == 0) {
                    sleepImpl(retryDelayMs)
                    continue
                }
                throw MediaModerationException(
                    code = "service_unavailable",
                    reason = "network_error",
                    httpStatus = 0,
                    message = getServiceUnavailableMessage(lang)
                )
            }

            if (attempt == 0 && isTransientModerationStatus(httpRes.httpCode)) {
                sleepImpl(retryDelayMs)
                continue
            }

            val verdict = parseModerationHttpResponse(httpRes.httpCode, httpRes.body, lang)
            if (!verdict.allowed) {
                if (verdict.code == "policy_rejected") {
                    AnalyticsService.trackFeature("media_moderation_block", verdict.reason)
                }
                throw MediaModerationException(
                    code = verdict.code,
                    reason = verdict.reason,
                    httpStatus = httpRes.httpCode,
                    message = verdict.message
                )
            }
            AnalyticsService.trackFeature("media_moderation_pass", contextTag)
            return verdict
        }

        throw MediaModerationException(
            code = "service_unavailable",
            reason = "service_unavailable",
            httpStatus = 0,
            message = getServiceUnavailableMessage(lang)
        )
    }

    // ==================== Public High-Level Coroutine Gates ====================

    /**
     * Moderates 1..N image data URLs (downscaled to 512px JPEG 72) in batches of max 4.
     * Strictly FAIL-CLOSED: throws MediaModerationException on policy violation OR any network/server failure.
     */
    suspend fun moderateImagesForCloudUpload(
        images: List<String>,
        contextTag: String = "post",
        text: String = "",
        idToken: String,
        uid: String = "",
        lang: AppLanguage = AppLanguage.TR,
        skipSessionCache: Boolean = false,
        onStatus: ((String) -> Unit)? = null,
        endpoint: String = DEFAULT_MODERATION_ENDPOINT,
        prepareImageImpl: (String) -> String = ::prepareImageForModeration,
        httpExecutor: (endpoint: String, token: String, payloadJson: String) -> MediaModerationHttpResult = ::executeHttpsPost,
        retryDelayMs: Long = TRANSIENT_RETRY_DELAY_MS,
        sleepImpl: (Long) -> Unit = ::defaultSleep
    ) = withContext(Dispatchers.IO) {
        val validInputs = images.map { it.trim() }.filter { it.isNotEmpty() }
        if (validInputs.isEmpty()) return@withContext

        val toScan = if (skipSessionCache || uid.isBlank()) {
            validInputs
        } else {
            validInputs.filterNot { isApprovedInSession(uid, it) }
        }
        if (toScan.isEmpty()) return@withContext

        onStatus?.invoke(getStatusLabel(lang))

        val prepared = ArrayList<String>(toScan.size)
        for (rawImg in toScan) {
            val thumb = runCatching { prepareImageImpl(rawImg) }.getOrNull()
            if (thumb.isNullOrBlank()) {
                throw MediaModerationException(
                    code = "service_unavailable",
                    reason = "image_prepare_failed",
                    httpStatus = 0,
                    message = getServiceUnavailableMessage(lang)
                )
            }
            prepared.add(thumb)
        }

        for (batch in prepared.chunked(MAX_IMAGES_PER_BATCH)) {
            moderatePreparedBatchSync(
                preparedImages = batch,
                contextTag = contextTag,
                text = text,
                idToken = idToken,
                lang = lang,
                endpoint = endpoint,
                httpExecutor = httpExecutor,
                retryDelayMs = retryDelayMs,
                sleepImpl = sleepImpl
            )
        }

        if (uid.isNotBlank()) {
            markApprovedInSession(uid, toScan)
        }
    }

    /**
     * Extracts 3 frames (10%, 50%, 85%) + optional posterBase64 from a video File and
     * moderates them in a single batch. Strictly FAIL-CLOSED if frames cannot be extracted.
     */
    suspend fun moderateVideoForCloudUpload(
        videoFile: File?,
        posterBase64: String = "",
        text: String = "",
        idToken: String,
        lang: AppLanguage = AppLanguage.TR,
        onStatus: ((String) -> Unit)? = null,
        endpoint: String = DEFAULT_MODERATION_ENDPOINT,
        extractFramesImpl: (File?, String) -> List<String> = ::extractVideoModerationFrames,
        httpExecutor: (endpoint: String, token: String, payloadJson: String) -> MediaModerationHttpResult = ::executeHttpsPost,
        retryDelayMs: Long = TRANSIENT_RETRY_DELAY_MS,
        sleepImpl: (Long) -> Unit = ::defaultSleep
    ) = withContext(Dispatchers.IO) {
        onStatus?.invoke(getStatusLabel(lang))

        val frames = runCatching { extractFramesImpl(videoFile, posterBase64) }.getOrDefault(emptyList())
        if (frames.isEmpty()) {
            throw MediaModerationException(
                code = "service_unavailable",
                reason = "video_frame_extraction_failed",
                httpStatus = 0,
                message = getServiceUnavailableMessage(lang)
            )
        }

        moderatePreparedBatchSync(
            preparedImages = frames.take(MAX_IMAGES_PER_BATCH),
            contextTag = "video_frames",
            text = text,
            idToken = idToken,
            lang = lang,
            endpoint = endpoint,
            httpExecutor = httpExecutor,
            retryDelayMs = retryDelayMs,
            sleepImpl = sleepImpl
        )
    }
}
