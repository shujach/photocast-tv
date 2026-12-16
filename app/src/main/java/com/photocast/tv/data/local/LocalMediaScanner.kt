package com.photocast.tv.data.local

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import androidx.documentfile.provider.DocumentFile
import com.photocast.tv.data.db.CachedPhotoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class StorageRoot(
    val name: String,
    val path: String,
    val isRemovable: Boolean
)

object ImageExtensions {
    val SUPPORTED = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "gif")
    const val MIN_SLIDESHOW_DIMENSION_PX = 240

    fun isImageFileName(name: String): Boolean {
        val dot = name.lastIndexOf('.')
        if (dot < 0 || dot == name.length - 1) return false
        return name.substring(dot + 1).lowercase() in SUPPORTED
    }

    fun shouldIncludeImage(name: String, byteSize: Long, minSizeBytes: Long): Boolean {
        if (!isImageFileName(name)) return false
        if (minSizeBytes <= 0L) return true
        if (byteSize > 0L && byteSize < minSizeBytes) return false
        val lower = name.lowercase()
        if (byteSize in 1L..200_000L && (
                lower == "folder.jpg" ||
                    lower == "folder.png" ||
                    lower.startsWith("albumart") ||
                    lower.startsWith("favicon.")
                )
        ) {
            return false
        }
        return true
    }

    fun isTinyRenderedImage(widthPx: Int, heightPx: Int, filterEnabled: Boolean): Boolean {
        if (!filterEnabled) return false
        return (widthPx in 1 until MIN_SLIDESHOW_DIMENSION_PX) ||
            (heightPx in 1 until MIN_SLIDESHOW_DIMENSION_PX)
    }
}

class LocalMediaScanner(private val context: Context) {

    fun getAvailableStorageRoots(): List<StorageRoot> {
        val roots = linkedMapOf<String, StorageRoot>()
        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && storageManager != null) {
            storageManager.storageVolumes.forEach { vol ->
                val dir = vol.directory
                if (dir != null && dir.exists() && dir.canRead()) {
                    val desc = vol.getDescription(context)?.takeIf { it.isNotBlank() }
                        ?: if (vol.isRemovable) "USB Drive" else "Internal Storage"
                    roots[dir.absolutePath] = StorageRoot(
                        name = desc,
                        path = dir.absolutePath,
                        isRemovable = vol.isRemovable
                    )
                }
            }
        }

        // Fallback & API 26-29 support
        val primary = Environment.getExternalStorageDirectory()
        if (primary.exists() && primary.canRead() && !roots.containsKey(primary.absolutePath)) {
            roots[primary.absolutePath] = StorageRoot(
                name = "Internal Storage",
                path = primary.absolutePath,
                isRemovable = false
            )
        }

        val storageDir = File("/storage")
        storageDir.listFiles()?.forEach { child ->
            if (child.isDirectory &&
                child.name != "emulated" &&
                child.name != "self" &&
                child.canRead() &&
                !roots.containsKey(child.absolutePath)
            ) {
                roots[child.absolutePath] = StorageRoot(
                    name = "USB / External (${child.name})",
                    path = child.absolutePath,
                    isRemovable = true
                )
            }
        }

        return roots.values.toList()
    }

    fun listChildDirectories(path: String): List<File> {
        val dir = File(path)
        if (!dir.exists() || !dir.isDirectory || !dir.canRead()) return emptyList()
        return dir.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") && it.canRead() }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    suspend fun scanLocalDirectoryRecursively(
        sourceId: Long,
        rootPath: String,
        minSizeBytes: Long = 40L * 1024L
    ): List<CachedPhotoEntity> = withContext(Dispatchers.IO) {
        val rootDir = File(rootPath)
        if (!rootDir.exists() || !rootDir.isDirectory) {
            throw IllegalStateException("Folder not found or USB disconnected: $rootPath")
        }

        val results = mutableListOf<CachedPhotoEntity>()
        val stack = ArrayDeque<File>()
        stack.addLast(rootDir)

        while (stack.isNotEmpty()) {
            val current = stack.removeFirst()
            val files = current.listFiles() ?: continue
            val folderKey = current.absolutePath
            val folderName = current.name.ifBlank { rootDir.name.ifBlank { "USB" } }

            for (entry in files) {
                if (entry.name.startsWith(".")) continue
                if (entry.isDirectory) {
                    stack.addLast(entry)
                } else if (entry.isFile &&
                    ImageExtensions.shouldIncludeImage(entry.name, entry.length(), minSizeBytes)
                ) {
                    results.add(
                        CachedPhotoEntity(
                            sourceId = sourceId,
                            folderKey = folderKey,
                            folderDisplayName = folderName,
                            uriOrPath = Uri.fromFile(entry).toString(),
                            fileName = entry.name,
                            lastModified = entry.lastModified()
                        )
                    )
                }
            }
        }
        results
    }

    suspend fun scanSafTreeRecursively(
        sourceId: Long,
        treeUriString: String,
        minSizeBytes: Long = 40L * 1024L
    ): List<CachedPhotoEntity> = withContext(Dispatchers.IO) {
        val treeUri = Uri.parse(treeUriString)
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("Cannot access selected folder URI.")

        val results = mutableListOf<CachedPhotoEntity>()
        val stack = ArrayDeque<Pair<DocumentFile, String>>()
        val rootName = rootDoc.name ?: "Folder"
        stack.addLast(rootDoc to rootName)

        while (stack.isNotEmpty()) {
            val (currentDoc, folderPath) = stack.removeFirst()
            val folderName = currentDoc.name ?: folderPath.substringAfterLast('/')
            val children = runCatching { currentDoc.listFiles() }.getOrElse { emptyArray() }

            for (child in children) {
                val name = child.name ?: continue
                if (name.startsWith(".")) continue
                if (child.isDirectory) {
                    stack.addLast(child to "$folderPath/$name")
                } else if (child.isFile &&
                    ImageExtensions.shouldIncludeImage(name, child.length(), minSizeBytes)
                ) {
                    results.add(
                        CachedPhotoEntity(
                            sourceId = sourceId,
                            folderKey = "saf://$sourceId/$folderPath",
                            folderDisplayName = folderName,
                            uriOrPath = child.uri.toString(),
                            fileName = name,
                            lastModified = child.lastModified()
                        )
                    )
                }
            }
        }
        results
    }
}
