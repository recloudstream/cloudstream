use std::net::SocketAddr;
use std::sync::Arc;
use hickory_resolver::config::{
    NameServerConfig, NameServerConfigGroup, Protocol, ResolverConfig, ResolverOpts,
};
use hickory_resolver::TokioAsyncResolver;
use reqwest::dns::{Addrs, Name, Resolve, Resolving};
use serde::{Deserialize, Serialize};

/// DNS-over-HTTPS provider options matching CloudStream's network settings.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum DohProvider {
    #[default]
    None,
    Cloudflare,
    Google,
    Quad9,
    AdGuard,
}

impl DohProvider {
    pub fn endpoint(self) -> Option<&'static str> {
        match self {
            Self::None => None,
            Self::Cloudflare => Some("https://cloudflare-dns.com/dns-query"),
            Self::Google => Some("https://dns.google/dns-query"),
            Self::Quad9 => Some("https://dns.quad9.net/dns-query"),
            Self::AdGuard => Some("https://dns.adguard-dns.com/dns-query"),
        }
    }

    pub(crate) fn into_resolver(self) -> Option<Arc<DohDnsResolver>> {
        let config = match self {
            Self::None => return None,
            Self::Cloudflare => ResolverConfig::cloudflare_https(),
            Self::Google => ResolverConfig::google_https(),
            Self::Quad9 => ResolverConfig::quad9_https(),
            Self::AdGuard => {
                let mut group = NameServerConfigGroup::new();
                for ip in ["94.140.14.14", "94.140.15.15"] {
                    if let Ok(addr) = format!("{ip}:443").parse::<SocketAddr>() {
                        let mut ns = NameServerConfig::new(addr, Protocol::Https);
                        ns.tls_dns_name = Some("dns.adguard-dns.com".to_string());
                        group.push(ns);
                    }
                }
                ResolverConfig::from_parts(None, vec![], group)
            }
        };
        let resolver = TokioAsyncResolver::tokio(config, ResolverOpts::default());
        Some(Arc::new(DohDnsResolver { resolver }))
    }
}

pub(crate) struct DohDnsResolver {
    resolver: TokioAsyncResolver,
}

impl Resolve for DohDnsResolver {
    fn resolve(&self, name: Name) -> Resolving {
        let resolver = self.resolver.clone();
        Box::pin(async move {
            let lookup = resolver
                .lookup_ip(name.as_str())
                .await
                .map_err(|e| -> Box<dyn std::error::Error + Send + Sync> { Box::new(e) })?;
            let addrs: Addrs = Box::new(lookup.into_iter().map(|ip| SocketAddr::new(ip, 0)));
            Ok(addrs)
        })
    }
}
