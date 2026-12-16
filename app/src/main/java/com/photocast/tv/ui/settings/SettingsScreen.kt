package com.photocast.tv.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.photocast.tv.BuildConfig
import com.photocast.tv.data.db.PlayMode
import com.photocast.tv.data.db.PlayerSize
import com.photocast.tv.data.db.ScaleMode
import com.photocast.tv.data.db.TransitionType
import com.photocast.tv.data.prefs.AppSettings
import com.photocast.tv.data.update.ReleaseInfo
import com.photocast.tv.ui.MainViewModel
import com.photocast.tv.ui.components.QrCodeImage
import com.photocast.tv.ui.components.TvButton
import com.photocast.tv.ui.components.TvCheckboxRow
import com.photocast.tv.ui.components.TvTextField
import com.photocast.tv.ui.theme.TvColors

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    settings: AppSettings,
    hiddenPhotoCount: Int,
    sleepRemainingSec: Int,
    releaseInfo: ReleaseInfo?,
    updateStatus: String?,
    isDownloadingUpdate: Boolean,
    downloadProgress: Int,
    onBackToSlideshow: () -> Unit
) {
    val context = LocalContext.current
    var apiKeyInput by remember { mutableStateOf(viewModel.getYouTubeApiKey()) }
    var repoSlugInput by remember(settings.githubRepoSlug) { mutableStateOf(settings.githubRepoSlug) }

    val durations = listOf(5, 8, 10, 15, 30, 60, 120, 300)
    val sleepPresets = listOf(0, 30, 60, 120)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .padding(28.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvButton(
                text = "Back to Slideshow",
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                onClick = onBackToSlideshow
            )
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    text = "Settings & Preferences",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TvColors.TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "PhotoCast TV v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TvColors.TextSecondary
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        SectionTitle("Play Mode")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PlayMode.entries.forEach { mode ->
                TvButton(
                    text = mode.label,
                    selected = settings.playMode == mode,
                    onClick = { viewModel.setPlayMode(mode) }
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = settings.playMode.description,
            color = TvColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall
        )

        Spacer(Modifier.height(18.dp))

        SectionTitle("Transition Effect")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TransitionType.entries.forEach { transition ->
                TvButton(
                    text = transition.label,
                    selected = settings.transitionType == transition,
                    onClick = { viewModel.setTransitionType(transition) }
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        SectionTitle("Time Per Photo")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            durations.forEach { sec ->
                TvButton(
                    text = MainViewModel.formatDuration(sec),
                    selected = settings.slideDurationSeconds == sec,
                    onClick = { viewModel.setSlideDuration(sec) }
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        SectionTitle("Skip Small Icons & Thumbnails")
        val sizePresets = listOf(0, 25, 40, 80, 150)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sizePresets.forEach { kb ->
                TvButton(
                    text = if (kb == 0) "Off" else "$kb KB+",
                    selected = settings.minPhotoSizeKb == kb,
                    onClick = { viewModel.setMinPhotoSizeKb(kb) }
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Ignores tiny icons, album art & images smaller than ${settings.minPhotoSizeKb} KB (or under 240px) during scan & playback. Rescan Sources after changing.",
            color = TvColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall
        )

        Spacer(Modifier.height(18.dp))

        SectionTitle("Screen Fit & Overlays")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ScaleMode.entries.forEach { mode ->
                TvButton(
                    text = mode.label,
                    selected = settings.scaleMode == mode,
                    onClick = { viewModel.setScaleMode(mode) }
                )
            }
            TvButton(
                text = "Move Player (${settings.playerCorner.label})",
                onClick = { viewModel.movePlayerCorner() }
            )
            TvButton(
                text = if (settings.playerVisible) "Hide Player" else "Show Player",
                onClick = { viewModel.setPlayerVisible(!settings.playerVisible) }
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Player Size:", color = TvColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            PlayerSize.entries.forEach { size ->
                TvButton(
                    text = size.label,
                    selected = settings.playerSize == size,
                    onClick = { viewModel.setPlayerSize(size) }
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TvCheckboxRow(
                label = "Ambient Blurred Backdrop (in Fit mode)",
                subtitle = "Fills black bars around portrait photos with a soft blurred background",
                checked = settings.ambientBlurredBackdrop,
                onToggle = { viewModel.setAmbientBlur(!settings.ambientBlurredBackdrop) }
            )
            TvCheckboxRow(
                label = "Show Clock & Date Overlay",
                checked = settings.showClockOverlay,
                onToggle = { viewModel.setShowClock(!settings.showClockOverlay) }
            )
            TvCheckboxRow(
                label = "Show File & Subfolder Name Overlay",
                checked = settings.showFilenameOverlay,
                onToggle = { viewModel.setShowFilename(!settings.showFilenameOverlay) }
            )
            TvCheckboxRow(
                label = "Show Music Now-Playing Badge",
                checked = settings.showMusicOverlay,
                onToggle = { viewModel.setShowMusicOverlay(!settings.showMusicOverlay) }
            )
        }

        Spacer(Modifier.height(18.dp))

        SectionTitle("Startup, Screensaver & Comfort")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TvCheckboxRow(
                label = "Rescan Enabled Sources on Startup",
                subtitle = "Keep OFF for instant startup using your saved photo list",
                checked = settings.rescanOnStartup,
                onToggle = { viewModel.setRescanOnStartup(!settings.rescanOnStartup) }
            )
            TvCheckboxRow(
                label = "Auto-Start Slideshow When TV Turns On",
                subtitle = "On Android 10+, grant 'Display over other apps' permission if TV blocks boot launch",
                checked = settings.autoStartOnBoot,
                onToggle = {
                    val next = !settings.autoStartOnBoot
                    viewModel.setAutoStartOnBoot(next)
                    if (next && !Settings.canDrawOverlays(context)) {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        }
                    }
                }
            )
            TvCheckboxRow(
                label = "Night Auto-Dim (10:00 PM – 6:00 AM)",
                subtitle = "Gently dims the screen overnight so the TV isn't glaring in a dark room",
                checked = settings.nightDimEnabled,
                onToggle = { viewModel.setNightDimEnabled(!settings.nightDimEnabled) }
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            TvButton(
                text = "Set as TV Screensaver",
                icon = Icons.Default.Tv,
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_DREAM_SETTINGS))
                    }.onFailure {
                        viewModel.showToast("Open Android TV Settings -> Device Preferences -> Screen saver")
                    }
                }
            )
            if (hiddenPhotoCount > 0) {
                TvButton(
                    text = "Restore $hiddenPhotoCount Hidden Photos",
                    icon = Icons.Default.Restore,
                    onClick = { viewModel.clearHiddenPhotos() }
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        SectionTitle(
            if (sleepRemainingSec > 0) "Sleep Timer (${sleepRemainingSec / 60}m ${sleepRemainingSec % 60}s left)"
            else "Sleep Timer"
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            sleepPresets.forEach { mins ->
                TvButton(
                    text = if (mins == 0) "Off" else "$mins min",
                    selected = (mins == 0 && sleepRemainingSec == 0),
                    onClick = { viewModel.startSleepTimer(mins) }
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        SectionTitle("Optional YouTube Data API v3 Key (for native search cards)")
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TvTextField(
                value = apiKeyInput,
                onValueChange = { apiKeyInput = it },
                placeholder = "Paste AIza... key (or send via Phone QR)",
                modifier = Modifier.weight(1f)
            )
            TvButton(
                text = "Save Key",
                onClick = { viewModel.saveYouTubeApiKey(apiKeyInput) }
            )
        }

        Spacer(Modifier.height(18.dp))

        SectionTitle("GitHub Cloud Updates")
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TvTextField(
                value = repoSlugInput,
                onValueChange = { repoSlugInput = it },
                placeholder = "shujach/photocast-tv",
                modifier = Modifier.weight(1f)
            )
            TvButton(
                text = "Check Updates",
                onClick = { viewModel.checkForUpdates(repoSlugInput) }
            )
            TvButton(
                text = if (isDownloadingUpdate) "Downloading $downloadProgress%" else "Download & Install Update",
                icon = Icons.Default.CloudDownload,
                selected = true,
                onClick = {
                    if (!context.packageManager.canRequestPackageInstalls()) {
                        viewModel.showToast("Allow 'Install unknown apps' for PhotoCast TV, then press Download & Install again")
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        }
                        return@TvButton
                    }
                    viewModel.downloadAndInstallUpdate(repoSlugInput) { apkFile ->
                        runCatching {
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                apkFile
                            )
                            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "application/vnd.android.package-archive")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(installIntent)
                        }.onFailure { err ->
                            viewModel.showToast("Installer error: ${err.message}")
                        }
                    }
                }
            )
        }

        if (isDownloadingUpdate) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { (downloadProgress.coerceIn(0, 100) / 100f) },
                modifier = Modifier.fillMaxWidth(),
                color = TvColors.Primary
            )
        }

        if (!updateStatus.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TvColors.Surface, RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(updateStatus, color = TvColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                    if (releaseInfo != null) {
                        Text(
                            text = "Latest APK URL: ${releaseInfo.apkDownloadUrl}",
                            color = TvColors.TextSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                if (releaseInfo != null) {
                    Spacer(Modifier.width(12.dp))
                    QrCodeImage(content = releaseInfo.apkDownloadUrl, sizePx = 220)
                }
            }
        }

        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        color = TvColors.TextPrimary,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold
    )
    Spacer(Modifier.height(8.dp))
}
