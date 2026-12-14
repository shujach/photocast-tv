package com.photocast.tv.ui.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.photocast.tv.ui.MainViewModel
import com.photocast.tv.ui.components.QrCodeImage
import com.photocast.tv.ui.components.TvButton
import com.photocast.tv.ui.theme.TvColors

@Composable
fun PhoneCompanionScreen(
    viewModel: MainViewModel,
    onBackToSlideshow: () -> Unit
) {
    val companionUrl = remember { viewModel.getCompanionUrl() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .padding(28.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvButton(
                text = "Back to Slideshow",
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                onClick = onBackToSlideshow
            )
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    text = "Phone Link Sender & Remote",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TvColors.TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Connect your phone to the same Wi-Fi network and scan the QR code",
                    style = MaterialTheme.typography.bodySmall,
                    color = TvColors.TextSecondary
                )
            }
        }

        Spacer(Modifier.height(28.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .background(TvColors.Surface, RoundedCornerShape(18.dp))
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                QrCodeImage(content = companionUrl)
                Spacer(Modifier.height(14.dp))
                Text(
                    text = companionUrl,
                    color = TvColors.Primary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Or type this address in your phone browser",
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                FeatureHintCard(
                    icon = Icons.Default.MusicNote,
                    title = "Send YouTube Links Instantly",
                    body = "Tap Share -> Copy Link in the YouTube app on your phone, paste it on this page, and play immediately or save to TV favorites."
                )
                FeatureHintCard(
                    icon = Icons.Default.Computer,
                    title = "Easy PC Folder Setup",
                    body = "Type your Windows PC IP address, shared folder name, and password using your phone keyboard instead of the TV remote."
                )
                FeatureHintCard(
                    icon = Icons.Default.Gamepad,
                    title = "Remote Playback Controls",
                    body = "Pause/skip photos, pause/next YouTube tracks, or move the corner player right from your phone."
                )
            }
        }
    }
}

@Composable
private fun FeatureHintCard(
    icon: ImageVector,
    title: String,
    body: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(TvColors.Surface, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(icon, contentDescription = null, tint = TvColors.Primary)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(
                text = title,
                color = TvColors.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = body,
                color = TvColors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
