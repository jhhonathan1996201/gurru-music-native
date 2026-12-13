use crate::models::{LibrarySortOrder, Song};
use crate::storage::sanitize_cache_key;
use lofty::file::{AudioFile, TaggedFileExt};
use lofty::probe::Probe;
use lofty::tag::Accessor;
use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::time::UNIX_EPOCH;
use walkdir::WalkDir;

const SUPPORTED_EXTS: &[&str] = &[
    "flac", "wav", "alac", "aiff", "aif", "mp3", "m4a", "aac", "ogg", "opus", "wv", "ape",
];

pub fn is_supported_audio_file(path: &Path) -> bool {
    path.extension()
        .and_then(|e| e.to_str())
        .map(|ext| SUPPORTED_EXTS.contains(&ext.to_ascii_lowercase().as_str()))
        .unwrap_or(false)
}

pub fn make_song_id(path: &Path) -> String {
    let norm = path.to_string_lossy().to_ascii_lowercase();
    let mut hash: u64 = 0xcbf29ce484222325;
    for b in norm.as_bytes() {
        hash ^= *b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    format!("loc_{hash:016x}")
}

pub fn scan_folders(folders: &[PathBuf]) -> Vec<Song> {
    let mut seen_paths = HashSet::new();
    let mut songs = Vec::new();

    for folder in folders {
        if !folder.exists() {
            continue;
        }
        for entry in WalkDir::new(folder)
            .follow_links(false)
            .into_iter()
            .filter_map(Result::ok)
        {
            if !entry.file_type().is_file() {
                continue;
            }
            let path = entry.path();
            if !is_supported_audio_file(path) {
                continue;
            }
            let canonical = fs_canonical_or_owned(path);
            if !seen_paths.insert(canonical.clone()) {
                continue;
            }
            if let Some(song) = read_song_metadata(&canonical) {
                songs.push(song);
            }
        }
    }

    sort_songs(&mut songs, LibrarySortOrder::Alphabetical);
    songs
}

pub fn sort_songs(songs: &mut [Song], order: LibrarySortOrder) {
    match order {
        LibrarySortOrder::Alphabetical => {
            songs.sort_by(|a, b| {
                a.title
                    .to_ascii_lowercase()
                    .cmp(&b.title.to_ascii_lowercase())
                    .then_with(|| a.artist.to_ascii_lowercase().cmp(&b.artist.to_ascii_lowercase()))
            });
        }
        LibrarySortOrder::Recent => {
            songs.sort_by(|a, b| {
                b.modified_ms
                    .cmp(&a.modified_ms)
                    .then_with(|| a.title.to_ascii_lowercase().cmp(&b.title.to_ascii_lowercase()))
            });
        }
    }
}

fn fs_canonical_or_owned(path: &Path) -> PathBuf {
    std::fs::canonicalize(path).unwrap_or_else(|_| path.to_path_buf())
}

pub fn read_song_metadata(path: &Path) -> Option<Song> {
    let meta = std::fs::metadata(path).ok()?;
    let modified_ms = meta
        .modified()
        .ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0);
    let file_size_bytes = meta.len();

    let ext = path
        .extension()
        .and_then(|e| e.to_str())
        .unwrap_or("")
        .to_ascii_uppercase();

    let fallback_title = path
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("Sin título")
        .to_string();

    let mut title = fallback_title;
    let mut artist = "Artista desconocido".to_string();
    let mut album = String::new();
    let mut duration_sec = 0.0;
    let mut sample_rate_hz = 0u32;
    let mut bit_depth = 0u16;
    let mut bitrate_kbps = 0u32;
    let mut channels = 0u16;

    if let Ok(probe) = Probe::open(path) {
        if let Ok(tagged) = probe.read() {
            let props = tagged.properties();
            duration_sec = props.duration().as_secs_f64();
            sample_rate_hz = props.sample_rate().unwrap_or(0);
            bit_depth = props.bit_depth().unwrap_or(0) as u16;
            bitrate_kbps = props.audio_bitrate().unwrap_or(0);
            channels = props.channels().unwrap_or(0) as u16;

            if let Some(tag) = tagged.primary_tag().or_else(|| tagged.first_tag()) {
                if let Some(t) = tag.title() {
                    let trimmed = t.trim();
                    if !trimmed.is_empty() {
                        title = trimmed.to_string();
                    }
                }
                if let Some(a) = tag.artist() {
                    let trimmed = a.trim();
                    if !trimmed.is_empty() {
                        artist = trimmed.to_string();
                    }
                }
                if let Some(al) = tag.album() {
                    let trimmed = al.trim();
                    if !trimmed.is_empty() {
                        album = trimmed.to_string();
                    }
                }
            }
        }
    }

    if bitrate_kbps == 0 && duration_sec > 1.0 && file_size_bytes > 0 {
        bitrate_kbps = (((file_size_bytes as f64) * 8.0) / duration_sec / 1000.0).round() as u32;
    }

    Some(Song {
        id: make_song_id(path),
        title,
        artist,
        album,
        path: path.to_path_buf(),
        duration_sec,
        format: if ext == "AIF" {
            "AIFF".to_string()
        } else {
            ext
        },
        sample_rate_hz,
        bit_depth,
        bitrate_kbps,
        channels,
        file_size_bytes,
        modified_ms,
    })
}

pub fn extract_embedded_cover(path: &Path) -> Option<Vec<u8>> {
    let tagged = Probe::open(path).ok()?.read().ok()?;
    let tag = tagged.primary_tag().or_else(|| tagged.first_tag())?;
    tag.pictures().first().map(|p| p.data().to_vec())
}

pub fn local_cover_cache_key(song: &Song) -> String {
    format!("local_{}", sanitize_cache_key(&song.id))
}
