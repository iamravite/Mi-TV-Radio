pub mod dnsx;
pub mod m3u;
pub mod magis;
pub mod models;
pub mod moviezone;
pub mod poster_rescue;
pub mod proxy;
pub mod storage;
pub mod tvplus;

use crate::dnsx::{DnsMode, DnsXResolver};
use crate::m3u::{
    curated_directv_espn_channels, curated_extra_featured_channels, default_live_categories,
    find_newly_matched_default_favorites, load_portal_snapshot, parse_m3u_text, preset_m3u_sources,
};
use crate::magis::MagisPortalClient;
use crate::models::{
    ensure_consistent_media_classification, normalize_catalog_items,
    select_balanced_vod_cache_items, AppPrefs, FavoriteSeedResult, GitHubReleaseInfo,
    LiveCategoryInfo, LiveChannel, M3uAddonSource, MediaItem, NetworkCheckResult, PortalStatus,
    ResolvedStream, WatchHistoryEntry,
};
use crate::moviezone::MovieZoneClient;
use crate::poster_rescue::PosterRescueResolver;
use crate::proxy::StreamProxy;
use crate::storage::AppStorage;
use crate::tvplus::TvPlusResolver;
use futures_util::future::join_all;
use serde::Serialize;
use serde_json::Value;
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, RwLock};
use std::time::{Duration, Instant};
use tauri::{Manager, State};
use tokio::sync::Semaphore;

pub struct AppState {
    pub storage: Arc<AppStorage>,
    pub dns: Arc<DnsXResolver>,
    pub proxy: Arc<StreamProxy>,
    pub magis: Arc<MagisPortalClient>,
    pub tvplus: Arc<TvPlusResolver>,
    pub moviezone: Arc<MovieZoneClient>,
    pub poster_rescue: Arc<PosterRescueResolver>,
    pub vod_detail_cache: RwLock<HashMap<String, (Instant, MediaItem)>>,
    pub vod_stream_cache: RwLock<HashMap<String, (Instant, ResolvedStream)>>,
}

fn app_version() -> &'static str {
    option_env!("MITVPLUS_APP_VERSION")
        .filter(|s| !s.trim().is_empty())
        .unwrap_or(env!("CARGO_PKG_VERSION"))
}

fn releases_read_token() -> &'static str {
    option_env!("MITVPLUS_RELEASES_READ_TOKEN")
        .or(option_env!("RELEASES_READ_TOKEN"))
        .unwrap_or("")
        .trim()
}

fn parse_version_code(raw: &str) -> i64 {
    let digits: String = raw.chars().filter(|c| c.is_ascii_digit()).collect();
    if digits.is_empty() {
        0
    } else {
        digits.parse::<i64>().unwrap_or(0)
    }
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct BootstrapPayload {
    pub prefs: AppPrefs,
    pub favorites_vod: Vec<String>,
    pub favorites_live: Vec<String>,
    pub history: Vec<WatchHistoryEntry>,
    pub m3u_sources: Vec<M3uAddonSource>,
    pub live_categories: Vec<LiveCategoryInfo>,
    pub directv_espn_channels: Vec<LiveChannel>,
    pub extra_featured_channels: Vec<LiveChannel>,
    pub cached_live_channels: Vec<LiveChannel>,
    pub snapshot_vod: Vec<MediaItem>,
    pub portal_status: PortalStatus,
    pub proxy_base_url: String,
    pub app_version: String,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveChannelsResult {
    pub channels: Vec<LiveChannel>,
    pub has_more: bool,
    pub raw_count: i32,
    pub total_count: i32,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct M3uSyncResult {
    pub sources: Vec<M3uAddonSource>,
    pub channels: Vec<LiveChannel>,
}

fn merge_m3u_sources(storage: &AppStorage) -> Vec<M3uAddonSource> {
    let saved = storage.saved_m3u_sources();
    let saved_map: HashMap<String, M3uAddonSource> =
        saved.iter().map(|s| (s.id.clone(), s.clone())).collect();
    let mut merged = Vec::new();
    let mut seen = HashSet::new();

    for mut preset in preset_m3u_sources() {
        seen.insert(preset.id.clone());
        if let Some(prev) = saved_map.get(&preset.id) {
            preset.is_enabled = prev.is_enabled;
            if prev.channel_count > 0 {
                preset.channel_count = prev.channel_count;
            }
        }
        merged.push(preset);
    }
    for s in saved {
        if !s.is_preset && seen.insert(s.id.clone()) {
            merged.push(s);
        }
    }
    merged
}

fn attach_proxy(proxy: &StreamProxy, mut resolved: ResolvedStream) -> ResolvedStream {
    let mime = resolved.mime_type.clone();
    let (_, primary_proxy) = proxy.register_stream(&resolved.url, &resolved.headers, &mime);
    resolved.proxy_url = primary_proxy;

    for v in &mut resolved.quality_variants {
        let headers = if v.headers.is_empty() {
            &resolved.headers
        } else {
            &v.headers
        };
        let v_url_lower = v.stream_url.to_lowercase();
        let v_mime = match v.container.as_str() {
            "ts" => "video/mp2t",
            "m3u8" => "application/x-mpegurl",
            "mp4" => "video/mp4",
            _ if v_url_lower.contains(".m3u8") => "application/x-mpegurl",
            _ if v_url_lower.contains(".ts") && !v_url_lower.contains(".m3u8") => "video/mp2t",
            _ if !mime.is_empty() => &mime,
            _ => "video/mp4",
        };
        let (_, vp) = proxy.register_stream(&v.stream_url, headers, v_mime);
        v.stream_url = vp;
    }

    for b in &mut resolved.backup_urls {
        let headers = b.headers_or(&resolved.headers);
        let b_lower = b.url.to_lowercase();
        let b_mime = if b_lower.contains(".m3u8") {
            "application/x-mpegurl"
        } else if b_lower.contains(".ts") && !b_lower.contains(".m3u8") {
            "video/mp2t"
        } else if mime.is_empty() {
            "video/mp4"
        } else {
            &mime
        };
        let (_, bp) = proxy.register_stream(&b.url, headers, b_mime);
        b.url = bp;
    }

    for sub in &mut resolved.subtitles {
        sub.proxy_url = proxy.register_subtitle_url(&sub.url, &resolved.headers);
    }

    resolved
}

trait BackupExt {
    fn headers_or<'a>(&'a self, fallback: &'a HashMap<String, String>) -> &'a HashMap<String, String>;
}
impl BackupExt for crate::models::BackupStreamUrl {
    fn headers_or<'a>(&'a self, fallback: &'a HashMap<String, String>) -> &'a HashMap<String, String> {
        if self.headers.is_empty() {
            fallback
        } else {
            &self.headers
        }
    }
}

fn clean_search_title(raw: &str) -> String {
    let no_year = regex::Regex::new(r"\s*\(\d{4}\)$")
        .map(|re| re.replace(raw.trim(), "").into_owned())
        .unwrap_or_else(|_| raw.trim().to_string());
    regex::Regex::new(r"\s*\[.*?\]$")
        .map(|re| re.replace(no_year.trim(), "").into_owned())
        .unwrap_or(no_year)
        .trim()
        .to_string()
}

async fn rescue_vod_via_moviezone(
    moviezone: &MovieZoneClient,
    title: &str,
    season_number: Option<i32>,
    episode_number: Option<i32>,
    is_series: bool,
) -> Option<ResolvedStream> {
    let clean = clean_search_title(title);
    if clean.chars().count() < 2 {
        return None;
    }
    let hits = moviezone.search(&clean).await.ok()?;
    let lower = clean.to_lowercase();
    let matched = hits
        .iter()
        .find(|c| {
            let ct = c.title.to_lowercase();
            ct.contains(&lower) || lower.contains(&ct)
        })
        .or_else(|| hits.first())?;

    if is_series || episode_number.is_some() {
        let seasons = moviezone.fetch_seasons(&matched.id, &matched.title).await.ok()?;
        let s_num = season_number.unwrap_or(1);
        let e_num = episode_number.unwrap_or(1);
        let season = seasons
            .iter()
            .find(|s| s.season_number == s_num)
            .or_else(|| seasons.first())?;
        let ep = season
            .episodes
            .iter()
            .find(|e| e.episode_number == e_num)
            .or_else(|| season.episodes.first())?;
        let mut res = moviezone.resolve(&ep.id, Some(&matched.id)).await.ok()?;
        res.source_label = String::new();
        return Some(res);
    }
    let mut res = moviezone.resolve(&matched.id, None).await.ok()?;
    res.source_label = String::new();
    Some(res)
}

fn tab_key_for_root(root_key: &str) -> &'static str {
    match root_key {
        "featured" => "FEATURED",
        "series" => "SERIES",
        "anime" => "ANIME",
        "kids" => "KIDS",
        "novelas" => "NOVELAS",
        _ => "MOVIES",
    }
}

#[tauri::command]
async fn get_bootstrap(state: State<'_, AppState>) -> Result<BootstrapPayload, String> {
    let prefs = state.storage.prefs();
    let m3u_sources = merge_m3u_sources(&state.storage);
    let mut combined_vod = state.storage.vod_catalog_cache();
    combined_vod.extend(load_portal_snapshot(&state.storage));
    let snapshot_vod = select_balanced_vod_cache_items(normalize_catalog_items(combined_vod), 1800);

    let directv_espn = curated_directv_espn_channels();
    let extra_featured = curated_extra_featured_channels();
    let mut cached_live_channels = state.storage.live_portal_cache();
    if !cached_live_channels.is_empty() {
        let mut seen_live: HashSet<String> = cached_live_channels.iter().map(|c| c.id.clone()).collect();
        for extra in extra_featured
            .iter()
            .cloned()
            .chain(directv_espn.iter().cloned())
            .chain(state.storage.custom_channels().into_iter())
        {
            if seen_live.insert(extra.id.clone()) {
                cached_live_channels.push(extra);
            }
        }
    }

    Ok(BootstrapPayload {
        prefs,
        favorites_vod: state.storage.favorites_vod(),
        favorites_live: state.storage.favorites_live(),
        history: state.storage.history(),
        m3u_sources,
        live_categories: default_live_categories(),
        directv_espn_channels: directv_espn,
        extra_featured_channels: extra_featured,
        cached_live_channels,
        snapshot_vod,
        portal_status: state.magis.status(),
        proxy_base_url: state.proxy.base_url(),
        app_version: app_version().to_string(),
    })
}

#[tauri::command]
async fn fetch_vod_home(
    state: State<'_, AppState>,
    root_key: String,
    page: Option<i32>,
) -> Result<Vec<MediaItem>, String> {
    let p = page.unwrap_or(1).max(1);
    let tab_key = tab_key_for_root(&root_key);

    let mut merged: Vec<MediaItem> = if p == 1 {
        match root_key.as_str() {
            "featured" => {
                let (p_res, mz_res) = tokio::join!(
                    state.magis.fetch_home_all_pages("featured", 3),
                    state.moviezone.fetch_home("featured", 1)
                );
                let mut acc = p_res.unwrap_or_default();
                if let Ok(mz) = mz_res {
                    acc.extend(mz);
                }
                acc
            }
            "kids" => {
                let (p_kids, p_free, mz1, mz2) = tokio::join!(
                    state.magis.fetch_home_all_pages("kids", 6),
                    state.magis.fetch_home_all_pages("free", 2),
                    state.moviezone.fetch_home("kids", 1),
                    state.moviezone.fetch_home("kids", 2)
                );
                let mut acc = p_kids.unwrap_or_default();
                if let Ok(free) = p_free {
                    acc.extend(free);
                }
                if let Ok(mz) = mz1 {
                    acc.extend(mz);
                }
                if let Ok(mz) = mz2 {
                    acc.extend(mz);
                }
                acc
            }
            "anime" => {
                let (p_anime, mz1, mz2) = tokio::join!(
                    state.magis.fetch_home_all_pages("anime", 6),
                    state.moviezone.fetch_home("anime", 1),
                    state.moviezone.fetch_home("anime", 2)
                );
                let mut acc = p_anime.unwrap_or_default();
                if let Ok(mz) = mz1 {
                    acc.extend(mz);
                }
                if let Ok(mz) = mz2 {
                    acc.extend(mz);
                }
                acc
            }
            "novelas" => {
                let (p_nov, mz1, mz2, mz_search) = tokio::join!(
                    state.magis.fetch_home_all_pages("novelas", 4),
                    state.moviezone.fetch_home("novelas", 1),
                    state.moviezone.fetch_home("novelas", 2),
                    state.moviezone.search("novela")
                );
                let mut acc = p_nov.unwrap_or_default();
                if let Ok(mz) = mz1 {
                    acc.extend(mz);
                }
                if let Ok(mz) = mz2 {
                    acc.extend(mz);
                }
                if let Ok(mut hits) = mz_search {
                    for h in &mut hits {
                        if !h.sections.iter().any(|s| s == "NOVELAS") {
                            h.sections.push("NOVELAS".to_string());
                        }
                        if h.kind == "MOVIE" || h.kind == "SERIES" {
                            h.kind = "NOVELA".to_string();
                        }
                    }
                    acc.extend(hits);
                }
                acc
            }
            "series" => {
                let (p_series, mz1, mz2) = tokio::join!(
                    state.magis.fetch_home_all_pages("series", 4),
                    state.moviezone.fetch_home("series", 1),
                    state.moviezone.fetch_home("series", 2)
                );
                let mut acc = p_series.unwrap_or_default();
                if let Ok(mz) = mz1 {
                    acc.extend(mz);
                }
                if let Ok(mz) = mz2 {
                    acc.extend(mz);
                }
                acc
            }
            _ => {
                let (p_movies, p_free, mz1, mz2) = tokio::join!(
                    state.magis.fetch_home_all_pages("movies", 4),
                    state.magis.fetch_home_all_pages("free", 2),
                    state.moviezone.fetch_home("movies", 1),
                    state.moviezone.fetch_home("movies", 2)
                );
                let mut acc = p_movies.unwrap_or_default();
                if let Ok(free) = p_free {
                    acc.extend(free);
                }
                if let Ok(mz) = mz1 {
                    acc.extend(mz);
                }
                if let Ok(mz) = mz2 {
                    acc.extend(mz);
                }
                acc
            }
        }
    } else {
        let (portal_res, mz_res) = tokio::join!(
            state.magis.fetch_home(&root_key, p),
            state.moviezone.fetch_home(&root_key, p)
        );
        let mut acc = portal_res.unwrap_or_default();
        if let Ok(mz) = mz_res {
            acc.extend(mz);
        }
        acc
    };

    merged = normalize_catalog_items(merged)
        .into_iter()
        .filter(|i| i.sections.iter().any(|s| s == tab_key))
        .collect();

    if p == 1 {
        let min_target = match tab_key {
            "KIDS" | "ANIME" | "NOVELAS" => 24,
            _ => 1,
        };
        if merged.len() < min_target {
            let mut fallback = state.storage.vod_catalog_cache();
            fallback.extend(load_portal_snapshot(&state.storage));
            let existing_ids: HashSet<String> = merged.iter().map(|i| i.id.clone()).collect();
            for item in normalize_catalog_items(fallback) {
                if item.sections.iter().any(|s| s == tab_key) && !existing_ids.contains(&item.id) {
                    merged.push(item);
                }
            }
            merged = normalize_catalog_items(merged);
        }
        if !merged.is_empty() {
            let mut to_cache = merged.clone();
            to_cache.extend(state.storage.vod_catalog_cache());
            state.storage.save_vod_catalog_cache(to_cache);
        }
    }

    Ok(merged)
}

#[tauri::command]
async fn search_vod(state: State<'_, AppState>, query: String) -> Result<Vec<MediaItem>, String> {
    let (p_res, mz_res) = tokio::join!(
        state.magis.search(&query, 1),
        state.moviezone.search(&query)
    );
    let mut out = p_res.unwrap_or_default();
    if let Ok(mz) = mz_res {
        out.extend(mz);
    }
    Ok(normalize_catalog_items(out))
}

async fn fetch_vod_detail_inner(state: &AppState, item: MediaItem) -> Result<MediaItem, String> {
    if !item.id.trim().is_empty() {
        let cached = {
            state
                .vod_detail_cache
                .read()
                .ok()
                .and_then(|g| {
                    g.get(&item.id).and_then(|(at, v)| {
                        if at.elapsed() < Duration::from_secs(1800) {
                            Some(v.clone())
                        } else {
                            None
                        }
                    })
                })
        };
        if let Some(hit) = cached {
            return Ok(hit);
        }
    }

    let resolved_item = if item.is_movie_zone || MovieZoneClient::is_movie_zone_id(&item.id) {
        if item.is_series_like() {
            let seasons = state.moviezone.fetch_seasons(&item.id, &item.title).await?;
            let mut updated = item;
            updated.seasons = seasons;
            ensure_consistent_media_classification(updated)
        } else {
            ensure_consistent_media_classification(item)
        }
    } else if !item.is_portal {
        ensure_consistent_media_classification(item)
    } else {
        match state.magis.fetch_detail(&item.id, item.is_series_like()).await {
            Ok(detailed) => {
                let mut merged = item.clone();
                if detailed.year > 1900 {
                    merged.year = detailed.year;
                }
                if detailed.rating > 0.0 {
                    merged.rating = detailed.rating;
                }
                if detailed.duration_minutes > 0 {
                    merged.duration_minutes = detailed.duration_minutes;
                }
                merged.kind = detailed.kind;
                let mut sec_set: HashSet<String> = merged.sections.into_iter().collect();
                for s in detailed.sections {
                    sec_set.insert(s);
                }
                merged.sections = sec_set.into_iter().collect();
                if !detailed.genres.is_empty() {
                    merged.genres = detailed.genres;
                }
                if !detailed.director.trim().is_empty() {
                    merged.director = detailed.director;
                }
                if !detailed.cast.is_empty() {
                    merged.cast = detailed.cast;
                }
                if !detailed.synopsis.trim().is_empty() {
                    merged.synopsis = detailed.synopsis;
                }
                if !detailed.poster_url.trim().is_empty() {
                    merged.poster_url = detailed.poster_url;
                }
                if !detailed.backdrop_url.trim().is_empty() {
                    merged.backdrop_url = detailed.backdrop_url;
                }
                if !detailed.seasons.is_empty() {
                    merged.seasons = detailed.seasons;
                }
                if !detailed.portal_type.trim().is_empty() {
                    merged.portal_type = detailed.portal_type;
                }
                if !detailed.alias.trim().is_empty() {
                    merged.alias = detailed.alias;
                }
                ensure_consistent_media_classification(merged)
            }
            Err(magis_err) => {
                if item.is_series_like() {
                    let clean = clean_search_title(&item.title);
                    if clean.chars().count() >= 2 {
                        if let Ok(hits) = state.moviezone.search(&clean).await {
                            if let Some(m) = hits.first() {
                                if let Ok(seasons) =
                                    state.moviezone.fetch_seasons(&m.id, &item.title).await
                                {
                                    if !seasons.is_empty() {
                                        let mut updated = item;
                                        updated.id = m.id.clone();
                                        updated.is_movie_zone = true;
                                        updated.is_portal = false;
                                        updated.seasons = seasons;
                                        let normalized =
                                            ensure_consistent_media_classification(updated);
                                        if let Ok(mut g) = state.vod_detail_cache.write() {
                                            g.insert(
                                                normalized.id.clone(),
                                                (Instant::now(), normalized.clone()),
                                            );
                                        }
                                        return Ok(normalized);
                                    }
                                }
                            }
                        }
                    }
                }
                return Err(magis_err);
            }
        }
    };

    if !resolved_item.id.trim().is_empty() {
        if let Ok(mut g) = state.vod_detail_cache.write() {
            g.insert(
                resolved_item.id.clone(),
                (Instant::now(), resolved_item.clone()),
            );
        }
    }
    Ok(resolved_item)
}

#[tauri::command]
async fn fetch_vod_detail(
    state: State<'_, AppState>,
    item: MediaItem,
) -> Result<MediaItem, String> {
    fetch_vod_detail_inner(&state, item).await
}

async fn resolve_vod_play_inner(
    state: &AppState,
    content_id: String,
    series_id: Option<String>,
    track_index: Option<usize>,
    preferred_height: Option<i32>,
    auto_reset: Option<bool>,
    direct_url: Option<String>,
    title: Option<String>,
    season_number: Option<i32>,
    episode_number: Option<i32>,
    force_moviezone: Option<bool>,
) -> Result<ResolvedStream, String> {
    if let Some(raw_direct) = direct_url.as_deref().map(str::trim) {
        if raw_direct.starts_with("http://") || raw_direct.starts_with("https://") {
            let mime = if raw_direct.to_lowercase().contains(".m3u8") {
                "application/x-mpegurl"
            } else {
                "video/mp4"
            };
            let direct_resolved = ResolvedStream {
                url: raw_direct.to_string(),
                headers: HashMap::new(),
                mime_type: mime.into(),
                proxy_url: String::new(),
                quality_variants: Vec::new(),
                selected_track_index: 0,
                subtitles: Vec::new(),
                backup_urls: Vec::new(),
                source_label: String::new(),
            };
            return Ok(attach_proxy(&state.proxy, direct_resolved));
        }
    }

    if force_moviezone.unwrap_or(false) {
        if let Some(t) = title.as_deref() {
            if let Some(rescued) = rescue_vod_via_moviezone(
                &state.moviezone,
                t,
                season_number,
                episode_number,
                series_id.is_some(),
            )
            .await
            {
                return Ok(attach_proxy(&state.proxy, rescued));
            }
        }
        return Err("No hay otra fuente compatible disponible para este título.".to_string());
    }

    let pref_h = preferred_height.unwrap_or_else(|| state.storage.prefs().preferred_vod_height);
    let bypass_cache = auto_reset.unwrap_or(false);
    let stream_cache_key = format!(
        "{}:{}:{pref_h}:{}",
        content_id,
        series_id.as_deref().unwrap_or(""),
        track_index.map(|i| i.to_string()).unwrap_or_default()
    );
    if !bypass_cache {
        let cached = {
            state
                .vod_stream_cache
                .read()
                .ok()
                .and_then(|g| {
                    g.get(&stream_cache_key).and_then(|(at, v)| {
                        if at.elapsed() < Duration::from_secs(240) {
                            Some(v.clone())
                        } else {
                            None
                        }
                    })
                })
        };
        if let Some(hit) = cached {
            return Ok(attach_proxy(&state.proxy, hit));
        }
    }

    let is_mz = MovieZoneClient::is_movie_zone_id(&content_id)
        || series_id
            .as_deref()
            .map(MovieZoneClient::is_movie_zone_id)
            .unwrap_or(false);
    if !is_mz && bypass_cache {
        state.magis.reset_identity_if_cooled_down(45_000).await;
    }

    let resolved = if is_mz {
        state
            .moviezone
            .resolve(&content_id, series_id.as_deref())
            .await?
    } else {
        match state
            .magis
            .resolve_vod(&content_id, series_id.as_deref(), pref_h, track_index)
            .await
        {
            Ok(resolved) => resolved,
            Err(magis_err) => {
                if let Some(t) = title.as_deref() {
                    if let Some(rescued) = rescue_vod_via_moviezone(
                        &state.moviezone,
                        t,
                        season_number,
                        episode_number,
                        series_id.is_some(),
                    )
                    .await
                    {
                        rescued
                    } else {
                        return Err(magis_err);
                    }
                } else {
                    return Err(magis_err);
                }
            }
        }
    };

    if let Ok(mut g) = state.vod_stream_cache.write() {
        g.insert(stream_cache_key, (Instant::now(), resolved.clone()));
    }
    Ok(attach_proxy(&state.proxy, resolved))
}

#[tauri::command]
async fn resolve_vod_play(
    state: State<'_, AppState>,
    content_id: String,
    series_id: Option<String>,
    track_index: Option<usize>,
    preferred_height: Option<i32>,
    auto_reset: Option<bool>,
    direct_url: Option<String>,
    title: Option<String>,
    season_number: Option<i32>,
    episode_number: Option<i32>,
    force_moviezone: Option<bool>,
) -> Result<ResolvedStream, String> {
    resolve_vod_play_inner(
        &state,
        content_id,
        series_id,
        track_index,
        preferred_height,
        auto_reset,
        direct_url,
        title,
        season_number,
        episode_number,
        force_moviezone,
    )
    .await
}

#[tauri::command]
async fn prewarm_continue_watching(
    state: State<'_, AppState>,
    entries: Vec<WatchHistoryEntry>,
) -> Result<Vec<MediaItem>, String> {
    if entries.is_empty() {
        return Ok(Vec::new());
    }

    let _ = tokio::time::timeout(Duration::from_secs(4), state.magis.ensure_session()).await;
    let pref_h = state.storage.prefs().preferred_vod_height;
    let semaphore = Arc::new(Semaphore::new(4));

    let work = async {
        let futs = entries.into_iter().map(|entry| {
            let sem = Arc::clone(&semaphore);
            let app_state = state.inner();
            async move {
                let Ok(_permit) = sem.acquire().await else {
                    return None;
                };
                let fallback_item = entry.item.clone();
                let item_future = async move {
                    let hydrated = fetch_vod_detail_inner(app_state, entry.item.clone())
                        .await
                        .unwrap_or_else(|_| entry.item.clone());

                    let series_like = hydrated.is_series_like();
                    let chosen_ep = if !entry.last_episode_id.trim().is_empty() {
                        hydrated
                            .seasons
                            .iter()
                            .flat_map(|s| s.episodes.iter())
                            .find(|e| e.id == entry.last_episode_id)
                            .cloned()
                    } else if series_like {
                        hydrated
                            .seasons
                            .first()
                            .and_then(|s| s.episodes.first())
                            .cloned()
                    } else {
                        None
                    };

                    let target_id = if !entry.last_episode_id.trim().is_empty() {
                        entry.last_episode_id.clone()
                    } else if let Some(ep) = chosen_ep.as_ref() {
                        ep.id.clone()
                    } else if !series_like {
                        hydrated.id.clone()
                    } else {
                        String::new()
                    };

                    if !target_id.trim().is_empty() {
                        let series_id = if series_like || chosen_ep.is_some() {
                            Some(hydrated.id.clone())
                        } else {
                            None
                        };
                        let direct = if hydrated.stream_url.starts_with("http://")
                            || hydrated.stream_url.starts_with("https://")
                        {
                            Some(hydrated.stream_url.clone())
                        } else {
                            None
                        };
                        if let Ok(resolved) = resolve_vod_play_inner(
                            app_state,
                            target_id,
                            series_id,
                            None,
                            Some(pref_h),
                            Some(false),
                            direct,
                            Some(hydrated.title.clone()),
                            chosen_ep.as_ref().map(|e| e.season_number),
                            chosen_ep.as_ref().map(|e| e.episode_number),
                            Some(false),
                        )
                        .await
                        {
                            app_state
                                .proxy
                                .prewarm_stream_socket(
                                    &app_state.dns,
                                    &resolved.url,
                                    &resolved.headers,
                                )
                                .await;
                        }
                    }

                    hydrated
                };

                match tokio::time::timeout(Duration::from_millis(6500), item_future).await {
                    Ok(item) => Some(item),
                    Err(_) => Some(fallback_item),
                }
            }
        });

        join_all(futs).await.into_iter().flatten().collect::<Vec<_>>()
    };

    match tokio::time::timeout(Duration::from_secs(12), work).await {
        Ok(items) => Ok(items),
        Err(_) => Ok(Vec::new()),
    }
}

#[tauri::command]
async fn get_live_categories(state: State<'_, AppState>) -> Result<Vec<LiveCategoryInfo>, String> {
    match state.magis.get_live_categories().await {
        Ok(list) if !list.is_empty() => Ok(list),
        _ => Ok(default_live_categories()),
    }
}

#[tauri::command]
async fn get_live_channels(
    state: State<'_, AppState>,
    column_id: String,
    category_label: String,
    page: Option<i32>,
    page_size: Option<i32>,
) -> Result<LiveChannelsResult, String> {
    if column_id == "directv_espn_live" {
        let channels = curated_directv_espn_channels();
        let len = channels.len() as i32;
        return Ok(LiveChannelsResult {
            channels,
            has_more: false,
            raw_count: len,
            total_count: len,
        });
    }
    if column_id == "addons" {
        let mut addon_channels = Vec::new();
        let sources = merge_m3u_sources(&state.storage);
        if sources.iter().any(|s| s.is_enabled && s.id == "directv_espn") {
            addon_channels.extend(curated_directv_espn_channels());
        }
        addon_channels.extend(state.storage.custom_channels());
        let len = addon_channels.len() as i32;
        return Ok(LiveChannelsResult {
            channels: addon_channels,
            has_more: false,
            raw_count: len,
            total_count: len,
        });
    }

    let p = page.unwrap_or(1).max(1);
    let ps = page_size.unwrap_or(100).clamp(1, 250);
    let (mut channels, has_more, raw_count, total_count) = match state
        .magis
        .get_live_channels(&column_id, &category_label, p, ps)
        .await
    {
        Ok(res) => res,
        Err(err) => {
            if column_id == "76182" && p == 1 {
                let cached = state.storage.live_portal_cache();
                if !cached.is_empty() {
                    let len = cached.len() as i32;
                    (cached, false, len, len)
                } else {
                    return Err(err);
                }
            } else {
                return Err(err);
            }
        }
    };

    if column_id == "76182" && p == 1 {
        let mut seen_ids: HashSet<String> = channels.iter().map(|c| c.id.clone()).collect();
        for extra in curated_extra_featured_channels()
            .into_iter()
            .chain(curated_directv_espn_channels())
            .chain(state.storage.custom_channels())
        {
            if seen_ids.insert(extra.id.clone()) {
                channels.push(extra);
            }
        }
    }

    Ok(LiveChannelsResult {
        channels,
        has_more,
        raw_count,
        total_count,
    })
}

#[tauri::command]
async fn save_live_portal_cache(
    state: State<'_, AppState>,
    channels: Vec<LiveChannel>,
) -> Result<(), String> {
    let portal_only: Vec<LiveChannel> = channels
        .into_iter()
        .filter(|c| c.is_portal && c.source_id == "portal")
        .collect();
    if portal_only.len() >= 120 || portal_only.len() > state.storage.live_portal_cache().len() {
        state.storage.save_live_portal_cache(&portal_only);
    }
    Ok(())
}

#[tauri::command]
async fn resolve_live_play(
    state: State<'_, AppState>,
    stream_url: String,
    channel_code: String,
    is_tv_plus: bool,
    force: Option<bool>,
    track_index: Option<usize>,
    preferred_height: Option<i32>,
    auto_reset: Option<bool>,
) -> Result<ResolvedStream, String> {
    let do_reset = auto_reset.unwrap_or(false);
    let f = force.unwrap_or(false) || do_reset;
    let pref_h = preferred_height.unwrap_or(720);
    let has_portal_code = stream_url.starts_with("portal:") || !channel_code.trim().is_empty();
    if do_reset && has_portal_code {
        state.magis.reset_identity_if_cooled_down(45_000).await;
    }

    let resolved = if is_tv_plus || stream_url.starts_with("tvplus:") {
        match state.tvplus.resolve(&stream_url, f).await {
            Ok(r) => r,
            Err(tv_err) => {
                if !channel_code.trim().is_empty() {
                    state
                        .magis
                        .resolve_live(&channel_code, f, pref_h, track_index)
                        .await
                        .map_err(|_| tv_err)?
                } else {
                    return Err(tv_err);
                }
            }
        }
    } else if has_portal_code {
        let code = if !channel_code.trim().is_empty() {
            channel_code
        } else {
            stream_url.trim_start_matches("portal:").to_string()
        };
        state
            .magis
            .resolve_live(&code, f, pref_h, track_index)
            .await?
    } else if stream_url.starts_with("http://") || stream_url.starts_with("https://") {
        ResolvedStream {
            url: stream_url,
            headers: HashMap::new(),
            mime_type: "application/x-mpegurl".into(),
            proxy_url: String::new(),
            quality_variants: Vec::new(),
            selected_track_index: 0,
            subtitles: Vec::new(),
            backup_urls: Vec::new(),
            source_label: String::new(),
        }
    } else {
        return Err("Este canal no está disponible.".into());
    };

    Ok(attach_proxy(&state.proxy, resolved))
}

async fn sync_m3u_source_inner(state: &AppState, source_id: &str) -> Result<M3uSyncResult, String> {
    let mut sources = merge_m3u_sources(&state.storage);
    let Some(pos) = sources.iter().position(|s| s.id == source_id) else {
        return Err("Lista de canales no encontrada.".into());
    };
    sources[pos].is_enabled = true;
    let src_url = sources[pos].url.clone();

    let channels = if src_url == "curated://directv_espn" {
        curated_directv_espn_channels()
    } else {
        let http = state.dns.build_http_client(5000, 15000);
        let resp = http
            .get(&src_url)
            .header("User-Agent", "MiTVPlus-Desktop/1.0")
            .send()
            .await
            .map_err(|_| "No se pudo descargar la lista de canales.".to_string())?;
        if !resp.status().is_success() {
            return Err("La lista de canales no está disponible en este momento.".into());
        }
        let body = resp
            .text()
            .await
            .map_err(|_| "No se pudo leer la lista de canales.".to_string())?;
        let parsed = parse_m3u_text(&body, source_id, 700);
        let mut custom = state.storage.custom_channels();
        custom.retain(|c| c.source_id != source_id);
        custom.extend(parsed.clone());
        state.storage.save_custom_channels(&custom);
        parsed
    };

    sources[pos].channel_count = channels.len();
    state.storage.save_m3u_sources(&sources);
    Ok(M3uSyncResult { sources, channels })
}

#[tauri::command]
async fn toggle_m3u_source(
    state: State<'_, AppState>,
    source_id: String,
    enabled: bool,
) -> Result<Vec<M3uAddonSource>, String> {
    if enabled {
        let res = sync_m3u_source_inner(&state, &source_id).await?;
        Ok(res.sources)
    } else {
        let mut sources = merge_m3u_sources(&state.storage);
        if let Some(s) = sources.iter_mut().find(|s| s.id == source_id) {
            s.is_enabled = false;
        }
        let mut custom = state.storage.custom_channels();
        custom.retain(|c| c.source_id != source_id);
        state.storage.save_custom_channels(&custom);
        state.storage.save_m3u_sources(&sources);
        Ok(sources)
    }
}

#[tauri::command]
async fn add_custom_m3u(
    state: State<'_, AppState>,
    name: String,
    url: String,
) -> Result<M3uSyncResult, String> {
    let clean_name = name.trim();
    let clean_url = url.trim();
    if clean_name.is_empty() || (!clean_url.starts_with("http://") && !clean_url.starts_with("https://")) {
        return Err("Ingresa un nombre y una dirección web válida.".into());
    }
    let id = format!(
        "custom_{}",
        uuid::Uuid::new_v4().simple().to_string().chars().take(8).collect::<String>()
    );
    let mut sources = merge_m3u_sources(&state.storage);
    sources.push(M3uAddonSource {
        id: id.clone(),
        name: clean_name.to_string(),
        description: clean_url.to_string(),
        url: clean_url.to_string(),
        channel_count: 0,
        is_enabled: true,
        is_preset: false,
    });
    state.storage.save_m3u_sources(&sources);
    sync_m3u_source_inner(&state, &id).await
}

#[tauri::command]
async fn remove_m3u_source(
    state: State<'_, AppState>,
    source_id: String,
) -> Result<Vec<M3uAddonSource>, String> {
    let mut sources = merge_m3u_sources(&state.storage);
    sources.retain(|s| s.id != source_id || s.is_preset);
    let mut custom = state.storage.custom_channels();
    custom.retain(|c| c.source_id != source_id);
    state.storage.save_custom_channels(&custom);
    state.storage.save_m3u_sources(&sources);
    Ok(sources)
}

#[tauri::command]
async fn set_dns_mode(state: State<'_, AppState>, mode: String) -> Result<AppPrefs, String> {
    let dns_mode = DnsMode::from_str(&mode);
    state.dns.set_mode(dns_mode);
    let mut prefs = state.storage.prefs();
    prefs.dns_mode = dns_mode.as_str().to_string();
    state.storage.set_prefs(prefs.clone());
    Ok(prefs)
}

#[tauri::command]
async fn run_network_check(state: State<'_, AppState>) -> Result<NetworkCheckResult, String> {
    Ok(state.dns.run_diagnostics().await)
}

#[tauri::command]
async fn get_portal_status(state: State<'_, AppState>) -> Result<PortalStatus, String> {
    Ok(state.magis.status())
}

#[tauri::command]
async fn reset_portal_identity(state: State<'_, AppState>) -> Result<PortalStatus, String> {
    if let Ok(mut g) = state.vod_detail_cache.write() {
        g.clear();
    }
    if let Ok(mut g) = state.vod_stream_cache.write() {
        g.clear();
    }
    state.magis.reset_identity().await;
    Ok(state.magis.status())
}

#[tauri::command]
async fn toggle_favorite_vod(state: State<'_, AppState>, id: String) -> Result<Vec<String>, String> {
    Ok(state.storage.toggle_favorite_vod(&id))
}

#[tauri::command]
async fn clear_favorites_vod(state: State<'_, AppState>) -> Result<(), String> {
    state.storage.clear_favorites_vod();
    Ok(())
}

#[tauri::command]
async fn toggle_favorite_live(state: State<'_, AppState>, id: String) -> Result<Vec<String>, String> {
    Ok(state.storage.toggle_favorite_live(&id))
}

#[tauri::command]
async fn seed_default_live_favorites(
    state: State<'_, AppState>,
    channels: Vec<LiveChannel>,
) -> Result<FavoriteSeedResult, String> {
    let prefs = state.storage.prefs();
    let (matched_ids, matched_keys) =
        find_newly_matched_default_favorites(&channels, &prefs.seeded_default_favorite_keys);
    let (favorites_live, seeded_keys, newly_added_count, auto_enabled_favorites) =
        state.storage.seed_favorites_live(&matched_ids, &matched_keys);
    Ok(FavoriteSeedResult {
        favorites_live,
        seeded_keys,
        newly_added_count,
        auto_enabled_favorites,
    })
}

#[tauri::command]
async fn save_history(
    state: State<'_, AppState>,
    entry: WatchHistoryEntry,
) -> Result<Vec<WatchHistoryEntry>, String> {
    Ok(state.storage.save_history_entry(entry))
}

#[tauri::command]
async fn remove_history_item(
    state: State<'_, AppState>,
    media_id: String,
) -> Result<Vec<WatchHistoryEntry>, String> {
    Ok(state.storage.remove_history_entry(&media_id))
}

#[tauri::command]
async fn clear_history(state: State<'_, AppState>) -> Result<(), String> {
    state.storage.clear_history();
    Ok(())
}

#[tauri::command]
async fn save_prefs(state: State<'_, AppState>, prefs: AppPrefs) -> Result<AppPrefs, String> {
    state.dns.set_mode(DnsMode::from_str(&prefs.dns_mode));
    state.storage.set_prefs(prefs.clone());
    Ok(prefs)
}

#[tauri::command]
async fn rescue_poster_url(
    state: State<'_, AppState>,
    item: MediaItem,
    failed_url: Option<String>,
    prefer_wide: Option<bool>,
) -> Result<Option<String>, String> {
    Ok(state
        .poster_rescue
        .resolve_poster_url(&item, failed_url.as_deref(), prefer_wide.unwrap_or(false))
        .await)
}

#[tauri::command]
async fn mark_poster_failed(state: State<'_, AppState>, url: String) -> Result<(), String> {
    state.poster_rescue.mark_failed(&url);
    Ok(())
}

fn find_windows_exe_asset(rel: &Value) -> Option<(String, String, u64)> {
    let assets = rel.get("assets")?.as_array()?;
    let pick = |predicate: &dyn Fn(&str) -> bool| -> Option<(String, String, u64)> {
        assets.iter().find_map(|a| {
            let name = a.get("name").and_then(|n| n.as_str()).unwrap_or("").to_lowercase();
            if predicate(&name) {
                let dl = a
                    .get("browser_download_url")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .trim()
                    .to_string();
                let api = a
                    .get("url")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .trim()
                    .to_string();
                let size = a.get("size").and_then(|v| v.as_u64()).unwrap_or(0);
                if !dl.is_empty() || !api.is_empty() {
                    return Some((dl, api, size));
                }
            }
            None
        })
    };
    pick(&|n| n.ends_with(".exe") && n.contains("mitvplus-exe"))
        .or_else(|| pick(&|n| n.ends_with(".exe") && (n.contains("mitvplus") || n.contains("win"))))
}

fn parse_release_info(rel: &Value, current: &str) -> Option<GitHubReleaseInfo> {
    let tag = rel.get("tag_name").and_then(|v| v.as_str()).unwrap_or("").trim();
    if tag.is_empty() {
        return None;
    }
    let title = rel
        .get("name")
        .and_then(|v| v.as_str())
        .unwrap_or(tag)
        .trim()
        .to_string();
    let html_url = rel
        .get("html_url")
        .and_then(|v| v.as_str())
        .unwrap_or("https://github.com/iamravite/Mi-TV-Radio/releases")
        .trim()
        .to_string();
    let (dl_url, api_url, size) = find_windows_exe_asset(rel)?;
    let remote_num = parse_version_code(tag);
    let current_num = parse_version_code(current);
    let clean_tag = tag.trim_start_matches(['v', 'V']);
    let has_update = if remote_num > 0 && current_num > 0 {
        remote_num > current_num
    } else {
        !clean_tag.is_empty() && clean_tag != current
    };
    Some(GitHubReleaseInfo {
        tag_name: tag.to_string(),
        title,
        url: if dl_url.is_empty() { html_url } else { dl_url },
        asset_api_url: api_url,
        asset_size_bytes: size,
        has_update,
        message: if has_update {
            format!("Nueva versión disponible: {tag}")
        } else {
            format!("Ya tienes la versión más reciente ({tag}).")
        },
    })
}

#[tauri::command]
async fn check_app_update(state: State<'_, AppState>) -> Result<GitHubReleaseInfo, String> {
    let http = state.dns.build_http_client(4500, 10000);
    let token = releases_read_token();
    let current = app_version();

    let mut req_latest = http
        .get("https://api.github.com/repos/iamravite/Mi-TV-Radio/releases/latest")
        .header("User-Agent", "MiTVPlus-EXE/1.0")
        .header("Accept", "application/vnd.github+json");
    if !token.is_empty() {
        req_latest = req_latest.header("Authorization", format!("Bearer {token}"));
    }
    if let Ok(resp) = req_latest.send().await {
        if resp.status().is_success() {
            if let Ok(rel) = resp.json::<Value>().await {
                if let Some(info) = parse_release_info(&rel, current) {
                    return Ok(info);
                }
            }
        }
    }

    let mut req_list = http
        .get("https://api.github.com/repos/iamravite/Mi-TV-Radio/releases?per_page=8")
        .header("User-Agent", "MiTVPlus-EXE/1.0")
        .header("Accept", "application/vnd.github+json");
    if !token.is_empty() {
        req_list = req_list.header("Authorization", format!("Bearer {token}"));
    }
    let resp = req_list
        .send()
        .await
        .map_err(|_| "No se pudo consultar actualizaciones.".to_string())?;
    if !resp.status().is_success() {
        return Err("No se pudo consultar actualizaciones en este momento.".to_string());
    }
    let releases = resp
        .json::<Vec<Value>>()
        .await
        .map_err(|_| "No se pudo leer la información de actualización.".to_string())?;

    for rel in &releases {
        if let Some(info) = parse_release_info(rel, current) {
            return Ok(info);
        }
    }

    Ok(GitHubReleaseInfo {
        tag_name: format!("v{current}"),
        title: format!("Mi TV + v{current}"),
        url: "https://github.com/iamravite/Mi-TV-Radio/releases".to_string(),
        asset_api_url: String::new(),
        asset_size_bytes: 0,
        has_update: false,
        message: format!("Ya tienes la versión más reciente (v{current})."),
    })
}

#[tauri::command]
async fn download_and_install_update(
    state: State<'_, AppState>,
    url: String,
    asset_api_url: Option<String>,
    tag_name: Option<String>,
) -> Result<String, String> {
    let http = state.dns.build_http_client(8000, 180_000);
    let token = releases_read_token();
    let mut candidates = Vec::new();
    if let Some(api) = asset_api_url.as_deref().map(str::trim) {
        if !token.is_empty() && (api.starts_with("http://") || api.starts_with("https://")) {
            candidates.push((api.to_string(), true));
        }
    }
    let clean_url = url.trim();
    if clean_url.starts_with("http://") || clean_url.starts_with("https://") {
        candidates.push((clean_url.to_string(), false));
    }
    if candidates.is_empty() {
        return Err("La dirección de descarga no es válida.".to_string());
    }

    let mut bytes_opt = None;
    let mut last_err = String::from("No se pudo descargar el instalador.");
    for (cand_url, is_api) in candidates {
        let mut req = http
            .get(&cand_url)
            .header("User-Agent", "MiTVPlus-EXE/1.0")
            .header("Accept", "application/octet-stream");
        if is_api && !token.is_empty() {
            req = req.header("Authorization", format!("Bearer {token}"));
        }
        match req.send().await {
            Ok(resp) if resp.status().is_success() => match resp.bytes().await {
                Ok(b) if b.len() >= 250_000 => {
                    bytes_opt = Some(b);
                    break;
                }
                Ok(_) => last_err = "El archivo descargado está incompleto.".to_string(),
                Err(_) => last_err = "No se pudo completar la descarga.".to_string(),
            },
            Ok(_) => last_err = "El instalador no está disponible en este momento.".to_string(),
            Err(_) => last_err = "No se pudo conectar para descargar.".to_string(),
        }
    }

    let data = bytes_opt.ok_or(last_err)?;
    if !data.starts_with(b"MZ") {
        return Err("El instalador descargado no es válido.".to_string());
    }
    let clean_tag: String = tag_name
        .as_deref()
        .unwrap_or("latest")
        .chars()
        .filter(|c| c.is_ascii_alphanumeric() || *c == '.' || *c == '-' || *c == '_')
        .collect();
    let filename = format!(
        "MiTVPlus-EXE-{}.exe",
        if clean_tag.is_empty() { "latest" } else { &clean_tag }
    );
    let dest = std::env::temp_dir().join(filename);
    std::fs::write(&dest, &data)
        .map_err(|_| "No se pudo guardar el instalador.".to_string())?;
    std::process::Command::new(&dest)
        .spawn()
        .map_err(|_| "No se pudo iniciar el instalador.".to_string())?;
    Ok(dest.to_string_lossy().to_string())
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .setup(|app| {
            if let Some(window) = app.get_webview_window("main") {
                let _ = window.maximize();
            }
            let data_dir = app.path().app_data_dir()?;
            let resource_dir = app.path().resource_dir().ok();
            let storage = Arc::new(AppStorage::new(data_dir, resource_dir));
            let prefs = storage.prefs();
            let dns = DnsXResolver::new(DnsMode::from_str(&prefs.dns_mode));
            let proxy = tauri::async_runtime::block_on(StreamProxy::start(Arc::clone(&dns)))
                .map_err(|e| std::io::Error::new(std::io::ErrorKind::Other, e))?;
            let magis = MagisPortalClient::new(Arc::clone(&storage), Arc::clone(&dns));
            let tvplus = TvPlusResolver::new(Arc::clone(&dns));
            let moviezone = MovieZoneClient::new(Arc::clone(&dns));
            let poster_rescue = PosterRescueResolver::new(Arc::clone(&dns), Arc::clone(&storage));

            app.manage(AppState {
                storage,
                dns,
                proxy,
                magis,
                tvplus,
                moviezone,
                poster_rescue,
                vod_detail_cache: RwLock::new(HashMap::new()),
                vod_stream_cache: RwLock::new(HashMap::new()),
            });
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            get_bootstrap,
            fetch_vod_home,
            search_vod,
            fetch_vod_detail,
            resolve_vod_play,
            prewarm_continue_watching,
            rescue_poster_url,
            mark_poster_failed,
            get_live_categories,
            get_live_channels,
            save_live_portal_cache,
            resolve_live_play,
            toggle_m3u_source,
            add_custom_m3u,
            remove_m3u_source,
            set_dns_mode,
            run_network_check,
            get_portal_status,
            reset_portal_identity,
            toggle_favorite_vod,
            clear_favorites_vod,
            toggle_favorite_live,
            seed_default_live_favorites,
            save_history,
            remove_history_item,
            clear_history,
            save_prefs,
            check_app_update,
            download_and_install_update
        ])
        .run(tauri::generate_context!())
        .expect("error running Mi TV +");
}
