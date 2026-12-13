package com.gurru.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gurru.music.ui.theme.GurruDesignStyle
import com.gurru.music.ui.theme.LocalGurruTheme
import com.gurru.music.ui.theme.gurruPillBrush

/* Las 4 secciones principales de la barra inferior:
   Inicio (pantalla principal con YouTube / online) es la pestaña inicial. */
enum class BottomSection(val label: String, val icon: ImageVector) {
    HOME("Inicio", Icons.Default.Home),
    LIBRARY("Biblioteca", Icons.Default.LibraryMusic),
    DOWNLOADS("Descargas", Icons.Default.Download),
    SETTINGS("Ajustes", Icons.Default.Settings)
}

@Composable
fun BottomBar(
    selected: BottomSection,
    onSelect: (BottomSection) -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalGurruTheme.current
    val style = theme.designStyle

    val containerShape = when (style) {
        GurruDesignStyle.NEON_PILL -> RoundedCornerShape(24.dp)
        GurruDesignStyle.AMOLED_MINIMAL -> RoundedCornerShape(16.dp)
        GurruDesignStyle.GLASS_AURORA -> RoundedCornerShape(28.dp)
        GurruDesignStyle.VINYL_STUDIO -> RoundedCornerShape(20.dp)
        GurruDesignStyle.CYBER_GRID -> RoundedCornerShape(8.dp)
    }

    val containerModifier = when (style) {
        GurruDesignStyle.CYBER_GRID -> modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .shadow(10.dp, containerShape)
            .clip(containerShape)
            .background(gurruPillBrush())
            .border(
                width = 1.5.dp,
                brush = Brush.horizontalGradient(listOf(theme.accent, theme.accent2)),
                shape = containerShape
            )
        GurruDesignStyle.GLASS_AURORA -> modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .shadow(8.dp, containerShape)
            .clip(containerShape)
            .background(gurruPillBrush())
            .border(
                width = 1.2.dp,
                brush = Brush.horizontalGradient(
                    listOf(theme.accent.copy(alpha = 0.45f), theme.accent2.copy(alpha = 0.45f))
                ),
                shape = containerShape
            )
        GurruDesignStyle.AMOLED_MINIMAL -> modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .clip(containerShape)
            .background(gurruPillBrush())
            .border(0.8.dp, theme.softBlue.copy(alpha = 0.22f), containerShape)
        GurruDesignStyle.VINYL_STUDIO -> modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .shadow(8.dp, containerShape)
            .clip(containerShape)
            .background(gurruPillBrush())
            .border(1.dp, theme.accent.copy(alpha = 0.35f), containerShape)
        GurruDesignStyle.NEON_PILL -> modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .shadow(8.dp, containerShape)
            .clip(containerShape)
            .background(gurruPillBrush())
            .border(1.dp, theme.softBlue.copy(alpha = 0.3f), containerShape)
    }

    Box(modifier = containerModifier) {
        Row(modifier = Modifier.fillMaxWidth()) {
            for (section in BottomSection.entries) {
                val active = section == selected
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelect(section) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (style == GurruDesignStyle.NEON_PILL || style == GurruDesignStyle.CYBER_GRID) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (style == GurruDesignStyle.CYBER_GRID) 3.dp else 2.dp)
                                .background(if (active) theme.accent else Color.Transparent)
                        )
                    }

                    val itemModifier = if (style == GurruDesignStyle.GLASS_AURORA) {
                        Modifier
                            .padding(horizontal = 6.dp, vertical = 5.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (active) theme.accent.copy(alpha = 0.18f) else Color.Transparent)
                            .padding(vertical = 4.dp)
                    } else {
                        Modifier
                    }

                    Column(
                        modifier = itemModifier,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = section.icon,
                            contentDescription = section.label,
                            tint = if (active) theme.accent else theme.soft.copy(alpha = 0.75f),
                            modifier = Modifier
                                .size(24.dp)
                                .padding(
                                    top = when (style) {
                                        GurruDesignStyle.GLASS_AURORA -> 2.dp
                                        GurruDesignStyle.AMOLED_MINIMAL -> 8.dp
                                        else -> 7.dp
                                    }
                                )
                        )
                        Text(
                            text = section.label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (active) theme.accent else theme.soft.copy(alpha = 0.75f),
                            maxLines = 1,
                            modifier = Modifier.padding(
                                top = 3.dp,
                                bottom = when (style) {
                                    GurruDesignStyle.GLASS_AURORA -> 2.dp
                                    GurruDesignStyle.AMOLED_MINIMAL -> 4.dp
                                    GurruDesignStyle.VINYL_STUDIO -> 5.dp
                                    else -> 10.dp
                                }
                            )
                        )
                        if (style == GurruDesignStyle.AMOLED_MINIMAL) {
                            Box(
                                modifier = Modifier
                                    .padding(bottom = 5.dp)
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(if (active) theme.accent else Color.Transparent)
                            )
                        } else if (style == GurruDesignStyle.VINYL_STUDIO) {
                            Box(
                                modifier = Modifier
                                    .padding(bottom = 4.dp)
                                    .width(24.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (active) theme.accent else Color.Transparent)
                            )
                        }
                    }
                }
            }
        }
    }
}
