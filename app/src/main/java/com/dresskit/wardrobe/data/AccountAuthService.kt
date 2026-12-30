package com.dresskit.wardrobe.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.LocalProfileConfig
import com.dresskit.wardrobe.model.Outfit
import com.dresskit.wardrobe.model.localizedText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlin.math.ceil

sealed class LoginIdentifier {
    data class Email(val email: String) : LoginIdentifier()
    data class Username(val username: String) : LoginIdentifier()
    data object Invalid : LoginIdentifier()
}

enum class OtpPurpose(val apiValue: String) {
    SIGNUP("signup"),
    LINK("link"),
    LOGIN("login")
}

data class OtpSendResponse(
    val ok: Boolean,
    val challengeId: String = "",
    val expiresInSec: Int = 600,
    val cooldownSec: Int = 60,
    val error: String = "",
    val retryAfterSec: Int? = null
)

data class OtpVerifyResponse(
    val ok: Boolean,
    val verified: Boolean = false,
    val error: String = "",
    val attemptsLeft: Int? = null
)

data class UsernameLoginResponse(
    val ok: Boolean,
    val challengeId: String = "",
    val maskedEmail: String = "",
    val expiresInSec: Int = 600,
    val cooldownSec: Int = 60,
    val error: String = "",
    val retryAfterSec: Int? = null
)

data class UsernameVerifyResponse(
    val ok: Boolean,
    val verified: Boolean = false,
    val uid: String = "",
    val email: String = "",
    val idToken: String = "",
    val refreshToken: String = "",
    val expiresInSec: Long = 3600L,
    val error: String = "",
    val attemptsLeft: Int? = null
)

data class UsernamePasswordResetResponse(
    val ok: Boolean,
    val error: String = "",
    val retryAfterSec: Int? = null
)

data class LinkedAccountResult(
    val uid: String,
    val idToken: String,
    val refreshToken: String,
    val expiresInSec: Long,
    val email: String
)

data class RefreshedTokenSession(
    val uid: String,
    val idToken: String,
    val refreshToken: String,
    val expiresInSec: Long
)

data class PendingLoginSession(
    val uid: String,
    val email: String,
    val idToken: String,
    val refreshToken: String,
    val expiresInSec: Long,
    val expiresAtMs: Long = System.currentTimeMillis() + (expiresInSec - 90L).coerceAtLeast(60L) * 1000L,
    val oauthProvider: String = "",
    val oauthDisplayName: String = "",
    val oauthPreferredUsername: String = "",
    val isNewOAuthUser: Boolean = false
)

data class PendingOtpChallenge(
    val purpose: OtpPurpose,
    val email: String,
    val challengeId: String,
    val expiresAtMs: Long,
    val cooldownUntilMs: Long,
    val attemptsLeft: Int? = null,
    val lastError: String? = null,
    val lastInfo: String? = null,
    val username: String = "",
    val displayName: String = "",
    val profileDraft: LocalProfileConfig? = null,
    val pendingPassword: String = "",
    val pendingLogin: PendingLoginSession? = null,
    val otpVerified: Boolean = false,
    val maskedEmail: String = "",
    val isUsernameWorkerFlow: Boolean = false
) {
    val displayEmail: String
        get() = maskedEmail.ifBlank { email }
}

sealed class RegisterOtpStartResult {
    data class Completed(val profile: LocalProfileConfig) : RegisterOtpStartResult()
    data class OtpRequired(val challenge: PendingOtpChallenge) : RegisterOtpStartResult()
}

data class OtpCompletionResult(
    val purpose: OtpPurpose,
    val profile: LocalProfileConfig,
    val email: String
)

sealed class OtpVerifyOutcome {
    data class Completed(val result: OtpCompletionResult) : OtpVerifyOutcome()
    data class Failed(
        val message: String,
        val errorCode: String = "",
        val attemptsLeft: Int? = null
    ) : OtpVerifyOutcome()
}

sealed class OtpResendOutcome {
    data class Sent(val challenge: PendingOtpChallenge) : OtpResendOutcome()
    data class Cooldown(val challenge: PendingOtpChallenge, val message: String) : OtpResendOutcome()
    data class Failed(val message: String) : OtpResendOutcome()
}

sealed class SignInOtpGateOutcome {
    data class OtpRequired(
        val challenge: PendingOtpChallenge
    ) : SignInOtpGateOutcome()
    data class Failed(
        val message: String,
        val retryAfterSec: Int? = null
    ) : SignInOtpGateOutcome()
}

/**
 * Cross-platform Firebase Auth REST API client + 6-digit email OTP verification service
 * (`https://dolabim-otp.dolabim-api.workers.dev/otp/send` & `/otp/verify`).
 *
 * SECURITY: 6-digit OTP codes, passwords, idTokens, and refreshTokens are NEVER logged,
 * never sent to telemetry, never included in error messages, and never persisted to disk
 * before OTP verification succeeds.
 */
object AccountAuthService {

    const val DEFAULT_OTP_COOLDOWN_SEC = 60
    const val DEFAULT_OTP_EXPIRES_SEC = 600

    private const val OTP_API_BASE = "https://dolabim-otp.dolabim-api.workers.dev"
    private const val OTP_SEND_URL = "$OTP_API_BASE/otp/send"
    private const val OTP_VERIFY_URL = "$OTP_API_BASE/otp/verify"
    private const val USERNAME_LOGIN_URL = "$OTP_API_BASE/auth/username/login"
    private const val USERNAME_RESEND_URL = "$OTP_API_BASE/auth/username/resend"
    private const val USERNAME_VERIFY_URL = "$OTP_API_BASE/auth/username/verify"
    private const val USERNAME_RESET_URL = "$OTP_API_BASE/auth/username/password-reset"

    private const val FIREBASE_PROJECT_ID = "dolabim-stats"
    private const val FS_BASE =
        "https://firestore.googleapis.com/v1/projects/$FIREBASE_PROJECT_ID/databases/(default)/documents"
    private const val MIN_VALID_EPOCH_MS = 1700000000001L
    private const val MAX_VALID_EPOCH_MS = 4102444800000L

    private val ALLOWED_HOSTS = setOf(
        "identitytoolkit.googleapis.com",
        "firestore.googleapis.com",
        "securetoken.googleapis.com",
        "dolabim-otp.dolabim-api.workers.dev"
    )
    private val EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")
    private val UID_REGEX = Regex("^[A-Za-z0-9_-]{1,128}$")
    private val OTP_CODE_REGEX = Regex("^\\d{6}$")

    // Process-scoped in-memory OTP state so switching to Gmail and returning (or config change)
    // NEVER resets the open verification dialog or leaks secrets to SharedPreferences.
    var activeOtpChallenge: PendingOtpChallenge? by mutableStateOf(null)
        private set

    var activeOtpCodeInput: String by mutableStateOf("")
        private set

    private var activeOtpSuccessCallback: ((LocalProfileConfig) -> Unit)? = null

    fun openActiveOtpChallenge(
        challenge: PendingOtpChallenge,
        onVerified: ((LocalProfileConfig) -> Unit)? = null
    ) {
        activeOtpChallenge = challenge
        activeOtpCodeInput = ""
        activeOtpSuccessCallback = onVerified
    }

    fun updateActiveOtpCodeInput(raw: String) {
        activeOtpCodeInput = sanitizeOtpCode(raw)
    }

    fun updateActiveOtpChallenge(transform: (PendingOtpChallenge) -> PendingOtpChallenge) {
        val cur = activeOtpChallenge ?: return
        activeOtpChallenge = transform(cur)
    }

    fun consumeActiveOtpSuccessCallback(): ((LocalProfileConfig) -> Unit)? {
        val cb = activeOtpSuccessCallback
        activeOtpSuccessCallback = null
        return cb
    }

    fun clearActiveOtpChallenge() {
        activeOtpChallenge = null
        activeOtpCodeInput = ""
        activeOtpSuccessCallback = null
    }

    // ==================== Pure Validation, Parsing & Translation Helpers ====================

    fun isValidEmail(raw: String): Boolean {
        val clean = raw.trim().lowercase(Locale.ROOT)
        return clean.length in 5..160 && EMAIL_REGEX.matches(clean)
    }

    fun sanitizeOtpCode(raw: String): String = raw.filter { it.isDigit() }.take(6)

    fun isValidOtpCode(raw: String): Boolean = OTP_CODE_REGEX.matches(raw.trim())

    fun remainingCooldownSec(
        cooldownUntilMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (cooldownUntilMs <= 0L) return 0
        val remainingMs = cooldownUntilMs - nowMs
        if (remainingMs <= 0L) return 0
        return ceil(remainingMs / 1000.0).toInt().coerceIn(1, 600)
    }

    fun validatePassword(
        password: String,
        confirmPassword: String? = null,
        lang: AppLanguage = AppLanguage.TR
    ): String? {
        if (password.length < 6) {
            return localizedText(
                lang,
                "Şifre en az 6 karakter olmalıdır.",
                "Password must be at least 6 characters."
            )
        }
        if (password.length > 128) {
            return localizedText(
                lang,
                "Şifre en fazla 128 karakter olabilir.",
                "Password must be at most 128 characters."
            )
        }
        if (confirmPassword != null && password != confirmPassword) {
            return localizedText(
                lang,
                "Şifreler birbiriyle eşleşmiyor.",
                "Passwords do not match."
            )
        }
        return null
    }

    fun parseLoginIdentifier(raw: String): LoginIdentifier {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return LoginIdentifier.Invalid
        if (trimmed.startsWith("@") && trimmed.indexOf('@', startIndex = 1) < 0) {
            val uname = SocialProfileService.normalizeUsername(trimmed.removePrefix("@"))
            return if (uname.isNotBlank()) LoginIdentifier.Username(uname) else LoginIdentifier.Invalid
        }
        if (trimmed.contains('@')) {
            return LoginIdentifier.Email(trimmed.lowercase(Locale.ROOT))
        }
        val uname = SocialProfileService.normalizeUsername(trimmed)
        return if (uname.isNotBlank()) LoginIdentifier.Username(uname) else LoginIdentifier.Invalid
    }

    fun mapOtpError(
        errorCode: String,
        retryAfterSec: Int? = null,
        attemptsLeft: Int? = null,
        lang: AppLanguage = AppLanguage.TR
    ): String {
        val norm = errorCode.trim().lowercase(Locale.ROOT)
        val safeRetry = retryAfterSec?.takeIf { it > 0 }
        val safeAttempts = attemptsLeft?.takeIf { it >= 0 }
        return when (norm) {
            "invalid_credentials" -> localizedText(
                lang,
                "Kullanıcı adı veya şifre hatalı. Bilgilerini kontrol edip tekrar dene.",
                "Incorrect username or password. Please check your credentials and try again."
            )
            "invalid_username" -> localizedText(
                lang,
                "Geçerli bir kullanıcı adı gir (3-24 karakter: a-z, 0-9, _, .).",
                "Please enter a valid username (3-24 characters: a-z, 0-9, _, .)."
            )
            "cooldown" -> if (safeRetry != null) {
                localizedText(
                    lang,
                    "Yeni doğrulama kodu istemek için $safeRetry saniye bekle.",
                    "Please wait $safeRetry seconds before requesting a new code."
                )
            } else {
                localizedText(
                    lang,
                    "Yeni doğrulama kodu istemeden önce biraz bekle.",
                    "Please wait a moment before requesting a new code."
                )
            }
            "rate_limited" -> if (safeRetry != null) {
                localizedText(
                    lang,
                    "Çok fazla istek gönderildi. $safeRetry saniye sonra tekrar dene.",
                    "Too many requests. Please try again in $safeRetry seconds."
                )
            } else {
                localizedText(
                    lang,
                    "Çok fazla istek gönderildi. Lütfen birkaç dakika sonra tekrar dene.",
                    "Too many requests. Please wait a few minutes and try again."
                )
            }
            "invalid_email" -> localizedText(
                lang,
                "Geçersiz e-posta adresi. Lütfen doğru bir e-posta gir.",
                "Invalid email address. Please enter a valid email."
            )
            "mail_send_failed" -> localizedText(
                lang,
                "Doğrulama kodu e-postası gönderilemedi. Lütfen biraz sonra tekrar dene.",
                "Could not send the verification code email. Please try again shortly."
            )
            "invalid_code_format" -> localizedText(
                lang,
                "Lütfen 6 haneli doğrulama kodunu eksiksiz gir.",
                "Please enter the full 6-digit verification code."
            )
            "invalid_code" -> if (safeAttempts != null) {
                localizedText(
                    lang,
                    "Doğrulama kodu hatalı. Kalan deneme hakkı: $safeAttempts",
                    "Invalid verification code. Attempts left: $safeAttempts"
                )
            } else {
                localizedText(
                    lang,
                    "Doğrulama kodu hatalı. Kodu kontrol edip tekrar dene.",
                    "Invalid verification code. Please check the code and try again."
                )
            }
            "expired_or_invalid" -> localizedText(
                lang,
                "Doğrulama kodunun süresi dolmuş veya geçersiz. Yeni kod gönderip tekrar dene.",
                "This verification code has expired or is invalid. Please request a new code."
            )
            "too_many_attempts" -> localizedText(
                lang,
                "Çok fazla hatalı deneme yapıldı. Lütfen yeni doğrulama kodu gönder.",
                "Too many incorrect attempts. Please request a new verification code."
            )
            "auth_service_unavailable" -> localizedText(
                lang,
                "Kimlik doğrulama servisine şu anda ulaşılamıyor. Lütfen biraz sonra tekrar dene.",
                "Authentication service is currently unavailable. Please try again shortly."
            )
            "missing_config" -> localizedText(
                lang,
                "Sunucu yapılandırması tamamlanmamış. Lütfen biraz sonra tekrar dene.",
                "Server configuration is incomplete. Please try again shortly."
            )
            else -> localizedText(
                lang,
                "Doğrulama servisine bağlanılamadı. İnternet bağlantını kontrol edip tekrar dene.",
                "Could not reach the verification service. Please check your connection and try again."
            )
        }
    }

    fun mapFirebaseAuthError(
        rawCodeOrMessage: String,
        lang: AppLanguage = AppLanguage.TR
    ): String {
        val normalized = rawCodeOrMessage.trim().uppercase(Locale.ROOT)
        val code = normalized.split(Regex("[\\s:]+")).firstOrNull().orEmpty()
        return when (code) {
            "EMAIL_EXISTS" -> localizedText(
                lang,
                "Bu e-posta adresi başka bir hesapta zaten kullanılıyor. Giriş yapmayı deneyebilirsin.",
                "This email address is already in use by another account. Try signing in instead."
            )
            "INVALID_LOGIN_CREDENTIALS", "INVALID_PASSWORD", "WRONG_PASSWORD" -> localizedText(
                lang,
                "Kullanıcı adı/e-posta veya şifre hatalı. Bilgilerini kontrol edip tekrar dene.",
                "Incorrect username/email or password. Please check your credentials and try again."
            )
            "EMAIL_NOT_FOUND", "USER_NOT_FOUND" -> localizedText(
                lang,
                "Bu e-posta adresiyle kayıtlı bir hesap bulunamadı.",
                "No account found with this email address."
            )
            "WEAK_PASSWORD" -> localizedText(
                lang,
                "Şifre çok zayıf. En az 6 karakterli daha güçlü bir şifre belirle.",
                "Password is too weak. Please use at least 6 characters."
            )
            "TOO_MANY_ATTEMPTS_TRY_LATER", "RESET_PASSWORD_EXCEED_LIMIT" -> localizedText(
                lang,
                "Çok fazla deneme yapıldı. Lütfen birkaç dakika sonra tekrar dene.",
                "Too many attempts. Please wait a few minutes and try again."
            )
            "INVALID_EMAIL", "MISSING_EMAIL" -> localizedText(
                lang,
                "Geçersiz e-posta adresi. Lütfen doğru bir e-posta gir.",
                "Invalid email address. Please enter a valid email."
            )
            "MISSING_PASSWORD" -> localizedText(
                lang,
                "Lütfen şifreni gir.",
                "Please enter your password."
            )
            "USER_DISABLED" -> localizedText(
                lang,
                "Bu hesap devre dışı bırakılmış.",
                "This account has been disabled."
            )
            "CREDENTIAL_TOO_OLD_LOGIN_AGAIN", "TOKEN_EXPIRED", "INVALID_ID_TOKEN" -> localizedText(
                lang,
                "Oturumun yenilenmesi gerekiyor. Lütfen tekrar dene.",
                "Your session needs to be refreshed. Please try again."
            )
            "INVALID_OOB_CODE", "EXPIRED_OOB_CODE" -> localizedText(
                lang,
                "Sıfırlama bağlantısı geçersiz veya süresi dolmuş. Yeni bağlantı gönder.",
                "The reset link is invalid or has expired. Please request a new one."
            )
            "OPERATION_NOT_ALLOWED" -> localizedText(
                lang,
                "E-posta/şifre girişi sunucuda etkinleştirilmemiş.",
                "Email/password sign-in is not enabled on the server."
            )
            else -> localizedText(
                lang,
                "Hesap işlemi tamamlanamadı. İnternet bağlantını kontrol edip tekrar dene.",
                "Account action could not be completed. Please check your connection and try again."
            )
        }
    }

    private fun readJsonStringField(jsonBody: String, key: String): String {
        val fromOrgJson = runCatching {
            val obj = JSONObject(jsonBody)
            if (obj.has(key) && !obj.isNull(key)) obj.optString(key, "") else ""
        }.getOrNull()
        if (!fromOrgJson.isNullOrEmpty()) return fromOrgJson.trim()
        val pattern = Regex("\"${Regex.escape(key)}\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        val match = pattern.find(jsonBody) ?: return ""
        return match.groupValues.getOrNull(1)?.replace("\\\"", "\"")?.replace("\\\\", "\\")?.trim().orEmpty()
    }

    private fun readJsonBooleanField(jsonBody: String, key: String): Boolean? {
        val fromOrgJson = runCatching {
            val obj = JSONObject(jsonBody)
            if (obj.has(key) && !obj.isNull(key)) obj.optBoolean(key) else null
        }.getOrNull()
        val regexMatch = Regex("\"${Regex.escape(key)}\"\\s*:\\s*(true|false)", RegexOption.IGNORE_CASE)
            .find(jsonBody)?.groupValues?.getOrNull(1)
        if (regexMatch != null) return regexMatch.equals("true", ignoreCase = true)
        return fromOrgJson
    }

    private fun readJsonIntField(jsonBody: String, key: String): Int? {
        val regexMatch = Regex("\"${Regex.escape(key)}\"\\s*:\\s*(-?\\d+)")
            .find(jsonBody)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (regexMatch != null) return regexMatch
        return runCatching {
            val obj = JSONObject(jsonBody)
            if (obj.has(key) && !obj.isNull(key)) obj.optInt(key) else null
        }.getOrNull()
    }

    fun parseOtpSendResponse(jsonBody: String): OtpSendResponse {
        val trimmed = jsonBody.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return OtpSendResponse(ok = false, error = "network_error")
        }
        val ok = readJsonBooleanField(trimmed, "ok") == true
        val challengeId = readJsonStringField(trimmed, "challengeId")
        val expiresInSec = (readJsonIntField(trimmed, "expiresInSec") ?: DEFAULT_OTP_EXPIRES_SEC).coerceIn(30, 3600)
        val cooldownSec = (readJsonIntField(trimmed, "cooldownSec") ?: DEFAULT_OTP_COOLDOWN_SEC).coerceIn(1, 600)
        val error = readJsonStringField(trimmed, "error")
        val retryAfterSec = readJsonIntField(trimmed, "retryAfterSec")?.takeIf { it > 0 }
        if (ok && challengeId.isBlank()) {
            return OtpSendResponse(ok = false, error = "invalid_response")
        }
        return OtpSendResponse(
            ok = ok,
            challengeId = challengeId,
            expiresInSec = expiresInSec,
            cooldownSec = cooldownSec,
            error = if (ok) "" else error.ifBlank { "unknown_error" },
            retryAfterSec = retryAfterSec
        )
    }

    fun parseOtpVerifyResponse(jsonBody: String): OtpVerifyResponse {
        val trimmed = jsonBody.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return OtpVerifyResponse(ok = false, verified = false, error = "network_error")
        }
        val ok = readJsonBooleanField(trimmed, "ok") == true
        val verified = readJsonBooleanField(trimmed, "verified") == true
        val error = readJsonStringField(trimmed, "error")
        val attemptsLeft = readJsonIntField(trimmed, "attemptsLeft")?.takeIf { it >= 0 }
        return OtpVerifyResponse(
            ok = ok && verified,
            verified = ok && verified,
            error = if (ok && verified) "" else error.ifBlank { "invalid_code" },
            attemptsLeft = attemptsLeft
        )
    }

    fun parseUsernameLoginResponse(jsonBody: String): UsernameLoginResponse {
        val trimmed = jsonBody.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return UsernameLoginResponse(ok = false, error = "network_error")
        }
        val ok = readJsonBooleanField(trimmed, "ok") == true
        val challengeId = readJsonStringField(trimmed, "challengeId")
        val maskedEmail = readJsonStringField(trimmed, "maskedEmail")
        val expiresInSec = (readJsonIntField(trimmed, "expiresInSec") ?: DEFAULT_OTP_EXPIRES_SEC).coerceIn(30, 3600)
        val cooldownSec = (readJsonIntField(trimmed, "cooldownSec") ?: DEFAULT_OTP_COOLDOWN_SEC).coerceIn(1, 600)
        val error = readJsonStringField(trimmed, "error")
        val retryAfterSec = readJsonIntField(trimmed, "retryAfterSec")?.takeIf { it > 0 }
        if (ok && challengeId.isBlank()) {
            return UsernameLoginResponse(ok = false, error = "invalid_response")
        }
        return UsernameLoginResponse(
            ok = ok,
            challengeId = challengeId,
            maskedEmail = maskedEmail,
            expiresInSec = expiresInSec,
            cooldownSec = cooldownSec,
            error = if (ok) "" else error.ifBlank { "unknown_error" },
            retryAfterSec = retryAfterSec
        )
    }

    fun parseUsernameVerifyResponse(jsonBody: String): UsernameVerifyResponse {
        val trimmed = jsonBody.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return UsernameVerifyResponse(ok = false, verified = false, error = "network_error")
        }
        val ok = readJsonBooleanField(trimmed, "ok") == true
        val verified = readJsonBooleanField(trimmed, "verified") == true
        val error = readJsonStringField(trimmed, "error")
        val attemptsLeft = readJsonIntField(trimmed, "attemptsLeft")?.takeIf { it >= 0 }
        if (!ok || !verified) {
            return UsernameVerifyResponse(
                ok = false,
                verified = false,
                error = error.ifBlank { "invalid_code" },
                attemptsLeft = attemptsLeft
            )
        }
        val uid = readJsonStringField(trimmed, "uid")
        val email = readJsonStringField(trimmed, "email").lowercase(Locale.ROOT)
        val idToken = readJsonStringField(trimmed, "idToken")
        val refreshToken = readJsonStringField(trimmed, "refreshToken")
        val expiresRawStr = readJsonStringField(trimmed, "expiresIn")
        val expiresInSec = (
            expiresRawStr.toLongOrNull()
                ?: readJsonIntField(trimmed, "expiresIn")?.toLong()
                ?: 3600L
            ).coerceAtLeast(120L)
        if (!UID_REGEX.matches(uid) || idToken.isBlank() || refreshToken.isBlank() || !isValidEmail(email)) {
            return UsernameVerifyResponse(
                ok = false,
                verified = false,
                error = "invalid_response",
                attemptsLeft = attemptsLeft
            )
        }
        return UsernameVerifyResponse(
            ok = true,
            verified = true,
            uid = uid,
            email = email,
            idToken = idToken,
            refreshToken = refreshToken,
            expiresInSec = expiresInSec,
            error = "",
            attemptsLeft = null
        )
    }

    fun parseUsernamePasswordResetResponse(jsonBody: String): UsernamePasswordResetResponse {
        val trimmed = jsonBody.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return UsernamePasswordResetResponse(ok = false, error = "network_error")
        }
        val ok = readJsonBooleanField(trimmed, "ok") == true
        val error = readJsonStringField(trimmed, "error")
        val retryAfterSec = readJsonIntField(trimmed, "retryAfterSec")?.takeIf { it > 0 }
        return UsernamePasswordResetResponse(
            ok = ok,
            error = if (ok) "" else error.ifBlank { "unknown_error" },
            retryAfterSec = retryAfterSec
        )
    }

    /**
     * Pure testable Worker username-login gate:
     * NEVER touches Firestore `usernames/{username}`; delegates directly to Worker `/auth/username/login`
     * and returns a challenge holding only `maskedEmail` (no tokens until `/auth/username/verify`).
     */
    suspend fun executeUsernameLoginFlow(
        rawUsername: String,
        password: String,
        lang: AppLanguage = AppLanguage.TR,
        nowMs: Long? = null,
        loginProvider: suspend (String, String, AppLanguage) -> UsernameLoginResponse
    ): SignInOtpGateOutcome {
        val norm = SocialProfileService.normalizeUsername(rawUsername)
        if (!SocialProfileService.isValidUsername(norm)) {
            return SignInOtpGateOutcome.Failed(mapOtpError("invalid_username", lang = lang))
        }
        if (password.isEmpty()) {
            return SignInOtpGateOutcome.Failed(mapFirebaseAuthError("MISSING_PASSWORD", lang))
        }
        val resp = loginProvider(norm, password, lang)
        if (!resp.ok || resp.challengeId.isBlank()) {
            return SignInOtpGateOutcome.Failed(
                message = mapOtpError(resp.error, retryAfterSec = resp.retryAfterSec, lang = lang),
                retryAfterSec = resp.retryAfterSec
            )
        }
        val effectiveNow = nowMs ?: System.currentTimeMillis()
        val challenge = PendingOtpChallenge(
            purpose = OtpPurpose.LOGIN,
            email = resp.maskedEmail,
            maskedEmail = resp.maskedEmail,
            isUsernameWorkerFlow = true,
            username = norm,
            challengeId = resp.challengeId,
            expiresAtMs = effectiveNow + resp.expiresInSec * 1000L,
            cooldownUntilMs = effectiveNow + resp.cooldownSec * 1000L,
            pendingLogin = null,
            otpVerified = false
        )
        return SignInOtpGateOutcome.OtpRequired(challenge)
    }

    suspend fun executeUsernameResendFlow(
        challenge: PendingOtpChallenge,
        lang: AppLanguage = AppLanguage.TR,
        nowMs: Long = System.currentTimeMillis(),
        resendProvider: suspend (String, AppLanguage) -> UsernameLoginResponse
    ): OtpResendOutcome {
        val localRem = remainingCooldownSec(challenge.cooldownUntilMs, nowMs)
        if (localRem > 0) {
            return OtpResendOutcome.Cooldown(
                challenge = challenge,
                message = mapOtpError("cooldown", retryAfterSec = localRem, lang = lang)
            )
        }
        val resp = resendProvider(challenge.challengeId, lang)
        val after = maxOf(nowMs, System.currentTimeMillis())
        if (resp.ok && resp.challengeId.isNotBlank()) {
            val nextMasked = resp.maskedEmail.ifBlank { challenge.maskedEmail }
            val updated = challenge.copy(
                challengeId = resp.challengeId,
                email = nextMasked.ifBlank { challenge.email },
                maskedEmail = nextMasked,
                expiresAtMs = after + resp.expiresInSec * 1000L,
                cooldownUntilMs = after + resp.cooldownSec * 1000L,
                attemptsLeft = null,
                lastError = null,
                lastInfo = localizedText(
                    lang,
                    "Yeni 6 haneli doğrulama kodu e-postana gönderildi.",
                    "A new 6-digit verification code has been sent to your email."
                )
            )
            return OtpResendOutcome.Sent(updated)
        }
        val retrySec = resp.retryAfterSec
        if (resp.error.equals("cooldown", ignoreCase = true) || (retrySec != null && retrySec > 0)) {
            val syncedSec = (retrySec ?: DEFAULT_OTP_COOLDOWN_SEC).coerceIn(1, 600)
            val syncedChallenge = challenge.copy(
                cooldownUntilMs = after + syncedSec * 1000L,
                lastInfo = null
            )
            return OtpResendOutcome.Cooldown(
                challenge = syncedChallenge,
                message = mapOtpError(resp.error.ifBlank { "cooldown" }, retryAfterSec = syncedSec, lang = lang)
            )
        }
        return OtpResendOutcome.Failed(
            message = mapOtpError(resp.error, retryAfterSec = resp.retryAfterSec, lang = lang)
        )
    }

    suspend fun executeUsernamePasswordResetFlow(
        rawUsername: String,
        lang: AppLanguage = AppLanguage.TR,
        resetProvider: suspend (String, AppLanguage) -> UsernamePasswordResetResponse
    ): Result<Unit> {
        val norm = SocialProfileService.normalizeUsername(rawUsername)
        if (!SocialProfileService.isValidUsername(norm)) {
            return Result.failure(IllegalArgumentException(mapOtpError("invalid_username", lang = lang)))
        }
        val resp = resetProvider(norm, lang)
        return if (resp.ok) {
            Result.success(Unit)
        } else {
            Result.failure(
                IllegalStateException(
                    mapOtpError(resp.error, retryAfterSec = resp.retryAfterSec, lang = lang)
                )
            )
        }
    }

    /**
     * Pure testable gate guaranteeing that a pending login session is NEVER persisted/activated
     * unless `otpVerified == true`.
     */
    suspend fun evaluateOtpLoginCompletion(
        pending: PendingLoginSession,
        otpVerified: Boolean,
        persistSession: suspend (PendingLoginSession) -> Unit
    ): Boolean {
        if (!otpVerified) return false
        persistSession(pending)
        return true
    }

    /**
     * Pure testable login gate flow:
     * 1) Runs password sign-in first (if wrong password, OTP is NEVER sent and session NEVER persisted).
     * 2) Holds returned tokens only in memory (`otpVerified = false`), NEVER persists yet.
     * 3) Calls OTP send with `purpose = LOGIN`.
     */
    suspend fun executeSignInOtpGate(
        lang: AppLanguage = AppLanguage.TR,
        nowMs: Long = System.currentTimeMillis(),
        signInProvider: suspend () -> Result<PendingLoginSession>,
        otpSendProvider: suspend (String, OtpPurpose, AppLanguage) -> OtpSendResponse
    ): SignInOtpGateOutcome {
        val session = signInProvider().getOrElse { err ->
            return SignInOtpGateOutcome.Failed(
                message = err.message ?: mapFirebaseAuthError("INVALID_LOGIN_CREDENTIALS", lang)
            )
        }
        val sendResp = otpSendProvider(session.email, OtpPurpose.LOGIN, lang)
        if (!sendResp.ok || sendResp.challengeId.isBlank()) {
            return SignInOtpGateOutcome.Failed(
                message = mapOtpError(sendResp.error, retryAfterSec = sendResp.retryAfterSec, lang = lang),
                retryAfterSec = sendResp.retryAfterSec
            )
        }
        val challenge = PendingOtpChallenge(
            purpose = OtpPurpose.LOGIN,
            email = session.email,
            challengeId = sendResp.challengeId,
            expiresAtMs = nowMs + sendResp.expiresInSec * 1000L,
            cooldownUntilMs = nowMs + sendResp.cooldownSec * 1000L,
            pendingLogin = session,
            otpVerified = false
        )
        return SignInOtpGateOutcome.OtpRequired(challenge)
    }

    fun buildUsernameDocumentFieldValues(
        uid: String,
        username: String,
        updatedAtMs: Long,
        loginEmail: String = ""
    ): LinkedHashMap<String, String> {
        val safeTs = updatedAtMs.coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS - 5000L)
        val out = linkedMapOf(
            "uid" to uid,
            "username" to username,
            "updatedAtMs" to safeTs.toString()
        )
        val cleanEmail = loginEmail.trim().lowercase(Locale.ROOT)
        if (isValidEmail(cleanEmail)) {
            out["loginEmail"] = cleanEmail
        }
        return out
    }

    fun buildUsernameDocumentFields(
        uid: String,
        username: String,
        updatedAtMs: Long,
        loginEmail: String = ""
    ): JSONObject {
        val map = buildUsernameDocumentFieldValues(uid, username, updatedAtMs, loginEmail)
        val fields = JSONObject()
            .put("uid", JSONObject().put("stringValue", map["uid"]))
            .put("username", JSONObject().put("stringValue", map["username"]))
            .put("updatedAtMs", JSONObject().put("integerValue", map["updatedAtMs"]))
        map["loginEmail"]?.let { cleanEmail ->
            fields.put("loginEmail", JSONObject().put("stringValue", cleanEmail))
        }
        return fields
    }

    fun parseRefreshTokenResponse(
        jsonBody: String,
        expectedUid: String,
        fallbackRefreshToken: String = ""
    ): RefreshedTokenSession? {
        val trimmed = jsonBody.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
        val idToken = readJsonStringField(trimmed, "id_token")
        val userId = readJsonStringField(trimmed, "user_id")
        val refreshToken = readJsonStringField(trimmed, "refresh_token").ifBlank { fallbackRefreshToken }
        val expiresRaw = readJsonStringField(trimmed, "expires_in")
        val expiresIn = expiresRaw.toLongOrNull()?.coerceAtLeast(120L) ?: 3600L
        if (idToken.isBlank() || !UID_REGEX.matches(userId)) return null
        if (expectedUid.isNotBlank() && userId != expectedUid) return null
        return RefreshedTokenSession(
            uid = userId,
            idToken = idToken,
            refreshToken = refreshToken,
            expiresInSec = expiresIn
        )
    }

    // ==================== OTP Worker HTTP Operations ====================

    suspend fun sendOtpCode(
        email: String,
        purpose: OtpPurpose,
        lang: AppLanguage = AppLanguage.TR
    ): OtpSendResponse = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim().lowercase(Locale.ROOT)
        if (!isValidEmail(cleanEmail)) {
            return@withContext OtpSendResponse(ok = false, error = "invalid_email")
        }
        val payload = JSONObject()
            .put("email", cleanEmail)
            .put("purpose", purpose.apiValue)
            .put("lang", if (lang == AppLanguage.EN) "en" else "tr")
            .toString()
        val (status, body) = execHttps(
            method = "POST",
            url = OTP_SEND_URL,
            token = null,
            body = payload,
            contentType = "application/json; charset=UTF-8",
            overridePatch = false
        )
        if (status == 0 || body.isBlank()) {
            return@withContext OtpSendResponse(ok = false, error = "network_error")
        }
        parseOtpSendResponse(body)
    }

    suspend fun verifyOtpCode(
        challengeId: String,
        email: String,
        purpose: OtpPurpose,
        code: String
    ): OtpVerifyResponse = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim().lowercase(Locale.ROOT)
        val cleanCode = sanitizeOtpCode(code)
        if (challengeId.isBlank() || !isValidEmail(cleanEmail) || !isValidOtpCode(cleanCode)) {
            return@withContext OtpVerifyResponse(ok = false, verified = false, error = "invalid_code")
        }
        val payload = JSONObject()
            .put("challengeId", challengeId)
            .put("email", cleanEmail)
            .put("purpose", purpose.apiValue)
            .put("code", cleanCode)
            .toString()
        val (status, body) = execHttps(
            method = "POST",
            url = OTP_VERIFY_URL,
            token = null,
            body = payload,
            contentType = "application/json; charset=UTF-8",
            overridePatch = false
        )
        if (status == 0 || body.isBlank()) {
            return@withContext OtpVerifyResponse(ok = false, verified = false, error = "network_error")
        }
        parseOtpVerifyResponse(body)
    }

    suspend fun requestUsernameLogin(
        username: String,
        password: String,
        lang: AppLanguage = AppLanguage.TR
    ): UsernameLoginResponse = withContext(Dispatchers.IO) {
        val norm = SocialProfileService.normalizeUsername(username)
        if (!SocialProfileService.isValidUsername(norm)) {
            return@withContext UsernameLoginResponse(ok = false, error = "invalid_username")
        }
        val payload = JSONObject()
            .put("username", norm)
            .put("password", password)
            .put("lang", if (lang == AppLanguage.EN) "en" else "tr")
            .toString()
        val (status, body) = execHttps(
            method = "POST",
            url = USERNAME_LOGIN_URL,
            token = null,
            body = payload,
            contentType = "application/json; charset=UTF-8",
            overridePatch = false
        )
        if (status == 0 || body.isBlank()) {
            return@withContext UsernameLoginResponse(ok = false, error = "network_error")
        }
        parseUsernameLoginResponse(body)
    }

    suspend fun requestUsernameResend(
        challengeId: String,
        lang: AppLanguage = AppLanguage.TR
    ): UsernameLoginResponse = withContext(Dispatchers.IO) {
        val cleanId = challengeId.trim()
        if (cleanId.isBlank()) {
            return@withContext UsernameLoginResponse(ok = false, error = "expired_or_invalid")
        }
        val payload = JSONObject()
            .put("challengeId", cleanId)
            .put("lang", if (lang == AppLanguage.EN) "en" else "tr")
            .toString()
        val (status, body) = execHttps(
            method = "POST",
            url = USERNAME_RESEND_URL,
            token = null,
            body = payload,
            contentType = "application/json; charset=UTF-8",
            overridePatch = false
        )
        if (status == 0 || body.isBlank()) {
            return@withContext UsernameLoginResponse(ok = false, error = "network_error")
        }
        parseUsernameLoginResponse(body)
    }

    suspend fun requestUsernameVerify(
        challengeId: String,
        code: String
    ): UsernameVerifyResponse = withContext(Dispatchers.IO) {
        val cleanId = challengeId.trim()
        val cleanCode = sanitizeOtpCode(code)
        if (cleanId.isBlank()) {
            return@withContext UsernameVerifyResponse(ok = false, verified = false, error = "expired_or_invalid")
        }
        if (!isValidOtpCode(cleanCode)) {
            return@withContext UsernameVerifyResponse(ok = false, verified = false, error = "invalid_code_format")
        }
        val payload = JSONObject()
            .put("challengeId", cleanId)
            .put("code", cleanCode)
            .toString()
        val (status, body) = execHttps(
            method = "POST",
            url = USERNAME_VERIFY_URL,
            token = null,
            body = payload,
            contentType = "application/json; charset=UTF-8",
            overridePatch = false
        )
        if (status == 0 || body.isBlank()) {
            return@withContext UsernameVerifyResponse(ok = false, verified = false, error = "network_error")
        }
        parseUsernameVerifyResponse(body)
    }

    suspend fun requestUsernamePasswordReset(
        username: String,
        lang: AppLanguage = AppLanguage.TR
    ): UsernamePasswordResetResponse = withContext(Dispatchers.IO) {
        val norm = SocialProfileService.normalizeUsername(username)
        if (!SocialProfileService.isValidUsername(norm)) {
            return@withContext UsernamePasswordResetResponse(ok = false, error = "invalid_username")
        }
        val payload = JSONObject()
            .put("username", norm)
            .put("lang", if (lang == AppLanguage.EN) "en" else "tr")
            .toString()
        val (status, body) = execHttps(
            method = "POST",
            url = USERNAME_RESET_URL,
            token = null,
            body = payload,
            contentType = "application/json; charset=UTF-8",
            overridePatch = false
        )
        if (status == 0 || body.isBlank()) {
            return@withContext UsernamePasswordResetResponse(ok = false, error = "network_error")
        }
        parseUsernamePasswordResetResponse(body)
    }

    // ==================== Firebase Auth & Firestore Helpers ====================

    private fun refreshIdTokenDirect(
        refreshToken: String,
        expectedUid: String
    ): RefreshedTokenSession? {
        if (refreshToken.isBlank()) return null
        val url = "https://securetoken.googleapis.com/v1/token?key=${
            URLEncoder.encode(AnalyticsService.firebaseApiKey(), "UTF-8")
        }"
        val form = "grant_type=refresh_token&refresh_token=${URLEncoder.encode(refreshToken, "UTF-8")}"
        val (code, body) = execHttps(
            method = "POST",
            url = url,
            token = null,
            body = form,
            contentType = "application/x-www-form-urlencoded",
            overridePatch = false
        )
        if (code !in 200..299) return null
        return parseRefreshTokenResponse(body, expectedUid = expectedUid, fallbackRefreshToken = refreshToken)
    }

    suspend fun linkEmailPasswordToCurrentAccount(
        context: Context,
        email: String,
        password: String,
        lang: AppLanguage = AppLanguage.TR,
        emailVerified: Boolean = true
    ): Result<LinkedAccountResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanEmail = email.trim().lowercase(Locale.ROOT)
            if (!isValidEmail(cleanEmail)) {
                throw IllegalArgumentException(mapFirebaseAuthError("INVALID_EMAIL", lang))
            }
            validatePassword(password, null, lang)?.let { throw IllegalArgumentException(it) }

            var creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: throw IllegalStateException(localizedText(lang, "Sunucuya bağlanılamadı.", "Could not connect to server."))

            var (code, body) = postIdentityToolkit(
                "accounts:update",
                JSONObject()
                    .put("idToken", creds.second)
                    .put("email", cleanEmail)
                    .put("password", password)
                    .put("returnSecureToken", true)
            )
            val errCodeFirst = extractAuthErrorCode(body)
            if (code !in 200..299 && (errCodeFirst.contains("INVALID_ID_TOKEN") || errCodeFirst.contains("TOKEN_EXPIRED"))) {
                val refreshed = AnalyticsService.forceRefreshAuthCredentials(context)
                if (refreshed != null) {
                    creds = refreshed
                    val retry = postIdentityToolkit(
                        "accounts:update",
                        JSONObject()
                            .put("idToken", creds.second)
                            .put("email", cleanEmail)
                            .put("password", password)
                            .put("returnSecureToken", true)
                    )
                    code = retry.first
                    body = retry.second
                }
            }
            if (code !in 200..299) {
                throw IllegalStateException(mapFirebaseAuthError(extractAuthErrorCode(body), lang))
            }
            val json = JSONObject(body)
            val nextUid = json.optString("localId", "").takeIf { UID_REGEX.matches(it) } ?: creds.first
            val nextToken = json.optString("idToken", "").ifBlank { creds.second }
            val nextRefresh = json.optString("refreshToken", "")
            val expSec = json.optString("expiresIn", "3600").toLongOrNull() ?: 3600L
            val linkedEmail = json.optString("email", cleanEmail).trim().lowercase(Locale.ROOT)
            AnalyticsService.saveAuthenticatedSession(
                context = context,
                uid = nextUid,
                idToken = nextToken,
                refreshToken = nextRefresh,
                expiresInSec = expSec,
                email = linkedEmail,
                emailVerified = emailVerified
            )
            LinkedAccountResult(
                uid = nextUid,
                idToken = nextToken,
                refreshToken = nextRefresh,
                expiresInSec = expSec,
                email = linkedEmail
            )
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    // ==================== Mandatory 6-Digit OTP Account Flows ====================

    /**
     * Step 1 of Signup (`purpose: "signup"`):
     * Validates username/email/password and checks username availability WITHOUT creating/linking
     * the account yet, then sends the 6-digit OTP code.
     */
    suspend fun startRegisterWithOtp(
        context: Context,
        profileDraft: LocalProfileConfig,
        username: String,
        email: String,
        password: String,
        confirmPassword: String,
        items: List<ClothingItem>,
        outfits: List<Outfit>,
        lang: AppLanguage = AppLanguage.TR
    ): Result<RegisterOtpStartResult> = withContext(Dispatchers.IO) {
        runCatching {
            val norm = SocialProfileService.normalizeUsername(username)
            if (!SocialProfileService.isValidUsername(norm)) {
                throw IllegalArgumentException(
                    localizedText(lang, "Kullanıcı adı 3-24 karakter olmalı (a-z, 0-9, _, .).", "Username must be 3-24 chars (a-z, 0-9, _, .).")
                )
            }
            val alreadyLinked = AnalyticsService.isEmailLinked(context)
            val cleanDisplay = profileDraft.displayName.trim().ifBlank { norm }
            val cleanEmail = email.trim().lowercase(Locale.ROOT)

            if (!alreadyLinked) {
                if (!isValidEmail(cleanEmail)) {
                    throw IllegalArgumentException(mapFirebaseAuthError("INVALID_EMAIL", lang))
                }
                validatePassword(password, confirmPassword, lang)?.let { throw IllegalArgumentException(it) }
            }

            val available = SocialProfileService.checkUsernameAvailable(context, norm).getOrElse { throw it }
            if (!available) {
                throw IllegalStateException(
                    localizedText(lang, "Bu kullanıcı adı (@$norm) zaten alınmış.", "Username @$norm is already taken.")
                )
            }

            if (alreadyLinked) {
                val linkedEmail = AnalyticsService.getAuthEmail(context)
                val nextDraft = profileDraft.copy(username = norm, displayName = cleanDisplay)
                val saved = SocialProfileService.saveAndSyncProfile(
                    context = context,
                    draft = nextDraft,
                    items = items,
                    outfits = outfits,
                    explicitLoginEmail = linkedEmail
                ).getOrElse { throw it }
                AnalyticsService.trackFeature("account_register")
                return@runCatching RegisterOtpStartResult.Completed(saved)
            }

            val sendResp = sendOtpCode(cleanEmail, OtpPurpose.SIGNUP, lang)
            if (!sendResp.ok || sendResp.challengeId.isBlank()) {
                throw IllegalStateException(
                    mapOtpError(sendResp.error, retryAfterSec = sendResp.retryAfterSec, lang = lang)
                )
            }
            val now = System.currentTimeMillis()
            val challenge = PendingOtpChallenge(
                purpose = OtpPurpose.SIGNUP,
                email = cleanEmail,
                challengeId = sendResp.challengeId,
                expiresAtMs = now + sendResp.expiresInSec * 1000L,
                cooldownUntilMs = now + sendResp.cooldownSec * 1000L,
                username = norm,
                displayName = cleanDisplay,
                profileDraft = profileDraft,
                pendingPassword = password,
                otpVerified = false
            )
            RegisterOtpStartResult.OtpRequired(challenge)
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    /**
     * Step 1 of Linking Email/Password to an Existing Account (`purpose: "link"`):
     * Validates email/password WITHOUT calling Firebase `accounts:update` yet, then sends the 6-digit OTP code.
     */
    suspend fun startAddCredentialsWithOtp(
        context: Context,
        email: String,
        password: String,
        confirmPassword: String,
        lang: AppLanguage = AppLanguage.TR
    ): Result<PendingOtpChallenge> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanEmail = email.trim().lowercase(Locale.ROOT)
            if (!isValidEmail(cleanEmail)) {
                throw IllegalArgumentException(mapFirebaseAuthError("INVALID_EMAIL", lang))
            }
            validatePassword(password, confirmPassword, lang)?.let { throw IllegalArgumentException(it) }

            val sendResp = sendOtpCode(cleanEmail, OtpPurpose.LINK, lang)
            if (!sendResp.ok || sendResp.challengeId.isBlank()) {
                throw IllegalStateException(
                    mapOtpError(sendResp.error, retryAfterSec = sendResp.retryAfterSec, lang = lang)
                )
            }
            val localProfile = SocialProfileService.loadLocalProfile(context)
            val cleanUser = SocialProfileService.normalizeUsername(localProfile.username)
            val now = System.currentTimeMillis()
            PendingOtpChallenge(
                purpose = OtpPurpose.LINK,
                email = cleanEmail,
                challengeId = sendResp.challengeId,
                expiresAtMs = now + sendResp.expiresInSec * 1000L,
                cooldownUntilMs = now + sendResp.cooldownSec * 1000L,
                username = cleanUser,
                displayName = localProfile.displayName,
                pendingPassword = password,
                otpVerified = false
            )
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    /**
     * Step 1 of Sign-In (`purpose: "login"`):
     * - Username identifier (`@user` or `user`): calls Cloudflare Worker `POST /auth/username/login` directly
     *   (NEVER reads Firestore `usernames/{username}.loginEmail`) and returns a challenge with `maskedEmail`.
     * - Email identifier: verifies password via Firebase `accounts:signInWithPassword` first (never sends OTP on wrong password),
     *   keeps tokens in memory only (`otpVerified = false`), and triggers `/otp/send`.
     */
    suspend fun startSignInWithOtp(
        @Suppress("UNUSED_PARAMETER") context: Context,
        identifier: String,
        password: String,
        lang: AppLanguage = AppLanguage.TR
    ): Result<PendingOtpChallenge> = withContext(Dispatchers.IO) {
        runCatching {
            if (password.isEmpty()) {
                throw IllegalArgumentException(mapFirebaseAuthError("MISSING_PASSWORD", lang))
            }
            when (val parsed = parseLoginIdentifier(identifier)) {
                is LoginIdentifier.Username -> {
                    when (val outcome = executeUsernameLoginFlow(
                        rawUsername = parsed.username,
                        password = password,
                        lang = lang,
                        loginProvider = { normUser, pw, language ->
                            requestUsernameLogin(normUser, pw, language)
                        }
                    )) {
                        is SignInOtpGateOutcome.OtpRequired -> outcome.challenge
                        is SignInOtpGateOutcome.Failed -> throw IllegalStateException(outcome.message)
                    }
                }
                is LoginIdentifier.Email -> {
                    if (!isValidEmail(parsed.email)) {
                        throw IllegalArgumentException(mapFirebaseAuthError("INVALID_EMAIL", lang))
                    }
                    val email = parsed.email
                    val outcome = executeSignInOtpGate(
                        lang = lang,
                        signInProvider = {
                            runCatching {
                                val (code, body) = postIdentityToolkit(
                                    "accounts:signInWithPassword",
                                    JSONObject()
                                        .put("email", email)
                                        .put("password", password)
                                        .put("returnSecureToken", true)
                                )
                                if (code !in 200..299) {
                                    throw IllegalStateException(mapFirebaseAuthError(extractAuthErrorCode(body), lang))
                                }
                                val json = JSONObject(body)
                                val uid = json.optString("localId", "").trim()
                                val idToken = json.optString("idToken", "").trim()
                                val refreshToken = json.optString("refreshToken", "").trim()
                                val expSec = json.optString("expiresIn", "3600").toLongOrNull() ?: 3600L
                                val signedEmail = json.optString("email", email).trim().lowercase(Locale.ROOT)
                                if (!UID_REGEX.matches(uid) || idToken.isBlank()) {
                                    throw IllegalStateException(mapFirebaseAuthError("UNKNOWN", lang))
                                }
                                PendingLoginSession(
                                    uid = uid,
                                    email = signedEmail,
                                    idToken = idToken,
                                    refreshToken = refreshToken,
                                    expiresInSec = expSec
                                )
                            }
                        },
                        otpSendProvider = { targetEmail, purpose, language ->
                            sendOtpCode(targetEmail, purpose, language)
                        }
                    )
                    when (outcome) {
                        is SignInOtpGateOutcome.OtpRequired -> outcome.challenge
                        is SignInOtpGateOutcome.Failed -> throw IllegalStateException(outcome.message)
                    }
                }
                LoginIdentifier.Invalid -> {
                    throw IllegalArgumentException(
                        localizedText(lang, "Lütfen kullanıcı adını veya e-posta adresini gir.", "Please enter your username or email address.")
                    )
                }
            }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    /**
     * Mandatory 6-digit OTP gate for Google & Facebook OAuth sign-ins:
     * Holds the OAuth PendingLoginSession strictly in memory (`otpVerified = false`) and sends
     * the 6-digit email verification code via `dolabim-otp`. Session is NEVER persisted if cancelled.
     */
    suspend fun startOAuthOtpChallenge(
        pendingSession: PendingLoginSession,
        profileDraft: LocalProfileConfig? = null,
        lang: AppLanguage = AppLanguage.TR
    ): Result<PendingOtpChallenge> = withContext(Dispatchers.IO) {
        runCatching {
            val outcome = executeSignInOtpGate(
                lang = lang,
                signInProvider = { Result.success(pendingSession) },
                otpSendProvider = { targetEmail, purpose, language ->
                    sendOtpCode(targetEmail, purpose, language)
                }
            )
            when (outcome) {
                is SignInOtpGateOutcome.OtpRequired -> outcome.challenge.copy(
                    username = SocialProfileService.normalizeUsername(pendingSession.oauthPreferredUsername),
                    displayName = pendingSession.oauthDisplayName,
                    profileDraft = profileDraft
                )
                is SignInOtpGateOutcome.Failed -> throw IllegalStateException(outcome.message)
            }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    private fun claimUniqueOAuthUsername(
        uid: String,
        idToken: String,
        preferredUsername: String,
        displayName: String,
        email: String
    ): String {
        val base = OAuthAuthService.buildOAuthUsernameBase(preferredUsername, displayName, email)
        val candidates = ArrayList<String>(12)
        candidates.add(base)
        for (i in 2..6) {
            val suffix = "_$i"
            candidates.add(base.take((24 - suffix.length).coerceAtLeast(3)) + suffix)
        }
        val rng = java.security.SecureRandom()
        for (i in 0 until 4) {
            val rand = 1000 + rng.nextInt(9000)
            val suffix = "_$rand"
            candidates.add(base.take((24 - suffix.length).coerceAtLeast(3)) + suffix)
        }
        for (cand in candidates) {
            val norm = SocialProfileService.normalizeUsername(cand)
            if (!SocialProfileService.isValidUsername(norm)) continue
            val (code, body) = getFirestoreDoc(
                "$FS_BASE/usernames/${URLEncoder.encode(norm, "UTF-8")}",
                idToken
            )
            if (code == 404) return norm
            if (code in 200..299) {
                val ownerUid = runCatching {
                    JSONObject(body).optJSONObject("fields")?.optJSONObject("uid")?.optString("stringValue")?.trim().orEmpty()
                }.getOrDefault("")
                if (ownerUid == uid) return norm
            }
        }
        val fallbackSuffix = "_${System.currentTimeMillis().toString().takeLast(6)}"
        return SocialProfileService.normalizeUsername(
            base.take((24 - fallbackSuffix.length).coerceAtLeast(3)) + fallbackSuffix
        )
    }

    suspend fun resendOtpForChallenge(
        challenge: PendingOtpChallenge,
        lang: AppLanguage = AppLanguage.TR
    ): OtpResendOutcome = withContext(Dispatchers.IO) {
        if (challenge.isUsernameWorkerFlow) {
            return@withContext executeUsernameResendFlow(
                challenge = challenge,
                lang = lang,
                resendProvider = { chId, language -> requestUsernameResend(chId, language) }
            )
        }
        val now = System.currentTimeMillis()
        val localRem = remainingCooldownSec(challenge.cooldownUntilMs, now)
        if (localRem > 0) {
            return@withContext OtpResendOutcome.Cooldown(
                challenge = challenge,
                message = mapOtpError("cooldown", retryAfterSec = localRem, lang = lang)
            )
        }
        val resp = sendOtpCode(challenge.email, challenge.purpose, lang)
        val after = System.currentTimeMillis()
        if (resp.ok && resp.challengeId.isNotBlank()) {
            val updated = challenge.copy(
                challengeId = resp.challengeId,
                expiresAtMs = after + resp.expiresInSec * 1000L,
                cooldownUntilMs = after + resp.cooldownSec * 1000L,
                attemptsLeft = null,
                lastError = null,
                lastInfo = localizedText(
                    lang,
                    "Yeni 6 haneli doğrulama kodu e-postana gönderildi.",
                    "A new 6-digit verification code has been sent to your email."
                )
            )
            return@withContext OtpResendOutcome.Sent(updated)
        }
        val retrySec = resp.retryAfterSec
        if (resp.error.equals("cooldown", ignoreCase = true) || (retrySec != null && retrySec > 0)) {
            val syncedSec = (retrySec ?: DEFAULT_OTP_COOLDOWN_SEC).coerceIn(1, 600)
            val syncedChallenge = challenge.copy(
                cooldownUntilMs = after + syncedSec * 1000L,
                lastInfo = null
            )
            return@withContext OtpResendOutcome.Cooldown(
                challenge = syncedChallenge,
                message = mapOtpError(resp.error.ifBlank { "cooldown" }, retryAfterSec = syncedSec, lang = lang)
            )
        }
        OtpResendOutcome.Failed(
            message = mapOtpError(resp.error, retryAfterSec = resp.retryAfterSec, lang = lang)
        )
    }

    /**
     * Verifies the 6-digit code via `/otp/verify` (or `/auth/username/verify` for username login)
     * and ONLY when `ok == true && verified == true` finalizes signup, link, or login.
     */
    suspend fun verifyAndCompleteOtpChallenge(
        context: Context,
        challenge: PendingOtpChallenge,
        rawCode: String,
        items: List<ClothingItem>,
        outfits: List<Outfit>,
        lang: AppLanguage = AppLanguage.TR
    ): OtpVerifyOutcome = withContext(Dispatchers.IO) {
        val cleanCode = sanitizeOtpCode(rawCode)
        if (!isValidOtpCode(cleanCode)) {
            return@withContext OtpVerifyOutcome.Failed(
                message = localizedText(lang, "Lütfen 6 haneli doğrulama kodunu eksiksiz gir.", "Please enter the full 6-digit verification code."),
                errorCode = "invalid_code",
                attemptsLeft = challenge.attemptsLeft
            )
        }

        var verifiedWorkerSession: PendingLoginSession? = null
        if (challenge.isUsernameWorkerFlow && challenge.purpose == OtpPurpose.LOGIN) {
            val workerVerify = requestUsernameVerify(
                challengeId = challenge.challengeId,
                code = cleanCode
            )
            if (!workerVerify.ok || !workerVerify.verified) {
                return@withContext OtpVerifyOutcome.Failed(
                    message = mapOtpError(
                        errorCode = workerVerify.error,
                        attemptsLeft = workerVerify.attemptsLeft,
                        lang = lang
                    ),
                    errorCode = workerVerify.error,
                    attemptsLeft = workerVerify.attemptsLeft
                )
            }
            verifiedWorkerSession = PendingLoginSession(
                uid = workerVerify.uid,
                email = workerVerify.email,
                idToken = workerVerify.idToken,
                refreshToken = workerVerify.refreshToken,
                expiresInSec = workerVerify.expiresInSec
            )
        } else {
            val verifyResp = verifyOtpCode(
                challengeId = challenge.challengeId,
                email = challenge.email,
                purpose = challenge.purpose,
                code = cleanCode
            )
            if (!verifyResp.ok || !verifyResp.verified) {
                return@withContext OtpVerifyOutcome.Failed(
                    message = mapOtpError(
                        errorCode = verifyResp.error,
                        attemptsLeft = verifyResp.attemptsLeft,
                        lang = lang
                    ),
                    errorCode = verifyResp.error,
                    attemptsLeft = verifyResp.attemptsLeft
                )
            }
        }

        try {
            when (challenge.purpose) {
                OtpPurpose.SIGNUP -> {
                    val linked = linkEmailPasswordToCurrentAccount(
                        context = context,
                        email = challenge.email,
                        password = challenge.pendingPassword,
                        lang = lang,
                        emailVerified = true
                    ).getOrElse { throw it }

                    val base = challenge.profileDraft ?: SocialProfileService.loadLocalProfile(context)
                    val normUser = SocialProfileService.normalizeUsername(challenge.username.ifBlank { base.username })
                    val nextDraft = base.copy(
                        username = normUser,
                        displayName = challenge.displayName.trim().ifBlank { base.displayName.trim().ifBlank { normUser } }
                    )
                    val saved = SocialProfileService.saveAndSyncProfile(
                        context = context,
                        draft = nextDraft,
                        items = items,
                        outfits = outfits,
                        explicitLoginEmail = linked.email
                    ).getOrElse { throw it }

                    AnalyticsService.trackFeature("account_register")
                    AnalyticsService.trackFeature("account_otp_verified", "signup")
                    OtpVerifyOutcome.Completed(
                        OtpCompletionResult(
                            purpose = OtpPurpose.SIGNUP,
                            profile = saved,
                            email = linked.email
                        )
                    )
                }

                OtpPurpose.LINK -> {
                    val linked = linkEmailPasswordToCurrentAccount(
                        context = context,
                        email = challenge.email,
                        password = challenge.pendingPassword,
                        lang = lang,
                        emailVerified = true
                    ).getOrElse { throw it }

                    val localProfile = SocialProfileService.loadLocalProfile(context)
                    val cleanUser = SocialProfileService.normalizeUsername(challenge.username.ifBlank { localProfile.username })
                    if (cleanUser.isNotEmpty() && SocialProfileService.isValidUsername(cleanUser)) {
                        patchUsernameLoginEmail(linked.uid, cleanUser, linked.idToken, linked.email, lang)
                    }
                    AnalyticsService.trackFeature("account_link_email")
                    AnalyticsService.trackFeature("account_otp_verified", "link")
                    OtpVerifyOutcome.Completed(
                        OtpCompletionResult(
                            purpose = OtpPurpose.LINK,
                            profile = localProfile,
                            email = linked.email
                        )
                    )
                }

                OtpPurpose.LOGIN -> {
                    val pendingSession = verifiedWorkerSession ?: challenge.pendingLogin
                        ?: throw IllegalStateException(mapFirebaseAuthError("TOKEN_EXPIRED", lang))
                    val effectiveSession = if (
                        pendingSession.refreshToken.isNotBlank() &&
                        System.currentTimeMillis() >= pendingSession.expiresAtMs
                    ) {
                        val refreshed = refreshIdTokenDirect(pendingSession.refreshToken, pendingSession.uid)
                        if (refreshed != null) {
                            pendingSession.copy(
                                idToken = refreshed.idToken,
                                refreshToken = refreshed.refreshToken,
                                expiresInSec = refreshed.expiresInSec
                            )
                        } else {
                            pendingSession
                        }
                    } else {
                        pendingSession
                    }

                    val activated = evaluateOtpLoginCompletion(
                        pending = effectiveSession,
                        otpVerified = true
                    ) { session ->
                        AnalyticsService.saveAuthenticatedSession(
                            context = context,
                            uid = session.uid,
                            idToken = session.idToken,
                            refreshToken = session.refreshToken,
                            expiresInSec = session.expiresInSec,
                            email = session.email,
                            emailVerified = true
                        )
                    }
                    if (!activated) {
                        throw IllegalStateException(mapOtpError("invalid_code", lang = lang))
                    }
                    SocialProfileService.invalidateProfileHeaderCache()
                    var finalProfile = SocialProfileService.hydrateLocalProfileFromCloudSync(
                        context,
                        effectiveSession.uid,
                        effectiveSession.idToken
                    )
                    if (effectiveSession.oauthProvider.isNotBlank()) {
                        if (!SocialProfileService.isValidUsername(finalProfile.username)) {
                            val uniqueUser = claimUniqueOAuthUsername(
                                uid = effectiveSession.uid,
                                idToken = effectiveSession.idToken,
                                preferredUsername = effectiveSession.oauthPreferredUsername.ifBlank { challenge.username },
                                displayName = effectiveSession.oauthDisplayName.ifBlank { challenge.displayName },
                                email = effectiveSession.email
                            )
                            val baseDraft = challenge.profileDraft ?: finalProfile
                            val cleanDisplay = baseDraft.displayName.trim()
                                .ifBlank { effectiveSession.oauthDisplayName.trim() }
                                .ifBlank { uniqueUser }
                            finalProfile = SocialProfileService.saveAndSyncProfile(
                                context = context,
                                draft = baseDraft.copy(username = uniqueUser, displayName = cleanDisplay),
                                items = items,
                                outfits = outfits,
                                explicitLoginEmail = effectiveSession.email
                            ).getOrElse { throw it }
                        } else {
                            val existingNorm = SocialProfileService.normalizeUsername(finalProfile.username)
                            val (uCode, uBody) = getFirestoreDoc(
                                "$FS_BASE/usernames/${URLEncoder.encode(existingNorm, "UTF-8")}",
                                effectiveSession.idToken
                            )
                            if (uCode in 200..299) {
                                val ownerUid = runCatching {
                                    JSONObject(uBody).optJSONObject("fields")?.optJSONObject("uid")?.optString("stringValue")?.trim().orEmpty()
                                }.getOrDefault("")
                                if (ownerUid == effectiveSession.uid && isValidEmail(effectiveSession.email)) {
                                    runCatching {
                                        patchUsernameLoginEmail(
                                            uid = effectiveSession.uid,
                                            cleanUser = existingNorm,
                                            idToken = effectiveSession.idToken,
                                            loginEmail = effectiveSession.email,
                                            lang = lang
                                        )
                                    }
                                }
                            }
                        }
                        AnalyticsService.trackFeature("account_oauth_sign_in", effectiveSession.oauthProvider)
                    } else {
                        AnalyticsService.trackFeature("account_sign_in")
                    }
                    AnalyticsService.trackFeature("account_otp_verified", "login")
                    OtpVerifyOutcome.Completed(
                        OtpCompletionResult(
                            purpose = OtpPurpose.LOGIN,
                            profile = finalProfile,
                            email = effectiveSession.email
                        )
                    )
                }
            }
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            OtpVerifyOutcome.Failed(
                message = err.message ?: mapFirebaseAuthError("UNKNOWN", lang),
                errorCode = "finalize_failed",
                attemptsLeft = null
            )
        }
    }

    private fun patchUsernameLoginEmail(
        uid: String,
        cleanUser: String,
        idToken: String,
        loginEmail: String,
        lang: AppLanguage
    ) {
        val fields = buildUsernameDocumentFields(
            uid = uid,
            username = cleanUser,
            updatedAtMs = System.currentTimeMillis(),
            loginEmail = loginEmail
        )
        val (uCode, uBody) = patchFirestoreDoc(
            "$FS_BASE/usernames/${URLEncoder.encode(cleanUser, "UTF-8")}",
            idToken,
            JSONObject().put("fields", fields).toString()
        )
        if (uCode !in 200..299) {
            throw IllegalStateException(
                SocialProfileService.formatFsError(
                    uCode,
                    uBody,
                    localizedText(lang, "Kullanıcı adı eşleştirilemedi", "Could not update username record")
                )
            )
        }
    }

    suspend fun sendPasswordReset(
        @Suppress("UNUSED_PARAMETER") context: Context,
        identifier: String,
        lang: AppLanguage = AppLanguage.TR
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            when (val parsed = parseLoginIdentifier(identifier)) {
                is LoginIdentifier.Username -> {
                    executeUsernamePasswordResetFlow(
                        rawUsername = parsed.username,
                        lang = lang,
                        resetProvider = { normUser, language ->
                            requestUsernamePasswordReset(normUser, language)
                        }
                    ).getOrElse { throw it }
                    AnalyticsService.trackFeature("account_password_reset")
                    ""
                }
                is LoginIdentifier.Email -> {
                    if (!isValidEmail(parsed.email)) {
                        throw IllegalArgumentException(mapFirebaseAuthError("INVALID_EMAIL", lang))
                    }
                    val (code, body) = postIdentityToolkit(
                        "accounts:sendOobCode",
                        JSONObject()
                            .put("requestType", "PASSWORD_RESET")
                            .put("email", parsed.email)
                    )
                    if (code !in 200..299) {
                        throw IllegalStateException(mapFirebaseAuthError(extractAuthErrorCode(body), lang))
                    }
                    AnalyticsService.trackFeature("account_password_reset")
                    parsed.email
                }
                LoginIdentifier.Invalid -> {
                    throw IllegalArgumentException(
                        localizedText(lang, "Lütfen e-posta adresini veya kullanıcı adını gir.", "Please enter your email or username.")
                    )
                }
            }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    suspend fun signOutSocialAccount(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            clearActiveOtpChallenge()
            SafetyAndModerationService.clearSafetyCaches()
            AnalyticsService.clearSocialAuthSession(context)
            SocialProfileService.saveLocalProfile(context, LocalProfileConfig())
            SocialProfileService.invalidateProfileHeaderCache()
            runCatching { AnalyticsService.getOrCreateAuthCredentials(context) }
            AnalyticsService.trackFeature("account_sign_out")
            Unit
        }.fold(
            onSuccess = { Result.success(Unit) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    private fun extractAuthErrorCode(body: String): String {
        return runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message")?.trim().orEmpty()
        }.getOrDefault("")
    }

    private fun postIdentityToolkit(endpoint: String, payload: JSONObject): Pair<Int, String> {
        val url = "https://identitytoolkit.googleapis.com/v1/$endpoint?key=${
            URLEncoder.encode(AnalyticsService.firebaseApiKey(), "UTF-8")
        }"
        return execHttps(
            method = "POST",
            url = url,
            token = null,
            body = payload.toString(),
            contentType = "application/json; charset=UTF-8",
            overridePatch = false
        )
    }

    private fun getFirestoreDoc(url: String, idToken: String): Pair<Int, String> {
        return execHttps(
            method = "GET",
            url = url,
            token = idToken,
            body = null,
            contentType = null,
            overridePatch = false
        )
    }

    private fun patchFirestoreDoc(url: String, idToken: String, jsonBody: String): Pair<Int, String> {
        return execHttps(
            method = "POST",
            url = url,
            token = idToken,
            body = jsonBody,
            contentType = "application/json; charset=UTF-8",
            overridePatch = true
        )
    }

    private fun execHttps(
        method: String,
        url: String,
        token: String?,
        body: String?,
        contentType: String?,
        overridePatch: Boolean
    ): Pair<Int, String> {
        if (!SecurityGuards.isSafePublicHttpsUrl(url, 2048)) return 0 to ""
        val host = runCatching { URI(url).host?.lowercase(Locale.ROOT) }.getOrNull() ?: return 0 to ""
        if (host !in ALLOWED_HOSTS || !SecurityGuards.isPublicHostResolved(host)) return 0 to ""

        var conn: HttpsURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as? HttpsURLConnection)?.apply {
                connectTimeout = 9000
                readTimeout = 10000
                instanceFollowRedirects = false
                requestMethod = method
                if (overridePatch) setRequestProperty("X-HTTP-Method-Override", "PATCH")
                if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    setRequestProperty("Content-Type", contentType ?: "application/json; charset=UTF-8")
                    doOutput = true
                }
            } ?: return 0 to ""
            if (body != null) {
                BufferedWriter(OutputStreamWriter(conn.outputStream, Charsets.UTF_8)).use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            code to text
        } catch (_: Exception) {
            0 to ""
        } finally {
            conn?.disconnect()
        }
    }
}
