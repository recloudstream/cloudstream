use async_trait::async_trait;
use serde::{Deserialize, Serialize};

use crate::error::RustStreamError;
use crate::models::{ExtractorLink, HomePageResponse, LoadResponse, SearchResponse, SubtitleFile, TvType};

/// Static metadata describing a `MainApi` provider.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ProviderInfo {
    pub name: String,
    pub main_url: String,
    pub lang: String,
    pub supported_types: Vec<TvType>,
    pub has_main_page: bool,
}

/// Request parameters passed to `MainApi::get_main_page`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct MainPageRequest {
    pub name: String,
    pub data: String,
    pub horizontal_images: bool,
}

/// Core content-provider trait (equivalent to CloudStream's `MainAPI`).
#[async_trait]
pub trait MainApi: Send + Sync {
    fn info(&self) -> ProviderInfo;

    async fn get_main_page(
        &self,
        page: u32,
        request: &MainPageRequest,
    ) -> Result<HomePageResponse, RustStreamError>;

    async fn search(&self, query: &str, page: u32) -> Result<Vec<SearchResponse>, RustStreamError>;

    async fn load(&self, url: &str) -> Result<LoadResponse, RustStreamError>;

    async fn load_links(&self, data: &str) -> Result<Vec<ExtractorLink>, RustStreamError>;
}

/// Host-specific stream extractor trait (equivalent to CloudStream's `ExtractorApi`).
#[async_trait]
pub trait ExtractorApi: Send + Sync {
    fn name(&self) -> &str;
    fn main_url(&self) -> &str;
    fn requires_referer(&self) -> bool;

    async fn get_url(
        &self,
        url: &str,
        referer: Option<&str>,
    ) -> Result<(Vec<ExtractorLink>, Vec<SubtitleFile>), RustStreamError>;
}
