use std::collections::HashMap;
use serde::{Deserialize, Serialize};

/// Media category matching CloudStream's `TvType`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Default)]
pub enum TvType {
    #[default]
    Movie,
    TvSeries,
    Anime,
    AnimeMovie,
    Ova,
    Cartoon,
    Documentary,
    Live,
    Nsfw,
    Others,
    Torrent,
    AsianDrama,
    AudioBook,
    CustomMedia,
    Audio,
    Podcast,
}

impl<'de> Deserialize<'de> for TvType {
    fn deserialize<D>(deserializer: D) -> Result<Self, D::Error>
    where
        D: serde::Deserializer<'de>,
    {
        let raw = String::deserialize(deserializer)?;
        Ok(match raw.trim().to_ascii_lowercase().as_str() {
            "movie" => TvType::Movie,
            "tvseries" | "tv_series" | "series" => TvType::TvSeries,
            "anime" => TvType::Anime,
            "animemovie" | "anime_movie" => TvType::AnimeMovie,
            "ova" => TvType::Ova,
            "cartoon" => TvType::Cartoon,
            "documentary" => TvType::Documentary,
            "live" => TvType::Live,
            "nsfw" => TvType::Nsfw,
            "torrent" => TvType::Torrent,
            "asiandrama" | "asian_drama" => TvType::AsianDrama,
            "audiobook" | "audio_book" => TvType::AudioBook,
            "custommedia" | "custom_media" => TvType::CustomMedia,
            "audio" | "music" => TvType::Audio,
            "podcast" => TvType::Podcast,
            _ => TvType::Others,
        })
    }
}

/// Release status of a series or anime.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum ShowStatus {
    Completed,
    Ongoing,
}

/// Audio/subtitle track classification for anime & series.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum DubStatus {
    Subbed,
    Dubbed,
}

/// External tracker identifier names matching CloudStream's `SyncIdName`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum SyncIdName {
    MyAnimeList,
    AniList,
    Imdb,
    Tmdb,
    Simkl,
    Kitsu,
    Trakt,
}

/// Summary card returned from search and home page feeds.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct SearchResponse {
    pub name: String,
    pub url: String,
    pub api_name: String,
    #[serde(rename = "type")]
    pub tv_type: TvType,
    pub poster_url: Option<String>,
    pub poster_headers: HashMap<String, String>,
    pub quality: Option<String>,
    pub year: Option<i32>,
    pub episodes: HashMap<DubStatus, u32>,
}

/// A single playable episode or chapter within a series.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct Episode {
    pub data: String,
    pub name: Option<String>,
    pub season: Option<u32>,
    pub episode: Option<u32>,
    pub poster_url: Option<String>,
    pub description: Option<String>,
    pub rating: Option<f32>,
    pub run_time: Option<u32>,
    pub air_date: Option<i64>,
}

/// Detailed media metadata returned by `MainApi::load`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct LoadResponse {
    pub name: String,
    pub url: String,
    pub api_name: String,
    #[serde(rename = "type")]
    pub tv_type: TvType,
    pub poster_url: Option<String>,
    pub background_poster_url: Option<String>,
    pub plot: Option<String>,
    pub year: Option<i32>,
    pub tags: Vec<String>,
    pub rating: Option<f32>,
    pub duration: Option<u32>,
    pub status: Option<ShowStatus>,
    pub actors: Vec<String>,
    pub recommendations: Vec<SearchResponse>,
    pub episodes: Vec<Episode>,
    pub stream_url: Option<String>,
    pub sync_ids: HashMap<SyncIdName, String>,
}

/// A named horizontal row on the home screen.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct HomePageList {
    pub name: String,
    pub list: Vec<SearchResponse>,
    pub is_horizontal_images: bool,
}

/// Paginated response returned by `MainApi::get_main_page`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct HomePageResponse {
    pub items: Vec<HomePageList>,
    pub has_next: bool,
}

/// Resolved video/audio stream URL produced by a provider or extractor.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct ExtractorLink {
    pub source: String,
    pub name: String,
    pub url: String,
    pub referer: String,
    pub quality: u32,
    pub is_m3u8: bool,
    pub is_dash: bool,
    pub headers: HashMap<String, String>,
}

impl ExtractorLink {
    /// Construct a new `ExtractorLink`, inferring numeric quality (e.g. `"1080p"` -> `1080`) when possible.
    pub fn new(
        source: impl Into<String>,
        name: impl Into<String>,
        url: impl Into<String>,
        is_m3u8: bool,
    ) -> Self {
        let name = name.into();
        let quality = name
            .trim_end_matches(|c: char| !c.is_ascii_digit())
            .parse::<u32>()
            .unwrap_or(0);
        Self {
            source: source.into(),
            name,
            url: url.into(),
            referer: String::new(),
            quality,
            is_m3u8,
            is_dash: false,
            headers: HashMap::new(),
        }
    }
}

/// External subtitle track returned alongside extracted links.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct SubtitleFile {
    pub lang: String,
    pub url: String,
    pub headers: HashMap<String, String>,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn search_response_ignores_unknown_json_fields() {
        let raw = r#"{"name":"Test Movie","url":"/m/1","apiName":"Mock","type":"Movie","extraField":123}"#;
        let parsed: SearchResponse = serde_json::from_str(raw).unwrap();
        assert_eq!(parsed.name, "Test Movie");
        assert_eq!(parsed.url, "/m/1");
        assert_eq!(parsed.api_name, "Mock");
        assert_eq!(parsed.tv_type, TvType::Movie);
    }

    #[test]
    fn extractor_link_defaults_optional_fields() {
        let link = ExtractorLink::new("VidSrc", "1080p", "https://example.com/v.m3u8", true);
        assert_eq!(link.source, "VidSrc");
        assert_eq!(link.name, "1080p");
        assert_eq!(link.quality, 1080);
        assert!(link.is_m3u8);
        assert!(!link.is_dash);
        assert!(link.headers.is_empty());
    }

    #[test]
    fn load_response_roundtrips_json_with_episodes() {
        let ep = Episode {
            data: "ep-1".into(),
            name: Some("Pilot".into()),
            season: Some(1),
            episode: Some(1),
            ..Default::default()
        };
        let load = LoadResponse {
            name: "Show".into(),
            url: "https://example.com/show".into(),
            api_name: "Mock".into(),
            tv_type: TvType::TvSeries,
            episodes: vec![ep],
            ..Default::default()
        };
        let json = serde_json::to_string(&load).unwrap();
        let back: LoadResponse = serde_json::from_str(&json).unwrap();
        assert_eq!(back.episodes.len(), 1);
        assert_eq!(back.episodes[0].season, Some(1));
    }
}
