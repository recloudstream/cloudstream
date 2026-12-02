use std::sync::Arc;
use ruststream_app::{AppController, AppEvent, AppState};
use ruststream_player::ExternalMpvBackend;
use ruststream_storage::Storage;
use tauri::State;

#[tauri::command]
async fn get_state(ctrl: State<'_, Arc<AppController>>) -> Result<AppState, String> {
    Ok(ctrl.state().await)
}

#[tauri::command]
async fn dispatch(ctrl: State<'_, Arc<AppController>>, event: AppEvent) -> Result<AppState, String> {
    ctrl.dispatch(event).await.map_err(|e| e.to_string())
}

// shortcut: desktop/Android Tauri shell is scaffolded outside the main Cargo workspace until cargo-tauri / Android NDK is installed.
#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    let storage = Arc::new(Storage::open("ruststream.db").expect("open storage"));
    let player = Arc::new(ExternalMpvBackend::default());
    let ctrl = tokio::runtime::Runtime::new()
        .expect("tokio runtime")
        .block_on(AppController::new_with_deps(storage, player))
        .expect("init AppController");

    tauri::Builder::default()
        .manage(Arc::new(ctrl))
        .invoke_handler(tauri::generate_handler![get_state, dispatch])
        .run(tauri::generate_context!())
        .expect("error while running tauri application");
}
