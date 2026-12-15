package com.photocast.tv.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Optional Android AccessibilityService that intercepts TV remote buttons only while
 * PhotoCast TV's slideshow overlay is active over YouTube TV, allowing D-pad navigation
 * of an on-screen control bar and quick show/hide toggling without leaving YouTube.
 */
class PhotoCastRemoteService : AccessibilityService() {

    private val consumedDownKeys = mutableSetOf<Int>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = (serviceInfo ?: AccessibilityServiceInfo()).apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No window inspection needed; we only filter TV remote key events during overlay playback.
    }

    override fun onInterrupt() {
        consumedDownKeys.clear()
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return false
        val keyCode = event.keyCode

        // Consume matching ACTION_UP for any key whose ACTION_DOWN was intercepted
        // (e.g., when OK/Center opens the control bar mid-press).
        if (event.action == KeyEvent.ACTION_UP && consumedDownKeys.remove(keyCode)) {
            return true
        }

        if (!OverlayController.isServiceRunning.value || OverlayController.isActivityInForeground.value) {
            return false
        }

        if (OverlayController.isOverlayVisible.value) {
            if (OverlayController.isControlBarOpen.value) {
                return false
            }
            if (event.action == KeyEvent.ACTION_DOWN) {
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
                    else -> false
                }
            }
            return false
        }

        // Slideshow is hidden so user can browse YouTube TV: allow D-pad/Back normally,
        // and only intercept unused remote shortcut keys to return to the slideshow.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            return when (keyCode) {
                KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_INFO,
                KeyEvent.KEYCODE_GUIDE,
                KeyEvent.KEYCODE_BOOKMARK,
                KeyEvent.KEYCODE_PROG_RED,
                KeyEvent.KEYCODE_PROG_GREEN,
                KeyEvent.KEYCODE_PROG_YELLOW,
                KeyEvent.KEYCODE_PROG_BLUE -> {
                    OverlayController.sendCommand(OverlayCommand.ShowNow)
                    consumedDownKeys.add(keyCode)
                    true
                }
                else -> false
            }
        }
        return false
    }
}
