use std::collections::HashMap;
use std::time::Duration;
use reqwest::header::{HeaderMap, HeaderName, HeaderValue};
use reqwest::{Client, Method, Proxy, RequestBuilder, StatusCode};
use ruststream_core::error::RustStreamError;
use serde::{Deserialize, Serialize};

use crate::doh::DohProvider;

pub const DEFAULT_USER_AGENT: &str = "RustStream/0.1";
pub const DEFAULT_MAX_BYTES: usize = 32 * 1024 * 1024;

/// Persisted per-provider session (User-Agent + clearance cookies, e.g. from challenge solver).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct ProviderSession {
    pub user_agent: String,
    pub cookies: HashMap<String, String>,
}

impl ProviderSession {
    pub fn apply_to_headers(&self, headers: &mut HashMap<String, String>) {
        if !self.user_agent.is_empty() {
            headers
                .entry("User-Agent".to_string())
                .or_insert_with(|| self.user_agent.clone());
        }
        if !self.cookies.is_empty() {
            let cookie_str: String = self
                .cookies
                .iter()
                .map(|(k, v)| format!("{k}={v}"))
                .collect::<Vec<_>>()
                .join("; ");
            headers
                .entry("Cookie".to_string())
                .or_insert(cookie_str);
        }
    }
}

/// Configuration for `HttpClient`.
#[derive(Debug, Clone)]
pub struct HttpConfig {
    pub user_agent: String,
    pub timeout_secs: u64,
    pub max_retries: u32,
    pub max_bytes: usize,
    pub doh_provider: DohProvider,
    pub proxy_url: Option<String>,
    pub use_system_proxy: bool,
}

impl Default for HttpConfig {
    fn default() -> Self {
        Self {
            user_agent: DEFAULT_USER_AGENT.to_string(),
            timeout_secs: 20,
            max_retries: 2,
            max_bytes: DEFAULT_MAX_BYTES,
            doh_provider: DohProvider::None,
            proxy_url: None,
            use_system_proxy: true,
        }
    }
}

/// Resilient async HTTP client with rustls, cookie persistence, optional DoH, and retries.
#[derive(Clone)]
pub struct HttpClient {
    inner: Client,
    max_retries: u32,
    max_bytes: usize,
}

impl HttpClient {
    pub fn new(config: HttpConfig) -> Result<Self, RustStreamError> {
        let mut builder = Client::builder()
            .use_rustls_tls()
            .cookie_store(true)
            .user_agent(&config.user_agent)
            .timeout(Duration::from_secs(config.timeout_secs));

        if let Some(resolver) = config.doh_provider.into_resolver() {
            builder = builder.dns_resolver(resolver);
        }

        if let Some(proxy_url) = config.proxy_url.as_deref() {
            let proxy = Proxy::all(proxy_url)
                .map_err(|e| RustStreamError::Network(format!("invalid proxy `{proxy_url}`: {e}")))?;
            builder = builder.proxy(proxy);
        } else if !config.use_system_proxy {
            builder = builder.no_proxy();
        }

        let inner = builder
            .build()
            .map_err(|e| RustStreamError::Network(format!("failed to build HTTP client: {e}")))?;

        Ok(Self {
            inner,
            max_retries: config.max_retries,
            max_bytes: config.max_bytes,
        })
    }

    pub async fn get_text(
        &self,
        url: &str,
        headers: Option<&HashMap<String, String>>,
    ) -> Result<String, RustStreamError> {
        self.send_with_retry(Method::GET, url, headers, |req| req).await
    }

    pub async fn get_bytes(&self, url: &str) -> Result<Vec<u8>, RustStreamError> {
        let safe = redact_url(url);
        let mut resp = self
            .inner
            .get(url)
            .send()
            .await
            .map_err(|e| RustStreamError::Network(format!("request failed for {safe}: {}", e.without_url())))?;
        let status = resp.status();
        if !status.is_success() {
            return Err(RustStreamError::Network(format!("HTTP {status} for {safe}")));
        }
        if let Some(len) = resp.content_length() {
            if len as usize > self.max_bytes {
                return Err(RustStreamError::Network(format!(
                    "response Content-Length {len} exceeds cap {} for {safe}",
                    self.max_bytes
                )));
            }
        }
        let mut buf = Vec::new();
        while let Some(chunk) = resp
            .chunk()
            .await
            .map_err(|e| RustStreamError::Network(format!("failed reading bytes for {safe}: {e}")))?
        {
            if buf.len().saturating_add(chunk.len()) > self.max_bytes {
                return Err(RustStreamError::Network(format!(
                    "response body exceeds cap {} for {safe}",
                    self.max_bytes
                )));
            }
            buf.extend_from_slice(&chunk);
        }
        Ok(buf)
    }

    pub async fn post_form(
        &self,
        url: &str,
        form: &HashMap<String, String>,
        headers: Option<&HashMap<String, String>>,
    ) -> Result<String, RustStreamError> {
        self.send_with_retry(Method::POST, url, headers, |req| req.form(form))
            .await
    }

    pub async fn post_json<T: Serialize + ?Sized>(
        &self,
        url: &str,
        body: &T,
        headers: Option<&HashMap<String, String>>,
    ) -> Result<String, RustStreamError> {
        self.send_with_retry(Method::POST, url, headers, |req| req.json(body))
            .await
    }

    pub async fn request_text(
        &self,
        method: &str,
        url: &str,
        headers: Option<&HashMap<String, String>>,
        body: Option<&str>,
    ) -> Result<String, RustStreamError> {
        let method = Method::from_bytes(method.as_bytes())
            .map_err(|e| RustStreamError::Parse(format!("invalid HTTP method `{method}`: {e}")))?;
        self.send_with_retry(method, url, headers, |req| match body {
            Some(b) => req.body(b.to_string()),
            None => req,
        })
        .await
    }

    async fn send_with_retry<F>(
        &self,
        method: Method,
        url: &str,
        headers: Option<&HashMap<String, String>>,
        configure: F,
    ) -> Result<String, RustStreamError>
    where
        F: Fn(RequestBuilder) -> RequestBuilder,
    {
        let header_map = build_header_map(headers)?;
        let safe = redact_url(url);
        let can_retry = is_idempotent(&method);
        let mut last_err = None;

        for attempt in 0..=self.max_retries {
            let req = self.inner.request(method.clone(), url).headers(header_map.clone());
            let req = configure(req);

            match req.send().await {
                Ok(resp) => {
                    let status = resp.status();
                    if status.is_success() {
                        return resp.text().await.map_err(|e| {
                            RustStreamError::Network(format!("failed reading response body: {e}"))
                        });
                    }
                    let err = RustStreamError::Network(format!("HTTP {status} for {safe}"));
                    if !can_retry || !should_retry_status(status) || attempt == self.max_retries {
                        return Err(err);
                    }
                    last_err = Some(err);
                }
                Err(e) => {
                    let err = RustStreamError::Network(format!(
                        "request failed for {safe}: {}",
                        e.without_url()
                    ));
                    if !can_retry || attempt == self.max_retries {
                        return Err(err);
                    }
                    last_err = Some(err);
                }
            }

            let backoff_ms = 150 * (1u64 << attempt.min(4));
            tokio::time::sleep(Duration::from_millis(backoff_ms)).await;
        }

        Err(last_err.unwrap_or_else(|| RustStreamError::Network("unknown HTTP failure".into())))
    }
}

fn is_idempotent(method: &Method) -> bool {
    matches!(
        *method,
        Method::GET | Method::HEAD | Method::PUT | Method::DELETE | Method::OPTIONS
    )
}

fn redact_url(url: &str) -> String {
    url.split(['?', '#']).next().unwrap_or(url).to_string()
}

fn should_retry_status(status: StatusCode) -> bool {
    status.is_server_error() || status == StatusCode::TOO_MANY_REQUESTS
}

fn build_header_map(headers: Option<&HashMap<String, String>>) -> Result<HeaderMap, RustStreamError> {
    let mut map = HeaderMap::new();
    if let Some(hdrs) = headers {
        for (k, v) in hdrs {
            let name = HeaderName::from_bytes(k.as_bytes())
                .map_err(|e| RustStreamError::Parse(format!("invalid header name `{k}`: {e}")))?;
            let val = HeaderValue::from_str(v)
                .map_err(|e| RustStreamError::Parse(format!("invalid header value `{v}`: {e}")))?;
            map.insert(name, val);
        }
    }
    Ok(map)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::doh::DohProvider;
    use ruststream_core::error::RustStreamError;

    #[test]
    fn doh_provider_urls_match_expected_endpoints() {
        assert_eq!(DohProvider::None.endpoint(), None);
        assert_eq!(DohProvider::Cloudflare.endpoint(), Some("https://cloudflare-dns.com/dns-query"));
        assert_eq!(DohProvider::Google.endpoint(), Some("https://dns.google/dns-query"));
        assert_eq!(DohProvider::Quad9.endpoint(), Some("https://dns.quad9.net/dns-query"));
        assert_eq!(DohProvider::AdGuard.endpoint(), Some("https://dns.adguard-dns.com/dns-query"));
    }

    #[tokio::test]
    async fn http_client_returns_network_error_on_unreachable_local_port() {
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        drop(listener);

        let client = HttpClient::new(HttpConfig {
            timeout_secs: 2,
            max_retries: 0,
            use_system_proxy: false,
            ..Default::default()
        })
        .unwrap();

        let err = client
            .get_text(&format!("http://127.0.0.1:{port}/test?token=secret123"), None)
            .await
            .unwrap_err();
        assert!(matches!(err, RustStreamError::Network(_)));
        assert!(!err.to_string().contains("token=secret123"));
    }

    #[tokio::test]
    async fn post_is_not_retried_and_get_bytes_enforces_cap() {
        use std::sync::atomic::{AtomicUsize, Ordering};
        use std::sync::Arc;
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        use tokio::net::TcpListener;

        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let hits = Arc::new(AtomicUsize::new(0));
        let hits_bg = hits.clone();
        tokio::spawn(async move {
            for _ in 0..2 {
                if let Ok((mut sock, _)) = listener.accept().await {
                    let mut buf = [0u8; 512];
                    let _ = sock.read(&mut buf).await;
                    let n = hits_bg.fetch_add(1, Ordering::SeqCst);
                    let resp = if n == 0 {
                        "HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    } else {
                        "HTTP/1.1 200 OK\r\nContent-Length: 100\r\nConnection: close\r\n\r\n0123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789"
                    };
                    let _ = sock.write_all(resp.as_bytes()).await;
                }
            }
        });

        let client = HttpClient::new(HttpConfig {
            max_retries: 2,
            max_bytes: 16,
            use_system_proxy: false,
            ..Default::default()
        })
        .unwrap();

        assert!(client
            .request_text("POST", &format!("http://{addr}/submit"), None, Some("a=1"))
            .await
            .is_err());
        assert_eq!(hits.load(Ordering::SeqCst), 1);

        let err = client
            .get_bytes(&format!("http://{addr}/big"))
            .await
            .unwrap_err();
        assert!(err.to_string().contains("exceeds cap"));
    }
}
