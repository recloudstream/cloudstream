use async_trait::async_trait;
use ruststream_core::error::RustStreamError;
use ruststream_core::models::{ExtractorLink, SubtitleFile};
use serde::{Deserialize, Serialize};
use tokio::process::{Child, Command};
use tokio::sync::RwLock;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlaybackState {
    pub is_playing: bool,
    pub position_ms: u64,
    pub duration_ms: u64,
    pub volume: u8,
    pub speed: f32,
    pub active_url: Option<String>,
}

impl Default for PlaybackState {
    fn default() -> Self {
        Self {
            is_playing: false,
            position_ms: 0,
            duration_ms: 0,
            volume: 100,
            speed: 1.0,
            active_url: None,
        }
    }
}

#[derive(Debug, Clone, PartialEq)]
pub enum PlayerCommand {
    Play,
    Pause,
    SeekMs(u64),
    SetSpeed(f32),
    SetVolume(u8),
    Stop,
}

#[async_trait]
pub trait PlayerBackend: Send + Sync {
    async fn load(
        &self,
        link: &ExtractorLink,
        subtitles: &[SubtitleFile],
    ) -> Result<(), RustStreamError>;
    async fn send(&self, cmd: PlayerCommand) -> Result<(), RustStreamError>;
    async fn state(&self) -> PlaybackState;
}

/// Spawns `mpv` with stream headers, referer, and subtitle tracks.
// shortcut: launches external mpv binary instead of linking libmpv/Android Media3 directly; add IPC socket / JNI bridge in Phase 7 UI shell.
pub struct ExternalMpvBackend {
    mpv_bin: String,
    child: RwLock<Option<Child>>,
    state: RwLock<PlaybackState>,
}

impl Default for ExternalMpvBackend {
    fn default() -> Self {
        Self {
            mpv_bin: "mpv".into(),
            child: RwLock::new(None),
            state: RwLock::new(PlaybackState::default()),
        }
    }
}

impl ExternalMpvBackend {
    pub fn build_args(
        link: &ExtractorLink,
        subtitles: &[SubtitleFile],
        start_ms: Option<u64>,
    ) -> Vec<String> {
        let mut args = vec!["--force-window=yes".to_string()];
        if !link.referer.is_empty() {
            args.push(format!("--referrer={}", link.referer));
        }
        if !link.headers.is_empty() {
            let fields: Vec<String> = link
                .headers
                .iter()
                .map(|(k, v)| format!("{k}: {v}"))
                .collect();
            args.push(format!("--http-header-fields={}", fields.join(",")));
        }
        for sub in subtitles {
            args.push(format!("--sub-file={}", sub.url));
        }
        if let Some(ms) = start_ms {
            args.push(format!("--start={}", ms / 1000));
        }
        args.push(link.url.clone());
        args
    }
}

#[async_trait]
impl PlayerBackend for ExternalMpvBackend {
    async fn load(
        &self,
        link: &ExtractorLink,
        subtitles: &[SubtitleFile],
    ) -> Result<(), RustStreamError> {
        let mut guard = self.child.write().await;
        if let Some(mut old) = guard.take() {
            let _ = old.kill().await;
        }
        let args = Self::build_args(link, subtitles, None);
        let child = Command::new(&self.mpv_bin)
            .args(&args)
            .spawn()
            .map_err(|e| RustStreamError::ErrorLoading(format!("spawn mpv: {e}")))?;
        *guard = Some(child);

        let mut st = self.state.write().await;
        st.is_playing = true;
        st.active_url = Some(link.url.clone());
        Ok(())
    }

    async fn send(&self, cmd: PlayerCommand) -> Result<(), RustStreamError> {
        let mut st = self.state.write().await;
        match cmd {
            PlayerCommand::Play => st.is_playing = true,
            PlayerCommand::Pause => st.is_playing = false,
            PlayerCommand::SeekMs(ms) => st.position_ms = ms,
            PlayerCommand::SetSpeed(s) => st.speed = s,
            PlayerCommand::SetVolume(v) => st.volume = v.min(100),
            PlayerCommand::Stop => {
                st.is_playing = false;
                st.active_url = None;
                if let Some(mut old) = self.child.write().await.take() {
                    let _ = old.kill().await;
                }
            }
        }
        Ok(())
    }

    async fn state(&self) -> PlaybackState {
        self.state.read().await.clone()
    }
}

/// Deterministic in-memory `PlayerBackend` for tests and headless verification.
#[derive(Default)]
pub struct InMemoryPlayer {
    state: RwLock<PlaybackState>,
}

#[async_trait]
impl PlayerBackend for InMemoryPlayer {
    async fn load(
        &self,
        link: &ExtractorLink,
        _subtitles: &[SubtitleFile],
    ) -> Result<(), RustStreamError> {
        let mut st = self.state.write().await;
        st.is_playing = true;
        st.position_ms = 0;
        st.active_url = Some(link.url.clone());
        Ok(())
    }

    async fn send(&self, cmd: PlayerCommand) -> Result<(), RustStreamError> {
        let mut st = self.state.write().await;
        match cmd {
            PlayerCommand::Play => st.is_playing = true,
            PlayerCommand::Pause => st.is_playing = false,
            PlayerCommand::SeekMs(ms) => st.position_ms = ms,
            PlayerCommand::SetSpeed(s) => st.speed = s,
            PlayerCommand::SetVolume(v) => st.volume = v.min(100),
            PlayerCommand::Stop => {
                st.is_playing = false;
                st.active_url = None;
            }
        }
        Ok(())
    }

    async fn state(&self) -> PlaybackState {
        self.state.read().await.clone()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use ruststream_core::models::{ExtractorLink, SubtitleFile};

    #[test]
    fn mpv_args_include_referer_headers_and_subtitles() {
        let mut link = ExtractorLink::new("VidSrc", "1080p", "https://cdn.test/v.m3u8", true);
        link.referer = "https://embed.test/".into();
        link.headers.insert("User-Agent".into(), "CustomUA".into());
        let subs = vec![SubtitleFile {
            lang: "en".into(),
            url: "https://cdn.test/en.vtt".into(),
            headers: Default::default(),
        }];

        let args = ExternalMpvBackend::build_args(&link, &subs, Some(15_000));
        assert!(args.contains(&"--referrer=https://embed.test/".to_string()));
        assert!(args.contains(&"--sub-file=https://cdn.test/en.vtt".to_string()));
        assert!(args.contains(&"--start=15".to_string()));
        assert_eq!(args.last().unwrap(), "https://cdn.test/v.m3u8");
    }

    #[tokio::test]
    async fn mock_player_backend_tracks_state_transitions() {
        let player = InMemoryPlayer::default();
        let link = ExtractorLink::new("Mock", "720p", "https://cdn.test/a.mp4", false);
        player.load(&link, &[]).await.unwrap();
        assert!(player.state().await.is_playing);

        player.send(PlayerCommand::SeekMs(30_000)).await.unwrap();
        player.send(PlayerCommand::Pause).await.unwrap();
        let st = player.state().await;
        assert_eq!(st.position_ms, 30_000);
        assert!(!st.is_playing);
    }
}
