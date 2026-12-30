package com.dresskit.wardrobe.data

import android.content.Context
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.BorrowDmCardPayload
import com.dresskit.wardrobe.model.BorrowDurationPreset
import com.dresskit.wardrobe.model.BorrowEligibility
import com.dresskit.wardrobe.model.BorrowNotificationPayload
import com.dresskit.wardrobe.model.BorrowRequestData
import com.dresskit.wardrobe.model.BorrowResponseCaptionParts
import com.dresskit.wardrobe.model.BorrowStatus
import com.dresskit.wardrobe.model.LocalProfileConfig
import com.dresskit.wardrobe.model.PublicProfileHeader
import com.dresskit.wardrobe.model.ShowcaseItemData
import com.dresskit.wardrobe.model.localizedText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection

/**
 * Borrow Request (`borrow_requests/{reqId}`) service over Firestore REST API.
 * Strictly conforms to the live Firestore Security Rules (exact 17 fields, no extra fields)
 * and keeps Social Notifications, DM interactive cards, and Profile Item Detail synchronized.
 */
object BorrowRequestService {

    private const val FIREBASE_PROJECT_ID = "dolabim-stats"
    private const val FS_BASE =
        "https://firestore.googleapis.com/v1/projects/$FIREBASE_PROJECT_ID/databases/(default)/documents"
    private val ALLOWED_HOSTS = setOf("firestore.googleapis.com")

    val REQ_ID_REGEX = Regex("^[A-Za-z0-9_-]{8,48}$")
    private val UID_REGEX = Regex("^[A-Za-z0-9_-]{1,128}$")
    private val SAFE_RASTER_DATA_PREFIX =
        Regex("^data:image/(?:jpeg|jpg|png|webp);base64,", RegexOption.IGNORE_CASE)
    private val QUOTED_ITEM_NAME_REGEX = Regex("^\"([^\"]{1,120})\"")
    private const val MIN_VALID_EPOCH_MS = 1_700_000_000_001L
    private const val MAX_VALID_EPOCH_MS = 4_102_444_800_000L
    const val MAX_REQUESTER_AVATAR_CHARS = 40_000
    const val MAX_ITEM_THUMB_CHARS = 140_000
    const val MAX_ITEM_ID_CHARS = 80
    const val MAX_ITEM_NAME_CHARS = 120
    const val MAX_DURATION_CHARS = 40
    const val MAX_NOTE_CHARS = 140
    const val MAX_PREVIEW_CHARS = 160
    const val MAX_CAPTION_CHARS = 220

    val EXACT_FIELD_NAMES = setOf(
        "reqId",
        "requesterUid",
        "requesterUsername",
        "requesterDisplayName",
        "requesterAvatar",
        "ownerUid",
        "ownerUsername",
        "ownerDisplayName",
        "itemId",
        "itemName",
        "itemThumb",
        "durationLabel",
        "note",
        "status",
        "createdAtMs",
        "respondedAtMs",
        "updatedAtMs"
    )

    private val rng = SecureRandom()
    private val inFlightReqLocks = ConcurrentHashMap.newKeySet<String>()
    private val liveCache = ConcurrentHashMap<String, BorrowRequestData>()
    private val _liveRequestsFlow = MutableStateFlow<Map<String, BorrowRequestData>>(emptyMap())
    val liveRequestsFlow: StateFlow<Map<String, BorrowRequestData>> = _liveRequestsFlow.asStateFlow()

    fun getCachedRequest(reqId: String): BorrowRequestData? = liveCache[reqId.trim()]

    fun clearSessionCache() {
        liveCache.clear()
        inFlightReqLocks.clear()
        _liveRequestsFlow.value = emptyMap()
    }

    private fun publishCached(req: BorrowRequestData) {
        if (req.reqId.isBlank()) return
        liveCache[req.reqId] = req
        _liveRequestsFlow.value = liveCache.toMap()
    }

    private fun publishCachedAll(list: List<BorrowRequestData>) {
        if (list.isEmpty()) return
        list.forEach { if (it.reqId.isNotBlank()) liveCache[it.reqId] = it }
        _liveRequestsFlow.value = liveCache.toMap()
    }

    fun isValidReqId(raw: String): Boolean = REQ_ID_REGEX.matches(raw.trim())

    fun generateReqId(nowMs: Long = safeNowMs(), randHex: String? = null): String {
        val suffix = randHex?.replace(Regex("[^A-Za-z0-9_-]"), "")?.take(10)?.ifEmpty { null }
            ?: run {
                val bytes = ByteArray(4)
                rng.nextBytes(bytes)
                bytes.joinToString("") { "%02x".format(it) }
            }
        return "brw_${nowMs}_$suffix".take(48)
    }

    // ==================== Pure Business Logic (Unit-Testable) ====================

    fun isMutualFriend(
        viewerUid: String,
        ownerUid: String,
        myFollowStatus: String?,
        ownerFollowsMeStatus: String?,
        isBlockedByMe: Boolean = false,
        hasBlockedMe: Boolean = false
    ): Boolean {
        val v = viewerUid.trim()
        val o = ownerUid.trim()
        if (v.isEmpty() || o.isEmpty() || v == o) return false
        if (isBlockedByMe || hasBlockedMe) return false
        return myFollowStatus == "accepted" && ownerFollowsMeStatus == "accepted"
    }

    fun evaluateBorrowEligibility(
        viewerUid: String,
        ownerUid: String,
        itemSection: String,
        myFollowStatus: String?,
        ownerFollowsMeStatus: String?,
        isBlockedByMe: Boolean = false,
        hasBlockedMe: Boolean = false,
        activeRequest: BorrowRequestData? = null
    ): BorrowEligibility {
        val v = viewerUid.trim()
        val o = ownerUid.trim()
        if (v.isEmpty() || o.isEmpty() || v == o) return BorrowEligibility.HiddenSelf
        if (isBlockedByMe || hasBlockedMe) return BorrowEligibility.HiddenBlocked
        if (itemSection.trim().equals("wishlist", ignoreCase = true)) return BorrowEligibility.WishlistItem
        if (!isMutualFriend(v, o, myFollowStatus, ownerFollowsMeStatus, isBlockedByMe, hasBlockedMe)) {
            return BorrowEligibility.NotMutualFriend(
                myFollowStatus = myFollowStatus,
                ownerFollowsMeStatus = ownerFollowsMeStatus
            )
        }
        if (activeRequest != null) {
            if (activeRequest.status == BorrowStatus.ACCEPTED) {
                return BorrowEligibility.ActiveAccepted(activeRequest)
            }
            if (activeRequest.status == BorrowStatus.PENDING) {
                return BorrowEligibility.ActivePending(activeRequest)
            }
        }
        return BorrowEligibility.CanRequest
    }

    fun canTransitionStatus(
        fromStatus: String,
        toStatus: String,
        actorUid: String,
        requesterUid: String,
        ownerUid: String
    ): Boolean {
        val actor = actorUid.trim()
        if (actor.isEmpty()) return false
        if (fromStatus !in BorrowStatus.VALID_STATUSES || toStatus !in BorrowStatus.VALID_STATUSES) return false
        return when (fromStatus) {
            BorrowStatus.PENDING -> when (toStatus) {
                BorrowStatus.ACCEPTED, BorrowStatus.DECLINED -> actor == ownerUid.trim()
                BorrowStatus.CANCELLED -> actor == requesterUid.trim()
                else -> false
            }
            BorrowStatus.ACCEPTED -> toStatus == BorrowStatus.RETURNED && actor == ownerUid.trim()
            else -> false
        }
    }

    /**
     * Serializes a BorrowRequestData to an exact 17-field map (no extra fields).
     * Pure JVM-safe map helper for both production JSON serialization and JVM unit tests.
     */
    fun toFieldMap(req: BorrowRequestData): Map<String, Any> {
        val cleanThumb = req.itemThumb.takeIf {
            it.length <= MAX_ITEM_THUMB_CHARS && SAFE_RASTER_DATA_PREFIX.containsMatchIn(it)
        }.orEmpty()
        val cleanAvatar = req.requesterAvatar.takeIf {
            it.length <= MAX_REQUESTER_AVATAR_CHARS && SAFE_RASTER_DATA_PREFIX.containsMatchIn(it)
        }.orEmpty()
        val cleanStatus = if (req.status in BorrowStatus.VALID_STATUSES) req.status else BorrowStatus.PENDING
        return linkedMapOf(
            "reqId" to req.reqId.trim().take(48),
            "requesterUid" to req.requesterUid.trim().take(128),
            "requesterUsername" to SocialProfileService.normalizeUsername(req.requesterUsername).take(24),
            "requesterDisplayName" to req.requesterDisplayName.trim().take(50),
            "requesterAvatar" to cleanAvatar,
            "ownerUid" to req.ownerUid.trim().take(128),
            "ownerUsername" to SocialProfileService.normalizeUsername(req.ownerUsername).take(24),
            "ownerDisplayName" to req.ownerDisplayName.trim().take(50),
            "itemId" to req.itemId.trim().take(MAX_ITEM_ID_CHARS),
            "itemName" to req.itemName.trim().ifBlank { "Parça" }.take(MAX_ITEM_NAME_CHARS),
            "itemThumb" to cleanThumb,
            "durationLabel" to req.durationLabel.trim().take(MAX_DURATION_CHARS),
            "note" to req.note.trim().take(MAX_NOTE_CHARS),
            "status" to cleanStatus,
            "createdAtMs" to req.createdAtMs.coerceAtLeast(0L),
            "respondedAtMs" to req.respondedAtMs.coerceAtLeast(0L),
            "updatedAtMs" to req.updatedAtMs.coerceAtLeast(req.createdAtMs.coerceAtLeast(0L))
        )
    }

    fun toFirestoreFieldsJson(req: BorrowRequestData): JSONObject {
        val map = toFieldMap(req)
        val obj = JSONObject()
        map.forEach { (k, v) ->
            when (v) {
                is Long -> obj.put(k, intVal(v))
                is Number -> obj.put(k, intVal(v.toLong()))
                else -> obj.put(k, strVal(v.toString()))
            }
        }
        return obj
    }

    fun parseFieldMap(
        docName: String = "",
        stringFields: Map<String, String>,
        longFields: Map<String, Long>
    ): BorrowRequestData? {
        val idFromPath = docName.substringAfterLast('/', "")
        val reqId = stringFields["reqId"].orEmpty().trim().ifBlank { idFromPath }
        val requesterUid = stringFields["requesterUid"].orEmpty().trim()
        val ownerUid = stringFields["ownerUid"].orEmpty().trim()
        val itemId = stringFields["itemId"].orEmpty().trim()
        val itemName = stringFields["itemName"].orEmpty().trim()
        if (!isValidReqId(reqId) || requesterUid.isEmpty() || ownerUid.isEmpty() || itemId.isEmpty() || itemName.isEmpty()) {
            return null
        }
        val rawStatus = stringFields["status"].orEmpty().trim()
        val status = if (rawStatus in BorrowStatus.VALID_STATUSES) rawStatus else BorrowStatus.PENDING
        return BorrowRequestData(
            reqId = reqId,
            requesterUid = requesterUid,
            requesterUsername = stringFields["requesterUsername"].orEmpty().trim(),
            requesterDisplayName = stringFields["requesterDisplayName"].orEmpty().trim(),
            requesterAvatar = stringFields["requesterAvatar"].orEmpty(),
            ownerUid = ownerUid,
            ownerUsername = stringFields["ownerUsername"].orEmpty().trim(),
            ownerDisplayName = stringFields["ownerDisplayName"].orEmpty().trim(),
            itemId = itemId.take(MAX_ITEM_ID_CHARS),
            itemName = itemName.take(MAX_ITEM_NAME_CHARS),
            itemThumb = stringFields["itemThumb"].orEmpty(),
            durationLabel = stringFields["durationLabel"].orEmpty().trim().take(MAX_DURATION_CHARS),
            note = stringFields["note"].orEmpty().trim().take(MAX_NOTE_CHARS),
            status = status,
            createdAtMs = (longFields["createdAtMs"] ?: 0L).coerceAtLeast(0L),
            respondedAtMs = (longFields["respondedAtMs"] ?: 0L).coerceAtLeast(0L),
            updatedAtMs = (longFields["updatedAtMs"] ?: 0L).coerceAtLeast(0L)
        )
    }

    fun parseFirestoreDoc(doc: JSONObject): BorrowRequestData? {
        val f = doc.optJSONObject("fields") ?: return null
        return parseFieldMap(
            docName = doc.optString("name", ""),
            stringFields = mapOf(
                "reqId" to fsString(f, "reqId"),
                "requesterUid" to fsString(f, "requesterUid"),
                "requesterUsername" to fsString(f, "requesterUsername"),
                "requesterDisplayName" to fsString(f, "requesterDisplayName"),
                "requesterAvatar" to fsString(f, "requesterAvatar"),
                "ownerUid" to fsString(f, "ownerUid"),
                "ownerUsername" to fsString(f, "ownerUsername"),
                "ownerDisplayName" to fsString(f, "ownerDisplayName"),
                "itemId" to fsString(f, "itemId"),
                "itemName" to fsString(f, "itemName"),
                "itemThumb" to fsString(f, "itemThumb"),
                "durationLabel" to fsString(f, "durationLabel"),
                "note" to fsString(f, "note"),
                "status" to fsString(f, "status")
            ),
            longFields = mapOf(
                "createdAtMs" to fsLong(f, "createdAtMs"),
                "respondedAtMs" to fsLong(f, "respondedAtMs"),
                "updatedAtMs" to fsLong(f, "updatedAtMs")
            )
        )
    }

    // ==================== Notification & DM Payload Builders (1:1 Android & Web) ====================

    fun buildNotificationPayload(type: String, req: BorrowRequestData): BorrowNotificationPayload {
        val safeName = req.itemName.trim().ifBlank { "Parça" }.take(96)
        val preview = when (type) {
            "borrow_request" -> "\"$safeName\" parçasını ödünç almak istiyor."
            "borrow_accepted" -> "\"$safeName\" için ödünç alma isteğini onayladı."
            "borrow_declined" -> "\"$safeName\" için ödünç alma isteğini reddetti."
            else -> "\"$safeName\" ödünç isteği güncellendi."
        }.take(MAX_PREVIEW_CHARS)
        return BorrowNotificationPayload(
            type = type,
            postId = req.reqId.take(48),
            postOwnerUid = req.ownerUid.take(128),
            previewText = preview
        )
    }

    fun extractItemNameFromPreview(previewText: String): String {
        val clean = previewText.trim()
        if (clean.isEmpty()) return ""
        QUOTED_ITEM_NAME_REGEX.find(clean)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let {
            return it
        }
        return clean.take(80)
    }

    fun formatOsNotification(
        type: String,
        actor: String,
        previewText: String,
        isTurkish: Boolean = true
    ): Pair<String, String> {
        val safeActor = actor.trim().ifBlank { if (isTurkish) "Bir arkadaşın" else "A friend" }
        val itemName = extractItemNameFromPreview(previewText).ifBlank { if (isTurkish) "parça" else "piece" }
        return when (type) {
            "borrow_request" -> if (isTurkish) {
                "Yeni Ödünç İsteği" to "$safeActor, \"$itemName\" parçasını ödünç almak istiyor. Onaylıyor musun?"
            } else {
                "New Borrow Request" to "$safeActor wants to borrow \"$itemName\". Approve or decline?"
            }
            "borrow_accepted" -> if (isTurkish) {
                "Ödünç İsteğin Onaylandı" to "$safeActor, \"$itemName\" için ödünç alma isteğini onayladı!"
            } else {
                "Borrow Request Approved" to "$safeActor approved your borrow request for \"$itemName\"!"
            }
            "borrow_declined" -> if (isTurkish) {
                "Ödünç İsteğin Reddedildi" to "$safeActor, \"$itemName\" için ödünç alma isteğini şu an için reddetti."
            } else {
                "Borrow Request Declined" to "$safeActor declined your borrow request for \"$itemName\" for now."
            }
            else -> if (isTurkish) {
                "Ödünç İsteği" to "$safeActor: $previewText"
            } else {
                "Borrow Request" to "$safeActor: $previewText"
            }
        }
    }

    fun formatNotificationCardMessage(
        type: String,
        actor: String,
        itemName: String,
        lang: AppLanguage
    ): String {
        val safeActor = actor.trim().ifBlank { localizedText(lang, "Kullanıcı", "User") }
        val safeItem = itemName.trim().ifBlank { localizedText(lang, "parça", "piece") }
        return when (type) {
            "borrow_request" -> localizedText(
                lang,
                "$safeActor, \"$safeItem\" parçasını ödünç almak istiyor.",
                "$safeActor wants to borrow \"$safeItem\"."
            )
            "borrow_accepted" -> localizedText(
                lang,
                "$safeActor, \"$safeItem\" için ödünç alma isteğini onayladı!",
                "$safeActor approved your borrow request for \"$safeItem\"!"
            )
            "borrow_declined" -> localizedText(
                lang,
                "$safeActor, \"$safeItem\" için ödünç alma isteğini şu an için reddetti.",
                "$safeActor declined your borrow request for \"$safeItem\" for now."
            )
            else -> localizedText(lang, "$safeActor ödünç isteği güncellendi.", "$safeActor updated a borrow request.")
        }
    }

    fun buildBorrowRequestDmPayload(req: BorrowRequestData): BorrowDmCardPayload {
        val safeName = req.itemName.trim().ifBlank { "Parça" }.take(MAX_ITEM_NAME_CHARS)
        val safeDur = req.durationLabel.trim().take(MAX_DURATION_CHARS)
        val caption = if (safeDur.isNotEmpty()) "$safeName · $safeDur" else safeName
        val bodyText = req.note.trim().ifBlank { "\"$safeName\" parçasını ödünç almak istiyor." }
        return BorrowDmCardPayload(
            msgType = "borrow_request",
            sharedPostId = req.reqId.take(48),
            sharedPostOwnerUid = req.ownerUid.take(128),
            sharedPostOwnerUsername = SocialProfileService.normalizeUsername(req.ownerUsername).take(24),
            sharedPostCaption = caption.take(MAX_CAPTION_CHARS),
            sharedPostThumb = req.itemThumb.take(MAX_ITEM_THUMB_CHARS),
            text = bodyText.take(1000),
            lastMessageText = "Ödünç isteği: $safeName".take(200)
        )
    }

    fun buildBorrowResponseDmPayload(req: BorrowRequestData, accepted: Boolean): BorrowDmCardPayload {
        val safeName = req.itemName.trim().ifBlank { "Parça" }.take(MAX_ITEM_NAME_CHARS)
        val prefix = if (accepted) "accepted" else "declined"
        val caption = "$prefix|$safeName"
        val bodyText = if (accepted) {
            "\"$safeName\" için ödünç alma isteğini onayladı."
        } else {
            "\"$safeName\" için ödünç alma isteğini reddetti."
        }
        val lastText = if (accepted) {
            "Ödünç isteğini onayladı: $safeName"
        } else {
            "Ödünç isteğini reddetti: $safeName"
        }
        return BorrowDmCardPayload(
            msgType = "borrow_response",
            sharedPostId = req.reqId.take(48),
            sharedPostOwnerUid = req.ownerUid.take(128),
            sharedPostOwnerUsername = SocialProfileService.normalizeUsername(req.ownerUsername).take(24),
            sharedPostCaption = caption.take(MAX_CAPTION_CHARS),
            sharedPostThumb = req.itemThumb.take(MAX_ITEM_THUMB_CHARS),
            text = bodyText.take(1000),
            lastMessageText = lastText.take(200)
        )
    }

    fun parseBorrowResponseCaption(caption: String): BorrowResponseCaptionParts {
        val raw = caption.trim()
        return when {
            raw.startsWith("accepted|") -> BorrowResponseCaptionParts(true, raw.removePrefix("accepted|").trim())
            raw.startsWith("declined|") -> BorrowResponseCaptionParts(false, raw.removePrefix("declined|").trim())
            else -> BorrowResponseCaptionParts(false, raw)
        }
    }

    fun parseBorrowRequestCaption(caption: String): Pair<String, String> {
        val parts = caption.split(" · ", limit = 2)
        val itemName = parts.getOrNull(0).orEmpty().trim()
        val duration = parts.getOrNull(1).orEmpty().trim()
        return itemName to duration
    }

    fun formatConfirmPrompt(ownerUsername: String, itemName: String, lang: AppLanguage): String {
        val handle = ownerUsername.trim().removePrefix("@")
        val cleanName = itemName.trim()
        return localizedText(
            lang,
            "@$handle adlı arkadaşına \"$cleanName\" için ödünç alma isteği göndermek istediğine emin misin?",
            "Are you sure you want to send a borrow request to @$handle for \"$cleanName\"?"
        )
    }

    fun formatSentToast(ownerUsername: String, lang: AppLanguage): String {
        val handle = ownerUsername.trim().removePrefix("@")
        return localizedText(
            lang,
            "Ödünç isteğin @$handle adlı arkadaşına gönderildi.",
            "Your borrow request was sent to @$handle."
        )
    }

    fun formatStatusLabel(status: String, ownerPerspective: Boolean, lang: AppLanguage): String = when (status) {
        BorrowStatus.PENDING -> localizedText(lang, "Yanıt Bekleniyor", "Awaiting Response")
        BorrowStatus.ACCEPTED -> if (ownerPerspective) {
            localizedText(lang, "Onayladın", "Approved")
        } else {
            localizedText(lang, "Onaylandı", "Approved")
        }
        BorrowStatus.DECLINED -> if (ownerPerspective) {
            localizedText(lang, "Reddettin", "Declined")
        } else {
            localizedText(lang, "Reddedildi", "Declined")
        }
        BorrowStatus.CANCELLED -> localizedText(lang, "İptal Edildi", "Cancelled")
        BorrowStatus.RETURNED -> localizedText(lang, "İade Edildi", "Returned")
        else -> ""
    }

    fun formatShowcaseSectionBadge(section: String, lang: AppLanguage): String = when (section.trim().lowercase()) {
        "favorites" -> localizedText(lang, "Favori", "Favorite")
        "selected" -> localizedText(lang, "Seçili", "Selected")
        "wishlist" -> localizedText(lang, "İstek Listesi", "Wishlist")
        else -> localizedText(lang, "Dolabından", "From Closet")
    }

    // ==================== Firestore REST Operations ====================

    suspend fun fetchBorrowRequest(context: Context, reqId: String): BorrowRequestData? =
        withContext(Dispatchers.IO) {
            val cleanId = reqId.trim()
            if (!isValidReqId(cleanId)) return@withContext null
            val (_, token) = AnalyticsService.getOrCreateAuthCredentials(context) ?: return@withContext null
            val (code, body) = execFs("GET", "$FS_BASE/borrow_requests/${enc(cleanId)}", token, null)
            if (code !in 200..299 || body.isBlank()) return@withContext null
            val parsed = runCatching { parseFirestoreDoc(JSONObject(body)) }.getOrNull() ?: return@withContext null
            publishCached(parsed)
            parsed
        }

    suspend fun fetchBorrowRequestsByIds(
        context: Context,
        reqIds: Collection<String>
    ): Map<String, BorrowRequestData> = withContext(Dispatchers.IO) {
        val unique = reqIds.map { it.trim() }.filter { isValidReqId(it) }.distinct().take(30)
        if (unique.isEmpty()) return@withContext emptyMap()
        val (_, token) = AnalyticsService.getOrCreateAuthCredentials(context) ?: return@withContext emptyMap()
        val out = LinkedHashMap<String, BorrowRequestData>()
        coroutineScope {
            unique.chunked(6).forEach { batch ->
                val fetched = batch.map { rid ->
                    async {
                        val (code, body) = execFs("GET", "$FS_BASE/borrow_requests/${enc(rid)}", token, null)
                        if (code in 200..299 && body.isNotBlank()) {
                            runCatching { parseFirestoreDoc(JSONObject(body)) }.getOrNull()
                        } else null
                    }
                }.awaitAll().filterNotNull()
                fetched.forEach { out[it.reqId] = it }
            }
        }
        publishCachedAll(out.values.toList())
        out
    }

    suspend fun fetchActiveBorrowRequestForItem(
        context: Context,
        ownerUid: String,
        itemId: String
    ): BorrowRequestData? = withContext(Dispatchers.IO) {
        val cleanOwner = ownerUid.trim()
        val cleanItem = itemId.trim()
        if (!UID_REGEX.matches(cleanOwner) || cleanItem.isEmpty()) return@withContext null
        val (myUid, token) = AnalyticsService.getOrCreateAuthCredentials(context) ?: return@withContext null
        val docs = queryBySingleField(token, "borrow_requests", "requesterUid", myUid, limit = 60)
        val parsed = docs.mapNotNull(::parseFirestoreDoc)
        publishCachedAll(parsed)
        val matches = parsed
            .filter {
                it.ownerUid == cleanOwner &&
                    it.itemId == cleanItem &&
                    (it.status == BorrowStatus.PENDING || it.status == BorrowStatus.ACCEPTED)
            }
            .sortedByDescending { it.updatedAtMs }
        matches.firstOrNull { it.status == BorrowStatus.ACCEPTED } ?: matches.firstOrNull()
    }

    suspend fun sendBorrowRequest(
        context: Context,
        myProfile: LocalProfileConfig,
        ownerHeader: PublicProfileHeader,
        item: ShowcaseItemData,
        durationLabel: String = "",
        note: String = ""
    ): Result<BorrowRequestData> = withContext(Dispatchers.IO) {
        val effProfile = if (myProfile.username.isBlank() && myProfile.displayName.isBlank()) {
            SocialProfileService.loadLocalProfile(context)
        } else myProfile
        if (!SocialProfileService.isValidUsername(effProfile.username)) {
            return@withContext Result.failure(
                IllegalStateException("USERNAME_REQUIRED:Ödünç isteği göndermek için önce kullanıcı adı oluşturmalısın.")
            )
        }
        runCatching {
            SafetyAndModerationService.assertNotBannedOrMuted(context, action = "borrow")
            if (note.trim().isNotEmpty()) {
                ContentModerationEngine.assertTextAllowed(note.trim().take(140), field = "borrow_note")
            }
            SafetyAndModerationService.checkBorrowRateLimit(context, ownerHeader.uid.trim(), item.itemId.trim())
        }.onFailure { return@withContext Result.failure(it) }
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("Sunucuya bağlanılamadı"))
        val (myUid, token) = creds
        val ownerUid = ownerHeader.uid.trim()
        if (ownerUid.isEmpty() || ownerUid == myUid) {
            return@withContext Result.failure(IllegalArgumentException("Kendi parçan için ödünç isteği gönderemezsin."))
        }
        if (item.section.equals("wishlist", ignoreCase = true)) {
            return@withContext Result.failure(IllegalArgumentException("İstek listesindeki parçalar için ödünç isteği gönderilemez."))
        }

        val itemLockKey = "send:${myUid}:${ownerUid}:${item.itemId}"
        if (!inFlightReqLocks.add(itemLockKey)) {
            return@withContext Result.failure(IllegalStateException("İstek gönderiliyor, lütfen bekle."))
        }

        try {
            // 1. Verify block & mutual friendship live
            val blocked = SocialProfileService.fetchAllBlockedUidsSync(token, myUid, strict = false)
            if (ownerUid in blocked) {
                return@withContext Result.failure(IllegalStateException("Bu kullanıcıya ödünç isteği gönderilemez."))
            }
            val myRelStatus = fetchFollowStatusSync(token, myUid, ownerUid)
            val theirRelStatus = fetchFollowStatusSync(token, ownerUid, myUid)
            if (!isMutualFriend(myUid, ownerUid, myRelStatus, theirRelStatus)) {
                return@withContext Result.failure(
                    IllegalStateException("Ödünç isteği gönderebilmek için karşılıklı arkadaş olmalısınız.")
                )
            }

            // 2. Duplicate guard
            val existingDocs = queryBySingleField(token, "borrow_requests", "requesterUid", myUid, limit = 60)
            val activeExisting = existingDocs.mapNotNull(::parseFirestoreDoc).firstOrNull {
                it.ownerUid == ownerUid &&
                    it.itemId == item.itemId &&
                    (it.status == BorrowStatus.PENDING || it.status == BorrowStatus.ACCEPTED)
            }
            if (activeExisting != null) {
                publishCached(activeExisting)
                return@withContext Result.failure(
                    IllegalStateException(
                        if (activeExisting.status == BorrowStatus.ACCEPTED) "Bu parça için zaten onaylanmış bir ödünç kaydın var."
                        else "Bu parça için zaten bekleyen bir ödünç isteğin var."
                    )
                )
            }

            val nowMs = safeNowMs()
            val reqId = generateReqId(nowMs)
            val cleanUser = SocialProfileService.normalizeUsername(effProfile.username).take(24)
            val cleanDisplay = effProfile.displayName.trim().take(50).ifBlank { cleanUser }
            val cleanAvatar = when {
                effProfile.avatarThumbBase64.length <= MAX_REQUESTER_AVATAR_CHARS &&
                    SAFE_RASTER_DATA_PREFIX.containsMatchIn(effProfile.avatarThumbBase64) -> effProfile.avatarThumbBase64
                effProfile.avatarBase64.length <= MAX_REQUESTER_AVATAR_CHARS &&
                    SAFE_RASTER_DATA_PREFIX.containsMatchIn(effProfile.avatarBase64) -> effProfile.avatarBase64
                effProfile.avatarBase64.startsWith("data:image/") ->
                    SocialProfileService.encodeAvatarThumbFromDataUrl(effProfile.avatarBase64)
                else -> ""
            }
            val cleanThumb = if (item.photoBase64.startsWith("data:image/")) {
                SocialFeedService.compressImageDataUrl(item.photoBase64, maxBytesChars = 136_000, maxSide = 600).orEmpty()
            } else ""

            val cleanOwnerUser = SocialProfileService.normalizeUsername(ownerHeader.username).take(24)
            val cleanOwnerDisplay = ownerHeader.displayName.trim().take(50).ifBlank { cleanOwnerUser }
            val cleanItemName = item.name.trim().ifBlank { "Parça" }.take(MAX_ITEM_NAME_CHARS)
            val cleanDuration = durationLabel.trim().take(MAX_DURATION_CHARS)
            val cleanNote = note.trim().take(MAX_NOTE_CHARS)

            val request = BorrowRequestData(
                reqId = reqId,
                requesterUid = myUid,
                requesterUsername = cleanUser,
                requesterDisplayName = cleanDisplay,
                requesterAvatar = cleanAvatar,
                ownerUid = ownerUid,
                ownerUsername = cleanOwnerUser,
                ownerDisplayName = cleanOwnerDisplay,
                itemId = item.itemId.trim().take(MAX_ITEM_ID_CHARS),
                itemName = cleanItemName,
                itemThumb = cleanThumb,
                durationLabel = cleanDuration,
                note = cleanNote,
                status = BorrowStatus.PENDING,
                createdAtMs = nowMs,
                respondedAtMs = 0L,
                updatedAtMs = nowMs
            )

            // 3. Create borrow_requests/{reqId}
            val (cCode, cBody) = execFs(
                "PATCH",
                "$FS_BASE/borrow_requests/${enc(reqId)}?currentDocument.exists=false",
                token,
                JSONObject().put("fields", toFirestoreFieldsJson(request)).toString()
            )
            if (cCode !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException(SocialProfileService.formatFsError(cCode, cBody, "Ödünç isteği oluşturulamadı"))
                )
            }
            runCatching { SafetyAndModerationService.recordBorrowCreated(context) }
            publishCached(request)

            // 4. Write social notification to owner
            val notifPayload = buildNotificationPayload("borrow_request", request)
            runCatching {
                SocialFeedService.sendNotificationBestEffort(
                    context = context,
                    targetUid = ownerUid,
                    type = notifPayload.type,
                    myProfile = effProfile,
                    postId = notifPayload.postId,
                    postOwnerUid = notifPayload.postOwnerUid,
                    previewText = notifPayload.previewText
                )
            }

            // 5. Write interactive borrow_request DM card (auto-creating accepted conversation if needed)
            val dmPayload = buildBorrowRequestDmPayload(request)
            runCatching {
                DirectMessageService.sendBorrowCardMessage(
                    context = context,
                    partnerUid = ownerUid,
                    myProfile = effProfile,
                    payload = dmPayload
                )
            }

            AnalyticsService.trackFeature("borrow_request_send")
            Result.success(request)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            Result.failure(err)
        } finally {
            inFlightReqLocks.remove(itemLockKey)
        }
    }

    suspend fun respondToBorrowRequest(
        context: Context,
        myProfile: LocalProfileConfig,
        reqId: String,
        accept: Boolean
    ): Result<BorrowRequestData> = withContext(Dispatchers.IO) {
        val cleanId = reqId.trim()
        if (!isValidReqId(cleanId)) {
            return@withContext Result.failure(SecurityException("Geçersiz ödünç isteği kimliği"))
        }
        val lockKey = "resp:$cleanId"
        if (!inFlightReqLocks.add(lockKey)) {
            return@withContext Result.failure(IllegalStateException("İşlem zaten devam ediyor."))
        }
        try {
            val effProfile = if (myProfile.username.isBlank() && myProfile.displayName.isBlank()) {
                SocialProfileService.loadLocalProfile(context)
            } else myProfile
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Sunucuya bağlanılamadı"))
            val (myUid, token) = creds

            val (gCode, gBody) = execFs("GET", "$FS_BASE/borrow_requests/${enc(cleanId)}", token, null)
            if (gCode !in 200..299 || gBody.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Ödünç isteği bulunamadı."))
            }
            val current = parseFirestoreDoc(JSONObject(gBody))
                ?: return@withContext Result.failure(IllegalStateException("Ödünç isteği okunamadı."))
            publishCached(current)

            val targetStatus = if (accept) BorrowStatus.ACCEPTED else BorrowStatus.DECLINED
            if (!canTransitionStatus(current.status, targetStatus, myUid, current.requesterUid, current.ownerUid)) {
                return@withContext Result.failure(
                    IllegalStateException(
                        if (current.status != BorrowStatus.PENDING) "Bu ödünç isteği zaten yanıtlanmış veya iptal edilmiş."
                        else "Bu isteği yalnızca parça sahibi yanıtlayabilir."
                    )
                )
            }

            val nowMs = maxOf(safeNowMs(), current.createdAtMs)
            val updated = current.copy(
                status = targetStatus,
                respondedAtMs = nowMs,
                updatedAtMs = nowMs
            )

            val (pCode, pBody) = execFs(
                "PATCH",
                "$FS_BASE/borrow_requests/${enc(cleanId)}",
                token,
                JSONObject().put("fields", toFirestoreFieldsJson(updated)).toString()
            )
            if (pCode !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException(SocialProfileService.formatFsError(pCode, pBody, "Ödünç isteği güncellenemedi"))
                )
            }
            if (!accept) {
                SafetyAndModerationService.recordBorrowDeclinedOrCancelled(context, updated.ownerUid, updated.itemId)
            }
            publishCached(updated)

            // Notify requester
            val notifType = if (accept) "borrow_accepted" else "borrow_declined"
            val notifPayload = buildNotificationPayload(notifType, updated)
            runCatching {
                SocialFeedService.sendNotificationBestEffort(
                    context = context,
                    targetUid = updated.requesterUid,
                    type = notifPayload.type,
                    myProfile = effProfile,
                    postId = notifPayload.postId,
                    postOwnerUid = notifPayload.postOwnerUid,
                    previewText = notifPayload.previewText
                )
            }

            // Send DM response card
            val dmPayload = buildBorrowResponseDmPayload(updated, accepted = accept)
            runCatching {
                DirectMessageService.sendBorrowCardMessage(
                    context = context,
                    partnerUid = updated.requesterUid,
                    myProfile = effProfile,
                    payload = dmPayload
                )
            }

            AnalyticsService.trackFeature("borrow_request_respond", targetStatus)
            Result.success(updated)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            Result.failure(err)
        } finally {
            inFlightReqLocks.remove(lockKey)
        }
    }

    suspend fun cancelBorrowRequest(
        context: Context,
        reqId: String
    ): Result<BorrowRequestData> = withContext(Dispatchers.IO) {
        val cleanId = reqId.trim()
        if (!isValidReqId(cleanId)) {
            return@withContext Result.failure(SecurityException("Geçersiz ödünç isteği kimliği"))
        }
        val lockKey = "cancel:$cleanId"
        if (!inFlightReqLocks.add(lockKey)) {
            return@withContext Result.failure(IllegalStateException("İşlem devam ediyor."))
        }
        try {
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Sunucuya bağlanılamadı"))
            val (myUid, token) = creds
            val (gCode, gBody) = execFs("GET", "$FS_BASE/borrow_requests/${enc(cleanId)}", token, null)
            if (gCode !in 200..299 || gBody.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Ödünç isteği bulunamadı."))
            }
            val current = parseFirestoreDoc(JSONObject(gBody))
                ?: return@withContext Result.failure(IllegalStateException("Ödünç isteği okunamadı."))
            if (!canTransitionStatus(current.status, BorrowStatus.CANCELLED, myUid, current.requesterUid, current.ownerUid)) {
                publishCached(current)
                return@withContext Result.failure(IllegalStateException("Bu istek artık geri çekilemez."))
            }
            val nowMs = maxOf(safeNowMs(), current.createdAtMs)
            val updated = current.copy(status = BorrowStatus.CANCELLED, updatedAtMs = nowMs)
            val (pCode, pBody) = execFs(
                "PATCH",
                "$FS_BASE/borrow_requests/${enc(cleanId)}",
                token,
                JSONObject().put("fields", toFirestoreFieldsJson(updated)).toString()
            )
            if (pCode !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException(SocialProfileService.formatFsError(pCode, pBody, "İstek geri çekilemedi"))
                )
            }
            SafetyAndModerationService.recordBorrowDeclinedOrCancelled(context, updated.ownerUid, updated.itemId)
            publishCached(updated)
            AnalyticsService.trackFeature("borrow_request_cancel")
            Result.success(updated)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            Result.failure(err)
        } finally {
            inFlightReqLocks.remove(lockKey)
        }
    }

    suspend fun markBorrowReturned(
        context: Context,
        reqId: String
    ): Result<BorrowRequestData> = withContext(Dispatchers.IO) {
        val cleanId = reqId.trim()
        if (!isValidReqId(cleanId)) {
            return@withContext Result.failure(SecurityException("Geçersiz ödünç isteği kimliği"))
        }
        val lockKey = "return:$cleanId"
        if (!inFlightReqLocks.add(lockKey)) {
            return@withContext Result.failure(IllegalStateException("İşlem devam ediyor."))
        }
        try {
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Sunucuya bağlanılamadı"))
            val (myUid, token) = creds
            val (gCode, gBody) = execFs("GET", "$FS_BASE/borrow_requests/${enc(cleanId)}", token, null)
            if (gCode !in 200..299 || gBody.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Ödünç kaydı bulunamadı."))
            }
            val current = parseFirestoreDoc(JSONObject(gBody))
                ?: return@withContext Result.failure(IllegalStateException("Ödünç kaydı okunamadı."))
            if (!canTransitionStatus(current.status, BorrowStatus.RETURNED, myUid, current.requesterUid, current.ownerUid)) {
                publishCached(current)
                return@withContext Result.failure(IllegalStateException("Yalnızca onaylı ödünç kayıtları iade olarak işaretlenebilir."))
            }
            val nowMs = maxOf(safeNowMs(), current.updatedAtMs)
            val updated = current.copy(status = BorrowStatus.RETURNED, updatedAtMs = nowMs)
            val (pCode, pBody) = execFs(
                "PATCH",
                "$FS_BASE/borrow_requests/${enc(cleanId)}",
                token,
                JSONObject().put("fields", toFirestoreFieldsJson(updated)).toString()
            )
            if (pCode !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException(SocialProfileService.formatFsError(pCode, pBody, "İade durumu kaydedilemedi"))
                )
            }
            publishCached(updated)
            AnalyticsService.trackFeature("borrow_request_return")
            Result.success(updated)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            Result.failure(err)
        } finally {
            inFlightReqLocks.remove(lockKey)
        }
    }

    // ==================== Internal Firestore REST Helpers ====================

    private fun safeNowMs(): Long =
        System.currentTimeMillis().coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS - 5000L)

    private fun fetchFollowStatusSync(token: String, followerUid: String, targetUid: String): String? {
        val fid = "${followerUid}_$targetUid"
        val (code, body) = execFs("GET", "$FS_BASE/follows/${enc(fid)}", token, null)
        if (code !in 200..299 || body.isBlank()) return null
        val f = runCatching { JSONObject(body).optJSONObject("fields") }.getOrNull() ?: return null
        return fsString(f, "status").ifBlank { null }
    }

    private fun queryBySingleField(
        token: String,
        collection: String,
        field: String,
        value: String,
        limit: Int = 60
    ): List<JSONObject> {
        val sq = JSONObject()
            .put("from", JSONArray().put(JSONObject().put("collectionId", collection)))
            .put(
                "where",
                JSONObject().put(
                    "fieldFilter",
                    JSONObject()
                        .put("field", JSONObject().put("fieldPath", field))
                        .put("op", "EQUAL")
                        .put("value", strVal(value))
                )
            )
            .put("limit", limit)
        val (code, body) = execFs("POST", "$FS_BASE:runQuery", token, JSONObject().put("structuredQuery", sq).toString())
        val arr = socialQueryRows(code, body, strict = false)
        return buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.optJSONObject("document")?.let { add(it) }
            }
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun execFs(method: String, url: String, bearer: String, jsonBody: String?): Pair<Int, String> {
        val uri = URI(url)
        val host = uri.host?.lowercase(Locale.ROOT) ?: return 0 to ""
        if (!uri.scheme.equals("https", ignoreCase = true) || host !in ALLOWED_HOSTS) return 0 to ""
        var conn: HttpsURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpsURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 15_000
                useCaches = false
                setRequestProperty("Authorization", "Bearer $bearer")
                if (method == "PATCH") {
                    requestMethod = "POST"
                    setRequestProperty("X-HTTP-Method-Override", "PATCH")
                } else {
                    requestMethod = method
                }
                if (jsonBody != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    BufferedWriter(OutputStreamWriter(outputStream, Charsets.UTF_8)).use { it.write(jsonBody) }
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (_: Exception) {
            0 to ""
        } finally {
            conn?.disconnect()
        }
    }

    private fun strVal(v: String) = JSONObject().put("stringValue", v)
    private fun intVal(v: Long) = JSONObject().put("integerValue", v.toString())
    private fun fsString(fields: JSONObject?, key: String): String =
        fields?.optJSONObject(key)?.optString("stringValue", "").orEmpty()
    private fun fsLong(fields: JSONObject?, key: String): Long =
        fields?.optJSONObject(key)?.optString("integerValue", "")?.toLongOrNull() ?: 0L
}
