package com.photocast.tv.data.server

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface

sealed class CompanionCommand {
    data class AddYouTubeLink(val url: String, val title: String, val playNow: Boolean) : CompanionCommand()
    data class RemoteAction(val action: String) : CompanionCommand()
    data class AddSmbSource(
        val name: String,
        val host: String,
        val share: String,
        val subPath: String,
        val username: String,
        val password: String,
        val domain: String
    ) : CompanionCommand()
    data class SaveYouTubeApiKey(val apiKey: String) : CompanionCommand()
}

class CompanionServer(private val context: Context) {

    private var server: ApplicationEngine? = null
    var activePort: Int = 8787
        private set

    private val _commands = MutableSharedFlow<CompanionCommand>(extraBufferCapacity = 32)
    val commands = _commands.asSharedFlow()

    fun start() {
        if (server != null) return
        val candidatePorts = listOf(8787, 8788, 8789, 8089)
        for (port in candidatePorts) {
            try {
                val engine: ApplicationEngine = embeddedServer(CIO, port = port, host = "0.0.0.0") {
                    routing {
                        get("/") {
                            call.respondText(buildPhoneHtml(), ContentType.Text.Html)
                        }
                        get("/yt-player") {
                            call.respondText(buildYouTubePlayerHtml(), ContentType.Text.Html)
                        }
                        get("/api/ping") {
                            call.respondText("""{"ok":true,"app":"PhotoCast TV"}""", ContentType.Application.Json)
                        }
                        post("/api/youtube") {
                            val body = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            val url = body?.optString("url").orEmpty().trim()
                            val title = body?.optString("title").orEmpty().trim()
                            val playNow = body?.optBoolean("playNow", true) ?: true
                            if (url.isBlank()) {
                                call.respondText(
                                    """{"ok":false,"error":"YouTube URL is empty"}""",
                                    ContentType.Application.Json,
                                    HttpStatusCode.BadRequest
                                )
                                return@post
                            }
                            _commands.tryEmit(CompanionCommand.AddYouTubeLink(url, title, playNow))
                            call.respondText("""{"ok":true}""", ContentType.Application.Json)
                        }
                        post("/api/control") {
                            val body = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            val action = body?.optString("action").orEmpty().trim()
                            if (action.isNotBlank()) {
                                _commands.tryEmit(CompanionCommand.RemoteAction(action))
                            }
                            call.respondText("""{"ok":true}""", ContentType.Application.Json)
                        }
                        post("/api/smb") {
                            val body = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            val host = body?.optString("host").orEmpty().trim()
                            val share = body?.optString("share").orEmpty().trim()
                            if (host.isBlank() || share.isBlank()) {
                                call.respondText(
                                    """{"ok":false,"error":"PC IP and Share Name are required"}""",
                                    ContentType.Application.Json,
                                    HttpStatusCode.BadRequest
                                )
                                return@post
                            }
                            _commands.tryEmit(
                                CompanionCommand.AddSmbSource(
                                    name = body?.optString("name").orEmpty().ifBlank { "$host / $share" },
                                    host = host,
                                    share = share,
                                    subPath = body?.optString("subPath").orEmpty().trim(),
                                    username = body?.optString("username").orEmpty().trim(),
                                    password = body?.optString("password").orEmpty(),
                                    domain = body?.optString("domain").orEmpty().trim()
                                )
                            )
                            call.respondText("""{"ok":true}""", ContentType.Application.Json)
                        }
                        post("/api/ytkey") {
                            val body = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            val key = body?.optString("apiKey").orEmpty().trim()
                            _commands.tryEmit(CompanionCommand.SaveYouTubeApiKey(key))
                            call.respondText("""{"ok":true}""", ContentType.Application.Json)
                        }
                    }
                }
                engine.start(wait = false)
                server = engine
                activePort = port
                break
            } catch (_: Exception) {
                // Try next port
            }
        }
    }

    fun stop() {
        runCatching { server?.stop(300, 1000) }
        server = null
    }

    fun getCompanionUrl(): String {
        val ip = getLocalIpv4Address() ?: "192.168.1.X"
        return "http://$ip:$activePort"
    }

    fun getLocalIpv4Address(): String? {
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork
            val props: LinkProperties? = cm?.getLinkProperties(network)
            props?.linkAddresses?.forEach { la ->
                val addr = la.address
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    return addr.hostAddress
                }
            }
        }
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress
                    }
                }
            }
        }
        return null
    }

    private fun buildPhoneHtml(): String = """
<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>PhotoCast TV — Phone Remote</title>
  <style>
    :root { --bg:#0b1120; --card:#162033; --accent:#4f8ef7; --accent2:#7c4dff; --text:#f1f5f9; --muted:#94a3b8; }
    * { box-sizing:border-box; }
    body { margin:0; font-family:system-ui,-apple-system,sans-serif; background:var(--bg); color:var(--text); padding:16px; }
    .wrap { max-width:520px; margin:0 auto; }
    h1 { font-size:1.35rem; margin:4px 0 14px; display:flex; align-items:center; gap:8px; }
    .card { background:var(--card); border-radius:16px; padding:16px; margin-bottom:14px; border:1px solid rgba(255,255,255,0.08); }
    .card h2 { font-size:1rem; margin:0 0 10px; color:#cbd5e1; }
    input { width:100%; padding:12px; border-radius:10px; border:1px solid #334155; background:#0f172a; color:var(--text); margin-bottom:10px; font-size:1rem; }
    .row { display:grid; grid-template-columns:1fr 1fr; gap:8px; }
    .row3 { display:grid; grid-template-columns:1fr 1fr 1fr; gap:8px; }
    button { border:0; border-radius:10px; padding:12px 14px; font-size:0.95rem; font-weight:600; cursor:pointer; color:#fff; background:#2563eb; }
    button.sec { background:#334155; }
    button.purp { background:var(--accent2); }
    .toast { position:fixed; bottom:16px; left:50%; transform:translateX(-50%); background:#10b981; color:#052e16; padding:10px 18px; border-radius:999px; font-weight:700; display:none; z-index:99; }
    .hint { font-size:0.8rem; color:var(--muted); margin:0 0 10px; }
  </style>
</head>
<body>
<div class="wrap">
  <h1>📺 PhotoCast TV Remote</h1>

  <div class="card">
    <h2>🎵 Send YouTube Video or Playlist</h2>
    <p class="hint">Paste any YouTube video, mix, or playlist link from your YouTube app Share button.</p>
    <input id="ytUrl" placeholder="https://www.youtube.com/watch?v=... or playlist?list=..." />
    <input id="ytTitle" placeholder="Optional label (e.g. Evening Jazz)" />
    <div class="row">
      <button onclick="sendYt(true)">▶ Play Now on TV</button>
      <button class="purp" onclick="sendYt(false)">★ Save Only</button>
    </div>
  </div>

  <div class="card">
    <h2>🪟 YouTube TV Overlay Mode</h2>
    <p class="hint">When using the built-in YouTube TV app, hide or show the photo slideshow from here without interrupting YouTube.</p>
    <div class="row" style="margin-bottom:8px;">
      <button onclick="ctrl('overlay_show')">▶ Show Slideshow</button>
      <button class="sec" onclick="ctrl('overlay_hide')">👁 Hide (See YouTube)</button>
    </div>
    <div class="row">
      <button class="sec" onclick="ctrl('overlay_plus30')">⏱ +30s Pick Timer</button>
      <button class="sec" style="background:#7f1d1d;" onclick="ctrl('overlay_stop')">⏹ Stop Overlay</button>
    </div>
  </div>

  <div class="card">
    <h2>🎮 Quick TV Controls</h2>
    <div class="row3" style="margin-bottom:8px;">
      <button class="sec" onclick="ctrl('photo_prev')">⏮ Photo</button>
      <button class="sec" onclick="ctrl('photo_toggle')">⏯ Slideshow</button>
      <button class="sec" onclick="ctrl('photo_next')">⏭ Photo</button>
    </div>
    <div class="row3">
      <button class="sec" onclick="ctrl('music_toggle')">⏯ Music</button>
      <button class="sec" onclick="ctrl('music_next')">⏭ Next Song</button>
      <button class="sec" onclick="ctrl('music_move')">◰ Move Corner</button>
    </div>
  </div>

  <div class="card">
    <h2>💻 Add PC Shared Folder (Wi-Fi SMB)</h2>
    <p class="hint">Much faster than typing IP & passwords on the TV remote! All subfolders are included.</p>
    <input id="smbName" placeholder="Display Name (e.g. Family PC Photos)" />
    <div class="row">
      <input id="smbHost" placeholder="PC IP (e.g. 192.168.1.25)" />
      <input id="smbShare" placeholder="Share Name (e.g. Photos)" />
    </div>
    <input id="smbSub" placeholder="Subfolder (optional, e.g. Trips/2025)" />
    <div class="row">
      <input id="smbUser" placeholder="Windows Username" />
      <input id="smbPass" type="password" placeholder="Windows Password" />
    </div>
    <button onclick="sendSmb()" style="width:100%;">Add PC Folder to TV</button>
  </div>

  <div class="card">
    <h2>🔑 Optional YouTube Search API Key</h2>
    <p class="hint">Paste a free YouTube Data API v3 key to enable native search cards directly on TV.</p>
    <div class="row">
      <input id="ytKey" placeholder="AIza..." style="margin-bottom:0;" />
      <button class="sec" onclick="sendYtKey()">Save API Key</button>
    </div>
  </div>
</div>

<div id="toast" class="toast">Sent to TV!</div>

<script>
function showToast(msg, ok=true) {
  const t = document.getElementById('toast');
  t.textContent = msg;
  t.style.background = ok ? '#10b981' : '#ef4444';
  t.style.color = ok ? '#052e16' : '#fff';
  t.style.display = 'block';
  setTimeout(() => t.style.display = 'none', 2600);
}
async function post(url, data) {
  const res = await fetch(url, { method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify(data) });
  return await res.json();
}
async function sendYt(playNow) {
  const url = document.getElementById('ytUrl').value.trim();
  const title = document.getElementById('ytTitle').value.trim();
  if (!url) return showToast('Please paste a YouTube link first', false);
  const r = await post('/api/youtube', { url, title, playNow });
  if (r.ok) { document.getElementById('ytUrl').value=''; document.getElementById('ytTitle').value=''; showToast(playNow ? 'Playing on TV!' : 'Saved to TV Favorites!'); }
  else showToast(r.error || 'Failed', false);
}
async function ctrl(action) {
  await post('/api/control', { action });
  showToast('Sent command to TV');
}
async function sendSmb() {
  const host = document.getElementById('smbHost').value.trim();
  const share = document.getElementById('smbShare').value.trim();
  if (!host || !share) return showToast('PC IP & Share Name required', false);
  const r = await post('/api/smb', {
    name: document.getElementById('smbName').value.trim(),
    host, share,
    subPath: document.getElementById('smbSub').value.trim(),
    username: document.getElementById('smbUser').value.trim(),
    password: document.getElementById('smbPass').value
  });
  if (r.ok) { showToast('PC folder sent to TV & scanning!'); }
  else showToast(r.error || 'Error', false);
}
async function sendYtKey() {
  const apiKey = document.getElementById('ytKey').value.trim();
  await post('/api/ytkey', { apiKey });
  showToast('YouTube API Key saved on TV');
}
</script>
</body>
</html>
""".trimIndent()

    private fun buildYouTubePlayerHtml(): String = """
<!doctype html>
<html>
<head>
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <meta name="referrer" content="strict-origin-when-cross-origin" />
  <style>
    html,body,#player { margin:0; padding:0; width:100%; height:100%; background:#000; overflow:hidden; }
  </style>
</head>
<body>
  <div id="player"></div>
  <script src="https://www.youtube.com/iframe_api"></script>
  <script>
    var player = null;
    var _playlistActive = false;
    function isPlaylistMode() { return _playlistActive; }
    function onYouTubeIframeAPIReady() {
      player = new YT.Player('player', {
        width: '100%',
        height: '100%',
        playerVars: {
          autoplay: 1,
          controls: 1,
          rel: 0,
          playsinline: 1,
          modestbranding: 1,
          enablejsapi: 1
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
}
