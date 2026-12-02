use std::collections::HashMap;
use std::sync::Arc;
use tokio::sync::RwLock;

use crate::api::{ExtractorApi, MainApi};

/// Thread-safe registry of active `MainApi` providers and `ExtractorApi` hosts.
#[derive(Default, Clone)]
pub struct ApiHolder {
    providers: Arc<RwLock<HashMap<String, Arc<dyn MainApi>>>>,
    extractors: Arc<RwLock<Vec<Arc<dyn ExtractorApi>>>>,
}

impl ApiHolder {
    pub fn new() -> Self {
        Self::default()
    }

    pub async fn register_provider(&self, provider: Arc<dyn MainApi>) {
        let name = provider.info().name;
        self.providers.write().await.insert(name, provider);
    }

    pub async fn register_extractor(&self, extractor: Arc<dyn ExtractorApi>) {
        self.extractors.write().await.push(extractor);
    }

    pub async fn get_provider(&self, name: &str) -> Option<Arc<dyn MainApi>> {
        self.providers.read().await.get(name).cloned()
    }

    pub async fn all_providers(&self) -> Vec<Arc<dyn MainApi>> {
        self.providers.read().await.values().cloned().collect()
    }

    pub async fn find_extractor_for_url(&self, url: &str) -> Option<Arc<dyn ExtractorApi>> {
        let guard = self.extractors.read().await;
        guard
            .iter()
            .find(|ext| url.starts_with(ext.main_url()))
            .cloned()
    }
}

#[cfg(test)]
mod tests {
    use std::sync::Arc;
    use async_trait::async_trait;
    use super::*;
    use crate::api::{ExtractorApi, MainApi, MainPageRequest, ProviderInfo};
    use crate::error::RustStreamError;
    use crate::models::{ExtractorLink, HomePageResponse, LoadResponse, SearchResponse, SubtitleFile, TvType};

    struct DummyProvider;

    #[async_trait]
    impl MainApi for DummyProvider {
        fn info(&self) -> ProviderInfo {
            ProviderInfo {
                name: "Dummy".into(),
                main_url: "https://dummy.test".into(),
                lang: "en".into(),
                supported_types: vec![TvType::Movie],
                has_main_page: true,
            }
        }

        async fn get_main_page(&self, _page: u32, _req: &MainPageRequest) -> Result<HomePageResponse, RustStreamError> {
            Ok(HomePageResponse::default())
        }

        async fn search(&self, _query: &str, _page: u32) -> Result<Vec<SearchResponse>, RustStreamError> {
            Ok(vec![])
        }

        async fn load(&self, _url: &str) -> Result<LoadResponse, RustStreamError> {
            Err(RustStreamError::NotFound("none".into()))
        }

        async fn load_links(&self, _data: &str) -> Result<Vec<ExtractorLink>, RustStreamError> {
            Ok(vec![])
        }
    }

    struct DummyExtractor;

    #[async_trait]
    impl ExtractorApi for DummyExtractor {
        fn name(&self) -> &str { "DummyExt" }
        fn main_url(&self) -> &str { "https://ext.dummy.test" }
        fn requires_referer(&self) -> bool { false }
        async fn get_url(
            &self,
            _url: &str,
            _referer: Option<&str>,
        ) -> Result<(Vec<ExtractorLink>, Vec<SubtitleFile>), RustStreamError> {
            Ok((vec![], vec![]))
        }
    }

    #[tokio::test]
    async fn api_holder_registers_and_queries_providers_concurrently() {
        let holder = ApiHolder::new();
        holder.register_provider(Arc::new(DummyProvider)).await;
        holder.register_extractor(Arc::new(DummyExtractor)).await;

        let (p1, p2, ext) = tokio::join!(
            holder.get_provider("Dummy"),
            holder.all_providers(),
            holder.find_extractor_for_url("https://ext.dummy.test/embed/123"),
        );

        assert!(p1.is_some());
        assert_eq!(p2.len(), 1);
        assert!(ext.is_some());
        assert_eq!(ext.unwrap().name(), "DummyExt");
    }
}
