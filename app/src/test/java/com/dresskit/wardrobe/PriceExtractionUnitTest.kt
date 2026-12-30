package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.HiddenWebViewProductFetcher
import com.dresskit.wardrobe.data.PriceExtractionEngine
import com.dresskit.wardrobe.data.PriceTrackerService
import com.dresskit.wardrobe.model.ClothingCategory
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.ClothingSubCategory
import com.dresskit.wardrobe.model.GarmentColor
import com.dresskit.wardrobe.model.Season
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Comprehensive unit tests for [PriceExtractionEngine] and [PriceTrackerService]
 * covering all e-commerce platforms (Shopify, İkas, Ticimax, IdeaSoft, T-Soft, WooCommerce,
 * Trendyol, Inditex, Shopier), universal structured data (JSON-LD, Meta, Smart DOM),
 * currency/number normalization, noise filtering, bot detection, and discount tracking.
 */
class PriceExtractionUnitTest {

    // -----------------------------------------------------------------------
    // 1. URL Normalization & Tracking Parameter Stripping
    // -----------------------------------------------------------------------

    @Test
    fun `normalizeProductUrl strips tracking params while preserving variant and merchant params`() {
        val raw = "Harika ürün! https://m.trendyol.com/pull-bear/hoodie-p-818432350?merchantId=673222&utm_source=ig&fbclid=abc123&srsltid=xyz999 incele!"
        val clean = PriceExtractionEngine.normalizeProductUrl(raw)
        assertEquals("https://www.trendyol.com/pull-bear/hoodie-p-818432350?merchantId=673222", clean)

        val shopifyRaw = "https://www.thelood.com.tr/products/track-jacket?variant=67953534369837&utm_medium=cpc&gclid=111"
        assertEquals(
            "https://www.thelood.com.tr/products/track-jacket?variant=67953534369837",
            PriceExtractionEngine.normalizeProductUrl(shopifyRaw)
        )

        val jsonUrls = PriceExtractionEngine.buildShopifyJsonUrls(shopifyRaw)
        assertEquals(
            listOf(
                "https://www.thelood.com.tr/products/track-jacket.js",
                "https://www.thelood.com.tr/products/track-jacket.json"
            ),
            jsonUrls
        )
    }

    // -----------------------------------------------------------------------
    // 2. Platform-Specific Extractors (Shopify, İkas, Ticimax, Woo, Trendyol, Inditex, Shopier)
    // -----------------------------------------------------------------------

    @Test
    fun `Shopify js and json parsers handle variant matching, compare_at_price, and cents scaling`() {
        val shopifyJs = """
            {
              "id": 9100231,
              "title": "Track Jacket – Biyeli Oversize Ceket",
              "vendor": "Thelood",
              "price": 174900,
              "compare_at_price": 229900,
              "available": true,
              "featured_image": "//www.thelood.com.tr/cdn/shop/files/track-jacket.jpg",
              "variants": [
                { "id": 67953534369837, "title": "S", "price": 174900, "compare_at_price": 229900, "available": true },
                { "id": 67953534369838, "title": "L", "price": 159900, "compare_at_price": 229900, "available": true }
              ]
            }
        """.trimIndent()

        val defaultRes = PriceExtractionEngine.parseShopifyProductJson(
            shopifyJs,
            "https://www.thelood.com.tr/products/track-jacket"
        )
        assertNotNull(defaultRes)
        assertEquals(1749.0, defaultRes!!.price!!, 0.01)
        assertEquals(2299.0, defaultRes.originalPrice!!, 0.01)
        assertEquals("TRY", defaultRes.currency)
        assertEquals("Thelood", defaultRes.brand)
        assertEquals("shopify_json", defaultRes.source)

        val variantRes = PriceExtractionEngine.parseShopifyProductJson(
            shopifyJs,
            "https://www.thelood.com.tr/products/track-jacket?variant=67953534369838"
        )
        assertNotNull(variantRes)
        assertEquals(1599.0, variantRes!!.price!!, 0.01)
        assertEquals(2299.0, variantRes.originalPrice!!, 0.01)

        // Shopify embedded meta.product with integer kuruş (The Lood live HTML structure)
        val embeddedHtml = """
            <html><head><meta property="og:price:amount" content="1,749.00"></head><body>
            <script>
            var Shopify = { shop: "thelood.myshopify.com" };
            var meta = {"product":{"id":9100231,"vendor":"thelood","variants":[{"id":67953534369837,"price":174900,"name":"Track Jacket"}]}};
            </script></body></html>
        """.trimIndent()
        val embRes = PriceExtractionEngine.extractMetadataFromHtml(
            embeddedHtml,
            "https://www.thelood.com.tr/products/track-jacket"
        )
        assertEquals(1749.0, embRes.price!!, 0.01)
        assertEquals("1.749 TL", embRes.formattedPrice)
        assertEquals("shopify_embedded", embRes.source)
    }

    @Test
    fun `Ikas NEXT_DATA parser matches main product by slug and ignores related sidebar items`() {
        val ikasHtml = """
            <html><head><title>Kışlık VOID Siyah Eşofman Altı</title></head>
            <body>
            <script id="__NEXT_DATA__" type="application/json">
            {
              "props": {
                "pageProps": {
                  "menuItems": [
                    {
                      "name": "İlgisiz Menü Ürünü",
                      "metaData": { "slug": "ilgisiz-urun" },
                      "variants": [{ "prices": [{ "sellPrice": 1299, "discountPrice": 719.2, "currencyCode": "TRY" }], "stocks": [{ "stockCount": 10 }] }]
                    }
                  ],
                  "mainProduct": {
                    "name": "Kışlık VOID Siyah Premium Eşofman Altı",
                    "brand": { "name": "VOID" },
                    "metaData": { "slug": "kislik-void-siyah-premium-esofman-alti" },
                    "variants": [
                      {
                        "deleted": false,
                        "prices": [{ "buyPrice": null, "campaignPrice": null, "currencyCode": "TRY", "discountPrice": 799.2, "sellPrice": 1199 }],
                        "stocks": [{ "stockCount": 4451 }],
                        "variantValues": [{ "name": "XS" }, { "name": "Siyah" }]
                      }
                    ]
                  }
                }
              }
            }
            </script>
            </body></html>
        """.trimIndent()

        val meta = PriceExtractionEngine.extractMetadataFromHtml(
            ikasHtml,
            "https://voidtr.com/kislik-void-siyah-premium-esofman-alti?beden=xs&renk=siyah"
        )
        assertEquals(799.2, meta.price!!, 0.01)
        assertEquals(1199.0, meta.originalPrice!!, 0.01)
        assertEquals("TRY", meta.currency)
        assertEquals("ikas_next_data", meta.source)
        assertEquals("VOID", meta.brand)
        assertEquals("799,20 TL", meta.formattedPrice)
    }

    @Test
    fun `Ticimax productDetailModel extracts VAT-inclusive discounted and list prices on Flaw Wear and Slatra`() {
        val flawHtml = """
            <html><head><title>Deadpan Navy Hoodie</title></head><body>
            <script>
            var productDetailModel = {
              "productId": 30754,
              "productName": "Deadpan Navy Hoodie",
              "products": [
                {
                  "id": 126202,
                  "urunAdi": "Deadpan Navy Hoodie",
                  "stokAdedi": 1.0,
                  "anaUrun": true,
                  "satisFiyati": 1317.2727,
                  "indirimliFiyati": 1185.4545,
                  "satisKDV": 131.72727,
                  "indirimliKDV": 118.54545,
                  "paraBirimiKodu": "TRY",
                  "satisFiyatiStr": "₺1.449,00",
                  "indirimliFiyatiStr": "₺1.304,00",
                  "spotResimBuyukYolu": "https://static.ticimax.cloud/41607/uploads/urunresimleri/buyuk/hoodie.jpg"
                }
              ]
            };
            </script>
            </body></html>
        """.trimIndent()

        val flawMeta = PriceExtractionEngine.extractMetadataFromHtml(
            flawHtml,
            "https://www.flawwears.com/deadpan-navy-hoodie"
        )
        assertEquals(1304.0, flawMeta.price!!, 0.01)
        assertEquals(1449.0, flawMeta.originalPrice!!, 0.01)
        assertEquals("1.304 TL", flawMeta.formattedPrice)
        assertEquals("ticimax", flawMeta.source)
        assertEquals("Flaw Wear", flawMeta.brand)
        assertEquals("Deadpan Navy Hoodie", flawMeta.title)
        assertTrue(flawMeta.userMessageTr.contains("1.304 TL"))
    }

    @Test
    fun `Ticimax Slatra non-discounted item ignores stale indirimliFiyatiStr when indirimOrani is 0 and urunSepetFiyatiStr equals satisFiyatiStr`() {
        // Exact real-world Slatra productDetailModel where item is 2.099,99 TL (NO discount),
        // yet Ticimax populates inactive indirimliFiyati=1622.7195 / indirimliFiyatiStr="₺1.784,99"
        val slatraNormalHtml = """
            <!DOCTYPE html><html><head><title>Slatra Kabartma Baskı Oversize Hoodie</title></head><body>
            <div class="related-card"><span class="line-through">₺2.999,99</span></div>
            <div id="pnlFiyatlar"><div id="divIndirimsizFiyat"><span class="spanFiyat">₺2.099,99</span></div></div>
            <script>
            var productDetailModel = {
              "productId": 4251,
              "productName": "Erkek Siyah Kabartma Baskı Oversize Hoodie",
              "products": [
                {
                  "id": 18485,
                  "urunAdi": "Erkek Siyah Kabartma Baskı Oversize Hoodie",
                  "stokAdedi": 32.0,
                  "anaUrun": true,
                  "piyasaFiyati": 0.0,
                  "satisFiyati": 1909.0818,
                  "indirimliFiyati": 1622.7195,
                  "satisKDV": 190.90818,
                  "indirimliKDV": 162.27195,
                  "urunSepetFiyati": 1909.0818,
                  "urunSepetFiyatiKDV": 190.90818,
                  "urunFiyatiOrjinal": 1909.0818,
                  "urunFiyatiOrjinalKDV": 190.90818,
                  "indirimOrani": 0,
                  "paraBirimiKodu": "TRY",
                  "piyasaFiyatiStr": "₺0,00",
                  "satisFiyatiStr": "₺2.099,99",
                  "indirimliFiyatiStr": "₺1.784,99",
                  "urunFiyatiOrjinalStr": "₺2.099,99",
                  "urunSepetFiyatiStr": "₺2.099,99"
                }
              ]
            };
            </script>
            </body></html>
        """.trimIndent()

        val meta = PriceExtractionEngine.extractMetadataFromHtml(
            slatraNormalHtml,
            "https://www.slatra.com.tr/erkek-siyah-kabartma-baski-oversize-hoodie"
        )
        assertEquals(2099.99, meta.price!!, 0.01)
        assertNull("Must NOT report fake originalPrice when indirimOrani=0 and urunSepetFiyati=satisFiyati", meta.originalPrice)
        assertEquals("2.099,99 TL", meta.formattedPrice)
        assertEquals("ticimax", meta.source)

        // Genuinely discounted Slatra product (indirimOrani = 25, urunSepetFiyatiStr = ₺1.259,99)
        val slatraSaleHtml = """
            <!DOCTYPE html><html><head><title>Desire Sweatshirt</title></head><body>
            <script>
            var productDetailModel = {
              "productName": "Erkek Antrasit Desire Sweatshirt",
              "products": [
                {
                  "anaUrun": true,
                  "stokAdedi": 10.0,
                  "satisFiyati": 1527.2636,
                  "satisKDV": 152.7264,
                  "indirimliFiyati": 1145.4477,
                  "indirimliKDV": 114.5448,
                  "urunSepetFiyati": 1145.4477,
                  "urunSepetFiyatiKDV": 114.5448,
                  "indirimOrani": 25,
                  "paraBirimiKodu": "TRY",
                  "satisFiyatiStr": "₺1.679,99",
                  "indirimliFiyatiStr": "₺1.259,99",
                  "urunSepetFiyatiStr": "₺1.259,99"
                }
              ]
            };
            </script>
            </body></html>
        """.trimIndent()
        val saleMeta = PriceExtractionEngine.extractMetadataFromHtml(
            slatraSaleHtml,
            "https://www.slatra.com.tr/erkek-antrasit-desire-yikamali-bisiklet-yaka-oversize-sweatshirt"
        )
        assertEquals(1259.99, saleMeta.price!!, 0.01)
        assertEquals(1679.99, saleMeta.originalPrice!!, 0.01)
        assertEquals("ticimax", saleMeta.source)
    }

    @Test
    fun `Ikas Void parser reads pageSpecificData, ignores buyPrice cost, preserves default variant order, and folds Turkish params`() {
        val ikasVoidHtml = """
            <html><head><title>VOID Eşofman Altı</title></head><body>
            <div class="related-card"><span class="line-through">₺ 2,999.00</span></div>
            <script id="__NEXT_DATA__" type="application/json">
            {
              "props": {
                "pageProps": {
                  "pageSpecificData": {
                    "name": "Kışlık Nakışlı VOID Eşofman Altı",
                    "brand": { "name": "VOID" },
                    "metaData": { "slug": "kislik-nakisli-void-esofman-alti" },
                    "variants": [
                      {
                        "id": "v-antrasit-xs",
                        "deleted": false,
                        "isActive": true,
                        "prices": [{ "buyPrice": 350, "campaignPrice": null, "currencyCode": "TRY", "discountPrice": 799.2, "priceListId": null, "sellPrice": 1199 }],
                        "stocks": [{ "stockCount": 12 }],
                        "variantValues": [{ "name": "XS" }, { "name": "Antrasit" }]
                      },
                      {
                        "id": "v-visne-m",
                        "deleted": false,
                        "isActive": true,
                        "prices": [{ "buyPrice": 310, "campaignPrice": null, "currencyCode": "TRY", "discountPrice": 639.36, "priceListId": null, "sellPrice": 1199 }],
                        "stocks": [{ "stockCount": 5 }],
                        "variantValues": [{ "name": "M" }, { "name": "Vişneçürüğü" }]
                      }
                    ]
                  }
                }
              }
            }
            </script>
            </body></html>
        """.trimIndent()

        // Without query params -> MUST pick default first in-stock variant (799.2), NOT clearance variant (639.36) and NEVER buyPrice (350)!
        val defaultMeta = PriceExtractionEngine.extractMetadataFromHtml(
            ikasVoidHtml,
            "https://www.voidtr.com/kislik-nakisli-void-esofman-alti"
        )
        assertEquals(799.2, defaultMeta.price!!, 0.01)
        assertEquals("ikas_next_data", defaultMeta.source)

        // With Turkish diacritic-free query param (?renk=visnecurugu&beden=m) -> matches Vişneçürüğü/M cleanly!
        val colorMeta = PriceExtractionEngine.extractMetadataFromHtml(
            ikasVoidHtml,
            "https://www.voidtr.com/kislik-nakisli-void-esofman-alti?beden=m&renk=visnecurugu"
        )
        assertEquals(639.36, colorMeta.price!!, 0.01)
        assertEquals("ikas_next_data", colorMeta.source)
    }

    @Test
    fun `WooCommerce parser separates ins discounted amount from del original amount and ignores related products`() {
        val wooHtml = """
            <html><head><title>Oversize Deri Ceket</title></head><body>
            <div class="summary entry-summary">
              <p class="price">
                <del><span class="woocommerce-Price-amount amount"><bdi>3.200,00&nbsp;₺</bdi></span></del>
                <ins><span class="woocommerce-Price-amount amount"><bdi>2.400,00&nbsp;₺</bdi></span></ins>
              </p>
            </div>
            <section class="related-products">
              <p class="price"><span class="woocommerce-Price-amount">499,00 TL</span></p>
            </section>
            </body></html>
        """.trimIndent()

        val meta = PriceExtractionEngine.extractMetadataFromHtml(wooHtml, "https://butik.example.com.tr/urun/deri-ceket")
        assertEquals(2400.0, meta.price!!, 0.01)
        assertEquals(3200.0, meta.originalPrice!!, 0.01)
        assertEquals("woocommerce", meta.source)
    }

    @Test
    fun `Trendyol HTML state parser extracts discountedPrice and originalPrice accurately`() {
        val tyHtml = """
            <html><body>
            <script>
            window.__PRODUCT_DETAIL_APP_INITIAL_STATE__ = {
              "product": {
                "name": "Oversize Bomber Ceket",
                "brand": { "name": "GAREN" },
                "color": "Siyah",
                "price": {
                  "originalPrice": { "value": 2000.0, "text": "2.000 TL" },
                  "sellingPrice": { "value": 1800.0, "text": "1.800 TL" },
                  "discountedPrice": { "value": 1507.75, "text": "1.507,75 TL" }
                },
                "images": ["/ty760/product/1.jpg"]
              }
            };
            </script>
            </body></html>
        """.trimIndent()

        val meta = PriceExtractionEngine.extractMetadataFromHtml(
            tyHtml,
            "https://www.trendyol.com/garen/oversize-bomber-ceket-p-662099887"
        )
        assertEquals(1507.75, meta.price!!, 0.01)
        assertEquals(2000.0, meta.originalPrice!!, 0.01)
        assertEquals("trendyol_html", meta.source)
        assertEquals("GAREN", meta.brand)
    }

    @Test
    fun `Inditex extractor scales kurus integers and extracts oldPrice on Zara Bershka PullAndBear`() {
        val zaraHtml = """
            <html><head><title>Yün Karışımlı Kaban | ZARA Türkiye</title></head><body>
            <script>window.zara = { "product": { "price": 149000, "oldPrice": 229000 } };</script>
            </body></html>
        """.trimIndent()

        val meta = PriceExtractionEngine.extractMetadataFromHtml(
            zaraHtml,
            "https://www.zara.com/tr/tr/yun-karisimli-kaban-p01234567.html"
        )
        assertEquals(1490.0, meta.price!!, 0.01)
        assertEquals(2290.0, meta.originalPrice!!, 0.01)
        assertEquals("TRY", meta.currency)
        assertEquals("inditex_json", meta.source)
        assertEquals("Zara", meta.brand)

        // Akamai bm-verify challenge is properly flagged as botBlocked (never "&nbsp;" title!)
        val akamaiHtml = """<!DOCTYPE html><html><head><meta http-equiv="refresh" content="5; URL='/tr/?bm-verify=AAQAAAAO'"><title>&nbsp;</title></head><body></body></html>"""
        val blockedMeta = PriceExtractionEngine.extractMetadataFromHtml(
            akamaiHtml,
            "https://www.bershka.com/tr/siyah-ceket-c0p123456.html"
        )
        assertNull(blockedMeta.price)
        assertTrue(blockedMeta.botBlocked)
        assertEquals("Bershka", blockedMeta.brand)
        assertEquals("Siyah Ceket", blockedMeta.title)
    }

    @Test
    fun `Shopier extractor reads main product price and ignores related product cards and shipping banners`() {
        val shopierHtml = """
            <html><head>
            <meta property="og:title" content="Uzun Kollu Tişört - Yosun Yeşil (240 GSM)"/>
            <meta property="product:price:amount" content="790"/>
            <meta property="product:price:currency" content="TRY"/>
            </head><body>
            <div>1.999,99 TL'lik ürüne ücretsiz kargo</div>
            <script>
            var p = {"price":{"price_formatted":"790","price_legacy_formatted":"790,00 TL","price_code":"TL"},"old_price":"990,00 TL"};
            </script>
            <div class="product-price shopier-store--product-price-current" data-price="790,00 TL">790</div>
            <div class="shopier-apps--related-product-product-card-product-price-current" data-price="649,00 TL">649</div>
            </body></html>
        """.trimIndent()

        val meta = PriceExtractionEngine.extractMetadataFromHtml(
            shopierHtml,
            "https://www.shopier.com/basicteeistanbul/52936387"
        )
        assertEquals(790.0, meta.price!!, 0.01)
        assertEquals(990.0, meta.originalPrice!!, 0.01)
        assertEquals("shopier", meta.source)
    }

    // -----------------------------------------------------------------------
    // 3. Currency Normalization & False-Price Filtering
    // -----------------------------------------------------------------------

    @Test
    fun `Currency normalization handles TR US EU formats and rejects installments shipping and cart totals`() {
        assertEquals(1499.90, PriceExtractionEngine.parseNormalizedPrice("1.499,90 TL")!!.value, 0.001)
        assertEquals(1499.00, PriceExtractionEngine.parseNormalizedPrice("1.499 TL")!!.value, 0.001)
        assertEquals(899.50, PriceExtractionEngine.parseNormalizedPrice("₺899,50")!!.value, 0.001)
        assertEquals(2350.00, PriceExtractionEngine.parseNormalizedPrice("2.350,00 TRY")!!.value, 0.001)
        assertEquals(1199.00, PriceExtractionEngine.parseNormalizedPrice("₺ 1,199.00")!!.value, 0.001)

        val eur = PriceExtractionEngine.parseNormalizedPrice("€49,95")!!
        assertEquals(49.95, eur.value, 0.001)
        assertEquals("EUR", eur.currency)

        val usd = PriceExtractionEngine.parseNormalizedPrice("$59.00")!!
        assertEquals(59.00, usd.value, 0.001)
        assertEquals("USD", usd.currency)

        val gbp = PriceExtractionEngine.parseNormalizedPrice("£79.50")!!
        assertEquals(79.50, gbp.value, 0.001)
        assertEquals("GBP", gbp.currency)

        val minor = PriceExtractionEngine.normalizeMinorUnitPrice(149000L, "TRY")!!
        assertEquals(1490.0, minor.value, 0.001)

        // Strict rejections
        assertNull(PriceExtractionEngine.parseNormalizedPrice("3 x 499,90 TL"))
        assertNull(PriceExtractionEngine.parseNormalizedPrice("1000 TL ve üzeri kargo bedava"))
        assertNull(PriceExtractionEngine.parseNormalizedPrice("Ücretsiz kargoya 1000.0 TL kaldı"))
        assertNull(PriceExtractionEngine.parseNormalizedPrice("Sepet toplamı 2.500 TL"))
        assertNull(PriceExtractionEngine.parseNormalizedPrice("150 TL kupon indirimi"))
    }

    @Test
    fun `Smart DOM fallback separates glued discount markdown and line-through prices`() {
        val mdHtml = """
            <html><body>
            <div>1000 TL ve üzeri siparişlerde kargo bedava</div>
            <div>3 x 434 TL taksit</div>
            <h1>Deadpan Navy Hoodie</h1>
            <div>%10₺1.449,00₺1.304,00</div>
            </body></html>
        """.trimIndent()
        val meta = PriceExtractionEngine.extractMetadataFromHtml(mdHtml, "https://example.com/hoodie")
        assertEquals(1304.0, meta.price!!, 0.01)
        assertEquals(1449.0, meta.originalPrice!!, 0.01)
        assertEquals("smart_dom", meta.source)

        // Bare 2-price line (e.g. Void Jina Markdown "%33\n₺ 1,799.00₺ 1,199.20")
        val voidMd = """
            # VOID LUXE FLOW HOODIE
            %33
            ₺ 1,799.00₺ 1,199.20
            BEDEN S M L XL
        """.trimIndent()
        val voidMdMeta = PriceExtractionEngine.extractMetadataFromHtml(voidMd, "https://voidtr.com/void-luxe-flow-hoodie")
        assertEquals(1199.2, voidMdMeta.price!!, 0.01)
        assertEquals(1799.0, voidMdMeta.originalPrice!!, 0.01)
        assertEquals("smart_dom", voidMdMeta.source)
    }

    // -----------------------------------------------------------------------
    // 4. Discount Tracking State Machine (Site Discount, Price Drop, Lowest, Error Preservation)
    // -----------------------------------------------------------------------

    @Test
    fun `applyFetchedPriceToItem does NOT invent fake On Sale alerts from storefront MSRP and auto-heals corrupted site-only discounts`() {
        // 1. Fresh Void item saved at 1.199,20 TL: site permanently sends sellPrice=1799 as liveOriginalPrice,
        //    but actual selling price did NOT drop -> MUST NOT flag as On Sale!
        val voidItem = ClothingItem(
            id = "void_1",
            name = "VOID Oversize Hoodie",
            category = ClothingCategory.TOP,
            subCategory = ClothingSubCategory.HOODIE,
            seasons = listOf(Season.WINTER),
            colors = listOf(GarmentColor.BLACK),
            photoFileNames = listOf("h.jpg"),
            isWishlist = true,
            priceText = "1.199,20 TL",
            productUrl = "https://voidtr.com/void-luxe-flow-hoodie",
            lastCheckedPrice = 1199.2
        )
        val unchangedRes = PriceTrackerService.applyFetchedPriceToItem(
            item = voidItem,
            livePrice = 1199.2,
            formattedOverride = "1.199,20 TL",
            nowMs = 10_000L,
            liveOriginalPrice = 1799.0,
            currency = "TRY"
        )
        assertFalse(unchangedRes.dropped)
        assertFalse(unchangedRes.siteDiscountDetected)
        assertFalse(unchangedRes.updatedItem.priceDropped)
        assertFalse(unchangedRes.updatedItem.isOnSale)
        assertEquals(0.0, unchangedRes.updatedItem.originalPrice, 0.01)
        assertEquals(0.0, unchangedRes.updatedItem.previousPrice, 0.01)
        assertEquals("unchanged", unchangedRes.status)

        // 2. When Void ACTUALLY drops from 1.199,20 TL to 959,20 TL -> REAL price drop triggers!
        val realDropRes = PriceTrackerService.applyFetchedPriceToItem(
            item = unchangedRes.updatedItem,
            livePrice = 959.2,
            formattedOverride = "959,20 TL",
            nowMs = 20_000L,
            liveOriginalPrice = 1799.0,
            currency = "TRY"
        )
        assertTrue(realDropRes.dropped)
        assertTrue(realDropRes.updatedItem.priceDropped)
        assertTrue(realDropRes.updatedItem.isOnSale)
        assertEquals(1199.2, realDropRes.updatedItem.previousPrice, 0.01)
        assertEquals(0.0, realDropRes.updatedItem.originalPrice, 0.01)
        assertEquals(20, realDropRes.discountPercent)
        assertEquals("dropped", realDropRes.status)

        // 3. Legacy corrupted v1.43.303 item (fake site-only originalPrice=1799 with single history point 1199.2)
        //    is hidden immediately via isOnSale=false AND auto-healed on re-check!
        val corruptedVoid = voidItem.copy(
            previousPrice = 1799.0,
            originalPrice = 1799.0,
            priceDropped = true,
            lowestPrice = 1199.2,
            priceHistory = listOf(com.dresskit.wardrobe.model.PriceHistoryEntry(1199.2, 5_000L))
        )
        assertFalse("Corrupted site-only discount must NOT show as On Sale", corruptedVoid.isOnSale)
        val healedVoid = PriceTrackerService.applyFetchedPriceToItem(
            item = corruptedVoid,
            livePrice = 1199.2,
            formattedOverride = "1.199,20 TL",
            nowMs = 30_000L,
            liveOriginalPrice = 1799.0,
            currency = "TRY"
        )
        assertFalse(healedVoid.updatedItem.priceDropped)
        assertFalse(healedVoid.updatedItem.isOnSale)
        assertEquals(0.0, healedVoid.updatedItem.previousPrice, 0.01)
        assertEquals(0.0, healedVoid.updatedItem.originalPrice, 0.01)

        // 4. Corrupted v1.43.303 Slatra item (saved at fake 1622.72 TL with originalPrice=2099.99)
        //    auto-heals completely to 2.099,99 TL including lowestPrice reset!
        val corruptedSlatra = ClothingItem(
            id = "slatra_1",
            name = "Slatra Hoodie",
            category = ClothingCategory.TOP,
            subCategory = ClothingSubCategory.HOODIE,
            seasons = listOf(Season.WINTER),
            colors = listOf(GarmentColor.BLACK),
            photoFileNames = listOf("s.jpg"),
            isWishlist = true,
            priceText = "1.622,72 TL",
            productUrl = "https://www.slatra.com.tr/erkek-siyah-kabartma-baski-oversize-hoodie",
            lastCheckedPrice = 1622.72,
            previousPrice = 2099.99,
            originalPrice = 2099.99,
            lowestPrice = 1622.72,
            priceDropped = true,
            priceHistory = listOf(com.dresskit.wardrobe.model.PriceHistoryEntry(1622.72, 5_000L))
        )
        val healedSlatra = PriceTrackerService.applyFetchedPriceToItem(
            item = corruptedSlatra,
            livePrice = 2099.99,
            formattedOverride = "2.099,99 TL",
            nowMs = 40_000L,
            liveOriginalPrice = null,
            currency = "TRY"
        )
        assertFalse(healedSlatra.updatedItem.priceDropped)
        assertFalse(healedSlatra.updatedItem.isOnSale)
        assertEquals(2099.99, healedSlatra.updatedItem.lastCheckedPrice, 0.01)
        assertEquals(2099.99, healedSlatra.updatedItem.lowestPrice, 0.01)
        assertEquals("2.099,99 TL", healedSlatra.updatedItem.priceText)
    }

    @Test
    fun `markPriceCheckError preserves saved price and sets error status cleanly`() {
        val saved = ClothingItem(
            id = "zara_1",
            name = "Siyah Kaban",
            category = ClothingCategory.OUTERWEAR,
            subCategory = ClothingSubCategory.COAT,
            seasons = listOf(Season.WINTER),
            colors = listOf(GarmentColor.BLACK),
            photoFileNames = listOf("c.jpg"),
            isWishlist = true,
            priceText = "2.490 TL",
            productUrl = "https://www.zara.com/tr/tr/kaban-p01.html",
            lastCheckedPrice = 2490.0,
            lowestPrice = 2490.0
        )
        val errored = PriceTrackerService.markPriceCheckError(saved, nowMs = 99_000L)
        assertEquals("2.490 TL", errored.priceText)
        assertEquals(2490.0, errored.lastCheckedPrice, 0.01)
        assertEquals(2490.0, errored.lowestPrice, 0.01)
        assertEquals("error", errored.priceCheckStatus)
        assertEquals(99_000L, errored.lastPriceCheckAtMs)
    }

    @Test
    fun `startup auto check cooldown is 6 hours`() {
        assertEquals(6L * 60L * 60L * 1000L, PriceTrackerService.STARTUP_AUTO_CHECK_COOLDOWN_MS)
    }

    @Test
    fun `isBotChallengeHtml does not false-positive on large Flaw Wear page with passive Cloudflare or reCAPTCHA script`() {
        val padding = "<!-- filler -->".repeat(18_000) // > 250 KB before productDetailModel!
        val flawHtml = """
            <!DOCTYPE html><html><head>
            <title>Script Ayarlanabilir Gri Melanj Baggy Eşofman Altı</title>
            <script src="https://challenges.cloudflare.com/turnstile/v0/api.js"></script>
            <div class="g-recaptcha" data-sitekey="abc"></div>
            <script>if (typeof productDetailModel !== 'undefined') { console.log(productDetailModel); }</script>
            </head><body>
            $padding
            <script>
            var productDetailModel = {
              "productId": 30471,
              "productName": "Script Ayarlanabilir Gri Melanj Baggy Eşofman Altı",
              "products": [
                {
                  "anaUrun": true,
                  "stokAdedi": 1,
                  "satisFiyati": 1362.7273,
                  "satisKDV": 136.2727,
                  "satisFiyatiStr": "₺1.499,00",
                  "indirimliFiyati": 1226.3636,
                  "indirimliKDV": 122.6364,
                  "indirimliFiyatiStr": "₺1.349,00",
                  "paraBirimiKodu": "TRY"
                }
              ]
            };
            </script>
            </body></html>
        """.trimIndent()

        assertFalse(PriceExtractionEngine.isBotChallengeHtml(flawHtml, 200))
        val meta = PriceExtractionEngine.extractMetadataFromHtml(
            flawHtml,
            "https://www.flawwears.com/script-ayarlanabilir-gri-melanj-baggy-esofman-alti"
        )
        assertFalse(meta.botBlocked)
        assertFalse(meta.isCategoryPage)
        assertEquals(1349.0, meta.price!!, 0.01)
        assertEquals(1499.0, meta.originalPrice!!, 0.01)
        assertEquals("TRY", meta.currency)
        assertEquals("ticimax", meta.source)
        assertEquals("Flaw Wear", meta.brand)
    }

    @Test
    fun `category page URLs are detected cleanly without false botBlocked and never emit ugly IDs`() {
        val categoryUrls = listOf(
            "https://www.bershka.com/tr/erkek/highlight/yeni-c1010874148.html",
            "https://www.bershka.com/tr/kadinlar/kiyafetler/ceketler-n4364.html",
            "https://www.zara.com/tr/tr/man-new-in-l711.html",
            "https://www.trendyol.com/sr?q=hoodie",
            "https://example.com/collections/hoodies",
            "https://example.com/kategori/ust-giyim"
        )
        for (url in categoryUrls) {
            assertTrue("Expected category URL: $url", PriceExtractionEngine.isCategoryPageUrl(url))
        }

        val singleProductUrls = listOf(
            "https://www.bershka.com/tr/nak%C4%B1%C5%9Fl%C4%B1-yaka-sweatshirt-c0p247654253.html",
            "https://www.zara.com/tr/tr/oversize-ceket-p01880945700.html",
            "https://www.flawwears.com/script-ayarlanabilir-gri-melanj-baggy-esofman-alti",
            "https://www.trendyol.com/pull-bear/siyah-hoodie-p-912345678",
            "https://www.voidtr.com/products/black-oversize-hoodie",
            "https://example.com/collections/all/products/black-hoodie"
        )
        for (url in singleProductUrls) {
            assertFalse("Expected single product URL: $url", PriceExtractionEngine.isCategoryPageUrl(url))
        }

        val catResult = PriceExtractionEngine.buildCategoryPageResult(
            "https://www.bershka.com/tr/erkek/highlight/yeni-c1010874148.html"
        )
        assertTrue(catResult.isCategoryPage)
        assertFalse(catResult.botBlocked)
        assertNull(catResult.price)
        assertEquals("Bershka", catResult.brand)
        assertEquals("Yeni", catResult.title)
        assertFalse("Slug must never contain raw category ID", catResult.title.contains("1010874148"))
        assertEquals(
            "Bu bir kategori sayfası linki görünüyor; fiyat takibi için tekil ürün sayfasının linkini yapıştır.",
            catResult.userMessageTr
        )
        assertEquals(
            "This looks like a category page link; paste a single product page URL for price tracking.",
            catResult.userMessageEn
        )
    }

    @Test
    fun `slug ID cleanup strips Bershka, Zara and generic trailing IDs cleanly`() {
        val bskProd = PriceExtractionEngine.extractMetadataFromUrlSlug(
            "https://www.bershka.com/tr/nak%C4%B1%C5%9Fl%C4%B1-yaka-sweatshirt-c0p247654253.html"
        )
        assertEquals("Bershka", bskProd.brand)
        assertEquals("Nakışlı Yaka Sweatshirt", bskProd.title)

        val bskCat = PriceExtractionEngine.extractMetadataFromUrlSlug(
            "https://www.bershka.com/tr/erkek/highlight/yeni-c1010874148.html"
        )
        assertEquals("Bershka", bskCat.brand)
        assertEquals("Yeni", bskCat.title)

        val zaraCat = PriceExtractionEngine.extractMetadataFromUrlSlug(
            "https://www.zara.com/tr/tr/man-new-in-l711.html"
        )
        assertEquals("Zara", zaraCat.brand)
        assertEquals("Man New İn", zaraCat.title)
        assertFalse(zaraCat.title.contains("711"))
    }

    @Test
    fun `Bershka single product JSON-LD and Inditex bundleProductSummaries extract sale and ignore free-shipping bar`() {
        val bskJsonLdHtml = """
            <!DOCTYPE html><html><head>
            <script type="application/ld+json">
            {
              "@context": "http://schema.org/",
              "@type": "Product",
              "name": "Nakışlı yaka sweatshirt",
              "brand": { "@type": "Brand", "name": "bershka" },
              "offers": {
                "@type": "Offer",
                "priceCurrency": "TRY",
                "price": "2890.00",
                "availability": "http://schema.org/InStock"
              }
            }
            </script></head><body>
            <p>2.599 TL ve üstü alışverişlerde adrese kargo ÜCRETSİZ</p>
            </body></html>
        """.trimIndent()
        val meta = PriceExtractionEngine.extractMetadataFromHtml(
            bskJsonLdHtml,
            "https://www.bershka.com/tr/nak%C4%B1%C5%9Fl%C4%B1-yaka-sweatshirt-c0p247654253.html"
        )
        assertFalse(meta.botBlocked)
        assertFalse(meta.isCategoryPage)
        assertEquals(2890.0, meta.price!!, 0.01)
        assertEquals("TRY", meta.currency)
        assertEquals("Nakışlı yaka sweatshirt", meta.title)

        // Shipping threshold alone must NOT be extracted as product price
        assertNull(PriceExtractionEngine.parseNormalizedPrice("2.599 TL ve üstü alışverişlerde adrese kargo ÜCRETSİZ"))

        // Inditex bundleProductSummaries JSON (kuruş scaling + oldPrice)
        val itxJson = """
            {
              "bundleProductSummaries": [
                {
                  "name": "Barrel Fit Jean",
                  "detail": {
                    "colors": [
                      {
                        "sizes": [
                          { "price": 179000, "oldPrice": 229000 }
                        ]
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val itxRes = PriceExtractionEngine.parseInditexProductJson(
            itxJson,
            "https://www.bershka.com/tr/barrel-fit-jean-c0p252950168.html"
        )
        assertNotNull(itxRes)
        assertEquals(1790.0, itxRes!!.price!!, 0.01)
        assertEquals(2290.0, itxRes.originalPrice!!, 0.01)
        assertEquals("Barrel Fit Jean", itxRes.title)
    }

    @Test
    fun `HiddenWebViewProductFetcher strips wv token from WebView User-Agent`() {
        val rawWv = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/UQ1A; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/134.0.6998.135 Mobile Safari/537.36"
        val cleaned = HiddenWebViewProductFetcher.cleanWebViewUserAgent(rawWv)
        assertFalse(cleaned.contains("; wv", ignoreCase = true))
        assertFalse(cleaned.contains("Version/4.0"))
        assertTrue(cleaned.contains("Chrome/134.0.6998.135"))
    }

    @Test
    fun `isSafeOpenItemId validates safe IDs and rejects invalid inputs`() {
        assertTrue(PriceTrackerService.isSafeOpenItemId("550e8400-e29b-41d4-a716-446655440000"))
        assertTrue(PriceTrackerService.isSafeOpenItemId("id_1735476000000_abcdef012345"))
        assertTrue(PriceTrackerService.isSafeOpenItemId("item:42.v1"))
        assertFalse(PriceTrackerService.isSafeOpenItemId(null))
        assertFalse(PriceTrackerService.isSafeOpenItemId(""))
        assertFalse(PriceTrackerService.isSafeOpenItemId("   "))
        assertFalse(PriceTrackerService.isSafeOpenItemId("abc/def"))
        assertFalse(PriceTrackerService.isSafeOpenItemId("id with space"))
        assertFalse(PriceTrackerService.isSafeOpenItemId("<script>alert(1)</script>"))
        assertFalse(PriceTrackerService.isSafeOpenItemId("a".repeat(129)))
    }

    @Test
    fun `formatPriceDropNotificationContent matches TR and EN formats with discount percent`() {
        val tr = PriceTrackerService.formatPriceDropNotificationContent(
            itemName = "Siyah Bomber Ceket",
            oldPriceText = "2.000 TL",
            newPriceText = "1.500 TL",
            discountPercent = 25,
            isEn = false
        )
        assertEquals("Fiyat Düştü! Siyah Bomber Ceket", tr.title)
        assertEquals("2.000 TL → 1.500 TL (-%25)", tr.compactText)
        assertTrue(tr.bigText.contains("Siyah Bomber Ceket"))
        assertTrue(tr.bigText.contains("2.000 TL"))
        assertTrue(tr.bigText.contains("1.500 TL"))
        assertTrue(tr.bigText.contains("(-%25)"))

        val en = PriceTrackerService.formatPriceDropNotificationContent(
            itemName = "Black Bomber Jacket",
            oldPriceText = "2,000 TRY",
            newPriceText = "1,500 TRY",
            discountPercent = 0,
            isEn = true
        )
        assertEquals("Price Drop! Black Bomber Jacket", en.title)
        assertEquals("2,000 TRY → 1,500 TRY", en.compactText)
        assertFalse(en.compactText.contains("%"))
        assertTrue(en.bigText.contains("Black Bomber Jacket"))
    }
}
