package com.dresskit.wardrobe.data

import android.content.Context
import android.net.Uri
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.LocalProfileConfig
import com.dresskit.wardrobe.model.localizedText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection
import kotlin.math.ceil

enum class ReportReason(val key: String, val labelTr: String, val labelEn: String) {
    NUDITY("nudity", "Çıplaklık veya cinsel içerik", "Nudity or sexual content"),
    VIOLENCE("violence", "Şiddet veya rahatsız edici görsel", "Violence or graphic content"),
    HARASSMENT("harassment", "Küfür, hakaret veya taciz", "Profanity, harassment, or abuse"),
    SPAM("spam", "Spam veya dolandırıcılık", "Spam or scam"),
    CHILD_SAFETY("child_safety", "Çocuk güvenliği ihlali", "Child safety violation"),
    IMPERSONATION("impersonation", "Taklit hesap", "Impersonation"),
    OTHER("other", "Diğer", "Other")
}

enum class AiOutputReportReason(val key: String, val labelTr: String, val labelEn: String) {
    INAPPROPRIATE("inappropriate", "Uygunsuz veya müstehcen görsel", "Inappropriate or explicit image"),
    HARMFUL("harmful", "Zararlı, şiddet veya nefret içeriği", "Harmful, violent, or hateful content"),
    DISTORTED("distorted", "Bozuk, hatalı veya yanıltıcı sonuç", "Distorted, inaccurate, or misleading output"),
    OTHER("other", "Diğer", "Other")
}

data class BanStatusRecord(
    val uid: String,
    val mode: String, // "banned" | "muted"
    val reason: String,
    val expiresAtMs: Long,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val bannedBy: String
)

data class UserQuotaRecord(
    val uid: String,
    val dayKey: String,
    val dailyPostCount: Int = 0,
    val dailyVideoPostCount: Int = 0,
    val dailyBorrowCount: Int = 0,
    val dailyReportCount: Int = 0,
    val lastPostAtMs: Long = 0L,
    val lastCommentAtMs: Long = 0L,
    val lastDmAtMs: Long = 0L,
    val communityGuidelinesAcceptedAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

data class UgcReportRecord(
    val reportId: String,
    val reporterUid: String,
    val reporterUsername: String,
    val targetType: String,
    val targetId: String,
    val targetOwnerUid: String,
    val targetOwnerUsername: String,
    val convId: String,
    val reason: String,
    val details: String,
    val snapshotText: String,
    val status: String = "open",
    val createdAtMs: Long,
    val updatedAtMs: Long
)

class AccountRestrictedException(
    val ban: BanStatusRecord,
    override val message: String
) : IllegalStateException(message)

class RateLimitExceededException(
    override val message: String
) : IllegalStateException(message)

/**
 * Anti-Spam Rate Limits, Firestore User Quotas (11 fields), Ban/Mute Protection (7 fields),
 * UGC Reporting (14 fields), Community Guidelines Consent, Strict Social Media Magic-Byte Guard,
 * and In-App Permanent Account Deletion (1:1 parity with Web `docs/js/safety-guard.js`).
 */
object SafetyAndModerationService {

    private const val FIREBASE_PROJECT_ID = "dolabim-stats"
    private const val FS_BASE =
        "https://firestore.googleapis.com/v1/projects/$FIREBASE_PROJECT_ID/databases/(default)/documents"
    private const val IDENTITY_BASE = "https://identitytoolkit.googleapis.com/v1"

    private const val PREFS_RATE = "dolabim_rate_guard_v1"
    private const val PREFS_SAFETY = "dolabim_safety_v1"
    private const val KEY_HIDDEN_REPORTS = "hidden_reports_json"
    private const val KEY_AI_OUTPUT_REPORTS = "ai_output_reports_json"

    private const val MIN_VALID_EPOCH_MS = 1700000000001L
    private const val MAX_VALID_EPOCH_MS = 4102444800000L
    private const val BAN_CACHE_TTL_MS = 60_000L
    private const val QUOTA_CACHE_TTL_MS = 20_000L

    const val DAILY_POSTS_LIMIT = 3
    const val DAILY_VIDEO_POSTS_LIMIT = 1
    const val POST_COOLDOWN_MS = 120_000L
    const val COMMENT_COOLDOWN_MS = 8_000L
    const val HOURLY_COMMENTS_LIMIT = 25
    const val DM_BURST_COUNT = 5
    const val DM_BURST_WINDOW_MS = 10_000L
    const val HOURLY_DMS_LIMIT = 120
    const val DM_DUPLICATE_LIMIT = 3
    const val DM_MEDIA_COOLDOWN_MS = 10_000L
    const val FOLLOW_LIKE_DEBOUNCE_MS = 3_000L
    const val DAILY_BORROWS_LIMIT = 5
    const val BORROW_REJECTION_COOLDOWN_MS = 24L * 60L * 60L * 1000L
    const val DAILY_REPORTS_LIMIT = 15
    const val MAX_SOCIAL_IMAGE_BYTES = 15L * 1024L * 1024L

    val REPORT_TARGET_TYPES: Set<String> = setOf(
        "post",
        "private_post",
        "comment",
        "profile",
        "dm_message",
        "showcase_item"
    )

    val VALID_REPORT_REASONS: Set<String> = ReportReason.entries.map { it.key }.toSet()

    private val ALLOWED_HOSTS = setOf(
        "firestore.googleapis.com",
        "identitytoolkit.googleapis.com"
    )
    private val REPORT_ID_REGEX = Regex("^[A-Za-z0-9_-]{8,64}$")
    private val USERNAME_STRICT_REGEX = Regex("^[a-z0-9][a-z0-9_.]{1,22}[a-z0-9]$")
    private val secureRandom = SecureRandom()

    private data class CachedBan(val ban: BanStatusRecord?, val fetchedAtMs: Long)
    private data class CachedQuota(val quota: UserQuotaRecord?, val fetchedAtMs: Long)

    private val banCache = ConcurrentHashMap<String, CachedBan>()
    private val quotaCache = ConcurrentHashMap<String, CachedQuota>()
    private val debounceMap = ConcurrentHashMap<String, Long>()

    fun safeNowMs(): Long = System.currentTimeMillis().coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS - 5000L)

    fun getUtcDayKey(nowMs: Long = safeNowMs()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(nowMs))
    }

    fun clearSafetyCaches() {
        banCache.clear()
        quotaCache.clear()
        debounceMap.clear()
        MediaModerationClient.clearSessionCache()
    }

    // ==================== Firestore Value Helpers ====================

    private fun strVal(v: String): JSONObject = JSONObject().put("stringValue", v)
    private fun intVal(v: Long): JSONObject = JSONObject().put("integerValue", v.coerceIn(0L, MAX_VALID_EPOCH_MS).toString())
    private fun fsStr(fields: JSONObject?, key: String): String =
        fields?.optJSONObject(key)?.optString("stringValue", "").orEmpty()
    private fun fsInt(fields: JSONObject?, key: String): Long =
        fields?.optJSONObject(key)?.optString("integerValue", "0")?.toLongOrNull() ?: 0L

    private fun encSeg(seg: String): String = URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
    private fun encPath(path: String): String = path.split('/').joinToString("/") { encSeg(it) }

    private data class HttpRes(val ok: Boolean, val code: Int, val body: String)

    private fun execFs(
        method: String,
        path: String,
        token: String,
        bodyObj: JSONObject? = null,
        query: String = ""
    ): HttpRes {
        val fullUrl = "$FS_BASE/${encPath(path)}$query"
        return execHttps(method, fullUrl, token, bodyObj)
    }

    private fun execHttps(
        method: String,
        fullUrl: String,
        bearerToken: String?,
        bodyObj: JSONObject? = null
    ): HttpRes {
        val uri = runCatching { URI(fullUrl) }.getOrNull() ?: return HttpRes(false, 0, "")
        val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return HttpRes(false, 0, "")
        if (host !in ALLOWED_HOSTS) return HttpRes(false, 0, "")
        var conn: HttpsURLConnection? = null
        return try {
            val isPatch = method == "PATCH"
            conn = (URL(fullUrl).openConnection() as HttpsURLConnection).apply {
                connectTimeout = 9000
                readTimeout = 9000
                instanceFollowRedirects = false
                requestMethod = if (isPatch) "POST" else method
                if (!bearerToken.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $bearerToken")
                }
                if (isPatch) {
                    setRequestProperty("X-HTTP-Method-Override", "PATCH")
                }
                if (bodyObj != null) {
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    doOutput = true
                }
            }
            if (bodyObj != null) {
                BufferedWriter(OutputStreamWriter(conn.outputStream, Charsets.UTF_8)).use {
                    it.write(bodyObj.toString())
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            HttpRes(code in 200..299, code, body)
        } catch (_: Exception) {
            HttpRes(false, 0, "")
        } finally {
            conn?.disconnect()
        }
    }

    fun generateReportId(nowMs: Long = safeNowMs()): String {
        val bytes = ByteArray(6)
        secureRandom.nextBytes(bytes)
        val hex = bytes.joinToString("") { "%02x".format(it) }
        return "rep_${nowMs}_$hex".take(64)
    }

    // ==================== Exact Schema Builders & Parsers ====================

    fun buildUserQuotaFieldMap(q: UserQuotaRecord): LinkedHashMap<String, Any> = linkedMapOf(
        "uid" to q.uid,
        "dayKey" to q.dayKey,
        "dailyPostCount" to q.dailyPostCount.coerceIn(0, DAILY_POSTS_LIMIT).toLong(),
        "dailyVideoPostCount" to q.dailyVideoPostCount.coerceIn(0, DAILY_VIDEO_POSTS_LIMIT).toLong(),
        "dailyBorrowCount" to q.dailyBorrowCount.coerceIn(0, DAILY_BORROWS_LIMIT).toLong(),
        "dailyReportCount" to q.dailyReportCount.coerceIn(0, DAILY_REPORTS_LIMIT).toLong(),
        "lastPostAtMs" to q.lastPostAtMs.coerceAtLeast(0L),
        "lastCommentAtMs" to q.lastCommentAtMs.coerceAtLeast(0L),
        "lastDmAtMs" to q.lastDmAtMs.coerceAtLeast(0L),
        "communityGuidelinesAcceptedAtMs" to q.communityGuidelinesAcceptedAtMs.coerceAtLeast(0L),
        "updatedAtMs" to q.updatedAtMs.coerceAtLeast(0L)
    )

    fun buildUserQuotaFields(q: UserQuotaRecord): JSONObject = JSONObject().apply {
        buildUserQuotaFieldMap(q).forEach { (k, v) ->
            when (v) {
                is Long -> put(k, intVal(v))
                else -> put(k, strVal(v.toString()))
            }
        }
    }

    fun parseUserQuotaDoc(doc: JSONObject?, fallbackUid: String = ""): UserQuotaRecord? {
        val f = doc?.optJSONObject("fields") ?: return null
        return UserQuotaRecord(
            uid = fsStr(f, "uid").ifBlank { fallbackUid },
            dayKey = fsStr(f, "dayKey").ifBlank { getUtcDayKey() },
            dailyPostCount = fsInt(f, "dailyPostCount").toInt().coerceAtLeast(0),
            dailyVideoPostCount = fsInt(f, "dailyVideoPostCount").toInt().coerceAtLeast(0),
            dailyBorrowCount = fsInt(f, "dailyBorrowCount").toInt().coerceAtLeast(0),
            dailyReportCount = fsInt(f, "dailyReportCount").toInt().coerceAtLeast(0),
            lastPostAtMs = fsInt(f, "lastPostAtMs").coerceAtLeast(0L),
            lastCommentAtMs = fsInt(f, "lastCommentAtMs").coerceAtLeast(0L),
            lastDmAtMs = fsInt(f, "lastDmAtMs").coerceAtLeast(0L),
            communityGuidelinesAcceptedAtMs = fsInt(f, "communityGuidelinesAcceptedAtMs").coerceAtLeast(0L),
            updatedAtMs = fsInt(f, "updatedAtMs").coerceAtLeast(0L)
        )
    }

    fun parseBanDoc(doc: JSONObject?): BanStatusRecord? {
        val f = doc?.optJSONObject("fields") ?: return null
        val docId = doc.optString("name", "").substringAfterLast('/')
        val uid = fsStr(f, "uid").ifBlank { docId }
        val mode = fsStr(f, "mode")
        if (uid.isBlank() || (mode != "banned" && mode != "muted")) return null
        return BanStatusRecord(
            uid = uid,
            mode = mode,
            reason = fsStr(f, "reason").take(240),
            expiresAtMs = fsInt(f, "expiresAtMs").coerceAtLeast(0L),
            createdAtMs = fsInt(f, "createdAtMs").coerceAtLeast(0L),
            updatedAtMs = fsInt(f, "updatedAtMs").coerceAtLeast(0L),
            bannedBy = fsStr(f, "bannedBy")
        )
    }

    fun buildReportFieldMap(r: UgcReportRecord): LinkedHashMap<String, Any> = linkedMapOf(
        "reportId" to r.reportId.take(64),
        "reporterUid" to r.reporterUid.take(128),
        "reporterUsername" to r.reporterUsername.take(24),
        "targetType" to r.targetType,
        "targetId" to r.targetId.take(80),
        "targetOwnerUid" to r.targetOwnerUid.take(128),
        "targetOwnerUsername" to r.targetOwnerUsername.take(24),
        "convId" to r.convId.take(257),
        "reason" to r.reason,
        "details" to r.details.take(240),
        "snapshotText" to r.snapshotText.take(240),
        "status" to "open",
        "createdAtMs" to r.createdAtMs,
        "updatedAtMs" to maxOf(r.createdAtMs, r.updatedAtMs)
    )

    fun buildReportFields(r: UgcReportRecord): JSONObject = JSONObject().apply {
        buildReportFieldMap(r).forEach { (k, v) ->
            when (v) {
                is Long -> put(k, intVal(v))
                else -> put(k, strVal(v.toString()))
            }
        }
    }

    // ==================== Ban / Mute Protection (`banned_users/{uid}`) ====================

    fun isBanActive(ban: BanStatusRecord?, nowMs: Long = safeNowMs()): Boolean {
        if (ban == null || (ban.mode != "banned" && ban.mode != "muted")) return false
        if (ban.expiresAtMs == 0L) return true
        return nowMs <= ban.expiresAtMs
    }

    fun formatBanStatusMessage(
        ban: BanStatusRecord?,
        lang: AppLanguage = AppLanguage.TR,
        nowMs: Long = safeNowMs()
    ): String {
        if (ban == null || !isBanActive(ban, nowMs)) return ""
        val reasonPart = if (ban.reason.isNotBlank()) " (${ban.reason})" else ""
        val expiryText = if (ban.expiresAtMs == 0L) {
            localizedText(lang, "Kalıcı", "Permanent")
        } else {
            val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", if (lang == AppLanguage.TR) Locale.forLanguageTag("tr-TR") else Locale.US)
            fmt.format(Date(ban.expiresAtMs))
        }
        return if (ban.mode == "banned") {
            localizedText(
                lang,
                "Hesabın sosyal erişime kısıtlandı$reasonPart. Süre: $expiryText.",
                "Your account is restricted from social actions$reasonPart. Duration: $expiryText."
            )
        } else {
            localizedText(
                lang,
                "Hesabın geçici olarak susturuldu$reasonPart. Bitiş: $expiryText.",
                "Your account is temporarily muted$reasonPart. Ends: $expiryText."
            )
        }
    }

    fun getCachedActiveBan(context: Context): BanStatusRecord? {
        val uid = AnalyticsService.getCurrentUid(context)
        if (uid.isBlank()) return null
        val cached = banCache[uid] ?: return null
        return cached.ban?.takeIf { isBanActive(it) }
    }

    suspend fun fetchMyBanStatus(
        context: Context,
        forceFresh: Boolean = false
    ): BanStatusRecord? = withContext(Dispatchers.IO) {
        val creds = AnalyticsService.getOrCreateAuthCredentials(context) ?: return@withContext null
        val (uid, token) = creds
        val cached = banCache[uid]
        if (!forceFresh && cached != null && (System.currentTimeMillis() - cached.fetchedAtMs) < BAN_CACHE_TTL_MS) {
            return@withContext cached.ban?.takeIf { isBanActive(it) }
        }
        val res = execFs("GET", "banned_users/$uid", token)
        if (res.code == 404) {
            banCache[uid] = CachedBan(null, System.currentTimeMillis())
            return@withContext null
        }
        if (!res.ok) {
            return@withContext cached?.ban?.takeIf { isBanActive(it) }
        }
        val parsed = runCatching { parseBanDoc(JSONObject(res.body)) }.getOrNull()
        banCache[uid] = CachedBan(parsed, System.currentTimeMillis())
        parsed?.takeIf { isBanActive(it) }
    }

    suspend fun assertNotBannedOrMuted(
        context: Context,
        action: String = "social_write",
        lang: AppLanguage = AppLanguage.TR
    ) {
        val ban = fetchMyBanStatus(context) ?: return
        if (!isBanActive(ban)) return
        val mutedBlocked = action == "post" || action == "comment" || action == "dm" || action == "borrow"
        if (ban.mode == "banned" || (ban.mode == "muted" && mutedBlocked)) {
            throw AccountRestrictedException(ban, formatBanStatusMessage(ban, lang))
        }
    }

    // ==================== Server `user_quotas/{uid}` Sync (Exact 11 fields) ====================

    suspend fun fetchUserQuota(
        context: Context,
        forceFresh: Boolean = false
    ): UserQuotaRecord? = withContext(Dispatchers.IO) {
        val creds = AnalyticsService.getOrCreateAuthCredentials(context) ?: return@withContext null
        val (uid, token) = creds
        val cached = quotaCache[uid]
        if (!forceFresh && cached != null && (System.currentTimeMillis() - cached.fetchedAtMs) < QUOTA_CACHE_TTL_MS) {
            return@withContext cached.quota
        }
        val res = execFs("GET", "user_quotas/$uid", token)
        if (res.code == 404) {
            quotaCache[uid] = CachedQuota(null, System.currentTimeMillis())
            return@withContext null
        }
        if (!res.ok) return@withContext cached?.quota
        val parsed = runCatching { parseUserQuotaDoc(JSONObject(res.body), uid) }.getOrNull()
        if (parsed != null && parsed.communityGuidelinesAcceptedAtMs > 0L) {
            markGuidelinesAcceptedLocally(context, uid, parsed.communityGuidelinesAcceptedAtMs)
        }
        quotaCache[uid] = CachedQuota(parsed, System.currentTimeMillis())
        parsed
    }

    /**
     * Pure helper for 2-step UTC day rollover planning (unit-testable):
     * Returns `Pair(rolloverResetDocOrNull, nextDoc)`.
     * Preserves monotonic `last*AtMs` and immutable `communityGuidelinesAcceptedAtMs`.
     */
    fun computeQuotaTransition(
        existing: UserQuotaRecord?,
        uid: String,
        nowMs: Long,
        mutator: (UserQuotaRecord, Long) -> UserQuotaRecord
    ): Pair<UserQuotaRecord?, UserQuotaRecord> {
        val today = getUtcDayKey(nowMs)
        val base = existing ?: UserQuotaRecord(uid = uid, dayKey = today, updatedAtMs = nowMs)
        var rolloverResetDoc: UserQuotaRecord? = null
        val effectiveCurrent = if (existing != null && existing.dayKey.isNotBlank() && today > existing.dayKey) {
            val reset = existing.copy(
                dayKey = today,
                dailyPostCount = 0,
                dailyVideoPostCount = 0,
                dailyBorrowCount = 0,
                dailyReportCount = 0,
                updatedAtMs = maxOf(nowMs, existing.updatedAtMs)
            )
            rolloverResetDoc = reset
            reset
        } else {
            base.copy(
                uid = uid,
                dayKey = if (base.dayKey > today) base.dayKey else today
            )
        }
        val rawNext = mutator(effectiveCurrent, nowMs)
        val next = UserQuotaRecord(
            uid = uid,
            dayKey = if (rawNext.dayKey >= effectiveCurrent.dayKey) rawNext.dayKey else effectiveCurrent.dayKey,
            dailyPostCount = rawNext.dailyPostCount.coerceIn(0, DAILY_POSTS_LIMIT),
            dailyVideoPostCount = rawNext.dailyVideoPostCount.coerceIn(0, DAILY_VIDEO_POSTS_LIMIT),
            dailyBorrowCount = rawNext.dailyBorrowCount.coerceIn(0, DAILY_BORROWS_LIMIT),
            dailyReportCount = rawNext.dailyReportCount.coerceIn(0, DAILY_REPORTS_LIMIT),
            lastPostAtMs = maxOf(effectiveCurrent.lastPostAtMs, rawNext.lastPostAtMs),
            lastCommentAtMs = maxOf(effectiveCurrent.lastCommentAtMs, rawNext.lastCommentAtMs),
            lastDmAtMs = maxOf(effectiveCurrent.lastDmAtMs, rawNext.lastDmAtMs),
            communityGuidelinesAcceptedAtMs = if (effectiveCurrent.communityGuidelinesAcceptedAtMs > 0L) {
                effectiveCurrent.communityGuidelinesAcceptedAtMs
            } else {
                rawNext.communityGuidelinesAcceptedAtMs.coerceAtLeast(0L)
            },
            updatedAtMs = maxOf(nowMs, effectiveCurrent.updatedAtMs, rawNext.updatedAtMs)
        )
        return rolloverResetDoc to next
    }

    private suspend fun syncUserQuotaUpdate(
        context: Context,
        mutator: (UserQuotaRecord, Long) -> UserQuotaRecord
    ): UserQuotaRecord? = withContext(Dispatchers.IO) {
        val creds = AnalyticsService.getOrCreateAuthCredentials(context) ?: return@withContext null
        val (uid, token) = creds
        val nowMs = safeNowMs()
        val getRes = execFs("GET", "user_quotas/$uid", token)
        val existing = if (getRes.ok) runCatching { parseUserQuotaDoc(JSONObject(getRes.body), uid) }.getOrNull() else null
        val (rolloverResetDoc, nextDoc) = computeQuotaTransition(existing, uid, nowMs, mutator)

        if (rolloverResetDoc != null) {
            execFs("PATCH", "user_quotas/$uid", token, JSONObject().put("fields", buildUserQuotaFields(rolloverResetDoc)))
        }
        val patchRes = execFs("PATCH", "user_quotas/$uid", token, JSONObject().put("fields", buildUserQuotaFields(nextDoc)))
        if (patchRes.ok) {
            quotaCache[uid] = CachedQuota(nextDoc, System.currentTimeMillis())
            nextDoc
        } else {
            null
        }
    }

    // ==================== Community Guidelines Acceptance ====================

    private fun markGuidelinesAcceptedLocally(context: Context, uid: String, tsMs: Long) {
        if (uid.isBlank() || tsMs <= 0L) return
        context.applicationContext.getSharedPreferences(PREFS_SAFETY, Context.MODE_PRIVATE)
            .edit()
            .putLong("cg_accepted_$uid", tsMs)
            .apply()
    }

    fun hasAcceptedCommunityGuidelinesLocally(context: Context): Boolean {
        val uid = AnalyticsService.getCurrentUid(context)
        if (uid.isBlank()) return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS_SAFETY, Context.MODE_PRIVATE)
        if (prefs.getLong("cg_accepted_$uid", 0L) > 0L) return true
        return (quotaCache[uid]?.quota?.communityGuidelinesAcceptedAtMs ?: 0L) > 0L
    }

    suspend fun ensureCommunityGuidelinesAcceptedState(context: Context): Boolean {
        if (hasAcceptedCommunityGuidelinesLocally(context)) return true
        val quota = fetchUserQuota(context)
        if (quota != null && quota.communityGuidelinesAcceptedAtMs > 0L) {
            markGuidelinesAcceptedLocally(context, quota.uid, quota.communityGuidelinesAcceptedAtMs)
            return true
        }
        return false
    }

    suspend fun recordCommunityGuidelinesAcceptance(context: Context): Long {
        val uid = AnalyticsService.getCurrentUid(context)
        val nowMs = safeNowMs()
        if (uid.isNotBlank()) markGuidelinesAcceptedLocally(context, uid, nowMs)
        syncUserQuotaUpdate(context) { cur, t ->
            cur.copy(
                communityGuidelinesAcceptedAtMs = if (cur.communityGuidelinesAcceptedAtMs > 0L) cur.communityGuidelinesAcceptedAtMs else t,
                updatedAtMs = t
            )
        }
        AnalyticsService.trackFeature("community_guidelines_accept")
        return nowMs
    }

    // ==================== Local Rate Limit State & Checks (1:1 Web) ====================

    private data class LocalRateState(
        val dayKey: String,
        val dailyPostCount: Int,
        val dailyVideoPostCount: Int,
        val dailyBorrowCount: Int,
        val dailyReportCount: Int,
        val lastPostAtMs: Long,
        val lastCommentAtMs: Long,
        val commentTimestamps: MutableList<Long>,
        val lastCommentByPost: MutableMap<String, String>,
        val dmTimestamps: MutableList<Long>,
        val lastDmMediaAtMs: Long,
        val lastDmTextByConv: MutableMap<String, Pair<String, Int>>,
        val borrowRejections: MutableMap<String, Long>,
        val reportedTargets: MutableList<String>
    )

    private fun readLocalRateState(context: Context, uid: String): LocalRateState {
        val key = uid.ifBlank { "anon" }
        val today = getUtcDayKey()
        val prefs = context.applicationContext.getSharedPreferences(PREFS_RATE, Context.MODE_PRIVATE)
        val raw = prefs.getString("state_$key", null)
        if (raw.isNullOrBlank()) {
            return LocalRateState(
                dayKey = today,
                dailyPostCount = 0,
                dailyVideoPostCount = 0,
                dailyBorrowCount = 0,
                dailyReportCount = 0,
                lastPostAtMs = 0L,
                lastCommentAtMs = 0L,
                commentTimestamps = mutableListOf(),
                lastCommentByPost = mutableMapOf(),
                dmTimestamps = mutableListOf(),
                lastDmMediaAtMs = 0L,
                lastDmTextByConv = mutableMapOf(),
                borrowRejections = mutableMapOf(),
                reportedTargets = mutableListOf()
            )
        }
        return runCatching {
            val obj = JSONObject(raw)
            val sameDay = obj.optString("dayKey", "") == today
            val cTs = mutableListOf<Long>()
            obj.optJSONArray("commentTimestamps")?.let { arr ->
                for (i in 0 until arr.length()) arr.optLong(i).takeIf { it > 0L }?.let { cTs.add(it) }
            }
            val lastCm = mutableMapOf<String, String>()
            obj.optJSONObject("lastCommentByPost")?.let { m ->
                m.keys().forEach { k -> lastCm[k] = m.optString(k, "") }
            }
            val dmTs = mutableListOf<Long>()
            obj.optJSONArray("dmTimestamps")?.let { arr ->
                for (i in 0 until arr.length()) arr.optLong(i).takeIf { it > 0L }?.let { dmTs.add(it) }
            }
            val lastDm = mutableMapOf<String, Pair<String, Int>>()
            obj.optJSONObject("lastDmTextByConv")?.let { m ->
                m.keys().forEach { k ->
                    val entry = m.optJSONObject(k)
                    if (entry != null) lastDm[k] = entry.optString("text", "") to entry.optInt("streak", 0)
                }
            }
            val rej = mutableMapOf<String, Long>()
            obj.optJSONObject("borrowRejections")?.let { m ->
                m.keys().forEach { k -> rej[k] = m.optLong(k, 0L) }
            }
            val rep = mutableListOf<String>()
            obj.optJSONArray("reportedTargets")?.let { arr ->
                for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { rep.add(it) }
            }
            LocalRateState(
                dayKey = today,
                dailyPostCount = if (sameDay) obj.optInt("dailyPostCount", 0).coerceAtLeast(0) else 0,
                dailyVideoPostCount = if (sameDay) obj.optInt("dailyVideoPostCount", 0).coerceAtLeast(0) else 0,
                dailyBorrowCount = if (sameDay) obj.optInt("dailyBorrowCount", 0).coerceAtLeast(0) else 0,
                dailyReportCount = if (sameDay) obj.optInt("dailyReportCount", 0).coerceAtLeast(0) else 0,
                lastPostAtMs = obj.optLong("lastPostAtMs", 0L).coerceAtLeast(0L),
                lastCommentAtMs = obj.optLong("lastCommentAtMs", 0L).coerceAtLeast(0L),
                commentTimestamps = cTs,
                lastCommentByPost = lastCm,
                dmTimestamps = dmTs,
                lastDmMediaAtMs = obj.optLong("lastDmMediaAtMs", 0L).coerceAtLeast(0L),
                lastDmTextByConv = lastDm,
                borrowRejections = rej,
                reportedTargets = rep.takeLast(200).toMutableList()
            )
        }.getOrElse {
            LocalRateState(today, 0, 0, 0, 0, 0L, 0L, mutableListOf(), mutableMapOf(), mutableListOf(), 0L, mutableMapOf(), mutableMapOf(), mutableListOf())
        }
    }

    private fun writeLocalRateState(context: Context, uid: String, st: LocalRateState) {
        val key = uid.ifBlank { "anon" }
        val obj = JSONObject().apply {
            put("dayKey", st.dayKey)
            put("dailyPostCount", st.dailyPostCount)
            put("dailyVideoPostCount", st.dailyVideoPostCount)
            put("dailyBorrowCount", st.dailyBorrowCount)
            put("dailyReportCount", st.dailyReportCount)
            put("lastPostAtMs", st.lastPostAtMs)
            put("lastCommentAtMs", st.lastCommentAtMs)
            put("commentTimestamps", JSONArray(st.commentTimestamps))
            put("lastCommentByPost", JSONObject(st.lastCommentByPost as Map<*, *>))
            put("dmTimestamps", JSONArray(st.dmTimestamps))
            put("lastDmMediaAtMs", st.lastDmMediaAtMs)
            val dmMap = JSONObject()
            st.lastDmTextByConv.forEach { (k, v) ->
                dmMap.put(k, JSONObject().put("text", v.first).put("streak", v.second))
            }
            put("lastDmTextByConv", dmMap)
            put("borrowRejections", JSONObject(st.borrowRejections as Map<*, *>))
            put("reportedTargets", JSONArray(st.reportedTargets.takeLast(200)))
        }
        context.applicationContext.getSharedPreferences(PREFS_RATE, Context.MODE_PRIVATE)
            .edit()
            .putString("state_$key", obj.toString())
            .apply()
    }

    suspend fun checkPostRateLimit(
        context: Context,
        isVideo: Boolean = false,
        lang: AppLanguage = AppLanguage.TR
    ) {
        val uid = AnalyticsService.getCurrentUid(context).ifBlank { "anon" }
        val nowMs = safeNowMs()
        val today = getUtcDayKey(nowMs)
        val local = readLocalRateState(context, uid)
        val server = fetchUserQuota(context)
        val serverSameDay = server != null && server.dayKey == today
        val effPostCount = maxOf(local.dailyPostCount, if (serverSameDay) server!!.dailyPostCount else 0)
        val effVideoCount = maxOf(local.dailyVideoPostCount, if (serverSameDay) server!!.dailyVideoPostCount else 0)
        val effLastPostAtMs = maxOf(local.lastPostAtMs, server?.lastPostAtMs ?: 0L)

        if (effPostCount >= DAILY_POSTS_LIMIT) {
            throw RateLimitExceededException(
                localizedText(
                    lang,
                    "Günlük gönderi limitine ($DAILY_POSTS_LIMIT/$DAILY_POSTS_LIMIT) ulaştın. Yarın tekrar paylaşabilirsin.",
                    "You reached the daily post limit ($DAILY_POSTS_LIMIT/$DAILY_POSTS_LIMIT). You can share again tomorrow."
                )
            )
        }
        if (isVideo && effVideoCount >= DAILY_VIDEO_POSTS_LIMIT) {
            throw RateLimitExceededException(
                localizedText(
                    lang,
                    "Günde en fazla $DAILY_VIDEO_POSTS_LIMIT video gönderisi paylaşabilirsin. Yarın tekrar dene.",
                    "You can share up to $DAILY_VIDEO_POSTS_LIMIT video post per day. Try again tomorrow."
                )
            )
        }
        if (effLastPostAtMs > 0L && (nowMs - effLastPostAtMs) < POST_COOLDOWN_MS) {
            val remSec = ceil((POST_COOLDOWN_MS - (nowMs - effLastPostAtMs)) / 1000.0).toInt().coerceAtLeast(1)
            throw RateLimitExceededException(
                localizedText(
                    lang,
                    "Yeni gönderi paylaşmak için $remSec sn bekle.",
                    "Please wait ${remSec}s before sharing another post."
                )
            )
        }
    }

    suspend fun recordPostCreated(context: Context, isVideo: Boolean = false) {
        val uid = AnalyticsService.getCurrentUid(context).ifBlank { "anon" }
        val nowMs = safeNowMs()
        val local = readLocalRateState(context, uid)
        writeLocalRateState(
            context,
            uid,
            local.copy(
                dailyPostCount = (local.dailyPostCount + 1).coerceAtMost(DAILY_POSTS_LIMIT),
                dailyVideoPostCount = if (isVideo) (local.dailyVideoPostCount + 1).coerceAtMost(DAILY_VIDEO_POSTS_LIMIT) else local.dailyVideoPostCount,
                lastPostAtMs = maxOf(local.lastPostAtMs, nowMs)
            )
        )
        syncUserQuotaUpdate(context) { cur, t ->
            cur.copy(
                dailyPostCount = (cur.dailyPostCount + 1).coerceAtMost(DAILY_POSTS_LIMIT),
                dailyVideoPostCount = if (isVideo) (cur.dailyVideoPostCount + 1).coerceAtMost(DAILY_VIDEO_POSTS_LIMIT) else cur.dailyVideoPostCount,
                lastPostAtMs = maxOf(cur.lastPostAtMs, t),
                updatedAtMs = t
            )
        }
    }

    fun checkCommentRateLimit(
        context: Context,
        postId: String,
        text: String,
        lang: AppLanguage = AppLanguage.TR
    ) {
        val uid = AnalyticsService.getCurrentUid(context).ifBlank { "anon" }
        val nowMs = safeNowMs()
        val local = readLocalRateState(context, uid)
        val hourAgo = nowMs - 3_600_000L
        val recent = local.commentTimestamps.filter { it >= hourAgo }

        if (local.lastCommentAtMs > 0L && (nowMs - local.lastCommentAtMs) < COMMENT_COOLDOWN_MS) {
            val remSec = ceil((COMMENT_COOLDOWN_MS - (nowMs - local.lastCommentAtMs)) / 1000.0).toInt().coerceAtLeast(1)
            throw RateLimitExceededException(
                localizedText(lang, "Yeni yorum göndermek için $remSec sn bekle.", "Please wait ${remSec}s before posting another comment.")
            )
        }
        if (recent.size >= HOURLY_COMMENTS_LIMIT) {
            throw RateLimitExceededException(
                localizedText(lang, "Saatlik yorum limitine ($HOURLY_COMMENTS_LIMIT) ulaştın. Biraz sonra tekrar dene.", "You reached the hourly comment limit ($HOURLY_COMMENTS_LIMIT). Please try again later.")
            )
        }
        val cleanTxt = text.trim().lowercase(Locale.ROOT)
        if (postId.isNotBlank() && cleanTxt.isNotEmpty() && local.lastCommentByPost[postId] == cleanTxt) {
            throw RateLimitExceededException(
                localizedText(lang, "Aynı yorumu art arda gönderemezsin.", "You cannot post the same comment repeatedly.")
            )
        }
    }

    suspend fun recordCommentCreated(context: Context, postId: String, text: String) {
        val uid = AnalyticsService.getCurrentUid(context).ifBlank { "anon" }
        val nowMs = safeNowMs()
        val local = readLocalRateState(context, uid)
        val hourAgo = nowMs - 3_600_000L
        val nextTs = (local.commentTimestamps.filter { it >= hourAgo } + nowMs).takeLast(40).toMutableList()
        val cleanTxt = text.trim().lowercase(Locale.ROOT)
        if (postId.isNotBlank() && cleanTxt.isNotEmpty()) {
            local.lastCommentByPost[postId] = cleanTxt
        }
        writeLocalRateState(
            context,
            uid,
            local.copy(lastCommentAtMs = maxOf(local.lastCommentAtMs, nowMs), commentTimestamps = nextTs)
        )
        syncUserQuotaUpdate(context) { cur, t ->
            cur.copy(lastCommentAtMs = maxOf(cur.lastCommentAtMs, t), updatedAtMs = t)
        }
    }

    fun checkDmRateLimit(
        context: Context,
        convId: String,
        text: String,
        isMedia: Boolean = false,
        lang: AppLanguage = AppLanguage.TR
    ) {
        val uid = AnalyticsService.getCurrentUid(context).ifBlank { "anon" }
        val nowMs = safeNowMs()
        val local = readLocalRateState(context, uid)
        val hourAgo = nowMs - 3_600_000L
        val burstWindow = nowMs - DM_BURST_WINDOW_MS
        val recentHour = local.dmTimestamps.filter { it >= hourAgo }
        val recentBurst = recentHour.filter { it >= burstWindow }

        if (recentBurst.size >= DM_BURST_COUNT) {
            throw RateLimitExceededException(
                localizedText(lang, "Çok hızlı mesaj gönderiyorsun, birkaç saniye bekle.", "You are sending messages too fast. Please wait a few seconds.")
            )
        }
        if (recentHour.size >= HOURLY_DMS_LIMIT) {
            throw RateLimitExceededException(
                localizedText(lang, "Saatlik mesaj limitine ($HOURLY_DMS_LIMIT) ulaştın. Biraz sonra tekrar dene.", "You reached the hourly message limit ($HOURLY_DMS_LIMIT). Please try again later.")
            )
        }
        if (isMedia && local.lastDmMediaAtMs > 0L && (nowMs - local.lastDmMediaAtMs) < DM_MEDIA_COOLDOWN_MS) {
            val remSec = ceil((DM_MEDIA_COOLDOWN_MS - (nowMs - local.lastDmMediaAtMs)) / 1000.0).toInt().coerceAtLeast(1)
            throw RateLimitExceededException(
                localizedText(lang, "Yeni fotoğraf/video/ses göndermek için $remSec sn bekle.", "Please wait ${remSec}s before sending another media message.")
            )
        }
        val cleanTxt = text.trim().lowercase(Locale.ROOT)
        if (convId.isNotBlank() && cleanTxt.isNotEmpty()) {
            val prev = local.lastDmTextByConv[convId]
            if (prev != null && prev.first == cleanTxt && prev.second >= DM_DUPLICATE_LIMIT) {
                throw RateLimitExceededException(
                    localizedText(lang, "Aynı mesajı art arda tekrar gönderemezsin.", "Please avoid sending the exact same message repeatedly.")
                )
            }
        }
    }

    suspend fun recordDmSent(context: Context, convId: String, text: String, isMedia: Boolean = false) {
        val uid = AnalyticsService.getCurrentUid(context).ifBlank { "anon" }
        val nowMs = safeNowMs()
        val local = readLocalRateState(context, uid)
        val hourAgo = nowMs - 3_600_000L
        val nextTs = (local.dmTimestamps.filter { it >= hourAgo } + nowMs).takeLast(140).toMutableList()
        val cleanTxt = text.trim().lowercase(Locale.ROOT)
        if (convId.isNotBlank() && cleanTxt.isNotEmpty()) {
            val prev = local.lastDmTextByConv[convId]
            val nextStreak = if (prev != null && prev.first == cleanTxt) prev.second + 1 else 1
            local.lastDmTextByConv[convId] = cleanTxt to nextStreak
        }
        writeLocalRateState(
            context,
            uid,
            local.copy(
                dmTimestamps = nextTs,
                lastDmMediaAtMs = if (isMedia) maxOf(local.lastDmMediaAtMs, nowMs) else local.lastDmMediaAtMs
            )
        )
        syncUserQuotaUpdate(context) { cur, t ->
            cur.copy(lastDmAtMs = maxOf(cur.lastDmAtMs, t), updatedAtMs = t)
        }
    }

    fun checkFollowOrLikeDebounce(
        kind: String,
        targetKey: String,
        lang: AppLanguage = AppLanguage.TR
    ) {
        val key = "$kind:${targetKey.trim()}"
        val nowMs = safeNowMs()
        val prev = debounceMap[key] ?: 0L
        if (prev > 0L && (nowMs - prev) < FOLLOW_LIKE_DEBOUNCE_MS) {
            val remSec = ceil((FOLLOW_LIKE_DEBOUNCE_MS - (nowMs - prev)) / 1000.0).toInt().coerceAtLeast(1)
            throw RateLimitExceededException(
                localizedText(lang, "Çok hızlı işlem yapıyorsun, $remSec sn bekle.", "Too fast — please wait ${remSec}s.")
            )
        }
        debounceMap[key] = nowMs
    }

    suspend fun checkBorrowRateLimit(
        context: Context,
        ownerUid: String,
        itemId: String,
        lang: AppLanguage = AppLanguage.TR
    ) {
        val uid = AnalyticsService.getCurrentUid(context).ifBlank { "anon" }
        val nowMs = safeNowMs()
        val today = getUtcDayKey(nowMs)
        val local = readLocalRateState(context, uid)
        val server = fetchUserQuota(context)
        val serverSameDay = server != null && server.dayKey == today
        val effBorrow = maxOf(local.dailyBorrowCount, if (serverSameDay) server!!.dailyBorrowCount else 0)
        if (effBorrow >= DAILY_BORROWS_LIMIT) {
            throw RateLimitExceededException(
                localizedText(
                    lang,
                    "Günlük ödünç isteği limitine ($DAILY_BORROWS_LIMIT/$DAILY_BORROWS_LIMIT) ulaştın. Yarın tekrar deneyebilirsin.",
                    "You reached the daily borrow request limit ($DAILY_BORROWS_LIMIT/$DAILY_BORROWS_LIMIT). Try again tomorrow."
                )
            )
        }
        val rejAt = local.borrowRejections["${ownerUid}_$itemId"] ?: 0L
        if (rejAt > 0L && (nowMs - rejAt) < BORROW_REJECTION_COOLDOWN_MS) {
            val remHours = ceil((BORROW_REJECTION_COOLDOWN_MS - (nowMs - rejAt)) / 3_600_000.0).toInt().coerceAtLeast(1)
            throw RateLimitExceededException(
                localizedText(
                    lang,
                    "Bu parça için reddedilen/iptal edilen istekten sonra $remHours saat beklemelisin.",
                    "Please wait ${remHours}h before requesting this piece again."
                )
            )
        }
    }

    fun recordBorrowDeclinedOrCancelled(context: Context, ownerUid: String, itemId: String) {
        if (ownerUid.isBlank() || itemId.isBlank()) return
        val uid = AnalyticsService.getCurrentUid(context).ifBlank { "anon" }
        val local = readLocalRateState(context, uid)
        local.borrowRejections["${ownerUid}_$itemId"] = safeNowMs()
        writeLocalRateState(context, uid, local)
    }

    suspend fun recordBorrowCreated(context: Context) {
        val uid = AnalyticsService.getCurrentUid(context).ifBlank { "anon" }
        val local = readLocalRateState(context, uid)
        writeLocalRateState(
            context,
            uid,
            local.copy(dailyBorrowCount = (local.dailyBorrowCount + 1).coerceAtMost(DAILY_BORROWS_LIMIT))
        )
        syncUserQuotaUpdate(context) { cur, t ->
            cur.copy(
                dailyBorrowCount = (cur.dailyBorrowCount + 1).coerceAtMost(DAILY_BORROWS_LIMIT),
                updatedAtMs = t
            )
        }
    }

    // ==================== Local Hidden Content After Report ====================

    private fun readHiddenReportsSet(context: Context): MutableSet<String> {
        val raw = context.applicationContext.getSharedPreferences(PREFS_SAFETY, Context.MODE_PRIVATE)
            .getString(KEY_HIDDEN_REPORTS, "[]")
            .orEmpty()
        val set = LinkedHashSet<String>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { set.add(it) }
        }
        return set
    }

    fun hideReportedContent(context: Context, targetType: String, targetId: String) {
        if (targetType.isBlank() || targetId.isBlank()) return
        val set = readHiddenReportsSet(context)
        set.add("$targetType:$targetId")
        if (targetType == "private_post") set.add("post:$targetId")
        val trimmed = set.toList().takeLast(400)
        context.applicationContext.getSharedPreferences(PREFS_SAFETY, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HIDDEN_REPORTS, JSONArray(trimmed).toString())
            .apply()
    }

    fun isContentHiddenByReport(context: Context, targetType: String, targetId: String): Boolean {
        if (targetType.isBlank() || targetId.isBlank()) return false
        val set = readHiddenReportsSet(context)
        return "$targetType:$targetId" in set || (targetType == "private_post" && "post:$targetId" in set)
    }

    // ==================== UGC Report Submission (`reports/{reportId}`, exact 14 fields) ====================

    suspend fun submitUgcReport(
        context: Context,
        reporterProfile: LocalProfileConfig,
        targetType: String,
        targetId: String,
        targetOwnerUid: String,
        targetOwnerUsername: String = "",
        convId: String = "",
        reason: ReportReason,
        details: String = "",
        snapshotText: String = "",
        lang: AppLanguage = AppLanguage.TR
    ): Result<UgcReportRecord> = withContext(Dispatchers.IO) {
        runCatching {
            require(targetType in REPORT_TARGET_TYPES) {
                localizedText(lang, "Geçersiz şikayet hedefi.", "Invalid report target.")
            }
            val cleanTargetId = targetId.trim().take(80)
            val cleanOwnerUid = targetOwnerUid.trim().take(128)
            require(cleanTargetId.isNotEmpty() && cleanOwnerUid.isNotEmpty()) {
                localizedText(lang, "Şikayet hedefi eksik.", "Missing report target information.")
            }
            val reporterUsername = reporterProfile.username.trim().trimStart('@').lowercase(Locale.ROOT).take(24)
            if (!USERNAME_STRICT_REGEX.matches(reporterUsername)) {
                throw IllegalStateException("USERNAME_REQUIRED:${localizedText(lang, "Şikayet göndermek için önce kullanıcı adı oluşturmalısın.", "Create a username before submitting a report.")}")
            }

            assertNotBannedOrMuted(context, action = "report", lang = lang)

            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: throw IllegalStateException(localizedText(lang, "Sunucuya bağlanılamadı.", "Connection failed."))
            val (myUid, token) = creds
            if (cleanOwnerUid == myUid) {
                throw IllegalArgumentException(localizedText(lang, "Kendi içeriğini şikayet edemezsin.", "You cannot report your own content."))
            }

            val cleanDetails = details.trim().take(240)
            if (cleanDetails.isNotEmpty()) {
                ContentModerationEngine.assertTextAllowed(cleanDetails, field = "report_details", lang = lang)
            }

            val nowMs = safeNowMs()
            val today = getUtcDayKey(nowMs)
            val local = readLocalRateState(context, myUid)
            val dupKey = "$targetType:$cleanTargetId"
            if (dupKey in local.reportedTargets) {
                throw RateLimitExceededException(localizedText(lang, "Bu içeriği daha önce şikayet ettin.", "You have already reported this content."))
            }

            val serverQuota = fetchUserQuota(context)
            val serverSameDay = serverQuota != null && serverQuota.dayKey == today
            val effReports = maxOf(local.dailyReportCount, if (serverSameDay) serverQuota!!.dailyReportCount else 0)
            if (effReports >= DAILY_REPORTS_LIMIT) {
                throw RateLimitExceededException(
                    localizedText(lang, "Günlük şikayet limitine ($DAILY_REPORTS_LIMIT/$DAILY_REPORTS_LIMIT) ulaştın.", "You reached the daily report limit ($DAILY_REPORTS_LIMIT/$DAILY_REPORTS_LIMIT).")
                )
            }

            val reportId = generateReportId(nowMs)
            require(REPORT_ID_REGEX.matches(reportId))
            val record = UgcReportRecord(
                reportId = reportId,
                reporterUid = myUid,
                reporterUsername = reporterUsername,
                targetType = targetType,
                targetId = cleanTargetId,
                targetOwnerUid = cleanOwnerUid,
                targetOwnerUsername = targetOwnerUsername.trim().trimStart('@').lowercase(Locale.ROOT).take(24),
                convId = if (targetType == "dm_message") convId.trim().take(257) else "",
                reason = reason.key,
                details = cleanDetails,
                snapshotText = snapshotText.trim().take(240),
                status = "open",
                createdAtMs = nowMs,
                updatedAtMs = nowMs
            )

            val res = execFs(
                "PATCH",
                "reports/$reportId",
                token,
                JSONObject().put("fields", buildReportFields(record)),
                "?currentDocument.exists=false"
            )
            if (!res.ok) {
                throw IllegalStateException(localizedText(lang, "Şikayet gönderilemedi (${res.code}).", "Could not submit report (${res.code})."))
            }

            local.reportedTargets.add(dupKey)
            writeLocalRateState(
                context,
                myUid,
                local.copy(dailyReportCount = (local.dailyReportCount + 1).coerceAtMost(DAILY_REPORTS_LIMIT))
            )
            if (targetType == "post" || targetType == "private_post" || targetType == "comment") {
                hideReportedContent(context, targetType, cleanTargetId)
            }
            syncUserQuotaUpdate(context) { cur, t ->
                cur.copy(
                    dailyReportCount = (cur.dailyReportCount + 1).coerceAtMost(DAILY_REPORTS_LIMIT),
                    updatedAtMs = t
                )
            }
            AnalyticsService.trackFeature("ugc_report", "$targetType/${reason.key}")
            AnalyticsService.trackFeature("safety_report_submit", "$targetType/${reason.key}")
            record
        }
    }

    // ==================== Strict Social Media Magic-Byte Validation ====================

    private fun asciiAt(bytes: ByteArray, offset: Int, len: Int): String {
        if (offset < 0 || offset + len > bytes.size) return ""
        return buildString(len) {
            for (i in 0 until len) append((bytes[offset + i].toInt() and 0xFF).toChar())
        }
    }

    fun hasStrictSocialImageMagicBytes(bytes: ByteArray, allowGif: Boolean = false): Boolean {
        if (bytes.size < 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        // Explicitly reject SVG/HTML/XML/ZIP/PDF/EXE/ELF
        if (b0 == 0x3C) return false
        if (b0 == 0xEF && b1 == 0xBB && b2 == 0xBF && b3 == 0x3C) return false
        if (b0 == 0x50 && b1 == 0x4B) return false
        if (b0 == 0x25 && b1 == 0x50 && b2 == 0x44 && b3 == 0x46) return false
        // JPEG: FF D8 FF
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return true
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (bytes.size >= 8 &&
            b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47 &&
            (bytes[4].toInt() and 0xFF) == 0x0D && (bytes[5].toInt() and 0xFF) == 0x0A &&
            (bytes[6].toInt() and 0xFF) == 0x1A && (bytes[7].toInt() and 0xFF) == 0x0A
        ) return true
        // WebP: RIFF....WEBP
        if (bytes.size >= 12 && asciiAt(bytes, 0, 4) == "RIFF" && asciiAt(bytes, 8, 4) == "WEBP") return true
        // GIF: GIF87a / GIF89a
        if (allowGif && bytes.size >= 6) {
            val g = asciiAt(bytes, 0, 6)
            if (g == "GIF87a" || g == "GIF89a") return true
        }
        return false
    }

    fun isStrictSocialImageUri(context: Context, uri: Uri, allowGif: Boolean = false): Boolean {
        return runCatching {
            val mime = context.contentResolver.getType(uri)?.lowercase(Locale.ROOT).orEmpty()
            if (mime.contains("svg") || mime.contains("html") || mime.contains("xml") || mime.startsWith("text/")) {
                return@runCatching false
            }
            val afdLen = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
            }.getOrNull()
            if (afdLen != null && afdLen > MAX_SOCIAL_IMAGE_BYTES) return@runCatching false
            val head = ByteArray(32)
            val read = context.contentResolver.openInputStream(uri)?.use { it.read(head) } ?: -1
            read >= 4 && hasStrictSocialImageMagicBytes(head.copyOf(read), allowGif = allowGif)
        }.getOrDefault(false)
    }

    fun isStrictSocialImageFile(file: File, allowGif: Boolean = false): Boolean {
        val len = file.length()
        if (!file.exists() || len < 4L || len > MAX_SOCIAL_IMAGE_BYTES) return false
        return runCatching {
            val head = ByteArray(32)
            val read = file.inputStream().use { it.read(head) }
            read >= 4 && hasStrictSocialImageMagicBytes(head.copyOf(read), allowGif = allowGif)
        }.getOrDefault(false)
    }

    // ==================== In-App Permanent Account Deletion ====================

    suspend fun lookupCurrentAccountProviders(context: Context): List<String> = withContext(Dispatchers.IO) {
        val creds = AnalyticsService.getOrCreateAuthCredentials(context) ?: return@withContext emptyList()
        val apiKey = AnalyticsService.firebaseApiKey()
        val res = execHttps(
            "POST",
            "$IDENTITY_BASE/accounts:lookup?key=${URLEncoder.encode(apiKey, "UTF-8")}",
            bearerToken = null,
            bodyObj = JSONObject().put("idToken", creds.second)
        )
        if (!res.ok) return@withContext emptyList()
        runCatching {
            val user = JSONObject(res.body).optJSONArray("users")?.optJSONObject(0)
            val arr = user?.optJSONArray("providerUserInfo") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val pid = arr.optJSONObject(i)?.optString("providerId", "").orEmpty()
                    if (pid.isNotBlank()) add(pid)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun queryUserOwnedDocNames(token: String, collectionId: String, fieldPath: String, uid: String): List<String> {
        val queryBody = JSONObject().put(
            "structuredQuery",
            JSONObject()
                .put("from", JSONArray().put(JSONObject().put("collectionId", collectionId)))
                .put(
                    "where",
                    JSONObject().put(
                        "fieldFilter",
                        JSONObject()
                            .put("field", JSONObject().put("fieldPath", fieldPath))
                            .put("op", "EQUAL")
                            .put("value", strVal(uid))
                    )
                )
                .put("limit", 200)
        )
        val res = execHttps("POST", "$FS_BASE:runQuery", token, queryBody)
        if (!res.ok) return emptyList()
        return runCatching {
            val arr = JSONArray(res.body)
            buildList {
                for (i in 0 until arr.length()) {
                    val name = arr.optJSONObject(i)?.optJSONObject("document")?.optString("name", "").orEmpty()
                    if (name.isNotBlank()) add(name)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun listSubDocNames(token: String, path: String): List<String> {
        val res = execFs("GET", path, token, query = "?pageSize=200")
        if (!res.ok) return emptyList()
        return runCatching {
            val arr = JSONObject(res.body).optJSONArray("documents") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val name = arr.optJSONObject(i)?.optString("name", "").orEmpty()
                    if (name.isNotBlank()) add(name)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun deleteDocByFullName(token: String, docName: String) {
        val marker = "/documents/"
        val idx = docName.indexOf(marker)
        if (idx < 0) return
        val relPath = docName.substring(idx + marker.length)
        if (relPath.isNotBlank()) {
            execFs("DELETE", relPath, token)
        }
    }

    suspend fun deleteCurrentAccountPermanently(
        context: Context,
        password: String = "",
        confirmationText: String = "",
        lang: AppLanguage = AppLanguage.TR
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val creds = AnalyticsService.forceRefreshAuthCredentials(context)
                ?: AnalyticsService.getOrCreateAuthCredentials(context)
                ?: throw IllegalStateException(localizedText(lang, "Sunucuya bağlanılamadı.", "Could not connect to server."))
            val uid = creds.first
            var activeToken = creds.second
            val authEmail = AnalyticsService.getAuthEmail(context)
            val providers = lookupCurrentAccountProviders(context)
            val hasPasswordProvider = "password" in providers

            if (hasPasswordProvider && authEmail.isNotBlank()) {
                if (password.isBlank()) {
                    throw IllegalArgumentException(
                        localizedText(lang, "Hesabını kalıcı silmek için mevcut şifreni girmelisin.", "Please enter your current password to permanently delete your account.")
                    )
                }
                val apiKey = AnalyticsService.firebaseApiKey()
                val reauthRes = execHttps(
                    "POST",
                    "$IDENTITY_BASE/accounts:signInWithPassword?key=${URLEncoder.encode(apiKey, "UTF-8")}",
                    bearerToken = null,
                    bodyObj = JSONObject()
                        .put("email", authEmail)
                        .put("password", password)
                        .put("returnSecureToken", true)
                )
                if (!reauthRes.ok) {
                    val errCode = runCatching { JSONObject(reauthRes.body).optJSONObject("error")?.optString("message", "").orEmpty() }.getOrDefault("")
                    throw IllegalArgumentException(AccountAuthService.mapFirebaseAuthError(errCode, lang))
                }
                val reauthJson = JSONObject(reauthRes.body)
                val reauthUid = reauthJson.optString("localId", "")
                val reauthToken = reauthJson.optString("idToken", "")
                if (reauthUid != uid || reauthToken.isBlank()) {
                    throw IllegalStateException(localizedText(lang, "Kimlik doğrulaması eşleşmedi.", "Authentication mismatch."))
                }
                activeToken = reauthToken
            } else {
                val cleanConfirm = confirmationText.trim().uppercase(Locale.ROOT)
                if (cleanConfirm != "SIL" && cleanConfirm != "SİL" && cleanConfirm != "DELETE") {
                    throw IllegalArgumentException(
                        localizedText(lang, "Onaylamak için kutuya SİL yazmalısın.", "Type DELETE in the confirmation box to continue.")
                    )
                }
            }

            // 1. Best-effort cleanup of user-owned Firestore documents
            val localProfile = SocialProfileService.loadLocalProfile(context)
            val usernameLower = SocialProfileService.normalizeUsername(localProfile.username)
            if (usernameLower.isNotBlank()) {
                execFs("DELETE", "usernames/$usernameLower", activeToken)
            }

            val publicPostNames = queryUserOwnedDocNames(activeToken, "public_posts", "ownerUid", uid)
            for (pName in publicPostNames) {
                val pid = pName.substringAfterLast('/')
                if (pid.isBlank()) continue
                listSubDocNames(activeToken, "public_posts/$pid/comments").forEach { deleteDocByFullName(activeToken, it) }
                listSubDocNames(activeToken, "public_posts/$pid/media_chunks").forEach { deleteDocByFullName(activeToken, it) }
                execFs("DELETE", "public_posts/$pid", activeToken)
            }

            val privatePostNames = listSubDocNames(activeToken, "public_profiles/$uid/private_posts")
            for (pName in privatePostNames) {
                val pid = pName.substringAfterLast('/')
                if (pid.isBlank()) continue
                listSubDocNames(activeToken, "public_profiles/$uid/private_posts/$pid/comments").forEach { deleteDocByFullName(activeToken, it) }
                listSubDocNames(activeToken, "public_profiles/$uid/private_posts/$pid/media_chunks").forEach { deleteDocByFullName(activeToken, it) }
                execFs("DELETE", "public_profiles/$uid/private_posts/$pid", activeToken)
            }

            listSubDocNames(activeToken, "public_profiles/$uid/showcase").forEach { deleteDocByFullName(activeToken, it) }
            execFs("DELETE", "public_profiles/$uid/content/main", activeToken)
            execFs("DELETE", "public_profiles/$uid", activeToken)
            execFs("DELETE", "dm_presence/$uid", activeToken)
            listSubDocNames(activeToken, "notifications/$uid/items").forEach { deleteDocByFullName(activeToken, it) }

            queryUserOwnedDocNames(activeToken, "follows", "followerUid", uid).forEach { deleteDocByFullName(activeToken, it) }
            queryUserOwnedDocNames(activeToken, "follows", "targetUid", uid).forEach { deleteDocByFullName(activeToken, it) }
            queryUserOwnedDocNames(activeToken, "blocks", "blockerUid", uid).forEach { deleteDocByFullName(activeToken, it) }

            // 2. Permanently delete Firebase Auth user (`accounts:delete`)
            val apiKey = AnalyticsService.firebaseApiKey()
            val delRes = execHttps(
                "POST",
                "$IDENTITY_BASE/accounts:delete?key=${URLEncoder.encode(apiKey, "UTF-8")}",
                bearerToken = null,
                bodyObj = JSONObject().put("idToken", activeToken)
            )
            if (!delRes.ok) {
                val errCode = runCatching { JSONObject(delRes.body).optJSONObject("error")?.optString("message", "").orEmpty() }.getOrDefault("")
                if (errCode.contains("CREDENTIAL_TOO_OLD_LOGIN_AGAIN")) {
                    throw IllegalStateException(
                        localizedText(
                            lang,
                            "Güvenlik gereği oturumunu yenilemen gerekiyor. Lütfen çıkış yapıp tekrar giriş yaptıktan sonra dene.",
                            "For security, please sign out and sign in again before deleting your account."
                        )
                    )
                }
                throw IllegalStateException(AccountAuthService.mapFirebaseAuthError(errCode, lang))
            }

            // 3. Clear local social profile, rate/safety prefs, and auth session (local wardrobe stays untouched)
            context.applicationContext.getSharedPreferences(PREFS_RATE, Context.MODE_PRIVATE)
                .edit().remove("state_$uid").apply()
            context.applicationContext.getSharedPreferences(PREFS_SAFETY, Context.MODE_PRIVATE)
                .edit().remove("cg_accepted_$uid").apply()
            clearSafetyCaches()
            AccountAuthService.signOutSocialAccount(context)
            uid
        }
    }

    /**
     * Records a user report for an inappropriate or defective AI-generated image output
     * (Google Play AI-Generated Content Policy compliance). Works for all users regardless of
     * whether they have configured a social profile username, never uploads photos or PII,
     * and logs an anonymized feature counter alongside a bounded local audit trail.
     */
    fun submitAiOutputReport(
        context: Context,
        surface: String,
        reason: AiOutputReportReason,
        details: String = ""
    ) {
        val cleanSurface = surface.trim().lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9_-]"), "")
            .ifEmpty { "ai_studio" }
            .take(32)
        val cleanDetails = details.trim().take(240)
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_SAFETY, Context.MODE_PRIVATE)
            val arr = runCatching { JSONArray(prefs.getString(KEY_AI_OUTPUT_REPORTS, "[]").orEmpty()) }
                .getOrElse { JSONArray() }
            arr.put(
                JSONObject()
                    .put("surface", cleanSurface)
                    .put("reason", reason.key)
                    .put("hasDetails", cleanDetails.isNotEmpty())
                    .put("ts", safeNowMs())
            )
            val trimmed = JSONArray()
            val start = (arr.length() - 50).coerceAtLeast(0)
            for (i in start until arr.length()) {
                trimmed.put(arr.get(i))
            }
            prefs.edit().putString(KEY_AI_OUTPUT_REPORTS, trimmed.toString()).apply()
        }
        AnalyticsService.trackFeature("ai_output_report", "$cleanSurface/${reason.key}")
    }
}
