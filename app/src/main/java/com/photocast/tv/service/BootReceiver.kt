package com.photocast.tv.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.photocast.tv.MainActivity
import com.photocast.tv.PhotoCastApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val pendingResult = goAsync()
        val app = context.applicationContext as? PhotoCastApp
        if (app == null) {
            pendingResult.finish()
            return
        }

        app.appScope.launch {
            try {
                val settings = app.settingsRepository.settingsFlow.first()
                if (settings.autoStartOnBoot) {
                    val launchIntent = Intent(context, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        putExtra(MainActivity.EXTRA_AUTO_SLIDESHOW, true)
                    }
                    runCatching { context.startActivity(launchIntent) }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
