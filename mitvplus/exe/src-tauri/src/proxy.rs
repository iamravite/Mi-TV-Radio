use crate::dnsx::DnsXResolver;
use axum::body::Body;
use axum::extract::{Path, Query, State};
use axum::http::{HeaderMap, HeaderName, HeaderValue, Method, StatusCode};
use axum::response::Response;
use axum::routing::{any, get};
use axum::Router;
use regex::Regex;
use reqwest::Client;
use serde::Deserialize;
use std::collections::{HashMap, VecDeque};
use std::sync::{Arc, OnceLock, RwLock};
use url::Url;

#[derive(Debug, Clone)]
pub struct StreamEntry {
    pub url: String,
    pub headers: HashMap<String, String>,
    pub mime_type: String,
}

#[derive(Clone)]
pub struct StreamProxy {
    port: u16,
    client: Client,
    streams: Arc<RwLock<HashMap<String, StreamEntry>>>,
    order: Arc<RwLock<VecDeque<String>>>,
}

#[derive(Deserialize)]
struct ProxyQuery {
    sid: Option<String>,
    u: Option<String>,
    vtt: Option<String>,
}

#[derive(Deserialize)]
struct ImageQuery {
    u: Option<String>,
}

impl StreamProxy {
    pub async fn start(dns: Arc<DnsXResolver>) -> Result<Arc<Self>, String> {
        let client = dns.build_streaming_client();
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .map_err(|e| format!("No se pudo abrir proxy local: {e}"))?;
        let port = listener
            .local_addr()
            .map_err(|e| format!("Error local_addr proxy: {e}"))?
            .port();

        let proxy = Arc::new(Self {
            port,
            client,
            streams: Arc::new(RwLock::new(HashMap::new())),
            order: Arc::new(RwLock::new(VecDeque::new())),
        });

        let app = Router::new()
            .route("/play/{sid}", any(handle_play))
            .route("/proxy", any(handle_proxy))
            .route("/img", any(handle_image))
            .route("/health", get(|| async { "ok" }))
            .with_state(Arc::clone(&proxy));

        tokio::spawn(async move {
            let _ = axum::serve(listener, app).await;
        });

        Ok(proxy)
    }

    pub fn base_url(&self) -> String {
        format!("http://127.0.0.1:{}", self.port)
    }

    pub fn register_stream(
        &self,
        url: &str,
        headers: &HashMap<String, String>,
        mime_type: &str,
    ) -> (String, String) {
        let sid = uuid::Uuid::new_v4().simple().to_string();
        let entry = StreamEntry {
            url: url.trim().to_string(),
            headers: headers.clone(),
            mime_type: mime_type.trim().to_lowercase(),
        };
        if let (Ok(mut map), Ok(mut ord)) = (self.streams.write(), self.order.write()) {
            map.insert(sid.clone(), entry);
            ord.push_back(sid.clone());
            while ord.len() > 512 {
                if let Some(old) = ord.pop_front() {
                    map.remove(&old);
                }
            }
        }
        let proxy_url = format!("{}/play/{sid}", self.base_url());
        (sid, proxy_url)
    }

    pub fn register_subtitle_url(
        &self,
        sub_url: &str,
        headers: &HashMap<String, String>,
    ) -> String {
        let (sid, _) = self.register_stream(sub_url, headers, "text/vtt");
        format!(
            "{}/proxy?sid={}&u={}&vtt=1",
            self.base_url(),
            urlencoding::encode(&sid),
            urlencoding::encode(sub_url)
        )
    }

    fn get_stream(&self, sid: &str) -> Option<StreamEntry> {
        self.streams.read().ok()?.get(sid).cloned()
    }

    pub async fn prewarm_stream_socket(
        &self,
        dns: &DnsXResolver,
        url_str: &str,
        headers: &HashMap<String, String>,
    ) {
        let clean = url_str.trim();
        if !clean.starts_with("http://") && !clean.starts_with("https://") {
            return;
        }
        if let Ok(parsed) = Url::parse(clean) {
            if let Some(host) = parsed.host_str() {
                dns.prewarm_host(host).await;
            }
        }
        let range = if clean.to_lowercase().contains(".m3u8") {
            None
        } else {
            Some("bytes=0-32767")
        };
        let mut active_url = clean.to_string();
        let req = tokio::time::timeout(
            std::time::Duration::from_millis(2400),
            send_upstream_once(&self.client, reqwest::Method::GET, &active_url, headers, range),
        )
        .await;
        let ok = match req {
            Ok(Ok(resp)) if resp.status().is_success() => true,
            _ => false,
        };
        if !ok {
            if let Some(alt) = flip_http_scheme(&active_url) {
                active_url = alt;
                let _ = tokio::time::timeout(
                    std::time::Duration::from_millis(2200),
                    send_upstream_once(&self.client, reqwest::Method::GET, &active_url, headers, range),
                )
                .await;
            }
        }
    }
}

fn cors_headers(builder: axum::http::response::Builder) -> axum::http::response::Builder {
    builder
        .header("Access-Control-Allow-Origin", "*")
        .header("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS")
        .header("Access-Control-Allow-Headers", "*")
        .header(
            "Access-Control-Expose-Headers",
            "Content-Length, Content-Range, Accept-Ranges, Content-Type",
        )
}

fn flip_http_scheme(url: &str) -> Option<String> {
    if let Some(rest) = url.strip_prefix("https://") {
        Some(format!("http://{rest}"))
    } else if let Some(rest) = url.strip_prefix("http://") {
        Some(format!("https://{rest}"))
    } else {
        None
    }
}

async fn send_upstream_once(
    client: &Client,
    method: reqwest::Method,
    target_url: &str,
    stream_headers: &HashMap<String, String>,
    range: Option<&str>,
) -> Result<reqwest::Response, reqwest::Error> {
    let mut builder = client.request(method, target_url);
    let mut has_ua = false;
    let mut has_accept = false;
    for (k, v) in stream_headers {
        if k.eq_ignore_ascii_case("user-agent") {
            has_ua = true;
        }
        if k.eq_ignore_ascii_case("accept") {
            has_accept = true;
        }
        builder = builder.header(k.as_str(), v.as_str());
    }
    if !has_ua {
        builder = builder.header("User-Agent", "Mozilla/5.0");
    }
    if !has_accept {
        builder = builder.header("Accept", "*/*");
    }
    if let Some(r) = range {
        builder = builder.header("Range", r);
    }
    builder.send().await
}

async fn handle_play(
    State(proxy): State<Arc<StreamProxy>>,
    Path(sid): Path<String>,
    method: Method,
    req_headers: HeaderMap,
) -> Response {
    if method == Method::OPTIONS {
        return cors_headers(Response::builder().status(StatusCode::NO_CONTENT))
            .body(Body::empty())
            .unwrap();
    }
    let Some(entry) = proxy.get_stream(&sid) else {
        return cors_headers(Response::builder().status(StatusCode::NOT_FOUND))
            .body(Body::from("Stream session not found"))
            .unwrap();
    };
    forward_request(
        &proxy,
        &sid,
        &entry.url,
        &entry.headers,
        &entry.mime_type,
        method,
        &req_headers,
        false,
    )
    .await
}

async fn handle_proxy(
    State(proxy): State<Arc<StreamProxy>>,
    Query(q): Query<ProxyQuery>,
    method: Method,
    req_headers: HeaderMap,
) -> Response {
    if method == Method::OPTIONS {
        return cors_headers(Response::builder().status(StatusCode::NO_CONTENT))
            .body(Body::empty())
            .unwrap();
    }
    let sid = q.sid.unwrap_or_default();
    let entry = proxy.get_stream(&sid);
    let target_url = match q.u {
        Some(u) if !u.trim().is_empty() => u,
        _ => match &entry {
            Some(e) => e.url.clone(),
            None => {
                return cors_headers(Response::builder().status(StatusCode::BAD_REQUEST))
                    .body(Body::from("Missing target url"))
                    .unwrap();
            }
        },
    };
    let headers = entry.as_ref().map(|e| e.headers.clone()).unwrap_or_default();
    let expected_mime = entry
        .as_ref()
        .map(|e| e.mime_type.as_str())
        .unwrap_or("");
    let convert_vtt = q.vtt.as_deref() == Some("1");
    forward_request(
        &proxy,
        &sid,
        &target_url,
        &headers,
        expected_mime,
        method,
        &req_headers,
        convert_vtt,
    )
    .await
}

async fn handle_image(
    State(proxy): State<Arc<StreamProxy>>,
    Query(q): Query<ImageQuery>,
    method: Method,
) -> Response {
    if method == Method::OPTIONS {
        return cors_headers(Response::builder().status(StatusCode::NO_CONTENT))
            .body(Body::empty())
            .unwrap();
    }
    let raw = q.u.unwrap_or_default().trim().to_string();
    if !raw.starts_with("http://") && !raw.starts_with("https://") {
        return cors_headers(Response::builder().status(StatusCode::BAD_REQUEST))
            .body(Body::from("Invalid image URL"))
            .unwrap();
    }
    let target = if crate::poster_rescue::is_known_dead_url(&raw) {
        crate::poster_rescue::rewrite_to_active_magis_origin(&raw).unwrap_or(raw)
    } else {
        raw
    };

    let mut headers = HashMap::new();
    headers.insert(
        "User-Agent".into(),
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36".into(),
    );
    headers.insert("Accept".into(), "image/avif,image/webp,image/*,*/*".into());

    let req_method = if method == Method::HEAD {
        reqwest::Method::HEAD
    } else {
        reqwest::Method::GET
    };
    let mut resp = match send_upstream_once(&proxy.client, req_method.clone(), &target, &headers, None).await {
        Ok(r) if r.status().is_success() => r,
        _ => {
            if let Some(alt) = flip_http_scheme(&target) {
                match send_upstream_once(&proxy.client, req_method, &alt, &headers, None).await {
                    Ok(r2) if r2.status().is_success() => r2,
                    _ => {
                        return cors_headers(Response::builder().status(StatusCode::BAD_GATEWAY))
                            .body(Body::from("Image fetch failed"))
                            .unwrap();
                    }
                }
            } else {
                return cors_headers(Response::builder().status(StatusCode::BAD_GATEWAY))
                    .body(Body::from("Image fetch failed"))
                    .unwrap();
            }
        }
    };

    let ctype = resp
        .headers()
        .get("content-type")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("")
        .trim()
        .to_lowercase();
    if ctype.contains("text/html") || ctype.contains("application/json") || ctype.contains("text/plain") {
        return cors_headers(Response::builder().status(StatusCode::BAD_GATEWAY))
            .body(Body::from("Upstream returned non-image payload"))
            .unwrap();
    }

    let final_ctype = if ctype.starts_with("image/") {
        ctype.as_str()
    } else {
        "image/jpeg"
    };
    let mut out = cors_headers(
        Response::builder()
            .status(StatusCode::OK)
            .header("Content-Type", final_ctype)
            .header("Cache-Control", "public, max-age=86400"),
    );
    if let Some(cl) = resp.headers().get("content-length") {
        if let Ok(hv) = HeaderValue::from_bytes(cl.as_bytes()) {
            out = out.header("Content-Length", hv);
        }
    }
    if method == Method::HEAD {
        let _ = std::mem::take(&mut resp);
        return out.body(Body::empty()).unwrap();
    }
    out.body(Body::from_stream(resp.bytes_stream())).unwrap()
}

async fn forward_request(
    proxy: &StreamProxy,
    sid: &str,
    target_url: &str,
    stream_headers: &HashMap<String, String>,
    expected_mime: &str,
    method: Method,
    req_headers: &HeaderMap,
    convert_vtt: bool,
) -> Response {
    let range = req_headers.get("range").and_then(|v| v.to_str().ok());
    let req_method = if method == Method::HEAD {
        reqwest::Method::HEAD
    } else {
        reqwest::Method::GET
    };

    let mut active_url = target_url.to_string();
    let mut resp = match send_upstream_once(&proxy.client, req_method.clone(), &active_url, stream_headers, range).await {
        Ok(r) => r,
        Err(first_err) => {
            if let Some(alt_url) = flip_http_scheme(&active_url) {
                match send_upstream_once(&proxy.client, req_method.clone(), &alt_url, stream_headers, range).await {
                    Ok(r2) => {
                        active_url = alt_url;
                        r2
                    }
                    Err(e2) => {
                        return cors_headers(Response::builder().status(StatusCode::BAD_GATEWAY))
                            .body(Body::from(format!("Upstream error: {first_err} / {e2}")))
                            .unwrap();
                    }
                }
            } else {
                return cors_headers(Response::builder().status(StatusCode::BAD_GATEWAY))
                    .body(Body::from(format!("Upstream error: {first_err}")))
                    .unwrap();
            }
        }
    };

    if matches!(resp.status().as_u16(), 403 | 451 | 520..=526) {
        if let Some(alt_url) = flip_http_scheme(&active_url) {
            if let Ok(r2) = send_upstream_once(&proxy.client, req_method.clone(), &alt_url, stream_headers, range).await {
                if r2.status().is_success() {
                    active_url = alt_url;
                    resp = r2;
                }
            }
        }
    }

    // Some VOD edges reject HEAD with 405/501; fall back to minimal ranged GET
    if method == Method::HEAD && matches!(resp.status().as_u16(), 405 | 501) {
        if let Ok(r2) = send_upstream_once(
            &proxy.client,
            reqwest::Method::GET,
            &active_url,
            stream_headers,
            Some(range.unwrap_or("bytes=0-0")),
        )
        .await
        {
            resp = r2;
        }
    }

    if !resp.status().is_success() {
        let code = resp.status().as_u16();
        return cors_headers(Response::builder().status(StatusCode::BAD_GATEWAY))
            .body(Body::from(format!("Upstream HTTP {code}")))
            .unwrap();
    }

    let status_u16 = resp.status().as_u16();
    let status = StatusCode::from_u16(status_u16).unwrap_or(StatusCode::OK);
    let final_url = resp.url().to_string();

    let ctype = resp
        .headers()
        .get("content-type")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("")
        .to_lowercase();

    if convert_vtt {
        let bytes = resp.bytes().await.unwrap_or_default();
        let vtt_text = to_webvtt(&String::from_utf8_lossy(&bytes));
        return cors_headers(
            Response::builder()
                .status(StatusCode::OK)
                .header("Content-Type", "text/vtt; charset=utf-8")
                .header("Cache-Control", "no-store"),
        )
        .body(Body::from(vtt_text))
        .unwrap();
    }

    let req_path_lower = target_url
        .split('?')
        .next()
        .unwrap_or("")
        .to_lowercase();
    let path_lower = final_url
        .split('?')
        .next()
        .unwrap_or("")
        .to_lowercase();
    let is_m3u8 = ctype.contains("mpegurl")
        || path_lower.ends_with(".m3u8")
        || req_path_lower.ends_with(".m3u8")
        || expected_mime.contains("mpegurl");

    if is_m3u8 && method != Method::HEAD {
        let text = resp.text().await.unwrap_or_default();
        if text.trim_start().starts_with("#EXTM3U") {
            let rewritten = rewrite_m3u8(&text, &final_url, sid, &proxy.base_url());
            return cors_headers(
                Response::builder()
                    .status(status)
                    .header("Content-Type", "application/vnd.apple.mpegurl; charset=utf-8")
                    .header("Cache-Control", "no-store"),
            )
            .body(Body::from(rewritten))
            .unwrap();
        }
        return cors_headers(Response::builder().status(StatusCode::BAD_GATEWAY))
            .body(Body::from("Invalid M3U8 playlist payload"))
            .unwrap();
    }

    let is_ts = path_lower.ends_with(".ts")
        || req_path_lower.ends_with(".ts")
        || expected_mime == "video/mp2t";
    let is_mp4 = path_lower.ends_with(".mp4")
        || req_path_lower.ends_with(".mp4")
        || expected_mime == "video/mp4"
        || ctype.contains("mp4");
    let is_webm = path_lower.ends_with(".webm")
        || req_path_lower.ends_with(".webm")
        || expected_mime == "video/webm"
        || ctype.contains("webm");

    // Reject HTML/JSON/text error pages masked under 200 OK instead of feeding them to <video>
    if !is_m3u8
        && !ctype.is_empty()
        && (ctype.contains("text/html")
            || ctype.contains("application/json")
            || ctype.contains("application/xml")
            || ctype.starts_with("text/plain"))
    {
        return cors_headers(Response::builder().status(StatusCode::BAD_GATEWAY))
            .body(Body::from(format!("Invalid media content-type: {ctype}")))
            .unwrap();
    }

    let mut out = cors_headers(Response::builder().status(status));
    let mut has_content_type = false;
    for header_name in [
        "content-type",
        "content-length",
        "content-range",
        "accept-ranges",
        "cache-control",
    ] {
        if let Some(val) = resp.headers().get(header_name) {
            if header_name == "content-type" {
                let raw_ct = val.to_str().unwrap_or("").trim().to_lowercase();
                let generic_ct = raw_ct.is_empty()
                    || raw_ct.contains("octet-stream")
                    || raw_ct.contains("binary")
                    || raw_ct.contains("unknown");
                if generic_ct {
                    if is_mp4 {
                        out = out.header("Content-Type", "video/mp4");
                        has_content_type = true;
                        continue;
                    } else if is_ts {
                        out = out.header("Content-Type", "video/mp2t");
                        has_content_type = true;
                        continue;
                    } else if is_webm {
                        out = out.header("Content-Type", "video/webm");
                        has_content_type = true;
                        continue;
                    }
                }
                has_content_type = true;
            }
            if let (Ok(hn), Ok(hv)) = (
                HeaderName::from_bytes(header_name.as_bytes()),
                HeaderValue::from_bytes(val.as_bytes()),
            ) {
                out = out.header(hn, hv);
            }
        }
    }
    if !has_content_type {
        if is_mp4 {
            out = out.header("Content-Type", "video/mp4");
        } else if is_ts {
            out = out.header("Content-Type", "video/mp2t");
        } else if is_webm {
            out = out.header("Content-Type", "video/webm");
        }
    }
    if resp.headers().get("accept-ranges").is_none() && (is_mp4 || is_webm) {
        out = out.header("Accept-Ranges", "bytes");
    }

    if method == Method::HEAD {
        return out.body(Body::empty()).unwrap();
    }
    let stream = resp.bytes_stream();
    out.body(Body::from_stream(stream)).unwrap()
}

fn rewrite_m3u8(body: &str, base_url_str: &str, sid: &str, proxy_base: &str) -> String {
    static URI_ATTR_RE: OnceLock<Regex> = OnceLock::new();
    let uri_re = URI_ATTR_RE.get_or_init(|| Regex::new(r#"URI="([^"]+)""#).unwrap());
    let base = Url::parse(base_url_str).ok();

    let make_proxied = |raw: &str| -> String {
        let abs = if let Some(b) = &base {
            b.join(raw.trim())
                .map(|u| u.to_string())
                .unwrap_or_else(|_| raw.trim().to_string())
        } else {
            raw.trim().to_string()
        };
        format!(
            "{proxy_base}/proxy?sid={}&u={}",
            urlencoding::encode(sid),
            urlencoding::encode(&abs)
        )
    };

    let mut out = String::with_capacity(body.len() + 512);
    for line in body.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            out.push('\n');
            continue;
        }
        if trimmed.starts_with('#') {
            let replaced = uri_re.replace_all(trimmed, |caps: &regex::Captures| {
                let raw_uri = &caps[1];
                format!(r#"URI="{}""#, make_proxied(raw_uri))
            });
            out.push_str(&replaced);
            out.push('\n');
        } else {
            out.push_str(&make_proxied(trimmed));
            out.push('\n');
        }
    }
    out
}

fn to_webvtt(raw: &str) -> String {
    static SRT_TIME_RE: OnceLock<Regex> = OnceLock::new();
    let clean = raw.trim_start_matches('\u{feff}').replace("\r\n", "\n");
    if clean.trim_start().starts_with("WEBVTT") {
        return clean;
    }
    let ts_re = SRT_TIME_RE.get_or_init(|| Regex::new(r"(\d{2}:\d{2}:\d{2}),(\d{3})").unwrap());
    let converted = ts_re.replace_all(&clean, "$1.$2");
    format!("WEBVTT\n\n{converted}")
}
