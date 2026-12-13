package com.gurru.music.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

enum class GurruThemeCategory(val title: String, val subtitle: String) {
    CLASSIC_NEON(
        title = "Neón clásicos",
        subtitle = "Fondo marino Gurru con acentos neón"
    ),
    SIGNATURE_STYLES(
        title = "Estilos especiales",
        subtitle = "Cambian fondo, bordes, formas y estilo del reproductor"
    )
}

enum class GurruDesignStyle(val tag: String) {
    NEON_PILL("Clásico"),
    AMOLED_MINIMAL("OLED"),
    GLASS_AURORA("Cristal"),
    VINYL_STUDIO("Vinilo"),
    CYBER_GRID("Cyber")
}

/* Colores base por defecto (compatibilidad y vista previa inicial). */
val GurruAccent = Color(0xFF22D3EE)
val GurruAccent2 = Color(0xFF0284C7)
val GurruSoft = Color(0xFFBAE6FD)
val GurruSoftBlue = Color(0xFF7DD3FC)

private val ClassicBackground = Color(0xFF04163C)
private val ClassicBackgroundBottom = Color(0xFF020D28)
private val ClassicRowBackground = Color(0x14FFFFFF)
private val ClassicDialogBackground = Color(0xFF0B224D)
private val ClassicDialogFieldBackground = Color(0xFF071A3E)
private val ClassicPillTop = Color(0xFF021432)
private val ClassicPillBottom = Color(0xFF010A24)

data class GurruColorPreset(
    val id: String,
    val label: String,
    val accent: Color,
    val accent2: Color,
    val soft: Color,
    val softBlue: Color
)

data class GurruStylePreset(
    val id: String,
    val label: String,
    val subtitle: String,
    val designStyle: GurruDesignStyle,
    val defaultColorId: String,
    val background: Color,
    val backgroundBottom: Color,
    val rowBackground: Color,
    val dialogBackground: Color,
    val dialogFieldBackground: Color,
    val pillTop: Color,
    val pillBottom: Color
)

val GurruColorPresets = listOf(
    GurruColorPreset("azul", "Azul", GurruAccent, GurruAccent2, GurruSoft, GurruSoftBlue),
    GurruColorPreset("turquesa", "Turquesa", Color(0xFF2DD4BF), Color(0xFF0D9488), Color(0xFFCCFBF1), Color(0xFF5EEAD4)),
    GurruColorPreset("rojo", "Rojo", Color(0xFFFB4D6D), Color(0xFFBE123C), Color(0xFFFECDD3), Color(0xFFFDA4AF)),
    GurruColorPreset("naranja", "Naranja", Color(0xFFFB923C), Color(0xFFEA580C), Color(0xFFFED7AA), Color(0xFFFDBA74)),
    GurruColorPreset("verde", "Verde", Color(0xFF34D399), Color(0xFF059669), Color(0xFFA7F3D0), Color(0xFF6EE7B7)),
    GurruColorPreset("rosa", "Rosa", Color(0xFFF472B6), Color(0xFFDB2777), Color(0xFFFBCFE8), Color(0xFFF9A8D4)),
    GurruColorPreset("violeta", "Violeta", Color(0xFFA78BFA), Color(0xFF7C3AED), Color(0xFFDDD6FE), Color(0xFFC4B5FD)),
    GurruColorPreset("dorado", "Dorado", Color(0xFFFBBF24), Color(0xFFD97706), Color(0xFFFDE68A), Color(0xFFFCD34D))
)

val GurruStylePresets = listOf(
    GurruStylePreset(
        id = "clasico",
        label = "Clásico Gurru",
        subtitle = "Fondo marino y píldoras neón",
        designStyle = GurruDesignStyle.NEON_PILL,
        defaultColorId = "azul",
        background = ClassicBackground,
        backgroundBottom = ClassicBackgroundBottom,
        rowBackground = ClassicRowBackground,
        dialogBackground = ClassicDialogBackground,
        dialogFieldBackground = ClassicDialogFieldBackground,
        pillTop = ClassicPillTop,
        pillBottom = ClassicPillBottom
    ),
    GurruStylePreset(
        id = "amoled",
        label = "AMOLED Puro",
        subtitle = "Negro puro minimalista",
        designStyle = GurruDesignStyle.AMOLED_MINIMAL,
        defaultColorId = "azul",
        background = Color(0xFF000000),
        backgroundBottom = Color(0xFF000000),
        rowBackground = Color(0x14FFFFFF),
        dialogBackground = Color(0xFF121216),
        dialogFieldBackground = Color(0xFF09090C),
        pillTop = Color(0xFF0D0D11),
        pillBottom = Color(0xFF050507)
    ),
    GurruStylePreset(
        id = "aurora",
        label = "Aurora Boreal",
        subtitle = "Degradado cristalino",
        designStyle = GurruDesignStyle.GLASS_AURORA,
        defaultColorId = "turquesa",
        background = Color(0xFF07162B),
        backgroundBottom = Color(0xFF040D1A),
        rowBackground = Color(0x1A7DD3FC),
        dialogBackground = Color(0xFF0D253F),
        dialogFieldBackground = Color(0xFF071A2F),
        pillTop = Color(0xFF0D2742),
        pillBottom = Color(0xFF061426)
    ),
    GurruStylePreset(
        id = "vinilo",
        label = "Estudio Vinilo",
        subtitle = "Disco giratorio cálido",
        designStyle = GurruDesignStyle.VINYL_STUDIO,
        defaultColorId = "dorado",
        background = Color(0xFF16110E),
        backgroundBottom = Color(0xFF0B0807),
        rowBackground = Color(0x18FFD7A8),
        dialogBackground = Color(0xFF231B16),
        dialogFieldBackground = Color(0xFF17110E),
        pillTop = Color(0xFF211914),
        pillBottom = Color(0xFF100C0A)
    ),
    GurruStylePreset(
        id = "cyberpunk",
        label = "Cyberpunk 2099",
        subtitle = "Bordes neón angulares",
        designStyle = GurruDesignStyle.CYBER_GRID,
        defaultColorId = "rosa",
        background = Color(0xFF0E061D),
        backgroundBottom = Color(0xFF06020E),
        rowBackground = Color(0x1AF43F5E),
        dialogBackground = Color(0xFF1A0C33),
        dialogFieldBackground = Color(0xFF110724),
        pillTop = Color(0xFF180A2E),
        pillBottom = Color(0xFF090315)
    ),
    GurruStylePreset(
        id = "bosque",
        label = "Bosque Nocturno",
        subtitle = "Atmósfera verde oscura",
        designStyle = GurruDesignStyle.GLASS_AURORA,
        defaultColorId = "verde",
        background = Color(0xFF061B15),
        backgroundBottom = Color(0xFF030E0B),
        rowBackground = Color(0x1686EFAC),
        dialogBackground = Color(0xFF0C2A21),
        dialogFieldBackground = Color(0xFF071E17),
        pillTop = Color(0xFF0B261D),
        pillBottom = Color(0xFF04120D)
    )
)

/* Tema resuelto combinando independientemente un estilo visual (styleId)
   y una paleta de acento (colorId). */
data class GurruTheme(
    val styleId: String,
    val colorId: String,
    val name: String,
    val label: String,
    val subtitle: String,
    val category: GurruThemeCategory,
    val designStyle: GurruDesignStyle,
    val accent: Color,
    val accent2: Color,
    val soft: Color,
    val softBlue: Color,
    val background: Color = ClassicBackground,
    val backgroundBottom: Color = ClassicBackgroundBottom,
    val rowBackground: Color = ClassicRowBackground,
    val dialogBackground: Color = ClassicDialogBackground,
    val dialogFieldBackground: Color = ClassicDialogFieldBackground,
    val pillTop: Color = ClassicPillTop,
    val pillBottom: Color = ClassicPillBottom
)

fun encodeThemeId(styleId: String, colorId: String): String = "$styleId:$colorId"

fun stylePresetById(styleId: String): GurruStylePreset =
    GurruStylePresets.firstOrNull { it.id == styleId } ?: GurruStylePresets[0]

fun colorPresetById(colorId: String): GurruColorPreset =
    GurruColorPresets.firstOrNull { it.id == colorId } ?: GurruColorPresets[0]

fun resolveGurruTheme(styleId: String, colorId: String): GurruTheme {
    val style = stylePresetById(styleId)
    val color = colorPresetById(colorId)
    val isDefaultColorForStyle = color.id == style.defaultColorId

    val resolvedAccent: Color
    val resolvedAccent2: Color
    val resolvedSoft: Color
    val resolvedSoftBlue: Color

    when {
        style.id == "aurora" && isDefaultColorForStyle -> {
            resolvedAccent = color.accent
            resolvedAccent2 = Color(0xFF6366F1)
            resolvedSoft = color.soft
            resolvedSoftBlue = color.softBlue
        }
        style.id == "vinilo" && isDefaultColorForStyle -> {
            resolvedAccent = Color(0xFFF59E0B)
            resolvedAccent2 = Color(0xFFB45309)
            resolvedSoft = color.soft
            resolvedSoftBlue = color.softBlue
        }
        style.id == "cyberpunk" && isDefaultColorForStyle -> {
            resolvedAccent = Color(0xFFFF2E93)
            resolvedAccent2 = Color(0xFF00F0FF)
            resolvedSoft = Color(0xFFFBCFE8)
            resolvedSoftBlue = Color(0xFF00F0FF)
        }
        style.id == "bosque" && isDefaultColorForStyle -> {
            resolvedAccent = Color(0xFF4ADE80)
            resolvedAccent2 = Color(0xFF14B8A6)
            resolvedSoft = Color(0xFFDCFCE7)
            resolvedSoftBlue = Color(0xFF86EFAC)
        }
        else -> {
            resolvedAccent = color.accent
            resolvedAccent2 = color.accent2
            resolvedSoft = color.soft
            resolvedSoftBlue = color.softBlue
        }
    }

    val resolvedRowBackground = when {
        style.id == "clasico" || style.id == "amoled" -> style.rowBackground
        isDefaultColorForStyle -> style.rowBackground
        else -> resolvedAccent.copy(alpha = 0.12f)
    }

    val category = if (style.id == "clasico") {
        GurruThemeCategory.CLASSIC_NEON
    } else {
        GurruThemeCategory.SIGNATURE_STYLES
    }

    return GurruTheme(
        styleId = style.id,
        colorId = color.id,
        name = encodeThemeId(style.id, color.id),
        label = if (style.id == "clasico") color.label else "${style.label} · ${color.label}",
        subtitle = style.subtitle,
        category = category,
        designStyle = style.designStyle,
        accent = resolvedAccent,
        accent2 = resolvedAccent2,
        soft = resolvedSoft,
        softBlue = resolvedSoftBlue,
        background = style.background,
        backgroundBottom = style.backgroundBottom,
        rowBackground = resolvedRowBackground,
        dialogBackground = style.dialogBackground,
        dialogFieldBackground = style.dialogFieldBackground,
        pillTop = style.pillTop,
        pillBottom = style.pillBottom
    )
}

val GurruThemes: List<GurruTheme> =
    GurruColorPresets.map { resolveGurruTheme("clasico", it.id) } +
        GurruStylePresets.filter { it.id != "clasico" }.map { resolveGurruTheme(it.id, it.defaultColorId) }

/* Resuelve tanto el nuevo formato "estilo:color" como nombres heredados
   ("azul", "rojo", "vinilo", "amoled", etc.) para no perder preferencias previas. */
fun themeByName(name: String): GurruTheme {
    val trimmed = name.trim().lowercase()
    if (':' in trimmed) {
        val parts = trimmed.split(':', limit = 2)
        return resolveGurruTheme(parts[0], parts[1])
    }
    val legacyStyle = GurruStylePresets.firstOrNull { it.id == trimmed }
    if (legacyStyle != null) {
        return resolveGurruTheme(legacyStyle.id, legacyStyle.defaultColorId)
    }
    val legacyColor = GurruColorPresets.firstOrNull { it.id == trimmed }
    if (legacyColor != null) {
        return resolveGurruTheme("clasico", legacyColor.id)
    }
    return resolveGurruTheme("clasico", "azul")
}

/* El tema actual de toda la app. MainActivity lo provee con el tema
   guardado; por defecto es Clásico Gurru + Azul. */
val LocalGurruTheme = compositionLocalOf { resolveGurruTheme("clasico", "azul") }

/* Tokens reactivos de superficie ligados al tema activo para que toda
   la aplicación (fondos, tarjetas, diálogos y píldoras) cambie al instante. */
val GurruBackground: Color
    @Composable get() = LocalGurruTheme.current.background

val GurruRowBackground: Color
    @Composable get() = LocalGurruTheme.current.rowBackground

val GurruDialogBackground: Color
    @Composable get() = LocalGurruTheme.current.dialogBackground

val GurruDialogFieldBackground: Color
    @Composable get() = LocalGurruTheme.current.dialogFieldBackground

val GurruPillTop: Color
    @Composable get() = LocalGurruTheme.current.pillTop

val GurruPillBottom: Color
    @Composable get() = LocalGurruTheme.current.pillBottom

@Composable
fun gurruPillBrush(): Brush {
    val theme = LocalGurruTheme.current
    return Brush.verticalGradient(listOf(theme.pillTop, theme.pillBottom))
}

@Composable
fun gurruScreenBrush(): Brush {
    val theme = LocalGurruTheme.current
    return Brush.verticalGradient(listOf(theme.background, theme.backgroundBottom))
}
