use eframe::egui::{self, Color32, Rounding, Stroke};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ThemeStyle {
    Clasico,
    Amoled,
    Aurora,
    Vinilo,
    Cyberpunk,
    Bosque,
}

impl ThemeStyle {
    pub const ALL: [ThemeStyle; 6] = [
        ThemeStyle::Clasico,
        ThemeStyle::Amoled,
        ThemeStyle::Aurora,
        ThemeStyle::Vinilo,
        ThemeStyle::Cyberpunk,
        ThemeStyle::Bosque,
    ];

    pub fn id(self) -> &'static str {
        match self {
            ThemeStyle::Clasico => "clasico",
            ThemeStyle::Amoled => "amoled",
            ThemeStyle::Aurora => "aurora",
            ThemeStyle::Vinilo => "vinilo",
            ThemeStyle::Cyberpunk => "cyberpunk",
            ThemeStyle::Bosque => "bosque",
        }
    }

    pub fn display_name(self) -> &'static str {
        match self {
            ThemeStyle::Clasico => "Clásico",
            ThemeStyle::Amoled => "AMOLED",
            ThemeStyle::Aurora => "Aurora",
            ThemeStyle::Vinilo => "Vinilo",
            ThemeStyle::Cyberpunk => "Cyberpunk",
            ThemeStyle::Bosque => "Bosque",
        }
    }

    pub fn subtitle(self) -> &'static str {
        match self {
            ThemeStyle::Clasico => "Neón marino",
            ThemeStyle::Amoled => "Negro puro OLED",
            ThemeStyle::Aurora => "Cristal nocturno",
            ThemeStyle::Vinilo => "Disco giratorio",
            ThemeStyle::Cyberpunk => "Rejilla futurista",
            ThemeStyle::Bosque => "Esmeralda profundo",
        }
    }

    pub fn from_id(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "clasico" | "clásico" => Some(ThemeStyle::Clasico),
            "amoled" => Some(ThemeStyle::Amoled),
            "aurora" => Some(ThemeStyle::Aurora),
            "vinilo" => Some(ThemeStyle::Vinilo),
            "cyberpunk" => Some(ThemeStyle::Cyberpunk),
            "bosque" => Some(ThemeStyle::Bosque),
            _ => None,
        }
    }

    pub fn default_accent(self) -> AccentColor {
        match self {
            ThemeStyle::Clasico | ThemeStyle::Amoled => AccentColor::Azul,
            ThemeStyle::Aurora => AccentColor::Turquesa,
            ThemeStyle::Vinilo => AccentColor::Dorado,
            ThemeStyle::Cyberpunk => AccentColor::Rosa,
            ThemeStyle::Bosque => AccentColor::Verde,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AccentColor {
    Azul,
    Turquesa,
    Rojo,
    Naranja,
    Verde,
    Rosa,
    Violeta,
    Dorado,
}

impl AccentColor {
    pub const ALL: [AccentColor; 8] = [
        AccentColor::Azul,
        AccentColor::Turquesa,
        AccentColor::Rojo,
        AccentColor::Naranja,
        AccentColor::Verde,
        AccentColor::Rosa,
        AccentColor::Violeta,
        AccentColor::Dorado,
    ];

    pub fn id(self) -> &'static str {
        match self {
            AccentColor::Azul => "azul",
            AccentColor::Turquesa => "turquesa",
            AccentColor::Rojo => "rojo",
            AccentColor::Naranja => "naranja",
            AccentColor::Verde => "verde",
            AccentColor::Rosa => "rosa",
            AccentColor::Violeta => "violeta",
            AccentColor::Dorado => "dorado",
        }
    }

    pub fn display_name(self) -> &'static str {
        match self {
            AccentColor::Azul => "Azul",
            AccentColor::Turquesa => "Turquesa",
            AccentColor::Rojo => "Rojo",
            AccentColor::Naranja => "Naranja",
            AccentColor::Verde => "Verde",
            AccentColor::Rosa => "Rosa",
            AccentColor::Violeta => "Violeta",
            AccentColor::Dorado => "Dorado",
        }
    }

    pub fn from_id(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "azul" => Some(AccentColor::Azul),
            "turquesa" => Some(AccentColor::Turquesa),
            "rojo" => Some(AccentColor::Rojo),
            "naranja" => Some(AccentColor::Naranja),
            "verde" => Some(AccentColor::Verde),
            "rosa" => Some(AccentColor::Rosa),
            "violeta" => Some(AccentColor::Violeta),
            "dorado" => Some(AccentColor::Dorado),
            _ => None,
        }
    }

    pub fn tokens(self) -> (Color32, Color32, Color32, Color32) {
        match self {
            AccentColor::Azul => (
                rgb(0x22D3EE),
                rgb(0x0284C7),
                rgb(0xBAE6FD),
                rgb(0x7DD3FC),
            ),
            AccentColor::Turquesa => (
                rgb(0x2DD4BF),
                rgb(0x0D9488),
                rgb(0xCCFBF1),
                rgb(0x5EEAD4),
            ),
            AccentColor::Rojo => (
                rgb(0xFB4D6D),
                rgb(0xBE123C),
                rgb(0xFECDD3),
                rgb(0xFDA4AF),
            ),
            AccentColor::Naranja => (
                rgb(0xFB923C),
                rgb(0xEA580C),
                rgb(0xFED7AA),
                rgb(0xFDBA74),
            ),
            AccentColor::Verde => (
                rgb(0x34D399),
                rgb(0x059669),
                rgb(0xA7F3D0),
                rgb(0x6EE7B7),
            ),
            AccentColor::Rosa => (
                rgb(0xF472B6),
                rgb(0xDB2777),
                rgb(0xFBCFE8),
                rgb(0xF9A8D4),
            ),
            AccentColor::Violeta => (
                rgb(0xA78BFA),
                rgb(0x7C3AED),
                rgb(0xDDD6FE),
                rgb(0xC4B5FD),
            ),
            AccentColor::Dorado => (
                rgb(0xFBBF24),
                rgb(0xD97706),
                rgb(0xFDE68A),
                rgb(0xFCD34D),
            ),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ThemeSelection {
    pub style: ThemeStyle,
    pub accent: AccentColor,
}

impl Default for ThemeSelection {
    fn default() -> Self {
        Self {
            style: ThemeStyle::Clasico,
            accent: AccentColor::Azul,
        }
    }
}

impl ThemeSelection {
    pub fn storage_key(self) -> String {
        format!("{}:{}", self.style.id(), self.accent.id())
    }

    pub fn from_storage(raw: &str) -> Self {
        let trimmed = raw.trim().to_ascii_lowercase();
        if let Some((s, c)) = trimmed.split_once(':') {
            let style = ThemeStyle::from_id(s).unwrap_or(ThemeStyle::Clasico);
            let accent = AccentColor::from_id(c).unwrap_or_else(|| style.default_accent());
            return Self { style, accent };
        }
        if let Some(style) = ThemeStyle::from_id(&trimmed) {
            return Self {
                style,
                accent: style.default_accent(),
            };
        }
        if let Some(accent) = AccentColor::from_id(&trimmed) {
            return Self {
                style: ThemeStyle::Clasico,
                accent,
            };
        }
        Self::default()
    }

    pub fn palette(self) -> ThemePalette {
        let (accent_start, accent_end, text_hi, text_med) = self.accent.tokens();
        match self.style {
            ThemeStyle::Clasico => ThemePalette {
                style: self.style,
                accent_name: self.accent,
                bg: rgb(0x04163C),
                bg_bottom: rgb(0x020D28),
                surface_top: rgb(0x021432),
                surface_bottom: rgb(0x010A24),
                sidebar_bg: rgb(0x031130),
                card_bg: rgba(0x091F4A, 220),
                accent: accent_start,
                accent_end,
                text_primary: Color32::WHITE,
                text_secondary: text_hi,
                text_muted: text_med,
                border: rgba(accent_start.r() as u32, 95),
                border_color: Color32::from_rgba_unmultiplied(
                    accent_start.r(),
                    accent_start.g(),
                    accent_start.b(),
                    95,
                ),
            },
            ThemeStyle::Amoled => ThemePalette {
                style: self.style,
                accent_name: self.accent,
                bg: rgb(0x000000),
                bg_bottom: rgb(0x000000),
                surface_top: rgb(0x0D0D11),
                surface_bottom: rgb(0x050507),
                sidebar_bg: rgb(0x050508),
                card_bg: rgb(0x0F0F15),
                accent: accent_start,
                accent_end,
                text_primary: Color32::WHITE,
                text_secondary: Color32::from_rgb(235, 240, 248),
                text_muted: Color32::from_rgb(160, 174, 192),
                border: rgba(255, 45),
                border_color: Color32::from_rgba_unmultiplied(255, 255, 255, 40),
            },
            ThemeStyle::Aurora => ThemePalette {
                style: self.style,
                accent_name: self.accent,
                bg: rgb(0x07162B),
                bg_bottom: rgb(0x040D1A),
                surface_top: rgb(0x0D2742),
                surface_bottom: rgb(0x061426),
                sidebar_bg: rgb(0x051122),
                card_bg: Color32::from_rgba_unmultiplied(15, 39, 66, 215),
                accent: accent_start,
                accent_end,
                text_primary: Color32::WHITE,
                text_secondary: text_hi,
                text_muted: text_med,
                border: rgba(255, 55),
                border_color: Color32::from_rgba_unmultiplied(
                    accent_start.r(),
                    accent_start.g(),
                    accent_start.b(),
                    105,
                ),
            },
            ThemeStyle::Vinilo => ThemePalette {
                style: self.style,
                accent_name: self.accent,
                bg: rgb(0x16110E),
                bg_bottom: rgb(0x0B0807),
                surface_top: rgb(0x211914),
                surface_bottom: rgb(0x100C0A),
                sidebar_bg: rgb(0x120D0A),
                card_bg: Color32::from_rgba_unmultiplied(35, 26, 21, 235),
                accent: accent_start,
                accent_end,
                text_primary: Color32::from_rgb(255, 248, 240),
                text_secondary: text_hi,
                text_muted: text_med,
                border: rgba(255, 55),
                border_color: Color32::from_rgba_unmultiplied(
                    accent_start.r(),
                    accent_start.g(),
                    accent_start.b(),
                    100,
                ),
            },
            ThemeStyle::Cyberpunk => ThemePalette {
                style: self.style,
                accent_name: self.accent,
                bg: rgb(0x0E061D),
                bg_bottom: rgb(0x06020E),
                surface_top: rgb(0x180A2E),
                surface_bottom: rgb(0x090315),
                sidebar_bg: rgb(0x090316),
                card_bg: Color32::from_rgba_unmultiplied(26, 11, 48, 230),
                accent: accent_start,
                accent_end,
                text_primary: Color32::from_rgb(250, 245, 255),
                text_secondary: text_hi,
                text_muted: text_med,
                border: rgba(255, 70),
                border_color: Color32::from_rgba_unmultiplied(
                    accent_start.r(),
                    accent_start.g(),
                    accent_start.b(),
                    135,
                ),
            },
            ThemeStyle::Bosque => ThemePalette {
                style: self.style,
                accent_name: self.accent,
                bg: rgb(0x061B15),
                bg_bottom: rgb(0x030E0B),
                surface_top: rgb(0x0B261D),
                surface_bottom: rgb(0x04120D),
                sidebar_bg: rgb(0x04130E),
                card_bg: Color32::from_rgba_unmultiplied(12, 41, 31, 225),
                accent: accent_start,
                accent_end,
                text_primary: Color32::from_rgb(240, 253, 244),
                text_secondary: text_hi,
                text_muted: text_med,
                border: rgba(255, 55),
                border_color: Color32::from_rgba_unmultiplied(
                    accent_start.r(),
                    accent_start.g(),
                    accent_start.b(),
                    100,
                ),
            },
        }
    }
}

#[derive(Debug, Clone, Copy)]
pub struct ThemePalette {
    pub style: ThemeStyle,
    pub accent_name: AccentColor,
    pub bg: Color32,
    pub bg_bottom: Color32,
    pub surface_top: Color32,
    pub surface_bottom: Color32,
    pub sidebar_bg: Color32,
    pub card_bg: Color32,
    pub accent: Color32,
    pub accent_end: Color32,
    pub text_primary: Color32,
    pub text_secondary: Color32,
    pub text_muted: Color32,
    pub border: Color32,
    pub border_color: Color32,
}

fn rgb(hex: u32) -> Color32 {
    Color32::from_rgb(
        ((hex >> 16) & 0xFF) as u8,
        ((hex >> 8) & 0xFF) as u8,
        (hex & 0xFF) as u8,
    )
}

fn rgba(v: u32, alpha: u8) -> Color32 {
    Color32::from_rgba_unmultiplied(v as u8, v as u8, v as u8, alpha)
}

pub fn apply_egui_visuals(ctx: &egui::Context, palette: &ThemePalette) {
    let mut visuals = egui::Visuals::dark();
    visuals.window_fill = palette.surface_top;
    visuals.panel_fill = palette.bg;
    visuals.faint_bg_color = palette.card_bg;
    visuals.extreme_bg_color = palette.bg_bottom;
    visuals.override_text_color = Some(palette.text_primary);
    visuals.selection.bg_fill = Color32::from_rgba_unmultiplied(
        palette.accent.r(),
        palette.accent.g(),
        palette.accent.b(),
        72,
    );
    visuals.selection.stroke = Stroke::new(1.2_f32, palette.accent);

    visuals.widgets.noninteractive.bg_fill = palette.card_bg;
    visuals.widgets.noninteractive.bg_stroke = Stroke::new(1.0_f32, palette.border_color);
    visuals.widgets.noninteractive.fg_stroke = Stroke::new(1.0_f32, palette.text_secondary);
    visuals.widgets.noninteractive.rounding = Rounding::same(10.0);

    visuals.widgets.inactive.bg_fill = palette.surface_top;
    visuals.widgets.inactive.bg_stroke = Stroke::new(1.0_f32, palette.border_color);
    visuals.widgets.inactive.fg_stroke = Stroke::new(1.0_f32, palette.text_primary);
    visuals.widgets.inactive.rounding = Rounding::same(10.0);

    visuals.widgets.hovered.bg_fill = palette.surface_bottom;
    visuals.widgets.hovered.bg_stroke = Stroke::new(1.3_f32, palette.accent);
    visuals.widgets.hovered.fg_stroke = Stroke::new(1.2_f32, palette.text_primary);
    visuals.widgets.hovered.rounding = Rounding::same(10.0);

    visuals.widgets.active.bg_fill = palette.accent_end;
    visuals.widgets.active.bg_stroke = Stroke::new(1.5_f32, palette.accent);
    visuals.widgets.active.fg_stroke = Stroke::new(1.5_f32, Color32::BLACK);
    visuals.widgets.active.rounding = Rounding::same(10.0);

    visuals.window_rounding = Rounding::same(14.0);
    visuals.window_stroke = Stroke::new(1.0_f32, palette.border_color);
    ctx.set_visuals(visuals);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn independent_style_and_color_roundtrip() {
        let sel = ThemeSelection::from_storage("vinilo:rosa");
        assert_eq!(sel.style, ThemeStyle::Vinilo);
        assert_eq!(sel.accent, AccentColor::Rosa);
        assert_eq!(sel.storage_key(), "vinilo:rosa");
    }

    #[test]
    fn legacy_names_remain_compatible() {
        let legacy_style = ThemeSelection::from_storage("cyberpunk");
        assert_eq!(legacy_style.style, ThemeStyle::Cyberpunk);
        assert_eq!(legacy_style.accent, AccentColor::Rosa);

        let legacy_accent = ThemeSelection::from_storage("turquesa");
        assert_eq!(legacy_accent.style, ThemeStyle::Clasico);
        assert_eq!(legacy_accent.accent, AccentColor::Turquesa);

        let fallback = ThemeSelection::from_storage("desconocido");
        assert_eq!(fallback, ThemeSelection::default());
    }
}
