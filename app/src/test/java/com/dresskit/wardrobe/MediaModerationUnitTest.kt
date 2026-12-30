package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.MediaModerationClient
import com.dresskit.wardrobe.data.MediaModerationException
import com.dresskit.wardrobe.data.MediaModerationHttpResult
import com.dresskit.wardrobe.model.AppLanguage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class MediaModerationUnitTest {

    private val sampleThumb = "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA="

    @Test
    fun parseResponse_allowsOnlyExplicitTrueBoolean() {
        val ok = MediaModerationClient.parseModerationHttpResponse(
            httpCode = 200,
            rawBody = """{"allowed":true,"reason":"clean","provider":"gemini"}""",
            lang = AppLanguage.TR
        )
        assertTrue(ok.allowed)
        assertEquals("clean", ok.reason)
    }

    @Test
    fun policyRejections_failClosedWithExactTrAndEnMessages() {
        val policyReasons = listOf(
            "nudity",
            "violence",
            "hate_or_weapon",
            "child_safety",
            "graphic",
            "safety_blocked"
        )
        for (reason in policyReasons) {
            val tr = MediaModerationClient.parseModerationHttpResponse(
                httpCode = 200,
                rawBody = """{"allowed":false,"reason":"$reason"}""",
                lang = AppLanguage.TR
            )
            assertFalse("Expected blocked for $reason", tr.allowed)
            assertEquals("policy_rejected", tr.code)
            assertEquals(reason, tr.reason)
            assertEquals(
                "Bu görsel topluluk kurallarına aykırı içerik barındırdığı için yüklenemedi.",
                tr.message
            )

            val en = MediaModerationClient.parseModerationHttpResponse(
                httpCode = 200,
                rawBody = """{"allowed":false,"reason":"$reason"}""",
                lang = AppLanguage.EN
            )
            assertFalse(en.allowed)
            assertEquals("policy_rejected", en.code)
            assertEquals(
                "This media could not be uploaded because it violates our community guidelines.",
                en.message
            )
        }
    }

    @Test
    fun networkTimeoutHttpErrorsAndMalformedJson_failClosed() = runBlocking {
        val expectedTr =
            "Güvenlik kontrolü tamamlanamadığı için görsel yüklenemedi. İnternet bağlantını kontrol edip tekrar dene."
        val expectedEn =
            "Media could not be uploaded because the safety check could not be completed. Please check your connection and try again."

        val errorScenarios: List<Pair<String, () -> MediaModerationHttpResult>> = listOf(
            "network_io" to { MediaModerationHttpResult(0, "", IOException("offline")) },
            "timeout" to { MediaModerationHttpResult(0, "", SocketTimeoutException("timed out")) },
            "http_401" to { MediaModerationHttpResult(401, """{"allowed":false,"reason":"unauthorized"}""") },
            "http_429" to { MediaModerationHttpResult(429, """{"allowed":false,"reason":"rate_limited"}""") },
            "http_500" to { MediaModerationHttpResult(500, "Internal Server Error") },
            "http_503" to { MediaModerationHttpResult(503, """{"allowed":false,"reason":"service_unavailable"}""") },
            "empty_body" to { MediaModerationHttpResult(200, "") },
            "malformed_json" to { MediaModerationHttpResult(200, "{not-valid-json") },
            "missing_allowed_key" to { MediaModerationHttpResult(200, """{"ok":true}""") },
            "string_allowed_not_bool" to { MediaModerationHttpResult(200, """{"allowed":"true"}""") }
        )

        for ((label, responder) in errorScenarios) {
            try {
                MediaModerationClient.moderateImagesForCloudUpload(
                    images = listOf(sampleThumb),
                    contextTag = "post",
                    text = "kombin",
                    idToken = "valid.jwt.token",
                    lang = AppLanguage.TR,
                    skipSessionCache = true,
                    prepareImageImpl = { it },
                    httpExecutor = { _, _, _ -> responder() }
                )
                fail("Expected fail-closed exception for scenario: $label")
            } catch (ex: MediaModerationException) {
                assertEquals("Wrong code for $label", "service_unavailable", ex.code)
                assertEquals("Wrong TR message for $label", expectedTr, ex.message)
            }

            try {
                MediaModerationClient.moderateImagesForCloudUpload(
                    images = listOf(sampleThumb),
                    contextTag = "post",
                    idToken = "valid.jwt.token",
                    lang = AppLanguage.EN,
                    skipSessionCache = true,
                    prepareImageImpl = { it },
                    httpExecutor = { _, _, _ -> responder() }
                )
                fail("Expected EN fail-closed exception for scenario: $label")
            } catch (ex: MediaModerationException) {
                assertEquals("service_unavailable", ex.code)
                assertEquals(expectedEn, ex.message)
            }
        }
    }

    @Test
    fun missingOrBlankAuthToken_rejectedImmediatelyWithoutNetworkCall() = runBlocking {
        var httpCalled = false
        for (badToken in listOf("", "   ", "\n\t")) {
            try {
                MediaModerationClient.moderateImagesForCloudUpload(
                    images = listOf(sampleThumb),
                    contextTag = "avatar",
                    idToken = badToken,
                    lang = AppLanguage.TR,
                    skipSessionCache = true,
                    prepareImageImpl = { it },
                    httpExecutor = { _, _, _ ->
                        httpCalled = true
                        MediaModerationHttpResult(200, """{"allowed":true}""")
                    }
                )
                fail("Expected token rejection for '$badToken'")
            } catch (ex: MediaModerationException) {
                assertEquals("service_unavailable", ex.code)
                assertEquals("missing_auth_token", ex.reason)
            }
        }
        assertFalse("HTTP transport must never be invoked with missing token", httpCalled)
    }

    @Test
    fun max4ImagesPerBatch_chunksLargerListsAndEnforcesHardBatchLimit() = runBlocking {
        // Direct batch > 4 must fail closed
        try {
            MediaModerationClient.moderatePreparedBatchSync(
                preparedImages = List(5) { sampleThumb },
                contextTag = "post",
                idToken = "tok_123",
                httpExecutor = { _, _, _ -> MediaModerationHttpResult(200, """{"allowed":true}""") }
            )
            fail("Expected batch > 4 rejection")
        } catch (ex: MediaModerationException) {
            assertEquals("invalid_batch_size", ex.reason)
        }

        // High-level API chunks 6 images into batches of [4, 2]
        val batchSizes = mutableListOf<Int>()
        val statusUpdates = mutableListOf<String>()
        MediaModerationClient.moderateImagesForCloudUpload(
            images = List(6) { "$sampleThumb#$it" },
            contextTag = "showcase",
            text = "vitrin",
            idToken = "tok_123",
            lang = AppLanguage.TR,
            skipSessionCache = true,
            onStatus = { statusUpdates.add(it) },
            prepareImageImpl = { it },
            httpExecutor = { _, _, payloadJson ->
                val parsed = MediaModerationClient.parseStrictJsonObject(payloadJson)
                val imagesList = parsed?.get("images") as? List<*>
                batchSizes.add(imagesList?.size ?: -1)
                MediaModerationHttpResult(200, """{"allowed":true,"reason":"clean"}""")
            }
        )
        assertEquals(listOf(4, 2), batchSizes)
        assertEquals(listOf("İçerik güvenlik kontrolünden geçiriliyor..."), statusUpdates)
    }

    @Test
    fun videoSampleTimestamps_exact10_50_85PercentAndFailClosedOnExtractionError() = runBlocking {
        assertEquals(
            listOf(1_000_000L, 5_000_000L, 8_500_000L),
            MediaModerationClient.computeVideoSampleTimesUs(10_000L)
        )
        assertEquals(
            listOf(3_000_000L, 15_000_000L, 25_500_000L),
            MediaModerationClient.computeVideoSampleTimesUs(30_000L)
        )
        assertEquals(
            listOf(50_000L, 250_000L, 500_000L),
            MediaModerationClient.computeVideoSampleTimesUs(0L)
        )

        // Empty frame extraction MUST fail closed
        try {
            MediaModerationClient.moderateVideoForCloudUpload(
                videoFile = null,
                idToken = "tok_123",
                lang = AppLanguage.EN,
                extractFramesImpl = { _, _ -> emptyList() },
                httpExecutor = { _, _, _ -> MediaModerationHttpResult(200, """{"allowed":true}""") }
            )
            fail("Expected fail-closed when video frames cannot be extracted")
        } catch (ex: MediaModerationException) {
            assertEquals("video_frame_extraction_failed", ex.reason)
            assertEquals("service_unavailable", ex.code)
        }

        // 3 frames + poster sent in a single video_frames batch -> allowed when clean, blocked on nudity
        var capturedContext = ""
        var capturedCount = 0
        MediaModerationClient.moderateVideoForCloudUpload(
            videoFile = null,
            posterBase64 = sampleThumb,
            text = "video test",
            idToken = "tok_123",
            lang = AppLanguage.EN,
            extractFramesImpl = { _, _ -> List(4) { sampleThumb } },
            httpExecutor = { _, _, payloadJson ->
                val parsed = MediaModerationClient.parseStrictJsonObject(payloadJson)
                capturedContext = parsed?.get("context") as? String ?: ""
                capturedCount = (parsed?.get("images") as? List<*>)?.size ?: 0
                MediaModerationHttpResult(200, """{"allowed":true,"reason":"clean"}""")
            }
        )
        assertEquals("video_frames", capturedContext)
        assertEquals(4, capturedCount)

        // Policy rejection on video frames blocks upload
        try {
            MediaModerationClient.moderateVideoForCloudUpload(
                videoFile = null,
                idToken = "tok_123",
                lang = AppLanguage.TR,
                extractFramesImpl = { _, _ -> List(3) { sampleThumb } },
                httpExecutor = { _, _, _ -> MediaModerationHttpResult(200, """{"allowed":false,"reason":"nudity"}""") }
            )
            fail("Expected policy rejection for flagged video frame")
        } catch (ex: MediaModerationException) {
            assertEquals("policy_rejected", ex.code)
            assertEquals("nudity", ex.reason)
        }
    }

    @Test
    fun transient503AndNetworkErrors_retryOnceAfter800msAndSucceedOn200() = runBlocking {
        for (transientCode in listOf(502, 503, 504)) {
            var attempts = 0
            val sleeps = mutableListOf<Long>()
            MediaModerationClient.moderateImagesForCloudUpload(
                images = listOf(sampleThumb),
                contextTag = "post",
                idToken = "tok_retry_ok",
                lang = AppLanguage.TR,
                skipSessionCache = true,
                prepareImageImpl = { it },
                sleepImpl = { sleeps.add(it) },
                httpExecutor = { _, _, _ ->
                    attempts += 1
                    if (attempts == 1) {
                        MediaModerationHttpResult(transientCode, """{"allowed":false,"reason":"service_unavailable"}""")
                    } else {
                        MediaModerationHttpResult(200, """{"allowed":true,"reason":"clean","provider":"workers_ai"}""")
                    }
                }
            )
            assertEquals("Expected 2 attempts for HTTP $transientCode", 2, attempts)
            assertEquals("Expected single 800ms sleep for HTTP $transientCode", listOf(800L), sleeps)
        }

        // Transient network error -> 1 retry -> 200 OK
        var netAttempts = 0
        val netSleeps = mutableListOf<Long>()
        MediaModerationClient.moderateImagesForCloudUpload(
            images = listOf(sampleThumb),
            contextTag = "post",
            idToken = "tok_net_retry_ok",
            lang = AppLanguage.EN,
            skipSessionCache = true,
            prepareImageImpl = { it },
            sleepImpl = { netSleeps.add(it) },
            httpExecutor = { _, _, _ ->
                netAttempts += 1
                if (netAttempts == 1) {
                    MediaModerationHttpResult(0, "", IOException("connection reset"))
                } else {
                    MediaModerationHttpResult(200, """{"allowed":true,"reason":"clean","provider":"workers_ai"}""")
                }
            }
        )
        assertEquals(2, netAttempts)
        assertEquals(listOf(800L), netSleeps)
    }

    @Test
    fun transient503_doubleFailure_failsClosedAfterSingleRetry() = runBlocking {
        var attempts = 0
        val sleeps = mutableListOf<Long>()
        try {
            MediaModerationClient.moderateImagesForCloudUpload(
                images = listOf(sampleThumb),
                contextTag = "post",
                idToken = "tok_retry_fail",
                lang = AppLanguage.TR,
                skipSessionCache = true,
                prepareImageImpl = { it },
                sleepImpl = { sleeps.add(it) },
                httpExecutor = { _, _, _ ->
                    attempts += 1
                    MediaModerationHttpResult(503, """{"allowed":false,"reason":"service_unavailable"}""")
                }
            )
            fail("Expected fail-closed after second 503")
        } catch (ex: MediaModerationException) {
            assertEquals("service_unavailable", ex.code)
            assertEquals(503, ex.httpStatus)
            assertEquals(
                "Güvenlik kontrolü tamamlanamadığı için görsel yüklenemedi. İnternet bağlantını kontrol edip tekrar dene.",
                ex.message
            )
        }
        assertEquals(2, attempts)
        assertEquals(listOf(800L), sleeps)
    }

    @Test
    fun policyViolationAndNonTransientHttpErrors_neverRetry() = runBlocking {
        val nonRetryScenarios: List<Pair<String, MediaModerationHttpResult>> = listOf(
            "policy_nudity" to MediaModerationHttpResult(200, """{"allowed":false,"reason":"nudity"}"""),
            "http_400" to MediaModerationHttpResult(400, """{"allowed":false,"reason":"invalid_payload"}"""),
            "http_401" to MediaModerationHttpResult(401, """{"allowed":false,"reason":"unauthorized"}"""),
            "http_403" to MediaModerationHttpResult(403, """{"allowed":false,"reason":"forbidden_origin"}"""),
            "http_413" to MediaModerationHttpResult(413, """{"allowed":false,"reason":"payload_too_large"}"""),
            "http_429" to MediaModerationHttpResult(429, """{"allowed":false,"reason":"rate_limited"}""")
        )

        for ((label, response) in nonRetryScenarios) {
            var attempts = 0
            val sleeps = mutableListOf<Long>()
            try {
                MediaModerationClient.moderateImagesForCloudUpload(
                    images = listOf(sampleThumb),
                    contextTag = "post",
                    idToken = "tok_no_retry",
                    lang = AppLanguage.TR,
                    skipSessionCache = true,
                    prepareImageImpl = { it },
                    sleepImpl = { sleeps.add(it) },
                    httpExecutor = { _, _, _ ->
                        attempts += 1
                        response
                    }
                )
                fail("Expected immediate failure for $label")
            } catch (ex: MediaModerationException) {
                if (label == "policy_nudity") {
                    assertEquals("policy_rejected", ex.code)
                    assertEquals("nudity", ex.reason)
                } else {
                    assertEquals("service_unavailable", ex.code)
                }
            }
            assertEquals("Must NOT retry for $label", 1, attempts)
            assertTrue("Must NOT sleep for $label", sleeps.isEmpty())
        }
    }
}
