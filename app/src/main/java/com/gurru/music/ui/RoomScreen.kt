package com.gurru.music.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.gurru.music.data.RoomChatMessage
import com.gurru.music.data.RoomConnectionState
import com.gurru.music.data.RoomControlMode
import com.gurru.music.data.RoomMember
import com.gurru.music.data.RoomReactionEvent
import com.gurru.music.data.RoomSnapshot
import com.gurru.music.data.RoomSyncMath
import com.gurru.music.ui.theme.GurruBackground
import com.gurru.music.ui.theme.GurruDialogBackground
import com.gurru.music.ui.theme.GurruRowBackground
import com.gurru.music.ui.theme.LocalGurruTheme
import kotlin.math.roundToInt

@Composable
fun RoomScreen(
    viewModel: RoomViewModel,
    authViewModel: AuthViewModel,
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalGurruTheme.current
    val state by viewModel.state.collectAsState()
    val nickname by viewModel.nickname.collectAsState()
    val currentUser by authViewModel.currentUser.collectAsState()

    LaunchedEffect(currentUser) {
        val fallback = currentUser?.displayName?.trim()?.takeIf { it.isNotBlank() }
            ?: currentUser?.email?.substringBefore('@')?.trim().orEmpty()
        if (fallback.isNotBlank()) {
            viewModel.ensureDefaultNickname(fallback)
        }
    }

    val snapshot = state.snapshot
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .background(GurruBackground)
    ) {
        if (snapshot == null) {
            RoomLobbyView(
                viewModel = viewModel,
                nickname = nickname,
                state = state,
                onBack = onBack
            )
        } else {
            ActiveRoomView(
                viewModel = viewModel,
                snapshot = snapshot,
                selfMemberId = state.selfMemberId.orEmpty(),
                reactions = state.reactions,
                manualOffsetMs = state.manualOffsetMs,
                lastDriftMs = state.lastDriftMs,
                connectionState = state.connectionState,
                errorMessage = state.errorMessage,
                infoMessage = state.infoMessage,
                onBack = onBack,
                onOpenPlayer = onOpenPlayer,
                accentColor = theme.accent,
                softColor = theme.soft
            )
        }
    }
}

@Composable
private fun RoomLobbyView(
    viewModel: RoomViewModel,
    nickname: String,
    state: com.gurru.music.data.RoomUiState,
    onBack: () -> Unit
) {
    val theme = LocalGurruTheme.current
    var nickInput by remember(nickname) { mutableStateOf(nickname) }
    var lobbyTab by remember { mutableIntStateOf(0) } // 0 = Unirse, 1 = Crear

    // Unirse
    var codeInput by remember { mutableStateOf("") }
    var joinPinInput by remember { mutableStateOf("") }
    var showJoinPin by remember { mutableStateOf(false) }

    // Crear
    var roomNameInput by remember { mutableStateOf("") }
    var controlMode by remember { mutableStateOf(RoomControlMode.ALL) }
    var createPinInput by remember { mutableStateOf("") }
    var showCreatePin by remember { mutableStateOf(false) }
    val currentYtTrack = remember { viewModel.currentYoutubeTrackOrNull() }
    var includeCurrentTrack by remember { mutableStateOf(currentYtTrack != null) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = theme.accent,
        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedLabelColor = theme.accent,
        unfocusedLabelColor = theme.soft,
        cursorColor = theme.accent
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.Default.ArrowBack, contentDescription = "Volver", tint = Color.White)
        }
        Icon(
            imageVector = Icons.Default.Groups,
            contentDescription = null,
            tint = theme.accent,
            modifier = Modifier.size(26.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(
                text = "Salas Gurru",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = "Escucha música en vivo con tus amigos",
                color = theme.soft,
                fontSize = 12.sp
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!state.errorMessage.isNullOrBlank()) {
            BannerCard(text = state.errorMessage, isError = true) {
                viewModel.clearMessages()
            }
        }
        if (!state.infoMessage.isNullOrBlank()) {
            BannerCard(text = state.infoMessage, isError = false) {
                viewModel.clearMessages()
            }
        }

        OutlinedTextField(
            value = nickInput,
            onValueChange = {
                nickInput = it.take(28)
                viewModel.setNickname(nickInput)
            },
            label = { Text("Tu apodo en la sala") },
            singleLine = true,
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val joinSel = lobbyTab == 0
            Button(
                onClick = { lobbyTab = 0 },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (joinSel) theme.accent else GurruRowBackground,
                    contentColor = if (joinSel) GurruBackground else Color.White
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text("Unirse con código", fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = { lobbyTab = 1 },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (!joinSel) theme.accent else GurruRowBackground,
                    contentColor = if (!joinSel) GurruBackground else Color.White
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text("Crear sala", fontWeight = FontWeight.Bold)
            }
        }

        if (lobbyTab == 0) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(GurruRowBackground)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it.uppercase().take(10) },
                        label = { Text("Código de sala (ej. ABC123)") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { viewModel.inspectRoom(codeInput) }) {
                        Text("Verificar", color = theme.accent)
                    }
                }

                val preview = state.preview
                if (preview != null && preview.exists) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (preview.hasPin) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = null,
                            tint = if (preview.hasPin) Color(0xFFFBBF24) else Color(0xFF22C55E),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preview.name,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "${preview.memberCount} conectados · ${
                                    if (preview.controlMode == RoomControlMode.ADMIN_ONLY) "Solo Admin" else "Todos controlan"
                                }",
                                color = theme.soft,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = joinPinInput,
                    onValueChange = { joinPinInput = it.take(24) },
                    label = {
                        Text(
                            if (preview?.hasPin == true) "PIN o contraseña (obligatorio)"
                            else "PIN / contraseña (si la sala es privada)"
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showJoinPin) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showJoinPin = !showJoinPin }) {
                            Icon(
                                if (showJoinPin) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Mostrar PIN",
                                tint = theme.soft
                            )
                        }
                    },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                val connecting = state.connectionState == RoomConnectionState.CONNECTING
                Button(
                    onClick = {
                        viewModel.joinRoom(
                            code = codeInput,
                            nickname = nickInput.ifBlank { "Invitado" },
                            pin = joinPinInput.ifBlank { null }
                        )
                    },
                    enabled = !connecting && codeInput.trim().length >= 4,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = theme.accent,
                        contentColor = GurruBackground
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    if (connecting) {
                        CircularProgressIndicator(
                            color = GurruBackground,
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("Entrar a la sala", fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(GurruRowBackground)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = roomNameInput,
                    onValueChange = { roomNameInput = it.take(48) },
                    label = { Text("Nombre de la sala (ej. Noche de música)") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Quién controla la música:",
                    color = theme.soft,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val allSel = controlMode == RoomControlMode.ALL
                    OutlinedButton(
                        onClick = { controlMode = RoomControlMode.ALL },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (allSel) theme.accent.copy(alpha = 0.22f) else Color.Transparent
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Todos controlan",
                            color = if (allSel) theme.accent else Color.White,
                            fontSize = 12.5.sp
                        )
                    }
                    OutlinedButton(
                        onClick = { controlMode = RoomControlMode.ADMIN_ONLY },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (!allSel) theme.accent.copy(alpha = 0.22f) else Color.Transparent
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Solo Admin + Sugerencias",
                            color = if (!allSel) theme.accent else Color.White,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                OutlinedTextField(
                    value = createPinInput,
                    onValueChange = { createPinInput = it.take(24) },
                    label = { Text("PIN o contraseña (opcional)") },
                    singleLine = true,
                    visualTransformation = if (showCreatePin) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showCreatePin = !showCreatePin }) {
                            Icon(
                                if (showCreatePin) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Mostrar PIN",
                                tint = theme.soft
                            )
                        }
                    },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                if (currentYtTrack != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { includeCurrentTrack = !includeCurrentTrack },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = includeCurrentTrack,
                            onCheckedChange = { includeCurrentTrack = it },
                            colors = CheckboxDefaults.colors(checkedColor = theme.accent)
                        )
                        Text(
                            text = "Empezar con \"${currentYtTrack.title}\"",
                            color = Color.White,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val busy = state.busyAction || state.connectionState == RoomConnectionState.CONNECTING
                Button(
                    onClick = {
                        viewModel.createRoom(
                            name = roomNameInput,
                            nickname = nickInput.ifBlank { "Anfitrión" },
                            controlMode = controlMode,
                            pin = createPinInput.ifBlank { null },
                            includeCurrentTrack = includeCurrentTrack
                        )
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = theme.accent,
                        contentColor = GurruBackground
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            color = GurruBackground,
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("Crear y abrir sala", fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ActiveRoomView(
    viewModel: RoomViewModel,
    snapshot: RoomSnapshot,
    selfMemberId: String,
    reactions: List<RoomReactionEvent>,
    manualOffsetMs: Long,
    lastDriftMs: Long,
    connectionState: RoomConnectionState,
    errorMessage: String?,
    infoMessage: String?,
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
    accentColor: Color,
    softColor: Color
) {
    val context = LocalContext.current
    val positionMs by viewModel.positionMs.collectAsState()
    val durationMs by viewModel.durationMs.collectAsState()

    val isAdmin = snapshot.isAdmin(selfMemberId)
    val canControl = snapshot.canControl(selfMemberId)
    val isMuted = snapshot.isSelfMuted(selfMemberId)

    var activeTab by remember { mutableIntStateOf(0) } // 0=Chat, 1=Cola, 2=Participantes
    var showSyncTune by remember { mutableStateOf(false) }
    var showLeaveDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }

    // Header
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.Default.ArrowBack, contentDescription = "Minimizar sala", tint = Color.White)
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = snapshot.name,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (snapshot.hasPin) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        Icons.Default.Lock,
                        contentDescription = "Sala con PIN",
                        tint = Color(0xFFFBBF24),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Código: ${snapshot.code}",
                    color = accentColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable {
                        copyText(context, snapshot.code)
                    }
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    Icons.Default.ContentCopy,
                    contentDescription = "Copiar código",
                    tint = accentColor,
                    modifier = Modifier
                        .size(13.dp)
                        .clickable { copyText(context, snapshot.code) }
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (connectionState == RoomConnectionState.CONNECTED) Color(0xFF22C55E)
                            else Color(0xFFF59E0B)
                        )
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "${snapshot.members.size} en línea",
                    color = softColor,
                    fontSize = 12.sp
                )
            }
        }
        IconButton(onClick = { shareRoomInvite(context, snapshot) }) {
            Icon(Icons.Default.Share, contentDescription = "Compartir sala", tint = accentColor)
        }
        IconButton(onClick = { showLeaveDialog = true }) {
            Icon(Icons.Default.ExitToApp, contentDescription = "Salir", tint = Color(0xFFFB7185))
        }
    }

    if (!errorMessage.isNullOrBlank()) {
        Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
            BannerCard(text = errorMessage, isError = true) { viewModel.clearMessages() }
        }
    }
    if (!infoMessage.isNullOrBlank()) {
        Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
            BannerCard(text = infoMessage, isError = false) { viewModel.clearMessages() }
        }
    }

    // Reproductor sincronizado superior + reacciones flotantes
    val cur = snapshot.playback.currentTrack
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(GurruRowBackground)
            .border(1.dp, accentColor.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
            .padding(12.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (cur?.thumbnailUrl != null) {
                        AsyncImage(
                            model = cur.thumbnailUrl,
                            contentDescription = cur.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = cur?.title ?: "Sin canción sonando",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (cur != null) "${cur.artist} · Pedida por ${cur.addedBy}" else "Agrega o sugiere una canción en Cola",
                        color = softColor,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { showSyncTune = !showSyncTune }) {
                    Icon(Icons.Default.Tune, contentDescription = "Ajustar sincronización", tint = softColor)
                }
            }

            if (cur != null) {
                val maxDur = maxOf(durationMs, (cur.durationSec * 1000).toLong()).coerceAtLeast(1000L)
                var sliderPos by remember(cur.videoId, positionMs) {
                    mutableFloatStateOf(positionMs.coerceIn(0L, maxDur).toFloat())
                }
                var dragging by remember { mutableStateOf(false) }

                Slider(
                    value = if (dragging) sliderPos.coerceIn(0f, maxDur.toFloat()) else positionMs.coerceIn(0L, maxDur).toFloat(),
                    onValueChange = {
                        if (canControl) {
                            dragging = true
                            sliderPos = it
                        }
                    },
                    onValueChangeFinished = {
                        if (canControl) {
                            dragging = false
                            viewModel.seekTo(sliderPos.toLong())
                        }
                    },
                    valueRange = 0f..maxDur.toFloat(),
                    enabled = canControl,
                    colors = SliderDefaults.colors(
                        thumbColor = accentColor,
                        activeTrackColor = accentColor,
                        inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${formatMs(positionMs)} / ${formatMs(maxDur)}",
                        color = softColor,
                        fontSize = 11.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onOpenPlayer) {
                            Text("Letras", color = accentColor, fontSize = 12.sp)
                        }
                        IconButton(
                            onClick = { viewModel.togglePlayPause() },
                            enabled = canControl
                        ) {
                            Icon(
                                imageVector = if (snapshot.playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pausa",
                                tint = if (canControl) accentColor else softColor.copy(alpha = 0.45f)
                            )
                        }
                        IconButton(
                            onClick = { viewModel.skipNext() },
                            enabled = canControl
                        ) {
                            Icon(
                                Icons.Default.SkipNext,
                                contentDescription = "Siguiente",
                                tint = if (canControl) Color.White else softColor.copy(alpha = 0.45f)
                            )
                        }
                    }
                }
            }

            if (showSyncTune) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Desfase manual: ${manualOffsetMs}ms (drift ${lastDriftMs}ms)",
                        color = softColor,
                        fontSize = 11.sp
                    )
                    Row {
                        TextButton(onClick = { viewModel.adjustManualOffset(-50L) }) {
                            Text("-50ms", color = accentColor, fontSize = 11.5.sp)
                        }
                        TextButton(onClick = { viewModel.adjustManualOffset(0L) }) {
                            Text("0ms", color = Color.White, fontSize = 11.5.sp)
                        }
                        TextButton(onClick = { viewModel.adjustManualOffset(50L) }) {
                            Text("+50ms", color = accentColor, fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }

        // Emojis flotantes al recibir reacciones
        FloatingReactionsOverlay(reactions = reactions, modifier = Modifier.matchParentSize())
    }

    // Barra rápida de reacciones
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (emoji in RoomSyncMath.ALLOWED_REACTIONS) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(GurruRowBackground)
                    .clickable { viewModel.sendReaction(emoji) }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(text = emoji, fontSize = 17.sp)
            }
        }
    }

    // Sub-pestañas: Chat | Cola | Miembros
    val pendingCount = snapshot.suggestions.size
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val tabs = listOf(
            "Chat (${snapshot.chat.size})",
            if (pendingCount > 0) "Cola · $pendingCount sug." else "Cola (${snapshot.queue.size})",
            "Miembros (${snapshot.members.size})"
        )
        tabs.forEachIndexed { idx, label ->
            val sel = activeTab == idx
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (sel) accentColor else GurruRowBackground)
                    .clickable { activeTab = idx }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (sel) GurruBackground else Color.White,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        when (activeTab) {
            0 -> RoomChatTab(
                messages = snapshot.chat,
                selfMemberId = selfMemberId,
                isMuted = isMuted,
                accentColor = accentColor,
                softColor = softColor,
                onSend = { viewModel.sendChat(it) }
            )
            1 -> RoomQueueTab(
                viewModel = viewModel,
                snapshot = snapshot,
                canControl = canControl,
                isAdmin = isAdmin,
                accentColor = accentColor,
                softColor = softColor
            )
            else -> RoomMembersTab(
                snapshot = snapshot,
                selfMemberId = selfMemberId,
                isAdmin = isAdmin,
                accentColor = accentColor,
                softColor = softColor,
                onSetMode = { viewModel.setControlMode(it) },
                onOpenPinDialog = { showPinDialog = true },
                onTransferAdmin = { viewModel.transferAdmin(it) },
                onMute = { id, m -> viewModel.muteMember(id, m) },
                onKick = { viewModel.kickMember(it) }
            )
        }
    }

    if (showLeaveDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveDialog = false },
            containerColor = GurruDialogBackground,
            title = { Text("¿Salir de la sala?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (isAdmin && snapshot.members.size > 1) {
                        "Si sales tú, el rol de Admin pasará al siguiente amigo automáticamente; o puedes cerrar la sala para todos."
                    } else {
                        "Dejarás de escuchar sincronizado con el grupo."
                    },
                    color = softColor
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLeaveDialog = false
                    viewModel.leaveRoom()
                }) {
                    Text("Salir", color = accentColor, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row {
                    if (isAdmin) {
                        TextButton(onClick = {
                            showLeaveDialog = false
                            viewModel.closeRoomForAll()
                        }) {
                            Text("Cerrar para todos", color = Color(0xFFFB7185))
                        }
                    }
                    TextButton(onClick = { showLeaveDialog = false }) {
                        Text("Cancelar", color = Color.White)
                    }
                }
            }
        )
    }

    if (showPinDialog) {
        var newPin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            containerColor = GurruDialogBackground,
            title = { Text("PIN / Contraseña de la sala", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { newPin = it.take(24) },
                    label = { Text("Nuevo PIN (vacío para quitarlo)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setPin(newPin.ifBlank { null })
                    showPinDialog = false
                }) {
                    Text("Guardar", color = accentColor, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) {
                    Text("Cancelar", color = Color.White)
                }
            }
        )
    }
}

@Composable
private fun FloatingReactionsOverlay(
    reactions: List<RoomReactionEvent>,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        reactions.forEachIndexed { idx, rx ->
            val progress = remember(rx.id) { Animatable(0f) }
            LaunchedEffect(rx.id) {
                progress.animateTo(1f, tween(durationMillis = 2800, easing = LinearEasing))
            }
            val p = progress.value
            val xOffset = 28 + ((idx * 47) % 210)
            val yOffset = (90f * (1f - p)).roundToInt()
            Text(
                text = rx.emoji,
                fontSize = 26.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset { IntOffset(xOffset, yOffset - 45) }
                    .alpha((1f - p).coerceIn(0f, 1f))
            )
        }
    }
}

@Composable
private fun RoomChatTab(
    messages: List<RoomChatMessage>,
    selfMemberId: String,
    isMuted: Boolean,
    accentColor: Color,
    softColor: Color,
    onSend: (String) -> Unit
) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(messages, key = { idx, msg -> "chat_${idx}_${msg.id}" }) { _, msg ->
                if (msg.system) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = msg.text,
                            color = softColor,
                            fontSize = 11.5.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                } else {
                    val isMine = msg.senderId == selfMemberId
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
                    ) {
                        if (!isMine) {
                            Text(
                                text = msg.senderName,
                                color = accentColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isMine) accentColor.copy(alpha = 0.25f)
                                    else GurruRowBackground
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(text = msg.text, color = Color.White, fontSize = 13.5.sp)
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(300) },
                enabled = !isMuted,
                placeholder = {
                    Text(
                        if (isMuted) "Silenciado en el chat" else "Escribe un mensaje a la sala...",
                        color = softColor.copy(alpha = 0.7f),
                        fontSize = 13.sp
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (draft.isNotBlank() && !isMuted) {
                        onSend(draft)
                        draft = ""
                    }
                }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            IconButton(
                onClick = {
                    if (draft.isNotBlank() && !isMuted) {
                        onSend(draft)
                        draft = ""
                    }
                },
                enabled = !isMuted && draft.isNotBlank()
            ) {
                Icon(Icons.Default.Send, contentDescription = "Enviar", tint = accentColor)
            }
        }
    }
}

@Composable
private fun RoomQueueTab(
    viewModel: RoomViewModel,
    snapshot: RoomSnapshot,
    canControl: Boolean,
    isAdmin: Boolean,
    accentColor: Color,
    softColor: Color
) {
    val searchQuery by viewModel.searchQuery.collectAsState()
    val searchResults by viewModel.searchResults.collectAsState()
    val searching by viewModel.searching.collectAsState()

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { viewModel.setSearchQuery(it) },
                placeholder = {
                    Text(
                        if (canControl) "Buscar en YouTube para agregar..." else "Buscar en YouTube para sugerir...",
                        color = softColor.copy(alpha = 0.7f),
                        fontSize = 13.sp
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { viewModel.searchYoutubeSongs() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            IconButton(onClick = { viewModel.searchYoutubeSongs() }) {
                if (searching) {
                    CircularProgressIndicator(
                        color = accentColor,
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(Icons.Default.Search, contentDescription = "Buscar", tint = accentColor)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (searchResults.isNotEmpty()) {
                item {
                    Text(
                        text = "Resultados de búsqueda",
                        color = accentColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
                itemsIndexed(searchResults.take(8), key = { idx, item -> "sr_${idx}_${item.videoId}" }) { _, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(GurruRowBackground)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.artist,
                                color = softColor,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { viewModel.addOrSuggestTrack(item) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accentColor,
                                contentColor = GurruBackground
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (canControl) "+ Cola" else "Sugerir",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (snapshot.suggestions.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Sugerencias pendientes (${snapshot.suggestions.size})",
                        color = Color(0xFFFBBF24),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
                itemsIndexed(snapshot.suggestions, key = { idx, sug -> "sug_${idx}_${sug.id}" }) { _, sug ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFFBBF24).copy(alpha = 0.12f))
                            .border(1.dp, Color(0xFFFBBF24).copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = sug.track.title,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${sug.track.artist} · Sugerida por ${sug.suggestedBy}",
                                color = softColor,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isAdmin) {
                            IconButton(onClick = { viewModel.decideSuggestion(sug.id, true) }) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = "Aceptar",
                                    tint = Color(0xFF22C55E)
                                )
                            }
                            IconButton(onClick = { viewModel.decideSuggestion(sug.id, false) }) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Rechazar",
                                    tint = Color(0xFFFB7185)
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Cola compartida (${snapshot.queue.size})",
                    color = softColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }

            if (snapshot.queue.isEmpty()) {
                item {
                    Text(
                        text = "No hay canciones en espera.",
                        color = softColor.copy(alpha = 0.7f),
                        fontSize = 12.5.sp
                    )
                }
            } else {
                itemsIndexed(snapshot.queue) { idx, track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(GurruRowBackground)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 1}.",
                            color = accentColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.width(26.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${track.artist} · Por ${track.addedBy}",
                                color = softColor,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (canControl) {
                            IconButton(onClick = { viewModel.removeQueueItem(idx) }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Quitar de la cola",
                                    tint = softColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomMembersTab(
    snapshot: RoomSnapshot,
    selfMemberId: String,
    isAdmin: Boolean,
    accentColor: Color,
    softColor: Color,
    onSetMode: (RoomControlMode) -> Unit,
    onOpenPinDialog: () -> Unit,
    onTransferAdmin: (String) -> Unit,
    onMute: (String, Boolean) -> Unit,
    onKick: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (isAdmin) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(GurruRowBackground)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Controles del Admin",
                        color = accentColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val allSel = snapshot.controlMode == RoomControlMode.ALL
                        OutlinedButton(
                            onClick = { onSetMode(RoomControlMode.ALL) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "Todos controlan",
                                color = if (allSel) accentColor else Color.White,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedButton(
                            onClick = { onSetMode(RoomControlMode.ADMIN_ONLY) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "Solo Admin",
                                color = if (!allSel) accentColor else Color.White,
                                fontSize = 12.sp
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenPinDialog,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = accentColor, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (snapshot.hasPin) "Cambiar o quitar PIN" else "Agregar PIN a esta sala",
                            color = Color.White,
                            fontSize = 12.5.sp
                        )
                    }
                }
            }
        }

        itemsIndexed(snapshot.members, key = { idx, member -> "mem_${idx}_${member.id}" }) { _, member ->
            MemberRow(
                member = member,
                isSelf = member.id == selfMemberId,
                viewerIsAdmin = isAdmin,
                accentColor = accentColor,
                softColor = softColor,
                onTransferAdmin = { onTransferAdmin(member.id) },
                onMute = { onMute(member.id, !member.muted) },
                onKick = { onKick(member.id) }
            )
        }
    }
}

@Composable
private fun MemberRow(
    member: RoomMember,
    isSelf: Boolean,
    viewerIsAdmin: Boolean,
    accentColor: Color,
    softColor: Color,
    onTransferAdmin: () -> Unit,
    onMute: () -> Unit,
    onKick: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(GurruRowBackground)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (isSelf) "${member.nickname} (Tú)" else member.nickname,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                if (member.isAdmin) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "ADMIN",
                        color = GurruBackground,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(accentColor)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                if (member.muted) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Silenciado",
                        color = Color(0xFFFB7185),
                        fontSize = 11.sp
                    )
                }
            }
        }
        if (viewerIsAdmin && !isSelf) {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Opciones", tint = softColor)
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.background(GurruDialogBackground)
                ) {
                    DropdownMenuItem(
                        text = { Text("Pasar Admin", color = Color.White) },
                        onClick = {
                            menuExpanded = false
                            onTransferAdmin()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (member.muted) "Quitar silencio" else "Silenciar en chat", color = Color.White) },
                        onClick = {
                            menuExpanded = false
                            onMute()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Expulsar", color = Color(0xFFFB7185)) },
                        onClick = {
                            menuExpanded = false
                            onKick()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun BannerCard(text: String, isError: Boolean, onDismiss: () -> Unit) {
    val bg = if (isError) Color(0xFF7F1D1D) else Color(0xFF0E3A4A)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 12.5.sp,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onDismiss, modifier = Modifier.size(22.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%02d:%02d".format(min, sec)
}

private fun copyText(context: Context, value: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Código de sala Gurru Music", value))
}

private fun shareRoomInvite(context: Context, snapshot: RoomSnapshot) {
    val txt = buildString {
        append("¡Únete a mi sala \"${snapshot.name}\" en Gurru Music!\n")
        append("Código: ${snapshot.code}")
        if (snapshot.hasPin) {
            append("\n(Pide el PIN para entrar)")
        }
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, txt)
    }
    context.startActivity(Intent.createChooser(intent, "Invitar amigos a la sala"))
}
