package com.photocast.tv.data.photos

import com.photocast.tv.data.db.CachedPhotoEntity
import com.photocast.tv.data.db.PlayMode
import kotlin.random.Random

class SlideshowEngine(
    private val random: Random = Random.Default
) {
    private var pool: List<CachedPhotoEntity> = emptyList()
    private var mode: PlayMode = PlayMode.RANDOM_MIX

    // History for back/forward remote navigation
    private val backStack = ArrayDeque<CachedPhotoEntity>()
    private val forwardStack = ArrayDeque<CachedPhotoEntity>()
    var currentPhoto: CachedPhotoEntity? = null
        private set

    // Sequential state
    private var sequentialIndex = 0

    // Shuffle state
    private var shuffleDeck: MutableList<CachedPhotoEntity> = mutableListOf()
    private var shuffleCursor = 0

    // Random Mix state: per-folder shuffled queues & cached folder index for O(1) lookup on 30k+ libraries
    private val folderBuckets = linkedMapOf<String, MutableList<CachedPhotoEntity>>()
    private var folderMap: Map<String, List<CachedPhotoEntity>> = emptyMap()
    private var queuedNext: CachedPhotoEntity? = null

    fun updateLibrary(photos: List<CachedPhotoEntity>, playMode: PlayMode) {
        val poolChanged = photos.size != pool.size ||
            photos.firstOrNull()?.uriOrPath != pool.firstOrNull()?.uriOrPath ||
            photos.lastOrNull()?.uriOrPath != pool.lastOrNull()?.uriOrPath
        val modeChanged = playMode != mode

        if (!poolChanged && !modeChanged) return

        pool = photos
        mode = playMode
        resetPlaybackState(keepCurrent = currentPhoto != null && photos.any { it.uriOrPath == currentPhoto?.uriOrPath })
    }

    fun setPlayMode(playMode: PlayMode) {
        if (playMode == mode) return
        mode = playMode
        resetPlaybackState(keepCurrent = currentPhoto != null)
    }

    private fun resetPlaybackState(keepCurrent: Boolean) {
        forwardStack.clear()
        queuedNext = null
        sequentialIndex = 0
        shuffleDeck.clear()
        shuffleCursor = 0
        folderBuckets.clear()

        if (pool.isEmpty()) {
            currentPhoto = null
            backStack.clear()
            return
        }

        if (!keepCurrent) {
            currentPhoto = null
            backStack.clear()
        }

        when (mode) {
            PlayMode.SEQUENTIAL -> {
                val sorted = pool.sortedWith(compareBy({ it.folderKey.lowercase() }, { it.fileName.lowercase() }))
                pool = sorted
                val curIdx = currentPhoto?.let { cur -> pool.indexOfFirst { it.uriOrPath == cur.uriOrPath } } ?: -1
                sequentialIndex = if (curIdx >= 0) (curIdx + 1) % pool.size else 0
            }
            PlayMode.SHUFFLE -> {
                refillShuffleDeck(avoidFirstUri = currentPhoto?.uriOrPath)
            }
            PlayMode.RANDOM_MIX -> {
                rebuildFolderBuckets()
            }
        }
    }

    private fun refillShuffleDeck(avoidFirstUri: String?) {
        shuffleDeck = pool.shuffled(random).toMutableList()
        if (shuffleDeck.size > 1 && avoidFirstUri != null && shuffleDeck.first().uriOrPath == avoidFirstUri) {
            val swapIdx = random.nextInt(1, shuffleDeck.size)
            val tmp = shuffleDeck[0]
            shuffleDeck[0] = shuffleDeck[swapIdx]
            shuffleDeck[swapIdx] = tmp
        }
        shuffleCursor = 0
    }

    private fun rebuildFolderBuckets() {
        folderBuckets.clear()
        val grouped = pool.groupBy { it.folderKey }
        folderMap = grouped
        grouped.forEach { (folder, items) ->
            folderBuckets[folder] = items.shuffled(random).toMutableList()
        }
    }

    fun next(): CachedPhotoEntity? {
        if (pool.isEmpty()) {
            currentPhoto = null
            return null
        }

        currentPhoto?.let { cur ->
            backStack.addLast(cur)
            while (backStack.size > MAX_BACK_HISTORY) {
                backStack.removeFirst()
            }
        }

        val chosen = when {
            forwardStack.isNotEmpty() -> forwardStack.removeLast()
            queuedNext != null -> queuedNext!!.also { queuedNext = null }
            else -> generateNextInternal()
        }

        currentPhoto = chosen
        return chosen
    }

    fun previous(): CachedPhotoEntity? {
        if (backStack.isEmpty()) return currentPhoto
        currentPhoto?.let { forwardStack.addLast(it) }
        val prev = backStack.removeLast()
        currentPhoto = prev
        return prev
    }

    /**
     * Peek upcoming photo for coil preloading without advancing playback cursor.
     */
    fun peekUpcoming(): CachedPhotoEntity? {
        if (pool.isEmpty()) return null
        if (forwardStack.isNotEmpty()) return forwardStack.last()
        if (queuedNext == null) {
            queuedNext = generateNextInternal()
        }
        return queuedNext
    }

    private fun generateNextInternal(): CachedPhotoEntity {
        if (pool.size == 1) return pool[0]

        return when (mode) {
            PlayMode.SEQUENTIAL -> {
                val item = pool[sequentialIndex % pool.size]
                sequentialIndex = (sequentialIndex + 1) % pool.size
                item
            }
            PlayMode.SHUFFLE -> {
                if (shuffleCursor >= shuffleDeck.size) {
                    refillShuffleDeck(avoidFirstUri = currentPhoto?.uriOrPath)
                }
                shuffleDeck[shuffleCursor++]
            }
            PlayMode.RANDOM_MIX -> pickRandomMix()
        }
    }

    private fun pickRandomMix(): CachedPhotoEntity {
        if (folderBuckets.isEmpty()) {
            rebuildFolderBuckets()
        }

        val allKeys = folderBuckets.keys.toList()
        val curFolder = currentPhoto?.folderKey
        val candidateKeys = if (allKeys.size > 1 && curFolder != null) {
            // Only avoid repeating a folder back-to-back if that folder has just 1 photo.
            val curBucketSize = folderMap[curFolder]?.size ?: 0
            if (curBucketSize <= 1) allKeys.filter { it != curFolder } else allKeys
        } else {
            allKeys
        }

        val chosenFolderKey = candidateKeys[random.nextInt(candidateKeys.size)]
        val folderItems = folderMap[chosenFolderKey].orEmpty()
        val bucket = folderBuckets[chosenFolderKey]
            ?: folderItems.shuffled(random).toMutableList()

        if (bucket.isEmpty() && folderItems.isNotEmpty()) {
            bucket.addAll(folderItems.shuffled(random))
        }

        val idx = bucket.indexOfFirst { it.uriOrPath != currentPhoto?.uriOrPath }
            .takeIf { it >= 0 } ?: 0
        val chosen = bucket.removeAt(idx)

        if (bucket.isEmpty() && folderItems.isNotEmpty()) {
            val refilled = folderItems.shuffled(random).toMutableList()
            if (refilled.size > 1 && refilled.first().uriOrPath == chosen.uriOrPath) {
                val swapIdx = random.nextInt(1, refilled.size)
                val tmp = refilled[0]
                refilled[0] = refilled[swapIdx]
                refilled[swapIdx] = tmp
            }
            folderBuckets[chosenFolderKey] = refilled
        }
        return chosen
    }

    companion object {
        private const val MAX_BACK_HISTORY = 50
    }
}
