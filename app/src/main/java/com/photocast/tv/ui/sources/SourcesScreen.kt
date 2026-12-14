package com.photocast.tv.ui.sources

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.photocast.tv.data.db.PhotoSourceEntity
import com.photocast.tv.data.db.SourceType
import com.photocast.tv.data.smb.SmbTestResult
import com.photocast.tv.ui.AppScreen
import com.photocast.tv.ui.MainViewModel
import com.photocast.tv.ui.components.TvButton
import com.photocast.tv.ui.components.TvFocusableCard
import com.photocast.tv.ui.theme.TvColors
import kotlinx.coroutines.launch
import java.io.File

private enum class SourceDialogMode {
    NONE,
    LOCAL_BROWSER,
    ADD_SMB
}

@Composable
fun SourcesScreen(
    viewModel: MainViewModel,
    sources: List<PhotoSourceEntity>,
    activePhotoCount: Int,
    isScanning: Boolean,
    scanStatus: String?,
    onBackToSlideshow: () -> Unit
) {
    val context = LocalContext.current
    var dialogMode by remember { mutableStateOf(SourceDialogMode.NONE) }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            dialogMode = SourceDialogMode.LOCAL_BROWSER
        } else {
            viewModel.showToast("Storage permission needed to browse USB/Local folders")
        }
    }

    val safTreeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val label = uri.lastPathSegment?.substringAfterLast(':')?.ifBlank { "External Folder" } ?: "External Folder"
            viewModel.addSafSource(label, uri.toString())
        }
    }

    when (dialogMode) {
        SourceDialogMode.LOCAL_BROWSER -> {
            LocalFolderBrowserPanel(
                viewModel = viewModel,
                onSelectFolder = { path ->
                    val name = File(path).name.ifBlank { "USB / Local" }
                    viewModel.addLocalOrUsbSource(name, path)
                    dialogMode = SourceDialogMode.NONE
                },
                onOpenSystemPicker = {
                    runCatching { safTreeLauncher.launch(null) }
                        .onFailure { viewModel.showToast("System folder picker unavailable on this TV") }
                },
                onClose = { dialogMode = SourceDialogMode.NONE }
            )
            return
        }
        SourceDialogMode.ADD_SMB -> {
            AddSmbSourcePanel(
                viewModel = viewModel,
                onClose = { dialogMode = SourceDialogMode.NONE }
            )
            return
        }
        SourceDialogMode.NONE -> Unit
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .padding(28.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TvButton(
                    text = "Back to Slideshow",
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    onClick = onBackToSlideshow
                )
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(
                        text = "Photo Sources & Library",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TvColors.TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "$activePhotoCount active photos across all checked folders & subfolders",
                        style = MaterialTheme.typography.bodySmall,
                        color = TvColors.TextSecondary
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvButton(
                    text = "Add USB / Local",
                    icon = Icons.Default.Usb,
                    selected = true,
                    onClick = {
                        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Manifest.permission.READ_MEDIA_IMAGES
                        } else {
                            Manifest.permission.READ_EXTERNAL_STORAGE
                        }
                        mediaPermissionLauncher.launch(perm)
                    }
                )
                TvButton(
                    text = "Add PC Folder (Wi-Fi)",
                    icon = Icons.Default.Computer,
                    accent = true,
                    onClick = { dialogMode = SourceDialogMode.ADD_SMB }
                )
                TvButton(
                    text = "Rescan All",
                    icon = Icons.Default.Refresh,
                    onClick = { viewModel.rescanAllSources() }
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        if (isScanning) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TvColors.Primary.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = scanStatus ?: "Scanning folders and all subfolders...",
                    color = TvColors.TextPrimary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        if (sources.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(TvColors.Surface, RoundedCornerShape(16.dp))
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = TvColors.Primary,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "No Photo Folders Added Yet",
                    style = MaterialTheme.typography.titleLarge,
                    color = TvColors.TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Add a USB drive, local folder, or Windows PC shared folder. All subfolders are scanned automatically into one combined library.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TvColors.TextSecondary
                )
                Spacer(Modifier.height(18.dp))
                TvButton(
                    text = "Tip: Add PC Folder from Phone via QR",
                    icon = Icons.Default.QrCode2,
                    onClick = { viewModel.navigateTo(AppScreen.COMPANION) }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(sources, key = { it.id }) { source ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TvColors.Surface, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TvFocusableCard(
                            onClick = { viewModel.toggleSourceEnabled(source) },
                            modifier = Modifier.weight(1f),
                            containerColor = Color.Transparent
                        ) { _ ->
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (source.isEnabled) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    tint = if (source.isEnabled) TvColors.Primary else TvColors.TextSecondary,
                                    modifier = Modifier.size(26.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Icon(
                                    imageVector = if (source.type == SourceType.SMB_LAN) Icons.Default.Wifi else Icons.Default.Usb,
                                    contentDescription = null,
                                    tint = if (source.type == SourceType.SMB_LAN) TvColors.Accent else TvColors.Success,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = source.name,
                                        color = TvColors.TextPrimary,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${source.location}  •  ${source.photoCount} photos (incl. subfolders)",
                                        color = TvColors.TextSecondary,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    if (!source.lastError.isNullOrBlank()) {
                                        Text(
                                            text = "Last note: ${source.lastError}",
                                            color = TvColors.Warning,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.width(10.dp))
                        TvButton(
                            text = "Rescan",
                            icon = Icons.Default.Refresh,
                            onClick = { viewModel.rescanSource(source.id) }
                        )
                        Spacer(Modifier.width(8.dp))
                        TvButton(
                            text = "",
                            icon = Icons.Default.Delete,
                            danger = true,
                            onClick = { viewModel.deleteSource(source) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalFolderBrowserPanel(
    viewModel: MainViewModel,
    onSelectFolder: (String) -> Unit,
    onOpenSystemPicker: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val roots = remember { viewModel.getLocalStorageRoots() }
    var currentPath by remember { mutableStateOf(roots.firstOrNull()?.path ?: "/storage") }
    val subdirs = remember(currentPath) { viewModel.listLocalSubdirs(currentPath) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .padding(28.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TvButton(text = "Cancel", icon = Icons.AutoMirrored.Filled.ArrowBack, onClick = onClose)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(
                        text = "Select USB or Local Folder",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TvColors.TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Current: $currentPath (all subfolders inside will be included)",
                        style = MaterialTheme.typography.bodySmall,
                        color = TvColors.TextSecondary
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
                    TvButton(
                        text = "Grant Full USB Access",
                        onClick = {
                            runCatching {
                                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                context.startActivity(intent)
                            }
                        }
                    )
                }
                TvButton(
                    text = "System Picker",
                    icon = Icons.Default.CreateNewFolder,
                    onClick = onOpenSystemPicker
                )
                TvButton(
                    text = "✓ Use This Folder",
                    selected = true,
                    onClick = { onSelectFolder(currentPath) }
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // Storage Drive / Root Chips
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            roots.forEach { root ->
                TvButton(
                    text = root.name,
                    icon = if (root.isRemovable) Icons.Default.Usb else Icons.Default.Folder,
                    selected = currentPath.startsWith(root.path),
                    onClick = { currentPath = root.path }
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val parent = File(currentPath).parentFile
            if (parent != null && parent.canRead() && roots.none { it.path == currentPath }) {
                item {
                    TvFocusableCard(onClick = { currentPath = parent.absolutePath }) { _ ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = TvColors.TextSecondary)
                            Spacer(Modifier.width(12.dp))
                            Text(".. (Up one level)", color = TvColors.TextSecondary)
                        }
                    }
                }
            }

            items(subdirs, key = { it.absolutePath }) { dir ->
                TvFocusableCard(onClick = { currentPath = dir.absolutePath }) { _ ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Folder, null, tint = TvColors.Primary)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = dir.name,
                            color = TvColors.TextPrimary,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddSmbSourcePanel(
    viewModel: MainViewModel,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var share by remember { mutableStateOf("") }
    var subPath by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var domain by remember { mutableStateOf("") }

    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<SmbTestResult?>(null) }
    var browseFolders by remember { mutableStateOf<List<String>>(emptyList()) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = TvColors.Primary,
        unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
        focusedTextColor = TvColors.TextPrimary,
        unfocusedTextColor = TvColors.TextPrimary,
        focusedLabelColor = TvColors.Primary,
        unfocusedLabelColor = TvColors.TextSecondary
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .padding(28.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TvButton(text = "Cancel", icon = Icons.AutoMirrored.Filled.ArrowBack, onClick = onClose)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(
                        text = "Add PC Shared Folder (Wi-Fi SMB)",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TvColors.TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Password is encrypted on TV. Tip: You can also enter these from your Phone via QR!",
                        style = MaterialTheme.typography.bodySmall,
                        color = TvColors.TextSecondary
                    )
                }
            }

            TvButton(
                text = "Open Phone Entry (QR)",
                icon = Icons.Default.QrCode2,
                accent = true,
                onClick = { viewModel.navigateTo(AppScreen.COMPANION) }
            )
        }

        Spacer(Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Display Name (e.g. Family PC)") },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = host,
                onValueChange = { host = it },
                label = { Text("PC IP Address (e.g. 192.168.1.25)") },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = share,
                onValueChange = { share = it },
                label = { Text("Windows Share Name (e.g. Photos)") },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = subPath,
                onValueChange = { subPath = it },
                label = { Text("Subfolder (optional, e.g. Trips)") },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("Windows Username (blank for Guest)") },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password (encrypted)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = domain,
                onValueChange = { domain = it },
                label = { Text("Domain (optional)") },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.weight(0.7f)
            )
        }

        Spacer(Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TvButton(
                text = if (testing) "Testing..." else "Test Connection",
                icon = Icons.Default.Wifi,
                onClick = {
                    scope.launch {
                        testing = true
                        val res = viewModel.testSmbConnection(host, share, subPath, username, password, domain)
                        testResult = res
                        browseFolders = res.sampleFolders
                        testing = false
                    }
                }
            )
            TvButton(
                text = "Browse Subfolders",
                icon = Icons.Default.Folder,
                onClick = {
                    scope.launch {
                        testing = true
                        viewModel.listSmbSubfolders(host, share, subPath, username, password, domain)
                            .onSuccess { browseFolders = it }
                            .onFailure { testResult = SmbTestResult(false, it.message ?: "Browse failed") }
                        testing = false
                    }
                }
            )
            TvButton(
                text = "Save & Scan All Subfolders",
                selected = true,
                onClick = {
                    if (host.isBlank() || share.isBlank()) {
                        testResult = SmbTestResult(false, "PC IP and Share Name are required.")
                        return@TvButton
                    }
                    viewModel.addSmbSource(name, host, share, subPath, username, password, domain)
                    onClose()
                }
            )
        }

        if (testResult != null) {
            Spacer(Modifier.height(14.dp))
            val ok = testResult!!.success
            Text(
                text = testResult!!.message,
                color = if (ok) TvColors.Success else TvColors.Danger,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        (if (ok) TvColors.Success else TvColors.Danger).copy(alpha = 0.14f),
                        RoundedCornerShape(10.dp)
                    )
                    .padding(12.dp)
            )
        }

        if (browseFolders.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Subfolders inside current path (click to drill in, or Save above to include all):",
                color = TvColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (subPath.isNotBlank()) {
                    TvButton(
                        text = ".. Up",
                        onClick = {
                            subPath = subPath.trim('\\', '/').substringBeforeLast('\\', "")
                        }
                    )
                }
                browseFolders.take(6).forEach { folder ->
                    TvButton(
                        text = folder,
                        icon = Icons.Default.Folder,
                        onClick = {
                            subPath = if (subPath.isBlank()) folder else "$subPath\\$folder"
                        }
                    )
                }
            }
        }
    }
}
