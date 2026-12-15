package com.photocast.tv.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextClock
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import com.photocast.tv.MainActivity
import com.photocast.tv.PhotoCastApp
import com.photocast.tv.data.db.CachedPhotoEntity
import com.photocast.tv.data.db.ScaleMode
import com.photocast.tv.data.db.TransitionType
import com.photocast.tv.data.photos.SlideshowEngine
import com.photocast.tv.data.prefs.AppSettings
import com.photocast.tv.data.server.CompanionCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar

/**
 * Foreground service that renders PhotoCast TV's full-screen slideshow as a non-focusable
 * system overlay above the built-in YouTube for Android TV app, allowing signed-in YouTube TV
 * audio/playlists to continue uninterrupted in the background.
 */
class SlideshowOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val engine = SlideshowEngine()

    private lateinit var windowManager: WindowManager
    private lateinit var rootView: FrameLayout
    private lateinit var slideshowContainer: FrameLayout
    private lateinit var backImage: ImageView
    private lateinit var frontImage: ImageView
    private lateinit var nightScrim: View
    private lateinit var clockView: TextClock
    private lateinit var filenameView: TextView
    private lateinit var statusPill: TextView
    private lateinit var layoutParams: WindowManager.LayoutParams

    private var windowAttached = false
    private var useFront = true
    private var currentPhoto: CachedPhotoEntity? = null
    private var currentSettings = AppSettings()
    private var countdownJob: Job? = null
    private var slideLoopJob: Job? = null
    private var preloadJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        val app = applicationContext as? PhotoCastApp
        app?.companionServer?.start()

        setupOverlayWindow()
        OverlayController.updateServiceState(running = true, visible = false, countdown = 0, paused = false)

        observeLibraryAndSettings(app)
        observeVisibilityAndCommands(app)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val delaySeconds = intent?.getIntExtra(OverlayController.EXTRA_DELAY_SECONDS, 30) ?: 30
        applyDelayMode(delaySeconds)
        return START_STICKY
    }

    override fun onDestroy() {
        countdownJob?.cancel()
        slideLoopJob?.cancel()
        preloadJob?.cancel()
        serviceScope.cancel()
        if (windowAttached) {
            runCatching { windowManager.removeViewImmediate(rootView) }
            windowAttached = false
        }
        OverlayController.updateServiceState(running = false, visible = false, countdown = 0, paused = false)
        super.onDestroy()
    }

    private fun startAsForeground() {
        val channelId = "photocast_overlay"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm?.getNotificationChannel(channelId) == null) {
                nm?.createNotificationChannel(
                    NotificationChannel(
                        channelId,
                        "PhotoCast TV Overlay",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Keeps the photo slideshow overlay active above YouTube TV"
                    }
                )
            }
        }

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setContentTitle("PhotoCast TV Overlay Active")
            .setContentText("Slideshow running over YouTube TV")
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
    }

    private fun setupOverlayWindow() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        rootView = FrameLayout(this)

        slideshowContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }

        backImage = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        frontImage = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            alpha = 0f
        }
        nightScrim = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
            alpha = 0f
            visibility = View.GONE
        }
        clockView = TextClock(this).apply {
            format12Hour = "h:mm a"
            format24Hour = "HH:mm"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                setMargins(0, 36, 48, 0)
            }
        }
        filenameView = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(24, 12, 24, 12)
            background = GradientDrawable().apply {
                setColor(0x99000000.toInt())
                cornerRadius = 999f
            }
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START
            ).apply {
                setMargins(40, 0, 0, 36)
            }
        }

        slideshowContainer.addView(backImage)
        slideshowContainer.addView(frontImage)
        slideshowContainer.addView(nightScrim)
        slideshowContainer.addView(clockView)
        slideshowContainer.addView(filenameView)

        statusPill = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(28, 14, 28, 14)
            background = GradientDrawable().apply {
                setColor(0xDC0F172A.toInt())
                setStroke(2, 0x994F8EF7.toInt())
                cornerRadius = 999f
            }
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }

        rootView.addView(slideshowContainer)
        rootView.addView(statusPill)

        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            x = 32
            y = 32
        }

        windowManager.addView(rootView, layoutParams)
        windowAttached = true
    }

    private fun observeLibraryAndSettings(app: PhotoCastApp?) {
        if (app == null) return
        serviceScope.launch {
            combine(
                app.database.cachedPhotoDao().observeActivePhotos(),
                app.settingsRepository.settingsFlow
            ) { photos, cfg -> photos to cfg }
                .collectLatest { (photos, cfg) ->
                    currentSettings = cfg
                    withContext(Dispatchers.Default) {
                        engine.updateLibrary(photos, cfg.playMode)
                    }
                    applyVisualSettings(cfg)
                    if (currentPhoto == null && photos.isNotEmpty()) {
                        currentPhoto = engine.next()
                    }
                }
        }
    }

    private fun observeVisibilityAndCommands(app: PhotoCastApp?) {
        serviceScope.launch {
            combine(
                OverlayController.isActivityInForeground,
                OverlayController.isOverlayVisible,
                OverlayController.countdownSeconds,
                OverlayController.isPaused
            ) { inFg, visible, countdown, paused ->
                WindowUiState(inFg, visible, countdown, paused)
            }.collectLatest { state ->
                applyWindowLayout(state)
                if (state.visible && !state.inForeground && !state.paused) {
                    ensureSlideLoopRunning()
                } else {
                    slideLoopJob?.cancel()
                    slideLoopJob = null
                }
            }
        }

        serviceScope.launch {
            OverlayController.commands.collect { cmd ->
                when (cmd) {
                    OverlayCommand.ShowNow -> {
                        countdownJob?.cancel()
                        OverlayController.updateServiceState(visible = true, countdown = 0)
                    }
                    OverlayCommand.HideOverlay -> {
                        countdownJob?.cancel()
                        OverlayController.updateServiceState(visible = false, countdown = 0)
                    }
                    OverlayCommand.ToggleVisible -> {
                        countdownJob?.cancel()
                        val next = !OverlayController.isOverlayVisible.value
                        OverlayController.updateServiceState(visible = next, countdown = 0)
                    }
                    OverlayCommand.NextPhoto -> {
                        stepManualSlide(forward = true)
                    }
                    OverlayCommand.PrevPhoto -> {
                        stepManualSlide(forward = false)
                    }
                    OverlayCommand.TogglePause -> {
                        OverlayController.updateServiceState(paused = !OverlayController.isPaused.value)
                    }
                    is OverlayCommand.SetDelay -> {
                        applyDelayMode(cmd.delaySeconds)
                    }
                    OverlayCommand.Stop -> {
                        stopSelf()
                    }
                }
            }
        }

        if (app != null) {
            serviceScope.launch {
                app.companionServer.commands.collect { cmd ->
                    if (cmd !is CompanionCommand.RemoteAction) return@collect
                    when (cmd.action) {
                        "overlay_show" -> OverlayController.sendCommand(OverlayCommand.ShowNow)
                        "overlay_hide" -> OverlayController.sendCommand(OverlayCommand.HideOverlay)
                        "overlay_toggle" -> OverlayController.sendCommand(OverlayCommand.ToggleVisible)
                        "overlay_plus30" -> OverlayController.sendCommand(OverlayCommand.SetDelay(30))
                        "overlay_stop" -> OverlayController.sendCommand(OverlayCommand.Stop)
                        "photo_next" -> if (!OverlayController.isActivityInForeground.value) {
                            stepManualSlide(forward = true)
                        }
                        "photo_prev" -> if (!OverlayController.isActivityInForeground.value) {
                            stepManualSlide(forward = false)
                        }
                        "photo_toggle" -> if (!OverlayController.isActivityInForeground.value) {
                            OverlayController.updateServiceState(paused = !OverlayController.isPaused.value)
                        }
                    }
                }
            }
        }
    }

    private fun applyDelayMode(delaySeconds: Int) {
        countdownJob?.cancel()
        when {
            delaySeconds < 0 -> {
                // Wait in tiny pill until user taps Show Slideshow from Phone Remote
                OverlayController.updateServiceState(visible = false, countdown = 0)
            }
            delaySeconds == 0 -> {
                // Brief 2-second handoff while YouTube TV opens
                countdownJob = serviceScope.launch {
                    OverlayController.updateServiceState(visible = false, countdown = 2)
                    delay(2000L)
                    OverlayController.updateServiceState(visible = true, countdown = 0)
                }
            }
            else -> {
                countdownJob = serviceScope.launch {
                    OverlayController.updateServiceState(visible = false, countdown = delaySeconds)
                    for (sec in delaySeconds downTo 1) {
                        OverlayController.updateServiceState(countdown = sec)
                        delay(1000L)
                    }
                    OverlayController.updateServiceState(visible = true, countdown = 0)
                }
            }
        }
    }

    private fun applyVisualSettings(cfg: AppSettings) {
        val scaleType = if (cfg.scaleMode == ScaleMode.FILL) {
            ImageView.ScaleType.CENTER_CROP
        } else {
            ImageView.ScaleType.FIT_CENTER
        }
        backImage.scaleType = scaleType
        frontImage.scaleType = scaleType

        clockView.visibility = if (cfg.showClockOverlay) View.VISIBLE else View.GONE
        filenameView.visibility = if (cfg.showFilenameOverlay && currentPhoto != null) View.VISIBLE else View.GONE
        filenameView.text = currentPhoto?.fileName.orEmpty()

        val isNight = if (!cfg.nightDimEnabled) {
            false
        } else {
            val hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (cfg.nightDimStartHour > cfg.nightDimEndHour) {
                hr >= cfg.nightDimStartHour || hr < cfg.nightDimEndHour
            } else {
                hr in cfg.nightDimStartHour until cfg.nightDimEndHour
            }
        }
        if (isNight) {
            nightScrim.visibility = View.VISIBLE
            nightScrim.alpha = cfg.nightDimStrengthPercent.coerceIn(10, 80) / 100f
        } else {
            nightScrim.visibility = View.GONE
        }
    }

    private fun applyWindowLayout(state: WindowUiState) {
        if (!windowAttached) return
        if (state.inForeground) {
            rootView.visibility = View.GONE
            slideshowContainer.visibility = View.GONE
            statusPill.visibility = View.GONE
            layoutParams.width = 0
            layoutParams.height = 0
            layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else if (state.visible) {
            rootView.visibility = View.VISIBLE
            slideshowContainer.visibility = View.VISIBLE
            statusPill.visibility = View.GONE
            layoutParams.width = WindowManager.LayoutParams.MATCH_PARENT
            layoutParams.height = WindowManager.LayoutParams.MATCH_PARENT
            layoutParams.gravity = Gravity.TOP or Gravity.START
            layoutParams.x = 0
            layoutParams.y = 0
            layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        } else {
            rootView.visibility = View.VISIBLE
            slideshowContainer.visibility = View.GONE
            statusPill.visibility = View.VISIBLE
            statusPill.text = if (state.countdown > 0) {
                "PhotoCast Overlay in ${state.countdown}s"
            } else {
                "PhotoCast Hidden • Tap Show on Phone"
            }
            layoutParams.width = WindowManager.LayoutParams.WRAP_CONTENT
            layoutParams.height = WindowManager.LayoutParams.WRAP_CONTENT
            layoutParams.gravity = Gravity.BOTTOM or Gravity.END
            layoutParams.x = 32
            layoutParams.y = 32
            layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        runCatching { windowManager.updateViewLayout(rootView, layoutParams) }
    }

    private fun ensureSlideLoopRunning() {
        if (slideLoopJob?.isActive == true) return
        slideLoopJob = serviceScope.launch {
            while (isActive &&
                OverlayController.isOverlayVisible.value &&
                !OverlayController.isActivityInForeground.value &&
                !OverlayController.isPaused.value
            ) {
                val photo = currentPhoto ?: engine.next()
                if (photo == null) {
                    delay(1500L)
                    continue
                }
                currentPhoto = photo
                val loaded = loadAndRenderPhoto(photo)
                if (!loaded) {
                    delay(900L)
                    currentPhoto = engine.next()
                    continue
                }
                val durationMs = currentSettings.slideDurationSeconds.coerceAtLeast(3) * 1000L
                scheduleNextPreload(durationMs)
                delay(durationMs)
                if (isActive && !OverlayController.isPaused.value) {
                    currentPhoto = engine.next()
                }
            }
        }
    }

    private fun stepManualSlide(forward: Boolean) {
        serviceScope.launch {
            slideLoopJob?.cancel()
            slideLoopJob = null
            currentPhoto = if (forward) engine.next() else engine.previous()
            val photo = currentPhoto ?: return@launch
            loadAndRenderPhoto(photo)
            if (OverlayController.isOverlayVisible.value &&
                !OverlayController.isActivityInForeground.value &&
                !OverlayController.isPaused.value
            ) {
                ensureSlideLoopRunning()
            }
        }
    }

    private fun scheduleNextPreload(durationMs: Long) {
        preloadJob?.cancel()
        if (durationMs < 10_000L) return
        val upcoming = engine.peekUpcoming() ?: return
        preloadJob = serviceScope.launch {
            delay(3500L)
            val req = ImageRequest.Builder(this@SlideshowOverlayService)
                .data(Uri.parse(upcoming.uriOrPath))
                .size(1920, 1080)
                .precision(Precision.INEXACT)
                .build()
            imageLoader.enqueue(req)
        }
    }

    private suspend fun loadAndRenderPhoto(photo: CachedPhotoEntity): Boolean {
        val req = ImageRequest.Builder(this@SlideshowOverlayService)
            .data(Uri.parse(photo.uriOrPath))
            .size(1920, 1080)
            .precision(Precision.INEXACT)
            .build()

        val result = withTimeoutOrNull(22_000L) {
            imageLoader.execute(req)
        } as? SuccessResult ?: return false

        val target = if (useFront) frontImage else backImage
        val other = if (useFront) backImage else frontImage
        useFront = !useFront

        target.animate().cancel()
        other.animate().cancel()
        target.scaleX = 1f
        target.scaleY = 1f
        target.translationX = 0f
        target.setImageDrawable(result.drawable)
        target.bringToFront()
        nightScrim.bringToFront()
        clockView.bringToFront()
        filenameView.bringToFront()

        if (currentSettings.showFilenameOverlay) {
            filenameView.text = photo.fileName
            filenameView.visibility = View.VISIBLE
        } else {
            filenameView.visibility = View.GONE
        }

        val durationMs = currentSettings.slideDurationSeconds.coerceAtLeast(3) * 1000L
        when (currentSettings.transitionType) {
            TransitionType.SLIDE -> {
                val widthPx = (rootView.width.takeIf { it > 0 } ?: 1920) * 0.25f
                target.translationX = widthPx
                target.alpha = 0f
                target.animate()
                    .translationX(0f)
                    .alpha(1f)
                    .setDuration(650L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
                other.animate()
                    .translationX(-widthPx)
                    .alpha(0f)
                    .setDuration(650L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
            TransitionType.SLOW_ZOOM -> {
                target.alpha = 0f
                target.animate()
                    .alpha(1f)
                    .setDuration(850L)
                    .withEndAction {
                        target.animate()
                            .scaleX(1.07f)
                            .scaleY(1.07f)
                            .setDuration((durationMs - 900L).coerceAtLeast(1500L))
                            .setInterpolator(LinearInterpolator())
                            .start()
                    }
                    .start()
                other.animate().alpha(0f).setDuration(850L).start()
            }
            TransitionType.FADE -> {
                target.alpha = 0f
                target.animate().alpha(1f).setDuration(800L).start()
                other.animate().alpha(0f).setDuration(800L).start()
            }
        }
        return true
    }

    private data class WindowUiState(
        val inForeground: Boolean,
        val visible: Boolean,
        val countdown: Int,
        val paused: Boolean
    )

    companion object {
        private const val NOTIFICATION_ID = 4102
    }
}
