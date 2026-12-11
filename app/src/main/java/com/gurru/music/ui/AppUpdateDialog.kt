package com.gurru.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gurru.music.BuildConfig
import com.gurru.music.ui.theme.GurruBackground
import com.gurru.music.ui.theme.GurruDialogBackground
import com.gurru.music.ui.theme.GurruDialogFieldBackground
import com.gurru.music.ui.theme.LocalGurruTheme
import java.util.Locale

@Composable
fun AppUpdateDialog(
    state: AppUpdateUiState,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onRequestInstallPermission: () -> Unit,
    onInstallNow: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onDismiss: () -> Unit
) {
    val info = state.availableUpdate ?: return
    val theme = LocalGurruTheme.current
    val currentVersionDisplay = BuildConfig.VERSION_NAME.removePrefix("v").removePrefix("V")
    val sizeMbLabel = if (info.apkSizeBytes > 0L) {
        String.format(Locale.US, "%.1f MB", info.apkSizeBytes / (1024.0 * 1024.0))
    } else {
        null
    }

    AlertDialog(
        onDismissRequest = {
            if (!state.isDownloading) {
                onDismiss()
            }
        },
        containerColor = GurruDialogBackground,
        tonalElevation = 0.dp,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = theme.accent,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Nueva versión disponible",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    val subtitle = buildString {
                        append("v$currentVersionDisplay → ${info.tagName}")
                        if (sizeMbLabel != null) {
                            append(" · $sizeMbLabel")
                        }
                    }
                    Text(
                        text = subtitle,
                        color = theme.accent,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp
                    )
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Novedades:",
                    color = theme.soft,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(GurruDialogFieldBackground)
                        .border(1.dp, theme.soft.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    Text(
                        text = info.releaseNotes,
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }

                if (state.isDownloading) {
                    Spacer(modifier = Modifier.height(14.dp))
                    val progress = state.downloadProgress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = theme.accent,
                            trackColor = Color.White.copy(alpha = 0.15f)
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = theme.accent,
                            trackColor = Color.White.copy(alpha = 0.15f)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    val downloadedMb = String.format(
                        Locale.US,
                        "%.1f MB",
                        state.downloadedBytes / (1024.0 * 1024.0)
                    )
                    val progressLabel = if (progress != null && state.totalBytes > 0L) {
                        val totalMb = String.format(
                            Locale.US,
                            "%.1f MB",
                            state.totalBytes / (1024.0 * 1024.0)
                        )
                        "Descargando ${(progress * 100).toInt()}% · $downloadedMb / $totalMb"
                    } else {
                        "Descargando actualización… ($downloadedMb)"
                    }
                    Text(
                        text = progressLabel,
                        color = theme.soft,
                        fontSize = 12.sp
                    )
                }

                if (state.needsInstallPermission) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(theme.accent.copy(alpha = 0.12f))
                            .border(1.dp, theme.accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "Permiso necesario para instalar",
                            color = theme.accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Activa \"Permitir desde esta fuente\" en los ajustes de Android y vuelve a la app para continuar la instalación.",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }

                if (!state.dialogError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = state.dialogError,
                        color = Color(0xFFFF8A80),
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onOpenInBrowser) {
                            Text(
                                text = "Abrir en navegador",
                                color = theme.accent,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                state.isDownloading -> {
                    Button(
                        onClick = onCancelDownload,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White.copy(alpha = 0.14f),
                            contentColor = Color.White
                        )
                    ) {
                        Text("Cancelar descarga", fontWeight = FontWeight.Bold)
                    }
                }
                state.needsInstallPermission -> {
                    Button(
                        onClick = onRequestInstallPermission,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = theme.accent,
                            contentColor = GurruBackground
                        )
                    ) {
                        Text("Dar permiso e instalar", fontWeight = FontWeight.Bold)
                    }
                }
                state.downloadedApkFile != null && state.downloadedApkFile.exists() -> {
                    Button(
                        onClick = onInstallNow,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = theme.accent,
                            contentColor = GurruBackground
                        )
                    ) {
                        Text("Instalar ahora", fontWeight = FontWeight.Bold)
                    }
                }
                else -> {
                    Button(
                        onClick = onStartDownload,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = theme.accent,
                            contentColor = GurruBackground
                        )
                    ) {
                        Text("Actualizar ahora", fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        dismissButton = {
            if (!state.isDownloading) {
                TextButton(onClick = onDismiss) {
                    Text("Más tarde", color = theme.soft)
                }
            }
        }
    )
}
