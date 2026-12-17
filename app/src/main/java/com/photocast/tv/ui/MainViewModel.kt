package com.photocast.tv.ui

import android.app.Application
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import com.photocast.tv.PhotoCastApp
import com.photocast.tv.data.db.CachedPhotoEntity
import com.photocast.tv.data.db.HiddenPhotoEntity
import com.photocast.tv.data.db.MusicLinkEntity
import com.photocast.tv.data.db.PhotoSourceEntity
import com.photocast.tv.data.db.PlayMode
import com.photocast.tv.data.db.PlayerSize
import com.photocast.tv.data.db.ScaleMode
import com.photocast.tv.data.db.SourceType
import com.photocast.tv.data.db.TransitionType
import com.photocast.tv.data.local.ImageExtensions
import com.photocast.tv.data.music.YouTubeProfileData
import com.photocast.tv.data.music.YouTubeSearchResult
import com.photocast.tv.data.music.YouTubeUrlParser
import com.photocast.tv.data.prefs.AppSettings
import com.photocast.tv.data.server.CompanionCommand
import com.photocast.tv.data.smb.SmbTestResult
import com.photocast.tv.data.update.ReleaseInfo
import com.photocast.tv.service.OverlayController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class AppScreen {
    SLIDESHOW,
    SOURCES,
    MUSIC,
    COMPANION,
    SETTINGS
}

sealed class PlayerCommand {
    data class Load(val link: MusicLinkEntity) : PlayerCommand()
    data object TogglePlayPause : PlayerCommand()
    data object Play : PlayerCommand()
    data object Pause : PlayerCommand()
    data object NextTrack : PlayerCommand()
    data object PrevTrack : PlayerCommand()
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as PhotoCastApp
    private val db = app.database
    private val settingsRepo = app.settingsRepository
    private val smbManager = app.smbClientManager
    private val localScanner = app.localMediaScanner
    private val companionServer = app.companionServer
    private val searchService = app.youtubeSearchService
    private val ytAccountRepo = app.youtubeAccountRepository
    private val updateChecker = app.updateChecker

    private val engine = com.photocast.tv.data.photos.SlideshowEngine()

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val sources: StateFlow<List<PhotoSourceEntity>> = db.photoSourceDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val activePhotos: StateFlow<List<CachedPhotoEntity>> = db.cachedPhotoDao().observeActivePhotos()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val totalCachedCount: StateFlow<Int> = db.cachedPhotoDao().observeTotalCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val hiddenPhotoCount: StateFlow<Int> = db.hiddenPhotoDao().observeCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val musicLinks: StateFlow<List<MusicLinkEntity>> = db.musicLinkDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _currentScreen = MutableStateFlow(AppScreen.SLIDESHOW)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _currentPhoto = MutableStateFlow<CachedPhotoEntity?>(null)
    val currentPhoto: StateFlow<CachedPhotoEntity?> = _currentPhoto.asStateFlow()

    private val _slideRevision = MutableStateFlow(0L)
    val slideRevision: StateFlow<Long> = _slideRevision.asStateFlow()

    private val _isSlideshowPaused = MutableStateFlow(false)
    val isSlideshowPaused: StateFlow<Boolean> = _isSlideshowPaused.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scanStatus = MutableStateFlow<String?>(null)
    val scanStatus: StateFlow<String?> = _scanStatus.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _activeMusic = MutableStateFlow<MusicLinkEntity?>(null)
    val activeMusic: StateFlow<MusicLinkEntity?> = _activeMusic.asStateFlow()

    private val _isMusicPlaying = MutableStateFlow(false)
    val isMusicPlaying: StateFlow<Boolean> = _isMusicPlaying.asStateFlow()

    private val _nowPlayingTitle = MutableStateFlow<String?>(null)
    val nowPlayingTitle: StateFlow<String?> = _nowPlayingTitle.asStateFlow()

    private val _playerCommands = MutableSharedFlow<PlayerCommand>(extraBufferCapacity = 16)
    val playerCommands = _playerCommands.asSharedFlow()

    private val _sleepRemainingSec = MutableStateFlow(0)
    val sleepRemainingSec: StateFlow<Int> = _sleepRemainingSec.asStateFlow()

    private val _searchResults = MutableStateFlow<List<YouTubeSearchResult>>(emptyList())
    val searchResults: StateFlow<List<YouTubeSearchResult>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _searchError = MutableStateFlow<String?>(null)
    val searchError: StateFlow<String?> = _searchError.asStateFlow()

    private val _releaseInfo = MutableStateFlow<ReleaseInfo?>(null)
    val releaseInfo: StateFlow<ReleaseInfo?> = _releaseInfo.asStateFlow()

    private val _updateStatus = MutableStateFlow<String?>(null)
    val updateStatus: StateFlow<String?> = _updateStatus.asStateFlow()

    private val _isDownloadingUpdate = MutableStateFlow(false)
    val isDownloadingUpdate: StateFlow<Boolean> = _isDownloadingUpdate.asStateFlow()

    private val _downloadProgress = MutableStateFlow(0)
    val downloadProgress: StateFlow<Int> = _downloadProgress.asStateFlow()

    private val _ytProfile = MutableStateFlow(
        YouTubeProfileData(isSignedIn = false, accountName = "", avatarUrl = "", libraryItems = emptyList())
    )
    val ytProfile: StateFlow<YouTubeProfileData> = _ytProfile.asStateFlow()

    private val _isLoadingProfile = MutableStateFlow(false)
    val isLoadingProfile: StateFlow<Boolean> = _isLoadingProfile.asStateFlow()

    private val _categoryResults = MutableStateFlow<Map<String, List<YouTubeSearchResult>>>(emptyMap())
    val categoryResults: StateFlow<Map<String, List<YouTubeSearchResult>>> = _categoryResults.asStateFlow()

    private var timerJob: Job? = null
    private var watchdogJob: Job? = null
    private var preloadJob: Job? = null
    private var sleepJob: Job? = null
    private var startupInitialized = false
    private var isCurrentPhotoDisplayed = false
    private var isActivityInForeground = true

    init {
        companionServer.start()

        viewModelScope.launch {
            combine(activePhotos, settings) { photos, cfg ->
                photos to cfg.playMode
            }.collectLatest { (photos, mode) ->
                withContext(Dispatchers.Default) {
                    engine.updateLibrary(photos, mode)
                }
                if (_currentPhoto.value == null && photos.isNotEmpty()) {
                    advanceNextPhoto()
                } else if (photos.isEmpty()) {
                    _currentPhoto.value = null
                }
            }
        }

        viewModelScope.launch {
            settings.collectLatest { cfg ->
                if (_currentPhoto.value != null && isCurrentPhotoDisplayed) {
                    scheduleAdvanceAfterDisplay(cfg)
                }
            }
        }

        viewModelScope.launch {
            companionServer.commands.collect { cmd ->
                handleCompanionCommand(cmd)
            }
        }

        viewModelScope.launch {
            if (!startupInitialized) {
                startupInitialized = true
                val cfg = settingsRepo.settingsFlow.first()
                if (cfg.rescanOnStartup) {
                    rescanAllSources()
                }
                if (cfg.sleepTimerMinutes > 0) {
                    startSleepTimer(cfg.sleepTimerMinutes)
                }
            }
        }
    }

    fun setActivityInForeground(inForeground: Boolean) {
        isActivityInForeground = inForeground
        if (!inForeground) {
            timerJob?.cancel()
            watchdogJob?.cancel()
            preloadJob?.cancel()
        } else if (_currentScreen.value == AppScreen.SLIDESHOW && _currentPhoto.value != null && isCurrentPhotoDisplayed) {
            scheduleAdvanceAfterDisplay(settings.value)
        }
    }

    fun pauseEmbeddedMusic() {
        _playerCommands.tryEmit(PlayerCommand.Pause)
    }

    fun navigateTo(screen: AppScreen) {
        _currentScreen.value = screen
        if (screen == AppScreen.SLIDESHOW && _currentPhoto.value != null && isCurrentPhotoDisplayed) {
            scheduleAdvanceAfterDisplay(settings.value)
        } else if (screen == AppScreen.MUSIC) {
            refreshYouTubeProfile()
        }
    }

    fun refreshYouTubeProfile() {
        viewModelScope.launch {
            _isLoadingProfile.value = true
            _ytProfile.value = ytAccountRepo.loadProfileAndLibrary()
            _isLoadingProfile.value = false
        }
    }

    fun showToast(message: String) {
        viewModelScope.launch {
            _toastMessage.value = message
            delay(3200)
            if (_toastMessage.value == message) {
                _toastMessage.value = null
            }
        }
    }

    private fun scheduleAdvanceAfterDisplay(cfg: AppSettings) {
        timerJob?.cancel()
        if (!isActivityInForeground) return
        timerJob = viewModelScope.launch {
            delay(cfg.slideDurationSeconds.coerceAtLeast(3) * 1000L)
            if (isActivityInForeground &&
                !_isSlideshowPaused.value &&
                _currentScreen.value == AppScreen.SLIDESHOW &&
                activePhotos.value.isNotEmpty()
            ) {
                advanceNextPhoto()
            }
        }
    }

    private fun startLoadWatchdog() {
        watchdogJob?.cancel()
        if (!isActivityInForeground) return
        watchdogJob = viewModelScope.launch {
            delay(22_000L)
            if (isActivityInForeground &&
                !isCurrentPhotoDisplayed &&
                !_isSlideshowPaused.value &&
                _currentScreen.value == AppScreen.SLIDESHOW &&
                activePhotos.value.isNotEmpty()
            ) {
                skipUnshownAndAdvanceNext()
            }
        }
    }

    fun onCurrentPhotoDisplayed() {
        if (isCurrentPhotoDisplayed) return
        isCurrentPhotoDisplayed = true
        watchdogJob?.cancel()
        preloadJob?.cancel()
        if (!isActivityInForeground) return
        val cfg = settings.value
        val preloadDelayMs = if (_isMusicPlaying.value) 800L else 350L
        preloadJob = viewModelScope.launch {
            delay(preloadDelayMs)
            if (isActivityInForeground && isCurrentPhotoDisplayed && _currentScreen.value == AppScreen.SLIDESHOW) {
                preloadUpcomingPhoto(cfg.minPhotoSizeKb > 0)
            }
        }
        scheduleAdvanceAfterDisplay(cfg)
    }

    fun advanceNextPhoto() {
        isCurrentPhotoDisplayed = false
        timerJob?.cancel()
        preloadJob?.cancel()
        val next = engine.next()
        _slideRevision.value++
        _currentPhoto.value = next
        if (next != null) startLoadWatchdog()
    }

    fun skipUnshownAndAdvanceNext() {
        isCurrentPhotoDisplayed = false
        timerJob?.cancel()
        preloadJob?.cancel()
        val next = engine.markCurrentSkippedAndNext()
        _slideRevision.value++
        _currentPhoto.value = next
        if (next != null) startLoadWatchdog()
    }

    fun goPreviousPhoto() {
        isCurrentPhotoDisplayed = false
        timerJob?.cancel()
        preloadJob?.cancel()
        val prev = engine.previous()
        _slideRevision.value++
        _currentPhoto.value = prev
        if (prev != null) startLoadWatchdog()
    }

    fun toggleSlideshowPause() {
        val nextPaused = !_isSlideshowPaused.value
        _isSlideshowPaused.value = nextPaused
        if (!nextPaused && _currentPhoto.value != null && isCurrentPhotoDisplayed) {
            scheduleAdvanceAfterDisplay(settings.value)
        }
        showToast(if (nextPaused) "Slideshow Paused" else "Slideshow Resumed")
    }

    fun hideCurrentPhoto() {
        val photo = _currentPhoto.value ?: return
        viewModelScope.launch {
            db.hiddenPhotoDao().hide(HiddenPhotoEntity(photo.uriOrPath))
            showToast("Hidden: ${photo.fileName}")
            advanceNextPhoto()
        }
    }

    fun clearHiddenPhotos() {
        viewModelScope.launch {
            db.hiddenPhotoDao().clearAll()
            showToast("All hidden photos restored")
        }
    }

    private suspend fun preloadUpcomingPhoto(filterTiny: Boolean) {
        var candidate = engine.peekUpcoming()
        var attempts = 0
        while (candidate != null && attempts < 4) {
            val req = ImageRequest.Builder(app)
                .data(Uri.parse(candidate.uriOrPath))
                .size(1920, 1080)
                .precision(Precision.INEXACT)
                .build()
            val result = withTimeoutOrNull(16_000L) {
                app.imageLoader.execute(req)
            } as? SuccessResult
            if (result != null) {
                val bmp = (result.drawable as? BitmapDrawable)?.bitmap
                val w = bmp?.width ?: result.drawable.intrinsicWidth
                val h = bmp?.height ?: result.drawable.intrinsicHeight
                if (!ImageExtensions.isTinyRenderedImage(w, h, filterTiny)) {
                    return
                }
            }
            attempts++
            candidate = engine.dropQueuedUpcomingAndPeekNext()
        }
    }

    // --- Settings mutators ---
    fun setPlayMode(mode: PlayMode) = viewModelScope.launch {
        settingsRepo.setPlayMode(mode)
        showToast("Play Mode: ${mode.label}")
    }

    fun cyclePlayMode() {
        val modes = PlayMode.entries
        val next = modes[(settings.value.playMode.ordinal + 1) % modes.size]
        setPlayMode(next)
    }

    fun setTransitionType(type: TransitionType) = viewModelScope.launch {
        settingsRepo.setTransitionType(type)
        showToast("Transition: ${type.label}")
    }

    fun setSlideDuration(seconds: Int) = viewModelScope.launch {
        settingsRepo.setSlideDuration(seconds)
        showToast("Photo time: ${formatDuration(seconds)}")
    }

    fun setScaleMode(mode: ScaleMode) = viewModelScope.launch {
        settingsRepo.setScaleMode(mode)
    }

    fun toggleScaleMode() {
        val next = if (settings.value.scaleMode == ScaleMode.FIT) ScaleMode.FILL else ScaleMode.FIT
        setScaleMode(next)
        showToast("Display: ${next.label}")
    }

    fun setAmbientBlur(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAmbientBlur(enabled) }
    fun setShowClock(enabled: Boolean) = viewModelScope.launch { settingsRepo.setShowClock(enabled) }
    fun setShowFilename(enabled: Boolean) = viewModelScope.launch { settingsRepo.setShowFilename(enabled) }
    fun setShowMusicOverlay(enabled: Boolean) = viewModelScope.launch { settingsRepo.setShowMusicOverlay(enabled) }
    fun setRescanOnStartup(enabled: Boolean) = viewModelScope.launch { settingsRepo.setRescanOnStartup(enabled) }
    fun setMinPhotoSizeKb(kb: Int) = viewModelScope.launch {
        settingsRepo.setMinPhotoSizeKb(kb)
        val label = if (kb <= 0) "Off" else "$kb KB"
        showToast("Icon filter: $label (Rescan Sources to update)")
    }
    fun setAutoStartOnBoot(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAutoStartOnBoot(enabled) }
    fun setNightDimEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepo.setNightDimEnabled(enabled) }
    fun setNightDimHours(startHour: Int, endHour: Int) = viewModelScope.launch {
        settingsRepo.setNightDimHours(startHour, endHour)
    }
    fun setNightDimStrength(percent: Int) = viewModelScope.launch { settingsRepo.setNightDimStrength(percent) }

    fun setPlayerVisible(visible: Boolean) = viewModelScope.launch {
        settingsRepo.setPlayerVisible(visible)
    }

    fun movePlayerCorner() = viewModelScope.launch {
        val nextCorner = settings.value.playerCorner.next()
        settingsRepo.setPlayerCorner(nextCorner)
        settingsRepo.setPlayerVisible(true)
        showToast("Player moved: ${nextCorner.label}")
    }

    fun setPlayerSize(size: PlayerSize) = viewModelScope.launch {
        settingsRepo.setPlayerSize(size)
        showToast("Player size: ${size.label}")
    }

    fun cyclePlayerSize() = viewModelScope.launch {
        val next = settings.value.playerSize.next()
        settingsRepo.setPlayerSize(next)
        showToast("Player size: ${next.label}")
    }

    fun startSleepTimer(minutes: Int) {
        viewModelScope.launch { settingsRepo.setSleepTimerMinutes(minutes) }
        sleepJob?.cancel()
        if (minutes <= 0) {
            _sleepRemainingSec.value = 0
            showToast("Sleep timer off")
            return
        }
        _sleepRemainingSec.value = minutes * 60
        showToast("Sleep timer set for $minutes min")
        sleepJob = viewModelScope.launch {
            while (_sleepRemainingSec.value > 0 && isActive) {
                delay(1000L)
                _sleepRemainingSec.value = (_sleepRemainingSec.value - 1).coerceAtLeast(0)
            }
            if (_sleepRemainingSec.value == 0 && isActive) {
                _isSlideshowPaused.value = true
                _playerCommands.tryEmit(PlayerCommand.Pause)
                settingsRepo.setSleepTimerMinutes(0)
                showToast("Sleep timer finished — paused")
            }
        }
    }

    // --- Photo Sources & Scanning ---
    fun getLocalStorageRoots() = localScanner.getAvailableStorageRoots()
    fun listLocalSubdirs(path: String) = localScanner.listChildDirectories(path)

    fun addLocalOrUsbSource(name: String, folderPath: String) {
        viewModelScope.launch {
            val id = db.photoSourceDao().insert(
                PhotoSourceEntity(
                    name = name.ifBlank { folderPath.substringAfterLast('/').ifBlank { "USB / Local" } },
                    type = SourceType.LOCAL_USB,
                    location = folderPath,
                    isEnabled = true
                )
            )
            rescanSource(id)
        }
    }

    fun addSafSource(name: String, uriString: String) {
        viewModelScope.launch {
            val id = db.photoSourceDao().insert(
                PhotoSourceEntity(
                    name = name.ifBlank { "External Folder" },
                    type = SourceType.SAF_URI,
                    location = uriString,
                    isEnabled = true
                )
            )
            rescanSource(id)
        }
    }

    suspend fun testSmbConnection(
        host: String,
        share: String,
        subPath: String,
        username: String,
        password: String,
        domain: String
    ): SmbTestResult = smbManager.testConnection(host, share, subPath, username, password, domain)

    suspend fun listSmbSubfolders(
        host: String,
        share: String,
        subPath: String,
        username: String,
        password: String,
        domain: String
    ): Result<List<String>> = smbManager.listSubfolders(host, share, subPath, username, password, domain)

    fun addSmbSource(
        name: String,
        host: String,
        share: String,
        subPath: String,
        username: String,
        password: String,
        domain: String
    ) {
        viewModelScope.launch {
            val cleanHost = host.trim()
            val cleanShare = share.trim().trimStart('\\', '/')
            val cleanSub = subPath.trim().trim('\\', '/')
            val displayLocation = buildString {
                append("\\\\$cleanHost\\$cleanShare")
                if (cleanSub.isNotBlank()) append("\\$cleanSub")
            }
            val id = db.photoSourceDao().insert(
                PhotoSourceEntity(
                    name = name.ifBlank { "$cleanHost ($cleanShare)" },
                    type = SourceType.SMB_LAN,
                    location = displayLocation,
                    smbHost = cleanHost,
                    smbShare = cleanShare,
                    smbSubPath = cleanSub,
                    smbUsername = username.trim(),
                    smbDomain = domain.trim(),
                    isEnabled = true
                )
            )
            settingsRepo.saveSmbPassword(id, password)
            rescanSource(id)
        }
    }

    fun toggleSourceEnabled(source: PhotoSourceEntity) {
        viewModelScope.launch {
            db.photoSourceDao().setEnabled(source.id, !source.isEnabled)
        }
    }

    fun deleteSource(source: PhotoSourceEntity) {
        viewModelScope.launch {
            db.photoSourceDao().deleteById(source.id)
            if (source.type == SourceType.SMB_LAN) {
                settingsRepo.deleteSmbPassword(source.id)
                withContext(Dispatchers.IO) {
                    smbManager.evictSource(source.id)
                }
            }
            showToast("Removed ${source.name}")
        }
    }

    fun rescanSource(sourceId: Long) {
        viewModelScope.launch {
            val source = db.photoSourceDao().getById(sourceId) ?: return@launch
            _isScanning.value = true
            _scanStatus.value = "Scanning ${source.name}..."
            scanSingleSource(source)
            _isScanning.value = false
            _scanStatus.value = null
        }
    }

    fun rescanAllSources() {
        viewModelScope.launch {
            val all = db.photoSourceDao().getAll()
            if (all.isEmpty()) return@launch
            _isScanning.value = true
            for (src in all) {
                if (!src.isEnabled) continue
                _scanStatus.value = "Scanning ${src.name}..."
                scanSingleSource(src)
            }
            _isScanning.value = false
            _scanStatus.value = null
            showToast("Photo library scan complete")
        }
    }

    private suspend fun scanSingleSource(source: PhotoSourceEntity) {
        runCatching {
            val minBytes = settings.value.minPhotoSizeKb.coerceAtLeast(0) * 1024L
            val found = when (source.type) {
                SourceType.LOCAL_USB -> localScanner.scanLocalDirectoryRecursively(source.id, source.location, minBytes)
                SourceType.SAF_URI -> localScanner.scanSafTreeRecursively(source.id, source.location, minBytes)
                SourceType.SMB_LAN -> smbManager.scanSourceRecursively(source)
            }
            db.cachedPhotoDao().replacePhotosForSource(source.id, found)
            db.photoSourceDao().updateScanStatus(
                id = source.id,
                count = found.size,
                scannedAt = System.currentTimeMillis(),
                error = null
            )
        }.onFailure { err ->
            // Preserve previously cached photos when PC is temporarily offline!
            db.photoSourceDao().updateScanStatus(
                id = source.id,
                count = source.photoCount,
                scannedAt = System.currentTimeMillis(),
                error = err.message ?: "Scan failed"
            )
        }
    }

    // --- Music & YouTube ---
    fun playMusicLink(link: MusicLinkEntity) {
        val sameTrack = _activeMusic.value?.id == link.id &&
            _activeMusic.value?.originalUrl == link.originalUrl
        _activeMusic.value = link
        _nowPlayingTitle.value = link.title
        _isMusicPlaying.value = true
        viewModelScope.launch {
            settingsRepo.setLastMusicId(link.id)
            settingsRepo.setPlayerVisible(true)
            if (sameTrack) {
                _playerCommands.emit(PlayerCommand.Play)
            }
        }
        showToast("Playing: ${link.title}")
    }

    fun addAndPlayYouTubeUrl(url: String, customTitle: String = "", playNow: Boolean = true) {
        val parsed = YouTubeUrlParser.parse(url)
        if (parsed == null) {
            showToast("Invalid YouTube video or playlist link")
            return
        }
        val label = customTitle.ifBlank {
            if (parsed.isPlaylist) "YouTube Playlist (${parsed.playlistId?.take(8)})"
            else "YouTube Video (${parsed.videoId})"
        }
        viewModelScope.launch {
            val entity = MusicLinkEntity(
                title = label,
                originalUrl = parsed.originalUrl,
                videoId = parsed.videoId,
                playlistId = parsed.playlistId,
                isPlaylist = parsed.isPlaylist,
                thumbnailUrl = parsed.thumbnailUrl,
                category = "Saved"
            )
            val id = db.musicLinkDao().insert(entity)
            val saved = entity.copy(id = id)
            if (playNow) {
                playMusicLink(saved)
            } else {
                showToast("Saved to Music Favorites")
            }
        }
    }

    fun deleteMusicLink(link: MusicLinkEntity) {
        viewModelScope.launch {
            db.musicLinkDao().deleteById(link.id)
            if (_activeMusic.value?.id == link.id) {
                stopMusic()
            }
        }
    }

    fun stopMusic() {
        _activeMusic.value = null
        _isMusicPlaying.value = false
        _nowPlayingTitle.value = null
    }

    fun toggleMusicPlayPause() {
        if (_activeMusic.value == null) {
            val first = musicLinks.value.firstOrNull()
            if (first != null) playMusicLink(first)
            return
        }
        _playerCommands.tryEmit(PlayerCommand.TogglePlayPause)
    }

    fun nextSong() {
        val cur = _activeMusic.value
        if (cur?.isPlaylist == true) {
            _playerCommands.tryEmit(PlayerCommand.NextTrack)
            showToast("Next track in playlist")
        } else {
            val list = musicLinks.value
            if (list.isEmpty()) return
            val idx = list.indexOfFirst { it.id == cur?.id }
            val next = list[(idx + 1) % list.size]
            playMusicLink(next)
        }
    }

    fun onPlayerPlaybackStateChanged(isPlaying: Boolean, videoTitle: String?) {
        _isMusicPlaying.value = isPlaying
        if (!videoTitle.isNullOrBlank()) {
            _nowPlayingTitle.value = videoTitle
        }
    }

    fun onPlayerEmbedError(code: Int) {
        showToast("YouTube unavailable for this link (error $code)")
    }

    fun getCompanionPort(): Int = companionServer.activePort

    fun getYouTubeApiKey(): String = settingsRepo.getYouTubeApiKey()

    fun saveYouTubeApiKey(key: String) {
        settingsRepo.saveYouTubeApiKey(key)
        showToast(if (key.isBlank()) "YouTube API key cleared" else "YouTube API key saved")
    }

    fun searchYouTubeWithApi(query: String) {
        if (query.isBlank()) return
        val key = settingsRepo.getYouTubeApiKey()
        viewModelScope.launch {
            _isSearching.value = true
            _searchError.value = null
            searchService.search(query, key)
                .onSuccess { _searchResults.value = it }
                .onFailure { _searchError.value = it.message ?: "Search failed" }
            _isSearching.value = false
        }
    }

    fun loadMusicCategory(tabKey: String, query: String) {
        if (_categoryResults.value.containsKey(tabKey)) return
        val key = settingsRepo.getYouTubeApiKey()
        viewModelScope.launch {
            _isSearching.value = true
            _searchError.value = null
            searchService.search(query, key)
                .onSuccess { list ->
                    _categoryResults.value = _categoryResults.value + (tabKey to list)
                }
                .onFailure { _searchError.value = it.message ?: "Unable to load $tabKey" }
            _isSearching.value = false
        }
    }

    fun getCompanionUrl(): String = companionServer.getCompanionUrl()

    private fun handleCompanionCommand(cmd: CompanionCommand) {
        when (cmd) {
            is CompanionCommand.AddYouTubeLink -> {
                addAndPlayYouTubeUrl(cmd.url, cmd.title, cmd.playNow)
            }
            is CompanionCommand.RemoteAction -> {
                val overlayOwnsPhotos = OverlayController.isServiceRunning.value && !isActivityInForeground
                when (cmd.action) {
                    "music_toggle" -> toggleMusicPlayPause()
                    "music_next" -> nextSong()
                    "music_move" -> movePlayerCorner()
                    "photo_next" -> if (!overlayOwnsPhotos) advanceNextPhoto()
                    "photo_prev" -> if (!overlayOwnsPhotos) goPreviousPhoto()
                    "photo_toggle" -> if (!overlayOwnsPhotos) toggleSlideshowPause()
                }
            }
            is CompanionCommand.AddSmbSource -> {
                addSmbSource(
                    name = cmd.name,
                    host = cmd.host,
                    share = cmd.share,
                    subPath = cmd.subPath,
                    username = cmd.username,
                    password = cmd.password,
                    domain = cmd.domain
                )
                showToast("Added PC folder '${cmd.name}' from phone")
            }
            is CompanionCommand.SaveYouTubeApiKey -> {
                saveYouTubeApiKey(cmd.apiKey)
            }
        }
    }

    fun checkForUpdates(repoSlug: String) {
        viewModelScope.launch {
            val cleanSlug = repoSlug.trim().ifBlank { "shujach/photocast-tv" }
            settingsRepo.setGithubRepoSlug(cleanSlug)
            _updateStatus.value = "Checking GitHub..."
            updateChecker.checkLatestRelease(cleanSlug)
                .onSuccess { info ->
                    _releaseInfo.value = info
                    _updateStatus.value = if (info.isNewerThanCurrent) {
                        "Latest release: ${info.versionLabel} (${info.updatedAt})"
                    } else {
                        "You are on the latest version (${info.versionLabel})"
                    }
                }
                .onFailure { err ->
                    _updateStatus.value = "Check failed: ${err.message}"
                }
        }
    }

    fun downloadAndInstallUpdate(
        repoSlug: String,
        onApkReady: (java.io.File) -> Unit
    ) {
        if (_isDownloadingUpdate.value) return
        viewModelScope.launch {
            val cleanSlug = repoSlug.trim().ifBlank { "shujach/photocast-tv" }
            settingsRepo.setGithubRepoSlug(cleanSlug)
            _isDownloadingUpdate.value = true
            _downloadProgress.value = 0
            _updateStatus.value = "Checking latest APK..."

            val apkUrl = _releaseInfo.value?.apkDownloadUrl
                ?: updateChecker.checkLatestRelease(cleanSlug).getOrNull()?.apkDownloadUrl
                ?: "https://github.com/$cleanSlug/releases/latest/download/PhotoCastTV.apk"

            val destFile = java.io.File(app.cacheDir, "updates/PhotoCastTV-update.apk")
            _updateStatus.value = "Downloading update..."
            updateChecker.downloadApk(apkUrl, destFile) { pct, downloaded, total ->
                _downloadProgress.value = pct
                val dlMb = String.format(java.util.Locale.US, "%.1f", downloaded / (1024f * 1024f))
                val totMb = String.format(java.util.Locale.US, "%.1f", total / (1024f * 1024f))
                _updateStatus.value = "Downloading $pct% ($dlMb / $totMb MB)..."
            }.onSuccess { file ->
                _isDownloadingUpdate.value = false
                _updateStatus.value = "Download complete — opening installer..."
                onApkReady(file)
            }.onFailure { err ->
                _isDownloadingUpdate.value = false
                _updateStatus.value = "Download failed: ${err.message}"
                showToast("Update download failed")
            }
        }
    }

    override fun onCleared() {
        if (!OverlayController.isServiceRunning.value) {
            companionServer.stop()
        }
        super.onCleared()
    }

    companion object {
        fun formatDuration(seconds: Int): String = when {
            seconds >= 60 && seconds % 60 == 0 -> "${seconds / 60}m"
            else -> "${seconds}s"
        }
    }
}
