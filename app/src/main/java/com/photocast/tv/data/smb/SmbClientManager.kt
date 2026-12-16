package com.photocast.tv.data.smb

import android.net.Uri
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.photocast.tv.data.db.CachedPhotoEntity
import com.photocast.tv.data.db.PhotoSourceDao
import com.photocast.tv.data.db.PhotoSourceEntity
import com.photocast.tv.data.local.ImageExtensions
import com.photocast.tv.data.prefs.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okio.Buffer
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class SmbTestResult(
    val success: Boolean,
    val message: String,
    val sampleFolders: List<String> = emptyList(),
    val immediateFileCount: Int = 0
)

class SmbClientManager(
    private val sourceDao: PhotoSourceDao,
    private val settingsRepository: SettingsRepository
) {
    private val fetchConfig: SmbConfig = SmbConfig.builder()
        .withTimeout(15, TimeUnit.SECONDS)
        .withSoTimeout(20, TimeUnit.SECONDS)
        .withReadBufferSize(262144)
        .build()

    private val scanConfig: SmbConfig = SmbConfig.builder()
        .withTimeout(60, TimeUnit.SECONDS)
        .withSoTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun createAuthContext(username: String, password: String, domain: String): AuthenticationContext {
        return if (username.isBlank()) {
            AuthenticationContext.guest()
        } else {
            AuthenticationContext(username.trim(), password.toCharArray(), domain.trim())
        }
    }

    private fun normalizeSubPath(subPath: String): String {
        return subPath.trim().replace('/', '\\').trim('\\')
    }

    suspend fun testConnection(
        host: String,
        share: String,
        subPath: String,
        username: String,
        password: String,
        domain: String
    ): SmbTestResult = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        val cleanShare = share.trim().trimStart('\\', '/')
        val cleanSub = normalizeSubPath(subPath)

        if (cleanHost.isBlank() || cleanShare.isBlank()) {
            return@withContext SmbTestResult(false, "PC IP/Hostname and Share Name are required.")
        }

        val client = SMBClient(scanConfig)
        try {
            client.connect(cleanHost).use { connection ->
                val auth = createAuthContext(username, password, domain)
                connection.authenticate(auth).use { session ->
                    val diskShare = session.connectShare(cleanShare) as? DiskShare
                        ?: return@withContext SmbTestResult(false, "'$cleanShare' is not a shared folder.")

                    diskShare.use { ds ->
                        val items = ds.list(cleanSub)
                        val folders = mutableListOf<String>()
                        var imageCount = 0
                        for (item in items) {
                            val name = item.fileName
                            if (name == "." || name == ".." || name.startsWith(".")) continue
                            val isDir = EnumWithValue.EnumUtils.isSet(
                                item.fileAttributes,
                                FileAttributes.FILE_ATTRIBUTE_DIRECTORY
                            )
                            if (isDir) {
                                folders.add(name)
                            } else if (ImageExtensions.isImageFileName(name)) {
                                imageCount++
                            }
                        }
                        val folderText = if (folders.isNotEmpty()) "${folders.size} subfolders" else "no subfolders"
                        SmbTestResult(
                            success = true,
                            message = "Connected! Found $imageCount photos here and $folderText.",
                            sampleFolders = folders.sorted(),
                            immediateFileCount = imageCount
                        )
                    }
                }
            }
        } catch (e: Exception) {
            SmbTestResult(
                success = false,
                message = e.message ?: "Unable to connect to $cleanHost/$cleanShare"
            )
        } finally {
            runCatching { client.close() }
        }
    }

    suspend fun listSubfolders(
        host: String,
        share: String,
        subPath: String,
        username: String,
        password: String,
        domain: String
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val client = SMBClient(scanConfig)
            try {
                client.connect(host.trim()).use { connection ->
                    val auth = createAuthContext(username, password, domain)
                    connection.authenticate(auth).use { session ->
                        val ds = session.connectShare(share.trim().trimStart('\\', '/')) as? DiskShare
                            ?: error("Not a disk share")
                        ds.use { shareHandle ->
                            shareHandle.list(normalizeSubPath(subPath))
                                .filter { item ->
                                    val name = item.fileName
                                    name != "." && name != ".." && !name.startsWith(".") &&
                                        EnumWithValue.EnumUtils.isSet(
                                            item.fileAttributes,
                                            FileAttributes.FILE_ATTRIBUTE_DIRECTORY
                                        )
                                }
                                .map { it.fileName }
                                .sortedBy { it.lowercase() }
                        }
                    }
                }
            } finally {
                runCatching { client.close() }
            }
        }
    }

    suspend fun scanSourceRecursively(source: PhotoSourceEntity): List<CachedPhotoEntity> =
        withContext(Dispatchers.IO) {
            val password = settingsRepository.getSmbPassword(source.id)
            val minSizeBytes = settingsRepository.settingsFlow.first().minPhotoSizeKb.coerceAtLeast(0) * 1024L
            val client = SMBClient(scanConfig)
            try {
                client.connect(source.smbHost.trim()).use { connection ->
                    val auth = createAuthContext(source.smbUsername, password, source.smbDomain)
                    connection.authenticate(auth).use { session ->
                        val ds = session.connectShare(source.smbShare.trim()) as? DiskShare
                            ?: throw IllegalStateException("Share '${source.smbShare}' is not a folder share.")

                        ds.use { diskShare ->
                            val results = mutableListOf<CachedPhotoEntity>()
                            val rootSub = normalizeSubPath(source.smbSubPath)
                            val stack = ArrayDeque<String>()
                            stack.addLast(rootSub)

                            while (stack.isNotEmpty()) {
                                val currentSub = stack.removeFirst()
                                val items = runCatching { diskShare.list(currentSub) }.getOrNull() ?: continue
                                val folderDisplay = currentSub.substringAfterLast('\\')
                                    .ifBlank { source.smbShare }
                                val folderKey = "smb://${source.id}/${source.smbShare}/$currentSub"

                                for (item in items) {
                                    val name = item.fileName
                                    if (name == "." || name == ".." || name.startsWith(".") ||
                                        name.startsWith("$") ||
                                        name.equals("System Volume Information", ignoreCase = true)
                                    ) continue
                                    val childRel = if (currentSub.isEmpty()) name else "$currentSub\\$name"
                                    val isDir = EnumWithValue.EnumUtils.isSet(
                                        item.fileAttributes,
                                        FileAttributes.FILE_ATTRIBUTE_DIRECTORY
                                    )
                                    if (isDir) {
                                        stack.addLast(childRel)
                                    } else if (ImageExtensions.shouldIncludeImage(name, item.endOfFile, minSizeBytes)) {
                                        results.add(
                                            CachedPhotoEntity(
                                                sourceId = source.id,
                                                folderKey = folderKey,
                                                folderDisplayName = folderDisplay,
                                                uriOrPath = buildSmbUri(source.id, childRel),
                                                fileName = name,
                                                lastModified = item.changeTime?.toEpochMillis() ?: 0L
                                            )
                                        )
                                    }
                                }
                            }
                            results
                        }
                    }
                }
            } finally {
                runCatching { client.close() }
            }
        }

    fun openPhotoBytes(smbUri: Uri): ByteArray {
        val queryId = smbUri.getQueryParameter("id")?.toLongOrNull()
        val queryPath = smbUri.getQueryParameter("path")

        val sourceId = queryId ?: smbUri.host?.toLongOrNull()
            ?: throw IllegalArgumentException("Invalid SMB photo URI: $smbUri")
        val relativePath = (queryPath ?: (smbUri.path ?: "").trimStart('/'))
            .replace('/', '\\')
            .trimStart('\\')

        val source = kotlinx.coroutines.runBlocking { sourceDao.getById(sourceId) }
            ?: throw IllegalStateException("Photo source #$sourceId removed")
        val password = settingsRepository.getSmbPassword(sourceId)

        val client = SMBClient(fetchConfig)
        try {
            client.connect(source.smbHost.trim()).use { connection ->
                val auth = createAuthContext(source.smbUsername, password, source.smbDomain)
                connection.authenticate(auth).use { session ->
                    val ds = session.connectShare(source.smbShare.trim()) as? DiskShare
                        ?: throw IllegalStateException("Unable to open share ${source.smbShare}")
                    ds.use { diskShare ->
                        val smbFile = diskShare.openFile(
                            relativePath,
                            EnumSet.of(
                                AccessMask.FILE_READ_DATA,
                                AccessMask.FILE_READ_ATTRIBUTES,
                                AccessMask.SYNCHRONIZE
                            ),
                            null,
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OPEN,
                            EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
                        )
                        smbFile.use { file ->
                            file.inputStream.use { stream ->
                                val out = java.io.ByteArrayOutputStream()
                                val buf = ByteArray(64 * 1024)
                                var chunkCount = 0
                                while (true) {
                                    val n = stream.read(buf)
                                    if (n <= 0) break
                                    out.write(buf, 0, n)
                                    chunkCount++
                                    // Brief yield every 512 KB so background YouTube audio doesn't starve on 2.4 GHz Wi-Fi
                                    if (chunkCount % 8 == 0) {
                                        try { Thread.sleep(2) } catch (_: InterruptedException) {}
                                    }
                                }
                                return out.toByteArray()
                            }
                        }
                    }
                }
            }
        } finally {
            runCatching { client.close() }
        }
    }

    companion object {
        const val SMB_SCHEME = "photocast-smb"

        fun buildSmbUri(sourceId: Long, windowsRelativePath: String): String {
            val slashPath = windowsRelativePath.replace('\\', '/').trimStart('/')
            return Uri.Builder()
                .scheme(SMB_SCHEME)
                .authority("source")
                .appendQueryParameter("id", sourceId.toString())
                .appendQueryParameter("path", slashPath)
                .build()
                .toString()
        }
    }
}

class SmbCoilFetcher(
    private val uri: Uri,
    private val context: android.content.Context,
    private val smbClientManager: SmbClientManager
) : Fetcher {

    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val bytes = smbClientManager.openPhotoBytes(uri)
        val buffer = Buffer().write(bytes)
        SourceResult(
            source = ImageSource(buffer, context),
            mimeType = null,
            dataSource = DataSource.NETWORK
        )
    }

    class Factory(
        private val context: android.content.Context,
        private val smbClientManager: SmbClientManager
    ) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            if (data.scheme != SmbClientManager.SMB_SCHEME) return null
            return SmbCoilFetcher(data, context, smbClientManager)
        }
    }
}
