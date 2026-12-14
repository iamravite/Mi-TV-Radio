use crate::dnsx::DnsXResolver;
use crate::models::{
    clean_episode_title, clean_vod_program_title, ensure_consistent_media_classification,
    has_explicit_season_or_episode_marker, infer_channel_category, is_prohibited_adult_entry,
    is_prohibited_adult_text, normalize_catalog_items, parse_resolution_height,
    sanitize_provider_text, select_best_variant_index, BackupStreamUrl, EpisodeItem,
    LiveCategoryInfo, LiveChannel, MediaItem, PortalStatus, ResolvedStream, SeasonInfo,
    StreamQualityVariant, SubtitleTrackInfo,
};
use crate::storage::AppStorage;
use base64::engine::general_purpose::STANDARD as B64;
use base64::Engine;
use cipher::{block_padding::Pkcs7, BlockDecryptMut, BlockEncryptMut, KeyInit};
use md5::{Digest, Md5};
use rand::seq::SliceRandom;
use rand::RngCore;
use regex::Regex;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use serde_json::{json, Map, Value};
use std::collections::{HashMap, HashSet};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, OnceLock, RwLock};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};
use tokio::sync::Mutex;

type TdesEde3EcbEnc = ecb::Encryptor<des::TdesEde3>;
type TdesEde3EcbDec = ecb::Decryptor<des::TdesEde3>;

const KEY_HEX: &str = "db5ddfdb869cff5e1beffe1cd37fdadb4f7fdfcdde69dd5b";
const PORTAL_CODE: &str = "masnew";
const APP_ID: &str = "com.android.msandroid";
const APK_VERSION: &str = "49920";
const LIVE_APP_VERSION: &str = "49920";
const SPKG_VER: &str = "2024-12-06 10:43:45_33_13_";
const CLIENT_META_SALT: &str = "213f24ac-14b7-4c03-a209-383ead1b014f";
const USER_AGENT: &str = "okhttp/3.12.12";
const UA_CDN: &str = "Ranger/4.9.4-17294ac0";
const SNTOKEN_SALT: &str = "ntFT65w6itH!lHCPw7D=@qnsFC5adD28";
const FIXED_MAC: &str = "02:00:00:00:00:00";
const FIXED_RESERVE1: &str = "583442714b345572434a4d5769637461545a735936413d3d";
const FIXED_DRM_ID: &str = "0iSGEyv2EqiS/nqI/I3hqdu12irw5Q3/uqrWvRFx9bM=";

const KINO_SEED_URL: &str = "https://x.xkplugins.site/seed";
const KINO_BEARER_DEFAULT: &str = "UPdTgzYTsjit9K1MvT_KbCMnXOLOXeeWn3fYzluESfY";
const SEED_URL: &str =
    "https://raw.githubusercontent.com/cristianco7/XUPER-HYDRA-PORT-WEBOS/seeds/seeds.json";
const SHARED_EMAIL: &str = "kinoplayer@outlook.es";
const SHARED_PASSWORD_RAW: &str = "Cris2337677";
const SHARED_PASSWORD_SALT: &str = "cloudstream";
const GEO_BLOCKED: &str = "portal100024";
const SESSION_DEAD_CODES: &[&str] = &[
    "aaa100027",
    "aaa100028",
    "aaa100080",
    "aaa100082",
    "aaa100083",
    "portal200001",
];

const SESSION_MAX_AGE_MS: u64 = 21_600_000;
const SESSION_FILE_MS: u64 = 5_400_000;
const DEAD_SEED_MS: u64 = 21_600_000;
const SEED_MIN_LIFE_MS: u64 = 300_000;
const SEED_LOW_POOL: usize = 10;
const SEED_POOL_FRESH_MS: u64 = 600_000;
const SEED_MAX: usize = 200;

const INITIAL_HOSTS: &[&str] = &[
    "edastu.udigkkrc.com",
    "brkhzs.udigkkrc.com",
    "mptec.dhkrxuzcy.com",
    "ftmrmy.jdfey0cd.com",
    "fuxok.nguvmqhpk.com",
    "eajmnp.hcgv1dt8.com",
    "hinumz.a878kkoyc.com",
    "krdwvd.swcaw7qx.com",
    "osuhk.m3x8o50te.com",
    "oogoy.f30c96w8.com",
];

const LIVE_K: [u32; 64] = [
    3614090360, 3905402710, 606105819, 3250441966, 4118548399, 1200080426, 2821735955, 4249261313,
    1770035416, 2336552879, 4294925233, 2304563134, 1804603682, 4254626195, 2792965006, 1236535329,
    4129170786, 3225465664, 643717713, 3921069994, 3593408605, 38016083, 3634488961, 3889429448,
    568446438, 3275163606, 4107603335, 1163531501, 2850285829, 4243563512, 1735328473, 2368359562,
    4294588738, 2272392833, 1839030562, 4259657740, 2763975236, 1272893353, 4139469664, 3200236656,
    681279174, 3936430074, 3564056709, 76029189, 3654602809, 3871185381, 530742520, 3299628645,
    4096336452, 1126891415, 2878612391, 4237533241, 1700485571, 2399980690, 4293706877, 2240044497,
    1873313359, 4264355552, 2734768916, 1309151649, 4149444226, 3174756917, 765973179, 3951481745,
];
const LIVE_S: [u32; 64] = [
    7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
    5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
    4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
    6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
];
const LIVE_ROUND1: [usize; 16] = [10, 11, 12, 13, 14, 15, 6, 7, 8, 9, 0, 1, 2, 3, 4, 5];
const LIVE_SALT: [u8; 21] = [
    115, 97, 108, 116, 51, 51, 51, 51, 61, 52, 152, 13, 10, 21, 50, 201, 195, 130, 23, 8, 192,
];

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SeedEntry {
    pub user_id: String,
    pub user_token: String,
    #[serde(default)]
    pub sn: String,
    #[serde(default)]
    pub exp: u64,
    #[serde(default)]
    pub customer: String,
}

impl SeedEntry {
    pub fn identity(&self) -> String {
        let tail: String = self
            .user_token
            .trim()
            .chars()
            .rev()
            .take(6)
            .collect::<String>()
            .chars()
            .rev()
            .collect();
        format!("{}|{tail}", self.sn.trim())
    }
}

#[derive(Debug, Clone)]
struct CachedValue<T> {
    at: Instant,
    value: T,
}

#[derive(Debug)]
struct SessionState {
    sn: String,
    user_id: String,
    user_token: String,
    sn_token: String,
    session_ready: bool,
    uses_seed: bool,
    is_shared: bool,
    active_seed: Option<SeedEntry>,
    session_at_ms: u64,
    last_error: String,
}

impl Default for SessionState {
    fn default() -> Self {
        Self {
            sn: String::new(),
            user_id: String::new(),
            user_token: String::new(),
            sn_token: String::new(),
            session_ready: false,
            uses_seed: false,
            is_shared: false,
            active_seed: None,
            session_at_ms: 0,
            last_error: String::new(),
        }
    }
}

#[derive(Debug, Clone)]
struct PortalErr {
    code: String,
    message: String,
}

impl std::fmt::Display for PortalErr {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{}", self.message)
    }
}

impl PortalErr {
    fn new(code: &str, msg: impl Into<String>) -> Self {
        Self {
            code: code.to_string(),
            message: msg.into(),
        }
    }
}

pub fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

pub fn encrypt_body(json_utf8: &str) -> Result<String, String> {
    let key = hex::decode(KEY_HEX).map_err(|e| format!("key hex: {e}"))?;
    let cipher = TdesEde3EcbEnc::new_from_slice(&key).map_err(|e| format!("3des init: {e}"))?;
    let encrypted = cipher.encrypt_padded_vec_mut::<Pkcs7>(json_utf8.as_bytes());
    let b64 = B64.encode(encrypted);
    Ok(hex::encode(b64.as_bytes()))
}

pub fn decrypt_blob(hex_blob: &str) -> Result<String, String> {
    let key = hex::decode(KEY_HEX).map_err(|e| format!("key hex: {e}"))?;
    let b64_ascii = hex::decode(hex_blob.trim()).map_err(|e| format!("blob hex: {e}"))?;
    let b64_str = String::from_utf8(b64_ascii).map_err(|e| format!("blob utf8: {e}"))?;
    let encrypted = B64
        .decode(b64_str.trim())
        .map_err(|e| format!("blob b64: {e}"))?;
    let cipher = TdesEde3EcbDec::new_from_slice(&key).map_err(|e| format!("3des init: {e}"))?;
    let plain = cipher
        .decrypt_padded_vec_mut::<Pkcs7>(&encrypted)
        .map_err(|e| format!("3des decrypt: {e:?}"))?;
    String::from_utf8(plain).map_err(|e| format!("plain utf8: {e}"))
}

pub fn md5_hex(input: &str) -> String {
    let mut hasher = Md5::new();
    hasher.update(input.as_bytes());
    hex::encode(hasher.finalize())
}

pub fn sign_o3(token: &str, timestamp_ms: u64) -> String {
    let prefix = format!("token={token}&sign2_method=sign_o3&instance=0&start_moment={timestamp_ms}");
    let mut payload = Vec::with_capacity(prefix.len() + LIVE_SALT.len());
    payload.extend_from_slice(prefix.as_bytes());
    payload.extend_from_slice(&LIVE_SALT);
    live_digest_hex(&payload)
}

fn live_digest_hex(input: &[u8]) -> String {
    let mut state: [u32; 4] = [1732584193, 4023233417, 2562383102, 271733878];
    let t = input.len();
    let n = (56usize.wrapping_sub((t + 1) % 64) + 64) % 64;
    let mut padded = Vec::with_capacity(t + 1 + n + 8);
    padded.extend_from_slice(input);
    padded.push(0x80);
    padded.resize(t + 1 + n, 0u8);
    padded.extend_from_slice(&((t as u64).wrapping_mul(8)).to_le_bytes());

    for block in padded.chunks_exact(64) {
        let mut m = [0u32; 16];
        for s in 0..16 {
            let a = 4 * s;
            m[s] = u32::from_le_bytes([block[a], block[a + 1], block[a + 2], block[a + 3]]);
        }
        let mut o = state[0];
        let mut i = state[1];
        let mut l = state[2];
        let mut u = state[3];
        for d in 0..64 {
            let f = if d < 16 {
                (i & l) | ((!i) & u)
            } else if d < 32 {
                (u & i) | ((!u) & l)
            } else if d < 48 {
                i ^ l ^ u
            } else {
                l ^ (i | (!u))
            };
            let g = if d < 16 {
                LIVE_ROUND1[d]
            } else if d < 32 {
                (5 * d + 1) % 16
            } else if d < 48 {
                (3 * d + 5) % 16
            } else {
                (7 * d) % 16
            };
            let c = f
                .wrapping_add(o)
                .wrapping_add(LIVE_K[d])
                .wrapping_add(m[g]);
            o = u;
            u = l;
            l = i;
            i = i.wrapping_add(c.rotate_left(LIVE_S[d]));
        }
        state[0] = state[0].wrapping_add(o);
        state[1] = state[1].wrapping_add(i);
        state[2] = state[2].wrapping_add(l);
        state[3] = state[3].wrapping_add(u);
    }

    let mut hex_out = String::with_capacity(32);
    for word in state {
        for b in word.to_le_bytes() {
            hex_out.push_str(&format!("{b:02x}"));
        }
    }
    hex_out
}

pub struct MagisPortalClient {
    storage: Arc<AppStorage>,
    dns: Arc<DnsXResolver>,
    client: Client,
    search_client: Client,
    hosts: RwLock<Vec<String>>,
    preferred_host: RwLock<String>,
    session_mutex: Mutex<()>,
    seed_mutex: Mutex<()>,
    slb_mutex: Mutex<()>,
    session: RwLock<SessionState>,
    seed_pool: RwLock<Vec<SeedEntry>>,
    seeds_at_ms: RwLock<u64>,
    dead_seeds: RwLock<HashMap<String, u64>>,
    slb_cache: RwLock<Option<CachedValue<Value>>>,
    tree_cache: RwLock<HashMap<String, CachedValue<Vec<MediaItem>>>>,
    search_cache: RwLock<HashMap<String, CachedValue<Vec<MediaItem>>>>,
    play_cache: RwLock<HashMap<String, CachedValue<Value>>>,
    live_resolve_cache: RwLock<HashMap<String, CachedValue<ResolvedStream>>>,
    live_categories_cache: RwLock<Option<Vec<LiveCategoryInfo>>>,
    last_auto_reset_ms: AtomicU64,
}

impl MagisPortalClient {
    pub fn new(storage: Arc<AppStorage>, dns: Arc<DnsXResolver>) -> Arc<Self> {
        let client = dns.build_http_client(4500, 12000);
        let search_client = dns.build_http_client(3200, 5500);
        let me = Arc::new(Self {
            storage,
            dns,
            client,
            search_client,
            hosts: RwLock::new(INITIAL_HOSTS.iter().map(|s| s.to_string()).collect()),
            preferred_host: RwLock::new(String::new()),
            session_mutex: Mutex::new(()),
            seed_mutex: Mutex::new(()),
            slb_mutex: Mutex::new(()),
            session: RwLock::new(SessionState::default()),
            seed_pool: RwLock::new(Vec::new()),
            seeds_at_ms: RwLock::new(0),
            dead_seeds: RwLock::new(HashMap::new()),
            slb_cache: RwLock::new(None),
            tree_cache: RwLock::new(HashMap::new()),
            search_cache: RwLock::new(HashMap::new()),
            play_cache: RwLock::new(HashMap::new()),
            live_resolve_cache: RwLock::new(HashMap::new()),
            live_categories_cache: RwLock::new(None),
            last_auto_reset_ms: AtomicU64::new(0),
        });
        me.load_local_state();
        me
    }

    pub fn status(&self) -> PortalStatus {
        let st = self.session.read().unwrap();
        let usable = self.usable_seeds(false).len();
        let total = self.seed_pool.read().unwrap().len();
        let pref = self.preferred_host.read().unwrap().clone();
        let fallback_host = self
            .hosts
            .read()
            .unwrap()
            .first()
            .cloned()
            .unwrap_or_default();
        PortalStatus {
            ready: st.session_ready && !st.user_id.is_empty() && !st.user_token.is_empty(),
            user_id: st.user_id.clone(),
            uses_seed: st.uses_seed,
            is_shared: st.is_shared,
            usable_seeds: usable,
            total_seeds: total,
            preferred_host: if pref.is_empty() { fallback_host } else { pref },
            last_error: st.last_error.clone(),
        }
    }

    fn load_local_state(&self) {
        if let Some(raw) = self.storage.read_data_text("xuper_session.json") {
            if let Ok(obj) = serde_json::from_str::<Value>(&raw) {
                let uid = obj.get("userId").and_then(|v| v.as_str()).unwrap_or("").trim();
                let tok = obj.get("userToken").and_then(|v| v.as_str()).unwrap_or("").trim();
                let at = obj.get("at").and_then(|v| v.as_u64()).unwrap_or(0);
                if !uid.is_empty()
                    && !tok.is_empty()
                    && now_ms().saturating_sub(at) < SESSION_FILE_MS
                    && !SESSION_DEAD_CODES.contains(&uid)
                {
                    let mut st = self.session.write().unwrap();
                    st.sn = obj.get("sn").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
                    st.user_id = uid.to_string();
                    st.user_token = tok.to_string();
                    st.sn_token = obj.get("snToken").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
                    st.is_shared = obj.get("isShared").and_then(|v| v.as_bool()).unwrap_or(false);
                    st.uses_seed = false;
                    st.active_seed = None;
                    st.session_at_ms = at;
                    st.session_ready = true;
                }
            }
        }

        if let Some(raw) = self.storage.read_data_text("xuper_dead_seeds.json") {
            if let Ok(map) = serde_json::from_str::<HashMap<String, u64>>(&raw) {
                *self.dead_seeds.write().unwrap() = map;
            }
        }

        let mut loaded = false;
        if let Some(raw) = self.storage.read_data_text("xuper_seeds.json") {
            if let Ok(v) = serde_json::from_str::<Value>(&raw) {
                if let Some(arr) = v.get("seeds").and_then(|s| s.as_array()) {
                    let list = parse_seeds_array(arr);
                    if !list.is_empty() {
                        *self.seed_pool.write().unwrap() = list;
                        *self.seeds_at_ms.write().unwrap() =
                            v.get("at").and_then(|a| a.as_u64()).unwrap_or(0);
                        loaded = true;
                    }
                }
            }
        }
        if !loaded {
            if let Some(raw) = self.storage.read_resource_text("seeds_fallback.json") {
                if let Ok(v) = serde_json::from_str::<Value>(&raw) {
                    if let Some(arr) = v.get("seeds").and_then(|s| s.as_array()) {
                        let list = parse_seeds_array(arr);
                        *self.seed_pool.write().unwrap() = list;
                        *self.seeds_at_ms.write().unwrap() = 0;
                    }
                }
            }
        }
    }

    fn save_stored_session(&self) {
        let st = self.session.read().unwrap();
        if st.user_id.is_empty() || st.user_token.is_empty() || st.uses_seed {
            return;
        }
        let obj = json!({
            "sn": st.sn,
            "userId": st.user_id,
            "userToken": st.user_token,
            "snToken": st.sn_token,
            "isShared": st.is_shared,
            "at": st.session_at_ms
        });
        if let Ok(text) = serde_json::to_string(&obj) {
            self.storage.write_data_text("xuper_session.json", &text);
        }
    }

    fn clear_stored_session(&self) {
        self.storage.delete_data_file("xuper_session.json");
    }

    fn mark_seed_dead(&self, seed: Option<&SeedEntry>) {
        let Some(s) = seed else { return };
        let id = s.identity();
        if id == "|" {
            return;
        }
        let mut dead = self.dead_seeds.write().unwrap();
        dead.insert(id, now_ms());
        let mut items: Vec<(String, u64)> = dead.iter().map(|(k, v)| (k.clone(), *v)).collect();
        items.sort_by(|a, b| b.1.cmp(&a.1));
        items.truncate(SEED_MAX);
        let obj: HashMap<String, u64> = items.into_iter().collect();
        if let Ok(text) = serde_json::to_string(&obj) {
            self.storage.write_data_text("xuper_dead_seeds.json", &text);
        }
    }

    fn is_seed_dead(&self, seed: &SeedEntry) -> bool {
        let dead = self.dead_seeds.read().unwrap();
        let Some(&ts) = dead.get(&seed.identity()) else {
            return false;
        };
        now_ms().saturating_sub(ts) < DEAD_SEED_MS
    }

    fn usable_seeds(&self, include_expired: bool) -> Vec<SeedEntry> {
        let now = now_ms();
        let pool = self.seed_pool.read().unwrap();
        let mut valid = Vec::new();
        let mut unrevoked = Vec::new();
        for s in pool.iter() {
            if !self.is_seed_dead(s) {
                unrevoked.push(s.clone());
                if s.exp == 0 || (s.exp * 1000).saturating_sub(now) >= SEED_MIN_LIFE_MS {
                    valid.push(s.clone());
                }
            }
        }
        if !valid.is_empty() {
            valid
        } else if include_expired {
            unrevoked
        } else {
            Vec::new()
        }
    }

    fn pick_seed(&self, exclude_ids: &HashSet<String>) -> Option<SeedEntry> {
        let mut candidates = self.usable_seeds(false);
        if candidates.is_empty() {
            candidates = self.usable_seeds(true);
        }
        if candidates.is_empty() && !self.seed_pool.read().unwrap().is_empty() {
            self.dead_seeds.write().unwrap().clear();
            self.storage.delete_data_file("xuper_dead_seeds.json");
            candidates = self.usable_seeds(true);
        }
        let mut rng = rand::thread_rng();
        candidates.shuffle(&mut rng);
        candidates
            .into_iter()
            .find(|s| !exclude_ids.contains(&s.identity()))
    }

    fn adopt_seed(&self, seed: SeedEntry) {
        let mut st = self.session.write().unwrap();
        st.user_id = seed.user_id.clone();
        st.user_token = seed.user_token.clone();
        st.sn = seed.sn.to_lowercase();
        st.sn_token.clear();
        st.session_ready = true;
        st.active_seed = Some(seed);
        st.uses_seed = true;
        st.is_shared = false;
        st.session_at_ms = now_ms();
        if st.last_error.is_empty() {
            st.last_error = "activación por semilla".to_string();
        }
    }

    async fn refresh_seeds(&self) -> bool {
        let _guard = self.seed_mutex.lock().await;
        let now = now_ms();
        let has_fresh = !self.seed_pool.read().unwrap().is_empty()
            && *self.seeds_at_ms.read().unwrap() > 0
            && now.saturating_sub(*self.seeds_at_ms.read().unwrap()) < 10_000;
        if has_fresh {
            return false;
        }
        if let Ok(kino) = self.fetch_kino_seed().await {
            if !kino.is_empty() {
                self.store_seeds(kino);
                return true;
            }
        }
        if let Ok(gh) = self.fetch_github_seeds().await {
            if !gh.is_empty() {
                self.store_seeds(gh);
                return true;
            }
        }
        false
    }

    async fn fetch_kino_seed(&self) -> Result<Vec<SeedEntry>, String> {
        let resp = self
            .client
            .get(KINO_SEED_URL)
            .header("Authorization", format!("Bearer {KINO_BEARER_DEFAULT}"))
            .header("Content-Type", "application/json")
            .header("X-Plugin-Version", "3.1.1")
            .header("User-Agent", "okhttp/4.12.0")
            .send()
            .await
            .map_err(|e| e.to_string())?;
        if !resp.status().is_success() {
            return Err(format!("kino HTTP {}", resp.status()));
        }
        let v: Value = resp.json().await.map_err(|e| e.to_string())?;
        let s = v.get("seed").ok_or_else(|| "seed inválido".to_string())?;
        let uid = s.get("userId").and_then(|x| x.as_str()).unwrap_or("").trim();
        let tok = s.get("userToken").and_then(|x| x.as_str()).unwrap_or("").trim();
        if uid.is_empty() || tok.is_empty() {
            return Err("seed vacío".to_string());
        }
        let exp_raw = v.get("expires_at").and_then(|x| x.as_u64()).unwrap_or(0);
        let exp_sec = if exp_raw > 0 {
            exp_raw / 1000
        } else {
            (now_ms() / 1000) + 28800
        };
        Ok(vec![SeedEntry {
            user_id: uid.to_string(),
            user_token: tok.to_string(),
            sn: s.get("sn").and_then(|x| x.as_str()).unwrap_or("").trim().to_lowercase(),
            exp: exp_sec,
            customer: s.get("customer").and_then(|x| x.as_str()).unwrap_or("").trim().to_string(),
        }])
    }

    async fn fetch_github_seeds(&self) -> Result<Vec<SeedEntry>, String> {
        let url = format!("{SEED_URL}?_t={}", now_ms());
        let resp = self
            .client
            .get(&url)
            .header("User-Agent", "MiTVPlus-Desktop/1.0")
            .send()
            .await
            .map_err(|e| e.to_string())?;
        if !resp.status().is_success() {
            return Err(format!("github seeds HTTP {}", resp.status()));
        }
        let body = resp.text().await.map_err(|e| e.to_string())?;
        let v: Value = serde_json::from_str(body.trim()).map_err(|e| e.to_string())?;
        let arr = if let Some(a) = v.as_array() {
            a.clone()
        } else if let Some(a) = v.get("seeds").and_then(|s| s.as_array()) {
            a.clone()
        } else {
            Vec::new()
        };
        Ok(parse_seeds_array(&arr))
    }

    fn store_seeds(&self, new_seeds: Vec<SeedEntry>) {
        let now = now_ms();
        let mut pool = self.seed_pool.write().unwrap();
        let mut combined = new_seeds;
        combined.extend(pool.drain(..));
        let mut seen = HashSet::new();
        let mut fresh = Vec::new();
        let mut expired = Vec::new();
        for s in combined {
            let tail: String = s.user_token.chars().rev().take(6).collect();
            let key = format!("{}|{tail}", s.user_id);
            if !seen.insert(key) {
                continue;
            }
            if s.exp > 0 && (s.exp * 1000).saturating_sub(now) < SEED_MIN_LIFE_MS {
                expired.push(s);
            } else {
                fresh.push(s);
            }
        }
        if fresh.len() < SEED_MAX {
            fresh.extend(expired);
        }
        let mut rng = rand::thread_rng();
        fresh.shuffle(&mut rng);
        fresh.truncate(SEED_MAX);
        *pool = fresh.clone();
        drop(pool);

        *self.seeds_at_ms.write().unwrap() = now;
        let obj = json!({ "at": now, "seeds": fresh });
        if let Ok(text) = serde_json::to_string(&obj) {
            self.storage.write_data_text("xuper_seeds.json", &text);
        }
    }

    async fn rescue_seed(&self, tried: &mut HashSet<String>) -> Option<SeedEntry> {
        let at_ms = *self.seeds_at_ms.read().unwrap();
        let pool_fresh = !self.seed_pool.read().unwrap().is_empty()
            && at_ms > 0
            && now_ms().saturating_sub(at_ms) < SEED_POOL_FRESH_MS
            && self.usable_seeds(false).len() >= SEED_LOW_POOL;
        if !pool_fresh {
            self.refresh_seeds().await;
        }
        let picked = self.pick_seed(tried)?;
        tried.insert(picked.identity());
        self.adopt_seed(picked.clone());
        Some(picked)
    }

    fn device_dict(&self) -> Map<String, Value> {
        let sn = self.session.read().unwrap().sn.clone();
        let mut m = Map::new();
        m.insert("loginType".into(), json!("2"));
        m.insert("appLanguage".into(), json!("en"));
        m.insert("hardwareInfo".into(), json!("ranchu"));
        m.insert("model".into(), json!("sdk_gphone64_arm64"));
        m.insert("product".into(), json!("sdk_gphone64_arm64"));
        m.insert("cpu".into(), json!("arm64-v8a"));
        m.insert("B29".into(), json!(""));
        m.insert("reserve1".into(), json!(FIXED_RESERVE1));
        m.insert("deviceToken".into(), json!(""));
        m.insert("drmId".into(), json!(FIXED_DRM_ID));
        m.insert("sdkVer".into(), json!(33));
        m.insert("apkVersion".into(), json!(APK_VERSION));
        m.insert("sysVersion".into(), json!(SPKG_VER));
        m.insert("appId".into(), json!(APP_ID));
        m.insert("sn".into(), json!(sn));
        m
    }

    fn host_order(&self) -> Vec<String> {
        let pref = self.preferred_host.read().unwrap().clone();
        let hosts = self.hosts.read().unwrap();
        let mut out = Vec::with_capacity(hosts.len());
        if !pref.is_empty() {
            out.push(pref.clone());
        }
        for h in hosts.iter() {
            if *h != pref {
                out.push(h.clone());
            }
        }
        out
    }

    fn rotate_host_to_back(&self, host: &str) {
        {
            let mut pref = self.preferred_host.write().unwrap();
            if *pref == host {
                pref.clear();
            }
        }
        {
            let mut hosts = self.hosts.write().unwrap();
            if let Some(pos) = hosts.iter().position(|h| h == host) {
                let h = hosts.remove(pos);
                hosts.push(h);
            }
        }
        self.dns.clear_cache(Some(host));
    }

    fn promote_host(&self, host: &str) {
        *self.preferred_host.write().unwrap() = host.to_string();
        let mut hosts = self.hosts.write().unwrap();
        if let Some(pos) = hosts.iter().position(|h| h == host) {
            let h = hosts.remove(pos);
            hosts.insert(0, h);
        }
    }

    async fn post_encrypted(
        &self,
        method: &str,
        payload: &Map<String, Value>,
        fast_search: bool,
    ) -> Result<Value, PortalErr> {
        let json_str = serde_json::to_string(payload)
            .map_err(|e| PortalErr::new("json", e.to_string()))?;
        let encrypted =
            encrypt_body(&json_str).map_err(|e| PortalErr::new("crypto", e))?;
        let ordered = self.host_order();
        let host_limit = if fast_search { 3 } else { 5 };
        let http = if fast_search {
            &self.search_client
        } else {
            &self.client
        };
        let mut last_err: Option<PortalErr> = None;

        for host in ordered.into_iter().take(host_limit) {
            for scheme in ["https", "http"] {
                let trace_id = uuid::Uuid::new_v4().to_string().to_lowercase();
                let client_meta = md5_hex(&format!("{trace_id}{CLIENT_META_SALT}"));
                let url = format!("{scheme}://{host}/api/portalCore/{method}");
                let res = http
                    .post(&url)
                    .header("Content-Type", "application/json;charset=utf-8")
                    .header("apk", APP_ID)
                    .header("apkVer", APK_VERSION)
                    .header("spkgVer", SPKG_VER)
                    .header("X-Request-Trace", &trace_id)
                    .header("X-Client-Meta", &client_meta)
                    .header("User-Agent", USER_AGENT)
                    .body(encrypted.clone())
                    .send()
                    .await;

                match res {
                    Ok(resp) => {
                        let raw = match resp.text().await {
                            Ok(t) => t,
                            Err(e) => {
                                last_err = Some(PortalErr::new("network", e.to_string()));
                                continue;
                            }
                        };
                        let root: Value = match serde_json::from_str(&raw) {
                            Ok(v) => v,
                            Err(e) => {
                                last_err = Some(PortalErr::new("json", e.to_string()));
                                continue;
                            }
                        };
                        self.promote_host(&host);
                        let rc = value_as_string(root.get("returnCode"));
                        if !rc.is_empty() && rc != "0" {
                            let msg = value_as_string(root.get("errorMessage"));
                            return Err(PortalErr::new(&rc, format!("{method} -> {rc} {msg}").trim()));
                        }
                        if let Some(data_field) = root.get("data") {
                            if let Some(s) = data_field.as_str() {
                                if !s.is_empty() {
                                    let decrypted = decrypt_blob(s)
                                        .map_err(|e| PortalErr::new("decrypt", e))?;
                                    let parsed: Value = serde_json::from_str(&decrypted)
                                        .map_err(|e| PortalErr::new("json", e.to_string()))?;
                                    return Ok(parsed);
                                }
                            } else if data_field.is_object() {
                                return Ok(data_field.clone());
                            }
                        }
                        return Ok(root);
                    }
                    Err(e) => {
                        last_err = Some(PortalErr::new("network", e.to_string()));
                    }
                }
            }
            self.rotate_host_to_back(&host);
        }

        Err(last_err.unwrap_or_else(|| PortalErr::new("network", format!("{method}: sin respuesta"))))
    }

    async fn login_shared_account(&self) -> bool {
        let pass_hash = md5_hex(&format!("{SHARED_PASSWORD_RAW}{SHARED_PASSWORD_SALT}"));
        let mut body = self.device_dict();
        body.insert("accountType".into(), json!("2"));
        body.insert("userName".into(), json!(SHARED_EMAIL));
        body.insert("password".into(), json!(pass_hash));
        body.insert("type".into(), json!("1"));
        body.insert("macAddr".into(), json!(FIXED_MAC));
        body.insert("areaCode".into(), json!(""));
        body.insert("verificationCode".into(), json!(""));
        body.insert("verificationToken".into(), json!(""));
        body.insert("matadata".into(), json!(""));
        body.insert("signdata".into(), json!(""));
        body.insert("channel".into(), json!("default"));

        let Ok(res) = self.post_encrypted("v8/login", &body, false).await else {
            return false;
        };
        let uid = value_as_string(res.get("userId"));
        let tok = value_as_string(res.get("userToken"));
        if uid.is_empty() || tok.is_empty() {
            return false;
        }
        let resp_sn = value_as_string(res.get("sn")).to_lowercase();
        {
            let mut st = self.session.write().unwrap();
            st.user_id = uid;
            st.user_token = tok;
            if !resp_sn.is_empty() {
                st.sn = resp_sn;
            }
            st.session_ready = true;
            st.active_seed = None;
            st.uses_seed = false;
            st.is_shared = true;
            st.session_at_ms = now_ms();
            st.last_error.clear();
        }
        self.save_stored_session();
        true
    }

    pub async fn ensure_session(&self) -> bool {
        let _guard = self.session_mutex.lock().await;
        self.ensure_session_locked().await
    }

    pub async fn reset_identity(&self) -> bool {
        let _guard = self.session_mutex.lock().await;
        self.clear_stored_session();
        self.dead_seeds.write().unwrap().clear();
        self.storage.delete_data_file("xuper_dead_seeds.json");
        {
            *self.session.write().unwrap() = SessionState::default();
        }
        *self.slb_cache.write().unwrap() = None;
        self.tree_cache.write().unwrap().clear();
        self.search_cache.write().unwrap().clear();
        self.play_cache.write().unwrap().clear();
        self.live_resolve_cache.write().unwrap().clear();
        self.dns.clear_cache(None);
        self.ensure_session_locked().await
    }

    pub async fn reset_identity_if_cooled_down(&self, min_interval_ms: u64) -> bool {
        let now = now_ms();
        let prev = self.last_auto_reset_ms.load(Ordering::Relaxed);
        if now.saturating_sub(prev) < min_interval_ms {
            return false;
        }
        if self
            .last_auto_reset_ms
            .compare_exchange(prev, now, Ordering::SeqCst, Ordering::Relaxed)
            .is_err()
        {
            return false;
        }
        self.reset_identity().await
    }

    async fn ensure_session_locked(&self) -> bool {
        let now = now_ms();
        {
            let mut st = self.session.write().unwrap();
            if st.session_ready
                && !st.user_id.is_empty()
                && !st.user_token.is_empty()
                && (st.session_at_ms == 0 || now.saturating_sub(st.session_at_ms) < SESSION_MAX_AGE_MS)
            {
                return true;
            }
            st.session_ready = false;
        }

        let mut last_err_msg = String::new();
        for _attempt in 0..2 {
            let mut fp = self.device_dict();
            fp.insert("board".into(), json!("goldfish_arm64"));
            fp.insert("brand".into(), json!("google"));
            fp.insert("cpuAbi".into(), json!("arm64-v8a"));
            fp.insert("device".into(), json!("emu64a"));
            fp.insert("diskInfo".into(), json!("8GB"));
            fp.insert("display".into(), json!("sdk_gphone64_arm64"));
            fp.insert(
                "fingerprint".into(),
                json!("google/sdk_gphone64_arm64/emu64a:14/UE1A.230829.036/11228894:user/release-keys"),
            );
            fp.insert("hardware".into(), json!("ranchu"));
            fp.insert("host".into(), json!("abfarm"));
            fp.insert("manufacturer".into(), json!("Google"));
            fp.insert("ramSize".into(), json!("4GB"));
            fp.insert("romSize".into(), json!("8GB"));
            fp.insert("tags".into(), json!("release-keys"));
            fp.insert("verId".into(), json!(""));
            fp.insert("androidId".into(), json!(random_hex(8)));
            fp.insert("cpuId".into(), json!(random_hex(8)));
            fp.insert("serialNumber".into(), json!(random_hex(8)));
            fp.insert("etheMac".into(), json!(random_mac()));
            fp.insert("gatewayMac".into(), json!(random_mac()));
            fp.insert("wifiMac".into(), json!(random_mac()));

            match self.post_encrypted("v3/snToken", &fp, false).await {
                Ok(sn_res) => {
                    let tok = value_as_string(sn_res.get("snToken"));
                    if tok.is_empty() {
                        last_err_msg = "el servicio no devolvió token".to_string();
                        continue;
                    }
                    let resp_sn = value_as_string(sn_res.get("sn"));
                    let computed_sn = if resp_sn.is_empty() {
                        md5_hex(&format!("{tok}{SNTOKEN_SALT}"))
                    } else {
                        resp_sn.to_lowercase()
                    };
                    {
                        let mut st = self.session.write().unwrap();
                        st.sn_token = tok.clone();
                        st.sn = computed_sn;
                    }
                    let mut act_bean = self.device_dict();
                    act_bean.insert("snToken".into(), json!(tok));
                    act_bean.insert("authVersion".into(), json!(""));
                    act_bean.insert("authCode".into(), json!(""));
                    act_bean.insert("preCode".into(), json!(""));
                    act_bean.insert("macAddr".into(), json!(FIXED_MAC));
                    act_bean.insert("reserve1".into(), json!(""));
                    act_bean.insert("openNum".into(), json!(4));
                    act_bean.insert("channel".into(), json!("default"));
                    act_bean.insert("matadata".into(), json!(""));
                    act_bean.insert("signdata".into(), json!(""));

                    match self.post_encrypted("v8/active", &act_bean, false).await {
                        Ok(act_res) => {
                            let uid = value_as_string(act_res.get("userId"));
                            let u_tok = value_as_string(act_res.get("userToken"));
                            if u_tok.is_empty() {
                                last_err_msg = "no se pudo activar el dispositivo".to_string();
                                continue;
                            }
                            {
                                let mut st = self.session.write().unwrap();
                                st.user_id = uid;
                                st.user_token = u_tok;
                                st.session_ready = true;
                                st.active_seed = None;
                                st.uses_seed = false;
                                st.is_shared = false;
                                st.session_at_ms = now_ms();
                                st.last_error.clear();
                            }
                            self.save_stored_session();
                            return true;
                        }
                        Err(pe) => {
                            last_err_msg = pe.message.clone();
                            self.session.write().unwrap().last_error = pe.message;
                            if pe.code == GEO_BLOCKED || SESSION_DEAD_CODES.contains(&pe.code.as_str()) {
                                break;
                            }
                        }
                    }
                }
                Err(pe) => {
                    last_err_msg = pe.message.clone();
                    self.session.write().unwrap().last_error = pe.message;
                    if pe.code == GEO_BLOCKED || SESSION_DEAD_CODES.contains(&pe.code.as_str()) {
                        break;
                    }
                }
            }
        }

        if self.login_shared_account().await {
            return true;
        }

        let mut tried = HashSet::new();
        if self.rescue_seed(&mut tried).await.is_some() {
            return true;
        }

        self.session.write().unwrap().last_error = if last_err_msg.is_empty() {
            "No se pudo iniciar sesión".to_string()
        } else {
            last_err_msg
        };
        false
    }

    async fn call_with_session(
        &self,
        method: &str,
        params: &Map<String, Value>,
        fast_search: bool,
    ) -> Result<Value, PortalErr> {
        let ready = if fast_search {
            self.session.read().unwrap().session_ready
                || matches!(
                    tokio::time::timeout(Duration::from_millis(3500), self.ensure_session()).await,
                    Ok(true)
                )
        } else {
            self.ensure_session().await
        };
        if !ready {
            let err = self.session.read().unwrap().last_error.clone();
            return Err(PortalErr::new(
                "session",
                if err.is_empty() {
                    "Servidor temporalmente no disponible".to_string()
                } else {
                    err
                },
            ));
        }

        let mut tried_seeds = HashSet::new();
        let mut shared_retried = false;
        let mut clean_retried = false;
        let max_rounds = if fast_search { 1 } else { 4 };

        for _round in 0..=max_rounds {
            let mut body = self.device_dict();
            {
                let st = self.session.read().unwrap();
                body.insert("portalCode".into(), json!(PORTAL_CODE));
                body.insert("userId".into(), json!(st.user_id));
                body.insert("userToken".into(), json!(st.user_token));
            }
            for (k, v) in params {
                body.insert(k.clone(), v.clone());
            }

            match self.post_encrypted(method, &body, fast_search).await {
                Ok(val) => return Ok(val),
                Err(pe) => {
                    static SESSION_MSG_RE: OnceLock<Regex> = OnceLock::new();
                    let msg_re = SESSION_MSG_RE
                        .get_or_init(|| Regex::new(r"(?i)login|token|sesi[oó]n").unwrap());
                    let is_session_err = pe.code == GEO_BLOCKED
                        || SESSION_DEAD_CODES.contains(&pe.code.as_str())
                        || msg_re.is_match(&pe.message);
                    if !is_session_err {
                        return Err(pe);
                    }

                    let active_seed_opt = {
                        let st = self.session.read().unwrap();
                        if st.uses_seed {
                            st.active_seed.clone()
                        } else {
                            None
                        }
                    };
                    if let Some(seed) = active_seed_opt {
                        self.mark_seed_dead(Some(&seed));
                        tried_seeds.insert(seed.identity());
                    }
                    self.session.write().unwrap().session_ready = false;
                    self.clear_stored_session();

                    if !clean_retried && pe.code != GEO_BLOCKED && pe.code != "portal200001" {
                        clean_retried = true;
                        if self.ensure_session().await {
                            continue;
                        }
                    }
                    if tried_seeds.len() < 3 && self.rescue_seed(&mut tried_seeds).await.is_some() {
                        continue;
                    }
                    if !shared_retried {
                        shared_retried = true;
                        if self.login_shared_account().await {
                            continue;
                        }
                    }
                    return Err(pe);
                }
            }
        }
        Err(PortalErr::new("session", "No se pudo renovar la sesión"))
    }

    fn reset_session_after_failure(&self) {
        {
            let mut st = self.session.write().unwrap();
            st.session_ready = false;
            st.user_id.clear();
            st.user_token.clear();
            st.sn_token.clear();
            st.active_seed = None;
            st.uses_seed = false;
            st.session_at_ms = 0;
        }
        self.live_resolve_cache.write().unwrap().clear();
        self.clear_stored_session();
    }

    pub async fn fetch_home(&self, root_key: &str, page_num: i32) -> Result<Vec<MediaItem>, String> {
        let (key, col_code) = match root_key {
            "featured" => ("featured", "masnew_featured"),
            "series" => ("series", "masnew_series"),
            "novelas" => ("novelas", "masnew_series"),
            "anime" => ("anime", "masnew_anime"),
            "kids" => ("kids", "masnew_kids"),
            "free" => ("free", "masnew_free"),
            _ => ("movies", "masnew_movies"),
        };
        let cache_key = format!("{key}:{page_num}");
        if let Some(hit) = self.tree_cache.read().unwrap().get(&cache_key) {
            if hit.at.elapsed() < Duration::from_secs(600) {
                return Ok(hit.value.clone());
            }
        }
        let mut params = Map::new();
        params.insert("columnCode".into(), json!(col_code));
        params.insert("pageNum".into(), json!(page_num.max(1)));
        params.insert("pageSize".into(), json!(60));
        params.insert("version".into(), json!(""));

        let res = self
            .call_with_session("getNextColumns", &params, false)
            .await
            .map_err(|e| e.message)?;
        let items = normalize_catalog_items(items_from_tree(&res, key));
        self.tree_cache.write().unwrap().insert(
            cache_key,
            CachedValue {
                at: Instant::now(),
                value: items.clone(),
            },
        );
        Ok(items)
    }

    pub async fn fetch_home_all_pages(&self, root_key: &str, max_pages: usize) -> Result<Vec<MediaItem>, String> {
        let mut combined = Vec::new();
        let mut seen = HashSet::new();
        let limit = max_pages.max(1);
        for page in 1..=limit {
            match self.fetch_home(root_key, page as i32).await {
                Ok(batch) => {
                    if batch.is_empty() {
                        break;
                    }
                    let mut added_any = false;
                    for item in batch {
                        if seen.insert(item.id.clone()) {
                            combined.push(item);
                            added_any = true;
                        }
                    }
                    if !added_any {
                        break;
                    }
                }
                Err(err) => {
                    if page == 1 && combined.is_empty() {
                        return Err(err);
                    }
                    break;
                }
            }
        }
        Ok(normalize_catalog_items(combined))
    }

    pub async fn search(&self, query: &str, page_num: i32) -> Result<Vec<MediaItem>, String> {
        let q = query.trim();
        if q.is_empty() {
            return Ok(Vec::new());
        }
        let cache_key = format!("{}:p{page_num}", q.to_lowercase());
        if let Some(hit) = self.search_cache.read().unwrap().get(&cache_key) {
            if hit.at.elapsed() < Duration::from_secs(180) {
                return Ok(hit.value.clone());
            }
        }
        let has_session = self.session.read().unwrap().session_ready
            || matches!(
                tokio::time::timeout(Duration::from_millis(3500), self.ensure_session()).await,
                Ok(true)
            );
        if !has_session {
            return Ok(Vec::new());
        }

        let mut collected: HashMap<String, MediaItem> = HashMap::new();
        let mut order: Vec<String> = Vec::new();
        for type_val in ["1", "0"] {
            let mut params = Map::new();
            params.insert("value".into(), json!(q));
            params.insert("type".into(), json!(type_val));
            params.insert("columnId".into(), json!(""));
            params.insert("filter".into(), json!(""));
            params.insert("pageNum".into(), json!(page_num.max(1)));
            params.insert("pageSize".into(), json!(50));
            if let Ok(res) = self.call_with_session("v3/searchByName", &params, true).await {
                let root_hint = if type_val == "0" { "series" } else { "movies" };
                let mut push_asset = |asset: &Value, hint: &str| {
                    if let Some(item) = item_from_asset(asset, hint, "Resultados") {
                        if !collected.contains_key(&item.id) {
                            order.push(item.id.clone());
                            collected.insert(item.id.clone(), item);
                        }
                    }
                };
                if let Some(search_list) = res.get("searchItemList").and_then(|v| v.as_array()) {
                    for g in search_list {
                        let g_hint = first_non_empty(g, &["programType", "type", "name", "title"]);
                        let g_lower = g_hint.to_lowercase();
                        let hint = if g_lower.contains("teleplay")
                            || g_lower.contains("serie")
                            || g_lower.contains("tv")
                        {
                            "series"
                        } else if g_lower.contains("movie") || g_lower.contains("pelicula") {
                            "movies"
                        } else {
                            root_hint
                        };
                        let nested = ["itemList", "assetList", "programList", "list"]
                            .iter()
                            .find_map(|k| g.get(*k).and_then(|v| v.as_array()));
                        if let Some(arr) = nested {
                            for a in arr {
                                push_asset(a, hint);
                            }
                        } else if g.get("contentId").is_some() {
                            push_asset(g, hint);
                        }
                    }
                }
                for alt_key in ["itemList", "assetList", "programList", "list", "contents", "items"] {
                    if let Some(arr) = res.get(alt_key).and_then(|v| v.as_array()) {
                        for a in arr {
                            push_asset(a, root_hint);
                        }
                    }
                }
            }
            tokio::time::sleep(Duration::from_millis(45)).await;
        }

        let items = normalize_catalog_items(
            order
                .into_iter()
                .filter_map(|id| collected.remove(&id))
                .collect(),
        );
        self.search_cache.write().unwrap().insert(
            cache_key,
            CachedValue {
                at: Instant::now(),
                value: items.clone(),
            },
        );
        Ok(items)
    }

    async fn call_get_item_data(&self, content_id: &str, item_type: &str) -> Result<Value, PortalErr> {
        let mut params = Map::new();
        params.insert("contentId".into(), json!(content_id));
        params.insert("type".into(), json!(item_type));
        params.insert("sortType".into(), json!("0"));
        params.insert("language".into(), json!("en"));
        params.insert("macAddr".into(), json!(FIXED_MAC));
        self.call_with_session("v4/getItemData", &params, false).await
    }

    pub async fn fetch_detail(&self, content_id: &str, is_series_hint: bool) -> Result<MediaItem, String> {
        let primary = if is_series_hint { "0" } else { "1" };
        let res = match self.call_get_item_data(content_id, primary).await {
            Ok(v) => v,
            Err(_) => self
                .call_get_item_data(content_id, if primary == "0" { "1" } else { "0" })
                .await
                .map_err(|e| e.message)?,
        };
        let asset = res
            .get("assetData")
            .ok_or_else(|| "Sin datos del título".to_string())?;
        let mut base = item_from_asset(
            asset,
            if is_series_hint { "series" } else { "featured" },
            "",
        )
        .ok_or_else(|| "Título inválido".to_string())?;

        let current_eps = parse_simple_programs(
            asset.get("simpleProgramList").and_then(|v| v.as_array()),
            1,
            content_id,
            &base.title,
        );

        let same_seasons = asset.get("sameSeasonSeriesList").and_then(|v| v.as_array());
        let has_same = same_seasons.map(|a| !a.is_empty()).unwrap_or(false);
        let raw_prog = value_as_string(asset.get("programType")).to_lowercase();
        let is_explicit_movie = matches!(raw_prog.as_str(), "movie" | "movies" | "film" | "trailer");
        let treat_as_series = base.is_series_like()
            || has_same
            || current_eps.len() > 1
            || (!is_explicit_movie && !current_eps.is_empty());

        let mut seasons = Vec::new();
        if treat_as_series {
            if let Some(arr) = same_seasons {
                if arr.len() > 1 {
                    for (idx, s_obj) in arr.iter().take(12).enumerate() {
                        let s_id = value_as_string(s_obj.get("contentId"));
                        let s_num = value_as_i32(s_obj.get("seasonNumber"), (idx + 1) as i32).max(1);
                        let s_hint = first_non_empty(s_obj, &["seasonTitle", "title"]);
                        let s_title = if s_hint.to_lowercase().contains("temporada") {
                            s_hint
                        } else {
                            format!("Temporada {s_num}")
                        };
                        if s_id == content_id || s_id.is_empty() {
                            if !current_eps.is_empty() {
                                let eps = current_eps
                                    .iter()
                                    .map(|e| {
                                        let mut c = e.clone();
                                        c.season_number = s_num;
                                        c
                                    })
                                    .collect();
                                seasons.push(build_season_info(
                                    s_num,
                                    &format!("Temporada {s_num}"),
                                    eps,
                                    Some(asset),
                                    &base.rail_name,
                                ));
                            }
                        } else if let Ok(extra_res) = self.call_get_item_data(&s_id, "0").await {
                            if let Some(extra_asset) = extra_res.get("assetData") {
                                let extra_eps = parse_simple_programs(
                                    extra_asset.get("simpleProgramList").and_then(|v| v.as_array()),
                                    s_num,
                                    &s_id,
                                    &base.title,
                                );
                                if !extra_eps.is_empty() {
                                    seasons.push(build_season_info(
                                        s_num,
                                        &s_title,
                                        extra_eps,
                                        Some(extra_asset),
                                        &base.rail_name,
                                    ));
                                }
                            }
                        }
                    }
                }
            }
            if seasons.is_empty() && !current_eps.is_empty() {
                seasons.push(build_season_info(
                    1,
                    "Temporada 1",
                    current_eps,
                    Some(asset),
                    &base.rail_name,
                ));
            }
        }

        seasons.sort_by_key(|s| s.season_number);
        base.seasons = if treat_as_series { seasons } else { Vec::new() };
        base.portal_type = if treat_as_series {
            "teleplay".to_string()
        } else {
            "movie".to_string()
        };
        Ok(ensure_consistent_media_classification(base))
    }

    async fn get_slb_info(&self, force_refresh: bool) -> Result<Value, PortalErr> {
        if !force_refresh {
            if let Some(hit) = self.slb_cache.read().unwrap().as_ref() {
                if hit.at.elapsed() < Duration::from_secs(300) {
                    return Ok(hit.value.clone());
                }
            }
        }
        let _slb_guard = self.slb_mutex.lock().await;
        if !force_refresh {
            if let Some(hit) = self.slb_cache.read().unwrap().as_ref() {
                if hit.at.elapsed() < Duration::from_secs(300) {
                    return Ok(hit.value.clone());
                }
            }
        }
        let mut bean = Map::new();
        bean.insert("hasPay".into(), json!("0"));
        bean.insert("userIdentity".into(), json!("1"));
        bean.insert("type".into(), json!("merge"));
        bean.insert("appVer".into(), json!(APK_VERSION));
        bean.insert("lang".into(), json!("es"));
        bean.insert("encMediaSupported".into(), json!(1));
        bean.insert("liveCodeList".into(), json!(["masnew_live"]));
        bean.insert("appParams".into(), json!(""));
        bean.insert("reserve1".into(), json!(FIXED_RESERVE1));
        bean.insert("pipFlag".into(), json!("0"));

        let res = match self.call_with_session("v15/getSlbInfo", &bean, false).await {
            Ok(v) => v,
            Err(_) => self.call_with_session("v14/getSlbInfo", &bean, false).await?,
        };
        *self.slb_cache.write().unwrap() = Some(CachedValue {
            at: Instant::now(),
            value: res.clone(),
        });
        Ok(res)
    }

    async fn load_vod_play_data(&self, content_id: &str, series_id: &str) -> Result<Value, PortalErr> {
        let cache_key = format!("{content_id}:{series_id}");
        if let Some(hit) = self.play_cache.read().unwrap().get(&cache_key) {
            if hit.at.elapsed() < Duration::from_secs(60) {
                return Ok(hit.value.clone());
            }
        }
        let mut last_err: Option<PortalErr> = None;
        for _ in 0..3 {
            let mut params = Map::new();
            params.insert("contentId".into(), json!(content_id));
            params.insert("seriesContentId".into(), json!(series_id));
            params.insert("startTime".into(), json!(0));
            params.insert("type".into(), json!("1"));
            params.insert("columnId".into(), json!(0));
            params.insert("authType".into(), json!(""));

            match self.call_with_session("v10/startPlayVOD", &params, false).await {
                Ok(res) => {
                    if let Some(ep) = res
                        .get("episodeList")
                        .and_then(|v| v.as_array())
                        .and_then(|a| a.first())
                    {
                        if !collect_vod_tracks(ep).is_empty() {
                            let bundle = json!({ "play": res, "episode": ep });
                            self.play_cache.write().unwrap().insert(
                                cache_key,
                                CachedValue {
                                    at: Instant::now(),
                                    value: bundle.clone(),
                                },
                            );
                            return Ok(bundle);
                        }
                    }
                    last_err = Some(PortalErr::new("empty", "no se encontraron pistas de vídeo"));
                }
                Err(e) => last_err = Some(e),
            }
        }
        Err(last_err.unwrap_or_else(|| PortalErr::new("vod", "No se pudo resolver el título")))
    }

    pub async fn resolve_vod(
        &self,
        content_id: &str,
        series_id: Option<&str>,
        preferred_height: i32,
        track_index: Option<usize>,
    ) -> Result<ResolvedStream, String> {
        match self
            .resolve_vod_once(content_id, series_id, preferred_height, track_index)
            .await
        {
            Ok(stream) => Ok(stream),
            Err(err) => {
                if is_block_or_auth_err(&err) && self.reset_identity_if_cooled_down(45_000).await {
                    self.resolve_vod_once(content_id, series_id, preferred_height, track_index)
                        .await
                } else {
                    Err(err)
                }
            }
        }
    }

    async fn resolve_vod_once(
        &self,
        content_id: &str,
        series_id: Option<&str>,
        preferred_height: i32,
        track_index: Option<usize>,
    ) -> Result<ResolvedStream, String> {
        if !self.ensure_session().await {
            return Err("No se pudo conectar con el servicio".to_string());
        }
        let sid_str = series_id.unwrap_or("");
        let (play_res, slb_res) = tokio::join!(
            self.load_vod_play_data(content_id, sid_str),
            self.get_slb_info(false)
        );
        let play_data = play_res.map_err(|e| e.message)?;
        let slb = slb_res.map_err(|e| e.message)?;
        let episode = play_data
            .get("episode")
            .ok_or_else(|| "Sin episodio".to_string())?;
        let raw_tracks = collect_vod_tracks(episode);
        if raw_tracks.is_empty() {
            return Err("No se encontraron pistas de vídeo".to_string());
        }

        let ranked = rank_vod_tracks(raw_tracks, preferred_height);
        let chosen_idx = match track_index {
            Some(i) if i < ranked.len() => i,
            _ => 0,
        };
        let chosen_track = &ranked[chosen_idx];
        let license = chosen_track
            .get("licenseList")
            .and_then(|v| v.as_array())
            .and_then(|a| a.first())
            .and_then(|o| o.get("license"))
            .and_then(|l| l.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        if license.is_empty() {
            return Err("No se obtuvo licencia de reproducción".to_string());
        }

        let cdns = extract_vod_cdns(&slb);
        if cdns.is_empty() {
            return Err("Sin servidores de reproducción disponibles".to_string());
        }

        let make_headers = |auth: &str| -> HashMap<String, String> {
            let mut h = HashMap::new();
            h.insert("Content-Auth".into(), auth.to_string());
            h.insert("Content-License".into(), license.clone());
            h.insert("User-Agent".into(), UA_CDN.into());
            h.insert("App".into(), APP_ID.into());
            h.insert("App-Version".into(), APK_VERSION.into());
            h
        };

        let primary_cdn = &cdns[0];
        let variants: Vec<StreamQualityVariant> = ranked
            .iter()
            .enumerate()
            .map(|(idx, tr)| {
                let fmt = value_as_string(tr.get("videoFormat")).to_lowercase();
                let ext = if fmt == "ts" {
                    "ts"
                } else if fmt == "m3u8" || fmt == "hls" {
                    "m3u8"
                } else {
                    "mp4"
                };
                let tr_cid = value_as_string(tr.get("contentId"));
                let url = format!("{}/vod/{}_media.{ext}", primary_cdn.bases[0], tr_cid);
                let h = track_height(tr);
                let codec = {
                    let c = value_as_string(tr.get("encodeFormat")).to_uppercase();
                    if c.is_empty() { "H264".into() } else { c }
                };
                let audio = {
                    let a = value_as_string(tr.get("audioInfo"));
                    if a.is_empty() { "Latino".into() } else { a }
                };
                let audio_codec = first_non_empty(tr, &["audioFormat", "audioCodec"]).to_uppercase();
                let q_label = value_as_string(tr.get("quality"));
                let disp_h = if h > 0 {
                    format!("{h}p")
                } else if !q_label.is_empty() {
                    q_label
                } else {
                    "HD".into()
                };
                StreamQualityVariant {
                    label: format!("{disp_h} · {codec} ({audio})"),
                    height_px: h.max(360),
                    stream_url: url,
                    headers: make_headers(&primary_cdn.auth),
                    track_index: idx as i32,
                    audio_info: audio,
                    codec,
                    container: ext.to_string(),
                    audio_codec,
                }
            })
            .collect();

        let selected = &variants[chosen_idx];
        let sel_fmt = value_as_string(chosen_track.get("videoFormat")).to_lowercase();
        let sel_ext = if sel_fmt == "ts" {
            "ts"
        } else if sel_fmt == "m3u8" || sel_fmt == "hls" {
            "m3u8"
        } else {
            "mp4"
        };
        let path_suffix = format!(
            "/vod/{}_media.{sel_ext}",
            value_as_string(chosen_track.get("contentId"))
        );

        let mut backups = Vec::new();
        for (ci, cdn) in cdns.iter().enumerate() {
            for (bi, base) in cdn.bases.iter().enumerate() {
                if !(ci == 0 && bi == 0) {
                    backups.push(BackupStreamUrl {
                        url: format!("{base}{path_suffix}"),
                        headers: make_headers(&cdn.auth),
                    });
                }
            }
        }
        // Also provide http:// mirrors of each CDN base as last-resort fallback if an edge TLS socket stalls
        for cdn in &cdns {
            for base in &cdn.bases {
                if let Some(rest) = base.strip_prefix("https://") {
                    backups.push(BackupStreamUrl {
                        url: format!("http://{rest}{path_suffix}"),
                        headers: make_headers(&cdn.auth),
                    });
                }
            }
        }

        let cdn_bases: Vec<String> = cdns.iter().flat_map(|c| c.bases.clone()).collect();
        let subtitles = parse_subtitle_list(
            episode,
            play_data.get("play"),
            Some(chosen_track),
            &cdn_bases,
        );

        Ok(ResolvedStream {
            url: selected.stream_url.clone(),
            headers: selected.headers.clone(),
            mime_type: if sel_ext == "ts" {
                "video/mp2t".into()
            } else if sel_ext == "m3u8" {
                "application/x-mpegurl".into()
            } else {
                "video/mp4".into()
            },
            proxy_url: String::new(),
            quality_variants: variants,
            selected_track_index: chosen_idx as i32,
            subtitles,
            backup_urls: backups,
            source_label: String::new(),
        })
    }

    pub async fn get_live_categories(&self) -> Result<Vec<LiveCategoryInfo>, String> {
        if let Some(cached) = self.live_categories_cache.read().unwrap().as_ref() {
            if !cached.is_empty() {
                return Ok(cached.clone());
            }
        }
        let mut params = Map::new();
        params.insert("columnCode".into(), json!("masnew_live"));
        params.insert("pageNum".into(), json!(1));
        params.insert("pageSize".into(), json!(200));
        params.insert("version".into(), json!(""));

        let res = self
            .call_with_session("getNextColumns", &params, false)
            .await
            .map_err(|e| e.message)?;
        let mut out = Vec::new();
        if let Some(list) = res.get("recommendList").and_then(|v| v.as_array()) {
            for (i, obj) in list.iter().enumerate() {
                let col_id = value_as_string(obj.get("columnId"));
                if col_id.is_empty() {
                    continue;
                }
                let mut name = first_non_empty(obj, &["name", "title", "alias"]);
                if name.is_empty() {
                    name = format!("Categoría {}", i + 1);
                }
                if name == "ChannelList" || col_id == "76182" {
                    name = "Todos".to_string();
                }
                if name.eq_ignore_ascii_case("Vivo gratis")
                    || name.eq_ignore_ascii_case("En vivo gratis")
                {
                    name = "Canales abiertos".to_string();
                }
                if col_id == "76208" || is_prohibited_adult_text(&name) {
                    continue;
                }
                out.push(LiveCategoryInfo {
                    id: col_id,
                    name,
                    code: value_as_string(obj.get("code")),
                    is_directv_espn: false,
                    is_addon: false,
                });
            }
        }
        if !out.is_empty() {
            if !out.iter().any(|c| c.is_directv_espn || c.id == "directv_espn_live") {
                let insert_idx = if out.len() >= 2 { 2 } else { out.len() };
                out.insert(
                    insert_idx,
                    LiveCategoryInfo {
                        id: "directv_espn_live".into(),
                        name: "DirecTV / ESPN".into(),
                        code: String::new(),
                        is_directv_espn: true,
                        is_addon: false,
                    },
                );
            }
            out.push(LiveCategoryInfo {
                id: "addons".into(),
                name: "Canales adicionales".into(),
                code: String::new(),
                is_directv_espn: false,
                is_addon: true,
            });
            *self.live_categories_cache.write().unwrap() = Some(out.clone());
        }
        Ok(out)
    }

    pub async fn get_live_channels(
        &self,
        column_id: &str,
        category_label: &str,
        page_num: i32,
        page_size: i32,
    ) -> Result<(Vec<LiveChannel>, bool, i32, i32), String> {
        let clamped_page = page_num.max(1);
        let clamped_size = page_size.clamp(1, 250);
        let col_val: Value = match column_id.parse::<i64>() {
            Ok(n) => json!(n),
            Err(_) => json!(column_id),
        };
        let mut params = Map::new();
        params.insert("columnId".into(), col_val);
        params.insert("dataVersion".into(), json!(""));
        params.insert("pageSize".into(), json!(clamped_size));
        params.insert("pageNum".into(), json!(clamped_page));
        params.insert("expireTimeStr".into(), json!(""));

        let max_attempts = if clamped_page > 1 { 3 } else { 2 };
        let mut res_opt: Option<Value> = None;
        let mut last_err = String::new();
        for attempt in 1..=max_attempts {
            match self.call_with_session("v6/getLiveData", &params, false).await {
                Ok(v) => {
                    res_opt = Some(v);
                    break;
                }
                Err(e) => {
                    last_err = e.message;
                    if attempt < max_attempts {
                        tokio::time::sleep(Duration::from_millis(500)).await;
                    }
                }
            }
        }
        let res = res_opt.ok_or(last_err)?;
        let arr = res.get("channelList").and_then(|v| v.as_array());
        let raw_count = arr.map(|a| a.len() as i32).unwrap_or(0);
        let total_count = value_as_i32(res.get("totalCount"), value_as_i32(res.get("total"), -1));
        let mut out = Vec::new();
        let mut seen = HashSet::new();

        if let Some(items) = arr {
            for ch in items {
                let code = value_as_string(ch.get("channelCode"));
                if code.is_empty() || !seen.insert(code.clone()) {
                    continue;
                }
                let mut name = first_non_empty(ch, &["name", "alias"]);
                if name.is_empty() {
                    name = format!("Canal {}", out.len() + 1);
                }
                let num = value_as_i32(
                    ch.get("channelNumber"),
                    ((clamped_page - 1) * clamped_size) + (out.len() as i32) + 1,
                );
                let mut logo = value_as_string(ch.get("posterUrl"));
                if logo.is_empty() {
                    logo = ch
                        .get("posterList")
                        .and_then(|v| v.as_array())
                        .and_then(|a| a.first())
                        .and_then(|o| o.get("fileUrl"))
                        .and_then(|u| u.as_str())
                        .unwrap_or("")
                        .trim()
                        .to_string();
                }
                let is_adult = column_id == "76208"
                    || value_as_i32(ch.get("isAdult"), 0) == 1
                    || is_prohibited_adult_entry(&[&name, category_label]);
                if is_adult {
                    continue;
                }
                let resolved_cat = infer_channel_category(&name, category_label);
                let is_247 = resolved_cat.contains("24/7") || name.contains("24/7");
                out.push(LiveChannel {
                    id: format!("portal_{code}"),
                    number: num,
                    name,
                    category: resolved_cat,
                    logo_url: logo,
                    stream_url: format!("portal:{code}"),
                    is_247,
                    source_id: "portal".into(),
                    channel_code: code,
                    is_portal: true,
                    is_tv_plus: false,
                });
            }
        }
        let has_more = if raw_count <= 0 {
            false
        } else if total_count > 0 {
            (clamped_page * raw_count) < total_count
        } else {
            true
        };
        Ok((out, has_more, raw_count, total_count))
    }

    pub async fn resolve_live(
        &self,
        channel_code: &str,
        force: bool,
        preferred_height: i32,
        track_index: Option<usize>,
    ) -> Result<ResolvedStream, String> {
        match self
            .resolve_live_once(channel_code, force, preferred_height, track_index)
            .await
        {
            Ok(stream) => Ok(stream),
            Err(err) => {
                if is_block_or_auth_err(&err) && self.reset_identity_if_cooled_down(45_000).await {
                    self.resolve_live_once(channel_code, true, preferred_height, track_index)
                        .await
                } else {
                    Err(err)
                }
            }
        }
    }

    async fn resolve_live_once(
        &self,
        channel_code: &str,
        force: bool,
        preferred_height: i32,
        track_index: Option<usize>,
    ) -> Result<ResolvedStream, String> {
        let clean_code = channel_code.trim().trim_start_matches("portal:").trim();
        if clean_code.is_empty() {
            return Err("Canal no disponible".into());
        }
        let cache_key = format!(
            "{clean_code}:{preferred_height}:{}",
            track_index.map(|i| i as i32).unwrap_or(-1)
        );
        if !force {
            if let Some(hit) = self.live_resolve_cache.read().unwrap().get(&cache_key) {
                if hit.at.elapsed() < Duration::from_secs(120) {
                    return Ok(hit.value.clone());
                }
            }
        }
        if !self.ensure_session().await {
            return Err("No se pudo conectar con TV".into());
        }

        let mut tried_seeds = HashSet::new();
        if let Some(active) = &self.session.read().unwrap().active_seed {
            if self.session.read().unwrap().uses_seed {
                tried_seeds.insert(active.identity());
            }
        }

        let mut b1 = Map::new();
        b1.insert("channelCode".into(), json!(clean_code));
        b1.insert("type".into(), json!("1"));

        let mut b2 = Map::new();
        b2.insert("channelCode".into(), json!(clean_code));
        b2.insert("columnId".into(), json!("76182"));
        b2.insert("type".into(), json!("1"));

        let mut b3 = Map::new();
        b3.insert("channelCode".into(), json!(clean_code));
        b3.insert("columnId".into(), json!(0));
        b3.insert("type".into(), json!("1"));

        let start_beans = [b1, b2, b3];
        let mut play_res: Option<Value> = None;
        let mut last_err: Option<PortalErr> = None;

        for attempt in 0..=4 {
            let mut succeeded = None;
            for bean in &start_beans {
                match self.call_with_session("v4/startPlayLive", bean, false).await {
                    Ok(r) => {
                        let has_list = r
                            .get("liveAddressList")
                            .and_then(|v| v.as_array())
                            .map(|a| !a.is_empty())
                            .unwrap_or(false);
                        if has_list {
                            succeeded = Some(r);
                            break;
                        }
                    }
                    Err(e) => last_err = Some(e),
                }
            }
            if let Some(s) = succeeded {
                play_res = Some(s);
                break;
            }
            if attempt < 3 {
                if let Some(next_seed) = self.pick_seed(&tried_seeds) {
                    tried_seeds.insert(next_seed.identity());
                    self.adopt_seed(next_seed);
                    continue;
                }
            }
            let is_shared = self.session.read().unwrap().is_shared;
            if !is_shared && self.login_shared_account().await {
                continue;
            }
            if attempt < 4 {
                self.reset_session_after_failure();
                self.ensure_session().await;
            }
        }

        let play_obj = play_res.ok_or_else(|| {
            last_err
                .map(|e| e.message)
                .unwrap_or_else(|| "Señal temporalmente no disponible".to_string())
        })?;
        let addr_list = play_obj
            .get("liveAddressList")
            .and_then(|v| v.as_array())
            .ok_or_else(|| "Sin direcciones de emisión".to_string())?;

        let mut valid_addrs = Vec::new();
        let mut seen = HashSet::new();
        for item in addr_list {
            let p_code = value_as_string(item.get("playCode"));
            let lic = value_as_string(item.get("license"));
            if !p_code.is_empty() && !lic.is_empty() {
                let dk = format!(
                    "{p_code}|{}|{}|{lic}",
                    value_as_string(item.get("quality")),
                    value_as_string(item.get("bitRate"))
                );
                if seen.insert(dk) {
                    valid_addrs.push(item);
                }
            }
        }
        if valid_addrs.is_empty() {
            if let Some(first) = addr_list.first() {
                valid_addrs.push(first);
            }
        }
        let first_license = valid_addrs
            .first()
            .map(|a| value_as_string(a.get("license")))
            .unwrap_or_default();
        if first_license.is_empty() {
            return Err("No se obtuvo licencia para el canal".to_string());
        }

        let slb = self.get_slb_info(true).await.map_err(|e| e.message)?;
        let live_cdns = extract_live_cdns(&slb);
        if live_cdns.is_empty() {
            return Err("Sin servidores de emisión disponibles".to_string());
        }

        static TOKEN_RE: OnceLock<Regex> = OnceLock::new();
        let token_re = TOKEN_RE.get_or_init(|| Regex::new(r"token=([0-9a-fA-F]{32})").unwrap());
        let primary = &live_cdns[0];
        let token_hex = token_re
            .captures(&primary.auth_base)
            .and_then(|c| c.get(1))
            .map(|m| m.as_str())
            .unwrap_or("");
        let start_moment = now_ms();
        let sig = sign_o3(token_hex, start_moment);
        let content_auth = format!(
            "{}&sign2_method=sign_o3&instance=0&start_moment={start_moment}&sign2={sig}",
            primary.auth_base
        );

        let make_headers = |auth: &str, license: &str| -> HashMap<String, String> {
            let mut h = HashMap::new();
            h.insert("Content-Auth".into(), auth.to_string());
            h.insert("Content-License".into(), license.to_string());
            h.insert("User-Agent".into(), UA_CDN.into());
            h.insert("App".into(), APP_ID.into());
            h.insert("App-Version".into(), LIVE_APP_VERSION.into());
            h.insert("X-Buffer".into(), "0".into());
            h
        };

        let mut raw_variants: Vec<StreamQualityVariant> = valid_addrs
            .iter()
            .enumerate()
            .map(|(idx, addr)| {
                let p_code = {
                    let s = value_as_string(addr.get("playCode"));
                    if s.is_empty() { clean_code.to_string() } else { s }
                };
                let lic = {
                    let l = value_as_string(addr.get("license"));
                    if l.is_empty() { first_license.clone() } else { l }
                };
                let inferred_h = infer_live_address_height(addr, &p_code);
                let codec = value_as_string(addr.get("encodeFormat")).to_uppercase();
                let audio = value_as_string(addr.get("audioInfo"));
                let raw_q = first_non_empty(addr, &["name", "title", "definition", "quality"]);
                let res_text = if inferred_h > 0 {
                    format!("{inferred_h}p")
                } else if !raw_q.is_empty() && !raw_q.chars().all(|c| c.is_ascii_digit()) {
                    raw_q
                } else {
                    format!("Señal {}", idx + 1)
                };
                let mut suffix = Vec::new();
                if !codec.is_empty() {
                    suffix.push(codec.clone());
                }
                if !audio.is_empty() {
                    suffix.push(audio.clone());
                }
                let label = if suffix.is_empty() {
                    res_text
                } else {
                    format!("{res_text} · {}", suffix.join(" · "))
                };
                StreamQualityVariant {
                    label,
                    height_px: inferred_h,
                    stream_url: format!("http://{}/live/{p_code}.m3u8", primary.cfl_host),
                    headers: make_headers(&content_auth, &lic),
                    track_index: idx as i32,
                    audio_info: audio,
                    codec,
                    container: "m3u8".into(),
                    audio_codec: String::new(),
                }
            })
            .collect();

        raw_variants.sort_by(|a, b| {
            let ha = if a.height_px > 0 { 1 } else { 0 };
            let hb = if b.height_px > 0 { 1 } else { 0 };
            hb.cmp(&ha).then_with(|| b.height_px.cmp(&a.height_px))
        });

        let mut deduped = Vec::new();
        let mut seen_var = HashSet::new();
        for mut v in raw_variants {
            let dk = format!("{}|{}|{}|{}", v.stream_url, v.height_px, v.codec, v.audio_info);
            if seen_var.insert(dk) {
                v.track_index = deduped.len() as i32;
                deduped.push(v);
            }
        }

        let chosen_idx = match track_index {
            Some(i) if i < deduped.len() => i,
            _ => select_best_variant_index(&deduped, preferred_height),
        };
        let chosen = &deduped[chosen_idx];
        let chosen_play_code = chosen
            .stream_url
            .rsplit("/live/")
            .next()
            .and_then(|s| s.split(".m3u8").next())
            .filter(|s| !s.is_empty())
            .unwrap_or(clean_code);
        let chosen_lic = chosen
            .headers
            .get("Content-License")
            .cloned()
            .unwrap_or(first_license);

        let backups: Vec<BackupStreamUrl> = live_cdns
            .iter()
            .skip(1)
            .map(|cdn| {
                let b_token = token_re
                    .captures(&cdn.auth_base)
                    .and_then(|c| c.get(1))
                    .map(|m| m.as_str())
                    .unwrap_or("");
                let b_sig = sign_o3(b_token, start_moment);
                let b_auth = format!(
                    "{}&sign2_method=sign_o3&instance=0&start_moment={start_moment}&sign2={b_sig}",
                    cdn.auth_base
                );
                BackupStreamUrl {
                    url: format!("http://{}/live/{chosen_play_code}.m3u8", cdn.cfl_host),
                    headers: make_headers(&b_auth, &chosen_lic),
                }
            })
            .collect();

        let resolved = ResolvedStream {
            url: chosen.stream_url.clone(),
            headers: chosen.headers.clone(),
            mime_type: "application/x-mpegurl".into(),
            proxy_url: String::new(),
            quality_variants: if deduped.len() > 1 { deduped } else { Vec::new() },
            selected_track_index: chosen_idx as i32,
            subtitles: Vec::new(),
            backup_urls: backups,
            source_label: String::new(),
        };
        self.live_resolve_cache.write().unwrap().insert(
            cache_key,
            CachedValue {
                at: Instant::now(),
                value: resolved.clone(),
            },
        );
        Ok(resolved)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Helpers
// ─────────────────────────────────────────────────────────────────────────────

struct VodCdn {
    bases: Vec<String>,
    auth: String,
}

struct LiveCdn {
    cfl_host: String,
    auth_base: String,
}

fn is_block_or_auth_err(msg: &str) -> bool {
    let lower = msg.to_lowercase();
    lower.contains("portal100024")
        || lower.contains("portal200001")
        || lower.contains("aaa100")
        || lower.contains("401")
        || lower.contains("403")
        || lower.contains("410")
        || lower.contains("451")
        || lower.contains("licencia")
        || lower.contains("sesión")
        || lower.contains("sesion")
        || lower.contains("token")
        || lower.contains("bloque")
}

fn value_as_string(v: Option<&Value>) -> String {
    match v {
        Some(Value::String(s)) => s.trim().to_string(),
        Some(Value::Number(n)) => n.to_string(),
        Some(Value::Bool(b)) => b.to_string(),
        _ => String::new(),
    }
}

fn value_as_i32(v: Option<&Value>, default: i32) -> i32 {
    match v {
        Some(Value::Number(n)) => n.as_i64().map(|x| x as i32).unwrap_or(default),
        Some(Value::String(s)) => s.trim().parse::<i32>().unwrap_or(default),
        _ => default,
    }
}

fn first_non_empty(obj: &Value, keys: &[&str]) -> String {
    for k in keys {
        let s = value_as_string(obj.get(*k));
        if !s.is_empty() {
            return s;
        }
    }
    String::new()
}

fn parse_seeds_array(arr: &[Value]) -> Vec<SeedEntry> {
    arr.iter()
        .filter_map(|o| {
            let uid = value_as_string(o.get("userId"));
            let tok = value_as_string(o.get("userToken"));
            if uid.is_empty() || tok.is_empty() {
                None
            } else {
                Some(SeedEntry {
                    user_id: uid,
                    user_token: tok,
                    sn: value_as_string(o.get("sn")).to_lowercase(),
                    exp: o.get("exp").and_then(|v| v.as_u64()).unwrap_or(0),
                    customer: value_as_string(o.get("customer")),
                })
            }
        })
        .collect()
}

fn random_hex(bytes_count: usize) -> String {
    let mut b = vec![0u8; bytes_count];
    rand::thread_rng().fill_bytes(&mut b);
    hex::encode(b)
}

fn random_mac() -> String {
    (0..6).map(|_| random_hex(1)).collect::<Vec<_>>().join(":")
}

fn with_https_scheme(addr: &str) -> String {
    let trimmed = addr.trim().trim_end_matches('/');
    let stripped = trimmed
        .strip_prefix("http://")
        .or_else(|| trimmed.strip_prefix("HTTP://"))
        .or_else(|| trimmed.strip_prefix("https://"))
        .or_else(|| trimmed.strip_prefix("HTTPS://"))
        .unwrap_or(trimmed);
    format!("https://{stripped}")
}

fn extract_vod_cdns(slb: &Value) -> Vec<VodCdn> {
    let mut out = Vec::new();
    let Some(cdn_list) = slb.get("cdn_list").and_then(|v| v.as_array()) else {
        return out;
    };
    for strict_cfl in [true, false] {
        if !out.is_empty() {
            break;
        }
        for cdn in cdn_list {
            if value_as_string(cdn.get("tag")) != "vod" {
                continue;
            }
            let Some(urls) = cdn.get("url_list").and_then(|v| v.as_array()) else {
                continue;
            };
            for u_obj in urls {
                let u_str = value_as_string(u_obj.get("url"));
                let u_tag = value_as_string(u_obj.get("tag"));
                let sign_type = value_as_string(u_obj.get("sign_type"));
                let is_cfl = sign_type == "cfl" || u_str.contains("sign_type=cfl");
                let is_free = u_tag == "free" || u_str.contains("tag=free");
                let matched = if strict_cfl {
                    is_cfl && u_tag == "free"
                } else {
                    !u_str.is_empty() && is_free
                };
                if matched {
                    let mut bases = vec![with_https_scheme(&value_as_string(cdn.get("main_addr")))];
                    let spared = value_as_string(cdn.get("spared_addr"));
                    if !spared.is_empty() {
                        let sp = with_https_scheme(&spared);
                        if !bases.contains(&sp) {
                            bases.push(sp);
                        }
                    }
                    out.push(VodCdn { bases, auth: u_str });
                    break;
                }
            }
        }
    }
    out
}

fn extract_live_cdns(slb: &Value) -> Vec<LiveCdn> {
    let mut out = Vec::new();
    let mut seen = HashSet::new();
    let Some(cdn_list) = slb.get("cdn_list").and_then(|v| v.as_array()) else {
        return out;
    };
    let mut add_host = |addr: String, auth_base: &str| {
        let trimmed = addr.trim();
        let no_scheme = trimmed
            .strip_prefix("https://")
            .or_else(|| trimmed.strip_prefix("http://"))
            .unwrap_or(trimmed);
        let host = no_scheme.split('/').next().unwrap_or("").trim().to_string();
        if !host.is_empty() && seen.insert(host.clone()) {
            out.push(LiveCdn {
                cfl_host: host,
                auth_base: auth_base.to_string(),
            });
        }
    };
    for require_cfl in [true, false] {
        for cdn in cdn_list {
            if value_as_string(cdn.get("tag")) != "live" {
                continue;
            }
            let Some(urls) = cdn.get("url_list").and_then(|v| v.as_array()) else {
                continue;
            };
            for u_obj in urls {
                let u_str = value_as_string(u_obj.get("url"));
                let sign_type = value_as_string(u_obj.get("sign_type"));
                let matched = if require_cfl {
                    sign_type == "cfl" || u_str.contains("sign_type=cfl")
                } else {
                    u_str.contains("token=")
                };
                if matched {
                    add_host(value_as_string(cdn.get("main_addr")), &u_str);
                    add_host(value_as_string(cdn.get("spared_addr")), &u_str);
                }
            }
        }
    }
    out
}

fn collect_vod_tracks(episode: &Value) -> Vec<Value> {
    let mut out = Vec::new();
    let Some(total_list) = episode.get("totalMovieList").and_then(|v| v.as_array()) else {
        return out;
    };
    for block in total_list {
        if let Some(movie_list) = block.get("movieList").and_then(|v| v.as_array()) {
            for tr in movie_list {
                if !value_as_string(tr.get("contentId")).is_empty() {
                    out.push(tr.clone());
                }
            }
        }
    }
    out
}

fn track_height(tr: &Value) -> i32 {
    for key in ["videoHeight", "height", "pixelHeight"] {
        let v = value_as_i32(tr.get(key), 0);
        if v > 0 {
            return v;
        }
    }
    let res = ["resolution", "videoResolution", "definition", "quality"]
        .iter()
        .map(|k| value_as_string(tr.get(*k)))
        .filter(|s| !s.is_empty())
        .collect::<Vec<_>>()
        .join(" ");
    parse_resolution_height(&res, 0)
}

fn rank_vod_tracks(mut tracks: Vec<Value>, preferred_height: i32) -> Vec<Value> {
    fn audio_penalty(tr: &Value) -> i32 {
        let a = first_non_empty(tr, &["audioInfo", "audio", "language"]).to_lowercase();
        if a.is_empty() {
            return 0;
        }
        if a.contains("latino") || a.contains("latam") || a.contains("419") || a.contains("américa latina") {
            return 0;
        }
        if a.contains("castellano") || a.contains("españa") || a.contains("espana") {
            return 400;
        }
        if a.starts_with("es") || a.starts_with("spa") || a.starts_with("esp") || a.contains("español") || a.contains("spanish") {
            return 50;
        }
        if a.starts_with("en") || a.starts_with("eng") || a.starts_with("ing") || a.contains("english") || a.contains("inglés") {
            return 250;
        }
        if a.starts_with("pt") || a.starts_with("por") || a.contains("portug") {
            return 1500;
        }
        300
    }

    fn audio_codec_penalty(tr: &Value) -> i32 {
        let a_fmt = first_non_empty(tr, &["audioFormat", "audioCodec", "audioInfo", "audio"])
            .to_lowercase()
            .replace(['.', '-', ' ', '_'], "");
        if a_fmt.contains("eac3")
            || a_fmt.contains("ec3")
            || a_fmt.contains("ac3")
            || a_fmt.contains("dolby")
            || a_fmt.contains("dts")
            || a_fmt.contains("truehd")
            || a_fmt.contains("mlp")
        {
            return 15000;
        }
        0
    }

    fn score(tr: &Value, preferred_height: i32) -> i32 {
        let h = track_height(tr);
        let enc = value_as_string(tr.get("encodeFormat"))
            .to_lowercase()
            .replace(['.', '-', ' ', '_'], "");
        let fmt = value_as_string(tr.get("videoFormat")).to_lowercase();
        // WebView2 HTML5 <video> reliably supports MP4/M3U8 (H264/AVC + AAC); HEVC/H265, AC3/EAC3, and .ts often fail with code 4.
        let mut s = if enc.contains("264") || enc.contains("avc") {
            0
        } else if enc.contains("265") || enc.contains("hevc") || enc.contains("hvc1") || enc.contains("hev1") {
            15000
        } else if enc.is_empty() {
            200
        } else {
            600
        };
        if !fmt.is_empty() && fmt != "mp4" && fmt != "m3u8" && fmt != "hls" {
            s += 20000;
        }
        s += audio_codec_penalty(tr);
        let target = if preferred_height > 0 { preferred_height } else { 720 };
        if (1..=900).contains(&target) {
            s += if (1..=900).contains(&h) && (h - target).abs() <= 60 {
                (h - target).abs()
            } else if (1..=900).contains(&h) {
                600 + (target - h).abs()
            } else if h == 0 {
                2500
            } else if (1000..=1999).contains(&h) {
                4500 + (h - target)
            } else {
                9000
            };
        } else {
            s += if (1..=1999).contains(&h) && (h - target).abs() <= 60 {
                (h - target).abs()
            } else if (1..=1999).contains(&h) && h <= target {
                600 + (target - h)
            } else if h == 0 {
                2500
            } else {
                3500 + (h - target).abs()
            };
        }
        s + audio_penalty(tr)
    }

    tracks.sort_by_key(|t| score(t, preferred_height));
    tracks
}

fn infer_live_address_height(addr: &Value, play_code: &str) -> i32 {
    let direct = track_height(addr);
    if direct > 0 {
        return direct;
    }
    match value_as_string(addr.get("quality")).to_lowercase().as_str() {
        "4" | "uhd" | "4k" => return 2160,
        "3" | "fhd" => return 1080,
        "2" | "hd" | "high" => return 720,
        "1" | "sd" | "fluent" | "low" => return 480,
        "0" => return 360,
        _ => {}
    }
    let desc = ["definition", "clarity", "name", "title", "desc"]
        .iter()
        .map(|k| value_as_string(addr.get(*k)))
        .chain(std::iter::once(play_code.to_string()))
        .filter(|s| !s.is_empty())
        .collect::<Vec<_>>()
        .join(" ");
    let bitrate = addr
        .get("bitRate")
        .or_else(|| addr.get("bitrate"))
        .and_then(|v| v.as_i64())
        .unwrap_or(0);
    parse_resolution_height(&desc, bitrate)
}

fn parse_subtitle_list(
    episode: &Value,
    play_root: Option<&Value>,
    track: Option<&Value>,
    cdn_bases: &[String],
) -> Vec<SubtitleTrackInfo> {
    let mut out = Vec::new();
    let mut seen = HashSet::new();
    let primary_base = cdn_bases
        .iter()
        .find(|b| !b.trim().is_empty())
        .map(|b| b.trim_end_matches('/').to_string())
        .unwrap_or_default();

    let containers: Vec<&Value> = [track, Some(episode), play_root]
        .into_iter()
        .flatten()
        .collect();

    for container in containers {
        for key in ["subtitleList", "subtitles", "subList", "subtitle"] {
            let Some(arr) = container.get(key).and_then(|v| v.as_array()) else {
                continue;
            };
            for s in arr.iter().take(30) {
                let file_obj = s
                    .get("file")
                    .and_then(|v| v.as_array())
                    .and_then(|a| a.first())
                    .or_else(|| s.get("file").filter(|v| v.is_object()));
                let file_str = s
                    .get("file")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .trim();
                let raw_url = [
                    file_obj.map(|o| first_non_empty(o, &["url", "fileUrl"])).unwrap_or_default(),
                    file_str.to_string(),
                    first_non_empty(
                        s,
                        &["url", "fileUrl", "subtitleUrl", "subUrl", "src", "path", "trackUrl"],
                    ),
                ]
                .into_iter()
                .find(|x| !x.is_empty())
                .unwrap_or_default();

                let url = if raw_url.starts_with("http://") || raw_url.starts_with("https://") {
                    raw_url
                } else if raw_url.starts_with("//") {
                    format!("https:{raw_url}")
                } else if !primary_base.is_empty() && raw_url.starts_with('/') {
                    format!("{primary_base}{raw_url}")
                } else if !primary_base.is_empty() && !raw_url.is_empty() {
                    format!("{primary_base}/{raw_url}")
                } else {
                    String::new()
                };

                if (url.starts_with("http://") || url.starts_with("https://")) && seen.insert(url.clone()) {
                    let lang = {
                        let l = first_non_empty(
                            s,
                            &[
                                "languageName",
                                "language",
                                "subLanguage",
                                "lang",
                                "languageCode",
                                "langCode",
                                "name",
                                "label",
                                "title",
                            ],
                        );
                        if l.is_empty() { "Español".into() } else { l }
                    };
                    let fmt = {
                        let f = first_non_empty(s, &["fileType", "format", "ext"]);
                        if !f.is_empty() {
                            f.to_lowercase()
                        } else {
                            url.split('?')
                                .next()
                                .unwrap_or("")
                                .rsplit('.')
                                .next()
                                .unwrap_or("srt")
                                .to_lowercase()
                        }
                    };
                    out.push(SubtitleTrackInfo {
                        language: lang,
                        url,
                        format: fmt,
                        proxy_url: String::new(),
                    });
                }
            }
        }
    }
    out
}

fn parse_simple_programs(
    arr: Option<&Vec<Value>>,
    season_number: i32,
    series_id: &str,
    series_title: &str,
) -> Vec<EpisodeItem> {
    let Some(list) = arr else {
        return Vec::new();
    };
    let mut out = Vec::with_capacity(list.len());
    for (i, c) in list.iter().enumerate() {
        let ep_id = value_as_string(c.get("contentId"));
        if ep_id.is_empty() {
            continue;
        }
        let ep_num = value_as_i32(c.get("seriesNumber"), (i + 1) as i32);
        let pic = first_non_empty(c, &["picture", "pic", "image", "cover", "posterUrl"]);
        let raw_desc = first_non_empty(c, &["description", "desc", "synopsis", "introduce"]);
        let synopsis = sanitize_provider_text(&raw_desc, "");
        let title = clean_episode_title(&value_as_string(c.get("name")), series_title, ep_num);
        out.push(EpisodeItem {
            id: ep_id,
            season_number,
            episode_number: ep_num,
            title,
            duration_minutes: parse_duration_minutes(&value_as_string(c.get("duration"))),
            synopsis,
            thumbnail_url: pic,
            series_id: series_id.to_string(),
        });
    }
    out
}

fn build_season_info(
    season_num: i32,
    season_title_override: &str,
    episodes: Vec<EpisodeItem>,
    season_asset: Option<&Value>,
    fallback_row: &str,
) -> SeasonInfo {
    let parsed = season_asset.and_then(|a| item_from_asset(a, "series", fallback_row));
    let raw_desc = season_asset
        .map(|s| first_non_empty(s, &["description", "synopsis"]))
        .unwrap_or_default();
    let synopsis = sanitize_provider_text(&raw_desc, "");
    let raw_date = season_asset
        .map(|s| first_non_empty(s, &["releaseTime", "releaseDate"]))
        .unwrap_or_default();
    let year = raw_date
        .chars()
        .take(4)
        .collect::<String>()
        .parse::<i32>()
        .ok()
        .filter(|&y| (1900..=2100).contains(&y))
        .unwrap_or(0);
    let rating = season_asset
        .and_then(|s| s.get("score"))
        .and_then(|v| value_as_string(Some(v)).parse::<f64>().ok())
        .filter(|r| r.is_finite() && *r > 0.0)
        .unwrap_or(0.0);
    let duration = season_asset
        .map(|s| value_as_string(s.get("duration")))
        .filter(|d| !d.is_empty())
        .map(|d| parse_duration_minutes(&d))
        .unwrap_or_else(|| episodes.first().map(|e| e.duration_minutes).unwrap_or(0));
    let label = if season_title_override.trim().is_empty() {
        format!("Temporada {season_num}")
    } else {
        season_title_override.trim().to_string()
    };
    SeasonInfo {
        season_number: season_num,
        title: label,
        episodes,
        synopsis,
        year,
        rating,
        duration_minutes: duration,
        genres: Vec::new(),
        director: String::new(),
        cast: Vec::new(),
        poster_url: parsed.as_ref().map(|p| p.poster_url.clone()).unwrap_or_default(),
        backdrop_url: parsed.as_ref().map(|p| p.backdrop_url.clone()).unwrap_or_default(),
        display_title: parsed.map(|p| p.title).unwrap_or_default(),
    }
}

fn items_from_tree(res: &Value, root_key: &str) -> Vec<MediaItem> {
    let mut out = Vec::new();
    if root_key == "featured" {
        for banner_key in ["bannerList", "headList", "topRecommendList"] {
            if let Some(arr) = res.get(banner_key).and_then(|v| v.as_array()) {
                for entry in arr {
                    if let Some(nested) = entry.get("assetList").and_then(|v| v.as_array()) {
                        for asset in nested {
                            if let Some(item) = item_from_asset(asset, root_key, "Destacados") {
                                out.push(item);
                            }
                        }
                    } else if entry.get("contentId").is_some()
                        || entry.get("name").is_some()
                        || entry.get("title").is_some()
                    {
                        if let Some(item) = item_from_asset(entry, root_key, "Destacados") {
                            out.push(item);
                        }
                    }
                }
            }
        }
    }

    if let Some(rec_list) = res.get("recommendList").and_then(|v| v.as_array()) {
        for col in rec_list {
            let raw_row = first_non_empty(col, &["name", "title", "alias"]);
            let row_name = sanitize_provider_text(&raw_row, "Destacados");
            if let Some(assets) = col.get("assetList").and_then(|v| v.as_array()) {
                for asset in assets {
                    if let Some(item) = item_from_asset(asset, root_key, &row_name) {
                        out.push(item);
                    }
                }
            }
        }
    }
    out
}

fn item_from_asset(asset: &Value, root_key: &str, row_name: &str) -> Option<MediaItem> {
    let id = value_as_string(asset.get("contentId"));
    if id.is_empty() {
        return None;
    }
    let raw_title = first_non_empty(asset, &["name", "title"]);
    if raw_title.is_empty() {
        return None;
    }
    let title = clean_vod_program_title(&raw_title);
    let alias = first_non_empty(asset, &["alias", "originalName"]);
    let raw_tags = value_as_string(asset.get("tags"));
    if is_prohibited_adult_entry(&[row_name, &title, &alias, &raw_tags]) {
        return None;
    }

    let raw_prog = value_as_string(asset.get("programType")).to_lowercase();
    let is_explicit_movie = matches!(raw_prog.as_str(), "movie" | "movies" | "film" | "trailer");
    let is_explicit_series = matches!(
        raw_prog.as_str(),
        "teleplay" | "series" | "serie" | "tvshow" | "tvshows" | "tv" | "serial" | "drama" | "novela" | "miniseries" | "mini-series" | "variety" | "episode"
    );
    let vol_count = value_as_i32(asset.get("volumnCount"), value_as_i32(asset.get("volumeCount"), 0));
    let update_count = value_as_i32(asset.get("updateCount"), 0);
    let season_count = value_as_i32(
        asset.get("seasonCount"),
        value_as_i32(asset.get("totalSeason"), value_as_i32(asset.get("seasonNumber"), 0)),
    );
    let ep_count = value_as_i32(asset.get("episodeCount"), value_as_i32(asset.get("episodesCount"), 0));
    let has_same = asset
        .get("sameSeasonSeriesList")
        .and_then(|v| v.as_array())
        .map(|a| !a.is_empty())
        .unwrap_or(false);
    let simple_len = asset
        .get("simpleProgramList")
        .and_then(|v| v.as_array())
        .map(|a| a.len())
        .unwrap_or(0);
    let has_parent = !first_non_empty(asset, &["seriesId", "seriesContentId"]).is_empty();
    let has_marker = has_explicit_season_or_episode_marker(&raw_title)
        || has_explicit_season_or_episode_marker(&alias);
    let is_series = is_explicit_series
        || has_same
        || season_count > 0
        || ep_count > 1
        || vol_count > 1
        || simple_len > 1
        || has_parent
        || has_marker
        || (!is_explicit_movie && (vol_count == 1 || update_count > 0 || ep_count == 1 || root_key == "series"));

    let icon_url = image_from_asset(asset, "icon");
    let poster_url = image_from_asset(asset, "poster");
    let stage_url = image_from_asset(asset, "stage");

    let primary_poster = if icon_url.is_empty() { poster_url.clone() } else { icon_url.clone() };
    let primary_backdrop = if !stage_url.is_empty() {
        stage_url
    } else if !poster_url.is_empty() {
        poster_url
    } else {
        icon_url
    };
    crate::poster_rescue::record_active_magis_image_origin_from_url(&primary_poster);
    crate::poster_rescue::record_active_magis_image_origin_from_url(&primary_backdrop);

    let raw_date = first_non_empty(asset, &["releaseTime", "releaseDate"]);
    let year = raw_date
        .chars()
        .take(4)
        .collect::<String>()
        .parse::<i32>()
        .ok()
        .filter(|&y| (1900..=2100).contains(&y))
        .unwrap_or_else(|| if row_name.contains("2026") { 2026 } else { 2025 });

    let rating = value_as_string(asset.get("score"))
        .parse::<f64>()
        .ok()
        .filter(|r| r.is_finite() && *r > 0.0)
        .unwrap_or(7.5);
    let duration_min = parse_duration_minutes(&value_as_string(asset.get("duration")));

    let mut genres: Vec<String> = raw_tags
        .split(',')
        .map(|t| sanitize_provider_text(t, ""))
        .filter(|t| !t.is_empty())
        .collect();
    if genres.is_empty() {
        genres.push(if is_series { "Serie".into() } else { "Cine".into() });
    }

    let director = sanitize_provider_text(&value_as_string(asset.get("director")), "Mi TV +");
    let cast: Vec<String> = first_non_empty(asset, &["actorDisplay", "actors"])
        .split(',')
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .collect();
    let synopsis = sanitize_provider_text(
        &first_non_empty(asset, &["description", "synopsis"]),
        "Disponible en Mi TV +.",
    );

    let row_lower = row_name.to_lowercase();
    let tags_lower = raw_tags.to_lowercase();
    let genres_lower: Vec<String> = genres.iter().map(|g| g.to_lowercase()).collect();
    let has_novela_hint = genres_lower.iter().any(|g| g.contains("novela"))
        || row_lower.contains("novela")
        || tags_lower.contains("novela")
        || raw_prog == "novela";
    let has_kids_hint = genres_lower
        .iter()
        .any(|g| g.contains("infantil") || g.contains("kids") || g.contains("niño") || g.contains("familia"))
        || row_lower.contains("kids")
        || row_lower.contains("infantil")
        || row_lower.contains("niño")
        || tags_lower.contains("infantil")
        || tags_lower.contains("kids");
    let has_anime_hint = genres_lower
        .iter()
        .any(|g| g.contains("anime") || g.contains("animé"))
        || row_lower.contains("anime")
        || row_lower.contains("animé")
        || tags_lower.contains("anime");

    let mut sections = HashSet::new();
    match root_key {
        "featured" => {
            sections.insert("FEATURED".to_string());
        }
        "movies" if !is_series => {
            sections.insert("MOVIES".to_string());
        }
        "series" if is_series => {
            sections.insert("SERIES".to_string());
        }
        "novelas" => {
            sections.insert(if is_series { "SERIES" } else { "MOVIES" }.to_string());
            if has_novela_hint {
                sections.insert("NOVELAS".to_string());
            }
        }
        "anime" => {
            sections.insert("ANIME".to_string());
        }
        "kids" => {
            sections.insert("KIDS".to_string());
        }
        "free" => {
            sections.insert(if is_series { "SERIES" } else { "MOVIES" }.to_string());
            if has_kids_hint {
                sections.insert("KIDS".to_string());
            }
        }
        _ => {}
    }
    if has_kids_hint && !sections.contains("ANIME") {
        sections.insert("KIDS".to_string());
    }
    if has_anime_hint {
        sections.insert("ANIME".to_string());
    }
    if is_series && !sections.contains("ANIME") && !sections.contains("KIDS") {
        sections.insert("SERIES".to_string());
    }
    if !is_series && !sections.contains("ANIME") && !sections.contains("KIDS") {
        sections.insert("MOVIES".to_string());
    }
    if has_novela_hint {
        sections.insert("NOVELAS".to_string());
    }

    let kind = if sections.contains("ANIME") {
        "ANIME"
    } else if sections.contains("KIDS") {
        "KIDS"
    } else if sections.contains("NOVELAS") {
        "NOVELA"
    } else if is_series {
        "SERIES"
    } else {
        "MOVIE"
    }
    .to_string();

    Some(ensure_consistent_media_classification(MediaItem {
        id,
        title,
        year,
        rating,
        duration_minutes: duration_min,
        kind,
        sections: sections.into_iter().collect(),
        rail_name: sanitize_provider_text(row_name, "Catálogo"),
        genres,
        director,
        cast,
        synopsis,
        poster_url: primary_poster,
        backdrop_url: primary_backdrop,
        stream_url: String::new(),
        seasons: Vec::new(),
        is_2026_release: year >= 2026 || row_name.contains("2026"),
        portal_type: if is_series { "teleplay" } else { "movie" }.to_string(),
        is_portal: true,
        is_movie_zone: false,
        alias,
    }))
}

fn image_from_asset(asset: &Value, target_type: &str) -> String {
    if let Some(posters) = asset.get("posterList").and_then(|v| v.as_array()) {
        for p in posters {
            if value_as_string(p.get("fileType")) == target_type {
                let u = value_as_string(p.get("fileUrl"));
                if !u.is_empty() {
                    return u;
                }
            }
        }
    }
    match target_type {
        "icon" => first_non_empty(asset, &["iconUrl", "icon", "coverUrl", "posterUrl", "imageUrl"]),
        "poster" => first_non_empty(asset, &["posterUrl", "poster", "coverUrl", "iconUrl"]),
        "stage" => first_non_empty(asset, &["backdropUrl", "backdrop", "landscapeUrl", "bannerImage"]),
        _ => String::new(),
    }
}

fn parse_duration_minutes(raw: &str) -> i32 {
    let clean = raw.trim();
    if clean.is_empty() {
        return 95;
    }
    let parts: Vec<&str> = clean.split(':').collect();
    if parts.len() == 3 {
        if let (Ok(h), Ok(m)) = (parts[0].parse::<i32>(), parts[1].parse::<i32>()) {
            return (h * 60 + m).max(1);
        }
    }
    static NUM_RE: OnceLock<Regex> = OnceLock::new();
    let num_re = NUM_RE.get_or_init(|| Regex::new(r"(\d+)").unwrap());
    if let Some(m) = num_re.captures(clean) {
        if let Ok(n) = m[1].parse::<i32>() {
            return if n > 1000 { (n / 60).max(1) } else { n.max(1) };
        }
    }
    95
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_encrypt_decrypt_roundtrip_matches_android() {
        let input = r#"{"hello":"xuper"}"#;
        let enc = encrypt_body(input).unwrap();
        assert_eq!(
            enc,
            "7946344d75646a504e4f4f674c63684979596f4d36536a73474f785a6b443079"
        );
        let dec = decrypt_blob(&enc).unwrap();
        assert_eq!(dec, input);
    }

    #[test]
    fn test_sign_o3_matches_android_vector() {
        assert_eq!(
            sign_o3("abc123", 1700000000000),
            "b568f4cbb1d567e52afd3dfa33bd9dbc"
        );
    }
}
