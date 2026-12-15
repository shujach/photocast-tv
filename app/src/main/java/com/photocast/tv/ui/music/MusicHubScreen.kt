package com.photocast.tv.ui.music

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.view.KeyEvent as AndroidKeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.photocast.tv.data.db.MusicLinkEntity
import com.photocast.tv.data.music.YouTubeProfileData
import com.photocast.tv.data.music.YouTubeSearchResult
import com.photocast.tv.data.music.YouTubeUrlParser
import com.photocast.tv.ui.AppScreen
import com.photocast.tv.ui.MainViewModel
import com.photocast.tv.ui.components.TvButton
import com.photocast.tv.ui.components.TvFocusableCard
import com.photocast.tv.ui.components.TvTextField
import com.photocast.tv.ui.theme.TvColors
import java.net.URLEncoder
import kotlin.math.roundToInt

@Composable
fun MusicHubScreen(
    viewModel: MainViewModel,
    musicLinks: List<MusicLinkEntity>,
    activeMusic: MusicLinkEntity?,
    searchResults: List<YouTubeSearchResult>,
    isSearching: Boolean,
    searchError: String?,
    ytProfile: YouTubeProfileData,
    isLoadingProfile: Boolean,
    onBackToSlideshow: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var pasteUrl by remember { mutableStateOf("") }
    var showPasteBox by remember { mutableStateOf(false) }
    var showWebYouTubePicker by remember { mutableStateOf(false) }
    var webInitialUrl by remember { mutableStateOf("https://m.youtube.com/feed/library") }

    val hasApiKey = remember(Unit) { viewModel.getYouTubeApiKey().isNotBlank() }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                query = spoken
                if (hasApiKey) {
                    viewModel.searchYouTubeWithApi(spoken)
                } else {
                    val enc = URLEncoder.encode(spoken, "UTF-8")
                    webInitialUrl = "https://m.youtube.com/results?search_query=$enc"
                    showWebYouTubePicker = true
                }
            }
        }
    }

    if (showWebYouTubePicker) {
        YouTubeRemoteWebPicker(
            initialUrl = webInitialUrl,
            onPickUrl = { url, title ->
                viewModel.addAndPlayYouTubeUrl(url, title, playNow = true)
                viewModel.refreshYouTubeProfile()
                showWebYouTubePicker = false
                onBackToSlideshow()
            },
            onClose = {
                viewModel.refreshYouTubeProfile()
                showWebYouTubePicker = false
            }
        )
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .padding(horizontal = 24.dp),
        contentPadding = PaddingValues(vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        item {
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
                            text = "Background Music Hub",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TvColors.TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = activeMusic?.let { "Playing: ${it.title}" }
                                ?: "Choose YouTube music to play during your slideshow",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (activeMusic != null) TvColors.Success else TvColors.TextSecondary
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (activeMusic != null) {
                        TvButton(
                            text = "Stop Music",
                            icon = Icons.Default.Stop,
                            danger = true,
                            onClick = { viewModel.stopMusic() }
                        )
                    }
                    TvButton(
                        text = "Send from Phone (QR)",
                        icon = Icons.Default.QrCode2,
                        accent = true,
                        onClick = { viewModel.navigateTo(AppScreen.COMPANION) }
                    )
                }
            }
        }

        // Signed-In YouTube Profile Card
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TvColors.Surface, RoundedCornerShape(14.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    if (ytProfile.avatarUrl.isNotBlank()) {
                        AsyncImage(
                            model = ytProfile.avatarUrl,
                            contentDescription = ytProfile.accountName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.AccountCircle,
                            contentDescription = null,
                            tint = if (ytProfile.isSignedIn) TvColors.Success else TvColors.TextSecondary,
                            modifier = Modifier.size(44.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = if (ytProfile.isSignedIn) {
                                ytProfile.accountName.ifBlank { "Signed-in YouTube Account" }
                            } else {
                                "YouTube Account Not Signed In"
                            },
                            color = TvColors.TextPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = when {
                                isLoadingProfile -> "Syncing your YouTube profile & playlists..."
                                ytProfile.isSignedIn && ytProfile.libraryItems.isNotEmpty() ->
                                    "Signed in • ${ytProfile.libraryItems.size} playlists & mixes loaded below"
                                ytProfile.isSignedIn ->
                                    "Signed in • Open My Library or Refresh to sync playlists"
                                else -> "Sign in once to browse & pick directly from your YouTube playlists"
                            },
                            color = if (ytProfile.isSignedIn) TvColors.Success else TvColors.TextSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton(
                        text = "Refresh",
                        icon = Icons.Default.Refresh,
                        onClick = { viewModel.refreshYouTubeProfile() }
                    )
                    TvButton(
                        text = "My Library",
                        icon = Icons.Default.VideoLibrary,
                        selected = ytProfile.isSignedIn,
                        onClick = {
                            webInitialUrl = "https://m.youtube.com/feed/library"
                            showWebYouTubePicker = true
                        }
                    )
                    TvButton(
                        text = if (ytProfile.isSignedIn) "Switch Account" else "Sign In",
                        icon = Icons.Default.AccountCircle,
                        accent = !ytProfile.isSignedIn,
                        onClick = {
                            webInitialUrl =
                                "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2Ffeed%2Flibrary"
                            showWebYouTubePicker = true
                        }
                    )
                }
            }
        }

        // Search & Remote Picker Bar
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TvTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "Search YouTube music or playlists...",
                        modifier = Modifier.weight(1f)
                    )
                    TvButton(
                        text = "Search",
                        icon = Icons.Default.Search,
                        selected = true,
                        onClick = {
                            if (hasApiKey && query.isNotBlank()) {
                                viewModel.searchYouTubeWithApi(query)
                            } else {
                                val enc = URLEncoder.encode(query.ifBlank { "relaxing instrumental music" }, "UTF-8")
                                webInitialUrl = "https://m.youtube.com/results?search_query=$enc"
                                showWebYouTubePicker = true
                            }
                        }
                    )
                    TvButton(
                        text = "Voice",
                        icon = Icons.Default.Mic,
                        onClick = {
                            runCatching {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a song, artist, or playlist")
                                }
                                voiceLauncher.launch(intent)
                            }.onFailure {
                                viewModel.showToast("Voice search not available on this device")
                            }
                        }
                    )
                    TvButton(
                        text = "YouTube Home",
                        icon = Icons.Default.Home,
                        onClick = {
                            webInitialUrl = "https://m.youtube.com"
                            showWebYouTubePicker = true
                        }
                    )
                    TvButton(
                        text = "YT Music",
                        icon = Icons.Default.Tv,
                        onClick = {
                            webInitialUrl = "https://music.youtube.com"
                            showWebYouTubePicker = true
                        }
                    )
                    TvButton(
                        text = "Paste URL",
                        icon = Icons.Default.AddLink,
                        onClick = { showPasteBox = !showPasteBox }
                    )
                }

                if (showPasteBox) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TvColors.Surface, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TvTextField(
                            value = pasteUrl,
                            onValueChange = { pasteUrl = it },
                            placeholder = "https://www.youtube.com/watch?v=... or playlist?list=...",
                            modifier = Modifier.weight(1f)
                        )
                        TvButton(
                            text = "Play & Save",
                            icon = Icons.Default.PlayArrow,
                            selected = true,
                            onClick = {
                                viewModel.addAndPlayYouTubeUrl(pasteUrl, playNow = true)
                                pasteUrl = ""
                                showPasteBox = false
                            }
                        )
                    }
                }
            }
        }

        // Fast Native Cards from Signed-In YouTube Profile
        if (ytProfile.libraryItems.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "From Your YouTube Profile (Instant Play)",
                        style = MaterialTheme.typography.titleMedium,
                        color = TvColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(end = 16.dp)
                    ) {
                        items(ytProfile.libraryItems, key = { it.url }) { item ->
                            TvFocusableCard(
                                onClick = {
                                    viewModel.addAndPlayYouTubeUrl(item.url, item.title, playNow = true)
                                    onBackToSlideshow()
                                },
                                modifier = Modifier.width(210.dp)
                            ) { _ ->
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(102.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.Black),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (item.thumbnailUrl.isNotBlank()) {
                                            AsyncImage(
                                                model = item.thumbnailUrl,
                                                contentDescription = item.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                                                contentDescription = null,
                                                tint = TvColors.Primary,
                                                modifier = Modifier.size(34.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = item.title,
                                        color = TvColors.TextPrimary,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (item.isPlaylist) "Playlist • ${item.channelTitle}" else item.channelTitle,
                                        color = TvColors.TextSecondary,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (isSearching) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Searching YouTube...", color = TvColors.TextSecondary)
                }
            }
        }

        if (!searchError.isNullOrBlank()) {
            item {
                Text(searchError, color = TvColors.Danger, style = MaterialTheme.typography.bodySmall)
            }
        }

        if (searchResults.isNotEmpty()) {
            item {
                Text(
                    text = "Search Results",
                    style = MaterialTheme.typography.titleMedium,
                    color = TvColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            items(searchResults.chunked(4)) { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    rowItems.forEach { item ->
                        TvFocusableCard(
                            onClick = {
                                viewModel.addAndPlayYouTubeUrl(item.url, item.title, playNow = true)
                                onBackToSlideshow()
                            },
                            modifier = Modifier.weight(1f)
                        ) { _ ->
                            Column(modifier = Modifier.padding(10.dp)) {
                                AsyncImage(
                                    model = item.thumbnailUrl,
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(90.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.Black)
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = item.title,
                                    color = TvColors.TextPrimary,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (item.isPlaylist) "Playlist • ${item.channelTitle}" else item.channelTitle,
                                    color = TvColors.TextSecondary,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    repeat(4 - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        item {
            Text(
                text = "Saved Links & Starter Moods",
                style = MaterialTheme.typography.titleMedium,
                color = TvColors.TextPrimary,
                fontWeight = FontWeight.SemiBold
            )
        }

        items(musicLinks.chunked(3)) { rowLinks ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                rowLinks.forEach { link ->
                    val isCurrent = activeMusic?.id == link.id
                    TvFocusableCard(
                        onClick = {
                            viewModel.playMusicLink(link)
                            onBackToSlideshow()
                        },
                        containerColor = if (isCurrent) TvColors.Primary.copy(alpha = 0.22f) else TvColors.Surface,
                        modifier = Modifier.weight(1f)
                    ) { _ ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(96.dp, 64.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black),
                                contentAlignment = Alignment.Center
                            ) {
                                if (link.thumbnailUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = link.thumbnailUrl,
                                        contentDescription = link.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (link.isPlaylist) Icons.AutoMirrored.Filled.PlaylistPlay else Icons.Default.MusicNote,
                                        contentDescription = null,
                                        tint = TvColors.Primary,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = link.title,
                                    color = TvColors.TextPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = buildString {
                                        append(link.category)
                                        if (link.isPlaylist) append(" • Playlist")
                                        if (isCurrent) append(" • PLAYING")
                                    },
                                    color = if (isCurrent) TvColors.Success else TvColors.TextSecondary,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (!link.isStarter) {
                                TvButton(
                                    text = "",
                                    icon = Icons.Default.Delete,
                                    danger = true,
                                    onClick = { viewModel.deleteMusicLink(link) }
                                )
                            }
                        }
                    }
                }
                repeat(3 - rowLinks.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeRemoteWebPicker(
    initialUrl: String,
    onPickUrl: (String, String) -> Unit,
    onClose: () -> Unit
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var currentTitle by remember { mutableStateOf("YouTube") }
    val parsed = remember(currentUrl) { YouTubeUrlParser.parse(currentUrl) }

    // Remote Cursor Mode lets TV remote D-pad move a visible pointer & click any thumbnail/button
    var cursorMode by remember { mutableStateOf(!initialUrl.contains("accounts.google.com")) }
    var webWidthPx by remember { mutableIntStateOf(1280) }
    var webHeightPx by remember { mutableIntStateOf(640) }
    var cursorX by remember { mutableFloatStateOf(420f) }
    var cursorY by remember { mutableFloatStateOf(260f) }
    val cursorFocus = remember { FocusRequester() }

    LaunchedEffect(cursorMode) {
        if (cursorMode) {
            runCatching { cursorFocus.requestFocus() }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            webView?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
            webView = null
        }
    }

    fun dispatchTapAtCursor(wv: WebView, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(now, now + 45, MotionEvent.ACTION_UP, x, y, 0)
        wv.dispatchTouchEvent(down)
        wv.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(TvColors.Surface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TvButton(text = "Close", icon = Icons.Default.Close, onClick = onClose)
                TvButton(
                    text = "Back",
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    onClick = { if (webView?.canGoBack() == true) webView?.goBack() }
                )
                TvButton(
                    text = "Library",
                    icon = Icons.Default.VideoLibrary,
                    onClick = {
                        cursorMode = true
                        webView?.loadUrl("https://m.youtube.com/feed/library")
                    }
                )
                TvButton(
                    text = "Home",
                    icon = Icons.Default.Home,
                    onClick = {
                        cursorMode = true
                        webView?.loadUrl("https://m.youtube.com")
                    }
                )
                TvButton(
                    text = "Sign In",
                    icon = Icons.Default.AccountCircle,
                    onClick = {
                        cursorMode = false
                        webView?.loadUrl("https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2Ffeed%2Flibrary")
                    }
                )
                TvButton(
                    text = if (cursorMode) "Pointer: ON" else "Pointer: OFF",
                    icon = Icons.Default.Mouse,
                    selected = cursorMode,
                    onClick = { cursorMode = !cursorMode }
                )
            }

            TvButton(
                text = if (parsed != null) "▶ Play in Background" else "Open Video/Playlist",
                icon = Icons.Default.PlayArrow,
                selected = parsed != null,
                onClick = {
                    if (parsed != null) {
                        webView?.evaluateJavascript(
                            "document.querySelectorAll('video').forEach(function(v){v.pause();});",
                            null
                        )
                        runCatching { CookieManager.getInstance().flush() }
                        val cleanTitle = currentTitle.removeSuffix(" - YouTube").trim()
                        onPickUrl(currentUrl, cleanTitle)
                    }
                }
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onSizeChanged { size ->
                    if (size.width > 0) webWidthPx = size.width
                    if (size.height > 0) webHeightPx = size.height
                }
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        isFocusable = true
                        isFocusableInTouchMode = true

                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            loadsImagesAutomatically = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            cacheMode = WebSettings.LOAD_DEFAULT
                            userAgentString =
                                "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                if (!title.isNullOrBlank()) currentTitle = title
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val u = request?.url?.toString() ?: return false
                                val scheme = request.url?.scheme?.lowercase() ?: ""
                                if (scheme != "http" && scheme != "https") {
                                    return true
                                }
                                currentUrl = u
                                if (u.contains("accounts.google.com")) {
                                    cursorMode = false
                                }
                                return false
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank()) currentUrl = url
                                view?.title?.let { if (it.isNotBlank()) currentTitle = it }
                                // Inject bright focus outline so D-pad selection is always visible even with Pointer OFF
                                view?.evaluateJavascript(
                                    """
                                    (function(){
                                      if (!document.getElementById('pc-focus-css')) {
                                        var s = document.createElement('style');
                                        s.id = 'pc-focus-css';
                                        s.textContent = '*:focus { outline: 3px solid #60A5FA !important; outline-offset: 2px !important; box-shadow: 0 0 12px #3B82F6 !important; border-radius: 6px !important; }';
                                        document.head.appendChild(s);
                                      }
                                    })();
                                    """.trimIndent(),
                                    null
                                )
                                runCatching { CookieManager.getInstance().flush() }
                            }

                            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                if (!url.isNullOrBlank()) currentUrl = url
                                view?.title?.let { if (it.isNotBlank()) currentTitle = it }
                            }
                        }
                        loadUrl(initialUrl)
                        webView = this
                    }
                }
            )

            // Virtual D-pad Pointer overlay for effortless thumbnail/playlist clicking on YouTube
            if (cursorMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(cursorFocus)
                        .focusable()
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            val step = 48f
                            when (keyEvent.nativeKeyEvent.keyCode) {
                                AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                                    cursorX = (cursorX - step).coerceAtLeast(12f)
                                    true
                                }
                                AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                    cursorX = (cursorX + step).coerceAtMost((webWidthPx - 12).toFloat().coerceAtLeast(12f))
                                    true
                                }
                                AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                                    if (cursorY <= 72f) {
                                        if ((webView?.scrollY ?: 0) > 0) {
                                            webView?.scrollBy(0, -180)
                                            true
                                        } else {
                                            false // At very top of page: move focus up to top toolbar
                                        }
                                    } else {
                                        cursorY = (cursorY - step).coerceAtLeast(12f)
                                        true
                                    }
                                }
                                AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                                    val maxY = (webHeightPx - 12).toFloat().coerceAtLeast(12f)
                                    if (cursorY >= maxY - 60f) {
                                        webView?.scrollBy(0, 180)
                                    } else {
                                        cursorY = (cursorY + step).coerceAtMost(maxY)
                                    }
                                    true
                                }
                                AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                                AndroidKeyEvent.KEYCODE_ENTER -> {
                                    webView?.let { dispatchTapAtCursor(it, cursorX, cursorY) }
                                    true
                                }
                                else -> false
                            }
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((cursorX - 14f).roundToInt(), (cursorY - 14f).roundToInt()) }
                            .size(28.dp)
                            .background(TvColors.Primary.copy(alpha = 0.45f), CircleShape)
                            .border(3.dp, Color.White, CircleShape)
                    )
                }
            }
        }
    }
}
