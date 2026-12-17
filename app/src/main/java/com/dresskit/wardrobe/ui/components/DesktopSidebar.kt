package com.dresskit.wardrobe.ui.components

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dresskit.wardrobe.R
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import com.dresskit.wardrobe.ui.theme.LocalAppLanguage
import com.dresskit.wardrobe.ui.theme.LocalWinterThemeEnabled
import com.dresskit.wardrobe.ui.theme.appStrings
import com.dresskit.wardrobe.ui.theme.stringsFor

enum class DesktopCtaAction {
    ADD_GARMENT,
    CREATE_OUTFIT,
    CREATE_SOCIAL_POST,
    STYLE_DISCOVERY
}

data class DesktopCtaSpec(
    val action: DesktopCtaAction,
    val label: String,
    val useSparkleIcon: Boolean
)

/**
 * Pure JVM helper matching Web `syncDesktopSidebar()` in `docs/js/app.js` 1:1.
 * Tab 0 (Dolabım) -> Kıyafet Ekle (+)
 * Tab 1 (Kombinler) -> Kombin Oluştur (+)
 * Tab 2 (Sosyal) -> Paylaş (+)
 * Tab 3 (Kombin İlhamı) -> Stil Keşfi (✨)
 * Tab 4 (Dolap Özeti) -> Kıyafet Ekle (+)
 */
fun resolveDesktopPrimaryCta(currentPage: Int, lang: AppLanguage): DesktopCtaSpec = when (currentPage) {
    1 -> DesktopCtaSpec(
        action = DesktopCtaAction.CREATE_OUTFIT,
        label = localizedText(
            lang,
            tr = "Kombin Oluştur",
            en = "Create Outfit",
            de = "Outfit erstellen",
            fr = "Créer une tenue",
            es = "Crear outfit",
            zh = "创建穿搭"
        ),
        useSparkleIcon = false
    )
    2 -> DesktopCtaSpec(
        action = DesktopCtaAction.CREATE_SOCIAL_POST,
        label = localizedText(
            lang,
            tr = "Paylaş",
            en = "Post",
            de = "Posten",
            fr = "Publier",
            es = "Publicar",
            zh = "发布"
        ),
        useSparkleIcon = false
    )
    3 -> DesktopCtaSpec(
        action = DesktopCtaAction.STYLE_DISCOVERY,
        label = localizedText(
            lang,
            tr = "Stil Keşfi",
            en = "Style Discovery",
            de = "Style Discovery",
            fr = "Découverte Style",
            es = "Descubre Estilo",
            zh = "风格发现"
        ),
        useSparkleIcon = true
    )
    else -> DesktopCtaSpec(
        action = DesktopCtaAction.ADD_GARMENT,
        label = localizedText(
            lang,
            tr = "Kıyafet Ekle",
            en = "Add Garment",
            de = "Kleidung hinzufügen",
            fr = "Ajouter vêtement",
            es = "Añadir prenda",
            zh = "添加衣物"
        ),
        useSparkleIcon = false
    )
}

/**
 * Exact 5-item sidebar tab list matching Web `docs/index.html` & `syncDesktopSidebar()` 1:1.
 */
fun resolveDesktopSidebarNavLabels(lang: AppLanguage): List<String> {
    val st = stringsFor(lang)
    return listOf(
        st.appTitle,
        st.tabOutfits,
        st.tabSocial,
        localizedText(
            lang,
            tr = "Kombin İlhamı",
            en = "Inspiration",
            de = "Inspiration",
            fr = "Inspiration",
            es = "Inspiración",
            zh = "穿搭灵感"
        ),
        st.tabSummary
    )
}

@Composable
fun DesktopSidebar(
    currentPage: Int,
    collapsed: Boolean,
    dockBridge: WinterDockSnowBridge,
    socialIcon: ImageVector,
    onToggleCollapsed: () -> Unit,
    onTabSelected: (Int) -> Unit,
    onPrimaryCtaClick: (DesktopCtaAction) -> Unit,
    onOpenProfile: () -> Unit,
    onOpenSettings: () -> Unit,
    profileLabel: String,
    profileAvatarBase64: String,
    unreadActivityCount: Int,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val strings = appStrings()
    val winterEnabled = LocalWinterThemeEnabled.current
    val density = LocalDensity.current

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
    val ctaCornerDp = DressKitStyle.buttonCorner()

    val ctaSpec = remember(currentPage, lang) { resolveDesktopPrimaryCta(currentPage, lang) }
    val navLabels = remember(lang) { resolveDesktopSidebarNavLabels(lang) }
    val navIcons = remember(socialIcon) {
        listOf(
            Icons.Outlined.Checkroom,
            Icons.Outlined.Style,
            socialIcon,
            Icons.Outlined.Explore,
            Icons.Outlined.Palette
        )
    }

    val avatarBitmap = remember(profileAvatarBase64) {
        if (profileAvatarBase64.isBlank()) null
        else runCatching {
            val clean = profileAvatarBase64.substringAfter("base64,", profileAvatarBase64)
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }

    // 1:1 with Web `ctaWinterShake`: micro-shake CTA button & snow/ornaments together on tab switch
    val shakeX = remember { Animatable(0f) }
    val shakeRot = remember { Animatable(0f) }
    var prevPageForShake by remember { mutableIntStateOf(currentPage) }

    LaunchedEffect(currentPage, winterEnabled) {
        if (currentPage != prevPageForShake) {
            prevPageForShake = currentPage
            if (winterEnabled) {
                shakeX.snapTo(0f)
                shakeRot.snapTo(0f)
                val keyframesX = listOf(-1.15f, 1.0f, -0.45f, 0f)
                val keyframesR = listOf(-0.18f, 0.15f, -0.07f, 0f)
                for (i in keyframesX.indices) {
                    shakeX.animateTo(
                        keyframesX[i],
                        animationSpec = tween(durationMillis = 48)
                    )
                    shakeRot.snapTo(keyframesR[i])
                }
                shakeRot.animateTo(0f, animationSpec = tween(32))
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            dockBridge.clearCtaBounds()
        }
    }

    Row(
        modifier = modifier
            .width(sidebarWidth)
            .fillMaxHeight()
            .background(cardBg)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            val compactVertical = maxHeight < 550.dp
            val verticalPad = if (compactVertical) 12.dp else 16.dp
            val sectionGap = if (compactVertical) 8.dp else 12.dp
            val navBtnHeight = if (compactVertical) 40.dp else 44.dp
            val ctaTopMargin = if (compactVertical) 10.dp else 16.dp
            val ctaInnerTopPad = if (winterEnabled) {
                if (compactVertical) 22.dp else 24.dp
            } else {
                if (compactVertical) 12.dp else 14.dp
            }
            val footerTopPad = if (compactVertical) 8.dp else 12.dp
            val footerBtnHeight = if (compactVertical) 38.dp else 42.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = verticalPad)
            ) {
                // Top Brand Button (1:1 with Web `.desktop-sidebar-brand-btn`, never clips "by Kyhlaer")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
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
                            contentDescription = strings.appTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    if (!collapsed) {
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = strings.appTitle,
                                color = primaryInk,
                                fontSize = 16.5.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                style = LocalTextStyle.current.copy(
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                )
                            )
                            Spacer(modifier = Modifier.height(1.dp))
                            Text(
                                text = "by Kyhlaer",
                                color = secondaryInk,
                                fontSize = 10.5.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.Normal,
                                letterSpacing = 0.3.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                style = LocalTextStyle.current.copy(
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                )
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(sectionGap))
                HorizontalDivider(thickness = 1.dp, color = borderColor)
                Spacer(modifier = Modifier.height(sectionGap))

                // Exact 5 Main Navigation Tabs (1:1 order, icons & labels with Web PC)
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    navLabels.forEachIndexed { index, label ->
                        val isSelected = currentPage == index
                        DesktopNavButton(
                            label = label,
                            icon = navIcons[index],
                            selected = isSelected,
                            collapsed = collapsed,
                            height = navBtnHeight,
                            primaryInk = primaryInk,
                            secondaryInk = secondaryInk,
                            secondarySurface = secondarySurface,
                            accentColor = accentColor,
                            onClick = { onTabSelected(index) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(ctaTopMargin))
                HorizontalDivider(thickness = 1.dp, color = borderColor)
                Spacer(modifier = Modifier.height(ctaInnerTopPad))

                // Primary CTA Button + 1:1 Winter Mini Ornaments & Curved Snow Accumulation + Tab Shake
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            translationX = shakeX.value.dp.toPx()
                            rotationZ = shakeRot.value
                            clip = false
                        }
                ) {
                    Surface(
                        shape = if (collapsed) CircleShape else RoundedCornerShape(ctaCornerDp),
                        color = DressKitStyle.buttonBg(),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .onGloballyPositioned { coords ->
                                val b = coords.boundsInRoot()
                                val radiusPx = with(density) {
                                    (if (collapsed) 22.dp else ctaCornerDp).toPx()
                                }
                                dockBridge.updateCtaBounds(
                                    leftPx = b.left,
                                    topPx = b.top,
                                    rightPx = b.right,
                                    heightPx = b.height,
                                    cornerRadiusPx = radiusPx,
                                    isCompact = collapsed
                                )
                            }
                            .clickable { onPrimaryCtaClick(ctaSpec.action) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = if (collapsed) 0.dp else 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start
                        ) {
                            Icon(
                                imageVector = if (ctaSpec.useSparkleIcon) Icons.Filled.AutoAwesome else Icons.Filled.Add,
                                contentDescription = ctaSpec.label,
                                tint = DressKitStyle.buttonFg(),
                                modifier = Modifier.size(18.dp)
                            )
                            if (!collapsed) {
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = ctaSpec.label,
                                    color = DressKitStyle.buttonFg(),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Layer z=4: Mini holiday ornaments seated on CTA top edge (4 expanded, 1 pine tree collapsed)
                    WinterDockMiniOrnamentsOverlay(
                        compactSingle = collapsed,
                        ctaLayout = true,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset(y = if (collapsed) (-18).dp else (-19).dp)
                    )

                    // Layer z=5: Curved opaque snow cushion accumulating across rounded CTA corners
                    WinterDesktopCtaSnowOverlay(
                        dockBridge = dockBridge,
                        cornerRadiusDp = ctaCornerDp,
                        isCompact = collapsed,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset(y = if (collapsed) (-14).dp else (-16).dp)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                // Footer: Profile Chip (@username) + Appearance & Settings (1:1 with Web `.desktop-sidebar-footer`)
                HorizontalDivider(thickness = 1.dp, color = borderColor)
                Spacer(modifier = Modifier.height(footerTopPad))

                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(footerBtnHeight)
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
                                    modifier = Modifier.size(19.dp)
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
                                color = secondaryInk,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(footerBtnHeight)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenSettings)
                            .padding(horizontal = if (collapsed) 0.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start
                    ) {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = strings.settingsTitle,
                                tint = secondaryInk,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        if (!collapsed) {
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = strings.settingsTitle,
                                color = secondaryInk,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Right 1dp Divider matching Web `border-right: 1px solid var(--border)`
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
    height: Dp,
    primaryInk: Color,
    secondaryInk: Color,
    secondarySurface: Color,
    accentColor: Color,
    onClick: () -> Unit
) {
    val bgColor = when {
        selected && collapsed -> accentColor.copy(alpha = 0.16f).compositeOver(secondarySurface)
        selected -> secondarySurface
        else -> Color.Transparent
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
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
            Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (selected) accentColor else secondaryInk,
                    modifier = Modifier.size(21.dp)
                )
            }
            if (!collapsed) {
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = label,
                    color = if (selected) primaryInk else secondaryInk,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
