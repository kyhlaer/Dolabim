package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.AccountAuthService
import com.dresskit.wardrobe.data.LoginIdentifier
import com.dresskit.wardrobe.data.OAuthAuthService
import com.dresskit.wardrobe.data.OAuthCallbackParseResult
import com.dresskit.wardrobe.data.OAuthProvider
import com.dresskit.wardrobe.data.OtpPurpose
import com.dresskit.wardrobe.data.OtpResendOutcome
import com.dresskit.wardrobe.data.OtpSendResponse
import com.dresskit.wardrobe.data.PendingLoginSession
import com.dresskit.wardrobe.data.PendingOtpChallenge
import com.dresskit.wardrobe.data.SignInOtpGateOutcome
import com.dresskit.wardrobe.data.SocialProfileService
import com.dresskit.wardrobe.data.UsernameLoginResponse
import com.dresskit.wardrobe.data.UsernamePasswordResetResponse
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
    fun usernameDocFields_writesLoginEmailForLegacyApkCompatibility() {
        val withEmail = AccountAuthService.buildUsernameDocumentFieldValues(
            uid = "uid_123",
            username = "kerem_style",
            updatedAtMs = 1760000000000L,
            loginEmail = "  Kerem@Example.com "
        )
        assertEquals("uid_123", withEmail["uid"])
        assertEquals("kerem_style", withEmail["username"])
        assertEquals("kerem@example.com", withEmail["loginEmail"])

        val withoutEmail = AccountAuthService.buildUsernameDocumentFieldValues(
            uid = "uid_123",
            username = "kerem_style",
            updatedAtMs = 1760000000000L,
            loginEmail = ""
        )
        assertFalse(withoutEmail.containsKey("loginEmail"))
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

    // ==================== Profile Message Button & OAuth Unit Tests ====================

    @Test
    fun shouldShowProfileMessageButton_hidesOnOwnProfileAndBlockedUsers() {
        // Own profile by UID -> NEVER visible
        assertFalse(
            SocialProfileService.shouldShowProfileMessageButton(
                viewerUid = "uid_me",
                targetUid = "uid_me"
            )
        )
        // Own profile by username match -> NEVER visible
        assertFalse(
            SocialProfileService.shouldShowProfileMessageButton(
                viewerUid = "",
                targetUid = "uid_other",
                viewerUsername = "@Kerem_Style",
                targetUsername = "kerem_style"
            )
        )
        // Blocked in either direction -> NEVER visible
        assertFalse(
            SocialProfileService.shouldShowProfileMessageButton(
                viewerUid = "uid_me",
                targetUid = "uid_friend",
                isBlockedByMe = true
            )
        )
        assertFalse(
            SocialProfileService.shouldShowProfileMessageButton(
                viewerUid = "uid_me",
                targetUid = "uid_friend",
                hasBlockedMe = true
            )
        )
        // Empty target UID -> NEVER visible
        assertFalse(
            SocialProfileService.shouldShowProfileMessageButton(
                viewerUid = "uid_me",
                targetUid = ""
            )
        )
        // Another valid unblocked user -> visible
        assertTrue(
            SocialProfileService.shouldShowProfileMessageButton(
                viewerUid = "uid_me",
                targetUid = "uid_friend",
                viewerUsername = "my_user",
                targetUsername = "friend_user"
            )
        )
        // Guest viewer (blank viewerUid) looking at another user -> visible (will route to auth prompt on tap)
        assertTrue(
            SocialProfileService.shouldShowProfileMessageButton(
                viewerUid = "",
                targetUid = "uid_friend"
            )
        )
    }

    @Test
    fun mapOAuthError_translatesAllOAuthErrorCodesInTrAndEn() {
        assertTrue(OAuthAuthService.mapOAuthError("auth/popup-closed-by-user", AppLanguage.TR).contains("kapatıldı"))
        assertTrue(OAuthAuthService.mapOAuthError("popup-closed-by-user", AppLanguage.EN).contains("closed"))

        assertTrue(OAuthAuthService.mapOAuthError("auth/account-exists-with-different-credential", AppLanguage.TR).contains("başka bir giriş yöntemiyle"))
        assertTrue(OAuthAuthService.mapOAuthError("account-exists-with-different-credential", AppLanguage.EN).contains("different sign-in method"))

        assertTrue(OAuthAuthService.mapOAuthError("auth/operation-not-allowed", AppLanguage.TR).contains("etkinleştirilmemiş"))
        assertTrue(OAuthAuthService.mapOAuthError("operation-not-allowed", AppLanguage.EN).contains("not enabled"))

        assertTrue(OAuthAuthService.mapOAuthError("auth/unauthorized-domain", AppLanguage.TR).contains("yetkilendirilmemiş"))
        assertTrue(OAuthAuthService.mapOAuthError("unauthorized-domain", AppLanguage.EN).contains("not authorized"))

        assertTrue(OAuthAuthService.mapOAuthError("auth/popup-blocked", AppLanguage.TR).contains("engelledi"))
        assertTrue(OAuthAuthService.mapOAuthError("INVALID_CERT_HASH", AppLanguage.TR).contains("invalid-cert-hash"))
        assertTrue(OAuthAuthService.mapOAuthError("oauth-email-required", AppLanguage.EN).contains("email"))
        assertTrue(OAuthAuthService.mapOAuthError("auth/operation-not-supported-in-this-environment", AppLanguage.TR).contains("operation-not-supported-in-this-environment"))
        assertTrue(OAuthAuthService.mapOAuthError("auth/bad-request", AppLanguage.EN).contains("bad-request"))
        assertTrue(OAuthAuthService.mapOAuthError("oauth-state-mismatch", AppLanguage.TR).contains("oauth-state-mismatch"))
        assertTrue(OAuthAuthService.mapOAuthError("missing-callback-link", AppLanguage.EN).contains("missing-callback-link"))
    }

    @Test
    fun facebookDirectOAuthUrl_andCallbackParsing_enforceStateAndNoSecret() {
        val fbDirectUrl = OAuthAuthService.buildFacebookOAuthUrl(state = "state_abc_99")
        assertTrue(fbDirectUrl.startsWith("https://www.facebook.com/v20.0/dialog/oauth?"))
        assertTrue(fbDirectUrl.contains("client_id=1080127765035635"))
        assertTrue(fbDirectUrl.contains("redirect_uri=fb1080127765035635%3A%2F%2Fauthorize"))
        assertTrue(fbDirectUrl.contains("response_type=token"))
        assertTrue(fbDirectUrl.contains("state=state_abc_99"))
        assertFalse(fbDirectUrl.contains("secret", ignoreCase = true))

        // Valid fragment access_token + matching state succeeds
        val ok = OAuthAuthService.parseFacebookOAuthCallback(
            expectedState = "state_abc_99",
            callbackUriString = "fb1080127765035635://authorize#access_token=EAAG_TEST_MEM_ONLY&expires_in=5184000&state=state_abc_99"
        )
        assertEquals(OAuthCallbackParseResult.SuccessAccessToken("EAAG_TEST_MEM_ONLY"), ok)

        // State mismatch rejected (CSRF protection)
        val badState = OAuthAuthService.parseFacebookOAuthCallback(
            expectedState = "state_abc_99",
            callbackUriString = "fb1080127765035635://authorize#access_token=EAAG_TEST&state=wrong_state"
        )
        assertEquals(OAuthCallbackParseResult.Error("oauth-state-mismatch"), badState)

        // User cancel / access_denied maps cleanly to Error -> popup-closed-by-user
        val denied = OAuthAuthService.parseFacebookOAuthCallback(
            expectedState = "state_abc_99",
            callbackUriString = "fb1080127765035635://authorize/?error=access_denied&error_reason=user_denied&state=state_abc_99"
        )
        assertTrue(denied is OAuthCallbackParseResult.Error)
        assertEquals("popup-closed-by-user", OAuthAuthService.normalizeOAuthErrorCode((denied as OAuthCallbackParseResult.Error).errorCode))

        // Percent-encoded genericidp callback link decodes cleanly
        val encodedLink = "https%3A%2F%2Fdolabim-stats.firebaseapp.com%2F__%2Fauth%2Fhandler%3Fcode%3Dok_123"
        val decodedCb = OAuthAuthService.parseGenericIdpCallback(
            expectedEventId = "evt_enc",
            incomingEventId = "evt_enc",
            link = encodedLink,
            firebaseErrorJson = null
        )
        assertEquals(
            OAuthCallbackParseResult.Success("https://dolabim-stats.firebaseapp.com/__/auth/handler?code=ok_123"),
            decodedCb
        )
    }

    @Test
    fun buildOAuthUsernameBase_producesFirestoreValidSlugs() {
        assertEquals("kerem_style", OAuthAuthService.buildOAuthUsernameBase("@Kerem_Style", "Ali Veli", "ali@example.com"))
        assertEquals("caglar_ozdemir", OAuthAuthService.buildOAuthUsernameBase("", "Çağlar Özdemir", "caglar@example.com"))
        assertEquals("modastil", OAuthAuthService.buildOAuthUsernameBase("", "", "ModaStil@gmail.com"))
        assertEquals("dolabim_user", OAuthAuthService.buildOAuthUsernameBase("", "!!", ""))
        assertTrue(SocialProfileService.isValidUsername(OAuthAuthService.buildOAuthUsernameBase("", "Şule Çelik", "sule@test.com")))
    }

    @Test
    fun buildFirebaseHandlerUrl_andGenericIdpCallbackParsing_enforceSecurity() {
        val googleUrl = OAuthAuthService.buildFirebaseHandlerUrl(
            apiKey = "TEST_PUBLIC_KEY",
            packageName = "com.dresskit.wardrobe",
            sha1CertHex = "6E:68:E6:18:A6:C0:1A:1D:A1:A3:4D:C9:DD:F0:06:8D:B0:79:B3:CF",
            provider = OAuthProvider.GOOGLE,
            eventId = "evt_1234",
            sessionId = "sess_5678"
        )
        assertTrue(googleUrl.startsWith("https://dolabim-stats.firebaseapp.com/__/auth/handler?"))
        assertTrue(googleUrl.contains("providerId=google.com"))
        assertTrue(googleUrl.contains("apn=com.dresskit.wardrobe"))
        assertTrue(googleUrl.contains("sha1Cert=6e68e618a6c01a1da1a34dc9ddf0068db079b3cf"))
        assertFalse(googleUrl.contains("secret", ignoreCase = true))

        val fbUrl = OAuthAuthService.buildFirebaseHandlerUrl(
            apiKey = "TEST_PUBLIC_KEY",
            packageName = "com.dresskit.wardrobe",
            sha1CertHex = "",
            provider = OAuthProvider.FACEBOOK,
            eventId = "evt_fb",
            sessionId = "sess_fb"
        )
        assertTrue(fbUrl.contains("providerId=facebook.com"))
        assertFalse(fbUrl.contains("secret", ignoreCase = true))

        // Event ID mismatch must be ignored (CSRF defense)
        val ignored = OAuthAuthService.parseGenericIdpCallback(
            expectedEventId = "evt_expected",
            incomingEventId = "evt_other",
            link = "https://dolabim-stats.firebaseapp.com/__/auth/handler?code=abc",
            firebaseErrorJson = null
        )
        assertEquals(OAuthCallbackParseResult.Ignored, ignored)

        // Untrusted host in callback link must be rejected
        val badHost = OAuthAuthService.parseGenericIdpCallback(
            expectedEventId = "evt_expected",
            incomingEventId = "evt_expected",
            link = "https://evil.example.com/__/auth/handler?code=abc",
            firebaseErrorJson = null
        )
        assertEquals(OAuthCallbackParseResult.Error("unauthorized-domain"), badHost)

        // Firebase error JSON maps to Error
        val errCb = OAuthAuthService.parseGenericIdpCallback(
            expectedEventId = "evt_expected",
            incomingEventId = "evt_expected",
            link = null,
            firebaseErrorJson = """{"code":"auth/popup-closed-by-user","message":"Cancelled"}"""
        )
        assertEquals(OAuthCallbackParseResult.Error("auth/popup-closed-by-user"), errCb)

        // Valid callback link succeeds
        val okCb = OAuthAuthService.parseGenericIdpCallback(
            expectedEventId = "evt_expected",
            incomingEventId = "evt_expected",
            link = "https://dolabim-stats.firebaseapp.com/__/auth/handler?code=ok_code&state=ok_state",
            firebaseErrorJson = null
        )
        assertTrue(okCb is OAuthCallbackParseResult.Success)
    }

    @Test
    fun parseSignInWithIdpResponse_handlesNeedConfirmationAndUncommittedOAuthOtpGate() = runBlocking {
        // 1) Existing email with different credential -> needConfirmation=true must fail cleanly without overwriting
        val conflictRes = OAuthAuthService.parseSignInWithIdpResponse(
            httpStatus = 200,
            responseBody = """{"needConfirmation":true,"email":"user@example.com","verifiedProvider":["password"]}""",
            provider = OAuthProvider.FACEBOOK,
            lang = AppLanguage.TR
        )
        assertTrue(conflictRes.isFailure)
        assertTrue(conflictRes.exceptionOrNull()!!.message!!.contains("başka bir giriş yöntemiyle"))

        // 2) Missing email -> fails with oauth-email-required
        val noEmailRes = OAuthAuthService.parseSignInWithIdpResponse(
            httpStatus = 200,
            responseBody = """{"localId":"uid_fb_1","idToken":"tok_1","refreshToken":"ref_1","expiresIn":"3600"}""",
            provider = OAuthProvider.FACEBOOK,
            lang = AppLanguage.EN
        )
        assertTrue(noEmailRes.isFailure)
        assertTrue(noEmailRes.exceptionOrNull()!!.message!!.contains("email"))

        // 3) Valid Google OAuth sign-in returns uncommitted PendingLoginSession and MUST pass 6-digit OTP gate
        val okRes = OAuthAuthService.parseSignInWithIdpResponse(
            httpStatus = 200,
            responseBody = """{"localId":"uid_g_42","email":"TestUser@Gmail.com","displayName":"Test User","idToken":"tok_mem_g","refreshToken":"ref_mem_g","expiresIn":"3600","isNewUser":true}""",
            provider = OAuthProvider.GOOGLE,
            preferredUsername = "test_user",
            lang = AppLanguage.TR
        )
        assertTrue(okRes.isSuccess)
        val pendingSession = okRes.getOrThrow()
        assertEquals("uid_g_42", pendingSession.uid)
        assertEquals("testuser@gmail.com", pendingSession.email)
        assertEquals("google", pendingSession.oauthProvider)
        assertTrue(pendingSession.isNewOAuthUser)

        // OAuth session MUST NOT activate when OTP is not verified
        var persisted = 0
        val blocked = AccountAuthService.evaluateOtpLoginCompletion(pendingSession, otpVerified = false) { persisted++ }
        assertFalse(blocked)
        assertEquals(0, persisted)

        // OAuth OTP gate triggers /otp/send with email and holds unverified challenge
        var sentEmail = ""
        val gateOutcome = AccountAuthService.executeSignInOtpGate(
            lang = AppLanguage.TR,
            signInProvider = { Result.success(pendingSession) },
            otpSendProvider = { targetEmail, _, _ ->
                sentEmail = targetEmail
                OtpSendResponse(ok = true, challengeId = "chg_oauth_99", expiresInSec = 600, cooldownSec = 60)
            }
        )
        assertEquals("testuser@gmail.com", sentEmail)
        assertTrue(gateOutcome is SignInOtpGateOutcome.OtpRequired)
        val challenge = (gateOutcome as SignInOtpGateOutcome.OtpRequired).challenge
        assertFalse(challenge.otpVerified)
        assertEquals("google", challenge.pendingLogin!!.oauthProvider)

        // Only after OTP verification succeeds may session persist
        val allowed = AccountAuthService.evaluateOtpLoginCompletion(pendingSession, otpVerified = true) { persisted++ }
        assertTrue(allowed)
        assertEquals(1, persisted)
    }

    // ==================== Worker @username Auth & Password Reset Unit Tests ====================

    @Test
    fun parseUsernameWorkerResponses_parsesLoginVerifyResetAndErrors() {
        // 1) /auth/username/login & /resend success
        val loginOk = AccountAuthService.parseUsernameLoginResponse(
            """{"ok":true,"challengeId":"chg_u_101","maskedEmail":"k***@g***.com","expiresInSec":600,"cooldownSec":60}"""
        )
        assertTrue(loginOk.ok)
        assertEquals("chg_u_101", loginOk.challengeId)
        assertEquals("k***@g***.com", loginOk.maskedEmail)
        assertEquals(600, loginOk.expiresInSec)
        assertEquals(60, loginOk.cooldownSec)
        assertEquals("", loginOk.error)

        // Login errors
        val invalidCreds = AccountAuthService.parseUsernameLoginResponse("""{"ok":false,"error":"invalid_credentials"}""")
        assertFalse(invalidCreds.ok)
        assertEquals("invalid_credentials", invalidCreds.error)

        val cooldown = AccountAuthService.parseUsernameLoginResponse("""{"ok":false,"error":"cooldown","retryAfterSec":38}""")
        assertFalse(cooldown.ok)
        assertEquals("cooldown", cooldown.error)
        assertEquals(38, cooldown.retryAfterSec)

        // Missing challengeId on ok:true rejected
        assertFalse(AccountAuthService.parseUsernameLoginResponse("""{"ok":true,"maskedEmail":"k***@g***.com"}""").ok)
        assertEquals("network_error", AccountAuthService.parseUsernameLoginResponse("502 Bad Gateway").error)

        // 2) /auth/username/verify success (string expiresIn & numeric expiresIn)
        val verifyOk = AccountAuthService.parseUsernameVerifyResponse(
            """{"ok":true,"verified":true,"uid":"uid_worker_77","email":"Kerem@Gmail.com","idToken":"id_tok_w","refreshToken":"ref_tok_w","expiresIn":"3600"}"""
        )
        assertTrue(verifyOk.ok)
        assertTrue(verifyOk.verified)
        assertEquals("uid_worker_77", verifyOk.uid)
        assertEquals("kerem@gmail.com", verifyOk.email)
        assertEquals("id_tok_w", verifyOk.idToken)
        assertEquals("ref_tok_w", verifyOk.refreshToken)
        assertEquals(3600L, verifyOk.expiresInSec)

        val verifyNumExp = AccountAuthService.parseUsernameVerifyResponse(
            """{"ok":true,"verified":true,"uid":"uid_worker_88","email":"a@b.co","idToken":"tok2","refreshToken":"ref2","expiresIn":1800}"""
        )
        assertTrue(verifyNumExp.ok)
        assertEquals(1800L, verifyNumExp.expiresInSec)

        // Verify errors & missing token protection
        val wrongCode = AccountAuthService.parseUsernameVerifyResponse("""{"ok":false,"error":"invalid_code","attemptsLeft":3}""")
        assertFalse(wrongCode.ok)
        assertEquals("invalid_code", wrongCode.error)
        assertEquals(3, wrongCode.attemptsLeft)

        val tooMany = AccountAuthService.parseUsernameVerifyResponse("""{"ok":false,"error":"too_many_attempts","attemptsLeft":0}""")
        assertFalse(tooMany.ok)
        assertEquals("too_many_attempts", tooMany.error)
        assertEquals(0, tooMany.attemptsLeft)

        val missingToken = AccountAuthService.parseUsernameVerifyResponse("""{"ok":true,"verified":true,"uid":"uid_1"}""")
        assertFalse(missingToken.ok)
        assertEquals("invalid_response", missingToken.error)

        val missingRefresh = AccountAuthService.parseUsernameVerifyResponse("""{"ok":true,"verified":true,"uid":"uid_1","email":"a@b.co","idToken":"tok_1"}""")
        assertFalse(missingRefresh.ok)
        assertEquals("invalid_response", missingRefresh.error)

        val missingEmail = AccountAuthService.parseUsernameVerifyResponse("""{"ok":true,"verified":true,"uid":"uid_1","idToken":"tok_1","refreshToken":"ref_1"}""")
        assertFalse(missingEmail.ok)
        assertEquals("invalid_response", missingEmail.error)

        // 3) /auth/username/password-reset
        assertTrue(AccountAuthService.parseUsernamePasswordResetResponse("""{"ok":true}""").ok)
        val resetRateLimit = AccountAuthService.parseUsernamePasswordResetResponse("""{"ok":false,"error":"rate_limited","retryAfterSec":90}""")
        assertFalse(resetRateLimit.ok)
        assertEquals("rate_limited", resetRateLimit.error)
        assertEquals(90, resetRateLimit.retryAfterSec)
    }

    @Test
    fun mapOtpError_mapsAllUsernameWorkerErrorCodesInTrAndEn() {
        val codes = listOf(
            "invalid_credentials",
            "invalid_username",
            "cooldown",
            "rate_limited",
            "invalid_code",
            "invalid_code_format",
            "too_many_attempts",
            "expired_or_invalid",
            "mail_send_failed",
            "auth_service_unavailable",
            "missing_config"
        )
        for (code in codes) {
            val tr = AccountAuthService.mapOtpError(code, retryAfterSec = 30, attemptsLeft = 2, lang = AppLanguage.TR)
            val en = AccountAuthService.mapOtpError(code, retryAfterSec = 30, attemptsLeft = 2, lang = AppLanguage.EN)
            assertTrue("TR message for $code should be non-blank", tr.isNotBlank())
            assertTrue("EN message for $code should be non-blank", en.isNotBlank())
            assertFalse("TR message for $code must not equal EN message", tr == en)
        }
        assertTrue(AccountAuthService.mapOtpError("invalid_credentials", lang = AppLanguage.TR).contains("Kullanıcı adı"))
        assertTrue(AccountAuthService.mapOtpError("invalid_credentials", lang = AppLanguage.EN).contains("username"))
        assertTrue(AccountAuthService.mapOtpError("auth_service_unavailable", lang = AppLanguage.TR).contains("ulaşılamıyor"))
        assertTrue(AccountAuthService.mapOtpError("auth_service_unavailable", lang = AppLanguage.EN).contains("unavailable"))
        assertTrue(AccountAuthService.mapOtpError("invalid_code_format", lang = AppLanguage.TR).contains("6 haneli"))
        assertTrue(AccountAuthService.mapOtpError("invalid_code_format", lang = AppLanguage.EN).contains("6-digit"))
    }

    @Test
    fun usernameWorkerFlows_loginResendAndPasswordResetEnforceRulesWithoutFirestoreReads() = runBlocking {
        var providerCalls = 0
        var lastUsername = ""

        // 1) Invalid username fails locally without calling Worker
        val badUser = AccountAuthService.executeUsernameLoginFlow(
            rawUsername = "a",
            password = "secret123",
            lang = AppLanguage.TR
        ) { u, _, _ ->
            providerCalls++
            lastUsername = u
            UsernameLoginResponse(ok = true, challengeId = "nope")
        }
        assertTrue(badUser is SignInOtpGateOutcome.Failed)
        assertEquals(0, providerCalls)

        // 2) Valid @Username calls Worker and returns maskedEmail challenge with no tokens yet
        val now = 1_760_000_000_000L
        val okLogin = AccountAuthService.executeUsernameLoginFlow(
            rawUsername = "@Kerem_Style",
            password = "secret123",
            lang = AppLanguage.TR,
            nowMs = now
        ) { u, _, _ ->
            providerCalls++
            lastUsername = u
            UsernameLoginResponse(
                ok = true,
                challengeId = "chg_w_1",
                maskedEmail = "k***@g***.com",
                expiresInSec = 600,
                cooldownSec = 60
            )
        }
        assertEquals(1, providerCalls)
        assertEquals("kerem_style", lastUsername)
        assertTrue(okLogin is SignInOtpGateOutcome.OtpRequired)
        val challenge = (okLogin as SignInOtpGateOutcome.OtpRequired).challenge
        assertTrue(challenge.isUsernameWorkerFlow)
        assertEquals("k***@g***.com", challenge.maskedEmail)
        assertEquals("k***@g***.com", challenge.displayEmail)
        assertNull(challenge.pendingLogin)
        assertFalse(challenge.otpVerified)

        // 3) Resend during local cooldown does NOT call Worker
        var resendCalls = 0
        val blockedResend = AccountAuthService.executeUsernameResendFlow(
            challenge = challenge,
            lang = AppLanguage.TR,
            nowMs = now + 20_000L
        ) { _, _ ->
            resendCalls++
            UsernameLoginResponse(ok = true, challengeId = "chg_w_2", maskedEmail = "k***@g***.com")
        }
        assertEquals(0, resendCalls)
        assertTrue(blockedResend is OtpResendOutcome.Cooldown)
        assertTrue((blockedResend as OtpResendOutcome.Cooldown).message.contains("40"))

        // 4) Resend after cooldown calls Worker with challengeId and rotates challengeId
        var receivedChallengeId = ""
        val sentResend = AccountAuthService.executeUsernameResendFlow(
            challenge = challenge.copy(attemptsLeft = 2),
            lang = AppLanguage.EN,
            nowMs = now + 65_000L
        ) { chId, _ ->
            resendCalls++
            receivedChallengeId = chId
            UsernameLoginResponse(
                ok = true,
                challengeId = "chg_w_2",
                maskedEmail = "k***@g***.com",
                expiresInSec = 600,
                cooldownSec = 60
            )
        }
        assertEquals(1, resendCalls)
        assertEquals("chg_w_1", receivedChallengeId)
        assertTrue(sentResend is OtpResendOutcome.Sent)
        val updated = (sentResend as OtpResendOutcome.Sent).challenge
        assertEquals("chg_w_2", updated.challengeId)
        assertEquals("k***@g***.com", updated.displayEmail)
        assertNull(updated.attemptsLeft)

        // 5) Resend server cooldown error syncs retryAfterSec
        val serverCooldown = AccountAuthService.executeUsernameResendFlow(
            challenge = PendingOtpChallenge(
                purpose = OtpPurpose.LOGIN,
                email = "k***@g***.com",
                maskedEmail = "k***@g***.com",
                isUsernameWorkerFlow = true,
                challengeId = "chg_w_2",
                expiresAtMs = now + 600_000L,
                cooldownUntilMs = now
            ),
            lang = AppLanguage.TR,
            nowMs = now + 5_000L
        ) { _, _ ->
            UsernameLoginResponse(ok = false, error = "cooldown", retryAfterSec = 42)
        }
        assertTrue(serverCooldown is OtpResendOutcome.Cooldown)
        assertTrue((serverCooldown as OtpResendOutcome.Cooldown).message.contains("42"))

        // 6) Password reset with @username succeeds neutrally & rejects invalid username locally
        var resetCalls = 0
        val badReset = AccountAuthService.executeUsernamePasswordResetFlow("x", AppLanguage.TR) { _, _ ->
            resetCalls++
            UsernamePasswordResetResponse(ok = true)
        }
        assertTrue(badReset.isFailure)
        assertEquals(0, resetCalls)

        val okReset = AccountAuthService.executeUsernamePasswordResetFlow("@Kerem_Style", AppLanguage.EN) { u, _ ->
            resetCalls++
            assertEquals("kerem_style", u)
            UsernamePasswordResetResponse(ok = true)
        }
        assertTrue(okReset.isSuccess)
        assertEquals(1, resetCalls)

        val limitedReset = AccountAuthService.executeUsernamePasswordResetFlow("kerem_style", AppLanguage.TR) { _, _ ->
            UsernamePasswordResetResponse(ok = false, error = "rate_limited", retryAfterSec = 60)
        }
        assertTrue(limitedReset.isFailure)
        assertTrue(limitedReset.exceptionOrNull()!!.message!!.contains("60"))
    }
}
