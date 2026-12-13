use crate::models::YoutubeSearchResult;
use crate::storage::{stream_cache_path, StoragePaths};
use reqwest::blocking::Client;
use serde_json::{json, Value};
use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::time::Duration;

const YT_SEARCH_URL: &str = "https://music.youtube.com/youtubei/v1/search";
const YT_NEXT_URL: &str = "https://music.youtube.com/youtubei/v1/next";
const YT_PLAYER_URL: &str = "https://www.youtube.com/youtubei/v1/player";

const UA_WEB: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36";
const UA_VISIONOS: &str = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15";
const UA_ANDROID_VR: &str = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip";
const UA_IOS: &str = "com.google.ios.youtube/19.29.1 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X;)";

#[derive(Debug, Clone)]
pub struct ResolvedStream {
    pub url: String,
    pub user_agent: String,
    pub mime_type: String,
}

fn http_client(timeout_sec: u64) -> Result<Client, String> {
    Client::builder()
        .timeout(Duration::from_secs(timeout_sec))
        .build()
        .map_err(|e| format!("Error creando cliente HTTP: {e}"))
}

pub fn search_songs(query: &str) -> Result<Vec<YoutubeSearchResult>, String> {
    let trimmed = query.trim();
    if trimmed.is_empty() {
        return Ok(Vec::new());
    }

    let client = http_client(20)?;
    let body = json!({
        "context": {
            "client": {
                "clientName": "WEB_REMIX",
                "clientVersion": "1.20241104.01.00",
                "hl": "es",
                "gl": "US"
            }
        },
        "query": trimmed,
        "params": "Eg-KAQwIARAAGAAgACgAMABqChAEEAMQCRAFEAo%3D"
    });

    let resp = client
        .post(YT_SEARCH_URL)
        .header("User-Agent", UA_WEB)
        .header("Origin", "https://music.youtube.com")
        .header("Referer", "https://music.youtube.com/")
        .json(&body)
        .send()
        .map_err(|e| format!("Error buscando en YouTube Music: {e}"))?;

    if !resp.status().is_success() {
        return Err(format!("YouTube Music respondió HTTP {}", resp.status()));
    }

    let root: Value = resp
        .json()
        .map_err(|e| format!("Respuesta inválida de YouTube Music: {e}"))?;

    let mut out = Vec::new();
    collect_responsive_items(&root, &mut out);

    // Dedup conservando orden
    let mut seen = std::collections::HashSet::new();
    out.retain(|r| !r.video_id.is_empty() && seen.insert(r.video_id.clone()));
    Ok(out)
}

fn collect_responsive_items(val: &Value, out: &mut Vec<YoutubeSearchResult>) {
    match val {
        Value::Object(map) => {
            if let Some(renderer) = map.get("musicResponsiveListItemRenderer") {
                if let Some(item) = parse_responsive_renderer(renderer) {
                    out.push(item);
                    return;
                }
            }
            for (_, v) in map {
                collect_responsive_items(v, out);
            }
        }
        Value::Array(arr) => {
            for item in arr {
                collect_responsive_items(item, out);
            }
        }
        _ => {}
    }
}

fn parse_responsive_renderer(renderer: &Value) -> Option<YoutubeSearchResult> {
    let video_id = renderer
        .pointer("/playlistItemData/videoId")
        .or_else(|| renderer.pointer("/overlay/musicItemThumbnailOverlayRenderer/content/musicPlayButtonRenderer/playNavigationEndpoint/watchEndpoint/videoId"))
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())?
        .to_string();

    let flex = renderer.get("flexColumns")?.as_array()?;
    let col0_runs = flex
        .first()?
        .pointer("/musicResponsiveListItemFlexColumnRenderer/text/runs")
        .and_then(|v| v.as_array())?;
    let title = runs_to_text(col0_runs);
    if title.is_empty() {
        return None;
    }

    let col1_runs = flex
        .get(1)
        .and_then(|c| c.pointer("/musicResponsiveListItemFlexColumnRenderer/text/runs"))
        .and_then(|v| v.as_array())
        .cloned()
        .unwrap_or_default();

    let mut artist = String::new();
    let mut album = String::new();
    let mut duration_sec = 0.0;

    let parts = split_runs_by_bullet(&col1_runs);
    for part in parts {
        let lower = part.to_ascii_lowercase();
        if lower == "song" || lower == "canción" || lower == "video" {
            continue;
        }
        if let Some(sec) = parse_mmss(&part) {
            duration_sec = sec;
        } else if artist.is_empty() {
            artist = part;
        } else if album.is_empty() && !part.ends_with("plays") && !part.ends_with("reproducciones") {
            album = part;
        }
    }
    if artist.is_empty() {
        artist = "YouTube Music".to_string();
    }

    let thumbnail_url = extract_best_thumbnail(
        renderer.pointer("/thumbnail/musicThumbnailRenderer/thumbnail/thumbnails"),
    );

    Some(YoutubeSearchResult {
        video_id,
        title,
        artist,
        duration_sec,
        thumbnail_url,
        album,
    })
}

fn runs_to_text(runs: &[Value]) -> String {
    runs.iter()
        .filter_map(|r| r.get("text").and_then(|t| t.as_str()))
        .collect::<Vec<_>>()
        .join("")
        .trim()
        .to_string()
}

fn split_runs_by_bullet(runs: &[Value]) -> Vec<String> {
    let mut out = Vec::new();
    let mut current = String::new();
    for r in runs {
        if let Some(txt) = r.get("text").and_then(|t| t.as_str()) {
            let trimmed = txt.trim();
            if trimmed == "•" || trimmed == "·" || trimmed == "|" {
                if !current.trim().is_empty() {
                    out.push(current.trim().to_string());
                    current.clear();
                }
            } else {
                current.push_str(txt);
            }
        }
    }
    if !current.trim().is_empty() {
        out.push(current.trim().to_string());
    }
    out
}

pub fn parse_mmss(raw: &str) -> Option<f64> {
    let s = raw.trim();
    if s.is_empty() || !s.contains(':') {
        return None;
    }
    let parts: Vec<&str> = s.split(':').collect();
    match parts.as_slice() {
        [m, sec] => {
            let mv: f64 = m.trim().parse().ok()?;
            let sv: f64 = sec.trim().parse().ok()?;
            Some(mv * 60.0 + sv)
        }
        [h, m, sec] => {
            let hv: f64 = h.trim().parse().ok()?;
            let mv: f64 = m.trim().parse().ok()?;
            let sv: f64 = sec.trim().parse().ok()?;
            Some(hv * 3600.0 + mv * 60.0 + sv)
        }
        _ => None,
    }
}

fn extract_best_thumbnail(val: Option<&Value>) -> Option<String> {
    let arr = val?.as_array()?;
    arr.iter()
        .filter_map(|t| t.get("url").and_then(|u| u.as_str()))
        .last()
        .map(|s| s.to_string())
}

pub fn get_related_radio(
    video_id: &str,
    fallback_artist: &str,
    fallback_title: &str,
) -> Vec<YoutubeSearchResult> {
    if video_id.trim().is_empty() {
        return Vec::new();
    }
    for playlist_id in [format!("RDAMVM{video_id}"), format!("RD{video_id}")] {
        if let Ok(items) = fetch_radio_playlist(video_id, &playlist_id) {
            if !items.is_empty() {
                return items;
            }
        }
    }
    let query = if !fallback_artist.trim().is_empty() {
        fallback_artist.trim()
    } else {
        fallback_title.trim()
    };
    if !query.is_empty() {
        if let Ok(mut items) = search_songs(query) {
            items.retain(|i| i.video_id != video_id);
            return items;
        }
    }
    Vec::new()
}

fn fetch_radio_playlist(
    video_id: &str,
    playlist_id: &str,
) -> Result<Vec<YoutubeSearchResult>, String> {
    let client = http_client(18)?;
    let body = json!({
        "context": {
            "client": {
                "clientName": "WEB_REMIX",
                "clientVersion": "1.20241104.01.00",
                "hl": "es",
                "gl": "US"
            }
        },
        "videoId": video_id,
        "playlistId": playlist_id,
        "isAudioOnly": true
    });

    let root: Value = client
        .post(YT_NEXT_URL)
        .header("User-Agent", UA_WEB)
        .header("Origin", "https://music.youtube.com")
        .header("Referer", "https://music.youtube.com/")
        .json(&body)
        .send()
        .map_err(|e| format!("Radio error: {e}"))?
        .json()
        .map_err(|e| format!("Radio JSON error: {e}"))?;

    let queue = root
        .pointer("/contents/singleColumnMusicWatchNextResultsRenderer/tabbedRenderer/watchNextTabbedResultsRenderer/tabs/0/tabRenderer/content/musicQueueRenderer/content/playlistPanelRenderer/contents")
        .and_then(|v| v.as_array())
        .ok_or_else(|| "Sin cola de radio".to_string())?;

    let mut results = Vec::new();
    let mut seen = std::collections::HashSet::new();
    for entry in queue {
        let item = entry
            .get("playlistPanelVideoRenderer")
            .or_else(|| entry.pointer("/playlistPanelVideoWrapperRenderer/primaryRenderer/playlistPanelVideoRenderer"));
        let Some(item) = item else { continue };
        let Some(id) = item.get("videoId").and_then(|v| v.as_str()) else {
            continue;
        };
        if id.is_empty() || id == video_id || !seen.insert(id.to_string()) {
            continue;
        }
        let title = item
            .pointer("/title/runs/0/text")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        if title.is_empty() {
            continue;
        }
        let artist = item
            .pointer("/longBylineText/runs/0/text")
            .or_else(|| item.pointer("/shortBylineText/runs/0/text"))
            .and_then(|v| v.as_str())
            .unwrap_or("YouTube Music")
            .to_string();
        let dur_txt = item
            .pointer("/lengthText/runs/0/text")
            .and_then(|v| v.as_str())
            .unwrap_or("");
        let duration_sec = parse_mmss(dur_txt).unwrap_or(0.0);
        let thumbnail_url = extract_best_thumbnail(item.pointer("/thumbnail/thumbnails"));

        results.push(YoutubeSearchResult {
            video_id: id.to_string(),
            title,
            artist,
            duration_sec,
            thumbnail_url,
            album: String::new(),
        });
    }
    Ok(results)
}

pub fn resolve_audio_stream(video_id: &str) -> Result<ResolvedStream, String> {
    let attempts = [
        (
            "VISIONOS",
            "1.02",
            "101",
            UA_VISIONOS,
            json!({
                "clientName": "VISIONOS",
                "clientVersion": "1.02",
                "hl": "es",
                "gl": "US"
            }),
        ),
        (
            "ANDROID_VR",
            "1.61.48",
            "28",
            UA_ANDROID_VR,
            json!({
                "clientName": "ANDROID_VR",
                "clientVersion": "1.61.48",
                "androidSdkVersion": 32,
                "hl": "es",
                "gl": "US"
            }),
        ),
        (
            "IOS",
            "19.29.1",
            "5",
            UA_IOS,
            json!({
                "clientName": "IOS",
                "clientVersion": "19.29.1",
                "hl": "es",
                "gl": "US"
            }),
        ),
    ];

    let client = http_client(18)?;
    let mut last_err = String::from("No se encontró formato de audio reproducible.");

    for (name, _ver, client_id, ua, client_obj) in attempts {
        let body = json!({
            "context": {
                "client": client_obj
            },
            "videoId": video_id,
            "contentCheckOk": true,
            "racyCheckOk": true
        });

        let resp = match client
            .post(YT_PLAYER_URL)
            .header("User-Agent", ua)
            .header("X-YouTube-Client-Name", client_id)
            .header("Origin", "https://www.youtube.com")
            .json(&body)
            .send()
        {
            Ok(r) => r,
            Err(e) => {
                last_err = format!("{name}: {e}");
                continue;
            }
        };

        let root: Value = match resp.json() {
            Ok(v) => v,
            Err(e) => {
                last_err = format!("{name} JSON: {e}");
                continue;
            }
        };

        if let Some(stream) = pick_best_audio_format(&root, ua) {
            return Ok(stream);
        }
        if let Some(reason) = root
            .pointer("/playabilityStatus/reason")
            .and_then(|v| v.as_str())
        {
            last_err = format!("{name}: {reason}");
        }
    }

    Err(last_err)
}

fn pick_best_audio_format(root: &Value, ua: &str) -> Option<ResolvedStream> {
    let adaptive = root
        .pointer("/streamingData/adaptiveFormats")
        .and_then(|v| v.as_array())
        .cloned()
        .unwrap_or_default();
    let muxed = root
        .pointer("/streamingData/formats")
        .and_then(|v| v.as_array())
        .cloned()
        .unwrap_or_default();

    let mut best_mp4: Option<(u64, String, String)> = None;
    let mut best_other_audio: Option<(u64, String, String)> = None;
    let mut fallback_muxed: Option<(u64, String, String)> = None;

    for fmt in adaptive.iter().chain(muxed.iter()) {
        let Some(url) = fmt.get("url").and_then(|v| v.as_str()) else {
            continue;
        };
        if url.is_empty() {
            continue;
        }
        let mime = fmt
            .get("mimeType")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string();
        let bitrate = fmt.get("bitrate").and_then(|v| v.as_u64()).unwrap_or(0);

        if mime.starts_with("audio/mp4") {
            if best_mp4.as_ref().map(|b| bitrate > b.0).unwrap_or(true) {
                best_mp4 = Some((bitrate, url.to_string(), mime));
            }
        } else if mime.starts_with("audio/") {
            if best_other_audio
                .as_ref()
                .map(|b| bitrate > b.0)
                .unwrap_or(true)
            {
                best_other_audio = Some((bitrate, url.to_string(), mime));
            }
        } else if mime.starts_with("video/mp4") {
            if fallback_muxed
                .as_ref()
                .map(|b| bitrate > b.0)
                .unwrap_or(true)
            {
                fallback_muxed = Some((bitrate, url.to_string(), mime));
            }
        }
    }

    best_mp4
        .or(best_other_audio)
        .or(fallback_muxed)
        .map(|(_, url, mime_type)| ResolvedStream {
            url,
            user_agent: ua.to_string(),
            mime_type,
        })
}

pub fn ensure_cached_audio_file(
    paths: &StoragePaths,
    track: &YoutubeSearchResult,
) -> Result<PathBuf, String> {
    let target = stream_cache_path(paths, &track.video_id);
    if target.exists() {
        if let Ok(meta) = fs::metadata(&target) {
            if meta.len() > 16_384 {
                return Ok(target);
            }
        }
    }

    let resolved = resolve_audio_stream(&track.video_id)?;
    let client = http_client(120)?;
    let mut resp = client
        .get(&resolved.url)
        .header("User-Agent", &resolved.user_agent)
        .header("Referer", "https://www.youtube.com/")
        .send()
        .map_err(|e| format!("Error descargando stream: {e}"))?;

    if !resp.status().is_success() {
        return Err(format!(
            "No se pudo descargar audio (HTTP {})",
            resp.status()
        ));
    }

    let tmp_path = target.with_extension("m4a.part");
    {
        let mut out_file =
            File::create(&tmp_path).map_err(|e| format!("Error creando archivo temporal: {e}"))?;
        let mut buf = [0u8; 32_768];
        loop {
            let n = resp
                .read(&mut buf)
                .map_err(|e| format!("Error leyendo audio en streaming: {e}"))?;
            if n == 0 {
                break;
            }
            out_file
                .write_all(&buf[..n])
                .map_err(|e| format!("Error escribiendo caché: {e}"))?;
        }
        out_file
            .flush()
            .map_err(|e| format!("Error guardando caché: {e}"))?;
    }

    fs::rename(&tmp_path, &target).map_err(|e| format!("Error finalizando caché: {e}"))?;
    Ok(target)
}

pub fn save_track_to_music_folder(
    paths: &StoragePaths,
    track: &YoutubeSearchResult,
    dest_folder: &Path,
) -> Result<PathBuf, String> {
    let cached = ensure_cached_audio_file(paths, track)?;
    fs::create_dir_all(dest_folder)
        .map_err(|e| format!("No se pudo preparar carpeta destino: {e}"))?;

    let raw_name = if track.artist.trim().is_empty() {
        track.title.trim().to_string()
    } else {
        format!("{} - {}", track.artist.trim(), track.title.trim())
    };
    let clean_name: String = raw_name
        .chars()
        .map(|c| match c {
            '<' | '>' | ':' | '"' | '/' | '\\' | '|' | '?' | '*' => '_',
            _ => c,
        })
        .collect();
    let final_name = if clean_name.trim().is_empty() {
        format!("{}.m4a", track.video_id)
    } else {
        format!("{}.m4a", clean_name.trim())
    };
    let dest = dest_folder.join(final_name);
    fs::copy(&cached, &dest).map_err(|e| format!("Error copiando archivo M4A: {e}"))?;
    Ok(dest)
}

pub fn fetch_thumbnail_bytes(url: &str) -> Option<Vec<u8>> {
    let client = http_client(12).ok()?;
    let resp = client.get(url).header("User-Agent", UA_WEB).send().ok()?;
    if !resp.status().is_success() {
        return None;
    }
    resp.bytes().ok().map(|b| b.to_vec())
}
