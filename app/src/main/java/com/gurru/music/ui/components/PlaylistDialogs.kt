package com.gurru.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gurru.music.data.LocalPlaylist
import com.gurru.music.data.Track
import com.gurru.music.data.YoutubePlaylist
import com.gurru.music.data.YoutubeSearchResult
import com.gurru.music.ui.PlaylistImportState
import com.gurru.music.ui.theme.GurruBackground
import com.gurru.music.ui.theme.GurruDialogBackground
import com.gurru.music.ui.theme.GurruDialogFieldBackground
import com.gurru.music.ui.theme.LocalGurruTheme

@Composable
fun CreatePlaylistDialog(
    title: String = "Nueva playlist",
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    val theme = LocalGurruTheme.current
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GurruDialogBackground,
        tonalElevation = 0.dp,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Text(
                text = title,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = "Nombre de la playlist",
                        color = theme.soft.copy(alpha = 0.6f)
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
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        onCreate(trimmed)
                        onDismiss()
                    }
                },
                enabled = name.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = theme.accent,
                    contentColor = GurruBackground
                )
            ) {
                Text("Crear", fontWeight = FontWeight.Bold)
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
fun AddToLocalPlaylistDialog(
    track: Track,
    playlists: List<LocalPlaylist>,
    onAddTrack: (String) -> Unit,
    onCreatePlaylist: (String) -> LocalPlaylist?,
    onDismiss: () -> Unit
) {
    val theme = LocalGurruTheme.current
    var showCreate by remember { mutableStateOf(false) }

    if (showCreate) {
        CreatePlaylistDialog(
            title = "Nueva playlist local",
            onDismiss = { showCreate = false },
            onCreate = { name ->
                val created = onCreatePlaylist(name)
                if (created != null) {
                    onAddTrack(created.id)
                    onDismiss()
                }
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GurruDialogBackground,
        tonalElevation = 0.dp,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Column {
                Text(
                    text = "Agregar a playlist",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = track.title,
                    color = theme.soft,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(theme.accent.copy(alpha = 0.16f))
                        .clickable { showCreate = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        tint = theme.accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Crear nueva playlist",
                        color = theme.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (playlists.isEmpty()) {
                    Text(
                        text = "Aún no has creado playlists locales.",
                        color = theme.soft.copy(alpha = 0.75f),
                        fontSize = 13.5.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(playlists, key = { it.id }) { pl ->
                            val alreadyIn = pl.trackIds.contains(track.id)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(GurruDialogFieldBackground.copy(alpha = 0.7f))
                                    .clickable {
                                        onAddTrack(pl.id)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (alreadyIn) Icons.Default.Check else Icons.Default.QueueMusic,
                                    contentDescription = null,
                                    tint = if (alreadyIn) Color(0xFF00E676) else theme.soft,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pl.name,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${pl.trackIds.size} canciones",
                                        color = theme.soft,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar", color = theme.soft)
            }
        }
    )
}

@Composable
fun AddToYoutubePlaylistDialog(
    item: YoutubeSearchResult,
    playlists: List<YoutubePlaylist>,
    onAddTrack: (String) -> Unit,
    onCreatePlaylist: (String) -> YoutubePlaylist?,
    onDismiss: () -> Unit
) {
    val theme = LocalGurruTheme.current
    var showCreate by remember { mutableStateOf(false) }

    if (showCreate) {
        CreatePlaylistDialog(
            title = "Nueva playlist de YouTube",
            onDismiss = { showCreate = false },
            onCreate = { name ->
                val created = onCreatePlaylist(name)
                if (created != null) {
                    onAddTrack(created.id)
                    onDismiss()
                }
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GurruDialogBackground,
        tonalElevation = 0.dp,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Column {
                Text(
                    text = "Agregar a playlist",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = item.title,
                    color = theme.soft,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(theme.accent.copy(alpha = 0.16f))
                        .clickable { showCreate = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        tint = theme.accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Crear nueva playlist",
                        color = theme.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (playlists.isEmpty()) {
                    Text(
                        text = "Aún no has creado playlists de YouTube.",
                        color = theme.soft.copy(alpha = 0.75f),
                        fontSize = 13.5.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(playlists, key = { it.id }) { pl ->
                            val alreadyIn = pl.tracks.any { it.videoId == item.videoId }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(GurruDialogFieldBackground.copy(alpha = 0.7f))
                                    .clickable {
                                        onAddTrack(pl.id)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (alreadyIn) Icons.Default.Check else Icons.Default.QueueMusic,
                                    contentDescription = null,
                                    tint = if (alreadyIn) Color(0xFF00E676) else theme.soft,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pl.name,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${pl.tracks.size} canciones",
                                        color = theme.soft,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar", color = theme.soft)
            }
        }
    )
}

@Composable
fun ImportYoutubePlaylistDialog(
    initialUrl: String = "",
    importState: PlaylistImportState,
    onImport: (url: String, customName: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val theme = LocalGurruTheme.current
    val clipboard = LocalClipboardManager.current
    var urlInput by remember(initialUrl) { mutableStateOf(initialUrl) }
    var customName by remember { mutableStateOf("") }
    val importing = importState is PlaylistImportState.Importing

    LaunchedEffect(initialUrl) {
        if (initialUrl.isNotBlank()) {
            urlInput = initialUrl
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedContainerColor = GurruDialogFieldBackground,
        unfocusedContainerColor = GurruDialogFieldBackground,
        focusedBorderColor = theme.accent,
        unfocusedBorderColor = theme.soft.copy(alpha = 0.35f),
        cursorColor = theme.accent
    )

    AlertDialog(
        onDismissRequest = { if (!importing) onDismiss() },
        containerColor = GurruDialogBackground,
        tonalElevation = 0.dp,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Text(
                text = "Importar playlist de YouTube",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Pega el enlace de cualquier playlist de YouTube o YouTube Music (debe estar como Pública o No listada).",
                    color = theme.soft.copy(alpha = 0.9f),
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    enabled = !importing,
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "https://youtube.com/playlist?list=...",
                            color = theme.soft.copy(alpha = 0.55f),
                            fontSize = 13.sp
                        )
                    },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(theme.accent.copy(alpha = 0.16f))
                            .clickable(enabled = !importing) {
                                clipboard.getText()?.text?.let { pasted ->
                                    if (pasted.isNotBlank()) urlInput = pasted.trim()
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentPaste,
                            contentDescription = "Pegar enlace",
                            tint = theme.accent,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Pegar enlace",
                            color = theme.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    enabled = !importing,
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Nombre personalizado (opcional)",
                            color = theme.soft.copy(alpha = 0.55f),
                            fontSize = 13.sp
                        )
                    },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                if (importing) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = theme.accent,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Cargando canciones de la playlist…",
                            color = theme.soft,
                            fontSize = 12.5.sp
                        )
                    }
                }

                if (importState is PlaylistImportState.Error) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = importState.message,
                        color = Color(0xFFFF6B81),
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onImport(urlInput.trim(), customName.trim().ifBlank { null }) },
                enabled = !importing && urlInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = theme.accent,
                    contentColor = GurruBackground
                )
            ) {
                Text(
                    text = if (importing) "Importando…" else "Importar",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !importing) {
                Text("Cancelar", color = theme.soft)
            }
        }
    )
}
