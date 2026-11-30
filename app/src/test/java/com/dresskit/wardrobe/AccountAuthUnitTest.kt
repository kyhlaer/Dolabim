package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.AccountAuthService
import com.dresskit.wardrobe.data.LoginIdentifier
import com.dresskit.wardrobe.model.AppLanguage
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

        // Fallback refresh token when response omits refresh_token
        val omitRefJson = """{"id_token":"tok2","user_id":"uid_abc_1","expires_in":"1800"}"""
        val parsedFallback = AccountAuthService.parseRefreshTokenResponse(omitRefJson, expectedUid = "uid_abc_1", fallbackRefreshToken = "keep_old_ref")
        assertNotNull(parsedFallback)
        assertEquals("keep_old_ref", parsedFallback!!.refreshToken)

        // Mismatched UID must be rejected to never silently switch or downgrade a permanent account
        val mismatched = AccountAuthService.parseRefreshTokenResponse(validJson, expectedUid = "different_uid_999")
        assertNull(mismatched)

        // Malformed body returns null safely
        assertNull(AccountAuthService.parseRefreshTokenResponse("not-json", expectedUid = "uid_abc_1"))
    }
}
