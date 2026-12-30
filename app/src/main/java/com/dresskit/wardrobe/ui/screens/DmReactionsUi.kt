package com.dresskit.wardrobe.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dresskit.wardrobe.model.DmMessage
import com.dresskit.wardrobe.model.DmMessageReaction
import com.dresskit.wardrobe.model.DmMessageReactionSummary
import com.dresskit.wardrobe.model.LocalProfileConfig
import com.dresskit.wardrobe.model.PublicProfileHeader
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import com.dresskit.wardrobe.ui.theme.LocalAppLanguage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal data class DmReactionAnchor(
    val message: DmMessage,
    val isMine: Boolean,
    val bubbleBoundsInRoot: Rect?
)

@Composable
internal fun DmReactionPill(
    emoji: String,
    count: Int,
    isMine: Boolean,
    chatBgColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = DressKitStyle.isDark()
    val accent = DressKitStyle.accentColor()
    val containerColor = when {
        isMine && isDark -> Color(0xFF2D2421)
        isMine -> Color(0xFFFBF2EE)
        isDark -> Color(0xFF232221)
        else -> Color(0xFFFFFFFF)
    }
    val borderColor = when {
        isMine -> accent.copy(alpha = 0.45f)
        isDark -> Color.White.copy(alpha = 0.10f)
        else -> Color.Black.copy(alpha = 0.08f)
    }
    val hasCount = count > 1

    Box(
        modifier = modifier
            .background(chatBgColor, CircleShape)
            .padding(2.dp)
    ) {
        Box(
            modifier = Modifier
                .height(22.dp)
                .widthIn(min = 26.dp)
                .clip(CircleShape)
                .background(containerColor, CircleShape)
                .border(1.dp, borderColor, CircleShape)
                .clickable(onClick = onClick)
                .padding(horizontal = if (hasCount) 7.dp else 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally)
            ) {
                Text(
                    text = emoji,
                    fontSize = 13.sp,
                    lineHeight = 13.sp,
                    maxLines = 1
                )
                if (hasCount) {
                    Text(
                        text = count.toString(),
                        color = DressKitStyle.primaryInk(),
                        fontSize = 11.sp,
                        lineHeight = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
internal fun DmReactionRow(
    summary: DmMessageReactionSummary,
    isMine: Boolean,
    chatBgColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .padding(
                start = if (isMine) 0.dp else 10.dp,
                end = if (isMine) 10.dp else 0.dp
            )
            .offset(y = (-8).dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, if (isMine) Alignment.End else Alignment.Start),
        verticalAlignment = Alignment.CenterVertically
    ) {
        summary.groups.forEach { group ->
            DmReactionPill(
                emoji = group.emoji,
                count = group.count,
                isMine = group.includesMe,
                chatBgColor = chatBgColor,
                onClick = onClick
            )
        }
    }
}

@Composable
internal fun DmDoubleTapHeartOverlay(
    triggerKey: Long,
    modifier: Modifier = Modifier
) {
    val scale = remember(triggerKey) { Animatable(0.35f) }
    val alpha = remember(triggerKey) { Animatable(0f) }
    val offsetY = remember(triggerKey) { Animatable(6f) }

    LaunchedEffect(triggerKey) {
        launch {
            alpha.animateTo(1f, tween(90))
            delay(280L)
            alpha.animateTo(0f, tween(210, easing = FastOutLinearInEasing))
        }
        launch {
            scale.animateTo(
                targetValue = 1.22f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
            scale.animateTo(0.95f, tween(180))
        }
        launch {
            offsetY.animateTo(-14f, tween(560))
        }
    }

    Box(
        modifier = modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
            this.alpha = alpha.value
            translationY = offsetY.value
        },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = DmMessageReaction.DEFAULT_DOUBLE_TAP_EMOJI,
            fontSize = 34.sp
        )
    }
}

@Composable
internal fun DmReactionActionOverlay(
    anchor: DmReactionAnchor,
    myEmoji: String?,
    canReact: Boolean,
    isPinned: Boolean = false,
    onSelectEmoji: (String) -> Unit,
    onCopyText: (() -> Unit)?,
    onEditMessage: (() -> Unit)?,
    onPinMessage: (() -> Unit)? = null,
    onUnpinMessage: (() -> Unit)? = null,
    onReportMessage: (() -> Unit)? = null,
    onDeleteMessage: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val lang = LocalAppLanguage.current
    val primaryInk = DressKitStyle.primaryInk()
    val dangerInk = DressKitStyle.dangerColor()
    val accent = DressKitStyle.accentColor()
    val density = LocalDensity.current

    var expandedPicker by remember(anchor.message.msgId) { mutableStateOf(false) }
    var visible by remember(anchor.message.msgId) { mutableStateOf(false) }
    LaunchedEffect(anchor.message.msgId) { visible = true }

    val hasAnyAction = onCopyText != null || onEditMessage != null || onPinMessage != null || onUnpinMessage != null || onReportMessage != null || onDeleteMessage != null
    val extendedSelected = myEmoji != null && myEmoji in DmMessageReaction.EXTENDED_EMOJIS

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.28f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
    ) {
        val containerHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val estimatedMenuHeightDp =
            (if (canReact) 58 else 0) +
                (if (canReact && expandedPicker) 108 else 0) +
                (if (hasAnyAction) {
                    val count = listOfNotNull(onCopyText, onEditMessage, onPinMessage, onUnpinMessage, onReportMessage, onDeleteMessage).size
                    12 + count * 46
                } else 0)
        val estimatedMenuHeightPx = with(density) { estimatedMenuHeightDp.dp.toPx() }
        val marginPx = with(density) { 12.dp.toPx() }
        val gapPx = with(density) { 10.dp.toPx() }

        val targetY = anchor.bubbleBoundsInRoot?.let { bounds ->
            val preferAbove = bounds.top - estimatedMenuHeightPx - gapPx
            val preferBelow = bounds.bottom + gapPx
            when {
                preferAbove >= marginPx -> preferAbove
                preferBelow + estimatedMenuHeightPx <= containerHeightPx - marginPx -> preferBelow
                else -> (containerHeightPx - estimatedMenuHeightPx) / 2f
            }.coerceIn(marginPx, (containerHeightPx - estimatedMenuHeightPx - marginPx).coerceAtLeast(marginPx))
        } ?: ((containerHeightPx - estimatedMenuHeightPx) / 2f).coerceAtLeast(marginPx)

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(130)) + scaleIn(initialScale = 0.92f, animationSpec = tween(150)),
            exit = fadeOut(tween(100)),
            modifier = Modifier
                .align(if (anchor.isMine) Alignment.TopEnd else Alignment.TopStart)
                .offset { IntOffset(0, targetY.roundToInt()) }
                .padding(horizontal = 12.dp)
        ) {
            Column(
                horizontalAlignment = if (anchor.isMine) Alignment.End else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
            ) {
                if (canReact) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = DressKitStyle.cardSurface(),
                        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                        shadowElevation = 8.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            DmMessageReaction.QUICK_EMOJIS.forEach { emoji ->
                                val selected = myEmoji == emoji
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) DressKitStyle.accentSoft() else Color.Transparent)
                                        .then(
                                            if (selected) Modifier.border(1.25.dp, accent, CircleShape)
                                            else Modifier
                                        )
                                        .clickable {
                                            onSelectEmoji(emoji)
                                            onDismiss()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(text = emoji, fontSize = 21.sp)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (expandedPicker || extendedSelected) DressKitStyle.accentSoft()
                                        else DressKitStyle.secondarySurface()
                                    )
                                    .then(
                                        if (expandedPicker || extendedSelected) Modifier.border(1.dp, accent.copy(alpha = 0.7f), CircleShape)
                                        else Modifier
                                    )
                                    .clickable { expandedPicker = !expandedPicker },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (expandedPicker) Icons.Outlined.Close else Icons.Outlined.Add,
                                    contentDescription = localizedText(lang, "Daha fazla tepki", "More reactions"),
                                    tint = if (expandedPicker || extendedSelected) accent else primaryInk,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = expandedPicker,
                        enter = fadeIn(tween(120)) + expandVertically(tween(150)),
                        exit = fadeOut(tween(100)) + shrinkVertically(tween(120))
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = DressKitStyle.cardSurface(),
                            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                            shadowElevation = 6.dp
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                DmMessageReaction.EXTENDED_EMOJIS.chunked(5).forEach { rowEmojis ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        rowEmojis.forEach { emoji ->
                                            val selected = myEmoji == emoji
                                            Box(
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(CircleShape)
                                                    .background(if (selected) DressKitStyle.accentSoft() else Color.Transparent)
                                                    .then(
                                                        if (selected) Modifier.border(1.25.dp, accent, CircleShape)
                                                        else Modifier
                                                    )
                                                    .clickable {
                                                        onSelectEmoji(emoji)
                                                        onDismiss()
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(text = emoji, fontSize = 21.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (hasAnyAction) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = DressKitStyle.cardSurface(),
                        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                        shadowElevation = 6.dp,
                        modifier = Modifier.widthIn(min = 196.dp, max = 248.dp)
                    ) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            var renderedAny = false
                            if (onCopyText != null) {
                                renderedAny = true
                                DmFloatingActionRow(
                                    icon = Icons.Outlined.ContentCopy,
                                    label = localizedText(lang, "Kopyala", "Copy"),
                                    tint = primaryInk,
                                    onClick = {
                                        onCopyText()
                                        onDismiss()
                                    }
                                )
                            }
                            if (onEditMessage != null) {
                                if (renderedAny) HorizontalDivider(color = DressKitStyle.borderColor())
                                renderedAny = true
                                DmFloatingActionRow(
                                    icon = Icons.Outlined.Edit,
                                    label = localizedText(
                                        lang,
                                        "Düzenle (${anchor.message.editRemainingMinutes()} dk)",
                                        "Edit (${anchor.message.editRemainingMinutes()}m)"
                                    ),
                                    tint = primaryInk,
                                    onClick = {
                                        onDismiss()
                                        onEditMessage()
                                    }
                                )
                            }
                            if (onPinMessage != null) {
                                if (renderedAny) HorizontalDivider(color = DressKitStyle.borderColor())
                                renderedAny = true
                                DmFloatingActionRow(
                                    icon = if (isPinned) Icons.Outlined.Schedule else Icons.Outlined.PushPin,
                                    label = if (isPinned) {
                                        localizedText(lang, "Süreyi Değiştir", "Change Duration")
                                    } else {
                                        localizedText(lang, "Sabitle", "Pin")
                                    },
                                    tint = if (isPinned) accent else primaryInk,
                                    onClick = {
                                        onDismiss()
                                        onPinMessage()
                                    }
                                )
                            }
                            if (onUnpinMessage != null) {
                                if (renderedAny) HorizontalDivider(color = DressKitStyle.borderColor())
                                renderedAny = true
                                DmFloatingActionRow(
                                    icon = Icons.Filled.PushPin,
                                    label = localizedText(lang, "Sabitlemeyi Kaldır", "Unpin"),
                                    tint = accent,
                                    onClick = {
                                        onDismiss()
                                        onUnpinMessage()
                                    }
                                )
                            }
                            if (onReportMessage != null) {
                                if (renderedAny) HorizontalDivider(color = DressKitStyle.borderColor())
                                renderedAny = true
                                DmFloatingActionRow(
                                    icon = Icons.Outlined.Flag,
                                    label = localizedText(lang, "Şikayet Et", "Report"),
                                    tint = dangerInk,
                                    onClick = {
                                        onDismiss()
                                        onReportMessage()
                                    }
                                )
                            }
                            if (onDeleteMessage != null) {
                                if (renderedAny) HorizontalDivider(color = DressKitStyle.borderColor())
                                DmFloatingActionRow(
                                    icon = Icons.Outlined.DeleteOutline,
                                    label = localizedText(lang, "Mesajı Sil", "Delete Message"),
                                    tint = dangerInk,
                                    onClick = {
                                        onDismiss()
                                        onDeleteMessage()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DmFloatingActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun DmReactionDetailsSheet(
    reactions: List<DmMessageReaction>,
    myUid: String,
    myProfile: LocalProfileConfig,
    partner: PublicProfileHeader?,
    canRemoveMine: Boolean,
    onRemoveMyReaction: (DmMessageReaction) -> Unit,
    onDismiss: () -> Unit
) {
    val lang = LocalAppLanguage.current
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val ordered = remember(reactions, myUid) {
        reactions.sortedWith(
            compareByDescending<DmMessageReaction> { it.uid == myUid }
                .thenBy { it.updatedAtMs }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.36f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
            color = DressKitStyle.cardSurface(),
            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(DressKitStyle.borderColor())
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = localizedText(
                            lang,
                            "Tepkiler (${ordered.size})",
                            "Reactions (${ordered.size})"
                        ),
                        color = primaryInk,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = localizedText(lang, "Kapat", "Close"),
                            tint = secondaryInk,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                HorizontalDivider(color = DressKitStyle.borderColor())

                ordered.forEach { reaction ->
                    val isMine = reaction.uid == myUid
                    val avatar = if (isMine) {
                        myProfile.avatarThumbBase64.ifBlank { myProfile.avatarBase64 }
                    } else {
                        partner?.avatarBase64.orEmpty()
                    }
                    val displayName = if (isMine) {
                        localizedText(lang, "Sen", "You")
                    } else {
                        partner?.displayName?.ifBlank {
                            if (!partner.username.isNullOrBlank()) "@${partner.username}" else localizedText(lang, "Kullanıcı", "User")
                        } ?: localizedText(lang, "Kullanıcı", "User")
                    }
                    val subtitle = if (isMine && canRemoveMine) {
                        localizedText(lang, "Kaldırmak için dokun", "Tap to remove")
                    } else if (!isMine && !partner?.username.isNullOrBlank()) {
                        "@${partner!!.username}"
                    } else {
                        ""
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .then(
                                if (isMine && canRemoveMine) {
                                    Modifier.clickable {
                                        onRemoveMyReaction(reaction)
                                        if (ordered.size <= 1) onDismiss()
                                    }
                                } else {
                                    Modifier
                                }
                            )
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        UserAvatarCircle(avatar, displayName, size = 36.dp)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = displayName,
                                color = primaryInk,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    color = secondaryInk,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(text = reaction.emoji, fontSize = 22.sp)
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}
