package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.AccountAuthService
import com.dresskit.wardrobe.data.LoginIdentifier
import com.dresskit.wardrobe.data.OtpPurpose
import com.dresskit.wardrobe.data.OtpSendResponse
import com.dresskit.wardrobe.data.PendingLoginSession
import com.dresskit.wardrobe.data.SignInOtpGateOutcome
import com.dresskit.wardrobe.model.AppLanguage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountAuthUnitTest {

    @Test
    fun parseLoginIdentifier_distinguishesEmailAndUsername() {
        val email = AccountAuthService.parseLoginIdentifier("  Kerem.Test@Example.COM ")
        assertEquals(LoginIdentifier.Email("kerem.test@example.com"), email)

        val plainUser = AccountAuthService.parseLoginIdentifier("kerem_style")
        assertEquals(LoginIdentifier.Username("kerem_style"), plainUser)

        val atUser = AccountAuthService.parseLoginIdentifier("@Kerem_Style")
        assertEquals(LoginIdentifier.Username("kerem_style"), atUser)

        val blank = AccountAuthService.parseLoginIdentifier("   ")
        assertEquals(LoginIdentifier.Invalid, blank)
    }

    @Test
    fun isValidEmail_acceptsValidAndRejectsInvalid() {
        assertTrue(AccountAuthService.isValidEmail("user@dolabim.app"))
        assertTrue(AccountAuthService.isValidEmail("first.last+1@sub.domain.co"))
        assertFalse(AccountAuthService.isValidEmail(""))
        assertFalse(AccountAuthService.isValidEmail("kerem_style"))
        assertFalse(AccountAuthService.isValidEmail("missing@tld"))
        assertFalse(AccountAuthService.isValidEmail("space in@email.com"))
    }

    @Test
    fun validatePassword_checksMinLengthAndConfirmation() {
        assertNotNull(AccountAuthService.validatePassword("12345", "12345", AppLanguage.TR))
        assertTrue(AccountAuthService.validatePassword("12345", null, AppLanguage.TR)!!.contains("6"))
        assertTrue(AccountAuthService.validatePassword("12345", null, AppLanguage.EN)!!.contains("6"))

        val mismatchTr = AccountAuthService.validatePassword("secret123", "secret124", AppLanguage.TR)
        assertNotNull(mismatchTr)
        assertTrue(mismatchTr!!.contains("eşleşmiyor"))

        val mismatchEn = AccountAuthService.validatePassword("secret123", "secret124", AppLanguage.EN)
        assertNotNull(mismatchEn)
        assertTrue(mismatchEn!!.contains("match"))

        assertNull(AccountAuthService.validatePassword("secret123", "secret123", AppLanguage.TR))
        assertNull(AccountAuthService.validatePassword("secret123", null, AppLanguage.EN))
    }

    @Test
    fun mapFirebaseAuthError_translatesAllKnownCodesInTrAndEn() {
        assertTrue(AccountAuthService.mapFirebaseAuthError("EMAIL_EXISTS", AppLanguage.TR).contains("zaten kullanılıyor"))
        assertTrue(AccountAuthService.mapFirebaseAuthError("EMAIL_EXISTS", AppLanguage.EN).contains("already in use"))

        assertTrue(AccountAuthService.mapFirebaseAuthError("INVALID_LOGIN_CREDENTIALS", AppLanguage.TR).contains("hatalı"))
        assertTrue(AccountAuthService.mapFirebaseAuthError("INVALID_PASSWORD", AppLanguage.EN).contains("Incorrect"))

        assertTrue(AccountAuthService.mapFirebaseAuthError("EMAIL_NOT_FOUND", AppLanguage.TR).contains("bulunamadı"))
        assertTrue(AccountAuthService.mapFirebaseAuthError("EMAIL_NOT_FOUND", AppLanguage.EN).contains("No account"))

        assertTrue(
            AccountAuthService.mapFirebaseAuthError("WEAK_PASSWORD : Password should be at least 6 characters", AppLanguage.TR)
                .contains("6 karakter")
        )
        assertTrue(
            AccountAuthService.mapFirebaseAuthError("WEAK_PASSWORD : Password should be at least 6 characters", AppLanguage.EN)
                .contains("6 characters")
        )

        assertTrue(AccountAuthService.mapFirebaseAuthError("TOO_MANY_ATTEMPTS_TRY_LATER", AppLanguage.TR).contains("Çok fazla"))
        assertTrue(AccountAuthService.mapFirebaseAuthError("INVALID_EMAIL", AppLanguage.TR).contains("Geçersiz e-posta"))
        assertTrue(AccountAuthService.mapFirebaseAuthError("UNKNOWN_INTERNAL_ERROR", AppLanguage.TR).contains("tamamlanamadı"))
    }

    @Test
    fun usernameDocFields_writesAndExtractsLoginEmailSafely() {
        val withEmail = AccountAuthService.buildUsernameDocumentFieldValues(
            uid = "uid_123",
            username = "kerem_style",
            updatedAtMs = 1760000000000L,
            loginEmail = "  Kerem@Example.com "
        )
        assertEquals("uid_123", withEmail["uid"])
        assertEquals("kerem_style", withEmail["username"])
        assertEquals("kerem@example.com", withEmail["loginEmail"])

        val firestoreDocWithEmail = """
            {
              "name": "projects/dolabim-stats/databases/(default)/documents/usernames/kerem_style",
              "fields": {
                "uid": {"stringValue": "uid_123"},
                "username": {"stringValue": "kerem_style"},
                "loginEmail": {"stringValue": "Kerem@Example.com"}
              }
            }
        """.trimIndent()
        assertEquals("kerem@example.com", AccountAuthService.extractLoginEmailFromUsernameDocJson(firestoreDocWithEmail))

        val withoutEmail = AccountAuthService.buildUsernameDocumentFieldValues(
            uid = "uid_123",
            username = "kerem_style",
            updatedAtMs = 1760000000000L,
            loginEmail = ""
        )
        assertFalse(withoutEmail.containsKey("loginEmail"))
        val firestoreDocWithoutEmail = """{"fields":{"uid":{"stringValue":"uid_123"},"username":{"stringValue":"kerem_style"}}}"""
        assertEquals("", AccountAuthService.extractLoginEmailFromUsernameDocJson(firestoreDocWithoutEmail))
    }

    @Test
    fun parseRefreshTokenResponse_preservesExpectedUidAndRejectsMismatch() {
        val validJson = """
            {
              "id_token": "fresh_id_tok_999",
              "refresh_token": "fresh_ref_tok_999",
              "user_id": "uid_abc_1",
              "expires_in": "3600"
            }
        """.trimIndent()
        val parsed = AccountAuthService.parseRefreshTokenResponse(validJson, expectedUid = "uid_abc_1", fallbackRefreshToken = "old_ref")
        assertNotNull(parsed)
        assertEquals("uid_abc_1", parsed!!.uid)
        assertEquals("fresh_id_tok_999", parsed.idToken)
        assertEquals("fresh_ref_tok_999", parsed.refreshToken)
        assertEquals(3600L, parsed.expiresInSec)

        val omitRefJson = """{"id_token":"tok2","user_id":"uid_abc_1","expires_in":"1800"}"""
        val parsedFallback = AccountAuthService.parseRefreshTokenResponse(omitRefJson, expectedUid = "uid_abc_1", fallbackRefreshToken = "keep_old_ref")
        assertNotNull(parsedFallback)
        assertEquals("keep_old_ref", parsedFallback!!.refreshToken)

        val mismatched = AccountAuthService.parseRefreshTokenResponse(validJson, expectedUid = "different_uid_999")
        assertNull(mismatched)
        assertNull(AccountAuthService.parseRefreshTokenResponse("not-json", expectedUid = "uid_abc_1"))
    }

    // ==================== 6-Digit Email OTP Unit Tests ====================

    @Test
    fun parseOtpSendResponse_parsesSuccessAndCooldownErrors() {
        val okJson = """{"ok":true,"challengeId":"chg_9f8a7b","expiresInSec":600,"cooldownSec":60}"""
        val okParsed = AccountAuthService.parseOtpSendResponse(okJson)
        assertTrue(okParsed.ok)
        assertEquals("chg_9f8a7b", okParsed.challengeId)
        assertEquals(600, okParsed.expiresInSec)
        assertEquals(60, okParsed.cooldownSec)
        assertEquals("", okParsed.error)
        assertNull(okParsed.retryAfterSec)

        val cooldownJson = """{"ok":false,"error":"cooldown","retryAfterSec":45}"""
        val cdParsed = AccountAuthService.parseOtpSendResponse(cooldownJson)
        assertFalse(cdParsed.ok)
        assertEquals("cooldown", cdParsed.error)
        assertEquals(45, cdParsed.retryAfterSec)

        val rateLimitJson = """{"ok":false,"error":"rate_limited","retryAfterSec":120}"""
        val rlParsed = AccountAuthService.parseOtpSendResponse(rateLimitJson)
        assertFalse(rlParsed.ok)
        assertEquals("rate_limited", rlParsed.error)
        assertEquals(120, rlParsed.retryAfterSec)

        // Missing challengeId on ok:true must be rejected
        val missingChallenge = AccountAuthService.parseOtpSendResponse("""{"ok":true,"expiresInSec":600}""")
        assertFalse(missingChallenge.ok)

        // Malformed body returns network_error
        val malformed = AccountAuthService.parseOtpSendResponse("<html>502</html>")
        assertFalse(malformed.ok)
        assertEquals("network_error", malformed.error)
    }

    @Test
    fun parseOtpVerifyResponse_parsesVerifiedAndAttemptsLeftErrors() {
        val okParsed = AccountAuthService.parseOtpVerifyResponse("""{"ok":true,"verified":true}""")
        assertTrue(okParsed.ok)
        assertTrue(okParsed.verified)
        assertEquals("", okParsed.error)
        assertNull(okParsed.attemptsLeft)

        val wrongCode = AccountAuthService.parseOtpVerifyResponse("""{"ok":false,"error":"invalid_code","attemptsLeft":4}""")
        assertFalse(wrongCode.ok)
        assertFalse(wrongCode.verified)
        assertEquals("invalid_code", wrongCode.error)
        assertEquals(4, wrongCode.attemptsLeft)

        val tooMany = AccountAuthService.parseOtpVerifyResponse("""{"ok":false,"error":"too_many_attempts","attemptsLeft":0}""")
        assertFalse(tooMany.ok)
        assertFalse(tooMany.verified)
        assertEquals("too_many_attempts", tooMany.error)
        assertEquals(0, tooMany.attemptsLeft)

        // ok:true without verified:true must NEVER be treated as verified
        val unverified = AccountAuthService.parseOtpVerifyResponse("""{"ok":true,"verified":false}""")
        assertFalse(unverified.ok)
        assertFalse(unverified.verified)

        val malformed = AccountAuthService.parseOtpVerifyResponse("bad-payload")
        assertFalse(malformed.ok)
        assertFalse(malformed.verified)
        assertEquals("network_error", malformed.error)
    }

    @Test
    fun mapOtpError_translatesCooldownAttemptsLeftAndAllKnownErrors() {
        val cdTr = AccountAuthService.mapOtpError("cooldown", retryAfterSec = 45, lang = AppLanguage.TR)
        assertTrue(cdTr.contains("45"))
        assertTrue(cdTr.contains("saniye"))

        val cdEn = AccountAuthService.mapOtpError("cooldown", retryAfterSec = 45, lang = AppLanguage.EN)
        assertTrue(cdEn.contains("45"))
        assertTrue(cdEn.contains("seconds"))

        val invalidTr = AccountAuthService.mapOtpError("invalid_code", attemptsLeft = 4, lang = AppLanguage.TR)
        assertTrue(invalidTr.contains("4"))
        assertTrue(invalidTr.contains("Kalan deneme"))

        val invalidEn = AccountAuthService.mapOtpError("invalid_code", attemptsLeft = 4, lang = AppLanguage.EN)
        assertTrue(invalidEn.contains("4"))
        assertTrue(invalidEn.contains("Attempts left"))

        assertTrue(AccountAuthService.mapOtpError("rate_limited", retryAfterSec = 90, lang = AppLanguage.TR).contains("90"))
        assertTrue(AccountAuthService.mapOtpError("invalid_email", lang = AppLanguage.TR).contains("Geçersiz e-posta"))
        assertTrue(AccountAuthService.mapOtpError("mail_send_failed", lang = AppLanguage.TR).contains("gönderilemedi"))
        assertTrue(AccountAuthService.mapOtpError("expired_or_invalid", lang = AppLanguage.TR).contains("süresi dolmuş"))
        assertTrue(AccountAuthService.mapOtpError("expired_or_invalid", lang = AppLanguage.EN).contains("expired"))
        assertTrue(AccountAuthService.mapOtpError("too_many_attempts", lang = AppLanguage.TR).contains("Çok fazla"))
        assertTrue(AccountAuthService.mapOtpError("too_many_attempts", lang = AppLanguage.EN).contains("Too many"))
    }

    @Test
    fun sanitizeAndValidateOtpCode_andCooldownCountdown() {
        assertEquals("123456", AccountAuthService.sanitizeOtpCode("12 34-5678"))
        assertEquals("009812", AccountAuthService.sanitizeOtpCode("abc009812xyz"))
        assertTrue(AccountAuthService.isValidOtpCode("123456"))
        assertFalse(AccountAuthService.isValidOtpCode("12345"))
        assertFalse(AccountAuthService.isValidOtpCode("12345a"))

        val now = 1_760_000_000_000L
        assertEquals(60, AccountAuthService.remainingCooldownSec(now + 60_000L, now))
        assertEquals(45, AccountAuthService.remainingCooldownSec(now + 44_100L, now))
        assertEquals(1, AccountAuthService.remainingCooldownSec(now + 200L, now))
        assertEquals(0, AccountAuthService.remainingCooldownSec(now, now))
        assertEquals(0, AccountAuthService.remainingCooldownSec(now - 5_000L, now))
    }

    @Test
    fun otpLoginGate_neverActivatesSessionWhenOtpVerifiedFalse() = runBlocking {
        val pendingSession = PendingLoginSession(
            uid = "uid_login_1",
            email = "member@example.com",
            idToken = "id_tok_secret",
            refreshToken = "ref_tok_secret",
            expiresInSec = 3600L
        )
        var persistedCount = 0
        var persistedUid = ""

        // When otpVerified == false, session MUST NOT be persisted or activated
        val blocked = AccountAuthService.evaluateOtpLoginCompletion(
            pending = pendingSession,
            otpVerified = false
        ) { session ->
            persistedCount++
            persistedUid = session.uid
        }
        assertFalse(blocked)
        assertEquals(0, persistedCount)
        assertEquals("", persistedUid)

        // Only when otpVerified == true is the session persisted
        val allowed = AccountAuthService.evaluateOtpLoginCompletion(
            pending = pendingSession,
            otpVerified = true
        ) { session ->
            persistedCount++
            persistedUid = session.uid
        }
        assertTrue(allowed)
        assertEquals(1, persistedCount)
        assertEquals("uid_login_1", persistedUid)
    }

    @Test
    fun executeSignInOtpGate_skipsOtpOnWrongPasswordAndRequiresOtpOnValidPassword() = runBlocking {
        var otpSendCalls = 0
        var lastPurpose: OtpPurpose? = null

        // 1) Wrong password -> NEVER send OTP
        val wrongPwOutcome = AccountAuthService.executeSignInOtpGate(
            lang = AppLanguage.TR,
            signInProvider = { Result.failure(IllegalStateException("Şifre hatalı")) },
            otpSendProvider = { _, purpose, _ ->
                otpSendCalls++
                lastPurpose = purpose
                OtpSendResponse(ok = true, challengeId = "should_not_happen")
            }
        )
        assertTrue(wrongPwOutcome is SignInOtpGateOutcome.Failed)
        assertEquals(0, otpSendCalls)
        assertNull(lastPurpose)

        // 2) Correct password -> sends OTP with purpose = LOGIN, holds unverified pendingLogin
        val okOutcome = AccountAuthService.executeSignInOtpGate(
            lang = AppLanguage.TR,
            nowMs = 1_760_000_000_000L,
            signInProvider = {
                Result.success(
                    PendingLoginSession(
                        uid = "uid_real_9",
                        email = "user@example.com",
                        idToken = "tok_mem_only",
                        refreshToken = "ref_mem_only",
                        expiresInSec = 3600L
                    )
                )
            },
            otpSendProvider = { _, purpose, _ ->
                otpSendCalls++
                lastPurpose = purpose
                OtpSendResponse(ok = true, challengeId = "chg_login_77", expiresInSec = 600, cooldownSec = 60)
            }
        )
        assertEquals(1, otpSendCalls)
        assertEquals(OtpPurpose.LOGIN, lastPurpose)
        assertTrue(okOutcome is SignInOtpGateOutcome.OtpRequired)
        val challenge = (okOutcome as SignInOtpGateOutcome.OtpRequired).challenge
        assertEquals("chg_login_77", challenge.challengeId)
        assertEquals(OtpPurpose.LOGIN, challenge.purpose)
        assertEquals("user@example.com", challenge.email)
        assertFalse(challenge.otpVerified)
        assertNotNull(challenge.pendingLogin)
        assertEquals("uid_real_9", challenge.pendingLogin!!.uid)
    }
}
