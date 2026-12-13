package com.gurru.music.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.gurru.music.BuildConfig
import com.gurru.music.data.AudioQualityDetector
import com.gurru.music.data.BackupSummary
import com.gurru.music.data.FeedbackCategory
import com.gurru.music.data.FeedbackEntry
import com.gurru.music.player.PlayerViewModel
import com.gurru.music.ui.theme.GurruBackground
import com.gurru.music.ui.theme.GurruColorPreset
import com.gurru.music.ui.theme.GurruDesignStyle
import com.gurru.music.ui.theme.GurruDialogBackground
import com.gurru.music.ui.theme.GurruDialogFieldBackground
import com.gurru.music.ui.theme.GurruRowBackground
import com.gurru.music.ui.theme.GurruStylePreset
import com.gurru.music.ui.theme.GurruTheme
import com.gurru.music.ui.theme.LocalGurruTheme
import com.gurru.music.ui.theme.resolveGurruTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/* Ajustes: color del tema (7 temas neón, se aplican al instante en
   toda la app), letras, YouTube, Feedback y créditos. */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    playerViewModel: PlayerViewModel,
    youtubeViewModel: YoutubeViewModel? = null,
    authViewModel: AuthViewModel? = null,
    appUpdateViewModel: AppUpdateViewModel? = null,
    onOpenAuth: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val theme = LocalGurruTheme.current
    val currentTheme by viewModel.theme.collectAsState()
    val currentUser = authViewModel?.currentUser?.collectAsState()?.value
    val lastCloudSyncMs = authViewModel?.lastCloudSyncMs?.collectAsState()?.value ?: 0L
    val syncBusy = authViewModel?.syncBusy?.collectAsState()?.value ?: false
    val syncStatusMessage = authViewModel?.syncStatusMessage?.collectAsState()?.value
    val updateState = appUpdateViewModel?.uiState?.collectAsState()?.value
    val hiResFloatPcm by viewModel.hiResFloatPcm.collectAsState()
    val hiResRestartNotice by viewModel.hiResRestartNotice.collectAsState()
    val context = LocalContext.current
    val outputRoute = remember(hiResFloatPcm) { AudioQualityDetector.detectActiveAudioOutputLabel(context) }
    val feedbackEntries by viewModel.feedbackEntries.collectAsState()
    val feedbackSending by viewModel.feedbackSending.collectAsState()
    val feedbackStatusMessage by viewModel.feedbackStatusMessage.collectAsState()
    val backupBusy by viewModel.backupBusy.collectAsState()
    val backupStatusMessage by viewModel.backupStatusMessage.collectAsState()
    val pendingImport by viewModel.pendingImport.collectAsState()
    var showFeedbackDialog by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackupToUri(uri)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.prepareImportFromUri(uri)
        }
    }

    if (showFeedbackDialog) {
        FeedbackDialog(
            hasCrashLog = viewModel.hasRecentCrashLog(),
            initialContactEmail = currentUser?.email.orEmpty(),
            onDismiss = { showFeedbackDialog = false },
            onSubmit = { category, rating, message, contactEmail, includeDiag, screenshotUri ->
                showFeedbackDialog = false
                viewModel.submitAndSendFeedback(
                    category = category,
                    rating = rating,
                    message = message,
                    contactEmail = contactEmail,
                    includeDiagnostics = includeDiag,
                    screenshotUri = screenshotUri
                )
            }
        )
    }

    pendingImport?.let { (_, summary) ->
        ImportBackupConfirmDialog(
            summary = summary,
            busy = backupBusy,
            onDismiss = { viewModel.cancelPendingImport() },
            onConfirm = {
                viewModel.confirmPendingImport {
                    youtubeViewModel?.reloadFromRepository()
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .background(GurruBackground)
            .padding(horizontal = 20.dp)
    ) {
        item {
            Text(
                text = "Ajustes",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(top = 20.dp, bottom = 16.dp)
            )
        }
        if (authViewModel != null) {
            item {
                Text(
                    text = "Cuenta y nube",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = theme.soft,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                if (currentUser == null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 22.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(GurruRowBackground)
                            .border(1.dp, theme.soft.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                            .padding(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = null,
                                tint = theme.accent,
                                modifier = Modifier.size(34.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Modo invitado",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = "Inicia sesión con correo o Google para sincronizar favoritos, playlists e historial en la nube.",
                                    color = theme.soft.copy(alpha = 0.85f),
                                    fontSize = 12.5.sp
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(theme.accent.copy(alpha = 0.18f))
                                .clickable(onClick = onOpenAuth)
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Iniciar sesión o crear cuenta",
                                color = theme.accent,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                        if (!syncStatusMessage.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = syncStatusMessage,
                                color = theme.soft,
                                fontSize = 12.sp
                            )
                        }
                    }
                } else {
                    val lastSyncText = remember(lastCloudSyncMs) {
                        if (lastCloudSyncMs > 0L) {
                            "Última sincronización: " + SimpleDateFormat(
                                "dd/MM/yyyy HH:mm",
                                Locale.getDefault()
                            ).format(Date(lastCloudSyncMs))
                        } else {
                            "Sin sincronización en la nube aún"
                        }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 22.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(GurruRowBackground)
                            .border(1.dp, theme.accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .padding(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(theme.accent.copy(alpha = 0.22f), CircleShape)
                                    .border(1.dp, theme.accent, CircleShape)
                            ) {
                                Text(
                                    text = currentUser.displayName.take(1).uppercase(),
                                    color = theme.accent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = currentUser.displayName,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${currentUser.email} · ${currentUser.provider}",
                                    color = theme.soft,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { authViewModel.signOut() },
                                enabled = !syncBusy,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Logout,
                                    contentDescription = "Cerrar sesión",
                                    tint = theme.soft.copy(alpha = 0.8f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = lastSyncText,
                            color = theme.soft.copy(alpha = 0.78f),
                            fontSize = 11.5.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(theme.accent.copy(alpha = 0.18f))
                                    .clickable(enabled = !syncBusy) { authViewModel.uploadBackupNow() }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CloudUpload,
                                    contentDescription = null,
                                    tint = theme.accent,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (syncBusy) "Sincronizando…" else "Subir nube",
                                    color = theme.accent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(GurruDialogFieldBackground)
                                    .border(1.dp, theme.soft.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                                    .clickable(enabled = !syncBusy) { authViewModel.requestRestoreFromCloud() }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CloudDownload,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Restaurar",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                        if (!syncStatusMessage.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = syncStatusMessage,
                                color = theme.soft,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
        item {
            Text(
                text = "Tema y estilo visual",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = theme.soft,
                modifier = Modifier.padding(bottom = 10.dp)
            )
            Text(
                text = "Estilo de diseño",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                text = "Cambia fondo, bordes, formas y portada del reproductor",
                fontSize = 12.sp,
                color = theme.soft.copy(alpha = 0.78f),
                modifier = Modifier.padding(bottom = 10.dp)
            )
        }
        items(viewModel.stylePresets.chunked(2), key = { "style-${it.firstOrNull()?.id ?: ""}" }) { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                for (styleItem in row) {
                    val active = styleItem.id == currentTheme.styleId
                    val previewTheme = resolveGurruTheme(styleItem.id, currentTheme.colorId)
                    StylePresetCard(
                        styleItem = styleItem,
                        previewTheme = previewTheme,
                        active = active,
                        onSelect = { viewModel.selectStyle(styleItem.id) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (row.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Color de acento",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                text = "Se aplica sobre el estilo activo sin perder tu diseño",
                fontSize = 12.sp,
                color = theme.soft.copy(alpha = 0.78f),
                modifier = Modifier.padding(bottom = 10.dp)
            )
        }
        items(viewModel.colorPresets.chunked(2), key = { "color-${it.firstOrNull()?.id ?: ""}" }) { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                for (colorItem in row) {
                    val active = colorItem.id == currentTheme.colorId
                    ColorPresetCard(
                        colorItem = colorItem,
                        active = active,
                        onSelect = { viewModel.selectColor(colorItem.id) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (row.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
        item {
            Text(
                text = "Letras",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = theme.soft,
                modifier = Modifier.padding(top = 28.dp, bottom = 8.dp)
            )
        }
        item {
            // Las letras se guardan dentro de la app para verlas sin
            // internet. Al descargar una canción su letra se guarda sola;
            // aquí se bajan las de toda la Biblioteca de una vez.
            val batchRunning by playerViewModel.lyricsBatchRunning.collectAsState()
            val batchDone by playerViewModel.lyricsBatchDone.collectAsState()
            val batchTotal by playerViewModel.lyricsBatchTotal.collectAsState()
            val batchFound by playerViewModel.lyricsBatchFound.collectAsState()
            val batchFinished by playerViewModel.lyricsBatchFinished.collectAsState()
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Las letras se guardan dentro de la app para verlas sin internet. Al descargar una canción, su letra se guarda sola.",
                    fontSize = 14.sp,
                    color = Color.White.copy(alpha = 0.8f)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(theme.accent.copy(alpha = 0.18f))
                        .clickable(enabled = !batchRunning) { playerViewModel.downloadLibraryLyrics() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (batchRunning) "Descargando letras… $batchDone/$batchTotal"
                        else "Descargar letras de la Biblioteca",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = theme.accent
                    )
                }
                if (batchRunning) {
                    Text(
                        text = "Guardadas: $batchFound de $batchDone revisadas",
                        fontSize = 13.sp,
                        color = theme.soft,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                } else if (batchFinished) {
                    Text(
                        text = "Listo: $batchFound letras guardadas de $batchTotal canciones.",
                        fontSize = 13.sp,
                        color = theme.soft,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
        if (youtubeViewModel != null) {
            item {
                val hideRecents by youtubeViewModel.hideRecents.collectAsState()
                Text(
                    text = "YouTube",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = theme.soft,
                    modifier = Modifier.padding(top = 28.dp, bottom = 8.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(GurruRowBackground)
                        .clickable { youtubeViewModel.toggleHideRecents() }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Esconder escuchados recientes",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        Text(
                            text = "Oculta la sección \"Escuchado recientemente\" en YouTube",
                            fontSize = 12.sp,
                            color = theme.soft
                        )
                    }
                    Switch(
                        checked = hideRecents,
                        onCheckedChange = { youtubeViewModel.setHideRecents(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = GurruBackground,
                            checkedTrackColor = theme.accent
                        )
                    )
                }
            }
        }
        item {
            Text(
                text = "Respaldo de datos",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = theme.soft,
                modifier = Modifier.padding(top = 28.dp, bottom = 8.dp)
            )
            Text(
                text = "Exporta o importa tus favoritos, playlists, búsquedas recientes, historial, tema y preferencias de usuario en un archivo JSON.",
                fontSize = 13.5.sp,
                color = Color.White.copy(alpha = 0.8f)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(theme.accent.copy(alpha = 0.18f))
                        .clickable(enabled = !backupBusy) {
                            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.getDefault()).format(Date())
                            exportLauncher.launch("gurru-music-respaldo-$stamp.json")
                        }
                        .padding(vertical = 12.dp, horizontal = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Upload,
                        contentDescription = null,
                        tint = theme.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (backupBusy) "Procesando…" else "Exportar",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = theme.accent
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(GurruRowBackground)
                        .border(1.dp, theme.soft.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                        .clickable(enabled = !backupBusy) {
                            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        }
                        .padding(vertical = 12.dp, horizontal = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Importar",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
            if (!backupStatusMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = backupStatusMessage!!,
                    fontSize = 12.5.sp,
                    color = theme.soft
                )
            }
        }
        item {
            Text(
                text = "Feedback",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = theme.soft,
                modifier = Modifier.padding(top = 28.dp, bottom = 8.dp)
            )
            Text(
                text = "Cuéntanos si algo falló, qué canción o flujo mejorarías, o qué funciones nuevas te gustaría ver.",
                fontSize = 13.5.sp,
                color = Color.White.copy(alpha = 0.8f)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(theme.accent.copy(alpha = 0.18f))
                    .clickable(enabled = !feedbackSending) {
                        viewModel.clearFeedbackStatus()
                        showFeedbackDialog = true
                    }
                    .padding(vertical = 12.dp, horizontal = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (feedbackSending) {
                    CircularProgressIndicator(
                        color = theme.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Feedback,
                        contentDescription = null,
                        tint = theme.accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (feedbackSending) "Enviando feedback…" else "Enviar feedback",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = theme.accent
                )
            }
            if (!feedbackStatusMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = feedbackStatusMessage!!,
                    fontSize = 12.5.sp,
                    color = theme.soft
                )
            }
            if (feedbackEntries.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Comentarios guardados (${feedbackEntries.size})",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.soft,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                feedbackEntries.take(5).forEach { entry ->
                    val dateText = remember(entry.createdAtMs) {
                        SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(entry.createdAtMs))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(GurruRowBackground)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val headerBadge = if (entry.sent && !entry.ticketId.isNullOrBlank()) {
                                "#${entry.ticketId}"
                            } else if (entry.sent) {
                                "Enviado"
                            } else {
                                "En cola · envío automático"
                            }
                            Text(
                                text = "${entry.category.label} · ${"★".repeat(entry.rating)} · $dateText",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = theme.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = entry.message,
                                fontSize = 13.sp,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            val subInfo = buildString {
                                append(headerBadge)
                                if (!entry.screenshotPath.isNullOrBlank()) {
                                    append(" · Captura adjunta")
                                }
                            }
                            Text(
                                text = subInfo,
                                fontSize = 11.sp,
                                color = if (entry.sent) Color(0xFF00E676) else theme.soft.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (entry.sent) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Enviado",
                                tint = Color(0xFF00E676),
                                modifier = Modifier
                                    .padding(horizontal = 6.dp)
                                    .size(18.dp)
                            )
                        } else {
                            IconButton(
                                onClick = { viewModel.retrySendFeedback(entry) },
                                enabled = !feedbackSending,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Reintentar envío",
                                    tint = theme.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = { viewModel.deleteFeedback(entry.id) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Eliminar feedback",
                                tint = theme.soft.copy(alpha = 0.65f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
        item {
            Text(
                text = "Audio Hi-Res y FLAC",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = theme.soft,
                modifier = Modifier.padding(top = 28.dp, bottom = 8.dp)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(GurruRowBackground)
                    .border(1.dp, theme.soft.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.setHiResFloatPcm(!hiResFloatPcm) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Salida PCM Float (24/32-bit)",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        Text(
                            text = "Conserva el rango dinámico completo (24/32-bit) en FLAC, WAV y DACs USB.",
                            fontSize = 12.sp,
                            color = theme.soft.copy(alpha = 0.85f)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = hiResFloatPcm,
                        onCheckedChange = { viewModel.setHiResFloatPcm(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = GurruBackground,
                            checkedTrackColor = theme.accent
                        )
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Formatos locales sin pérdida: FLAC · WAV · ALAC · AIFF",
                    fontSize = 12.sp,
                    color = theme.soft
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "Salida detectada: $outputRoute",
                    fontSize = 12.sp,
                    color = theme.accent
                )
                if (hiResRestartNotice) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Reinicia la app para aplicar este ajuste en el motor de audio.",
                        fontSize = 12.sp,
                        color = Color(0xFFFFD54F)
                    )
                }
            }
        }
        if (appUpdateViewModel != null && updateState != null) {
            item {
                val installedVersion = BuildConfig.VERSION_NAME.removePrefix("v").removePrefix("V")
                val availableUpdate = updateState.availableUpdate
                Text(
                    text = "Actualizaciones",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = theme.soft,
                    modifier = Modifier.padding(top = 28.dp, bottom = 8.dp)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(GurruRowBackground)
                        .border(
                            width = 1.dp,
                            color = if (availableUpdate != null) {
                                theme.accent.copy(alpha = 0.4f)
                            } else {
                                theme.soft.copy(alpha = 0.2f)
                            },
                            shape = RoundedCornerShape(12.dp)
                        )
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Versión actual: v$installedVersion",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                            Text(
                                text = "Solo se descargan versiones oficiales aprobadas.",
                                fontSize = 12.sp,
                                color = theme.soft.copy(alpha = 0.8f)
                            )
                        }
                        if (availableUpdate != null) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Disponible: ${availableUpdate.tagName}",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = GurruBackground,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(theme.accent)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(theme.accent.copy(alpha = 0.18f))
                            .clickable(enabled = !updateState.isChecking) {
                                if (availableUpdate != null) {
                                    appUpdateViewModel.openAvailableUpdateDialog()
                                } else {
                                    appUpdateViewModel.checkManually()
                                }
                            }
                            .padding(vertical = 11.dp, horizontal = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (updateState.isChecking) {
                            CircularProgressIndicator(
                                color = theme.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.SystemUpdate,
                                contentDescription = null,
                                tint = theme.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                updateState.isChecking -> "Buscando actualizaciones…"
                                availableUpdate != null -> "Ver actualización ${availableUpdate.tagName}"
                                else -> "Buscar actualizaciones"
                            },
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = theme.accent
                        )
                    }
                    if (availableUpdate != null && !updateState.isChecking) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { appUpdateViewModel.checkManually() }
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "Volver a comprobar",
                                fontSize = 12.5.sp,
                                color = theme.soft
                            )
                        }
                    }
                    if (!updateState.statusMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = updateState.statusMessage,
                            fontSize = 12.5.sp,
                            color = theme.soft
                        )
                    }
                }
            }
        }
        item {
            Text(
                text = "Créditos",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = theme.soft,
                modifier = Modifier.padding(top = 28.dp, bottom = 10.dp)
            )
            Text(
                text = "Desarrollador: Jonathan Aguilar Lopez",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                text = "Gurru Music · Reproductor de música",
                fontSize = 14.sp,
                color = theme.soft,
                modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                text = "Powered by Muse",
                fontSize = 12.sp,
                color = theme.soft.copy(alpha = 0.6f),
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        item {
            // TODO (Fase 2): aquí irán el formato (MP3/M4A) y la calidad
            // de descarga (Baja/Media/Alta), cuando lleguen las descargas.
            Text(
                text = "Versión ${BuildConfig.VERSION_NAME}",
                fontSize = 12.sp,
                color = theme.soft.copy(alpha = 0.5f),
                modifier = Modifier.padding(top = 32.dp, bottom = 16.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeedbackDialog(
    hasCrashLog: Boolean,
    initialContactEmail: String = "",
    onDismiss: () -> Unit,
    onSubmit: (FeedbackCategory, Int, String, String, Boolean, Uri?) -> Unit
) {
    val theme = LocalGurruTheme.current
    var category by remember { mutableStateOf(FeedbackCategory.SUGGESTION) }
    var rating by remember { mutableIntStateOf(5) }
    var message by remember { mutableStateOf("") }
    var contactEmail by remember(initialContactEmail) { mutableStateOf(initialContactEmail) }
    var includeDiagnostics by remember { mutableStateOf(true) }
    var screenshotUri by remember { mutableStateOf<Uri?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            screenshotUri = uri
        }
    }

    val trimmedEmail = contactEmail.trim()
    val emailInvalid = trimmedEmail.isNotEmpty() && (!trimmedEmail.contains("@") || !trimmedEmail.contains("."))

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GurruDialogBackground,
        tonalElevation = 0.dp,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Text(
                text = "Retroalimentación",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Calificación",
                    color = theme.soft,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (star in 1..5) {
                        IconButton(
                            onClick = { rating = star },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (star <= rating) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = "$star estrellas",
                                tint = if (star <= rating) Color(0xFFFBBF24) else theme.soft.copy(alpha = 0.5f),
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Tipo",
                    color = theme.soft,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FeedbackCategory.entries.forEach { cat ->
                        val selected = cat == category
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) theme.accent.copy(alpha = 0.24f) else GurruDialogFieldBackground)
                                .border(
                                    1.dp,
                                    if (selected) theme.accent else theme.softBlue.copy(alpha = 0.3f),
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable { category = cat }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = cat.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) theme.accent else Color.White
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    minLines = 3,
                    maxLines = 5,
                    placeholder = {
                        Text(
                            text = "Describe el problema o tu sugerencia…",
                            color = theme.soft.copy(alpha = 0.6f),
                            fontSize = 13.5.sp
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = GurruDialogFieldBackground,
                        unfocusedContainerColor = GurruDialogFieldBackground,
                        focusedBorderColor = theme.accent,
                        unfocusedBorderColor = theme.soft.copy(alpha = 0.35f),
                        cursorColor = theme.accent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = contactEmail,
                    onValueChange = { contactEmail = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    isError = emailInvalid,
                    placeholder = {
                        Text(
                            text = "Tu correo (opcional, solo si deseas respuesta)",
                            color = theme.soft.copy(alpha = 0.6f),
                            fontSize = 12.5.sp
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = GurruDialogFieldBackground,
                        unfocusedContainerColor = GurruDialogFieldBackground,
                        focusedBorderColor = theme.accent,
                        unfocusedBorderColor = theme.soft.copy(alpha = 0.35f),
                        errorBorderColor = Color(0xFFFB4D6D),
                        cursorColor = theme.accent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (emailInvalid) {
                    Text(
                        text = "Ingresa un correo válido o déjalo vacío",
                        color = Color(0xFFFB4D6D),
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                if (screenshotUri == null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(GurruDialogFieldBackground)
                            .border(1.dp, theme.softBlue.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                            .clickable {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = null,
                            tint = theme.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Adjuntar captura de pantalla (opcional)",
                            color = theme.soft,
                            fontSize = 12.5.sp
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(GurruDialogFieldBackground)
                            .border(1.dp, theme.accent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = screenshotUri,
                            contentDescription = "Captura adjunta",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(6.dp))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Captura adjunta",
                            color = Color.White,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { screenshotUri = null },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Quitar captura",
                                tint = theme.soft,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { includeDiagnostics = !includeDiagnostics },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = includeDiagnostics,
                        onCheckedChange = { includeDiagnostics = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = theme.accent,
                            uncheckedColor = theme.soft,
                            checkmarkColor = GurruBackground
                        )
                    )
                    Text(
                        text = if (hasCrashLog) {
                            "Adjuntar diagnóstico técnico (versión, dispositivo, reproducción y último fallo)"
                        } else {
                            "Adjuntar diagnóstico técnico (versión, dispositivo y reproducción actual)"
                        },
                        color = theme.soft,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (message.trim().isNotEmpty() && !emailInvalid) {
                        onSubmit(
                            category,
                            rating,
                            message,
                            trimmedEmail,
                            includeDiagnostics,
                            screenshotUri
                        )
                    }
                },
                enabled = message.trim().isNotEmpty() && !emailInvalid,
                colors = ButtonDefaults.buttonColors(
                    containerColor = theme.accent,
                    contentColor = GurruBackground
                )
            ) {
                Text("Enviar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = theme.soft)
            }
        }
    )
}

@Composable
private fun ImportBackupConfirmDialog(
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
            "Fecha desconocida"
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
                text = "Importar respaldo",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Se reemplazarán tus preferencias, favoritos, playlists, búsquedas recientes e historial actuales por los del respaldo ($dateLabel):",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 13.5.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "• Favoritos: ${summary.favoritesCount}\n" +
                        "• Playlists: ${summary.playlistsCount}\n" +
                        "• Búsquedas recientes YT: ${summary.youtubeRecentsCount}\n" +
                        "• Historial Para ti: ${summary.youtubeHistoryCount}\n" +
                        "• Reproducciones locales: ${summary.localPlayCountsCount}\n" +
                        "• Comentarios de feedback: ${summary.feedbackCount}",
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
                Text(if (busy) "Importando…" else "Importar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text("Cancelar", color = theme.soft)
            }
        }
    )
}

@Composable
private fun StylePresetCard(
    styleItem: GurruStylePreset,
    previewTheme: GurruTheme,
    active: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = if (styleItem.designStyle == GurruDesignStyle.CYBER_GRID) {
        RoundedCornerShape(10.dp)
    } else {
        RoundedCornerShape(14.dp)
    }
    Column(
        modifier = modifier
            .clip(cardShape)
            .background(
                if (active) previewTheme.accent.copy(alpha = 0.16f)
                else Color.White.copy(alpha = 0.05f)
            )
            .border(
                width = if (active) 2.dp else 1.dp,
                color = if (active) previewTheme.accent else Color.White.copy(alpha = 0.14f),
                shape = cardShape
            )
            .clickable(onClick = onSelect)
            .padding(10.dp)
    ) {
        val previewShape = when (styleItem.designStyle) {
            GurruDesignStyle.CYBER_GRID -> RoundedCornerShape(6.dp)
            GurruDesignStyle.GLASS_AURORA -> RoundedCornerShape(12.dp)
            else -> RoundedCornerShape(10.dp)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(previewShape)
                .background(Brush.verticalGradient(listOf(styleItem.background, styleItem.backgroundBottom)))
                .border(
                    width = 1.dp,
                    brush = Brush.horizontalGradient(
                        listOf(
                            previewTheme.accent.copy(alpha = 0.65f),
                            previewTheme.accent2.copy(alpha = 0.65f)
                        )
                    ),
                    shape = previewShape
                )
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            when (styleItem.designStyle) {
                GurruDesignStyle.VINYL_STUDIO -> {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .align(Alignment.CenterStart)
                            .clip(CircleShape)
                            .background(Color(0xFF141110))
                            .border(2.dp, previewTheme.accent, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(previewTheme.soft)
                        )
                    }
                }
                GurruDesignStyle.CYBER_GRID -> {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .align(Alignment.CenterStart)
                            .clip(RoundedCornerShape(5.dp))
                            .background(styleItem.pillTop)
                            .border(
                                width = 1.8.dp,
                                brush = Brush.linearGradient(listOf(previewTheme.accent, previewTheme.accent2)),
                                shape = RoundedCornerShape(5.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(previewTheme.accent)
                        )
                    }
                }
                GurruDesignStyle.GLASS_AURORA -> {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .align(Alignment.CenterStart)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        previewTheme.accent.copy(alpha = 0.35f),
                                        previewTheme.accent2.copy(alpha = 0.35f)
                                    )
                                )
                            )
                            .border(1.2.dp, previewTheme.softBlue.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                    )
                }
                GurruDesignStyle.AMOLED_MINIMAL -> {
                    Column(
                        modifier = Modifier
                            .size(32.dp)
                            .align(Alignment.CenterStart)
                            .clip(RoundedCornerShape(7.dp))
                            .background(Color.Black)
                            .border(0.8.dp, previewTheme.softBlue.copy(alpha = 0.4f), RoundedCornerShape(7.dp)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(bottom = 5.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(previewTheme.accent)
                        )
                    }
                }
                GurruDesignStyle.NEON_PILL -> {
                    Column(
                        modifier = Modifier
                            .size(34.dp)
                            .align(Alignment.CenterStart)
                            .clip(RoundedCornerShape(9.dp))
                            .background(styleItem.pillTop)
                            .border(1.dp, previewTheme.softBlue.copy(alpha = 0.55f), RoundedCornerShape(9.dp)),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(previewTheme.accent)
                        )
                    }
                }
            }

            if (active) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .align(Alignment.TopEnd)
                        .background(previewTheme.accent, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Estilo activo",
                        tint = styleItem.background,
                        modifier = Modifier.size(13.dp)
                    )
                }
            } else {
                Text(
                    text = styleItem.designStyle.tag,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = previewTheme.accent,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clip(RoundedCornerShape(6.dp))
                        .background(previewTheme.accent.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = styleItem.label,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = if (active) previewTheme.accent else Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = styleItem.subtitle,
            fontSize = 11.sp,
            color = previewTheme.soft.copy(alpha = 0.82f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ColorPresetCard(
    colorItem: GurruColorPreset,
    active: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeTheme = LocalGurruTheme.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (active) colorItem.accent.copy(alpha = 0.18f)
                else Color.White.copy(alpha = 0.06f)
            )
            .border(
                width = if (active) 2.dp else 1.dp,
                color = if (active) colorItem.accent else Color.White.copy(alpha = 0.15f),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(26.dp)
                .background(colorItem.accent, CircleShape)
        ) {
            if (active) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Color activo",
                    tint = activeTheme.background,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = colorItem.label,
            fontSize = 13.5.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) colorItem.accent else Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
