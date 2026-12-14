use crate::dnsx::DnsXResolver;
use crate::models::ResolvedStream;
use regex::Regex;
use reqwest::Client;
use std::collections::HashMap;
use std::sync::{Arc, OnceLock, RwLock};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

#[derive(Debug, Clone)]
struct CachedChannel {
    url: String,
    headers: HashMap<String, String>,
    expires_at: Instant,
    cached_at: Instant,
}

const FORCE_KEEP: Duration = Duration::from_secs(600);
const DEAD_COOLDOWN: Duration = Duration::from_secs(60);

pub struct TvPlusResolver {
    client: Client,
    cache: RwLock<HashMap<String, CachedChannel>>,
    dead_until: RwLock<HashMap<String, Instant>>,
    host_dead_until: RwLock<Option<Instant>>,
}

impl TvPlusResolver {
    pub fn new(dns: Arc<DnsXResolver>) -> Arc<Self> {
        Arc::new(Self {
            client: dns.build_http_client(4500, 9000),
            cache: RwLock::new(HashMap::new()),
            dead_until: RwLock::new(HashMap::new()),
            host_dead_until: RwLock::new(None),
        })
    }

    pub async fn resolve(&self, canal_code: &str, force: bool) -> Result<ResolvedStream, String> {
        let norm = canal_code
            .trim()
            .trim_start_matches("tvplus:")
            .trim()
            .to_lowercase();
        if norm.is_empty() {
            return Err("Código de canal vacío".to_string());
        }

        let now = Instant::now();
        if let Some(hit) = self.cache.read().unwrap().get(&norm) {
            if now < hit.expires_at && (!force || now.duration_since(hit.cached_at) < FORCE_KEEP) {
                return Ok(ResolvedStream {
                    url: hit.url.clone(),
                    headers: hit.headers.clone(),
                    mime_type: "application/x-mpegurl".into(),
                    proxy_url: String::new(),
                    quality_variants: Vec::new(),
                    selected_track_index: 0,
                    subtitles: Vec::new(),
                    backup_urls: Vec::new(),
                    source_label: String::new(),
                });
            }
        }

        if !force {
            if let Some(until) = *self.host_dead_until.read().unwrap() {
                if now < until {
                    return Err("Fuente deportiva temporalmente fuera de línea".into());
                }
            }
            if let Some(&until) = self.dead_until.read().unwrap().get(&norm) {
                if now < until {
                    return Err(format!("Señal no disponible temporalmente ({norm})"));
                }
            }
        }

        let page_url = page_url_for(&norm);
        let mut last_reason = String::new();

        for prefix in ["live", "live2", "live3", "live4"] {
            let bridge_url = format!("https://www.tvplusgratis.org/{prefix}/core.php?canal={norm}");
            let (code, body) = self
                .http_get(
                    &bridge_url,
                    &[
                        ("User-Agent", "Mozilla/5.0"),
                        ("Referer", &page_url),
                        ("Accept", "text/html,*/*"),
                    ],
                )
                .await;
            if code != 200 || body.trim().is_empty() {
                last_reason = if code == -2 {
                    *self.host_dead_until.write().unwrap() = Some(Instant::now() + DEAD_COOLDOWN);
                    "timeout en puente".to_string()
                } else {
                    format!("bridge HTTP {code}")
                };
                if code == -2 {
                    break;
                }
                continue;
            }

            let decoded = decode_entities(&body);
            if let Some(direct) = find_playlist_url(&decoded) {
                let stored = self.store(&norm, &direct, &bridge_url);
                return Ok(ResolvedStream {
                    url: stored.url,
                    headers: stored.headers,
                    mime_type: "application/x-mpegurl".into(),
                    proxy_url: String::new(),
                    quality_variants: Vec::new(),
                    selected_track_index: 0,
                    subtitles: Vec::new(),
                    backup_urls: Vec::new(),
                    source_label: String::new(),
                });
            }

            let Some(stream_url) = find_stream_bridge_url(&decoded) else {
                last_reason = "sin stream.php".to_string();
                continue;
            };

            let (s_code, s_body) = self
                .http_get(
                    &stream_url,
                    &[
                        ("User-Agent", "Mozilla/5.0"),
                        ("Referer", &page_url),
                        ("Accept", "text/html,*/*"),
                    ],
                )
                .await;
            if s_code != 200 || s_body.trim().is_empty() {
                last_reason = format!("stream.php HTTP {s_code}");
                continue;
            }

            let Some(manifest_url) = find_playlist_url(&decode_entities(&s_body)) else {
                last_reason = "sin playlist".to_string();
                continue;
            };

            let (m_code, m_body) = self
                .http_get(
                    &manifest_url,
                    &[("User-Agent", "Mozilla/5.0"), ("Referer", &stream_url)],
                )
                .await;
            if m_code == 200 && m_body.to_uppercase().contains("#EXTM3U") {
                let stored = self.store(&norm, &manifest_url, &stream_url);
                return Ok(ResolvedStream {
                    url: stored.url,
                    headers: stored.headers,
                    mime_type: "application/x-mpegurl".into(),
                    proxy_url: String::new(),
                    quality_variants: Vec::new(),
                    selected_track_index: 0,
                    subtitles: Vec::new(),
                    backup_urls: Vec::new(),
                    source_label: String::new(),
                });
            }
            last_reason = format!("manifiesto HTTP {m_code}");
        }

        self.dead_until
            .write()
            .unwrap()
            .insert(norm.clone(), Instant::now() + DEAD_COOLDOWN);
        Err(format!("Señal no disponible ({norm}): {last_reason}"))
    }

    fn store(&self, code: &str, manifest_url: &str, referer: &str) -> CachedChannel {
        let now_epoch_secs = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_secs())
            .unwrap_or(0);
        let ttl = if let Some(exp) = expiry_from_token_secs(manifest_url) {
            if exp > now_epoch_secs + 60 {
                Duration::from_secs(exp - now_epoch_secs - 60)
            } else {
                Duration::from_secs(45 * 60)
            }
        } else {
            Duration::from_secs(45 * 60)
        };
        let mut headers = HashMap::new();
        headers.insert("User-Agent".into(), "Mozilla/5.0".into());
        headers.insert("Referer".into(), referer.to_string());
        let now = Instant::now();
        let entry = CachedChannel {
            url: manifest_url.to_string(),
            headers,
            expires_at: now + ttl,
            cached_at: now,
        };
        self.cache.write().unwrap().insert(code.to_string(), entry.clone());
        entry
    }

    async fn http_get(&self, url: &str, headers: &[(&str, &str)]) -> (i32, String) {
        let mut req = self.client.get(url);
        for (k, v) in headers {
            req = req.header(*k, *v);
        }
        match req.send().await {
            Ok(resp) => {
                let code = resp.status().as_u16() as i32;
                let text = resp.text().await.unwrap_or_default();
                (code, text)
            }
            Err(e) if e.is_timeout() => (-2, e.to_string()),
            Err(_) => (-1, String::new()),
        }
    }
}

fn page_url_for(code: &str) -> String {
    let slug = match code {
        "directvsports" => "directv-sports-en-vivo.php",
        "directvsports2" => "directv-sports-2-en-vivo.php",
        "directvsportsplus" => "directv-sports-plus-en-vivo.php",
        "espn" => "espn-en-vivo.php",
        "espn2" => "espn-2-en-vivo.php",
        "espn3" => "espn-3-en-vivo.php",
        "espn4" => "espn-4-en-vivo.php",
        "espn5" => "espn-5-en-vivo.php",
        "espn6" => "espn-6-en-vivo.php",
        "espn7" => "espn-7-en-vivo.php",
        "espnpremiumlat" => "espn-premium-en-vivo.php",
        "espnmexico" => "espn-mexico-en-vivo.php",
        "espn2mexico" => "espn-2-mexico-en-vivo.php",
        "espn3mexico" => "espn-3-mexico-en-vivo.php",
        "espn4mexico" => "espn-4-mexico-en-vivo.php",
        "espn5mexico" => "espn-5-mexico-en-vivo.php",
        "tycsports" => "tyc-sports-en-vivo.php",
        "tudn" => "tudn-en-vivo.php",
        "skysportslaliga" => "sky-sports-la-liga-en-vivo.php",
        "movistarligadecampeones" => "movistar-liga-campeones-en-vivo.php",
        "foxsports" => "fox-sports-en-vivo.php",
        "liga1" => "liga-1-en-vivo.php",
        "liga1max" => "liga-1-max-en-vivo.php",
        "aztecadeportes" => "azteca-deportes-en-vivo.php",
        "beinsportsxtra" => "bein-sports-xtra-en-vivo.php",
        _ => "",
    };
    if slug.is_empty() {
        format!("https://www.tvplusgratis.org/{code}-en-vivo.php")
    } else {
        format!("https://www.tvplusgratis.org/{slug}")
    }
}

fn decode_entities(s: &str) -> String {
    s.replace("\\x2F", "/")
        .replace("\\/", "/")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
}

fn find_playlist_url(text: &str) -> Option<String> {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r#"https?://[^\s'"<>`\\]*/playlist/[0-9]+/index\.m3u8\?token=[a-zA-Z0-9_-]+"#)
            .unwrap()
    })
    .find(text)
    .map(|m| m.as_str().to_string())
}

fn find_stream_bridge_url(text: &str) -> Option<String> {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r#"https?://[^\s'"<>`\\]*/stream\.php\?[^\s'"<>`\\]+"#).unwrap())
        .find(text)
        .map(|m| m.as_str().to_string())
}

fn expiry_from_token_secs(url: &str) -> Option<u64> {
    static RE: OnceLock<Regex> = OnceLock::new();
    let cap = RE
        .get_or_init(|| Regex::new(r"token=([^&]+)").unwrap())
        .captures(url)?;
    let tok = cap.get(1)?.as_str();
    for part in tok.split('-') {
        if let Ok(n) = part.parse::<u64>() {
            if (1_000_000_001..=3_999_999_999).contains(&n) {
                return Some(n);
            }
        }
    }
    None
}
