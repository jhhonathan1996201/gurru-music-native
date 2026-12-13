package com.gurru.music.ui

import android.app.Activity
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.gurru.music.R
import com.gurru.music.data.LibrarySortOrder
import com.gurru.music.data.MetadataRepairProgress
import com.gurru.music.data.Track
import com.gurru.music.player.PlayerViewModel
import com.gurru.music.ui.components.AddToLocalPlaylistDialog
import com.gurru.music.ui.components.CreatePlaylistDialog
import com.gurru.music.ui.theme.GurruBackground
import com.gurru.music.ui.theme.GurruDialogBackground
import com.gurru.music.ui.theme.GurruRowBackground
import com.gurru.music.ui.theme.LocalGurruTheme

/* Sub-pestañas de la Biblioteca, igual que en la app actual. */
enum class LibTab(val label: String) {
    TRACKS("Pistas"),
    ALBUMS("Álbumes"),
    PLAYLISTS("Listas"),
    ARTISTS("Artistas"),
    FOLDERS("Carpetas")
}

private data class DrillGroup(
    val tab: LibTab,
    val name: String,
    val tracks: List<Track>,
    val playlistId: String? = null
)

private data class Group(val name: String, val tracks: List<Track>)

@Composable
fun LibraryScreen(
    viewModel: PlayerViewModel,
    downloadsViewModel: DownloadsViewModel? = null,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalGurruTheme.current
    val context = LocalContext.current
    val tracks by viewModel.tracks.collectAsState()
    val scanning by viewModel.scanning.collectAsState()
    val hasPermission by viewModel.hasPermission.collectAsState()
    val query by viewModel.query.collectAsState()
    val localFavoriteIds by viewModel.localFavoriteIds.collectAsState()
    val localPlaylists by viewModel.localPlaylists.collectAsState()
    val sortOrder by viewModel.sortOrder.collectAsState()
    val repairProgress by downloadsViewModel?.repairProgress?.collectAsState()
        ?: remember { mutableStateOf(MetadataRepairProgress()) }
    var tab by remember { mutableStateOf(LibTab.TRACKS) }
    var drill by remember { mutableStateOf<DrillGroup?>(null) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var showRepairDialog by remember { mutableStateOf(false) }
    var onlyHiRes by remember { mutableStateOf(false) }
    var playlistTargetTrack by remember { mutableStateOf<Track?>(null) }
    val hiResCount = remember(tracks) { tracks.count { it.isLossless } }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> viewModel.onPermissionResult(granted) }

    val writePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            downloadsViewModel?.retryPendingRepairs(onFinished = { viewModel.scanLibrary() })
        }
    }

    LaunchedEffect(repairProgress.pendingPermissionUris, repairProgress.running, showRepairDialog) {
        val uris = repairProgress.pendingPermissionUris
        if (showRepairDialog && !repairProgress.running && uris.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val pendingIntent = MediaStore.createWriteRequest(context.contentResolver, uris)
                writePermissionLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
            }
        }
    }

    LaunchedEffect(Unit) { viewModel.checkPermission() }

    val pendingAlbum by viewModel.pendingLibraryAlbum.collectAsState()
    LaunchedEffect(pendingAlbum, tracks) {
        val albumName = pendingAlbum ?: return@LaunchedEffect
        val albumTracks = tracks.filter { it.album.equals(albumName, ignoreCase = true) }
        if (albumTracks.isNotEmpty()) {
            tab = LibTab.ALBUMS
            drill = DrillGroup(LibTab.ALBUMS, albumTracks.first().album, albumTracks)
            viewModel.consumePendingLibraryAlbum()
        }
    }

    /* Atrás: primero cierra el grupo abierto; en la Biblioteca
       principal minimiza la app en vez de salir (como en la app
       actual, para que la música siga sonando). */
    val activity = context as? Activity
    BackHandler(enabled = drill != null) { drill = null }
    BackHandler(enabled = drill == null) { activity?.moveTaskToBack(true) }

    val filtered = remember(tracks, query, sortOrder, onlyHiRes) {
        val hiResFiltered = if (onlyHiRes) tracks.filter { it.isLossless } else tracks
        val matching = if (query.isBlank()) {
            hiResFiltered
        } else {
            val q = query.trim().lowercase()
            hiResFiltered.filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.album.lowercase().contains(q)
            }
        }
        sortTracks(matching, sortOrder)
    }

    if (showCreatePlaylist) {
        CreatePlaylistDialog(
            title = "Nueva playlist local",
            onDismiss = { showCreatePlaylist = false },
            onCreate = { name -> viewModel.createLocalPlaylist(name) }
        )
    }

    if (showRepairDialog && downloadsViewModel != null) {
        AlertDialog(
            onDismissRequest = { if (!repairProgress.running) showRepairDialog = false },
            containerColor = GurruDialogBackground,
            tonalElevation = 0.dp,
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = {
                Text(
                    text = "Componer metadatos y portadas",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Busca automáticamente título, artista, álbum y portada HD para tus canciones descargadas o locales (.m4a y .mp3).",
                        color = theme.soft.copy(alpha = 0.9f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    if (repairProgress.running) {
                        val pct = if (repairProgress.total > 0) {
                            repairProgress.done.toFloat() / repairProgress.total.toFloat()
                        } else 0f
                        LinearProgressIndicator(
                            progress = { pct.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = theme.accent,
                            trackColor = Color.White.copy(alpha = 0.16f)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Procesando ${repairProgress.done}/${repairProgress.total}: ${repairProgress.currentTitle}",
                            color = theme.accent,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        repairProgress.summaryMessage?.let { msg ->
                            Text(
                                text = msg,
                                color = theme.accent,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(bottom = 10.dp)
                            )
                        }
                        Button(
                            onClick = {
                                downloadsViewModel.repairLocalTracks(
                                    tracks = tracks,
                                    onlyMissing = true,
                                    onFinished = { viewModel.scanLibrary() }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = theme.accent,
                                contentColor = GurruBackground
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Completar solo las incompletas", fontWeight = FontWeight.Bold)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                downloadsViewModel.repairLocalTracks(
                                    tracks = tracks,
                                    onlyMissing = false,
                                    onFinished = { viewModel.scanLibrary() }
                                )
                            },
                            border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Reescribir todas (${tracks.size})", color = theme.accent, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        downloadsViewModel.clearRepairSummary()
                        showRepairDialog = false
                    },
                    enabled = !repairProgress.running
                ) {
                    Text("Cerrar", color = theme.soft)
                }
            }
        )
    }

    playlistTargetTrack?.let { target ->
        AddToLocalPlaylistDialog(
            track = target,
            playlists = localPlaylists,
            onAddTrack = { playlistId -> viewModel.addTrackToLocalPlaylist(playlistId, target.id) },
            onCreatePlaylist = { name -> viewModel.createLocalPlaylist(name) },
            onDismiss = { playlistTargetTrack = null }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .background(GurruBackground)
            .padding(horizontal = 12.dp)
    ) {
        /* Logo + búsqueda, como en la app actual. */
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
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
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = theme.soft,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Buscar",
                            color = theme.soft.copy(alpha = 0.7f),
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { viewModel.setQuery(it) },
                        singleLine = true,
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
                        onClick = { viewModel.setQuery("") },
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
            if (hasPermission) {
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(
                    onClick = { viewModel.scanLibrary() },
                    enabled = !scanning,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(GurruRowBackground)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Reescanear biblioteca",
                        tint = if (scanning) theme.accent else theme.soft,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        /* Sub-pestañas, con su línea inferior, como en la app actual. */
        Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                for (t in LibTab.entries) {
                    val active = t == tab
                    Column(
                        modifier = Modifier
                            .clickable { tab = t; drill = null }
                            .padding(horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = t.label,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (active) Color.White else theme.soft,
                            modifier = Modifier.padding(top = 8.dp, bottom = 9.dp)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .background(if (active) theme.accent else Color.Transparent)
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
        }

        if (hasPermission && tracks.isNotEmpty() && drill == null && tab != LibTab.PLAYLISTS) {
            LibrarySortBar(
                sortOrder = sortOrder,
                onlyHiRes = onlyHiRes,
                hiResCount = hiResCount,
                onSelect = { viewModel.setSortOrder(it) },
                onToggleHiRes = { onlyHiRes = !onlyHiRes }
            )
        }

        when {
            !hasPermission -> {
                PermissionBox(onRequest = { launcher.launch(viewModel.requiredPermission()) })
            }
            scanning && tracks.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Buscando tu música en el teléfono…", color = theme.soft, fontSize = 15.sp)
                }
            }
            tracks.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Biblioteca vacía", color = Color.White, fontSize = 18.sp)
                }
            }
            drill != null -> {
                val activeDrill = when {
                    drill!!.tab == LibTab.PLAYLISTS && drill!!.playlistId == null && drill!!.name == "Me gusta" -> {
                        val byId = filtered.associateBy { it.id }
                        val liked = localFavoriteIds.mapNotNull { byId[it] }
                        drill!!.copy(tracks = liked)
                    }
                    drill!!.tab == LibTab.PLAYLISTS && drill!!.playlistId != null -> {
                        val pl = localPlaylists.firstOrNull { it.id == drill!!.playlistId }
                        val byId = filtered.associateBy { it.id }
                        val items = pl?.trackIds?.mapNotNull { byId[it] } ?: emptyList()
                        drill!!.copy(name = pl?.name ?: drill!!.name, tracks = items)
                    }
                    else -> {
                        drill!!.copy(tracks = sortTracks(drill!!.tracks, sortOrder))
                    }
                }
                DrillList(
                    group = activeDrill,
                    viewModel = viewModel,
                    onBack = { drill = null },
                    onOpenPlayer = onOpenPlayer,
                    onAddToPlaylist = { playlistTargetTrack = it },
                    onRemoveFromPlaylist = activeDrill.playlistId?.let { plId ->
                        { track -> viewModel.removeTrackFromLocalPlaylist(plId, track.id) }
                    }
                )
            }
            tab == LibTab.TRACKS -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (filtered.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(theme.accent)
                                    .clickable {
                                        viewModel.playQueue(filtered, 0)
                                        onOpenPlayer()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = GurruBackground,
                                    modifier = Modifier.size(19.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Reproducir todo",
                                    color = GurruBackground,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(GurruRowBackground)
                                    .border(1.dp, theme.accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                    .clickable {
                                        viewModel.playQueue(filtered.shuffled(), 0)
                                        onOpenPlayer()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shuffle,
                                    contentDescription = "Aleatorio",
                                    tint = theme.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Aleatorio",
                                    color = Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (downloadsViewModel != null) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(GurruRowBackground)
                                        .border(1.dp, theme.softBlue.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
                                        .clickable { showRepairDialog = true }
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AutoFixHigh,
                                        contentDescription = "Componer metadatos",
                                        tint = theme.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                    if (onlyHiRes && filtered.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.GraphicEq,
                                contentDescription = null,
                                tint = Color(0xFFFFD54F),
                                modifier = Modifier.size(42.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "No se encontraron archivos FLAC / Hi-Res",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Copia música en formato .flac, .wav, .alac o .aiff en la carpeta Music o Download de tu teléfono y toca Reescanear.",
                                color = theme.soft,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { viewModel.scanLibrary() },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = theme.accent,
                                        contentColor = GurruBackground
                                    )
                                ) {
                                    Text("Reescanear", fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = { onlyHiRes = false },
                                    border = BorderStroke(1.dp, theme.softBlue.copy(alpha = 0.4f))
                                ) {
                                    Text("Ver todas", color = Color.White)
                                }
                            }
                        }
                    } else {
                        TrackList(
                            tracks = filtered,
                            viewModel = viewModel,
                            onOpenPlayer = onOpenPlayer,
                            onAddToPlaylist = { playlistTargetTrack = it }
                        )
                    }
                }
            }
            tab == LibTab.PLAYLISTS -> {
                val byId = remember(filtered) { filtered.associateBy { it.id } }
                val likedTracks = remember(localFavoriteIds, byId) {
                    localFavoriteIds.mapNotNull { byId[it] }
                }
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 6.dp)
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

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    drill = DrillGroup(LibTab.PLAYLISTS, "Me gusta", likedTracks)
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFFFF4D6D).copy(alpha = 0.22f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Favorite,
                                    contentDescription = "Me gusta",
                                    tint = Color(0xFFFF4D6D),
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 10.dp)
                            ) {
                                Text(
                                    text = "Me gusta",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${likedTracks.size} canciones",
                                    fontSize = 12.5.sp,
                                    color = theme.soft
                                )
                            }
                            if (likedTracks.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        viewModel.playQueue(likedTracks, 0)
                                        onOpenPlayer()
                                    },
                                    modifier = Modifier
                                        .size(40.dp)
                                        .background(theme.accent, CircleShape)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "Reproducir Me gusta",
                                        tint = GurruBackground,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            } else {
                                Text(text = "›", fontSize = 18.sp, color = theme.soft)
                            }
                        }
                    }

                    items(localPlaylists, key = { it.id }) { pl ->
                        val plTracks = pl.trackIds.mapNotNull { byId[it] }
                        val coverUri = plTracks.firstOrNull { !it.artUri.isNullOrBlank() }?.artUri
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    drill = DrillGroup(
                                        tab = LibTab.PLAYLISTS,
                                        name = pl.name,
                                        tracks = plTracks,
                                        playlistId = pl.id
                                    )
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (coverUri != null) {
                                AsyncImage(
                                    model = coverUri,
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
                                    text = "${plTracks.size} canciones",
                                    fontSize = 12.5.sp,
                                    color = theme.soft
                                )
                            }
                            if (plTracks.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        viewModel.playQueue(plTracks, 0)
                                        onOpenPlayer()
                                    },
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
                                onClick = { viewModel.deleteLocalPlaylist(pl.id) },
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

                    if (likedTracks.isEmpty() && localPlaylists.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "Crea una playlist o toca el corazón en tus canciones locales",
                                    color = theme.soft.copy(alpha = 0.7f),
                                    fontSize = 13.5.sp
                                )
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(12.dp)) }
                }
            }
            else -> {
                val groups = remember(filtered, tab, sortOrder) {
                    when (tab) {
                        LibTab.ALBUMS -> groupBy(filtered, sortOrder) { if (it.album.isBlank()) "Sin álbum" else it.album }
                        LibTab.ARTISTS -> groupBy(filtered, sortOrder) { it.artist }
                        LibTab.FOLDERS -> groupBy(filtered, sortOrder) { it.folder }
                        else -> emptyList()
                    }
                }
                GroupList(
                    groups = groups,
                    onGroup = { drill = DrillGroup(tab, it.name, it.tracks) }
                )
            }
        }
    }
}

private fun sortTracks(tracks: List<Track>, sortOrder: LibrarySortOrder): List<Track> = when (sortOrder) {
    LibrarySortOrder.ALPHABETICAL -> tracks.sortedBy { it.title.lowercase() }
    LibrarySortOrder.RECENT -> tracks.sortedWith(
        compareByDescending<Track> { it.dateAddedSec }.thenBy { it.title.lowercase() }
    )
}

private fun groupBy(tracks: List<Track>, sortOrder: LibrarySortOrder, key: (Track) -> String): List<Group> {
    val groups = tracks.groupBy(key).map { (name, list) -> Group(name, sortTracks(list, sortOrder)) }
    return when (sortOrder) {
        LibrarySortOrder.ALPHABETICAL -> groups.sortedBy { it.name.lowercase() }
        LibrarySortOrder.RECENT -> groups.sortedWith(
            compareByDescending<Group> { g -> g.tracks.maxOfOrNull { it.dateAddedSec } ?: 0L }
                .thenBy { it.name.lowercase() }
        )
    }
}

@Composable
private fun LibrarySortBar(
    sortOrder: LibrarySortOrder,
    onlyHiRes: Boolean,
    hiResCount: Int,
    onSelect: (LibrarySortOrder) -> Unit,
    onToggleHiRes: () -> Unit
) {
    val theme = LocalGurruTheme.current
    val hiResGold = Color(0xFFFFD54F)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(top = 8.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Orden:",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = theme.soft
        )
        listOf(
            LibrarySortOrder.ALPHABETICAL to Icons.Default.SortByAlpha,
            LibrarySortOrder.RECENT to Icons.Default.Schedule
        ).forEach { (option, icon) ->
            val selected = sortOrder == option
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) theme.accent.copy(alpha = 0.2f) else GurruRowBackground)
                    .border(
                        width = 1.dp,
                        color = if (selected) theme.accent else theme.softBlue.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clickable { onSelect(option) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) theme.accent else theme.soft,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = option.label,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (selected) theme.accent else Color.White
                )
            }
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(if (onlyHiRes) hiResGold.copy(alpha = 0.2f) else GurruRowBackground)
                .border(
                    width = 1.dp,
                    color = if (onlyHiRes) hiResGold else theme.softBlue.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(14.dp)
                )
                .clickable { onToggleHiRes() }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.GraphicEq,
                contentDescription = null,
                tint = if (onlyHiRes) hiResGold else theme.soft,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = if (hiResCount > 0) "Hi-Res / FLAC ($hiResCount)" else "Hi-Res / FLAC",
                fontSize = 12.sp,
                fontWeight = if (onlyHiRes) FontWeight.Bold else FontWeight.Normal,
                color = if (onlyHiRes) hiResGold else Color.White
            )
        }
    }
}

@Composable
private fun PermissionBox(onRequest: () -> Unit) {
    val theme = LocalGurruTheme.current
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = "Gurru Music necesita permiso para ver tu música",
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = onRequest,
            colors = ButtonDefaults.buttonColors(
                containerColor = theme.accent,
                contentColor = GurruBackground
            )
        ) {
            Text("Permitir acceso a la música", fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.weight(1f))
    }
}

@Composable
private fun TrackList(
    tracks: List<Track>,
    viewModel: PlayerViewModel,
    onOpenPlayer: () -> Unit,
    onAddToPlaylist: ((Track) -> Unit)? = null,
    onRemoveFromPlaylist: ((Track) -> Unit)? = null
) {
    val currentTrack by viewModel.currentTrack.collectAsState()
    val localFavoriteIds by viewModel.localFavoriteIds.collectAsState()
    val favSet = remember(localFavoriteIds) { localFavoriteIds.toHashSet() }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        itemsIndexed(tracks, key = { idx, track -> "$idx-${track.id}" }) { idx, track ->
            TrackRow(
                track = track,
                playing = track.id == currentTrack?.id,
                isFavorite = favSet.contains(track.id),
                onToggleFavorite = { viewModel.toggleLocalFavorite(track.id) },
                onAddToPlaylist = onAddToPlaylist?.let { add -> { add(track) } },
                onRemoveFromPlaylist = onRemoveFromPlaylist?.let { rem -> { rem(track) } },
                onClick = {
                    viewModel.playQueue(tracks, idx)
                    onOpenPlayer()
                }
            )
        }
    }
}

/* Fila de canción: portada de 52px, título, artista · álbum y botones de Me gusta / Playlist.
   La que suena lleva el título en cian y un aro en la portada. */
@Composable
fun TrackRow(
    track: Track,
    playing: Boolean,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onClick: () -> Unit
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
            model = track.artUri ?: R.drawable.logo,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            placeholder = painterResource(R.drawable.logo),
            error = painterResource(R.drawable.logo),
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(GurruRowBackground)
                .then(
                    if (playing) Modifier.border(1.5.dp, theme.accent, RoundedCornerShape(8.dp))
                    else Modifier
                )
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 10.dp)
        ) {
            Text(
                text = track.title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = if (playing) theme.accent else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (track.album.isBlank()) track.artist else "${track.artist} · ${track.album}",
                    fontSize = 12.5.sp,
                    color = theme.soft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                val badge = track.qualityBadge
                if (badge.isNotEmpty()) {
                    val isHiResBadge = badge == "HI-RES"
                    val badgeColor = if (isHiResBadge) Color(0xFFFFD54F) else theme.accent
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = badge,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = badgeColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(badgeColor.copy(alpha = 0.16f))
                            .border(0.75.dp, badgeColor.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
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
    }
}

@Composable
private fun GroupList(groups: List<Group>, onGroup: (Group) -> Unit) {
    val theme = LocalGurruTheme.current
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(groups, key = { it.name }) { group ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onGroup(group) }
                    .padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = group.tracks.firstOrNull()?.artUri ?: R.drawable.logo,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    placeholder = painterResource(R.drawable.logo),
                    error = painterResource(R.drawable.logo),
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(GurruRowBackground)
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 10.dp)
                ) {
                    Text(
                        text = group.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${group.tracks.size} canciones",
                        fontSize = 12.5.sp,
                        color = theme.soft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(text = "›", fontSize = 18.sp, color = theme.soft)
            }
        }
    }
}

@Composable
private fun DrillList(
    group: DrillGroup,
    viewModel: PlayerViewModel,
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
    onAddToPlaylist: ((Track) -> Unit)? = null,
    onRemoveFromPlaylist: ((Track) -> Unit)? = null
) {
    val theme = LocalGurruTheme.current
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Atrás", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.name,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${group.tracks.size} canciones",
                    fontSize = 12.5.sp,
                    color = theme.soft
                )
            }
            if (group.tracks.isNotEmpty()) {
                IconButton(
                    onClick = {
                        viewModel.playQueue(group.tracks, 0)
                        onOpenPlayer()
                    },
                    modifier = Modifier
                        .size(52.dp)
                        .background(theme.accent, CircleShape)
                        .shadow(16.dp, CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Reproducir todo",
                        tint = GurruBackground,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
        TrackList(
            tracks = group.tracks,
            viewModel = viewModel,
            onOpenPlayer = onOpenPlayer,
            onAddToPlaylist = onAddToPlaylist,
            onRemoveFromPlaylist = onRemoveFromPlaylist
        )
    }
}
