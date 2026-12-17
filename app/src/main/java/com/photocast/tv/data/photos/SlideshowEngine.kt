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

    // Random Mix state: per-folder shuffled queues & weighted folder cycle for variety + mild large-folder weighting
    private val folderBuckets = linkedMapOf<String, MutableList<CachedPhotoEntity>>()
    private var folderMap: Map<String, List<CachedPhotoEntity>> = emptyMap()
    private val folderCycle = mutableListOf<String>()
    private val recentFolders = ArrayDeque<String>()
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
        folderCycle.clear()
        recentFolders.clear()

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
        folderCycle.clear()
        recentFolders.clear()
        val grouped = pool.groupBy { it.folderKey }
        folderMap = grouped
        grouped.forEach { (folder, items) ->
            folderBuckets[folder] = items.shuffled(random).toMutableList()
        }
        refillFolderCycle()
    }

    private fun refillFolderCycle() {
        val weighted = mutableListOf<String>()
        folderMap.forEach { (folder, items) ->
            // Mildly favor large folders (2x for >=100 photos, 3x for >=600 photos)
            // without letting huge folders drown out small ones.
            val weight = when {
                items.size >= 600 -> 3
                items.size >= 100 -> 2
                else -> 1
            }
            repeat(weight) { weighted.add(folder) }
        }
        folderCycle.addAll(weighted.shuffled(random))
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

        val chosen = drawNextCandidate()
        currentPhoto = chosen
        return chosen
    }

    /**
     * Advances when the current photo failed/was skipped before rendering,
     * so unshown photos never pollute backStack history.
     */
    fun markCurrentSkippedAndNext(): CachedPhotoEntity? {
        if (pool.isEmpty()) {
            currentPhoto = null
            return null
        }
        val chosen = drawNextCandidate()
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
     * Steps backward without saving an unshown/broken current photo to forwardStack.
     */
    fun discardCurrentAndPrevious(): CachedPhotoEntity? {
        if (backStack.isEmpty()) return currentPhoto
        val prev = backStack.removeLast()
        currentPhoto = prev
        return prev
    }

    private fun drawNextCandidate(): CachedPhotoEntity {
        return when {
            forwardStack.isNotEmpty() -> forwardStack.removeLast()
            queuedNext != null -> queuedNext!!.also { queuedNext = null }
            else -> generateNextInternal()
        }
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

    /**
     * Discards an upcoming candidate that failed/was too small during background preload
     * and picks the following candidate without altering currentPhoto or backStack.
     */
    fun dropQueuedUpcomingAndPeekNext(): CachedPhotoEntity? {
        if (forwardStack.isNotEmpty()) {
            forwardStack.removeLast()
        } else {
            queuedNext = null
        }
        return peekUpcoming()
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
        if (folderCycle.isEmpty()) {
            refillFolderCycle()
        }

        val curFolder = currentPhoto?.folderKey
        var pickIdx = folderCycle.indexOfFirst { it != curFolder && it !in recentFolders }
        if (pickIdx < 0) {
            pickIdx = folderCycle.indexOfFirst { it != curFolder }
        }
        if (pickIdx < 0 && folderMap.size > 1) {
            // Only curFolder entries remain at the end of this cycle; refill next cycle early to avoid back-to-back repeat
            refillFolderCycle()
            pickIdx = folderCycle.indexOfFirst { it != curFolder && it !in recentFolders }
                .takeIf { it >= 0 }
                ?: folderCycle.indexOfFirst { it != curFolder }.takeIf { it >= 0 }
                ?: 0
        } else if (pickIdx < 0) {
            pickIdx = 0
        }

        val chosenFolderKey = folderCycle.removeAt(pickIdx)
        val maxRecent = if (folderMap.size <= 1) 0 else minOf(25, (folderMap.size - 1) / 2).coerceAtLeast(1)
        if (maxRecent > 0) {
            recentFolders.addLast(chosenFolderKey)
            while (recentFolders.size > maxRecent) {
                recentFolders.removeFirst()
            }
        }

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
