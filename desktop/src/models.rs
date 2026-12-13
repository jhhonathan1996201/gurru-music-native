use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::PathBuf;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum AudioQualityTier {
    HiRes,
    Lossless,
    Standard,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Song {
    pub id: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub path: PathBuf,
    pub duration_sec: f64,
    pub format: String,
    pub sample_rate_hz: u32,
    pub bit_depth: u16,
    pub bitrate_kbps: u32,
    pub channels: u16,
    pub file_size_bytes: u64,
    pub modified_ms: i64,
}

impl Song {
    pub fn is_lossless(&self) -> bool {
        matches!(
            self.format.to_ascii_uppercase().as_str(),
            "FLAC" | "WAV" | "ALAC" | "AIFF" | "AIF" | "APE" | "WV" | "DSF" | "DFF"
        )
    }

    pub fn is_hi_res(&self) -> bool {
        self.is_lossless() && (self.sample_rate_hz > 48_000 || self.bit_depth > 16)
    }

    pub fn quality_tier(&self) -> AudioQualityTier {
        if self.is_hi_res() {
            AudioQualityTier::HiRes
        } else if self.is_lossless() {
            AudioQualityTier::Lossless
        } else {
            AudioQualityTier::Standard
        }
    }

    pub fn quality_badge(&self) -> Option<&'static str> {
        match self.quality_tier() {
            AudioQualityTier::HiRes => Some("HI-RES"),
            AudioQualityTier::Lossless => Some("FLAC / LOSSLESS"),
            AudioQualityTier::Standard => None,
        }
    }

    pub fn tech_summary(&self) -> String {
        let mut parts = Vec::new();
        if !self.format.is_empty() {
            parts.push(self.format.to_ascii_uppercase());
        }
        if self.bit_depth > 0 {
            parts.push(format!("{}-bit", self.bit_depth));
        }
        if self.sample_rate_hz > 0 {
            let khz = self.sample_rate_hz as f64 / 1000.0;
            if (khz - khz.round()).abs() < 0.05 {
                parts.push(format!("{:.0} kHz", khz));
            } else {
                parts.push(format!("{:.1} kHz", khz));
            }
        }
        if self.bitrate_kbps > 0 {
            parts.push(format!("{} kbps", self.bitrate_kbps));
        }
        parts.join(" · ")
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct YoutubeSearchResult {
    #[serde(rename = "videoId")]
    pub video_id: String,
    pub title: String,
    pub artist: String,
    #[serde(rename = "durationSec", default)]
    pub duration_sec: f64,
    #[serde(rename = "thumbnailUrl", default)]
    pub thumbnail_url: Option<String>,
    #[serde(default)]
    pub album: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct YoutubePlayedTrack {
    #[serde(rename = "videoId")]
    pub video_id: String,
    pub title: String,
    pub artist: String,
    #[serde(rename = "durationSec", default)]
    pub duration_sec: f64,
    #[serde(rename = "thumbnailUrl", default)]
    pub thumbnail_url: Option<String>,
    #[serde(default)]
    pub album: String,
    #[serde(rename = "playCount", default = "default_one")]
    pub play_count: u32,
    #[serde(rename = "lastPlayedAtMs", default)]
    pub last_played_at_ms: i64,
}

fn default_one() -> u32 {
    1
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct LocalPlaylist {
    pub id: String,
    pub name: String,
    #[serde(rename = "trackIds", default)]
    pub track_ids: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct YoutubePlaylist {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub tracks: Vec<YoutubeSearchResult>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub enum PlayableItem {
    Local(Song),
    Youtube(YoutubeSearchResult),
}

impl PlayableItem {
    pub fn key(&self) -> String {
        match self {
            PlayableItem::Local(s) => format!("local:{}", s.id),
            PlayableItem::Youtube(y) => format!("yt:{}", y.video_id),
        }
    }

    pub fn title(&self) -> &str {
        match self {
            PlayableItem::Local(s) => &s.title,
            PlayableItem::Youtube(y) => &y.title,
        }
    }

    pub fn artist(&self) -> &str {
        match self {
            PlayableItem::Local(s) => &s.artist,
            PlayableItem::Youtube(y) => &y.artist,
        }
    }

    pub fn album(&self) -> &str {
        match self {
            PlayableItem::Local(s) => &s.album,
            PlayableItem::Youtube(y) => &y.album,
        }
    }

    pub fn duration_sec(&self) -> f64 {
        match self {
            PlayableItem::Local(s) => s.duration_sec,
            PlayableItem::Youtube(y) => y.duration_sec,
        }
    }

    pub fn is_youtube(&self) -> bool {
        matches!(self, PlayableItem::Youtube(_))
    }

    pub fn local_song(&self) -> Option<&Song> {
        match self {
            PlayableItem::Local(s) => Some(s),
            PlayableItem::Youtube(_) => None,
        }
    }

    pub fn yt_track(&self) -> Option<&YoutubeSearchResult> {
        match self {
            PlayableItem::Youtube(y) => Some(y),
            PlayableItem::Local(_) => None,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum RepeatMode {
    Off,
    All,
    One,
}

impl RepeatMode {
    pub fn cycle(self) -> Self {
        match self {
            RepeatMode::Off => RepeatMode::All,
            RepeatMode::All => RepeatMode::One,
            RepeatMode::One => RepeatMode::Off,
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            RepeatMode::Off => "Sin repetir",
            RepeatMode::All => "Repetir lista",
            RepeatMode::One => "Repetir una",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum LibrarySortOrder {
    Alphabetical,
    Recent,
}

impl LibrarySortOrder {
    pub fn to_storage(self) -> &'static str {
        match self {
            LibrarySortOrder::Alphabetical => "ALPHA",
            LibrarySortOrder::Recent => "RECENT",
        }
    }

    pub fn from_storage(raw: &str) -> Self {
        if raw.eq_ignore_ascii_case("RECENT") {
            LibrarySortOrder::Recent
        } else {
            LibrarySortOrder::Alphabetical
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct LyricLine {
    pub time_sec: Option<f64>,
    pub text: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct LyricsResult {
    pub track_name: String,
    pub artist_name: String,
    pub synced: bool,
    pub lines: Vec<LyricLine>,
    pub source: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct FeedbackEntry {
    pub id: String,
    pub category: String,
    pub rating: i32,
    pub message: String,
    #[serde(rename = "includeDiagnostics", default)]
    pub include_diagnostics: bool,
    #[serde(rename = "appVersion", default)]
    pub app_version: String,
    #[serde(rename = "deviceInfo", default)]
    pub device_info: String,
    #[serde(rename = "createdAtMs", default)]
    pub created_at_ms: i64,
    #[serde(default)]
    pub sent: bool,
    #[serde(rename = "ticketId", default)]
    pub ticket_id: Option<String>,
    #[serde(rename = "contactEmail", default)]
    pub contact_email: String,
    #[serde(rename = "contextSummary", default)]
    pub context_summary: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct FirebaseSession {
    pub email: String,
    pub uid: String,
    pub id_token: String,
    pub refresh_token: String,
    pub display_name: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct AppStateData {
    pub music_folders: Vec<PathBuf>,
    pub theme_key: String,
    pub sort_order: LibrarySortOrder,
    pub hide_youtube_recents: bool,
    pub volume: f32,
    pub repeat_mode: RepeatMode,
    pub shuffle: bool,
    pub local_favorite_ids: Vec<String>,
    pub youtube_favorites: Vec<YoutubeSearchResult>,
    pub local_playlists: Vec<LocalPlaylist>,
    pub youtube_playlists: Vec<YoutubePlaylist>,
    pub youtube_last_query: String,
    pub youtube_last_results: Vec<YoutubeSearchResult>,
    pub youtube_recents: Vec<YoutubeSearchResult>,
    pub youtube_play_history: Vec<YoutubePlayedTrack>,
    pub local_play_counts: HashMap<String, u32>,
    pub lyrics_offsets_ms: HashMap<String, i64>,
    pub feedback_entries: Vec<FeedbackEntry>,
    pub last_backup_at_ms: i64,
}

pub fn format_duration(sec: f64) -> String {
    if !sec.is_finite() || sec <= 0.0 {
        return "00:00".to_string();
    }
    let total = sec.round() as u64;
    let hours = total / 3600;
    let mins = (total % 3600) / 60;
    let secs = total % 60;
    if hours > 0 {
        format!("{hours}:{mins:02}:{secs:02}")
    } else {
        format!("{mins:02}:{secs:02}")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_song(format: &str, sample_rate_hz: u32, bit_depth: u16) -> Song {
        Song {
            id: "1".to_string(),
            title: "Test".to_string(),
            artist: "Artist".to_string(),
            album: "Album".to_string(),
            path: PathBuf::from("test.flac"),
            duration_sec: 185.0,
            format: format.to_string(),
            sample_rate_hz,
            bit_depth,
            bitrate_kbps: 1411,
            channels: 2,
            file_size_bytes: 1024,
            modified_ms: 0,
        }
    }

    #[test]
    fn audio_quality_classification_matches_android_rules() {
        let hi_res = sample_song("FLAC", 96_000, 24);
        assert!(hi_res.is_lossless());
        assert!(hi_res.is_hi_res());
        assert_eq!(hi_res.quality_tier(), AudioQualityTier::HiRes);

        let cd_flac = sample_song("FLAC", 44_100, 16);
        assert!(cd_flac.is_lossless());
        assert!(!cd_flac.is_hi_res());
        assert_eq!(cd_flac.quality_tier(), AudioQualityTier::Lossless);

        let wav_24 = sample_song("WAV", 48_000, 24);
        assert!(wav_24.is_hi_res());

        let mp3 = sample_song("MP3", 48_000, 16);
        assert!(!mp3.is_lossless());
        assert!(!mp3.is_hi_res());
        assert_eq!(mp3.quality_tier(), AudioQualityTier::Standard);
    }

    #[test]
    fn format_duration_formats_cleanly() {
        assert_eq!(format_duration(0.0), "00:00");
        assert_eq!(format_duration(125.0), "02:05");
        assert_eq!(format_duration(3661.0), "1:01:01");
    }
}
