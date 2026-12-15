package com.photocast.tv

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.photocast.tv.service.OverlayController
import com.photocast.tv.ui.AppScreen
import com.photocast.tv.ui.MainViewModel
import com.photocast.tv.ui.companion.PhoneCompanionScreen
import com.photocast.tv.ui.components.TvButton
import com.photocast.tv.ui.music.CornerYouTubePlayer
import com.photocast.tv.ui.music.MusicHubScreen
import com.photocast.tv.ui.settings.SettingsScreen
import com.photocast.tv.ui.slideshow.SlideshowScreen
import com.photocast.tv.ui.sources.SourcesScreen
import com.photocast.tv.ui.theme.PhotoCastTvTheme
import com.photocast.tv.ui.theme.TvColors

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        setContent {
            PhotoCastTvTheme {
                PhotoCastRoot(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        OverlayController.setActivityInForeground(true)
        viewModel.setActivityInForeground(true)
    }

    override fun onPause() {
        OverlayController.setActivityInForeground(false)
        viewModel.setActivityInForeground(false)
        super.onPause()
    }

    companion object {
        const val EXTRA_AUTO_SLIDESHOW = "auto_slideshow"
    }
}

@Composable
private fun PhotoCastRoot(viewModel: MainViewModel) {
    val screen by viewModel.currentScreen.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val sources by viewModel.sources.collectAsState()
    val activePhotos by viewModel.activePhotos.collectAsState()
    val currentPhoto by viewModel.currentPhoto.collectAsState()
    val slideRevision by viewModel.slideRevision.collectAsState()
    val isSlideshowPaused by viewModel.isSlideshowPaused.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val scanStatus by viewModel.scanStatus.collectAsState()
    val toastMessage by viewModel.toastMessage.collectAsState()
    val activeMusic by viewModel.activeMusic.collectAsState()
    val isMusicPlaying by viewModel.isMusicPlaying.collectAsState()
    val nowPlayingTitle by viewModel.nowPlayingTitle.collectAsState()
    val musicLinks by viewModel.musicLinks.collectAsState()
    val hiddenPhotoCount by viewModel.hiddenPhotoCount.collectAsState()
    val sleepRemainingSec by viewModel.sleepRemainingSec.collectAsState()
    val searchResults by viewModel.searchResults.collectAsState()
    val isSearching by viewModel.isSearching.collectAsState()
    val searchError by viewModel.searchError.collectAsState()
    val releaseInfo by viewModel.releaseInfo.collectAsState()
    val updateStatus by viewModel.updateStatus.collectAsState()
    val isDownloadingUpdate by viewModel.isDownloadingUpdate.collectAsState()
    val downloadProgress by viewModel.downloadProgress.collectAsState()
    val ytProfile by viewModel.ytProfile.collectAsState()
    val isLoadingProfile by viewModel.isLoadingProfile.collectAsState()
    val categoryResults by viewModel.categoryResults.collectAsState()
    val isOverlayRunning by OverlayController.isServiceRunning.collectAsState()
    val context = LocalContext.current

    BackHandler(enabled = screen != AppScreen.SLIDESHOW) {
        viewModel.navigateTo(AppScreen.SLIDESHOW)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when (screen) {
            AppScreen.SLIDESHOW -> SlideshowScreen(
                viewModel = viewModel,
                currentPhoto = currentPhoto,
                slideRevision = slideRevision,
                totalActivePhotos = activePhotos.size,
                settings = settings,
                isSlideshowPaused = isSlideshowPaused,
                activeMusic = activeMusic,
                isMusicPlaying = isMusicPlaying,
                nowPlayingTitle = nowPlayingTitle,
                sleepRemainingSec = sleepRemainingSec
            )

            AppScreen.SOURCES -> SourcesScreen(
                viewModel = viewModel,
                sources = sources,
                activePhotoCount = activePhotos.size,
                isScanning = isScanning,
                scanStatus = scanStatus,
                onBackToSlideshow = { viewModel.navigateTo(AppScreen.SLIDESHOW) }
            )

            AppScreen.MUSIC -> MusicHubScreen(
                viewModel = viewModel,
                musicLinks = musicLinks,
                activeMusic = activeMusic,
                searchResults = searchResults,
                isSearching = isSearching,
                searchError = searchError,
                ytProfile = ytProfile,
                isLoadingProfile = isLoadingProfile,
                categoryResults = categoryResults,
                onBackToSlideshow = { viewModel.navigateTo(AppScreen.SLIDESHOW) }
            )

            AppScreen.COMPANION -> PhoneCompanionScreen(
                viewModel = viewModel,
                onBackToSlideshow = { viewModel.navigateTo(AppScreen.SLIDESHOW) }
            )

            AppScreen.SETTINGS -> SettingsScreen(
                viewModel = viewModel,
                settings = settings,
                hiddenPhotoCount = hiddenPhotoCount,
                sleepRemainingSec = sleepRemainingSec,
                releaseInfo = releaseInfo,
                updateStatus = updateStatus,
                isDownloadingUpdate = isDownloadingUpdate,
                downloadProgress = downloadProgress,
                onBackToSlideshow = { viewModel.navigateTo(AppScreen.SLIDESHOW) }
            )
        }

        // Persistent corner YouTube player across all screens
        CornerYouTubePlayer(
            activeMusic = activeMusic,
            corner = settings.playerCorner,
            playerSize = settings.playerSize,
            visible = settings.playerVisible && screen == AppScreen.SLIDESHOW,
            opacityPercent = settings.playerOpacityPercent,
            nowPlayingTitle = nowPlayingTitle,
            companionPort = viewModel.getCompanionPort(),
            commands = viewModel.playerCommands,
            onPlaybackStateChanged = viewModel::onPlayerPlaybackStateChanged,
            onEmbedError = viewModel::onPlayerEmbedError
        )

        // Overlay Mode status bar when user returns to PhotoCast TV
        AnimatedVisibility(
            visible = isOverlayRunning,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 18.dp)
        ) {
            Row(
                modifier = Modifier
                    .background(TvColors.Surface.copy(alpha = 0.95f), RoundedCornerShape(14.dp))
                    .border(1.5.dp, TvColors.Accent.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "YouTube TV Overlay Active",
                    color = TvColors.TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                TvButton(
                    text = "Open YouTube TV",
                    icon = Icons.Default.Tv,
                    accent = true,
                    onClick = {
                        viewModel.pauseEmbeddedMusic()
                        OverlayController.launchYouTubeTvApp(context)
                    }
                )
                TvButton(
                    text = "Stop Overlay",
                    icon = Icons.Default.Stop,
                    danger = true,
                    onClick = {
                        OverlayController.stopOverlay(context)
                        viewModel.showToast("Overlay stopped")
                    }
                )
            }
        }

        // Floating toast feedback pill
        AnimatedVisibility(
            visible = toastMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp)
        ) {
            Text(
                text = toastMessage.orEmpty(),
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .background(TvColors.Primary.copy(alpha = 0.92f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            )
        }
    }
}
