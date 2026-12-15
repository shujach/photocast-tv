package com.photocast.tv.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.photocast.tv.ui.theme.TvColors

@Composable
fun TvFocusableCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = TvColors.Surface,
    focusedColor: Color = TvColors.SurfaceElevated,
    cornerRadius: Dp = 14.dp,
    enabled: Boolean = true,
    content: @Composable BoxScope.(isFocused: Boolean) -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.03f else 1f, label = "cardScale")

    Surface(
        modifier = modifier
            .scale(scale)
            .focusable(enabled = enabled, interactionSource = interactionSource)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        shape = RoundedCornerShape(cornerRadius),
        color = if (isFocused) focusedColor else containerColor,
        border = if (isFocused) BorderStroke(2.5.dp, TvColors.FocusBorder) else BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Box {
            content(isFocused)
        }
    }
}

@Composable
fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    accent: Boolean = false,
    danger: Boolean = false
) {
    val baseColor = when {
        danger -> TvColors.Danger.copy(alpha = 0.25f)
        selected -> TvColors.Primary
        accent -> TvColors.Accent
        else -> TvColors.SurfaceElevated
    }
    val focusedColor = when {
        danger -> TvColors.Danger.copy(alpha = 0.55f)
        selected -> TvColors.Primary
        accent -> TvColors.Accent
        else -> TvColors.Primary.copy(alpha = 0.35f)
    }

    TvFocusableCard(
        onClick = onClick,
        modifier = modifier,
        containerColor = baseColor,
        focusedColor = focusedColor,
        cornerRadius = 10.dp
    ) { _ ->
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = TvColors.TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                color = TvColors.TextPrimary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@Composable
fun TvCheckboxRow(
    label: String,
    subtitle: String? = null,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    TvFocusableCard(
        onClick = onToggle,
        modifier = modifier
    ) { _ ->
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (checked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                contentDescription = null,
                tint = if (checked) TvColors.Primary else TvColors.TextSecondary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(12.dp))
            androidx.compose.foundation.layout.Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    color = TvColors.TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = TvColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    label: String? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None
) {
    val focusManager = LocalFocusManager.current
    var tfv by remember { mutableStateOf(TextFieldValue(value)) }
    if (tfv.text != value) {
        tfv = TextFieldValue(text = value, selection = androidx.compose.ui.text.TextRange(value.length))
    }

    OutlinedTextField(
        value = tfv,
        onValueChange = { updated ->
            tfv = updated
            if (updated.text != value) {
                onValueChange(updated.text)
            }
        },
        placeholder = if (placeholder.isNotBlank()) ({ Text(placeholder) }) else null,
        label = if (!label.isNullOrBlank()) ({ Text(label) }) else null,
        singleLine = true,
        visualTransformation = visualTransformation,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = TvColors.FocusBorder,
            unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
            focusedTextColor = TvColors.TextPrimary,
            unfocusedTextColor = TvColors.TextPrimary,
            focusedLabelColor = TvColors.FocusBorder,
            unfocusedLabelColor = TvColors.TextSecondary
        ),
        modifier = modifier.onPreviewKeyEvent { keyEvent ->
            if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (keyEvent.nativeKeyEvent.keyCode) {
                AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                    focusManager.moveFocus(FocusDirection.Up)
                    true
                }
                AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                    focusManager.moveFocus(FocusDirection.Down)
                    true
                }
                AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (tfv.text.isEmpty() || tfv.selection.start == 0) {
                        focusManager.moveFocus(FocusDirection.Left)
                        true
                    } else false
                }
                AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (tfv.text.isEmpty() || tfv.selection.end >= tfv.text.length) {
                        focusManager.moveFocus(FocusDirection.Right)
                        true
                    } else false
                }
                else -> false
            }
        }
    )
}

@Composable
fun QrCodeImage(
    content: String,
    sizePx: Int = 360,
    modifier: Modifier = Modifier
) {
    val bitmap = remember(content, sizePx) {
        generateQrBitmap(content, sizePx)
    }
    if (bitmap != null) {
        Box(
            modifier = modifier
                .background(Color.White, RoundedCornerShape(14.dp))
                .padding(10.dp)
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "QR Code",
                modifier = Modifier.size(180.dp)
            )
        }
    }
}

private fun generateQrBitmap(content: String, sizePx: Int): Bitmap? {
    return runCatching {
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE
            }
        }
        Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
    }.getOrNull()
}
