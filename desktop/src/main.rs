#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod app;
mod audio;
mod firebase;
mod lyrics;
mod models;
mod scanner;
mod storage;
mod theme;
mod youtube;

use app::GurruDesktopApp;
use eframe::egui::{self, IconData, Vec2};

const LOGO_BYTES: &[u8] = include_bytes!("../assets/logo.png");

fn load_app_icon() -> Option<IconData> {
    let img = image::load_from_memory(LOGO_BYTES).ok()?.to_rgba8();
    let (width, height) = img.dimensions();
    Some(IconData {
        rgba: img.into_raw(),
        width,
        height,
    })
}

fn main() -> eframe::Result<()> {
    let mut viewport = egui::ViewportBuilder::default()
        .with_title("Gurru Music — Desktop Nativo")
        .with_inner_size(Vec2::new(1240.0, 790.0))
        .with_min_inner_size(Vec2::new(920.0, 620.0));

    if let Some(icon) = load_app_icon() {
        viewport = viewport.with_icon(icon);
    }

    let options = eframe::NativeOptions {
        viewport,
        ..Default::default()
    };

    eframe::run_native(
        "Gurru Music Desktop",
        options,
        Box::new(|cc| {
            egui_extras::install_image_loaders(&cc.egui_ctx);
            Ok(Box::new(GurruDesktopApp::new(cc, LOGO_BYTES)))
        }),
    )
}
