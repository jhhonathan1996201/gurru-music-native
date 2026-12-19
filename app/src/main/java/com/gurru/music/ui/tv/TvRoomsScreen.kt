package com.gurru.music.ui.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.gurru.music.R
import com.gurru.music.data.RoomControlMode
import com.gurru.music.data.RoomReactionEvent
import com.gurru.music.data.RoomSnapshot
import com.gurru.music.ui.RoomViewModel
import com.gurru.music.ui.theme.LocalGurruTheme
import kotlin.math.roundToInt

@Composable
fun TvRoomsScreen(
    roomViewModel: RoomViewModel,
    onOpenPlayer: () -> Unit
) {
    val state by roomViewModel.state.collectAsState()
    val snapshot = state.snapshot

    if (snapshot == null) {
        TvRoomsLobby(roomViewModel = roomViewModel)
    } else {
        TvActiveRoomParty(
            roomViewModel = roomViewModel,
            snapshot = snapshot,
            selfMemberId = state.selfMemberId.orEmpty(),
            reactions = state.reactions,
            onOpenPlayer = onOpenPlayer
        )
    }
}

@Composable
private fun TvRoomsLobby(roomViewModel: RoomViewModel) {
    val theme = LocalGurruTheme.current
    val state by roomViewModel.state.collectAsState()
    var roomName by remember { mutableStateOf("Noche con Amigos") }
    var createPin by remember { mutableStateOf("") }
    var controlMode by remember { mutableStateOf(RoomControlMode.ADMIN_ONLY) }
    val currentYt = remember { roomViewModel.currentYoutubeTrackOrNull() }
    var includeCurrent by remember { mutableStateOf(currentYt != null) }

    var joinCode by remember { mutableStateOf("") }
    var joinPin by remember { mutableStateOf("") }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = theme.accent,
        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedLabelColor = theme.accent,
        unfocusedLabelColor = theme.soft
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Salas Gurru · Modo Fiesta en TV",
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.ExtraBold
        )
        if (!state.errorMessage.isNullOrBlank()) {
            Text(
                text = state.errorMessage.orEmpty(),
                color = Color(0xFFFB7185),
                fontSize = 14.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x407F1D1D))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // Card 1: Crear Sala Fiesta
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0x16FFFFFF))
                    .border(1.dp, theme.accent.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Crear Sala Fiesta en esta TV",
                    color = theme.accent,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = roomName,
                    onValueChange = { roomName = it.take(48) },
                    label = { Text("Nombre de la sala") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvFocusableSurface(
                        onClick = { controlMode = RoomControlMode.ADMIN_ONLY },
                        selected = controlMode == RoomControlMode.ADMIN_ONLY,
                        shape = RoundedCornerShape(12.dp),
                        focusAccent = theme.accent,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Solo Admin + Sugerencias",
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    TvFocusableSurface(
                        onClick = { controlMode = RoomControlMode.ALL },
                        selected = controlMode == RoomControlMode.ALL,
                        shape = RoundedCornerShape(12.dp),
                        focusAccent = theme.accent,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Todos controlan",
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = createPin,
                    onValueChange = { createPin = it.take(24) },
                    label = { Text("PIN o contraseña (opcional)") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                if (currentYt != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = includeCurrent,
                            onCheckedChange = { includeCurrent = it },
                            colors = CheckboxDefaults.colors(checkedColor = theme.accent)
                        )
                        Text(
                            text = "Empezar con \"${currentYt.title}\"",
                            color = Color.White,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                TvFocusableSurface(
                    onClick = {
                        roomViewModel.createRoom(
                            name = roomName,
                            nickname = "TV Gurru",
                            controlMode = controlMode,
                            pin = createPin.ifBlank { null },
                            includeCurrentTrack = includeCurrent
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    backgroundColor = theme.accent,
                    focusedBackgroundColor = theme.accent,
                    focusAccent = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (state.busyAction) "Creando sala..." else "Abrir Sala Fiesta",
                        color = Color(0xFF04163C),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        modifier = Modifier.padding(vertical = 14.dp)
                    )
                }
            }

            // Card 2: Unirse con código
            Column(
                modifier = Modifier
                    .weight(0.85f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0x16FFFFFF))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Unirse a una sala existente",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = joinCode,
                    onValueChange = { joinCode = it.uppercase().take(10) },
                    label = { Text("Código (ej. GM-4928)") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = joinPin,
                    onValueChange = { joinPin = it.take(24) },
                    label = { Text("PIN (si es privada)") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.weight(1f))
                TvFocusableSurface(
                    onClick = {
                        if (joinCode.trim().length >= 4) {
                            roomViewModel.joinRoom(
                                code = joinCode,
                                nickname = "TV Gurru",
                                pin = joinPin.ifBlank { null }
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    backgroundColor = Color(0x28FFFFFF),
                    focusAccent = theme.accent,
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Entrar a la sala",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp,
                        modifier = Modifier.padding(vertical = 14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TvActiveRoomParty(
    roomViewModel: RoomViewModel,
    snapshot: RoomSnapshot,
    selfMemberId: String,
    reactions: List<RoomReactionEvent>,
    onOpenPlayer: () -> Unit
) {
    val theme = LocalGurruTheme.current
    val positionMs by roomViewModel.positionMs.collectAsState()
    val durationMs by roomViewModel.durationMs.collectAsState()
    val isAdmin = snapshot.isAdmin(selfMemberId)
    val canControl = snapshot.canControl(selfMemberId)
    val cur = snapshot.playback.currentTrack
    val qrCodeText = remember(snapshot.code) { TvHelpers.formatRoomQrPayload(snapshot.code) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.logo),
                    contentDescription = "Gurru Music",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Salas Gurru · ${snapshot.name}",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0x3322C55E))
                        .border(1.dp, Color(0xFF22C55E), RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF22C55E))
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${snapshot.members.size} conectados",
                        color = Color(0xFF86EFAC),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                TvFocusableSurface(
                    onClick = {
                        if (isAdmin) {
                            val next = if (snapshot.controlMode == RoomControlMode.ADMIN_ONLY) {
                                RoomControlMode.ALL
                            } else {
                                RoomControlMode.ADMIN_ONLY
                            }
                            roomViewModel.setControlMode(next)
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    backgroundColor = Color(0x1CFFFFFF),
                    focusAccent = theme.accent,
                    enabled = isAdmin
                ) {
                    Text(
                        text = if (snapshot.controlMode == RoomControlMode.ADMIN_ONLY) {
                            "Solo Admin · Sugerencias"
                        } else {
                            "Todos controlan"
                        },
                        color = Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                TvFocusableSurface(
                    onClick = onOpenPlayer,
                    shape = RoundedCornerShape(16.dp),
                    backgroundColor = Color(0x1CFFFFFF),
                    focusAccent = theme.accent
                ) {
                    Text(
                        text = "Letras",
                        color = theme.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                TvFocusableSurface(
                    onClick = { roomViewModel.leaveRoom() },
                    shape = RoundedCornerShape(16.dp),
                    backgroundColor = Color(0x33FB7185),
                    focusAccent = Color(0xFFFB7185)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.ExitToApp,
                            contentDescription = "Salir",
                            tint = Color(0xFFFB7185),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Salir", color = Color(0xFFFB7185), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Main Split 2-column Party Layout
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            // Left Column: Now Playing + Floating Reactions + QR Code Card
            Column(
                modifier = Modifier
                    .weight(0.48f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(190.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xFF0A1D42)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!cur?.thumbnailUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = cur?.thumbnailUrl,
                                    contentDescription = cur?.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = theme.accent,
                                    modifier = Modifier.size(64.dp)
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = cur?.title ?: "Esperando canción...",
                                color = Color.White,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = cur?.artist ?: "Pide una canción desde tu celular",
                                color = theme.soft,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (cur != null && cur.addedBy.isNotBlank()) {
                                Text(
                                    text = "Pedida por ${cur.addedBy}",
                                    color = theme.accent,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(theme.accent.copy(alpha = 0.16f))
                                        .border(1.dp, theme.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }

                            if (canControl && cur != null) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    TvFocusableSurface(
                                        onClick = { roomViewModel.togglePlayPause() },
                                        shape = CircleShape,
                                        backgroundColor = theme.accent,
                                        focusedBackgroundColor = theme.accent,
                                        focusAccent = Color.White
                                    ) {
                                        Icon(
                                            imageVector = if (snapshot.playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = "Play/Pausa",
                                            tint = Color(0xFF04163C),
                                            modifier = Modifier
                                                .padding(10.dp)
                                                .size(24.dp)
                                        )
                                    }
                                    TvFocusableSurface(
                                        onClick = { roomViewModel.skipNext() },
                                        shape = CircleShape,
                                        backgroundColor = Color(0x1CFFFFFF),
                                        focusAccent = theme.accent
                                    ) {
                                        Icon(
                                            Icons.Default.SkipNext,
                                            contentDescription = "Siguiente",
                                            tint = Color.White,
                                            modifier = Modifier
                                                .padding(10.dp)
                                                .size(24.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Floating Reactions
                    reactions.forEachIndexed { idx, rx ->
                        val anim = remember(rx.id) { Animatable(0f) }
                        LaunchedEffect(rx.id) {
                            anim.animateTo(1f, tween(durationMillis = 2800, easing = LinearEasing))
                        }
                        val p = anim.value
                        Text(
                            text = rx.emoji,
                            fontSize = 30.sp,
                            modifier = Modifier
                                .offset { IntOffset(145 + ((idx * 26) % 60), (95f * (1f - p)).roundToInt()) }
                                .alpha((1f - p).coerceIn(0f, 1f))
                        )
                    }
                }

                // Progress Bar
                Column {
                    val maxDur = maxOf(durationMs, ((cur?.durationSec ?: 0.0) * 1000).toLong()).coerceAtLeast(1000L)
                    LinearProgressIndicator(
                        progress = { if (cur != null) (positionMs.toFloat() / maxDur.toFloat()).coerceIn(0f, 1f) else 0f },
                        color = theme.accent,
                        trackColor = Color.White.copy(alpha = 0.2f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(formatTvDuration(positionMs), color = theme.soft, fontSize = 12.sp)
                        Text(formatTvDuration(maxDur), color = theme.soft, fontSize = 12.sp)
                    }
                }

                // Prominent QR Code + Join Code Card
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0x1CFFFFFF))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    TvQrCodeBox(payload = qrCodeText, size = 112.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "CÓDIGO: $qrCodeText",
                            color = theme.accent,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Escanea o ingresa el código desde Gurru Music en tu celular para pedir canciones y chatear.",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            }

            // Right Column: Shared Queue + Suggestions (Top) & Live Chat (Bottom)
            Column(
                modifier = Modifier
                    .weight(0.52f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Queue & Suggestions panel
                Column(
                    modifier = Modifier
                        .weight(0.56f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0x16FFFFFF))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                        .padding(14.dp)
                ) {
                    Text(
                        text = if (snapshot.suggestions.isNotEmpty()) {
                            "Cola compartida (${snapshot.queue.size}) · ${snapshot.suggestions.size} sug."
                        } else {
                            "Cola compartida (${snapshot.queue.size})"
                        },
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        itemsIndexed(snapshot.suggestions, key = { idx, s -> "tv_sug_${idx}_${s.id}" }) { _, sug ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0x28FBBF24))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = sug.track.title,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Sugerida por ${sug.suggestedBy}",
                                        color = Color(0xFFFDE68A),
                                        fontSize = 11.5.sp
                                    )
                                }
                                if (isAdmin) {
                                    TvFocusableSurface(
                                        onClick = { roomViewModel.decideSuggestion(sug.id, true) },
                                        shape = CircleShape,
                                        backgroundColor = Color(0x4022C55E),
                                        focusAccent = Color(0xFF22C55E)
                                    ) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = "Aceptar",
                                            tint = Color(0xFF4ADE80),
                                            modifier = Modifier
                                                .padding(6.dp)
                                                .size(18.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    TvFocusableSurface(
                                        onClick = { roomViewModel.decideSuggestion(sug.id, false) },
                                        shape = CircleShape,
                                        backgroundColor = Color(0x40FB7185),
                                        focusAccent = Color(0xFFFB7185)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Rechazar",
                                            tint = Color(0xFFFB7185),
                                            modifier = Modifier
                                                .padding(6.dp)
                                                .size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        itemsIndexed(snapshot.queue, key = { idx, q -> "tv_pq_${idx}_${q.videoId}" }) { _, qTrack ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0x14FFFFFF))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF0A1D42)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (!qTrack.thumbnailUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = qTrack.thumbnailUrl,
                                            contentDescription = qTrack.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            Icons.Default.MusicNote,
                                            contentDescription = null,
                                            tint = theme.accent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = qTrack.title,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = qTrack.artist,
                                        color = theme.soft,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (qTrack.addedBy.isNotBlank()) {
                                    Text(
                                        text = "Por ${qTrack.addedBy}",
                                        color = theme.soft,
                                        fontSize = 11.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0x1CFFFFFF))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Live Chat panel
                Column(
                    modifier = Modifier
                        .weight(0.44f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0x16FFFFFF))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                        .padding(14.dp)
                ) {
                    Text(
                        text = "Chat en vivo",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val chatState = rememberLazyListState()
                    LaunchedEffect(snapshot.chat.size) {
                        if (snapshot.chat.isNotEmpty()) {
                            chatState.animateScrollToItem(snapshot.chat.size - 1)
                        }
                    }
                    LazyColumn(
                        state = chatState,
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        itemsIndexed(snapshot.chat, key = { idx, msg -> "tv_chat_${idx}_${msg.id}" }) { _, msg ->
                            if (msg.system) {
                                Text(
                                    text = msg.text,
                                    color = theme.soft.copy(alpha = 0.7f),
                                    fontSize = 11.5.sp
                                )
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "${msg.senderName}: ",
                                        color = theme.accent,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        text = msg.text,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
