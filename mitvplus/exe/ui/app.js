const invoke = window.__TAURI__?.core?.invoke;
const getCurrentWindow = window.__TAURI__?.window?.getCurrentWindow;

const state = {
  tab: "live",
  bootstrap: null,
  vodByTab: {},
  searchResults: [],
  searchQuery: "",
  detailItem: null,
  selectedSeasonIdx: 0,
  liveCategories: [],
  liveCatId: "76182",
  liveCatLabel: "Todos",
  liveChannels: [],
  liveHasMore: false,
  livePage: 1,
  liveFilter: "",
  player: {
    active: false,
    isLive: false,
    title: "",
    subtitle: "",
    mediaItem: null,
    episodes: [],
    episodeIndex: -1,
    channelIndex: -1,
    resolved: null,
    backupIdx: 0,
    autoRecovered: false,
    hls: null,
    lastSavedAt: 0,
    hudTimer: null,
  },
};

const els = {
  navBtns: () => Array.from(document.querySelectorAll(".nav-btn")),
  viewTitle: document.getElementById("view-title"),
  viewSubtitle: document.getElementById("view-subtitle"),
  viewContent: document.getElementById("view-content"),
  portalPill: document.getElementById("portal-pill"),
  portalPillText: document.getElementById("portal-pill-text"),
  btnDnsPill: document.getElementById("btn-dns-pill"),
  btnRefreshTab: document.getElementById("btn-refresh-tab"),
  quickSearchForm: document.getElementById("quick-search-form"),
  quickSearchInput: document.getElementById("quick-search-input"),
  playerModal: document.getElementById("player-modal"),
  playerStage: document.getElementById("player-stage"),
  video: document.getElementById("video-el"),
  spinner: document.getElementById("player-spinner"),
  statusMsg: document.getElementById("player-status-msg"),
  hud: document.getElementById("player-hud"),
  playerTitle: document.getElementById("player-title"),
  playerSub: document.getElementById("player-subtitle"),
  btnClosePlayer: document.getElementById("btn-close-player"),
  selQuality: document.getElementById("sel-quality"),
  selSubtitles: document.getElementById("sel-subtitles"),
  selAspect: document.getElementById("sel-aspect"),
  btnNextBackup: document.getElementById("btn-next-backup"),
  btnFullscreen: document.getElementById("btn-fullscreen"),
  seekRow: document.getElementById("seek-row"),
  seekBar: document.getElementById("seek-bar"),
  timeCurrent: document.getElementById("time-current"),
  timeDuration: document.getElementById("time-duration"),
  btnPlayPause: document.getElementById("btn-play-pause"),
  btnRw: document.getElementById("btn-rw"),
  btnFf: document.getElementById("btn-ff"),
  btnPrevEp: document.getElementById("btn-prev-ep"),
  btnNextEp: document.getElementById("btn-next-ep"),
  btnMute: document.getElementById("btn-mute"),
  volumeBar: document.getElementById("volume-bar"),
  toast: document.getElementById("toast"),
};

let toastTimer = null;
function showToast(msg) {
  els.toast.textContent = msg;
  els.toast.classList.remove("hidden");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => els.toast.classList.add("hidden"), 3200);
}

function escapeHtml(str) {
  return String(str ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}

function fmtTime(secs) {
  if (!Number.isFinite(secs) || secs < 0) return "00:00";
  const total = Math.floor(secs);
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  return h > 0
    ? `${h}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`
    : `${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
}

async function init() {
  bindEvents();
  try {
    state.bootstrap = await invoke("get_bootstrap");
    state.liveCategories = state.bootstrap.liveCategories || [];
    applyPrefsToUi();
    updatePortalPill(state.bootstrap.portalStatus);
    await loadLiveTab();
    refreshPortalStatusBackground();
  } catch (err) {
    showToast("Error iniciando aplicación: " + err);
  }
}

function applyPrefsToUi() {
  const prefs = state.bootstrap?.prefs || {};
  const isDoh = prefs.dnsMode === "API_DOH";
  els.btnDnsPill.textContent = isDoh ? "DNS: DoH" : "DNS: Directo";
  applyAspectRatio(prefs.aspectRatio || "CONTAIN");
  els.selAspect.value = prefs.aspectRatio || "CONTAIN";
  const vol = typeof prefs.volume === "number" ? prefs.volume : 1;
  els.video.volume = vol;
  els.volumeBar.value = String(vol);
}

function updatePortalPill(status) {
  if (!status) return;
  if (status.ready) {
    els.portalPill.classList.add("ready");
    els.portalPillText.textContent = status.isShared
      ? "Conectado (Compartido)"
      : status.usesSeed
      ? "Conectado (Respaldo)"
      : "Portal activo";
  } else {
    els.portalPill.classList.remove("ready");
    els.portalPillText.textContent = "Portal en espera";
  }
}

async function refreshPortalStatusBackground() {
  try {
    const cats = await invoke("get_live_categories");
    if (Array.isArray(cats) && cats.length) {
      state.liveCategories = cats;
      if (state.tab === "live") render();
    }
    const st = await invoke("get_portal_status");
    state.bootstrap.portalStatus = st;
    updatePortalPill(st);
  } catch {}
}

function bindEvents() {
  els.navBtns().forEach((btn) => {
    btn.addEventListener("click", () => switchTab(btn.dataset.tab));
  });

  els.btnDnsPill.addEventListener("click", async () => {
    const cur = state.bootstrap?.prefs?.dnsMode || "DIRECT";
    const next = cur === "API_DOH" ? "DIRECT" : "API_DOH";
    const updated = await invoke("set_dns_mode", { mode: next });
    state.bootstrap.prefs = updated;
    applyPrefsToUi();
    showToast(next === "API_DOH" ? "Modo DNS-over-HTTPS activado" : "Modo DNS Directo activado");
  });

  els.btnRefreshTab.addEventListener("click", () => refreshCurrentTab());

  els.quickSearchForm.addEventListener("submit", async (e) => {
    e.preventDefault();
    const q = els.quickSearchInput.value.trim();
    if (!q) return;
    if (state.tab === "live") {
      state.liveFilter = q;
      render();
      return;
    }
    state.searchQuery = q;
    await switchTab("search");
  });

  els.quickSearchInput.addEventListener("input", () => {
    if (state.tab === "live") {
      state.liveFilter = els.quickSearchInput.value.trim();
      render();
    }
  });

  // Player events
  els.btnClosePlayer.addEventListener("click", closePlayer);
  els.btnPlayPause.addEventListener("click", togglePlayPause);
  els.btnRw.addEventListener("click", () => seekRelative(-10));
  els.btnFf.addEventListener("click", () => seekRelative(10));
  els.btnPrevEp.addEventListener("click", () => stepPlaylist(-1));
  els.btnNextEp.addEventListener("click", () => stepPlaylist(1));
  els.btnMute.addEventListener("click", toggleMute);
  els.btnFullscreen.addEventListener("click", toggleFullscreen);
  els.btnNextBackup.addEventListener("click", switchBackupServer);

  els.volumeBar.addEventListener("input", () => {
    els.video.volume = Number(els.volumeBar.value);
    els.video.muted = els.video.volume === 0;
    els.btnMute.textContent = els.video.muted ? "🔇" : "🔊";
  });

  els.seekBar.addEventListener("input", () => {
    if (Number.isFinite(els.video.duration) && els.video.duration > 0) {
      els.video.currentTime = (Number(els.seekBar.value) / 100) * els.video.duration;
    }
  });

  els.selAspect.addEventListener("change", async () => {
    const val = els.selAspect.value;
    applyAspectRatio(val);
    if (state.bootstrap?.prefs) {
      state.bootstrap.prefs.aspectRatio = val;
      await invoke("save_prefs", { prefs: state.bootstrap.prefs });
    }
  });

  els.selQuality.addEventListener("change", () => {
    const idx = Number(els.selQuality.value);
    const variants = state.player.resolved?.qualityVariants || [];
    const target = variants[idx];
    if (target) {
      const resumeAt = state.player.isLive ? 0 : els.video.currentTime;
      loadStreamUrl(target.streamUrl, state.player.resolved.mimeType, resumeAt);
      showToast("Calidad: " + target.label);
    }
  });

  els.selSubtitles.addEventListener("change", () => {
    const tracks = Array.from(els.video.textTracks || []);
    const chosen = Number(els.selSubtitles.value);
    tracks.forEach((tr, i) => {
      tr.mode = i === chosen ? "showing" : "disabled";
    });
  });

  els.video.addEventListener("playing", () => {
    els.spinner.classList.add("hidden");
    els.btnPlayPause.textContent = "⏸";
  });

  els.video.addEventListener("waiting", () => {
    els.spinner.classList.remove("hidden");
    els.statusMsg.textContent = "Cargando búfer...";
  });

  els.video.addEventListener("timeupdate", () => {
    const cur = els.video.currentTime || 0;
    const dur = els.video.duration || 0;
    els.timeCurrent.textContent = fmtTime(cur);
    if (Number.isFinite(dur) && dur > 0) {
      els.timeDuration.textContent = fmtTime(dur);
      els.seekBar.value = String((cur / dur) * 100);
    }
    if (!state.player.isLive && state.player.mediaItem && cur - state.player.lastSavedAt >= 10) {
      state.player.lastSavedAt = cur;
      saveWatchProgress(cur, dur);
    }
  });

  els.video.addEventListener("ended", () => {
    if (state.player.isLive) return;
    const cur = els.video.currentTime || 0;
    const dur = els.video.duration || 0;
    // Guard against premature stream drop at < 60s on long movies/episodes
    if (cur < 60 && (!Number.isFinite(dur) || dur > 90 || cur + 15 < dur)) {
      showToast("Reconectando señal...");
      switchBackupServer(true);
      return;
    }
    if (state.player.episodeIndex >= 0 && state.player.episodeIndex + 1 < state.player.episodes.length) {
      showToast("Siguiente episodio...");
      stepPlaylist(1);
    }
  });

  els.video.addEventListener("error", () => {
    if (state.player.active) {
      switchBackupServer(true);
    }
  });

  els.playerStage.addEventListener("mousemove", bumpHud);
  els.playerStage.addEventListener("click", (e) => {
    if (e.target === els.video || e.target === els.playerStage) {
      togglePlayPause();
      bumpHud();
    }
  });

  window.addEventListener("keydown", (e) => {
    if (!state.player.active) return;
    bumpHud();
    if (e.key === "Escape") {
      closePlayer();
    } else if (e.key === " " || e.key.toLowerCase() === "k") {
      e.preventDefault();
      togglePlayPause();
    } else if (e.key === "ArrowLeft") {
      e.preventDefault();
      seekRelative(-10);
    } else if (e.key === "ArrowRight") {
      e.preventDefault();
      seekRelative(10);
    } else if (e.key.toLowerCase() === "f") {
      e.preventDefault();
      toggleFullscreen();
    } else if (e.key.toLowerCase() === "m") {
      e.preventDefault();
      toggleMute();
    } else if (state.player.isLive && e.key === "ArrowUp") {
      e.preventDefault();
      stepPlaylist(-1);
    } else if (state.player.isLive && e.key === "ArrowDown") {
      e.preventDefault();
      stepPlaylist(1);
    }
  });
}

async function switchTab(tab) {
  state.tab = tab;
  state.detailItem = null;
  els.navBtns().forEach((b) => b.classList.toggle("active", b.dataset.tab === tab));

  const titles = {
    live: ["TV en Vivo", "Canales HD, deportes y M3U"],
    featured: ["Inicio", "Destacados y estrenos"],
    movies: ["Películas", "Catálogo completo HD"],
    series: ["Series", "Temporadas y episodios"],
    kids: ["Kids", "Animación y familia"],
    anime: ["Anime", "Series y películas anime"],
    novelas: ["Novelas", "Dramas y telenovelas"],
    search: ["Buscar", "Resultados del catálogo"],
    mylist: ["Mi Lista", "Favoritos e historial"],
    settings: ["Ajustes", "Red, DNS, identidad y addons M3U"],
  };
  const [t, sub] = titles[tab] || ["Mi TV +", ""];
  els.viewTitle.textContent = t;
  els.viewSubtitle.textContent = sub;
  render();

  if (tab === "live") {
    if (!state.liveChannels.length) await loadLiveTab();
  } else if (["featured", "movies", "series", "kids", "anime", "novelas"].includes(tab)) {
    if (!state.vodByTab[tab]) await loadVodTab(tab);
  } else if (tab === "search" && state.searchQuery) {
    await runSearch(state.searchQuery);
  }
}

async function refreshCurrentTab() {
  if (state.tab === "live") {
    state.liveChannels = [];
    await loadLiveTab();
  } else if (state.vodByTab[state.tab]) {
    delete state.vodByTab[state.tab];
    await loadVodTab(state.tab);
  } else if (state.tab === "search" && state.searchQuery) {
    await runSearch(state.searchQuery);
  } else if (state.tab === "settings") {
    state.bootstrap.portalStatus = await invoke("get_portal_status");
    updatePortalPill(state.bootstrap.portalStatus);
    render();
  }
}

async function loadLiveTab(append = false) {
  if (!append) {
    state.livePage = 1;
    els.viewContent.innerHTML = `<div class="empty-state">Cargando canales...</div>`;
  }
  try {
    const res = await invoke("get_live_channels", {
      columnId: state.liveCatId,
      categoryLabel: state.liveCatLabel,
      page: state.livePage,
      pageSize: 120,
    });
    state.liveChannels = append
      ? [...state.liveChannels, ...(res.channels || [])]
      : res.channels || [];
    state.liveHasMore = Boolean(res.hasMore);
    render();
  } catch (err) {
    els.viewContent.innerHTML = `<div class="empty-state">Error cargando canales: ${escapeHtml(err)}</div>`;
  }
}

async function loadVodTab(tab) {
  els.viewContent.innerHTML = `<div class="empty-state">Cargando catálogo...</div>`;
  try {
    const rootKey = tab === "novelas" ? "series" : tab;
    let items = await invoke("fetch_vod_home", { rootKey, page: 1 });
    if (tab === "novelas") {
      items = items.filter(
        (i) => i.kind === "NOVELA" || (i.sections || []).includes("NOVELAS") || (i.genres || []).some((g) => g.toLowerCase().includes("novela"))
      );
    }
    state.vodByTab[tab] = items || [];
    render();
  } catch (err) {
    els.viewContent.innerHTML = `<div class="empty-state">Sin conexión temporal: ${escapeHtml(err)}</div>`;
  }
}

async function runSearch(query) {
  els.viewContent.innerHTML = `<div class="empty-state">Buscando "${escapeHtml(query)}"...</div>`;
  try {
    state.searchResults = await invoke("search_vod", { query });
    render();
  } catch (err) {
    els.viewContent.innerHTML = `<div class="empty-state">Error buscando: ${escapeHtml(err)}</div>`;
  }
}

function render() {
  if (state.detailItem) {
    renderDetail(state.detailItem);
    return;
  }
  switch (state.tab) {
    case "live":
      renderLive();
      break;
    case "search":
      renderVodGrid(state.searchResults, `Resultados para "${state.searchQuery}"`);
      break;
    case "mylist":
      renderMyList();
      break;
    case "settings":
      renderSettings();
      break;
    default:
      renderVodTab(state.tab);
  }
}

function renderLive() {
  const catsHtml = (state.liveCategories || [])
    .map(
      (c) =>
        `<button class="cat-chip ${c.id === state.liveCatId ? "active" : ""}" data-cat="${escapeHtml(c.id)}" data-name="${escapeHtml(c.name)}">${escapeHtml(c.name)}</button>`
    )
    .join("");

  const favSet = new Set(state.bootstrap?.favoritesLive || []);
  const filter = state.liveFilter.toLowerCase();
  const filtered = state.liveChannels.filter(
    (c) => !filter || c.name.toLowerCase().includes(filter) || String(c.number).includes(filter)
  );

  const cardsHtml = filtered.length
    ? filtered
        .map((ch, idx) => {
          const isFav = favSet.has(ch.id);
          const logo = ch.logoUrl
            ? `<img class="ch-logo" src="${escapeHtml(ch.logoUrl)}" alt="" loading="lazy" />`
            : `<div class="ch-logo">${ch.number || "TV"}</div>`;
          return `
            <div class="channel-card" data-ch-idx="${idx}">
              ${logo}
              <div class="ch-info">
                <div class="ch-name">${escapeHtml(ch.name)}</div>
                <div class="ch-sub">#${ch.number} · ${escapeHtml(ch.category)}</div>
              </div>
              <button class="fav-star ${isFav ? "on" : ""}" data-fav-live="${escapeHtml(ch.id)}" title="Favorito">${isFav ? "★" : "☆"}</button>
            </div>
          `;
        })
        .join("")
    : `<div class="empty-state">No hay canales disponibles en esta categoría.</div>`;

  els.viewContent.innerHTML = `
    <div class="live-shell">
      <div class="live-cats">${catsHtml}</div>
      <div class="live-grid">${cardsHtml}</div>
      ${state.liveHasMore ? `<div style="text-align:center;margin-top:10px;"><button id="btn-more-live" class="btn-secondary">Cargar más canales</button></div>` : ""}
    </div>
  `;

  els.viewContent.querySelectorAll("[data-cat]").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.liveCatId = btn.dataset.cat;
      state.liveCatLabel = btn.dataset.name;
      loadLiveTab(false);
    });
  });

  els.viewContent.querySelectorAll("[data-ch-idx]").forEach((card) => {
    card.addEventListener("click", (e) => {
      if (e.target.closest("[data-fav-live]")) return;
      const ch = filtered[Number(card.dataset.chIdx)];
      if (ch) playLiveChannel(ch, filtered);
    });
  });

  els.viewContent.querySelectorAll("[data-fav-live]").forEach((btn) => {
    btn.addEventListener("click", async (e) => {
      e.stopPropagation();
      state.bootstrap.favoritesLive = await invoke("toggle_favorite_live", { id: btn.dataset.favLive });
      renderLive();
    });
  });

  const moreBtn = document.getElementById("btn-more-live");
  if (moreBtn) {
    moreBtn.addEventListener("click", () => {
      state.livePage += 1;
      loadLiveTab(true);
    });
  }
}

function renderVodTab(tab) {
  const items = state.vodByTab[tab];
  if (!items) {
    els.viewContent.innerHTML = `<div class="empty-state">Cargando...</div>`;
    return;
  }

  let html = "";
  if (tab === "featured" && (state.bootstrap?.history || []).length) {
    const histItems = state.bootstrap.history.slice(0, 10);
    html += `
      <div class="rail-section">
        <div class="rail-header"><div class="rail-title">Continuar viendo</div></div>
        <div class="vod-grid">${histItems.map((h) => vodCardHtml(h.item, h)).join("")}</div>
      </div>
    `;
  }

  // Group into rails if multiple railNames exist
  const grouped = new Map();
  items.forEach((it) => {
    const key = it.railName || "Catálogo";
    if (!grouped.has(key)) grouped.set(key, []);
    grouped.get(key).push(it);
  });

  grouped.forEach((list, railName) => {
    html += `
      <div class="rail-section">
        <div class="rail-header">
          <div class="rail-title">${escapeHtml(railName)}</div>
          <span class="muted">${list.length} títulos</span>
        </div>
        <div class="vod-grid">${list.map((it) => vodCardHtml(it)).join("")}</div>
      </div>
    `;
  });

  els.viewContent.innerHTML = html || `<div class="empty-state">Sin contenido disponible.</div>`;
  bindVodCardClicks(items);
}

function renderVodGrid(items, heading) {
  els.viewContent.innerHTML = `
    <div class="rail-section">
      <div class="rail-header">
        <div class="rail-title">${escapeHtml(heading)}</div>
        <span class="muted">${items.length} resultados</span>
      </div>
      <div class="vod-grid">${items.length ? items.map((i) => vodCardHtml(i)).join("") : `<div class="empty-state">Sin coincidencias</div>`}</div>
    </div>
  `;
  bindVodCardClicks(items);
}

function renderMyList() {
  const favIds = new Set(state.bootstrap?.favoritesVod || []);
  const allKnown = [
    ...(state.bootstrap?.snapshotVod || []),
    ...Object.values(state.vodByTab).flat(),
    ...(state.bootstrap?.history || []).map((h) => h.item),
  ];
  const byId = new Map();
  allKnown.forEach((i) => byId.set(i.id, i));
  const favItems = Array.from(favIds).map((id) => byId.get(id)).filter(Boolean);
  const histEntries = state.bootstrap?.history || [];

  let html = "";
  html += `
    <div class="rail-section">
      <div class="rail-header"><div class="rail-title">Favoritos</div><span class="muted">${favItems.length}</span></div>
      <div class="vod-grid">${favItems.length ? favItems.map((i) => vodCardHtml(i)).join("") : `<div class="muted">Aún no tienes favoritos guardados.</div>`}</div>
    </div>
    <div class="rail-section">
      <div class="rail-header"><div class="rail-title">Historial</div><span class="muted">${histEntries.length}</span></div>
      <div class="vod-grid">${histEntries.length ? histEntries.map((h) => vodCardHtml(h.item, h)).join("") : `<div class="muted">Aún no has reproducido contenido.</div>`}</div>
    </div>
  `;
  els.viewContent.innerHTML = html;
  bindVodCardClicks([...favItems, ...histEntries.map((h) => h.item)]);
}

function vodCardHtml(item, histEntry = null) {
  const poster = item.posterUrl
    ? `<img src="${escapeHtml(item.posterUrl)}" alt="" loading="lazy" />`
    : `<div class="vod-fallback">${escapeHtml(item.title)}</div>`;
  const pct =
    histEntry && histEntry.durationSecs > 0
      ? Math.min(100, Math.max(4, (histEntry.positionSecs / histEntry.durationSecs) * 100))
      : 0;
  return `
    <div class="vod-card" data-vod-id="${escapeHtml(item.id)}">
      <div class="vod-poster-wrap">
        ${poster}
        <div class="badge-row">
          <span class="badge">${item.year || 2025}</span>
          <span class="badge gold">★ ${(item.rating || 7.5).toFixed(1)}</span>
        </div>
        ${pct > 0 ? `<div class="progress-bar-wrap"><div class="progress-bar-fill" style="width:${pct}%"></div></div>` : ""}
      </div>
      <div class="vod-info">
        <div class="vod-title" title="${escapeHtml(item.title)}">${escapeHtml(item.title)}</div>
        <div class="vod-meta">${item.portalType === "teleplay" ? "Serie" : "Película"} · ${(item.genres || [])[0] || "HD"}</div>
      </div>
    </div>
  `;
}

function bindVodCardClicks(pool) {
  const map = new Map();
  (pool || []).forEach((i) => map.set(i.id, i));
  (state.bootstrap?.history || []).forEach((h) => map.set(h.item.id, h.item));

  els.viewContent.querySelectorAll("[data-vod-id]").forEach((card) => {
    card.addEventListener("click", async () => {
      const base = map.get(card.dataset.vodId);
      if (!base) return;
      state.detailItem = base;
      state.selectedSeasonIdx = 0;
      renderDetail(base);
      try {
        const enriched = await invoke("fetch_vod_detail", { item: base });
        if (state.detailItem?.id === base.id) {
          state.detailItem = enriched;
          renderDetail(enriched);
        }
      } catch {}
    });
  });
}

function renderDetail(item) {
  const isFav = (state.bootstrap?.favoritesVod || []).includes(item.id);
  const seasons = item.seasons || [];
  const isSeries = seasons.length > 0 || item.portalType === "teleplay";
  const activeSeason = seasons[state.selectedSeasonIdx] || seasons[0];
  const hist = (state.bootstrap?.history || []).find((h) => h.item.id === item.id);

  els.viewContent.innerHTML = `
    <div style="margin-bottom:12px;">
      <button id="btn-back-detail" class="btn-secondary">← Volver al catálogo</button>
    </div>
    <div class="detail-hero">
      ${item.backdropUrl ? `<div class="detail-backdrop" style="background-image:url('${escapeHtml(item.backdropUrl)}')"></div>` : ""}
      <div class="detail-inner">
        ${item.posterUrl ? `<img class="detail-poster" src="${escapeHtml(item.posterUrl)}" alt="" />` : ""}
        <div class="detail-body">
          <div class="detail-title">${escapeHtml(item.title)}</div>
          <div class="detail-pills">
            <span class="pill">★ ${(item.rating || 7.5).toFixed(1)}</span>
            <span class="pill">${item.year || 2025}</span>
            <span class="pill">${item.durationMinutes || 95} min</span>
            ${(item.genres || []).slice(0, 3).map((g) => `<span class="pill">${escapeHtml(g)}</span>`).join("")}
          </div>
          <div class="detail-synopsis">${escapeHtml(item.synopsis || "Disponible en Mi TV +.")}</div>
          ${item.cast?.length ? `<div class="muted">Reparto: ${escapeHtml(item.cast.slice(0, 6).join(", "))}</div>` : ""}
          <div class="detail-actions">
            <button id="btn-play-main" class="btn-primary">${hist ? "▶ Reanudar" : "▶ Reproducir"}</button>
            <button id="btn-toggle-fav-vod" class="btn-secondary">${isFav ? "★ En Mi Lista" : "☆ Agregar a Mi Lista"}</button>
          </div>
        </div>
      </div>
    </div>
    ${
      isSeries && seasons.length
        ? `
        <div class="season-tabs">
          ${seasons.map((s, idx) => `<button class="cat-chip ${idx === state.selectedSeasonIdx ? "active" : ""}" data-season-idx="${idx}">${escapeHtml(s.title)}</button>`).join("")}
        </div>
        <div class="ep-grid">
          ${(activeSeason?.episodes || [])
            .map(
              (ep, eIdx) => `
              <div class="ep-card" data-ep-idx="${eIdx}">
                <div class="ep-num">${ep.episodeNumber}</div>
                <div style="min-width:0;flex:1;">
                  <div class="ch-name">${escapeHtml(ep.title)}</div>
                  <div class="ch-sub">${ep.durationMinutes || 45} min</div>
                </div>
              </div>
            `
            )
            .join("")}
        </div>
      `
        : ""
    }
  `;

  document.getElementById("btn-back-detail").addEventListener("click", () => {
    state.detailItem = null;
    render();
  });

  document.getElementById("btn-toggle-fav-vod").addEventListener("click", async () => {
    state.bootstrap.favoritesVod = await invoke("toggle_favorite_vod", { id: item.id });
    renderDetail(item);
  });

  document.getElementById("btn-play-main").addEventListener("click", () => {
    if (activeSeason?.episodes?.length) {
      playVodEpisode(item, activeSeason.episodes, 0, hist?.positionSecs || 0);
    } else {
      playVodMovie(item, hist?.positionSecs || 0);
    }
  });

  els.viewContent.querySelectorAll("[data-season-idx]").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.selectedSeasonIdx = Number(btn.dataset.seasonIdx);
      renderDetail(item);
    });
  });

  els.viewContent.querySelectorAll("[data-ep-idx]").forEach((card) => {
    card.addEventListener("click", () => {
      const idx = Number(card.dataset.epIdx);
      playVodEpisode(item, activeSeason.episodes, idx, 0);
    });
  });
}

function renderSettings() {
  const st = state.bootstrap?.portalStatus || {};
  const prefs = state.bootstrap?.prefs || {};
  const sources = state.bootstrap?.m3uSources || [];

  els.viewContent.innerHTML = `
    <div class="settings-grid">
      <div class="panel-card">
        <h3>Estado del Portal e Identidad</h3>
        <div class="row-between"><span class="muted">Estado</span><strong>${st.ready ? "Conectado" : "Sin sesión"}</strong></div>
        <div class="row-between"><span class="muted">Servidor</span><span>${escapeHtml(st.preferredHost || "Auto")}</span></div>
        <div class="row-between"><span class="muted">Semillas disponibles</span><span>${st.usableSeeds ?? 0} / ${st.totalSeeds ?? 0}</span></div>
        <div class="form-row">
          <button id="btn-net-check" class="btn-secondary">Probar Red</button>
        </div>
        <div class="muted" style="font-size:12px;">La identidad de sesión se renueva automáticamente si alguna señal o episodio presenta bloqueos.</div>
        <div id="net-diag-result" class="muted"></div>
      </div>

      <div class="panel-card">
        <h3>Red y Reproducción</h3>
        <div class="row-between">
          <span>Modo DNS</span>
          <select id="set-dns-mode" class="hud-select">
            <option value="DIRECT" ${prefs.dnsMode !== "API_DOH" ? "selected" : ""}>Directo (Sistema primero)</option>
            <option value="API_DOH" ${prefs.dnsMode === "API_DOH" ? "selected" : ""}>DoH (Multi-DNS cifrado)</option>
          </select>
        </div>
        <div class="row-between">
          <span>Calidad VOD preferida</span>
          <select id="set-vod-q" class="hud-select">
            <option value="1080" ${prefs.preferredVodHeight === 1080 ? "selected" : ""}>1080p Full HD</option>
            <option value="720" ${prefs.preferredVodHeight === 720 ? "selected" : ""}>720p HD</option>
            <option value="480" ${prefs.preferredVodHeight === 480 ? "selected" : ""}>480p SD</option>
          </select>
        </div>
        <div class="row-between">
          <span>Historial de reproducción</span>
          <button id="btn-clear-history" class="btn-secondary">Limpiar historial</button>
        </div>
      </div>

      <div class="panel-card" style="grid-column: 1 / -1;">
        <h3>Addons IPTV y Listas M3U</h3>
        <form id="form-add-m3u" class="form-row">
          <input id="m3u-name" class="text-input" placeholder="Nombre de lista (ej. Mi Lista IPTV)" required />
          <input id="m3u-url" class="text-input" placeholder="https://.../playlist.m3u" required />
          <button type="submit" class="btn-primary">+ Agregar M3U</button>
        </form>
        <div style="display:grid;grid-template-columns:repeat(auto-fill,minmax(300px,1fr));gap:10px;">
          ${sources
            .map(
              (s) => `
            <div class="ep-card" style="cursor:default;justify-content:space-between;">
              <div style="min-width:0;flex:1;">
                <div class="ch-name">${escapeHtml(s.name)}</div>
                <div class="ch-sub">${escapeHtml(s.description)}${s.channelCount ? ` · ${s.channelCount} canales` : ""}</div>
              </div>
              <div style="display:flex;gap:6px;align-items:center;">
                <button class="chip-btn" data-toggle-m3u="${escapeHtml(s.id)}" data-enabled="${s.isEnabled}">
                  ${s.isEnabled ? "Activo ✓" : "Activar"}
                </button>
                ${!s.isPreset ? `<button class="btn-secondary" data-del-m3u="${escapeHtml(s.id)}">✕</button>` : ""}
              </div>
            </div>
          `
            )
            .join("")}
        </div>
      </div>
    </div>
  `;

  document.getElementById("btn-net-check").addEventListener("click", async () => {
    const out = document.getElementById("net-diag-result");
    out.textContent = "Probando DNS, DoH y servidores...";
    const res = await invoke("run_network_check");
    out.textContent = res.summary;
  });

  document.getElementById("set-dns-mode").addEventListener("change", async (e) => {
    state.bootstrap.prefs = await invoke("set_dns_mode", { mode: e.target.value });
    applyPrefsToUi();
    showToast("DNS actualizado");
  });

  document.getElementById("set-vod-q").addEventListener("change", async (e) => {
    state.bootstrap.prefs.preferredVodHeight = Number(e.target.value);
    state.bootstrap.prefs = await invoke("save_prefs", { prefs: state.bootstrap.prefs });
    showToast("Calidad preferida guardada");
  });

  document.getElementById("btn-clear-history").addEventListener("click", async () => {
    await invoke("clear_history");
    state.bootstrap.history = [];
    showToast("Historial limpiado");
  });

  document.getElementById("form-add-m3u").addEventListener("submit", async (e) => {
    e.preventDefault();
    const name = document.getElementById("m3u-name").value.trim();
    const url = document.getElementById("m3u-url").value.trim();
    try {
      showToast("Descargando lista M3U...");
      const res = await invoke("add_custom_m3u", { name, url });
      state.bootstrap.m3uSources = res.sources;
      renderSettings();
      showToast(`Agregados ${res.channels.length} canales`);
    } catch (err) {
      showToast("Error M3U: " + err);
    }
  });

  els.viewContent.querySelectorAll("[data-toggle-m3u]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const next = btn.dataset.enabled !== "true";
      try {
        showToast(next ? "Sincronizando canales M3U..." : "Desactivando fuente...");
        state.bootstrap.m3uSources = await invoke("toggle_m3u_source", {
          sourceId: btn.dataset.toggleM3u,
          enabled: next,
        });
        renderSettings();
      } catch (err) {
        showToast("Error M3U: " + err);
      }
    });
  });

  els.viewContent.querySelectorAll("[data-del-m3u]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      state.bootstrap.m3uSources = await invoke("remove_m3u_source", { sourceId: btn.dataset.delM3u });
      renderSettings();
    });
  });
}

// ─────────────────────────────────────────────────────────────────────────────
// Playback Engine
// ─────────────────────────────────────────────────────────────────────────────

async function playLiveChannel(ch, channelList) {
  openPlayerShell({
    isLive: true,
    title: ch.name,
    subtitle: `#${ch.number} · ${ch.category}`,
    episodes: channelList,
    episodeIndex: channelList.findIndex((c) => c.id === ch.id),
  });
  try {
    const resolved = await invoke("resolve_live_play", {
      streamUrl: ch.streamUrl,
      channelCode: ch.channelCode || "",
      isTvPlus: Boolean(ch.isTvPlus),
      force: false,
      trackIndex: null,
      preferredHeight: 720,
    });
    startResolvedPlayback(resolved, 0);
  } catch (err) {
    els.spinner.classList.add("hidden");
    showToast("No se pudo abrir canal: " + err);
  }
}

async function playVodMovie(item, resumeSecs = 0) {
  openPlayerShell({
    isLive: false,
    title: item.title,
    subtitle: `${item.year || 2025} · HD`,
    mediaItem: item,
  });
  try {
    const resolved = await invoke("resolve_vod_play", {
      contentId: item.id,
      seriesId: null,
      trackIndex: null,
      preferredHeight: state.bootstrap?.prefs?.preferredVodHeight || 720,
    });
    startResolvedPlayback(resolved, resumeSecs);
  } catch (err) {
    els.spinner.classList.add("hidden");
    showToast("Error reproduciendo película: " + err);
  }
}

async function playVodEpisode(seriesItem, episodes, epIndex, resumeSecs = 0) {
  const ep = episodes[epIndex];
  if (!ep) return;
  openPlayerShell({
    isLive: false,
    title: seriesItem.title,
    subtitle: `T${ep.seasonNumber} · E${ep.episodeNumber} · ${ep.title}`,
    mediaItem: seriesItem,
    episodes,
    episodeIndex: epIndex,
  });
  try {
    const resolved = await invoke("resolve_vod_play", {
      contentId: ep.id,
      seriesId: ep.seriesId || seriesItem.id,
      trackIndex: null,
      preferredHeight: state.bootstrap?.prefs?.preferredVodHeight || 720,
    });
    startResolvedPlayback(resolved, resumeSecs);
  } catch (err) {
    els.spinner.classList.add("hidden");
    showToast("Error reproduciendo episodio: " + err);
  }
}

function openPlayerShell({ isLive, title, subtitle, mediaItem = null, episodes = [], episodeIndex = -1 }) {
  cleanupMedia();
  state.player.active = true;
  state.player.isLive = isLive;
  state.player.title = title;
  state.player.subtitle = subtitle;
  state.player.mediaItem = mediaItem;
  state.player.episodes = episodes;
  state.player.episodeIndex = episodeIndex;
  state.player.resolved = null;
  state.player.backupIdx = 0;
  state.player.autoRecovered = false;
  state.player.lastSavedAt = 0;

  els.playerTitle.textContent = title;
  els.playerSub.textContent = subtitle;
  els.seekRow.classList.toggle("hidden", isLive);
  els.btnRw.classList.toggle("hidden", isLive);
  els.btnFf.classList.toggle("hidden", isLive);
  const hasList = episodes.length > 1;
  els.btnPrevEp.classList.toggle("hidden", !hasList);
  els.btnNextEp.classList.toggle("hidden", !hasList);
  els.selQuality.classList.add("hidden");
  els.selSubtitles.classList.add("hidden");
  els.btnNextBackup.classList.add("hidden");
  els.spinner.classList.remove("hidden");
  els.statusMsg.textContent = "Conectando señal...";
  els.playerModal.classList.remove("hidden");
  bumpHud();
}

function startResolvedPlayback(resolved, resumeSecs = 0) {
  state.player.resolved = resolved;
  state.player.backupIdx = 0;

  // Populate qualities
  const variants = resolved.qualityVariants || [];
  if (variants.length > 1) {
    els.selQuality.innerHTML = variants
      .map((v, i) => `<option value="${i}" ${i === resolved.selectedTrackIndex ? "selected" : ""}>${escapeHtml(v.label)}</option>`)
      .join("");
    els.selQuality.classList.remove("hidden");
  }

  // Populate subtitles
  els.video.querySelectorAll("track").forEach((t) => t.remove());
  const subs = resolved.subtitles || [];
  if (subs.length > 0) {
    els.selSubtitles.innerHTML =
      `<option value="-1">Subtítulos: Off</option>` +
      subs.map((s, i) => `<option value="${i}">${escapeHtml(s.language)}</option>`).join("");
    els.selSubtitles.classList.remove("hidden");
    subs.forEach((s) => {
      const track = document.createElement("track");
      track.kind = "subtitles";
      track.label = s.language;
      track.src = s.proxyUrl || s.url;
      track.default = false;
      els.video.appendChild(track);
    });
  }

  const backups = resolved.backupUrls || [];
  els.btnNextBackup.classList.toggle("hidden", backups.length === 0);

  loadStreamUrl(resolved.proxyUrl || resolved.url, resolved.mimeType, resumeSecs);
}

function loadStreamUrl(streamUrl, mimeType, resumeSecs = 0) {
  if (state.player.hls) {
    state.player.hls.destroy();
    state.player.hls = null;
  }
  const isHls =
    (mimeType || "").includes("mpegurl") ||
    streamUrl.includes(".m3u8") ||
    state.player.isLive;

  const seekAndPlay = () => {
    if (resumeSecs > 5 && !state.player.isLive) {
      try {
        els.video.currentTime = resumeSecs;
      } catch {}
    }
    els.video.play().catch(() => {});
  };

  if (isHls && window.Hls && window.Hls.isSupported()) {
    const hls = new window.Hls({
      lowLatencyMode: state.player.isLive,
      enableWorker: true,
      maxBufferLength: state.player.isLive ? 14 : 30,
    });
    state.player.hls = hls;
    hls.loadSource(streamUrl);
    hls.attachMedia(els.video);
    hls.on(window.Hls.Events.MANIFEST_PARSED, seekAndPlay);
    hls.on(window.Hls.Events.ERROR, (_evt, data) => {
      if (!data?.fatal) return;
      const code = data?.response?.code || 0;
      const backups = state.player.resolved?.backupUrls || [];
      if ([401, 403, 410, 451].includes(code) &&
          !state.player.autoRecovered &&
          (!backups.length || state.player.backupIdx >= backups.length)) {
        const resumeAt = state.player.isLive ? 0 : (els.video.currentTime || 0);
        attemptAutoIdentityRecovery(resumeAt).then((ok) => {
          if (!ok) {
            els.spinner.classList.add("hidden");
            showToast("Error de reproducción en la señal actual");
          }
        });
        return;
      }
      switchBackupServer(true);
    });
  } else {
    els.video.src = streamUrl;
    els.video.addEventListener("loadedmetadata", seekAndPlay, { once: true });
    els.video.play().catch(() => {});
  }
}

async function attemptAutoIdentityRecovery(resumeAt = 0) {
  if (!state.player.active || state.player.autoRecovered) return false;
  state.player.autoRecovered = true;

  try {
    let resolved = null;
    if (state.player.isLive) {
      const ch = state.player.episodes[state.player.episodeIndex];
      if (!ch) return false;
      const isPortalOrTvPlus = Boolean(
        ch.isTvPlus ||
        (ch.streamUrl || "").startsWith("portal:") ||
        (ch.streamUrl || "").startsWith("tvplus:") ||
        (ch.channelCode || "").trim()
      );
      if (!isPortalOrTvPlus) return false;
      els.spinner.classList.remove("hidden");
      els.statusMsg.textContent = "Renovando acceso y reconectando...";
      resolved = await invoke("resolve_live_play", {
        streamUrl: ch.streamUrl,
        channelCode: ch.channelCode || "",
        isTvPlus: Boolean(ch.isTvPlus),
        force: true,
        trackIndex: null,
        preferredHeight: 720,
        autoReset: true,
      });
    } else if (state.player.mediaItem) {
      const ep = state.player.episodes[state.player.episodeIndex];
      const contentId = ep ? ep.id : state.player.mediaItem.id;
      const seriesId = ep ? (ep.seriesId || state.player.mediaItem.id) : null;
      els.spinner.classList.remove("hidden");
      els.statusMsg.textContent = "Renovando acceso y reconectando...";
      resolved = await invoke("resolve_vod_play", {
        contentId,
        seriesId,
        trackIndex: null,
        preferredHeight: state.bootstrap?.prefs?.preferredVodHeight || 720,
        autoReset: true,
      });
    }
    if (!resolved) return false;
    startResolvedPlayback(resolved, resumeAt);
    invoke("get_portal_status").then((st) => {
      if (state.bootstrap) state.bootstrap.portalStatus = st;
      updatePortalPill(st);
    }).catch(() => {});
    return true;
  } catch {
    return false;
  }
}

function switchBackupServer(automatic = false) {
  const backups = state.player.resolved?.backupUrls || [];
  if (!backups.length || state.player.backupIdx >= backups.length) {
    if (automatic && !state.player.autoRecovered) {
      const resumeAt = state.player.isLive ? 0 : (els.video.currentTime || 0);
      attemptAutoIdentityRecovery(resumeAt).then((ok) => {
        if (!ok) {
          els.spinner.classList.add("hidden");
          showToast("Error de reproducción en la señal actual");
        }
      });
      return;
    }
    els.spinner.classList.add("hidden");
    if (automatic) showToast("Error de reproducción en la señal actual");
    return;
  }
  const next = backups[state.player.backupIdx];
  state.player.backupIdx += 1;
  const resumeAt = state.player.isLive ? 0 : els.video.currentTime;
  showToast(`Cambiando a respaldo (${state.player.backupIdx}/${backups.length})`);
  loadStreamUrl(next.url, state.player.resolved?.mimeType, resumeAt);
}

function stepPlaylist(delta) {
  const list = state.player.episodes;
  if (!list.length) return;
  const nextIdx = (state.player.episodeIndex + delta + list.length) % list.length;
  if (state.player.isLive) {
    playLiveChannel(list[nextIdx], list);
  } else {
    playVodEpisode(state.player.mediaItem, list, nextIdx, 0);
  }
}

function cleanupMedia() {
  if (state.player.hls) {
    state.player.hls.destroy();
    state.player.hls = null;
  }
  els.video.pause();
  els.video.removeAttribute("src");
  els.video.load();
}

function closePlayer() {
  if (!state.player.isLive && state.player.mediaItem && els.video.currentTime > 5) {
    saveWatchProgress(els.video.currentTime, els.video.duration || 0);
  }
  state.player.active = false;
  cleanupMedia();
  els.playerModal.classList.add("hidden");
  setFullscreen(false);
}

function togglePlayPause() {
  if (els.video.paused) {
    els.video.play().catch(() => {});
    els.btnPlayPause.textContent = "⏸";
  } else {
    els.video.pause();
    els.btnPlayPause.textContent = "▶";
  }
}

function seekRelative(delta) {
  if (state.player.isLive) return;
  els.video.currentTime = Math.max(0, (els.video.currentTime || 0) + delta);
}

function toggleMute() {
  els.video.muted = !els.video.muted;
  els.btnMute.textContent = els.video.muted ? "🔇" : "🔊";
}

function applyAspectRatio(mode) {
  els.video.classList.remove("aspect-cover", "aspect-fill", "aspect-43");
  if (mode === "COVER") els.video.classList.add("aspect-cover");
  else if (mode === "FILL_16_9") els.video.classList.add("aspect-fill");
  else if (mode === "RATIO_4_3") els.video.classList.add("aspect-43");
}

async function toggleFullscreen() {
  try {
    if (getCurrentWindow) {
      const win = getCurrentWindow();
      const cur = await win.isFullscreen();
      await win.setFullscreen(!cur);
      return;
    }
  } catch {}
  if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
  else els.playerStage.requestFullscreen?.().catch(() => {});
}

async function setFullscreen(enabled) {
  try {
    if (getCurrentWindow) {
      await getCurrentWindow().setFullscreen(enabled);
    }
  } catch {}
}

function bumpHud() {
  els.hud.classList.remove("idle");
  clearTimeout(state.player.hudTimer);
  state.player.hudTimer = setTimeout(() => {
    if (state.player.active && !els.video.paused) {
      els.hud.classList.add("idle");
    }
  }, 3200);
}

async function saveWatchProgress(pos, dur) {
  if (!state.player.mediaItem) return;
  const ep = state.player.episodes[state.player.episodeIndex];
  const entry = {
    item: state.player.mediaItem,
    positionSecs: pos,
    durationSecs: Number.isFinite(dur) ? dur : 0,
    updatedAtMs: Date.now(),
    lastEpisodeId: ep?.id || "",
    lastEpisodeLabel: ep ? `T${ep.seasonNumber} E${ep.episodeNumber}` : "",
  };
  try {
    state.bootstrap.history = await invoke("save_history", { entry });
  } catch {}
}

window.addEventListener("DOMContentLoaded", init);
