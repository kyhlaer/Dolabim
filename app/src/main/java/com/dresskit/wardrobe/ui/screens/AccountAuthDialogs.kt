package com.dresskit.wardrobe.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dresskit.wardrobe.data.AccountAuthService
import com.dresskit.wardrobe.data.AnalyticsService
import com.dresskit.wardrobe.data.SocialProfileService
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.LocalProfileConfig
import com.dresskit.wardrobe.model.Outfit
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.theme.DressKitColors
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import com.dresskit.wardrobe.ui.theme.LocalAppLanguage
import kotlinx.coroutines.launch

enum class AccountAuthMode {
    REGISTER,
    LOGIN,
    RESET
}

@Composable
private fun AuthPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    var visible by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.take(128)) },
        singleLine = true,
        placeholder = { Text(placeholder, color = secondaryInk) },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    imageVector = if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = localizedText(lang, "Şifreyi göster/gizle", "Show/hide password"),
                    tint = secondaryInk,
                    modifier = Modifier.size(20.dp)
                )
            }
        },
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = primaryInk,
            unfocusedTextColor = primaryInk,
            focusedContainerColor = DressKitStyle.cardSurface(),
            unfocusedContainerColor = DressKitStyle.cardSurface(),
            focusedBorderColor = DressKitStyle.accentColor(),
            unfocusedBorderColor = DressKitStyle.borderColor()
        ),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
fun AddEmailPasswordDialog(
    username: String = "",
    onLinked: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp)
                .heightIn(max = 620.dp)
                .imePadding(),
            shape = RoundedCornerShape(DressKitStyle.cardCorner()),
            color = DressKitStyle.cardSurface(),
            border = BorderStroke(1.dp, DressKitStyle.borderColor())
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = localizedText(lang, "Hesabına E-posta & Şifre Ekle", "Add Email & Password"),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = primaryInk
                        )
                        if (username.isNotBlank()) {
                            Text("@$username", style = MaterialTheme.typography.labelMedium, color = DressKitStyle.accentColor())
                        }
                    }
                    IconButton(onClick = { if (!busy) onDismiss() }) {
                        Icon(Icons.Outlined.Close, contentDescription = null, tint = primaryInk)
                    }
                }

                Text(
                    text = localizedText(
                        lang,
                        "Mevcut profilini, gönderilerini, takipçilerini ve mesajlarını hiç kaybetmeden hesabına e-posta ve şifre ekle. Böylece PC, Web ve Android'den aynı hesabına giriş yapabilirsin.",
                        "Add an email and password without losing your profile, posts, followers, or messages so you can sign in across PC, Web, and Android."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryInk
                )

                Text(localizedText(lang, "E-posta Adresi", "Email Address"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it.take(160); errorMsg = null },
                    singleLine = true,
                    placeholder = { Text("ornek@eposta.com", color = secondaryInk) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = primaryInk,
                        unfocusedTextColor = primaryInk,
                        focusedContainerColor = DressKitStyle.cardSurface(),
                        unfocusedContainerColor = DressKitStyle.cardSurface(),
                        focusedBorderColor = DressKitStyle.accentColor(),
                        unfocusedBorderColor = DressKitStyle.borderColor()
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(localizedText(lang, "Şifre (en az 6 karakter)", "Password (min 6 characters)"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                AuthPasswordField(
                    value = password,
                    onValueChange = { password = it; errorMsg = null },
                    placeholder = localizedText(lang, "En az 6 karakter", "At least 6 characters")
                )

                Text(localizedText(lang, "Şifre Tekrar", "Confirm Password"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                AuthPasswordField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it; errorMsg = null },
                    placeholder = localizedText(lang, "Şifreni tekrar gir", "Re-enter password")
                )

                if (!errorMsg.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = DressKitStyle.dangerColor().copy(alpha = 0.11f),
                        border = BorderStroke(1.dp, DressKitStyle.dangerColor().copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMsg!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = DressKitStyle.dangerColor(),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { if (!busy) onDismiss() },
                        enabled = !busy,
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(localizedText(lang, "Vazgeç", "Cancel"), color = primaryInk)
                    }
                    Button(
                        onClick = {
                            if (busy) return@Button
                            val cleanEmail = email.trim().lowercase()
                            if (!AccountAuthService.isValidEmail(cleanEmail)) {
                                errorMsg = localizedText(lang, "Lütfen geçerli bir e-posta adresi gir.", "Please enter a valid email address.")
                                return@Button
                            }
                            AccountAuthService.validatePassword(password, confirmPassword, lang)?.let {
                                errorMsg = it
                                return@Button
                            }
                            scope.launch {
                                busy = true
                                errorMsg = null
                                AccountAuthService.addCredentialsToExistingAccount(
                                    context = context,
                                    email = cleanEmail,
                                    password = password,
                                    confirmPassword = confirmPassword,
                                    lang = lang
                                ).onSuccess {
                                    Toast.makeText(
                                        context,
                                        localizedText(lang, "E-posta ve şifre hesabına eklendi!", "Email & password linked to your account!"),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    onLinked()
                                    onDismiss()
                                }.onFailure { err ->
                                    errorMsg = err.message ?: localizedText(lang, "E-posta ve şifre eklenemedi.", "Could not link email & password.")
                                }
                                busy = false
                            }
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg()),
                        modifier = Modifier.weight(1.3f)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = DressKitStyle.buttonFg())
                        } else {
                            Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(localizedText(lang, "Kaydet & Koru", "Save & Protect"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AccountAuthDialog(
    myProfile: LocalProfileConfig,
    allItems: List<ClothingItem>,
    allOutfits: List<Outfit>,
    initialMode: AccountAuthMode = AccountAuthMode.REGISTER,
    prefillUsername: String = "",
    reasonText: String = "",
    onSaved: (LocalProfileConfig) -> Unit,
    onAccountChanged: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()

    val alreadyLinked = remember { AnalyticsService.isEmailLinked(context) }
    val linkedEmail = remember { AnalyticsService.getAuthEmail(context) }

    var mode by remember(initialMode, alreadyLinked) {
        mutableStateOf(if (alreadyLinked && initialMode == AccountAuthMode.REGISTER) AccountAuthMode.REGISTER else initialMode)
    }
    var username by remember(prefillUsername, myProfile.username) {
        mutableStateOf(SocialProfileService.normalizeUsername(prefillUsername.ifBlank { myProfile.username }))
    }
    var usernameAvail by remember { mutableStateOf<Boolean?>(null) }
    var regEmail by remember { mutableStateOf("") }
    var regPassword by remember { mutableStateOf("") }
    var regConfirmPassword by remember { mutableStateOf("") }

    var loginIdentifier by remember { mutableStateOf("") }
    var loginPassword by remember { mutableStateOf("") }
    var resetSentSuccess by remember { mutableStateOf(false) }

    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = primaryInk,
        unfocusedTextColor = primaryInk,
        focusedContainerColor = DressKitStyle.cardSurface(),
        unfocusedContainerColor = DressKitStyle.cardSurface(),
        focusedBorderColor = DressKitStyle.accentColor(),
        unfocusedBorderColor = DressKitStyle.borderColor()
    )

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp)
                .heightIn(max = 680.dp)
                .imePadding(),
            shape = RoundedCornerShape(DressKitStyle.cardCorner()),
            color = DressKitStyle.cardSurface(),
            border = BorderStroke(1.dp, DressKitStyle.borderColor())
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when (mode) {
                            AccountAuthMode.LOGIN -> localizedText(lang, "Hesabına Giriş Yap", "Sign In to Account")
                            AccountAuthMode.RESET -> localizedText(lang, "Şifre Sıfırlama", "Reset Password")
                            AccountAuthMode.REGISTER -> if (alreadyLinked) {
                                localizedText(lang, "Kullanıcı Adı Belirle", "Choose Username")
                            } else {
                                localizedText(lang, "Hesap Oluştur / Giriş Yap", "Create Account / Sign In")
                            }
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = primaryInk,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { if (!busy) onDismiss() }) {
                        Icon(Icons.Outlined.Close, contentDescription = null, tint = primaryInk)
                    }
                }

                if (!alreadyLinked) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = DressKitStyle.secondarySurface(),
                        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(
                                AccountAuthMode.REGISTER to localizedText(lang, "Hesap Oluştur", "Create Account"),
                                AccountAuthMode.LOGIN to localizedText(lang, "Giriş Yap", "Sign In")
                            ).forEach { (tabMode, label) ->
                                val active = (tabMode == AccountAuthMode.REGISTER && mode == AccountAuthMode.REGISTER) ||
                                    (tabMode == AccountAuthMode.LOGIN && (mode == AccountAuthMode.LOGIN || mode == AccountAuthMode.RESET))
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable(enabled = !busy) {
                                            mode = tabMode
                                            errorMsg = null
                                        },
                                    shape = RoundedCornerShape(9.dp),
                                    color = if (active) DressKitStyle.buttonBg() else Color.Transparent
                                ) {
                                    Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (active) DressKitStyle.buttonFg() else primaryInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                when (mode) {
                    AccountAuthMode.REGISTER -> {
                        Text(
                            text = reasonText.ifBlank {
                                if (alreadyLinked) {
                                    localizedText(lang, "Sosyal özellikleri kullanmak için benzersiz bir @kullanici_adi belirle.", "Choose a unique @username to use social features.")
                                } else {
                                    localizedText(
                                        lang,
                                        "Kullanıcı adın, e-postan ve şifrenle hesabını oluştur; PC, Web ve Android'den aynı hesabına giriş yap.",
                                        "Create your account with username, email & password to sign in across PC, Web, and Android."
                                    )
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryInk
                        )

                        Text(localizedText(lang, "Kullanıcı Adı (@)", "Username (@)"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = username,
                                onValueChange = {
                                    username = SocialProfileService.normalizeUsername(it).take(24)
                                    usernameAvail = null
                                    errorMsg = null
                                },
                                singleLine = true,
                                prefix = { Text("@", color = DressKitStyle.accentColor()) },
                                placeholder = { Text(localizedText(lang, "kullanici_adi", "username"), color = secondaryInk) },
                                shape = RoundedCornerShape(14.dp),
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = {
                                    val candidate = SocialProfileService.normalizeUsername(username)
                                    if (!SocialProfileService.isValidUsername(candidate)) {
                                        usernameAvail = false
                                        return@OutlinedButton
                                    }
                                    scope.launch {
                                        val res = SocialProfileService.checkUsernameAvailable(context, candidate)
                                        if (username == candidate) {
                                            usernameAvail = res.getOrDefault(false)
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)
                            ) {
                                Text(localizedText(lang, "Kontrol Et", "Check"), color = primaryInk, fontSize = 12.sp)
                            }
                        }
                        when (usernameAvail) {
                            true -> Text(localizedText(lang, "@$username kullanılabilir ✓", "@$username is available ✓"), style = MaterialTheme.typography.labelSmall, color = DressKitColors.OliveSage)
                            false -> Text(localizedText(lang, "Alınmış veya geçersiz", "Taken or invalid"), style = MaterialTheme.typography.labelSmall, color = DressKitStyle.dangerColor())
                            null -> Text(
                                localizedText(lang, "3-24 karakter: küçük harf, rakam, _ veya .", "3-24 chars: lowercase letters, digits, _ or ."),
                                style = MaterialTheme.typography.labelSmall,
                                color = secondaryInk
                            )
                        }

                        if (!alreadyLinked) {
                            Text(localizedText(lang, "E-posta Adresi", "Email Address"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                            OutlinedTextField(
                                value = regEmail,
                                onValueChange = { regEmail = it.take(160); errorMsg = null },
                                singleLine = true,
                                placeholder = { Text("ornek@eposta.com", color = secondaryInk) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                shape = RoundedCornerShape(14.dp),
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Text(localizedText(lang, "Şifre (en az 6 karakter)", "Password (min 6 characters)"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                            AuthPasswordField(
                                value = regPassword,
                                onValueChange = { regPassword = it; errorMsg = null },
                                placeholder = localizedText(lang, "En az 6 karakter", "At least 6 characters")
                            )

                            Text(localizedText(lang, "Şifre Tekrar", "Confirm Password"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                            AuthPasswordField(
                                value = regConfirmPassword,
                                onValueChange = { regConfirmPassword = it; errorMsg = null },
                                placeholder = localizedText(lang, "Şifreni tekrar gir", "Re-enter password")
                            )

                            Text(
                                text = localizedText(lang, "Hesabın var mı? Giriş Yap", "Already have an account? Sign In"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = DressKitStyle.accentColor(),
                                modifier = Modifier.clickable(enabled = !busy) {
                                    mode = AccountAuthMode.LOGIN
                                    errorMsg = null
                                }
                            )
                        } else if (linkedEmail.isNotBlank()) {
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
                                    Icon(Icons.Outlined.Email, contentDescription = null, tint = DressKitStyle.accentColor(), modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "${localizedText(lang, "Bağlı e-posta:", "Linked email:")} $linkedEmail",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = primaryInk
                                    )
                                }
                            }
                        }

                        if (!errorMsg.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = DressKitStyle.dangerColor().copy(alpha = 0.11f),
                                border = BorderStroke(1.dp, DressKitStyle.dangerColor().copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = DressKitStyle.dangerColor(), modifier = Modifier.padding(10.dp))
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { if (!busy) onDismiss() },
                                enabled = !busy,
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                modifier = Modifier.weight(1f)
                            ) { Text(localizedText(lang, "Vazgeç", "Cancel"), color = primaryInk) }
                            Button(
                                onClick = {
                                    if (busy) return@Button
                                    val cleanUser = SocialProfileService.normalizeUsername(username)
                                    if (!SocialProfileService.isValidUsername(cleanUser)) {
                                        errorMsg = localizedText(lang, "Geçerli bir kullanıcı adı gir (en az 3 karakter).", "Enter a valid username (3-24 chars).")
                                        return@Button
                                    }
                                    if (!alreadyLinked) {
                                        if (!AccountAuthService.isValidEmail(regEmail)) {
                                            errorMsg = localizedText(lang, "Lütfen geçerli bir e-posta adresi gir.", "Please enter a valid email address.")
                                            return@Button
                                        }
                                        AccountAuthService.validatePassword(regPassword, regConfirmPassword, lang)?.let {
                                            errorMsg = it
                                            return@Button
                                        }
                                    }
                                    scope.launch {
                                        busy = true
                                        errorMsg = null
                                        AccountAuthService.registerAccountWithCredentials(
                                            context = context,
                                            profileDraft = myProfile,
                                            username = cleanUser,
                                            email = regEmail,
                                            password = regPassword,
                                            confirmPassword = regConfirmPassword,
                                            items = allItems,
                                            outfits = allOutfits,
                                            lang = lang
                                        ).onSuccess { saved ->
                                            Toast.makeText(
                                                context,
                                                localizedText(lang, "@${saved.username} hesabın hazır!", "@${saved.username} account ready!"),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            onSaved(saved)
                                            onAccountChanged()
                                            onDismiss()
                                        }.onFailure { err ->
                                            errorMsg = err.message ?: localizedText(lang, "Hesap oluşturulamadı.", "Could not create account.")
                                        }
                                        busy = false
                                    }
                                },
                                enabled = !busy,
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg()),
                                modifier = Modifier.weight(1.4f)
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = DressKitStyle.buttonFg())
                                } else {
                                    Text(localizedText(lang, "Oluştur ve Devam Et", "Create & Continue"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }

                    AccountAuthMode.LOGIN -> {
                        Text(
                            text = localizedText(
                                lang,
                                "Kullanıcı adın (veya e-posta adresin) ve şifrenle PC, Web veya Android'deki mevcut hesabına giriş yap. Bu cihazdaki dolap kıyafetlerin silinmez.",
                                "Sign in with your username (or email) and password. Local garments on this device remain untouched."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryInk
                        )

                        Text(localizedText(lang, "Kullanıcı Adı veya E-posta", "Username or Email"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                        OutlinedTextField(
                            value = loginIdentifier,
                            onValueChange = { loginIdentifier = it.take(160); errorMsg = null },
                            singleLine = true,
                            placeholder = { Text(localizedText(lang, "@kullanici_adi veya e-posta", "@username or email"), color = secondaryInk) },
                            shape = RoundedCornerShape(14.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(localizedText(lang, "Şifre", "Password"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                        AuthPasswordField(
                            value = loginPassword,
                            onValueChange = { loginPassword = it; errorMsg = null },
                            placeholder = localizedText(lang, "Şifreni gir", "Enter your password")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = localizedText(lang, "Şifremi Unuttum", "Forgot Password?"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = DressKitStyle.accentColor(),
                                modifier = Modifier.clickable(enabled = !busy) {
                                    mode = AccountAuthMode.RESET
                                    resetSentSuccess = false
                                    errorMsg = null
                                }
                            )
                            if (!alreadyLinked) {
                                Text(
                                    text = localizedText(lang, "Yeni Hesap Oluştur", "Create New Account"),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = DressKitStyle.accentColor(),
                                    modifier = Modifier.clickable(enabled = !busy) {
                                        mode = AccountAuthMode.REGISTER
                                        errorMsg = null
                                    }
                                )
                            }
                        }

                        if (!errorMsg.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = DressKitStyle.dangerColor().copy(alpha = 0.11f),
                                border = BorderStroke(1.dp, DressKitStyle.dangerColor().copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = DressKitStyle.dangerColor(), modifier = Modifier.padding(10.dp))
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { if (!busy) onDismiss() },
                                enabled = !busy,
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                modifier = Modifier.weight(1f)
                            ) { Text(localizedText(lang, "Vazgeç", "Cancel"), color = primaryInk) }
                            Button(
                                onClick = {
                                    if (busy) return@Button
                                    if (loginIdentifier.trim().isEmpty()) {
                                        errorMsg = localizedText(lang, "Lütfen kullanıcı adını veya e-posta adresini gir.", "Please enter your username or email.")
                                        return@Button
                                    }
                                    if (loginPassword.isEmpty()) {
                                        errorMsg = localizedText(lang, "Lütfen şifreni gir.", "Please enter your password.")
                                        return@Button
                                    }
                                    scope.launch {
                                        busy = true
                                        errorMsg = null
                                        AccountAuthService.signInWithIdentifier(
                                            context = context,
                                            identifier = loginIdentifier,
                                            password = loginPassword,
                                            lang = lang
                                        ).onSuccess { res ->
                                            val welcome = res.profile.username.takeIf { it.isNotBlank() }?.let { "@$it" } ?: res.email
                                            Toast.makeText(
                                                context,
                                                localizedText(lang, "Hoş geldin $welcome!", "Welcome back $welcome!"),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            onSaved(res.profile)
                                            onAccountChanged()
                                            onDismiss()
                                        }.onFailure { err ->
                                            errorMsg = err.message ?: localizedText(lang, "Giriş yapılamadı.", "Sign in failed.")
                                        }
                                        busy = false
                                    }
                                },
                                enabled = !busy,
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg()),
                                modifier = Modifier.weight(1.3f)
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = DressKitStyle.buttonFg())
                                } else {
                                    Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(localizedText(lang, "Giriş Yap", "Sign In"))
                                }
                            }
                        }
                    }

                    AccountAuthMode.RESET -> {
                        Text(
                            text = localizedText(
                                lang,
                                "Hesabına kayıtlı e-posta adresini veya kullanıcı adını yaz; şifre sıfırlama bağlantısını hemen e-postana gönderelim.",
                                "Enter your email address or username and we will send a password reset link to your email."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryInk
                        )

                        Text(localizedText(lang, "E-posta veya Kullanıcı Adı", "Email or Username"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                        OutlinedTextField(
                            value = loginIdentifier,
                            onValueChange = { loginIdentifier = it.take(160); errorMsg = null },
                            singleLine = true,
                            placeholder = { Text(localizedText(lang, "ornek@eposta.com veya @kullanici_adi", "email@example.com or @username"), color = secondaryInk) },
                            shape = RoundedCornerShape(14.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (resetSentSuccess) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = DressKitColors.OliveSage.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, DressKitColors.OliveSage.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = localizedText(
                                        lang,
                                        "Şifre sıfırlama bağlantısı e-posta adresine gönderildi. Gelen kutunu ve spam klasörünü kontrol et.",
                                        "A password reset link has been sent to your email address. Please check your inbox and spam folder."
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = primaryInk,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        if (!errorMsg.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = DressKitStyle.dangerColor().copy(alpha = 0.11f),
                                border = BorderStroke(1.dp, DressKitStyle.dangerColor().copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = DressKitStyle.dangerColor(), modifier = Modifier.padding(10.dp))
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    if (!busy) {
                                        mode = AccountAuthMode.LOGIN
                                        errorMsg = null
                                    }
                                },
                                enabled = !busy,
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                modifier = Modifier.weight(1f)
                            ) { Text(localizedText(lang, "Girişe Dön", "Back"), color = primaryInk) }
                            Button(
                                onClick = {
                                    if (busy) return@Button
                                    if (loginIdentifier.trim().isEmpty()) {
                                        errorMsg = localizedText(lang, "Lütfen e-posta adresini veya kullanıcı adını gir.", "Please enter your email or username.")
                                        return@Button
                                    }
                                    scope.launch {
                                        busy = true
                                        errorMsg = null
                                        AccountAuthService.sendPasswordReset(
                                            context = context,
                                            identifier = loginIdentifier,
                                            lang = lang
                                        ).onSuccess {
                                            resetSentSuccess = true
                                            Toast.makeText(
                                                context,
                                                localizedText(lang, "Şifre sıfırlama bağlantısı gönderildi.", "Password reset link sent."),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }.onFailure { err ->
                                            errorMsg = err.message ?: localizedText(lang, "Sıfırlama bağlantısı gönderilemedi.", "Could not send reset link.")
                                        }
                                        busy = false
                                    }
                                },
                                enabled = !busy,
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg()),
                                modifier = Modifier.weight(1.4f)
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = DressKitStyle.buttonFg())
                                } else {
                                    Icon(Icons.Outlined.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(localizedText(lang, "Bağlantı Gönder", "Send Link"), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
fun AccountSecurityCard(
    myProfile: LocalProfileConfig,
    allItems: List<ClothingItem>,
    allOutfits: List<Outfit>,
    onProfileUpdated: (LocalProfileConfig) -> Unit,
    onAccountChanged: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()

    var authRefreshTick by remember { mutableStateOf(0) }
    val linkedEmail = remember(myProfile, authRefreshTick) { AnalyticsService.getAuthEmail(context) }
    val isLinked = linkedEmail.isNotBlank()
    val hasUsername = SocialProfileService.normalizeUsername(myProfile.username).isNotBlank()

    var showAddCredsDialog by remember { mutableStateOf(false) }
    var authDialogMode by remember { mutableStateOf<AccountAuthMode?>(null) }
    var confirmSignOut by remember { mutableStateOf(false) }

    if (showAddCredsDialog) {
        AddEmailPasswordDialog(
            username = myProfile.username,
            onLinked = {
                authRefreshTick++
                onAccountChanged()
            },
            onDismiss = { showAddCredsDialog = false }
        )
    }

    authDialogMode?.let { activeMode ->
        AccountAuthDialog(
            myProfile = myProfile,
            allItems = allItems,
            allOutfits = allOutfits,
            initialMode = activeMode,
            onSaved = { updated ->
                authRefreshTick++
                onProfileUpdated(updated)
            },
            onAccountChanged = {
                authRefreshTick++
                onAccountChanged()
            },
            onDismiss = { authDialogMode = null }
        )
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            containerColor = DressKitStyle.cardSurface(),
            title = {
                Text(
                    text = localizedText(lang, "Çıkış Yap / Hesap Değiştir", "Sign Out / Switch Account"),
                    color = primaryInk,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = localizedText(
                        lang,
                        "Sosyal hesabından çıkış yapılsın mı? Bu cihazdaki yerel dolap kıyafetlerin ve kombinlerin silinmez.",
                        "Sign out of your social account? Your local wardrobe clothes and outfits on this device will stay safe."
                    ),
                    color = secondaryInk
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmSignOut = false
                        scope.launch {
                            AccountAuthService.signOutSocialAccount(context)
                            authRefreshTick++
                            onProfileUpdated(LocalProfileConfig())
                            onAccountChanged()
                            Toast.makeText(
                                context,
                                localizedText(lang, "Hesaptan çıkış yapıldı.", "Signed out of account."),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.dangerColor(), contentColor = Color.White)
                ) {
                    Text(localizedText(lang, "Çıkış Yap", "Sign Out"))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmSignOut = false }) {
                    Text(localizedText(lang, "Vazgeç", "Cancel"), color = primaryInk)
                }
            }
        )
    }

    when {
        isLinked -> {
            Surface(
                shape = RoundedCornerShape(DressKitStyle.cardCorner()),
                color = DressKitStyle.secondarySurface(),
                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                modifier = modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Verified, contentDescription = null, tint = DressKitStyle.accentColor(), modifier = Modifier.size(17.dp))
                            Text(
                                text = localizedText(lang, "Hesap & Oturum", "Account & Session"),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = primaryInk
                            )
                        }
                        Surface(shape = RoundedCornerShape(999.dp), color = DressKitStyle.accentSoft()) {
                            Text(
                                text = localizedText(lang, "Korumalı", "Protected"),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = DressKitStyle.accentColor(),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (hasUsername) {
                        Text(
                            text = "@${myProfile.username}",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = DressKitStyle.accentColor()
                        )
                    }
                    Text(linkedEmail, style = MaterialTheme.typography.bodySmall, color = primaryInk)
                    Text(
                        text = localizedText(
                            lang,
                            "PC, Web ve Android'den kullanıcı adı veya e-posta ile giriş yapabilirsin.",
                            "Sign in from PC, Web, and Android using your username or email."
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryInk
                    )
                    OutlinedButton(
                        onClick = { confirmSignOut = true },
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        border = BorderStroke(1.dp, DressKitStyle.dangerColor()),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, tint = DressKitStyle.dangerColor(), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = localizedText(lang, "Çıkış Yap / Hesap Değiştir", "Sign Out / Switch Account"),
                            color = DressKitStyle.dangerColor(),
                            fontSize = 12.5.sp
                        )
                    }
                }
            }
        }

        hasUsername -> {
            Surface(
                shape = RoundedCornerShape(DressKitStyle.cardCorner()),
                color = DressKitStyle.accentSoft(),
                border = BorderStroke(1.dp, DressKitStyle.accentColor().copy(alpha = 0.6f)),
                modifier = modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.Key, contentDescription = null, tint = DressKitStyle.accentColor(), modifier = Modifier.size(17.dp))
                        Text(
                            text = localizedText(lang, "Hesabına E-posta & Şifre Ekle", "Add Email & Password to Account"),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = primaryInk
                        )
                    }
                    Text(
                        text = localizedText(
                            lang,
                            "@${myProfile.username} profilini, gönderilerini, takipçilerini ve mesajlarını kaybetmeden şifreyle koru; PC, Web ve Android'den aynı hesabına giriş yap.",
                            "Protect @${myProfile.username} without losing posts, followers, or DMs and sign in across PC, Web, and Android."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = primaryInk
                    )
                    Button(
                        onClick = { showAddCredsDialog = true },
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg()),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(localizedText(lang, "Hesabına E-posta & Şifre Ekle", "Add Email & Password"), fontSize = 12.5.sp)
                    }
                    OutlinedButton(
                        onClick = { authDialogMode = AccountAuthMode.LOGIN },
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null, tint = primaryInk, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(localizedText(lang, "Başka Hesaba Giriş Yap", "Sign In to Another Account"), color = primaryInk, fontSize = 12.5.sp)
                    }
                }
            }
        }

        else -> {
            Surface(
                shape = RoundedCornerShape(DressKitStyle.cardCorner()),
                color = DressKitStyle.secondarySurface(),
                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                modifier = modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.PersonOutline, contentDescription = null, tint = DressKitStyle.accentColor(), modifier = Modifier.size(17.dp))
                        Text(
                            text = localizedText(lang, "Hesap & Giriş", "Account & Sign In"),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = primaryInk
                        )
                    }
                    Text(
                        text = localizedText(
                            lang,
                            "Kullanıcı adı ve şifreyle hesap oluştur veya başka cihazdaki hesabına hemen giriş yap.",
                            "Create an account with username & password, or sign in to your account from another device."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryInk
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { authDialogMode = AccountAuthMode.REGISTER },
                            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                            colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg()),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(localizedText(lang, "Hesap Oluştur", "Create"), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { authDialogMode = AccountAuthMode.LOGIN },
                            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null, tint = primaryInk, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(localizedText(lang, "Giriş Yap", "Sign In"), color = primaryInk, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
