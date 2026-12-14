use crate::models::NetworkCheckResult;
use reqwest::dns::{Addrs, Name, Resolve, Resolving};
use reqwest::Client;
use serde_json::Value;
use std::collections::HashMap;
use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::sync::{Arc, RwLock};
use std::time::{Duration, Instant};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DnsMode {
    Direct,
    ApiDoh,
}

impl DnsMode {
    pub fn from_str(raw: &str) -> Self {
        if raw.trim().eq_ignore_ascii_case("API_DOH") {
            Self::ApiDoh
        } else {
            Self::Direct
        }
    }

    pub fn as_str(self) -> &'static str {
        match self {
            Self::Direct => "DIRECT",
            Self::ApiDoh => "API_DOH",
        }
    }
}

#[derive(Debug, Clone, Copy)]
struct DohProvider {
    ip: [u8; 4],
    sni: &'static str,
    path: &'static str,
    secondary_client: bool,
}

#[derive(Debug, Clone)]
struct CacheEntry {
    ips: Vec<IpAddr>,
    expires_at: Instant,
}

const CACHE_TTL: Duration = Duration::from_secs(600);
const STATIC_TTL: Duration = Duration::from_secs(90);
const SYSTEM_TTL: Duration = Duration::from_secs(300);
const PROVIDER_COOLDOWN: Duration = Duration::from_secs(45);

const DOH_PROVIDERS: &[DohProvider] = &[
    DohProvider { ip: [1, 1, 1, 1], sni: "cloudflare-dns.com", path: "/dns-query", secondary_client: false },
    DohProvider { ip: [1, 0, 0, 1], sni: "cloudflare-dns.com", path: "/dns-query", secondary_client: true },
    DohProvider { ip: [8, 8, 8, 8], sni: "dns.google", path: "/resolve", secondary_client: false },
    DohProvider { ip: [8, 8, 4, 4], sni: "dns.google", path: "/resolve", secondary_client: true },
    DohProvider { ip: [94, 140, 14, 14], sni: "dns.adguard-dns.com", path: "/resolve", secondary_client: false },
    DohProvider { ip: [94, 140, 15, 15], sni: "dns.adguard-dns.com", path: "/resolve", secondary_client: true },
    DohProvider { ip: [223, 5, 5, 5], sni: "dns.alidns.com", path: "/resolve", secondary_client: false },
    DohProvider { ip: [185, 222, 222, 222], sni: "doh.dns.sb", path: "/dns-query", secondary_client: false },
    DohProvider { ip: [45, 90, 28, 0], sni: "dns.nextdns.io", path: "/dns-query", secondary_client: false },
    DohProvider { ip: [193, 110, 81, 0], sni: "dns0.eu", path: "/dns-query", secondary_client: false },
    DohProvider { ip: [76, 76, 2, 0], sni: "freedns.controld.com", path: "/p0/dns-query", secondary_client: false },
    DohProvider { ip: [116, 202, 176, 26], sni: "doh.libredns.gr", path: "/dns-query", secondary_client: false },
];

fn static_bootstrap(host: &str) -> Option<Vec<IpAddr>> {
    let ips: &[&str] = match host {
        "mptec.dhkrxuzcy.com" => &["104.21.83.57", "172.67.214.241"],
        "ftmrmy.jdfey0cd.com" => &["104.21.77.97", "172.67.206.119"],
        "fuxok.nguvmqhpk.com" => &["104.21.1.145", "172.67.129.108"],
        "eajmnp.hcgv1dt8.com" => &["172.67.215.237", "104.21.16.208"],
        "hinumz.a878kkoyc.com" => &["172.67.140.134", "104.21.94.218"],
        "krdwvd.swcaw7qx.com" => &["172.67.139.240", "104.21.65.29"],
        "osuhk.m3x8o50te.com" => &["172.67.164.28", "104.21.65.148"],
        "oogoy.f30c96w8.com" => &["104.21.36.120", "172.67.193.253"],
        _ => return None,
    };
    Some(ips.iter().filter_map(|s| s.parse::<IpAddr>().ok()).collect())
}

#[derive(Debug)]
pub struct DnsXResolver {
    mode: RwLock<DnsMode>,
    cache: Arc<RwLock<HashMap<String, CacheEntry>>>,
    provider_down_until: RwLock<HashMap<usize, Instant>>,
    doh_primary: Client,
    doh_secondary: Client,
}

impl DnsXResolver {
    pub fn new(initial_mode: DnsMode) -> Arc<Self> {
        let mut primary_builder = Client::builder()
            .connect_timeout(Duration::from_millis(1800))
            .timeout(Duration::from_millis(2500))
            .pool_max_idle_per_host(2);

        let mut secondary_builder = Client::builder()
            .connect_timeout(Duration::from_millis(1800))
            .timeout(Duration::from_millis(2500))
            .pool_max_idle_per_host(2);

        for p in DOH_PROVIDERS {
            let addr = SocketAddr::new(IpAddr::V4(Ipv4Addr::from(p.ip)), 443);
            if p.secondary_client {
                secondary_builder = secondary_builder.resolve(p.sni, addr);
            } else {
                primary_builder = primary_builder.resolve(p.sni, addr);
            }
        }

        let doh_primary = primary_builder.build().unwrap_or_else(|_| Client::new());
        let doh_secondary = secondary_builder.build().unwrap_or_else(|_| Client::new());

        Arc::new(Self {
            mode: RwLock::new(initial_mode),
            cache: Arc::new(RwLock::new(HashMap::new())),
            provider_down_until: RwLock::new(HashMap::new()),
            doh_primary,
            doh_secondary,
        })
    }

    pub fn mode(&self) -> DnsMode {
        self.mode.read().map(|g| *g).unwrap_or(DnsMode::Direct)
    }

    pub fn set_mode(&self, mode: DnsMode) {
        let changed = {
            let mut g = self.mode.write().unwrap();
            let c = *g != mode;
            *g = mode;
            c
        };
        if changed {
            self.clear_cache(None);
        }
    }

    pub fn clear_cache(&self, host: Option<&str>) {
        if let Ok(mut cache) = self.cache.write() {
            match host {
                Some(h) if !h.trim().is_empty() => {
                    cache.remove(&h.trim().to_lowercase());
                }
                _ => cache.clear(),
            }
        }
    }

    pub fn build_http_client(
        self: &Arc<Self>,
        connect_timeout_ms: u64,
        request_timeout_ms: u64,
    ) -> Client {
        Client::builder()
            .dns_resolver(Arc::clone(self))
            .danger_accept_invalid_certs(true)
            .connect_timeout(Duration::from_millis(connect_timeout_ms))
            .timeout(Duration::from_millis(request_timeout_ms))
            .pool_max_idle_per_host(4)
            .build()
            .unwrap_or_else(|_| Client::new())
    }

    pub fn build_streaming_client(self: &Arc<Self>) -> Client {
        Client::builder()
            .dns_resolver(Arc::clone(self))
            .danger_accept_invalid_certs(true)
            .http1_only()
            .connect_timeout(Duration::from_millis(5000))
            .tcp_keepalive(Duration::from_secs(60))
            .redirect(reqwest::redirect::Policy::limited(8))
            .pool_max_idle_per_host(14)
            .build()
            .unwrap_or_else(|_| Client::new())
    }

    pub async fn prewarm_host(&self, host: &str) {
        let clean = host.trim().to_lowercase();
        if clean.is_empty() {
            return;
        }
        let _ = tokio::time::timeout(Duration::from_millis(1800), self.resolve_host(&clean)).await;
    }

    fn is_usable_public_ip(ip: &IpAddr) -> bool {
        match ip {
            IpAddr::V4(v4) => {
                !v4.is_loopback()
                    && !v4.is_unspecified()
                    && !v4.is_link_local()
                    && !v4.is_private()
                    && !v4.is_multicast()
                    && !v4.is_broadcast()
            }
            IpAddr::V6(v6) => !v6.is_loopback() && !v6.is_unspecified() && !v6.is_multicast(),
        }
    }

    async fn lookup_system(&self, host: &str) -> Vec<IpAddr> {
        let Ok(iter) = tokio::net::lookup_host((host, 0)).await else {
            return Vec::new();
        };
        let mut v4 = Vec::new();
        let mut v6 = Vec::new();
        for sa in iter {
            let ip = sa.ip();
            if Self::is_usable_public_ip(&ip) {
                match ip {
                    IpAddr::V4(_) => v4.push(ip),
                    IpAddr::V6(_) => v6.push(ip),
                }
            }
        }
        v4.extend(v6);
        v4
    }

    async fn query_doh_provider(&self, idx: usize, provider: &DohProvider, host: &str) -> Vec<IpAddr> {
        let client = if provider.secondary_client {
            &self.doh_secondary
        } else {
            &self.doh_primary
        };
        let url = format!(
            "https://{}{}?name={}&type=A",
            provider.sni,
            provider.path,
            urlencoding::encode(host)
        );
        let resp = match client
            .get(&url)
            .header("Accept", "application/dns-json")
            .header("User-Agent", "MiTVPlus-Desktop/1.0")
            .send()
            .await
        {
            Ok(r) if r.status().is_success() => r,
            _ => return Vec::new(),
        };
        let Ok(json) = resp.json::<Value>().await else {
            return Vec::new();
        };
        let mut out = Vec::new();
        if let Some(answers) = json.get("Answer").and_then(|v| v.as_array()) {
            for ans in answers {
                let rec_type = ans.get("type").and_then(|v| v.as_u64()).unwrap_or(0);
                if rec_type == 1 {
                    if let Some(data) = ans.get("data").and_then(|v| v.as_str()) {
                        if let Ok(ip) = data.trim().parse::<IpAddr>() {
                            if Self::is_usable_public_ip(&ip) && !out.contains(&ip) {
                                out.push(ip);
                            }
                        }
                    }
                }
            }
        }
        if out.is_empty() {
            if let Ok(mut down) = self.provider_down_until.write() {
                down.insert(idx, Instant::now() + PROVIDER_COOLDOWN);
            }
        }
        out
    }

    pub async fn query_doh(&self, host: &str) -> Vec<IpAddr> {
        let now = Instant::now();
        for (idx, provider) in DOH_PROVIDERS.iter().enumerate() {
            let cooling = self
                .provider_down_until
                .read()
                .ok()
                .and_then(|m| m.get(&idx).copied())
                .map(|until| now < until)
                .unwrap_or(false);
            if cooling {
                continue;
            }
            let ips = self.query_doh_provider(idx, provider, host).await;
            if !ips.is_empty() {
                return ips;
            }
        }
        Vec::new()
    }

    pub async fn resolve_host(&self, host: &str) -> Result<Vec<IpAddr>, String> {
        let clean = host.trim().to_lowercase();
        if clean.is_empty() {
            return Err("Hostname vacío".to_string());
        }
        if let Ok(ip) = clean.parse::<IpAddr>() {
            return Ok(vec![ip]);
        }

        let now = Instant::now();
        if let Ok(cache) = self.cache.read() {
            if let Some(hit) = cache.get(&clean) {
                if now < hit.expires_at && !hit.ips.is_empty() {
                    return Ok(hit.ips.clone());
                }
            }
        }

        let mode = self.mode();
        if mode == DnsMode::ApiDoh {
            let doh_ips = self.query_doh(&clean).await;
            if !doh_ips.is_empty() {
                if let Ok(mut cache) = self.cache.write() {
                    cache.insert(clean, CacheEntry { ips: doh_ips.clone(), expires_at: Instant::now() + CACHE_TTL });
                }
                return Ok(doh_ips);
            }
            if let Some(boot) = static_bootstrap(&clean) {
                if let Ok(mut cache) = self.cache.write() {
                    cache.insert(clean, CacheEntry { ips: boot.clone(), expires_at: Instant::now() + STATIC_TTL });
                }
                return Ok(boot);
            }
            let sys = self.lookup_system(&clean).await;
            if !sys.is_empty() {
                if let Ok(mut cache) = self.cache.write() {
                    cache.insert(clean, CacheEntry { ips: sys.clone(), expires_at: Instant::now() + SYSTEM_TTL });
                }
                return Ok(sys);
            }
            Err(format!("No se pudo conectar con {clean}"))
        } else {
            let sys = self.lookup_system(&clean).await;
            if !sys.is_empty() {
                if let Ok(mut cache) = self.cache.write() {
                    cache.insert(clean, CacheEntry { ips: sys.clone(), expires_at: Instant::now() + SYSTEM_TTL });
                }
                return Ok(sys);
            }
            let doh_ips = self.query_doh(&clean).await;
            if !doh_ips.is_empty() {
                if let Ok(mut cache) = self.cache.write() {
                    cache.insert(clean, CacheEntry { ips: doh_ips.clone(), expires_at: Instant::now() + CACHE_TTL });
                }
                return Ok(doh_ips);
            }
            if let Some(boot) = static_bootstrap(&clean) {
                if let Ok(mut cache) = self.cache.write() {
                    cache.insert(clean, CacheEntry { ips: boot.clone(), expires_at: Instant::now() + STATIC_TTL });
                }
                return Ok(boot);
            }
            Err(format!("No se pudo conectar con {clean}"))
        }
    }

    pub async fn run_diagnostics(&self) -> NetworkCheckResult {
        let start = Instant::now();
        let probe_host = "mptec.dhkrxuzcy.com";
        let doh_ips = self.query_doh(probe_host).await;
        let doh_ok = !doh_ips.is_empty();
        let resolved = self.resolve_host(probe_host).await.unwrap_or_default();
        let latency_ms = start.elapsed().as_millis() as i64;
        let has_net = !resolved.is_empty();
        let mode = self.mode().as_str().to_string();
        let summary = if has_net && doh_ok {
            format!("Conexión óptima ({latency_ms} ms · Red y catálogos accesibles)")
        } else if has_net {
            format!("Conectado por red estándar ({latency_ms} ms)")
        } else {
            "Sin respuesta de internet. Revisa tu conexión o cambia el modo de conexión en Ajustes.".to_string()
        };
        NetworkCheckResult {
            has_internet: has_net,
            latency_ms,
            dns_mode: mode,
            doh_working: doh_ok,
            portal_reachable: has_net,
            summary,
        }
    }
}

impl Resolve for DnsXResolver {
    fn resolve(&self, name: Name) -> Resolving {
        let host = name.as_str().to_string();
        let mode = self.mode();
        // Fast synchronous cache check or async lookup
        let cached = self.cache.read().ok().and_then(|c| {
            c.get(&host.trim().to_lowercase()).and_then(|e| {
                if Instant::now() < e.expires_at && !e.ips.is_empty() {
                    Some(e.ips.clone())
                } else {
                    None
                }
            })
        });

        let cache_arc = Arc::clone(&self.cache);
        let doh_primary = self.doh_primary.clone();
        let doh_secondary = self.doh_secondary.clone();
        Box::pin(async move {
            if let Some(ips) = cached {
                let addrs: Vec<SocketAddr> = ips.into_iter().map(|ip| SocketAddr::new(ip, 0)).collect();
                let iter: Addrs = Box::new(addrs.into_iter());
                return Ok(iter);
            }

            let clean = host.trim().to_lowercase();
            if let Ok(ip) = clean.parse::<IpAddr>() {
                let iter: Addrs = Box::new(std::iter::once(SocketAddr::new(ip, 0)));
                return Ok(iter);
            }

            let mut found = Vec::new();
            let mut ttl = SYSTEM_TTL;
            if mode == DnsMode::Direct {
                if let Ok(sys) = tokio::net::lookup_host((clean.as_str(), 0)).await {
                    found = sys
                        .map(|s| s.ip())
                        .filter(DnsXResolver::is_usable_public_ip)
                        .collect();
                }
            }
            if found.is_empty() {
                for p in DOH_PROVIDERS.iter().take(6) {
                    let c = if p.secondary_client { &doh_secondary } else { &doh_primary };
                    let url = format!("https://{}{}?name={}&type=A", p.sni, p.path, urlencoding::encode(&clean));
                    if let Ok(r) = c.get(&url).header("Accept", "application/dns-json").send().await {
                        if let Ok(json) = r.json::<Value>().await {
                            if let Some(answers) = json.get("Answer").and_then(|v| v.as_array()) {
                                for a in answers {
                                    if a.get("type").and_then(|v| v.as_u64()) == Some(1) {
                                        if let Some(ip_str) = a.get("data").and_then(|v| v.as_str()) {
                                            if let Ok(ip) = ip_str.trim().parse::<IpAddr>() {
                                                if DnsXResolver::is_usable_public_ip(&ip) {
                                                    found.push(ip);
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if !found.is_empty() {
                        ttl = CACHE_TTL;
                        break;
                    }
                }
            }
            if found.is_empty() {
                if let Some(boot) = static_bootstrap(&clean) {
                    found = boot;
                    ttl = STATIC_TTL;
                }
            }
            if found.is_empty() && mode == DnsMode::ApiDoh {
                if let Ok(sys) = tokio::net::lookup_host((clean.as_str(), 0)).await {
                    found = sys
                        .map(|s| s.ip())
                        .filter(DnsXResolver::is_usable_public_ip)
                        .collect();
                }
            }
            if found.is_empty() {
                return Err(format!("No se pudo resolver {clean}").into());
            }
            if let Ok(mut cache) = cache_arc.write() {
                cache.insert(
                    clean,
                    CacheEntry {
                        ips: found.clone(),
                        expires_at: Instant::now() + ttl,
                    },
                );
            }
            let sockets: Vec<SocketAddr> = found.into_iter().map(|ip| SocketAddr::new(ip, 0)).collect();
            let iter: Addrs = Box::new(sockets.into_iter());
            Ok(iter)
        })
    }
}
