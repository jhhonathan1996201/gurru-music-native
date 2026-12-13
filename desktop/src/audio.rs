use crate::models::{PlayableItem, RepeatMode};
use rand::seq::SliceRandom;
use rodio::{Decoder, OutputStream, Sink, Source};
use std::fs::File;
use std::io::BufReader;
use std::path::PathBuf;
use std::sync::mpsc::{self, Receiver, Sender};
use std::thread;
use std::time::{Duration, Instant};

#[derive(Debug, Clone)]
pub enum AudioCommand {
    LoadAndPlay {
        key: String,
        path: PathBuf,
        volume: f32,
    },
    Pause,
    Resume,
    Stop,
    SeekSeconds(f64),
    SetVolume(f32),
}

#[derive(Debug, Clone)]
pub enum AudioEvent {
    Loaded {
        key: String,
        duration_sec: Option<f64>,
    },
    Position {
        key: String,
        pos_sec: f64,
        paused: bool,
    },
    Ended {
        key: String,
    },
    Error {
        key: String,
        message: String,
    },
}

pub struct AudioEngineHandle {
    cmd_tx: Sender<AudioCommand>,
    pub evt_rx: Receiver<AudioEvent>,
}

impl AudioEngineHandle {
    pub fn spawn() -> Self {
        let (cmd_tx, cmd_rx) = mpsc::channel::<AudioCommand>();
        let (evt_tx, evt_rx) = mpsc::channel::<AudioEvent>();

        thread::Builder::new()
            .name("gurru-audio-engine".to_string())
            .spawn(move || audio_thread_loop(cmd_rx, evt_tx))
            .expect("No se pudo iniciar el hilo de audio");

        Self { cmd_tx, evt_rx }
    }

    pub fn load_and_play(&self, key: String, path: PathBuf, volume: f32) {
        let _ = self
            .cmd_tx
            .send(AudioCommand::LoadAndPlay { key, path, volume });
    }

    pub fn pause(&self) {
        let _ = self.cmd_tx.send(AudioCommand::Pause);
    }

    pub fn resume(&self) {
        let _ = self.cmd_tx.send(AudioCommand::Resume);
    }

    pub fn stop(&self) {
        let _ = self.cmd_tx.send(AudioCommand::Stop);
    }

    pub fn seek_seconds(&self, sec: f64) {
        let _ = self.cmd_tx.send(AudioCommand::SeekSeconds(sec.max(0.0)));
    }

    pub fn set_volume(&self, volume: f32) {
        let _ = self.cmd_tx.send(AudioCommand::SetVolume(volume.clamp(0.0, 1.0)));
    }
}

fn audio_thread_loop(cmd_rx: Receiver<AudioCommand>, evt_tx: Sender<AudioEvent>) {
    let stream_res = OutputStream::try_default();
    let (_stream, handle) = match stream_res {
        Ok(pair) => pair,
        Err(e) => {
            let _ = evt_tx.send(AudioEvent::Error {
                key: String::new(),
                message: format!("No se pudo inicializar dispositivo de audio: {e}"),
            });
            return;
        }
    };

    let mut sink: Option<Sink> = None;
    let mut current_key: Option<String> = None;
    let mut current_volume: f32 = 0.85;
    let mut last_tick = Instant::now();

    loop {
        while let Ok(cmd) = cmd_rx.try_recv() {
            match cmd {
                AudioCommand::LoadAndPlay { key, path, volume } => {
                    current_volume = volume.clamp(0.0, 1.0);
                    if let Some(old) = sink.take() {
                        old.stop();
                    }
                    current_key = None;

                    match File::open(&path) {
                        Ok(file) => match Decoder::new(BufReader::new(file)) {
                            Ok(decoder) => {
                                let duration_sec =
                                    decoder.total_duration().map(|d| d.as_secs_f64());
                                match Sink::try_new(&handle) {
                                    Ok(new_sink) => {
                                        new_sink.set_volume(current_volume);
                                        new_sink.append(decoder);
                                        new_sink.play();
                                        current_key = Some(key.clone());
                                        sink = Some(new_sink);
                                        let _ = evt_tx.send(AudioEvent::Loaded {
                                            key,
                                            duration_sec,
                                        });
                                    }
                                    Err(e) => {
                                        let _ = evt_tx.send(AudioEvent::Error {
                                            key,
                                            message: format!("Error abriendo canal de audio: {e}"),
                                        });
                                    }
                                }
                            }
                            Err(e) => {
                                let _ = evt_tx.send(AudioEvent::Error {
                                    key,
                                    message: format!("Formato no soportado o archivo dañado: {e}"),
                                });
                            }
                        },
                        Err(e) => {
                            let _ = evt_tx.send(AudioEvent::Error {
                                key,
                                message: format!("No se pudo abrir archivo: {e}"),
                            });
                        }
                    }
                }
                AudioCommand::Pause => {
                    if let Some(s) = sink.as_ref() {
                        s.pause();
                    }
                }
                AudioCommand::Resume => {
                    if let Some(s) = sink.as_ref() {
                        s.play();
                    }
                }
                AudioCommand::Stop => {
                    if let Some(s) = sink.take() {
                        s.stop();
                    }
                    current_key = None;
                }
                AudioCommand::SeekSeconds(sec) => {
                    if let Some(s) = sink.as_ref() {
                        let target = Duration::from_secs_f64(sec.max(0.0));
                        let _ = s.try_seek(target);
                        if let Some(k) = current_key.as_ref() {
                            let _ = evt_tx.send(AudioEvent::Position {
                                key: k.clone(),
                                pos_sec: s.get_pos().as_secs_f64(),
                                paused: s.is_paused(),
                            });
                        }
                    }
                }
                AudioCommand::SetVolume(vol) => {
                    current_volume = vol.clamp(0.0, 1.0);
                    if let Some(s) = sink.as_ref() {
                        s.set_volume(current_volume);
                    }
                }
            }
        }

        if last_tick.elapsed() >= Duration::from_millis(120) {
            last_tick = Instant::now();
            if let (Some(s), Some(k)) = (sink.as_ref(), current_key.clone()) {
                if s.empty() {
                    sink = None;
                    current_key = None;
                    let _ = evt_tx.send(AudioEvent::Ended { key: k });
                } else {
                    let _ = evt_tx.send(AudioEvent::Position {
                        key: k,
                        pos_sec: s.get_pos().as_secs_f64(),
                        paused: s.is_paused(),
                    });
                }
            }
        }

        thread::sleep(Duration::from_millis(25));
    }
}

#[derive(Debug, Clone, Default)]
pub struct PlaybackQueue {
    pub items: Vec<PlayableItem>,
    pub order: Vec<usize>,
    pub cursor: usize,
    pub shuffle: bool,
    pub repeat_mode: RepeatMode,
}

impl Default for RepeatMode {
    fn default() -> Self {
        RepeatMode::Off
    }
}

impl PlaybackQueue {
    pub fn set_queue(&mut self, items: Vec<PlayableItem>, start_index: usize, shuffle: bool) {
        self.items = items;
        self.shuffle = shuffle;
        self.rebuild_order(start_index);
    }

    pub fn toggle_shuffle(&mut self, shuffle: bool) {
        if self.shuffle == shuffle {
            return;
        }
        let active_item_idx = self.current_item_index().unwrap_or(0);
        self.shuffle = shuffle;
        self.rebuild_order(active_item_idx);
    }

    fn rebuild_order(&mut self, active_item_idx: usize) {
        self.order.clear();
        if self.items.is_empty() {
            self.cursor = 0;
            return;
        }
        let clamped_start = active_item_idx.min(self.items.len() - 1);
        if self.shuffle {
            let mut rest: Vec<usize> = (0..self.items.len())
                .filter(|&i| i != clamped_start)
                .collect();
            let mut rng = rand::thread_rng();
            rest.shuffle(&mut rng);
            self.order.push(clamped_start);
            self.order.extend(rest);
            self.cursor = 0;
        } else {
            self.order = (0..self.items.len()).collect();
            self.cursor = clamped_start;
        }
    }

    pub fn append_unique_items(&mut self, extra: Vec<PlayableItem>) {
        for item in extra {
            let key = item.key();
            if self.items.iter().any(|existing| existing.key() == key) {
                continue;
            }
            let idx = self.items.len();
            self.items.push(item);
            self.order.push(idx);
        }
    }

    pub fn current_item_index(&self) -> Option<usize> {
        self.order.get(self.cursor).copied()
    }

    pub fn current(&self) -> Option<&PlayableItem> {
        let idx = self.current_item_index()?;
        self.items.get(idx)
    }

    pub fn ordered_upcoming(&self) -> Vec<(usize, &PlayableItem)> {
        if self.order.is_empty() || self.cursor + 1 >= self.order.len() {
            return Vec::new();
        }
        self.order[self.cursor + 1..]
            .iter()
            .filter_map(|&idx| self.items.get(idx).map(|it| (idx, it)))
            .collect()
    }

    pub fn jump_to_order_pos(&mut self, order_pos: usize) -> Option<&PlayableItem> {
        if order_pos < self.order.len() {
            self.cursor = order_pos;
            return self.current();
        }
        None
    }

    pub fn jump_to_item_index(&mut self, item_idx: usize) -> Option<&PlayableItem> {
        if let Some(pos) = self.order.iter().position(|&idx| idx == item_idx) {
            self.cursor = pos;
            return self.current();
        }
        None
    }

    pub fn next_on_complete(&mut self) -> Option<&PlayableItem> {
        if self.order.is_empty() {
            return None;
        }
        match self.repeat_mode {
            RepeatMode::One => self.current(),
            RepeatMode::All => {
                self.cursor = (self.cursor + 1) % self.order.len();
                self.current()
            }
            RepeatMode::Off => {
                if self.cursor + 1 < self.order.len() {
                    self.cursor += 1;
                    self.current()
                } else {
                    None
                }
            }
        }
    }

    pub fn next_manual(&mut self) -> Option<&PlayableItem> {
        if self.order.is_empty() {
            return None;
        }
        if self.cursor + 1 < self.order.len() {
            self.cursor += 1;
            self.current()
        } else if self.repeat_mode == RepeatMode::All || self.repeat_mode == RepeatMode::One {
            self.cursor = 0;
            self.current()
        } else {
            None
        }
    }

    pub fn prev_manual(&mut self) -> Option<&PlayableItem> {
        if self.order.is_empty() {
            return None;
        }
        if self.cursor > 0 {
            self.cursor -= 1;
            self.current()
        } else if self.repeat_mode == RepeatMode::All {
            self.cursor = self.order.len() - 1;
            self.current()
        } else {
            self.current()
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::models::YoutubeSearchResult;

    fn yt(id: &str) -> PlayableItem {
        PlayableItem::Youtube(YoutubeSearchResult {
            video_id: id.to_string(),
            title: id.to_string(),
            artist: "Art".to_string(),
            duration_sec: 120.0,
            thumbnail_url: None,
            album: String::new(),
        })
    }

    #[test]
    fn queue_advances_respecting_repeat_modes() {
        let mut q = PlaybackQueue::default();
        q.set_queue(vec![yt("a"), yt("b"), yt("c")], 0, false);

        assert_eq!(q.current().unwrap().key(), "yt:a");
        assert_eq!(q.next_on_complete().unwrap().key(), "yt:b");
        assert_eq!(q.next_on_complete().unwrap().key(), "yt:c");
        assert!(q.next_on_complete().is_none());

        q.repeat_mode = RepeatMode::One;
        assert_eq!(q.next_on_complete().unwrap().key(), "yt:c");

        q.repeat_mode = RepeatMode::All;
        assert_eq!(q.next_on_complete().unwrap().key(), "yt:a");
    }

    #[test]
    fn queue_append_unique_skips_duplicates() {
        let mut q = PlaybackQueue::default();
        q.set_queue(vec![yt("a"), yt("b")], 0, false);
        q.append_unique_items(vec![yt("b"), yt("c")]);
        assert_eq!(q.items.len(), 3);
        assert_eq!(q.ordered_upcoming().len(), 2);
    }
}
