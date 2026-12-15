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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Layers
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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.unit.sp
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
import kotlin.math.roundToInt

private data class MusicCategoryTab(
    val key: String,
    val label: String,
    val query: String? = null
)

private val MUSIC_TABS = listOf(
    MusicCategoryTab("saved", "Saved & Starter"),
    MusicCategoryTab("profile", "My YouTube"),
    MusicCategoryTab("lofi", "Chill & Lofi", "lofi hip hop chill beats music"),
    MusicCategoryTab("jazz", "Jazz & Cafe", "smooth jazz coffee shop relaxing music"),
    MusicCategoryTab("classical", "Classical Piano", "peaceful classical piano music"),
    MusicCategoryTab("ambient", "Ambient & Nature", "ambient relaxing sleep calm music"),
    MusicCategoryTab("hits", "Acoustic & Hits", "acoustic guitar instrumental relaxing music")
)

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
    categoryResults: Map<String, List<YouTubeSearchResult>>,
    onBackToSlideshow: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var pasteUrl by remember { mutableStateOf("") }
    var showPasteBox by remember { mutableStateOf(false) }
    var editSavedMode by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(if (ytProfile.isSignedIn) "profile" else "saved") }

    var showWebYouTubePicker by remember { mutableStateOf(false) }
    var webInitialUrl by remember { mutableStateOf("https://m.youtube.com/feed/library") }
    var showOverlayDialog by remember { mutableStateOf(false) }
    val activePhotos by viewModel.activePhotos.collectAsState()

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                query = spoken
                selectedTab = "search"
                viewModel.searchYouTubeWithApi(spoken)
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

    if (showOverlayDialog) {
        YouTubeOverlayDialog(
            companionUrl = viewModel.getCompanionUrl(),
            activePhotoCount = activePhotos.size,
            onPauseEmbeddedMusic = viewModel::pauseEmbeddedMusic,
            onShowToast = viewModel::showToast,
            onDismiss = { showOverlayDialog = false }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .padding(horizontal = 24.dp),
        contentPadding = PaddingValues(vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Clean Top Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    TvButton(
                        text = "Slideshow",
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        onClick = onBackToSlideshow
                    )
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "Music Hub",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TvColors.TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = activeMusic?.let { "Now Playing: ${it.title}" }
                                ?: "Click any card to play immediately in your slideshow",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (activeMusic != null) TvColors.Success else TvColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (activeMusic != null) {
                        TvButton(
                            text = "Stop",
                            icon = Icons.Default.Stop,
                            danger = true,
                            onClick = { viewModel.stopMusic() }
                        )
                    }
                    TvButton(
                        text = if (ytProfile.isSignedIn) {
                            ytProfile.accountName.ifBlank { "YouTube Signed In" }
                        } else {
                            "Sign In YT"
                        },
                        icon = Icons.Default.AccountCircle,
                        selected = ytProfile.isSignedIn,
                        onClick = {
                            webInitialUrl = if (ytProfile.isSignedIn) {
                                "https://m.youtube.com/feed/library"
                            } else {
                                "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2Ffeed%2Flibrary"
                            }
                            showWebYouTubePicker = true
                        }
                    )
                    TvButton(
                        text = "YT TV Overlay",
                        icon = Icons.Default.Layers,
                        accent = true,
                        onClick = { showOverlayDialog = true }
                    )
                    TvButton(
                        text = "Browse YT",
                        icon = Icons.Default.Tv,
                        onClick = {
                            webInitialUrl = "https://m.youtube.com"
                            showWebYouTubePicker = true
                        }
                    )
                    TvButton(
                        text = "Phone QR",
                        icon = Icons.Default.QrCode2,
                        onClick = { viewModel.navigateTo(AppScreen.COMPANION) }
                    )
                }
            }
        }

        // 2. Search + Voice + Paste Row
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
                        placeholder = "Search YouTube songs, artists, or playlists...",
                        modifier = Modifier.weight(1f)
                    )
                    TvButton(
                        text = "Search",
                        icon = Icons.Default.Search,
                        selected = true,
                        onClick = {
                            val q = query.ifBlank { "relaxing instrumental music" }
                            selectedTab = "search"
                            viewModel.searchYouTubeWithApi(q)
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
                        text = "Paste Link",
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
                                onBackToSlideshow()
                            }
                        )
                    }
                }
            }
        }

        // 3. Category / Mood Tabs
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (searchResults.isNotEmpty() || selectedTab == "search") {
                    TvButton(
                        text = "Search Results (${searchResults.size})",
                        icon = Icons.Default.Search,
                        selected = selectedTab == "search",
                        onClick = { selectedTab = "search" }
                    )
                }
                MUSIC_TABS.forEach { tab ->
                    val label = if (tab.key == "profile" && ytProfile.isSignedIn && ytProfile.libraryItems.isNotEmpty()) {
                        "${tab.label} (${ytProfile.libraryItems.size})"
                    } else {
                        tab.label
                    }
                    TvButton(
                        text = label,
                        selected = selectedTab == tab.key,
                        onClick = {
                            selectedTab = tab.key
                            if (tab.query != null) {
                                viewModel.loadMusicCategory(tab.key, tab.query)
                            } else if (tab.key == "profile") {
                                viewModel.refreshYouTubeProfile()
                            }
                        }
                    )
                }
                if (selectedTab == "saved") {
                    TvButton(
                        text = if (editSavedMode) "Done" else "Edit Saved",
                        icon = Icons.Default.Edit,
                        selected = editSavedMode,
                        onClick = { editSavedMode = !editSavedMode }
                    )
                }
            }
        }

        if (isSearching || (selectedTab == "profile" && isLoadingProfile)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = if (selectedTab == "profile") "Loading your YouTube playlists..." else "Loading YouTube music...",
                        color = TvColors.TextSecondary
                    )
                }
            }
        }

        if (!searchError.isNullOrBlank() && selectedTab != "saved") {
            item {
                Text(searchError, color = TvColors.Danger, style = MaterialTheme.typography.bodySmall)
            }
        }

        // 4. Clean 4-Column 16:9 Card Grid (ONLY cards are focusable!)
        when (selectedTab) {
            "saved" -> {
                items(musicLinks.chunked(4)) { rowLinks ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        rowLinks.forEach { link ->
                            val isCurrent = activeMusic?.id == link.id
                            TvMusicPosterCard(
                                title = link.title,
                                subtitle = if (isCurrent) "NOW PLAYING" else link.category,
                                thumbnailUrl = link.thumbnailUrl,
                                isPlaylist = link.isPlaylist,
                                isHighlighted = isCurrent,
                                showDeleteBadge = editSavedMode && !link.isStarter,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (editSavedMode && !link.isStarter) {
                                        viewModel.deleteMusicLink(link)
                                    } else {
                                        viewModel.playMusicLink(link)
                                        onBackToSlideshow()
                                    }
                                }
                            )
                        }
                        repeat(4 - rowLinks.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            "profile" -> {
                if (!ytProfile.isSignedIn && ytProfile.libraryItems.isEmpty() && !isLoadingProfile) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(TvColors.Surface, RoundedCornerShape(16.dp))
                                .padding(24.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Sign in once to see your YouTube playlists here",
                                    color = TvColors.TextPrimary,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Or switch to Chill & Lofi, Jazz, Classical, or Search above for instant zero-login music.",
                                    color = TvColors.TextSecondary,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Spacer(Modifier.width(16.dp))
                            TvButton(
                                text = "Sign In to YouTube",
                                icon = Icons.Default.AccountCircle,
                                selected = true,
                                onClick = {
                                    webInitialUrl =
                                        "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2Ffeed%2Flibrary"
                                    showWebYouTubePicker = true
                                }
                            )
                        }
                    }
                } else if (ytProfile.libraryItems.isEmpty() && !isLoadingProfile) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(TvColors.Surface, RoundedCornerShape(16.dp))
                                .padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Signed in as ${ytProfile.accountName}. Click Refresh or Browse My Library.",
                                color = TvColors.TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvButton(
                                    text = "Refresh",
                                    icon = Icons.Default.Refresh,
                                    onClick = { viewModel.refreshYouTubeProfile() }
                                )
                                TvButton(
                                    text = "Open Library",
                                    icon = Icons.Default.VideoLibrary,
                                    selected = true,
                                    onClick = {
                                        webInitialUrl = "https://m.youtube.com/feed/library"
                                        showWebYouTubePicker = true
                                    }
                                )
                            }
                        }
                    }
                } else {
                    items(ytProfile.libraryItems.chunked(4)) { rowItems ->
                        SearchResultCardRow(
                            rowItems = rowItems,
                            onSelect = { item ->
                                viewModel.addAndPlayYouTubeUrl(item.url, item.title, playNow = true)
                                onBackToSlideshow()
                            }
                        )
                    }
                }
            }

            "search" -> {
                items(searchResults.chunked(4)) { rowItems ->
                    SearchResultCardRow(
                        rowItems = rowItems,
                        onSelect = { item ->
                            viewModel.addAndPlayYouTubeUrl(item.url, item.title, playNow = true)
                            onBackToSlideshow()
                        }
                    )
                }
            }

            else -> {
                val itemsForTab = categoryResults[selectedTab].orEmpty()
                items(itemsForTab.chunked(4)) { rowItems ->
                    SearchResultCardRow(
                        rowItems = rowItems,
                        onSelect = { item ->
                            viewModel.addAndPlayYouTubeUrl(item.url, item.title, playNow = true)
                            onBackToSlideshow()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchResultCardRow(
    rowItems: List<YouTubeSearchResult>,
    onSelect: (YouTubeSearchResult) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        rowItems.forEach { item ->
            TvMusicPosterCard(
                title = item.title,
                subtitle = item.channelTitle,
                thumbnailUrl = item.thumbnailUrl,
                isPlaylist = item.isPlaylist,
                isHighlighted = false,
                showDeleteBadge = false,
                modifier = Modifier.weight(1f),
                onClick = { onSelect(item) }
            )
        }
        repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun TvMusicPosterCard(
    title: String,
    subtitle: String,
    thumbnailUrl: String,
    isPlaylist: Boolean,
    isHighlighted: Boolean,
    showDeleteBadge: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    TvFocusableCard(
        onClick = onClick,
        modifier = modifier,
        containerColor = if (isHighlighted) TvColors.Primary.copy(alpha = 0.25f) else TvColors.Surface
    ) { isFocused ->
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = thumbnailUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (isPlaylist) Icons.AutoMirrored.Filled.PlaylistPlay else Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = TvColors.Primary,
                        modifier = Modifier.size(36.dp)
                    )
                }

                // Clean play / playlist / delete badge
                if (showDeleteBadge) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .background(TvColors.Danger.copy(alpha = 0.92f), CircleShape)
                            .padding(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Remove",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else if (isFocused) {
                    Box(
                        modifier = Modifier
                            .background(TvColors.Primary.copy(alpha = 0.88f), CircleShape)
                            .padding(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Play",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                if (isPlaylist) {
                    Text(
                        text = "PLAYLIST",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                color = TvColors.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (showDeleteBadge) "Click to remove" else subtitle,
                color = when {
                    showDeleteBadge -> TvColors.Danger
                    isHighlighted -> TvColors.Success
                    else -> TvColors.TextSecondary
                },
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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

    // Auto-send video to the small slideshow player the instant you click any video!
    var autoSendOnClick by remember { mutableStateOf(true) }
    var cursorMode by remember { mutableStateOf(!initialUrl.contains("accounts.google.com")) }
    var webWidthPx by remember { mutableIntStateOf(1280) }
    var webHeightPx by remember { mutableIntStateOf(640) }
    var cursorX by remember { mutableFloatStateOf(420f) }
    var cursorY by remember { mutableFloatStateOf(260f) }
    val cursorFocus = remember { FocusRequester() }
    var alreadyPicked by remember { mutableStateOf(false) }

    fun handleDetectedWatchOrPlaylist(url: String, title: String) {
        if (alreadyPicked || !autoSendOnClick) return
        if (url == initialUrl || url.contains("accounts.google.com")) return
        val p = YouTubeUrlParser.parse(url) ?: return
        // Auto-send videos immediately; let user either open a playlist or pick it
        if (p.videoId != null) {
            alreadyPicked = true
            webView?.evaluateJavascript("document.querySelectorAll('video').forEach(function(v){v.pause();});", null)
            runCatching { CookieManager.getInstance().flush() }
            val rawClean = title.removeSuffix(" - YouTube").trim()
            val cleanTitle = if (rawClean.equals("YouTube", true) || rawClean.equals("Library", true)) "" else rawClean
            onPickUrl(url, cleanTitle)
        }
    }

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
                    text = if (cursorMode) "Pointer: ON" else "Pointer: OFF",
                    icon = Icons.Default.Mouse,
                    selected = cursorMode,
                    onClick = { cursorMode = !cursorMode }
                )
                TvButton(
                    text = if (autoSendOnClick) "Auto-Pick: ON" else "Auto-Pick: OFF",
                    selected = autoSendOnClick,
                    onClick = { autoSendOnClick = !autoSendOnClick }
                )
            }

            TvButton(
                text = if (parsed != null) "▶ Send to Slideshow" else "Pick Video/Playlist",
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
                                } else {
                                    handleDetectedWatchOrPlaylist(u, currentTitle)
                                }
                                return alreadyPicked
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank()) currentUrl = url
                                view?.title?.let { if (it.isNotBlank()) currentTitle = it }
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
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url
                                    view?.title?.let { if (it.isNotBlank()) currentTitle = it }
                                    handleDetectedWatchOrPlaylist(url, view?.title ?: currentTitle)
                                }
                            }
                        }
                        loadUrl(initialUrl)
                        webView = this
                    }
                }
            )

            if (cursorMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(cursorFocus)
                        .focusable()
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            val step = 52f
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
                                            false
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
