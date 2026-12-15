package com.photocast.tv.data.update

import com.photocast.tv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val versionLabel: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val updatedAt: String,
    val isNewerThanCurrent: Boolean
)

class UpdateChecker {

    private val versionRegex = Regex("""\b(\d+\.\d+\.\d+)\b""")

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
            val tag = json.optString("tag_name", "latest")
            val releaseName = json.optString("name", "")
            val body = json.optString("body", "")
            val assets = json.optJSONArray("assets")
            var apkUrl = "https://github.com/$cleanSlug/releases/latest/download/PhotoCastTV.apk"
            var updatedAt = json.optString("published_at", "")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", apkUrl)
                        updatedAt = asset.optString("updated_at", updatedAt)
                        break
                    }
                }
            }

            val parsedVersion = versionRegex.find(releaseName)?.groupValues?.getOrNull(1)
                ?: versionRegex.find(body)?.groupValues?.getOrNull(1)
                ?: versionRegex.find(tag)?.groupValues?.getOrNull(1)

            val current = BuildConfig.VERSION_NAME
            val isNewer = if (parsedVersion != null) {
                compareSemVer(parsedVersion, current) > 0
            } else {
                // Tag is "latest" without explicit semver in notes: allow user to install anytime.
                true
            }

            ReleaseInfo(
                tagName = tag,
                versionLabel = parsedVersion?.let { "v$it" } ?: tag,
                releaseNotes = body.take(300),
                apkDownloadUrl = apkUrl,
                updatedAt = updatedAt.take(10),
                isNewerThanCurrent = isNewer
            )
        }
    }

    suspend fun downloadApk(
        apkUrl: String,
        destFile: File,
        onProgress: (pct: Int, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            destFile.parentFile?.mkdirs()
            val tempFile = File(destFile.parentFile, "${destFile.name}.tmp")
            if (tempFile.exists()) tempFile.delete()

            var currentUrl = apkUrl
            var conn: HttpURLConnection? = null
            var redirects = 0
            while (redirects < 6) {
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                }
                val code = c.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = c.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirect missing Location")
                    c.disconnect()
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirects++
                } else {
                    conn = c
                    break
                }
            }

            val finalConn = conn ?: throw IllegalStateException("Too many redirects")
            try {
                val code = finalConn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Download failed (HTTP $code)")
                }
                val totalBytes = finalConn.contentLengthLong
                var downloaded = 0L
                var lastPct = -1

                finalConn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct, downloaded, totalBytes)
                                }
                            }
                        }
                    }
                }
                if (destFile.exists()) destFile.delete()
                if (!tempFile.renameTo(destFile)) {
                    tempFile.copyTo(destFile, overwrite = true)
                    tempFile.delete()
                }
                onProgress(100, downloaded, totalBytes.coerceAtLeast(downloaded))
                destFile
            } finally {
                finalConn.disconnect()
            }
        }
    }

    private fun compareSemVer(a: String, b: String): Int {
        val pa = a.split(".").map { it.toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
