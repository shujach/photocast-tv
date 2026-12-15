package com.photocast.tv.data.music

import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class YouTubeProfileData(
    val isSignedIn: Boolean,
    val accountName: String,
    val avatarUrl: String,
    val libraryItems: List<YouTubeSearchResult>
)

class YouTubeAccountRepository {

    private val mobileUa =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    suspend fun loadProfileAndLibrary(): YouTubeProfileData = withContext(Dispatchers.IO) {
        val cookies = runCatching {
            CookieManager.getInstance().getCookie("https://m.youtube.com")
                ?: CookieManager.getInstance().getCookie("https://www.youtube.com")
                ?: ""
        }.getOrDefault("")

        val hasAuthCookie = cookies.contains("SAPISID=") ||
            cookies.contains("__Secure-1PAPISID=") ||
            cookies.contains("SID=")

        if (!hasAuthCookie) {
            return@withContext YouTubeProfileData(
                isSignedIn = false,
                accountName = "",
                avatarUrl = "",
                libraryItems = emptyList()
            )
        }

        val items = linkedMapOf<String, YouTubeSearchResult>()
        var accountName = "Signed-in YouTube Account"
        var avatarUrl = ""
        var confirmedSignedIn = hasAuthCookie

        // Fetch Library & Home with the user's WebView cookies
        val pages = listOf(
            "https://m.youtube.com/feed/library",
            "https://m.youtube.com/"
        )

        for (pageUrl in pages) {
            val html = fetchHtmlWithCookies(pageUrl, cookies) ?: continue
            if (html.contains("\"LOGGED_IN\":true")) {
                confirmedSignedIn = true
            }
            extractQuotedField(html, "USER_DISPLAY_NAME")?.takeIf { it.isNotBlank() }?.let {
                accountName = it
            }
            val initialDataJson = extractYtInitialData(html) ?: continue
            runCatching {
                val root = JSONObject(initialDataJson)
                val meta = AccountMeta(accountName, avatarUrl)
                walkJson(root, items, meta)
                if (meta.name.isNotBlank()) accountName = meta.name
                if (meta.avatar.isNotBlank()) avatarUrl = meta.avatar
            }
        }

        YouTubeProfileData(
            isSignedIn = confirmedSignedIn,
            accountName = accountName,
            avatarUrl = avatarUrl,
            libraryItems = items.values.take(24)
        )
    }

    private fun fetchHtmlWithCookies(urlStr: String, cookies: String): String? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", mobileUa)
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                if (cookies.isNotBlank()) {
                    setRequestProperty("Cookie", cookies)
                }
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().readText()
            } else {
                null
            }
        }.getOrNull()
    }

    private fun extractQuotedField(html: String, key: String): String? {
        val regex = Regex(""""$key"\s*:\s*"([^"]+)"""")
        return regex.find(html)?.groupValues?.getOrNull(1)
    }

    private fun extractYtInitialData(html: String): String? {
        val markers = listOf("var ytInitialData = ", "window[\"ytInitialData\"] = ", "ytInitialData = ")
        for (marker in markers) {
            val idx = html.indexOf(marker)
            if (idx < 0) continue
            val start = html.indexOf('{', idx + marker.length)
            if (start < 0) continue
            var depth = 0
            var inString = false
            var escaped = false
            for (i in start until html.length) {
                val c = html[i]
                if (escaped) {
                    escaped = false
                    continue
                }
                if (c == '\\' && inString) {
                    escaped = true
                    continue
                }
                if (c == '"') {
                    inString = !inString
                    continue
                }
                if (!inString) {
                    if (c == '{') depth++
                    else if (c == '}') {
                        depth--
                        if (depth == 0) {
                            return html.substring(start, i + 1)
                        }
                    }
                }
            }
        }
        return null
    }

    private class AccountMeta(var name: String, var avatar: String)

    private fun walkJson(
        node: Any?,
        out: MutableMap<String, YouTubeSearchResult>,
        meta: AccountMeta
    ) {
        when (node) {
            is JSONObject -> {
                // Account header info
                node.optJSONObject("activeAccountHeaderRenderer")?.let { acc ->
                    extractText(acc.optJSONObject("accountName"))?.let { if (it.isNotBlank()) meta.name = it }
                    extractFirstThumb(acc.optJSONObject("accountPhoto"))?.let { if (it.isNotBlank()) meta.avatar = it }
                }
                node.optJSONObject("topbarMenuButtonRenderer")?.let { btn ->
                    extractFirstThumb(btn.optJSONObject("avatar"))?.let {
                        if (it.isNotBlank() && meta.avatar.isBlank()) meta.avatar = it
                    }
                }

                // Playlists (library / mixes)
                for (key in listOf("compactPlaylistRenderer", "gridPlaylistRenderer", "playlistRenderer")) {
                    node.optJSONObject(key)?.let { pl ->
                        val pid = pl.optString("playlistId")
                        val title = extractText(pl.optJSONObject("title"))
                        val thumb = extractFirstThumb(pl.optJSONObject("thumbnail"))
                            ?: extractFirstThumb(pl.optJSONObject("thumbnailRenderer")?.optJSONObject("playlistVideoThumbnailRenderer")?.optJSONObject("thumbnail"))
                            ?: ""
                        val count = extractText(pl.optJSONObject("videoCountText")) ?: "Playlist"
                        if (pid.isNotBlank() && !title.isNullOrBlank()) {
                            val url = "https://www.youtube.com/playlist?list=$pid"
                            out.putIfAbsent(
                                url,
                                YouTubeSearchResult(
                                    title = title,
                                    channelTitle = count,
                                    videoId = null,
                                    playlistId = pid,
                                    isPlaylist = true,
                                    thumbnailUrl = thumb,
                                    url = url
                                )
                            )
                        }
                    }
                }

                // Videos (home / history / liked)
                for (key in listOf("videoWithContextRenderer", "compactVideoRenderer", "gridVideoRenderer", "playlistVideoRenderer")) {
                    node.optJSONObject(key)?.let { vid ->
                        val videoId = vid.optString("videoId")
                        val title = extractText(vid.optJSONObject("headline"))
                            ?: extractText(vid.optJSONObject("title"))
                        val channel = extractText(vid.optJSONObject("shortBylineText"))
                            ?: extractText(vid.optJSONObject("longBylineText"))
                            ?: "YouTube"
                        val thumb = extractFirstThumb(vid.optJSONObject("thumbnail"))
                            ?: if (videoId.isNotBlank()) "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" else ""
                        if (videoId.isNotBlank() && !title.isNullOrBlank()) {
                            val url = "https://www.youtube.com/watch?v=$videoId"
                            out.putIfAbsent(
                                url,
                                YouTubeSearchResult(
                                    title = title,
                                    channelTitle = channel,
                                    videoId = videoId,
                                    playlistId = null,
                                    isPlaylist = false,
                                    thumbnailUrl = thumb,
                                    url = url
                                )
                            )
                        }
                    }
                }

                // Continue traversing
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (out.size >= 36) return
                    walkJson(node.opt(k), out, meta)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= 36) return
                    walkJson(node.opt(i), out, meta)
                }
            }
        }
    }

    private fun extractText(obj: JSONObject?): String? {
        if (obj == null) return null
        obj.optString("simpleText").takeIf { it.isNotBlank() }?.let { return it }
        val runs = obj.optJSONArray("runs") ?: return null
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    private fun extractFirstThumb(obj: JSONObject?): String? {
        val arr = obj?.optJSONArray("thumbnails") ?: return null
        if (arr.length() == 0) return null
        val raw = arr.optJSONObject(arr.length() - 1)?.optString("url")
            ?: arr.optJSONObject(0)?.optString("url")
            ?: return null
        return if (raw.startsWith("//")) "https:$raw" else raw
    }
}
