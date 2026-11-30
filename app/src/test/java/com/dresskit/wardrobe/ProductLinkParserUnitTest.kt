package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.PriceTrackerService
import com.dresskit.wardrobe.data.ProductMetadataParser
import com.dresskit.wardrobe.data.SecurityGuards
import com.dresskit.wardrobe.model.ClothingCategory
import com.dresskit.wardrobe.model.ClothingSubCategory
import com.dresskit.wardrobe.model.GarmentColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductLinkParserUnitTest {

    @Test
    fun `extractProductUrlFromText extracts URL from Trendyol and Hepsiburada share-sheet messages`() {
        val tyShare = "Pull&Bear Siyah Oversize Hoodie\nhttps://ty.gl/abc12345 hemen incele!"
        assertEquals("https://ty.gl/abc12345", ProductMetadataParser.extractProductUrlFromText(tyShare))

        val hbShare = "Mavi Erkek Jean Pantolon https://app.hb.biz/XyZ987,"
        assertEquals("https://app.hb.biz/XyZ987", ProductMetadataParser.extractProductUrlFromText(hbShare))

        val httpShare = "LCW Gömlek http://www.lcw.com/erkek-gömlek-123."
        assertEquals("http://www.lcw.com/erkek-g%C3%B6mlek-123", ProductMetadataParser.extractProductUrlFromText(httpShare))
        assertTrue(PriceTrackerService.isSafeProductUrl(httpShare))
        assertFalse(PriceTrackerService.isSafeHttpsUrl("http://www.lcw.com/erkek-g%C3%B6mlek-123"))
        assertEquals("https://www.lcw.com/erkek-g%C3%B6mlek-123", ProductMetadataParser.upgradeHttpToHttps(httpShare))
    }

    @Test
    fun `SSRF and dangerous schemes are strictly rejected by isSafeProductUrl and isSafePublicHttpOrHttpsUrl`() {
        val blocked = listOf(
            "http://localhost/admin",
            "https://127.0.0.1/secret",
            "http://10.0.0.1/internal",
            "http://192.168.1.10/router",
            "http://169.254.169.254/latest/meta-data/",
            "https://[::1]/loopback",
            "file:///etc/passwd",
            "javascript:alert(1)",
            "data:text/html,<script>alert(1)</script>",
            "https://user:pass@www.trendyol.com/p-123",
            "https://www.trendyol.com:8443/p-123"
        )
        for (url in blocked) {
            assertFalse("Expected blocked URL: $url", SecurityGuards.isSafePublicHttpOrHttpsUrl(url))
            assertFalse("Expected blocked product URL: $url", PriceTrackerService.isSafeProductUrl(url))
        }
        assertTrue(SecurityGuards.isSafePublicHttpOrHttpsUrl("http://www.trendyol.com/p-123"))
        assertTrue(SecurityGuards.isSafePublicHttpOrHttpsUrl("https://www.trendyol.com/p-123"))
    }

    @Test
    fun `resolveAbsoluteImageUrl converts protocol-relative and relative URLs and blocks unsafe ones`() {
        assertEquals(
            "https://cdn.dsmcdn.com/ty100/product/org.jpg",
            ProductMetadataParser.resolveAbsoluteImageUrl("//cdn.dsmcdn.com/ty100/product/org.jpg", "https://www.trendyol.com/x")
        )
        assertEquals(
            "https://www.zara.com/images/coat.jpg",
            ProductMetadataParser.resolveAbsoluteImageUrl("/images/coat.jpg", "https://www.zara.com/tr/tr/coat-p123.html")
        )
        assertEquals(
            "https://cdn.dsmcdn.com/ty999/prod/1_org.jpg",
            ProductMetadataParser.resolveAbsoluteImageUrl("/ty999/prod/1_org.jpg", "https://www.trendyol.com/p-123")
        )
        assertEquals("", ProductMetadataParser.resolveAbsoluteImageUrl("javascript:alert(1)", "https://www.zara.com/"))
        assertEquals("", ProductMetadataParser.resolveAbsoluteImageUrl("http://127.0.0.1/img.png", "https://www.zara.com/"))
    }

    @Test
    fun `decodeHtmlEntities handles Turkish UTF-8 characters, numeric entities, and JSON unicode escapes`() {
        val raw = "Pull&amp;Bear &quot;K\\u0131\\u015fl\\u0131k&quot; &#39;\\u00dcr\\u00fcn&#39; &uuml;&#xF6;&ccedil; ğüşiöçĞÜŞİÖÇ"
        val decoded = ProductMetadataParser.decodeHtmlEntities(raw)
        assertEquals("Pull&Bear \"Kışlık\" 'Ürün' üöç ğüşiöçĞÜŞİÖÇ", decoded)
    }

    @Test
    fun `parseNormalizedPrice handles TR and Global formats and rejects installments, shipping, and zero`() {
        val trFull = ProductMetadataParser.parseNormalizedPrice("1.299,90 TL")
        assertNotNull(trFull)
        assertEquals(1299.90, trFull!!.value, 0.001)
        assertEquals("TRY", trFull.currency)
        assertEquals("1.299,90 TL", trFull.formatted)

        val trInt = ProductMetadataParser.parseNormalizedPrice("1.299 TL")
        assertEquals(1299.0, trInt!!.value, 0.001)
        assertEquals("1.299 TL", trInt.formatted)

        val tlSymbol = ProductMetadataParser.parseNormalizedPrice("₺ 899,00")
        assertEquals(899.0, tlSymbol!!.value, 0.001)
        assertEquals("899 TL", tlSymbol.formatted)

        val usd = ProductMetadataParser.parseNormalizedPrice("1,299.90 USD")
        assertEquals(1299.90, usd!!.value, 0.001)
        assertEquals("USD", usd.currency)
        assertEquals("$1.299,90", usd.formatted)

        val plainDec = ProductMetadataParser.parseNormalizedPrice("499.95")
        assertEquals(499.95, plainDec!!.value, 0.001)
        assertEquals("499,95 TL", plainDec.formatted)

        val plainInt = ProductMetadataParser.parseNormalizedPrice("899")
        assertEquals(899.0, plainInt!!.value, 0.001)
        assertEquals("899 TL", plainInt.formatted)

        // Rejected non-product prices
        assertNull(ProductMetadataParser.parseNormalizedPrice("3 x 433 TL"))
        assertNull(ProductMetadataParser.parseNormalizedPrice("6 × 216,50 TL"))
        assertNull(ProductMetadataParser.parseNormalizedPrice("9 taksit 144 TL"))
        assertNull(ProductMetadataParser.parseNormalizedPrice("Aylık 299 TL"))
        assertNull(ProductMetadataParser.parseNormalizedPrice("49,99 TL kargo"))
        assertNull(ProductMetadataParser.parseNormalizedPrice("500 TL ve üzeri ücretsiz kargo"))
        assertNull(ProductMetadataParser.parseNormalizedPrice("0 TL"))
        assertNull(ProductMetadataParser.parseNormalizedPrice("0,00 ₺"))
    }

    @Test
    fun `Trendyol dedicated parser extracts contentId, discounted price priority, brand, color, and dsmcdn images`() {
        assertEquals(
            "818432350",
            ProductMetadataParser.extractTrendyolContentId("https://www.trendyol.com/pull-bear/siyah-oversize-hoodie-p-818432350?boutiqueId=61")
        )
        val apiJson = """
            {
              "result": {
                "name": "Siyah Oversize Kapüşonlu Sweatshirt",
                "brand": { "name": "Pull&Bear" },
                "color": "Siyah",
                "price": {
                  "originalPrice": { "value": 1599.99, "text": "1.599,99 TL" },
                  "sellingPrice": { "value": 1399.99, "text": "1.399,99 TL" },
                  "discountedPrice": { "value": 1199.90, "text": "1.199,90 TL" }
                },
                "images": ["/ty1234/prod/media/images/1_org.jpg", "//cdn.dsmcdn.com/ty1234/prod/media/images/2_org.jpg"]
              }
            }
        """.trimIndent()
        val res = ProductMetadataParser.parseTrendyolProductJson(
            apiJson,
            "https://www.trendyol.com/pull-bear/siyah-oversize-hoodie-p-818432350"
        )
        assertNotNull(res)
        assertEquals(1199.90, res!!.price!!, 0.01)
        assertEquals("1.199,90 TL", res.formattedPrice)
        assertEquals("Pull&Bear", res.brand)
        assertEquals("Siyah Oversize Kapüşonlu Sweatshirt", res.title)
        assertEquals(GarmentColor.BLACK, res.colorHint)
        assertEquals(ClothingSubCategory.HOODIE, res.subCategoryHint)
        assertEquals(2, res.imageUrls.size)
        assertEquals("https://cdn.dsmcdn.com/ty1234/prod/media/images/1_org.jpg", res.imageUrls[0])
        assertEquals("https://cdn.dsmcdn.com/ty1234/prod/media/images/2_org.jpg", res.imageUrls[1])
    }

    @Test
    fun `JSON-LD multi-block parser handles @graph, AggregateOffer, ImageObject, and ignores shipping specs`() {
        val html = """
            <html><head>
            <script type="application/ld+json">
            {"@context":"https://schema.org","@type":"BreadcrumbList","itemListElement":[]}
            </script>
            <script type="application/ld+json">
            {
              "@context": "https://schema.org",
              "@graph": [
                { "@type": "Organization", "name": "Mavi" },
                {
                  "@type": "Product",
                  "name": "Lacivert Slim Fit Jean Pantolon",
                  "brand": { "@type": "Brand", "name": "Mavi" },
                  "image": [
                    { "@type": "ImageObject", "url": "//img.mavi.com/p1.jpg" },
                    "/images/p2.jpg"
                  ],
                  "offers": {
                    "@type": "AggregateOffer",
                    "lowPrice": "1.499,99",
                    "highPrice": "1.899,99",
                    "priceCurrency": "TRY",
                    "priceSpecification": [
                      { "@type": "DeliveryChargeSpecification", "price": 49.99, "priceCurrency": "TRY" }
                    ]
                  }
                }
              ]
            }
            </script>
            </head></html>
        """.trimIndent()
        val meta = ProductMetadataParser.extractMetadataFromHtml(html, "https://www.mavi.com/lacivert-jean-p-123")
        assertEquals(1499.99, meta.price!!, 0.01)
        assertEquals("1.499,99 TL", meta.formattedPrice)
        assertEquals("Mavi", meta.brand)
        assertEquals("Lacivert Slim Fit Jean Pantolon", meta.title)
        assertEquals(ClothingCategory.BOTTOM, meta.categoryHint)
        assertEquals(ClothingSubCategory.JEANS, meta.subCategoryHint)
        assertEquals(GarmentColor.NAVY, meta.colorHint)
        assertEquals(2, meta.imageUrls.size)
        assertEquals("https://img.mavi.com/p1.jpg", meta.imageUrls[0])
        assertEquals("https://www.mavi.com/images/p2.jpg", meta.imageUrls[1])
    }

    @Test
    fun `Visible HTML fallback prefers discounted sale price over strikethrough, installments, and shipping`() {
        val html = """
            <html><head><title>Bej Trençkot | Koton</title></head>
            <body>
              <div>Kargo ücreti: 49,99 TL kargo</div>
              <div>3 x 433 TL taksit imkanı</div>
              <del>2.499,90 TL</del>
              <div>İndirimli Fiyat: 1.699,90 TL</div>
            </body></html>
        """.trimIndent()
        val meta = ProductMetadataParser.extractMetadataFromHtml(html, "https://www.koton.com/bej-trenckot-123")
        assertEquals(1699.90, meta.price!!, 0.01)
        assertEquals("Bej Trençkot", meta.title)
        assertEquals("Koton", meta.brand)
        assertEquals(ClothingSubCategory.TRENCH, meta.subCategoryHint)
        assertEquals(GarmentColor.BEIGE, meta.colorHint)
    }

    @Test
    fun `Bot-blocked page triggers partial recovery from URL slug with friendly Turkish message`() {
        val cfHtml = """<html><head><title>Just a moment...</title></head><body><div class="cf-turnstile"></div>Verify you are human</body></html>"""
        val meta = ProductMetadataParser.extractMetadataFromHtml(
            html = cfHtml,
            pageUrl = "https://www.trendyol.com/pull-bear/siyah-oversize-hoodie-p-12345",
            statusCode = 403
        )
        assertNull(meta.price)
        assertTrue(meta.partial)
        assertTrue(meta.botBlocked)
        assertEquals("Pull&Bear", meta.brand)
        assertEquals("Siyah Oversize Hoodie", meta.title)
        assertEquals(ClothingCategory.TOP, meta.categoryHint)
        assertEquals(ClothingSubCategory.HOODIE, meta.subCategoryHint)
        assertEquals(GarmentColor.BLACK, meta.colorHint)
        assertEquals(
            "Site bot koruması nedeniyle fiyat otomatik alınamadı; ürün linki ve adı dolduruldu, fiyatı elle girebilirsin.",
            meta.userMessageTr
        )
    }

    @Test
    fun `extractHtmlRedirectUrl resolves meta-refresh and JS redirects safely`() {
        val metaHtml = """<html><head><meta http-equiv="refresh" content="0;url=https://www.trendyol.com/mavi/jean-p-999"></head></html>"""
        assertEquals(
            "https://www.trendyol.com/mavi/jean-p-999",
            ProductMetadataParser.extractHtmlRedirectUrl(metaHtml, "https://ty.gl/abc")
        )
        val jsHtml = """<script>window.location.href = "https://www.hepsiburada.com/nike-sneaker-p-HBV0001";</script>"""
        assertEquals(
            "https://www.hepsiburada.com/nike-sneaker-p-HBV0001",
            ProductMetadataParser.extractHtmlRedirectUrl(jsHtml, "https://app.hb.biz/xyz")
        )
        val unsafeRedirect = """<meta http-equiv="refresh" content="0;url=http://127.0.0.1/admin">"""
        assertNull(ProductMetadataParser.extractHtmlRedirectUrl(unsafeRedirect, "https://ty.gl/abc"))
    }

    @Test
    fun `parseWorkerProductJson parses live Trendyol Worker JSON accurately`() {
        val inputUrl = "https://www.trendyol.com/garen/unisex-mevsimlik-bomber-oversize-mont-ceket-kaban-siyah-yagmur-ruzgar-gecirmez-waterproof-p-662099887?merchantId=673222"
        val workerJson = """
            {
              "ok": true,
              "source": "html",
              "finalUrl": "$inputUrl",
              "title": "GAREN Unisex Mevsimlik Bomber Oversize Mont Ceket Kaban Siyah Yağmur Rüzgar Geçirmez Waterproof",
              "brand": "GAREN",
              "price": 1562.03,
              "currency": "TRY",
              "imageUrl": "https://cdn.dsmcdn.com/ty760/product/media/images/20230303/22/295310756/875777818/1/1_org_zoom.jpg",
              "blocked": false
            }
        """.trimIndent()
        val res = ProductMetadataParser.parseWorkerProductJson(workerJson, inputUrl)
        assertNotNull(res)
        assertEquals(1562.03, res!!.price!!, 0.001)
        assertEquals("1.562,03 TL", res.formattedPrice)
        assertEquals("TRY", res.currency)
        assertEquals("GAREN", res.brand)
        assertEquals(
            "GAREN Unisex Mevsimlik Bomber Oversize Mont Ceket Kaban Siyah Yağmur Rüzgar Geçirmez Waterproof",
            res.title
        )
        assertEquals(inputUrl, res.resolvedUrl)
        assertEquals(1, res.imageUrls.size)
        assertEquals(
            "https://cdn.dsmcdn.com/ty760/product/media/images/20230303/22/295310756/875777818/1/1_org_zoom.jpg",
            res.imageUrls.first()
        )
        assertEquals(ClothingCategory.OUTERWEAR, res.categoryHint)
        assertEquals(ClothingSubCategory.COAT, res.subCategoryHint)
        assertEquals(GarmentColor.BLACK, res.colorHint)
        assertEquals("worker_html", res.source)
        assertFalse(res.partial)
        assertFalse(res.botBlocked)
    }

    @Test
    fun `parseWorkerProductJson handles blocked responses, empty ok=false, and rejects SSRF URLs`() {
        val inputUrl = "https://www.trendyol.com/pull-bear/siyah-oversize-hoodie-p-12345"

        val blockedJson = """
            {
              "ok": false,
              "source": "html",
              "finalUrl": "http://127.0.0.1/internal-secret",
              "title": "Just a moment...",
              "brand": "Cloudflare",
              "price": null,
              "currency": "TRY",
              "imageUrl": "http://169.254.169.254/latest/meta-data/",
              "blocked": true
            }
        """.trimIndent()
        val blockedRes = ProductMetadataParser.parseWorkerProductJson(blockedJson, inputUrl)
        assertNotNull(blockedRes)
        assertNull(blockedRes!!.price)
        assertTrue(blockedRes.botBlocked)
        assertTrue(blockedRes.partial)
        assertEquals(inputUrl, blockedRes.resolvedUrl)
        assertTrue(blockedRes.imageUrls.isEmpty())
        assertEquals("Pull&Bear", blockedRes.brand)
        assertEquals("Siyah Oversize Hoodie", blockedRes.title)

        val emptyMissJson = """
            {
              "ok": false,
              "source": "html",
              "finalUrl": "$inputUrl",
              "title": "",
              "brand": "",
              "price": null,
              "currency": "TRY",
              "imageUrl": "",
              "blocked": false
            }
        """.trimIndent()
        assertNull(ProductMetadataParser.parseWorkerProductJson(emptyMissJson, inputUrl))

        val unsafeImgJson = """
            {
              "ok": true,
              "source": "trendyol_api",
              "finalUrl": "javascript:alert(1)",
              "title": "Mavi Slim Jean",
              "brand": "Mavi",
              "price": 1299.90,
              "currency": "TRY",
              "imageUrl": "http://127.0.0.1/evil.jpg",
              "blocked": false
            }
        """.trimIndent()
        val safeRes = ProductMetadataParser.parseWorkerProductJson(unsafeImgJson, inputUrl)
        assertNotNull(safeRes)
        assertEquals(inputUrl, safeRes!!.resolvedUrl)
        assertTrue(safeRes.imageUrls.isEmpty())
        assertEquals(1299.90, safeRes.price!!, 0.001)
        assertEquals("worker_trendyol_api", safeRes.source)
    }
}
