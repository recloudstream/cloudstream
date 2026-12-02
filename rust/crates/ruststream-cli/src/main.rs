mod mock_provider;

use std::sync::Arc;
use clap::{Parser, Subcommand};
use ruststream_core::api::MainPageRequest;
use ruststream_core::registry::ApiHolder;
use ruststream_http::client::{HttpClient, HttpConfig};

use crate::mock_provider::MockProvider;

#[derive(Parser)]
#[command(name = "ruststream-cli", about = "Headless smoke runner for RustStream Core")]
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
    };

    println!("{output}");
    Ok(())
}
