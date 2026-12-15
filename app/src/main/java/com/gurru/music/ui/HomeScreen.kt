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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Groups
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.gurru.music.R
import com.gurru.music.data.ArtistCardData
import com.gurru.music.data.DownloadStatus
import com.gurru.music.data.YoutubeCardItem
import com.gurru.music.data.YoutubePlaylist
import com.gurru.music.data.YoutubeSearchResult
import com.gurru.music.ui.components.AddToYoutubePlaylistDialog
import com.gurru.music.ui.components.CreatePlaylistDialog
import com.gurru.music.ui.components.ImportYoutubePlaylistDialog
import com.gurru.music.ui.theme.GurruBackground
import com.gurru.music.ui.theme.GurruRowBackground
import com.gurru.music.ui.theme.LocalGurruTheme

/* Pantalla principal de Gurru Music (reemplaza a Mezclas):
   unifica el feed de Inicio estilo YouTube Music, búsqueda online,
   Me gusta, Mis listas e importación directa de playlists de YouTube. */
@Composable
fun HomeScreen(
    viewModel: YoutubeViewModel,
    downloadsViewModel: DownloadsViewModel? = null,
    authViewModel: AuthViewModel? = null,
    pendingImportUrl: String? = null,
    onConsumePendingImportUrl: () -> Unit = {},
    onOpenPlayer: () -> Unit,
    onOpenArtist: (String) -> Unit = {},
    onOpenAccount: () -> Unit = {},
    activeRoomName: String? = null,
    activeRoomCount: Int = 0,
    onOpenRooms: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val theme = LocalGurruTheme.current
    val query by viewModel.query.collectAsState()
    val results by viewModel.results.collectAsState()
    val artistCard by viewModel.artistCard.collectAsState()
    val suggestedArtist by viewModel.suggestedArtist.collectAsState()
    val searching by viewModel.searching.collectAsState()
    val prepState by viewModel.prepareState.collectAsState()
    val recents by viewModel.recents.collectAsState()
    val hideRecents by viewModel.hideRecents.collectAsState()
    val youtubeFavorites by viewModel.youtubeFavorites.collectAsState()
    val youtubePlaylists by viewModel.youtubePlaylists.collectAsState()
    val topPlayed by viewModel.topPlayed.collectAsState()
    val recommendations by viewModel.recommendations.collectAsState()
    val homeFeed by viewModel.homeFeed.collectAsState()
    val loadingHome by viewModel.loadingHome.collectAsState()
    val selectedMoodChip by viewModel.selectedMoodChip.collectAsState()
    val importState by viewModel.importState.collectAsState()
    val openCollection by viewModel.openCollection.collectAsState()

    val currentUserState = authViewModel?.currentUser?.collectAsState()
    val currentUser = currentUserState?.value

    val favIds = remember(youtubeFavorites) {
        youtubeFavorites.mapTo(HashSet()) { it.videoId }
    }

    val downloads by downloadsViewModel?.downloads?.collectAsState()
        ?: remember { mutableStateOf(emptyList()) }
    val activeDownloads = remember(downloads) {
        downloads.filter {
            it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.PREPARING
        }.associate { it.videoId to it.progress }
    }
    val completedIds = remember(downloads) {
        downloads.filter { it.status == DownloadStatus.COMPLETED }.map { it.videoId }.toSet()
    }

    var isSearchMode by remember { mutableStateOf(false) }
    var activeSubTab by remember { mutableIntStateOf(0) } // 0 = Inicio, 1 = Me gusta, 2 = Mis listas
    var selectedPlaylistId by remember { mutableStateOf<String?>(null) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importInitialUrl by remember { mutableStateOf("") }
    var playlistTargetTrack by remember { mutableStateOf<YoutubeSearchResult?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.loadHomeFeed(force = false)
    }

    LaunchedEffect(pendingImportUrl) {
        if (!pendingImportUrl.isNullOrBlank()) {
            importInitialUrl = pendingImportUrl
            viewModel.clearImportState()
            showImportDialog = true
            onConsumePendingImportUrl()
        }
    }

    LaunchedEffect(importState) {
        val state = importState
        if (state is PlaylistImportState.Success) {
            showImportDialog = false
            importInitialUrl = ""
            isSearchMode = false
            viewModel.closeBrowseCollection()
            activeSubTab = 2
            selectedPlaylistId = state.playlist.id
            statusBanner = "Importada \"${state.playlist.name}\" (${state.playlist.tracks.size} canciones)"
            viewModel.clearImportState()
        }
    }

    if (showCreatePlaylist) {
        CreatePlaylistDialog(
            title = "Nueva playlist de YouTube",
            onDismiss = { showCreatePlaylist = false },
            onCreate = { name -> viewModel.createPlaylist(name) }
        )
    }

    if (showImportDialog) {
        ImportYoutubePlaylistDialog(
            initialUrl = importInitialUrl,
            importState = importState,
            onImport = { url, customName ->
                viewModel.importYoutubePlaylist(url, customName)
            },
            onDismiss = {
                showImportDialog = false
                importInitialUrl = ""
                viewModel.clearImportState()
            }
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

    BackHandler(enabled = isSearchMode) {
        isSearchMode = false
        viewModel.clearSearch()
    }
    BackHandler(enabled = !isSearchMode && openCollection != null) {
        viewModel.closeBrowseCollection()
    }
    BackHandler(enabled = !isSearchMode && activeSubTab == 2 && selectedPlaylistId != null) {
        selectedPlaylistId = null
    }
    BackHandler(enabled = !isSearchMode && selectedMoodChip != null && activeSubTab == 0 && openCollection == null) {
        viewModel.selectMoodChip(null)
    }

    val quickPickSongs = remember(recommendations, homeFeed.quickPicks) {
        val merged = LinkedHashMap<String, YoutubeSearchResult>()
        recommendations.forEach { merged.putIfAbsent(it.videoId, it) }
        homeFeed.quickPicks.forEach { merged.putIfAbsent(it.videoId, it) }
        merged.values.take(20)
    }

    val listenAgainItems = remember(topPlayed, recents) {
        val merged = LinkedHashMap<String, YoutubeSearchResult>()
        topPlayed.forEach { merged.putIfAbsent(it.track.videoId, it.track) }
        recents.forEach { merged.putIfAbsent(it.videoId, it) }
        merged.values.take(15)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .background(GurruBackground)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ── Cabecera superior ─────────────────────────────────────────────
            if (isSearchMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        isSearchMode = false
                        viewModel.clearSearch()
                    }) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Volver a Inicio",
                            tint = Color.White
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(22.dp))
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
                                    text = "Buscar canciones, artistas o álbumes",
                                    color = Color.White.copy(alpha = 0.6f),
                                    fontSize = 14.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { viewModel.setQuery(it) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { viewModel.search() }),
                                textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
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
                                    contentDescription = "Borrar búsqueda",
                                    tint = theme.soft,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(onClick = { viewModel.search() }) {
                        if (searching) {
                            CircularProgressIndicator(
                                color = theme.accent,
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Buscar",
                                tint = theme.accent,
                                modifier = Modifier.size(25.dp)
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(R.drawable.logo),
                        contentDescription = "Gurru Music",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .shadow(8.dp, RoundedCornerShape(10.dp))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Gurru Music",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(onClick = onOpenRooms) {
                        Box {
                            Icon(
                                imageVector = Icons.Default.Groups,
                                contentDescription = if (activeRoomName != null) {
                                    "Sala activa ($activeRoomCount)"
                                } else {
                                    "Salas para escuchar juntos"
                                },
                                tint = if (activeRoomName != null) theme.accent else Color.White,
                                modifier = Modifier.size(25.dp)
                            )
                            if (activeRoomName != null) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF22C55E))
                                        .align(Alignment.TopEnd)
                                )
                            }
                        }
                    }
                    IconButton(onClick = { isSearchMode = true }) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Buscar música online",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    IconButton(onClick = {
                        importInitialUrl = ""
                        viewModel.clearImportState()
                        showImportDialog = true
                    }) {
                        Icon(
                            imageVector = Icons.Default.CloudDownload,
                            contentDescription = "Importar playlist de YouTube",
                            tint = theme.accent,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                    IconButton(onClick = onOpenAccount) {
                        val initial = currentUser?.displayName?.trim()?.firstOrNull()?.uppercaseChar()
                            ?: currentUser?.email?.trim()?.firstOrNull()?.uppercaseChar()
                        if (initial != null) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(theme.accent),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = initial.toString(),
                                    color = GurruBackground,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = "Cuenta",
                                tint = theme.soft,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }

                if (openCollection == null) {
                    // Sub-pestañas superiores: Inicio | Me gusta | Mis listas
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val subTabs = listOf(
                            "Inicio",
                            "Me gusta (${youtubeFavorites.size})",
                            "Mis listas (${youtubePlaylists.size})"
                        )
                        subTabs.forEachIndexed { idx, label ->
                            val selected = activeSubTab == idx
                            Column(
                                modifier = Modifier
                                    .clickable {
                                        activeSubTab = idx
                                        if (idx != 2) selectedPlaylistId = null
                                    }
                                    .padding(horizontal = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) Color.White else theme.soft,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 7.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .width(58.dp)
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
                }
            }

            // Banner de confirmación temporal (ej. playlist importada o guardada)
            statusBanner?.let { banner ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(theme.accent.copy(alpha = 0.16f))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = theme.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = banner,
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(
                        onClick = { statusBanner = null },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cerrar aviso",
                            tint = theme.soft,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // ── Cuerpo principal ──────────────────────────────────────────────
            when {
                isSearchMode -> {
                    HomeSearchContent(
                        query = query,
                        results = results,
                        artistCard = artistCard,
                        suggestedArtist = suggestedArtist,
                        recents = recents,
                        hideRecents = hideRecents,
                        favIds = favIds,
                        activeDownloads = activeDownloads,
                        completedIds = completedIds,
                        onOpenArtist = onOpenArtist,
                        onPlaySearch = { viewModel.play(it, fromSearch = true, onOpenPlayer = onOpenPlayer) },
                        onPlayRecent = { viewModel.play(it, fromSearch = false, onOpenPlayer = onOpenPlayer) },
                        onDownload = downloadsViewModel?.let { vm -> { res: YoutubeSearchResult -> vm.startDownload(res) } },
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        onAddToPlaylist = { playlistTargetTrack = it },
                        onToggleHideRecents = { viewModel.setHideRecents(it) }
                    )
                }

                openCollection != null -> {
                    val col = openCollection!!
                    BrowseCollectionDetail(
                        collection = col,
                        favIds = favIds,
                        activeDownloads = activeDownloads,
                        completedIds = completedIds,
                        onBack = { viewModel.closeBrowseCollection() },
                        onPlayAll = { idx -> viewModel.playTrackList(col.tracks, idx, onOpenPlayer) },
                        onSavePlaylist = {
                            val saved = viewModel.saveOpenCollectionAsPlaylist()
                            if (saved != null) {
                                statusBanner = "Guardada \"${saved.name}\" en Mis listas (${saved.tracks.size} canciones)"
                            }
                        },
                        onDownload = downloadsViewModel?.let { vm -> { res: YoutubeSearchResult -> vm.startDownload(res) } },
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        onAddToPlaylist = { playlistTargetTrack = it }
                    )
                }

                activeSubTab == 1 -> {
                    HomeFavoritesContent(
                        favorites = youtubeFavorites,
                        activeDownloads = activeDownloads,
                        completedIds = completedIds,
                        onPlayAt = { idx -> viewModel.playFavorites(idx, onOpenPlayer) },
                        onDownload = downloadsViewModel?.let { vm -> { res: YoutubeSearchResult -> vm.startDownload(res) } },
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        onAddToPlaylist = { playlistTargetTrack = it }
                    )
                }

                activeSubTab == 2 -> {
                    HomePlaylistsContent(
                        playlists = youtubePlaylists,
                        selectedPlaylistId = selectedPlaylistId,
                        favIds = favIds,
                        activeDownloads = activeDownloads,
                        completedIds = completedIds,
                        onSelectPlaylist = { selectedPlaylistId = it },
                        onShowCreate = { showCreatePlaylist = true },
                        onShowImport = {
                            importInitialUrl = ""
                            viewModel.clearImportState()
                            showImportDialog = true
                        },
                        onPlayPlaylist = { pl, idx -> viewModel.playPlaylist(pl, idx, onOpenPlayer) },
                        onDeletePlaylist = { viewModel.deletePlaylist(it) },
                        onRemoveTrack = { plId, vid -> viewModel.removeTrackFromPlaylist(plId, vid) },
                        onDownload = downloadsViewModel?.let { vm -> { res: YoutubeSearchResult -> vm.startDownload(res) } },
                        onToggleFavorite = { viewModel.toggleFavorite(it) }
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 18.dp)
                    ) {
                        // Barra rápida de búsqueda (tap activa modo búsqueda)
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(GurruRowBackground)
                                    .border(1.dp, theme.softBlue.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
                                    .clickable { isSearchMode = true }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = theme.accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Buscar canciones, artistas o álbumes…",
                                    color = theme.soft.copy(alpha = 0.78f),
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Chips de estado de ánimo / ambiente (como YouTube Music)
                        if (homeFeed.chips.isNotEmpty()) {
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(homeFeed.chips, key = { it.title }) { chip ->
                                        val isSelected = selectedMoodChip?.title == chip.title
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(
                                                    if (isSelected) theme.accent else GurruRowBackground
                                                )
                                                .border(
                                                    width = 1.dp,
                                                    color = if (isSelected) theme.accent else theme.softBlue.copy(alpha = 0.25f),
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                                .clickable { viewModel.selectMoodChip(chip) }
                                                .padding(horizontal = 13.dp, vertical = 7.dp)
                                        ) {
                                            Text(
                                                text = chip.title,
                                                color = if (isSelected) GurruBackground else Color.White,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (selectedMoodChip != null) {
                            item {
                                HomeSectionHeader(
                                    title = selectedMoodChip!!.title,
                                    subtitle = "Selección según tu ambiente",
                                    actionLabel = "Ver todo",
                                    onAction = { viewModel.selectMoodChip(null) }
                                )
                            }
                            if (loadingHome && homeFeed.moodSections.isEmpty()) {
                                item { HomeLoadingIndicator() }
                            } else {
                                homeFeed.moodSections.forEach { section ->
                                    if (section.songs.isNotEmpty()) {
                                        item {
                                            HomeSectionHeader(
                                                title = section.title,
                                                actionLabel = "Reproducir todo",
                                                onAction = { viewModel.playTrackList(section.songs, 0, onOpenPlayer) }
                                            )
                                            HorizontalFourTrackCarousel(
                                                tracks = section.songs,
                                                favIds = favIds,
                                                onPlayAt = { idx -> viewModel.playTrackList(section.songs, idx, onOpenPlayer) },
                                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                                                onAddToPlaylist = { playlistTargetTrack = it }
                                            )
                                        }
                                    }
                                    if (section.cards.isNotEmpty()) {
                                        item {
                                            HomeSectionHeader(title = section.title)
                                            HorizontalCardCarousel(
                                                cards = section.cards,
                                                onCardClick = { viewModel.openBrowseCard(it, onOpenPlayer) }
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            if (loadingHome && quickPickSongs.isEmpty() && homeFeed.trending.isEmpty()) {
                                item { HomeLoadingIndicator() }
                            }

                            if (!loadingHome && quickPickSongs.isEmpty() && homeFeed.trending.isEmpty() &&
                                homeFeed.communityPlaylists.isEmpty() && listenAgainItems.isEmpty()
                            ) {
                                item {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 24.dp, vertical = 32.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = "No se pudo cargar el inicio de YouTube Music en este momento.",
                                            color = theme.soft,
                                            fontSize = 14.sp,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Button(
                                            onClick = { viewModel.loadHomeFeed(force = true) },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = theme.accent,
                                                contentColor = GurruBackground
                                            )
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Reintentar", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }

                            // 1. Selección rápida (columnas horizontales de 4 canciones)
                            if (quickPickSongs.isNotEmpty()) {
                                item {
                                    HomeSectionHeader(
                                        title = "Selección rápida",
                                        subtitle = "Empieza a escuchar ahora",
                                        actionLabel = "Reproducir todo",
                                        onAction = { viewModel.playTrackList(quickPickSongs, 0, onOpenPlayer) }
                                    )
                                    HorizontalFourTrackCarousel(
                                        tracks = quickPickSongs,
                                        favIds = favIds,
                                        onPlayAt = { idx -> viewModel.playTrackList(quickPickSongs, idx, onOpenPlayer) },
                                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                                        onAddToPlaylist = { playlistTargetTrack = it }
                                    )
                                }
                            }

                            // 2. Volver a escuchar (tu historial + más escuchadas)
                            if (listenAgainItems.isNotEmpty()) {
                                item {
                                    HomeSectionHeader(title = "Volver a escuchar")
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        itemsIndexed(listenAgainItems, key = { idx, it -> "again-$idx-${it.videoId}" }) { idx, track ->
                                            Column(
                                                modifier = Modifier
                                                    .width(126.dp)
                                                    .clickable { viewModel.playTrackList(listenAgainItems, idx, onOpenPlayer) }
                                            ) {
                                                AsyncImage(
                                                    model = track.thumbnailUrl ?: R.drawable.logo,
                                                    contentDescription = track.title,
                                                    contentScale = ContentScale.Crop,
                                                    placeholder = painterResource(R.drawable.logo),
                                                    error = painterResource(R.drawable.logo),
                                                    modifier = Modifier
                                                        .size(126.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(GurruRowBackground)
                                                )
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Text(
                                                    text = track.title,
                                                    color = Color.White,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = track.artist,
                                                    color = theme.soft,
                                                    fontSize = 11.5.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 3. Tus playlists + tarjeta directa para importar desde YouTube
                            item {
                                HomeSectionHeader(
                                    title = "Tus playlists de YouTube",
                                    actionLabel = "Ver todas",
                                    onAction = { activeSubTab = 2 }
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    item {
                                        Column(
                                            modifier = Modifier
                                                .width(134.dp)
                                                .height(172.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(
                                                    Brush.verticalGradient(
                                                        listOf(
                                                            theme.accent.copy(alpha = 0.28f),
                                                            GurruRowBackground
                                                        )
                                                    )
                                                )
                                                .border(1.dp, theme.accent.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                                                .clickable {
                                                    importInitialUrl = ""
                                                    viewModel.clearImportState()
                                                    showImportDialog = true
                                                }
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.Center,
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(46.dp)
                                                    .clip(CircleShape)
                                                    .background(theme.accent),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.CloudDownload,
                                                    contentDescription = null,
                                                    tint = GurruBackground,
                                                    modifier = Modifier.size(24.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Text(
                                                text = "Importar playlist",
                                                color = Color.White,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                textAlign = TextAlign.Center
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = "Pega un enlace de YouTube",
                                                color = theme.soft,
                                                fontSize = 11.sp,
                                                textAlign = TextAlign.Center,
                                                lineHeight = 14.sp
                                            )
                                        }
                                    }

                                    items(youtubePlaylists, key = { "home-pl-${it.id}" }) { pl ->
                                        val cover = pl.tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
                                        Column(
                                            modifier = Modifier
                                                .width(134.dp)
                                                .clickable {
                                                    activeSubTab = 2
                                                    selectedPlaylistId = pl.id
                                                }
                                        ) {
                                            if (cover != null) {
                                                AsyncImage(
                                                    model = cover,
                                                    contentDescription = pl.name,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(134.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(GurruRowBackground)
                                                )
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .size(134.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(GurruRowBackground),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.QueueMusic,
                                                        contentDescription = null,
                                                        tint = theme.accent,
                                                        modifier = Modifier.size(40.dp)
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text(
                                                text = pl.name,
                                                color = Color.White,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${pl.tracks.size} canciones",
                                                color = theme.soft,
                                                fontSize = 11.5.sp
                                            )
                                        }
                                    }
                                }
                            }

                            // 4. Tendencias
                            if (homeFeed.trending.isNotEmpty()) {
                                item {
                                    HomeSectionHeader(
                                        title = "Tendencias",
                                        subtitle = "Lo más sonado hoy",
                                        actionLabel = "Reproducir todo",
                                        onAction = { viewModel.playTrackList(homeFeed.trending, 0, onOpenPlayer) }
                                    )
                                    HorizontalFourTrackCarousel(
                                        tracks = homeFeed.trending,
                                        favIds = favIds,
                                        onPlayAt = { idx -> viewModel.playTrackList(homeFeed.trending, idx, onOpenPlayer) },
                                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                                        onAddToPlaylist = { playlistTargetTrack = it }
                                    )
                                }
                            }

                            // 5. Playlists del momento en la comunidad
                            if (homeFeed.communityPlaylists.isNotEmpty()) {
                                item {
                                    HomeSectionHeader(
                                        title = "Playlists en la comunidad",
                                        subtitle = "Toca una para escuchar o guardarla en tus listas"
                                    )
                                    HorizontalCardCarousel(
                                        cards = homeFeed.communityPlaylists,
                                        onCardClick = { viewModel.openBrowseCard(it, onOpenPlayer) }
                                    )
                                }
                            }

                            // 6. Álbumes y sencillos nuevos
                            if (homeFeed.newReleases.isNotEmpty()) {
                                item {
                                    HomeSectionHeader(title = "Álbumes y sencillos nuevos")
                                    HorizontalCardCarousel(
                                        cards = homeFeed.newReleases,
                                        onCardClick = { viewModel.openBrowseCard(it, onOpenPlayer) }
                                    )
                                }
                            }

                            // 7. Videos musicales nuevos
                            if (homeFeed.newVideos.isNotEmpty()) {
                                item {
                                    HomeSectionHeader(title = "Videos musicales nuevos")
                                    HorizontalCardCarousel(
                                        cards = homeFeed.newVideos,
                                        onCardClick = { viewModel.openBrowseCard(it, onOpenPlayer) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Overlay de carga/error al preparar audio
        if (prepState is PrepareState.Preparing) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(GurruBackground.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = theme.accent,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(52.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Preparando…",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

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
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = Color(0xFFFF4D6D),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "No se pudo preparar la canción",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = err.message,
                        color = Color(0xFFFF4D6D),
                        fontSize = 13.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Row {
                        OutlinedButton(
                            onClick = { viewModel.dismissError() },
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.4f))
                        ) {
                            Text("Cancelar", color = Color.White)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Button(
                            onClick = { viewModel.retry(err.result, onOpenPlayer) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = theme.accent,
                                contentColor = GurruBackground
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

@Composable
private fun HomeLoadingIndicator() {
    val theme = LocalGurruTheme.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            color = theme.accent,
            strokeWidth = 2.5.dp,
            modifier = Modifier.size(34.dp)
        )
    }
}

@Composable
private fun HomeSectionHeader(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val theme = LocalGurruTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle.uppercase(),
                    color = theme.soft.copy(alpha = 0.7f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp
                )
            }
            Text(
                text = title,
                color = Color.White,
                fontSize = 18.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, theme.softBlue.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .background(GurruRowBackground)
                    .clickable { onAction() }
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = actionLabel,
                    color = theme.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun HorizontalFourTrackCarousel(
    tracks: List<YoutubeSearchResult>,
    favIds: Set<String>,
    onPlayAt: (Int) -> Unit,
    onToggleFavorite: (YoutubeSearchResult) -> Unit,
    onAddToPlaylist: (YoutubeSearchResult) -> Unit
) {
    val theme = LocalGurruTheme.current
    val columns = remember(tracks) { tracks.chunked(4) }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        itemsIndexed(columns) { colIdx, colTracks ->
            Column(
                modifier = Modifier.width(292.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                colTracks.forEachIndexed { rowIdx, item ->
                    val globalIndex = colIdx * 4 + rowIdx
                    val isFav = favIds.contains(item.videoId)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPlayAt(globalIndex) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = item.thumbnailUrl ?: R.drawable.logo,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            placeholder = painterResource(R.drawable.logo),
                            error = painterResource(R.drawable.logo),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(GurruRowBackground)
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp)
                        ) {
                            Text(
                                text = item.title,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.artist,
                                color = theme.soft,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onToggleFavorite(item) },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Me gusta",
                                tint = if (isFav) Color(0xFFFF4D6D) else theme.soft.copy(alpha = 0.65f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = { onAddToPlaylist(item) },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlaylistAdd,
                                contentDescription = "Agregar a playlist",
                                tint = theme.soft.copy(alpha = 0.75f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HorizontalCardCarousel(
    cards: List<YoutubeCardItem>,
    onCardClick: (YoutubeCardItem) -> Unit
) {
    val theme = LocalGurruTheme.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        itemsIndexed(cards, key = { idx, c -> "${c.browseId ?: c.videoId ?: c.title}-$idx" }) { _, card ->
            val cardWidth = if (card.isWide) 224.dp else 142.dp
            val imageHeight = if (card.isWide) 126.dp else 142.dp
            Column(
                modifier = Modifier
                    .width(cardWidth)
                    .clickable { onCardClick(card) }
            ) {
                AsyncImage(
                    model = card.thumbnailUrl ?: R.drawable.logo,
                    contentDescription = card.title,
                    contentScale = ContentScale.Crop,
                    placeholder = painterResource(R.drawable.logo),
                    error = painterResource(R.drawable.logo),
                    modifier = Modifier
                        .width(cardWidth)
                        .height(imageHeight)
                        .clip(RoundedCornerShape(12.dp))
                        .background(GurruRowBackground)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = card.title,
                    color = Color.White,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 17.sp
                )
                if (card.subtitle.isNotBlank()) {
                    Text(
                        text = card.subtitle,
                        color = theme.soft,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowseCollectionDetail(
    collection: BrowseCollectionState,
    favIds: Set<String>,
    activeDownloads: Map<String, Int>,
    completedIds: Set<String>,
    onBack: () -> Unit,
    onPlayAll: (Int) -> Unit,
    onSavePlaylist: () -> Unit,
    onDownload: ((YoutubeSearchResult) -> Unit)?,
    onToggleFavorite: (YoutubeSearchResult) -> Unit,
    onAddToPlaylist: (YoutubeSearchResult) -> Unit
) {
    val theme = LocalGurruTheme.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.Default.ArrowBack,
                    contentDescription = "Volver",
                    tint = Color.White
                )
            }
            AsyncImage(
                model = collection.thumbnailUrl ?: R.drawable.logo,
                contentDescription = collection.title,
                contentScale = ContentScale.Crop,
                placeholder = painterResource(R.drawable.logo),
                error = painterResource(R.drawable.logo),
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GurruRowBackground)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = collection.title,
                    color = Color.White,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (collection.subtitle.isNotBlank()) {
                    Text(
                        text = collection.subtitle,
                        color = theme.soft,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (collection.tracks.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onPlayAll(0) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = theme.accent,
                        contentColor = GurruBackground
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reproducir todo", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = onSavePlaylist,
                    modifier = Modifier.weight(1f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, theme.accent.copy(alpha = 0.6f))
                ) {
                    Icon(
                        imageVector = Icons.Default.PlaylistAdd,
                        contentDescription = null,
                        tint = theme.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Guardar lista", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }

        when {
            collection.loading -> HomeLoadingIndicator()
            collection.error != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = collection.error,
                        color = Color(0xFFFF6B81),
                        fontSize = 13.5.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
            else -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(collection.tracks, key = { idx, it -> "col-$idx-${it.videoId}" }) { idx, result ->
                        YoutubeTrackRow(
                            result = result,
                            onClick = { onPlayAll(idx) },
                            onDownload = onDownload?.let { dl -> { dl(result) } },
                            downloadProgress = activeDownloads[result.videoId],
                            isDownloaded = completedIds.contains(result.videoId),
                            isFavorite = favIds.contains(result.videoId),
                            onToggleFavorite = { onToggleFavorite(result) },
                            onAddToPlaylist = { onAddToPlaylist(result) }
                        )
                    }
                    item { Spacer(modifier = Modifier.height(14.dp)) }
                }
            }
        }
    }
}

@Composable
private fun HomeFavoritesContent(
    favorites: List<YoutubeSearchResult>,
    activeDownloads: Map<String, Int>,
    completedIds: Set<String>,
    onPlayAt: (Int) -> Unit,
    onDownload: ((YoutubeSearchResult) -> Unit)?,
    onToggleFavorite: (YoutubeSearchResult) -> Unit,
    onAddToPlaylist: (YoutubeSearchResult) -> Unit
) {
    val theme = LocalGurruTheme.current
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp)
    ) {
        if (favorites.isEmpty()) {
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
                        fontSize = 14.5.sp,
                        textAlign = TextAlign.Center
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
                        text = "${favorites.size} canciones en Me gusta",
                        color = theme.soft,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(theme.accent.copy(alpha = 0.16f))
                            .clickable { onPlayAt(0) }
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
            itemsIndexed(favorites, key = { idx, it -> "home-fav-$idx-${it.videoId}" }) { idx, result ->
                YoutubeTrackRow(
                    result = result,
                    onClick = { onPlayAt(idx) },
                    onDownload = onDownload?.let { dl -> { dl(result) } },
                    downloadProgress = activeDownloads[result.videoId],
                    isDownloaded = completedIds.contains(result.videoId),
                    isFavorite = true,
                    onToggleFavorite = { onToggleFavorite(result) },
                    onAddToPlaylist = { onAddToPlaylist(result) }
                )
            }
        }
        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

@Composable
private fun HomePlaylistsContent(
    playlists: List<YoutubePlaylist>,
    selectedPlaylistId: String?,
    favIds: Set<String>,
    activeDownloads: Map<String, Int>,
    completedIds: Set<String>,
    onSelectPlaylist: (String?) -> Unit,
    onShowCreate: () -> Unit,
    onShowImport: () -> Unit,
    onPlayPlaylist: (YoutubePlaylist, Int) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onRemoveTrack: (String, String) -> Unit,
    onDownload: ((YoutubeSearchResult) -> Unit)?,
    onToggleFavorite: (YoutubeSearchResult) -> Unit
) {
    val theme = LocalGurruTheme.current
    val openPlaylist = playlists.firstOrNull { it.id == selectedPlaylistId }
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
                IconButton(onClick = { onSelectPlaylist(null) }) {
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
                            .clickable { onPlayPlaylist(openPlaylist, 0) }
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
                        fontSize = 13.5.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(openPlaylist.tracks, key = { idx, it -> "hpl-${openPlaylist.id}-$idx-${it.videoId}" }) { index, result ->
                        YoutubeTrackRow(
                            result = result,
                            onClick = { onPlayPlaylist(openPlaylist, index) },
                            onDownload = onDownload?.let { dl -> { dl(result) } },
                            downloadProgress = activeDownloads[result.videoId],
                            isDownloaded = completedIds.contains(result.videoId),
                            isFavorite = favIds.contains(result.videoId),
                            onToggleFavorite = { onToggleFavorite(result) },
                            onRemoveFromPlaylist = { onRemoveTrack(openPlaylist.id, result.videoId) }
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
                        .padding(top = 12.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(theme.accent.copy(alpha = 0.16f))
                            .clickable { onShowCreate() }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = theme.accent,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Crear playlist",
                            color = theme.accent,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(GurruRowBackground)
                            .border(1.dp, theme.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .clickable { onShowImport() }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudDownload,
                            contentDescription = null,
                            tint = theme.accent,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Importar de YT",
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (playlists.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 36.dp, start = 16.dp, end = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Aún no tienes playlists de YouTube. Crea una nueva o importa una lista pública desde YouTube.",
                            color = theme.soft.copy(alpha = 0.7f),
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                items(playlists, key = { it.id }) { pl ->
                    val cover = pl.tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectPlaylist(pl.id) }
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
                                onClick = { onPlayPlaylist(pl, 0) },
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
                            onClick = { onDeletePlaylist(pl.id) },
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
}

@Composable
private fun HomeSearchContent(
    query: String,
    results: List<YoutubeSearchResult>,
    artistCard: ArtistCardData?,
    suggestedArtist: String?,
    recents: List<YoutubeSearchResult>,
    hideRecents: Boolean,
    favIds: Set<String>,
    activeDownloads: Map<String, Int>,
    completedIds: Set<String>,
    onOpenArtist: (String) -> Unit,
    onPlaySearch: (YoutubeSearchResult) -> Unit,
    onPlayRecent: (YoutubeSearchResult) -> Unit,
    onDownload: ((YoutubeSearchResult) -> Unit)?,
    onToggleFavorite: (YoutubeSearchResult) -> Unit,
    onAddToPlaylist: (YoutubeSearchResult) -> Unit,
    onToggleHideRecents: (Boolean) -> Unit
) {
    val theme = LocalGurruTheme.current
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp)
    ) {
        if (results.isNotEmpty() && (artistCard != null || suggestedArtist != null)) {
            val card = artistCard ?: ArtistCardData(name = suggestedArtist!!)
            item {
                ArtistCard(
                    artist = card,
                    onClick = { onOpenArtist(card.name) }
                )
            }
        }

        if (results.isNotEmpty()) {
            itemsIndexed(results, key = { idx, it -> "hres-$idx-${it.videoId}" }) { _, result ->
                YoutubeTrackRow(
                    result = result,
                    onClick = { onPlaySearch(result) },
                    onDownload = onDownload?.let { dl -> { dl(result) } },
                    downloadProgress = activeDownloads[result.videoId],
                    isDownloaded = completedIds.contains(result.videoId),
                    isFavorite = favIds.contains(result.videoId),
                    onToggleFavorite = { onToggleFavorite(result) },
                    onAddToPlaylist = { onAddToPlaylist(result) }
                )
            }
        } else if (query.isBlank()) {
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
                                .clickable { onToggleHideRecents(false) }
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
                                .clickable { onToggleHideRecents(true) }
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
                itemsIndexed(recents, key = { idx, it -> "hrec-$idx-${it.videoId}" }) { _, result ->
                    YoutubeTrackRow(
                        result = result,
                        onClick = { onPlayRecent(result) },
                        onDownload = onDownload?.let { dl -> { dl(result) } },
                        downloadProgress = activeDownloads[result.videoId],
                        isDownloaded = completedIds.contains(result.videoId),
                        isFavorite = favIds.contains(result.videoId),
                        onToggleFavorite = { onToggleFavorite(result) },
                        onAddToPlaylist = { onAddToPlaylist(result) }
                    )
                }
            }
        }
        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}
