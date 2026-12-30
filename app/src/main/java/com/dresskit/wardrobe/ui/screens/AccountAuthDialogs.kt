package com.dresskit.wardrobe.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dresskit.wardrobe.data.AccountAuthService
import com.dresskit.wardrobe.data.AnalyticsService
import com.dresskit.wardrobe.data.ContentModerationEngine
import com.dresskit.wardrobe.ui.components.PermanentDeleteAccountDialog
import com.dresskit.wardrobe.data.OAuthAuthService
import com.dresskit.wardrobe.data.OAuthProvider
import com.dresskit.wardrobe.data.OtpCompletionResult
import com.dresskit.wardrobe.data.OtpPurpose
import com.dresskit.wardrobe.data.OtpResendOutcome
import com.dresskit.wardrobe.data.OtpVerifyOutcome
import com.dresskit.wardrobe.data.PendingOtpChallenge
import com.dresskit.wardrobe.data.RegisterOtpStartResult
import com.dresskit.wardrobe.data.SocialProfileService
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.LocalProfileConfig
import com.dresskit.wardrobe.model.Outfit
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.theme.DressKitColors
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import com.dresskit.wardrobe.ui.theme.LocalAppLanguage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class AccountAuthMode {
    REGISTER,
    LOGIN,
    RESET
}

@Composable
private fun GoogleBrandIcon(modifier: Modifier = Modifier.size(18.dp)) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = size.minDimension * 0.21f, cap = StrokeCap.Butt)
        val inset = stroke.width / 2f
        val arcSize = Size(size.width - stroke.width, size.height - stroke.width)
        val topLeft = Offset(inset, inset)
        // Blue arc (right/bottom-right)
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = -15f,
            sweepAngle = 70f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = stroke
        )
        // Green arc (bottom)
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 55f,
            sweepAngle = 95f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = stroke
        )
        // Yellow arc (left)
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 150f,
            sweepAngle = 65f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = stroke
        )
        // Red arc (top)
        drawArc(
            color = Color(0xFFEA4335),
            startAngle = 215f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = stroke
        )
        // Horizontal blue bar
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(size.width * 0.50f, size.height * 0.50f),
            end = Offset(size.width - inset * 0.4f, size.height * 0.50f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Butt
        )
    }
}

@Composable
private fun FacebookBrandBadge(modifier: Modifier = Modifier.size(20.dp)) {
    Surface(
        shape = CircleShape,
        color = Color.White,
        modifier = modifier
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = "f",
                color = Color(0xFF1877F2),
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun OAuthSignInButtonsBlock(
    busy: Boolean,
    busyProvider: OAuthProvider?,
    onProviderClick: (OAuthProvider) -> Unit
) {
    val lang = LocalAppLanguage.current
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = DressKitStyle.borderColor())
        Text(
            text = localizedText(lang, "veya", "or"),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = secondaryInk,
            maxLines = 1,
            softWrap = false
        )
        HorizontalDivider(modifier = Modifier.weight(1f), color = DressKitStyle.borderColor())
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = { onProviderClick(OAuthProvider.GOOGLE) },
            enabled = !busy && busyProvider == null,
            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = DressKitStyle.cardSurface(),
                contentColor = primaryInk
            ),
            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
        ) {
            if (busyProvider == OAuthProvider.GOOGLE) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = primaryInk
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = localizedText(lang, "Bağlanıyor...", "Connecting..."),
                    color = primaryInk,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            } else {
                GoogleBrandIcon()
                Spacer(modifier = Modifier.width(9.dp))
                Text(
                    text = localizedText(lang, "Google ile Devam Et", "Continue with Google"),
                    color = primaryInk,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Button(
            onClick = { onProviderClick(OAuthProvider.FACEBOOK) },
            enabled = !busy && busyProvider == null,
            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF1877F2),
                contentColor = Color.White,
                disabledContainerColor = Color(0xFF1877F2).copy(alpha = 0.55f),
                disabledContentColor = Color.White.copy(alpha = 0.8f)
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
        ) {
            if (busyProvider == OAuthProvider.FACEBOOK) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = Color.White
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = localizedText(lang, "Bağlanıyor...", "Connecting..."),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            } else {
                FacebookBrandBadge()
                Spacer(modifier = Modifier.width(9.dp))
                Text(
                    text = localizedText(lang, "Facebook ile Devam Et", "Continue with Facebook"),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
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

/**
 * Top-level 6-digit email OTP verification dialog driven by process-scoped
 * `AccountAuthService.activeOtpChallenge` so switching to Gmail and returning
 * (or Activity configuration changes) NEVER resets the open verification state.
 */
@Composable
fun OtpVerificationDialog(
    challenge: PendingOtpChallenge,
    allItems: List<ClothingItem>,
    allOutfits: List<Outfit>,
    onCompleted: (OtpCompletionResult) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val primaryInk = DressKitStyle.primaryInk()
    val secondaryInk = DressKitStyle.secondaryInk()
    val focusRequester = remember { FocusRequester() }

    val codeInput = AccountAuthService.activeOtpCodeInput
    var busyVerify by remember { mutableStateOf(false) }
    var busyResend by remember { mutableStateOf(false) }
    var cooldownSec by remember(challenge.cooldownUntilMs) {
        mutableIntStateOf(AccountAuthService.remainingCooldownSec(challenge.cooldownUntilMs))
    }

    LaunchedEffect(challenge.challengeId) {
        delay(120L)
        runCatching { focusRequester.requestFocus() }
    }

    LaunchedEffect(challenge.cooldownUntilMs) {
        while (true) {
            val rem = AccountAuthService.remainingCooldownSec(challenge.cooldownUntilMs)
            cooldownSec = rem
            if (rem <= 0) break
            delay(1000L)
        }
    }

    // Recalculate live countdown immediately when returning from Gmail without resetting challenge/code
    DisposableEffect(lifecycleOwner, challenge.cooldownUntilMs) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cooldownSec = AccountAuthService.remainingCooldownSec(challenge.cooldownUntilMs)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun submitCode() {
        if (busyVerify || busyResend) return
        val clean = AccountAuthService.sanitizeOtpCode(codeInput)
        if (!AccountAuthService.isValidOtpCode(clean)) {
            AccountAuthService.updateActiveOtpChallenge {
                it.copy(
                    lastError = localizedText(
                        lang,
                        "Lütfen 6 haneli doğrulama kodunu eksiksiz gir.",
                        "Please enter the full 6-digit verification code."
                    ),
                    lastInfo = null
                )
            }
            return
        }
        scope.launch {
            busyVerify = true
            AccountAuthService.updateActiveOtpChallenge { it.copy(lastError = null, lastInfo = null) }
            when (val outcome = AccountAuthService.verifyAndCompleteOtpChallenge(
                context = context,
                challenge = challenge,
                rawCode = clean,
                items = allItems,
                outfits = allOutfits,
                lang = lang
            )) {
                is OtpVerifyOutcome.Completed -> {
                    val res = outcome.result
                    val toastMsg = when (res.purpose) {
                        OtpPurpose.LOGIN -> {
                            val welcome = res.profile.username.takeIf { it.isNotBlank() }?.let { "@$it" } ?: res.email
                            localizedText(lang, "Giriş doğrulandı! Hoş geldin $welcome", "Sign-in verified! Welcome $welcome")
                        }
                        OtpPurpose.LINK -> localizedText(
                            lang,
                            "E-postan doğrulandı ve hesabına bağlandı!",
                            "Your email is verified and linked to your account!"
                        )
                        OtpPurpose.SIGNUP -> localizedText(
                            lang,
                            "E-postan doğrulandı! @${res.profile.username} hesabın hazır.",
                            "Email verified! @${res.profile.username} account is ready."
                        )
                    }
                    Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
                    busyVerify = false
                    onCompleted(res)
                }
                is OtpVerifyOutcome.Failed -> {
                    AccountAuthService.updateActiveOtpChallenge { cur ->
                        cur.copy(
                            attemptsLeft = outcome.attemptsLeft ?: cur.attemptsLeft,
                            lastError = outcome.message,
                            lastInfo = null
                        )
                    }
                    busyVerify = false
                }
            }
        }
    }

    Dialog(
        onDismissRequest = { /* Prevent accidental dismiss when returning from Gmail; user uses Vazgeç */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp)
                .heightIn(max = 640.dp)
                .imePadding(),
            shape = RoundedCornerShape(DressKitStyle.cardCorner()),
            color = DressKitStyle.cardSurface(),
            border = BorderStroke(1.dp, DressKitStyle.borderColor())
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = localizedText(lang, "6 Haneli Doğrulama Kodu", "6-Digit Verification Code"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = primaryInk,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { if (!busyVerify && !busyResend) onCancel() },
                        enabled = !busyVerify && !busyResend
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = null, tint = primaryInk)
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = DressKitStyle.accentSoft(),
                    border = BorderStroke(1.dp, DressKitStyle.accentColor().copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MarkEmailRead,
                            contentDescription = null,
                            tint = DressKitStyle.accentColor(),
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = localizedText(lang, "Doğrulama Adresi", "Verification Email"),
                                style = MaterialTheme.typography.labelSmall,
                                color = secondaryInk
                            )
                            Text(
                                text = challenge.displayEmail,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = primaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Text(
                    text = localizedText(
                        lang,
                        "${challenge.displayEmail} adresine 6 haneli doğrulama kodu gönderildi. Gelen kutunu (ve spam klasörünü) kontrol edip kodu aşağıya gir.",
                        "A 6-digit verification code was sent to ${challenge.displayEmail}. Check your inbox (and spam folder) and enter the code below."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = primaryInk,
                    lineHeight = 19.sp
                )

                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { raw ->
                        AccountAuthService.updateActiveOtpCodeInput(raw)
                        if (challenge.lastError != null) {
                            AccountAuthService.updateActiveOtpChallenge { it.copy(lastError = null) }
                        }
                    },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "000000",
                            color = secondaryInk.copy(alpha = 0.55f),
                            textAlign = TextAlign.Center,
                            fontSize = 22.sp,
                            letterSpacing = 8.sp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    textStyle = MaterialTheme.typography.headlineSmall.copy(
                        color = primaryInk,
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp,
                        letterSpacing = 8.sp,
                        textAlign = TextAlign.Center
                    ),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { if (codeInput.length == 6) submitCode() }
                    ),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = primaryInk,
                        unfocusedTextColor = primaryInk,
                        focusedContainerColor = DressKitStyle.secondarySurface(),
                        unfocusedContainerColor = DressKitStyle.secondarySurface(),
                        focusedBorderColor = DressKitStyle.accentColor(),
                        unfocusedBorderColor = DressKitStyle.borderColor()
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )

                if (challenge.attemptsLeft != null) {
                    Text(
                        text = localizedText(
                            lang,
                            "Kalan deneme hakkı: ${challenge.attemptsLeft}",
                            "Attempts remaining: ${challenge.attemptsLeft}"
                        ),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (challenge.attemptsLeft <= 2) DressKitStyle.dangerColor() else secondaryInk,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (!challenge.lastInfo.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = DressKitColors.OliveSage.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, DressKitColors.OliveSage.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = challenge.lastInfo,
                            style = MaterialTheme.typography.bodySmall,
                            color = primaryInk,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (!challenge.lastError.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = DressKitStyle.dangerColor().copy(alpha = 0.11f),
                        border = BorderStroke(1.dp, DressKitStyle.dangerColor().copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = challenge.lastError,
                            style = MaterialTheme.typography.bodySmall,
                            color = DressKitStyle.dangerColor(),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Button(
                    onClick = { submitCode() },
                    enabled = !busyVerify && !busyResend && codeInput.length == 6,
                    shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DressKitStyle.buttonBg(),
                        contentColor = DressKitStyle.buttonFg()
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (busyVerify) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = DressKitStyle.buttonFg()
                        )
                    } else {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = localizedText(lang, "Kodu Doğrula", "Verify Code"),
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                val resendLabel = if (cooldownSec > 0) {
                    localizedText(lang, "Tekrar Kod Gönder (${cooldownSec}sn)", "Resend Code (${cooldownSec}s)")
                } else {
                    localizedText(lang, "Tekrar Kod Gönder", "Resend Code")
                }

                OutlinedButton(
                    onClick = {
                        if (busyVerify || busyResend || cooldownSec > 0) return@OutlinedButton
                        scope.launch {
                            busyResend = true
                            AccountAuthService.updateActiveOtpChallenge { it.copy(lastError = null, lastInfo = null) }
                            when (val res = AccountAuthService.resendOtpForChallenge(challenge, lang)) {
                                is OtpResendOutcome.Sent -> {
                                    AccountAuthService.updateActiveOtpChallenge { res.challenge }
                                    AccountAuthService.updateActiveOtpCodeInput("")
                                    cooldownSec = AccountAuthService.remainingCooldownSec(res.challenge.cooldownUntilMs)
                                }
                                is OtpResendOutcome.Cooldown -> {
                                    AccountAuthService.updateActiveOtpChallenge {
                                        res.challenge.copy(lastError = res.message, lastInfo = null)
                                    }
                                    cooldownSec = AccountAuthService.remainingCooldownSec(res.challenge.cooldownUntilMs)
                                }
                                is OtpResendOutcome.Failed -> {
                                    AccountAuthService.updateActiveOtpChallenge {
                                        it.copy(lastError = res.message, lastInfo = null)
                                    }
                                }
                            }
                            busyResend = false
                        }
                    },
                    enabled = !busyVerify && !busyResend && cooldownSec <= 0,
                    shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                    border = BorderStroke(
                        1.dp,
                        if (cooldownSec > 0) DressKitStyle.borderColor() else DressKitStyle.accentColor()
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (busyResend) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = DressKitStyle.accentColor()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            tint = if (cooldownSec > 0) secondaryInk else DressKitStyle.accentColor(),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = resendLabel,
                            color = if (cooldownSec > 0) secondaryInk else DressKitStyle.accentColor(),
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                OutlinedButton(
                    onClick = { if (!busyVerify && !busyResend) onCancel() },
                    enabled = !busyVerify && !busyResend,
                    shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                    border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = localizedText(lang, "Vazgeç", "Cancel"),
                        color = primaryInk,
                        fontSize = 13.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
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
    val oauthBusyProvider = OAuthAuthService.oauthBusyProvider
    val oauthErr = OAuthAuthService.oauthErrorMessage
    val effectiveErr = errorMsg ?: oauthErr
    val anyBusy = busy || oauthBusyProvider != null

    DisposableEffect(Unit) {
        onDispose { OAuthAuthService.clearOAuthError() }
    }

    Dialog(
        onDismissRequest = { if (!anyBusy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp)
                .heightIn(max = 640.dp)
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
                    IconButton(onClick = { if (!anyBusy) onDismiss() }) {
                        Icon(Icons.Outlined.Close, contentDescription = null, tint = primaryInk)
                    }
                }

                Text(
                    text = localizedText(
                        lang,
                        "Mevcut profilini, gönderilerini, takipçilerini ve mesajlarını kaybetmeden hesabına e-posta ve şifre ekle. E-postana gönderilecek 6 haneli kodla doğrulayınca kayıt tamamlanır.",
                        "Add an email and password without losing your profile, posts, followers, or messages. Enter the 6-digit code sent to your email to finish."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryInk
                )

                Text(localizedText(lang, "E-posta Adresi", "Email Address"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it.take(160); errorMsg = null; OAuthAuthService.clearOAuthError() },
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
                    onValueChange = { password = it; errorMsg = null; OAuthAuthService.clearOAuthError() },
                    placeholder = localizedText(lang, "En az 6 karakter", "At least 6 characters")
                )

                Text(localizedText(lang, "Şifre Tekrar", "Confirm Password"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                AuthPasswordField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it; errorMsg = null; OAuthAuthService.clearOAuthError() },
                    placeholder = localizedText(lang, "Şifreni tekrar gir", "Re-enter password")
                )

                if (!effectiveErr.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = DressKitStyle.dangerColor().copy(alpha = 0.11f),
                        border = BorderStroke(1.dp, DressKitStyle.dangerColor().copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = effectiveErr,
                            style = MaterialTheme.typography.bodySmall,
                            color = DressKitStyle.dangerColor(),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                OAuthSignInButtonsBlock(
                    busy = busy,
                    busyProvider = oauthBusyProvider,
                    onProviderClick = { provider ->
                        errorMsg = null
                        OAuthAuthService.launchOAuthFlow(
                            context = context,
                            provider = provider,
                            preferredUsername = username,
                            profileDraft = SocialProfileService.loadLocalProfile(context),
                            lang = lang,
                            onOtpReady = { challenge ->
                                AccountAuthService.openActiveOtpChallenge(challenge) {
                                    onLinked()
                                }
                                onDismiss()
                            },
                            onError = { msg -> errorMsg = msg }
                        )
                    }
                )

                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { if (!anyBusy) onDismiss() },
                        enabled = !anyBusy,
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = localizedText(lang, "Vazgeç", "Cancel"),
                            color = primaryInk,
                            fontSize = 13.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Button(
                        onClick = {
                            if (anyBusy) return@Button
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
                                AccountAuthService.startAddCredentialsWithOtp(
                                    context = context,
                                    email = cleanEmail,
                                    password = password,
                                    confirmPassword = confirmPassword,
                                    lang = lang
                                ).onSuccess { challenge ->
                                    busy = false
                                    AccountAuthService.openActiveOtpChallenge(challenge) {
                                        onLinked()
                                    }
                                    onDismiss()
                                }.onFailure { err ->
                                    errorMsg = err.message ?: localizedText(lang, "Doğrulama kodu gönderilemedi.", "Could not send verification code.")
                                    busy = false
                                }
                            }
                        },
                        enabled = !anyBusy,
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg()),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1.2f)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = DressKitStyle.buttonFg())
                        } else {
                            Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = localizedText(lang, "Kaydet", "Save"),
                                fontSize = 13.sp,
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
    val oauthBusyProvider = OAuthAuthService.oauthBusyProvider
    val oauthErr = OAuthAuthService.oauthErrorMessage
    val effectiveErr = errorMsg ?: oauthErr
    val anyBusy = busy || oauthBusyProvider != null

    DisposableEffect(Unit) {
        onDispose { OAuthAuthService.clearOAuthError() }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = primaryInk,
        unfocusedTextColor = primaryInk,
        focusedContainerColor = DressKitStyle.cardSurface(),
        unfocusedContainerColor = DressKitStyle.cardSurface(),
        focusedBorderColor = DressKitStyle.accentColor(),
        unfocusedBorderColor = DressKitStyle.borderColor()
    )

    Dialog(
        onDismissRequest = { if (!anyBusy) onDismiss() },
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
                        text = when {
                            mode == AccountAuthMode.LOGIN -> localizedText(lang, "Hesabına Giriş Yap", "Sign In to Account")
                            mode == AccountAuthMode.RESET -> localizedText(lang, "Şifre Sıfırlama", "Reset Password")
                            alreadyLinked -> localizedText(lang, "Kullanıcı Adı Belirle", "Choose Username")
                            else -> localizedText(lang, "Hesap Oluştur / Giriş Yap", "Create Account / Sign In")
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = primaryInk,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { if (!anyBusy) onDismiss() }) {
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
                                        .clickable(enabled = !anyBusy) {
                                            mode = tabMode
                                            errorMsg = null
                                            OAuthAuthService.clearOAuthError()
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
                                            softWrap = false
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
                                        "Kullanıcı adın, e-postan ve şifrenle hesabını oluştur; e-postana gelecek 6 haneli kodla doğrulayıp tüm cihazlardan giriş yap.",
                                        "Create your account with username, email & password, verify with the 6-digit email code, and sign in across all devices."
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
                                    OAuthAuthService.clearOAuthError()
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
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp)
                            ) {
                                Text(
                                    text = localizedText(lang, "Kontrol Et", "Check"),
                                    color = primaryInk,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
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
                                onValueChange = { regEmail = it.take(160); errorMsg = null; OAuthAuthService.clearOAuthError() },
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
                                onValueChange = { regPassword = it; errorMsg = null; OAuthAuthService.clearOAuthError() },
                                placeholder = localizedText(lang, "En az 6 karakter", "At least 6 characters")
                            )

                            Text(localizedText(lang, "Şifre Tekrar", "Confirm Password"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                            AuthPasswordField(
                                value = regConfirmPassword,
                                onValueChange = { regConfirmPassword = it; errorMsg = null; OAuthAuthService.clearOAuthError() },
                                placeholder = localizedText(lang, "Şifreni tekrar gir", "Re-enter password")
                            )

                            OAuthSignInButtonsBlock(
                                busy = busy,
                                busyProvider = oauthBusyProvider,
                                onProviderClick = { provider ->
                                    errorMsg = null
                                    OAuthAuthService.launchOAuthFlow(
                                        context = context,
                                        provider = provider,
                                        preferredUsername = SocialProfileService.normalizeUsername(username),
                                        profileDraft = myProfile,
                                        lang = lang,
                                        onOtpReady = { challenge ->
                                            AccountAuthService.openActiveOtpChallenge(challenge) { savedProfile ->
                                                onSaved(savedProfile)
                                                onAccountChanged()
                                            }
                                            onDismiss()
                                        },
                                        onError = { msg ->
                                            errorMsg = msg
                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        }
                                    )
                                }
                            )

                            Text(
                                text = localizedText(lang, "Hesabın var mı? Giriş Yap", "Already have an account? Sign In"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = DressKitStyle.accentColor(),
                                modifier = Modifier.clickable(enabled = !anyBusy) {
                                    mode = AccountAuthMode.LOGIN
                                    errorMsg = null
                                    OAuthAuthService.clearOAuthError()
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

                        if (!effectiveErr.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = DressKitStyle.dangerColor().copy(alpha = 0.11f),
                                border = BorderStroke(1.dp, DressKitStyle.dangerColor().copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(effectiveErr, style = MaterialTheme.typography.bodySmall, color = DressKitStyle.dangerColor(), modifier = Modifier.padding(10.dp))
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { if (!anyBusy) onDismiss() },
                                enabled = !anyBusy,
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier.weight(0.9f)
                            ) {
                                Text(
                                    text = localizedText(lang, "Vazgeç", "Cancel"),
                                    color = primaryInk,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            Button(
                                onClick = {
                                    if (anyBusy) return@Button
                                    val cleanUser = SocialProfileService.normalizeUsername(username)
                                    if (!SocialProfileService.isValidUsername(cleanUser)) {
                                        errorMsg = localizedText(lang, "Geçerli bir kullanıcı adı gir (en az 3 karakter).", "Enter a valid username (3-24 chars).")
                                        return@Button
                                    }
                                    val modRes = ContentModerationEngine.validateUsernameModeration(cleanUser, lang)
                                    if (!modRes.allowed) {
                                        errorMsg = modRes.message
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
                                        AccountAuthService.startRegisterWithOtp(
                                            context = context,
                                            profileDraft = myProfile,
                                            username = cleanUser,
                                            email = regEmail,
                                            password = regPassword,
                                            confirmPassword = regConfirmPassword,
                                            items = allItems,
                                            outfits = allOutfits,
                                            lang = lang
                                        ).onSuccess { result ->
                                            busy = false
                                            when (result) {
                                                is RegisterOtpStartResult.Completed -> {
                                                    Toast.makeText(
                                                        context,
                                                        localizedText(lang, "@${result.profile.username} hesabın hazır!", "@${result.profile.username} account ready!"),
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                    onSaved(result.profile)
                                                    onAccountChanged()
                                                    onDismiss()
                                                }
                                                is RegisterOtpStartResult.OtpRequired -> {
                                                    AccountAuthService.openActiveOtpChallenge(result.challenge) { savedProfile ->
                                                        onSaved(savedProfile)
                                                        onAccountChanged()
                                                    }
                                                    onDismiss()
                                                }
                                            }
                                        }.onFailure { err ->
                                            errorMsg = err.message ?: localizedText(lang, "Hesap oluşturulamadı.", "Could not create account.")
                                            busy = false
                                        }
                                    }
                                },
                                enabled = !anyBusy,
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg()),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1.3f)
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = DressKitStyle.buttonFg())
                                } else {
                                    Text(
                                        text = if (alreadyLinked) {
                                            localizedText(lang, "Kaydet", "Save")
                                        } else {
                                            localizedText(lang, "Hesap Oluştur", "Create Account")
                                        },
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    AccountAuthMode.LOGIN -> {
                        Text(
                            text = localizedText(
                                lang,
                                "Kullanıcı adın (veya e-posta adresin) ve şifrenle giriş yap; ardından e-postana gelen 6 haneli kodla oturumunu onayla. Bu cihazdaki dolap kıyafetlerin silinmez.",
                                "Sign in with your username (or email) and password, then confirm with the 6-digit code sent to your email. Local garments remain untouched."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryInk
                        )

                        Text(localizedText(lang, "Kullanıcı Adı veya E-posta", "Username or Email"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                        OutlinedTextField(
                            value = loginIdentifier,
                            onValueChange = { loginIdentifier = it.take(160); errorMsg = null; OAuthAuthService.clearOAuthError() },
                            singleLine = true,
                            placeholder = { Text(localizedText(lang, "@kullanici_adi veya e-posta", "@username or email"), color = secondaryInk) },
                            shape = RoundedCornerShape(14.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(localizedText(lang, "Şifre", "Password"), style = MaterialTheme.typography.labelMedium, color = secondaryInk)
                        AuthPasswordField(
                            value = loginPassword,
                            onValueChange = { loginPassword = it; errorMsg = null; OAuthAuthService.clearOAuthError() },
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
                                modifier = Modifier.clickable(enabled = !anyBusy) {
                                    mode = AccountAuthMode.RESET
                                    resetSentSuccess = false
                                    errorMsg = null
                                    OAuthAuthService.clearOAuthError()
                                }
                            )
                            if (!alreadyLinked) {
                                Text(
                                    text = localizedText(lang, "Yeni Hesap Oluştur", "Create New Account"),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = DressKitStyle.accentColor(),
                                    modifier = Modifier.clickable(enabled = !anyBusy) {
                                        mode = AccountAuthMode.REGISTER
                                        errorMsg = null
                                        OAuthAuthService.clearOAuthError()
                                    }
                                )
                            }
                        }

                        OAuthSignInButtonsBlock(
                            busy = busy,
                            busyProvider = oauthBusyProvider,
                            onProviderClick = { provider ->
                                errorMsg = null
                                OAuthAuthService.launchOAuthFlow(
                                    context = context,
                                    provider = provider,
                                    preferredUsername = "",
                                    profileDraft = null,
                                    lang = lang,
                                    onOtpReady = { challenge ->
                                        AccountAuthService.openActiveOtpChallenge(challenge) { hydratedProfile ->
                                            onSaved(hydratedProfile)
                                            onAccountChanged()
                                        }
                                        onDismiss()
                                    },
                                    onError = { msg ->
                                        errorMsg = msg
                                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                    }
                                )
                            }
                        )

                        if (!effectiveErr.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = DressKitStyle.dangerColor().copy(alpha = 0.11f),
                                border = BorderStroke(1.dp, DressKitStyle.dangerColor().copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(effectiveErr, style = MaterialTheme.typography.bodySmall, color = DressKitStyle.dangerColor(), modifier = Modifier.padding(10.dp))
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { if (!anyBusy) onDismiss() },
                                enabled = !anyBusy,
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier.weight(0.95f)
                            ) {
                                Text(
                                    text = localizedText(lang, "Vazgeç", "Cancel"),
                                    color = primaryInk,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            Button(
                                onClick = {
                                    if (anyBusy) return@Button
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
                                        AccountAuthService.startSignInWithOtp(
                                            context = context,
                                            identifier = loginIdentifier,
                                            password = loginPassword,
                                            lang = lang
                                        ).onSuccess { challenge ->
                                            busy = false
                                            AccountAuthService.openActiveOtpChallenge(challenge) { hydratedProfile ->
                                                onSaved(hydratedProfile)
                                                onAccountChanged()
                                            }
                                            onDismiss()
                                        }.onFailure { err ->
                                            errorMsg = err.message ?: localizedText(lang, "Giriş yapılamadı.", "Sign in failed.")
                                            busy = false
                                        }
                                    }
                                },
                                enabled = !anyBusy,
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                colors = ButtonDefaults.buttonColors(containerColor = DressKitStyle.buttonBg(), contentColor = DressKitStyle.buttonFg()),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1.25f)
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = DressKitStyle.buttonFg())
                                } else {
                                    Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = localizedText(lang, "Giriş Yap", "Sign In"),
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )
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
                                        "Eğer bu bilgilere bağlı bir hesap varsa şifre sıfırlama bağlantısı kayıtlı e-posta adresine gönderildi. Gelen kutunu ve spam klasörünü kontrol et.",
                                        "If an account matches these details, a password reset link has been sent to the registered email address. Please check your inbox and spam folder."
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
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(0.95f)
                            ) {
                                Text(
                                    text = localizedText(lang, "Girişe Dön", "Back"),
                                    color = primaryInk,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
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
                                                localizedText(
                                                    lang,
                                                    "İstek alındı. Gelen kutunu ve spam klasörünü kontrol et.",
                                                    "Request received. Check your inbox and spam folder."
                                                ),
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
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1.35f)
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = DressKitStyle.buttonFg())
                                } else {
                                    Icon(Icons.Outlined.Email, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = localizedText(lang, "Bağlantı Gönder", "Send Link"),
                                        fontSize = 12.5.sp,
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

    var authRefreshTick by remember { mutableIntStateOf(0) }
    val linkedEmail = remember(myProfile, authRefreshTick, AccountAuthService.activeOtpChallenge) {
        AnalyticsService.getAuthEmail(context)
    }
    val isLinked = linkedEmail.isNotBlank()
    val hasUsername = SocialProfileService.normalizeUsername(myProfile.username).isNotBlank()

    var showAddCredsDialog by remember { mutableStateOf(false) }
    var authDialogMode by remember { mutableStateOf<AccountAuthMode?>(null) }
    var confirmSignOut by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }

    if (showDeleteAccountDialog) {
        PermanentDeleteAccountDialog(
            lang = lang,
            onDeleted = {
                authRefreshTick++
                onProfileUpdated(LocalProfileConfig())
                onAccountChanged()
            },
            onDismiss = { showDeleteAccountDialog = false }
        )
    }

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
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = DressKitStyle.accentSoft()
                        ) {
                            Text(
                                text = localizedText(lang, "Doğrulandı", "Verified"),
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
                            "PC, Web ve Android'den kullanıcı adı veya e-posta + 6 haneli doğrulama koduyla güvenle giriş yapabilirsin.",
                            "Sign in securely across PC, Web, and Android with your username or email + 6-digit verification code."
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryInk
                    )
                    OutlinedButton(
                        onClick = { confirmSignOut = true },
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        border = BorderStroke(1.dp, DressKitStyle.dangerColor()),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, tint = DressKitStyle.dangerColor(), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = localizedText(lang, "Çıkış Yap / Hesap Değiştir", "Sign Out / Switch Account"),
                            color = DressKitStyle.dangerColor(),
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    OutlinedButton(
                        onClick = { showDeleteAccountDialog = true },
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        border = BorderStroke(1.dp, DressKitStyle.dangerColor().copy(alpha = 0.75f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = DressKitStyle.dangerColor(), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = localizedText(lang, "Hesabımı Kalıcı Olarak Sil", "Permanently Delete Account"),
                            color = DressKitStyle.dangerColor(),
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            softWrap = false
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
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = localizedText(lang, "Hesabına E-posta & Şifre Ekle", "Add Email & Password"),
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    OutlinedButton(
                        onClick = { authDialogMode = AccountAuthMode.LOGIN },
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null, tint = primaryInk, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = localizedText(lang, "Başka Hesaba Giriş Yap", "Sign In to Another Account"),
                            color = primaryInk,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    OutlinedButton(
                        onClick = { showDeleteAccountDialog = true },
                        shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                        border = BorderStroke(1.dp, DressKitStyle.dangerColor().copy(alpha = 0.75f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = DressKitStyle.dangerColor(), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = localizedText(lang, "Hesabımı Kalıcı Olarak Sil", "Permanently Delete Account"),
                            color = DressKitStyle.dangerColor(),
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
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
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = localizedText(lang, "Hesap Oluştur", "Create"),
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        OutlinedButton(
                            onClick = { authDialogMode = AccountAuthMode.LOGIN },
                            shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                            border = BorderStroke(1.dp, DressKitStyle.borderColor()),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null, tint = primaryInk, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = localizedText(lang, "Giriş Yap", "Sign In"),
                                color = primaryInk,
                                fontSize = 12.sp,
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
