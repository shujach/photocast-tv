package com.photocast.tv.ui.music

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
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
        // YT.PlayerState.PLAYING == 1, BUFFERING == 3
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
    commands: SharedFlow<PlayerCommand>,
    onPlaybackStateChanged: (Boolean, String?) -> Unit,
    onEmbedError: (Int) -> Unit
) {
    if (activeMusic == null) return

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isPlayerReady by remember { mutableStateOf(false) }
    var pendingLoad by remember { mutableStateOf<MusicLinkEntity?>(activeMusic) }

    fun loadLinkIntoPlayer(webView: WebView, link: MusicLinkEntity) {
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

    LaunchedEffect(activeMusic.id, isPlayerReady) {
        val wv = webViewRef
        if (wv != null && isPlayerReady) {
            loadLinkIntoPlayer(wv, activeMusic)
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
                    if (isPlayerReady) {
                        loadLinkIntoPlayer(wv, cmd.link)
                    } else {
                        pendingLoad = cmd.link
                    }
                }
                PlayerCommand.TogglePlayPause -> wv.evaluateJavascript("window.pcTogglePlay();", null)
                PlayerCommand.Play -> wv.evaluateJavascript("window.pcPlay();", null)
                PlayerCommand.Pause -> wv.evaluateJavascript("window.pcPause();", null)
                PlayerCommand.NextTrack -> wv.evaluateJavascript("window.pcNext();", null)
                PlayerCommand.PrevTrack -> wv.evaluateJavascript("window.pcPrev();", null)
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
    val cardWidth = if (visible) 232.dp else 2.dp
    val cardHeight = if (visible) 154.dp else 2.dp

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
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                mediaPlaybackRequiresUserGesture = false
                                loadsImagesAutomatically = true
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                userAgentString =
                                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
                            }
                            webChromeClient = WebChromeClient()
                            webViewClient = WebViewClient()
                            val bridge = PlayerJsBridge(
                                mainHandler = Handler(Looper.getMainLooper()),
                                onReady = {
                                    isPlayerReady = true
                                    pendingLoad?.let { loadLinkIntoPlayer(this, it) }
                                },
                                onState = onPlaybackStateChanged,
                                onError = onEmbedError
                            )
                            addJavascriptInterface(bridge, "AndroidPlayer")
                            loadDataWithBaseURL(
                                "https://www.youtube.com",
                                buildYouTubeIframeHtml(),
                                "text/html",
                                "UTF-8",
                                null
                            )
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
                        text = nowPlayingTitle ?: activeMusic.title,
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

private fun buildYouTubeIframeHtml(): String = """
<!doctype html>
<html>
<head>
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <style>
    html,body,#player { margin:0; padding:0; width:100%; height:100%; background:#000; overflow:hidden; }
  </style>
</head>
<body>
  <div id="player"></div>
  <script src="https://www.youtube.com/iframe_api"></script>
  <script>
    var player = null;
    function onYouTubeIframeAPIReady() {
      player = new YT.Player('player', {
        width: '100%',
        height: '100%',
        playerVars: {
          autoplay: 1,
          controls: 0,
          rel: 0,
          playsinline: 1,
          modestbranding: 1,
          origin: 'https://www.youtube.com'
        },
        events: {
          onReady: function() { AndroidPlayer.onPlayerReady(); },
          onStateChange: function(e) {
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
    var _playlistActive = false;
    function isPlaylistMode() { return _playlistActive; }
    window.pcLoadVideo = function(vid) {
      _playlistActive = false;
      if (player && player.loadVideoById) {
        player.loadVideoById(vid);
      }
    };
    window.pcLoadPlaylist = function(pid) {
      _playlistActive = true;
      if (player && player.loadPlaylist) {
        player.loadPlaylist({ list: pid, listType: 'playlist', index: 0 });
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
