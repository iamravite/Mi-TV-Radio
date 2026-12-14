use crate::models::{
    clean_vod_program_title, ensure_consistent_media_classification,
    has_explicit_season_or_episode_marker, infer_channel_category, is_prohibited_adult_entry,
    normalize_catalog_items, sanitize_provider_text, LiveCategoryInfo, LiveChannel, M3uAddonSource,
    MediaItem,
};
use crate::storage::AppStorage;
use regex::Regex;
use serde_json::Value;
use std::collections::HashSet;
use std::sync::OnceLock;

pub fn default_live_categories() -> Vec<LiveCategoryInfo> {
    let entries = [
        ("76182", "Todos", "ba397e42-b664-11ed-8c55-768dd7bc60d3", false, false),
        ("76206", "Deportes", "dc520f12-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("directv_espn_live", "DirecTV / ESPN", "", true, false),
        ("87034", "Canales abiertos", "77EA75EF523AB44B01D707781892485E", false, false),
        ("76205", "Cine y Series", "db7b71dc-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("77970", "Más popular", "78C5EC9959371B7FEFE6E14AF48A1904", false, false),
        ("77690", "Venezuela", "235F792997A0A714FCD96778BCF05172", false, false),
        ("76188", "Colombia", "d463893e-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76190", "Ecuador", "d66e9124-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76207", "Chile", "dd9600fe-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76197", "México", "d908f618-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76187", "Perú", "d425d4d6-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76202", "Bolivia", "daa53324-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76201", "Uruguay", "da865fe4-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("77688", "Paraguay", "CE922BD5FE46DFBDE587348E82E4F239", false, false),
        ("77689", "Panamá", "313CC1DF490076FB3F72EA0086645764", false, false),
        ("77988", "Puerto Rico", "E07E20F2A12DB9436DCCB6F3B9B5024B", false, false),
        ("76191", "España", "d6962ea0-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("77691", "Costa Rica", "30CBEC64059510DC85E03A61AEEE431A", false, false),
        ("76194", "Estados Unidos", "d862ef98-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("79127", "Centroamérica", "427FC371C2D4A520799642758D171591", false, false),
        ("79134", "Honduras", "983EFE77932E9378816362F80E7DD93E", false, false),
        ("79145", "El Salvador", "5AA6C7CDB005B41F1E13BE66088FB351", false, false),
        ("79147", "República Dominicana", "EDB4CA7F458A2553ACBE9A607DD02934", false, false),
        ("76193", "Noticias", "d8332ccc-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("77977", "Full HD", "C4088392E9152F9E5C7D1671005951A2", false, false),
        ("76204", "HD+(265)", "db2f3830-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76198", "PlayBack", "d9fc1c26-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76186", "NFL PASS", "d3d9d2ca-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76184", "NBA PASS", "d36df230-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76195", "MLB PASS", "d881fb4a-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76196", "Cultura", "d89d00a2-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76183", "Música", "d314839e-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("79146", "Infantil", "64334F25B2394B11A1FF1B060D6B377C", false, false),
        ("79148", "Religioso", "E75C698363490CE8F2441F43FB96E752", false, false),
        ("76192", "Desde Internet", "d69d9f50-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76200", "EVENTOS PPV", "da7619a4-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("76189", "24/7", "d51b21ac-b664-11ed-8b54-768dd7bc60d3", false, false),
        ("addons", "Canales adicionales", "", false, true),
    ];
    entries
        .into_iter()
        .map(|(id, name, code, is_de, is_addon)| LiveCategoryInfo {
            id: id.into(),
            name: name.into(),
            code: code.into(),
            is_directv_espn: is_de,
            is_addon,
        })
        .collect()
}

pub fn curated_directv_espn_channels() -> Vec<LiveChannel> {
    let list = [
        ("deportes_dsports", 601, "DSports / DirecTV Sports", "https://upload.wikimedia.org/wikipedia/commons/thumb/c/ca/DirecTV_Sports_Latin_America_%282018%29.png/960px-DirecTV_Sports_Latin_America_%282018%29.png", "tvplus:directvsports", "cyx_DDF490BFAF3D882ACE33C", true),
        ("deportes_dsports2", 602, "DSports 2", "https://upload.wikimedia.org/wikipedia/commons/thumb/1/10/DIRECTV_Sports_2_Latin_America_%282018%29.svg/960px-DIRECTV_Sports_2_Latin_America_%282018%29.svg.png", "tvplus:directvsports2", "cyx_61366620180839483689757919", true),
        ("deportes_dsports_plus", 603, "DSports +", "https://upload.wikimedia.org/wikipedia/commons/thumb/0/07/DIRECTV_Sports%2B_Latin_America_%282018%29.png/960px-DIRECTV_Sports%2B_Latin_America_%282018%29.png", "tvplus:directvsportsplus", "cyx_DDF490BFAF3D882ACE33C", true),
        ("deportes_ondirectv", 604, "ON DIRECTV HD", "https://upload.wikimedia.org/wikipedia/commons/thumb/c/ca/DirecTV_Sports_Latin_America_%282018%29.png/960px-DirecTV_Sports_Latin_America_%282018%29.png", "portal:cyx_61366620180839483689757919", "cyx_61366620180839483689757919", false),
        ("deportes_espn1", 605, "ESPN", "https://upload.wikimedia.org/wikipedia/commons/thumb/2/2f/ESPN_wordmark.svg/960px-ESPN_wordmark.svg.png", "tvplus:espn", "ST☆R+HD_cyx", true),
        ("deportes_espn2", 606, "ESPN 2", "https://upload.wikimedia.org/wikipedia/commons/thumb/b/bf/ESPN2_logo.svg/960px-ESPN2_logo.svg.png", "tvplus:espn2", "ST☆R+ 2 HD_cyx", true),
        ("deportes_espn3", 607, "ESPN 3", "https://upload.wikimedia.org/wikipedia/commons/thumb/b/be/ESPN3_logo.svg/960px-ESPN3_logo.svg.png", "tvplus:espn3", "ST☆R+ 3 HD_cyx", true),
        ("deportes_espn4", 608, "ESPN 4", "https://upload.wikimedia.org/wikipedia/commons/thumb/7/78/ESPN_4_logo.svg/960px-ESPN_4_logo.svg.png", "tvplus:espn4", "ST☆R+ 4 HD_cyx", true),
        ("deportes_espn5", 609, "ESPN 5", "", "tvplus:espn5", "ST☆R+HD_cyx", true),
        ("deportes_espn6", 610, "ESPN 6", "", "tvplus:espn6", "ST☆R+ 2 HD_cyx", true),
        ("deportes_espn7", 611, "ESPN 7", "", "tvplus:espn7", "ST☆R+ 3 HD_cyx", true),
        ("deportes_espn_premium", 612, "ESPN Premium", "", "tvplus:espnpremiumlat", "ST☆R+HD_cyx", true),
        ("deportes_espn_mx", 613, "ESPN México", "", "tvplus:espnmexico", "ST☆R+HD_cyx", true),
        ("deportes_espn2_mx", 614, "ESPN 2 México", "", "tvplus:espn2mexico", "ST☆R+ 2 HD_cyx", true),
        ("deportes_espn3_mx", 615, "ESPN 3 México", "", "tvplus:espn3mexico", "ST☆R+ 3 HD_cyx", true),
        ("deportes_tycsports", 618, "TyC Sports", "", "tvplus:tycsports", "", true),
        ("deportes_tudn", 619, "TUDN", "", "tvplus:tudn", "", true),
        ("deportes_skysports", 620, "Sky Sports La Liga", "", "tvplus:skysportslaliga", "", true),
        ("deportes_movistar_cl", 621, "Movistar Liga de Campeones", "", "tvplus:movistarligadecampeones", "", true),
        ("deportes_foxsports", 622, "Fox Sports", "", "tvplus:foxsports", "", true),
        ("deportes_liga1", 623, "Liga 1", "", "tvplus:liga1", "", true),
        ("deportes_liga1max", 624, "Liga 1 Max", "", "tvplus:liga1max", "", true),
        ("deportes_aztecadeportes", 625, "Azteca Deportes", "", "tvplus:aztecadeportes", "", true),
        ("deportes_beinxtra", 626, "beIN Sports Xtra", "", "tvplus:beinsportsxtra", "", true),
    ];
    list.into_iter()
        .map(|(id, num, name, logo, stream, code, tv_plus)| LiveChannel {
            id: id.into(),
            number: num,
            name: name.into(),
            category: "DirecTV / ESPN".into(),
            logo_url: logo.into(),
            stream_url: stream.into(),
            is_247: false,
            source_id: "directv_espn".into(),
            channel_code: code.into(),
            is_portal: !code.is_empty(),
            is_tv_plus: tv_plus,
        })
        .collect()
}

pub fn curated_extra_featured_channels() -> Vec<LiveChannel> {
    vec![
        LiveChannel {
            id: "featured_tv_marti".into(),
            number: 651,
            name: "TV Martí".into(),
            category: "Noticias".into(),
            logo_url: "https://static2.mytuner.mobi/media/tvos_radios/8easq9waeqpa.png".into(),
            stream_url: "https://ocb-ingest.akamaized.net/hls/live/2037032-b/tvmc01/playlist.m3u8".into(),
            is_247: false,
            source_id: "featured_extra".into(),
            channel_code: String::new(),
            is_portal: false,
            is_tv_plus: false,
        },
        LiveChannel {
            id: "featured_revry_latinx".into(),
            number: 652,
            name: "Revry Latinx".into(),
            category: "Entretenimiento".into(),
            logo_url: "https://images.plex.tv/photo?size=large-1920&scale=1&url=https%3A%2F%2Fprovider-static.plex.tv%2Fepg%2Fcms%2Fproduction%2F4a423ae5-506e-4a10-b148-1f5dc2787db4%2FRevryLatinX_Logo_Plex_1500x1000_dark-backgrounds_-_Joshua_Pettway-Hinton.png".into(),
            stream_url: "https://f731ead539e447dfa2866e8f589da1ed.mediatailor.us-west-2.amazonaws.com/v1/master/ba62fe743df0fe93366eba3a257d792884136c7f/LINEAR-142-REVRYLATINX-24i/mt/24i/142/hls/master/playlist.m3u8".into(),
            is_247: false,
            source_id: "featured_extra".into(),
            channel_code: String::new(),
            is_portal: false,
            is_tv_plus: false,
        },
    ]
}

pub fn preset_m3u_sources() -> Vec<M3uAddonSource> {
    let defs = [
        ("directv_espn", "DirecTV Sports y ESPN (Dinámico)", "DSports 1/2/+, ON DIRECTV, ESPN 1-7, ESPN Premium, ESPN México, TyC, TUDN y Sky Sports", "curated://directv_espn", 24),
        ("es_tdt", "España - Canales Nacionales y TDT", "La 1, La 2, Antena 3, Telecinco, laSexta y autonómicas", "https://iptv-org.github.io/iptv/countries/es.m3u", 0),
        ("co_nat", "Colombia - Canales Nacionales", "Caracol, RCN, Señal Colombia, Teleantioquia y regionales", "https://iptv-org.github.io/iptv/countries/co.m3u", 0),
        ("mx_nat", "México - Televisión Abierta y Cable", "Las Estrellas, Azteca 7, Azteca Uno, Canal 5, Imagen TV", "https://iptv-org.github.io/iptv/countries/mx.m3u", 0),
        ("ar_nat", "Argentina - Canales Nacionales", "Telefe, El Trece, TV Pública, América TV, El Nueve", "https://iptv-org.github.io/iptv/countries/ar.m3u", 0),
        ("cl_nat", "Chile - Televisión Nacional", "TVN, Mega, Chilevisión, Canal 13, La Red", "https://iptv-org.github.io/iptv/countries/cl.m3u", 0),
        ("pe_nat", "Perú - Canales Nacionales", "América TV, ATV, Latina Televisión, Panamericana, TV Perú", "https://iptv-org.github.io/iptv/countries/pe.m3u", 0),
        ("latam_spa", "Latinoamérica e Hispanoamérica", "800+ canales en español de toda América Latina y el Caribe", "https://iptv-org.github.io/iptv/languages/spa.m3u", 0),
        ("movies_iptv", "Cine y Películas 24/7", "Cine continuo, películas clásicas, acción, suspenso y comedia", "https://iptv-org.github.io/iptv/categories/movies.m3u", 0),
        ("series_iptv", "Series y Maratones 24/7", "Canales continuos de series de culto, sitcoms y drama", "https://iptv-org.github.io/iptv/categories/series.m3u", 0),
        ("sports_iptv", "Deportes Internacionales", "Fútbol, baloncesto, automovilismo y eventos deportivos", "https://iptv-org.github.io/iptv/categories/sports.m3u", 0),
        ("animation_iptv", "Animación y Caricaturas 24/7", "Canales continuos de animación infantil, caricaturas y anime", "https://iptv-org.github.io/iptv/categories/animation.m3u", 0),
        ("documentary_iptv", "Documentales y Ciencia", "Naturaleza, historia, ciencia, tecnología y cultura", "https://iptv-org.github.io/iptv/categories/documentary.m3u", 0),
        ("music_iptv", "Música y Conciertos", "Canales musicales, conciertos, pop, rock y urbano", "https://iptv-org.github.io/iptv/categories/music.m3u", 0),
    ];
    defs.into_iter()
        .map(|(id, name, desc, url, count)| M3uAddonSource {
            id: id.into(),
            name: name.into(),
            description: desc.into(),
            url: url.into(),
            channel_count: count,
            is_enabled: false,
            is_preset: true,
        })
        .collect()
}

pub fn parse_m3u_text(raw: &str, source_id: &str, start_num: i32) -> Vec<LiveChannel> {
    static LOGO_RE: OnceLock<Regex> = OnceLock::new();
    static GROUP_RE: OnceLock<Regex> = OnceLock::new();
    let logo_re = LOGO_RE.get_or_init(|| Regex::new(r#"tvg-logo="([^"]*)""#).unwrap());
    let group_re = GROUP_RE.get_or_init(|| Regex::new(r#"group-title="([^"]*)""#).unwrap());

    let mut out = Vec::new();
    let mut pending_name = String::new();
    let mut pending_logo = String::new();
    let mut pending_group = String::new();

    for raw_line in raw.lines() {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }
        if line.starts_with("#EXTINF") {
            pending_logo = logo_re
                .captures(line)
                .and_then(|c| c.get(1))
                .map(|m| m.as_str().trim().to_string())
                .unwrap_or_default();
            pending_group = group_re
                .captures(line)
                .and_then(|c| c.get(1))
                .map(|m| m.as_str().trim().to_string())
                .unwrap_or_default();
            pending_name = line
                .rsplit(',')
                .next()
                .map(|s| s.trim().to_string())
                .unwrap_or_default();
        } else if !line.starts_with('#')
            && (line.starts_with("http://") || line.starts_with("https://"))
        {
            let name = if pending_name.is_empty() {
                format!("Canal {}", out.len() + 1)
            } else {
                pending_name.clone()
            };
            if !is_prohibited_adult_entry(&[&name, &pending_group]) {
                let category = infer_channel_category(&name, &pending_group);
                let idx = out.len() as i32;
                out.push(LiveChannel {
                    id: format!("m3u_{}_{}", source_id, idx + 1),
                    number: start_num + idx,
                    name,
                    category,
                    logo_url: pending_logo.clone(),
                    stream_url: line.to_string(),
                    is_247: false,
                    source_id: source_id.to_string(),
                    channel_code: String::new(),
                    is_portal: false,
                    is_tv_plus: false,
                });
            }
            pending_name.clear();
            pending_logo.clear();
            pending_group.clear();
        }
    }
    out
}

pub fn load_portal_snapshot(storage: &AppStorage) -> Vec<MediaItem> {
    let Some(raw) = storage.read_resource_text("portal_snapshot.json") else {
        return Vec::new();
    };
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Vec::new();
    }
    let Ok(val) = serde_json::from_str::<Value>(trimmed) else {
        return Vec::new();
    };
    let arr = if let Some(a) = val.as_array() {
        a
    } else if let Some(a) = val.get("items").and_then(|v| v.as_array()) {
        a
    } else {
        return Vec::new();
    };

    let mut out = Vec::with_capacity(arr.len());
    for obj in arr {
        let id = obj.get("id").and_then(|v| v.as_str()).unwrap_or("").trim();
        let raw_title = obj.get("title").and_then(|v| v.as_str()).unwrap_or("").trim();
        if id.is_empty() || raw_title.is_empty() {
            continue;
        }
        let title = clean_vod_program_title(raw_title);
        let raw_cat = obj.get("category").and_then(|v| v.as_str()).unwrap_or("");
        let row_name = sanitize_provider_text(
            obj.get("row").and_then(|v| v.as_str()).unwrap_or(""),
            "Destacados",
        );
        let alias = obj.get("alias").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
        if is_prohibited_adult_entry(&[&title, &alias, raw_cat, &row_name]) {
            continue;
        }

        let mut sections = HashSet::new();
        for tok in raw_cat.to_lowercase().split(',') {
            match tok.trim() {
                "destacado" | "featured" => { sections.insert("FEATURED".to_string()); }
                "pelicula" | "película" | "movies" | "gratis" | "uhd" => { sections.insert("MOVIES".to_string()); }
                "serie" | "series" => { sections.insert("SERIES".to_string()); }
                "anime" => { sections.insert("ANIME".to_string()); }
                "infantil" | "kids" => { sections.insert("KIDS".to_string()); }
                "novela" | "novelas" => { sections.insert("NOVELAS".to_string()); }
                _ => {}
            }
        }
        if sections.is_empty() {
            sections.insert("MOVIES".to_string());
        }

        let raw_type = obj.get("type").and_then(|v| v.as_str()).unwrap_or("").trim();
        let raw_kind = obj.get("kind").and_then(|v| v.as_str()).unwrap_or("").trim();
        let portal_type = if !raw_type.is_empty() {
            raw_type.to_string()
        } else if has_explicit_season_or_episode_marker(raw_title)
            || raw_kind.to_lowercase().contains("serie")
            || sections.contains("SERIES")
            || sections.contains("NOVELAS")
        {
            "teleplay".into()
        } else {
            "movie".into()
        };

        let kind = if sections.contains("ANIME") {
            "ANIME"
        } else if sections.contains("KIDS") {
            "KIDS"
        } else if sections.contains("NOVELAS") {
            "NOVELA"
        } else if portal_type.eq_ignore_ascii_case("teleplay")
            || raw_kind.to_lowercase().contains("serie")
            || sections.contains("SERIES")
        {
            "SERIES"
        } else {
            "MOVIE"
        }
        .to_string();

        let year = obj
            .get("year")
            .and_then(|v| v.as_str())
            .and_then(|y| y.chars().take(4).collect::<String>().parse::<i32>().ok())
            .filter(|&y| (1900..=2100).contains(&y))
            .unwrap_or(2025);
        let rating = obj
            .get("score")
            .and_then(|v| v.as_str())
            .and_then(|s| s.parse::<f64>().ok())
            .map(|r| r.clamp(1.0, 10.0))
            .unwrap_or(7.5);
        let poster = obj.get("poster").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
        let landscape = obj.get("landscape").and_then(|v| v.as_str()).unwrap_or("").trim();
        let backdrop = {
            let b = obj.get("backdrop").and_then(|v| v.as_str()).unwrap_or("").trim();
            if !b.is_empty() {
                b.to_string()
            } else if !landscape.is_empty() {
                landscape.to_string()
            } else {
                poster.clone()
            }
        };
        let stream_url = {
            let u = obj.get("streamUrl").and_then(|v| v.as_str()).unwrap_or("").trim();
            if u.is_empty() { format!("portal:{id}") } else { u.to_string() }
        };
        let genres: Vec<String> = obj
            .get("genres")
            .and_then(|v| v.as_array())
            .map(|a| {
                a.iter()
                    .filter_map(|x| x.as_str().map(|s| sanitize_provider_text(s, "")))
                    .filter(|s| !s.is_empty())
                    .collect()
            })
            .unwrap_or_default();

        out.push(ensure_consistent_media_classification(MediaItem {
            id: id.to_string(),
            title,
            year,
            rating,
            duration_minutes: if portal_type.eq_ignore_ascii_case("teleplay") { 45 } else { 102 },
            kind,
            sections: sections.into_iter().collect(),
            rail_name: row_name,
            genres: if genres.is_empty() {
                vec![if portal_type == "teleplay" { "Serie".into() } else { "Cine".into() }]
            } else {
                genres
            },
            director: sanitize_provider_text(
                obj.get("director").and_then(|v| v.as_str()).unwrap_or(""),
                "Mi TV +",
            ),
            cast: obj
                .get("actors")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .split(',')
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty())
                .collect(),
            synopsis: sanitize_provider_text(
                obj.get("synopsis").and_then(|v| v.as_str()).unwrap_or(""),
                "Disponible en Mi TV +.",
            ),
            poster_url: poster,
            backdrop_url: backdrop,
        stream_url: stream_url.clone(),
        seasons: Vec::new(),
        is_2026_release: year >= 2026,
        portal_type,
        is_portal: !stream_url.starts_with("http"),
        is_movie_zone: false,
        alias,
    }));
    }
    normalize_catalog_items(out)
}

fn strip_latin_accents_char(ch: char) -> char {
    match ch {
        'á' | 'à' | 'â' | 'ä' | 'ã' | 'å' | 'ā' => 'a',
        'é' | 'è' | 'ê' | 'ë' | 'ē' => 'e',
        'í' | 'ì' | 'î' | 'ï' | 'ī' => 'i',
        'ó' | 'ò' | 'ô' | 'ö' | 'õ' | 'ø' | 'ō' => 'o',
        'ú' | 'ù' | 'û' | 'ü' | 'ū' => 'u',
        'ñ' => 'n',
        'ç' => 'c',
        'ý' | 'ÿ' => 'y',
        other => other,
    }
}

pub fn normalize_channel_name(raw: &str) -> String {
    let mut out = String::with_capacity(raw.len());
    let mut prev_space = true;
    for ch in raw.to_lowercase().chars() {
        let mapped = strip_latin_accents_char(ch);
        if mapped.is_ascii_alphanumeric() {
            out.push(mapped);
            prev_space = false;
        } else if !prev_space {
            out.push(' ');
            prev_space = true;
        }
    }
    out.trim().to_string()
}

type FavMatcher = fn(&str) -> bool;

const PRESET_FAVORITE_RULES: &[(&str, FavMatcher)] = &[
    ("ae_hd", |n| n == "a e hd" || n == "a e" || n == "ae hd"),
    ("adult_swim", |n| n.starts_with("adult swim")),
    ("animal_planet_hd", |n| n.starts_with("animal planet")),
    ("antena_3_hd", |n| n == "antena 3 hd" || n == "antena 3"),
    ("antena_3_int", |n| n.starts_with("antena 3 intern")),
    ("azteca_1_hd", |n| n.starts_with("azteca 1") || n.starts_with("azteca uno")),
    ("canal_13_chile_hd", |n| n.starts_with("canal 13 chile")),
    ("canal_las_estrellas", |n| {
        n.contains("canal de las estrellas") || n == "las estrellas" || n == "las estrellas hd"
    }),
    ("caracol_col_hd", |n| {
        n.starts_with("caracol col") || n == "caracol hd" || n == "caracol tv"
    }),
    ("caso_cerrado", |n| n.starts_with("caso cerrado")),
    ("cnn_espanol", |n| {
        n.starts_with("cnn espanol") || n.starts_with("cnn en espanol")
    }),
    ("dark_espana_hd", |n| n.starts_with("dark espana") || n == "dark hd"),
    ("discovery_channel", |n| {
        n == "discovery channel" || n == "discovery channel hd"
    }),
    ("discovery_hh", |n| {
        n == "discovery h h" || n == "discovery hh" || n == "discovery h y h"
    }),
    ("discovery_hd", |n| n == "discovery hd" || n == "discovery"),
    ("discovery_home_health", |n| n.starts_with("discovery home")),
    ("discovery_id_hd", |n| n.starts_with("discovery id") || n == "id discovery"),
    ("discovery_science", |n| n.starts_with("discovery science")),
    ("discovery_tlc_hd", |n| n.starts_with("discovery tlc") || n == "tlc hd"),
    ("discovery_world", |n| n.starts_with("discovery world")),
    ("dw_espanol", |n| n.starts_with("dw en espanol") || n == "dw espanol"),
    ("el_gourmet_hd", |n| n.starts_with("el gourmet")),
    ("ewtn_hd", |n| n.starts_with("ewtn")),
    ("food_network", |n| n.starts_with("food network")),
    ("hbo_hd", |n| n == "hbo hd" || n == "hbo"),
    ("hgtv_hd", |n| n.starts_with("hgtv")),
    ("history_2_hd", |n| n.starts_with("history 2") || n == "h2 hd"),
    ("history_hd", |n| {
        n == "history hd" || n == "history" || n == "history channel"
    }),
    ("history_usa_esp", |n| n.starts_with("history usa esp")),
    ("hola_tv_hd", |n| n.starts_with("hola tv")),
    ("la_1_hd", |n| n == "la 1 hd" || n == "la 1" || n == "tve la 1"),
    ("mas_chic_hd", |n| n.starts_with("mas chic")),
    ("nat_geo_hd", |n| n == "nat geo hd" || n == "nat geo"),
    ("nat_geo_mundo", |n| n.starts_with("nat geo mundo")),
    ("nat_geo_wild_hd", |n| n.starts_with("nat geo wild")),
    ("national_geographic", |n| n.starts_with("national geographic")),
    ("odisea_hd", |n| n.starts_with("odisea")),
    ("rcn_hd", |n| n == "rcn hd" || n == "rcn" || n == "canal rcn"),
    ("revry_latinx", |n| {
        n.starts_with("revry latinx") || n.starts_with("ravery") || n.starts_with("revry tv")
    }),
    ("telecinco_hd", |n| n.starts_with("telecinco")),
    ("telehit_hd", |n| n == "telehit hd" || n == "telehit"),
    ("telemundo_51", |n| n.starts_with("telemundo 51")),
    ("telemundo_east", |n| n.starts_with("telemundo east")),
    ("telemundo_int", |n| n.starts_with("telemundo intern")),
    ("teleonce_pr_hd", |n| n.starts_with("teleonce pr") || n == "teleonce"),
    ("televen", |n| n == "televen" || n == "televen hd"),
    ("tv_marti", |n| n == "tv marti" || n.starts_with("tv marti ")),
    ("tve", |n| n == "tve" || n == "tve hd"),
    ("tve_internacional_hd", |n| {
        n.starts_with("tve internacio") || n == "iternacional hd" || n == "internacional hd"
    }),
    ("unicable_hd", |n| n.starts_with("unicable")),
    ("unimas_east_hd", |n| n.starts_with("unimas east") || n == "unimas hd"),
    ("univision_23", |n| n.starts_with("univision 23")),
    ("univision_east_hd", |n| n.starts_with("univision east")),
    ("venevision_hd", |n| n.starts_with("venevision")),
];

pub fn find_newly_matched_default_favorites(
    channels: &[LiveChannel],
    already_seeded_keys: &[String],
) -> (Vec<String>, Vec<String>) {
    let seeded_set: HashSet<&str> = already_seeded_keys.iter().map(|s| s.as_str()).collect();
    let pending: Vec<(&str, FavMatcher)> = PRESET_FAVORITE_RULES
        .iter()
        .copied()
        .filter(|(k, _)| !seeded_set.contains(*k))
        .collect();
    if pending.is_empty() || channels.is_empty() {
        return (Vec::new(), Vec::new());
    }

    let mut matched_ids = Vec::new();
    let mut matched_id_set = HashSet::new();
    let mut matched_keys = Vec::new();
    let mut matched_key_set = HashSet::new();

    for ch in channels {
        let norm = normalize_channel_name(&ch.name);
        if norm.is_empty() {
            continue;
        }
        for (key, matcher) in &pending {
            if matched_key_set.contains(*key) {
                continue;
            }
            if matcher(&norm) {
                if matched_id_set.insert(ch.id.clone()) {
                    matched_ids.push(ch.id.clone());
                }
                if matched_key_set.insert(*key) {
                    matched_keys.push((*key).to_string());
                }
            }
        }
    }
    (matched_ids, matched_keys)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_default_favorite_matching_normalizes_accents_and_symbols() {
        assert_eq!(normalize_channel_name("TV Martí"), "tv marti");
        assert_eq!(normalize_channel_name("A&E HD"), "a e hd");
        let channels = vec![
            LiveChannel {
                id: "ch1".into(),
                number: 1,
                name: "TV Martí".into(),
                category: "Noticias".into(),
                logo_url: String::new(),
                stream_url: "https://example.com/1.m3u8".into(),
                is_247: false,
                source_id: "test".into(),
                channel_code: String::new(),
                is_portal: false,
                is_tv_plus: false,
            },
            LiveChannel {
                id: "ch2".into(),
                number: 2,
                name: "A&E HD".into(),
                category: "Cine".into(),
                logo_url: String::new(),
                stream_url: "https://example.com/2.m3u8".into(),
                is_247: false,
                source_id: "test".into(),
                channel_code: String::new(),
                is_portal: false,
                is_tv_plus: false,
            },
        ];
        let (ids, keys) = find_newly_matched_default_favorites(&channels, &[]);
        assert_eq!(ids, vec!["ch1", "ch2"]);
        assert_eq!(keys, vec!["tv_marti", "ae_hd"]);
    }
}
