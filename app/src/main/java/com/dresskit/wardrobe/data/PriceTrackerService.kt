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
import java.util.zip.InflaterInputStream
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs
import kotlin.math.roundToInt

data class PriceCheckSummary(
    val checkedCount: Int,
    val droppedCount: Int,
    val droppedNames: List<String>,
    val updatedCount: Int = 0,
    val failedCount: Int = 0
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
    val formattedPrice: String,
    val status: String = "ok",
    val siteDiscountDetected: Boolean = false
)

/**
 * Multi-tier product link metadata & price fetcher for Dolabım (Android).
 *
 * - Fast Shopify Shortcut: Direct `/products/<handle>.js` & `.json` fetch with `?variant=` matching.
 * - Tier 1 (Fast Direct HTTP): Redirect-following (HTTP 301/302/303/307/308 + HTML meta-refresh/JS
 *   redirects), in-memory cookie jar, modern Chrome headers, `Accept-Language: tr-TR,tr;q=0.9,en;q=0.8`,
 *   gzip decoding, strict 3 MB body cap, SSRF validation on every hop, Trendyol productDetail API,
 *   and full [PriceExtractionEngine] multi-layer parsing (Shopify, İkas, Ticimax, IdeaSoft, T-Soft,
 *   WooCommerce, Trendyol, Inditex, Shopier, JSON-LD, Meta, Smart DOM).
 * - Worker Proxy Fallback: Dedicated Dolabım Cloudflare Worker when Tier 1 hits bot wall or misses price.
 * - Tier 2 (Offscreen Android WebView Fallback): 11s timeout headless WebView with live JS extraction
 *   (`__NEXT_DATA__`, `productDetailModel`, JSON-LD, computed strikethrough/active DOM prices) and strict
 *   memory cleanup (`destroy()`), aborting immediately on CAPTCHA gates.
 */
object PriceTrackerService {

    private const val LEGACY_CHANNEL_ID = "dolabim_price_drops"
    private const val CHANNEL_ID = "dolabim_price_drops_high"
    const val EXTRA_OPEN_ITEM_ID = "open_item_id"
    private const val ACTION_OPEN_PRICE_DROP_ITEM_SUFFIX = ".ACTION_OPEN_PRICE_DROP_ITEM"
    private val SAFE_OPEN_ITEM_ID_REGEX = Regex("^[a-zA-Z0-9._:-]{1,128}$")
    private const val NOTIFICATION_ACCENT_COLOR = 0xFFB65B43.toInt()
    private const val JOB_ID = 4301
    private const val WORKER_PROXY_ENDPOINT = "https://dolabim-price.dolabim-api.workers.dev/"
    private const val JINA_PROXY_PREFIX = "https://r.jina.ai/"
    private const val MAX_REDIRECT_HOPS = 6
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 12_000
    private const val JINA_READ_TIMEOUT_MS = 14_000
    private const val WORKER_READ_TIMEOUT_MS = 10_000
    private const val MAX_RESPONSE_BYTES = 3 * 1024 * 1024 // 3 MB strict cap
    private const val MAX_IMAGE_BYTES = 5 * 1024 * 1024 // 5 MB image cap

    internal const val MOBILE_CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.6998.135 Mobile Safari/537.36"

    private val ALLOWED_REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

    // -----------------------------------------------------------------------
    // 1. Backwards-Compatible Public Parsing & Validation API (1:1 with Web)
    // -----------------------------------------------------------------------

    fun normalizeProductUrl(raw: String): String = PriceExtractionEngine.normalizeProductUrl(raw)

    fun extractProductUrlFromText(raw: String): String = PriceExtractionEngine.extractProductUrlFromText(raw)

    /** Strict HTTPS check preserved 100% for security guards and existing unit tests. */
    fun isSafeHttpsUrl(raw: String): Boolean {
        val normalized = normalizeProductUrl(raw)
        return SecurityGuards.isSafePublicHttpsUrl(normalized, maxLen = 1500)
    }

    /** Accepts public http:// or https:// product URLs while strictly blocking SSRF/local/unsafe schemes. */
    fun isSafeProductUrl(raw: String): Boolean = PriceExtractionEngine.isSafeProductUrl(raw)

    fun parseNormalizedPrice(text: String, currencyHint: String = ""): NormalizedPrice? =
        PriceExtractionEngine.parseNormalizedPrice(text, currencyHint = currencyHint)

    fun parsePrice(text: String): Double? = PriceExtractionEngine.parsePrice(text)

    fun formatPrice(value: Double, template: String = ""): String =
        PriceExtractionEngine.formatPrice(value, template)

    fun formatPriceForCurrency(value: Double, currency: String = "TRY"): String =
        PriceExtractionEngine.formatPriceForCurrency(value, currency)

    fun extractPriceFromHtml(html: String, urlStr: String = ""): Double? =
        PriceExtractionEngine.extractMetadataFromHtml(html, urlStr).price

    fun extractMetadataFromHtml(html: String, urlStr: String = "", statusCode: Int = 200): ProductMetadataResult =
        PriceExtractionEngine.extractMetadataFromHtml(html, urlStr, statusCode)

    // -----------------------------------------------------------------------
    // 2. Tier-1 HTTP Engine (Redirects + Cookie Jar + GZIP + Shopify/Trendyol)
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

    private fun readBoundedStream(input: InputStream, contentEncoding: String?, maxBytes: Int): ByteArray {
        val enc = contentEncoding?.lowercase(Locale.ROOT).orEmpty()
        val stream = when {
            enc.contains("gzip") -> GZIPInputStream(input)
            enc.contains("deflate") -> InflaterInputStream(input)
            else -> input
        }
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
        followHtmlRedirects: Boolean = true,
        readTimeoutMs: Int = READ_TIMEOUT_MS
    ): HttpFetchOutcome? {
        var currentUrl = PriceExtractionEngine.upgradeHttpToHttps(initialUrl)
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
                    readTimeout = readTimeoutMs
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", MOBILE_CHROME_UA)
                    setRequestProperty("Accept", acceptHeader)
                    setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8")
                    setRequestProperty("Accept-Encoding", "gzip, deflate")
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
                    val nextSafe = PriceExtractionEngine.upgradeHttpToHttps(resolved)
                    if (nextSafe.isEmpty()) return HttpFetchOutcome(currentUrl, code, "")
                    currentUrl = nextSafe
                    continue
                }

                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val contentEncoding = conn.contentEncoding
                val bytes = if (stream != null) {
                    runCatching { readBoundedStream(stream, contentEncoding, MAX_RESPONSE_BYTES) }.getOrDefault(ByteArray(0))
                } else {
                    ByteArray(0)
                }
                val body = String(bytes, Charsets.UTF_8)
                conn.disconnect()

                // Follow HTML meta-refresh or simple JS redirects on short links (ty.gl / app.hb.biz / bit.ly)
                if (followHtmlRedirects && code in 200..299 && hop < MAX_REDIRECT_HOPS && body.isNotEmpty()) {
                    val htmlRedirect = PriceExtractionEngine.extractHtmlRedirectUrl(body, currentUrl)
                    if (htmlRedirect != null) {
                        val nextSafe = PriceExtractionEngine.upgradeHttpToHttps(htmlRedirect)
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

    private fun tryShopifyJsonShortcut(productUrl: String): ProductMetadataResult? {
        val candidates = PriceExtractionEngine.buildShopifyJsonUrls(productUrl)
        if (candidates.isEmpty()) return null
        for (ep in candidates) {
            val outcome = executeTier1HttpGet(
                initialUrl = ep,
                acceptHeader = "application/json, text/plain, */*",
                extraHeaders = mapOf(
                    "Sec-Fetch-Dest" to "empty",
                    "Sec-Fetch-Mode" to "cors",
                    "Sec-Fetch-Site" to "same-origin"
                ),
                followHtmlRedirects = false
            ) ?: continue
            if (outcome.statusCode in 200..299 && outcome.body.trimStart().startsWith("{")) {
                val parsed = PriceExtractionEngine.parseShopifyProductJson(outcome.body, productUrl)
                if (parsed?.price != null && parsed.price > 0.0) {
                    return parsed
                }
            }
        }
        return null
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
                val parsed = PriceExtractionEngine.parseTrendyolProductJson(outcome.body, refererUrl)
                if (parsed != null && (parsed.price != null || parsed.title.isNotBlank())) {
                    return parsed
                }
            }
        }
        return null
    }

    private fun tryJinaHtmlProxy(targetUrl: String, inputUrl: String): ProductMetadataResult? {
        val safeTarget = PriceExtractionEngine.upgradeHttpToHttps(targetUrl)
        if (safeTarget.isEmpty()) return null
        val endpoint = "$JINA_PROXY_PREFIX$safeTarget"
        val outcome = executeTier1HttpGet(
            initialUrl = endpoint,
            acceptHeader = "text/html, text/plain, */*",
            extraHeaders = mapOf(
                "X-Return-Format" to "html",
                "Sec-Fetch-Dest" to "empty",
                "Sec-Fetch-Mode" to "cors",
                "Sec-Fetch-Site" to "cross-site"
            ),
            followHtmlRedirects = false,
            readTimeoutMs = JINA_READ_TIMEOUT_MS
        ) ?: return null
        if (outcome.statusCode in 200..299 && outcome.body.length >= 120) {
            return PriceExtractionEngine.extractMetadataFromHtml(
                html = outcome.body,
                pageUrl = safeTarget,
                statusCode = outcome.statusCode
            ).copy(inputUrl = inputUrl, resolvedUrl = safeTarget)
        }
        return null
    }

    private fun tryJinaMarkdownProxy(targetUrl: String, inputUrl: String): ProductMetadataResult? {
        val safeTarget = PriceExtractionEngine.upgradeHttpToHttps(targetUrl)
        if (safeTarget.isEmpty()) return null
        val endpoint = "$JINA_PROXY_PREFIX$safeTarget"
        val outcome = executeTier1HttpGet(
            initialUrl = endpoint,
            acceptHeader = "text/plain, */*",
            extraHeaders = mapOf(
                "Sec-Fetch-Dest" to "empty",
                "Sec-Fetch-Mode" to "cors",
                "Sec-Fetch-Site" to "cross-site"
            ),
            followHtmlRedirects = false,
            readTimeoutMs = WORKER_READ_TIMEOUT_MS
        ) ?: return null
        if (outcome.statusCode in 200..299 && outcome.body.length >= 80) {
            // Detect cached Akamai empty shell ("Title: &nbsp;" with no product content) — 1:1 with Web
            val isEmptyAkamaiSnapshot = outcome.body.length < 600 &&
                Regex("""Title:\s*(?:&nbsp;|\u00A0)?\s*(?:\r?\n|$)""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(outcome.body)
            if (isEmptyAkamaiSnapshot) {
                return PriceExtractionEngine.buildSlugOnlyResult(
                    inputUrl = inputUrl,
                    resolvedUrl = safeTarget,
                    botBlocked = true
                )
            }
            val parsed = PriceExtractionEngine.extractMetadataFromHtml(
                html = outcome.body,
                pageUrl = safeTarget,
                statusCode = outcome.statusCode
            )
            val mdImgs = Regex("""!\[[^\]]*\]\((https?://[^\s)]+)\)""", RegexOption.IGNORE_CASE)
                .findAll(outcome.body)
                .map { PriceExtractionEngine.resolveAbsoluteImageUrl(it.groupValues[1], safeTarget) }
                .filter { it.isNotEmpty() && !Regex("""(?:logo|icon|sprite|badge|flag|pixel)""", RegexOption.IGNORE_CASE).containsMatchIn(it) }
                .distinct()
                .take(5)
                .toList()
            val mergedImgs = if (parsed.botBlocked) emptyList() else (parsed.imageUrls + mdImgs).distinct().take(5)
            return parsed.copy(
                inputUrl = inputUrl,
                resolvedUrl = safeTarget,
                imageUrls = mergedImgs
            )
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
            followHtmlRedirects = false,
            readTimeoutMs = WORKER_READ_TIMEOUT_MS
        ) ?: return null
        if (outcome.statusCode in 200..299 && outcome.body.isNotBlank()) {
            return PriceExtractionEngine.parseWorkerProductJson(outcome.body, inputUrl)
        }
        return null
    }

    // -----------------------------------------------------------------------
    // 3. Unified Multi-Tier Metadata Fetch (Category -> Shopify -> Tier 1 -> Jina HTML -> Worker -> Tier 2 WebView -> Jina MD)
    // -----------------------------------------------------------------------

    suspend fun fetchProductMetadata(
        urlStr: String,
        context: Context? = null
    ): ProductMetadataResult? = withContext(Dispatchers.IO) {
        val inputUrl = PriceExtractionEngine.extractProductUrlFromText(urlStr)
        if (!SecurityGuards.isSafePublicHttpOrHttpsUrl(inputUrl, maxLen = 1500)) {
            return@withContext null
        }
        val upgradedStart = PriceExtractionEngine.upgradeHttpToHttps(inputUrl)
        var bestResult: ProductMetadataResult? = null
        var resolvedUrl = upgradedStart

        // Guard: Detect category / collection / listing URLs immediately instead of misreporting bot blocks
        if (PriceExtractionEngine.isCategoryPageUrl(upgradedStart)) {
            return@withContext PriceExtractionEngine.buildCategoryPageResult(inputUrl, upgradedStart)
        }

        // Fast Path A: Direct Shopify /products/<handle>.js & .json shortcut
        tryShopifyJsonShortcut(upgradedStart)?.let { shopRes ->
            return@withContext shopRes.copy(inputUrl = inputUrl, resolvedUrl = upgradedStart)
        }

        // Fast Path B: Direct Trendyol productDetail JSON API if contentId is already in URL
        PriceExtractionEngine.extractTrendyolContentId(resolvedUrl)?.let { cid ->
            tryTrendyolProductApi(cid, resolvedUrl)?.let { apiRes ->
                val alignedApi = apiRes.copy(inputUrl = inputUrl, resolvedUrl = resolvedUrl)
                bestResult = alignedApi
                if (alignedApi.price != null && alignedApi.title.isNotBlank()) {
                    return@withContext alignedApi
                }
            }
        }

        // Tier 1 (Primary): Direct modern-Chrome HTTP fetch with cookies, redirects, gzip/deflate,
        // and full PriceExtractionEngine (Ticimax, İkas, Shopify, Woo, Trendyol, Inditex, Shopier, JSON-LD, Meta, Smart DOM)
        val tier1 = executeTier1HttpGet(
            initialUrl = resolvedUrl,
            acceptHeader = "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
            followHtmlRedirects = true,
            readTimeoutMs = READ_TIMEOUT_MS
        )

        var tier1Status = 0
        var confirmedCaptchaWall = false
        if (tier1 != null) {
            resolvedUrl = tier1.finalUrl.ifBlank { upgradedStart }
            tier1Status = tier1.statusCode

            // If a shortlink (ty.gl / bit.ly) resolved to a category page, report cleanly right away
            if (resolvedUrl != upgradedStart && PriceExtractionEngine.isCategoryPageUrl(resolvedUrl)) {
                return@withContext PriceExtractionEngine.buildCategoryPageResult(inputUrl, resolvedUrl)
            }

            // If a shortlink (ty.gl / bit.ly) resolved to a Shopify or Trendyol URL, try fast APIs!
            if (resolvedUrl != upgradedStart) {
                tryShopifyJsonShortcut(resolvedUrl)?.let { shopRes ->
                    return@withContext shopRes.copy(inputUrl = inputUrl, resolvedUrl = resolvedUrl)
                }
                PriceExtractionEngine.extractTrendyolContentId(resolvedUrl)?.let { cid ->
                    tryTrendyolProductApi(cid, resolvedUrl)?.let { apiRes ->
                        val normalizedApi = apiRes.copy(inputUrl = inputUrl, resolvedUrl = resolvedUrl)
                        bestResult = bestResult?.let { PriceExtractionEngine.mergeMetadata(normalizedApi, it) } ?: normalizedApi
                        if (bestResult?.price != null && bestResult?.title?.isNotBlank() == true) {
                            return@withContext bestResult
                        }
                    }
                }
            }

            if (tier1.body.isNotBlank()) {
                val htmlParsed = PriceExtractionEngine.extractMetadataFromHtml(
                    html = tier1.body,
                    pageUrl = resolvedUrl,
                    statusCode = tier1.statusCode
                ).copy(inputUrl = inputUrl, resolvedUrl = resolvedUrl)

                if (htmlParsed.botBlocked && htmlParsed.price == null &&
                    Regex("""(?:cf-turnstile|h-captcha|px-captcha|captcha-delivery|verify you are human|robot olmad)""", RegexOption.IGNORE_CASE)
                        .containsMatchIn(tier1.body.take(40_000))
                ) {
                    confirmedCaptchaWall = true
                }

                bestResult = bestResult?.let { PriceExtractionEngine.mergeMetadata(it, htmlParsed) } ?: htmlParsed
                if (bestResult?.price != null && bestResult?.price!! > 0.0 && bestResult?.title?.isNotBlank() == true) {
                    return@withContext bestResult
                }
            } else if (tier1.statusCode in setOf(403, 429, 503, 556)) {
                val slugRes = PriceExtractionEngine.buildSlugOnlyResult(inputUrl, resolvedUrl, botBlocked = true)
                bestResult = bestResult?.let { PriceExtractionEngine.mergeMetadata(it, slugRes) } ?: slugRes
            }
        }

        // Tier 1.5a (Jina HTML Fallback — 1:1 with Web): Fetches full HTML (preserving Ticimax productDetailModel,
        // İkas __NEXT_DATA__, Inditex JSON-LD & both discounted/original prices) when Tier 1 timed out or got blocked.
        if (bestResult?.price == null) {
            tryJinaHtmlProxy(resolvedUrl, inputUrl)?.let { jinaRes ->
                bestResult = bestResult?.let { PriceExtractionEngine.mergeMetadata(jinaRes, it) } ?: jinaRes
                if (!jinaRes.botBlocked && jinaRes.price != null && jinaRes.price > 0.0) {
                    return@withContext bestResult
                }
            }
        }

        // Tier 1.5b (Worker Proxy Fallback): Dedicated Cloudflare Worker when Tier 1 + Jina HTML missed price
        if (bestResult?.price == null) {
            tryWorkerProxy(resolvedUrl, inputUrl)?.let { workerRes ->
                if (workerRes.resolvedUrl.isNotBlank()) {
                    resolvedUrl = workerRes.resolvedUrl
                }
                val aligned = workerRes.copy(inputUrl = inputUrl, resolvedUrl = resolvedUrl)
                bestResult = bestResult?.let { PriceExtractionEngine.mergeMetadata(aligned, it) } ?: aligned
                if (!aligned.botBlocked && aligned.price != null && aligned.price > 0.0) {
                    return@withContext bestResult
                }
            }
        }

        // Tier 2 (Offscreen Android WebView Fallback): Triggered for JS-rendered storefronts or missing price.
        // Never attempts to solve, click through, or wait out CAPTCHAs/anti-bot gates.
        val needsWebView = context != null &&
            !confirmedCaptchaWall &&
            (bestResult == null ||
                bestResult!!.price == null ||
                bestResult!!.title.isBlank())

        if (needsWebView) {
            val webViewRes = HiddenWebViewProductFetcher.fetch(context!!, resolvedUrl)
            if (webViewRes != null) {
                val aligned = webViewRes.copy(inputUrl = inputUrl)
                bestResult = bestResult?.let { PriceExtractionEngine.mergeMetadata(aligned, it) } ?: aligned
                if (bestResult?.price != null && bestResult?.price!! > 0.0) {
                    return@withContext bestResult
                }
            }
        }

        // Tier 2.5 (Jina Markdown Fallback): Last-resort text/price extraction if HTML & WebView missed
        if (bestResult?.price == null) {
            tryJinaMarkdownProxy(resolvedUrl, inputUrl)?.let { jinaMdRes ->
                bestResult = bestResult?.let { PriceExtractionEngine.mergeMetadata(jinaMdRes, it) } ?: jinaMdRes
            }
        }

        // Partial Recovery Guarantee: never return zero data when a valid URL was supplied
        bestResult ?: PriceExtractionEngine.buildSlugOnlyResult(
            inputUrl = inputUrl,
            resolvedUrl = resolvedUrl,
            botBlocked = tier1Status in setOf(403, 429, 503, 556)
        )
    }

    /** Backwards-compatible price-only helper. */
    suspend fun fetchProductPrice(urlStr: String, context: Context? = null): Pair<Double, String>? {
        val meta = fetchProductMetadata(urlStr, context) ?: return null
        val price = meta.price ?: return null
        val formatted = meta.formattedPrice.ifBlank { formatPriceForCurrency(price, meta.currency) }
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
        val safeUrl = PriceExtractionEngine.resolveAbsoluteImageUrl(imageUrl)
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
            val bytes = readBoundedStream(conn.inputStream, null, MAX_IMAGE_BYTES)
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
    // 4. Discount Tracking Engine, Bulk Check (with Progress), Notifications & WorkManager
    // -----------------------------------------------------------------------

    const val PERIODIC_WORK_NAME = "wishlist-price-check"
    const val PERIODIC_CHECK_INTERVAL_HOURS = 3L
    const val FOREGROUND_AUTO_CHECK_COOLDOWN_MS = 45L * 60L * 1000L // 45 minutes (legacy test compatibility)
    const val STARTUP_AUTO_CHECK_COOLDOWN_MS = 6L * 60L * 60L * 1000L // 6 hours silent launch auto-check (1:1 with Web)
    private const val PREFS_PRICE_TRACKER = "dolabim_price_tracker_prefs"
    private const val KEY_LAST_AUTO_CHECK_MS = "last_auto_price_check_ms"
    private const val PRICE_EPSILON = 0.5
    private const val MAX_PRICE_HISTORY_POINTS = 30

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

    /**
     * Records a failed/WAF-blocked price check while preserving all saved prices intact.
     */
    fun markPriceCheckError(
        item: ClothingItem,
        nowMs: Long = System.currentTimeMillis(),
        status: String = "error"
    ): ClothingItem {
        return item.copy(
            lastPriceCheckAtMs = nowMs,
            priceCheckStatus = status
        )
    }

    /**
     * Applies a live price fetch to a wishlist [ClothingItem]. 1:1 mirror of Web `applyFetchedPriceToItem`.
     *
     * Triggers `priceDropped = true` ("İndirimde!") ONLY on a genuine tracked price drop
     * (`livePrice < currentPrice - 0.5`), NEVER from unverified storefront marketing strikethroughs
     * (e.g. stores like Void that permanently show inflated crossed-out MSRPs on every product).
     * Also self-heals legacy corrupted site-only discount flags on re-check.
     */
    fun applyFetchedPriceToItem(
        item: ClothingItem,
        livePrice: Double,
        formattedOverride: String = "",
        nowMs: Long = System.currentTimeMillis(),
        liveOriginalPrice: Double? = null,
        currency: String = ""
    ): PriceUpdateResult {
        if (!livePrice.isFinite() || livePrice <= 0.0) {
            return PriceUpdateResult(
                updatedItem = markPriceCheckError(item, nowMs),
                dropped = false,
                priceIncreased = false,
                discountEnded = false,
                changed = false,
                previousPrice = 0.0,
                newPrice = 0.0,
                discountPercent = 0,
                formattedPrice = "",
                status = "error"
            )
        }

        val resolvedCurrency = currency.ifBlank {
            item.currency.ifBlank { PriceExtractionEngine.detectCurrencyCode(item.priceText) }
        }
        val currentPrice = item.lastCheckedPrice.takeIf { it > 0.0 }
            ?: parsePrice(item.priceText)
            ?: 0.0

        // Distinguish a genuine tracked price drop from a stale storefront-only crossed-out MSRP
        val hadFakeSiteOnlyDiscount = item.originalPrice > 0.0 && (
            (item.priceHistory.isNotEmpty() && item.priceHistory.none { it.price > currentPrice + PRICE_EPSILON }) ||
                (item.priceHistory.isEmpty() && item.previousPrice <= 0.0)
            )
        val hadRealTrackedDiscount = item.priceDropped &&
            !hadFakeSiteOnlyDiscount &&
            item.previousPrice > currentPrice + PRICE_EPSILON

        val baselineOriginal = when {
            hadRealTrackedDiscount -> item.previousPrice
            currentPrice > 0.0 -> currentPrice
            else -> livePrice
        }

        val liveFormatted = formattedOverride.ifBlank {
            val tpl = if (item.priceText.isNotBlank()) item.priceText else if (resolvedCurrency == "TRY") "TL" else resolvedCurrency
            formatPrice(livePrice, tpl)
        }

        var dropped = false
        var priceIncreased = false
        var discountEnded = false
        var nextPriceDropped = false
        var nextPreviousPrice = 0.0
        val nextOriginalPrice = 0.0
        var notifyFromPrice = 0.0
        var status = "unchanged"

        when {
            currentPrice > 0.0 && livePrice < currentPrice - PRICE_EPSILON -> {
                val refOriginal = maxOf(baselineOriginal, currentPrice)
                dropped = true
                status = "dropped"
                notifyFromPrice = currentPrice
                nextPriceDropped = livePrice < refOriginal - PRICE_EPSILON
                nextPreviousPrice = if (nextPriceDropped) refOriginal else 0.0
            }
            currentPrice > 0.0 && livePrice > currentPrice + PRICE_EPSILON -> {
                priceIncreased = true
                status = "increased"
                if (hadRealTrackedDiscount && livePrice < baselineOriginal - PRICE_EPSILON) {
                    // Partial rise: still below pre-drop tracked price
                    nextPriceDropped = true
                    nextPreviousPrice = baselineOriginal
                } else {
                    // Returned to or exceeded original tracked price (or healed from stale low price): discount ended
                    discountEnded = item.priceDropped
                    nextPriceDropped = false
                    nextPreviousPrice = 0.0
                }
            }
            else -> {
                val stillValidDiscount = hadRealTrackedDiscount && item.previousPrice > livePrice + PRICE_EPSILON
                discountEnded = item.priceDropped && !stillValidDiscount
                nextPriceDropped = stillValidDiscount
                nextPreviousPrice = if (stillValidDiscount) item.previousPrice else 0.0
                status = if (currentPrice <= 0.0) "ok" else "unchanged"
            }
        }

        val discountPercent = if (nextPriceDropped) {
            calculateDiscountPercent(nextPreviousPrice, livePrice)
        } else {
            0
        }

        // If healing a corrupted site-only discount (e.g. Slatra 1600 -> 2100 or Void fake badge), reset bogus lowest/history
        val healedCorruptedBaseline = hadFakeSiteOnlyDiscount && !nextPriceDropped && item.priceHistory.size <= 1
        val lowestCandidate = if (healedCorruptedBaseline) {
            livePrice
        } else {
            listOfNotNull(
                item.lowestPrice.takeIf { it > 0.0 },
                currentPrice.takeIf { it > 0.0 },
                livePrice
            ).minOrNull() ?: livePrice
        }

        val baseHistory = if (healedCorruptedBaseline) emptyList() else item.priceHistory
        val lastRecorded = baseHistory.lastOrNull()
        val shouldRecordPoint = lastRecorded == null || abs(lastRecorded.price - livePrice) > PRICE_EPSILON
        val nextHistory = if (shouldRecordPoint) {
            (baseHistory + PriceHistoryEntry(livePrice, nowMs)).takeLast(MAX_PRICE_HISTORY_POINTS)
        } else {
            baseHistory
        }

        val updatedItem = item.copy(
            priceText = liveFormatted,
            lastCheckedPrice = livePrice,
            previousPrice = nextPreviousPrice,
            originalPrice = nextOriginalPrice,
            lowestPrice = lowestCandidate,
            currency = resolvedCurrency,
            lastPriceCheckAtMs = nowMs,
            priceCheckStatus = status,
            priceDropped = nextPriceDropped,
            priceHistory = nextHistory
        )

        val changed = abs(livePrice - currentPrice) > PRICE_EPSILON ||
            item.priceText != liveFormatted ||
            item.priceDropped != nextPriceDropped ||
            abs(item.previousPrice - nextPreviousPrice) > PRICE_EPSILON ||
            abs(item.originalPrice - nextOriginalPrice) > PRICE_EPSILON ||
            abs(item.lowestPrice - lowestCandidate) > PRICE_EPSILON ||
            item.priceCheckStatus != status ||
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
            formattedPrice = liveFormatted,
            status = status,
            siteDiscountDetected = false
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

    fun shouldRunStartupAutoCheck(
        context: Context,
        cooldownMs: Long = STARTUP_AUTO_CHECK_COOLDOWN_MS,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = shouldRunForegroundAutoCheck(context, cooldownMs, nowMs)

    fun markAutoPriceCheckDone(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_PRICE_TRACKER, Context.MODE_PRIVATE)
        prefs.edit().putLong(KEY_LAST_AUTO_CHECK_MS, nowMs).apply()
    }

    fun isSafeOpenItemId(raw: String?): Boolean =
        !raw.isNullOrBlank() && SAFE_OPEN_ITEM_ID_REGEX.matches(raw)

    data class PriceDropNotificationContent(
        val title: String,
        val compactText: String,
        val bigText: String
    )

    fun formatPriceDropNotificationContent(
        itemName: String,
        oldPriceText: String,
        newPriceText: String,
        discountPercent: Int = 0,
        isEn: Boolean = false
    ): PriceDropNotificationContent {
        val cleanName = itemName.trim().ifEmpty { if (isEn) "Wishlist item" else "İstek listesi ürünü" }
        val pctSuffix = if (discountPercent > 0) {
            if (isEn) " (-$discountPercent%)" else " (-%$discountPercent)"
        } else {
            ""
        }
        val title = if (isEn) "Price Drop! $cleanName" else "Fiyat Düştü! $cleanName"
        val compactText = "$oldPriceText → $newPriceText$pctSuffix"
        val bigText = if (isEn) {
            "\"$cleanName\" in your wishlist dropped from $oldPriceText to $newPriceText!$pctSuffix"
        } else {
            "İstek listendeki \"$cleanName\" ürünü $oldPriceText fiyatından $newPriceText fiyatına düştü!$pctSuffix"
        }
        return PriceDropNotificationContent(
            title = title,
            compactText = compactText,
            bigText = bigText
        )
    }

    private fun isEnglishAppLanguage(context: Context): Boolean {
        val code = runCatching {
            context.applicationContext
                .getSharedPreferences("dolabim_prefs", Context.MODE_PRIVATE)
                .getString("app_language", "TR")
        }.getOrNull()
        return !code.equals("TR", ignoreCase = true)
    }

    fun cancelPriceDropNotification(context: Context, notificationId: Int) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(notificationId)
        }
    }

    suspend fun checkAllWishlistPrices(
        context: Context,
        repository: WardrobeRepository,
        onProgress: ((completed: Int, total: Int) -> Unit)? = null
    ): PriceCheckSummary {
        repository.load()
        val items = repository.items.value.filter {
            it.isWishlist && isSafeProductUrl(it.productUrl)
        }
        var checked = 0
        var dropped = 0
        var updatedCount = 0
        var failedCount = 0
        val droppedNames = mutableListOf<String>()
        val total = items.size

        items.forEachIndexed { index, item ->
            val cleanItemUrl = normalizeProductUrl(item.productUrl)
            val meta = fetchProductMetadata(cleanItemUrl, context)
            val livePrice = meta?.price
            if (livePrice == null || livePrice <= 0.0) {
                failedCount++
                val errStatus = when {
                    meta?.isCategoryPage == true -> "category"
                    meta?.botBlocked == true -> "blocked"
                    else -> "error"
                }
                repository.updateItem(markPriceCheckError(item, status = errStatus))
                onProgress?.invoke(index + 1, total)
                return@forEachIndexed
            }

            checked++
            val res = applyFetchedPriceToItem(
                item = item,
                livePrice = livePrice,
                formattedOverride = meta.formattedPrice,
                liveOriginalPrice = meta.originalPrice,
                currency = meta.currency
            )

            repository.updateItem(res.updatedItem)
            if (res.changed) {
                updatedCount++
            }
            if (res.dropped || res.siteDiscountDetected) {
                val oldPriceVal = if (res.previousPrice > 0.0) res.previousPrice else res.updatedItem.effectiveOriginalPrice
                val oldText = if (oldPriceVal > 0.0) formatPrice(oldPriceVal, res.formattedPrice) else item.priceText
                dropped++
                droppedNames.add(item.name)
                sendPriceDropNotification(
                    context = context,
                    itemName = item.name,
                    oldPriceText = oldText,
                    newPriceText = res.formattedPrice,
                    notificationId = item.id.hashCode(),
                    itemId = item.id,
                    discountPercent = res.discountPercent
                )
            } else if (res.discountEnded) {
                cancelPriceDropNotification(context, item.id.hashCode())
            }
            onProgress?.invoke(index + 1, total)
        }

        markAutoPriceCheckDone(context)

        return PriceCheckSummary(
            checkedCount = checked,
            droppedCount = dropped,
            droppedNames = droppedNames,
            updatedCount = updatedCount,
            failedCount = failedCount
        )
    }

    fun sendPriceDropNotification(
        context: Context,
        itemName: String,
        oldPriceText: String,
        newPriceText: String,
        notificationId: Int,
        itemId: String = "",
        discountPercent: Int = 0,
        isEn: Boolean = isEnglishAppLanguage(context)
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
            action = "${context.packageName}$ACTION_OPEN_PRICE_DROP_ITEM_SUFFIX"
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (isSafeOpenItemId(itemId)) {
                putExtra(EXTRA_OPEN_ITEM_ID, itemId)
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val content = formatPriceDropNotificationContent(
            itemName = itemName,
            oldPriceText = oldPriceText,
            newPriceText = newPriceText,
            discountPercent = discountPercent,
            isEn = isEn
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_dolabim)
            .setColor(NOTIFICATION_ACCENT_COLOR)
            .setContentTitle(content.title)
            .setContentText(content.compactText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.bigText))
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
