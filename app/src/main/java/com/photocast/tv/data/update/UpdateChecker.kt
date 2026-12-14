package com.photocast.tv.data.update

import com.photocast.tv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val isNewerThanCurrent: Boolean
)

class UpdateChecker {
    suspend fun checkLatestRelease(repoSlug: String): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanSlug = repoSlug.trim().trim('/')
            require(cleanSlug.contains("/")) { "Enter GitHub repo as username/repo-name" }
            val apiUrl = "https://api.github.com/repos/$cleanSlug/releases/latest"
            val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("GitHub returned HTTP $code")
            }
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val tag = json.optString("tag_name", "v1.0.0")
            val body = json.optString("body", "")
            val assets = json.optJSONArray("assets")
            var apkUrl = "https://github.com/$cleanSlug/releases/latest/download/PhotoCastTV.apk"
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", apkUrl)
                        break
                    }
                }
            }
            val current = BuildConfig.VERSION_NAME
            val cleanTag = tag.removePrefix("v")
            ReleaseInfo(
                tagName = tag,
                releaseNotes = body.take(300),
                apkDownloadUrl = apkUrl,
                isNewerThanCurrent = cleanTag != current && cleanTag.isNotBlank()
            )
        }
    }
}
