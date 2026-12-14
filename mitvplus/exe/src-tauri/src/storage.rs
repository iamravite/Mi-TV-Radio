use crate::models::{
    select_balanced_vod_cache_items, AppPrefs, LiveChannel, M3uAddonSource, MediaItem,
    WatchHistoryEntry,
};
use serde::de::DeserializeOwned;
use serde::Serialize;
use std::fs;
use std::path::PathBuf;
use std::sync::RwLock;

#[derive(Debug)]
pub struct AppStorage {
    data_dir: PathBuf,
    resource_dir: Option<PathBuf>,
    prefs: RwLock<AppPrefs>,
    favorites_vod: RwLock<Vec<String>>,
    favorites_live: RwLock<Vec<String>>,
    history: RwLock<Vec<WatchHistoryEntry>>,
    m3u_sources: RwLock<Vec<M3uAddonSource>>,
    custom_channels: RwLock<Vec<LiveChannel>>,
}

impl AppStorage {
    pub fn new(data_dir: PathBuf, resource_dir: Option<PathBuf>) -> Self {
        let _ = fs::create_dir_all(&data_dir);

        let prefs: AppPrefs = read_json(&data_dir.join("prefs.json")).unwrap_or_default();
        let favorites_vod: Vec<String> =
            read_json(&data_dir.join("favorites_vod.json")).unwrap_or_default();
        let favorites_live: Vec<String> =
            read_json(&data_dir.join("favorites_live.json")).unwrap_or_default();
        let history: Vec<WatchHistoryEntry> =
            read_json(&data_dir.join("history.json")).unwrap_or_default();
        let m3u_sources: Vec<M3uAddonSource> =
            read_json(&data_dir.join("m3u_sources.json")).unwrap_or_default();
        let custom_channels: Vec<LiveChannel> =
            read_json(&data_dir.join("custom_channels.json")).unwrap_or_default();

        Self {
            data_dir,
            resource_dir,
            prefs: RwLock::new(prefs),
            favorites_vod: RwLock::new(favorites_vod),
            favorites_live: RwLock::new(favorites_live),
            history: RwLock::new(history),
            m3u_sources: RwLock::new(m3u_sources),
            custom_channels: RwLock::new(custom_channels),
        }
    }

    pub fn data_dir(&self) -> &PathBuf {
        &self.data_dir
    }

    pub fn read_resource_text(&self, file_name: &str) -> Option<String> {
        let mut candidates = Vec::new();
        if let Some(res_dir) = &self.resource_dir {
            candidates.push(res_dir.join("resources").join(file_name));
            candidates.push(res_dir.join(file_name));
        }
        candidates.push(PathBuf::from("resources").join(file_name));
        candidates.push(PathBuf::from("src-tauri/resources").join(file_name));
        for path in candidates {
            if let Ok(content) = fs::read_to_string(&path) {
                if !content.trim().is_empty() {
                    return Some(content);
                }
            }
        }
        None
    }

    pub fn read_data_text(&self, file_name: &str) -> Option<String> {
        fs::read_to_string(self.data_dir.join(file_name)).ok()
    }

    pub fn write_data_text(&self, file_name: &str, text: &str) {
        let _ = fs::write(self.data_dir.join(file_name), text);
    }

    pub fn delete_data_file(&self, file_name: &str) {
        let _ = fs::remove_file(self.data_dir.join(file_name));
    }

    pub fn prefs(&self) -> AppPrefs {
        self.prefs.read().map(|g| g.clone()).unwrap_or_default()
    }

    pub fn set_prefs(&self, updated: AppPrefs) {
        if let Ok(mut guard) = self.prefs.write() {
            *guard = updated.clone();
        }
        write_json(&self.data_dir.join("prefs.json"), &updated);
    }

    pub fn favorites_vod(&self) -> Vec<String> {
        self.favorites_vod.read().map(|g| g.clone()).unwrap_or_default()
    }

    pub fn toggle_favorite_vod(&self, id: &str) -> Vec<String> {
        let mut next = Vec::new();
        if let Ok(mut guard) = self.favorites_vod.write() {
            if let Some(pos) = guard.iter().position(|x| x == id) {
                guard.remove(pos);
            } else {
                guard.insert(0, id.to_string());
            }
            next = guard.clone();
        }
        write_json(&self.data_dir.join("favorites_vod.json"), &next);
        next
    }

    pub fn clear_favorites_vod(&self) {
        if let Ok(mut guard) = self.favorites_vod.write() {
            guard.clear();
        }
        write_json(&self.data_dir.join("favorites_vod.json"), &Vec::<String>::new());
    }

    pub fn favorites_live(&self) -> Vec<String> {
        self.favorites_live.read().map(|g| g.clone()).unwrap_or_default()
    }

    pub fn toggle_favorite_live(&self, id: &str) -> Vec<String> {
        let mut next = Vec::new();
        if let Ok(mut guard) = self.favorites_live.write() {
            if let Some(pos) = guard.iter().position(|x| x == id) {
                guard.remove(pos);
            } else {
                guard.insert(0, id.to_string());
            }
            next = guard.clone();
        }
        write_json(&self.data_dir.join("favorites_live.json"), &next);
        next
    }

    pub fn seed_favorites_live(
        &self,
        matched_ids: &[String],
        matched_keys: &[String],
    ) -> (Vec<String>, Vec<String>, usize, bool) {
        let mut added_count = 0usize;
        let next_favs = {
            let mut guard = self.favorites_live.write().unwrap();
            for id in matched_ids {
                if !guard.iter().any(|existing| existing == id) {
                    guard.push(id.clone());
                    added_count += 1;
                }
            }
            guard.clone()
        };
        if added_count > 0 {
            write_json(&self.data_dir.join("favorites_live.json"), &next_favs);
        }

        let mut prefs = self.prefs();
        let was_unseeded = prefs.seeded_default_favorite_keys.is_empty();
        let mut keys_changed = false;
        for key in matched_keys {
            if !prefs.seeded_default_favorite_keys.iter().any(|k| k == key) {
                prefs.seeded_default_favorite_keys.push(key.clone());
                keys_changed = true;
            }
        }
        let auto_enabled = if was_unseeded && !next_favs.is_empty() {
            prefs.live_favorites_only = true;
            keys_changed = true;
            true
        } else {
            false
        };
        let next_keys = prefs.seeded_default_favorite_keys.clone();
        if keys_changed {
            self.set_prefs(prefs);
        }
        (next_favs, next_keys, added_count, auto_enabled)
    }

    pub fn history(&self) -> Vec<WatchHistoryEntry> {
        self.history.read().map(|g| g.clone()).unwrap_or_default()
    }

    pub fn save_history_entry(&self, entry: WatchHistoryEntry) -> Vec<WatchHistoryEntry> {
        let mut next = Vec::new();
        if let Ok(mut guard) = self.history.write() {
            guard.retain(|e| e.item.id != entry.item.id);
            guard.insert(0, entry);
            if guard.len() > 60 {
                guard.truncate(60);
            }
            next = guard.clone();
        }
        write_json(&self.data_dir.join("history.json"), &next);
        next
    }

    pub fn remove_history_entry(&self, media_id: &str) -> Vec<WatchHistoryEntry> {
        let mut next = Vec::new();
        if let Ok(mut guard) = self.history.write() {
            guard.retain(|e| e.item.id != media_id);
            next = guard.clone();
        }
        write_json(&self.data_dir.join("history.json"), &next);
        next
    }

    pub fn clear_history(&self) {
        if let Ok(mut guard) = self.history.write() {
            guard.clear();
        }
        write_json(&self.data_dir.join("history.json"), &Vec::<WatchHistoryEntry>::new());
    }

    pub fn saved_m3u_sources(&self) -> Vec<M3uAddonSource> {
        self.m3u_sources.read().map(|g| g.clone()).unwrap_or_default()
    }

    pub fn save_m3u_sources(&self, sources: &[M3uAddonSource]) {
        if let Ok(mut guard) = self.m3u_sources.write() {
            *guard = sources.to_vec();
        }
        write_json(&self.data_dir.join("m3u_sources.json"), &sources);
    }

    pub fn custom_channels(&self) -> Vec<LiveChannel> {
        self.custom_channels.read().map(|g| g.clone()).unwrap_or_default()
    }

    pub fn save_custom_channels(&self, channels: &[LiveChannel]) {
        if let Ok(mut guard) = self.custom_channels.write() {
            *guard = channels.to_vec();
        }
        write_json(&self.data_dir.join("custom_channels.json"), &channels);
    }

    pub fn vod_catalog_cache(&self) -> Vec<MediaItem> {
        read_json(&self.data_dir.join("vod_catalog_cache.json")).unwrap_or_default()
    }

    pub fn save_vod_catalog_cache(&self, items: Vec<MediaItem>) {
        let balanced = select_balanced_vod_cache_items(items, 1800);
        write_json(&self.data_dir.join("vod_catalog_cache.json"), &balanced);
    }

    pub fn live_portal_cache(&self) -> Vec<LiveChannel> {
        read_json(&self.data_dir.join("live_portal_cache.json")).unwrap_or_default()
    }

    pub fn save_live_portal_cache(&self, channels: &[LiveChannel]) {
        if channels.is_empty() {
            return;
        }
        write_json(&self.data_dir.join("live_portal_cache.json"), channels);
    }
}

fn read_json<T: DeserializeOwned>(path: &PathBuf) -> Option<T> {
    let raw = fs::read_to_string(path).ok()?;
    serde_json::from_str(&raw).ok()
}

fn write_json<T: Serialize + ?Sized>(path: &PathBuf, value: &T) {
    if let Ok(text) = serde_json::to_string(value) {
        let _ = fs::write(path, text);
    }
}
