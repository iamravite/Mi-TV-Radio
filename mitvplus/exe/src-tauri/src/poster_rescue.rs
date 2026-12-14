use crate::dnsx::DnsXResolver;
use crate::models::MediaItem;
use crate::storage::AppStorage;
use regex::Regex;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, OnceLock, RwLock};
use std::time::{SystemTime, UNIX_EPOCH};
use tokio::sync::Semaphore;
use url::Url;

const NEGATIVE_CACHE_TTL_MS: u64 = 10 * 60 * 1000;
const RESCUE_CACHE_TTL_MS: u64 = 24 * 60 * 60 * 1000;
const RESCUE_CACHE_FILE: &str = "poster_rescue_cache.json";
const MAX_CACHE_ENTRIES: usize = 1500;

#[derive(Debug, Clone, Serialize, Deserialize)]
struct DiskCacheEntry {
    url: String,
    ts: u64,
}

pub struct PosterRescueResolver {
    client: Client,
    dead_hosts: RwLock<HashSet<String>>,
    active_origin: RwLock<Option<String>>,
    resolved_cache: RwLock<HashMap<String, DiskCacheEntry>>,
    negative_cache: RwLock<HashMap<String, u64>>,
    semaphore: Semaphore,
    storage: Arc<AppStorage>,
}

static GLOBAL_ACTIVE_ORIGIN: OnceLock<RwLock<Option<String>>> = OnceLock::new();
static GLOBAL_DEAD_HOSTS: OnceLock<RwLock<HashSet<String>>> = OnceLock::new();

fn global_origin_lock() -> &'static RwLock<Option<String>> {
    GLOBAL_ACTIVE_ORIGIN.get_or_init(|| RwLock::new(None))
}

fn global_dead_hosts_lock() -> &'static RwLock<HashSet<String>> {
    GLOBAL_DEAD_HOSTS.get_or_init(|| {
        let mut s = HashSet::new();
        s.insert("dio3ka.lpsyujwj.xyz".to_string());
        RwLock::new(s)
    })
}

fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

pub fn extract_host(raw_url: &str) -> String {
    let trimmed = raw_url.trim();
    if !trimmed.starts_with("http://") && !trimmed.starts_with("https://") {
        return String::new();
    }
    Url::parse(trimmed)
        .ok()
        .and_then(|u| u.host_str().map(|h| h.to_lowercase()))
        .unwrap_or_default()
}

pub fn is_known_dead_url(raw_url: &str) -> bool {
    let host = extract_host(raw_url);
    if host.is_empty() {
        return false;
    }
    global_dead_hosts_lock()
        .read()
        .map(|g| g.contains(&host))
        .unwrap_or(false)
}

pub fn mark_url_failed(raw_url: &str) {
    let host = extract_host(raw_url);
    if host.is_empty() {
        return;
    }
    if raw_url.to_lowercase().contains("/public/images/") {
        if let Ok(mut g) = global_dead_hosts_lock().write() {
            g.insert(host);
        }
    }
}

pub fn record_active_magis_image_origin_from_url(raw_url: &str) {
    let trimmed = raw_url.trim();
    if !trimmed.to_lowercase().contains("/public/images/") {
        return;
    }
    let Ok(parsed) = Url::parse(trimmed) else {
        return;
    };
    let Some(host) = parsed.host_str().map(|h| h.to_lowercase()) else {
        return;
    };
    let dead = global_dead_hosts_lock()
        .read()
        .map(|g| g.contains(&host))
        .unwrap_or(false);
    if host.is_empty() || dead {
        return;
    }
    let scheme = match parsed.scheme() {
        "http" => "http",
        _ => "https",
    };
    if let Ok(mut g) = global_origin_lock().write() {
        *g = Some(format!("{scheme}://{host}"));
    }
}

pub fn rewrite_to_active_magis_origin(raw_url: &str) -> Option<String> {
    let origin = global_origin_lock().read().ok()?.clone()?;
    let trimmed = raw_url.trim();
    let lower = trimmed.to_lowercase();
    let idx = lower.find("/public/images/")?;
    let current_host = extract_host(trimmed);
    let origin_host = extract_host(&origin);
    if !current_host.is_empty() && current_host == origin_host {
        return None;
    }
    let path = &trimmed[idx..];
    Some(format!("{origin}{path}"))
}

impl PosterRescueResolver {
    pub fn new(dns: Arc<DnsXResolver>, storage: Arc<AppStorage>) -> Arc<Self> {
        let mut initial_cache = HashMap::new();
        let now = now_ms();
        if let Some(raw) = storage.read_data_text(RESCUE_CACHE_FILE) {
            if let Ok(map) = serde_json::from_str::<HashMap<String, DiskCacheEntry>>(&raw) {
                for (k, entry) in map {
                    if !entry.url.trim().is_empty()
                        && entry.ts > 0
                        && now >= entry.ts
                        && (now - entry.ts) < RESCUE_CACHE_TTL_MS
                        && !is_known_dead_url(&entry.url)
                    {
                        initial_cache.insert(k, entry);
                    }
                }
            }
        }
        let mut initial_dead = HashSet::new();
        initial_dead.insert("dio3ka.lpsyujwj.xyz".to_string());

        Arc::new(Self {
            client: dns.build_http_client(3500, 7000),
            dead_hosts: RwLock::new(initial_dead),
            active_origin: RwLock::new(None),
            resolved_cache: RwLock::new(initial_cache),
            negative_cache: RwLock::new(HashMap::new()),
            semaphore: Semaphore::new(4),
            storage,
        })
    }

    pub fn mark_failed(&self, raw_url: &str) {
        mark_url_failed(raw_url);
        let host = extract_host(raw_url);
        if !host.is_empty() && raw_url.to_lowercase().contains("/public/images/") {
            if let Ok(mut g) = self.dead_hosts.write() {
                g.insert(host);
            }
        }
    }

    fn cache_key(item: &MediaItem) -> String {
        let base = if item.alias.trim().is_empty() {
            &item.title
        } else {
            &item.alias
        };
        let clean = clean_search_title(base);
        format!(
            "{}|{}|{}",
            item.id,
            normalize_for_match(&clean),
            if item.is_series_like() { "s" } else { "m" }
        )
    }

    fn persist_disk_cache(&self) {
        let now = now_ms();
        let snapshot = {
            let Ok(guard) = self.resolved_cache.read() else {
                return;
            };
            let mut list: Vec<(String, DiskCacheEntry)> = guard
                .iter()
                .filter(|(_, e)| {
                    !e.url.trim().is_empty()
                        && now >= e.ts
                        && (now - e.ts) < RESCUE_CACHE_TTL_MS
                })
                .map(|(k, v)| (k.clone(), v.clone()))
                .collect();
            list.sort_by(|a, b| b.1.ts.cmp(&a.1.ts));
            list.truncate(MAX_CACHE_ENTRIES);
            list.into_iter().collect::<HashMap<String, DiskCacheEntry>>()
        };
        if let Ok(text) = serde_json::to_string(&snapshot) {
            self.storage.write_data_text(RESCUE_CACHE_FILE, &text);
        }
    }

    pub async fn resolve_poster_url(
        &self,
        item: &MediaItem,
        failed_url: Option<&str>,
        prefer_wide: bool,
    ) -> Option<String> {
        let key = Self::cache_key(item);
        if let Some(hit) = self
            .resolved_cache
            .read()
            .ok()
            .and_then(|g| g.get(&key).cloned())
        {
            if !is_known_dead_url(&hit.url) {
                return Some(hit.url);
            }
        }
        let now = now_ms();
        if let Some(failed_at) = self
            .negative_cache
            .read()
            .ok()
            .and_then(|g| g.get(&key).copied())
        {
            if now.saturating_sub(failed_at) < NEGATIVE_CACHE_TTL_MS {
                return None;
            }
        }

        let _permit = self.semaphore.acquire().await.ok()?;
        if let Some(hit) = self
            .resolved_cache
            .read()
            .ok()
            .and_then(|g| g.get(&key).cloned())
        {
            if !is_known_dead_url(&hit.url) {
                return Some(hit.url);
            }
        }

        let mut source_candidates = Vec::new();
        for cand in [
            failed_url.unwrap_or("").trim(),
            item.poster_url.trim(),
            item.backdrop_url.trim(),
        ] {
            if !cand.is_empty() && !source_candidates.iter().any(|x| x == cand) {
                source_candidates.push(cand.to_string());
            }
        }

        let mut resolved: Option<String> = None;
        for src in &source_candidates {
            if let Some(rewritten) = rewrite_to_active_magis_origin(src) {
                if !source_candidates.contains(&rewritten) && self.verify_image_url(&rewritten).await
                {
                    resolved = Some(rewritten);
                    break;
                }
            }
        }

        let queries = build_search_queries(item);
        if resolved.is_none() {
            let width_px = if prefer_wide { 800 } else { 500 };
            for q in &queries {
                if let Some(hit) = self.query_imdb_poster(q, item, width_px).await {
                    resolved = Some(hit);
                    break;
                }
            }
        }

        if resolved.is_none() {
            for q in &queries {
                if let Some(hit) = self.query_moviezone_poster(q, item).await {
                    resolved = Some(hit);
                    break;
                }
            }
        }

        if let Some(ref found) = resolved {
            let saved_at = now_ms();
            if let Ok(mut g) = self.resolved_cache.write() {
                g.insert(
                    key.clone(),
                    DiskCacheEntry {
                        url: found.clone(),
                        ts: saved_at,
                    },
                );
            }
            if let Ok(mut n) = self.negative_cache.write() {
                n.remove(&key);
            }
            self.persist_disk_cache();
        } else if let Ok(mut n) = self.negative_cache.write() {
            n.insert(key, now_ms());
        }

        resolved
    }

    async fn verify_image_url(&self, url: &str) -> bool {
        let Ok(resp) = self
            .client
            .head(url)
            .header("User-Agent", "MiTVPlus-EXE/1.0")
            .send()
            .await
        else {
            return false;
        };
        if !resp.status().is_success() {
            return false;
        }
        let ct = resp
            .headers()
            .get("content-type")
            .and_then(|v| v.to_str().ok())
            .unwrap_or("")
            .to_lowercase();
        ct.is_empty() || ct.starts_with("image/")
    }

    async fn query_imdb_poster(
        &self,
        query: &str,
        item: &MediaItem,
        width_px: i32,
    ) -> Option<String> {
        let encoded = urlencoding::encode(&query.to_lowercase()).replace('+', "%20");
        let first_char = query
            .to_lowercase()
            .chars()
            .find(|c| c.is_ascii_alphanumeric())
            .unwrap_or('x');
        let url = format!("https://v3.sg.media-imdb.com/suggestion/{first_char}/{encoded}.json");
        let resp = self
            .client
            .get(&url)
            .header("Accept", "application/json")
            .header("User-Agent", "Mozilla/5.0")
            .send()
            .await
            .ok()?;
        if !resp.status().is_success() {
            return None;
        }
        let body = resp.text().await.ok()?;
        select_best_imdb_suggestion(&body, item, width_px)
    }

    async fn query_moviezone_poster(&self, query: &str, item: &MediaItem) -> Option<String> {
        let post_type = if item.is_series_like() {
            "tvshows"
        } else {
            "movies"
        };
        let url = format!(
            "https://lamovie.org/wp-api/v1/search?q={}&postType={post_type}",
            urlencoding::encode(query)
        );
        let ref_strings = reference_norm_strings(item);
        if ref_strings.is_empty() {
            return None;
        }
        let resp = self
            .client
            .get(&url)
            .header("Accept", "application/json")
            .header("Referer", "https://lamovie.org/")
            .header("User-Agent", "Mozilla/5.0")
            .send()
            .await
            .ok()?;
        if !resp.status().is_success() {
            return None;
        }
        let root: Value = resp.json().await.ok()?;
        let posts = root
            .get("data")
            .and_then(|d| d.get("posts"))
            .and_then(|p| p.as_array())?;
        let mut best_url: Option<String> = None;
        let mut best_sim = 0.0_f64;
        for obj in posts {
            let hit_title = obj
                .get("title")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim();
            let hit_norm = normalize_for_match(&clean_search_title(hit_title));
            let sim = ref_strings
                .iter()
                .map(|r| compute_title_similarity(&hit_norm, r))
                .fold(0.0_f64, f64::max);
            if sim < 0.72 || sim <= best_sim {
                continue;
            }
            let images = obj.get("images");
            let raw_path = images
                .and_then(|i| i.get("poster"))
                .and_then(|v| v.as_str())
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .or_else(|| {
                    images
                        .and_then(|i| i.get("backdrop"))
                        .and_then(|v| v.as_str())
                        .map(str::trim)
                        .filter(|s| !s.is_empty())
                })
                .unwrap_or("");
            if raw_path.is_empty() {
                continue;
            }
            let resolved = if raw_path.starts_with("http://") || raw_path.starts_with("https://") {
                raw_path.to_string()
            } else {
                format!(
                    "https://lamovie.org/wp-content/uploads{}{raw_path}",
                    if raw_path.starts_with('/') { "" } else { "/" }
                )
            };
            best_sim = sim;
            best_url = Some(resolved);
        }
        best_url
    }
}

fn clean_search_title(raw: &str) -> String {
    static RE_TM: OnceLock<Regex> = OnceLock::new();
    static RE_YEAR: OnceLock<Regex> = OnceLock::new();
    static RE_BRACKET: OnceLock<Regex> = OnceLock::new();
    static RE_SEASON: OnceLock<Regex> = OnceLock::new();
    static RE_WS: OnceLock<Regex> = OnceLock::new();

    let mut s = RE_TM
        .get_or_init(|| Regex::new(r"[®™]").unwrap())
        .replace_all(raw.trim(), "")
        .into_owned();
    s = RE_YEAR
        .get_or_init(|| Regex::new(r"\s*\(\d{4}\)\s*$").unwrap())
        .replace(&s, "")
        .into_owned();
    s = RE_BRACKET
        .get_or_init(|| Regex::new(r"\s*\[.*?\]\s*$").unwrap())
        .replace(&s, "")
        .into_owned();
    s = RE_SEASON
        .get_or_init(|| Regex::new(r"(?i)\s+(?:T|S|Temp\.?|Temporada|Season)\s*\d+\s*$").unwrap())
        .replace(&s, "")
        .into_owned();
    RE_WS
        .get_or_init(|| Regex::new(r"\s{2,}").unwrap())
        .replace_all(&s, " ")
        .trim()
        .to_string()
}

fn strip_accents(c: char) -> char {
    match c {
        'á' | 'à' | 'ä' | 'â' | 'ã' => 'a',
        'é' | 'è' | 'ë' | 'ê' => 'e',
        'í' | 'ì' | 'ï' | 'î' => 'i',
        'ó' | 'ò' | 'ö' | 'ô' | 'õ' => 'o',
        'ú' | 'ù' | 'ü' | 'û' => 'u',
        'ñ' => 'n',
        'ç' => 'c',
        '&' => ' ',
        '\'' | '’' | '"' | '`' | '´' => '\0',
        _ if c.is_ascii_alphanumeric() => c,
        _ => ' ',
    }
}

fn normalize_for_match(text: &str) -> String {
    let mapped: String = text
        .to_lowercase()
        .chars()
        .map(strip_accents)
        .filter(|&c| c != '\0')
        .collect();
    mapped
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
}

fn strip_leading_article(norm: &str) -> &str {
    for art in ["the ", "a ", "an ", "el ", "la ", "los ", "las ", "un ", "una "] {
        if let Some(rest) = norm.strip_prefix(art) {
            return rest.trim();
        }
    }
    norm
}

fn compute_title_similarity(candidate_norm: &str, reference_norm: &str) -> f64 {
    if candidate_norm.is_empty() || reference_norm.is_empty() {
        return 0.0;
    }
    if candidate_norm == reference_norm {
        return 1.0;
    }
    let c_no = strip_leading_article(candidate_norm);
    let r_no = strip_leading_article(reference_norm);
    if !c_no.is_empty() && c_no == r_no {
        return 0.96;
    }
    let shorter = c_no.len().min(r_no.len());
    let longer = c_no.len().max(r_no.len());
    if shorter >= 4 && (r_no.starts_with(c_no) || c_no.starts_with(r_no)) {
        let ratio = shorter as f64 / longer as f64;
        if ratio >= 0.65 {
            return 0.72 + ratio * 0.2;
        }
    }
    let c_tokens: HashSet<&str> = c_no.split_whitespace().collect();
    let r_tokens: HashSet<&str> = r_no.split_whitespace().collect();
    if c_tokens.is_empty() || r_tokens.is_empty() {
        return 0.0;
    }
    let intersection = c_tokens.intersection(&r_tokens).count();
    if intersection == 0 {
        return 0.0;
    }
    let union = c_tokens.union(&r_tokens).count();
    let jaccard = intersection as f64 / union as f64;
    let containment = intersection as f64 / c_tokens.len().min(r_tokens.len()) as f64;
    if jaccard >= 0.6 {
        0.55 + jaccard * 0.35
    } else if containment >= 0.85 && c_tokens.len().max(r_tokens.len()) <= c_tokens.len().min(r_tokens.len()) + 2 {
        0.62
    } else {
        0.0
    }
}

fn build_search_queries(item: &MediaItem) -> Vec<String> {
    let candidates = [clean_search_title(&item.alias), clean_search_title(&item.title)];
    let mut out = Vec::new();
    let mut seen = HashSet::new();
    for raw in candidates {
        if raw.chars().count() < 2 {
            continue;
        }
        let norm = normalize_for_match(&raw);
        if norm.len() >= 2 && seen.insert(norm) {
            out.push(raw);
        }
    }
    out
}

fn reference_norm_strings(item: &MediaItem) -> Vec<String> {
    let mut refs = Vec::new();
    for raw in [&item.alias, &item.title] {
        let norm = normalize_for_match(&clean_search_title(raw));
        if norm.len() >= 2 && !refs.contains(&norm) {
            refs.push(norm);
        }
    }
    refs
}

fn select_best_imdb_suggestion(json_body: &str, item: &MediaItem, width_px: i32) -> Option<String> {
    let root: Value = serde_json::from_str(json_body).ok()?;
    let arr = root.get("d")?.as_array()?;
    let refs = reference_norm_strings(item);
    if refs.is_empty() {
        return None;
    }

    let mut best_url: Option<String> = None;
    let mut best_score = f64::NEG_INFINITY;
    let is_series = item.is_series_like();

    for entry in arr {
        let qid = entry.get("qid").and_then(|v| v.as_str()).unwrap_or("").trim();
        if matches!(qid, "videoGame" | "podcastSeries" | "podcastEpisode" | "musicVideo") {
            continue;
        }
        let raw_img = entry
            .get("i")
            .and_then(|i| i.get("imageUrl"))
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim();
        if !raw_img.starts_with("http://") && !raw_img.starts_with("https://") {
            continue;
        }
        let label = entry.get("l").and_then(|v| v.as_str()).unwrap_or("");
        let label_norm = normalize_for_match(&clean_search_title(label));
        if label_norm.is_empty() {
            continue;
        }
        let sim = refs
            .iter()
            .map(|r| compute_title_similarity(&label_norm, r))
            .fold(0.0_f64, f64::max);
        if sim < 0.6 {
            continue;
        }
        let mut score = sim * 100.0;
        if is_series && matches!(qid, "tvSeries" | "tvMiniSeries" | "tvSpecial") {
            score += 25.0;
        } else if !is_series && matches!(qid, "movie" | "tvMovie") {
            score += 25.0;
        } else if !qid.is_empty() {
            score -= 12.0;
        }

        let hit_year = entry.get("y").and_then(|v| v.as_i64()).unwrap_or(0) as i32;
        if hit_year > 0 && (1900..=2027).contains(&item.year) {
            let diff = (hit_year - item.year).abs();
            if diff <= 1 {
                score += 14.0;
            } else if diff >= 15 && sim < 0.95 {
                score -= 18.0;
            }
        }
        let rank = entry.get("rank").and_then(|v| v.as_i64()).unwrap_or(i64::MAX);
        if (1..=20_000).contains(&rank) {
            score += 4.0;
        }
        if score > best_score {
            best_score = score;
            best_url = Some(resize_imdb_image_url(raw_img, width_px));
        }
    }

    best_url
}

fn resize_imdb_image_url(raw_url: &str, width_px: i32) -> String {
    let clean = raw_url.trim();
    if let Some(pos) = clean.to_lowercase().rfind("._v1_.jpg") {
        format!("{}._V1_UX{}_.jpg", &clean[..pos], width_px)
    } else {
        clean.to_string()
    }
}
