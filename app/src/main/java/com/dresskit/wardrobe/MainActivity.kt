package com.dresskit.wardrobe

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import com.dresskit.wardrobe.ui.components.BalancedHorizontalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.dresskit.wardrobe.data.AccountAuthService
import com.dresskit.wardrobe.ui.components.DesktopCtaAction
import com.dresskit.wardrobe.ui.components.DesktopSidebar
import com.dresskit.wardrobe.ui.navigation.AppBackAction
import com.dresskit.wardrobe.ui.navigation.WardrobeViewState
import com.dresskit.wardrobe.ui.navigation.resolveAppBackAction
import com.dresskit.wardrobe.data.AiStudioService
import com.dresskit.wardrobe.data.AnalyticsService
import com.dresskit.wardrobe.data.AppFeatureKey
import com.dresskit.wardrobe.data.AppUpdateInfo
import com.dresskit.wardrobe.data.AppUpdateManager
import com.dresskit.wardrobe.data.StoreUpdateNotice
import com.dresskit.wardrobe.data.CuratedLookbookService
import com.dresskit.wardrobe.data.LookbookCatalog
import com.dresskit.wardrobe.data.ImageStorage
import com.dresskit.wardrobe.data.OutfitRecommendationEngine
import com.dresskit.wardrobe.data.PersonalColorAnalyzer
import com.dresskit.wardrobe.data.PersonalColorProfile
import com.dresskit.wardrobe.data.PriceTrackerService
import com.dresskit.wardrobe.data.RemoteConfigManager
import com.dresskit.wardrobe.data.RemoteConfigState
import com.dresskit.wardrobe.data.SavedPhotoPair
import com.dresskit.wardrobe.data.SecurityGuards
import com.dresskit.wardrobe.data.DirectMessageService
import com.dresskit.wardrobe.data.SocialNotificationService
import com.dresskit.wardrobe.data.SocialProfileService
import com.dresskit.wardrobe.data.StudioCutoutProcessor
import com.dresskit.wardrobe.data.WardrobeRepository
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.AppThemeMode
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.DeepLinkTarget
import com.dresskit.wardrobe.model.GenderPreference
import com.dresskit.wardrobe.model.LocalProfileConfig
import com.dresskit.wardrobe.model.Outfit
import com.dresskit.wardrobe.model.Season
import com.dresskit.wardrobe.model.SocialPostData
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.components.CHILD_SAFETY_WEB_URL
import com.dresskit.wardrobe.ui.components.DELETE_ACCOUNT_WEB_URL
import com.dresskit.wardrobe.ui.components.PRIVACY_WEB_URL
import com.dresskit.wardrobe.ui.components.AppUpdateDialog
import com.dresskit.wardrobe.ui.components.PlayStoreUpdateDialog
import com.dresskit.wardrobe.ui.components.ImageCropperDialog
import com.dresskit.wardrobe.ui.components.RemoteProGateDialog
import com.dresskit.wardrobe.ui.components.VirtualTryOn3DDialog
import com.dresskit.wardrobe.ui.components.WinterDockMiniOrnamentsOverlay
import com.dresskit.wardrobe.ui.components.WinterDockSnowBridge
import com.dresskit.wardrobe.ui.components.WinterSnowfallOverlay
import com.dresskit.wardrobe.ui.components.WinterThemePreferences
import com.dresskit.wardrobe.ui.components.WinterTopGarlandOverlay
import com.dresskit.wardrobe.ui.screens.ActivityHeartDialog
import com.dresskit.wardrobe.ui.screens.AddEditItemScreen
import com.dresskit.wardrobe.ui.screens.DirectMessageChatDialog
import com.dresskit.wardrobe.ui.screens.DirectMessageInboxDialog
import com.dresskit.wardrobe.ui.screens.DiscoverUsersDialog
import com.dresskit.wardrobe.ui.screens.ForwardPostToDmDialog
import com.dresskit.wardrobe.ui.screens.InspirationScreen
import com.dresskit.wardrobe.ui.screens.ItemDetailScreen
import com.dresskit.wardrobe.data.LookbookGender
import com.dresskit.wardrobe.ui.screens.OtherProfileDialog
import com.dresskit.wardrobe.ui.screens.OutfitDetailScreen
import com.dresskit.wardrobe.ui.screens.OutfitsScreen
import com.dresskit.wardrobe.ui.screens.PaletteStatsScreen
import com.dresskit.wardrobe.ui.screens.AccountSecurityCard
import com.dresskit.wardrobe.ui.screens.ProfileHubScreen
import com.dresskit.wardrobe.ui.screens.ReplyPostInDmDialog
import com.dresskit.wardrobe.ui.screens.ShareGarmentDialog
import com.dresskit.wardrobe.ui.screens.ShareOutfitDialog
import com.dresskit.wardrobe.ui.screens.SharedItemViewerDialog
import com.dresskit.wardrobe.ui.screens.SharedOutfitViewerDialog
import com.dresskit.wardrobe.ui.screens.SinglePostDeepLinkDialog
import com.dresskit.wardrobe.ui.screens.SocialFeedScreen
import com.dresskit.wardrobe.ui.screens.UserAvatarCircle
import com.dresskit.wardrobe.ui.screens.WardrobeScreen
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import com.dresskit.wardrobe.ui.theme.DressKitTheme
import com.dresskit.wardrobe.ui.theme.LocalAppLanguage
import com.dresskit.wardrobe.ui.theme.STUDIO_ECOMMERCE_PROMPT
import com.dresskit.wardrobe.ui.theme.appStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val PREFS_NAME = "dolabim_prefs"
private const val KEY_THEME_MODE = "theme_mode"
private const val KEY_APP_LANGUAGE = "app_language"
private const val KEY_GENDER_PREF = "gender_pref"
private const val KEY_GENDER_USER_SET = "gender_user_set"
private const val KEY_LIKED_LOOK_IDS = "liked_look_ids"
private const val KEY_DISLIKED_LOOK_IDS = "disliked_look_ids"
private const val KEY_LOOK_GENDER = "inspiration_look_gender"

private enum class PhotoTarget {
    NEW_SEPARATE_ITEMS_FROM_HOME,
    APPEND_TO_OPEN_DRAFT,
    APPEND_TO_EXISTING_ITEM,
    EDIT_SINGLE_DRAFT_PHOTO,
    EDIT_SINGLE_EXISTING_ITEM_PHOTO,
    USER_BODY_PHOTO,
    USER_FACE_PHOTO,
    USER_AVATAR_PHOTO,
    CUSTOM_SHOWCASE_PHOTO
}

private data class CropSession(
    val bitmaps: List<Bitmap>,
    val currentIndex: Int,
    val target: PhotoTarget,
    val targetItemId: String? = null,
    val targetPhotoIndex: Int = -1,
    val accumulatedSaved: MutableList<SavedPhotoPair> = mutableListOf()
)

private data class OutfitDetailState(
    val title: String,
    val items: List<ClothingItem>,
    val existingOutfitId: String?
)

internal data class ShareOutfitRequest(
    val title: String,
    val items: List<ClothingItem>,
    val harmonyScore: Int,
    val weatherLabel: String = ""
)

class MainActivity : ComponentActivity() {
    private val pendingDeepLinkFlow = MutableStateFlow<String?>(null)
    private val pendingOpenActivityHeartFlow = MutableStateFlow(false)
    private val pendingOpenDmUidFlow = MutableStateFlow<String?>(null)
    private val pendingOpenItemIdFlow = MutableStateFlow<String?>(null)
    private var pendingOAuthResumeCheck: Runnable? = null

    private fun cancelPendingOAuthResumeCheck() {
        pendingOAuthResumeCheck?.let { window.decorView.removeCallbacks(it) }
        pendingOAuthResumeCheck = null
    }

    override fun onStart() {
        super.onStart()
        AnalyticsService.onAppForeground(applicationContext)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO).launch {
            runCatching { DirectMessageService.setMyOnlinePresence(applicationContext, true) }
        }
    }

    override fun onResume() {
        super.onResume()
        cancelPendingOAuthResumeCheck()
        if (com.dresskit.wardrobe.data.OAuthAuthService.hasPendingOAuthFlow()) {
            val check = Runnable {
                pendingOAuthResumeCheck = null
                com.dresskit.wardrobe.data.OAuthAuthService.notifyActivityResumedWithoutCallback()
            }
            pendingOAuthResumeCheck = check
            window.decorView.postDelayed(check, 1000L)
        }
    }

    override fun onStop() {
        AnalyticsService.onAppBackground(applicationContext)
        SocialNotificationService.schedulePeriodicChecks(applicationContext, forceUpdate = false)
        PriceTrackerService.schedulePeriodicPriceCheck(applicationContext, forceUpdate = false)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO).launch {
            runCatching { DirectMessageService.setMyOnlinePresence(applicationContext, false) }
        }
        super.onStop()
    }

    override fun onDestroy() {
        cancelPendingOAuthResumeCheck()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (com.dresskit.wardrobe.data.OAuthAuthService.isOAuthCallbackIntent(intent)) {
            cancelPendingOAuthResumeCheck()
            com.dresskit.wardrobe.data.OAuthAuthService.handleIncomingCallbackIntent(applicationContext, intent)
            return
        }
        intent.dataString?.let {
            pendingDeepLinkFlow.value = it
            AnalyticsService.recordLaunchTrafficSource(hasDeepLink = true)
        }
        if (intent.getBooleanExtra(SocialNotificationService.EXTRA_OPEN_ACTIVITY_HEART, false)) {
            pendingOpenActivityHeartFlow.value = true
        }
        intent.getStringExtra(SocialNotificationService.EXTRA_OPEN_DM_UID)?.takeIf { it.isNotBlank() }?.let {
            pendingOpenDmUidFlow.value = it
        }
        intent.getStringExtra(PriceTrackerService.EXTRA_OPEN_ITEM_ID)
            ?.takeIf { PriceTrackerService.isSafeOpenItemId(it) }
            ?.let {
                pendingOpenItemIdFlow.value = it
                intent.removeExtra(PriceTrackerService.EXTRA_OPEN_ITEM_ID)
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AnalyticsService.markAppLaunchStart()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.decorView.filterTouchesWhenObscured = true
        if (com.dresskit.wardrobe.data.OAuthAuthService.isOAuthCallbackIntent(intent)) {
            com.dresskit.wardrobe.data.OAuthAuthService.handleIncomingCallbackIntent(applicationContext, intent)
            AnalyticsService.recordLaunchTrafficSource(hasDeepLink = false)
        } else {
            val rawDeepLink = intent?.dataString?.takeIf { it.isNotBlank() }
            if (rawDeepLink != null) {
                pendingDeepLinkFlow.value = rawDeepLink
            }
            AnalyticsService.recordLaunchTrafficSource(hasDeepLink = rawDeepLink != null)
        }
        if (intent?.getBooleanExtra(SocialNotificationService.EXTRA_OPEN_ACTIVITY_HEART, false) == true) {
            pendingOpenActivityHeartFlow.value = true
        }
        intent?.getStringExtra(SocialNotificationService.EXTRA_OPEN_DM_UID)?.takeIf { it.isNotBlank() }?.let {
            pendingOpenDmUidFlow.value = it
        }
        if (savedInstanceState == null) {
            intent?.getStringExtra(PriceTrackerService.EXTRA_OPEN_ITEM_ID)
                ?.takeIf { PriceTrackerService.isSafeOpenItemId(it) }
                ?.let {
                    pendingOpenItemIdFlow.value = it
                    intent?.removeExtra(PriceTrackerService.EXTRA_OPEN_ITEM_ID)
                }
        }

        Coil.setImageLoader {
            ImageLoader.Builder(applicationContext)
                .memoryCache {
                    MemoryCache.Builder(applicationContext)
                        .maxSizePercent(0.25)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(applicationContext.cacheDir.resolve("image_cache"))
                        .maxSizeBytes(80L * 1024L * 1024L)
                        .build()
                }
                .allowHardware(true)
                .crossfade(true)
                .build()
        }

        val repository = WardrobeRepository(applicationContext)
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val initialTheme = runCatching {
            AppThemeMode.valueOf(prefs.getString(KEY_THEME_MODE, AppThemeMode.MODERN.name) ?: AppThemeMode.MODERN.name)
        }.getOrDefault(AppThemeMode.MODERN)
        val initialLang = runCatching {
            AppLanguage.valueOf(prefs.getString(KEY_APP_LANGUAGE, AppLanguage.TR.name) ?: AppLanguage.TR.name)
        }.getOrDefault(AppLanguage.TR)
        val initialGenderPref = runCatching {
            GenderPreference.valueOf(prefs.getString(KEY_GENDER_PREF, GenderPreference.UNISEX.name) ?: GenderPreference.UNISEX.name)
        }.getOrDefault(GenderPreference.UNISEX)
        val initialGenderUserSet = prefs.getBoolean(KEY_GENDER_USER_SET, false)
        val initialLookGender = runCatching {
            prefs.getString(KEY_LOOK_GENDER, null)?.let { LookbookGender.valueOf(it) }
        }.getOrNull()
        val initialWinterTheme = WinterThemePreferences.isEnabled(applicationContext)

        setContent {
            var themeMode by remember { mutableStateOf(initialTheme) }
            var appLanguage by remember { mutableStateOf(initialLang) }
            var savedGenderPref by remember { mutableStateOf(initialGenderPref) }
            var genderUserSet by remember { mutableStateOf(initialGenderUserSet) }
            var savedLookGender by remember { mutableStateOf(initialLookGender) }
            var winterThemeEnabled by remember { mutableStateOf(initialWinterTheme) }

            val incomingDeepLink by pendingDeepLinkFlow.collectAsState()
            val openHeartFlag by pendingOpenActivityHeartFlow.collectAsState()
            val incomingOpenDmUid by pendingOpenDmUidFlow.collectAsState()
            val incomingOpenItemId by pendingOpenItemIdFlow.collectAsState()

            DressKitTheme(
                themeMode = themeMode,
                language = appLanguage,
                winterThemeEnabled = winterThemeEnabled
            ) {
                DressKitApp(
                    repository = repository,
                    themeMode = themeMode,
                    savedGenderPref = savedGenderPref,
                    genderUserSet = genderUserSet,
                    savedLookGender = savedLookGender,
                    winterThemeEnabled = winterThemeEnabled,
                    incomingDeepLinkUri = incomingDeepLink,
                    onConsumeDeepLink = { pendingDeepLinkFlow.value = null },
                    incomingOpenActivityHeart = openHeartFlag,
                    onConsumeActivityHeart = { pendingOpenActivityHeartFlow.value = false },
                    incomingOpenDmUid = incomingOpenDmUid,
                    onConsumeOpenDmUid = { pendingOpenDmUidFlow.value = null },
                    incomingOpenItemId = incomingOpenItemId,
                    onConsumeOpenItemId = { pendingOpenItemIdFlow.value = null },
                    onChangeTheme = { next ->
                        themeMode = next
                        prefs.edit().putString(KEY_THEME_MODE, next.name).apply()
                    },
                    onChangeLanguage = { next ->
                        appLanguage = next
                        prefs.edit().putString(KEY_APP_LANGUAGE, next.name).apply()
                    },
                    onChangeGender = { next, isExplicit ->
                        savedGenderPref = next
                        genderUserSet = isExplicit
                        val editor = prefs.edit()
                            .putString(KEY_GENDER_PREF, next.name)
                            .putBoolean(KEY_GENDER_USER_SET, isExplicit)
                        if (isExplicit && (next == GenderPreference.MALE || next == GenderPreference.FEMALE)) {
                            val mapped = if (next == GenderPreference.FEMALE) LookbookGender.WOMEN else LookbookGender.MEN
                            savedLookGender = mapped
                            editor.putString(KEY_LOOK_GENDER, mapped.name)
                        }
                        editor.apply()
                    },
                    onChangeLookGender = { next ->
                        savedLookGender = next
                        prefs.edit().putString(KEY_LOOK_GENDER, next.name).apply()
                    },
                    onChangeWinterTheme = { enabled ->
                        winterThemeEnabled = enabled
                        WinterThemePreferences.setEnabled(applicationContext, enabled)
                    }
                )
            }
        }
    }
}

@Composable
private fun DressKitApp(
    repository: WardrobeRepository,
    themeMode: AppThemeMode,
    savedGenderPref: GenderPreference,
    genderUserSet: Boolean,
    savedLookGender: LookbookGender? = null,
    winterThemeEnabled: Boolean = true,
    incomingDeepLinkUri: String? = null,
    onConsumeDeepLink: () -> Unit = {},
    incomingOpenActivityHeart: Boolean = false,
    onConsumeActivityHeart: () -> Unit = {},
    incomingOpenDmUid: String? = null,
    onConsumeOpenDmUid: () -> Unit = {},
    incomingOpenItemId: String? = null,
    onConsumeOpenItemId: () -> Unit = {},
    onChangeTheme: (AppThemeMode) -> Unit,
    onChangeLanguage: (AppLanguage) -> Unit,
    onChangeGender: (GenderPreference, Boolean) -> Unit,
    onChangeLookGender: (LookbookGender) -> Unit = {},
    onChangeWinterTheme: (Boolean) -> Unit = {}
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val strings = appStrings()
    val isEn = lang != AppLanguage.TR
    val scope = rememberCoroutineScope()

    val items by repository.items.collectAsState()
    val outfits by repository.outfits.collectAsState()
    val isRepositoryLoaded by repository.isLoaded.collectAsState()
    val inferredGender = remember(items) {
        OutfitRecommendationEngine.inferWardrobeGender(items.filter { !it.isWishlist })
    }
    val activeGender = if (genderUserSet) savedGenderPref else inferredGender
    val activeLookGender = savedLookGender
        ?: if (activeGender == GenderPreference.FEMALE) LookbookGender.WOMEN else LookbookGender.MEN

    var showSplash by remember { mutableStateOf(true) }
    var isCheckingPrices by remember { mutableStateOf(false) }
    var priceCheckProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var draftFetchedOriginalPrice by remember { mutableStateOf(0.0) }
    var draftFetchedCurrency by remember { mutableStateOf("TRY") }
    var isTransformingStudio by remember { mutableStateOf(false) }
    var isRemovingBg by remember { mutableStateOf(false) }
    var analyticsEnabled by remember { mutableStateOf(AnalyticsService.isEnabled(context)) }
    var userProfile by remember { mutableStateOf(SocialProfileService.loadLocalProfile(context)) }
    val social = remember { SocialOverlayState() }
    var activeDmPartnerUid by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(incomingOpenActivityHeart) {
        if (incomingOpenActivityHeart) {
            social.showActivityHeartDialog = true
            onConsumeActivityHeart()
        }
    }

    LaunchedEffect(incomingOpenDmUid) {
        if (!incomingOpenDmUid.isNullOrBlank()) {
            activeDmPartnerUid = incomingOpenDmUid
            onConsumeOpenDmUid()
        }
    }

    LaunchedEffect(incomingDeepLinkUri) {
        if (!incomingDeepLinkUri.isNullOrBlank()) {
            SocialProfileService.parseDeepLink(incomingDeepLinkUri)?.let { social.handleIncomingTarget(it) }
            onConsumeDeepLink()
        }
    }

    LaunchedEffect(isRepositoryLoaded, items, outfits, themeMode, lang, userProfile.username, userProfile.displayName, userProfile.avatarThumbBase64) {
        AnalyticsService.initContext(
            context = context,
            theme = themeMode.name,
            language = lang.code,
            itemsCount = items.count { !it.isWishlist },
            wishlistItemsCount = items.count { it.isWishlist },
            outfitsCount = outfits.size,
            countsReady = isRepositoryLoaded
        )
        AnalyticsService.updateProfileIdentity(
            context = context,
            username = userProfile.username,
            displayName = userProfile.displayName,
            avatarThumbBase64 = userProfile.avatarThumbBase64.ifBlank { userProfile.avatarBase64 }
        )
    }

    LaunchedEffect(showSplash, isRepositoryLoaded) {
        if (!showSplash && isRepositoryLoaded) {
            AnalyticsService.markFirstInteractive(context)
        }
    }

    fun applyOfflineRemoveBg(targetItem: ClothingItem, photoIndex: Int) {
        if (isRemovingBg || isTransformingStudio) return
        AnalyticsService.trackFeature("remove_bg")
        val curCutout = targetItem.photoFileNames.getOrNull(photoIndex)
        if (ImageStorage.isOfflineCutoutFileName(curCutout)) {
            scope.launch {
                repository.setPhotoMode(targetItem.id, useOriginal = false, useCatalog = false)
            }
            return
        }
        val origName = targetItem.originalPhotoFileNames.getOrNull(photoIndex)
            ?: curCutout
            ?: return
        scope.launch {
            isRemovingBg = true
            val newCutoutName = withContext(Dispatchers.IO) {
                val origBmp = ImageStorage.decodePhotoBitmap(context, origName) ?: return@withContext null
                try {
                    val cutoutBmp = com.dresskit.wardrobe.data.StudioCutoutProcessor.toEcommerceFlatLayShot(context, origBmp)
                    try {
                        ImageStorage.saveNewCutoutVariant(context, cutoutBmp)
                    } finally {
                        if (cutoutBmp !== origBmp && !cutoutBmp.isRecycled) cutoutBmp.recycle()
                    }
                } finally {
                    if (!origBmp.isRecycled) origBmp.recycle()
                }
            }
            isRemovingBg = false
            if (newCutoutName != null) {
                repository.replaceCutoutPhotoAtIndex(targetItem.id, photoIndex, newCutoutName)
            } else {
                repository.setPhotoMode(targetItem.id, useOriginal = false, useCatalog = false)
            }
        }
    }

    fun transformItemPhotoToEcommerce(targetItem: ClothingItem, photoIndex: Int) {
        if (isTransformingStudio || isRemovingBg) return
        val existingCatalog = targetItem.catalogPhotoFileNames.getOrNull(photoIndex)
        if (!existingCatalog.isNullOrBlank()) {
            AnalyticsService.trackFeature("catalog_ai", "reuse")
            scope.launch {
                repository.setPhotoMode(targetItem.id, useOriginal = false, useCatalog = true)
            }
            return
        }
        AnalyticsService.trackFeature("catalog_ai", "generate")
        AnalyticsService.startFeatureTimer("catalog_ai")
        val srcName = targetItem.originalPhotoFileNames.getOrNull(photoIndex)
            ?: targetItem.photoFileNames.getOrNull(photoIndex)
            ?: return
        scope.launch {
            isTransformingStudio = true
            val outcome = withContext(Dispatchers.IO) {
                val srcBmp = ImageStorage.decodePhotoBitmap(context, srcName)
                    ?: return@withContext Result.failure<String>(
                        IllegalStateException("Photo not found")
                    )
                try {
                    val aiRes = AiStudioService.generateEcommerceFlatLay(context, srcBmp)
                    if (aiRes.isFailure) {
                        return@withContext Result.failure<String>(
                            aiRes.exceptionOrNull() ?: IllegalStateException("Catalog generation failed")
                        )
                    }
                    val outBmp = aiRes.getOrThrow()
                    val newName = ImageStorage.saveNewCatalogVariant(context, outBmp)
                    if (outBmp !== srcBmp && !outBmp.isRecycled) outBmp.recycle()
                    Result.success(newName)
                } finally {
                    if (!srcBmp.isRecycled) srcBmp.recycle()
                }
            }
            isTransformingStudio = false
            AnalyticsService.endFeatureTimer("catalog_ai")
            outcome.onSuccess { newName ->
                repository.setCatalogPhotoAtIndex(targetItem.id, photoIndex, newName)
                Toast.makeText(
                    context,
                    localizedText(
                        lang,
                        "Katalog fotoğrafı hazır",
                        "Catalog photo ready",
                        "Katalogfoto bereit",
                        "Photo catalogue prête",
                        "Foto de catálogo lista",
                        "商品图已生成"
                    ),
                    Toast.LENGTH_SHORT
                ).show()
            }.onFailure { err ->
                AnalyticsService.trackError("catalog_ai", err.message ?: err.javaClass.simpleName)
                val msg = when (err) {
                    is AiStudioService.GeminiApiException -> localizedText(
                        lang,
                        "Gemini API hatası: ${err.message}",
                        "Gemini API error: ${err.message}"
                    )
                    is AiStudioService.StudioQuotaExceededException -> if (AiStudioService.hasHfToken(context)) {
                        localizedText(
                            lang,
                            "Hugging Face ücretsiz ZeroGPU günlük limiti doldu veya sunucular yoğun. Biraz sonra tekrar dene veya Ayarlar'dan Gemini anahtarı ekle.",
                            "Hugging Face free ZeroGPU daily limit reached or servers busy. Try again shortly or add a Gemini key in Settings."
                        )
                    } else {
                        localizedText(
                            lang,
                            "Ücretsiz AI günlük limiti doldu. Ayarlar'dan ücretsiz Hugging Face tokenı veya Gemini anahtarı ekleyebilirsin.",
                            "Free daily AI limit reached. Add a free Hugging Face token or Gemini key in Settings."
                        )
                    }
                    is AiStudioService.StudioServiceBusyException -> localizedText(
                        lang,
                        "AI katalog sunucuları şu an yoğun. Biraz sonra tekrar dene veya Ayarlar'dan Gemini anahtarı ekle.",
                        "Catalog AI servers are currently busy. Try again shortly or add a Gemini key in Settings."
                    )
                    else -> localizedText(
                        lang,
                        "Katalog fotoğrafı oluşturulamadı. İnternet bağlantını kontrol edip tekrar dene.",
                        "Could not create catalog photo. Check your connection and try again."
                    )
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val appPrefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    var remoteConfig by remember { mutableStateOf(RemoteConfigManager.loadCached(context)) }
    var pendingProGate by remember { mutableStateOf<Pair<AppFeatureKey, () -> Unit>?>(null) }
    var availableUpdateInfo by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var playStoreUpdateNotice by remember { mutableStateOf<StoreUpdateNotice?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }

    fun runGatedFeature(feature: AppFeatureKey, action: () -> Unit) {
        if (remoteConfig.isFeatureLocked(feature)) {
            pendingProGate = feature to action
        } else {
            action()
        }
    }

    fun checkAppUpdateManually(onUpdateFound: () -> Unit = {}) {
        if (isCheckingUpdate) return
        scope.launch {
            isCheckingUpdate = true
            if (BuildConfig.ENABLE_SELF_UPDATER) {
                val found = AppUpdateManager.checkForUpdate(context, ignoreSnooze = true)
                isCheckingUpdate = false
                if (found != null) {
                    onUpdateFound()
                    availableUpdateInfo = found
                } else {
                    val curVer = AppUpdateManager.getInstalledVersionName(context)
                    Toast.makeText(
                        context,
                        localizedText(
                            lang,
                            "Uygulaman güncel (v$curVer)",
                            "Your app is up to date (v$curVer)",
                            "App ist aktuell (v$curVer)",
                            "Application à jour (v$curVer)",
                            "Aplicación actualizada (v$curVer)",
                            "当前已是最新版本 (v$curVer)"
                        ),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } else {
                val notice = AppUpdateManager.checkForPlayStoreUpdate(context)
                isCheckingUpdate = false
                if (notice != null) {
                    onUpdateFound()
                    playStoreUpdateNotice = notice
                } else {
                    val curVer = AppUpdateManager.getInstalledVersionName(context)
                    Toast.makeText(
                        context,
                        localizedText(
                            lang,
                            "Uygulaman güncel (v$curVer)",
                            "Your app is up to date (v$curVer)",
                            "App ist aktuell (v$curVer)",
                            "Application à jour (v$curVer)",
                            "Aplicación actualizada (v$curVer)",
                            "当前已是最新版本 (v$curVer)"
                        ),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    var likedLookIds by remember {
        mutableStateOf(appPrefs.getStringSet(KEY_LIKED_LOOK_IDS, emptySet())?.toSet() ?: emptySet())
    }
    var dislikedLookIds by remember {
        mutableStateOf(appPrefs.getStringSet(KEY_DISLIKED_LOOK_IDS, emptySet())?.toSet() ?: emptySet())
    }

    fun recordLookSwipe(lookId: String, liked: Boolean?) {
        val knownLooks = (CuratedLookbookService.peekMemoryCache()?.items ?: emptyList()) + LookbookCatalog.ALL_LOOKS
        val (newLiked, newDisliked) = CuratedLookbookService.applyLookSwipeToSets(
            lookId = lookId,
            liked = liked,
            allLooks = knownLooks,
            currentLiked = likedLookIds,
            currentDisliked = dislikedLookIds
        )
        likedLookIds = newLiked
        dislikedLookIds = newDisliked
        appPrefs.edit()
            .putStringSet(KEY_LIKED_LOOK_IDS, newLiked)
            .putStringSet(KEY_DISLIKED_LOOK_IDS, newDisliked)
            .apply()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scope.launch(Dispatchers.IO) {
                SocialNotificationService.schedulePeriodicChecks(context, forceUpdate = true)
            }
        }
    }

    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(Unit) {
        ensureNotificationPermission()
        scope.launch(Dispatchers.IO) {
            ImageStorage.cleanStaleCameraTempFiles(context)
            if (BuildConfig.ENABLE_SELF_UPDATER) {
                AppUpdateManager.cleanStaleUpdateFiles(context)
            }
            PriceTrackerService.schedulePeriodicPriceCheck(context, forceUpdate = true)
            SocialNotificationService.schedulePeriodicChecks(context, forceUpdate = true)
        }
        scope.launch {
            remoteConfig = RemoteConfigManager.refreshIfNeeded(context)
        }
        if (BuildConfig.ENABLE_SELF_UPDATER) {
            scope.launch {
                availableUpdateInfo = AppUpdateManager.checkForUpdate(context, ignoreSnooze = false)
            }
        }
        scope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    runCatching {
                        SocialProfileService.fetchPendingFollowRequests(context).onSuccess {
                            social.pendingRequestsCount = it.size
                        }
                    }
                    runCatching {
                        com.dresskit.wardrobe.data.SocialFeedService.fetchMyNotifications(context).onSuccess { rows ->
                            SocialNotificationService.dispatchUnread(context, rows)
                            social.unreadNotificationsCount = rows.count { !it.read && !it.type.startsWith("dm_") }
                        }
                    }
                    runCatching {
                        DirectMessageService.countUnreadConversationsResult(context).onSuccess {
                            social.unreadDmCount = it
                        }
                    }
                    delay(20_000L)
                }
            }
        }
        scope.launch { repository.load() }
        delay(1250L)
        showSplash = false
    }

    fun checkSingleWishlistItemPrice(targetItem: ClothingItem) {
        if (isCheckingPrices) return
        ensureNotificationPermission()
        scope.launch {
            isCheckingPrices = true
            val meta = PriceTrackerService.fetchProductMetadata(targetItem.productUrl, context)
            isCheckingPrices = false
            val livePrice = meta?.price
            if (livePrice == null || livePrice <= 0.0) {
                val errStatus = when {
                    meta?.isCategoryPage == true -> "category"
                    meta?.botBlocked == true -> "blocked"
                    else -> "error"
                }
                repository.updateItem(PriceTrackerService.markPriceCheckError(targetItem, status = errStatus))
                Toast.makeText(
                    context,
                    meta?.localizedMessage(isEn)
                        ?: if (isEn) "Could not read price from link" else "Linkten fiyat okunamadı",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }
            val res = PriceTrackerService.applyFetchedPriceToItem(
                item = targetItem,
                livePrice = livePrice,
                formattedOverride = meta.formattedPrice,
                liveOriginalPrice = meta.originalPrice,
                currency = meta.currency
            )
            repository.updateItem(res.updatedItem)
            if (res.dropped || res.siteDiscountDetected) {
                val oldVal = if (res.previousPrice > 0.0) res.previousPrice else res.updatedItem.effectiveOriginalPrice
                val oldText = if (oldVal > 0.0) {
                    PriceTrackerService.formatPrice(oldVal, res.formattedPrice)
                } else {
                    targetItem.priceText
                }
                PriceTrackerService.sendPriceDropNotification(
                    context = context,
                    itemName = targetItem.name,
                    oldPriceText = oldText,
                    newPriceText = res.formattedPrice,
                    notificationId = targetItem.id.hashCode(),
                    itemId = targetItem.id,
                    discountPercent = res.discountPercent,
                    isEn = isEn
                )
                val pctSuffix = if (res.discountPercent > 0) {
                    if (isEn) " (-${res.discountPercent}%)" else " (-%${res.discountPercent})"
                } else ""
                Toast.makeText(
                    context,
                    if (isEn) "On Sale! ${res.formattedPrice}$pctSuffix" else "İndirimde! ${res.formattedPrice}$pctSuffix",
                    Toast.LENGTH_LONG
                ).show()
            } else if (res.discountEnded) {
                PriceTrackerService.cancelPriceDropNotification(context, targetItem.id.hashCode())
                Toast.makeText(
                    context,
                    if (isEn) "Discount ended. Updated price: ${res.formattedPrice}" else "İndirim sona erdi. Güncel fiyat: ${res.formattedPrice}",
                    Toast.LENGTH_SHORT
                ).show()
            } else if (res.priceIncreased) {
                Toast.makeText(
                    context,
                    if (isEn) "Price updated: ${res.formattedPrice}" else "Fiyat güncellendi: ${res.formattedPrice}",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    context,
                    if (isEn) "Price checked: ${res.formattedPrice} (no change)" else "Güncel fiyat: ${res.formattedPrice} (değişiklik yok)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun maybeRunForegroundWishlistPriceCheck() {
        if (isCheckingPrices) return
        if (!PriceTrackerService.shouldRunStartupAutoCheck(context)) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                repository.load()
                val hasTracked = repository.items.value.any {
                    it.isWishlist && PriceTrackerService.isSafeProductUrl(it.productUrl)
                }
                if (!hasTracked) return@launch
                PriceTrackerService.checkAllWishlistPrices(context, repository)
            }
        }
    }

    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            maybeRunForegroundWishlistPriceCheck()
        }
    }

    fun checkAllWishlistPricesNow() {
        if (isCheckingPrices) return
        ensureNotificationPermission()
        scope.launch {
            isCheckingPrices = true
            val trackedTotal = items.count { it.isWishlist && PriceTrackerService.isSafeProductUrl(it.productUrl) }
            if (trackedTotal > 0) {
                AnalyticsService.trackFeature("price_check", "bulk")
            }
            priceCheckProgress = 0 to trackedTotal
            val summary = try {
                PriceTrackerService.checkAllWishlistPrices(
                    context = context,
                    repository = repository,
                    onProgress = { completed, total ->
                        priceCheckProgress = completed to total
                    }
                )
            } finally {
                isCheckingPrices = false
                priceCheckProgress = null
            }
            val msg = when {
                summary.droppedCount > 0 -> if (isEn) {
                    "${summary.droppedCount} item(s) on sale!"
                } else {
                    "${summary.droppedCount} üründe indirim bulundu!"
                }
                summary.checkedCount > 0 -> if (isEn) {
                    "${summary.checkedCount} link(s) checked, no new drops"
                } else {
                    "${summary.checkedCount} link kontrol edildi, yeni indirim yok"
                }
                else -> if (isEn) {
                    "Could not fetch live prices (saved prices kept)"
                } else {
                    "Linklerden canlı fiyat okunamadı (kayıtlı fiyatlar korundu)"
                }
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 5 })
    val wardrobeGridState = rememberLazyGridState()
    val outfitsListState = rememberLazyListState()
    val socialListState = rememberLazyListState()
    val inspirationListState = rememberLazyListState()
    val summaryListState = rememberLazyListState()
    val savedScrollPositions = remember { mutableStateMapOf<Int, Pair<Int, Int>>() }

    var selectedItemId by remember { mutableStateOf<String?>(null) }
    var isAddingOrEditing by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<ClothingItem?>(null) }
    var pendingDraftPhotos by remember { mutableStateOf<List<SavedPhotoPair>>(emptyList()) }
    var pendingDraftPhotoReplacement by remember { mutableStateOf<Pair<Int, SavedPhotoPair>?>(null) }
    var inspirationVisitNonce by remember { mutableIntStateOf(1) }

    LaunchedEffect(selectedItemId) {
        val openId = selectedItemId ?: return@LaunchedEffect
        val cat = items.firstOrNull { it.id == openId }?.category?.name ?: "TOP"
        AnalyticsService.trackFeature("item_detail_modal_open", cat)
    }

    LaunchedEffect(pagerState.currentPage) {
        val tabKey = when (pagerState.currentPage) {
            0 -> "wardrobe"
            1 -> "outfits"
            2 -> "social"
            3 -> "inspiration"
            else -> "summary"
        }
        AnalyticsService.onTabChanged(tabKey)
        if (pagerState.currentPage == 3) {
            inspirationVisitNonce++
        }
    }

    // Sequential multi-item gallery queue (when selecting multiple photos from home)
    val batchQueue = remember { mutableStateListOf<SavedPhotoPair>() }
    var batchTotalCount by remember { mutableIntStateOf(0) }
    var batchStepIndex by remember { mutableIntStateOf(0) }

    var activeOutfitDetail by remember { mutableStateOf<OutfitDetailState?>(null) }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showPromptDialog by remember { mutableStateOf(false) }
    var showReleaseNotesDialog by remember { mutableStateOf(false) }

    // Shared 2D Virtual Try-On & Independent Face Tone Analysis states
    var showTryOnDialog by remember { mutableStateOf(false) }
    var tryOnInitialItems by remember { mutableStateOf<List<ClothingItem>>(emptyList()) }
    var bodyPhotoVersion by remember { mutableIntStateOf(0) }
    var facePhotoVersion by remember { mutableIntStateOf(0) }

    val personalColorProfile by produceState<PersonalColorProfile?>(
        initialValue = null,
        key1 = facePhotoVersion,
        key2 = lang
    ) {
        value = withContext(Dispatchers.IO) {
            PersonalColorAnalyzer.analyzeUserPhoto(context, lang)
        }
    }
    val flatteringColors = remember(personalColorProfile) {
        personalColorProfile?.flatteringColors?.toSet() ?: emptySet()
    }

    var activePhotoTarget by rememberSaveable { mutableStateOf(PhotoTarget.NEW_SEPARATE_ITEMS_FROM_HOME) }
    var targetItemIdForPhoto by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraFilePath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraPermTargetName by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraPermItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var activeCropSession by remember { mutableStateOf<CropSession?>(null) }

    fun openCropperForSavedPhoto(
        fileName: String,
        target: PhotoTarget,
        photoIndex: Int,
        itemId: String? = null
    ) {
        scope.launch {
            val bmp = withContext(Dispatchers.IO) {
                ImageStorage.decodePhotoBitmap(context, fileName)
            }
            if (bmp != null) {
                activeCropSession = CropSession(
                    bitmaps = listOf(bmp),
                    currentIndex = 0,
                    target = target,
                    targetItemId = itemId,
                    targetPhotoIndex = photoIndex
                )
            } else {
                Toast.makeText(
                    context,
                    if (isEn) "Could not open photo for editing" else "Fotoğraf düzenleme için açılamadı",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun finishOrAdvanceCropSession(chosenBitmap: Bitmap, recycleChosen: Boolean) {
        val session = activeCropSession ?: return
        if (session.target == PhotoTarget.USER_BODY_PHOTO) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    ImageStorage.saveUserBodyPhotoBitmap(context, chosenBitmap)
                }
                if (recycleChosen) chosenBitmap.recycle()
                session.bitmaps.forEach { if (!it.isRecycled) it.recycle() }
                activeCropSession = null
                if (ok) {
                    bodyPhotoVersion++
                    Toast.makeText(
                        context,
                        if (isEn) "Full-body photo updated" else "Boy fotoğrafın güncellendi",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            return
        }

        scope.launch {
            val savedPair = withContext(Dispatchers.IO) {
                ImageStorage.saveFromBitmap(context, chosenBitmap)
            }
            if (recycleChosen) chosenBitmap.recycle()
            session.accumulatedSaved.add(savedPair)

            val nextIndex = session.currentIndex + 1
            if (nextIndex < session.bitmaps.size) {
                activeCropSession = session.copy(currentIndex = nextIndex)
            } else {
                val completedPairs = session.accumulatedSaved.toList()
                val target = session.target
                val targetItemId = session.targetItemId
                session.bitmaps.forEach { if (!it.isRecycled) it.recycle() }
                activeCropSession = null

                when (target) {
                    PhotoTarget.NEW_SEPARATE_ITEMS_FROM_HOME -> {
                        if (completedPairs.isNotEmpty()) {
                            batchQueue.clear()
                            if (completedPairs.size > 1) {
                                batchQueue.addAll(completedPairs.drop(1))
                                batchTotalCount = completedPairs.size
                                batchStepIndex = 1
                            } else {
                                batchTotalCount = 0
                                batchStepIndex = 0
                            }
                            editingItem = null
                            pendingDraftPhotos = listOf(completedPairs.first())
                            isAddingOrEditing = true
                        }
                    }

                    PhotoTarget.APPEND_TO_OPEN_DRAFT -> {
                        pendingDraftPhotos = pendingDraftPhotos + completedPairs
                        isAddingOrEditing = true
                    }

                    PhotoTarget.APPEND_TO_EXISTING_ITEM -> {
                        if (targetItemId != null) {
                            repository.addPhotoPairsToItem(targetItemId, completedPairs)
                        }
                    }

                    PhotoTarget.EDIT_SINGLE_DRAFT_PHOTO -> {
                        val firstPair = completedPairs.firstOrNull()
                        if (firstPair != null && session.targetPhotoIndex >= 0) {
                            pendingDraftPhotoReplacement = session.targetPhotoIndex to firstPair
                        }
                        isAddingOrEditing = true
                    }

                    PhotoTarget.EDIT_SINGLE_EXISTING_ITEM_PHOTO -> {
                        val firstPair = completedPairs.firstOrNull()
                        if (targetItemId != null && firstPair != null && session.targetPhotoIndex >= 0) {
                            repository.replacePhotoPairAtIndex(
                                targetItemId,
                                session.targetPhotoIndex,
                                firstPair
                            )
                            Toast.makeText(
                                context,
                                if (isEn) "Photo updated" else "Fotoğraf güncellendi",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }

                    PhotoTarget.USER_BODY_PHOTO,
                    PhotoTarget.USER_FACE_PHOTO,
                    PhotoTarget.USER_AVATAR_PHOTO,
                    PhotoTarget.CUSTOM_SHOWCASE_PHOTO -> Unit
                }
            }
        }
    }

    suspend fun applyAvatarBitmap(bmp: Bitmap) {
        val (fullUrl, thumbUrl) = withContext(Dispatchers.IO) {
            try {
                SocialProfileService.encodeAvatarPair(bmp)
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
        val next = userProfile.copy(avatarBase64 = fullUrl, avatarThumbBase64 = thumbUrl)
        SocialProfileService.saveLocalProfile(context, next)
        userProfile = next
        AnalyticsService.updateProfileIdentity(context, next.username, next.displayName, thumbUrl)
        Toast.makeText(
            context,
            if (isEn) "Profile photo updated" else "Profil fotoğrafı güncellendi",
            Toast.LENGTH_SHORT
        ).show()
        scope.launch {
            SocialProfileService.saveAndSyncProfile(context, next, items, outfits)
                .onSuccess { synced -> userProfile = synced }
        }
    }

    val avatarGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { ImageStorage.decodeOrientedBitmapFromUri(context, uri) }
            if (bmp != null) {
                applyAvatarBitmap(bmp)
            } else {
                Toast.makeText(context, if (isEn) "Could not open image" else "Görsel açılamadı", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val customShowcaseGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val url = withContext(Dispatchers.IO) {
                val bmp = ImageStorage.decodeOrientedBitmapFromUri(context, uri) ?: return@withContext null
                try {
                    SocialProfileService.encodeBitmapForCloudGarment(bmp)
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
            if (!url.isNullOrBlank()) {
                social.pendingCustomShowcasePhotoUrl = url
            } else {
                Toast.makeText(context, if (isEn) "Could not open image" else "Görsel açılamadı", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCameraFilePath?.let { File(it) }
        pendingCameraFilePath = null
        if (!success || file == null || !file.exists()) {
            file?.delete()
            return@rememberLauncherForActivityResult
        }

        if (activePhotoTarget == PhotoTarget.USER_AVATAR_PHOTO) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    ImageStorage.decodeOrientedBitmapFromFile(file).also { file.delete() }
                }
                if (bmp != null) {
                    applyAvatarBitmap(bmp)
                } else {
                    Toast.makeText(context, if (isEn) "Could not open image" else "Görsel açılamadı", Toast.LENGTH_SHORT).show()
                }
            }
        } else if (activePhotoTarget == PhotoTarget.USER_FACE_PHOTO) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    ImageStorage.saveUserFacePhotoFromFile(context, file)
                }
                if (ok) {
                    facePhotoVersion++
                    Toast.makeText(
                        context,
                        if (isEn) "Face photo saved" else "Yüz fotoğrafın kaydedildi",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        context,
                        if (isEn) "Could not load photo" else "Fotoğraf yüklenemedi",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        } else if (activePhotoTarget == PhotoTarget.USER_BODY_PHOTO) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    ImageStorage.saveUserBodyPhotoFromFile(context, file)
                }
                if (ok) {
                    bodyPhotoVersion++
                    Toast.makeText(
                        context,
                        if (isEn) "Full-body photo saved" else "Boy fotoğrafın kaydedildi",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        context,
                        if (isEn) "Could not load photo" else "Fotoğraf yüklenemedi",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        } else {
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    ImageStorage.decodeOrientedBitmapFromFile(file).also { file.delete() }
                }
                if (bitmap != null) {
                    activeCropSession = CropSession(
                        bitmaps = listOf(bitmap),
                        currentIndex = 0,
                        target = activePhotoTarget,
                        targetItemId = targetItemIdForPhoto
                    )
                } else {
                    Toast.makeText(context, if (isEn) "Could not open image" else "Görsel açılamadı", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val galleryMultiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val targetSnapshot = activePhotoTarget
        val targetIdSnapshot = targetItemIdForPhoto
        scope.launch {
            val bitmaps = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri -> ImageStorage.decodeOrientedBitmapFromUri(context, uri) }
            }
            if (bitmaps.isNotEmpty()) {
                activeCropSession = CropSession(
                    bitmaps = bitmaps,
                    currentIndex = 0,
                    target = targetSnapshot,
                    targetItemId = targetIdSnapshot
                )
            } else {
                Toast.makeText(
                    context,
                    if (isEn) "Could not open image" else "Görsel açılamadı",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val bodyGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                ImageStorage.saveUserBodyPhotoFromUri(context, uri)
            }
            if (ok) {
                bodyPhotoVersion++
                Toast.makeText(
                    context,
                    if (isEn) "Full-body photo loaded" else "Boy fotoğrafın yüklendi",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    context,
                    if (isEn) "Could not load photo" else "Fotoğraf yüklenemedi",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val faceGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                ImageStorage.saveUserFacePhotoFromUri(context, uri)
            }
            if (ok) {
                facePhotoVersion++
                Toast.makeText(
                    context,
                    if (isEn) "Face photo loaded" else "Yüz fotoğrafın yüklendi",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    context,
                    if (isEn) "Could not load photo" else "Fotoğraf yüklenemedi",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun startCameraWithGrantedPermission(target: PhotoTarget, existingItemId: String? = null) {
        activePhotoTarget = target
        targetItemIdForPhoto = existingItemId
        runCatching {
            val (file, uri) = ImageStorage.createCameraTempFile(context)
            pendingCameraFilePath = file.absolutePath
            cameraLauncher.launch(uri)
        }.onFailure {
            pendingCameraFilePath?.let { File(it).delete() }
            pendingCameraFilePath = null
            Toast.makeText(
                context,
                if (isEn) "Could not start camera" else "Kamera başlatılamadı",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val tgt = pendingCameraPermTargetName?.let { runCatching { PhotoTarget.valueOf(it) }.getOrNull() }
        val itemId = pendingCameraPermItemId
        pendingCameraPermTargetName = null
        pendingCameraPermItemId = null
        if (granted && tgt != null) {
            startCameraWithGrantedPermission(tgt, itemId)
        } else if (!granted) {
            Toast.makeText(
                context,
                if (isEn) "Camera permission is required" else "Kamera izni gerekli",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun launchCameraFor(target: PhotoTarget, existingItemId: String? = null) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCameraWithGrantedPermission(target, existingItemId)
        } else {
            pendingCameraPermTargetName = target.name
            pendingCameraPermItemId = existingItemId
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun launchGalleryFor(target: PhotoTarget, existingItemId: String? = null) {
        activePhotoTarget = target
        targetItemIdForPhoto = existingItemId
        galleryMultiLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    fun clearUnsavedBatchAndExit() {
        val remainingFiles = batchQueue.flatMap { listOf(it.studioFileName, it.originalFileName) }
        batchQueue.clear()
        batchTotalCount = 0
        batchStepIndex = 0
        pendingDraftPhotos = emptyList()
        editingItem = null
        isAddingOrEditing = false
        if (remainingFiles.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                remainingFiles.forEach { ImageStorage.deletePhoto(context, it) }
            }
        }
    }

    val selectedItem = remember(selectedItemId, items) {
        items.find { it.id == selectedItemId }
    }

    // Cropper modal
    activeCropSession?.let { session ->
        val bmp = session.bitmaps.getOrNull(session.currentIndex)
        if (bmp != null) {
            val qLabel = if (session.bitmaps.size > 1) {
                "${session.currentIndex + 1} / ${session.bitmaps.size}"
            } else {
                null
            }
            ImageCropperDialog(
                sourceBitmap = bmp,
                queueLabel = qLabel,
                onCropConfirmed = { cropped -> finishOrAdvanceCropSession(cropped, recycleChosen = cropped !== bmp) },
                onUseFull = { full -> finishOrAdvanceCropSession(full, recycleChosen = full !== bmp) },
                onCancel = {
                    session.bitmaps.forEach { if (!it.isRecycled) it.recycle() }
                    val unusedPairs = session.accumulatedSaved.flatMap {
                        listOf(it.studioFileName, it.originalFileName)
                    }
                    activeCropSession = null
                    if (unusedPairs.isNotEmpty()) {
                        scope.launch(Dispatchers.IO) {
                            unusedPairs.forEach { ImageStorage.deletePhoto(context, it) }
                        }
                    }
                }
            )
        }
    }

    // Shared 3D Virtual Try-On dialog
    if (showTryOnDialog) {
        VirtualTryOn3DDialog(
            initialItems = tryOnInitialItems,
            allWardrobeItems = items,
            bodyPhotoVersion = bodyPhotoVersion,
            onPickBodyFromGallery = { bodyGalleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onCaptureBodyFromCamera = { launchCameraFor(PhotoTarget.USER_BODY_PHOTO) },
            onOpenAiSettings = {
                showTryOnDialog = false
                showSettingsDialog = true
            },
            onDismiss = { showTryOnDialog = false }
        )
    }

    // Theme & Language & Gender & Studio Prompt Settings Dialog
    LaunchedEffect(showSettingsDialog) {
        if (showSettingsDialog) {
            AnalyticsService.trackFeature("settings_open")
        }
    }
    if (showSettingsDialog) {
        ThemeSettingsDialog(
            currentTheme = themeMode,
            currentLanguage = lang,
            currentGender = savedGenderPref,
            inferredGender = inferredGender,
            genderUserSet = genderUserSet,
            isCheckingUpdate = isCheckingUpdate,
            analyticsEnabled = analyticsEnabled,
            winterThemeEnabled = winterThemeEnabled,
            onSelectTheme = { next ->
                AnalyticsService.trackFeature("theme_change", next.name)
                onChangeTheme(next)
            },
            onSelectLanguage = { next ->
                AnalyticsService.trackFeature("language_change", next.code)
                onChangeLanguage(next)
            },
            onSelectGender = { next, userSet ->
                AnalyticsService.trackFeature("gender_change", next.name)
                onChangeGender(next, userSet)
            },
            onToggleAnalytics = { enabled ->
                analyticsEnabled = enabled
                AnalyticsService.setEnabled(context, enabled)
            },
            onToggleWinterTheme = onChangeWinterTheme,
            onOpenPromptDialog = {
                showSettingsDialog = false
                showPromptDialog = true
            },
            onOpenReleaseNotesDialog = {
                showSettingsDialog = false
                showReleaseNotesDialog = true
            },
            onCheckForUpdate = { checkAppUpdateManually { showSettingsDialog = false } },
            myProfile = userProfile,
            allItems = items,
            allOutfits = outfits,
            onProfileUpdated = { next -> userProfile = next },
            onAccountChanged = {
                social.pendingRequestsCount = 0
                social.unreadNotificationsCount = 0
                social.unreadDmCount = 0
                SocialProfileService.invalidateProfileHeaderCache()
                userProfile = SocialProfileService.loadLocalProfile(context)
                social.accountSessionNonce++
            },
            onBackupRestored = {
                scope.launch {
                    repository.load()
                    val freshPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    runCatching {
                        AppThemeMode.valueOf(freshPrefs.getString(KEY_THEME_MODE, themeMode.name) ?: themeMode.name)
                    }.getOrNull()?.let { onChangeTheme(it) }
                    runCatching {
                        AppLanguage.valueOf(freshPrefs.getString(KEY_APP_LANGUAGE, lang.name) ?: lang.name)
                    }.getOrNull()?.let { onChangeLanguage(it) }
                    runCatching {
                        GenderPreference.valueOf(freshPrefs.getString(KEY_GENDER_PREF, savedGenderPref.name) ?: savedGenderPref.name)
                    }.getOrNull()?.let { gp ->
                        onChangeGender(gp, freshPrefs.getBoolean(KEY_GENDER_USER_SET, false))
                    }
                    userProfile = SocialProfileService.loadLocalProfile(context)
                    likedLookIds = freshPrefs.getStringSet(KEY_LIKED_LOOK_IDS, emptySet())?.toSet() ?: emptySet()
                    dislikedLookIds = freshPrefs.getStringSet(KEY_DISLIKED_LOOK_IDS, emptySet())?.toSet() ?: emptySet()
                    onChangeWinterTheme(WinterThemePreferences.isEnabled(context))
                    facePhotoVersion++
                    bodyPhotoVersion++
                }
            },
            onDismiss = { showSettingsDialog = false }
        )
    }

    if (showPromptDialog) {
        StudioPromptDialog(
            onDismiss = { showPromptDialog = false }
        )
    }

    LaunchedEffect(showReleaseNotesDialog) {
        if (showReleaseNotesDialog) {
            AnalyticsService.trackFeature("whats_new_open", "manual")
        }
    }

    if (showReleaseNotesDialog) {
        com.dresskit.wardrobe.ui.components.WhatsNewDialog(
            versionTag = "v${AppUpdateManager.getInstalledVersionName(context)}",
            onDismiss = { showReleaseNotesDialog = false }
        )
    }

    val installedVersionName = remember(context) { AppUpdateManager.getInstalledVersionName(context) }
    var showAutoWhatsNewDialog by remember { mutableStateOf(false) }
    LaunchedEffect(showAutoWhatsNewDialog) {
        if (showAutoWhatsNewDialog) {
            AnalyticsService.trackFeature("whats_new_open", "auto")
        }
    }
    LaunchedEffect(showSplash, availableUpdateInfo, isAddingOrEditing, selectedItemId, incomingOpenItemId) {
        if (!showSplash && availableUpdateInfo == null && !isAddingOrEditing && !showReleaseNotesDialog && selectedItemId == null && incomingOpenItemId.isNullOrBlank()) {
            val lastSeen = AppUpdateManager.getLastSeenWhatsNewVersion(context)
            if (AppUpdateManager.shouldShowWhatsNewOnLaunch(lastSeen, installedVersionName)) {
                showAutoWhatsNewDialog = true
            }
        }
    }
    if (showAutoWhatsNewDialog && availableUpdateInfo == null && !showReleaseNotesDialog) {
        com.dresskit.wardrobe.ui.components.WhatsNewDialog(
            versionTag = "v$installedVersionName",
            onDismiss = {
                AppUpdateManager.markWhatsNewSeen(context, installedVersionName)
                showAutoWhatsNewDialog = false
            }
        )
    }

    SocialAndShareModals(
        social = social,
        activeDmPartnerUid = activeDmPartnerUid,
        onChangeActiveDmPartnerUid = { activeDmPartnerUid = it },
        userProfile = userProfile,
        onProfileUpdated = { userProfile = it },
        items = items,
        outfits = outfits,
        repository = repository,
        onPickAvatarGallery = { avatarGalleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onCaptureAvatarCamera = { launchCameraFor(PhotoTarget.USER_AVATAR_PHOTO) },
        onRequestCustomShowcasePhoto = { customShowcaseGalleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onEnsureNotificationPermission = ::ensureNotificationPermission
    )

    pendingProGate?.let { (featureKey, onContinue) ->
        RemoteProGateDialog(
            feature = featureKey,
            config = remoteConfig,
            lang = lang,
            onUnlocked = {
                remoteConfig = remoteConfig.copy(hasProUnlocked = true)
                pendingProGate = null
                onContinue()
            },
            onDismiss = { pendingProGate = null }
        )
    }

    if (BuildConfig.ENABLE_SELF_UPDATER) {
        availableUpdateInfo?.let { info ->
            AppUpdateDialog(
                updateInfo = info,
                onDismiss = { availableUpdateInfo = null }
            )
        }
    } else {
        playStoreUpdateNotice?.let { notice ->
            PlayStoreUpdateDialog(
                notice = notice,
                onOpenPlayStore = { AppUpdateManager.openPlayStoreListing(context) },
                onDismiss = { playStoreUpdateNotice = null }
            )
        }
    }

    var showExitConfirmDialog by remember { mutableStateOf(false) }

    if (showExitConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showExitConfirmDialog = false },
            containerColor = DressKitStyle.cardSurface(),
            titleContentColor = DressKitStyle.primaryInk(),
            textContentColor = DressKitStyle.secondaryInk(),
            title = { Text(if (isEn) "Exit App?" else "Uygulamadan Çıkılsın mı?") },
            text = {
                Text(
                    if (isEn) {
                        "Are you sure you want to exit Dolabım?"
                    } else {
                        "Dolabım uygulamasından çıkmak istediğine emin misin?"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitConfirmDialog = false
                        (context as? android.app.Activity)?.finish()
                    }
                ) {
                    Text(
                        if (isEn) "Exit" else "Çıkış Yap",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirmDialog = false }) {
                    Text(
                        if (isEn) "Cancel" else "Vazgeç",
                        color = DressKitStyle.primaryInk()
                    )
                }
            }
        )
    }

    var wardrobeViewState by remember { mutableStateOf(WardrobeViewState()) }
    var desktopSidebarCollapsed by rememberSaveable { mutableStateOf(false) }
    var createOutfitTriggerNonce by remember { mutableIntStateOf(0) }
    var createSocialPostTriggerNonce by remember { mutableIntStateOf(0) }
    var openSwipeDiscoveryNonce by remember { mutableIntStateOf(0) }
    val responsive = DressKitStyle.responsive()

    LaunchedEffect(incomingOpenItemId, isRepositoryLoaded) {
        val targetId = incomingOpenItemId
        if (!targetId.isNullOrBlank() && isRepositoryLoaded) {
            val target = repository.items.value.find { it.id == targetId }
            onConsumeOpenItemId()
            showSplash = false
            isAddingOrEditing = false
            editingItem = null
            pendingDraftPhotos = emptyList()
            pendingDraftPhotoReplacement = null
            activeOutfitDetail = null
            showSettingsDialog = false
            showPromptDialog = false
            showReleaseNotesDialog = false
            showAutoWhatsNewDialog = false
            showTryOnDialog = false
            activeCropSession?.let { s ->
                s.bitmaps.forEach { if (!it.isRecycled) it.recycle() }
                activeCropSession = null
            }
            activeDmPartnerUid = null
            social.dismissAll()
            wardrobeViewState = WardrobeViewState(wishlistOnly = target?.isWishlist ?: true)
            pagerState.scrollToPage(0)
            if (target != null) {
                selectedItemId = target.id
            } else {
                selectedItemId = null
                Toast.makeText(
                    context,
                    if (isEn) "This item is no longer in your wishlist." else "Bu ürün artık istek listende bulunmuyor.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // Hardware back navigation across sub-routes, wishlist hierarchy + confirm before closing app
    BackHandler(enabled = true) {
        when (
            resolveAppBackAction(
                isAddingOrEditing = isAddingOrEditing,
                hasSelectedItem = selectedItem != null,
                hasActiveOutfitDetail = activeOutfitDetail != null,
                currentTab = pagerState.currentPage,
                wardrobeState = wardrobeViewState
            )
        ) {
            AppBackAction.CloseAddEdit -> clearUnsavedBatchAndExit()
            AppBackAction.CloseItemDetail -> selectedItemId = null
            AppBackAction.CloseOutfitDetail -> activeOutfitDetail = null
            AppBackAction.CloseWardrobeFilterSheet -> {
                wardrobeViewState = wardrobeViewState.copy(showFilterSheet = false)
            }
            AppBackAction.CloseWardrobeSearch -> {
                wardrobeViewState = wardrobeViewState.copy(showSearch = false, searchQuery = "")
            }
            AppBackAction.ClearWishlistFilters -> {
                wardrobeViewState = wardrobeViewState.clearSubFiltersKeepingMode()
            }
            AppBackAction.ExitWishlistToWardrobe -> {
                wardrobeViewState = wardrobeViewState.copy(wishlistOnly = false)
            }
            AppBackAction.NavigateToWardrobeTab -> {
                scope.launch {
                    pagerState.animateScrollToPage(
                        page = 0,
                        animationSpec = androidx.compose.animation.core.tween(
                            durationMillis = 320,
                            easing = androidx.compose.animation.core.FastOutSlowInEasing
                        )
                    )
                }
            }
            AppBackAction.ShowExitConfirm -> showExitConfirmDialog = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DressKitStyle.canvasBg())
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        when {
            isAddingOrEditing -> {
                key(editingItem?.id ?: "new_item_batch_$batchStepIndex") {
                    val bLabel = if (batchTotalCount > 1) "$batchStepIndex/$batchTotalCount" else null
                    AddEditItemScreen(
                        existingItem = editingItem,
                        pendingPhotoPairs = pendingDraftPhotos,
                        batchLabel = bLabel,
                        hasMoreInBatch = batchQueue.isNotEmpty(),
                        onClearPendingPhotos = { pendingDraftPhotos = emptyList() },
                        onRequestCamera = { launchCameraFor(PhotoTarget.APPEND_TO_OPEN_DRAFT) },
                        onRequestGallery = { launchGalleryFor(PhotoTarget.APPEND_TO_OPEN_DRAFT) },
                        onRequestEditPhoto = { idx, fileName ->
                            openCropperForSavedPhoto(
                                fileName = fileName,
                                target = PhotoTarget.EDIT_SINGLE_DRAFT_PHOTO,
                                photoIndex = idx
                            )
                        },
                        pendingPhotoReplacement = pendingDraftPhotoReplacement,
                        onClearPendingPhotoReplacement = { pendingDraftPhotoReplacement = null },
                        onPriceMetaFetched = { origPrice, curr ->
                            draftFetchedOriginalPrice = origPrice
                            draftFetchedCurrency = curr
                        },
                        onSave = { name, category, subCategory, styleTag, seasons, colors, hexes,
                                   studioPhotos, originalPhotos, useOrig, catalogPhotos, useCatalog, notes, isWishlist, excludeFromOutfits, priceText, productUrl, lastCheckedPrice, addAnother ->
                            scope.launch {
                                val existing = editingItem
                                val urlChanged = existing != null &&
                                    PriceTrackerService.normalizeProductUrl(existing.productUrl) !=
                                    PriceTrackerService.normalizeProductUrl(productUrl)
                                val hasValidExistingDrop = existing != null &&
                                    !urlChanged &&
                                    existing.isOnSale &&
                                    lastCheckedPrice > 0.0 &&
                                    existing.previousPrice > lastCheckedPrice + 0.5
                                val effOrig = 0.0
                                val effPrev = if (isWishlist && hasValidExistingDrop) existing!!.previousPrice else 0.0
                                val effDropped = isWishlist && hasValidExistingDrop
                                val effLowest = if (isWishlist && lastCheckedPrice > 0.0) {
                                    val prevLow = if (!urlChanged) existing?.lowestPrice?.takeIf { it > 0.0 } else null
                                    if (prevLow != null) minOf(prevLow, lastCheckedPrice) else lastCheckedPrice
                                } else if (!urlChanged) existing?.lowestPrice ?: 0.0 else 0.0
                                val nowMs = System.currentTimeMillis()
                                val nextHistory = if (!isWishlist) {
                                    emptyList()
                                } else if (urlChanged) {
                                    if (lastCheckedPrice > 0.0) listOf(com.dresskit.wardrobe.model.PriceHistoryEntry(lastCheckedPrice, nowMs)) else emptyList()
                                } else if (existing?.priceHistory?.isNotEmpty() == true) {
                                    existing.priceHistory
                                } else if (lastCheckedPrice > 0.0) {
                                    listOf(com.dresskit.wardrobe.model.PriceHistoryEntry(lastCheckedPrice, nowMs))
                                } else {
                                    emptyList()
                                }
                                val itemToSave = ClothingItem(
                                    id = existing?.id ?: repository.generateId(),
                                    name = name.ifBlank { subCategory.display(lang) },
                                    category = category,
                                    subCategory = subCategory,
                                    styleTag = styleTag,
                                    seasons = seasons,
                                    colors = colors,
                                    extractedHexes = hexes,
                                    photoFileNames = studioPhotos,
                                    originalPhotoFileNames = originalPhotos,
                                    useOriginalPhotos = useOrig,
                                    catalogPhotoFileNames = catalogPhotos,
                                    useCatalogPhotos = useCatalog,
                                    notes = notes,
                                    isFavorite = existing?.isFavorite ?: false,
                                    isWishlist = isWishlist,
                                    excludeFromOutfits = excludeFromOutfits,
                                    priceText = if (isWishlist) priceText else "",
                                    productUrl = if (isWishlist) productUrl else "",
                                    lastCheckedPrice = if (isWishlist) lastCheckedPrice else 0.0,
                                    previousPrice = effPrev,
                                    originalPrice = effOrig,
                                    lowestPrice = effLowest,
                                    currency = if (isWishlist) draftFetchedCurrency.ifBlank { existing?.currency ?: "TRY" } else "TRY",
                                    lastPriceCheckAtMs = if (isWishlist && lastCheckedPrice > 0.0) nowMs else (existing?.lastPriceCheckAtMs ?: 0L),
                                    priceCheckStatus = if (isWishlist && effDropped) "dropped" else if (isWishlist && lastCheckedPrice > 0.0) "ok" else (existing?.priceCheckStatus ?: ""),
                                    priceDropped = effDropped,
                                    priceHistory = nextHistory,
                                    wearCount = existing?.wearCount ?: 0,
                                    lastWornAt = existing?.lastWornAt ?: 0L,
                                    createdAt = existing?.createdAt ?: nowMs
                                )
                                draftFetchedOriginalPrice = 0.0
                                draftFetchedCurrency = "TRY"
                                if (isWishlist && PriceTrackerService.isSafeProductUrl(productUrl)) {
                                    ensureNotificationPermission()
                                }
                                if (existing != null) {
                                    repository.updateItem(itemToSave)
                                    AnalyticsService.trackFeature("edit_item", category.name)
                                } else {
                                    repository.addItem(itemToSave)
                                    AnalyticsService.trackFeature("add_item", category.name)
                                }

                                pendingDraftPhotoReplacement = null
                                if (batchQueue.isNotEmpty()) {
                                    val nextPair = batchQueue.removeAt(0)
                                    batchStepIndex++
                                    pendingDraftPhotos = listOf(nextPair)
                                } else if (addAnother) {
                                    editingItem = null
                                    pendingDraftPhotos = emptyList()
                                } else {
                                    batchTotalCount = 0
                                    batchStepIndex = 0
                                    editingItem = null
                                    pendingDraftPhotos = emptyList()
                                    isAddingOrEditing = false
                                }
                            }
                        },
                        onCancel = {
                            pendingDraftPhotoReplacement = null
                            clearUnsavedBatchAndExit()
                        }
                    )
                }
            }

            activeOutfitDetail != null -> {
                val detail = activeOutfitDetail!!
                OutfitDetailScreen(
                    initialTitle = detail.title,
                    initialItems = detail.items,
                    allWardrobeItems = items,
                    existingOutfitId = detail.existingOutfitId,
                    onBack = { activeOutfitDetail = null },
                    onOpenTryOn2D = { chosenItems ->
                        tryOnInitialItems = chosenItems
                        showTryOnDialog = true
                    },
                    onMarkOutfitWorn = { wornItems ->
                        scope.launch {
                            repository.markItemsWorn(wornItems.map { it.id })
                            Toast.makeText(
                                context,
                                if (isEn) "Marked as worn today" else "Bugün giyildi olarak işlendi",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onUpdateWearCounts = { updates ->
                        scope.launch {
                            repository.setItemsWearCounts(updates)
                            Toast.makeText(
                                context,
                                if (isEn) "Wear count updated" else "Giyilme sayısı güncellendi",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onOpenItem = { itemId -> selectedItemId = itemId },
                    onShareOutfit = { t, ps, sc -> social.sharingOutfitTarget = ShareOutfitRequest(t, ps, sc) },
                    onSaveOutfit = { title, chosenItems, score, _, existingId ->
                        scope.launch {
                            val outfitObj = Outfit(
                                id = existingId ?: repository.generateId(),
                                title = title,
                                itemIds = chosenItems.map { it.id },
                                season = Season.ALL,
                                harmonyScore = score
                            )
                            if (existingId != null) {
                                repository.updateOutfit(outfitObj)
                            } else {
                                repository.addOutfit(outfitObj)
                            }
                            activeOutfitDetail = null
                            Toast.makeText(
                                context,
                                if (isEn) "Outfit saved" else "Kombin kaydedildi",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                )
            }

            else -> {
                // Main 5-tab pager: Desktop Sidebar (tablet landscape / wide) or Mobile FloatingDock
                // Shared snow bridge & full-screen snowfall overlay so snow falls across both sidebar and workspace
                val dockSnowBridge = remember { WinterDockSnowBridge() }
                var lastDockPage by remember { mutableIntStateOf(pagerState.currentPage) }
                LaunchedEffect(selectedItemId) {
        val openId = selectedItemId ?: return@LaunchedEffect
        val cat = items.firstOrNull { it.id == openId }?.category?.name ?: "TOP"
        AnalyticsService.trackFeature("item_detail_modal_open", cat)
    }

    LaunchedEffect(pagerState.currentPage) {
                    if (pagerState.currentPage != lastDockPage) {
                        lastDockPage = pagerState.currentPage
                        if (winterThemeEnabled) {
                            dockSnowBridge.triggerTabShake()
                        }
                    }
                }
                LaunchedEffect(responsive.isDesktopLayout) {
                    if (responsive.isDesktopLayout) {
                        dockSnowBridge.clearDockBounds()
                    } else {
                        dockSnowBridge.clearCtaBounds()
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        if (responsive.isDesktopLayout) {
                            val profileLabel = if (userProfile.username.isNotBlank()) {
                                "@${userProfile.username}"
                            } else {
                                if (isEn) "Profile" else "Profil"
                            }
                            DesktopSidebar(
                                currentPage = pagerState.currentPage,
                                collapsed = desktopSidebarCollapsed,
                                dockBridge = dockSnowBridge,
                                socialIcon = SocialCommunityIcon,
                                onToggleCollapsed = { desktopSidebarCollapsed = !desktopSidebarCollapsed },
                                onTabSelected = { targetPage ->
                                    scope.launch {
                                        if (pagerState.currentPage == targetPage) {
                                            handleSmartScrollToggle(
                                                tabIndex = targetPage,
                                                wardrobeGridState = wardrobeGridState,
                                                outfitsListState = outfitsListState,
                                                socialListState = socialListState,
                                                inspirationListState = inspirationListState,
                                                summaryListState = summaryListState,
                                                savedScrollPositions = savedScrollPositions
                                            )
                                        } else {
                                            pagerState.animateScrollToPage(
                                                page = targetPage,
                                                animationSpec = androidx.compose.animation.core.tween(
                                                    durationMillis = 380,
                                                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                                                )
                                            )
                                        }
                                    }
                                },
                                onPrimaryCtaClick = { action ->
                                    when (action) {
                                        DesktopCtaAction.ADD_GARMENT -> launchGalleryFor(PhotoTarget.NEW_SEPARATE_ITEMS_FROM_HOME)
                                        DesktopCtaAction.CREATE_OUTFIT -> createOutfitTriggerNonce += 1
                                        DesktopCtaAction.CREATE_SOCIAL_POST -> createSocialPostTriggerNonce += 1
                                        DesktopCtaAction.STYLE_DISCOVERY -> openSwipeDiscoveryNonce += 1
                                    }
                                },
                                onOpenProfile = { social.showProfileHub = true },
                                onOpenSettings = { showSettingsDialog = true },
                                profileLabel = profileLabel,
                                profileAvatarBase64 = userProfile.avatarThumbBase64.ifBlank { userProfile.avatarBase64 },
                                unreadActivityCount = social.pendingRequestsCount + social.unreadNotificationsCount
                            )
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                            BalancedHorizontalPager(
                                state = pagerState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = if (winterThemeEnabled) 10.dp else 0.dp),
                                beyondViewportPageCount = 1
                            ) { page ->
                                when (page) {
                                    0 -> WardrobeScreen(
                                        items = items,
                                        onItemClick = { selectedItemId = it.id },
                                        onToggleFavorite = { id -> scope.launch { repository.toggleFavorite(id) } },
                                        onShareItem = { social.sharingItemTarget = it },
                                        onReorderItem = { fromId, toId ->
                                            scope.launch { repository.reorderItem(fromId, toId) }
                                        },
                                        onAddFromCamera = { launchCameraFor(PhotoTarget.NEW_SEPARATE_ITEMS_FROM_HOME) },
                                        onAddFromGallery = { launchGalleryFor(PhotoTarget.NEW_SEPARATE_ITEMS_FROM_HOME) },
                                        onOpenSettings = { showSettingsDialog = true },
                                        onCheckAllWishlistPrices = { checkAllWishlistPricesNow() },
                                        onWishlistOpened = { maybeRunForegroundWishlistPriceCheck() },
                                        isCheckingPrices = isCheckingPrices,
                                        priceCheckProgress = priceCheckProgress,
                                        gridState = wardrobeGridState,
                                        viewState = wardrobeViewState,
                                        onViewStateChange = { wardrobeViewState = it },
                                        sidebarCollapsed = desktopSidebarCollapsed
                                    )

                                    1 -> OutfitsScreen(
                                        items = items,
                                        savedOutfits = outfits,
                                        onOpenTryOn2D = { chosen ->
                                            AnalyticsService.trackFeature("tryon_3d", "outfits")
                                            tryOnInitialItems = chosen
                                            showTryOnDialog = true
                                        },
                                        onOpenOutfitDetail = { title, pieceList, existingId ->
                                            AnalyticsService.trackFeature("outfit_builder")
                                            activeOutfitDetail = OutfitDetailState(title, pieceList, existingId)
                                        },
                                        onSaveOutfit = { title, pieceList, score ->
                                            AnalyticsService.trackFeature("outfit_save")
                                            scope.launch {
                                                val sorted = OutfitRecommendationEngine.sortTopToBottom(pieceList)
                                                repository.addOutfit(
                                                    Outfit(
                                                        id = repository.generateId(),
                                                        title = title,
                                                        itemIds = sorted.map { it.id },
                                                        season = Season.ALL,
                                                        harmonyScore = score
                                                    )
                                                )
                                                Toast.makeText(
                                                    context,
                                                    if (isEn) "Outfit saved" else "Kombin kaydedildi",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        },
                                        onMarkOutfitWorn = { worn ->
                                            AnalyticsService.trackFeature("wear_mark", "outfit")
                                            scope.launch {
                                                repository.markItemsWorn(worn.map { it.id })
                                                Toast.makeText(
                                                    context,
                                                    if (isEn) "Marked as worn" else "Giyildi olarak işaretlendi",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        },
                                        onUpdateWearCounts = { updates ->
                                            scope.launch {
                                                repository.setItemsWearCounts(updates)
                                                Toast.makeText(
                                                    context,
                                                    if (isEn) "Wear count updated" else "Giyilme sayısı güncellendi",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        },
                                        onDeleteOutfit = { id -> scope.launch { repository.deleteOutfit(id) } },
                                        onShareOutfit = { t, ps, sc, wl -> social.sharingOutfitTarget = ShareOutfitRequest(t, ps, sc, wl) },
                                        onOpenSettings = { showSettingsDialog = true },
                                        onOpenProfile = { social.showProfileHub = true },
                                        profileAvatarBase64 = userProfile.avatarThumbBase64.ifBlank { userProfile.avatarBase64 },
                                        pendingRequestsCount = social.pendingRequestsCount,
                                        unreadActivityCount = social.pendingRequestsCount + social.unreadNotificationsCount,
                                        onOpenActivity = {
                                            ensureNotificationPermission()
                                            social.showActivityHeartDialog = true
                                        },
                                        genderPref = activeGender,
                                        flatteringColors = flatteringColors,
                                        onOpenItem = { itemId -> selectedItemId = itemId },
                                        remoteConfig = remoteConfig,
                                        onRequireFeature = ::runGatedFeature,
                                        listState = outfitsListState,
                                        createOutfitTriggerNonce = createOutfitTriggerNonce
                                    )

                                    2 -> SocialFeedScreen(
                                        items = items,
                                        outfits = outfits,
                                        myProfile = userProfile,
                                        repository = repository,
                                        profileAvatarBase64 = userProfile.avatarThumbBase64.ifBlank { userProfile.avatarBase64 },
                                        pendingRequestsCount = social.pendingRequestsCount,
                                        unreadActivityCount = social.unreadNotificationsCount,
                                        unreadDmCount = social.unreadDmCount,
                                        onOpenActivity = {
                                            ensureNotificationPermission()
                                            social.showActivityHeartDialog = true
                                        },
                                        onOpenDiscover = { social.showDiscoverDialog = true },
                                        onOpenDmInbox = { social.showDmInboxDialog = true },
                                        onOpenProfile = { social.showProfileHub = true },
                                        onOpenOtherProfile = { uid -> social.activeOtherProfile = uid to false },
                                        onProfileUpdated = { next -> userProfile = next },
                                        onReplyPostInDm = { post -> social.replyPostInDmTarget = post },
                                        onForwardPostInDm = { post -> social.forwardPostInDmTarget = post },
                                        accountSessionNonce = social.accountSessionNonce,
                                        listState = socialListState,
                                        createPostTriggerNonce = createSocialPostTriggerNonce
                                    )

                                    3 -> InspirationScreen(
                                        isActiveTab = pagerState.currentPage == 3,
                                        onOpenSettings = { showSettingsDialog = true },
                                        onOpenProfile = { social.showProfileHub = true },
                                        profileAvatarBase64 = userProfile.avatarThumbBase64.ifBlank { userProfile.avatarBase64 },
                                        pendingRequestsCount = social.pendingRequestsCount,
                                        unreadActivityCount = social.pendingRequestsCount + social.unreadNotificationsCount,
                                        onOpenActivity = {
                                            ensureNotificationPermission()
                                            social.showActivityHeartDialog = true
                                        },
                                        preferredGender = activeGender,
                                        persistedGender = activeLookGender,
                                        onSelectGender = onChangeLookGender,
                                        items = items,
                                        facePhotoVersion = facePhotoVersion,
                                        onPickFaceFromGallery = { faceGalleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                        onCaptureFaceFromCamera = { launchCameraFor(PhotoTarget.USER_FACE_PHOTO) },
                                        likedLookIds = likedLookIds,
                                        dislikedLookIds = dislikedLookIds,
                                        visitNonce = inspirationVisitNonce,
                                        onRecordLookSwipe = ::recordLookSwipe,
                                        remoteConfig = remoteConfig,
                                        onRequireFeature = ::runGatedFeature,
                                        listState = inspirationListState,
                                        openSwipeDiscoveryNonce = openSwipeDiscoveryNonce,
                                        sidebarCollapsed = desktopSidebarCollapsed
                                    )

                                    else -> PaletteStatsScreen(
                                        items = items,
                                        outfits = outfits,
                                        onOpenSettings = { showSettingsDialog = true },
                                        onOpenProfile = { social.showProfileHub = true },
                                        profileAvatarBase64 = userProfile.avatarThumbBase64.ifBlank { userProfile.avatarBase64 },
                                        pendingRequestsCount = social.pendingRequestsCount,
                                        unreadActivityCount = social.pendingRequestsCount + social.unreadNotificationsCount,
                                        onOpenActivity = {
                                            ensureNotificationPermission()
                                            social.showActivityHeartDialog = true
                                        },
                                        facePhotoVersion = facePhotoVersion,
                                        genderPref = activeGender,
                                        onPickBodyFromGallery = { bodyGalleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                        onCaptureBodyFromCamera = { launchCameraFor(PhotoTarget.USER_BODY_PHOTO) },
                                        onOpenItem = { itemId -> selectedItemId = itemId },
                                        remoteConfig = remoteConfig,
                                        listState = summaryListState
                                    )
                                }
                            }

                            // Gallery Add FAB on Wardrobe tab (hidden on Desktop layout where sidebar holds CTA)
                            if (pagerState.currentPage == 0 && !responsive.isDesktopLayout) {
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(end = 20.dp, bottom = 92.dp)
                                        .size(56.dp)
                                        .clickable { launchGalleryFor(PhotoTarget.NEW_SEPARATE_ITEMS_FROM_HOME) },
                                    shape = CircleShape,
                                    color = DressKitStyle.buttonBg(),
                                    shadowElevation = 6.dp
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.ic_tshirt_add),
                                            contentDescription = strings.pickFromGallery,
                                            tint = DressKitStyle.buttonFg(),
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                            }

                            MainDockAndWinterOverlays(
                                pagerState = pagerState,
                                dockSnowBridge = dockSnowBridge,
                                showBottomDock = !responsive.isDesktopLayout,
                                wardrobeGridState = wardrobeGridState,
                                outfitsListState = outfitsListState,
                                socialListState = socialListState,
                                inspirationListState = inspirationListState,
                                summaryListState = summaryListState,
                                savedScrollPositions = savedScrollPositions
                            )
                        }
                    }

                    // Full-screen snowfall covering both left sidebar (accumulates on CTA) and main content
                    WinterSnowfallOverlay(
                        dockBridge = dockSnowBridge,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // Overlay ItemDetailScreen above live wardrobe/sidebar (floating scrim modal >= 840dp, full-screen < 840dp)
        if (!isAddingOrEditing && selectedItem != null) {
            val item = selectedItem
            val relatedOutfits = remember(item.id, outfits) {
                outfits.filter { it.itemIds.contains(item.id) }
            }
            ItemDetailScreen(
                item = item,
                relatedOutfits = relatedOutfits,
                isTransformingStudio = isTransformingStudio,
                isRemovingBg = isRemovingBg,
                onBack = { selectedItemId = null },
                onEdit = {
                    editingItem = item
                    pendingDraftPhotos = emptyList()
                    pendingDraftPhotoReplacement = null
                    isAddingOrEditing = true
                },
                onShareItem = { social.sharingItemTarget = item },
                onToggleFavorite = {
                    scope.launch { repository.toggleFavorite(item.id) }
                },
                onToggleExcludeFromOutfits = {
                    scope.launch { repository.toggleExcludeFromOutfits(item.id) }
                },
                onSelectRemoveBg = { photoIdx ->
                    applyOfflineRemoveBg(item, photoIdx)
                },
                onManualBgEdited = { photoIdx, newCutoutName ->
                    scope.launch {
                        repository.replaceCutoutPhotoAtIndex(item.id, photoIdx, newCutoutName)
                    }
                },
                onSelectOriginal = {
                    scope.launch { repository.setPhotoMode(item.id, useOriginal = true, useCatalog = false) }
                },
                onSelectOrCreateCatalog = { photoIdx ->
                    transformItemPhotoToEcommerce(item, photoIdx)
                },
                onMarkWorn = {
                    AnalyticsService.trackFeature("wear_mark", "item")
                    scope.launch { repository.markItemsWorn(listOf(item.id)) }
                },
                onUpdateWearCount = { newCount ->
                    AnalyticsService.trackFeature("wear_mark", "count")
                    scope.launch {
                        repository.setItemsWearCounts(mapOf(item.id to newCount))
                        Toast.makeText(
                            context,
                            if (isEn) "Wear count updated" else "Giyilme sayısı güncellendi",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onMoveToWardrobe = {
                    AnalyticsService.trackFeature("wishlist_move")
                    scope.launch {
                        repository.toggleWishlist(item.id, moveToWardrobe = true)
                        Toast.makeText(context, strings.movedToWardrobeMsg, Toast.LENGTH_SHORT).show()
                    }
                },
                onCheckWishlistPrice = {
                    AnalyticsService.trackFeature("price_check", "single")
                    checkSingleWishlistItemPrice(item)
                },
                isCheckingWishlistPrice = isCheckingPrices,
                onAddCameraPhoto = {
                    launchCameraFor(PhotoTarget.APPEND_TO_EXISTING_ITEM, item.id)
                },
                onAddGalleryPhotos = {
                    launchGalleryFor(PhotoTarget.APPEND_TO_EXISTING_ITEM, item.id)
                },
                onEditCurrentPhoto = { idx ->
                    val srcName = item.originalPhotoFileNames.getOrNull(idx)
                        ?: item.photoFileNames.getOrNull(idx)
                    if (srcName != null) {
                        AnalyticsService.trackFeature("crop_photo", "detail")
                        openCropperForSavedPhoto(
                            fileName = srcName,
                            target = PhotoTarget.EDIT_SINGLE_EXISTING_ITEM_PHOTO,
                            photoIndex = idx,
                            itemId = item.id
                        )
                    }
                },
                onSetCoverPhoto = { idx ->
                    scope.launch { repository.setCoverPhotoAtIndex(item.id, idx) }
                },
                onRemovePhoto = { idx ->
                    scope.launch { repository.removePhotoAtIndex(item.id, idx) }
                },
                onDeleteItem = {
                    val id = item.id
                    AnalyticsService.trackFeature("item_delete")
                    selectedItemId = null
                    scope.launch { repository.deleteItem(id) }
                }
            )
        }

        LaunchSplashOverlay(visible = showSplash)
    }
}

@androidx.compose.runtime.Stable
internal class SocialOverlayState {
    var pendingRequestsCount by mutableIntStateOf(0)
    var unreadNotificationsCount by mutableIntStateOf(0)
    var unreadDmCount by mutableIntStateOf(0)
    var accountSessionNonce by mutableIntStateOf(0)
    var showProfileHub by mutableStateOf(false)
    var showDiscoverDialog by mutableStateOf(false)
    var showActivityHeartDialog by mutableStateOf(false)
    var showDmInboxDialog by mutableStateOf(false)
    var replyPostInDmTarget by mutableStateOf<SocialPostData?>(null)
    var forwardPostInDmTarget by mutableStateOf<SocialPostData?>(null)
    var sharingItemTarget by mutableStateOf<ClothingItem?>(null)
    var activeSharedItemId by mutableStateOf<String?>(null)
    var sharingOutfitTarget by mutableStateOf<ShareOutfitRequest?>(null)
    var activeSharedOutfitId by mutableStateOf<String?>(null)
    var activeSocialPostTarget by mutableStateOf<Pair<String, String>?>(null)
    var activeOtherProfile by mutableStateOf<Pair<String, Boolean>?>(null)
    var pendingCustomShowcasePhotoUrl by mutableStateOf<String?>(null)

    fun handleIncomingTarget(target: DeepLinkTarget) {
        when (target) {
            is DeepLinkTarget.SharedItem -> activeSharedItemId = target.shareId
            is DeepLinkTarget.SharedOutfit -> activeSharedOutfitId = target.shareId
            is DeepLinkTarget.UserProfile -> activeOtherProfile = target.usernameOrUid to !target.isUid
            is DeepLinkTarget.SocialPost -> activeSocialPostTarget = target.postId to target.ownerUid
        }
    }

    fun dismissAll() {
        showProfileHub = false
        showDiscoverDialog = false
        showActivityHeartDialog = false
        showDmInboxDialog = false
        replyPostInDmTarget = null
        forwardPostInDmTarget = null
        sharingItemTarget = null
        activeSharedItemId = null
        sharingOutfitTarget = null
        activeSharedOutfitId = null
        activeSocialPostTarget = null
        activeOtherProfile = null
    }
}

@Composable
private fun SocialAndShareModals(
    social: SocialOverlayState,
    activeDmPartnerUid: String?,
    onChangeActiveDmPartnerUid: (String?) -> Unit,
    userProfile: LocalProfileConfig,
    onProfileUpdated: (LocalProfileConfig) -> Unit,
    items: List<ClothingItem>,
    outfits: List<Outfit>,
    repository: WardrobeRepository,
    onPickAvatarGallery: () -> Unit,
    onCaptureAvatarCamera: () -> Unit,
    onRequestCustomShowcasePhoto: () -> Unit,
    onEnsureNotificationPermission: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    AccountAuthService.activeOtpChallenge?.let { activeChallenge ->
        com.dresskit.wardrobe.ui.screens.OtpVerificationDialog(
            challenge = activeChallenge,
            allItems = items,
            allOutfits = outfits,
            onCompleted = { result ->
                val callback = AccountAuthService.consumeActiveOtpSuccessCallback()
                AccountAuthService.clearActiveOtpChallenge()
                onProfileUpdated(result.profile)
                social.pendingRequestsCount = 0
                social.unreadNotificationsCount = 0
                social.unreadDmCount = 0
                SocialProfileService.invalidateProfileHeaderCache()
                social.accountSessionNonce++
                callback?.invoke(result.profile)
            },
            onCancel = {
                AccountAuthService.clearActiveOtpChallenge()
            }
        )
    }

    social.sharingItemTarget?.let { targetItem ->
        ShareGarmentDialog(
            item = targetItem,
            profile = userProfile,
            allItems = items,
            allOutfits = outfits,
            onProfileUpdated = onProfileUpdated,
            onOpenProfileSettings = {
                social.sharingItemTarget = null
                social.showProfileHub = true
            },
            onDismiss = { social.sharingItemTarget = null }
        )
    }

    social.activeSharedItemId?.let { sId ->
        SharedItemViewerDialog(
            shareId = sId,
            myProfile = userProfile,
            repository = repository,
            allItems = items,
            allOutfits = outfits,
            onProfileUpdated = onProfileUpdated,
            onOpenUserProfile = { uid ->
                social.activeSharedItemId = null
                social.activeOtherProfile = uid to false
            },
            onDismiss = { social.activeSharedItemId = null }
        )
    }

    social.sharingOutfitTarget?.let { req ->
        ShareOutfitDialog(
            title = req.title,
            pieces = req.items,
            harmonyScore = req.harmonyScore,
            weatherLabel = req.weatherLabel,
            profile = userProfile,
            allItems = items,
            allOutfits = outfits,
            onProfileUpdated = onProfileUpdated,
            onOpenProfileSettings = {
                social.sharingOutfitTarget = null
                social.showProfileHub = true
            },
            onDismiss = { social.sharingOutfitTarget = null }
        )
    }

    social.activeSharedOutfitId?.let { oId ->
        SharedOutfitViewerDialog(
            shareId = oId,
            myProfile = userProfile,
            repository = repository,
            allItems = items,
            allOutfits = outfits,
            onProfileUpdated = onProfileUpdated,
            onOpenUserProfile = { uid ->
                social.activeSharedOutfitId = null
                social.activeOtherProfile = uid to false
            },
            onDismiss = { social.activeSharedOutfitId = null }
        )
    }

    social.activeOtherProfile?.let { (uOrUid, isUsername) ->
        OtherProfileDialog(
            targetUidOrUsername = uOrUid,
            isUsername = isUsername,
            myProfile = userProfile,
            repository = repository,
            allItems = items,
            allOutfits = outfits,
            onProfileUpdated = onProfileUpdated,
            onSelectUser = { nextId, nextIsUser ->
                social.activeOtherProfile = nextId to nextIsUser
            },
            onOpenDmChat = { partnerUid ->
                social.activeOtherProfile = null
                onChangeActiveDmPartnerUid(partnerUid)
            },
            onDismiss = { social.activeOtherProfile = null }
        )
    }

    if (social.showProfileHub) {
        ProfileHubScreen(
            myProfile = userProfile,
            items = items,
            outfits = outfits,
            repository = repository,
            pendingCustomPhotoDataUrl = social.pendingCustomShowcasePhotoUrl,
            onConsumeCustomPhotoDataUrl = { social.pendingCustomShowcasePhotoUrl = null },
            onProfileUpdated = onProfileUpdated,
            onPickAvatarGallery = onPickAvatarGallery,
            onCaptureAvatarCamera = onCaptureAvatarCamera,
            onRemoveAvatar = {
                scope.launch {
                    val next = userProfile.copy(avatarBase64 = "", avatarThumbBase64 = "")
                    SocialProfileService.saveLocalProfile(context, next)
                    onProfileUpdated(next)
                    AnalyticsService.updateProfileIdentity(context, next.username, next.displayName, "")
                    SocialProfileService.saveAndSyncProfile(context, next, items, outfits)
                        .onSuccess { onProfileUpdated(it) }
                }
            },
            onRequestCustomShowcasePhoto = onRequestCustomShowcasePhoto,
            unreadActivityCount = social.pendingRequestsCount + social.unreadNotificationsCount,
            onOpenActivity = {
                onEnsureNotificationPermission()
                social.showActivityHeartDialog = true
            },
            onAccountChanged = {
                social.pendingRequestsCount = 0
                social.unreadNotificationsCount = 0
                social.unreadDmCount = 0
                SocialProfileService.invalidateProfileHeaderCache()
                onProfileUpdated(SocialProfileService.loadLocalProfile(context))
                social.accountSessionNonce++
            },
            onOpenDeepLink = { target ->
                social.showProfileHub = false
                social.handleIncomingTarget(target)
            },
            onDismiss = {
                social.showProfileHub = false
                scope.launch {
                    SocialProfileService.fetchPendingFollowRequests(context).onSuccess {
                        social.pendingRequestsCount = it.size
                    }
                }
            }
        )
    }

    if (social.showDiscoverDialog) {
        DiscoverUsersDialog(
            myUid = AnalyticsService.getCurrentUid(context),
            myProfile = userProfile,
            repository = repository,
            onOpenDeepLink = { target ->
                social.showDiscoverDialog = false
                social.handleIncomingTarget(target)
            },
            onSelectUser = { uidOrName, isUser ->
                social.activeOtherProfile = uidOrName to isUser
            },
            onDismiss = { social.showDiscoverDialog = false }
        )
    }

    if (social.showActivityHeartDialog) {
        ActivityHeartDialog(
            myProfile = userProfile,
            repository = repository,
            allItems = items,
            allOutfits = outfits,
            onProfileUpdated = onProfileUpdated,
            onOpenDmUid = onChangeActiveDmPartnerUid,
            onOpenProfileUid = { uid -> social.activeOtherProfile = uid to false },
            onOpenPost = { pId, owner -> social.activeSocialPostTarget = pId to owner },
            onUnreadChanged = { social.unreadNotificationsCount = it },
            onDismiss = {
                social.showActivityHeartDialog = false
                scope.launch {
                    SocialProfileService.fetchPendingFollowRequests(context).onSuccess {
                        social.pendingRequestsCount = it.size
                    }
                }
            }
        )
    }

    if (social.showDmInboxDialog) {
        DirectMessageInboxDialog(
            myProfile = userProfile,
            allItems = items,
            allOutfits = outfits,
            onProfileUpdated = onProfileUpdated,
            onOpenChat = onChangeActiveDmPartnerUid,
            onDismiss = {
                social.showDmInboxDialog = false
                scope.launch { social.unreadDmCount = DirectMessageService.countUnreadConversations(context) }
            }
        )
    }

    activeDmPartnerUid?.let { partnerUid ->
        DirectMessageChatDialog(
            partnerUid = partnerUid,
            myProfile = userProfile,
            allItems = items,
            allOutfits = outfits,
            onProfileUpdated = onProfileUpdated,
            onOpenOtherProfile = { uid -> social.activeOtherProfile = uid to false },
            onOpenSinglePost = { pId, owner -> social.activeSocialPostTarget = pId to owner },
            onUnreadChanged = {
                scope.launch { social.unreadDmCount = DirectMessageService.countUnreadConversations(context) }
            },
            onDismiss = {
                onChangeActiveDmPartnerUid(null)
                scope.launch { social.unreadDmCount = DirectMessageService.countUnreadConversations(context) }
            }
        )
    }

    social.replyPostInDmTarget?.let { p ->
        ReplyPostInDmDialog(
            post = p,
            myProfile = userProfile,
            allItems = items,
            allOutfits = outfits,
            onProfileUpdated = onProfileUpdated,
            onSentOpenChat = onChangeActiveDmPartnerUid,
            onDismiss = { social.replyPostInDmTarget = null }
        )
    }

    social.forwardPostInDmTarget?.let { p ->
        ForwardPostToDmDialog(
            post = p,
            myProfile = userProfile,
            allItems = items,
            allOutfits = outfits,
            onProfileUpdated = onProfileUpdated,
            onDismiss = { social.forwardPostInDmTarget = null }
        )
    }

    social.activeSocialPostTarget?.let { (postId, postOwner) ->
        SinglePostDeepLinkDialog(
            postId = postId,
            ownerUid = postOwner,
            myProfile = userProfile,
            items = items,
            outfits = outfits,
            repository = repository,
            onProfileUpdated = onProfileUpdated,
            onReplyPostInDm = { post -> social.replyPostInDmTarget = post },
            onForwardPostInDm = { post -> social.forwardPostInDmTarget = post },
            onOpenOtherProfile = { uid -> social.activeOtherProfile = uid to false },
            onDismiss = { social.activeSocialPostTarget = null }
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.MainDockAndWinterOverlays(
    pagerState: androidx.compose.foundation.pager.PagerState,
    dockSnowBridge: WinterDockSnowBridge,
    showBottomDock: Boolean,
    wardrobeGridState: LazyGridState,
    outfitsListState: LazyListState,
    socialListState: LazyListState,
    inspirationListState: LazyListState,
    summaryListState: LazyListState,
    savedScrollPositions: MutableMap<Int, Pair<Int, Int>>
) {
    val scope = rememberCoroutineScope()

    if (showBottomDock) {
        // Floating Bottom Dock with Smart Scroll-to-Top, Position Restore & Winter Snow Physics
        FloatingDock(
            currentPage = pagerState.currentPage,
            dockBridge = dockSnowBridge,
            onTabSelected = { targetPage ->
                scope.launch {
                    if (pagerState.currentPage == targetPage) {
                        handleSmartScrollToggle(
                            tabIndex = targetPage,
                            wardrobeGridState = wardrobeGridState,
                            outfitsListState = outfitsListState,
                            socialListState = socialListState,
                            inspirationListState = inspirationListState,
                            summaryListState = summaryListState,
                            savedScrollPositions = savedScrollPositions
                        )
                    } else {
                        pagerState.animateScrollToPage(
                            page = targetPage,
                            animationSpec = androidx.compose.animation.core.tween(
                                durationMillis = 380,
                                easing = androidx.compose.animation.core.FastOutSlowInEasing
                            )
                        )
                    }
                }
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 16.dp)
        )
    }

    WinterTopGarlandOverlay(modifier = Modifier.align(Alignment.TopCenter))
}

@Composable
private fun LaunchSplashOverlay(visible: Boolean) {
    AnimatedVisibility(
        visible = visible,
        exit = fadeOut(animationSpec = tween(durationMillis = 380))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(DressKitStyle.canvasBg()),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                    shadowElevation = 4.dp,
                    modifier = Modifier.size(92.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Image(
                            painter = painterResource(id = R.drawable.app_logo_custom),
                            contentDescription = "Dolabım Logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(26.dp))
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Dolabım",
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp
                    ),
                    color = DressKitStyle.primaryInk()
                )
                Text(
                    text = "by Kyhlaer",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.8.sp
                    ),
                    color = DressKitStyle.secondaryInk()
                )
            }
        }
    }
}

private suspend fun handleSmartScrollToggle(
    tabIndex: Int,
    wardrobeGridState: LazyGridState,
    outfitsListState: LazyListState,
    socialListState: LazyListState,
    inspirationListState: LazyListState,
    summaryListState: LazyListState,
    savedScrollPositions: MutableMap<Int, Pair<Int, Int>>
) {
    if (tabIndex == 0) {
        val idx = wardrobeGridState.firstVisibleItemIndex
        val off = wardrobeGridState.firstVisibleItemScrollOffset
        if (idx > 0 || off > 0) {
            savedScrollPositions[0] = idx to off
            wardrobeGridState.animateScrollToItem(0, 0)
        } else {
            val saved = savedScrollPositions[0]
            if (saved != null && (saved.first > 0 || saved.second > 0)) {
                wardrobeGridState.animateScrollToItem(saved.first, saved.second)
            }
        }
        return
    }

    val listState = when (tabIndex) {
        1 -> outfitsListState
        2 -> socialListState
        3 -> inspirationListState
        else -> summaryListState
    }
    val idx = listState.firstVisibleItemIndex
    val off = listState.firstVisibleItemScrollOffset
    if (idx > 0 || off > 0) {
        savedScrollPositions[tabIndex] = idx to off
        listState.animateScrollToItem(0, 0)
    } else {
        val saved = savedScrollPositions[tabIndex]
        if (saved != null && (saved.first > 0 || saved.second > 0)) {
            listState.animateScrollToItem(saved.first, saved.second)
        }
    }
}

internal val SocialCommunityIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "SocialCommunity",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        addPath(
            pathData = PathParser().parsePathString(
                "M12 3C6.9 3 3 6.58 3 11c0 2.02.82 3.87 2.18 5.28L4.1 20.1a.75.75 0 0 0 .97.92l3.94-1.44C9.96 19.86 10.96 20 12 20c5.1 0 9-3.58 9-8.5S17.1 3 12 3zm0 2c4.01 0 7 2.75 7 6.5S16.01 18 12 18c-.94 0-1.85-.14-2.71-.42l-.54-.17-.53.2-1.8.66.52-1.78.17-.57-.42-.42C5.63 14.37 5 12.78 5 11c0-3.32 3.05-6 7-6z"
            ).toNodes(),
            fill = SolidColor(Color.Black)
        )
        addPath(
            pathData = PathParser().parsePathString(
                "M12 7.4l1.15 2.75L15.9 11.3l-2.75 1.15L12 15.2l-1.15-2.75L8.1 11.3l2.75-1.15L12 7.4z"
            ).toNodes(),
            fill = SolidColor(Color.Black)
        )
    }.build()
}

@Composable
private fun FloatingDock(
    currentPage: Int,
    dockBridge: WinterDockSnowBridge,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = appStrings()
    val winterEnabled = com.dresskit.wardrobe.ui.theme.LocalWinterThemeEnabled.current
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
                        animationSpec = androidx.compose.animation.core.tween(durationMillis = 48)
                    )
                    shakeRot.snapTo(keyframesR[i])
                }
                shakeRot.animateTo(0f, animationSpec = androidx.compose.animation.core.tween(32))
            }
        }
    }

    val tabs: List<Pair<ImageVector, String>> = listOf(
        Icons.Outlined.Checkroom to strings.appTitle,
        Icons.Outlined.Style to strings.tabOutfits,
        SocialCommunityIcon to strings.tabSocial,
        Icons.Outlined.Explore to strings.tabInspiration,
        Icons.Outlined.Palette to strings.tabSummary
    )

    val responsive = DressKitStyle.responsive()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = responsive.dockMaxWidth)
            .graphicsLayer {
                translationX = shakeX.value.dp.toPx()
                rotationZ = shakeRot.value
            }
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    val b = coords.boundsInRoot()
                    dockBridge.updateDockBounds(b.left, b.top, b.right)
                },
            shape = RoundedCornerShape(999.dp),
            color = DressKitStyle.dockBg(),
            shadowElevation = 8.dp,
            border = if (DressKitStyle.isStreet()) BorderStroke(1.dp, DressKitStyle.borderColor()) else null
        ) {
            androidx.compose.foundation.layout.BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp)
            ) {
                val slotWidth = maxWidth / tabs.size
                val pillOffset by androidx.compose.animation.core.animateDpAsState(
                    targetValue = slotWidth * currentPage.coerceIn(0, tabs.lastIndex),
                    animationSpec = androidx.compose.animation.core.spring(
                        dampingRatio = 0.84f,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                    ),
                    label = "dockPillOffset"
                )
                val pillHeight = 42.dp
                Row(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.width(pillOffset))
                    Box(
                        modifier = Modifier
                            .width(slotWidth)
                            .height(pillHeight)
                            .clip(RoundedCornerShape(999.dp))
                            .background(DressKitStyle.dockActiveBg())
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEachIndexed { index, (icon, desc) ->
                        val active = currentPage == index
                        val iconTint by androidx.compose.animation.animateColorAsState(
                            targetValue = if (active) DressKitStyle.dockActiveFg() else DressKitStyle.dockInactiveFg(),
                            animationSpec = androidx.compose.animation.core.tween(220),
                            label = "dockIconTint$index"
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(pillHeight)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(
                                    interactionSource = remember {
                                        androidx.compose.foundation.interaction.MutableInteractionSource()
                                    },
                                    indication = null
                                ) { onTabSelected(index) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = desc,
                                tint = iconTint,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
        WinterDockMiniOrnamentsOverlay(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-19).dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeSettingsDialog(
    currentTheme: AppThemeMode,
    currentLanguage: AppLanguage,
    currentGender: GenderPreference,
    inferredGender: GenderPreference,
    genderUserSet: Boolean,
    isCheckingUpdate: Boolean = false,
    showSelfUpdateCheck: Boolean = true,
    analyticsEnabled: Boolean = true,
    winterThemeEnabled: Boolean = true,
    onSelectTheme: (AppThemeMode) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSelectGender: (GenderPreference, Boolean) -> Unit,
    onToggleAnalytics: (Boolean) -> Unit = {},
    onToggleWinterTheme: (Boolean) -> Unit = {},
    onOpenPromptDialog: () -> Unit,
    onOpenReleaseNotesDialog: () -> Unit,
    onCheckForUpdate: () -> Unit = {},
    myProfile: LocalProfileConfig = LocalProfileConfig(),
    allItems: List<ClothingItem> = emptyList(),
    allOutfits: List<Outfit> = emptyList(),
    onProfileUpdated: (LocalProfileConfig) -> Unit = {},
    onAccountChanged: () -> Unit = {},
    onBackupRestored: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val strings = appStrings()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val backupCtx = LocalContext.current
    val backupScope = rememberCoroutineScope()
    var pendingExportWithAccount by remember { mutableStateOf(false) }
    var backupBusy by remember { mutableStateOf(false) }
    var pendingRestoreChoice by remember { mutableStateOf<Pair<Uri, com.dresskit.wardrobe.data.BackupPreviewInfo>?>(null) }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val incAcc = pendingExportWithAccount
        backupScope.launch {
            backupBusy = true
            com.dresskit.wardrobe.data.BackupManager.exportBackupToUri(
                context = backupCtx,
                uri = uri,
                includeAccount = incAcc,
                appVersion = AppUpdateManager.getInstalledVersionName(backupCtx)
            ).onSuccess { info ->
                Toast.makeText(
                    backupCtx,
                    localizedText(
                        currentLanguage,
                        "Yedek kaydedildi (${info.itemCount} kıyafet, ${info.outfitCount} kombin, ${info.photoCount} foto)",
                        "Backup saved (${info.itemCount} items, ${info.outfitCount} outfits, ${info.photoCount} photos)"
                    ),
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { err ->
                Toast.makeText(backupCtx, err.message ?: "Yedek kaydedilemedi", Toast.LENGTH_SHORT).show()
            }
            backupBusy = false
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        backupScope.launch {
            backupBusy = true
            com.dresskit.wardrobe.data.BackupManager.inspectBackupFromUri(backupCtx, uri)
                .onSuccess { preview ->
                    pendingRestoreChoice = uri to preview
                }
                .onFailure { err ->
                    Toast.makeText(backupCtx, err.message ?: "Geçersiz yedek dosyası", Toast.LENGTH_SHORT).show()
                }
            backupBusy = false
        }
    }

    pendingRestoreChoice?.let { (uri, preview) ->
        AlertDialog(
            onDismissRequest = { pendingRestoreChoice = null },
            containerColor = DressKitStyle.cardSurface(),
            title = {
                Text(
                    localizedText(currentLanguage, "Yedekten Geri Yükle", "Restore from Backup"),
                    color = primaryInk,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        localizedText(
                            currentLanguage,
                            "${preview.itemCount} kıyafet · ${preview.outfitCount} kombin · ${preview.photoCount} fotoğraf",
                            "${preview.itemCount} items · ${preview.outfitCount} outfits · ${preview.photoCount} photos"
                        ),
                        color = primaryInk,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = if (preview.includeAccount) {
                            localizedText(
                                currentLanguage,
                                "Hesap verisi içeriyor${preview.accountUsername.takeIf { it.isNotBlank() }?.let { " (@$it)" } ?: ""}",
                                "Includes account data${preview.accountUsername.takeIf { it.isNotBlank() }?.let { " (@$it)" } ?: ""}"
                            )
                        } else {
                            localizedText(
                                currentLanguage,
                                "Hesap verisi içermez (sadece dolap & ayarlar)",
                                "Closet & settings only (no account data)"
                            )
                        },
                        color = if (preview.includeAccount) DressKitStyle.accentColor() else secondaryInk,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (preview.includeAccount) {
                        Button(
                            onClick = {
                                pendingRestoreChoice = null
                                backupScope.launch {
                                    backupBusy = true
                                    com.dresskit.wardrobe.data.BackupManager.restoreBackupFromUri(backupCtx, uri, restoreAccount = true)
                                        .onSuccess { res ->
                                            onBackupRestored()
                                            Toast.makeText(
                                                backupCtx,
                                                localizedText(
                                                    currentLanguage,
                                                    "Geri yüklendi: ${res.itemCount} kıyafet, ${res.outfitCount} kombin, ${res.photoCount} foto + Hesap",
                                                    "Restored: ${res.itemCount} items, ${res.outfitCount} outfits, ${res.photoCount} photos + Account"
                                                ),
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                        .onFailure { Toast.makeText(backupCtx, it.message ?: "Geri yüklenemedi", Toast.LENGTH_SHORT).show() }
                                    backupBusy = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg()),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(localizedText(currentLanguage, "Hesap + Tüm Verileri Yükle", "Restore Account + All Data"))
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            pendingRestoreChoice = null
                            backupScope.launch {
                                backupBusy = true
                                com.dresskit.wardrobe.data.BackupManager.restoreBackupFromUri(backupCtx, uri, restoreAccount = false)
                                    .onSuccess { res ->
                                        onBackupRestored()
                                        Toast.makeText(
                                            backupCtx,
                                            localizedText(
                                                currentLanguage,
                                                "Geri yüklendi: ${res.itemCount} kıyafet, ${res.outfitCount} kombin, ${res.photoCount} foto",
                                                "Restored: ${res.itemCount} items, ${res.outfitCount} outfits, ${res.photoCount} photos"
                                            ),
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                    .onFailure { Toast.makeText(backupCtx, it.message ?: "Geri yüklenemedi", Toast.LENGTH_SHORT).show() }
                                backupBusy = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(localizedText(currentLanguage, "Sadece Dolap & Ayarları Yükle", "Restore Closet & Settings Only"), color = primaryInk)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingRestoreChoice = null }) {
                    Text(strings.close, color = primaryInk)
                }
            }
        )
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding(),
            shape = RoundedCornerShape(DressKitStyle.cardCorner()),
            color = DressKitStyle.cardSurface(),
            border = BorderStroke(1.dp, DressKitStyle.borderColor())
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.settingsTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = primaryInk
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = strings.close, tint = primaryInk)
                    }
                }

                // Theme Selection
                Text(
                    text = strings.themeLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = secondaryInk
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppThemeMode.entries.forEach { mode ->
                        val selected = currentTheme == mode
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectTheme(mode) },
                            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                            color = if (selected) DressKitStyle.accentSoft() else DressKitStyle.secondarySurface(),
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) DressKitStyle.accentColor() else DressKitStyle.borderColor()
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = mode.label(currentLanguage),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = primaryInk
                                    )
                                    Text(
                                        text = mode.subtitle(currentLanguage),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = secondaryInk
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = DressKitStyle.accentColor()
                                    )
                                }
                            }
                        }
                    }
                }

                // Winter & New Year Theme Switch Card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                    color = DressKitStyle.secondarySurface(),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor())
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AcUnit,
                            contentDescription = null,
                            tint = DressKitStyle.accentColor(),
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = localizedText(
                                    currentLanguage,
                                    "Kış & Yılbaşı Teması",
                                    "Winter & New Year Theme",
                                    "Winter- & Neujahrsthema",
                                    "Thème Hiver & Nouvel An",
                                    "Tema Invierno y Año Nuevo",
                                    "冬季与新年主题"
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = primaryInk
                            )
                            Text(
                                text = localizedText(
                                    currentLanguage,
                                    "Kar yağışı, kar birikintisi ve zarif yılbaşı detayları",
                                    "Gentle snowfall, snow drift and festive details",
                                    "Sanfter Schneefall & dezente Festtagsdetails",
                                    "Chute de neige douce et détails festifs",
                                    "Nieve suave y detalles festivos sutiles",
                                    "柔和飘雪、积雪效果与精致节日装饰"
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = secondaryInk
                            )
                        }
                        Switch(
                            checked = winterThemeEnabled,
                            onCheckedChange = onToggleWinterTheme
                        )
                    }
                }

                // Language Selection (6 Languages: TR, EN, DE, FR, ES, ZH)
                Text(
                    text = strings.languageLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = secondaryInk
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppLanguage.entries.forEach { langOption ->
                        val selected = currentLanguage == langOption
                        Surface(
                            modifier = Modifier.clickable { onSelectLanguage(langOption) },
                            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                            color = if (selected) DressKitStyle.buttonBg() else DressKitStyle.secondarySurface(),
                            border = BorderStroke(
                                1.dp,
                                if (selected) DressKitStyle.buttonBg() else DressKitStyle.borderColor()
                            )
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = langOption.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) DressKitStyle.buttonFg() else primaryInk
                                )
                            }
                        }
                    }
                }

                // Gender Preference Selection (Male / Female / Unisex + Auto-inferred)
                Text(
                    text = localizedText(
                        currentLanguage,
                        "Tercih Edilen Cinsiyet",
                        "Preferred Gender",
                        "Bevorzugter Stil",
                        "Genre préféré",
                        "Género preferido",
                        "偏好风格"
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = secondaryInk
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GenderPreference.entries.forEach { option ->
                        val selected = genderUserSet && currentGender == option
                        Surface(
                            modifier = Modifier.clickable { onSelectGender(option, true) },
                            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                            color = if (selected) DressKitStyle.buttonBg() else DressKitStyle.secondarySurface(),
                            border = BorderStroke(
                                1.dp,
                                if (selected) DressKitStyle.buttonBg() else DressKitStyle.borderColor()
                            )
                        ) {
                            Text(
                                text = option.label(currentLanguage),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) DressKitStyle.buttonFg() else primaryInk,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier.clickable { onSelectGender(inferredGender, false) },
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        color = if (!genderUserSet) DressKitStyle.accentSoft() else DressKitStyle.secondarySurface(),
                        border = BorderStroke(
                            1.dp,
                            if (!genderUserSet) DressKitStyle.accentColor() else DressKitStyle.borderColor()
                        )
                    ) {
                        Text(
                            text = localizedText(
                                currentLanguage,
                                "Otomatik (${inferredGender.label(currentLanguage)})",
                                "Auto (${inferredGender.label(currentLanguage)})",
                                "Auto (${inferredGender.label(currentLanguage)})",
                                "Auto (${inferredGender.label(currentLanguage)})",
                                "Auto (${inferredGender.label(currentLanguage)})",
                                "自动 (${inferredGender.label(currentLanguage)})"
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (!genderUserSet) DressKitStyle.accentColor() else primaryInk,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        )
                    }
                }

                // Generative AI Studio & 3D Try-On Configuration
                val settingsContext = LocalContext.current
                fun maskedKey(value: String): String = when {
                    value.isEmpty() -> ""
                    value.length <= 8 -> "••••"
                    else -> value.take(4) + "••••" + value.takeLast(4)
                }
                var hfTokenInput by remember { mutableStateOf("") }
                var geminiKeyInput by remember { mutableStateOf("") }
                var savedHf by remember { mutableStateOf(maskedKey(AiStudioService.getHfToken(settingsContext))) }
                var savedGemini by remember { mutableStateOf(maskedKey(AiStudioService.getApiKey(settingsContext))) }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = DressKitStyle.secondarySurface(),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.AutoAwesome, null, tint = DressKitStyle.accentColor(), modifier = Modifier.size(16.dp))
                            Text(
                                text = localizedText(
                                    currentLanguage,
                                    "AI Stüdyo & 3D Kabin",
                                    "AI Studio & 3D Try-On",
                                    "KI-Studio & 3D-Anprobe",
                                    "Studio IA & Cabine 3D",
                                    "Estudio IA y 3D",
                                    "AI 影棚与 3D 试衣间"
                                ),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = primaryInk
                            )
                        }
                        Text(
                            text = localizedText(
                                currentLanguage,
                                "Ücretsiz bulut katalog fotoğrafı motoru anahtarsız çalışır. Günlük ücretsiz limiti artırmak için isteğe bağlı ücretsiz Hugging Face tokenı (hf_...) veya Gemini anahtarı ekleyebilirsin.",
                                "Free cloud catalog studio works without any key. For higher daily limits, optionally add a free Hugging Face token (hf_...) or Gemini key.",
                                "Kostenloser Katalog-KI-Dienst ist ohne Schlüssel aktiv. Optionalen Hugging-Face-Token oder Gemini-Key für höheres Limit eintragen.",
                                "Le studio catalogue IA gratuit fonctionne sans clé. Ajoutez un token Hugging Face gratuit ou une clé Gemini pour plus de quota.",
                                "El estudio de catálogo IA gratuito funciona sin clave. Añade un token gratuito de Hugging Face o clave Gemini si quieres mayor límite.",
                                "免费云端商品图生成无需密钥即可使用；如需更高每日额度，可填免费 Hugging Face Token 或 Gemini 密钥。"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryInk
                        )
                        if (savedHf.isNotEmpty() || savedGemini.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("HF" to savedHf, "Gemini" to savedGemini).forEach { (provider, masked) ->
                                if (masked.isNotEmpty()) {
                                    Surface(shape = RoundedCornerShape(50), color = Color(0xFFF4F2EE)) {
                                        Text("✓  $provider · AES-256: $masked", color = Color(0xFF20201E),
                                            style = MaterialTheme.typography.labelMedium,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                                    }
                                }
                            }
                        }
                        StudioKeyField(hfTokenInput, { hfTokenInput = it }, if (savedHf.isEmpty()) "Hugging Face Token (hf_...)" else localizedText(currentLanguage, "Yeni Hugging Face Token", "New Hugging Face Token"))
                        StudioKeyField(geminiKeyInput, { geminiKeyInput = it }, if (savedGemini.isEmpty()) "Gemini API Key (AIza... / AQ....)" else localizedText(currentLanguage, "Yeni Gemini API Key", "New Gemini API Key"))
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(
                            onClick = {
                                SecurityGuards.openExternalUrlSafely(
                                    settingsContext,
                                    "https://huggingface.co/settings/tokens"
                                )
                            }
                        )) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null,
                                tint = DressKitStyle.accentColor(),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = localizedText(
                                    currentLanguage,
                                    "Ücretsiz HF Token Al",
                                    "Get Free HF Token",
                                    "Kostenlosen HF-Token holen",
                                    "Obtenir un token HF gratuit",
                                    "Obtener token HF gratis",
                                    "免费获取 HF 令牌"
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = DressKitStyle.accentColor()
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val cleanHf = hfTokenInput.trim()
                                    val cleanGem = geminiKeyInput.trim()
                                    if (cleanHf.isEmpty() && cleanGem.isEmpty()) {
                                        Toast.makeText(settingsContext, localizedText(currentLanguage, "Kaydetmek için yeni bir anahtar girin", "Enter a key or token to save"), Toast.LENGTH_SHORT).show()
                                        return@OutlinedButton
                                    }
                                    if (cleanHf.isNotEmpty() && !AiStudioService.isValidHfToken(cleanHf)) {
                                        Toast.makeText(
                                            settingsContext,
                                            localizedText(
                                                currentLanguage,
                                                "Geçersiz Hugging Face token biçimi (hf_...)",
                                                "Invalid Hugging Face token format (hf_...)"
                                            ),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        return@OutlinedButton
                                    }
                                    if (cleanGem.isNotEmpty() && !AiStudioService.isValidGeminiApiKey(cleanGem)) {
                                        Toast.makeText(
                                            settingsContext,
                                            localizedText(
                                                currentLanguage,
                                                "Geçersiz Gemini API anahtarı biçimi (AIza... veya AQ....)",
                                                "Invalid Gemini API key format (AIza... or AQ....)"
                                            ),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        return@OutlinedButton
                                    }
                                    if (cleanHf.isNotEmpty()) AiStudioService.setHfToken(settingsContext, cleanHf)
                                    if (cleanGem.isNotEmpty()) AiStudioService.setApiKey(settingsContext, cleanGem)
                                    savedHf = maskedKey(AiStudioService.getHfToken(settingsContext))
                                    savedGemini = maskedKey(AiStudioService.getApiKey(settingsContext))
                                    hfTokenInput = ""
                                    geminiKeyInput = ""
                                    Toast.makeText(
                                        settingsContext,
                                        localizedText(currentLanguage, "AI ayarları kaydedildi", "AI settings saved"),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = DressKitStyle.cardSurface()),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text(strings.save, color = primaryInk, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            }
                            if (savedHf.isNotEmpty() || savedGemini.isNotEmpty()) OutlinedButton(
                                onClick = {
                                    AiStudioService.clearHfToken(settingsContext)
                                    AiStudioService.clearApiKey(settingsContext)
                                    hfTokenInput = ""
                                    geminiKeyInput = ""
                                    savedHf = ""
                                    savedGemini = ""
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                border = BorderStroke(1.dp, DressKitStyle.dangerColor()),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text(localizedText(currentLanguage, "Anahtarları Sil", "Clear Keys"), color = DressKitStyle.dangerColor(), fontSize = 12.sp)
                            }
                        }
                    }
                }

                // Cross-Platform Account & Sign-In Card (1:1 with Web Settings)
                AccountSecurityCard(
                    myProfile = myProfile,
                    allItems = allItems,
                    allOutfits = allOutfits,
                    onProfileUpdated = onProfileUpdated,
                    onAccountChanged = onAccountChanged
                )

                // Full Backup & Restore Card (With Account / Without Account)
                Surface(
                    shape = RoundedCornerShape(DressKitStyle.cardCorner()),
                    color = DressKitStyle.secondarySurface(),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = localizedText(currentLanguage, "Yedekleme & Geri Yükleme", "Backup & Restore"),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = primaryInk
                        )
                        Text(
                            text = localizedText(
                                currentLanguage,
                                "Tüm kıyafetlerin, fotoğrafların, kombinlerin ve ayarlarını tek dosyada yedekle veya geri yükle.",
                                "Back up or restore all your garments, photos, outfits, and settings in one file."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryInk
                        )
                        OutlinedButton(
                            onClick = {
                                pendingExportWithAccount = true
                                val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                                exportBackupLauncher.launch("dolabim-yedek-hesapli-$day.json")
                            },
                            enabled = !backupBusy,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                            border = BorderStroke(1.dp, DressKitStyle.borderColor())
                        ) {
                            Text(
                                localizedText(currentLanguage, "Hesabımla Birlikte Yedekle (Tam)", "Backup with Account (Full)"),
                                color = primaryInk,
                                fontSize = 12.5.sp
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                pendingExportWithAccount = false
                                val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                                exportBackupLauncher.launch("dolabim-yedek-hesapsiz-$day.json")
                            },
                            enabled = !backupBusy,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                            border = BorderStroke(1.dp, DressKitStyle.borderColor())
                        ) {
                            Text(
                                localizedText(currentLanguage, "Hesapsız Yedekle (Dolap & Ayarlar)", "Backup without Account (Closet & Settings)"),
                                color = primaryInk,
                                fontSize = 12.5.sp
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                importBackupLauncher.launch(arrayOf("application/json", "*/*"))
                            },
                            enabled = !backupBusy,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                            border = BorderStroke(1.dp, DressKitStyle.accentColor().copy(alpha = 0.65f))
                        ) {
                            Text(
                                if (backupBusy) localizedText(currentLanguage, "İşleniyor...", "Processing...")
                                else localizedText(currentLanguage, "Yedekten Geri Yükle", "Restore from Backup"),
                                color = DressKitStyle.accentColor(),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }


                // Studio E-Commerce Photo Prompt Button
                OutlinedButton(
                    onClick = onOpenPromptDialog,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                    border = BorderStroke(1.dp, DressKitStyle.accentColor()),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = DressKitStyle.accentColor(),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(strings.studioPromptBtn, color = DressKitStyle.accentColor())
                }

                // Manual In-App Update Check Button (GitHub self-updater flavor only)
                if (showSelfUpdateCheck) {
                    OutlinedButton(
                        onClick = onCheckForUpdate,
                        enabled = !isCheckingUpdate,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            tint = DressKitStyle.accentColor(),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isCheckingUpdate) {
                                localizedText(
                                    currentLanguage,
                                    "Güncellemeler denetleniyor...",
                                    "Checking for updates...",
                                    "Suche nach Updates...",
                                    "Recherche de mises à jour...",
                                    "Buscando actualizaciones...",
                                    "正在检查更新..."
                                )
                            } else {
                                localizedText(
                                    currentLanguage,
                                    "Güncellemeleri Denetle",
                                    "Check for Updates",
                                    "Nach Updates suchen",
                                    "Vérifier les mises à jour",
                                    "Buscar actualizaciones",
                                    "检查更新"
                                )
                            },
                            color = primaryInk
                        )
                    }
                }

                // Release Notes Button
                OutlinedButton(
                    onClick = onOpenReleaseNotesDialog,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.NewReleases,
                        contentDescription = null,
                        tint = primaryInk,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(strings.releaseNotesBtn, color = primaryInk)
                }

                // GitHub Profile Button
                OutlinedButton(
                    onClick = {
                        AnalyticsService.trackFeature("open_github")
                        SecurityGuards.openExternalUrlSafely(
                            settingsContext,
                            "https://github.com/kyhlaer?tab=repositories"
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = null,
                        tint = DressKitStyle.accentColor(),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("GitHub · Kyhlaer", color = primaryInk)
                }

                Surface(shape = RoundedCornerShape(18.dp), color = DressKitStyle.secondarySurface(),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(localizedText(currentLanguage, "Gizlilik & Güvenlik", "Privacy & Security"), color = primaryInk, fontWeight = FontWeight.Bold)
                        Text(
                            localizedText(
                                currentLanguage,
                                "Dolabın ve ayarların cihazında saklanır. Sosyal görsellerde EXIF/GPS verileri otomatik silinir.",
                                "Your wardrobe and settings stay on your device. EXIF/GPS metadata is automatically stripped from social images."
                            ),
                            color = secondaryInk,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { SecurityGuards.openExternalUrlSafely(settingsContext, PRIVACY_WEB_URL) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    localizedText(currentLanguage, "Gizlilik & Kurallar", "Privacy & Rules"),
                                    color = primaryInk,
                                    fontSize = 11.5.sp,
                                    maxLines = 1
                                )
                            }
                            OutlinedButton(
                                onClick = { SecurityGuards.openExternalUrlSafely(settingsContext, DELETE_ACCOUNT_WEB_URL) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    localizedText(currentLanguage, "Hesap Silme", "Account Deletion"),
                                    color = primaryInk,
                                    fontSize = 11.5.sp,
                                    maxLines = 1
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { SecurityGuards.openExternalUrlSafely(settingsContext, CHILD_SAFETY_WEB_URL) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Text(
                                localizedText(currentLanguage, "Çocuk Güvenliği Standartları", "Child Safety Standards"),
                                color = primaryInk,
                                fontSize = 11.5.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().toggleable(analyticsEnabled, role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = onToggleAnalytics)
                    .padding(horizontal = 2.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(localizedText(currentLanguage, "Anonim kullanım istatistikleri", "Anonymous usage analytics", "Anonyme Nutzungsstatistik", "Statistiques anonymes", "Estadísticas anónimas", "匿名使用统计"),
                        modifier = Modifier.weight(1f), fontSize = 11.sp, color = secondaryInk)
                    androidx.compose.material3.Checkbox(checked = analyticsEnabled, onCheckedChange = null, modifier = Modifier.scale(0.8f),
                        colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = DressKitStyle.accentColor(), checkmarkColor = Color.White))
                }

                val installedVersionFooter = remember(settingsContext) {
                    AppUpdateManager.getInstalledVersionName(settingsContext).removePrefix("v")
                }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = localizedText(
                            currentLanguage,
                            "Sürüm v$installedVersionFooter · by Kyhlaer",
                            "Version v$installedVersionFooter · by Kyhlaer",
                            "Version v$installedVersionFooter · by Kyhlaer",
                            "Version v$installedVersionFooter · by Kyhlaer",
                            "Versión v$installedVersionFooter · by Kyhlaer",
                            "版本 v$installedVersionFooter · by Kyhlaer"
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryInk
                    )
                    Text(
                        text = "✨ ${localizedText(currentLanguage, "Bu Sürümdeki Yenilikler", "What's New in This Version", "Neu in dieser Version", "Nouveautés de cette version", "Novedades de esta versión", "本版本新功能")}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = DressKitStyle.accentColor(),
                        modifier = Modifier.clickable { onOpenReleaseNotesDialog() }
                    )
                }

                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DressKitStyle.buttonBg(),
                        contentColor = DressKitStyle.buttonFg()
                    )
                ) {
                    Text(strings.ok)
                }
            }
        }
    }
}

@Composable
private fun StudioKeyField(value: String, change: (String) -> Unit, hint: String) {
    val shape = RoundedCornerShape(12.dp)
    BasicTextField(value, change, singleLine = true, visualTransformation = PasswordVisualTransformation(),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = DressKitStyle.primaryInk()),
        modifier = Modifier.fillMaxWidth().clip(shape).background(DressKitStyle.cardSurface())
            .border(1.dp, DressKitStyle.borderColor(), shape).height(42.dp).padding(horizontal = 13.dp),
        decorationBox = { input ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(hint, color = DressKitStyle.secondaryInk(), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                input()
            }
        })
}

@Composable
private fun StudioPromptDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val strings = appStrings()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DressKitStyle.cardSurface(),
        titleContentColor = primaryInk,
        textContentColor = secondaryInk,
        title = { Text(strings.studioPromptBtn) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = DressKitStyle.secondarySurface(),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    SelectionContainer {
                        Text(
                            text = STUDIO_ECOMMERCE_PROMPT,
                            style = MaterialTheme.typography.bodySmall,
                            color = primaryInk,
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    clipboard.setText(AnnotatedString(STUDIO_ECOMMERCE_PROMPT))
                    Toast.makeText(context, strings.copiedMsg, Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                colors = ButtonDefaults.buttonColors(
                    containerColor = DressKitStyle.buttonBg(),
                    contentColor = DressKitStyle.buttonFg()
                )
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.copyPrompt)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.close, color = primaryInk)
            }
        }
    )
}

private data class ReleaseNoteVersion(
    val version: String,
    val badgeTr: String?,
    val badgeEn: String?,
    val bulletsTr: List<String>,
    val bulletsEn: List<String>
)

private val RELEASE_NOTES_HISTORY = listOf(
    ReleaseNoteVersion(
        version = "v1.43.312",
        badgeTr = "Güncel",
        badgeEn = "Current",
        bulletsTr = AppUpdateManager.DEFAULT_WHATS_NEW_TR,
        bulletsEn = AppUpdateManager.DEFAULT_WHATS_NEW_EN
    ),
    ReleaseNoteVersion(
        version = "v1.43.311",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Yenilenen Sosyal Menüler & Şikayet Ekranı: Sosyal akış, yorumlar ve mesajlardaki 3 nokta menüleri ile şikayet ekranı Web ve mobil arasında birebir aynı, yumuşak ve ferah tasarımla yenilendi.",
            "Daha Hafif İndirme & Yüksek Kararlılık: Android kurulum paketi optimize edilerek yarı boyutuna indirildi, tüm ekranlarda daha akıcı ve kararlı deneyim sağlandı.",
            "Tablet & PC İçin Yeni Kıyafet Detay Ekranı: Geniş ekranlarda kıyafet detayları artık arka planı yarı saydam, tam ortalı ve dengeli iki sütunlu pencerede açılıyor.",
            "Gelişmiş Topluluk Güvenliği & Gizlilik: Otomatik metin/görsel güvenliği, konum (EXIF) temizliği, tek tıkla şikayet ve kalıcı hesap kontrolü iyileştirildi."
        ),
        bulletsEn = listOf(
            "Refreshed Social Menus & Report Screen: The 3-dot menus and report screen across the social feed, comments, and messages have been refreshed with an identical, soft, and spacious design on Web and mobile.",
            "Lighter Download & Higher Stability: The Android installation package has been optimized to half its previous size, delivering a smoother and more reliable experience across all screens.",
            "New Clothing Detail View for Tablets & PC: On wide screens, clothing details now open in a centered, balanced two-column floating window with a soft translucent backdrop.",
            "Enhanced Community Safety & Privacy: Improved automatic text and image safety checks, photo location (EXIF) stripping, one-tap reporting, and permanent account control."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.306",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Tablet Yatay Modda 1:1 Web Masaüstü Deneyimi: Sol menü, marka başlığı, 5 sekme sırası, sekme başına değişen ana aksiyon tuşu ve sayfa hizalamaları Web PC sürümüyle birebir eşitlendi.",
            "Dolabım Ana Ekranında Yatayda 4 Kıyafet: Hem Web hem Android tablet yatay modunda Dolabım ekranı artık yan yana 4 kıyafet kartı sığacak şekilde geniş ızgarayla açılır.",
            "Sol Menü Tuşunda Kış & Kar Birikimi: Web masaüstündeki kar birikintisi, 4 mini yılbaşı süslemesi ve sekme geçişinde kar silkelenmesi animasyonu Android tablet yatay moduna birebir taşındı."
        ),
        bulletsEn = listOf(
            "1:1 Desktop Experience on Landscape Tablets: Left sidebar, brand header, 5-tab navigation order, context-aware primary button, and page widths now match Web PC identically.",
            "4-Column Wardrobe Grid in Tablet Landscape: Both Web and Android display 4 clothing cards per row on the Wardrobe home screen in landscape tablet mode.",
            "Winter Snow & Holiday Ornaments on Sidebar CTA: Curved snow accumulation, 4 miniature holiday ornaments, and tab-switch snow shedding now mirror Web PC on Android landscape tablets."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.305",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Arkadaşlarından Ödünç İste: Karşılıklı takipleştiğin arkadaşlarının profilindeki kıyafetler için doğrudan ödünç isteği gönderebilir, DM üzerinden tek dokunuşla yanıtlayıp iade sürecini takip edebilirsin.",
            "Yenilenen Parça Detay Penceresi: Başkasının profilindeki parça detay penceresinde 'İstek Listeme Ekle' ve 'Kapat' butonları eşit genişlikte ve kesilmeden görünecek şekilde düzenlendi; tablet yatay ve kısa ekranlarda alt çubuk her zaman sabit kalır.",
            "1:1 Mobil & Web Eşitliği: Ödünç isteme kartları, sohbet bildirimleri ve parça detay görünümü Android ve Web/PWA arasında birebir eşitlendi."
        ),
        bulletsEn = listOf(
            "Borrow from Friends: Send borrow requests directly from mutual friends' profile showcases and manage approvals, declines, or returns in a single tap via DM.",
            "Refined Piece Detail Modal: 'Add to Wishlist' and 'Close' buttons now share equal widths with crisp centering and zero text clipping; on landscape tablets and compact screens, the action bar stays pinned while the body scrolls.",
            "1:1 Mobile & Web Parity: Borrow request cards, chat notifications, and piece detail modals now behave identically across Android and Web/PWA."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.304",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Gerçek İndirim & Fiyat Doğruluğu: Slatra ve Void başta olmak üzere tüm mağazalarda aktif sepet fiyatı ve gerçek fiyat düşüşleri birebir doğru okunur; sahte indirim uyarıları tamamen kaldırıldı.",
            "Hatalı Kayıtları Otomatik Onarma: Önceki sürümlerde yanlış fiyat veya sahte indirimle kaydedilen istek listesi ürünleri uygulama açılışında otomatik olarak temizlenir.",
            "1:1 Mobil & Web Eşitliği: Fiyat çekme, varyant/renk eşleştirme ve indirim takibi kuralları Android ve Web/PWA arasında tüm detaylarıyla eşitlendi."
        ),
        bulletsEn = listOf(
            "Accurate Prices & Real Discounts: Stores like Slatra and Void now read the true live checkout price and only trigger sale alerts on real tracked price drops.",
            "Auto-Healing for Stale Records: Any wishlist items previously saved with a false sale badge or stale discount price are hidden immediately and auto-healed on the next price check.",
            "1:1 Mobile & Web Parity: Price extraction, variant/color matching, and discount tracking rules now behave identically across Android and Web/PWA."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.303",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Tablet Yatay Modda 1:1 Masaüstü Arayüzü: Tabletlerde yatay kullanımda sol kenar çubuğu, geniş ızgara ve masaüstü düzeni otomatik olarak devreye girer.",
            "Çok Katmanlı Evrensel Fiyat Çekme & İndirim Takibi: İstek listesindeki ürün bağlantılarından fiyat, indirim ve stok bilgisi tüm mağazalarda daha kararlı şekilde çekilir.",
            "İstek Listesi Geri Tuşu Düzeltmesi: İstek listesi görünümündeyken geri tuşuna basıldığında uygulamadan çıkma yerine Dolabım sekmesine dönüş sağlandı."
        ),
        bulletsEn = listOf(
            "1:1 Desktop UI in Tablet Landscape: Landscape tablets automatically switch to the desktop sidebar and wide-grid layout.",
            "Multi-Layer Universal Price Extraction & Discount Tracking: More reliable price and stock extraction across stores.",
            "Wishlist Back Button Fix: Pressing back in Wishlist returns to My Closet instead of exiting."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.302",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Ana Ekran & Masaüstü Logo Kalınlığı Eşitlendi: Android ana ekran ikonu, Web/PWA ana ekran ikonları ve PC web sol üst kenar çubuğu logosu birebir aynı dengeli orta kalınlıkta ve tam ortalanmış Dolabım askı logosuyla güncellendi."
        ),
        bulletsEn = listOf(
            "Unified Home & Desktop Logo Stroke: Android home screen icon, Web/PWA icons, and PC sidebar logo were updated to the exact same balanced Dolabım hanger icon."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.300",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "DM Tepki Önizlemesi & Sohbet Öne Çıkarma: Bir mesajın beğenildiğinde veya emoji bırakıldığında sohbet en üste taşınır ve Instagram tarzı önizleme gösterilir.",
            "Akıcı Mobil Yorum Kaydırma: Web mobil sürümünde sosyal gönderi yorumlarını kaydırırken yaşanan takılma ve titreme giderildi."
        ),
        bulletsEn = listOf(
            "DM Reaction Previews & Chat Bumping: Chats move to the top with Instagram-style previews when messages are liked or reacted to.",
            "Smooth Mobile Comment Scrolling: Fixed scroll stutter and jitter in mobile web post comments."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.299",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "İlham kataloğu 320 kombinlik canlı koleksiyonla güncellendi; tam boy kombin detay görünümü, dinamik sayaç ve karıştırma eklendi.",
            "Sosyal akış yorumlarına En Yeni / Popüler sıralama ile süreli veya kalıcı yorum sabitleme eklendi.",
            "Direkt mesajlara (DM) emoji tepkileri ve süreli/kalıcı mesaj sabitleme desteği eklendi."
        ),
        bulletsEn = listOf(
            "Updated Inspiration with a live 320-outfit catalog, full-length outfit detail view, dynamic counter, and shuffle.",
            "Added Newest / Popular comment sorting and timed or permanent comment pinning in the social feed.",
            "Added emoji reactions and timed or permanent message pinning to Direct Messages (DM)."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.298",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Sosyal akıştaki yorumları ve yanıtları beğenme, beğeni sayacı ve yorum beğenisi bildirimleri eklendi.",
            "Kullanıcı adıyla giriş ve parola sıfırlama doğrulaması sunucu tarafına taşınarak hesap güvenliği artırıldı."
        ),
        bulletsEn = listOf(
            "Added liking for comments and replies in the social feed, along with like counters and comment-like notifications.",
            "Moved username sign-in and password reset verification to the server side for stronger account security."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.297",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Sosyal akış yorumlarına zincirli yanıtlama (cevapla), katlanabilir yanıt dizileri, gönderi sahibi rozeti, tıklanabilir @bahsetme ve yanıt bildirimleri eklendi.",
            "Android oturum anahtarları donanım destekli şifreli depolamaya taşındı."
        ),
        bulletsEn = listOf(
            "Added threaded comment replies, collapsible reply threads, post author badge, clickable @mentions, and reply notifications to social feed comments.",
            "Migrated Android session keys to hardware-backed encrypted storage."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.296",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Sosyal akışta uzun dikey (9:16) fotoğrafların başlık ve açıklama metinlerinin üzerine taşması sorunu giderildi.",
            "Fotoğraf/video/GIF yükleme doğrulamaları, profil ve yedek veri koruması ile genel uygulama güvenliği güçlendirildi."
        ),
        bulletsEn = listOf(
            "Fixed an issue in the social feed where tall vertical (9:16) photos could overlap post titles and captions.",
            "Strengthened overall app security with enhanced photo/video/GIF upload checks, profile protection, and backup data safeguards."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.295",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Telefonda klavye üstü yorum kutusu düzeltildi: Sosyal gönderilerde klavye açıldığında alt yazma çubuğu ve gönder butonu artık klavyenin altında yarım kalmaz, tamamen görünür konumda kalır.",
            "Tablette sosyal gönderi görünümü iyileştirildi: Sosyal akıştaki fotoğraf ve video kartları artık ekran enine göre dengeli ortalanır ve görseller üstten-alttan yarım kesilmeden tam olarak görünür.",
            "Tablette yorum yazma çubuğu hizalandı: Tablet ekranlarında yorum ekranının altındaki yazma alanı sistem gezinme çubuğunun arkasında kalmadan eksiksiz ve rahatça kullanılabilir."
        ),
        bulletsEn = listOf(
            "Fixed phone comment input visibility with keyboard open: the composer bar and send button now stay completely above the soft keyboard instead of being half-covered.",
            "Improved tablet social feed layout: post cards are cleanly centered with balanced width and full-ratio media so photos and videos are never cropped in half.",
            "Fixed tablet comment composer bottom alignment: the comment input bar clears system gesture bars cleanly on tablet screens."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.294",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Yorum ekranında klavye uyumu: Hem Android uygulamasında hem mobil Web'de yorum yazarken metin alanı ve gönder butonu klavyenin altında kalmadan tam görünür konumda kalır.",
            "Klavye kapandığında temiz geri dönüş: Klavye indirildiğinde veya yorum gönderildiğinde yorum penceresi takılma ve artık boşluk bırakmadan eski düzenine döner.",
            "Çok satırlı yorum ve kolay yanıtlama: Uzun yorumlar birden fazla satıra rahatça genişler; bir yoruma yanıt verirken kime yanıt verdiğinizi gösteren şerit görünür ve yazma alanı otomatik odaklanır."
        ),
        bulletsEn = listOf(
            "Comments keyboard avoidance: on both Android and mobile Web, the comment input and send button stay cleanly above the soft keyboard while keeping the header and comment list scrollable.",
            "Clean layout restoration: dismissing the keyboard or sending a comment smoothly returns the comments sheet to its original layout with zero leftover gap.",
            "Multi-line comments & quick replies: longer comments expand smoothly across multiple lines, and tapping Reply shows a clear reply banner while focusing the composer immediately."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.293",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Masaüstü sol menü butonunda kış teması (Web): Ana aksiyon butonunun üzerinde sıfırdan yavaşça kar birikir ve mini yılbaşı süslemeleri yer alır; sekme değiştirildiğinde kar dökülüp yeniden birikir.",
            "Dengeli ve doğal kar yüksekliği: Hem mobilde hem Web'de alt menü ve buton üzerindeki kar artık daha pürüzsüz, yayvan bir tepe formunda birikir ve en dolu halinde bile süslemeleri kapatmaz.",
            "Masaüstü buton köşe ve süsleme hizalaması: Yuvarlatılmış köşelerdeki kar taşması giderildi ve süslemelerin taban hizası mobil menüyle birebir eşitlendi."
        ),
        bulletsEn = listOf(
            "Desktop sidebar button winter snow (Web): the primary action button now gently accumulates snow from zero with mini holiday ornaments, adapts cleanly when collapsed, and sheds & rebuilds on tab switches.",
            "Balanced natural snow height: snow across both Android and Web settles into a smoother, gentler dome with a natural height cap so ornaments always stay clearly visible.",
            "Desktop button corner & ornament alignment: fixed rounded-corner snow tapering and matched ornament baseline alignment with the mobile dock."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.292",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Daha akıcı yatay sekme geçişi: Sekmeler arasında sağa ve sola kaydırma hissi çok daha doğal, hafif ve pürüzsüz hale getirildi; dikey kaydırma ve filtre şeridi korumaları aynen korundu.",
            "Masaüstü sol menüde sekmeye özel hızlı eylemler (Web): Kombin İlhamı sekmesinde parıltı ikonuyla Stil Keşfi, Kombinler sekmesinde ise doğrudan Kombin Oluştur tek tıkla açılır.",
            "Kademeli biriken tam opak kış teması: Alt kar örtüsü sıfırdan yumuşakça yükselip birikir; mini yılbaşı süslemeleri, üst ışıklar ve tablet/masaüstü düzeni tüm ekranlarda birebir dengelendi."
        ),
        bulletsEn = listOf(
            "Smoother horizontal tab swiping: switching tabs with a natural thumb swipe now feels effortless and fluid while keeping accidental vertical and filter-strip protections intact.",
            "Context-aware desktop sidebar actions (Web): Inspiration shows Style Discovery with a sparkle icon to open the swipe deck directly, and Outfits launches Create Outfit in one click.",
            "Gradual, fully opaque winter snow & layout polish: bottom snow builds smoothly from zero across mobile and desktop with aligned holiday ornaments, twinkling lights, and refined tablet spacing."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.291",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "El ile Arka Plan Düzenleme Fırçası: Arka planı kaldırdıktan sonra Arka Planı Düzenle tuşuyla fazlalıkları sil, yanlışlıkla silinen yerleri orijinal fotoğraftan geri getir, yakınlaştır ve geri/ileri al.",
            "Kırpma ekranı alt buton düzeltmesi: Ürün fotoğrafı kırparken alttaki Kırpmadan Kullan ve Kırp & Ekle butonları her telefon boyutunda kesilmeden eksiksiz görünür.",
            "Daha sade fotoğraf büyütme & kış ışıkları dengesi: Sosyal ve profil fotoğrafı büyütme ekranından alt zoom tuşları kaldırıldı; yılbaşı ışıkları ile Dolabım başlığı arası nefes boşluğu eklendi."
        ),
        bulletsEn = listOf(
            "Manual Background Brush Editor: after removing background, use Edit Background to erase leftover spots, restore from the original photo, zoom in, and undo/redo.",
            "Cropper bottom button fix: Use Full and Crop & Add buttons now stay completely visible with comfortable bottom breathing room across all screen sizes and nav modes.",
            "Cleaner photo lightbox & winter spacing: removed bottom zoom buttons while keeping pinch/double-tap zoom, and added subtle breathing room below top winter lights."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.290",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Gönderi kaydetme ve Kaydedilenler sekmesi: Sosyal akıştaki gönderileri Paylaş tuşunun yanındaki yer imi ikonuyla kaydet ve Takip sekmesinin yanındaki Kaydedilenler kategorisinden kolayca ulaş.",
            "Serbest yakınlaştırma (1x–8x) & yüksek çözünürlüklü fotoğraflar: Sosyal gönderi ve profil fotoğrafları çok daha net yüklenir; büyütme ekranında çift dokunuş, iki parmakla zoom ve sürükleyerek detaylı inceleyebilirsin.",
            "Pürüzsüz dikey kaydırma & yanlışlıkla sekme kayma koruması: Sosyal fotoğraf üstünden akıcı aşağı/yukarı kaydırma ve yalnızca kasıtlı yatay harekette sayfa geçişi."
        ),
        bulletsEn = listOf(
            "Save posts & Saved category: bookmark any social post right next to the Share button and revisit your saved looks in the new Saved tab next to Following.",
            "1x–8x free zoom & high-resolution photos: sharper social posts and profile photos with pinch-to-zoom, double-tap, smooth pan, and desktop wheel zoom.",
            "Fluid vertical photo scrolling & accidental swipe protection: scroll smoothly from anywhere on post photos while tabs only switch on deliberate horizontal swipes."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.289",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Kombin önerilerinden hariç tutma: ekleme, düzenleme ve detay ekranlarında dilediğin parçayı günlük kombin önerilerinin dışında bırakabilirsin.",
            "İstek Listesi fiyat takibi yenilendi: arka planda 3 saatte bir, açıkken 45 dakikada bir otomatik kontrol ve indirim bitişi / fiyat artışı algılama.",
            "Gönderiyi gösteren yeni yorum paneli ve tüm yatay listelerde daha akıcı, dengelenmiş kaydırma deneyimi."
        ),
        bulletsEn = listOf(
            "Exclude items from outfit recommendations: toggle any piece on add, edit, or detail screens to keep it out of daily outfit picks.",
            "Upgraded Wishlist price tracking: automatic checks every 3 hours in background and 45 minutes while open, with accurate price-increase & ended-discount updates.",
            "New comment panel that keeps the post visible above comments, plus smoother, balanced horizontal scrolling across lists."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.288",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Google ve Facebook ile tek dokunuşla giriş: hesap oluşturma ve giriş ekranlarına Google ve Facebook seçenekleri eklendi; her giriş 6 haneli e-posta doğrulama koduyla korunur.",
            "Profilde Mesaj Gönder butonu: başka kullanıcıların profilinde Takip Et butonunun yanındaki Mesaj Gönder tuşuyla tek dokunuşta sohbete geçebilirsin.",
            "Android ve Web 1:1 görünüm ve oturum eşitliği: buton stilleri, tema renkleri ve net hata bildirimleri tüm platformlarda birebir eşitlendi."
        ),
        bulletsEn = listOf(
            "One-tap sign-in with Google & Facebook: added Google and Facebook options to sign-up and sign-in screens, backed by the mandatory 6-digit email verification code.",
            "Direct Message button on profiles: jump straight into a chat from another user's profile with the new Message button next to Follow.",
            "1:1 Android & Web visual and auth parity: matched button styling, theme colors, and clear error feedback across all platforms."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.287",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "6 haneli e-posta doğrulama kodu güvenliği: yeni hesap oluşturma, mevcut hesaba e-posta/şifre ekleme ve her girişte tek kullanımlık kod koruması.",
            "Canlı 60 saniyelik yeniden gönderim sayacı, kalan deneme uyarısı ve Gmail'e geçip dönünce doğrulama ekranını koruyan akış.",
            "İstek Listesi kartındaki Mağazada Aç ve Fiyat Kontrol butonları dar mobil ekranlarda tek satırda tam okunacak şekilde yenilendi.",
            "Hesabına E-posta & Şifre Ekle penceresindeki Kaydet butonu kırpılma olmadan temiz görünür."
        ),
        bulletsEn = listOf(
            "6-digit email verification code security: one-time code protection for new sign-ups, adding email/password, and every sign-in.",
            "Live 60-second resend countdown, remaining attempts hint, and background protection when switching to your mail app.",
            "Refined Open Store and Check Price buttons on Wishlist cards so full labels stay crisp on narrow mobile screens.",
            "Cleaner Save button layout in the Add Email & Password dialog with zero text clipping."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.286",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Trendyol ve popüler mağaza linklerinden çok daha hızlı ve güvenilir fiyat, ürün adı, marka ve kategori/renk çekimi.",
            "Paylaşılan kısa ürün linkleri (ty.gl, app.hb.biz) ve paylaşım metni içindeki bağlantılar otomatik ayıklanıp çözülür.",
            "Bot korumalı mağazalarda bile akıllı kısmi doldurma ile ürün linki, adı, markası ve tahmini rengi kaybolmadan forma eklenir.",
            "Ürün linkinden otomatik güvenli ürün fotoğrafı alma desteği ve geliştirilmiş istek listesi fiyat takibi."
        ),
        bulletsEn = listOf(
            "Faster and more reliable price, title, brand, and category/color extraction from Trendyol and major storefront links.",
            "Automatic extraction and resolution for shared short links (ty.gl, app.hb.biz) and links embedded in share messages.",
            "Smart partial auto-fill on bot-protected stores so product link, title, brand, and color hints are preserved even when price is hidden.",
            "Automatic safe product image fetching from links alongside improved wishlist price tracking."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.285",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Tüm cihazlardan hesap girişi ve şifre sıfırlama: kullanıcı adı veya e-posta ve şifreyle PC, Web ve Android'den aynı hesabına giriş yap.",
            "Mevcut kullanıcılar profillerini, gönderilerini ve mesajlarını kaybetmeden hesaplarına e-posta ve şifre ekleyebilir.",
            "Profil açılma dayanıklılığı artırıldı; beğeni, yorum ve mesaj bildirimleri doğrudan ilgili içeriğe yönlendirir.",
            "Masaüstü ve mobil kış ışık uyumu: üst yılbaşı ışıkları geniş PC ekranlarında tam uygulama sütununa hizalandı."
        ),
        bulletsEn = listOf(
            "Cross-device sign-in & password reset: access the same account across PC, Web, and Android using username or email and password.",
            "Existing users can add an email and password to protect their account without losing posts, followers, or messages.",
            "Improved profile loading resilience and direct notification routing to the exact post, comment, or chat.",
            "Desktop & mobile winter lights alignment: top holiday lights stay cleanly aligned to the app column on wide screens."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.284",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "112 kombinlik yenilenen Kombin İlhamı kataloğu: 6 tarz, tüm mevsim seçenekleri ve ten uyumu rozetleri.",
            "Kombinler sekmesinin en üstünde açılıp kapanabilen Moduna Göre Kombin ve tam parça değiştirme deneyimi.",
            "Kış & Yılbaşı Teması: alt menüde fizikli kar birikimi, sekme geçişinde dökülen kar, şapkalı başlıklar ve mini yılbaşı süsleri."
        ),
        bulletsEn = listOf(
            "Refreshed 112-look Inspiration Catalog across 6 styles, all seasons, and live skin-tone match badges.",
            "Collapsible Outfit by Mood selector at the top of Outfits with one-tap generation and full piece swapping.",
            "Winter & New Year Theme: dock-top physics snow accumulation, tab-switch snow shake, festive title hats, and mini ornaments."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.281",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf("Arka plan bildirimleri iyileştirildi.", "AI Stüdyo kart hizalaması güncellendi; Yüz & Ten Rengi Analizi kartı artık katlanabiliyor."),
        bulletsEn = listOf("Improved background notifications.", "Updated AI Studio card alignment and made the Face & Skin Tone Analysis card collapsible.")
    ),
    ReleaseNoteVersion(
        version = "v1.43.280",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Sosyal oturum yenilenirken hesap kimliği korunur. Gönderi, takip ve sohbet listeleri yüklenemediğinde hata bilgisi gösterilir.",
            "AI anahtarları kartı ve ayar kısayolları güncellendi. Konum adları Türkçe yazımlarıyla gösterilir.",
            "Web’de saatlik hava durumu, kombin oluşturma ve bavul pencereleri ile fiyat kontrol düğmesi güncellendi."
        ),
        bulletsEn = listOf(
            "Refreshing a social session preserves the account. Posts, follows and chats show an error when their lists cannot load.",
            "Updated the AI key card and settings shortcuts. Turkish place names retain their local spelling.",
            "Updated the hourly forecast, outfit builder, suitcase planner and price check button on the web."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.279",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Android profil düzenleme alanları yuvarlatıldı. Kullanıcı adı kontrolü ayrı bir düğmeye taşındı ve kombin başlıklarındaki ilk harf kesilmesi giderildi.",
            "Sohbette kamera açılışı ve fotoğraf mesajlarının görünümü iyileştirildi. Sesli mesaj kaydetme ve oynatma eklendi.",
            "Gönderiye kimlerin beğeni bıraktığını görmek için beğeni düğmesine basılı tutabilirsin. Fotoğraf düzenleyicide kırpma ve 90° döndürme kullanılabilir.",
            "Web’de ürün bağlantısından fiyat çekme iyileştirildi ve çeşitli arayüz sorunları düzeltildi."
        ),
        bulletsEn = listOf(
            "Android profile fields have rounded corners and a separate username check button. Outfit titles now display their first letter in full.",
            "Improved camera launch and photo messages in chat. Added recording and playback for voice messages.",
            "Press and hold the like button to see who liked a post. The photo editor supports cropping and 90° rotation.",
            "Improved price lookup from product links and fixed several Web interface issues."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.278",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Web Linkten Otomatik Fiyat Çekme Onarıldı: Web istek listesi fiyat çekme motoru Android ile 1:1 JSON-LD / meta / gömülü JSON ayrıştırıcısı ve güvenilir CORS okuyucu ile yenilendi; kargo/taksit satırlarını atlayarak gerçek ürün fiyatını çeker.",
            "İstek Listesi Fiyat Kontrol Butonu & Detay 1:1 Eşitleme: Web'de taşan ikinci tuş kaldırılarak tam genişlikte 'Fiyat Düşüşlerini Şimdi Kontrol Et' butonu eklendi; tek fotoğrafta gereksiz 'Fotoğrafı Düzenle' tuşu ve ok butonları kaldırıldı.",
            "Çoklu Fotoğraf 2 Satırlı Düzen & Canlı Kırmızı Silme: Web çoklu fotoğraf aksiyonları Android ile birebir 2 satırlı (üstte Fotoğrafı Düzenle, altta Kapak Yap + Fotoğrafı Sil) düzene geçirildi; Android'deki Fotoğrafı Sil tuşu canlı kırmızıya güncellendi ve Web detay üst simgeleri büyütüldü."
        ),
        bulletsEn = listOf(
            "Web Automatic Price Fetching Fixed: Upgraded Web wishlist price tracker with 1:1 Android JSON-LD/meta/embedded-JSON parsing and reliable CORS fetching that ignores shipping/installment lines.",
            "1:1 Wishlist Check Bar & Single-Photo Detail Parity: Replaced the overflowing dual button with a clean full-width 'Check Price Drops Now' button; hid 'Edit Photo' for single-photo items and removed left/right overlay arrows on Web.",
            "2-Row Multi-Photo Actions & Vivid Red Delete: Matched Android's 2-row Edit Photo / Set Cover + Delete Photo layout on Web, updated Android's Delete Photo button to vivid red, and enlarged Web detail header action icons."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.277",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "3D Sanal Kabin Arka Planı Koru Seçeneği: 3D Sanal Kabin üst çubuğuna Arka Planı Kaldır / Arka Planı Koru geçişi eklendi; kıyafetleri istersen orijinal arka planıyla da deneyebilirsin.",
            "Sohbet Arayüzü 1:1 Eşitleme: Sohbet ⋮ menüsü genişletilip Web ile birebir hizalandı; mesaj yazma alanı yuvarlatılmış çerçeveli modern kutuya geçirildi.",
            "Yedekleme Kartı & Profil Vitrini Düzeltmesi: Ayarlar'daki Yedekleme & Geri Yükleme kartının daire şeklinde kesilmesi giderildi, alt sürüm etiketi dinamik hale getirildi ve boş vitrinler için 'Henüz vitrinde parça sergilenmiyor.' uyarısı eklendi.",
            "Web Kıyafet Detayı & İndirim Takibi Eşitlemesi: Web sürümünde kıyafet detay ekranı tam kare ve kaydırılabilir hale getirildi; Linkten Fiyat Çek, Fiyat Kontrol ve İndirim Hatırlatıcı eklendi."
        ),
        bulletsEn = listOf(
            "3D Virtual Fitting Keep-Background Toggle: Added Remove BG / Keep BG switch to the 3D Virtual Fitting toolbar so garments can be previewed with or without background removal.",
            "1:1 Chat UI Parity: Widened the chat ⋮ menu with balanced spacing and updated the message composer to a rounded bordered container matching Web.",
            "Backup Card & Profile Showcase Fixes: Fixed the circular clipping on the Settings Backup & Restore card, made the footer version dynamic, and added the empty showcase notice on user profiles.",
            "Web Item Detail & Price Tracker Parity: Fixed half-clipped Web garment detail modals and brought Fetch Price from Link & Discount Reminders to Web."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.276",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Android Kararlılık & Sohbet Yükleme Düzeltmesi: Sohbet servisindeki HTTP PATCH uyumluluğu ve arka plan hata korumaları giderilerek uygulamanın çökmesi/yanıt vermemesi ve mesaj gönderdikten sonra sohbetin açılmaması sorunu tamamen çözüldü.",
            "Tam Yedekleme & Geri Yükleme (Hesaplı / Hesapsız): Ayarlara tüm kıyafetlerin, fotoğrafların, kombinlerin ve uygulama ayarlarını hesabınla birlikte veya hesapsız olarak tek dosyada yedekleme ve geri yükleme özelliği hem Android hem Web'e eklendi.",
            "Hareketler & Bildirim Temizliği: Gelen mesaj bildirimleri Hareketler & Takip İstekleri listesinden ve kalp sayacından ayrıldı; Android kalp/sohbet sayaç rozetleri tam dairesel hizalandı.",
            "1:1 Android ↔ Web Arayüz Eşitlemesi: Sohbet ⋮ menüsü Android ve Web'de birebir eşitlendi; Web'de profil anahtarları, yüz analiz yıldızlı simgesi, sohbet üst başlık adı, mesaj düzenle/sil butonları, kamera simgesi ve Dolap Özeti önizleme yazı tipleri APK ile 1:1 eşlendi."
        ),
        bulletsEn = listOf(
            "Android Stability & Chat Loading Fix: Resolved HTTP PATCH transport and coroutine error handling in DirectMessageService to eliminate app crashes and chat reload failures after sending messages.",
            "Full Backup & Restore (With / Without Account): Added Settings backup and restore for all garments, photos, outfits, and app settings — optionally including or excluding account credentials — on both Android and Web.",
            "Clean Activity Feed & Crisp Badges: Separated incoming DM alerts from Activity & Follow Requests and aligned circular notification badges cleanly on Android.",
            "1:1 Android ↔ Web Visual Parity: Matched chat ⋮ menu, profile toggle switch styling, FaceRetouchingNatural icon, full chat partner title width, clean bubble edit/delete buttons, camera icon, and Wardrobe Summary typography identically across platforms."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.275",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Instagram Tarzı Direkt Mesajlaşma (Sohbet): Sosyal başlıkta Ayarlar kaldırılıp Profil sağa kaydırıldı, eski profil yerine okunmamış sayaçlı Sohbet getirildi; takip ettiklerinle Mesajlar ve takip etmediklerin için onaylanana kadar tek mesajlık Mesaj İstekleri ayrıldı.",
            "Zengin Medya & Canlı Durumlar: 1x/1.5x/2x hızda sesli mesaj, fotoğraf/video çekme ve yükleme, GIF gönderme, balona dokununca HH:mm saati, 15 dk düzenleme (değiştirildi), yumuşak silme (Bu mesaj silindi), sohbeti sessize alma ve canlı çevrimiçi/yazıyor/ses kaydediyor/Görüldü/İletildi göstergeleri eklendi.",
            "Her Gönderiden Özel Yanıt & Kullanıcı Adı Kapısı: Gönderi üzerindeki ⋮ menüsünden Özel Sohbetten Yanıtla (metin + fotoğraf) ve Sohbette Gönder açılır; akış/yorumlarda basılı tutarak, profilde tek dokunuşla profil fotoğrafı büyür ve sosyal işlemler için kullanıcı adı kapısı çalışır.",
            "12 Sezon CIE L*a*b* Ten & Kontrast Analizi: Alın/yanak ten örnekleriyle 12 mevsim renk paleti, Kaçınılacak Tonlar ve açılır Tüm 12 Sezon seçicisi Android ve Web'e eklendi."
        ),
        bulletsEn = listOf(
            "Instagram-Style Direct Messaging (Chat): Replaced Settings with Profile and added unread-badged Chat to the Social header; separates Messages with people you follow and 1-message Message Requests from non-followers until accepted.",
            "Rich Media & Live Presence: Voice notes with 1x/1.5x/2x speed playback, camera/gallery photo & video, GIFs, tap-to-reveal HH:mm timestamps, 15m edits, soft delete tombstones, conversation mute, and live online/typing/recording/seen indicators.",
            "Universal Post Chat Actions, Avatar Zoom & Username Gate: Reply privately (text + photo) or forward any post via the ⋮ menu, pinch-free fullscreen avatar zoom on long-press/tap, claimed @username gate on social actions, and 1:1 Web profile parity.",
            "12-Season CIE L*a*b* Skin & Contrast Analysis: Accurately separates Cool, Neutral, Olive, and Warm undertones across 12 seasons with Shades to Avoid and a collapsible All 12 Seasons selector."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.274",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Dolap Özeti 1:1 Birebir Görünüm: Paylaşılan profillerdeki Dolap Özeti kartı, istatistik kutucukları, Gardırop Renk Paleti çubuğu kenarlığı ve alt kategori etiketleri Android ve Web'de birebir eşlendi.",
            "Profil Başlıkları & Navigasyon Eşitliği: İncelenen profillerdeki üst başlık her iki platformda 'Kullanıcı Profili' olarak sabitlendi; Web profil ve keşfet pencerelerine geri ve üst paylaş butonları eklenip alttaki kapat çubukları kaldırıldı.",
            "Canlı Kırmızı Engelle & Net Biyografi: Takip/Paylaş/Engelle buton yükseklikleri ve köşeleri Android ile Web'de hizalandı; Engelle tuşu canlı kırmızıya güncellendi, biyografi metinleri keskinleştirildi.",
            "Eşit Tarz Etiketleri & Renk Noktası Kontrastı: Web profildeki tarz etiketleri Android ile aynı yumuşak vurgu kapsüllerine dönüştürüldü ve açık/koyu temalarda renk noktalarına belirgin halka çerçevesi eklendi."
        ),
        bulletsEn = listOf(
            "1:1 Wardrobe Summary Parity: Matched stat tiles, Wardrobe Color Palette bar borders, color pills, and subcategory chips identically across Android and Web/PWA shared profiles.",
            "Unified Profile Headers & Navigation: Standardized profile view header to 'User Profile' with top-left back navigation and top-right Share action, removing redundant bottom close bars on Web.",
            "Vivid Red Block Action & Crisp Bios: Aligned Follow, Share, and Block button heights and corners 1:1 across platforms, brightened the Block button in both light and dark modes, and sharpened profile bio typography.",
            "Matching Style Vibe Pills & Swatch Contrast: Styled Web profile vibe tags with the same soft accent capsules as Android and added high-contrast swatch rings for light and dark themes."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.273",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Mobil & Web Birebir Tasarım Eşitlemesi: Sosyal akıştaki gönderi aksiyonları şeffaf ikonlu temiz görünüme kavuşturuldu; + Paylaş tuşu sağ alt köşeye sabitlenip Keşfet & Ara üst başlığa alındı.",
            "2 Sekmeli Profil & Gelişmiş Kullanıcı Vitrinleri: Profil penceresi sadeleşti (Profilim · Düzenle), takipçi/takip kutucukları, engel/paylaş düğmeleri ve 2 sütunlu vitrin kartları Android ve Web'de birebir hizalandı.",
            "Gardırop Renk Paleti & 20 Stil Etiketi: Profil istatistiklerine Gardırop Renk Paleti spektrum çubuğu eklendi, stil etiketi seçenekleri 20'ye çıkarıldı ve aç/kapa anahtarları yenilendi.",
            "Akıllı Klavye Odak Düzeni: Metin kutularına yazarken ekranın yukarı taşması hem Android hem Web/PWA'da giderildi."
        ),
        bulletsEn = listOf(
            "1:1 Mobile & Web Parity: Clean transparent post action buttons in the Social stream, floating + Share pill FAB at bottom-right, and dedicated Discover button in the top bar.",
            "Streamlined 2-Tab Profile & Unified Showcase: Clean My Profile | Edit tabs, balanced two-row Follow/Share/Block actions, 2-column theme-adaptive showcase grid, and filter pills across Android and Web.",
            "Wardrobe Color Palette & 20 Style Tags: Added toggleable Wardrobe Color Palette spectrum bar to shared profiles, expanded style vibes to 20 presets (max 4), and unified pill switches.",
            "Smarter Keyboard Avoidance: Focused text inputs stay comfortably visible inside sheets and editors across Android and mobile browsers."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.272",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Kullanıcı Adı & Türkçe Karakter Desteği: @kyhlaer ve Türkçe harfler (ç, ğ, ı, İ, ö, ş, ü) artık otomatik dönüştürülüp sorunsuz şekilde profil ve paylaşım linklerinde kullanılabiliyor.",
            "Sorunsuz Kombin & Kıyafet Paylaşımı: Önerilen, kayıtlı ve düzenlenen tüm kombinlerde paylaşım bağlantısı tek dokunuşla açılır; kıyafet ve kombin paylaşım butonları her temaya uyumlu daha şık daire tasarımına kavuştu.",
            "Dengeli Sosyal Başlık & Tam Ekran Profil Düzenleme: Sosyal sekmesindeki tüm üst aksiyon tuşları eşit hizalandı; Profil penceresi tam ekran yapılıp 3 sekme (Profilim, Düzenle, Keşfet & Ara) tek sıraya alındı ve Kaydet & Yayınla alt çubuğa sabitlendi.",
            "Kalıcı Kombin İlhamı Cinsiyet Seçimi: Kombin İlhamı ve Stil Keşfi ekranında en son seçtiğin Erkek veya Kadın tercihi artık kaydedilir ve yeniden açılışta korunur."
        ),
        bulletsEn = listOf(
            "Username & Turkish Character Normalization: Handles like @kyhlaer and Turkish characters (ç, ğ, ı, İ, ö, ş, ü) normalize automatically across profiles and links.",
            "Fixed Outfit Sharing & Sleek Share Controls: Instant outfit link creation across suggested, saved, and builder screens plus dark/light-adaptive circular share buttons.",
            "Aligned Social Header & Fullscreen Profile Editor: Evenly spaced 36dp Social top actions, single-row 3-tab selector (Profile, Edit, Discover), and a sticky bottom Save & Publish action.",
            "Persistent Inspiration Gender Choice: Your last clicked Men or Women selection in Inspiration and Style Discovery now persists across sessions."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.271",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Orta Sekme · Sosyal Akış: Alt menünün tam ortasına eklenen yenilenmiş Sosyal simgesinden kombinlerini, look paylaşımlarını, çoklu fotoğraf ve videolarını paylaşabilir; yorumlara kamera/galeri fotoğrafı, GIF çıkartması ve 15 dakika içinde düzenleme ekleyebilirsin.",
            "Kombin Linki Paylaşımı & Tek Tıkla Kaydetme: Önerilen, kayıtlı ve detay kombinlerini link olarak paylaşabilir, hem mobilden hem webden açıp beğeni bırakabilir veya tüm parçalarıyla dolabına aktarabilirsin.",
            "Engelleme, Temiz Üst Bar & Sadece Sosyal'de Profil: Kullanıcıları engelleyip engelleri profil ayarlarından yönetebilirsin. Üst bardaki Profil ve Kalp tuşları artık yalnızca Sosyal sekmesinde görünür; Ayarlar sadeleştirilip en alta GitHub bağlantısı eklendi.",
            "Şu Andan İtibaren Akan 24 Saatlik Hava Durumu: Bugünkü saatlik hava tahmini artık günün başından değil tam bulunduğun saatten başlayarak ertesi güne uzanan 24 saati gösterir.",
            "Gizli Hesap & Takip İstekleri Bildirimi: Gizli hesapların gönderileri yalnızca onaylı takipçilere açılır; takip istekleri cihaza bildirim düşürür."
        ),
        bulletsEn = listOf(
            "Centered Social Feed Tab & Unified Icon: Share outfits, looks, multi-photos, and short videos with camera/gallery photo & animated GIF comments, 15-minute caption editing, and deletion.",
            "Outfit Link Sharing & One-Click Closet Import: Share recommended, saved, or builder outfits as deep-links playable across Android and Web with full piece saving.",
            "User Blocking, Cleaner Headers & GitHub Shortcut: Block/unblock users and filter them cleanly everywhere, keep Profile & Activity Heart actions inside Social only, streamline Settings, and open Kyhlaer's GitHub right from Settings.",
            "Rolling 24-Hour Weather Forecast: Hourly weather on Today now begins right from the current hour and rolls smoothly into tomorrow.",
            "Private Follower Isolation & Notifications: Private-account posts stay restricted to accepted followers with instant follow-request device notifications."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.270",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "24 Saatlik Saat Saat Hava Durumu: Kombinler sekmesindeki hava durumu kartına dokunarak o günün saat saat sıcaklık, hissedilen, yağış ve rüzgar tahminini inceleyebilirsin.",
            "Kıyafet Linki Paylaşımı & Tek Tıkla İçe Aktarma: Dolabındaki herhangi bir kıyafeti arkadaşlarınla link olarak paylaşabilir, hem uygulamada hem webde açıp istek listene veya dolabına ekleyebilirsin.",
            "Herkese Açık / Gizli Profil & Takip Sistemi: Kullanıcı adı, görünen ad, biyografi ve profil fotoğrafı seç; istediğin istatistikleri, favorilerini, istek listeni veya özel seçtiğin parçaları sergile, arkadaşlarını arayıp takip et.",
            "Hızlı Kullanıcı Adı Oluşturucu & Ayarlar Profili: Link paylaşırken kullanıcı adın yoksa alttaki hızlı kutucukla anında oluştur; Ayarlar ve üst bardan profiline tek dokunuşla eriş."
        ),
        bulletsEn = listOf(
            "24-Hour Hourly Weather Forecast: Tap the weather card in Outfits to inspect hour-by-hour temperature, feels-like, rain probability, and wind.",
            "Garment Link Sharing & One-Tap Save: Share any wardrobe piece via link — openable on Android or Web with sharer identity, likes, and instant Wishlist/Closet import.",
            "Public / Private Profiles & Follow System: Set a username, display name, bio, and avatar; control which stats and showcase pieces (favorites, wishlist, selected, or custom uploads) are shared, search users, and follow friends.",
            "Quick Username Prompt & Profile Hub: Create your username inline when sharing links, and manage your public wardrobe profile from Settings or the top header icon."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.263",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Dolabım Sürükle-Bırak Ekran Kaydırma: Kıyafetleri basılı tutup ekranın üst veya alt kenarına doğru sürüklediğinde sayfa artık akıcı şekilde yukarı ve aşağı kayar; tüm dolabın içinde istediğin sıraya kolayca taşıyabilirsin."
        ),
        bulletsEn = listOf(
            "Wardrobe Drag Edge Auto-Scroll: Long-pressing and dragging a garment near the top or bottom edge now smoothly auto-scrolls your closet so you can reorder items across the full list."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.262",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Katalog AI Hata Mesajları Düzeltildi: Hugging Face ZeroGPU sunucu yoğunluğu veya günlük kota hatalarında yanlış çıkan 'İnternet bağlantını kontrol et' uyarısı düzeltildi.",
            "Kıyafet Düzenleme & Tek Fotoğraf Kırpma: 'Kıyafeti Düzenle -> Açı Ekle' akışında yeni ürün oluşturma hatası giderildi; ekleme ve detay ekranından fotoğrafları tek tek kırpma ('Fotoğrafı Düzenle') eklendi.",
            "Dolabım Sürükle-Bırak Sıralama & Rastgele İlham: Kıyafetleri basılı tutarak sıralama ve her açılışta yenilenen rastgele Kombin İlhamı sırası eklendi.",
            "Yumuşak Sekme Geçişi, Kalıcı Konum & Klavye Uyumu: Kayar alt menü hapı ve yumuşak geçişler, seçilen hava durumu konumunun hatırlanması ve Not alanında klavye açılınca ekranın yukarı kayması sağlandı."
        ),
        bulletsEn = listOf(
            "Catalog AI Error Clarity: Fixed false 'Check internet connection' warnings when Hugging Face ZeroGPU spaces report busy or daily quota errors.",
            "Angle Append & Per-Photo Crop: Fixed 'Edit Item -> Add Angle' creating a duplicate item and added single-photo re-cropping from both Edit and Detail views.",
            "Drag-and-Drop Wardrobe Reordering & Fresh Lookbook: Long-press drag reordering in Wardrobe and per-visit randomized Kombin İlhamı order.",
            "Smooth Dock Pill, Persistent Location & Keyboard Avoidance: Added sliding bottom-dock pill & transitions, persisted weather location across restarts, and smooth keyboard scrolling on Notes."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.261",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Arka Planı Kaldır & Katalog Ayrımı: Daha önce katalog fotoğrafına dönüştürülmüş parçalarda dahi 'Arka Planı Kaldır' tıklandığında katalog görüntüsü yerine saf arka planı kaldırılmış (bgrm_) kesime geçilir/yeniden üretilir; katalog görseli ayrı yuvada saklanır.",
            "Katalog Fotoğrafı Kullan Geçişi: Katalog fotoğrafı üretildikten sonra 'Katalog Fotoğrafı Oluştur' butonu 'Katalog Fotoğrafı Kullan' durumuna dönüşür; üç görünüm arasında AI kotası harcamadan anında geçiş yapılır.",
            "Fotoğraf Ekle & Açı Ekle Eşit Boyut: Kıyafet ekleme/düzenleme ve detay ekranlarındaki kamera ve galeri butonları birebir aynı yükseklik (48dp) ve eşit genişliğe getirildi."
        ),
        bulletsEn = listOf(
            "Separate Remove BG & Catalog Photos: Clicking 'Remove BG' even on legacy catalog-converted garments switches/regenerates a pure offline background-removed cutout (bgrm_) while keeping catalog renders in a separate slot (catalog_).",
            "'Use Catalog Photo' Toggle: Once created, the catalog button updates to 'Use Catalog Photo' so you can toggle between Remove BG, Original, and Catalog views instantaneously without re-running AI.",
            "Matched 'Add Photo' & 'Add Angle' Buttons: Equalized height (48dp), width, and single-line alignment on photo/angle action buttons."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.26",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Evrensel Görsel Format & Yüksek Çözünürlük Desteği: ImageStorage Android ImageDecoder (API 28+) ve tek geçişli güvenli önbellek yedeğine taşındı; HEIC, HEIF, AVIF, WebP, GIF, BMP, DNG/RAW ve çok yüksek megapikselli fotoğraflar tüm cihazlarda sorunsuz açılır.",
            "Hafif Akıllı Delta Yama (DPATCH1): v1.43.25 kullanıcıları tam APK yerine yalnızca değişen küçük ikili delta yamasını indirerek güncellenebilir."
        ),
        bulletsEn = listOf(
            "Universal Image Format & High-Res Decode: Upgraded ImageStorage to Android ImageDecoder (API 28+) with single-pass stream caching & OOM-safe downsampling so HEIC, HEIF, AVIF, WebP, GIF, BMP, and ultra-high-res photos open reliably.",
            "Lightweight Delta Update (DPATCH1): v1.43.25 installs update with a tiny binary patch instead of re-downloading the full APK."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.25",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Detaylı Filtrele Renk & Buton Düzeltmesi: Dolap boşken de 6 temel renk + 'Diğer Renkler (+N)' açılır düğmesi getirildi; alt bardaki 'Filtreleri Temizle' butonunun dar ekranlarda kesilmesi giderildi.",
            "Doğrudan Mağaza Arama Linkleri: Bershka (?gender=man/woman) ve Zara (&section=MAN/WOMAN) cinsiyet parametreleri düzeltildi; çoklu kombin sorguları temizlendi ve doğrudan Hepsiburada + Boyner aramaları eklendi.",
            "AndroidKeyStore & Tam Güvenlik Sertleştirmesi: API anahtarları ve HF token'ı AES-256-GCM ile şifrelendi; IPv6/IPv4 SSRF atlatma engelleri, depo URL doğrulaması, usesCleartextTraffic=false ve GitHub güvenlik korumaları devreye alındı.",
            "Hafif Akıllı Delta Yama (DPATCH1): v1.43.24 kullanıcıları tam APK yerine yalnızca değişen küçük ikili delta yamasını indirerek güncellenebilir."
        ),
        bulletsEn = listOf(
            "Filter Color Parity & Button Fix: Added 6 core colors + expandable 'Other Colors (+N)' toggle when empty and widened footer weight/padding so Clear Filters never clips.",
            "Direct Store Search Links: Fixed Bershka (?gender=man/woman) and Zara (&section=MAN/WOMAN) queries, added compound-phrase cleanup, and replaced broken Pull&Bear redirects with Hepsiburada and Boyner.",
            "Full Code & Repo Security Hardening: Encrypted API keys via AndroidKeyStore AES-256-GCM, enforced strict IPv6/IPv4 SSRF checks, validated persisted URLs, set usesCleartextTraffic=false, and enabled GitHub protections.",
            "Lightweight Delta Update (DPATCH1): v1.43.24 installs update with a tiny binary patch instead of re-downloading the full APK."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.24",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Resmi Katalog AI Model Zinciri (FLUX.2 / Qwen-2511 / FireRed-1.1): 4 adımlı bozulmaya yol açan eski modeller kaldırıldı; FLUX.2-dev, FLUX.2-klein-9B (Base), Qwen-Image-Edit-2511, FireRed-Image-Edit-1.1 ve FLUX.1-Kontext-Dev resmi modelleriyle ürünün baskı, renk ve açısını birebir koruyan stüdyo motoruna geçildi.",
            "Sıkı Ürün Kimliği & Açı Kilidi + Yüksek Çözünürlüklü Girdi: Arka/ön açı kilidi, tam baskı koruma promptu, doğal oranda kayıpsız yükleme ve akıllı çerçeve/kenar temizliği eklendi.",
            "İlk Canlı Akıllı Delta Yama (DPATCH1) Güncellemesi: v1.43.23 kullanıcıları tüm APK'yı sıfırdan indirmek yerine yalnızca değişen ikili yamayı indirerek güncellenebilir."
        ),
        bulletsEn = listOf(
            "Official Catalog AI Model Chain (FLUX.2 / Qwen-2511 / FireRed-1.1): Replaced 4-step distilled Spaces with official full-fidelity FLUX.2-dev, FLUX.2-klein-9B Base, Qwen-Image-Edit-2511, FireRed-Image-Edit-1.1, and FLUX.1-Kontext-Dev models.",
            "Strict Garment Identity & Viewing-Side Lock: Enforced same-side camera preservation, full-size print fidelity prompt, natural aspect-ratio 1024px uploads, and speckle-resistant 87% studio framing.",
            "First Live Binary Delta Patch (DPATCH1): v1.43.23 installs receive a lightweight binary patch instead of downloading the full APK again."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.23",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Arka Planı Kaldır (Anahtarsız) & Katalog Promptu: Kıyafet ekranındaki geçiş 'Arka Planı Kaldır' olarak yenilendi; cihaz içi kesim ve tam e-ticaret katalog promptu mobil/web arasında eşitlendi.",
            "Play Store Tarzı Akıllı Güncellemeler & Küçük APK: Native kütüphaneler sıkıştırılarak APK boyutu küçültüldü; sonraki sürümler için yalnızca değişen ikili parçaları indiren doğrulamalı delta yama (DPATCH1) motoru eklendi.",
            "Stil Keşfi & Web Deneyimi 1:1: Tam ekran Stil Keşfi, Web sürümünde tek parmak dikey kaydırma, yatay sekme kaydırma ve akıllı Geri tuşu navigasyonu."
        ),
        bulletsEn = listOf(
            "Offline Background Remover & Exact Catalog Prompt: Renamed toggle to 'Remove BG' and unified catalog studio prompt & error diagnostics across Mobile and Web.",
            "Smart Delta Updates & Compact APK: Compressed native libs and added cryptographic DPATCH1 binary delta patching for smaller incremental updates.",
            "1:1 Style Discovery & Web Navigation: Edge-to-edge Style Discovery polish on mobile plus smooth single-finger scroll, horizontal tab swipe, and back-button stack on Web."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.22",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "AI Katalog & Vertex Express Desteği: Ayarlar'da hem AIza... hem AQ.... (Google Cloud / Vertex AI Express) Gemini API anahtarlarıyla uyumlu katalog fotoğrafı ve 3D Kabin üretimi; anahtarsız ücretsiz motor ve opsiyonel HF tokenı korunur.",
            "Mobil & Web 1:1 Detaylı Filtrele Uyumu: Mobil 'Detaylı Filtrele' penceresi Web sürümüyle birebir aynı modal düzenine getirildi (sahip olunan renkler öncelikli, genişletilebilir tüm renkler ve Stil filtresi).",
            "Kapsamlı Güvenlik Altyapısı: Web PWA tarafında katı CSP, clickjacking koruması, AES-256-GCM şifreli anahtar deposu, SSRF/redirect ağ sınırı ve dosya sihirli bayt doğrulaması eklendi."
        ),
        bulletsEn = listOf(
            "AI Studio & Vertex Express Support: Settings now supports both AIza... and AQ.... Gemini/Vertex AI Express API keys for catalog flat-lay generation and 3D Try-On alongside the zero-key free engine.",
            "1:1 Mobile & Web Filter Modal Parity: Updated mobile 'Filter Wardrobe' dialog to match the Web modal layout with owned colors prioritized first, expandable palette toggle, and Style tags.",
            "End-to-End Web & App Security Hardening: Strict CSP, anti-framing guard, AES-256-GCM non-extractable keystore, SSRF fetch guards, and upload magic-byte verification."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.21",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Gerçek AI Katalog Fotoğrafı Motoru: Kıyafet fotoğraflarını sadece arka plan kesmek yerine yapay zeka ile kırışıklıkları düzeltilmiş, kolları ve formu simetrik hizalanmış, #FFFFFF stüdyo katalog fotoğrafına dönüştürür (anahtarsız ücretsiz çalışır).",
            "Sadeleştirilmiş Arayüz & Ayarlar: 'Stüdyo / Orijinal' geçişi ve 'Katalog Fotoğrafı Oluştur' düğmesi yenilendi; Ayarlar'a daha yüksek günlük limit için opsiyonel ücretsiz Hugging Face token desteği eklendi."
        ),
        bulletsEn = listOf(
            "Generative AI Catalog Photo Engine: Reconstructs real garment photos into steamed, symmetrically arranged flat-lay catalog shots on pure #FFFFFF studio backgrounds with zero API key required.",
            "Clean Studio UI & Settings: Simplified 'Studio / Original' switcher and 'Create Catalog Photo' action, plus optional free Hugging Face token in Settings for extended daily quota."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.2",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "E-Ticaret Stüdyo Flat-Lay Dönüştürücü: Kıyafet fotoğraflarındaki askıları, elleri ve masa arka planını kaldırır; kırışıklık gölgelerini yumuşatıp stüdyo ışığı dengeler ve #FFFFFF 1:1 kare ürün fotoğrafı oluşturur (Kıyafet Ekle & Detay ekranında tek dokunuş + Ayarlar'da opsiyonel Gemini Nano Banana 2.1 AI desteği).",
            "3D Sanal Kabin (Vücut Entegrasyonlu): Eski 2D Kabin tamamen yenilendi! Kendi fotoğrafındaki yüz/omuz/bel/vücut silüetini analiz ederek kıyafetleri üzerine oturtur; 3D silindirik kumaş kıvrımı, ışık & ten sıcaklığı uyumu ve AI Gerçekçi Giydirme sunar."
        ),
        bulletsEn = listOf(
            "E-Commerce Studio Flat-Lay Transformer: Strips hangers, hands & cluttered backgrounds, softens harsh fold shadows with commercial studio lighting, and frames centered on pure #FFFFFF 1:1 canvas (plus optional Gemini Nano Banana 2.1 key in Settings).",
            "3D Virtual Fitting Room (Body-Integrated): Upgraded 2D Kabin to 3D Kabin! Segments body contours & facial landmarks to auto-fit and wrap garments in 3D cylindrical mesh with lighting matching, plus optional generative AI photorealistic try-on."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43.1",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Yeni Minimalist Askı Logosu: Beyaz zemin üzerine net siyah askı ikonu ve yeni açılış logosu eklendi.",
            "İstek Listesi Fiyat Çekme Düzeltmesi: Gzip sıkıştırma, 6 yönlendirme, kısa/Türkçe link normalizasyonu, JSON-LD şeması, iç içe mağaza JSON'u ve Inditex kuruş dönüştürme desteğiyle linklerden fiyat çekme iyileştirildi.",
            "Mağaza Arama Düzeltmesi: Zara, Bershka, Pull&Bear, H&M, Koton, DeFacto, LCW, Trendyol ve Google Alışveriş aramaları doğrudan Türkçe mağaza sorgularıyla sadeleştirilip iyileştirildi.",
            "Uygulama İçi Otomatik Güncelleyici: Yeni sürüm geldiğinde ekranda sorar, APK'yı güvenli indirir & imza doğrulamasıyla kurar; 'Sonra' veya özel saat/gün süreli 'Hatırlat' zamanlayıcısı sunar.",
            "Çince (中文) Dil Desteği: Türkçe, İngilizce, Almanca, Fransızca ve İspanyolca'nın yanına Çince (中文) eklendi.",
            "Güvenlik Sıkılaştırması: SSRF & güvensiz yönlendirme korumalı SecurityGuards, imza doğrulamalı güncelleme, atomik 0600 dosya kaydı ve yüz fotoğrafı yedekleme koruması.",
            "Bağımsız Yüz & 2D Kabin Fotoğrafları: Yüz & Ten Rengi fotoğrafı (user_face_photo.jpg) ile 2D Kabin boy fotoğrafı (user_body_photo.jpg) tamamen ayrıldı; biri değişince diğeri etkilenmez.",
            "Dar Ekran Düğme Düzeltmesi: Yüz analizi kartındaki kırpılan 'Fotoğrafı' yazısı düzeltilip 'Galeri / Değiştir' ve yüz küçük önizlemesi eklendi.",
            "+16 Yeni Renk Tonu & Genişletilmiş Renk Önerileri: Şampanya, Kum, Çikolata, Petrol, Zümrüt, Orman, Hardal, Kiremit, Mercan, Şarap, Gül Kurusu, Lavanta, Mürdüm dahil 44 renk ve 12+ ten alt tonu rengi.",
            "Hiç Bitmeyen Eksik Temel Parçalar & Gardırop Detoksu: Ekledikçe 3 kademeli yeni mantıklı parça önerileri üretir; 0 kez giyilen parçalar için 'Gardırop Detoksu' kartı eklendi.",
            "Yeni Akıllı Bavul Hazırlayıcı: Gideceğin şehri yaz/seç → o şehrin gerçek hava durumunu çek → 2–7 gün için gün gün renk uyumlu kombinler + otomatik bavul listesi.",
            "82 Kombin İlhamı + Tinder Tarzı 'Stil Keşfi': Erkek (41) ve Kadın (41) modern kombinler, sağa/sola kaydırmalı 'Beğendiklerim ❤️ / Geçtiklerim ✕' keşfi ve '🎲 Sürpriz' kombin üretici."
        ),
        bulletsEn = listOf(
            "New Minimalist Hanger Logo: Replaced launcher icon and splash mark with clean black hanger on pure white.",
            "Wishlist Price Fetch Fix: Added gzip decoding, up to 6 redirects, Turkish/share-sheet URL normalization, JSON-LD parser, nested store JSON & Inditex cents conversion.",
            "Fixed Store Search Links: Updated Zara, Bershka, Pull&Bear, H&M, Koton, DeFacto, LCW, Trendyol & Google Shopping with cleaner Turkish product queries.",
            "In-App Self-Updater & Snooze Timer: Prompts when a new release is available, verifies signature & integrity, installs seamlessly, or reminds after a custom hours/days timer.",
            "Chinese (中文) Language Support: Added Simplified Chinese alongside Turkish, English, German, French, and Spanish.",
            "Security Hardening: Strict HTTPS/SSRF SecurityGuards, signed APK verification, atomic 0600 file writes, and face photo backup exclusion.",
            "Separated Face & 2D Try-On Photos: Face tone photo (user_face_photo.jpg) and 2D Try-On body photo (user_body_photo.jpg) are now completely independent.",
            "Compact Button Fix: Fixed truncated button labels on narrow phones ('Gallery / Change') and added a circular face preview.",
            "+16 Rich Shades (44 Colors Total): Champagne, Sand, Chocolate, Teal, Emerald, Forest, Rust, Coral, Wine, Lavender, Plum, and expanded skin & palette color picks.",
            "Never-Ending Capsule Suggestions & Wardrobe Detox: Dynamic 3-tier recommendations that keep adapting + 'Wardrobe Detox' card for unworn items.",
            "Rebuilt Smart Suitcase Planner: Search your destination city -> fetch live destination weather -> auto-generate day-by-day outfits & packing checklist.",
            "82 Lookbook Outfits + Swipe Discovery: 41 Men + 41 Women modern looks, Tinder-style right/left 'Style Discovery' deck, and '🎲 Surprise' outfit button."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.43",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Yüz & Ten Rengi Uyum Analizi: Boy/selfie fotoğrafından yüz ve ten alt tonunu analiz edip en çok yakışacak renk paletini gösterir.",
            "Cinsiyet Tercihi & Otomatik Tahmin: Yüklenen kıyafetlerden cinsiyeti otomatik tahmin eder; Ayarlar'dan Erkek / Kadın / Unisex seçilebilir.",
            "Kombin → Parça Detayı Geçişi: Kombinler veya Kombin Detayı içindeki herhangi bir parçaya tıklayınca ürün detayını açar, geri basınca önceki ekrana döner.",
            "Kombin İlhamı Alışveriş Linkleri & Sıra Güncellemesi: Kadın ilhamda 4→1, 5→2 sıralandı; kombin kartlarında Google Alışveriş, Trendyol, Zara, Pull&Bear, Bershka, H&M, Koton, DeFacto, LCW araması eklendi.",
            "Genişletilmiş Eksik Temel Parçalar: 12+ temel parça kontrol edilir; tıklayınca renk önerisi ve mağaza linkleri açılır.",
            "5 Dil Desteği: Türkçe ve İngilizce'nin yanına Almanca (DE), Fransızca (FR) ve İspanyolca (ES) eklendi.",
            "2D Sanal Kabin Güncellemesi: AI Destekli 3D Sanal Kabin Çok Yakında duyurusu eklendi; Giydim buton hizalaması düzeltildi."
        ),
        bulletsEn = listOf(
            "Face & Skin Tone Color Analysis: Analyzes uploaded user photo undertone and highlights most flattering clothing colors.",
            "Gender Preference & Auto-Inference: Auto-infers wardrobe style or lets you choose Men / Women / Unisex in Settings.",
            "Tap Piece from Outfits: Clicking any garment on Outfits opens its detail view and returns straight back on Back.",
            "Lookbook Shopping Search & Reordering: Women's lookbook reordered (4→1, 5→2) with Google Shopping, Trendyol, Zara, Pull&Bear, Bershka, H&M, Koton, DeFacto & LCW search.",
            "Expanded Missing Capsule Essentials: Checks 12+ essentials with clickable shopping recommendations and store links.",
            "5 Languages: Added German (DE), French (FR), and Spanish (ES) alongside Turkish & English.",
            "2D Try-On Banner & Alignment: Added 'AI-Powered 3D Virtual Fitting Room Coming Soon' banner and fixed button alignment."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.42",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Yeni Uygulama Logosu: Minimalist askı ve turuncu-kırmızı noktalı logo, adaptive ikon ve açılış ekranı olarak eklendi.",
            "Modern (Koyu) Tema: Modern (Açık) ve Sokak Tarzı temalarının yanına sıcak terracotta vurgulu 3. tema eklendi.",
            "İstek Listesi Fiyat Takibi: Ürün linki (https://) ve Linkten Fiyat Çek ile arka plan fiyat kontrolü & indirim bildirimi eklendi.",
            "Kombin İlhamı (Erkek & Kadın · 56 Kombin): Erkek / Kadın cinsiyet seçimi ve kadın sokak stiline özel 28, toplam 56 kombin eklendi.",
            "Akıllı Bavul Hazırlayıcı: Kombinler sekmesinde seyahat süresi ve hava durumuna göre kapsül bavul listesi aracı eklendi.",
            "İstek Listesi Bütçe Özeti: Dolap Özeti ekranında tahmini toplam bütçe, takipli link sayısı ve indirim adedi gösteriliyor.",
            "Ayarlar içi Sürüm Notları: Tüm sürüm yeniliklerini uygulama içinden görüntüleme eklendi."
        ),
        bulletsEn = listOf(
            "New App Logo: Minimalist hanger with orange-red accent dot added to adaptive icon and splash screen.",
            "Modern (Dark) Theme: Added a 3rd theme with warm terracotta accents alongside Modern (Light) and Street Style.",
            "Wishlist Price Tracking: Added HTTPS product links, instant price fetch, and background price-drop notifications.",
            "Expanded Lookbook (Men & Women · 56 Outfits): Added Men/Women gender switcher with 28 curated women's & 28 men's street style looks.",
            "Smart Travel Packing Assistant: Generates weather-aware capsule packing checklists on the Outfits tab.",
            "Wishlist Budget Summary: Shows total estimated wishlist budget, tracked links, and active price drops in Summary.",
            "In-App Release Notes: Added release notes viewer inside Appearance & Settings."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.41",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Kalın Plus Jakarta Sans başlık tipografisi, klasik renk spektrum çubuğu ve kıyafet türleri kartı geri getirildi.",
            "Geri tuşunda uygulamadan çıkış onay penceresi ve Ayarlar altında sürüm bilgisi eklendi.",
            "Coil bellek/disk önbellekleme, yalnızca HTTPS ağ trafiği, allowBackup=\"false\", path traversal ve tapjacking korumaları eklendi."
        ),
        bulletsEn = listOf(
            "Restored bold Plus Jakarta Sans display typography, classic color spectrum bar, and piece breakdown chips.",
            "Added back-press exit confirmation dialog and version attribution in Settings.",
            "Added Coil caching, HTTPS-only network policy, allowBackup=\"false\", path traversal, and tapjacking protections."
        )
    ),
    ReleaseNoteVersion(
        version = "v1.4",
        badgeTr = null,
        badgeEn = null,
        bulletsTr = listOf(
            "Koyu Sokak Tarzı teması, Türkçe / English dil desteği ve Stüdyo Fotoğraf Promptu aracı eklendi.",
            "Çoklu galeri seçimi ile arka arkaya hızlı kıyafet ekleme akışı eklendi.",
            "Kombin Detayı düzenleyici, yakınlaştırmalı 2D Sanal Kabin ve fiyatlı İstek Listesi eklendi."
        ),
        bulletsEn = listOf(
            "Added dark Street Style theme, Turkish / English localization, and Studio Photo Prompt helper.",
            "Added sequential multi-photo gallery import for adding multiple pieces in one flow.",
            "Added live Outfit Builder, pinch-to-zoom 2D Virtual Try-On, and Wishlist with pricing."
        )
    )
)

/**
 * Displays structured per-version release notes in the active language inside Settings.
 */
@Suppress("unused")
@Composable
private fun ReleaseNotesDialog(
    currentLanguage: AppLanguage,
    onDismiss: () -> Unit
) {
    val strings = appStrings()
    val isEn = currentLanguage != AppLanguage.TR
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DressKitStyle.cardSurface(),
        titleContentColor = primaryInk,
        textContentColor = secondaryInk,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.NewReleases,
                    contentDescription = null,
                    tint = DressKitStyle.accentColor(),
                    modifier = Modifier.size(22.dp)
                )
                Text(strings.releaseNotesTitle)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                RELEASE_NOTES_HISTORY.forEach { entry ->
                    val badge = if (isEn) entry.badgeEn else entry.badgeTr
                    val bullets = if (isEn) entry.bulletsEn else entry.bulletsTr
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        color = DressKitStyle.secondarySurface(),
                        border = BorderStroke(
                            width = if (badge != null) 1.25.dp else 1.dp,
                            color = if (badge != null) DressKitStyle.accentColor() else DressKitStyle.borderColor()
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = entry.version,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = primaryInk
                                )
                                if (badge != null) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = DressKitStyle.accentSoft()
                                    ) {
                                        Text(
                                            text = badge,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = DressKitStyle.accentColor(),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            bullets.forEach { line ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = "•",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = DressKitStyle.accentColor()
                                    )
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = primaryInk
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                colors = ButtonDefaults.buttonColors(
                    containerColor = DressKitStyle.buttonBg(),
                    contentColor = DressKitStyle.buttonFg()
                )
            ) {
                Text(strings.ok)
            }
        }
    )
}
