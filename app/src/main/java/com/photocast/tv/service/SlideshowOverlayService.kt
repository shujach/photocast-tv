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
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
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
import com.photocast.tv.data.local.ImageExtensions
import com.photocast.tv.data.photos.SlideshowEngine
import com.photocast.tv.data.prefs.AppSettings
import com.photocast.tv.data.server.CompanionCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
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
    private lateinit var controlBarContainer: LinearLayout
    private lateinit var primaryControlBtn: Button
    private lateinit var pausePhotosBtn: Button
    private lateinit var layoutParams: WindowManager.LayoutParams

    private var windowAttached = false
    private var useFront = true
    private var currentPhoto: CachedPhotoEntity? = null
    private var currentSettings = AppSettings()
    private var countdownJob: Job? = null
    private var slideLoopJob: Job? = null
    private var manualStepJob: Job? = null
    private var prepareDeferred: Deferred<PreparedSlide?>? = null
    private var preparedResult: PreparedSlide? = null
    private var controlBarAutoHideJob: Job? = null
    private var lastManualStepMs = 0L
    private var lastRenderedUri: String? = null
    private val consumedDownKeys = mutableSetOf<Int>()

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
        OverlayController.updateServiceState(
            running = true,
            visible = false,
            countdown = 0,
            paused = false,
            controlBarOpen = false
        )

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
        manualStepJob?.cancel()
        prepareDeferred?.cancel()
        preparedResult = null
        controlBarAutoHideJob?.cancel()
        serviceScope.cancel()
        if (windowAttached) {
            runCatching { windowManager.removeViewImmediate(rootView) }
            windowAttached = false
        }
        OverlayController.updateServiceState(
            running = false,
            visible = false,
            countdown = 0,
            paused = false,
            controlBarOpen = false
        )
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

        rootView = object : FrameLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                val keyCode = event.keyCode
                if (event.action == KeyEvent.ACTION_UP && consumedDownKeys.remove(keyCode)) {
                    return true
                }
                if (OverlayController.isControlBarOpen.value) {
                    resetControlBarAutoHide()
                    if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_BACK) {
                        consumedDownKeys.add(keyCode)
                        OverlayController.sendCommand(OverlayCommand.CloseControlBar)
                        return true
                    }
                    return super.dispatchKeyEvent(event)
                }
                if (OverlayController.isOverlayVisible.value &&
                    !OverlayController.isActivityInForeground.value &&
                    event.action == KeyEvent.ACTION_DOWN
                ) {
                    return when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            if (event.repeatCount == 0) {
                                OverlayController.sendCommand(OverlayCommand.PrevPhoto)
                            }
                            consumedDownKeys.add(keyCode)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (event.repeatCount == 0) {
                                OverlayController.sendCommand(OverlayCommand.NextPhoto)
                            }
                            consumedDownKeys.add(keyCode)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER,
                        KeyEvent.KEYCODE_BACK,
                        KeyEvent.KEYCODE_DPAD_UP,
                        KeyEvent.KEYCODE_DPAD_DOWN,
                        KeyEvent.KEYCODE_MENU,
                        KeyEvent.KEYCODE_INFO -> {
                            if (event.repeatCount == 0) {
                                OverlayController.sendCommand(OverlayCommand.OpenControlBar)
                            }
                            consumedDownKeys.add(keyCode)
                            true
                        }
                        else -> super.dispatchKeyEvent(event)
                    }
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            isFocusable = true
            isFocusableInTouchMode = true
        }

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

        controlBarContainer = buildControlBar()
        slideshowContainer.addView(controlBarContainer)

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

    private fun buildControlBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xEA0B1120.toInt())
            setPadding(36, 20, 36, 24)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }

        val hint = TextView(this).apply {
            text = "PhotoCast Overlay Controls  •  Press Back or Dismiss to hide bar"
            setTextColor(0xFFCBD5E1.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(4, 0, 4, 12)
        }
        bar.addView(hint)

        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        primaryControlBtn = makeOverlayButton("See YouTube (30s)", accent = true) {
            OverlayController.updateServiceState(controlBarOpen = false)
            applyDelayMode(30)
        }
        row.addView(primaryControlBtn)

        row.addView(makeOverlayButton("See YouTube (60s)") {
            OverlayController.updateServiceState(controlBarOpen = false)
            applyDelayMode(60)
        })
        row.addView(makeOverlayButton("See YouTube (Stay)") {
            OverlayController.updateServiceState(visible = false, countdown = 0, controlBarOpen = false)
        })
        row.addView(makeOverlayButton("Prev Photo") {
            stepManualSlide(forward = false)
        })
        pausePhotosBtn = makeOverlayButton("Pause Photos") {
            val nextPaused = !OverlayController.isPaused.value
            OverlayController.updateServiceState(paused = nextPaused)
            pausePhotosBtn.text = if (nextPaused) "Resume Photos" else "Pause Photos"
        }
        row.addView(pausePhotosBtn)
        row.addView(makeOverlayButton("Next Photo") {
            stepManualSlide(forward = true)
        })
        row.addView(makeOverlayButton("YT Play/Pause") {
            OverlayController.dispatchMediaKey(this, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        })
        row.addView(makeOverlayButton("YT Next") {
            OverlayController.dispatchMediaKey(this, KeyEvent.KEYCODE_MEDIA_NEXT)
        })
        row.addView(makeOverlayButton("Stop Overlay", danger = true) {
            stopSelf()
        })
        row.addView(makeOverlayButton("Dismiss Bar") {
            OverlayController.sendCommand(OverlayCommand.CloseControlBar)
        })

        scroller.addView(row)
        bar.addView(scroller)
        return bar
    }

    private fun makeOverlayButton(
        label: String,
        accent: Boolean = false,
        danger: Boolean = false,
        onClick: () -> Unit
    ): Button {
        val normalColor = when {
            danger -> 0xFF7F1D1D.toInt()
            accent -> 0xFF2563EB.toInt()
            else -> 0xFF1E293B.toInt()
        }
        val focusedColor = when {
            danger -> 0xFFDC2626.toInt()
            accent -> 0xFF3B82F6.toInt()
            else -> 0xFF4F8EF7.toInt()
        }
        val normalBg = GradientDrawable().apply {
            setColor(normalColor)
            setStroke(2, 0x44FFFFFF)
            cornerRadius = 16f
        }
        val focusedBg = GradientDrawable().apply {
            setColor(focusedColor)
            setStroke(4, Color.WHITE)
            cornerRadius = 16f
        }
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focusedBg)
            addState(intArrayOf(android.R.attr.state_pressed), focusedBg)
            addState(intArrayOf(), normalBg)
        }
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(24, 14, 24, 14)
            background = states
            isFocusable = true
            isFocusableInTouchMode = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 0, 14, 0)
            }
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) resetControlBarAutoHide()
            }
            setOnClickListener {
                resetControlBarAutoHide()
                onClick()
            }
        }
    }

    private fun resetControlBarAutoHide() {
        controlBarAutoHideJob?.cancel()
        if (!OverlayController.isControlBarOpen.value) return
        controlBarAutoHideJob = serviceScope.launch {
            delay(12_000L)
            OverlayController.updateServiceState(controlBarOpen = false)
        }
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
                OverlayController.isPaused,
                OverlayController.isControlBarOpen
            ) { inFg, visible, countdown, paused, barOpen ->
                WindowUiState(inFg, visible, countdown, paused, barOpen)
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
                        OverlayController.updateServiceState(visible = true, countdown = 0, controlBarOpen = false)
                    }
                    OverlayCommand.HideOverlay -> {
                        countdownJob?.cancel()
                        controlBarAutoHideJob?.cancel()
                        OverlayController.updateServiceState(visible = false, countdown = 0, controlBarOpen = false)
                    }
                    OverlayCommand.ToggleVisible -> {
                        countdownJob?.cancel()
                        controlBarAutoHideJob?.cancel()
                        val next = !OverlayController.isOverlayVisible.value
                        OverlayController.updateServiceState(visible = next, countdown = 0, controlBarOpen = false)
                    }
                    OverlayCommand.NextPhoto -> {
                        stepManualSlide(forward = true)
                    }
                    OverlayCommand.PrevPhoto -> {
                        stepManualSlide(forward = false)
                    }
                    OverlayCommand.TogglePause -> {
                        val nextPaused = !OverlayController.isPaused.value
                        OverlayController.updateServiceState(paused = nextPaused)
                        pausePhotosBtn.text = if (nextPaused) "Resume Photos" else "Pause Photos"
                    }
                    OverlayCommand.OpenControlBar -> {
                        if (OverlayController.isOverlayVisible.value && !OverlayController.isActivityInForeground.value) {
                            OverlayController.updateServiceState(controlBarOpen = true)
                            resetControlBarAutoHide()
                        }
                    }
                    OverlayCommand.CloseControlBar -> {
                        controlBarAutoHideJob?.cancel()
                        OverlayController.updateServiceState(controlBarOpen = false)
                    }
                    OverlayCommand.ToggleControlBar -> {
                        if (OverlayController.isControlBarOpen.value) {
                            controlBarAutoHideJob?.cancel()
                            OverlayController.updateServiceState(controlBarOpen = false)
                        } else if (OverlayController.isOverlayVisible.value && !OverlayController.isActivityInForeground.value) {
                            OverlayController.updateServiceState(controlBarOpen = true)
                            resetControlBarAutoHide()
                        }
                    }
                    is OverlayCommand.SetDelay -> {
                        controlBarAutoHideJob?.cancel()
                        OverlayController.updateServiceState(controlBarOpen = false)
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
            controlBarContainer.visibility = View.GONE
            statusPill.visibility = View.GONE
            layoutParams.width = 0
            layoutParams.height = 0
            layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else if (state.visible) {
            val wasBarVisible = controlBarContainer.visibility == View.VISIBLE
            rootView.visibility = View.VISIBLE
            slideshowContainer.visibility = View.VISIBLE
            statusPill.visibility = View.GONE
            layoutParams.width = WindowManager.LayoutParams.MATCH_PARENT
            layoutParams.height = WindowManager.LayoutParams.MATCH_PARENT
            layoutParams.gravity = Gravity.TOP or Gravity.START
            layoutParams.x = 0
            layoutParams.y = 0
            layoutParams.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            if (state.controlBarOpen) {
                controlBarContainer.visibility = View.VISIBLE
                controlBarContainer.bringToFront()
                pausePhotosBtn.text = if (state.paused) "Resume Photos" else "Pause Photos"
            } else {
                controlBarContainer.visibility = View.GONE
            }
            runCatching { windowManager.updateViewLayout(rootView, layoutParams) }
            if (state.controlBarOpen && !wasBarVisible) {
                primaryControlBtn.post { primaryControlBtn.requestFocus() }
            } else if (!state.controlBarOpen) {
                rootView.post { rootView.requestFocus() }
            }
            return
        } else {
            rootView.visibility = View.VISIBLE
            slideshowContainer.visibility = View.GONE
            controlBarContainer.visibility = View.GONE
            statusPill.visibility = View.VISIBLE
            statusPill.text = if (state.countdown > 0) {
                "PhotoCast Overlay in ${state.countdown}s"
            } else {
                "PhotoCast Hidden • Use Phone or Re-open App"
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
        if (slideLoopJob?.isActive == true || manualStepJob?.isActive == true) return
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
                if (lastRenderedUri != photo.uriOrPath) {
                    val ready = preparedResult?.takeIf { it.photo.uriOrPath == photo.uriOrPath }
                    preparedResult = null
                    val loaded = if (ready != null) {
                        renderDrawable(ready.photo, ready.drawable)
                        true
                    } else {
                        loadAndRenderPhoto(photo)
                    }
                    if (!loaded) {
                        delay(150L)
                        currentPhoto = engine.markCurrentSkippedAndNext()
                        continue
                    }
                }
                val durationMs = currentSettings.slideDurationSeconds.coerceAtLeast(3) * 1000L
                val nextJob = startPrepareNextSlideAsync()
                delay(durationMs)
                if (!isActive || OverlayController.isPaused.value) continue

                val readyNext = withTimeoutOrNull(8_000L) { nextJob.await() }
                if (readyNext != null) {
                    preparedResult = readyNext
                } else {
                    // Slow/stalled candidate didn't finish in duration + 8s: drop it cleanly so timer stays prompt
                    nextJob.cancel()
                    engine.dropQueuedUpcomingAndPeekNext()
                }
                currentPhoto = engine.next()
            }
        }
    }

    private fun stepManualSlide(forward: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (now - lastManualStepMs < 220L) return
        lastManualStepMs = now

        slideLoopJob?.cancel()
        slideLoopJob = null
        prepareDeferred?.cancel()
        prepareDeferred = null
        preparedResult = null
        manualStepJob?.cancel()

        manualStepJob = serviceScope.launch {
            var candidate = if (forward) engine.next() else engine.previous()
            var attempts = 0
            while (candidate != null && attempts < 5 && isActive) {
                currentPhoto = candidate
                if (loadAndRenderPhoto(candidate)) {
                    break
                }
                attempts++
                candidate = if (forward) {
                    engine.markCurrentSkippedAndNext()
                } else {
                    engine.discardCurrentAndPrevious()
                }
            }
            if (OverlayController.isOverlayVisible.value &&
                !OverlayController.isActivityInForeground.value &&
                !OverlayController.isPaused.value
            ) {
                ensureSlideLoopRunning()
            }
        }
    }

    private fun startPrepareNextSlideAsync(): Deferred<PreparedSlide?> {
        prepareDeferred?.cancel()
        preparedResult = null
        val deferred = serviceScope.async {
            delay(350L)
            var candidate = engine.peekUpcoming()
            var attempts = 0
            while (candidate != null && attempts < 5 && isActive) {
                val drawable = fetchValidDrawable(candidate, timeoutMs = 18_000L)
                if (drawable != null) {
                    return@async PreparedSlide(candidate, drawable)
                }
                attempts++
                candidate = engine.dropQueuedUpcomingAndPeekNext()
            }
            null
        }
        prepareDeferred = deferred
        return deferred
    }

    private suspend fun fetchValidDrawable(photo: CachedPhotoEntity, timeoutMs: Long = 18_000L): Drawable? {
        val req = ImageRequest.Builder(this@SlideshowOverlayService)
            .data(Uri.parse(photo.uriOrPath))
            .size(1920, 1080)
            .precision(Precision.INEXACT)
            .build()

        val result = withTimeoutOrNull(timeoutMs) {
            imageLoader.execute(req)
        } as? SuccessResult ?: return null

        val d = result.drawable
        if (ImageExtensions.isTinyRenderedImage(
                d.intrinsicWidth,
                d.intrinsicHeight,
                currentSettings.minPhotoSizeKb > 0
            )
        ) {
            return null
        }
        return d
    }

    private suspend fun loadAndRenderPhoto(photo: CachedPhotoEntity): Boolean {
        val drawable = fetchValidDrawable(photo) ?: return false
        renderDrawable(photo, drawable)
        return true
    }

    private fun renderDrawable(photo: CachedPhotoEntity, drawable: Drawable) {
        val target = if (useFront) frontImage else backImage
        val other = if (useFront) backImage else frontImage
        useFront = !useFront
        lastRenderedUri = photo.uriOrPath

        target.animate().cancel()
        other.animate().cancel()
        target.scaleX = 1f
        target.scaleY = 1f
        target.translationX = 0f
        target.setImageDrawable(drawable)
        target.bringToFront()
        nightScrim.bringToFront()
        clockView.bringToFront()
        filenameView.bringToFront()
        controlBarContainer.bringToFront()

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
    }

    private data class PreparedSlide(
        val photo: CachedPhotoEntity,
        val drawable: Drawable
    )

    private data class WindowUiState(
        val inForeground: Boolean,
        val visible: Boolean,
        val countdown: Int,
        val paused: Boolean,
        val controlBarOpen: Boolean
    )

    companion object {
        private const val NOTIFICATION_ID = 4102
    }
}
