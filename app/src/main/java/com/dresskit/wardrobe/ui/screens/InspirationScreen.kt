package com.dresskit.wardrobe.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.positionChanged
import com.dresskit.wardrobe.ui.components.SwipeAxis
import com.dresskit.wardrobe.ui.components.SwipeAxisLock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.Female
import androidx.compose.material.icons.outlined.Male
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.animation.animateContentSize
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.dresskit.wardrobe.data.AppFeatureKey
import com.dresskit.wardrobe.data.ColorSeason
import com.dresskit.wardrobe.data.CuratedLookbookService
import com.dresskit.wardrobe.data.FacialContrast
import com.dresskit.wardrobe.data.ImageStorage
import com.dresskit.wardrobe.data.InspirationCategory
import com.dresskit.wardrobe.data.LookbookCatalog
import com.dresskit.wardrobe.data.LookbookCatalogOrigin
import com.dresskit.wardrobe.data.LookbookGender
import com.dresskit.wardrobe.data.LookbookItem
import com.dresskit.wardrobe.data.PersonalColorAnalyzer
import com.dresskit.wardrobe.data.ResolvedLookbookCatalog
import com.dresskit.wardrobe.data.StoreSearchLinks
import com.dresskit.wardrobe.data.PersonalColorProfile
import com.dresskit.wardrobe.data.RemoteConfigState
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.GarmentColor
import com.dresskit.wardrobe.model.GenderPreference
import com.dresskit.wardrobe.model.Season
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.components.ColorDot
import com.dresskit.wardrobe.ui.components.FilterChipPill
import com.dresskit.wardrobe.ui.components.HarmonyScoreBadge
import com.dresskit.wardrobe.ui.components.RemoteAdSlotBanner
import com.dresskit.wardrobe.ui.components.WinterTitleWithSantaHat
import com.dresskit.wardrobe.ui.components.bouncyOverscroll
import com.dresskit.wardrobe.ui.components.consumeRemainingHorizontalScroll
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import com.dresskit.wardrobe.ui.theme.LocalAppLanguage
import com.dresskit.wardrobe.ui.theme.appStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt


@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InspirationScreen(
    isActiveTab: Boolean = true,
    onOpenSettings: () -> Unit,
    onOpenProfile: () -> Unit = {},
    profileAvatarBase64: String = "",
    pendingRequestsCount: Int = 0,
    unreadActivityCount: Int = 0,
    onOpenActivity: () -> Unit = {},
    preferredGender: GenderPreference = GenderPreference.UNISEX,
    persistedGender: LookbookGender? = null,
    onSelectGender: ((LookbookGender) -> Unit)? = null,
    items: List<ClothingItem> = emptyList(),
    facePhotoVersion: Int = 0,
    onPickFaceFromGallery: () -> Unit = {},
    onCaptureFaceFromCamera: () -> Unit = {},
    likedLookIds: Set<String> = emptySet(),
    dislikedLookIds: Set<String> = emptySet(),
    visitNonce: Int = 1,
    onRecordLookSwipe: (String, Boolean?) -> Unit = { _, _ -> },
    remoteConfig: RemoteConfigState = RemoteConfigState(),
    onRequireFeature: (AppFeatureKey, () -> Unit) -> Unit = { _, run -> run() },
    listState: LazyListState = rememberLazyListState(),
    openSwipeDiscoveryNonce: Int = 0,
    sidebarCollapsed: Boolean = false
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val strings = appStrings()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val responsive = DressKitStyle.responsive()
    val headerLimitMod = if (responsive.wardrobeMaxWidth != Dp.Unspecified) {
        val maxW = if (responsive.isDesktopLayout && sidebarCollapsed) {
            maxOf(responsive.wardrobeMaxWidth, 1180.dp)
        } else {
            responsive.wardrobeMaxWidth
        }
        Modifier.widthIn(max = maxW)
    } else {
        Modifier
    }
    val closetItems = remember(items) { items.filter { !it.isWishlist } }

    var localGender by rememberSaveable {
        mutableStateOf(persistedGender ?: if (preferredGender == GenderPreference.FEMALE) LookbookGender.WOMEN else LookbookGender.MEN)
    }
    val selectedGender = persistedGender ?: localGender
    val updateSelectedGender: (LookbookGender) -> Unit = { next ->
        localGender = next
        onSelectGender?.invoke(next)
    }
    var selectedCategory by rememberSaveable { mutableStateOf(InspirationCategory.ALL) }
    var selectedSeason by rememberSaveable { mutableStateOf<Season?>(null) }
    val catRowState = rememberLazyListState()
    val seasonRowState = rememberLazyListState()
    var zoomedLook by remember { mutableStateOf<LookbookItem?>(null) }
    var selectedColorForShop by remember { mutableStateOf<GarmentColor?>(null) }
    var showSwipeDiscovery by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openSwipeDiscoveryNonce) {
        if (openSwipeDiscoveryNonce > 0) {
            showSwipeDiscovery = true
        }
    }

    var isAnalyzingFace by remember(facePhotoVersion, lang) { mutableStateOf(true) }
    val personalProfile by produceState<PersonalColorProfile?>(
        initialValue = null,
        key1 = facePhotoVersion,
        key2 = lang
    ) {
        isAnalyzingFace = true
        value = withContext(Dispatchers.IO) {
            PersonalColorAnalyzer.analyzeUserPhoto(context, lang)
        }
        isAnalyzingFace = false
    }
    var overrideSeason by remember(facePhotoVersion) { mutableStateOf<ColorSeason?>(null) }
    var showAllSeasons by remember { mutableStateOf(false) }
    val activePersonalProfile = remember(personalProfile, overrideSeason, lang) {
        val base = personalProfile ?: return@remember null
        val ov = overrideSeason ?: return@remember base
        PersonalColorAnalyzer.profileForSeason(ov, base.averageSkinHex, base.faceDetected, base.contrast, lang)
    }

    fun openStoreSearchUrl(url: String) {
        com.dresskit.wardrobe.data.SecurityGuards.openExternalUrlSafely(context, url)
    }

    selectedColorForShop?.let { color ->
        val genderWord = if (selectedGender == LookbookGender.WOMEN) {
            if (lang == AppLanguage.TR) "kadın" else "women"
        } else {
            if (lang == AppLanguage.TR) "erkek" else "men"
        }
        val colorQuery = color.display(lang)
        AlertDialog(
            onDismissRequest = { selectedColorForShop = null },
            containerColor = DressKitStyle.cardSurface(),
            titleContentColor = primaryInk,
            textContentColor = secondaryInk,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ColorDot(color = color.composeColor, size = 16.dp)
                    Text("${color.display(lang)} ${localizedText(lang, "Kombin Önerileri", "Outfit Picks", "Teile", "Pièces", "Prendas", "穿搭推荐")}")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    activePersonalProfile?.summaryText?.let { summary ->
                        Text(text = summary, style = MaterialTheme.typography.bodySmall, color = primaryInk)
                    }
                    Text(
                        text = localizedText(
                            lang,
                            "Mağazalarda Ara",
                            "Search in Stores",
                            "In Shops suchen",
                            "Rechercher en boutique",
                            "Buscar en tiendas",
                            "在商店中搜索"
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = primaryInk
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StoreSearchLinks.buildStoreSearchLinks(
                            genderPrefix = genderWord,
                            rawQuery = colorQuery,
                            googleLabel = "Google Alışveriş"
                        ).forEach { (store, url) ->
                            Surface(
                                shape = RoundedCornerShape(DressKitStyle.chipCorner()),
                                color = DressKitStyle.buttonBg(),
                                modifier = Modifier.clickable { openStoreSearchUrl(url) }
                            ) {
                                Text(
                                    text = store,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DressKitStyle.buttonFg(),
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { selectedColorForShop = null },
                    shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DressKitStyle.buttonBg(),
                        contentColor = DressKitStyle.buttonFg()
                    )
                ) {
                    Text(strings.close)
                }
            }
        )
    }

    var activeCatalog by remember {
        val memCache = CuratedLookbookService.peekMemoryCache()
        mutableStateOf(
            CuratedLookbookService.resolveCatalogSource(
                liveResult = null,
                cached = memCache,
                fallbackItems = LookbookCatalog.ALL_LOOKS
            )
        )
    }

    LaunchedEffect(isActiveTab) {
        if (!isActiveTab) return@LaunchedEffect
        if (activeCatalog.origin == LookbookCatalogOrigin.BUILTIN_FALLBACK) {
            val diskCached = withContext(Dispatchers.IO) { CuratedLookbookService.readDiskCache(context) }
            if (diskCached != null && diskCached.hasLiveSync) {
                activeCatalog = CuratedLookbookService.resolveCatalogSource(
                    liveResult = null,
                    cached = diskCached,
                    fallbackItems = LookbookCatalog.ALL_LOOKS
                )
            }
        }
        val resolved = CuratedLookbookService.loadCatalog(context)
        if (resolved != activeCatalog) {
            activeCatalog = resolved
        }
    }

    val genderLooks = remember(activeCatalog, selectedGender, visitNonce) {
        val baseLooks = LookbookCatalog.looksForGender(activeCatalog.items, selectedGender)
        val seed = (System.nanoTime() xor (visitNonce.toLong() * 0x5DEECE66DL))
        baseLooks.shuffled(kotlin.random.Random(seed))
    }
    val filtered = remember(genderLooks, selectedCategory, selectedSeason) {
        LookbookCatalog.filterLooks(genderLooks, selectedCategory, selectedSeason)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DressKitStyle.canvasBg()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .then(headerLimitMod)
                .fillMaxWidth()
                .padding(horizontal = responsive.horizontalPadding)
        ) {
            Spacer(modifier = Modifier.height(if (responsive.isDesktopLayout) 22.dp else 18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    WinterTitleWithSantaHat(
                        title = localizedText(
                            lang,
                            "Kombin İlhamı",
                            "Outfit Inspiration",
                            "Outfit-Inspiration",
                            "Inspiration Tenues",
                            "Inspiración Outfits",
                            "穿搭灵感"
                        ),
                        style = MaterialTheme.typography.displaySmall,
                        color = primaryInk
                    )
                    val totalCatalogCount = activeCatalog.items.size
                    val totalCountLabel = localizedText(
                        lang,
                        "$totalCatalogCount+ Kombin",
                        "$totalCatalogCount+ Outfits",
                        "$totalCatalogCount+ Outfits",
                        "$totalCatalogCount+ Tenues",
                        "$totalCatalogCount+ Outfits",
                        "$totalCatalogCount+ 穿搭"
                    )
                    Text(
                        text = "${strings.inspirationSubtitle} · $totalCountLabel",
                        style = MaterialTheme.typography.bodyMedium,
                        color = secondaryInk
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = strings.settingsTitle,
                        tint = primaryInk
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                color = DressKitStyle.secondarySurface(),
                border = BorderStroke(DressKitStyle.borderWidth(), DressKitStyle.borderColor())
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    LookbookGender.entries.forEach { gender ->
                        val isSelected = selectedGender == gender
                        val count = LookbookCatalog.looksForGender(activeCatalog.items, gender).size
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { updateSelectedGender(gender) },
                            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                            color = if (isSelected) DressKitStyle.buttonBg() else Color.Transparent
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = when (gender) {
                                        LookbookGender.WOMEN -> Icons.Outlined.Female
                                        LookbookGender.MEN -> Icons.Outlined.Male
                                    },
                                    contentDescription = null,
                                    tint = if (isSelected) DressKitStyle.buttonFg() else primaryInk,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "${gender.label(lang)} ($count)",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    color = if (isSelected) DressKitStyle.buttonFg() else primaryInk,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .then(headerLimitMod)
                .fillMaxWidth()
                .clipToBounds()
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .bouncyOverscroll(),
                contentPadding = PaddingValues(
                    start = responsive.horizontalPadding,
                    end = responsive.horizontalPadding,
                    top = 0.dp,
                    bottom = if (responsive.isDesktopLayout) responsive.desktopBottomClearance else responsive.bottomClearanceNoFab
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "inspiration_controls_stack") {
                    val prefs = remember { context.getSharedPreferences("inspiration", android.content.Context.MODE_PRIVATE) }
                    var expanded by remember { mutableStateOf(prefs.getBoolean("faceExpanded", true)) }
                    val profile = activePersonalProfile
                    val faceFile = remember(facePhotoVersion) {
                        ImageStorage.getUserFacePhotoFile(context)
                    }
                    val capsuleBg = DressKitStyle.secondarySurface()

                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Column(
                        modifier = Modifier
                            .then(headerLimitMod)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // 3. Yüz & Ten Rengi Uyum Analizi kartı (Stil Keşfi'nin hemen üstünde)
                        Surface(
                            shape = RoundedCornerShape(DressKitStyle.cardCorner()),
                            color = DressKitStyle.cardSurface(),
                            border = BorderStroke(DressKitStyle.borderWidth(), DressKitStyle.borderColor()),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.animateContentSize().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        expanded = !expanded
                                        prefs.edit().putBoolean("faceExpanded", expanded).apply()
                                    },
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.FaceRetouchingNatural,
                                            contentDescription = null,
                                            tint = DressKitStyle.accentColor(),
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = localizedText(
                                                lang,
                                                "Yüz & Ten Rengi Uyum Analizi",
                                                "Face & Skin Tone Color Match",
                                                "Gesichts- & Hautton-Farbanalyse",
                                                "Analyse teint & couleurs",
                                                "Análisis de rostro y tono",
                                                "面容与肤色色彩匹配"
                                            ),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = primaryInk,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (faceFile.exists()) {
                                            val lastMod = faceFile.lastModified()
                                            val request = remember(facePhotoVersion, lastMod) {
                                                ImageRequest.Builder(context)
                                                    .data(faceFile)
                                                    .memoryCacheKey("face_thumb_${facePhotoVersion}_$lastMod")
                                                    .diskCacheKey("face_thumb_${facePhotoVersion}_$lastMod")
                                                    .build()
                                            }
                                            AsyncImage(
                                                model = request,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape)
                                                    .border(1.dp, DressKitStyle.borderColor(), CircleShape)
                                            )
                                        }
                                        if (profile != null) {
                                            Box(
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(profile.averageSkinHex))
                                                    .border(1.dp, DressKitStyle.borderColor(), CircleShape)
                                            )
                                        }
                                        Box(Modifier.size(24.dp).border(1.dp, DressKitStyle.borderColor(), CircleShape), contentAlignment = Alignment.Center) {
                                            Icon(
                                                if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                                                localizedText(lang, if (expanded) "Küçült" else "Büyüt", if (expanded) "Collapse" else "Expand"),
                                                modifier = Modifier.size(16.dp),
                                                tint = secondaryInk
                                            )
                                        }
                                    }
                                }
                                if (!expanded && profile != null) {
                                    Text(
                                        "${profile.seasonTitle} · ${profile.undertone.label(lang)}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = DressKitStyle.accentColor(),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (expanded) {
                                    if (profile != null) {
                                        val matchingWardrobeCount = remember(closetItems, profile) {
                                            closetItems.count { garment ->
                                                garment.colors.any { it in profile.flatteringColors }
                                            }
                                        }
                                        Text(
                                            text = "${profile.seasonTitle} · ${profile.undertone.label(lang)} · ${profile.contrast.label(lang)}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = DressKitStyle.accentColor()
                                        )
                                        Text(
                                            text = profile.summaryText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = primaryInk
                                        )
                                        Text(
                                            text = localizedText(
                                                lang,
                                                "Sana En Çok Yakışacak Renkler (dokun → ara):",
                                                "Most Flattering Colors (tap → search):",
                                                "Beste Farben für deinen Teint (tippen → suchen):",
                                                "Couleurs qui vous subliment (toucher → chercher) :",
                                                "Colores que más te favorecen (toca → buscar):",
                                                "最衬肤色的推荐色彩（点击搜索）："
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = secondaryInk
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                                            verticalArrangement = Arrangement.spacedBy(7.dp)
                                        ) {
                                            profile.flatteringColors.forEach { color ->
                                                Surface(
                                                    shape = RoundedCornerShape(DressKitStyle.chipCorner()),
                                                    color = DressKitStyle.secondarySurface(),
                                                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                                    modifier = Modifier.clickable { selectedColorForShop = color }
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                    ) {
                                                        ColorDot(color = color.composeColor, size = 12.dp)
                                                        Text(
                                                            text = color.display(lang),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = primaryInk
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (profile.avoidColors.isNotEmpty()) {
                                            Text(
                                                text = "${localizedText(lang, "Kaçınılacak Tonlar", "Avoid Tones")}: ${profile.avoidColors.joinToString(", ") { it.display(lang) }}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = secondaryInk
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(DressKitStyle.chipCorner()),
                                                color = if (showAllSeasons) DressKitStyle.accentSoft() else DressKitStyle.secondarySurface(),
                                                border = BorderStroke(1.dp, if (showAllSeasons) DressKitStyle.accentColor() else DressKitStyle.borderColor()),
                                                modifier = Modifier.clickable { showAllSeasons = !showAllSeasons }
                                            ) {
                                                Text(
                                                    text = if (showAllSeasons) {
                                                        localizedText(lang, "12 Sezonu Gizle ▲", "Hide 12 Seasons ▲")
                                                    } else {
                                                        localizedText(lang, "Daha Fazla Öneri · Tüm 12 Sezon ▼", "More Options · All 12 Seasons ▼")
                                                    },
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (showAllSeasons) DressKitStyle.accentColor() else primaryInk,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                )
                                            }
                                            if (overrideSeason != null) {
                                                Text(
                                                    text = localizedText(lang, "Otomatiğe Dön", "Reset Auto"),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = DressKitStyle.accentColor(),
                                                    modifier = Modifier.clickable { overrideSeason = null }
                                                )
                                            }
                                        }
                                        if (showAllSeasons) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                ColorSeason.entries.forEach { cs ->
                                                    val isSelected = profile.season == cs
                                                    FilterChipPill(
                                                        label = cs.shortLabel(lang),
                                                        selected = isSelected,
                                                        onClick = { overrideSeason = if (personalProfile?.season == cs) null else cs }
                                                    )
                                                }
                                            }
                                        }
                                        if (closetItems.isNotEmpty()) {
                                            Text(
                                                text = localizedText(
                                                    lang,
                                                    "Dolabındaki $matchingWardrobeCount parça ten tonunla yüksek uyumlu.",
                                                    "$matchingWardrobeCount pieces in your closet match your skin tone.",
                                                    "$matchingWardrobeCount Teile in deinem Schrank passen zu deinem Teint.",
                                                    "$matchingWardrobeCount pièces de votre dressing subliment votre teint.",
                                                    "$matchingWardrobeCount prendas de tu armario combinan con tu tono.",
                                                    "衣橱中有 $matchingWardrobeCount 件单品非常衬你的肤色。"
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = secondaryInk
                                            )
                                        }
                                    } else if (faceFile.exists() && !isAnalyzingFace) {
                                        Text(
                                            text = localizedText(
                                                lang,
                                                "Fotoğraf analiz edilemedi; lütfen daha aydınlık ve net bir fotoğraf dene.",
                                                "Could not analyze photo; please try a brighter, clearer photo.",
                                                "Foto konnte nicht analysiert werden; bitte versuche ein helleres, klareres Foto.",
                                                "Impossible d'analyser la photo ; essayez une photo plus lumineuse et nette.",
                                                "No se pudo analizar la foto; prueba una más clara y luminosa.",
                                                "无法分析该照片，请尝试更清晰明亮的照片。"
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = DressKitStyle.accentColor()
                                        )
                                    } else {
                                        Text(
                                            text = localizedText(
                                                lang,
                                                "Kendi fotoğrafını veya boy fotoğrafını yüklediğinde yüzünü ve ten alt tonunu analiz edip sana en çok yakışacak renk paletini otomatik çıkarır.",
                                                "Upload a portrait or full-body photo to analyze your face & skin tone and discover your most flattering color palette.",
                                                "Lade ein Foto hoch, um deinen Hautton zu analysieren und passende Farben zu finden.",
                                                "Ajoutez votre photo pour analyser votre teint et révéler vos couleurs idéales.",
                                                "Sube tu foto para analizar tu rostro y tono de piel y descubrir tus mejores colores.",
                                                "上传你的照片即可分析面容与肤色调，自动推荐最适合你的显白色系。"
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = secondaryInk
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                onRequireFeature(AppFeatureKey.FACE_TONE) {
                                                    onPickFaceFromGallery()
                                                }
                                            },
                                            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, tint = primaryInk, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.size(5.dp))
                                            Text(
                                                text = if (profile != null) {
                                                    localizedText(lang, "Değiştir", "Change", "Ändern", "Changer", "Cambiar", "更换照片")
                                                } else {
                                                    localizedText(lang, "Galeri", "Gallery", "Galerie", "Galerie", "Galería", "从相册选")
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                color = primaryInk,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                onRequireFeature(AppFeatureKey.FACE_TONE) {
                                                    onCaptureFaceFromCamera()
                                                }
                                            },
                                            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Outlined.PhotoCamera, contentDescription = null, tint = primaryInk, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.size(5.dp))
                                            Text(
                                                text = localizedText(lang, "Kamera", "Camera", "Kamera", "Caméra", "Cámara", "拍照"),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = primaryInk,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Stil Keşfi · Kaydır & Beğen kartı
                        val launcherPalette = rememberDiscoveryPalette()
                        val activeLikedCount = remember(activeCatalog.items, likedLookIds) {
                            CuratedLookbookService.filterLooksMatchingIds(activeCatalog.items, likedLookIds).size
                        }
                        val activeDislikedCount = remember(activeCatalog.items, dislikedLookIds) {
                            CuratedLookbookService.filterLooksMatchingIds(activeCatalog.items, dislikedLookIds).size
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onRequireFeature(AppFeatureKey.STYLE_DISCOVERY) {
                                        showSwipeDiscovery = true
                                    }
                                },
                            shape = RoundedCornerShape(DressKitStyle.chipCorner()),
                            color = DressKitStyle.accentSoft(),
                            border = BorderStroke(1.dp, DressKitStyle.accentColor().copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = DressKitStyle.accentColor(),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = localizedText(
                                            lang,
                                            "Stil Keşfi · Kaydır & Beğen",
                                            "Style Discovery · Swipe Looks",
                                            "Style Discovery · Wischen",
                                            "Découverte Style · Swiper",
                                            "Descubre Estilo · Desliza",
                                            "风格发现 · 滑动挑选"
                                        ),
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = DressKitStyle.accentColor(),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Favorite,
                                            contentDescription = null,
                                            tint = launcherPalette.likeIcon,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "$activeLikedCount",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = primaryInk,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = null,
                                            tint = launcherPalette.passIcon,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "$activeDislikedCount",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = secondaryInk,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                        // 5. Tarz ve mevsim filtre çipleri kapsülü
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = capsuleBg,
                            border = BorderStroke(DressKitStyle.borderWidth(), DressKitStyle.borderColor())
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    LazyRow(
                                        state = catRowState,
                                        modifier = Modifier.consumeRemainingHorizontalScroll(),
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        contentPadding = PaddingValues(start = 10.dp, end = 22.dp)
                                    ) {
                                        items(InspirationCategory.entries, key = { it.name }) { cat ->
                                            FilterChipPill(
                                                label = cat.label(lang),
                                                selected = selectedCategory == cat,
                                                onClick = { selectedCategory = cat }
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .width(22.dp)
                                            .height(36.dp)
                                            .background(
                                                androidx.compose.ui.graphics.Brush.horizontalGradient(
                                                    colors = listOf(Color.Transparent, capsuleBg)
                                                )
                                            )
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp)
                                        .height(1.dp)
                                        .background(DressKitStyle.borderColor().copy(alpha = 0.55f))
                                )
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    LazyRow(
                                        state = seasonRowState,
                                        modifier = Modifier.consumeRemainingHorizontalScroll(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        contentPadding = PaddingValues(start = 10.dp, end = 22.dp)
                                    ) {
                                        item(key = "SEASON_ANY") {
                                            FilterChipPill(
                                                label = localizedText(lang, "Tümü", "All", "Alle", "Tout", "Todo", "全部"),
                                                selected = selectedSeason == null,
                                                onClick = { selectedSeason = null }
                                            )
                                        }
                                        items(Season.entries, key = { it.name }) { season ->
                                            FilterChipPill(
                                                label = season.display(lang),
                                                selected = selectedSeason == season,
                                                onClick = { selectedSeason = season }
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .width(22.dp)
                                            .height(34.dp)
                                            .background(
                                                androidx.compose.ui.graphics.Brush.horizontalGradient(
                                                    colors = listOf(Color.Transparent, capsuleBg)
                                                )
                                            )
                                    )
                                }
                            }
                        }
                    }
                    }
                }

                if (remoteConfig.isBannerVisible("lookbook_top")) {
                    item(key = "lookbook_top_banner") {
                        RemoteAdSlotBanner(
                            slot = "lookbook_top",
                            config = remoteConfig,
                            lang = lang
                        )
                    }
                }

                if (responsive.inspirationColumns <= 1) {
                    items(filtered, key = { it.id }) { look ->
                        InspirationLookCard(
                            look = look,
                            lang = lang,
                            activePersonalProfile = activePersonalProfile,
                            primaryInk = primaryInk,
                            secondaryInk = secondaryInk,
                            compact = false,
                            onClick = { zoomedLook = look },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    val rows = filtered.chunked(responsive.inspirationColumns)
                    items(rows, key = { row -> row.joinToString("_") { it.id } }) { rowLooks ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            rowLooks.forEach { look ->
                                InspirationLookCard(
                                    look = look,
                                    lang = lang,
                                    activePersonalProfile = activePersonalProfile,
                                    primaryInk = primaryInk,
                                    secondaryInk = secondaryInk,
                                    compact = true,
                                    onClick = { zoomedLook = look },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(responsive.inspirationColumns - rowLooks.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSwipeDiscovery) {
        LookbookSwipeDiscoveryDialog(
            allCatalogLooks = activeCatalog.items,
            selectedGender = selectedGender,
            visitNonce = visitNonce,
            onGenderChange = { updateSelectedGender(it) },
            likedLookIds = likedLookIds,
            dislikedLookIds = dislikedLookIds,
            onRecordLookSwipe = onRecordLookSwipe,
            onInspectLook = { look -> zoomedLook = look },
            onDismiss = { showSwipeDiscovery = false }
        )
    }

    zoomedLook?.let { look ->
        val lookTitle = if (lang == AppLanguage.TR) look.trTitle else look.enTitle
        val lookPalette = if (lang == AppLanguage.TR) look.trPalette else look.enPalette
        val lookTip = if (lang == AppLanguage.TR) look.trTip else look.enTip
        val pieces = if (lang == AppLanguage.TR) look.trPieces else look.enPieces
        val genderPrefix = if (selectedGender == LookbookGender.WOMEN) {
            if (lang == AppLanguage.TR) "kadın" else "women"
        } else {
            if (lang == AppLanguage.TR) "erkek" else "men"
        }
        val detailSkinMatch = activePersonalProfile?.let { prof ->
            LookbookCatalog.computeLookSkinToneMatch(
                paletteColors = look.paletteColors,
                flatteringColors = prof.flatteringColors.toSet(),
                avoidColors = prof.avoidColors.toSet()
            )
        }
        var selectedStorePieceIdx by remember(look.id) { mutableIntStateOf(0) }

        fun openSearchUrl(url: String) {
            com.dresskit.wardrobe.data.SecurityGuards.openExternalUrlSafely(context, url)
        }

        Dialog(
            onDismissRequest = { zoomedLook = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.88f))
                    .clickable { zoomedLook = null },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 28.dp)
                        .clickable(enabled = false) {},
                    shape = RoundedCornerShape(DressKitStyle.cardCorner()),
                    color = DressKitStyle.cardSurface(),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor())
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(DressKitStyle.photoBoxSurface())
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                HarmonyScoreBadge(score = look.harmonyPercent)
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.55f)
                                ) {
                                    IconButton(onClick = { zoomedLook = null }) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = strings.close,
                                            tint = Color.White
                                        )
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 240.dp, max = 420.dp)
                                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                LookbookPhotoImage(
                                    lookId = look.id,
                                    source = look.imageUrl,
                                    contentDescription = lookTitle,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 240.dp, max = 408.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = lookTitle,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = primaryInk
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = lookPalette,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = DressKitStyle.accentColor(),
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (detailSkinMatch != null) {
                                        Surface(
                                            shape = RoundedCornerShape(DressKitStyle.chipCorner()),
                                            color = DressKitStyle.accentSoft()
                                        ) {
                                            Text(
                                                text = "${localizedText(lang, "Ten Uyumu", "Skin Match", "Hautton", "Teint", "Tono", "肤色匹配")} %$detailSkinMatch",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = DressKitStyle.accentColor(),
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                                if (look.minTempC != null && look.maxTempC != null) {
                                    Text(
                                        text = "${look.season.display(lang)} · ${look.minTempC}°C – ${look.maxTempC}°C${if (look.isUnisex) " · Unisex" else ""}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = secondaryInk
                                    )
                                }
                                if (lookTip.isNotBlank()) {
                                    Text(
                                        text = lookTip,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = secondaryInk,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }

                            Text(
                                text = localizedText(
                                    lang,
                                    "Kombin Parçaları & Benzer Ürün Ara",
                                    "Pieces & Find Similar Products",
                                    "Teile & Ähnliche Produkte",
                                    "Pièces & Articles similaires",
                                    "Prendas y Buscar similares",
                                    "穿搭单品与相似款搜索"
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = primaryInk
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                pieces.forEachIndexed { idx, piece ->
                                    val isSelectedForStores = idx == selectedStorePieceIdx
                                    Surface(
                                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                        color = if (isSelectedForStores) DressKitStyle.accentSoft() else DressKitStyle.secondarySurface(),
                                        border = BorderStroke(
                                            1.dp,
                                            if (isSelectedForStores) DressKitStyle.accentColor() else DressKitStyle.borderColor()
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { selectedStorePieceIdx = idx }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = piece,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = primaryInk,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(DressKitStyle.chipCorner()),
                                                color = DressKitStyle.cardSurface(),
                                                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                                modifier = Modifier.clickable {
                                                    openSearchUrl(StoreSearchLinks.googleShoppingUrl(genderPrefix, piece))
                                                }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Search,
                                                        contentDescription = null,
                                                        tint = DressKitStyle.accentColor(),
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                    Text(
                                                        text = "Google",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = primaryInk
                                                    )
                                                }
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(DressKitStyle.chipCorner()),
                                                color = DressKitStyle.accentSoft(),
                                                modifier = Modifier.clickable {
                                                    openSearchUrl(StoreSearchLinks.trendyolUrl(genderPrefix, piece))
                                                }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.ShoppingBag,
                                                        contentDescription = null,
                                                        tint = DressKitStyle.accentColor(),
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                    Text(
                                                        text = "Trendyol",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = DressKitStyle.accentColor()
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            val activePieceQuery = pieces.getOrElse(selectedStorePieceIdx) {
                                pieces.firstOrNull() ?: lookTitle
                            }
                            Text(
                                text = localizedText(
                                    lang,
                                    "Mağazalarda Benzer Ürün Ara ($activePieceQuery)",
                                    "Search Stores ($activePieceQuery)",
                                    "In Shops suchen ($activePieceQuery)",
                                    "Chercher en boutique ($activePieceQuery)",
                                    "Buscar en tiendas ($activePieceQuery)",
                                    "在商店搜索相似单品 ($activePieceQuery)"
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = secondaryInk
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StoreSearchLinks.buildStoreSearchLinks(
                                    genderPrefix = genderPrefix,
                                    rawQuery = activePieceQuery,
                                    googleLabel = "Google Alışveriş"
                                ).forEach { (storeLabel, storeUrl) ->
                                    Surface(
                                        shape = RoundedCornerShape(DressKitStyle.chipCorner()),
                                        color = DressKitStyle.buttonBg(),
                                        modifier = Modifier.clickable { openSearchUrl(storeUrl) }
                                    ) {
                                        Text(
                                            text = storeLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = DressKitStyle.buttonFg(),
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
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

private data class DiscoveryPalette(
    val passBg: Color,
    val passBorder: Color,
    val passIcon: Color,
    val likeBg: Color,
    val likeBorder: Color,
    val likeIcon: Color,
    val likeText: Color,
    val segmentTrackBg: Color,
    val segmentActiveBg: Color,
    val segmentActiveBorder: Color,
    val stampLikeBg: Color,
    val stampPassBg: Color
)

@Composable
private fun rememberDiscoveryPalette(): DiscoveryPalette {
    val isDark = DressKitStyle.isDark()
    val isStreet = DressKitStyle.isStreet()
    val secondary = DressKitStyle.secondarySurface()
    val card = DressKitStyle.cardSurface()
    val border = DressKitStyle.borderColor()
    return if (isDark) {
        DiscoveryPalette(
            passBg = secondary,
            passBorder = border,
            passIcon = Color(0xFFE38A83),
            likeBg = Color(0xFF3B2228),
            likeBorder = Color(0xFF6A3945),
            likeIcon = Color(0xFFF48597),
            likeText = Color(0xFFFCEEF1),
            segmentTrackBg = card,
            segmentActiveBg = if (isStreet) Color(0xFF2C323D) else Color(0xFF32322E),
            segmentActiveBorder = if (isStreet) Color(0xFF3B4352) else Color(0xFF44443E),
            stampLikeBg = Color(0xFFD44B63).copy(alpha = 0.94f),
            stampPassBg = Color(0xFF342E2E).copy(alpha = 0.92f)
        )
    } else {
        DiscoveryPalette(
            passBg = secondary,
            passBorder = border,
            passIcon = Color(0xFFC0554F),
            likeBg = Color(0xFFF9E5E8),
            likeBorder = Color(0xFFE7BDC5),
            likeIcon = Color(0xFFC63D55),
            likeText = Color(0xFF8F2237),
            segmentTrackBg = secondary,
            segmentActiveBg = card,
            segmentActiveBorder = Color(0xFFE2E2DE),
            stampLikeBg = Color(0xFFC63D55).copy(alpha = 0.94f),
            stampPassBg = Color(0xFF2D2A2A).copy(alpha = 0.90f)
        )
    }
}

@Composable
private fun DiscoverySegmentTab(
    icon: ImageVector,
    label: String,
    count: Int,
    selected: Boolean,
    activeIconTint: Color,
    palette: DiscoveryPalette,
    primaryInk: Color,
    secondaryInk: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = DressKitStyle.isDark()
    Surface(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) palette.segmentActiveBg else Color.Transparent,
        border = if (selected) BorderStroke(0.85.dp, palette.segmentActiveBorder) else null,
        shadowElevation = if (selected && !isDark) 1.dp else 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) activeIconTint else secondaryInk,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 11.5.sp,
                    lineHeight = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (selected) primaryInk else secondaryInk,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                text = "$count",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    lineHeight = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) primaryInk.copy(alpha = 0.72f) else secondaryInk.copy(alpha = 0.72f),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun DiscoveryActionPill(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    borderColor: Color,
    iconTint: Color,
    labelColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "discoveryActionPillScale"
    )
    val haptic = LocalHapticFeedback.current
    Surface(
        modifier = modifier
            .height(50.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(999.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            ),
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = labelColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun DiscoveryUndoCircle(
    enabled: Boolean,
    contentDescription: String,
    containerColor: Color,
    borderColor: Color,
    iconTint: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.93f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "discoveryUndoScale"
    )
    val haptic = LocalHapticFeedback.current
    Surface(
        modifier = Modifier
            .size(44.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.45f
            }
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            ),
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Icon(
                imageVector = Icons.Rounded.Replay,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun DiscoveryMiniChip(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    borderColor: Color,
    iconTint: Color,
    textColor: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "discoveryMiniChipScale"
    )
    Surface(
        modifier = Modifier
            .height(34.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(999.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = textColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun LookbookSwipeDiscoveryDialog(
    allCatalogLooks: List<LookbookItem>,
    selectedGender: LookbookGender,
    visitNonce: Int = 1,
    onGenderChange: (LookbookGender) -> Unit,
    likedLookIds: Set<String>,
    dislikedLookIds: Set<String>,
    onRecordLookSwipe: (String, Boolean?) -> Unit,
    onInspectLook: (LookbookItem) -> Unit,
    onDismiss: () -> Unit
) {
    val lang = LocalAppLanguage.current
    val strings = appStrings()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val palette = rememberDiscoveryPalette()

    var activeTab by rememberSaveable { mutableIntStateOf(0) } // 0=Explore, 1=Liked, 2=Disliked
    var deckVersion by remember { mutableIntStateOf(0) }
    val allLooks = allCatalogLooks
    val basePool = remember(allCatalogLooks, selectedGender) {
        LookbookCatalog.looksForGender(allCatalogLooks, selectedGender)
    }
    val baseDeck = remember(basePool, selectedGender, deckVersion, visitNonce) {
        val seed = System.nanoTime() xor ((visitNonce.toLong() + deckVersion.toLong() + 1L) * 0x5DEECE66DL)
        basePool.shuffled(kotlin.random.Random(seed))
    }
    val remainingDeck = remember(baseDeck, likedLookIds, dislikedLookIds) {
        baseDeck.filter {
            !CuratedLookbookService.isLookInIdSet(it, likedLookIds) &&
                !CuratedLookbookService.isLookInIdSet(it, dislikedLookIds)
        }
    }
    val undoStack = remember(basePool, selectedGender, deckVersion, visitNonce) { mutableStateListOf<Pair<String, Boolean>>() }

    val likedLooks = remember(allLooks, likedLookIds) {
        CuratedLookbookService.filterLooksMatchingIds(allLooks, likedLookIds)
    }
    val dislikedLooks = remember(allLooks, dislikedLookIds) {
        CuratedLookbookService.filterLooksMatchingIds(allLooks, dislikedLookIds)
    }
    val remainingCount = remainingDeck.size

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(DressKitStyle.canvasBg())
                .systemBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = DressKitStyle.accentSoft(),
                                modifier = Modifier.size(28.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = DressKitStyle.accentColor(),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            Text(
                                text = localizedText(
                                    lang,
                                    "Stil Keşfi",
                                    "Style Discovery",
                                    "Style Discovery",
                                    "Découverte Style",
                                    "Descubre Estilo",
                                    "风格发现"
                                ),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = primaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = null,
                                tint = palette.likeIcon,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = localizedText(
                                    lang,
                                    "Sağa beğen",
                                    "Swipe right: like",
                                    "Rechts: Like",
                                    "Droite : J'aime",
                                    "Derecha: Gustar",
                                    "右滑喜欢"
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = secondaryInk,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = "·",
                                style = MaterialTheme.typography.labelMedium,
                                color = secondaryInk.copy(alpha = 0.65f)
                            )
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = palette.passIcon,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = localizedText(
                                    lang,
                                    "Sola geç",
                                    "Left: pass",
                                    "Links: Nein",
                                    "Gauche : Passer",
                                    "Izquierda: Pasar",
                                    "左滑跳过"
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = secondaryInk,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onDismiss),
                        shape = CircleShape,
                        color = DressKitStyle.secondarySurface(),
                        border = BorderStroke(1.dp, DressKitStyle.borderColor())
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = strings.close,
                                tint = primaryInk,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Gender quick switcher inside Discovery
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LookbookGender.entries.forEach { gender ->
                        FilterChipPill(
                            label = gender.label(lang),
                            selected = selectedGender == gender,
                            onClick = { onGenderChange(gender) }
                        )
                    }
                }

                // Single-row Segmented Control: Discover / Liked / Passed
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = palette.segmentTrackBg,
                    border = BorderStroke(1.dp, DressKitStyle.borderColor())
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DiscoverySegmentTab(
                            icon = Icons.Rounded.Explore,
                            label = localizedText(lang, "Keşfet", "Discover", "Entdecken", "Découvrir", "Explorar", "发现"),
                            count = remainingCount,
                            selected = activeTab == 0,
                            activeIconTint = DressKitStyle.accentColor(),
                            palette = palette,
                            primaryInk = primaryInk,
                            secondaryInk = secondaryInk,
                            onClick = { activeTab = 0 },
                            modifier = Modifier.weight(0.90f)
                        )
                        DiscoverySegmentTab(
                            icon = if (activeTab == 1) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            label = localizedText(lang, "Beğendiklerim", "Liked", "Favoriten", "Aimés", "Me gusta", "喜欢"),
                            count = likedLooks.size,
                            selected = activeTab == 1,
                            activeIconTint = palette.likeIcon,
                            palette = palette,
                            primaryInk = primaryInk,
                            secondaryInk = secondaryInk,
                            onClick = { activeTab = 1 },
                            modifier = Modifier.weight(1.14f)
                        )
                        DiscoverySegmentTab(
                            icon = Icons.Rounded.Close,
                            label = localizedText(lang, "Geçtiklerim", "Passed", "Übersprungen", "Passés", "Pasados", "跳过"),
                            count = dislikedLooks.size,
                            selected = activeTab == 2,
                            activeIconTint = palette.passIcon,
                            palette = palette,
                            primaryInk = primaryInk,
                            secondaryInk = secondaryInk,
                            onClick = { activeTab = 2 },
                            modifier = Modifier.weight(0.96f)
                        )
                    }
                }

                when (activeTab) {
                    0 -> {
                        val activeLook = remainingDeck.firstOrNull()
                        if (activeLook == null) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                shape = RoundedCornerShape(DressKitStyle.cardCorner()),
                                color = DressKitStyle.cardSurface(),
                                border = BorderStroke(DressKitStyle.borderWidth(), DressKitStyle.borderColor())
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(24.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = DressKitStyle.accentColor(),
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Text(
                                        text = localizedText(
                                            lang,
                                            "Bu kategorideki tüm kombinleri keşfettin!",
                                            "You've swiped through every look here!",
                                            "Du hast alle Looks in dieser Kategorie gesehen!",
                                            "Vous avez découvert tous ces looks !",
                                            "¡Ya viste todos los looks de esta sección!",
                                            "已浏览完当前分类的所有穿搭！"
                                        ),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = primaryInk,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = localizedText(
                                            lang,
                                            "Beğendiklerini görebilir ya da listeyi sıfırlayıp yeniden karıştırabilirsin.",
                                            "View your liked outfits or reset & shuffle to discover again.",
                                            "Sieh dir deine Favoriten an oder mische die Karten neu.",
                                            "Consultez vos coups de cœur ou réinitialisez les cartes.",
                                            "Mira tus favoritos o reinicia las tarjetas.",
                                            "可查看已喜欢的穿搭，或重置列表重新随机探索。"
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = secondaryInk,
                                        textAlign = TextAlign.Center
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        DiscoveryMiniChip(
                                            icon = Icons.Rounded.Favorite,
                                            label = "${likedLooks.size}",
                                            containerColor = palette.likeBg,
                                            borderColor = palette.likeBorder,
                                            iconTint = palette.likeIcon,
                                            textColor = palette.likeText,
                                            onClick = { activeTab = 1 }
                                        )
                                        Button(
                                            onClick = {
                                                basePool.forEach { onRecordLookSwipe(it.id, null) }
                                                undoStack.clear()
                                                deckVersion++
                                            },
                                            shape = RoundedCornerShape(999.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = DressKitStyle.buttonBg(),
                                                contentColor = DressKitStyle.buttonFg()
                                            ),
                                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                                        ) {
                                            Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(localizedText(lang, "Yeniden Karıştır", "Shuffle Again", "Neu mischen", "Remélanger", "Reintentar", "重新洗牌"))
                                        }
                                    }
                                }
                            }
                        } else {
                            val title = if (lang == AppLanguage.TR) activeLook.trTitle else activeLook.enTitle
                            val paletteText = if (lang == AppLanguage.TR) activeLook.trPalette else activeLook.enPalette
                            var dragX by remember(activeLook.id) { mutableFloatStateOf(0f) }
                            val animatedX by animateFloatAsState(targetValue = dragX, label = "cardSwipeX")
                            val swipeThresholdPx = androidx.compose.ui.platform.LocalDensity.current.run { 95.dp.toPx() }

                            fun swipeCurrent(liked: Boolean) {
                                undoStack.add(activeLook.id to liked)
                                onRecordLookSwipe(activeLook.id, liked)
                                dragX = 0f
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentAlignment = Alignment.Center
                            ) {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .offset { IntOffset(animatedX.roundToInt(), 0) }
                                        .graphicsLayer {
                                            rotationZ = (animatedX / 30f).coerceIn(-12f, 12f)
                                        }
                                        .pointerInput(activeLook.id) {
                                            val minHorizPx = SwipeAxisLock.MIN_HORIZONTAL_THRESHOLD_DP.dp.toPx()
                                            val vertSlopPx = SwipeAxisLock.VERTICAL_LOCK_THRESHOLD_DP.dp.toPx()
                                            awaitEachGesture {
                                                val down = awaitFirstDown(requireUnconsumed = false)
                                                val pointerId = down.id
                                                var totalDx = 0f
                                                var totalDy = 0f
                                                var lockedAxis = SwipeAxis.UNDECIDED
                                                var cancelled = false
                                                while (true) {
                                                    val event = awaitPointerEvent()
                                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                                    if (!change.pressed) break
                                                    val delta = change.position - change.previousPosition
                                                    totalDx += delta.x
                                                    totalDy += delta.y
                                                    if (lockedAxis == SwipeAxis.UNDECIDED) {
                                                        lockedAxis = SwipeAxisLock.resolveAxis(
                                                            totalDx = totalDx,
                                                            totalDy = totalDy,
                                                            minHorizontalPx = minHorizPx,
                                                            verticalSlopPx = vertSlopPx
                                                        )
                                                    }
                                                    if (lockedAxis == SwipeAxis.VERTICAL) {
                                                        dragX = 0f
                                                        cancelled = true
                                                        break
                                                    }
                                                    if (lockedAxis == SwipeAxis.HORIZONTAL && change.positionChanged()) {
                                                        change.consume()
                                                        dragX = totalDx
                                                    }
                                                }
                                                if (!cancelled &&
                                                    lockedAxis == SwipeAxis.HORIZONTAL &&
                                                    SwipeAxisLock.shouldCommitHorizontalSwipe(totalDx, totalDy, swipeThresholdPx)
                                                ) {
                                                    if (totalDx > 0f) swipeCurrent(true) else swipeCurrent(false)
                                                } else {
                                                    dragX = 0f
                                                }
                                            }
                                        }
                                        .clickable { onInspectLook(activeLook) },
                                    shape = RoundedCornerShape(DressKitStyle.cardCorner()),
                                    color = DressKitStyle.cardSurface(),
                                    border = BorderStroke(DressKitStyle.borderWidth(), DressKitStyle.borderColor()),
                                    shadowElevation = 4.dp
                                ) {
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        LookbookPhotoImage(
                                            lookId = activeLook.id,
                                            source = activeLook.imageUrl,
                                            contentDescription = title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )

                                        if (animatedX > 36f) {
                                            Surface(
                                                modifier = Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(18.dp),
                                                shape = RoundedCornerShape(12.dp),
                                                color = palette.stampLikeBg
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Favorite,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                    Text(
                                                        text = localizedText(lang, "BEĞENDİM", "LIKED", "GEFÄLLT", "J'AIME", "ME GUSTA", "喜欢"),
                                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                        color = Color.White
                                                    )
                                                }
                                            }
                                        } else if (animatedX < -36f) {
                                            Surface(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(18.dp),
                                                shape = RoundedCornerShape(12.dp),
                                                color = palette.stampPassBg
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                    Text(
                                                        text = localizedText(lang, "GEÇ", "PASS", "NEIN", "PASSER", "PASAR", "跳过"),
                                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                        color = Color.White
                                                    )
                                                }
                                            }
                                        }

                                        // Bottom overlay info strip
                                        Surface(
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            shape = RoundedCornerShape(14.dp),
                                            color = DressKitStyle.cardSurface().copy(alpha = 0.90f),
                                            border = BorderStroke(1.dp, DressKitStyle.borderColor())
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = activeLook.category.label(lang),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = DressKitStyle.accentColor()
                                                    )
                                                    HarmonyScoreBadge(score = activeLook.harmonyPercent)
                                                }
                                                Text(
                                                    text = title,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = primaryInk,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = paletteText,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = secondaryInk,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Refined Minimal Action Bar: Pass / Undo / Like
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                DiscoveryActionPill(
                                    icon = Icons.Rounded.Close,
                                    label = localizedText(lang, "Geç", "Pass", "Nein", "Passer", "Pasar", "跳过"),
                                    containerColor = palette.passBg,
                                    borderColor = palette.passBorder,
                                    iconTint = palette.passIcon,
                                    labelColor = primaryInk,
                                    onClick = { swipeCurrent(false) },
                                    modifier = Modifier.weight(1f)
                                )
                                DiscoveryUndoCircle(
                                    enabled = undoStack.isNotEmpty(),
                                    contentDescription = localizedText(lang, "Geri Al", "Undo", "Zurück", "Annuler", "Deshacer", "撤销"),
                                    containerColor = palette.passBg,
                                    borderColor = palette.passBorder,
                                    iconTint = if (undoStack.isNotEmpty()) primaryInk else secondaryInk,
                                    onClick = {
                                        if (undoStack.isNotEmpty()) {
                                            val (prevId, _) = undoStack.removeAt(undoStack.lastIndex)
                                            onRecordLookSwipe(prevId, null)
                                        }
                                    }
                                )
                                DiscoveryActionPill(
                                    icon = Icons.Rounded.Favorite,
                                    label = localizedText(lang, "Beğen", "Like", "Like", "J'aime", "Gustar", "喜欢"),
                                    containerColor = palette.likeBg,
                                    borderColor = palette.likeBorder,
                                    iconTint = palette.likeIcon,
                                    labelColor = palette.likeText,
                                    onClick = { swipeCurrent(true) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    1 -> {
                        SwipeHistoryList(
                            looks = likedLooks,
                            isLikedList = true,
                            lang = lang,
                            palette = palette,
                            primaryInk = primaryInk,
                            secondaryInk = secondaryInk,
                            onInspect = onInspectLook,
                            onToggle = { id, toLiked -> onRecordLookSwipe(id, toLiked) },
                            emptyMessage = localizedText(
                                lang,
                                "Henüz beğendiğin kombin yok. Keşfet'ten sağa kaydır!",
                                "No liked looks yet. Swipe right in Discover!",
                                "Noch keine Favoriten. Wische nach rechts!",
                                "Aucun look aimé. Glissez à droite !",
                                "Aún sin favoritos. ¡Desliza a la derecha!",
                                "暂无喜欢的穿搭，去“发现”右滑收藏吧！"
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    else -> {
                        SwipeHistoryList(
                            looks = dislikedLooks,
                            isLikedList = false,
                            lang = lang,
                            palette = palette,
                            primaryInk = primaryInk,
                            secondaryInk = secondaryInk,
                            onInspect = onInspectLook,
                            onToggle = { id, toLiked -> onRecordLookSwipe(id, toLiked) },
                            emptyMessage = localizedText(
                                lang,
                                "Geçtiğin kombin bulunmuyor.",
                                "No passed looks.",
                                "Keine übersprungenen Looks.",
                                "Aucun look passé.",
                                "Sin looks pasados.",
                                "暂无跳过的穿搭。"
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SwipeHistoryList(
    looks: List<LookbookItem>,
    isLikedList: Boolean,
    lang: AppLanguage,
    palette: DiscoveryPalette,
    primaryInk: Color,
    secondaryInk: Color,
    onInspect: (LookbookItem) -> Unit,
    onToggle: (String, Boolean?) -> Unit,
    emptyMessage: String,
    modifier: Modifier = Modifier
) {
    val isDark = DressKitStyle.isDark()
    if (looks.isEmpty()) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = DressKitStyle.cardSurface(),
            border = BorderStroke(1.dp, DressKitStyle.borderColor())
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isLikedList) palette.likeBg else palette.passBg,
                    border = BorderStroke(1.dp, if (isLikedList) palette.likeBorder else palette.passBorder),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isLikedList) Icons.Rounded.FavoriteBorder else Icons.Rounded.Explore,
                            contentDescription = null,
                            tint = if (isLikedList) palette.likeIcon else secondaryInk,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Text(
                    text = emptyMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondaryInk,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 2.dp)
    ) {
        items(looks, key = { it.id }) { look ->
            val title = if (lang == AppLanguage.TR) look.trTitle else look.enTitle
            val lookPalette = if (lang == AppLanguage.TR) look.trPalette else look.enPalette
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onInspect(look) },
                shape = RoundedCornerShape(16.dp),
                color = DressKitStyle.cardSurface(),
                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                shadowElevation = if (isDark) 0.dp else 1.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LookbookPhotoImage(
                        lookId = look.id,
                        source = look.imageUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(76.dp, 98.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(0.8.dp, DressKitStyle.borderColor(), RoundedCornerShape(14.dp))
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 14.sp,
                                    lineHeight = 19.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = primaryInk,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = lookPalette,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                ),
                                color = secondaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isLikedList) {
                                DiscoveryMiniChip(
                                    icon = Icons.Rounded.Close,
                                    label = localizedText(lang, "Çıkar", "Remove", "Entfernen", "Retirer", "Quitar", "移除"),
                                    containerColor = palette.passBg,
                                    borderColor = palette.passBorder,
                                    iconTint = palette.passIcon,
                                    textColor = primaryInk,
                                    onClick = { onToggle(look.id, false) }
                                )
                                DiscoveryMiniChip(
                                    icon = Icons.Rounded.Replay,
                                    label = localizedText(lang, "Sıfırla", "Reset", "Reset", "Reset", "Reset", "重置"),
                                    containerColor = palette.passBg,
                                    borderColor = palette.passBorder,
                                    iconTint = secondaryInk,
                                    textColor = primaryInk,
                                    onClick = { onToggle(look.id, null) }
                                )
                            } else {
                                DiscoveryMiniChip(
                                    icon = Icons.Rounded.Favorite,
                                    label = localizedText(lang, "Beğen", "Like", "Gefällt", "Aimer", "Gustar", "喜欢"),
                                    containerColor = palette.likeBg,
                                    borderColor = palette.likeBorder,
                                    iconTint = palette.likeIcon,
                                    textColor = palette.likeText,
                                    onClick = { onToggle(look.id, true) }
                                )
                                DiscoveryMiniChip(
                                    icon = Icons.Rounded.Replay,
                                    label = localizedText(lang, "Sıfırla", "Reset", "Reset", "Reset", "Reset", "重置"),
                                    containerColor = palette.passBg,
                                    borderColor = palette.passBorder,
                                    iconTint = secondaryInk,
                                    textColor = primaryInk,
                                    onClick = { onToggle(look.id, null) }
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
private fun InspirationLookCard(
    look: LookbookItem,
    lang: AppLanguage,
    activePersonalProfile: PersonalColorProfile?,
    primaryInk: Color,
    secondaryInk: Color,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val skinMatch = remember(look.id, activePersonalProfile) {
        activePersonalProfile?.let { prof ->
            LookbookCatalog.computeLookSkinToneMatch(
                paletteColors = look.paletteColors,
                flatteringColors = prof.flatteringColors.toSet(),
                avoidColors = prof.avoidColors.toSet()
            )
        }
    }
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(DressKitStyle.cardCorner()),
        color = DressKitStyle.cardSurface(),
        border = BorderStroke(DressKitStyle.borderWidth(), DressKitStyle.borderColor()),
        shadowElevation = if (DressKitStyle.isStreet()) 0.dp else 1.dp
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 212.dp else 256.dp)
                    .clip(
                        RoundedCornerShape(
                            topStart = DressKitStyle.cardCorner(),
                            topEnd = DressKitStyle.cardCorner()
                        )
                    )
                    .background(DressKitStyle.photoBoxSurface())
            ) {
                LookbookPhotoImage(
                    lookId = look.id,
                    source = look.imageUrl,
                    contentDescription = if (lang == AppLanguage.TR) look.trTitle else look.enTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(if (compact) 8.dp else 12.dp),
                    shape = RoundedCornerShape(DressKitStyle.chipCorner()),
                    color = DressKitStyle.cardSurface().copy(alpha = 0.92f)
                ) {
                    Text(
                        text = look.category.label(lang),
                        style = MaterialTheme.typography.labelSmall,
                        color = primaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = if (compact) 8.dp else 10.dp, vertical = 4.dp)
                    )
                }

                HarmonyScoreBadge(
                    score = look.harmonyPercent,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(if (compact) 8.dp else 12.dp)
                )

                if (skinMatch != null) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(if (compact) 8.dp else 12.dp),
                        shape = RoundedCornerShape(DressKitStyle.chipCorner()),
                        color = Color(0xFF14161A).copy(alpha = 0.78f)
                    ) {
                        Text(
                            text = "${localizedText(lang, "Ten Uyumu", "Skin Match", "Hautton", "Teint", "Tono", "肤色匹配")} %$skinMatch",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(if (compact) 12.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (lang == AppLanguage.TR) look.trTitle else look.enTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = primaryInk,
                        maxLines = if (compact) 2 else 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        look.colorDots.take(if (compact) 3 else 5).forEach { dot ->
                            ColorDot(color = dot, size = if (compact) 10.dp else 12.dp)
                        }
                    }
                }

                Text(
                    text = buildString {
                        append(if (lang == AppLanguage.TR) look.trPalette else look.enPalette)
                        if (look.minTempC != null && look.maxTempC != null) {
                            append(" · ")
                            append(look.minTempC)
                            append("°–")
                            append(look.maxTempC)
                            append("°C")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = DressKitStyle.accentColor(),
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis
                )

                val pieces = if (lang == AppLanguage.TR) look.trPieces else look.enPieces
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    pieces.take(if (compact) 3 else pieces.size).forEach { piece ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = secondaryInk,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = piece,
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryInk,
                                maxLines = if (compact) 1 else 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                val tipText = if (lang == AppLanguage.TR) look.trTip else look.enTip
                if (tipText.isNotBlank() && !compact) {
                    Text(
                        text = tipText,
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryInk,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LookbookPhotoImage(
    lookId: String,
    source: String,
    contentDescription: String,
    contentScale: ContentScale,
    modifier: Modifier = Modifier
) {
    val isSafe = remember(source) { CuratedLookbookService.isSafeLookbookImageSource(source) }
    if (!isSafe) {
        Box(modifier = modifier.background(DressKitStyle.photoBoxSurface()))
        return
    }
    if (source.startsWith("data:image/", ignoreCase = true)) {
        val decoded by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = lookId, key2 = source) {
            value = withContext(Dispatchers.IO) {
                CuratedLookbookService.decodeDataUrlBitmapCached(lookId, source)
            }
        }
        val bmp = decoded
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = modifier
            )
        } else {
            Box(modifier = modifier.background(DressKitStyle.photoBoxSurface()))
        }
    } else {
        AsyncImage(
            model = source,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    }
}
