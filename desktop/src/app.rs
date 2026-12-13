use crate::audio::{AudioEngineHandle, AudioEvent, PlaybackQueue};
use crate::firebase;
use crate::lyrics::{active_lyric_index, fetch_lyrics};
use crate::models::{
    format_duration, AppStateData, AudioQualityTier, FirebaseSession, LibrarySortOrder,
    LocalPlaylist, LyricsResult, PlayableItem, RepeatMode, Song, YoutubePlaylist,
    YoutubeSearchResult,
};
use crate::scanner::{
    extract_embedded_cover, local_cover_cache_key, read_song_metadata, scan_folders, sort_songs,
};
use crate::storage::{
    apply_android_backup_json, build_android_backup_json, ensure_default_download_folder,
    load_app_state, load_auth_session, load_cached_library, now_millis, save_app_state,
    save_auth_session, save_cached_library, StoragePaths,
};
use crate::theme::{apply_egui_visuals, AccentColor, ThemePalette, ThemeSelection, ThemeStyle};
use crate::youtube::{
    ensure_cached_audio_file, fetch_thumbnail_bytes, get_related_radio,
    save_track_to_music_folder, search_songs,
};
use eframe::egui::{
    self, Align, Color32, ColorImage, Key, Layout, Mesh, Pos2, Rect, RichText, Rounding,
    ScrollArea, Sense, Stroke, TextureHandle, TextureOptions, Vec2,
};
use std::collections::{HashMap, HashSet};
use std::path::PathBuf;
use std::sync::mpsc::{self, Receiver, Sender};
use std::thread;
use std::time::{Duration, Instant};

const APP_VERSION: &str = "1.0.0-desktop";

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum NavTab {
    Inicio,
    Biblioteca,
    Reproductor,
    Letras,
    Temas,
    Cuenta,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum LibraryFilter {
    Todas,
    HiResFlac,
    Favoritas,
    Playlist,
}

enum BgEvent {
    LibraryScanned(Vec<Song>),
    YoutubeSearchDone {
        query: String,
        result: Result<Vec<YoutubeSearchResult>, String>,
    },
    YoutubeRadioDone {
        seed_video_id: String,
        items: Vec<YoutubeSearchResult>,
    },
    StreamReady {
        key: String,
        result: Result<PathBuf, String>,
    },
    TrackDownloaded {
        key: String,
        title: String,
        result: Result<Song, String>,
    },
    LyricsLoaded {
        key: String,
        result: Result<LyricsResult, String>,
    },
    CoverDecoded {
        key: String,
        image: Option<ColorImage>,
    },
    AuthFinished {
        result: Result<FirebaseSession, String>,
        notice: String,
    },
    PasswordResetFinished(Result<(), String>),
    BackupUploaded(Result<(Option<FirebaseSession>, i64), String>),
    BackupDownloaded(Result<(Option<FirebaseSession>, String), String>),
}

pub struct GurruDesktopApp {
    paths: StoragePaths,
    state: AppStateData,
    auth: Option<FirebaseSession>,
    theme: ThemeSelection,

    audio: AudioEngineHandle,
    queue: PlaybackQueue,

    active_tab: NavTab,
    library: Vec<Song>,
    library_query: String,
    library_filter: LibraryFilter,
    selected_local_playlist_id: Option<String>,
    selected_yt_playlist_id: Option<String>,
    new_playlist_name: String,

    yt_query_input: String,
    yt_searching: bool,
    yt_status: Option<String>,
    yt_home_subtab: usize, // 0 = Buscar, 1 = Listas YT, 2 = Favoritos YT

    scanning_library: bool,
    loading_stream_key: Option<String>,
    downloading_keys: HashSet<String>,

    is_playing: bool,
    is_paused: bool,
    current_key: Option<String>,
    pos_sec: f64,
    duration_sec: f64,
    scrub_value: Option<f64>,

    lyrics_cache: HashMap<String, Result<LyricsResult, String>>,
    lyrics_loading_key: Option<String>,
    lyrics_auto_scroll: bool,

    covers: HashMap<String, Option<TextureHandle>>,
    cover_inflight: HashSet<String>,
    logo_texture: Option<TextureHandle>,

    vinyl_angle: f32,
    last_frame_time: Instant,
    show_audio_specs_modal: bool,
    show_queue_drawer: bool,

    auth_email_input: String,
    auth_password_input: String,
    auth_register_mode: bool,
    auth_busy: bool,

    status_banner: Option<(String, bool, Instant)>,

    bg_tx: Sender<BgEvent>,
    bg_rx: Receiver<BgEvent>,
}

impl GurruDesktopApp {
    pub fn new(cc: &eframe::CreationContext<'_>, logo_bytes: &'static [u8]) -> Self {
        let paths = StoragePaths::resolve();
        let state = load_app_state(&paths);
        let auth = load_auth_session(&paths);
        let theme = ThemeSelection::from_storage(&state.theme_key);
        let mut library = load_cached_library(&paths);
        sort_songs(&mut library, state.sort_order);

        let logo_texture = decode_color_image(logo_bytes).map(|img| {
            cc.egui_ctx
                .load_texture("gurru_logo", img, TextureOptions::LINEAR)
        });

        let palette = theme.palette();
        apply_egui_visuals(&cc.egui_ctx, &palette);

        let audio = AudioEngineHandle::spawn();
        let mut queue = PlaybackQueue::default();
        queue.shuffle = state.shuffle;
        queue.repeat_mode = state.repeat_mode;

        let (bg_tx, bg_rx) = mpsc::channel();
        let yt_query_input = state.youtube_last_query.clone();

        let mut app = Self {
            paths,
            state,
            auth,
            theme,
            audio,
            queue,
            active_tab: NavTab::Inicio,
            library,
            library_query: String::new(),
            library_filter: LibraryFilter::Todas,
            selected_local_playlist_id: None,
            selected_yt_playlist_id: None,
            new_playlist_name: String::new(),
            yt_query_input,
            yt_searching: false,
            yt_status: None,
            yt_home_subtab: 0,
            scanning_library: false,
            loading_stream_key: None,
            downloading_keys: HashSet::new(),
            is_playing: false,
            is_paused: false,
            current_key: None,
            pos_sec: 0.0,
            duration_sec: 0.0,
            scrub_value: None,
            lyrics_cache: HashMap::new(),
            lyrics_loading_key: None,
            lyrics_auto_scroll: true,
            covers: HashMap::new(),
            cover_inflight: HashSet::new(),
            logo_texture,
            vinyl_angle: 0.0,
            last_frame_time: Instant::now(),
            show_audio_specs_modal: false,
            show_queue_drawer: false,
            auth_email_input: String::new(),
            auth_password_input: String::new(),
            auth_register_mode: false,
            auth_busy: false,
            status_banner: None,
            bg_tx,
            bg_rx,
        };

        app.trigger_library_scan();
        app
    }

    fn set_banner(&mut self, msg: impl Into<String>, is_error: bool) {
        self.status_banner = Some((msg.into(), is_error, Instant::now()));
    }

    fn persist_state(&mut self) {
        self.state.theme_key = self.theme.storage_key();
        self.state.repeat_mode = self.queue.repeat_mode;
        self.state.shuffle = self.queue.shuffle;
        save_app_state(&self.paths, &self.state);
    }

    fn trigger_library_scan(&mut self) {
        if self.scanning_library {
            return;
        }
        self.scanning_library = true;
        let folders = self.state.music_folders.clone();
        let sort_order = self.state.sort_order;
        let tx = self.bg_tx.clone();
        thread::spawn(move || {
            let mut songs = scan_folders(&folders);
            sort_songs(&mut songs, sort_order);
            let _ = tx.send(BgEvent::LibraryScanned(songs));
        });
    }

    fn start_youtube_search(&mut self, query: String) {
        let trimmed = query.trim().to_string();
        if trimmed.is_empty() {
            return;
        }
        self.yt_query_input = trimmed.clone();
        self.state.youtube_last_query = trimmed.clone();
        self.persist_state();
        self.yt_searching = true;
        self.yt_status = Some(format!("Buscando \"{trimmed}\" en YouTube Music..."));
        let tx = self.bg_tx.clone();
        thread::spawn(move || {
            let res = search_songs(&trimmed);
            let _ = tx.send(BgEvent::YoutubeSearchDone {
                query: trimmed,
                result: res,
            });
        });
    }

    fn play_queue(&mut self, items: Vec<PlayableItem>, start_index: usize) {
        if items.is_empty() {
            return;
        }
        let shuffle = self.queue.shuffle;
        self.queue.set_queue(items, start_index, shuffle);
        self.play_current_queue_item();
    }

    fn play_current_queue_item(&mut self) {
        let Some(item) = self.queue.current().cloned() else {
            return;
        };
        let key = item.key();
        self.current_key = Some(key.clone());
        self.pos_sec = 0.0;
        self.duration_sec = item.duration_sec();
        self.is_paused = false;

        match &item {
            PlayableItem::Local(song) => {
                self.loading_stream_key = None;
                *self.state.local_play_counts.entry(song.id.clone()).or_insert(0) += 1;
                self.persist_state();
                self.audio
                    .load_and_play(key.clone(), song.path.clone(), self.state.volume);
                self.is_playing = true;
            }
            PlayableItem::Youtube(track) => {
                self.record_youtube_recent(track);
                self.loading_stream_key = Some(key.clone());
                self.is_playing = false;

                let tx = self.bg_tx.clone();
                let paths = StoragePaths::from_root(self.paths.root.clone());
                let t = track.clone();
                let k = key.clone();
                thread::spawn(move || {
                    let res = ensure_cached_audio_file(&paths, &t);
                    let _ = tx.send(BgEvent::StreamReady { key: k, result: res });
                });

                // Si quedan pocas pistas en la cola, rellena con radio infinita automáticamente
                if self.queue.ordered_upcoming().len() <= 2 {
                    let tx_radio = self.bg_tx.clone();
                    let vid = track.video_id.clone();
                    let art = track.artist.clone();
                    let tit = track.title.clone();
                    thread::spawn(move || {
                        let related = get_related_radio(&vid, &art, &tit);
                        let _ = tx_radio.send(BgEvent::YoutubeRadioDone {
                            seed_video_id: vid,
                            items: related,
                        });
                    });
                }
            }
        }

        self.ensure_cover_loaded(&item);
        self.ensure_lyrics_loaded(&item);
    }

    fn record_youtube_recent(&mut self, track: &YoutubeSearchResult) {
        self.state
            .youtube_recents
            .retain(|r| r.video_id != track.video_id);
        self.state.youtube_recents.insert(0, track.clone());
        if self.state.youtube_recents.len() > 24 {
            self.state.youtube_recents.truncate(24);
        }

        let now = now_millis();
        if let Some(existing) = self
            .state
            .youtube_play_history
            .iter_mut()
            .find(|h| h.video_id == track.video_id)
        {
            existing.play_count = existing.play_count.saturating_add(1);
            existing.last_played_at_ms = now;
        } else {
            self.state
                .youtube_play_history
                .insert(0, crate::models::YoutubePlayedTrack {
                    video_id: track.video_id.clone(),
                    title: track.title.clone(),
                    artist: track.artist.clone(),
                    duration_sec: track.duration_sec,
                    thumbnail_url: track.thumbnail_url.clone(),
                    album: track.album.clone(),
                    play_count: 1,
                    last_played_at_ms: now,
                });
            if self.state.youtube_play_history.len() > 60 {
                self.state.youtube_play_history.truncate(60);
            }
        }
        self.persist_state();
    }

    fn ensure_cover_loaded(&mut self, item: &PlayableItem) {
        let cover_key = match item {
            PlayableItem::Local(song) => local_cover_cache_key(song),
            PlayableItem::Youtube(yt) => format!("yt_{}", yt.video_id),
        };
        if self.covers.contains_key(&cover_key) || self.cover_inflight.contains(&cover_key) {
            return;
        }
        self.cover_inflight.insert(cover_key.clone());

        let tx = self.bg_tx.clone();
        let thumb_path = self.paths.thumbs_dir.join(format!("{cover_key}.img"));
        match item {
            PlayableItem::Local(song) => {
                let song_path = song.path.clone();
                thread::spawn(move || {
                    let bytes = extract_embedded_cover(&song_path);
                    let image = bytes.as_deref().and_then(decode_color_image);
                    let _ = tx.send(BgEvent::CoverDecoded {
                        key: cover_key,
                        image,
                    });
                });
            }
            PlayableItem::Youtube(yt) => {
                let url = yt.thumbnail_url.clone().or_else(|| {
                    Some(format!(
                        "https://i.ytimg.com/vi/{}/hqdefault.jpg",
                        yt.video_id
                    ))
                });
                thread::spawn(move || {
                    let cached_bytes = std::fs::read(&thumb_path).ok();
                    let bytes = cached_bytes.or_else(|| {
                        url.as_deref().and_then(|u| {
                            let downloaded = fetch_thumbnail_bytes(u)?;
                            let _ = std::fs::write(&thumb_path, &downloaded);
                            Some(downloaded)
                        })
                    });
                    let image = bytes.as_deref().and_then(decode_color_image);
                    let _ = tx.send(BgEvent::CoverDecoded {
                        key: cover_key,
                        image,
                    });
                });
            }
        }
    }

    fn cover_key_for_item(item: &PlayableItem) -> String {
        match item {
            PlayableItem::Local(song) => local_cover_cache_key(song),
            PlayableItem::Youtube(yt) => format!("yt_{}", yt.video_id),
        }
    }

    fn ensure_lyrics_loaded(&mut self, item: &PlayableItem) {
        let key = item.key();
        if self.lyrics_cache.contains_key(&key)
            || self.lyrics_loading_key.as_deref() == Some(&key)
        {
            return;
        }
        self.lyrics_loading_key = Some(key.clone());
        let tx = self.bg_tx.clone();
        let paths = StoragePaths::from_root(self.paths.root.clone());
        let title = item.title().to_string();
        let artist = item.artist().to_string();
        let dur = item.duration_sec();
        thread::spawn(move || {
            let result = fetch_lyrics(&paths, &key, &title, &artist, dur);
            let _ = tx.send(BgEvent::LyricsLoaded { key, result });
        });
    }

    fn download_youtube_track(&mut self, track: YoutubeSearchResult) {
        let key = format!("yt:{}", track.video_id);
        if self.downloading_keys.contains(&key) {
            return;
        }
        self.downloading_keys.insert(key.clone());
        self.set_banner(format!("Descargando \"{}\" a tu carpeta de música...", track.title), false);

        let dest_folder = ensure_default_download_folder(&self.state);
        let paths = StoragePaths::from_root(self.paths.root.clone());
        let tx = self.bg_tx.clone();
        thread::spawn(move || {
            let res = save_track_to_music_folder(&paths, &track, &dest_folder).and_then(|p| {
                read_song_metadata(&p)
                    .ok_or_else(|| "Archivo guardado, pero no se pudo leer su metadata.".to_string())
            });
            let _ = tx.send(BgEvent::TrackDownloaded {
                key,
                title: track.title,
                result: res,
            });
        });
    }

    fn process_events(&mut self, ctx: &egui::Context) {
        while let Ok(evt) = self.audio.evt_rx.try_recv() {
            match evt {
                AudioEvent::Loaded { key, duration_sec } => {
                    if self.current_key.as_deref() == Some(&key) {
                        if let Some(d) = duration_sec {
                            if d > 0.5 {
                                self.duration_sec = d;
                            }
                        }
                        self.is_playing = true;
                        self.is_paused = false;
                    }
                }
                AudioEvent::Position {
                    key,
                    pos_sec,
                    paused,
                } => {
                    if self.current_key.as_deref() == Some(&key) {
                        if self.scrub_value.is_none() {
                            self.pos_sec = pos_sec;
                        }
                        self.is_paused = paused;
                        self.is_playing = !paused;
                    }
                }
                AudioEvent::Ended { key } => {
                    if self.current_key.as_deref() == Some(&key) {
                        if self.queue.next_on_complete().is_some() {
                            self.play_current_queue_item();
                        } else {
                            self.is_playing = false;
                            self.is_paused = false;
                            self.pos_sec = 0.0;
                        }
                    }
                }
                AudioEvent::Error { key, message } => {
                    if key.is_empty() || self.current_key.as_deref() == Some(&key) {
                        self.is_playing = false;
                        self.loading_stream_key = None;
                        self.set_banner(message, true);
                    }
                }
            }
        }

        while let Ok(bg) = self.bg_rx.try_recv() {
            match bg {
                BgEvent::LibraryScanned(songs) => {
                    self.scanning_library = false;
                    self.library = songs;
                    save_cached_library(&self.paths, &self.library);
                    self.set_banner(
                        format!(
                            "Biblioteca actualizada: {} canciones ({} Hi-Res).",
                            self.library.len(),
                            self.library.iter().filter(|s| s.is_hi_res()).count()
                        ),
                        false,
                    );
                }
                BgEvent::YoutubeSearchDone { query, result } => {
                    self.yt_searching = false;
                    match result {
                        Ok(items) => {
                            self.yt_status = Some(format!(
                                "{} resultados para \"{query}\"",
                                items.len()
                            ));
                            self.state.youtube_last_results = items;
                            self.persist_state();
                        }
                        Err(e) => {
                            self.yt_status = Some(e.clone());
                            self.set_banner(e, true);
                        }
                    }
                }
                BgEvent::YoutubeRadioDone {
                    seed_video_id,
                    items,
                } => {
                    let is_current = self
                        .queue
                        .current()
                        .and_then(|c| c.yt_track())
                        .map(|y| y.video_id == seed_video_id)
                        .unwrap_or(false);
                    if is_current && !items.is_empty() {
                        let mapped: Vec<PlayableItem> =
                            items.into_iter().map(PlayableItem::Youtube).collect();
                        self.queue.append_unique_items(mapped);
                    }
                }
                BgEvent::StreamReady { key, result } => {
                    if self.loading_stream_key.as_deref() == Some(&key) {
                        self.loading_stream_key = None;
                    }
                    if self.current_key.as_deref() == Some(&key) {
                        match result {
                            Ok(path) => {
                                self.audio
                                    .load_and_play(key, path, self.state.volume);
                                self.is_playing = true;
                            }
                            Err(e) => {
                                self.is_playing = false;
                                self.set_banner(
                                    format!("No se pudo reproducir pista de YouTube: {e}"),
                                    true,
                                );
                            }
                        }
                    }
                }
                BgEvent::TrackDownloaded { key, title, result } => {
                    self.downloading_keys.remove(&key);
                    match result {
                        Ok(song) => {
                            self.library.retain(|s| s.id != song.id);
                            self.library.push(song);
                            sort_songs(&mut self.library, self.state.sort_order);
                            save_cached_library(&self.paths, &self.library);
                            self.set_banner(
                                format!("\"{title}\" guardada en tu biblioteca local."),
                                false,
                            );
                        }
                        Err(e) => {
                            self.set_banner(format!("Error guardando \"{title}\": {e}"), true);
                        }
                    }
                }
                BgEvent::LyricsLoaded { key, result } => {
                    if self.lyrics_loading_key.as_deref() == Some(&key) {
                        self.lyrics_loading_key = None;
                    }
                    self.lyrics_cache.insert(key, result);
                }
                BgEvent::CoverDecoded { key, image } => {
                    self.cover_inflight.remove(&key);
                    let handle = image.map(|img| {
                        ctx.load_texture(format!("cover_{key}"), img, TextureOptions::LINEAR)
                    });
                    self.covers.insert(key, handle);
                }
                BgEvent::AuthFinished { result, notice } => {
                    self.auth_busy = false;
                    match result {
                        Ok(session) => {
                            save_auth_session(&self.paths, Some(&session));
                            self.auth = Some(session);
                            self.auth_password_input.clear();
                            self.set_banner(notice, false);
                        }
                        Err(e) => self.set_banner(e, true),
                    }
                }
                BgEvent::PasswordResetFinished(res) => {
                    self.auth_busy = false;
                    match res {
                        Ok(()) => self.set_banner(
                            "Te enviamos un correo para restablecer tu contraseña.",
                            false,
                        ),
                        Err(e) => self.set_banner(e, true),
                    }
                }
                BgEvent::BackupUploaded(res) => {
                    self.auth_busy = false;
                    match res {
                        Ok((refreshed, ts)) => {
                            if let Some(s) = refreshed {
                                save_auth_session(&self.paths, Some(&s));
                                self.auth = Some(s);
                            }
                            self.state.last_backup_at_ms = ts;
                            self.persist_state();
                            self.set_banner("Respaldo subido correctamente a la nube.", false);
                        }
                        Err(e) => self.set_banner(e, true),
                    }
                }
                BgEvent::BackupDownloaded(res) => {
                    self.auth_busy = false;
                    match res {
                        Ok((refreshed, raw_json)) => {
                            if let Some(s) = refreshed {
                                save_auth_session(&self.paths, Some(&s));
                                self.auth = Some(s);
                            }
                            match apply_android_backup_json(&mut self.state, &raw_json) {
                                Ok(_) => {
                                    self.theme = ThemeSelection::from_storage(&self.state.theme_key);
                                    let pal = self.theme.palette();
                                    apply_egui_visuals(ctx, &pal);
                                    sort_songs(&mut self.library, self.state.sort_order);
                                    self.persist_state();
                                    self.set_banner(
                                        "Respaldo restaurado y sincronizado con tu cuenta.",
                                        false,
                                    );
                                }
                                Err(e) => self.set_banner(e, true),
                            }
                        }
                        Err(e) => self.set_banner(e, true),
                    }
                }
            }
        }
    }

    fn handle_shortcuts(&mut self, ctx: &egui::Context) {
        if ctx.wants_keyboard_input() {
            return;
        }
        ctx.input(|i| {
            if i.key_pressed(Key::Space) {
                self.toggle_play_pause();
            } else if i.key_pressed(Key::ArrowRight) && i.modifiers.ctrl {
                self.play_next_manual();
            } else if i.key_pressed(Key::ArrowLeft) && i.modifiers.ctrl {
                self.play_prev_manual();
            } else if i.key_pressed(Key::ArrowRight) {
                self.seek_relative(5.0);
            } else if i.key_pressed(Key::ArrowLeft) {
                self.seek_relative(-5.0);
            }
        });
    }

    fn toggle_play_pause(&mut self) {
        if self.current_key.is_none() {
            if !self.queue.items.is_empty() {
                self.play_current_queue_item();
            }
            return;
        }
        if self.is_paused {
            self.audio.resume();
            self.is_paused = false;
            self.is_playing = true;
        } else if self.is_playing {
            self.audio.pause();
            self.is_paused = true;
            self.is_playing = false;
        } else {
            self.play_current_queue_item();
        }
    }

    fn play_next_manual(&mut self) {
        if self.queue.next_manual().is_some() {
            self.play_current_queue_item();
        }
    }

    fn play_prev_manual(&mut self) {
        if self.pos_sec > 3.0 {
            self.audio.seek_seconds(0.0);
            self.pos_sec = 0.0;
        } else if self.queue.prev_manual().is_some() {
            self.play_current_queue_item();
        }
    }

    fn seek_relative(&mut self, delta: f64) {
        if self.current_key.is_none() || self.duration_sec <= 0.0 {
            return;
        }
        let target = (self.pos_sec + delta).clamp(0.0, self.duration_sec);
        self.pos_sec = target;
        self.audio.seek_seconds(target);
    }

    fn is_favorite(&self, item: &PlayableItem) -> bool {
        match item {
            PlayableItem::Local(s) => self.state.local_favorite_ids.contains(&s.id),
            PlayableItem::Youtube(y) => self
                .state
                .youtube_favorites
                .iter()
                .any(|f| f.video_id == y.video_id),
        }
    }

    fn toggle_favorite(&mut self, item: &PlayableItem) {
        match item {
            PlayableItem::Local(s) => {
                if let Some(pos) = self
                    .state
                    .local_favorite_ids
                    .iter()
                    .position(|id| id == &s.id)
                {
                    self.state.local_favorite_ids.remove(pos);
                } else {
                    self.state.local_favorite_ids.push(s.id.clone());
                }
            }
            PlayableItem::Youtube(y) => {
                if let Some(pos) = self
                    .state
                    .youtube_favorites
                    .iter()
                    .position(|f| f.video_id == y.video_id)
                {
                    self.state.youtube_favorites.remove(pos);
                } else {
                    self.state.youtube_favorites.insert(0, y.clone());
                }
            }
        }
        self.persist_state();
    }
}

impl eframe::App for GurruDesktopApp {
    fn update(&mut self, ctx: &egui::Context, _frame: &mut eframe::Frame) {
        let now = Instant::now();
        let dt = (now - self.last_frame_time).as_secs_f32().clamp(0.0, 0.1);
        self.last_frame_time = now;

        self.process_events(ctx);
        self.handle_shortcuts(ctx);

        if self.is_playing && !self.is_paused {
            self.vinyl_angle = (self.vinyl_angle + dt * 0.65) % std::f32::consts::TAU;
            ctx.request_repaint_after(Duration::from_millis(16));
        } else if self.loading_stream_key.is_some()
            || self.scanning_library
            || self.yt_searching
            || self.auth_busy
            || !self.downloading_keys.is_empty()
        {
            ctx.request_repaint_after(Duration::from_millis(45));
        }

        if let Some((_, _, started)) = self.status_banner {
            if started.elapsed() > Duration::from_secs(6) {
                self.status_banner = None;
            }
        }

        let palette = self.theme.palette();

        // Barra inferior de reproducción
        egui::TopBottomPanel::bottom("gurru_bottom_player")
            .exact_height(86.0)
            .frame(
                egui::Frame::none()
                    .fill(palette.surface_top)
                    .stroke(Stroke::new(1.0, palette.border_color))
                    .inner_margin(egui::Margin::symmetric(18.0, 10.0)),
            )
            .show(ctx, |ui| {
                self.ui_bottom_bar(ui, &palette);
            });

        // Barra lateral de navegación
        egui::SidePanel::left("gurru_sidebar")
            .exact_width(226.0)
            .resizable(false)
            .frame(
                egui::Frame::none()
                    .fill(palette.sidebar_bg)
                    .stroke(Stroke::new(1.0, palette.border_color))
                    .inner_margin(egui::Margin::symmetric(14.0, 16.0)),
            )
            .show(ctx, |ui| {
                self.ui_sidebar(ui, &palette);
            });

        // Área central principal
        egui::CentralPanel::default()
            .frame(
                egui::Frame::none()
                    .fill(palette.bg)
                    .inner_margin(egui::Margin::symmetric(24.0, 18.0)),
            )
            .show(ctx, |ui| {
                draw_style_backdrop(ui, &palette);
                self.ui_status_banner(ui, &palette);

                match self.active_tab {
                    NavTab::Inicio => self.ui_home_screen(ui, &palette),
                    NavTab::Biblioteca => self.ui_library_screen(ui, &palette),
                    NavTab::Reproductor => self.ui_player_screen(ui, &palette),
                    NavTab::Letras => self.ui_lyrics_screen(ui, &palette),
                    NavTab::Temas => self.ui_themes_screen(ui, ctx, &palette),
                    NavTab::Cuenta => self.ui_account_screen(ui, &palette),
                }
            });

        if self.show_audio_specs_modal {
            self.ui_audio_specs_modal(ctx, &palette);
        }
    }
}

impl GurruDesktopApp {
    fn ui_sidebar(&mut self, ui: &mut egui::Ui, palette: &ThemePalette) {
        ui.horizontal(|ui| {
            if let Some(tex) = &self.logo_texture {
                ui.add(
                    egui::Image::new(tex)
                        .fit_to_exact_size(Vec2::splat(36.0))
                        .rounding(Rounding::same(8.0)),
                );
            }
            ui.vertical(|ui| {
                ui.label(
                    RichText::new("Gurru Music")
                        .size(18.0)
                        .strong()
                        .color(palette.text_primary),
                );
                ui.label(
                    RichText::new("Desktop Nativo · Rust")
                        .size(11.0)
                        .color(palette.accent),
                );
            });
        });

        ui.add_space(18.0);

        let nav_items = [
            (NavTab::Inicio, "Inicio / YouTube"),
            (NavTab::Biblioteca, "Biblioteca Hi-Res"),
            (NavTab::Reproductor, "Reproductor"),
            (NavTab::Letras, "Letras"),
            (NavTab::Temas, "Temas y Colores"),
            (NavTab::Cuenta, "Cuenta y Nube"),
        ];

        for (tab, label) in nav_items {
            let selected = self.active_tab == tab;
            let fill = if selected {
                Color32::from_rgba_unmultiplied(
                    palette.accent.r(),
                    palette.accent.g(),
                    palette.accent.b(),
                    45,
                )
            } else {
                Color32::TRANSPARENT
            };
            let stroke = if selected {
                Stroke::new(1.2, palette.accent)
            } else {
                Stroke::NONE
            };
            let text_color = if selected {
                palette.text_primary
            } else {
                palette.text_muted
            };

            let btn = egui::Button::new(RichText::new(label).size(14.5).color(text_color))
                .fill(fill)
                .stroke(stroke)
                .rounding(Rounding::same(10.0))
                .min_size(Vec2::new(ui.available_width(), 38.0));
            if ui.add(btn).clicked() {
                self.active_tab = tab;
            }
            ui.add_space(4.0);
        }

        ui.with_layout(Layout::bottom_up(Align::LEFT), |ui| {
            let hi_res_count = self.library.iter().filter(|s| s.is_hi_res()).count();
            ui.label(
                RichText::new(format!("{} pistas · {} HI-RES", self.library.len(), hi_res_count))
                    .size(11.5)
                    .color(palette.text_muted),
            );
            if let Some(sess) = &self.auth {
                ui.label(
                    RichText::new(format!("Conectado: {}", sess.email))
                        .size(11.5)
                        .color(palette.accent),
                );
            } else {
                ui.label(
                    RichText::new("Sin cuenta conectada")
                        .size(11.5)
                        .color(palette.text_muted),
                );
            }
            ui.label(
                RichText::new(format!("Estilo: {} · {}", palette.style.display_name(), palette.accent_name.display_name()))
                    .size(11.0)
                    .color(palette.text_secondary),
            );
        });
    }

    fn ui_status_banner(&mut self, ui: &mut egui::Ui, palette: &ThemePalette) {
        if let Some((msg, is_error, _)) = &self.status_banner {
            let fill = if *is_error {
                Color32::from_rgba_unmultiplied(180, 32, 60, 75)
            } else {
                Color32::from_rgba_unmultiplied(
                    palette.accent.r(),
                    palette.accent.g(),
                    palette.accent.b(),
                    40,
                )
            };
            let stroke_col = if *is_error {
                Color32::from_rgb(251, 113, 133)
            } else {
                palette.accent
            };
            egui::Frame::none()
                .fill(fill)
                .stroke(Stroke::new(1.0, stroke_col))
                .rounding(Rounding::same(10.0))
                .inner_margin(egui::Margin::symmetric(12.0, 8.0))
                .show(ui, |ui| {
                    ui.horizontal(|ui| {
                        ui.label(RichText::new(msg).color(Color32::WHITE).size(13.0));
                    });
                });
            ui.add_space(10.0);
        }
    }

    fn ui_home_screen(&mut self, ui: &mut egui::Ui, palette: &ThemePalette) {
        ui.horizontal(|ui| {
            ui.label(
                RichText::new("Inicio / YouTube Online")
                    .size(24.0)
                    .strong()
                    .color(palette.text_primary),
            );
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if ui
                    .selectable_label(self.yt_home_subtab == 2, "Favoritos YT")
                    .clicked()
                {
                    self.yt_home_subtab = 2;
                }
                if ui
                    .selectable_label(self.yt_home_subtab == 1, "Listas YT")
                    .clicked()
                {
                    self.yt_home_subtab = 1;
                }
                if ui
                    .selectable_label(self.yt_home_subtab == 0, "Explorar")
                    .clicked()
                {
                    self.yt_home_subtab = 0;
                }
            });
        });

        ui.add_space(10.0);

        // Barra de búsqueda YouTube Music
        ui.horizontal(|ui| {
            let edit = egui::TextEdit::singleline(&mut self.yt_query_input)
                .hint_text("Buscar canciones, artistas o álbumes en YouTube Music...")
                .desired_width((ui.available_width() - 120.0).max(200.0));
            let resp = ui.add(edit);
            let enter = resp.lost_focus() && ui.input(|i| i.key_pressed(Key::Enter));
            if ui
                .add_enabled(
                    !self.yt_searching,
                    egui::Button::new("Buscar")
                        .fill(palette.accent)
                        .min_size(Vec2::new(96.0, 30.0)),
                )
                .clicked()
                || enter
            {
                let q = self.yt_query_input.clone();
                self.start_youtube_search(q);
            }
        });

        ui.add_space(8.0);
        ui.horizontal_wrapped(|ui| {
            for chip in ["Lo mejor 2026", "Rock en español", "Lo-Fi Beats", "Electrónica", "Jazz Hi-Fi"] {
                if ui.small_button(chip).clicked() {
                    self.start_youtube_search(chip.to_string());
                }
            }
            if let Some(status) = &self.yt_status {
                ui.label(RichText::new(status).size(12.0).color(palette.text_muted));
            }
        });

        ui.add_space(10.0);

        ScrollArea::vertical().show(ui, |ui| match self.yt_home_subtab {
            0 => {
                if !self.state.youtube_last_results.is_empty() {
                    ui.label(
                        RichText::new("Resultados de YouTube Music")
                            .size(16.0)
                            .strong()
                            .color(palette.text_secondary),
                    );
                    ui.add_space(6.0);
                    let results = self.state.youtube_last_results.clone();
                    self.render_youtube_list(ui, palette, &results, true);
                    ui.add_space(16.0);
                }

                if !self.state.hide_youtube_recents && !self.state.youtube_recents.is_empty() {
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new("Escuchado recientemente en YouTube")
                                .size(16.0)
                                .strong()
                                .color(palette.text_secondary),
                        );
                        if ui.small_button("Limpiar").clicked() {
                            self.state.youtube_recents.clear();
                            self.persist_state();
                        }
                    });
                    ui.add_space(6.0);
                    let recents = self.state.youtube_recents.clone();
                    self.render_youtube_list(ui, palette, &recents, true);
                } else if self.state.youtube_last_results.is_empty() {
                    ui.add_space(24.0);
                    ui.label(
                        RichText::new("Busca cualquier canción arriba o elige una etiqueta rápida para reproducir con radio infinita automática.")
                            .size(14.0)
                            .color(palette.text_muted),
                    );
                }
            }
            1 => {
                ui.horizontal(|ui| {
                    ui.add(
                        egui::TextEdit::singleline(&mut self.new_playlist_name)
                            .hint_text("Nombre de nueva lista YouTube..."),
                    );
                    if ui.button("Crear lista YT").clicked() {
                        let name = self.new_playlist_name.trim().to_string();
                        if !name.is_empty() {
                            self.state.youtube_playlists.push(YoutubePlaylist {
                                id: format!("ytpl_{}", now_millis()),
                                name,
                                tracks: Vec::new(),
                            });
                            self.new_playlist_name.clear();
                            self.persist_state();
                        }
                    }
                });
                ui.add_space(10.0);
                let playlists = self.state.youtube_playlists.clone();
                if playlists.is_empty() {
                    ui.label(
                        RichText::new("No tienes listas de YouTube todavía.")
                            .color(palette.text_muted),
                    );
                } else {
                    for pl in &playlists {
                        let selected = self.selected_yt_playlist_id.as_deref() == Some(&pl.id);
                        ui.horizontal(|ui| {
                            if ui
                                .selectable_label(selected, format!("{} ({})", pl.name, pl.tracks.len()))
                                .clicked()
                            {
                                self.selected_yt_playlist_id = Some(pl.id.clone());
                            }
                            if !pl.tracks.is_empty() && ui.small_button("Reproducir lista").clicked() {
                                let items = pl.tracks.iter().cloned().map(PlayableItem::Youtube).collect();
                                self.play_queue(items, 0);
                            }
                        });
                    }
                    if let Some(sel_id) = self.selected_yt_playlist_id.clone() {
                        if let Some(pl) = playlists.iter().find(|p| p.id == sel_id) {
                            ui.separator();
                            ui.label(RichText::new(&pl.name).strong().size(15.0));
                            self.render_youtube_list(ui, palette, &pl.tracks, false);
                        }
                    }
                }
            }
            _ => {
                let favs = self.state.youtube_favorites.clone();
                if favs.is_empty() {
                    ui.label(
                        RichText::new("Marca canciones de YouTube con ♥ para verlas aquí.")
                            .color(palette.text_muted),
                    );
                } else {
                    if ui.button("Reproducir favoritos de YouTube").clicked() {
                        let items = favs.iter().cloned().map(PlayableItem::Youtube).collect();
                        self.play_queue(items, 0);
                    }
                    ui.add_space(8.0);
                    self.render_youtube_list(ui, palette, &favs, true);
                }
            }
        });
    }

    fn render_youtube_list(
        &mut self,
        ui: &mut egui::Ui,
        palette: &ThemePalette,
        items: &[YoutubeSearchResult],
        allow_add_playlist: bool,
    ) {
        let queue_items: Vec<PlayableItem> =
            items.iter().cloned().map(PlayableItem::Youtube).collect();
        for (idx, track) in items.iter().enumerate() {
            let key = format!("yt:{}", track.video_id);
            let is_current = self.current_key.as_deref() == Some(&key);
            let is_fav = self
                .state
                .youtube_favorites
                .iter()
                .any(|f| f.video_id == track.video_id);
            let downloading = self.downloading_keys.contains(&key);

            let bg = if is_current {
                Color32::from_rgba_unmultiplied(
                    palette.accent.r(),
                    palette.accent.g(),
                    palette.accent.b(),
                    34,
                )
            } else {
                palette.card_bg
            };

            egui::Frame::none()
                .fill(bg)
                .stroke(Stroke::new(
                    if is_current { 1.3 } else { 0.8 },
                    if is_current { palette.accent } else { palette.border_color },
                ))
                .rounding(Rounding::same(10.0))
                .inner_margin(egui::Margin::symmetric(12.0, 8.0))
                .show(ui, |ui| {
                    ui.horizontal(|ui| {
                        let title_rt = RichText::new(&track.title)
                            .strong()
                            .size(14.0)
                            .color(if is_current { palette.accent } else { palette.text_primary });
                        ui.vertical(|ui| {
                            ui.set_max_width((ui.available_width() - 280.0).max(160.0));
                            ui.label(title_rt);
                            let sub = if track.duration_sec > 0.0 {
                                format!("{} · {}", track.artist, format_duration(track.duration_sec))
                            } else {
                                track.artist.clone()
                            };
                            ui.label(RichText::new(sub).size(12.0).color(palette.text_muted));
                        });

                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if ui
                                .add_enabled(
                                    !downloading,
                                    egui::Button::new(if downloading {
                                        "Guardando..."
                                    } else {
                                        "Guardar M4A"
                                    }),
                                )
                                .clicked()
                            {
                                self.download_youtube_track(track.clone());
                            }

                            let fav_btn = egui::Button::new(if is_fav { "♥" } else { "♡" })
                                .selected(is_fav);
                            if ui.add(fav_btn).clicked() {
                                self.toggle_favorite(&PlayableItem::Youtube(track.clone()));
                            }

                            if allow_add_playlist && !self.state.youtube_playlists.is_empty() {
                                ui.menu_button("+ Lista", |ui| {
                                    for pl in &mut self.state.youtube_playlists {
                                        if ui.button(&pl.name).clicked() {
                                            if !pl.tracks.iter().any(|t| t.video_id == track.video_id) {
                                                pl.tracks.push(track.clone());
                                            }
                                            ui.close_menu();
                                        }
                                    }
                                });
                            }

                            let play_lbl = if self.loading_stream_key.as_deref() == Some(&key) {
                                "Cargando..."
                            } else if is_current && self.is_playing {
                                "Sonando"
                            } else {
                                "Reproducir"
                            };
                            if ui
                                .add(egui::Button::new(play_lbl).fill(palette.accent_end))
                                .clicked()
                            {
                                self.play_queue(queue_items.clone(), idx);
                            }
                        });
                    });
                });
            ui.add_space(5.0);
        }
    }

    fn ui_library_screen(&mut self, ui: &mut egui::Ui, palette: &ThemePalette) {
        let total = self.library.len();
        let hi_res_count = self.library.iter().filter(|s| s.is_hi_res()).count();
        let lossless_count = self.library.iter().filter(|s| s.is_lossless()).count();

        ui.horizontal(|ui| {
            ui.label(
                RichText::new("Biblioteca Local & Hi-Res")
                    .size(24.0)
                    .strong()
                    .color(palette.text_primary),
            );
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if ui
                    .add_enabled(
                        !self.scanning_library,
                        egui::Button::new(if self.scanning_library {
                            "Escaneando..."
                        } else {
                            "Reescanear"
                        }),
                    )
                    .clicked()
                {
                    self.trigger_library_scan();
                }
                if ui.button("+ Carpeta de música").clicked() {
                    if let Some(folder) = rfd::FileDialog::new().pick_folder() {
                        if !self.state.music_folders.contains(&folder) {
                            self.state.music_folders.push(folder);
                            self.persist_state();
                            self.trigger_library_scan();
                        }
                    }
                }
            });
        });

        ui.label(
            RichText::new(format!(
                "{total} canciones · {lossless_count} Lossless · {hi_res_count} HI-RES (>48 kHz / >16-bit)"
            ))
            .size(12.5)
            .color(palette.text_muted),
        );

        ui.add_space(8.0);

        // Filtros y acciones rápidas
        ui.horizontal_wrapped(|ui| {
            ui.add(
                egui::TextEdit::singleline(&mut self.library_query)
                    .hint_text("Filtrar título, artista o álbum...")
                    .desired_width(220.0),
            );

            for (f, label) in [
                (LibraryFilter::Todas, "Todas"),
                (LibraryFilter::HiResFlac, "Hi-Res / FLAC"),
                (LibraryFilter::Favoritas, "Favoritas"),
                (LibraryFilter::Playlist, "Listas"),
            ] {
                if ui
                    .selectable_label(self.library_filter == f, label)
                    .clicked()
                {
                    self.library_filter = f;
                }
            }

            let next_sort_label = match self.state.sort_order {
                LibrarySortOrder::Alphabetical => "Orden: A-Z",
                LibrarySortOrder::Recent => "Orden: Recientes",
            };
            if ui.button(next_sort_label).clicked() {
                self.state.sort_order = match self.state.sort_order {
                    LibrarySortOrder::Alphabetical => LibrarySortOrder::Recent,
                    LibrarySortOrder::Recent => LibrarySortOrder::Alphabetical,
                };
                sort_songs(&mut self.library, self.state.sort_order);
                self.persist_state();
            }
        });

        if self.library_filter == LibraryFilter::Playlist {
            ui.add_space(6.0);
            ui.horizontal_wrapped(|ui| {
                ui.add(
                    egui::TextEdit::singleline(&mut self.new_playlist_name)
                        .hint_text("Nueva lista local...")
                        .desired_width(180.0),
                );
                if ui.button("Crear").clicked() {
                    let name = self.new_playlist_name.trim().to_string();
                    if !name.is_empty() {
                        let id = format!("lpl_{}", now_millis());
                        self.state.local_playlists.push(LocalPlaylist {
                            id: id.clone(),
                            name,
                            track_ids: Vec::new(),
                        });
                        self.selected_local_playlist_id = Some(id);
                        self.new_playlist_name.clear();
                        self.persist_state();
                    }
                }
                for pl in &self.state.local_playlists {
                    let sel = self.selected_local_playlist_id.as_deref() == Some(&pl.id);
                    if ui
                        .selectable_label(sel, format!("{} ({})", pl.name, pl.track_ids.len()))
                        .clicked()
                    {
                        self.selected_local_playlist_id = Some(pl.id.clone());
                    }
                }
            });
        }

        let needle = self.library_query.trim().to_ascii_lowercase();
        let active_pl_ids: Option<HashSet<String>> =
            if self.library_filter == LibraryFilter::Playlist {
                self.selected_local_playlist_id.as_ref().and_then(|sel| {
                    self.state
                        .local_playlists
                        .iter()
                        .find(|p| &p.id == sel)
                        .map(|p| p.track_ids.iter().cloned().collect())
                })
            } else {
                None
            };

        let filtered: Vec<Song> = self
            .library
            .iter()
            .filter(|s| {
                let match_filter = match self.library_filter {
                    LibraryFilter::Todas => true,
                    LibraryFilter::HiResFlac => s.is_lossless(),
                    LibraryFilter::Favoritas => self.state.local_favorite_ids.contains(&s.id),
                    LibraryFilter::Playlist => active_pl_ids
                        .as_ref()
                        .map(|set| set.contains(&s.id))
                        .unwrap_or(true),
                };
                if !match_filter {
                    return false;
                }
                if needle.is_empty() {
                    return true;
                }
                s.title.to_ascii_lowercase().contains(&needle)
                    || s.artist.to_ascii_lowercase().contains(&needle)
                    || s.album.to_ascii_lowercase().contains(&needle)
                    || s.format.to_ascii_lowercase().contains(&needle)
            })
            .cloned()
            .collect();

        ui.add_space(8.0);
        ui.horizontal(|ui| {
            if ui
                .add_enabled(
                    !filtered.is_empty(),
                    egui::Button::new("Reproducir todo").fill(palette.accent_end),
                )
                .clicked()
            {
                let items = filtered.iter().cloned().map(PlayableItem::Local).collect();
                self.queue.shuffle = false;
                self.play_queue(items, 0);
            }
            if ui
                .add_enabled(!filtered.is_empty(), egui::Button::new("Aleatorio"))
                .clicked()
            {
                let items = filtered.iter().cloned().map(PlayableItem::Local).collect();
                self.queue.shuffle = true;
                self.persist_state();
                self.play_queue(items, 0);
            }
            ui.label(
                RichText::new(format!("Mostrando {} canciones", filtered.len()))
                    .size(12.0)
                    .color(palette.text_muted),
            );
        });

        ui.add_space(8.0);
        let queue_items: Vec<PlayableItem> =
            filtered.iter().cloned().map(PlayableItem::Local).collect();

        ScrollArea::vertical().show(ui, |ui| {
            if filtered.is_empty() {
                ui.add_space(20.0);
                ui.label(
                    RichText::new("No hay canciones que coincidan. Agrega una carpeta con archivos FLAC, WAV o MP3.")
                        .color(palette.text_muted),
                );
                return;
            }
            for (idx, song) in filtered.iter().enumerate() {
                let key = format!("local:{}", song.id);
                let is_current = self.current_key.as_deref() == Some(&key);
                let is_fav = self.state.local_favorite_ids.contains(&song.id);

                egui::Frame::none()
                    .fill(if is_current {
                        Color32::from_rgba_unmultiplied(
                            palette.accent.r(),
                            palette.accent.g(),
                            palette.accent.b(),
                            34,
                        )
                    } else {
                        palette.card_bg
                    })
                    .stroke(Stroke::new(
                        if is_current { 1.3 } else { 0.8 },
                        if is_current {
                            palette.accent
                        } else {
                            palette.border_color
                        },
                    ))
                    .rounding(Rounding::same(10.0))
                    .inner_margin(egui::Margin::symmetric(12.0, 8.0))
                    .show(ui, |ui| {
                        ui.horizontal(|ui| {
                            ui.vertical(|ui| {
                                ui.set_max_width((ui.available_width() - 260.0).max(160.0));
                                ui.horizontal(|ui| {
                                    ui.label(
                                        RichText::new(&song.title)
                                            .strong()
                                            .size(14.0)
                                            .color(if is_current {
                                                palette.accent
                                            } else {
                                                palette.text_primary
                                            }),
                                    );
                                    if let Some(badge) = song.quality_badge() {
                                        let badge_col = match song.quality_tier() {
                                            AudioQualityTier::HiRes => Color32::from_rgb(251, 191, 36),
                                            AudioQualityTier::Lossless => palette.accent,
                                            AudioQualityTier::Standard => palette.text_muted,
                                        };
                                        egui::Frame::none()
                                            .fill(Color32::from_rgba_unmultiplied(
                                                badge_col.r(),
                                                badge_col.g(),
                                                badge_col.b(),
                                                36,
                                            ))
                                            .stroke(Stroke::new(1.0, badge_col))
                                            .rounding(Rounding::same(6.0))
                                            .inner_margin(egui::Margin::symmetric(6.0, 2.0))
                                            .show(ui, |ui| {
                                                ui.label(
                                                    RichText::new(badge)
                                                        .size(10.5)
                                                        .strong()
                                                        .color(badge_col),
                                                );
                                            });
                                    }
                                });
                                let subtitle = format!(
                                    "{} · {} · {}",
                                    song.artist,
                                    song.tech_summary(),
                                    format_duration(song.duration_sec)
                                );
                                ui.label(
                                    RichText::new(subtitle)
                                        .size(11.8)
                                        .color(palette.text_muted),
                                );
                            });

                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                let fav_btn = egui::Button::new(if is_fav { "♥" } else { "♡" })
                                    .selected(is_fav);
                                if ui.add(fav_btn).clicked() {
                                    self.toggle_favorite(&PlayableItem::Local(song.clone()));
                                }
                                if !self.state.local_playlists.is_empty() {
                                    ui.menu_button("+ Lista", |ui| {
                                        let mut changed = false;
                                        for pl in &mut self.state.local_playlists {
                                            if ui.button(&pl.name).clicked() {
                                                if !pl.track_ids.contains(&song.id) {
                                                    pl.track_ids.push(song.id.clone());
                                                    changed = true;
                                                }
                                                ui.close_menu();
                                            }
                                        }
                                        if changed {
                                            self.persist_state();
                                        }
                                    });
                                }
                                if ui
                                    .add(
                                        egui::Button::new(if is_current && self.is_playing {
                                            "Sonando"
                                        } else {
                                            "Reproducir"
                                        })
                                        .fill(palette.accent_end),
                                    )
                                    .clicked()
                                {
                                    self.play_queue(queue_items.clone(), idx);
                                }
                            });
                        });
                    });
                ui.add_space(5.0);
            }
        });
    }

    fn ui_player_screen(&mut self, ui: &mut egui::Ui, palette: &ThemePalette) {
        ui.horizontal(|ui| {
            ui.label(
                RichText::new("Reproductor")
                    .size(24.0)
                    .strong()
                    .color(palette.text_primary),
            );
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if ui
                    .selectable_label(self.show_queue_drawer, "Cola de reproducción")
                    .clicked()
                {
                    self.show_queue_drawer = !self.show_queue_drawer;
                }
                if let Some(PlayableItem::Local(_)) = self.queue.current() {
                    if ui.button("Specs Audio / Hi-Res").clicked() {
                        self.show_audio_specs_modal = true;
                    }
                }
            });
        });

        ui.add_space(12.0);
        let Some(current) = self.queue.current().cloned() else {
            ui.add_space(40.0);
            ui.vertical_centered(|ui| {
                if let Some(tex) = &self.logo_texture {
                    ui.add(
                        egui::Image::new(tex)
                            .fit_to_exact_size(Vec2::splat(160.0))
                            .rounding(Rounding::same(24.0)),
                    );
                }
                ui.add_space(14.0);
                ui.label(
                    RichText::new("Sin música todavía · Elige una canción de Inicio o Biblioteca")
                        .size(16.0)
                        .color(palette.text_muted),
                );
            });
            return;
        };

        let cover_key = Self::cover_key_for_item(&current);
        let cover_tex = self.covers.get(&cover_key).and_then(|o| o.clone());

        ui.columns(if self.show_queue_drawer { 2 } else { 1 }, |cols| {
            let main_ui = &mut cols[0];
            main_ui.vertical_centered(|ui| {
                let art_size = Vec2::splat(250.0);
                let (rect, _) = ui.allocate_exact_size(art_size, Sense::hover());

                if palette.style == ThemeStyle::Vinilo {
                    draw_rotating_vinyl(
                        ui,
                        rect,
                        cover_tex.as_ref().or(self.logo_texture.as_ref()),
                        self.vinyl_angle,
                        palette.accent,
                    );
                } else {
                    let painter = ui.painter();
                    painter.rect_filled(rect, Rounding::same(22.0), palette.card_bg);
                    painter.rect_stroke(
                        rect,
                        Rounding::same(22.0),
                        Stroke::new(1.5, palette.accent),
                    );
                    if let Some(tex) = cover_tex.as_ref().or(self.logo_texture.as_ref()) {
                        let inner = rect.shrink(6.0);
                        painter.image(
                            tex.id(),
                            inner,
                            Rect::from_min_max(Pos2::ZERO, Pos2::new(1.0, 1.0)),
                            Color32::WHITE,
                        );
                    }
                }

                ui.add_space(14.0);
                ui.label(
                    RichText::new(current.title())
                        .size(22.0)
                        .strong()
                        .color(palette.text_primary),
                );
                ui.label(
                    RichText::new(if current.album().is_empty() {
                        current.artist().to_string()
                    } else {
                        format!("{} · {}", current.artist(), current.album())
                    })
                    .size(14.5)
                    .color(palette.text_secondary),
                );

                if let Some(song) = current.local_song() {
                    ui.add_space(6.0);
                    ui.label(
                        RichText::new(song.tech_summary())
                            .size(12.5)
                            .color(palette.accent),
                    );
                }

                ui.add_space(12.0);
                let is_fav = self.is_favorite(&current);
                ui.horizontal(|ui| {
                    if ui
                        .button(if is_fav { "♥ Favorito" } else { "♡ Agregar a favoritos" })
                        .clicked()
                    {
                        self.toggle_favorite(&current);
                    }
                    if ui.button("Ver letras sincronizadas").clicked() {
                        self.active_tab = NavTab::Letras;
                    }
                    if let Some(yt) = current.yt_track() {
                        if ui.button("Guardar M4A local").clicked() {
                            self.download_youtube_track(yt.clone());
                        }
                    }
                });
            });

            if self.show_queue_drawer {
                let q_ui = &mut cols[1];
                q_ui.label(
                    RichText::new(format!(
                        "A continuación ({} en cola)",
                        self.queue.ordered_upcoming().len()
                    ))
                    .size(16.0)
                    .strong()
                    .color(palette.text_secondary),
                );
                q_ui.add_space(8.0);
                let upcoming: Vec<(usize, String, String)> = self
                    .queue
                    .order
                    .iter()
                    .enumerate()
                    .skip(self.queue.cursor + 1)
                    .filter_map(|(order_pos, &item_idx)| {
                        self.queue.items.get(item_idx).map(|it| {
                            (order_pos, it.title().to_string(), it.artist().to_string())
                        })
                    })
                    .collect();

                ScrollArea::vertical().show(q_ui, |ui| {
                    if upcoming.is_empty() {
                        ui.label(
                            RichText::new("No hay más canciones en la cola.")
                                .color(palette.text_muted),
                        );
                    } else {
                        for (order_pos, title, artist) in upcoming {
                            if ui
                                .button(format!("{title} — {artist}"))
                                .clicked()
                            {
                                if self.queue.jump_to_order_pos(order_pos).is_some() {
                                    self.play_current_queue_item();
                                }
                            }
                        }
                    }
                });
            }
        });
    }

    fn ui_lyrics_screen(&mut self, ui: &mut egui::Ui, palette: &ThemePalette) {
        ui.horizontal(|ui| {
            ui.label(
                RichText::new("Letras Sincronizadas")
                    .size(24.0)
                    .strong()
                    .color(palette.text_primary),
            );
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if let Some(item) = self.queue.current().cloned() {
                    let key = item.key();
                    let offset = self.state.lyrics_offsets_ms.get(&key).copied().unwrap_or(0);
                    if ui.button("+0.5s").clicked() {
                        self.state.lyrics_offsets_ms.insert(key.clone(), offset + 500);
                        self.persist_state();
                    }
                    if ui.button("0.0s").clicked() {
                        self.state.lyrics_offsets_ms.insert(key.clone(), 0);
                        self.persist_state();
                    }
                    if ui.button("-0.5s").clicked() {
                        self.state.lyrics_offsets_ms.insert(key.clone(), offset - 500);
                        self.persist_state();
                    }
                    ui.label(
                        RichText::new(format!("Desfase: {:+.1}s", offset as f64 / 1000.0))
                            .size(12.5)
                            .color(palette.text_muted),
                    );
                    ui.checkbox(&mut self.lyrics_auto_scroll, "Auto-scroll");
                }
            });
        });

        ui.add_space(10.0);
        let Some(current) = self.queue.current().cloned() else {
            ui.label(
                RichText::new("Reproduce una canción para cargar sus letras desde LRCLIB.")
                    .color(palette.text_muted),
            );
            return;
        };
        let key = current.key();
        let offset = self.state.lyrics_offsets_ms.get(&key).copied().unwrap_or(0);

        if self.lyrics_loading_key.as_deref() == Some(&key) {
            ui.spinner();
            ui.label("Buscando letras en LRCLIB...");
            return;
        }

        match self.lyrics_cache.get(&key).cloned() {
            None => {
                self.ensure_lyrics_loaded(&current);
            }
            Some(Err(err)) => {
                ui.label(RichText::new(err).color(palette.text_muted));
                if ui.button("Reintentar").clicked() {
                    self.lyrics_cache.remove(&key);
                    self.ensure_lyrics_loaded(&current);
                }
            }
            Some(Ok(lyrics)) => {
                ui.label(
                    RichText::new(format!(
                        "{} — {} · {}",
                        lyrics.track_name, lyrics.artist_name, lyrics.source
                    ))
                    .size(12.5)
                    .color(palette.text_secondary),
                );
                ui.add_space(10.0);

                let active_idx = active_lyric_index(&lyrics.lines, self.pos_sec, offset);
                ScrollArea::vertical().show(ui, |ui| {
                    for (i, line) in lyrics.lines.iter().enumerate() {
                        let is_active = active_idx == Some(i);
                        let color = if is_active {
                            Color32::WHITE
                        } else if active_idx.map(|a| i < a).unwrap_or(false) {
                            palette.text_muted
                        } else {
                            palette.text_secondary
                        };
                        let size = if is_active { 22.0 } else { 16.5 };
                        let text = RichText::new(&line.text).size(size).color(color);
                        let text = if is_active { text.strong() } else { text };

                        let resp = ui.add(
                            egui::Label::new(text).sense(Sense::click()),
                        );
                        if is_active && self.lyrics_auto_scroll && self.is_playing {
                            resp.scroll_to_me(Some(Align::Center));
                        }
                        if resp.clicked() {
                            if let Some(ts) = line.time_sec {
                                let target = (ts - (offset as f64 / 1000.0)).max(0.0);
                                self.pos_sec = target;
                                self.audio.seek_seconds(target);
                            }
                        }
                        ui.add_space(6.0);
                    }
                });
            }
        }
    }

    fn ui_themes_screen(
        &mut self,
        ui: &mut egui::Ui,
        ctx: &egui::Context,
        palette: &ThemePalette,
    ) {
        ui.label(
            RichText::new("Temas y Colores Independientes")
                .size(24.0)
                .strong()
                .color(palette.text_primary),
        );
        ui.label(
            RichText::new(
                "Elige cualquier estilo visual (como Vinilo, AMOLED o Cyberpunk) y combínalo libremente con tu color de acento sin perder el diseño.",
            )
            .size(13.0)
            .color(palette.text_muted),
        );

        ui.add_space(16.0);
        ui.label(
            RichText::new("1. Estilo de diseño")
                .size(16.0)
                .strong()
                .color(palette.text_secondary),
        );
        ui.add_space(8.0);

        ui.horizontal_wrapped(|ui| {
            for style in ThemeStyle::ALL {
                let selected = self.theme.style == style;
                let preview = ThemeSelection {
                    style,
                    accent: self.theme.accent,
                }
                .palette();
                let card = egui::Frame::none()
                    .fill(preview.surface_top)
                    .stroke(Stroke::new(
                        if selected { 2.0 } else { 1.0 },
                        if selected {
                            preview.accent
                        } else {
                            preview.border_color
                        },
                    ))
                    .rounding(Rounding::same(12.0))
                    .inner_margin(egui::Margin::symmetric(14.0, 10.0));
                let resp = card.show(ui, |ui| {
                    ui.set_min_width(145.0);
                    ui.label(
                        RichText::new(style.display_name())
                            .strong()
                            .size(15.0)
                            .color(preview.text_primary),
                    );
                    ui.label(
                        RichText::new(style.subtitle())
                            .size(12.0)
                            .color(preview.accent),
                    );
                });
                if resp.response.interact(Sense::click()).clicked() {
                    self.theme.style = style;
                    let pal = self.theme.palette();
                    apply_egui_visuals(ctx, &pal);
                    self.persist_state();
                }
            }
        });

        ui.add_space(20.0);
        ui.label(
            RichText::new("2. Color de acento")
                .size(16.0)
                .strong()
                .color(palette.text_secondary),
        );
        ui.add_space(8.0);

        ui.horizontal_wrapped(|ui| {
            for color in AccentColor::ALL {
                let selected = self.theme.accent == color;
                let (accent_col, _, _, _) = color.tokens();
                let btn = egui::Button::new(
                    RichText::new(color.display_name())
                        .strong()
                        .color(if selected { Color32::BLACK } else { Color32::WHITE }),
                )
                .fill(if selected {
                    accent_col
                } else {
                    palette.card_bg
                })
                .stroke(Stroke::new(if selected { 2.0 } else { 1.2 }, accent_col))
                .rounding(Rounding::same(20.0))
                .min_size(Vec2::new(108.0, 36.0));
                if ui.add(btn).clicked() {
                    self.theme.accent = color;
                    let pal = self.theme.palette();
                    apply_egui_visuals(ctx, &pal);
                    self.persist_state();
                }
            }
        });
    }

    fn ui_account_screen(&mut self, ui: &mut egui::Ui, palette: &ThemePalette) {
        ui.label(
            RichText::new("Cuenta Firebase y Sincronización")
                .size(24.0)
                .strong()
                .color(palette.text_primary),
        );
        ui.label(
            RichText::new(
                "Sincroniza tus favoritos, listas locales/YouTube, tema y ajustes con la app Android de Gurru Music.",
            )
            .size(13.0)
            .color(palette.text_muted),
        );

        ui.add_space(16.0);

        let fb_ready = firebase::is_firebase_configured();
        if !fb_ready {
            egui::Frame::none()
                .fill(palette.card_bg)
                .stroke(Stroke::new(1.0, palette.accent))
                .rounding(Rounding::same(12.0))
                .inner_margin(egui::Margin::symmetric(14.0, 12.0))
                .show(ui, |ui| {
                    ui.label(
                        RichText::new(
                            "Firebase no está embebido en esta compilación local (faltan GURRU_FIREBASE_API_KEY / GURRU_FIREBASE_PROJECT_ID). Puedes seguir usando respaldos manuales JSON abajo.",
                        )
                        .color(palette.text_secondary),
                    );
                });
            ui.add_space(14.0);
        }

        if let Some(sess) = self.auth.clone() {
            egui::Frame::none()
                .fill(palette.card_bg)
                .stroke(Stroke::new(1.2, palette.accent))
                .rounding(Rounding::same(14.0))
                .inner_margin(egui::Margin::symmetric(16.0, 14.0))
                .show(ui, |ui| {
                    ui.label(
                        RichText::new(format!("Sesión activa: {}", sess.email))
                            .strong()
                            .size(16.0)
                            .color(palette.text_primary),
                    );
                    ui.label(
                        RichText::new(format!("UID: {}", sess.uid))
                            .size(12.0)
                            .color(palette.text_muted),
                    );
                    ui.add_space(12.0);
                    ui.horizontal_wrapped(|ui| {
                        if ui
                            .add_enabled(
                                !self.auth_busy && fb_ready,
                                egui::Button::new("Subir respaldo a la nube")
                                    .fill(palette.accent_end),
                            )
                            .clicked()
                        {
                            self.auth_busy = true;
                            let json_str = build_android_backup_json(&self.state, APP_VERSION);
                            let tx = self.bg_tx.clone();
                            let s = sess.clone();
                            thread::spawn(move || {
                                let res = firebase::upload_cloud_backup(&s, &json_str, APP_VERSION);
                                let _ = tx.send(BgEvent::BackupUploaded(res));
                            });
                        }

                        if ui
                            .add_enabled(
                                !self.auth_busy && fb_ready,
                                egui::Button::new("Restaurar respaldo desde la nube"),
                            )
                            .clicked()
                        {
                            self.auth_busy = true;
                            let tx = self.bg_tx.clone();
                            let s = sess.clone();
                            thread::spawn(move || {
                                let res = firebase::download_cloud_backup(&s);
                                let _ = tx.send(BgEvent::BackupDownloaded(res));
                            });
                        }

                        if ui.button("Cerrar sesión").clicked() {
                            self.auth = None;
                            save_auth_session(&self.paths, None);
                            self.set_banner("Sesión cerrada.", false);
                        }
                    });
                });
        } else {
            egui::Frame::none()
                .fill(palette.card_bg)
                .stroke(Stroke::new(1.0, palette.border_color))
                .rounding(Rounding::same(14.0))
                .inner_margin(egui::Margin::symmetric(16.0, 14.0))
                .show(ui, |ui| {
                    ui.horizontal(|ui| {
                        ui.selectable_value(&mut self.auth_register_mode, false, "Iniciar sesión");
                        ui.selectable_value(&mut self.auth_register_mode, true, "Crear cuenta");
                    });
                    ui.add_space(10.0);
                    ui.label("Correo electrónico:");
                    ui.add(
                        egui::TextEdit::singleline(&mut self.auth_email_input)
                            .desired_width(320.0)
                            .hint_text("tucorreo@ejemplo.com"),
                    );
                    ui.add_space(6.0);
                    ui.label("Contraseña:");
                    ui.add(
                        egui::TextEdit::singleline(&mut self.auth_password_input)
                            .password(true)
                            .desired_width(320.0)
                            .hint_text("Mínimo 6 caracteres"),
                    );
                    ui.add_space(12.0);
                    ui.horizontal(|ui| {
                        let primary_txt = if self.auth_register_mode {
                            "Registrarme"
                        } else {
                            "Entrar"
                        };
                        if ui
                            .add_enabled(
                                !self.auth_busy && fb_ready,
                                egui::Button::new(primary_txt).fill(palette.accent_end),
                            )
                            .clicked()
                        {
                            self.auth_busy = true;
                            let email = self.auth_email_input.clone();
                            let pass = self.auth_password_input.clone();
                            let is_reg = self.auth_register_mode;
                            let tx = self.bg_tx.clone();
                            thread::spawn(move || {
                                let res = if is_reg {
                                    firebase::sign_up_email(&email, &pass)
                                } else {
                                    firebase::sign_in_email(&email, &pass)
                                };
                                let notice = if is_reg {
                                    "Cuenta creada y sesión iniciada."
                                } else {
                                    "Sesión iniciada correctamente."
                                }
                                .to_string();
                                let _ = tx.send(BgEvent::AuthFinished {
                                    result: res,
                                    notice,
                                });
                            });
                        }

                        if ui
                            .add_enabled(
                                !self.auth_busy && fb_ready && !self.auth_email_input.trim().is_empty(),
                                egui::Button::new("Olvidé mi contraseña"),
                            )
                            .clicked()
                        {
                            self.auth_busy = true;
                            let email = self.auth_email_input.clone();
                            let tx = self.bg_tx.clone();
                            thread::spawn(move || {
                                let res = firebase::send_password_reset(&email);
                                let _ = tx.send(BgEvent::PasswordResetFinished(res));
                            });
                        }
                    });
                });
        }

        ui.add_space(18.0);
        ui.label(
            RichText::new("Respaldo local JSON (compatible con Android)")
                .size(16.0)
                .strong()
                .color(palette.text_secondary),
        );
        ui.add_space(8.0);
        ui.horizontal(|ui| {
            if ui.button("Exportar respaldo (.json)").clicked() {
                if let Some(path) = rfd::FileDialog::new()
                    .set_file_name("gurru-music-backup.json")
                    .add_filter("JSON", &["json"])
                    .save_file()
                {
                    let data = build_android_backup_json(&self.state, APP_VERSION);
                    match std::fs::write(&path, data) {
                        Ok(_) => self.set_banner("Respaldo JSON exportado.", false),
                        Err(e) => self.set_banner(format!("Error exportando JSON: {e}"), true),
                    }
                }
            }
            if ui.button("Importar respaldo (.json)").clicked() {
                if let Some(path) = rfd::FileDialog::new()
                    .add_filter("JSON", &["json"])
                    .pick_file()
                {
                    match std::fs::read_to_string(&path)
                        .map_err(|e| format!("No se pudo leer archivo: {e}"))
                        .and_then(|raw| apply_android_backup_json(&mut self.state, &raw))
                    {
                        Ok(_) => {
                            self.theme = ThemeSelection::from_storage(&self.state.theme_key);
                            self.persist_state();
                            self.set_banner("Respaldo JSON importado correctamente.", false);
                        }
                        Err(e) => self.set_banner(e, true),
                    }
                }
            }
        });
    }

    fn ui_bottom_bar(&mut self, ui: &mut egui::Ui, palette: &ThemePalette) {
        ui.horizontal_centered(|ui| {
            // Izquierda: Carátula + Info
            ui.horizontal(|ui| {
                ui.set_min_width(240.0);
                ui.set_max_width(290.0);
                let current = self.queue.current().cloned();
                let tex = current
                    .as_ref()
                    .and_then(|item| self.covers.get(&Self::cover_key_for_item(item)).and_then(|o| o.clone()))
                    .or_else(|| self.logo_texture.clone());
                if let Some(t) = tex {
                    let img_resp = ui.add(
                        egui::Image::new(&t)
                            .fit_to_exact_size(Vec2::splat(52.0))
                            .rounding(Rounding::same(10.0))
                            .sense(Sense::click()),
                    );
                    if img_resp.clicked() {
                        self.active_tab = NavTab::Reproductor;
                    }
                }
                ui.vertical(|ui| {
                    if let Some(item) = current {
                        ui.label(
                            RichText::new(item.title())
                                .strong()
                                .size(13.5)
                                .color(palette.text_primary),
                        );
                        ui.label(
                            RichText::new(item.artist())
                                .size(11.5)
                                .color(palette.text_muted),
                        );
                    } else {
                        ui.label(
                            RichText::new("Elige una canción")
                                .size(13.5)
                                .color(palette.text_muted),
                        );
                    }
                });
            });

            // Centro: Controles y barra de progreso
            ui.vertical_centered(|ui| {
                ui.horizontal(|ui| {
                    let shuffle_btn = egui::Button::new("Aleatorio").selected(self.queue.shuffle);
                    if ui.add(shuffle_btn).clicked() {
                        let next_shuffle = !self.queue.shuffle;
                        self.queue.toggle_shuffle(next_shuffle);
                        self.persist_state();
                    }
                    if ui.button("Anterior").clicked() {
                        self.play_prev_manual();
                    }
                    let play_label = if self.loading_stream_key.is_some() {
                        "..."
                    } else if self.is_playing && !self.is_paused {
                        "Pausar"
                    } else {
                        "Reproducir"
                    };
                    if ui
                        .add(
                            egui::Button::new(
                                RichText::new(play_label).strong().color(Color32::BLACK),
                            )
                            .fill(palette.accent)
                            .min_size(Vec2::new(92.0, 28.0)),
                        )
                        .clicked()
                    {
                        self.toggle_play_pause();
                    }
                    if ui.button("Siguiente").clicked() {
                        self.play_next_manual();
                    }
                    if ui.button(self.queue.repeat_mode.label()).clicked() {
                        self.queue.repeat_mode = self.queue.repeat_mode.cycle();
                        self.persist_state();
                    }
                });

                ui.horizontal(|ui| {
                    let display_pos = self.scrub_value.unwrap_or(self.pos_sec);
                    ui.label(
                        RichText::new(format_duration(display_pos))
                            .size(11.0)
                            .color(palette.text_muted),
                    );
                    let max_dur = self.duration_sec.max(1.0);
                    let mut val = display_pos.clamp(0.0, max_dur);
                    let slider = egui::Slider::new(&mut val, 0.0..=max_dur)
                        .show_value(false)
                        .trailing_fill(true);
                    let resp = ui.add_sized(Vec2::new(280.0, 18.0), slider);
                    if resp.dragged() {
                        self.scrub_value = Some(val);
                    }
                    if resp.drag_stopped() || (resp.changed() && !resp.dragged()) {
                        self.scrub_value = None;
                        self.pos_sec = val;
                        self.audio.seek_seconds(val);
                    }
                    ui.label(
                        RichText::new(format_duration(self.duration_sec))
                            .size(11.0)
                            .color(palette.text_muted),
                    );
                });
            });

            // Derecha: Volumen
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                let mut vol_pct = (self.state.volume * 100.0).round();
                let resp = ui.add_sized(
                    Vec2::new(96.0, 18.0),
                    egui::Slider::new(&mut vol_pct, 0.0..=100.0).show_value(false),
                );
                if resp.changed() {
                    self.state.volume = (vol_pct / 100.0).clamp(0.0, 1.0);
                    self.audio.set_volume(self.state.volume);
                    self.persist_state();
                }
                ui.label(
                    RichText::new(format!("Vol {}%", vol_pct as i32))
                        .size(11.5)
                        .color(palette.text_secondary),
                );
            });
        });
    }

    fn ui_audio_specs_modal(&mut self, ctx: &egui::Context, palette: &ThemePalette) {
        let Some(PlayableItem::Local(song)) = self.queue.current().cloned() else {
            self.show_audio_specs_modal = false;
            return;
        };
        let mut open = self.show_audio_specs_modal;
        egui::Window::new("Detalles Técnicos de Audio")
            .open(&mut open)
            .collapsible(false)
            .resizable(false)
            .show(ctx, |ui| {
                ui.label(
                    RichText::new(&song.title)
                        .strong()
                        .size(16.0)
                        .color(palette.accent),
                );
                ui.add_space(8.0);
                egui::Grid::new("specs_grid").num_columns(2).show(ui, |ui| {
                    ui.label("Formato:");
                    ui.label(&song.format);
                    ui.end_row();
                    ui.label("Clasificación:");
                    ui.label(match song.quality_tier() {
                        AudioQualityTier::HiRes => "HI-RES Lossless (>48 kHz o >16-bit)",
                        AudioQualityTier::Lossless => "Lossless Calidad CD",
                        AudioQualityTier::Standard => "Audio comprimido estándar",
                    });
                    ui.end_row();
                    ui.label("Frecuencia:");
                    ui.label(format!("{} Hz", song.sample_rate_hz));
                    ui.end_row();
                    ui.label("Profundidad:");
                    ui.label(if song.bit_depth > 0 {
                        format!("{}-bit", song.bit_depth)
                    } else {
                        "N/A".to_string()
                    });
                    ui.end_row();
                    ui.label("Bitrate:");
                    ui.label(format!("{} kbps", song.bitrate_kbps));
                    ui.end_row();
                    ui.label("Canales:");
                    ui.label(format!("{}", song.channels));
                    ui.end_row();
                    ui.label("Ruta:");
                    ui.label(song.path.to_string_lossy().as_ref());
                    ui.end_row();
                });
            });
        self.show_audio_specs_modal = open;
    }
}

fn decode_color_image(bytes: &[u8]) -> Option<ColorImage> {
    let img = image::load_from_memory(bytes).ok()?.to_rgba8();
    let size = [img.width() as usize, img.height() as usize];
    Some(ColorImage::from_rgba_unmultiplied(size, img.as_raw()))
}

fn draw_style_backdrop(ui: &egui::Ui, palette: &ThemePalette) {
    let rect = ui.max_rect();
    let painter = ui.painter();
    match palette.style {
        ThemeStyle::Cyberpunk => {
            let line_col = Color32::from_rgba_unmultiplied(
                palette.accent.r(),
                palette.accent.g(),
                palette.accent.b(),
                18,
            );
            let step = 42.0;
            let mut x = rect.left();
            while x < rect.right() {
                painter.line_segment(
                    [Pos2::new(x, rect.top()), Pos2::new(x, rect.bottom())],
                    Stroke::new(1.0, line_col),
                );
                x += step;
            }
            let mut y = rect.top();
            while y < rect.bottom() {
                painter.line_segment(
                    [Pos2::new(rect.left(), y), Pos2::new(rect.right(), y)],
                    Stroke::new(1.0, line_col),
                );
                y += step;
            }
        }
        ThemeStyle::Aurora | ThemeStyle::Bosque | ThemeStyle::Clasico | ThemeStyle::Vinilo => {
            let glow = Color32::from_rgba_unmultiplied(
                palette.accent.r(),
                palette.accent.g(),
                palette.accent.b(),
                14,
            );
            painter.circle_filled(
                Pos2::new(rect.right() - 120.0, rect.top() + 90.0),
                220.0,
                glow,
            );
        }
        ThemeStyle::Amoled => {}
    }
}

fn draw_rotating_vinyl(
    ui: &egui::Ui,
    rect: Rect,
    texture: Option<&TextureHandle>,
    angle: f32,
    accent: Color32,
) {
    let painter = ui.painter();
    let center = rect.center();
    let outer_r = rect.width().min(rect.height()) * 0.49;

    // Disco de vinilo oscuro + surcos concéntricos
    painter.circle_filled(center, outer_r, Color32::from_rgb(16, 16, 18));
    painter.circle_stroke(center, outer_r, Stroke::new(2.0, accent));
    for factor in [0.88, 0.78, 0.68, 0.58] {
        painter.circle_stroke(
            center,
            outer_r * factor,
            Stroke::new(1.0, Color32::from_rgba_unmultiplied(255, 255, 255, 24)),
        );
    }

    // Etiqueta central giratoria con carátula usando Mesh rotado en GPU
    let label_r = outer_r * 0.44;
    if let Some(tex) = texture {
        let mut mesh = Mesh::with_texture(tex.id());
        let (sin_a, cos_a) = angle.sin_cos();
        let corners = [
            Vec2::new(-label_r, -label_r),
            Vec2::new(label_r, -label_r),
            Vec2::new(label_r, label_r),
            Vec2::new(-label_r, label_r),
        ];
        let uvs = [
            Pos2::new(0.0, 0.0),
            Pos2::new(1.0, 0.0),
            Pos2::new(1.0, 1.0),
            Pos2::new(0.0, 1.0),
        ];
        for (c, uv) in corners.iter().zip(uvs.iter()) {
            let rx = c.x * cos_a - c.y * sin_a;
            let ry = c.x * sin_a + c.y * cos_a;
            mesh.vertices.push(egui::epaint::Vertex {
                pos: Pos2::new(center.x + rx, center.y + ry),
                uv: *uv,
                color: Color32::WHITE,
            });
        }
        mesh.add_triangle(0, 1, 2);
        mesh.add_triangle(0, 2, 3);
        painter.add(mesh);
    }

    painter.circle_stroke(center, label_r, Stroke::new(2.0, accent));
    painter.circle_filled(center, outer_r * 0.055, Color32::from_rgb(18, 18, 20));
    painter.circle_stroke(
        center,
        outer_r * 0.055,
        Stroke::new(1.5, Color32::from_rgb(210, 210, 210)),
    );
}
