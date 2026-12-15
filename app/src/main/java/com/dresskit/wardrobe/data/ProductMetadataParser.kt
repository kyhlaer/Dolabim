package com.dresskit.wardrobe.data

import com.dresskit.wardrobe.model.ClothingCategory
import com.dresskit.wardrobe.model.ClothingSubCategory
import com.dresskit.wardrobe.model.GarmentColor

/**
 * Pure-Kotlin product metadata & price data models + backwards-compatible facade
 * delegating 100% to [PriceExtractionEngine] (1:1 mirror of Web `price-extraction-engine.js`).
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
    val originalPrice: Double? = null,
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
    val userMessageEn: String,
    val isCategoryPage: Boolean = false
) {
    fun localizedMessage(isEn: Boolean): String = if (isEn) userMessageEn else userMessageTr
}

object ProductMetadataParser {

    fun extractProductUrlFromText(raw: String): String =
        PriceExtractionEngine.extractProductUrlFromText(raw)

    fun normalizeProductUrl(raw: String): String =
        PriceExtractionEngine.normalizeProductUrl(raw)

    fun stripTrackingParameters(url: String): String =
        PriceExtractionEngine.stripTrackingParameters(url)

    fun isSafeProductUrl(raw: String): Boolean =
        PriceExtractionEngine.isSafeProductUrl(raw)

    fun upgradeHttpToHttps(rawUrl: String): String =
        PriceExtractionEngine.upgradeHttpToHttps(rawUrl)

    fun encodeNonAsciiUrl(url: String): String =
        PriceExtractionEngine.encodeNonAsciiUrl(url)

    fun resolveAbsoluteImageUrl(rawUrl: String, pageUrl: String = ""): String =
        PriceExtractionEngine.resolveAbsoluteImageUrl(rawUrl, pageUrl)

    fun decodeHtmlEntities(input: String): String =
        PriceExtractionEngine.decodeHtmlEntities(input)

    fun extractHtmlRedirectUrl(html: String, currentUrl: String): String? =
        PriceExtractionEngine.extractHtmlRedirectUrl(html, currentUrl)

    fun detectCurrencyCode(text: String, urlHint: String = ""): String =
        PriceExtractionEngine.detectCurrencyCode(text, urlHint)

    fun formatPrice(value: Double, template: String = ""): String =
        PriceExtractionEngine.formatPrice(value, template)

    fun formatPriceForCurrency(value: Double, currency: String = "TRY"): String =
        PriceExtractionEngine.formatPriceForCurrency(value, currency)

    fun parseNormalizedPrice(
        text: String,
        currencyHint: String = "",
        minValue: Double = 1.0,
        maxValue: Double = 1_000_000.0
    ): NormalizedPrice? =
        PriceExtractionEngine.parseNormalizedPrice(text, currencyHint, minValue, maxValue)

    fun parsePrice(text: String): Double? =
        PriceExtractionEngine.parsePrice(text)

    fun isBotChallengeHtml(html: String, statusCode: Int = 200): Boolean =
        PriceExtractionEngine.isBotChallengeHtml(html, statusCode)

    fun isCategoryPageUrl(rawUrl: String): Boolean =
        PriceExtractionEngine.isCategoryPageUrl(rawUrl)

    fun buildCategoryPageResult(inputUrl: String, resolvedUrl: String = inputUrl): ProductMetadataResult =
        PriceExtractionEngine.buildCategoryPageResult(inputUrl, resolvedUrl)

    fun extractTrendyolContentId(urlStr: String): String? =
        PriceExtractionEngine.extractTrendyolContentId(urlStr)

    fun parseTrendyolProductJson(jsonText: String, pageUrl: String = "https://www.trendyol.com/"): ProductMetadataResult? =
        PriceExtractionEngine.parseTrendyolProductJson(jsonText, pageUrl)

    fun parseShopifyProductJson(jsonText: String, pageUrl: String = ""): ProductMetadataResult? =
        PriceExtractionEngine.parseShopifyProductJson(jsonText, pageUrl)

    fun parseWorkerProductJson(jsonText: String, inputUrl: String): ProductMetadataResult? =
        PriceExtractionEngine.parseWorkerProductJson(jsonText, inputUrl)

    fun cleanStoreTitle(rawTitle: String): String =
        PriceExtractionEngine.cleanStoreTitle(rawTitle)

    fun inferGarmentHints(text: String): Triple<ClothingCategory?, ClothingSubCategory?, GarmentColor?> =
        PriceExtractionEngine.inferGarmentHints(text)

    fun extractMetadataFromUrlSlug(rawUrl: String): PriceExtractionEngine.SlugHints =
        PriceExtractionEngine.extractMetadataFromUrlSlug(rawUrl)

    fun buildFriendlyFetchMessage(
        price: Double?,
        formattedPrice: String,
        title: String,
        brand: String,
        botBlocked: Boolean,
        isEn: Boolean,
        originalPrice: Double? = null,
        currency: String = "TRY",
        isCategoryPage: Boolean = false
    ): String = PriceExtractionEngine.buildFriendlyFetchMessage(
        price = price,
        originalPrice = originalPrice,
        formattedPrice = formattedPrice,
        currency = currency,
        title = title,
        brand = brand,
        botBlocked = botBlocked,
        isEn = isEn,
        isCategoryPage = isCategoryPage
    )

    fun extractMetadataFromHtml(
        html: String,
        pageUrl: String = "",
        statusCode: Int = 200
    ): ProductMetadataResult =
        PriceExtractionEngine.extractMetadataFromHtml(html, pageUrl, statusCode)

    fun buildSlugOnlyResult(
        inputUrl: String,
        resolvedUrl: String = inputUrl,
        botBlocked: Boolean = false
    ): ProductMetadataResult =
        PriceExtractionEngine.buildSlugOnlyResult(inputUrl, resolvedUrl, botBlocked)

    fun mergeMetadata(primary: ProductMetadataResult, secondary: ProductMetadataResult): ProductMetadataResult =
        PriceExtractionEngine.mergeMetadata(primary, secondary)
}
