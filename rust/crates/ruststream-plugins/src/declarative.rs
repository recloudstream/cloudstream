use async_trait::async_trait;
use ruststream_core::api::{MainApi, MainPageRequest, ProviderInfo};
use ruststream_core::error::RustStreamError;
use ruststream_core::models::{
    Episode, ExtractorLink, HomePageList, HomePageResponse, LoadResponse, SearchResponse, TvType,
};
use ruststream_core::utils::fix_url;
use ruststream_http::client::{HttpClient, HttpConfig};
use scraper::{ElementRef, Html, Selector};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PageSpec {
    pub url_template: String,
    #[serde(default)]
    pub list_name: Option<String>,
    pub item_selector: String,
    pub name_selector: String,
    pub url_selector: String,
    #[serde(default)]
    pub url_attr: Option<String>,
    #[serde(default)]
    pub poster_selector: Option<String>,
    #[serde(default)]
    pub poster_attr: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LoadSpec {
    pub title_selector: String,
    #[serde(default)]
    pub plot_selector: Option<String>,
    #[serde(default)]
    pub poster_selector: Option<String>,
    #[serde(default)]
    pub episode_selector: Option<String>,
    #[serde(default)]
    pub episode_name_selector: Option<String>,
    #[serde(default)]
    pub episode_url_selector: Option<String>,
    #[serde(default)]
    pub episode_url_attr: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct LinksSpec {
    pub link_selector: Option<String>,
    pub link_attr: Option<String>,
    pub is_m3u8: bool,
    pub quality: Option<u32>,
}

/// Tier 1 declarative provider specification (JSON).
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DeclarativeSpec {
    pub schema_version: u32,
    pub name: String,
    pub main_url: String,
    pub lang: String,
    #[serde(default)]
    pub tv_types: Vec<TvType>,
    #[serde(default)]
    pub main_page: Option<PageSpec>,
    #[serde(default)]
    pub search: Option<PageSpec>,
    #[serde(default)]
    pub load: Option<LoadSpec>,
    #[serde(default)]
    pub load_links: Option<LinksSpec>,
}

impl DeclarativeSpec {
    pub fn from_json(json: &str) -> Result<Self, RustStreamError> {
        let spec: Self =
            serde_json::from_str(json).map_err(|e| RustStreamError::Parse(e.to_string()))?;
        spec.validate()?;
        Ok(spec)
    }

    pub fn validate(&self) -> Result<(), RustStreamError> {
        if self.schema_version != 1 {
            return Err(RustStreamError::Parse(format!(
                "unsupported schemaVersion {}, expected 1",
                self.schema_version
            )));
        }
        if self.name.trim().is_empty() {
            return Err(RustStreamError::Parse("provider `name` cannot be empty".into()));
        }
        if !self.main_url.starts_with("http://") && !self.main_url.starts_with("https://") {
            return Err(RustStreamError::Parse(
                "provider `mainUrl` must start with http:// or https://".into(),
            ));
        }
        for page in [&self.main_page, &self.search].into_iter().flatten() {
            check_selector(&page.item_selector, "itemSelector")?;
            if page.name_selector != "." {
                check_selector(&page.name_selector, "nameSelector")?;
            }
            if page.url_selector != "." {
                check_selector(&page.url_selector, "urlSelector")?;
            }
            if let Some(ref ps) = page.poster_selector {
                check_selector(ps, "posterSelector")?;
            }
        }
        if let Some(ref load) = self.load {
            check_selector(&load.title_selector, "titleSelector")?;
            if let Some(ref s) = load.plot_selector {
                check_selector(s, "plotSelector")?;
            }
            if let Some(ref s) = load.poster_selector {
                check_selector(s, "posterSelector")?;
            }
            if let Some(ref s) = load.episode_selector {
                check_selector(s, "episodeSelector")?;
            }
            if let Some(ref s) = load.episode_name_selector {
                if s != "." {
                    check_selector(s, "episodeNameSelector")?;
                }
            }
            if let Some(ref s) = load.episode_url_selector {
                if s != "." {
                    check_selector(s, "episodeUrlSelector")?;
                }
            }
        }
        if let Some(ref links) = self.load_links {
            if let Some(ref s) = links.link_selector {
                check_selector(s, "linkSelector")?;
            }
        }
        Ok(())
    }
}

fn check_selector(sel: &str, field: &str) -> Result<Selector, RustStreamError> {
    Selector::parse(sel)
        .map_err(|e| RustStreamError::Parse(format!("invalid CSS selector in `{field}`: {e:?}")))
}

fn extract_from_el(el: ElementRef<'_>, selector: &str, attr: Option<&str>) -> Option<String> {
    let target = if selector == "." {
        el
    } else {
        let sel = Selector::parse(selector).ok()?;
        el.select(&sel).next()?
    };
    match attr {
        Some(a) => target.value().attr(a).map(|v| v.trim().to_string()),
        None => {
            let txt = target.text().collect::<Vec<_>>().join("");
            let trimmed = txt.trim();
            if trimmed.is_empty() {
                None
            } else {
                Some(trimmed.to_string())
            }
        }
    }
}

fn render_template(tpl: &str, main_url: &str, query: &str, page: u32) -> String {
    tpl.replace("{mainUrl}", main_url.trim_end_matches('/'))
        .replace("{query}", query)
        .replace("{page}", &page.to_string())
}

/// Runtime interpreter for Tier 1 declarative `.provider.json` specifications.
pub struct DeclarativeProvider {
    spec: DeclarativeSpec,
    http: HttpClient,
}

impl DeclarativeProvider {
    pub fn from_json(json: &str) -> Result<Self, RustStreamError> {
        let spec = DeclarativeSpec::from_json(json)?;
        let http = HttpClient::new(HttpConfig::default())?;
        Ok(Self { spec, http })
    }

    pub fn from_spec(spec: DeclarativeSpec, http: HttpClient) -> Result<Self, RustStreamError> {
        spec.validate()?;
        Ok(Self { spec, http })
    }

    fn parse_items(&self, html: &str, page_spec: &PageSpec) -> Result<Vec<SearchResponse>, RustStreamError> {
        let doc = Html::parse_document(html);
        let item_sel = check_selector(&page_spec.item_selector, "itemSelector")?;
        let url_attr = page_spec.url_attr.as_deref().unwrap_or("href");
        let poster_attr = page_spec.poster_attr.as_deref().unwrap_or("src");
        let default_type = self.spec.tv_types.first().cloned().unwrap_or(TvType::Movie);

        let mut out = Vec::new();
        for item in doc.select(&item_sel) {
            let Some(name) = extract_from_el(item, &page_spec.name_selector, None) else {
                continue;
            };
            let Some(raw_url) = extract_from_el(item, &page_spec.url_selector, Some(url_attr)) else {
                continue;
            };
            let Ok(url) = fix_url(&self.spec.main_url, &raw_url) else {
                continue;
            };
            let poster_url = page_spec
                .poster_selector
                .as_deref()
                .and_then(|ps| extract_from_el(item, ps, Some(poster_attr)))
                .and_then(|p| fix_url(&self.spec.main_url, &p).ok());
            out.push(SearchResponse {
                name,
                url,
                api_name: self.spec.name.clone(),
                tv_type: default_type.clone(),
                poster_url,
                ..Default::default()
            });
        }
        Ok(out)
    }
}

#[async_trait]
impl MainApi for DeclarativeProvider {
    fn info(&self) -> ProviderInfo {
        ProviderInfo {
            name: self.spec.name.clone(),
            main_url: self.spec.main_url.clone(),
            lang: self.spec.lang.clone(),
            supported_types: self.spec.tv_types.clone(),
            has_main_page: self.spec.main_page.is_some(),
        }
    }

    async fn get_main_page(
        &self,
        page: u32,
        _request: &MainPageRequest,
    ) -> Result<HomePageResponse, RustStreamError> {
        let Some(ref page_spec) = self.spec.main_page else {
            return Ok(HomePageResponse::default());
        };
        let url = render_template(&page_spec.url_template, &self.spec.main_url, "", page);
        let html = self.http.get_text(&url, None).await?;
        let list = self.parse_items(&html, page_spec)?;
        Ok(HomePageResponse {
            items: vec![HomePageList {
                name: page_spec
                    .list_name
                    .clone()
                    .unwrap_or_else(|| self.spec.name.clone()),
                list,
                is_horizontal_images: false,
            }],
            has_next: false,
        })
    }

    async fn search(&self, query: &str, page: u32) -> Result<Vec<SearchResponse>, RustStreamError> {
        let Some(ref page_spec) = self.spec.search else {
            return Ok(Vec::new());
        };
        let url = render_template(&page_spec.url_template, &self.spec.main_url, query, page);
        let html = self.http.get_text(&url, None).await?;
        self.parse_items(&html, page_spec)
    }

    async fn load(&self, url: &str) -> Result<LoadResponse, RustStreamError> {
        let Some(ref load_spec) = self.spec.load else {
            return Err(RustStreamError::Unsupported("load not configured".into()));
        };
        let html = self.http.get_text(url, None).await?;
        let doc = Html::parse_document(&html);
        let title_sel = check_selector(&load_spec.title_selector, "titleSelector")?;
        let name = doc
            .select(&title_sel)
            .next()
            .map(|e| e.text().collect::<Vec<_>>().join("").trim().to_string())
            .unwrap_or_else(|| "Untitled".to_string());
        let plot = load_spec
            .plot_selector
            .as_deref()
            .and_then(|s| Selector::parse(s).ok())
            .and_then(|sel| doc.select(&sel).next())
            .map(|e| e.text().collect::<Vec<_>>().join("").trim().to_string());
        let poster_url = load_spec
            .poster_selector
            .as_deref()
            .and_then(|s| Selector::parse(s).ok())
            .and_then(|sel| doc.select(&sel).next())
            .and_then(|e| e.value().attr("src"))
            .and_then(|s| fix_url(&self.spec.main_url, s).ok());

        let mut episodes = Vec::new();
        if let Some(ref ep_sel_str) = load_spec.episode_selector {
            let ep_sel = check_selector(ep_sel_str, "episodeSelector")?;
            let ep_name_sel = load_spec.episode_name_selector.as_deref().unwrap_or(".");
            let ep_url_sel = load_spec.episode_url_selector.as_deref().unwrap_or(".");
            let ep_url_attr = load_spec.episode_url_attr.as_deref().unwrap_or("href");
            for (idx, el) in doc.select(&ep_sel).enumerate() {
                let Some(ep_url) = extract_from_el(el, ep_url_sel, Some(ep_url_attr)) else {
                    continue;
                };
                let Ok(ep_data) = fix_url(&self.spec.main_url, &ep_url) else {
                    continue;
                };
                let ep_name = extract_from_el(el, ep_name_sel, None);
                episodes.push(Episode {
                    data: ep_data,
                    name: ep_name,
                    season: Some(1),
                    episode: Some((idx + 1) as u32),
                    ..Default::default()
                });
            }
        }
        if episodes.is_empty() {
            episodes.push(Episode {
                data: url.to_string(),
                name: Some(name.clone()),
                season: Some(1),
                episode: Some(1),
                ..Default::default()
            });
        }

        Ok(LoadResponse {
            name,
            url: url.to_string(),
            api_name: self.spec.name.clone(),
            tv_type: self.spec.tv_types.first().cloned().unwrap_or(TvType::Movie),
            plot,
            poster_url,
            episodes,
            ..Default::default()
        })
    }

    async fn load_links(&self, data: &str) -> Result<Vec<ExtractorLink>, RustStreamError> {
        let links_spec = self.spec.load_links.clone().unwrap_or_default();
        let Some(ref sel_str) = links_spec.link_selector else {
            return Ok(vec![ExtractorLink::new(
                &self.spec.name,
                links_spec.quality.map(|q| format!("{q}p")).unwrap_or_else(|| "Direct".into()),
                data,
                links_spec.is_m3u8,
            )]);
        };
        let html = self.http.get_text(data, None).await?;
        let doc = Html::parse_document(&html);
        let sel = check_selector(sel_str, "linkSelector")?;
        let attr = links_spec.link_attr.as_deref().unwrap_or("src");
        let mut out = Vec::new();
        for el in doc.select(&sel) {
            if let Some(raw) = el.value().attr(attr) {
                let Ok(url) = fix_url(&self.spec.main_url, raw) else {
                    continue;
                };
                let mut link = ExtractorLink::new(
                    &self.spec.name,
                    links_spec.quality.map(|q| format!("{q}p")).unwrap_or_else(|| "Stream".into()),
                    url,
                    links_spec.is_m3u8,
                );
                if let Some(q) = links_spec.quality {
                    link.quality = q;
                }
                out.push(link);
            }
        }
        Ok(out)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_shipped_declarative_examples() {
        let librivox = include_str!("../../../extensions/declarative/librivox.provider.json");
        DeclarativeSpec::from_json(librivox).unwrap();

        let iptv = include_str!("../../../extensions/declarative/iptv-org.provider.json");
        DeclarativeSpec::from_json(iptv).unwrap();

        let nginx = include_str!("../../../extensions/declarative/nginx-autoindex.provider.json");
        DeclarativeSpec::from_json(nginx).unwrap();
    }

    #[tokio::test]
    async fn declarative_provider_executes_against_mock_html() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        use tokio::net::TcpListener;

        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move {
            for _ in 0..4 {
                if let Ok((mut sock, _)) = listener.accept().await {
                    let mut buf = [0u8; 1024];
                    let n = sock.read(&mut buf).await.unwrap_or(0);
                    let req = String::from_utf8_lossy(&buf[..n]);
                    let body = if req.contains("GET /detail/1") {
                        r#"<html><body><h1>Mock Book</h1><p class="plot">A classic.</p><a class="ep" href="/stream/1.mp3">Chapter 1</a></body></html>"#
                    } else if req.contains("GET /stream/1.mp3") {
                        r#"<html><body><audio src="/media/ch1.mp3"></audio></body></html>"#
                    } else {
                        r#"<html><body><div class="card"><a href="/detail/1">Mock Book</a></div></body></html>"#
                    };
                    let resp = format!(
                        "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                        body.len(),
                        body
                    );
                    let _ = sock.write_all(resp.as_bytes()).await;
                }
            }
        });

        let spec_json = format!(
            r#"{{
                "schemaVersion": 1,
                "name": "MockDec",
                "mainUrl": "http://{addr}",
                "lang": "en",
                "tvTypes": ["AudioBook"],
                "mainPage": {{
                    "urlTemplate": "{{mainUrl}}/page/{{page}}",
                    "itemSelector": ".card",
                    "nameSelector": "a",
                    "urlSelector": "a"
                }},
                "search": {{
                    "urlTemplate": "{{mainUrl}}/search?q={{query}}",
                    "itemSelector": ".card",
                    "nameSelector": "a",
                    "urlSelector": "a"
                }},
                "load": {{
                    "titleSelector": "h1",
                    "plotSelector": ".plot",
                    "episodeSelector": "a.ep"
                }},
                "loadLinks": {{
                    "linkSelector": "audio",
                    "linkAttr": "src",
                    "isM3u8": false
                }}
            }}"#
        );

        let spec = DeclarativeSpec::from_json(&spec_json).unwrap();
        let http = HttpClient::new(HttpConfig {
            use_system_proxy: false,
            ..Default::default()
        })
        .unwrap();
        let prov = DeclarativeProvider::from_spec(spec, http).unwrap();
        let home = prov.get_main_page(1, &MainPageRequest::default()).await.unwrap();
        assert_eq!(home.items[0].list[0].name, "Mock Book");

        let hits = prov.search("mock", 1).await.unwrap();
        assert_eq!(hits.len(), 1);

        let detail = prov.load(&hits[0].url).await.unwrap();
        assert_eq!(detail.plot.as_deref(), Some("A classic."));
        assert_eq!(detail.episodes.len(), 1);

        let links = prov.load_links(&detail.episodes[0].data).await.unwrap();
        assert_eq!(links.len(), 1);
        assert!(links[0].url.ends_with("/media/ch1.mp3"));
    }
}
