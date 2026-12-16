package com.dresskit.wardrobe.model

object BorrowStatus {
    const val PENDING = "pending"
    const val ACCEPTED = "accepted"
    const val DECLINED = "declined"
    const val CANCELLED = "cancelled"
    const val RETURNED = "returned"

    val VALID_STATUSES = setOf(PENDING, ACCEPTED, DECLINED, CANCELLED, RETURNED)
}

enum class BorrowDurationPreset(
    val storedValue: String,
    val labelTr: String,
    val labelEn: String
) {
    FLEXIBLE("", "Fark Etmez", "Flexible"),
    ONE_TWO_DAYS("1–2 Gün", "1–2 Gün", "1–2 Days"),
    WEEKEND("Hafta Sonu", "Hafta Sonu", "Weekend"),
    ONE_WEEK("1 Hafta", "1 Hafta", "1 Week");

    fun display(lang: AppLanguage): String = localizedText(lang, labelTr, labelEn)

    companion object {
        fun formatDurationLabel(raw: String, lang: AppLanguage): String {
            val clean = raw.trim()
            if (clean.isEmpty()) return ""
            return when (clean.lowercase()) {
                "1–2 gün", "1-2 gün", "1–2 days", "1-2 days" -> ONE_TWO_DAYS.display(lang)
                "hafta sonu", "weekend" -> WEEKEND.display(lang)
                "1 hafta", "1 week" -> ONE_WEEK.display(lang)
                "fark etmez", "flexible" -> ""
                else -> clean.take(40)
            }
        }
    }
}

/**
 * Exact 17-field Firestore document model for `borrow_requests/{reqId}`.
 */
data class BorrowRequestData(
    val reqId: String,
    val requesterUid: String,
    val requesterUsername: String,
    val requesterDisplayName: String,
    val requesterAvatar: String,
    val ownerUid: String,
    val ownerUsername: String,
    val ownerDisplayName: String,
    val itemId: String,
    val itemName: String,
    val itemThumb: String,
    val durationLabel: String,
    val note: String,
    val status: String, // pending | accepted | declined | cancelled | returned
    val createdAtMs: Long,
    val respondedAtMs: Long,
    val updatedAtMs: Long
)

sealed class BorrowEligibility {
    data object HiddenSelf : BorrowEligibility()
    data object HiddenBlocked : BorrowEligibility()
    data object WishlistItem : BorrowEligibility()
    data class NotMutualFriend(
        val myFollowStatus: String?,       // null | "pending" | "accepted"
        val ownerFollowsMeStatus: String?  // null | "pending" | "accepted"
    ) : BorrowEligibility()
    data class ActiveAccepted(val request: BorrowRequestData) : BorrowEligibility()
    data class ActivePending(val request: BorrowRequestData) : BorrowEligibility()
    data object CanRequest : BorrowEligibility()
}

data class BorrowDmCardPayload(
    val msgType: String, // "borrow_request" | "borrow_response"
    val sharedPostId: String,
    val sharedPostOwnerUid: String,
    val sharedPostOwnerUsername: String,
    val sharedPostCaption: String,
    val sharedPostThumb: String,
    val text: String,
    val lastMessageText: String
)

data class BorrowResponseCaptionParts(
    val accepted: Boolean,
    val itemName: String
)

data class BorrowNotificationPayload(
    val type: String, // "borrow_request" | "borrow_accepted" | "borrow_declined"
    val postId: String,
    val postOwnerUid: String,
    val previewText: String
)
