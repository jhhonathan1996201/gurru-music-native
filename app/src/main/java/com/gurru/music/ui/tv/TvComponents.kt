package com.gurru.music.ui.tv

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.gurru.music.R

@Composable
fun TvFocusableSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    backgroundColor: Color = Color(0x18FFFFFF),
    focusedBackgroundColor: Color = backgroundColor,
    focusAccent: Color = Color(0xFF22D3EE),
    unfocusedBorderColor: Color = Color.White.copy(alpha = 0.08f),
    selected: Boolean = false,
    focusedScale: Float = 1.045f,
    enabled: Boolean = true,
    contentAlignment: Alignment = Alignment.CenterStart,
    content: @Composable BoxScope.(isFocused: Boolean) -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused && enabled) focusedScale else 1f,
        animationSpec = tween(durationMillis = 140),
        label = "tv_focus_scale"
    )
    val borderWidth = if (isFocused) 2.5.dp else if (selected) 1.5.dp else 1.dp
    val borderColor = when {
        isFocused && enabled -> focusAccent
        selected -> focusAccent.copy(alpha = 0.65f)
        else -> unfocusedBorderColor
    }
    val bg = when {
        isFocused && enabled -> focusedBackgroundColor
        selected -> focusAccent.copy(alpha = 0.18f)
        else -> backgroundColor
    }

    Box(
        modifier = modifier
            .scale(scale)
            .then(
                if (isFocused && enabled) {
                    Modifier.shadow(
                        elevation = 16.dp,
                        shape = shape,
                        ambientColor = focusAccent.copy(alpha = 0.55f),
                        spotColor = focusAccent.copy(alpha = 0.55f)
                    )
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .background(bg)
            .border(borderWidth, borderColor, shape)
            .focusable(enabled = enabled, interactionSource = interactionSource)
            .onPreviewKeyEvent { event ->
                if (enabled && event.type == KeyEventType.KeyUp &&
                    (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter)
                ) {
                    onClick()
                    true
                } else {
                    false
                }
            }
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = contentAlignment
    ) {
        content(isFocused)
    }
}

@Composable
fun TvQrCodeBox(
    payload: String,
    size: Dp = 128.dp,
    modifier: Modifier = Modifier
) {
    val qrBitmap: ImageBitmap? = remember(payload) {
        if (payload.isBlank()) return@remember null
        runCatching {
            val dim = 320
            val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, dim, dim)
            val pixels = IntArray(dim * dim)
            for (y in 0 until dim) {
                val offset = y * dim
                for (x in 0 until dim) {
                    pixels[offset + x] = if (matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                }
            }
            Bitmap.createBitmap(pixels, dim, dim, Bitmap.Config.ARGB_8888).asImageBitmap()
        }.getOrNull()
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .padding(8.dp),
        contentAlignment = Alignment.Center
    ) {
        if (qrBitmap != null) {
            Image(
                bitmap = qrBitmap,
                contentDescription = "Código QR $payload",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
        }
    }
}

@Composable
fun TvVinylDisc(
    artUri: String?,
    isPlaying: Boolean,
    accent: Color,
    size: Dp = 270.dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "tv_vinyl_spin")
    val spinAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "tv_vinyl_angle"
    )
    val rotation = if (isPlaying) spinAngle else 0f

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val outerR = this.size.minDimension / 2f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF191B22), Color(0xFF090A0E))
                ),
                radius = outerR
            )
            drawCircle(
                color = accent.copy(alpha = 0.55f),
                radius = outerR - 2f,
                style = Stroke(width = 4f)
            )
            listOf(0.89f, 0.80f, 0.71f, 0.62f, 0.53f).forEach { factor ->
                drawCircle(
                    color = Color.White.copy(alpha = 0.08f),
                    radius = outerR * factor,
                    style = Stroke(width = 1.6f)
                )
            }
        }

        Box(
            modifier = Modifier
                .size(size * 0.44f)
                .graphicsLayer { rotationZ = rotation }
                .clip(CircleShape)
                .border(2.5.dp, accent.copy(alpha = 0.85f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (!artUri.isNullOrBlank()) {
                AsyncImage(
                    model = artUri,
                    contentDescription = "Portada del álbum",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Image(
                    painter = painterResource(R.drawable.logo),
                    contentDescription = "Gurru Music",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Box(
            modifier = Modifier
                .size(size * 0.065f)
                .clip(CircleShape)
                .background(Color(0xFF0E1015))
                .border(1.5.dp, Color.White.copy(alpha = 0.65f), CircleShape)
        )
    }
}

fun formatTvDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%02d:%02d".format(mins, secs)
}
