package com.dresskit.wardrobe.data

import com.dresskit.wardrobe.model.ClothingCategory
import com.dresskit.wardrobe.model.ClothingSubCategory
import com.dresskit.wardrobe.model.GarmentColor
import java.net.URI
import java.net.URLDecoder
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Pure-Kotlin 1:1 mirror of `docs/js/price-tracker.js` + `docs/js/recommendation-engine.js`.
 * Zero Android framework or `org.json` runtime dependencies so JVM unit tests verify the exact
 * same parsing logic as production Android.
 */
data class NormalizedPrice(
    val value: Double,
    val currency: String,
    val formatted: String
)

data class ProductMetadataResult(
    val inputUrl: String,
    val resolvedUrl: String,
    val title: String,
    val brand: String,
    val price: Double?,
    val currency: String,
    val formattedPrice: String,
    val imageUrls: List<String>,
    val colorHint: GarmentColor?,
    val categoryHint: ClothingCategory?,
    val subCategoryHint: ClothingSubCategory?,
    val source: String,
    val partial: Boolean,
    val botBlocked: Boolean,
    val userMessageTr: String,
    val userMessageEn: String
) {
    fun localizedMessage(isEn: Boolean): String = if (isEn) userMessageEn else userMessageTr
}

object ProductMetadataParser {

    private val SHARE_URL_REGEX = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)
    private val TRAILING_URL_PUNCT_REGEX = Regex("""[.,;)\]>\?!'"»”]+$""")
    private val NON_PRODUCT_PRICE_PHRASE_RX = Regex(
        """(?:taksit|ayl[ıi]k|/ay\b|vade|pe[şs]in fiyat[ıi]na|installment|per\s*month|/mo\b|kargo|teslimat|shipping|delivery|[üu]cretsiz|bedava|kupon|coupon|puan|cashback|kazan[çc]|minimum\s*sepet|alt\s*limit|ve\s*[üu]zeri|indirim\s*kodu|hediye\s*[çc]eki)""",
        RegexOption.IGNORE_CASE
    )
    private val INSTALLMENT_MULT_RX = Regex(
        """\b\d{1,2}\s*[x×]\s*(?:₺|tl|try|\$|€|£)?\s*\d""",
        RegexOption.IGNORE_CASE
    )
    private val PRICE_NUMBER_RX = Regex("""([0-9][0-9.,\s]{0,13}[0-9]|[0-9])""")
    private val BOT_CHALLENGE_RX = Regex(
        """(?:cf-browser-verification|challenges\.cloudflare\.com|cf-turnstile|just a moment\.\.\.|attention required!\s*\|\s*cloudflare|captcha-delivery\.com|datadome|px-captcha|_pxhd|perimeterx|g-recaptcha|h-captcha|verify you are human|robot olmad[ıi][ğg][ıi]n[ıi]z[ıi]|access denied.*reference\s*#|enable javascript and cookies to continue|request unsuccessful\.?\s*incapsula)""",
        RegexOption.IGNORE_CASE
    )
    private val TRENDYOL_HOST_RX = Regex("""(?:trendyol\.com|ty\.gl|tyml\.gl)""", RegexOption.IGNORE_CASE)
    private val TRENDYOL_P_ID_RX = Regex("""-p-(\d{4,15})(?:[/?#]|$)""", RegexOption.IGNORE_CASE)
    private val TRENDYOL_CONTENT_ID_RX = Regex("""[?&]contentId=(\d{4,15})(?:&|$)""", RegexOption.IGNORE_CASE)
    private val INDITEX_HOST_RX = Regex(
        """(?:zara\.com|bershka\.com|pullandbear\.com|stradivarius\.com|massimodutti\.com|oysho\.com)""",
        RegexOption.IGNORE_CASE
    )
    private val JSON_LD_SCRIPT_RX = Regex(
        """<script[^>]*type\s*=\s*["']application/ld\+json[^"']*["'][^>]*>([\s\S]*?)</script>""",
        RegexOption.IGNORE_CASE
    )
    private val META_TAG_RX = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTR_RX = Regex("""([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
    private val TITLE_TAG_RX = Regex("""<title[^>]*>([\s\S]{2,200}?)</title>""", RegexOption.IGNORE_CASE)
    private val STORE_TITLE_SUFFIX_RX = Regex(
        """\s*(?:[|\-–—•·]\s*(?:trendyol(?:\.com)?|hepsiburada(?:\.com)?|zara(?:\s+t[üu]rkiye)?|pull&bear(?:\s+t[üu]rkiye)?|bershka(?:\s+t[üu]rkiye)?|stradivarius(?:\s+t[üu]rkiye)?|mavi(?:\.com)?|lc\s*waikiki|lcw(?:\.com)?|koton(?:\.com)?|defacto(?:\.com\.tr)?|boyner(?:\.com\.tr)?|h&m(?:\s+tr)?|nike(?:\s+tr)?|adidas(?:\s+t[üu]rkiye)?|mango(?:\s+t[üu]rkiye)?|fiyat[ıi],?\s*yorumlar[ıi].*))\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val PRICE_TOKEN_RX = Regex(
        """(?:(?:₺|TL|TRY|\$|€|£)\s*([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)|([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)\s*(?:₺|TL|TRY|\$|€|£))""",
        RegexOption.IGNORE_CASE
    )
    private val META_REFRESH_RX = Regex(
        """<meta[^>]*http-equiv\s*=\s*["']?refresh["']?[^>]*content\s*=\s*["'][^"']*url\s*=\s*([^"';\s>]+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val JS_REDIRECT_RX = Regex(
        """(?:window\.)?location(?:\.href\s*=|\.replace\s*\(\s*|\.assign\s*\(\s*)\s*["'](https?://[^"'<>\s]+)["']""",
        RegexOption.IGNORE_CASE
    )

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "nbsp" to " ", "rsquo" to "'", "lsquo" to "'", "ldquo" to "\"", "rdquo" to "\"",
        "ndash" to "-", "mdash" to "-", "uuml" to "ü", "Uuml" to "Ü", "ouml" to "ö",
        "Ouml" to "Ö", "ccedil" to "ç", "Ccedil" to "Ç", "euro" to "€", "pound" to "£",
        "times" to "×", "trade" to "", "reg" to "", "copy" to ""
    )

    private val DOMAIN_BRAND_MAP = listOf(
        "zara.com" to "Zara",
        "pullandbear.com" to "Pull&Bear",
        "bershka.com" to "Bershka",
        "stradivarius.com" to "Stradivarius",
        "massimodutti.com" to "Massimo Dutti",
        "oysho.com" to "Oysho",
        "mavi.com" to "Mavi",
        "lcw.com" to "LC Waikiki",
        "lcwaikiki.com" to "LC Waikiki",
        "koton.com" to "Koton",
        "defacto.com.tr" to "DeFacto",
        "boyner.com.tr" to "Boyner",
        "hm.com" to "H&M",
        "nike.com" to "Nike",
        "adidas.com" to "Adidas",
        "mango.com" to "Mango",
        "ipekyol.com.tr" to "Ipekyol",
        "ltbjeans.com" to "LTB",
        "colins.com.tr" to "Colin's",
        "beymen.com" to "Beymen",
        "vakko.com" to "Vakko",
        "network.com.tr" to "NetWork",
        "flo.com.tr" to "FLO",
        "superstep.com.tr" to "SuperStep",
        "sneaksup.com" to "Sneaks Up"
    )

    private val SLUG_BRAND_ALIASES = mapOf(
        "pull-bear" to "Pull&Bear",
        "pullandbear" to "Pull&Bear",
        "lc-waikiki" to "LC Waikiki",
        "lcwaikiki" to "LC Waikiki",
        "h-m" to "H&M",
        "hm" to "H&M",
        "massimo-dutti" to "Massimo Dutti",
        "tommy-hilfiger" to "Tommy Hilfiger",
        "calvin-klein" to "Calvin Klein",
        "ralph-lauren" to "Ralph Lauren",
        "the-north-face" to "The North Face",
        "new-balance" to "New Balance",
        "under-armour" to "Under Armour",
        "jack-jones" to "Jack & Jones",
        "marks-spencer" to "Marks & Spencer",
        "us-polo-assn" to "U.S. Polo Assn.",
        "defacto" to "DeFacto"
    )

    private val TR_SLUG_WORD_MAP = mapOf(
        "tisort" to "Tişört", "tshirt" to "Tişört", "gomlek" to "Gömlek",
        "esofman" to "Eşofman", "sort" to "Şort", "sapka" to "Şapka",
        "canta" to "Çanta", "gozluk" to "Gözlük", "hirka" to "Hırka",
        "trenckot" to "Trençkot", "ayakkabi" to "Ayakkabı", "kirmizi" to "Kırmızı",
        "yesil" to "Yeşil", "sari" to "Sarı", "kadin" to "Kadın",
        "erkek" to "Erkek", "buyuk" to "Büyük", "kucuk" to "Küçük",
        "uzun" to "Uzun", "kisa" to "Kısa", "duz" to "Düz",
        "sisme" to "Şişme", "yagmurluk" to "Yağmurluk", "kurk" to "Kürk",
        "yun" to "Yün", "orgu" to "Örgü", "dokuma" to "Dokuma",
        "cizgili" to "Çizgili", "cicekli" to "Çiçekli", "acik" to "Açık",
        "tas" to "Taş", "atki" to "Atkı", "takim" to "Takım",
        "sal" to "Şal", "corap" to "Çorap", "gunluk" to "Günlük"
    )

    private val SUBCAT_KEYWORDS: List<Triple<ClothingSubCategory, ClothingCategory, Regex>> = listOf(
        Triple(ClothingSubCategory.HOODIE, ClothingCategory.TOP, Regex("""(?:hoodie|kap[üu][şs]onlu)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.SWEATSHIRT, ClothingCategory.TOP, Regex("""(?:sweatshirt|sweat\b)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.CARDIGAN, ClothingCategory.TOP, Regex("""(?:h[ıi]rka|cardigan)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.SWEATER, ClothingCategory.TOP, Regex("""(?:kazak|triko|sweater|knit|pullover)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.POLO, ClothingCategory.TOP, Regex("""\bpolo\b""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.SHIRT, ClothingCategory.TOP, Regex("""(?:g[öo]mlek|shirt|blouse|bluz)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.CROP_TOP, ClothingCategory.TOP, Regex("""(?:crop|bustiyer|b[üu]stiyer)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.TANK, ClothingCategory.TOP, Regex("""(?:atlet|tank\s*top|ask[ıi]l[ıi])""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.TSHIRT, ClothingCategory.TOP, Regex("""(?:ti[şs][öo]rt|t-?shirt|\btee\b)""", RegexOption.IGNORE_CASE)),

        Triple(ClothingSubCategory.JEANS, ClothingCategory.BOTTOM, Regex("""(?:jean|kot\s*pantolon|denim\s*pantolon)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.CARGO, ClothingCategory.BOTTOM, Regex("""(?:kargo|cargo)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.SWEATPANTS, ClothingCategory.BOTTOM, Regex("""(?:e[şs]ofman\s*alt|jogger|sweatpant)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.CHINO, ClothingCategory.BOTTOM, Regex("""(?:chino|kuma[şs]\s*pantolon)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.SHORTS, ClothingCategory.BOTTOM, Regex("""(?:[şs]ort|\bshorts?\b|bermuda)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.SKIRT, ClothingCategory.BOTTOM, Regex("""(?:etek|\bskirt\b)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.PANTS, ClothingCategory.BOTTOM, Regex("""(?:pantolon|trouser|pants|tayt|legging)""", RegexOption.IGNORE_CASE)),

        Triple(ClothingSubCategory.TRENCH, ClothingCategory.OUTERWEAR, Regex("""(?:tren[çc]kot|trench)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.BLAZER, ClothingCategory.OUTERWEAR, Regex("""(?:blazer)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.VEST, ClothingCategory.OUTERWEAR, Regex("""(?:yelek|\bvest\b|gilet)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.COAT, ClothingCategory.OUTERWEAR, Regex("""(?:mont|kaban|palto|puffer|parka|\bcoat\b)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.JACKET, ClothingCategory.OUTERWEAR, Regex("""(?:ceket|jacket|bomber|biker|deri\s*ceket)""", RegexOption.IGNORE_CASE)),

        Triple(ClothingSubCategory.SNEAKER, ClothingCategory.SHOES, Regex("""(?:sneaker|spor\s*ayakkab|running\s*shoe|trainer)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.BOOT, ClothingCategory.SHOES, Regex("""(?:\bbot\b|\bboots?\b|[çc]izme|chelsea)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.LOAFER, ClothingCategory.SHOES, Regex("""(?:loafer|makosen|oxford|klasik\s*ayakkab)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.HEELS, ClothingCategory.SHOES, Regex("""(?:topuklu|stiletto|heel)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.SLIPPER, ClothingCategory.SHOES, Regex("""(?:terlik|sandalet|sandal|slide|mule)""", RegexOption.IGNORE_CASE)),

        Triple(ClothingSubCategory.WATCH, ClothingCategory.ACCESSORY, Regex("""(?:\bsaat\b|watch)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.CAP, ClothingCategory.ACCESSORY, Regex("""(?:[şs]apka|bere|\bcap\b|beanie|\bhat\b)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.BAG, ClothingCategory.ACCESSORY, Regex("""(?:[çc]anta|\bbag\b|tote|backpack|s[ıi]rt\s*[çc]antas)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.GLASSES, ClothingCategory.ACCESSORY, Regex("""(?:g[öo]zl[üu]k|sunglass|eyewear)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.BELT, ClothingCategory.ACCESSORY, Regex("""(?:kemer|\bbelt\b)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.SCARF, ClothingCategory.ACCESSORY, Regex("""(?:atk[ıi]|scarf|[şs]al|fular)""", RegexOption.IGNORE_CASE)),

        Triple(ClothingSubCategory.TRACKSUIT, ClothingCategory.SUIT, Regex("""(?:e[şs]ofman\s*tak[ıi]m|tracksuit)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.SUIT_SET, ClothingCategory.SUIT, Regex("""(?:tak[ıi]m\s*elbise|\bsuit\b)""", RegexOption.IGNORE_CASE)),
        Triple(ClothingSubCategory.DRESS, ClothingCategory.SUIT, Regex("""(?:elbise|\bdress\b|tulum|jumpsuit)""", RegexOption.IGNORE_CASE))
    )

    private val COLOR_KEYWORDS: List<Pair<GarmentColor, Regex>> = listOf(
        GarmentColor.BLACK to Regex("""(?:siyah|\bblack\b|noir)""", RegexOption.IGNORE_CASE),
        GarmentColor.WHITE to Regex("""(?:beyaz|\bwhite\b|blanc)""", RegexOption.IGNORE_CASE),
        GarmentColor.ECRU to Regex("""(?:ekru|ecru|krem|cream|off-?white|k[ıi]r[ıi]k\s*beyaz)""", RegexOption.IGNORE_CASE),
        GarmentColor.BEIGE to Regex("""(?:bej|beige|kum|sand)""", RegexOption.IGNORE_CASE),
        GarmentColor.STONE to Regex("""(?:ta[şs]\b|vizon|taupe|stone)""", RegexOption.IGNORE_CASE),
        GarmentColor.CAMEL to Regex("""(?:camel|taba|karamel)""", RegexOption.IGNORE_CASE),
        GarmentColor.BROWN to Regex("""(?:kahverengi|kahve|\bbrown\b|[çc]ikolata)""", RegexOption.IGNORE_CASE),
        GarmentColor.CHARCOAL to Regex("""(?:antrasit|f[üu]me|charcoal|koyu\s*gri)""", RegexOption.IGNORE_CASE),
        GarmentColor.LIGHT_GRAY to Regex("""(?:a[çc][ıi]k\s*gri|light\s*gr[ae]y|melanj)""", RegexOption.IGNORE_CASE),
        GarmentColor.GRAY to Regex("""(?:\bgri\b|\bgr[ae]y\b)""", RegexOption.IGNORE_CASE),
        GarmentColor.NAVY to Regex("""(?:lacivert|\bnavy\b|indigo)""", RegexOption.IGNORE_CASE),
        GarmentColor.SKY to Regex("""(?:a[çc][ıi]k\s*mavi|bebe\s*mavi|sky\s*blue)""", RegexOption.IGNORE_CASE),
        GarmentColor.COBALT to Regex("""(?:saks\s*mavi|cobalt|kobalt)""", RegexOption.IGNORE_CASE),
        GarmentColor.DENIM to Regex("""(?:\bmavi\b|\bblue\b|denim)""", RegexOption.IGNORE_CASE),
        GarmentColor.TURQUOISE to Regex("""(?:turkuaz|turquoise|petrol)""", RegexOption.IGNORE_CASE),
        GarmentColor.OLIVE to Regex("""(?:haki|zeytin|olive|khaki)""", RegexOption.IGNORE_CASE),
        GarmentColor.MINT to Regex("""(?:mint|su\s*ye[şs]ili)""", RegexOption.IGNORE_CASE),
        GarmentColor.SAGE to Regex("""(?:ada[çc]ay[ıi]|sage)""", RegexOption.IGNORE_CASE),
        GarmentColor.GREEN to Regex("""(?:ye[şs]il|\bgreen\b|z[üu]mr[üu]t)""", RegexOption.IGNORE_CASE),
        GarmentColor.BURGUNDY to Regex("""(?:bordo|burgundy|vi[şs]ne|maroon)""", RegexOption.IGNORE_CASE),
        GarmentColor.TERRACOTTA to Regex("""(?:kiremit|terracotta|tar[çc][ıi]n)""", RegexOption.IGNORE_CASE),
        GarmentColor.RED to Regex("""(?:k[ıi]rm[ıi]z[ıi]|\bred\b)""", RegexOption.IGNORE_CASE),
        GarmentColor.BLUSH to Regex("""(?:pudra|blush|som[oa]n)""", RegexOption.IGNORE_CASE),
        GarmentColor.PINK to Regex("""(?:pembe|\bpink\b|fu[şs]ya)""", RegexOption.IGNORE_CASE),
        GarmentColor.PURPLE to Regex("""(?:\bmor\b|lila|purple|lavanta|m[üu]rd[üu]m)""", RegexOption.IGNORE_CASE),
        GarmentColor.MUSTARD to Regex("""(?:hardal|mustard)""", RegexOption.IGNORE_CASE),
        GarmentColor.YELLOW to Regex("""(?:sar[ıi]|\byellow\b)""", RegexOption.IGNORE_CASE),
        GarmentColor.ORANGE to Regex("""(?:turuncu|\borange\b)""", RegexOption.IGNORE_CASE)
    )

    // -----------------------------------------------------------------------
    // 1. URL Extraction, Sanitization & HTML Decoding
    // -----------------------------------------------------------------------

    fun extractProductUrlFromText(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val match = SHARE_URL_REGEX.find(trimmed)
        val candidate = if (match != null) {
            match.value.replace(TRAILING_URL_PUNCT_REGEX, "")
        } else {
            trimmed
        }
        return encodeNonAsciiUrl(candidate)
    }

    fun normalizeProductUrl(raw: String): String = extractProductUrlFromText(raw)

    fun isSafeProductUrl(raw: String): Boolean {
        val clean = extractProductUrlFromText(raw)
        return SecurityGuards.isSafePublicHttpOrHttpsUrl(clean, maxLen = 1500)
    }

    fun upgradeHttpToHttps(rawUrl: String): String {
        val clean = extractProductUrlFromText(rawUrl)
        if (!SecurityGuards.isSafePublicHttpOrHttpsUrl(clean, maxLen = 1500)) return ""
        return if (clean.startsWith("http://", ignoreCase = true)) {
            "https://" + clean.substring(7)
        } else {
            clean
        }
    }

    fun encodeNonAsciiUrl(url: String): String {
        val sb = StringBuilder(url.length)
        var i = 0
        while (i < url.length) {
            val ch = url[i]
            if (ch.code < 0x80) {
                sb.append(ch)
                i++
            } else {
                val cp = url.codePointAt(i)
                val bytes = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8)
                for (b in bytes) {
                    sb.append(String.format(Locale.US, "%%%02X", b.toInt() and 0xFF))
                }
                i += Character.charCount(cp)
            }
        }
        return sb.toString()
    }

    fun resolveAbsoluteImageUrl(rawUrl: String, pageUrl: String = ""): String {
        val raw = decodeHtmlEntities(rawUrl).trim()
        if (raw.isEmpty() ||
            raw.startsWith("data:", ignoreCase = true) ||
            raw.startsWith("javascript:", ignoreCase = true) ||
            raw.startsWith("blob:", ignoreCase = true)
        ) {
            return ""
        }
        var candidate = when {
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("/") -> {
                if (raw.startsWith("/ty", ignoreCase = true) || raw.startsWith("/mnresize/", ignoreCase = true)) {
                    "https://cdn.dsmcdn.com$raw"
                } else if (pageUrl.isNotBlank()) {
                    runCatching { URI(pageUrl).resolve(raw).toString() }.getOrDefault("")
                } else {
                    ""
                }
            }
            !raw.startsWith("http://", ignoreCase = true) && !raw.startsWith("https://", ignoreCase = true) -> {
                if (raw.startsWith("ty", ignoreCase = true) && raw.contains('/')) {
                    "https://cdn.dsmcdn.com/$raw"
                } else if (pageUrl.isNotBlank()) {
                    runCatching { URI(pageUrl).resolve(raw).toString() }.getOrDefault("")
                } else {
                    ""
                }
            }
            else -> raw
        }
        if (candidate.isEmpty()) return ""
        if (candidate.startsWith("http://", ignoreCase = true)) {
            candidate = "https://" + candidate.substring(7)
        }
        candidate = encodeNonAsciiUrl(candidate.replace(Regex("""\s+"""), "%20"))
        return if (SecurityGuards.isSafePublicHttpsUrl(candidate, maxLen = 1500)) candidate else ""
    }

    fun decodeHtmlEntities(input: String): String {
        if (input.isEmpty()) return ""
        var s = input.replace(Regex("""\\u([0-9a-fA-F]{4})""")) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null) code.toChar().toString() else m.value
        }
        s = s.replace(Regex("""&#x([0-9a-fA-F]{1,6});""", RegexOption.IGNORE_CASE)) { m ->
            val cp = m.groupValues[1].toIntOrNull(16) ?: return@replace ""
            if (cp > 0 && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else ""
        }
        s = s.replace(Regex("""&#(\d{1,7});""")) { m ->
            val cp = m.groupValues[1].toIntOrNull(10) ?: return@replace ""
            if (cp > 0 && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else ""
        }
        s = s.replace(Regex("""&([a-zA-Z]+);""")) { m ->
            NAMED_ENTITIES[m.groupValues[1]] ?: m.value
        }
        return s.replace('\u00A0', ' ').replace(Regex("""\s+"""), " ").trim()
    }

    fun extractHtmlRedirectUrl(html: String, currentUrl: String): String? {
        val head = html.take(8000)
        val metaMatch = META_REFRESH_RX.find(head)
        if (metaMatch != null) {
            val target = decodeHtmlEntities(metaMatch.groupValues[1]).trim()
            val resolved = runCatching { URI(currentUrl).resolve(target).toString() }.getOrNull()
            if (resolved != null && resolved != currentUrl && SecurityGuards.isSafePublicHttpOrHttpsUrl(resolved)) {
                return resolved
            }
        }
        val jsMatch = JS_REDIRECT_RX.find(head)
        if (jsMatch != null) {
            val target = decodeHtmlEntities(jsMatch.groupValues[1]).trim()
            if (target != currentUrl && SecurityGuards.isSafePublicHttpOrHttpsUrl(target)) {
                return target
            }
        }
        return null
    }

    // -----------------------------------------------------------------------
    // 2. Turkish & Global Price Normalizer
    // -----------------------------------------------------------------------

    fun detectCurrencyCode(text: String): String {
        if (Regex("""(?:₺|\bTL\b|\bTRY\b)""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "TRY"
        if (Regex("""(?:\$|\bUSD\b)""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "USD"
        if (Regex("""(?:€|\bEUR\b)""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "EUR"
        if (Regex("""(?:£|\bGBP\b)""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "GBP"
        return "TRY"
    }

    fun formatPrice(value: Double, template: String = ""): String {
        if (value.isNaN() || value.isInfinite() || value <= 0.0) return ""
        val symbols = DecimalFormatSymbols(Locale("tr", "TR")).apply {
            groupingSeparator = '.'
            decimalSeparator = ','
        }
        val hasFraction = abs(value - value.toLong()) > 0.005
        val pattern = if (hasFraction) "#,##0.00" else "#,##0"
        val formatted = DecimalFormat(pattern, symbols).format(value)
        return when {
            template.contains("$") || Regex("""\bUSD\b""", RegexOption.IGNORE_CASE).containsMatchIn(template) -> "$$formatted"
            template.contains("€") || Regex("""\bEUR\b""", RegexOption.IGNORE_CASE).containsMatchIn(template) -> "$formatted €"
            template.contains("£") || Regex("""\bGBP\b""", RegexOption.IGNORE_CASE).containsMatchIn(template) -> "£$formatted"
            template.contains("₺") && !Regex("""\bTL\b""", RegexOption.IGNORE_CASE).containsMatchIn(template) -> "$formatted ₺"
            else -> "$formatted TL"
        }
    }

    fun parseNormalizedPrice(
        text: String,
        currencyHint: String = "",
        minValue: Double = 1.0,
        maxValue: Double = 1_000_000.0
    ): NormalizedPrice? {
        val cleaned = text.replace('\u00A0', ' ').replace(Regex("""\s+"""), " ").trim()
        if (cleaned.isEmpty()) return null
        if (NON_PRODUCT_PRICE_PHRASE_RX.containsMatchIn(cleaned) || INSTALLMENT_MULT_RX.containsMatchIn(cleaned)) {
            return null
        }
        val m = PRICE_NUMBER_RX.find(cleaned) ?: return null
        var num = m.groupValues[1].replace(Regex("""\s+"""), "")
        num = when {
            num.contains(',') && num.contains('.') -> {
                if (num.lastIndexOf(',') > num.lastIndexOf('.')) {
                    num.replace(".", "").replace(',', '.')
                } else {
                    num.replace(",", "")
                }
            }
            num.contains(',') -> {
                val parts = num.split(',')
                if (parts.size >= 2 && parts.last().length == 3 && parts.first().length <= 3) {
                    num.replace(",", "")
                } else {
                    num.replace(',', '.')
                }
            }
            num.contains('.') -> {
                val parts = num.split('.')
                if (parts.size >= 2 && parts.last().length == 3 && parts.drop(1).all { it.length == 3 }) {
                    num.replace(".", "")
                } else {
                    num
                }
            }
            else -> num
        }
        val parsed = num.toDoubleOrNull() ?: return null
        if (parsed.isNaN() || parsed < minValue || parsed >= maxValue) return null
        val rounded = (parsed * 100.0).roundToLong() / 100.0
        val currency = detectCurrencyCode("$cleaned $currencyHint")
        val formatted = formatPrice(rounded, if (currency == "TRY") "TL" else currency)
        return NormalizedPrice(rounded, currency, formatted)
    }

    fun parsePrice(text: String): Double? = parseNormalizedPrice(text)?.value

    // -----------------------------------------------------------------------
    // 3. Bot / CAPTCHA Wall Detection
    // -----------------------------------------------------------------------

    fun isBotChallengeHtml(html: String, statusCode: Int = 200): Boolean {
        if (statusCode == 403 || statusCode == 429 || statusCode == 503 || statusCode == 556) return true
        if (html.isEmpty()) return false
        val sample = html.take(60_000)
        if (!BOT_CHALLENGE_RX.containsMatchIn(sample)) return false
        val hasRealProductSignals =
            Regex(""""@type"\s*:\s*"Product"""", RegexOption.IGNORE_CASE).containsMatchIn(sample) ||
                Regex("""property\s*=\s*["'](?:product:price:amount|og:price:amount)["']""", RegexOption.IGNORE_CASE).containsMatchIn(sample) ||
                sample.contains("__PRODUCT_DETAIL_APP_INITIAL_STATE__", ignoreCase = true)
        return !hasRealProductSignals
    }

    // -----------------------------------------------------------------------
    // 4. Lightweight Pure-Kotlin JSON Parser (JVM-test-safe!)
    // -----------------------------------------------------------------------

    private class MiniJsonParser(private val src: String) {
        private var pos = 0

        fun parse(): Any? {
            skipWs()
            if (pos >= src.length) return null
            return parseValue()
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun parseValue(): Any? {
            skipWs()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            pos++ // '{'
            skipWs()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWs()
                if (pos >= src.length || src[pos] != '"') break
                val key = parseString()
                skipWs()
                if (pos >= src.length || src[pos] != ':') break
                pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                    continue
                }
                if (pos < src.length && src[pos] == '}') {
                    pos++
                }
                break
            }
            return map
        }

        private fun parseArray(): List<Any?> {
            val list = ArrayList<Any?>()
            pos++ // '['
            skipWs()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                list.add(parseValue())
                skipWs()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                    continue
                }
                if (pos < src.length && src[pos] == ']') {
                    pos++
                }
                break
            }
            return list
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) break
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
                                if (pos + 4 <= src.length) {
                                    val hex = src.substring(pos, pos + 4).toIntOrNull(16)
                                    if (hex != null) sb.append(hex.toChar())
                                    pos += 4
                                }
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun parseBoolean(): Boolean? {
            return when {
                src.startsWith("true", pos) -> { pos += 4; true }
                src.startsWith("false", pos) -> { pos += 5; false }
                else -> null
            }
        }

        private fun parseNull(): Any? {
            if (src.startsWith("null", pos)) pos += 4
            return null
        }

        private fun parseNumber(): Double? {
            val start = pos
            while (pos < src.length && src[pos] in "0123456789+-eE.") pos++
            if (pos == start) {
                pos++
                return null
            }
            return src.substring(start, pos).toDoubleOrNull()
        }
    }

    private fun parseJson(raw: String): Any? = runCatching { MiniJsonParser(raw.trim()).parse() }.getOrNull()

    // -----------------------------------------------------------------------
    // 5. Internal Layer Result + Trendyol Dedicated Parser
    // -----------------------------------------------------------------------

    private data class LayerExtraction(
        val title: String = "",
        val brand: String = "",
        val colorRaw: String = "",
        val price: Double? = null,
        val currency: String = "TRY",
        val formattedPrice: String = "",
        val imageUrls: List<String> = emptyList(),
        val source: String = "none"
    )

    fun extractTrendyolContentId(urlStr: String): String? {
        if (!TRENDYOL_HOST_RX.containsMatchIn(urlStr)) return null
        TRENDYOL_P_ID_RX.find(urlStr)?.let { return it.groupValues[1] }
        TRENDYOL_CONTENT_ID_RX.find(urlStr)?.let { return it.groupValues[1] }
        return null
    }

    @Suppress("UNCHECKED_CAST")
    private fun readTrendyolPriceObj(node: Any?): Double? {
        val map = node as? Map<String, Any?> ?: return null
        fun pick(v: Any?): Double? = when (v) {
            is Number -> v.toDouble().takeIf { it > 0.0 && it < 1_000_000.0 }
            is String -> parseNormalizedPrice(v)?.value
            is Map<*, *> -> {
                val num = (v["value"] as? Number)?.toDouble()?.takeIf { it > 0.0 && it < 1_000_000.0 }
                num ?: (v["text"] as? String)?.let { parseNormalizedPrice(it)?.value }
            }
            else -> null
        }
        val candidates = listOfNotNull(
            pick(map["discountedPrice"]),
            pick(map["sellingPrice"]),
            pick(map["buyingPrice"]),
            pick(map["originalPrice"])
        )
        return candidates.firstOrNull()?.let { (it * 100.0).roundToLong() / 100.0 }
    }

    @Suppress("UNCHECKED_CAST")
    fun parseTrendyolProductJson(jsonText: String, pageUrl: String = "https://www.trendyol.com/"): ProductMetadataResult? {
        val layer = parseTrendyolJsonLayer(jsonText, pageUrl, "trendyol_api") ?: return null
        return buildResultFromSingleLayer(layer, pageUrl, botBlocked = false)
    }

    /**
     * Safely parses JSON returned by the dedicated Dolabım Cloudflare Worker proxy:
     * `{ "ok": true, "source": "trendyol_api"|"html", "finalUrl": "...", "title": "...",
     *    "brand": "...", "price": 1562.03, "currency": "TRY", "imageUrl": "https://...", "blocked": false }`
     *
     * Enforces SSRF guards on `finalUrl` and `imageUrl`, normalizes price/currency,
     * and runs garment category/color inference + URL-slug fallback.
     */
    @Suppress("UNCHECKED_CAST")
    fun parseWorkerProductJson(jsonText: String, inputUrl: String): ProductMetadataResult? {
        val root = parseJson(jsonText) as? Map<String, Any?> ?: return null
        val ok = (root["ok"] as? Boolean) == true
        val blocked = (root["blocked"] as? Boolean) == true

        val cleanInput = extractProductUrlFromText(inputUrl)
        val upgradedInput = upgradeHttpToHttps(cleanInput).ifEmpty { cleanInput }
        val rawFinalUrl = (root["finalUrl"] as? String)?.trim().orEmpty()
        val resolvedUrl = if (rawFinalUrl.isNotEmpty()) {
            upgradeHttpToHttps(rawFinalUrl).ifEmpty { upgradedInput }
        } else {
            upgradedInput
        }

        val currency = detectCurrencyCode((root["currency"] as? String) ?: "TRY")
        val priceVal: Double? = when (val rawPrice = root["price"]) {
            is Number -> {
                val d = rawPrice.toDouble()
                if (!d.isNaN() && !d.isInfinite() && d > 0.0 && d < 1_000_000.0) {
                    (d * 100.0).roundToLong() / 100.0
                } else {
                    null
                }
            }
            is String -> parseNormalizedPrice(rawPrice, currencyHint = currency)?.value
            else -> null
        }

        val rawTitle = if (blocked) "" else cleanStoreTitle((root["title"] as? String) ?: "")
        val rawBrand = if (blocked) "" else decodeHtmlEntities((root["brand"] as? String) ?: "")

        val imageUrls = mutableListOf<String>()
        if (!blocked) {
            val rawSingle = (root["imageUrl"] as? String)?.trim().orEmpty()
            if (rawSingle.isNotEmpty()) {
                val resolvedImg = resolveAbsoluteImageUrl(rawSingle, resolvedUrl)
                if (resolvedImg.isNotEmpty()) imageUrls.add(resolvedImg)
            }
            val rawList = root["imageUrls"] as? List<*>
            if (rawList != null) {
                for (item in rawList) {
                    val s = (item as? String)?.trim().orEmpty()
                    if (s.isNotEmpty()) {
                        val resolvedImg = resolveAbsoluteImageUrl(s, resolvedUrl)
                        if (resolvedImg.isNotEmpty() && resolvedImg !in imageUrls && imageUrls.size < 5) {
                            imageUrls.add(resolvedImg)
                        }
                    }
                }
            }
        }

        // If worker returned ok=false with no usable data and not blocked, return null so fallback runs cleanly
        if (!ok && !blocked && priceVal == null && rawTitle.isEmpty() && rawBrand.isEmpty() && imageUrls.isEmpty()) {
            return null
        }

        val slugFallback = extractMetadataFromUrlSlug(resolvedUrl)
        val title = rawTitle.ifBlank { slugFallback.title }
        val brand = rawBrand.ifBlank { slugFallback.brand }
        val formattedPrice = priceVal?.let {
            formatPrice(it, if (currency == "TRY") "TL" else currency)
        } ?: ""

        val rawSource = ((root["source"] as? String) ?: "").trim().lowercase(Locale.ROOT)
        val source = when {
            priceVal != null -> if (rawSource.isNotEmpty()) "worker_$rawSource" else "worker"
            rawTitle.isNotEmpty() || rawBrand.isNotEmpty() -> if (rawSource.isNotEmpty()) "worker_$rawSource" else "worker"
            title.isNotEmpty() || brand.isNotEmpty() -> "url_slug"
            else -> "none"
        }

        val (cat, sub, col) = inferGarmentHints("$brand $title $resolvedUrl")
        val effectiveBlocked = priceVal == null && blocked
        return ProductMetadataResult(
            inputUrl = cleanInput,
            resolvedUrl = resolvedUrl,
            title = title,
            brand = brand,
            price = priceVal,
            currency = currency,
            formattedPrice = formattedPrice,
            imageUrls = imageUrls,
            colorHint = col ?: slugFallback.colorHint,
            categoryHint = cat ?: slugFallback.categoryHint,
            subCategoryHint = sub ?: slugFallback.subCategoryHint,
            source = source,
            partial = priceVal == null,
            botBlocked = effectiveBlocked,
            userMessageTr = buildFriendlyFetchMessage(priceVal, formattedPrice, title, brand, effectiveBlocked, false),
            userMessageEn = buildFriendlyFetchMessage(priceVal, formattedPrice, title, brand, effectiveBlocked, true)
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseTrendyolJsonLayer(jsonText: String, pageUrl: String, source: String): LayerExtraction? {
        val root = parseJson(jsonText) as? Map<String, Any?> ?: return null
        val product = (root["result"] as? Map<String, Any?>)
            ?: (root["product"] as? Map<String, Any?>)
            ?: ((root["data"] as? Map<String, Any?>)?.get("product") as? Map<String, Any?>)
            ?: root

        val title = decodeHtmlEntities((product["name"] as? String) ?: (product["title"] as? String) ?: "")
        val brand = decodeHtmlEntities(
            when (val b = product["brand"]) {
                is String -> b
                is Map<*, *> -> (b["name"] as? String) ?: ""
                else -> ""
            }
        )
        val colorRaw = decodeHtmlEntities((product["color"] as? String) ?: (product["colorName"] as? String) ?: "")
        val merchantListing = product["merchantListing"] as? Map<String, Any?>
        val firstVariant = (product["variants"] as? List<*>)?.firstOrNull() as? Map<String, Any?>
        val priceVal = readTrendyolPriceObj(product["price"])
            ?: readTrendyolPriceObj(merchantListing?.get("price"))
            ?: readTrendyolPriceObj(firstVariant?.get("price"))

        val imageUrls = mutableListOf<String>()
        val rawImages = product["images"] as? List<*> ?: emptyList<Any?>()
        for (item in rawImages) {
            val raw = when (item) {
                is String -> item
                is Map<*, *> -> (item["url"] as? String) ?: (item["src"] as? String) ?: ""
                else -> ""
            }
            val resolved = resolveAbsoluteImageUrl(raw, "https://cdn.dsmcdn.com/")
            if (resolved.isNotEmpty() && resolved !in imageUrls) {
                imageUrls.add(resolved)
                if (imageUrls.size >= 5) break
            }
        }

        if (title.isEmpty() && brand.isEmpty() && priceVal == null && imageUrls.isEmpty()) return null
        return LayerExtraction(
            title = title,
            brand = brand,
            colorRaw = colorRaw,
            price = priceVal,
            currency = "TRY",
            formattedPrice = priceVal?.let { formatPrice(it, "TL") } ?: "",
            imageUrls = imageUrls,
            source = source
        )
    }

    private fun extractBalancedJsonAfter(text: String, markerIndex: Int): String? {
        val start = text.indexOf('{', markerIndex)
        if (start < 0 || start - markerIndex > 40) return null
        var depth = 0
        var inString = false
        var escaped = false
        val limit = minOf(text.length, start + 600_000)
        for (i in start until limit) {
            val ch = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun extractTrendyolFromHtml(html: String, pageUrl: String): LayerExtraction? {
        val markers = listOf(
            "window.__PRODUCT_DETAIL_APP_INITIAL_STATE__",
            """window["__envoy_product-detail__PROPS"]""",
            "window['__envoy_product-detail__PROPS']",
            "window.__envoy_product_detail__PROPS"
        )
        for (marker in markers) {
            val idx = html.indexOf(marker)
            if (idx < 0) continue
            val eqIdx = html.indexOf('=', idx + marker.length)
            if (eqIdx < 0) continue
            val slice = extractBalancedJsonAfter(html, eqIdx + 1)
            if (slice != null) {
                parseTrendyolJsonLayer(slice, pageUrl, "trendyol_html")?.let { return it }
            }
        }

        val isTrendyol = Regex("""(?:trendyol\.com|dsmcdn\.com|__PRODUCT_DETAIL_APP_INITIAL_STATE__|__envoy_product)""", RegexOption.IGNORE_CASE)
            .containsMatchIn("$pageUrl ${html.take(12_000)}")
        if (!isTrendyol) return null

        val priceOrder = listOf(
            Regex(""""discountedPrice"\s*:\s*\{[^}]{0,220}?"value"\s*:\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE),
            Regex(""""sellingPrice"\s*:\s*\{[^}]{0,220}?"value"\s*:\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE),
            Regex(""""buyingPrice"\s*:\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE),
            Regex(""""originalPrice"\s*:\s*\{[^}]{0,220}?"value"\s*:\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)
        )
        var priceVal: Double? = null
        for (rx in priceOrder) {
            val m = rx.find(html)
            if (m != null) {
                val v = m.groupValues[1].toDoubleOrNull()
                if (v != null && v > 0.0 && v < 1_000_000.0) {
                    priceVal = (v * 100.0).roundToLong() / 100.0
                    break
                }
            }
        }
        val imageUrls = Regex("""https://cdn\.dsmcdn\.com/[^\s"'<>\\]+\.(?:jpg|jpeg|webp|png)""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { resolveAbsoluteImageUrl(it.value, pageUrl) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(5)
            .toList()

        if (priceVal == null && imageUrls.isEmpty()) return null
        return LayerExtraction(
            price = priceVal,
            currency = "TRY",
            formattedPrice = priceVal?.let { formatPrice(it, "TL") } ?: "",
            imageUrls = imageUrls,
            source = "trendyol_html"
        )
    }

    // -----------------------------------------------------------------------
    // 6. Structured Multi-Block JSON-LD Parser (1:1 with Web)
    // -----------------------------------------------------------------------

    private data class OfferCandidate(
        val value: Double,
        val currency: String,
        val inStock: Boolean,
        val priority: Int
    )

    private fun extractImagesFromJsonLdField(node: Any?, pageUrl: String, out: MutableList<String>) {
        if (node == null || out.size >= 5) return
        when (node) {
            is String -> {
                val u = resolveAbsoluteImageUrl(node, pageUrl)
                if (u.isNotEmpty() && u !in out) out.add(u)
            }
            is List<*> -> {
                for (item in node) {
                    extractImagesFromJsonLdField(item, pageUrl, out)
                    if (out.size >= 5) break
                }
            }
            is Map<*, *> -> {
                val raw = (node["url"] as? String) ?: (node["contentUrl"] as? String) ?: (node["@id"] as? String) ?: ""
                val u = resolveAbsoluteImageUrl(raw, pageUrl)
                if (u.isNotEmpty() && u !in out) out.add(u)
            }
        }
    }

    private fun extractOfferCandidates(node: Any?, candidates: MutableList<OfferCandidate>) {
        when (node) {
            is List<*> -> node.forEach { extractOfferCandidates(it, candidates) }
            is Map<*, *> -> {
                val typeStr = when (val t = node["@type"]) {
                    is String -> t
                    is List<*> -> t.joinToString(" ") { it.toString() }
                    else -> ""
                }
                if (typeStr.contains("DeliveryChargeSpecification", ignoreCase = true)) return

                val avail = (node["availability"] as? String) ?: ""
                val inStock = avail.isEmpty() ||
                    Regex("""InStock|LimitedAvailability|OnlineOnly|PreOrder""", RegexOption.IGNORE_CASE).containsMatchIn(avail)
                val currency = detectCurrencyCode((node["priceCurrency"] as? String) ?: "TRY")

                fun pushVal(rawVal: Any?, priority: Int) {
                    val num = when (rawVal) {
                        is Number -> rawVal.toDouble().takeIf { it > 0.0 && it < 1_000_000.0 }?.let { (it * 100.0).roundToLong() / 100.0 }
                        is String -> parseNormalizedPrice(rawVal, currencyHint = currency)?.value
                        else -> null
                    }
                    if (num != null && num > 0.0) {
                        candidates.add(OfferCandidate(num, currency, inStock, priority))
                    }
                }

                if (node["lowPrice"] != null) pushVal(node["lowPrice"], 1)
                if (node["price"] != null) pushVal(node["price"], 2)

                val specNode = node["priceSpecification"]
                val specs = when (specNode) {
                    is List<*> -> specNode
                    is Map<*, *> -> listOf(specNode)
                    else -> emptyList()
                }
                for (spec in specs) {
                    val sm = spec as? Map<*, *> ?: continue
                    val st = (sm["@type"] as? String) ?: ""
                    if (st.contains("DeliveryChargeSpecification", ignoreCase = true)) continue
                    val specCurr = detectCurrencyCode((sm["priceCurrency"] as? String) ?: currency)
                    val specRaw = sm["price"] ?: sm["minPrice"]
                    val parsed = when (specRaw) {
                        is Number -> specRaw.toDouble().takeIf { it > 0.0 && it < 1_000_000.0 }?.let { (it * 100.0).roundToLong() / 100.0 }
                        is String -> parseNormalizedPrice(specRaw, currencyHint = specCurr)?.value
                        else -> null
                    }
                    if (parsed != null && parsed > 0.0) {
                        val isSale = ((sm["priceType"] as? String) ?: "").contains("SalePrice", ignoreCase = true)
                        candidates.add(OfferCandidate(parsed, specCurr, inStock, if (isSale) 0 else 2))
                    }
                }

                if (node["offers"] != null) {
                    extractOfferCandidates(node["offers"], candidates)
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun collectJsonLdProducts(node: Any?, products: MutableList<Map<String, Any?>>) {
        when (node) {
            is List<*> -> node.forEach { collectJsonLdProducts(it, products) }
            is Map<*, *> -> {
                val map = node as Map<String, Any?>
                val t = map["@type"]
                val isProduct = when (t) {
                    is String -> t.equals("Product", ignoreCase = true) || t.contains("ProductGroup", ignoreCase = true)
                    is List<*> -> t.any { it.toString().equals("Product", ignoreCase = true) }
                    else -> false
                }
                if (isProduct) products.add(map)
                map["@graph"]?.let { collectJsonLdProducts(it, products) }
                map["mainEntity"]?.let { collectJsonLdProducts(it, products) }
                map["hasVariant"]?.let { collectJsonLdProducts(it, products) }
            }
        }
    }

    private fun extractFromJsonLd(html: String, pageUrl: String): LayerExtraction? {
        val products = mutableListOf<Map<String, Any?>>()
        for (match in JSON_LD_SCRIPT_RX.findAll(html)) {
            val rawBlock = match.groupValues[1].trim()
                .removePrefix("<!--")
                .removeSuffix("-->")
                .trim()
            if (rawBlock.isEmpty()) continue
            val parsed = parseJson(rawBlock) ?: continue
            collectJsonLdProducts(parsed, products)
        }
        if (products.isEmpty()) return null

        var bestTitle = ""
        var bestBrand = ""
        var bestColor = ""
        val imageUrls = mutableListOf<String>()
        val priceCandidates = mutableListOf<OfferCandidate>()

        for (prod in products) {
            if (bestTitle.isEmpty()) {
                (prod["name"] as? String)?.let { bestTitle = decodeHtmlEntities(it) }
            }
            if (bestBrand.isEmpty()) {
                val b = when (val br = prod["brand"]) {
                    is String -> br
                    is Map<*, *> -> (br["name"] as? String) ?: ""
                    else -> ""
                }
                bestBrand = decodeHtmlEntities(b)
            }
            if (bestColor.isEmpty()) {
                (prod["color"] as? String)?.let { bestColor = decodeHtmlEntities(it) }
            }
            extractImagesFromJsonLdField(prod["image"], pageUrl, imageUrls)
            prod["offers"]?.let { extractOfferCandidates(it, priceCandidates) }
        }

        priceCandidates.sortWith(
            compareByDescending<OfferCandidate> { it.inStock }
                .thenBy { it.priority }
                .thenBy { it.value }
        )
        val bestOffer = priceCandidates.firstOrNull()
        if (bestTitle.isEmpty() && bestBrand.isEmpty() && bestOffer == null && imageUrls.isEmpty()) return null
        return LayerExtraction(
            title = bestTitle,
            brand = bestBrand,
            colorRaw = bestColor,
            price = bestOffer?.value,
            currency = bestOffer?.currency ?: "TRY",
            formattedPrice = bestOffer?.let { formatPrice(it.value, if (it.currency == "TRY") "TL" else it.currency) } ?: "",
            imageUrls = imageUrls,
            source = "json_ld"
        )
    }

    // -----------------------------------------------------------------------
    // 7. Meta / OpenGraph / Microdata Parser
    // -----------------------------------------------------------------------

    private fun parseTagAttributes(tag: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (m in ATTR_RX.findAll(tag)) {
            val k = m.groupValues[1].lowercase(Locale.ROOT)
            val v = m.groupValues[2].ifEmpty { m.groupValues[3].ifEmpty { m.groupValues[4] } }
            map[k] = v
        }
        return map
    }

    fun cleanStoreTitle(rawTitle: String): String {
        var t = decodeHtmlEntities(rawTitle)
        t = t.replace(STORE_TITLE_SUFFIX_RX, "").trim()
        t = t.replace(STORE_TITLE_SUFFIX_RX, "").trim()
        return t.take(140)
    }

    private fun extractFromMetaAndMicrodata(html: String, pageUrl: String): LayerExtraction? {
        val metaValues = LinkedHashMap<String, String>()
        for (m in META_TAG_RX.findAll(html)) {
            val attrs = parseTagAttributes(m.value)
            val key = (attrs["property"] ?: attrs["name"] ?: attrs["itemprop"] ?: "").lowercase(Locale.ROOT).trim()
            val content = attrs["content"] ?: ""
            if (key.isNotEmpty() && content.isNotEmpty() && !metaValues.containsKey(key)) {
                metaValues[key] = decodeHtmlEntities(content)
            }
        }

        val currencyHint = metaValues["product:price:currency"]
            ?: metaValues["og:price:currency"]
            ?: metaValues["pricecurrency"]
            ?: ""

        val rawPrice = metaValues["product:sale_price:amount"]
            ?: metaValues["product:price:amount"]
            ?: metaValues["og:price:amount"]
            ?: metaValues["price"]
            ?: ""

        var parsedPrice = if (rawPrice.isNotEmpty()) parseNormalizedPrice(rawPrice, currencyHint = currencyHint) else null

        if (parsedPrice == null) {
            val ip = Regex("""itemprop\s*=\s*["']price["'][^>]*content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)
                ?: Regex("""content\s*=\s*["']([^"']+)["'][^>]*itemprop\s*=\s*["']price["']""", RegexOption.IGNORE_CASE).find(html)
                ?: Regex("""itemprop\s*=\s*["']price["'][^>]*>\s*([^<]{1,40})\s*<""", RegexOption.IGNORE_CASE).find(html)
            if (ip != null) {
                parsedPrice = parseNormalizedPrice(decodeHtmlEntities(ip.groupValues[1]), currencyHint = currencyHint)
            }
        }

        var title = metaValues["og:title"] ?: metaValues["twitter:title"] ?: metaValues["name"] ?: ""
        if (title.isEmpty()) {
            Regex("""itemprop\s*=\s*["']name["'][^>]*>\s*([^<]{2,140})\s*<""", RegexOption.IGNORE_CASE)
                .find(html)?.let { title = decodeHtmlEntities(it.groupValues[1]) }
        }
        if (title.isEmpty()) {
            TITLE_TAG_RX.find(html)?.let { title = decodeHtmlEntities(it.groupValues[1]) }
        }
        title = cleanStoreTitle(title)

        val brand = decodeHtmlEntities(
            metaValues["product:brand"] ?: metaValues["og:brand"] ?: metaValues["brand"] ?: ""
        )

        val imageUrls = mutableListOf<String>()
        for (key in listOf("og:image:secure_url", "og:image", "twitter:image", "twitter:image:src", "image")) {
            val raw = metaValues[key] ?: continue
            val resolved = resolveAbsoluteImageUrl(raw, pageUrl)
            if (resolved.isNotEmpty() && resolved !in imageUrls) imageUrls.add(resolved)
        }

        if (title.isEmpty() && brand.isEmpty() && parsedPrice == null && imageUrls.isEmpty()) return null
        return LayerExtraction(
            title = title,
            brand = brand,
            price = parsedPrice?.value,
            currency = parsedPrice?.currency ?: detectCurrencyCode(currencyHint),
            formattedPrice = parsedPrice?.formatted ?: "",
            imageUrls = imageUrls,
            source = "meta"
        )
    }

    // -----------------------------------------------------------------------
    // 8. Store-Specific & General HTML Fallback Patterns
    // -----------------------------------------------------------------------

    private fun extractStoreSpecificPatterns(html: String, pageUrl: String): LayerExtraction? {
        val isInditex = INDITEX_HOST_RX.containsMatchIn(pageUrl)
        val currencyHint = if (Regex("""(?:/tr/|\.com\.tr|trendyol|hepsiburada|mavi\.com|lcw\.com|lcwaikiki|koton\.com|defacto|boyner)""", RegexOption.IGNORE_CASE).containsMatchIn(pageUrl)) {
            "TRY"
        } else {
            ""
        }

        if (isInditex) {
            val m = Regex(""""(?:discountPrice|salePrice|price)"\s*:\s*([0-9]{4,7})\b""", RegexOption.IGNORE_CASE).find(html)
            if (m != null) {
                val rawInt = m.groupValues[1].toLongOrNull()
                if (rawInt != null) {
                    val value = if (rawInt >= 10_000L) rawInt / 100.0 else rawInt.toDouble()
                    if (value >= 10.0 && value < 500_000.0) {
                        return LayerExtraction(
                            price = value,
                            currency = currencyHint.ifEmpty { "TRY" },
                            formattedPrice = formatPrice(value, "TL"),
                            source = "store_pattern"
                        )
                    }
                }
            }
        }

        val jsonKeyRxes = listOf(
            Regex(""""(?:discountedPrice|discounted_price|salePrice|sale_price|basketPrice|campaignPrice|finalPrice|currentPrice)"\s*:\s*"?([0-9][0-9.,]{0,12})"?""", RegexOption.IGNORE_CASE),
            Regex(""""(?:sellingPrice|unitPrice|formattedPrice|priceAmount|displayPrice|price)"\s*:\s*"?([0-9][0-9.,]{0,12})"?""", RegexOption.IGNORE_CASE)
        )
        for (rx in jsonKeyRxes) {
            val m = rx.find(html) ?: continue
            val parsed = parseNormalizedPrice(m.groupValues[1], currencyHint = currencyHint, minValue = 10.0)
            if (parsed != null) {
                return LayerExtraction(
                    price = parsed.value,
                    currency = parsed.currency,
                    formattedPrice = parsed.formatted,
                    source = "store_pattern"
                )
            }
        }

        val cleaned = html
            .replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<noscript[\s\S]*?</noscript>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<(?:del|s|strike)\b[^>]*>[\s\S]*?</(?:del|s|strike)>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""~~[^~]{1,60}~~"""), " ")
            .replace(Regex("""<[^>]+>"""), "\n")

        data class ScoredPrice(val p: NormalizedPrice, val score: Int)
        val scored = mutableListOf<ScoredPrice>()
        for (rawLine in cleaned.split('\n')) {
            val line = decodeHtmlEntities(rawLine).trim()
            if (line.isEmpty() || line.length > 260) continue
            if (NON_PRODUCT_PRICE_PHRASE_RX.containsMatchIn(line) || INSTALLMENT_MULT_RX.containsMatchIn(line)) continue

            for (tok in PRICE_TOKEN_RX.findAll(line)) {
                val parsed = parseNormalizedPrice(tok.value, currencyHint = currencyHint, minValue = 15.0) ?: continue
                var score = 10
                if (Regex("""(?:indirimli|sepette|g[üu]ncel|sat[ıi][şs]|fiyat|sale|now)""", RegexOption.IGNORE_CASE).containsMatchIn(line)) score += 15
                if (Regex("""(?:eski|liste|normal|original|was)""", RegexOption.IGNORE_CASE).containsMatchIn(line)) score -= 12
                scored.add(ScoredPrice(parsed, score))
            }
        }
        if (scored.isEmpty()) return null
        val best = scored.sortedWith(compareByDescending<ScoredPrice> { it.score }.thenBy { it.p.value }).first().p
        return LayerExtraction(
            price = best.value,
            currency = best.currency,
            formattedPrice = best.formatted,
            source = "store_pattern"
        )
    }

    // -----------------------------------------------------------------------
    // 9. Smart URL-Slug, Brand, Category & Color Inference
    // -----------------------------------------------------------------------

    data class SlugHints(
        val title: String,
        val brand: String,
        val categoryHint: ClothingCategory?,
        val subCategoryHint: ClothingSubCategory?,
        val colorHint: GarmentColor?
    )

    private val TR_LOCALE = Locale("tr", "TR")

    private fun toCleanTitleCase(slug: String): String {
        val words = slug
            .replace(Regex("""[+_]+"""), " ")
            .replace(Regex("""-+"""), " ")
            .trim()
            .split(Regex("""\s+"""))
            .filter { w ->
                w.isNotEmpty() &&
                    !Regex("""^\d{5,}$""").matches(w) &&
                    !Regex("""^(?:p|c\d+p\d+|pm|hbv\w+|tr|en|urun|product|detail)$""", RegexOption.IGNORE_CASE).matches(w)
            }
        return words.joinToString(" ") { w ->
            val lower = w.lowercase(TR_LOCALE)
            TR_SLUG_WORD_MAP[lower] ?: lower.replaceFirstChar { it.titlecase(TR_LOCALE) }
        }.trim()
    }

    fun inferGarmentHints(text: String): Triple<ClothingCategory?, ClothingSubCategory?, GarmentColor?> {
        var cat: ClothingCategory? = null
        var sub: ClothingSubCategory? = null
        for ((s, c, rx) in SUBCAT_KEYWORDS) {
            if (rx.containsMatchIn(text)) {
                sub = s
                cat = c
                break
            }
        }
        var col: GarmentColor? = null
        for ((gc, rx) in COLOR_KEYWORDS) {
            if (rx.containsMatchIn(text)) {
                col = gc
                break
            }
        }
        return Triple(cat, sub, col)
    }

    fun extractMetadataFromUrlSlug(rawUrl: String): SlugHints {
        val cleanUrl = extractProductUrlFromText(rawUrl)
        val uri = runCatching { URI(cleanUrl) }.getOrNull()
            ?: return SlugHints("", "", null, null, null)
        val host = (uri.host ?: "").lowercase(Locale.ROOT).removePrefix("www.")

        var brand = ""
        for ((domain, label) in DOMAIN_BRAND_MAP) {
            if (host == domain || host.endsWith(".$domain")) {
                brand = label
                break
            }
        }

        if (Regex("""^(?:ty\.gl|tyml\.gl|app\.hb\.biz|bit\.ly|t\.co|linktr\.ee)$""", RegexOption.IGNORE_CASE).matches(host)) {
            return SlugHints("", "", null, null, null)
        }

        val segments = (uri.rawPath ?: "")
            .split('/')
            .map { seg -> runCatching { URLDecoder.decode(seg, "UTF-8") }.getOrDefault(seg) }
            .filter { it.isNotBlank() }

        val productSlug = when {
            host.contains("trendyol.com") && segments.size >= 2 -> {
                val brandSeg = segments[0].lowercase(Locale.ROOT)
                if (!Regex("""^(?:sr|butik|magaza|p|urun|kadin|erkek|cocuk)$""", RegexOption.IGNORE_CASE).matches(brandSeg)) {
                    brand = SLUG_BRAND_ALIASES[brandSeg] ?: toCleanTitleCase(brandSeg)
                }
                val rawSlug = segments.firstOrNull { Regex("""-p-\d+""", RegexOption.IGNORE_CASE).containsMatchIn(it) }
                    ?: segments[1]
                rawSlug.replace(Regex("""-p-\d+.*$""", RegexOption.IGNORE_CASE), "")
            }
            host.contains("hepsiburada.com") && segments.isNotEmpty() -> {
                val rawSlug = segments.firstOrNull { Regex("""-pm?-""", RegexOption.IGNORE_CASE).containsMatchIn(it) }
                    ?: segments.last()
                rawSlug.replace(Regex("""-pm?-[a-z0-9]+.*$""", RegexOption.IGNORE_CASE), "")
            }
            else -> {
                segments
                    .filterNot { Regex("""^(?:tr|en|de|fr|es|us|uk|p|pd|dp|product|products|urun|item|shop|kadin|erkek|woman|man|men|women)$""", RegexOption.IGNORE_CASE).matches(it) }
                    .map { seg ->
                        seg.replace(Regex("""\.html?$""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""-c\d+p\d+.*$""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""-p\d{5,}.*$""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""-\d{6,}$"""), "")
                    }
                    .maxByOrNull { it.length }
                    ?: ""
            }
        }

        val title = toCleanTitleCase(productSlug)
        val (cat, sub, col) = inferGarmentHints("$brand $title ${uri.rawPath.orEmpty()}")
        return SlugHints(title, brand, cat, sub, col)
    }

    // -----------------------------------------------------------------------
    // 10. Unified Multi-Layer Entrypoint + Friendly Messages (1:1 with Web)
    // -----------------------------------------------------------------------

    fun buildFriendlyFetchMessage(
        price: Double?,
        formattedPrice: String,
        title: String,
        brand: String,
        botBlocked: Boolean,
        isEn: Boolean
    ): String {
        if (price != null && price > 0.0) {
            return if (isEn) {
                "Product details & price fetched: $formattedPrice"
            } else {
                "Ürün bilgileri ve fiyat çekildi: $formattedPrice"
            }
        }
        val hasPartialTitle = title.isNotBlank() || brand.isNotBlank()
        if (botBlocked && hasPartialTitle) {
            return if (isEn) {
                "Price could not be auto-fetched due to store protection; product link and title were filled in, so you can enter the price manually."
            } else {
                "Site bot koruması nedeniyle fiyat otomatik alınamadı; ürün linki ve adı dolduruldu, fiyatı elle girebilirsin."
            }
        }
        if (hasPartialTitle) {
            return if (isEn) {
                "Price could not be auto-read; product link and title were filled in, so you can enter the price manually."
            } else {
                "Fiyat otomatik okunamadı; ürün linki ve adı dolduruldu, fiyatı elle girebilirsin."
            }
        }
        return if (isEn) {
            "Could not auto-fetch details due to store protection; product link was saved, so you can enter title and price manually."
        } else {
            "Site koruması nedeniyle bilgiler otomatik alınamadı; ürün linki kaydedildi, ad ve fiyatı elle girebilirsin."
        }
    }

    private fun buildResultFromSingleLayer(
        layer: LayerExtraction,
        pageUrl: String,
        botBlocked: Boolean
    ): ProductMetadataResult {
        val inputUrl = extractProductUrlFromText(pageUrl)
        val resolvedUrl = upgradeHttpToHttps(inputUrl).ifEmpty { inputUrl }
        val slug = extractMetadataFromUrlSlug(resolvedUrl)
        val title = layer.title.ifBlank { slug.title }
        val brand = layer.brand.ifBlank { slug.brand }
        val (cat, sub, col) = inferGarmentHints("$brand $title ${layer.colorRaw} $resolvedUrl")
        val formatted = layer.formattedPrice.ifBlank {
            layer.price?.let { formatPrice(it, if (layer.currency == "TRY") "TL" else layer.currency) } ?: ""
        }
        return ProductMetadataResult(
            inputUrl = inputUrl,
            resolvedUrl = resolvedUrl,
            title = title,
            brand = brand,
            price = layer.price,
            currency = layer.currency,
            formattedPrice = formatted,
            imageUrls = layer.imageUrls,
            colorHint = col ?: slug.colorHint,
            categoryHint = cat ?: slug.categoryHint,
            subCategoryHint = sub ?: slug.subCategoryHint,
            source = layer.source,
            partial = layer.price == null,
            botBlocked = botBlocked,
            userMessageTr = buildFriendlyFetchMessage(layer.price, formatted, title, brand, botBlocked, false),
            userMessageEn = buildFriendlyFetchMessage(layer.price, formatted, title, brand, botBlocked, true)
        )
    }

    fun extractMetadataFromHtml(
        html: String,
        pageUrl: String = "",
        statusCode: Int = 200
    ): ProductMetadataResult {
        val inputUrl = extractProductUrlFromText(pageUrl)
        val resolvedUrl = upgradeHttpToHttps(inputUrl).ifEmpty { inputUrl }
        val slugFallback = extractMetadataFromUrlSlug(resolvedUrl)

        val layers = listOfNotNull(
            extractTrendyolFromHtml(html, resolvedUrl),
            extractFromJsonLd(html, resolvedUrl),
            extractFromMetaAndMicrodata(html, resolvedUrl),
            extractStoreSpecificPatterns(html, resolvedUrl)
        )

        var price: Double? = null
        var currency = "TRY"
        var formattedPrice = ""
        var title = ""
        var brand = ""
        var colorRaw = ""
        var source = "none"
        val imageUrls = mutableListOf<String>()

        for (layer in layers) {
            if (price == null && layer.price != null && layer.price > 0.0) {
                price = layer.price
                currency = layer.currency.ifBlank { "TRY" }
                formattedPrice = layer.formattedPrice.ifBlank { formatPrice(price, if (currency == "TRY") "TL" else currency) }
                source = layer.source
            }
            if (title.isEmpty() && layer.title.isNotEmpty()) title = layer.title
            if (brand.isEmpty() && layer.brand.isNotEmpty()) brand = layer.brand
            if (colorRaw.isEmpty() && layer.colorRaw.isNotEmpty()) colorRaw = layer.colorRaw
            for (img in layer.imageUrls) {
                if (img.isNotEmpty() && img !in imageUrls && imageUrls.size < 5) imageUrls.add(img)
            }
        }

        val botBlocked = price == null && isBotChallengeHtml(html, statusCode)
        if (botBlocked) {
            title = ""
            brand = ""
            imageUrls.clear()
            source = "none"
        }

        if (title.isEmpty() && slugFallback.title.isNotEmpty()) {
            title = slugFallback.title
            if (source == "none") source = "url_slug"
        }
        if (brand.isEmpty() && slugFallback.brand.isNotEmpty()) {
            brand = slugFallback.brand
            if (source == "none") source = "url_slug"
        }

        val (cat, sub, col) = inferGarmentHints("$brand $title $colorRaw $resolvedUrl")
        return ProductMetadataResult(
            inputUrl = inputUrl,
            resolvedUrl = resolvedUrl,
            title = title,
            brand = brand,
            price = price,
            currency = currency,
            formattedPrice = formattedPrice,
            imageUrls = imageUrls,
            colorHint = col ?: slugFallback.colorHint,
            categoryHint = cat ?: slugFallback.categoryHint,
            subCategoryHint = sub ?: slugFallback.subCategoryHint,
            source = source,
            partial = price == null,
            botBlocked = botBlocked,
            userMessageTr = buildFriendlyFetchMessage(price, formattedPrice, title, brand, botBlocked, false),
            userMessageEn = buildFriendlyFetchMessage(price, formattedPrice, title, brand, botBlocked, true)
        )
    }

    fun buildSlugOnlyResult(
        inputUrl: String,
        resolvedUrl: String = inputUrl,
        botBlocked: Boolean = false
    ): ProductMetadataResult {
        val cleanInput = extractProductUrlFromText(inputUrl)
        val cleanResolved = upgradeHttpToHttps(resolvedUrl).ifEmpty { upgradeHttpToHttps(cleanInput).ifEmpty { cleanInput } }
        val slug = extractMetadataFromUrlSlug(cleanResolved)
        val src = if (slug.title.isNotEmpty() || slug.brand.isNotEmpty()) "url_slug" else "none"
        return ProductMetadataResult(
            inputUrl = cleanInput,
            resolvedUrl = cleanResolved,
            title = slug.title,
            brand = slug.brand,
            price = null,
            currency = "TRY",
            formattedPrice = "",
            imageUrls = emptyList(),
            colorHint = slug.colorHint,
            categoryHint = slug.categoryHint,
            subCategoryHint = slug.subCategoryHint,
            source = src,
            partial = true,
            botBlocked = botBlocked,
            userMessageTr = buildFriendlyFetchMessage(null, "", slug.title, slug.brand, botBlocked, false),
            userMessageEn = buildFriendlyFetchMessage(null, "", slug.title, slug.brand, botBlocked, true)
        )
    }

    fun mergeMetadata(primary: ProductMetadataResult, secondary: ProductMetadataResult): ProductMetadataResult {
        val resolvedUrl = primary.resolvedUrl.ifBlank { secondary.resolvedUrl }
        val price = primary.price ?: secondary.price
        val currency = if (primary.price != null) primary.currency else secondary.currency
        val formattedPrice = if (primary.price != null) primary.formattedPrice else secondary.formattedPrice
        val title = primary.title.ifBlank { secondary.title }
        val brand = primary.brand.ifBlank { secondary.brand }
        val imageUrls = (primary.imageUrls + secondary.imageUrls).distinct().take(5)
        val botBlocked = price == null && (primary.botBlocked || secondary.botBlocked)
        val source = when {
            primary.price != null -> primary.source
            secondary.price != null -> secondary.source
            primary.source != "none" -> primary.source
            else -> secondary.source
        }
        val (cat, sub, col) = inferGarmentHints("$brand $title $resolvedUrl")
        return ProductMetadataResult(
            inputUrl = primary.inputUrl.ifBlank { secondary.inputUrl },
            resolvedUrl = resolvedUrl,
            title = title,
            brand = brand,
            price = price,
            currency = currency,
            formattedPrice = formattedPrice,
            imageUrls = imageUrls,
            colorHint = primary.colorHint ?: secondary.colorHint ?: col,
            categoryHint = primary.categoryHint ?: secondary.categoryHint ?: cat,
            subCategoryHint = primary.subCategoryHint ?: secondary.subCategoryHint ?: sub,
            source = source,
            partial = price == null,
            botBlocked = botBlocked,
            userMessageTr = buildFriendlyFetchMessage(price, formattedPrice, title, brand, botBlocked, false),
            userMessageEn = buildFriendlyFetchMessage(price, formattedPrice, title, brand, botBlocked, true)
        )
    }
}
