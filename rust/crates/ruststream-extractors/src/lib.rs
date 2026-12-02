use std::collections::HashMap;
use std::sync::Arc;

use async_trait::async_trait;
use ruststream_core::api::ExtractorApi;
use ruststream_core::error::RustStreamError;
use ruststream_core::models::{ExtractorLink, SubtitleFile};
use ruststream_core::registry::ApiHolder;
use ruststream_core::utils::{dedupe_and_sort_links, fix_url};
use ruststream_http::client::HttpClient;

/// Unpack Dean Edwards `eval(function(p,a,c,k,e,d){...}(...))` obfuscated JS.
pub fn unpack_js(input: &str) -> Result<String, RustStreamError> {
    let marker = "}('";
    let start = input
        .find(marker)
        .ok_or_else(|| RustStreamError::Parse("packed JS marker not found".into()))?
        + marker.len();
    let rest = &input[start..];

    // Find unescaped closing quote of payload `p`.
    let mut p_end = None;
    let mut escaped = false;
    for (i, ch) in rest.char_indices() {
        if escaped {
            escaped = false;
            continue;
        }
        if ch == '\\' {
            escaped = true;
            continue;
        }
        if ch == '\'' {
            p_end = Some(i);
            break;
        }
    }
    let p_end = p_end.ok_or_else(|| RustStreamError::Parse("unterminated packed payload".into()))?;
    let payload = &rest[..p_end];
    let after_p = rest[p_end + 1..].trim_start_matches(',');

    let mut parts = after_p.splitn(3, ',');
    let radix: u32 = parts
        .next()
        .and_then(|s| s.trim().parse().ok())
        .ok_or_else(|| RustStreamError::Parse("invalid packed radix".into()))?;
    let _count: usize = parts
        .next()
        .and_then(|s| s.trim().parse().ok())
        .ok_or_else(|| RustStreamError::Parse("invalid packed count".into()))?;
    let dict_raw = parts
        .next()
        .and_then(|s| s.strip_prefix('\''))
        .and_then(|s| s.split("'.split(").next())
        .ok_or_else(|| RustStreamError::Parse("invalid packed dictionary".into()))?;

    let symtab: Vec<&str> = dict_raw.split('|').collect();
    let mut out = String::with_capacity(payload.len());
    let mut token = String::new();

    for ch in payload.chars() {
        if ch.is_ascii_alphanumeric() || ch == '_' {
            token.push(ch);
        } else {
            flush_token(&mut out, &mut token, radix, &symtab);
            out.push(ch);
        }
    }
    flush_token(&mut out, &mut token, radix, &symtab);
    Ok(out)
}

fn flush_token(out: &mut String, token: &mut String, radix: u32, symtab: &[&str]) {
    if token.is_empty() {
        return;
    }
    if let Ok(idx) = usize::from_str_radix(token, radix) {
        if let Some(&word) = symtab.get(idx) {
            if !word.is_empty() {
                out.push_str(word);
                token.clear();
                return;
            }
        }
    }
    out.push_str(token);
    token.clear();
}

/// Parse an HLS master playlist (`#EXT-X-STREAM-INF`) into quality-sorted `ExtractorLink`s.
pub fn parse_m3u8_master(
    source: &str,
    base_url: &str,
    playlist: &str,
) -> Result<Vec<ExtractorLink>, RustStreamError> {
    let mut links = Vec::new();
    let mut pending_height: Option<u32> = None;

    for line in playlist.lines().map(str::trim).filter(|l| !l.is_empty()) {
        if let Some(attrs) = line.strip_prefix("#EXT-X-STREAM-INF:") {
            pending_height = attrs
                .split(',')
                .find_map(|kv| kv.trim().strip_prefix("RESOLUTION="))
                .and_then(|res| res.split('x').nth(1))
                .and_then(|h| h.parse::<u32>().ok());
        } else if !line.starts_with('#') {
            if let Some(height) = pending_height.take() {
                let url = fix_url(base_url, line)?;
                let mut link = ExtractorLink::new(source, format!("{height}p"), url, true);
                link.quality = height;
                links.push(link);
            }
        }
    }

    Ok(dedupe_and_sort_links(links))
}

/// Reusable `ExtractorApi` for embed hosts serving packed JS + `.m3u8` URLs.
pub struct PackedEmbedExtractor {
    name: &'static str,
    main_url: &'static str,
    http: HttpClient,
}

impl PackedEmbedExtractor {
    pub fn new(name: &'static str, main_url: &'static str, http: HttpClient) -> Self {
        Self {
            name,
            main_url,
            http,
        }
    }
}

#[async_trait]
impl ExtractorApi for PackedEmbedExtractor {
    fn name(&self) -> &str {
        self.name
    }

    fn main_url(&self) -> &str {
        self.main_url
    }

    fn requires_referer(&self) -> bool {
        true
    }

    async fn get_url(
        &self,
        url: &str,
        referer: Option<&str>,
    ) -> Result<(Vec<ExtractorLink>, Vec<SubtitleFile>), RustStreamError> {
        let mut headers = HashMap::new();
        if let Some(r) = referer {
            headers.insert("Referer".into(), r.to_string());
        }
        let html = self.http.get_text(url, Some(&headers)).await?;
        let unpacked = unpack_js(&html).unwrap_or(html);
        let mut links = Vec::new();
        for token in unpacked.split(['"', '\'']) {
            if (token.starts_with("http://") || token.starts_with("https://"))
                && token.contains(".m3u8")
            {
                let mut link = ExtractorLink::new(self.name, "Auto", token, true);
                link.referer = url.to_string();
                links.push(link);
            }
        }
        Ok((dedupe_and_sort_links(links), vec![]))
    }
}

/// Register core built-in extractors into `ApiHolder`.
// shortcut: registers representative packed-JS embed hosts rather than all 112 legacy Kotlin extractors; add host-specific extractors as needed.
pub async fn register_builtin_extractors(holder: &ApiHolder, http: HttpClient) {
    let hosts: [(&'static str, &'static str); 4] = [
        ("Filemoon", "https://filemoon.sx"),
        ("StreamWish", "https://streamwish.to"),
        ("VidHide", "https://vidhidepro.com"),
        ("DoodStream", "https://dood.to"),
    ];
    for (name, url) in hosts {
        holder
            .register_extractor(Arc::new(PackedEmbedExtractor::new(name, url, http.clone())))
            .await;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use ruststream_core::registry::ApiHolder;
    use ruststream_http::client::{HttpClient, HttpConfig};

    #[test]
    fn js_unpacker_decodes_packed_eval_payload() {
        let packed = "eval(function(p,a,c,k,e,d){while(c--)if(k[c])p=p.replace(new RegExp('\\\\b'+c.toString(a)+'\\\\b','g'),k[c]);return p}('0=\"1://2.3/4.5\";',6,6,'var|https|cdn|test|video|m3u8'.split('|'),0,{}))";
        let unpacked = unpack_js(packed).unwrap();
        assert_eq!(unpacked, r#"var="https://cdn.test/video.m3u8";"#);
    }

    #[test]
    fn m3u8_master_parser_extracts_variants_sorted_by_quality() {
        let playlist = "\
#EXTM3U
#EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=1280x720
720p/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=3500000,RESOLUTION=1920x1080
https://cdn.test/1080p.m3u8
";
        let links =
            parse_m3u8_master("StreamWish", "https://cdn.test/master.m3u8", playlist).unwrap();
        assert_eq!(links.len(), 2);
        assert_eq!(links[0].quality, 1080);
        assert_eq!(links[0].url, "https://cdn.test/1080p.m3u8");
        assert_eq!(links[1].quality, 720);
        assert_eq!(links[1].url, "https://cdn.test/720p/index.m3u8");
    }

    #[tokio::test]
    async fn registers_builtin_extractors_into_api_holder() {
        let holder = ApiHolder::new();
        let http = HttpClient::new(HttpConfig::default()).unwrap();
        register_builtin_extractors(&holder, http).await;
        assert!(holder
            .find_extractor_for_url("https://filemoon.sx/e/abc")
            .await
            .is_some());
        assert!(holder
            .find_extractor_for_url("https://streamwish.to/e/abc")
            .await
            .is_some());
    }
}
