package com.gurru.music.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gurru.music.BuildConfig
import com.gurru.music.ui.AppUpdateViewModel
import com.gurru.music.ui.AuthViewModel
import com.gurru.music.ui.SettingsViewModel
import com.gurru.music.ui.theme.LocalGurruTheme

@Composable
fun TvThemesScreen(settingsViewModel: SettingsViewModel) {
    val theme = LocalGurruTheme.current
    val styles = settingsViewModel.stylePresets
    val colors = settingsViewModel.colorPresets

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Text(
                text = "Temas y Colores Independientes",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = "Combina cualquier estilo visual con tu color de acento favorito.",
                color = theme.soft,
                fontSize = 14.sp
            )
        }

        item {
            Text(
                text = "1. Estilo de diseño",
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(styles, key = { idx, s -> "tv_st_${idx}_${s.id}" }) { _, style ->
                    val selected = theme.styleId == style.id
                    TvFocusableSurface(
                        onClick = { settingsViewModel.selectStyle(style.id) },
                        selected = selected,
                        shape = RoundedCornerShape(16.dp),
                        backgroundColor = style.pillTop,
                        focusAccent = theme.accent,
                        modifier = Modifier.width(196.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = style.label,
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = style.subtitle,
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
                text = "2. Color de acento",
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(colors, key = { idx, c -> "tv_col_${idx}_${c.id}" }) { _, preset ->
                    val selected = theme.colorId == preset.id
                    TvFocusableSurface(
                        onClick = { settingsViewModel.selectColor(preset.id) },
                        selected = selected,
                        shape = RoundedCornerShape(24.dp),
                        backgroundColor = Color(0x18FFFFFF),
                        focusAccent = preset.accent
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(preset.accent)
                                    .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = preset.label,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TvSettingsScreen(
    settingsViewModel: SettingsViewModel,
    authViewModel: AuthViewModel,
    appUpdateViewModel: AppUpdateViewModel
) {
    val theme = LocalGurruTheme.current
    val currentUser by authViewModel.currentUser.collectAsState()
    val floatPcm by settingsViewModel.hiResFloatPcm.collectAsState()
    val updateState by appUpdateViewModel.uiState.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Ajustes · Google TV",
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.ExtraBold
        )

        // Cuenta
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x16FFFFFF))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("Cuenta Firebase", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(
                text = currentUser?.email ?: "Sin cuenta conectada (modo local/invitado)",
                color = Color.White,
                fontSize = 14.5.sp
            )
        }

        // Audio Hi-Res Float PCM
        TvFocusableSurface(
            onClick = { settingsViewModel.setHiResFloatPcm(!floatPcm) },
            shape = RoundedCornerShape(16.dp),
            backgroundColor = Color(0x16FFFFFF),
            focusAccent = theme.accent,
            focusedScale = 1.02f,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Salida Float PCM (Hi-Res)",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "Mayor rango dinámico para audio FLAC / WAV 24-bit y 32-bit en DAC/TV compatible.",
                        color = theme.soft,
                        fontSize = 12.5.sp
                    )
                }
                Switch(
                    checked = floatPcm,
                    onCheckedChange = { settingsViewModel.setHiResFloatPcm(it) },
                    colors = SwitchDefaults.colors(checkedThumbColor = theme.accent)
                )
            }
        }

        // Actualizaciones
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x16FFFFFF))
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Gurru Music v${BuildConfig.VERSION_NAME}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    text = updateState.statusMessage ?: "Compilación universal (Celular + Google TV)",
                    color = theme.soft,
                    fontSize = 12.5.sp
                )
            }
            TvFocusableSurface(
                onClick = { appUpdateViewModel.checkManually() },
                shape = RoundedCornerShape(14.dp),
                backgroundColor = theme.accent,
                focusedBackgroundColor = theme.accent,
                focusAccent = Color.White
            ) {
                Text(
                    text = if (updateState.isChecking) "Buscando..." else "Buscar actualizaciones",
                    color = Color(0xFF04163C),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }
    }
}
