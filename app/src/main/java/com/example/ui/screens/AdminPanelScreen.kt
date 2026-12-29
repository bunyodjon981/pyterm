package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.PremiumManager
import com.example.core.PublishedPackage
import com.example.core.UserAccount
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberPython
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanAccent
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
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPanelScreen(
    users: List<UserAccount>,
    packages: List<PublishedPackage>,
    onBack: () -> Unit,
    onGrantPremium: (targetUid: String, active: Boolean, unlimited: Boolean, expiresAtMs: Long, planLabel: String) -> Unit,
    onPublishAnnouncement: (title: String, body: String) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var selectedUser by remember { mutableStateOf<UserAccount?>(null) }
    var annTitle by remember { mutableStateOf("") }
    var annBody by remember { mutableStateOf("") }
    var sectionTab by remember { mutableIntStateOf(0) } // 0 = Users, 1 = Published Packages
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val activePremiumCount = users.count {
        it.premiumActive && (it.premiumUnlimited || it.premiumExpiresAtMs > nowMs)
    }
    val freeCount = (users.size - activePremiumCount).coerceAtLeast(0)

    val filteredUsers = remember(users, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) users
        else users.filter {
            it.email.lowercase().contains(q) ||
                it.displayName.lowercase().contains(q) ||
                it.effectiveUid.lowercase().contains(q)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xFF0E2924), ObsidianBg)))
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("admin_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Orqaga", tint = TextPrimary)
            }
            Column {
                Text("Admin paneli", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Text("Statistika, Premium boshqaruvi va xabarlar", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Live stats cards
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AdminStatCard("Jami", "${users.size}", CyanAccent, Modifier.weight(1f))
                    AdminStatCard("Premium", "$activePremiumCount", AmberPython, Modifier.weight(1f))
                    AdminStatCard("Bepul", "$freeCount", TextSecondary, Modifier.weight(1f))
                    AdminStatCard("Paket", "${packages.size}", EmeraldPrimary, Modifier.weight(1f))
                }
            }

            // Broadcast announcement composer
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Campaign, contentDescription = null, tint = CyanAccent)
                            Spacer(Modifier.width(8.dp))
                            Text("Barcha foydalanuvchilarga xabar", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        OutlinedTextField(
                            value = annTitle,
                            onValueChange = { annTitle = it },
                            label = { Text("Sarlavha") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyanAccent,
                                unfocusedBorderColor = ObsidianBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = annBody,
                            onValueChange = { annBody = it },
                            label = { Text("Xabar matni") },
                            minLines = 2,
                            maxLines = 4,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyanAccent,
                                unfocusedBorderColor = ObsidianBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                if (annTitle.isNotBlank() && annBody.isNotBlank()) {
                                    onPublishAnnouncement(annTitle, annBody)
                                    annTitle = ""
                                    annBody = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = ObsidianBg),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("admin_send_announcement"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Xabar yuborish", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Section switcher: Users vs Published packages
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = sectionTab == 0,
                        onClick = { sectionTab = 0 },
                        label = { Text("Foydalanuvchilar (${users.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldContainer,
                            selectedLabelColor = EmeraldPrimary,
                            containerColor = ObsidianSurface,
                        ),
                        modifier = Modifier.testTag("admin_tab_users"),
                    )
                    FilterChip(
                        selected = sectionTab == 1,
                        onClick = { sectionTab = 1 },
                        label = { Text("Paketlar (${packages.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldContainer,
                            selectedLabelColor = EmeraldPrimary,
                            containerColor = ObsidianSurface,
                        ),
                        modifier = Modifier.testTag("admin_tab_packages"),
                    )
                }
            }

            if (sectionTab == 0) {
                item {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = TextSecondary) },
                        label = { Text("Foydalanuvchi qidirish (email, ism, ID)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = EmeraldPrimary,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (filteredUsers.isEmpty()) {
                    item {
                        Text(
                            "Foydalanuvchilar topilmadi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                }

                items(filteredUsers, key = { it.effectiveUid }) { user ->
                    val isPrem = user.premiumActive && (user.premiumUnlimited || user.premiumExpiresAtMs > nowMs)
                    Surface(
                        onClick = { selectedUser = user },
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(
                            1.dp,
                            if (isPrem) AmberPython.copy(alpha = 0.5f) else ObsidianBorder,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    user.displayName.ifBlank { user.email },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                )
                                Text(user.email, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                Text(
                                    "ID: ${user.effectiveUid.take(18)}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    color = TextMuted,
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (isPrem) AmberContainer else ObsidianSurfaceHigh,
                            ) {
                                Text(
                                    text = when {
                                        isPrem && user.premiumUnlimited -> "∞ Cheksiz"
                                        isPrem -> PremiumManager.formatDuration(user.premiumExpiresAtMs - nowMs)
                                        else -> "Bepul"
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isPrem) AmberPython else TextSecondary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                if (packages.isEmpty()) {
                    item {
                        Text(
                            "Hali birorta kutubxona joylanmagan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                }
                items(packages, key = { it.id.ifBlank { "${it.userId}_${it.name}_${it.version}" } }) { pkg ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Inventory2, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${pkg.name} v${pkg.version}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                )
                                if (pkg.summary.isNotBlank()) {
                                    Text(pkg.summary, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                }
                                if (pkg.commands.isNotEmpty()) {
                                    Text(
                                        "Buyruqlar: ${pkg.commands.joinToString(", ")}",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 10.sp,
                                        color = CyanAccent,
                                    )
                                }
                                Text(
                                    "${pkg.fileCount} ta fayl • EGASI: ${pkg.userId.take(12)}",
                                    fontSize = 10.sp,
                                    color = TextMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    selectedUser?.let { target ->
        var customAmount by remember(target.effectiveUid) { mutableStateOf("10") }
        var customUnit by remember(target.effectiveUid) { mutableStateOf("Kun") }

        ModalBottomSheet(
            onDismissRequest = { selectedUser = null },
            containerColor = ObsidianSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.WorkspacePremium, contentDescription = null, tint = AmberPython)
                    Spacer(Modifier.width(8.dp))
                    Text("Premium berish", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                }
                Text("${target.displayName} (${target.email})", style = MaterialTheme.typography.bodySmall, color = TextSecondary)

                val presets = listOf(
                    Triple("10 daqiqa", 10L * 60_000L, false),
                    Triple("1 soat", 60L * 60_000L, false),
                    Triple("1 kun", 86_400_000L, false),
                    Triple("7 kun", 7L * 86_400_000L, false),
                    Triple("30 kun", 30L * 86_400_000L, false),
                    Triple("1 yil", 365L * 86_400_000L, false),
                    Triple("Cheksiz ∞", 0L, true),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presets.forEach { (label, durationMs, unlimited) ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                val expires = if (unlimited) 0L else System.currentTimeMillis() + durationMs
                                onGrantPremium(target.effectiveUid, true, unlimited, expires, label)
                                selectedUser = null
                            },
                            label = { Text(label, color = if (unlimited) EmeraldPrimary else AmberPython) },
                            colors = FilterChipDefaults.filterChipColors(containerColor = ObsidianSurfaceHigh),
                        )
                    }
                }

                // Custom duration row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = customAmount,
                        onValueChange = { if (it.all { ch -> ch.isDigit() }) customAmount = it },
                        label = { Text("Miqdor") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(100.dp),
                    )
                    listOf("Daqiqa", "Soat", "Kun").forEach { unit ->
                        FilterChip(
                            selected = customUnit == unit,
                            onClick = { customUnit = unit },
                            label = { Text(unit, fontSize = 11.sp) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            onGrantPremium(target.effectiveUid, false, false, 0L, "Bepul")
                            selectedUser = null
                        },
                        border = BorderStroke(1.dp, CoralError.copy(alpha = 0.6f)),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Text("Bepulga tushir", color = CoralError)
                    }
                    Button(
                        onClick = {
                            val amt = customAmount.toLongOrNull() ?: 1L
                            val mult = when (customUnit) {
                                "Daqiqa" -> 60_000L
                                "Soat" -> 3_600_000L
                                else -> 86_400_000L
                            }
                            val expires = System.currentTimeMillis() + (amt.coerceAtLeast(1L) * mult)
                            onGrantPremium(target.effectiveUid, true, false, expires, "$amt $customUnit")
                            selectedUser = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Text("Qo‘llash", fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun AdminStatCard(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = accent)
            Text(label, fontSize = 11.sp, color = TextSecondary)
        }
    }
}
