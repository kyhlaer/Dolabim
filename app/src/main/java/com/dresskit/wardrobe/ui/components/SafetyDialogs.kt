package com.dresskit.wardrobe.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dresskit.wardrobe.data.AnalyticsService
import com.dresskit.wardrobe.data.BanStatusRecord
import com.dresskit.wardrobe.data.ReportReason
import com.dresskit.wardrobe.data.SafetyAndModerationService
import com.dresskit.wardrobe.data.SecurityGuards
import com.dresskit.wardrobe.data.SocialProfileService
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import kotlinx.coroutines.launch

const val PRIVACY_WEB_URL = "https://kyhlaer.github.io/Dolabim/privacy.html"
const val DELETE_ACCOUNT_WEB_URL = "https://kyhlaer.github.io/Dolabim/delete-account.html"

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
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = danger,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = danger
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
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
    var checked by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = DressKitStyle.cardSurface(),
        icon = {
            Icon(
                imageVector = Icons.Outlined.Shield,
                contentDescription = null,
                tint = DressKitStyle.accentColor(),
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = localizedText(lang, "Topluluk Kuralları", "Community Guidelines"),
                color = primaryInk,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = localizedText(
                        lang,
                        "Dolabım Sosyal alanında herkes için güvenli bir ortam sağlamak amacıyla aşağıdaki kurallara sıfır tolerans uygulanır:",
                        "To keep Dolabım Social safe for everyone, we enforce a zero-tolerance policy against the following:"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = primaryInk
                )
                val bullets = listOf(
                    localizedText(lang, "• Çıplaklık, cinsel içerik veya müstehcen paylaşımlar kesinlikle yasaktır.", "• Nudity, sexual content, or explicit material is strictly prohibited."),
                    localizedText(lang, "• Şiddet, tehdit, nefret söylemi, küfür, hakaret ve tacize izin verilmez.", "• Violence, threats, hate speech, profanity, harassment, or bullying are not allowed."),
                    localizedText(lang, "• Spam, dolandırıcılık, yasa dışı bahis ve zararlı bağlantılar engellenir.", "• Spam, scams, illegal gambling, and malicious links are blocked."),
                    localizedText(lang, "• Çocuk güvenliği ihlallerine karşı mutlak sıfır tolerans uygulanır ve ihlal eden hesaplar kalıcı olarak kapatılır.", "• Zero tolerance applies to child safety violations; offending accounts are permanently terminated.")
                )
                bullets.forEach { b ->
                    Text(text = b, style = MaterialTheme.typography.bodySmall, color = primaryInk)
                }
                Text(
                    text = localizedText(lang, "Gizlilik Politikası ve Kurallar", "Privacy Policy & Guidelines"),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = DressKitStyle.accentColor(),
                    modifier = Modifier.clickable {
                        SecurityGuards.openExternalUrlSafely(context, PRIVACY_WEB_URL)
                    }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !busy) { checked = !checked }
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { if (!busy) checked = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = DressKitStyle.accentColor(),
                            checkmarkColor = Color.White
                        )
                    )
                    Text(
                        text = localizedText(
                            lang,
                            "Topluluk Kurallarını ve sıfır tolerans politikasını okudum, kabul ediyorum.",
                            "I have read and agree to the Community Guidelines and zero-tolerance policy."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryInk
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!checked || busy) return@Button
                    busy = true
                    scope.launch {
                        runCatching { SafetyAndModerationService.recordCommunityGuidelinesAcceptance(context) }
                        busy = false
                        onAccepted()
                    }
                },
                enabled = checked && !busy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DressKitStyle.buttonBg(),
                    contentColor = DressKitStyle.buttonFg()
                )
            ) {
                Text(localizedText(lang, "Kabul Et ve Devam Et", "Accept & Continue"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(localizedText(lang, "Vazgeç", "Cancel"), color = primaryInk)
            }
        }
    )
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

    AlertDialog(
        onDismissRequest = { if (!busy && !blockBusy) onDismiss() },
        containerColor = DressKitStyle.cardSurface(),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (submitted) Icons.Outlined.CheckCircle else Icons.Outlined.Flag,
                    contentDescription = null,
                    tint = if (submitted) DressKitStyle.accentColor() else danger,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = if (submitted) {
                        localizedText(lang, "Şikayetin İletildi", "Report Submitted")
                    } else {
                        localizedText(lang, "İçeriği Şikayet Et", "Report Content")
                    },
                    color = primaryInk,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            if (submitted) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = localizedText(
                            lang,
                            "Topluluğumuzu güvende tutmaya yardım ettiğin için teşekkürler. Bu içerik senin ekranından anında gizlendi.",
                            "Thank you for helping keep our community safe. This content has been hidden from your view."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = primaryInk,
                        textAlign = TextAlign.Center
                    )
                    OutlinedButton(
                        onClick = {
                            if (blockBusy) return@OutlinedButton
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
                        },
                        enabled = !blockBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        border = BorderStroke(1.dp, danger)
                    ) {
                        Icon(Icons.Outlined.Block, contentDescription = null, tint = danger, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = localizedText(lang, "Bu Kullanıcıyı Engelle ($ownerHandle)", "Block This User ($ownerHandle)"),
                            color = danger,
                            fontSize = 12.5.sp
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = localizedText(
                            lang,
                            "Şikayet sebebini seç. Bu içerik senin ekranından anında gizlenir.",
                            "Select a reason. This content will be hidden from your view immediately."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryInk
                    )
                    ReportReason.entries.forEach { reason ->
                        val selected = selectedReason == reason
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !busy) { selectedReason = reason },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) DressKitStyle.accentSoft() else DressKitStyle.secondarySurface(),
                            border = BorderStroke(
                                1.dp,
                                if (selected) DressKitStyle.accentColor() else DressKitStyle.borderColor()
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { if (!busy) selectedReason = reason },
                                    colors = RadioButtonDefaults.colors(selectedColor = DressKitStyle.accentColor())
                                )
                                Text(
                                    text = localizedText(lang, reason.labelTr, reason.labelEn),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = primaryInk
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = details,
                        onValueChange = { details = it.take(240) },
                        enabled = !busy,
                        label = {
                            Text(localizedText(lang, "Ek açıklama (isteğe bağlı)", "Additional details (optional)"))
                        },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!errorMsg.isNullOrBlank()) {
                        Text(
                            text = errorMsg.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = danger
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (submitted) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DressKitStyle.buttonBg(),
                        contentColor = DressKitStyle.buttonFg()
                    )
                ) {
                    Text(localizedText(lang, "Tamam", "Done"))
                }
            } else {
                Button(
                    onClick = {
                        if (busy) return@Button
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
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = danger, contentColor = Color.White)
                ) {
                    Text(
                        if (busy) localizedText(lang, "Gönderiliyor...", "Submitting...")
                        else localizedText(lang, "Şikayet Et", "Submit Report")
                    )
                }
            }
        },
        dismissButton = {
            if (!submitted) {
                TextButton(onClick = onDismiss, enabled = !busy) {
                    Text(localizedText(lang, "Vazgeç", "Cancel"), color = primaryInk)
                }
            }
        }
    )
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

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = DressKitStyle.cardSurface(),
        icon = {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = null,
                tint = danger,
                modifier = Modifier.size(26.dp)
            )
        },
        title = {
            Text(
                text = localizedText(lang, "Hesabımı Kalıcı Olarak Sil", "Permanently Delete Account"),
                color = primaryInk,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (step == 1) {
                    Text(
                        text = localizedText(
                            lang,
                            "Bu işlem geri alınamaz. Sosyal hesabın${if (localUsername.isNotBlank()) " (@$localUsername)" else ""} ve ilişkili bulut verilerin kalıcı olarak silinecek:",
                            "This action cannot be undone. Your social account${if (localUsername.isNotBlank()) " (@$localUsername)" else ""} and cloud data will be permanently deleted:"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = primaryInk
                    )
                    Text(
                        text = localizedText(
                            lang,
                            "• Kullanıcı adın, profilin, biyografin ve vitrinin\n• Tüm gönderilerin, yorumların, takiplerin ve bildirimlerin\n• Firebase kimlik doğrulama hesabın",
                            "• Your username, profile, bio, and showcase\n• All your posts, comments, follows, and notifications\n• Your Firebase authentication account"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = primaryInk
                    )
                    Text(
                        text = localizedText(
                            lang,
                            "Not: Yalnızca bu cihazda yerel saklanan dolap kıyafetlerin ve kombinlerin silinmez.",
                            "Note: Local wardrobe items and outfits stored only on this device remain safe."
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryInk
                    )
                } else {
                    if (hasPasswordProvider && linkedEmail.isNotBlank()) {
                        Text(
                            text = localizedText(
                                lang,
                                "Son onay için $linkedEmail hesabının mevcut şifresini gir:",
                                "Enter the current password for $linkedEmail to confirm permanent deletion:"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = primaryInk
                        )
                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it },
                            enabled = !busy,
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            label = { Text(localizedText(lang, "Mevcut şifren", "Current password")) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = localizedText(
                                lang,
                                "Son onay için aşağıdaki kutuya büyük harflerle SİL yaz:",
                                "Type DELETE in the box below to confirm permanent deletion:"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = primaryInk
                        )
                        OutlinedTextField(
                            value = confirmTextInput,
                            onValueChange = { confirmTextInput = it.take(16) },
                            enabled = !busy,
                            singleLine = true,
                            label = { Text(localizedText(lang, "SİL", "DELETE")) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (!errorMsg.isNullOrBlank()) {
                        Text(
                            text = errorMsg.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = danger
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (step == 1) {
                Button(
                    onClick = { step = 2 },
                    colors = ButtonDefaults.buttonColors(containerColor = danger, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(localizedText(lang, "Devam Et", "Continue"))
                }
            } else {
                Button(
                    onClick = {
                        if (busy) return@Button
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
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = danger, contentColor = Color.White)
                ) {
                    Text(
                        if (busy) localizedText(lang, "Siliniyor...", "Deleting...")
                        else localizedText(lang, "Hesabı Kalıcı Sil", "Delete Permanently")
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (step == 2 && !busy) {
                        step = 1
                        errorMsg = null
                    } else {
                        onDismiss()
                    }
                },
                enabled = !busy
            ) {
                Text(
                    if (step == 2) localizedText(lang, "Geri", "Back")
                    else localizedText(lang, "Vazgeç", "Cancel"),
                    color = primaryInk
                )
            }
        }
    )
}
