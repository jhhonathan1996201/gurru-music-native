package com.gurru.music.ui.tv

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.gurru.music.data.Track
import com.gurru.music.data.YoutubeSearchResult
import com.gurru.music.player.PlayerViewModel
import com.gurru.music.ui.YoutubeViewModel
import com.gurru.music.ui.theme.LocalGurruTheme

@Composable
fun TvHomeScreen(
    youtubeViewModel: YoutubeViewModel,
    playerViewModel: PlayerViewModel,
    onOpenPlayer: () -> Unit
) {
    val theme = LocalGurruTheme.current
    val recents by youtubeViewModel.recents.collectAsState()
    val homeFeed by youtubeViewModel.homeFeed.collectAsState()
    val recommendations by youtubeViewModel.recommendations.collectAsState()
    val youtubeFavorites by youtubeViewModel.youtubeFavorites.collectAsState()
    val youtubePlaylists by youtubeViewModel.youtubePlaylists.collectAsState()
    val localTracks by playerViewModel.tracks.collectAsState()
    val loadingHome by youtubeViewModel.loadingHome.collectAsState()

    LaunchedEffect(Unit) {
        youtubeViewModel.loadHomeFeed(force = false)
        youtubeViewModel.refreshRecommendations(force = false)
    }

    val recentRow = remember(recents, homeFeed.quickPicks, homeFeed.trending) {
        val merged = LinkedHashMap<String, YoutubeSearchResult>()
        recents.forEach { merged.putIfAbsent(it.videoId, it) }
        homeFeed.quickPicks.forEach { merged.putIfAbsent(it.videoId, it) }
        homeFeed.trending.forEach { merged.putIfAbsent(it.videoId, it) }
        merged.values.take(12).toList()
    }
    val recommendedRow = remember(recommendations, youtubeFavorites, homeFeed.trending) {
        val merged = LinkedHashMap<String, YoutubeSearchResult>()
        recommendations.forEach { merged.putIfAbsent(it.videoId, it) }
        youtubeFavorites.forEach { merged.putIfAbsent(it.videoId, it) }
        homeFeed.trending.forEach { merged.putIfAbsent(it.videoId, it) }
        merged.values.take(12).toList()
    }
    val hiResLocal = remember(localTracks) {
        localTracks.filter { it.isHiRes || it.isLossless }.take(12)
    }
    val heroArt = recentRow.firstOrNull()?.thumbnailUrl ?: recommendedRow.firstOrNull()?.thumbnailUrl

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // Hero Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                theme.accent2.copy(alpha = 0.45f),
                                Color(0xFF0A1F4A),
                                Color(0xFF07132E)
                            )
                        )
                    )
            ) {
                if (!heroArt.isNullOrBlank()) {
                    AsyncImage(
                        model = heroArt,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = 0.35f,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color(0xE604163C),
                                    Color(0xB304163C),
                                    Color(0x3304163C)
                                )
                            )
                        )
                        .padding(horizontal = 28.dp, vertical = 24.dp)
                ) {
                    Column(
                        modifier = Modifier.align(Alignment.CenterStart),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Escuchar ahora · Mix para ti",
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "YouTube Music & Hi-Res Local",
                            color = theme.soft,
                            fontSize = 15.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        TvFocusableSurface(
                            onClick = {
                                when {
                                    recentRow.isNotEmpty() -> youtubeViewModel.playTrackList(recentRow, 0, onOpenPlayer)
                                    recommendedRow.isNotEmpty() -> youtubeViewModel.playTrackList(recommendedRow, 0, onOpenPlayer)
                                    localTracks.isNotEmpty() -> {
                                        playerViewModel.playQueue(localTracks, 0)
                                        onOpenPlayer()
                                    }
                                }
                            },
                            shape = RoundedCornerShape(28.dp),
                            backgroundColor = theme.accent,
                            focusedBackgroundColor = theme.accent,
                            focusAccent = Color.White,
                            focusedScale = 1.07f
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = Color(0xFF04163C),
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Reproducir",
                                    color = Color(0xFF04163C),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 16.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Shelf 1: Escuchado recientemente
        item {
            TvSectionHeader(
                title = "Escuchado recientemente",
                loading = loadingHome && recentRow.isEmpty(),
                accent = theme.accent
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (recentRow.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Busca canciones en la pestaña Buscar o recarga el inicio.",
                        color = theme.soft.copy(alpha = 0.7f),
                        fontSize = 14.sp
                    )
                    TvFocusableSurface(
                        onClick = {
                            youtubeViewModel.loadHomeFeed(force = true)
                            youtubeViewModel.refreshRecommendations(force = true)
                        },
                        shape = RoundedCornerShape(12.dp),
                        backgroundColor = Color(0x1CFFFFFF),
                        focusAccent = theme.accent
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Recargar", tint = theme.accent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Recargar", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(end = 24.dp)
                ) {
                    itemsIndexed(recentRow, key = { idx, it -> "tv_rec_${idx}_${it.videoId}" }) { idx, track ->
                        TvAlbumCard(
                            title = track.title,
                            subtitle = track.artist,
                            thumbnailUrl = track.thumbnailUrl,
                            badge = null,
                            accent = theme.accent,
                            onClick = {
                                youtubeViewModel.playTrackList(recentRow, idx, onOpenPlayer)
                            }
                        )
                    }
                }
            }
        }

        // Shelf 2: Recomendados para ti
        if (recommendedRow.isNotEmpty()) {
            item {
                TvSectionHeader(title = "Recomendados para ti", loading = false, accent = theme.accent)
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(end = 24.dp)
                ) {
                    itemsIndexed(recommendedRow, key = { idx, it -> "tv_recom_${idx}_${it.videoId}" }) { idx, track ->
                        TvAlbumCard(
                            title = track.title,
                            subtitle = track.artist,
                            thumbnailUrl = track.thumbnailUrl,
                            badge = null,
                            accent = theme.accent,
                            onClick = {
                                youtubeViewModel.playTrackList(recommendedRow, idx, onOpenPlayer)
                            }
                        )
                    }
                }
            }
        }

        // Shelf 3: Tus listas y Hi-Res FLAC
        if (youtubePlaylists.isNotEmpty() || hiResLocal.isNotEmpty()) {
            item {
                TvSectionHeader(title = "Tus listas y Hi-Res FLAC", loading = false, accent = theme.accent)
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(end = 24.dp)
                ) {
                    itemsIndexed(youtubePlaylists, key = { idx, pl -> "tv_pl_${idx}_${pl.id}" }) { _, pl ->
                        TvAlbumCard(
                            title = pl.name,
                            subtitle = "${pl.tracks.size} canciones",
                            thumbnailUrl = pl.tracks.firstOrNull()?.thumbnailUrl,
                            badge = "LISTA",
                            accent = theme.accent,
                            onClick = {
                                if (pl.tracks.isNotEmpty()) {
                                    youtubeViewModel.playPlaylist(pl, 0, onOpenPlayer)
                                }
                            }
                        )
                    }
                    itemsIndexed(hiResLocal, key = { idx, t -> "tv_hr_${idx}_${t.id}" }) { idx, track ->
                        TvAlbumCard(
                            title = track.title,
                            subtitle = track.artist,
                            thumbnailUrl = track.artUri,
                            badge = if (track.isHiRes) "HI-RES" else "FLAC",
                            accent = theme.accent,
                            onClick = {
                                playerViewModel.playQueue(hiResLocal, idx)
                                onOpenPlayer()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvSectionHeader(title: String, loading: Boolean, accent: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
        if (loading) {
            Spacer(modifier = Modifier.width(12.dp))
            CircularProgressIndicator(
                color = accent,
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp
            )
        }
    }
}

@Composable
private fun TvAlbumCard(
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    badge: String?,
    accent: Color,
    onClick: () -> Unit
) {
    TvFocusableSurface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        backgroundColor = Color(0x14FFFFFF),
        focusAccent = accent,
        focusedScale = 1.06f,
        modifier = Modifier.width(168.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(142.dp)
                    .background(Color(0xFF0A1D42)),
                contentAlignment = Alignment.Center
            ) {
                if (!thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = thumbnailUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(44.dp)
                    )
                }
                if (!badge.isNullOrBlank()) {
                    val isHiRes = badge == "HI-RES"
                    val badgeBg = if (isHiRes) Color(0xFFFBBF24) else accent
                    Text(
                        text = badge,
                        color = Color(0xFF04163C),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun TvSearchScreen(
    youtubeViewModel: YoutubeViewModel,
    onOpenPlayer: () -> Unit
) {
    val theme = LocalGurruTheme.current
    val query by youtubeViewModel.query.collectAsState()
    val results by youtubeViewModel.results.collectAsState()
    val searching by youtubeViewModel.searching.collectAsState()

    val quickMoods = listOf(
        "Lo mejor 2026",
        "Rock en español",
        "Electrónica",
        "Lo-Fi",
        "Reggaetón",
        "Clásicos"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 22.dp)
    ) {
        Text(
            text = "Buscar música online",
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { youtubeViewModel.setQuery(it) },
                placeholder = { Text("Buscar canción, artista o álbum...", color = theme.soft.copy(alpha = 0.65f)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { youtubeViewModel.search() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = theme.accent,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                modifier = Modifier.weight(1f)
            )
            TvFocusableSurface(
                onClick = { youtubeViewModel.search() },
                shape = RoundedCornerShape(14.dp),
                backgroundColor = theme.accent,
                focusedBackgroundColor = theme.accent,
                focusAccent = Color.White
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (searching) {
                        CircularProgressIndicator(
                            color = Color(0xFF04163C),
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Default.Search, contentDescription = "Buscar", tint = Color(0xFF04163C))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Buscar", color = Color(0xFF04163C), fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(quickMoods, key = { idx, m -> "mood_${idx}_$m" }) { _, mood ->
                TvFocusableSurface(
                    onClick = {
                        youtubeViewModel.setQuery(mood)
                        youtubeViewModel.search()
                    },
                    shape = RoundedCornerShape(20.dp),
                    backgroundColor = Color(0x18FFFFFF),
                    focusAccent = theme.accent
                ) {
                    Text(
                        text = mood,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            itemsIndexed(results, key = { idx, r -> "tv_sr_${idx}_${r.videoId}" }) { _, result ->
                TvFocusableSurface(
                    onClick = {
                        youtubeViewModel.play(result, fromSearch = true, onOpenPlayer = onOpenPlayer)
                    },
                    shape = RoundedCornerShape(14.dp),
                    backgroundColor = Color(0x14FFFFFF),
                    focusAccent = theme.accent,
                    focusedScale = 1.02f,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF0A1D42)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!result.thumbnailUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = result.thumbnailUrl,
                                    contentDescription = result.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(Icons.Default.MusicNote, contentDescription = null, tint = theme.accent)
                            }
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = result.title,
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = result.artist,
                                color = theme.soft,
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Reproducir",
                            tint = theme.accent,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TvLibraryScreen(
    playerViewModel: PlayerViewModel,
    onOpenPlayer: () -> Unit
) {
    val theme = LocalGurruTheme.current
    val tracks by playerViewModel.tracks.collectAsState()
    val localFavIds by playerViewModel.localFavoriteIds.collectAsState()
    val scanning by playerViewModel.scanning.collectAsState()
    val hasPermission by playerViewModel.hasPermission.collectAsState()
    var filter by remember { mutableIntStateOf(0) } // 0=Todas, 1=Hi-Res/FLAC, 2=Favoritas

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        playerViewModel.onPermissionResult(granted)
    }

    val filtered: List<Track> = remember(tracks, localFavIds, filter) {
        when (filter) {
            1 -> tracks.filter { it.isHiRes || it.isLossless }
            2 -> tracks.filter { localFavIds.contains(it.id) }
            else -> tracks
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 22.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Biblioteca Local & Hi-Res",
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "${tracks.size} canciones · ${tracks.count { it.isHiRes }} HI-RES",
                    color = theme.soft,
                    fontSize = 13.5.sp
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvFocusableSurface(
                    onClick = {
                        if (filtered.isNotEmpty()) {
                            playerViewModel.playQueue(filtered, 0)
                            onOpenPlayer()
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    backgroundColor = theme.accent,
                    focusedBackgroundColor = theme.accent,
                    focusAccent = Color.White
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color(0xFF04163C))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reproducir todo", color = Color(0xFF04163C), fontWeight = FontWeight.Bold)
                    }
                }
                TvFocusableSurface(
                    onClick = {
                        if (filtered.isNotEmpty()) {
                            playerViewModel.playQueue(filtered.shuffled(), 0)
                            onOpenPlayer()
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    backgroundColor = Color(0x18FFFFFF),
                    focusAccent = theme.accent
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Shuffle, contentDescription = null, tint = Color.White)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Aleatorio", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
                TvFocusableSurface(
                    onClick = { playerViewModel.scanLibrary() },
                    shape = RoundedCornerShape(14.dp),
                    backgroundColor = Color(0x18FFFFFF),
                    focusAccent = theme.accent
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reescanear", tint = Color.White)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (scanning) "..." else "Escanear", color = Color.White)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Todas", "Hi-Res / FLAC", "Favoritas").forEachIndexed { idx, label ->
                TvFocusableSurface(
                    onClick = { filter = idx },
                    selected = filter == idx,
                    shape = RoundedCornerShape(18.dp),
                    focusAccent = theme.accent
                ) {
                    Text(
                        text = label,
                        color = if (filter == idx) theme.accent else Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        if (!hasPermission) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x16FFFFFF))
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Necesitamos permiso para leer la música guardada en tu TV o USB.",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                TvFocusableSurface(
                    onClick = { permissionLauncher.launch(playerViewModel.requiredPermission()) },
                    shape = RoundedCornerShape(14.dp),
                    backgroundColor = theme.accent,
                    focusedBackgroundColor = theme.accent,
                    focusAccent = Color.White
                ) {
                    Text(
                        text = "Conceder permiso de almacenamiento",
                        color = Color(0xFF04163C),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                    )
                }
            }
        } else if (filtered.isEmpty()) {
            Text(
                text = "No se encontraron canciones locales en esta categoría.",
                color = theme.soft.copy(alpha = 0.7f),
                fontSize = 14.sp
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                itemsIndexed(filtered, key = { idx, t -> "tv_lib_${idx}_${t.id}" }) { idx, track ->
                    TvFocusableSurface(
                        onClick = {
                            playerViewModel.playQueue(filtered, idx)
                            onOpenPlayer()
                        },
                        shape = RoundedCornerShape(14.dp),
                        backgroundColor = Color(0x14FFFFFF),
                        focusAccent = theme.accent,
                        focusedScale = 1.02f,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = track.title,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (track.qualityBadge.isNotBlank()) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        val bColor = if (track.isHiRes) Color(0xFFFBBF24) else theme.accent
                                        Text(
                                            text = track.qualityBadge,
                                            color = Color(0xFF04163C),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(bColor)
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "${track.artist} · ${track.album.ifBlank { track.audioFormat }}",
                                    color = theme.soft,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = formatTvDuration((track.durationSec * 1000).toLong()),
                                color = theme.soft,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
