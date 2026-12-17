package com.photocast.tv.ui.slideshow

import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import coil.imageLoader
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import com.photocast.tv.data.db.CachedPhotoEntity
import com.photocast.tv.data.db.MusicLinkEntity
import com.photocast.tv.data.db.ScaleMode
import com.photocast.tv.data.db.TransitionType
import com.photocast.tv.data.local.ImageExtensions
import com.photocast.tv.data.prefs.AppSettings
import com.photocast.tv.ui.AppScreen
import com.photocast.tv.ui.MainViewModel
import com.photocast.tv.ui.components.TvButton
import com.photocast.tv.ui.music.YouTubeOverlayDialog
import com.photocast.tv.ui.theme.TvColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private data class LoadedSlide(
    val photo: CachedPhotoEntity,
    val bitmap: ImageBitmap?
)

@Composable
fun SlideshowScreen(
    viewModel: MainViewModel,
    currentPhoto: CachedPhotoEntity?,
    slideRevision: Long,
    totalActivePhotos: Int,
    settings: AppSettings,
    isSlideshowPaused: Boolean,
    activeMusic: MusicLinkEntity?,
    isMusicPlaying: Boolean,
    nowPlayingTitle: String?,
    sleepRemainingSec: Int
) {
    var showQuickBar by remember { mutableStateOf(false) }
    var showOverlayDialog by remember { mutableStateOf(false) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val canvasFocusRequester = remember { FocusRequester() }

    // Clock tick every 15s
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    // Auto-hide quick bar after 10 seconds of inactivity
    LaunchedEffect(showQuickBar, lastInteractionMs, showOverlayDialog) {
        if (showQuickBar && !showOverlayDialog) {
            delay(10_000L)
            showQuickBar = false
        }
    }

    LaunchedEffect(showQuickBar, totalActivePhotos) {
        if (!showQuickBar && totalActivePhotos > 0) {
            runCatching { canvasFocusRequester.requestFocus() }
        }
    }

    if (totalActivePhotos == 0 || currentPhoto == null) {
        EmptyLibraryLanding(viewModel = viewModel)
        return
    }

    val context = LocalContext.current
    var visibleSlide by remember { mutableStateOf<LoadedSlide?>(null) }
    var loadErrorText by remember { mutableStateOf<String?>(null) }

    // Pre-decode currentPhoto off-screen so the previous photo stays visible until ready (zero black gap!)
    LaunchedEffect(currentPhoto.uriOrPath, slideRevision) {
        val req = ImageRequest.Builder(context)
            .data(Uri.parse(currentPhoto.uriOrPath))
            .size(1920, 1080)
            .precision(Precision.INEXACT)
            .build()
        val result = withTimeoutOrNull(12_000L) {
            context.imageLoader.execute(req)
        }
        when (result) {
            is SuccessResult -> {
                val bmp = (result.drawable as? BitmapDrawable)?.bitmap
                val w = bmp?.width ?: result.drawable.intrinsicWidth
                val h = bmp?.height ?: result.drawable.intrinsicHeight
                if (ImageExtensions.isTinyRenderedImage(w, h, settings.minPhotoSizeKb > 0)) {
                    viewModel.skipUnshownAndAdvanceNext()
                    return@LaunchedEffect
                }
                loadErrorText = null
                visibleSlide = LoadedSlide(currentPhoto, bmp?.asImageBitmap())
                viewModel.onCurrentPhotoDisplayed()
            }
            is ErrorResult -> {
                loadErrorText = "Skipping ${currentPhoto.fileName}: ${result.throwable.message ?: "decode error"}"
                delay(1000L)
                loadErrorText = null
                viewModel.skipUnshownAndAdvanceNext()
            }
            null -> {
                loadErrorText = "Slow network on ${currentPhoto.fileName} — skipping"
                delay(800L)
                loadErrorText = null
                viewModel.skipUnshownAndAdvanceNext()
            }
        }
    }

    val activeDisplayPhoto = visibleSlide?.photo ?: currentPhoto

    val isNightHour = remember(nowMs, settings.nightDimEnabled, settings.nightDimStartHour, settings.nightDimEndHour) {
        if (!settings.nightDimEnabled) false
        else {
            val hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (settings.nightDimStartHour > settings.nightDimEndHour) {
                hr >= settings.nightDimStartHour || hr < settings.nightDimEndHour
            } else {
                hr in settings.nightDimStartHour until settings.nightDimEndHour
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(canvasFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                lastInteractionMs = System.currentTimeMillis()
                when (keyEvent.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_BACK -> {
                        if (showQuickBar) {
                            showQuickBar = false
                            true
                        } else {
                            false
                        }
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        viewModel.toggleMusicPlayPause()
                        true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_NEXT -> {
                        viewModel.nextSong()
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (!showQuickBar) {
                            viewModel.goPreviousPhoto()
                            true
                        } else false
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (!showQuickBar) {
                            viewModel.advanceNextPhoto()
                            true
                        } else false
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                    AndroidKeyEvent.KEYCODE_ENTER,
                    AndroidKeyEvent.KEYCODE_DPAD_UP,
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN,
                    AndroidKeyEvent.KEYCODE_MENU -> {
                        if (!showQuickBar) {
                            showQuickBar = true
                            true
                        } else false
                    }
                    else -> false
                }
            }
    ) {
        // Photo Transition Canvas (double-buffered for zero black gap)
        val slideToShow = visibleSlide
        if (slideToShow == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(40.dp),
                    color = TvColors.Primary,
                    strokeWidth = 3.dp
                )
            }
        } else {
            AnimatedContent(
                targetState = slideToShow,
                contentKey = { it.photo.uriOrPath },
                transitionSpec = {
                    when (settings.transitionType) {
                        TransitionType.FADE, TransitionType.SLOW_ZOOM ->
                            fadeIn(tween(850)) togetherWith fadeOut(tween(850))
                        TransitionType.SLIDE ->
                            (slideInHorizontally(tween(650)) { it / 2 } + fadeIn(tween(650))) togetherWith
                                (slideOutHorizontally(tween(650)) { -it / 2 } + fadeOut(tween(650)))
                    }
                },
                label = "photoTransition",
                modifier = Modifier.fillMaxSize()
            ) { slide ->
                PhotoSlideFrame(
                    slide = slide,
                    settings = settings
                )
            }
        }

        if (loadErrorText != null) {
            Text(
                text = loadErrorText.orEmpty(),
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(TvColors.Danger.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }

        // Night Auto-Dim Scrim
        if (isNightHour) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = (settings.nightDimStrengthPercent.coerceIn(10, 80) / 100f)))
            )
        }

        // Top Clock / Status Overlays
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 28.dp, vertical = 22.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isSlideshowPaused) {
                    OverlayPill("⏸ PAUSED")
                }
                if (sleepRemainingSec > 0) {
                    OverlayPill("🌙 Sleep ${sleepRemainingSec / 60}m")
                }
                if (settings.showMusicOverlay && activeMusic != null) {
                    val icon = if (isMusicPlaying) "♪" else "⏸"
                    OverlayPill("$icon ${nowPlayingTitle ?: activeMusic.title}")
                }
            }

            if (settings.showClockOverlay) {
                val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
                val dateFmt = remember { SimpleDateFormat("EEE, MMM d", Locale.getDefault()) }
                val date = Date(nowMs)
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.42f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = timeFmt.format(date),
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = dateFmt.format(date),
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 14.sp
                    )
                }
            }
        }

        // Bottom-left File/Folder Name Overlay
        if (settings.showFilenameOverlay && !showQuickBar) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(28.dp)
                    .background(Color.Black.copy(alpha = 0.48f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "${activeDisplayPhoto.folderDisplayName} / ${activeDisplayPhoto.fileName}",
                    color = Color.White.copy(alpha = 0.9f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // Quick Control Bar (press OK / Center / Down / Menu)
        AnimatedVisibility(
            visible = showQuickBar,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            QuickControlBar(
                viewModel = viewModel,
                currentPhoto = activeDisplayPhoto,
                settings = settings,
                isSlideshowPaused = isSlideshowPaused,
                isMusicPlaying = isMusicPlaying,
                onInteract = { lastInteractionMs = System.currentTimeMillis() },
                onClose = { showQuickBar = false },
                onOpenOverlayDialog = {
                    showQuickBar = false
                    showOverlayDialog = true
                }
            )
        }

        if (showOverlayDialog) {
            YouTubeOverlayDialog(
                companionUrl = viewModel.getCompanionUrl(),
                activePhotoCount = totalActivePhotos,
                onPauseEmbeddedMusic = viewModel::pauseEmbeddedMusic,
                onShowToast = viewModel::showToast,
                onDismiss = { showOverlayDialog = false }
            )
        }
    }
}

@Composable
private fun PhotoSlideFrame(
    slide: LoadedSlide,
    settings: AppSettings
) {
    val scaleAnim = if (settings.transitionType == TransitionType.SLOW_ZOOM) {
        val infinite = rememberInfiniteTransition(label = "kenBurns")
        infinite.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.11f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = (settings.slideDurationSeconds.coerceAtLeast(5) * 1000),
                    easing = LinearEasing
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "zoomScale"
        ).value
    } else {
        1.0f
    }

    val context = LocalContext.current
    val painter = if (slide.bitmap != null) {
        remember(slide.photo.uriOrPath) { BitmapPainter(slide.bitmap) }
    } else {
        rememberAsyncImagePainter(model = Uri.parse(slide.photo.uriOrPath), imageLoader = context.imageLoader)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Ambient Backdrop when in Fit mode
        if (settings.scaleMode == ScaleMode.FIT && settings.ambientBlurredBackdrop) {
            Image(
                painter = painter,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.24f)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
            )
        }

        Image(
            painter = painter,
            contentDescription = slide.photo.fileName,
            contentScale = if (settings.scaleMode == ScaleMode.FILL) ContentScale.Crop else ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scaleAnim
                    scaleY = scaleAnim
                }
        )
    }
}

@Composable
private fun QuickControlBar(
    viewModel: MainViewModel,
    currentPhoto: CachedPhotoEntity,
    settings: AppSettings,
    isSlideshowPaused: Boolean,
    isMusicPlaying: Boolean,
    onInteract: () -> Unit,
    onClose: () -> Unit,
    onOpenOverlayDialog: () -> Unit
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color(0xEC0B0E14), Color(0xFA0B0E14))
                )
            )
            .padding(horizontal = 24.dp, vertical = 20.dp)
    ) {
        Text(
            text = "${currentPhoto.folderDisplayName}  •  ${currentPhoto.fileName}",
            color = TvColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall
        )
        Spacer(Modifier.height(10.dp))

        // Row 1: Playback & Display controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvButton(
                text = "Prev",
                icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                onClick = { onInteract(); viewModel.goPreviousPhoto() },
                modifier = Modifier.focusRequester(firstFocus)
            )
            TvButton(
                text = if (isSlideshowPaused) "Resume" else "Pause",
                icon = if (isSlideshowPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                selected = !isSlideshowPaused,
                onClick = { onInteract(); viewModel.toggleSlideshowPause() }
            )
            TvButton(
                text = "Next",
                icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                onClick = { onInteract(); viewModel.advanceNextPhoto() }
            )
            TvButton(
                text = settings.playMode.label,
                icon = Icons.Default.Shuffle,
                onClick = { onInteract(); viewModel.cyclePlayMode() }
            )
            TvButton(
                text = settings.scaleMode.label,
                icon = Icons.Default.AspectRatio,
                onClick = { onInteract(); viewModel.toggleScaleMode() }
            )
            TvButton(
                text = "Hide Photo",
                icon = Icons.Default.VisibilityOff,
                danger = true,
                onClick = { onInteract(); viewModel.hideCurrentPhoto() }
            )
        }

        Spacer(Modifier.height(10.dp))

        // Row 2: Music & App Navigation (Music Hub placed right next to Play/Pause Music)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvButton(
                text = if (isMusicPlaying) "Pause Music" else "Play Music",
                icon = Icons.Default.MusicNote,
                onClick = { onInteract(); viewModel.toggleMusicPlayPause() }
            )
            TvButton(
                text = "Music Hub",
                icon = Icons.Default.MusicNote,
                accent = true,
                onClick = { onClose(); viewModel.navigateTo(AppScreen.MUSIC) }
            )
            TvButton(
                text = "YT TV Overlay",
                icon = Icons.Default.Layers,
                onClick = { onOpenOverlayDialog() }
            )
            TvButton(
                text = "Next Song",
                icon = Icons.Default.SkipNext,
                onClick = { onInteract(); viewModel.nextSong() }
            )
            TvButton(
                text = "Corner",
                icon = Icons.Default.PictureInPictureAlt,
                onClick = { onInteract(); viewModel.movePlayerCorner() }
            )
            TvButton(
                text = "Size: ${settings.playerSize.label}",
                onClick = { onInteract(); viewModel.cyclePlayerSize() }
            )
            TvButton(
                text = "Sources",
                icon = Icons.Default.FolderOpen,
                onClick = { onClose(); viewModel.navigateTo(AppScreen.SOURCES) }
            )
            TvButton(
                text = "Phone QR",
                icon = Icons.Default.QrCode2,
                onClick = { onClose(); viewModel.navigateTo(AppScreen.COMPANION) }
            )
            TvButton(
                text = "Settings",
                icon = Icons.Default.Settings,
                onClick = { onClose(); viewModel.navigateTo(AppScreen.SETTINGS) }
            )
        }
    }
}

@Composable
private fun EmptyLibraryLanding(viewModel: MainViewModel) {
    val startFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { startFocus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFF1A2642), TvColors.Background)
                )
            )
            .padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Default.PhotoLibrary,
            contentDescription = null,
            tint = TvColors.Primary,
            modifier = Modifier.size(72.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Welcome to PhotoCast TV",
            style = MaterialTheme.typography.headlineLarge,
            color = TvColors.TextPrimary,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Slideshow photos from USB drives, local folders, or your Windows PC over Wi-Fi while playing YouTube music in the background.",
            style = MaterialTheme.typography.bodyLarge,
            color = TvColors.TextSecondary
        )
        Spacer(Modifier.height(28.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TvButton(
                text = "Add Photo Folders",
                icon = Icons.Default.FolderOpen,
                selected = true,
                onClick = { viewModel.navigateTo(AppScreen.SOURCES) },
                modifier = Modifier.focusRequester(startFocus)
            )
            TvButton(
                text = "Choose YouTube Music",
                icon = Icons.Default.MusicNote,
                accent = true,
                onClick = { viewModel.navigateTo(AppScreen.MUSIC) }
            )
            TvButton(
                text = "Phone QR Remote",
                icon = Icons.Default.QrCode2,
                onClick = { viewModel.navigateTo(AppScreen.COMPANION) }
            )
            TvButton(
                text = "Settings",
                icon = Icons.Default.Settings,
                onClick = { viewModel.navigateTo(AppScreen.SETTINGS) }
            )
        }
    }
}

@Composable
private fun OverlayPill(text: String) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .background(Color.Black.copy(alpha = 0.50f), RoundedCornerShape(999.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}
