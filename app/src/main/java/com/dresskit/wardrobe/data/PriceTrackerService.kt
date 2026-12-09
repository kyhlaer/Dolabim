package com.dresskit.wardrobe.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dresskit.wardrobe.MainActivity
import com.dresskit.wardrobe.R
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.PriceHistoryEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs
import kotlin.math.roundToInt

data class PriceCheckSummary(
    val checkedCount: Int,
    val droppedCount: Int,
    val droppedNames: List<String>,
    val updatedCount: Int = 0
)

data class PriceUpdateResult(
    val updatedItem: ClothingItem,
    val dropped: Boolean,
    val priceIncreased: Boolean,
    val discountEnded: Boolean,
    val changed: Boolean,
    val previousPrice: Double,
    val newPrice: Double,
    val discountPercent: Int,
    val formattedPrice: String
)

/**
 * Multi-tier product link metadata & price fetcher for Dolabım (Android).
 *
 * - Tier 1: Redirect-following (HTTP 301/302/303/307/308 + HTML meta-refresh/JS redirect),
 *   in-memory cookie jar, modern mobile Chrome headers, gzip decoding, strict 3 MB body limit,
 *   SSRF validation on every hop, and direct Trendyol productDetail JSON endpoint attempt.
 * - Tier 2: Android offscreen WebView fallback (HiddenWebViewProductFetcher) for JS-rendered
 *   storefronts when Tier 1 returns 403/429/503/556 or misses key product fields (without
 *   bypassing CAPTCHAs).
 * - Partial Recovery: Always returns URL-slug derived title/brand/category/color + clean
 *   localized Turkish/English message when price cannot be automatically read.
 */
object PriceTrackerService {

    private const val LEGACY_CHANNEL_ID = "dolabim_price_drops"
    private const val CHANNEL_ID = "dolabim_price_drops_high"
    private const val NOTIFICATION_ACCENT_COLOR = 0xFFB65B43.toInt()
    private const val JOB_ID = 4301
    private const val WORKER_PROXY_ENDPOINT = "https://dolabim-price.dolabim-api.workers.dev/"
    private const val MAX_REDIRECT_HOPS = 6
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 7_000
    private const val MAX_RESPONSE_BYTES = 3 * 1024 * 1024 // 3 MB strict cap
    private const val MAX_IMAGE_BYTES = 5 * 1024 * 1024 // 5 MB image cap

    internal const val MOBILE_CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36"

    private val ALLOWED_REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

    // -----------------------------------------------------------------------
    // 1. Backwards-Compatible Public Parsing & Validation API (1:1 with Web)
    // -----------------------------------------------------------------------

    fun normalizeProductUrl(raw: String): String = ProductMetadataParser.normalizeProductUrl(raw)

    fun extractProductUrlFromText(raw: String): String = ProductMetadataParser.extractProductUrlFromText(raw)

    /** Strict HTTPS check preserved 100% for security guards and existing unit tests. */
    fun isSafeHttpsUrl(raw: String): Boolean {
        val normalized = normalizeProductUrl(raw)
        return SecurityGuards.isSafePublicHttpsUrl(normalized, maxLen = 1500)
    }

    /** Accepts public http:// or https:// product URLs while strictly blocking SSRF/local/unsafe schemes. */
    fun isSafeProductUrl(raw: String): Boolean = ProductMetadataParser.isSafeProductUrl(raw)

    fun parseNormalizedPrice(text: String, currencyHint: String = ""): NormalizedPrice? =
        ProductMetadataParser.parseNormalizedPrice(text, currencyHint = currencyHint)

    fun parsePrice(text: String): Double? = ProductMetadataParser.parsePrice(text)

    fun formatPrice(value: Double, template: String = ""): String =
        ProductMetadataParser.formatPrice(value, template)

    fun extractPriceFromHtml(html: String, urlStr: String = ""): Double? =
        ProductMetadataParser.extractMetadataFromHtml(html, urlStr).price

    fun extractMetadataFromHtml(html: String, urlStr: String = "", statusCode: Int = 200): ProductMetadataResult =
        ProductMetadataParser.extractMetadataFromHtml(html, urlStr, statusCode)

    // -----------------------------------------------------------------------
    // 2. Tier-1 HTTP Engine (Redirects + Cookie Jar + GZIP + Trendyol API)
    // -----------------------------------------------------------------------

    private data class HttpFetchOutcome(
        val finalUrl: String,
        val statusCode: Int,
        val body: String
    )

    private class SimpleCookieJar {
        private val store = LinkedHashMap<String, MutableMap<String, String>>()

        fun saveFromHeaders(host: String, headerFields: Map<String?, List<String>>) {
            val domainKey = baseDomain(host)
            val cookies = store.getOrPut(domainKey) { LinkedHashMap() }
            for ((k, values) in headerFields) {
                if (!k.equals("Set-Cookie", ignoreCase = true)) continue
                for (raw in values) {
                    val pair = raw.substringBefore(';').trim()
                    val eq = pair.indexOf('=')
                    if (eq > 0) {
                        val name = pair.substring(0, eq).trim()
                        val value = pair.substring(eq + 1).trim()
                        if (name.isNotEmpty() && cookies.size < 40) {
                            cookies[name] = value
                        }
                    }
                }
            }
        }

        fun cookieHeaderFor(host: String): String? {
            val map = store[baseDomain(host)] ?: return null
            if (map.isEmpty()) return null
            return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }

        private fun baseDomain(host: String): String {
            val parts = host.lowercase(Locale.ROOT).split('.')
            return if (parts.size >= 2) parts.takeLast(2).joinToString(".") else host.lowercase(Locale.ROOT)
        }
    }

    private fun readBoundedStream(input: InputStream, isGzip: Boolean, maxBytes: Int): ByteArray {
        val stream = if (isGzip) GZIPInputStream(input) else input
        stream.use { src ->
            val out = ByteArrayOutputStream(minOf(maxBytes, 65_536))
            val buf = ByteArray(8192)
            var total = 0
            while (total < maxBytes) {
                val read = src.read(buf, 0, minOf(buf.size, maxBytes - total))
                if (read <= 0) break
                out.write(buf, 0, read)
                total += read
            }
            return out.toByteArray()
        }
    }

    private fun executeTier1HttpGet(
        initialUrl: String,
        acceptHeader: String,
        extraHeaders: Map<String, String> = emptyMap(),
        followHtmlRedirects: Boolean = true
    ): HttpFetchOutcome? {
        var currentUrl = ProductMetadataParser.upgradeHttpToHttps(initialUrl)
        if (currentUrl.isEmpty()) return null

        val cookieJar = SimpleCookieJar()
        for (hop in 0..MAX_REDIRECT_HOPS) {
            if (!SecurityGuards.isSafePublicHttpsUrl(currentUrl, maxLen = 2048)) return null
            val uri = runCatching { URI(currentUrl) }.getOrNull() ?: return null
            val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return null
            if (!SecurityGuards.isPublicHostResolved(host)) return null

            var conn: HttpsURLConnection? = null
            try {
                conn = (URL(currentUrl).openConnection() as? HttpsURLConnection)?.apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", MOBILE_CHROME_UA)
                    setRequestProperty("Accept", acceptHeader)
                    setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7")
                    setRequestProperty("Accept-Encoding", "gzip")
                    setRequestProperty("Sec-Fetch-Dest", "document")
                    setRequestProperty("Sec-Fetch-Mode", "navigate")
                    setRequestProperty("Sec-Fetch-Site", "none")
                    setRequestProperty("Sec-Fetch-User", "?1")
                    setRequestProperty("Upgrade-Insecure-Requests", "1")
                    setRequestProperty("Cache-Control", "no-cache")
                    cookieJar.cookieHeaderFor(host)?.let { setRequestProperty("Cookie", it) }
                    extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
                } ?: return null

                val code = conn.responseCode
                runCatching { cookieJar.saveFromHeaders(host, conn.headerFields) }

                if (code in ALLOWED_REDIRECT_CODES && hop < MAX_REDIRECT_HOPS) {
                    val loc = conn.getHeaderField("Location")?.trim()
                    conn.disconnect()
                    if (loc.isNullOrEmpty()) return HttpFetchOutcome(currentUrl, code, "")
                    val resolved = runCatching { uri.resolve(loc).toString() }.getOrNull() ?: return null
                    val nextSafe = ProductMetadataParser.upgradeHttpToHttps(resolved)
                    if (nextSafe.isEmpty()) return HttpFetchOutcome(currentUrl, code, "")
                    currentUrl = nextSafe
                    continue
                }

                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val isGzip = conn.contentEncoding?.contains("gzip", ignoreCase = true) == true
                val bytes = if (stream != null) {
                    runCatching { readBoundedStream(stream, isGzip, MAX_RESPONSE_BYTES) }.getOrDefault(ByteArray(0))
                } else {
                    ByteArray(0)
                }
                val body = String(bytes, Charsets.UTF_8)
                conn.disconnect()

                // Follow HTML meta-refresh or simple JS redirects on short links (ty.gl / app.hb.biz)
                if (followHtmlRedirects && code in 200..299 && hop < MAX_REDIRECT_HOPS && body.isNotEmpty()) {
                    val htmlRedirect = ProductMetadataParser.extractHtmlRedirectUrl(body, currentUrl)
                    if (htmlRedirect != null) {
                        val nextSafe = ProductMetadataParser.upgradeHttpToHttps(htmlRedirect)
                        if (nextSafe.isNotEmpty() && nextSafe != currentUrl) {
                            currentUrl = nextSafe
                            continue
                        }
                    }
                }

                return HttpFetchOutcome(currentUrl, code, body)
            } catch (_: Exception) {
                conn?.disconnect()
                return HttpFetchOutcome(currentUrl, 0, "")
            }
        }
        return HttpFetchOutcome(currentUrl, 0, "")
    }

    private fun tryTrendyolProductApi(contentId: String, refererUrl: String): ProductMetadataResult? {
        val endpoints = listOf(
            "https://public.trendyol.com/discovery-web-productgw-service/api/productDetail/$contentId?storefrontId=1&culture=tr-TR",
            "https://apigw.trendyol.com/discovery-web-productgw-service/api/productDetail/$contentId?storefrontId=1&culture=tr-TR"
        )
        for (ep in endpoints) {
            val outcome = executeTier1HttpGet(
                initialUrl = ep,
                acceptHeader = "application/json, text/plain, */*",
                extraHeaders = mapOf(
                    "Origin" to "https://www.trendyol.com",
                    "Referer" to refererUrl,
                    "Sec-Fetch-Dest" to "empty",
                    "Sec-Fetch-Mode" to "cors",
                    "Sec-Fetch-Site" to "same-site"
                ),
                followHtmlRedirects = false
            ) ?: continue
            if (outcome.statusCode in 200..299 && outcome.body.isNotBlank()) {
                val parsed = ProductMetadataParser.parseTrendyolProductJson(outcome.body, refererUrl)
                if (parsed != null && (parsed.price != null || parsed.title.isNotBlank())) {
                    return parsed
                }
            }
        }
        return null
    }

    private fun tryWorkerProxy(targetUrl: String, inputUrl: String): ProductMetadataResult? {
        val encoded = runCatching { URLEncoder.encode(targetUrl, "UTF-8") }.getOrNull() ?: return null
        val endpoint = "$WORKER_PROXY_ENDPOINT?url=$encoded"
        val outcome = executeTier1HttpGet(
            initialUrl = endpoint,
            acceptHeader = "application/json, text/plain, */*",
            extraHeaders = mapOf(
                "Sec-Fetch-Dest" to "empty",
                "Sec-Fetch-Mode" to "cors",
                "Sec-Fetch-Site" to "cross-site"
            ),
            followHtmlRedirects = false
        ) ?: return null
        if (outcome.statusCode in 200..299 && outcome.body.isNotBlank()) {
            return ProductMetadataParser.parseWorkerProductJson(outcome.body, inputUrl)
        }
        return null
    }

    // -----------------------------------------------------------------------
    // 3. Unified Multi-Tier Metadata Fetch (Worker + Tier 1 + Trendyol API + Tier 2 WebView)
    // -----------------------------------------------------------------------

    suspend fun fetchProductMetadata(
        urlStr: String,
        context: Context? = null
    ): ProductMetadataResult? = withContext(Dispatchers.IO) {
        val inputUrl = ProductMetadataParser.extractProductUrlFromText(urlStr)
        if (!SecurityGuards.isSafePublicHttpOrHttpsUrl(inputUrl, maxLen = 1500)) {
            return@withContext null
        }
        val upgradedStart = ProductMetadataParser.upgradeHttpToHttps(inputUrl)
        var bestResult: ProductMetadataResult? = null
        var resolvedUrl = upgradedStart

        // Fast Tier 0: Dedicated Dolabım Cloudflare Worker proxy (avoids heavy WebView when successful)
        tryWorkerProxy(upgradedStart, inputUrl)?.let { workerRes ->
            if (workerRes.resolvedUrl.isNotBlank()) {
                resolvedUrl = workerRes.resolvedUrl
            }
            if (!workerRes.botBlocked && workerRes.price != null && workerRes.price > 0.0) {
                return@withContext workerRes.copy(inputUrl = inputUrl, resolvedUrl = resolvedUrl)
            }
            bestResult = workerRes.copy(inputUrl = inputUrl, resolvedUrl = resolvedUrl)
        }

        // Fast path: if URL already contains a Trendyol contentId, try direct productDetail JSON API first
        ProductMetadataParser.extractTrendyolContentId(resolvedUrl)?.let { cid ->
            tryTrendyolProductApi(cid, resolvedUrl)?.let { apiRes ->
                val alignedApi = apiRes.copy(inputUrl = inputUrl, resolvedUrl = resolvedUrl)
                bestResult = bestResult?.let { ProductMetadataParser.mergeMetadata(alignedApi, it) } ?: alignedApi
                if (bestResult?.price != null && bestResult?.title?.isNotBlank() == true) {
                    return@withContext bestResult
                }
            }
        }

        // Tier 1: Direct mobile-Chrome HTTP fetch with redirect chain + cookie jar + gzip
        val tier1 = executeTier1HttpGet(
            initialUrl = resolvedUrl,
            acceptHeader = "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
            followHtmlRedirects = true
        )

        var tier1Status = 0
        var confirmedCaptchaWall = false
        if (tier1 != null) {
            resolvedUrl = tier1.finalUrl.ifBlank { upgradedStart }
            tier1Status = tier1.statusCode

            // If a shortlink (ty.gl / tyml.gl) resolved to a Trendyol URL with contentId, try Trendyol API now!
            if (resolvedUrl != upgradedStart) {
                ProductMetadataParser.extractTrendyolContentId(resolvedUrl)?.let { cid ->
                    tryTrendyolProductApi(cid, resolvedUrl)?.let { apiRes ->
                        val normalizedApi = apiRes.copy(inputUrl = inputUrl, resolvedUrl = resolvedUrl)
                        bestResult = bestResult?.let { ProductMetadataParser.mergeMetadata(normalizedApi, it) } ?: normalizedApi
                        if (bestResult?.price != null && bestResult?.title?.isNotBlank() == true) {
                            return@withContext bestResult
                        }
                    }
                }
            }

            if (tier1.body.isNotBlank()) {
                val htmlParsed = ProductMetadataParser.extractMetadataFromHtml(
                    html = tier1.body,
                    pageUrl = resolvedUrl,
                    statusCode = tier1.statusCode
                ).copy(inputUrl = inputUrl, resolvedUrl = resolvedUrl)

                // Check if body explicitly contains a CAPTCHA/human-verification widget (never attempt to bypass)
                if (htmlParsed.botBlocked && htmlParsed.price == null &&
                    Regex("""(?:cf-turnstile|g-recaptcha|h-captcha|px-captcha|captcha-delivery|verify you are human|robot olmad)""", RegexOption.IGNORE_CASE)
                        .containsMatchIn(tier1.body.take(40_000))
                ) {
                    confirmedCaptchaWall = true
                }

                bestResult = bestResult?.let { ProductMetadataParser.mergeMetadata(it, htmlParsed) } ?: htmlParsed
                if (bestResult?.price != null && bestResult?.title?.isNotBlank() == true && bestResult?.imageUrls?.isNotEmpty() == true) {
                    return@withContext bestResult
                }
            } else if (tier1.statusCode in setOf(403, 429, 503, 556)) {
                val slugRes = ProductMetadataParser.buildSlugOnlyResult(inputUrl, resolvedUrl, botBlocked = true)
                bestResult = bestResult?.let { ProductMetadataParser.mergeMetadata(it, slugRes) } ?: slugRes
            }
        }

        // Tier 2: Android invisible background WebView fallback for JS-rendered pages (never bypasses CAPTCHAs)
        val needsWebView = context != null &&
            !confirmedCaptchaWall &&
            (bestResult == null ||
                bestResult!!.price == null ||
                bestResult!!.title.isBlank() ||
                tier1Status in setOf(403, 429, 503, 556))

        if (needsWebView) {
            val webViewRes = HiddenWebViewProductFetcher.fetch(context!!, resolvedUrl)
            if (webViewRes != null) {
                val aligned = webViewRes.copy(inputUrl = inputUrl)
                bestResult = bestResult?.let { ProductMetadataParser.mergeMetadata(aligned, it) } ?: aligned
            }
        }

        // Partial Recovery Guarantee: never return zero data when a valid URL was supplied
        bestResult ?: ProductMetadataParser.buildSlugOnlyResult(
            inputUrl = inputUrl,
            resolvedUrl = resolvedUrl,
            botBlocked = tier1Status in setOf(403, 429, 503, 556)
        )
    }

    /** Backwards-compatible price-only helper. */
    suspend fun fetchProductPrice(urlStr: String, context: Context? = null): Pair<Double, String>? {
        val meta = fetchProductMetadata(urlStr, context) ?: return null
        val price = meta.price ?: return null
        val formatted = meta.formattedPrice.ifBlank { formatPrice(price, if (meta.currency == "TRY") "TL" else meta.currency) }
        return price to formatted
    }

    /**
     * Safely downloads a public HTTPS product image into local ImageStorage (bounded to 5 MB,
     * SSRF-verified via SecurityGuards, decoded via BitmapFactory).
     */
    suspend fun downloadSafeProductImageToStorage(
        context: Context,
        imageUrl: String
    ): SavedPhotoPair? = withContext(Dispatchers.IO) {
        val safeUrl = ProductMetadataParser.resolveAbsoluteImageUrl(imageUrl)
        if (!SecurityGuards.isSafePublicHttpsUrl(safeUrl, maxLen = 1500)) return@withContext null
        val conn = SecurityGuards.openSafeHttpsGet(
            initialUrl = safeUrl,
            maxRedirects = 3,
            connectTimeoutMs = 5_000,
            readTimeoutMs = 6_000,
            headers = mapOf(
                "User-Agent" to MOBILE_CHROME_UA,
                "Accept" to "image/avif,image/webp,image/jpeg,image/png,*/*;q=0.8"
            )
        ) ?: return@withContext null
        try {
            val bytes = readBoundedStream(conn.inputStream, false, MAX_IMAGE_BYTES)
            if (bytes.isEmpty()) return@withContext null
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
            try {
                ImageStorage.saveFromBitmap(context, bmp)
            } finally {
                bmp.recycle()
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    // -----------------------------------------------------------------------
    // 4. Bulk Wishlist Checking, Notifications & Periodic WorkManager
    // -----------------------------------------------------------------------

    const val PERIODIC_WORK_NAME = "wishlist-price-check"
    const val PERIODIC_CHECK_INTERVAL_HOURS = 3L
    const val FOREGROUND_AUTO_CHECK_COOLDOWN_MS = 45L * 60L * 1000L // 45 minutes (1:1 with Web)
    private const val PREFS_PRICE_TRACKER = "dolabim_price_tracker_prefs"
    private const val KEY_LAST_AUTO_CHECK_MS = "last_auto_price_check_ms"
    private const val PRICE_EPSILON = 0.5
    private const val MAX_PRICE_HISTORY_POINTS = 20

    private val BRAND_NOTE_PREFIX_REGEX = Regex("^(?:marka|brand)\\s*[:\\-–—]\\s*", RegexOption.IGNORE_CASE)

    fun cleanBrandForNotes(rawBrand: String): String {
        var cleaned = rawBrand.trim()
        while (cleaned.isNotEmpty()) {
            val next = BRAND_NOTE_PREFIX_REGEX.replaceFirst(cleaned, "").trim()
            if (next == cleaned) break
            cleaned = next
        }
        return cleaned
    }

    fun resolveFetchedBrandNote(existingNotes: String, rawBrand: String): String {
        if (existingNotes.trim().isNotEmpty()) return existingNotes
        return cleanBrandForNotes(rawBrand)
    }

    fun shouldApplyAutoGarmentName(
        currentName: String,
        lastAutoGeneratedName: String,
        isNameProtected: Boolean,
        isEditing: Boolean
    ): Boolean {
        if (isEditing || isNameProtected) return false
        val trimmed = currentName.trim()
        if (trimmed.isEmpty()) return true
        val lastAuto = lastAutoGeneratedName.trim()
        return lastAuto.isNotEmpty() && trimmed == lastAuto
    }

    fun calculateDiscountPercent(originalPrice: Double, currentPrice: Double): Int {
        if (!originalPrice.isFinite() || !currentPrice.isFinite() ||
            originalPrice <= 0.0 || currentPrice <= 0.0 ||
            currentPrice >= originalPrice - PRICE_EPSILON
        ) {
            return 0
        }
        return (((originalPrice - currentPrice) / originalPrice) * 100.0).roundToInt().coerceIn(0, 99)
    }

    fun applyFetchedPriceToItem(
        item: ClothingItem,
        livePrice: Double,
        formattedOverride: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): PriceUpdateResult {
        if (!livePrice.isFinite() || livePrice <= 0.0) {
            return PriceUpdateResult(
                updatedItem = item,
                dropped = false,
                priceIncreased = false,
                discountEnded = false,
                changed = false,
                previousPrice = 0.0,
                newPrice = 0.0,
                discountPercent = 0,
                formattedPrice = ""
            )
        }

        val currentPrice = item.lastCheckedPrice.takeIf { it > 0.0 }
            ?: parsePrice(item.priceText)
            ?: 0.0
        val hadActiveDiscount = item.priceDropped && item.previousPrice > currentPrice + PRICE_EPSILON
        val originalPrice = when {
            hadActiveDiscount -> item.previousPrice
            currentPrice > 0.0 -> currentPrice
            else -> livePrice
        }
        val liveFormatted = formattedOverride.ifBlank {
            formatPrice(livePrice, item.priceText.ifBlank { "TL" })
        }

        var dropped = false
        var priceIncreased = false
        var discountEnded = false
        var nextPriceDropped = false
        var nextPreviousPrice = 0.0
        var notifyFromPrice = 0.0

        when {
            currentPrice > 0.0 && livePrice < currentPrice - PRICE_EPSILON -> {
                val refOriginal = maxOf(originalPrice, currentPrice)
                dropped = true
                notifyFromPrice = currentPrice
                nextPriceDropped = livePrice < refOriginal - PRICE_EPSILON
                nextPreviousPrice = if (nextPriceDropped) refOriginal else 0.0
            }
            currentPrice > 0.0 && livePrice > currentPrice + PRICE_EPSILON -> {
                priceIncreased = true
                if (hadActiveDiscount && livePrice < originalPrice - PRICE_EPSILON) {
                    // Partial rise: still below pre-discount original price
                    nextPriceDropped = true
                    nextPreviousPrice = originalPrice
                } else {
                    // Returned to or exceeded original price: discount ended
                    discountEnded = item.priceDropped
                    nextPriceDropped = false
                    nextPreviousPrice = 0.0
                }
            }
            else -> {
                val stillValidDiscount = item.priceDropped && item.previousPrice > livePrice + PRICE_EPSILON
                discountEnded = item.priceDropped && !stillValidDiscount
                nextPriceDropped = stillValidDiscount
                nextPreviousPrice = if (stillValidDiscount) item.previousPrice else 0.0
            }
        }

        val discountPercent = if (nextPriceDropped) {
            calculateDiscountPercent(nextPreviousPrice, livePrice)
        } else {
            0
        }

        val lastRecorded = item.priceHistory.lastOrNull()
        val shouldRecordPoint = lastRecorded == null || abs(lastRecorded.price - livePrice) > PRICE_EPSILON
        val nextHistory = if (shouldRecordPoint) {
            (item.priceHistory + PriceHistoryEntry(livePrice, nowMs)).takeLast(MAX_PRICE_HISTORY_POINTS)
        } else {
            item.priceHistory
        }

        val updatedItem = item.copy(
            priceText = liveFormatted,
            lastCheckedPrice = livePrice,
            previousPrice = nextPreviousPrice,
            priceDropped = nextPriceDropped,
            priceHistory = nextHistory
        )

        val changed = abs(livePrice - currentPrice) > PRICE_EPSILON ||
            item.priceText != liveFormatted ||
            item.priceDropped != nextPriceDropped ||
            abs(item.previousPrice - nextPreviousPrice) > PRICE_EPSILON ||
            item.lastCheckedPrice <= 0.0

        return PriceUpdateResult(
            updatedItem = updatedItem,
            dropped = dropped,
            priceIncreased = priceIncreased,
            discountEnded = discountEnded,
            changed = changed,
            previousPrice = notifyFromPrice,
            newPrice = livePrice,
            discountPercent = discountPercent,
            formattedPrice = liveFormatted
        )
    }

    fun shouldRunForegroundAutoCheck(
        context: Context,
        cooldownMs: Long = FOREGROUND_AUTO_CHECK_COOLDOWN_MS,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_PRICE_TRACKER, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_AUTO_CHECK_MS, 0L)
        return last <= 0L || (nowMs - last) >= cooldownMs
    }

    fun markAutoPriceCheckDone(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_PRICE_TRACKER, Context.MODE_PRIVATE)
        prefs.edit().putLong(KEY_LAST_AUTO_CHECK_MS, nowMs).apply()
    }

    fun cancelPriceDropNotification(context: Context, notificationId: Int) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(notificationId)
        }
    }

    suspend fun checkAllWishlistPrices(
        context: Context,
        repository: WardrobeRepository
    ): PriceCheckSummary {
        repository.load()
        val items = repository.items.value.filter {
            it.isWishlist && isSafeProductUrl(it.productUrl)
        }
        var checked = 0
        var dropped = 0
        var updatedCount = 0
        val droppedNames = mutableListOf<String>()

        for (item in items) {
            val cleanItemUrl = normalizeProductUrl(item.productUrl)
            val live = fetchProductPrice(cleanItemUrl, context) ?: continue
            checked++
            val (livePrice, liveFormatted) = live
            val res = applyFetchedPriceToItem(item, livePrice, liveFormatted)

            if (res.changed) {
                repository.updateItem(res.updatedItem)
                updatedCount++
            }
            if (res.dropped) {
                val oldText = item.priceText.ifBlank { formatPrice(res.previousPrice, liveFormatted) }
                dropped++
                droppedNames.add(item.name)
                sendPriceDropNotification(
                    context = context,
                    itemName = item.name,
                    oldPriceText = oldText,
                    newPriceText = res.formattedPrice,
                    notificationId = item.id.hashCode()
                )
            } else if (res.discountEnded) {
                cancelPriceDropNotification(context, item.id.hashCode())
            }
        }

        markAutoPriceCheckDone(context)

        return PriceCheckSummary(
            checkedCount = checked,
            droppedCount = dropped,
            droppedNames = droppedNames,
            updatedCount = updatedCount
        )
    }

    fun sendPriceDropNotification(
        context: Context,
        itemName: String,
        oldPriceText: String,
        newPriceText: String,
        notificationId: Int
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
            val channel = NotificationChannel(
                CHANNEL_ID,
                "İstek Listesi Fiyat Bildirimleri",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "İstek listesindeki ürünlerin fiyatı düştüğünde bildirim gönderir."
                enableVibration(true)
                setShowBadge(true)
            }
            manager.createNotificationChannel(channel)
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_dolabim)
            .setColor(NOTIFICATION_ACCENT_COLOR)
            .setContentTitle("Fiyat Düştü! $itemName")
            .setContentText("$oldPriceText → $newPriceText")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("İstek listendeki \"$itemName\" ürünü $oldPriceText fiyatından $newPriceText fiyatına düştü!")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    fun schedulePeriodicPriceCheck(context: Context, forceUpdate: Boolean = false) {
        val appCtx = context.applicationContext
        // Cancel legacy 12-hour JobScheduler entry so only the fresh 3-hour WorkManager schedule runs
        runCatching {
            val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            scheduler?.cancel(JOB_ID)
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<WishlistPriceCheckWorker>(
            PERIODIC_CHECK_INTERVAL_HOURS,
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        val policy = if (forceUpdate) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP
        runCatching {
            WorkManager.getInstance(appCtx).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                policy,
                request
            )
        }
    }
}

class WishlistPriceCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            val repo = WardrobeRepository(applicationContext)
            repo.load()
            PriceTrackerService.checkAllWishlistPrices(applicationContext, repo)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

class PriceCheckJobService : JobService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters?): Boolean {
        val appCtx = applicationContext
        serviceScope.launch {
            try {
                val repo = WardrobeRepository(appCtx)
                repo.load()
                PriceTrackerService.checkAllWishlistPrices(appCtx, repo)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        serviceScope.cancel()
        return true
    }
}
