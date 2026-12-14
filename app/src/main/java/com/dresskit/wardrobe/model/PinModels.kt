package com.dresskit.wardrobe.model

enum class CommentSortMode(val key: String, val labelTr: String, val labelEn: String) {
    NEWEST("newest", "En Yeni", "Newest"),
    POPULAR("popular", "Popüler", "Popular");

    fun display(lang: AppLanguage): String = localizedText(lang, labelTr, labelEn)

    companion object {
        fun fromKey(raw: String): CommentSortMode =
            entries.firstOrNull { it.key == raw.trim() } ?: NEWEST
    }
}

enum class PinDurationOption(
    val key: String,
    val durationMs: Long,
    val labelTr: String,
    val labelEn: String,
    val descTr: String,
    val descEn: String
) {
    HOURS_24("24h", 86_400_000L, "24 Saat", "24 Hours", "1 gün sabit kalır", "Pinned for 1 day"),
    DAYS_7("7d", 604_800_000L, "7 Gün", "7 Days", "1 hafta sabit kalır", "Pinned for 1 week"),
    DAYS_30("30d", 2_592_000_000L, "30 Gün", "30 Days", "1 ay sabit kalır", "Pinned for 1 month"),
    PERMANENT("permanent", 0L, "Kalıcı", "Permanent", "Kaldırılana kadar sabit", "Pinned until unpinned");

    fun display(lang: AppLanguage): String = localizedText(lang, labelTr, labelEn)
    fun description(lang: AppLanguage): String = localizedText(lang, descTr, descEn)

    companion object {
        fun fromKey(raw: String): PinDurationOption? =
            entries.firstOrNull { it.key == raw.trim() }

        fun computeExpiresAtMs(durationKey: String, nowMs: Long): Long {
            val opt = fromKey(durationKey) ?: return 0L
            return if (opt == PERMANENT) 0L else (nowMs + opt.durationMs)
        }
    }
}

interface PinTiming {
    val durationKey: String
    val pinnedAtMs: Long
    val expiresAtMs: Long
}

data class CommentPinData(
    val pinId: String = "current",
    val postId: String,
    val commentId: String,
    val pinnedByUid: String,
    override val durationKey: String,
    override val pinnedAtMs: Long,
    override val expiresAtMs: Long
) : PinTiming

data class DmPinnedMessage(
    val pinId: String,
    val convId: String,
    val msgId: String,
    val pinnedByUid: String,
    val pinnedByName: String,
    val previewText: String,
    val msgType: String,
    override val durationKey: String,
    override val pinnedAtMs: Long,
    override val expiresAtMs: Long
) : PinTiming

object PinTimeUtils {
    const val MAX_DM_ACTIVE_PINS = 3
    val VALID_DM_PIN_MSG_TYPES = setOf("text", "photo", "video", "audio", "gif", "shared_post", "post_reply")

    fun isPinActive(expiresAtMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs == 0L || expiresAtMs > nowMs

    fun isPinActive(pin: PinTiming?, nowMs: Long = System.currentTimeMillis()): Boolean =
        pin != null && isPinActive(pin.expiresAtMs, nowMs)

    fun formatRemainingLabel(
        expiresAtMs: Long,
        lang: AppLanguage,
        nowMs: Long = System.currentTimeMillis(),
        compact: Boolean = false
    ): String {
        if (expiresAtMs == 0L) {
            return localizedText(lang, "Kalıcı", "Permanent")
        }
        val remMs = expiresAtMs - nowMs
        if (remMs <= 0L) return ""
        if (remMs < 3_600_000L) {
            return if (compact) {
                localizedText(lang, "<1s", "<1h")
            } else {
                localizedText(lang, "<1s kaldı", "<1h left")
            }
        }
        if (remMs <= 86_400_000L) {
            val hrs = (remMs / 3_600_000L).coerceAtLeast(1L)
            return if (compact) {
                localizedText(lang, "${hrs}s", "${hrs}h")
            } else {
                localizedText(lang, "${hrs}s kaldı", "${hrs}h left")
            }
        }
        val days = (remMs / 86_400_000L).coerceAtLeast(1L)
        return if (compact) {
            localizedText(lang, "${days}g", "${days}d")
        } else {
            localizedText(lang, "${days}g kaldı", "${days}d left")
        }
    }
}
