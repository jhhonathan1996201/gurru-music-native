package com.gurru.music

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.gurru.music.data.AppUpdateRepository
import com.gurru.music.data.BackupSummary
import com.gurru.music.data.CrashReporter
import com.gurru.music.data.RoomRepository
import com.gurru.music.data.YoutubeRepository
import com.gurru.music.player.PlayerManager
import com.gurru.music.player.PlayerViewModel
import com.gurru.music.ui.AppUpdateDialog
import com.gurru.music.ui.AppUpdateViewModel
import com.gurru.music.ui.ArtistScreen
import com.gurru.music.ui.ArtistViewModel
import com.gurru.music.ui.AuthScreen
import com.gurru.music.ui.AuthViewModel
import com.gurru.music.ui.ComingSoonScreen
import com.gurru.music.ui.DownloadsScreen
import com.gurru.music.ui.DownloadsViewModel
import com.gurru.music.ui.HomeScreen
import com.gurru.music.ui.LibraryScreen
import com.gurru.music.ui.PlayerScreen
import com.gurru.music.ui.RoomScreen
import com.gurru.music.ui.RoomViewModel
import com.gurru.music.ui.SettingsScreen
import com.gurru.music.ui.SettingsViewModel
import com.gurru.music.ui.YoutubeViewModel
import com.gurru.music.ui.components.BottomBar
import com.gurru.music.ui.components.BottomSection
import com.gurru.music.ui.components.MiniPlayer
import com.gurru.music.ui.theme.GurruBackground
import com.gurru.music.ui.theme.GurruDialogBackground
import com.gurru.music.ui.theme.LocalGurruTheme
import com.gurru.music.ui.theme.gurruScreenBrush
import com.gurru.music.ui.tv.GurruTvApp
import com.gurru.music.ui.tv.isGoogleTv
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/* Gurru Music nativa — Fase 1: Biblioteca local + reproductor.
   Fase 3: YouTube online.
   Una sola Activity con Navigation Compose. */
class MainActivity : ComponentActivity() {

    private val sharedPlaylistUrl = MutableStateFlow<String?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* No bloqueante: la reproducción continúa aunque el usuario deniegue las notificaciones. */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        handleIncomingIntent(intent)
        setContent {
            val pendingImportUrl by sharedPlaylistUrl.collectAsState()
            GurruApp(
                pendingImportUrl = pendingImportUrl,
                onConsumePendingImportUrl = { sharedPlaylistUrl.value = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim() ?: return
        if (YoutubeRepository.extractPlaylistId(sharedText) != null) {
            sharedPlaylistUrl.value = sharedText
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val roomUi = RoomRepository.state.value
            val snap = roomUi.snapshot
            val inRoom = snap != null
            val canCtrlRoom = snap?.canControl(roomUi.selfMemberId) == true

            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (inRoom) {
                        if (canCtrlRoom) {
                            if (snap?.playback?.isPlaying == true) RoomRepository.sendPause()
                            else RoomRepository.sendPlay()
                        }
                    } else {
                        PlayerManager.togglePlay()
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    if (inRoom) {
                        if (canCtrlRoom) RoomRepository.sendPlay()
                    } else {
                        PlayerManager.play()
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    if (inRoom) {
                        if (canCtrlRoom) RoomRepository.sendPause()
                    } else {
                        PlayerManager.pause()
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    if (inRoom) {
                        if (canCtrlRoom) RoomRepository.sendNext()
                    } else {
                        PlayerManager.next()
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    if (!inRoom) {
                        PlayerManager.prev()
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}

@Composable
fun GurruApp(
    pendingImportUrl: String? = null,
    onConsumePendingImportUrl: () -> Unit = {}
) {
    val playerViewModel: PlayerViewModel   = viewModel()
    val settingsViewModel: SettingsViewModel = viewModel()
    val youtubeViewModel: YoutubeViewModel = viewModel()   // Fase 3
    val downloadsViewModel: DownloadsViewModel = viewModel() // Descargas
    val artistViewModel: ArtistViewModel = viewModel()       // Fase 4
    val authViewModel: AuthViewModel = viewModel()           // Cuentas Firebase opcionales
    val appUpdateViewModel: AppUpdateViewModel = viewModel() // Actualizaciones dentro de la app
    val roomViewModel: RoomViewModel = viewModel()           // Salas sincronizadas (Escuchar juntos)

    val currentTheme by settingsViewModel.theme.collectAsState()
    val context = LocalContext.current
    val isTv = remember(context) { context.isGoogleTv() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route

    val currentTrack by playerViewModel.currentTrack.collectAsState()
    val isPlaying    by playerViewModel.isPlaying.collectAsState()
    val onboardingDismissed by authViewModel.onboardingDismissed.collectAsState()
    val currentUser by authViewModel.currentUser.collectAsState()
    val syncBusy by authViewModel.syncBusy.collectAsState()
    val pendingCloudRestore by authViewModel.pendingCloudRestore.collectAsState()
    val updateState by appUpdateViewModel.uiState.collectAsState()
    val roomState by roomViewModel.state.collectAsState()

    val installPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        appUpdateViewModel.onInstallPermissionReturned()
    }

    LaunchedEffect(Unit) {
        appUpdateViewModel.checkAutomaticallyIfNeeded(forceOnLaunch = true)
    }

    LaunchedEffect(currentUser) {
        CrashReporter.setUserId(currentUser?.uid)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                appUpdateViewModel.checkAutomaticallyIfNeeded(forceOnLaunch = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var handledInitialAuthPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(onboardingDismissed, currentUser, isTv) {
        if (!isTv && !handledInitialAuthPrompt && onboardingDismissed != null) {
            handledInitialAuthPrompt = true
            if (onboardingDismissed == false && currentUser == null) {
                navController.navigate("auth") {
                    launchSingleTop = true
                }
            }
        }
    }

    LaunchedEffect(pendingImportUrl) {
        if (!pendingImportUrl.isNullOrBlank()) {
            navController.navigate("home") {
                popUpTo("home") { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    val selectedSection = when {
        route == "home" || route?.startsWith("artist/") == true -> BottomSection.HOME
        route == "library" || route == "player"                 -> BottomSection.LIBRARY
        route == "downloads"                                    -> BottomSection.DOWNLOADS
        route == "settings"                                     -> BottomSection.SETTINGS
        else -> BottomSection.HOME
    }

    /* El tema de color guardado se provee a toda la app: al cambiarlo
       en Ajustes, la barra, el mini reproductor y todas las pantallas
       cambian de color al instante, sin reiniciar. */
    CompositionLocalProvider(LocalGurruTheme provides currentTheme) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(gurruScreenBrush())
        ) {
            if (isTv) {
                GurruTvApp(
                    playerViewModel = playerViewModel,
                    youtubeViewModel = youtubeViewModel,
                    settingsViewModel = settingsViewModel,
                    roomViewModel = roomViewModel,
                    authViewModel = authViewModel,
                    appUpdateViewModel = appUpdateViewModel
                )
            } else {
            Column(modifier = Modifier.fillMaxSize()) {
                NavHost(
                    navController    = navController,
                    startDestination = "home",
                    modifier         = Modifier.weight(1f)
                ) {
                    composable("home") {
                        HomeScreen(
                            viewModel = youtubeViewModel,
                            downloadsViewModel = downloadsViewModel,
                            authViewModel = authViewModel,
                            pendingImportUrl = pendingImportUrl,
                            onConsumePendingImportUrl = onConsumePendingImportUrl,
                            onOpenPlayer = { navController.navigate("player") },
                            onOpenArtist = { artist ->
                                navController.navigate("artist/${Uri.encode(artist)}")
                            },
                            onOpenAccount = {
                                if (currentUser != null) {
                                    navController.navigate("settings") {
                                        popUpTo("home") { inclusive = false }
                                        launchSingleTop = true
                                    }
                                } else {
                                    navController.navigate("auth") {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            activeRoomName = roomState.snapshot?.name,
                            activeRoomCount = roomState.snapshot?.members?.size ?: 0,
                            onOpenRooms = {
                                navController.navigate("rooms") {
                                    launchSingleTop = true
                                }
                            }
                        )
                    }
                    composable("library") {
                        LibraryScreen(
                            viewModel = playerViewModel,
                            downloadsViewModel = downloadsViewModel,
                            onOpenPlayer = { navController.navigate("player") }
                        )
                    }
                    composable("player") {
                        PlayerScreen(
                            viewModel = playerViewModel,
                            downloadsViewModel = downloadsViewModel,
                            onGoToAlbum = { track ->
                                if (track.origin == com.gurru.music.data.TrackOrigin.LOCAL) {
                                    if (track.album.isNotBlank()) {
                                        playerViewModel.requestLibraryAlbum(track.album)
                                        navController.navigate("library") {
                                            popUpTo("library") { inclusive = false }
                                            launchSingleTop = true
                                        }
                                    }
                                } else {
                                    val targetArtist = track.artist.ifBlank { return@PlayerScreen }
                                    artistViewModel.load(targetArtist, targetAlbum = track.album.takeIf { it.isNotBlank() })
                                    navController.navigate("artist/${Uri.encode(targetArtist)}")
                                }
                            }
                        )
                    }
                    composable("settings") {
                        SettingsScreen(
                            viewModel = settingsViewModel,
                            playerViewModel = playerViewModel,
                            youtubeViewModel = youtubeViewModel,
                            authViewModel = authViewModel,
                            appUpdateViewModel = appUpdateViewModel,
                            onOpenAuth = {
                                navController.navigate("auth") {
                                    launchSingleTop = true
                                }
                            }
                        )
                    }
                    composable("auth") {
                        AuthScreen(
                            viewModel = authViewModel,
                            onDone = {
                                val popped = navController.popBackStack()
                                if (!popped) {
                                    navController.navigate("home") {
                                        popUpTo("auth") { inclusive = true }
                                        launchSingleTop = true
                                    }
                                }
                            }
                        )
                    }
                    // ── Fase 4: página del artista ───────────────────────
                    composable(
                        "artist/{artistName}",
                        arguments = listOf(navArgument("artistName") { type = NavType.StringType })
                    ) { entry ->
                        val raw = entry.arguments?.getString("artistName") ?: ""
                        ArtistScreen(
                            artistName = Uri.decode(raw),
                            artistViewModel = artistViewModel,
                            youtubeViewModel = youtubeViewModel,
                            downloadsViewModel = downloadsViewModel,
                            onOpenPlayer = { navController.navigate("player") },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    // ── Pestaña Descargas ────────────────────────────────────
                    composable("downloads") {
                        DownloadsScreen(
                            viewModel = downloadsViewModel,
                            onOpenPlayer = { navController.navigate("player") },
                            onLibraryChanged = { playerViewModel.scanLibrary() }
                        )
                    }
                    composable("rooms") {
                        RoomScreen(
                            viewModel = roomViewModel,
                            authViewModel = authViewModel,
                            onBack = { navController.popBackStack() },
                            onOpenPlayer = { navController.navigate("player") }
                        )
                    }
                    composable(
                        "coming/{section}",
                        arguments = listOf(navArgument("section") { type = NavType.StringType })
                    ) { entry ->
                        ComingSoonScreen(title = entry.arguments?.getString("section") ?: "")
                    }
                }

                val activeSnap = roomState.snapshot
                if (activeSnap != null && route != "rooms" && route != "auth") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0E2942))
                            .clickable {
                                navController.navigate("rooms") { launchSingleTop = true }
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF22C55E))
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "En sala: ${activeSnap.name} · ${activeSnap.members.size} conectados — Toca para volver",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val track = currentTrack
                if (track != null && route != "player" && route != "auth") {
                    MiniPlayer(
                        track         = track,
                        isPlaying     = isPlaying,
                        onTogglePlay  = { playerViewModel.togglePlay() },
                        onNext        = { playerViewModel.next() },
                        onOpenPlayer  = { navController.navigate("player") }
                    )
                }

                if (route != "auth") {
                    BottomBar(
                        selected = selectedSection,
                        onSelect = { section ->
                            when (section) {
                                BottomSection.HOME -> navController.navigate("home") {
                                    popUpTo("home") { inclusive = false }
                                    launchSingleTop = true
                                }
                                BottomSection.LIBRARY -> navController.navigate("library") {
                                    popUpTo("home") { inclusive = false }
                                    launchSingleTop = true
                                }
                                BottomSection.DOWNLOADS -> navController.navigate("downloads") {
                                    popUpTo("home") { inclusive = false }
                                    launchSingleTop = true
                                }
                                BottomSection.SETTINGS -> navController.navigate("settings") {
                                    popUpTo("home") { inclusive = false }
                                    launchSingleTop = true
                                }
                            }
                        }
                    )
                }
            }
            }

            pendingCloudRestore?.let { (_, summary) ->
                RestoreCloudConfirmDialog(
                    summary = summary,
                    busy = syncBusy,
                    onDismiss = { authViewModel.cancelCloudRestore() },
                    onConfirm = {
                        authViewModel.confirmCloudRestore {
                            youtubeViewModel.reloadFromRepository()
                        }
                    }
                )
            }

            if (updateState.showDialog && updateState.availableUpdate != null) {
                AppUpdateDialog(
                    state = updateState,
                    onStartDownload = { appUpdateViewModel.startDownloadAndInstall() },
                    onCancelDownload = { appUpdateViewModel.cancelDownload() },
                    onRequestInstallPermission = {
                        installPermissionLauncher.launch(
                            AppUpdateRepository.buildUnknownSourcesSettingsIntent(context)
                        )
                    },
                    onInstallNow = { appUpdateViewModel.installDownloadedApk() },
                    onOpenInBrowser = { appUpdateViewModel.openReleasePageInBrowser() },
                    onDismiss = { appUpdateViewModel.dismissDialog(rememberSkip = true) }
                )
            }
        }
    }
}

@Composable
private fun RestoreCloudConfirmDialog(
    summary: BackupSummary,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val theme = LocalGurruTheme.current
    val dateLabel = remember(summary.exportedAtMs) {
        if (summary.exportedAtMs > 0L) {
            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(summary.exportedAtMs))
        } else {
            "Fecha reciente"
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = GurruDialogBackground,
        tonalElevation = 0.dp,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Text(
                text = "Respaldo encontrado en tu cuenta",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Tu cuenta tiene un respaldo en la nube ($dateLabel). ¿Deseas restaurarlo en este dispositivo?",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 13.5.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "• Favoritos: ${summary.favoritesCount}\n" +
                        "• Playlists: ${summary.playlistsCount}\n" +
                        "• Recientes YouTube: ${summary.youtubeRecentsCount}\n" +
                        "• Historial Para ti: ${summary.youtubeHistoryCount}\n" +
                        "• Reproducciones locales: ${summary.localPlayCountsCount}",
                    color = theme.soft,
                    fontSize = 13.sp,
                    lineHeight = 20.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = theme.accent,
                    contentColor = GurruBackground
                )
            ) {
                Text(if (busy) "Restaurando…" else "Restaurar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text("Mantener locales", color = theme.soft)
            }
        }
    )
}
