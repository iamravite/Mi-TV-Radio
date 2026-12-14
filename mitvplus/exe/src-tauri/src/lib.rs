pub mod dnsx;
pub mod m3u;
pub mod magis;
pub mod models;
pub mod moviezone;
pub mod proxy;
pub mod storage;
pub mod tvplus;

use crate::dnsx::{DnsMode, DnsXResolver};
use crate::m3u::{
    curated_directv_espn_channels, curated_extra_featured_channels, default_live_categories,
    load_portal_snapshot, parse_m3u_text, preset_m3u_sources,
};
use crate::magis::MagisPortalClient;
use crate::models::{
    normalize_catalog_items, AppPrefs, LiveCategoryInfo, LiveChannel, M3uAddonSource, MediaItem,
    NetworkCheckResult, PortalStatus, ResolvedStream, WatchHistoryEntry,
};
use crate::moviezone::MovieZoneClient;
use crate::proxy::StreamProxy;
use crate::storage::AppStorage;
use crate::tvplus::TvPlusResolver;
use serde::Serialize;
use std::collections::{HashMap, HashSet};
use std::sync::Arc;
use tauri::{Manager, State};

pub struct AppState {
    pub storage: Arc<AppStorage>,
    pub dns: Arc<DnsXResolver>,
    pub proxy: Arc<StreamProxy>,
    pub magis: Arc<MagisPortalClient>,
    pub tvplus: Arc<TvPlusResolver>,
    pub moviezone: Arc<MovieZoneClient>,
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
    pub snapshot_vod: Vec<MediaItem>,
    pub portal_status: PortalStatus,
    pub proxy_base_url: String,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveChannelsResult {
    pub channels: Vec<LiveChannel>,
    pub has_more: bool,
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
    let (_, primary_proxy) = proxy.register_stream(&resolved.url, &resolved.headers);
    resolved.proxy_url = primary_proxy;

    for v in &mut resolved.quality_variants {
        let headers = if v.headers.is_empty() {
            &resolved.headers
        } else {
            &v.headers
        };
        let (_, vp) = proxy.register_stream(&v.stream_url, headers);
        v.stream_url = vp;
    }

    for b in &mut resolved.backup_urls {
        let headers = if b.headers.is_empty() {
            &resolved.headers
        } else {
            &b.headers
        };
        let (_, bp) = proxy.register_stream(&b.url, headers);
        b.url = bp;
    }

    for sub in &mut resolved.subtitles {
        sub.proxy_url = proxy.register_subtitle_url(&sub.url, &resolved.headers);
    }

    resolved
}

#[tauri::command]
async fn get_bootstrap(state: State<'_, AppState>) -> Result<BootstrapPayload, String> {
    let prefs = state.storage.prefs();
    let m3u_sources = merge_m3u_sources(&state.storage);
    let snapshot_vod = load_portal_snapshot(&state.storage);
    Ok(BootstrapPayload {
        prefs,
        favorites_vod: state.storage.favorites_vod(),
        favorites_live: state.storage.favorites_live(),
        history: state.storage.history(),
        m3u_sources,
        live_categories: default_live_categories(),
        directv_espn_channels: curated_directv_espn_channels(),
        extra_featured_channels: curated_extra_featured_channels(),
        snapshot_vod,
        portal_status: state.magis.status(),
        proxy_base_url: state.proxy.base_url(),
    })
}

#[tauri::command]
async fn fetch_vod_home(
    state: State<'_, AppState>,
    root_key: String,
    page: Option<i32>,
) -> Result<Vec<MediaItem>, String> {
    let p = page.unwrap_or(1).max(1);
    let (portal_res, mz_res) = tokio::join!(
        state.magis.fetch_home(&root_key, p),
        state.moviezone.fetch_home(&root_key, p)
    );
    let mut merged = portal_res.unwrap_or_default();
    if let Ok(mz) = mz_res {
        merged.extend(mz);
    }
    if merged.is_empty() && p == 1 {
        let snap = load_portal_snapshot(&state.storage);
        let tab_key = match root_key.as_str() {
            "featured" => "FEATURED",
            "series" => "SERIES",
            "anime" => "ANIME",
            "kids" => "KIDS",
            "novelas" => "NOVELAS",
            _ => "MOVIES",
        };
        merged = snap
            .into_iter()
            .filter(|i| i.sections.iter().any(|s| s == tab_key))
            .collect();
    }
    Ok(normalize_catalog_items(merged))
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

#[tauri::command]
async fn fetch_vod_detail(
    state: State<'_, AppState>,
    item: MediaItem,
) -> Result<MediaItem, String> {
    if item.is_movie_zone || MovieZoneClient::is_movie_zone_id(&item.id) {
        if item.is_series_like() {
            let seasons = state.moviezone.fetch_seasons(&item.id, &item.title).await?;
            let mut updated = item;
            updated.seasons = seasons;
            return Ok(updated);
        }
        return Ok(item);
    }
    state
        .magis
        .fetch_detail(&item.id, item.is_series_like())
        .await
}

#[tauri::command]
async fn resolve_vod_play(
    state: State<'_, AppState>,
    content_id: String,
    series_id: Option<String>,
    track_index: Option<usize>,
    preferred_height: Option<i32>,
    auto_reset: Option<bool>,
) -> Result<ResolvedStream, String> {
    let pref_h = preferred_height.unwrap_or_else(|| state.storage.prefs().preferred_vod_height);
    let is_mz = MovieZoneClient::is_movie_zone_id(&content_id)
        || series_id
            .as_deref()
            .map(MovieZoneClient::is_movie_zone_id)
            .unwrap_or(false);
    if !is_mz && auto_reset.unwrap_or(false) {
        state.magis.reset_identity_if_cooled_down(45_000).await;
    }
    let resolved = if is_mz {
        state
            .moviezone
            .resolve(&content_id, series_id.as_deref())
            .await?
    } else {
        state
            .magis
            .resolve_vod(&content_id, series_id.as_deref(), pref_h, track_index)
            .await?
    };
    Ok(attach_proxy(&state.proxy, resolved))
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
        return Ok(LiveChannelsResult {
            channels: curated_directv_espn_channels(),
            has_more: false,
        });
    }
    if column_id == "addons" {
        let mut addon_channels = Vec::new();
        let sources = merge_m3u_sources(&state.storage);
        if sources.iter().any(|s| s.is_enabled && s.id == "directv_espn") {
            addon_channels.extend(curated_directv_espn_channels());
        }
        addon_channels.extend(state.storage.custom_channels());
        return Ok(LiveChannelsResult {
            channels: addon_channels,
            has_more: false,
        });
    }

    let p = page.unwrap_or(1).max(1);
    let ps = page_size.unwrap_or(120).clamp(1, 250);
    let (mut channels, has_more) = state
        .magis
        .get_live_channels(&column_id, &category_label, p, ps)
        .await
        .unwrap_or_else(|_| (Vec::new(), false));

    if column_id == "76182" && p == 1 {
        channels.extend(curated_extra_featured_channels());
        channels.extend(state.storage.custom_channels());
        let sources = merge_m3u_sources(&state.storage);
        if sources.iter().any(|s| s.id == "directv_espn" && s.is_enabled) {
            channels.extend(curated_directv_espn_channels());
        }
    }

    Ok(LiveChannelsResult { channels, has_more })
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
            source_label: "M3U".into(),
        }
    } else {
        return Err("Formato de stream no soportado".into());
    };

    Ok(attach_proxy(&state.proxy, resolved))
}

async fn sync_m3u_source_inner(state: &AppState, source_id: &str) -> Result<M3uSyncResult, String> {
    let mut sources = merge_m3u_sources(&state.storage);
    let Some(pos) = sources.iter().position(|s| s.id == source_id) else {
        return Err("Fuente M3U no encontrada".into());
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
            .map_err(|e| format!("Error descargando M3U: {e}"))?;
        if !resp.status().is_success() {
            return Err(format!("M3U HTTP {}", resp.status()));
        }
        let body = resp.text().await.map_err(|e| e.to_string())?;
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
        return Err("Ingresa un nombre y URL http(s) válidos".into());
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
async fn toggle_favorite_vod(state: State<'_, AppState>, id: String) -> Result<Vec<String>, String> {
    Ok(state.storage.toggle_favorite_vod(&id))
}

#[tauri::command]
async fn toggle_favorite_live(state: State<'_, AppState>, id: String) -> Result<Vec<String>, String> {
    Ok(state.storage.toggle_favorite_live(&id))
}

#[tauri::command]
async fn save_history(
    state: State<'_, AppState>,
    entry: WatchHistoryEntry,
) -> Result<Vec<WatchHistoryEntry>, String> {
    Ok(state.storage.save_history_entry(entry))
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

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .setup(|app| {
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

            app.manage(AppState {
                storage,
                dns,
                proxy,
                magis,
                tvplus,
                moviezone,
            });
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            get_bootstrap,
            fetch_vod_home,
            search_vod,
            fetch_vod_detail,
            resolve_vod_play,
            get_live_categories,
            get_live_channels,
            resolve_live_play,
            toggle_m3u_source,
            add_custom_m3u,
            remove_m3u_source,
            set_dns_mode,
            run_network_check,
            get_portal_status,
            toggle_favorite_vod,
            toggle_favorite_live,
            save_history,
            clear_history,
            save_prefs
        ])
        .run(tauri::generate_context!())
        .expect("error running Mi TV + Desktop");
}
