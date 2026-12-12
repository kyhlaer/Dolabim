package com.dresskit.wardrobe.data

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Android Tier-2 offscreen WebView fallback for JS-rendered storefronts.
 *
 * Security & Lifecycle guarantees:
 * - Never attached to any visible window or layout.
 * - Strict settings: allowFileAccess = false, allowContentAccess = false,
 *   MIXED_CONTENT_NEVER_ALLOW, blockNetworkImage = true, loadsImagesAutomatically = false.
 * - Navigation strictly restricted to public http/https URLs via SecurityGuards.
 * - Heavy media/video/font/image/tracker requests intercepted with empty 204 responses.
 * - NEVER attempts to solve, click through, or wait out CAPTCHAs or Turnstile gates;
 *   if a CAPTCHA/human-verification page is detected, aborts immediately and returns botBlocked.
 * - Always destroyed on Dispatchers.Main via stopLoading() -> loadUrl("about:blank") -> destroy().
 */
object HiddenWebViewProductFetcher {

    private const val TOTAL_TIMEOUT_MS = 7_500L
    private const val POLL_INTERVAL_MS = 500L
    private const val MAX_POLLS = 14

    private val BLOCKED_RESOURCE_EXT_RX = Regex(
        """\.(?:mp4|webm|m3u8|mp3|ogg|wav|woff2?|ttf|otf|eot|png|jpe?g|webp|gif|svg|ico|avif)(?:[?#]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val BLOCKED_TRACKER_HOST_RX = Regex(
        """(?:doubleclick\.net|googlesyndication\.com|googletagmanager\.com|google-analytics\.com|connect\.facebook\.net|hotjar\.com|analytics\.tiktok\.com|clarity\.ms|criteo\.com|taboola\.com|outbrain\.com)""",
        RegexOption.IGNORE_CASE
    )

    private val DOM_EXTRACT_JS = """
        (function() {
          try {
            var href = String(location.href || '');
            var title = String(document.title || '');
            var bodyText = (document.body && document.body.innerText) ? document.body.innerText.slice(0, 12000) : '';
            var lowerSample = (title + ' ' + bodyText.slice(0, 4000)).toLowerCase();
            var hasCaptchaEl = Boolean(
              document.querySelector('iframe[src*="challenges.cloudflare.com"], iframe[src*="turnstile"], .cf-turnstile, .g-recaptcha, .h-captcha, #px-captcha, iframe[src*="captcha-delivery.com"]')
            );
            var hasCaptchaText = /(just a moment\.\.\.|verify you are human|robot olmad[ıi][ğg][ıi]n[ıi]z[ıi]|attention required!\s*\|\s*cloudflare|access denied.*reference\s*#)/i.test(lowerSample);
            var jsonLd = [];
            var scripts = document.querySelectorAll('script[type*="ld+json"]');
            for (var i = 0; i < scripts.length && i < 6; i++) {
              var txt = (scripts[i].textContent || '').trim();
              if (txt) jsonLd.push(txt.slice(0, 40000));
            }
            var meta = {};
            var metas = document.querySelectorAll('meta[property], meta[name], meta[itemprop]');
            for (var j = 0; j < metas.length; j++) {
              var k = (metas[j].getAttribute('property') || metas[j].getAttribute('name') || metas[j].getAttribute('itemprop') || '').toLowerCase();
              var c = metas[j].getAttribute('content') || '';
              if (k && c && !meta[k]) meta[k] = c;
            }
            var trendyolState = null;
            if (window.__PRODUCT_DETAIL_APP_INITIAL_STATE__ && window.__PRODUCT_DETAIL_APP_INITIAL_STATE__.product) {
              var tp = window.__PRODUCT_DETAIL_APP_INITIAL_STATE__.product;
              trendyolState = {
                name: tp.name || '',
                brand: tp.brand && tp.brand.name ? tp.brand.name : '',
                color: tp.color || '',
                price: tp.price || null,
                images: Array.isArray(tp.images) ? tp.images.slice(0, 5) : []
              };
            }
            var priceSelectors = [
              '[itemprop="price"]',
              '[data-testid*="price"]',
              '[class*="prc-dsc"]',
              '[class*="prc-slg"]',
              '[class*="product-price"]',
              '[class*="money-amount__main"]',
              '[class*="price-current"]',
              '[class*="sale-price"]',
              '[class*="discounted-price"]'
            ];
            var visiblePrices = [];
            for (var s = 0; s < priceSelectors.length; s++) {
              var els = document.querySelectorAll(priceSelectors[s]);
              for (var e = 0; e < els.length && visiblePrices.length < 6; e++) {
                var el = els[e];
                if (el.closest('del, s, strike')) continue;
                var val = el.getAttribute('content') || (el.textContent || '').trim();
                if (val && val.length <= 40) visiblePrices.push(val);
              }
            }
            var imgs = [];
            var ogImg = meta['og:image:secure_url'] || meta['og:image'] || meta['twitter:image'] || '';
            if (ogImg) imgs.push(ogImg);
            var imgEls = document.querySelectorAll('img[src], img[data-src]');
            for (var k = 0; k < imgEls.length && imgs.length < 5; k++) {
              var u = imgEls[k].getAttribute('src') || imgEls[k].getAttribute('data-src') || '';
              if (u && u.indexOf('http') === 0 && !/(logo|icon|sprite|badge|flag|pixel)/i.test(u)) {
                imgs.push(u);
              }
            }
            var hasProductSignals = jsonLd.length > 0 || Boolean(trendyolState) || Boolean(meta['product:price:amount'] || meta['og:price:amount']) || visiblePrices.length > 0;
            return JSON.stringify({
              url: href,
              title: title,
              isCaptcha: (hasCaptchaEl || hasCaptchaText) && !hasProductSignals,
              jsonLd: jsonLd,
              meta: meta,
              trendyolState: trendyolState,
              visiblePrices: visiblePrices,
              imgs: imgs,
              textSnippet: bodyText.slice(0, 6000)
            });
          } catch (err) {
            return JSON.stringify({ error: String(err) });
          }
        })();
    """.trimIndent()

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun fetch(context: Context, initialUrl: String): ProductMetadataResult? {
        val safeStartUrl = ProductMetadataParser.upgradeHttpToHttps(initialUrl)
        if (!SecurityGuards.isSafePublicHttpsUrl(safeStartUrl, maxLen = 1500)) return null

        val appCtx = context.applicationContext
        var webView: WebView? = null
        return try {
            withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
                val created = withContext(Dispatchers.Main) {
                    WebView(appCtx).apply {
                        settings.javaScriptEnabled = true
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.setSupportMultipleWindows(false)
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.loadsImagesAutomatically = false
                        settings.blockNetworkImage = true
                        settings.mediaPlaybackRequiresUserGesture = true
                        settings.cacheMode = WebSettings.LOAD_NO_CACHE
                        settings.userAgentString = PriceTrackerService.MOBILE_CHROME_UA
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val target = request?.url?.toString().orEmpty()
                                // Block any non-http(s) or SSRF/private target navigation
                                return !SecurityGuards.isSafePublicHttpOrHttpsUrl(target, maxLen = 1500)
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString().orEmpty()
                                val host = request?.url?.host?.lowercase(Locale.ROOT).orEmpty()
                                if (!SecurityGuards.isSafePublicHttpOrHttpsUrl(reqUrl, maxLen = 2000)) {
                                    return emptyBlockedResponse()
                                }
                                if (BLOCKED_RESOURCE_EXT_RX.containsMatchIn(reqUrl) ||
                                    BLOCKED_TRACKER_HOST_RX.containsMatchIn(host)
                                ) {
                                    return emptyBlockedResponse()
                                }
                                return null
                            }
                        }
                        loadUrl(safeStartUrl)
                    }
                }
                webView = created

                var bestPartial: ProductMetadataResult? = null
                for (attempt in 0 until MAX_POLLS) {
                    delay(if (attempt == 0) 900L else POLL_INTERVAL_MS)
                    val rawJson = evaluateJsOnMain(created, DOM_EXTRACT_JS) ?: continue
                    val snapshot = parseSnapshotJson(rawJson, safeStartUrl) ?: continue

                    // Guardrail: never wait out or bypass a CAPTCHA/anti-bot gate — abort immediately!
                    if (snapshot.botBlocked && snapshot.price == null) {
                        return@withTimeoutOrNull snapshot
                    }
                    if (snapshot.price != null && snapshot.price > 0.0) {
                        return@withTimeoutOrNull snapshot
                    }
                    if (bestPartial == null || (snapshot.title.length > bestPartial.title.length) || snapshot.imageUrls.size > bestPartial.imageUrls.size) {
                        bestPartial = snapshot
                    }
                }
                bestPartial
            }
        } catch (_: Exception) {
            null
        } finally {
            val wv = webView
            if (wv != null) {
                withContext(NonCancellable + Dispatchers.Main) {
                    runCatching {
                        wv.stopLoading()
                        wv.webViewClient = WebViewClient()
                        wv.webChromeClient = null
                        wv.loadUrl("about:blank")
                        wv.clearHistory()
                        wv.removeAllViews()
                        wv.destroy()
                    }
                }
            }
        }
    }

    private fun emptyBlockedResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            204,
            "No Content",
            emptyMap(),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    private suspend fun evaluateJsOnMain(webView: WebView, script: String): String? =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    webView.evaluateJavascript(script) { value ->
                        if (cont.isActive) cont.resume(value)
                    }
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }

    private fun unquoteJsResult(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "null" || trimmed == "undefined") return null
        return if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            runCatching { JSONObject("{\"v\":$trimmed}").getString("v") }.getOrNull()
        } else {
            trimmed
        }
    }

    private fun parseSnapshotJson(rawEvaluated: String, fallbackUrl: String): ProductMetadataResult? {
        val jsonStr = unquoteJsResult(rawEvaluated) ?: return null
        val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null
        if (obj.has("error")) return null

        val resolvedUrl = ProductMetadataParser.upgradeHttpToHttps(obj.optString("url", ""))
            .ifEmpty { fallbackUrl }
        val isCaptcha = obj.optBoolean("isCaptcha", false)
        if (isCaptcha) {
            return ProductMetadataParser.buildSlugOnlyResult(
                inputUrl = fallbackUrl,
                resolvedUrl = resolvedUrl,
                botBlocked = true
            )
        }

        // Synthesize lightweight HTML document from extracted DOM fragments so the exact 1:1 parser runs on it
        val sb = StringBuilder(8192)
        sb.append("<html><head>")
        val docTitle = obj.optString("title", "")
        if (docTitle.isNotBlank()) {
            sb.append("<title>").append(docTitle).append("</title>")
        }
        val metaObj = obj.optJSONObject("meta")
        if (metaObj != null) {
            val keys = metaObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = metaObj.optString(k, "").replace("\"", "&quot;")
                if (v.isNotBlank()) {
                    sb.append("<meta property=\"").append(k).append("\" content=\"").append(v).append("\" />")
                }
            }
        }
        val jsonLdArr: JSONArray? = obj.optJSONArray("jsonLd")
        if (jsonLdArr != null) {
            for (i in 0 until jsonLdArr.length()) {
                val block = jsonLdArr.optString(i, "")
                if (block.isNotBlank()) {
                    sb.append("<script type=\"application/ld+json\">").append(block).append("</script>")
                }
            }
        }
        val trendyolObj = obj.optJSONObject("trendyolState")
        if (trendyolObj != null) {
            sb.append("<script>window.__PRODUCT_DETAIL_APP_INITIAL_STATE__={\"product\":")
                .append(trendyolObj.toString())
                .append("};</script>")
        }
        sb.append("</head><body>")
        val visArr = obj.optJSONArray("visiblePrices")
        if (visArr != null) {
            for (i in 0 until visArr.length()) {
                val p = visArr.optString(i, "")
                if (p.isNotBlank()) {
                    sb.append("<span itemprop=\"price\">").append(p).append("</span>\n")
                }
            }
        }
        sb.append(obj.optString("textSnippet", ""))
        sb.append("</body></html>")

        var parsed = ProductMetadataParser.extractMetadataFromHtml(sb.toString(), resolvedUrl)

        val domImgs = mutableListOf<String>()
        val imgArr = obj.optJSONArray("imgs")
        if (imgArr != null) {
            for (i in 0 until imgArr.length()) {
                val resolved = ProductMetadataParser.resolveAbsoluteImageUrl(imgArr.optString(i, ""), resolvedUrl)
                if (resolved.isNotEmpty() && resolved !in domImgs) domImgs.add(resolved)
            }
        }
        if (domImgs.isNotEmpty()) {
            val mergedImgs = (parsed.imageUrls + domImgs).distinct().take(5)
            parsed = parsed.copy(
                imageUrls = mergedImgs,
                source = if (parsed.price != null) "webview" else parsed.source
            )
        } else if (parsed.price != null) {
            parsed = parsed.copy(source = "webview")
        }
        return parsed
    }
}
