use std::collections::HashSet;
use scraper::{Html, Selector};
use serde::de::DeserializeOwned;
use url::Url;

use crate::error::RustStreamError;
use crate::models::ExtractorLink;

/// Resolve a relative or protocol-less URL (`//cdn...`, `/watch/1`) against `base_url`.
pub fn fix_url(base_url: &str, raw: &str) -> Result<String, RustStreamError> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Err(RustStreamError::Parse("empty URL".into()));
    }
    let base = Url::parse(base_url)
        .map_err(|e| RustStreamError::Parse(format!("invalid base URL `{base_url}`: {e}")))?;
    base.join(trimmed)
        .map(|u| u.to_string())
        .map_err(|e| RustStreamError::Parse(format!("failed to join `{trimmed}` to `{base_url}`: {e}")))
}

/// Extract trimmed inner text for all elements matching `css_selector`.
pub fn select_texts(html: &str, css_selector: &str) -> Result<Vec<String>, RustStreamError> {
    let selector = Selector::parse(css_selector)
        .map_err(|e| RustStreamError::Parse(format!("invalid CSS selector `{css_selector}`: {e:?}")))?;
    let doc = Html::parse_document(html);
    Ok(doc
        .select(&selector)
        .map(|el| el.text().collect::<String>().trim().to_string())
        .filter(|s| !s.is_empty())
        .collect())
}

/// Extract attribute values for all elements matching `css_selector`.
pub fn select_attr(
    html: &str,
    css_selector: &str,
    attr: &str,
) -> Result<Vec<String>, RustStreamError> {
    let selector = Selector::parse(css_selector)
        .map_err(|e| RustStreamError::Parse(format!("invalid CSS selector `{css_selector}`: {e:?}")))?;
    let doc = Html::parse_document(html);
    Ok(doc
        .select(&selector)
        .filter_map(|el| el.value().attr(attr).map(|v| v.trim().to_string()))
        .filter(|s| !s.is_empty())
        .collect())
}

/// Deserialize JSON into `T`, mapping errors into `RustStreamError::Parse`.
pub fn parse_json<T: DeserializeOwned>(raw: &str) -> Result<T, RustStreamError> {
    serde_json::from_str(raw).map_err(|e| RustStreamError::Parse(format!("JSON parse error: {e}")))
}

/// Deduplicate `ExtractorLink`s by URL (preserving first seen) and sort by descending quality.
pub fn dedupe_and_sort_links(links: Vec<ExtractorLink>) -> Vec<ExtractorLink> {
    let mut seen = HashSet::new();
    let mut deduped: Vec<ExtractorLink> = links
        .into_iter()
        .filter(|link| !link.url.is_empty() && seen.insert(link.url.clone()))
        .collect();
    deduped.sort_by(|a, b| b.quality.cmp(&a.quality));
    deduped
}

/// Map common language names or codes to IETF BCP-47 tags.
pub fn to_ietf_lang_tag(input: &str) -> Option<&'static str> {
    match input.trim().to_ascii_lowercase().as_str() {
        "en" | "eng" | "english" => Some("en"),
        "ja" | "jpn" | "japanese" => Some("ja"),
        "es" | "spa" | "spanish" => Some("es"),
        "fr" | "fra" | "fre" | "french" => Some("fr"),
        "de" | "deu" | "ger" | "german" => Some("de"),
        "it" | "ita" | "italian" => Some("it"),
        "pt" | "por" | "portuguese" => Some("pt"),
        "ru" | "rus" | "russian" => Some("ru"),
        "ko" | "kor" | "korean" => Some("ko"),
        "zh" | "zho" | "chi" | "chinese" => Some("zh"),
        "ar" | "ara" | "arabic" => Some("ar"),
        "hi" | "hin" | "hindi" => Some("hi"),
        "tr" | "tur" | "turkish" => Some("tr"),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::models::ExtractorLink;

    #[test]
    fn fix_url_handles_relative_protocol_less_and_empty() {
        assert_eq!(
            fix_url("https://example.com/a/b", "//cdn.test/img.jpg").unwrap(),
            "https://cdn.test/img.jpg"
        );
        assert_eq!(
            fix_url("https://example.com", "/watch/1").unwrap(),
            "https://example.com/watch/1"
        );
        assert!(fix_url("https://example.com", "").is_err());
    }

    #[test]
    fn select_texts_and_attr_extract_from_html() {
        let html = r#"<div class="card"><a href="/m/1">Movie One</a></div>"#;
        assert_eq!(select_texts(html, "div.card a").unwrap(), vec!["Movie One"]);
        assert_eq!(select_attr(html, "div.card a", "href").unwrap(), vec!["/m/1"]);
    }

    #[test]
    fn dedupe_and_sort_links_removes_duplicates_and_sorts_desc() {
        let links = vec![
            ExtractorLink::new("A", "720p", "https://cdn.test/720.m3u8", true),
            ExtractorLink::new("A", "1080p", "https://cdn.test/1080.m3u8", true),
            ExtractorLink::new("B", "1080p", "https://cdn.test/1080.m3u8", true),
        ];
        let result = dedupe_and_sort_links(links);
        assert_eq!(result.len(), 2);
        assert_eq!(result[0].quality, 1080);
        assert_eq!(result[1].quality, 720);
        assert!(dedupe_and_sort_links(vec![]).is_empty());
    }

    #[test]
    fn to_ietf_lang_tag_maps_common_languages() {
        assert_eq!(to_ietf_lang_tag("English"), Some("en"));
        assert_eq!(to_ietf_lang_tag("Japanese"), Some("ja"));
        assert_eq!(to_ietf_lang_tag("unknown-lang"), None);
    }
}
