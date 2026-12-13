use crate::models::{LyricLine, LyricsResult};
use crate::storage::{load_cached_lyrics, save_cached_lyrics, StoragePaths};
use regex::Regex;
use reqwest::blocking::Client;
use serde_json::Value;
use std::sync::OnceLock;
use std::time::Duration;

fn clean_query_text(raw: &str) -> String {
    static BRACKETS_RE: OnceLock<Regex> = OnceLock::new();
    let re = BRACKETS_RE
        .get_or_init(|| Regex::new(r"(?i)(\[[^\]]*\]|\([^)]*(official|video|audio|lyric|hd|4k)[^)]*\))").unwrap());
    let stripped = re.replace_all(raw, " ");
    stripped
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
}

pub fn parse_lrc(lrc: &str) -> Vec<LyricLine> {
    static TAG_RE: OnceLock<Regex> = OnceLock::new();
    let tag_re = TAG_RE.get_or_init(|| Regex::new(r"\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]").unwrap());

    let mut lines = Vec::new();
    for raw_line in lrc.lines() {
        let mut timestamps = Vec::new();
        for cap in tag_re.captures_iter(raw_line) {
            let min: f64 = cap.get(1).and_then(|m| m.as_str().parse().ok()).unwrap_or(0.0);
            let sec: f64 = cap.get(2).and_then(|m| m.as_str().parse().ok()).unwrap_or(0.0);
            let frac_str = cap.get(3).map(|m| m.as_str()).unwrap_or("0");
            let frac_val: f64 = frac_str.parse().unwrap_or(0.0);
            let frac_sec = match frac_str.len() {
                1 => frac_val / 10.0,
                2 => frac_val / 100.0,
                3 => frac_val / 1000.0,
                _ => 0.0,
            };
            timestamps.push(min * 60.0 + sec + frac_sec);
        }
        let text = tag_re.replace_all(raw_line, "").trim().to_string();
        if text.is_empty() {
            continue;
        }
        if timestamps.is_empty() {
            // Ignora cabeceras LRC como [ti:...], [ar:...], [al:...]
            let trimmed = raw_line.trim();
            if !(trimmed.starts_with('[') && trimmed.ends_with(']') && trimmed.contains(':')) {
                lines.push(LyricLine {
                    time_sec: None,
                    text,
                });
            }
        } else {
            for ts in timestamps {
                lines.push(LyricLine {
                    time_sec: Some(ts),
                    text: text.clone(),
                });
            }
        }
    }
    lines.sort_by(|a, b| {
        a.time_sec
            .unwrap_or(f64::MAX)
            .partial_cmp(&b.time_sec.unwrap_or(f64::MAX))
            .unwrap_or(std::cmp::Ordering::Equal)
    });
    lines
}

pub fn parse_plain_lyrics(plain: &str) -> Vec<LyricLine> {
    plain
        .lines()
        .map(str::trim)
        .filter(|l| !l.is_empty())
        .map(|l| LyricLine {
            time_sec: None,
            text: l.to_string(),
        })
        .collect()
}

pub fn fetch_lyrics(
    paths: &StoragePaths,
    cache_key: &str,
    title: &str,
    artist: &str,
    duration_sec: f64,
) -> Result<LyricsResult, String> {
    if let Some(cached) = load_cached_lyrics(paths, cache_key) {
        return Ok(cached);
    }

    let clean_title = clean_query_text(title);
    let clean_artist = clean_query_text(artist);
    let client = Client::builder()
        .timeout(Duration::from_secs(15))
        .build()
        .map_err(|e| format!("Error HTTP letras: {e}"))?;

    let mut get_url = format!(
        "https://lrclib.net/api/get?track_name={}&artist_name={}",
        urlencoding::encode(&clean_title),
        urlencoding::encode(&clean_artist)
    );
    if duration_sec > 1.0 {
        get_url.push_str(&format!("&duration={}", duration_sec.round() as u64));
    }

    if let Ok(resp) = client
        .get(&get_url)
        .header("User-Agent", "GurruMusicDesktop/1.0")
        .send()
    {
        if resp.status().is_success() {
            if let Ok(val) = resp.json::<Value>() {
                if let Some(res) = extract_lrclib_result(&val, title, artist) {
                    save_cached_lyrics(paths, cache_key, &res);
                    return Ok(res);
                }
            }
        }
    }

    let search_q = format!("{clean_artist} {clean_title}").trim().to_string();
    let search_url = format!(
        "https://lrclib.net/api/search?q={}",
        urlencoding::encode(&search_q)
    );
    let resp = client
        .get(&search_url)
        .header("User-Agent", "GurruMusicDesktop/1.0")
        .send()
        .map_err(|e| format!("Error buscando en LRCLIB: {e}"))?;

    if !resp.status().is_success() {
        return Err(format!("LRCLIB respondió HTTP {}", resp.status()));
    }

    let arr = resp
        .json::<Vec<Value>>()
        .map_err(|e| format!("Error leyendo respuesta LRCLIB: {e}"))?;

    for item in arr {
        if let Some(res) = extract_lrclib_result(&item, title, artist) {
            save_cached_lyrics(paths, cache_key, &res);
            return Ok(res);
        }
    }

    Err("No se encontraron letras para esta canción.".to_string())
}

fn extract_lrclib_result(
    val: &Value,
    fallback_title: &str,
    fallback_artist: &str,
) -> Option<LyricsResult> {
    let track_name = val
        .get("trackName")
        .and_then(|v| v.as_str())
        .unwrap_or(fallback_title)
        .to_string();
    let artist_name = val
        .get("artistName")
        .and_then(|v| v.as_str())
        .unwrap_or(fallback_artist)
        .to_string();

    if let Some(synced) = val.get("syncedLyrics").and_then(|v| v.as_str()) {
        let lines = parse_lrc(synced);
        if !lines.is_empty() {
            return Some(LyricsResult {
                track_name,
                artist_name,
                synced: true,
                lines,
                source: "LRCLIB (Sincronizada)".to_string(),
            });
        }
    }
    if let Some(plain) = val.get("plainLyrics").and_then(|v| v.as_str()) {
        let lines = parse_plain_lyrics(plain);
        if !lines.is_empty() {
            return Some(LyricsResult {
                track_name,
                artist_name,
                synced: false,
                lines,
                source: "LRCLIB (Texto plano)".to_string(),
            });
        }
    }
    None
}

pub fn active_lyric_index(lines: &[LyricLine], pos_sec: f64, offset_ms: i64) -> Option<usize> {
    let adjusted = pos_sec + (offset_ms as f64) / 1000.0;
    let mut active = None;
    for (i, line) in lines.iter().enumerate() {
        if let Some(ts) = line.time_sec {
            if ts <= adjusted + 0.08 {
                active = Some(i);
            } else {
                break;
            }
        }
    }
    active
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_synced_lrc_and_finds_active_line() {
        let raw = "[ti:Prueba]\n[00:05.50] Primera línea\n[00:12.25] Segunda línea\n[01:02.000] Tercera";
        let lines = parse_lrc(raw);
        assert_eq!(lines.len(), 3);
        assert_eq!(lines[0].text, "Primera línea");
        assert!((lines[0].time_sec.unwrap() - 5.5).abs() < 0.01);
        assert_eq!(active_lyric_index(&lines, 13.0, 0), Some(1));
        assert_eq!(active_lyric_index(&lines, 13.0, -2000), Some(0));
    }
}
