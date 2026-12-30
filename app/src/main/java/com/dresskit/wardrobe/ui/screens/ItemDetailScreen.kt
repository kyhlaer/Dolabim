package com.dresskit.wardrobe.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.dresskit.wardrobe.data.ImageStorage
import com.dresskit.wardrobe.data.PriceTrackerService
import com.dresskit.wardrobe.data.SecurityGuards
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.Outfit
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.components.AiOutputReportButton
import com.dresskit.wardrobe.ui.components.AiOutputReportDialog
import com.dresskit.wardrobe.ui.components.BackgroundMaskEditorDialog
import com.dresskit.wardrobe.ui.components.BalancedHorizontalPager
import com.dresskit.wardrobe.ui.components.BgActionMode
import com.dresskit.wardrobe.ui.components.ColorDot
import com.dresskit.wardrobe.ui.components.ExcludeFromOutfitsCard
import com.dresskit.wardrobe.ui.components.FullscreenPhotoDialog
import com.dresskit.wardrobe.ui.components.WearActionButton
import com.dresskit.wardrobe.ui.components.WearCountEditorDialog
import com.dresskit.wardrobe.ui.components.resolveBgActionMode
import com.dresskit.wardrobe.ui.theme.DressKitColors
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import com.dresskit.wardrobe.ui.theme.ITEM_DETAIL_FLOATING_BREAKPOINT_DP
import com.dresskit.wardrobe.ui.theme.ITEM_DETAIL_FLOATING_MIN_HEIGHT_DP
import com.dresskit.wardrobe.ui.theme.LocalAppLanguage
import com.dresskit.wardrobe.ui.theme.appStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shared 1:1 Web PWA <-> Android floating modal geometry constants for Tablet Landscape & PC (>= 840dp).
 */
internal object ItemDetailModalSpec {
    const val BREAKPOINT_WIDTH_DP = ITEM_DETAIL_FLOATING_BREAKPOINT_DP
    const val MIN_HEIGHT_DP = ITEM_DETAIL_FLOATING_MIN_HEIGHT_DP
    const val WIDTH_FRACTION = 0.92f
    const val MAX_WIDTH_DP = 980f
    const val NO_PHOTO_MAX_WIDTH_DP = 600f
    const val HEIGHT_FRACTION = 0.86f
    const val MAX_HEIGHT_DP = 720f
    const val CORNER_RADIUS_DP = 24f
    const val HEADER_HEIGHT_DP = 56f
    const val HEADER_ICON_SIZE_DP = 38f
    const val HEADER_ACTION_GAP_DP = 8f
    const val CONTENT_PADDING_DP = 24f
    const val COLUMN_GAP_DP = 24f
    const val MEDIA_COLUMN_WEIGHT = 0.46f
    const val DETAILS_COLUMN_WEIGHT = 0.54f
    const val STAGE_CORNER_RADIUS_DP = 18f
    const val INNER_CARD_CORNER_RADIUS_DP = 16f
    const val SECTION_GAP_DP = 14f
    const val MIN_BODY_HEIGHT_DP = 440f
    const val THUMB_SIZE_DP = 56f
    const val SCRIM_ALPHA_DARK = 0.62f
    const val SCRIM_ALPHA_LIGHT = 0.52f
}

internal data class ItemDetailModalBounds(
    val widthDp: Float,
    val maxHeightDp: Float,
    val maxBodyHeightDp: Float,
    val mediaColumnWidthDp: Float,
    val detailsColumnWidthDp: Float
)

/**
 * Pure JVM helper matching Web CSS floating modal sizing formula 1:1:
 *   width: min(92vw, 980px) (or 600px when item has no photos)
 *   max-height: min(86vh, 720px)
 *   columns: 46% media / 54% details inside 24px padding and 24px column gap
 */
internal fun computeItemDetailModalBoundsDp(
    screenWidthDp: Float,
    screenHeightDp: Float,
    hasPhotos: Boolean = true
): ItemDetailModalBounds {
    val maxCap = if (hasPhotos) ItemDetailModalSpec.MAX_WIDTH_DP else ItemDetailModalSpec.NO_PHOTO_MAX_WIDTH_DP
    val modalWidth = minOf(screenWidthDp * ItemDetailModalSpec.WIDTH_FRACTION, maxCap).coerceAtLeast(320f)
    val modalMaxHeight = minOf(screenHeightDp * ItemDetailModalSpec.HEIGHT_FRACTION, ItemDetailModalSpec.MAX_HEIGHT_DP)
        .coerceAtLeast(360f)
    val maxBodyHeight = (modalMaxHeight - ItemDetailModalSpec.HEADER_HEIGHT_DP - 1f).coerceAtLeast(300f)
    val innerWidth = (modalWidth - ItemDetailModalSpec.CONTENT_PADDING_DP * 2f).coerceAtLeast(240f)
    return if (hasPhotos) {
        val splitWidth = (innerWidth - ItemDetailModalSpec.COLUMN_GAP_DP).coerceAtLeast(200f)
        ItemDetailModalBounds(
            widthDp = modalWidth,
            maxHeightDp = modalMaxHeight,
            maxBodyHeightDp = maxBodyHeight,
            mediaColumnWidthDp = splitWidth * ItemDetailModalSpec.MEDIA_COLUMN_WEIGHT,
            detailsColumnWidthDp = splitWidth * ItemDetailModalSpec.DETAILS_COLUMN_WEIGHT
        )
    } else {
        ItemDetailModalBounds(
            widthDp = modalWidth,
            maxHeightDp = modalMaxHeight,
            maxBodyHeightDp = maxBodyHeight,
            mediaColumnWidthDp = 0f,
            detailsColumnWidthDp = innerWidth
        )
    }
}

/**
 * Pure JVM helper for bounded square stage side inside a given media column box.
 */
internal fun computeItemDetailStageSideDp(
    colWidthDp: Float,
    colHeightDp: Float,
    photoCount: Int
): Float {
    val thumbsReserve = if (photoCount > 1) 68f else 0f
    val maxStageHeight = (colHeightDp - thumbsReserve).coerceAtLeast(180f)
    return minOf(colWidthDp.coerceAtLeast(0f), maxStageHeight)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ItemDetailScreen(
    item: ClothingItem,
    relatedOutfits: List<Outfit>,
    isTransformingStudio: Boolean = false,
    isRemovingBg: Boolean = false,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onShareItem: () -> Unit = {},
    onToggleFavorite: () -> Unit,
    onToggleExcludeFromOutfits: () -> Unit = {},
    onSelectRemoveBg: (Int) -> Unit,
    onManualBgEdited: (Int, String) -> Unit = { _, _ -> },
    onSelectOriginal: () -> Unit,
    onSelectOrCreateCatalog: (Int) -> Unit = {},
    onMarkWorn: () -> Unit,
    onUpdateWearCount: (Int) -> Unit = {},
    onMoveToWardrobe: () -> Unit,
    onCheckWishlistPrice: () -> Unit = {},
    isCheckingWishlistPrice: Boolean = false,
    onAddCameraPhoto: () -> Unit,
    onAddGalleryPhotos: () -> Unit,
    onEditCurrentPhoto: (Int) -> Unit = {},
    onSetCoverPhoto: (Int) -> Unit,
    onRemovePhoto: (Int) -> Unit,
    onDeleteItem: () -> Unit
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val strings = appStrings()
    val isEn = lang != AppLanguage.TR
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val dangerTint = DressKitStyle.dangerColor()
    val responsive = DressKitStyle.responsive()
    val isSplitLayout = responsive.isItemDetailSplitLayout
    val scope = rememberCoroutineScope()

    val photos = item.activePhotos
    val pagerState = rememberPagerState(pageCount = { photos.size.coerceAtLeast(1) })
    var fullscreenPhoto by remember { mutableStateOf<String?>(null) }
    var showDeleteItemDialog by remember { mutableStateOf(false) }
    var showWearCountEditor by remember { mutableStateOf(false) }
    var editingBgPhotoIndex by remember(item.id) { mutableStateOf<Int?>(null) }
    var photoIndexToDelete by remember { mutableStateOf<Int?>(null) }
    var showAiReportDialog by remember { mutableStateOf(false) }

    val hasOrigPairs = item.originalPhotoFileNames.size == item.photoFileNames.size &&
        item.originalPhotoFileNames.isNotEmpty()
    val hasCurrentCatalog = item.catalogPhotoFileNames
        .getOrNull(pagerState.currentPage)
        ?.isNotBlank() == true
    val isCatalogSelected = !item.useOriginalPhotos && item.useCatalogPhotos && hasCurrentCatalog
    val isRemoveBgSelected = !item.useOriginalPhotos && !isCatalogSelected
    val bgActionMode = resolveBgActionMode(
        useOriginalPhotos = item.useOriginalPhotos,
        useCatalogPhotos = item.useCatalogPhotos,
        hasCatalogForSlot = hasCurrentCatalog
    )

    if (showWearCountEditor) {
        WearCountEditorDialog(
            itemsToEdit = listOf(item),
            onSave = { updated ->
                onUpdateWearCount(updated[item.id] ?: item.wearCount)
                showWearCountEditor = false
            },
            onDismiss = { showWearCountEditor = false }
        )
    }

    if (fullscreenPhoto != null) {
        FullscreenPhotoDialog(
            fileName = fullscreenPhoto!!,
            onDismiss = { fullscreenPhoto = null }
        )
    }

    if (showAiReportDialog) {
        AiOutputReportDialog(
            lang = lang,
            surfaceKey = "catalog_item_detail",
            onReported = {
                if (isCatalogSelected) {
                    onSelectOriginal()
                }
            },
            onDismiss = { showAiReportDialog = false }
        )
    }

    if (showDeleteItemDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteItemDialog = false },
            containerColor = DressKitStyle.cardSurface(),
            titleContentColor = primaryInk,
            textContentColor = secondaryInk,
            title = { Text(if (isEn) "Delete Item" else "Kıyafeti Sil") },
            text = {
                Text(
                    if (isEn) {
                        "\"${item.name}\" and all of its photos will be deleted. Are you sure?"
                    } else {
                        "\"${item.name}\" ve tüm fotoğrafları silinecek. Emin misin?"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteItemDialog = false
                        onDeleteItem()
                    }
                ) {
                    Text(
                        if (isEn) "Delete" else "Sil",
                        color = DressKitColors.DangerRust
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteItemDialog = false }) {
                    Text(if (isEn) "Cancel" else "Vazgeç", color = primaryInk)
                }
            }
        )
    }

    if (photoIndexToDelete != null) {
        AlertDialog(
            onDismissRequest = { photoIndexToDelete = null },
            containerColor = DressKitStyle.cardSurface(),
            titleContentColor = primaryInk,
            textContentColor = secondaryInk,
            title = { Text(if (isEn) "Remove Photo" else "Fotoğrafı Kaldır") },
            text = {
                Text(
                    if (isEn) "Remove this photo from the item?" else "Bu fotoğrafı kıyafetten kaldırmak istiyor musun?"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val targetIdx = photoIndexToDelete!!
                        photoIndexToDelete = null
                        onRemovePhoto(targetIdx)
                    }
                ) {
                    Text(
                        if (isEn) "Remove" else "Kaldır",
                        color = DressKitColors.DangerRust
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { photoIndexToDelete = null }) {
                    Text(if (isEn) "Cancel" else "Vazgeç", color = primaryInk)
                }
            }
        )
    }

    if (isSplitLayout) {
        // Floating Centered Dialog Modal for Tablet Landscape & PC (>= 840dp — 1:1 Web PWA Parity)
        val isDark = DressKitStyle.isDark()
        val scrimColor = if (isDark) {
            Color.Black.copy(alpha = ItemDetailModalSpec.SCRIM_ALPHA_DARK)
        } else {
            Color(0xFF0C0E12).copy(alpha = ItemDetailModalSpec.SCRIM_ALPHA_LIGHT)
        }
        val modalBorderColor = if (isDark) {
            Color.White.copy(alpha = 0.09f)
        } else {
            Color(0xFF1F1F1D).copy(alpha = 0.10f)
        }
        val innerCardSurface = if (isDark) DressKitStyle.photoBoxSurface() else DressKitStyle.canvasBg()
        val innerCardCorner = ItemDetailModalSpec.INNER_CARD_CORNER_RADIUS_DP.dp
        val density = LocalDensity.current
        var measuredRightContentPx by remember(item.id, photos.size, item.isWishlist, item.notes, relatedOutfits.size) {
            mutableIntStateOf(0)
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onBack
                )
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            val bounds = computeItemDetailModalBoundsDp(
                screenWidthDp = (maxWidth + 40.dp).value,
                screenHeightDp = (maxHeight + 40.dp).value,
                hasPhotos = photos.isNotEmpty()
            )
            val maxBodyHeightDp = bounds.maxBodyHeightDp.dp
            val minBodyHeightDp = ItemDetailModalSpec.MIN_BODY_HEIGHT_DP.dp.coerceAtMost(maxBodyHeightDp)
            val measuredRightDp = with(density) { measuredRightContentPx.toDp() }
            val bodyHeightDp = if (measuredRightContentPx > 0) {
                (measuredRightDp + (ItemDetailModalSpec.CONTENT_PADDING_DP * 2f).dp)
                    .coerceIn(minBodyHeightDp, maxBodyHeightDp)
            } else {
                maxBodyHeightDp
            }

            Surface(
                modifier = Modifier
                    .width(bounds.widthDp.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {},
                shape = RoundedCornerShape(ItemDetailModalSpec.CORNER_RADIUS_DP.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, modalBorderColor),
                shadowElevation = if (isDark) 24.dp else 18.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Header inside modal card (56dp height + 1dp divider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(ItemDetailModalSpec.HEADER_HEIGHT_DP.dp)
                            .padding(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .size(ItemDetailModalSpec.HEADER_ICON_SIZE_DP.dp)
                                    .clip(CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = if (isEn) "Back" else "Geri",
                                    tint = primaryInk,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Text(
                                text = item.category.display(lang),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                color = secondaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(ItemDetailModalSpec.HEADER_ACTION_GAP_DP.dp)
                        ) {
                            IconButton(
                                onClick = onShareItem,
                                modifier = Modifier
                                    .size(ItemDetailModalSpec.HEADER_ICON_SIZE_DP.dp)
                                    .clip(CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Share,
                                    contentDescription = localizedText(lang, "Paylaş", "Share"),
                                    tint = primaryInk,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = onToggleFavorite,
                                modifier = Modifier
                                    .size(ItemDetailModalSpec.HEADER_ICON_SIZE_DP.dp)
                                    .clip(CircleShape)
                            ) {
                                Icon(
                                    imageVector = if (item.isFavorite) {
                                        Icons.Rounded.Favorite
                                    } else {
                                        Icons.Outlined.FavoriteBorder
                                    },
                                    contentDescription = strings.favorites,
                                    tint = if (item.isFavorite) DressKitStyle.accentColor() else primaryInk,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = onEdit,
                                modifier = Modifier
                                    .size(ItemDetailModalSpec.HEADER_ICON_SIZE_DP.dp)
                                    .clip(CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = if (isEn) "Edit" else "Düzenle",
                                    tint = primaryInk,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = { showDeleteItemDialog = true },
                                modifier = Modifier
                                    .size(ItemDetailModalSpec.HEADER_ICON_SIZE_DP.dp)
                                    .clip(CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = if (isEn) "Delete" else "Sil",
                                    tint = dangerTint,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        thickness = 1.dp,
                        color = DressKitStyle.borderColor()
                    )

                    // Balanced 2-Column Body: Left 46% Pinned Photo Stage | Right 54% Scrollable Details
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(bodyHeightDp)
                            .padding(ItemDetailModalSpec.CONTENT_PADDING_DP.dp),
                        horizontalArrangement = if (photos.isNotEmpty()) {
                            Arrangement.spacedBy(ItemDetailModalSpec.COLUMN_GAP_DP.dp)
                        } else {
                            Arrangement.Center
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (photos.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .weight(ItemDetailModalSpec.MEDIA_COLUMN_WEIGHT)
                                    .fillMaxHeight(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ItemDetailPhotoStage(
                                    item = item,
                                    photos = photos,
                                    pagerState = pagerState,
                                    onPhotoClick = { fullscreenPhoto = it },
                                    isFloatingModal = true,
                                    onNavigatePhoto = { delta ->
                                        val next = (pagerState.currentPage + delta + photos.size) % photos.size
                                        scope.launch { pagerState.animateScrollToPage(next) }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                )
                                if (photos.size > 1) {
                                    ItemDetailThumbnailsRow(
                                        photos = photos,
                                        useOriginalPhotos = item.useOriginalPhotos,
                                        currentPage = pagerState.currentPage,
                                        onSelectPage = { idx ->
                                            scope.launch { pagerState.animateScrollToPage(idx) }
                                        },
                                        contentPadding = PaddingValues(0.dp),
                                        thumbSize = ItemDetailModalSpec.THUMB_SIZE_DP.dp,
                                        centerItems = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        val rightScrollState = rememberScrollState()
                        BoxWithConstraints(
                            modifier = (if (photos.isNotEmpty()) {
                                Modifier.weight(ItemDetailModalSpec.DETAILS_COLUMN_WEIGHT)
                            } else {
                                Modifier.fillMaxWidth()
                            }).fillMaxHeight()
                        ) {
                            val rightViewportHeight = maxHeight
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rightScrollState)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = rightViewportHeight),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onSizeChanged { measuredRightContentPx = it.height },
                                        verticalArrangement = Arrangement.spacedBy(ItemDetailModalSpec.SECTION_GAP_DP.dp)
                                    ) {
                                        // 1. Garment Details Card
                                        ItemDetailDetailsCard(
                                            item = item,
                                            relatedOutfits = relatedOutfits,
                                            onMarkWorn = onMarkWorn,
                                            onEditWearCount = { showWearCountEditor = true },
                                            containerColor = innerCardSurface,
                                            cornerRadius = innerCardCorner,
                                            titleFontWeight = FontWeight.Bold,
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        // 2. Wishlist Banner & Purchase Move CTA
                                        if (item.isWishlist) {
                                            ItemDetailWishlistCard(
                                                item = item,
                                                isCheckingWishlistPrice = isCheckingWishlistPrice,
                                                onCheckWishlistPrice = onCheckWishlistPrice,
                                                onMoveToWardrobe = onMoveToWardrobe,
                                                cornerRadius = innerCardCorner,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }

                                        // 3-5. Photo Mode Switcher, Catalog Button & Multi-Photo Actions
                                        if (photos.isNotEmpty()) {
                                            if (hasOrigPairs) {
                                                ItemDetailPhotoModeRow(
                                                    isRemovingBg = isRemovingBg,
                                                    isTransformingStudio = isTransformingStudio,
                                                    bgActionMode = bgActionMode,
                                                    isRemoveBgSelected = isRemoveBgSelected,
                                                    useOriginalPhotos = item.useOriginalPhotos,
                                                    onClickRemoveOrEditBg = {
                                                        if (bgActionMode == BgActionMode.EDIT_BACKGROUND) {
                                                            editingBgPhotoIndex = pagerState.currentPage
                                                        } else {
                                                            onSelectRemoveBg(pagerState.currentPage)
                                                        }
                                                    },
                                                    onSelectOriginal = onSelectOriginal,
                                                    unselectedContainerColor = innerCardSurface,
                                                    chipCornerRadius = 14.dp,
                                                    itemGap = 10.dp,
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }

                                            ItemDetailCatalogButton(
                                                isTransformingStudio = isTransformingStudio,
                                                isRemovingBg = isRemovingBg,
                                                isCatalogSelected = isCatalogSelected,
                                                hasCurrentCatalog = hasCurrentCatalog,
                                                onClick = { onSelectOrCreateCatalog(pagerState.currentPage) },
                                                cornerRadius = 14.dp,
                                                modifier = Modifier.fillMaxWidth()
                                            )

                                            if (hasCurrentCatalog) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.End
                                                ) {
                                                    AiOutputReportButton(
                                                        lang = lang,
                                                        onClick = { showAiReportDialog = true }
                                                    )
                                                }
                                            }

                                            if (photos.size > 1) {
                                                ItemDetailMultiPhotoActions(
                                                    currentPage = pagerState.currentPage,
                                                    onEditCurrentPhoto = { onEditCurrentPhoto(pagerState.currentPage) },
                                                    onSetCoverPhoto = {
                                                        onSetCoverPhoto(pagerState.currentPage)
                                                        scope.launch { pagerState.animateScrollToPage(0) }
                                                    },
                                                    onRequestDeletePhoto = { photoIndexToDelete = pagerState.currentPage },
                                                    containerColor = innerCardSurface,
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }

                                        // 6. Add More Photos Card
                                        ItemDetailAddPhotosCard(
                                            onAddCameraPhoto = onAddCameraPhoto,
                                            onAddGalleryPhotos = onAddGalleryPhotos,
                                            containerColor = innerCardSurface,
                                            secondaryButtonBg = DressKitStyle.cardSurface(),
                                            cornerRadius = innerCardCorner,
                                            buttonHeight = 44.dp,
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        // 7. Exclude from Outfit Suggestions Card
                                        ExcludeFromOutfitsCard(
                                            checked = item.excludeFromOutfits,
                                            onToggle = onToggleExcludeFromOutfits,
                                            unselectedContainerColor = innerCardSurface,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    } else {
        // Portrait / Compact Single-Column Vertical Scroll (< 840dp — 100% preserved)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
        ) {
            Scaffold(
                containerColor = DressKitStyle.canvasBg(),
                topBar = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = if (isEn) "Back" else "Geri",
                                tint = primaryInk
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onShareItem) {
                                Icon(
                                    imageVector = Icons.Outlined.Share,
                                    contentDescription = localizedText(lang, "Paylaş", "Share"),
                                    tint = primaryInk
                                )
                            }
                            IconButton(onClick = onToggleFavorite) {
                                Icon(
                                    imageVector = if (item.isFavorite) {
                                        Icons.Rounded.Favorite
                                    } else {
                                        Icons.Outlined.FavoriteBorder
                                    },
                                    contentDescription = strings.favorites,
                                    tint = if (item.isFavorite) DressKitStyle.accentColor() else primaryInk
                                )
                            }
                            IconButton(onClick = onEdit) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = if (isEn) "Edit" else "Düzenle",
                                    tint = primaryInk
                                )
                            }
                            IconButton(onClick = { showDeleteItemDialog = true }) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = if (isEn) "Delete" else "Sil",
                                    tint = dangerTint
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                val colLimit = if (responsive.singleColumnMaxWidth != Dp.Unspecified) {
                    Modifier.widthIn(max = responsive.singleColumnMaxWidth)
                } else Modifier
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(colLimit)
                            .padding(bottom = 40.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (photos.isNotEmpty()) {
                            ItemDetailPhotoStage(
                                item = item,
                                photos = photos,
                                pagerState = pagerState,
                                onPhotoClick = { fullscreenPhoto = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .aspectRatio(1f)
                            )

                            if (hasOrigPairs) {
                                ItemDetailPhotoModeRow(
                                    isRemovingBg = isRemovingBg,
                                    isTransformingStudio = isTransformingStudio,
                                    bgActionMode = bgActionMode,
                                    isRemoveBgSelected = isRemoveBgSelected,
                                    useOriginalPhotos = item.useOriginalPhotos,
                                    onClickRemoveOrEditBg = {
                                        if (bgActionMode == BgActionMode.EDIT_BACKGROUND) {
                                            editingBgPhotoIndex = pagerState.currentPage
                                        } else {
                                            onSelectRemoveBg(pagerState.currentPage)
                                        }
                                    },
                                    onSelectOriginal = onSelectOriginal,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                )
                            }

                            ItemDetailCatalogButton(
                                isTransformingStudio = isTransformingStudio,
                                isRemovingBg = isRemovingBg,
                                isCatalogSelected = isCatalogSelected,
                                hasCurrentCatalog = hasCurrentCatalog,
                                onClick = { onSelectOrCreateCatalog(pagerState.currentPage) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            )

                            if (hasCurrentCatalog) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    AiOutputReportButton(
                                        lang = lang,
                                        onClick = { showAiReportDialog = true }
                                    )
                                }
                            }

                            if (photos.size > 1) {
                                ItemDetailThumbnailsRow(
                                    photos = photos,
                                    useOriginalPhotos = item.useOriginalPhotos,
                                    currentPage = pagerState.currentPage,
                                    onSelectPage = { idx ->
                                        scope.launch { pagerState.animateScrollToPage(idx) }
                                    },
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                ItemDetailMultiPhotoActions(
                                    currentPage = pagerState.currentPage,
                                    onEditCurrentPhoto = { onEditCurrentPhoto(pagerState.currentPage) },
                                    onSetCoverPhoto = {
                                        onSetCoverPhoto(pagerState.currentPage)
                                        scope.launch { pagerState.animateScrollToPage(0) }
                                    },
                                    onRequestDeletePhoto = { photoIndexToDelete = pagerState.currentPage },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                )
                            }
                        }

                        if (item.isWishlist) {
                            ItemDetailWishlistCard(
                                item = item,
                                isCheckingWishlistPrice = isCheckingWishlistPrice,
                                onCheckWishlistPrice = onCheckWishlistPrice,
                                onMoveToWardrobe = onMoveToWardrobe,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            )
                        }

                        ItemDetailAddPhotosCard(
                            onAddCameraPhoto = onAddCameraPhoto,
                            onAddGalleryPhotos = onAddGalleryPhotos,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        )

                        ExcludeFromOutfitsCard(
                            checked = item.excludeFromOutfits,
                            onToggle = onToggleExcludeFromOutfits,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )

                        ItemDetailDetailsCard(
                            item = item,
                            relatedOutfits = relatedOutfits,
                            onMarkWorn = onMarkWorn,
                            onEditWearCount = { showWearCountEditor = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        )
                    }
                }
            }
        }
    }

    val targetBgIdx = editingBgPhotoIndex
    if (targetBgIdx != null) {
        val origName = item.originalPhotoFileNames.getOrNull(targetBgIdx)
            ?: item.photoFileNames.getOrNull(targetBgIdx)
        val cutName = item.photoFileNames.getOrNull(targetBgIdx)
        if (origName != null) {
            BackgroundMaskEditorDialog(
                originalFileName = origName,
                currentCutoutFileName = cutName,
                onApply = { editedBmp ->
                    editingBgPhotoIndex = null
                    scope.launch {
                        val savedName = withContext(Dispatchers.IO) {
                            try {
                                ImageStorage.saveNewCutoutPngVariant(context, editedBmp)
                            } finally {
                                if (!editedBmp.isRecycled) editedBmp.recycle()
                            }
                        }
                        onManualBgEdited(targetBgIdx, savedName)
                        Toast.makeText(
                            context,
                            localizedText(lang, "Arka plan düzenlemesi uygulandı", "Background edit applied"),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onCancel = { editingBgPhotoIndex = null }
            )
        } else {
            editingBgPhotoIndex = null
        }
    }
}

@Composable
private fun ItemDetailPhotoStage(
    item: ClothingItem,
    photos: List<String>,
    pagerState: PagerState,
    onPhotoClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    isFloatingModal: Boolean = false,
    onNavigatePhoto: ((Int) -> Unit)? = null
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val stageCorner = if (isFloatingModal) ItemDetailModalSpec.STAGE_CORNER_RADIUS_DP.dp else DressKitStyle.cardCorner()
    val stageBg = when {
        !item.useOriginalPhotos -> Color.White
        isFloatingModal && !DressKitStyle.isDark() -> DressKitStyle.canvasBg()
        else -> DressKitStyle.photoBoxSurface()
    }
    val useFit = isFloatingModal || !item.useOriginalPhotos
    val imagePadding = if (isFloatingModal) 16.dp else if (item.useOriginalPhotos) 0.dp else 14.dp

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(stageCorner))
            .background(stageBg)
            .border(
                DressKitStyle.borderWidth(),
                DressKitStyle.borderColor(),
                RoundedCornerShape(stageCorner)
            )
    ) {
        BalancedHorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val fileName = photos.getOrNull(page) ?: return@BalancedHorizontalPager
            val file = remember(fileName) { ImageStorage.getPhotoFile(context, fileName) }
            AsyncImage(
                model = file,
                contentDescription = "${item.name} ${page + 1}",
                contentScale = if (useFit) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(imagePadding)
                    .clickable { onPhotoClick(fileName) }
            )
        }

        if (isFloatingModal && photos.size > 1 && onNavigatePhoto != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 10.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable { onNavigatePhoto(-1) },
                shape = CircleShape,
                color = Color(0xB8181816),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        contentDescription = localizedText(lang, "Önceki fotoğraf", "Previous photo"),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Surface(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable { onNavigatePhoto(1) },
                shape = CircleShape,
                color = Color(0xB8181816),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = localizedText(lang, "Sonraki fotoğraf", "Next photo"),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Page Counter
        Surface(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp),
            shape = RoundedCornerShape(999.dp),
            color = DressKitColors.CharcoalInk.copy(alpha = 0.8f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ZoomIn,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "${pagerState.currentPage + 1} / ${photos.size}",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun ItemDetailThumbnailsRow(
    photos: List<String>,
    useOriginalPhotos: Boolean,
    currentPage: Int,
    onSelectPage: (Int) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    thumbSize: Dp = 68.dp,
    centerItems: Boolean = false
) {
    val context = LocalContext.current
    LazyRow(
        modifier = modifier,
        contentPadding = contentPadding,
        horizontalArrangement = if (centerItems) {
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        } else {
            Arrangement.spacedBy(8.dp)
        }
    ) {
        itemsIndexed(photos) { idx, fileName ->
            val file = remember(fileName) { ImageStorage.getPhotoFile(context, fileName) }
            val isCurrent = currentPage == idx
            Box(
                modifier = Modifier
                    .size(width = thumbSize, height = thumbSize)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (useOriginalPhotos) DressKitStyle.photoBoxSurface() else Color.White)
                    .border(
                        width = if (isCurrent) 2.dp else 1.dp,
                        color = if (isCurrent) DressKitStyle.accentColor() else DressKitStyle.borderColor(),
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { onSelectPage(idx) }
            ) {
                AsyncImage(
                    model = file,
                    contentDescription = null,
                    contentScale = if (useOriginalPhotos) ContentScale.Crop else ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp)
                )
            }
        }
    }
}

@Composable
private fun ItemDetailPhotoModeRow(
    isRemovingBg: Boolean,
    isTransformingStudio: Boolean,
    bgActionMode: BgActionMode,
    isRemoveBgSelected: Boolean,
    useOriginalPhotos: Boolean,
    onClickRemoveOrEditBg: () -> Unit,
    onSelectOriginal: () -> Unit,
    modifier: Modifier = Modifier,
    unselectedContainerColor: Color = DressKitStyle.cardSurface(),
    chipCornerRadius: Dp = DressKitStyle.chipCorner(),
    itemGap: Dp = 8.dp
) {
    val lang = LocalAppLanguage.current
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(itemGap)
    ) {
        DetailModeChip(
            label = when {
                isRemovingBg -> localizedText(lang, "Temizleniyor...", "Removing BG...", "Wird entfernt...", "Suppression...", "Eliminando...", "去背景中...")
                bgActionMode == BgActionMode.EDIT_BACKGROUND -> localizedText(lang, "Arka Planı Düzenle", "Edit Background")
                else -> localizedText(lang, "Arka Planı Kaldır", "Remove Background")
            },
            icon = if (bgActionMode == BgActionMode.EDIT_BACKGROUND) Icons.Outlined.Brush else Icons.Outlined.AutoFixHigh,
            selected = isRemoveBgSelected,
            onClick = {
                if (isRemovingBg || isTransformingStudio) return@DetailModeChip
                onClickRemoveOrEditBg()
            },
            unselectedContainerColor = unselectedContainerColor,
            cornerRadius = chipCornerRadius,
            modifier = Modifier.weight(1f)
        )
        DetailModeChip(
            label = localizedText(lang, "Orijinal", "Original", "Original", "Original", "Original", "原图"),
            icon = Icons.Outlined.Photo,
            selected = useOriginalPhotos,
            onClick = onSelectOriginal,
            unselectedContainerColor = unselectedContainerColor,
            cornerRadius = chipCornerRadius,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ItemDetailCatalogButton(
    isTransformingStudio: Boolean,
    isRemovingBg: Boolean,
    isCatalogSelected: Boolean,
    hasCurrentCatalog: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = DressKitStyle.buttonCorner()
) {
    val lang = LocalAppLanguage.current
    OutlinedButton(
        onClick = onClick,
        enabled = !isTransformingStudio && !isRemovingBg,
        modifier = modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(cornerRadius),
        border = BorderStroke(1.dp, DressKitStyle.accentColor()),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (isCatalogSelected) DressKitStyle.accentColor() else DressKitStyle.accentSoft(),
            contentColor = if (isCatalogSelected) Color.White else DressKitStyle.accentColor()
        )
    ) {
        if (isTransformingStudio) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = DressKitStyle.accentColor()
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = when {
                isTransformingStudio -> localizedText(
                    lang,
                    "Katalog fotoğrafı oluşturuluyor...",
                    "Creating catalog photo...",
                    "Katalogfoto wird erstellt...",
                    "Création en cours...",
                    "Creando foto de catálogo...",
                    "正在生成商品图..."
                )
                hasCurrentCatalog -> localizedText(
                    lang,
                    "Katalog Fotoğrafı Kullan",
                    "Use Catalog Photo",
                    "Katalogfoto nutzen",
                    "Utiliser photo catalogue",
                    "Usar foto de catálogo",
                    "使用商品图"
                )
                else -> localizedText(
                    lang,
                    "Katalog Fotoğrafı Oluştur",
                    "Create Catalog Photo",
                    "Katalogfoto erstellen",
                    "Créer photo catalogue",
                    "Crear foto de catálogo",
                    "生成商品图"
                )
            },
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ItemDetailMultiPhotoActions(
    currentPage: Int,
    onEditCurrentPhoto: () -> Unit,
    onSetCoverPhoto: () -> Unit,
    onRequestDeletePhoto: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = DressKitStyle.cardSurface()
) {
    val lang = LocalAppLanguage.current
    val isEn = lang != AppLanguage.TR
    val primaryInk = DressKitStyle.primaryInk()
    val vividDanger = DressKitStyle.dangerColor()
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = onEditCurrentPhoto,
            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = containerColor,
                contentColor = primaryInk
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Crop,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = localizedText(
                    lang,
                    "Fotoğrafı Düzenle",
                    "Edit Photo",
                    "Foto bearbeiten",
                    "Modifier la photo",
                    "Editar foto",
                    "编辑照片"
                ),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (currentPage != 0) {
                OutlinedButton(
                    onClick = onSetCoverPhoto,
                    shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = containerColor,
                        contentColor = primaryInk
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.StarOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isEn) "Set Cover" else "Kapak Yap",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            OutlinedButton(
                onClick = onRequestDeletePhoto,
                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                border = BorderStroke(1.dp, vividDanger.copy(alpha = 0.65f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = containerColor,
                    contentColor = vividDanger
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isEn) "Delete Photo" else "Fotoğrafı Sil",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun ItemDetailWishlistCard(
    item: ClothingItem,
    isCheckingWishlistPrice: Boolean,
    onCheckWishlistPrice: () -> Unit,
    onMoveToWardrobe: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = DressKitStyle.cardCorner()
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val strings = appStrings()
    val isEn = lang != AppLanguage.TR
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        color = DressKitStyle.accentSoft(),
        border = BorderStroke(1.dp, DressKitStyle.accentColor().copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                    Icon(
                        imageVector = Icons.Outlined.BookmarkBorder,
                        contentDescription = null,
                        tint = DressKitStyle.accentColor(),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = strings.wishlist,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = primaryInk
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val curPriceVal = item.lastCheckedPrice.takeIf { it > 0.0 }
                        ?: PriceTrackerService.parsePrice(item.priceText)
                        ?: 0.0
                    val origPriceVal = item.effectiveOriginalPrice
                    val showSale = item.isOnSale
                    if (showSale && origPriceVal > curPriceVal + 0.5) {
                        Text(
                            text = PriceTrackerService.formatPrice(origPriceVal, item.priceText),
                            style = MaterialTheme.typography.labelMedium.copy(
                                textDecoration = TextDecoration.LineThrough
                            ),
                            color = secondaryInk
                        )
                    }
                    if (item.priceText.isNotBlank()) {
                        val discountPct = if (showSale && origPriceVal > 0.0) {
                            PriceTrackerService.calculateDiscountPercent(origPriceVal, curPriceVal)
                        } else 0
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (showSale) Color(0xFF1D6B42) else DressKitStyle.buttonBg()
                        ) {
                            Text(
                                text = if (showSale) {
                                    if (discountPct > 0) {
                                        if (isEn) "🔥 ${item.priceText} (-$discountPct%)" else "🔥 ${item.priceText} (-%$discountPct)"
                                    } else {
                                        if (isEn) "🔥 ${item.priceText} · On Sale!" else "🔥 ${item.priceText} · İndirimde!"
                                    }
                                } else item.priceText,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (showSale) Color.White else DressKitStyle.buttonFg(),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            if (item.lowestPrice > 0.0 || item.lastPriceCheckAtMs > 0L || item.priceCheckStatus.isNotBlank()) {
                val metaParts = buildList {
                    if (item.lowestPrice > 0.0) {
                        val lowFmt = PriceTrackerService.formatPrice(item.lowestPrice, item.priceText.ifBlank { item.currency })
                        add(if (isEn) "Lowest: $lowFmt" else "En düşük: $lowFmt")
                    }
                    when (item.priceCheckStatus) {
                        "dropped" -> add(if (isEn) "On Sale!" else "İndirimde!")
                        "category" -> add(if (isEn) "Category page link — paste a single product URL" else "Kategori sayfası linki — tekil ürün linki yapıştır")
                        "blocked" -> add(if (isEn) "Store blocked last check (saved price kept)" else "Son kontrolde site engelledi (kayıtlı fiyat korundu)")
                        "error" -> add(if (isEn) "Could not read price on last check (saved price kept)" else "Son kontrolde fiyat okunamadı (kayıtlı fiyat korundu)")
                        "increased" -> add(if (isEn) "Price increased" else "Fiyat arttı")
                        "unchanged", "ok" -> if (item.lastPriceCheckAtMs > 0L) {
                            add(if (isEn) "Price verified" else "Fiyat güncel")
                        }
                    }
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.priceCheckStatus == "dropped") {
                            if (DressKitStyle.isDark()) Color(0xFF52D68A) else Color(0xFF1D6B42)
                        } else secondaryInk
                    )
                }
            }

            if (PriceTrackerService.isSafeProductUrl(item.productUrl)) {
                Text(
                    text = item.productUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            SecurityGuards.openExternalUrlSafely(context, item.productUrl)
                        },
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null,
                            tint = primaryInk,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isEn) "Open Store" else "Mağazada Aç",
                            color = primaryInk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    OutlinedButton(
                        onClick = onCheckWishlistPrice,
                        enabled = !isCheckingWishlistPrice,
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        border = BorderStroke(1.dp, DressKitStyle.accentColor()),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (isCheckingWishlistPrice) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = DressKitStyle.accentColor()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsActive,
                                contentDescription = null,
                                tint = DressKitStyle.accentColor(),
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isCheckingWishlistPrice) {
                                if (isEn) "Checking..." else "Kontrol..."
                            } else {
                                if (isEn) "Check Price" else "Fiyatı Kontrol Et"
                            },
                            color = DressKitStyle.accentColor(),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            Button(
                onClick = onMoveToWardrobe,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp),
                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                colors = ButtonDefaults.buttonColors(
                    containerColor = DressKitStyle.buttonBg(),
                    contentColor = DressKitStyle.buttonFg()
                )
            ) {
                Icon(
                    imageVector = Icons.Outlined.ShoppingBag,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(strings.moveToWardrobeBtn)
            }
        }
    }
}

@Composable
private fun ItemDetailAddPhotosCard(
    onAddCameraPhoto: () -> Unit,
    onAddGalleryPhotos: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = DressKitStyle.cardSurface(),
    secondaryButtonBg: Color = Color.Transparent,
    cornerRadius: Dp = DressKitStyle.cardCorner(),
    buttonHeight: Dp = 46.dp
) {
    val lang = LocalAppLanguage.current
    val isEn = lang != AppLanguage.TR
    val primaryInk = DressKitStyle.primaryInk()
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        border = BorderStroke(DressKitStyle.borderWidth(), DressKitStyle.borderColor())
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (isEn) "Add more angles to this piece" else "Bu kıyafete yeni fotoğraf ekle",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = primaryInk
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onAddCameraPhoto,
                    modifier = Modifier
                        .weight(1f)
                        .height(buttonHeight),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DressKitStyle.buttonBg(),
                        contentColor = DressKitStyle.buttonFg()
                    )
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PhotoCamera,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isEn) "Camera" else "Kamera",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onAddGalleryPhotos,
                    modifier = Modifier
                        .weight(1f)
                        .height(buttonHeight),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = secondaryButtonBg,
                        contentColor = primaryInk
                    )
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isEn) "Gallery" else "Galeri",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemDetailDetailsCard(
    item: ClothingItem,
    relatedOutfits: List<Outfit>,
    onMarkWorn: () -> Unit,
    onEditWearCount: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = DressKitStyle.cardSurface(),
    cornerRadius: Dp = DressKitStyle.cardCorner(),
    titleFontWeight: FontWeight = FontWeight.SemiBold
) {
    val lang = LocalAppLanguage.current
    val strings = appStrings()
    val isEn = lang != AppLanguage.TR
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        border = BorderStroke(DressKitStyle.borderWidth(), DressKitStyle.borderColor())
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.name.ifBlank { item.subCategory.display(lang) },
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 20.sp,
                        fontWeight = titleFontWeight
                    ),
                    color = primaryInk,
                    modifier = Modifier.weight(1f)
                )
                if (!item.isWishlist) {
                    WearActionButton(
                        label = if (item.wearCount == 0) {
                            strings.wornBtn
                        } else {
                            "${strings.wornBtn} (${item.wearCount})"
                        },
                        onClick = onMarkWorn,
                        onLongClick = onEditWearCount,
                        filled = false,
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TagChip(item.category.display(lang))
                TagChip(item.subCategory.display(lang))
                TagChip(item.styleTag.display(lang))
                item.seasons.forEach { season ->
                    TagChip(season.display(lang))
                }
            }

            if (item.colors.isNotEmpty() || item.extractedHexes.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (isEn) "Color Palette" else "Renk Paleti",
                        style = MaterialTheme.typography.labelMedium,
                        color = secondaryInk
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item.colors.forEach { color ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ColorDot(color = color.composeColor, size = 16.dp)
                                Text(
                                    text = color.display(lang),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = primaryInk
                                )
                            }
                        }
                        if (item.colors.isEmpty()) {
                            item.extractedHexes.forEach { hex ->
                                ColorDot(color = Color(hex), size = 18.dp)
                            }
                        }
                    }
                }
            }

            if (item.notes.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (isEn) "Notes" else "Notlar",
                        style = MaterialTheme.typography.labelMedium,
                        color = secondaryInk
                    )
                    Text(
                        text = item.notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = primaryInk
                    )
                }
            }

            if (relatedOutfits.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (isEn) "Featured in Outfits" else "Kullanıldığı Kombinler",
                        style = MaterialTheme.typography.labelMedium,
                        color = secondaryInk
                    )
                    relatedOutfits.forEach { outfit ->
                        Text(
                            text = "• ${outfit.title}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = primaryInk
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailModeChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    unselectedContainerColor: Color = DressKitStyle.cardSurface(),
    cornerRadius: Dp = DressKitStyle.chipCorner()
) {
    Surface(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(cornerRadius),
        color = if (selected) DressKitStyle.buttonBg() else unselectedContainerColor,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) DressKitStyle.buttonBg() else DressKitStyle.borderColor()
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) DressKitStyle.buttonFg() else DressKitStyle.primaryInk(),
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (selected) DressKitStyle.buttonFg() else DressKitStyle.primaryInk(),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TagChip(text: String) {
    Surface(
        shape = RoundedCornerShape(DressKitStyle.chipCorner()),
        color = DressKitStyle.secondarySurface()
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = DressKitStyle.primaryInk(),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}
