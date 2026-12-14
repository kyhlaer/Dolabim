package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.CuratedCachePayload
import com.dresskit.wardrobe.data.CuratedCatalogMetaResult
import com.dresskit.wardrobe.data.CuratedLookbookService
import com.dresskit.wardrobe.data.InspirationCategory
import com.dresskit.wardrobe.data.LookbookCatalog
import com.dresskit.wardrobe.data.LookbookCatalogOrigin
import com.dresskit.wardrobe.data.LookbookGender
import com.dresskit.wardrobe.data.MetaFetchStatus
import com.dresskit.wardrobe.data.OutfitRecommendationEngine
import com.dresskit.wardrobe.data.OutfitStyleTemplate
import com.dresskit.wardrobe.data.OutfitVetoReason
import com.dresskit.wardrobe.data.WeatherCondition
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.ClothingCategory
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.ClothingSubCategory
import com.dresskit.wardrobe.model.GarmentColor
import com.dresskit.wardrobe.model.Season
import com.dresskit.wardrobe.model.StyleTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CuratedLookbookAndOutfitEngineUnitTest {

    private fun garment(
        id: String,
        name: String,
        category: ClothingCategory,
        sub: ClothingSubCategory,
        style: StyleTag = StyleTag.CASUAL,
        seasons: List<Season> = listOf(Season.ALL),
        color: GarmentColor = GarmentColor.BLACK,
        notes: String = ""
    ) = ClothingItem(
        id = id,
        name = name,
        category = category,
        subCategory = sub,
        styleTag = style,
        seasons = seasons,
        colors = listOf(color),
        photoFileNames = listOf("$id.jpg"),
        notes = notes
    )

    private fun esc(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun fsDocJson(
        outfitId: String,
        title: String,
        description: String,
        photoBase64: String,
        styleTag: String,
        season: String,
        minTempC: Int,
        maxTempC: Int,
        gender: String,
        top: String = "Ekru Gömlek",
        bottom: String = "Lacivert Pantolon",
        shoes: String = "Kahve Loafer",
        outerwear: String = "",
        sortOrder: Int = 1,
        isHidden: Boolean = false,
        createdAtMs: Long = 1710000000000L,
        updatedAtMs: Long = 1710000001000L,
        extraFieldsJson: String = ""
    ): String {
        val extra = if (extraFieldsJson.isNotBlank()) ",$extraFieldsJson" else ""
        return """
        {
          "document": {
            "name": "projects/dolabim-stats/databases/(default)/documents/curated_outfits/${esc(outfitId)}",
            "fields": {
              "outfitId": {"stringValue": "${esc(outfitId)}"},
              "title": {"stringValue": "${esc(title)}"},
              "description": {"stringValue": "${esc(description)}"},
              "photoBase64": {"stringValue": "${esc(photoBase64)}"},
              "styleTag": {"stringValue": "${esc(styleTag)}"},
              "season": {"stringValue": "${esc(season)}"},
              "minTempC": {"integerValue": "$minTempC"},
              "maxTempC": {"integerValue": "$maxTempC"},
              "gender": {"stringValue": "${esc(gender)}"},
              "pieces": {
                "mapValue": {
                  "fields": {
                    "top": {"stringValue": "${esc(top)}"},
                    "bottom": {"stringValue": "${esc(bottom)}"},
                    "shoes": {"stringValue": "${esc(shoes)}"},
                    "outerwear": {"stringValue": "${esc(outerwear)}"}
                  }
                }
              },
              "sortOrder": {"integerValue": "$sortOrder"},
              "isHidden": {"booleanValue": $isHidden},
              "createdAtMs": {"integerValue": "$createdAtMs"},
              "updatedAtMs": {"integerValue": "$updatedAtMs"}$extra
            }
          }
        }
        """.trimIndent()
    }

    // ==================== PART 1: CURATED OUTFITS TESTS ====================

    @Test
    fun curatedQuery_hasSingleFieldIsHiddenFalseLimit500AndNoOrderBy() {
        val json = CuratedLookbookService.buildCuratedOutfitsQueryJsonString()
        assertTrue(json.contains("\"collectionId\":\"curated_outfits\""))
        assertTrue(json.contains("\"fieldPath\":\"isHidden\""))
        assertTrue(json.contains("\"op\":\"EQUAL\""))
        assertTrue(json.contains("\"booleanValue\":false"))
        assertTrue(json.contains("\"limit\":500"))
        assertFalse("structuredQuery MUST NOT contain orderBy to avoid composite index errors", json.contains("orderBy"))
    }

    @Test
    fun curatedImageValidation_acceptsHttpsAndSafeDataImageAndRejectsUnsafeSources() {
        val validPng = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="
        val validJpg = "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0a"
        val validWebp = "data:image/webp;base64,UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAfQ//73v/+BiOh/AAA="

        assertTrue(CuratedLookbookService.isSafeLookbookImageSource("https://images.unsplash.com/photo-1234?w=900"))
        assertTrue(CuratedLookbookService.isSafeLookbookImageSource("https://firebasestorage.googleapis.com/v0/b/test/o/look.jpg?alt=media"))
        assertTrue(CuratedLookbookService.isSafeLookbookImageSource(validPng))
        assertTrue(CuratedLookbookService.isSafeLookbookImageSource(validJpg))
        assertTrue(CuratedLookbookService.isSafeLookbookImageSource(validWebp))

        val rejected = listOf(
            "",
            "   ",
            "javascript:alert(1)",
            "data:image/svg+xml;base64,PHN2Zy8+",
            "data:image/jpeg;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciLz4=",
            "data:text/html;base64,PHNjcmlwdD4=",
            "https://example.com/vector.svg",
            "https://example.com/vector%2esvg",
            "https://example.com/page.html",
            "https://example.com/page%2Ehtml",
            "https://example.com/script.js",
            "http://images.unsplash.com/photo-1234",
            "https://127.0.0.1/secret.jpg",
            "https://localhost/look.png",
            "file:///etc/passwd"
        )
        rejected.forEach { src ->
            assertFalse("Expected unsafe lookbook image to be rejected: $src", CuratedLookbookService.isSafeLookbookImageSource(src))
        }
    }

    @Test
    fun curatedParser_parsesAll14RequiredAnd9OptionalFieldsIncludingNegativeTempAndSortOrder() {
        val validDataImg = "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8U"
        val opt9 = """
            "enTitle": {"stringValue": "Winter Old Money Overcoat"},
            "enDescription": {"stringValue": "Wool coat over cashmere layers for sub-zero days."},
            "trPalette": {"stringValue": "Camel + Ekru + Antrasit"},
            "enPalette": {"stringValue": "Camel + Ecru + Charcoal"},
            "enPieces": {"arrayValue": {"values": [
              {"stringValue": "Ecru Turtleneck"},
              {"stringValue": "Charcoal Wool Trousers"},
              {"stringValue": "Camel Overcoat"},
              {"stringValue": "Black Chelsea Boots"}
            ]}},
            "colorDots": {"arrayValue": {"values": [
              {"stringValue": "#B88B58"},
              {"stringValue": "#F3EFE4"},
              {"stringValue": "#434542"}
            ]}},
            "paletteColors": {"arrayValue": {"values": [
              {"stringValue": "CAMEL"},
              {"stringValue": "ECRU"},
              {"stringValue": "CHARCOAL"}
            ]}},
            "harmonyPercent": {"integerValue": "96"},
            "sourceId": {"stringValue": "ys_1"}
        """.trimIndent()

        val row1 = fsDocJson(
            outfitId = "cur_winter_1",
            title = "Kışlık Old Money Kaban",
            description = "Soğuk havalarda yün kaban ve kaşmir katman.",
            photoBase64 = validDataImg,
            styleTag = "old_money",
            season = "kis",
            minTempC = -8,
            maxTempC = 6,
            gender = "unisex",
            top = "Ekru Boğazlı Kazak",
            bottom = "Antrasit Yün Pantolon",
            shoes = "Siyah Chelsea Bot",
            outerwear = "Camel Yün Kaban",
            sortOrder = 2,
            isHidden = false,
            updatedAtMs = 1710000005000L,
            extraFieldsJson = opt9
        )
        val row2 = fsDocJson(
            outfitId = "cur_casual_2",
            title = "Temiz Günlük Denim",
            description = "Hafif günlük kombin.",
            photoBase64 = "https://images.pexels.com/photos/12345/pexels-photo-12345.jpeg",
            styleTag = "casual",
            season = "dort_mevsim",
            minTempC = 12,
            maxTempC = 24,
            gender = "kadin",
            sortOrder = 1,
            updatedAtMs = 1710000001000L
        )
        val row3TieNewer = fsDocJson(
            outfitId = "cur_tie_newer",
            title = "Aynı Sıra Daha Yeni",
            description = "Daha yeni güncelleme öne gelmeli.",
            photoBase64 = "https://images.unsplash.com/photo-1111?w=900",
            styleTag = "streetwear",
            season = "sonbahar",
            minTempC = 8,
            maxTempC = 18,
            gender = "erkek",
            sortOrder = 2,
            updatedAtMs = 1710000099000L
        )
        val hiddenRow = fsDocJson(
            outfitId = "cur_hidden",
            title = "Gizli Kombin",
            description = "Görünmemeli.",
            photoBase64 = "https://images.unsplash.com/photo-2222?w=900",
            styleTag = "minimal",
            season = "yaz",
            minTempC = 22,
            maxTempC = 34,
            gender = "erkek",
            sortOrder = 0,
            isHidden = true
        )

        val responseJson = "[$row1,$row2,$row3TieNewer,$hiddenRow]"
        val result = CuratedLookbookService.parseCuratedOutfitsRunQueryResponse(responseJson)
        assertTrue(result.validResponse)
        assertEquals(3, result.items.size)
        assertTrue("Hidden document must be filtered out", result.items.none { it.id == "cur_hidden" })

        // Verify sortOrder ASC, then updatedAtMs DESC
        assertEquals(listOf("cur_casual_2", "cur_tie_newer", "cur_winter_1"), result.items.map { it.id })

        // Verify all 9 optional fields + negative minTempC
        val winter = result.items.first { it.id == "cur_winter_1" }
        assertEquals(InspirationCategory.SMART_CASUAL, winter.category)
        assertEquals(Season.WINTER, winter.season)
        assertEquals(-8, winter.minTempC)
        assertEquals(6, winter.maxTempC)
        assertTrue(winter.isUnisex)
        assertTrue(winter.matchesGender(LookbookGender.MEN))
        assertTrue(winter.matchesGender(LookbookGender.WOMEN))
        assertEquals("Winter Old Money Overcoat", winter.enTitle)
        assertEquals("Wool coat over cashmere layers for sub-zero days.", winter.enTip)
        assertEquals("Camel + Ekru + Antrasit", winter.trPalette)
        assertEquals("Camel + Ecru + Charcoal", winter.enPalette)
        assertEquals(4, winter.trPieces.size)
        assertEquals(4, winter.enPieces.size)
        assertEquals(listOf(0xFFB88B58L, 0xFFF3EFE4L, 0xFF434542L), winter.colorDotHexes)
        assertEquals(listOf(GarmentColor.CAMEL, GarmentColor.ECRU, GarmentColor.CHARCOAL), winter.paletteColors)
        assertEquals(96, winter.harmonyPercent)
        assertEquals("ys_1", winter.sourceId)

        // Verify all 8 styleTag mappings
        assertEquals(InspirationCategory.STREETWEAR, CuratedLookbookService.parseStyleTag("streetwear"))
        assertEquals(InspirationCategory.SMART_CASUAL, CuratedLookbookService.parseStyleTag("old_money"))
        assertEquals(InspirationCategory.SMART_CASUAL, CuratedLookbookService.parseStyleTag("smart_casual"))
        assertEquals(InspirationCategory.MINIMALIST, CuratedLookbookService.parseStyleTag("minimal"))
        assertEquals(InspirationCategory.SPORTY_CHIC, CuratedLookbookService.parseStyleTag("sport"))
        assertEquals(InspirationCategory.MINIMALIST, CuratedLookbookService.parseStyleTag("casual"))
        assertEquals(InspirationCategory.EVENING_DATE, CuratedLookbookService.parseStyleTag("evening"))
        assertEquals(InspirationCategory.VINTAGE_Y2K, CuratedLookbookService.parseStyleTag("vintage"))

        // Verify unisex appears in BOTH Men & Women counts
        assertTrue(LookbookCatalog.looksForGender(result.items, LookbookGender.MEN).any { it.id == "cur_winter_1" })
        assertTrue(LookbookCatalog.looksForGender(result.items, LookbookGender.WOMEN).any { it.id == "cur_winter_1" })

        // Verify disk cache serialization round-trip preserves negative temp & unisex
        val cachePayload = CuratedCachePayload(fetchedAtMs = 1710000100000L, hasLiveSync = true, items = result.items)
        val restored = CuratedLookbookService.deserializeCachePayload(CuratedLookbookService.serializeCachePayload(cachePayload))
        assertNotNull(restored)
        assertEquals(3, restored!!.items.size)
        assertEquals(-8, restored.items.first { it.id == "cur_winter_1" }.minTempC)
        assertTrue(restored.items.first { it.id == "cur_winter_1" }.isUnisex)
    }

    @Test
    fun catalogResolution_prioritizesLiveSoleSourceThenCacheThenBuiltinFallback() {
        val liveRow = fsDocJson(
            outfitId = "live_1",
            title = "Canlı Kombin",
            description = "Canlı",
            photoBase64 = "https://images.unsplash.com/photo-9999?w=900",
            styleTag = "minimal",
            season = "yaz",
            minTempC = 20,
            maxTempC = 32,
            gender = "erkek"
        )
        val liveOnly = CuratedLookbookService.parseCuratedOutfitsRunQueryResponse("[$liveRow]")

        // 1. Live response is sole source of truth (never merged with 320 built-in items)
        val fromLive = CuratedLookbookService.resolveCatalogSource(
            liveResult = liveOnly,
            cached = null,
            fallbackItems = LookbookCatalog.ALL_LOOKS,
            nowMs = 10_000L
        )
        assertEquals(LookbookCatalogOrigin.LIVE, fromLive.origin)
        assertEquals(1, fromLive.items.size)
        assertEquals("live_1", fromLive.items.first().id)

        // 2. Offline with prior cache -> uses cache instead of built-in
        val cache = CuratedCachePayload(fetchedAtMs = 5_000L, hasLiveSync = true, items = liveOnly.items)
        val fromCache = CuratedLookbookService.resolveCatalogSource(
            liveResult = null,
            cached = cache,
            fallbackItems = LookbookCatalog.ALL_LOOKS,
            nowMs = 99_999_999L
        )
        assertEquals(LookbookCatalogOrigin.CACHE, fromCache.origin)
        assertEquals(1, fromCache.items.size)

        // 3. First launch offline (no live, no cache) -> built-in 320 fallback
        val fromFallback = CuratedLookbookService.resolveCatalogSource(
            liveResult = null,
            cached = null,
            fallbackItems = LookbookCatalog.ALL_LOOKS,
            nowMs = 10_000L
        )
        assertEquals(LookbookCatalogOrigin.BUILTIN_FALLBACK, fromFallback.origin)
        assertEquals(320, fromFallback.items.size)

        // 4. Cache payload round-trip preserves catalogVersion & legacy payloads default to 0
        val versionedCache = CuratedCachePayload(
            fetchedAtMs = 5_000L,
            hasLiveSync = true,
            items = liveOnly.items,
            catalogVersion = 7L
        )
        val roundTripped = CuratedLookbookService.deserializeCachePayload(
            CuratedLookbookService.serializeCachePayload(versionedCache)
        )
        assertNotNull(roundTripped)
        assertEquals(7L, roundTripped!!.catalogVersion)

        val legacyJsonWithoutCatalogVersion = """{"version":1,"fetchedAtMs":5000,"hasLiveSync":true,"items":[{"id":"legacy_1","imageUrl":"https://images.unsplash.com/photo-9999?w=900","category":"MINIMALIST","gender":"MEN","isUnisex":false,"season":"SUMMER","harmonyPercent":90,"trTitle":"Eski Önbellek","enTitle":"Legacy Cache","trPalette":"Siyah","enPalette":"Black","trPieces":["Tişört"],"enPieces":["Tee"],"trTip":"","enTip":"","colorDots":["#000000"],"paletteColors":["BLACK"],"sortOrder":1,"createdAtMs":1000,"updatedAtMs":2000,"sourceId":"","rawStyleTag":"minimal"}]}"""
        val legacyRestored = CuratedLookbookService.deserializeCachePayload(legacyJsonWithoutCatalogVersion)
        assertNotNull(legacyRestored)
        assertEquals(0L, legacyRestored!!.catalogVersion)

        // 5. Valid empty live response (Firestore readTime row) vs malformed junk array
        val genuineEmptyLive = CuratedLookbookService.parseCuratedOutfitsRunQueryResponse("""[{"readTime":"2026-12-13T10:00:00Z"}]""")
        assertTrue(genuineEmptyLive.validResponse)
        assertTrue(genuineEmptyLive.items.isEmpty())
        val resolvedEmpty = CuratedLookbookService.resolveCatalogSource(genuineEmptyLive, cache, LookbookCatalog.ALL_LOOKS)
        assertEquals(LookbookCatalogOrigin.LIVE, resolvedEmpty.origin)
        assertTrue(resolvedEmpty.items.isEmpty())

        val corruptResp = CuratedLookbookService.parseCuratedOutfitsRunQueryResponse("""[{"foo":"bar"}]""")
        assertFalse("Malformed array must not be treated as valid live response", corruptResp.validResponse)
        val resolvedCorrupt = CuratedLookbookService.resolveCatalogSource(corruptResp, cache, LookbookCatalog.ALL_LOOKS)
        assertEquals(LookbookCatalogOrigin.CACHE, resolvedCorrupt.origin)
        assertEquals(1, resolvedCorrupt.items.size)

        // 6. Document missing required fields (or null document) is rejected as invalid response
        val incompleteDoc = """[{"document":{"name":"projects/dolabim-stats/databases/(default)/documents/curated_outfits/bad1","fields":{"title":{"stringValue":"Eksik"},"photoBase64":{"stringValue":"https://images.unsplash.com/photo-1?w=900"},"isHidden":{"booleanValue":false}}}}]"""
        val parsedIncomplete = CuratedLookbookService.parseCuratedOutfitsRunQueryResponse(incompleteDoc)
        assertFalse("All-invalid document response must be rejected so cache is not overwritten", parsedIncomplete.validResponse)
        assertTrue("Document missing required fields must be rejected", parsedIncomplete.items.isEmpty())

        val nullDocResp = CuratedLookbookService.parseCuratedOutfitsRunQueryResponse("""[{"document":null}]""")
        assertFalse("Null document row must be rejected as malformed response", nullDocResp.validResponse)

        // Mixed valid + incomplete document -> validResponse true, only valid doc kept
        val mixedResp = CuratedLookbookService.parseCuratedOutfitsRunQueryResponse("[$liveRow,{\"document\":{\"fields\":{\"title\":{\"stringValue\":\"Eksik\"}}}}]")
        assertTrue(mixedResp.validResponse)
        assertEquals(1, mixedResp.items.size)
        assertEquals("live_1", mixedResp.items.first().id)
    }

    @Test
    fun catalogMetaParser_parsesVersions404AndErrors() {
        val okInt = CuratedLookbookService.parseCuratedCatalogMetaResponse(
            200,
            """{"name":"projects/dolabim-stats/databases/(default)/documents/curated_catalog_meta/current","fields":{"version":{"integerValue":"4"}}}"""
        )
        assertEquals(MetaFetchStatus.OK, okInt.status)
        assertEquals(4L, okInt.version)

        val okZero = CuratedLookbookService.parseCuratedCatalogMetaResponse(
            200,
            """{"fields":{"version":{"integerValue":0}}}"""
        )
        assertEquals(MetaFetchStatus.OK, okZero.status)
        assertEquals(0L, okZero.version)

        val okDouble = CuratedLookbookService.parseCuratedCatalogMetaResponse(
            200,
            """{"fields":{"version":{"doubleValue":12.0}}}"""
        )
        assertEquals(MetaFetchStatus.OK, okDouble.status)
        assertEquals(12L, okDouble.version)

        assertEquals(MetaFetchStatus.NOT_FOUND, CuratedLookbookService.parseCuratedCatalogMetaResponse(404, "").status)
        assertEquals(MetaFetchStatus.ERROR, CuratedLookbookService.parseCuratedCatalogMetaResponse(429, "{}").status)
        assertEquals(MetaFetchStatus.ERROR, CuratedLookbookService.parseCuratedCatalogMetaResponse(0, "").status)
        assertEquals(MetaFetchStatus.ERROR, CuratedLookbookService.parseCuratedCatalogMetaResponse(200, """{"fields":{}}""").status)
        assertEquals(MetaFetchStatus.ERROR, CuratedLookbookService.parseCuratedCatalogMetaResponse(200, """{"fields":{"version":{"integerValue":"-1"}}}""").status)
    }

    @Test
    fun versionedCacheSync_enforcesSessionLockVersionComparison404AndOfflineSafety() {
        val v1Row = fsDocJson(
            outfitId = "v1_item",
            title = "Sürüm 1",
            description = "İlk sürüm",
            photoBase64 = "https://images.unsplash.com/photo-1001?w=900",
            styleTag = "minimal",
            season = "yaz",
            minTempC = 20,
            maxTempC = 32,
            gender = "erkek"
        )
        val v2Row = fsDocJson(
            outfitId = "v2_item",
            title = "Sürüm 2",
            description = "Güncel sürüm",
            photoBase64 = "https://images.unsplash.com/photo-1002?w=900",
            styleTag = "smart_casual",
            season = "sonbahar",
            minTempC = 12,
            maxTempC = 22,
            gender = "kadin"
        )
        val v1Live = CuratedLookbookService.parseCuratedOutfitsRunQueryResponse("[$v1Row]")
        val v2Live = CuratedLookbookService.parseCuratedOutfitsRunQueryResponse("[$v2Row]")

        // 1. Matching version -> NO runQuery, persistent cache returned regardless of age (no TTL)
        CuratedLookbookService.resetSessionStateForTesting()
        var cachedStore: CuratedCachePayload? = CuratedCachePayload(
            fetchedAtMs = 1_000L,
            hasLiveSync = true,
            items = v1Live.items,
            catalogVersion = 3L
        )
        var metaCalls = 0
        var runQueryCalls = 0
        val sameVerResult = CuratedLookbookService.syncCatalog(
            readCache = { cachedStore },
            writeCache = { cachedStore = it },
            fetchMeta = { metaCalls++; CuratedCatalogMetaResult(MetaFetchStatus.OK, 3L) },
            fetchLiveOutfits = { runQueryCalls++; v2Live },
            nowProvider = { 1_000L + 30L * 24L * 60L * 60L * 1000L } // 30 days later: still no TTL expiry
        )
        assertEquals(1, metaCalls)
        assertEquals(0, runQueryCalls)
        assertEquals(LookbookCatalogOrigin.CACHE, sameVerResult.origin)
        assertEquals("v1_item", sameVerResult.items.first().id)
        assertEquals(3L, sameVerResult.catalogVersion)
        assertTrue(CuratedLookbookService.metaCheckedThisSession)

        // 2. Session lock: subsequent calls (e.g. tab switch) do NOT re-query meta or runQuery
        val tabSwitchResult = CuratedLookbookService.syncCatalog(
            readCache = { cachedStore },
            writeCache = { cachedStore = it },
            fetchMeta = { metaCalls++; CuratedCatalogMetaResult(MetaFetchStatus.OK, 99L) },
            fetchLiveOutfits = { runQueryCalls++; v2Live }
        )
        assertEquals(1, metaCalls)
        assertEquals(0, runQueryCalls)
        assertEquals(LookbookCatalogOrigin.CACHE, tabSwitchResult.origin)
        assertEquals("v1_item", tabSwitchResult.items.first().id)

        // 3. Different version -> calls runQuery once, updates cache with new catalogVersion
        CuratedLookbookService.resetSessionStateForTesting()
        metaCalls = 0
        runQueryCalls = 0
        val updatedResult = CuratedLookbookService.syncCatalog(
            readCache = { cachedStore },
            writeCache = { cachedStore = it },
            fetchMeta = { metaCalls++; CuratedCatalogMetaResult(MetaFetchStatus.OK, 4L) },
            fetchLiveOutfits = { runQueryCalls++; v2Live },
            nowProvider = { 50_000L }
        )
        assertEquals(1, metaCalls)
        assertEquals(1, runQueryCalls)
        assertEquals(LookbookCatalogOrigin.LIVE, updatedResult.origin)
        assertEquals("v2_item", updatedResult.items.first().id)
        assertEquals(4L, updatedResult.catalogVersion)
        assertEquals(4L, cachedStore?.catalogVersion)
        assertTrue(CuratedLookbookService.metaCheckedThisSession)

        // 4. 404 with existing live cache -> skips runQuery, reuses local cache, locks session
        CuratedLookbookService.resetSessionStateForTesting()
        metaCalls = 0
        runQueryCalls = 0
        val notFoundWithCache = CuratedLookbookService.syncCatalog(
            readCache = { cachedStore },
            writeCache = { cachedStore = it },
            fetchMeta = { metaCalls++; CuratedCatalogMetaResult(MetaFetchStatus.NOT_FOUND) },
            fetchLiveOutfits = { runQueryCalls++; v1Live }
        )
        assertEquals(1, metaCalls)
        assertEquals(0, runQueryCalls)
        assertEquals(LookbookCatalogOrigin.CACHE, notFoundWithCache.origin)
        assertEquals("v2_item", notFoundWithCache.items.first().id)
        assertTrue(CuratedLookbookService.metaCheckedThisSession)

        // 5. 404 with NO local live cache -> runs runQuery once and persists with catalogVersion = 0
        CuratedLookbookService.resetSessionStateForTesting()
        cachedStore = null
        metaCalls = 0
        runQueryCalls = 0
        val notFoundNoCache = CuratedLookbookService.syncCatalog(
            readCache = { cachedStore },
            writeCache = { cachedStore = it },
            fetchMeta = { metaCalls++; CuratedCatalogMetaResult(MetaFetchStatus.NOT_FOUND) },
            fetchLiveOutfits = { runQueryCalls++; v1Live },
            nowProvider = { 70_000L }
        )
        assertEquals(1, metaCalls)
        assertEquals(1, runQueryCalls)
        assertEquals(LookbookCatalogOrigin.LIVE, notFoundNoCache.origin)
        assertEquals(0L, notFoundNoCache.catalogVersion)
        assertEquals(0L, cachedStore?.catalogVersion)
        assertTrue(CuratedLookbookService.metaCheckedThisSession)

        // 6. Offline / 429 / error -> never overwrites existing cache, does NOT lock session, retries next time
        CuratedLookbookService.resetSessionStateForTesting()
        cachedStore = CuratedCachePayload(fetchedAtMs = 70_000L, hasLiveSync = true, items = v1Live.items, catalogVersion = 1L)
        metaCalls = 0
        runQueryCalls = 0
        var writeCalls = 0
        val offlineMetaResult = CuratedLookbookService.syncCatalog(
            readCache = { cachedStore },
            writeCache = { writeCalls++; cachedStore = it },
            fetchMeta = { metaCalls++; CuratedCatalogMetaResult(MetaFetchStatus.ERROR) },
            fetchLiveOutfits = { runQueryCalls++; v2Live }
        )
        assertEquals(1, metaCalls)
        assertEquals(0, runQueryCalls)
        assertEquals(0, writeCalls)
        assertEquals(LookbookCatalogOrigin.CACHE, offlineMetaResult.origin)
        assertEquals("v1_item", offlineMetaResult.items.first().id)
        assertFalse("Failed meta check must allow retry in the same session", CuratedLookbookService.metaCheckedThisSession)

        // Retry after coming back online (meta OK v2, but runQuery fails with 429 -> still preserves cache & allows retry)
        val failedQueryResult = CuratedLookbookService.syncCatalog(
            readCache = { cachedStore },
            writeCache = { writeCalls++; cachedStore = it },
            fetchMeta = { metaCalls++; CuratedCatalogMetaResult(MetaFetchStatus.OK, 2L) },
            fetchLiveOutfits = { runQueryCalls++; null }
        )
        assertEquals(2, metaCalls)
        assertEquals(1, runQueryCalls)
        assertEquals(0, writeCalls)
        assertEquals(LookbookCatalogOrigin.CACHE, failedQueryResult.origin)
        assertEquals("v1_item", failedQueryResult.items.first().id)
        assertFalse(CuratedLookbookService.metaCheckedThisSession)

        // Third attempt succeeds -> updates cache to v2 and locks session
        val recoveredResult = CuratedLookbookService.syncCatalog(
            readCache = { cachedStore },
            writeCache = { writeCalls++; cachedStore = it },
            fetchMeta = { metaCalls++; CuratedCatalogMetaResult(MetaFetchStatus.OK, 2L) },
            fetchLiveOutfits = { runQueryCalls++; v2Live },
            nowProvider = { 80_000L }
        )
        assertEquals(3, metaCalls)
        assertEquals(2, runQueryCalls)
        assertEquals(1, writeCalls)
        assertEquals(LookbookCatalogOrigin.LIVE, recoveredResult.origin)
        assertEquals("v2_item", recoveredResult.items.first().id)
        assertEquals(2L, cachedStore?.catalogVersion)
        assertTrue(CuratedLookbookService.metaCheckedThisSession)

        // 7. Intentionally empty live cache (hasLiveSync=true, items=emptyList) -> NO runQuery on equal version or 404
        CuratedLookbookService.resetSessionStateForTesting()
        val emptyLiveCache = CuratedCachePayload(
            fetchedAtMs = 90_000L,
            hasLiveSync = true,
            items = emptyList(),
            catalogVersion = 5L
        )
        metaCalls = 0
        runQueryCalls = 0
        val emptySameVer = CuratedLookbookService.syncCatalog(
            readCache = { emptyLiveCache },
            writeCache = { writeCalls++ },
            fetchMeta = { metaCalls++; CuratedCatalogMetaResult(MetaFetchStatus.OK, 5L) },
            fetchLiveOutfits = { runQueryCalls++; v1Live }
        )
        assertEquals(1, metaCalls)
        assertEquals(0, runQueryCalls)
        assertEquals(LookbookCatalogOrigin.CACHE, emptySameVer.origin)
        assertTrue(emptySameVer.items.isEmpty())
        assertTrue(CuratedLookbookService.metaCheckedThisSession)

        CuratedLookbookService.resetSessionStateForTesting()
        metaCalls = 0
        runQueryCalls = 0
        val emptyOn404 = CuratedLookbookService.syncCatalog(
            readCache = { emptyLiveCache },
            writeCache = { writeCalls++ },
            fetchMeta = { metaCalls++; CuratedCatalogMetaResult(MetaFetchStatus.NOT_FOUND) },
            fetchLiveOutfits = { runQueryCalls++; v1Live }
        )
        assertEquals(1, metaCalls)
        assertEquals(0, runQueryCalls)
        assertEquals(LookbookCatalogOrigin.CACHE, emptyOn404.origin)
        assertTrue(emptyOn404.items.isEmpty())
        assertTrue(CuratedLookbookService.metaCheckedThisSession)

        // 8. Malformed [{"document":null}] response does NOT overwrite existing healthy cache
        CuratedLookbookService.resetSessionStateForTesting()
        cachedStore = CuratedCachePayload(fetchedAtMs = 90_000L, hasLiveSync = true, items = v1Live.items, catalogVersion = 1L)
        writeCalls = 0
        val parsedNullDoc = CuratedLookbookService.parseCuratedOutfitsRunQueryResponse("""[{"document":null}]""")
        val nullDocSync = CuratedLookbookService.syncCatalog(
            readCache = { cachedStore },
            writeCache = { writeCalls++; cachedStore = it },
            fetchMeta = { CuratedCatalogMetaResult(MetaFetchStatus.OK, 2L) },
            fetchLiveOutfits = { if (parsedNullDoc.validResponse) parsedNullDoc else null }
        )
        assertEquals(0, writeCalls)
        assertEquals(LookbookCatalogOrigin.CACHE, nullDocSync.origin)
        assertEquals("v1_item", nullDocSync.items.first().id)
        assertFalse(CuratedLookbookService.metaCheckedThisSession)
    }

    // ==================== PART 2: HARD VETO & DIVERSITY ENGINE TESTS ====================

    @Test
    fun hardVeto_blocksAllNonsensicalFormalityWeatherSeasonLayerColorAndPatternCombos() {
        val tee = garment("t1", "Beyaz Tişört", ClothingCategory.TOP, ClothingSubCategory.TSHIRT, StyleTag.CASUAL, listOf(Season.ALL), GarmentColor.WHITE)
        val formalShirt = garment("t2", "Klasik Beyaz Gömlek", ClothingCategory.TOP, ClothingSubCategory.SHIRT, StyleTag.FORMAL, listOf(Season.ALL), GarmentColor.WHITE)
        val hoodie = garment("t3", "Siyah Hoodie", ClothingCategory.TOP, ClothingSubCategory.HOODIE, StyleTag.SPORT, listOf(Season.AUTUMN, Season.WINTER), GarmentColor.BLACK)
        val cardigan = garment("t4", "Bej Hırka", ClothingCategory.TOP, ClothingSubCategory.CARDIGAN, StyleTag.CASUAL, listOf(Season.AUTUMN), GarmentColor.BEIGE)
        val tank = garment("t5", "Askılı Atlet", ClothingCategory.TOP, ClothingSubCategory.TANK, StyleTag.CASUAL, listOf(Season.SUMMER), GarmentColor.WHITE)
        val sweater = garment("t6", "Yün Kazak", ClothingCategory.TOP, ClothingSubCategory.SWEATER, StyleTag.CASUAL, listOf(Season.WINTER), GarmentColor.NAVY)

        val sweats = garment("b1", "Gri Eşofman Altı", ClothingCategory.BOTTOM, ClothingSubCategory.SWEATPANTS, StyleTag.SPORT, listOf(Season.ALL), GarmentColor.GRAY)
        val dressPants = garment("b2", "Siyah Kumaş Pantolon", ClothingCategory.BOTTOM, ClothingSubCategory.PANTS, StyleTag.FORMAL, listOf(Season.ALL), GarmentColor.BLACK)
        val shorts = garment("b3", "Yazlık Şort", ClothingCategory.BOTTOM, ClothingSubCategory.SHORTS, StyleTag.CASUAL, listOf(Season.SUMMER), GarmentColor.BEIGE)
        val jeans = garment("b4", "Lacivert Jean", ClothingCategory.BOTTOM, ClothingSubCategory.JEANS, StyleTag.CASUAL, listOf(Season.ALL), GarmentColor.DENIM)

        val blazer = garment("o1", "Lacivert Blazer", ClothingCategory.OUTERWEAR, ClothingSubCategory.BLAZER, StyleTag.SMART, listOf(Season.AUTUMN), GarmentColor.NAVY)
        val coat = garment("o2", "Kışlık Kaban", ClothingCategory.OUTERWEAR, ClothingSubCategory.COAT, StyleTag.SMART, listOf(Season.WINTER), GarmentColor.BLACK)
        val jacket = garment("o3", "Siyah Ceket", ClothingCategory.OUTERWEAR, ClothingSubCategory.JACKET, StyleTag.CASUAL, listOf(Season.AUTUMN), GarmentColor.BLACK)

        val loafer = garment("s1", "Siyah Loafer", ClothingCategory.SHOES, ClothingSubCategory.LOAFER, StyleTag.FORMAL, listOf(Season.ALL), GarmentColor.BLACK)
        val heels = garment("s2", "Topuklu Ayakkabı", ClothingCategory.SHOES, ClothingSubCategory.HEELS, StyleTag.FORMAL, listOf(Season.ALL), GarmentColor.BLACK)
        val runningShoe = garment("s3", "Koşu Ayakkabısı", ClothingCategory.SHOES, ClothingSubCategory.SNEAKER, StyleTag.SPORT, listOf(Season.ALL), GarmentColor.WHITE)
        val slipper = garment("s4", "Plaj Terliği", ClothingCategory.SHOES, ClothingSubCategory.SLIPPER, StyleTag.CASUAL, listOf(Season.SUMMER), GarmentColor.WHITE)
        val sneaker = garment("s5", "Beyaz Deri Sneaker", ClothingCategory.SHOES, ClothingSubCategory.SNEAKER, StyleTag.CASUAL, listOf(Season.ALL), GarmentColor.WHITE)
        val boot = garment("s6", "Kışlık Bot", ClothingCategory.SHOES, ClothingSubCategory.BOOT, StyleTag.CASUAL, listOf(Season.WINTER), GarmentColor.BLACK)

        val dress = garment("u1", "Siyah Midi Elbise", ClothingCategory.SUIT, ClothingSubCategory.DRESS, StyleTag.SMART, listOf(Season.SPRING, Season.SUMMER), GarmentColor.BLACK)

        // Formality clashes
        assertEquals(OutfitVetoReason.FORMALITY_CLASH, OutfitRecommendationEngine.findOutfitVetoReason(listOf(tee, sweats, blazer), WeatherCondition.COOL))
        assertEquals(OutfitVetoReason.FORMALITY_CLASH, OutfitRecommendationEngine.findOutfitVetoReason(listOf(formalShirt, sweats), WeatherCondition.COOL))
        assertEquals(OutfitVetoReason.FORMALITY_CLASH, OutfitRecommendationEngine.findOutfitVetoReason(listOf(tee, sweats, loafer), WeatherCondition.COOL))
        assertEquals(OutfitVetoReason.FORMALITY_CLASH, OutfitRecommendationEngine.findOutfitVetoReason(listOf(tee, sweats, heels), WeatherCondition.COOL))
        assertEquals(OutfitVetoReason.FORMALITY_CLASH, OutfitRecommendationEngine.findOutfitVetoReason(listOf(formalShirt, dressPants, runningShoe), WeatherCondition.COOL))
        assertEquals(OutfitVetoReason.FORMALITY_CLASH, OutfitRecommendationEngine.findOutfitVetoReason(listOf(formalShirt, dressPants, slipper), WeatherCondition.WARM))
        assertEquals(OutfitVetoReason.FORMALITY_CLASH, OutfitRecommendationEngine.findOutfitVetoReason(listOf(hoodie, dressPants, sneaker), WeatherCondition.COOL))

        // Opposite season & weather mismatches
        assertEquals(OutfitVetoReason.SEASON_CLASH, OutfitRecommendationEngine.findOutfitVetoReason(listOf(tee, shorts, coat), WeatherCondition.COOL))
        assertEquals(OutfitVetoReason.WEATHER_MISMATCH, OutfitRecommendationEngine.findOutfitVetoReason(listOf(sweater, jeans, boot), WeatherCondition.HOT))
        assertEquals(OutfitVetoReason.WEATHER_MISMATCH, OutfitRecommendationEngine.findOutfitVetoReason(listOf(tee, jeans, coat), WeatherCondition.HOT))
        assertEquals(OutfitVetoReason.WEATHER_MISMATCH, OutfitRecommendationEngine.findOutfitVetoReason(listOf(tank, shorts, slipper), WeatherCondition.COLD))
        assertEquals(OutfitVetoReason.WEATHER_MISMATCH, OutfitRecommendationEngine.findOutfitVetoReason(listOf(tee, jeans, sneaker), WeatherCondition.COLD))

        // Category & layering conflicts
        assertEquals(OutfitVetoReason.CATEGORY_CONFLICT, OutfitRecommendationEngine.findOutfitVetoReason(listOf(tee, jeans, jacket, coat), WeatherCondition.COLD))
        assertEquals(OutfitVetoReason.CATEGORY_CONFLICT, OutfitRecommendationEngine.findOutfitVetoReason(listOf(tee, jeans, sneaker, boot), WeatherCondition.COOL))
        assertEquals(OutfitVetoReason.CATEGORY_CONFLICT, OutfitRecommendationEngine.findOutfitVetoReason(listOf(dress, jeans, heels), WeatherCondition.WARM))
        assertEquals(OutfitVetoReason.CATEGORY_CONFLICT, OutfitRecommendationEngine.findOutfitVetoReason(listOf(dress, tee, heels), WeatherCondition.WARM))
        assertEquals(OutfitVetoReason.UNLAYERED_OPEN_LAYER, OutfitRecommendationEngine.findOutfitVetoReason(listOf(cardigan, jeans, sneaker), WeatherCondition.COOL))
        assertEquals(OutfitVetoReason.UNLAYERED_OPEN_LAYER, OutfitRecommendationEngine.findOutfitVetoReason(listOf(blazer, jeans, sneaker), WeatherCondition.COOL))

        // Valid layered cardigan over tee passes!
        assertNull(OutfitRecommendationEngine.findOutfitVetoReason(listOf(tee, cardigan, jeans, sneaker), WeatherCondition.COOL))

        // Color chaos: 3+ vivid colors OR 2 clashing vivid colors
        val redTop = garment("c1", "Kırmızı Tişört", ClothingCategory.TOP, ClothingSubCategory.TSHIRT, color = GarmentColor.RED)
        val greenBot = garment("c2", "Yeşil Pantolon", ClothingCategory.BOTTOM, ClothingSubCategory.PANTS, color = GarmentColor.GREEN)
        val yellowShoe = garment("c3", "Sarı Sneaker", ClothingCategory.SHOES, ClothingSubCategory.SNEAKER, color = GarmentColor.YELLOW)
        val cobaltBot = garment("c4", "Saks Mavi Pantolon", ClothingCategory.BOTTOM, ClothingSubCategory.PANTS, color = GarmentColor.COBALT)
        assertEquals(OutfitVetoReason.COLOR_CHAOS, OutfitRecommendationEngine.findOutfitVetoReason(listOf(redTop, cobaltBot, yellowShoe), WeatherCondition.WARM))
        assertEquals(OutfitVetoReason.COLOR_CHAOS, OutfitRecommendationEngine.findOutfitVetoReason(listOf(redTop, greenBot, sneaker), WeatherCondition.WARM))

        // Pattern clash: 2+ patterned items (including Turkish uppercase ÇİZGİLİ)
        val plaidShirt = garment("p1", "EKOSE GÖMLEK", ClothingCategory.TOP, ClothingSubCategory.SHIRT, color = GarmentColor.NAVY)
        val stripedPants = garment("p2", "ÇİZGİLİ PANTOLON", ClothingCategory.BOTTOM, ClothingSubCategory.PANTS, color = GarmentColor.BLACK)
        assertEquals(OutfitVetoReason.PATTERN_CLASH, OutfitRecommendationEngine.findOutfitVetoReason(listOf(plaidShirt, stripedPants, sneaker), WeatherCondition.WARM))

        // Harmonious 3-shade same-family earth/green tones MUST NOT be falsely vetoed as COLOR_CHAOS
        val oliveTee = garment("g1", "Haki Tişört", ClothingCategory.TOP, ClothingSubCategory.TSHIRT, color = GarmentColor.OLIVE)
        val sagePants = garment("g2", "Adaçayı Pantolon", ClothingCategory.BOTTOM, ClothingSubCategory.CHINO, color = GarmentColor.SAGE)
        val forestShoe = garment("g3", "Orman Sneaker", ClothingCategory.SHOES, ClothingSubCategory.SNEAKER, color = GarmentColor.FOREST)
        assertNull(OutfitRecommendationEngine.findOutfitVetoReason(listOf(oliveTee, sagePants, forestShoe), WeatherCondition.WARM))
    }

    @Test
    fun weatherVetoNeverBypassedAndStratifiedPoolFindsValidMatch() {
        // 1. Bare T-shirt + Jeans in COLD must NEVER be returned by suggestOutfits or suggestMoodOutfit
        val coldTeeCloset = listOf(
            garment("ct1", "Beyaz Tişört", ClothingCategory.TOP, ClothingSubCategory.TSHIRT, StyleTag.CASUAL, listOf(Season.ALL), GarmentColor.WHITE),
            garment("cb1", "Lacivert Jean", ClothingCategory.BOTTOM, ClothingSubCategory.JEANS, StyleTag.CASUAL, listOf(Season.ALL), GarmentColor.DENIM)
        )
        assertTrue(
            OutfitRecommendationEngine.suggestOutfits(coldTeeCloset, WeatherCondition.COLD, "Bugün", mutableListOf(), mutableSetOf()).isEmpty()
        )
        assertNull(
            OutfitRecommendationEngine.suggestMoodOutfit(coldTeeCloset, OutfitRecommendationEngine.OutfitMood.CHILL, WeatherCondition.COLD)
        )

        // 2. Hoodie + Jeans in HOT must NEVER be returned
        val hotHoodieCloset = listOf(
            garment("ht1", "Siyah Hoodie", ClothingCategory.TOP, ClothingSubCategory.HOODIE, StyleTag.CASUAL, listOf(Season.ALL), GarmentColor.BLACK),
            garment("hb1", "Lacivert Jean", ClothingCategory.BOTTOM, ClothingSubCategory.JEANS, StyleTag.CASUAL, listOf(Season.ALL), GarmentColor.DENIM)
        )
        assertTrue(
            OutfitRecommendationEngine.suggestOutfits(hotHoodieCloset, WeatherCondition.HOT, "Bugün", mutableListOf(), mutableSetOf()).isEmpty()
        )
        assertNull(
            OutfitRecommendationEngine.suggestMoodOutfit(hotHoodieCloset, OutfitRecommendationEngine.OutfitMood.CHILL, WeatherCondition.HOT)
        )

        // 3. Stratified pool: 12 formal shirts + 1 casual tee + 1 sweatpants -> MUST still find valid casual tee + sweatpants!
        val manyFormalPlusOneCasual = (1..12).map { idx ->
            garment("fs_$idx", "Klasik Gömlek $idx", ClothingCategory.TOP, ClothingSubCategory.SHIRT, StyleTag.FORMAL, listOf(Season.ALL), GarmentColor.WHITE)
        } + listOf(
            garment("cas_tee", "Gri Tişört", ClothingCategory.TOP, ClothingSubCategory.TSHIRT, StyleTag.CASUAL, listOf(Season.ALL), GarmentColor.GRAY),
            garment("sw_bot", "Siyah Eşofman Altı", ClothingCategory.BOTTOM, ClothingSubCategory.SWEATPANTS, StyleTag.SPORT, listOf(Season.ALL), GarmentColor.BLACK)
        )
        val picks = OutfitRecommendationEngine.suggestOutfits(manyFormalPlusOneCasual, WeatherCondition.COOL, "Bugün", mutableListOf(), mutableSetOf())
        assertEquals(1, picks.size)
        assertTrue(picks.first().items.any { it.id == "cas_tee" } && picks.first().items.any { it.id == "sw_bot" })

        // 4. Two dresses only -> diagnosis reports SHOES missing (not TOP/BOTTOM)
        val dressOnlyCloset = listOf(
            garment("d1", "Siyah Elbise", ClothingCategory.SUIT, ClothingSubCategory.DRESS, StyleTag.SMART, listOf(Season.ALL), GarmentColor.BLACK),
            garment("d2", "Lacivert Elbise", ClothingCategory.SUIT, ClothingSubCategory.DRESS, StyleTag.SMART, listOf(Season.ALL), GarmentColor.NAVY)
        )
        val dressDiag = OutfitRecommendationEngine.diagnoseMissingPieces(dressOnlyCloset, WeatherCondition.WARM, null, AppLanguage.TR)
        assertTrue(dressDiag.missingCategories.contains(ClothingCategory.SHOES))
    }

    @Test
    fun noForcedNonsensicalFallback_returnsEmptyAndProvidesClearTrEnDiagnosis() {
        val brokenCloset = listOf(
            garment("x1", "Gri Eşofman Altı", ClothingCategory.BOTTOM, ClothingSubCategory.SWEATPANTS, StyleTag.SPORT, listOf(Season.ALL), GarmentColor.GRAY),
            garment("x2", "Lacivert Blazer", ClothingCategory.OUTERWEAR, ClothingSubCategory.BLAZER, StyleTag.FORMAL, listOf(Season.ALL), GarmentColor.NAVY),
            garment("x3", "Siyah Loafer", ClothingCategory.SHOES, ClothingSubCategory.LOAFER, StyleTag.FORMAL, listOf(Season.ALL), GarmentColor.BLACK)
        )
        val daily = OutfitRecommendationEngine.suggestOutfits(
            items = brokenCloset,
            weather = WeatherCondition.COOL,
            targetDayLabel = "Bugün",
            recentSignatures = mutableListOf(),
            lastUsedPrimaryIds = mutableSetOf(),
            count = 3,
            lang = AppLanguage.TR
        )
        assertTrue("Must NEVER force nonsensical fallback outfit", daily.isEmpty())
        assertNull(OutfitRecommendationEngine.suggestMoodOutfit(brokenCloset, OutfitRecommendationEngine.OutfitMood.CHILL, WeatherCondition.COOL))

        val diagTr = OutfitRecommendationEngine.diagnoseMissingPieces(brokenCloset, WeatherCondition.COOL, null, AppLanguage.TR)
        val diagEn = OutfitRecommendationEngine.diagnoseMissingPieces(brokenCloset, WeatherCondition.COOL, null, AppLanguage.EN)
        assertTrue(diagTr.title.isNotBlank() && diagTr.message.isNotBlank())
        assertTrue(diagEn.title.isNotBlank() && diagEn.message.isNotBlank())
        assertTrue(diagTr.missingCategories.contains(ClothingCategory.TOP))

        val winterOnlyCloset = listOf(
            garment("w1", "Kalın Yün Kazak", ClothingCategory.TOP, ClothingSubCategory.SWEATER, StyleTag.CASUAL, listOf(Season.WINTER), GarmentColor.BLACK),
            garment("w2", "Kışlık Kaban", ClothingCategory.OUTERWEAR, ClothingSubCategory.COAT, StyleTag.SMART, listOf(Season.WINTER), GarmentColor.CAMEL),
            garment("w3", "Kışlık Yün Pantolon", ClothingCategory.BOTTOM, ClothingSubCategory.PANTS, StyleTag.CASUAL, listOf(Season.WINTER), GarmentColor.CHARCOAL)
        )
        val hotPicks = OutfitRecommendationEngine.suggestOutfits(
            items = winterOnlyCloset,
            weather = WeatherCondition.HOT,
            targetDayLabel = "Bugün",
            recentSignatures = mutableListOf(),
            lastUsedPrimaryIds = mutableSetOf(),
            count = 3
        )
        assertTrue("Must never recommend winter-only wool coat/sweater in HOT weather", hotPicks.isEmpty())
    }

    @Test
    fun diverseTemplatesAndAntiRepetition_generatesDistinctTemplatesAndCleanNotes() {
        val richCloset = listOf(
            garment("t_tee", "Beyaz Basic Tişört", ClothingCategory.TOP, ClothingSubCategory.TSHIRT, StyleTag.CASUAL, listOf(Season.ALL), GarmentColor.WHITE),
            garment("t_shirt", "Açık Mavi Oxford Gömlek", ClothingCategory.TOP, ClothingSubCategory.SHIRT, StyleTag.SMART, listOf(Season.ALL), GarmentColor.ICE_BLUE),
            garment("t_hoodie", "Antrasit Hoodie", ClothingCategory.TOP, ClothingSubCategory.HOODIE, StyleTag.CASUAL, listOf(Season.AUTUMN, Season.WINTER), GarmentColor.CHARCOAL),
            garment("t_cardigan", "Bej Hırka", ClothingCategory.TOP, ClothingSubCategory.CARDIGAN, StyleTag.CASUAL, listOf(Season.AUTUMN, Season.SPRING), GarmentColor.BEIGE),
            garment("b_jeans", "Lacivert Jean", ClothingCategory.BOTTOM, ClothingSubCategory.JEANS, StyleTag.CASUAL, listOf(Season.ALL), GarmentColor.DENIM),
            garment("b_chino", "Kum Beji Chino", ClothingCategory.BOTTOM, ClothingSubCategory.CHINO, StyleTag.SMART, listOf(Season.ALL), GarmentColor.SAND),
            garment("b_cargo", "Haki Kargo", ClothingCategory.BOTTOM, ClothingSubCategory.CARGO, StyleTag.CASUAL, listOf(Season.ALL), GarmentColor.OLIVE),
            garment("b_pants", "Siyah Kumaş Pantolon", ClothingCategory.BOTTOM, ClothingSubCategory.PANTS, StyleTag.FORMAL, listOf(Season.ALL), GarmentColor.BLACK),
            garment("o_blazer", "Siyah Blazer", ClothingCategory.OUTERWEAR, ClothingSubCategory.BLAZER, StyleTag.SMART, listOf(Season.AUTUMN, Season.SPRING), GarmentColor.BLACK),
            garment("o_jacket", "Kahve Ceket", ClothingCategory.OUTERWEAR, ClothingSubCategory.JACKET, StyleTag.CASUAL, listOf(Season.AUTUMN, Season.WINTER), GarmentColor.BROWN),
            garment("s_sneaker", "Beyaz Sneaker", ClothingCategory.SHOES, ClothingSubCategory.SNEAKER, StyleTag.CASUAL, listOf(Season.ALL), GarmentColor.WHITE),
            garment("s_loafer", "Siyah Loafer", ClothingCategory.SHOES, ClothingSubCategory.LOAFER, StyleTag.FORMAL, listOf(Season.ALL), GarmentColor.BLACK)
        )

        val recent = mutableListOf<String>()
        val lastPrimary = mutableSetOf<String>()
        val batchTr = OutfitRecommendationEngine.suggestOutfits(
            items = richCloset,
            weather = WeatherCondition.COOL,
            targetDayLabel = "Bugün",
            recentSignatures = recent,
            lastUsedPrimaryIds = lastPrimary,
            count = 3,
            lang = AppLanguage.TR
        )

        assertEquals(3, batchTr.size)
        batchTr.forEach { sug ->
            assertNull("Suggested outfit violated veto rule: ${sug.items.map { it.name }}", OutfitRecommendationEngine.findOutfitVetoReason(sug.items, WeatherCondition.COOL))
            assertTrue(sug.harmonyNote.isNotBlank())
            assertTrue(sug.harmonyScore in 50..98)
        }

        val tbKeys = batchTr.map { s ->
            val tops = s.items.filter { it.category == ClothingCategory.TOP }.map { it.id }.sorted().joinToString(",")
            val bot = s.items.firstOrNull { it.category == ClothingCategory.BOTTOM }?.id.orEmpty()
            "$tops|$bot"
        }.toSet()
        assertEquals("Expected 3 distinct top+bottom pairs", 3, tbKeys.size)

        val distinctTemplates = batchTr.map { it.styleTemplate }.toSet()
        assertTrue("Expected >= 2 distinct style templates, got $distinctTemplates", distinctTemplates.size >= 2)
        assertTrue(batchTr.any { it.styleTemplate == OutfitStyleTemplate.LAYERED || it.items.size >= 3 })

        val batchEn = OutfitRecommendationEngine.suggestOutfits(
            items = richCloset,
            weather = WeatherCondition.COOL,
            targetDayLabel = "Today",
            recentSignatures = mutableListOf(),
            lastUsedPrimaryIds = mutableSetOf(),
            count = 3,
            lang = AppLanguage.EN
        )
        assertEquals(3, batchEn.size)
        assertTrue(batchEn.all { it.title.contains("Today") && it.harmonyNote.isNotBlank() })
    }

    @Test
    fun swipeHistory_matchesBetweenBuiltinShortIdsAndLiveSourceIdsAndExcludesStale() {
        val builtinLook = LookbookCatalog.ALL_LOOKS.first { it.id == "tr_m1" }
        val liveSeedDoc = fsDocJson(
            outfitId = "seed_tr_m1",
            title = builtinLook.trTitle,
            description = builtinLook.trTip,
            photoBase64 = builtinLook.imageUrl,
            styleTag = "streetwear",
            season = "yaz",
            minTempC = 22,
            maxTempC = 34,
            gender = "erkek",
            extraFieldsJson = "\"sourceId\":{\"stringValue\":\"tr_m1\"}"
        )
        val liveParsed = CuratedLookbookService.parseCuratedOutfitsRunQueryResponse("[$liveSeedDoc]").items

        // 1. Offline like stored as short ID "tr_m1" matches live item "seed_tr_m1" via sourceId
        val likedShort = setOf("tr_m1", "deleted_legacy_id")
        val matchedLive = CuratedLookbookService.filterLooksMatchingIds(liveParsed, likedShort)
        assertEquals(1, matchedLive.size)
        assertEquals("seed_tr_m1", matchedLive.first().id)

        // 2. Live like stored as "seed_tr_m1" matches builtin short item "tr_m1" offline
        val likedLive = setOf("seed_tr_m1")
        assertTrue(CuratedLookbookService.isLookInIdSet(builtinLook, likedLive))

        // 3. Clearing/resetting via live ID also removes short alias and vice-versa
        val (clearedLikes, clearedDislikes) = CuratedLookbookService.applyLookSwipeToSets(
            lookId = "seed_tr_m1",
            liked = null,
            allLooks = liveParsed,
            currentLiked = likedShort,
            currentDisliked = emptySet()
        )
        assertFalse(clearedLikes.contains("tr_m1"))
        assertFalse(clearedLikes.contains("seed_tr_m1"))
        assertTrue(clearedDislikes.isEmpty())
    }
}
