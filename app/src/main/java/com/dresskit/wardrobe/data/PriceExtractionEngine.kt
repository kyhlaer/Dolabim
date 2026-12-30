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
 * Modular, multi-layer universal e-commerce price & metadata extraction engine (Android).
 * 1:1 mirror of `docs/js/price-extraction-engine.js`.
 *
 * Pure Kotlin (zero Android framework / org.json dependencies) so JVM unit tests run
 * the exact production code path.
 *
 * Extraction priority:
 *  1. URL Normalization (share-text extraction, tracking param stripping, mobile host normalization)
 *  2. Platform-Specific Extractors:
 *     - Shopify (/products/<handle>.js & .json, embedded product JSON, ?variant= matching)
 *     - İkas (__NEXT_DATA__ main product by slug/pageProps: discountPrice, sellPrice, buyPrice, variants)
 *     - Ticimax / IdeaSoft / T-Soft / WooCommerce (productDetailModel VAT-inclusive prices, .price ins/del)
 *     - Trendyol (API JSON, __PRODUCT_DETAIL_APP_INITIAL_STATE__, __envoy_product-detail__PROPS)
 *     - Inditex Group (Zara, Bershka, Pull&Bear, Stradivarius, Massimo Dutti, Oysho; kuruş/cent scaling)
 *     - Shopier (embedded product JSON, main .shopier-store--product-price-current, meta)
 *  3. Universal Structured Data Layer:
 *     - JSON-LD (recursive @graph, arrays, Product/ProductGroup, Offer/AggregateOffer/SalePrice/ListPrice)
 *     - OpenGraph / Microdata / Meta (product:sale_price:amount, product:price:amount, twitter:data1, itemprop="price", data-product-price)
 *     - Smart DOM / Text Fallback (installment/shipping/coupon/related-card exclusion, <del>/<s>/line-through separation)
 *  4. Currency & Number Normalizer (TR, US/EU, kuruş/cent integer formats -> Double + TRY/USD/EUR/GBP)
 */
object PriceExtractionEngine {

    private const val PRICE_EPSILON = 0.5

    // -----------------------------------------------------------------------
    // 1. Regex & Lookup Constants
    // -----------------------------------------------------------------------

    private val SHARE_URL_REGEX = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)
    private val TRAILING_URL_PUNCT_REGEX = Regex("""[.,;)\]>\?!'"»”]+$""")

    private val TRACKING_PARAM_NAMES = setOf(
        "fbclid", "gclid", "srsltid", "yclid", "dclid", "wbraid", "gbraid",
        "mc_cid", "mc_eid", "igshid", "si", "_ga", "_gl", "ref", "ref_src",
        "ttclid", "msclkid", "gad_source", "epik", "fb_action_ids",
        "fb_action_types", "fb_source", "_hsenc", "_hsmi", "spm", "scm",
        "adjust_t", "adjust_campaign", "adjust_adgroup", "adjust_creative"
    )

    private val MOBILE_HOST_REWRITES = mapOf(
        "m.trendyol.com" to "www.trendyol.com",
        "m.zara.com" to "www.zara.com",
        "m.bershka.com" to "www.bershka.com",
        "m.pullandbear.com" to "www.pullandbear.com",
        "m.stradivarius.com" to "www.stradivarius.com",
        "m.massimodutti.com" to "www.massimodutti.com",
        "m.shopier.com" to "www.shopier.com",
        "m.hepsiburada.com" to "www.hepsiburada.com"
    )

    private val SHORTLINK_HOSTS = setOf(
        "ty.gl", "tyml.gl", "app.hb.biz", "bit.ly", "t.co", "linktr.ee",
        "tinyurl.com", "ow.ly", "rb.gy", "cutt.ly", "buff.ly", "goo.gl"
    )

    private val NON_PRODUCT_PRICE_PHRASE_RX = Regex(
        """(?:taksit|ayl[ıi]k|/ay\b|vade|pe[şs]in fiyat[ıi]na|installment|per\s*month|/mo\b|kargo|teslimat|shipping|delivery|[üu]cretsiz|bedava|kupon|coupon|puan|cashback|kazan[çc]|minimum\s*sepet|sepet\s*toplam|cart\s*total|alt\s*limit|ve\s*[üu]zeri|ve\s*[üu]st[üu]|indirim\s*kodu|hediye\s*[çc]eki|kald[ıi]\b)""",
        RegexOption.IGNORE_CASE
    )
    private val INSTALLMENT_MULT_RX = Regex(
        """\b\d{1,2}\s*[x×]\s*(?:₺|tl|try|\$|€|£)?\s*\d""",
        RegexOption.IGNORE_CASE
    )
    private val PRICE_NUMBER_RX = Regex("""([0-9][0-9.,\s]{0,13}[0-9]|[0-9])""")

    private val BOT_CHALLENGE_RX = Regex(
        """(?:cf-browser-verification|challenges\.cloudflare\.com|cf-turnstile|just a moment\.\.\.|attention required!\s*\|\s*cloudflare|captcha-delivery\.com|datadome|px-captcha|_pxhd|perimeterx|h-captcha|verify you are human|verifying your connection|robot olmad[ıi][ğg][ıi]n[ıi]z[ıi]|access denied.*reference\s*#|enable javascript and cookies to continue|request unsuccessful\.?\s*incapsula|bm-verify|sec-if-cpt-container)""",
        RegexOption.IGNORE_CASE
    )
    private val PASSIVE_RECAPTCHA_RX = Regex("""\bg-recaptcha\b""", RegexOption.IGNORE_CASE)

    private val SINGLE_PRODUCT_URL_RX = Regex(
        """(?:/products/[^/?#]+|-c\d+p\d+\.html|-p\d{5,}\.html|-p-\d{4,}(?:[/?#]|$)|[?&]contentId=\d{4,}|-pm?-[a-z0-9]+|/dp/[a-z0-9]{8,}|shopier\.com/(?:s/product/|\d{5,}))""",
        RegexOption.IGNORE_CASE
    )
    private val INDITEX_CATEGORY_URL_RX = Regex(
        """(?:-(?:c|l|n)\d+\.html(?:[?#]|$)|/h-(?:man|woman|kids|teen)\.html(?:[?#]|$))""",
        RegexOption.IGNORE_CASE
    )
    private val GENERIC_CATEGORY_PATH_RX = Regex(
        """/(?:kategori|kategoriler|koleksiyon|koleksiyonlar|collections?|categor(?:y|ies)|catalog|highlight|yeni-gelenler|new-in|tum-urunler|all-products|indirim|sale|kampanya|butik/liste|marka|search|arama)(?:/|$)""",
        RegexOption.IGNORE_CASE
    )

    private val TRENDYOL_HOST_RX = Regex("""(?:trendyol\.com|ty\.gl|tyml\.gl)""", RegexOption.IGNORE_CASE)
    private val TRENDYOL_P_ID_RX = Regex("""-p-(\d{4,15})(?:[/?#]|$)""", RegexOption.IGNORE_CASE)
    private val TRENDYOL_CONTENT_ID_RX = Regex("""[?&]contentId=(\d{4,15})(?:&|$)""", RegexOption.IGNORE_CASE)

    private val INDITEX_HOST_RX = Regex(
        """(?:zara\.com|bershka\.com|pullandbear\.com|stradivarius\.com|massimodutti\.com|oysho\.com)""",
        RegexOption.IGNORE_CASE
    )
    private val SHOPIER_HOST_RX = Regex("""shopier\.com""", RegexOption.IGNORE_CASE)
    private val SHOPIFY_PATH_RX = Regex("""^(.*/products/([^/?#]+))""", RegexOption.IGNORE_CASE)

    private val JSON_LD_SCRIPT_RX = Regex(
        """<script[^>]*type\s*=\s*["']application/ld\+json[^"']*["'][^>]*>([\s\S]*?)</script>""",
        RegexOption.IGNORE_CASE
    )
    private val NEXT_DATA_SCRIPT_RX = Regex(
        """<script[^>]*id\s*=\s*["']__NEXT_DATA__["'][^>]*>([\s\S]*?)</script>""",
        RegexOption.IGNORE_CASE
    )
    private val META_TAG_RX = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTR_RX = Regex("""([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
    private val TITLE_TAG_RX = Regex("""<title[^>]*>([\s\S]{1,220}?)</title>""", RegexOption.IGNORE_CASE)
    private val STORE_TITLE_SUFFIX_RX = Regex(
        """\s*(?:[|\-–—•·]\s*(?:trendyol(?:\.com)?|hepsiburada(?:\.com)?|zara(?:\s+t[üu]rkiye)?|pull&bear(?:\s+t[üu]rkiye)?|bershka(?:\s+t[üu]rkiye)?|stradivarius(?:\s+t[üu]rkiye)?|mavi(?:\.com)?|lc\s*waikiki|lcw(?:\.com)?|koton(?:\.com)?|defacto(?:\.com\.tr)?|boyner(?:\.com\.tr)?|h&m(?:\s+tr)?|nike(?:\s+tr)?|adidas(?:\s+t[üu]rkiye)?|mango(?:\s+t[üu]rkiye)?|flaw\s*wear|thelood|voidtr|slatra|griffyn|shopier|fiyat[ıi],?\s*yorumlar[ıi].*))\s*$""",
        RegexOption.IGNORE_CASE
    )

    private val PRICE_TOKEN_RX = Regex(
        """(?:(?:₺|TL|TRY|\$|€|£)\s*([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)|([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)\s*(?:₺|TL|TRY|\$|€|£))""",
        RegexOption.IGNORE_CASE
    )
    private val GLUED_DISCOUNT_PAIR_RX = Regex(
        """%\s*\d{1,2}\s*(?:₺|TL|TRY|\$|€|£)?\s*([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?)\s*(?:₺|TL|TRY|\$|€|£)\s*([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?)""",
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
        "flawwears.com" to "Flaw Wear",
        "flawwear.com" to "Flaw Wear",
        "flawwear.com.tr" to "Flaw Wear",
        "voidtr.com" to "VOID",
        "thelood.com.tr" to "Thelood",
        "thelood.com" to "Thelood",
        "slatra.com.tr" to "SLATRA",
        "slatra.com" to "SLATRA",
        "griffynofficial.com" to "Griffyn",
        "griffyn.com.tr" to "Griffyn",
        "shopier.com" to "Shopier",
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
        "defacto" to "DeFacto",
        "flaw-wear" to "Flaw Wear",
        "the-lood" to "Thelood"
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
        "sal" to "Şal", "corap" to "Çorap", "gunluk" to "Günlük",
        "kislik" to "Kışlık", "nakisli" to "Nakışlı", "paca" to "Paça"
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
        Triple(ClothingSubCategory.TSHIRT, ClothingCategory.TOP, Regex("""(?:ti[şs][öo]rt|t-?shirt|\btee\b|long\s*sleeve)""", RegexOption.IGNORE_CASE)),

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
        GarmentColor.GREEN to Regex("""(?:ye[şs]il|\bgreen\b|z[üu]mr[üu]t|yosun)""", RegexOption.IGNORE_CASE),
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
    // 2. Layer 1 — URL Normalization & Tracking Param Stripping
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
        return stripTrackingParameters(encodeNonAsciiUrl(candidate))
    }

    fun stripTrackingParameters(url: String): String {
        if (url.isEmpty() || (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true))) {
            return url
        }
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val rawHost = uri.host?.lowercase(Locale.ROOT) ?: return url
        val rewrittenHost = MOBILE_HOST_REWRITES[rawHost] ?: rawHost

        val rawQuery = uri.rawQuery
        val cleanedQuery = if (rawQuery.isNullOrEmpty()) {
            null
        } else {
            val kept = rawQuery.split('&').filter { part ->
                if (part.isEmpty()) return@filter false
                val key = part.substringBefore('=').lowercase(Locale.ROOT)
                if (key.startsWith("utm_") || key in TRACKING_PARAM_NAMES) return@filter false
                true
            }
            if (kept.isEmpty()) null else kept.joinToString("&")
        }

        if (rewrittenHost == rawHost && cleanedQuery == rawQuery) return url

        return runCatching {
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: "https"
            val portPart = if (uri.port > 0 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
            val pathPart = uri.rawPath.orEmpty()
            val queryPart = if (cleanedQuery != null) "?$cleanedQuery" else ""
            val fragPart = if (!uri.rawFragment.isNullOrEmpty()) "#${uri.rawFragment}" else ""
            "$scheme://$rewrittenHost$portPart$pathPart$queryPart$fragPart"
        }.getOrDefault(url)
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

    fun isShortLinkUrl(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase(Locale.ROOT)?.removePrefix("www.") }.getOrNull() ?: return false
        return host in SHORTLINK_HOSTS
    }

    /**
     * Detects category, collection, search, or storefront homepage URLs that do NOT point to a single product.
     * Prevents misreporting category pages (e.g. Bershka `.../yeni-c1010874148.html`, Zara `-l711.html`,
     * `/collections/...`, `/kategori/...`) as "bot blocked".
     */
    fun isCategoryPageUrl(rawUrl: String): Boolean {
        val clean = extractProductUrlFromText(rawUrl)
        if (clean.isEmpty()) return false
        val uri = runCatching { URI(clean) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return false
        if (host in SHORTLINK_HOSTS) return false

        val path = uri.rawPath.orEmpty()
        val pathAndQuery = if (!uri.rawQuery.isNullOrEmpty()) "$path?${uri.rawQuery}" else path

        // Explicit single-product URL signatures always take priority (e.g. /collections/all/products/hoodie or -c0p247654253.html)
        if (SINGLE_PRODUCT_URL_RX.containsMatchIn(pathAndQuery) || SINGLE_PRODUCT_URL_RX.containsMatchIn(clean)) {
            return false
        }

        // Inditex category/section/navigation URLs: -c1010874148.html, -l711.html, -n4364.html, /h-man.html
        if (INDITEX_HOST_RX.containsMatchIn(host) && INDITEX_CATEGORY_URL_RX.containsMatchIn(path)) {
            return true
        }

        // Trendyol search / listing (/sr?q=...)
        if (host.contains("trendyol.com") && Regex("""^/sr(?:/|$)""", RegexOption.IGNORE_CASE).containsMatchIn(path)) {
            return true
        }

        // Generic category / collection / highlight / listing paths
        if (GENERIC_CATEGORY_PATH_RX.containsMatchIn(path)) {
            return true
        }

        // Storefront bare homepage or locale root (e.g. https://www.bershka.com/tr/)
        val trimmedPath = path.trim('/')
        if (trimmedPath.isEmpty() || Regex("""^(?:tr|en|de|fr|es|us|uk)(?:/(?:tr|en|kadin|erkek|woman|man|women|men))?$""", RegexOption.IGNORE_CASE).matches(trimmedPath)) {
            return true
        }

        return false
    }

    fun buildShopifyJsonUrls(rawUrl: String): List<String> {
        val clean = upgradeHttpToHttps(rawUrl)
        if (clean.isEmpty()) return emptyList()
        val uri = runCatching { URI(clean) }.getOrNull() ?: return emptyList()
        val host = uri.host?.lowercase(Locale.ROOT) ?: return emptyList()
        val path = uri.rawPath ?: return emptyList()
        val m = SHOPIFY_PATH_RX.find(path) ?: return emptyList()
        val basePath = m.groupValues[1].trimEnd('/')
        if (basePath.endsWith(".js", ignoreCase = true) || basePath.endsWith(".json", ignoreCase = true)) {
            return listOf(clean)
        }
        return listOf(
            "https://$host$basePath.js",
            "https://$host$basePath.json"
        )
    }

    fun extractQueryParam(urlStr: String, name: String): String? {
        val query = runCatching { URI(urlStr).rawQuery }.getOrNull() ?: return null
        for (part in query.split('&')) {
            val eq = part.indexOf('=')
            val k = (if (eq >= 0) part.substring(0, eq) else part).lowercase(Locale.ROOT)
            if (k == name.lowercase(Locale.ROOT) && eq >= 0) {
                return runCatching { URLDecoder.decode(part.substring(eq + 1), "UTF-8") }.getOrDefault(part.substring(eq + 1))
            }
        }
        return null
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
        // Do NOT follow Akamai bm-verify challenge refreshes as normal redirects
        if (head.contains("bm-verify=", ignoreCase = true)) return null
        val metaMatch = META_REFRESH_RX.find(head)
        if (metaMatch != null) {
            val target = decodeHtmlEntities(metaMatch.groupValues[1]).trim()
            if (target.contains("bm-verify=", ignoreCase = true)) return null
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
    // 3. Layer 4 — Currency & Number Normalization (TR / US / EU / Cents)
    // -----------------------------------------------------------------------

    fun detectCurrencyCode(text: String, urlHint: String = ""): String {
        if (Regex("""(?:₺|\bTL\b|\bTRY\b)""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "TRY"
        if (Regex("""(?:\$|\bUSD\b)""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "USD"
        if (Regex("""(?:€|\bEUR\b)""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "EUR"
        if (Regex("""(?:£|\bGBP\b)""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "GBP"
        if (urlHint.isNotEmpty()) {
            if (Regex("""(?:/tr/|\.com\.tr|\.tr/|trendyol|hepsiburada|flawwear|voidtr|thelood|slatra|griffyn|shopier|mavi\.com|lcw|koton|defacto|boyner)""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(urlHint)
            ) {
                return "TRY"
            }
            if (Regex("""(?:/en-us/|/us/)""", RegexOption.IGNORE_CASE).containsMatchIn(urlHint)) return "USD"
            if (Regex("""(?:/de/|/fr/|/es/|/it/|/eu/)""", RegexOption.IGNORE_CASE).containsMatchIn(urlHint)) return "EUR"
            if (Regex("""(?:/uk/|/gb/|\.co\.uk)""", RegexOption.IGNORE_CASE).containsMatchIn(urlHint)) return "GBP"
        }
        return "TRY"
    }

    fun formatPrice(value: Double, template: String = ""): String {
        if (value.isNaN() || value.isInfinite() || value <= 0.0) return ""
        val symbols = DecimalFormatSymbols(Locale.forLanguageTag("tr-TR")).apply {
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

    fun formatPriceForCurrency(value: Double, currency: String = "TRY"): String {
        val template = when (currency.uppercase(Locale.ROOT)) {
            "USD" -> "USD"
            "EUR" -> "EUR"
            "GBP" -> "GBP"
            else -> "TL"
        }
        return formatPrice(value, template)
    }

    fun normalizeMinorUnitPrice(rawMinor: Long, currency: String = "TRY"): NormalizedPrice? {
        if (rawMinor <= 0L || rawMinor >= 100_000_000L) return null
        val value = (rawMinor.toDouble() / 100.0).let { (it * 100.0).roundToLong() / 100.0 }
        if (value < 1.0 || value >= 1_000_000.0) return null
        val curr = detectCurrencyCode(currency)
        return NormalizedPrice(value, curr, formatPriceForCurrency(value, curr))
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
        val formatted = formatPriceForCurrency(rounded, currency)
        return NormalizedPrice(rounded, currency, formatted)
    }

    fun parsePrice(text: String): Double? = parseNormalizedPrice(text)?.value

    private fun roundPrice(v: Double): Double = (v * 100.0).roundToLong() / 100.0

    private fun validOriginal(current: Double?, original: Double?): Double? {
        if (current == null || original == null) return null
        if (!original.isFinite() || original <= current + PRICE_EPSILON || original >= 1_000_000.0) return null
        // Sanity guard against absurdly wrong compare-at prices (> 15x current)
        if (original > current * 15.0) return null
        return roundPrice(original)
    }

    // -----------------------------------------------------------------------
    // 4. Bot / WAF Challenge Detection (never bypasses CAPTCHAs!)
    // -----------------------------------------------------------------------

    fun isBotChallengeHtml(html: String, statusCode: Int = 200): Boolean {
        if (statusCode == 403 || statusCode == 429 || statusCode == 503 || statusCode == 556) return true
        if (html.isEmpty()) return false
        val sample = html.take(60_000)

        // Check the FULL HTML (not just first 60 KB — Ticimax productDetailModel & JSON-LD often appear past 240 KB!)
        // so valid product pages with passive Cloudflare/reCAPTCHA scripts NEVER false-positive as botBlocked.
        val hasRealProductSignals =
            html.contains("productDetailModel", ignoreCase = true) ||
                html.contains("__NEXT_DATA__", ignoreCase = true) ||
                html.contains("__PRODUCT_DETAIL_APP_INITIAL_STATE__", ignoreCase = true) ||
                html.contains("__envoy_product-detail__PROPS", ignoreCase = true) ||
                html.contains("application/ld+json", ignoreCase = true) && html.contains("\"Product", ignoreCase = true) ||
                html.contains("product:price:amount", ignoreCase = true) ||
                html.contains("og:price:amount", ignoreCase = true) ||
                html.contains("shopier-store--product-price", ignoreCase = true) ||
                html.contains("woocommerce-Price-amount", ignoreCase = true)
        if (hasRealProductSignals) return false

        // Akamai tiny blank challenge shell
        if (html.length < 8_000 && (sample.contains("bm-verify", ignoreCase = true) ||
                Regex("""<title>\s*(?:&nbsp;|\u00A0)?\s*</title>""", RegexOption.IGNORE_CASE).containsMatchIn(sample) &&
                sample.contains("http-equiv=\"refresh\"", ignoreCase = true))
        ) {
            return true
        }
        if (BOT_CHALLENGE_RX.containsMatchIn(sample)) return true
        // Only treat g-recaptcha as a block wall on small interstitial shells (not full store pages with newsletter/login forms)
        if (html.length < 25_000 && PASSIVE_RECAPTCHA_RX.containsMatchIn(sample)) return true
        return false
    }

    // -----------------------------------------------------------------------
    // 5. Pure-Kotlin Resilient JSON Parser (handles control chars safely!)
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

    internal fun parseJson(raw: String): Any? = runCatching { MiniJsonParser(raw.trim()).parse() }.getOrNull()

    internal fun extractBalancedJsonAfter(text: String, markerIndex: Int, maxLen: Int = 900_000): String? {
        val start = text.indexOf('{', markerIndex)
        if (start < 0 || start - markerIndex > 60) return null
        var depth = 0
        var inString = false
        var escaped = false
        val limit = minOf(text.length, start + maxLen)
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

    /** Walks backwards from a known position inside a JSON string to find the enclosing `{ ... }` object. */
    private fun extractEnclosingJsonObject(text: String, insidePos: Int, maxBackScan: Int = 25_000, maxObjLen: Int = 250_000): String? {
        // Walk backwards to find unmatched '{'
        var depth = 0
        var inString = false
        val minStart = maxOf(0, insidePos - maxBackScan)
        var objStart = -1
        var i = insidePos
        while (i >= minStart) {
            val ch = text[i]
            if (ch == '"' && (i == 0 || text[i - 1] != '\\')) {
                inString = !inString
            } else if (!inString) {
                if (ch == '}') {
                    depth++
                } else if (ch == '{') {
                    if (depth == 0) {
                        objStart = i
                        break
                    } else {
                        depth--
                    }
                }
            }
            i--
        }
        if (objStart < 0) return null
        return extractBalancedJsonAfter(text, objStart, maxLen = maxObjLen)
    }

    // -----------------------------------------------------------------------
    // 6. Internal Layer Extraction Model
    // -----------------------------------------------------------------------

    internal data class LayerExtraction(
        val title: String = "",
        val brand: String = "",
        val colorRaw: String = "",
        val price: Double? = null,
        val originalPrice: Double? = null,
        val currency: String = "TRY",
        val formattedPrice: String = "",
        val inStock: Boolean? = null,
        val imageUrls: List<String> = emptyList(),
        val source: String = "none"
    )

    // -----------------------------------------------------------------------
    // 7. Layer 2a — Shopify Extractor (.js / .json & Embedded HTML JSON)
    // -----------------------------------------------------------------------

    @Suppress("UNCHECKED_CAST")
    fun parseShopifyProductJson(jsonText: String, pageUrl: String = ""): ProductMetadataResult? {
        val layer = parseShopifyJsonLayer(jsonText, pageUrl, "shopify_json") ?: return null
        return buildResultFromSingleLayer(layer, pageUrl, botBlocked = false)
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseShopifyJsonLayer(jsonText: String, pageUrl: String, source: String): LayerExtraction? {
        val root = parseJson(jsonText) as? Map<String, Any?> ?: return null
        val isDotJsonWrapped = root["product"] is Map<*, *>
        val product = (root["product"] as? Map<String, Any?>) ?: root

        val variants = (product["variants"] as? List<*>)?.mapNotNull { it as? Map<String, Any?> }.orEmpty()
        val requestedVariantId = extractQueryParam(pageUrl, "variant")

        val chosenVariant = when {
            requestedVariantId != null -> variants.firstOrNull { v ->
                val vid = v["id"]
                when (vid) {
                    is Number -> vid.toLong().toString() == requestedVariantId
                    is String -> vid == requestedVariantId
                    else -> false
                }
            }
            else -> null
        } ?: variants.firstOrNull { (it["available"] as? Boolean) == true }
            ?: variants.firstOrNull()

        val currency = detectCurrencyCode(
            (chosenVariant?.get("price_currency") as? String)
                ?: (product["currency"] as? String)
                ?: "",
            urlHint = pageUrl
        )

        fun readShopifyAmount(raw: Any?): Double? = when (raw) {
            is Number -> {
                val d = raw.toDouble()
                if (!d.isFinite() || d <= 0.0) null
                else {
                    // Shopify numeric prices (.js, ShopifyAnalytics meta.product, embedded product JSON)
                    // are integer minor units (cents/kuruş, e.g. 174900 -> 1749.00).
                    // Shopify .json REST API encodes major-unit decimals as Strings ("1749.00").
                    val asMajor = if (abs(d - d.roundToLong()) < 0.0001 && d >= 100.0) {
                        roundPrice(d / 100.0)
                    } else {
                        roundPrice(d)
                    }
                    asMajor.takeIf { it >= 1.0 && it < 1_000_000.0 }
                }
            }
            is String -> parseNormalizedPrice(raw, currencyHint = currency)?.value
            else -> null
        }

        val currentPrice = readShopifyAmount(chosenVariant?.get("price"))
            ?: readShopifyAmount(product["price"])
            ?: readShopifyAmount(product["price_min"])
        val rawCompare = if (chosenVariant != null) {
            readShopifyAmount(chosenVariant["compare_at_price"])
        } else {
            readShopifyAmount(product["compare_at_price"])
        }
        val originalPrice = validOriginal(currentPrice, rawCompare)

        val title = decodeHtmlEntities((product["title"] as? String) ?: "")
        val brand = decodeHtmlEntities((product["vendor"] as? String) ?: "")
        val inStock = (chosenVariant?.get("available") as? Boolean) ?: (product["available"] as? Boolean)

        val imageUrls = mutableListOf<String>()
        val rawImgs = product["images"] as? List<*> ?: emptyList<Any?>()
        for (item in rawImgs) {
            val raw = when (item) {
                is String -> item
                is Map<*, *> -> (item["src"] as? String) ?: (item["url"] as? String) ?: ""
                else -> ""
            }
            val resolved = resolveAbsoluteImageUrl(raw, pageUrl)
            if (resolved.isNotEmpty() && resolved !in imageUrls && imageUrls.size < 5) imageUrls.add(resolved)
        }
        (product["featured_image"] as? String)?.let {
            val resolved = resolveAbsoluteImageUrl(it, pageUrl)
            if (resolved.isNotEmpty() && resolved !in imageUrls) imageUrls.add(0, resolved)
        }

        if (currentPrice == null && title.isEmpty() && imageUrls.isEmpty()) return null
        return LayerExtraction(
            title = title,
            brand = brand,
            price = currentPrice,
            originalPrice = originalPrice,
            currency = currency,
            formattedPrice = currentPrice?.let { formatPriceForCurrency(it, currency) } ?: "",
            inStock = inStock,
            imageUrls = imageUrls.take(5),
            source = source
        )
    }

    private fun extractShopifyFromHtml(html: String, pageUrl: String): LayerExtraction? {
        val isShopify = html.contains("cdn.shopify.com", ignoreCase = true) ||
            html.contains("/cdn/shop/", ignoreCase = true) ||
            html.contains("myshopify.com", ignoreCase = true) ||
            html.contains("Shopify.shop", ignoreCase = true) ||
            html.contains("\"inventory_management\":\"shopify\"", ignoreCase = true)
        if (!isShopify) return null

        val shopifyCurrency = Regex("""Shopify\.currency\s*=\s*\{[^}]{0,120}?"active"\s*:\s*"([A-Z]{3})"""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1) ?: ""

        // 1. Embedded Shopify product JSON — prefer exact URL product handle first so related cards never hijack!
        val urlHandle = runCatching {
            val p = URI(pageUrl).rawPath.orEmpty()
            SHOPIFY_PATH_RX.find(p)?.groupValues?.get(2)?.let { URLDecoder.decode(it, "UTF-8") }
        }.getOrNull().orEmpty()
        val markers = buildList {
            if (urlHandle.length >= 2) add("\"handle\":\"$urlHandle\"")
            add("\"inventory_management\":\"shopify\"")
            add("\"price_varies\":")
            add("\"compare_at_price_varies\":")
        }
        for (marker in markers) {
            val pos = html.indexOf(marker)
            if (pos < 0) continue
            // Walk outward to find the enclosing product object with "variants" and "title"
            val candidate = extractEnclosingJsonObject(html, pos, maxBackScan = 12_000, maxObjLen = 200_000)
                ?: continue
            val parsed = parseShopifyJsonLayer(candidate, pageUrl, "shopify_embedded")
            if (parsed?.price != null) {
                val curr = shopifyCurrency.ifEmpty { parsed.currency }
                return parsed.copy(
                    currency = curr,
                    formattedPrice = formatPriceForCurrency(parsed.price, curr)
                )
            }
        }

        // 2. Fallback: meta = { "product": { ... } } in ShopifyAnalytics
        val metaIdx = html.indexOf("var meta = {")
        if (metaIdx >= 0) {
            val jsonSlice = extractBalancedJsonAfter(html, metaIdx + 10, maxLen = 80_000)
            if (jsonSlice != null) {
                val parsed = parseShopifyJsonLayer(jsonSlice, pageUrl, "shopify_embedded")
                if (parsed?.price != null) {
                    val curr = shopifyCurrency.ifEmpty { parsed.currency }
                    return parsed.copy(
                        currency = curr,
                        formattedPrice = formatPriceForCurrency(parsed.price, curr)
                    )
                }
            }
        }
        return null
    }

    // -----------------------------------------------------------------------
    // 8. Layer 2b — İkas Extractor (__NEXT_DATA__ main product matching)
    // -----------------------------------------------------------------------

    private fun foldTurkishForMatch(input: String): String {
        if (input.isEmpty()) return ""
        val lower = input.lowercase(Locale.forLanguageTag("tr-TR"))
        val sb = StringBuilder(lower.length)
        for (ch in lower) {
            when (ch) {
                'ç' -> sb.append('c')
                'ğ' -> sb.append('g')
                'ı', 'İ' -> sb.append('i')
                'ö' -> sb.append('o')
                'ş' -> sb.append('s')
                'ü' -> sb.append('u')
                '\u0307' -> Unit // strip combining dot above from Turkish İ lowercase
                else -> sb.append(ch)
            }
        }
        return sb.toString().trim()
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractIkasProductNodePrices(
        product: Map<String, Any?>,
        pageUrl: String
    ): LayerExtraction? {
        val name = decodeHtmlEntities((product["name"] as? String) ?: (product["title"] as? String) ?: "")
        val brand = decodeHtmlEntities(
            when (val b = product["brand"]) {
                is String -> b
                is Map<*, *> -> (b["name"] as? String) ?: ""
                else -> ""
            }
        )
        val variants = (product["variants"] as? List<*>)?.mapNotNull { it as? Map<String, Any?> }.orEmpty()
        val qVid = extractQueryParam(pageUrl, "vid")?.trim()?.takeIf { it.isNotEmpty() }
        val qColor = (extractQueryParam(pageUrl, "renk") ?: extractQueryParam(pageUrl, "color"))
            ?.let { foldTurkishForMatch(it) }?.takeIf { it.isNotEmpty() }
        val qSize = (extractQueryParam(pageUrl, "beden") ?: extractQueryParam(pageUrl, "size"))
            ?.let { foldTurkishForMatch(it) }?.takeIf { it.isNotEmpty() }

        val selectedValIds = (product["selectedVariantValues"] as? List<*>)?.mapNotNull { item ->
            when (item) {
                is String -> item.trim().takeIf { it.isNotEmpty() }
                is Map<*, *> -> (item["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                else -> null
            }
        }?.toSet().orEmpty()

        fun variantMatchesQuery(v: Map<String, Any?>): Int {
            var score = 0
            val vid = (v["id"] as? String)?.trim()
            if (qVid != null && vid != null && vid.equals(qVid, ignoreCase = true)) {
                score += 10
            }
            val rawVals = (v["variantValues"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
            val foldedNames = rawVals.mapNotNull { (it["name"] as? String)?.let { n -> foldTurkishForMatch(n) } }
            val valIds = rawVals.mapNotNull { (it["id"] as? String)?.trim() }.toSet()
            if (qColor != null && foldedNames.any { it == qColor || it.contains(qColor) || qColor.contains(it) }) score += 3
            if (qSize != null && foldedNames.any { it == qSize }) score += 2
            if (score == 0 && selectedValIds.isNotEmpty() && valIds.any { it in selectedValIds }) score += 1
            return score
        }

        fun variantStock(v: Map<String, Any?>): Double {
            val stocks = v["stocks"] as? List<*>
            if (stocks != null) {
                return stocks.sumOf { ((it as? Map<*, *>)?.get("stockCount") as? Number)?.toDouble() ?: 0.0 }
            }
            return (v["stock"] as? Number)?.toDouble() ?: 1.0
        }

        fun readPriceMap(pm: Map<String, Any?>): Pair<Triple<Double, Double?, String>, Boolean>? {
            val curr = detectCurrencyCode(
                (pm["currencyCode"] as? String)
                    ?: (pm["currency"] as? String)
                    ?: (pm["currencySymbol"] as? String)
                    ?: "",
                urlHint = pageUrl
            )
            fun numOrStr(key: String, fmtKey: String? = null): Double? {
                val raw = pm[key]
                val n = when (raw) {
                    is Number -> raw.toDouble().takeIf { it.isFinite() && it > 0.0 && it < 1_000_000.0 }
                    is String -> parseNormalizedPrice(raw, currencyHint = curr)?.value
                    else -> null
                }
                if (n != null) return roundPrice(n)
                if (fmtKey != null) {
                    (pm[fmtKey] as? String)?.let { return parseNormalizedPrice(it, currencyHint = curr)?.value }
                }
                return null
            }

            // NEVER include `buyPrice` — in İkas schema `buyPrice` is merchant wholesale cost (Alış Fiyatı), NOT retail price!
            val campaign = numOrStr("campaignPrice")
            val discount = numOrStr("discountPrice", "formattedDiscountPrice")
            val sell = numOrStr("sellPrice", "formattedSellPrice")

            val active = listOfNotNull(campaign, discount, sell).minOrNull() ?: return null
            val orig = validOriginal(active, sell)
            val isDefaultList = pm["priceListId"] == null || (pm["priceListId"] as? String).isNullOrBlank()
            return Triple(active, orig, curr) to isDefaultList
        }

        data class IkasCandidate(
            val current: Double,
            val original: Double?,
            val currency: String,
            val inStock: Boolean,
            val queryScore: Int,
            val isDefaultPriceList: Boolean,
            val orderIndex: Int
        )

        val candidates = mutableListOf<IkasCandidate>()
        var orderIdx = 0
        for (v in variants) {
            if ((v["deleted"] as? Boolean) == true) continue
            if ((v["isActive"] as? Boolean) == false) continue
            val inStock = variantStock(v) > 0.0 || (v["sellIfOutOfStock"] as? Boolean) == true
            val qScore = variantMatchesQuery(v)
            val priceNodes = mutableListOf<Map<String, Any?>>()
            (v["prices"] as? List<*>)?.forEach { (it as? Map<String, Any?>)?.let { pm -> priceNodes.add(pm) } }
            (v["price"] as? Map<String, Any?>)?.let { priceNodes.add(it) }
            for (pm in priceNodes) {
                val (triple, isDefaultList) = readPriceMap(pm) ?: continue
                val (cur, orig, curr) = triple
                candidates.add(IkasCandidate(cur, orig, curr, inStock, qScore, isDefaultList, orderIdx++))
            }
        }

        // Also check direct product.price / product.selectedVariant.price
        (product["selectedVariant"] as? Map<String, Any?>)?.let { sv ->
            (sv["price"] as? Map<String, Any?>)?.let { pm ->
                readPriceMap(pm)?.let { (triple, isDefaultList) ->
                    val (cur, orig, curr) = triple
                    candidates.add(IkasCandidate(cur, orig, curr, true, 5, isDefaultList, orderIdx++))
                }
            }
        }
        (product["price"] as? Map<String, Any?>)?.let { pm ->
            readPriceMap(pm)?.let { (triple, isDefaultList) ->
                val (cur, orig, curr) = triple
                candidates.add(IkasCandidate(cur, orig, curr, true, 1, isDefaultList, orderIdx++))
            }
        }

        // Preserve default display variant order when match score & stock are tied (NEVER pick an outlier clearance color via min price!)
        val best = candidates.sortedWith(
            compareByDescending<IkasCandidate> { it.queryScore }
                .thenByDescending { it.isDefaultPriceList }
                .thenByDescending { it.inStock }
                .thenBy { it.orderIndex }
        ).firstOrNull() ?: return null

        return LayerExtraction(
            title = name,
            brand = brand,
            price = best.current,
            originalPrice = best.original,
            currency = best.currency,
            formattedPrice = formatPriceForCurrency(best.current, best.currency),
            inStock = best.inStock,
            source = "ikas_next_data"
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractIkasFromHtml(html: String, pageUrl: String): LayerExtraction? {
        val ndMatch = NEXT_DATA_SCRIPT_RX.find(html) ?: return null
        val nextData = ndMatch.groupValues[1]
        if (nextData.length < 40) return null

        val isIkasSignal = nextData.contains("sellPrice", ignoreCase = false) ||
            nextData.contains("discountPrice", ignoreCase = false) ||
            html.contains("myikas.com", ignoreCase = true)
        if (!isIkasSignal) return null

        val urlPath = runCatching { URI(pageUrl).rawPath }.getOrNull().orEmpty()
        val urlSlug = urlPath.trim('/').split('/').lastOrNull()
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            .orEmpty()

        // Strategy 1: Standard İkas main product container `pageSpecificData` (handles large 50-variant payloads cleanly!)
        val psdMarker = "\"pageSpecificData\":{"
        val psdIdx = nextData.indexOf(psdMarker)
        if (psdIdx >= 0) {
            val slice = extractBalancedJsonAfter(nextData, psdIdx + psdMarker.length - 1, maxLen = 1_500_000)
            val prodMap = slice?.let { parseJson(it) as? Map<String, Any?> }
            if (prodMap != null && prodMap.containsKey("variants")) {
                extractIkasProductNodePrices(prodMap, pageUrl)?.let { return it }
            }
        }

        // Strategy 2: Match the exact URL path slug inside __NEXT_DATA__ so we NEVER pick a menu/related item!
        if (urlSlug.length >= 3) {
            val slugRx = Regex(""""slug"\s*:\s*"${Regex.escape(urlSlug)}"""")
            for (slugMatch in slugRx.findAll(nextData)) {
                val slugPos = slugMatch.range.first
                val mIdx = nextData.lastIndexOf('{', slugPos)
                val parentSearchPos = (mIdx - 1).coerceAtLeast(0)
                val prodJson = extractEnclosingJsonObject(nextData, parentSearchPos, maxBackScan = 60_000, maxObjLen = 1_500_000)
                    ?: extractEnclosingJsonObject(nextData, slugPos, maxBackScan = 60_000, maxObjLen = 1_500_000)
                if (prodJson != null && prodJson.contains("\"variants\"")) {
                    val prodMap = parseJson(prodJson) as? Map<String, Any?>
                    if (prodMap != null) {
                        extractIkasProductNodePrices(prodMap, pageUrl)?.let { return it }
                    }
                }
            }
        }

        // Strategy 3: Standard Next.js pageProps.product / productDetail / pageData.product
        if (nextData.length <= 450_000) {
            val root = parseJson(nextData) as? Map<String, Any?>
            val pageProps = (root?.get("props") as? Map<String, Any?>)?.get("pageProps") as? Map<String, Any?>
            val directProduct = (pageProps?.get("pageSpecificData") as? Map<String, Any?>)
                ?: (pageProps?.get("product") as? Map<String, Any?>)
                ?: (pageProps?.get("productDetail") as? Map<String, Any?>)
                ?: ((pageProps?.get("pageData") as? Map<String, Any?>)?.get("product") as? Map<String, Any?>)
            if (directProduct != null) {
                extractIkasProductNodePrices(directProduct, pageUrl)?.let { return it }
            }
        } else {
            for (marker in listOf("\"productDetail\":{", "\"product\":{")) {
                val mIdx = nextData.indexOf(marker)
                if (mIdx >= 0) {
                    val slice = extractBalancedJsonAfter(nextData, mIdx + marker.length - 1, maxLen = 600_000)
                    val prodMap = slice?.let { parseJson(it) as? Map<String, Any?> }
                    if (prodMap != null && prodMap.containsKey("variants")) {
                        extractIkasProductNodePrices(prodMap, pageUrl)?.let { return it }
                    }
                }
            }
        }
        return null
    }

    // -----------------------------------------------------------------------
    // 9. Layer 2c — Ticimax / IdeaSoft / T-Soft / WooCommerce Extractors
    // -----------------------------------------------------------------------

    @Suppress("UNCHECKED_CAST")
    private fun extractTicimaxFromHtml(html: String, pageUrl: String): LayerExtraction? {
        // Primary: var productDetailModel = { ... } (scan all occurrences in case an earlier script references the symbol)
        var searchFrom = 0
        while (searchFrom < html.length) {
            val pdmIdx = html.indexOf("productDetailModel", searchFrom)
            if (pdmIdx < 0) break
            searchFrom = pdmIdx + 18
            val eqIdx = html.indexOf('=', pdmIdx + 18)
            if (eqIdx !in (pdmIdx + 18)..(pdmIdx + 36)) continue
            val slice = extractBalancedJsonAfter(html, eqIdx + 1, maxLen = 600_000) ?: continue
            val root = parseJson(slice) as? Map<String, Any?> ?: continue
            val products = (root["products"] as? List<*>)?.mapNotNull { it as? Map<String, Any?> }.orEmpty()
            val chosen = products.firstOrNull { (it["anaUrun"] as? Boolean) == true && (((it["stokAdedi"] as? Number)?.toDouble() ?: 0.0) > 0.0) }
                ?: products.firstOrNull { ((it["stokAdedi"] as? Number)?.toDouble() ?: 0.0) > 0.0 }
                ?: products.firstOrNull()

            if (chosen != null) {
                val curr = detectCurrencyCode(
                    (chosen["paraBirimiKodu"] as? String)
                        ?: (chosen["paraBirimi"] as? String)
                        ?: "",
                    urlHint = pageUrl
                )

                fun parseField(strKey: String): Double? {
                    val s = chosen[strKey] as? String ?: return null
                    return parseNormalizedPrice(s, currencyHint = curr)?.value
                }

                fun numWithKdv(baseKey: String, kdvKey: String): Double? {
                    val base = (chosen[baseKey] as? Number)?.toDouble() ?: 0.0
                    if (base <= 0.0) return null
                    val kdv = (chosen[kdvKey] as? Number)?.toDouble() ?: 0.0
                    return roundPrice(base + kdv)
                }

                // Ticimax *Str fields are VAT-inclusive retail prices!
                // CRITICAL: On Ticimax (e.g. Slatra), `indirimliFiyati` / `indirimliFiyatiStr` is often populated
                // with an INACTIVE / stale discount value even when `indirimOrani == 0` and `urunSepetFiyatiStr == satisFiyatiStr`!
                // `urunSepetFiyatiStr` (and `urunSepetFiyati + urunSepetFiyatiKDV`) is ALWAYS the authoritative live checkout price.
                val sepetVal = parseField("urunSepetFiyatiStr") ?: numWithKdv("urunSepetFiyati", "urunSepetFiyatiKDV")
                val orjVal = parseField("urunFiyatiOrjinalStr") ?: numWithKdv("urunFiyatiOrjinal", "urunFiyatiOrjinalKDV")
                val satisVal = parseField("satisFiyatiStr") ?: parseField("satisBirimFiyatiStr") ?: numWithKdv("satisFiyati", "satisKDV")
                val indVal = parseField("indirimliFiyatiStr") ?: parseField("indirimliBirimFiyatiStr") ?: numWithKdv("indirimliFiyati", "indirimliKDV")
                val piyasaVal = parseField("piyasaFiyatiStr") ?: numWithKdv("piyasaFiyati", "piyasaFiyatiKDV")

                val hasExplicitIndirimOrani = chosen.containsKey("indirimOrani") && chosen["indirimOrani"] != null
                val indirimOrani = (chosen["indirimOrani"] as? Number)?.toDouble() ?: 0.0

                val currentPrice = when {
                    sepetVal != null && sepetVal > 0.0 -> sepetVal
                    orjVal != null && orjVal > 0.0 -> orjVal
                    indVal != null && indVal > 0.0 && (!hasExplicitIndirimOrani || indirimOrani > 0.0) &&
                        (satisVal == null || indVal <= satisVal) -> indVal
                    satisVal != null && satisVal > 0.0 -> satisVal
                    else -> indVal
                }

                val isDiscountActive = when {
                    hasExplicitIndirimOrani && indirimOrani <= 0.0 -> {
                        (sepetVal != null && satisVal != null && sepetVal < satisVal - PRICE_EPSILON) ||
                            (piyasaVal != null && currentPrice != null && piyasaVal > currentPrice + PRICE_EPSILON)
                    }
                    else -> true
                }
                val listCandidate = if (isDiscountActive && currentPrice != null) {
                    listOfNotNull(satisVal, piyasaVal).filter { it > currentPrice + PRICE_EPSILON }.maxOrNull()
                } else {
                    null
                }
                val originalPrice = validOriginal(currentPrice, listCandidate)

                val title = decodeHtmlEntities(
                    (root["productName"] as? String)
                        ?: (chosen["urunAdi"] as? String)
                        ?: ""
                )
                val imgUrls = mutableListOf<String>()
                for (k in listOf("spotResimBuyukYolu", "spotResimYolu")) {
                    (chosen[k] as? String)?.let {
                        val u = resolveAbsoluteImageUrl(it, pageUrl)
                        if (u.isNotEmpty() && u !in imgUrls) imgUrls.add(u)
                    }
                }
                if (currentPrice != null) {
                    return LayerExtraction(
                        title = title,
                        price = currentPrice,
                        originalPrice = originalPrice,
                        currency = curr,
                        formattedPrice = formatPriceForCurrency(currentPrice, curr),
                        inStock = ((chosen["stokAdedi"] as? Number)?.toDouble() ?: 0.0) > 0.0,
                        imageUrls = imgUrls,
                        source = "ticimax"
                    )
                }
            }
        }

        // Secondary Ticimax / IdeaSoft / T-Soft DOM & inline variable signals
        // Prefer urunSepetFiyatiStr first and NEVER trust indirimliFiyatiStr when indirimOrani is 0!
        val curr = detectCurrencyCode("", urlHint = pageUrl)
        val hasZeroDiscountRatio = Regex(""""indirimOrani"\s*:\s*0(?:\.0+)?\b""", RegexOption.IGNORE_CASE).containsMatchIn(html)
        val sepetStr = Regex(""""urunSepetFiyatiStr"\s*:\s*"([^"]{1,32})"""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.let { parseNormalizedPrice(it, currencyHint = curr)?.value }
        val satStr = Regex(""""(?:satisFiyatiStr|SatisFiyati|satisFiyat)"\s*:\s*"([^"]{1,32})"""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.let { parseNormalizedPrice(it, currencyHint = curr)?.value }
        val indStr = if (!hasZeroDiscountRatio) {
            Regex(""""(?:indirimliFiyatiStr|IndirimliFiyat|indirimliFiyat)"\s*:\s*"([^"]{1,32})"""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)?.let { parseNormalizedPrice(it, currencyHint = curr)?.value }
        } else null
        val prodPriceJs = Regex("""(?:product_price|SatisFiyati)\s*[:=]\s*["']?([0-9][0-9.,]{0,12})["']?""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.let { parseNormalizedPrice(it, currencyHint = curr)?.value }

        val active = when {
            sepetStr != null -> sepetStr
            indStr != null && (satStr == null || indStr < satStr - PRICE_EPSILON) -> indStr
            satStr != null -> satStr
            else -> prodPriceJs
        }
        val orig = if (active != null && !hasZeroDiscountRatio) {
            validOriginal(active, satStr)
        } else if (active != null && sepetStr != null && satStr != null && sepetStr < satStr - PRICE_EPSILON) {
            validOriginal(active, satStr)
        } else {
            null
        }
        if (active != null) {
            return LayerExtraction(
                price = active,
                originalPrice = orig,
                currency = curr,
                formattedPrice = formatPriceForCurrency(active, curr),
                source = "ticimax_ideasoft"
            )
        }
        return null
    }

    private fun extractWooCommerceFromHtml(html: String, pageUrl: String): LayerExtraction? {
        val isWoo = html.contains("woocommerce-Price-amount", ignoreCase = true) ||
            html.contains("woocommerce", ignoreCase = true) && html.contains("class=\"price\"", ignoreCase = true)
        if (!isWoo) return null

        // Strip related / upsell / mini-cart blocks so we only inspect the main product price
        val cleaned = stripNoiseSections(html)
        val currHint = detectCurrencyCode("", urlHint = pageUrl)

        // Match <p class="price"> ... <del>OLD</del> <ins>NEW</ins> </p> using tag backreference so inner </span> never cuts it short
        val priceBlockRx = Regex(
            """<(p|div|span)\b[^>]*class\s*=\s*["'][^"']*\bprice\b[^"']*["'][^>]*>([\s\S]{1,1500}?)</\1>""",
            RegexOption.IGNORE_CASE
        )
        for (block in priceBlockRx.findAll(cleaned)) {
            val inner = block.groupValues[2]
            val insMatch = Regex("""<ins\b[^>]*>([\s\S]{1,400}?)</ins>""", RegexOption.IGNORE_CASE).find(inner)
            val delMatch = Regex("""<del\b[^>]*>([\s\S]{1,400}?)</del>""", RegexOption.IGNORE_CASE).find(inner)
            if (insMatch != null) {
                val insText = decodeHtmlEntities(insMatch.groupValues[1].replace(Regex("""<[^>]+>"""), " "))
                val sale = parseNormalizedPrice(insText, currencyHint = currHint)
                if (sale != null) {
                    val delPrice = delMatch?.let {
                        val delText = decodeHtmlEntities(it.groupValues[1].replace(Regex("""<[^>]+>"""), " "))
                        parseNormalizedPrice(delText, currencyHint = sale.currency)?.value
                    }
                    return LayerExtraction(
                        price = sale.value,
                        originalPrice = validOriginal(sale.value, delPrice),
                        currency = sale.currency,
                        formattedPrice = sale.formatted,
                        source = "woocommerce"
                    )
                }
            }
            val amountMatch = Regex(
                """class\s*=\s*["'][^"']*woocommerce-Price-amount[^"']*["'][^>]*>([\s\S]{1,200}?)</(?:span|bdi)>""",
                RegexOption.IGNORE_CASE
            ).find(inner)
            if (amountMatch != null) {
                val amtText = decodeHtmlEntities(amountMatch.groupValues[1].replace(Regex("""<[^>]+>"""), " "))
                val parsed = parseNormalizedPrice(amtText, currencyHint = currHint)
                if (parsed != null) {
                    return LayerExtraction(
                        price = parsed.value,
                        currency = parsed.currency,
                        formattedPrice = parsed.formatted,
                        source = "woocommerce"
                    )
                }
            }
        }
        return null
    }

    // -----------------------------------------------------------------------
    // 10. Layer 2d — Trendyol Extractor (API JSON + Embedded HTML State)
    // -----------------------------------------------------------------------

    fun extractTrendyolContentId(urlStr: String): String? {
        if (!TRENDYOL_HOST_RX.containsMatchIn(urlStr)) return null
        TRENDYOL_P_ID_RX.find(urlStr)?.let { return it.groupValues[1] }
        TRENDYOL_CONTENT_ID_RX.find(urlStr)?.let { return it.groupValues[1] }
        return null
    }

    @Suppress("UNCHECKED_CAST")
    private fun readTrendyolPricePair(node: Any?): Pair<Double, Double?>? {
        val map = node as? Map<String, Any?> ?: return null
        fun pick(v: Any?): Double? = when (v) {
            is Number -> v.toDouble().takeIf { it > 0.0 && it < 1_000_000.0 }?.let { roundPrice(it) }
            is String -> parseNormalizedPrice(v)?.value
            is Map<*, *> -> {
                val num = (v["value"] as? Number)?.toDouble()?.takeIf { it > 0.0 && it < 1_000_000.0 }?.let { roundPrice(it) }
                num ?: (v["text"] as? String)?.let { parseNormalizedPrice(it)?.value }
            }
            else -> null
        }
        val discounted = pick(map["discountedPrice"])
        val selling = pick(map["sellingPrice"])
        val buying = pick(map["buyingPrice"])
        val original = pick(map["originalPrice"])

        val current = listOfNotNull(discounted, selling, buying, original).firstOrNull() ?: return null
        val refOrig = validOriginal(current, listOfNotNull(original, selling).maxOrNull())
        return current to refOrig
    }

    @Suppress("UNCHECKED_CAST")
    fun parseTrendyolProductJson(jsonText: String, pageUrl: String = "https://www.trendyol.com/"): ProductMetadataResult? {
        val layer = parseTrendyolJsonLayer(jsonText, pageUrl, "trendyol_api") ?: return null
        return buildResultFromSingleLayer(layer, pageUrl, botBlocked = false)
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
        val pair = readTrendyolPricePair(product["price"])
            ?: readTrendyolPricePair(merchantListing?.get("price"))
            ?: readTrendyolPricePair(firstVariant?.get("price"))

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

        if (title.isEmpty() && brand.isEmpty() && pair == null && imageUrls.isEmpty()) return null
        return LayerExtraction(
            title = title,
            brand = brand,
            colorRaw = colorRaw,
            price = pair?.first,
            originalPrice = pair?.second,
            currency = "TRY",
            formattedPrice = pair?.first?.let { formatPriceForCurrency(it, "TRY") } ?: "",
            imageUrls = imageUrls,
            source = source
        )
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

        fun matchVal(rx: Regex): Double? = rx.find(html)?.groupValues?.get(1)?.toDoubleOrNull()
            ?.takeIf { it > 0.0 && it < 1_000_000.0 }?.let { roundPrice(it) }

        val discounted = matchVal(Regex(""""discountedPrice"\s*:\s*\{[^}]{0,220}?"value"\s*:\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE))
        val selling = matchVal(Regex(""""sellingPrice"\s*:\s*\{[^}]{0,220}?"value"\s*:\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE))
        val buying = matchVal(Regex(""""buyingPrice"\s*:\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE))
        val original = matchVal(Regex(""""originalPrice"\s*:\s*\{[^}]{0,220}?"value"\s*:\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE))

        val priceVal = listOfNotNull(discounted, selling, buying, original).firstOrNull()
        val origVal = validOriginal(priceVal, listOfNotNull(original, selling).maxOrNull())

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
            originalPrice = origVal,
            currency = "TRY",
            formattedPrice = priceVal?.let { formatPriceForCurrency(it, "TRY") } ?: "",
            imageUrls = imageUrls,
            source = "trendyol_html"
        )
    }

    // -----------------------------------------------------------------------
    // 11. Layer 2e — Inditex Group Extractor (Zara, Bershka, Pull&Bear, etc.)
    // -----------------------------------------------------------------------

    private fun scaleInditexInt(rawInt: Long): Double? {
        if (rawInt <= 0L || rawInt > 50_000_000L) return null
        // Inditex stores prices in kuruş/cents: e.g. 149000 -> 1490.00 TL, 5995 -> 59.95 EUR
        val scaled = if (rawInt >= 10_000L || (rawInt >= 1_000L && rawInt % 100L == 0L)) {
            roundPrice(rawInt / 100.0)
        } else {
            rawInt.toDouble()
        }
        return scaled.takeIf { it >= 5.0 && it < 500_000.0 }
    }

    @Suppress("UNCHECKED_CAST")
    fun parseInditexProductJson(jsonText: String, pageUrl: String = ""): ProductMetadataResult? {
        val layer = parseInditexJsonLayer(jsonText, pageUrl) ?: return null
        return buildResultFromSingleLayer(layer, pageUrl, botBlocked = false)
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseInditexJsonLayer(jsonText: String, pageUrl: String): LayerExtraction? {
        val root = parseJson(jsonText) as? Map<String, Any?> ?: return null
        val curr = detectCurrencyCode((root["currency"] as? String) ?: "", urlHint = pageUrl)

        val summary = ((root["bundleProductSummaries"] as? List<*>)?.firstOrNull() as? Map<String, Any?>)
            ?: (root["product"] as? Map<String, Any?>)
            ?: root
        val detail = (summary["detail"] as? Map<String, Any?>) ?: (root["detail"] as? Map<String, Any?>)
        val colors = (detail?.get("colors") as? List<*>)?.mapNotNull { it as? Map<String, Any?> }.orEmpty()

        val title = decodeHtmlEntities(
            (summary["name"] as? String)
                ?: (root["name"] as? String)
                ?: ""
        )

        var bestPrice: Double? = null
        var bestOld: Double? = null

        fun readItxPrice(raw: Any?): Double? = when (raw) {
            is Number -> scaleInditexInt(raw.toLong())
            is String -> raw.trim().toLongOrNull()?.let { scaleInditexInt(it) }
                ?: parseNormalizedPrice(raw, currencyHint = curr)?.value
            else -> null
        }

        for (color in colors) {
            val sizes = (color["sizes"] as? List<*>)?.mapNotNull { it as? Map<String, Any?> }.orEmpty()
            for (sz in sizes) {
                val p = readItxPrice(sz["price"]) ?: continue
                val o = readItxPrice(sz["oldPrice"]) ?: readItxPrice(sz["originalPrice"])
                if (bestPrice == null || p < bestPrice!!) {
                    bestPrice = p
                    bestOld = validOriginal(p, o)
                }
            }
        }
        if (bestPrice == null) {
            bestPrice = readItxPrice(summary["price"]) ?: readItxPrice(root["price"])
            bestOld = validOriginal(
                bestPrice,
                readItxPrice(summary["oldPrice"]) ?: readItxPrice(root["oldPrice"])
            )
        }

        if (bestPrice == null && title.isEmpty()) return null
        return LayerExtraction(
            title = title,
            price = bestPrice,
            originalPrice = bestOld,
            currency = curr,
            formattedPrice = bestPrice?.let { formatPriceForCurrency(it, curr) } ?: "",
            source = "inditex_json"
        )
    }

    private fun extractInditexFromHtml(html: String, pageUrl: String): LayerExtraction? {
        if (!INDITEX_HOST_RX.containsMatchIn(pageUrl)) return null
        val curr = detectCurrencyCode("", urlHint = pageUrl)

        // 1. Structured Inditex product payload embedded in page script (bundleProductSummaries / detail.colors)
        val bIdx = html.indexOf("\"bundleProductSummaries\"")
        if (bIdx >= 0) {
            val obj = extractEnclosingJsonObject(html, bIdx, maxBackScan = 8_000, maxObjLen = 300_000)
            if (obj != null) {
                parseInditexJsonLayer(obj, pageUrl)?.let { if (it.price != null) return it }
            }
        }

        // 2. Inditex DOM / embedded integer kuruş/cent price fields
        val saleInt = Regex("""["']?(?:discountPrice|salePrice|price)["']?\s*:\s*["']?([0-9]{4,8})["']?\b""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.toLongOrNull()
        val oldInt = Regex("""["']?(?:oldPrice|originalPrice|previousPrice)["']?\s*:\s*["']?([0-9]{4,8})["']?\b""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.toLongOrNull()

        val current = saleInt?.let { scaleInditexInt(it) } ?: return null
        val orig = validOriginal(current, oldInt?.let { scaleInditexInt(it) })

        return LayerExtraction(
            price = current,
            originalPrice = orig,
            currency = curr,
            formattedPrice = formatPriceForCurrency(current, curr),
            source = "inditex_json"
        )
    }

    // -----------------------------------------------------------------------
    // 12. Layer 2f — Shopier Extractor
    // -----------------------------------------------------------------------

    @Suppress("UNCHECKED_CAST")
    private fun extractShopierFromHtml(html: String, pageUrl: String): LayerExtraction? {
        val isShopier = SHOPIER_HOST_RX.containsMatchIn(pageUrl) ||
            html.contains("shopier-store--product-price", ignoreCase = true)
        if (!isShopier) return null

        val curr = detectCurrencyCode("", urlHint = pageUrl)

        // 1. Embedded Shopier product JSON: "price":{"price_formatted":"790","price_legacy_formatted":"790,00 TL",...}
        val priceObjRx = Regex(
            """"price"\s*:\s*\{[^}]{0,450}?"price_legacy_formatted"\s*:\s*"([^"]{1,32})"[^}]{0,300}?\}""",
            RegexOption.IGNORE_CASE
        )
        val priceObjMatch = priceObjRx.find(html)
        if (priceObjMatch != null) {
            val parsed = parseNormalizedPrice(decodeHtmlEntities(priceObjMatch.groupValues[1]), currencyHint = curr)
            if (parsed != null) {
                val winStart = (priceObjMatch.range.first - 600).coerceAtLeast(0)
                val winEnd = (priceObjMatch.range.last + 600).coerceAtMost(html.length)
                val localWindow = html.substring(winStart, winEnd)
                val oldMatch = Regex(
                    """"(?:old_price|original_price|discount_old_price|before_discount)[^"]*"\s*:\s*"?([0-9][0-9.,]{0,12})"?""",
                    RegexOption.IGNORE_CASE
                ).find(localWindow)
                val oldVal = oldMatch?.groupValues?.get(1)?.let { parseNormalizedPrice(it, currencyHint = parsed.currency)?.value }
                return LayerExtraction(
                    price = parsed.value,
                    originalPrice = validOriginal(parsed.value, oldVal),
                    currency = parsed.currency,
                    formattedPrice = parsed.formatted,
                    source = "shopier"
                )
            }
        }

        // 2. Main product DOM price (strictly excluding .shopier-apps--related-product cards!)
        val mainCurRx = Regex(
            """class\s*=\s*["'][^"']*shopier-store--product-price-current[^"']*["'][^>]*data-price\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        val mainCurMatch = mainCurRx.find(html)
        if (mainCurMatch != null) {
            val parsed = parseNormalizedPrice(decodeHtmlEntities(mainCurMatch.groupValues[1]), currencyHint = curr)
            if (parsed != null) {
                val mainOldMatch = Regex(
                    """class\s*=\s*["'][^"']*shopier-store--product-price-old[^"']*["'][^>]*data-price\s*=\s*["']([^"']+)["']""",
                    RegexOption.IGNORE_CASE
                ).find(html)
                val oldVal = mainOldMatch?.groupValues?.get(1)?.let { parseNormalizedPrice(decodeHtmlEntities(it), currencyHint = parsed.currency)?.value }
                return LayerExtraction(
                    price = parsed.value,
                    originalPrice = validOriginal(parsed.value, oldVal),
                    currency = parsed.currency,
                    formattedPrice = parsed.formatted,
                    source = "shopier"
                )
            }
        }

        return null
    }

    // -----------------------------------------------------------------------
    // 13. Layer 3a — Universal JSON-LD Extractor
    // -----------------------------------------------------------------------

    private data class OfferCandidate(
        val value: Double,
        val currency: String,
        val inStock: Boolean,
        val priority: Int,
        val isListPrice: Boolean = false,
        val queryMatch: Boolean = false,
        val orderIndex: Int = 0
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

    private fun extractOfferCandidates(node: Any?, candidates: MutableList<OfferCandidate>, urlHint: String) {
        val qVid = extractQueryParam(urlHint, "vid") ?: extractQueryParam(urlHint, "variant")
        when (node) {
            is List<*> -> node.forEach { extractOfferCandidates(it, candidates, urlHint) }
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
                val currency = detectCurrencyCode((node["priceCurrency"] as? String) ?: "", urlHint = urlHint)
                val offerUrl = (node["url"] as? String).orEmpty()
                val queryMatch = qVid != null && qVid.isNotEmpty() && offerUrl.contains(qVid, ignoreCase = true)

                fun pushVal(rawVal: Any?, priority: Int, isListPrice: Boolean = false) {
                    val num = when (rawVal) {
                        is Number -> rawVal.toDouble().takeIf { it > 0.0 && it < 1_000_000.0 }?.let { roundPrice(it) }
                        is String -> parseNormalizedPrice(rawVal, currencyHint = currency)?.value
                        else -> null
                    }
                    if (num != null && num > 0.0) {
                        candidates.add(
                            OfferCandidate(
                                value = num,
                                currency = currency,
                                inStock = inStock,
                                priority = priority,
                                isListPrice = isListPrice,
                                queryMatch = queryMatch,
                                orderIndex = candidates.size
                            )
                        )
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
                    val specCurr = detectCurrencyCode((sm["priceCurrency"] as? String) ?: currency, urlHint = urlHint)
                    val specRaw = sm["price"] ?: sm["minPrice"]
                    val parsed = when (specRaw) {
                        is Number -> specRaw.toDouble().takeIf { it > 0.0 && it < 1_000_000.0 }?.let { roundPrice(it) }
                        is String -> parseNormalizedPrice(specRaw, currencyHint = specCurr)?.value
                        else -> null
                    }
                    if (parsed != null && parsed > 0.0) {
                        val pt = (sm["priceType"] as? String) ?: ""
                        val isSale = pt.contains("SalePrice", ignoreCase = true)
                        val isList = pt.contains("ListPrice", ignoreCase = true) ||
                            pt.contains("StrikethroughPrice", ignoreCase = true) ||
                            pt.contains("MSRP", ignoreCase = true)
                        candidates.add(
                            OfferCandidate(
                                value = parsed,
                                currency = specCurr,
                                inStock = inStock,
                                priority = if (isSale) 0 else if (isList) 5 else 2,
                                isListPrice = isList,
                                queryMatch = queryMatch,
                                orderIndex = candidates.size
                            )
                        )
                    }
                }

                if (node["offers"] != null) {
                    extractOfferCandidates(node["offers"], candidates, urlHint)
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
            prod["offers"]?.let { extractOfferCandidates(it, priceCandidates, pageUrl) }
        }

        val activeCandidates = priceCandidates.filterNot { it.isListPrice }.ifEmpty { priceCandidates }
        // Preserve document/default variant order among equal-priority in-stock offers (never pick an outlier clearance color via min price!)
        val bestOffer = activeCandidates.sortedWith(
            compareByDescending<OfferCandidate> { it.queryMatch }
                .thenByDescending { it.inStock }
                .thenBy { it.priority }
                .thenBy { it.orderIndex }
        ).firstOrNull()

        val listPriceCandidate = priceCandidates.filter { it.isListPrice }.maxByOrNull { it.value }?.value
        val origPrice = validOriginal(bestOffer?.value, listPriceCandidate)

        if (bestTitle.isEmpty() && bestBrand.isEmpty() && bestOffer == null && imageUrls.isEmpty()) return null
        return LayerExtraction(
            title = bestTitle,
            brand = bestBrand,
            colorRaw = bestColor,
            price = bestOffer?.value,
            originalPrice = origPrice,
            currency = bestOffer?.currency ?: detectCurrencyCode("", urlHint = pageUrl),
            formattedPrice = bestOffer?.let { formatPriceForCurrency(it.value, it.currency) } ?: "",
            inStock = bestOffer?.inStock,
            imageUrls = imageUrls,
            source = "json_ld"
        )
    }

    // -----------------------------------------------------------------------
    // 14. Layer 3b — OpenGraph / Microdata / Meta Extractor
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
        if (t.isBlank()) return ""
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
            ?: detectCurrencyCode("", urlHint = pageUrl)

        val saleRaw = metaValues["product:sale_price:amount"]
        val regularRaw = metaValues["product:price:amount"]
            ?: metaValues["og:price:amount"]
            ?: metaValues["product:original_price:amount"]
            ?: metaValues["price"]

        // Support twitter:data1 when twitter:label1 indicates price or data1 contains currency
        val twitterData1 = metaValues["twitter:data1"]?.takeIf { d ->
            val lbl = metaValues["twitter:label1"].orEmpty()
            Regex("""(?:price|fiyat)""", RegexOption.IGNORE_CASE).containsMatchIn(lbl) ||
                Regex("""(?:₺|TL|TRY|\$|€|£)""", RegexOption.IGNORE_CASE).containsMatchIn(d)
        }

        val parsedSale = saleRaw?.let { parseNormalizedPrice(it, currencyHint = currencyHint) }
        val parsedRegular = regularRaw?.let { parseNormalizedPrice(it, currencyHint = currencyHint) }
        var parsedPrice = parsedSale ?: parsedRegular ?: twitterData1?.let { parseNormalizedPrice(it, currencyHint = currencyHint) }

        if (parsedPrice == null) {
            val ip = Regex("""itemprop\s*=\s*["']price["'][^>]*content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)
                ?: Regex("""content\s*=\s*["']([^"']+)["'][^>]*itemprop\s*=\s*["']price["']""", RegexOption.IGNORE_CASE).find(html)
                ?: Regex("""itemprop\s*=\s*["']price["'][^>]*>\s*([^<]{1,40})\s*<""", RegexOption.IGNORE_CASE).find(html)
                ?: Regex("""data-product-price\s*=\s*["']([^"']{1,32})["']""", RegexOption.IGNORE_CASE).find(html)
            if (ip != null) {
                parsedPrice = parseNormalizedPrice(decodeHtmlEntities(ip.groupValues[1]), currencyHint = currencyHint)
            }
        }

        val origPrice = if (parsedSale != null && parsedRegular != null) {
            validOriginal(parsedSale.value, parsedRegular.value)
        } else {
            val explicitOrig = (metaValues["product:original_price:amount"] ?: metaValues["product:regular_price:amount"])
                ?.let { parseNormalizedPrice(it, currencyHint = currencyHint)?.value }
            validOriginal(parsedPrice?.value, explicitOrig)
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
            originalPrice = origPrice,
            currency = parsedPrice?.currency ?: detectCurrencyCode(currencyHint, urlHint = pageUrl),
            formattedPrice = parsedPrice?.formatted ?: "",
            imageUrls = imageUrls,
            source = "meta"
        )
    }

    // -----------------------------------------------------------------------
    // 15. Layer 3c — Smart DOM / Text Fallback (Noise & Strikethrough Aware)
    // -----------------------------------------------------------------------

    private fun stripNoiseSections(html: String): String {
        var s = html
            .replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<noscript[\s\S]*?</noscript>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<svg[\s\S]*?</svg>""", RegexOption.IGNORE_CASE), " ")
        // Remove related/similar/upsell/mini-cart blocks when bounded
        s = s.replace(
            Regex(
                """<(?:section|aside|div|ul)\b[^>]*(?:class|id)\s*=\s*["'][^"']*(?:related-product|similar-product|benzer-urun|recommend|upsell|cross-sell|mini-cart|cart-drawer|sepetim)[^"']*["'][^>]*>[\s\S]{0,18000}?</(?:section|aside|div|ul)>""",
                RegexOption.IGNORE_CASE
            ),
            " "
        )
        return s
    }

    private fun extractFromSmartDom(html: String, pageUrl: String): LayerExtraction? {
        val currencyHint = detectCurrencyCode("", urlHint = pageUrl)

        // Do NOT run raw unanchored JSON regexes when İkas __NEXT_DATA__ or Ticimax productDetailModel is present —
        // those contain menu/related-product JSON whose "discountPrice" would hijack the main product!
        val hasStructuredPlatformBlob = html.contains("__NEXT_DATA__", ignoreCase = true) ||
            html.contains("productDetailModel", ignoreCase = true)

        val saleJsonRx = Regex(
            """"(?:discountedPrice|discounted_price|discountPrice|salePrice|sale_price|basketPrice|campaignPrice|finalPrice|currentPrice)"\s*:\s*"?([0-9][0-9.,]{0,12})"?""",
            RegexOption.IGNORE_CASE
        )
        val regularJsonRx = Regex(
            """"(?:originalPrice|original_price|oldPrice|old_price|compareAtPrice|compare_at_price|regularPrice|listPrice|sellingPrice|sellPrice|unitPrice|priceAmount|displayPrice|price)"\s*:\s*"?([0-9][0-9.,]{0,12})"?""",
            RegexOption.IGNORE_CASE
        )
        val saleJson = if (!hasStructuredPlatformBlob) {
            saleJsonRx.find(html)?.groupValues?.get(1)?.let {
                parseNormalizedPrice(it, currencyHint = currencyHint, minValue = 10.0)
            }
        } else null
        val regJson = if (!hasStructuredPlatformBlob) {
            regularJsonRx.find(html)?.groupValues?.get(1)?.let {
                parseNormalizedPrice(it, currencyHint = currencyHint, minValue = 10.0)
            }
        } else null

        val cleanedHtml = stripNoiseSections(html)

        // 1. Collect strikethrough / old-price candidates BEFORE stripping them
        val strikeCandidates = mutableListOf<Double>()
        val strikeBlockRxes = listOf(
            Regex("""<(?:del|s|strike)\b[^>]*>([\s\S]{1,120}?)</(?:del|s|strike)>""", RegexOption.IGNORE_CASE),
            Regex(
                """<(?:span|div|p)\b[^>]*class\s*=\s*["'][^"']*(?:line-through|old-price|oldPrice|compare-at|compare_at|original-price|was-price|price-old|regular-price|strikethrough|eski-fiyat)[^"']*["'][^>]*>([\s\S]{1,120}?)</(?:span|div|p)>""",
                RegexOption.IGNORE_CASE
            ),
            Regex("""~~([^~]{1,60})~~""")
        )
        for (rx in strikeBlockRxes) {
            for (m in rx.findAll(cleanedHtml)) {
                val txt = decodeHtmlEntities(m.groupValues[1].replace(Regex("""<[^>]+>"""), " ")).trim()
                if (txt.isEmpty() || NON_PRODUCT_PRICE_PHRASE_RX.containsMatchIn(txt) || INSTALLMENT_MULT_RX.containsMatchIn(txt)) continue
                for (tok in PRICE_TOKEN_RX.findAll(txt)) {
                    parseNormalizedPrice(tok.value, currencyHint = currencyHint, minValue = 15.0)?.let {
                        strikeCandidates.add(it.value)
                    }
                }
            }
        }

        // 2. Remove strikethrough elements & flatten to visible lines
        val activeOnlyText = cleanedHtml
            .replace(Regex("""<(?:del|s|strike)\b[^>]*>[\s\S]*?</(?:del|s|strike)>""", RegexOption.IGNORE_CASE), " ")
            .replace(
                Regex(
                    """<(?:span|div|p)\b[^>]*class\s*=\s*["'][^"']*(?:line-through|old-price|oldPrice|compare-at|compare_at|original-price|was-price|price-old|strikethrough|eski-fiyat)[^"']*["'][^>]*>[\s\S]{0,160}?</(?:span|div|p)>""",
                    RegexOption.IGNORE_CASE
                ),
                " "
            )
            .replace(Regex("""~~[^~]{1,60}~~"""), " ")
            .replace(Regex("""<[^>]+>"""), "\n")

        data class ScoredPrice(val p: NormalizedPrice, val score: Int, val orderIndex: Int, val pairedOriginal: Double? = null)
        val scored = mutableListOf<ScoredPrice>()

        for (rawLine in activeOnlyText.split('\n')) {
            val line = decodeHtmlEntities(rawLine).trim()
            if (line.isEmpty() || line.length > 260) continue
            if (NON_PRODUCT_PRICE_PHRASE_RX.containsMatchIn(line) || INSTALLMENT_MULT_RX.containsMatchIn(line)) continue

            // Handle glued discount lines like "%10₺1.449,00₺1.304,00" (e.g. Jina markdown on Ticimax)
            val glued = GLUED_DISCOUNT_PAIR_RX.find(line)
            if (glued != null) {
                val p1 = parseNormalizedPrice(glued.groupValues[1], currencyHint = currencyHint, minValue = 15.0)
                val p2 = parseNormalizedPrice(glued.groupValues[2], currencyHint = currencyHint, minValue = 15.0)
                if (p1 != null && p2 != null) {
                    val low = if (p1.value <= p2.value) p1 else p2
                    val high = if (p1.value > p2.value) p1.value else p2.value
                    scored.add(ScoredPrice(low, 40, scored.size, validOriginal(low.value, high)))
                    continue
                }
            }

            val tokens = PRICE_TOKEN_RX.findAll(line).toList()
            // Handle bare 2-price discount pair lines like "₺ 1,799.00₺ 1,199.20" (e.g. Jina Markdown on İkas/Void)
            if (tokens.size == 2 && line.length <= 42) {
                val p1 = parseNormalizedPrice(tokens[0].value, currencyHint = currencyHint, minValue = 15.0)
                val p2 = parseNormalizedPrice(tokens[1].value, currencyHint = currencyHint, minValue = 15.0)
                val leftover = line.replace(tokens[0].value, "").replace(tokens[1].value, "").trim()
                if (p1 != null && p2 != null && p2.value < p1.value - PRICE_EPSILON && p1.value <= p2.value * 5.0 && leftover.length <= 4) {
                    scored.add(ScoredPrice(p2, 35, scored.size, validOriginal(p2.value, p1.value)))
                    continue
                }
            }
            for (tok in tokens) {
                val parsed = parseNormalizedPrice(tok.value, currencyHint = currencyHint, minValue = 15.0) ?: continue
                var score = 10
                if (Regex("""(?:indirimli|sepette|g[üu]ncel|sat[ıi][şs]|fiyat|sale|now)""", RegexOption.IGNORE_CASE).containsMatchIn(line)) score += 15
                if (Regex("""(?:eski|liste|normal|original|was)""", RegexOption.IGNORE_CASE).containsMatchIn(line)) score -= 12
                scored.add(ScoredPrice(parsed, score, scored.size))
            }
        }

        if (scored.isNotEmpty()) {
            // Preserve document order (main product near top) when score is tied — never pick cheapest accessory at bottom!
            val best = scored.sortedWith(compareByDescending<ScoredPrice> { it.score }.thenBy { it.orderIndex }).first()
            val bestOrig = best.pairedOriginal
                ?: strikeCandidates.filter { it > best.p.value + PRICE_EPSILON && it <= best.p.value * 5.0 }.minOrNull()
            return LayerExtraction(
                price = best.p.value,
                originalPrice = validOriginal(best.p.value, bestOrig),
                currency = best.p.currency,
                formattedPrice = best.p.formatted,
                source = "smart_dom"
            )
        }

        // Last resort: generic JSON keys only when DOM had no visible price and no structured platform blob exists
        if (saleJson != null) {
            return LayerExtraction(
                price = saleJson.value,
                originalPrice = validOriginal(saleJson.value, regJson?.value),
                currency = saleJson.currency,
                formattedPrice = saleJson.formatted,
                source = "store_pattern"
            )
        }
        if (regJson != null) {
            return LayerExtraction(
                price = regJson.value,
                originalPrice = validOriginal(regJson.value, strikeCandidates.filter { it > regJson.value + PRICE_EPSILON }.minOrNull()),
                currency = regJson.currency,
                formattedPrice = regJson.formatted,
                source = "store_pattern"
            )
        }
        return null
    }

    // -----------------------------------------------------------------------
    // 16. Smart URL-Slug, Brand, Category & Color Inference
    // -----------------------------------------------------------------------

    data class SlugHints(
        val title: String,
        val brand: String,
        val categoryHint: ClothingCategory?,
        val subCategoryHint: ClothingSubCategory?,
        val colorHint: GarmentColor?
    )

    private val TR_LOCALE = Locale.forLanguageTag("tr-TR")

    private fun toCleanTitleCase(slug: String): String {
        val words = slug
            .replace(Regex("""[+_]+"""), " ")
            .replace(Regex("""-+"""), " ")
            .trim()
            .split(Regex("""\s+"""))
            .filter { w ->
                w.isNotEmpty() &&
                    !Regex("""^\d{4,}$""").matches(w) &&
                    !Regex("""^(?:p|c\d+p\d+|c\d+|l\d+|n\d+|p\d+|pm|hbv\w+|tr|en|urun|product|detail|highlight|null)$""", RegexOption.IGNORE_CASE).matches(w)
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

        if (host in SHORTLINK_HOSTS) {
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
                    .filterNot { Regex("""^(?:tr|en|de|fr|es|us|uk|p|pd|dp|product|products|urun|item|shop|kadin|erkek|woman|man|men|women|highlight|collections?|categor(?:y|ies)|kategori|koleksiyon|giyim|kiyafetler|null)$""", RegexOption.IGNORE_CASE).matches(it) }
                    .map { seg ->
                        seg.replace(Regex("""\.html?$""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""-c\d+p\d+.*$""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""-c\d+$""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""-l\d+$""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""-n\d+$""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""-p-?\d{4,}.*$""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""-\d{5,}$"""), "")
                    }
                    .filter { it.isNotBlank() }
                    .maxByOrNull { it.length }
                    ?: ""
            }
        }

        val title = toCleanTitleCase(productSlug)
        val (cat, sub, col) = inferGarmentHints("$brand $title ${uri.rawPath.orEmpty()}")
        return SlugHints(title, brand, cat, sub, col)
    }

    // -----------------------------------------------------------------------
    // 17. Worker JSON Parser (Preserving originalPrice & SSRF Guards)
    // -----------------------------------------------------------------------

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

        val currency = detectCurrencyCode((root["currency"] as? String) ?: "", urlHint = resolvedUrl)
        fun readNumField(key: String): Double? = when (val raw = root[key]) {
            is Number -> {
                val d = raw.toDouble()
                if (!d.isNaN() && !d.isInfinite() && d > 0.0 && d < 1_000_000.0) roundPrice(d) else null
            }
            is String -> parseNormalizedPrice(raw, currencyHint = currency)?.value
            else -> null
        }

        val priceVal = readNumField("price")
        val originalPriceVal = validOriginal(
            priceVal,
            readNumField("originalPrice") ?: readNumField("compareAtPrice") ?: readNumField("oldPrice")
        )

        val rawTitleStr = (root["title"] as? String) ?: ""
        val cleanedTitle = if (blocked) "" else cleanStoreTitle(rawTitleStr)
        val rawBrand = if (blocked) "" else decodeHtmlEntities((root["brand"] as? String) ?: "")

        // Detect blank Akamai shell returned by worker as title="&nbsp;" with price=null
        val effectiveBlocked = priceVal == null && (
            blocked ||
                (rawTitleStr.trim().equals("&nbsp;", ignoreCase = true) && INDITEX_HOST_RX.containsMatchIn(resolvedUrl))
            )

        val imageUrls = mutableListOf<String>()
        if (!effectiveBlocked) {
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

        if (!ok && !effectiveBlocked && priceVal == null && cleanedTitle.isEmpty() && rawBrand.isEmpty() && imageUrls.isEmpty()) {
            return null
        }

        val slugFallback = extractMetadataFromUrlSlug(resolvedUrl)
        val title = cleanedTitle.ifBlank { slugFallback.title }
        val brand = rawBrand.ifBlank { slugFallback.brand }
        val formattedPrice = priceVal?.let { formatPriceForCurrency(it, currency) } ?: ""

        val rawSource = ((root["source"] as? String) ?: "").trim().lowercase(Locale.ROOT)
        val source = when {
            priceVal != null -> if (rawSource.isNotEmpty()) "worker_$rawSource" else "worker"
            cleanedTitle.isNotEmpty() || rawBrand.isNotEmpty() -> if (rawSource.isNotEmpty()) "worker_$rawSource" else "worker"
            title.isNotEmpty() || brand.isNotEmpty() -> "url_slug"
            else -> "none"
        }

        val (cat, sub, col) = inferGarmentHints("$brand $title $resolvedUrl")
        return ProductMetadataResult(
            inputUrl = cleanInput,
            resolvedUrl = resolvedUrl,
            title = title,
            brand = brand,
            price = priceVal,
            originalPrice = originalPriceVal,
            currency = currency,
            formattedPrice = formattedPrice,
            imageUrls = imageUrls,
            colorHint = col ?: slugFallback.colorHint,
            categoryHint = cat ?: slugFallback.categoryHint,
            subCategoryHint = sub ?: slugFallback.subCategoryHint,
            source = source,
            partial = priceVal == null,
            botBlocked = effectiveBlocked,
            userMessageTr = buildFriendlyFetchMessage(priceVal, originalPriceVal, formattedPrice, currency, title, brand, effectiveBlocked, false),
            userMessageEn = buildFriendlyFetchMessage(priceVal, originalPriceVal, formattedPrice, currency, title, brand, effectiveBlocked, true)
        )
    }

    // -----------------------------------------------------------------------
    // 18. Unified Multi-Layer Entrypoint & Result Builders
    // -----------------------------------------------------------------------

    fun buildFriendlyFetchMessage(
        price: Double?,
        originalPrice: Double? = null,
        formattedPrice: String,
        currency: String = "TRY",
        title: String,
        brand: String,
        botBlocked: Boolean,
        isEn: Boolean,
        isCategoryPage: Boolean = false
    ): String {
        if (isCategoryPage) {
            return if (isEn) {
                "This looks like a category page link; paste a single product page URL for price tracking."
            } else {
                "Bu bir kategori sayfası linki görünüyor; fiyat takibi için tekil ürün sayfasının linkini yapıştır."
            }
        }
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
            layer.price?.let { formatPriceForCurrency(it, layer.currency) } ?: ""
        }
        val orig = validOriginal(layer.price, layer.originalPrice)
        return ProductMetadataResult(
            inputUrl = inputUrl,
            resolvedUrl = resolvedUrl,
            title = title,
            brand = brand,
            price = layer.price,
            originalPrice = orig,
            currency = layer.currency,
            formattedPrice = formatted,
            imageUrls = layer.imageUrls,
            colorHint = col ?: slug.colorHint,
            categoryHint = cat ?: slug.categoryHint,
            subCategoryHint = sub ?: slug.subCategoryHint,
            source = layer.source,
            partial = layer.price == null,
            botBlocked = botBlocked,
            userMessageTr = buildFriendlyFetchMessage(layer.price, orig, formatted, layer.currency, title, brand, botBlocked, false),
            userMessageEn = buildFriendlyFetchMessage(layer.price, orig, formatted, layer.currency, title, brand, botBlocked, true)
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

        // Execute modular layers in strict priority order:
        // 1. Platform-specific high-precision extractors
        // 2. Universal structured data (JSON-LD -> Meta/Microdata -> Smart DOM)
        val layers = listOfNotNull(
            extractTrendyolFromHtml(html, resolvedUrl),
            extractShopifyFromHtml(html, resolvedUrl),
            extractIkasFromHtml(html, resolvedUrl),
            extractTicimaxFromHtml(html, resolvedUrl),
            extractWooCommerceFromHtml(html, resolvedUrl),
            extractShopierFromHtml(html, resolvedUrl),
            extractInditexFromHtml(html, resolvedUrl),
            extractFromJsonLd(html, resolvedUrl),
            extractFromMetaAndMicrodata(html, resolvedUrl),
            extractFromSmartDom(html, resolvedUrl)
        )

        var price: Double? = null
        var originalPrice: Double? = null
        var currency = detectCurrencyCode("", urlHint = resolvedUrl)
        var formattedPrice = ""
        var title = ""
        var brand = ""
        var colorRaw = ""
        var source = "none"
        val imageUrls = mutableListOf<String>()

        val authoritativeSources = setOf(
            "trendyol_html", "trendyol_api", "shopify_embedded", "shopify_json",
            "ikas_next_data", "ticimax", "woocommerce", "shopier", "inditex_json"
        )
        for (layer in layers) {
            if (price == null && layer.price != null && layer.price > 0.0) {
                price = layer.price
                originalPrice = validOriginal(price, layer.originalPrice)
                currency = layer.currency.ifBlank { "TRY" }
                formattedPrice = layer.formattedPrice.ifBlank { formatPriceForCurrency(price, currency) }
                source = layer.source
            } else if (price != null && originalPrice == null && layer.originalPrice != null &&
                source !in authoritativeSources &&
                layer.price != null && abs(layer.price - price) <= 1.0 &&
                layer.source != "smart_dom" && layer.source != "store_pattern"
            ) {
                originalPrice = validOriginal(price, layer.originalPrice)
            }
            if (title.isEmpty() && layer.title.isNotEmpty()) title = layer.title
            if (brand.isEmpty() && layer.brand.isNotEmpty()) brand = layer.brand
            if (colorRaw.isEmpty() && layer.colorRaw.isNotEmpty()) colorRaw = layer.colorRaw
            for (img in layer.imageUrls) {
                if (img.isNotEmpty() && img !in imageUrls && imageUrls.size < 5) imageUrls.add(img)
            }
        }

        val isCategory = price == null && isCategoryPageUrl(resolvedUrl)
        val botBlocked = price == null && !isCategory && isBotChallengeHtml(html, statusCode)
        if (botBlocked) {
            title = ""
            brand = ""
            imageUrls.clear()
            source = "none"
        }

        if (title.isEmpty() && slugFallback.title.isNotEmpty()) {
            title = slugFallback.title
            if (source == "none") source = if (isCategory) "category_url" else "url_slug"
        }
        if (brand.isEmpty() && slugFallback.brand.isNotEmpty()) {
            brand = slugFallback.brand
            if (source == "none") source = if (isCategory) "category_url" else "url_slug"
        }
        if (isCategory) {
            source = "category_url"
        }

        val (cat, sub, col) = inferGarmentHints("$brand $title $colorRaw $resolvedUrl")
        return ProductMetadataResult(
            inputUrl = inputUrl,
            resolvedUrl = resolvedUrl,
            title = title,
            brand = brand,
            price = price,
            originalPrice = originalPrice,
            currency = currency,
            formattedPrice = formattedPrice,
            imageUrls = imageUrls,
            colorHint = col ?: slugFallback.colorHint,
            categoryHint = cat ?: slugFallback.categoryHint,
            subCategoryHint = sub ?: slugFallback.subCategoryHint,
            source = source,
            partial = price == null,
            botBlocked = botBlocked,
            userMessageTr = buildFriendlyFetchMessage(price, originalPrice, formattedPrice, currency, title, brand, botBlocked, false, isCategory),
            userMessageEn = buildFriendlyFetchMessage(price, originalPrice, formattedPrice, currency, title, brand, botBlocked, true, isCategory),
            isCategoryPage = isCategory
        )
    }

    fun buildCategoryPageResult(
        inputUrl: String,
        resolvedUrl: String = inputUrl
    ): ProductMetadataResult {
        val cleanInput = extractProductUrlFromText(inputUrl)
        val cleanResolved = upgradeHttpToHttps(resolvedUrl).ifEmpty { upgradeHttpToHttps(cleanInput).ifEmpty { cleanInput } }
        val slug = extractMetadataFromUrlSlug(cleanResolved)
        val curr = detectCurrencyCode("", urlHint = cleanResolved)
        return ProductMetadataResult(
            inputUrl = cleanInput,
            resolvedUrl = cleanResolved,
            title = slug.title,
            brand = slug.brand,
            price = null,
            originalPrice = null,
            currency = curr,
            formattedPrice = "",
            imageUrls = emptyList(),
            colorHint = slug.colorHint,
            categoryHint = slug.categoryHint,
            subCategoryHint = slug.subCategoryHint,
            source = "category_url",
            partial = true,
            botBlocked = false,
            userMessageTr = buildFriendlyFetchMessage(null, null, "", curr, slug.title, slug.brand, false, false, isCategoryPage = true),
            userMessageEn = buildFriendlyFetchMessage(null, null, "", curr, slug.title, slug.brand, false, true, isCategoryPage = true),
            isCategoryPage = true
        )
    }

    fun buildSlugOnlyResult(
        inputUrl: String,
        resolvedUrl: String = inputUrl,
        botBlocked: Boolean = false
    ): ProductMetadataResult {
        val cleanInput = extractProductUrlFromText(inputUrl)
        val cleanResolved = upgradeHttpToHttps(resolvedUrl).ifEmpty { upgradeHttpToHttps(cleanInput).ifEmpty { cleanInput } }
        if (isCategoryPageUrl(cleanResolved)) {
            return buildCategoryPageResult(cleanInput, cleanResolved)
        }
        val slug = extractMetadataFromUrlSlug(cleanResolved)
        val src = if (slug.title.isNotEmpty() || slug.brand.isNotEmpty()) "url_slug" else "none"
        val curr = detectCurrencyCode("", urlHint = cleanResolved)
        return ProductMetadataResult(
            inputUrl = cleanInput,
            resolvedUrl = cleanResolved,
            title = slug.title,
            brand = slug.brand,
            price = null,
            originalPrice = null,
            currency = curr,
            formattedPrice = "",
            imageUrls = emptyList(),
            colorHint = slug.colorHint,
            categoryHint = slug.categoryHint,
            subCategoryHint = slug.subCategoryHint,
            source = src,
            partial = true,
            botBlocked = botBlocked,
            userMessageTr = buildFriendlyFetchMessage(null, null, "", curr, slug.title, slug.brand, botBlocked, false),
            userMessageEn = buildFriendlyFetchMessage(null, null, "", curr, slug.title, slug.brand, botBlocked, true),
            isCategoryPage = false
        )
    }

    fun mergeMetadata(primary: ProductMetadataResult, secondary: ProductMetadataResult): ProductMetadataResult {
        val resolvedUrl = primary.resolvedUrl.ifBlank { secondary.resolvedUrl }
        val price = primary.price ?: secondary.price
        val currency = if (primary.price != null) primary.currency else secondary.currency
        val formattedPrice = if (primary.price != null) primary.formattedPrice else secondary.formattedPrice
        val originalPrice = validOriginal(
            price,
            primary.originalPrice ?: secondary.originalPrice
        )
        val title = primary.title.ifBlank { secondary.title }
        val brand = primary.brand.ifBlank { secondary.brand }
        val imageUrls = (primary.imageUrls + secondary.imageUrls).distinct().take(5)
        val isCategory = price == null && (primary.isCategoryPage || secondary.isCategoryPage || isCategoryPageUrl(resolvedUrl))
        val botBlocked = price == null && !isCategory && (primary.botBlocked || secondary.botBlocked)
        val source = when {
            primary.price != null -> primary.source
            secondary.price != null -> secondary.source
            isCategory -> "category_url"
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
            originalPrice = originalPrice,
            currency = currency,
            formattedPrice = formattedPrice,
            imageUrls = imageUrls,
            colorHint = primary.colorHint ?: secondary.colorHint ?: col,
            categoryHint = primary.categoryHint ?: secondary.categoryHint ?: cat,
            subCategoryHint = primary.subCategoryHint ?: secondary.subCategoryHint ?: sub,
            source = source,
            partial = price == null,
            botBlocked = botBlocked,
            userMessageTr = buildFriendlyFetchMessage(price, originalPrice, formattedPrice, currency, title, brand, botBlocked, false, isCategory),
            userMessageEn = buildFriendlyFetchMessage(price, originalPrice, formattedPrice, currency, title, brand, botBlocked, true, isCategory),
            isCategoryPage = isCategory
        )
    }
}
