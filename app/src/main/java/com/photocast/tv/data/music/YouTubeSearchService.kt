package com.photocast.tv.data.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class YouTubeSearchResult(
    val title: String,
    val channelTitle: String,
    val videoId: String?,
    val playlistId: String?,
    val isPlaylist: Boolean,
    val thumbnailUrl: String,
    val url: String
)

class YouTubeSearchService {

    suspend fun search(query: String, apiKey: String): Result<List<YouTubeSearchResult>> {
        if (apiKey.isNotBlank()) {
            val apiRes = searchWithApiKey(query, apiKey)
            if (apiRes.isSuccess && !apiRes.getOrNull().isNullOrEmpty()) {
                return apiRes
            }
        }
        return searchWithoutApiKey(query)
    }

    suspend fun searchWithoutApiKey(query: String): Result<List<YouTubeSearchResult>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encodedQ = URLEncoder.encode(query.trim(), "UTF-8")
                val cookies = YouTubeHtmlParser.getYouTubeCookies()
                val html = YouTubeHtmlParser.fetchHtml(
                    "https://www.youtube.com/results?search_query=$encodedQ",
                    cookies
                ) ?: throw IllegalStateException("Unable to reach YouTube search")
                YouTubeHtmlParser.parseItemsFromHtml(html, maxItems = 20)
            }
        }

    suspend fun searchWithApiKey(query: String, apiKey: String): Result<List<YouTubeSearchResult>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encodedQ = URLEncoder.encode(query.trim(), "UTF-8")
                val encodedKey = URLEncoder.encode(apiKey.trim(), "UTF-8")
                val endpoint =
                    "https://www.googleapis.com/youtube/v3/search?part=snippet&maxResults=16&type=video,playlist&q=$encodedQ&key=$encodedKey"

                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    requestMethod = "GET"
                }

                val code = conn.responseCode
                val body = if (code in 200..299) {
                    conn.inputStream.bufferedReader().readText()
                } else {
                    val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                    throw IllegalStateException("YouTube API error ($code): ${err.take(180)}")
                }

                val json = JSONObject(body)
                val items = json.optJSONArray("items") ?: return@runCatching emptyList()
                val results = mutableListOf<YouTubeSearchResult>()

                for (i in 0 until items.length()) {
                    val item = items.getJSONObject(i)
                    val idObj = item.getJSONObject("id")
                    val kind = idObj.optString("kind")
                    val videoId = idObj.optString("videoId").takeIf { it.isNotBlank() }
                    val playlistId = idObj.optString("playlistId").takeIf { it.isNotBlank() }
                    val snippet = item.getJSONObject("snippet")
                    val title = snippet.optString("title")
                    val channel = snippet.optString("channelTitle")
                    val thumb = snippet.optJSONObject("thumbnails")
                        ?.optJSONObject("medium")
                        ?.optString("url")
                        .orEmpty()

                    val isPlaylist = kind.contains("playlist") || (playlistId != null && videoId == null)
                    val url = when {
                        playlistId != null -> "https://www.youtube.com/playlist?list=$playlistId"
                        videoId != null -> "https://www.youtube.com/watch?v=$videoId"
                        else -> continue
                    }

                    results.add(
                        YouTubeSearchResult(
                            title = decodeHtmlEntities(title),
                            channelTitle = channel,
                            videoId = videoId,
                            playlistId = playlistId,
                            isPlaylist = isPlaylist,
                            thumbnailUrl = thumb,
                            url = url
                        )
                    )
                }
                results
            }
        }

    private fun decodeHtmlEntities(text: String): String {
        return text
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }
}
