package com.photocast.tv.ui.music

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.photocast.tv.data.db.MusicLinkEntity
import com.photocast.tv.data.db.PlayerCorner
import com.photocast.tv.ui.PlayerCommand
import com.photocast.tv.ui.theme.TvColors
import kotlinx.coroutines.flow.SharedFlow

private class PlayerJsBridge(
    private val mainHandler: Handler,
    private val onReady: () -> Unit,
    private val onState: (Boolean, String?) -> Unit,
    private val onError: (Int) -> Unit
) {
    @JavascriptInterface
    fun onPlayerReady() {
        mainHandler.post { onReady() }
    }

    @JavascriptInterface
    fun onPlayerState(stateCode: Int, title: String?) {
        val playing = stateCode == 1 || stateCode == 3
        mainHandler.post { onState(playing, title?.takeIf { it.isNotBlank() }) }
    }

    @JavascriptInterface
    fun onPlayerError(errorCode: Int) {
        mainHandler.post { onError(errorCode) }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BoxScope.CornerYouTubePlayer(
    activeMusic: MusicLinkEntity?,
    corner: PlayerCorner,
    visible: Boolean,
    opacityPercent: Int,
    nowPlayingTitle: String?,
    companionPort: Int,
    commands: SharedFlow<PlayerCommand>,
    onPlaybackStateChanged: (Boolean, String?) -> Unit,
    onEmbedError: (Int) -> Unit
) {
    if (activeMusic == null) return

    val latestMusic by rememberUpdatedState(activeMusic)
    val playerPageUrl = remember(companionPort) { "http://127.0.0.1:$companionPort/yt-player" }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isPlayerReady by remember { mutableStateOf(false) }
    var isDirectWebMode by remember { mutableStateOf(false) }
    var pendingLoad by remember { mutableStateOf<MusicLinkEntity?>(activeMusic) }
    var statusBadge by remember { mutableStateOf<String?>(null) }

    fun loadLinkIntoIframe(webView: WebView, link: MusicLinkEntity) {
        statusBadge = null
        val js = when {
            link.isPlaylist && !link.playlistId.isNullOrBlank() ->
                "window.pcLoadPlaylist('${escapeJs(link.playlistId)}');"
            !link.videoId.isNullOrBlank() ->
                "window.pcLoadVideo('${escapeJs(link.videoId)}');"
            !link.playlistId.isNullOrBlank() ->
                "window.pcLoadPlaylist('${escapeJs(link.playlistId)}');"
            else -> ""
        }
        if (js.isNotBlank()) {
            webView.evaluateJavascript(js, null)
        }
    }

    fun switchToDirectWebPlayback(webView: WebView, link: MusicLinkEntity, code: Int) {
        isDirectWebMode = true
        isPlayerReady = false
        statusBadge = "Web mode (code $code)"
        val targetUrl = when {
            !link.videoId.isNullOrBlank() && !link.playlistId.isNullOrBlank() ->
                "https://m.youtube.com/watch?v=${link.videoId}&list=${link.playlistId}"
            !link.videoId.isNullOrBlank() ->
                "https://m.youtube.com/watch?v=${link.videoId}"
            !link.playlistId.isNullOrBlank() ->
                "https://m.youtube.com/playlist?list=${link.playlistId}"
            else -> link.originalUrl
        }
        webView.loadUrl(targetUrl)
    }

    LaunchedEffect(activeMusic.id, isPlayerReady) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (isDirectWebMode) {
            isDirectWebMode = false
            pendingLoad = activeMusic
            wv.loadUrl(playerPageUrl)
        } else if (isPlayerReady) {
            loadLinkIntoIframe(wv, activeMusic)
            pendingLoad = null
        } else {
            pendingLoad = activeMusic
        }
    }

    LaunchedEffect(commands) {
        commands.collect { cmd ->
            val wv = webViewRef ?: return@collect
            when (cmd) {
                is PlayerCommand.Load -> {
                    if (isDirectWebMode) {
                        isDirectWebMode = false
                        pendingLoad = cmd.link
                        wv.loadUrl(playerPageUrl)
                    } else if (isPlayerReady) {
                        loadLinkIntoIframe(wv, cmd.link)
                    } else {
                        pendingLoad = cmd.link
                    }
                }
                PlayerCommand.TogglePlayPause -> {
                    if (isDirectWebMode) {
                        wv.evaluateJavascript(
                            "(function(){var v=document.querySelector('video');if(v){if(v.paused){v.muted=false;v.play();}else{v.pause();}}})();",
                            null
                        )
                    } else {
                        wv.evaluateJavascript("window.pcTogglePlay();", null)
                    }
                }
                PlayerCommand.Play -> {
                    if (isDirectWebMode) {
                        wv.evaluateJavascript(
                            "(function(){var v=document.querySelector('video');if(v){v.muted=false;v.play();}})();",
                            null
                        )
                    } else {
                        wv.evaluateJavascript("window.pcPlay();", null)
                    }
                }
                PlayerCommand.Pause -> {
                    if (isDirectWebMode) {
                        wv.evaluateJavascript(
                            "(function(){var v=document.querySelector('video');if(v){v.pause();}})();",
                            null
                        )
                    } else {
                        wv.evaluateJavascript("window.pcPause();", null)
                    }
                }
                PlayerCommand.NextTrack -> {
                    if (isDirectWebMode) {
                        wv.evaluateJavascript(
                            "(function(){var b=document.querySelector('.ytp-next-button, button[aria-label*=\"Next\"]');if(b)b.click();})();",
                            null
                        )
                    } else {
                        wv.evaluateJavascript("window.pcNext();", null)
                    }
                }
                PlayerCommand.PrevTrack -> {
                    if (isDirectWebMode) {
                        wv.goBack()
                    } else {
                        wv.evaluateJavascript("window.pcPrev();", null)
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
            webViewRef = null
        }
    }

    val alignment = when (corner) {
        PlayerCorner.BOTTOM_RIGHT -> Alignment.BottomEnd
        PlayerCorner.BOTTOM_LEFT -> Alignment.BottomStart
        PlayerCorner.TOP_RIGHT -> Alignment.TopEnd
        PlayerCorner.TOP_LEFT -> Alignment.TopStart
    }

    val boxAlpha = if (visible) (opacityPercent.coerceIn(35, 100) / 100f) else 0.01f
    val cardWidth = if (visible) 248.dp else 2.dp
    val cardHeight = if (visible) 164.dp else 2.dp

    AnimatedVisibility(
        visible = true,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .align(alignment)
            .padding(20.dp)
    ) {
        Column(
            modifier = Modifier
                .width(cardWidth)
                .height(cardHeight)
                .alpha(boxAlpha)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0A0E17))
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            setBackgroundColor(AndroidColor.BLACK)
                            isFocusable = false
                            isFocusableInTouchMode = false

                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                mediaPlaybackRequiresUserGesture = false
                                loadsImagesAutomatically = true
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            }
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val scheme = request?.url?.scheme?.lowercase() ?: return false
                                    return scheme != "http" && scheme != "https"
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        statusBadge = "Web err: ${error?.description}"
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (isDirectWebMode && view != null) {
                                        view.evaluateJavascript(
                                            """
                                            (function(){
                                              var tries = 0;
                                              var iv = setInterval(function(){
                                                var v = document.querySelector('video');
                                                if (v) {
                                                  v.muted = false;
                                                  v.play().catch(function(){});
                                                  if (!v.paused) {
                                                    AndroidPlayer.onPlayerState(1, document.title || '');
                                                  }
                                                }
                                                if (++tries > 10) clearInterval(iv);
                                              }, 800);
                                            })();
                                            """.trimIndent(),
                                            null
                                        )
                                    }
                                }
                            }
                            val bridge = PlayerJsBridge(
                                mainHandler = Handler(Looper.getMainLooper()),
                                onReady = {
                                    isPlayerReady = true
                                    pendingLoad?.let { loadLinkIntoIframe(this, it) }
                                },
                                onState = onPlaybackStateChanged,
                                onError = { code ->
                                    if (!isDirectWebMode) {
                                        val link = pendingLoad ?: latestMusic
                                        switchToDirectWebPlayback(this, link, code)
                                    } else {
                                        onEmbedError(code)
                                    }
                                }
                            )
                            addJavascriptInterface(bridge, "AndroidPlayer")
                            loadUrl(playerPageUrl)
                            webViewRef = this
                        }
                    }
                )
            }

            if (visible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xE6111827))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = TvColors.Primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = statusBadge?.let { "$it • ${nowPlayingTitle ?: activeMusic.title}" }
                            ?: (nowPlayingTitle ?: activeMusic.title),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun escapeJs(raw: String): String {
    return raw.replace("\\", "\\\\").replace("'", "\\'")
}
