package com.gurru.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gurru.music.data.DownloadStatus
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.gurru.music.R
import com.gurru.music.data.YoutubeSearchResult
import com.gurru.music.ui.components.AddToYoutubePlaylistDialog
import com.gurru.music.ui.components.CreatePlaylistDialog
import com.gurru.music.ui.theme.GurruBackground
import com.gurru.music.ui.theme.GurruRowBackground
import com.gurru.music.ui.theme.LocalGurruTheme

/* Pestaña YouTube: búsqueda de música en línea, radio automática,
   reproducción con estado "Preparando…" y botón de descarga por canción. */
@Composable
fun YoutubeScreen(
    viewModel: YoutubeViewModel,
    downloadsViewModel: DownloadsViewModel? = null,
    onOpenPlayer: () -> Unit,
    onOpenArtist: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val theme       = LocalGurruTheme.current
    val query       by viewModel.query.collectAsState()
    val results     by viewModel.results.collectAsState()
    val artistCard  by viewModel.artistCard.collectAsState()
    val suggestedArtist by viewModel.suggestedArtist.collectAsState()
    val searching   by viewModel.searching.collectAsState()
    val prepState   by viewModel.prepareState.collectAsState()
    val recents     by viewModel.recents.collectAsState()
    val hideRecents by viewModel.hideRecents.collectAsState()
    val youtubeFavorites by viewModel.youtubeFavorites.collectAsState()
    val youtubePlaylists by viewModel.youtubePlaylists.collectAsState()
    val topPlayed by viewModel.topPlayed.collectAsState()
    val recommendations by viewModel.recommendations.collectAsState()
    val loadingRecommendations by viewModel.loadingRecommendations.collectAsState()
    val favIds = remember(youtubeFavorites) {
        youtubeFavorites.mapTo(HashSet()) { it.videoId }
    }
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Buscar, 1 = Para ti, 2 = Me gusta, 3 = Listas
    var selectedPlaylistId by remember { mutableStateOf<String?>(null) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var playlistTargetTrack by remember { mutableStateOf<YoutubeSearchResult?>(null) }

    LaunchedEffect(activeTab) {
        if (activeTab == 1) {
            viewModel.refreshRecommendations(force = false)
        }
    }

    val downloads by downloadsViewModel?.downloads?.collectAsState() ?: remember { mutableStateOf(emptyList()) }
    val activeDownloads = remember(downloads) {
        downloads.filter { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.PREPARING }
            .associate { it.videoId to it.progress }
    }
    val completedIds = remember(downloads) {
        downloads.filter { it.status == DownloadStatus.COMPLETED }.map { it.videoId }.toSet()
    }

    if (showCreatePlaylist) {
        CreatePlaylistDialog(
            title = "Nueva playlist de YouTube",
            onDismiss = { showCreatePlaylist = false },
            onCreate = { name -> viewModel.createPlaylist(name) }
        )
    }

    playlistTargetTrack?.let { target ->
        AddToYoutubePlaylistDialog(
            item = target,
            playlists = youtubePlaylists,
            onAddTrack = { plId -> viewModel.addTrackToPlaylist(plId, target) },
            onCreatePlaylist = { name -> viewModel.createPlaylist(name) },
            onDismiss = { playlistTargetTrack = null }
        )
    }

    // Atrás: cierra playlist abierta o borra búsqueda activa
    BackHandler(enabled = activeTab == 3 && selectedPlaylistId != null) {
        selectedPlaylistId = null
    }
    BackHandler(enabled = (activeTab == 0) && (query.isNotBlank() || results.isNotEmpty())) {
        viewModel.clearSearch()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .background(GurruBackground)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {

            // ── Cabecera: logo + buscador ───────────────────────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.logo),
                    contentDescription = "Gurru Music",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .shadow(12.dp, RoundedCornerShape(12.dp))
                )
                Spacer(modifier = Modifier.width(10.dp))
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .clip(RoundedCornerShape(23.dp))
                        .background(GurruRowBackground)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Buscar en YouTube",
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { viewModel.setQuery(it) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                activeTab = 0
                                viewModel.search()
                            }),
                            textStyle = TextStyle(
                                color = Color.White,
                                fontSize = 15.sp
                            ),
                            cursorBrush = SolidColor(theme.accent),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = { viewModel.clearSearch() },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Borrar",
                                tint = theme.soft,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(onClick = {
                    activeTab = 0
                    viewModel.search()
                }) {
                    if (searching) {
                        CircularProgressIndicator(
                            color     = theme.accent,
                            modifier  = Modifier.size(22.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = "Buscar",
                            tint   = theme.accent,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }

            // ── Pestañas: Buscar | Para ti | Me gusta | Listas ──────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 6.dp, start = 12.dp, end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val tabs = listOf(
                    "Buscar",
                    "Para ti",
                    "Me gusta (${youtubeFavorites.size})",
                    "Listas (${youtubePlaylists.size})"
                )
                tabs.forEachIndexed { idx, label ->
                    val selected = activeTab == idx
                    Column(
                        modifier = Modifier
                            .clickable {
                                activeTab = idx
                                if (idx != 3) selectedPlaylistId = null
                            }
                            .padding(horizontal = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = label,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) Color.White else theme.soft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp, bottom = 9.dp)
                        )
                        Box(
                            modifier = Modifier
                                .width(64.dp)
                                .height(2.5.dp)
                                .background(if (selected) theme.accent else Color.Transparent)
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(theme.softBlue.copy(alpha = 0.18f))
            )

            // ── Contenido según pestaña activa ──────────────────────────────
            if (activeTab == 3) {
                val openPlaylist = youtubePlaylists.firstOrNull { it.id == selectedPlaylistId }
                if (openPlaylist != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { selectedPlaylistId = null }) {
                                Icon(
                                    imageVector = Icons.Default.ArrowBack,
                                    contentDescription = "Atrás",
                                    tint = Color.White
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = openPlaylist.name,
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${openPlaylist.tracks.size} canciones",
                                    color = theme.soft,
                                    fontSize = 12.5.sp
                                )
                            }
                            if (openPlaylist.tracks.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(theme.accent.copy(alpha = 0.16f))
                                        .clickable { viewModel.playPlaylist(openPlaylist, 0, onOpenPlayer) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        tint = theme.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Reproducir",
                                        color = theme.accent,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        if (openPlaylist.tracks.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 36.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Esta playlist está vacía. Usa el ícono + en cualquier canción para agregarla.",
                                    color = theme.soft.copy(alpha = 0.7f),
                                    fontSize = 13.5.sp
                                )
                            }
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                itemsIndexed(openPlaylist.tracks, key = { idx, it -> "pl-${openPlaylist.id}-$idx-${it.videoId}" }) { index, result ->
                                    YoutubeTrackRow(
                                        result           = result,
                                        onClick          = { viewModel.playPlaylist(openPlaylist, index, onOpenPlayer) },
                                        onDownload       = downloadsViewModel?.let { vm -> { vm.startDownload(result) } },
                                        downloadProgress = activeDownloads[result.videoId],
                                        isDownloaded     = completedIds.contains(result.videoId),
                                        isFavorite       = favIds.contains(result.videoId),
                                        onToggleFavorite = { viewModel.toggleFavorite(result) },
                                        onRemoveFromPlaylist = { viewModel.removeTrackFromPlaylist(openPlaylist.id, result.videoId) }
                                    )
                                }
                                item { Spacer(modifier = Modifier.height(12.dp)) }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp, bottom = 6.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(theme.accent.copy(alpha = 0.16f))
                                    .clickable { showCreatePlaylist = true }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Crear playlist",
                                    tint = theme.accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Crear playlist",
                                    color = theme.accent,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        if (youtubePlaylists.isEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 36.dp, start = 16.dp, end = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Aún no tienes playlists de YouTube. Crea una para organizar tu música.",
                                        color = theme.soft.copy(alpha = 0.7f),
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        } else {
                            items(youtubePlaylists, key = { it.id }) { pl ->
                                val cover = pl.tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { selectedPlaylistId = pl.id }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (cover != null) {
                                        AsyncImage(
                                            model = cover,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(52.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(GurruRowBackground)
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(52.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(theme.accent.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.QueueMusic,
                                                contentDescription = null,
                                                tint = theme.accent,
                                                modifier = Modifier.size(26.dp)
                                            )
                                        }
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(start = 10.dp)
                                    ) {
                                        Text(
                                            text = pl.name,
                                            fontSize = 15.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${pl.tracks.size} canciones",
                                            fontSize = 12.5.sp,
                                            color = theme.soft
                                        )
                                    }
                                    if (pl.tracks.isNotEmpty()) {
                                        IconButton(
                                            onClick = { viewModel.playPlaylist(pl, 0, onOpenPlayer) },
                                            modifier = Modifier
                                                .size(36.dp)
                                                .background(theme.accent, CircleShape)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = "Reproducir ${pl.name}",
                                                tint = GurruBackground,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { viewModel.deletePlaylist(pl.id) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Eliminar playlist",
                                            tint = theme.soft.copy(alpha = 0.65f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                        item { Spacer(modifier = Modifier.height(12.dp)) }
                    }
                }
            } else if (activeTab == 2) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp)
                ) {
                    if (youtubeFavorites.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 48.dp, start = 16.dp, end = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Aún no tienes canciones de YouTube en Me gusta",
                                    color = theme.soft.copy(alpha = 0.7f),
                                    fontSize = 14.5.sp
                                )
                            }
                        }
                    } else {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${youtubeFavorites.size} canciones en Me gusta",
                                    color = theme.soft,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(theme.accent.copy(alpha = 0.16f))
                                        .clickable { viewModel.playFavorites(0, onOpenPlayer) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        tint = theme.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Reproducir todo",
                                        color = theme.accent,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        itemsIndexed(youtubeFavorites, key = { idx, it -> "fav-$idx-${it.videoId}" }) { index, result ->
                            YoutubeTrackRow(
                                result           = result,
                                onClick          = { viewModel.playFavorites(index, onOpenPlayer) },
                                onDownload       = downloadsViewModel?.let { vm -> { vm.startDownload(result) } },
                                downloadProgress = activeDownloads[result.videoId],
                                isDownloaded     = completedIds.contains(result.videoId),
                                isFavorite       = true,
                                onToggleFavorite = { viewModel.toggleFavorite(result) },
                                onAddToPlaylist  = { playlistTargetTrack = result }
                            )
                        }
                    }
                    item { Spacer(modifier = Modifier.height(12.dp)) }
                }
            } else if (activeTab == 1) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp)
                ) {
                    if (topPlayed.isEmpty() && recommendations.isEmpty() && !loadingRecommendations) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 48.dp, start = 16.dp, end = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Escucha algunas canciones en YouTube y aquí verás tus más escuchadas y sugerencias personalizadas.",
                                    color = theme.soft.copy(alpha = 0.75f),
                                    fontSize = 14.5.sp
                                )
                            }
                        }
                    } else {
                        if (topPlayed.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Más escuchadas (${topPlayed.size})",
                                        color = theme.soft,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(theme.accent.copy(alpha = 0.16f))
                                            .clickable { viewModel.playTopPlayed(0, onOpenPlayer) }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            tint = theme.accent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Reproducir todo",
                                            color = theme.accent,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            itemsIndexed(topPlayed, key = { idx, it -> "top-$idx-${it.track.videoId}" }) { index, played ->
                                val result = played.track
                                YoutubeTrackRow(
                                    result           = result,
                                    onClick          = { viewModel.playTopPlayed(index, onOpenPlayer) },
                                    onDownload       = downloadsViewModel?.let { vm -> { vm.startDownload(result) } },
                                    downloadProgress = activeDownloads[result.videoId],
                                    isDownloaded     = completedIds.contains(result.videoId),
                                    isFavorite       = favIds.contains(result.videoId),
                                    onToggleFavorite = { viewModel.toggleFavorite(result) },
                                    onAddToPlaylist  = { playlistTargetTrack = result },
                                    subtitlePrefix   = "${played.playCount}x · "
                                )
                            }
                        }

                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 18.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Sugerencias para ti",
                                    color = theme.soft,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(GurruRowBackground)
                                        .clickable(enabled = !loadingRecommendations) { viewModel.refreshRecommendations(force = true) }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = "Actualizar sugerencias",
                                        tint = theme.soft,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Actualizar",
                                        color = theme.soft,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                if (recommendations.isNotEmpty()) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(theme.accent.copy(alpha = 0.16f))
                                            .clickable { viewModel.playRecommendations(0, onOpenPlayer) }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            tint = theme.accent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Reproducir",
                                            color = theme.accent,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        if (loadingRecommendations && recommendations.isEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        color = theme.accent,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            }
                        } else if (recommendations.isEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 20.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Aún no hay sugerencias disponibles. Toca Actualizar para buscar.",
                                        color = theme.soft.copy(alpha = 0.65f),
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        } else {
                            itemsIndexed(recommendations, key = { idx, it -> "sug-$idx-${it.videoId}" }) { index, result ->
                                YoutubeTrackRow(
                                    result           = result,
                                    onClick          = { viewModel.playRecommendations(index, onOpenPlayer) },
                                    onDownload       = downloadsViewModel?.let { vm -> { vm.startDownload(result) } },
                                    downloadProgress = activeDownloads[result.videoId],
                                    isDownloaded     = completedIds.contains(result.videoId),
                                    isFavorite       = favIds.contains(result.videoId),
                                    onToggleFavorite = { viewModel.toggleFavorite(result) },
                                    onAddToPlaylist  = { playlistTargetTrack = result }
                                )
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(12.dp)) }
                }
            } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp)
            ) {
                // ── Resultados de búsqueda ──────────────────────────────
                // Tarjeta del artista (Fase 4): arriba de las canciones
                // cuando la búsqueda es de un artista. Tocar abre su página.
                if (results.isNotEmpty() && (artistCard != null || suggestedArtist != null)) {
                    val card = artistCard ?: com.gurru.music.data.ArtistCardData(name = suggestedArtist!!)
                    item {
                        ArtistCard(
                            artist = card,
                            onClick = { onOpenArtist(card.name) }
                        )
                    }
                }

                if (results.isNotEmpty()) {
                    itemsIndexed(results, key = { idx, it -> "res-$idx-${it.videoId}" }) { _, result ->
                        YoutubeTrackRow(
                            result           = result,
                            onClick          = {
                                viewModel.play(result, fromSearch = true, onOpenPlayer = onOpenPlayer)
                            },
                            onDownload       = downloadsViewModel?.let { vm -> { vm.startDownload(result) } },
                            downloadProgress = activeDownloads[result.videoId],
                            isDownloaded     = completedIds.contains(result.videoId),
                            isFavorite       = favIds.contains(result.videoId),
                            onToggleFavorite = { viewModel.toggleFavorite(result) },
                            onAddToPlaylist  = { playlistTargetTrack = result }
                        )
                    }
                } else if (query.isBlank()) {
                    // ── Sin búsqueda activa: placeholder ───────────────
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Busca canciones, artistas o álbumes",
                                color = theme.soft.copy(alpha = 0.6f),
                                fontSize = 15.sp
                            )
                        }
                    }
                } else {
                    // ── Búsqueda sin resultados ────────────────────────
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Sin resultados para \"$query\"",
                                color = theme.soft.copy(alpha = 0.6f),
                                fontSize = 15.sp
                            )
                        }
                    }
                }

                // ── Recientes (con opción para esconder/mostrar) ────────
                if (recents.isNotEmpty()) {
                    if (hideRecents) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 20.dp),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(GurruRowBackground)
                                        .border(1.dp, theme.softBlue.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                                        .clickable { viewModel.setHideRecents(false) }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Visibility,
                                        contentDescription = "Mostrar escuchados recientes",
                                        tint = theme.accent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Mostrar escuchados recientes (${recents.size})",
                                        color = theme.soft,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    } else {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 20.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Escuchado recientemente",
                                    color = theme.soft,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(GurruRowBackground)
                                        .clickable { viewModel.setHideRecents(true) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VisibilityOff,
                                        contentDescription = "Esconder escuchados recientes",
                                        tint = theme.soft,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Ocultar",
                                        color = theme.soft,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        itemsIndexed(recents, key = { idx, it -> "rec-$idx-${it.videoId}" }) { _, result ->
                            YoutubeTrackRow(
                                result           = result,
                                onClick          = {
                                    // Los recientes NO se vuelven a agregar a recientes
                                    viewModel.play(result, fromSearch = false, onOpenPlayer = onOpenPlayer)
                                },
                                onDownload       = downloadsViewModel?.let { vm -> { vm.startDownload(result) } },
                                downloadProgress = activeDownloads[result.videoId],
                                isDownloaded     = completedIds.contains(result.videoId),
                                isFavorite       = favIds.contains(result.videoId),
                                onToggleFavorite = { viewModel.toggleFavorite(result) },
                                onAddToPlaylist  = { playlistTargetTrack = result }
                            )
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(12.dp)) }
            }
            }
        }

        // ── Overlay: Preparando… ───────────────────────────────────────────
        if (prepState is PrepareState.Preparing) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(GurruBackground.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color       = Color(0xFFFF4D6D),
                        strokeWidth = 3.dp,
                        modifier    = Modifier.size(52.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text       = "Preparando…",
                        color      = Color.White,
                        fontSize   = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // ── Overlay: Error ─────────────────────────────────────────────────
        if (prepState is PrepareState.Error) {
            val err = prepState as PrepareState.Error
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(GurruBackground.copy(alpha = 0.90f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .padding(32.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(GurruRowBackground)
                        .padding(24.dp)
                ) {
                    Icon(
                        Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint     = Color(0xFFFF4D6D),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text       = "No se pudo preparar la canción",
                        color      = Color.White,
                        fontSize   = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text     = err.message,
                        color    = Color(0xFFFF4D6D),
                        fontSize = 13.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Row {
                        OutlinedButton(
                            onClick = { viewModel.dismissError() },
                            border  = androidx.compose.foundation.BorderStroke(
                                1.dp, Color.White.copy(alpha = 0.4f)
                            )
                        ) {
                            Text("Cancelar", color = Color.White)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Button(
                            onClick = { viewModel.retry(err.result, onOpenPlayer) },
                            colors  = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFFF4D6D),
                                contentColor   = Color.White
                            )
                        ) {
                            Text("Reintentar", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

// ── Fila de resultado de YouTube ──────────────────────────────────────────────

/* Muestra: thumbnail 52×52, título, artista · duración y botón de descarga.
   Es pública para reusarla en la página del artista (Fase 4). */
@Composable
fun YoutubeTrackRow(
    result: YoutubeSearchResult,
    onClick: () -> Unit,
    onDownload: (() -> Unit)? = null,
    downloadProgress: Int? = null,
    isDownloaded: Boolean = false,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    subtitlePrefix: String = ""
) {
    val theme = LocalGurruTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model               = result.thumbnailUrl ?: R.drawable.logo,
            contentDescription  = null,
            contentScale        = ContentScale.Crop,
            placeholder         = painterResource(R.drawable.logo),
            error               = painterResource(R.drawable.logo),
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(GurruRowBackground)
                .border(1.dp, Color(0xFFFF4D6D).copy(alpha = 0.4f), RoundedCornerShape(8.dp))
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 10.dp)
        ) {
            Text(
                text       = result.title,
                fontSize   = 15.sp,
                fontWeight = FontWeight.Bold,
                color      = Color.White,
                maxLines   = 1,
                overflow   = TextOverflow.Ellipsis
            )
            Text(
                text     = "$subtitlePrefix${result.artist} · ${formatDuration(result.durationSec)}",
                fontSize = 12.5.sp,
                color    = theme.soft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // ── Botón de Me gusta ──────────────────────────────────────────
        if (onToggleFavorite != null) {
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = if (isFavorite) "Quitar de Me gusta" else "Me gusta",
                    tint = if (isFavorite) Color(0xFFFF4D6D) else theme.soft.copy(alpha = 0.7f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // ── Botón de agregar a playlist ────────────────────────────────
        if (onAddToPlaylist != null) {
            IconButton(
                onClick = onAddToPlaylist,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PlaylistAdd,
                    contentDescription = "Agregar a playlist",
                    tint = theme.soft.copy(alpha = 0.8f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // ── Botón de quitar de playlist ────────────────────────────────
        if (onRemoveFromPlaylist != null) {
            IconButton(
                onClick = onRemoveFromPlaylist,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Quitar de playlist",
                    tint = theme.soft.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // ── Botón de descarga ──────────────────────────────────────────
        if (onDownload != null) {
            when {
                downloadProgress != null -> {
                    // Descargando: círculo de progreso con porcentaje
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .padding(4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            progress = { (downloadProgress / 100f).coerceIn(0f, 1f) },
                            color = theme.accent,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = "$downloadProgress",
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
                isDownloaded -> {
                    // Ya descargada en el teléfono
                    Box(
                        modifier = Modifier
                            .size(38.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Descargada",
                            tint = Color(0xFF00E676),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                else -> {
                    // Lista para descargar
                    IconButton(
                        onClick = onDownload,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "Descargar",
                            tint = theme.soft,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

// ── Helpers ───────────────────────────────────────────────────────────────────

/* Tarjeta del artista: aparece arriba de los resultados cuando la búsqueda
   coincide con un artista. Muestra su foto oficial HD, nombre, oyentes/subtítulo
   y un botón estilizado para ver su Top 10 y discografía. */
@Composable
internal fun ArtistCard(
    artist: com.gurru.music.data.ArtistCardData,
    onClick: () -> Unit
) {
    val theme = LocalGurruTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(GurruRowBackground)
            .border(1.5.dp, theme.accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Foto circular del artista
        if (!artist.imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = artist.imageUrl,
                contentDescription = artist.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(62.dp)
                    .clip(CircleShape)
                    .border(2.dp, theme.accent, CircleShape)
                    .background(theme.accent.copy(alpha = 0.15f))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(62.dp)
                    .clip(CircleShape)
                    .background(theme.accent.copy(alpha = 0.2f))
                    .border(1.5.dp, theme.accent.copy(alpha = 0.6f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    tint = theme.accent,
                    modifier = Modifier.size(34.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 14.dp, end = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(theme.accent.copy(alpha = 0.18f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "ARTISTA",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = theme.accent,
                        letterSpacing = 0.5.sp
                    )
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = artist.name,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = artist.subtitle ?: "Ver canciones más escuchadas y álbumes",
                fontSize = 12.5.sp,
                color = theme.soft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(theme.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.ArrowForward,
                contentDescription = "Ver artista",
                tint = theme.accent,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun formatDuration(secs: Double): String {
    val total = secs.toLong().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0)
        "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    else
        "$m:${s.toString().padStart(2, '0')}"
}
