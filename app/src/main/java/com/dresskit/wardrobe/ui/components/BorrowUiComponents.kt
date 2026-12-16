package com.dresskit.wardrobe.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dresskit.wardrobe.data.BorrowRequestService
import com.dresskit.wardrobe.data.SocialProfileService
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.BorrowDurationPreset
import com.dresskit.wardrobe.model.BorrowEligibility
import com.dresskit.wardrobe.model.BorrowRequestData
import com.dresskit.wardrobe.model.BorrowStatus
import com.dresskit.wardrobe.model.DmMessage
import com.dresskit.wardrobe.model.PublicProfileHeader
import com.dresskit.wardrobe.model.ShowcaseItemData
import com.dresskit.wardrobe.model.SocialNotificationData
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.screens.UserAvatarCircle
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import com.dresskit.wardrobe.ui.theme.LocalAppLanguage

private val BorrowSuccessGreen = Color(0xFF1E8E5A)
private val BorrowSuccessBg = Color(0x1E1E8E5A)
private val BorrowDeclinedRed = Color(0xFFB94A48)
private val BorrowDeclinedBg = Color(0x18B94A48)
private val BorrowPendingAmber = Color(0xFFB8761A)
private val BorrowPendingBg = Color(0x1CB8761A)
private val BorrowReturnedTeal = Color(0xFF2B7A78)
private val BorrowReturnedBg = Color(0x1A2B7A78)

@Composable
fun BorrowStatusPill(
    status: String,
    ownerPerspective: Boolean = false,
    lang: AppLanguage = LocalAppLanguage.current
) {
    val label = BorrowRequestService.formatStatusLabel(status, ownerPerspective, lang)
    if (label.isBlank()) return
    val (bg, fg, icon) = when (status) {
        BorrowStatus.ACCEPTED -> Triple(BorrowSuccessBg, BorrowSuccessGreen, Icons.Rounded.CheckCircle)
        BorrowStatus.DECLINED -> Triple(BorrowDeclinedBg, BorrowDeclinedRed, Icons.Rounded.Close)
        BorrowStatus.RETURNED -> Triple(BorrowReturnedBg, BorrowReturnedTeal, Icons.Outlined.CheckCircle)
        BorrowStatus.CANCELLED -> Triple(DressKitStyle.secondarySurface(), DressKitStyle.secondaryInk(), Icons.Outlined.Close)
        else -> Triple(BorrowPendingBg, BorrowPendingAmber, Icons.Outlined.Schedule)
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.30f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(12.dp), tint = fg)
            Text(
                text = label,
                color = fg,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
fun BorrowActionCard(
    eligibility: BorrowEligibility,
    ownerIsPrivate: Boolean,
    loadingStatus: Boolean,
    actionBusy: Boolean,
    followBusy: Boolean,
    onRequestBorrowClick: () -> Unit,
    onWithdrawClick: (BorrowRequestData) -> Unit,
    onFollowOwnerClick: () -> Unit
) {
    val lang = LocalAppLanguage.current
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val accent = DressKitStyle.accentColor()

    when (eligibility) {
        BorrowEligibility.HiddenSelf,
        BorrowEligibility.HiddenBlocked -> Unit

        BorrowEligibility.WishlistItem -> {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = DressKitStyle.secondarySurface(),
                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = secondaryInk,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = localizedText(
                            lang,
                            "Bu parça arkadaşının istek listesinde",
                            "This piece is on your friend's wishlist"
                        ),
                        color = secondaryInk,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        is BorrowEligibility.NotMutualFriend -> {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = DressKitStyle.secondarySurface(),
                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(DressKitStyle.accentSoft()),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = localizedText(
                                lang,
                                "Ödünç isteği gönderebilmek için karşılıklı arkadaş olmalısınız. Birbirinizi takip ettikten sonra bu parçayı isteyebilirsin.",
                                "You need to be mutual friends to send a borrow request. Follow each other first to request this piece."
                            ),
                            color = primaryInk,
                            style = MaterialTheme.typography.bodySmall,
                            lineHeight = 18.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    when {
                        eligibility.myFollowStatus == "pending" -> {
                            OutlinedButton(
                                onClick = {},
                                enabled = false,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = localizedText(lang, "Takip İsteği Gönderildi", "Follow Request Sent"),
                                    fontSize = 12.5.sp
                                )
                            }
                        }
                        eligibility.myFollowStatus != "accepted" -> {
                            val btnText = when {
                                eligibility.ownerFollowsMeStatus == "accepted" ->
                                    localizedText(lang, "Geri Takip Et", "Follow Back")
                                ownerIsPrivate ->
                                    localizedText(lang, "Takip İsteği Gönder", "Request Follow")
                                else ->
                                    localizedText(lang, "Takip Et", "Follow")
                            }
                            Button(
                                onClick = onFollowOwnerClick,
                                enabled = !followBusy,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = DressKitStyle.buttonBg(),
                                    contentColor = DressKitStyle.buttonFg()
                                )
                            ) {
                                if (followBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = DressKitStyle.buttonFg()
                                    )
                                } else {
                                    Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(btnText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }
                        else -> {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = DressKitStyle.cardSurface(),
                                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = localizedText(
                                        lang,
                                        "Sen takip ediyorsun · Karşılıklı takip bekleniyor",
                                        "You are following · Waiting for follow back"
                                    ),
                                    color = secondaryInk,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        is BorrowEligibility.ActiveAccepted -> {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = BorrowSuccessBg,
                border = BorderStroke(1.dp, BorrowSuccessGreen.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = BorrowSuccessGreen,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = localizedText(lang, "Ödünç Onaylandı", "Borrow Approved"),
                            color = BorrowSuccessGreen,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp
                        )
                        val dur = BorrowDurationPreset.formatDurationLabel(eligibility.request.durationLabel, lang)
                        if (dur.isNotBlank()) {
                            Text(
                                text = localizedText(lang, "Süre: $dur", "Duration: $dur"),
                                color = primaryInk,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        is BorrowEligibility.ActivePending -> {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = BorrowPendingBg,
                border = BorderStroke(1.dp, BorrowPendingAmber.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            tint = BorrowPendingAmber,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = localizedText(
                                lang,
                                "Ödünç İsteği Gönderildi • Yanıt Bekleniyor",
                                "Borrow Request Sent • Awaiting Response"
                            ),
                            color = primaryInk,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedButton(
                        onClick = { onWithdrawClick(eligibility.request) },
                        enabled = !actionBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DressKitStyle.borderColor())
                    ) {
                        if (actionBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = primaryInk)
                        } else {
                            Text(
                                text = localizedText(lang, "İsteği Geri Çek", "Withdraw Request"),
                                color = primaryInk,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }
            }
        }

        BorrowEligibility.CanRequest -> {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = DressKitStyle.secondarySurface(),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onRequestBorrowClick,
                        enabled = !loadingStatus && !actionBusy,
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent,
                            contentColor = Color.White
                        )
                    ) {
                        if (loadingStatus) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = null,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = localizedText(lang, "Ödünç İste", "Request to Borrow"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BorrowConfirmDialog(
    sc: ShowcaseItemData,
    ownerHeader: PublicProfileHeader,
    submitting: Boolean,
    onConfirm: (durationLabel: String, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    val lang = LocalAppLanguage.current
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val accent = DressKitStyle.accentColor()
    var selectedDuration by remember { mutableStateOf(BorrowDurationPreset.FLEXIBLE) }
    var noteText by remember { mutableStateOf("") }
    val thumbBmp = remember(sc.photoBase64) {
        if (sc.photoBase64.isNotBlank()) SocialProfileService.decodeDataUrlToBitmap(sc.photoBase64)?.asImageBitmap() else null
    }
    val ownerHandle = ownerHeader.username.ifBlank { ownerHeader.displayName.ifBlank { "arkadasin" } }

    Dialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            shape = RoundedCornerShape(22.dp),
            color = DressKitStyle.cardSurface(),
            border = BorderStroke(1.dp, DressKitStyle.borderColor())
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(DressKitStyle.accentSoft()),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.SwapHoriz, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                        }
                        Text(
                            text = localizedText(lang, "Ödünç İsteği Gönder", "Send Borrow Request"),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = primaryInk
                        )
                    }
                    IconButton(onClick = { if (!submitting) onDismiss() }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = localizedText(lang, "Kapat", "Close"), tint = secondaryInk)
                    }
                }

                // Garment & friend preview card
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = DressKitStyle.secondarySurface(),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(DressKitStyle.photoBoxSurface()),
                            contentAlignment = Alignment.Center
                        ) {
                            if (thumbBmp != null) {
                                Image(
                                    bitmap = thumbBmp,
                                    contentDescription = sc.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                Icon(Icons.Rounded.SwapHoriz, contentDescription = null, tint = secondaryInk, modifier = Modifier.size(22.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = sc.name,
                                color = primaryInk,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "@$ownerHandle",
                                color = accent,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                Text(
                    text = BorrowRequestService.formatConfirmPrompt(ownerHandle, sc.name, lang),
                    color = primaryInk,
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 20.sp
                )

                // Duration pills
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = localizedText(lang, "Süre (isteğe bağlı)", "Duration (optional)"),
                        color = secondaryInk,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BorrowDurationPreset.entries.forEach { preset ->
                            val isSelected = selectedDuration == preset
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (isSelected) accent else DressKitStyle.secondarySurface(),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) accent else DressKitStyle.borderColor()
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(enabled = !submitting) { selectedDuration = preset }
                            ) {
                                Text(
                                    text = preset.display(lang),
                                    color = if (isSelected) Color.White else primaryInk,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }

                // Note input
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { if (it.length <= BorrowRequestService.MAX_NOTE_CHARS) noteText = it },
                        enabled = !submitting,
                        placeholder = {
                            Text(
                                text = localizedText(lang, "Kısa bir not ekle (isteğe bağlı)...", "Add a short note (optional)..."),
                                color = secondaryInk,
                                fontSize = 13.sp
                            )
                        },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accent,
                            unfocusedBorderColor = DressKitStyle.borderColor(),
                            focusedTextColor = primaryInk,
                            unfocusedTextColor = primaryInk
                        )
                    )
                    Text(
                        text = "${noteText.length}/${BorrowRequestService.MAX_NOTE_CHARS}",
                        color = secondaryInk,
                        fontSize = 11.sp,
                        modifier = Modifier.align(Alignment.End)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !submitting,
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(localizedText(lang, "Vazgeç", "Cancel"), color = primaryInk, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = { onConfirm(selectedDuration.storedValue, noteText.trim()) },
                        enabled = !submitting,
                        modifier = Modifier.weight(1.2f).height(44.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White)
                    ) {
                        if (submitting) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Text(localizedText(lang, "İsteği Gönder", "Send Request"), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BorrowNotificationCard(
    notif: SocialNotificationData,
    liveRequest: BorrowRequestData?,
    relTimeText: String,
    isBusy: Boolean,
    onAvatarClick: () -> Unit,
    onCardClick: () -> Unit,
    onRespond: (accept: Boolean) -> Unit
) {
    val lang = LocalAppLanguage.current
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val accent = DressKitStyle.accentColor()
    val actor = notif.fromUsername.takeIf { it.isNotBlank() }?.let { "@$it" }
        ?: notif.fromDisplayName.ifBlank { localizedText(lang, "Kullanıcı", "User") }
    val itemName = liveRequest?.itemName?.ifBlank { null }
        ?: BorrowRequestService.extractItemNameFromPreview(notif.previewText)
    val thumbData = liveRequest?.itemThumb.orEmpty()
    val thumbBmp = remember(thumbData) {
        if (thumbData.isNotBlank()) SocialProfileService.decodeDataUrlToBitmap(thumbData)?.asImageBitmap() else null
    }
    val msg = BorrowRequestService.formatNotificationCardMessage(notif.type, actor, itemName, lang)
    val durationText = BorrowDurationPreset.formatDurationLabel(liveRequest?.durationLabel.orEmpty(), lang)
    val noteText = liveRequest?.note.orEmpty().trim()
    val isIncomingReq = notif.type == "borrow_request"
    val currentStatus = liveRequest?.status ?: when (notif.type) {
        "borrow_accepted" -> BorrowStatus.ACCEPTED
        "borrow_declined" -> BorrowStatus.DECLINED
        else -> BorrowStatus.PENDING
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (!notif.read) DressKitStyle.secondarySurface() else DressKitStyle.cardSurface(),
        border = BorderStroke(
            1.dp,
            if (!notif.read) accent.copy(alpha = 0.45f) else DressKitStyle.borderColor()
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCardClick)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onAvatarClick)
                ) {
                    UserAvatarCircle(avatarBase64 = notif.fromAvatar, displayName = actor, size = 38.dp)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(msg, color = primaryInk, style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp)
                    if (isIncomingReq && (durationText.isNotBlank() || noteText.isNotBlank())) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (durationText.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = DressKitStyle.accentSoft()
                                ) {
                                    Text(
                                        text = durationText,
                                        color = accent,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (noteText.isNotBlank()) {
                                Text(
                                    text = "“$noteText”",
                                    color = secondaryInk,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                        }
                    }
                    Text(relTimeText, color = secondaryInk, fontSize = 11.sp)
                }
                if (thumbBmp != null) {
                    Image(
                        bitmap = thumbBmp,
                        contentDescription = itemName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(DressKitStyle.photoBoxSurface())
                    )
                }
                if (!notif.read) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                }
            }

            if (isIncomingReq) {
                if (currentStatus == BorrowStatus.PENDING) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onRespond(true) },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f).height(36.dp),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White)
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White)
                            } else {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(localizedText(lang, "Onayla", "Approve"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        OutlinedButton(
                            onClick = { onRespond(false) },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f).height(36.dp),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                        ) {
                            Text(localizedText(lang, "Reddet", "Decline"), color = primaryInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    BorrowStatusPill(status = currentStatus, ownerPerspective = true, lang = lang)
                }
            } else {
                BorrowStatusPill(
                    status = if (notif.type == "borrow_accepted") BorrowStatus.ACCEPTED else BorrowStatus.DECLINED,
                    ownerPerspective = false,
                    lang = lang
                )
            }
        }
    }
}

@Composable
fun DmBorrowRequestCard(
    msg: DmMessage,
    liveRequest: BorrowRequestData?,
    myUid: String,
    isBusy: Boolean,
    onZoomThumb: (String) -> Unit,
    onRespond: (accept: Boolean) -> Unit,
    onWithdraw: () -> Unit,
    onMarkReturned: () -> Unit
) {
    val lang = LocalAppLanguage.current
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val accent = DressKitStyle.accentColor()

    val (capItemName, capDuration) = remember(msg.sharedPostCaption) {
        BorrowRequestService.parseBorrowRequestCaption(msg.sharedPostCaption)
    }
    val itemName = liveRequest?.itemName?.ifBlank { null } ?: capItemName.ifBlank { localizedText(lang, "Parça", "Piece") }
    val durationDisplay = BorrowDurationPreset.formatDurationLabel(
        liveRequest?.durationLabel?.ifBlank { null } ?: capDuration,
        lang
    )
    val thumbData = liveRequest?.itemThumb?.ifBlank { null } ?: msg.sharedPostThumb
    val thumbBmp = remember(thumbData) {
        if (thumbData.isNotBlank()) SocialProfileService.decodeDataUrlToBitmap(thumbData)?.asImageBitmap() else null
    }
    val ownerUid = liveRequest?.ownerUid?.ifBlank { null } ?: msg.sharedPostOwnerUid
    val requesterUid = liveRequest?.requesterUid?.ifBlank { null } ?: msg.senderUid
    val isOwner = myUid.isNotBlank() && myUid == ownerUid
    val isRequester = myUid.isNotBlank() && myUid == requesterUid
    val status = liveRequest?.status ?: BorrowStatus.PENDING
    val defaultAutoText = "\"$itemName\" parçasını ödünç almak istiyor."
    val customNote = liveRequest?.note?.trim()?.ifBlank { null }
        ?: msg.text.trim().takeIf { it.isNotBlank() && it != defaultAutoText }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = DressKitStyle.cardSurface(),
        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Rounded.SwapHoriz, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                    Text(
                        text = localizedText(lang, "Ödünç İsteği", "Borrow Request"),
                        color = accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (!(isOwner && status == BorrowStatus.PENDING)) {
                    BorrowStatusPill(status = status, ownerPerspective = isOwner, lang = lang)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (thumbBmp != null) {
                    Image(
                        bitmap = thumbBmp,
                        contentDescription = itemName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(DressKitStyle.photoBoxSurface())
                            .clickable { onZoomThumb(thumbData) }
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = itemName,
                        color = primaryInk,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (durationDisplay.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = DressKitStyle.secondarySurface(),
                            border = BorderStroke(1.dp, DressKitStyle.borderColor())
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Outlined.Schedule, contentDescription = null, modifier = Modifier.size(11.dp), tint = secondaryInk)
                                Text(durationDisplay, color = secondaryInk, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }

            if (!customNote.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = DressKitStyle.secondarySurface(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = customNote,
                        color = primaryInk,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                    )
                }
            }

            // Interactive action row
            when {
                isOwner && status == BorrowStatus.PENDING -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onRespond(true) },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f).height(34.dp),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White)
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White)
                            } else {
                                Text(localizedText(lang, "Onayla", "Approve"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        OutlinedButton(
                            onClick = { onRespond(false) },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f).height(34.dp),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Text(localizedText(lang, "Reddet", "Decline"), color = primaryInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                isRequester && status == BorrowStatus.PENDING -> {
                    OutlinedButton(
                        onClick = onWithdraw,
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth().height(32.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = primaryInk)
                        } else {
                            Text(localizedText(lang, "Geri Çek", "Withdraw"), color = primaryInk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                isOwner && status == BorrowStatus.ACCEPTED -> {
                    OutlinedButton(
                        onClick = onMarkReturned,
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth().height(32.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = primaryInk)
                        } else {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp), tint = BorrowReturnedTeal)
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(localizedText(lang, "İade Edildi", "Mark Returned"), color = primaryInk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DmBorrowResponseCard(
    msg: DmMessage,
    onZoomThumb: (String) -> Unit
) {
    val lang = LocalAppLanguage.current
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val parsed = remember(msg.sharedPostCaption) {
        BorrowRequestService.parseBorrowResponseCaption(msg.sharedPostCaption)
    }
    val itemName = parsed.itemName.ifBlank { localizedText(lang, "Parça", "Piece") }
    val thumbBmp = remember(msg.sharedPostThumb) {
        if (msg.sharedPostThumb.isNotBlank()) SocialProfileService.decodeDataUrlToBitmap(msg.sharedPostThumb)?.asImageBitmap() else null
    }
    val statusBorder = if (parsed.accepted) BorrowSuccessGreen.copy(alpha = 0.35f) else BorrowDeclinedRed.copy(alpha = 0.30f)
    val summaryText = if (parsed.accepted) {
        localizedText(
            lang,
            "\"$itemName\" için ödünç alma isteğini onayladı.",
            "Approved the borrow request for \"$itemName\"."
        )
    } else {
        localizedText(
            lang,
            "\"$itemName\" için ödünç alma isteğini reddetti.",
            "Declined the borrow request for \"$itemName\"."
        )
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = DressKitStyle.cardSurface(),
        border = BorderStroke(1.dp, statusBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (thumbBmp != null) {
                    Image(
                        bitmap = thumbBmp,
                        contentDescription = itemName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(DressKitStyle.photoBoxSurface())
                            .clickable { onZoomThumb(msg.sharedPostThumb) }
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = itemName,
                        color = primaryInk,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    BorrowStatusPill(
                        status = if (parsed.accepted) BorrowStatus.ACCEPTED else BorrowStatus.DECLINED,
                        ownerPerspective = false,
                        lang = lang
                    )
                }
            }
            Text(
                text = summaryText,
                color = secondaryInk,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
    }
}
