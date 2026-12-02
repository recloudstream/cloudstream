use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Arc;

use reqwest::header::RANGE;
use reqwest::{Client, StatusCode};
use ruststream_core::error::RustStreamError;
use serde::{Deserialize, Serialize};
use tokio::io::AsyncWriteExt;
use tokio::sync::RwLock;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum DownloadState {
    Queued,
    Downloading,
    Paused,
    Completed,
    Failed(String),
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DownloadJob {
    pub id: u64,
    pub url: String,
    pub dest_path: PathBuf,
    pub total_bytes: Option<u64>,
    pub downloaded_bytes: u64,
    pub state: DownloadState,
}

/// Manages HTTP file downloads with partial-file `Range` resume support.
// shortcut: direct HTTP/MP4 download only; HLS `.m3u8` segment muxing can be added via ffmpeg/ts-concat when needed.
pub struct DownloadManager {
    client: Client,
    next_id: AtomicU64,
    jobs: Arc<RwLock<HashMap<u64, DownloadJob>>>,
}

impl DownloadManager {
    pub fn new() -> Result<Self, RustStreamError> {
        let client = Client::builder()
            .use_rustls_tls()
            .build()
            .map_err(|e| RustStreamError::Network(e.to_string()))?;
        Ok(Self::with_client(client))
    }

    pub fn with_client(client: Client) -> Self {
        Self {
            client,
            next_id: AtomicU64::new(1),
            jobs: Arc::new(RwLock::new(HashMap::new())),
        }
    }

    pub async fn get(&self, id: u64) -> Option<DownloadJob> {
        self.jobs.read().await.get(&id).cloned()
    }

    pub async fn list(&self) -> Vec<DownloadJob> {
        self.jobs.read().await.values().cloned().collect()
    }

    pub async fn download_now(
        &self,
        url: &str,
        dest: impl AsRef<Path>,
    ) -> Result<u64, RustStreamError> {
        let id = self.next_id.fetch_add(1, Ordering::Relaxed);
        let dest_path = dest.as_ref().to_path_buf();
        if let Some(parent) = dest_path.parent() {
            tokio::fs::create_dir_all(parent)
                .await
                .map_err(|e| RustStreamError::ErrorLoading(e.to_string()))?;
        }

        let existing_len = tokio::fs::metadata(&dest_path)
            .await
            .map(|m| m.len())
            .unwrap_or(0);

        self.jobs.write().await.insert(
            id,
            DownloadJob {
                id,
                url: url.to_string(),
                dest_path: dest_path.clone(),
                total_bytes: None,
                downloaded_bytes: existing_len,
                state: DownloadState::Downloading,
            },
        );

        let res = self.run_download(id, url, &dest_path, existing_len).await;
        if let Err(ref e) = res {
            if let Some(job) = self.jobs.write().await.get_mut(&id) {
                job.state = DownloadState::Failed(e.to_string());
            }
        }
        res.map(|_| id)
    }

    async fn run_download(
        &self,
        id: u64,
        url: &str,
        dest: &Path,
        existing_len: u64,
    ) -> Result<(), RustStreamError> {
        let mut req = self.client.get(url);
        if existing_len > 0 {
            req = req.header(RANGE, format!("bytes={existing_len}-"));
        }
        let mut resp = req
            .send()
            .await
            .map_err(|e| RustStreamError::Network(e.to_string()))?;

        let status = resp.status();
        if !status.is_success() {
            return Err(RustStreamError::Network(format!("HTTP {status} for {url}")));
        }

        let resume = status == StatusCode::PARTIAL_CONTENT && existing_len > 0;
        let total = resp.content_length().map(|len| {
            if resume {
                existing_len + len
            } else {
                len
            }
        });

        let mut file = if resume {
            tokio::fs::OpenOptions::new()
                .append(true)
                .open(dest)
                .await
        } else {
            tokio::fs::File::create(dest).await
        }
        .map_err(|e| RustStreamError::ErrorLoading(e.to_string()))?;

        let mut downloaded = if resume { existing_len } else { 0 };
        while let Some(chunk) = resp
            .chunk()
            .await
            .map_err(|e| RustStreamError::Network(e.to_string()))?
        {
            file.write_all(&chunk)
                .await
                .map_err(|e| RustStreamError::ErrorLoading(e.to_string()))?;
            downloaded += chunk.len() as u64;
            if let Some(job) = self.jobs.write().await.get_mut(&id) {
                job.total_bytes = total;
                job.downloaded_bytes = downloaded;
            }
        }
        file.flush()
            .await
            .map_err(|e| RustStreamError::ErrorLoading(e.to_string()))?;

        if let Some(job) = self.jobs.write().await.get_mut(&id) {
            job.total_bytes = total.or(Some(downloaded));
            job.downloaded_bytes = downloaded;
            job.state = DownloadState::Completed;
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    use tokio::net::TcpListener;

    #[tokio::test]
    async fn download_manager_streams_file_and_tracks_completed_state() {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move {
            if let Ok((mut sock, _)) = listener.accept().await {
                let mut buf = [0u8; 512];
                let _ = sock.read(&mut buf).await;
                let body = b"hello-ruststream-video";
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    body.len()
                );
                let _ = sock.write_all(resp.as_bytes()).await;
                let _ = sock.write_all(body).await;
            }
        });

        let dest = std::env::temp_dir().join(format!("rs_dl_test_{}.bin", std::process::id()));
        let _ = std::fs::remove_file(&dest);

        let client = Client::builder().no_proxy().build().unwrap();
        let mgr = DownloadManager::with_client(client);
        let id = mgr
            .download_now(&format!("http://{addr}/video.mp4"), &dest)
            .await
            .unwrap();

        let job = mgr.get(id).await.unwrap();
        assert_eq!(job.state, DownloadState::Completed);
        assert_eq!(std::fs::read(&dest).unwrap(), b"hello-ruststream-video");
        let _ = std::fs::remove_file(&dest);
    }
}
