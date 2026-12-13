use crate::models::{
    AppStateData, FeedbackEntry, FirebaseSession, LibrarySortOrder, LocalPlaylist, LyricsResult,
    RepeatMode, Song, YoutubePlayedTrack, YoutubePlaylist, YoutubeSearchResult,
};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};

pub struct StoragePaths {
    pub root: PathBuf,
    pub settings_file: PathBuf,
    pub library_cache_file: PathBuf,
    pub auth_file: PathBuf,
    pub lyrics_dir: PathBuf,
    pub stream_cache_dir: PathBuf,
    pub thumbs_dir: PathBuf,
}

impl StoragePaths {
    pub fn resolve() -> Self {
        let base = dirs::data_local_dir().unwrap_or_else(|| PathBuf::from("."));
        Self::from_root(base.join("GurruMusicDesktop"))
    }

    pub fn from_root(root: PathBuf) -> Self {
        let lyrics_dir = root.join("lyrics");
        let stream_cache_dir = root.join("stream_cache");
        let thumbs_dir = root.join("thumbs");
        let _ = fs::create_dir_all(&root);
        let _ = fs::create_dir_all(&lyrics_dir);
        let _ = fs::create_dir_all(&stream_cache_dir);
        let _ = fs::create_dir_all(&thumbs_dir);
        Self {
            settings_file: root.join("settings.json"),
            library_cache_file: root.join("library_cache.json"),
            auth_file: root.join("auth_session.json"),
            root,
            lyrics_dir,
            stream_cache_dir,
            thumbs_dir,
        }
    }

    pub fn default_music_folders() -> Vec<PathBuf> {
        let mut folders = Vec::new();
        if let Some(music_dir) = dirs::audio_dir() {
            if music_dir.exists() {
                folders.push(music_dir);
            }
        }
        if let Some(download_dir) = dirs::download_dir() {
            if download_dir.exists() && !folders.contains(&download_dir) {
                // Solo agregamos Música por defecto para no llenar Descargas si tiene otros archivos;
                // si no existe carpeta de Música usamos Descargas como respaldo.
                if folders.is_empty() {
                    folders.push(download_dir);
                }
            }
        }
        folders
    }
}

pub fn default_app_state() -> AppStateData {
    AppStateData {
        music_folders: StoragePaths::default_music_folders(),
        theme_key: "clasico:azul".to_string(),
        sort_order: LibrarySortOrder::Alphabetical,
        hide_youtube_recents: false,
        volume: 0.85,
        repeat_mode: RepeatMode::Off,
        shuffle: false,
        local_favorite_ids: Vec::new(),
        youtube_favorites: Vec::new(),
        local_playlists: Vec::new(),
        youtube_playlists: Vec::new(),
        youtube_last_query: String::new(),
        youtube_last_results: Vec::new(),
        youtube_recents: Vec::new(),
        youtube_play_history: Vec::new(),
        local_play_counts: HashMap::new(),
        lyrics_offsets_ms: HashMap::new(),
        feedback_entries: Vec::new(),
        last_backup_at_ms: 0,
    }
}

pub fn load_app_state(paths: &StoragePaths) -> AppStateData {
    if let Ok(raw) = fs::read_to_string(&paths.settings_file) {
        if let Ok(mut parsed) = serde_json::from_str::<AppStateData>(&raw) {
            if parsed.music_folders.is_empty() {
                parsed.music_folders = StoragePaths::default_music_folders();
            }
            parsed.volume = parsed.volume.clamp(0.0, 1.0);
            return parsed;
        }
    }
    default_app_state()
}

pub fn save_app_state(paths: &StoragePaths, state: &AppStateData) {
    if let Ok(json_str) = serde_json::to_string_pretty(state) {
        let _ = fs::write(&paths.settings_file, json_str);
    }
}

pub fn load_cached_library(paths: &StoragePaths) -> Vec<Song> {
    fs::read_to_string(&paths.library_cache_file)
        .ok()
        .and_then(|raw| serde_json::from_str::<Vec<Song>>(&raw).ok())
        .unwrap_or_default()
}

pub fn save_cached_library(paths: &StoragePaths, songs: &[Song]) {
    if let Ok(json_str) = serde_json::to_string(songs) {
        let _ = fs::write(&paths.library_cache_file, json_str);
    }
}

pub fn load_auth_session(paths: &StoragePaths) -> Option<FirebaseSession> {
    fs::read_to_string(&paths.auth_file)
        .ok()
        .and_then(|raw| serde_json::from_str::<FirebaseSession>(&raw).ok())
}

pub fn save_auth_session(paths: &StoragePaths, session: Option<&FirebaseSession>) {
    match session {
        Some(s) => {
            if let Ok(raw) = serde_json::to_string_pretty(s) {
                let _ = fs::write(&paths.auth_file, raw);
            }
        }
        None => {
            let _ = fs::remove_file(&paths.auth_file);
        }
    }
}

pub fn sanitize_cache_key(raw: &str) -> String {
    raw.chars()
        .map(|c| if c.is_ascii_alphanumeric() || c == '-' || c == '_' { c } else { '_' })
        .collect()
}

pub fn load_cached_lyrics(paths: &StoragePaths, key: &str) -> Option<LyricsResult> {
    let path = paths.lyrics_dir.join(format!("{}.json", sanitize_cache_key(key)));
    fs::read_to_string(path)
        .ok()
        .and_then(|raw| serde_json::from_str::<LyricsResult>(&raw).ok())
}

pub fn save_cached_lyrics(paths: &StoragePaths, key: &str, result: &LyricsResult) {
    let path = paths.lyrics_dir.join(format!("{}.json", sanitize_cache_key(key)));
    if let Ok(raw) = serde_json::to_string(result) {
        let _ = fs::write(path, raw);
    }
}

pub fn now_millis() -> i64 {
    chrono::Utc::now().timestamp_millis()
}

pub fn build_android_backup_json(state: &AppStateData, app_version: &str) -> String {
    let exported_at_ms = now_millis();
    let root = json!({
        "app": "gurru-music",
        "schemaVersion": 1,
        "exportedAtMs": exported_at_ms,
        "appVersion": app_version,
        "settings": {
            "themeName": state.theme_key,
            "librarySortOrder": state.sort_order.to_storage(),
            "hideYoutubeRecents": state.hide_youtube_recents,
        },
        "youtube": {
            "lastQuery": state.youtube_last_query,
            "lastResults": state.youtube_last_results,
            "recents": state.youtube_recents,
            "playHistory": state.youtube_play_history,
        },
        "favorites": {
            "localIds": state.local_favorite_ids,
            "youtube": state.youtube_favorites,
        },
        "playlists": {
            "local": state.local_playlists,
            "youtube": state.youtube_playlists,
        },
        "localPlayCounts": state.local_play_counts,
        "feedback": state.feedback_entries,
        "lyricsOffsets": state.lyrics_offsets_ms,
    });
    serde_json::to_string_pretty(&root).unwrap_or_else(|_| "{}".to_string())
}

pub fn apply_android_backup_json(state: &mut AppStateData, raw_json: &str) -> Result<i64, String> {
    let root: Value = serde_json::from_str(raw_json)
        .map_err(|_| "El respaldo no contiene JSON válido de Gurru Music.".to_string())?;

    let app_id = root.get("app").and_then(|v| v.as_str()).unwrap_or("");
    let schema_ver = root.get("schemaVersion").and_then(|v| v.as_i64()).unwrap_or(0);
    if app_id != "gurru-music" || schema_ver < 1 {
        return Err("El archivo o documento no corresponde a un respaldo válido de Gurru Music.".to_string());
    }

    if let Some(settings) = root.get("settings") {
        if let Some(theme) = settings.get("themeName").and_then(|v| v.as_str()) {
            if !theme.trim().is_empty() {
                state.theme_key = theme.trim().to_string();
            }
        }
        if let Some(sort) = settings.get("librarySortOrder").and_then(|v| v.as_str()) {
            state.sort_order = LibrarySortOrder::from_storage(sort);
        }
        if let Some(hide) = settings.get("hideYoutubeRecents").and_then(|v| v.as_bool()) {
            state.hide_youtube_recents = hide;
        }
    }

    if let Some(yt) = root.get("youtube") {
        if let Some(q) = yt.get("lastQuery").and_then(|v| v.as_str()) {
            state.youtube_last_query = q.to_string();
        }
        if let Some(arr) = yt.get("lastResults") {
            if let Ok(items) = serde_json::from_value::<Vec<YoutubeSearchResult>>(arr.clone()) {
                state.youtube_last_results = items;
            }
        }
        if let Some(arr) = yt.get("recents") {
            if let Ok(items) = serde_json::from_value::<Vec<YoutubeSearchResult>>(arr.clone()) {
                state.youtube_recents = items;
            }
        }
        if let Some(arr) = yt.get("playHistory") {
            if let Ok(items) = serde_json::from_value::<Vec<YoutubePlayedTrack>>(arr.clone()) {
                state.youtube_play_history = items;
            }
        }
    }

    if let Some(fav) = root.get("favorites") {
        if let Some(arr) = fav.get("localIds") {
            if let Ok(items) = serde_json::from_value::<Vec<String>>(arr.clone()) {
                state.local_favorite_ids = items;
            }
        }
        if let Some(arr) = fav.get("youtube") {
            if let Ok(items) = serde_json::from_value::<Vec<YoutubeSearchResult>>(arr.clone()) {
                state.youtube_favorites = items;
            }
        }
    }

    if let Some(pl) = root.get("playlists") {
        if let Some(arr) = pl.get("local") {
            if let Ok(items) = serde_json::from_value::<Vec<LocalPlaylist>>(arr.clone()) {
                state.local_playlists = items;
            }
        }
        if let Some(arr) = pl.get("youtube") {
            if let Ok(items) = serde_json::from_value::<Vec<YoutubePlaylist>>(arr.clone()) {
                state.youtube_playlists = items;
            }
        }
    }

    if let Some(counts) = root.get("localPlayCounts") {
        if let Ok(map) = serde_json::from_value::<HashMap<String, u32>>(counts.clone()) {
            state.local_play_counts = map;
        }
    }

    if let Some(offsets) = root.get("lyricsOffsets") {
        if let Ok(map) = serde_json::from_value::<HashMap<String, i64>>(offsets.clone()) {
            state.lyrics_offsets_ms = map;
        }
    }

    if let Some(fb) = root.get("feedback") {
        if let Ok(items) = serde_json::from_value::<Vec<FeedbackEntry>>(fb.clone()) {
            state.feedback_entries = items;
        }
    }

    let exported = root
        .get("exportedAtMs")
        .and_then(|v| v.as_i64())
        .unwrap_or_else(now_millis);
    state.last_backup_at_ms = exported;
    Ok(exported)
}

pub fn stream_cache_path(paths: &StoragePaths, video_id: &str) -> PathBuf {
    paths
        .stream_cache_dir
        .join(format!("{}.m4a", sanitize_cache_key(video_id)))
}

pub fn ensure_default_download_folder(state: &AppStateData) -> PathBuf {
    if let Some(first) = state.music_folders.first() {
        if first.exists() {
            return first.clone();
        }
    }
    dirs::audio_dir()
        .or_else(dirs::download_dir)
        .unwrap_or_else(|| Path::new(".").to_path_buf())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn android_backup_json_roundtrip_and_compat() {
        let mut state = default_app_state();
        state.theme_key = "vinilo:dorado".to_string();
        state.sort_order = LibrarySortOrder::Recent;
        state.hide_youtube_recents = true;
        state.youtube_favorites.push(YoutubeSearchResult {
            video_id: "abc123".to_string(),
            title: "Song A".to_string(),
            artist: "Artist A".to_string(),
            duration_sec: 210.0,
            thumbnail_url: Some("https://img.example/a.jpg".to_string()),
            album: "Album A".to_string(),
        });
        state.youtube_playlists.push(YoutubePlaylist {
            id: "pl1".to_string(),
            name: "Mis favoritas".to_string(),
            tracks: state.youtube_favorites.clone(),
        });
        state.lyrics_offsets_ms.insert("yt:abc123".to_string(), -500);

        let exported = build_android_backup_json(&state, "1.0.0-desktop");
        let mut restored = default_app_state();
        let ts = apply_android_backup_json(&mut restored, &exported).expect("backup parse ok");

        assert!(ts > 0);
        assert_eq!(restored.theme_key, "vinilo:dorado");
        assert_eq!(restored.sort_order, LibrarySortOrder::Recent);
        assert!(restored.hide_youtube_recents);
        assert_eq!(restored.youtube_favorites.len(), 1);
        assert_eq!(restored.youtube_favorites[0].video_id, "abc123");
        assert_eq!(restored.youtube_playlists[0].name, "Mis favoritas");
        assert_eq!(restored.lyrics_offsets_ms.get("yt:abc123"), Some(&-500));
    }
}
