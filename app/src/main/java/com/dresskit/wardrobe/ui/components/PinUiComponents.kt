package com.dresskit.wardrobe.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.CommentPinData
import com.dresskit.wardrobe.model.CommentSortMode
import com.dresskit.wardrobe.model.DmPinnedMessage
import com.dresskit.wardrobe.model.PinDurationOption
import com.dresskit.wardrobe.model.PinTimeUtils
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.theme.DressKitStyle

@Composable
fun CommentSortSegmentedBar(
    sortMode: CommentSortMode,
    lang: AppLanguage,
    onSelectMode: (CommentSortMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val accent = DressKitStyle.accentColor()
    val isDark = DressKitStyle.isDark()

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = DressKitStyle.secondarySurface(),
        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CommentSortMode.entries.forEach { mode ->
                val selected = sortMode == mode
                val icon = when (mode) {
                    CommentSortMode.NEWEST -> Icons.Outlined.Schedule
                    CommentSortMode.POPULAR -> Icons.Outlined.LocalFireDepartment
                }
                val bgColor = if (selected) {
                    if (isDark) DressKitStyle.cardSurface() else DressKitStyle.cardSurface()
                } else {
                    DressKitStyle.secondarySurface().copy(alpha = 0f)
                }
                val borderColor = if (selected) {
                    if (isDark) accent.copy(alpha = 0.42f) else DressKitStyle.borderColor()
                } else {
                    DressKitStyle.borderColor().copy(alpha = 0f)
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = bgColor,
                    border = if (selected) BorderStroke(1.dp, borderColor) else null,
                    shadowElevation = if (selected && !isDark) 1.5.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onSelectMode(mode) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (selected) accent else secondaryInk,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = mode.display(lang),
                            color = if (selected) primaryInk else secondaryInk,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PinnedCommentRibbon(
    pin: CommentPinData,
    lang: AppLanguage,
    nowMs: Long,
    modifier: Modifier = Modifier
) {
    val accent = DressKitStyle.accentColor()
    val remaining = remember(pin.expiresAtMs, lang, nowMs) {
        if (pin.expiresAtMs > 0L) PinTimeUtils.formatRemainingLabel(pin.expiresAtMs, lang, nowMs, compact = false) else ""
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.PushPin,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(12.5.dp)
        )
        Text(
            text = localizedText(lang, "Sabitlenmiş Yorum", "Pinned Comment"),
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (remaining.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = accent.copy(alpha = 0.13f),
                border = BorderStroke(0.75.dp, accent.copy(alpha = 0.30f))
            ) {
                Text(
                    text = remaining,
                    color = accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp)
                )
            }
        }
    }
}

@Composable
fun PinDurationPickerDialog(
    title: String,
    previewAuthor: String,
    previewText: String,
    infoNote: String? = null,
    initialDurationKey: String = PinDurationOption.PERMANENT.key,
    busy: Boolean = false,
    lang: AppLanguage,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val accent = DressKitStyle.accentColor()
    var selectedKey by remember(initialDurationKey) {
        mutableStateOf(
            PinDurationOption.fromKey(initialDurationKey)?.key ?: PinDurationOption.PERMANENT.key
        )
    }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { if (!busy) onDismiss() }
                )
                .padding(horizontal = 16.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = DressKitStyle.cardSurface(),
                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                shadowElevation = 14.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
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
                                imageVector = Icons.Filled.PushPin,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = title,
                            color = primaryInk,
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { if (!busy) onDismiss() },
                            enabled = !busy,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = localizedText(lang, "Kapat", "Close"),
                                tint = secondaryInk,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    if (previewText.isNotBlank() || previewAuthor.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = DressKitStyle.secondarySurface(),
                            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                if (previewAuthor.isNotBlank()) {
                                    Text(
                                        text = previewAuthor,
                                        color = accent,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (previewText.isNotBlank()) {
                                    Text(
                                        text = previewText,
                                        color = primaryInk,
                                        fontSize = 12.5.sp,
                                        lineHeight = 17.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = localizedText(lang, "Sabitleme Süresi", "Pin Duration"),
                        color = secondaryInk,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )

                    val rows = remember { PinDurationOption.entries.chunked(2) }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rows.forEach { rowOpts ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowOpts.forEach { opt ->
                                    val selected = selectedKey == opt.key
                                    val optIcon = when (opt) {
                                        PinDurationOption.HOURS_24 -> Icons.Outlined.Schedule
                                        PinDurationOption.DAYS_7 -> Icons.Outlined.DateRange
                                        PinDurationOption.DAYS_30 -> Icons.Outlined.CalendarMonth
                                        PinDurationOption.PERMANENT -> Icons.Outlined.AllInclusive
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (selected) DressKitStyle.accentSoft() else DressKitStyle.secondarySurface(),
                                        border = BorderStroke(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) accent else DressKitStyle.borderColor()
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable(enabled = !busy) { selectedKey = opt.key }
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = optIcon,
                                                    contentDescription = null,
                                                    tint = if (selected) accent else secondaryInk,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                if (selected) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.CheckCircle,
                                                        contentDescription = null,
                                                        tint = accent,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = opt.display(lang),
                                                color = primaryInk,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = opt.description(lang),
                                                color = secondaryInk,
                                                fontSize = 10.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!infoNote.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(DressKitStyle.secondarySurface())
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = null,
                                tint = secondaryInk,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = infoNote,
                                color = secondaryInk,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                        ) {
                            Text(
                                text = localizedText(lang, "Vazgeç", "Cancel"),
                                color = primaryInk,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                        Button(
                            onClick = { if (!busy) onConfirm(selectedKey) },
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DressKitStyle.buttonBg(),
                                contentColor = DressKitStyle.buttonFg()
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                        ) {
                            if (busy) {
                                CircularProgressIndicator(
                                    color = DressKitStyle.buttonFg(),
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.PushPin,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = localizedText(lang, "Sabitle", "Pin"),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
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
fun DmPinnedMessagesBanner(
    activePins: List<DmPinnedMessage>,
    activeIndex: Int,
    lang: AppLanguage,
    nowMs: Long,
    onJumpToPin: (DmPinnedMessage) -> Unit,
    onOpenList: () -> Unit,
    onQuickUnpin: (DmPinnedMessage) -> Unit,
    modifier: Modifier = Modifier
) {
    if (activePins.isEmpty()) return
    val safeIdx = activeIndex.coerceIn(0, activePins.lastIndex)
    val currentPin = activePins[safeIdx]
    val accent = DressKitStyle.accentColor()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val bannerBg = DressKitStyle.accentSoft()
        .copy(alpha = if (DressKitStyle.isDark()) 0.34f else 0.48f)
        .compositeOver(DressKitStyle.cardSurface())
    val compactDuration = remember(currentPin.expiresAtMs, lang, nowMs) {
        PinTimeUtils.formatRemainingLabel(currentPin.expiresAtMs, lang, nowMs, compact = true)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Surface(
            color = bannerBg,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Segmented vertical indicator bar(s)
                if (activePins.size == 1) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(28.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(accent)
                    )
                } else {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val barH = if (activePins.size == 2) 13.dp else 8.dp
                        activePins.forEachIndexed { idx, _ ->
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(barH)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (idx == safeIdx) accent else DressKitStyle.borderColor())
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onJumpToPin(currentPin) }
                        .padding(vertical = 1.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PushPin,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(12.5.dp)
                        )
                        Text(
                            text = if (activePins.size > 1) {
                                localizedText(
                                    lang,
                                    "Sabitlenen Mesaj · ${safeIdx + 1}/${activePins.size}",
                                    "Pinned Message · ${safeIdx + 1}/${activePins.size}"
                                )
                            } else {
                                localizedText(lang, "Sabitlenen Mesaj", "Pinned Message")
                            },
                            color = accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (compactDuration.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = accent.copy(alpha = 0.14f),
                                border = BorderStroke(0.75.dp, accent.copy(alpha = 0.28f))
                            ) {
                                Text(
                                    text = compactDuration,
                                    color = accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = currentPin.previewText,
                        color = primaryInk,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (activePins.size > 1) {
                    IconButton(
                        onClick = onOpenList,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.UnfoldMore,
                            contentDescription = localizedText(lang, "Tüm sabitlenen mesajlar", "All pinned messages"),
                            tint = secondaryInk,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                } else {
                    IconButton(
                        onClick = { onQuickUnpin(currentPin) },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = localizedText(lang, "Sabitlemeyi Kaldır", "Unpin"),
                            tint = secondaryInk,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = DressKitStyle.borderColor())
    }
}

@Composable
fun DmPinnedMessagesListSheet(
    activePins: List<DmPinnedMessage>,
    lang: AppLanguage,
    nowMs: Long,
    unpinningMsgId: String? = null,
    onJumpToPin: (DmPinnedMessage) -> Unit,
    onUnpin: (DmPinnedMessage) -> Unit,
    onDismiss: () -> Unit
) {
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val accent = DressKitStyle.accentColor()
    val dangerInk = DressKitStyle.dangerColor()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.36f))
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
            shadowElevation = 14.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .heightIn(max = 520.dp)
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.PushPin,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = localizedText(
                            lang,
                            "Sabitlenen Mesajlar (${activePins.size}/${PinTimeUtils.MAX_DM_ACTIVE_PINS})",
                            "Pinned Messages (${activePins.size}/${PinTimeUtils.MAX_DM_ACTIVE_PINS})"
                        ),
                        color = primaryInk,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = localizedText(lang, "Kapat", "Close"),
                            tint = secondaryInk,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                HorizontalDivider(color = DressKitStyle.borderColor())

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(activePins, key = { it.pinId }) { pin ->
                        val remLabel = remember(pin.expiresAtMs, lang, nowMs) {
                            PinTimeUtils.formatRemainingLabel(pin.expiresAtMs, lang, nowMs, compact = false)
                        }
                        val isBusy = unpinningMsgId == pin.msgId
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = DressKitStyle.secondarySurface(),
                            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = pin.previewText,
                                    color = primaryInk,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = localizedText(
                                            lang,
                                            "Sabitleyen: ${pin.pinnedByName}",
                                            "Pinned by ${pin.pinnedByName}"
                                        ),
                                        color = secondaryInk,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (remLabel.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = accent.copy(alpha = 0.13f),
                                            border = BorderStroke(0.75.dp, accent.copy(alpha = 0.28f))
                                        ) {
                                            Text(
                                                text = remLabel,
                                                color = accent,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = DressKitStyle.accentSoft(),
                                        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable(enabled = !isBusy) { onJumpToPin(pin) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.NorthEast,
                                                contentDescription = null,
                                                tint = accent,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = localizedText(lang, "Mesaja Git", "Go to Message"),
                                                color = accent,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = DressKitStyle.cardSurface(),
                                        border = BorderStroke(1.dp, dangerInk.copy(alpha = 0.45f)),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable(enabled = !isBusy) { onUnpin(pin) }
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isBusy) {
                                                CircularProgressIndicator(
                                                    color = dangerInk,
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            } else {
                                                Text(
                                                    text = localizedText(lang, "Kaldır", "Unpin"),
                                                    color = dangerInk,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
