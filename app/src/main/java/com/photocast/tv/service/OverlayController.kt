package com.photocast.tv.service

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class OverlayCommand {
    data object ShowNow : OverlayCommand()
    data object HideOverlay : OverlayCommand()
    data object ToggleVisible : OverlayCommand()
    data object NextPhoto : OverlayCommand()
    data object PrevPhoto : OverlayCommand()
    data object TogglePause : OverlayCommand()
    data object OpenControlBar : OverlayCommand()
    data object CloseControlBar : OverlayCommand()
    data object ToggleControlBar : OverlayCommand()
    data class SetDelay(val delaySeconds: Int) : OverlayCommand()
    data object Stop : OverlayCommand()
}

/**
 * Coordinates PhotoCast TV's floating slideshow overlay service, YouTube TV app launch,
 * and remote/activity lifecycle state without duplicating window management across screens.
 */
object OverlayController {

    const val EXTRA_DELAY_SECONDS = "extra_delay_seconds"

    private val YOUTUBE_PACKAGES = listOf(
        "com.google.android.youtube.tv",
        "com.google.android.youtube",
        "com.google.android.youtube.tvmusic"
    )

    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _isOverlayVisible = MutableStateFlow(false)
    val isOverlayVisible: StateFlow<Boolean> = _isOverlayVisible.asStateFlow()

    private val _countdownSeconds = MutableStateFlow(0)
    val countdownSeconds: StateFlow<Int> = _countdownSeconds.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _isActivityInForeground = MutableStateFlow(false)
    val isActivityInForeground: StateFlow<Boolean> = _isActivityInForeground.asStateFlow()

    private val _isControlBarOpen = MutableStateFlow(false)
    val isControlBarOpen: StateFlow<Boolean> = _isControlBarOpen.asStateFlow()

    private val _commands = MutableSharedFlow<OverlayCommand>(extraBufferCapacity = 24)
    val commands = _commands.asSharedFlow()

    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun isRemoteServiceEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val fullId = "${context.packageName}/${PhotoCastRemoteService::class.java.name}"
        val shortId = "${context.packageName}/.service.${PhotoCastRemoteService::class.java.simpleName}"
        return enabled.split(':').any { it.equals(fullId, ignoreCase = true) || it.equals(shortId, ignoreCase = true) }
    }

    fun openAccessibilitySettings(context: Context): Boolean {
        val packageUri = Uri.parse("package:${context.packageName}")
        val candidates = listOf(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return true
        }
        return false
    }

    fun openAppInfoSettings(context: Context): Boolean {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun dispatchMediaKey(context: Context, keyCode: Int) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val now = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    fun openOverlayPermissionSettings(context: Context): Boolean {
        val packageUri = Uri.parse("package:${context.packageName}")
        val candidates = listOf(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return true
        }
        return false
    }

    fun isYouTubeTvInstalled(context: Context): Boolean {
        val pm = context.packageManager
        return YOUTUBE_PACKAGES.any { pkg ->
            pm.getLeanbackLaunchIntentForPackage(pkg) != null ||
                pm.getLaunchIntentForPackage(pkg) != null
        }
    }

    fun launchYouTubeTvApp(context: Context): Boolean {
        val pm = context.packageManager
        for (pkg in YOUTUBE_PACKAGES) {
            val intent = pm.getLeanbackLaunchIntentForPackage(pkg)
                ?: pm.getLaunchIntentForPackage(pkg)
                ?: continue
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            val started = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (started) return true
        }
        return false
    }

    /**
     * Starts the overlay foreground service.
     * @param delaySeconds `> 0` starts a pick-a-song countdown in the corner pill,
     * `0` starts the slideshow right away (brief 2s handoff), and `< 0` waits until shown via Phone Remote.
     */
    fun startOverlay(
        context: Context,
        delaySeconds: Int = 30,
        launchYouTube: Boolean = true
    ): Boolean {
        if (!canDrawOverlays(context)) return false
        val serviceIntent = Intent(context, SlideshowOverlayService::class.java).apply {
            putExtra(EXTRA_DELAY_SECONDS, delaySeconds)
        }
        ContextCompat.startForegroundService(context, serviceIntent)
        if (_isServiceRunning.value) {
            _commands.tryEmit(OverlayCommand.SetDelay(delaySeconds))
        }
        if (launchYouTube) {
            launchYouTubeTvApp(context)
        }
        return true
    }

    fun stopOverlay(context: Context) {
        _commands.tryEmit(OverlayCommand.Stop)
        context.stopService(Intent(context, SlideshowOverlayService::class.java))
        _isServiceRunning.value = false
        _isOverlayVisible.value = false
        _countdownSeconds.value = 0
        _isPaused.value = false
        _isControlBarOpen.value = false
    }

    fun sendCommand(command: OverlayCommand) {
        _commands.tryEmit(command)
    }

    internal fun setActivityInForeground(inForeground: Boolean) {
        _isActivityInForeground.value = inForeground
    }

    internal fun updateServiceState(
        running: Boolean? = null,
        visible: Boolean? = null,
        countdown: Int? = null,
        paused: Boolean? = null,
        controlBarOpen: Boolean? = null
    ) {
        if (running != null) _isServiceRunning.value = running
        if (visible != null) _isOverlayVisible.value = visible
        if (countdown != null) _countdownSeconds.value = countdown
        if (paused != null) _isPaused.value = paused
        if (controlBarOpen != null) _isControlBarOpen.value = controlBarOpen
    }
}
