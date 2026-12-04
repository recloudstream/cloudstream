use std::collections::HashMap;
use std::path::Path;
use std::sync::Mutex;

use rusqlite::{params, Connection, OptionalExtension};
use ruststream_core::error::RustStreamError;
use ruststream_core::models::TvType;
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum WatchStatus {
    Watching,
    Completed,
    OnHold,
    Dropped,
    PlanToWatch,
}

impl WatchStatus {
    fn as_str(self) -> &'static str {
        match self {
            Self::Watching => "Watching",
            Self::Completed => "Completed",
            Self::OnHold => "OnHold",
            Self::Dropped => "Dropped",
            Self::PlanToWatch => "PlanToWatch",
        }
    }

    fn from_str(s: &str) -> Result<Self, RustStreamError> {
        match s {
            "Watching" => Ok(Self::Watching),
            "Completed" => Ok(Self::Completed),
            "OnHold" => Ok(Self::OnHold),
            "Dropped" => Ok(Self::Dropped),
            "PlanToWatch" => Ok(Self::PlanToWatch),
            other => Err(RustStreamError::Parse(format!("unknown WatchStatus `{other}`"))),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Bookmark {
    pub url: String,
    pub api_name: String,
    pub name: String,
    #[serde(rename = "type")]
    pub tv_type: TvType,
    pub poster_url: Option<String>,
    pub watch_status: WatchStatus,
    pub updated_at: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ResumePosition {
    pub media_url: String,
    pub episode_data: String,
    pub position_ms: u64,
    pub duration_ms: u64,
    pub updated_at: i64,
}

#[derive(Debug, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
struct BackupPayload {
    bookmarks: Vec<Bookmark>,
    history: Vec<ResumePosition>,
    settings: HashMap<String, String>,
}

pub const SCHEMA_VERSION: u32 = 1;

/// SQLite-backed persistence for bookmarks, watch history, settings, credentials, and backups.
pub struct Storage {
    conn: Mutex<Connection>,
}

impl Storage {
    pub fn open(path: impl AsRef<Path>) -> Result<Self, RustStreamError> {
        let conn = Connection::open(path).map_err(db_err)?;
        Self::from_conn(conn)
    }

    pub fn open_in_memory() -> Result<Self, RustStreamError> {
        let conn = Connection::open_in_memory().map_err(db_err)?;
        Self::from_conn(conn)
    }

    pub fn schema_version(&self) -> Result<u32, RustStreamError> {
        let conn = self
            .conn
            .lock()
            .map_err(|_| RustStreamError::ErrorLoading("storage mutex poisoned".into()))?;
        conn.query_row("PRAGMA user_version", [], |row| row.get(0))
            .map_err(db_err)
    }

    fn from_conn(conn: Connection) -> Result<Self, RustStreamError> {
        let current: u32 = conn
            .query_row("PRAGMA user_version", [], |row| row.get(0))
            .map_err(db_err)?;
        if current > SCHEMA_VERSION {
            return Err(RustStreamError::ErrorLoading(format!(
                "database schema version {current} is newer than supported {SCHEMA_VERSION}"
            )));
        }
        if current < 1 {
            conn.execute_batch(
                "CREATE TABLE IF NOT EXISTS bookmarks (
                    url TEXT PRIMARY KEY,
                    api_name TEXT NOT NULL,
                    name TEXT NOT NULL,
                    tv_type TEXT NOT NULL,
                    poster_url TEXT,
                    watch_status TEXT NOT NULL,
                    updated_at INTEGER NOT NULL
                );
                CREATE TABLE IF NOT EXISTS history (
                    media_url TEXT PRIMARY KEY,
                    episode_data TEXT NOT NULL,
                    position_ms INTEGER NOT NULL,
                    duration_ms INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL
                );
                CREATE TABLE IF NOT EXISTS settings (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                );
                CREATE TABLE IF NOT EXISTS credentials (
                    provider TEXT PRIMARY KEY,
                    payload TEXT NOT NULL
                );
                PRAGMA user_version = 1;",
            )
            .map_err(db_err)?;
        }
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    fn lock(&self) -> Result<std::sync::MutexGuard<'_, Connection>, RustStreamError> {
        self.conn
            .lock()
            .map_err(|_| RustStreamError::ErrorLoading("storage mutex poisoned".into()))
    }

    pub fn upsert_bookmark(&self, b: &Bookmark) -> Result<(), RustStreamError> {
        let tv_type = serde_json::to_string(&b.tv_type)
            .map_err(|e| RustStreamError::Parse(e.to_string()))?;
        self.lock()?
            .execute(
                "INSERT INTO bookmarks (url, api_name, name, tv_type, poster_url, watch_status, updated_at)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)
                 ON CONFLICT(url) DO UPDATE SET
                   api_name = excluded.api_name,
                   name = excluded.name,
                   tv_type = excluded.tv_type,
                   poster_url = excluded.poster_url,
                   watch_status = excluded.watch_status,
                   updated_at = excluded.updated_at",
                params![
                    b.url,
                    b.api_name,
                    b.name,
                    tv_type,
                    b.poster_url,
                    b.watch_status.as_str(),
                    b.updated_at
                ],
            )
            .map_err(db_err)?;
        Ok(())
    }

    pub fn remove_bookmark(&self, url: &str) -> Result<(), RustStreamError> {
        self.lock()?
            .execute("DELETE FROM bookmarks WHERE url = ?1", params![url])
            .map_err(db_err)?;
        Ok(())
    }

    pub fn list_bookmarks(&self, status: Option<WatchStatus>) -> Result<Vec<Bookmark>, RustStreamError> {
        let conn = self.lock()?;
        let (sql, filter) = match status {
            Some(s) => (
                "SELECT url, api_name, name, tv_type, poster_url, watch_status, updated_at
                 FROM bookmarks WHERE watch_status = ?1 ORDER BY updated_at DESC",
                Some(s.as_str()),
            ),
            None => (
                "SELECT url, api_name, name, tv_type, poster_url, watch_status, updated_at
                 FROM bookmarks ORDER BY updated_at DESC",
                None,
            ),
        };
        let mut stmt = conn.prepare(sql).map_err(db_err)?;
        let rows = match filter {
            Some(s) => stmt.query_map(params![s], row_to_bookmark),
            None => stmt.query_map([], row_to_bookmark),
        }
        .map_err(db_err)?;
        rows.collect::<Result<Vec<_>, _>>().map_err(db_err)
    }

    pub fn set_resume(
        &self,
        media_url: &str,
        episode_data: &str,
        position_ms: u64,
        duration_ms: u64,
        updated_at: i64,
    ) -> Result<(), RustStreamError> {
        self.lock()?
            .execute(
                "INSERT INTO history (media_url, episode_data, position_ms, duration_ms, updated_at)
                 VALUES (?1, ?2, ?3, ?4, ?5)
                 ON CONFLICT(media_url) DO UPDATE SET
                   episode_data = excluded.episode_data,
                   position_ms = excluded.position_ms,
                   duration_ms = excluded.duration_ms,
                   updated_at = excluded.updated_at",
                params![media_url, episode_data, position_ms as i64, duration_ms as i64, updated_at],
            )
            .map_err(db_err)?;
        Ok(())
    }

    pub fn get_resume(&self, media_url: &str) -> Result<Option<ResumePosition>, RustStreamError> {
        self.lock()?
            .query_row(
                "SELECT media_url, episode_data, position_ms, duration_ms, updated_at
                 FROM history WHERE media_url = ?1",
                params![media_url],
                row_to_resume,
            )
            .optional()
            .map_err(db_err)
    }

    pub fn list_history(&self, limit: usize) -> Result<Vec<ResumePosition>, RustStreamError> {
        let conn = self.lock()?;
        let mut stmt = conn
            .prepare(
                "SELECT media_url, episode_data, position_ms, duration_ms, updated_at
                 FROM history ORDER BY updated_at DESC LIMIT ?1",
            )
            .map_err(db_err)?;
        let rows = stmt
            .query_map(params![limit as i64], row_to_resume)
            .map_err(db_err)?;
        rows.collect::<Result<Vec<_>, _>>().map_err(db_err)
    }

    pub fn set_setting(&self, key: &str, value: &str) -> Result<(), RustStreamError> {
        self.lock()?
            .execute(
                "INSERT INTO settings (key, value) VALUES (?1, ?2)
                 ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                params![key, value],
            )
            .map_err(db_err)?;
        Ok(())
    }

    pub fn get_setting(&self, key: &str) -> Result<Option<String>, RustStreamError> {
        self.lock()?
            .query_row(
                "SELECT value FROM settings WHERE key = ?1",
                params![key],
                |r| r.get(0),
            )
            .optional()
            .map_err(db_err)
    }

    // shortcut: stored plaintext in SQLite; encrypt with OS keyring / SQLCipher before shipping auth tokens to users.
    pub fn set_credential(&self, provider: &str, payload: &str) -> Result<(), RustStreamError> {
        self.lock()?
            .execute(
                "INSERT INTO credentials (provider, payload) VALUES (?1, ?2)
                 ON CONFLICT(provider) DO UPDATE SET payload = excluded.payload",
                params![provider, payload],
            )
            .map_err(db_err)?;
        Ok(())
    }

    pub fn get_credential(&self, provider: &str) -> Result<Option<String>, RustStreamError> {
        self.lock()?
            .query_row(
                "SELECT payload FROM credentials WHERE provider = ?1",
                params![provider],
                |r| r.get(0),
            )
            .optional()
            .map_err(db_err)
    }

    pub fn export_backup(&self) -> Result<String, RustStreamError> {
        let bookmarks = self.list_bookmarks(None)?;
        let history = self.list_history(usize::MAX)?;
        let settings = {
            let conn = self.lock()?;
            let mut stmt = conn.prepare("SELECT key, value FROM settings").map_err(db_err)?;
            let rows = stmt
                .query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, String>(1)?)))
                .map_err(db_err)?;
            rows.collect::<Result<HashMap<_, _>, _>>().map_err(db_err)?
        };
        serde_json::to_string_pretty(&BackupPayload {
            bookmarks,
            history,
            settings,
        })
        .map_err(|e| RustStreamError::Parse(e.to_string()))
    }

    pub fn import_backup(&self, json: &str) -> Result<(), RustStreamError> {
        let payload: BackupPayload =
            serde_json::from_str(json).map_err(|e| RustStreamError::Parse(e.to_string()))?;
        for bm in &payload.bookmarks {
            self.upsert_bookmark(bm)?;
        }
        for pos in &payload.history {
            self.set_resume(
                &pos.media_url,
                &pos.episode_data,
                pos.position_ms,
                pos.duration_ms,
                pos.updated_at,
            )?;
        }
        for (k, v) in &payload.settings {
            self.set_setting(k, v)?;
        }
        Ok(())
    }
}

fn db_err(e: rusqlite::Error) -> RustStreamError {
    RustStreamError::ErrorLoading(format!("sqlite error: {e}"))
}

fn row_to_bookmark(r: &rusqlite::Row<'_>) -> rusqlite::Result<Bookmark> {
    let tv_raw: String = r.get(3)?;
    let status_raw: String = r.get(5)?;
    let tv_type: TvType = serde_json::from_str(&tv_raw).map_err(|e| {
        rusqlite::Error::FromSqlConversionFailure(3, rusqlite::types::Type::Text, Box::new(e))
    })?;
    let watch_status = WatchStatus::from_str(&status_raw).map_err(|e| {
        rusqlite::Error::FromSqlConversionFailure(5, rusqlite::types::Type::Text, Box::new(e))
    })?;
    Ok(Bookmark {
        url: r.get(0)?,
        api_name: r.get(1)?,
        name: r.get(2)?,
        tv_type,
        poster_url: r.get(4)?,
        watch_status,
        updated_at: r.get(6)?,
    })
}

fn row_to_resume(r: &rusqlite::Row<'_>) -> rusqlite::Result<ResumePosition> {
    Ok(ResumePosition {
        media_url: r.get(0)?,
        episode_data: r.get(1)?,
        position_ms: r.get::<_, i64>(2)? as u64,
        duration_ms: r.get::<_, i64>(3)? as u64,
        updated_at: r.get(4)?,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use ruststream_core::models::TvType;

    #[test]
    fn bookmark_roundtrip_and_delete() {
        let store = Storage::open_in_memory().unwrap();
        let bm = Bookmark {
            url: "https://mock.test/m/1".into(),
            api_name: "Mock".into(),
            name: "Movie 1".into(),
            tv_type: TvType::Movie,
            poster_url: Some("https://mock.test/p.jpg".into()),
            watch_status: WatchStatus::Watching,
            updated_at: 1000,
        };
        store.upsert_bookmark(&bm).unwrap();
        let list = store.list_bookmarks(Some(WatchStatus::Watching)).unwrap();
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].name, "Movie 1");

        store.remove_bookmark(&bm.url).unwrap();
        assert!(store.list_bookmarks(None).unwrap().is_empty());
    }

    #[test]
    fn resume_position_overwrites_latest_for_media() {
        let store = Storage::open_in_memory().unwrap();
        store
            .set_resume("https://mock.test/s/1", "ep-1", 12_000, 60_000, 100)
            .unwrap();
        store
            .set_resume("https://mock.test/s/1", "ep-2", 45_000, 60_000, 200)
            .unwrap();

        let pos = store.get_resume("https://mock.test/s/1").unwrap().unwrap();
        assert_eq!(pos.episode_data, "ep-2");
        assert_eq!(pos.position_ms, 45_000);
        assert_eq!(store.list_history(10).unwrap().len(), 1);
    }

    #[test]
    fn settings_and_credentials_roundtrip() {
        let store = Storage::open_in_memory().unwrap();
        store.set_setting("doh", "Cloudflare").unwrap();
        assert_eq!(
            store.get_setting("doh").unwrap().as_deref(),
            Some("Cloudflare")
        );

        store
            .set_credential("anilist", r#"{"token":"abc"}"#)
            .unwrap();
        assert_eq!(
            store.get_credential("anilist").unwrap().as_deref(),
            Some(r#"{"token":"abc"}"#)
        );
    }

    #[test]
    fn backup_export_and_import_restores_all_data() {
        let src = Storage::open_in_memory().unwrap();
        src.upsert_bookmark(&Bookmark {
            url: "https://mock.test/a".into(),
            api_name: "Mock".into(),
            name: "Anime A".into(),
            tv_type: TvType::Anime,
            poster_url: None,
            watch_status: WatchStatus::PlanToWatch,
            updated_at: 500,
        })
        .unwrap();
        src.set_resume("https://mock.test/a", "ep-3", 30_000, 120_000, 600)
            .unwrap();
        src.set_setting("theme", "dark").unwrap();

        let json = src.export_backup().unwrap();

        let dst = Storage::open_in_memory().unwrap();
        dst.import_backup(&json).unwrap();
        assert_eq!(dst.list_bookmarks(None).unwrap().len(), 1);
        assert_eq!(
            dst.get_resume("https://mock.test/a")
                .unwrap()
                .unwrap()
                .episode_data,
            "ep-3"
        );
        assert_eq!(dst.get_setting("theme").unwrap().as_deref(), Some("dark"));
    }

    #[test]
    fn schema_version_is_set_and_newer_versions_are_rejected() {
        let db = Storage::open_in_memory().unwrap();
        assert_eq!(db.schema_version().unwrap(), SCHEMA_VERSION);

        let dir = std::env::temp_dir().join(format!("ruststream_mig_test_{}.db", std::process::id()));
        let _ = std::fs::remove_file(&dir);
        {
            let conn = Connection::open(&dir).unwrap();
            conn.execute_batch("PRAGMA user_version = 999;").unwrap();
        }
        assert!(Storage::open(&dir).is_err());
        let _ = std::fs::remove_file(&dir);
    }
}
