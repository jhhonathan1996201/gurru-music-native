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

/* Un tema de color y diseño: los temas clásicos conservan los IDs
   históricos ("azul", "rojo", etc.) y los estilos especiales transforman
   la atmósfera completa (fondo, superficies, bordes y reproductor). */
data class GurruTheme(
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

private fun classicNeonTheme(
    name: String,
    label: String,
    accent: Color,
    accent2: Color,
    soft: Color,
    softBlue: Color
) = GurruTheme(
    name = name,
    label = label,
    subtitle = "Neón marino",
    category = GurruThemeCategory.CLASSIC_NEON,
    designStyle = GurruDesignStyle.NEON_PILL,
    accent = accent,
    accent2 = accent2,
    soft = soft,
    softBlue = softBlue
)

val GurruThemes = listOf(
    // ── Neón clásicos (7) ─────────────────────────────────────────────────
    classicNeonTheme("azul", "Azul", GurruAccent, GurruAccent2, GurruSoft, GurruSoftBlue),
    classicNeonTheme("rojo", "Rojo", Color(0xFFFB4D6D), Color(0xFFBE123C), Color(0xFFFECDD3), Color(0xFFFDA4AF)),
    classicNeonTheme("naranja", "Naranja", Color(0xFFFB923C), Color(0xFFEA580C), Color(0xFFFED7AA), Color(0xFFFDBA74)),
    classicNeonTheme("verde", "Verde", Color(0xFF34D399), Color(0xFF059669), Color(0xFFA7F3D0), Color(0xFF6EE7B7)),
    classicNeonTheme("rosa", "Rosa", Color(0xFFF472B6), Color(0xFFDB2777), Color(0xFFFBCFE8), Color(0xFFF9A8D4)),
    classicNeonTheme("violeta", "Violeta", Color(0xFFA78BFA), Color(0xFF7C3AED), Color(0xFFDDD6FE), Color(0xFFC4B5FD)),
    classicNeonTheme("dorado", "Dorado", Color(0xFFFBBF24), Color(0xFFD97706), Color(0xFFFDE68A), Color(0xFFFCD34D)),

    // ── Estilos especiales (5) ────────────────────────────────────────────
    GurruTheme(
        name = "amoled",
        label = "AMOLED Puro",
        subtitle = "Negro puro minimalista",
        category = GurruThemeCategory.SIGNATURE_STYLES,
        designStyle = GurruDesignStyle.AMOLED_MINIMAL,
        accent = Color(0xFF38BDF8),
        accent2 = Color(0xFF0EA5E9),
        soft = Color(0xFFCBD5E1),
        softBlue = Color(0xFF94A3B8),
        background = Color(0xFF000000),
        backgroundBottom = Color(0xFF000000),
        rowBackground = Color(0x14FFFFFF),
        dialogBackground = Color(0xFF121216),
        dialogFieldBackground = Color(0xFF09090C),
        pillTop = Color(0xFF0D0D11),
        pillBottom = Color(0xFF050507)
    ),
    GurruTheme(
        name = "aurora",
        label = "Aurora Boreal",
        subtitle = "Degradado cristalino",
        category = GurruThemeCategory.SIGNATURE_STYLES,
        designStyle = GurruDesignStyle.GLASS_AURORA,
        accent = Color(0xFF2DD4BF),
        accent2 = Color(0xFF6366F1),
        soft = Color(0xFFCCFBF1),
        softBlue = Color(0xFF5EEAD4),
        background = Color(0xFF07162B),
        backgroundBottom = Color(0xFF040D1A),
        rowBackground = Color(0x1A7DD3FC),
        dialogBackground = Color(0xFF0D253F),
        dialogFieldBackground = Color(0xFF071A2F),
        pillTop = Color(0xFF0D2742),
        pillBottom = Color(0xFF061426)
    ),
    GurruTheme(
        name = "vinilo",
        label = "Estudio Vinilo",
        subtitle = "Disco giratorio cálido",
        category = GurruThemeCategory.SIGNATURE_STYLES,
        designStyle = GurruDesignStyle.VINYL_STUDIO,
        accent = Color(0xFFF59E0B),
        accent2 = Color(0xFFB45309),
        soft = Color(0xFFFDE68A),
        softBlue = Color(0xFFFCD34D),
        background = Color(0xFF16110E),
        backgroundBottom = Color(0xFF0B0807),
        rowBackground = Color(0x18FFD7A8),
        dialogBackground = Color(0xFF231B16),
        dialogFieldBackground = Color(0xFF17110E),
        pillTop = Color(0xFF211914),
        pillBottom = Color(0xFF100C0A)
    ),
    GurruTheme(
        name = "cyberpunk",
        label = "Cyberpunk 2099",
        subtitle = "Bordes neón angulares",
        category = GurruThemeCategory.SIGNATURE_STYLES,
        designStyle = GurruDesignStyle.CYBER_GRID,
        accent = Color(0xFFFF2E93),
        accent2 = Color(0xFF00F0FF),
        soft = Color(0xFFFBCFE8),
        softBlue = Color(0xFF00F0FF),
        background = Color(0xFF0E061D),
        backgroundBottom = Color(0xFF06020E),
        rowBackground = Color(0x1AF43F5E),
        dialogBackground = Color(0xFF1A0C33),
        dialogFieldBackground = Color(0xFF110724),
        pillTop = Color(0xFF180A2E),
        pillBottom = Color(0xFF090315)
    ),
    GurruTheme(
        name = "bosque",
        label = "Bosque Nocturno",
        subtitle = "Atmósfera verde esmeralda",
        category = GurruThemeCategory.SIGNATURE_STYLES,
        designStyle = GurruDesignStyle.GLASS_AURORA,
        accent = Color(0xFF4ADE80),
        accent2 = Color(0xFF14B8A6),
        soft = Color(0xFFDCFCE7),
        softBlue = Color(0xFF86EFAC),
        background = Color(0xFF061B15),
        backgroundBottom = Color(0xFF030E0B),
        rowBackground = Color(0x1686EFAC),
        dialogBackground = Color(0xFF0C2A21),
        dialogFieldBackground = Color(0xFF071E17),
        pillTop = Color(0xFF0B261D),
        pillBottom = Color(0xFF04120D)
    )
)

/* Busca un tema por su nombre guardado; si no existe, azul. */
fun themeByName(name: String): GurruTheme =
    GurruThemes.firstOrNull { it.name == name } ?: GurruThemes[0]

/* El tema actual de toda la app. MainActivity lo provee con el tema
   guardado; por defecto es azul. */
val LocalGurruTheme = compositionLocalOf { themeByName("azul") }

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
