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

    pub fn register_stream(&self, url: &str, headers: &HashMap<String, String>) -> (String, String) {
        let sid = uuid::Uuid::new_v4().simple().to_string();
        let entry = StreamEntry {
            url: url.trim().to_string(),
            headers: headers.clone(),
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
        let (sid, _) = self.register_stream(sub_url, headers);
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
}

fn cors_headers(builder: axum::http::response::Builder) -> axum::http::response::Builder {
    builder
        .header("Access-Control-Allow-Origin", "*")
        .header("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS")
        .header("Access-Control-Allow-Headers", "*")
        .header("Access-Control-Expose-Headers", "Content-Length, Content-Range, Accept-Ranges, Content-Type")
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
    forward_request(&proxy, &sid, &entry.url, &entry.headers, method, &req_headers, false).await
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
    let target_url = match q.u {
        Some(u) if !u.trim().is_empty() => u,
        _ => match proxy.get_stream(&sid) {
            Some(e) => e.url,
            None => {
                return cors_headers(Response::builder().status(StatusCode::BAD_REQUEST))
                    .body(Body::from("Missing target url"))
                    .unwrap();
            }
        },
    };
    let headers = proxy
        .get_stream(&sid)
        .map(|e| e.headers)
        .unwrap_or_default();
    let convert_vtt = q.vtt.as_deref() == Some("1");
    forward_request(&proxy, &sid, &target_url, &headers, method, &req_headers, convert_vtt).await
}

async fn forward_request(
    proxy: &StreamProxy,
    sid: &str,
    target_url: &str,
    stream_headers: &HashMap<String, String>,
    method: Method,
    req_headers: &HeaderMap,
    convert_vtt: bool,
) -> Response {
    let req_method = if method == Method::HEAD {
        reqwest::Method::HEAD
    } else {
        reqwest::Method::GET
    };
    let mut builder = proxy.client.request(req_method, target_url);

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

    if let Some(range) = req_headers.get("range").and_then(|v| v.to_str().ok()) {
        builder = builder.header("Range", range);
    }

    let resp = match builder.send().await {
        Ok(r) => r,
        Err(e) => {
            return cors_headers(Response::builder().status(StatusCode::BAD_GATEWAY))
                .body(Body::from(format!("Upstream error: {e}")))
                .unwrap();
        }
    };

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

    let path_lower = final_url
        .split('?')
        .next()
        .unwrap_or("")
        .to_lowercase();
    let is_m3u8 = ctype.contains("mpegurl") || path_lower.ends_with(".m3u8");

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
        return cors_headers(
            Response::builder()
                .status(status)
                .header("Content-Type", if ctype.is_empty() { "text/plain" } else { &ctype }),
        )
        .body(Body::from(text))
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
                if path_lower.ends_with(".mp4")
                    && (raw_ct.is_empty()
                        || raw_ct.contains("octet-stream")
                        || raw_ct.contains("unknown"))
                {
                    out = out.header("Content-Type", "video/mp4");
                    has_content_type = true;
                    continue;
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
        if path_lower.ends_with(".mp4") {
            out = out.header("Content-Type", "video/mp4");
        } else if path_lower.ends_with(".webm") {
            out = out.header("Content-Type", "video/webm");
        }
    }
    if resp.headers().get("accept-ranges").is_none() && (path_lower.ends_with(".mp4") || ctype.contains("mp4")) {
        out = out.header("Accept-Ranges", "bytes");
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
            b.join(raw.trim()).map(|u| u.to_string()).unwrap_or_else(|_| raw.trim().to_string())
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
