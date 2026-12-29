package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.AvailabilityResult
import com.example.core.PublishResult
import com.example.core.PyPiPublisher
import com.example.core.StagedLibraryItem
import com.example.core.TerminalEngine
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
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun LibraryCreatorScreen(
    publisher: PyPiPublisher,
    authorName: String,
    authorEmail: String,
    onBack: () -> Unit,
    onPublishedRecord: (PublishResult, String) -> Unit,
    onInstallPublished: (String) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var packageName by remember { mutableStateOf("") }
    var version by remember { mutableStateOf("1.0.0") }
    var summary by remember { mutableStateOf("") }
    var isChecking by remember { mutableStateOf(false) }
    var availability by remember { mutableStateOf<AvailabilityResult?>(null) }

    val stagedItems = remember { mutableStateListOf<StagedLibraryItem>() }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }

    var isUploading by remember { mutableStateOf(false) }
    var uploadProgress by remember { mutableIntStateOf(0) }
    var uploadError by remember { mutableStateOf<String?>(null) }
    var publishedResult by remember { mutableStateOf<PublishResult?>(null) }

    val spinTransition = rememberInfiniteTransition(label = "check_spin")
    val spinAngle by spinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "spin_angle",
    )

    val pickFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        uris.forEach { uri ->
            publisher.readBytesFromUri(uri).onSuccess { (name, bytes) ->
                val clean = name.replace(Regex("[/\\\\:*?\"<>|]"), "_")
                val exists = stagedItems.any { !it.isDirectory && it.relativePath == clean }
                val rel = if (exists) "${System.currentTimeMillis() % 10000}_$clean" else clean
                stagedItems.add(
                    StagedLibraryItem(
                        id = UUID.randomUUID().toString(),
                        relativePath = rel,
                        isDirectory = false,
                        bytes = bytes,
                    ),
                )
            }.onFailure {
                onShowMessage(it.message ?: "Fayl o‘qilmadi")
            }
        }
    }

    val animatedProgress by animateFloatAsState(
        targetValue = (uploadProgress / 100f).coerceIn(0f, 1f),
        animationSpec = tween(200),
        label = "upload_progress",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xFF0E2924), ObsidianBg)))
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("creator_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Orqaga", tint = TextPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Kutubxona yaratish", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    Text("Haqiqiy PyPI ga yuklash (pip install)", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }

            if (publishedResult != null) {
                val res = publishedResult!!
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .clip(CircleShape)
                            .background(EmeraldContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = "Yuklandi",
                            tint = EmeraldPrimary,
                            modifier = Modifier.size(54.dp),
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "Fayl muvaffaqiyatli yuklandi!",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${res.normalizedName} v${res.version} PyPI serveriga joylandi.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                "O‘rnatish: pip install ${res.normalizedName}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.sp,
                                color = CyanAccent,
                            )
                            if (res.entryPoints.isNotEmpty()) {
                                Text(
                                    "Ishga tushirish buyruqlari: ${res.entryPoints.joinToString(", ")}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 12.sp,
                                    color = EmeraldPrimary,
                                )
                            }
                            Text(
                                "Hajmi: ${TerminalEngine.humanSize(res.wheelBytesSize)} • ${res.fileCount} ta fayl",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = { onInstallPublished(res.normalizedName) },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Hoziroq pip install ${res.normalizedName}", fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            publishedResult = null
                            uploadProgress = 0
                            stagedItems.clear()
                            packageName = ""
                            availability = null
                        },
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text("Yana kutubxona yaratish", color = TextPrimary)
                    }
                }
                return@Column
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Open library name search + animated check button
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Ochiq kutubxona izlash", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = packageName,
                                    onValueChange = {
                                        packageName = it
                                        availability = null
                                    },
                                    label = { Text("Kutubxona nomi (masalan: salom)") },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = when (availability) {
                                            is AvailabilityResult.Available -> EmeraldPrimary
                                            is AvailabilityResult.Taken -> CoralError
                                            else -> CyanAccent
                                        },
                                        unfocusedBorderColor = ObsidianBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("creator_name_input"),
                                )
                                Button(
                                    onClick = {
                                        if (isChecking) return@Button
                                        isChecking = true
                                        availability = null
                                        scope.launch {
                                            availability = publisher.checkAvailability(packageName)
                                            isChecking = false
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = ObsidianBg),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                                    modifier = Modifier
                                        .height(54.dp)
                                        .testTag("creator_check_button"),
                                ) {
                                    Icon(
                                        imageVector = if (isChecking) Icons.Filled.Refresh else Icons.Filled.Search,
                                        contentDescription = "Tekshirish",
                                        modifier = Modifier
                                            .size(18.dp)
                                            .then(if (isChecking) Modifier.rotate(spinAngle) else Modifier),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Tekshir", fontWeight = FontWeight.Bold)
                                }
                            }

                            AnimatedVisibility(visible = availability != null) {
                                when (val res = availability) {
                                    is AvailabilityResult.Available -> {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = EmeraldContainer,
                                            border = BorderStroke(1.dp, EmeraldPrimary),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    "Bo‘sh, ochiq kutubxona ishlatish mumkin (${res.normalizedName})!",
                                                    color = EmeraldPrimary,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                    }
                                    is AvailabilityResult.Taken -> {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = CoralContainer,
                                            border = BorderStroke(1.dp, CoralError),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = CoralError, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    "Bunday kutubxona mavjud (v${res.version}). Boshqasini urinib ko‘ring.",
                                                    color = CoralError,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                    }
                                    is AvailabilityResult.Error -> {
                                        Text(res.message, color = CoralError, style = MaterialTheme.typography.bodySmall)
                                    }
                                    null -> {}
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = version,
                                    onValueChange = { version = it },
                                    label = { Text("Versiya") },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = EmeraldPrimary,
                                        unfocusedBorderColor = ObsidianBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                    ),
                                    modifier = Modifier.width(110.dp),
                                )
                                OutlinedTextField(
                                    value = summary,
                                    onValueChange = { summary = it },
                                    label = { Text("Qisqa tavsif") },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = EmeraldPrimary,
                                        unfocusedBorderColor = ObsidianBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                // Staging actions header
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Yuklaydigan ma’lumotlar (${stagedItems.size})", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                "Har bir Python (.py) fayl tepasida terminalda chaqirish buyrug‘ini kiriting (masalan: salom1, salom2).",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { showNewFileDialog = true },
                                    border = BorderStroke(1.dp, ObsidianBorder),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Fayl", color = TextPrimary, fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { showNewFolderDialog = true },
                                    border = BorderStroke(1.dp, ObsidianBorder),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Filled.CreateNewFolder, contentDescription = null, tint = AmberPython, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Papka", color = TextPrimary, fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { pickFilesLauncher.launch(arrayOf("*/*")) },
                                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.6f)),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Filled.UploadFile, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Telefondan", color = CyanAccent, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // Staged items list with mandatory caller command field above each .py file
                items(stagedItems, key = { it.id }) { item ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(
                            1.dp,
                            if (item.hasCommandError) CoralError else ObsidianBorder,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            // Required caller command name ABOVE every .py file
                            if (item.isPython) {
                                OutlinedTextField(
                                    value = item.entryCommand,
                                    onValueChange = { newCmd ->
                                        val idx = stagedItems.indexOfFirst { it.id == item.id }
                                        if (idx >= 0) {
                                            stagedItems[idx] = item.copy(
                                                entryCommand = newCmd.replace(" ", ""),
                                                hasCommandError = false,
                                            )
                                        }
                                    },
                                    label = { Text("Chaqiruvchi nom (majburiy)") },
                                    placeholder = { Text("masalan: salomlar") },
                                    isError = item.hasCommandError,
                                    supportingText = if (item.hasCommandError) {
                                        { Text("Chaqiruvchi nomni kiriting!", color = CoralError) }
                                    } else null,
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = EmeraldPrimary,
                                        unfocusedBorderColor = ObsidianBorder,
                                        errorBorderColor = CoralError,
                                        errorLabelColor = CoralError,
                                        focusedTextColor = EmeraldPrimary,
                                        unfocusedTextColor = EmeraldPrimary,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(8.dp))
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = when {
                                        item.isDirectory -> Icons.Filled.Folder
                                        item.isPython -> Icons.Filled.Code
                                        else -> Icons.AutoMirrored.Filled.InsertDriveFile
                                    },
                                    contentDescription = null,
                                    tint = when {
                                        item.isDirectory -> AmberPython
                                        item.isPython -> EmeraldPrimary
                                        else -> CyanAccent
                                    },
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        item.relativePath,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 12.sp,
                                        color = TextPrimary,
                                    )
                                    Text(
                                        if (item.isDirectory) "Papka" else TerminalEngine.humanSize(item.bytes.size.toLong()),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                    )
                                }
                                IconButton(onClick = { stagedItems.removeAll { it.id == item.id } }) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "O‘chirish", tint = CoralError)
                                }
                            }
                        }
                    }
                }

                // Upload progress & error
                item {
                    AnimatedVisibility(visible = isUploading) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ObsidianSurfaceHigh,
                            border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("PyPI ga yuklanmoqda...", color = EmeraldPrimary, fontWeight = FontWeight.Bold)
                                    Text("$uploadProgress%", fontFamily = JetBrainsMonoFontFamily, color = TextPrimary, fontWeight = FontWeight.Bold)
                                }
                                LinearProgressIndicator(
                                    progress = { animatedProgress },
                                    color = EmeraldPrimary,
                                    trackColor = ObsidianBg,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                )
                            }
                        }
                    }
                    AnimatedVisibility(visible = !uploadError.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CoralContainer,
                            border = BorderStroke(1.dp, CoralError),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                        ) {
                            Text(uploadError.orEmpty(), color = CoralError, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            // Bottom Upload button
            Surface(
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = {
                        uploadError = null
                        if (!publisher.isValidPackageName(packageName)) {
                            uploadError = "Avval to‘g‘ri kutubxona nomini kiriting!"
                            return@Button
                        }
                        if (stagedItems.none { !it.isDirectory }) {
                            uploadError = "Kamida bitta fayl qo‘shing!"
                            return@Button
                        }
                        // Highlight any .py file missing caller command name in RED
                        var hasMissingCmd = false
                        for (i in stagedItems.indices) {
                            val it = stagedItems[i]
                            if (it.isPython && it.entryCommand.trim().isEmpty()) {
                                stagedItems[i] = it.copy(hasCommandError = true)
                                hasMissingCmd = true
                            }
                        }
                        if (hasMissingCmd) {
                            uploadError = "Barcha Python fayllar uchun chaqiruvchi nomni kiriting (qizil maydonlar)!"
                            return@Button
                        }
                        isUploading = true
                        uploadProgress = 1
                        scope.launch {
                            publisher.buildAndUploadWheel(
                                packageName = packageName,
                                version = version,
                                summary = summary,
                                authorName = authorName,
                                authorEmail = authorEmail,
                                items = stagedItems.toList(),
                                onProgress = { pct -> uploadProgress = pct },
                            ).onSuccess { res ->
                                isUploading = false
                                uploadProgress = 100
                                publishedResult = res
                                onPublishedRecord(res, summary)
                            }.onFailure { err ->
                                isUploading = false
                                uploadError = err.message ?: "Yuklash xatosi"
                            }
                        }
                    },
                    enabled = !isUploading,
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .height(54.dp)
                        .testTag("creator_upload_button"),
                ) {
                    if (isUploading) {
                        CircularProgressIndicator(color = ObsidianBg, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Yuklanmoqda ($uploadProgress%)...", fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Filled.CloudUpload, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text("PyPI ga Yuklash", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                }
            }
        }
    }

    if (showNewFileDialog) {
        var relPath by remember { mutableStateOf("main.py") }
        var code by remember { mutableStateOf("def main():\n    print(\"Salom, dunyo!\")\n\nif __name__ == \"__main__\":\n    main()\n") }
        AlertDialog(
            onDismissRequest = { showNewFileDialog = false },
            containerColor = ObsidianSurface,
            title = { Text("Yangi fayl qo‘shish", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = relPath,
                        onValueChange = { relPath = it },
                        label = { Text("Fayl nomi yoki papka/fayl") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        label = { Text("Kod / Matn") },
                        minLines = 5,
                        maxLines = 8,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val clean = relPath.trim().trim('/')
                        if (clean.isNotEmpty()) {
                            stagedItems.add(
                                StagedLibraryItem(
                                    id = UUID.randomUUID().toString(),
                                    relativePath = clean,
                                    isDirectory = false,
                                    bytes = code.toByteArray(Charsets.UTF_8),
                                ),
                            )
                        }
                        showNewFileDialog = false
                    },
                ) { Text("Qo‘shish", color = EmeraldPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { showNewFileDialog = false }) { Text("Bekor", color = TextSecondary) }
            },
        )
    }

    if (showNewFolderDialog) {
        var folderName by remember { mutableStateOf("utils") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            containerColor = ObsidianSurface,
            title = { Text("Yangi papka qo‘shish", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Papka nomi") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val clean = folderName.trim().trim('/')
                        if (clean.isNotEmpty()) {
                            stagedItems.add(
                                StagedLibraryItem(
                                    id = UUID.randomUUID().toString(),
                                    relativePath = clean,
                                    isDirectory = true,
                                ),
                            )
                        }
                        showNewFolderDialog = false
                    },
                ) { Text("Qo‘shish", color = EmeraldPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Bekor", color = TextSecondary) }
            },
        )
    }
}
