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

    // Random Mix state: per-folder shuffled queues + recent exclusion ring buffer
    private val folderBuckets = linkedMapOf<String, MutableList<CachedPhotoEntity>>()
    private val recentHistory = ArrayDeque<String>()

    fun updateLibrary(photos: List<CachedPhotoEntity>, playMode: PlayMode) {
        val poolChanged = photos.size != pool.size || photos.map { it.uriOrPath } != pool.map { it.uriOrPath }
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
        sequentialIndex = 0
        shuffleDeck.clear()
        shuffleCursor = 0
        folderBuckets.clear()

        if (pool.isEmpty()) {
            currentPhoto = null
            backStack.clear()
            recentHistory.clear()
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
        pool.groupBy { it.folderKey }.forEach { (folder, items) ->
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

        val chosen = if (forwardStack.isNotEmpty()) {
            forwardStack.removeLast()
        } else {
            generateNextInternal()
        }

        currentPhoto = chosen
        recordRecent(chosen.uriOrPath)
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
        return when (mode) {
            PlayMode.SEQUENTIAL -> pool.getOrNull(sequentialIndex % pool.size)
            PlayMode.SHUFFLE -> shuffleDeck.getOrNull(shuffleCursor)
            PlayMode.RANDOM_MIX -> null
        }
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

        val recentSet = recentHistory.toHashSet()
        // Prefer folders that have at least one photo not in the recent history window.
        val eligibleFolders = folderBuckets.keys.filter { key ->
            folderBuckets[key]?.any { it.uriOrPath !in recentSet } == true
        }

        val chosenFolderKey = if (eligibleFolders.isNotEmpty()) {
            eligibleFolders[random.nextInt(eligibleFolders.size)]
        } else {
            // Entire pool was recently visited; shrink recent window and allow any folder except current photo.
            while (recentHistory.size > 1) {
                recentHistory.removeFirst()
            }
            rebuildFolderBuckets()
            val keys = folderBuckets.keys.toList()
            keys[random.nextInt(keys.size)]
        }

        val bucket = folderBuckets[chosenFolderKey] ?: pool.filter { it.folderKey == chosenFolderKey }.shuffled(random).toMutableList()
        if (bucket.isEmpty()) {
            bucket.addAll(pool.filter { it.folderKey == chosenFolderKey }.shuffled(random))
        }

        val updatedRecentSet = recentHistory.toHashSet()
        val candidateIdx = bucket.indexOfFirst {
            it.uriOrPath !in updatedRecentSet && it.uriOrPath != currentPhoto?.uriOrPath
        }.takeIf { it >= 0 } ?: bucket.indexOfFirst { it.uriOrPath != currentPhoto?.uriOrPath }.takeIf { it >= 0 } ?: 0

        val chosen = bucket.removeAt(candidateIdx)
        if (bucket.isEmpty()) {
            folderBuckets[chosenFolderKey] = pool.filter { it.folderKey == chosenFolderKey }.shuffled(random).toMutableList()
        }
        return chosen
    }

    private fun recordRecent(uri: String) {
        if (pool.size <= 1) return
        val maxWindow = minOf(MAX_RECENT_WINDOW, maxOf(1, (pool.size * 0.6).toInt()))
        recentHistory.addLast(uri)
        while (recentHistory.size > maxWindow) {
            recentHistory.removeFirst()
        }
    }

    companion object {
        private const val MAX_BACK_HISTORY = 50
        private const val MAX_RECENT_WINDOW = 250
    }
}
