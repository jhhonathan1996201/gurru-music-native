package com.gurru.music.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gurru.music.R
import com.gurru.music.data.TrackOrigin
import com.gurru.music.player.PlayerViewModel
import com.gurru.music.player.RepeatMode
import com.gurru.music.ui.theme.LocalGurruTheme
import com.gurru.music.ui.theme.gurruScreenBrush

@Composable
fun TvPlayerScreen(
    playerViewModel: PlayerViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val theme = LocalGurruTheme.current
    val track by playerViewModel.currentTrack.collectAsState()
    val queue by playerViewModel.queue.collectAsState()
    val currentIndex by playerViewModel.currentIndex.collectAsState()
    val isPlaying by playerViewModel.isPlaying.collectAsState()
    val positionMs by playerViewModel.positionMs.collectAsState()
    val durationMs by playerViewModel.durationMs.collectAsState()
    val shuffle by playerViewModel.shuffle.collectAsState()
    val repeatMode by playerViewModel.repeatMode.collectAsState()
    val audioInfo by playerViewModel.currentAudioInfo.collectAsState()
    val lyricsData by playerViewModel.lyricsData.collectAsState()
    val loadingLyrics by playerViewModel.loadingLyrics.collectAsState()
    val lyricsOffsetMs by playerViewModel.lyricsOffsetMs.collectAsState()

    var showQueuePane by remember { mutableStateOf(false) }

    val activeQualityText = remember(track, audioInfo) {
        val t = track ?: return@remember "Gurru Audio"
        when {
            t.isHiRes -> "HI-RES ${if (t.bitDepth > 0) "${t.bitDepth}-bit" else ""} ${if (t.sampleRateHz > 0) "/ ${t.sampleRateHz / 1000} kHz" else ""}".trim()
            t.isLossless -> "LOSSLESS ${t.audioFormat}"
            t.origin == TrackOrigin.YOUTUBE -> "YouTube Music"
            else -> t.audioFormat.ifBlank { "Local" }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(gurruScreenBrush())
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            theme.accent.copy(alpha = 0.14f),
                            Color.Transparent
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 36.dp, vertical = 22.dp)
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(R.drawable.logo),
                        contentDescription = "Gurru Music",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Gurru Music",
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Tema: ${theme.label}",
                        color = theme.soft,
                        fontSize = 12.5.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0x1CFFFFFF))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                    val isHiRes = track?.isHiRes == true
                    Text(
                        text = activeQualityText,
                        color = if (isHiRes) Color(0xFFFBBF24) else theme.accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (isHiRes) Color(0x33FBBF24) else theme.accent.copy(alpha = 0.18f)
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                    TvFocusableSurface(
                        onClick = onBack,
                        shape = RoundedCornerShape(16.dp),
                        backgroundColor = Color(0x1CFFFFFF),
                        focusAccent = theme.accent
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.ArrowBack,
                                contentDescription = "Volver",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Volver", color = Color.White, fontSize = 12.5.sp)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Main Split 2-Column 10-foot Layout
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left column: Vinyl disc + title + progress + controls
                Column(
                    modifier = Modifier
                        .weight(0.45f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    TvVinylDisc(
                        artUri = track?.artUri,
                        isPlaying = isPlaying,
                        accent = theme.accent,
                        size = 246.dp
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Text(
                        text = track?.title ?: "Sin canción",
                        color = Color.White,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = track?.artist ?: "Elige una canción",
                        color = theme.soft,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(18.dp))

                    val maxDur = maxOf(durationMs, ((track?.durationSec ?: 0.0) * 1000).toLong()).coerceAtLeast(1000L)
                    val progress = (positionMs.toFloat() / maxDur.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        color = theme.accent,
                        trackColor = Color.White.copy(alpha = 0.2f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(formatTvDuration(positionMs), color = theme.soft, fontSize = 12.5.sp)
                        Text(formatTvDuration(maxDur), color = theme.soft, fontSize = 12.5.sp)
                    }
                    Spacer(modifier = Modifier.height(14.dp))

                    // Remote Transport Controls
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TvFocusableSurface(
                            onClick = { playerViewModel.toggleShuffle() },
                            selected = shuffle,
                            shape = CircleShape,
                            backgroundColor = Color.Transparent,
                            focusAccent = theme.accent
                        ) {
                            Icon(
                                Icons.Default.Shuffle,
                                contentDescription = "Aleatorio",
                                tint = if (shuffle) theme.accent else Color.White,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(22.dp)
                            )
                        }
                        TvFocusableSurface(
                            onClick = { playerViewModel.prev() },
                            shape = CircleShape,
                            backgroundColor = Color.Transparent,
                            focusAccent = theme.accent
                        ) {
                            Icon(
                                Icons.Default.SkipPrevious,
                                contentDescription = "Anterior",
                                tint = Color.White,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(26.dp)
                            )
                        }
                        TvFocusableSurface(
                            onClick = { playerViewModel.togglePlay() },
                            shape = CircleShape,
                            backgroundColor = theme.accent,
                            focusedBackgroundColor = theme.accent,
                            focusAccent = Color.White,
                            focusedScale = 1.12f
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pausa",
                                tint = Color(0xFF04163C),
                                modifier = Modifier
                                    .padding(16.dp)
                                    .size(34.dp)
                            )
                        }
                        TvFocusableSurface(
                            onClick = { playerViewModel.next() },
                            shape = CircleShape,
                            backgroundColor = Color.Transparent,
                            focusAccent = theme.accent
                        ) {
                            Icon(
                                Icons.Default.SkipNext,
                                contentDescription = "Siguiente",
                                tint = Color.White,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(26.dp)
                            )
                        }
                        TvFocusableSurface(
                            onClick = { playerViewModel.cycleRepeat() },
                            selected = repeatMode != RepeatMode.OFF,
                            shape = CircleShape,
                            backgroundColor = Color.Transparent,
                            focusAccent = theme.accent
                        ) {
                            Icon(
                                imageVector = if (repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                contentDescription = "Repetir",
                                tint = if (repeatMode != RepeatMode.OFF) theme.accent else Color.White,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(22.dp)
                            )
                        }
                        TvFocusableSurface(
                            onClick = { showQueuePane = !showQueuePane },
                            selected = showQueuePane,
                            shape = CircleShape,
                            backgroundColor = Color.Transparent,
                            focusAccent = theme.accent
                        ) {
                            Icon(
                                Icons.Default.QueueMusic,
                                contentDescription = "Cola",
                                tint = if (showQueuePane) theme.accent else Color.White,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(22.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvFocusableSurface(
                            onClick = { playerViewModel.seekTo((positionMs - 10_000L).coerceAtLeast(0L)) },
                            shape = RoundedCornerShape(12.dp),
                            backgroundColor = Color(0x14FFFFFF),
                            focusAccent = theme.accent
                        ) {
                            Text("-10s", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                        }
                        TvFocusableSurface(
                            onClick = { playerViewModel.seekTo((positionMs + 10_000L).coerceAtMost(maxDur)) },
                            shape = RoundedCornerShape(12.dp),
                            backgroundColor = Color(0x14FFFFFF),
                            focusAccent = theme.accent
                        ) {
                            Text("+10s", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                        }
                    }
                }

                // Right column: Living-room Synced Lyrics OR Queue
                Column(
                    modifier = Modifier
                        .weight(0.55f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.Center
                ) {
                    if (showQueuePane) {
                        Text(
                            text = "A continuación (${queue.size})",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(queue, key = { idx, t -> "tv_q_${idx}_${t.id}" }) { idx, qTrack ->
                                val isCur = idx == currentIndex
                                TvFocusableSurface(
                                    onClick = { playerViewModel.playAt(idx) },
                                    selected = isCur,
                                    shape = RoundedCornerShape(14.dp),
                                    backgroundColor = Color(0x14FFFFFF),
                                    focusAccent = theme.accent,
                                    focusedScale = 1.02f,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${idx + 1}.",
                                            color = if (isCur) theme.accent else theme.soft,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.width(32.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = qTrack.title,
                                                color = if (isCur) theme.accent else Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = qTrack.artist,
                                                color = theme.soft,
                                                fontSize = 12.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        val lyrics = lyricsData
                        if (loadingLyrics) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = theme.accent)
                            }
                        } else if (lyrics == null || lyrics.lines.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "Sin letras disponibles para esta canción",
                                        color = theme.soft.copy(alpha = 0.75f),
                                        fontSize = 18.sp
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    TvFocusableSurface(
                                        onClick = { playerViewModel.loadLyricsForCurrentTrack() },
                                        shape = RoundedCornerShape(14.dp),
                                        backgroundColor = Color(0x1CFFFFFF),
                                        focusAccent = theme.accent
                                    ) {
                                        Text(
                                            text = "Reintentar",
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            val activeIdx = TvHelpers.activeLyricLineIndex(
                                lines = lyrics.lines,
                                positionMs = positionMs,
                                offsetMs = lyricsOffsetMs
                            )
                            val listState = rememberLazyListState()
                            LaunchedEffect(activeIdx) {
                                if (activeIdx >= 0) {
                                    listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = lyrics.source,
                                    color = theme.soft.copy(alpha = 0.75f),
                                    fontSize = 12.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TvFocusableSurface(
                                        onClick = { playerViewModel.adjustLyricsOffset(-500L) },
                                        shape = RoundedCornerShape(10.dp),
                                        backgroundColor = Color(0x14FFFFFF),
                                        focusAccent = theme.accent
                                    ) {
                                        Text("-0.5s", color = Color.White, fontSize = 11.5.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                    }
                                    TvFocusableSurface(
                                        onClick = { playerViewModel.resetLyricsOffset() },
                                        shape = RoundedCornerShape(10.dp),
                                        backgroundColor = Color(0x14FFFFFF),
                                        focusAccent = theme.accent
                                    ) {
                                        Text(
                                            text = "${"%.1f".format(lyricsOffsetMs / 1000.0)}s",
                                            color = theme.accent,
                                            fontSize = 11.5.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    TvFocusableSurface(
                                        onClick = { playerViewModel.adjustLyricsOffset(500L) },
                                        shape = RoundedCornerShape(10.dp),
                                        backgroundColor = Color(0x14FFFFFF),
                                        focusAccent = theme.accent
                                    ) {
                                        Text("+0.5s", color = Color.White, fontSize = 11.5.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(vertical = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                itemsIndexed(lyrics.lines, key = { idx, _ -> "tv_lyr_$idx" }) { idx, line ->
                                    val isCurrent = idx == activeIdx
                                    val isPast = activeIdx >= 0 && idx < activeIdx
                                    val textColor = when {
                                        isCurrent -> Color.White
                                        isPast -> Color.White.copy(alpha = 0.42f)
                                        else -> Color.White.copy(alpha = 0.65f)
                                    }
                                    TvFocusableSurface(
                                        onClick = {
                                            if (line.timeMs >= 0L) {
                                                playerViewModel.seekTo((line.timeMs - lyricsOffsetMs).coerceAtLeast(0L))
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        backgroundColor = if (isCurrent) theme.accent.copy(alpha = 0.14f) else Color.Transparent,
                                        unfocusedBorderColor = Color.Transparent,
                                        focusAccent = theme.accent,
                                        focusedScale = 1.02f,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = line.text,
                                            color = textColor,
                                            fontSize = if (isCurrent) 27.sp else 21.sp,
                                            lineHeight = if (isCurrent) 34.sp else 28.sp,
                                            fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
