package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.AuthHelper
import com.example.core.PremiumStatus
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberPython
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.net.URLEncoder

@Composable
fun PremiumScreen(
    displayName: String,
    email: String,
    uid: String,
    premiumStatus: PremiumStatus,
    onBack: () -> Unit,
    onOpenCreator: () -> Unit,
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xFF2B210A), ObsidianBg)))
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("premium_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Orqaga", tint = TextPrimary)
            }
            Text("Premium tarif", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(86.dp)
                    .clip(CircleShape)
                    .background(AmberContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.WorkspacePremium,
                    contentDescription = "Premium",
                    tint = AmberPython,
                    modifier = Modifier.size(48.dp),
                )
            }

            Text(
                text = if (premiumStatus.active) "Sizda Premium faol!" else "PyTerm Premium ga o‘ting",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = if (premiumStatus.active) EmeraldPrimary else AmberPython,
                textAlign = TextAlign.Center,
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (premiumStatus.active) EmeraldContainer.copy(alpha = 0.6f) else ObsidianSurface,
                border = BorderStroke(1.dp, if (premiumStatus.active) EmeraldPrimary else ObsidianBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        if (premiumStatus.active) "Qolgan vaqt (offline ham ishlaydi)" else "Joriy holat",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        premiumStatus.formattedRemaining,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (premiumStatus.active) EmeraldPrimary else TextPrimary,
                    )
                }
            }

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
                    Text("Premium imkoniyatlari", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    PremiumBenefitRow("Cheksiz PyPI kutubxona yaratish va joylash")
                    PremiumBenefitRow("Bo‘sh ochiq nomlarni real vaqtda PyPI dan tekshirish")
                    PremiumBenefitRow("Har bir Python faylga alohida terminal chaqiruvchi nom berish")
                    PremiumBenefitRow("1% dan 100% gacha real yuklash animatsiyasi va tarixi")
                    PremiumBenefitRow("Hisobga bog‘langan taymer — internet o‘chirilganda ham aniq ishlaydi")
                }
            }

            if (premiumStatus.active) {
                Button(
                    onClick = onOpenCreator,
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                ) {
                    Text("Kutubxona yaratishga o‘tish", fontWeight = FontWeight.Bold)
                }
            }

            Button(
                onClick = {
                    val msg = buildString {
                        appendLine("Assalomu alaykum! PyTerm Premium obuna bo‘lmoqchiman.")
                        appendLine("Ism: ${displayName.ifBlank { "-" }}")
                        appendLine("Email: $email")
                        appendLine("Account ID: $uid")
                    }
                    val encoded = URLEncoder.encode(msg, "UTF-8")
                    val url = "https://t.me/${AuthHelper.TELEGRAM_USERNAME}?text=$encoded"
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    runCatching { context.startActivity(intent) }
                },
                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = ObsidianBg),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("premium_subscribe_telegram"),
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text(
                    if (premiumStatus.active) "Muddatni uzaytirish (Telegram)" else "Obuna bo‘lish (@${AuthHelper.TELEGRAM_USERNAME})",
                    fontWeight = FontWeight.Bold,
                )
            }

            Text(
                "Tugmani bosganingizda Telegram ochilib, sizning Email va Account ID raqamingiz avtomatik xabar ichiga yoziladi.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun PremiumBenefitRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
    }
}
