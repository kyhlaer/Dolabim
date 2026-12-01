package com.dresskit.wardrobe.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.LocalProfileConfig
import com.dresskit.wardrobe.model.localizedText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

enum class OAuthProvider(val id: String, val firebaseProviderId: String) {
    GOOGLE("google", "google.com"),
    FACEBOOK("facebook", "facebook.com")
}

sealed class OAuthCallbackParseResult {
    data class Success(val linkUrl: String) : OAuthCallbackParseResult()
    data class SuccessAccessToken(val accessToken: String) : OAuthCallbackParseResult()
    data class Error(val errorCode: String) : OAuthCallbackParseResult()
    data object Ignored : OAuthCallbackParseResult()
}

private data class PendingOAuthRequest(
    val generation: Long,
    val provider: OAuthProvider,
    val eventId: String,
    val sessionId: String,
    val preferredUsername: String,
    val profileDraft: LocalProfileConfig?,
    val lang: AppLanguage,
    val startedAtMs: Long,
    val onOtpReady: (PendingOtpChallenge) -> Unit,
    val onError: (String) -> Unit
)

/**
 * Google & Facebook OAuth sign-in via Chrome Custom Tabs + Firebase Auth `accounts:signInWithIdp`.
 *
 * - Google uses Firebase's hosted OAuth handler (`https://dolabim-stats.firebaseapp.com/__/auth/handler`)
 *   returning via `genericidp://firebase.auth`.
 * - Facebook uses Meta's official OAuth 2.0 Custom Tab dialog (`https://www.facebook.com/v20.0/dialog/oauth`)
 *   returning via `fb1080127765035635://authorize` (because Firebase's hosted handler explicitly rejects
 *   `facebook.com` when Android `apn` + `sha1Cert` are supplied) and exchanges the in-memory access token
 *   with Firebase `accounts:signInWithIdp`.
 *
 * SECURITY:
 * - Facebook App Secret is NEVER stored or referenced on the client (public App ID only).
 * - OAuth tokens, accessToken, idToken, and refreshToken are NEVER logged, NEVER sent to telemetry,
 *   and NEVER persisted to SharedPreferences until the mandatory 6-digit email OTP gate passes.
 */
object OAuthAuthService {

    const val FIREBASE_AUTH_DOMAIN = "dolabim-stats.firebaseapp.com"
    const val FACEBOOK_APP_ID = "1080127765035635"
    private const val FACEBOOK_OAUTH_DIALOG_BASE = "https://www.facebook.com/v20.0/dialog/oauth"
    private const val FACEBOOK_REDIRECT_URI = "fb$FACEBOOK_APP_ID://authorize"
    private const val FIREBASE_HANDLER_VERSION = "X10.14.1"
    private const val IDENTITY_TOOLKIT_HOST = "identitytoolkit.googleapis.com"

    private val UID_REGEX = Regex("^[A-Za-z0-9_-]{1,128}$")
    private val SAFE_CODE_REGEX = Regex("^[a-z0-9_-]{2,48}$")
    private val secureRandom = SecureRandom()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var oauthBusyProvider: OAuthProvider? by mutableStateOf(null)
        private set

    var oauthErrorMessage: String? by mutableStateOf(null)
        private set

    private var pendingRequest: PendingOAuthRequest? = null
    private var handlingCallback: Boolean = false
    private var flowGeneration: Long = 0L

    fun clearOAuthError() {
        oauthErrorMessage = null
    }

    fun hasPendingOAuthFlow(): Boolean = pendingRequest != null && !handlingCallback

    // ==================== Pure Validation, Error Mapping & Parsing Helpers ====================

    fun normalizeOAuthErrorCode(rawCodeOrMessage: String): String {
        val raw = rawCodeOrMessage.trim()
        if (raw.isEmpty()) return "unknown"
        val lower = raw.lowercase(Locale.ROOT)
        return when {
            lower.contains("popup-closed-by-user") ||
                lower.contains("cancelled-popup-request") ||
                lower.contains("user_cancelled") ||
                lower.contains("user_denied") ||
                lower.contains("access_denied") ||
                lower.contains("canceled") -> "popup-closed-by-user"
            lower.contains("popup-blocked") -> "popup-blocked"
            lower.contains("account-exists-with-different-credential") ||
                lower.contains("credential-already-in-use") ||
                lower.contains("credential_already_in_use") ||
                lower.contains("email-already-in-use") ||
                lower.contains("email_exists") ||
                lower.contains("federated_user_id_already_linked") ||
                lower.contains("need_confirmation") -> "account-exists-with-different-credential"
            lower.contains("operation-not-supported-in-this-environment") -> "operation-not-supported-in-this-environment"
            lower.contains("operation-not-allowed") ||
                lower.contains("operation_not_allowed") -> "operation-not-allowed"
            lower.contains("unauthorized-domain") ||
                lower.contains("unauthorized_domain") -> "unauthorized-domain"
            lower.contains("invalid-cert-hash") ||
                lower.contains("invalid_cert_hash") -> "invalid-cert-hash"
            lower.contains("bad-request") ||
                lower.contains("invalid-action") ||
                lower.contains("missing initial state") -> "bad-request"
            lower.contains("invalid-idp-response") ||
                lower.contains("invalid_idp_response") -> "invalid-idp-response"
            lower.contains("invalid-api-key") ||
                lower.contains("api_key_invalid") -> "invalid-api-key"
            lower.contains("oauth-state-mismatch") -> "oauth-state-mismatch"
            lower.contains("missing-callback-link") -> "missing-callback-link"
            lower.contains("missing-access-token") -> "missing-access-token"
            lower.contains("oauth-email-required") ||
                lower.contains("missing_email") -> "oauth-email-required"
            lower.contains("user-disabled") ||
                lower.contains("user_disabled") -> "user-disabled"
            lower.contains("no-browser") -> "no-browser"
            lower.contains("network-request-failed") ||
                lower.contains("timeout") -> "network-request-failed"
            else -> {
                val cleaned = lower
                    .removePrefix("auth/")
                    .split(Regex("[\\s:]+"))
                    .firstOrNull()
                    .orEmpty()
                    .replace(Regex("[^a-z0-9_-]"), "")
                if (SAFE_CODE_REGEX.matches(cleaned)) cleaned else "unknown"
            }
        }
    }

    fun mapOAuthError(
        rawCodeOrMessage: String,
        lang: AppLanguage = AppLanguage.TR
    ): String {
        val code = normalizeOAuthErrorCode(rawCodeOrMessage)
        return when (code) {
            "popup-closed-by-user" -> localizedText(
                lang,
                "Oturum açma penceresi kapatıldı veya iptal edildi. İstersen tekrar deneyebilirsin.",
                "Sign-in window was closed or cancelled. You can try again."
            )
            "popup-blocked" -> localizedText(
                lang,
                "Tarayıcı oturum açma penceresini engelledi. Açılır pencerelere izin verip tekrar dene.",
                "The browser blocked the sign-in popup. Allow popups and try again."
            )
            "account-exists-with-different-credential" -> localizedText(
                lang,
                "Bu e-posta adresi başka bir giriş yöntemiyle zaten kayıtlı. Mevcut verilerin korunuyor; lütfen o yöntemle (e-posta/şifre veya diğer sağlayıcıyla) giriş yap.",
                "This email is already registered with a different sign-in method. Your existing data is safe; please sign in using your original method."
            )
            "operation-not-allowed" -> localizedText(
                lang,
                "Bu giriş yöntemi sunucuda etkinleştirilmemiş (operation-not-allowed).",
                "This sign-in provider is not enabled on the server (operation-not-allowed)."
            )
            "operation-not-supported-in-this-environment" -> localizedText(
                lang,
                "Bu sağlayıcı mevcut oturum açma ortamında desteklenmedi (operation-not-supported-in-this-environment). Lütfen güncel sürümle tekrar dene.",
                "This provider is not supported in the current sign-in environment (operation-not-supported-in-this-environment). Please retry with the latest build."
            )
            "unauthorized-domain" -> localizedText(
                lang,
                "Bu alan adı oturum açma için yetkilendirilmemiş (unauthorized-domain).",
                "This domain is not authorized for sign-in (unauthorized-domain)."
            )
            "invalid-cert-hash" -> localizedText(
                lang,
                "Uygulama imza doğrulaması eşleşmedi (invalid-cert-hash). Lütfen güncel sürümle tekrar dene.",
                "App signing certificate verification failed (invalid-cert-hash). Please try again with an authorized build."
            )
            "bad-request" -> localizedText(
                lang,
                "Oturum açma isteği doğrulanamadı (bad-request). Lütfen tekrar dene.",
                "Sign-in request could not be verified (bad-request). Please try again."
            )
            "invalid-idp-response" -> localizedText(
                lang,
                "Sağlayıcı yanıtı doğrulanamadı (invalid-idp-response). Lütfen tekrar giriş yap.",
                "Provider response could not be verified (invalid-idp-response). Please sign in again."
            )
            "invalid-api-key" -> localizedText(
                lang,
                "Oturum açma yapılandırma anahtarı doğrulanamadı (invalid-api-key).",
                "Sign-in configuration key could not be verified (invalid-api-key)."
            )
            "oauth-state-mismatch" -> localizedText(
                lang,
                "Güvenlik doğrulaması (state) eşleşmedi (oauth-state-mismatch). Lütfen tekrar dene.",
                "Security state validation failed (oauth-state-mismatch). Please try again."
            )
            "missing-callback-link", "missing-access-token" -> localizedText(
                lang,
                "Oturum açma dönüş verisi eksik alındı ($code). Lütfen tekrar dene.",
                "Sign-in callback data was incomplete ($code). Please try again."
            )
            "oauth-email-required" -> localizedText(
                lang,
                "Sağlayıcıdan e-posta adresi alınamadı. E-posta paylaşımına izin verip tekrar dene.",
                "Could not retrieve an email address from the provider. Allow email access and try again."
            )
            "user-disabled" -> localizedText(
                lang,
                "Bu hesap devre dışı bırakılmış (user-disabled).",
                "This account has been disabled (user-disabled)."
            )
            "no-browser" -> localizedText(
                lang,
                "Cihazda oturum açmayı destekleyen tarayıcı bulunamadı (no-browser).",
                "No compatible browser found on this device for sign-in (no-browser)."
            )
            "network-request-failed" -> localizedText(
                lang,
                "Oturum açma bağlantısı kurulamadı. İnternet bağlantını kontrol edip tekrar dene.",
                "Could not reach the sign-in service. Check your connection and try again."
            )
            else -> {
                val suffix = if (code != "unknown" && SAFE_CODE_REGEX.matches(code)) " ($code)" else ""
                localizedText(
                    lang,
                    "Sosyal hesapla giriş tamamlanamadı$suffix. Lütfen tekrar dene.",
                    "Social sign-in could not be completed$suffix. Please try again."
                )
            }
        }
    }

    fun buildOAuthUsernameBase(
        preferredUsername: String = "",
        displayName: String = "",
        email: String = ""
    ): String {
        fun cleanSlug(raw: String): String {
            return SocialProfileService.normalizeUsername(raw)
                .replace(Regex("\\.{2,}"), ".")
                .trimStart('_', '.')
                .trimEnd('_', '.')
        }

        val pref = cleanSlug(preferredUsername).take(24).trimEnd('_', '.')
        if (pref.length in 3..24 && SocialProfileService.isValidUsername(pref)) {
            return pref
        }

        val fromName = cleanSlug(displayName).take(18).trimEnd('_', '.')
        if (fromName.length >= 3) {
            return fromName
        }

        val emailLocal = email.substringBefore('@', "")
        val fromEmail = cleanSlug(emailLocal).take(18).trimEnd('_', '.')
        if (fromEmail.length >= 3) {
            return fromEmail
        }

        return "dolabim_user"
    }

    fun buildFirebaseHandlerUrl(
        apiKey: String,
        packageName: String,
        sha1CertHex: String,
        provider: OAuthProvider,
        eventId: String,
        sessionId: String
    ): String {
        val enc = { v: String -> URLEncoder.encode(v, "UTF-8") }
        val scopes = when (provider) {
            OAuthProvider.GOOGLE -> "email,profile"
            OAuthProvider.FACEBOOK -> "email,public_profile"
        }
        val customParams = when (provider) {
            OAuthProvider.GOOGLE -> "{\"prompt\":\"select_account\"}"
            OAuthProvider.FACEBOOK -> "{\"display\":\"touch\"}"
        }
        val cleanSha1 = sha1CertHex.replace(":", "").trim().lowercase(Locale.ROOT)
        return buildString {
            append("https://").append(FIREBASE_AUTH_DOMAIN).append("/__/auth/handler")
            append("?apiKey=").append(enc(apiKey))
            append("&appName=").append(enc("Dolabim"))
            append("&authType=").append(enc("signInWithRedirect"))
            append("&providerId=").append(enc(provider.firebaseProviderId))
            append("&apn=").append(enc(packageName))
            if (cleanSha1.isNotEmpty()) {
                append("&sha1Cert=").append(enc(cleanSha1))
            }
            append("&publicKey=").append(enc("none"))
            append("&eventId=").append(enc(eventId))
            append("&sessionId=").append(enc(sessionId))
            append("&scopes=").append(enc(scopes))
            append("&customParameters=").append(enc(customParams))
            append("&v=").append(enc(FIREBASE_HANDLER_VERSION))
        }
    }

    fun buildFacebookOAuthUrl(state: String): String {
        val enc = { v: String -> URLEncoder.encode(v, "UTF-8") }
        return buildString {
            append(FACEBOOK_OAUTH_DIALOG_BASE)
            append("?client_id=").append(enc(FACEBOOK_APP_ID))
            append("&redirect_uri=").append(enc(FACEBOOK_REDIRECT_URI))
            append("&response_type=").append(enc("token"))
            append("&scope=").append(enc("email,public_profile"))
            append("&display=").append(enc("touch"))
            append("&state=").append(enc(state))
        }
    }

    fun parseGenericIdpCallback(
        expectedEventId: String,
        incomingEventId: String?,
        link: String?,
        firebaseErrorJson: String?
    ): OAuthCallbackParseResult {
        if (expectedEventId.isBlank()) return OAuthCallbackParseResult.Ignored
        val cleanIncomingEvent = incomingEventId?.trim().orEmpty()
        if (cleanIncomingEvent.isNotEmpty() && cleanIncomingEvent != expectedEventId) {
            return OAuthCallbackParseResult.Ignored
        }
        val rawErrInitial = firebaseErrorJson?.trim().orEmpty()
        val rawErr = if (rawErrInitial.startsWith("%7B", ignoreCase = true) || rawErrInitial.startsWith("%22", ignoreCase = true)) {
            runCatching { URLDecoder.decode(rawErrInitial, "UTF-8") }.getOrDefault(rawErrInitial)
        } else {
            rawErrInitial
        }
        if (rawErr.isNotEmpty()) {
            val code = readJsonString(rawErr, "code")
                .ifBlank { readJsonString(rawErr, "message") }
                .ifBlank { rawErr }
            return OAuthCallbackParseResult.Error(code.ifBlank { "unknown" })
        }
        val rawLinkInitial = link?.trim().orEmpty()
        val cleanLink = if (rawLinkInitial.startsWith("https%3A", ignoreCase = true) || rawLinkInitial.startsWith("http%3A", ignoreCase = true)) {
            runCatching { URLDecoder.decode(rawLinkInitial, "UTF-8") }.getOrDefault(rawLinkInitial)
        } else {
            rawLinkInitial
        }
        if (cleanLink.isEmpty() || !SecurityGuards.isSafePublicHttpsUrl(cleanLink, 4096)) {
            return OAuthCallbackParseResult.Error("missing-callback-link")
        }
        val host = runCatching { URI(cleanLink).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
        if (host != FIREBASE_AUTH_DOMAIN) {
            return OAuthCallbackParseResult.Error("unauthorized-domain")
        }
        return OAuthCallbackParseResult.Success(cleanLink)
    }

    fun parseFacebookOAuthCallback(
        expectedState: String,
        callbackUriString: String?
    ): OAuthCallbackParseResult {
        if (expectedState.isBlank()) return OAuthCallbackParseResult.Ignored
        val raw = callbackUriString?.trim().orEmpty()
        if (raw.isEmpty()) return OAuthCallbackParseResult.Error("missing-access-token")

        val parsedUri = runCatching { URI(raw) }.getOrNull()
            ?: return OAuthCallbackParseResult.Error("bad-request")
        val scheme = parsedUri.scheme?.lowercase(Locale.ROOT).orEmpty()
        val host = parsedUri.host?.lowercase(Locale.ROOT).orEmpty()
        if (scheme != "fb$FACEBOOK_APP_ID" || host != "authorize") {
            return OAuthCallbackParseResult.Ignored
        }

        val params = linkedMapOf<String, String>()
        parseUrlEncodedParams(parsedUri.rawQuery, params)
        parseUrlEncodedParams(parsedUri.rawFragment, params)

        val err = params["error"].orEmpty().trim()
        val errReason = params["error_reason"].orEmpty().trim()
        val errCode = params["error_code"].orEmpty().trim()
        if (err.isNotEmpty() || errReason.isNotEmpty()) {
            val combined = listOf(err, errReason, errCode).filter { it.isNotBlank() }.joinToString(":")
            return OAuthCallbackParseResult.Error(combined.ifBlank { "unknown" })
        }

        val incomingState = params["state"].orEmpty().trim()
        if (incomingState != expectedState) {
            return OAuthCallbackParseResult.Error("oauth-state-mismatch")
        }

        val accessToken = params["access_token"].orEmpty().trim()
        if (accessToken.isEmpty() || accessToken.length > 4096) {
            return OAuthCallbackParseResult.Error("missing-access-token")
        }
        return OAuthCallbackParseResult.SuccessAccessToken(accessToken)
    }

    fun parseSignInWithIdpResponse(
        httpStatus: Int,
        responseBody: String,
        provider: OAuthProvider,
        preferredUsername: String = "",
        lang: AppLanguage = AppLanguage.TR
    ): Result<PendingLoginSession> {
        val trimmed = responseBody.trim()
        if (httpStatus !in 200..299) {
            val errCode = extractErrorMessage(trimmed)
            return Result.failure(IllegalStateException(mapOAuthError(errCode, lang)))
        }
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return Result.failure(IllegalStateException(mapOAuthError("network-request-failed", lang)))
        }
        val needConfirmation = readJsonBool(trimmed, "needConfirmation") == true
        if (needConfirmation) {
            return Result.failure(
                IllegalStateException(mapOAuthError("account-exists-with-different-credential", lang))
            )
        }
        val uid = readJsonString(trimmed, "localId")
        val idToken = readJsonString(trimmed, "idToken")
        val refreshToken = readJsonString(trimmed, "refreshToken")
        val expiresInSec = readJsonString(trimmed, "expiresIn").toLongOrNull()?.coerceAtLeast(120L) ?: 3600L
        val email = readJsonString(trimmed, "email").lowercase(Locale.ROOT)
        val displayName = readJsonString(trimmed, "displayName")
            .ifBlank { readJsonString(trimmed, "fullName") }
            .take(50)
        val isNewUser = readJsonBool(trimmed, "isNewUser") == true

        if (!UID_REGEX.matches(uid) || idToken.isBlank()) {
            return Result.failure(IllegalStateException(mapOAuthError("unknown", lang)))
        }
        if (!AccountAuthService.isValidEmail(email)) {
            return Result.failure(IllegalStateException(mapOAuthError("oauth-email-required", lang)))
        }

        return Result.success(
            PendingLoginSession(
                uid = uid,
                email = email,
                idToken = idToken,
                refreshToken = refreshToken,
                expiresInSec = expiresInSec,
                oauthProvider = provider.id,
                oauthDisplayName = displayName,
                oauthPreferredUsername = preferredUsername.trim(),
                isNewOAuthUser = isNewUser
            )
        )
    }

    // ==================== Runtime Custom Tabs Launch & Callback Handling ====================

    fun isOAuthCallbackIntent(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        val scheme = data.scheme?.lowercase(Locale.ROOT).orEmpty()
        val host = data.host?.lowercase(Locale.ROOT).orEmpty()
        return (scheme == "genericidp" && host == "firebase.auth") ||
            (scheme == "fb$FACEBOOK_APP_ID" && host == "authorize")
    }

    fun launchOAuthFlow(
        context: Context,
        provider: OAuthProvider,
        preferredUsername: String = "",
        profileDraft: LocalProfileConfig? = null,
        lang: AppLanguage = AppLanguage.TR,
        onOtpReady: (PendingOtpChallenge) -> Unit,
        onError: (String) -> Unit
    ) {
        val eventId = generateRandomHex(16)
        val sessionId = generateRandomHex(16)
        val authUrl = when (provider) {
            OAuthProvider.FACEBOOK -> buildFacebookOAuthUrl(state = eventId)
            OAuthProvider.GOOGLE -> {
                val sha1Hex = readAppSigningSha1Hex(context)
                buildFirebaseHandlerUrl(
                    apiKey = AnalyticsService.firebaseApiKey(),
                    packageName = context.packageName,
                    sha1CertHex = sha1Hex,
                    provider = provider,
                    eventId = eventId,
                    sessionId = sessionId
                )
            }
        }
        if (!SecurityGuards.isSafePublicHttpsUrl(authUrl, 2048)) {
            val msg = mapOAuthError("unauthorized-domain", lang)
            oauthErrorMessage = msg
            onError(msg)
            return
        }

        val gen = ++flowGeneration
        oauthErrorMessage = null
        oauthBusyProvider = provider
        handlingCallback = false
        pendingRequest = PendingOAuthRequest(
            generation = gen,
            provider = provider,
            eventId = eventId,
            sessionId = sessionId,
            preferredUsername = preferredUsername.trim(),
            profileDraft = profileDraft,
            lang = lang,
            startedAtMs = System.currentTimeMillis(),
            onOtpReady = onOtpReady,
            onError = onError
        )

        val uri = Uri.parse(authUrl)
        val opened = runCatching {
            val customTabsIntent = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            customTabsIntent.launchUrl(context, uri)
            true
        }.getOrElse {
            runCatching {
                val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(viewIntent)
                true
            }.getOrDefault(false)
        }

        if (!opened) {
            if (pendingRequest?.generation == gen) {
                pendingRequest = null
            }
            oauthBusyProvider = null
            val msg = mapOAuthError("no-browser", lang)
            oauthErrorMessage = msg
            onError(msg)
        }
    }

    fun handleIncomingCallbackIntent(
        context: Context,
        intent: Intent
    ) {
        val req = pendingRequest ?: return
        handlingCallback = true

        val dataUri = intent.data
        val scheme = dataUri?.scheme?.lowercase(Locale.ROOT).orEmpty()
        val parsed = if (scheme == "fb$FACEBOOK_APP_ID") {
            parseFacebookOAuthCallback(
                expectedState = req.eventId,
                callbackUriString = dataUri?.toString()
            )
        } else {
            val incomingEventId = intent.getStringExtra("eventId") ?: dataUri?.getQueryParameter("eventId")
            val incomingLink = intent.getStringExtra("link") ?: dataUri?.getQueryParameter("link")
            val incomingError = intent.getStringExtra("firebaseError") ?: dataUri?.getQueryParameter("firebaseError")
            parseGenericIdpCallback(req.eventId, incomingEventId, incomingLink, incomingError)
        }

        when (parsed) {
            is OAuthCallbackParseResult.Ignored -> {
                handlingCallback = false
                return
            }
            is OAuthCallbackParseResult.Error -> {
                pendingRequest = null
                handlingCallback = false
                oauthBusyProvider = null
                val msg = mapOAuthError(parsed.errorCode, req.lang)
                oauthErrorMessage = msg
                req.onError(msg)
                return
            }
            is OAuthCallbackParseResult.Success -> {
                pendingRequest = null
                completeIdpExchangeAndOtp(
                    req = req,
                    idpExchange = {
                        exchangeIdpCallbackForPendingSession(
                            requestUri = parsed.linkUrl,
                            sessionId = req.sessionId,
                            provider = req.provider,
                            preferredUsername = req.preferredUsername,
                            lang = req.lang
                        )
                    }
                )
            }
            is OAuthCallbackParseResult.SuccessAccessToken -> {
                pendingRequest = null
                completeIdpExchangeAndOtp(
                    req = req,
                    idpExchange = {
                        exchangeFacebookAccessTokenForPendingSession(
                            accessToken = parsed.accessToken,
                            preferredUsername = req.preferredUsername,
                            lang = req.lang
                        )
                    }
                )
            }
        }
    }

    private fun completeIdpExchangeAndOtp(
        req: PendingOAuthRequest,
        idpExchange: suspend () -> Result<PendingLoginSession>
    ) {
        serviceScope.launch {
            try {
                val idpResult = idpExchange()
                val pendingSession = idpResult.getOrElse { err ->
                    val msg = err.message ?: mapOAuthError("unknown", req.lang)
                    oauthErrorMessage = msg
                    oauthBusyProvider = null
                    handlingCallback = false
                    req.onError(msg)
                    return@launch
                }

                // Mandatory 6-digit email OTP gate: session is NEVER saved until OTP verifies!
                AccountAuthService.startOAuthOtpChallenge(
                    pendingSession = pendingSession,
                    profileDraft = req.profileDraft,
                    lang = req.lang
                ).onSuccess { challenge ->
                    oauthErrorMessage = null
                    oauthBusyProvider = null
                    handlingCallback = false
                    req.onOtpReady(challenge)
                }.onFailure { err ->
                    val msg = err.message ?: mapOAuthError("network-request-failed", req.lang)
                    oauthErrorMessage = msg
                    oauthBusyProvider = null
                    handlingCallback = false
                    req.onError(msg)
                }
            } catch (err: Exception) {
                if (err is CancellationException) throw err
                val msg = mapOAuthError("unknown", req.lang)
                oauthErrorMessage = msg
                oauthBusyProvider = null
                handlingCallback = false
                req.onError(msg)
            }
        }
    }

    fun notifyActivityResumedWithoutCallback() {
        val req = pendingRequest ?: return
        if (handlingCallback) return
        if (System.currentTimeMillis() - req.startedAtMs < 1100L) return
        pendingRequest = null
        oauthBusyProvider = null
        val msg = mapOAuthError("popup-closed-by-user", req.lang)
        oauthErrorMessage = msg
        req.onError(msg)
    }

    private suspend fun exchangeIdpCallbackForPendingSession(
        requestUri: String,
        sessionId: String,
        provider: OAuthProvider,
        preferredUsername: String,
        lang: AppLanguage
    ): Result<PendingLoginSession> {
        val payload = JSONObject()
            .put("requestUri", requestUri)
            .put("sessionId", sessionId)
            .put("returnIdpCredential", true)
            .put("returnSecureToken", true)
            .toString()
        return postSignInWithIdp(payload, provider, preferredUsername, lang)
    }

    private suspend fun exchangeFacebookAccessTokenForPendingSession(
        accessToken: String,
        preferredUsername: String,
        lang: AppLanguage
    ): Result<PendingLoginSession> {
        val postBody = "access_token=${URLEncoder.encode(accessToken, "UTF-8")}&providerId=${OAuthProvider.FACEBOOK.firebaseProviderId}"
        val payload = JSONObject()
            .put("postBody", postBody)
            .put("requestUri", "https://$FIREBASE_AUTH_DOMAIN/__/auth/handler")
            .put("returnIdpCredential", true)
            .put("returnSecureToken", true)
            .toString()
        return postSignInWithIdp(payload, OAuthProvider.FACEBOOK, preferredUsername, lang)
    }

    private suspend fun postSignInWithIdp(
        payload: String,
        provider: OAuthProvider,
        preferredUsername: String,
        lang: AppLanguage
    ): Result<PendingLoginSession> = withContext(Dispatchers.IO) {
        val url = "https://$IDENTITY_TOOLKIT_HOST/v1/accounts:signInWithIdp?key=${
            URLEncoder.encode(AnalyticsService.firebaseApiKey(), "UTF-8")
        }"
        if (!SecurityGuards.isSafePublicHttpsUrl(url, 2048) || !SecurityGuards.isPublicHostResolved(IDENTITY_TOOLKIT_HOST)) {
            return@withContext Result.failure(IllegalStateException(mapOAuthError("network-request-failed", lang)))
        }

        var conn: HttpsURLConnection? = null
        try {
            conn = (URL(url).openConnection() as? HttpsURLConnection)?.apply {
                connectTimeout = 9000
                readTimeout = 12000
                instanceFollowRedirects = false
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                doOutput = true
            } ?: return@withContext Result.failure(IllegalStateException(mapOAuthError("network-request-failed", lang)))
            BufferedWriter(OutputStreamWriter(conn.outputStream, Charsets.UTF_8)).use { it.write(payload) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            parseSignInWithIdpResponse(code, body, provider, preferredUsername, lang)
        } catch (_: Exception) {
            Result.failure(IllegalStateException(mapOAuthError("network-request-failed", lang)))
        } finally {
            conn?.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun readAppSigningSha1Hex(context: Context): String {
        return runCatching {
            val pm = context.packageManager
            val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pkg = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val sigs = pkg.signingInfo?.let { info ->
                    if (info.hasMultipleSigners()) {
                        info.apkContentsSigners
                    } else {
                        info.signingCertificateHistory?.takeIf { it.isNotEmpty() } ?: info.apkContentsSigners
                    }
                }
                sigs?.firstOrNull()?.toByteArray()
            } else {
                val pkg = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                pkg.signatures?.firstOrNull()?.toByteArray()
            }
            if (certBytes == null || certBytes.isEmpty()) return@runCatching ""
            val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
            digest.joinToString("") { "%02x".format(it) }
        }.getOrDefault("")
    }

    private fun parseUrlEncodedParams(rawPart: String?, out: MutableMap<String, String>) {
        if (rawPart.isNullOrBlank()) return
        rawPart.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val eqIdx = pair.indexOf('=')
            val rawKey = if (eqIdx >= 0) pair.substring(0, eqIdx) else pair
            val rawVal = if (eqIdx >= 0) pair.substring(eqIdx + 1) else ""
            val key = runCatching { URLDecoder.decode(rawKey, "UTF-8") }.getOrDefault(rawKey).trim()
            val value = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal).trim()
            if (key.isNotEmpty()) {
                out[key] = value
            }
        }
    }

    private fun generateRandomHex(numBytes: Int): String {
        val bytes = ByteArray(numBytes)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun extractErrorMessage(jsonBody: String): String {
        val fromOrg = runCatching {
            JSONObject(jsonBody).optJSONObject("error")?.optString("message")?.trim().orEmpty()
        }.getOrNull()
        if (!fromOrg.isNullOrEmpty()) return fromOrg
        val match = Regex("\"message\"\\s*:\\s*\"([^\"]+)\"").find(jsonBody)
        return match?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun readJsonString(jsonBody: String, key: String): String {
        val fromOrg = runCatching {
            val obj = JSONObject(jsonBody)
            if (obj.has(key) && !obj.isNull(key)) obj.optString(key, "") else ""
        }.getOrNull()
        if (!fromOrg.isNullOrEmpty()) return fromOrg.trim()
        val match = Regex("\"${Regex.escape(key)}\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(jsonBody)
        return match?.groupValues?.getOrNull(1)?.replace("\\\"", "\"")?.replace("\\\\", "\\")?.trim().orEmpty()
    }

    private fun readJsonBool(jsonBody: String, key: String): Boolean? {
        val match = Regex("\"${Regex.escape(key)}\"\\s*:\\s*(true|false)", RegexOption.IGNORE_CASE).find(jsonBody)
        if (match != null) return match.groupValues.getOrNull(1).equals("true", ignoreCase = true)
        return runCatching {
            val obj = JSONObject(jsonBody)
            if (obj.has(key) && !obj.isNull(key)) obj.optBoolean(key) else null
        }.getOrNull()
    }
}
