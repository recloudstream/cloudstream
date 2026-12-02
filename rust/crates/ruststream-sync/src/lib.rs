use std::collections::HashMap;
use std::sync::Arc;

use async_trait::async_trait;
use ruststream_core::error::RustStreamError;
use ruststream_core::models::{SyncIdName, TvType};
use ruststream_http::client::HttpClient;
use ruststream_storage::{Bookmark, Storage, WatchStatus};
use serde::{Deserialize, Serialize};
use serde_json::json;
use url::form_urlencoded;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncScore {
    pub status: WatchStatus,
    pub score: Option<f32>,
    pub watched_episodes: Option<u32>,
}

#[async_trait]
pub trait SyncApi: Send + Sync {
    fn id_name(&self) -> SyncIdName;
    fn name(&self) -> &str;
    fn authorize_url(&self, redirect_uri: &str) -> Option<String>;
    async fn get_status(&self, id: &str) -> Result<Option<SyncScore>, RustStreamError>;
    async fn update_status(&self, id: &str, status: &SyncScore) -> Result<(), RustStreamError>;
}

// --- AniList ---

pub struct AniListSync {
    http: HttpClient,
    client_id: String,
    access_token: Option<String>,
}

impl AniListSync {
    pub fn new(http: HttpClient, client_id: impl Into<String>, access_token: Option<String>) -> Self {
        Self {
            http,
            client_id: client_id.into(),
            access_token,
        }
    }
}

#[derive(Deserialize)]
struct AniListResp {
    data: Option<AniListData>,
}
#[derive(Deserialize)]
struct AniListData {
    #[serde(rename = "Media")]
    media: Option<AniListMedia>,
}
#[derive(Deserialize)]
struct AniListMedia {
    #[serde(rename = "mediaListEntry")]
    entry: Option<AniListEntry>,
}
#[derive(Deserialize)]
struct AniListEntry {
    status: String,
    score: Option<f32>,
    progress: Option<u32>,
}

pub fn parse_anilist_entry(raw: &str) -> Result<Option<SyncScore>, RustStreamError> {
    let resp: AniListResp =
        serde_json::from_str(raw).map_err(|e| RustStreamError::Parse(e.to_string()))?;
    let Some(entry) = resp.data.and_then(|d| d.media).and_then(|m| m.entry) else {
        return Ok(None);
    };
    let status = match entry.status.as_str() {
        "CURRENT" | "REPEATING" => WatchStatus::Watching,
        "COMPLETED" => WatchStatus::Completed,
        "PAUSED" => WatchStatus::OnHold,
        "DROPPED" => WatchStatus::Dropped,
        _ => WatchStatus::PlanToWatch,
    };
    Ok(Some(SyncScore {
        status,
        score: entry.score,
        watched_episodes: entry.progress,
    }))
}

#[async_trait]
impl SyncApi for AniListSync {
    fn id_name(&self) -> SyncIdName {
        SyncIdName::AniList
    }

    fn name(&self) -> &str {
        "AniList"
    }

    fn authorize_url(&self, redirect_uri: &str) -> Option<String> {
        let qs: String = form_urlencoded::Serializer::new(String::new())
            .append_pair("client_id", &self.client_id)
            .append_pair("redirect_uri", redirect_uri)
            .append_pair("response_type", "token")
            .finish();
        Some(format!("https://anilist.co/api/v2/oauth/authorize?{qs}"))
    }

    async fn get_status(&self, id: &str) -> Result<Option<SyncScore>, RustStreamError> {
        let token = self
            .access_token
            .as_deref()
            .ok_or_else(|| RustStreamError::Unsupported("AniList not authenticated".into()))?;
        let media_id: i64 = id
            .parse()
            .map_err(|_| RustStreamError::Parse(format!("invalid AniList id `{id}`")))?;
        let body = json!({
            "query": "query($id:Int){Media(id:$id){mediaListEntry{status score progress}}}",
            "variables": { "id": media_id }
        });
        let headers = HashMap::from([("Authorization".into(), format!("Bearer {token}"))]);
        let raw = self
            .http
            .post_json("https://graphql.anilist.co", &body, Some(&headers))
            .await?;
        parse_anilist_entry(&raw)
    }

    async fn update_status(&self, id: &str, score: &SyncScore) -> Result<(), RustStreamError> {
        let token = self
            .access_token
            .as_deref()
            .ok_or_else(|| RustStreamError::Unsupported("AniList not authenticated".into()))?;
        let media_id: i64 = id
            .parse()
            .map_err(|_| RustStreamError::Parse(format!("invalid AniList id `{id}`")))?;
        let status_str = match score.status {
            WatchStatus::Watching => "CURRENT",
            WatchStatus::Completed => "COMPLETED",
            WatchStatus::OnHold => "PAUSED",
            WatchStatus::Dropped => "DROPPED",
            WatchStatus::PlanToWatch => "PLANNING",
        };
        let body = json!({
            "query": "mutation($id:Int,$s:MediaListStatus,$p:Int,$sc:Float){SaveMediaListEntry(mediaId:$id,status:$s,progress:$p,score:$sc){id}}",
            "variables": { "id": media_id, "s": status_str, "p": score.watched_episodes, "sc": score.score }
        });
        let headers = HashMap::from([("Authorization".into(), format!("Bearer {token}"))]);
        self.http
            .post_json("https://graphql.anilist.co", &body, Some(&headers))
            .await?;
        Ok(())
    }
}

// --- MyAnimeList ---

pub struct MalSync {
    http: HttpClient,
    client_id: String,
    access_token: Option<String>,
}

impl MalSync {
    pub fn new(http: HttpClient, client_id: impl Into<String>, access_token: Option<String>) -> Self {
        Self {
            http,
            client_id: client_id.into(),
            access_token,
        }
    }

    pub fn authorize_url(&self, redirect_uri: &str) -> String {
        let qs: String = form_urlencoded::Serializer::new(String::new())
            .append_pair("response_type", "code")
            .append_pair("client_id", &self.client_id)
            .append_pair("redirect_uri", redirect_uri)
            .finish();
        format!("https://myanimelist.net/v1/oauth2/authorize?{qs}")
    }
}

#[derive(Deserialize)]
struct MalNode {
    my_list_status: Option<MalListStatus>,
}
#[derive(Deserialize)]
struct MalListStatus {
    status: String,
    score: Option<f32>,
    num_episodes_watched: Option<u32>,
}

#[async_trait]
impl SyncApi for MalSync {
    fn id_name(&self) -> SyncIdName {
        SyncIdName::MyAnimeList
    }

    fn name(&self) -> &str {
        "MyAnimeList"
    }

    fn authorize_url(&self, redirect_uri: &str) -> Option<String> {
        Some(MalSync::authorize_url(self, redirect_uri))
    }

    async fn get_status(&self, id: &str) -> Result<Option<SyncScore>, RustStreamError> {
        let token = self
            .access_token
            .as_deref()
            .ok_or_else(|| RustStreamError::Unsupported("MAL not authenticated".into()))?;
        let url = format!("https://api.myanimelist.net/v2/anime/{id}?fields=my_list_status");
        let headers = HashMap::from([("Authorization".into(), format!("Bearer {token}"))]);
        let raw = self.http.get_text(&url, Some(&headers)).await?;
        let parsed: MalNode =
            serde_json::from_str(&raw).map_err(|e| RustStreamError::Parse(e.to_string()))?;
        Ok(parsed.my_list_status.map(|s| SyncScore {
            status: match s.status.as_str() {
                "watching" => WatchStatus::Watching,
                "completed" => WatchStatus::Completed,
                "on_hold" => WatchStatus::OnHold,
                "dropped" => WatchStatus::Dropped,
                _ => WatchStatus::PlanToWatch,
            },
            score: s.score,
            watched_episodes: s.num_episodes_watched,
        }))
    }

    async fn update_status(&self, _id: &str, _status: &SyncScore) -> Result<(), RustStreamError> {
        // shortcut: MAL update uses PATCH form-urlencoded; implement when MAL OAuth flow is wired in UI.
        Err(RustStreamError::Unsupported("MAL PATCH update not yet wired".into()))
    }
}

// --- LocalList ---

pub struct LocalListSync {
    storage: Arc<Storage>,
}

impl LocalListSync {
    pub fn new(storage: Arc<Storage>) -> Self {
        Self { storage }
    }
}

#[async_trait]
impl SyncApi for LocalListSync {
    fn id_name(&self) -> SyncIdName {
        SyncIdName::Simkl
    }

    fn name(&self) -> &str {
        "LocalList"
    }

    fn authorize_url(&self, _redirect_uri: &str) -> Option<String> {
        None
    }

    async fn get_status(&self, id: &str) -> Result<Option<SyncScore>, RustStreamError> {
        let found = self
            .storage
            .list_bookmarks(None)?
            .into_iter()
            .find(|b| b.url == id);
        Ok(found.map(|b| SyncScore {
            status: b.watch_status,
            score: None,
            watched_episodes: None,
        }))
    }

    async fn update_status(&self, id: &str, status: &SyncScore) -> Result<(), RustStreamError> {
        let existing = self
            .storage
            .list_bookmarks(None)?
            .into_iter()
            .find(|b| b.url == id);
        let bm = match existing {
            Some(mut b) => {
                b.watch_status = status.status;
                b
            }
            None => Bookmark {
                url: id.to_string(),
                api_name: "LocalList".into(),
                name: id.to_string(),
                tv_type: TvType::Others,
                poster_url: None,
                watch_status: status.status,
                updated_at: 0,
            },
        };
        self.storage.upsert_bookmark(&bm)
    }
}

#[cfg(test)]
mod tests {
    use std::sync::Arc;
    use super::*;
    use ruststream_http::client::{HttpClient, HttpConfig};
    use ruststream_storage::{Storage, WatchStatus};

    #[test]
    fn anilist_parses_graphql_media_list_entry() {
        let raw = r#"{"data":{"Media":{"mediaListEntry":{"status":"CURRENT","score":8.5,"progress":12}}}}"#;
        let parsed = parse_anilist_entry(raw).unwrap().unwrap();
        assert_eq!(parsed.status, WatchStatus::Watching);
        assert_eq!(parsed.score, Some(8.5));
        assert_eq!(parsed.watched_episodes, Some(12));
    }

    #[test]
    fn mal_builds_oauth_authorize_url() {
        let http = HttpClient::new(HttpConfig::default()).unwrap();
        let mal = MalSync::new(http, "client-123", None);
        let url = mal.authorize_url("ruststream://auth/mal");
        assert!(url.starts_with("https://myanimelist.net/v1/oauth2/authorize?"));
        assert!(url.contains("client_id=client-123"));
        assert!(url.contains("redirect_uri=ruststream%3A%2F%2Fauth%2Fmal"));
    }

    #[tokio::test]
    async fn local_list_sync_reads_and_writes_storage() {
        let store = Arc::new(Storage::open_in_memory().unwrap());
        let local = LocalListSync::new(store.clone());

        local
            .update_status(
                "https://mock.test/anime/1",
                &SyncScore {
                    status: WatchStatus::Completed,
                    score: Some(9.0),
                    watched_episodes: Some(24),
                },
            )
            .await
            .unwrap();

        let got = local.get_status("https://mock.test/anime/1").await.unwrap().unwrap();
        assert_eq!(got.status, WatchStatus::Completed);
        assert_eq!(store.list_bookmarks(Some(WatchStatus::Completed)).unwrap().len(), 1);
    }
}
