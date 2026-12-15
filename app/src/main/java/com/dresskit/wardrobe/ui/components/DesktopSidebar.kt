package com.dresskit.wardrobe.ui.components

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dresskit.wardrobe.R
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import com.dresskit.wardrobe.ui.theme.LocalAppLanguage
import com.dresskit.wardrobe.ui.theme.appStrings

@Composable
fun DesktopSidebar(
    currentPage: Int,
    collapsed: Boolean,
    onToggleCollapsed: () -> Unit,
    onTabSelected: (Int) -> Unit,
    onPrimaryCtaClick: () -> Unit,
    primaryCtaLabel: String,
    onOpenDiscover: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenSettings: () -> Unit,
    profileLabel: String,
    profileAvatarBase64: String,
    unreadActivityCount: Int,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val isEn = lang != AppLanguage.TR
    val strings = appStrings()

    val sidebarWidth by animateDpAsState(
        targetValue = if (collapsed) 72.dp else 232.dp,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "desktop_sidebar_width"
    )

    val cardBg = DressKitStyle.cardSurface()
    val borderColor = DressKitStyle.borderColor()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val secondarySurface = DressKitStyle.secondarySurface()
    val accentColor = DressKitStyle.accentColor()

    val avatarBitmap = remember(profileAvatarBase64) {
        if (profileAvatarBase64.isBlank()) null
        else runCatching {
            val clean = profileAvatarBase64.substringAfter("base64,", profileAvatarBase64)
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }

    val navItems = remember(isEn, strings) {
        listOf(
            Triple(0, strings.appTitle, Icons.Outlined.Checkroom to Icons.Filled.Checkroom),
            Triple(1, strings.tabOutfits, Icons.Outlined.Style to Icons.Filled.Style),
            Triple(2, if (isEn) "Social" else "Sosyal", Icons.Outlined.Forum to Icons.Filled.Forum),
            Triple(3, strings.tabInspiration, Icons.Outlined.Explore to Icons.Filled.Explore),
            Triple(4, strings.tabSummary, Icons.Outlined.Palette to Icons.Filled.Palette)
        )
    }

    Row(
        modifier = modifier
            .width(sidebarWidth)
            .fillMaxHeight()
            .background(cardBg)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = 12.dp, vertical = 16.dp)
        ) {
            // Top Brand Button (toggles compact rail <-> expanded sidebar)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onToggleCollapsed)
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, borderColor),
                    modifier = Modifier.size(40.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.app_logo_custom),
                        contentDescription = "Dolabım",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (!collapsed) {
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isEn) "Wardrobe" else "Dolabım",
                            color = primaryInk,
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "by Kyhlaer",
                            color = secondaryInk,
                            fontSize = 10.5.sp,
                            letterSpacing = 0.3.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(thickness = 1.dp, color = borderColor)
            Spacer(modifier = Modifier.height(12.dp))

            // Main 5 Tabs
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                navItems.forEach { (index, label, icons) ->
                    val isSelected = currentPage == index
                    DesktopNavButton(
                        label = label,
                        icon = if (isSelected) icons.second else icons.first,
                        selected = isSelected,
                        collapsed = collapsed,
                        primaryInk = primaryInk,
                        secondaryInk = secondaryInk,
                        secondarySurface = secondarySurface,
                        accentColor = accentColor,
                        onClick = { onTabSelected(index) }
                    )
                }

                // Style Discovery Shortcut
                DesktopNavButton(
                    label = if (isEn) "Style Discovery" else "Stil Keşfi",
                    icon = Icons.Filled.AutoAwesome,
                    selected = false,
                    collapsed = collapsed,
                    primaryInk = primaryInk,
                    secondaryInk = secondaryInk,
                    secondarySurface = secondarySurface,
                    accentColor = accentColor,
                    onClick = onOpenDiscover
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(thickness = 1.dp, color = borderColor)
            Spacer(modifier = Modifier.height(14.dp))

            // Primary CTA Button
            Surface(
                shape = if (collapsed) CircleShape else RoundedCornerShape(12.dp),
                color = DressKitStyle.buttonBg(),
                shadowElevation = 3.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clickable(onClick = onPrimaryCtaClick)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = if (collapsed) 0.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = primaryCtaLabel,
                        tint = DressKitStyle.buttonFg(),
                        modifier = Modifier.size(19.dp)
                    )
                    if (!collapsed) {
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = primaryCtaLabel,
                            color = DressKitStyle.buttonFg(),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Footer: Profile Chip + Appearance & Settings
            HorizontalDivider(thickness = 1.dp, color = borderColor)
            Spacer(modifier = Modifier.height(10.dp))

            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                // Profile Chip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenProfile)
                        .padding(horizontal = if (collapsed) 0.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start
                ) {
                    Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                        if (avatarBitmap != null) {
                            Image(
                                bitmap = avatarBitmap,
                                contentDescription = profileLabel,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Person,
                                contentDescription = profileLabel,
                                tint = secondaryInk,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (unreadActivityCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(accentColor)
                            )
                        }
                    }
                    if (!collapsed) {
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = profileLabel,
                            color = primaryInk,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Appearance & Settings
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenSettings)
                        .padding(horizontal = if (collapsed) 0.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = if (isEn) "Appearance & Settings" else "Görünüm & Ayarlar",
                        tint = secondaryInk,
                        modifier = Modifier.size(20.dp)
                    )
                    if (!collapsed) {
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (isEn) "Appearance & Settings" else "Görünüm & Ayarlar",
                            color = secondaryInk,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Right 1dp Divider
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(borderColor)
        )
    }
}

@Composable
private fun DesktopNavButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    collapsed: Boolean,
    primaryInk: Color,
    secondaryInk: Color,
    secondarySurface: Color,
    accentColor: Color,
    onClick: () -> Unit
) {
    val bgColor = when {
        selected && collapsed -> accentColor.copy(alpha = 0.16f)
        selected -> secondarySurface
        else -> Color.Transparent
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
    ) {
        if (selected && !collapsed) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(accentColor)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (collapsed) 0.dp else 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) accentColor else secondaryInk,
                modifier = Modifier.size(21.dp)
            )
            if (!collapsed) {
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = label,
                    color = if (selected) primaryInk else secondaryInk,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
