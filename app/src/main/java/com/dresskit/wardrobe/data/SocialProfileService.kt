package com.dresskit.wardrobe.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.ClothingCategory
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.ClothingSubCategory
import com.dresskit.wardrobe.model.CustomShowcaseItem
import com.dresskit.wardrobe.model.DeepLinkTarget
import com.dresskit.wardrobe.model.FollowRelation
import com.dresskit.wardrobe.model.GarmentColor
import com.dresskit.wardrobe.model.LoadedProfileBundle
import com.dresskit.wardrobe.model.LocalProfileConfig
import com.dresskit.wardrobe.model.Outfit
import com.dresskit.wardrobe.model.ProfileContentData
import com.dresskit.wardrobe.model.PublicProfileHeader
import com.dresskit.wardrobe.model.Season
import com.dresskit.wardrobe.model.SharedGarmentData
import com.dresskit.wardrobe.model.SharedOutfitData
import com.dresskit.wardrobe.model.SharedOutfitPiece
import com.dresskit.wardrobe.model.ShowcaseItemData
import com.dresskit.wardrobe.model.StatsVisibilityConfig
import com.dresskit.wardrobe.model.StyleTag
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
import javax.net.ssl.HttpsURLConnection
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Cloud sync, profile visibility, follow workflow, garment & profile deep-link sharing,
 * and public user discovery over Firebase Auth + Cloud Firestore REST API.
 */
object SocialProfileService {

    private const val FIREBASE_PROJECT_ID = "dolabim-stats"
    private const val FS_BASE =
        "https://firestore.googleapis.com/v1/projects/$FIREBASE_PROJECT_ID/databases/(default)/documents"
    private const val PROFILE_FILE = "dolabim_profile_v1.json"
    private val ALLOWED_HOSTS = setOf("firestore.googleapis.com")
    private val USERNAME_REGEX = Regex("^[a-z0-9][a-z0-9_.]{1,22}[a-z0-9]$")
    private val SHARE_ID_REGEX = Regex("^[A-Za-z0-9_-]{8,48}$")
    private const val MIN_VALID_EPOCH_MS = 1700000000001L
    private const val MAX_VALID_EPOCH_MS = 4102444800000L

    private fun safeNowMs(): Long =
        System.currentTimeMillis().coerceIn(MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS - 5000L)

    private val localLock = Any()

    fun normalizeUsername(raw: String): String =
        raw.trim()
            .removePrefix("@")
            .replace('ç', 'c').replace('Ç', 'c')
            .replace('ğ', 'g').replace('Ğ', 'g')
            .replace('ı', 'i').replace('İ', 'i').replace('I', 'i')
            .replace('ö', 'o').replace('Ö', 'o')
            .replace('ş', 's').replace('Ş', 's')
            .replace('ü', 'u').replace('Ü', 'u')
            .lowercase(Locale.ROOT)
            .replace("\u0307", "")
            .replace(Regex("\\s+"), "_")
            .replace(Regex("[^a-z0-9_.]"), "")

    fun isValidUsername(raw: String): Boolean {
        val norm = normalizeUsername(raw)
        if (!USERNAME_REGEX.matches(norm)) return false
        if (norm.contains("..")) return false
        return true
    }

    fun shouldShowProfileMessageButton(
        viewerUid: String,
        targetUid: String,
        isBlockedByMe: Boolean = false,
        hasBlockedMe: Boolean = false,
        viewerUsername: String = "",
        targetUsername: String = ""
    ): Boolean {
        val cleanTarget = targetUid.trim()
        val cleanViewer = viewerUid.trim()
        if (cleanTarget.isEmpty()) return false
        if (cleanViewer.isNotEmpty() && cleanViewer == cleanTarget) return false
        val normViewerUser = normalizeUsername(viewerUsername)
        val normTargetUser = normalizeUsername(targetUsername)
        if (normViewerUser.isNotEmpty() && normViewerUser == normTargetUser) return false
        if (isBlockedByMe || hasBlockedMe) return false
        return true
    }

    fun parseDeepLink(uriString: String?): DeepLinkTarget? {
        if (uriString.isNullOrBlank()) return null
        val trimmed = uriString.trim()
        val parsed = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase(Locale.ROOT).orEmpty()
        if (scheme == "dolabim") {
            val host = parsed.host?.lowercase(Locale.ROOT).orEmpty()
            val seg = parsed.path?.trim('/')?.substringBefore('/')?.trim().orEmpty()
            if (host == "item" && SHARE_ID_REGEX.matches(seg)) {
                return DeepLinkTarget.SharedItem(seg)
            }
            if (host == "outfit" && SHARE_ID_REGEX.matches(seg)) {
                return DeepLinkTarget.SharedOutfit(seg)
            }
            if (host == "post" && SHARE_ID_REGEX.matches(seg)) {
                return DeepLinkTarget.SocialPost(seg)
            }
            if ((host == "u" || host == "user" || host == "profile") && seg.isNotEmpty()) {
                return DeepLinkTarget.UserProfile(normalizeUsername(seg), isUid = false)
            }
            if (host == "uid" && seg.isNotEmpty()) {
                return DeepLinkTarget.UserProfile(seg, isUid = true)
            }
        }
        val query = parsed.rawQuery ?: return null
        val params = query.split('&').mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null
            else runCatching {
                java.net.URLDecoder.decode(part.substring(0, idx), "UTF-8") to
                    java.net.URLDecoder.decode(part.substring(idx + 1), "UTF-8")
            }.getOrNull()
        }.toMap()

        val postId = params["post"]?.trim().orEmpty()
        if (SHARE_ID_REGEX.matches(postId)) {
            val ownerParam = params["owner"]?.trim().orEmpty()
            return DeepLinkTarget.SocialPost(postId, ownerParam)
        }
        val itemId = params["item"]?.trim().orEmpty()
        if (SHARE_ID_REGEX.matches(itemId)) {
            return DeepLinkTarget.SharedItem(itemId)
        }
        val outfitId = params["outfit"]?.trim().orEmpty()
        if (SHARE_ID_REGEX.matches(outfitId)) {
            return DeepLinkTarget.SharedOutfit(outfitId)
        }
        val u = params["u"]?.trim().orEmpty()
        if (u.isNotEmpty()) {
            return DeepLinkTarget.UserProfile(normalizeUsername(u), isUid = false)
        }
        val uid = params["uid"]?.trim().orEmpty()
        if (uid.matches(Regex("^[A-Za-z0-9_-]{1,128}$"))) {
            return DeepLinkTarget.UserProfile(uid, isUid = true)
        }
        return null
    }

    fun computeFilteredWardrobeSummary(
        items: List<ClothingItem>,
        outfits: List<Outfit>,
        vis: StatsVisibilityConfig
    ): Map<String, Any> {
        val closet = items.filter { !it.isWishlist }
        val wishlist = items.filter { it.isWishlist }
        val out = LinkedHashMap<String, Any>()

        if (vis.showTotalItems) {
            out["totalItems"] = closet.size
            out["totalPhotos"] = closet.sumOf { it.photoFileNames.size }
        }
        if (vis.showFavoriteCount) {
            out["favoriteCount"] = items.count { it.isFavorite }
        }
        if (vis.showWishlistCount) {
            out["wishlistCount"] = wishlist.size
        }
        if (vis.showOutfitCount) {
            out["outfitCount"] = outfits.size
        }
        if (vis.showCategoryBreakdown) {
            val catSummary = ClothingCategory.entries
                .map { cat -> cat.name to closet.count { it.category == cat } }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .joinToString(",") { "${it.first}:${it.second}" }
            out["categoryCounts"] = catSummary
        }
        if (vis.showTopColors) {
            val topColors = GarmentColor.entries
                .map { col -> col.name to closet.count { it.colors.contains(col) } }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .take(6)
                .joinToString(",") { "${it.first}:${it.second}" }
            out["topColors"] = topColors
        }
        if (vis.showColorPalette) {
            val paletteStr = GarmentColor.entries
                .map { col -> col.name to closet.count { it.colors.contains(col) } }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .joinToString(",") { "${it.first}:${it.second}" }
            if (paletteStr.isNotEmpty()) {
                out["colorPalette"] = paletteStr
            }
        }
        if (vis.showTopSubCategories) {
            val topSubs = ClothingSubCategory.entries
                .map { sub -> sub.name to closet.count { it.subCategory == sub } }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .take(6)
                .joinToString(",") { "${it.first}:${it.second}" }
            out["topSubCategories"] = topSubs
        }
        if (vis.showEstimatedValue) {
            val wishlistVal = wishlist.sumOf { PriceTrackerService.parsePrice(it.priceText) ?: 0.0 }
            val closetVal = closet.sumOf { PriceTrackerService.parsePrice(it.priceText) ?: 0.0 }
            out["estimatedWishlistValue"] = wishlistVal.roundToInt()
            out["estimatedWardrobeValue"] = closetVal.roundToInt()
        }
        return out
    }

    fun loadLocalProfile(context: Context): LocalProfileConfig {
        synchronized(localLock) {
            val f = File(context.filesDir, PROFILE_FILE)
            if (!f.exists()) return LocalProfileConfig()
            return runCatching {
                LocalProfileConfig.fromJson(JSONObject(f.readText()))
            }.getOrDefault(LocalProfileConfig())
        }
    }

    fun saveLocalProfile(context: Context, profile: LocalProfileConfig) {
        synchronized(localLock) {
            val f = File(context.filesDir, PROFILE_FILE)
            val tmp = File(context.filesDir, "$PROFILE_FILE.tmp")
            runCatching {
                tmp.writeText(profile.toJson().toString())
                runCatching {
                    tmp.setReadable(false, false)
                    tmp.setReadable(true, true)
                    tmp.setWritable(false, false)
                    tmp.setWritable(true, true)
                }
                if (!tmp.renameTo(f)) {
                    tmp.copyTo(f, overwrite = true)
                    tmp.delete()
                }
            }
        }
    }

    const val AVATAR_FULL_SIZE = 512
    const val AVATAR_FULL_MAX_CHARS = 70_000
    const val AVATAR_THUMB_SIZE = 256
    const val AVATAR_THUMB_MAX_CHARS = 38_000

    fun encodeAvatarPair(bitmap: Bitmap): Pair<String, String> {
        val full = scaleSquareBitmap(bitmap, AVATAR_FULL_SIZE)
        val thumb = scaleSquareBitmap(full, AVATAR_THUMB_SIZE)
        val fullUrl = bitmapToJpegDataUrl(
            bmp = full,
            maxChars = AVATAR_FULL_MAX_CHARS,
            startQualities = intArrayOf(88, 82, 76, 70, 64, 56, 48),
            minSide = 256
        )
        val thumbUrl = bitmapToJpegDataUrl(
            bmp = thumb,
            maxChars = AVATAR_THUMB_MAX_CHARS,
            startQualities = intArrayOf(86, 80, 74, 68, 60, 52, 44),
            minSide = 128
        )
        if (full !== bitmap && !full.isRecycled) full.recycle()
        if (thumb !== full && !thumb.isRecycled) thumb.recycle()
        return fullUrl to thumbUrl
    }

    fun encodeAvatarThumbFromDataUrl(dataUrl: String): String {
        if (!dataUrl.startsWith("data:image/")) return ""
        val bmp = decodeDataUrlToBitmap(dataUrl) ?: return ""
        return try {
            val thumb = scaleSquareBitmap(bmp, AVATAR_THUMB_SIZE)
            try {
                bitmapToJpegDataUrl(
                    bmp = thumb,
                    maxChars = AVATAR_THUMB_MAX_CHARS,
                    startQualities = intArrayOf(86, 80, 74, 68, 60, 52, 44),
                    minSide = 128
                )
            } finally {
                if (thumb !== bmp && !thumb.isRecycled) thumb.recycle()
            }
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    suspend fun fetchFullAvatarForUid(context: Context, uid: String): String = withContext(Dispatchers.IO) {
        val cleanUid = uid.trim()
        if (cleanUid.isEmpty()) return@withContext ""
        val myUid = AnalyticsService.getCurrentUid(context)
        if (cleanUid == myUid) {
            val localFull = loadLocalProfile(context).avatarBase64
            if (localFull.startsWith("data:image/")) return@withContext localFull
        }
        val (_, token) = AnalyticsService.getOrCreateAuthCredentials(context) ?: return@withContext ""
        runCatching {
            fetchPublicProfileHeaderCached(token, cleanUid)?.avatarBase64.orEmpty()
        }.getOrDefault("")
    }

    fun encodeBitmapForCloudGarment(bitmap: Bitmap, maxSide: Int = 680, maxChars: Int = 210_000): String {
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val longest = max(w, h)
        val scaled = if (longest > maxSide) {
            val ratio = maxSide.toFloat() / longest.toFloat()
            Bitmap.createScaledBitmap(bitmap, (w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1), true)
        } else {
            bitmap
        }
        val out = bitmapToJpegDataUrl(scaled, maxChars = maxChars, startQuality = 78)
        if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
        return out
    }

    fun encodeGarmentPhotoForCloud(context: Context, fileName: String, maxChars: Int = 210_000): String? {
        val bmp = ImageStorage.decodePhotoBitmap(context, fileName) ?: return null
        return try {
            encodeBitmapForCloudGarment(bmp, maxSide = 680, maxChars = maxChars)
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    fun decodeDataUrlToBitmap(dataUrl: String): Bitmap? {
        if (!dataUrl.startsWith("data:image/")) return null
        val comma = dataUrl.indexOf(',')
        if (comma <= 0 || comma >= dataUrl.length - 4) return null
        return runCatching {
            val b64 = dataUrl.substring(comma + 1)
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    private fun scaleSquareBitmap(src: Bitmap, size: Int): Bitmap {
        val w = src.width.coerceAtLeast(1)
        val h = src.height.coerceAtLeast(1)
        val side = min(w, h)
        val x = ((w - side) / 2).coerceAtLeast(0)
        val y = ((h - side) / 2).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(src, x, y, side, side)
        val out = Bitmap.createScaledBitmap(cropped, size, size, true)
        if (cropped !== src && cropped !== out && !cropped.isRecycled) cropped.recycle()
        return out
    }

    private fun bitmapToJpegDataUrl(
        bmp: Bitmap,
        maxChars: Int,
        startQuality: Int = 88,
        startQualities: IntArray = intArrayOf(startQuality, (startQuality - 6).coerceAtLeast(48), (startQuality - 12).coerceAtLeast(44), 64, 56, 48),
        minSide: Int = 160
    ): String {
        var cur = bmp
        val downscaleQualities = intArrayOf(78, 70, 62, 54, 46)
        for (scalePass in 0 until 5) {
            val qualities = if (scalePass == 0) startQualities else downscaleQualities
            for (q in qualities) {
                val baos = ByteArrayOutputStream()
                cur.compress(Bitmap.CompressFormat.JPEG, q.coerceIn(36, 95), baos)
                val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                val url = "data:image/jpeg;base64,$b64"
                if (url.length <= maxChars) {
                    if (cur !== bmp && !cur.isRecycled) cur.recycle()
                    return url
                }
            }
            val nextW = (cur.width * 0.84f).toInt().coerceAtLeast(minSide)
            val nextH = (cur.height * 0.84f).toInt().coerceAtLeast(minSide)
            if (nextW == cur.width && nextH == cur.height) break
            val smaller = Bitmap.createScaledBitmap(cur, nextW, nextH, true)
            if (cur !== bmp && !cur.isRecycled) cur.recycle()
            cur = smaller
        }
        val baos = ByteArrayOutputStream()
        cur.compress(Bitmap.CompressFormat.JPEG, 40, baos)
        val res = "data:image/jpeg;base64,${Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)}"
        if (cur !== bmp && !cur.isRecycled) cur.recycle()
        return if (res.length <= maxChars) res else ""
    }

    private fun randomShareId(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789_-"
        val rnd = SecureRandom()
        return buildString(12) {
            repeat(12) { append(chars[rnd.nextInt(chars.length)]) }
        }
    }

    // ==================== Firestore REST Layer ====================

    internal fun formatFsError(code: Int, body: String, actionLabel: String): String {
        val parsedMsg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message")?.trim().orEmpty()
        }.getOrDefault("")
        val friendly = when {
            code == 0 -> "Sunucuya bağlanılamadı"
            code == 403 || parsedMsg.contains("insufficient permissions", ignoreCase = true) ->
                "Sunucu erişim izni reddedildi (403)"
            code == 404 -> "Kayıt bulunamadı (404)"
            code == 429 -> "Çok fazla istek gönderildi, biraz bekle"
            parsedMsg.isNotBlank() -> parsedMsg.take(120)
            else -> "Kod $code"
        }
        return "$actionLabel: $friendly"
    }

    suspend fun checkUsernameAvailable(context: Context, rawUsername: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                val norm = normalizeUsername(rawUsername)
                if (!isValidUsername(norm) || ContentModerationEngine.isReservedUsername(norm)) return@runCatching false
                val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                    ?: throw IllegalStateException("İnternet bağlantısı kurulamadı")
                val (myUid, token) = creds
                val (code, body) = execFs("GET", "$FS_BASE/usernames/${enc(norm)}", token, null)
                when (code) {
                    404 -> true
                    403 -> false
                    in 200..299 -> {
                        val docUid = fsString(JSONObject(body).optJSONObject("fields"), "uid")
                        docUid == myUid
                    }
                    else -> throw IllegalStateException(formatFsError(code, body, "Kontrol edilemedi"))
                }
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    Result.failure(err)
                }
            )
        }

    suspend fun saveAndSyncProfile(
        context: Context,
        draft: LocalProfileConfig,
        items: List<ClothingItem>,
        outfits: List<Outfit>,
        explicitLoginEmail: String = "",
        lang: AppLanguage = AppLanguage.TR,
        onStatus: ((String) -> Unit)? = null
    ): Result<LocalProfileConfig> = withContext(Dispatchers.IO) {
        runCatching { SafetyAndModerationService.assertNotBannedOrMuted(context, action = "profile") }
            .onFailure { return@withContext Result.failure(it) }
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("Sunucuya bağlanılamadı"))
        val (uid, token) = creds
        val prev = loadLocalProfile(context)

        val cleanUser = normalizeUsername(draft.username)
        if (cleanUser.isNotEmpty() && !isValidUsername(cleanUser)) {
            return@withContext Result.failure(
                IllegalArgumentException("Kullanıcı adı 3-24 karakter olmalı (a-z, 0-9, _, .)")
            )
        }
        if (cleanUser.isNotEmpty()) {
            runCatching { ContentModerationEngine.assertUsernameAllowed(cleanUser) }
                .onFailure { return@withContext Result.failure(it) }
        }
        val cleanDisplay = draft.displayName.trim().take(50).ifBlank { cleanUser }
        val cleanBio = draft.bio.trim().take(220)
        runCatching {
            ContentModerationEngine.assertTextAllowed(cleanDisplay, field = "display_name")
            ContentModerationEngine.assertTextAllowed(cleanBio, field = "bio")
        }.onFailure { return@withContext Result.failure(it) }
        val cleanTags = draft.styleTags.map { it.trim().take(24) }.filter { it.isNotEmpty() }.distinct().take(4)
        val nowMs = safeNowMs()
        val oldUser = normalizeUsername(prev.username)

        var resolvedLoginEmail = explicitLoginEmail.trim().lowercase(Locale.ROOT)
            .ifBlank { AnalyticsService.getAuthEmail(context) }
        if (!AccountAuthService.isValidEmail(resolvedLoginEmail)) resolvedLoginEmail = ""

        // Claim username document first if provided
        if (cleanUser.isNotEmpty()) {
            val (getCode, getBody) = execFs("GET", "$FS_BASE/usernames/${enc(cleanUser)}", token, null)
            if (getCode == 403) {
                return@withContext Result.failure(IllegalStateException("Bu kullanıcı adı (@$cleanUser) başka biri tarafından alınmış"))
            }
            val existingOwnedDoc = getCode in 200..299
            if (existingOwnedDoc) {
                val owner = runCatching { fsString(JSONObject(getBody).optJSONObject("fields"), "uid") }.getOrDefault("")
                if (owner != uid) {
                    return@withContext Result.failure(IllegalStateException("Bu kullanıcı adı (@$cleanUser) başka biri tarafından alınmış"))
                }
            }
            val userFields = AccountAuthService.buildUsernameDocumentFields(
                uid = uid,
                username = cleanUser,
                updatedAtMs = nowMs,
                loginEmail = resolvedLoginEmail
            )
            val preserveExistingEmailMask = if (existingOwnedDoc && resolvedLoginEmail.isBlank()) {
                "?updateMask.fieldPaths=uid&updateMask.fieldPaths=username&updateMask.fieldPaths=updatedAtMs"
            } else ""
            val (uCode, uBody) = execFs(
                "PATCH",
                "$FS_BASE/usernames/${enc(cleanUser)}$preserveExistingEmailMask",
                token,
                JSONObject().put("fields", userFields).toString()
            )
            if (uCode !in 200..299) {
                return@withContext Result.failure(IllegalStateException(formatFsError(uCode, uBody, "Kullanıcı adı kaydedilemedi")))
            }
        }
        if (oldUser.isNotEmpty() && oldUser != cleanUser) {
            execFs("DELETE", "$FS_BASE/usernames/${enc(oldUser)}", token, null)
        }

        // Write public_profiles/{uid}
        val avatarForPublic = if (draft.avatarBase64.startsWith("data:image/") && draft.avatarBase64.length <= 75000) {
            draft.avatarBase64
        } else ""
        val avatarThumb = if (draft.avatarThumbBase64.startsWith("data:image/") && draft.avatarThumbBase64.length <= 35000) {
            draft.avatarThumbBase64
        } else if (avatarForPublic.length <= 35000) avatarForPublic else ""

        if (avatarForPublic.isNotEmpty() && (avatarForPublic != prev.avatarBase64 || prev.lastSyncedAtMs == 0L)) {
            runCatching {
                MediaModerationClient.moderateImagesForCloudUpload(
                    images = listOf(avatarForPublic),
                    contextTag = "avatar",
                    text = cleanDisplay,
                    idToken = token,
                    uid = uid,
                    lang = lang,
                    onStatus = onStatus
                )
            }.onFailure { return@withContext Result.failure(it) }
        }

        val pubFields = JSONObject()
            .put("uid", strVal(uid))
            .put("username", strVal(cleanUser))
            .put("usernameLower", strVal(cleanUser))
            .put("displayName", strVal(cleanDisplay))
            .put("displayNameLower", strVal(cleanDisplay.lowercase(Locale.ROOT).replace("\u0307", "").take(50)))
            .put("bio", strVal(cleanBio))
            .put("avatarBase64", strVal(avatarForPublic))
            .put("styleTags", strArrVal(cleanTags))
            .put("isPrivate", boolVal(draft.isPrivate))
            .put("updatedAtMs", intVal(nowMs))

        val (pCode, pBody) = execFs(
            "PATCH",
            "$FS_BASE/public_profiles/${enc(uid)}",
            token,
            JSONObject().put("fields", pubFields).toString()
        )
        if (pCode !in 200..299) {
            return@withContext Result.failure(IllegalStateException(formatFsError(pCode, pBody, "Profil kaydedilemedi")))
        }

        // Write public_profiles/{uid}/content/main
        val visMap = draft.statsVisibility
        val visFields = JSONObject()
            .put("showTotalItems", boolVal(visMap.showTotalItems))
            .put("showCategoryBreakdown", boolVal(visMap.showCategoryBreakdown))
            .put("showFavoriteCount", boolVal(visMap.showFavoriteCount))
            .put("showWishlistCount", boolVal(visMap.showWishlistCount))
            .put("showOutfitCount", boolVal(visMap.showOutfitCount))
            .put("showTopColors", boolVal(visMap.showTopColors))
            .put("showColorPalette", boolVal(visMap.showColorPalette))
            .put("showTopSubCategories", boolVal(visMap.showTopSubCategories))
            .put("showEstimatedValue", boolVal(visMap.showEstimatedValue))

        val summaryRaw = computeFilteredWardrobeSummary(items, outfits, visMap)
        val summaryFields = JSONObject()
        summaryRaw.forEach { (k, v) ->
            when (v) {
                is Number -> summaryFields.put(k, intVal(v.toLong()))
                else -> summaryFields.put(k, strVal(v.toString()))
            }
        }

        val cleanSections = draft.showcaseSections
            .filter { it in setOf("favorites", "wishlist", "selected", "custom") }
            .distinct()
        val contentFields = JSONObject()
            .put("ownerUid", strVal(uid))
            .put("statsVisibility", JSONObject().put("mapValue", JSONObject().put("fields", visFields)))
            .put("wardrobeSummary", JSONObject().put("mapValue", JSONObject().put("fields", summaryFields)))
            .put("showcaseSections", strArrVal(cleanSections))
            .put("updatedAtMs", intVal(nowMs))

        val (cCode, cBody) = execFs(
            "PATCH",
            "$FS_BASE/public_profiles/${enc(uid)}/content/main",
            token,
            JSONObject().put("fields", contentFields).toString()
        )
        if (cCode !in 200..299) {
            return@withContext Result.failure(IllegalStateException(formatFsError(cCode, cBody, "Profil içeriği kaydedilemedi")))
        }

        // Build desired showcase items (capped neatly for quota)
        val desiredShowcase = buildDesiredShowcaseItems(context, uid, items, draft.copy(
            username = cleanUser,
            displayName = cleanDisplay,
            bio = cleanBio,
            styleTags = cleanTags,
            showcaseSections = cleanSections
        ), nowMs)

        // List existing showcase items on Firestore and reconcile deletions + upserts
        val existingShowcase = listSubcollection(token, "public_profiles/${enc(uid)}/showcase")
        val existingPhotoById = HashMap<String, String>()
        for (doc in existingShowcase) {
            val docId = doc.optString("name", "").substringAfterLast('/')
            if (docId.isNotEmpty()) {
                existingPhotoById[docId] = fsString(doc.optJSONObject("fields"), "photoBase64")
            }
        }
        val newShowcasePhotos = desiredShowcase
            .filter { sc -> sc.photoBase64.isNotEmpty() && existingPhotoById[sc.itemId] != sc.photoBase64 }
            .map { it.photoBase64 }
        if (newShowcasePhotos.isNotEmpty()) {
            runCatching {
                MediaModerationClient.moderateImagesForCloudUpload(
                    images = newShowcasePhotos,
                    contextTag = "showcase",
                    text = cleanDisplay,
                    idToken = token,
                    uid = uid,
                    lang = lang,
                    onStatus = onStatus
                )
            }.onFailure { return@withContext Result.failure(it) }
        }

        val desiredIds = desiredShowcase.map { it.itemId }.toSet()
        for (doc in existingShowcase) {
            val docId = doc.optString("name", "").substringAfterLast('/')
            if (docId.isNotEmpty() && docId !in desiredIds) {
                execFs("DELETE", "$FS_BASE/public_profiles/${enc(uid)}/showcase/${enc(docId)}", token, null)
            }
        }
        for (sc in desiredShowcase) {
            val scFields = JSONObject()
                .put("ownerUid", strVal(sc.ownerUid))
                .put("itemId", strVal(sc.itemId))
                .put("section", strVal(sc.section))
                .put("name", strVal(sc.name.take(120)))
                .put("category", strVal(sc.category.take(32)))
                .put("subCategory", strVal(sc.subCategory.take(32)))
                .put("styleTag", strVal(sc.styleTag.take(32)))
                .put("seasons", strArrVal(sc.seasons.take(5)))
                .put("colors", strArrVal(sc.colors.take(8)))
                .put("priceText", strVal(sc.priceText.take(40)))
                .put("productUrl", strVal(sc.productUrl.take(1000)))
                .put("notes", strVal(sc.notes.take(320)))
                .put("photoBase64", strVal(sc.photoBase64.take(240000)))
                .put("sortOrder", intVal(sc.sortOrder.toLong()))
                .put("createdAtMs", intVal(sc.createdAtMs.coerceAtLeast(1700000000001L)))
            execFs(
                "PATCH",
                "$FS_BASE/public_profiles/${enc(uid)}/showcase/${enc(sc.itemId)}",
                token,
                JSONObject().put("fields", scFields).toString()
            )
        }

        val finalProfile = draft.copy(
            username = cleanUser,
            displayName = cleanDisplay,
            bio = cleanBio,
            avatarBase64 = avatarForPublic,
            avatarThumbBase64 = avatarThumb,
            styleTags = cleanTags,
            showcaseSections = cleanSections,
            lastSyncedAtMs = nowMs
        )
        saveLocalProfile(context, finalProfile)
        invalidateProfileHeaderCache(uid)
        if (prev.isPrivate != draft.isPrivate) {
            runCatching { SocialFeedService.migrateMyPostsForPrivacy(context, uid, draft.isPrivate) }
        }
        AnalyticsService.updateProfileIdentity(context, cleanUser, cleanDisplay, avatarThumb)
        Result.success(finalProfile)
    }

    private fun buildDesiredShowcaseItems(
        context: Context,
        uid: String,
        items: List<ClothingItem>,
        profile: LocalProfileConfig,
        nowMs: Long
    ): List<ShowcaseItemData> {
        val result = ArrayList<ShowcaseItemData>()
        val usedItemIds = HashSet<String>()
        var order = 0

        fun addWardrobeItem(item: ClothingItem, section: String) {
            if (result.size >= 24) return
            val docId = "${section}_${item.id}".take(76).replace(Regex("[^A-Za-z0-9_-]"), "_")
            if (!usedItemIds.add(docId)) return
            val photo = item.coverPhoto?.let { encodeGarmentPhotoForCloud(context, it, maxChars = 190_000) }.orEmpty()
            result.add(
                ShowcaseItemData(
                    ownerUid = uid,
                    itemId = docId,
                    section = section,
                    name = item.name.ifBlank { item.subCategory.label },
                    category = item.category.name,
                    subCategory = item.subCategory.name,
                    styleTag = item.styleTag.name,
                    seasons = item.seasons.map { it.name },
                    colors = item.colors.map { it.name },
                    priceText = item.priceText,
                    productUrl = item.productUrl,
                    notes = item.notes.take(320),
                    photoBase64 = photo,
                    sortOrder = order++,
                    createdAtMs = item.createdAt.coerceAtLeast(1700000000001L)
                )
            )
        }

        if ("selected" in profile.showcaseSections) {
            val selectedSet = profile.selectedShowcaseItemIds.toSet()
            items.filter { it.id in selectedSet }.take(12).forEach { addWardrobeItem(it, "selected") }
        }
        if ("favorites" in profile.showcaseSections) {
            items.filter { it.isFavorite }.take(12).forEach { addWardrobeItem(it, "favorites") }
        }
        if ("wishlist" in profile.showcaseSections) {
            items.filter { it.isWishlist }.take(10).forEach { addWardrobeItem(it, "wishlist") }
        }
        if ("custom" in profile.showcaseSections) {
            profile.customShowcaseItems.take(8).forEach { custom ->
                if (result.size < 28) {
                    val docId = "custom_${custom.id}".take(76).replace(Regex("[^A-Za-z0-9_-]"), "_")
                    if (usedItemIds.add(docId)) {
                        result.add(
                            ShowcaseItemData(
                                ownerUid = uid,
                                itemId = docId,
                                section = "custom",
                                name = custom.name.trim().ifBlank { "Özel Parça" }.take(120),
                                category = custom.category.ifBlank { ClothingCategory.TOP.name },
                                subCategory = "",
                                styleTag = "",
                                seasons = listOf(Season.ALL.name),
                                colors = emptyList(),
                                priceText = custom.priceText.take(40),
                                productUrl = custom.productUrl.take(1000),
                                notes = custom.notes.take(320),
                                photoBase64 = custom.photoBase64.take(230_000),
                                sortOrder = order++,
                                createdAtMs = custom.createdAtMs.coerceAtLeast(1700000000001L).takeIf { it <= nowMs } ?: nowMs
                            )
                        )
                    }
                }
            }
        }
        return result
    }

    suspend fun shareGarment(
        context: Context,
        item: ClothingItem,
        profile: LocalProfileConfig,
        lang: AppLanguage = AppLanguage.TR,
        onStatus: ((String) -> Unit)? = null
    ): Result<SharedGarmentData> = withContext(Dispatchers.IO) {
        runCatching {
            ContentModerationEngine.assertTextAllowed(item.name.ifBlank { item.subCategory.label }.take(120), field = "shared_item_name")
            ContentModerationEngine.assertTextAllowed(item.notes.take(600), field = "shared_item_notes")
        }.onFailure { return@withContext Result.failure(it) }
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("Sunucuya bağlanılamadı"))
        val (uid, token) = creds

        val photos = item.activePhotos.take(3).mapNotNull { fileName ->
            encodeGarmentPhotoForCloud(context, fileName, maxChars = 195_000)?.takeIf { it.isNotBlank() }
        }
        if (photos.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Paylaşılacak kıyafet fotoğrafı bulunamadı"))
        }

        runCatching {
            MediaModerationClient.moderateImagesForCloudUpload(
                images = photos,
                contextTag = "share",
                text = item.name.ifBlank { item.subCategory.label }.take(120),
                idToken = token,
                uid = uid,
                lang = lang,
                onStatus = onStatus
            )
        }.onFailure { return@withContext Result.failure(it) }

        val shareId = randomShareId()
        val nowMs = safeNowMs()
        val cleanUser = normalizeUsername(profile.username)
        val cleanDisplay = profile.displayName.trim().take(50)
        val cleanAvatar = if (profile.avatarThumbBase64.startsWith("data:image/") && profile.avatarThumbBase64.length <= 39000) {
            profile.avatarThumbBase64
        } else ""

        val fields = JSONObject()
            .put("shareId", strVal(shareId))
            .put("ownerUid", strVal(uid))
            .put("ownerUsername", strVal(cleanUser))
            .put("ownerDisplayName", strVal(cleanDisplay))
            .put("ownerAvatar", strVal(cleanAvatar))
            .put("name", strVal(item.name.ifBlank { item.subCategory.label }.take(120)))
            .put("category", strVal(item.category.name))
            .put("subCategory", strVal(item.subCategory.name))
            .put("styleTag", strVal(item.styleTag.name))
            .put("seasons", strArrVal(item.seasons.map { it.name }.take(5)))
            .put("colors", strArrVal(item.colors.map { it.name }.take(8)))
            .put("notes", strVal(item.notes.take(600)))
            .put("priceText", strVal(item.priceText.take(40)))
            .put("productUrl", strVal(item.productUrl.take(1000)))
            .put("isWishlist", boolVal(item.isWishlist))
            .put("excludeFromOutfits", boolVal(item.excludeFromOutfits))
            .put("photos", strArrVal(photos))
            .put("createdAtMs", intVal(nowMs))

        val (code, body) = execFs(
            "PATCH",
            "$FS_BASE/shared_items/${enc(shareId)}",
            token,
            JSONObject().put("fields", fields).toString()
        )
        if (code !in 200..299) {
            return@withContext Result.failure(IllegalStateException(formatFsError(code, body, "Paylaşım oluşturulamadı")))
        }

        AnalyticsService.trackFeature("garment_share", item.category.name)
        Result.success(
            SharedGarmentData(
                shareId = shareId,
                ownerUid = uid,
                ownerUsername = cleanUser,
                ownerDisplayName = cleanDisplay,
                ownerAvatar = cleanAvatar,
                name = item.name.ifBlank { item.subCategory.label },
                category = item.category.name,
                subCategory = item.subCategory.name,
                styleTag = item.styleTag.name,
                seasons = item.seasons.map { it.name },
                colors = item.colors.map { it.name },
                notes = item.notes,
                priceText = item.priceText,
                productUrl = item.productUrl,
                isWishlist = item.isWishlist,
                excludeFromOutfits = item.excludeFromOutfits,
                photos = photos,
                createdAtMs = nowMs
            )
        )
    }

    suspend fun updateSharedItemOwner(
        context: Context,
        shared: SharedGarmentData,
        profile: LocalProfileConfig
    ): Result<SharedGarmentData> = withContext(Dispatchers.IO) {
        if (!SHARE_ID_REGEX.matches(shared.shareId)) {
            return@withContext Result.failure(SecurityException("Geçersiz paylaşım kimliği"))
        }
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("Sunucuya bağlanılamadı"))
        val (uid, token) = creds
        if (shared.ownerUid.isNotBlank() && shared.ownerUid != uid) {
            return@withContext Result.failure(SecurityException("Yetkisiz işlem"))
        }
        val cleanUser = normalizeUsername(profile.username)
        val cleanDisplay = profile.displayName.trim().take(50).ifBlank { cleanUser }
        val cleanAvatar = if (profile.avatarThumbBase64.startsWith("data:image/") && profile.avatarThumbBase64.length <= 39000) {
            profile.avatarThumbBase64
        } else ""

        val fields = JSONObject()
            .put("shareId", strVal(shared.shareId))
            .put("ownerUid", strVal(uid))
            .put("ownerUsername", strVal(cleanUser))
            .put("ownerDisplayName", strVal(cleanDisplay))
            .put("ownerAvatar", strVal(cleanAvatar))
            .put("name", strVal(shared.name.take(120)))
            .put("category", strVal(shared.category.take(32)))
            .put("subCategory", strVal(shared.subCategory.take(32)))
            .put("styleTag", strVal(shared.styleTag.take(32)))
            .put("seasons", strArrVal(shared.seasons.take(5)))
            .put("colors", strArrVal(shared.colors.take(8)))
            .put("notes", strVal(shared.notes.take(600)))
            .put("priceText", strVal(shared.priceText.take(40)))
            .put("productUrl", strVal(shared.productUrl.take(1000)))
            .put("isWishlist", boolVal(shared.isWishlist))
            .put("excludeFromOutfits", boolVal(shared.excludeFromOutfits))
            .put("photos", strArrVal(shared.photos.take(3)))
            .put("createdAtMs", intVal(shared.createdAtMs))

        val (code, body) = execFs(
            "PATCH",
            "$FS_BASE/shared_items/${enc(shared.shareId)}",
            token,
            JSONObject().put("fields", fields).toString()
        )
        if (code !in 200..299) {
            return@withContext Result.failure(IllegalStateException(formatFsError(code, body, "Paylaşım güncellenemedi")))
        }
        Result.success(shared.copy(ownerUsername = cleanUser, ownerDisplayName = cleanDisplay, ownerAvatar = cleanAvatar))
    }

    suspend fun fetchSharedItem(context: Context, shareId: String): Result<SharedGarmentData?> =
        withContext(Dispatchers.IO) {
            if (!SHARE_ID_REGEX.matches(shareId)) return@withContext Result.success(null)
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
            val (_, token) = creds
            val (code, body) = execFs("GET", "$FS_BASE/shared_items/${enc(shareId)}", token, null)
            if (code == 404) return@withContext Result.success(null)
            if (code !in 200..299) return@withContext Result.failure(IllegalStateException(formatFsError(code, body, "Kıyafet alınamadı")))
            val fields = runCatching { JSONObject(body).optJSONObject("fields") }.getOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Paylaşım verisi okunamadı"))
            AnalyticsService.trackFeature("shared_item_open")
            Result.success(
                SharedGarmentData(
                    shareId = fsString(fields, "shareId").ifBlank { shareId },
                    ownerUid = fsString(fields, "ownerUid"),
                    ownerUsername = fsString(fields, "ownerUsername"),
                    ownerDisplayName = fsString(fields, "ownerDisplayName"),
                    ownerAvatar = fsString(fields, "ownerAvatar"),
                    name = fsString(fields, "name"),
                    category = fsString(fields, "category"),
                    subCategory = fsString(fields, "subCategory"),
                    styleTag = fsString(fields, "styleTag"),
                    seasons = fsStringList(fields, "seasons"),
                    colors = fsStringList(fields, "colors"),
                    notes = fsString(fields, "notes"),
                    priceText = fsString(fields, "priceText"),
                    productUrl = fsString(fields, "productUrl"),
                    isWishlist = fsBool(fields, "isWishlist"),
                    excludeFromOutfits = fsBool(fields, "excludeFromOutfits"),
                    photos = fsStringList(fields, "photos"),
                    createdAtMs = fsLong(fields, "createdAtMs")
                )
            )
        }

    suspend fun searchProfiles(context: Context, query: String): Result<List<PublicProfileHeader>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                    ?: throw IllegalStateException("Bağlantı kurulamadı")
                val (myUid, token) = creds
                if (query.trim().isNotEmpty()) {
                    AnalyticsService.trackFeature("user_search")
                }
                val blockedUids = fetchAllBlockedUidsSync(token, myUid, strict = true)
                val docs = listCollection(token, "public_profiles", strict = true)
                val q = normalizeUsername(query)
                val rawQ = query.trim().lowercase(Locale.ROOT)
                docs.mapNotNull(::parsePublicProfileDoc)
                    .filter { it.uid !in blockedUids }
                    .filter { it.username.isNotBlank() || it.displayName.isNotBlank() }
                    .filter { p ->
                        if (rawQ.isEmpty()) p.username.isNotBlank()
                        else p.usernameLower.contains(q) || p.displayName.lowercase(Locale.ROOT).contains(rawQ)
                    }
                    .sortedByDescending { it.updatedAtMs }
                    .take(40)
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    Result.failure(err)
                }
            )
        }

    private val UID_REGEX = Regex("^[A-Za-z0-9_-]{1,128}$")
    private const val PROFILE_HEADER_CACHE_TTL_MS = 60_000L
    private const val PROFILE_HEADER_CACHE_MAX = 150
    private const val PROFILE_BUNDLE_CACHE_TTL_MS = 180_000L
    private const val PROFILE_BUNDLE_CACHE_MAX = 80
    private const val BLOCKED_CACHE_TTL_MS = 15_000L
    private val profileHeaderCache = ConcurrentHashMap<String, Pair<Long, PublicProfileHeader>>()
    private val profileBundleCache = ConcurrentHashMap<String, Pair<Long, LoadedProfileBundle>>()
    private val usernameToUidCache = ConcurrentHashMap<String, String>()
    private val blockedUidSetsCache = ConcurrentHashMap<String, Pair<Long, Pair<Set<String>, Set<String>>>>()

    fun invalidateProfileHeaderCache(uid: String = "") {
        if (uid.isBlank()) {
            profileHeaderCache.clear()
            profileBundleCache.clear()
            usernameToUidCache.clear()
            blockedUidSetsCache.clear()
        } else {
            profileHeaderCache.remove(uid)
            profileBundleCache.remove(uid)
        }
    }

    fun invalidateProfileBundleCache(uid: String = "") {
        if (uid.isBlank()) {
            profileBundleCache.clear()
        } else {
            profileBundleCache.remove(uid)
        }
    }

    fun getCachedProfileBundle(
        targetUidOrUsername: String,
        isUsername: Boolean,
        fallbackUid: String = ""
    ): LoadedProfileBundle? {
        val cleanTarget = targetUidOrUsername.trim()
        val cleanFallback = fallbackUid.trim()
        val resolvedUid = when {
            cleanFallback.isNotEmpty() && UID_REGEX.matches(cleanFallback) -> cleanFallback
            !isUsername -> cleanTarget
            else -> {
                val norm = normalizeUsername(cleanTarget)
                usernameToUidCache[norm]
                    ?: profileBundleCache.values.firstOrNull { it.second.header.usernameLower == norm }?.second?.header?.uid
                    ?: cleanTarget.takeIf { UID_REGEX.matches(it) }
                    ?: ""
            }
        }
        if (resolvedUid.isBlank()) return null
        val entry = profileBundleCache[resolvedUid] ?: return null
        if ((System.currentTimeMillis() - entry.first) > PROFILE_BUNDLE_CACHE_TTL_MS) return null
        return entry.second
    }

    internal fun putCachedProfileBundle(bundle: LoadedProfileBundle) {
        val uid = bundle.header.uid
        if (uid.isBlank()) return
        if (profileBundleCache.size >= PROFILE_BUNDLE_CACHE_MAX) {
            profileBundleCache.keys.firstOrNull()?.let { profileBundleCache.remove(it) }
        }
        profileBundleCache[uid] = System.currentTimeMillis() to bundle
        if (bundle.header.usernameLower.isNotBlank()) {
            usernameToUidCache[bundle.header.usernameLower] = uid
        }
    }

    internal fun assembleProfileBundleResilient(
        myUid: String,
        header: PublicProfileHeader,
        blockedResult: Result<Pair<Set<String>, Set<String>>>,
        followersResult: Result<List<FollowRelation>>,
        followingResult: Result<List<FollowRelation>>,
        contentResult: Result<ProfileContentData?>,
        showcaseResult: Result<List<ShowcaseItemData>>
    ): LoadedProfileBundle {
        val resolvedUid = header.uid
        val (blockedByMe, blockedMe) = blockedResult.getOrElse { emptySet<String>() to emptySet() }
        val isBlockedByMe = resolvedUid != myUid && resolvedUid in blockedByMe
        val hasBlockedMe = resolvedUid != myUid && resolvedUid in blockedMe
        if (isBlockedByMe || hasBlockedMe) {
            return LoadedProfileBundle(
                header = header,
                canViewContent = false,
                followStatus = null,
                followersCount = 0,
                followingCount = 0,
                pendingRequestUids = emptyList(),
                content = null,
                showcaseItems = emptyList(),
                isBlockedByMe = isBlockedByMe,
                hasBlockedMe = hasBlockedMe
            )
        }

        val blockedAll = blockedByMe + blockedMe
        val followersList = followersResult.getOrElse { emptyList() }
            .filter { it.followerUid !in blockedAll }
        val followingList = followingResult.getOrElse { emptyList() }
            .filter { it.targetUid !in blockedAll }

        val acceptedFollowers = followersList.count { it.status == "accepted" }
        val acceptedFollowing = followingList.count { it.status == "accepted" }
        val pendingUids = if (resolvedUid == myUid) {
            followersList.filter { it.status == "pending" }.map { it.followerUid }
        } else emptyList()

        val myFollowRel = if (resolvedUid == myUid) null else followersList.firstOrNull { it.followerUid == myUid }
        val followsMeRel = if (resolvedUid == myUid) null else followingList.firstOrNull { it.targetUid == myUid }
        val mutualFriend = resolvedUid != myUid &&
            myFollowRel?.status == "accepted" &&
            followsMeRel?.status == "accepted"
        val canView = (resolvedUid == myUid) || !header.isPrivate || (myFollowRel?.status == "accepted")

        val content = if (canView) contentResult.getOrNull() else null
        val showcase = if (canView) {
            showcaseResult.getOrElse { emptyList() }.sortedBy { it.sortOrder }
        } else emptyList()

        return LoadedProfileBundle(
            header = header,
            canViewContent = canView,
            followStatus = myFollowRel?.status,
            followersCount = acceptedFollowers,
            followingCount = acceptedFollowing,
            pendingRequestUids = pendingUids,
            content = content,
            showcaseItems = showcase,
            isBlockedByMe = false,
            hasBlockedMe = false,
            followsMeStatus = followsMeRel?.status,
            isMutualFriend = mutualFriend
        )
    }

    suspend fun fetchProfileBundle(
        context: Context,
        targetUidOrUsername: String,
        isUsername: Boolean,
        fallbackUid: String = ""
    ): Result<LoadedProfileBundle?> = withContext(Dispatchers.IO) {
        runCatching {
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: throw IllegalStateException("Bağlantı kurulamadı")
            val (myUid, token) = creds

            val cleanTarget = targetUidOrUsername.trim()
            val cleanFallbackUid = fallbackUid.trim()
            val resolvedUid = when {
                cleanFallbackUid.isNotEmpty() && UID_REGEX.matches(cleanFallbackUid) -> cleanFallbackUid
                !isUsername -> cleanTarget
                else -> {
                    val norm = normalizeUsername(cleanTarget)
                    var foundUid = ""
                    if (norm.isNotEmpty()) {
                        val (uCode, uBody) = execFs("GET", "$FS_BASE/usernames/${enc(norm)}", token, null)
                        if (uCode in 200..299) {
                            foundUid = runCatching {
                                fsString(JSONObject(uBody).optJSONObject("fields"), "uid")
                            }.getOrDefault("")
                        } else if (uCode == 429 || uCode == 0 || uCode >= 500) {
                            requireSocialRead(uCode)
                        }
                        if (foundUid.isBlank()) {
                            foundUid = runCatching {
                                listCollection(token, "public_profiles", strict = false)
                                    .mapNotNull(::parsePublicProfileDoc)
                                    .firstOrNull { it.usernameLower == norm }
                                    ?.uid.orEmpty()
                            }.getOrDefault("")
                        }
                    }
                    if (foundUid.isBlank() && UID_REGEX.matches(cleanTarget)) {
                        foundUid = cleanTarget
                    }
                    foundUid
                }
            }
            if (resolvedUid.isBlank()) return@runCatching null

            val (pCode, pBody) = execFs("GET", "$FS_BASE/public_profiles/${enc(resolvedUid)}", token, null)
            if (pCode == 404) return@runCatching null
            if (pCode !in 200..299) throw IllegalStateException(formatFsError(pCode, pBody, "Profil yüklenemedi"))
            val header = runCatching { parsePublicProfileDoc(JSONObject(pBody)) }.getOrNull() ?: return@runCatching null

            if (profileHeaderCache.size >= PROFILE_HEADER_CACHE_MAX) {
                profileHeaderCache.keys.firstOrNull()?.let { profileHeaderCache.remove(it) }
            }
            profileHeaderCache[header.uid] = System.currentTimeMillis() to header
            if (header.usernameLower.isNotBlank()) {
                usernameToUidCache[header.usernameLower] = header.uid
            }

            val canEagerFetchContent = !header.isPrivate || resolvedUid == myUid
            val bundle = coroutineScope {
                val blockedDef = async {
                    runCatching { fetchBlockedUidSetsParallel(token, myUid, strict = false) }
                        .also { if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!! }
                }
                val followersDef = async {
                    runCatching { queryFollowsByField(token, "targetUid", resolvedUid, strict = false) }
                        .also { if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!! }
                }
                val followingDef = async {
                    runCatching { queryFollowsByField(token, "followerUid", resolvedUid, strict = false) }
                        .also { if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!! }
                }
                val eagerContentDef = if (canEagerFetchContent) {
                    async {
                        runCatching {
                            val (cCode, cBody) = execFs("GET", "$FS_BASE/public_profiles/${enc(resolvedUid)}/content/main", token, null)
                            if (cCode in 200..299) parseProfileContentDoc(JSONObject(cBody)) else null
                        }.also { if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!! }
                    }
                } else null
                val eagerShowcaseDef = if (canEagerFetchContent) {
                    async {
                        runCatching {
                            listSubcollection(token, "public_profiles/${enc(resolvedUid)}/showcase", strict = false)
                                .mapNotNull(::parseShowcaseDoc)
                        }.also { if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!! }
                    }
                } else null

                val blockedResult = blockedDef.await()
                val followersResult = followersDef.await()
                val followingResult = followingDef.await()

                val preliminary = assembleProfileBundleResilient(
                    myUid = myUid,
                    header = header,
                    blockedResult = blockedResult,
                    followersResult = followersResult,
                    followingResult = followingResult,
                    contentResult = Result.success(null),
                    showcaseResult = Result.success(emptyList())
                )
                if (!preliminary.canViewContent) {
                    eagerContentDef?.cancel()
                    eagerShowcaseDef?.cancel()
                    return@coroutineScope preliminary
                }

                val contentResult = if (eagerContentDef != null) {
                    eagerContentDef.await()
                } else {
                    async {
                        runCatching {
                            val (cCode, cBody) = execFs("GET", "$FS_BASE/public_profiles/${enc(resolvedUid)}/content/main", token, null)
                            if (cCode in 200..299) parseProfileContentDoc(JSONObject(cBody)) else null
                        }.also { if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!! }
                    }.let { cDef ->
                        val sDef = async {
                            runCatching {
                                listSubcollection(token, "public_profiles/${enc(resolvedUid)}/showcase", strict = false)
                                    .mapNotNull(::parseShowcaseDoc)
                            }.also { if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!! }
                        }
                        return@coroutineScope assembleProfileBundleResilient(
                            myUid = myUid,
                            header = header,
                            blockedResult = blockedResult,
                            followersResult = followersResult,
                            followingResult = followingResult,
                            contentResult = cDef.await(),
                            showcaseResult = sDef.await()
                        )
                    }
                }

                val showcaseResult = eagerShowcaseDef?.await() ?: Result.success(emptyList())
                assembleProfileBundleResilient(
                    myUid = myUid,
                    header = header,
                    blockedResult = blockedResult,
                    followersResult = followersResult,
                    followingResult = followingResult,
                    contentResult = contentResult,
                    showcaseResult = showcaseResult
                )
            }
            putCachedProfileBundle(bundle)
            bundle
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    suspend fun followUser(context: Context, target: PublicProfileHeader): Result<FollowRelation> =
        withContext(Dispatchers.IO) {
            runCatching {
                SafetyAndModerationService.assertNotBannedOrMuted(context, action = "follow")
                SafetyAndModerationService.checkFollowOrLikeDebounce("follow", target.uid)
            }.onFailure { return@withContext Result.failure(it) }
            val localMe = loadLocalProfile(context)
            if (!isValidUsername(localMe.username)) {
                return@withContext Result.failure(IllegalStateException("USERNAME_REQUIRED:Takip etmek için önce bir kullanıcı adı oluşturmalısın"))
            }
            if (!isValidUsername(target.username)) {
                return@withContext Result.failure(IllegalArgumentException("Bu kullanıcı henüz kullanıcı adı oluşturmamış"))
            }
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
            val (myUid, token) = creds
            if (myUid == target.uid) {
                return@withContext Result.failure(IllegalArgumentException("Kendini takip edemezsin"))
            }
            if (target.uid in fetchAllBlockedUidsSync(token, myUid)) {
                return@withContext Result.failure(IllegalStateException("Engellenen kullanıcı takip edilemez"))
            }
            val followId = "${myUid}_${target.uid}"
            val status = if (target.isPrivate) "pending" else "accepted"
            val nowMs = safeNowMs()
            val fields = JSONObject()
                .put("followerUid", strVal(myUid))
                .put("targetUid", strVal(target.uid))
                .put("status", strVal(status))
                .put("createdAtMs", intVal(nowMs))
                .put("updatedAtMs", intVal(nowMs))
            val (code, body) = execFs(
                "PATCH",
                "$FS_BASE/follows/${enc(followId)}",
                token,
                JSONObject().put("fields", fields).toString()
            )
            if (code !in 200..299) {
                return@withContext Result.failure(IllegalStateException(formatFsError(code, body, "Takip işlemi başarısız")))
            }
            AnalyticsService.trackFeature("user_follow", status)
            invalidateProfileBundleCache(target.uid)
            invalidateProfileBundleCache(myUid)
            runCatching {
                SocialFeedService.sendNotificationBestEffort(
                    context = context,
                    targetUid = target.uid,
                    type = if (status == "pending") "follow_request" else "new_follower",
                    myProfile = localMe,
                    previewText = if (status == "pending") "seni takip etmek istedi" else "seni takip etmeye başladı"
                )
            }
            Result.success(FollowRelation(followId, myUid, target.uid, status, nowMs, nowMs))
        }

    suspend fun unfollowOrCancel(context: Context, followerUid: String, targetUid: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val uidRx = Regex("^[A-Za-z0-9_-]{1,128}$")
            if (!uidRx.matches(followerUid) || !uidRx.matches(targetUid)) {
                return@withContext Result.failure(SecurityException("Geçersiz kullanıcı kimliği"))
            }
            runCatching {
                SafetyAndModerationService.checkFollowOrLikeDebounce("follow", targetUid)
            }.onFailure { return@withContext Result.failure(it) }
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
            val (myUid, token) = creds
            if (myUid != followerUid && myUid != targetUid) {
                return@withContext Result.failure(SecurityException("Yetkisiz işlem"))
            }
            val followId = "${followerUid}_${targetUid}"
            val (code, _) = execFs("DELETE", "$FS_BASE/follows/${enc(followId)}", token, null)
            if (code in 200..299 || code == 404) {
                invalidateProfileBundleCache(targetUid)
                invalidateProfileBundleCache(followerUid)
                Result.success(Unit)
            } else Result.failure(IllegalStateException("İşlem başarısız ($code)"))
        }

    suspend fun acceptFollowRequest(context: Context, followerUid: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val localMe = loadLocalProfile(context)
                if (!isValidUsername(localMe.username)) {
                    throw IllegalStateException("USERNAME_REQUIRED:Takip isteğini onaylamak için önce bir kullanıcı adı oluşturmalısın")
                }
                val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                    ?: throw IllegalStateException("Bağlantı kurulamadı")
                val (myUid, token) = creds
                val followId = "${followerUid}_${myUid}"
                val (gCode, gBody) = execFs("GET", "$FS_BASE/follows/${enc(followId)}", token, null)
                if (gCode !in 200..299) throw IllegalStateException("İstek bulunamadı")
                val existingFields = JSONObject(gBody).optJSONObject("fields")
                val createdMs = fsLong(existingFields, "createdAtMs").coerceAtLeast(1700000000001L)
                val nowMs = safeNowMs().coerceAtLeast(createdMs)
                val fields = JSONObject()
                    .put("followerUid", strVal(followerUid))
                    .put("targetUid", strVal(myUid))
                    .put("status", strVal("accepted"))
                    .put("createdAtMs", intVal(createdMs))
                    .put("updatedAtMs", intVal(nowMs))
                val (pCode, _) = execFs(
                    "PATCH",
                    "$FS_BASE/follows/${enc(followId)}",
                    token,
                    JSONObject().put("fields", fields).toString()
                )
                if (pCode !in 200..299) throw IllegalStateException("Onaylanamadı ($pCode)")
                AnalyticsService.trackFeature("follow_accept")
                invalidateProfileBundleCache(myUid)
                invalidateProfileBundleCache(followerUid)
                val latestMe = loadLocalProfile(context)
                runCatching {
                    SocialFeedService.sendNotificationBestEffort(
                        context = context,
                        targetUid = followerUid,
                        type = "follow_accepted",
                        myProfile = latestMe,
                        previewText = "takip isteğini kabul etti"
                    )
                }
            }.fold(
                onSuccess = { Result.success(Unit) },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    Result.failure(err)
                }
            )
        }

    suspend fun fetchPendingFollowRequests(context: Context): Result<List<PublicProfileHeader>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                    ?: throw IllegalStateException("Bağlantı kurulamadı")
                val (myUid, token) = creds
                val (blockedAll, rawRels) = coroutineScope {
                    val bDef = async {
                        val (byMe, againstMe) = fetchBlockedUidSetsParallel(token, myUid, strict = true)
                        byMe + againstMe
                    }
                    val rDef = async { queryFollowsByField(token, "targetUid", myUid, strict = true) }
                    bDef.await() to rDef.await()
                }
                val rels = rawRels.filter { it.status == "pending" && it.followerUid !in blockedAll }
                coroutineScope {
                    rels.map { rel ->
                        async {
                            fetchPublicProfileHeaderCached(token, rel.followerUid)
                                ?: PublicProfileHeader(rel.followerUid, "", "", "Kullanıcı", "", "", emptyList(), false, rel.createdAtMs)
                        }
                    }.awaitAll()
                }
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    Result.failure(err)
                }
            )
        }

    suspend fun fetchFollowList(
        context: Context,
        targetUid: String,
        followers: Boolean
    ): Result<List<PublicProfileHeader>> = withContext(Dispatchers.IO) {
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
        val (myUid, token) = creds
        runCatching {
            val (blockedAll, rawRels) = coroutineScope {
                val bDef = async {
                    val (byMe, againstMe) = fetchBlockedUidSetsParallel(token, myUid, strict = true)
                    byMe + againstMe
                }
                val rDef = async {
                    if (followers) {
                        queryFollowsByField(token, "targetUid", targetUid, strict = true)
                    } else {
                        queryFollowsByField(token, "followerUid", targetUid, strict = true)
                    }
                }
                bDef.await() to rDef.await()
            }
            val rels = rawRels.filter { it.status == "accepted" }

            coroutineScope {
                rels.mapNotNull { rel ->
                    val otherUid = if (followers) rel.followerUid else rel.targetUid
                    if (otherUid in blockedAll) null else otherUid
                }.distinct().chunked(8).flatMap { batch ->
                    batch.map { otherUid ->
                        async {
                            fetchPublicProfileHeaderCached(token, otherUid)
                        }
                    }.awaitAll().filterNotNull()
                }
            }
        }
    }

    suspend fun fetchLikeInfo(context: Context, targetKey: String): Pair<Boolean, Int> =
        withContext(Dispatchers.IO) {
            val creds = AnalyticsService.getOrCreateAuthCredentials(context) ?: return@withContext (false to 0)
            val (myUid, token) = creds
            val likes = queryBySingleField(token, "item_likes", "targetKey", targetKey)
            val uids = likes.mapNotNull { fsString(it.optJSONObject("fields"), "uid").ifBlank { null } }
            (myUid in uids) to uids.size
        }

    suspend fun toggleLike(context: Context, targetKey: String): Result<Pair<Boolean, Int>> =
        withContext(Dispatchers.IO) {
            runCatching {
                SafetyAndModerationService.assertNotBannedOrMuted(context, action = "like")
                SafetyAndModerationService.checkFollowOrLikeDebounce("like", targetKey)
            }.onFailure { return@withContext Result.failure(it) }
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
            val (myUid, token) = creds
            val cleanKey = targetKey.trim().take(120)
            if (cleanKey.length < 4) {
                return@withContext Result.failure(IllegalArgumentException("Geçersiz beğeni anahtarı"))
            }
            val likeId = "${myUid}_${cleanKey}"
            val (gCode, _) = execFs("GET", "$FS_BASE/item_likes/${enc(likeId)}", token, null)
            if (gCode in 200..299) {
                execFs("DELETE", "$FS_BASE/item_likes/${enc(likeId)}", token, null)
            } else {
                val localMe = loadLocalProfile(context)
                if (!isValidUsername(localMe.username)) {
                    return@withContext Result.failure(IllegalStateException("USERNAME_REQUIRED:Beğenmek için önce bir kullanıcı adı oluşturmalısın"))
                }
                val fields = JSONObject()
                    .put("uid", strVal(myUid))
                    .put("targetKey", strVal(cleanKey))
                    .put("createdAtMs", intVal(safeNowMs()))
                execFs("PATCH", "$FS_BASE/item_likes/${enc(likeId)}", token, JSONObject().put("fields", fields).toString())
            }
            val updated = fetchLikeInfo(context, cleanKey)
            Result.success(updated)
        }

    suspend fun importRemoteGarmentLocally(
        context: Context,
        repository: WardrobeRepository,
        name: String,
        categoryStr: String,
        subCategoryStr: String,
        styleTagStr: String,
        seasonStrs: List<String>,
        colorStrs: List<String>,
        notes: String,
        priceText: String,
        productUrl: String,
        photosBase64: List<String>,
        asWishlist: Boolean
    ): ClothingItem? = withContext(Dispatchers.IO) {
        val pairs = photosBase64.take(3).mapNotNull { dataUrl ->
            val bmp = decodeDataUrlToBitmap(dataUrl) ?: return@mapNotNull null
            try {
                ImageStorage.saveFromBitmap(context, bmp)
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
        val cat = runCatching { ClothingCategory.valueOf(categoryStr) }.getOrDefault(ClothingCategory.TOP)
        val sub = runCatching { ClothingSubCategory.valueOf(subCategoryStr) }.getOrElse {
            ClothingSubCategory.forCategory(cat).firstOrNull() ?: ClothingSubCategory.TSHIRT
        }
        val style = runCatching { StyleTag.valueOf(styleTagStr) }.getOrDefault(StyleTag.CASUAL)
        val seasons = seasonStrs.mapNotNull { runCatching { Season.valueOf(it) }.getOrNull() }.ifEmpty { listOf(Season.ALL) }
        val colors = colorStrs.mapNotNull { runCatching { GarmentColor.valueOf(it) }.getOrNull() }
        val safeUrl = if (PriceTrackerService.isSafeHttpsUrl(productUrl)) productUrl else ""
        val item = ClothingItem(
            id = repository.generateId(),
            name = name.ifBlank { sub.label }.take(120),
            category = cat,
            subCategory = sub,
            styleTag = style,
            seasons = seasons,
            colors = colors,
            photoFileNames = pairs.map { it.studioFileName },
            originalPhotoFileNames = pairs.map { it.originalFileName },
            useOriginalPhotos = pairs.isNotEmpty(),
            notes = notes.take(600),
            isWishlist = asWishlist,
            priceText = if (asWishlist) priceText.take(40) else "",
            productUrl = if (asWishlist) safeUrl else ""
        )
        repository.addItem(item)
        item
    }

    // ==================== User Blocking ====================

    private fun fetchBlockedUidSets(token: String, myUid: String, strict: Boolean = false): Pair<Set<String>, Set<String>> {
        val now = System.currentTimeMillis()
        if (!strict) {
            val cached = blockedUidSetsCache[myUid]
            if (cached != null && (now - cached.first) < BLOCKED_CACHE_TTL_MS) {
                return cached.second
            }
        }
        val byMe = queryBySingleField(token, "blocks", "blockerUid", myUid, strict).mapNotNull { doc ->
            fsString(doc.optJSONObject("fields"), "blockedUid").ifBlank { null }
        }.toSet()
        val againstMe = queryBySingleField(token, "blocks", "blockedUid", myUid, strict).mapNotNull { doc ->
            fsString(doc.optJSONObject("fields"), "blockerUid").ifBlank { null }
        }.toSet()
        val result = byMe to againstMe
        blockedUidSetsCache[myUid] = System.currentTimeMillis() to result
        return result
    }

    private suspend fun fetchBlockedUidSetsParallel(token: String, myUid: String, strict: Boolean = false): Pair<Set<String>, Set<String>> {
        val now = System.currentTimeMillis()
        if (!strict) {
            val cached = blockedUidSetsCache[myUid]
            if (cached != null && (now - cached.first) < BLOCKED_CACHE_TTL_MS) {
                return cached.second
            }
        }
        val result = coroutineScope {
            val byMeDef = async {
                queryBySingleField(token, "blocks", "blockerUid", myUid, strict).mapNotNull { doc ->
                    fsString(doc.optJSONObject("fields"), "blockedUid").ifBlank { null }
                }.toSet()
            }
            val againstMeDef = async {
                queryBySingleField(token, "blocks", "blockedUid", myUid, strict).mapNotNull { doc ->
                    fsString(doc.optJSONObject("fields"), "blockerUid").ifBlank { null }
                }.toSet()
            }
            byMeDef.await() to againstMeDef.await()
        }
        blockedUidSetsCache[myUid] = System.currentTimeMillis() to result
        return result
    }

    internal fun fetchAllBlockedUidsSync(token: String, myUid: String, strict: Boolean = false): Set<String> {
        val (byMe, againstMe) = fetchBlockedUidSets(token, myUid, strict)
        return byMe + againstMe
    }

    suspend fun fetchBlockedAccounts(context: Context): Result<List<PublicProfileHeader>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                    ?: throw IllegalStateException("Bağlantı kurulamadı")
                val (myUid, token) = creds
                val (byMe, _) = fetchBlockedUidSetsParallel(token, myUid, strict = true)
                coroutineScope {
                    byMe.map { otherUid ->
                        async {
                            fetchPublicProfileHeaderCached(token, otherUid)
                                ?: PublicProfileHeader(otherUid, "", "", "Kullanıcı", "", "", emptyList(), false, 0L)
                        }
                    }.awaitAll()
                }
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    Result.failure(err)
                }
            )
        }

    suspend fun blockUser(context: Context, targetUid: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
            val (myUid, token) = creds
            if (targetUid.isBlank() || targetUid == myUid) {
                return@withContext Result.failure(IllegalArgumentException("Kendini engelleyemezsin"))
            }
            val blockId = "${myUid}_${targetUid}"
            val (existsCode, _) = execFs("GET", "$FS_BASE/blocks/${enc(blockId)}", token, null)
            if (existsCode != 200) {
                val fields = JSONObject()
                    .put("blockerUid", strVal(myUid))
                    .put("blockedUid", strVal(targetUid))
                    .put("createdAtMs", intVal(safeNowMs()))
                val (code, body) = execFs(
                    "PATCH",
                    "$FS_BASE/blocks/${enc(blockId)}?currentDocument.exists=false",
                    token,
                    JSONObject().put("fields", fields).toString()
                )
                if (code !in 200..299 && code != 409) {
                    return@withContext Result.failure(IllegalStateException(formatFsError(code, body, "Engellenemedi")))
                }
            }
            execFs("DELETE", "$FS_BASE/follows/${enc("${myUid}_${targetUid}")}", token, null)
            execFs("DELETE", "$FS_BASE/follows/${enc("${targetUid}_${myUid}")}", token, null)
            blockedUidSetsCache.clear()
            invalidateProfileBundleCache(targetUid)
            invalidateProfileBundleCache(myUid)
            AnalyticsService.trackFeature("user_block")
            AnalyticsService.trackFeature("safety_user_block")
            Result.success(Unit)
        }

    suspend fun unblockUser(context: Context, targetUid: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
            val (myUid, token) = creds
            if (targetUid.isBlank() || targetUid == myUid) return@withContext Result.success(Unit)
            val blockId = "${myUid}_${targetUid}"
            val (code, body) = execFs("DELETE", "$FS_BASE/blocks/${enc(blockId)}", token, null)
            if (code in 200..299 || code == 404) {
                blockedUidSetsCache.clear()
                invalidateProfileBundleCache(targetUid)
                invalidateProfileBundleCache(myUid)
                AnalyticsService.trackFeature("user_unblock")
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException(formatFsError(code, body, "Engel kaldırılamadı")))
            }
        }

    // ==================== Shared Outfits ====================

    private fun buildSharedOutfitPieceMeta(
        pieces: List<SharedOutfitPiece>,
        stripExtras: Boolean = false
    ): String {
        val arr = JSONArray()
        pieces.forEach { p ->
            val obj = JSONObject()
                .put("name", p.name.take(120))
                .put("category", p.category.take(32))
                .put("subCategory", p.subCategory.take(32))
                .put("styleTag", p.styleTag.take(32))
                .put("seasons", JSONArray(p.seasons.take(5)))
                .put("colors", JSONArray(p.colors.take(8)))
                .put("priceText", p.priceText.take(40))
                .put("productUrl", if (stripExtras) "" else p.productUrl.take(400))
                .put("notes", if (stripExtras) "" else p.notes.take(160))
                .put("photoIndex", p.photoIndex)
            arr.put(obj)
        }
        val raw = arr.toString()
        return if (!stripExtras && raw.length > 11_500) buildSharedOutfitPieceMeta(pieces, stripExtras = true) else raw.take(11_900)
    }

    private fun buildSharedOutfitFields(
        shareId: String,
        ownerUid: String,
        ownerUsername: String,
        ownerDisplayName: String,
        ownerAvatar: String,
        title: String,
        weatherLabel: String,
        harmonyScore: Int,
        harmonyNote: String,
        notes: String,
        pieces: List<SharedOutfitPiece>,
        createdAtMs: Long
    ): JSONObject {
        val cleanPieces = pieces.take(8)
        val pieceNames = cleanPieces.map { it.name.trim().ifBlank { "Parça" }.take(120) }
        val pieceCategories = cleanPieces.map { it.category.trim().ifBlank { "TOP" }.take(32) }
        val piecePhotos = cleanPieces.mapNotNull { p -> p.photoBase64.takeIf { it.isNotBlank() }?.take(138_000) }.take(6)
        val indexedPieces = cleanPieces.map { p ->
            val idx = if (p.photoBase64.isNotBlank()) piecePhotos.indexOf(p.photoBase64.take(138_000)) else -1
            p.copy(photoIndex = idx)
        }
        val metaJson = buildSharedOutfitPieceMeta(indexedPieces).let { if (it.length < 2) "[]" else it }
        return JSONObject()
            .put("shareId", strVal(shareId))
            .put("ownerUid", strVal(ownerUid))
            .put("ownerUsername", strVal(ownerUsername.take(24)))
            .put("ownerDisplayName", strVal(ownerDisplayName.take(50)))
            .put("ownerAvatar", strVal(ownerAvatar.take(39_000)))
            .put("title", strVal(title.trim().ifBlank { "Kombinim" }.take(120)))
            .put("weatherLabel", strVal(weatherLabel.trim().take(60)))
            .put("harmonyScore", intVal(harmonyScore.coerceIn(0, 100).toLong()))
            .put("harmonyNote", strVal(harmonyNote.trim().take(140)))
            .put("notes", strVal(notes.trim().take(600)))
            .put("pieceNames", strArrVal(pieceNames))
            .put("pieceCategories", strArrVal(pieceCategories))
            .put("pieceMetaJson", strVal(metaJson))
            .put("piecePhotos", strArrVal(piecePhotos))
            .put("createdAtMs", intVal(createdAtMs.coerceAtLeast(MIN_VALID_EPOCH_MS)))
    }

    suspend fun shareOutfit(
        context: Context,
        title: String,
        pieces: List<ClothingItem>,
        harmonyScore: Int,
        harmonyNote: String,
        weatherLabel: String,
        notes: String = "",
        profile: LocalProfileConfig,
        lang: AppLanguage = AppLanguage.TR,
        onStatus: ((String) -> Unit)? = null
    ): Result<SharedOutfitData> = withContext(Dispatchers.IO) {
        runCatching {
            ContentModerationEngine.assertTextAllowed(title.trim().take(120), field = "shared_outfit_title")
            ContentModerationEngine.assertTextAllowed(notes.trim().take(600), field = "shared_outfit_notes")
        }.onFailure { return@withContext Result.failure(it) }
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("Sunucuya bağlanılamadı"))
        val (uid, token) = creds
        val cappedPieces = pieces.take(8)
        if (cappedPieces.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Paylaşılacak kombin parçası bulunamadı"))
        }

        val shareId = randomShareId()
        val nowMs = safeNowMs()
        val cleanUser = normalizeUsername(profile.username)
        val cleanDisplay = profile.displayName.trim().take(50)
        val cleanAvatar = if (profile.avatarThumbBase64.startsWith("data:image/") && profile.avatarThumbBase64.length <= 39000) {
            profile.avatarThumbBase64
        } else ""

        var encodedPhotoCount = 0
        val sharedPieces = cappedPieces.map { item ->
            var photoStr = ""
            if (encodedPhotoCount < 6) {
                val fileName = item.activePhotos.firstOrNull()
                if (!fileName.isNullOrBlank()) {
                    val encoded = encodeGarmentPhotoForCloud(context, fileName, maxChars = 130_000)?.takeIf { it.isNotBlank() }
                    if (encoded != null) {
                        photoStr = encoded
                        encodedPhotoCount++
                    }
                }
            }
            SharedOutfitPiece(
                name = item.name.ifBlank { item.subCategory.label }.take(120),
                category = item.category.name,
                subCategory = item.subCategory.name,
                styleTag = item.styleTag.name,
                seasons = item.seasons.map { it.name }.take(5),
                colors = item.colors.map { it.name }.take(8),
                priceText = item.priceText.take(40),
                productUrl = item.productUrl.take(400),
                notes = item.notes.take(160),
                photoIndex = if (photoStr.isNotEmpty()) encodedPhotoCount - 1 else -1,
                photoBase64 = photoStr
            )
        }

        val cleanTitle = title.trim().ifBlank { "Kombinim" }.take(120)
        val outfitPhotos = sharedPieces.mapNotNull { it.photoBase64.takeIf { p -> p.isNotEmpty() } }
        if (outfitPhotos.isNotEmpty()) {
            runCatching {
                MediaModerationClient.moderateImagesForCloudUpload(
                    images = outfitPhotos,
                    contextTag = "share",
                    text = cleanTitle,
                    idToken = token,
                    uid = uid,
                    lang = lang,
                    onStatus = onStatus
                )
            }.onFailure { return@withContext Result.failure(it) }
        }

        val fields = buildSharedOutfitFields(
            shareId = shareId,
            ownerUid = uid,
            ownerUsername = cleanUser,
            ownerDisplayName = cleanDisplay,
            ownerAvatar = cleanAvatar,
            title = cleanTitle,
            weatherLabel = weatherLabel,
            harmonyScore = harmonyScore,
            harmonyNote = harmonyNote,
            notes = notes,
            pieces = sharedPieces,
            createdAtMs = nowMs
        )

        val (code, body) = execFs(
            "PATCH",
            "$FS_BASE/shared_outfits/${enc(shareId)}",
            token,
            JSONObject().put("fields", fields).toString()
        )
        if (code !in 200..299) {
            return@withContext Result.failure(IllegalStateException(formatFsError(code, body, "Kombin paylaşılamadı")))
        }

        AnalyticsService.trackFeature("outfit_share")
        Result.success(
            SharedOutfitData(
                shareId = shareId,
                ownerUid = uid,
                ownerUsername = cleanUser,
                ownerDisplayName = cleanDisplay,
                ownerAvatar = cleanAvatar,
                title = cleanTitle,
                weatherLabel = weatherLabel.trim().take(60),
                harmonyScore = harmonyScore.coerceIn(0, 100),
                harmonyNote = harmonyNote.trim().take(140),
                notes = notes.trim().take(600),
                pieces = sharedPieces,
                createdAtMs = nowMs
            )
        )
    }

    suspend fun updateSharedOutfitOwner(
        context: Context,
        shared: SharedOutfitData,
        profile: LocalProfileConfig
    ): Result<SharedOutfitData> = withContext(Dispatchers.IO) {
        if (!SHARE_ID_REGEX.matches(shared.shareId)) {
            return@withContext Result.failure(SecurityException("Geçersiz paylaşım kimliği"))
        }
        val creds = AnalyticsService.getOrCreateAuthCredentials(context)
            ?: return@withContext Result.failure(IllegalStateException("Sunucuya bağlanılamadı"))
        val (uid, token) = creds
        if (shared.ownerUid.isNotBlank() && shared.ownerUid != uid) {
            return@withContext Result.failure(SecurityException("Yetkisiz işlem"))
        }
        val cleanUser = normalizeUsername(profile.username)
        val cleanDisplay = profile.displayName.trim().take(50).ifBlank { cleanUser }
        val cleanAvatar = if (profile.avatarThumbBase64.startsWith("data:image/") && profile.avatarThumbBase64.length <= 39000) {
            profile.avatarThumbBase64
        } else ""

        val fields = buildSharedOutfitFields(
            shareId = shared.shareId,
            ownerUid = uid,
            ownerUsername = cleanUser,
            ownerDisplayName = cleanDisplay,
            ownerAvatar = cleanAvatar,
            title = shared.title,
            weatherLabel = shared.weatherLabel,
            harmonyScore = shared.harmonyScore,
            harmonyNote = shared.harmonyNote,
            notes = shared.notes,
            pieces = shared.pieces,
            createdAtMs = shared.createdAtMs
        )

        val (code, body) = execFs(
            "PATCH",
            "$FS_BASE/shared_outfits/${enc(shared.shareId)}",
            token,
            JSONObject().put("fields", fields).toString()
        )
        if (code !in 200..299) {
            return@withContext Result.failure(IllegalStateException(formatFsError(code, body, "Kombin paylaşımı güncellenemedi")))
        }
        Result.success(shared.copy(ownerUsername = cleanUser, ownerDisplayName = cleanDisplay, ownerAvatar = cleanAvatar))
    }

    suspend fun fetchSharedOutfit(context: Context, shareId: String): Result<SharedOutfitData?> =
        withContext(Dispatchers.IO) {
            if (!SHARE_ID_REGEX.matches(shareId)) return@withContext Result.success(null)
            val creds = AnalyticsService.getOrCreateAuthCredentials(context)
                ?: return@withContext Result.failure(IllegalStateException("Bağlantı kurulamadı"))
            val (_, token) = creds
            val (code, body) = execFs("GET", "$FS_BASE/shared_outfits/${enc(shareId)}", token, null)
            if (code == 404) return@withContext Result.success(null)
            if (code !in 200..299) return@withContext Result.failure(IllegalStateException(formatFsError(code, body, "Kombin alınamadı")))
            val fields = runCatching { JSONObject(body).optJSONObject("fields") }.getOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Paylaşılan kombin verisi okunamadı"))
            val pieceNames = fsStringList(fields, "pieceNames")
            val pieceCats = fsStringList(fields, "pieceCategories")
            val piecePhotos = fsStringList(fields, "piecePhotos")
            val metaRaw = fsString(fields, "pieceMetaJson")
            val metaArr = runCatching { JSONArray(metaRaw) }.getOrNull()
            val pieces = if (metaArr != null && metaArr.length() > 0) {
                buildList {
                    for (i in 0 until metaArr.length()) {
                        val obj = metaArr.optJSONObject(i) ?: continue
                        val pIdx = obj.optInt("photoIndex", -1)
                        val photo = piecePhotos.getOrNull(pIdx).orEmpty()
                        val seasonsArr = obj.optJSONArray("seasons")
                        val colorsArr = obj.optJSONArray("colors")
                        add(
                            SharedOutfitPiece(
                                name = obj.optString("name", pieceNames.getOrNull(i) ?: "Parça"),
                                category = obj.optString("category", pieceCats.getOrNull(i) ?: "TOP"),
                                subCategory = obj.optString("subCategory", "TSHIRT"),
                                styleTag = obj.optString("styleTag", "CASUAL"),
                                seasons = buildList { if (seasonsArr != null) for (j in 0 until seasonsArr.length()) add(seasonsArr.optString(j)) },
                                colors = buildList { if (colorsArr != null) for (j in 0 until colorsArr.length()) add(colorsArr.optString(j)) },
                                priceText = obj.optString("priceText", ""),
                                productUrl = obj.optString("productUrl", ""),
                                notes = obj.optString("notes", ""),
                                photoIndex = pIdx,
                                photoBase64 = photo
                            )
                        )
                    }
                }
            } else {
                pieceNames.mapIndexed { idx, pName ->
                    SharedOutfitPiece(
                        name = pName,
                        category = pieceCats.getOrNull(idx) ?: "TOP",
                        subCategory = "TSHIRT",
                        styleTag = "CASUAL",
                        seasons = listOf("ALL"),
                        colors = emptyList(),
                        priceText = "",
                        productUrl = "",
                        notes = "",
                        photoIndex = if (idx < piecePhotos.size) idx else -1,
                        photoBase64 = piecePhotos.getOrNull(idx).orEmpty()
                    )
                }
            }

            AnalyticsService.trackFeature("shared_outfit_open")
            Result.success(
                SharedOutfitData(
                    shareId = fsString(fields, "shareId").ifBlank { shareId },
                    ownerUid = fsString(fields, "ownerUid"),
                    ownerUsername = fsString(fields, "ownerUsername"),
                    ownerDisplayName = fsString(fields, "ownerDisplayName"),
                    ownerAvatar = fsString(fields, "ownerAvatar"),
                    title = fsString(fields, "title"),
                    weatherLabel = fsString(fields, "weatherLabel"),
                    harmonyScore = fsLong(fields, "harmonyScore").toInt().coerceIn(0, 100),
                    harmonyNote = fsString(fields, "harmonyNote"),
                    notes = fsString(fields, "notes"),
                    pieces = pieces,
                    createdAtMs = fsLong(fields, "createdAtMs")
                )
            )
        }

    suspend fun importSharedOutfitLocally(
        context: Context,
        repository: WardrobeRepository,
        shared: SharedOutfitData
    ): Result<Outfit> = withContext(Dispatchers.IO) {
        val importedIds = ArrayList<String>()
        for (piece in shared.pieces) {
            val saved = importRemoteGarmentLocally(
                context = context,
                repository = repository,
                name = piece.name,
                categoryStr = piece.category,
                subCategoryStr = piece.subCategory,
                styleTagStr = piece.styleTag,
                seasonStrs = piece.seasons,
                colorStrs = piece.colors,
                notes = piece.notes,
                priceText = piece.priceText,
                productUrl = piece.productUrl,
                photosBase64 = listOfNotNull(piece.photoBase64.takeIf { it.isNotBlank() }),
                asWishlist = false
            )
            if (saved != null) importedIds.add(saved.id)
        }
        val outfit = Outfit(
            id = repository.generateId(),
            title = shared.title.ifBlank { "Paylaşılan Kombin" }.take(120),
            itemIds = importedIds,
            harmonyScore = shared.harmonyScore.coerceIn(0, 100)
        )
        repository.addOutfit(outfit)
        AnalyticsService.trackFeature("shared_outfit_import")
        Result.success(outfit)
    }

    // ==================== Helpers & Parsing ====================

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun queryFollowsByField(token: String, field: String, value: String, strict: Boolean = false): List<FollowRelation> {
        return queryBySingleField(token, "follows", field, value, strict).mapNotNull { doc ->
            val fields = doc.optJSONObject("fields") ?: return@mapNotNull null
            val docId = doc.optString("name", "").substringAfterLast('/')
            val follower = fsString(fields, "followerUid")
            val target = fsString(fields, "targetUid")
            val status = fsString(fields, "status")
            if (follower.isBlank() || target.isBlank()) null
            else FollowRelation(
                followId = docId,
                followerUid = follower,
                targetUid = target,
                status = status,
                createdAtMs = fsLong(fields, "createdAtMs"),
                updatedAtMs = fsLong(fields, "updatedAtMs")
            )
        }
    }

    private fun queryBySingleField(
        token: String,
        collectionId: String,
        fieldPath: String,
        stringValue: String,
        strict: Boolean = false
    ): List<JSONObject> {
        val queryObj = JSONObject().put(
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
                            .put("value", strVal(stringValue))
                    )
                )
                .put("limit", 200)
        )
        val (code, body) = execFs("POST", "$FS_BASE:runQuery", token, queryObj.toString())
        val arr = socialQueryRows(code, body, strict)
        val out = ArrayList<JSONObject>()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.optJSONObject("document")?.let { out.add(it) }
        }
        return out
    }

    private fun listCollection(token: String, collection: String, strict: Boolean = false): List<JSONObject> {
        val docs = ArrayList<JSONObject>()
        var pageToken = ""
        for (p in 0 until 5) {
            val qs = if (pageToken.isNotEmpty()) "&pageToken=${enc(pageToken)}" else ""
            val (code, body) = execFs("GET", "$FS_BASE/$collection?pageSize=200$qs", token, null)
            if (code !in 200..299) {
                if (strict) requireSocialRead(code)
                break
            }
            val json = runCatching { JSONObject(body) }.getOrNull() ?: if (strict) {
                throw IllegalStateException("Sosyal veriler okunamadı ($code)")
            } else break
            val arr = json.optJSONArray("documents") ?: JSONArray()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { docs.add(it) }
            }
            pageToken = json.optString("nextPageToken", "")
            if (pageToken.isEmpty()) break
        }
        return docs
    }

    private fun listSubcollection(token: String, path: String, strict: Boolean = false): List<JSONObject> {
        val (code, body) = execFs("GET", "$FS_BASE/$path?pageSize=100", token, null)
        if (code !in 200..299) {
            if (strict) requireSocialRead(code)
            return emptyList()
        }
        val json = runCatching { JSONObject(body) }.getOrNull() ?: if (strict) {
            throw IllegalStateException("Sosyal alt veriler okunamadı ($code)")
        } else return emptyList()
        val arr = json.optJSONArray("documents") ?: return emptyList()
        val out = ArrayList<JSONObject>()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { out.add(it) }
        }
        return out
    }

    internal fun hydrateLocalProfileFromCloudSync(
        context: Context,
        uid: String,
        token: String
    ): LocalProfileConfig {
        if (!UID_REGEX.matches(uid) || token.isBlank()) return loadLocalProfile(context)
        val header = fetchPublicProfileHeader(token, uid)
        val (cCode, cBody) = execFs("GET", "$FS_BASE/public_profiles/${enc(uid)}/content/main", token, null)
        val content = if (cCode in 200..299) {
            runCatching { parseProfileContentDoc(JSONObject(cBody)) }.getOrNull()
        } else null
        val avatar = header?.avatarBase64?.takeIf { it.startsWith("data:image/") && it.length <= 90_000 }.orEmpty()
        val thumb = avatar.takeIf { it.length <= 35_000 }.orEmpty()
        val sections = content?.showcaseSections
            ?.filter { it in setOf("favorites", "wishlist", "selected", "custom") }
            ?.takeIf { it.isNotEmpty() }
            ?: listOf("favorites", "selected")
        val next = LocalProfileConfig(
            username = header?.username.orEmpty().take(24),
            displayName = header?.displayName.orEmpty().take(50),
            bio = header?.bio.orEmpty().take(220),
            avatarBase64 = avatar,
            avatarThumbBase64 = thumb,
            isPrivate = header?.isPrivate ?: false,
            styleTags = header?.styleTags.orEmpty().take(4),
            statsVisibility = content?.statsVisibility ?: StatsVisibilityConfig(),
            showcaseSections = sections,
            selectedShowcaseItemIds = emptyList(),
            customShowcaseItems = emptyList(),
            lastSyncedAtMs = header?.updatedAtMs ?: safeNowMs()
        )
        saveLocalProfile(context, next)
        AnalyticsService.updateProfileIdentity(context, next.username, next.displayName, next.avatarThumbBase64)
        invalidateProfileHeaderCache()
        return next
    }

    internal fun fetchPublicProfileHeader(token: String, uid: String): PublicProfileHeader? {
        if (!UID_REGEX.matches(uid)) return null
        val (code, body) = execFs("GET", "$FS_BASE/public_profiles/${enc(uid)}", token, null)
        if (code !in 200..299) return null
        val parsed = runCatching { parsePublicProfileDoc(JSONObject(body)) }.getOrNull()
        if (parsed != null) {
            if (profileHeaderCache.size >= PROFILE_HEADER_CACHE_MAX) {
                profileHeaderCache.keys.firstOrNull()?.let { profileHeaderCache.remove(it) }
            }
            profileHeaderCache[uid] = System.currentTimeMillis() to parsed
        }
        return parsed
    }

    internal fun fetchPublicProfileHeaderCached(token: String, uid: String): PublicProfileHeader? {
        if (!UID_REGEX.matches(uid)) return null
        val now = System.currentTimeMillis()
        val cached = profileHeaderCache[uid]
        if (cached != null && (now - cached.first) < PROFILE_HEADER_CACHE_TTL_MS) {
            return cached.second
        }
        return fetchPublicProfileHeader(token, uid)
    }

    private fun parsePublicProfileDoc(doc: JSONObject): PublicProfileHeader? {
        val fields = doc.optJSONObject("fields") ?: return null
        val docUid = doc.optString("name", "").substringAfterLast('/')
        val uid = fsString(fields, "uid").ifBlank { docUid }
        if (uid.isBlank()) return null
        val user = fsString(fields, "username")
        return PublicProfileHeader(
            uid = uid,
            username = user,
            usernameLower = fsString(fields, "usernameLower").ifBlank { normalizeUsername(user) },
            displayName = fsString(fields, "displayName"),
            bio = fsString(fields, "bio"),
            avatarBase64 = fsString(fields, "avatarBase64"),
            styleTags = fsStringList(fields, "styleTags"),
            isPrivate = fsBool(fields, "isPrivate"),
            updatedAtMs = fsLong(fields, "updatedAtMs")
        )
    }

    private fun parseProfileContentDoc(doc: JSONObject): ProfileContentData? {
        val fields = doc.optJSONObject("fields") ?: return null
        val visFields = fields.optJSONObject("statsVisibility")?.optJSONObject("mapValue")?.optJSONObject("fields")
        val vis = StatsVisibilityConfig(
            showTotalItems = fsBool(visFields, "showTotalItems", true),
            showCategoryBreakdown = fsBool(visFields, "showCategoryBreakdown", true),
            showFavoriteCount = fsBool(visFields, "showFavoriteCount", true),
            showWishlistCount = fsBool(visFields, "showWishlistCount", true),
            showOutfitCount = fsBool(visFields, "showOutfitCount", true),
            showTopColors = fsBool(visFields, "showTopColors", true),
            showColorPalette = fsBool(visFields, "showColorPalette", true),
            showTopSubCategories = fsBool(visFields, "showTopSubCategories", true),
            showEstimatedValue = fsBool(visFields, "showEstimatedValue", false)
        )
        val sumFields = fields.optJSONObject("wardrobeSummary")?.optJSONObject("mapValue")?.optJSONObject("fields")
        val sumMap = LinkedHashMap<String, Any>()
        if (sumFields != null) {
            val keys = sumFields.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val vObj = sumFields.optJSONObject(k) ?: continue
                when {
                    vObj.has("integerValue") -> sumMap[k] = vObj.optString("integerValue").toLongOrNull() ?: 0L
                    vObj.has("stringValue") -> sumMap[k] = vObj.optString("stringValue")
                }
            }
        }
        return ProfileContentData(
            ownerUid = fsString(fields, "ownerUid"),
            statsVisibility = vis,
            wardrobeSummary = sumMap,
            showcaseSections = fsStringList(fields, "showcaseSections"),
            updatedAtMs = fsLong(fields, "updatedAtMs")
        )
    }

    private fun parseShowcaseDoc(doc: JSONObject): ShowcaseItemData? {
        val fields = doc.optJSONObject("fields") ?: return null
        val docId = doc.optString("name", "").substringAfterLast('/')
        val itemId = fsString(fields, "itemId").ifBlank { docId }
        val name = fsString(fields, "name")
        if (itemId.isBlank() || name.isBlank()) return null
        return ShowcaseItemData(
            ownerUid = fsString(fields, "ownerUid"),
            itemId = itemId,
            section = fsString(fields, "section").ifBlank { "selected" },
            name = name,
            category = fsString(fields, "category"),
            subCategory = fsString(fields, "subCategory"),
            styleTag = fsString(fields, "styleTag"),
            seasons = fsStringList(fields, "seasons"),
            colors = fsStringList(fields, "colors"),
            priceText = fsString(fields, "priceText"),
            productUrl = fsString(fields, "productUrl"),
            notes = fsString(fields, "notes"),
            photoBase64 = fsString(fields, "photoBase64"),
            sortOrder = fsLong(fields, "sortOrder").toInt(),
            createdAtMs = fsLong(fields, "createdAtMs")
        )
    }

    private fun execFs(method: String, url: String, bearer: String, jsonBody: String?): Pair<Int, String> {
        if (!SecurityGuards.isSafePublicHttpsUrl(url, 2048)) return 0 to ""
        val host = runCatching { URI(url).host?.lowercase(Locale.ROOT) }.getOrNull() ?: return 0 to ""
        if (host !in ALLOWED_HOSTS || !SecurityGuards.isPublicHostResolved(host)) return 0 to ""
        var conn: HttpsURLConnection? = null
        return try {
            val actualMethod = if (method == "PATCH") "POST" else method
            conn = (URL(url).openConnection() as? HttpsURLConnection)?.apply {
                connectTimeout = 8000
                readTimeout = 10000
                instanceFollowRedirects = false
                requestMethod = actualMethod
                if (method == "PATCH") setRequestProperty("X-HTTP-Method-Override", "PATCH")
                setRequestProperty("Authorization", "Bearer $bearer")
                if (jsonBody != null) {
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    doOutput = true
                }
            } ?: return 0 to ""
            if (jsonBody != null) {
                BufferedWriter(OutputStreamWriter(conn.outputStream, Charsets.UTF_8)).use {
                    it.write(jsonBody)
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            code to body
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

    private fun fsLong(fields: JSONObject?, key: String): Long {
        val obj = fields?.optJSONObject(key) ?: return 0L
        return obj.optString("integerValue", "").toLongOrNull() ?: 0L
    }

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
