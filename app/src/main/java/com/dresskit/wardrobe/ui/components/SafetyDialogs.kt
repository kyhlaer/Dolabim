package com.dresskit.wardrobe.ui.components

import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.dresskit.wardrobe.data.AiOutputReportReason
import com.dresskit.wardrobe.data.AnalyticsService
import com.dresskit.wardrobe.data.BanStatusRecord
import com.dresskit.wardrobe.data.ReportReason
import com.dresskit.wardrobe.data.SafetyAndModerationService
import com.dresskit.wardrobe.data.SecurityGuards
import com.dresskit.wardrobe.data.SocialProfileService
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import com.dresskit.wardrobe.ui.theme.ITEM_DETAIL_FLOATING_BREAKPOINT_DP
import kotlinx.coroutines.launch

const val PRIVACY_WEB_URL = "https://kyhlaer.github.io/Dolabim/privacy.html"
const val DELETE_ACCOUNT_WEB_URL = "https://kyhlaer.github.io/Dolabim/delete-account.html"
const val CHILD_SAFETY_WEB_URL = "https://kyhlaer.github.io/Dolabim/child-safety.html"

/**
 * Exact 1:1 Web/PWA safety modal & report sheet geometry constants mirrored from
 * `docs/js/safety-ui.js` and `docs/css/styles.css`.
 */
object SafetyModalSpec {
    const val WIDE_MODAL_BREAKPOINT_DP: Int = ITEM_DETAIL_FLOATING_BREAKPOINT_DP
    const val MOBILE_SHEET_TOP_CORNER_DP: Float = 24f
    const val DESKTOP_MODAL_CORNER_DP: Float = 22f
    const val DESKTOP_MODAL_MAX_WIDTH_DP: Float = 560f
    const val SCRIM_ALPHA: Float = 0.64f
    const val DIVIDER_THICKNESS_DP: Float = 1f
    const val REASON_PILL_CORNER_DP: Float = 20f
    const val DETAILS_FIELD_CORNER_DP: Float = 12f
    const val FOOTER_BUTTON_CORNER_DP: Float = 12f
    const val DANGER_OUTLINE_BORDER_ALPHA: Float = 0.70f
    const val DETAILS_MAX_LENGTH: Int = 240

    fun isWideModal(screenWidthDp: Int): Boolean = screenWidthDp >= WIDE_MODAL_BREAKPOINT_DP
}

/**
 * Exact 1:1 TR/EN copy shared by the Report Content modal and verified by unit tests.
 */
object ReportContentUiCopy {
    fun title(lang: AppLanguage): String =
        localizedText(lang, "İçeriği Şikayet Et", "Report Content")

    fun description(lang: AppLanguage): String = localizedText(
        lang,
        "Şikayet sebebini seç. Bildirimin inceleme kuyruğuna iletilir ve bu içerik senin ekranından anında gizlenir.",
        "Select a reason. Your report will be submitted for review and this content will be hidden from your view immediately."
    )

    fun detailsLabel(lang: AppLanguage): String = localizedText(
        lang,
        "Ek açıklama (isteğe bağlı, en fazla 240 karakter)",
        "Additional details (optional, max 240 chars)"
    )

    fun detailsPlaceholder(lang: AppLanguage): String = localizedText(
        lang,
        "Kısaca ne olduğunu yazabilirsin...",
        "Briefly describe what happened..."
    )

    fun cancelLabel(lang: AppLanguage): String =
        localizedText(lang, "Vazgeç", "Cancel")

    fun submitLabel(lang: AppLanguage): String =
        localizedText(lang, "Şikayet Et", "Submit Report")

    fun submittingLabel(lang: AppLanguage): String =
        localizedText(lang, "Gönderiliyor...", "Submitting...")

    fun submittedTitle(lang: AppLanguage): String =
        localizedText(lang, "Şikayetin İletildi", "Report Submitted")

    fun submittedBody(lang: AppLanguage): String = localizedText(
        lang,
        "Topluluğumuzu güvende tutmaya yardım ettiğin için teşekkürler. Bu içerik ekranından gizlendi.",
        "Thank you for helping keep our community safe. This content has been hidden from your view."
    )

    fun doneLabel(lang: AppLanguage): String =
        localizedText(lang, "Tamam", "Done")

    fun blockUserButtonLabel(lang: AppLanguage, ownerHandle: String): String = localizedText(
        lang,
        "Bu Kullanıcıyı Engelle ($ownerHandle)",
        "Block This User ($ownerHandle)"
    )

    fun reasons(): List<ReportReason> = ReportReason.entries
}

@Composable
private fun SafetyModalSheetContainer(
    title: String,
    closeContentDescription: String,
    dismissEnabled: Boolean,
    onDismiss: () -> Unit,
    footer: @Composable RowScope.() -> Unit,
    body: @Composable ColumnScope.() -> Unit
) {
    val configuration = LocalConfiguration.current
    val isWide = SafetyModalSpec.isWideModal(configuration.screenWidthDp)
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val cardSurface = DressKitStyle.cardSurface()
    val borderColor = DressKitStyle.borderColor()

    Dialog(
        onDismissRequest = { if (dismissEnabled) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = dismissEnabled,
            dismissOnClickOutside = dismissEnabled,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val view = LocalView.current
        SideEffect {
            val win = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
            WindowCompat.setDecorFitsSystemWindows(win, false)
            @Suppress("DEPRECATION")
            win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }

        val sheetShape = if (isWide) {
            RoundedCornerShape(SafetyModalSpec.DESKTOP_MODAL_CORNER_DP.dp)
        } else {
            RoundedCornerShape(
                topStart = SafetyModalSpec.MOBILE_SHEET_TOP_CORNER_DP.dp,
                topEnd = SafetyModalSpec.MOBILE_SHEET_TOP_CORNER_DP.dp,
                bottomStart = 0.dp,
                bottomEnd = 0.dp
            )
        }

        val backdropModifier = if (isWide) {
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = SafetyModalSpec.SCRIM_ALPHA))
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(16.dp)
        } else {
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = SafetyModalSpec.SCRIM_ALPHA))
                .statusBarsPadding()
                .imePadding()
                .padding(top = 12.dp)
        }

        Box(
            modifier = backdropModifier
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = dismissEnabled,
                    onClick = onDismiss
                ),
            contentAlignment = if (isWide) Alignment.Center else Alignment.BottomCenter
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isWide) {
                            Modifier.widthIn(max = SafetyModalSpec.DESKTOP_MODAL_MAX_WIDTH_DP.dp)
                        } else {
                            Modifier
                        }
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                shape = sheetShape,
                color = cardSurface,
                border = BorderStroke(SafetyModalSpec.DIVIDER_THICKNESS_DP.dp, borderColor),
                shadowElevation = if (isWide) 16.dp else 10.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Header (1:1 PWA .modal-header: bold title on left, clean × close on right)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = title,
                            color = primaryInk,
                            fontSize = 17.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        IconButton(
                            onClick = { if (dismissEnabled) onDismiss() },
                            enabled = dismissEnabled,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = PwaCloseIcon,
                                contentDescription = closeContentDescription,
                                tint = secondaryInk,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    HorizontalDivider(
                        thickness = SafetyModalSpec.DIVIDER_THICKNESS_DP.dp,
                        color = borderColor
                    )

                    // Scrollable body pinned between header and footer
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        content = body
                    )

                    HorizontalDivider(
                        thickness = SafetyModalSpec.DIVIDER_THICKNESS_DP.dp,
                        color = borderColor
                    )

                    // Fixed footer (1:1 PWA .modal-footer)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isWide) {
                                    Modifier
                                } else {
                                    Modifier.windowInsetsPadding(WindowInsets.navigationBars.exclude(WindowInsets.ime))
                                }
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        content = footer
                    )
                }
            }
        }
    }
}

@Composable
private fun SafetySecondaryButton(
    text: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val primaryInk = DressKitStyle.primaryInk()
    val cardSurface = DressKitStyle.cardSurface()
    val borderColor = DressKitStyle.borderColor()
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 42.dp),
        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = cardSurface,
            contentColor = primaryInk,
            disabledContainerColor = cardSurface,
            disabledContentColor = primaryInk.copy(alpha = 0.45f)
        ),
        border = BorderStroke(1.dp, borderColor),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SafetyPrimaryButton(
    text: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = DressKitStyle.buttonBg()
    val fg = DressKitStyle.buttonFg()
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 42.dp),
        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
        colors = ButtonDefaults.buttonColors(
            containerColor = bg,
            contentColor = fg,
            disabledContainerColor = bg.copy(alpha = 0.45f),
            disabledContentColor = fg.copy(alpha = 0.70f)
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SafetyDangerOutlineButton(
    text: String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val danger = DressKitStyle.dangerColor()
    val cardSurface = DressKitStyle.cardSurface()
    val contentTint = if (enabled) danger else danger.copy(alpha = 0.45f)
    val borderTint = danger.copy(alpha = if (enabled) SafetyModalSpec.DANGER_OUTLINE_BORDER_ALPHA else 0.35f)
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 42.dp),
        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = cardSurface,
            contentColor = danger,
            disabledContainerColor = cardSurface,
            disabledContentColor = danger.copy(alpha = 0.45f)
        ),
        border = BorderStroke(1.dp, borderTint),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentTint,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = contentTint,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SafetyStyledTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    enabled: Boolean = true,
    singleLine: Boolean = false,
    minLines: Int = if (singleLine) 1 else 3,
    maxLines: Int = if (singleLine) 1 else 4,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    modifier: Modifier = Modifier
) {
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val accent = DressKitStyle.accentColor()
    val cardSurface = DressKitStyle.cardSurface()
    val borderColor = DressKitStyle.borderColor()
    var focused by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
        color = cardSurface,
        border = BorderStroke(1.dp, if (focused) accent else borderColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (singleLine) Modifier else Modifier.heightIn(min = 72.dp))
                .padding(horizontal = 13.dp, vertical = 11.dp),
            contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = secondaryInk.copy(alpha = 0.72f),
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = singleLine,
                minLines = minLines,
                maxLines = maxLines,
                visualTransformation = visualTransformation,
                cursorBrush = SolidColor(accent),
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = primaryInk,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
            )
        }
    }
}

@Composable
private fun ReportReasonPillRow(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val accent = DressKitStyle.accentColor()
    val bgColor = if (selected) DressKitStyle.accentSoft() else DressKitStyle.secondarySurface()
    val borderColor = if (selected) accent else DressKitStyle.borderColor()
    val ringColor = if (selected) accent else secondaryInk.copy(alpha = 0.58f)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SafetyModalSpec.REASON_PILL_CORNER_DP.dp))
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(SafetyModalSpec.REASON_PILL_CORNER_DP.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (selected) 1.8.dp else 1.5.dp,
                        color = ringColor,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                }
            }
            Text(
                text = label,
                color = primaryInk,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun BanStatusBannerCard(
    ban: BanStatusRecord?,
    lang: AppLanguage,
    modifier: Modifier = Modifier
) {
    if (ban == null || !SafetyAndModerationService.isBanActive(ban)) return
    val danger = DressKitStyle.dangerColor()
    val primaryInk = DressKitStyle.primaryInk()
    val title = if (ban.mode == "banned") {
        localizedText(lang, "Sosyal Erişim Kısıtlı", "Social Access Restricted")
    } else {
        localizedText(lang, "Hesabın Geçici Olarak Susturuldu", "Account Temporarily Muted")
    }
    val message = remember(ban, lang) { SafetyAndModerationService.formatBanStatusMessage(ban, lang) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(DressKitStyle.cardCorner()),
        color = danger.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, danger.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = PwaWarningIcon,
                contentDescription = null,
                tint = danger,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = danger
                )
                Text(
                    text = message,
                    fontSize = 12.sp,
                    lineHeight = 17.5.sp,
                    color = primaryInk
                )
            }
        }
    }
}

@Composable
fun CommunityGuidelinesConsentDialog(
    lang: AppLanguage,
    onAccepted: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val accent = DressKitStyle.accentColor()
    var checked by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    SafetyModalSheetContainer(
        title = localizedText(lang, "Topluluk Kuralları", "Community Guidelines"),
        closeContentDescription = localizedText(lang, "Kapat", "Close"),
        dismissEnabled = !busy,
        onDismiss = onDismiss,
        footer = {
            SafetySecondaryButton(
                text = localizedText(lang, "Vazgeç", "Cancel"),
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = onDismiss
            )
            SafetyPrimaryButton(
                text = localizedText(lang, "Kabul Et ve Devam Et", "Accept & Continue"),
                enabled = checked && !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    if (!checked || busy) return@SafetyPrimaryButton
                    busy = true
                    scope.launch {
                        runCatching { SafetyAndModerationService.recordCommunityGuidelinesAcceptance(context) }
                        busy = false
                        onAccepted()
                    }
                }
            )
        }
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(DressKitStyle.cardCorner()),
            color = DressKitStyle.accentSoft(),
            border = BorderStroke(1.dp, accent)
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = PwaShieldIcon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(20.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = localizedText(
                            lang,
                            "Güvenli ve Saygılı Bir Stil Topluluğu",
                            "A Safe & Respectful Style Community"
                        ),
                        color = primaryInk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = localizedText(
                            lang,
                            "Dolabım Sosyal alanında herkes için güvenli bir ortam sağlamak amacıyla aşağıdaki kurallara sıfır tolerans uygulanır:",
                            "To keep Dolabım Social safe for everyone, we enforce a zero-tolerance policy against the following:"
                        ),
                        color = primaryInk,
                        fontSize = 12.5.sp,
                        lineHeight = 18.5.sp
                    )
                }
            }
        }

        Column(
            modifier = Modifier.padding(start = 6.dp, top = 2.dp, bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val bullets = listOf(
                localizedText(lang, "• Çıplaklık, cinsel içerik veya müstehcen paylaşımlar kesinlikle yasaktır.", "• Nudity, sexual content, or explicit material is strictly prohibited."),
                localizedText(lang, "• Şiddet, tehdit, nefret söylemi, küfür, hakaret ve tacize izin verilmez.", "• Violence, threats, hate speech, profanity, harassment, or bullying are not allowed."),
                localizedText(lang, "• Spam, dolandırıcılık, yasa dışı bahis ve zararlı bağlantılar engellenir.", "• Spam, scams, illegal gambling, and malicious links are blocked."),
                localizedText(lang, "• Çocuk güvenliği ihlallerine karşı mutlak sıfır tolerans uygulanır ve ihlal eden hesaplar kalıcı olarak kapatılır.", "• Zero tolerance applies to child safety violations; offending accounts are permanently terminated.")
            )
            bullets.forEach { bullet ->
                Text(
                    text = bullet,
                    color = primaryInk,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = localizedText(
                    lang,
                    "Rahatsız edici içerikleri tek dokunuşla şikayet edebilir ve ilgili kullanıcıları engelleyebilirsin. İhlal eden hesaplar kalıcı olarak kapatılır.",
                    "You can report objectionable content and block users with one tap. Accounts violating these rules are permanently suspended."
                ),
                color = secondaryInk,
                fontSize = 11.5.sp,
                lineHeight = 16.5.sp
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = localizedText(lang, "Gizlilik & Kurallar", "Privacy & Guidelines"),
                    color = accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable {
                        SecurityGuards.openExternalUrlSafely(context, PRIVACY_WEB_URL)
                    }
                )
                Text(
                    text = localizedText(lang, "Çocuk Güvenliği", "Child Safety"),
                    color = accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable {
                        SecurityGuards.openExternalUrlSafely(context, CHILD_SAFETY_WEB_URL)
                    }
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = !busy) { checked = !checked }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = { if (!busy) checked = it },
                colors = CheckboxDefaults.colors(
                    checkedColor = accent,
                    checkmarkColor = Color.White
                )
            )
            Text(
                text = localizedText(
                    lang,
                    "Topluluk Kurallarını ve sıfır tolerans politikasını okudum, kabul ediyorum.",
                    "I have read and agree to the Community Guidelines and zero-tolerance policy."
                ),
                color = primaryInk,
                fontSize = 12.5.sp,
                lineHeight = 17.5.sp
            )
        }
    }
}

@Composable
fun BlockUserConfirmDialog(
    lang: AppLanguage,
    targetLabel: String,
    busy: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val primaryInk = DressKitStyle.primaryInk()
    SafetyModalSheetContainer(
        title = localizedText(lang, "Kullanıcıyı Engelle", "Block User"),
        closeContentDescription = localizedText(lang, "Kapat", "Close"),
        dismissEnabled = !busy,
        onDismiss = onDismiss,
        footer = {
            SafetySecondaryButton(
                text = localizedText(lang, "Vazgeç", "Cancel"),
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = onDismiss
            )
            SafetyDangerOutlineButton(
                text = localizedText(lang, "Engelle", "Block"),
                icon = PwaBlockIcon,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = onConfirm
            )
        }
    ) {
        Text(
            text = localizedText(
                lang,
                "$targetLabel engellensin mi? Takipler kaldırılır ve birbirinizin içeriklerini göremezsiniz.",
                "Block $targetLabel? Follow relations will be removed and you won't see each other's content."
            ),
            color = primaryInk,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
    }
}

@Composable
fun ReportContentDialog(
    lang: AppLanguage,
    targetType: String,
    targetId: String,
    targetOwnerUid: String,
    targetOwnerUsername: String = "",
    convId: String = "",
    snapshotText: String = "",
    onReported: () -> Unit = {},
    onBlocked: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val accent = DressKitStyle.accentColor()
    val danger = DressKitStyle.dangerColor()

    var selectedReason by remember { mutableStateOf(ReportReason.NUDITY) }
    var details by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    var blockBusy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val ownerHandle = remember(targetOwnerUsername, lang) {
        val clean = targetOwnerUsername.trim().trimStart('@')
        if (clean.isNotEmpty()) "@$clean" else localizedText(lang, "bu kullanıcı", "this user")
    }

    SafetyModalSheetContainer(
        title = ReportContentUiCopy.title(lang),
        closeContentDescription = localizedText(lang, "Kapat", "Close"),
        dismissEnabled = !busy && !blockBusy,
        onDismiss = onDismiss,
        footer = {
            if (submitted) {
                SafetyPrimaryButton(
                    text = ReportContentUiCopy.doneLabel(lang),
                    enabled = !blockBusy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onDismiss
                )
            } else {
                SafetySecondaryButton(
                    text = ReportContentUiCopy.cancelLabel(lang),
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss
                )
                SafetyDangerOutlineButton(
                    text = if (busy) ReportContentUiCopy.submittingLabel(lang) else ReportContentUiCopy.submitLabel(lang),
                    icon = PwaFlagIcon,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (busy) return@SafetyDangerOutlineButton
                        errorMsg = null
                        busy = true
                        scope.launch {
                            val profile = SocialProfileService.loadLocalProfile(context)
                            SafetyAndModerationService.submitUgcReport(
                                context = context,
                                reporterProfile = profile,
                                targetType = targetType,
                                targetId = targetId,
                                targetOwnerUid = targetOwnerUid,
                                targetOwnerUsername = targetOwnerUsername,
                                convId = convId,
                                reason = selectedReason,
                                details = details,
                                snapshotText = snapshotText,
                                lang = lang
                            ).onSuccess {
                                busy = false
                                submitted = true
                                onReported()
                            }.onFailure { err ->
                                busy = false
                                errorMsg = err.message?.removePrefix("USERNAME_REQUIRED:")
                                    ?: localizedText(lang, "Şikayet gönderilemedi.", "Could not submit report.")
                            }
                        }
                    }
                )
            }
        }
    ) {
        if (submitted) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(DressKitStyle.cardCorner()),
                color = DressKitStyle.accentSoft(),
                border = BorderStroke(1.dp, accent)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = PwaCheckCircleIcon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = ReportContentUiCopy.submittedTitle(lang),
                        color = primaryInk,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = ReportContentUiCopy.submittedBody(lang),
                        color = primaryInk,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }

            SafetyDangerOutlineButton(
                text = ReportContentUiCopy.blockUserButtonLabel(lang, ownerHandle),
                icon = PwaBlockIcon,
                enabled = !blockBusy,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (blockBusy) return@SafetyDangerOutlineButton
                    blockBusy = true
                    scope.launch {
                        SocialProfileService.blockUser(context, targetOwnerUid)
                            .onSuccess {
                                Toast.makeText(
                                    context,
                                    localizedText(lang, "Kullanıcı engellendi", "User blocked"),
                                    Toast.LENGTH_SHORT
                                ).show()
                                onBlocked(targetOwnerUid)
                                onDismiss()
                            }
                            .onFailure { err ->
                                Toast.makeText(
                                    context,
                                    err.message ?: localizedText(lang, "Engellenemedi", "Could not block user"),
                                    Toast.LENGTH_SHORT
                                ).show()
                                blockBusy = false
                            }
                    }
                }
            )
        } else {
            Text(
                text = ReportContentUiCopy.description(lang),
                color = secondaryInk,
                fontSize = 12.5.sp,
                lineHeight = 18.sp
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ReportContentUiCopy.reasons().forEach { reason ->
                    ReportReasonPillRow(
                        label = localizedText(lang, reason.labelTr, reason.labelEn),
                        selected = selectedReason == reason,
                        enabled = !busy,
                        onClick = { selectedReason = reason }
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = ReportContentUiCopy.detailsLabel(lang),
                    color = secondaryInk,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )
                SafetyStyledTextField(
                    value = details,
                    onValueChange = { details = it.take(SafetyModalSpec.DETAILS_MAX_LENGTH) },
                    placeholder = ReportContentUiCopy.detailsPlaceholder(lang),
                    enabled = !busy,
                    singleLine = false,
                    minLines = 3,
                    maxLines = 4
                )
            }

            if (!errorMsg.isNullOrBlank()) {
                Text(
                    text = errorMsg.orEmpty(),
                    color = danger,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
            }
        }
    }
}

@Composable
fun PermanentDeleteAccountDialog(
    lang: AppLanguage,
    onDeleted: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val danger = DressKitStyle.dangerColor()

    var step by remember { mutableIntStateOf(1) }
    var hasPasswordProvider by remember { mutableStateOf(AnalyticsService.isEmailLinked(context)) }
    val linkedEmail = remember { AnalyticsService.getAuthEmail(context) }
    val localUsername = remember { SocialProfileService.loadLocalProfile(context).username }

    var passwordInput by remember { mutableStateOf("") }
    var confirmTextInput by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val providers = SafetyAndModerationService.lookupCurrentAccountProviders(context)
        if (providers.isNotEmpty()) {
            hasPasswordProvider = "password" in providers
        }
    }

    SafetyModalSheetContainer(
        title = localizedText(lang, "Hesabımı Kalıcı Olarak Sil", "Permanently Delete Account"),
        closeContentDescription = localizedText(lang, "Kapat", "Close"),
        dismissEnabled = !busy,
        onDismiss = onDismiss,
        footer = {
            if (step == 1) {
                SafetySecondaryButton(
                    text = localizedText(lang, "Vazgeç", "Cancel"),
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss
                )
                SafetyDangerOutlineButton(
                    text = localizedText(lang, "Devam Et", "Continue"),
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    onClick = { step = 2 }
                )
            } else {
                SafetySecondaryButton(
                    text = localizedText(lang, "Geri", "Back"),
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        step = 1
                        errorMsg = null
                    }
                )
                SafetyDangerOutlineButton(
                    text = if (busy) localizedText(lang, "Siliniyor...", "Deleting...")
                    else localizedText(lang, "Hesabı Kalıcı Sil", "Delete Permanently"),
                    icon = PwaDeleteOutlineIcon,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (busy) return@SafetyDangerOutlineButton
                        errorMsg = null
                        busy = true
                        scope.launch {
                            SafetyAndModerationService.deleteCurrentAccountPermanently(
                                context = context,
                                password = passwordInput,
                                confirmationText = confirmTextInput,
                                lang = lang
                            ).onSuccess {
                                busy = false
                                Toast.makeText(
                                    context,
                                    localizedText(lang, "Hesabın kalıcı olarak silindi.", "Your account has been permanently deleted."),
                                    Toast.LENGTH_LONG
                                ).show()
                                onDeleted()
                                onDismiss()
                            }.onFailure { err ->
                                busy = false
                                errorMsg = err.message ?: localizedText(lang, "Hesap silinemedi.", "Could not delete account.")
                            }
                        }
                    }
                )
            }
        }
    ) {
        if (step == 1) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(DressKitStyle.cardCorner()),
                color = danger.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, danger.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = PwaWarningIcon,
                            contentDescription = null,
                            tint = danger,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = localizedText(lang, "Bu İşlem Geri Alınamaz", "This Action Cannot Be Undone"),
                            color = danger,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = localizedText(
                            lang,
                            "Sosyal hesabın${if (localUsername.isNotBlank()) " (@$localUsername)" else ""} kalıcı olarak silinecektir:",
                            "Your social account${if (localUsername.isNotBlank()) " (@$localUsername)" else ""} will be permanently deleted:"
                        ),
                        color = primaryInk,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp
                    )
                    Text(
                        text = localizedText(
                            lang,
                            "• Kullanıcı adın, profilin, vitrinin ve biyografin\n• Tüm sosyal gönderilerin, yorumların, takiplerin ve bildirimlerin\n• Firebase kimlik doğrulama hesabın",
                            "• Your username, profile, showcase, and bio\n• All your social posts, comments, follows, and notifications\n• Your Firebase authentication account"
                        ),
                        color = primaryInk,
                        fontSize = 12.sp,
                        lineHeight = 17.5.sp
                    )
                    Text(
                        text = localizedText(
                            lang,
                            "Not: Yalnızca bu cihazda yerel saklanan dolap kıyafetlerin ve kombinlerin korunur.",
                            "Note: Local wardrobe items and outfits stored only on this device remain untouched."
                        ),
                        color = secondaryInk,
                        fontSize = 11.5.sp,
                        lineHeight = 16.5.sp
                    )
                }
            }
        } else {
            if (hasPasswordProvider && linkedEmail.isNotBlank()) {
                Text(
                    text = localizedText(
                        lang,
                        "Son onay için $linkedEmail hesabının mevcut şifresini gir:",
                        "Enter the current password for $linkedEmail to confirm permanent deletion:"
                    ),
                    color = secondaryInk,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
                SafetyStyledTextField(
                    value = passwordInput,
                    onValueChange = { passwordInput = it },
                    placeholder = localizedText(lang, "Mevcut şifren", "Current password"),
                    enabled = !busy,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation()
                )
            } else {
                Text(
                    text = localizedText(
                        lang,
                        "Son onay için aşağıdaki kutuya büyük harflerle SİL yaz:",
                        "Type DELETE in the box below to confirm permanent deletion:"
                    ),
                    color = secondaryInk,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
                SafetyStyledTextField(
                    value = confirmTextInput,
                    onValueChange = { confirmTextInput = it.take(16) },
                    placeholder = localizedText(lang, "SİL", "DELETE"),
                    enabled = !busy,
                    singleLine = true
                )
            }
            if (!errorMsg.isNullOrBlank()) {
                Text(
                    text = errorMsg.orEmpty(),
                    color = danger,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
            }
        }
    }
}

/**
 * Compact flag button placed beside AI-generated outputs so users can report inappropriate
 * or inaccurate AI images in one tap (Google Play AI-Generated Content Policy).
 */
@Composable
fun AiOutputReportButton(
    lang: AppLanguage,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val secondaryInk = DressKitStyle.secondaryInk()
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(DressKitStyle.chipCorner()),
        color = DressKitStyle.secondarySurface(),
        border = BorderStroke(1.dp, DressKitStyle.borderColor())
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = PwaFlagIcon,
                contentDescription = null,
                tint = secondaryInk,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = localizedText(
                    lang,
                    "Sonucu Bildir",
                    "Report Output",
                    "Ergebnis melden",
                    "Signaler le résultat",
                    "Informar resultado",
                    "举报生成结果"
                ),
                style = MaterialTheme.typography.labelSmall,
                color = secondaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Google Play AI-Generated Content Policy report modal for AI Studio & 3D Try-On outputs.
 * Allows any user to flag inappropriate or inaccurate AI outputs and immediately hides the
 * reported AI output on submission without deleting the user's original garment photos.
 */
@Composable
fun AiOutputReportDialog(
    lang: AppLanguage,
    surfaceKey: String,
    onReported: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val accent = DressKitStyle.accentColor()

    var selectedReason by remember { mutableStateOf(AiOutputReportReason.INAPPROPRIATE) }
    var details by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }

    SafetyModalSheetContainer(
        title = localizedText(
            lang,
            "AI Sonucunu Bildir",
            "Report AI Output",
            "KI-Ergebnis melden",
            "Signaler le résultat IA",
            "Informar resultado de IA",
            "举报 AI 生成结果"
        ),
        closeContentDescription = localizedText(lang, "Kapat", "Close"),
        dismissEnabled = true,
        onDismiss = onDismiss,
        footer = {
            if (submitted) {
                SafetyPrimaryButton(
                    text = ReportContentUiCopy.doneLabel(lang),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onDismiss
                )
            } else {
                SafetySecondaryButton(
                    text = ReportContentUiCopy.cancelLabel(lang),
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss
                )
                SafetyDangerOutlineButton(
                    text = localizedText(
                        lang,
                        "Bildir",
                        "Report",
                        "Melden",
                        "Signaler",
                        "Informar",
                        "提交举报"
                    ),
                    icon = PwaFlagIcon,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        SafetyAndModerationService.submitAiOutputReport(
                            context = context,
                            surface = surfaceKey,
                            reason = selectedReason,
                            details = details
                        )
                        submitted = true
                        onReported()
                    }
                )
            }
        }
    ) {
        if (submitted) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(DressKitStyle.cardCorner()),
                color = DressKitStyle.accentSoft(),
                border = BorderStroke(1.dp, accent)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = PwaCheckCircleIcon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = localizedText(
                            lang,
                            "Bildirimin Alındı",
                            "Feedback Received",
                            "Meldung erhalten",
                            "Signalement reçu",
                            "Informe recibido",
                            "已收到举报"
                        ),
                        color = primaryInk,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = localizedText(
                            lang,
                            "Yapay zeka sonuçlarını güvenli ve doğru tutmamıza yardım ettiğin için teşekkürler. Bu AI çıktısı ekranından gizlendi.",
                            "Thank you for helping keep AI outputs safe and accurate. This AI output has been hidden from your view.",
                            "Danke für deine Hilfe. Dieses KI-Ergebnis wurde ausgeblendet.",
                            "Merci pour votre aide. Ce résultat IA a été masqué.",
                            "Gracias por ayudarnos. Este resultado de IA se ha ocultado.",
                            "感谢你的反馈，该 AI 生成结果已从当前视图隐藏。"
                        ),
                        color = primaryInk,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            Text(
                text = localizedText(
                    lang,
                    "Uygunsuz, hatalı veya beklenmedik bir yapay zeka sonucu gördüysen sebebini seçerek bildirebilirsin. Bildirildiğinde bu AI çıktısı ekranından kaldırılır.",
                    "If an AI-generated image looks inappropriate, unsafe, or inaccurate, select a reason to report it. The AI output will be hidden immediately.",
                    "Wenn ein KI-Bild unangemessen oder fehlerhaft ist, wähle einen Grund zum Melden aus.",
                    "Si une image IA semble inappropriée ou inexacte, sélectionnez une raison pour la signaler.",
                    "Si una imagen generada por IA es inapropiada o incorrecta, selecciona un motivo para informarla.",
                    "如果 AI 生成的图片存在不当或异常内容，请选择原因并举报。"
                ),
                color = secondaryInk,
                fontSize = 12.5.sp,
                lineHeight = 18.sp
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AiOutputReportReason.entries.forEach { reason ->
                    ReportReasonPillRow(
                        label = localizedText(lang, reason.labelTr, reason.labelEn),
                        selected = selectedReason == reason,
                        enabled = true,
                        onClick = { selectedReason = reason }
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = ReportContentUiCopy.detailsLabel(lang),
                    color = secondaryInk,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )
                SafetyStyledTextField(
                    value = details,
                    onValueChange = { details = it.take(SafetyModalSpec.DETAILS_MAX_LENGTH) },
                    placeholder = ReportContentUiCopy.detailsPlaceholder(lang),
                    enabled = true,
                    singleLine = false,
                    minLines = 2,
                    maxLines = 4
                )
            }
        }
    }
}
