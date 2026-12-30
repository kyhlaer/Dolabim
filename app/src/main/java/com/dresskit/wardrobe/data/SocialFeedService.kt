package com.dresskit.wardrobe.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.Base64
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.CommentLikeState
import com.dresskit.wardrobe.model.CommentPinData
import com.dresskit.wardrobe.model.CommentSortMode
import com.dresskit.wardrobe.model.CommentThread
import com.dresskit.wardrobe.model.LocalProfileConfig
import com.dresskit.wardrobe.model.PinDurationOption
import com.dresskit.wardrobe.model.PostCommentData
import com.dresskit.wardrobe.model.PostLiker
import com.dresskit.wardrobe.model.PublicProfileHeader
import com.dresskit.wardrobe.model.SavedPostRef
import com.dresskit.wardrobe.model.SocialNotificationData
import com.dresskit.wardrobe.model.SocialPostData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HttpsURLConnection

/**
 * Cloud REST client for the Dolabim Social Feed:
 * - Public posts (`public_posts/{postId}`) & Follower-only private posts (`public_profiles/{uid}/private_posts/{postId}`)
 * - Chunked video upload & playback cache (`media_chunks/{0..15}`)
 * - 15-minute caption edit window & deletion
 * - Comments with photos / animated GIFs (`comments/{commentId}`)
 * - Per-user notifications (`notifications/{targetUid}/items/{notifId}`)
 * - Post privacy migration when toggling account visibility
 */
object SocialFeedService {

    private const val FIREBASE_PROJECT_ID = "dolabim-stats"
    private const val FS_BASE =
        "https://firestore.googleapis.com/v1/projects/$FIREBASE_PROJECT_ID/databases/(default)/documents"
    private val ALLOWED_HOSTS = setOf("firestore.googleapis.com")
    private val POST_ID_REGEX = Regex("^[A-Za-z0-9_-]{8,48}$")
    private val UID_REGEX = Regex("^[A-Za-z0-9_-]{1,128}$")
    private val COMMENT_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,80}$")
    private val COMMENT_LIKE_NOTIF_ID_REGEX = Regex("^cl_[0-9a-f]{24}$")
    private val REPLY_COMMENT_ID_REGEX = Regex("^c_r[A-Za-z0-9]{10}_([A-Za-z0-9_-]{1,48})$")
    private val LEADING_MENTION_REGEX = Regex("^@([a-zA-Z0-9][a-zA-Z0-9_.]{1,22}[a-zA-Z0-9])(?:\\s+([\\s\\S]*))?$")
    private const val REPLY_NONCE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
    const val COMMENT_REPLY_PREVIEW_PREFIX = "↩ "
    const val COMMENT_LIKE_PREVIEW_PREFIX = "♥ "
    const val AUTO_EXPAND_REPLY_THRESHOLD = 2
    private const val MIN_VALID_EPOCH_MS = 1700000000001L
    private const val MAX_VALID_EPOCH_MS = 4102444800000L
    private const val VIDEO_CHUNK_BYTES = 500_000
    private const val MAX_VIDEO_BYTES = 7_500_000L
    private const val MAX_VIDEO_CHUNKS = 16
    private const val PREFS_SAVED_POSTS = "dolabim_prefs"
    private const val KEY_SAVED_POSTS = "saved_social_posts_v1"

    const val POST_PHOTO_MAX_SIDE_1_TO_2 = 1440
    const val POST_PHOTO_MAX_CHARS_1_TO_2 = 205_000
    const val POST_PHOTO_MAX_SIDE_3_TO_4 = 1200
    const val POST_PHOTO_MAX_CHARS_3_TO_4 = 175_000
    val SMART_JPEG_QUALITIES = intArrayOf(88, 82, 76, 70, 64, 56, 48)
    val SMART_DOWNSCALE_QUALITIES = intArrayOf(78, 70, 62, 54, 46)

    // In-memory Stale-While-Revalidate caches for instant first-frame post & counter rendering
    private val postLikeStateCache = ConcurrentHashMap<String, Pair<Int, Boolean>>()
    private val postCommentCountCache = ConcurrentHashMap<String, Int>()
    private val postCommentLikesCache = ConcurrentHashMap<String, ConcurrentHashMap<String, CommentLikeState>>()
    private val inFlightCommentLikeKeys = ConcurrentHashMap.newKeySet<String>()
    private val sentCommentLikeNotifs = ConcurrentHashMap.newKeySet<String>()
    private val commentLikeSessionGen = AtomicLong(0L)
    private val feedPostsCache = ConcurrentHashMap<String, List<SocialPostData>>()

    fun getCommentLikeSessionGeneration(): Long = commentLikeSessionGen.get()

    fun acquireCommentLikeLock(uid: String, commentId: String): Boolean {
        val cid = commentId.trim()
        if (cid.isEmpty()) return false
        return inFlightCommentLikeKeys.add("${uid.trim()}:$cid")
    }

    fun releaseCommentLikeLock(uid: String, commentId: String) {
        inFlightCommentLikeKeys.remove("${uid.trim()}:${commentId.trim()}")
    }

    fun isCommentLikeInFlight(uid: String, commentId: String): Boolean =
        "${uid.trim()}:${commentId.trim()}" in inFlightCommentLikeKeys

    fun getCachedFeedPosts(followingOnly: Boolean): List<SocialPostData>? =
        feedPostsCache[if (followingOnly) "following" else "all"]

    fun cacheFeedPosts(followingOnly: Boolean, posts: List<SocialPostData>) {
        feedPostsCache[if (followingOnly) "following" else "all"] = posts
    }

    fun getCachedPostLikeState(postId: String): Pair<Int, Boolean>? = postLikeStateCache[postId]
    fun cachePostLikeState(postId: String, count: Int, likedByMe: Boolean) {
        postLikeStateCache[postId] = count.coerceAtLeast(0) to likedByMe
    }

    fun getCachedPostCommentCount(postId: String): Int? = postCommentCountCache[postId]
    fun cachePostCommentCount(postId: String, count: Int) {
        postCommentCountCache[postId] = count.coerceAtLeast(0)
    }

    fun getCachedPostCommentLikes(postId: String): Map<String, CommentLikeState>? =
        postCommentLikesCache[postId]?.toMap()

    fun cachePostCommentLikes(postId: String, states: Map<String, CommentLikeState>) {
        val map = ConcurrentHashMap<String, CommentLikeState>()
        states.forEach { (k, v) -> map[k] = CommentLikeState(v.count.coerceAtLeast(0), v.likedByMe) }
        postCommentLikesCache[postId] = map
    }

    fun updateCachedCommentLike(postId: String, commentId: String, state: CommentLikeState) {
        val map = postCommentLikesCache.computeIfAbsent(postId) { ConcurrentHashMap() }
        map[commentId] = CommentLikeState(state.count.coerceAtLeast(0), state.likedByMe)
    }

    fun removeCachedCommentLike(postId: String, commentId: String) {
        postCommentLikesCache[postId]?.remove(commentId)
    }

    fun clearSessionCaches() {
        commentLikeSessionGen.incrementAndGet()
        postLikeStateCache.clear()
        postCommentCountCache.clear()
        postCommentLikesCache.clear()
        inFlightCommentLikeKeys.clear()
        sentCommentLikeNotifs.clear()
        feedPostsCache.clear()
        BorrowRequestService.clearSessionCache()
    }

    fun postPhotoBudgetForCount(photoCount: Int): Pair<Int, Int> =
        if (photoCount >= 3) {
            POST_PHOTO_MAX_SIDE_3_TO_4 to POST_PHOTO_MAX_CHARS_3_TO_4
        } else {
            POST_PHOTO_MAX_SIDE_1_TO_2 to POST_PHOTO_MAX_CHARS_1_TO_2
        }

    fun computeTargetDimensions(width: Int, height: Int, maxSide: Int): Pair<Int, Int> {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val longest = maxOf(w, h)
        if (longest <= maxSide) return w to h
        val scale = maxSide.toFloat() / longest.toFloat()
        return (w * scale).toInt().coerceAtLeast(64) to (h * scale).toInt().coerceAtLeast(64)
    }

    /**
     * Pure smart-quality + optional gentle downscale selection loop, used by production encoders
     * and unit-testable directly on JVM without Android Bitmap native dependencies.
     */
    fun encodeWithSmartQualityBudget(
        initialWidth: Int,
        initialHeight: Int,
        maxSide: Int,
        maxChars: Int,
        minSide: Int = 256,
        qualities: IntArray = SMART_JPEG_QUALITIES,
        downscaleQualities: IntArray = SMART_DOWNSCALE_QUALITIES,
        encodeAttempt: (width: Int, height: Int, quality: Int) -> String?
    ): String? {
        var (curW, curH) = computeTargetDimensions(initialWidth, initialHeight, maxSide)
        for (scalePass in 0 until 5) {
            val qList = if (scalePass == 0) qualities else downscaleQualities
            for (q in qList) {
                val candidate = encodeAttempt(curW, curH, q)
                if (!candidate.isNullOrEmpty() && candidate.length <= maxChars) {
                    return candidate
                }
            }
            val nextW = (curW * 0.82f).toInt().coerceAtLeast(minSide.coerceAtMost(curW))
            val nextH = (curH * 0.82f).toInt().coerceAtLeast(minSide.coerceAtMost(curH))
            if (nextW == curW && nextH == curH) break
            curW = nextW
            curH = nextH
        }
        val fallback = encodeAttempt(curW, curH, 40)
        return fallback?.takeIf { it.isNotEmpty() && it.length <= maxChars }
    }

    // ==================== Local Saved Posts (Bookmarks, 0 Firestore writes) ====================

    private fun escapeJsonStr(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code >= 0x20) append(ch)
            }
        }
    }

    fun serializeSavedPostRefsToString(refs: List<SavedPostRef>): String {
        val ordered = refs.sortedByDescending { it.savedAtMs }
        return buildString {
            append('[')
            ordered.forEachIndexed { idx, ref ->
                if (idx > 0) append(',')
                append("{\"postId\":\"")
                append(escapeJsonStr(ref.postId))
                append("\",\"ownerUid\":\"")
                append(escapeJsonStr(ref.ownerUid))
                append("\",\"isPrivate\":")
                append(ref.isPrivate)
                append(",\"savedAtMs\":")
                append(ref.savedAtMs)
                append('}')
            }
            append(']')
        }
    }

    private val SAVED_OBJ_REGEX = Regex("\\{[^{}]*\\}")
    private val SAVED_STR_FIELD = Regex("\"([A-Za-z0-9_]+)\"\\s*:\\s*\"([^\"]*)\"")
    private val SAVED_BOOL_FIELD = Regex("\"isPrivate\"\\s*:\\s*(true|false)")
    private val SAVED_LONG_FIELD = Regex("\"savedAtMs\"\\s*:\\s*(\\d+)")

    fun parseSavedPostRefsJson(rawJson: String?): List<SavedPostRef> {
        if (rawJson.isNullOrBlank()) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<SavedPostRef>()
        for (objMatch in SAVED_OBJ_REGEX.findAll(rawJson)) {
            val block = objMatch.value
            var postId = ""
            var ownerUid = ""
            for (m in SAVED_STR_FIELD.findAll(block)) {
                when (m.groupValues[1]) {
                    "postId" -> postId = m.groupValues[2].trim()
                    "ownerUid" -> ownerUid = m.groupValues[2].trim().take(128)
                }
            }
            if (!POST_ID_REGEX.matches(postId) || !seen.add(postId)) continue
            val isPrivate = SAVED_BOOL_FIELD.find(block)?.groupValues?.get(1) == "true"
            val savedAtMs = SAVED_LONG_FIELD.find(block)?.groupValues?.get(1)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            out.add(SavedPostRef(postId = postId, ownerUid = ownerUid, isPrivate = isPrivate, savedAtMs = savedAtMs))
        }
        return out.sortedByDescending { it.savedAtMs }
    }

    fun serializeSavedPostRefsJson(refs: List<SavedPostRef>): JSONArray {
        val arr = JSONArray()
        refs.sortedByDescending { it.savedAtMs }.forEach { arr.put(it.toJson()) }
        return arr
    }

    fun toggleSavedPostInList(
        current: List<SavedPostRef>,
        postId: String,
        ownerUid: String,
        isPrivate: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<List<SavedPostRef>, Boolean> {
        if (!POST_ID_REGEX.matches(postId)) return current to false
        val exists = current.any { it.postId == postId }
        return if (exists) {
            current.filterNot { it.postId == postId }.sortedByDescending { it.savedAtMs } to false
        } else {
            (listOf(SavedPostRef(postId = postId, ownerUid = ownerUid, isPrivate = isPrivate, savedAtMs = nowMs)) + current)
                .distinctBy { it.postId }
                .sortedByDescending { it.savedAtMs } to true
        }
    }

    fun orderAndFilterSavedPosts(
        refs: List<SavedPostRef>,
        resolvedById: Map<String, SocialPostData?>
    ): Pair<List<SocialPostData>, List<String>> {
        val orderedRefs = refs.sortedByDescending { it.savedAtMs }
        val posts = ArrayList<SocialPostData>()
        val staleIds = ArrayList<String>()
        for (ref in orderedRefs) {
            if (!resolvedById.containsKey(ref.postId)) continue
            val post = resolvedById[ref.postId]
            if (post != null) {
                posts.add(post)
            } else {
                staleIds.add(ref.postId)
            }
        }
        return posts to staleIds
    }

    fun loadSavedPostRefs(context: Context): List<SavedPostRef> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_SAVED_POSTS, Context.MODE_PRIVATE)
        return parseSavedPostRefsJson(prefs.getString(KEY_SAVED_POSTS, null))
    }

    fun saveSavedPostRefs(context: Context, refs: List<SavedPostRef>) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_SAVED_POSTS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_SAVED_POSTS, serializeSavedPostRefsJson(refs).toString()).apply()
    }

    fun isPostSaved(context: Context, postId: String): Boolean =
        loadSavedPostRefs(context).any { it.postId == postId }

    fun toggleSavedPost(context: Context, post: SocialPostData): Pair<List<SavedPostRef>, Boolean> {
        val current = loadSavedPostRefs(context)
        val (updated, savedNow) = toggleSavedPostInList(
            current = current,
            postId = post.postId,
            ownerUid = post.ownerUid,
            isPrivate = post.isPrivatePost,
            nowMs = System.currentTimeMillis()
        )
        saveSavedPostRefs(context, updated)
        return updated to savedNow
    }

    fun removeSavedPostRef(context: Context, postId: String): List<SavedPostRef> {
        val updated = loadSavedPostRefs(context).filterNot { it.postId == postId }
        saveSavedPostRefs(context, updated)
        return updated
    }

    suspend fun fetchSavedPostsFresh(
        context: Context,
        cachedPosts: List<SocialPostData> = emptyList()
    ): Result<List<SocialPostData>> = withContext(Dispatchers.IO) {
        runCatching {
            val refs = loadSavedPostRefs(context)
            if (refs.isEmpty()) return@runCatching emptyList()
            val cacheById = cachedPosts.associateBy { it.postId }
            val resolved = LinkedHashMap<String, SocialPostData?>()
            val confirmedStale = LinkedHashSet<String>()
            coroutineScope {
                val jobs = refs.map { ref ->
                    async {
                        val liveResult = fetchSinglePost(context, ref.postId, ref.ownerUid)
                        if (liveResult.isSuccess) {
                            val live = liveResult.getOrNull()
                            ref.postId to (live to (live == null))
                        } else {
                            // Network or quota error: keep cached copy if available and do NOT prune ref
                            ref.postId to (cacheById[ref.postId] to false)
                        }
                    }
                }
                jobs.awaitAll().forEach { (postId, pair) ->
                    val (postData, isStale) = pair
                    if (postData != null) {
                        resolved[postId] = postData
                    } else if (isStale) {
                        resolved[postId] = null
                        confirmedStale.add(postId)
                    }
                }
            }
            if (confirmedStale.isNotEmpty()) {
                val cleaned = refs.filterNot { it.postId in confirmedStale }
                saveSavedPostRefs(context, cleaned)
            }
            orderAndFilterSavedPosts(refs, resolved).first
        }
    }

    private fun safeNowMs(): Long =
        System.currentTimeMillis().coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS - 5000L)

    private fun randomId(prefix: String = ""): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789_-"
        val rnd = SecureRandom()
        val tail = buildString(14) { repeat(14) { append(chars[rnd.nextInt(chars.length)]) } }
        return (prefix + tail).take(44)
    }

    private fun cleanOwnerMeta(context: Context, profile: LocalProfileConfig): Triple<String, String, String> {
        val eff = if (profile.username.isBlank() && profile.displayName.isBlank()) {
            SocialProfileService.loadLocalProfile(context)
        } else profile
        val cleanUser = SocialProfileService.normalizeUsername(eff.username).take(24)
        val cleanDisplay = eff.displayName.trim().take(50).ifBlank { cleanUser }
        val cleanAvatar = if (eff.avatarThumbBase64.startsWith("data:image/") && eff.avatarThumbBase64.length <= 39_000) {
            eff.avatarThumbBase64
        } else if (eff.avatarBase64.startsWith("data:image/") && eff.avatarBase64.length <= 39_000) {
            eff.avatarBase64
        } else if (eff.avatarBase64.startsWith("data:image/")) {
            SocialProfileService.encodeAvatarThumbFromDataUrl(eff.avatarBase64)
        } else ""
        return Triple(cleanUser, cleanDisplay, cleanAvatar)
    }

    private fun postCollectionPath(ownerUid: String, isPrivatePost: Boolean): String =
        if (isPrivatePost) "public_profiles/${enc(ownerUid)}/private_posts" else "public_posts"

    private fun postDocUrl(ownerUid: String, postId: String, isPrivatePost: Boolean): String =
        "$FS_BASE/${postCollectionPath(ownerUid, isPrivatePost)}/${enc(postId)}"

    suspend fun fetchFeedPosts(
        context: Context,
        followingOnly: Boolean,
        myIsPrivate: Boolean
    ): Result<List<SocialPostData>> = withContext(Dispatchers.IO) {
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("İnternet bağlantısı kurulamadı"))
        val (myUid, token) = creds
        runCatching {
            val blockedUids = SocialProfileService.fetchAllBlockedUidsSync(token, myUid, strict = true)

            val followingDocs = queryBySingleField(token, "follows", "followerUid", myUid, strict = true)
            val acceptedFollowingUids = followingDocs.mapNotNull { doc ->
                val f = doc.optJSONObject("fields") ?: return@mapNotNull null
                if (fsString(f, "status") == "accepted") fsString(f, "targetUid") else null
            }.filter { it !in blockedUids }.toSet()

            val collected = LinkedHashMap<String, SocialPostData>()

            // 1. Fetch public posts
            listCollectionPath(token, "public_posts", strict = true).mapNotNull {
                parsePostDoc(it, isPrivatePost = false)
            }.forEach { p ->
                if (p.ownerUid !in blockedUids) collected[p.postId] = p
            }

            // 2. Fetch own private posts + accepted private friends' private posts
            val privateOwnersToFetch = LinkedHashSet<String>().apply {
                add(myUid)
                addAll(acceptedFollowingUids)
            }
            for (ownerUid in privateOwnersToFetch.take(40)) {
                if (ownerUid in blockedUids && ownerUid != myUid) continue
                if (!ownerUid.matches(Regex("^[A-Za-z0-9_-]{1,128}$"))) continue
                val docs = try {
                    listCollectionPath(token, "public_profiles/${enc(ownerUid)}/private_posts", strict = true)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    val msg = e.message.orEmpty()
                    if (msg.contains("403") || msg.contains("404") || msg.contains("izni reddedildi", ignoreCase = true)) {
                        emptyList()
                    } else {
                        throw e
                    }
                }
                docs.mapNotNull { parsePostDoc(it, isPrivatePost = true) }.forEach { p ->
                    if (p.ownerUid !in blockedUids) collected[p.postId] = p
                }
            }

            val sorted = collected.values
                .filter { post ->
                    val targetType = if (post.isPrivatePost) "private_post" else "post"
                    if (post.ownerUid in blockedUids) false
                    else if (SafetyAndModerationService.isContentHiddenByReport(context, targetType, post.postId)) false
                    else if (!followingOnly) true
                    else post.ownerUid == myUid || post.ownerUid in acceptedFollowingUids
                }
                .sortedByDescending { it.createdAtMs }
            sorted
        }
    }

    suspend fun fetchSinglePost(
        context: Context,
        postId: String,
        ownerUid: String = ""
    ): Result<SocialPostData?> = withContext(Dispatchers.IO) {
        runCatching {
            if (!POST_ID_REGEX.matches(postId)) return@runCatching null
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: throw IllegalStateException("Bağlantı kurulamadı")
            val (myUid, token) = creds
            val blockedUids = SocialProfileService.fetchAllBlockedUidsSync(token, myUid)

            if (ownerUid.matches(Regex("^[A-Za-z0-9_-]{1,128}$"))) {
                if (ownerUid in blockedUids && ownerUid != myUid) return@runCatching null
                val (pCode, pBody) = execFs("GET", "$FS_BASE/public_profiles/${enc(ownerUid)}/private_posts/${enc(postId)}", token, null)
                if (pCode in 200..299) {
                    val parsed = parsePostDoc(JSONObject(pBody), isPrivatePost = true)
                    return@runCatching parsed?.takeIf { it.ownerUid !in blockedUids }
                }
                if (pCode == 429 || pCode == 0 || pCode >= 500) {
                    requireSocialRead(pCode)
                }
            }
            val (pubCode, pubBody) = execFs("GET", "$FS_BASE/public_posts/${enc(postId)}", token, null)
            if (pubCode in 200..299) {
                val parsed = parsePostDoc(JSONObject(pubBody), isPrivatePost = false)
                return@runCatching parsed?.takeIf { it.ownerUid !in blockedUids }
            }
            if (pubCode == 429 || pubCode == 0 || pubCode >= 500) {
                requireSocialRead(pubCode)
            }
            null
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    suspend fun createPost(
        context: Context,
        myProfile: LocalProfileConfig,
        postKind: String,
        caption: String,
        mediaType: String, // "photo" | "video" | "text"
        photoDataUrls: List<String>,
        videoFile: File?,
        attachedItem: ClothingItem?,
        lang: AppLanguage = AppLanguage.TR,
        onStatus: ((String) -> Unit)? = null
    ): Result<SocialPostData> = withContext(Dispatchers.IO) {
        runCatching {
            SafetyAndModerationService.assertNotBannedOrMuted(context, action = "post")
            ContentModerationEngine.assertTextAllowed(caption.trim().take(800), field = "post_caption")
            SafetyAndModerationService.checkPostRateLimit(context, isVideo = mediaType == "video")
        }.onFailure { return@withContext Result.failure(it) }
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("Sunucuya bağlanılamadı"))
        val (myUid, token) = creds
        val effProfile = SocialProfileService.loadLocalProfile(context).let { stored ->
            if (myProfile.username.isNotBlank() || myProfile.displayName.isNotBlank()) myProfile else stored
        }
        if (!SocialProfileService.isValidUsername(effProfile.username)) {
            return@withContext Result.failure(IllegalStateException("USERNAME_REQUIRED:Gönderi paylaşmak için önce bir kullanıcı adı oluşturmalısın"))
        }
        val isPrivateAccount = effProfile.isPrivate
        val (cleanUser, cleanDisplay, cleanAvatar) = cleanOwnerMeta(context, effProfile)
        val cleanCaption = caption.trim().take(800)
        val validKind = if (postKind in setOf("outfit", "new_piece", "look", "photo", "video", "question")) {
            postKind
        } else "outfit"
        val nowMs = safeNowMs()
        val postId = randomId("p_")

        val rawPhotos = if (mediaType == "photo") photoDataUrls.take(4) else emptyList()
        val (targetMaxSide, targetMaxChars) = postPhotoBudgetForCount(rawPhotos.size)
        val cleanPhotos = if (mediaType == "photo") {
            rawPhotos.mapNotNull { raw ->
                compressImageDataUrl(raw, maxBytesChars = targetMaxChars, maxSide = targetMaxSide)
            }
        } else emptyList()

        if (mediaType == "photo" && cleanPhotos.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("En az 1 geçerli fotoğraf eklemelisin"))
        }
        if (mediaType == "photo") {
            runCatching {
                MediaModerationClient.moderateImagesForCloudUpload(
                    images = cleanPhotos,
                    contextTag = "post",
                    text = cleanCaption,
                    idToken = token,
                    uid = myUid,
                    lang = lang,
                    skipSessionCache = true,
                    onStatus = onStatus
                )
            }.onFailure { return@withContext Result.failure(it) }
        }
        if (mediaType == "text" && cleanCaption.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Gönderi açıklaması boş olamaz"))
        }

        var posterBase64 = ""
        var chunkCount = 0
        var videoMime = ""
        var videoDurSec = 0

        if (mediaType == "video") {
            if (videoFile == null || !videoFile.exists() || videoFile.length() <= 0L) {
                return@withContext Result.failure(IllegalArgumentException("Geçerli bir video seçilmedi"))
            }
            if (videoFile.length() > MAX_VIDEO_BYTES) {
                return@withContext Result.failure(IllegalArgumentException("Video boyutu en fazla 7.5 MB olabilir"))
            }
            val meta = extractVideoPosterAndDuration(videoFile)
            posterBase64 = meta.first
            videoDurSec = meta.second.coerceIn(0, 60)
            videoMime = "video/mp4"

            runCatching {
                MediaModerationClient.moderateVideoForCloudUpload(
                    videoFile = videoFile,
                    posterBase64 = posterBase64,
                    text = cleanCaption,
                    idToken = token,
                    lang = lang,
                    onStatus = onStatus
                )
            }.onFailure { return@withContext Result.failure(it) }

            val rawBytes = videoFile.readBytes()
            val chunks = ArrayList<ByteArray>()
            var pos = 0
            while (pos < rawBytes.size && chunks.size < MAX_VIDEO_CHUNKS) {
                val end = minOf(rawBytes.size, pos + VIDEO_CHUNK_BYTES)
                chunks.add(rawBytes.copyOfRange(pos, end))
                pos = end
            }
            if (pos < rawBytes.size || chunks.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Video parça limiti (16 parça) aşıldı"))
            }
            val baseCol = postCollectionPath(myUid, isPrivateAccount)
            for (i in chunks.indices) {
                val b64 = Base64.encodeToString(chunks[i], Base64.NO_WRAP)
                val cFields = JSONObject()
                    .put("ownerUid", strVal(myUid))
                    .put("index", intVal(i.toLong()))
                    .put("b64", strVal(b64))
                val (cCode, cBody) = execFs(
                    "PATCH",
                    "$FS_BASE/$baseCol/${enc(postId)}/media_chunks/$i",
                    token,
                    JSONObject().put("fields", cFields).toString()
                )
                if (cCode !in 200..299) {
                    return@withContext Result.failure(IllegalStateException(SocialProfileService.formatFsError(cCode, cBody, "Video parçası yüklenemedi")))
                }
            }
            chunkCount = chunks.size
            runCatching {
                val cacheDir = File(context.cacheDir, "social_videos").apply { mkdirs() }
                videoFile.copyTo(File(cacheDir, "$postId.mp4"), overwrite = true)
            }
        }

        val itemName = attachedItem?.let {
            it.name.ifBlank { it.subCategory.label }.take(120)
        }.orEmpty()
        val itemCat = attachedItem?.category?.name?.take(32).orEmpty()
        val itemPrice = attachedItem?.priceText?.take(40).orEmpty()
        val itemUrl = attachedItem?.productUrl?.take(1000).orEmpty()

        val fields = buildPostFields(
            postId = postId,
            ownerUid = myUid,
            ownerUsername = cleanUser,
            ownerDisplayName = cleanDisplay,
            ownerAvatar = cleanAvatar,
            postKind = validKind,
            caption = cleanCaption,
            mediaType = mediaType,
            photos = cleanPhotos,
            posterBase64 = posterBase64,
            chunkCount = chunkCount,
            videoMime = videoMime,
            videoDurationSec = videoDurSec,
            attachedItemName = itemName,
            attachedCategory = itemCat,
            attachedPriceText = itemPrice,
            attachedProductUrl = itemUrl,
            createdAtMs = nowMs,
            editedAtMs = 0L
        )
        val (pCode, pBody) = execFs(
            "PATCH",
            postDocUrl(myUid, postId, isPrivateAccount),
            token,
            JSONObject().put("fields", fields).toString()
        )
        if (pCode !in 200..299) {
            return@withContext Result.failure(IllegalStateException(SocialProfileService.formatFsError(pCode, pBody, "Gönderi paylaşılamadı")))
        }

        runCatching { SafetyAndModerationService.recordPostCreated(context, isVideo = mediaType == "video") }
        AnalyticsService.trackFeature("post_create", "$validKind/$mediaType")
        Result.success(
            SocialPostData(
                postId = postId,
                ownerUid = myUid,
                ownerUsername = cleanUser,
                ownerDisplayName = cleanDisplay,
                ownerAvatar = cleanAvatar,
                postKind = validKind,
                caption = cleanCaption,
                mediaType = mediaType,
                photos = cleanPhotos,
                posterBase64 = posterBase64,
                chunkCount = chunkCount,
                videoMime = videoMime,
                videoDurationSec = videoDurSec,
                attachedItemName = itemName,
                attachedCategory = itemCat,
                attachedPriceText = itemPrice,
                attachedProductUrl = itemUrl,
                createdAtMs = nowMs,
                editedAtMs = 0L,
                isPrivatePost = isPrivateAccount
            )
        )
    }

    suspend fun loadPostVideoFile(context: Context, post: SocialPostData): Result<File> =
        withContext(Dispatchers.IO) {
            if (!POST_ID_REGEX.matches(post.postId)) {
                return@withContext Result.failure(SecurityException("Geçersiz gönderi kimliği"))
            }
            if (post.chunkCount !in 1..MAX_VIDEO_CHUNKS) {
                return@withContext Result.failure(IllegalArgumentException("Geçersiz video parça sayısı"))
            }
            val cacheDir = File(context.cacheDir, "social_videos").apply { mkdirs() }
            val outFile = File(cacheDir, "${post.postId}.mp4")
            if (outFile.exists() && outFile.length() > 0L) {
                return@withContext Result.success(outFile)
            }
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
            val (_, token) = creds
            val baseCol = postCollectionPath(post.ownerUid, post.isPrivatePost)

            val tmpFile = File(cacheDir, "${post.postId}.tmp")
            tmpFile.delete()
            runCatching {
                var totalWritten = 0L
                val maxDecodedBytes = MAX_VIDEO_BYTES + 1_000_000L
                FileOutputStream(tmpFile).use { fos ->
                    for (i in 0 until post.chunkCount) {
                        val (code, body) = execFs(
                            "GET",
                            "$FS_BASE/$baseCol/${enc(post.postId)}/media_chunks/$i",
                            token,
                            null
                        )
                        if (code !in 200..299) {
                            throw IllegalStateException("Video indirilemedi ($code)")
                        }
                        val b64 = fsString(JSONObject(body).optJSONObject("fields"), "b64")
                        if (b64.isBlank()) {
                            throw IllegalStateException("Video parçası bozuk")
                        }
                        val decoded = Base64.decode(b64, Base64.DEFAULT)
                        totalWritten += decoded.size
                        if (totalWritten > maxDecodedBytes) {
                            throw SecurityException("Video boyutu güvenlik sınırını aşıyor")
                        }
                        fos.write(decoded)
                    }
                }
                if (!tmpFile.renameTo(outFile)) {
                    throw IllegalStateException("Video dosyası taşınamadı")
                }
                outFile
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { err ->
                    tmpFile.delete()
                    if (err is CancellationException) throw err
                    Result.failure(err)
                }
            )
        }

    suspend fun editPostCaption(
        context: Context,
        post: SocialPostData,
        newCaption: String
    ): Result<SocialPostData> = withContext(Dispatchers.IO) {
        runCatching {
            SafetyAndModerationService.assertNotBannedOrMuted(context, action = "post")
            ContentModerationEngine.assertTextAllowed(newCaption.trim().take(800), field = "post_caption")
        }.onFailure { return@withContext Result.failure(it) }
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
        val (myUid, token) = creds
        if (post.ownerUid != myUid) {
            return@withContext Result.failure(SecurityException("Sadece kendi gönderini düzenleyebilirsin"))
        }
        val nowMs = safeNowMs()
        if (!post.canEditCaption(nowMs)) {
            return@withContext Result.failure(IllegalStateException("15 dakikalık düzenleme süresi doldu"))
        }
        val cleanCap = newCaption.trim().take(800)
        if (post.mediaType == "text" && cleanCap.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Yazı gönderisi boş bırakılamaz"))
        }

        val fields = buildPostFields(
            postId = post.postId,
            ownerUid = post.ownerUid,
            ownerUsername = post.ownerUsername,
            ownerDisplayName = post.ownerDisplayName,
            ownerAvatar = post.ownerAvatar,
            postKind = post.postKind,
            caption = cleanCap,
            mediaType = post.mediaType,
            photos = post.photos,
            posterBase64 = post.posterBase64,
            chunkCount = post.chunkCount,
            videoMime = post.videoMime,
            videoDurationSec = post.videoDurationSec,
            attachedItemName = post.attachedItemName,
            attachedCategory = post.attachedCategory,
            attachedPriceText = post.attachedPriceText,
            attachedProductUrl = post.attachedProductUrl,
            createdAtMs = post.createdAtMs,
            editedAtMs = nowMs
        )
        val (code, body) = execFs(
            "PATCH",
            postDocUrl(post.ownerUid, post.postId, post.isPrivatePost),
            token,
            JSONObject().put("fields", fields).toString()
        )
        if (code !in 200..299) {
            return@withContext Result.failure(
                IllegalStateException(
                    if (code == 403) "15 dakikalık düzenleme süresi dolmuş"
                    else SocialProfileService.formatFsError(code, body, "Düzenlenemedi")
                )
            )
        }
        AnalyticsService.trackFeature("post_edit")
        Result.success(post.copy(caption = cleanCap, editedAtMs = nowMs))
    }

    suspend fun deletePost(context: Context, post: SocialPostData): Result<Unit> =
        withContext(Dispatchers.IO) {
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
            val (myUid, token) = creds
            if (post.ownerUid != myUid) {
                return@withContext Result.failure(SecurityException("Yetkisiz işlem"))
            }
            val baseCol = postCollectionPath(post.ownerUid, post.isPrivatePost)
            // Delete comments & video chunks cleanly first
            val comments = listCollectionPath(token, "$baseCol/${enc(post.postId)}/comments")
            comments.forEach { doc ->
                val cid = doc.optString("name", "").substringAfterLast('/')
                if (cid.isNotBlank()) execFs("DELETE", "$FS_BASE/$baseCol/${enc(post.postId)}/comments/${enc(cid)}", token, null)
            }
            for (i in 0 until post.chunkCount) {
                execFs("DELETE", "$FS_BASE/$baseCol/${enc(post.postId)}/media_chunks/$i", token, null)
            }
            val (code, _) = execFs("DELETE", postDocUrl(post.ownerUid, post.postId, post.isPrivatePost), token, null)
            if (code in 200..299 || code == 404) {
                AnalyticsService.trackFeature("post_delete")
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException("Silinemedi ($code)"))
            }
        }

    /**
     * Migrates user's own posts when account visibility toggles between Public and Private,
     * so private account posts are immediately hidden from non-followers at the database rule level.
     */
    suspend fun migrateMyPostsForPrivacy(
        context: Context,
        myUid: String,
        nextIsPrivate: Boolean
    ) = withContext(Dispatchers.IO) {
        val creds = AnalyticsService.getOrCreateAuthCredentials(context) ?: return@withContext
        val (_, token) = creds
        val srcDocs = if (nextIsPrivate) {
            queryBySingleField(token, "public_posts", "ownerUid", myUid)
        } else {
            listCollectionPath(token, "public_profiles/${enc(myUid)}/private_posts")
        }
        srcDocs.forEach { doc ->
            val post = parsePostDoc(doc, isPrivatePost = !nextIsPrivate) ?: return@forEach
            val srcCol = postCollectionPath(myUid, isPrivatePost = !nextIsPrivate)
            val dstCol = postCollectionPath(myUid, isPrivatePost = nextIsPrivate)

            // Copy video chunks first
            for (i in 0 until post.chunkCount) {
                val (gc, gb) = execFs("GET", "$FS_BASE/$srcCol/${enc(post.postId)}/media_chunks/$i", token, null)
                if (gc in 200..299) {
                    val b64 = fsString(JSONObject(gb).optJSONObject("fields"), "b64")
                    if (b64.isNotBlank()) {
                        val cFields = JSONObject()
                            .put("ownerUid", strVal(myUid))
                            .put("index", intVal(i.toLong()))
                            .put("b64", strVal(b64))
                        execFs("PATCH", "$FS_BASE/$dstCol/${enc(post.postId)}/media_chunks/$i", token, JSONObject().put("fields", cFields).toString())
                    }
                }
            }
            // Write post in destination collection
            val fields = buildPostFields(
                postId = post.postId,
                ownerUid = post.ownerUid,
                ownerUsername = post.ownerUsername,
                ownerDisplayName = post.ownerDisplayName,
                ownerAvatar = post.ownerAvatar,
                postKind = post.postKind,
                caption = post.caption,
                mediaType = post.mediaType,
                photos = post.photos,
                posterBase64 = post.posterBase64,
                chunkCount = post.chunkCount,
                videoMime = post.videoMime,
                videoDurationSec = post.videoDurationSec,
                attachedItemName = post.attachedItemName,
                attachedCategory = post.attachedCategory,
                attachedPriceText = post.attachedPriceText,
                attachedProductUrl = post.attachedProductUrl,
                createdAtMs = post.createdAtMs,
                editedAtMs = post.editedAtMs
            )
            val (wc, _) = execFs("PATCH", "$FS_BASE/$dstCol/${enc(post.postId)}", token, JSONObject().put("fields", fields).toString())
            if (wc in 200..299) {
                for (i in 0 until post.chunkCount) {
                    execFs("DELETE", "$FS_BASE/$srcCol/${enc(post.postId)}/media_chunks/$i", token, null)
                }
                val srcComments = listCollectionPath(token, "$srcCol/${enc(post.postId)}/comments")
                srcComments.forEach { cDoc ->
                    val cid = cDoc.optString("name", "").substringAfterLast('/')
                    val cFields = cDoc.optJSONObject("fields")
                    if (cid.isNotBlank() && cFields != null) {
                        val (copyCode, _) = execFs(
                            "PATCH",
                            "$FS_BASE/$dstCol/${enc(post.postId)}/comments/${enc(cid)}",
                            token,
                            JSONObject().put("fields", cFields).toString()
                        )
                        if (copyCode in 200..299) {
                            execFs("DELETE", "$FS_BASE/$srcCol/${enc(post.postId)}/comments/${enc(cid)}", token, null)
                        }
                    }
                }
                execFs("DELETE", "$FS_BASE/$srcCol/${enc(post.postId)}", token, null)
            }
        }
    }

    suspend fun fetchPostLikeState(
        context: Context,
        postId: String
    ): Result<Pair<Int, Boolean>> = withContext(Dispatchers.IO) {
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
        val (myUid, token) = creds
        runCatching {
            val uids = fetchPostLikeUids(token, postId)
            val pair = uids.size to (myUid in uids)
            cachePostLikeState(postId, pair.first, pair.second)
            pair
        }
    }

    private fun fetchPostLikeUids(token: String, postId: String): List<String> =
        queryBySingleField(token, "item_likes", "targetKey", "post_$postId", strict = true)
            .mapNotNull { document ->
                val fields = document.optJSONObject("fields")
                val uid = fsString(fields, "uid")
                if (uid.isBlank()) null else uid to fsLong(fields, "createdAtMs")
            }
            .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
            .map { it.first }
            .distinct()

    suspend fun fetchPostLikers(context: Context, postId: String): Result<List<PostLiker>> =
        withContext(Dispatchers.IO) {
            val (myUid, token) = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
            val uids = runCatching { fetchPostLikeUids(token, postId) }.getOrElse {
                return@withContext Result.failure(it)
            }
            if (uids.isEmpty()) return@withContext Result.success(emptyList())
            val blocked = SocialProfileService.fetchAllBlockedUidsSync(token, myUid)
            val people = coroutineScope {
                uids.filterNot { it in blocked }.chunked(8).flatMap { batch ->
                    batch.map { uid ->
                        async {
                            val profile = runCatching {
                                SocialProfileService.fetchPublicProfileHeaderCached(token, uid)
                            }.getOrNull()
                            PostLiker(uid, profile?.username.orEmpty(), profile?.displayName.orEmpty(), profile?.avatarBase64.orEmpty())
                        }
                    }.awaitAll()
                }
            }
            Result.success(people)
        }

    suspend fun togglePostLike(
        context: Context,
        myProfile: LocalProfileConfig,
        post: SocialPostData
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            SafetyAndModerationService.assertNotBannedOrMuted(context, action = "like")
            SafetyAndModerationService.checkFollowOrLikeDebounce("like", "post_${post.postId}")
        }.onFailure { return@withContext Result.failure(it) }
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
        val (myUid, token) = creds
        val targetKey = "post_${post.postId}"
        val likeId = "${myUid}_$targetKey"
        val (gCode, _) = execFs("GET", "$FS_BASE/item_likes/${enc(likeId)}", token, null)
        if (gCode in 200..299) {
            val (dCode, _) = execFs("DELETE", "$FS_BASE/item_likes/${enc(likeId)}", token, null)
            return@withContext if (dCode in 200..299 || dCode == 404) Result.success(false)
            else Result.failure(IllegalStateException("Beğeni kaldırılamadı"))
        }
        val effMe = myProfile.takeIf { SocialProfileService.isValidUsername(it.username) } ?: SocialProfileService.loadLocalProfile(context)
        if (!SocialProfileService.isValidUsername(effMe.username)) {
            return@withContext Result.failure(IllegalStateException("USERNAME_REQUIRED:Gönderi beğenmek için önce bir kullanıcı adı oluşturmalısın"))
        }
        val fields = JSONObject()
            .put("uid", strVal(myUid))
            .put("targetKey", strVal(targetKey))
            .put("createdAtMs", intVal(safeNowMs()))
        val (pCode, _) = execFs("PATCH", "$FS_BASE/item_likes/${enc(likeId)}", token, JSONObject().put("fields", fields).toString())
        if (pCode !in 200..299) return@withContext Result.failure(IllegalStateException("Beğenilemedi ($pCode)"))

        AnalyticsService.trackFeature("post_like", post.postKind)
        if (post.ownerUid != myUid) {
            sendNotificationBestEffort(
                context = context,
                targetUid = post.ownerUid,
                type = "post_like",
                myProfile = myProfile,
                postId = post.postId,
                postOwnerUid = post.ownerUid,
                previewText = post.caption.ifBlank { "Gönderini beğendi" }.take(120)
            )
        }
        Result.success(true)
    }

    fun resolveCommentCount(storedCount: Int, fetchedCount: Int?): Int =
        (fetchedCount ?: storedCount).coerceAtLeast(0)

    fun adjustCommentCount(currentCount: Int, delta: Int): Int =
        (currentCount + delta).coerceAtLeast(0)

    fun parseParentCommentIdFromId(commentId: String): String {
        val m = REPLY_COMMENT_ID_REGEX.matchEntire(commentId.trim()) ?: return ""
        return m.groupValues[1]
    }

    fun resolveRootCommentId(comment: PostCommentData): String =
        comment.parentCommentId.trim()
            .ifBlank { parseParentCommentIdFromId(comment.commentId) }
            .ifBlank { comment.commentId.trim() }

    fun buildReplyCommentId(rootCommentId: String, nonceOverride: String? = null): String {
        val trimmed = rootCommentId.trim()
        val root = parseParentCommentIdFromId(trimmed).ifBlank { trimmed }
        if (!root.matches(Regex("^[A-Za-z0-9_-]{1,34}$"))) return randomId("c_")
        val nonce = if (nonceOverride != null && nonceOverride.matches(Regex("^[A-Za-z0-9]{10}$"))) {
            nonceOverride
        } else {
            val rnd = SecureRandom()
            buildString(10) {
                repeat(10) { append(REPLY_NONCE_CHARS[rnd.nextInt(REPLY_NONCE_CHARS.length)]) }
            }
        }
        val candidate = "c_r${nonce}_$root"
        return if (candidate.length <= 48) candidate else randomId("c_")
    }

    fun composeReplyStoredText(rawText: String, replyToUsername: String): String {
        val trimmed = rawText.trim()
        val cleanUser = SocialProfileService.normalizeUsername(replyToUsername)
        val mention = if (cleanUser.isNotBlank()) "@$cleanUser" else ""
        if (mention.isBlank()) return trimmed.take(500)
        if (trimmed.isEmpty()) return mention.take(500)
        if (
            trimmed.equals(mention, ignoreCase = true) ||
            trimmed.startsWith("$mention ", ignoreCase = true) ||
            trimmed.startsWith("$mention\n", ignoreCase = true)
        ) {
            return trimmed.take(500)
        }
        return "$mention $trimmed".take(500)
    }

    fun extractLeadingReplyMention(text: String, isReply: Boolean): Pair<String?, String> {
        if (!isReply) return null to text
        val trimmed = text.trimStart()
        val match = LEADING_MENTION_REGEX.matchEntire(trimmed) ?: return null to text
        return "@${match.groupValues[1]}" to match.groupValues[2].trim()
    }

    fun buildCommentThreads(comments: List<PostCommentData>): List<CommentThread> {
        if (comments.isEmpty()) return emptyList()
        val sorted = comments
            .map { c ->
                val effectiveParent = c.parentCommentId.trim().ifBlank { parseParentCommentIdFromId(c.commentId) }
                if (effectiveParent == c.parentCommentId) c else c.copy(parentCommentId = effectiveParent)
            }
            .sortedWith(compareBy<PostCommentData> { it.createdAtMs }.thenBy { it.commentId })

        val topLevelIds = sorted.asSequence()
            .filter { it.parentCommentId.isBlank() }
            .map { it.commentId }
            .toHashSet()

        val repliesByParent = LinkedHashMap<String, MutableList<PostCommentData>>()
        val topEntries = ArrayList<PostCommentData>()

        for (c in sorted) {
            if (c.parentCommentId.isNotBlank() && c.parentCommentId in topLevelIds) {
                repliesByParent.getOrPut(c.parentCommentId) { ArrayList() }.add(c)
            } else {
                topEntries.add(c)
            }
        }

        return topEntries.map { parent ->
            CommentThread(
                parent = parent,
                replies = repliesByParent[parent.commentId]?.toList().orEmpty()
            )
        }
    }

    fun buildSortedCommentThreads(
        comments: List<PostCommentData>,
        sortMode: CommentSortMode = CommentSortMode.NEWEST,
        likeCountsByCommentId: Map<String, Int> = emptyMap(),
        activePinnedCommentId: String? = null,
        freshTopCommentIds: List<String> = emptyList()
    ): List<CommentThread> {
        val baseThreads = buildCommentThreads(comments)
        if (baseThreads.isEmpty()) return emptyList()

        val cleanPinnedId = activePinnedCommentId?.trim().orEmpty()
        var pinnedThread: CommentThread? = null
        val remaining = ArrayList<CommentThread>(baseThreads.size)

        if (cleanPinnedId.isNotEmpty()) {
            for (thread in baseThreads) {
                if (thread.parent.commentId == cleanPinnedId) {
                    pinnedThread = thread
                } else {
                    val pinnedReply = thread.replies.firstOrNull { it.commentId == cleanPinnedId }
                    if (pinnedReply != null) {
                        pinnedThread = CommentThread(parent = pinnedReply, replies = emptyList())
                        remaining.add(
                            thread.copy(replies = thread.replies.filterNot { it.commentId == cleanPinnedId })
                        )
                    } else {
                        remaining.add(thread)
                    }
                }
            }
        } else {
            remaining.addAll(baseThreads)
        }

        val freshOrder = LinkedHashMap<String, Int>()
        if (sortMode == CommentSortMode.POPULAR) {
            freshTopCommentIds.forEachIndexed { idx, cid ->
                val clean = cid.trim()
                if (clean.isNotEmpty() && clean != cleanPinnedId && clean !in freshOrder) {
                    freshOrder[clean] = idx
                }
            }
        }

        val freshThreads = ArrayList<CommentThread>()
        val sortableThreads = ArrayList<CommentThread>(remaining.size)
        for (thread in remaining) {
            if (thread.parent.commentId in freshOrder) {
                freshThreads.add(thread)
            } else {
                sortableThreads.add(thread)
            }
        }
        freshThreads.sortByDescending { freshOrder[it.parent.commentId] ?: -1 }

        val sortedRemaining = when (sortMode) {
            CommentSortMode.NEWEST -> sortableThreads.sortedWith(
                compareByDescending<CommentThread> { it.parent.createdAtMs }
                    .thenByDescending { it.parent.commentId }
            )
            CommentSortMode.POPULAR -> sortableThreads.sortedWith(
                compareByDescending<CommentThread> { likeCountsByCommentId[it.parent.commentId] ?: 0 }
                    .thenByDescending { it.replies.size }
                    .thenByDescending { it.parent.createdAtMs }
                    .thenByDescending { it.parent.commentId }
            )
        }

        return buildList(baseThreads.size) {
            pinnedThread?.let { add(it) }
            addAll(freshThreads)
            addAll(sortedRemaining)
        }
    }

    fun isCommentThreadExpanded(
        rootCommentId: String,
        replyCount: Int,
        overrides: Map<String, Boolean>
    ): Boolean {
        if (replyCount <= 0) return false
        overrides[rootCommentId]?.let { return it }
        return replyCount <= AUTO_EXPAND_REPLY_THRESHOLD
    }

    fun isCommentReplyNotification(type: String, previewText: String): Boolean =
        type == "post_comment" && previewText.startsWith(COMMENT_REPLY_PREVIEW_PREFIX)

    fun stripCommentReplyPrefix(previewText: String): String =
        previewText.removePrefix(COMMENT_REPLY_PREVIEW_PREFIX).trim()

    fun isCommentLikeNotification(type: String, previewText: String, notifId: String = ""): Boolean {
        val cleanType = type.trim()
        val cleanId = notifId.trim()
        if (cleanType == "comment_like") return true
        if (COMMENT_LIKE_NOTIF_ID_REGEX.matches(cleanId)) return true
        return cleanId.isEmpty() && cleanType == "post_like" && (
            previewText.startsWith(COMMENT_LIKE_PREVIEW_PREFIX) || previewText.trim() == "♥"
        )
    }

    fun stripCommentLikePrefix(previewText: String): String {
        val trimmed = previewText.trimStart()
        return when {
            trimmed.startsWith(COMMENT_LIKE_PREVIEW_PREFIX) -> trimmed.removePrefix(COMMENT_LIKE_PREVIEW_PREFIX).trim()
            trimmed.startsWith("♥") -> trimmed.removePrefix("♥").trim()
            else -> trimmed.trim()
        }
    }

    fun localizeNotificationSnippet(snippet: String, isTurkish: Boolean): String = when (snippet.trim()) {
        "[Fotoğraf]", "[Photo]" -> if (isTurkish) "[Fotoğraf]" else "[Photo]"
        else -> snippet.trim()
    }

    fun formatCompactLikeCount(count: Int, isTurkish: Boolean): String {
        if (count <= 0) return ""
        if (count < 1_000) return count.toString()
        val sep = if (isTurkish) "," else "."
        if (count < 1_000_000) {
            val suffix = if (isTurkish) "B" else "K"
            val tenths = count / 100
            val whole = tenths / 10
            val frac = tenths % 10
            return if (count < 100_000 && frac != 0) "$whole$sep$frac$suffix" else "$whole$suffix"
        }
        val tenths = count / 100_000
        val whole = tenths / 10
        val frac = tenths % 10
        return if (count < 100_000_000 && frac != 0) "${whole}${sep}${frac}M" else "${whole}M"
    }

    fun buildCommentLikeDocId(uid: String, commentId: String): String = "${uid.trim()}_${commentId.trim()}"

    private fun fnv1a32(input: String, seed: Int): Int {
        var h = seed
        for (i in input.indices) {
            h = (h xor input[i].code) * 16777619
        }
        return h
    }

    /**
     * Deterministic notification ID for comment likes (`cl_<24 hex>`, 27 chars, safe Firestore ID),
     * bit-for-bit identical between Android and Web so repeat like/unlike cycles never spam duplicates.
     */
    fun buildCommentLikeNotifId(fromUid: String, commentId: String): String {
        val key = "${fromUid.trim()}|${commentId.trim()}"
        val h1 = fnv1a32(key, 0x811c9dc5.toInt())
        val h2 = fnv1a32(key, 0x9e3779b9.toInt())
        val h3 = fnv1a32(key, 0x517cc1b7.toInt())
        return String.format(Locale.ROOT, "cl_%08x%08x%08x", h1, h2, h3)
    }

    fun shouldSendCommentLikeNotification(
        actorUid: String,
        commentAuthorUid: String,
        alreadySentKeys: Set<String>,
        commentId: String
    ): Boolean {
        val cleanActor = actorUid.trim()
        val cleanAuthor = commentAuthorUid.trim()
        val cleanCommentId = commentId.trim()
        if (cleanActor.isEmpty() || cleanAuthor.isEmpty() || cleanCommentId.isEmpty()) return false
        if (cleanActor == cleanAuthor) return false
        return "${cleanActor}_$cleanCommentId" !in alreadySentKeys
    }

    fun applyOptimisticCommentLike(current: CommentLikeState): CommentLikeState {
        val nextLiked = !current.likedByMe
        val nextCount = (current.count + if (nextLiked) 1 else -1).coerceAtLeast(0)
        return CommentLikeState(count = nextCount, likedByMe = nextLiked)
    }

    fun aggregateCommentLikes(
        records: List<Pair<String, String>>,
        myUid: String
    ): Map<String, CommentLikeState> {
        if (records.isEmpty()) return emptyMap()
        val uidsByComment = LinkedHashMap<String, LinkedHashSet<String>>()
        for ((cidRaw, uidRaw) in records) {
            val cid = cidRaw.trim()
            val uid = uidRaw.trim()
            if (cid.isEmpty() || uid.isEmpty()) continue
            uidsByComment.getOrPut(cid) { LinkedHashSet() }.add(uid)
        }
        val cleanMe = myUid.trim()
        return uidsByComment.mapValues { (_, uids) ->
            CommentLikeState(
                count = uids.size,
                likedByMe = cleanMe.isNotEmpty() && cleanMe in uids
            )
        }
    }

    /**
     * Pure testable optimistic comment-like coordinator with per-comment in-flight lock
     * and clean rollback on persistence failure.
     */
    suspend fun executeOptimisticCommentLikeToggle(
        commentId: String,
        states: MutableMap<String, CommentLikeState>,
        inFlight: MutableSet<String>,
        persistToggle: suspend (desiredLiked: Boolean) -> Result<Boolean>
    ): Result<CommentLikeState>? {
        if (commentId.isBlank() || !inFlight.add(commentId)) return null
        val prev = states[commentId] ?: CommentLikeState()
        val optimistic = applyOptimisticCommentLike(prev)
        states[commentId] = optimistic
        return try {
            val res = persistToggle(optimistic.likedByMe)
            if (res.isSuccess) {
                Result.success(optimistic)
            } else {
                states[commentId] = prev
                Result.failure(res.exceptionOrNull() ?: IllegalStateException("Beğeni güncellenemedi"))
            }
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            states[commentId] = prev
            Result.failure(err)
        } finally {
            inFlight.remove(commentId)
        }
    }

    suspend fun fetchPostCommentLikes(
        context: Context,
        postId: String
    ): Result<Map<String, CommentLikeState>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!POST_ID_REGEX.matches(postId)) return@runCatching emptyMap()
            val gen = commentLikeSessionGen.get()
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: throw IllegalStateException("Bağlantı kurulamadı")
            val (myUid, token) = creds
            val docs = queryBySingleField(token, "comment_likes", "postId", postId, strict = true, limit = 500)
            val records = docs.mapNotNull { doc ->
                val f = doc.optJSONObject("fields") ?: return@mapNotNull null
                val cid = fsString(f, "commentId")
                val uid = fsString(f, "uid")
                if (cid.isBlank() || uid.isBlank()) null else cid to uid
            }
            val aggregated = aggregateCommentLikes(records, myUid)
            if (gen == commentLikeSessionGen.get()) {
                cachePostCommentLikes(postId, aggregated)
            }
            aggregated
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    suspend fun setCommentLike(
        context: Context,
        myProfile: LocalProfileConfig,
        post: SocialPostData,
        comment: PostCommentData,
        desiredLiked: Boolean
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        if (!POST_ID_REGEX.matches(post.postId) || !COMMENT_ID_REGEX.matches(comment.commentId)) {
            return@withContext Result.failure(SecurityException("Geçersiz yorum kimliği"))
        }
        runCatching {
            SafetyAndModerationService.assertNotBannedOrMuted(context, action = "like")
            SafetyAndModerationService.checkFollowOrLikeDebounce("like", "comment_${comment.commentId}")
        }.onFailure { return@withContext Result.failure(it) }
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
        val (myUid, token) = creds
        val effMe = myProfile.takeIf { SocialProfileService.isValidUsername(it.username) }
            ?: SocialProfileService.loadLocalProfile(context)
        if (!SocialProfileService.isValidUsername(effMe.username)) {
            return@withContext Result.failure(
                IllegalStateException("USERNAME_REQUIRED:Yorum beğenmek için önce bir kullanıcı adı oluşturmalısın")
            )
        }
        val likeId = buildCommentLikeDocId(myUid, comment.commentId)
        if (!desiredLiked) {
            val (dCode, dBody) = execFs("DELETE", "$FS_BASE/comment_likes/${enc(likeId)}", token, null)
            return@withContext if (dCode in 200..299 || dCode == 404) {
                Result.success(false)
            } else {
                Result.failure(IllegalStateException(SocialProfileService.formatFsError(dCode, dBody, "Beğeni kaldırılamadı")))
            }
        }
        val fields = JSONObject()
            .put("uid", strVal(myUid))
            .put("postId", strVal(post.postId))
            .put("commentId", strVal(comment.commentId))
            .put("createdAtMs", intVal(safeNowMs()))
        val (pCode, pBody) = execFs(
            "PATCH",
            "$FS_BASE/comment_likes/${enc(likeId)}",
            token,
            JSONObject().put("fields", fields).toString()
        )
        if (pCode !in 200..299) {
            return@withContext Result.failure(
                IllegalStateException(SocialProfileService.formatFsError(pCode, pBody, "Yorum beğenilemedi"))
            )
        }
        AnalyticsService.trackFeature("comment_like", if (comment.parentCommentId.isNotBlank()) "reply" else "comment")
        if (shouldSendCommentLikeNotification(myUid, comment.authorUid, sentCommentLikeNotifs, comment.commentId)) {
            val snippet = formatReplyPreviewSnippet(comment, isTurkish = true)
            val preview = "$COMMENT_LIKE_PREVIEW_PREFIX$snippet".take(160)
            val notifCode = sendNotificationBestEffort(
                context = context,
                targetUid = comment.authorUid,
                type = "post_like",
                myProfile = effMe,
                postId = post.postId,
                postOwnerUid = post.ownerUid,
                previewText = preview,
                notifIdOverride = buildCommentLikeNotifId(myUid, comment.commentId),
                createOnly = true
            )
            if (notifCode in 200..299 || notifCode == 409 || notifCode == 412) {
                sentCommentLikeNotifs.add("${myUid}_${comment.commentId}")
            }
        }
        Result.success(true)
    }

    fun formatReplyPreviewSnippet(comment: PostCommentData, isTurkish: Boolean): String {
        val isReply = comment.parentCommentId.isNotBlank() || parseParentCommentIdFromId(comment.commentId).isNotBlank()
        val (_, body) = extractLeadingReplyMention(comment.text, isReply)
        val clean = body.replace(Regex("\\s+"), " ").trim()
        if (clean.isNotEmpty()) return clean.take(80)
        return when (comment.mediaType) {
            "gif" -> "[GIF]"
            "image" -> if (isTurkish) "[Fotoğraf]" else "[Photo]"
            else -> ""
        }
    }

    suspend fun fetchPostCommentCount(context: Context, post: SocialPostData): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                    ?: throw IllegalStateException("Bağlantı kurulamadı")
                val (myUid, token) = creds
                val blockedUids = SocialProfileService.fetchAllBlockedUidsSync(token, myUid)
                val baseCol = postCollectionPath(post.ownerUid, post.isPrivatePost)
                val docs = listCollectionPath(token, "$baseCol/${enc(post.postId)}/comments", strict = true)
                val cnt = docs.mapNotNull(::parseCommentDoc).count { it.authorUid !in blockedUids }
                cachePostCommentCount(post.postId, cnt)
                cnt
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    Result.failure(err)
                }
            )
        }

    suspend fun fetchComments(context: Context, post: SocialPostData): Result<List<PostCommentData>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                    ?: throw IllegalStateException("Bağlantı kurulamadı")
                val (myUid, token) = creds
                val blockedUids = SocialProfileService.fetchAllBlockedUidsSync(token, myUid, strict = true)
                val baseCol = postCollectionPath(post.ownerUid, post.isPrivatePost)
                val docs = listCollectionPath(token, "$baseCol/${enc(post.postId)}/comments", strict = true)
                docs.mapNotNull(::parseCommentDoc)
                    .filter { it.authorUid !in blockedUids && !SafetyAndModerationService.isContentHiddenByReport(context, "comment", it.commentId) }
                    .sortedBy { it.createdAtMs }
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    Result.failure(err)
                }
            )
        }

    suspend fun addComment(
        context: Context,
        myProfile: LocalProfileConfig,
        post: SocialPostData,
        text: String,
        mediaType: String, // "none" | "image" | "gif"
        mediaBase64: String,
        mediaUrl: String,
        replyToCommentId: String = "",
        replyToAuthorUid: String = "",
        replyToUsername: String = "",
        lang: AppLanguage = AppLanguage.TR,
        onStatus: ((String) -> Unit)? = null
    ): Result<PostCommentData> = withContext(Dispatchers.IO) {
        runCatching {
            SafetyAndModerationService.assertNotBannedOrMuted(context, action = "comment")
            ContentModerationEngine.assertTextAllowed(text.trim().take(500), field = "comment")
            SafetyAndModerationService.checkCommentRateLimit(context, post.postId, text)
        }.onFailure { return@withContext Result.failure(it) }
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
        val (myUid, token) = creds
        val (cleanUser, cleanDisplay, cleanAvatar) = cleanOwnerMeta(context, myProfile)
        if (!SocialProfileService.isValidUsername(cleanUser)) {
            return@withContext Result.failure(IllegalStateException("USERNAME_REQUIRED:Yorum yapmak için önce bir kullanıcı adı oluşturmalısın"))
        }
        val rawText = text.trim()
        val validMediaType = if (mediaType in setOf("none", "image", "gif")) mediaType else "none"
        val cleanB64 = when (validMediaType) {
            "image" -> compressImageDataUrl(mediaBase64, maxBytesChars = 240_000, maxSide = 720).orEmpty()
            "gif" -> if (AnimatedGifGenerator.isSafeGifDataUrl(mediaBase64, 255_000)) mediaBase64 else ""
            else -> ""
        }
        val cleanUrl = if (validMediaType == "gif" && cleanB64.isBlank() && AnimatedGifGenerator.isSafeExternalGifUrl(mediaUrl)) {
            mediaUrl.trim().take(600)
        } else ""

        if (rawText.isEmpty() && cleanB64.isEmpty() && cleanUrl.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Yorum yazısı, fotoğraf veya GIF seçmelisin"))
        }

        val finalType = when {
            validMediaType == "gif" && (cleanB64.isNotEmpty() || cleanUrl.isNotEmpty()) -> "gif"
            validMediaType == "image" && cleanB64.isNotEmpty() -> "image"
            else -> "none"
        }

        if ((finalType == "image" || finalType == "gif") && cleanB64.isNotEmpty()) {
            runCatching {
                MediaModerationClient.moderateImagesForCloudUpload(
                    images = listOf(cleanB64),
                    contextTag = "comment",
                    text = rawText,
                    idToken = token,
                    uid = myUid,
                    lang = lang,
                    skipSessionCache = true,
                    onStatus = onStatus
                )
            }.onFailure { return@withContext Result.failure(it) }
        }

        val cleanTargetCommentId = replyToCommentId.trim()
        val rootParentId = if (cleanTargetCommentId.isNotBlank()) {
            parseParentCommentIdFromId(cleanTargetCommentId).ifBlank { cleanTargetCommentId }
        } else ""
        val commentId = if (rootParentId.isNotBlank()) buildReplyCommentId(rootParentId) else randomId("c_")
        val effectiveParentId = parseParentCommentIdFromId(commentId)
        val cleanText = if (effectiveParentId.isNotBlank()) {
            composeReplyStoredText(rawText, replyToUsername)
        } else {
            rawText.take(500)
        }

        val nowMs = safeNowMs()
        val fields = JSONObject()
            .put("commentId", strVal(commentId))
            .put("postId", strVal(post.postId))
            .put("authorUid", strVal(myUid))
            .put("authorUsername", strVal(cleanUser))
            .put("authorDisplayName", strVal(cleanDisplay))
            .put("authorAvatar", strVal(cleanAvatar))
            .put("text", strVal(cleanText))
            .put("mediaType", strVal(finalType))
            .put("mediaBase64", strVal(cleanB64))
            .put("mediaUrl", strVal(cleanUrl))
            .put("createdAtMs", intVal(nowMs))

        val baseCol = postCollectionPath(post.ownerUid, post.isPrivatePost)
        val (code, body) = execFs(
            "PATCH",
            "$FS_BASE/$baseCol/${enc(post.postId)}/comments/${enc(commentId)}",
            token,
            JSONObject().put("fields", fields).toString()
        )
        if (code !in 200..299) {
            return@withContext Result.failure(IllegalStateException(SocialProfileService.formatFsError(code, body, "Yorum gönderilemedi")))
        }

        runCatching { SafetyAndModerationService.recordCommentCreated(context, post.postId, cleanText) }
        AnalyticsService.trackFeature("post_comment", if (effectiveParentId.isNotBlank()) "reply_$finalType" else finalType)
        val mediaFallback = if (finalType == "gif") "[GIF gönderdi]" else "[Fotoğraf gönderdi]"
        val cleanReplyTargetUid = replyToAuthorUid.trim()
        var notifiedReplyAuthor = false
        if (
            effectiveParentId.isNotBlank() &&
            cleanReplyTargetUid.matches(Regex("^[A-Za-z0-9_-]{1,128}$")) &&
            cleanReplyTargetUid != myUid
        ) {
            val replyPreview = rawText.ifBlank { mediaFallback }
            sendNotificationBestEffort(
                context = context,
                targetUid = cleanReplyTargetUid,
                type = "post_comment",
                myProfile = myProfile,
                postId = post.postId,
                postOwnerUid = post.ownerUid,
                previewText = "$COMMENT_REPLY_PREVIEW_PREFIX$replyPreview".take(160)
            )
            notifiedReplyAuthor = true
        }
        if (post.ownerUid != myUid && (!notifiedReplyAuthor || post.ownerUid != cleanReplyTargetUid)) {
            val preview = cleanText.ifBlank { mediaFallback }
            sendNotificationBestEffort(
                context = context,
                targetUid = post.ownerUid,
                type = "post_comment",
                myProfile = myProfile,
                postId = post.postId,
                postOwnerUid = post.ownerUid,
                previewText = preview.take(160)
            )
        }

        Result.success(
            PostCommentData(
                commentId = commentId,
                postId = post.postId,
                authorUid = myUid,
                authorUsername = cleanUser,
                authorDisplayName = cleanDisplay,
                authorAvatar = cleanAvatar,
                text = cleanText,
                mediaType = finalType,
                mediaBase64 = cleanB64,
                mediaUrl = cleanUrl,
                createdAtMs = nowMs,
                parentCommentId = effectiveParentId
            )
        )
    }

    suspend fun deleteComment(context: Context, post: SocialPostData, commentId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (!POST_ID_REGEX.matches(post.postId) || !commentId.matches(Regex("^[A-Za-z0-9_-]{1,80}$"))) {
                return@withContext Result.failure(SecurityException("Geçersiz yorum kimliği"))
            }
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
            val (_, token) = creds
            val baseCol = postCollectionPath(post.ownerUid, post.isPrivatePost)
            val (code, _) = execFs("DELETE", "$FS_BASE/$baseCol/${enc(post.postId)}/comments/${enc(commentId)}", token, null)
            if (code in 200..299 || code == 404) {
                removeCachedCommentLike(post.postId, commentId)
                Result.success(Unit)
            } else Result.failure(IllegalStateException("Yorum silinemedi ($code)"))
        }

    fun buildValidatedCommentPin(
        pinId: String = "current",
        postId: String,
        commentId: String,
        pinnedByUid: String,
        durationKey: String,
        pinnedAtMs: Long,
        expiresAtMs: Long
    ): CommentPinData? {
        val cleanPinId = pinId.trim().ifBlank { "current" }
        val cleanPostId = postId.trim()
        val cleanCommentId = commentId.trim()
        val cleanUid = pinnedByUid.trim()
        val cleanDuration = durationKey.trim()
        val opt = PinDurationOption.fromKey(cleanDuration) ?: return null
        if (cleanPinId != "current") return null
        if (!POST_ID_REGEX.matches(cleanPostId) ||
            !COMMENT_ID_REGEX.matches(cleanCommentId) ||
            !UID_REGEX.matches(cleanUid)
        ) return null
        if (pinnedAtMs <= 0L) return null
        if (opt == PinDurationOption.PERMANENT) {
            if (expiresAtMs != 0L) return null
        } else {
            if (expiresAtMs <= pinnedAtMs) return null
        }
        return CommentPinData(
            pinId = "current",
            postId = cleanPostId,
            commentId = cleanCommentId,
            pinnedByUid = cleanUid,
            durationKey = opt.key,
            pinnedAtMs = pinnedAtMs,
            expiresAtMs = expiresAtMs
        )
    }

    fun commentPinToFieldMap(pin: CommentPinData): Map<String, Any> = linkedMapOf(
        "pinId" to pin.pinId,
        "postId" to pin.postId,
        "commentId" to pin.commentId,
        "pinnedByUid" to pin.pinnedByUid,
        "durationKey" to pin.durationKey,
        "pinnedAtMs" to pin.pinnedAtMs,
        "expiresAtMs" to pin.expiresAtMs
    )

    fun parseCommentPinFieldMap(
        docName: String = "",
        stringFields: Map<String, String>,
        longFields: Map<String, Long>,
        fallbackPostId: String = ""
    ): CommentPinData? {
        val idFromPath = docName.substringAfterLast('/', "")
        val pinId = stringFields["pinId"].orEmpty().trim().ifBlank { idFromPath }
        val postId = stringFields["postId"].orEmpty().trim().ifBlank { fallbackPostId.trim() }
        val commentId = stringFields["commentId"].orEmpty().trim()
        val pinnedByUid = stringFields["pinnedByUid"].orEmpty().trim()
        val durationKey = stringFields["durationKey"].orEmpty().trim()
        val pinnedAtMs = longFields["pinnedAtMs"] ?: 0L
        val expiresAtMs = longFields["expiresAtMs"] ?: -1L
        return buildValidatedCommentPin(
            pinId = pinId,
            postId = postId,
            commentId = commentId,
            pinnedByUid = pinnedByUid,
            durationKey = durationKey,
            pinnedAtMs = pinnedAtMs,
            expiresAtMs = expiresAtMs
        )
    }

    private fun commentPinToFields(pin: CommentPinData): JSONObject = JSONObject()
        .put("pinId", strVal(pin.pinId))
        .put("postId", strVal(pin.postId))
        .put("commentId", strVal(pin.commentId))
        .put("pinnedByUid", strVal(pin.pinnedByUid))
        .put("durationKey", strVal(pin.durationKey))
        .put("pinnedAtMs", intVal(pin.pinnedAtMs))
        .put("expiresAtMs", intVal(pin.expiresAtMs))

    private fun parseCommentPinDoc(doc: JSONObject, fallbackPostId: String = ""): CommentPinData? {
        val f = doc.optJSONObject("fields") ?: return null
        return parseCommentPinFieldMap(
            docName = doc.optString("name", ""),
            stringFields = mapOf(
                "pinId" to fsString(f, "pinId"),
                "postId" to fsString(f, "postId"),
                "commentId" to fsString(f, "commentId"),
                "pinnedByUid" to fsString(f, "pinnedByUid"),
                "durationKey" to fsString(f, "durationKey")
            ),
            longFields = mapOf(
                "pinnedAtMs" to fsLong(f, "pinnedAtMs"),
                "expiresAtMs" to if (f.optJSONObject("expiresAtMs")?.has("integerValue") == true) fsLong(f, "expiresAtMs") else -1L
            ),
            fallbackPostId = fallbackPostId
        )
    }

    suspend fun fetchCommentPin(context: Context, post: SocialPostData): Result<CommentPinData?> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!POST_ID_REGEX.matches(post.postId)) return@runCatching null
                val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                    ?: throw IllegalStateException("Bağlantı kurulamadı")
                val (_, token) = creds
                val baseCol = postCollectionPath(post.ownerUid, post.isPrivatePost)
                val (code, body) = execFs("GET", "$FS_BASE/$baseCol/${enc(post.postId)}/pins/current", token, null)
                if (code == 404) return@runCatching null
                if (code !in 200..299) {
                    throw IllegalStateException(SocialProfileService.formatFsError(code, body, "Sabitlenmiş yorum okunamadı"))
                }
                parseCommentPinDoc(JSONObject(body), post.postId)
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    Result.failure(err)
                }
            )
        }

    suspend fun pinComment(
        context: Context,
        post: SocialPostData,
        commentId: String,
        durationKey: String,
        nowMs: Long = safeNowMs()
    ): Result<CommentPinData> = withContext(Dispatchers.IO) {
        runCatching {
            if (!POST_ID_REGEX.matches(post.postId) || !COMMENT_ID_REGEX.matches(commentId)) {
                throw SecurityException("Geçersiz yorum kimliği")
            }
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: throw IllegalStateException("Bağlantı kurulamadı")
            val (myUid, token) = creds
            if (post.ownerUid != myUid) {
                throw SecurityException("Yalnızca gönderi sahibi yorum sabitleyebilir")
            }
            val cleanNow = nowMs.coerceAtLeast(MIN_VALID_EPOCH_MS)
            val expiresAtMs = PinDurationOption.computeExpiresAtMs(durationKey, cleanNow)
            val pin = buildValidatedCommentPin(
                pinId = "current",
                postId = post.postId,
                commentId = commentId,
                pinnedByUid = myUid,
                durationKey = durationKey,
                pinnedAtMs = cleanNow,
                expiresAtMs = expiresAtMs
            ) ?: throw IllegalArgumentException("Geçersiz sabitleme süresi")
            val baseCol = postCollectionPath(post.ownerUid, post.isPrivatePost)
            val (code, body) = execFs(
                "PATCH",
                "$FS_BASE/$baseCol/${enc(post.postId)}/pins/current",
                token,
                JSONObject().put("fields", commentPinToFields(pin)).toString()
            )
            if (code !in 200..299) {
                throw IllegalStateException(SocialProfileService.formatFsError(code, body, "Yorum sabitlenemedi"))
            }
            AnalyticsService.trackFeature("comment_pin", pin.durationKey)
            pin
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    suspend fun unpinComment(context: Context, post: SocialPostData): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!POST_ID_REGEX.matches(post.postId)) {
                    throw SecurityException("Geçersiz gönderi kimliği")
                }
                val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                    ?: throw IllegalStateException("Bağlantı kurulamadı")
                val (myUid, token) = creds
                if (post.ownerUid != myUid) {
                    throw SecurityException("Yalnızca gönderi sahibi sabitlemeyi kaldırabilir")
                }
                val baseCol = postCollectionPath(post.ownerUid, post.isPrivatePost)
                val (code, body) = execFs("DELETE", "$FS_BASE/$baseCol/${enc(post.postId)}/pins/current", token, null)
                if (code !in 200..299 && code != 404) {
                    throw IllegalStateException(SocialProfileService.formatFsError(code, body, "Sabitleme kaldırılamadı"))
                }
                Unit
            }.fold(
                onSuccess = { Result.success(Unit) },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    Result.failure(err)
                }
            )
        }

    suspend fun sendNotificationBestEffort(
        context: Context,
        targetUid: String,
        type: String,
        myProfile: LocalProfileConfig,
        postId: String = "",
        postOwnerUid: String = "",
        previewText: String = "",
        notifIdOverride: String = "",
        createOnly: Boolean = false
    ): Int = withContext(Dispatchers.IO) {
        if (!targetUid.matches(Regex("^[A-Za-z0-9_-]{1,128}$"))) return@withContext 0
        val creds = AnalyticsService.getOrCreateAuthCredentials(context) ?: return@withContext 0
        val (myUid, token) = creds
        if (targetUid == myUid) return@withContext 0
        val (cleanUser, cleanDisplay, cleanAvatar) = cleanOwnerMeta(context, myProfile)
        val notifId = notifIdOverride.trim()
            .takeIf { it.matches(Regex("^[A-Za-z0-9_-]{8,64}$")) }
            ?: if (type == "follow_request") "fr_${myUid}" else randomId("n_")
        val nowMs = safeNowMs()
        val fields = JSONObject()
            .put("notifId", strVal(notifId))
            .put("targetUid", strVal(targetUid))
            .put("type", strVal(type))
            .put("fromUid", strVal(myUid))
            .put("fromUsername", strVal(cleanUser))
            .put("fromDisplayName", strVal(cleanDisplay))
            .put("fromAvatar", strVal(cleanAvatar))
            .put("postId", strVal(postId.take(48)))
            .put("postOwnerUid", strVal(postOwnerUid.take(128)))
            .put("previewText", strVal(previewText.take(160)))
            .put("read", boolVal(false))
            .put("createdAtMs", intVal(nowMs))
        val qs = if (createOnly) "?currentDocument.exists=false" else ""
        val (code, _) = execFs(
            "PATCH",
            "$FS_BASE/notifications/${enc(targetUid)}/items/${enc(notifId)}$qs",
            token,
            JSONObject().put("fields", fields).toString()
        )
        code
    }

    fun notificationPage(uid: String, token: String, lastSeen: Long, lastName: String): List<Pair<String, SocialNotificationData>> {
        val lastId = lastName.substringAfterLast('/')
        val docs = listCollectionPath(token, "notifications/${enc(uid)}/items", strict = true)
        return docs.mapNotNull { doc ->
            val parsed = parseNotificationDoc(doc) ?: return@mapNotNull null
            val docName = doc.optString("name", "").ifBlank { "notifications/$uid/items/${parsed.notifId}" }
            docName to parsed
        }
            .filter { (_, n) ->
                !n.read && (n.createdAtMs > lastSeen || (n.createdAtMs == lastSeen && n.notifId > lastId))
            }
            .sortedWith(compareBy<Pair<String, SocialNotificationData>> { it.second.createdAtMs }.thenBy { it.second.notifId })
            .take(32)
    }

    sealed class NotificationAction {
        data class OpenProfile(val uid: String) : NotificationAction()
        data class OpenPost(val postId: String, val ownerUid: String, val actorUid: String) : NotificationAction()
        data class OpenDm(val partnerUid: String) : NotificationAction()
        data object None : NotificationAction()
    }

    fun resolveNotificationAction(notif: SocialNotificationData): NotificationAction {
        val fromUid = notif.fromUid.trim()
        val type = notif.type.trim()
        if (type == "dm_message" || type == "dm_request" || type == "dm_post_reply" ||
            type == "borrow_request" || type == "borrow_accepted" || type == "borrow_declined"
        ) {
            if (fromUid.isNotEmpty()) return NotificationAction.OpenDm(fromUid)
        }
        if ((type == "post_like" || type == "post_comment" || type == "comment_like" || notif.postId.isNotBlank()) && notif.postId.isNotBlank()) {
            return NotificationAction.OpenPost(
                postId = notif.postId.trim(),
                ownerUid = notif.postOwnerUid.ifBlank { notif.targetUid }.trim(),
                actorUid = fromUid
            )
        }
        if (fromUid.isNotEmpty()) {
            return NotificationAction.OpenProfile(fromUid)
        }
        return NotificationAction.None
    }

    fun hydrateNotificationsWithProfiles(
        notifications: List<SocialNotificationData>,
        profilesByUid: Map<String, PublicProfileHeader>
    ): List<SocialNotificationData> {
        if (notifications.isEmpty() || profilesByUid.isEmpty()) return notifications
        return notifications.map { n ->
            val live = profilesByUid[n.fromUid] ?: return@map n
            n.copy(
                fromUsername = live.username.ifBlank { n.fromUsername },
                fromDisplayName = live.displayName.ifBlank { live.username.ifBlank { n.fromDisplayName } },
                fromAvatar = live.avatarBase64.ifBlank { n.fromAvatar }
            )
        }
    }

    suspend fun fetchMyNotifications(context: Context): Result<List<SocialNotificationData>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                    ?: throw IllegalStateException("Bağlantı kurulamadı")
                val (myUid, token) = creds
                val docs = listCollectionPath(token, "notifications/${enc(myUid)}/items", strict = true)
                val parsed = docs.mapNotNull(::parseNotificationDoc).sortedByDescending { it.createdAtMs }
                val uniqueUids = parsed.map { it.fromUid }.filter { it.isNotBlank() }.distinct().take(40)
                if (uniqueUids.isEmpty()) return@runCatching parsed
                val liveByUid = LinkedHashMap<String, PublicProfileHeader>()
                coroutineScope {
                    uniqueUids.chunked(6).forEach { batch ->
                        val fetched = batch.map { uid ->
                            async {
                                uid to runCatching {
                                    SocialProfileService.fetchPublicProfileHeaderCached(token, uid)
                                }.getOrNull()
                            }
                        }.awaitAll()
                        fetched.forEach { (uid, header) ->
                            if (header != null) liveByUid[uid] = header
                        }
                    }
                }
                hydrateNotificationsWithProfiles(parsed, liveByUid)
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    Result.failure(err)
                }
            )
        }

    suspend fun markNotificationRead(context: Context, notif: SocialNotificationData) =
        withContext(Dispatchers.IO) {
            if (notif.read) return@withContext
            val creds = AnalyticsService.getOrCreateAuthCredentials(context) ?: return@withContext
            val (myUid, token) = creds
            if (notif.targetUid != myUid) return@withContext
            val fields = JSONObject().put("read", boolVal(true))
            execFs(
                "PATCH",
                "$FS_BASE/notifications/${enc(myUid)}/items/${enc(notif.notifId)}?updateMask.fieldPaths=read",
                token,
                JSONObject().put("fields", fields).toString()
            )
        }

    suspend fun markAllNotificationsRead(context: Context, list: List<SocialNotificationData>) =
        withContext(Dispatchers.IO) {
            list.filter { !it.read }.take(30).forEach { markNotificationRead(context, it) }
        }

    private fun buildPostFields(
        postId: String,
        ownerUid: String,
        ownerUsername: String,
        ownerDisplayName: String,
        ownerAvatar: String,
        postKind: String,
        caption: String,
        mediaType: String,
        photos: List<String>,
        posterBase64: String,
        chunkCount: Int,
        videoMime: String,
        videoDurationSec: Int,
        attachedItemName: String,
        attachedCategory: String,
        attachedPriceText: String,
        attachedProductUrl: String,
        createdAtMs: Long,
        editedAtMs: Long
    ): JSONObject = JSONObject()
        .put("postId", strVal(postId))
        .put("ownerUid", strVal(ownerUid))
        .put("ownerUsername", strVal(ownerUsername))
        .put("ownerDisplayName", strVal(ownerDisplayName))
        .put("ownerAvatar", strVal(ownerAvatar))
        .put("postKind", strVal(postKind))
        .put("caption", strVal(caption))
        .put("mediaType", strVal(mediaType))
        .put("photos", strArrVal(photos.take(4)))
        .put("posterBase64", strVal(posterBase64))
        .put("chunkCount", intVal(chunkCount.toLong()))
        .put("videoMime", strVal(videoMime))
        .put("videoDurationSec", intVal(videoDurationSec.toLong()))
        .put("attachedItemName", strVal(attachedItemName))
        .put("attachedCategory", strVal(attachedCategory))
        .put("attachedPriceText", strVal(attachedPriceText))
        .put("attachedProductUrl", strVal(attachedProductUrl))
        .put("createdAtMs", intVal(createdAtMs))
        .put("editedAtMs", intVal(editedAtMs))

    private fun parsePostDoc(doc: JSONObject, isPrivatePost: Boolean): SocialPostData? {
        val f = doc.optJSONObject("fields") ?: return null
        val postId = fsString(f, "postId").ifBlank { doc.optString("name", "").substringAfterLast('/') }
        val ownerUid = fsString(f, "ownerUid")
        if (postId.isBlank() || ownerUid.isBlank()) return null
        return SocialPostData(
            postId = postId,
            ownerUid = ownerUid,
            ownerUsername = fsString(f, "ownerUsername"),
            ownerDisplayName = fsString(f, "ownerDisplayName"),
            ownerAvatar = fsString(f, "ownerAvatar"),
            postKind = fsString(f, "postKind").ifBlank { "outfit" },
            caption = fsString(f, "caption"),
            mediaType = fsString(f, "mediaType").ifBlank { "text" },
            photos = fsStringList(f, "photos"),
            posterBase64 = fsString(f, "posterBase64"),
            chunkCount = fsLong(f, "chunkCount").toInt(),
            videoMime = fsString(f, "videoMime"),
            videoDurationSec = fsLong(f, "videoDurationSec").toInt(),
            attachedItemName = fsString(f, "attachedItemName"),
            attachedCategory = fsString(f, "attachedCategory"),
            attachedPriceText = fsString(f, "attachedPriceText"),
            attachedProductUrl = fsString(f, "attachedProductUrl"),
            createdAtMs = fsLong(f, "createdAtMs"),
            editedAtMs = fsLong(f, "editedAtMs"),
            isPrivatePost = isPrivatePost,
            commentCount = fsLong(f, "commentCount").toInt().coerceAtLeast(0)
        )
    }

    private fun parseCommentDoc(doc: JSONObject): PostCommentData? {
        val f = doc.optJSONObject("fields") ?: return null
        val cid = fsString(f, "commentId").ifBlank { doc.optString("name", "").substringAfterLast('/') }
        val pid = fsString(f, "postId")
        val auid = fsString(f, "authorUid")
        if (cid.isBlank() || pid.isBlank() || auid.isBlank()) return null
        val explicitParent = fsString(f, "parentCommentId").trim()
        return PostCommentData(
            commentId = cid,
            postId = pid,
            authorUid = auid,
            authorUsername = fsString(f, "authorUsername"),
            authorDisplayName = fsString(f, "authorDisplayName"),
            authorAvatar = fsString(f, "authorAvatar"),
            text = fsString(f, "text"),
            mediaType = fsString(f, "mediaType").ifBlank { "none" },
            mediaBase64 = fsString(f, "mediaBase64"),
            mediaUrl = fsString(f, "mediaUrl"),
            createdAtMs = fsLong(f, "createdAtMs"),
            parentCommentId = explicitParent.ifBlank { parseParentCommentIdFromId(cid) }
        )
    }

    private fun parseNotificationDoc(doc: JSONObject): SocialNotificationData? {
        val f = doc.optJSONObject("fields") ?: return null
        val nid = fsString(f, "notifId").ifBlank { doc.optString("name", "").substringAfterLast('/') }
        val targetUid = fsString(f, "targetUid")
        val fromUid = fsString(f, "fromUid")
        if (nid.isBlank() || targetUid.isBlank() || fromUid.isBlank()) return null
        return SocialNotificationData(
            notifId = nid,
            targetUid = targetUid,
            type = fsString(f, "type"),
            fromUid = fromUid,
            fromUsername = fsString(f, "fromUsername"),
            fromDisplayName = fsString(f, "fromDisplayName"),
            fromAvatar = fsString(f, "fromAvatar"),
            postId = fsString(f, "postId"),
            postOwnerUid = fsString(f, "postOwnerUid"),
            previewText = fsString(f, "previewText"),
            read = fsBool(f, "read", false),
            createdAtMs = fsLong(f, "createdAtMs")
        )
    }

    internal fun compressImageDataUrl(dataUrl: String, maxBytesChars: Int, maxSide: Int): String? {
        if (!dataUrl.startsWith("data:image/")) return null
        if (dataUrl.startsWith("data:image/gif;")) {
            return if (AnimatedGifGenerator.isSafeGifDataUrl(dataUrl, maxBytesChars)) dataUrl else null
        }
        val comma = dataUrl.indexOf(',')
        if (comma <= 0) return null
        val bytes = runCatching { Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT) }.getOrNull() ?: return null
        if (!SafetyAndModerationService.hasStrictSocialImageMagicBytes(bytes, allowGif = false)) return null
        val sourceBmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        var scaledBmp: Bitmap? = null
        var lastW = -1
        var lastH = -1
        return try {
            encodeWithSmartQualityBudget(
                initialWidth = sourceBmp.width,
                initialHeight = sourceBmp.height,
                maxSide = maxSide,
                maxChars = maxBytesChars,
                minSide = 320
            ) { w, h, q ->
                if (scaledBmp == null || lastW != w || lastH != h) {
                    if (scaledBmp != null && scaledBmp !== sourceBmp && !scaledBmp!!.isRecycled) {
                        scaledBmp!!.recycle()
                    }
                    scaledBmp = if (w == sourceBmp.width && h == sourceBmp.height) {
                        sourceBmp
                    } else {
                        Bitmap.createScaledBitmap(sourceBmp, w, h, true)
                    }
                    lastW = w
                    lastH = h
                }
                val active = scaledBmp ?: sourceBmp
                val baos = ByteArrayOutputStream()
                active.compress(Bitmap.CompressFormat.JPEG, q, baos)
                "data:image/jpeg;base64,${Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)}"
            }
        } finally {
            if (scaledBmp != null && scaledBmp !== sourceBmp && !scaledBmp!!.isRecycled) {
                scaledBmp!!.recycle()
            }
            if (!sourceBmp.isRecycled) sourceBmp.recycle()
        }
    }

    private fun extractVideoPosterAndDuration(videoFile: File): Pair<String, Int> {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(videoFile.absolutePath)
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val durSec = ((durMs + 500L) / 1000L).toInt().coerceIn(0, 60)
            val frame = mmr.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            val poster = if (frame != null) {
                val maxSide = 640
                val longest = maxOf(frame.width, frame.height).coerceAtLeast(1)
                val scaled = if (longest > maxSide) {
                    val sc = maxSide.toFloat() / longest
                    Bitmap.createScaledBitmap(frame, (frame.width * sc).toInt().coerceAtLeast(64), (frame.height * sc).toInt().coerceAtLeast(64), true).also {
                        if (it !== frame && !frame.isRecycled) frame.recycle()
                    }
                } else frame
                val baos = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 72, baos)
                if (!scaled.isRecycled) scaled.recycle()
                "data:image/jpeg;base64,${Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)}".take(150_000)
            } else ""
            poster to durSec
        } catch (_: Throwable) {
            "" to 0
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun listCollectionPath(token: String, path: String, strict: Boolean = false): List<JSONObject> {
        val (code, body) = execFs("GET", "$FS_BASE/$path?pageSize=120", token, null)
        if (strict) requireSocialRead(code)
        if (code !in 200..299) return emptyList()
        val arr = runCatching { JSONObject(body).optJSONArray("documents") }.getOrNull() ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(it) }
        }
    }

    private fun queryBySingleField(
        token: String,
        collection: String,
        field: String,
        value: String,
        strict: Boolean = false,
        limit: Int? = null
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
        if (limit != null && limit > 0) sq.put("limit", limit)
        val payload = JSONObject().put("structuredQuery", sq)
        val (code, body) = execFs("POST", "$FS_BASE:runQuery", token, payload.toString())
        val arr = socialQueryRows(code, body, strict)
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
    private fun boolVal(v: Boolean) = JSONObject().put("booleanValue", v)
    private fun strArrVal(list: List<String>): JSONObject {
        val arr = JSONArray()
        list.forEach { arr.put(strVal(it)) }
        return JSONObject().put("arrayValue", JSONObject().put("values", arr))
    }

    private fun fsString(fields: JSONObject?, key: String): String =
        fields?.optJSONObject(key)?.optString("stringValue", "").orEmpty()

    private fun fsLong(fields: JSONObject?, key: String): Long =
        fields?.optJSONObject(key)?.optString("integerValue", "")?.toLongOrNull() ?: 0L

    private fun fsBool(fields: JSONObject?, key: String, default: Boolean = false): Boolean {
        val obj = fields?.optJSONObject(key) ?: return default
        return if (obj.has("booleanValue")) obj.optBoolean("booleanValue", default) else default
    }

    private fun fsStringList(fields: JSONObject?, key: String): List<String> {
        val values = fields?.optJSONObject(key)?.optJSONObject("arrayValue")?.optJSONArray("values") ?: return emptyList()
        return buildList {
            for (i in 0 until values.length()) {
                values.optJSONObject(i)?.optString("stringValue", "")?.let { add(it) }
            }
        }
    }
}
