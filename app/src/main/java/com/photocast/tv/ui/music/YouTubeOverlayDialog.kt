package com.photocast.tv.ui.music

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.photocast.tv.service.OverlayController
import com.photocast.tv.ui.components.TvButton
import com.photocast.tv.ui.theme.TvColors

@Composable
fun YouTubeOverlayDialog(
    companionUrl: String,
    activePhotoCount: Int,
    onPauseEmbeddedMusic: () -> Unit,
    onShowToast: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasOverlayPermission by remember { mutableStateOf(OverlayController.canDrawOverlays(context)) }
    var hasRemoteService by remember { mutableStateOf(OverlayController.isRemoteServiceEnabled(context)) }
    val ytInstalled = remember { OverlayController.isYouTubeTvInstalled(context) }
    val isOverlayRunning by OverlayController.isServiceRunning.collectAsState()
    val primaryFocus = remember { FocusRequester() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = OverlayController.canDrawOverlays(context)
                hasRemoteService = OverlayController.isRemoteServiceEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(hasOverlayPermission) {
        runCatching { primaryFocus.requestFocus() }
    }

    fun launchWithDelay(delaySeconds: Int) {
        if (activePhotoCount == 0) {
            onShowToast("Add & scan at least one photo folder first")
            return
        }
        onPauseEmbeddedMusic()
        val launchedYt = OverlayController.isYouTubeTvInstalled(context)
        val started = OverlayController.startOverlay(
            context = context,
            delaySeconds = delaySeconds,
            launchYouTube = true
        )
        if (!started) {
            hasOverlayPermission = false
            onShowToast("Please grant Display Over Other Apps permission first")
            return
        }
        val msg = when {
            !launchedYt -> "Overlay started — open YouTube TV app manually"
            delaySeconds > 0 -> "YouTube TV opened — slideshow starts in ${delaySeconds}s"
            delaySeconds == 0 -> "YouTube TV opened — starting slideshow overlay"
            else -> "YouTube TV opened — tap Show Slideshow on Phone ($companionUrl)"
        }
        onShowToast(msg)
        onDismiss()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth(0.86f)
                .background(TvColors.Surface, RoundedCornerShape(20.dp))
                .border(1.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Layers, contentDescription = null, tint = TvColors.Accent)
                    Column {
                        Text(
                            text = "YouTube TV + Slideshow Overlay",
                            style = MaterialTheme.typography.titleLarge,
                            color = TvColors.TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Play music in your signed-in YouTube TV app while PhotoCast shows photos on top",
                            style = MaterialTheme.typography.bodySmall,
                            color = TvColors.TextSecondary
                        )
                    }
                }
                TvButton(
                    text = "Close",
                    icon = Icons.Default.Close,
                    onClick = onDismiss
                )
            }

            if (!hasOverlayPermission) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TvColors.Background, RoundedCornerShape(14.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = TvColors.Accent)
                        Text(
                            text = "One-Time Permission Needed: Display Over Other Apps",
                            style = MaterialTheme.typography.titleMedium,
                            color = TvColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = "Android TV requires this permission so PhotoCast TV can draw your photos while the built-in YouTube app keeps playing underneath.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TvColors.TextSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvButton(
                            text = "Grant Overlay Permission",
                            icon = Icons.Default.Security,
                            accent = true,
                            modifier = Modifier.focusRequester(primaryFocus),
                            onClick = {
                                val opened = OverlayController.openOverlayPermissionSettings(context)
                                if (!opened) {
                                    onShowToast("TV blocked settings shortcut — see ADB note below")
                                }
                            }
                        )
                        TvButton(
                            text = "Re-Check",
                            icon = Icons.Default.Refresh,
                            onClick = {
                                hasOverlayPermission = OverlayController.canDrawOverlays(context)
                                if (hasOverlayPermission) {
                                    onShowToast("Overlay permission granted!")
                                } else {
                                    onShowToast("Still not enabled")
                                }
                            }
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TvColors.Surface, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "If your TV hides the 'Display over other apps' toggle in Settings:",
                            style = MaterialTheme.typography.labelMedium,
                            color = TvColors.Accent,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Turn on Developer Options → USB/Network Debugging once, then run from PC:\nadb shell appops set com.photocast.tv SYSTEM_ALERT_WINDOW allow",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = TvColors.TextSecondary
                        )
                    }
                }
            } else {
                Text(
                    text = if (ytInstalled) {
                        "Ready! Pick how long you want to browse YouTube TV before the slideshow covers the screen:"
                    } else {
                        "Overlay permission is ready (YouTube TV package not auto-detected — open YouTube manually after starting)."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TvColors.TextPrimary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TvButton(
                        text = "Open YouTube TV (30s Timer)",
                        icon = Icons.Default.Tv,
                        selected = true,
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(primaryFocus),
                        onClick = { launchWithDelay(30) }
                    )
                    TvButton(
                        text = "60s Pick Timer",
                        icon = Icons.Default.Tv,
                        modifier = Modifier.weight(1f),
                        onClick = { launchWithDelay(60) }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TvButton(
                        text = "Start Overlay Now (3s)",
                        icon = Icons.Default.PlayArrow,
                        accent = true,
                        modifier = Modifier.weight(1f),
                        onClick = { launchWithDelay(0) }
                    )
                    TvButton(
                        text = "Manual via Phone Only",
                        icon = Icons.Default.Layers,
                        modifier = Modifier.weight(1f),
                        onClick = { launchWithDelay(-1) }
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TvColors.Background, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (hasRemoteService) {
                        Text(
                            text = "TV Remote Overlay Controls: Enabled",
                            style = MaterialTheme.typography.labelLarge,
                            color = TvColors.Success,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "• While Slideshow shows: Press OK / Back / Down for on-screen bar (See YouTube 30s/60s/Stay, Prev/Pause/Next Photo, YT Play/Next, Stop Overlay), or Left/Right to skip photos.\n• While YouTube shows: Timer auto-returns to photos, or press MENU / INFO (or Phone Remote at $companionUrl).",
                            style = MaterialTheme.typography.bodySmall,
                            color = TvColors.TextSecondary
                        )
                    } else {
                        Text(
                            text = "Optional: Enable TV Remote Control Over Overlay",
                            style = MaterialTheme.typography.labelLarge,
                            color = TvColors.Accent,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Turn on 'PhotoCast TV Remote Control' in Accessibility Settings so pressing OK / Back / Left / Right on your TV remote controls or hides the overlay directly without needing your phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TvColors.TextSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TvButton(
                                text = "Enable TV Remote (Accessibility)",
                                icon = Icons.Default.SettingsRemote,
                                accent = true,
                                onClick = {
                                    if (!OverlayController.openAccessibilitySettings(context)) {
                                        onShowToast("Open TV Settings → System → Accessibility")
                                    }
                                }
                            )
                            TvButton(
                                text = "App Info (If Restricted)",
                                icon = Icons.Default.Security,
                                onClick = {
                                    OverlayController.openAppInfoSettings(context)
                                }
                            )
                        }
                        Text(
                            text = "If Android 13/14 TV says 'Restricted setting', open App Info → 'Allow restricted settings' first, or use Phone Remote at $companionUrl.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TvColors.TextSecondary
                        )
                    }
                }

                if (isOverlayRunning) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TvButton(
                            text = "Stop Active Overlay",
                            icon = Icons.Default.Stop,
                            danger = true,
                            onClick = {
                                OverlayController.stopOverlay(context)
                                onShowToast("Slideshow overlay stopped")
                            }
                        )
                    }
                }
            }
        }
    }
}
