package com.dresskit.wardrobe.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dresskit.wardrobe.R
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.AppThemeMode

object DressKitColors {
    val CreamPaper = Color(0xFFF6F6F5)
    val PureCard = Color(0xFFFFFFFF)
    val WarmStone = Color(0xFFEDEDEB)
    val HairlineBorder = Color(0xFFE6E6E3)
    val CharcoalInk = Color(0xFF1F1F1D)
    val TaupeInk = Color(0xFF6B6A66)
    val MutedInk = Color(0xFF9C9A95)

    // Modern Dark Palette (Deep warm onyx + stone cards + warm terracotta accent)
    val ModernDarkBg = Color(0xFF161615)
    val ModernDarkCard = Color(0xFF20201E)
    val ModernDarkPhotoSurface = Color(0xFF262623)
    val ModernDarkSecondary = Color(0xFF2A2A27)
    val ModernDarkBorder = Color(0xFF343430)
    val ModernDarkInk = Color(0xFFF3F1ED)
    val ModernDarkTaupe = Color(0xFFA5A19A)
    val ModernDarkTerracotta = Color(0xFFD97A60)
    val ModernDarkTerracottaSoft = Color(0xFF38241F)
    val ModernDarkDock = Color(0xFF232320)
    val ModernDarkDockActive = Color(0xFF3D3D38)

    // Street Dark Theme Palette (Non-white, deep slate + graphite + warm amber)
    val StreetBg = Color(0xFF121418)
    val StreetCard = Color(0xFF1C2026)
    val StreetPhotoSurface = Color(0xFF232831)
    val StreetSecondary = Color(0xFF262B34)
    val StreetBorder = Color(0xFF2F3642)
    val StreetTextPrimary = Color(0xFFF4F3EF)
    val StreetTextSecondary = Color(0xFF9CA3AF)
    val StreetAmber = Color(0xFFF59E0B)
    val StreetAmberSoft = Color(0xFF332610)
    val StreetDock = Color(0xFF1B1F27)
    val StreetDockActive = Color(0xFFF59E0B)

    val FloatingDock = Color(0xFF2B2B29)
    val FloatingDockActive = Color(0xFF4E4E4B)
    val Terracotta = Color(0xFFB65B43)
    val TerracottaSoft = Color(0xFFF5E6E1)
    val OliveSage = Color(0xFF4F6B50)
    val OliveSoft = Color(0xFFE7F0E7)
    val AmberWarm = Color(0xFFB37B22)
    val AmberSoft = Color(0xFFFAF1DF)
    val DangerRust = Color(0xFFA63D33)
    val VividRedLight = Color(0xFFDC2626)
    val VividRedDark = Color(0xFFFF4D4F)
}

enum class AppWindowSizeClass {
    COMPACT,
    MEDIUM,
    EXPANDED
}

@Immutable
data class ResponsiveMetrics(
    val sizeClass: AppWindowSizeClass,
    val isDesktopLayout: Boolean = false,
    val isItemDetailSplitLayout: Boolean = false,
    val gridColumns: Int,
    val inspirationColumns: Int,
    val singleColumnMaxWidth: Dp,
    val wardrobeMaxWidth: Dp = Dp.Unspecified,
    val outfitsSummaryMaxWidth: Dp = singleColumnMaxWidth,
    val socialFeedMaxWidth: Dp = singleColumnMaxWidth,
    val dockMaxWidth: Dp,
    val modalMaxWidth: Dp,
    val horizontalPadding: Dp,
    val fontScaleFactor: Float,
    val bottomClearanceWithFab: Dp,
    val bottomClearanceNoFab: Dp,
    val desktopBottomClearance: Dp = 48.dp
)

const val ITEM_DETAIL_FLOATING_BREAKPOINT_DP = 840
const val ITEM_DETAIL_FLOATING_MIN_HEIGHT_DP = 480

fun computeResponsiveMetrics(
    screenWidthDp: Int,
    isLandscape: Boolean = false,
    screenHeightDp: Int = 800
): ResponsiveMetrics {
    val w = screenWidthDp.coerceAtLeast(240)
    val h = screenHeightDp.coerceAtLeast(320)
    // Match Web CSS: >= 1024dp OR tablet landscape (>= 768dp wide & >= 480dp tall & landscape)
    val isDesktop = w >= 1024 || (h >= 480 && (w >= 840 || (w >= 768 && isLandscape)))
    // Exact 1:1 match with Web CSS @media (min-width: 840px) and (min-height: 480px)
    val isSplitDetail = w >= ITEM_DETAIL_FLOATING_BREAKPOINT_DP && h >= ITEM_DETAIL_FLOATING_MIN_HEIGHT_DP
    return when {
        w < 600 -> ResponsiveMetrics(
            sizeClass = AppWindowSizeClass.COMPACT,
            isDesktopLayout = false,
            isItemDetailSplitLayout = false,
            gridColumns = 2,
            inspirationColumns = 1,
            singleColumnMaxWidth = Dp.Unspecified,
            wardrobeMaxWidth = Dp.Unspecified,
            outfitsSummaryMaxWidth = Dp.Unspecified,
            socialFeedMaxWidth = Dp.Unspecified,
            dockMaxWidth = 452.dp,
            modalMaxWidth = 480.dp,
            horizontalPadding = 20.dp,
            fontScaleFactor = 1.0f,
            bottomClearanceWithFab = 168.dp,
            bottomClearanceNoFab = 124.dp
        )
        w < 840 -> ResponsiveMetrics(
            sizeClass = AppWindowSizeClass.MEDIUM,
            isDesktopLayout = isDesktop,
            isItemDetailSplitLayout = isSplitDetail,
            gridColumns = if (isDesktop) 4 else 3,
            inspirationColumns = 3,
            singleColumnMaxWidth = 700.dp,
            wardrobeMaxWidth = if (isDesktop) 1080.dp else 960.dp,
            outfitsSummaryMaxWidth = if (isDesktop) 860.dp else 720.dp,
            socialFeedMaxWidth = if (isDesktop) 580.dp else 640.dp,
            dockMaxWidth = 480.dp,
            modalMaxWidth = if (isDesktop) 680.dp else 640.dp,
            horizontalPadding = 24.dp,
            fontScaleFactor = 1.05f,
            bottomClearanceWithFab = 172.dp,
            bottomClearanceNoFab = 124.dp
        )
        else -> ResponsiveMetrics(
            sizeClass = AppWindowSizeClass.EXPANDED,
            isDesktopLayout = isDesktop,
            isItemDetailSplitLayout = isSplitDetail,
            gridColumns = if (isDesktop) 4 else 3,
            inspirationColumns = if (w >= 1024) 4 else 3,
            singleColumnMaxWidth = 800.dp,
            wardrobeMaxWidth = if (w >= 1440) 1160.dp else 1080.dp,
            outfitsSummaryMaxWidth = if (isDesktop) 860.dp else 720.dp,
            socialFeedMaxWidth = if (isDesktop) 580.dp else 640.dp,
            dockMaxWidth = 520.dp,
            modalMaxWidth = if (w >= 1024) 760.dp else 720.dp,
            horizontalPadding = if (w >= 1024) 32.dp else 24.dp,
            fontScaleFactor = 1.08f,
            bottomClearanceWithFab = 172.dp,
            bottomClearanceNoFab = 124.dp
        )
    }
}

val LocalAppThemeMode = compositionLocalOf { AppThemeMode.MODERN }
val LocalAppLanguage = compositionLocalOf { AppLanguage.TR }
val LocalWinterThemeEnabled = compositionLocalOf { true }
val LocalResponsiveMetrics = compositionLocalOf { computeResponsiveMetrics(390) }

object DressKitStyle {
    @Composable
    fun mode(): AppThemeMode = LocalAppThemeMode.current

    @Composable
    fun isStreet(): Boolean = LocalAppThemeMode.current == AppThemeMode.STREET

    @Composable
    fun isDark(): Boolean = LocalAppThemeMode.current != AppThemeMode.MODERN

    @Composable
    fun canvasBg(): Color = when (mode()) {
        AppThemeMode.STREET -> DressKitColors.StreetBg
        AppThemeMode.MODERN_DARK -> DressKitColors.ModernDarkBg
        AppThemeMode.MODERN -> DressKitColors.CreamPaper
    }

    @Composable
    fun cardSurface(): Color = when (mode()) {
        AppThemeMode.STREET -> DressKitColors.StreetCard
        AppThemeMode.MODERN_DARK -> DressKitColors.ModernDarkCard
        AppThemeMode.MODERN -> DressKitColors.PureCard
    }

    @Composable
    fun photoBoxSurface(): Color = when (mode()) {
        AppThemeMode.STREET -> DressKitColors.StreetPhotoSurface
        AppThemeMode.MODERN_DARK -> DressKitColors.ModernDarkPhotoSurface
        AppThemeMode.MODERN -> DressKitColors.PureCard
    }

    @Composable
    fun secondarySurface(): Color = when (mode()) {
        AppThemeMode.STREET -> DressKitColors.StreetSecondary
        AppThemeMode.MODERN_DARK -> DressKitColors.ModernDarkSecondary
        AppThemeMode.MODERN -> DressKitColors.WarmStone
    }

    @Composable
    fun borderColor(): Color = when (mode()) {
        AppThemeMode.STREET -> DressKitColors.StreetBorder
        AppThemeMode.MODERN_DARK -> DressKitColors.ModernDarkBorder
        AppThemeMode.MODERN -> DressKitColors.HairlineBorder
    }

    @Composable
    fun primaryInk(): Color = when (mode()) {
        AppThemeMode.STREET -> DressKitColors.StreetTextPrimary
        AppThemeMode.MODERN_DARK -> DressKitColors.ModernDarkInk
        AppThemeMode.MODERN -> DressKitColors.CharcoalInk
    }

    @Composable
    fun secondaryInk(): Color = when (mode()) {
        AppThemeMode.STREET -> DressKitColors.StreetTextSecondary
        AppThemeMode.MODERN_DARK -> DressKitColors.ModernDarkTaupe
        AppThemeMode.MODERN -> DressKitColors.TaupeInk
    }

    @Composable
    fun buttonBg(): Color = when (mode()) {
        AppThemeMode.STREET -> DressKitColors.StreetAmber
        AppThemeMode.MODERN_DARK -> DressKitColors.ModernDarkInk
        AppThemeMode.MODERN -> DressKitColors.CharcoalInk
    }

    @Composable
    fun buttonFg(): Color = when (mode()) {
        AppThemeMode.STREET -> Color(0xFF121418)
        AppThemeMode.MODERN_DARK -> DressKitColors.ModernDarkBg
        AppThemeMode.MODERN -> DressKitColors.PureCard
    }

    @Composable
    fun accentColor(): Color = when (mode()) {
        AppThemeMode.STREET -> DressKitColors.StreetAmber
        AppThemeMode.MODERN_DARK -> DressKitColors.ModernDarkTerracotta
        AppThemeMode.MODERN -> DressKitColors.Terracotta
    }

    @Composable
    fun accentSoft(): Color = when (mode()) {
        AppThemeMode.STREET -> DressKitColors.StreetAmberSoft
        AppThemeMode.MODERN_DARK -> DressKitColors.ModernDarkTerracottaSoft
        AppThemeMode.MODERN -> DressKitColors.TerracottaSoft
    }

    @Composable
    fun dockBg(): Color = when (mode()) {
        AppThemeMode.STREET -> DressKitColors.StreetDock
        AppThemeMode.MODERN_DARK -> DressKitColors.ModernDarkDock
        AppThemeMode.MODERN -> DressKitColors.FloatingDock
    }

    @Composable
    fun dockActiveBg(): Color = when (mode()) {
        AppThemeMode.STREET -> DressKitColors.StreetAmber
        AppThemeMode.MODERN_DARK -> DressKitColors.ModernDarkDockActive
        AppThemeMode.MODERN -> DressKitColors.FloatingDockActive
    }

    @Composable
    fun dockActiveFg(): Color = when (mode()) {
        AppThemeMode.STREET -> Color(0xFF121418)
        AppThemeMode.MODERN_DARK -> Color.White
        AppThemeMode.MODERN -> Color.White
    }

    @Composable
    fun dockInactiveFg(): Color = when (mode()) {
        AppThemeMode.STREET -> Color(0xFF8B929E)
        AppThemeMode.MODERN_DARK -> Color(0xFF9C9890)
        AppThemeMode.MODERN -> Color(0xFFCCCCCC)
    }

    @Composable
    fun cardCorner(): Dp = if (isStreet()) 20.dp else 18.dp

    @Composable
    fun chipCorner(): Dp = 999.dp

    @Composable
    fun buttonCorner(): Dp = if (isStreet()) 14.dp else 12.dp

    @Composable
    fun borderWidth(): Dp = if (isDark()) 1.dp else 0.85.dp

    @Composable
    fun dangerColor(): Color = if (isDark()) DressKitColors.VividRedDark else DressKitColors.VividRedLight

    @Composable
    fun responsive(): ResponsiveMetrics = LocalResponsiveMetrics.current
}

@OptIn(ExperimentalTextApi::class)
val PlusJakartaFontFamily = FontFamily(
    Font(
        resId = R.font.plus_jakarta_sans,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400))
    ),
    Font(
        resId = R.font.plus_jakarta_sans,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500))
    ),
    Font(
        resId = R.font.plus_jakarta_sans,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600))
    ),
    Font(
        resId = R.font.plus_jakarta_sans,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700))
    )
)

private val ModernColorScheme = lightColorScheme(
    primary = DressKitColors.CharcoalInk,
    onPrimary = DressKitColors.PureCard,
    primaryContainer = DressKitColors.WarmStone,
    onPrimaryContainer = DressKitColors.CharcoalInk,
    secondary = DressKitColors.Terracotta,
    onSecondary = DressKitColors.PureCard,
    secondaryContainer = DressKitColors.TerracottaSoft,
    onSecondaryContainer = DressKitColors.CharcoalInk,
    tertiary = DressKitColors.OliveSage,
    onTertiary = DressKitColors.PureCard,
    background = DressKitColors.CreamPaper,
    onBackground = DressKitColors.CharcoalInk,
    surface = DressKitColors.PureCard,
    onSurface = DressKitColors.CharcoalInk,
    surfaceVariant = DressKitColors.WarmStone,
    onSurfaceVariant = DressKitColors.TaupeInk,
    outline = DressKitColors.HairlineBorder,
    error = DressKitColors.DangerRust,
    onError = DressKitColors.PureCard
)

private val ModernDarkColorScheme = darkColorScheme(
    primary = DressKitColors.ModernDarkInk,
    onPrimary = DressKitColors.ModernDarkBg,
    primaryContainer = DressKitColors.ModernDarkSecondary,
    onPrimaryContainer = DressKitColors.ModernDarkInk,
    secondary = DressKitColors.ModernDarkTerracotta,
    onSecondary = DressKitColors.ModernDarkBg,
    secondaryContainer = DressKitColors.ModernDarkTerracottaSoft,
    onSecondaryContainer = DressKitColors.ModernDarkTerracotta,
    tertiary = DressKitColors.OliveSage,
    onTertiary = Color.White,
    background = DressKitColors.ModernDarkBg,
    onBackground = DressKitColors.ModernDarkInk,
    surface = DressKitColors.ModernDarkCard,
    onSurface = DressKitColors.ModernDarkInk,
    surfaceVariant = DressKitColors.ModernDarkSecondary,
    onSurfaceVariant = DressKitColors.ModernDarkTaupe,
    outline = DressKitColors.ModernDarkBorder,
    error = Color(0xFFE26D63),
    onError = Color.Black
)

private val StreetDarkColorScheme = darkColorScheme(
    primary = DressKitColors.StreetAmber,
    onPrimary = Color(0xFF121418),
    primaryContainer = DressKitColors.StreetSecondary,
    onPrimaryContainer = DressKitColors.StreetTextPrimary,
    secondary = DressKitColors.StreetAmber,
    onSecondary = Color(0xFF121418),
    secondaryContainer = DressKitColors.StreetAmberSoft,
    onSecondaryContainer = DressKitColors.StreetAmber,
    tertiary = DressKitColors.OliveSage,
    onTertiary = Color.White,
    background = DressKitColors.StreetBg,
    onBackground = DressKitColors.StreetTextPrimary,
    surface = DressKitColors.StreetCard,
    onSurface = DressKitColors.StreetTextPrimary,
    surfaceVariant = DressKitColors.StreetSecondary,
    onSurfaceVariant = DressKitColors.StreetTextSecondary,
    outline = DressKitColors.StreetBorder,
    error = Color(0xFFE26D63),
    onError = Color.Black
)

private val CleanCatalogTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    titleSmall = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp
    ),
    labelSmall = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

private fun TextStyle.scaleFont(factor: Float): TextStyle {
    if (factor == 1.0f) return this
    return copy(
        fontSize = (fontSize.value * factor).sp,
        lineHeight = (lineHeight.value * factor).sp
    )
}

internal fun scaledCatalogTypography(scale: Float): Typography {
    val safeScale = scale.coerceIn(0.95f, 1.12f)
    if (safeScale == 1.0f) return CleanCatalogTypography
    return Typography(
        displaySmall = CleanCatalogTypography.displaySmall.scaleFont(safeScale),
        headlineLarge = CleanCatalogTypography.headlineLarge.scaleFont(safeScale),
        headlineMedium = CleanCatalogTypography.headlineMedium.scaleFont(safeScale),
        headlineSmall = CleanCatalogTypography.headlineSmall.scaleFont(safeScale),
        titleLarge = CleanCatalogTypography.titleLarge.scaleFont(safeScale),
        titleMedium = CleanCatalogTypography.titleMedium.scaleFont(safeScale),
        titleSmall = CleanCatalogTypography.titleSmall.scaleFont(safeScale),
        bodyLarge = CleanCatalogTypography.bodyLarge.scaleFont(safeScale),
        bodyMedium = CleanCatalogTypography.bodyMedium.scaleFont(safeScale),
        bodySmall = CleanCatalogTypography.bodySmall.scaleFont(safeScale),
        labelLarge = CleanCatalogTypography.labelLarge.scaleFont(safeScale),
        labelMedium = CleanCatalogTypography.labelMedium.scaleFont(safeScale),
        labelSmall = CleanCatalogTypography.labelSmall.scaleFont(safeScale)
    )
}

@Composable
fun DressKitTheme(
    themeMode: AppThemeMode = AppThemeMode.MODERN,
    language: AppLanguage = AppLanguage.TR,
    winterThemeEnabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val configuration = LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp
    val screenHeightDp = configuration.screenHeightDp
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val responsive = remember(screenWidthDp, screenHeightDp, isLandscape) {
        computeResponsiveMetrics(screenWidthDp, isLandscape, screenHeightDp)
    }
    val typography = remember(responsive.fontScaleFactor) {
        scaledCatalogTypography(responsive.fontScaleFactor)
    }
    CompositionLocalProvider(
        LocalAppThemeMode provides themeMode,
        LocalAppLanguage provides language,
        LocalWinterThemeEnabled provides winterThemeEnabled,
        LocalResponsiveMetrics provides responsive
    ) {
        MaterialTheme(
            colorScheme = when (themeMode) {
                AppThemeMode.STREET -> StreetDarkColorScheme
                AppThemeMode.MODERN_DARK -> ModernDarkColorScheme
                AppThemeMode.MODERN -> ModernColorScheme
            },
            typography = typography,
            content = content
        )
    }
}
