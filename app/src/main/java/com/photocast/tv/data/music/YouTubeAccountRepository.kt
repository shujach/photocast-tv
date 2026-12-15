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

object YouTubeHtmlParser {

    const val DESKTOP_CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    fun fetchHtml(urlStr: String, cookies: String = ""): String? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 9_000
                readTimeout = 12_000
                setRequestProperty("User-Agent", DESKTOP_CHROME_UA)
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

    fun getYouTubeCookies(): String {
        return runCatching {
            val cm = CookieManager.getInstance()
            val www = cm.getCookie("https://www.youtube.com").orEmpty()
            val mob = cm.getCookie("https://m.youtube.com").orEmpty()
            when {
                www.length >= mob.length -> www
                else -> mob
            }
        }.getOrDefault("")
    }

    fun extractQuotedField(html: String, key: String): String? {
        val regex = Regex(""""$key"\s*:\s*"([^"]+)"""")
        return regex.find(html)?.groupValues?.getOrNull(1)
    }

    fun extractYtInitialData(html: String): String? {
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

    class AccountMeta(var name: String = "", var avatar: String = "")

    fun parseItemsFromHtml(
        html: String,
        maxItems: Int = 24,
        meta: AccountMeta = AccountMeta()
    ): List<YouTubeSearchResult> {
        val initialDataJson = extractYtInitialData(html) ?: return emptyList()
        val items = linkedMapOf<String, YouTubeSearchResult>()
        runCatching {
            val root = JSONObject(initialDataJson)
            walkJson(root, items, meta, maxItems)
        }
        return items.values.toList()
    }

    private fun walkJson(
        node: Any?,
        out: MutableMap<String, YouTubeSearchResult>,
        meta: AccountMeta,
        maxItems: Int
    ) {
        if (out.size >= maxItems) return
        when (node) {
            is JSONObject -> {
                node.optJSONObject("activeAccountHeaderRenderer")?.let { acc ->
                    extractText(acc.optJSONObject("accountName"))?.let { if (it.isNotBlank()) meta.name = it }
                    extractFirstThumb(acc.optJSONObject("accountPhoto"))?.let { if (it.isNotBlank()) meta.avatar = it }
                }
                node.optJSONObject("topbarMenuButtonRenderer")?.let { btn ->
                    extractFirstThumb(btn.optJSONObject("avatar"))?.let {
                        if (it.isNotBlank() && meta.avatar.isBlank()) meta.avatar = it
                    }
                }

                // Modern 2024-2026 YouTube lockupViewModel (used in Library, Playlists, Home, and Search)
                node.optJSONObject("lockupViewModel")?.let { lockup ->
                    val contentId = lockup.optString("contentId")
                    val contentType = lockup.optString("contentType")
                    val metaVm = lockup.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")
                    val title = metaVm?.optJSONObject("title")?.optString("content").orEmpty()
                    val subtitle = metaVm?.optJSONObject("metadata")
                        ?.optJSONObject("contentMetadataViewModel")
                        ?.optJSONArray("metadataRows")
                        ?.optJSONObject(0)
                        ?.optJSONArray("metadataParts")
                        ?.optJSONObject(0)
                        ?.optJSONObject("text")
                        ?.optString("content")
                        .orEmpty()

                    val imgObj = lockup.optJSONObject("contentImage")
                    val thumb = extractLockupThumb(imgObj)

                    if (contentId.isNotBlank() && title.isNotBlank()) {
                        val isPl = contentType.contains("PLAYLIST", ignoreCase = true) ||
                            contentId.startsWith("PL") || contentId.startsWith("RD") || contentId == "LL" || contentId == "WL"
                        if (isPl) {
                            val url = "https://www.youtube.com/playlist?list=$contentId"
                            out.putIfAbsent(
                                url,
                                YouTubeSearchResult(
                                    title = title,
                                    channelTitle = subtitle.ifBlank { "Playlist" },
                                    videoId = null,
                                    playlistId = contentId,
                                    isPlaylist = true,
                                    thumbnailUrl = thumb,
                                    url = url
                                )
                            )
                        } else if (contentId.length == 11) {
                            val url = "https://www.youtube.com/watch?v=$contentId"
                            out.putIfAbsent(
                                url,
                                YouTubeSearchResult(
                                    title = title,
                                    channelTitle = subtitle.ifBlank { "YouTube" },
                                    videoId = contentId,
                                    playlistId = null,
                                    isPlaylist = false,
                                    thumbnailUrl = thumb.ifBlank { "https://i.ytimg.com/vi/$contentId/hqdefault.jpg" },
                                    url = url
                                )
                            )
                        }
                    }
                }

                // Classic playlist renderers
                for (key in listOf("compactPlaylistRenderer", "gridPlaylistRenderer", "playlistRenderer")) {
                    node.optJSONObject(key)?.let { pl ->
                        val pid = pl.optString("playlistId")
                        val title = extractText(pl.optJSONObject("title"))
                        val thumb = extractFirstThumb(pl.optJSONObject("thumbnail"))
                            ?: extractFirstThumb(pl.optJSONArray("thumbnails")?.optJSONObject(0))
                            ?: extractFirstThumb(
                                pl.optJSONObject("thumbnailRenderer")
                                    ?.optJSONObject("playlistVideoThumbnailRenderer")
                                    ?.optJSONObject("thumbnail")
                            )
                            ?: ""
                        val count = extractText(pl.optJSONObject("videoCountText"))
                            ?: extractText(pl.optJSONObject("shortBylineText"))
                            ?: "Playlist"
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

                // Classic video renderers (Search, Home, History, Playlists)
                for (key in listOf("videoRenderer", "videoWithContextRenderer", "compactVideoRenderer", "gridVideoRenderer", "playlistVideoRenderer")) {
                    node.optJSONObject(key)?.let { vid ->
                        val videoId = vid.optString("videoId")
                        val title = extractText(vid.optJSONObject("headline"))
                            ?: extractText(vid.optJSONObject("title"))
                        val channel = extractText(vid.optJSONObject("ownerText"))
                            ?: extractText(vid.optJSONObject("shortBylineText"))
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

                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (out.size >= maxItems) return
                    walkJson(node.opt(k), out, meta, maxItems)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= maxItems) return
                    walkJson(node.opt(i), out, meta, maxItems)
                }
            }
        }
    }

    private fun extractLockupThumb(contentImage: JSONObject?): String {
        if (contentImage == null) return ""
        val sources = contentImage
            .optJSONObject("collectionThumbnailViewModel")
            ?.optJSONObject("primaryThumbnail")
            ?.optJSONObject("thumbnailViewModel")
            ?.optJSONObject("image")
            ?.optJSONArray("sources")
            ?: contentImage
                .optJSONObject("thumbnailViewModel")
                ?.optJSONObject("image")
                ?.optJSONArray("sources")
            ?: return ""
        if (sources.length() == 0) return ""
        val raw = sources.optJSONObject(sources.length() - 1)?.optString("url")
            ?: sources.optJSONObject(0)?.optString("url")
            ?: return ""
        return if (raw.startsWith("//")) "https:$raw" else raw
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

class YouTubeAccountRepository {

    suspend fun loadProfileAndLibrary(): YouTubeProfileData = withContext(Dispatchers.IO) {
        val cookies = YouTubeHtmlParser.getYouTubeCookies()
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

        val combined = linkedMapOf<String, YouTubeSearchResult>()
        val meta = YouTubeHtmlParser.AccountMeta(name = "Signed-in YouTube Account")
        var confirmedSignedIn = true

        val urls = listOf(
            "https://www.youtube.com/feed/playlists",
            "https://www.youtube.com/feed/library",
            "https://www.youtube.com/"
        )

        for (u in urls) {
            val html = YouTubeHtmlParser.fetchHtml(u, cookies) ?: continue
            if (html.contains("\"LOGGED_IN\":true")) confirmedSignedIn = true
            YouTubeHtmlParser.extractQuotedField(html, "USER_DISPLAY_NAME")?.takeIf { it.isNotBlank() }?.let {
                meta.name = it
            }
            val parsed = YouTubeHtmlParser.parseItemsFromHtml(html, maxItems = 18, meta = meta)
            parsed.forEach { combined.putIfAbsent(it.url, it) }
        }

        YouTubeProfileData(
            isSignedIn = confirmedSignedIn,
            accountName = meta.name,
            avatarUrl = meta.avatar,
            libraryItems = combined.values.take(28)
        )
    }
}
