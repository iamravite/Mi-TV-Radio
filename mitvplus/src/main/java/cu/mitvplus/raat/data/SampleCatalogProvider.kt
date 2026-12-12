package cu.mitvplus.raat.data

import android.content.Context
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveCategoryInfo
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.M3uAddonSource
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import org.json.JSONArray

/**
 * Provides:
 * - Instant 610-item offline/cold-start portal catalog snapshot from assets/portal_snapshot.json
 * - All Live TV categories (Todos, Deportes, DirecTV/ESPN, countries, etc.)
 * - Curated DirecTV Sports / ESPN / TyC / TUDN / Sky Sports dynamic signals (TvPlusResolver + Portal backup)
 * - 14 preset M3U IPTV addons (all opt-in)
 */
object SampleCatalogProvider {

    val defaultLiveCategories: List<LiveCategoryInfo> = listOf(
        LiveCategoryInfo(id = "76182", name = "Todos", code = "ba397e42-b664-11ed-8c55-768dd7bc60d3"),
        LiveCategoryInfo(id = "76206", name = "Deportes", code = "dc520f12-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "directv_espn_live", name = "DirecTV / ESPN", isDirectvEspn = true),
        LiveCategoryInfo(id = "87034", name = "Canales abiertos", code = "77EA75EF523AB44B01D707781892485E"),
        LiveCategoryInfo(id = "76205", name = "Cine y Series", code = "db7b71dc-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "77970", name = "Más popular", code = "78C5EC9959371B7FEFE6E14AF48A1904"),
        LiveCategoryInfo(id = "77690", name = "Venezuela", code = "235F792997A0A714FCD96778BCF05172"),
        LiveCategoryInfo(id = "76188", name = "Colombia", code = "d463893e-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76190", name = "Ecuador", code = "d66e9124-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76207", name = "Chile", code = "dd9600fe-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76197", name = "México", code = "d908f618-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76187", name = "Perú", code = "d425d4d6-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76202", name = "Bolivia", code = "daa53324-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76201", name = "Uruguay", code = "da865fe4-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "77688", name = "Paraguay", code = "CE922BD5FE46DFBDE587348E82E4F239"),
        LiveCategoryInfo(id = "77689", name = "Panamá", code = "313CC1DF490076FB3F72EA0086645764"),
        LiveCategoryInfo(id = "77988", name = "Puerto Rico", code = "E07E20F2A12DB9436DCCB6F3B9B5024B"),
        LiveCategoryInfo(id = "76191", name = "España", code = "d6962ea0-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "77691", name = "Costa Rica", code = "30CBEC64059510DC85E03A61AEEE431A"),
        LiveCategoryInfo(id = "76194", name = "Estados Unidos", code = "d862ef98-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "79127", name = "Centroamérica", code = "427FC371C2D4A520799642758D171591"),
        LiveCategoryInfo(id = "79134", name = "Honduras", code = "983EFE77932E9378816362F80E7DD93E"),
        LiveCategoryInfo(id = "79145", name = "El Salvador", code = "5AA6C7CDB005B41F1E13BE66088FB351"),
        LiveCategoryInfo(id = "79147", name = "República Dominicana", code = "EDB4CA7F458A2553ACBE9A607DD02934"),
        LiveCategoryInfo(id = "76193", name = "Noticias", code = "d8332ccc-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "77977", name = "Full HD", code = "C4088392E9152F9E5C7D1671005951A2"),
        LiveCategoryInfo(id = "76204", name = "HD+(265)", code = "db2f3830-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76198", name = "PlayBack", code = "d9fc1c26-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76186", name = "NFL PASS", code = "d3d9d2ca-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76184", name = "NBA PASS", code = "d36df230-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76195", name = "MLB PASS", code = "d881fb4a-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76196", name = "Cultura", code = "d89d00a2-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76183", name = "Música", code = "d314839e-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "79146", name = "Infantil", code = "64334F25B2394B11A1FF1B060D6B377C"),
        LiveCategoryInfo(id = "79148", name = "Religioso", code = "E75C698363490CE8F2441F43FB96E752"),
        LiveCategoryInfo(id = "76192", name = "Desde Internet", code = "d69d9f50-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76200", name = "EVENTOS PPV", code = "da7619a4-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "76189", name = "24/7", code = "d51b21ac-b664-11ed-8b54-768dd7bc60d3"),
        LiveCategoryInfo(id = "addons", name = "Addons M3U", isAddon = true)
    )

    val curatedDirectvEspnChannels: List<LiveChannel> = listOf(
        LiveChannel(
            id = "deportes_dsports",
            number = 601,
            name = "DSports / DirecTV Sports",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/c/ca/DirecTV_Sports_Latin_America_%282018%29.png/960px-DirecTV_Sports_Latin_America_%282018%29.png",
            streamUrl = "tvplus:directvsports",
            nowPlaying = "DSports · Deportes",
            nextProgram = "Programación Deportiva",
            sourceId = "directv_espn",
            channelCode = "cyx_DDF490BFAF3D882ACE33C",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_dsports2",
            number = 602,
            name = "DSports 2",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/1/10/DIRECTV_Sports_2_Latin_America_%282018%29.svg/960px-DIRECTV_Sports_2_Latin_America_%282018%29.svg.png",
            streamUrl = "tvplus:directvsports2",
            nowPlaying = "DSports 2 · Deportes",
            nextProgram = "Transmisión Deportiva",
            sourceId = "directv_espn",
            channelCode = "cyx_61366620180839483689757919",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_dsports_plus",
            number = 603,
            name = "DSports +",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/0/07/DIRECTV_Sports%2B_Latin_America_%282018%29.png/960px-DIRECTV_Sports%2B_Latin_America_%282018%29.png",
            streamUrl = "tvplus:directvsportsplus",
            nowPlaying = "DSports + HD · Deportes",
            nextProgram = "Transmisión Continua",
            sourceId = "directv_espn",
            channelCode = "cyx_DDF490BFAF3D882ACE33C",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_ondirectv",
            number = 604,
            name = "ON DIRECTV HD",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/c/ca/DirecTV_Sports_Latin_America_%282018%29.png/960px-DirecTV_Sports_Latin_America_%282018%29.png",
            streamUrl = "portal:cyx_61366620180839483689757919",
            nowPlaying = "ON DIRECTV HD",
            nextProgram = "Especiales DirecTV",
            sourceId = "directv_espn",
            channelCode = "cyx_61366620180839483689757919",
            isPortal = true
        ),
        LiveChannel(
            id = "deportes_espn1",
            number = 605,
            name = "ESPN",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/2/2f/ESPN_wordmark.svg/960px-ESPN_wordmark.svg.png",
            streamUrl = "tvplus:espn",
            nowPlaying = "ESPN Latino · Deportes",
            nextProgram = "SportsCenter",
            sourceId = "directv_espn",
            channelCode = "ST☆R+HD_cyx",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_espn2",
            number = 606,
            name = "ESPN 2",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/b/bf/ESPN2_logo.svg/960px-ESPN2_logo.svg.png",
            streamUrl = "tvplus:espn2",
            nowPlaying = "ESPN 2 · Deportes",
            nextProgram = "Fútbol y Tenis",
            sourceId = "directv_espn",
            channelCode = "ST☆R+ 2 HD_cyx",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_espn3",
            number = 607,
            name = "ESPN 3",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/b/be/ESPN3_logo.svg/960px-ESPN3_logo.svg.png",
            streamUrl = "tvplus:espn3",
            nowPlaying = "ESPN 3 · Deportes",
            nextProgram = "Transmisión Continua",
            sourceId = "directv_espn",
            channelCode = "ST☆R+ 3 HD_cyx",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_espn4",
            number = 608,
            name = "ESPN 4",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/7/78/ESPN_4_logo.svg/960px-ESPN_4_logo.svg.png",
            streamUrl = "tvplus:espn4",
            nowPlaying = "ESPN 4 · Deportes",
            nextProgram = "Transmisión Continua",
            sourceId = "directv_espn",
            channelCode = "ST☆R+ 4 HD_cyx",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_espn5",
            number = 609,
            name = "ESPN 5",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/2/2f/ESPN_wordmark.svg/960px-ESPN_wordmark.svg.png",
            streamUrl = "tvplus:espn5",
            nowPlaying = "ESPN 5 · Deportes",
            nextProgram = "Transmisión Continua",
            sourceId = "directv_espn",
            channelCode = "ST☆R+HD_cyx",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_espn6",
            number = 610,
            name = "ESPN 6",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/2/2f/ESPN_wordmark.svg/960px-ESPN_wordmark.svg.png",
            streamUrl = "tvplus:espn6",
            nowPlaying = "ESPN 6 · Deportes",
            nextProgram = "Transmisión Continua",
            sourceId = "directv_espn",
            channelCode = "ST☆R+ 2 HD_cyx",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_espn7",
            number = 611,
            name = "ESPN 7",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/2/2f/ESPN_wordmark.svg/960px-ESPN_wordmark.svg.png",
            streamUrl = "tvplus:espn7",
            nowPlaying = "ESPN 7 · Deportes",
            nextProgram = "Transmisión Continua",
            sourceId = "directv_espn",
            channelCode = "ST☆R+ 3 HD_cyx",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_espn_premium",
            number = 612,
            name = "ESPN Premium",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a1/ESPN_Premium_logo.svg/960px-ESPN_Premium_logo.svg.png",
            streamUrl = "tvplus:espnpremiumlat",
            nowPlaying = "ESPN Premium · Fútbol y Copas",
            nextProgram = "Transmisión Continua",
            sourceId = "directv_espn",
            channelCode = "ST☆R+HD_cyx",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_espn_mx",
            number = 613,
            name = "ESPN México",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/2/2f/ESPN_wordmark.svg/960px-ESPN_wordmark.svg.png",
            streamUrl = "tvplus:espnmexico",
            nowPlaying = "ESPN México · Fútbol Picante",
            nextProgram = "SportsCenter MX",
            sourceId = "directv_espn",
            channelCode = "ST☆R+HD_cyx",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_espn2_mx",
            number = 614,
            name = "ESPN 2 México",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/b/bf/ESPN2_logo.svg/960px-ESPN2_logo.svg.png",
            streamUrl = "tvplus:espn2mexico",
            nowPlaying = "ESPN 2 México · Deportes",
            nextProgram = "Transmisión Continua",
            sourceId = "directv_espn",
            channelCode = "ST☆R+ 2 HD_cyx",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_espn3_mx",
            number = 615,
            name = "ESPN 3 México",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/b/be/ESPN3_logo.svg/960px-ESPN3_logo.svg.png",
            streamUrl = "tvplus:espn3mexico",
            nowPlaying = "ESPN 3 México · Deportes",
            nextProgram = "Transmisión Continua",
            sourceId = "directv_espn",
            channelCode = "ST☆R+ 3 HD_cyx",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_espn4_mx",
            number = 616,
            name = "ESPN 4 México",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/7/78/ESPN_4_logo.svg/960px-ESPN_4_logo.svg.png",
            streamUrl = "tvplus:espn4mexico",
            nowPlaying = "ESPN 4 México · Deportes",
            nextProgram = "Transmisión Continua",
            sourceId = "directv_espn",
            channelCode = "ST☆R+ 4 HD_cyx",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_espn5_mx",
            number = 617,
            name = "ESPN 5 México",
            category = "DirecTV / ESPN",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/2/2f/ESPN_wordmark.svg/960px-ESPN_wordmark.svg.png",
            streamUrl = "tvplus:espn5mexico",
            nowPlaying = "ESPN 5 México · Deportes",
            nextProgram = "Transmisión Continua",
            sourceId = "directv_espn",
            channelCode = "ST☆R+HD_cyx",
            isPortal = true,
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_tycsports",
            number = 618,
            name = "TyC Sports",
            category = "DirecTV / ESPN",
            logoUrl = "",
            streamUrl = "tvplus:tycsports",
            nowPlaying = "TyC Sports · Deportes",
            nextProgram = "Fútbol Argentino",
            sourceId = "directv_espn",
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_tudn",
            number = 619,
            name = "TUDN",
            category = "DirecTV / ESPN",
            logoUrl = "",
            streamUrl = "tvplus:tudn",
            nowPlaying = "TUDN · Deportes",
            nextProgram = "Liga MX y Copas",
            sourceId = "directv_espn",
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_skysports",
            number = 620,
            name = "Sky Sports La Liga",
            category = "DirecTV / ESPN",
            logoUrl = "",
            streamUrl = "tvplus:skysportslaliga",
            nowPlaying = "Sky Sports La Liga · Fútbol",
            nextProgram = "La Liga Española",
            sourceId = "directv_espn",
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_movistar_cl",
            number = 621,
            name = "Movistar Liga de Campeones",
            category = "DirecTV / ESPN",
            logoUrl = "",
            streamUrl = "tvplus:movistarligadecampeones",
            nowPlaying = "Movistar Liga de Campeones",
            nextProgram = "Champions League",
            sourceId = "directv_espn",
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_foxsports",
            number = 622,
            name = "Fox Sports",
            category = "DirecTV / ESPN",
            logoUrl = "",
            streamUrl = "tvplus:foxsports",
            nowPlaying = "Fox Sports · Deportes",
            nextProgram = "Deportes Internacionales",
            sourceId = "directv_espn",
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_liga1",
            number = 623,
            name = "Liga 1",
            category = "DirecTV / ESPN",
            logoUrl = "",
            streamUrl = "tvplus:liga1",
            nowPlaying = "Liga 1 · Fútbol",
            nextProgram = "Transmisión Deportiva",
            sourceId = "directv_espn",
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_liga1max",
            number = 624,
            name = "Liga 1 Max",
            category = "DirecTV / ESPN",
            logoUrl = "",
            streamUrl = "tvplus:liga1max",
            nowPlaying = "Liga 1 Max · Fútbol",
            nextProgram = "Transmisión Deportiva",
            sourceId = "directv_espn",
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_aztecadeportes",
            number = 625,
            name = "Azteca Deportes",
            category = "DirecTV / ESPN",
            logoUrl = "",
            streamUrl = "tvplus:aztecadeportes",
            nowPlaying = "Azteca Deportes · Deportes",
            nextProgram = "Transmisión Deportiva",
            sourceId = "directv_espn",
            isTvPlus = true
        ),
        LiveChannel(
            id = "deportes_beinxtra",
            number = 626,
            name = "beIN Sports Xtra",
            category = "DirecTV / ESPN",
            logoUrl = "",
            streamUrl = "tvplus:beinsportsxtra",
            nowPlaying = "beIN Sports Xtra · Deportes",
            nextProgram = "Transmisión Deportiva",
            sourceId = "directv_espn",
            isTvPlus = true
        )
    )

    val curatedExtraFeaturedChannels: List<LiveChannel> = listOf(
        LiveChannel(
            id = "featured_tv_marti",
            number = 651,
            name = "TV Martí",
            category = "Noticias",
            logoUrl = "https://static2.mytuner.mobi/media/tvos_radios/8easq9waeqpa.png",
            streamUrl = "https://ocb-ingest.akamaized.net/hls/live/2037032-b/tvmc01/playlist.m3u8",
            nowPlaying = "TV Martí · Noticias",
            nextProgram = "Programación Continua",
            sourceId = "featured_extra",
            tvgId = "TVMarti.us",
            tvgName = "TV Martí"
        ),
        LiveChannel(
            id = "featured_revry_latinx",
            number = 652,
            name = "Revry Latinx",
            category = "Entretenimiento",
            logoUrl = "https://images.plex.tv/photo?size=large-1920&scale=1&url=https%3A%2F%2Fprovider-static.plex.tv%2Fepg%2Fcms%2Fproduction%2F4a423ae5-506e-4a10-b148-1f5dc2787db4%2FRevryLatinX_Logo_Plex_1500x1000_dark-backgrounds_-_Joshua_Pettway-Hinton.png",
            streamUrl = "https://f731ead539e447dfa2866e8f589da1ed.mediatailor.us-west-2.amazonaws.com/v1/master/ba62fe743df0fe93366eba3a257d792884136c7f/LINEAR-142-REVRYLATINX-24i/mt/24i/142/hls/master/playlist.m3u8",
            nowPlaying = "Revry Latinx · Entretenimiento",
            nextProgram = "Programación Continua",
            sourceId = "featured_extra",
            tvgId = "RevryLatinx.us",
            tvgName = "Revry Latinx"
        )
    )

    val presetM3uSources: List<M3uAddonSource> = listOf(
        M3uAddonSource(
            id = "directv_espn",
            name = "DirecTV Sports y ESPN (Dinámico)",
            description = "DSports 1/2/+, ON DIRECTV, ESPN 1-7, ESPN Premium, ESPN México, TyC, TUDN y Sky Sports",
            url = "curated://directv_espn",
            channelCount = curatedDirectvEspnChannels.size,
            isEnabled = false,
            isPreset = true
        ),
        M3uAddonSource(
            id = "es_tdt",
            name = "España - Canales Nacionales y TDT",
            description = "La 1, La 2, Antena 3, Telecinco, laSexta y autonómicas",
            url = "https://iptv-org.github.io/iptv/countries/es.m3u",
            isPreset = true
        ),
        M3uAddonSource(
            id = "co_nat",
            name = "Colombia - Canales Nacionales",
            description = "Caracol, RCN, Señal Colombia, Teleantioquia y regionales",
            url = "https://iptv-org.github.io/iptv/countries/co.m3u",
            isPreset = true
        ),
        M3uAddonSource(
            id = "mx_nat",
            name = "México - Televisión Abierta y Cable",
            description = "Las Estrellas, Azteca 7, Azteca Uno, Canal 5, Imagen TV",
            url = "https://iptv-org.github.io/iptv/countries/mx.m3u",
            isPreset = true
        ),
        M3uAddonSource(
            id = "ar_nat",
            name = "Argentina - Canales Nacionales",
            description = "Telefe, El Trece, TV Pública, América TV, El Nueve",
            url = "https://iptv-org.github.io/iptv/countries/ar.m3u",
            isPreset = true
        ),
        M3uAddonSource(
            id = "cl_nat",
            name = "Chile - Televisión Nacional",
            description = "TVN, Mega, Chilevisión, Canal 13, La Red",
            url = "https://iptv-org.github.io/iptv/countries/cl.m3u",
            isPreset = true
        ),
        M3uAddonSource(
            id = "pe_nat",
            name = "Perú - Canales Nacionales",
            description = "América TV, ATV, Latina Televisión, Panamericana, TV Perú",
            url = "https://iptv-org.github.io/iptv/countries/pe.m3u",
            isPreset = true
        ),
        M3uAddonSource(
            id = "latam_spa",
            name = "Latinoamérica e Hispanoamérica",
            description = "800+ canales en español de toda América Latina y el Caribe",
            url = "https://iptv-org.github.io/iptv/languages/spa.m3u",
            isPreset = true
        ),
        M3uAddonSource(
            id = "movies_iptv",
            name = "Cine y Películas 24/7",
            description = "Cine continuo, películas clásicas, acción, suspenso y comedia",
            url = "https://iptv-org.github.io/iptv/categories/movies.m3u",
            isPreset = true
        ),
        M3uAddonSource(
            id = "series_iptv",
            name = "Series y Maratones 24/7",
            description = "Canales continuos de series de culto, sitcoms y drama",
            url = "https://iptv-org.github.io/iptv/categories/series.m3u",
            isPreset = true
        ),
        M3uAddonSource(
            id = "sports_iptv",
            name = "Deportes Internacionales",
            description = "Fútbol, baloncesto, automovilismo y eventos deportivos",
            url = "https://iptv-org.github.io/iptv/categories/sports.m3u",
            isPreset = true
        ),
        M3uAddonSource(
            id = "animation_iptv",
            name = "Animación y Caricaturas 24/7",
            description = "Canales continuos de animación infantil, caricaturas y anime",
            url = "https://iptv-org.github.io/iptv/categories/animation.m3u",
            isPreset = true
        ),
        M3uAddonSource(
            id = "documentary_iptv",
            name = "Documentales y Ciencia",
            description = "Naturaleza, historia, ciencia, tecnología y cultura",
            url = "https://iptv-org.github.io/iptv/categories/documentary.m3u",
            isPreset = true
        ),
        M3uAddonSource(
            id = "music_iptv",
            name = "Música y Conciertos",
            description = "Canales musicales, conciertos, pop, rock y urbano",
            url = "https://iptv-org.github.io/iptv/categories/music.m3u",
            isPreset = true
        )
    )

    val builtInChannels: List<LiveChannel> = emptyList()

    val builtInVodItems: List<MediaItem> = emptyList()

    fun loadPortalSnapshot(context: Context): List<MediaItem> {
        return runCatching {
            val rawJson = context.assets.open("portal_snapshot.json").bufferedReader().use { it.readText() }
            parsePortalSnapshotJson(rawJson)
        }.getOrDefault(emptyList())
    }

    fun parsePortalSnapshotJson(rawJson: String): List<MediaItem> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList()
        val arr = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> org.json.JSONObject(trimmed).optJSONArray("items") ?: return emptyList()
            else -> return emptyList()
        }
        val out = ArrayList<MediaItem>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val rawTitle = obj.optString("title", "").trim()
            if (id.isEmpty() || rawTitle.isEmpty()) continue
            val title = M3uAndCatalogParser.cleanVodProgramTitle(rawTitle)

            val rawCategory = obj.optString("category", "")
            val rowName = sanitizeProviderText(obj.optString("row", "").trim(), "Destacados")
            val sections = parseSnapshotSections(rawCategory)
            val rawType = obj.optString("type", "").trim()
            val rawKind = obj.optString("kind", "").trim()
            val portalType = when {
                rawType.isNotEmpty() -> rawType
                M3uAndCatalogParser.hasExplicitSeasonOrEpisodeMarker(rawTitle) ||
                    rawKind.contains("serie", ignoreCase = true) ||
                    HomeTab.SERIES in sections ||
                    HomeTab.NOVELAS in sections -> "teleplay"
                else -> "movie"
            }
            val kind = inferSnapshotKind(rawKind, portalType, sections)

            val rating = obj.optString("score", "7.5").toDoubleOrNull()?.coerceIn(1.0, 10.0) ?: 7.5
            val year = parseSnapshotYear(obj.optString("year", ""), rowName)
            val durationMin = parseSnapshotDuration(obj.optString("duration", ""), isSeries = portalType.equals("teleplay", true))

            val genresArr = obj.optJSONArray("genres")
            val genres = buildList {
                if (genresArr != null) {
                    for (gIdx in 0 until genresArr.length()) {
                        val g = genresArr.optString(gIdx, "").trim()
                        if (g.isNotEmpty() && !g.equals("undefined", true) && !containsProviderWord(g)) {
                            add(g)
                        }
                    }
                }
            }.ifEmpty { listOf(if (portalType.equals("teleplay", true)) "Serie" else "Cine") }

            val director = sanitizeProviderText(obj.optString("director", "").trim(), "Mi TV +")
            val actors = obj.optString("actors", "").split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val synopsis = sanitizeProviderText(obj.optString("synopsis", "").trim(), "Disponible en Mi TV +.")
            val poster = obj.optString("poster", "").trim()
            val landscape = obj.optString("landscape", "").trim()
            val backdrop = obj.optString("backdrop", "").trim().ifEmpty { landscape.ifEmpty { poster } }
            val streamUrl = obj.optString("streamUrl", "").trim().ifEmpty { "portal:$id" }
            val alias = obj.optString("alias", "").trim()
            if (M3uAndCatalogParser.isProhibitedAdultEntry(title, alias, rawCategory, rowName, genres.joinToString(" "))) {
                continue
            }

            out += MediaItem(
                id = id,
                title = title,
                year = year,
                rating = rating,
                durationMinutes = durationMin,
                kind = kind,
                sections = sections,
                railName = rowName,
                genres = genres,
                director = director,
                cast = actors,
                synopsis = synopsis,
                posterUrl = poster,
                backdropUrl = backdrop,
                streamUrl = streamUrl,
                is2026Release = year >= 2026 ||
                    rowName.contains("2026", ignoreCase = true) ||
                    rowName.contains("estreno", ignoreCase = true) ||
                    rowName.contains("teatral", ignoreCase = true),
                portalType = portalType,
                isPortal = !streamUrl.startsWith("http", ignoreCase = true),
                alias = alias
            )
        }
        return M3uAndCatalogParser.normalizeCatalogItems(out)
    }

    private fun parseSnapshotSections(rawCategory: String): Set<HomeTab> {
        val result = mutableSetOf<HomeTab>()
        for (token in rawCategory.lowercase().split(',')) {
            when (token.trim()) {
                "destacado", "featured" -> result += HomeTab.FEATURED
                "pelicula", "película", "movies", "gratis", "uhd" -> result += HomeTab.MOVIES
                "serie", "series" -> result += HomeTab.SERIES
                "anime" -> result += HomeTab.ANIME
                "infantil", "kids" -> result += HomeTab.KIDS
                "novela", "novelas" -> result += HomeTab.NOVELAS
            }
        }
        if (result.isEmpty()) result += HomeTab.MOVIES
        return result
    }

    private fun inferSnapshotKind(rawKind: String, portalType: String, sections: Set<HomeTab>): MediaKind {
        return when {
            HomeTab.ANIME in sections -> MediaKind.ANIME
            HomeTab.KIDS in sections -> MediaKind.KIDS
            HomeTab.NOVELAS in sections -> MediaKind.NOVELA
            portalType.equals("teleplay", ignoreCase = true) || rawKind.contains("serie", ignoreCase = true) || HomeTab.SERIES in sections -> MediaKind.SERIES
            else -> MediaKind.MOVIE
        }
    }

    private fun parseSnapshotYear(rawYear: String, rowName: String): Int {
        Regex("""(19\d{2}|20\d{2})""").find(rawYear)?.value?.toIntOrNull()?.let { return it }
        Regex("""(202[4-7])""").find(rowName)?.value?.toIntOrNull()?.let { return it }
        return 2025
    }

    private fun parseSnapshotDuration(raw: String, isSeries: Boolean): Int {
        val clean = raw.trim()
        if (clean.contains(':')) {
            val parts = clean.split(':').mapNotNull { it.toIntOrNull() }
            if (parts.size == 3) {
                val mins = parts[0] * 60 + parts[1]
                if (mins > 0) return mins
            } else if (parts.size == 2) {
                val mins = parts[0] * 60 + parts[1]
                if (mins > 0) return mins
            }
        }
        clean.toIntOrNull()?.takeIf { it > 0 }?.let { return it }
        return if (isSeries) 45 else 102
    }

    private val PROVIDER_WORD_REGEX = Regex("""(xupertv|magistv|magis\s*portal|moviezone|tvplus|kino)""", RegexOption.IGNORE_CASE)

    private fun containsProviderWord(text: String): Boolean = PROVIDER_WORD_REGEX.containsMatchIn(text)

    private fun sanitizeProviderText(raw: String, fallback: String): String {
        if (raw.isBlank() || containsProviderWord(raw)) return fallback
        return raw
    }
}
