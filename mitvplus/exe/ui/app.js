/* Mi TV + — FireTV Exact Aesthetic & Engine */

const invoke = async (cmd, args = {}) => {
  const tauriInvoke = window.__TAURI__?.core?.invoke;
  if (!tauriInvoke) {
    throw new Error("No se pudo iniciar la aplicación correctamente.");
  }
  return tauriInvoke(cmd, args);
};

// ── Constants & Labels (FireTV Parity) ─────────────────────────────────────
const ASPECT_OPTIONS = [
  { id: "CONTAIN", label: "Normal", badge: "Normal (Por defecto)" },
  { id: "COVER", label: "Pantalla extendida", badge: "Pantalla extendida" },
  { id: "FILL_16_9", label: "16:9", badge: "16:9" },
  { id: "RATIO_4_3", label: "4:3", badge: "4:3" },
];

const RESOLUTION_OPTIONS = [
  { height: 0, label: "Automático" },
  { height: 1080, label: "1080p Full HD" },
  { height: 720, label: "720p HD", recommended: true },
  { height: 480, label: "480p SD" },
  { height: 360, label: "360p Ahorro" },
];

const AUDIO_LANGUAGE_OPTIONS = ["Español Latino", "Español", "Inglés", "Original"];

const SUBTITLE_SIZE_OPTIONS = [
  { id: "SMALL", label: "Pequeño", px: 16 },
  { id: "MEDIUM", label: "Normal", px: 20 },
  { id: "BIG", label: "Grande", px: 24 },
  { id: "HUGE", label: "Muy grande", px: 28 },
];

const SUBTITLE_COLOR_OPTIONS = [
  { id: "WHITE", label: "Blanco", hex: "#F5E6E8" },
  { id: "YELLOW", label: "Amarillo", hex: "#FFD84D" },
  { id: "CYAN", label: "Cian", hex: "#5AE8FF" },
  { id: "LIME", label: "Lima", hex: "#7BFF70" },
];

const SUBTITLE_BG_OPTIONS = [
  { id: "OUTLINE", label: "Contorno" },
  { id: "NONE", label: "Sin fondo" },
  { id: "BOX", label: "Caja negra" },
];

const FAVORITE_SORT_ORDERS = [
  { id: "BY_NAME_ASC", label: "Nombre A-Z" },
  { id: "BY_NAME_DESC", label: "Nombre Z-A" },
  { id: "ORIGINAL", label: "Orden original" },
];

const SEARCH_SUGGESTIONS = [
  "Acción", "Aventura", "Comedia", "Drama", "Terror", "Ciencia Ficción",
  "Animación", "Documental", "Romance", "Suspenso", "Crimen", "Fantasía",
  "Series", "Películas", "Novelas", "Anime", "ESPN", "Deportes", "Telemundo",
];

const SETTINGS_PANELS = [
  { id: "PLAYBACK", title: "Reproducción", icon: "📺" },
  { id: "SUBTITLES", title: "Subtítulos", icon: "💬" },
  { id: "MY_LIST", title: "Mi Lista", icon: "🔖" },
  { id: "M3U_SOURCES", title: "Canales extra", icon: "📡" },
  { id: "DIAGNOSTICS", title: "Diagnóstico", icon: "🩺" },
  { id: "ABOUT", title: "Acerca de", icon: "ℹ" },
];

const TAB_SECTION_MAP = {
  featured: "FEATURED",
  movies: "MOVIES",
  series: "SERIES",
  kids: "KIDS",
  anime: "ANIME",
  novelas: "NOVELAS",
};

const TAB_TITLE_MAP = {
  featured: "Inicio",
  movies: "Películas",
  series: "Series",
  kids: "Kids",
  anime: "Anime",
  novelas: "Novelas",
};

// ── Global State ───────────────────────────────────────────────────────────
const state = {
  appVersion: "1.0.0",
  prefs: {
    aspectRatio: "CONTAIN",
    dnsMode: "DIRECT",
    preferredVodHeight: 720,
    volume: 1.0,
    lastChannelId: "",
    favoriteSortOrder: "BY_NAME_ASC",
    liveFavoritesOnly: false,
    seededDefaultFavoriteKeys: [],
    subtitleEnabled: true,
    subtitleLanguage: "Español",
    audioLanguage: "Español Latino",
    subtitleSize: "MEDIUM",
    subtitleColor: "WHITE",
    subtitleBackground: "OUTLINE",
    recentChannelIds: [],
    perChannelResolutions: {},
    perVodOverrides: {},
    perChannelSubtitles: {},
  },
  favoritesVod: new Set(),
  favoritesLive: new Set(),
  history: [],
  m3uSources: [],
  liveCategories: [],
  portalStatus: { ready: false, usableSeeds: 0, totalSeeds: 0, lastError: "" },
  proxyBaseUrl: "",
  allVodByTab: {},
  allVodIndex: new Map(),
  loadingTabs: new Set(),
  liveSyncedTabs: new Set(),
  backgroundVodSyncStarted: false,

  // Navigation state
  tab: "live",
  screen: "home", // home | explorer | detail | search | mylist | settings
  screenHistory: [],
  explorerState: { tab: "movies", railTitle: null, genre: "Todos" },
  detailItem: null,
  detailLoading: false,
  detailSeasonIndex: 0,
  searchQuery: "",
  searchSubmitted: "",
  searchRemoteResults: [],
  searchLoading: false,
  settingsPanel: "PLAYBACK",
  diagnosticsResult: null,
  diagnosticsLoading: false,
  updateInfo: null,
  updateChecking: false,
  updateInstalling: false,
  m3uBusy: false,
  m3uStatusMsg: null,

  // Live TV state
  activeCategoryId: "76182",
  activeCategoryName: "Todos",
  liveChannelsCache: new Map(), // categoryId -> LiveChannel[]
  allKnownChannels: new Map(), // channel.id -> LiveChannel
  liveLoading: false,
  liveStatusMessage: null,

  // Player state
  player: {
    open: false,
    mode: "live", // live | vod
    channel: null,
    vodItem: null,
    episode: null,
    resolved: null,
    activeVariantIdx: 0,
    triedVariantIndices: new Set(),
    backupCursor: 0,
    usedIdentityReset: false,
    usedMovieZoneRescue: false,
    hls: null,
    hlsMediaRecoveries: 0,
    subtitlesCues: [],
    activeSubIdx: 0,
    hudTimer: null,
    stallTimer: null,
    historySaveTimer: null,
    lastSavedHistoryPos: -1,
    pendingSeekSecs: 0,
    playbackAttemptId: 0,
    muted: false,
    drawerOpen: null, // null | 'channel' | 'episodes'
    drawerSeasonIdx: 0,
    settingsModalOpen: false,
    error: null,
  },
};

// ── DOM References ─────────────────────────────────────────────────────────
const mainStage = document.getElementById("main-stage");
const modalRoot = document.getElementById("modal-root");
const playerModal = document.getElementById("player-modal");
const playerStage = document.getElementById("player-stage");
const videoEl = document.getElementById("video-el");
const playerLoader = document.getElementById("player-loader");
const playerLoaderImg = document.getElementById("player-loader-img");
const playerLoaderText = document.getElementById("player-loader-text");
const playerErrorCard = document.getElementById("player-error-card");
const playerErrorTitle = document.getElementById("player-error-title");
const playerErrorMsg = document.getElementById("player-error-msg");
const playerSubtitles = document.getElementById("player-subtitles");
const playerHud = document.getElementById("player-hud");
const playerDrawerChannel = document.getElementById("player-drawer-channel");
const playerDrawerEpisodes = document.getElementById("player-drawer-episodes");
const playerSettingsModal = document.getElementById("player-settings-modal");
const toastEl = document.getElementById("toast");

// ── Utilities ──────────────────────────────────────────────────────────────
function esc(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function showToast(msg, ms = 2800) {
  if (!toastEl || !msg) return;
  toastEl.textContent = msg;
  toastEl.classList.remove("hidden");
  clearTimeout(showToast._timer);
  showToast._timer = setTimeout(() => {
    toastEl.classList.add("hidden");
  }, ms);
}

function normalizePrefs(raw) {
  const merged = { ...state.prefs, ...(raw || {}) };
  if (merged.subtitleSize === "NORMAL") merged.subtitleSize = "MEDIUM";
  if (merged.subtitleBackground === "TRANSLUCENT") merged.subtitleBackground = "OUTLINE";
  if (!merged.favoriteSortOrder) merged.favoriteSortOrder = "BY_NAME_ASC";
  if (!merged.perChannelResolutions) merged.perChannelResolutions = {};
  if (!merged.perVodOverrides) merged.perVodOverrides = {};
  if (!merged.perChannelSubtitles) merged.perChannelSubtitles = {};
  return merged;
}

async function persistPrefs(patch) {
  state.prefs = normalizePrefs({ ...state.prefs, ...patch });
  try {
    state.prefs = normalizePrefs(await invoke("save_prefs", { prefs: state.prefs }));
  } catch (err) {
    console.warn("save_prefs error:", err);
  }
}

function isSeriesLike(item) {
  if (!item) return false;
  if (Array.isArray(item.seasons) && item.seasons.length > 0) return true;
  if (item.kind === "SERIES" || item.kind === "NOVELA") return true;
  const pt = (item.portalType || "").toLowerCase();
  return [
    "teleplay", "series", "serie", "tvshows", "tvshow", "tv",
    "serial", "novels", "novela", "collections", "miniseries", "mini-series",
  ].includes(pt);
}

function formatTimecode(secs) {
  if (!Number.isFinite(secs) || secs < 0) return "00:00";
  const total = Math.floor(secs);
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const pad = (n) => String(n).padStart(2, "0");
  return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${pad(m)}:${pad(s)}`;
}

function formatDurationMinutes(mins) {
  const n = Number(mins || 0);
  if (!n || n <= 0) return "";
  if (n < 60) return `${n} min`;
  const h = Math.floor(n / 60);
  const m = n % 60;
  return m > 0 ? `${h}h ${m}m` : `${h}h`;
}

function updateCubaClock() {
  const el = document.getElementById("cuba-clock");
  if (!el) return;
  try {
    const fmt = new Intl.DateTimeFormat("es-ES", {
      timeZone: "America/Havana",
      hour: "2-digit",
      minute: "2-digit",
      hour12: true,
    });
    el.textContent = fmt.format(new Date());
  } catch {
    el.textContent = new Date().toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
  }
}

// ── Poster Rescue & Local Proxy Image Hydration ────────────────────────────
const DEAD_IMAGE_HOST = "dio3ka.lpsyujwj.xyz";
const posterResolvedCache = new Map();
const posterInFlight = new Map();
const posterTaskQueue = [];
let posterActiveWorkers = 0;
const POSTER_MAX_CONCURRENCY = 4;

function isKnownBrokenImageUrl(url) {
  return String(url || "").toLowerCase().includes(DEAD_IMAGE_HOST);
}

function toProxyImageUrl(rawUrl) {
  const clean = String(rawUrl || "").trim();
  if (!clean || !state.proxyBaseUrl) return clean;
  if (clean.startsWith(state.proxyBaseUrl)) return clean;
  if (!clean.startsWith("http://") && !clean.startsWith("https://")) return clean;
  return `${state.proxyBaseUrl}/img?u=${encodeURIComponent(clean)}`;
}

function enqueuePosterTask(fn) {
  return new Promise((resolve) => {
    posterTaskQueue.push({ fn, resolve });
    drainPosterQueue();
  });
}

function drainPosterQueue() {
  while (posterActiveWorkers < POSTER_MAX_CONCURRENCY && posterTaskQueue.length > 0) {
    const job = posterTaskQueue.shift();
    posterActiveWorkers++;
    Promise.resolve()
      .then(job.fn)
      .then(job.resolve)
      .catch(() => job.resolve(null))
      .finally(() => {
        posterActiveWorkers--;
        drainPosterQueue();
      });
  }
}

function requestPosterRescue(item, failedUrl, preferWide = false) {
  if (!item?.id) return Promise.resolve(null);
  const key = `${item.id}:${preferWide ? "w" : "p"}`;
  if (posterResolvedCache.has(key)) {
    return Promise.resolve(posterResolvedCache.get(key));
  }
  if (posterInFlight.has(key)) {
    return posterInFlight.get(key);
  }
  const p = enqueuePosterTask(async () => {
    try {
      if (failedUrl && (failedUrl.startsWith("http://") || failedUrl.startsWith("https://"))) {
        await invoke("mark_poster_failed", { url: failedUrl }).catch(() => {});
      }
      const rescued = await invoke("rescue_poster_url", {
        item,
        failedUrl: failedUrl || null,
        preferWide: Boolean(preferWide),
      });
      if (rescued) {
        posterResolvedCache.set(key, rescued);
        if (preferWide) item.backdropUrl = rescued;
        else item.posterUrl = rescued;
        const stored = state.allVodIndex.get(item.id);
        if (stored) {
          if (preferWide) stored.backdropUrl = rescued;
          else stored.posterUrl = rescued;
        }
        return rescued;
      }
    } catch {}
    return null;
  }).finally(() => {
    posterInFlight.delete(key);
  });
  posterInFlight.set(key, p);
  return p;
}

function showImgFallback(imgEl) {
  if (!imgEl) return;
  imgEl.style.display = "none";
  const next = imgEl.nextElementSibling;
  if (next && next.classList.contains("poster-fallback")) {
    next.style.display = "flex";
  }
}

function showImgElement(imgEl) {
  if (!imgEl) return;
  imgEl.style.display = "block";
  const next = imgEl.nextElementSibling;
  if (next && next.classList.contains("poster-fallback")) {
    next.style.display = "none";
  }
}

function hydratePosterImages(container) {
  if (!container) return;
  const byId = new Map(getAllKnownVodItems().map((it) => [it.id, it]));
  if (state.detailItem?.id) byId.set(state.detailItem.id, state.detailItem);

  container.querySelectorAll("img[data-rescue-vod]").forEach((imgEl) => {
    const id = imgEl.dataset.rescueVod;
    const preferWide = imgEl.dataset.rescueWide === "1";
    const item = byId.get(id);
    if (!item) return;

    const triggerRescue = async () => {
      if (imgEl.dataset.rescueDone === "1") {
        showImgFallback(imgEl);
        return;
      }
      const rawUrl = imgEl.dataset.rawSrc || imgEl.getAttribute("src") || "";

      // Step 1: If direct CDN URL failed in WebView2 (TLS/CORS/Referer) and isn't known dead, try local DoH /img proxy first
      if (
        rawUrl &&
        !isKnownBrokenImageUrl(rawUrl) &&
        imgEl.dataset.proxyTried !== "1" &&
        state.proxyBaseUrl
      ) {
        imgEl.dataset.proxyTried = "1";
        imgEl.src = toProxyImageUrl(rawUrl);
        return;
      }

      // Step 2: Run PosterRescueResolver (active origin rewrite + IMDb + MovieZone fallback)
      imgEl.dataset.rescueDone = "1";
      const rescued = await requestPosterRescue(item, rawUrl, preferWide);
      if (rescued && imgEl.isConnected) {
        imgEl.dataset.rawSrc = rescued;
        imgEl.dataset.proxyRetriedAfterRescue = "";
        showImgElement(imgEl);
        imgEl.src = rescued;
      } else {
        showImgFallback(imgEl);
      }
    };

    imgEl.addEventListener("error", async () => {
      if (
        imgEl.dataset.rescueDone === "1" &&
        imgEl.dataset.proxyRetriedAfterRescue !== "1" &&
        imgEl.dataset.rawSrc &&
        state.proxyBaseUrl
      ) {
        imgEl.dataset.proxyRetriedAfterRescue = "1";
        imgEl.src = toProxyImageUrl(imgEl.dataset.rawSrc);
        return;
      }
      await triggerRescue();
    });

    const initialRaw = imgEl.dataset.rawSrc || "";
    if (!initialRaw || isKnownBrokenImageUrl(initialRaw)) {
      triggerRescue();
    }
  });
}

function getAllKnownVodItems() {
  const map = new Map(state.allVodIndex);
  for (const list of Object.values(state.allVodByTab)) {
    for (const item of list || []) {
      map.set(item.id, item);
    }
  }
  for (const h of state.history) {
    if (h?.item?.id && !map.has(h.item.id)) {
      map.set(h.item.id, h.item);
    }
  }
  return Array.from(map.values());
}

function registerVodItems(items) {
  for (const it of items || []) {
    if (!it?.id) continue;
    const prev = state.allVodIndex.get(it.id);
    if (!prev || (it.seasons?.length && !prev.seasons?.length)) {
      state.allVodIndex.set(it.id, it);
    }
  }
}

function registerChannels(channels) {
  for (const ch of channels || []) {
    if (ch?.id) {
      state.allKnownChannels.set(ch.id, ch);
    }
  }
}

function getHistoryMap() {
  const m = new Map();
  for (const entry of state.history) {
    if (entry?.item?.id) m.set(entry.item.id, entry);
  }
  return m;
}

function effectiveVodPrefs(vodId) {
  const base = state.prefs;
  const ov = (vodId && base.perVodOverrides?.[vodId]) || {};
  return {
    audioLanguage: ov.audioLanguage || base.audioLanguage || "Español Latino",
    subtitleEnabled:
      typeof ov.subtitleEnabled === "boolean" ? ov.subtitleEnabled : base.subtitleEnabled,
    subtitleLanguage: ov.subtitleLanguage || base.subtitleLanguage || "Español",
    subtitleSize:
      ov.subtitleSize === "NORMAL" ? "MEDIUM" : ov.subtitleSize || base.subtitleSize || "MEDIUM",
    subtitleColor: ov.subtitleColor || base.subtitleColor || "WHITE",
    subtitleBackground:
      ov.subtitleBackground === "TRANSLUCENT"
        ? "OUTLINE"
        : ov.subtitleBackground || base.subtitleBackground || "OUTLINE",
  };
}

// ── Navigation Helpers ─────────────────────────────────────────────────────
function syncRailActiveState() {
  document.querySelectorAll(".rail-tab").forEach((btn) => {
    const isTab = state.screen === "home" && btn.dataset.tab === state.tab;
    btn.classList.toggle("active", isTab);
  });
  document
    .getElementById("btn-rail-search")
    ?.classList.toggle("active", state.screen === "search");
  document
    .getElementById("btn-rail-mylist")
    ?.classList.toggle("active", state.screen === "mylist");
  document
    .getElementById("btn-rail-settings")
    ?.classList.toggle("active", state.screen === "settings");
}

function navigateTo(screen, pushHistory = true) {
  if (pushHistory && state.screen !== screen) {
    state.screenHistory.push({
      screen: state.screen,
      tab: state.tab,
      explorerState: { ...state.explorerState },
      detailItem: state.detailItem,
      settingsPanel: state.settingsPanel,
    });
    if (state.screenHistory.length > 20) state.screenHistory.shift();
  }
  state.screen = screen;
  syncRailActiveState();
  renderCurrentScreen();
}

function navigateBack() {
  const prev = state.screenHistory.pop();
  if (prev) {
    state.screen = prev.screen;
    state.tab = prev.tab;
    state.explorerState = prev.explorerState || state.explorerState;
    state.detailItem = prev.detailItem || null;
    state.settingsPanel = prev.settingsPanel || state.settingsPanel;
  } else {
    state.screen = "home";
  }
  syncRailActiveState();
  renderCurrentScreen();
}

function selectRailTab(tab) {
  state.tab = tab;
  state.screen = "home";
  state.screenHistory = [];
  syncRailActiveState();
  if (tab === "live") {
    ensureLiveCategoryLoaded(state.activeCategoryId, state.activeCategoryName);
  } else {
    ensureVodTabLoaded(tab);
  }
  renderCurrentScreen();
}

function openSettings(panel = "PLAYBACK") {
  state.settingsPanel = panel;
  navigateTo("settings");
}

async function openVodDetail(item) {
  if (!item) return;
  state.detailItem = item;
  state.detailSeasonIndex = 0;
  state.detailLoading = true;
  navigateTo("detail");
  try {
    const detailed = await invoke("fetch_vod_detail", { item });
    if (detailed && state.detailItem?.id === item.id) {
      state.detailItem = detailed;
      registerVodItems([detailed]);
      const hist = getHistoryMap().get(detailed.id);
      if (hist?.lastEpisodeId && Array.isArray(detailed.seasons)) {
        const sIdx = detailed.seasons.findIndex((s) =>
          (s.episodes || []).some((e) => e.id === hist.lastEpisodeId)
        );
        if (sIdx >= 0) state.detailSeasonIndex = sIdx;
      }
    }
  } catch (err) {
    console.warn("fetch_vod_detail error:", err);
  } finally {
    state.detailLoading = false;
    if (state.screen === "detail") renderCurrentScreen();
  }
}

// ── Catalog & Live Data Loaders ────────────────────────────────────────────
async function ensureVodTabLoaded(tab, forceRefresh = false) {
  if (tab === "live") return;
  if (!forceRefresh && state.liveSyncedTabs.has(tab)) return;
  if (state.loadingTabs.has(tab)) return;
  state.loadingTabs.add(tab);
  renderCurrentScreen();
  try {
    const items = await invoke("fetch_vod_home", { rootKey: tab, page: 1 });
    const list = Array.isArray(items) ? items : [];
    const sec = TAB_SECTION_MAP[tab];
    const filtered = sec
      ? list.filter((it) => Array.isArray(it.sections) && it.sections.includes(sec))
      : list;
    if (filtered.length > 0 || !Array.isArray(state.allVodByTab[tab]) || state.allVodByTab[tab].length === 0) {
      state.allVodByTab[tab] = filtered;
      registerVodItems(filtered);
    }
    state.liveSyncedTabs.add(tab);
    state.portalStatus = await invoke("get_portal_status");
  } catch (err) {
    console.warn("fetch_vod_home failed:", err);
  } finally {
    state.loadingTabs.delete(tab);
    if (state.screen === "home" && state.tab === tab) {
      renderCurrentScreen();
    }
  }
}

function getAllPoolChannelsForLive() {
  const byId = new Map();
  for (const ch of state.allKnownChannels.values()) {
    byId.set(ch.id, ch);
  }
  return Array.from(byId.values());
}

async function maybeSeedDefaultLiveFavorites(channels) {
  if (!Array.isArray(channels) || channels.length === 0) return;
  try {
    const res = await invoke("seed_default_live_favorites", { channels });
    if (res) {
      state.favoritesLive = new Set(res.favoritesLive || []);
      state.prefs.seededDefaultFavoriteKeys = res.seededKeys || [];
      if (res.autoEnabledFavorites) {
        state.prefs.liveFavoritesOnly = true;
        await persistPrefs({
          liveFavoritesOnly: true,
          seededDefaultFavoriteKeys: state.prefs.seededDefaultFavoriteKeys,
        });
        showToast("Favoritos destacados activados ★");
      }
      if ((res.newlyAddedCount > 0 || res.autoEnabledFavorites) && state.screen === "home" && state.tab === "live") {
        renderCurrentScreen();
      }
    }
  } catch (err) {
    console.warn("seed_default_live_favorites error:", err);
  }
}

async function ensureLiveCategoryLoaded(categoryId, categoryName, forceRefresh = false) {
  const targetCatId = categoryId || "76182";
  const targetCatName = categoryName || "Todos";
  state.activeCategoryId = targetCatId;
  state.activeCategoryName = targetCatName;

  const existingCached = state.liveChannelsCache.get(targetCatId) || [];
  if (!forceRefresh && existingCached.length > 0) {
    renderCurrentScreen();
    return;
  }

  state.liveLoading = true;
  state.liveStatusMessage = null;
  renderCurrentScreen();

  const accumulated = [];
  const seenIds = new Set();
  const seenPortalCodes = new Set();
  let accumulatedPortalCount = 0;
  const pageSize = 100;

  try {
    for (let page = 1; page <= 60; page++) {
      if (state.activeCategoryId !== targetCatId) break;
      let res = null;
      for (let attempt = 0; attempt < 3; attempt++) {
        try {
          res = await invoke("get_live_channels", {
            columnId: targetCatId,
            categoryLabel: targetCatName,
            page,
            pageSize,
          });
          if (Array.isArray(res?.channels)) break;
        } catch (err) {
          if (attempt === 2) {
            console.warn(`get_live_channels p=${page} err:`, err);
          } else {
            await new Promise((r) => setTimeout(r, 500));
          }
        }
      }

      const batch = Array.isArray(res?.channels) ? res.channels : [];
      const rawCount = typeof res?.rawCount === "number" ? res.rawCount : batch.length;
      const totalCount = typeof res?.totalCount === "number" ? res.totalCount : -1;
      if (batch.length === 0) break;

      const added = [];
      for (const ch of batch) {
        if (ch?.id && !seenIds.has(ch.id)) {
          seenIds.add(ch.id);
          accumulated.push(ch);
          added.push(ch);
          if (ch.isPortal && ch.sourceId === "portal") {
            const pKey = ch.channelCode || ch.id;
            if (!seenPortalCodes.has(pKey)) {
              seenPortalCodes.add(pKey);
              accumulatedPortalCount++;
            }
          }
        }
      }

      if (added.length > 0) {
        state.liveChannelsCache.set(targetCatId, [...accumulated]);
        registerChannels(added);

        if (targetCatId === "76182") {
          await maybeSeedDefaultLiveFavorites(added);
        }

        if (state.screen === "home" && state.tab === "live" && state.activeCategoryId === targetCatId) {
          renderCurrentScreen();
        }
      }

      const moreByTotal = totalCount > 0 && accumulatedPortalCount < totalCount;
      if (rawCount <= 0 || added.length === 0) break;
      if (!res?.hasMore && !moreByTotal) break;
      if (totalCount > 0 && accumulatedPortalCount >= totalCount) break;

      await new Promise((r) => setTimeout(r, 70));
    }

    state.portalStatus = await invoke("get_portal_status").catch(() => state.portalStatus);
    if (accumulated.length > 0) {
      if (targetCatId === "76182") {
        await maybeSeedDefaultLiveFavorites(accumulated);
        if (accumulatedPortalCount >= 120) {
          invoke("save_live_portal_cache", { channels: accumulated }).catch(() => {});
        }
      }
    } else if (existingCached.length > 0) {
      state.liveChannelsCache.set(targetCatId, existingCached);
    } else {
      state.liveStatusMessage = "No se recibieron canales en este momento. Pulsa Reintentar.";
    }
  } catch (err) {
    if (existingCached.length > 0 && accumulated.length === 0) {
      state.liveChannelsCache.set(targetCatId, existingCached);
    } else {
      state.liveStatusMessage = "No se pudieron cargar los canales en este momento. Pulsa Reintentar.";
    }
  } finally {
    state.liveLoading = false;
    if (state.screen === "home" && state.tab === "live") {
      renderCurrentScreen();
    }
  }
}

function getDisplayedLiveChannels() {
  if (state.prefs.liveFavoritesOnly) {
    const pool = getAllPoolChannelsForLive();
    const favs = pool.filter((ch) => state.favoritesLive.has(ch.id));
    const order = state.prefs.favoriteSortOrder || "BY_NAME_ASC";
    if (order === "BY_NAME_ASC") {
      return [...favs].sort((a, b) => (a.name || "").localeCompare(b.name || "", "es"));
    }
    if (order === "BY_NAME_DESC") {
      return [...favs].sort((a, b) => (b.name || "").localeCompare(a.name || "", "es"));
    }
    return [...favs].sort((a, b) => (a.number || 0) - (b.number || 0));
  }
  return state.liveChannelsCache.get(state.activeCategoryId) || [];
}

async function toggleLiveFavorite(channelId) {
  if (!channelId) return;
  try {
    const updated = await invoke("toggle_favorite_live", { id: channelId });
    state.favoritesLive = new Set(updated || []);
    const added = state.favoritesLive.has(channelId);
    showToast(added ? "Agregado a Favoritos ★" : "Quitado de Favoritos");
    updatePlayerFavButton();
    if (state.screen === "home" && state.tab === "live") {
      renderCurrentScreen();
    }
  } catch (err) {
    showToast("No se pudo actualizar favoritos.");
  }
}

function cycleFavoriteSortOrder() {
  const idx = FAVORITE_SORT_ORDERS.findIndex((o) => o.id === state.prefs.favoriteSortOrder);
  const next = FAVORITE_SORT_ORDERS[(idx + 1) % FAVORITE_SORT_ORDERS.length];
  persistPrefs({ favoriteSortOrder: next.id });
  renderCurrentScreen();
}

// ── Rendering Router ───────────────────────────────────────────────────────
function renderCurrentScreen() {
  switch (state.screen) {
    case "home":
      if (state.tab === "live") renderLiveScreen();
      else renderVodHomeScreen();
      break;
    case "explorer":
      renderExplorerScreen();
      break;
    case "detail":
      renderVodDetailScreen();
      break;
    case "search":
      renderSearchScreen();
      break;
    case "mylist":
      renderMyListScreen();
      break;
    case "settings":
      renderSettingsScreen();
      break;
    default:
      renderLiveScreen();
  }
}

// ── Screen 1: Live TV Screen (FireTV Parity) ───────────────────────────────
function renderLiveScreen() {
  const favOnly = !!state.prefs.liveFavoritesOnly;
  const sortMeta =
    FAVORITE_SORT_ORDERS.find((s) => s.id === state.prefs.favoriteSortOrder) ||
    FAVORITE_SORT_ORDERS[0];
  const channels = getDisplayedLiveChannels();

  const headingText = favOnly
    ? `★ Favoritos · ${sortMeta.label}`
    : `Televisión · ${state.activeCategoryName}`;

  mainStage.innerHTML = `
    <div class="live-screen">
      <div class="live-header">
        <div class="live-title-row">
          <h1 class="live-heading ${favOnly ? "gold" : ""}">${esc(headingText)}</h1>
          <span class="badge-count">${channels.length}</span>
          ${state.liveLoading ? `<div class="spinner" style="width:18px;height:18px;border-width:2px;"></div>` : ""}
        </div>

        <div class="live-actions">
          <button id="btn-live-search" class="icon-tile-btn" title="Buscar canal">🔍</button>
          <button
            id="btn-live-fav-toggle"
            class="icon-tile-btn gold-accent ${favOnly ? "active" : ""}"
            title="Filtrar favoritos (${state.favoritesLive.size})"
          >
            ${favOnly ? "★" : "☆"}
          </button>
          ${
            favOnly
              ? `<button id="btn-live-sort" class="pill-btn gold">${esc(sortMeta.label)}</button>`
              : ""
          }
          <button id="btn-live-categories" class="pill-btn">Categorías</button>
          <button id="btn-live-addons" class="pill-btn">Canales extra</button>
        </div>
      </div>

      ${
        state.liveStatusMessage
          ? `<div class="live-notice-banner">
              <span>${esc(state.liveStatusMessage)}</span>
              <div class="live-notice-actions">
                <button id="btn-live-retry" class="pill-btn compact">↻ Reintentar</button>
                <button id="btn-live-iptv-backup" class="pill-btn compact gold">+800 Canales</button>
              </div>
            </div>`
          : ""
      }

      ${
        state.liveLoading && channels.length === 0
          ? `<div class="center-state"><div class="spinner"></div><span>Cargando canales en vivo…</span></div>`
          : channels.length === 0
            ? `<div class="center-state">
                <p style="font-size:16px;font-weight:600;color:var(--text-primary);">
                  ${
                    favOnly
                      ? "Aún no tienes canales favoritos en esta lista"
                      : "No hay canales disponibles en este filtro"
                  }
                </p>
                <button id="btn-live-reset-filter" class="pill-btn selected">Ver todos los canales</button>
              </div>`
            : `<div class="live-grid">
                ${channels
                  .map((ch) => {
                    const isSel = state.prefs.lastChannelId === ch.id;
                    const isFav = state.favoritesLive.has(ch.id);
                    const initials = (ch.name || "TV").slice(0, 2).toUpperCase();
                    return `
                      <div class="live-card ${isSel ? "selected" : ""}" data-ch-id="${esc(ch.id)}">
                        <div class="live-logo-box">
                          ${
                            ch.logoUrl
                              ? `<img src="${esc(ch.logoUrl)}" alt="${esc(ch.name)}" loading="lazy" onerror="this.style.display='none';this.nextElementSibling.style.display='flex';" />
                                 <span class="live-logo-fallback" style="display:none;">${esc(initials)}</span>`
                              : `<span class="live-logo-fallback">${esc(initials)}</span>`
                          }
                        </div>
                        <div class="live-card-meta">
                          <div class="live-card-name">${esc(ch.name)}</div>
                          <div class="live-card-sub">
                            <span class="live-dot"></span>
                            <span>${esc(ch.category || "En Vivo")}</span>
                          </div>
                        </div>
                        <button
                          class="live-fav-btn ${isFav ? "active" : ""}"
                          data-fav-ch="${esc(ch.id)}"
                          title="${isFav ? "Quitar de favoritos" : "Agregar a favoritos"}"
                          aria-label="Favorito"
                        >
                          ${isFav ? "★" : "☆"}
                        </button>
                      </div>
                    `;
                  })
                  .join("")}
              </div>`
      }
    </div>
  `;

  document.getElementById("btn-live-search")?.addEventListener("click", () => {
    openLiveSearchModal();
  });

  document.getElementById("btn-live-fav-toggle")?.addEventListener("click", async () => {
    await persistPrefs({ liveFavoritesOnly: !state.prefs.liveFavoritesOnly });
    renderLiveScreen();
  });

  document.getElementById("btn-live-sort")?.addEventListener("click", () => {
    cycleFavoriteSortOrder();
  });

  document.getElementById("btn-live-categories")?.addEventListener("click", () => {
    openLiveCategoriesModal();
  });

  document.getElementById("btn-live-addons")?.addEventListener("click", () => {
    openM3uAddonsModal();
  });

  document.getElementById("btn-live-retry")?.addEventListener("click", async () => {
    await invoke("reset_portal_identity").catch(() => {});
    ensureLiveCategoryLoaded(state.activeCategoryId, state.activeCategoryName, true);
  });

  document.getElementById("btn-live-iptv-backup")?.addEventListener("click", async () => {
    try {
      const updated = await invoke("toggle_m3u_source", { sourceId: "latam_spa", enabled: true });
      state.m3uSources = updated || state.m3uSources;
      state.liveChannelsCache.delete("addons");
      state.liveChannelsCache.delete("76182");
      await persistPrefs({ liveFavoritesOnly: false });
      ensureLiveCategoryLoaded("addons", "Canales adicionales", true);
      showToast("Canales adicionales activados");
    } catch (err) {
      showToast("No se pudieron cargar los canales adicionales.");
    }
  });

  document.getElementById("btn-live-reset-filter")?.addEventListener("click", async () => {
    if (state.prefs.liveFavoritesOnly) {
      await persistPrefs({ liveFavoritesOnly: false });
    }
    ensureLiveCategoryLoaded("76182", "Todos", true);
  });

  mainStage.querySelectorAll("[data-fav-ch]").forEach((btn) => {
    btn.addEventListener("click", (e) => {
      e.stopPropagation();
      toggleLiveFavorite(btn.dataset.favCh);
    });
  });

  mainStage.querySelectorAll(".live-card").forEach((card) => {
    card.addEventListener("click", () => {
      const ch = state.allKnownChannels.get(card.dataset.chId);
      if (ch) playLiveChannel(ch);
    });
  });
}

// ── Screen 2: VOD Home Rails ───────────────────────────────────────────────
function groupItemsIntoRails(items) {
  const railsMap = new Map();
  for (const item of items || []) {
    const key = (item.railName || "").trim() || (isSeriesLike(item) ? "Series" : "Catálogo");
    if (!railsMap.has(key)) railsMap.set(key, []);
    railsMap.get(key).push(item);
  }
  return Array.from(railsMap.entries()).map(([title, list]) => ({ title, items: list }));
}

function posterCardHtml(item, opts = {}) {
  const ratingTxt = item.rating > 0 ? `★ ${Number(item.rating).toFixed(1)}` : "";
  const progress = opts.progressPct || 0;
  const rawPoster = (item.posterUrl || "").trim();
  const brokenOrEmpty = !rawPoster || isKnownBrokenImageUrl(rawPoster);
  return `
    <div class="poster-card ${opts.goldHover ? "gold-hover" : ""}" data-vod-id="${esc(item.id)}">
      <div class="poster-frame">
        <img
          data-rescue-vod="${esc(item.id)}"
          data-raw-src="${esc(rawPoster)}"
          ${brokenOrEmpty ? 'style="display:none;"' : `src="${esc(rawPoster)}"`}
          alt="${esc(item.title)}"
          loading="lazy"
        />
        <div class="poster-fallback" ${brokenOrEmpty ? 'style="display:flex;"' : 'style="display:none;"'}>${esc(item.title)}</div>
        ${opts.topLeftBadge ? `<span class="poster-badge-tl">${esc(opts.topLeftBadge)}</span>` : ""}
        ${ratingTxt ? `<span class="poster-badge-tr">${esc(ratingTxt)}</span>` : ""}
        ${
          progress > 0
            ? `<div class="poster-progress-track"><div class="poster-progress-fill" style="width:${Math.min(100, Math.max(4, progress))}%"></div></div>`
            : ""
        }
      </div>
      <div class="poster-title">${esc(item.title)}</div>
      <div class="poster-sub">${esc(opts.subtitle || (item.year > 1900 ? String(item.year) : item.genres?.[0] || ""))}</div>
    </div>
  `;
}

function renderVodHomeScreen() {
  const tab = state.tab;
  const sec = TAB_SECTION_MAP[tab];
  const rawItems = state.allVodByTab[tab] || [];
  const items = sec
    ? rawItems.filter((it) => Array.isArray(it.sections) && it.sections.includes(sec))
    : rawItems;
  const isLoading = state.loadingTabs.has(tab);
  const rails = groupItemsIntoRails(items);
  const showHistory = tab === "featured" && state.history.length > 0;

  mainStage.innerHTML = `
    <div class="vod-home">
      ${
        isLoading && items.length === 0
          ? `<div class="center-state"><div class="spinner"></div><span>Cargando catálogo de ${esc(TAB_TITLE_MAP[tab] || "VOD")}…</span></div>`
          : ""
      }

      ${
        !isLoading && items.length === 0
          ? `<div class="vod-banner">
              <span>No se pudo cargar este catálogo ahora.</span>
              <button id="btn-vod-retry" class="pill-btn compact selected">↻ Reintentar</button>
            </div>`
          : ""
      }

      ${
        showHistory
          ? `<section class="rail-section">
              <div class="rail-header">
                <h2 class="rail-title" style="color:var(--xuper-gold);">Continuar viendo</h2>
              </div>
              <div class="rail-row-wrap">
                <button class="rail-arrow left" data-scroll-dir="-1">‹</button>
                <div class="rail-row">
                  ${state.history
                    .map((entry) => {
                      const pct =
                        entry.durationSecs > 0
                          ? Math.round((entry.positionSecs / entry.durationSecs) * 100)
                          : 8;
                      return posterCardHtml(entry.item, {
                        goldHover: true,
                        progressPct: pct,
                        topLeftBadge: entry.lastEpisodeLabel || null,
                        subtitle:
                          entry.lastEpisodeLabel ||
                          (entry.positionSecs > 5 ? `En ${formatTimecode(entry.positionSecs)}` : ""),
                      });
                    })
                    .join("")}
                </div>
                <button class="rail-arrow right" data-scroll-dir="1">›</button>
              </div>
            </section>`
          : ""
      }

      ${rails
        .map(
          (rail, idx) => `
          <section class="rail-section">
            <div class="rail-header">
              <h2 class="rail-title">${esc(rail.title)}</h2>
              <button class="pill-btn compact" data-see-more="${esc(rail.title)}">Ver más ›</button>
            </div>
            <div class="rail-row-wrap" data-rail-idx="${idx}">
              <button class="rail-arrow left" data-scroll-dir="-1">‹</button>
              <div class="rail-row">
                ${rail.items.slice(0, 14).map((item) => posterCardHtml(item)).join("")}
              </div>
              <button class="rail-arrow right" data-scroll-dir="1">›</button>
            </div>
          </section>
        `
        )
        .join("")}
    </div>
  `;

  document.getElementById("btn-vod-retry")?.addEventListener("click", async () => {
    delete state.allVodByTab[tab];
    await invoke("reset_portal_identity").catch(() => {});
    ensureVodTabLoaded(tab);
  });

  mainStage.querySelectorAll("[data-scroll-dir]").forEach((arrow) => {
    arrow.addEventListener("click", () => {
      const row = arrow.parentElement?.querySelector(".rail-row");
      if (!row) return;
      const dir = Number(arrow.dataset.scrollDir || 1);
      row.scrollBy({ left: dir * 560, behavior: "smooth" });
    });
  });

  mainStage.querySelectorAll("[data-see-more]").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.explorerState = {
        tab,
        railTitle: btn.dataset.seeMore,
        genre: "Todos",
      };
      navigateTo("explorer");
    });
  });

  bindVodPosterClicks(mainStage);
  hydratePosterImages(mainStage);
}

function bindVodPosterClicks(container) {
  const byId = new Map(getAllKnownVodItems().map((it) => [it.id, it]));
  container.querySelectorAll("[data-vod-id]").forEach((card) => {
    card.addEventListener("click", () => {
      const item = byId.get(card.dataset.vodId);
      if (item) openVodDetail(item);
    });
  });
}

// ── Screen 3: Section Explorer Screen ──────────────────────────────────────
function renderExplorerScreen() {
  const { tab, railTitle, genre } = state.explorerState;
  const baseList = (state.allVodByTab[tab] || []).filter(
    (it) => !railTitle || it.railName === railTitle
  );
  const genreSet = new Set(["Todos"]);
  for (const it of baseList) {
    for (const g of it.genres || []) {
      if (g && g.trim()) genreSet.add(g.trim());
    }
  }
  const filtered =
    genre === "Todos"
      ? baseList
      : baseList.filter((it) => (it.genres || []).includes(genre));

  mainStage.innerHTML = `
    <div class="explorer-screen">
      <div class="explorer-header">
        <button id="btn-explorer-back" class="pill-btn">← Volver</button>
        <h1 style="font-size:24px;font-weight:700;">${esc(railTitle || TAB_TITLE_MAP[tab] || "Catálogo")}</h1>
        <span class="badge-count">${filtered.length}</span>
      </div>

      <div class="genre-pills-row">
        ${Array.from(genreSet)
          .slice(0, 14)
          .map(
            (g) => `
            <button class="pill-btn compact ${g === genre ? "selected" : ""}" data-genre="${esc(g)}">
              ${esc(g)}
            </button>
          `
          )
          .join("")}
      </div>

      <div class="grid-cards">
        ${filtered.map((item) => posterCardHtml(item)).join("")}
      </div>
    </div>
  `;

  document.getElementById("btn-explorer-back")?.addEventListener("click", navigateBack);
  mainStage.querySelectorAll("[data-genre]").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.explorerState.genre = btn.dataset.genre;
      renderExplorerScreen();
    });
  });
  bindVodPosterClicks(mainStage);
  hydratePosterImages(mainStage);
}

// ── Screen 4: VOD Detail Screen ────────────────────────────────────────────
function renderVodDetailScreen() {
  const item = state.detailItem;
  if (!item) {
    navigateBack();
    return;
  }

  const seasons = Array.isArray(item.seasons) ? item.seasons : [];
  const safeSIdx = seasons.length > 0 ? Math.min(state.detailSeasonIndex, seasons.length - 1) : -1;
  const currentSeason = safeSIdx >= 0 ? seasons[safeSIdx] : null;

  const displayTitle = currentSeason?.displayTitle || item.title;
  const displayYear = currentSeason?.year > 1900 ? currentSeason.year : item.year;
  const displayRating = currentSeason?.rating > 0 ? currentSeason.rating : item.rating;
  const displayDuration =
    currentSeason?.durationMinutes > 0
      ? currentSeason.durationMinutes
      : currentSeason?.episodes?.[0]?.durationMinutes || item.durationMinutes;
  const displayDirector = currentSeason?.director || item.director;
  const displayGenres = currentSeason?.genres?.length ? currentSeason.genres : item.genres || [];
  const displayCast = currentSeason?.cast?.length ? currentSeason.cast : item.cast || [];
  const displaySynopsis = currentSeason?.synopsis || item.synopsis;
  const displayBackdrop = currentSeason?.backdropUrl || item.backdropUrl || item.posterUrl;

  const hist = getHistoryMap().get(item.id);
  let resumeEpisode = null;
  if (seasons.length > 0) {
    if (hist?.lastEpisodeId) {
      for (const s of seasons) {
        const found = (s.episodes || []).find((e) => e.id === hist.lastEpisodeId);
        if (found) {
          resumeEpisode = found;
          break;
        }
      }
    }
    if (!resumeEpisode) {
      resumeEpisode = currentSeason?.episodes?.[0] || seasons[0]?.episodes?.[0] || null;
    }
  }

  const hasResume = Boolean(hist && (hist.positionSecs >= 3 || hist.lastEpisodeId));
  const resumeFraction =
    hist && hist.durationSecs > 0 && hist.positionSecs >= 3
      ? Math.min(100, Math.max(4, Math.round((hist.positionSecs / hist.durationSecs) * 100)))
      : 0;
  const resumeBannerText = (() => {
    if (!hist) return "";
    const epTag = hist.lastEpisodeLabel || (resumeEpisode ? `T${resumeEpisode.seasonNumber}·E${resumeEpisode.episodeNumber}` : "");
    const t = hist.positionSecs >= 3 ? formatTimecode(hist.positionSecs) : "";
    if (epTag && t) return `Dejado en ${epTag} · min ${t}`;
    if (epTag) return `Último episodio visto: ${epTag}`;
    if (t) return `Dejado en ${t}`;
    return "";
  })();

  const targetEp = hasResume
    ? resumeEpisode
    : currentSeason?.episodes?.[0] || resumeEpisode;
  const playLabel = (() => {
    const t = hist && hist.positionSecs >= 3 ? formatTimecode(hist.positionSecs) : "";
    if (hasResume && targetEp && t) return `▶ Reanudar T${targetEp.seasonNumber}·E${targetEp.episodeNumber} (${t})`;
    if (hasResume && targetEp) return `▶ Reanudar T${targetEp.seasonNumber}·E${targetEp.episodeNumber}`;
    if (t) return `▶ Reanudar (${t})`;
    return "▶ Reproducir";
  })();

  const isInMyList = state.favoritesVod.has(item.id);
  const metaParts = [
    displayYear > 1900 ? String(displayYear) : "",
    formatDurationMinutes(displayDuration),
    displayDirector ? `Dir. ${displayDirector}` : "",
  ].filter(Boolean);

  const seasonSummary = currentSeason
    ? `${currentSeason.title} · ${(currentSeason.episodes || []).length} ${
        (currentSeason.episodes || []).length === 1 ? "episodio" : "episodios"
      }`
    : "";

  const relatedItems = getAllKnownVodItems()
    .filter(
      (cand) =>
        cand.id !== item.id &&
        (cand.kind === item.kind ||
          (cand.genres || []).some((g) => displayGenres.includes(g)))
    )
    .slice(0, 12);

  const rawBackdrop = (displayBackdrop || "").trim();
  const brokenBackdrop = !rawBackdrop || isKnownBrokenImageUrl(rawBackdrop);

  mainStage.innerHTML = `
    <div class="detail-screen">
      <div class="detail-backdrop">
        <img
          data-rescue-vod="${esc(item.id)}"
          data-rescue-wide="1"
          data-raw-src="${esc(rawBackdrop)}"
          ${brokenBackdrop ? 'style="display:none;"' : `src="${esc(rawBackdrop)}"`}
          alt=""
        />
      </div>

      <div class="detail-content">
        <div class="detail-hero-row">
          <div class="detail-info-col">
            <div>
              <button id="btn-detail-back" class="pill-btn">← Volver</button>
            </div>

            <h1 class="detail-title">${esc(displayTitle)}</h1>

            <div class="detail-meta-row">
              ${displayRating > 0 ? `<span class="detail-rating">★ ${Number(displayRating).toFixed(1)}</span>` : ""}
              ${metaParts.length ? `<span>${esc(metaParts.join(" · "))}</span>` : ""}
              ${state.detailLoading ? `<span class="badge-count">Cargando ficha…</span>` : ""}
            </div>

            ${seasonSummary ? `<span class="detail-season-badge">${esc(seasonSummary)}</span>` : ""}

            ${
              displayGenres.length
                ? `<div class="detail-genre-row">
                    ${displayGenres
                      .slice(0, 5)
                      .map((g) => `<span class="detail-genre-chip">${esc(g)}</span>`)
                      .join("")}
                  </div>`
                : ""
            }

            <p class="detail-synopsis">${esc(displaySynopsis || "Sinopsis no disponible.")}</p>

            ${
              displayCast.length
                ? `<p class="detail-cast">Reparto: ${esc(displayCast.join(", "))}</p>`
                : ""
            }
          </div>

          <div id="detail-preview-play" class="detail-preview-box" title="Reproducir en pantalla completa">
            <img
              data-rescue-vod="${esc(item.id)}"
              data-rescue-wide="1"
              data-raw-src="${esc(rawBackdrop)}"
              ${brokenBackdrop ? 'style="display:none;"' : `src="${esc(rawBackdrop)}"`}
              alt="${esc(displayTitle)}"
            />
            <div class="poster-fallback" ${brokenBackdrop ? 'style="display:flex;"' : 'style="display:none;"'}>${esc(displayTitle)}</div>
            <div class="detail-preview-play-pill">▶</div>
            <div class="detail-preview-scrim">
              <strong style="font-size:15px;">${esc(displayTitle)}</strong>
              <span style="font-size:12px;color:var(--text-secondary);">
                ${
                  targetEp
                    ? `T${targetEp.seasonNumber} · E${targetEp.episodeNumber} · ${esc(targetEp.title)}`
                    : esc(formatDurationMinutes(displayDuration) || "Clic para reproducir")
                }
              </span>
            </div>
          </div>
        </div>

        ${
          hasResume && resumeBannerText
            ? `<div class="detail-resume-banner">
                <div class="detail-resume-text">▶ ${esc(resumeBannerText)}</div>
                ${
                  resumeFraction > 0
                    ? `<div class="progress-track-inline"><div class="progress-fill-inline" style="width:${resumeFraction}%"></div></div>`
                    : ""
                }
              </div>`
            : ""
        }

        <div class="detail-actions-row">
          <button id="btn-detail-play" class="pill-btn selected">${esc(playLabel)}</button>
          <button id="btn-detail-mylist" class="pill-btn gold">
            ${isInMyList ? "★ En Mi Lista" : "☆ Mi Lista"}
          </button>
          <button id="btn-detail-subs" class="pill-btn">💬 Subtítulos y Audio</button>
        </div>

        ${
          seasons.length > 0 && currentSeason
            ? `<div style="display:flex;flex-direction:column;gap:12px;">
                <h2 style="font-size:21px;font-weight:700;">Temporadas</h2>
                <div class="genre-pills-row">
                  ${seasons
                    .map(
                      (s, idx) => `
                      <button class="pill-btn compact ${idx === safeSIdx ? "selected" : ""}" data-season-idx="${idx}">
                        ${esc(s.title)}
                      </button>
                    `
                    )
                    .join("")}
                </div>
                <div class="episodes-row">
                  ${(currentSeason.episodes || [])
                    .map((ep, idx) => {
                      const isLast = hist?.lastEpisodeId === ep.id;
                      return `
                        <div class="episode-card ${isLast ? "last-watched" : ""}" data-ep-idx="${idx}">
                          <div class="episode-badge">
                            <span>T${ep.seasonNumber} · E${ep.episodeNumber}</span>
                            ${
                              ep.durationMinutes > 0
                                ? `<span style="color:var(--text-muted);font-weight:600;">${ep.durationMinutes} min</span>`
                                : ""
                            }
                          </div>
                          <div class="episode-title">${esc(ep.title || `Episodio ${ep.episodeNumber}`)}</div>
                          ${ep.synopsis ? `<div class="episode-synopsis">${esc(ep.synopsis)}</div>` : ""}
                        </div>
                      `;
                    })
                    .join("")}
                </div>
              </div>`
            : ""
        }

        ${
          relatedItems.length > 0
            ? `<section class="rail-section">
                <h2 class="rail-title">Títulos Relacionados</h2>
                <div class="rail-row">
                  ${relatedItems.map((rel) => posterCardHtml(rel)).join("")}
                </div>
              </section>`
            : ""
        }
      </div>
    </div>
  `;

  document.getElementById("btn-detail-back")?.addEventListener("click", navigateBack);

  const launchPlay = (ep) => playVod(item, ep || targetEp);
  document.getElementById("btn-detail-play")?.addEventListener("click", () => launchPlay(targetEp));
  document.getElementById("detail-preview-play")?.addEventListener("click", () => launchPlay(targetEp));

  document.getElementById("btn-detail-mylist")?.addEventListener("click", async () => {
    try {
      const updated = await invoke("toggle_favorite_vod", { id: item.id });
      state.favoritesVod = new Set(updated || []);
      const saved = state.favoritesVod.has(item.id);
      showToast(saved ? "Guardado en Mi Lista ★" : "Quitado de Mi Lista");
      renderVodDetailScreen();
    } catch {
      showToast("No se pudo actualizar Mi Lista");
    }
  });

  document.getElementById("btn-detail-subs")?.addEventListener("click", () => {
    openVodAudioSubModal(item.id);
  });

  mainStage.querySelectorAll("[data-season-idx]").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.detailSeasonIndex = Number(btn.dataset.seasonIdx || 0);
      renderVodDetailScreen();
    });
  });

  mainStage.querySelectorAll("[data-ep-idx]").forEach((card) => {
    card.addEventListener("click", () => {
      const ep = currentSeason?.episodes?.[Number(card.dataset.epIdx)];
      if (ep) launchPlay(ep);
    });
  });

  bindVodPosterClicks(mainStage);
  hydratePosterImages(mainStage);
}

// ── Screen 5: Unified Search Screen ────────────────────────────────────────
async function executeSearch(rawQuery) {
  const q = (rawQuery ?? state.searchQuery).trim();
  state.searchQuery = rawQuery ?? state.searchQuery;
  state.searchSubmitted = q;
  if (!q) {
    state.searchRemoteResults = [];
    renderSearchScreen();
    return;
  }
  state.searchLoading = true;
  renderSearchScreen();
  try {
    const remote = await invoke("search_vod", { query: q });
    state.searchRemoteResults = Array.isArray(remote) ? remote : [];
    registerVodItems(state.searchRemoteResults);
  } catch (err) {
    console.warn("search_vod error:", err);
    state.searchRemoteResults = [];
  } finally {
    state.searchLoading = false;
    if (state.screen === "search") renderSearchScreen();
  }
}

function renderSearchScreen() {
  const q = state.searchSubmitted.trim().toLowerCase();
  const poolChannels = getAllPoolChannelsForLive();
  const channelMatches = q
    ? poolChannels.filter(
        (c) =>
          (c.name || "").toLowerCase().includes(q) ||
          (c.category || "").toLowerCase().includes(q)
      )
    : [];

  const vodCombined = new Map();
  for (const it of [...state.searchRemoteResults, ...getAllKnownVodItems()]) {
    if (it?.id && !vodCombined.has(it.id)) vodCombined.set(it.id, it);
  }
  const vodMatches = q
    ? Array.from(vodCombined.values()).filter(
        (it) =>
          (it.title || "").toLowerCase().includes(q) ||
          (it.genres || []).some((g) => g.toLowerCase().includes(q)) ||
          (it.synopsis || "").toLowerCase().includes(q)
      )
    : [];

  const exactMatches = vodMatches.filter((it) => (it.title || "").toLowerCase() === q);
  const movieMatches = vodMatches.filter(
    (it) => (it.title || "").toLowerCase() !== q && !isSeriesLike(it)
  );
  const seriesMatches = vodMatches.filter(
    (it) => (it.title || "").toLowerCase() !== q && isSeriesLike(it)
  );
  const popularItems = getAllKnownVodItems().slice(0, 18);

  mainStage.innerHTML = `
    <div class="search-screen">
      <div class="search-bar-row">
        <button id="btn-search-back" class="pill-btn">← Volver</button>
        <div class="search-input-wrap">
          <input
            id="search-input-field"
            class="cinema-input"
            type="text"
            placeholder="Buscar películas, series, novelas o canales en vivo…"
            value="${esc(state.searchQuery)}"
          />
        </div>
        <button id="btn-search-submit" class="pill-btn selected">🔍 Buscar</button>
        ${
          state.searchQuery
            ? `<button id="btn-search-clear" class="pill-btn">✕ Limpiar</button>`
            : ""
        }
      </div>

      <div class="suggestions-row">
        ${SEARCH_SUGGESTIONS.map(
          (tag) => `<button class="pill-btn compact" data-sug="${esc(tag)}">${esc(tag)}</button>`
        ).join("")}
      </div>

      ${
        state.searchLoading
          ? `<div class="center-state"><div class="spinner"></div><span>Buscando "${esc(state.searchSubmitted)}"…</span></div>`
          : !q
            ? `
              <h2 class="search-group-title gold">Populares</h2>
              <div class="grid-cards">
                ${popularItems.map((it) => posterCardHtml(it)).join("")}
              </div>
            `
            : channelMatches.length === 0 && vodMatches.length === 0
              ? `<div class="center-state">
                  <p style="font-size:17px;color:var(--text-primary);font-weight:600;">
                    No se encontraron resultados para "${esc(state.searchSubmitted)}"
                  </p>
                </div>`
              : `
                ${
                  exactMatches.length > 0
                    ? `<h2 class="search-group-title gold">★ Coincidencias exactas (${exactMatches.length})</h2>
                       <div class="grid-cards">${exactMatches.map((it) => posterCardHtml(it)).join("")}</div>`
                    : ""
                }
                ${
                  channelMatches.length > 0
                    ? `<h2 class="search-group-title">Canales de TV (${channelMatches.length})</h2>
                       <div class="live-grid">
                         ${channelMatches
                           .slice(0, 24)
                           .map(
                             (ch) => `
                             <div class="live-card" data-search-ch="${esc(ch.id)}">
                               <div class="live-logo-box">
                                 ${
                                   ch.logoUrl
                                     ? `<img src="${esc(ch.logoUrl)}" alt="${esc(ch.name)}" loading="lazy" />`
                                     : `<span class="live-logo-fallback">TV</span>`
                                 }
                               </div>
                               <div class="live-card-meta">
                                 <div class="live-card-name">${esc(ch.name)}</div>
                                 <div class="live-card-sub"><span class="live-dot"></span><span>${esc(ch.category || "En Vivo")}</span></div>
                               </div>
                             </div>
                           `
                           )
                           .join("")}
                       </div>`
                    : ""
                }
                ${
                  movieMatches.length > 0
                    ? `<h2 class="search-group-title">Películas (${movieMatches.length})</h2>
                       <div class="grid-cards">${movieMatches.map((it) => posterCardHtml(it)).join("")}</div>`
                    : ""
                }
                ${
                  seriesMatches.length > 0
                    ? `<h2 class="search-group-title">Series y Novelas (${seriesMatches.length})</h2>
                       <div class="grid-cards">${seriesMatches.map((it) => posterCardHtml(it)).join("")}</div>`
                    : ""
                }
              `
      }
    </div>
  `;

  document.getElementById("btn-search-back")?.addEventListener("click", navigateBack);
  const input = document.getElementById("search-input-field");
  input?.addEventListener("input", (e) => {
    state.searchQuery = e.target.value;
  });
  input?.addEventListener("keydown", (e) => {
    if (e.key === "Enter") executeSearch(input.value);
  });
  document.getElementById("btn-search-submit")?.addEventListener("click", () => {
    executeSearch(input?.value ?? state.searchQuery);
  });
  document.getElementById("btn-search-clear")?.addEventListener("click", () => {
    state.searchQuery = "";
    state.searchSubmitted = "";
    state.searchRemoteResults = [];
    renderSearchScreen();
  });
  mainStage.querySelectorAll("[data-sug]").forEach((btn) => {
    btn.addEventListener("click", () => executeSearch(btn.dataset.sug));
  });
  mainStage.querySelectorAll("[data-search-ch]").forEach((card) => {
    card.addEventListener("click", () => {
      const ch = state.allKnownChannels.get(card.dataset.searchCh);
      if (ch) playLiveChannel(ch);
    });
  });
  bindVodPosterClicks(mainStage);
  hydratePosterImages(mainStage);
}

// ── Screen 6: My List Dedicated View ───────────────────────────────────────
function renderMyListScreen() {
  const byId = new Map(getAllKnownVodItems().map((it) => [it.id, it]));
  const histMap = getHistoryMap();
  const orderedIds = Array.from(
    new Set([
      ...state.history.map((h) => h.item?.id).filter(Boolean),
      ...Array.from(state.favoritesVod),
    ])
  );
  const savedItems = orderedIds.map((id) => byId.get(id)).filter(Boolean);

  mainStage.innerHTML = `
    <div class="explorer-screen">
      <div class="explorer-header" style="justify-content:space-between;">
        <div style="display:flex;align-items:center;gap:12px;">
          <button id="btn-mylist-back" class="pill-btn">← Volver</button>
          <h1 style="font-size:24px;font-weight:700;">Mi Lista e Historial</h1>
          <span class="badge-count">${savedItems.length} títulos</span>
        </div>
        ${
          state.history.length > 0
            ? `<button id="btn-mylist-clear-hist" class="pill-btn compact">🗑 Borrar historial</button>`
            : ""
        }
      </div>

      ${
        savedItems.length === 0
          ? `<div class="center-state">
              <p style="font-size:17px;font-weight:700;color:var(--text-primary);">Tu lista aún está vacía</p>
              <p>Guarda títulos en Mi Lista o inicia una reproducción para verlos aquí.</p>
            </div>`
          : `<div class="grid-cards">
              ${savedItems
                .map((it) => {
                  const h = histMap.get(it.id);
                  const pct =
                    h && h.durationSecs > 0 && h.positionSecs >= 3
                      ? Math.round((h.positionSecs / h.durationSecs) * 100)
                      : 0;
                  return `
                    <div style="display:flex;flex-direction:column;gap:6px;">
                      ${posterCardHtml(it, {
                        goldHover: true,
                        progressPct: pct,
                        topLeftBadge: h?.lastEpisodeLabel || null,
                      })}
                      <button class="pill-btn compact" data-remove-saved="${esc(it.id)}">✕ Quitar</button>
                    </div>
                  `;
                })
                .join("")}
            </div>`
      }
    </div>
  `;

  document.getElementById("btn-mylist-back")?.addEventListener("click", navigateBack);
  document.getElementById("btn-mylist-clear-hist")?.addEventListener("click", async () => {
    await invoke("clear_history");
    state.history = [];
    renderMyListScreen();
    showToast("Historial borrado");
  });
  mainStage.querySelectorAll("[data-remove-saved]").forEach((btn) => {
    btn.addEventListener("click", async (e) => {
      e.stopPropagation();
      await removeSavedTitle(btn.dataset.removeSaved);
      renderMyListScreen();
    });
  });
  bindVodPosterClicks(mainStage);
  hydratePosterImages(mainStage);
}

async function removeSavedTitle(mediaId) {
  if (!mediaId) return;
  try {
    if (state.favoritesVod.has(mediaId)) {
      const updatedFavs = await invoke("toggle_favorite_vod", { id: mediaId });
      state.favoritesVod = new Set(updatedFavs || []);
    }
    state.history = await invoke("remove_history_item", { mediaId });
  } catch (err) {
    console.warn("removeSavedTitle error:", err);
  }
}

// ── Screen 7: Exact 2-Column FireTV Settings Screen ────────────────────────
function getSidebarSubtitle(panelId) {
  const p = state.prefs;
  const savedCount = new Set([
    ...state.history.map((h) => h.item?.id).filter(Boolean),
    ...Array.from(state.favoritesVod),
  ]).size;
  const enabledM3u = state.m3uSources.filter((s) => s.isEnabled).length;
  switch (panelId) {
    case "PLAYBACK": {
      const res = p.preferredVodHeight === 0 ? "Auto" : `${p.preferredVodHeight}p`;
      const asp = ASPECT_OPTIONS.find((a) => a.id === p.aspectRatio)?.label || "Normal";
      const conn = p.dnsMode === "API_DOH" ? "Alternativo" : "Estándar";
      return `${res} · ${asp} · ${conn}`;
    }
    case "SUBTITLES":
      return `${p.audioLanguage} · ${p.subtitleEnabled ? "Sub. Activos" : "Sub. Desactivados"}`;
    case "MY_LIST":
      return savedCount === 1 ? "1 título guardado" : `${savedCount} títulos guardados`;
    case "M3U_SOURCES":
      return enabledM3u === 1 ? "1 fuente activa" : `${enabledM3u} fuentes activas`;
    case "DIAGNOSTICS":
      return "Conexión y estado";
    case "ABOUT":
      return state.updateInfo?.hasUpdate
        ? `Nueva ${state.updateInfo.tagName}`
        : `v${state.appVersion} · Autor`;
    default:
      return "";
  }
}

function renderSettingsScreen() {
  const active = state.settingsPanel;
  mainStage.innerHTML = `
    <div class="settings-shell">
      <aside class="settings-sidebar">
        <div class="settings-sidebar-top">
          <button id="btn-settings-back" class="pill-btn compact">← Volver</button>
          <div>
            <div class="settings-sidebar-title">Ajustes</div>
            <div class="settings-sidebar-sub">Centro de control</div>
          </div>
        </div>
        <div class="rail-divider"></div>
        <div class="settings-nav-list">
          ${SETTINGS_PANELS.map(
            (panel) => `
            <button class="settings-nav-item ${panel.id === active ? "active" : ""}" data-panel="${panel.id}">
              <span class="settings-accent-bar"></span>
              <span class="settings-nav-icon">${panel.icon}</span>
              <span class="settings-nav-meta">
                <div class="settings-nav-name">${esc(panel.title)}</div>
                <div class="settings-nav-desc">${esc(getSidebarSubtitle(panel.id))}</div>
              </span>
            </button>
          `
          ).join("")}
        </div>
      </aside>

      <section id="settings-detail-pane" class="settings-detail-pane"></section>
    </div>
  `;

  document.getElementById("btn-settings-back")?.addEventListener("click", navigateBack);
  mainStage.querySelectorAll("[data-panel]").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.settingsPanel = btn.dataset.panel;
      renderSettingsScreen();
    });
  });

  const pane = document.getElementById("settings-detail-pane");
  if (!pane) return;

  switch (active) {
    case "PLAYBACK":
      renderSettingsPlaybackPanel(pane);
      break;
    case "SUBTITLES":
      renderSettingsSubtitlesPanel(pane);
      break;
    case "MY_LIST":
      renderSettingsMyListPanel(pane);
      break;
    case "M3U_SOURCES":
      renderSettingsM3uPanel(pane);
      break;
    case "DIAGNOSTICS":
      renderSettingsDiagnosticsPanel(pane);
      break;
    case "ABOUT":
      renderSettingsAboutPanel(pane);
      break;
  }
}

function renderSettingsPlaybackPanel(pane) {
  const p = state.prefs;
  const currentRes =
    RESOLUTION_OPTIONS.find((r) => r.height === p.preferredVodHeight)?.label ||
    `${p.preferredVodHeight}p`;
  const currentAspect = ASPECT_OPTIONS.find((a) => a.id === p.aspectRatio)?.label || "Normal";
  const chResCount = Object.keys(p.perChannelResolutions || {}).length;

  pane.innerHTML = `
    <div class="settings-panel-header">
      <div class="settings-panel-header-left">
        <div class="settings-header-icon">📺</div>
        <div>
          <div class="settings-panel-title">Reproducción y Pantalla</div>
          <div class="settings-panel-subtitle">Ajusta calidad y formato de imagen</div>
        </div>
      </div>
    </div>

    <div class="settings-group-card">
      <div class="settings-group-head">
        <span class="settings-group-title gold">Resolución Máxima Preferida</span>
        <span class="settings-active-badge">${esc(currentRes)}</span>
      </div>
      <div class="flow-pills">
        ${RESOLUTION_OPTIONS.map(
          (r) => `
          <button class="pill-btn compact ${p.preferredVodHeight === r.height ? "selected" : ""}" data-set-res="${r.height}">
            ${esc(r.recommended ? `${r.label} (Recomendada)` : r.label)}
          </button>
        `
        ).join("")}
        ${
          chResCount > 0
            ? `<button id="btn-reset-ch-res" class="pill-btn compact">Restablecer canales (${chResCount})</button>`
            : ""
        }
      </div>
    </div>

    <div class="settings-group-card">
      <div class="settings-group-head">
        <span class="settings-group-title">Relación de Aspecto</span>
        <span class="settings-active-badge">${esc(currentAspect)}</span>
      </div>
      <div class="flow-pills">
        ${ASPECT_OPTIONS.map(
          (a) => `
          <button class="pill-btn compact ${p.aspectRatio === a.id ? "selected" : ""}" data-set-aspect="${a.id}">
            ${esc(a.badge)}
          </button>
        `
        ).join("")}
      </div>
    </div>

    <div class="settings-group-card">
      <div class="settings-group-head">
        <span class="settings-group-title">Modo de conexión</span>
        <span class="settings-active-badge">${
          p.dnsMode === "API_DOH" ? "Alternativo" : "Estándar"
        }</span>
      </div>
      <p style="font-size:13px;color:var(--text-secondary);">
        ${
          p.dnsMode === "DIRECT"
            ? "Estándar: usa tu conexión normal de internet (más rápida cuando no hay bloqueos)."
            : "Alternativo: usa una ruta privada integrada para evitar bloqueos de red."
        }
      </p>
      <div class="flow-pills">
        <button class="pill-btn compact ${p.dnsMode === "DIRECT" ? "selected" : ""}" data-set-dns="DIRECT">
          Estándar (Por defecto)
        </button>
        <button class="pill-btn compact ${p.dnsMode === "API_DOH" ? "selected" : ""}" data-set-dns="API_DOH">
          Alternativo (Evita bloqueos)
        </button>
      </div>
    </div>
  `;

  pane.querySelectorAll("[data-set-res]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      await persistPrefs({ preferredVodHeight: Number(btn.dataset.setRes) });
      renderSettingsScreen();
    });
  });

  document.getElementById("btn-reset-ch-res")?.addEventListener("click", async () => {
    await persistPrefs({ perChannelResolutions: {} });
    renderSettingsScreen();
    showToast("Resoluciones por canal restablecidas");
  });

  pane.querySelectorAll("[data-set-aspect]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      await persistPrefs({ aspectRatio: btn.dataset.setAspect });
      applyVideoAspectClass();
      renderSettingsScreen();
    });
  });

  pane.querySelectorAll("[data-set-dns]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      try {
        state.prefs = normalizePrefs(await invoke("set_dns_mode", { mode: btn.dataset.setDns }));
        renderSettingsScreen();
        showToast("Modo de conexión actualizado");
      } catch (err) {
        showToast("No se pudo cambiar el modo de conexión.");
      }
    });
  });
}

function getSubtitleStyleProps(cfg) {
  const sizeObj =
    SUBTITLE_SIZE_OPTIONS.find((s) => s.id === cfg.subtitleSize) || SUBTITLE_SIZE_OPTIONS[1];
  const colorObj =
    SUBTITLE_COLOR_OPTIONS.find((c) => c.id === cfg.subtitleColor) || SUBTITLE_COLOR_OPTIONS[0];
  let bgCss = "transparent";
  let shadowCss = "0 1px 4px #000, 0 0 8px #000";
  if (cfg.subtitleBackground === "BOX") {
    bgCss = "rgba(0, 0, 0, 0.92)";
    shadowCss = "none";
  } else if (cfg.subtitleBackground === "OUTLINE") {
    bgCss = "rgba(10, 2, 4, 0.72)";
    shadowCss = "-1px -1px 0 #000, 1px -1px 0 #000, -1px 1px 0 #000, 1px 1px 0 #000";
  }
  return {
    fontSize: `${sizeObj.px}px`,
    color: colorObj.hex,
    background: bgCss,
    textShadow: shadowCss,
    sizeLabel: sizeObj.label,
    colorLabel: colorObj.label,
    bgLabel:
      SUBTITLE_BG_OPTIONS.find((b) => b.id === cfg.subtitleBackground)?.label || "Contorno",
  };
}

function renderSettingsSubtitlesPanel(pane) {
  const p = state.prefs;
  const st = getSubtitleStyleProps(p);

  pane.innerHTML = `
    <div class="settings-panel-header">
      <div class="settings-panel-header-left">
        <div class="settings-header-icon">💬</div>
        <div>
          <div class="settings-panel-title">Subtítulos y Audio</div>
          <div class="settings-panel-subtitle">
            Valores por defecto para todos los VOD (cambiarlos en un título no altera esta configuración)
          </div>
        </div>
      </div>
      <button id="btn-set-subs-toggle" class="pill-btn compact ${p.subtitleEnabled ? "selected" : ""}">
        ${p.subtitleEnabled ? "Activados" : "Desactivados"}
      </button>
    </div>

    <div class="sub-preview-box">
      <span class="sub-preview-label">VISTA PREVIA EN PANTALLA</span>
      <span
        class="sub-preview-sample"
        style="font-size:${st.fontSize};color:${p.subtitleEnabled ? st.color : "var(--text-muted)"};background:${p.subtitleEnabled ? st.background : "transparent"};text-shadow:${p.subtitleEnabled ? st.textShadow : "none"};"
      >
        ${
          p.subtitleEnabled
            ? "Vista previa de subtítulos en pantalla"
            : "Subtítulos desactivados actualmente"
        }
      </span>
    </div>

    <div class="settings-group-card">
      <div class="settings-group-head">
        <span class="settings-group-title gold">Idioma de Audio Preferido</span>
        <span class="settings-active-badge">${esc(p.audioLanguage)}</span>
      </div>
      <div class="flow-pills">
        ${AUDIO_LANGUAGE_OPTIONS.map(
          (lang) => `
          <button class="pill-btn compact ${p.audioLanguage === lang ? "selected" : ""}" data-audio-lang="${esc(lang)}">
            ${esc(lang)}
          </button>
        `
        ).join("")}
      </div>
    </div>

    <div class="settings-group-card">
      <div class="settings-group-head">
        <span class="settings-group-title">Tamaño del Texto</span>
        <span class="settings-active-badge">${esc(st.sizeLabel)}</span>
      </div>
      <div class="flow-pills">
        ${SUBTITLE_SIZE_OPTIONS.map(
          (s) => `
          <button class="pill-btn compact ${p.subtitleSize === s.id ? "selected" : ""}" data-sub-size="${s.id}">
            ${esc(s.label)}
          </button>
        `
        ).join("")}
      </div>
    </div>

    <div class="settings-group-card">
      <div class="settings-group-head">
        <span class="settings-group-title">Color del Texto</span>
        <span class="settings-active-badge">${esc(st.colorLabel)}</span>
      </div>
      <div class="flow-pills">
        ${SUBTITLE_COLOR_OPTIONS.map(
          (c) => `
          <button class="pill-btn compact ${p.subtitleColor === c.id ? "selected" : ""}" data-sub-color="${c.id}">
            ${esc(c.label)}
          </button>
        `
        ).join("")}
      </div>
    </div>

    <div class="settings-group-card">
      <div class="settings-group-head">
        <span class="settings-group-title">Fondo de Subtítulos</span>
        <span class="settings-active-badge">${esc(st.bgLabel)}</span>
      </div>
      <div class="flow-pills">
        ${SUBTITLE_BG_OPTIONS.map(
          (b) => `
          <button class="pill-btn compact ${p.subtitleBackground === b.id ? "selected" : ""}" data-sub-bg="${b.id}">
            ${esc(b.label)}
          </button>
        `
        ).join("")}
      </div>
    </div>
  `;

  document.getElementById("btn-set-subs-toggle")?.addEventListener("click", async () => {
    await persistPrefs({ subtitleEnabled: !state.prefs.subtitleEnabled });
    renderSettingsScreen();
  });
  pane.querySelectorAll("[data-audio-lang]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      await persistPrefs({ audioLanguage: btn.dataset.audioLang });
      renderSettingsScreen();
    });
  });
  pane.querySelectorAll("[data-sub-size]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      await persistPrefs({ subtitleSize: btn.dataset.subSize });
      renderSettingsScreen();
    });
  });
  pane.querySelectorAll("[data-sub-color]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      await persistPrefs({ subtitleColor: btn.dataset.subColor });
      renderSettingsScreen();
    });
  });
  pane.querySelectorAll("[data-sub-bg]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      await persistPrefs({ subtitleBackground: btn.dataset.subBg });
      renderSettingsScreen();
    });
  });
}

function renderSettingsMyListPanel(pane) {
  const byId = new Map(getAllKnownVodItems().map((it) => [it.id, it]));
  const histMap = getHistoryMap();
  const orderedIds = Array.from(
    new Set([
      ...state.history.map((h) => h.item?.id).filter(Boolean),
      ...Array.from(state.favoritesVod),
    ])
  );
  const savedItems = orderedIds.map((id) => byId.get(id)).filter(Boolean);

  pane.innerHTML = `
    <div class="settings-panel-header">
      <div class="settings-panel-header-left">
        <div class="settings-header-icon">🔖</div>
        <div>
          <div class="settings-panel-title">Mi Lista e Historial</div>
          <div class="settings-panel-subtitle">
            Accede rápidamente a tus películas y series guardadas o vistas recientemente
          </div>
        </div>
      </div>
      <div style="display:flex;align-items:center;gap:8px;">
        ${
          state.history.length > 0
            ? `<button id="btn-set-clear-hist" class="pill-btn compact">🗑 Borrar historial</button>`
            : ""
        }
        <span class="settings-active-badge">${savedItems.length} títulos</span>
      </div>
    </div>

    ${
      savedItems.length === 0
        ? `<div class="center-state">
            <p style="font-size:17px;font-weight:700;color:var(--text-primary);">Tu lista aún está vacía</p>
            <p>Inicia una reproducción en cualquier título para guardarlo en tu historial.</p>
          </div>`
        : `<div class="grid-cards">
            ${savedItems
              .map((it) => {
                const h = histMap.get(it.id);
                const pct =
                  h && h.durationSecs > 0 && h.positionSecs >= 3
                    ? Math.round((h.positionSecs / h.durationSecs) * 100)
                    : 0;
                const hint =
                  h?.lastEpisodeLabel && h.positionSecs >= 3
                    ? `${h.lastEpisodeLabel} · ${formatTimecode(h.positionSecs)}`
                    : h?.lastEpisodeLabel || (h?.positionSecs >= 3 ? `Dejado en ${formatTimecode(h.positionSecs)}` : "");
                return `
                  <div style="display:flex;flex-direction:column;gap:6px;">
                    ${posterCardHtml(it, { goldHover: true, progressPct: pct, subtitle: hint })}
                    <button class="pill-btn compact" data-set-remove-saved="${esc(it.id)}">✕ Quitar</button>
                  </div>
                `;
              })
              .join("")}
          </div>`
    }
  `;

  document.getElementById("btn-set-clear-hist")?.addEventListener("click", async () => {
    await invoke("clear_history");
    state.history = [];
    renderSettingsScreen();
    showToast("Historial borrado");
  });

  pane.querySelectorAll("[data-set-remove-saved]").forEach((btn) => {
    btn.addEventListener("click", async (e) => {
      e.stopPropagation();
      await removeSavedTitle(btn.dataset.setRemoveSaved);
      renderSettingsScreen();
    });
  });

  bindVodPosterClicks(pane);
  hydratePosterImages(pane);
}

function renderSettingsM3uPanel(pane) {
  pane.innerHTML = `
    <div class="settings-panel-header">
      <div class="settings-panel-header-left">
        <div class="settings-header-icon">📡</div>
        <div>
          <div class="settings-panel-title">Canales adicionales</div>
          <div class="settings-panel-subtitle">
            ${esc(state.m3uStatusMsg || "Activa paquetes de canales o agrega tus propias listas")}
          </div>
        </div>
      </div>
    </div>

    <div class="settings-group-card">
      <div class="settings-group-head">
        <span class="settings-group-title gold">Agregar nueva lista</span>
        ${state.m3uBusy ? `<span style="color:var(--xuper-gold);font-size:12px;">Cargando…</span>` : ""}
      </div>
      <div style="display:flex;gap:8px;flex-wrap:wrap;">
        <input id="set-m3u-name" class="cinema-input" style="flex:0.45;min-width:160px;" placeholder="Nombre (ej. Mi Lista)" />
        <input id="set-m3u-url" class="cinema-input" style="flex:1;min-width:220px;" value="https://" placeholder="https://ejemplo.com/canales" />
        <button id="btn-set-m3u-add" class="pill-btn selected">+ Agregar</button>
      </div>
    </div>

    ${state.m3uSources
      .map(
        (src) => `
      <div class="m3u-row ${src.isEnabled ? "enabled" : ""}">
        <span class="m3u-dot"></span>
        <div style="flex:1;min-width:0;">
          <div style="font-family:Outfit,sans-serif;font-weight:700;font-size:15px;">${esc(src.name)}</div>
          <div style="font-size:12.5px;color:var(--text-secondary);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">
            ${esc(src.description)}${src.channelCount > 0 ? ` · ${src.channelCount} canales` : ""}
          </div>
        </div>
        <button class="pill-btn compact ${src.isEnabled ? "selected" : ""}" data-m3u-toggle="${esc(src.id)}">
          ${src.isEnabled ? "Activada" : "Activar"}
        </button>
        ${
          !src.isPreset
            ? `<button class="pill-btn compact" data-m3u-remove="${esc(src.id)}">Quitar</button>`
            : ""
        }
      </div>
    `
      )
      .join("")}
  `;

  document.getElementById("btn-set-m3u-add")?.addEventListener("click", async () => {
    const name = document.getElementById("set-m3u-name")?.value?.trim() || "Mi lista";
    const url = document.getElementById("set-m3u-url")?.value?.trim() || "";
    if (!url.startsWith("http://") && !url.startsWith("https://")) {
      showToast("Ingresa una dirección web válida");
      return;
    }
    state.m3uBusy = true;
    state.m3uStatusMsg = `Descargando ${name}…`;
    renderSettingsScreen();
    try {
      const res = await invoke("add_custom_m3u", { name, url });
      state.m3uSources = res.sources || state.m3uSources;
      state.liveChannelsCache.delete("addons");
      state.liveChannelsCache.delete("76182");
      state.m3uStatusMsg = `${name} agregada (${res.channels?.length || 0} canales)`;
      showToast(state.m3uStatusMsg);
    } catch (err) {
      state.m3uStatusMsg = "No se pudo agregar la lista de canales.";
      showToast(state.m3uStatusMsg);
    } finally {
      state.m3uBusy = false;
      renderSettingsScreen();
    }
  });

  pane.querySelectorAll("[data-m3u-toggle]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const id = btn.dataset.m3uToggle;
      const src = state.m3uSources.find((s) => s.id === id);
      if (!src) return;
      state.m3uBusy = true;
      state.m3uStatusMsg = `${src.isEnabled ? "Desactivando" : "Cargando"} ${src.name}…`;
      renderSettingsScreen();
      try {
        state.m3uSources = await invoke("toggle_m3u_source", {
          sourceId: id,
          enabled: !src.isEnabled,
        });
        state.liveChannelsCache.delete("addons");
        state.liveChannelsCache.delete("76182");
        state.m3uStatusMsg = "Canales adicionales actualizados";
      } catch (err) {
        state.m3uStatusMsg = "No se pudo actualizar esta lista.";
        showToast(state.m3uStatusMsg);
      } finally {
        state.m3uBusy = false;
        renderSettingsScreen();
      }
    });
  });

  pane.querySelectorAll("[data-m3u-remove]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      try {
        state.m3uSources = await invoke("remove_m3u_source", { sourceId: btn.dataset.m3uRemove });
        state.liveChannelsCache.delete("addons");
        state.liveChannelsCache.delete("76182");
        renderSettingsScreen();
      } catch (err) {
        showToast("No se pudo quitar esta lista.");
      }
    });
  });
}

function renderSettingsDiagnosticsPanel(pane) {
  const diag = state.diagnosticsResult;
  const st = state.portalStatus || {};

  pane.innerHTML = `
    <div class="settings-panel-header">
      <div class="settings-panel-header-left">
        <div class="settings-header-icon">🩺</div>
        <div>
          <div class="settings-panel-title">Estado de Conexión</div>
          <div class="settings-panel-subtitle">Comprueba tu internet y el acceso al contenido</div>
        </div>
      </div>
    </div>

    <div class="flow-pills">
      <button id="btn-diag-run" class="pill-btn selected">
        ${state.diagnosticsLoading ? "Analizando…" : "🩺 Probar conexión"}
      </button>
      <button id="btn-diag-reset-id" class="pill-btn gold">↻ Actualizar conexión</button>
    </div>

    <div class="diag-row ${st.ready ? "healthy" : "unhealthy"}">
      <span class="diag-dot"></span>
      <div style="flex:1;">
        <div style="font-weight:700;">Servicio Principal</div>
        <div style="font-size:12.5px;color:var(--text-secondary);">
          ${esc(st.ready ? "Conectado y operativo" : "Estableciendo conexión…")}
        </div>
      </div>
      <span class="settings-active-badge">${st.ready ? "Activo" : "Conectando"}</span>
    </div>

    ${
      state.diagnosticsLoading
        ? `<div class="settings-group-card"><div style="display:flex;align-items:center;gap:12px;"><div class="spinner" style="width:22px;height:22px;"></div><span>Comprobando acceso a internet y disponibilidad del contenido…</span></div></div>`
        : diag
          ? `
            <div class="diag-row ${diag.hasInternet ? "healthy" : "unhealthy"}">
              <span class="diag-dot"></span>
              <div style="flex:1;">
                <div style="font-weight:700;">Conexión a Internet</div>
                <div style="font-size:12.5px;color:var(--text-secondary);">${esc(diag.summary)}</div>
              </div>
              <span class="settings-active-badge">${diag.latencyMs}ms</span>
            </div>
            <div class="diag-row ${diag.dohWorking ? "healthy" : "unhealthy"}">
              <span class="diag-dot"></span>
              <div style="flex:1;">
                <div style="font-weight:700;">Ruta de conexión (${diag.dnsMode === "API_DOH" ? "Alternativa" : "Estándar"})</div>
                <div style="font-size:12.5px;color:var(--text-secondary);">Protección contra bloqueos de red</div>
              </div>
              <span class="settings-active-badge">${diag.dohWorking ? "OK" : "Sin respuesta"}</span>
            </div>
            <div class="diag-row ${diag.portalReachable ? "healthy" : "unhealthy"}">
              <span class="diag-dot"></span>
              <div style="flex:1;">
                <div style="font-weight:700;">Catálogo Multimedia y TV en Vivo</div>
                <div style="font-size:12.5px;color:var(--text-secondary);">Disponibilidad del contenido</div>
              </div>
              <span class="settings-active-badge">${diag.portalReachable ? "Accesible" : "Limitado"}</span>
            </div>
          `
          : `<div class="settings-group-card">
              <p style="font-size:13.5px;color:var(--text-secondary);">
                Pulsa 'Probar conexión' para verificar el acceso a internet. Si un canal o video falla, la conexión se renovará automáticamente al reintentar.
              </p>
            </div>`
    }
  `;

  document.getElementById("btn-diag-run")?.addEventListener("click", async () => {
    if (state.diagnosticsLoading) return;
    state.diagnosticsLoading = true;
    renderSettingsScreen();
    try {
      state.diagnosticsResult = await invoke("run_network_check");
    } catch (err) {
      showToast("No se pudo completar la prueba de conexión.");
    } finally {
      state.diagnosticsLoading = false;
      renderSettingsScreen();
    }
  });

  document.getElementById("btn-diag-reset-id")?.addEventListener("click", async () => {
    try {
      state.portalStatus = await invoke("reset_portal_identity");
      renderSettingsScreen();
      showToast("Conexión actualizada");
    } catch (err) {
      showToast("No se pudo actualizar la conexión.");
    }
  });
}

function renderSettingsAboutPanel(pane) {
  const up = state.updateInfo;
  pane.innerHTML = `
    <div class="settings-panel-header">
      <div class="settings-panel-header-left">
        <div class="settings-header-icon">ℹ</div>
        <div>
          <div class="settings-panel-title">Mi TV +</div>
          <div class="settings-panel-subtitle">Versión ${esc(state.appVersion)} · EXE</div>
        </div>
      </div>
      <span class="settings-active-badge">v${esc(state.appVersion)}</span>
    </div>

    <div class="about-dev-card">
      <img src="assets/img/img_dev_rafael.jpg" alt="Rafael Angel Avila Tejeda" class="about-dev-avatar" />
      <div>
        <div class="about-dev-tag">DESARROLLADOR</div>
        <div class="about-dev-name">Rafael Angel Avila Tejeda</div>
        <div class="about-dev-role">Pediatra | Locutor | Developer | CL8RAV</div>
      </div>
    </div>

    <div class="settings-group-card">
      <div class="settings-group-head">
        <span class="settings-group-title">Acerca de la aplicación</span>
      </div>
      <p style="font-size:13.5px;color:var(--text-primary);line-height:1.45;">
        Mi TV + es un reproductor nativo de televisión en vivo y video bajo demanda en español con carga rápida y control de calidad.
      </p>
      <p style="font-size:12.5px;color:var(--text-secondary);line-height:1.45;">
        Las transmisiones pueden dejar de funcionar en cualquier momento si la fuente las retira o cambia. Esta aplicación solo actúa como reproductor y no aloja ni distribuye contenido alguno.
      </p>
      <p style="font-size:12px;color:var(--text-muted);line-height:1.45;">
        Aviso: algunos contenidos pueden no estar disponibles por restricciones geográficas o cambios temporales en el servidor de origen. Si una señal no carga, prueba con otra.
      </p>
    </div>

    <div class="settings-group-card">
      <div class="settings-group-head">
        <span class="settings-group-title gold">Actualización de Mi TV +</span>
      </div>
      <p style="font-size:13px;color:${up?.hasUpdate ? "var(--live-emerald)" : "var(--text-secondary)"};">
        ${esc(up?.message || "Verifica si existe una nueva versión oficial disponible.")}
      </p>
      <div class="flow-pills">
        <button id="btn-check-update" class="pill-btn ${up?.hasUpdate ? "selected" : ""}">
          ${
            state.updateInstalling
              ? "Descargando instalador…"
              : state.updateChecking
                ? "Buscando…"
                : up?.hasUpdate
                  ? `⬇ Descargar e instalar ${esc(up.tagName)}`
                  : "↻ Buscar actualización"
          }
        </button>
      </div>
    </div>
  `;

  document.getElementById("btn-check-update")?.addEventListener("click", async () => {
    if (state.updateChecking || state.updateInstalling) return;
    if (state.updateInfo?.hasUpdate && state.updateInfo?.url) {
      state.updateInstalling = true;
      renderSettingsScreen();
      try {
        await invoke("download_and_install_update", {
          url: state.updateInfo.url,
          assetApiUrl: state.updateInfo.assetApiUrl || null,
          tagName: state.updateInfo.tagName || null,
        });
        showToast("Instalador descargado e iniciado");
      } catch (err) {
        showToast("Abriendo descarga en el navegador…");
        window.open(state.updateInfo.url, "_blank");
      } finally {
        state.updateInstalling = false;
        renderSettingsScreen();
      }
      return;
    }
    state.updateChecking = true;
    renderSettingsScreen();
    try {
      state.updateInfo = await invoke("check_app_update");
      showToast(state.updateInfo?.message || "Verificación completada");
    } catch (err) {
      showToast("No se pudo consultar si hay actualizaciones.");
    } finally {
      state.updateChecking = false;
      renderSettingsScreen();
    }
  });
}

// ── General Modals (Live Categories, Addons M3U, Live Search, VOD Audio/Subs) ─
function closeModal() {
  modalRoot.classList.add("hidden");
  modalRoot.innerHTML = "";
}

function openModalHtml(title, bodyHtml) {
  modalRoot.innerHTML = `
    <div class="modal-card">
      <div class="modal-header">
        <h2 style="font-size:20px;font-weight:700;">${esc(title)}</h2>
        <button id="btn-modal-close" class="pill-btn compact">✕ Cerrar</button>
      </div>
      <div class="modal-body">${bodyHtml}</div>
    </div>
  `;
  modalRoot.classList.remove("hidden");
  document.getElementById("btn-modal-close")?.addEventListener("click", closeModal);
}

modalRoot.addEventListener("click", (e) => {
  if (e.target === modalRoot) closeModal();
});

async function openLiveCategoriesModal() {
  if (state.liveCategories.length === 0) {
    state.liveCategories = await invoke("get_live_categories").catch(() => []);
  }
  const cats = state.liveCategories;
  openModalHtml(
    "Categorías de TV",
    `<div class="categories-grid">
      ${cats
        .map(
          (c) => `
        <button class="pill-btn ${state.activeCategoryId === c.id ? "selected" : ""}" data-pick-cat="${esc(c.id)}" data-pick-name="${esc(c.name)}">
          ${esc(c.name)}
        </button>
      `
        )
        .join("")}
    </div>`
  );
  modalRoot.querySelectorAll("[data-pick-cat]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      if (state.prefs.liveFavoritesOnly) {
        await persistPrefs({ liveFavoritesOnly: false });
      }
      const id = btn.dataset.pickCat;
      const name = btn.dataset.pickName;
      closeModal();
      ensureLiveCategoryLoaded(id, name);
    });
  });
}

function openM3uAddonsModal() {
  openModalHtml(
    "Canales adicionales",
    `
      <div style="display:flex;gap:8px;flex-wrap:wrap;">
        <input id="modal-m3u-name" class="cinema-input" style="flex:0.45;min-width:140px;" placeholder="Nombre" />
        <input id="modal-m3u-url" class="cinema-input" style="flex:1;min-width:200px;" value="https://" />
        <button id="btn-modal-m3u-add" class="pill-btn selected">+ Agregar</button>
      </div>
      ${state.m3uSources
        .map(
          (src) => `
          <div class="m3u-row ${src.isEnabled ? "enabled" : ""}">
            <span class="m3u-dot"></span>
            <div style="flex:1;min-width:0;">
              <div style="font-weight:700;">${esc(src.name)}</div>
              <div style="font-size:12px;color:var(--text-secondary);">${esc(src.description)}</div>
            </div>
            <button class="pill-btn compact ${src.isEnabled ? "selected" : ""}" data-modal-m3u-toggle="${esc(src.id)}">
              ${src.isEnabled ? "Activada" : "Activar"}
            </button>
          </div>
        `
        )
        .join("")}
    `
  );
  document.getElementById("btn-modal-m3u-add")?.addEventListener("click", async () => {
    const name = document.getElementById("modal-m3u-name")?.value?.trim() || "Mi lista";
    const url = document.getElementById("modal-m3u-url")?.value?.trim() || "";
    try {
      const res = await invoke("add_custom_m3u", { name, url });
      state.m3uSources = res.sources || state.m3uSources;
      state.liveChannelsCache.delete("addons");
      state.liveChannelsCache.delete("76182");
      closeModal();
      ensureLiveCategoryLoaded("addons", "Canales adicionales", true);
      showToast("Lista de canales agregada");
    } catch (err) {
      showToast("No se pudo agregar la lista de canales.");
    }
  });
  modalRoot.querySelectorAll("[data-modal-m3u-toggle]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const id = btn.dataset.modalM3uToggle;
      const src = state.m3uSources.find((s) => s.id === id);
      if (!src) return;
      try {
        state.m3uSources = await invoke("toggle_m3u_source", {
          sourceId: id,
          enabled: !src.isEnabled,
        });
        state.liveChannelsCache.delete("addons");
        state.liveChannelsCache.delete("76182");
        closeModal();
        ensureLiveCategoryLoaded(state.activeCategoryId, state.activeCategoryName, true);
      } catch (err) {
        showToast("No se pudo actualizar esta lista.");
      }
    });
  });
}

function openLiveSearchModal() {
  const pool = getAllPoolChannelsForLive();
  openModalHtml(
    "Buscar Canal de TV",
    `
      <input id="modal-live-q" class="cinema-input" placeholder="Escribe nombre o país del canal…" autofocus />
      <div id="modal-live-results" class="live-grid" style="grid-template-columns:repeat(2,minmax(0,1fr));"></div>
    `
  );
  const resEl = document.getElementById("modal-live-results");
  const input = document.getElementById("modal-live-q");
  const draw = (term) => {
    const q = (term || "").trim().toLowerCase();
    const list = (q ? pool.filter((c) => (c.name || "").toLowerCase().includes(q) || (c.category || "").toLowerCase().includes(q)) : pool).slice(0, 40);
    resEl.innerHTML = list
      .map(
        (ch) => `
        <div class="live-card" data-modal-ch="${esc(ch.id)}">
          <div class="live-logo-box">
            ${ch.logoUrl ? `<img src="${esc(ch.logoUrl)}" alt="" />` : `<span class="live-logo-fallback">TV</span>`}
          </div>
          <div class="live-card-meta">
            <div class="live-card-name">${esc(ch.name)}</div>
            <div class="live-card-sub"><span class="live-dot"></span><span>${esc(ch.category || "En Vivo")}</span></div>
          </div>
        </div>
      `
      )
      .join("");
    resEl.querySelectorAll("[data-modal-ch]").forEach((card) => {
      card.addEventListener("click", () => {
        const ch = state.allKnownChannels.get(card.dataset.modalCh);
        closeModal();
        if (ch) playLiveChannel(ch);
      });
    });
  };
  input?.addEventListener("input", (e) => draw(e.target.value));
  draw("");
}

function openVodAudioSubModal(vodId) {
  const cfg = effectiveVodPrefs(vodId);
  const saveVodOv = async (patch) => {
    const nextOv = { ...(state.prefs.perVodOverrides?.[vodId] || {}), ...patch };
    const allOv = { ...(state.prefs.perVodOverrides || {}), [vodId]: nextOv };
    await persistPrefs({ perVodOverrides: allOv });
    openVodAudioSubModal(vodId);
  };

  openModalHtml(
    "Audio y Subtítulos",
    `
      <div class="settings-group-card">
        <div class="settings-group-head">
          <span class="settings-group-title gold">Subtítulos</span>
          <button id="btn-m-sub-toggle" class="pill-btn compact ${cfg.subtitleEnabled ? "selected" : ""}">
            ${cfg.subtitleEnabled ? "Activados" : "Desactivados"}
          </button>
        </div>
      </div>

      <div class="settings-group-card">
        <span class="settings-group-title">Audio</span>
        <div class="flow-pills">
          ${AUDIO_LANGUAGE_OPTIONS.map(
            (l) => `<button class="pill-btn compact ${cfg.audioLanguage === l ? "selected" : ""}" data-m-audio="${esc(l)}">${esc(l)}</button>`
          ).join("")}
        </div>
      </div>

      <div class="settings-group-card">
        <span class="settings-group-title">Tamaño</span>
        <div class="flow-pills">
          ${SUBTITLE_SIZE_OPTIONS.map(
            (s) => `<button class="pill-btn compact ${cfg.subtitleSize === s.id ? "selected" : ""}" data-m-size="${s.id}">${esc(s.label)}</button>`
          ).join("")}
        </div>
      </div>

      <div class="settings-group-card">
        <span class="settings-group-title">Color</span>
        <div class="flow-pills">
          ${SUBTITLE_COLOR_OPTIONS.map(
            (c) => `<button class="pill-btn compact ${cfg.subtitleColor === c.id ? "selected" : ""}" data-m-color="${c.id}">${esc(c.label)}</button>`
          ).join("")}
        </div>
      </div>

      <div class="settings-group-card">
        <span class="settings-group-title">Fondo</span>
        <div class="flow-pills">
          ${SUBTITLE_BG_OPTIONS.map(
            (b) => `<button class="pill-btn compact ${cfg.subtitleBackground === b.id ? "selected" : ""}" data-m-bg="${b.id}">${esc(b.label)}</button>`
          ).join("")}
        </div>
      </div>
    `
  );
  document.getElementById("btn-m-sub-toggle")?.addEventListener("click", () => saveVodOv({ subtitleEnabled: !cfg.subtitleEnabled }));
  modalRoot.querySelectorAll("[data-m-audio]").forEach((b) => b.addEventListener("click", () => saveVodOv({ audioLanguage: b.dataset.mAudio })));
  modalRoot.querySelectorAll("[data-m-size]").forEach((b) => b.addEventListener("click", () => saveVodOv({ subtitleSize: b.dataset.mSize })));
  modalRoot.querySelectorAll("[data-m-color]").forEach((b) => b.addEventListener("click", () => saveVodOv({ subtitleColor: b.dataset.mColor })));
  modalRoot.querySelectorAll("[data-m-bg]").forEach((b) => b.addEventListener("click", () => saveVodOv({ subtitleBackground: b.dataset.mBg })));
}

// ── Cinema Player Engine (Live + Fixed VOD + Codec Fallback + Subtitles) ───
function applyVideoAspectClass() {
  videoEl.className = "";
  switch (state.prefs.aspectRatio) {
    case "COVER":
      videoEl.classList.add("aspect-cover");
      break;
    case "FILL_16_9":
      videoEl.classList.add("aspect-fill-16-9");
      break;
    case "RATIO_4_3":
      videoEl.classList.add("aspect-4-3");
      break;
    default:
      videoEl.classList.add("aspect-contain");
  }
}

function showPlayerLoader(show, msg = "Conectando transmisión…", artworkUrl = "") {
  if (show) {
    playerLoaderText.textContent = msg;
    playerLoaderImg.src = artworkUrl || "assets/img/splash_mitvplus.png";
    playerLoader.classList.remove("hidden");
  } else {
    playerLoader.classList.add("hidden");
  }
}

function showPlayerError(title, msg) {
  showPlayerLoader(false);
  playerErrorTitle.textContent = title || "Señal no disponible";
  playerErrorMsg.textContent = msg || "No se pudo reproducir este contenido.";
  playerErrorCard.classList.remove("hidden");
}

function hidePlayerError() {
  playerErrorCard.classList.add("hidden");
}

function resetVideoElement() {
  clearTimeout(state.player.stallTimer);
  if (state.player.hls) {
    try {
      state.player.hls.destroy();
    } catch {}
    state.player.hls = null;
  }
  try {
    videoEl.pause();
    videoEl.removeAttribute("src");
    videoEl.load();
  } catch {}
  state.player.subtitlesCues = [];
  playerSubtitles.textContent = "";
  playerSubtitles.classList.add("hidden");
}

function variantMimeType(variant, fallbackMime = "video/mp4") {
  const c = (variant?.container || "").toLowerCase();
  if (c === "ts") return "video/mp2t";
  if (c === "m3u8") return "application/x-mpegurl";
  if (c === "mp4") return "video/mp4";
  const u = (variant?.streamUrl || "").toLowerCase();
  if (u.includes(".m3u8")) return "application/x-mpegurl";
  if (u.includes(".ts") && !u.includes(".m3u8")) return "video/mp2t";
  return fallbackMime || "video/mp4";
}

function isVariantBrowserPlayable(v, fallbackMime = "") {
  if (!v) return false;
  const container = (v.container || "").toLowerCase();
  const mime = (fallbackMime || "").toLowerCase();
  if (container === "ts" || container === "mkv" || container === "avi") return false;
  if (!container && mime === "video/mp2t") return false;
  const codec = (v.codec || "").toLowerCase();
  if (codec.includes("265") || codec.includes("hevc") || codec.includes("hvc1") || codec.includes("hev1")) {
    const canHevc =
      videoEl.canPlayType('video/mp4; codecs="hev1.1.6.L93.B0"') === "probably" ||
      videoEl.canPlayType('video/mp4; codecs="hvc1.1.6.L93.B0"') === "probably";
    if (!canHevc) return false;
  }
  const audio = `${v.audioCodec || ""} ${v.audioInfo || ""} ${v.label || ""}`.toLowerCase();
  if (
    audio.includes("ac3") ||
    audio.includes("ac-3") ||
    audio.includes("eac3") ||
    audio.includes("ec-3") ||
    audio.includes("dolby") ||
    audio.includes("dts") ||
    audio.includes("truehd") ||
    audio.includes("mlp")
  ) {
    return false;
  }
  return true;
}

function rankPlayableVariantIndices(variants, fallbackMime = "") {
  if (!Array.isArray(variants) || variants.length === 0) return [];
  const prefH = Number(state.prefs.preferredVodHeight) || 720;
  const scored = variants.map((v, idx) => {
    const playable = isVariantBrowserPlayable(v, fallbackMime);
    const container = (v.container || "").toLowerCase();
    const codec = (v.codec || "").toLowerCase();
    const audio = `${v.audioCodec || ""} ${v.audioInfo || ""} ${v.label || ""}`.toLowerCase();
    const url = (v.streamUrl || "").toLowerCase();
    let score = playable ? -50000 : 0;
    if (codec.includes("265") || codec.includes("hevc") || codec.includes("hvc1") || codec.includes("hev1")) {
      score += 15000;
    }
    if (
      audio.includes("ac3") ||
      audio.includes("ac-3") ||
      audio.includes("eac3") ||
      audio.includes("ec-3") ||
      audio.includes("dolby") ||
      audio.includes("dts") ||
      audio.includes("truehd") ||
      audio.includes("mlp")
    ) {
      score += 15000;
    }
    if (container === "ts" || container === "mkv" || container === "avi" || url.includes(".mkv") || url.includes(".avi")) {
      score += 20000;
    } else if (container === "mp4" || url.includes(".mp4")) {
      score -= 300;
    } else if (container === "m3u8" || url.includes(".m3u8")) {
      score -= 200;
    }
    const h = Number(v.height) || 0;
    if (prefH > 0 && h > 0) {
      score += Math.abs(h - prefH);
    }
    return { idx, score };
  });
  scored.sort((a, b) => a.score - b.score);
  return scored.map((s) => s.idx);
}

function updatePlayerFavButton() {
  const btn = document.getElementById("btn-player-fav-live");
  if (!btn) return;
  if (state.player.mode === "live" && state.player.channel) {
    const isFav = state.favoritesLive.has(state.player.channel.id);
    btn.classList.remove("hidden");
    btn.classList.toggle("active", isFav);
    btn.textContent = isFav ? "★" : "☆";
  } else {
    btn.classList.add("hidden");
  }
}

function openPlayerShell(title, subtitle, artworkUrl, isVod) {
  state.player.open = true;
  state.player.drawerOpen = null;
  state.player.settingsModalOpen = false;
  playerDrawerChannel.classList.add("hidden");
  playerDrawerEpisodes.classList.add("hidden");
  playerSettingsModal.classList.add("hidden");
  hidePlayerError();

  document.getElementById("player-title").textContent = title || "Reproduciendo";
  document.getElementById("player-subtitle").textContent = subtitle || "";

  document.getElementById("player-seek-row").classList.toggle("hidden", !isVod);
  document.getElementById("btn-seek-back").classList.toggle("hidden", !isVod);
  document.getElementById("btn-seek-fwd").classList.toggle("hidden", !isVod);

  const hasEpList = isVod && Array.isArray(state.player.vodItem?.seasons) && state.player.vodItem.seasons.length > 0;
  const drawerBtn = document.getElementById("btn-player-drawer");
  if (!isVod) {
    drawerBtn.textContent = "📺 Canales";
    drawerBtn.classList.remove("hidden");
    document.getElementById("btn-player-prev").classList.remove("hidden");
    document.getElementById("btn-player-next").classList.remove("hidden");
  } else if (hasEpList) {
    drawerBtn.textContent = "🎞 Episodios";
    drawerBtn.classList.remove("hidden");
    document.getElementById("btn-player-prev").classList.remove("hidden");
    document.getElementById("btn-player-next").classList.remove("hidden");
  } else {
    drawerBtn.classList.add("hidden");
    document.getElementById("btn-player-prev").classList.add("hidden");
    document.getElementById("btn-player-next").classList.add("hidden");
  }

  updatePlayerFavButton();
  applyVideoAspectClass();
  videoEl.volume = Number.isFinite(state.prefs.volume) ? state.prefs.volume : 1.0;
  document.getElementById("player-volume").value = String(videoEl.volume);

  playerModal.classList.remove("hidden");
  showPlayerLoader(true, "Resolviendo señal…", artworkUrl);
  bumpHudVisibility();
}

function closePlayer() {
  saveVodProgressNow();
  clearInterval(state.player.historySaveTimer);
  clearTimeout(state.player.hudTimer);
  state.player.open = false;
  state.player.playbackAttemptId++;
  resetVideoElement();
  playerModal.classList.add("hidden");
  if (document.fullscreenElement) {
    document.exitFullscreen().catch(() => {});
  }
  renderCurrentScreen();
}

function bumpHudVisibility() {
  playerHud.classList.remove("hud-hidden");
  clearTimeout(state.player.hudTimer);
  if (!state.player.drawerOpen && !state.player.settingsModalOpen && !videoEl.paused) {
    state.player.hudTimer = setTimeout(() => {
      if (state.player.open && !state.player.drawerOpen && !state.player.settingsModalOpen && !videoEl.paused) {
        playerHud.classList.add("hud-hidden");
      }
    }, 4200);
  }
}

async function playLiveChannel(channel, opts = {}) {
  if (!channel) return;
  const attemptId = ++state.player.playbackAttemptId;
  state.player.mode = "live";
  state.player.channel = channel;
  state.player.vodItem = null;
  state.player.episode = null;
  state.player.triedVariantIndices = new Set();
  state.player.backupCursor = 0;
  state.player.usedIdentityReset = Boolean(opts.autoReset);
  state.player.pendingSeekSecs = 0;

  await persistPrefs({ lastChannelId: channel.id });
  openPlayerShell(channel.name, channel.category || "En Vivo", channel.logoUrl, false);

  try {
    const chPrefH =
      state.prefs.perChannelResolutions?.[channel.id] ?? state.prefs.preferredVodHeight;
    const resolved = await invoke("resolve_live_play", {
      streamUrl: channel.streamUrl || "",
      channelCode: channel.channelCode || "",
      isTvPlus: Boolean(channel.isTvPlus),
      force: Boolean(opts.force),
      trackIndex: typeof opts.trackIndex === "number" ? opts.trackIndex : null,
      preferredHeight: chPrefH,
      autoReset: Boolean(opts.autoReset),
    });
    if (attemptId !== state.player.playbackAttemptId || !state.player.open) return;
    attachResolvedAndPlay(resolved, attemptId, channel.logoUrl);
  } catch (err) {
    if (attemptId !== state.player.playbackAttemptId || !state.player.open) return;
    if (!state.player.usedIdentityReset && (channel.isPortal || channel.channelCode)) {
      playLiveChannel(channel, { force: true, autoReset: true });
      return;
    }
    showPlayerError(
      "Señal temporalmente no disponible",
      "No se pudo abrir este canal en este momento. Pulsa Reintentar o prueba con otro canal."
    );
  }
}

async function playVod(item, explicitEpisode = null, opts = {}) {
  if (!item) return;
  const attemptId = ++state.player.playbackAttemptId;
  let workingItem = item;
  let episode = explicitEpisode;

  state.player.mode = "vod";
  state.player.channel = null;
  state.player.vodItem = workingItem;
  state.player.episode = episode;
  state.player.triedVariantIndices = new Set();
  state.player.backupCursor = 0;
  state.player.usedIdentityReset = Boolean(opts.autoReset);
  state.player.usedMovieZoneRescue = Boolean(opts.forceMovieZone);
  state.player.lastSavedHistoryPos = -1;

  const art = workingItem.backdropUrl || workingItem.posterUrl;
  openPlayerShell(workingItem.title, episode ? `T${episode.seasonNumber} · E${episode.episodeNumber}` : "Cargando video…", art, true);

  try {
    // Fix 1: Never call resolve_vod_play on a series ID without fetching episodes first!
    if (isSeriesLike(workingItem) && !episode) {
      if (!Array.isArray(workingItem.seasons) || workingItem.seasons.length === 0) {
        showPlayerLoader(true, "Cargando lista de episodios…", art);
        const detailed = await invoke("fetch_vod_detail", { item: workingItem });
        if (attemptId !== state.player.playbackAttemptId || !state.player.open) return;
        if (detailed) {
          workingItem = detailed;
          state.player.vodItem = detailed;
          registerVodItems([detailed]);
          if (state.detailItem?.id === detailed.id) state.detailItem = detailed;
        }
      }
      const hist = getHistoryMap().get(workingItem.id);
      const seasons = workingItem.seasons || [];
      if (hist?.lastEpisodeId) {
        for (const s of seasons) {
          const found = (s.episodes || []).find((e) => e.id === hist.lastEpisodeId);
          if (found) {
            episode = found;
            break;
          }
        }
      }
      if (!episode) {
        episode = seasons[0]?.episodes?.[0] || null;
      }
      state.player.episode = episode;
      if (episode) {
        document.getElementById("player-subtitle").textContent =
          `T${episode.seasonNumber} · E${episode.episodeNumber} · ${episode.title || ""}`;
        document.getElementById("btn-player-drawer").textContent = "🎞 Episodios";
        document.getElementById("btn-player-drawer").classList.remove("hidden");
        document.getElementById("btn-player-prev").classList.remove("hidden");
        document.getElementById("btn-player-next").classList.remove("hidden");
      }
    }

    // Check watch history resume position
    const hist = getHistoryMap().get(workingItem.id);
    if (
      !opts.fromStart &&
      hist &&
      hist.positionSecs >= 4 &&
      (!episode || !hist.lastEpisodeId || hist.lastEpisodeId === episode.id)
    ) {
      state.player.pendingSeekSecs = hist.positionSecs;
    } else {
      state.player.pendingSeekSecs = 0;
    }

    const contentId = episode ? episode.id : workingItem.id;
    const seriesId = episode ? episode.seriesId || workingItem.id : null;
    const directUrl =
      !episode &&
      workingItem.streamUrl &&
      workingItem.streamUrl.startsWith("http") &&
      !workingItem.isPortal &&
      !workingItem.isMovieZone
        ? workingItem.streamUrl
        : null;

    showPlayerLoader(true, "Preparando reproducción…", art);
    const resolved = await invoke("resolve_vod_play", {
      contentId,
      seriesId,
      trackIndex: typeof opts.trackIndex === "number" ? opts.trackIndex : null,
      preferredHeight: state.prefs.preferredVodHeight,
      autoReset: Boolean(opts.autoReset),
      directUrl,
      title: workingItem.title,
      seasonNumber: episode ? episode.seasonNumber : null,
      episodeNumber: episode ? episode.episodeNumber : null,
      forceMoviezone: Boolean(opts.forceMovieZone),
    });
    if (attemptId !== state.player.playbackAttemptId || !state.player.open) return;

    attachResolvedAndPlay(resolved, attemptId, art);
  } catch (err) {
    if (attemptId !== state.player.playbackAttemptId || !state.player.open) return;
    if (!opts.forceMovieZone && !state.player.usedMovieZoneRescue && !workingItem.isMovieZone) {
      state.player.usedMovieZoneRescue = true;
      playVod(workingItem, episode, { forceMovieZone: true, autoReset: Boolean(opts.autoReset) });
      return;
    }
    if (!state.player.usedIdentityReset && !workingItem.isMovieZone && !opts.forceMovieZone) {
      playVod(workingItem, episode, { autoReset: true });
      return;
    }
    showPlayerError("No se pudo abrir este título", "Este título no está disponible temporalmente. Prueba otro título o reintenta.");
  }
}

function attachResolvedAndPlay(resolved, attemptId, artworkUrl) {
  state.player.resolved = resolved;
  const variants = resolved.qualityVariants || [];

  if (
    state.player.mode === "vod" &&
    !state.player.usedMovieZoneRescue &&
    state.player.vodItem &&
    !state.player.vodItem.isMovieZone
  ) {
    const hasPlayableVariant =
      variants.length > 0
        ? variants.some((v) => isVariantBrowserPlayable(v, resolved.mimeType))
        : (resolved.mimeType || "").toLowerCase() !== "video/mp2t";
    if (!hasPlayableVariant) {
      state.player.usedMovieZoneRescue = true;
      showToast("Buscando fuente compatible…");
      playVod(state.player.vodItem, state.player.episode, {
        forceMovieZone: true,
        autoReset: state.player.usedIdentityReset,
        fromStart: state.player.pendingSeekSecs <= 3,
      });
      return;
    }
  }

  let startIdx = typeof resolved.selectedTrackIndex === "number" ? resolved.selectedTrackIndex : 0;
  if (variants.length > 0) {
    const ranked = rankPlayableVariantIndices(variants, resolved.mimeType);
    const currentV = variants[startIdx];
    if (!currentV || !isVariantBrowserPlayable(currentV, resolved.mimeType)) {
      startIdx = ranked[0];
    }
  }
  state.player.activeVariantIdx = startIdx;

  loadVodSubtitles(resolved.subtitles || []);

  const chosenVariant = variants[startIdx];
  const initialUrl = chosenVariant?.streamUrl || resolved.proxyUrl;
  const initialMime = chosenVariant ? variantMimeType(chosenVariant, resolved.mimeType) : resolved.mimeType;
  startStreamUrl(initialUrl, initialMime, attemptId, artworkUrl);
}

function startStreamUrl(streamUrl, mimeHint, attemptId, artworkUrl) {
  if (attemptId !== state.player.playbackAttemptId || !state.player.open) return;
  resetVideoElement();
  hidePlayerError();
  showPlayerLoader(true, "Cargando video…", artworkUrl);
  state.player.hlsMediaRecoveries = 0;

  const lower = (streamUrl || "").toLowerCase();
  const mime = (mimeHint || "").toLowerCase();
  const isHls =
    lower.includes(".m3u8") ||
    mime.includes("mpegurl") ||
    mime.includes("hls") ||
    (state.player.mode === "live" && !lower.includes(".mp4"));

  if (isHls && window.Hls && window.Hls.isSupported()) {
    const hls = new window.Hls({
      enableWorker: true,
      lowLatencyMode: state.player.mode === "live",
      backBufferLength: 30,
      maxBufferLength: 30,
    });
    state.player.hls = hls;
    hls.loadSource(streamUrl);
    hls.attachMedia(videoEl);
    hls.on(window.Hls.Events.MANIFEST_PARSED, () => {
      if (attemptId !== state.player.playbackAttemptId) return;
      if (state.player.pendingSeekSecs > 3 && Number.isFinite(videoEl.duration)) {
        videoEl.currentTime = state.player.pendingSeekSecs;
      }
      videoEl.play().catch((err) => {
        if (attemptId === state.player.playbackAttemptId && err?.name === "NotSupportedError") {
          handleStreamPlaybackFailure(attemptId, "Este video no es compatible en este equipo.", 4);
        }
      });
    });
    hls.on(window.Hls.Events.ERROR, (_ev, data) => {
      if (attemptId !== state.player.playbackAttemptId) return;
      if (data.fatal) {
        if (data.type === window.Hls.ErrorTypes.MEDIA_ERROR && state.player.hlsMediaRecoveries < 2) {
          state.player.hlsMediaRecoveries++;
          hls.recoverMediaError();
          return;
        }
        handleStreamPlaybackFailure(attemptId, "No se pudo cargar este video.", 4);
      }
    });
  } else {
    videoEl.src = streamUrl;
    videoEl.play().catch((err) => {
      if (attemptId === state.player.playbackAttemptId && err?.name === "NotSupportedError") {
        handleStreamPlaybackFailure(attemptId, "Este video no es compatible en este equipo.", 4);
      }
    });
  }

  // Timeout safeguard if stream hangs indefinitely
  state.player.stallTimer = setTimeout(() => {
    if (
      attemptId === state.player.playbackAttemptId &&
      state.player.open &&
      videoEl.readyState < 2
    ) {
      handleStreamPlaybackFailure(attemptId, "Tiempo de espera agotado al cargar el video.", 0);
    }
  }, 15000);
}

function handleStreamPlaybackFailure(attemptId, reasonMsg, errorCode = 0) {
  if (attemptId !== state.player.playbackAttemptId || !state.player.open) return;
  const p = state.player;
  const resolved = p.resolved;
  const artwork = p.channel?.logoUrl || p.vodItem?.backdropUrl || p.vodItem?.posterUrl || "";

  if (resolved) {
    p.triedVariantIndices.add(p.activeVariantIdx);
    const variants = resolved.qualityVariants || [];
    const ranked = rankPlayableVariantIndices(variants, resolved.mimeType);
    const nextCompatible = ranked.find(
      (idx) => !p.triedVariantIndices.has(idx) && isVariantBrowserPlayable(variants[idx], resolved.mimeType)
    );
    const nextVariant =
      typeof nextCompatible === "number"
        ? nextCompatible
        : errorCode === 4
          ? undefined
          : ranked.find((idx) => !p.triedVariantIndices.has(idx));
    if (typeof nextVariant === "number") {
      p.activeVariantIdx = nextVariant;
      showToast("Probando calidad alternativa…");
      const nextV = variants[nextVariant];
      startStreamUrl(nextV.streamUrl, variantMimeType(nextV, resolved.mimeType), attemptId, artwork);
      return;
    }

    const skipSameFileBackups =
      errorCode === 4 && p.mode === "vod" && !p.usedMovieZoneRescue && p.vodItem && !p.vodItem.isMovieZone;
    const backups = resolved.backupUrls || [];
    if (!skipSameFileBackups && p.backupCursor < backups.length) {
      const nextBackup = backups[p.backupCursor++];
      showToast("Cambiando de ruta…");
      startStreamUrl(
        nextBackup.url,
        variantMimeType({ streamUrl: nextBackup.url }, resolved.mimeType),
        attemptId,
        artwork
      );
      return;
    }
  }

  if (p.mode === "vod" && p.vodItem && !p.vodItem.isMovieZone && !p.usedMovieZoneRescue) {
    p.usedMovieZoneRescue = true;
    showToast("Buscando fuente compatible…");
    playVod(p.vodItem, p.episode, {
      forceMovieZone: true,
      autoReset: p.usedIdentityReset,
      fromStart: p.pendingSeekSecs <= 3,
    });
    return;
  }

  if (!p.usedIdentityReset && !(p.mode === "vod" && p.usedMovieZoneRescue)) {
    p.usedIdentityReset = true;
    showToast("Reconectando…");
    if (p.mode === "live" && p.channel) {
      playLiveChannel(p.channel, { force: true, autoReset: true });
      return;
    }
    if (p.mode === "vod" && p.vodItem) {
      playVod(p.vodItem, p.episode, { autoReset: true });
      return;
    }
  }

  showPlayerError(
    "Señal no disponible",
    "Este contenido no pudo reproducirse en este momento. Prueba otro título o reintenta."
  );
}

// ── External VTT / SRT Subtitle Loader & Live Renderer ─────────────────────
function parseTimeToSec(ts) {
  const parts = ts.trim().replace(",", ".").split(":");
  if (parts.length === 3) {
    return Number(parts[0]) * 3600 + Number(parts[1]) * 60 + Number(parts[2]);
  }
  if (parts.length === 2) {
    return Number(parts[0]) * 60 + Number(parts[1]);
  }
  return 0;
}

function parseVttCues(text) {
  const lines = String(text || "").replace(/\r\n/g, "\n").split("\n");
  const cues = [];
  let i = 0;
  while (i < lines.length) {
    const line = lines[i].trim();
    if (line.includes("-->")) {
      const [startRaw, endRaw] = line.split("-->").map((s) => s.trim().split(/\s+/)[0]);
      const start = parseTimeToSec(startRaw);
      const end = parseTimeToSec(endRaw);
      i++;
      const textBuf = [];
      while (i < lines.length && lines[i].trim() !== "") {
        textBuf.push(lines[i].replace(/<[^>]+>/g, ""));
        i++;
      }
      if (textBuf.length && end > start) {
        cues.push({ start, end, text: textBuf.join("\n") });
      }
    }
    i++;
  }
  return cues;
}

async function loadVodSubtitles(tracks) {
  state.player.subtitlesCues = [];
  if (!Array.isArray(tracks) || tracks.length === 0) return;
  const prefLang = effectiveVodPrefs(state.player.vodItem?.id).subtitleLanguage.toLowerCase();
  let chosenIdx = tracks.findIndex((t) => (t.language || "").toLowerCase().includes(prefLang));
  if (chosenIdx < 0) chosenIdx = 0;
  state.player.activeSubIdx = chosenIdx;
  const url = tracks[chosenIdx]?.proxyUrl || tracks[chosenIdx]?.url;
  if (!url) return;
  try {
    const resp = await fetch(url);
    if (!resp.ok) return;
    const raw = await resp.text();
    state.player.subtitlesCues = parseVttCues(raw);
    renderActiveSubtitleCue();
  } catch (err) {
    console.warn("Subtitle load error:", err);
  }
}

function renderActiveSubtitleCue() {
  if (!state.player.open || state.player.mode !== "vod") {
    playerSubtitles.classList.add("hidden");
    return;
  }
  const cfg = effectiveVodPrefs(state.player.vodItem?.id);
  if (!cfg.subtitleEnabled || state.player.subtitlesCues.length === 0) {
    playerSubtitles.classList.add("hidden");
    return;
  }
  const t = videoEl.currentTime || 0;
  const cue = state.player.subtitlesCues.find((c) => t >= c.start && t <= c.end);
  if (!cue) {
    playerSubtitles.classList.add("hidden");
    return;
  }
  const st = getSubtitleStyleProps(cfg);
  playerSubtitles.style.fontSize = st.fontSize;
  playerSubtitles.style.color = st.color;
  playerSubtitles.style.background = st.background;
  playerSubtitles.style.textShadow = st.textShadow;
  playerSubtitles.textContent = cue.text;
  playerSubtitles.classList.remove("hidden");
}

// ── Watch History Saver ────────────────────────────────────────────────────
async function saveVodProgressNow() {
  const p = state.player;
  if (!p.open || p.mode !== "vod" || !p.vodItem) return;
  const pos = Number(videoEl.currentTime || 0);
  const dur = Number(videoEl.duration || 0);
  if (!Number.isFinite(pos) || pos < 2) return;
  if (Math.abs(pos - p.lastSavedHistoryPos) < 4) return;
  p.lastSavedHistoryPos = pos;

  try {
    state.history = await invoke("save_history", {
      entry: {
        item: p.vodItem,
        positionSecs: pos,
        durationSecs: Number.isFinite(dur) && dur > 0 ? dur : 0,
        updatedAtMs: Date.now(),
        lastEpisodeId: p.episode ? p.episode.id : "",
        lastEpisodeLabel: p.episode
          ? `T${p.episode.seasonNumber}·E${p.episode.episodeNumber}`
          : "",
      },
    });
  } catch {}
}

// ── Video Element Listeners ────────────────────────────────────────────────
videoEl.addEventListener("loadedmetadata", () => {
  clearTimeout(state.player.stallTimer);
  if (
    state.player.mode === "vod" &&
    state.player.pendingSeekSecs > 3 &&
    Number.isFinite(videoEl.duration) &&
    state.player.pendingSeekSecs < videoEl.duration - 5
  ) {
    videoEl.currentTime = state.player.pendingSeekSecs;
    state.player.pendingSeekSecs = 0;
  }
});

videoEl.addEventListener("playing", () => {
  clearTimeout(state.player.stallTimer);
  showPlayerLoader(false);
  document.getElementById("btn-play-pause").textContent = "⏸ Pausa";
  bumpHudVisibility();
  if (state.player.mode === "vod") {
    clearInterval(state.player.historySaveTimer);
    state.player.historySaveTimer = setInterval(saveVodProgressNow, 8000);
  }
});

videoEl.addEventListener("pause", () => {
  document.getElementById("btn-play-pause").textContent = "▶ Reproducir";
  bumpHudVisibility();
});

videoEl.addEventListener("waiting", () => {
  if (state.player.open && playerErrorCard.classList.contains("hidden")) {
    showPlayerLoader(true, "Almacenando búfer…", state.player.channel?.logoUrl || state.player.vodItem?.posterUrl);
  }
});

videoEl.addEventListener("timeupdate", () => {
  if (state.player.mode === "vod") {
    const curr = videoEl.currentTime || 0;
    const dur = videoEl.duration || 0;
    document.getElementById("player-time-curr").textContent = formatTimecode(curr);
    document.getElementById("player-time-dur").textContent = formatTimecode(dur);
    if (Number.isFinite(dur) && dur > 0) {
      document.getElementById("player-seek").value = String(Math.round((curr / dur) * 1000));
    }
    renderActiveSubtitleCue();
  }
});

videoEl.addEventListener("error", () => {
  if (state.player.open) {
    const code = videoEl.error?.code || 0;
    handleStreamPlaybackFailure(
      state.player.playbackAttemptId,
      "Este video no es compatible en este equipo.",
      code
    );
  }
});

// ── Player Controls & Drawers ──────────────────────────────────────────────
function togglePlayerDrawer(which) {
  if (state.player.drawerOpen === which) {
    state.player.drawerOpen = null;
    playerDrawerChannel.classList.add("hidden");
    playerDrawerEpisodes.classList.add("hidden");
    bumpHudVisibility();
    return;
  }
  state.player.drawerOpen = which;
  playerDrawerChannel.classList.toggle("hidden", which !== "channel");
  playerDrawerEpisodes.classList.toggle("hidden", which !== "episodes");
  if (which === "channel") renderChannelDrawer();
  if (which === "episodes") renderEpisodesDrawer();
  bumpHudVisibility();
}

function renderChannelDrawer() {
  const channels = getDisplayedLiveChannels();
  playerDrawerChannel.innerHTML = `
    <div class="modal-header">
      <h3 style="font-size:18px;font-weight:700;">Canales en Vivo (${channels.length})</h3>
      <button id="btn-close-ch-drawer" class="pill-btn compact">✕ Cerrar</button>
    </div>
    <div class="player-drawer-grid">
      ${channels
        .map(
          (ch) => `
          <div class="live-card ${state.player.channel?.id === ch.id ? "selected" : ""}" data-drawer-ch="${esc(ch.id)}">
            <div class="live-logo-box">
              ${ch.logoUrl ? `<img src="${esc(ch.logoUrl)}" alt="" loading="lazy" />` : `<span class="live-logo-fallback">TV</span>`}
            </div>
            <div class="live-card-meta">
              <div class="live-card-name">${esc(ch.name)}</div>
              <div class="live-card-sub"><span class="live-dot"></span><span>${esc(ch.category || "En Vivo")}</span></div>
            </div>
          </div>
        `
        )
        .join("")}
    </div>
  `;
  document.getElementById("btn-close-ch-drawer")?.addEventListener("click", () => togglePlayerDrawer("channel"));
  playerDrawerChannel.querySelectorAll("[data-drawer-ch]").forEach((card) => {
    card.addEventListener("click", () => {
      const ch = state.allKnownChannels.get(card.dataset.drawerCh);
      state.player.drawerOpen = null;
      playerDrawerChannel.classList.add("hidden");
      if (ch) playLiveChannel(ch);
    });
  });
}

function renderEpisodesDrawer() {
  const seasons = state.player.vodItem?.seasons || [];
  if (seasons.length === 0) return;
  const sIdx = Math.min(state.player.drawerSeasonIdx, seasons.length - 1);
  const season = seasons[sIdx];
  playerDrawerEpisodes.innerHTML = `
    <div class="modal-header">
      <div class="genre-pills-row">
        ${seasons
          .map(
            (s, i) => `
            <button class="pill-btn compact ${i === sIdx ? "selected" : ""}" data-dr-s="${i}">
              ${esc(s.title)}
            </button>
          `
          )
          .join("")}
      </div>
      <button id="btn-close-ep-drawer" class="pill-btn compact">✕ Cerrar</button>
    </div>
    <div class="player-drawer-grid">
      ${(season.episodes || [])
        .map(
          (ep, idx) => `
          <div class="episode-card ${state.player.episode?.id === ep.id ? "last-watched" : ""}" style="width:100%;" data-dr-ep="${idx}">
            <div class="episode-badge">
              <span>T${ep.seasonNumber} · E${ep.episodeNumber}</span>
              ${ep.durationMinutes > 0 ? `<span style="color:var(--text-muted);">${ep.durationMinutes}m</span>` : ""}
            </div>
            <div class="episode-title">${esc(ep.title || `Episodio ${ep.episodeNumber}`)}</div>
          </div>
        `
        )
        .join("")}
    </div>
  `;
  document.getElementById("btn-close-ep-drawer")?.addEventListener("click", () => togglePlayerDrawer("episodes"));
  playerDrawerEpisodes.querySelectorAll("[data-dr-s]").forEach((b) => {
    b.addEventListener("click", () => {
      state.player.drawerSeasonIdx = Number(b.dataset.drS || 0);
      renderEpisodesDrawer();
    });
  });
  playerDrawerEpisodes.querySelectorAll("[data-dr-ep]").forEach((card) => {
    card.addEventListener("click", () => {
      const ep = season.episodes[Number(card.dataset.drEp)];
      state.player.drawerOpen = null;
      playerDrawerEpisodes.classList.add("hidden");
      if (ep) playVod(state.player.vodItem, ep, { fromStart: true });
    });
  });
}

function openInPlayerSettings() {
  state.player.settingsModalOpen = true;
  const variants = state.player.resolved?.qualityVariants || [];
  const subs = state.player.resolved?.subtitles || [];
  const vodId = state.player.vodItem?.id;
  const subCfg = effectiveVodPrefs(vodId);

  playerSettingsModal.innerHTML = `
    <div class="modal-card">
      <div class="modal-header">
        <h2 style="font-size:20px;font-weight:700;">Ajustes del Reproductor</h2>
        <button id="btn-ps-close" class="pill-btn compact">✕ Cerrar</button>
      </div>
      <div class="modal-body">
        ${
          variants.length > 0
            ? `<div class="settings-group-card">
                <span class="settings-group-title gold">Calidad de imagen / Servidor</span>
                <div class="flow-pills">
                  ${variants
                    .map(
                      (v, idx) => `
                      <button class="pill-btn compact ${idx === state.player.activeVariantIdx ? "selected" : ""}" data-ps-var="${idx}">
                        ${esc(v.label || `Opción ${idx + 1}`)}
                      </button>
                    `
                    )
                    .join("")}
                </div>
              </div>`
            : ""
        }

        <div class="settings-group-card">
          <span class="settings-group-title">Relación de pantalla</span>
          <div class="flow-pills">
            ${ASPECT_OPTIONS.map(
              (a) => `
              <button class="pill-btn compact ${state.prefs.aspectRatio === a.id ? "selected" : ""}" data-ps-aspect="${a.id}">
                ${esc(a.label)}
              </button>
            `
            ).join("")}
          </div>
        </div>

        ${
          state.player.mode === "vod"
            ? `<div class="settings-group-card">
                <div class="settings-group-head">
                  <span class="settings-group-title">Subtítulos</span>
                  <button id="btn-ps-sub-toggle" class="pill-btn compact ${subCfg.subtitleEnabled ? "selected" : ""}">
                    ${subCfg.subtitleEnabled ? "Activados" : "Desactivados"}
                  </button>
                </div>
                ${
                  subs.length > 0
                    ? `<div class="flow-pills">
                        ${subs
                          .map(
                            (s, idx) => `
                            <button class="pill-btn compact ${idx === state.player.activeSubIdx ? "selected" : ""}" data-ps-sub="${idx}">
                              ${esc(s.language || `Pista ${idx + 1}`)}
                            </button>
                          `
                          )
                          .join("")}
                      </div>`
                    : `<span style="font-size:12.5px;color:var(--text-muted);">No hay pistas externas reportadas para este título.</span>`
                }
              </div>`
            : ""
        }
      </div>
    </div>
  `;
  playerSettingsModal.classList.remove("hidden");

  document.getElementById("btn-ps-close")?.addEventListener("click", () => {
    state.player.settingsModalOpen = false;
    playerSettingsModal.classList.add("hidden");
    bumpHudVisibility();
  });

  playerSettingsModal.querySelectorAll("[data-ps-var]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const idx = Number(btn.dataset.psVar);
      const v = state.player.resolved?.qualityVariants?.[idx];
      if (!v) return;
      state.player.activeVariantIdx = idx;
      const art = state.player.channel?.logoUrl || state.player.vodItem?.posterUrl || "";
      startStreamUrl(
        v.streamUrl,
        variantMimeType(v, state.player.resolved.mimeType),
        state.player.playbackAttemptId,
        art
      );
      openInPlayerSettings();
    });
  });

  playerSettingsModal.querySelectorAll("[data-ps-aspect]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      await persistPrefs({ aspectRatio: btn.dataset.psAspect });
      applyVideoAspectClass();
      openInPlayerSettings();
    });
  });

  document.getElementById("btn-ps-sub-toggle")?.addEventListener("click", async () => {
    if (vodId) {
      const nextOv = { ...(state.prefs.perVodOverrides?.[vodId] || {}), subtitleEnabled: !subCfg.subtitleEnabled };
      await persistPrefs({ perVodOverrides: { ...(state.prefs.perVodOverrides || {}), [vodId]: nextOv } });
    } else {
      await persistPrefs({ subtitleEnabled: !subCfg.subtitleEnabled });
    }
    renderActiveSubtitleCue();
    openInPlayerSettings();
  });

  playerSettingsModal.querySelectorAll("[data-ps-sub]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const idx = Number(btn.dataset.psSub);
      state.player.activeSubIdx = idx;
      const track = subs[idx];
      if (track) {
        try {
          const resp = await fetch(track.proxyUrl || track.url);
          if (resp.ok) {
            state.player.subtitlesCues = parseVttCues(await resp.text());
            renderActiveSubtitleCue();
          }
        } catch {}
      }
      openInPlayerSettings();
    });
  });
}

function stepChannelOrEpisode(delta) {
  if (state.player.mode === "live" && state.player.channel) {
    const list = getDisplayedLiveChannels();
    const idx = list.findIndex((c) => c.id === state.player.channel.id);
    if (idx >= 0 && list.length > 1) {
      const next = list[(idx + delta + list.length) % list.length];
      playLiveChannel(next);
    }
  } else if (state.player.mode === "vod" && state.player.vodItem && state.player.episode) {
    const allEps = (state.player.vodItem.seasons || []).flatMap((s) => s.episodes || []);
    const idx = allEps.findIndex((e) => e.id === state.player.episode.id);
    const next = allEps[idx + delta];
    if (next) {
      playVod(state.player.vodItem, next, { fromStart: true });
    }
  }
}

// Wire Player static controls
document.getElementById("btn-player-close")?.addEventListener("click", closePlayer);
document.getElementById("btn-player-error-close")?.addEventListener("click", closePlayer);
document.getElementById("btn-player-error-settings")?.addEventListener("click", () => {
  closePlayer();
  openSettings("PLAYBACK");
});
document.getElementById("btn-player-retry")?.addEventListener("click", () => {
  if (state.player.mode === "live" && state.player.channel) {
    playLiveChannel(state.player.channel, { force: true, autoReset: true });
  } else if (state.player.mode === "vod" && state.player.vodItem) {
    playVod(state.player.vodItem, state.player.episode, { autoReset: true });
  }
});
document.getElementById("btn-player-fallback-server")?.addEventListener("click", () => {
  handleStreamPlaybackFailure(state.player.playbackAttemptId, "Cambiando a servidor alternativo…");
});
document.getElementById("btn-player-fav-live")?.addEventListener("click", () => {
  if (state.player.channel) toggleLiveFavorite(state.player.channel.id);
});
document.getElementById("btn-player-drawer")?.addEventListener("click", () => {
  togglePlayerDrawer(state.player.mode === "live" ? "channel" : "episodes");
});
document.getElementById("btn-player-settings")?.addEventListener("click", openInPlayerSettings);

document.getElementById("btn-play-pause")?.addEventListener("click", () => {
  if (videoEl.paused) videoEl.play().catch(() => {});
  else videoEl.pause();
});
document.getElementById("btn-seek-back")?.addEventListener("click", () => {
  videoEl.currentTime = Math.max(0, (videoEl.currentTime || 0) - 10);
});
document.getElementById("btn-seek-fwd")?.addEventListener("click", () => {
  const dur = Number.isFinite(videoEl.duration) ? videoEl.duration : Infinity;
  videoEl.currentTime = Math.min(dur, (videoEl.currentTime || 0) + 10);
});
document.getElementById("btn-player-prev")?.addEventListener("click", () => stepChannelOrEpisode(-1));
document.getElementById("btn-player-next")?.addEventListener("click", () => stepChannelOrEpisode(1));
document.getElementById("btn-mute")?.addEventListener("click", () => {
  videoEl.muted = !videoEl.muted;
  document.getElementById("btn-mute").textContent = videoEl.muted ? "🔇" : "🔊";
});
document.getElementById("player-volume")?.addEventListener("input", (e) => {
  const v = Number(e.target.value);
  videoEl.volume = v;
  videoEl.muted = v === 0;
  document.getElementById("btn-mute").textContent = videoEl.muted ? "🔇" : "🔊";
  persistPrefs({ volume: v });
});
document.getElementById("player-seek")?.addEventListener("input", (e) => {
  if (Number.isFinite(videoEl.duration) && videoEl.duration > 0) {
    videoEl.currentTime = (Number(e.target.value) / 1000) * videoEl.duration;
  }
});
document.getElementById("btn-fullscreen")?.addEventListener("click", () => {
  if (!document.fullscreenElement) playerStage.requestFullscreen?.().catch(() => {});
  else document.exitFullscreen?.().catch(() => {});
});
playerStage.addEventListener("mousemove", bumpHudVisibility);
playerStage.addEventListener("click", (e) => {
  if (e.target === videoEl) bumpHudVisibility();
});

// ── Global Keyboard Shortcuts (PC Mouse + Keyboard Adaptation) ─────────────
document.addEventListener("keydown", (e) => {
  if (state.player.open) {
    if (e.key === "Escape") {
      if (state.player.settingsModalOpen) {
        state.player.settingsModalOpen = false;
        playerSettingsModal.classList.add("hidden");
      } else if (state.player.drawerOpen) {
        state.player.drawerOpen = null;
        playerDrawerChannel.classList.add("hidden");
        playerDrawerEpisodes.classList.add("hidden");
      } else {
        closePlayer();
      }
      return;
    }
    if (e.key === " " || e.key.toLowerCase() === "k") {
      e.preventDefault();
      if (videoEl.paused) videoEl.play().catch(() => {});
      else videoEl.pause();
    } else if (e.key.toLowerCase() === "f") {
      document.getElementById("btn-fullscreen")?.click();
    } else if (e.key.toLowerCase() === "m") {
      document.getElementById("btn-mute")?.click();
    } else if (e.key === "ArrowLeft" && state.player.mode === "vod") {
      videoEl.currentTime = Math.max(0, (videoEl.currentTime || 0) - 10);
    } else if (e.key === "ArrowRight" && state.player.mode === "vod") {
      videoEl.currentTime = (videoEl.currentTime || 0) + 10;
    } else if (e.key === "ArrowUp" && state.player.mode === "live") {
      e.preventDefault();
      stepChannelOrEpisode(-1);
    } else if (e.key === "ArrowDown" && state.player.mode === "live") {
      e.preventDefault();
      stepChannelOrEpisode(1);
    }
    return;
  }

  if (!modalRoot.classList.contains("hidden") && e.key === "Escape") {
    closeModal();
    return;
  }

  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "f") {
    e.preventDefault();
    navigateTo("search");
  } else if (e.key === "Escape" && state.screen !== "home") {
    navigateBack();
  }
});

// ── Rail Event Wiring & Bootstrap ──────────────────────────────────────────
document.querySelectorAll(".rail-tab").forEach((btn) => {
  btn.addEventListener("click", () => selectRailTab(btn.dataset.tab));
});
document.getElementById("btn-rail-search")?.addEventListener("click", () => navigateTo("search"));
document.getElementById("btn-rail-mylist")?.addEventListener("click", () => navigateTo("mylist"));
document.getElementById("btn-rail-settings")?.addEventListener("click", () => openSettings("PLAYBACK"));

async function prewarmContinueWatchingDuringSplash(statusEl) {
  if (!Array.isArray(state.history) || state.history.length === 0) return;
  if (statusEl) {
    statusEl.textContent = "Preparando Continuar viendo…";
  }
  const budgetMs = Math.min(12000, 3500 + state.history.length * 850);
  try {
    const hydrated = await Promise.race([
      invoke("prewarm_continue_watching", { entries: state.history }),
      new Promise((resolve) => setTimeout(() => resolve([]), budgetMs)),
    ]);
    if (Array.isArray(hydrated) && hydrated.length > 0) {
      registerVodItems(hydrated);
      const byId = new Map(hydrated.map((it) => [it.id, it]));
      state.history = state.history.map((entry) => {
        const updated = entry?.item?.id ? byId.get(entry.item.id) : null;
        return updated ? { ...entry, item: updated } : entry;
      });
      if (state.screen === "home" && state.tab !== "live") {
        renderCurrentScreen();
      }
    }
  } catch (err) {
    console.warn("prewarm_continue_watching warning:", err);
  }
}

async function scheduleBackgroundVodTabSync() {
  if (state.backgroundVodSyncStarted) return;
  state.backgroundVodSyncStarted = true;
  const tabs = ["featured", "movies", "series", "kids", "anime", "novelas"];
  for (const tab of tabs) {
    while (state.player.open) {
      await new Promise((r) => setTimeout(r, 1500));
    }
    if (!state.liveSyncedTabs.has(tab)) {
      await ensureVodTabLoaded(tab);
      await new Promise((r) => setTimeout(r, 250));
    }
  }
}

async function bootstrap() {
  updateCubaClock();
  setInterval(updateCubaClock, 10000);
  syncRailActiveState();

  const splashShownAt = Date.now();
  const welcomeEl = document.getElementById("welcome-overlay");
  const welcomeVerEl = document.getElementById("welcome-version");
  const welcomeStatusEl = document.getElementById("welcome-status");

  let hasCachedLive = false;
  try {
    const boot = await invoke("get_bootstrap");
    state.appVersion = boot.appVersion || "1.0.0";
    if (welcomeVerEl) welcomeVerEl.textContent = `v${state.appVersion}`;
    state.prefs = normalizePrefs(boot.prefs);
    state.favoritesVod = new Set(boot.favoritesVod || []);
    state.favoritesLive = new Set(boot.favoritesLive || []);
    state.history = Array.isArray(boot.history) ? boot.history : [];
    state.m3uSources = Array.isArray(boot.m3uSources) ? boot.m3uSources : [];
    state.liveCategories = Array.isArray(boot.liveCategories) ? boot.liveCategories : [];
    state.portalStatus = boot.portalStatus || state.portalStatus;
    state.proxyBaseUrl = boot.proxyBaseUrl || "";

    const initialCurated = [
      ...(boot.directvEspnChannels || []),
      ...(boot.extraFeaturedChannels || []),
    ];
    registerChannels(initialCurated);
    if (initialCurated.length > 0) {
      await maybeSeedDefaultLiveFavorites(initialCurated);
    }
    if (Array.isArray(boot.cachedLiveChannels) && boot.cachedLiveChannels.length > 0) {
      hasCachedLive = true;
      state.liveChannelsCache.set("76182", boot.cachedLiveChannels);
      registerChannels(boot.cachedLiveChannels);
      await maybeSeedDefaultLiveFavorites(boot.cachedLiveChannels);
    }
    if (Array.isArray(boot.snapshotVod)) {
      registerVodItems(boot.snapshotVod);
      for (const [tabKey, sec] of Object.entries(TAB_SECTION_MAP)) {
        const seeded = boot.snapshotVod.filter(
          (it) => Array.isArray(it.sections) && it.sections.includes(sec)
        );
        if (seeded.length > 0) {
          state.allVodByTab[tabKey] = seeded;
        }
      }
    }
  } catch (err) {
    console.error("Bootstrap error:", err);
    showToast("Hubo un problema al iniciar Mi TV +.", 5000);
  }

  renderCurrentScreen();

  const prewarmPromise = prewarmContinueWatchingDuringSplash(welcomeStatusEl);
  const livePromise = ensureLiveCategoryLoaded(state.activeCategoryId, state.activeCategoryName, hasCachedLive);
  const featuredPromise = ensureVodTabLoaded("featured");

  await prewarmPromise;
  if (welcomeStatusEl) welcomeStatusEl.textContent = "";

  const elapsed = Date.now() - splashShownAt;
  const remaining = Math.max(0, 1100 - elapsed);
  await new Promise((resolve) => setTimeout(resolve, remaining));
  if (welcomeEl) {
    welcomeEl.classList.add("fade-out");
    setTimeout(() => welcomeEl.classList.add("hidden"), 380);
  }

  await Promise.allSettled([livePromise, featuredPromise]);
  scheduleBackgroundVodTabSync();

  // Silent update check in background
  setTimeout(async () => {
    try {
      const info = await invoke("check_app_update");
      if (info) {
        state.updateInfo = info;
        if (info.hasUpdate) {
          showToast(`Actualización disponible (${info.tagName}). Revisa Ajustes › Acerca de.`, 4500);
          if (state.screen === "settings") renderSettingsScreen();
        }
      }
    } catch {}
  }, 2500);
}

window.addEventListener("DOMContentLoaded", bootstrap);
