package com.photocast.tv.data.music

import com.photocast.tv.data.db.MusicLinkEntity
import java.net.URI

data class ParsedYouTubeLink(
    val originalUrl: String,
    val videoId: String?,
    val playlistId: String?,
    val isPlaylist: Boolean,
    val thumbnailUrl: String
)

object YouTubeUrlParser {

    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
    private val EMBED_PATH_REGEX = Regex("^/(?:embed|shorts|live|v)/([A-Za-z0-9_-]{11})")

    fun parse(rawInput: String): ParsedYouTubeLink? {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return null

        // Direct 11-char video ID
        if (VIDEO_ID_REGEX.matches(trimmed)) {
            return ParsedYouTubeLink(
                originalUrl = "https://www.youtube.com/watch?v=$trimmed",
                videoId = trimmed,
                playlistId = null,
                isPlaylist = false,
                thumbnailUrl = "https://i.ytimg.com/vi/$trimmed/hqdefault.jpg"
            )
        }

        val normalized = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }

        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        val host = (uri.host ?: "").lowercase()
        if (!host.contains("youtube.com") && !host.contains("youtu.be") && !host.contains("youtube-nocookie.com")) {
            return null
        }

        val queryParams = parseQuery(uri.rawQuery)
        val path = uri.path ?: ""

        var videoId: String? = null
        val playlistId: String? = queryParams["list"]?.takeIf { it.isNotBlank() }

        if (host.contains("youtu.be")) {
            val seg = path.trimStart('/').substringBefore('/')
            if (VIDEO_ID_REGEX.matches(seg)) videoId = seg
        } else {
            val v = queryParams["v"]
            if (v != null && VIDEO_ID_REGEX.matches(v)) {
                videoId = v
            } else {
                val match = EMBED_PATH_REGEX.find(path)
                if (match != null) {
                    videoId = match.groupValues[1]
                }
            }
        }

        if (videoId == null && playlistId == null) return null

        val isPlaylist = playlistId != null && (path.contains("playlist") || videoId == null || playlistId.startsWith("PL") || playlistId.startsWith("RD") || playlistId.startsWith("OL"))
        val thumb = if (videoId != null) "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" else ""

        return ParsedYouTubeLink(
            originalUrl = normalized,
            videoId = videoId,
            playlistId = playlistId,
            isPlaylist = isPlaylist,
            thumbnailUrl = thumb
        )
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split("&")
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else {
                    val k = java.net.URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                    val v = java.net.URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                    k to v
                }
            }
            .toMap()
    }

    fun starterLinks(): List<MusicLinkEntity> = listOf(
        MusicLinkEntity(
            title = "Lofi Hip Hop Radio — Beats to Relax/Study",
            originalUrl = "https://www.youtube.com/watch?v=jfKfPfyJRdk",
            videoId = "jfKfPfyJRdk",
            isPlaylist = false,
            thumbnailUrl = "https://i.ytimg.com/vi/jfKfPfyJRdk/hqdefault.jpg",
            category = "Chill & Lofi",
            isStarter = true
        ),
        MusicLinkEntity(
            title = "Smooth Jazz & Rainy Cafe Ambience",
            originalUrl = "https://www.youtube.com/watch?v=DSGyEsJ17cI",
            videoId = "DSGyEsJ17cI",
            isPlaylist = false,
            thumbnailUrl = "https://i.ytimg.com/vi/DSGyEsJ17cI/hqdefault.jpg",
            category = "Jazz",
            isStarter = true
        ),
        MusicLinkEntity(
            title = "Peaceful Classical Piano Collection",
            originalUrl = "https://www.youtube.com/watch?v=4Tr0otuiQuU",
            videoId = "4Tr0otuiQuU",
            isPlaylist = false,
            thumbnailUrl = "https://i.ytimg.com/vi/4Tr0otuiQuU/hqdefault.jpg",
            category = "Classical",
            isStarter = true
        ),
        MusicLinkEntity(
            title = "Ambient Space & Deep Calm Music",
            originalUrl = "https://www.youtube.com/watch?v=1ZYbU82GVz4",
            videoId = "1ZYbU82GVz4",
            isPlaylist = false,
            thumbnailUrl = "https://i.ytimg.com/vi/1ZYbU82GVz4/hqdefault.jpg",
            category = "Ambient",
            isStarter = true
        ),
        MusicLinkEntity(
            title = "Acoustic Guitar Instrumental Relax",
            originalUrl = "https://www.youtube.com/watch?v=2OEL4P1Rz04",
            videoId = "2OEL4P1Rz04",
            isPlaylist = false,
            thumbnailUrl = "https://i.ytimg.com/vi/2OEL4P1Rz04/hqdefault.jpg",
            category = "Acoustic",
            isStarter = true
        )
    )
}
