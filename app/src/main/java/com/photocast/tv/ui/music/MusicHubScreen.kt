package com.photocast.tv.ui.music

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.photocast.tv.data.db.MusicLinkEntity
import com.photocast.tv.data.music.YouTubeSearchResult
import com.photocast.tv.data.music.YouTubeUrlParser
import com.photocast.tv.ui.AppScreen
import com.photocast.tv.ui.MainViewModel
import com.photocast.tv.ui.components.TvButton
import com.photocast.tv.ui.components.TvFocusableCard
import com.photocast.tv.ui.theme.TvColors
import java.net.URLEncoder

@Composable
fun MusicHubScreen(
    viewModel: MainViewModel,
    musicLinks: List<MusicLinkEntity>,
    activeMusic: MusicLinkEntity?,
    searchResults: List<YouTubeSearchResult>,
    isSearching: Boolean,
    searchError: String?,
    onBackToSlideshow: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var pasteUrl by remember { mutableStateOf("") }
    var showPasteBox by remember { mutableStateOf(false) }
    var showWebYouTubePicker by remember { mutableStateOf(false) }
    var webInitialUrl by remember { mutableStateOf("https://m.youtube.com") }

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
                showWebYouTubePicker = false
                onBackToSlideshow()
            },
            onClose = { showWebYouTubePicker = false }
        )
        return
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
                        text = "Background Music Hub",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TvColors.TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = activeMusic?.let { "Playing: ${it.title}" } ?: "Choose YouTube music to play during your slideshow",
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

        Spacer(Modifier.height(18.dp))

        // Search & Remote Picker Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search YouTube music or playlists...") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = TvColors.Primary,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                    focusedTextColor = TvColors.TextPrimary,
                    unfocusedTextColor = TvColors.TextPrimary
                )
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
                text = "Browse YouTube",
                icon = Icons.Default.Tv,
                onClick = {
                    webInitialUrl = "https://m.youtube.com"
                    showWebYouTubePicker = true
                }
            )
            TvButton(
                text = "Paste URL",
                icon = Icons.Default.AddLink,
                onClick = { showPasteBox = !showPasteBox }
            )
        }

        Spacer(Modifier.height(10.dp))

        // Signed-in YouTube Profile & Quick Shortcuts
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TvButton(
                text = "My YouTube Library & Playlists",
                icon = Icons.Default.VideoLibrary,
                selected = true,
                onClick = {
                    webInitialUrl = "https://m.youtube.com/feed/library"
                    showWebYouTubePicker = true
                }
            )
            TvButton(
                text = "My YouTube Home",
                icon = Icons.Default.Home,
                onClick = {
                    webInitialUrl = "https://m.youtube.com"
                    showWebYouTubePicker = true
                }
            )
            TvButton(
                text = "YouTube Music",
                icon = Icons.Default.MusicNote,
                onClick = {
                    webInitialUrl = "https://music.youtube.com"
                    showWebYouTubePicker = true
                }
            )
            TvButton(
                text = "Sign In / Switch Account",
                icon = Icons.Default.AccountCircle,
                accent = true,
                onClick = {
                    webInitialUrl = "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2Ffeed%2Flibrary"
                    showWebYouTubePicker = true
                }
            )
        }

        if (showPasteBox) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TvColors.Surface, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = pasteUrl,
                    onValueChange = { pasteUrl = it },
                    placeholder = { Text("https://www.youtube.com/watch?v=... or playlist?list=...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TvColors.Primary,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                        focusedTextColor = TvColors.TextPrimary,
                        unfocusedTextColor = TvColors.TextPrimary
                    )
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

        Spacer(Modifier.height(16.dp))

        if (isSearching) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Searching YouTube...", color = TvColors.TextSecondary)
            }
            Spacer(Modifier.height(12.dp))
        }

        if (!searchError.isNullOrBlank()) {
            Text(searchError, color = TvColors.Danger, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
        }

        if (searchResults.isNotEmpty()) {
            Text(
                text = "Search Results",
                style = MaterialTheme.typography.titleMedium,
                color = TvColors.TextPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.height(220.dp)
            ) {
                items(searchResults) { item ->
                    TvFocusableCard(
                        onClick = {
                            viewModel.addAndPlayYouTubeUrl(item.url, item.title, playNow = true)
                            onBackToSlideshow()
                        }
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
            }
            Spacer(Modifier.height(14.dp))
        }

        Text(
            text = "Saved Links & Starter Moods",
            style = MaterialTheme.typography.titleMedium,
            color = TvColors.TextPrimary,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(10.dp))

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(musicLinks, key = { it.id }) { link ->
                val isCurrent = activeMusic?.id == link.id
                TvFocusableCard(
                    onClick = {
                        viewModel.playMusicLink(link)
                        onBackToSlideshow()
                    },
                    containerColor = if (isCurrent) TvColors.Primary.copy(alpha = 0.22f) else TvColors.Surface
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

    androidx.compose.runtime.DisposableEffect(Unit) {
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(TvColors.Surface)
                .padding(horizontal = 16.dp, vertical = 10.dp),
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
                    onClick = {
                        if (webView?.canGoBack() == true) webView?.goBack()
                    }
                )
                TvButton(
                    text = "Library",
                    icon = Icons.Default.VideoLibrary,
                    onClick = { webView?.loadUrl("https://m.youtube.com/feed/library") }
                )
                TvButton(
                    text = "Home",
                    icon = Icons.Default.Home,
                    onClick = { webView?.loadUrl("https://m.youtube.com") }
                )
                TvButton(
                    text = "YT Music",
                    icon = Icons.Default.MusicNote,
                    onClick = { webView?.loadUrl("https://music.youtube.com") }
                )
                TvButton(
                    text = "Sign In",
                    icon = Icons.Default.AccountCircle,
                    onClick = {
                        webView?.loadUrl("https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2Ffeed%2Flibrary")
                    }
                )
            }

            TvButton(
                text = if (parsed != null) "▶ Play in Background" else "Pick a Video/Playlist",
                icon = Icons.Default.PlayArrow,
                selected = parsed != null,
                onClick = {
                    if (parsed != null) {
                        runCatching { CookieManager.getInstance().flush() }
                        val cleanTitle = currentTitle.removeSuffix(" - YouTube").trim()
                        onPickUrl(currentUrl, cleanTitle)
                    }
                }
            )
        }

        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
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
                        // Remove '; wv' WebView token so Google Sign-In works cleanly inside the browser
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
                            return false
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (!url.isNullOrBlank()) currentUrl = url
                            view?.title?.let { if (it.isNotBlank()) currentTitle = it }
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
    }
}
