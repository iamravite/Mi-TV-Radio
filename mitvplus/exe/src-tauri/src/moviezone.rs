use crate::dnsx::DnsXResolver;
use crate::models::{
    clean_episode_title, clean_vod_program_title, ensure_consistent_media_classification,
    has_explicit_season_or_episode_marker, is_prohibited_adult_entry, sanitize_provider_text,
    EpisodeItem, MediaItem, ResolvedStream, SeasonInfo, SubtitleTrackInfo,
};
use regex::Regex;
use reqwest::Client;
use serde_json::Value;
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, OnceLock, RwLock};
use std::time::{Duration, Instant};
use url::Url;

const BASE_API: &str = "https://lamovie.org/wp-api/v1";
const UPLOADS_BASE: &str = "https://lamovie.org/wp-content/uploads";
const USER_AGENT: &str =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36";

#[derive(Clone)]
struct CacheItem<T> {
    at: Instant,
    val: T,
}

pub struct MovieZoneClient {
    client: Client,
    search_client: Client,
    home_cache: RwLock<HashMap<String, CacheItem<Vec<MediaItem>>>>,
    search_cache: RwLock<HashMap<String, CacheItem<Vec<MediaItem>>>>,
    resolve_cache: RwLock<HashMap<String, CacheItem<ResolvedStream>>>,
}

impl MovieZoneClient {
    pub fn new(dns: Arc<DnsXResolver>) -> Arc<Self> {
        Arc::new(Self {
            client: dns.build_http_client(4500, 12000),
            search_client: dns.build_http_client(3500, 5500),
            home_cache: RwLock::new(HashMap::new()),
            search_cache: RwLock::new(HashMap::new()),
            resolve_cache: RwLock::new(HashMap::new()),
        })
    }

    pub fn is_movie_zone_id(id: &str) -> bool {
        id.starts_with("mz_")
    }

    pub async fn fetch_home(&self, root: &str, page: i32) -> Result<Vec<MediaItem>, String> {
        let cat = root.to_lowercase();
        let cache_key = format!("{cat}:{page}");
        if let Some(hit) = self.home_cache.read().unwrap().get(&cache_key) {
            if hit.at.elapsed() < Duration::from_secs(300) {
                return Ok(hit.val.clone());
            }
        }
        let (post_type, row_title) = match cat.as_str() {
            "series" => ("tvshows", "Series de TV"),
            "anime" => ("animes", "Anime"),
            "kids" => ("movies", "Animación y Familia"),
            "novelas" => ("novels", "Novelas"),
            "featured" => ("movies", "Estrenos"),
            _ => ("movies", "Películas"),
        };
        let url = format!("{BASE_API}/listing/movies?page={page}&orderBy=ID&order=desc&postType={post_type}&postsPerPage=40");
        let json = self.fetch_json(&url, false).await?;
        let mut items = Vec::new();
        if let Some(posts) = json
            .get("data")
            .and_then(|d| d.get("posts"))
            .and_then(|p| p.as_array())
        {
            for post in posts {
                if let Some(item) = to_catalog_item(post, &cat, row_title) {
                    items.push(item);
                }
            }
        }
        self.home_cache.write().unwrap().insert(
            cache_key,
            CacheItem {
                at: Instant::now(),
                val: items.clone(),
            },
        );
        Ok(items)
    }

    pub async fn search(&self, query: &str) -> Result<Vec<MediaItem>, String> {
        let q = query.trim();
        if q.is_empty() {
            return Ok(Vec::new());
        }
        let cache_key = q.to_lowercase();
        if let Some(hit) = self.search_cache.read().unwrap().get(&cache_key) {
            if hit.at.elapsed() < Duration::from_secs(300) {
                return Ok(hit.val.clone());
            }
        }
        let encoded = urlencoding::encode(q);
        let endpoints = [
            format!("{BASE_API}/search?q={encoded}&postType=movies"),
            format!("{BASE_API}/search?q={encoded}&postType=tvshows"),
            format!("{BASE_API}/search?q={encoded}&postType=animes"),
            format!("{BASE_API}/search?q={encoded}&postType=novels"),
            format!("{BASE_API}/search?q={encoded}"),
        ];
        let futs = endpoints.iter().map(|url| self.fetch_json(url, true));
        let results = futures_util::future::join_all(futs).await;

        let mut items = Vec::new();
        let mut seen = HashSet::new();
        for res in results.into_iter().flatten() {
            let arr = res
                .get("data")
                .and_then(|d| d.get("posts").or_else(|| d.get("items")))
                .or_else(|| res.get("posts"))
                .and_then(|a| a.as_array());
            let Some(posts) = arr else { continue };
            for obj in posts {
                let raw_id = val_str(obj.get("_id"));
                if !raw_id.is_empty() && seen.insert(raw_id) {
                    let cat = match val_str(obj.get("type")).as_str() {
                        "tvshows" | "collections" => "series",
                        "animes" => "anime",
                        "novels" => "novelas",
                        _ => "movies",
                    };
                    if let Some(item) = to_catalog_item(obj, cat, "Resultados") {
                        items.push(item);
                    }
                }
            }
        }
        self.search_cache.write().unwrap().insert(
            cache_key,
            CacheItem {
                at: Instant::now(),
                val: items.clone(),
            },
        );
        Ok(items)
    }

    pub async fn fetch_seasons(
        &self,
        content_id: &str,
        series_title: &str,
    ) -> Result<Vec<SeasonInfo>, String> {
        let (post_type, post_id) = parse_id(content_id);
        if !matches!(
            post_type.as_str(),
            "tvshows" | "animes" | "novels" | "ep" | "collections"
        ) {
            return Ok(Vec::new());
        }
        let url = format!(
            "{BASE_API}/single/episodes/list?_id={}&season=1&page=1&postsPerPage=100",
            urlencoding::encode(&post_id)
        );
        let res = self.fetch_json(&url, false).await?;
        let Some(data) = res.get("data") else {
            return Ok(Vec::new());
        };
        let Some(posts) = data.get("posts").and_then(|v| v.as_array()) else {
            return Ok(Vec::new());
        };
        let mut episodes = Vec::with_capacity(posts.len());
        for (i, ep) in posts.iter().enumerate() {
            let ep_id = val_str(ep.get("_id"));
            if ep_id.is_empty() {
                continue;
            }
            let ep_num = ep
                .get("episode_number")
                .and_then(|v| v.as_i64())
                .map(|v| v as i32)
                .unwrap_or((i + 1) as i32);
            let still = ep
                .get("images")
                .and_then(|o| o.get("still"))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim();
            episodes.push(EpisodeItem {
                id: format!("mz_ep_{ep_id}"),
                season_number: 1,
                episode_number: ep_num,
                title: clean_episode_title(&val_str(ep.get("title")), series_title, ep_num),
                duration_minutes: ep
                    .get("runtime")
                    .and_then(|v| v.as_i64())
                    .map(|v| (v as i32).max(1))
                    .unwrap_or(42),
                synopsis: val_str(ep.get("overview")),
                thumbnail_url: if still.is_empty() {
                    String::new()
                } else {
                    resolve_image_url(still)
                },
                series_id: content_id.to_string(),
            });
        }
        if episodes.is_empty() {
            return Ok(Vec::new());
        }
        let overview = val_str(data.get("overview"));
        let year = val_str(data.get("release_date"))
            .chars()
            .take(4)
            .collect::<String>()
            .parse::<i32>()
            .ok()
            .filter(|&y| (1900..=2100).contains(&y))
            .unwrap_or(0);
        let dur = episodes.first().map(|e| e.duration_minutes).unwrap_or(0);
        Ok(vec![SeasonInfo {
            season_number: 1,
            title: "Temporada 1".into(),
            episodes,
            synopsis: overview,
            year,
            rating: 0.0,
            duration_minutes: dur,
            genres: Vec::new(),
            director: String::new(),
            cast: Vec::new(),
            poster_url: String::new(),
            backdrop_url: String::new(),
            display_title: String::new(),
        }])
    }

    pub async fn resolve(
        &self,
        content_id: &str,
        series_id: Option<&str>,
    ) -> Result<ResolvedStream, String> {
        let target_id = if !content_id.trim().is_empty() {
            content_id
        } else {
            series_id.unwrap_or("")
        };
        let (post_type, post_id) = parse_id(target_id);
        let actual_post_id = if matches!(post_type.as_str(), "tvshows" | "animes" | "novels") {
            let ep_url = format!(
                "{BASE_API}/single/episodes/list?_id={}&season=1&page=1&postsPerPage=1",
                urlencoding::encode(&post_id)
            );
            self.fetch_json(&ep_url, false)
                .await
                .ok()
                .and_then(|j| {
                    j.get("data")?
                        .get("posts")?
                        .as_array()?
                        .first()?
                        .get("_id")
                        .map(|v| val_str(Some(v)))
                })
                .filter(|s| !s.is_empty())
                .unwrap_or(post_id)
        } else {
            post_id
        };

        let cache_key = format!("{target_id}:{}", series_id.unwrap_or(""));
        if let Some(hit) = self.resolve_cache.read().unwrap().get(&cache_key) {
            if hit.at.elapsed() < Duration::from_secs(180) {
                return Ok(hit.val.clone());
            }
        }

        let player_url = format!(
            "{BASE_API}/player?postId={}&demo=0",
            urlencoding::encode(&actual_post_id)
        );
        let player_json = self.fetch_json(&player_url, false).await?;
        let embeds = player_json
            .get("data")
            .and_then(|d| d.get("embeds"))
            .and_then(|e| e.as_array())
            .ok_or_else(|| "Sin servidores disponibles".to_string())?;

        let mut valid_embeds: Vec<String> = embeds
            .iter()
            .filter_map(|e| {
                let u = val_str(e.get("url"));
                if !u.is_empty() && !u.contains("embed.html?v=1") {
                    Some(u)
                } else {
                    None
                }
            })
            .collect();
        if valid_embeds.is_empty() {
            return Err("Video aún no disponible".to_string());
        }
        valid_embeds.sort_by_key(|u| !(u.contains("vimeos.net") || u.contains("videoapp.zip")));

        for embed_url in valid_embeds {
            let resolved = if embed_url.contains("videoapp.zip") {
                if let Ok((_, html)) = self
                    .fetch_text(&embed_url, &[("Referer", "https://lamovie.org/")])
                    .await
                {
                    static IFRAME_RE: OnceLock<Regex> = OnceLock::new();
                    let iframe = IFRAME_RE
                        .get_or_init(|| Regex::new(r#"(?i)<iframe[^>]+src=["'](https?://[^"']+)["']"#).unwrap())
                        .captures(&html)
                        .and_then(|c| c.get(1))
                        .map(|m| m.as_str().to_string());
                    if let Some(iu) = iframe {
                        self.handle_vimeos(&iu).await
                    } else {
                        self.handle_vimeos(&embed_url).await
                    }
                } else {
                    None
                }
            } else if embed_url.contains("vimeos.net") {
                self.handle_vimeos(&embed_url).await
            } else {
                self.handle_vimeos(&embed_url).await
            };
            if let Some(r) = resolved {
                self.resolve_cache.write().unwrap().insert(
                    cache_key,
                    CacheItem {
                        at: Instant::now(),
                        val: r.clone(),
                    },
                );
                return Ok(r);
            }
        }
        Err("No hay otra fuente compatible disponible para este título".to_string())
    }

    async fn handle_vimeos(&self, v_url: &str) -> Option<ResolvedStream> {
        let (code, html) = self
            .fetch_text(v_url, &[("Referer", "https://lamovie.org/")])
            .await
            .ok()?;
        if !(200..400).contains(&code) || html.trim().is_empty() {
            return None;
        }
        let fields = parse_hidden_inputs(&html);
        if fields.iter().any(|(k, _)| k == "pg_challenge") {
            static ACTION_RE: OnceLock<Regex> = OnceLock::new();
            let action = ACTION_RE
                .get_or_init(|| Regex::new(r#"(?i)<form\b[^>]*\baction=["']([^"']+)["']"#).unwrap())
                .captures(&html)
                .and_then(|c| c.get(1))
                .and_then(|m| {
                    Url::parse(v_url)
                        .ok()?
                        .join(&decode_entities(m.as_str()))
                        .ok()
                        .map(|u| u.to_string())
                })
                .unwrap_or_else(|| v_url.to_string());
            let body = fields
                .iter()
                .map(|(k, v)| format!("{}={}", urlencoding::encode(k), urlencoding::encode(v)))
                .collect::<Vec<_>>()
                .join("&");
            if let Ok((p_code, p_body)) = self
                .post_form(
                    &action,
                    &[
                        ("Referer", "https://lamovie.org/"),
                        ("Origin", "https://vimeos.net"),
                    ],
                    &body,
                )
                .await
            {
                if (200..400).contains(&p_code) && !p_body.trim().is_empty() {
                    if let Some((url, cred)) = extract_playback_grant(&p_body) {
                        let subs = extract_subtitles_from_script(&p_body, v_url);
                        let mut headers = HashMap::new();
                        headers.insert("Referer".into(), "https://vimeos.net/".into());
                        headers.insert("User-Agent".into(), USER_AGENT.into());
                        if !cred.is_empty() {
                            headers.insert("X-XVS-Playback".into(), cred);
                        }
                        let mime = if url.to_lowercase().contains(".mp4") {
                            "video/mp4"
                        } else {
                            "application/x-mpegurl"
                        };
                        return Some(ResolvedStream {
                            url,
                            headers,
                            mime_type: mime.into(),
                            proxy_url: String::new(),
                            quality_variants: Vec::new(),
                            selected_track_index: 0,
                            subtitles: subs,
                            backup_urls: Vec::new(),
                            source_label: String::new(),
                        });
                    }
                }
            }
        }

        let unpacked = unpack_dean_edwards(&html);
        let script_text = unpacked
            .as_deref()
            .unwrap_or(&html)
            .replace("\\/", "/");
        static FILE_M3U8_RE: OnceLock<Regex> = OnceLock::new();
        static ANY_M3U8_RE: OnceLock<Regex> = OnceLock::new();
        static FILE_MP4_RE: OnceLock<Regex> = OnceLock::new();
        let media_info = FILE_M3U8_RE
            .get_or_init(|| {
                Regex::new(r#"(?i)(?:file|src|url)["']?\s*:\s*["'](https?://[^"']+\.m3u8[^"']*)["']"#).unwrap()
            })
            .captures(&script_text)
            .and_then(|c| c.get(1))
            .map(|m| (m.as_str().to_string(), "application/x-mpegurl"))
            .or_else(|| {
                ANY_M3U8_RE
                    .get_or_init(|| Regex::new(r#"(https?://[^"'\s<>\\]+\.m3u8[^"'\s<>\\]*)"#).unwrap())
                    .captures(&script_text)
                    .and_then(|c| c.get(1))
                    .map(|m| (m.as_str().to_string(), "application/x-mpegurl"))
            })
            .or_else(|| {
                FILE_MP4_RE
                    .get_or_init(|| {
                        Regex::new(r#"(?i)(?:file|src|url)["']?\s*:\s*["'](https?://[^"']+\.mp4[^"']*)["']"#).unwrap()
                    })
                    .captures(&script_text)
                    .and_then(|c| c.get(1))
                    .map(|m| (m.as_str().to_string(), "video/mp4"))
            });
        let (stream_url, mime_type) = media_info?;
        let subs = extract_subtitles_from_script(&script_text, v_url);
        let mut headers = HashMap::new();
        headers.insert("Referer".into(), "https://vimeos.net/".into());
        headers.insert("User-Agent".into(), USER_AGENT.into());
        Some(ResolvedStream {
            url: stream_url,
            headers,
            mime_type: mime_type.into(),
            proxy_url: String::new(),
            quality_variants: Vec::new(),
            selected_track_index: 0,
            subtitles: subs,
            backup_urls: Vec::new(),
            source_label: String::new(),
        })
    }

    async fn fetch_json(&self, url: &str, fast: bool) -> Result<Value, String> {
        let http = if fast { &self.search_client } else { &self.client };
        let resp = http
            .get(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/json,*/*")
            .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
            .send()
            .await
            .map_err(|_| "No se pudo conectar con el catálogo".to_string())?;
        if !resp.status().is_success() {
            return Err("Catálogo temporalmente no disponible".to_string());
        }
        resp.json::<Value>()
            .await
            .map_err(|_| "No se pudo leer la respuesta del catálogo".to_string())
    }

    async fn fetch_text(&self, url: &str, headers: &[(&str, &str)]) -> Result<(i32, String), String> {
        let mut req = self
            .client
            .get(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/json,*/*");
        for (k, v) in headers {
            req = req.header(*k, *v);
        }
        let resp = req.send().await.map_err(|e| e.to_string())?;
        let code = resp.status().as_u16() as i32;
        let text = resp.text().await.unwrap_or_default();
        Ok((code, text))
    }

    async fn post_form(
        &self,
        url: &str,
        headers: &[(&str, &str)],
        encoded_form: &str,
    ) -> Result<(i32, String), String> {
        let mut req = self
            .client
            .post(url)
            .header("User-Agent", USER_AGENT)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .body(encoded_form.to_string());
        for (k, v) in headers {
            req = req.header(*k, *v);
        }
        let resp = req.send().await.map_err(|e| e.to_string())?;
        let code = resp.status().as_u16() as i32;
        let text = resp.text().await.unwrap_or_default();
        Ok((code, text))
    }
}

fn val_str(v: Option<&Value>) -> String {
    match v {
        Some(Value::String(s)) => s.trim().to_string(),
        Some(Value::Number(n)) => n.to_string(),
        _ => String::new(),
    }
}

fn decode_entities(s: &str) -> String {
    s.replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
}

fn parse_hidden_inputs(html: &str) -> Vec<(String, String)> {
    static INPUT_RE: OnceLock<Regex> = OnceLock::new();
    static NAME_RE: OnceLock<Regex> = OnceLock::new();
    static VAL_RE: OnceLock<Regex> = OnceLock::new();
    let in_re = INPUT_RE.get_or_init(|| Regex::new(r"(?i)<input\b([^>]*)>").unwrap());
    let name_re = NAME_RE.get_or_init(|| Regex::new(r#"(?i)name=["']([^"']+)["']"#).unwrap());
    let val_re = VAL_RE.get_or_init(|| Regex::new(r#"(?i)value=["']([^"']*)["']"#).unwrap());

    let mut out = Vec::new();
    for cap in in_re.captures_iter(html) {
        let attrs = &cap[1];
        let Some(name) = name_re.captures(attrs).and_then(|c| c.get(1)).map(|m| m.as_str()) else {
            continue;
        };
        let raw_val = val_re
            .captures(attrs)
            .and_then(|c| c.get(1))
            .map(|m| m.as_str())
            .unwrap_or("");
        out.push((name.to_string(), decode_entities(raw_val)));
    }
    out
}

fn extract_playback_grant(html: &str) -> Option<(String, String)> {
    let start = html.find("XVSPlaybackGuard.create(")?;
    let open = html[start..].find('{')? + start;
    let mut depth = 0i32;
    let mut end = None;
    for (offset, ch) in html[open..].char_indices().take(8192) {
        match ch {
            '{' => depth += 1,
            '}' => {
                depth -= 1;
                if depth == 0 {
                    end = Some(open + offset);
                    break;
                }
            }
            _ => {}
        }
    }
    let end_idx = end?;
    let json_text = decode_entities(&html[open..=end_idx]);
    let obj: Value = serde_json::from_str(&json_text).ok()?;
    let url = val_str(obj.get("url"));
    let cred = val_str(obj.get("credential"));
    if url.starts_with("http://") || url.starts_with("https://") {
        Some((url, cred))
    } else {
        None
    }
}

fn unpack_dean_edwards(html: &str) -> Option<String> {
    static PACKED_RE: OnceLock<Regex> = OnceLock::new();
    static WORD_RE: OnceLock<Regex> = OnceLock::new();
    let re = PACKED_RE.get_or_init(|| {
        Regex::new(r"eval\(function\(p,a,c,k,e,d\)\{[\s\S]*?\}\('([\s\S]*?)',(\d+),(\d+),'([\s\S]*?)'\.split\('\|'\)").unwrap()
    });
    let caps = re.captures(html)?;
    let payload = caps.get(1)?.as_str().replace("\\'", "'").replace("\\\\", "\\");
    let radix = caps.get(2)?.as_str().parse::<usize>().ok()?.clamp(2, 62);
    let count = caps.get(3)?.as_str().parse::<usize>().ok()?;
    let symtab: Vec<&str> = caps.get(4)?.as_str().split('|').collect();

    fn encode_base(num: usize, radix: usize) -> String {
        const CHARS: &[u8] = b"0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
        let prefix = if num < radix {
            String::new()
        } else {
            encode_base(num / radix, radix)
        };
        let rem = num % radix;
        let tail = if rem > 35 {
            char::from((rem + 29) as u8)
        } else {
            char::from(CHARS[rem])
        };
        format!("{prefix}{tail}")
    }

    let mut lookup: HashMap<String, &str> = HashMap::with_capacity(count);
    for i in (0..count).rev() {
        let key = encode_base(i, radix);
        let rep = symtab.get(i).copied().filter(|s| !s.is_empty());
        if let Some(r) = rep {
            lookup.insert(key, r);
        }
    }
    let word_re = WORD_RE.get_or_init(|| Regex::new(r"\b\w+\b").unwrap());
    Some(
        word_re
            .replace_all(&payload, |c: &regex::Captures| {
                lookup.get(&c[0]).copied().unwrap_or(&c[0]).to_string()
            })
            .into_owned(),
    )
}

fn extract_subtitles_from_script(script: &str, base_url: &str) -> Vec<SubtitleTrackInfo> {
    static BLOCK_RE: OnceLock<Regex> = OnceLock::new();
    static URL_RE: OnceLock<Regex> = OnceLock::new();
    static LABEL_RE: OnceLock<Regex> = OnceLock::new();
    static KIND_RE: OnceLock<Regex> = OnceLock::new();

    let norm = decode_entities(&script.replace("\\/", "/"));
    let base = Url::parse(base_url).ok();
    let block_re = BLOCK_RE.get_or_init(|| Regex::new(r"\{[^{}]{10,700}\}").unwrap());
    let url_re = URL_RE.get_or_init(|| {
        Regex::new(r#"(?i)["']?(?:file|src|url)["']?\s*:\s*["']([^"']+\.(?:vtt|srt|ass|ssa|ttml)(?:\?[^"']*)?)["']"#).unwrap()
    });
    let label_re = LABEL_RE.get_or_init(|| {
        Regex::new(r#"(?i)["']?(?:label|srclang|lang|language|title)["']?\s*:\s*["']([^"']+)["']"#).unwrap()
    });
    let kind_re = KIND_RE.get_or_init(|| Regex::new(r#"(?i)["']?kind["']?\s*:\s*["']([^"']+)["']"#).unwrap());

    let mut subs = Vec::new();
    let mut seen = HashSet::new();
    for m in block_re.find_iter(&norm) {
        let block = m.as_str();
        let kind = kind_re
            .captures(block)
            .and_then(|c| c.get(1))
            .map(|x| x.as_str().trim().to_lowercase())
            .unwrap_or_default();
        if matches!(kind.as_str(), "thumbnails" | "chapters" | "metadata") {
            continue;
        }
        let Some(raw_url) = url_re.captures(block).and_then(|c| c.get(1)).map(|x| x.as_str().trim()) else {
            continue;
        };
        let url = base
            .as_ref()
            .and_then(|b| b.join(raw_url).ok())
            .map(|u| u.to_string())
            .unwrap_or_else(|| raw_url.to_string());
        if (url.starts_with("http://") || url.starts_with("https://")) && seen.insert(url.clone()) {
            let label = label_re
                .captures(block)
                .and_then(|c| c.get(1))
                .map(|x| x.as_str().trim().to_string())
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| "Español".into());
            let fmt = url
                .split('?')
                .next()
                .unwrap_or("")
                .rsplit('.')
                .next()
                .unwrap_or("vtt")
                .to_lowercase();
            subs.push(SubtitleTrackInfo {
                language: label,
                url,
                format: fmt,
                proxy_url: String::new(),
            });
        }
    }
    subs.truncate(10);
    subs
}

fn parse_id(raw_id: &str) -> (String, String) {
    let s = raw_id.strip_prefix("mz_").unwrap_or(raw_id);
    if let Some((a, b)) = s.split_once('_') {
        (a.to_string(), b.to_string())
    } else {
        ("movies".into(), s.to_string())
    }
}

fn resolve_image_url(img: &str) -> String {
    let trimmed = img.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    if trimmed.starts_with("http://") || trimmed.starts_with("https://") {
        trimmed.to_string()
    } else if trimmed.starts_with('/') {
        format!("{UPLOADS_BASE}{trimmed}")
    } else {
        format!("{UPLOADS_BASE}/{trimmed}")
    }
}

fn to_catalog_item(post: &Value, fallback_cat: &str, fallback_row: &str) -> Option<MediaItem> {
    let raw_id = val_str(post.get("_id"));
    if raw_id.is_empty() {
        return None;
    }
    let raw_post_type = val_str(post.get("type")).to_lowercase();
    let is_explicit_movie = matches!(raw_post_type.as_str(), "movie" | "movies" | "film");
    let is_explicit_series = matches!(
        raw_post_type.as_str(),
        "tvshows" | "tvshow" | "tv" | "series" | "serie" | "novels" | "novela" | "wwe" | "collections" | "miniseries" | "mini-series"
    );
    let raw_title = {
        let t = val_str(post.get("title"));
        if t.is_empty() { val_str(post.get("original_title")) } else { t }
    };
    if raw_title.is_empty() {
        return None;
    }
    let title = clean_vod_program_title(&raw_title);
    if is_prohibited_adult_entry(&[&title, &raw_post_type, fallback_row]) {
        return None;
    }

    let has_seasons_field = post.get("seasons").and_then(|v| v.as_array()).map(|a| !a.is_empty()).unwrap_or(false)
        || post.get("episodes").and_then(|v| v.as_array()).map(|a| !a.is_empty()).unwrap_or(false)
        || post.get("seasons_count").and_then(|v| v.as_i64()).unwrap_or(0) > 0
        || post.get("episodes_count").and_then(|v| v.as_i64()).unwrap_or(0) > 0;
    let is_series = is_explicit_series
        || (raw_post_type == "animes" && fallback_cat != "movies")
        || (!is_explicit_movie && fallback_cat == "series")
        || has_seasons_field
        || has_explicit_season_or_episode_marker(&raw_title);

    let norm_type = if raw_post_type.is_empty() {
        if is_series { "tvshows" } else { "movies" }
    } else {
        raw_post_type.as_str()
    };
    let id = format!("mz_{norm_type}_{raw_id}");

    let rel_date = val_str(post.get("release_date"));
    let year = rel_date
        .chars()
        .take(4)
        .collect::<String>()
        .parse::<i32>()
        .ok()
        .filter(|&y| (1900..=2100).contains(&y))
        .unwrap_or(2025);

    let mut poster = String::new();
    let mut backdrop = String::new();
    if let Some(arr) = post.get("images").and_then(|v| v.as_array()) {
        if let Some(first) = arr.first() {
            poster = resolve_image_url(&val_str(first.get("poster")));
            backdrop = resolve_image_url(&val_str(first.get("backdrop")));
        }
    } else if let Some(obj) = post.get("images").filter(|v| v.is_object()) {
        poster = resolve_image_url(&val_str(obj.get("poster")));
        backdrop = resolve_image_url(&val_str(obj.get("backdrop")));
    }
    if poster.is_empty() {
        if let Some(first_g) = post
            .get("galleries")
            .and_then(|v| v.as_array())
            .and_then(|a| a.first())
            .and_then(|v| v.as_str())
        {
            let line = first_g.lines().next().unwrap_or("").trim();
            if !line.is_empty() {
                poster = if line.starts_with("http") {
                    line.to_string()
                } else {
                    format!("https://image.tmdb.org/t/p/w500{line}")
                };
            }
        }
    }

    let rating = post
        .get("rating")
        .or_else(|| post.get("community_rating"))
        .and_then(|v| v.as_f64())
        .filter(|r| r.is_finite() && *r > 0.0)
        .unwrap_or(7.5);
    let runtime = post
        .get("runtime")
        .and_then(|v| v.as_f64())
        .map(|r| (r as i32).max(1))
        .unwrap_or(95);

    let mut genres = Vec::new();
    if let Some(arr) = post
        .get("genres")
        .or_else(|| post.get("categories"))
        .and_then(|v| v.as_array())
    {
        for elem in arr {
            let g_name = if elem.is_object() {
                let n = val_str(elem.get("name"));
                if n.is_empty() { val_str(elem.get("title")) } else { n }
            } else {
                elem.as_str().unwrap_or("").trim().to_string()
            };
            let clean = sanitize_provider_text(&g_name, "");
            if !clean.is_empty() && !genres.contains(&clean) {
                genres.push(clean);
            }
        }
    }
    if genres.is_empty() {
        genres.push(if is_series { "Serie".into() } else { "Cine".into() });
    }

    let mut sections = HashSet::new();
    match fallback_cat {
        "series" => {
            sections.insert(if is_series { "SERIES" } else { "MOVIES" }.to_string());
        }
        "anime" => {
            sections.insert("ANIME".to_string());
        }
        "kids" => {
            sections.insert("KIDS".to_string());
        }
        "novelas" => {
            sections.insert("NOVELAS".to_string());
        }
        "featured" => {
            sections.insert("FEATURED".to_string());
            sections.insert(if is_series { "SERIES" } else { "MOVIES" }.to_string());
        }
        _ => {
            sections.insert(if is_series { "SERIES" } else { "MOVIES" }.to_string());
        }
    }
    if raw_post_type == "novels" || raw_post_type == "novela" {
        sections.insert("NOVELAS".to_string());
    }

    let kind = if fallback_cat == "anime" || raw_post_type == "animes" {
        "ANIME"
    } else if fallback_cat == "kids" {
        "KIDS"
    } else if fallback_cat == "novelas" || raw_post_type == "novels" || raw_post_type == "novela" {
        "NOVELA"
    } else if is_series {
        "SERIES"
    } else {
        "MOVIE"
    }
    .to_string();

    let synopsis = {
        let s = val_str(post.get("overview"));
        if s.is_empty() { "Disponible en Mi TV +.".into() } else { s }
    };

    Some(ensure_consistent_media_classification(MediaItem {
        id,
        title,
        year,
        rating,
        duration_minutes: runtime,
        kind,
        sections: sections.into_iter().collect(),
        rail_name: fallback_row.to_string(),
        genres,
        director: "Mi TV +".into(),
        cast: Vec::new(),
        synopsis,
        poster_url: poster.clone(),
        backdrop_url: if backdrop.is_empty() { poster } else { backdrop },
        stream_url: String::new(),
        seasons: Vec::new(),
        is_2026_release: year >= 2026,
        portal_type: if is_series { "teleplay" } else { "movie" }.to_string(),
        is_portal: false,
        is_movie_zone: true,
        alias: String::new(),
    }))
}
