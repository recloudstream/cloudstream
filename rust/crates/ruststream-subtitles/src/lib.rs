use async_trait::async_trait;
use ruststream_core::error::RustStreamError;
use ruststream_core::models::SubtitleFile;
use ruststream_core::utils::to_ietf_lang_tag;
use ruststream_http::client::HttpClient;
use serde::Deserialize;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SubtitleCue {
    pub start_ms: u64,
    pub end_ms: u64,
    pub text: String,
}

/// Parse SRT subtitle text into timed `SubtitleCue`s.
pub fn parse_srt(input: &str) -> Result<Vec<SubtitleCue>, RustStreamError> {
    let normalized = input.replace("\r\n", "\n");
    let mut cues = Vec::new();
    for block in normalized.split("\n\n") {
        let mut lines = block.lines().map(str::trim).filter(|l| !l.is_empty());
        let Some(first) = lines.next() else { continue };
        let time_line = if first.contains("-->") {
            first
        } else {
            let Some(second) = lines.next() else { continue };
            second
        };
        let (start_s, end_s) = time_line
            .split_once("-->")
            .ok_or_else(|| RustStreamError::Parse(format!("invalid SRT timestamp `{time_line}`")))?;
        let text = lines.collect::<Vec<_>>().join("\n");
        cues.push(SubtitleCue {
            start_ms: parse_timestamp_ms(start_s)?,
            end_ms: parse_timestamp_ms(end_s)?,
            text,
        });
    }
    Ok(cues)
}

/// Convert SRT content into WebVTT format for browser/player `<track>` elements.
pub fn srt_to_vtt(input: &str) -> Result<String, RustStreamError> {
    let cues = parse_srt(input)?;
    let mut out = String::from("WEBVTT\n\n");
    for cue in cues {
        out.push_str(&format!(
            "{} --> {}\n{}\n\n",
            format_vtt_ms(cue.start_ms),
            format_vtt_ms(cue.end_ms),
            cue.text
        ));
    }
    Ok(out)
}

fn parse_timestamp_ms(raw: &str) -> Result<u64, RustStreamError> {
    let clean = raw.trim().replace(',', ".");
    let mut parts = clean.split(':');
    let h: u64 = parts
        .next()
        .and_then(|s| s.parse().ok())
        .ok_or_else(|| RustStreamError::Parse(format!("invalid hours in `{raw}`")))?;
    let m: u64 = parts
        .next()
        .and_then(|s| s.parse().ok())
        .ok_or_else(|| RustStreamError::Parse(format!("invalid minutes in `{raw}`")))?;
    let sec_ms = parts
        .next()
        .ok_or_else(|| RustStreamError::Parse(format!("invalid seconds in `{raw}`")))?;
    let (s_str, ms_str) = sec_ms.split_once('.').unwrap_or((sec_ms, "0"));
    let s: u64 = s_str
        .parse()
        .map_err(|_| RustStreamError::Parse(format!("invalid seconds in `{raw}`")))?;
    let ms: u64 = ms_str
        .parse()
        .map_err(|_| RustStreamError::Parse(format!("invalid millis in `{raw}`")))?;
    Ok(((h * 3600 + m * 60 + s) * 1000) + ms)
}

fn format_vtt_ms(total_ms: u64) -> String {
    let ms = total_ms % 1000;
    let total_s = total_ms / 1000;
    let s = total_s % 60;
    let m = (total_s / 60) % 60;
    let h = total_s / 3600;
    format!("{h:02}:{m:02}:{s:02}.{ms:03}")
}

#[derive(Debug, Clone, Default)]
pub struct SubtitleSearchQuery {
    pub query: String,
    pub imdb_id: Option<String>,
    pub lang: Option<String>,
    pub season: Option<u32>,
    pub episode: Option<u32>,
}

#[async_trait]
pub trait SubtitleProvider: Send + Sync {
    fn name(&self) -> &str;
    async fn search(&self, query: &SubtitleSearchQuery) -> Result<Vec<SubtitleFile>, RustStreamError>;
}

#[derive(Deserialize)]
struct SubdlResponse {
    #[serde(default)]
    subtitles: Vec<SubdlEntry>,
}

#[derive(Deserialize)]
struct SubdlEntry {
    #[serde(default)]
    lang: String,
    #[serde(default)]
    url: String,
}

pub fn parse_subdl_response(raw: &str) -> Result<Vec<SubtitleFile>, RustStreamError> {
    let parsed: SubdlResponse =
        serde_json::from_str(raw).map_err(|e| RustStreamError::Parse(e.to_string()))?;
    Ok(parsed
        .subtitles
        .into_iter()
        .filter(|s| !s.url.is_empty())
        .map(|s| {
            let full_url = if s.url.starts_with("http") {
                s.url
            } else {
                format!("https://dl.subdl.com{}", s.url)
            };
            let lang = to_ietf_lang_tag(&s.lang).unwrap_or("en").to_string();
            SubtitleFile {
                lang,
                url: full_url,
                headers: Default::default(),
            }
        })
        .collect())
}

pub struct SubdlClient {
    http: HttpClient,
    api_key: String,
}

impl SubdlClient {
    pub fn new(http: HttpClient, api_key: impl Into<String>) -> Self {
        Self {
            http,
            api_key: api_key.into(),
        }
    }
}

#[async_trait]
impl SubtitleProvider for SubdlClient {
    fn name(&self) -> &str {
        "SubDL"
    }

    async fn search(&self, q: &SubtitleSearchQuery) -> Result<Vec<SubtitleFile>, RustStreamError> {
        let mut url = format!(
            "https://api.subdl.com/api/v1/subtitles?api_key={}&film_name={}",
            self.api_key, q.query
        );
        if let Some(imdb) = &q.imdb_id {
            url.push_str(&format!("&imdb_id={imdb}"));
        }
        if let Some(lang) = &q.lang {
            url.push_str(&format!("&languages={lang}"));
        }
        let body = self.http.get_text(&url, None).await?;
        parse_subdl_response(&body)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_srt_and_converts_to_webvtt() {
        let srt = "1\r\n00:00:01,500 --> 00:00:04,000\r\nHello world\r\n\r\n2\r\n00:00:05,000 --> 00:00:07,250\r\nLine two\r\n";
        let cues = parse_srt(srt).unwrap();
        assert_eq!(cues.len(), 2);
        assert_eq!(cues[0].start_ms, 1500);
        assert_eq!(cues[0].end_ms, 4000);
        assert_eq!(cues[0].text, "Hello world");

        let vtt = srt_to_vtt(srt).unwrap();
        assert!(vtt.starts_with("WEBVTT"));
        assert!(vtt.contains("00:00:01.500 --> 00:00:04.000"));
    }

    #[test]
    fn parses_subdl_json_response() {
        let raw = r#"{"status":true,"subtitles":[{"release_name":"Movie.1080p","lang":"en","url":"/subtitle/123.zip"}]}"#;
        let files = parse_subdl_response(raw).unwrap();
        assert_eq!(files.len(), 1);
        assert_eq!(files[0].lang, "en");
        assert_eq!(files[0].url, "https://dl.subdl.com/subtitle/123.zip");
    }
}
