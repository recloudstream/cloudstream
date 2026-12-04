mod mock_provider;

use std::path::PathBuf;
use std::sync::Arc;
use clap::{Parser, Subcommand};
use ruststream_core::api::{MainApi, MainPageRequest};
use ruststream_core::registry::ApiHolder;
use ruststream_http::client::{HttpClient, HttpConfig};
use ruststream_plugins::declarative::DeclarativeProvider;
use ruststream_plugins::{sha256_hex, PluginEntry, PluginPermissions, WasmPlugin};

use crate::mock_provider::MockProvider;

#[derive(Parser)]
#[command(name = "ruststream-cli", about = "Headless smoke runner & plugin CLI for RustStream")]
struct Cli {
    #[command(subcommand)]
    command: Commands,
}

#[derive(Subcommand)]
enum Commands {
    /// List registered providers
    Providers,
    /// Fetch home page items
    Home {
        #[arg(default_value_t = 1)]
        page: u32,
    },
    /// Search media across the active provider
    Search {
        query: String,
        #[arg(default_value_t = 1)]
        page: u32,
    },
    /// Load media details by URL
    Load { url: String },
    /// Resolve stream links for episode/media data
    Links { data: String },
    /// Tier 1 declarative provider tools
    Provider {
        #[command(subcommand)]
        action: ProviderCmd,
    },
    /// Tier 2 WASM plugin tools
    Plugin {
        #[command(subcommand)]
        action: PluginCmd,
    },
}

#[derive(Subcommand)]
enum ProviderCmd {
    /// Validate a .provider.json file and optionally run search
    Test {
        path: PathBuf,
        #[arg(long)]
        query: Option<String>,
    },
}

#[derive(Subcommand)]
enum PluginCmd {
    /// Scaffold a new WASM plugin crate using ruststream-sdk
    New {
        name: String,
        #[arg(long, default_value = ".")]
        dir: PathBuf,
    },
    /// Test a compiled .wasm plugin locally
    Test {
        wasm: PathBuf,
        #[arg(long)]
        query: Option<String>,
    },
    /// Generate a plugins.json entry with SHA-256 hash for a .wasm file
    Pack {
        wasm: PathBuf,
        #[arg(long)]
        name: String,
        #[arg(long)]
        url: String,
        #[arg(long, default_value_t = 1)]
        version: u32,
    },
}

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let cli = Cli::parse();
    let http = HttpClient::new(HttpConfig::default())?;
    let holder = ApiHolder::new();
    holder
        .register_provider(Arc::new(MockProvider::new(http)))
        .await;

    let provider = holder
        .get_provider("MockProvider")
        .await
        .ok_or("MockProvider not registered")?;

    let output = match cli.command {
        Commands::Providers => {
            let infos: Vec<_> = holder
                .all_providers()
                .await
                .into_iter()
                .map(|p| p.info())
                .collect();
            serde_json::to_string_pretty(&infos)?
        }
        Commands::Home { page } => {
            let res = provider
                .get_main_page(page, &MainPageRequest::default())
                .await?;
            serde_json::to_string_pretty(&res)?
        }
        Commands::Search { query, page } => {
            let res = provider.search(&query, page).await?;
            serde_json::to_string_pretty(&res)?
        }
        Commands::Load { url } => {
            let res = provider.load(&url).await?;
            serde_json::to_string_pretty(&res)?
        }
        Commands::Links { data } => {
            let res = provider.load_links(&data).await?;
            serde_json::to_string_pretty(&res)?
        }
        Commands::Provider { action } => match action {
            ProviderCmd::Test { path, query } => {
                let json = std::fs::read_to_string(&path)?;
                let prov = DeclarativeProvider::from_json(&json)?;
                let info = prov.info();
                if let Some(q) = query {
                    let hits = prov.search(&q, 1).await?;
                    serde_json::to_string_pretty(&serde_json::json!({ "info": info, "search": hits }))?
                } else {
                    serde_json::to_string_pretty(&serde_json::json!({ "valid": true, "info": info }))?
                }
            }
        },
        Commands::Plugin { action } => match action {
            PluginCmd::New { name, dir } => {
                let crate_dir = dir.join(&name);
                std::fs::create_dir_all(crate_dir.join("src"))?;
                let cargo = format!(
                    "[package]\nname = \"{name}\"\nversion = \"0.1.0\"\nedition = \"2021\"\n\n[lib]\ncrate-type = [\"cdylib\"]\n\n[dependencies]\nruststream-sdk = {{ path = \"../rust/crates/ruststream-sdk\" }}\nserde_json = \"1\"\n"
                );
                let lib_rs = format!(
                    "use ruststream_sdk::*;\n\n#[derive(Default)]\npub struct MyProvider;\n\nimpl Provider for MyProvider {{\n    fn info(&self) -> ProviderInfo {{\n        ProviderInfo {{\n            name: \"{name}\".into(),\n            main_url: \"https://example.com\".into(),\n            lang: \"en\".into(),\n            supported_types: vec![\"Movie\".into()],\n            has_main_page: false,\n        }}\n    }}\n    fn get_main_page(&self, _page: u32, _req: MainPageRequest) -> Result<HomePageResponse, String> {{\n        Ok(HomePageResponse::default())\n    }}\n    fn search(&self, _query: &str, _page: u32) -> Result<Vec<SearchResponse>, String> {{\n        Ok(vec![])\n    }}\n    fn load(&self, url: &str) -> Result<LoadResponse, String> {{\n        Ok(LoadResponse {{ name: \"Title\".into(), url: url.into(), api_name: \"{name}\".into(), tv_type: \"Movie\".into(), ..Default::default() }})\n    }}\n    fn load_links(&self, data: &str) -> Result<Vec<ExtractorLink>, String> {{\n        Ok(vec![ExtractorLink {{ source: \"{name}\".into(), name: \"Direct\".into(), url: data.into(), quality: 720, ..Default::default() }}])\n    }}\n}}\n\nexport_provider!(MyProvider);\n"
                );
                std::fs::write(crate_dir.join("Cargo.toml"), cargo)?;
                std::fs::write(crate_dir.join("src/lib.rs"), lib_rs)?;
                serde_json::to_string_pretty(&serde_json::json!({ "created": crate_dir }))?
            }
            PluginCmd::Test { wasm, query } => {
                let bytes = std::fs::read(&wasm)?;
                let plugin = WasmPlugin::from_bytes(&bytes)?;
                let info = plugin.info();
                if let Some(q) = query {
                    let hits = plugin.search(&q, 1).await?;
                    serde_json::to_string_pretty(&serde_json::json!({ "info": info, "search": hits }))?
                } else {
                    serde_json::to_string_pretty(&serde_json::json!({ "info": info }))?
                }
            }
            PluginCmd::Pack { wasm, name, url, version } => {
                let bytes = std::fs::read(&wasm)?;
                let entry = PluginEntry {
                    name: name.clone(),
                    internal_name: name,
                    version,
                    url,
                    sha256: Some(sha256_hex(&bytes)),
                    status: 1,
                    permissions: PluginPermissions::default(),
                    ..Default::default()
                };
                serde_json::to_string_pretty(&vec![entry])?
            }
        },
    };

    println!("{output}");
    Ok(())
}
