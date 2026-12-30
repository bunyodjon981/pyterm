package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.AuthHelper
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberPython
import com.example.ui.theme.CoralContainer
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun AuthScreen(
    isSigningIn: Boolean,
    isSendingOtp: Boolean,
    isVerifyingOtp: Boolean = false,
    otpBackendConfigured: Boolean = false,
    otpSentToEmail: String?,
    otpCooldownSeconds: Int,
    errorMessage: String?,
    showConfigErrorDialog: Boolean,
    onDismissConfigError: () -> Unit,
    onGoogleSignIn: () -> Unit,
    onSendEmailOtp: (String) -> Unit,
    onVerifyEmailOtp: (String, String) -> Unit,
    onResetEmailOtp: () -> Unit,
    onCopyToast: (String) -> Unit,
) {
    val context = LocalContext.current
    var selectedTab by remember(otpBackendConfigured) { mutableStateOf(0) } // 0 = Google, 1 = Email OTP (only when backend configured)
    var emailInput by remember { mutableStateOf("") }
    var codeInput by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A1F24), ObsidianBg, Color(0xFF0B0E14)),
                ),
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(EmeraldContainer, Color(0xFF0F293D)),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Terminal,
                    contentDescription = "PyTerm",
                    tint = EmeraldPrimary,
                    modifier = Modifier.size(42.dp),
                )
            }

            Spacer(Modifier.height(16.dp))

            Text(
                text = "PyTerm Cloud",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Python IDE, Termux terminal va PyPI kutubxona yaratish muhiti",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(20.dp))

            // Show dual-mode switcher only when a Custom Token OTP backend is configured
            if (otpBackendConfigured) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AuthModeButton(
                            text = "Google",
                            selected = selectedTab == 0,
                            modifier = Modifier.weight(1f).testTag("auth_tab_google"),
                            onClick = { selectedTab = 0 },
                        )
                        AuthModeButton(
                            text = "Email (kod)",
                            selected = selectedTab == 1,
                            modifier = Modifier.weight(1f).testTag("auth_tab_email"),
                            onClick = { selectedTab = 1 },
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            AnimatedVisibility(visible = !errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CoralContainer,
                    border = BorderStroke(1.dp, CoralError.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        color = CoralError,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (!otpBackendConfigured || selectedTab == 0) {
                // Single unified cloud Email (Google) sign-in card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AuthFeatureRow("Email (Google) bilan bir bosishda tezkor kirish")
                        AuthFeatureRow("Foydalanuvchi, email va statistika avtomatik saqlanadi")
                        AuthFeatureRow("Admin panel, Premium, xabarlar va PyPI to‘liq ishlaydi")
                        AuthFeatureRow("Bir marta kirgandan so‘ng internetsiz ham ochiladi")

                        Spacer(Modifier.height(4.dp))

                        Button(
                            onClick = onGoogleSignIn,
                            enabled = !isSigningIn,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldPrimary,
                                contentColor = ObsidianBg,
                                disabledContainerColor = EmeraldContainer,
                                disabledContentColor = EmeraldPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("google_sign_in_button"),
                        ) {
                            if (isSigningIn) {
                                CircularProgressIndicator(
                                    color = EmeraldPrimary,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text("Kirilmoqda...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Filled.AccountCircle, contentDescription = null, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(10.dp))
                                Text("Email (Google) orqali kirish", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        }
                    }
                }
            } else {
                // Clean Email + 6-digit verification code card (reads workspace/smtp/smtp silently)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (otpSentToEmail != null) Icons.Filled.MarkEmailRead else Icons.Filled.Email,
                                contentDescription = null,
                                tint = CyanAccent,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (otpSentToEmail != null) "6 xonali kodni kiriting" else "Email orqali kirish",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                        }

                        OutlinedTextField(
                            value = emailInput,
                            onValueChange = { emailInput = it },
                            enabled = otpSentToEmail == null && !isSendingOtp,
                            label = { Text("Email manzilingiz") },
                            placeholder = { Text("example@gmail.com") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyanAccent,
                                unfocusedBorderColor = ObsidianBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("email_otp_input"),
                        )

                        if (otpSentToEmail != null) {
                            Text(
                                "$otpSentToEmail manziliga 6 xonali tasdiqlash kodi yuborildi (5 daqiqa amal qiladi).",
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldPrimary,
                            )
                            OutlinedTextField(
                                value = codeInput,
                                onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) codeInput = it },
                                label = { Text("6 xonali kod") },
                                placeholder = { Text("123456") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = EmeraldPrimary,
                                    unfocusedBorderColor = ObsidianBorder,
                                    focusedTextColor = EmeraldPrimary,
                                    unfocusedTextColor = TextPrimary,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("email_otp_code_input"),
                            )
                            Button(
                                onClick = { onVerifyEmailOtp(emailInput, codeInput) },
                                enabled = codeInput.length == 6 && !isVerifyingOtp,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("email_otp_verify_button"),
                            ) {
                                if (isVerifyingOtp) {
                                    CircularProgressIndicator(color = ObsidianBg, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text("Tekshirilmoqda...", fontWeight = FontWeight.Bold)
                                } else {
                                    Text("Tasdiqlash va kirish", fontWeight = FontWeight.Bold)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                TextButton(onClick = { codeInput = ""; onResetEmailOtp() }) {
                                    Text("Emailni o‘zgartirish", color = TextSecondary)
                                }
                                TextButton(
                                    enabled = otpCooldownSeconds == 0 && !isSendingOtp,
                                    onClick = { onSendEmailOtp(emailInput) },
                                ) {
                                    Text(
                                        if (otpCooldownSeconds > 0) "Qayta (${otpCooldownSeconds}s)" else "Kodni qayta yuborish",
                                        color = if (otpCooldownSeconds > 0) TextSecondary else CyanAccent,
                                    )
                                }
                            }
                        } else {
                            Button(
                                onClick = { onSendEmailOtp(emailInput) },
                                enabled = !isSendingOtp && emailInput.isNotBlank(),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = ObsidianBg),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("email_otp_send_button"),
                            ) {
                                if (isSendingOtp) {
                                    CircularProgressIndicator(color = ObsidianBg, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text("Kod yuborilmoqda...", fontWeight = FontWeight.Bold)
                                } else {
                                    Text("Tasdiqlash kodini yuborish", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }

    // Shown ONLY when Google Sign-In actually fails due to signing/SHA configuration mismatch
    if (showConfigErrorDialog) {
        val signingInfo = remember { AuthHelper.getApkSigningFingerprints(context) }
        val shaChanged = remember { AuthHelper.isApkShaMismatch(context) }
        AlertDialog(
            onDismissRequest = onDismissConfigError,
            containerColor = ObsidianSurface,
            icon = {
                Icon(Icons.Filled.Fingerprint, contentDescription = null, tint = AmberPython)
            },
            title = {
                Text(
                    if (shaChanged) "APK imzosi (SHA) o‘zgargan" else "APK imzosini tekshiring",
                    color = TextPrimary,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (shaChanged) {
                            "Ushbu APK boshqa kalit bilan yig‘ilgan (SHA-1 o‘zgargan). Google orqali kirish ishlashi uchun quyidagi yangi kalitlarni Firebase Console ga qo‘shing:"
                        } else {
                            "Ushbu APK Google hisobga ulanmadi. Firebase sozlamalariga quyidagi kalitlar qo‘shilganini tekshiring:"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    FingerprintCopyRow(context, "Package", signingInfo.packageName, onCopyToast)
                    FingerprintCopyRow(context, "SHA-1", signingInfo.sha1, onCopyToast)
                    FingerprintCopyRow(context, "SHA-256", signingInfo.sha256, onCopyToast)
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissConfigError) {
                    Text("Tushundim", color = EmeraldPrimary)
                }
            },
        )
    }
}

@Composable
private fun AuthModeButton(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) ObsidianSurfaceHigh else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.6f)) else null,
        modifier = modifier.height(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) EmeraldPrimary else TextSecondary,
            )
        }
    }
}

@Composable
private fun AuthFeatureRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(EmeraldContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.VerifiedUser,
                contentDescription = null,
                tint = EmeraldPrimary,
                modifier = Modifier.size(12.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(text = text, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
    }
}

@Composable
fun FingerprintCopyRow(
    context: Context,
    label: String,
    value: String,
    onCopied: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = AmberContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, AmberPython.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, fontSize = 10.sp, color = AmberPython, fontWeight = FontWeight.Bold)
                Text(
                    value,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    color = TextPrimary,
                )
            }
            IconButton(
                onClick = {
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText(label, value))
                    onCopied("$label nusxalandi")
                },
            ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "$label nusxalash", tint = AmberPython, modifier = Modifier.size(16.dp))
            }
        }
    }
}
