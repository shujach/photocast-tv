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
import androidx.compose.ui.zIndex
import com.photocast.tv.data.db.MusicLinkEntity
import com.photocast.tv.data.db.PlayerCorner
import com.photocast.tv.data.db.PlayerSize
import com.photocast.tv.ui.PlayerCommand
import com.photocast.tv.ui.theme.TvColors
import kotlinx.coroutines.flow.SharedFlow

private const val APP_EMBED_ORIGIN = "https://com.photocast.tv"
private const val MOBILE_CHROME_UA =
    "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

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
    playerSize: PlayerSize,
    visible: Boolean,
    opacityPercent: Int,
    nowPlayingTitle: String?,
    @Suppress("UNUSED_PARAMETER") companionPort: Int,
    commands: SharedFlow<PlayerCommand>,
    onPlaybackStateChanged: (Boolean, String?) -> Unit,
    onEmbedError: (Int) -> Unit
) {
    if (activeMusic == null) return

    val latestMusic by rememberUpdatedState(activeMusic)
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isPlayerReady by remember { mutableStateOf(false) }
    var isDirectWebMode by remember { mutableStateOf(false) }
    var pendingLoad by remember { mutableStateOf<MusicLinkEntity?>(activeMusic) }
    var loadedKey by remember { mutableStateOf<String?>(null) }
    var statusBadge by remember { mutableStateOf<String?>(null) }

    fun keyOf(link: MusicLinkEntity) = "${link.id}:${link.videoId}:${link.playlistId}"

    fun loadIframeHostPage(webView: WebView) {
        isDirectWebMode = false
        isPlayerReady = false
        webView.loadDataWithBaseURL(
            APP_EMBED_ORIGIN,
            buildIframePlayerHtml(),
            "text/html",
            "UTF-8",
            APP_EMBED_ORIGIN
        )
    }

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

    fun buildWatchUrl(link: MusicLinkEntity): String = when {
        !link.videoId.isNullOrBlank() && !link.playlistId.isNullOrBlank() ->
            "https://m.youtube.com/watch?v=${link.videoId}&list=${link.playlistId}"
        !link.videoId.isNullOrBlank() ->
            "https://m.youtube.com/watch?v=${link.videoId}"
        !link.playlistId.isNullOrBlank() ->
            "https://m.youtube.com/playlist?list=${link.playlistId}"
        else -> link.originalUrl
    }

    fun switchToDirectWebPlayback(webView: WebView, link: MusicLinkEntity, code: Int) {
        isDirectWebMode = true
        isPlayerReady = false
        loadedKey = keyOf(link)
        statusBadge = "Web fallback ($code)"
        webView.loadUrl(buildWatchUrl(link))
    }

    val targetKey = keyOf(activeMusic)
    LaunchedEffect(targetKey) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (loadedKey == targetKey) return@LaunchedEffect
        if (isDirectWebMode) {
            pendingLoad = activeMusic
            loadIframeHostPage(wv)
        } else if (isPlayerReady) {
            loadLinkIntoIframe(wv, activeMusic)
            loadedKey = targetKey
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
                    val k = keyOf(cmd.link)
                    if (loadedKey != k) {
                        if (isDirectWebMode) {
                            pendingLoad = cmd.link
                            loadIframeHostPage(wv)
                        } else if (isPlayerReady) {
                            loadLinkIntoIframe(wv, cmd.link)
                            loadedKey = k
                        } else {
                            pendingLoad = cmd.link
                        }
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
                            "(function(){var b=document.querySelector('.ytp-next-button');if(b)b.click();})();",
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

    val boxAlpha = if (visible) (opacityPercent.coerceIn(35, 100) / 100f) else 1f
    val cardWidth = playerSize.widthDp.dp
    val cardHeight = playerSize.heightDp.dp

    AnimatedVisibility(
        visible = true,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .align(alignment)
            .zIndex(if (visible) 2f else -1f)
            .padding(14.dp)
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
                            setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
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
                                userAgentString = MOBILE_CHROME_UA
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
                                    if (isDirectWebMode && view != null && url?.contains("youtube.com") == true) {
                                        statusBadge = null
                                        view.evaluateJavascript(
                                            buildSafeWatchHelperJs(latestMusic.isPlaylist),
                                            null
                                        )
                                    }
                                }
                            }

                            addJavascriptInterface(
                                PlayerJsBridge(
                                    mainHandler = Handler(Looper.getMainLooper()),
                                    onReady = {
                                        isPlayerReady = true
                                        val toLoad = pendingLoad ?: latestMusic
                                        val k = keyOf(toLoad)
                                        if (loadedKey != k) {
                                            loadLinkIntoIframe(this, toLoad)
                                            loadedKey = k
                                            pendingLoad = null
                                        }
                                    },
                                    onState = onPlaybackStateChanged,
                                    onError = { code ->
                                        if (!isDirectWebMode) {
                                            switchToDirectWebPlayback(this, pendingLoad ?: latestMusic, code)
                                        } else {
                                            onEmbedError(code)
                                        }
                                    }
                                ),
                                "AndroidPlayer"
                            )

                            loadIframeHostPage(this)
                            webViewRef = this
                        }
                    },
                    update = { wv ->
                        if (isPlayerReady && !isDirectWebMode && loadedKey != targetKey) {
                            loadLinkIntoIframe(wv, latestMusic)
                            loadedKey = targetKey
                            pendingLoad = null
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

private fun buildIframePlayerHtml(): String = """
<!doctype html>
<html>
<head>
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <meta name="referrer" content="strict-origin-when-cross-origin" />
  <style>
    html,body { margin:0; padding:0; width:100%; height:100%; background:#000; overflow:hidden; }
    #player { width:360px; height:204px; transform-origin:top left; }
  </style>
</head>
<body>
  <div id="player"></div>
  <script src="https://www.youtube.com/iframe_api"></script>
  <script>
    var player = null;
    var _playlistActive = false;
    function fitPlayer() {
      var p = document.getElementById('player');
      if (p && window.innerWidth > 0 && window.innerHeight > 0) {
        p.style.transform = 'scale(' + (window.innerWidth / 360) + ',' + (window.innerHeight / 204) + ')';
      }
    }
    window.addEventListener('resize', fitPlayer);
    window.addEventListener('DOMContentLoaded', fitPlayer);
    function isPlaylistMode() { return _playlistActive; }
    function onYouTubeIframeAPIReady() {
      fitPlayer();
      player = new YT.Player('player', {
        width: '360',
        height: '204',
        playerVars: {
          autoplay: 1,
          controls: 1,
          rel: 0,
          playsinline: 1,
          modestbranding: 1,
          enablejsapi: 1,
          origin: '$APP_EMBED_ORIGIN'
        },
        events: {
          onReady: function() {
            try { player.setPlaybackQuality('small'); } catch(_) {}
            AndroidPlayer.onPlayerReady();
          },
          onStateChange: function(e) {
            if (e.data === 1 || e.data === 3) {
              try { player.setPlaybackQuality('small'); } catch(_) {}
            }
            var title = '';
            try { title = (player.getVideoData() && player.getVideoData().title) || ''; } catch(_) {}
            AndroidPlayer.onPlayerState(e.data, title);
            if (e.data === 0 && !isPlaylistMode()) {
              try { player.seekTo(0); player.playVideo(); } catch(_) {}
            }
          },
          onError: function(e) { AndroidPlayer.onPlayerError(e.data); }
        }
      });
    }
    window.pcLoadVideo = function(vid) {
      _playlistActive = false;
      if (player && player.loadVideoById) {
        player.loadVideoById({ videoId: vid, suggestedQuality: 'small' });
      }
    };
    window.pcLoadPlaylist = function(pid) {
      _playlistActive = true;
      if (player && player.loadPlaylist) {
        player.loadPlaylist({ list: pid, listType: 'playlist', index: 0, suggestedQuality: 'small' });
        try { player.setLoop(true); } catch(_) {}
      }
    };
    window.pcTogglePlay = function() {
      if (!player) return;
      var s = player.getPlayerState();
      if (s === 1 || s === 3) player.pauseVideo();
      else player.playVideo();
    };
    window.pcPlay = function() { if (player) player.playVideo(); };
    window.pcPause = function() { if (player) player.pauseVideo(); };
    window.pcNext = function() { if (player && player.nextVideo) player.nextVideo(); };
    window.pcPrev = function() { if (player && player.previousVideo) player.previousVideo(); };
  </script>
</body>
</html>
""".trimIndent()

private fun buildSafeWatchHelperJs(isPlaylist: Boolean): String = """
(function(){
  try {
    if (!document.getElementById('pc-style')) {
      var st = document.createElement('style');
      st.id = 'pc-style';
      st.textContent =
        'ytm-mobile-topbar-renderer, ytm-pivot-bar-renderer, ytm-watch-metadata, ytm-item-section-renderer, .related-chips-slot-wrapper { display: none !important; } ' +
        'body, html { background: #000 !important; overflow: hidden !important; } ' +
        'video { position: fixed !important; top: 0 !important; left: 0 !important; width: 100vw !important; height: 100vh !important; object-fit: cover !important; z-index: 99999 !important; background: #000 !important; }';
      document.head.appendChild(st);
    }

    var attempts = 0;
    var timer = setInterval(function(){
      // Only click explicit unmute or main player play overlay — never broad [aria-label*="Play"] links!
      var playOverlay = document.querySelector('.ytp-large-play-button, .ytp-unmute, .ytm-mute-button');
      if (playOverlay) { try { playOverlay.click(); } catch(_){} }

      var v = document.querySelector('video');
      if (v) {
        v.muted = false;
        v.volume = 1.0;
        if (v.paused) {
          v.play().catch(function(){});
        }
        if (!v.dataset.pcBound) {
          v.dataset.pcBound = '1';
          var title = (document.title || '').replace(' - YouTube', '').trim();
          v.addEventListener('playing', function(){
            AndroidPlayer.onPlayerState(1, (document.title || '').replace(' - YouTube', '').trim());
          });
          v.addEventListener('pause', function(){
            AndroidPlayer.onPlayerState(2, (document.title || '').replace(' - YouTube', '').trim());
          });
          v.addEventListener('ended', function(){
            if (!${if (isPlaylist) "true" else "false"}) {
              v.currentTime = 0;
              v.play().catch(function(){});
            }
          });
          AndroidPlayer.onPlayerState(v.paused ? 2 : 1, title);
        }
      }
      if (++attempts > 12) clearInterval(timer);
    }, 900);
  } catch(_) {}
})();
""".trimIndent()
