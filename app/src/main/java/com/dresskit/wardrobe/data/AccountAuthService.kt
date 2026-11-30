package com.dresskit.wardrobe.data

import android.content.Context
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

sealed class LoginIdentifier {
    data class Email(val email: String) : LoginIdentifier()
    data class Username(val username: String) : LoginIdentifier()
    data object Invalid : LoginIdentifier()
}

data class LinkedAccountResult(
    val uid: String,
    val idToken: String,
    val email: String
)

data class SignedInAccountResult(
    val uid: String,
    val email: String,
    val profile: LocalProfileConfig
)

data class RefreshedTokenSession(
    val uid: String,
    val idToken: String,
    val refreshToken: String,
    val expiresInSec: Long
)

/**
 * Cross-platform Firebase Auth REST API client (accounts:update, accounts:signInWithPassword,
 * accounts:sendOobCode, securetoken refresh) and username-to-loginEmail lookup via existing
 * Firestore `usernames/{usernameLower}` documents.
 * Passwords are NEVER logged or included in error/telemetry messages.
 */
object AccountAuthService {

    private const val FIREBASE_PROJECT_ID = "dolabim-stats"
    private const val FS_BASE =
        "https://firestore.googleapis.com/v1/projects/$FIREBASE_PROJECT_ID/databases/(default)/documents"
    private const val MIN_VALID_EPOCH_MS = 1700000000001L
    private const val MAX_VALID_EPOCH_MS = 4102444800000L

    private val ALLOWED_HOSTS = setOf(
        "identitytoolkit.googleapis.com",
        "firestore.googleapis.com",
        "securetoken.googleapis.com"
    )
    private val EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")
    private val UID_REGEX = Regex("^[A-Za-z0-9_-]{1,128}$")

    fun isValidEmail(raw: String): Boolean {
        val clean = raw.trim().lowercase(Locale.ROOT)
        return clean.length in 5..160 && EMAIL_REGEX.matches(clean)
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
            "TOO_MANY_ATTEMPTS_TRY_LATER" -> localizedText(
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

    private val LOGIN_EMAIL_FIELD_REGEX =
        Regex("\"loginEmail\"\\s*:\\s*\\{\\s*\"stringValue\"\\s*:\\s*\"([^\"]*)\"")

    private fun readJsonStringField(jsonBody: String, key: String): String {
        val fromOrgJson = runCatching { JSONObject(jsonBody).optString(key, "") }.getOrNull()
        if (!fromOrgJson.isNullOrEmpty()) return fromOrgJson.trim()
        val pattern = Regex("\"${Regex.escape(key)}\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        val match = pattern.find(jsonBody) ?: return ""
        return match.groupValues.getOrNull(1)?.replace("\\\"", "\"")?.replace("\\\\", "\\")?.trim().orEmpty()
    }

    fun extractLoginEmailFromUsernameDocJson(jsonBody: String): String {
        val fromOrgJson = runCatching {
            JSONObject(jsonBody)
                .optJSONObject("fields")
                ?.optJSONObject("loginEmail")
                ?.optString("stringValue")
                ?.trim()
                .orEmpty()
        }.getOrNull()
        val candidate = (if (!fromOrgJson.isNullOrEmpty()) fromOrgJson else {
            LOGIN_EMAIL_FIELD_REGEX.find(jsonBody)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        }).lowercase(Locale.ROOT)
        return if (isValidEmail(candidate)) candidate else ""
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

    suspend fun linkEmailPasswordToCurrentAccount(
        context: Context,
        email: String,
        password: String,
        lang: AppLanguage = AppLanguage.TR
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
                email = linkedEmail
            )
            LinkedAccountResult(uid = nextUid, idToken = nextToken, email = linkedEmail)
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    suspend fun lookupLoginEmailForUsername(
        context: Context,
        rawUsername: String,
        lang: AppLanguage = AppLanguage.TR
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val norm = SocialProfileService.normalizeUsername(rawUsername)
            if (!SocialProfileService.isValidUsername(norm)) {
                throw IllegalArgumentException(
                    localizedText(lang, "Geçerli bir kullanıcı adı veya e-posta adresi gir.", "Enter a valid username or email address.")
                )
            }
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: throw IllegalStateException(localizedText(lang, "Sunucuya bağlanılamadı.", "Could not connect to server."))
            val (code, body) = getFirestoreDoc(
                "$FS_BASE/usernames/${URLEncoder.encode(norm, "UTF-8")}",
                creds.second
            )
            if (code == 404) {
                throw IllegalStateException(
                    localizedText(
                        lang,
                        "Bu kullanıcı adı bulunamadı. Kullanıcı adını veya e-posta adresini kontrol et.",
                        "Username not found. Please check your username or email."
                    )
                )
            }
            if (code !in 200..299) {
                throw IllegalStateException(
                    SocialProfileService.formatFsError(
                        code,
                        body,
                        localizedText(lang, "Kullanıcı bilgisi alınamadı", "Could not look up username")
                    )
                )
            }
            val email = extractLoginEmailFromUsernameDocJson(body)
            if (email.isBlank()) {
                throw IllegalStateException(
                    localizedText(
                        lang,
                        "Bu kullanıcı adına bağlı e-posta/şifre bulunamadı. Önce hesabına şifre eklemelisin.",
                        "No email/password is linked to this username. Add a password to your account first."
                    )
                )
            }
            email
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    suspend fun resolveEmailFromIdentifier(
        context: Context,
        rawIdentifier: String,
        lang: AppLanguage = AppLanguage.TR
    ): Result<String> {
        return when (val parsed = parseLoginIdentifier(rawIdentifier)) {
            is LoginIdentifier.Email -> {
                if (!isValidEmail(parsed.email)) {
                    Result.failure(IllegalArgumentException(mapFirebaseAuthError("INVALID_EMAIL", lang)))
                } else {
                    Result.success(parsed.email)
                }
            }
            is LoginIdentifier.Username -> lookupLoginEmailForUsername(context, parsed.username, lang)
            LoginIdentifier.Invalid -> Result.failure(
                IllegalArgumentException(
                    localizedText(lang, "Lütfen kullanıcı adını veya e-posta adresini gir.", "Please enter your username or email address.")
                )
            )
        }
    }

    suspend fun registerAccountWithCredentials(
        context: Context,
        profileDraft: LocalProfileConfig,
        username: String,
        email: String,
        password: String,
        confirmPassword: String,
        items: List<ClothingItem>,
        outfits: List<Outfit>,
        lang: AppLanguage = AppLanguage.TR
    ): Result<LocalProfileConfig> = withContext(Dispatchers.IO) {
        runCatching {
            val norm = SocialProfileService.normalizeUsername(username)
            if (!SocialProfileService.isValidUsername(norm)) {
                throw IllegalArgumentException(
                    localizedText(lang, "Kullanıcı adı 3-24 karakter olmalı (a-z, 0-9, _, .).", "Username must be 3-24 chars (a-z, 0-9, _, .).")
                )
            }
            val alreadyLinked = AnalyticsService.isEmailLinked(context)
            var linkedEmail = AnalyticsService.getAuthEmail(context)
            if (!alreadyLinked) {
                val cleanEmail = email.trim().lowercase(Locale.ROOT)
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
            if (!alreadyLinked) {
                val linked = linkEmailPasswordToCurrentAccount(context, email, password, lang).getOrElse { throw it }
                linkedEmail = linked.email
            }
            val nextDraft = profileDraft.copy(
                username = norm,
                displayName = profileDraft.displayName.trim().ifBlank { norm }
            )
            val saved = SocialProfileService.saveAndSyncProfile(
                context = context,
                draft = nextDraft,
                items = items,
                outfits = outfits,
                explicitLoginEmail = linkedEmail
            ).getOrElse { throw it }
            AnalyticsService.trackFeature("account_register")
            saved
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    suspend fun addCredentialsToExistingAccount(
        context: Context,
        email: String,
        password: String,
        confirmPassword: String,
        lang: AppLanguage = AppLanguage.TR
    ): Result<LinkedAccountResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanEmail = email.trim().lowercase(Locale.ROOT)
            if (!isValidEmail(cleanEmail)) {
                throw IllegalArgumentException(mapFirebaseAuthError("INVALID_EMAIL", lang))
            }
            validatePassword(password, confirmPassword, lang)?.let { throw IllegalArgumentException(it) }

            val linked = linkEmailPasswordToCurrentAccount(context, cleanEmail, password, lang).getOrElse { throw it }
            val localProfile = SocialProfileService.loadLocalProfile(context)
            val cleanUser = SocialProfileService.normalizeUsername(localProfile.username)
            if (cleanUser.isNotEmpty() && SocialProfileService.isValidUsername(cleanUser)) {
                val fields = buildUsernameDocumentFields(
                    uid = linked.uid,
                    username = cleanUser,
                    updatedAtMs = System.currentTimeMillis(),
                    loginEmail = linked.email
                )
                val (uCode, uBody) = patchFirestoreDoc(
                    "$FS_BASE/usernames/${URLEncoder.encode(cleanUser, "UTF-8")}",
                    linked.idToken,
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
            AnalyticsService.trackFeature("account_link_email")
            linked
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    suspend fun signInWithIdentifier(
        context: Context,
        identifier: String,
        password: String,
        lang: AppLanguage = AppLanguage.TR
    ): Result<SignedInAccountResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (password.isEmpty()) {
                throw IllegalArgumentException(mapFirebaseAuthError("MISSING_PASSWORD", lang))
            }
            val email = resolveEmailFromIdentifier(context, identifier, lang).getOrElse { throw it }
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
            AnalyticsService.saveAuthenticatedSession(
                context = context,
                uid = uid,
                idToken = idToken,
                refreshToken = refreshToken,
                expiresInSec = expSec,
                email = signedEmail
            )
            SocialProfileService.invalidateProfileHeaderCache()
            val hydrated = SocialProfileService.hydrateLocalProfileFromCloudSync(context, uid, idToken)
            AnalyticsService.trackFeature("account_sign_in")
            SignedInAccountResult(uid = uid, email = signedEmail, profile = hydrated)
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    suspend fun sendPasswordReset(
        context: Context,
        identifier: String,
        lang: AppLanguage = AppLanguage.TR
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val email = resolveEmailFromIdentifier(context, identifier, lang).getOrElse { throw it }
            val (code, body) = postIdentityToolkit(
                "accounts:sendOobCode",
                JSONObject()
                    .put("requestType", "PASSWORD_RESET")
                    .put("email", email)
            )
            if (code !in 200..299) {
                throw IllegalStateException(mapFirebaseAuthError(extractAuthErrorCode(body), lang))
            }
            AnalyticsService.trackFeature("account_password_reset")
            email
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
        return execHttps(method = "POST", url = url, token = null, jsonBody = payload.toString(), overridePatch = false)
    }

    private fun getFirestoreDoc(url: String, idToken: String): Pair<Int, String> {
        return execHttps(method = "GET", url = url, token = idToken, jsonBody = null, overridePatch = false)
    }

    private fun patchFirestoreDoc(url: String, idToken: String, jsonBody: String): Pair<Int, String> {
        return execHttps(method = "POST", url = url, token = idToken, jsonBody = jsonBody, overridePatch = true)
    }

    private fun execHttps(
        method: String,
        url: String,
        token: String?,
        jsonBody: String?,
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
                if (jsonBody != null) {
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    doOutput = true
                }
            } ?: return 0 to ""
            if (jsonBody != null) {
                BufferedWriter(OutputStreamWriter(conn.outputStream, Charsets.UTF_8)).use { it.write(jsonBody) }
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
