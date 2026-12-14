package com.photocast.tv.service

import android.graphics.Color
import android.net.Uri
import android.service.dreams.DreamService
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextClock
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import com.photocast.tv.PhotoCastApp
import com.photocast.tv.data.db.ScaleMode
import com.photocast.tv.data.photos.SlideshowEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SlideshowDreamService : DreamService() {

    private var dreamScope: CoroutineScope? = null
    private lateinit var frontImage: ImageView
    private lateinit var backImage: ImageView
    private lateinit var clockView: TextClock
    private val engine = SlideshowEngine()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }
        backImage = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        frontImage = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            alpha = 0f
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
                setMargins(0, 40, 56, 0)
            }
        }

        root.addView(backImage)
        root.addView(frontImage)
        root.addView(clockView)
        setContentView(root)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        val app = applicationContext as? PhotoCastApp ?: return
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        dreamScope = scope

        scope.launch {
            val settings = app.settingsRepository.settingsFlow.first()
            val photos = app.database.cachedPhotoDao().getActivePhotos()
            val scaleType = if (settings.scaleMode == ScaleMode.FILL) {
                ImageView.ScaleType.CENTER_CROP
            } else {
                ImageView.ScaleType.FIT_CENTER
            }
            frontImage.scaleType = scaleType
            backImage.scaleType = scaleType
            clockView.visibility = if (settings.showClockOverlay) android.view.View.VISIBLE else android.view.View.GONE

            engine.updateLibrary(photos, settings.playMode)
            var useFront = true

            while (isActive) {
                val photo = engine.next() ?: break
                val targetView = if (useFront) frontImage else backImage
                val otherView = if (useFront) backImage else frontImage

                val req = ImageRequest.Builder(this@SlideshowDreamService)
                    .data(Uri.parse(photo.uriOrPath))
                    .size(1920, 1080)
                    .precision(Precision.INEXACT)
                    .target(
                        onSuccess = { drawable ->
                            targetView.setImageDrawable(drawable)
                            targetView.alpha = 0f
                            targetView.bringToFront()
                            clockView.bringToFront()
                            targetView.animate().alpha(1f).setDuration(800L).start()
                            otherView.animate().alpha(0f).setDuration(800L).start()
                        }
                    )
                    .build()

                imageLoader.execute(req)
                useFront = !useFront
                delay(settings.slideDurationSeconds.coerceAtLeast(5) * 1000L)
            }
        }
    }

    override fun onDreamingStopped() {
        dreamScope?.cancel()
        dreamScope = null
        super.onDreamingStopped()
    }
}
