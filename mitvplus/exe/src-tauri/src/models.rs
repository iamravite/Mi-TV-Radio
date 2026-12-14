use regex::Regex;
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct EpisodeItem {
    pub id: String,
    pub season_number: i32,
    pub episode_number: i32,
    pub title: String,
    pub duration_minutes: i32,
    #[serde(default)]
    pub synopsis: String,
    #[serde(default)]
    pub thumbnail_url: String,
    #[serde(default)]
    pub series_id: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SeasonInfo {
    pub season_number: i32,
    pub title: String,
    pub episodes: Vec<EpisodeItem>,
    #[serde(default)]
    pub synopsis: String,
    #[serde(default)]
    pub year: i32,
    #[serde(default)]
    pub rating: f64,
    #[serde(default)]
    pub duration_minutes: i32,
    #[serde(default)]
    pub genres: Vec<String>,
    #[serde(default)]
    pub director: String,
    #[serde(default)]
    pub cast: Vec<String>,
    #[serde(default)]
    pub poster_url: String,
    #[serde(default)]
    pub backdrop_url: String,
    #[serde(default)]
    pub display_title: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MediaItem {
    pub id: String,
    pub title: String,
    pub year: i32,
    pub rating: f64,
    pub duration_minutes: i32,
    /// MOVIE | SERIES | ANIME | KIDS | NOVELA
    pub kind: String,
    /// FEATURED | MOVIES | SERIES | KIDS | ANIME | NOVELAS
    pub sections: Vec<String>,
    pub rail_name: String,
    pub genres: Vec<String>,
    pub director: String,
    pub cast: Vec<String>,
    pub synopsis: String,
    pub poster_url: String,
    pub backdrop_url: String,
    #[serde(default)]
    pub stream_url: String,
    #[serde(default)]
    pub seasons: Vec<SeasonInfo>,
    #[serde(default)]
    pub is_2026_release: bool,
    #[serde(default = "default_portal_type")]
    pub portal_type: String,
    #[serde(default = "default_true")]
    pub is_portal: bool,
    #[serde(default)]
    pub is_movie_zone: bool,
    #[serde(default)]
    pub alias: String,
}

fn default_portal_type() -> String {
    "movie".to_string()
}

fn default_true() -> bool {
    true
}

impl MediaItem {
    pub fn is_series_like(&self) -> bool {
        matches!(self.kind.as_str(), "SERIES" | "NOVELA")
            || self.portal_type.eq_ignore_ascii_case("teleplay")
            || !self.seasons.is_empty()
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveCategoryInfo {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub code: String,
    #[serde(default)]
    pub is_directv_espn: bool,
    #[serde(default)]
    pub is_addon: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveChannel {
    pub id: String,
    pub number: i32,
    pub name: String,
    pub category: String,
    #[serde(default)]
    pub logo_url: String,
    pub stream_url: String,
    #[serde(default)]
    pub is_247: bool,
    #[serde(default = "default_portal_source")]
    pub source_id: String,
    #[serde(default)]
    pub channel_code: String,
    #[serde(default)]
    pub is_portal: bool,
    #[serde(default)]
    pub is_tv_plus: bool,
}

fn default_portal_source() -> String {
    "portal".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct StreamQualityVariant {
    pub label: String,
    pub height_px: i32,
    pub stream_url: String,
    #[serde(default)]
    pub headers: HashMap<String, String>,
    pub track_index: i32,
    #[serde(default)]
    pub audio_info: String,
    #[serde(default)]
    pub codec: String,
    #[serde(default)]
    pub container: String,
    #[serde(default)]
    pub audio_codec: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SubtitleTrackInfo {
    pub language: String,
    pub url: String,
    #[serde(default)]
    pub format: String,
    #[serde(default)]
    pub proxy_url: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BackupStreamUrl {
    pub url: String,
    #[serde(default)]
    pub headers: HashMap<String, String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ResolvedStream {
    pub url: String,
    #[serde(default)]
    pub headers: HashMap<String, String>,
    pub mime_type: String,
    #[serde(default)]
    pub proxy_url: String,
    #[serde(default)]
    pub quality_variants: Vec<StreamQualityVariant>,
    #[serde(default)]
    pub selected_track_index: i32,
    #[serde(default)]
    pub subtitles: Vec<SubtitleTrackInfo>,
    #[serde(default)]
    pub backup_urls: Vec<BackupStreamUrl>,
    #[serde(default)]
    pub source_label: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct M3uAddonSource {
    pub id: String,
    pub name: String,
    pub description: String,
    pub url: String,
    #[serde(default)]
    pub channel_count: usize,
    #[serde(default)]
    pub is_enabled: bool,
    #[serde(default = "default_true")]
    pub is_preset: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct WatchHistoryEntry {
    pub item: MediaItem,
    pub position_secs: f64,
    pub duration_secs: f64,
    pub updated_at_ms: u64,
    #[serde(default)]
    pub last_episode_id: String,
    #[serde(default)]
    pub last_episode_label: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct VodTrackOverride {
    #[serde(default)]
    pub audio_language: Option<String>,
    #[serde(default)]
    pub subtitle_enabled: Option<bool>,
    #[serde(default)]
    pub subtitle_language: Option<String>,
    #[serde(default)]
    pub subtitle_size: Option<String>,
    #[serde(default)]
    pub subtitle_color: Option<String>,
    #[serde(default)]
    pub subtitle_background: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct LiveSubtitleOverride {
    #[serde(default)]
    pub subtitle_enabled: bool,
    #[serde(default)]
    pub subtitle_track_id: Option<String>,
    #[serde(default)]
    pub subtitle_language: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AppPrefs {
    #[serde(default = "default_aspect")]
    pub aspect_ratio: String,
    #[serde(default = "default_dns_mode")]
    pub dns_mode: String,
    #[serde(default = "default_vod_height")]
    pub preferred_vod_height: i32,
    #[serde(default = "default_volume")]
    pub volume: f64,
    #[serde(default)]
    pub last_channel_id: String,
    #[serde(default = "default_favorite_sort")]
    pub favorite_sort_order: String,
    #[serde(default)]
    pub live_favorites_only: bool,
    #[serde(default)]
    pub seeded_default_favorite_keys: Vec<String>,
    #[serde(default = "default_true")]
    pub subtitle_enabled: bool,
    #[serde(default = "default_subtitle_lang")]
    pub subtitle_language: String,
    #[serde(default = "default_audio_lang")]
    pub audio_language: String,
    #[serde(default = "default_subtitle_size")]
    pub subtitle_size: String,
    #[serde(default = "default_subtitle_color")]
    pub subtitle_color: String,
    #[serde(default = "default_subtitle_bg")]
    pub subtitle_background: String,
    #[serde(default)]
    pub recent_channel_ids: Vec<String>,
    #[serde(default)]
    pub per_channel_resolutions: HashMap<String, i32>,
    #[serde(default)]
    pub per_vod_overrides: HashMap<String, VodTrackOverride>,
    #[serde(default)]
    pub per_channel_subtitles: HashMap<String, LiveSubtitleOverride>,
}

fn default_aspect() -> String {
    "CONTAIN".to_string()
}

fn default_dns_mode() -> String {
    "DIRECT".to_string()
}

fn default_vod_height() -> i32 {
    720
}

fn default_volume() -> f64 {
    1.0
}

fn default_favorite_sort() -> String {
    "BY_NAME_ASC".to_string()
}

fn default_subtitle_lang() -> String {
    "Español".to_string()
}

fn default_audio_lang() -> String {
    "Español Latino".to_string()
}

fn default_subtitle_size() -> String {
    "MEDIUM".to_string()
}

fn default_subtitle_color() -> String {
    "WHITE".to_string()
}

fn default_subtitle_bg() -> String {
    "TRANSLUCENT".to_string()
}

impl Default for AppPrefs {
    fn default() -> Self {
        Self {
            aspect_ratio: default_aspect(),
            dns_mode: default_dns_mode(),
            preferred_vod_height: default_vod_height(),
            volume: default_volume(),
            last_channel_id: String::new(),
            favorite_sort_order: default_favorite_sort(),
            live_favorites_only: false,
            seeded_default_favorite_keys: Vec::new(),
            subtitle_enabled: true,
            subtitle_language: default_subtitle_lang(),
            audio_language: default_audio_lang(),
            subtitle_size: default_subtitle_size(),
            subtitle_color: default_subtitle_color(),
            subtitle_background: default_subtitle_bg(),
            recent_channel_ids: Vec::new(),
            per_channel_resolutions: HashMap::new(),
            per_vod_overrides: HashMap::new(),
            per_channel_subtitles: HashMap::new(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FavoriteSeedResult {
    pub favorites_live: Vec<String>,
    pub seeded_keys: Vec<String>,
    pub newly_added_count: usize,
    pub auto_enabled_favorites: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct GitHubReleaseInfo {
    pub tag_name: String,
    pub title: String,
    pub url: String,
    #[serde(default)]
    pub asset_api_url: String,
    #[serde(default)]
    pub asset_size_bytes: u64,
    pub has_update: bool,
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PortalStatus {
    pub ready: bool,
    pub user_id: String,
    pub uses_seed: bool,
    pub is_shared: bool,
    pub usable_seeds: usize,
    pub total_seeds: usize,
    pub preferred_host: String,
    pub last_error: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NetworkCheckResult {
    pub has_internet: bool,
    pub latency_ms: i64,
    pub dns_mode: String,
    pub doh_working: bool,
    pub portal_reachable: bool,
    pub summary: String,
}

// ─────────────────────────────────────────────────────────────────────────────
// Catalog Sanitizers, Classification & Resolution Helpers
// ─────────────────────────────────────────────────────────────────────────────

pub fn is_prohibited_adult_text(text: &str) -> bool {
    static ADULT_RE: OnceLock<Regex> = OnceLock::new();
    static ADULT_WORD_RE: OnceLock<Regex> = OnceLock::new();
    let clean = text.trim();
    if clean.is_empty() {
        return false;
    }
    let without_safe = clean.replace("adult swim", "").replace("Adult Swim", "");
    let re = ADULT_RE.get_or_init(|| {
        Regex::new(r"(?i)(\b(xxx|porn|porno|pornograf[ií]a|pornographic|er[oó]tic[oa]?|hentai|nsfw|onlyfans|playboy|penthouse|hustler|brazzers|xvideos|xnxx|redtube|youporn|sexmex|adulto|adultos|solo\s*adultos)\b|\+?18\+|18\s*\+|\+18\b|para\s*adultos)").unwrap()
    });
    if re.is_match(&without_safe) {
        return true;
    }
    if without_safe.contains("76208") {
        return true;
    }
    let word_re = ADULT_WORD_RE.get_or_init(|| Regex::new(r"(?i)\badult\b").unwrap());
    word_re.is_match(&without_safe)
}

pub fn is_prohibited_adult_entry(fields: &[&str]) -> bool {
    fields.iter().any(|f| !f.trim().is_empty() && is_prohibited_adult_text(f))
}

pub fn sanitize_provider_text(raw: &str, fallback: &str) -> String {
    static PROVIDER_RE: OnceLock<Regex> = OnceLock::new();
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return fallback.to_string();
    }
    let re = PROVIDER_RE.get_or_init(|| {
        Regex::new(r"(?i)(xupertv|magistv|magis\s*portal|moviezone|tvplus|kino)").unwrap()
    });
    if re.is_match(trimmed) {
        fallback.to_string()
    } else {
        trimmed.to_string()
    }
}

pub fn has_explicit_season_or_episode_marker(raw: &str) -> bool {
    static PAIR_RE: OnceLock<Regex> = OnceLock::new();
    static SPACE_EP_RE: OnceLock<Regex> = OnceLock::new();
    static X_EP_RE: OnceLock<Regex> = OnceLock::new();
    static TEMP_RE: OnceLock<Regex> = OnceLock::new();
    static TRAIL_EP_RE: OnceLock<Regex> = OnceLock::new();
    static TRAIL_S_RE: OnceLock<Regex> = OnceLock::new();
    static MINI_RE: OnceLock<Regex> = OnceLock::new();
    static OPEN_SEASON_RE: OnceLock<Regex> = OnceLock::new();

    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return false;
    }
    let open_re = OPEN_SEASON_RE.get_or_init(|| Regex::new(r"(?i)\bopen\s+season\b").unwrap());
    let cleaned = open_re.replace_all(trimmed, "");

    let pair_re = PAIR_RE.get_or_init(|| {
        Regex::new(r"(?i)(?:\s*[-·:|/_]\s*|\s+|\()?\b[ts]\s*\d{1,2}(?:\s*[-·:|/xX_.]?\s*e\s*\d{1,3}|[_./-]\s*\d{1,3})\b\)?").unwrap()
    });
    let space_ep_re = SPACE_EP_RE.get_or_init(|| {
        Regex::new(r"(?i)(?:\s*[-·:|/_]\s*|\s+)\b[ts]\d{1,2}\s+\d{1,3}\s*$").unwrap()
    });
    let x_ep_re = X_EP_RE.get_or_init(|| {
        Regex::new(r"(?:\s*[-·:|/]\s*|\s+)\d{1,2}[x×]\d{1,3}\b").unwrap()
    });
    let temp_re = TEMP_RE.get_or_init(|| {
        Regex::new(r"(?i)(?:[\(\[\-·:|/\s]+)?\b(?:temporada|season|temp\.?)\s*\d{1,2}(?:\s*[-·:|/\s]*\b(?:episodio|episode|cap[ií]tulo|cap\.?|ep\.?)\s*\d{1,3})?[\)\]]?").unwrap()
    });
    let trail_ep_re = TRAIL_EP_RE.get_or_init(|| {
        Regex::new(r"(?i)(?:[\(\[\-·:|/\s]+)?\b(?:episodio|episode|cap[ií]tulo|ep\.?|cap\.?)\s*\d{1,3}[\)\]]?\s*$").unwrap()
    });
    let trail_s_re = TRAIL_S_RE.get_or_init(|| {
        Regex::new(r"(?:[\(\[\-·:|/_\s]+)?\b[TtSs]\d{1,2}[\)\]]?\s*$").unwrap()
    });
    let mini_re = MINI_RE.get_or_init(|| {
        Regex::new(r"(?i)\b(?:miniserie|mini[\s-]?series|tv\s*series|telenovela)\b").unwrap()
    });

    pair_re.is_match(&cleaned)
        || space_ep_re.is_match(&cleaned)
        || x_ep_re.is_match(&cleaned)
        || temp_re.is_match(&cleaned)
        || trail_ep_re.is_match(&cleaned)
        || trail_s_re.is_match(&cleaned)
        || mini_re.is_match(&cleaned)
}

pub fn strip_season_episode_tokens(raw: &str) -> String {
    static PAIR_RE: OnceLock<Regex> = OnceLock::new();
    static SPACE_EP_RE: OnceLock<Regex> = OnceLock::new();
    static X_EP_RE: OnceLock<Regex> = OnceLock::new();
    static TEMP_RE: OnceLock<Regex> = OnceLock::new();
    static TRAIL_EP_RE: OnceLock<Regex> = OnceLock::new();
    static TRAIL_S_RE: OnceLock<Regex> = OnceLock::new();
    static MULTI_WS_RE: OnceLock<Regex> = OnceLock::new();

    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    let pair_re = PAIR_RE.get_or_init(|| {
        Regex::new(r"(?i)(?:\s*[-·:|/_]\s*|\s+|\()?\b[ts]\s*\d{1,2}(?:\s*[-·:|/xX_.]?\s*e\s*\d{1,3}|[_./-]\s*\d{1,3})\b\)?").unwrap()
    });
    let space_ep_re = SPACE_EP_RE.get_or_init(|| {
        Regex::new(r"(?i)(?:\s*[-·:|/_]\s*|\s+)\b[ts]\d{1,2}\s+\d{1,3}\s*$").unwrap()
    });
    let x_ep_re = X_EP_RE.get_or_init(|| {
        Regex::new(r"(?:\s*[-·:|/]\s*|\s+)\d{1,2}[x×]\d{1,3}\b").unwrap()
    });
    let temp_re = TEMP_RE.get_or_init(|| {
        Regex::new(r"(?i)(?:[\(\[\-·:|/\s]+)?\b(?:temporada|season|temp\.?)\s*\d{1,2}(?:\s*[-·:|/\s]*\b(?:episodio|episode|cap[ií]tulo|cap\.?|ep\.?)\s*\d{1,3})?[\)\]]?").unwrap()
    });
    let trail_ep_re = TRAIL_EP_RE.get_or_init(|| {
        Regex::new(r"(?i)(?:[\(\[\-·:|/\s]+)?\b(?:episodio|episode|cap[ií]tulo|ep\.?|cap\.?)\s*\d{1,3}[\)\]]?\s*$").unwrap()
    });
    let trail_s_re = TRAIL_S_RE.get_or_init(|| {
        Regex::new(r"(?:[\(\[\-·:|/_\s]+)?\b[TtSs]\d{1,2}[\)\]]?\s*$").unwrap()
    });
    let ws_re = MULTI_WS_RE.get_or_init(|| Regex::new(r"\s{2,}").unwrap());

    let mut s = pair_re.replace_all(trimmed, " ").into_owned();
    s = space_ep_re.replace_all(&s, " ").into_owned();
    s = x_ep_re.replace_all(&s, " ").into_owned();
    s = temp_re.replace_all(&s, " ").into_owned();
    s = trail_ep_re.replace_all(&s, " ").into_owned();
    s = trail_s_re.replace_all(&s, "").into_owned();
    s = ws_re.replace_all(&s, " ").into_owned();
    s.trim_matches(|c: char| " -·:|/,_".contains(c)).to_string()
}

pub fn clean_vod_program_title(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    let cleaned = strip_season_episode_tokens(trimmed);
    if cleaned.is_empty() {
        trimmed.to_string()
    } else {
        cleaned
    }
}

pub fn clean_episode_title(raw_episode_title: &str, series_title: &str, episode_number: i32) -> String {
    let fallback = if episode_number > 0 {
        format!("Episodio {episode_number}")
    } else {
        String::new()
    };
    let trimmed = raw_episode_title.trim();
    if trimmed.is_empty() {
        return fallback;
    }
    let mut cleaned = strip_season_episode_tokens(trimmed);
    let clean_series = clean_vod_program_title(series_title);
    if !clean_series.is_empty() && !cleaned.is_empty() {
        if cleaned.eq_ignore_ascii_case(&clean_series) {
            cleaned.clear();
        } else if cleaned.to_lowercase().starts_with(&clean_series.to_lowercase()) {
            let rest = cleaned[clean_series.len()..].trim_matches(|c: char| " -·:|/,_".contains(c));
            cleaned = strip_season_episode_tokens(rest);
        }
    }
    if cleaned.is_empty() {
        fallback
    } else {
        cleaned
    }
}

pub fn infer_channel_category(name: &str, original_category: &str) -> String {
    let clean_cat = original_category.trim();
    if !clean_cat.is_empty()
        && !clean_cat.eq_ignore_ascii_case("Todos")
        && !clean_cat.eq_ignore_ascii_case("General")
    {
        return clean_cat.to_string();
    }
    static PATTERNS: OnceLock<Vec<(Regex, &'static str)>> = OnceLock::new();
    let list = PATTERNS.get_or_init(|| {
        vec![
            (Regex::new(r"(?i)\b(COL|COLOMBIA|CARACOL|RCN|WIN\s*SPORTS)\b").unwrap(), "Colombia"),
            (Regex::new(r"(?i)\b(VEN|VENEZUELA|VENEVISION|TELEVEN|GLOBOVISION)\b").unwrap(), "Venezuela"),
            (Regex::new(r"(?i)\b(ECU|ECUADOR|ECUAVISA|TELEAMAZONAS)\b").unwrap(), "Ecuador"),
            (Regex::new(r"(?i)\b(CHL|CHILE|CHILEVISION|MEGA\s*CL|TVN\s*CHILE)\b").unwrap(), "Chile"),
            (Regex::new(r"(?i)\b(MEX|M[EÉ]XICO|AZTECA|LAS\s*ESTRELLAS|TUDN|CANAL\s*5)\b").unwrap(), "México"),
            (Regex::new(r"(?i)\b(PER|PER[UÚ]|LATINA|AMERICA\s*TV|ATV|TV\s*PERU)\b").unwrap(), "Perú"),
            (Regex::new(r"(?i)\b(ARG|ARGENTINA|TELEFE|EL\s*TRECE|TYC|TN|C5N)\b").unwrap(), "Argentina"),
            (Regex::new(r"(?i)\b(ESP|ESPA[ÑN]A|TVE|ANTENA\s*3|TELECINCO|LA\s*SEXTA)\b").unwrap(), "España"),
            (Regex::new(r"(?i)\b(USA|UNIVISION|TELEMUNDO|GALAVISION)\b").unwrap(), "Estados Unidos"),
            (Regex::new(r"(?i)\b(CUB|CUBA|CUBAVISION|TELEREBELDE|MARTI)\b").unwrap(), "Cuba"),
            (Regex::new(r"(?i)\b(ESPN|DSPORTS|DIRECTV\s*SPORTS|FOX\s*SPORTS|DEPORTE|DAZN|BEIN)\b").unwrap(), "Deportes"),
            (Regex::new(r"(?i)\b(CNN|DW|NOTICIAS|FRANCE\s*24|EURONEWS|BBC)\b").unwrap(), "Noticias"),
            (Regex::new(r"(?i)\b(HBO|CINEMAX|STAR\s*CHANNEL|WARNER|TNT|AXN|SONY|PARAMOUNT|AMC|CINE)\b").unwrap(), "Cine y Series"),
            (Regex::new(r"(?i)\b(CARTOON|NICKELODEON|DISNEY|DISCOVERY\s*KIDS|INFANTIL|KIDS)\b").unwrap(), "Infantil"),
            (Regex::new(r"(?i)\b(MTV|VH1|HTV|TELEHIT|MUSICA|MÚSICA)\b").unwrap(), "Música"),
            (Regex::new(r"(?i)\b(DISCOVERY|NAT\s*GEO|NATIONAL\s*GEOGRAPHIC|HISTORY|ANIMAL\s*PLANET)\b").unwrap(), "Cultura"),
        ]
    });
    for (re, label) in list {
        if re.is_match(name) {
            return (*label).to_string();
        }
    }
    "General".to_string()
}

pub fn parse_resolution_height(raw_text: &str, bitrate_bps: i64) -> i32 {
    static RES_PX_RE: OnceLock<Regex> = OnceLock::new();
    static DIM_RE: OnceLock<Regex> = OnceLock::new();
    let lower = raw_text.to_lowercase();
    if let Some(m) = RES_PX_RE
        .get_or_init(|| Regex::new(r"\b(2160|1440|1080|720|540|480|360|240)p\b").unwrap())
        .captures(&lower)
    {
        if let Ok(h) = m[1].parse::<i32>() {
            return h;
        }
    }
    if let Some(m) = DIM_RE
        .get_or_init(|| Regex::new(r"\b\d{3,4}[x×](\d{3,4})\b").unwrap())
        .captures(&lower)
    {
        if let Ok(h) = m[1].parse::<i32>() {
            return h;
        }
    }
    if lower.contains("4k") || lower.contains("uhd") {
        return 2160;
    }
    if lower.contains("fhd") || lower.contains("full hd") {
        return 1080;
    }
    if lower.contains("hd") || lower.contains("high") {
        return 720;
    }
    if lower.contains("sd") || lower.contains("low") || lower.contains("fluent") {
        return 480;
    }
    if bitrate_bps >= 5_500_000 {
        1080
    } else if bitrate_bps >= 2_200_000 {
        720
    } else if bitrate_bps >= 900_000 {
        480
    } else if bitrate_bps > 0 {
        360
    } else {
        0
    }
}

pub fn select_best_variant_index(variants: &[StreamQualityVariant], preferred_height: i32) -> usize {
    if variants.is_empty() {
        return 0;
    }
    let target = if preferred_height > 0 { preferred_height } else { 720 };
    let mut best_idx = 0usize;
    let mut best_score = i64::MAX;
    for (idx, v) in variants.iter().enumerate() {
        let h = v.height_px;
        let diff = if h <= 0 {
            2500
        } else if h <= target {
            (target - h) as i64
        } else {
            1200 + (h - target) as i64
        };
        let enc_lower = v.codec.to_lowercase();
        let codec_pen = if enc_lower.contains("264") || enc_lower.contains("avc") {
            0
        } else {
            40
        };
        let s = diff + codec_pen;
        if s < best_score {
            best_score = s;
            best_idx = idx;
        }
    }
    best_idx
}

pub fn is_non_anime_family_cartoon(title: &str, genres: &[String], rail_name: &str) -> bool {
    let mut combined = String::with_capacity(title.len() + rail_name.len() + 64);
    combined.push_str(&title.to_lowercase());
    combined.push(' ');
    for g in genres {
        combined.push_str(&g.to_lowercase());
        combined.push(' ');
    }
    combined.push_str(&rail_name.to_lowercase());

    const STRONG_ANIME_SIGNALS: &[&str] = &[
        "anime", "animé", "crunchyroll", "shonen", "seinen", "isekai", "naruto",
        "dragon ball", "one piece", "bleach", "jujutsu", "kimetsu", "demon slayer",
        "attack on titan", "shingeki", "my hero academia", "boku no hero",
        "chainsaw man", "death note", "fullmetal", "hunter x hunter", "evangelion",
        "ghibli", "miyazaki", "saint seiya", "caballeros del zodiaco", "sailor moon",
        "pokemon", "pokémon", "digimon", "yu-gi-oh", "yugioh", "captain tsubasa",
        "supercampeones", "inuyasha", "ranma", "doraemon", "shin chan", "akirA",
    ];
    if STRONG_ANIME_SIGNALS.iter().any(|s| combined.contains(&s.to_lowercase())) {
        return false;
    }

    const WESTERN_FAMILY_KEYWORDS: &[&str] = &[
        "mickey", "donald", "goofy", "pluto", "minnie", "looney tunes", "bugs bunny",
        "tom y jerry", "tom & jerry", "scooby", "flintstones", "picapiedra",
        "peppa", "paw patrol", "patrulla canina", "bluey", "cocomelon", "bob esponja",
        "spongebob", "simpsons", "simpson", "family guy", "padre de familia",
        "rick and morty", "rick y morty", "south park", "futurama", "gravity falls",
        "adventure time", "hora de aventura", "steven universe", "gumball", "ben 10",
        "teen titans", "jóvenes titanes", "pixar", "disney", "dreamworks",
        "illumination", "toy story", "cars", "shrek", "frozen", "moana", "encanto",
        "coco", "increibles", "increíbles", "incredibles", "tinker bell", "campanita",
        "monsters", "buscando a nemo", "finding nemo", "finding dory", "ratatouille",
        "wall-e", "brave", "valiente", "zootopia", "raya", "luca", "turning red",
        "elemental", "intensamente", "inside out", "minion", "gru",
        "mi villano favorito", "kung fu panda", "madagascar",
        "como entrenar a tu dragon", "how to train your dragon", "hotel transylvania",
        "era de hielo", "ice age", "garfield", "smurfs", "pitufos", "alvin",
        "bob el constructor", "pj masks", "miraculous", "ladybug", "barbie",
        "sonic", "super mario", "mario bros",
    ];
    WESTERN_FAMILY_KEYWORDS.iter().any(|k| combined.contains(k))
}

pub fn ensure_consistent_media_classification(mut item: MediaItem) -> MediaItem {
    let mut sections: HashSet<String> = item.sections.into_iter().collect();
    let lower_genres: Vec<String> = item.genres.iter().map(|g| g.to_lowercase()).collect();
    let lower_rail = item.rail_name.to_lowercase();

    if lower_genres.iter().any(|g| g.contains("infantil") || g.contains("kids"))
        || lower_rail.contains("kids")
        || lower_rail.contains("infantil")
    {
        sections.insert("KIDS".to_string());
    }
    if lower_genres.iter().any(|g| g.contains("anime") || g.contains("animé"))
        || lower_rail.contains("anime")
        || lower_rail.contains("animé")
    {
        sections.insert("ANIME".to_string());
    }
    if lower_genres.iter().any(|g| g.contains("novela")) || lower_rail.contains("novela") {
        sections.insert("NOVELAS".to_string());
    }

    if (item.kind == "ANIME" || sections.contains("ANIME"))
        && is_non_anime_family_cartoon(&item.title, &item.genres, &item.rail_name)
    {
        sections.remove("ANIME");
        sections.insert("KIDS".to_string());
        item.kind = "KIDS".to_string();
    }

    if item.kind == "KIDS" {
        sections.insert("KIDS".to_string());
    } else if item.kind == "ANIME" {
        sections.insert("ANIME".to_string());
    }

    if matches!(item.kind.as_str(), "SERIES" | "NOVELA") {
        sections.remove("MOVIES");
        if item.kind == "NOVELA" {
            sections.insert("NOVELAS".to_string());
        } else {
            sections.insert("SERIES".to_string());
        }
    } else if item.kind == "MOVIE" && !sections.contains("ANIME") && !sections.contains("KIDS") {
        sections.insert("MOVIES".to_string());
    }
    item.sections = sections.into_iter().collect();
    item
}

pub fn normalize_catalog_items(items: Vec<MediaItem>) -> Vec<MediaItem> {
    let mut map: HashMap<String, MediaItem> = HashMap::new();
    let mut order: Vec<String> = Vec::new();
    for raw in items {
        if is_prohibited_adult_entry(&[&raw.title, &raw.rail_name, &raw.alias]) {
            continue;
        }
        let item = ensure_consistent_media_classification(raw);
        if let Some(existing) = map.get_mut(&item.id) {
            let mut merged: HashSet<String> = existing.sections.iter().cloned().collect();
            for s in &item.sections {
                merged.insert(s.clone());
            }
            existing.sections = merged.into_iter().collect();
            if existing.poster_url.is_empty() && !item.poster_url.is_empty() {
                existing.poster_url = item.poster_url.clone();
            }
            if existing.backdrop_url.is_empty() && !item.backdrop_url.is_empty() {
                existing.backdrop_url = item.backdrop_url.clone();
            }
        } else {
            order.push(item.id.clone());
            map.insert(item.id.clone(), item);
        }
    }
    order.into_iter().filter_map(|id| map.remove(&id)).collect()
}

pub fn select_balanced_vod_cache_items(items: Vec<MediaItem>, max_items: usize) -> Vec<MediaItem> {
    let normalized = normalize_catalog_items(items);
    if normalized.len() <= max_items {
        return normalized;
    }
    let quotas: &[(&str, usize)] = &[
        ("KIDS", 220),
        ("ANIME", 220),
        ("NOVELAS", 160),
        ("FEATURED", 280),
        ("MOVIES", 460),
        ("SERIES", 460),
    ];
    let mut selected: Vec<MediaItem> = Vec::with_capacity(max_items);
    let mut seen: HashSet<String> = HashSet::new();

    for (sec, quota) in quotas {
        let mut taken = 0usize;
        for it in &normalized {
            if selected.len() >= max_items || taken >= *quota {
                break;
            }
            if it.sections.iter().any(|s| s == sec) && seen.insert(it.id.clone()) {
                selected.push(it.clone());
                taken += 1;
            }
        }
    }
    for it in normalized {
        if selected.len() >= max_items {
            break;
        }
        if seen.insert(it.id.clone()) {
            selected.push(it);
        }
    }
    selected
}

