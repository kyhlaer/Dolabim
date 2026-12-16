package com.dresskit.wardrobe.data

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dresskit.wardrobe.MainActivity
import com.dresskit.wardrobe.R
import com.dresskit.wardrobe.model.SocialNotificationData
import androidx.work.*
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

/**
 * Polls per-user social & DM notifications (follow requests, accepts, new followers, likes, comments, DMs)
 * and displays distinct OS notifications on the recipient device even on cold-start background execution.
 */
object SocialNotificationService {

    const val CHANNEL_ID = "dolabim_social_notifications"
    const val CHAT_CHANNEL_ID = "dolabim_chat"
    const val JOB_ID = 74209
    const val PERIODIC_WORK_NAME = "social-inbox"
    const val NOTIFICATION_ACCENT_COLOR = 0xFFB65B43.toInt()
    const val EXTRA_OPEN_ACTIVITY_HEART = "open_activity_heart"
    const val EXTRA_OPEN_DM_UID = "open_dm_uid"
    private const val PREFS_NAME = "dolabim_social_notif_prefs"
    private const val MAX_STORED_SHOWN_IDS = 200

    enum class DispatchOutcome {
        SUCCESS,
        SKIPPED_NO_PERMISSION,
        SKIPPED_NO_ACCOUNT,
        RETRY_TRANSIENT
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun ensureNotificationChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val chatCh = NotificationChannel(
            CHAT_CHANNEL_ID,
            "Sohbet",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Doğrudan mesajlar ve mesaj istekleri"
            enableVibration(true)
            setShowBadge(true)
        }
        nm.createNotificationChannel(chatCh)
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Sosyal ve Takip",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Takip istekleri, yeni takipçiler ve gönderi etkileşimleri"
            enableVibration(true)
            setShowBadge(true)
        }
        nm.createNotificationChannel(ch)
    }

    fun schedulePeriodicChecks(context: Context, forceUpdate: Boolean = false) {
        ensureNotificationChannel(context)
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains("installedAt")) {
            runCatching { appCtx.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID) }
            prefs.edit().putLong("installedAt", System.currentTimeMillis()).apply()
        }
        val request = PeriodicWorkRequestBuilder<SocialNotificationWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        val policy = if (forceUpdate) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP
        runCatching {
            WorkManager.getInstance(appCtx).enqueueUniquePeriodicWork(PERIODIC_WORK_NAME, policy, request)
        }
    }

    fun dispatchNew(context: Context): DispatchOutcome {
        val appCtx = context.applicationContext
        ensureNotificationChannel(appCtx)
        if (!hasNotificationPermission(appCtx)) return DispatchOutcome.SKIPPED_NO_PERMISSION
        val persistedUid = AnalyticsService.getCurrentUid(appCtx)
        if (persistedUid.isEmpty()) return DispatchOutcome.SKIPPED_NO_ACCOUNT

        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains("installedAt")) {
            prefs.edit().putLong("installedAt", System.currentTimeMillis()).apply()
        }
        val lastSeen = prefs.getLong("time:$persistedUid", prefs.getLong("installedAt", System.currentTimeMillis()))
        val lastName = prefs.getString("name:$persistedUid", "").orEmpty()

        return executeColdStartDispatch(
            persistedUid = persistedUid,
            loadCredentials = { forceRefresh ->
                if (forceRefresh) AnalyticsService.forceRefreshAuthCredentials(appCtx)
                else AnalyticsService.getOrCreateAuthCredentials(appCtx)
            },
            fetchPage = { uid, token ->
                SocialFeedService.notificationPage(uid, token, lastSeen, lastName)
            },
            hydrateAndNotify = { token, page ->
                for ((name, rawNotif) in page) {
                    val liveProfile = runCatching {
                        SocialProfileService.fetchPublicProfileHeaderCached(token, rawNotif.fromUid)
                    }.getOrNull()
                    val hydrated = if (liveProfile != null) {
                        SocialFeedService.hydrateNotificationsWithProfiles(
                            listOf(rawNotif),
                            mapOf(rawNotif.fromUid to liveProfile)
                        ).first()
                    } else rawNotif
                    acknowledge(appCtx, name, hydrated)
                }
            }
        )
    }

    internal fun executeColdStartDispatch(
        persistedUid: String,
        loadCredentials: (forceRefresh: Boolean) -> Pair<String, String>?,
        fetchPage: (uid: String, token: String) -> List<Pair<String, SocialNotificationData>>,
        hydrateAndNotify: (token: String, page: List<Pair<String, SocialNotificationData>>) -> Unit
    ): DispatchOutcome {
        if (persistedUid.isBlank()) return DispatchOutcome.SKIPPED_NO_ACCOUNT
        var creds = loadCredentials(false) ?: loadCredentials(true) ?: return DispatchOutcome.RETRY_TRANSIENT
        val page = try {
            fetchPage(creds.first, creds.second)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            if (isAuthFailure(err)) {
                val refreshed = loadCredentials(true) ?: return DispatchOutcome.RETRY_TRANSIENT
                creds = refreshed
                try {
                    fetchPage(creds.first, creds.second)
                } catch (c2: CancellationException) {
                    throw c2
                } catch (_: Exception) {
                    return DispatchOutcome.RETRY_TRANSIENT
                }
            } else {
                return DispatchOutcome.RETRY_TRANSIENT
            }
        }
        if (page.isNotEmpty()) {
            hydrateAndNotify(creds.second, page)
        }
        return DispatchOutcome.SUCCESS
    }

    internal fun isAuthFailure(err: Throwable): Boolean {
        val msg = err.message.orEmpty()
        return msg.contains("(401)") || msg.contains("401") || msg.contains("UNAUTHENTICATED", ignoreCase = true)
    }

    @Synchronized
    private fun acknowledge(context: Context, name: String, n: SocialNotificationData) {
        dispatchUnread(context, listOf(n))
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val prevTime = prefs.getLong("time:${n.targetUid}", 0L)
        val prevName = prefs.getString("name:${n.targetUid}", "").orEmpty()
        val editor = prefs.edit()
        if (n.createdAtMs > prevTime || (n.createdAtMs == prevTime && name > prevName)) {
            editor.putLong("time:${n.targetUid}", n.createdAtMs)
            editor.putString("name:${n.targetUid}", name)
        }
        editor.apply()
    }

    @Synchronized
    fun dispatchUnread(context: Context, rows: List<SocialNotificationData>) {
        if (rows.isEmpty()) return
        val appCtx = context.applicationContext
        ensureNotificationChannel(appCtx)
        if (!hasNotificationPermission(appCtx)) return
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uid = rows.first().targetUid
        if (!prefs.contains("installedAt")) {
            prefs.edit().putLong("installedAt", System.currentTimeMillis()).apply()
        }
        val baseline = prefs.getLong("time:$uid", prefs.getLong("installedAt", System.currentTimeMillis()))
        val key = "shown:$uid"
        val shown = prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
        val lastId = prefs.getString("name:$uid", "").orEmpty().substringAfterLast('/')
        val fresh = filterFreshNotifications(rows, baseline, lastId, shown)
            .sortedWith(compareBy<SocialNotificationData> { it.createdAtMs }.thenBy { it.notifId })
        if (fresh.isEmpty()) return
        var newestMs = baseline
        var newestId = lastId
        for (n in fresh) {
            if (!n.type.startsWith("dm_") || !DirectMessageService.isConversationMuted(appCtx, n.fromUid)) {
                showOsNotification(appCtx, n)
            }
            shown.add(n.notifId)
            if (n.createdAtMs > newestMs || (n.createdAtMs == newestMs && n.notifId > newestId)) {
                newestMs = n.createdAtMs
                newestId = n.notifId
            }
        }
        val boundedShown = pruneShownIds(shown, MAX_STORED_SHOWN_IDS)
        prefs.edit()
            .putStringSet(key, boundedShown)
            .putLong("time:$uid", newestMs)
            .putString("name:$uid", "notifications/$uid/items/$newestId")
            .apply()
    }

    internal fun pruneShownIds(shown: Set<String>, maxSize: Int = MAX_STORED_SHOWN_IDS): Set<String> {
        if (shown.size <= maxSize) return shown
        return shown.toList().takeLast(maxSize).toSet()
    }

    internal fun filterFreshNotifications(
        rows: List<SocialNotificationData>,
        baselineMs: Long,
        lastId: String,
        shownIds: Set<String>
    ): List<SocialNotificationData> = rows.filter {
        !it.read &&
            (it.createdAtMs > baselineMs || (it.createdAtMs == baselineMs && it.notifId > lastId)) &&
            it.notifId !in shownIds
    }

    @SuppressLint("MissingPermission")
    private fun showOsNotification(context: Context, n: SocialNotificationData) {
        val actor = when {
            n.fromUsername.isNotBlank() -> "@${n.fromUsername}"
            n.fromDisplayName.isNotBlank() -> n.fromDisplayName
            else -> "Bir kullanıcı"
        }
        val (title, body) = when (n.type) {
            "follow_request" -> "Yeni Takip İsteği" to "$actor seni takip etmek istedi"
            "follow_accepted" -> "Takip İsteği Onaylandı" to "$actor takip isteğini kabul etti"
            "new_follower" -> "Yeni Takipçi" to "$actor seni takip etmeye başladı"
            "post_like", "comment_like" -> if (SocialFeedService.isCommentLikeNotification(n.type, n.previewText, n.notifId)) {
                val snippet = SocialFeedService.localizeNotificationSnippet(
                    SocialFeedService.stripCommentLikePrefix(n.previewText),
                    isTurkish = true
                )
                "Yorumun Beğenildi" to if (snippet.isNotBlank()) "$actor yorumunu beğendi: $snippet" else "$actor yorumunu beğendi"
            } else {
                "Yeni Beğeni" to "$actor gönderini beğendi"
            }
            "post_comment" -> if (SocialFeedService.isCommentReplyNotification(n.type, n.previewText)) {
                val replyBody = SocialFeedService.stripCommentReplyPrefix(n.previewText)
                "Yorumuna Yanıt" to "$actor: ${replyBody.ifBlank { "yorumuna yanıt verdi" }}"
            } else {
                "Yeni Yorum" to "$actor: ${n.previewText.ifBlank { "gönderine yorum yaptı" }}"
            }
            "dm_request" -> "Yeni Mesaj İsteği" to "$actor: ${n.previewText.ifBlank { "sana mesaj isteği gönderdi" }}"
            "dm_post_reply" -> "Gönderine Özel Yanıt" to "$actor: ${n.previewText.ifBlank { "gönderine yanıt verdi" }}"
            "dm_message" -> "Yeni Mesaj" to "$actor: ${n.previewText.ifBlank { "mesaj gönderdi" }}"
            "borrow_request", "borrow_accepted", "borrow_declined" ->
                BorrowRequestService.formatOsNotification(n.type, actor, n.previewText, isTurkish = true)
            else -> "Dolabım Sosyal" to "$actor ${n.previewText}"
        }
        val isDm = n.type == "dm_message" || n.type == "dm_request" || n.type == "dm_post_reply"
        val opensDm = isDm || n.type == "borrow_accepted" || n.type == "borrow_declined"
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (opensDm && n.fromUid.isNotBlank()) {
                putExtra(EXTRA_OPEN_DM_UID, n.fromUid)
            } else {
                putExtra(EXTRA_OPEN_ACTIVITY_HEART, true)
            }
        }
        val pi = PendingIntent.getActivity(
            context,
            n.notifId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, if (isDm) CHAT_CHANNEL_ID else CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_dolabim)
            .setColor(NOTIFICATION_ACCENT_COLOR)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(if (isDm) NotificationCompat.CATEGORY_MESSAGE else NotificationCompat.CATEGORY_SOCIAL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(n.notifId.hashCode(), notif)
        }
    }
}

class SocialNotificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            when (SocialNotificationService.dispatchNew(applicationContext)) {
                SocialNotificationService.DispatchOutcome.RETRY_TRANSIENT -> Result.retry()
                SocialNotificationService.DispatchOutcome.SUCCESS,
                SocialNotificationService.DispatchOutcome.SKIPPED_NO_PERMISSION,
                SocialNotificationService.DispatchOutcome.SKIPPED_NO_ACCOUNT -> Result.success()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
