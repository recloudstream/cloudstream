#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

fn main() {
    ruststream_tauri_lib::run();
}
