package com.gurru.music.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.gurru.music.data.AudioQualityDetector
import com.gurru.music.data.AudioQualityTier
import com.gurru.music.data.AudioStreamInfo
import com.gurru.music.data.DownloadStatus
import com.gurru.music.data.HiResAudioPreferences
import com.gurru.music.data.LyricsData
import com.gurru.music.data.TrackOrigin
import com.gurru.music.data.YoutubeSearchResult
import com.gurru.music.ui.components.AddToLocalPlaylistDialog
import com.gurru.music.ui.components.AddToYoutubePlaylistDialog
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.gurru.music.R
import com.gurru.music.data.Track
import com.gurru.music.player.PlayerViewModel
import com.gurru.music.player.RepeatMode
import com.gurru.music.ui.theme.GurruBackground
import com.gurru.music.ui.theme.GurruDesignStyle
import com.gurru.music.ui.theme.GurruDialogBackground
import com.gurru.music.ui.theme.GurruDialogFieldBackground
import com.gurru.music.ui.theme.GurruRowBackground
import com.gurru.music.ui.theme.LocalGurruTheme
import com.gurru.music.ui.theme.gurruPillBrush
import com.gurru.music.ui.theme.gurruScreenBrush
import kotlin.math.roundToInt

/* Reproductor: portada grande, título, artista, álbum, barra de
   progreso con seek, controles (anterior, play/pausa, siguiente,
   aleatorio, repetir) y la cola "A continuación" con la canción que
   suena marcada; tocar una de la cola salta a ella. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    downloadsViewModel: DownloadsViewModel? = null,
    onGoToAlbum: ((Track) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val theme = LocalGurruTheme.current
    val scope = rememberCoroutineScope()
    val track by viewModel.currentTrack.collectAsState()
    val queue by viewModel.queue.collectAsState()
    val currentIndex by viewModel.currentIndex.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val positionMs by viewModel.positionMs.collectAsState()
    val durationMs by viewModel.durationMs.collectAsState()
    val shuffle by viewModel.shuffle.collectAsState()
    val repeatMode by viewModel.repeatMode.collectAsState()
    val audioInfo by viewModel.currentAudioInfo.collectAsState()

    val lyricsData by viewModel.lyricsData.collectAsState()
    val loadingLyrics by viewModel.loadingLyrics.collectAsState()
    val lyricsOffsetMs by viewModel.lyricsOffsetMs.collectAsState()
    val localFavoriteIds by viewModel.localFavoriteIds.collectAsState()
    val youtubeFavorites by viewModel.youtubeFavorites.collectAsState()
    val localPlaylists by viewModel.localPlaylists.collectAsState()
    val youtubePlaylists by viewModel.youtubePlaylists.collectAsState()
    val resolvedAlbumPair by viewModel.resolvedAlbumForTrack.collectAsState()
    val displayAlbum = remember(track, resolvedAlbumPair) {
        track?.let { viewModel.effectiveAlbum(it) } ?: ""
    }
    val isFavorite = remember(track, localFavoriteIds, youtubeFavorites) {
        val current = track ?: return@remember false
        when (current.origin) {
            TrackOrigin.LOCAL -> localFavoriteIds.contains(current.id)
            TrackOrigin.YOUTUBE -> current.youtubeId?.let { vid ->
                youtubeFavorites.any { it.videoId == vid }
            } ?: false
        }
    }
    var showLyrics by remember { mutableStateOf(false) }
    var showAddToPlaylist by remember { mutableStateOf(false) }
    var showAudioInfoDialog by remember { mutableStateOf(false) }
    var resolvingAlbum by remember { mutableStateOf(false) }

    if (showAudioInfoDialog && audioInfo != null) {
        AudioInfoDialog(
            info = audioInfo!!,
            onDismiss = { showAudioInfoDialog = false }
        )
    }

    if (showAddToPlaylist && track != null) {
        val activeTrack = track!!
        if (activeTrack.origin == TrackOrigin.LOCAL) {
            AddToLocalPlaylistDialog(
                track = activeTrack,
                playlists = localPlaylists,
                onAddTrack = { plId -> viewModel.addTrackToLocalPlaylist(plId, activeTrack.id) },
                onCreatePlaylist = { name -> viewModel.createLocalPlaylist(name) },
                onDismiss = { showAddToPlaylist = false }
            )
        } else if (activeTrack.youtubeId != null) {
            AddToYoutubePlaylistDialog(
                item = YoutubeSearchResult(
                    videoId = activeTrack.youtubeId,
                    title = activeTrack.title,
                    artist = activeTrack.artist,
                    durationSec = activeTrack.durationSec,
                    thumbnailUrl = activeTrack.artUri,
                    album = displayAlbum
                ),
                playlists = youtubePlaylists,
                onAddTrack = { plId -> viewModel.addTrackToYoutubePlaylist(plId, activeTrack) },
                onCreatePlaylist = { name -> viewModel.createYoutubePlaylist(name) },
                onDismiss = { showAddToPlaylist = false }
            )
        }
    }

    /* Descarga de la canción que suena (solo online): se observa la lista
       de descargas para mostrar Descargar / % / Descargada. */
    val downloads by downloadsViewModel?.downloads?.collectAsState() ?: remember { mutableStateOf(emptyList()) }
    val isOnline = track?.origin == TrackOrigin.YOUTUBE && track?.youtubeId != null
    val currentDownload = remember(downloads, track?.youtubeId) {
        downloads.firstOrNull { it.videoId == track?.youtubeId }
    }
    val isDownloaded = currentDownload?.status == DownloadStatus.COMPLETED
    val downloadProgress = if (currentDownload?.status == DownloadStatus.DOWNLOADING || currentDownload?.status == DownloadStatus.PREPARING) currentDownload?.progress else null

    /* Posición del dedo mientras se arrastra la barra, para que la
       posición del reproductor no pelee con el arrastre. */
    var sliderValue by remember { mutableStateOf<Float?>(null) }
    /* La barra va de 0 a 1: se limita por si la duración que trae el
       archivo es más corta que la real y la posición la rebasara, que
       es lo que antes podía cerrar la app al cambiar de canción. */
    val progress = (if (durationMs > 0) positionMs.toFloat() / durationMs.toFloat() else 0f)
        .coerceIn(0f, 1f)

    /* "A continuación" empieza escondida, como en la app actual: se
       abre y se cierra tocando el encabezado, y al abrirse salta a la
       canción que suena para no dejarla a medias fuera de la vista.
       Con la cola oculta el reproductor llena toda la pantalla: la
       portada crece y el encabezado baja hasta abajo. */
    var queueExpanded by remember { mutableStateOf(false) }
    val queueListState = rememberLazyListState()
    LaunchedEffect(queueExpanded, currentIndex) {
        if (queueExpanded && currentIndex >= 0) {
            queueListState.scrollToItem(currentIndex)
        }
    }

    BackHandler(enabled = showLyrics) {
        showLyrics = false
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(gurruScreenBrush())
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        if (queueExpanded) {
            QueueMiniPlayerHeader(
                track = track,
                isPlaying = isPlaying,
                progress = progress,
                onTogglePlay = { viewModel.togglePlay() },
                onPrev = { viewModel.prev() },
                onNext = { viewModel.next() },
                onCollapse = { queueExpanded = false }
            )
        } else {
        /* Con la cola oculta el reproductor llena toda la pantalla: la
           portada crece a todo lo ancho y los espacios arriba y abajo
           centran la portada y los controles, para que no queden
           pegados arriba con el hueco en medio. */
        Spacer(modifier = Modifier.weight(0.9f))
        var dragOffsetX by remember(track?.id) { mutableFloatStateOf(0f) }
        val animatedDragX by animateFloatAsState(
            targetValue = dragOffsetX,
            animationSpec = tween(durationMillis = 120),
            label = "swipe_offset"
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .animateContentSize(),
            contentAlignment = Alignment.Center
        ) {
            val viewModifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .aspectRatio(1f)

            val style = theme.designStyle
            val vinylRotation = remember { Animatable(0f) }
            LaunchedEffect(isPlaying, style) {
                if (isPlaying && style == GurruDesignStyle.VINYL_STUDIO) {
                    while (true) {
                        val nextTarget = (vinylRotation.value % 360f) + 360f
                        vinylRotation.snapTo(vinylRotation.value % 360f)
                        vinylRotation.animateTo(
                            targetValue = nextTarget,
                            animationSpec = tween(durationMillis = 14_000, easing = LinearEasing)
                        )
                    }
                }
            }

            AnimatedContent(
                targetState = track?.id,
                transitionSpec = {
                    (fadeIn(animationSpec = tween(350)) + scaleIn(initialScale = 0.96f, animationSpec = tween(350))) togetherWith
                        (fadeOut(animationSpec = tween(200)) + scaleOut(targetScale = 0.96f, animationSpec = tween(200)))
                },
                label = "portada",
                modifier = viewModifier
                    .offset { IntOffset(animatedDragX.roundToInt(), 0) }
                    .pointerInput(track?.id) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                when {
                                    dragOffsetX < -80f -> viewModel.next()
                                    dragOffsetX > 80f -> viewModel.prev()
                                }
                                dragOffsetX = 0f
                            },
                            onDragCancel = { dragOffsetX = 0f },
                            onHorizontalDrag = { _, dragAmount ->
                                dragOffsetX = (dragOffsetX + dragAmount).coerceIn(-220f, 220f)
                            }
                        )
                    }
            ) { _ ->
                when (style) {
                    GurruDesignStyle.VINYL_STUDIO -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .shadow(14.dp, CircleShape)
                                .clip(CircleShape)
                                .background(Color(0xFF141110))
                                .border(2.5.dp, theme.accent.copy(alpha = 0.85f), CircleShape)
                                .padding(14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            AsyncImage(
                                model = track?.artUri ?: R.drawable.logo,
                                contentDescription = "Portada",
                                contentScale = ContentScale.Crop,
                                placeholder = painterResource(R.drawable.logo),
                                error = painterResource(R.drawable.logo),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { rotationZ = vinylRotation.value }
                                    .clip(CircleShape)
                                    .background(GurruRowBackground)
                            )
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF141110))
                                    .border(2.dp, theme.accent, CircleShape)
                            )
                        }
                    }
                    GurruDesignStyle.CYBER_GRID -> {
                        val artShape = RoundedCornerShape(10.dp)
                        AsyncImage(
                            model = track?.artUri ?: R.drawable.logo,
                            contentDescription = "Portada",
                            contentScale = ContentScale.Crop,
                            placeholder = painterResource(R.drawable.logo),
                            error = painterResource(R.drawable.logo),
                            modifier = Modifier
                                .fillMaxSize()
                                .shadow(12.dp, artShape)
                                .clip(artShape)
                                .background(GurruRowBackground)
                                .border(
                                    width = 2.dp,
                                    brush = Brush.linearGradient(listOf(theme.accent, theme.accent2)),
                                    shape = artShape
                                )
                        )
                    }
                    GurruDesignStyle.GLASS_AURORA -> {
                        val artShape = RoundedCornerShape(24.dp)
                        AsyncImage(
                            model = track?.artUri ?: R.drawable.logo,
                            contentDescription = "Portada",
                            contentScale = ContentScale.Crop,
                            placeholder = painterResource(R.drawable.logo),
                            error = painterResource(R.drawable.logo),
                            modifier = Modifier
                                .fillMaxSize()
                                .shadow(12.dp, artShape)
                                .clip(artShape)
                                .background(GurruRowBackground)
                                .border(
                                    width = 1.5.dp,
                                    brush = Brush.linearGradient(
                                        listOf(
                                            theme.accent.copy(alpha = 0.65f),
                                            theme.accent2.copy(alpha = 0.65f)
                                        )
                                    ),
                                    shape = artShape
                                )
                        )
                    }
                    GurruDesignStyle.AMOLED_MINIMAL -> {
                        val artShape = RoundedCornerShape(14.dp)
                        AsyncImage(
                            model = track?.artUri ?: R.drawable.logo,
                            contentDescription = "Portada",
                            contentScale = ContentScale.Crop,
                            placeholder = painterResource(R.drawable.logo),
                            error = painterResource(R.drawable.logo),
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(artShape)
                                .background(GurruRowBackground)
                                .border(1.dp, theme.softBlue.copy(alpha = 0.25f), artShape)
                        )
                    }
                    GurruDesignStyle.NEON_PILL -> {
                        AsyncImage(
                            model = track?.artUri ?: R.drawable.logo,
                            contentDescription = "Portada",
                            contentScale = ContentScale.Crop,
                            placeholder = painterResource(R.drawable.logo),
                            error = painterResource(R.drawable.logo),
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(12.dp))
                                .background(GurruRowBackground)
                                .shadow(12.dp, RoundedCornerShape(12.dp))
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(0.7f))

        Text(
            text = track?.artist ?: "Sin música todavía",
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = theme.soft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (queueExpanded) 12.dp else 8.dp)
        )
        Text(
            text = track?.title ?: "Elige una canción",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        val activeTrack = track
        val canOpenAlbum = activeTrack != null && onGoToAlbum != null &&
            (displayAlbum.isNotBlank() || activeTrack.origin == TrackOrigin.YOUTUBE)
        val openAlbumAction: () -> Unit = {
            if (activeTrack != null && onGoToAlbum != null && !resolvingAlbum) {
                if (displayAlbum.isNotBlank()) {
                    onGoToAlbum(activeTrack.copy(album = displayAlbum))
                } else if (activeTrack.origin == TrackOrigin.YOUTUBE) {
                    resolvingAlbum = true
                    scope.launch {
                        val resolved = viewModel.resolveAlbumForNavigation(activeTrack)
                        resolvingAlbum = false
                        if (!resolved.isNullOrBlank()) {
                            onGoToAlbum(activeTrack.copy(album = resolved))
                        } else {
                            // Si no se encontró álbum exacto, abrir página del artista donde están sus álbumes
                            onGoToAlbum(activeTrack.copy(album = ""))
                        }
                    }
                }
            }
        }
        Text(
            text = when {
                displayAlbum.isNotBlank() && canOpenAlbum -> "$displayAlbum ›"
                displayAlbum.isNotBlank() -> displayAlbum
                canOpenAlbum -> "Ir al álbum ›"
                else -> ""
            },
            fontSize = 13.sp,
            color = if (canOpenAlbum) theme.accent else theme.soft,
            fontWeight = if (canOpenAlbum) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (canOpenAlbum) Modifier.clickable { openAlbumAction() } else Modifier)
        )

        val currentAudio = audioInfo
        if (track != null && currentAudio != null) {
            val isHiRes = currentAudio.tier == AudioQualityTier.HI_RES
            val isLossless = currentAudio.isLossless
            val badgeBorderColor = when {
                isHiRes -> Color(0xFFFFD54F).copy(alpha = 0.72f)
                isLossless -> theme.accent.copy(alpha = 0.65f)
                else -> theme.soft.copy(alpha = 0.22f)
            }
            val badgeBgColor = when {
                isHiRes -> Color(0x22FFD54F)
                isLossless -> theme.accent.copy(alpha = 0.14f)
                else -> GurruRowBackground
            }
            val badgeTextColor = when {
                isHiRes -> Color(0xFFFFD54F)
                isLossless -> theme.accent
                else -> theme.soft
            }
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(badgeBgColor)
                        .border(1.dp, badgeBorderColor, RoundedCornerShape(12.dp))
                        .clickable { showAudioInfoDialog = true }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = badgeTextColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    val prefix = when {
                        isHiRes -> "HI-RES · "
                        isLossless -> "LOSSLESS · "
                        else -> ""
                    }
                    Text(
                        text = "$prefix${currentAudio.detailedSpec()}",
                        fontSize = 11.sp,
                        fontWeight = if (isLossless) FontWeight.ExtraBold else FontWeight.SemiBold,
                        color = badgeTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = formatDuration(positionMs), fontSize = 12.sp, color = theme.soft)
            Spacer(modifier = Modifier.weight(1f))
            Text(text = formatDuration(durationMs), fontSize = 12.sp, color = theme.soft)
        }
        Slider(
            value = sliderValue ?: progress,
            onValueChange = { sliderValue = it },
            onValueChangeFinished = {
                sliderValue?.let { viewModel.seekTo((it * durationMs.toFloat()).toLong()) }
                sliderValue = null
            },
            enabled = track != null,
            colors = SliderDefaults.colors(
                thumbColor = theme.accent,
                activeTrackColor = theme.accent,
                inactiveTrackColor = theme.soft.copy(alpha = 0.3f)
            ),
            /* Bolita: el pulgar es un círculo sólido del color del tema,
               como en la app anterior; antes era una rayita vertical. */
            thumb = {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .background(theme.accent, CircleShape)
                )
            },
            /* Pista limpia: rectángulo redondeado sin punto al final. */
            track = {
                val fraction = (sliderValue ?: progress).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(theme.soft.copy(alpha = 0.3f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .background(theme.accent)
                    )
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        /* ── Acciones: Me gusta, Letras, Playlist, Descargar e Ir al álbum ──
           FlowRow envuelve los botones en 1 o 2 filas centradas para que
           ninguna acción quede oculta fuera de la pantalla. */
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Botón Me gusta (Local y YouTube)
            if (activeTrack != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (isFavorite) Color(0xFFFF4D6D).copy(alpha = 0.22f) else GurruRowBackground)
                        .clickable { viewModel.toggleFavorite(activeTrack) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = if (isFavorite) "Quitar de Me gusta" else "Me gusta",
                        tint = if (isFavorite) Color(0xFFFF4D6D) else theme.accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Me gusta",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isFavorite) Color(0xFFFF4D6D) else Color.White
                    )
                }
            }

            // Botón Letras / Carátula
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (showLyrics) theme.accent else GurruRowBackground)
                    .clickable {
                        showLyrics = !showLyrics
                        if (showLyrics && lyricsData == null) {
                            viewModel.loadLyricsForCurrentTrack()
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (showLyrics) Icons.Default.Image else Icons.Default.Mic,
                    contentDescription = if (showLyrics) "Ver Carátula" else "Ver Letras",
                    tint = if (showLyrics) GurruBackground else theme.accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = if (showLyrics) "Carátula" else "Letras",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (showLyrics) GurruBackground else Color.White
                )
            }

            // Botón Agregar a playlist (Local y YouTube)
            if (activeTrack != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(GurruRowBackground)
                        .clickable { showAddToPlaylist = true }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.PlaylistAdd,
                        contentDescription = "Agregar a playlist",
                        tint = theme.accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Playlist",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            // Botón Descargar (solo canciones online de YouTube)
            if (isOnline) {
                when {
                    downloadProgress != null -> {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(GurruRowBackground)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                progress = { (downloadProgress / 100f).coerceIn(0f, 1f) },
                                color = theme.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Descargando $downloadProgress%",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                    isDownloaded -> {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(GurruRowBackground)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Descargada",
                                tint = Color(0xFF00E676),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Descargada",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                    else -> {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(GurruRowBackground)
                                .clickable {
                                    val t = track
                                    val vid = t?.youtubeId
                                    if (t != null && vid != null) {
                                        downloadsViewModel?.startDownload(
                                            YoutubeSearchResult(
                                                videoId = vid,
                                                title = t.title,
                                                artist = t.artist,
                                                durationSec = t.durationSec,
                                                thumbnailUrl = t.artUri,
                                                album = displayAlbum
                                            )
                                        )
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "Descargar",
                                tint = theme.accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Descargar",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            // Botón Ir al álbum
            if (canOpenAlbum) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(GurruRowBackground)
                        .clickable { openAlbumAction() }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (resolvingAlbum) {
                        CircularProgressIndicator(
                            color = theme.accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(15.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Album,
                            contentDescription = "Ir al álbum",
                            tint = theme.accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Ir al álbum",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
        // Fuente de la letra, chica y centrada bajo los botones
        if (showLyrics && lyricsData != null) {
            Text(
                text = "Fuente: ${lyricsData?.source}",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = theme.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { viewModel.toggleShuffle() }) {
                Icon(
                    imageVector = Icons.Default.Shuffle,
                    contentDescription = "Aleatorio",
                    tint = if (shuffle) theme.accent else Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            IconButton(onClick = { viewModel.prev() }, modifier = Modifier.size(56.dp)) {
                Icon(
                    imageVector = Icons.Default.SkipPrevious,
                    contentDescription = "Anterior",
                    tint = Color.White,
                    modifier = Modifier.size(44.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            val playShape = if (theme.designStyle == GurruDesignStyle.CYBER_GRID) {
                RoundedCornerShape(18.dp)
            } else {
                CircleShape
            }
            val playModifier = when (theme.designStyle) {
                GurruDesignStyle.CYBER_GRID, GurruDesignStyle.GLASS_AURORA -> Modifier
                    .size(72.dp)
                    .clip(playShape)
                    .background(Brush.linearGradient(listOf(theme.accent, theme.accent2)), playShape)
                GurruDesignStyle.VINYL_STUDIO -> Modifier
                    .size(72.dp)
                    .clip(playShape)
                    .background(theme.accent, playShape)
                    .border(2.dp, theme.softBlue.copy(alpha = 0.5f), playShape)
                else -> Modifier
                    .size(72.dp)
                    .background(theme.accent, playShape)
            }
            IconButton(
                onClick = { viewModel.togglePlay() },
                modifier = playModifier
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                    tint = GurruBackground,
                    modifier = Modifier.size(40.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(onClick = { viewModel.next() }, modifier = Modifier.size(56.dp)) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "Siguiente",
                    tint = Color.White,
                    modifier = Modifier.size(44.dp)
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            Box(contentAlignment = Alignment.BottomEnd) {
                IconButton(onClick = { viewModel.cycleRepeat() }) {
                    Icon(
                        imageVector = if (repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        contentDescription = "Repetir",
                        tint = if (repeatMode == RepeatMode.OFF) Color.White else theme.accent,
                        modifier = Modifier.size(26.dp)
                    )
                }
                if (repeatMode == RepeatMode.ONE) {
                    Text(
                        text = "1",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = theme.accent,
                        modifier = Modifier.padding(end = 6.dp, bottom = 4.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(0.25f))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { queueExpanded = !queueExpanded }
                .padding(top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "A continuación",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                text = "  ${queue.size} canciones",
                fontSize = 12.sp,
                color = theme.soft
            )
            Spacer(modifier = Modifier.weight(1f))
            Icon(
                imageVector = if (queueExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = if (queueExpanded) "Ocultar cola" else "Mostrar cola",
                tint = theme.soft,
                modifier = Modifier.size(24.dp)
            )
        }
        if (queueExpanded) {
            LazyColumn(state = queueListState, modifier = Modifier.weight(1f)) {
                itemsIndexed(queue, key = { idx, t -> "$idx-${t.id}" }) { idx, t ->
                    QueueRow(
                        track = t,
                        number = idx + 1,
                        playing = idx == currentIndex,
                        onClick = { viewModel.playAt(idx) }
                    )
                }
            }
        }
    }

    AnimatedVisibility(
        visible = showLyrics,
        enter = fadeIn(tween(240)) + slideInVertically(tween(260)) { it / 10 },
        exit = fadeOut(tween(200)) + slideOutVertically(tween(220)) { it / 10 }
    ) {
        ImmersiveLyricsScreen(
            track = track,
            lyrics = lyricsData,
            loading = loadingLyrics,
            isPlaying = isPlaying,
            positionMs = positionMs,
            durationMs = durationMs,
            offsetMs = lyricsOffsetMs,
            onAdjustOffset = { viewModel.adjustLyricsOffset(it) },
            onResetOffset = { viewModel.resetLyricsOffset() },
            onSeek = { viewModel.seekTo(it) },
            onTogglePlay = { viewModel.togglePlay() },
            onPrev = { viewModel.prev() },
            onNext = { viewModel.next() },
            onRetry = { viewModel.loadLyricsForCurrentTrack() },
            onClose = { showLyrics = false }
        )
    }
    }
}

@Composable
private fun QueueRow(track: Track, number: Int, playing: Boolean, onClick: () -> Unit) {
    val theme = LocalGurruTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (playing) theme.accent.copy(alpha = 0.12f) else Color.Transparent)
            .clickable { onClick() }
            .padding(vertical = 5.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = number.toString(),
            fontSize = 13.sp,
            color = if (playing) theme.accent else theme.soft,
            modifier = Modifier.width(28.dp),
            textAlign = TextAlign.Center
        )
        AsyncImage(
            model = track.artUri ?: R.drawable.logo,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            placeholder = painterResource(R.drawable.logo),
            error = painterResource(R.drawable.logo),
            modifier = Modifier
                .size(44.dp)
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
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = if (playing) theme.accent else Color.White,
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
    }
}

// ── Mini reproductor arriba al maximizar "A continuación" ─────────────────────

@Composable
private fun QueueMiniPlayerHeader(
    track: Track?,
    isPlaying: Boolean,
    progress: Float,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onCollapse: () -> Unit
) {
    val theme = LocalGurruTheme.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(gurruPillBrush())
            .border(1.dp, theme.softBlue.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .clickable { onCollapse() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = track?.artUri ?: R.drawable.logo,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                placeholder = painterResource(R.drawable.logo),
                error = painterResource(R.drawable.logo),
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(GurruRowBackground)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    text = track?.title ?: "Sin música",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track?.artist ?: "",
                    fontSize = 12.sp,
                    color = theme.soft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onPrev, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Default.SkipPrevious,
                    contentDescription = "Anterior",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            IconButton(
                onClick = onTogglePlay,
                modifier = Modifier
                    .size(40.dp)
                    .background(theme.accent, CircleShape)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                    tint = GurruBackground,
                    modifier = Modifier.size(24.dp)
                )
            }
            IconButton(onClick = onNext, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "Siguiente",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(theme.soft.copy(alpha = 0.2f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(theme.accent)
            )
        }
    }
}

// ── Vista inmersiva de Letras (paleta fiel a Gurru Music y tema neón activo) ───

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImmersiveLyricsScreen(
    track: Track?,
    lyrics: LyricsData?,
    loading: Boolean,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    offsetMs: Long,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onSeek: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit
) {
    val theme = LocalGurruTheme.current
    val context = LocalContext.current
    val topBg = remember(theme) { lerp(theme.background, theme.accent2, 0.24f) }
    val midBg = remember(theme) { lerp(theme.background, theme.accent2, 0.10f) }
    val bottomBg = theme.pillBottom

    var showTimerControls by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableStateOf<Float?>(null) }
    val progress = (if (durationMs > 0) positionMs.toFloat() / durationMs.toFloat() else 0f)
        .coerceIn(0f, 1f)

    val effectivePosMs = (positionMs + offsetMs).coerceAtLeast(0L)
    val activeIndex = remember(effectivePosMs, lyrics) {
        if (lyrics != null && lyrics.isSynced) {
            lyrics.lines.indexOfLast { it.timeMs <= effectivePosMs }.coerceAtLeast(0)
        } else -1
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to topBg,
                        0.42f to midBg,
                        1.0f to bottomBg
                    )
                )
            )
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ── Cabecera limpia superior (flecha abajo, portada, título/artista, compartir, temporizador, recargar) ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Cerrar letras",
                        tint = theme.soft,
                        modifier = Modifier.size(28.dp)
                    )
                }
                AsyncImage(
                    model = track?.artUri ?: R.drawable.logo,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    placeholder = painterResource(R.drawable.logo),
                    error = painterResource(R.drawable.logo),
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(GurruRowBackground)
                        .border(1.dp, theme.softBlue.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp)
                ) {
                    Text(
                        text = track?.title ?: "Sin canción",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track?.artist ?: "",
                        color = theme.soft,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (lyrics != null && lyrics.lines.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            val activeLine = lyrics.lines.getOrNull(activeIndex)?.text
                            val snippet = activeLine?.takeIf { it.isNotBlank() }
                                ?: lyrics.lines.take(4).joinToString("\n") { it.text }
                            val shareText = buildString {
                                append("“$snippet”\n\n")
                                track?.let { append("${it.title} — ${it.artist}\n") }
                                append("Escuchando en Gurru Music")
                            }
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(intent, "Compartir letra"))
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Compartir letra",
                            tint = theme.soft,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                if (lyrics?.isSynced == true) {
                    IconButton(
                        onClick = { showTimerControls = !showTimerControls },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = "Ajustar sincronización",
                            tint = if (showTimerControls || offsetMs != 0L) theme.accent else theme.soft,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                IconButton(onClick = onRetry, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Recargar letra",
                        tint = theme.soft,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Control discreto de desfase (solo visible al tocar el reloj)
            if (showTimerControls && lyrics?.isSynced == true) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(GurruRowBackground)
                            .border(1.dp, theme.softBlue.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                            .clickable { onAdjustOffset(-500L) }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text("-0.5s", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = theme.accent)
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    val sec = offsetMs / 1000.0
                    val label = if (offsetMs == 0L) "Sincronía: 0.0s"
                    else if (offsetMs > 0L) "Sincronía: +%.1fs".format(sec)
                    else "Sincronía: %.1fs".format(sec)
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.soft,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onResetOffset() }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(GurruRowBackground)
                            .border(1.dp, theme.softBlue.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                            .clickable { onAdjustOffset(500L) }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text("+0.5s", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = theme.accent)
                    }
                }
            }

            // ── Cuerpo principal de letras con gradiente de desvanecimiento superior/inferior ──
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                when {
                    loading -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                color = theme.accent,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(38.dp)
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Text("Buscando letra…", color = theme.soft, fontSize = 15.sp)
                        }
                    }
                    lyrics == null || lyrics.lines.isEmpty() -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Text(
                                text = "No se encontró la letra de esta canción",
                                color = theme.soft,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(theme.accent)
                                    .clickable { onRetry() }
                                    .padding(horizontal = 18.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    tint = GurruBackground,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Reintentar",
                                    color = GurruBackground,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                    else -> {
                        val listState = rememberLazyListState()
                        LaunchedEffect(activeIndex) {
                            if (lyrics.isSynced && activeIndex >= 0 && !listState.isScrollInProgress) {
                                listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
                            }
                        }

                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 72.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(lyrics.lines) { index, line ->
                                val isActive = index == activeIndex
                                val isPast = activeIndex >= 0 && index < activeIndex
                                val scale by animateFloatAsState(
                                    targetValue = if (isActive) 1.03f else 1f,
                                    animationSpec = tween(durationMillis = 240),
                                    label = "lyric_scale"
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = line.timeMs >= 0) {
                                            onSeek((line.timeMs - offsetMs).coerceAtLeast(0L))
                                        }
                                        .padding(vertical = if (isActive) 11.dp else 8.dp)
                                ) {
                                    Text(
                                        text = line.text,
                                        textAlign = TextAlign.Start,
                                        fontSize = if (isActive) 25.sp else 22.sp,
                                        lineHeight = if (isActive) 33.sp else 29.sp,
                                        fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Bold,
                                        color = when {
                                            isActive -> Color.White
                                            !lyrics.isSynced -> Color.White.copy(alpha = 0.88f)
                                            isPast -> theme.soft.copy(alpha = 0.36f)
                                            else -> theme.soft.copy(alpha = 0.56f)
                                        },
                                        style = if (isActive) {
                                            TextStyle(
                                                shadow = Shadow(
                                                    color = theme.accent.copy(alpha = 0.72f),
                                                    offset = Offset.Zero,
                                                    blurRadius = 22f
                                                )
                                            )
                                        } else {
                                            TextStyle.Default
                                        },
                                        modifier = Modifier.scale(scale)
                                    )
                                }
                            }
                            item {
                                Text(
                                    text = "Fuente: ${lyrics.source}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = theme.soft.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(top = 18.dp)
                                )
                            }
                        }

                        // Desvanecimiento superior e inferior sobre las letras
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(34.dp)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(topBg.copy(alpha = 0.92f), Color.Transparent)
                                    )
                                )
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(54.dp)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, bottomBg.copy(alpha = 0.96f))
                                    )
                                )
                        )
                    }
                }
            }

            // ── Mini barra inferior de progreso y controles ──
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                Slider(
                    value = sliderValue ?: progress,
                    onValueChange = { sliderValue = it },
                    onValueChangeFinished = {
                        sliderValue?.let { onSeek((it * durationMs.toFloat()).toLong()) }
                        sliderValue = null
                    },
                    enabled = track != null,
                    colors = SliderDefaults.colors(
                        thumbColor = theme.accent,
                        activeTrackColor = theme.accent,
                        inactiveTrackColor = theme.soft.copy(alpha = 0.22f)
                    ),
                    thumb = {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .background(theme.accent, CircleShape)
                        )
                    },
                    track = {
                        val fraction = (sliderValue ?: progress).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(theme.soft.copy(alpha = 0.22f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .fillMaxHeight()
                                    .background(theme.accent)
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatDuration(positionMs),
                        fontSize = 11.sp,
                        color = theme.soft.copy(alpha = 0.8f)
                    )
                    Text(
                        text = formatDuration(durationMs),
                        fontSize = 11.sp,
                        color = theme.soft.copy(alpha = 0.8f)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onPrev, modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "Anterior",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(20.dp))
                    IconButton(
                        onClick = onTogglePlay,
                        modifier = Modifier
                            .size(52.dp)
                            .background(theme.accent, CircleShape)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                            tint = GurruBackground,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(20.dp))
                    IconButton(onClick = onNext, modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Siguiente",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioInfoDialog(
    info: AudioStreamInfo,
    onDismiss: () -> Unit
) {
    val theme = LocalGurruTheme.current
    val context = LocalContext.current
    val floatPcm by HiResAudioPreferences.floatPcmEnabled.collectAsState()
    val outputLabel = remember(info) { AudioQualityDetector.detectActiveAudioOutputLabel(context) }
    val tierColor = when (info.tier) {
        AudioQualityTier.HI_RES -> Color(0xFFFFD54F)
        AudioQualityTier.LOSSLESS -> theme.accent
        else -> Color.White
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GurruDialogBackground,
        tonalElevation = 0.dp,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = tierColor,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Calidad de audio",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(GurruDialogFieldBackground)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AudioDetailRow("Nivel", info.tier.label, valueColor = tierColor)
                AudioDetailRow("Formato", info.codecLabel.ifBlank { "Estándar" })
                val depthRate = buildList {
                    if (info.bitDepth > 0) add("${info.bitDepth}-bit")
                    val rate = AudioQualityDetector.formatSampleRate(info.sampleRateHz)
                    if (rate.isNotEmpty()) add(rate)
                }.joinToString(" / ").ifBlank { "No reportado" }
                AudioDetailRow("Resolución", depthRate)
                val bitrateText = when {
                    info.bitrateKbps > 0 -> "${info.bitrateKbps} kbps"
                    info.isLossless -> "Sin pérdida (variable)"
                    else -> "Automático"
                }
                AudioDetailRow("Bitrate", bitrateText)
                val chText = when (info.channelCount) {
                    1 -> "Mono (1 canal)"
                    2 -> "Estéreo (2 canales)"
                    in 3..16 -> "${info.channelCount} canales"
                    else -> "Estéreo"
                }
                AudioDetailRow("Canales", chText)
                AudioDetailRow(
                    "Motor activo",
                    if (floatPcm) "Float PCM (24/32-bit)" else "PCM estándar (16-bit)"
                )
                AudioDetailRow("Salida detectada", outputLabel)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar", color = theme.accent, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun AudioDetailRow(
    label: String,
    value: String,
    valueColor: Color = Color.White
) {
    val theme = LocalGurruTheme.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            color = theme.soft
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
    }
}
