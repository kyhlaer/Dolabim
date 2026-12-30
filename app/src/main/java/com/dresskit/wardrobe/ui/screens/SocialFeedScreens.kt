package com.dresskit.wardrobe.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.view.Gravity
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.ImageView
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.roundToInt
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import com.dresskit.wardrobe.ui.components.BalancedHorizontalPager
import com.dresskit.wardrobe.ui.components.BanStatusBannerCard
import com.dresskit.wardrobe.ui.components.CommunityGuidelinesConsentDialog
import com.dresskit.wardrobe.ui.components.PwaDeleteOutlineIcon
import com.dresskit.wardrobe.ui.components.PwaEditIcon
import com.dresskit.wardrobe.ui.components.PwaFlagIcon
import com.dresskit.wardrobe.ui.components.PwaMoreVertIcon
import com.dresskit.wardrobe.ui.components.PwaReplyIcon
import com.dresskit.wardrobe.ui.components.PwaSendIcon
import com.dresskit.wardrobe.ui.components.ReportContentDialog
import com.dresskit.wardrobe.ui.components.SocialOverflowMenu
import com.dresskit.wardrobe.ui.components.SocialOverflowMenuItem
import com.dresskit.wardrobe.ui.components.ZoomablePhotoLightboxDialog
import com.dresskit.wardrobe.data.BanStatusRecord
import com.dresskit.wardrobe.data.SafetyAndModerationService
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Gif
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ColorMatrix as ComposeColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.dresskit.wardrobe.data.AnalyticsService
import com.dresskit.wardrobe.data.AnimatedGifGenerator
import com.dresskit.wardrobe.data.BorrowRequestService
import com.dresskit.wardrobe.data.ImageStorage
import com.dresskit.wardrobe.data.SocialFeedService
import com.dresskit.wardrobe.data.SocialProfileService
import com.dresskit.wardrobe.data.WardrobeRepository
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.ClothingCategory
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.CommentLikeState
import com.dresskit.wardrobe.model.CommentPinData
import com.dresskit.wardrobe.model.CommentReplyTarget
import com.dresskit.wardrobe.model.CommentSortMode
import com.dresskit.wardrobe.model.LocalProfileConfig
import com.dresskit.wardrobe.model.Outfit
import com.dresskit.wardrobe.model.PinDurationOption
import com.dresskit.wardrobe.model.PinTimeUtils
import com.dresskit.wardrobe.model.PostCommentData
import com.dresskit.wardrobe.model.PostLiker
import com.dresskit.wardrobe.model.PublicProfileHeader
import com.dresskit.wardrobe.model.SocialNotificationData
import com.dresskit.wardrobe.model.SocialPostData
import com.dresskit.wardrobe.model.SocialPostKind
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.components.BorrowNotificationCard
import com.dresskit.wardrobe.ui.components.CommentSortSegmentedBar
import com.dresskit.wardrobe.ui.components.FilterChipPill
import com.dresskit.wardrobe.ui.components.PinDurationPickerDialog
import com.dresskit.wardrobe.ui.components.PinnedCommentRibbon
import com.dresskit.wardrobe.ui.components.WinterTitleWithSantaHat
import com.dresskit.wardrobe.ui.components.bouncyOverscroll
import com.dresskit.wardrobe.ui.components.consumeRemainingHorizontalScroll
import com.dresskit.wardrobe.ui.theme.AppWindowSizeClass
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import com.dresskit.wardrobe.ui.theme.LocalAppLanguage
import com.dresskit.wardrobe.ui.theme.appStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class PostFilterMode(val labelTr: String, val labelEn: String) {
    ALL("Tümü", "All"),
    FOLLOWING("Takip", "Following"),
    SAVED("Kaydedilenler", "Saved"),
    OUTFIT("Kombin", "Outfits"),
    NEW_PIECE("Yeni Parça", "New Pieces"),
    LOOK("Look", "Looks"),
    VIDEO("Video", "Videos")
}

private data class AvatarZoomRequest(
    val uid: String,
    val avatarBase64: String,
    val displayName: String,
    val username: String
)

private data class PhotoLightboxRequest(
    val photos: List<String>,
    val initialIndex: Int = 0
)

private enum class PostPhotoFilterPreset(val labelTr: String, val labelEn: String) {
    ORIGINAL("Orijinal", "Original"),
    WARM("Sıcak", "Warm"),
    COOL("Soğuk", "Cool"),
    BW("Siyah-Beyaz", "B&W"),
    VIVID("Canlı", "Vivid"),
    EDITORIAL("Editorial", "Editorial")
}

@Composable
fun ActivityHeartIconButton(
    unreadCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryInk = DressKitStyle.primaryInk()
    val accent = DressKitStyle.accentColor()
    Box(modifier = modifier.size(36.dp)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(DressKitStyle.secondarySurface())
                .border(1.dp, DressKitStyle.borderColor(), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (unreadCount > 0) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = "Etkinlik & İstekler",
                tint = if (unreadCount > 0) Color(0xFFF43F5E) else primaryInk,
                modifier = Modifier.size(19.dp)
            )
        }
        if (unreadCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 3.dp, y = (-3).dp)
                    .height(17.dp)
                    .widthIn(min = 17.dp)
                    .clip(CircleShape)
                    .background(accent)
                    .border(1.5.dp, DressKitStyle.canvasBg(), CircleShape)
                    .padding(horizontal = if (unreadCount > 9) 4.dp else 0.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (unreadCount > 9) "9+" else "$unreadCount",
                    color = DressKitStyle.buttonFg(),
                    fontSize = 9.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    style = androidx.compose.ui.text.TextStyle(
                        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
                    )
                )
            }
        }
    }
}

@Composable
fun ActivityHeartDialog(
    myProfile: LocalProfileConfig,
    repository: WardrobeRepository,
    allItems: List<ClothingItem> = emptyList(),
    allOutfits: List<Outfit> = emptyList(),
    onProfileUpdated: (LocalProfileConfig) -> Unit = {},
    onOpenDmUid: ((String) -> Unit)? = null,
    onOpenProfileUid: (String) -> Unit,
    onOpenPost: (String, String) -> Unit,
    onUnreadChanged: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()

    var currentProfile by remember(myProfile) { mutableStateOf(myProfile) }
    var usernameGateReason by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var pendingRequests by remember { mutableStateOf<List<PublicProfileHeader>>(emptyList()) }
    var notifications by remember { mutableStateOf<List<SocialNotificationData>>(emptyList()) }
    val acceptedAndCanFollowBack = remember { mutableStateMapOf<String, Boolean>() }
    val busyUids = remember { mutableStateMapOf<String, Boolean>() }
    val liveBorrowMap by BorrowRequestService.liveRequestsFlow.collectAsState()
    val busyBorrowIds = remember { mutableStateMapOf<String, Boolean>() }

    usernameGateReason?.let { reason ->
        UsernameRequiredDialog(
            myProfile = currentProfile,
            allItems = allItems,
            allOutfits = allOutfits,
            reasonText = reason,
            onSaved = { saved ->
                currentProfile = saved
                onProfileUpdated(saved)
            },
            onDismiss = { usernameGateReason = null }
        )
    }

    suspend fun loadAll() {
        loading = true
        val reqRes = SocialProfileService.fetchPendingFollowRequests(context)
        val notifRes = SocialFeedService.fetchMyNotifications(context)
        reqRes.onSuccess { pendingRequests = it }
        notifRes.onSuccess { list ->
            val filtered = list.filterNot {
                it.type == "dm_message" || it.type == "dm_request" || it.type == "dm_post_reply"
            }
            notifications = filtered
            onUnreadChanged(filtered.count { !it.read })
            val borrowReqIds = filtered
                .filter { it.type == "borrow_request" || it.type == "borrow_accepted" || it.type == "borrow_declined" }
                .map { it.postId }
                .filter { it.isNotBlank() }
                .distinct()
            if (borrowReqIds.isNotEmpty()) {
                BorrowRequestService.fetchBorrowRequestsByIds(context, borrowReqIds)
            }
        }
        loading = false
    }

    LaunchedEffect(Unit) {
        AnalyticsService.trackFeature("notif_open")
        loadAll()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .background(DressKitStyle.canvasBg()),
            color = DressKitStyle.canvasBg()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = localizedText(lang, "Hareketler & Takip İstekleri", "Activity & Follow Requests"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = primaryInk
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (notifications.any { !it.read }) {
                            TextButton(onClick = {
                                scope.launch {
                                    SocialFeedService.markAllNotificationsRead(context, notifications)
                                    notifications = notifications.map { it.copy(read = true) }
                                    onUnreadChanged(0)
                                }
                            }) {
                                Text(localizedText(lang, "Okundu yap", "Mark read"), color = DressKitStyle.accentColor(), fontSize = 12.sp)
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = "Kapat", tint = primaryInk)
                        }
                    }
                }

                if (loading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = DressKitStyle.accentColor())
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        item {
                            Text(
                                text = localizedText(lang, "Takip İstekleri (${pendingRequests.size})", "Follow Requests (${pendingRequests.size})"),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = primaryInk
                            )
                        }
                        if (pendingRequests.isEmpty() && acceptedAndCanFollowBack.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = DressKitStyle.cardSurface(),
                                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = localizedText(lang, "Bekleyen takip isteğin yok.", "No pending follow requests."),
                                        color = secondaryInk,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }
                        } else {
                            items(pendingRequests, key = { "req_${it.uid}" }) { reqUser ->
                                val isAccepted = acceptedAndCanFollowBack.containsKey(reqUser.uid)
                                val alreadyFollowedBack = acceptedAndCanFollowBack[reqUser.uid] == true
                                val isBusy = busyUids[reqUser.uid] == true
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = DressKitStyle.cardSurface(),
                                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onDismiss()
                                            onOpenProfileUid(reqUser.uid)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        UserAvatarCircle(
                                            avatarBase64 = reqUser.avatarBase64,
                                            displayName = reqUser.displayName.ifBlank { reqUser.username },
                                            size = 42.dp
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = reqUser.displayName.ifBlank { reqUser.username.ifBlank { "Kullanıcı" } },
                                                color = primaryInk,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (reqUser.username.isNotBlank()) {
                                                Text("@${reqUser.username}", color = secondaryInk, fontSize = 12.sp)
                                            }
                                        }
                                        if (!isAccepted) {
                                            OutlinedButton(
                                                onClick = {
                                                    busyUids[reqUser.uid] = true
                                                    scope.launch {
                                                        val myUid = AnalyticsService.getCurrentUid(context)
                                                        SocialProfileService.unfollowOrCancel(context, reqUser.uid, myUid)
                                                            .onSuccess {
                                                                pendingRequests = pendingRequests.filterNot { it.uid == reqUser.uid }
                                                            }
                                                            .onFailure { err ->
                                                                Toast.makeText(
                                                                    context,
                                                                    err.message ?: localizedText(lang, "İşlem başarısız", "Action failed"),
                                                                    Toast.LENGTH_SHORT
                                                                ).show()
                                                            }
                                                        busyUids.remove(reqUser.uid)
                                                    }
                                                },
                                                enabled = !isBusy,
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier.height(32.dp)
                                            ) {
                                                Text(localizedText(lang, "Reddet", "Decline"), color = secondaryInk, fontSize = 11.sp)
                                            }
                                            Button(
                                                onClick = {
                                                    if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                                                        usernameGateReason = localizedText(lang, "Takip isteğini onaylamak için önce kullanıcı adı oluşturmalısın.", "Create a username before accepting follow requests.")
                                                        return@Button
                                                    }
                                                    busyUids[reqUser.uid] = true
                                                    scope.launch {
                                                        SocialProfileService.acceptFollowRequest(context, reqUser.uid).onSuccess {
                                                            val bundle = SocialProfileService.fetchProfileBundle(context, reqUser.uid, isUsername = false).getOrNull()
                                                            val already = bundle?.followStatus != null
                                                            acceptedAndCanFollowBack[reqUser.uid] = already
                                                        }.onFailure { err ->
                                                            if (err.message?.startsWith("USERNAME_REQUIRED:") == true) {
                                                                usernameGateReason = localizedText(lang, "Takip isteğini onaylamak için önce kullanıcı adı oluşturmalısın.", "Create a username before accepting follow requests.")
                                                            } else {
                                                                Toast.makeText(context, err.message ?: "Hata", Toast.LENGTH_SHORT).show()
                                                            }
                                                        }
                                                        busyUids.remove(reqUser.uid)
                                                    }
                                                },
                                                enabled = !isBusy,
                                                colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg()),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                modifier = Modifier.height(32.dp)
                                            ) {
                                                Text(localizedText(lang, "Onayla", "Accept"), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                        } else {
                                            OutlinedButton(
                                                onClick = {
                                                    if (!alreadyFollowedBack) {
                                                        if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                                                            usernameGateReason = localizedText(lang, "Geri takip etmek için önce kullanıcı adı oluşturmalısın.", "Create a username before following back.")
                                                            return@OutlinedButton
                                                        }
                                                        busyUids[reqUser.uid] = true
                                                        scope.launch {
                                                            SocialProfileService.followUser(context, reqUser).onSuccess {
                                                                acceptedAndCanFollowBack[reqUser.uid] = true
                                                            }.onFailure { err ->
                                                                if (err.message?.startsWith("USERNAME_REQUIRED:") == true) {
                                                                    usernameGateReason = localizedText(lang, "Geri takip etmek için önce kullanıcı adı oluşturmalısın.", "Create a username before following back.")
                                                                } else {
                                                                    Toast.makeText(context, err.message ?: "Hata", Toast.LENGTH_SHORT).show()
                                                                }
                                                            }
                                                            busyUids.remove(reqUser.uid)
                                                        }
                                                    }
                                                },
                                                enabled = !isBusy && !alreadyFollowedBack,
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier.height(32.dp)
                                            ) {
                                                Text(
                                                    text = if (alreadyFollowedBack) localizedText(lang, "Takip Edildi", "Following")
                                                    else localizedText(lang, "Geri Takip Et", "Follow Back"),
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = localizedText(lang, "Bildirimler (${notifications.size})", "Notifications (${notifications.size})"),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = primaryInk
                            )
                        }
                        if (notifications.isEmpty()) {
                            item {
                                Text(
                                    text = localizedText(lang, "Henüz yeni hareket yok.", "No recent notifications yet."),
                                    color = secondaryInk,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        } else {
                            items(notifications, key = { "n_${it.notifId}" }) { n ->
                                if (n.type == "borrow_request" || n.type == "borrow_accepted" || n.type == "borrow_declined") {
                                    val liveReq = liveBorrowMap[n.postId]
                                    val isBorrowBusy = busyBorrowIds[n.postId] == true
                                    BorrowNotificationCard(
                                        notif = n,
                                        liveRequest = liveReq,
                                        relTimeText = fmtSocialRel(n.createdAtMs),
                                        isBusy = isBorrowBusy,
                                        onAvatarClick = {
                                            if (n.fromUid.isNotBlank()) {
                                                scope.launch { SocialFeedService.markNotificationRead(context, n) }
                                                onDismiss()
                                                onOpenProfileUid(n.fromUid)
                                            }
                                        },
                                        onCardClick = {
                                            scope.launch { SocialFeedService.markNotificationRead(context, n) }
                                            onDismiss()
                                            when (val action = SocialFeedService.resolveNotificationAction(n)) {
                                                is SocialFeedService.NotificationAction.OpenDm -> {
                                                    if (onOpenDmUid != null) onOpenDmUid(action.partnerUid)
                                                    else onOpenProfileUid(action.partnerUid)
                                                }
                                                is SocialFeedService.NotificationAction.OpenProfile -> onOpenProfileUid(action.uid)
                                                else -> if (n.fromUid.isNotBlank()) onOpenProfileUid(n.fromUid)
                                            }
                                        },
                                        onRespond = { accept ->
                                            if (n.postId.isBlank() || busyBorrowIds[n.postId] == true) return@BorrowNotificationCard
                                            busyBorrowIds[n.postId] = true
                                            scope.launch {
                                                SocialFeedService.markNotificationRead(context, n)
                                                BorrowRequestService.respondToBorrowRequest(
                                                    context = context,
                                                    myProfile = currentProfile,
                                                    reqId = n.postId,
                                                    accept = accept
                                                ).onSuccess {
                                                    notifications = notifications.map { row ->
                                                        if (row.notifId == n.notifId) row.copy(read = true) else row
                                                    }
                                                    onUnreadChanged(notifications.count { !it.read })
                                                    Toast.makeText(
                                                        context,
                                                        if (accept) localizedText(lang, "Ödünç isteği onaylandı!", "Borrow request approved!")
                                                        else localizedText(lang, "Ödünç isteği reddedildi.", "Borrow request declined."),
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }.onFailure { err ->
                                                    Toast.makeText(context, err.message ?: "Hata", Toast.LENGTH_SHORT).show()
                                                }
                                                busyBorrowIds.remove(n.postId)
                                            }
                                        }
                                    )
                                } else {
                                val actor = n.fromUsername.takeIf { it.isNotBlank() }?.let { "@$it" }
                                    ?: n.fromDisplayName.ifBlank { "Kullanıcı" }
                                val msg = when (n.type) {
                                    "follow_request" -> "$actor seni takip etmek istedi"
                                    "follow_accepted" -> "$actor takip isteğini kabul etti"
                                    "new_follower" -> "$actor seni takip etmeye başladı"
                                    "post_like", "comment_like" -> if (SocialFeedService.isCommentLikeNotification(n.type, n.previewText, n.notifId)) {
                                        val snippet = SocialFeedService.localizeNotificationSnippet(
                                            SocialFeedService.stripCommentLikePrefix(n.previewText),
                                            isTurkish = lang == AppLanguage.TR
                                        )
                                        if (snippet.isNotBlank()) {
                                            localizedText(lang, "$actor yorumunu beğendi: $snippet", "$actor liked your comment: $snippet")
                                        } else {
                                            localizedText(lang, "$actor yorumunu beğendi", "$actor liked your comment")
                                        }
                                    } else {
                                        localizedText(lang, "$actor gönderini beğendi", "$actor liked your post")
                                    }
                                    "post_comment" -> if (SocialFeedService.isCommentReplyNotification(n.type, n.previewText)) {
                                        val replyBody = SocialFeedService.stripCommentReplyPrefix(n.previewText)
                                        localizedText(
                                            lang,
                                            "$actor yorumuna yanıt verdi: $replyBody",
                                            "$actor replied to your comment: $replyBody"
                                        )
                                    } else {
                                        localizedText(
                                            lang,
                                            "$actor gönderine yorum yaptı: ${n.previewText}",
                                            "$actor commented on your post: ${n.previewText}"
                                        )
                                    }
                                    "dm_request" -> "$actor sana mesaj isteği gönderdi"
                                    "dm_post_reply" -> "$actor gönderine özel yanıt verdi: ${n.previewText}"
                                    "dm_message" -> "$actor mesaj gönderdi: ${n.previewText}"
                                    else -> "$actor ${n.previewText}"
                                }
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (!n.read) DressKitStyle.secondarySurface() else DressKitStyle.cardSurface(),
                                    border = BorderStroke(1.dp, if (!n.read) DressKitStyle.accentColor().copy(alpha = 0.45f) else DressKitStyle.borderColor()),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            scope.launch { SocialFeedService.markNotificationRead(context, n) }
                                            onDismiss()
                                            when (val action = SocialFeedService.resolveNotificationAction(n)) {
                                                is SocialFeedService.NotificationAction.OpenDm -> {
                                                    if (onOpenDmUid != null) onOpenDmUid(action.partnerUid)
                                                    else onOpenProfileUid(action.partnerUid)
                                                }
                                                is SocialFeedService.NotificationAction.OpenPost -> {
                                                    onOpenPost(action.postId, action.ownerUid)
                                                }
                                                is SocialFeedService.NotificationAction.OpenProfile -> {
                                                    onOpenProfileUid(action.uid)
                                                }
                                                SocialFeedService.NotificationAction.None -> Unit
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .clickable {
                                                    if (n.fromUid.isNotBlank()) {
                                                        scope.launch { SocialFeedService.markNotificationRead(context, n) }
                                                        onDismiss()
                                                        onOpenProfileUid(n.fromUid)
                                                    }
                                                }
                                        ) {
                                            UserAvatarCircle(avatarBase64 = n.fromAvatar, displayName = actor, size = 38.dp)
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(msg, color = primaryInk, style = MaterialTheme.typography.bodySmall)
                                            Text(fmtSocialRel(n.createdAtMs), color = secondaryInk, fontSize = 11.sp)
                                        }
                                        if (!n.read) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(DressKitStyle.accentColor())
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

@Composable
fun SocialFeedScreen(
    items: List<ClothingItem>,
    outfits: List<Outfit> = emptyList(),
    myProfile: LocalProfileConfig,
    repository: WardrobeRepository,
    profileAvatarBase64: String,
    pendingRequestsCount: Int,
    unreadActivityCount: Int,
    unreadDmCount: Int = 0,
    onOpenActivity: () -> Unit,
    onOpenDiscover: () -> Unit = {},
    onOpenDmInbox: () -> Unit = {},
    onOpenProfile: () -> Unit,
    onOpenOtherProfile: (String) -> Unit,
    onProfileUpdated: (LocalProfileConfig) -> Unit = {},
    onReplyPostInDm: (SocialPostData) -> Unit = {},
    onForwardPostInDm: (SocialPostData) -> Unit = {},
    accountSessionNonce: Int = 0,
    listState: LazyListState = rememberLazyListState(),
    createPostTriggerNonce: Int = 0
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val strings = appStrings()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()

    var currentProfile by remember(myProfile) { mutableStateOf(myProfile) }
    val initialCachedPosts = remember { SocialFeedService.getCachedFeedPosts(followingOnly = false).orEmpty() }
    var posts by remember { mutableStateOf(initialCachedPosts) }
    var savedPosts by remember { mutableStateOf<List<SocialPostData>>(emptyList()) }
    var savedPostIds by remember {
        mutableStateOf(SocialFeedService.loadSavedPostRefs(context).map { it.postId }.toSet())
    }
    var loading by remember { mutableStateOf(initialCachedPosts.isEmpty()) }
    var savedLoading by remember { mutableStateOf(false) }
    var filterMode by remember { mutableStateOf(PostFilterMode.ALL) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var activeCommentsPost by remember { mutableStateOf<SocialPostData?>(null) }
    var editingCaptionPost by remember { mutableStateOf<SocialPostData?>(null) }
    var photoLightbox by remember { mutableStateOf<PhotoLightboxRequest?>(null) }
    var zoomAvatarTarget by remember { mutableStateOf<AvatarZoomRequest?>(null) }
    var usernameGateReason by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(createPostTriggerNonce) {
        if (createPostTriggerNonce > 0) {
            if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                usernameGateReason = localizedText(lang, "Gönderi paylaşmak için önce kullanıcı adı oluşturmalısın.", "Create a username before posting.")
            } else {
                showCreateDialog = true
            }
        }
    }
    val myUid = remember(accountSessionNonce, myProfile) { AnalyticsService.getCurrentUid(context) }

    val likeCounts = remember {
        mutableStateMapOf<String, Int>().apply {
            initialCachedPosts.forEach { p ->
                SocialFeedService.getCachedPostLikeState(p.postId)?.let { (cnt, _) -> put(p.postId, cnt) }
            }
        }
    }
    val likedByMe = remember {
        mutableStateMapOf<String, Boolean>().apply {
            initialCachedPosts.forEach { p ->
                SocialFeedService.getCachedPostLikeState(p.postId)?.let { (_, mine) -> put(p.postId, mine) }
            }
        }
    }
    val commentCounts = remember {
        mutableStateMapOf<String, Int>().apply {
            initialCachedPosts.forEach { p ->
                val cachedC = SocialFeedService.getCachedPostCommentCount(p.postId)
                if (cachedC != null) {
                    put(p.postId, cachedC)
                } else if (p.commentCount > 0) {
                    put(p.postId, p.commentCount)
                }
            }
        }
    }

    var feedError by remember { mutableStateOf("") }

    suspend fun hydratePostStats(list: List<SocialPostData>) {
        list.forEach { p ->
            SocialFeedService.getCachedPostLikeState(p.postId)?.let { (cnt, mine) ->
                if (!likeCounts.containsKey(p.postId)) {
                    likeCounts[p.postId] = cnt
                    likedByMe[p.postId] = mine
                }
            }
            val cachedC = SocialFeedService.getCachedPostCommentCount(p.postId)
            if (cachedC != null) {
                if (!commentCounts.containsKey(p.postId)) {
                    commentCounts[p.postId] = cachedC
                }
            } else if (p.commentCount > 0 && !commentCounts.containsKey(p.postId)) {
                commentCounts[p.postId] = p.commentCount
            }
        }
        coroutineScope {
            list.take(24).map { p ->
                async {
                    val likeDef = async { SocialFeedService.fetchPostLikeState(context, p.postId) }
                    val commentDef = async { SocialFeedService.fetchPostCommentCount(context, p) }
                    likeDef.await().onSuccess { (cnt, mine) ->
                        likeCounts[p.postId] = cnt
                        likedByMe[p.postId] = mine
                    }.onFailure {
                        if (!likeCounts.containsKey(p.postId)) likeCounts[p.postId] = 0
                    }
                    commentDef.await().onSuccess { cnt ->
                        commentCounts[p.postId] = cnt
                    }.onFailure {
                        if (!commentCounts.containsKey(p.postId)) commentCounts[p.postId] = p.commentCount.coerceAtLeast(0)
                    }
                }
            }.awaitAll()
        }
    }

    suspend fun reloadSavedPosts() {
        savedLoading = savedPosts.isEmpty()
        val refs = SocialFeedService.loadSavedPostRefs(context)
        savedPostIds = refs.map { it.postId }.toSet()
        val res = SocialFeedService.fetchSavedPostsFresh(context, posts)
        res.onSuccess { fetched ->
            savedPosts = fetched
            savedPostIds = SocialFeedService.loadSavedPostRefs(context).map { it.postId }.toSet()
            savedLoading = false
            hydratePostStats(fetched)
        }.onFailure {
            val cacheById = posts.associateBy { it.postId }
            savedPosts = refs.sortedByDescending { it.savedAtMs }.mapNotNull { cacheById[it.postId] }
            savedLoading = false
        }
    }

    suspend fun reloadFeed() {
        feedError = ""
        val followingOnly = filterMode == PostFilterMode.FOLLOWING
        val cached = SocialFeedService.getCachedFeedPosts(followingOnly)
        if (!cached.isNullOrEmpty() && posts.isEmpty()) {
            posts = cached
            loading = false
        } else if (posts.isEmpty()) {
            loading = true
        }
        val res = SocialFeedService.fetchFeedPosts(
            context = context,
            followingOnly = followingOnly,
            myIsPrivate = currentProfile.isPrivate
        )
        res.onSuccess { fetched ->
            SocialFeedService.cacheFeedPosts(followingOnly, fetched)
            posts = fetched
            loading = false
            hydratePostStats(fetched)
        }.onFailure { err ->
            loading = false
            feedError = err.message ?: "Akış yüklenemedi"
            Toast.makeText(context, feedError, Toast.LENGTH_SHORT).show()
        }
    }

    var activeBan by remember { mutableStateOf<BanStatusRecord?>(SafetyAndModerationService.getCachedActiveBan(context)) }
    var reportingPost by remember { mutableStateOf<SocialPostData?>(null) }

    LaunchedEffect(accountSessionNonce) {
        if (accountSessionNonce > 0) {
            SocialFeedService.clearSessionCaches()
            posts = emptyList()
            savedPosts = emptyList()
            likeCounts.clear()
            likedByMe.clear()
            commentCounts.clear()
        }
        savedPostIds = SocialFeedService.loadSavedPostRefs(context).map { it.postId }.toSet()
        activeBan = SafetyAndModerationService.fetchMyBanStatus(context)
    }

    LaunchedEffect(filterMode == PostFilterMode.FOLLOWING, accountSessionNonce) {
        reloadFeed()
    }

    LaunchedEffect(filterMode, accountSessionNonce) {
        if (filterMode == PostFilterMode.SAVED) {
            reloadSavedPosts()
        }
    }

    val displayedPosts = remember(posts, savedPosts, savedPostIds, filterMode) {
        when (filterMode) {
            PostFilterMode.ALL, PostFilterMode.FOLLOWING -> posts
            PostFilterMode.SAVED -> savedPosts.filter { it.postId in savedPostIds }
            PostFilterMode.OUTFIT -> posts.filter { it.postKind == SocialPostKind.OUTFIT.key }
            PostFilterMode.NEW_PIECE -> posts.filter { it.postKind == SocialPostKind.NEW_PIECE.key }
            PostFilterMode.LOOK -> posts.filter { it.postKind == SocialPostKind.LOOK.key }
            PostFilterMode.VIDEO -> posts.filter { it.mediaType == "video" }
        }
    }

    zoomAvatarTarget?.let { req ->
        AvatarZoomDialog(
            avatarBase64 = req.avatarBase64,
            displayName = req.displayName,
            username = req.username,
            uid = req.uid,
            onDismiss = { zoomAvatarTarget = null }
        )
    }

    usernameGateReason?.let { reason ->
        UsernameRequiredDialog(
            myProfile = currentProfile,
            allItems = items,
            allOutfits = outfits,
            reasonText = reason,
            onSaved = { saved ->
                currentProfile = saved
                onProfileUpdated(saved)
            },
            onDismiss = { usernameGateReason = null }
        )
    }

    if (showCreateDialog) {
        CreatePostDialog(
            items = items,
            myProfile = currentProfile,
            onOpenProfileSetup = {
                showCreateDialog = false
                onOpenProfile()
            },
            onCreated = { created ->
                posts = listOf(created) + posts
                commentCounts[created.postId] = 0
                showCreateDialog = false
                Toast.makeText(context, localizedText(lang, "Gönderi paylaşıldı!", "Post published!"), Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    activeCommentsPost?.let { post ->
        val resolvedComments = SocialFeedService.resolveCommentCount(post.commentCount, commentCounts[post.postId])
        PostCommentsDialog(
            post = post,
            myProfile = currentProfile,
            allItems = items,
            allOutfits = outfits,
            initialLikeCount = likeCounts[post.postId] ?: 0,
            initialLiked = likedByMe[post.postId] == true,
            initialCommentCount = resolvedComments,
            onLikeStateChanged = { cnt, liked ->
                likeCounts[post.postId] = cnt
                likedByMe[post.postId] = liked
            },
            onCommentCountChanged = { cnt ->
                commentCounts[post.postId] = cnt.coerceAtLeast(0)
            },
            onProfileUpdated = { saved ->
                currentProfile = saved
                onProfileUpdated(saved)
            },
            onOpenProfileUid = { uid ->
                activeCommentsPost = null
                onOpenOtherProfile(uid)
            },
            onDismiss = { activeCommentsPost = null }
        )
    }

    editingCaptionPost?.let { post ->
        var capDraft by remember(post.postId) { mutableStateOf(post.caption) }
        var savingCap by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!savingCap) editingCaptionPost = null },
            containerColor = DressKitStyle.cardSurface(),
            title = { Text(localizedText(lang, "Yazıyı Düzenle (${post.editRemainingMinutes()} dk kaldı)", "Edit Caption"), color = primaryInk) },
            text = {
                OutlinedTextField(
                    value = capDraft,
                    onValueChange = { capDraft = it.take(800) },
                    minLines = 3,
                    maxLines = 6,
                    label = { Text(localizedText(lang, "Açıklama", "Caption")) },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        savingCap = true
                        scope.launch {
                            SocialFeedService.editPostCaption(context, post, capDraft).onSuccess { updated ->
                                posts = posts.map { if (it.postId == updated.postId) updated else it }
                                savedPosts = savedPosts.map { if (it.postId == updated.postId) updated else it }
                                editingCaptionPost = null
                                Toast.makeText(context, localizedText(lang, "Yazı güncellendi", "Caption updated"), Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "Düzenlenemedi", Toast.LENGTH_SHORT).show()
                            }
                            savingCap = false
                        }
                    },
                    enabled = !savingCap,
                    colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg())
                ) { Text(localizedText(lang, "Kaydet", "Save")) }
            },
            dismissButton = {
                TextButton(onClick = { if (!savingCap) editingCaptionPost = null }) {
                    Text(strings.close, color = primaryInk)
                }
            }
        )
    }

    reportingPost?.let { repPost ->
        ReportContentDialog(
            lang = lang,
            targetType = if (repPost.isPrivatePost) "private_post" else "post",
            targetId = repPost.postId,
            targetOwnerUid = repPost.ownerUid,
            targetOwnerUsername = repPost.ownerUsername,
            snapshotText = repPost.caption.ifBlank { repPost.attachedItemName },
            onReported = {
                posts = posts.filterNot { it.postId == repPost.postId }
                savedPosts = savedPosts.filterNot { it.postId == repPost.postId }
            },
            onBlocked = { blockedUid ->
                posts = posts.filterNot { it.ownerUid == blockedUid }
                savedPosts = savedPosts.filterNot { it.ownerUid == blockedUid }
            },
            onDismiss = { reportingPost = null }
        )
    }

    photoLightbox?.let { req ->
        ZoomablePhotoLightboxDialog(
            photos = req.photos,
            initialIndex = req.initialIndex,
            onDismiss = { photoLightbox = null }
        )
    }

    val responsive = DressKitStyle.responsive()
    val feedColumnMaxWidth = responsive.socialFeedMaxWidth
    val colLimitMod = if (feedColumnMaxWidth != Dp.Unspecified) {
        Modifier.widthIn(max = feedColumnMaxWidth)
    } else {
        Modifier
    }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .then(colLimitMod)
                .fillMaxSize()
                .padding(horizontal = if (responsive.isDesktopLayout) 16.dp else responsive.horizontalPadding)
        ) {
            Spacer(modifier = Modifier.height(if (responsive.isDesktopLayout) 22.dp else 14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    WinterTitleWithSantaHat(
                        title = strings.tabSocial,
                        style = MaterialTheme.typography.displaySmall,
                        color = primaryInk
                    )
                    Text(
                        text = localizedText(lang, "Kombinler, yeni parçalar & stil akışı", "Outfits, new pieces & style stream"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = secondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = DressKitStyle.secondarySurface(),
                        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                        modifier = Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onOpenDiscover)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Outlined.Search, contentDescription = null, tint = primaryInk, modifier = Modifier.size(16.dp))
                            Text(localizedText(lang, "Keşfet", "Discover"), color = primaryInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    ActivityHeartIconButton(
                        unreadCount = pendingRequestsCount + unreadActivityCount,
                        onClick = onOpenActivity
                    )
                    ChatInboxIconButton(
                        unreadCount = unreadDmCount,
                        onClick = onOpenDmInbox
                    )
                    ProfileIconButton(
                        avatarBase64 = profileAvatarBase64,
                        pendingCount = pendingRequestsCount,
                        onClick = onOpenProfile
                    )
                }
            }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .consumeRemainingHorizontalScroll()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PostFilterMode.entries.forEach { mode ->
                FilterChipPill(
                    label = localizedText(lang, mode.labelTr, mode.labelEn),
                    selected = filterMode == mode,
                    onClick = { filterMode = mode }
                )
            }
            IconButton(
                onClick = {
                    scope.launch {
                        if (filterMode == PostFilterMode.SAVED) reloadSavedPosts() else reloadFeed()
                    }
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Yenile", tint = secondaryInk, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        val isActiveLoading = if (filterMode == PostFilterMode.SAVED) savedLoading else loading
        if (activeBan != null) {
            BanStatusBannerCard(
                ban = activeBan,
                lang = lang,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .clipToBounds()
        ) {
            if (isActiveLoading && displayedPosts.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = DressKitStyle.accentColor())
                }
            } else if (filterMode != PostFilterMode.SAVED && feedError.isNotEmpty() && displayedPosts.isEmpty()) {
                Text(feedError, color = secondaryInk, modifier = Modifier.padding(16.dp))
            } else if (displayedPosts.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = DressKitStyle.cardSurface(),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (filterMode == PostFilterMode.SAVED) {
                            Icon(
                                imageVector = Icons.Outlined.BookmarkBorder,
                                contentDescription = null,
                                tint = secondaryInk,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = localizedText(lang, "Henüz kaydettiğin bir gönderi yok", "No saved posts yet"),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = primaryInk
                            )
                            Text(
                                text = localizedText(
                                    lang,
                                    "Beğendiğin kombin ve gönderileri yer imi ikonuyla kaydedip buradan kolayca bulabilirsin.",
                                    "Tap the bookmark icon on posts to save and revisit them here."
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryInk
                            )
                        } else {
                            Text(
                                text = localizedText(lang, "Bu akışta henüz gönderi yok", "No posts in this feed yet"),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = primaryInk
                            )
                            Text(
                                text = localizedText(lang, "İlk kombini, fotoğrafı veya videoyu sen paylaş!", "Share the first outfit, look, photo or video!"),
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryInk
                            )
                            Button(
                                onClick = {
                                    if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                                        usernameGateReason = localizedText(lang, "Gönderi paylaşmak için önce kullanıcı adı oluşturmalısın.", "Create a username before posting.")
                                    } else {
                                        showCreateDialog = true
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg())
                            ) {
                                Text(localizedText(lang, "İlk Gönderini Paylaş", "Share First Post"), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .bouncyOverscroll(),
                    contentPadding = PaddingValues(
                        bottom = if (responsive.isDesktopLayout) responsive.desktopBottomClearance else responsive.bottomClearanceWithFab
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(displayedPosts, key = { it.postId }) { post ->
                        SocialPostCard(
                            post = post,
                            isMine = post.ownerUid == myUid || post.ownerUid == AnalyticsService.getCurrentUid(context),
                            likeCount = likeCounts[post.postId] ?: 0,
                            likeCountLoaded = likeCounts.containsKey(post.postId),
                            isLiked = likedByMe[post.postId] == true,
                            isSaved = post.postId in savedPostIds,
                            commentCount = SocialFeedService.resolveCommentCount(post.commentCount, commentCounts[post.postId]),
                            commentCountLoaded = commentCounts.containsKey(post.postId) || post.commentCount > 0,
                            onOpenAuthor = { onOpenOtherProfile(post.ownerUid) },
                            onOpenProfileUid = onOpenOtherProfile,
                            onZoomAvatar = {
                                zoomAvatarTarget = AvatarZoomRequest(
                                    uid = post.ownerUid,
                                    avatarBase64 = post.ownerAvatar,
                                    displayName = post.ownerDisplayName,
                                    username = post.ownerUsername
                                )
                            },
                            onToggleLike = {
                                if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                                    usernameGateReason = localizedText(lang, "Beğenmek için önce kullanıcı adı oluşturmalısın.", "Create a username before liking posts.")
                                    return@SocialPostCard
                                }
                                val wasLiked = likedByMe[post.postId] == true
                                val prevCnt = likeCounts[post.postId] ?: 0
                                val nextCnt = (prevCnt + if (wasLiked) -1 else 1).coerceAtLeast(0)
                                likedByMe[post.postId] = !wasLiked
                                likeCounts[post.postId] = nextCnt
                                SocialFeedService.cachePostLikeState(post.postId, nextCnt, !wasLiked)
                                scope.launch {
                                    SocialFeedService.togglePostLike(context, currentProfile, post).onFailure { err ->
                                        likedByMe[post.postId] = wasLiked
                                        likeCounts[post.postId] = prevCnt
                                        SocialFeedService.cachePostLikeState(post.postId, prevCnt, wasLiked)
                                        if (err.message?.startsWith("USERNAME_REQUIRED:") == true) {
                                            usernameGateReason = localizedText(lang, "Beğenmek için önce kullanıcı adı oluşturmalısın.", "Create a username before liking posts.")
                                        }
                                    }
                                }
                            },
                            onOpenComments = { activeCommentsPost = post },
                            onSharePost = {
                                clipboard.setText(AnnotatedString(post.shareUrl))
                                Toast.makeText(context, localizedText(lang, "Gönderi linki kopyalandı", "Post link copied"), Toast.LENGTH_SHORT).show()
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, post.shareUrl)
                                }
                                runCatching { context.startActivity(Intent.createChooser(sendIntent, "Paylaş")) }
                            },
                            onToggleSave = {
                                val (updatedRefs, savedNow) = SocialFeedService.toggleSavedPost(context, post)
                                savedPostIds = updatedRefs.map { it.postId }.toSet()
                                savedPosts = if (savedNow) {
                                    listOf(post) + savedPosts.filterNot { it.postId == post.postId }
                                } else {
                                    savedPosts.filterNot { it.postId == post.postId }
                                }
                                Toast.makeText(
                                    context,
                                    if (savedNow) localizedText(lang, "Gönderi kaydedildi", "Post saved")
                                    else localizedText(lang, "Kaydedilenlerden çıkarıldı", "Removed from saved"),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onReplyInDm = {
                                if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                                    usernameGateReason = localizedText(lang, "Özel mesajla yanıtlamak için önce kullanıcı adı oluşturmalısın.", "Create a username before replying in chat.")
                                } else {
                                    onReplyPostInDm(post)
                                }
                            },
                            onForwardInDm = {
                                if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                                    usernameGateReason = localizedText(lang, "Sohbette göndermek için önce kullanıcı adı oluşturmalısın.", "Create a username before sharing in chat.")
                                } else {
                                    onForwardPostInDm(post)
                                }
                            },
                            onEditCaption = { editingCaptionPost = post },
                            onReportPost = {
                                if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                                    usernameGateReason = localizedText(lang, "Şikayet göndermek için önce kullanıcı adı oluşturmalısın.", "Create a username before submitting a report.")
                                } else {
                                    reportingPost = post
                                }
                            },
                            onDeletePost = {
                                scope.launch {
                                    SocialFeedService.deletePost(context, post).onSuccess {
                                        posts = posts.filterNot { it.postId == post.postId }
                                        savedPosts = savedPosts.filterNot { it.postId == post.postId }
                                        savedPostIds = SocialFeedService.removeSavedPostRef(context, post.postId).map { it.postId }.toSet()
                                        Toast.makeText(context, localizedText(lang, "Gönderi silindi", "Post deleted"), Toast.LENGTH_SHORT).show()
                                    }.onFailure {
                                        Toast.makeText(context, it.message ?: "Silinemedi", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onInspectPhoto = { photoIdx ->
                                photoLightbox = PhotoLightboxRequest(photos = post.photos, initialIndex = photoIdx)
                            },
                            onImportAttachedPiece = { asWishlist ->
                                val previewPhoto = post.photos.firstOrNull().orEmpty().ifBlank { post.posterBase64 }
                                scope.launch {
                                    SocialProfileService.importRemoteGarmentLocally(
                                        context = context,
                                        repository = repository,
                                        name = post.attachedItemName,
                                        categoryStr = post.attachedCategory,
                                        subCategoryStr = "",
                                        styleTagStr = "CASUAL",
                                        seasonStrs = listOf("ALL"),
                                        colorStrs = listOf("BLACK"),
                                        notes = "@${post.ownerUsername.ifBlank { post.ownerDisplayName }} gönderisinden eklendi",
                                        priceText = post.attachedPriceText,
                                        productUrl = post.attachedProductUrl,
                                        photosBase64 = listOfNotNull(previewPhoto.takeIf { it.startsWith("data:image/") }),
                                        asWishlist = asWishlist
                                    )
                                    Toast.makeText(
                                        context,
                                        if (asWishlist) localizedText(lang, "İstek listene eklendi", "Added to wishlist")
                                        else localizedText(lang, "Dolabına eklendi", "Added to closet"),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                    }
                }
            }
        }
        }

        // Floating "+ Paylaş" FAB hidden on Desktop layout where sidebar holds "+ Paylaş" CTA (1:1 with Web)
        if (!responsive.isDesktopLayout) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 92.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable {
                        if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                            usernameGateReason = localizedText(lang, "Gönderi paylaşmak için önce kullanıcı adı oluşturmalısın.", "Create a username before posting.")
                        } else {
                            showCreateDialog = true
                        }
                    },
                shape = RoundedCornerShape(999.dp),
                color = DressKitStyle.buttonBg(),
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, tint = DressKitStyle.buttonFg(), modifier = Modifier.size(19.dp))
                    Text(
                        text = localizedText(lang, "Paylaş", "Post"),
                        color = DressKitStyle.buttonFg(),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SocialPostCard(
    post: SocialPostData,
    isMine: Boolean,
    likeCount: Int,
    isLiked: Boolean,
    isSaved: Boolean = false,
    commentCount: Int = post.commentCount,
    likeCountLoaded: Boolean = true,
    commentCountLoaded: Boolean = true,
    onOpenAuthor: () -> Unit,
    onOpenProfileUid: (String) -> Unit = {},
    onZoomAvatar: () -> Unit = {},
    onToggleLike: () -> Unit,
    onOpenComments: () -> Unit,
    onSharePost: () -> Unit,
    onToggleSave: () -> Unit = {},
    onReplyInDm: () -> Unit = {},
    onForwardInDm: () -> Unit = {},
    onEditCaption: () -> Unit,
    onReportPost: () -> Unit = {},
    onDeletePost: () -> Unit,
    onInspectPhoto: (Int) -> Unit,
    onImportAttachedPiece: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val authorLabel = post.ownerDisplayName.ifBlank { post.ownerUsername.ifBlank { "Dolabım Kullanıcısı" } }
    var menuExpanded by remember { mutableStateOf(false) }
    var showLikers by remember(post.postId) { mutableStateOf(false) }
    if (showLikers) {
        PostLikersDialog(
            postId = post.postId,
            onOpenProfileUid = { uid ->
                showLikers = false
                onOpenProfileUid(uid)
            },
            onDismiss = { showLikers = false }
        )
    }

    var playingVideoFile by remember { mutableStateOf<File?>(null) }
    var loadingVideo by remember { mutableStateOf(false) }
    var videoError by remember { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = DressKitStyle.cardSurface(),
        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .combinedClickable(
                                onClick = onOpenAuthor,
                                onLongClick = onZoomAvatar
                            )
                    ) {
                        UserAvatarCircle(avatarBase64 = post.ownerAvatar, displayName = authorLabel, size = 38.dp)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onOpenAuthor)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(authorLabel, color = primaryInk, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (post.isPrivatePost) {
                                Icon(Icons.Outlined.Lock, contentDescription = "Takipçilere Özel", tint = secondaryInk, modifier = Modifier.size(13.dp))
                            }
                        }
                        Text(
                            text = buildString {
                                if (post.ownerUsername.isNotBlank()) append("@${post.ownerUsername} · ")
                                append(fmtSocialRel(post.createdAtMs))
                                if (post.editedAtMs > 0L) append(" · düzenlendi")
                            },
                            color = secondaryInk,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = DressKitStyle.secondarySurface()
                    ) {
                        Text(
                            text = SocialPostKind.fromKey(post.postKind).display(lang),
                            color = primaryInk,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = PwaMoreVertIcon,
                                contentDescription = localizedText(lang, "İşlemler", "Actions"),
                                tint = secondaryInk,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        val postMenuItems = buildList {
                            if (!isMine) {
                                add(
                                    SocialOverflowMenuItem(
                                        label = localizedText(lang, "Özel Sohbetten Yanıtla", "Reply in Chat"),
                                        icon = PwaReplyIcon,
                                        onClick = onReplyInDm
                                    )
                                )
                            }
                            add(
                                SocialOverflowMenuItem(
                                    label = localizedText(lang, "Sohbette Gönder", "Send in Chat"),
                                    icon = PwaSendIcon,
                                    onClick = onForwardInDm
                                )
                            )
                            if (!isMine) {
                                add(
                                    SocialOverflowMenuItem(
                                        label = localizedText(lang, "Şikayet Et", "Report"),
                                        icon = PwaFlagIcon,
                                        isDanger = true,
                                        onClick = onReportPost
                                    )
                                )
                            }
                            if (isMine) {
                                val canEdit = post.canEditCaption()
                                add(
                                    SocialOverflowMenuItem(
                                        label = if (canEdit) {
                                            localizedText(lang, "Yazıyı Düzenle (${post.editRemainingMinutes()} dk)", "Edit Caption")
                                        } else {
                                            localizedText(lang, "Düzenleme süresi doldu (15 dk)", "Edit expired (15m)")
                                        },
                                        icon = PwaEditIcon,
                                        enabled = canEdit,
                                        onClick = onEditCaption
                                    )
                                )
                                add(
                                    SocialOverflowMenuItem(
                                        label = localizedText(lang, "Gönderiyi Sil", "Delete Post"),
                                        icon = PwaDeleteOutlineIcon,
                                        isDanger = true,
                                        onClick = onDeletePost
                                    )
                                )
                            }
                        }
                        SocialOverflowMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            items = postMenuItems
                        )
                    }
                }
            }

            val isTabletMedia = DressKitStyle.responsive().sizeClass != AppWindowSizeClass.COMPACT
            if (post.mediaType == "photo" && post.photos.isNotEmpty()) {
                val firstPhotoUrl = post.photos[0]
                val firstPhotoBmp = remember(firstPhotoUrl) {
                    SocialProfileService.decodeDataUrlToBitmap(firstPhotoUrl)?.asImageBitmap()
                }
                val mediaSpec = remember(firstPhotoBmp, isTabletMedia) {
                    resolveSocialPostMediaLayout(
                        bitmapWidth = firstPhotoBmp?.width ?: 0,
                        bitmapHeight = firstPhotoBmp?.height ?: 0,
                        isTablet = isTabletMedia
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .boundedSocialMediaHeight(
                            aspectRatio = mediaSpec.aspectRatio,
                            minHeight = mediaSpec.minHeightDp.dp,
                            maxHeight = mediaSpec.maxHeightDp.dp
                        )
                        .clip(RoundedCornerShape(14.dp))
                        .clipToBounds()
                        .background(DressKitStyle.secondarySurface()),
                    contentAlignment = Alignment.Center
                ) {
                    if (post.photos.size == 1) {
                        if (firstPhotoBmp != null) {
                            Image(
                                bitmap = firstPhotoBmp,
                                contentDescription = null,
                                contentScale = if (mediaSpec.useFitScale) ContentScale.Fit else ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clipToBounds()
                                    .clickable { onInspectPhoto(0) }
                            )
                        }
                    } else {
                        val photoPager = rememberPagerState(pageCount = { post.photos.size })
                        BalancedHorizontalPager(
                            state = photoPager,
                            modifier = Modifier
                                .fillMaxSize()
                                .clipToBounds()
                                .consumeRemainingHorizontalScroll()
                        ) { page ->
                            val url = post.photos[page]
                            val bmp = remember(url) { SocialProfileService.decodeDataUrlToBitmap(url)?.asImageBitmap() }
                            if (bmp != null) {
                                val pageSpec = remember(bmp, isTabletMedia) {
                                    resolveSocialPostMediaLayout(bmp.width, bmp.height, isTabletMedia)
                                }
                                Image(
                                    bitmap = bmp,
                                    contentDescription = null,
                                    contentScale = if (pageSpec.useFitScale) ContentScale.Fit else ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clipToBounds()
                                        .clickable { onInspectPhoto(page) }
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Black.copy(alpha = 0.62f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "${photoPager.currentPage + 1}/${post.photos.size}",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            } else if (post.mediaType == "video") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isTabletMedia) 380.dp else 280.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clipToBounds()
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    val vFile = playingVideoFile
                    if (vFile != null && vFile.exists()) {
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    setVideoPath(vFile.absolutePath)
                                    val mc = MediaController(ctx)
                                    mc.setAnchorView(this)
                                    setMediaController(mc)
                                    setOnPreparedListener { mp ->
                                        mp.isLooping = true
                                        start()
                                    }
                                }
                            },
                            onRelease = { runCatching { it.stopPlayback() } },
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.6f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .clickable { playingVideoFile = null }
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Videoyu durdur", tint = Color.White, modifier = Modifier.padding(6.dp).size(16.dp))
                        }
                    } else {
                        val posterBmp = remember(post.posterBase64) {
                            if (post.posterBase64.isNotBlank()) SocialProfileService.decodeDataUrlToBitmap(post.posterBase64)?.asImageBitmap()
                            else null
                        }
                        if (posterBmp != null) {
                            Image(
                                bitmap = posterBmp,
                                contentDescription = null,
                                contentScale = if (isTabletMedia) ContentScale.Fit else ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clipToBounds()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.34f))
                                .clickable(enabled = !loadingVideo) {
                                    loadingVideo = true
                                    videoError = ""
                                    scope.launch {
                                        SocialFeedService.loadPostVideoFile(context, post).onSuccess {
                                            playingVideoFile = it
                                        }.onFailure {
                                            videoError = it.message ?: "Video yüklenemedi"
                                        }
                                        loadingVideo = false
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (loadingVideo) {
                                CircularProgressIndicator(color = Color.White)
                            } else {
                                Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.65f)) {
                                    Icon(Icons.Outlined.PlayArrow, contentDescription = "Oynat", tint = Color.White, modifier = Modifier.padding(14.dp).size(32.dp))
                                }
                            }
                        }
                        if (post.videoDurationSec > 0) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.Black.copy(alpha = 0.68f),
                                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp)
                            ) {
                                Text("${post.videoDurationSec} sn", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                        }
                    }
                }
                if (videoError.isNotBlank()) {
                    Text(videoError, color = Color(0xFFF43F5E), fontSize = 11.sp)
                }
            }

            if (post.caption.isNotBlank()) {
                Text(post.caption, color = primaryInk, style = MaterialTheme.typography.bodyMedium)
            }

            if (post.attachedItemName.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = DressKitStyle.secondarySurface(),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.Checkroom, contentDescription = null, tint = DressKitStyle.accentColor(), modifier = Modifier.size(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(post.attachedItemName, color = primaryInk, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (post.attachedPriceText.isNotBlank()) {
                                Text(post.attachedPriceText, color = secondaryInk, fontSize = 11.sp)
                            }
                        }
                        TextButton(onClick = { onImportAttachedPiece(true) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                            Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, tint = DressKitStyle.accentColor(), modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(localizedText(lang, "İstek", "Save"), color = DressKitStyle.accentColor(), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier.combinedClickable(
                            role = Role.Button,
                            onClick = onToggleLike,
                            onLongClickLabel = localizedText(lang, "Beğenenler", "Likes"),
                            onLongClick = { showLikers = true }
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = localizedText(lang, "Beğen", "Like"),
                            tint = if (isLiked) Color(0xFFF43F5E) else primaryInk,
                            modifier = Modifier.size(21.dp)
                        )
                        if (!likeCountLoaded) {
                            StatCountSkeleton(width = 18.dp, height = 13.dp)
                        } else {
                            Text("$likeCount", color = primaryInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Row(
                        modifier = Modifier.clickable(role = Role.Button, onClick = onOpenComments),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Outlined.ChatBubbleOutline,
                            contentDescription = localizedText(lang, "Yorumlar", "Comments"),
                            tint = primaryInk,
                            modifier = Modifier.size(20.dp)
                        )
                        if (!commentCountLoaded) {
                            StatCountSkeleton(width = 18.dp, height = 13.dp)
                        } else {
                            Text(
                                text = "${commentCount.coerceAtLeast(0)}",
                                color = primaryInk,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(onClick = onSharePost, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Share, contentDescription = localizedText(lang, "Paylaş", "Share"), tint = secondaryInk, modifier = Modifier.size(19.dp))
                    }
                    val bookmarkScale by animateFloatAsState(
                        targetValue = if (isSaved) 1.12f else 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "bookmark_pop"
                    )
                    IconButton(onClick = onToggleSave, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = if (isSaved) localizedText(lang, "Kaydedilenlerden çıkar", "Remove from saved") else localizedText(lang, "Kaydet", "Save post"),
                            tint = if (isSaved) DressKitStyle.accentColor() else secondaryInk,
                            modifier = Modifier
                                .size(19.dp)
                                .graphicsLayer {
                                    scaleX = bookmarkScale
                                    scaleY = bookmarkScale
                                }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PostLikersDialog(
    postId: String,
    onOpenProfileUid: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    var result by remember(postId) { mutableStateOf<Result<List<PostLiker>>?>(null) }
    LaunchedEffect(postId) { result = SocialFeedService.fetchPostLikers(context, postId) }
    val people = result?.getOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DressKitStyle.cardSurface(),
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(localizedText(lang, "Beğenenler", "Likes"), color = primaryInk, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        },
        text = {
            when {
                result == null -> Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = DressKitStyle.accentColor(), strokeWidth = 2.dp)
                }
                people == null -> Text(localizedText(lang, "Beğenenler yüklenemedi.", "Could not load likes."), color = secondaryInk)
                people.isEmpty() -> Text(localizedText(lang, "Henüz beğeni yok.", "No likes yet."), color = secondaryInk)
                else -> LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(people, key = { it.uid }) { person ->
                        val name = person.displayName.ifBlank {
                            person.username.ifBlank { localizedText(lang, "Kullanıcı", "User") }
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    if (person.uid.isNotBlank()) onOpenProfileUid(person.uid)
                                }
                                .padding(vertical = 4.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            UserAvatarCircle(person.avatarBase64, name, size = 36.dp)
                            Column(Modifier.weight(1f)) {
                                Text(name, color = primaryInk, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (person.username.isNotBlank()) {
                                    Text("@${person.username}", color = secondaryInk, fontSize = 12.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(localizedText(lang, "Kapat", "Close")) } }
    )
}

@Composable
fun CreatePostDialog(
    items: List<ClothingItem>,
    myProfile: LocalProfileConfig,
    onOpenProfileSetup: () -> Unit,
    onCreated: (SocialPostData) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()

    var kind by remember { mutableStateOf(SocialPostKind.OUTFIT) }
    var caption by remember { mutableStateOf("") }
    var photoDataUrls by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedVideoFile by remember { mutableStateOf<File?>(null) }
    var attachedItem by remember { mutableStateOf<ClothingItem?>(null) }
    var showWardrobePicker by remember { mutableStateOf(false) }
    var editingPhotoIdx by remember { mutableStateOf<Int?>(null) }
    var publishing by remember { mutableStateOf(false) }
    var publishStatusText by remember { mutableStateOf<String?>(null) }
    var showGuidelinesGate by remember { mutableStateOf(false) }
    var captureUri by remember { mutableStateOf<Uri?>(null) }

    val publishNow: () -> Unit = {
        val mType = when {
            selectedVideoFile != null -> "video"
            photoDataUrls.isNotEmpty() -> "photo"
            else -> "text"
        }
        if (mType == "text" && caption.trim().isEmpty()) {
            Toast.makeText(context, "Yazı, fotoğraf veya video eklemelisin", Toast.LENGTH_SHORT).show()
        } else {
            publishing = true
            publishStatusText = null
            scope.launch {
                SocialFeedService.createPost(
                    context = context,
                    myProfile = myProfile,
                    postKind = kind.key,
                    caption = caption,
                    mediaType = mType,
                    photoDataUrls = photoDataUrls,
                    videoFile = selectedVideoFile,
                    attachedItem = attachedItem,
                    lang = lang,
                    onStatus = { status -> scope.launch { publishStatusText = status } }
                ).onSuccess { created ->
                    publishing = false
                    publishStatusText = null
                    onCreated(created)
                }.onFailure { err ->
                    publishing = false
                    publishStatusText = null
                    Toast.makeText(context, err.message ?: "Paylaşılamadı", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    if (showGuidelinesGate) {
        CommunityGuidelinesConsentDialog(
            lang = lang,
            onAccepted = {
                showGuidelinesGate = false
                publishNow()
            },
            onDismiss = { showGuidelinesGate = false }
        )
    }
    var videoCaptureFile by remember { mutableStateOf<File?>(null) }
    var pendingCaptureIsVideo by remember { mutableStateOf(false) }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = captureUri
        if (ok && uri != null) {
            scope.launch {
                val url = withContext(Dispatchers.IO) { readUriAsJpegDataUrl(context, uri) }
                if (url != null) {
                    selectedVideoFile = null
                    photoDataUrls = (photoDataUrls + url).take(4)
                } else {
                    Toast.makeText(context, localizedText(lang, "Görsel açılamadı", "Could not open image"), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val galleryPhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    uris.take(4).mapNotNull { readUriAsJpegDataUrl(context, it) }
                }
                if (decoded.isNotEmpty()) {
                    selectedVideoFile = null
                    photoDataUrls = (photoDataUrls + decoded).take(4)
                } else {
                    Toast.makeText(context, localizedText(lang, "Görsel açılamadı", "Could not open image"), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val videoRecordLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        val f = videoCaptureFile
        if (ok && f != null && f.exists() && f.length() > 0L) {
            photoDataUrls = emptyList()
            selectedVideoFile = f
            kind = SocialPostKind.VIDEO
        }
    }

    fun launchPostCapture(isVideo: Boolean) {
        runCatching {
            val dir = File(context.cacheDir, "social_captures").apply { mkdirs() }
            if (isVideo) {
                val f = File(dir, "vid_${System.currentTimeMillis()}.mp4")
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                videoCaptureFile = f
                videoRecordLauncher.launch(uri)
            } else {
                val f = File(dir, "cam_${System.currentTimeMillis()}.jpg")
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                captureUri = uri
                cameraLauncher.launch(uri)
            }
        }.onFailure {
            Toast.makeText(context, localizedText(lang, "Kamera başlatılamadı", "Could not start camera"), Toast.LENGTH_SHORT).show()
        }
    }

    val postCameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            launchPostCapture(pendingCaptureIsVideo)
        } else {
            Toast.makeText(context, localizedText(lang, "Kamera izni gerekli", "Camera permission required"), Toast.LENGTH_SHORT).show()
        }
    }

    val videoPickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val copied = withContext(Dispatchers.IO) { copyVideoUriToTemp(context, uri) }
                if (copied == null) {
                    Toast.makeText(context, "Video çok büyük (maks 7.5 MB) veya okunamadı", Toast.LENGTH_SHORT).show()
                } else {
                    photoDataUrls = emptyList()
                    selectedVideoFile = copied
                    kind = SocialPostKind.VIDEO
                }
            }
        }
    }

    editingPhotoIdx?.let { idx ->
        val src = photoDataUrls.getOrNull(idx)
        if (src != null) {
            PostPhotoEditorDialog(
                sourceDataUrl = src,
                onSaveEdited = { edited ->
                    photoDataUrls = photoDataUrls.toMutableList().apply { set(idx, edited) }
                    editingPhotoIdx = null
                },
                onDismiss = { editingPhotoIdx = null }
            )
        }
    }

    if (showWardrobePicker) {
        AlertDialog(
            onDismissRequest = { showWardrobePicker = false },
            containerColor = DressKitStyle.cardSurface(),
            title = { Text(localizedText(lang, "Dolabından Parça Ekle", "Attach Garment"), color = primaryInk) },
            text = {
                Column(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items.take(40).forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = DressKitStyle.secondarySurface(),
                            modifier = Modifier.fillMaxWidth().clickable {
                                attachedItem = item
                                showWardrobePicker = false
                            }
                        ) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(item.name.ifBlank { item.subCategory.label }, color = primaryInk, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (item.priceText.isNotBlank()) Text(item.priceText, color = secondaryInk, fontSize = 11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWardrobePicker = false }) { Text("Kapat", color = primaryInk) }
            }
        )
    }

    Dialog(
        onDismissRequest = { if (!publishing) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = DressKitStyle.canvasBg()
        ) {
            Column(modifier = Modifier.fillMaxSize().imePadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(localizedText(lang, "Yeni Gönderi", "New Post"), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = primaryInk)
                    IconButton(onClick = { if (!publishing) onDismiss() }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Kapat", tint = primaryInk)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (myProfile.username.isBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = DressKitStyle.secondarySurface(),
                            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                            modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenProfileSetup)
                        ) {
                            Text(
                                text = localizedText(lang, "Kullanıcı adın yok — dokunup profilini & fotoğrafını ayarla.", "No username set — tap to configure profile."),
                                color = DressKitStyle.accentColor(),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Text(localizedText(lang, "Gönderi Türü", "Post Type"), color = secondaryInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SocialPostKind.entries.forEach { k ->
                            FilterChipPill(
                                label = k.display(lang),
                                selected = kind == k,
                                onClick = { kind = k }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = caption,
                        onValueChange = { caption = it.take(800) },
                        minLines = 3,
                        maxLines = 6,
                        label = { Text(localizedText(lang, "Kombinin veya parçan hakkında yaz...", "Write about your outfit or piece...")) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                    launchPostCapture(false)
                                } else {
                                    pendingCaptureIsVideo = false
                                    postCameraPermLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(localizedText(lang, "Foto Çek", "Camera"), fontSize = 11.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { galleryPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(localizedText(lang, "Galeri", "Gallery"), fontSize = 11.sp, maxLines = 1)
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                    launchPostCapture(true)
                                } else {
                                    pendingCaptureIsVideo = true
                                    postCameraPermLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Outlined.Videocam, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(localizedText(lang, "Video Çek", "Record Video"), fontSize = 11.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { videoPickLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Outlined.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(localizedText(lang, "Video Yükle", "Upload Video"), fontSize = 11.sp, maxLines = 1)
                        }
                    }

                    if (photoDataUrls.isNotEmpty()) {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            photoDataUrls.forEachIndexed { idx, dataUrl ->
                                val bmp = remember(dataUrl) { SocialProfileService.decodeDataUrlToBitmap(dataUrl)?.asImageBitmap() }
                                Surface(shape = RoundedCornerShape(12.dp), color = DressKitStyle.cardSurface(), border = BorderStroke(1.dp, DressKitStyle.borderColor())) {
                                    Column(modifier = Modifier.width(120.dp).padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(8.dp))
                                            )
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(
                                                text = localizedText(lang, "Düzenle", "Edit"),
                                                color = DressKitStyle.accentColor(),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.clickable { editingPhotoIdx = idx }
                                            )
                                            Text(
                                                text = localizedText(lang, "Kaldır", "Remove"),
                                                color = Color(0xFFF43F5E),
                                                fontSize = 11.sp,
                                                modifier = Modifier.clickable {
                                                    photoDataUrls = photoDataUrls.filterIndexed { i, _ -> i != idx }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    selectedVideoFile?.let { vf ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = DressKitStyle.cardSurface(),
                            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Video hazır (${(vf.length() / 1024L)} KB)", color = primaryInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                IconButton(onClick = { selectedVideoFile = null }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Kaldır", tint = Color(0xFFF43F5E), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { showWardrobePicker = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Checkroom, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = attachedItem?.let { "Ekli Parça: ${it.name.ifBlank { it.subCategory.label }}" }
                                ?: localizedText(lang, "Dolabımdan Kıyafet Ekle (Opsiyonel)", "Attach Garment (Optional)"),
                            fontSize = 12.sp
                        )
                    }
                    if (attachedItem != null) {
                        TextButton(onClick = { attachedItem = null }) {
                            Text("Ekli kıyafeti kaldır", color = Color(0xFFF43F5E), fontSize = 11.sp)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = DressKitStyle.secondarySurface(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (myProfile.isPrivate) localizedText(lang, "Hesabın gizli: Bu gönderiyi yalnızca onayladığın takipçilerin görebilir.", "Private account: Only accepted followers can view this post.")
                            else localizedText(lang, "Hesabın herkese açık: Tüm kullanıcılar görebilir.", "Public account: Visible to everyone."),
                            color = secondaryInk,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Box(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Button(
                        onClick = {
                            if (!SafetyAndModerationService.hasAcceptedCommunityGuidelinesLocally(context)) {
                                showGuidelinesGate = true
                                return@Button
                            }
                            publishNow()
                        },
                        enabled = !publishing,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg())
                    ) {
                        if (publishing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = DressKitStyle.buttonFg())
                            if (!publishStatusText.isNullOrBlank()) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(publishStatusText!!, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            }
                        } else {
                            Text(localizedText(lang, "Paylaş", "Publish"), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PostPhotoEditorDialog(
    sourceDataUrl: String,
    onSaveEdited: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val lang = LocalAppLanguage.current
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()

    var rotDeg by remember { mutableIntStateOf(0) }
    var aspectMode by remember { mutableStateOf("orig") } // "orig" | "1:1" | "4:5" | "16:9"
    var filterPreset by remember { mutableStateOf(PostPhotoFilterPreset.ORIGINAL) }

    val baseBitmap = remember(sourceDataUrl) { SocialProfileService.decodeDataUrlToBitmap(sourceDataUrl) }
    val androidMatrix = remember(filterPreset) { buildFilterColorMatrix(filterPreset) }
    val composeFilter = remember(androidMatrix) { ColorFilter.colorMatrix(ComposeColorMatrix(androidMatrix.array)) }
    val transformedBmp = remember(baseBitmap, rotDeg, aspectMode) {
        if (baseBitmap == null) null else applyRotateAndAspect(baseBitmap, rotDeg, aspectMode)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = DressKitStyle.canvasBg()
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(localizedText(lang, "Fotoğraf Düzenleyici", "Photo Editor"), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = primaryInk)
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, contentDescription = "Kapat", tint = primaryInk) }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    transformedBmp?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            colorFilter = composeFilter,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { rotDeg = (rotDeg + 90) % 360 }) {
                        Icon(Icons.AutoMirrored.Outlined.RotateRight, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("90°", fontSize = 12.sp)
                    }
                    listOf("orig" to "Orijinal", "1:1" to "1:1", "4:5" to "4:5", "16:9" to "16:9").forEach { (key, lbl) ->
                        FilterChipPill(label = lbl, selected = aspectMode == key, onClick = { aspectMode = key })
                    }
                }

                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PostPhotoFilterPreset.entries.forEach { f ->
                        FilterChipPill(
                            label = localizedText(lang, f.labelTr, f.labelEn),
                            selected = filterPreset == f,
                            onClick = { filterPreset = f }
                        )
                    }
                }

                Button(
                    onClick = {
                        val bmp = transformedBmp ?: return@Button
                        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(out)
                        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(androidMatrix) }
                        canvas.drawBitmap(bmp, 0f, 0f, paint)
                        val baos = ByteArrayOutputStream()
                        out.compress(Bitmap.CompressFormat.JPEG, 90, baos)
                        out.recycle()
                        val dataUrl = "data:image/jpeg;base64,${Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)}"
                        onSaveEdited(dataUrl)
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg())
                ) {
                    Text(localizedText(lang, "Düzenlemeyi Uygula", "Apply Edits"), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
internal const val COMMENTS_DIALOG_SOFT_INPUT_MODE = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE

internal data class SocialPostMediaLayoutSpec(
    val aspectRatio: Float,
    val minHeightDp: Int,
    val maxHeightDp: Int,
    val useFitScale: Boolean
)

internal fun resolveBoundedSocialMediaHeightPx(
    widthPx: Int,
    aspectRatio: Float,
    minHeightPx: Int,
    maxHeightPx: Int
): Int {
    val safeMin = minHeightPx.coerceAtLeast(0)
    val safeMax = maxHeightPx.coerceAtLeast(safeMin)
    if (widthPx <= 0 || !aspectRatio.isFinite() || aspectRatio <= 0f) {
        return safeMin
    }
    val idealHeightPx = (widthPx.toFloat() / aspectRatio).roundToInt()
    return idealHeightPx.coerceIn(safeMin, safeMax)
}

private fun Modifier.boundedSocialMediaHeight(
    aspectRatio: Float,
    minHeight: Dp,
    maxHeight: Dp
): Modifier = this.layout { measurable, constraints ->
    val targetWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
    val minPx = minHeight.roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
    val maxPx = maxHeight.roundToPx().coerceIn(minPx, constraints.maxHeight)
    val targetHeight = resolveBoundedSocialMediaHeightPx(
        widthPx = targetWidth,
        aspectRatio = aspectRatio,
        minHeightPx = minPx,
        maxHeightPx = maxPx
    )
    val childConstraints = Constraints.fixed(
        width = targetWidth.coerceAtLeast(0),
        height = targetHeight.coerceAtLeast(0)
    )
    val placeable = measurable.measure(childConstraints)
    layout(placeable.width, placeable.height) {
        placeable.placeRelative(0, 0)
    }
}

internal fun resolveSocialPostMediaLayout(
    bitmapWidth: Int,
    bitmapHeight: Int,
    isTablet: Boolean
): SocialPostMediaLayoutSpec {
    val rawRatio = if (bitmapWidth > 0 && bitmapHeight > 0) {
        bitmapWidth.toFloat() / bitmapHeight.toFloat()
    } else {
        1f
    }
    val clampedRatio = rawRatio.coerceIn(0.75f, 1.6f)
    val minH = if (isTablet) 240 else 210
    val maxH = if (isTablet) 520 else 420
    val useFit = isTablet || rawRatio < 0.72f || rawRatio > 1.65f
    return SocialPostMediaLayoutSpec(
        aspectRatio = clampedRatio,
        minHeightDp = minH,
        maxHeightDp = maxH,
        useFitScale = useFit
    )
}

internal data class CommentsKeyboardLayoutMetrics(
    val isKeyboardVisible: Boolean,
    val topPaddingPx: Int,
    val composerBottomPaddingPx: Int,
    val effectiveImeBottomPx: Int
)

internal fun resolveCommentsKeyboardLayoutMetrics(
    composeImeBottomPx: Int,
    dialogRootImeBottomPx: Int,
    activityRootImeBottomPx: Int,
    composeNavBottomPx: Int,
    dialogRootNavBottomPx: Int,
    activityRootNavBottomPx: Int,
    statusTopPx: Int,
    dialogTopOnScreenPx: Int,
    dialogBottomOnScreenPx: Int,
    hostBottomOnScreenPx: Int,
    visibleBottomOnScreenPx: Int,
    keyboardExtraBottomPx: Int,
    restExtraBottomPx: Int,
    imeDetectionThresholdPx: Int
): CommentsKeyboardLayoutMetrics {
    val safeTopOnScreen = dialogTopOnScreenPx.coerceAtLeast(0)
    val topPaddingPx = (statusTopPx.coerceAtLeast(0) - safeTopOnScreen).coerceAtLeast(0)

    val hasScreenCoords = dialogBottomOnScreenPx > 0 && hostBottomOnScreenPx > 0
    val dialogBottomAboveHostPx = if (hasScreenCoords) {
        (hostBottomOnScreenPx - dialogBottomOnScreenPx).coerceAtLeast(0)
    } else {
        0
    }
    val dialogOverflowBelowHostPx = if (hasScreenCoords) {
        (dialogBottomOnScreenPx - hostBottomOnScreenPx).coerceAtLeast(0)
    } else {
        0
    }
    val visibleObscuredBottomPx = if (dialogBottomOnScreenPx > 0 && visibleBottomOnScreenPx > 0) {
        (dialogBottomOnScreenPx - visibleBottomOnScreenPx).coerceAtLeast(0)
    } else {
        0
    }

    val safeComposeIme = composeImeBottomPx.coerceAtLeast(0)
    val rootImeRaw = maxOf(
        dialogRootImeBottomPx.coerceAtLeast(0),
        activityRootImeBottomPx.coerceAtLeast(0)
    )
    // Convert root IME into dialogView's own bottom coordinate space (never subtracting status bar).
    val rootImeInDialogSpacePx = (rootImeRaw - dialogBottomAboveHostPx).coerceAtLeast(0)
    val threshold = imeDetectionThresholdPx.coerceAtLeast(1)

    val isKeyboardVisible = safeComposeIme > 0 ||
        rootImeRaw > 0 ||
        visibleObscuredBottomPx >= threshold ||
        dialogBottomAboveHostPx >= threshold

    val effectiveImeBottomPx = if (isKeyboardVisible) {
        maxOf(
            safeComposeIme,
            rootImeInDialogSpacePx,
            visibleObscuredBottomPx,
            dialogOverflowBelowHostPx
        )
    } else {
        0
    }

    val activityNavInDialogSpacePx = (activityRootNavBottomPx.coerceAtLeast(0) - dialogBottomAboveHostPx).coerceAtLeast(0)
    val restNavBottomPx = maxOf(
        composeNavBottomPx.coerceAtLeast(0),
        dialogRootNavBottomPx.coerceAtLeast(0),
        activityNavInDialogSpacePx,
        visibleObscuredBottomPx,
        dialogOverflowBelowHostPx
    )

    val composerBottomPaddingPx = if (isKeyboardVisible) {
        effectiveImeBottomPx + keyboardExtraBottomPx.coerceAtLeast(0)
    } else {
        restNavBottomPx + restExtraBottomPx.coerceAtLeast(0)
    }
    return CommentsKeyboardLayoutMetrics(
        isKeyboardVisible = isKeyboardVisible,
        topPaddingPx = topPaddingPx,
        composerBottomPaddingPx = composerBottomPaddingPx,
        effectiveImeBottomPx = effectiveImeBottomPx
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PostCommentsDialog(
    post: SocialPostData,
    myProfile: LocalProfileConfig,
    allItems: List<ClothingItem> = emptyList(),
    allOutfits: List<Outfit> = emptyList(),
    initialLikeCount: Int = 0,
    initialLiked: Boolean = false,
    initialCommentCount: Int = post.commentCount,
    onLikeStateChanged: (Int, Boolean) -> Unit = { _, _ -> },
    onCommentCountChanged: (Int) -> Unit = {},
    onProfileUpdated: (LocalProfileConfig) -> Unit = {},
    onOpenProfileUid: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val myUid = remember { AnalyticsService.getCurrentUid(context) }

    var currentProfile by remember(myProfile) { mutableStateOf(myProfile) }
    var zoomAvatarTarget by remember { mutableStateOf<AvatarZoomRequest?>(null) }
    var showUsernameGate by remember { mutableStateOf(false) }
    var usernameGateReason by remember { mutableStateOf("") }
    var pendingLikeCommentAfterUsername by remember { mutableStateOf<PostCommentData?>(null) }
    var comments by remember { mutableStateOf<List<PostCommentData>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var textInput by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<CommentReplyTarget?>(null) }
    val expandedThreads = remember(post.postId) { mutableStateMapOf<String, Boolean>() }
    val commentLikes = remember(post.postId) {
        mutableStateMapOf<String, CommentLikeState>().apply {
            SocialFeedService.getCachedPostCommentLikes(post.postId)?.let { putAll(it) }
        }
    }
    val locallyMutatedCommentIds = remember(post.postId) { mutableSetOf<String>() }
    val likePopTriggers = remember(post.postId) { mutableStateMapOf<String, Int>() }
    var highlightedCommentId by remember { mutableStateOf<String?>(null) }
    var mediaType by remember { mutableStateOf("none") } // "none" | "image" | "gif"
    var mediaBase64 by remember { mutableStateOf("") }
    var mediaUrl by remember { mutableStateOf("") }
    var showGifDrawer by remember { mutableStateOf(false) }
    var externalGifInput by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var captureUri by remember { mutableStateOf<Uri?>(null) }
    var inspectLightbox by remember { mutableStateOf<PhotoLightboxRequest?>(null) }
    var sheetDragY by remember { mutableFloatStateOf(0f) }
    var postLikeCount by remember(post.postId) { mutableIntStateOf(initialLikeCount.coerceAtLeast(0)) }
    var postLiked by remember(post.postId) { mutableStateOf(initialLiked) }
    var displayedCommentCount by remember(post.postId) { mutableIntStateOf(initialCommentCount.coerceAtLeast(0)) }
    var togglingLike by remember { mutableStateOf(false) }
    var sortMode by remember(post.postId) { mutableStateOf(CommentSortMode.NEWEST) }
    var commentPin by remember(post.postId) { mutableStateOf<CommentPinData?>(null) }
    var pinPickerTarget by remember(post.postId) { mutableStateOf<PostCommentData?>(null) }
    var pinningBusy by remember(post.postId) { mutableStateOf(false) }
    var pinClockMs by remember(post.postId) { mutableStateOf(System.currentTimeMillis()) }
    var freshTopCommentIds by remember(post.postId) { mutableStateOf<List<String>>(emptyList()) }
    val isPostOwner = myUid.isNotBlank() && post.ownerUid == myUid

    val density = LocalDensity.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val commentFocusRequester = remember { FocusRequester() }
    val commentsListState = rememberLazyListState()
    val dismissComments = {
        keyboardController?.hide()
        onDismiss()
    }
    val hostActivity = remember(context) {
        var c: Context = context
        while (c is ContextWrapper) {
            if (c is Activity) break
            c = c.baseContext
        }
        c as? Activity
    }
    val dismissDragThresholdPx = with(density) { 88.dp.toPx() }
    val postAuthorLabel = post.ownerUsername.takeIf { it.isNotBlank() }?.let { "@$it" }
        ?: post.ownerDisplayName.ifBlank { localizedText(lang, "Kullanıcı", "User") }
    val postAuthorDisplay = post.ownerDisplayName.ifBlank { postAuthorLabel }
    val postCoverSrc = remember(post.postId, post.photos, post.posterBase64) {
        post.photos.firstOrNull().orEmpty().ifBlank { post.posterBase64 }
    }

    inspectLightbox?.let { req ->
        ZoomablePhotoLightboxDialog(
            photos = req.photos,
            initialIndex = req.initialIndex,
            onDismiss = { inspectLightbox = null }
        )
    }

    zoomAvatarTarget?.let { req ->
        AvatarZoomDialog(
            avatarBase64 = req.avatarBase64,
            displayName = req.displayName,
            username = req.username,
            uid = req.uid,
            onDismiss = { zoomAvatarTarget = null }
        )
    }

    val executeCommentLikeToggle: (PostCommentData, LocalProfileConfig) -> Unit = { targetComment, activeProfile ->
        val cid = targetComment.commentId
        val activeUid = AnalyticsService.getCurrentUid(context)
        val startGen = SocialFeedService.getCommentLikeSessionGeneration()
        if (SocialFeedService.acquireCommentLikeLock(activeUid, cid)) {
            val prev = commentLikes[cid] ?: CommentLikeState()
            val optimistic = SocialFeedService.applyOptimisticCommentLike(prev)
            commentLikes[cid] = optimistic
            locallyMutatedCommentIds.add(cid)
            SocialFeedService.updateCachedCommentLike(post.postId, cid, optimistic)
            if (optimistic.likedByMe) {
                likePopTriggers[cid] = (likePopTriggers[cid] ?: 0) + 1
            }
            scope.launch {
                try {
                    SocialFeedService.setCommentLike(
                        context = context,
                        myProfile = activeProfile,
                        post = post,
                        comment = targetComment,
                        desiredLiked = optimistic.likedByMe
                    ).onFailure { err ->
                        val sameSession = startGen == SocialFeedService.getCommentLikeSessionGeneration()
                        if (sameSession && comments.any { it.commentId == cid }) {
                            commentLikes[cid] = prev
                            SocialFeedService.updateCachedCommentLike(post.postId, cid, prev)
                        }
                        if (err.message?.startsWith("USERNAME_REQUIRED:") == true) {
                            pendingLikeCommentAfterUsername = targetComment
                            usernameGateReason = localizedText(
                                lang,
                                "Yorum beğenmek için önce kullanıcı adı oluşturmalısın.",
                                "Create a username before liking comments."
                            )
                            showUsernameGate = true
                        } else if (sameSession) {
                            Toast.makeText(
                                context,
                                localizedText(
                                    lang,
                                    if (optimistic.likedByMe) "Yorum beğenilemedi. Lütfen tekrar dene." else "Beğeni kaldırılamadı. Lütfen tekrar dene.",
                                    if (optimistic.likedByMe) "Could not like comment. Please try again." else "Could not remove like. Please try again."
                                ),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                } finally {
                    SocialFeedService.releaseCommentLikeLock(activeUid, cid)
                }
            }
        }
    }

    if (showUsernameGate) {
        UsernameRequiredDialog(
            myProfile = currentProfile,
            allItems = allItems,
            allOutfits = allOutfits,
            reasonText = usernameGateReason.ifBlank {
                localizedText(lang, "Yorum yapmak için önce kullanıcı adı oluşturmalısın.", "Create a username before commenting.")
            },
            onSaved = { saved ->
                currentProfile = saved
                onProfileUpdated(saved)
                val pending = pendingLikeCommentAfterUsername
                pendingLikeCommentAfterUsername = null
                if (pending != null && SocialProfileService.isValidUsername(saved.username)) {
                    executeCommentLikeToggle(pending, saved)
                }
            },
            onDismiss = {
                pendingLikeCommentAfterUsername = null
                showUsernameGate = false
            }
        )
    }

    val gifPresets = remember { AnimatedGifGenerator.presets }

    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = captureUri
        if (ok && uri != null) {
            scope.launch {
                val url = withContext(Dispatchers.IO) { readUriAsJpegDataUrl(context, uri) }
                if (url != null) {
                    mediaType = "image"
                    mediaBase64 = url
                    mediaUrl = ""
                    showGifDrawer = false
                } else {
                    Toast.makeText(context, localizedText(lang, "Görsel açılamadı", "Could not open image"), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun launchCommentCamera() {
        runCatching {
            val f = File(File(context.cacheDir, "social_captures").apply { mkdirs() }, "c_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
            captureUri = uri
            camLauncher.launch(uri)
        }.onFailure {
            Toast.makeText(context, localizedText(lang, "Kamera başlatılamadı", "Could not start camera"), Toast.LENGTH_SHORT).show()
        }
    }

    val commentCamPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            launchCommentCamera()
        } else {
            Toast.makeText(context, localizedText(lang, "Kamera izni gerekli", "Camera permission required"), Toast.LENGTH_SHORT).show()
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val (mType, dataUrl) = withContext(Dispatchers.IO) { readCommentGalleryMedia(context, uri) }
                if (dataUrl != null) {
                    mediaType = mType
                    mediaBase64 = dataUrl
                    mediaUrl = ""
                    showGifDrawer = false
                } else {
                    Toast.makeText(context, "Görsel/GIF boyutu çok büyük veya desteklenmiyor", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LaunchedEffect(post.postId) {
        while (true) {
            delay(30_000L)
            pinClockMs = System.currentTimeMillis()
        }
    }

    LaunchedEffect(post.postId) {
        loading = true
        val fetchGen = SocialFeedService.getCommentLikeSessionGeneration()
        coroutineScope {
            val commentsDef = async { SocialFeedService.fetchComments(context, post) }
            val postLikeDef = async { SocialFeedService.fetchPostLikeState(context, post.postId) }
            val commentLikesDef = async { SocialFeedService.fetchPostCommentLikes(context, post.postId) }
            val commentPinDef = async { SocialFeedService.fetchCommentPin(context, post) }

            commentsDef.await().onSuccess {
                comments = it
                displayedCommentCount = it.size
                onCommentCountChanged(it.size)
            }
            postLikeDef.await().onSuccess { (cnt, liked) ->
                postLikeCount = cnt
                postLiked = liked
                onLikeStateChanged(cnt, liked)
            }
            commentPinDef.await().onSuccess { fetchedPin ->
                commentPin = fetchedPin
                pinClockMs = System.currentTimeMillis()
            }
            commentLikesDef.await().onSuccess { fetchedMap ->
                if (fetchGen != SocialFeedService.getCommentLikeSessionGeneration()) return@onSuccess
                val activeUid = AnalyticsService.getCurrentUid(context)
                val validIds = comments.map { it.commentId }.toHashSet()
                val staleKeys = commentLikes.keys.filter {
                    it !in validIds && !SocialFeedService.isCommentLikeInFlight(activeUid, it)
                }
                staleKeys.forEach { commentLikes.remove(it) }
                for (c in comments) {
                    val cid = c.commentId
                    if (SocialFeedService.isCommentLikeInFlight(activeUid, cid) || cid in locallyMutatedCommentIds) continue
                    commentLikes[cid] = fetchedMap[cid] ?: CommentLikeState()
                }
            }
        }
        loading = false
    }

    LaunchedEffect(highlightedCommentId) {
        if (highlightedCommentId != null) {
            delay(1400L)
            highlightedCommentId = null
        }
    }

    val activeCommentPin = remember(commentPin, comments, pinClockMs) {
        val pin = commentPin ?: return@remember null
        if (!PinTimeUtils.isPinActive(pin, pinClockMs)) return@remember null
        if (comments.none { it.commentId == pin.commentId }) return@remember null
        pin
    }
    val likeCountsMap = commentLikes.mapValues { it.value.count }
    val commentThreads = SocialFeedService.buildSortedCommentThreads(
        comments = comments,
        sortMode = sortMode,
        likeCountsByCommentId = likeCountsMap,
        activePinnedCommentId = activeCommentPin?.commentId,
        freshTopCommentIds = freshTopCommentIds
    )
    val resolveMentionUid: (String) -> String? = { mention ->
        val clean = mention.removePrefix("@").trim()
        if (clean.isBlank()) {
            null
        } else if (post.ownerUsername.equals(clean, ignoreCase = true) && post.ownerUid.isNotBlank()) {
            post.ownerUid
        } else {
            comments.firstOrNull { it.authorUsername.equals(clean, ignoreCase = true) }?.authorUid
        }
    }
    val selectReplyTarget: (PostCommentData) -> Unit = { targetComment ->
        replyTarget = CommentReplyTarget(
            commentId = targetComment.commentId,
            rootCommentId = SocialFeedService.resolveRootCommentId(targetComment),
            authorUid = targetComment.authorUid,
            authorUsername = targetComment.authorUsername,
            authorDisplayName = targetComment.authorDisplayName,
            previewText = SocialFeedService.formatReplyPreviewSnippet(targetComment, lang == AppLanguage.TR)
        )
        commentFocusRequester.requestFocus()
        keyboardController?.show()
    }
    val toggleCommentLikeItem: (PostCommentData) -> Unit = { targetComment ->
        if (!SocialProfileService.isValidUsername(currentProfile.username)) {
            pendingLikeCommentAfterUsername = targetComment
            usernameGateReason = localizedText(
                lang,
                "Yorum beğenmek için önce kullanıcı adı oluşturmalısın.",
                "Create a username before liking comments."
            )
            showUsernameGate = true
        } else {
            executeCommentLikeToggle(targetComment, currentProfile)
        }
    }
    var reportingComment by remember { mutableStateOf<PostCommentData?>(null) }
    var showCommentGuidelinesGate by remember { mutableStateOf(false) }

    reportingComment?.let { repCm ->
        ReportContentDialog(
            lang = lang,
            targetType = "comment",
            targetId = repCm.commentId,
            targetOwnerUid = repCm.authorUid,
            targetOwnerUsername = repCm.authorUsername,
            snapshotText = repCm.text,
            onReported = {
                comments = comments.filterNot { it.commentId == repCm.commentId }
                displayedCommentCount = SocialFeedService.adjustCommentCount(displayedCommentCount, -1)
                onCommentCountChanged(displayedCommentCount)
            },
            onBlocked = { blockedUid ->
                comments = comments.filterNot { it.authorUid == blockedUid }
                onCommentCountChanged(comments.size)
            },
            onDismiss = { reportingComment = null }
        )
    }

    val submitCommentNow: () -> Unit = {
        sending = true
        val activeReply = replyTarget
        scope.launch {
            SocialFeedService.addComment(
                context = context,
                myProfile = currentProfile,
                post = post,
                text = textInput,
                mediaType = mediaType,
                mediaBase64 = mediaBase64,
                mediaUrl = mediaUrl,
                replyToCommentId = activeReply?.rootCommentId.orEmpty(),
                replyToAuthorUid = activeReply?.authorUid.orEmpty(),
                replyToUsername = activeReply?.authorUsername.orEmpty(),
                lang = lang,
                onStatus = { status -> scope.launch { Toast.makeText(context, status, Toast.LENGTH_SHORT).show() } }
            ).onSuccess { created ->
                val nextComments = comments + created
                comments = nextComments
                commentLikes[created.commentId] = CommentLikeState()
                val nextFreshIds = if (created.parentCommentId.isBlank() && sortMode == CommentSortMode.POPULAR) {
                    freshTopCommentIds + created.commentId
                } else {
                    freshTopCommentIds
                }
                freshTopCommentIds = nextFreshIds
                if (created.parentCommentId.isNotBlank()) {
                    expandedThreads[created.parentCommentId] = true
                }
                highlightedCommentId = created.commentId
                displayedCommentCount = SocialFeedService.adjustCommentCount(displayedCommentCount, +1)
                onCommentCountChanged(displayedCommentCount)
                textInput = ""
                replyTarget = null
                mediaType = "none"
                mediaBase64 = ""
                mediaUrl = ""
                val nextActivePinId = activeCommentPin?.commentId
                val nextThreads = SocialFeedService.buildSortedCommentThreads(
                    comments = nextComments,
                    sortMode = sortMode,
                    likeCountsByCommentId = commentLikes.mapValues { it.value.count },
                    activePinnedCommentId = nextActivePinId,
                    freshTopCommentIds = nextFreshIds
                )
                val targetIdx = if (created.parentCommentId.isNotBlank()) {
                    nextThreads.indexOfFirst { it.parent.commentId == created.parentCommentId }
                        .takeIf { it >= 0 } ?: 0
                } else {
                    nextThreads.indexOfFirst { it.parent.commentId == created.commentId }
                        .takeIf { it >= 0 } ?: 0
                }
                if (targetIdx >= 0 && nextThreads.isNotEmpty()) {
                    commentsListState.animateScrollToItem(targetIdx)
                }
            }.onFailure { err ->
                if (err.message?.startsWith("USERNAME_REQUIRED:") == true) showUsernameGate = true
                else Toast.makeText(context, err.message ?: "Gönderilemedi", Toast.LENGTH_SHORT).show()
            }
            sending = false
        }
    }

    if (showCommentGuidelinesGate) {
        CommunityGuidelinesConsentDialog(
            lang = lang,
            onAccepted = {
                showCommentGuidelinesGate = false
                submitCommentNow()
            },
            onDismiss = { showCommentGuidelinesGate = false }
        )
    }

    val deleteCommentItem: (PostCommentData) -> Unit = { targetComment ->
        scope.launch {
            SocialFeedService.deleteComment(context, post, targetComment.commentId).onSuccess {
                val wasPinnedByOwner = isPostOwner && commentPin?.commentId == targetComment.commentId
                comments = comments.filterNot { it.commentId == targetComment.commentId }
                freshTopCommentIds = freshTopCommentIds.filterNot { it == targetComment.commentId }
                commentLikes.remove(targetComment.commentId)
                likePopTriggers.remove(targetComment.commentId)
                if (wasPinnedByOwner) {
                    commentPin = null
                    launch { SocialFeedService.unpinComment(context, post) }
                }
                if (replyTarget?.commentId == targetComment.commentId || replyTarget?.rootCommentId == targetComment.commentId) {
                    replyTarget = null
                }
                displayedCommentCount = SocialFeedService.adjustCommentCount(displayedCommentCount, -1)
                onCommentCountChanged(displayedCommentCount)
            }
        }
    }

    val unpinCommentAction: () -> Unit = {
        if (isPostOwner && !pinningBusy) {
            pinningBusy = true
            scope.launch {
                SocialFeedService.unpinComment(context, post).onSuccess {
                    commentPin = null
                    Toast.makeText(
                        context,
                        localizedText(lang, "Sabitleme kaldırıldı", "Comment unpinned"),
                        Toast.LENGTH_SHORT
                    ).show()
                }.onFailure { err ->
                    Toast.makeText(
                        context,
                        err.message ?: localizedText(lang, "Sabitleme kaldırılamadı", "Could not unpin"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                pinningBusy = false
            }
        }
    }

    pinPickerTarget?.let { target ->
        val previewAuthor = target.authorUsername.takeIf { it.isNotBlank() }?.let { "@$it" }
            ?: target.authorDisplayName.ifBlank { localizedText(lang, "Kullanıcı", "User") }
        val previewBody = target.text.trim().ifBlank {
            SocialFeedService.formatReplyPreviewSnippet(target, lang == AppLanguage.TR)
        }
        val replacingExisting = activeCommentPin != null && activeCommentPin.commentId != target.commentId
        val initialDurKey = if (activeCommentPin?.commentId == target.commentId) {
            activeCommentPin.durationKey
        } else {
            PinDurationOption.PERMANENT.key
        }
        PinDurationPickerDialog(
            title = localizedText(lang, "Yorumu Sabitle", "Pin Comment"),
            previewAuthor = previewAuthor,
            previewText = previewBody,
            infoNote = if (replacingExisting) {
                localizedText(lang, "Mevcut sabitlenmiş yorumun yerini alacak.", "This will replace the currently pinned comment.")
            } else null,
            initialDurationKey = initialDurKey,
            busy = pinningBusy,
            lang = lang,
            onConfirm = { durKey ->
                if (pinningBusy) return@PinDurationPickerDialog
                pinningBusy = true
                scope.launch {
                    SocialFeedService.pinComment(context, post, target.commentId, durKey)
                        .onSuccess { savedPin ->
                            commentPin = savedPin
                            pinClockMs = System.currentTimeMillis()
                            pinPickerTarget = null
                            Toast.makeText(
                                context,
                                localizedText(lang, "Yorum sabitlendi", "Comment pinned"),
                                Toast.LENGTH_SHORT
                            ).show()
                            runCatching { commentsListState.animateScrollToItem(0) }
                        }
                        .onFailure { err ->
                            Toast.makeText(
                                context,
                                err.message ?: localizedText(lang, "Yorum sabitlenemedi", "Could not pin comment"),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    pinningBusy = false
                }
            },
            onDismiss = { if (!pinningBusy) pinPickerTarget = null }
        )
    }

    Dialog(
        onDismissRequest = dismissComments,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val dialogView = LocalView.current
        val responsiveComments = DressKitStyle.responsive()
        val isTabletComments = responsiveComments.sizeClass != AppWindowSizeClass.COMPACT
        var dialogRootImeBottomPx by remember { mutableIntStateOf(0) }
        var activityRootImeBottomPx by remember { mutableIntStateOf(0) }
        var liveRootStatusTopPx by remember { mutableIntStateOf(0) }
        var dialogRootNavBottomPx by remember { mutableIntStateOf(0) }
        var activityRootNavBottomPx by remember { mutableIntStateOf(0) }
        var dialogTopOnScreenPx by remember { mutableIntStateOf(0) }
        var dialogBottomOnScreenPx by remember { mutableIntStateOf(0) }
        var hostBottomOnScreenPx by remember { mutableIntStateOf(0) }
        var visibleBottomOnScreenPx by remember { mutableIntStateOf(0) }

        SideEffect {
            (dialogView.parent as? DialogWindowProvider)?.window?.let { win ->
                WindowCompat.setDecorFitsSystemWindows(win, false)
                win.setSoftInputMode(COMMENTS_DIALOG_SOFT_INPUT_MODE)
                win.setGravity(Gravity.TOP or Gravity.START)
                win.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    win.attributes = win.attributes.apply {
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                win.setDimAmount(0f)
            }
        }

        val composeStatusTopPx = WindowInsets.statusBars.getTop(density)
        val composeNavBottomPx = maxOf(
            WindowInsets.navigationBars.getBottom(density),
            WindowInsets.mandatorySystemGestures.getBottom(density)
        )
        val composeImeBottomPx = WindowInsets.ime.getBottom(density)

        val syncDialogWindowMetrics: () -> Unit = remember(dialogView, hostActivity) {
            val bottomSystemTypes = WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.mandatorySystemGestures() or
                WindowInsetsCompat.Type.tappableElement() or
                WindowInsetsCompat.Type.displayCutout()
            val topSystemTypes = WindowInsetsCompat.Type.statusBars() or
                WindowInsetsCompat.Type.displayCutout()
            val dialogLoc = IntArray(2)
            val hostLoc = IntArray(2)
            val visibleRect = Rect()
            return@remember {
                val dialogInsets = ViewCompat.getRootWindowInsets(dialogView)
                val hostDecor = hostActivity?.window?.decorView
                val activityInsets = hostDecor?.let { ViewCompat.getRootWindowInsets(it) }
                dialogRootImeBottomPx = dialogInsets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
                activityRootImeBottomPx = activityInsets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
                liveRootStatusTopPx = maxOf(
                    dialogInsets?.getInsets(topSystemTypes)?.top ?: 0,
                    activityInsets?.getInsets(topSystemTypes)?.top ?: 0
                )
                dialogRootNavBottomPx = dialogInsets?.getInsets(bottomSystemTypes)?.bottom ?: 0
                activityRootNavBottomPx = activityInsets?.getInsets(bottomSystemTypes)?.bottom ?: 0

                if (dialogView.isAttachedToWindow && dialogView.height > 0) {
                    dialogView.getLocationOnScreen(dialogLoc)
                    dialogTopOnScreenPx = dialogLoc[1]
                    dialogBottomOnScreenPx = dialogLoc[1] + dialogView.height
                    dialogView.getWindowVisibleDisplayFrame(visibleRect)
                    visibleBottomOnScreenPx = visibleRect.bottom
                }
                if (hostDecor != null && hostDecor.isAttachedToWindow && hostDecor.height > 0) {
                    hostDecor.getLocationOnScreen(hostLoc)
                    hostBottomOnScreenPx = hostLoc[1] + hostDecor.height
                }
            }
        }

        DisposableEffect(dialogView, hostActivity, syncDialogWindowMetrics) {
            val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { syncDialogWindowMetrics() }
            syncDialogWindowMetrics()
            dialogView.post { syncDialogWindowMetrics() }
            ViewCompat.requestApplyInsets(dialogView)
            dialogView.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
            onDispose {
                if (dialogView.viewTreeObserver.isAlive) {
                    dialogView.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
                }
            }
        }

        LaunchedEffect(composeImeBottomPx, composeNavBottomPx, composeStatusTopPx) {
            syncDialogWindowMetrics()
        }

        val keyboardMetrics = resolveCommentsKeyboardLayoutMetrics(
            composeImeBottomPx = composeImeBottomPx,
            dialogRootImeBottomPx = dialogRootImeBottomPx,
            activityRootImeBottomPx = activityRootImeBottomPx,
            composeNavBottomPx = composeNavBottomPx,
            dialogRootNavBottomPx = dialogRootNavBottomPx,
            activityRootNavBottomPx = activityRootNavBottomPx,
            statusTopPx = maxOf(composeStatusTopPx, liveRootStatusTopPx),
            dialogTopOnScreenPx = dialogTopOnScreenPx,
            dialogBottomOnScreenPx = dialogBottomOnScreenPx,
            hostBottomOnScreenPx = hostBottomOnScreenPx,
            visibleBottomOnScreenPx = visibleBottomOnScreenPx,
            keyboardExtraBottomPx = with(density) { 12.dp.roundToPx() },
            restExtraBottomPx = with(density) { 16.dp.roundToPx() },
            imeDetectionThresholdPx = with(density) { 110.dp.roundToPx() }
        )
        val effectiveTopPad = with(density) { keyboardMetrics.topPaddingPx.toDp() }
        val isKeyboardVisible = keyboardMetrics.isKeyboardVisible
        val effectiveComposerBottomPad = with(density) { keyboardMetrics.composerBottomPaddingPx.toDp() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.66f)),
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                modifier = Modifier
                    .then(if (isTabletComments) Modifier.widthIn(max = 720.dp) else Modifier)
                    .fillMaxSize()
                    .padding(top = effectiveTopPad)
            ) {
                // Top Post Preview (~37% when keyboard closed; compact 56dp strip when keyboard open)
                if (isKeyboardVisible) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = DressKitStyle.cardSurface(),
                        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val compactBmp = remember(postCoverSrc) {
                                postCoverSrc.takeIf { it.isNotBlank() }?.let {
                                    SocialProfileService.decodeDataUrlToBitmap(it)?.asImageBitmap()
                                }
                            }
                            if (compactBmp != null) {
                                Image(
                                    bitmap = compactBmp,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(DressKitStyle.secondarySurface())
                                        .clickable {
                                            val list = if (post.photos.isNotEmpty()) post.photos else listOf(postCoverSrc)
                                            inspectLightbox = PhotoLightboxRequest(photos = list, initialIndex = 0)
                                        }
                                )
                            } else {
                                UserAvatarCircle(
                                    avatarBase64 = post.ownerAvatar,
                                    displayName = postAuthorDisplay,
                                    size = 36.dp
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onOpenProfileUid(post.ownerUid) },
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Text(
                                    text = postAuthorLabel,
                                    color = primaryInk,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = post.caption.ifBlank {
                                        localizedText(lang, "Gönderiye yorum yapıyorsun", "Commenting on this post")
                                    },
                                    color = secondaryInk,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.37f)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = DressKitStyle.cardSurface(),
                            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { onOpenProfileUid(post.ownerUid) },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        UserAvatarCircle(
                                            avatarBase64 = post.ownerAvatar,
                                            displayName = postAuthorDisplay,
                                            size = 30.dp
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = postAuthorDisplay,
                                                color = primaryInk,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (post.ownerUsername.isNotBlank()) {
                                                    "@${post.ownerUsername} · ${fmtSocialRel(post.createdAtMs)}"
                                                } else {
                                                    fmtSocialRel(post.createdAtMs)
                                                },
                                                color = secondaryInk,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .clickable {
                                                    if (togglingLike) return@clickable
                                                    if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                                                        usernameGateReason = localizedText(
                                                            lang,
                                                            "Gönderi beğenmek için önce kullanıcı adı oluşturmalısın.",
                                                            "Create a username before liking posts."
                                                        )
                                                        showUsernameGate = true
                                                        return@clickable
                                                    }
                                                    togglingLike = true
                                                    scope.launch {
                                                        SocialFeedService.togglePostLike(context, currentProfile, post).onSuccess { likedNow ->
                                                            postLiked = likedNow
                                                            postLikeCount = (postLikeCount + if (likedNow) 1 else -1).coerceAtLeast(0)
                                                            onLikeStateChanged(postLikeCount, postLiked)
                                                        }.onFailure { err ->
                                                            if (err.message?.startsWith("USERNAME_REQUIRED:") == true) {
                                                                showUsernameGate = true
                                                            }
                                                        }
                                                        togglingLike = false
                                                    }
                                                }
                                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (postLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                                contentDescription = localizedText(lang, "Beğen", "Like"),
                                                tint = if (postLiked) Color(0xFFF43F5E) else secondaryInk,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "$postLikeCount",
                                                color = primaryInk,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.ChatBubbleOutline,
                                                contentDescription = localizedText(lang, "Yorumlar", "Comments"),
                                                tint = secondaryInk,
                                                modifier = Modifier.size(17.dp)
                                            )
                                            Text(
                                                text = "$displayedCommentCount",
                                                color = primaryInk,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }

                                if (post.mediaType == "photo" && post.photos.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clipToBounds()
                                            .background(DressKitStyle.secondarySurface())
                                    ) {
                                        if (post.photos.size == 1) {
                                            val url = post.photos[0]
                                            val bmp = remember(url) {
                                                SocialProfileService.decodeDataUrlToBitmap(url)?.asImageBitmap()
                                            }
                                            if (bmp != null) {
                                                Image(
                                                    bitmap = bmp,
                                                    contentDescription = null,
                                                    contentScale = if (isTabletComments) ContentScale.Fit else ContentScale.Crop,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .clipToBounds()
                                                        .clickable { inspectLightbox = PhotoLightboxRequest(photos = post.photos, initialIndex = 0) }
                                                )
                                            }
                                        } else {
                                            val previewPager = rememberPagerState(pageCount = { post.photos.size })
                                            BalancedHorizontalPager(
                                                state = previewPager,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clipToBounds()
                                            ) { page ->
                                                val url = post.photos[page]
                                                val bmp = remember(url) {
                                                    SocialProfileService.decodeDataUrlToBitmap(url)?.asImageBitmap()
                                                }
                                                if (bmp != null) {
                                                    Image(
                                                        bitmap = bmp,
                                                        contentDescription = null,
                                                        contentScale = if (isTabletComments) ContentScale.Fit else ContentScale.Crop,
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .clipToBounds()
                                                            .clickable { inspectLightbox = PhotoLightboxRequest(photos = post.photos, initialIndex = page) }
                                                    )
                                                }
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = Color.Black.copy(alpha = 0.62f),
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(8.dp)
                                            ) {
                                                Text(
                                                    text = "${previewPager.currentPage + 1}/${post.photos.size}",
                                                    color = Color.White,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                } else if (post.mediaType == "video" && post.posterBase64.isNotBlank()) {
                                    val posterBmp = remember(post.posterBase64) {
                                        SocialProfileService.decodeDataUrlToBitmap(post.posterBase64)?.asImageBitmap()
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clipToBounds()
                                            .background(Color.Black)
                                            .clickable { inspectLightbox = PhotoLightboxRequest(photos = listOf(post.posterBase64), initialIndex = 0) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (posterBmp != null) {
                                            Image(
                                                bitmap = posterBmp,
                                                contentDescription = null,
                                                contentScale = if (isTabletComments) ContentScale.Fit else ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clipToBounds()
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = Color.Black.copy(alpha = 0.65f),
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(8.dp)
                                        ) {
                                            Text(
                                                text = "Video",
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }

                                if (post.caption.isNotBlank()) {
                                    Text(
                                        text = post.caption,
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
                }

                // Bottom Rounded Comments Sheet (~63% when keyboard closed; fills remaining space when open)
                Surface(
                    shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                    color = DressKitStyle.cardSurface(),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(if (isKeyboardVisible) 1f else 0.63f)
                        .offset { IntOffset(0, sheetDragY.roundToInt().coerceAtLeast(0)) }
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Drag Handle + Sheet Header
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(dismissDragThresholdPx) {
                                    detectVerticalDragGestures(
                                        onDragEnd = {
                                            if (sheetDragY > dismissDragThresholdPx) {
                                                sheetDragY = 0f
                                                dismissComments()
                                            } else {
                                                sheetDragY = 0f
                                            }
                                        },
                                        onDragCancel = { sheetDragY = 0f }
                                    ) { change, dragAmount ->
                                        change.consume()
                                        sheetDragY = (sheetDragY + dragAmount).coerceAtLeast(0f)
                                    }
                                }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp, bottom = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(40.dp)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(DressKitStyle.borderColor())
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    localizedText(lang, "Yorumlar ($displayedCommentCount)", "Comments ($displayedCommentCount)"),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = primaryInk
                                )
                                IconButton(onClick = dismissComments) {
                                    Icon(Icons.Outlined.Close, contentDescription = localizedText(lang, "Kapat", "Close"), tint = primaryInk)
                                }
                            }
                            CommentSortSegmentedBar(
                                sortMode = sortMode,
                                lang = lang,
                                onSelectMode = { nextMode ->
                                    if (sortMode != nextMode) {
                                        sortMode = nextMode
                                        if (nextMode == CommentSortMode.POPULAR) {
                                            freshTopCommentIds = emptyList()
                                        }
                                        scope.launch {
                                            runCatching { commentsListState.animateScrollToItem(0) }
                                        }
                                    }
                                },
                                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                            )
                        }

                        HorizontalDivider(thickness = 1.dp, color = DressKitStyle.borderColor())

                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            if (loading) {
                                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = DressKitStyle.accentColor())
                            } else if (comments.isEmpty()) {
                                Text(
                                    text = localizedText(lang, "İlk yorumu sen yaz, fotoğraf veya GIF gönder!", "Write the first comment or send a photo/GIF!"),
                                    color = secondaryInk,
                                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp)
                                )
                            } else {
                                val guideColor = DressKitStyle.borderColor()
                                LazyColumn(
                                    state = commentsListState,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(commentThreads, key = { it.parent.commentId }) { thread ->
                                        val parent = thread.parent
                                        val replies = thread.replies
                                        val isExpanded = SocialFeedService.isCommentThreadExpanded(
                                            rootCommentId = parent.commentId,
                                            replyCount = replies.size,
                                            overrides = expandedThreads
                                        )
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            val isParentPinned = activeCommentPin?.commentId == parent.commentId
                                            CommentItemCard(
                                                comment = parent,
                                                postOwnerUid = post.ownerUid,
                                                myUid = myUid,
                                                lang = lang,
                                                isReply = false,
                                                isHighlighted = highlightedCommentId == parent.commentId,
                                                pinnedInfo = if (isParentPinned) activeCommentPin else null,
                                                pinNowMs = pinClockMs,
                                                canPin = isPostOwner,
                                                likeState = commentLikes[parent.commentId] ?: CommentLikeState(),
                                                likePopTrigger = likePopTriggers[parent.commentId] ?: 0,
                                                onToggleLike = { toggleCommentLikeItem(parent) },
                                                onOpenProfileUid = onOpenProfileUid,
                                                onResolveMentionUid = resolveMentionUid,
                                                onZoomAvatar = { zoomAvatarTarget = it },
                                                onZoomPhoto = { inspectLightbox = PhotoLightboxRequest(photos = listOf(it), initialIndex = 0) },
                                                onReply = { selectReplyTarget(parent) },
                                                onPin = { pinPickerTarget = parent },
                                                onUnpin = unpinCommentAction,
                                                onReport = {
                                                    if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                                                        usernameGateReason = localizedText(lang, "Şikayet göndermek için önce kullanıcı adı oluşturmalısın.", "Create a username before submitting a report.")
                                                        showUsernameGate = true
                                                    } else {
                                                        reportingComment = parent
                                                    }
                                                },
                                                onDelete = { deleteCommentItem(parent) }
                                            )

                                            if (replies.isNotEmpty()) {
                                                if (isExpanded) {
                                                    Column(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(start = 22.dp)
                                                            .drawBehind {
                                                                val lineX = 1.dp.toPx()
                                                                val inset = 4.dp.toPx()
                                                                if (size.height > inset * 2f) {
                                                                    drawLine(
                                                                        color = guideColor,
                                                                        start = Offset(lineX, inset),
                                                                        end = Offset(lineX, size.height - inset),
                                                                        strokeWidth = 2.dp.toPx(),
                                                                        cap = StrokeCap.Round
                                                                    )
                                                                }
                                                            }
                                                            .padding(start = 12.dp),
                                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        replies.forEach { reply ->
                                                            val isReplyPinned = activeCommentPin?.commentId == reply.commentId
                                                            CommentItemCard(
                                                                comment = reply,
                                                                postOwnerUid = post.ownerUid,
                                                                myUid = myUid,
                                                                lang = lang,
                                                                isReply = true,
                                                                isHighlighted = highlightedCommentId == reply.commentId,
                                                                pinnedInfo = if (isReplyPinned) activeCommentPin else null,
                                                                pinNowMs = pinClockMs,
                                                                canPin = isPostOwner,
                                                                likeState = commentLikes[reply.commentId] ?: CommentLikeState(),
                                                                likePopTrigger = likePopTriggers[reply.commentId] ?: 0,
                                                                onToggleLike = { toggleCommentLikeItem(reply) },
                                                                onOpenProfileUid = onOpenProfileUid,
                                                                onResolveMentionUid = resolveMentionUid,
                                                                onZoomAvatar = { zoomAvatarTarget = it },
                                                                onZoomPhoto = { inspectLightbox = PhotoLightboxRequest(photos = listOf(it), initialIndex = 0) },
                                                                onReply = { selectReplyTarget(reply) },
                                                                onPin = { pinPickerTarget = reply },
                                                                onUnpin = unpinCommentAction,
                                                                onReport = {
                                                                    if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                                                                        usernameGateReason = localizedText(lang, "Şikayet göndermek için önce kullanıcı adı oluşturmalısın.", "Create a username before submitting a report.")
                                                                        showUsernameGate = true
                                                                    } else {
                                                                        reportingComment = reply
                                                                    }
                                                                },
                                                                onDelete = { deleteCommentItem(reply) }
                                                            )
                                                        }
                                                    }
                                                }
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    modifier = Modifier
                                                        .padding(start = 22.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .clickable {
                                                            expandedThreads[parent.commentId] = !isExpanded
                                                        }
                                                        .padding(horizontal = 4.dp, vertical = 3.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .width(18.dp)
                                                            .height(1.5.dp)
                                                            .clip(RoundedCornerShape(999.dp))
                                                            .background(guideColor)
                                                    )
                                                    Text(
                                                        text = if (isExpanded) {
                                                            localizedText(lang, "Yanıtları gizle", "Hide replies")
                                                        } else {
                                                            localizedText(
                                                                lang,
                                                                "${replies.size} yanıtı gör",
                                                                if (replies.size == 1) "View 1 reply" else "View ${replies.size} replies"
                                                            )
                                                        },
                                                        color = if (isExpanded) secondaryInk else DressKitStyle.accentColor(),
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    Icon(
                                                        imageVector = if (isExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                                                        contentDescription = null,
                                                        tint = if (isExpanded) secondaryInk else DressKitStyle.accentColor(),
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (showGifDrawer) {
                            Surface(
                                color = DressKitStyle.cardSurface(),
                                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(
                                            value = externalGifInput,
                                            onValueChange = { externalGifInput = it },
                                            singleLine = true,
                                            placeholder = { Text("Tenor / Giphy HTTPS link...", fontSize = 11.sp) },
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            onClick = {
                                                if (AnimatedGifGenerator.isSafeExternalGifUrl(externalGifInput)) {
                                                    mediaType = "gif"
                                                    mediaBase64 = ""
                                                    mediaUrl = externalGifInput.trim()
                                                    externalGifInput = ""
                                                    showGifDrawer = false
                                                } else {
                                                    Toast.makeText(context, "Sadece Tenor / Giphy HTTPS bağlantısı", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                        ) { Text(localizedText(lang, "Ekle", "Add"), fontSize = 11.sp) }
                                    }
                                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        gifPresets.forEach { preset ->
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier
                                                    .width(74.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(DressKitStyle.secondarySurface())
                                                    .clickable {
                                                        mediaType = "gif"
                                                        mediaBase64 = preset.dataUrl
                                                        mediaUrl = ""
                                                        showGifDrawer = false
                                                    }
                                                    .padding(4.dp)
                                            ) {
                                                CommentMediaPreview(
                                                    dataUrl = preset.dataUrl,
                                                    remoteUrl = "",
                                                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))
                                                )
                                                Text(preset.display(lang), color = primaryInk, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (mediaBase64.isNotBlank() || mediaUrl.isNotBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CommentMediaPreview(
                                    dataUrl = mediaBase64,
                                    remoteUrl = mediaUrl,
                                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))
                                )
                                Text(
                                    text = if (mediaType == "gif") {
                                        localizedText(lang, "GIF eklendi", "GIF attached")
                                    } else {
                                        localizedText(lang, "Fotoğraf eklendi", "Photo attached")
                                    },
                                    color = DressKitStyle.accentColor(),
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { mediaType = "none"; mediaBase64 = ""; mediaUrl = "" }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Kaldır", tint = Color(0xFFF43F5E), modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        replyTarget?.let { target ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = DressKitStyle.secondarySurface(),
                                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(if (target.previewText.isNotBlank()) 30.dp else 18.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(DressKitStyle.accentColor())
                                    )
                                    Icon(
                                        imageVector = PwaReplyIcon,
                                        contentDescription = null,
                                        tint = DressKitStyle.accentColor(),
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        Text(
                                            text = if (target.handle.isNotBlank()) {
                                                localizedText(
                                                    lang,
                                                    "${target.handle} yorumuna yanıt veriyorsun",
                                                    "Replying to ${target.handle}"
                                                )
                                            } else {
                                                localizedText(lang, "Yoruma yanıt veriyorsun", "Replying to comment")
                                            },
                                            color = DressKitStyle.accentColor(),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (target.previewText.isNotBlank()) {
                                            Text(
                                                text = target.previewText,
                                                color = secondaryInk,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { replyTarget = null },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Close,
                                            contentDescription = localizedText(lang, "Yanıtı iptal et", "Cancel reply"),
                                            tint = secondaryInk,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(thickness = 1.dp, color = DressKitStyle.borderColor())

                        Surface(color = DressKitStyle.cardSurface(), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 10.dp,
                                        end = 10.dp,
                                        top = 10.dp,
                                        bottom = effectiveComposerBottomPad
                                    ),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                IconButton(onClick = {
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                        launchCommentCamera()
                                    } else {
                                        commentCamPermLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                }, modifier = Modifier.padding(bottom = 3.dp).size(34.dp)) {
                                    Icon(Icons.Outlined.PhotoCamera, contentDescription = localizedText(lang, "Kamera", "Camera"), tint = primaryInk, modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = { galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.padding(bottom = 3.dp).size(34.dp)) {
                                    Icon(Icons.Outlined.PhotoLibrary, contentDescription = localizedText(lang, "Galeri", "Gallery"), tint = primaryInk, modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = { showGifDrawer = !showGifDrawer }, modifier = Modifier.padding(bottom = 3.dp).size(34.dp)) {
                                    Icon(Icons.Outlined.Gif, contentDescription = "GIF", tint = DressKitStyle.accentColor(), modifier = Modifier.size(22.dp))
                                }
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = DressKitStyle.secondarySurface(),
                                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 40.dp, max = 112.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        if (textInput.isEmpty()) {
                                            val placeholderText = replyTarget?.let { target ->
                                                if (target.handle.isNotBlank()) {
                                                    localizedText(
                                                        lang,
                                                        "${target.handle} kullanıcısına yanıt yaz...",
                                                        "Reply to ${target.handle}..."
                                                    )
                                                } else {
                                                    localizedText(lang, "Yanıt yaz...", "Write a reply...")
                                                }
                                            } ?: localizedText(lang, "Yorum yaz...", "Add a comment...")
                                            Text(
                                                text = placeholderText,
                                                color = secondaryInk,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        BasicTextField(
                                            value = textInput,
                                            onValueChange = { next ->
                                                textInput = next.take(500)
                                            },
                                            singleLine = false,
                                            maxLines = 4,
                                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                color = primaryInk,
                                                fontSize = 13.sp
                                            ),
                                            cursorBrush = SolidColor(DressKitStyle.accentColor()),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .focusRequester(commentFocusRequester)
                                        )
                                    }
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = if (sending) DressKitStyle.accentColor().copy(alpha = 0.5f) else DressKitStyle.accentColor(),
                                    modifier = Modifier
                                        .padding(bottom = 2.dp)
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .clickable(enabled = !sending) {
                                            if (sending) return@clickable
                                            if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                                                usernameGateReason = localizedText(
                                                    lang,
                                                    "Yorum yapmak için önce kullanıcı adı oluşturmalısın.",
                                                    "Create a username before commenting."
                                                )
                                                showUsernameGate = true
                                                return@clickable
                                            }
                                            if (!SafetyAndModerationService.hasAcceptedCommunityGuidelinesLocally(context)) {
                                                showCommentGuidelinesGate = true
                                                return@clickable
                                            }
                                            submitCommentNow()
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            PwaSendIcon,
                                            contentDescription = localizedText(lang, "Gönder", "Send"),
                                            tint = Color.White,
                                            modifier = Modifier.size(17.dp)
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

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun CommentItemCard(
    comment: PostCommentData,
    postOwnerUid: String,
    myUid: String,
    lang: AppLanguage,
    isReply: Boolean,
    isHighlighted: Boolean,
    pinnedInfo: CommentPinData? = null,
    pinNowMs: Long = System.currentTimeMillis(),
    canPin: Boolean = false,
    likeState: CommentLikeState = CommentLikeState(),
    likePopTrigger: Int = 0,
    onToggleLike: () -> Unit = {},
    onOpenProfileUid: (String) -> Unit,
    onResolveMentionUid: (String) -> String?,
    onZoomAvatar: (AvatarZoomRequest) -> Unit,
    onZoomPhoto: (String) -> Unit,
    onReply: () -> Unit,
    onPin: () -> Unit = {},
    onUnpin: () -> Unit = {},
    onReport: () -> Unit = {},
    onDelete: () -> Unit
) {
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val accent = DressKitStyle.accentColor()
    val likedHeartColor = Color(0xFFF43F5E)
    val likedCountColor = if (DressKitStyle.isDark()) Color(0xFFFB7185) else Color(0xFFBE123C)
    val heartScale = remember(comment.commentId) { Animatable(1f) }
    LaunchedEffect(likePopTrigger) {
        if (likePopTrigger > 0) {
            heartScale.snapTo(1f)
            heartScale.animateTo(1.28f, animationSpec = tween(durationMillis = 90))
            heartScale.animateTo(
                1f,
                animationSpec = spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium)
            )
        }
    }
    val formattedLikeCount = SocialFeedService.formatCompactLikeCount(likeState.count, lang == AppLanguage.TR)
    val enCountNoun = if (likeState.count == 1) "like" else "likes"
    val likeA11yLabel = if (likeState.likedByMe) {
        if (formattedLikeCount.isNotEmpty()) {
            localizedText(lang, "Beğeniyi geri al, $formattedLikeCount beğeni", "Unlike comment, $formattedLikeCount $enCountNoun")
        } else {
            localizedText(lang, "Beğeniyi geri al", "Unlike comment")
        }
    } else {
        if (formattedLikeCount.isNotEmpty()) {
            localizedText(lang, "Yorumu beğen, $formattedLikeCount beğeni", "Like comment, $formattedLikeCount $enCountNoun")
        } else {
            localizedText(lang, "Yorumu beğen", "Like comment")
        }
    }
    val cAuthor = comment.authorDisplayName.ifBlank { comment.authorUsername.ifBlank { localizedText(lang, "Kullanıcı", "User") } }
    val cHandle = if (comment.authorUsername.isNotBlank()) "@${comment.authorUsername}" else cAuthor
    val canDel = comment.authorUid == myUid || postOwnerUid == myUid
    val isPostAuthor = comment.authorUid.isNotBlank() && comment.authorUid == postOwnerUid
    val (mentionHandle, bodyText) = remember(comment.text, isReply) {
        SocialFeedService.extractLeadingReplyMention(comment.text, isReply)
    }

    val isPinned = pinnedInfo != null
    val cardBgColor = when {
        isPinned -> DressKitStyle.accentSoft()
            .copy(alpha = if (DressKitStyle.isDark()) 0.34f else 0.46f)
            .compositeOver(DressKitStyle.cardSurface())
        isReply -> DressKitStyle.secondarySurface().copy(alpha = 0.72f)
        else -> DressKitStyle.secondarySurface()
    }
    val cardBorderColor = when {
        isHighlighted -> accent
        isPinned -> accent.copy(alpha = 0.48f)
        else -> DressKitStyle.borderColor()
    }

    Surface(
        shape = RoundedCornerShape(if (isReply) 12.dp else 14.dp),
        color = cardBgColor,
        border = BorderStroke(
            width = if (isHighlighted || isPinned) 1.35.dp else 1.dp,
            color = cardBorderColor
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = if (isReply) 8.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isReply) 8.dp else 10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .combinedClickable(
                        onClick = { onOpenProfileUid(comment.authorUid) },
                        onLongClick = {
                            onZoomAvatar(
                                AvatarZoomRequest(
                                    uid = comment.authorUid,
                                    avatarBase64 = comment.authorAvatar,
                                    displayName = cAuthor,
                                    username = comment.authorUsername
                                )
                            )
                        }
                    )
            ) {
                UserAvatarCircle(
                    avatarBase64 = comment.authorAvatar,
                    displayName = cAuthor,
                    size = if (isReply) 26.dp else 34.dp
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(if (isReply) 3.dp else 4.dp)
            ) {
                if (pinnedInfo != null) {
                    PinnedCommentRibbon(
                        pin = pinnedInfo,
                        lang = lang,
                        nowMs = pinNowMs,
                        modifier = Modifier.padding(bottom = 1.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = cHandle,
                            color = primaryInk,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (isReply) 11.5.sp else 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clickable { onOpenProfileUid(comment.authorUid) }
                        )
                        if (isPostAuthor) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(accent.copy(alpha = 0.14f))
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = localizedText(lang, "Gönderi sahibi", "Author"),
                                    color = accent,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = fmtSocialRel(comment.createdAtMs),
                            color = secondaryInk,
                            fontSize = 10.sp
                        )
                        if (comment.authorUid != myUid) {
                            Icon(
                                PwaFlagIcon,
                                contentDescription = localizedText(lang, "Şikayet Et", "Report"),
                                tint = secondaryInk,
                                modifier = Modifier
                                    .size(if (isReply) 14.dp else 15.dp)
                                    .clickable(onClick = onReport)
                            )
                        }
                        if (canDel) {
                            Icon(
                                PwaDeleteOutlineIcon,
                                contentDescription = localizedText(lang, "Sil", "Delete"),
                                tint = DressKitStyle.dangerColor(),
                                modifier = Modifier
                                    .size(if (isReply) 15.dp else 16.dp)
                                    .clickable(onClick = onDelete)
                            )
                        }
                    }
                }

                if (isReply && mentionHandle != null) {
                    val mentionUid = onResolveMentionUid(mentionHandle)
                    if (bodyText.isNotBlank()) {
                        val annotated = buildAnnotatedString {
                            val linkStyle = TextLinkStyles(
                                style = SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)
                            )
                            withLink(
                                LinkAnnotation.Clickable(
                                    tag = "mention",
                                    styles = linkStyle
                                ) {
                                    if (!mentionUid.isNullOrBlank()) {
                                        onOpenProfileUid(mentionUid)
                                    }
                                }
                            ) {
                                append(mentionHandle)
                            }
                            append(" ")
                            append(bodyText)
                        }
                        Text(
                            text = annotated,
                            color = primaryInk,
                            fontSize = 12.5.sp,
                            lineHeight = 17.5.sp
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(enabled = !mentionUid.isNullOrBlank()) {
                                    if (!mentionUid.isNullOrBlank()) onOpenProfileUid(mentionUid)
                                }
                        ) {
                            Icon(
                                imageVector = PwaReplyIcon,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = mentionHandle,
                                color = accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else if (comment.text.isNotBlank()) {
                    Text(
                        text = comment.text,
                        color = primaryInk,
                        fontSize = if (isReply) 12.5.sp else 13.sp,
                        lineHeight = if (isReply) 17.5.sp else 18.sp
                    )
                }

                if (comment.mediaBase64.isNotBlank() || comment.mediaUrl.isNotBlank()) {
                    CommentMediaPreview(
                        dataUrl = comment.mediaBase64,
                        remoteUrl = comment.mediaUrl,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = if (isReply) 80.dp else 96.dp, max = if (isReply) 150.dp else 180.dp)
                            .clip(RoundedCornerShape(if (isReply) 9.dp else 10.dp))
                            .let { mod ->
                                if (comment.mediaBase64.startsWith("data:image/") && !comment.mediaBase64.startsWith("data:image/gif;")) {
                                    mod.clickable { onZoomPhoto(comment.mediaBase64) }
                                } else mod
                            }
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(top = 1.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .heightIn(min = 28.dp)
                            .semantics { contentDescription = likeA11yLabel }
                            .toggleable(
                                value = likeState.likedByMe,
                                role = Role.Button,
                                onValueChange = { onToggleLike() }
                            )
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = if (likeState.likedByMe) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = null,
                            tint = if (likeState.likedByMe) likedHeartColor else secondaryInk,
                            modifier = Modifier
                                .size(if (isReply) 14.dp else 15.dp)
                                .graphicsLayer {
                                    scaleX = heartScale.value
                                    scaleY = heartScale.value
                                }
                        )
                        if (formattedLikeCount.isNotEmpty()) {
                            Text(
                                text = formattedLikeCount,
                                color = if (likeState.likedByMe) likedCountColor else secondaryInk,
                                fontSize = if (isReply) 11.sp else 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .heightIn(min = 28.dp)
                            .clickable(onClick = onReply)
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = PwaReplyIcon,
                            contentDescription = null,
                            tint = secondaryInk,
                            modifier = Modifier.size(if (isReply) 13.dp else 14.dp)
                        )
                        Text(
                            text = localizedText(lang, "Yanıtla", "Reply"),
                            color = secondaryInk,
                            fontSize = if (isReply) 11.sp else 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (canPin) {
                        if (isPinned) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .heightIn(min = 28.dp)
                                    .clickable(onClick = onPin)
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Schedule,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = localizedText(lang, "Süreyi Değiştir", "Change Duration"),
                                    color = accent,
                                    fontSize = if (isReply) 11.sp else 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .heightIn(min = 28.dp)
                                    .clickable(onClick = onUnpin)
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PushPin,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = localizedText(lang, "Sabitlemeyi Kaldır", "Unpin"),
                                    color = accent,
                                    fontSize = if (isReply) 11.sp else 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .heightIn(min = 28.dp)
                                    .clickable(onClick = onPin)
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PushPin,
                                    contentDescription = null,
                                    tint = secondaryInk,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = localizedText(lang, "Sabitle", "Pin"),
                                    color = secondaryInk,
                                    fontSize = if (isReply) 11.sp else 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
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
fun SinglePostDeepLinkDialog(
    postId: String,
    ownerUid: String,
    myProfile: LocalProfileConfig,
    items: List<ClothingItem>,
    outfits: List<Outfit> = emptyList(),
    repository: WardrobeRepository,
    onProfileUpdated: (LocalProfileConfig) -> Unit = {},
    onReplyPostInDm: (SocialPostData) -> Unit = {},
    onForwardPostInDm: (SocialPostData) -> Unit = {},
    onOpenOtherProfile: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val primaryInk = DressKitStyle.primaryInk()
    var currentProfile by remember(myProfile) { mutableStateOf(myProfile) }
    var post by remember { mutableStateOf<SocialPostData?>(null) }
    var loading by remember { mutableStateOf(true) }
    var likeCnt by remember { mutableIntStateOf(0) }
    var isLiked by remember { mutableStateOf(false) }
    var commentCnt by remember { mutableIntStateOf(0) }
    var isSaved by remember(postId) { mutableStateOf(SocialFeedService.isPostSaved(context, postId)) }
    var showComments by remember { mutableStateOf(false) }
    var photoLightbox by remember { mutableStateOf<PhotoLightboxRequest?>(null) }
    var zoomAvatarTarget by remember { mutableStateOf<AvatarZoomRequest?>(null) }
    var usernameGateReason by remember { mutableStateOf<String?>(null) }
    var singleReportingPost by remember { mutableStateOf<SocialPostData?>(null) }

    singleReportingPost?.let { repPost ->
        ReportContentDialog(
            lang = lang,
            targetType = if (repPost.isPrivatePost) "private_post" else "post",
            targetId = repPost.postId,
            targetOwnerUid = repPost.ownerUid,
            targetOwnerUsername = repPost.ownerUsername,
            snapshotText = repPost.caption.ifBlank { repPost.attachedItemName },
            onReported = { onDismiss() },
            onBlocked = { onDismiss() },
            onDismiss = { singleReportingPost = null }
        )
    }

    photoLightbox?.let { req ->
        ZoomablePhotoLightboxDialog(
            photos = req.photos,
            initialIndex = req.initialIndex,
            onDismiss = { photoLightbox = null }
        )
    }

    zoomAvatarTarget?.let { req ->
        AvatarZoomDialog(
            avatarBase64 = req.avatarBase64,
            displayName = req.displayName,
            username = req.username,
            uid = req.uid,
            onDismiss = { zoomAvatarTarget = null }
        )
    }

    usernameGateReason?.let { reason ->
        UsernameRequiredDialog(
            myProfile = currentProfile,
            allItems = items,
            allOutfits = outfits,
            reasonText = reason,
            onSaved = { saved ->
                currentProfile = saved
                onProfileUpdated(saved)
            },
            onDismiss = { usernameGateReason = null }
        )
    }

    LaunchedEffect(postId, ownerUid) {
        loading = true
        post = SocialFeedService.fetchSinglePost(context, postId, ownerUid).getOrNull()
        post?.let { p ->
            commentCnt = p.commentCount.coerceAtLeast(0)
            SocialFeedService.fetchPostLikeState(context, p.postId).onSuccess { (cnt, m) ->
                likeCnt = cnt
                isLiked = m
            }
            SocialFeedService.fetchPostCommentCount(context, p).onSuccess { cnt ->
                commentCnt = cnt
            }
        }
        loading = false
    }

    val loadedPost = post
    if (showComments && loadedPost != null) {
        PostCommentsDialog(
            post = loadedPost,
            myProfile = currentProfile,
            allItems = items,
            allOutfits = outfits,
            initialLikeCount = likeCnt,
            initialLiked = isLiked,
            initialCommentCount = commentCnt,
            onLikeStateChanged = { cnt, liked ->
                likeCnt = cnt
                isLiked = liked
            },
            onCommentCountChanged = { cnt ->
                commentCnt = cnt.coerceAtLeast(0)
            },
            onProfileUpdated = { saved ->
                currentProfile = saved
                onProfileUpdated(saved)
            },
            onOpenProfileUid = {
                showComments = false
                onDismiss()
                onOpenOtherProfile(it)
            },
            onDismiss = { showComments = false }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = DressKitStyle.canvasBg()
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Paylaşılan Gönderi", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = primaryInk)
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, contentDescription = "Kapat", tint = primaryInk) }
                }
                if (loading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = DressKitStyle.accentColor())
                    }
                } else if (loadedPost == null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Bu gönderi bulunamadı veya gizli bir hesaba ait.", color = DressKitStyle.secondaryInk())
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                    ) {
                        SocialPostCard(
                        post = loadedPost,
                        isMine = loadedPost.ownerUid == AnalyticsService.getCurrentUid(context),
                        likeCount = likeCnt,
                        isLiked = isLiked,
                        isSaved = isSaved,
                        commentCount = commentCnt,
                        onOpenAuthor = { onDismiss(); onOpenOtherProfile(loadedPost.ownerUid) },
                        onOpenProfileUid = { uid -> onDismiss(); onOpenOtherProfile(uid) },
                        onZoomAvatar = {
                            zoomAvatarTarget = AvatarZoomRequest(
                                uid = loadedPost.ownerUid,
                                avatarBase64 = loadedPost.ownerAvatar,
                                displayName = loadedPost.ownerDisplayName,
                                username = loadedPost.ownerUsername
                            )
                        },
                        onToggleLike = {
                            if (!SocialProfileService.isValidUsername(currentProfile.username)) {
                                usernameGateReason = localizedText(lang, "Beğenmek için önce kullanıcı adı oluşturmalısın.", "Create a username before liking posts.")
                                return@SocialPostCard
                            }
                            scope.launch {
                                SocialFeedService.togglePostLike(context, currentProfile, loadedPost).onSuccess { likedNow ->
                                    isLiked = likedNow
                                    likeCnt = (likeCnt + if (likedNow) 1 else -1).coerceAtLeast(0)
                                }.onFailure { err ->
                                    if (err.message?.startsWith("USERNAME_REQUIRED:") == true) {
                                        usernameGateReason = localizedText(lang, "Beğenmek için önce kullanıcı adı oluşturmalısın.", "Create a username before liking posts.")
                                    }
                                }
                            }
                        },
                        onOpenComments = { showComments = true },
                        onSharePost = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, loadedPost.shareUrl)
                            }
                            runCatching { context.startActivity(Intent.createChooser(sendIntent, "Paylaş")) }
                        },
                        onToggleSave = {
                            val (_, savedNow) = SocialFeedService.toggleSavedPost(context, loadedPost)
                            isSaved = savedNow
                            Toast.makeText(
                                context,
                                if (savedNow) localizedText(lang, "Gönderi kaydedildi", "Post saved")
                                else localizedText(lang, "Kaydedilenlerden çıkarıldı", "Removed from saved"),
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onReplyInDm = {
                            onDismiss()
                            onReplyPostInDm(loadedPost)
                        },
                        onForwardInDm = {
                            onDismiss()
                            onForwardPostInDm(loadedPost)
                        },
                        onEditCaption = {},
                        onReportPost = { singleReportingPost = loadedPost },
                        onDeletePost = {
                            scope.launch {
                                SocialFeedService.deletePost(context, loadedPost).onSuccess {
                                    SocialFeedService.removeSavedPostRef(context, loadedPost.postId)
                                    onDismiss()
                                }
                            }
                        },
                        onInspectPhoto = { photoIdx ->
                            photoLightbox = PhotoLightboxRequest(photos = loadedPost.photos, initialIndex = photoIdx)
                        },
                        onImportAttachedPiece = { asWishlist ->
                            val previewPhoto = loadedPost.photos.firstOrNull().orEmpty().ifBlank { loadedPost.posterBase64 }
                            scope.launch {
                                SocialProfileService.importRemoteGarmentLocally(
                                    context = context,
                                    repository = repository,
                                    name = loadedPost.attachedItemName,
                                    categoryStr = loadedPost.attachedCategory,
                                    subCategoryStr = "",
                                    styleTagStr = "CASUAL",
                                    seasonStrs = listOf("ALL"),
                                    colorStrs = listOf("BLACK"),
                                    notes = "@${loadedPost.ownerUsername.ifBlank { loadedPost.ownerDisplayName }} gönderisinden eklendi",
                                    priceText = loadedPost.attachedPriceText,
                                    productUrl = loadedPost.attachedProductUrl,
                                    photosBase64 = listOfNotNull(previewPhoto.takeIf { it.startsWith("data:image/") }),
                                    asWishlist = asWishlist
                                )
                                Toast.makeText(
                                    context,
                                    if (asWishlist) "İstek listene eklendi" else "Dolabına eklendi",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CommentMediaPreview(
    dataUrl: String,
    remoteUrl: String,
    modifier: Modifier = Modifier
) {
    if (remoteUrl.isNotBlank()) {
        AsyncImage(model = remoteUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
        return
    }
    if (dataUrl.startsWith("data:image/gif;base64,") && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val rawBytes = remember(dataUrl) {
            runCatching { Base64.decode(dataUrl.substringAfter("base64,"), Base64.DEFAULT) }.getOrNull()
        }
        if (rawBytes != null) {
            AndroidView(
                factory = { ctx ->
                    ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                },
                update = { iv ->
                    if (iv.tag != dataUrl) {
                        iv.tag = dataUrl
                        runCatching {
                            val src = ImageDecoder.createSource(ByteBuffer.wrap(rawBytes))
                            val drw = ImageDecoder.decodeDrawable(src)
                            iv.setImageDrawable(drw)
                            (drw as? AnimatedImageDrawable)?.start()
                        }
                    }
                },
                onRelease = { iv ->
                    (iv.drawable as? AnimatedImageDrawable)?.stop()
                    iv.setImageDrawable(null)
                },
                modifier = modifier
            )
            return
        }
    }
    val bmp = remember(dataUrl) { SocialProfileService.decodeDataUrlToBitmap(dataUrl)?.asImageBitmap() }
    if (bmp != null) {
        Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = modifier)
    }
}

private fun buildFilterColorMatrix(preset: PostPhotoFilterPreset): ColorMatrix {
    val cm = ColorMatrix()
    when (preset) {
        PostPhotoFilterPreset.ORIGINAL -> Unit
        PostPhotoFilterPreset.BW -> cm.setSaturation(0f)
        PostPhotoFilterPreset.VIVID -> {
            cm.setSaturation(1.38f)
            val contrast = ColorMatrix(floatArrayOf(
                1.08f, 0f, 0f, 0f, -8f,
                0f, 1.08f, 0f, 0f, -8f,
                0f, 0f, 1.08f, 0f, -8f,
                0f, 0f, 0f, 1f, 0f
            ))
            cm.postConcat(contrast)
        }
        PostPhotoFilterPreset.WARM -> cm.postConcat(ColorMatrix(floatArrayOf(
            1.12f, 0f, 0f, 0f, 10f,
            0f, 1.03f, 0f, 0f, 4f,
            0f, 0f, 0.90f, 0f, -6f,
            0f, 0f, 0f, 1f, 0f
        )))
        PostPhotoFilterPreset.COOL -> cm.postConcat(ColorMatrix(floatArrayOf(
            0.92f, 0f, 0f, 0f, -4f,
            0f, 1.02f, 0f, 0f, 2f,
            0f, 0f, 1.14f, 0f, 10f,
            0f, 0f, 0f, 1f, 0f
        )))
        PostPhotoFilterPreset.EDITORIAL -> {
            cm.setSaturation(0.75f)
            cm.postConcat(ColorMatrix(floatArrayOf(
                1.14f, 0f, 0f, 0f, -10f,
                0f, 1.14f, 0f, 0f, -10f,
                0f, 0f, 1.14f, 0f, -10f,
                0f, 0f, 0f, 1f, 0f
            )))
        }
    }
    return cm
}

private fun applyRotateAndAspect(src: Bitmap, rotDeg: Int, aspectMode: String): Bitmap {
    val rotated = if (rotDeg % 360 != 0) {
        val m = Matrix().apply { postRotate(rotDeg.toFloat()) }
        Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    } else src
    val targetRatio = when (aspectMode) {
        "1:1" -> 1f
        "4:5" -> 0.8f
        "16:9" -> 16f / 9f
        else -> return rotated
    }
    val w = rotated.width
    val h = rotated.height
    val curRatio = w.toFloat() / h.coerceAtLeast(1)
    val (cropW, cropH) = if (curRatio > targetRatio) {
        (h * targetRatio).roundToInt().coerceIn(1, w) to h
    } else {
        w to (w / targetRatio).roundToInt().coerceIn(1, h)
    }
    val left = ((w - cropW) / 2).coerceAtLeast(0)
    val top = ((h - cropH) / 2).coerceAtLeast(0)
    return Bitmap.createBitmap(rotated, left, top, cropW, cropH)
}

private fun readUriAsJpegDataUrl(context: Context, uri: Uri): String? = runCatching {
    if (!SafetyAndModerationService.isStrictSocialImageUri(context, uri, allowGif = false)) return@runCatching null
    val bmp = ImageStorage.decodeOrientedBitmapFromUri(context, uri) ?: return@runCatching null
    val maxSide = SocialFeedService.POST_PHOTO_MAX_SIDE_1_TO_2
    val longest = maxOf(bmp.width, bmp.height).coerceAtLeast(1)
    val scaled = if (longest > maxSide) {
        val sc = maxSide.toFloat() / longest
        Bitmap.createScaledBitmap(bmp, (bmp.width * sc).toInt().coerceAtLeast(64), (bmp.height * sc).toInt().coerceAtLeast(64), true).also {
            if (it !== bmp) bmp.recycle()
        }
    } else bmp
    val baos = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 90, baos)
    scaled.recycle()
    "data:image/jpeg;base64,${Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)}"
}.getOrNull()

private fun readCommentGalleryMedia(context: Context, uri: Uri): Pair<String, String?> = runCatching {
    val mime = context.contentResolver.getType(uri)?.lowercase(Locale.ROOT).orEmpty()
    val rawGif = context.contentResolver.openInputStream(uri)?.use { input ->
        val header = ByteArray(6)
        val firstLen = input.read(header)
        val isGifHeader = firstLen >= 6 && String(header, 0, 6, Charsets.US_ASCII).startsWith("GIF8")
        if (mime != "image/gif" && !isGifHeader) {
            null
        } else {
            val out = ByteArrayOutputStream()
            if (firstLen > 0) out.write(header, 0, firstLen)
            val buf = ByteArray(16_384)
            var total = firstLen.coerceAtLeast(0)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > 195_000) return@runCatching "gif_too_large" to null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }
    if (rawGif != null) {
        val b64 = Base64.encodeToString(rawGif, Base64.NO_WRAP)
        val url = "data:image/gif;base64,$b64"
        return@runCatching if (url.length <= 255_000) ("gif" to url) else ("none" to null)
    }
    val url = readUriAsJpegDataUrl(context, uri)
    if (url != null) ("image" to url) else ("none" to null)
}.getOrDefault("none" to null)

private fun copyVideoUriToTemp(context: Context, uri: Uri): File? = runCatching {
    val dir = File(context.cacheDir, "social_captures").apply { mkdirs() }
    val out = File(dir, "vid_pick_${System.currentTimeMillis()}.mp4")
    val ok = context.contentResolver.openInputStream(uri)?.use { input ->
        out.outputStream().use { fos ->
            val buf = ByteArray(32_768)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > 7_500_000L) return@use false
                fos.write(buf, 0, n)
            }
            total > 0L
        }
    } ?: false
    if (ok) out else {
        out.delete()
        null
    }
}.getOrNull()

private fun fmtSocialRel(ms: Long): String {
    if (ms <= 0L) return ""
    val diff = ((System.currentTimeMillis() - ms) / 1000L).coerceAtLeast(0L)
    return when {
        diff < 60L -> "az önce"
        diff < 3600L -> "${diff / 60L} dk"
        diff < 86400L -> "${diff / 3600L} sa"
        else -> SimpleDateFormat("dd MMM", Locale.forLanguageTag("tr-TR")).format(Date(ms))
    }
}
