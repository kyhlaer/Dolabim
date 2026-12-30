package com.dresskit.wardrobe.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dresskit.wardrobe.ui.theme.DressKitStyle

/**
 * Exact 1:1 Web/PWA `.post-dropdown-menu` & `.post-dropdown-item` layout specifications
 * mirrored from `docs/css/styles.css`.
 */
object SocialMenuSpec {
    const val MENU_CORNER_DP: Float = 14f
    const val ITEM_CORNER_DP: Float = 10f
    const val MIN_WIDTH_DP: Float = 215f
    const val CONTAINER_HORIZONTAL_PADDING_DP: Float = 6f
    const val ITEM_GAP_DP: Float = 2f
    const val ITEM_HORIZONTAL_PADDING_DP: Float = 12f
    const val ITEM_VERTICAL_PADDING_DP: Float = 11f
    const val ICON_SIZE_DP: Float = 18f
    const val ICON_TEXT_GAP_DP: Float = 12f
    const val BORDER_WIDTH_DP: Float = 1f
    const val SHADOW_ELEVATION_DP: Float = 12f
    const val DISABLED_ALPHA: Float = 0.45f
}

/**
 * Exact 1:1 Compose `ImageVector` translations of the SVG path data in `docs/js/icons.js`
 * (`viewBox="0 0 24 24"`, `fill="currentColor"`).
 */
object PwaIcons {

    private fun buildFilledIcon(name: String, pathData: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = addPathNodes(pathData),
            pathFillType = PathFillType.NonZero,
            fill = SolidColor(Color.Black)
        ).build()

    val Reply: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaReplyIcon",
            pathData = "M10 9V5l-7 7 7 7v-4.1c5 0 8.5 1.6 11 5.1-1-5-4-10-11-11z"
        )
    }

    val Send: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaSendIcon",
            pathData = "M2.01 21L23 12 2.01 3 2 10l15 2-15 2z"
        )
    }

    val Flag: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaFlagIcon",
            pathData = "M14.4 6 14 4H5v17h2v-7h5.6l.4 2h7V6h-5.6zm3.6 8h-3.36l-.4-2H7V6h5.36l.4 2H18v6z"
        )
    }

    val Edit: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaEditIcon",
            pathData = "M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a.996.996 0 0 0 0-1.41l-2.34-2.34a.996.996 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z"
        )
    }

    val DeleteOutline: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaDeleteOutlineIcon",
            pathData = "M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM8 9h8v10H8V9zm7.5-5l-1-1h-5l-1 1H5v2h14V4h-3.5z"
        )
    }

    val Block: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaBlockIcon",
            pathData = "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zM4 12c0-4.42 3.58-8 8-8 1.85 0 3.55.63 4.9 1.69L5.69 16.9C4.63 15.55 4 13.85 4 12zm8 8c-1.85 0-3.55-.63-4.9-1.69L18.31 7.1C19.37 8.45 20 10.15 20 12c0 4.42-3.58 8-8 8z"
        )
    }

    val Person: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaPersonIcon",
            pathData = "M12 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z"
        )
    }

    val VolumeOff: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaVolumeOffIcon",
            pathData = "M16.5 12c0-1.77-1.02-3.29-2.5-4.03v2.21l2.45 2.45c.03-.2.05-.41.05-.63zm2.5 0c0 .94-.2 1.82-.54 2.64l1.51 1.51C20.63 14.91 21 13.5 21 12c0-4.28-2.99-7.86-7-8.77v2.06c2.89.86 5 3.54 5 6.71zM4.27 3L3 4.27 7.73 9H3v6h4l5 5v-6.73l4.25 4.25c-.67.52-1.42.93-2.25 1.18v2.06c1.38-.31 2.63-.95 3.69-1.81L19.73 21 21 19.73l-9-9L4.27 3zM12 4L9.91 6.09 12 8.18V4z"
        )
    }

    val VolumeUp: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaVolumeUpIcon",
            pathData = "M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z"
        )
    }

    val Close: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaCloseIcon",
            pathData = "M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z"
        )
    }

    val CheckCircle: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaCheckCircleIcon",
            pathData = "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8zm4.59-12.42L10 14.17l-2.59-2.58L6 13l4 4 8-8z"
        )
    }

    val Shield: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaShieldIcon",
            pathData = "M12 2 4 5v6.09c0 5.05 3.41 9.76 8 10.91 4.59-1.15 8-5.86 8-10.91V5l-8-3zm6 9.09c0 4-2.55 7.7-6 8.83-3.45-1.13-6-4.82-6-8.83V6.31l6-2.25 6 2.25v4.78z"
        )
    }

    val Warning: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaWarningIcon",
            pathData = "M12 5.99L19.53 19H4.47L12 5.99M12 2L1 21h22L12 2zm1 14h-2v2h2v-2zm0-6h-2v4h2v-4z"
        )
    }

    val MoreVert: ImageVector by lazy {
        buildFilledIcon(
            name = "PwaMoreVertIcon",
            pathData = "M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z"
        )
    }

    fun allMenuAndSafetyIcons(): List<ImageVector> = listOf(
        Reply,
        Send,
        Flag,
        Edit,
        DeleteOutline,
        Block,
        Person,
        VolumeOff,
        VolumeUp,
        Close,
        CheckCircle,
        Shield,
        Warning,
        MoreVert
    )
}

val PwaReplyIcon: ImageVector get() = PwaIcons.Reply
val PwaSendIcon: ImageVector get() = PwaIcons.Send
val PwaFlagIcon: ImageVector get() = PwaIcons.Flag
val PwaEditIcon: ImageVector get() = PwaIcons.Edit
val PwaDeleteOutlineIcon: ImageVector get() = PwaIcons.DeleteOutline
val PwaBlockIcon: ImageVector get() = PwaIcons.Block
val PwaPersonIcon: ImageVector get() = PwaIcons.Person
val PwaVolumeOffIcon: ImageVector get() = PwaIcons.VolumeOff
val PwaVolumeUpIcon: ImageVector get() = PwaIcons.VolumeUp
val PwaCloseIcon: ImageVector get() = PwaIcons.Close
val PwaCheckCircleIcon: ImageVector get() = PwaIcons.CheckCircle
val PwaShieldIcon: ImageVector get() = PwaIcons.Shield
val PwaWarningIcon: ImageVector get() = PwaIcons.Warning
val PwaMoreVertIcon: ImageVector get() = PwaIcons.MoreVert

data class SocialOverflowMenuItem(
    val label: String,
    val icon: ImageVector,
    val isDanger: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

/**
 * Shared soft-cornered social 3-dot dropdown menu matching Web/PWA `.post-dropdown-menu` 1:1
 * across social feed posts, own posts, profile/comment actions, and DM chat header menus.
 */
@Composable
fun SocialOverflowMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<SocialOverflowMenuItem>,
    modifier: Modifier = Modifier
) {
    val primaryInk = DressKitStyle.primaryInk()
    val dangerInk = DressKitStyle.dangerColor()
    val cardSurface = DressKitStyle.cardSurface()
    val borderColor = DressKitStyle.borderColor()

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.widthIn(min = SocialMenuSpec.MIN_WIDTH_DP.dp),
        shape = RoundedCornerShape(SocialMenuSpec.MENU_CORNER_DP.dp),
        containerColor = cardSurface,
        tonalElevation = 0.dp,
        shadowElevation = SocialMenuSpec.SHADOW_ELEVATION_DP.dp,
        border = BorderStroke(SocialMenuSpec.BORDER_WIDTH_DP.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = SocialMenuSpec.CONTAINER_HORIZONTAL_PADDING_DP.dp),
            verticalArrangement = Arrangement.spacedBy(SocialMenuSpec.ITEM_GAP_DP.dp)
        ) {
            items.forEach { item ->
                val baseColor = if (item.isDanger) dangerInk else primaryInk
                val tintColor = if (item.enabled) baseColor else baseColor.copy(alpha = SocialMenuSpec.DISABLED_ALPHA)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(SocialMenuSpec.ITEM_CORNER_DP.dp))
                        .clickable(enabled = item.enabled) {
                            onDismissRequest()
                            item.onClick()
                        }
                        .padding(
                            horizontal = SocialMenuSpec.ITEM_HORIZONTAL_PADDING_DP.dp,
                            vertical = SocialMenuSpec.ITEM_VERTICAL_PADDING_DP.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        tint = tintColor,
                        modifier = Modifier.size(SocialMenuSpec.ICON_SIZE_DP.dp)
                    )
                    Spacer(modifier = Modifier.width(SocialMenuSpec.ICON_TEXT_GAP_DP.dp))
                    Text(
                        text = item.label,
                        color = tintColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
