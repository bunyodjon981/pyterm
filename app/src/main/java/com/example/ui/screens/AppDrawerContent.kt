package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Publish
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.Announcement
import com.example.core.PremiumStatus
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberPython
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun AppDrawerContent(
    displayName: String,
    email: String,
    uid: String,
    isAdmin: Boolean,
    isGoogleSignedIn: Boolean = true,
    premiumStatus: PremiumStatus,
    latestAnnouncement: Announcement?,
    onOpenLibraryCreator: () -> Unit,
    onOpenPremium: () -> Unit,
    onOpenAdminPanel: () -> Unit,
    onLinkGoogle: () -> Unit = {},
    onSignOut: () -> Unit,
) {
    ModalDrawerSheet(
        drawerContainerColor = ObsidianSurface,
        drawerContentColor = TextPrimary,
        modifier = Modifier
            .fillMaxHeight()
            .width(308.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            // User profile header
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurfaceHigh,
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF0E2924), ObsidianSurfaceHigh),
                            ),
                        )
                        .padding(14.dp),
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(EmeraldContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.Person, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(26.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = displayName.ifBlank { "Foydalanuvchi" },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (isAdmin) {
                                        Spacer(Modifier.width(6.dp))
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = EmeraldContainer,
                                            border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.6f)),
                                        ) {
                                            Text(
                                                text = "ADMIN",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = EmeraldPrimary,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = email,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "ID: ${uid.take(16)}${if (uid.length > 16) "…" else ""}",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            color = TextMuted,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            if (!isGoogleSignedIn) {
                DrawerMenuItem(
                    icon = Icons.Filled.AccountCircle,
                    title = "Google bilan ulash",
                    subtitle = "Firebase statistika va bulut sinxronizatsiya",
                    accent = CyanAccent,
                    testTag = "drawer_link_google",
                    onClick = onLinkGoogle,
                )
                Spacer(Modifier.height(8.dp))
            }

            // Live ticking Premium countdown card
            Surface(
                onClick = onOpenPremium,
                shape = RoundedCornerShape(16.dp),
                color = if (premiumStatus.active) AmberContainer.copy(alpha = 0.7f) else ObsidianBg,
                border = BorderStroke(
                    1.dp,
                    if (premiumStatus.active) AmberPython.copy(alpha = 0.6f) else ObsidianBorder,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("drawer_premium_card"),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (premiumStatus.active) Icons.Filled.WorkspacePremium else Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = if (premiumStatus.active) AmberPython else CyanAccent,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (premiumStatus.active) "Premium faol" else "Bepul tarif",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (premiumStatus.active) AmberPython else TextPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = premiumStatus.formattedRemaining,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 12.sp,
                            color = if (premiumStatus.active) TextPrimary else TextSecondary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                "ASOSIY FUNKSIYALAR",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                color = TextMuted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(8.dp))

            DrawerMenuItem(
                icon = Icons.Filled.Publish,
                title = "Kutubxona yaratish",
                subtitle = if (premiumStatus.active) "PyPI ga paket yuklash" else "Premium talab qilinadi",
                accent = if (premiumStatus.active) EmeraldPrimary else AmberPython,
                trailingIcon = if (premiumStatus.active) null else Icons.Filled.Lock,
                testTag = "drawer_library_creator",
                onClick = onOpenLibraryCreator,
            )

            DrawerMenuItem(
                icon = Icons.Filled.WorkspacePremium,
                title = "Premium tarif",
                subtitle = if (isGoogleSignedIn) "Afzalliklar va obuna bo‘lish" else "Google hisob talab qilinadi",
                accent = AmberPython,
                testTag = "drawer_premium_item",
                onClick = onOpenPremium,
            )

            if (isAdmin) {
                DrawerMenuItem(
                    icon = Icons.Filled.AdminPanelSettings,
                    title = "Admin paneli",
                    subtitle = "Foydalanuvchilar va xabarlar",
                    accent = EmeraldPrimary,
                    testTag = "drawer_admin_panel",
                    onClick = onOpenAdminPanel,
                )
            }

            if (latestAnnouncement != null) {
                Spacer(Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CyanContainer.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            "So‘nggi xabar: ${latestAnnouncement.title}",
                            style = MaterialTheme.typography.labelLarge,
                            color = CyanAccent,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            latestAnnouncement.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(Modifier.weight(1f, fill = true))
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = ObsidianBorder)
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onSignOut)
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .testTag("drawer_sign_out"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, tint = CoralError)
                Spacer(Modifier.width(12.dp))
                Text("Chiqish", color = CoralError, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun DrawerMenuItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    trailingIcon: ImageVector? = null,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = ObsidianBg.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1)
            }
            if (trailingIcon != null) {
                Icon(trailingIcon, contentDescription = null, tint = AmberPython, modifier = Modifier.size(18.dp))
            }
        }
    }
}
