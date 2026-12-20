package com.gurru.music.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.gurru.music.R
import com.gurru.music.player.PlayerViewModel
import com.gurru.music.ui.AppUpdateViewModel
import com.gurru.music.ui.AuthViewModel
import com.gurru.music.ui.RoomViewModel
import com.gurru.music.ui.SettingsViewModel
import com.gurru.music.ui.YoutubeViewModel
import com.gurru.music.ui.theme.LocalGurruTheme
import com.gurru.music.ui.theme.gurruScreenBrush

enum class TvSection(val label: String, val icon: ImageVector) {
    HOME("Inicio", Icons.Default.Home),
    SEARCH("Buscar", Icons.Default.Search),
    LIBRARY("Biblioteca", Icons.Default.LibraryMusic),
    ROOMS("Salas", Icons.Default.Groups),
    THEMES("Temas", Icons.Default.Palette),
    SETTINGS("Ajustes", Icons.Default.Settings)
}

@Composable
fun GurruTvApp(
    playerViewModel: PlayerViewModel,
    youtubeViewModel: YoutubeViewModel,
    settingsViewModel: SettingsViewModel,
    roomViewModel: RoomViewModel,
    authViewModel: AuthViewModel,
    appUpdateViewModel: AppUpdateViewModel
) {
    val theme = LocalGurruTheme.current
    val currentTrack by playerViewModel.currentTrack.collectAsState()
    val isPlaying by playerViewModel.isPlaying.collectAsState()
    val positionMs by playerViewModel.positionMs.collectAsState()
    val durationMs by playerViewModel.durationMs.collectAsState()
    val roomState by roomViewModel.state.collectAsState()

    var activeSection by remember { mutableStateOf(TvSection.HOME) }
    var showFullPlayer by remember { mutableStateOf(false) }
    val homeRailFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { homeRailFocus.requestFocus() }
    }

    BackHandler(enabled = !showFullPlayer && activeSection != TvSection.HOME) {
        activeSection = TvSection.HOME
        runCatching { homeRailFocus.requestFocus() }
    }

    if (showFullPlayer && currentTrack != null) {
        TvPlayerScreen(
            playerViewModel = playerViewModel,
            onBack = { showFullPlayer = false }
        )
        return
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(gurruScreenBrush())
    ) {
        // Left Vertical TV Navigation Rail
        Column(
            modifier = Modifier
                .width(220.dp)
                .fillMaxHeight()
                .background(Color(0x55010A24))
                .padding(horizontal = 16.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.logo),
                    contentDescription = "Gurru Music",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Gurru Music",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            val activeRoomCount = roomState.snapshot?.members?.size ?: 0
            TvSection.entries.forEach { section ->
                val selected = activeSection == section
                TvFocusableSurface(
                    onClick = { activeSection = section },
                    selected = selected,
                    shape = RoundedCornerShape(24.dp),
                    backgroundColor = if (selected) theme.accent else Color.Transparent,
                    focusedBackgroundColor = if (selected) theme.accent else theme.accent.copy(alpha = 0.25f),
                    focusAccent = if (selected) Color.White else theme.accent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedScale = 1.04f,
                    modifier = if (section == TvSection.HOME) {
                        Modifier.fillMaxWidth().focusRequester(homeRailFocus)
                    } else {
                        Modifier.fillMaxWidth()
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val contentColor = if (selected) Color(0xFF04163C) else Color.White
                        Icon(
                            imageVector = section.icon,
                            contentDescription = section.label,
                            tint = contentColor,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = section.label,
                            color = contentColor,
                            fontSize = 15.5.sp,
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        if (section == TvSection.ROOMS && activeRoomCount > 0) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF22C55E))
                            )
                        }
                    }
                }
            }
        }

        // Right Content Pane + Compact Bottom Mini-Player
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (activeSection) {
                    TvSection.HOME -> TvHomeScreen(
                        youtubeViewModel = youtubeViewModel,
                        playerViewModel = playerViewModel,
                        onOpenPlayer = { showFullPlayer = true }
                    )
                    TvSection.SEARCH -> TvSearchScreen(
                        youtubeViewModel = youtubeViewModel,
                        onOpenPlayer = { showFullPlayer = true }
                    )
                    TvSection.LIBRARY -> TvLibraryScreen(
                        playerViewModel = playerViewModel,
                        onOpenPlayer = { showFullPlayer = true }
                    )
                    TvSection.ROOMS -> TvRoomsScreen(
                        roomViewModel = roomViewModel,
                        onOpenPlayer = { showFullPlayer = true }
                    )
                    TvSection.THEMES -> TvThemesScreen(settingsViewModel = settingsViewModel)
                    TvSection.SETTINGS -> TvSettingsScreen(
                        settingsViewModel = settingsViewModel,
                        authViewModel = authViewModel,
                        appUpdateViewModel = appUpdateViewModel
                    )
                }
            }

            val track = currentTrack
            if (track != null && activeSection != TvSection.ROOMS) {
                val maxDur = maxOf(durationMs, (track.durationSec * 1000).toLong()).coerceAtLeast(1000L)
                val progress = (positionMs.toFloat() / maxDur.toFloat()).coerceIn(0f, 1f)
                TvFocusableSurface(
                    onClick = { showFullPlayer = true },
                    shape = RoundedCornerShape(16.dp),
                    backgroundColor = Color(0xCC06183A),
                    focusAccent = theme.accent,
                    focusedScale = 1.015f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 12.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        LinearProgressIndicator(
                            progress = { progress },
                            color = theme.accent,
                            trackColor = Color.White.copy(alpha = 0.15f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF0A1D42)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!track.artUri.isNullOrBlank()) {
                                    AsyncImage(
                                        model = track.artUri,
                                        contentDescription = track.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = theme.accent)
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Ahora sonando:",
                                    color = theme.soft,
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = "${track.title} — ${track.artist}",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = theme.accent,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
