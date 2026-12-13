package com.gurru.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.gurru.music.R
import com.gurru.music.data.Track
import com.gurru.music.ui.theme.GurruDesignStyle
import com.gurru.music.ui.theme.GurruRowBackground
import com.gurru.music.ui.theme.LocalGurruTheme
import com.gurru.music.ui.theme.gurruPillBrush

/* Mini reproductor flotante en píldora (encima de la barra inferior),
   adaptado al diseño del tema activo: portada, título, artista,
   play/pausa y siguiente. Al tocarlo abre el reproductor. */
@Composable
fun MiniPlayer(
    track: Track,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalGurruTheme.current
    val style = theme.designStyle

    val containerShape = when (style) {
        GurruDesignStyle.NEON_PILL -> RoundedCornerShape(20.dp)
        GurruDesignStyle.AMOLED_MINIMAL -> RoundedCornerShape(14.dp)
        GurruDesignStyle.GLASS_AURORA -> RoundedCornerShape(26.dp)
        GurruDesignStyle.VINYL_STUDIO -> RoundedCornerShape(18.dp)
        GurruDesignStyle.CYBER_GRID -> RoundedCornerShape(8.dp)
    }

    val boxModifier = when (style) {
        GurruDesignStyle.CYBER_GRID -> modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .shadow(10.dp, containerShape)
            .clip(containerShape)
            .background(gurruPillBrush())
            .border(
                width = 1.5.dp,
                brush = Brush.horizontalGradient(listOf(theme.accent, theme.accent2)),
                shape = containerShape
            )
        GurruDesignStyle.GLASS_AURORA -> modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .shadow(8.dp, containerShape)
            .clip(containerShape)
            .background(gurruPillBrush())
            .border(
                width = 1.2.dp,
                brush = Brush.horizontalGradient(
                    listOf(theme.accent.copy(alpha = 0.48f), theme.accent2.copy(alpha = 0.48f))
                ),
                shape = containerShape
            )
        GurruDesignStyle.AMOLED_MINIMAL -> modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .clip(containerShape)
            .background(gurruPillBrush())
            .border(0.8.dp, theme.softBlue.copy(alpha = 0.25f), containerShape)
        GurruDesignStyle.VINYL_STUDIO -> modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .shadow(8.dp, containerShape)
            .clip(containerShape)
            .background(gurruPillBrush())
            .border(1.dp, theme.accent.copy(alpha = 0.4f), containerShape)
        GurruDesignStyle.NEON_PILL -> modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .shadow(8.dp, containerShape)
            .clip(containerShape)
            .background(gurruPillBrush())
            .border(1.dp, theme.softBlue.copy(alpha = 0.35f), containerShape)
    }

    val artShape = when (style) {
        GurruDesignStyle.VINYL_STUDIO -> CircleShape
        GurruDesignStyle.CYBER_GRID -> RoundedCornerShape(6.dp)
        GurruDesignStyle.GLASS_AURORA -> RoundedCornerShape(10.dp)
        else -> RoundedCornerShape(8.dp)
    }

    val playButtonShape = if (style == GurruDesignStyle.CYBER_GRID) {
        RoundedCornerShape(10.dp)
    } else {
        CircleShape
    }

    Box(
        modifier = boxModifier
            .clickable { onOpenPlayer() }
            .padding(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = track.artUri ?: R.drawable.logo,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                placeholder = painterResource(R.drawable.logo),
                error = painterResource(R.drawable.logo),
                modifier = Modifier
                    .size(42.dp)
                    .clip(artShape)
                    .background(GurruRowBackground)
                    .then(
                        if (style == GurruDesignStyle.VINYL_STUDIO) {
                            Modifier.border(1.5.dp, theme.accent.copy(alpha = 0.85f), CircleShape)
                        } else {
                            Modifier
                        }
                    )
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 10.dp, end = 4.dp)
            ) {
                Text(
                    text = track.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.artist,
                    fontSize = 12.sp,
                    color = theme.soft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onTogglePlay,
                modifier = Modifier
                    .size(44.dp)
                    .clip(playButtonShape)
                    .background(theme.accent.copy(alpha = 0.18f), playButtonShape)
                    .border(1.5.dp, theme.softBlue.copy(alpha = 0.55f), playButtonShape)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onNext, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "Siguiente",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
