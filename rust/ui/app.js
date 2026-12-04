const invoke = window.__TAURI__?.core?.invoke;
let activeTab = "home";
let showingDetail = false;
let showingPlayer = false;
let activeLinkIdx = 0;
let activeEpisodeData = "";
let searchQuery = "";
let toastMsg = null;
let appState = {
  providers: [],
  activeProvider: null,
  home: null,
  searchResults: [],
  detail: null,
  links: [],
  subtitles: [],
  playback: { isPlaying: false },
  bookmarks: [],
  downloads: [],
  repos: [],
  availablePlugins: [],
  installedPlugins: [],
};

function esc(val) {
  return String(val ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function safeUrl(url) {
  const s = String(url ?? "").trim();
  if (!s) return "";
  if (/^https?:\/\//i.test(s)) return esc(s);
  return "";
}

function notify(msg) {
  toastMsg = msg;
  render();
  setTimeout(() => {
    toastMsg = null;
    render();
  }, 2800);
}

async function dispatch(event) {
  if (!invoke) {
    notify("Tauri IPC unavailable (window.__TAURI__ missing)");
    return;
  }
  try {
    if (event.type === "addRepo") notify("Fetching repository...");
    appState = await invoke("dispatch", { event });
    if (event.type === "loadDetail") showingDetail = true;
    if (event.type === "playEpisode") {
      activeLinkIdx = 0;
      activeEpisodeData = event.data;
      showingPlayer = true;
    }
    if (event.type === "toggleBookmark") notify("Updated library bookmark");
    if (event.type === "addRepo") {
      notify(`Loaded ${appState.availablePlugins?.length || 0} plugins`);
    }
    if (event.type === "installPlugin") notify("Plugin installed");
    render();
  } catch (err) {
    notify(String(err));
  }
}

function posterCard(item) {
  const badge = esc(item.quality || item.type || "HD");
  const poster = safeUrl(item.posterUrl);
  const img = poster ? `<img src="${poster}" alt="" loading="lazy" />` : "";
  return `
    <button class="poster-card" data-action="load-detail" data-provider="${esc(item.apiName)}" data-url="${esc(item.url)}">
      <div class="poster-art">${img}<span class="poster-badge">${badge}</span></div>
      <div class="poster-title">${esc(item.name)}</div>
      <div class="poster-sub">${esc(item.apiName)}${item.year ? ` · ${esc(item.year)}` : ""}</div>
    </button>`;
}

function renderHome() {
  const rows = appState.home?.items || [];
  const featured = rows[0]?.list?.[0];
  const hero = featured
    ? `
      <section class="hero">
        <div class="hero-meta">
          <span class="pill primary">${esc(featured.apiName)}</span>
          <span class="pill ongoing">${esc(featured.type)}</span>
          ${featured.year ? `<span class="pill">${esc(featured.year)}</span>` : ""}
        </div>
        <h1>${esc(featured.name)}</h1>
        <p>Powered by RustStream Core · Extensions, SQLite Library, DoH Networking &amp; Local Playback.</p>
        <div class="hero-actions">
          <button class="btn btn-primary" data-action="load-detail" data-provider="${esc(featured.apiName)}" data-url="${esc(featured.url)}">▶ Watch Now</button>
          <button class="btn btn-secondary" data-action="load-detail" data-provider="${esc(featured.apiName)}" data-url="${esc(featured.url)}">ⓘ Details</button>
        </div>
      </section>`
    : `<section class="hero"><h1>RustStream</h1><p>Install a WASM extension or select a provider to load your home feed.</p></section>`;

  const providerChips = appState.providers.length
    ? `<div class="chips">${appState.providers
        .map(
          (p) =>
            `<button class="chip ${p.name === appState.activeProvider ? "active" : ""}" data-action="load-home" data-provider="${esc(p.name)}">${esc(p.name)}</button>`
        )
        .join("")}</div>`
    : "";

  const carousels = rows
    .map(
      (r) => `
      <section class="section">
        <div class="section-header"><h2 class="section-title">${esc(r.name)}</h2></div>
        <div class="carousel">${(r.list || []).map(posterCard).join("")}</div>
      </section>`
    )
    .join("");

  return hero + providerChips + carousels;
}

function renderDetail() {
  const d = appState.detail;
  if (!d) return "";
  const isBookmarked = appState.bookmarks.some((b) => b.url === d.url);
  const episodes = (d.episodes || [])
    .map(
      (ep, i) => `
      <div class="episode-row">
        <div>
          <strong>${esc(ep.name || `Episode ${ep.episode ?? i + 1}`)}</strong>
          <div style="color:var(--muted);font-size:12px">${ep.season ? `Season ${esc(ep.season)}` : esc(d.type)}</div>
        </div>
        <button class="btn btn-primary" data-action="play-episode" data-provider="${esc(d.apiName)}" data-ep="${esc(ep.data)}">▶ Play</button>
      </div>`
    )
    .join("");

  const poster = safeUrl(d.posterUrl);
  return `
    <div class="detail-page">
      <button class="back-btn" data-action="close-detail">← Back</button>
      <div class="detail-header">
        <div class="detail-poster">${poster ? `<img src="${poster}" style="width:100%;height:100%;object-fit:cover;border-radius:12px"/>` : esc(d.type)}</div>
        <div class="detail-info">
          <div class="hero-meta">
            <span class="pill primary">${esc(d.apiName)}</span>
            <span class="pill">${esc(d.type)}</span>
            ${d.year ? `<span class="pill">${esc(d.year)}</span>` : ""}
          </div>
          <h1>${esc(d.name)}</h1>
          <p>${esc(d.plot || "No synopsis available.")}</p>
          <div class="hero-actions">
            ${d.episodes?.[0] ? `<button class="btn btn-primary" data-action="play-episode" data-provider="${esc(d.apiName)}" data-ep="${esc(d.episodes[0].data)}">▶ Play</button>` : ""}
            <button class="btn btn-secondary" data-action="toggle-bookmark">${isBookmarked ? "✓ In Library" : "+ Add to Library"}</button>
          </div>
        </div>
      </div>
      <h2>Episodes (${esc(d.episodes?.length || 0)})</h2>
      <div class="episode-list">${episodes || `<p style="color:var(--muted)">No episodes listed.</p>`}</div>
    </div>`;
}

function renderSearch() {
  return `
    <div class="search-bar">
      <input id="q" class="search-input" value="${esc(searchQuery)}" placeholder="Search movies, series, anime..." />
      <button class="btn btn-primary" data-action="search">Search</button>
    </div>
    <section class="section">
      <div class="grid">${(appState.searchResults || []).map(posterCard).join("") || `<p style="color:var(--muted)">Type a query to search across all active providers.</p>`}</div>
    </section>`;
}

function renderLibrary() {
  const cards = (appState.bookmarks || []).map(posterCard).join("");
  return `<section class="section"><h1>Library</h1><div class="grid">${cards || `<p style="color:var(--muted)">Your bookmarked titles will appear here.</p>`}</div></section>`;
}

function renderDownloads() {
  const rows = (appState.downloads || [])
    .map((j) => `<div class="setting-item"><div><strong>${esc(j.url)}</strong><small>${esc(j.downloadedBytes)} bytes · ${esc(j.state)}</small></div></div>`)
    .join("");
  return `<section class="section"><h1>Downloads</h1><div class="settings-group">${rows || `<div class="setting-item"><small>No active or completed downloads.</small></div>`}</div></section>`;
}

function renderSettings() {
  const provs = (appState.providers || [])
    .map((p) => `<div class="setting-item"><div><strong>${esc(p.name)}</strong><small>${esc(p.mainUrl)} · ${esc(p.lang)}</small></div><span class="pill">Active</span></div>`)
    .join("");
  const avail = (appState.availablePlugins || [])
    .map((p) => {
      const installed = (appState.installedPlugins || []).includes(p.internalName);
      const isCs3 = (p.url || "").toLowerCase().endsWith(".cs3");
      return `<div class="setting-item">
        <div><strong>${esc(p.name)}</strong> <span class="pill">${isCs3 ? ".cs3" : ".wasm"}</span><small>v${esc(p.version)} · ${esc(p.language || "universal")}</small></div>
        ${
          installed
            ? `<button class="btn btn-secondary" data-action="uninstall-plugin" data-name="${esc(p.internalName)}">Uninstall</button>`
            : `<button class="btn btn-primary" data-action="install-plugin" data-name="${esc(p.internalName)}" data-url="${esc(p.url)}" data-sha256="${esc(p.sha256 || "")}">Install</button>`
        }
      </div>`;
    })
    .join("");

  return `
    <section class="section">
      <h1>Settings &amp; Extensions</h1>
      <div class="settings-group">
        <div class="setting-item"><div><strong>Theme</strong><small>CloudStream Dark (#111111 / #3D50FA)</small></div><span class="pill primary">Dark</span></div>
        <div class="setting-item"><div><strong>Playback Engine</strong><small>In-App HTML5 Player + SQLite Resume</small></div><span class="pill">Built-in</span></div>
        <div class="setting-item"><div><strong>Storage</strong><small>SQLite (ruststream.db)</small></div><span class="pill">Ready</span></div>
      </div>
      <h2 style="margin-top:24px">Add Extension Repository (GitHub / repo.json)</h2>
      <div class="search-bar" style="padding:10px 0">
        <input id="repo-url" class="search-input" placeholder="https://github.com/owner/repo" />
        <button class="btn btn-primary" data-action="add-repo">Add Repo</button>
      </div>
      ${avail ? `<div class="settings-group">${avail}</div>` : ""}
      <h2 style="margin-top:24px">Installed Providers</h2>
      <div class="settings-group">${provs || `<div class="setting-item"><small>No providers loaded.</small></div>`}</div>
    </section>`;
}

function closePlayer() {
  const vid = document.getElementById("rs-video");
  if (vid && appState.detail?.url && vid.duration > 0) {
    dispatch({
      type: "saveResume",
      mediaUrl: appState.detail.url,
      episodeData: activeEpisodeData,
      positionMs: Math.floor(vid.currentTime * 1000),
      durationMs: Math.floor(vid.duration * 1000),
    });
  }
  showingPlayer = false;
  render();
}

function renderPlayer() {
  const links = appState.links || [];
  const current = links[activeLinkIdx] || links[0];
  if (!current) return "";
  const streamUrl = safeUrl(current.url);
  if (!streamUrl) return "";
  const qualityButtons = links
    .map(
      (l, idx) =>
        `<button class="chip ${idx === activeLinkIdx ? "active" : ""}" data-action="select-link" data-idx="${idx}">${esc(l.name || `${l.quality}p`)}</button>`
    )
    .join("");
  const tracks = (appState.subtitles || [])
    .map((s) => {
      const src = safeUrl(s.url);
      return src ? `<track kind="subtitles" srclang="${esc(s.lang)}" label="${esc(s.lang)}" src="${src}" />` : "";
    })
    .join("");

  return `
    <div class="player-overlay">
      <div class="player-topbar">
        <div style="display:flex;align-items:center;gap:12px">
          <button class="back-btn" style="margin:0" data-action="close-player">← Close Player</button>
          <strong>${esc(appState.detail?.name || "Now Playing")}</strong>
        </div>
        <div style="display:flex;gap:8px">${qualityButtons}</div>
      </div>
      <video id="rs-video" class="player-video" src="${streamUrl}" controls autoplay>${tracks}</video>
    </div>`;
}

function render() {
  const view = document.getElementById("view");
  let html = "";
  if (showingDetail && appState.detail) {
    html = renderDetail();
  } else if (activeTab === "home") {
    html = renderHome();
  } else if (activeTab === "search") {
    html = renderSearch();
  } else if (activeTab === "library") {
    html = renderLibrary();
  } else if (activeTab === "downloads") {
    html = renderDownloads();
  } else {
    html = renderSettings();
  }
  if (showingPlayer) html += renderPlayer();
  if (toastMsg) html += `<div class="toast">${esc(toastMsg)}</div>`;
  view.innerHTML = html;
}

const viewEl = document.getElementById("view");

viewEl.addEventListener("click", (e) => {
  const btn = e.target.closest("[data-action]");
  if (!btn) return;
  const action = btn.dataset.action;
  switch (action) {
    case "load-detail":
      dispatch({ type: "loadDetail", provider: btn.dataset.provider, url: btn.dataset.url });
      break;
    case "load-home":
      dispatch({ type: "loadHome", provider: btn.dataset.provider, page: 1 });
      break;
    case "play-episode":
      dispatch({ type: "playEpisode", provider: btn.dataset.provider, data: btn.dataset.ep });
      break;
    case "close-detail":
      showingDetail = false;
      render();
      break;
    case "toggle-bookmark":
      dispatch({ type: "toggleBookmark", status: "Watching" });
      break;
    case "search": {
      const qEl = document.getElementById("q");
      const v = qEl ? qEl.value : "";
      searchQuery = v;
      dispatch({ type: "search", query: v, page: 1 });
      break;
    }
    case "add-repo": {
      const repoEl = document.getElementById("repo-url");
      const u = repoEl ? repoEl.value.trim() : "";
      if (u) dispatch({ type: "addRepo", url: u });
      break;
    }
    case "install-plugin":
      dispatch({
        type: "installPlugin",
        internalName: btn.dataset.name,
        url: btn.dataset.url,
        sha256: btn.dataset.sha256 || null,
      });
      break;
    case "uninstall-plugin":
      dispatch({ type: "uninstallPlugin", internalName: btn.dataset.name });
      break;
    case "select-link":
      activeLinkIdx = Number(btn.dataset.idx) || 0;
      render();
      break;
    case "close-player":
      closePlayer();
      break;
  }
});

viewEl.addEventListener("keydown", (e) => {
  if (e.key !== "Enter") return;
  if (e.target.id === "q") {
    searchQuery = e.target.value;
    dispatch({ type: "search", query: e.target.value, page: 1 });
  } else if (e.target.id === "repo-url") {
    const u = e.target.value.trim();
    if (u) dispatch({ type: "addRepo", url: u });
  }
});

document.querySelectorAll(".nav-btn").forEach((btn) => {
  btn.addEventListener("click", () => {
    showingDetail = false;
    document.querySelectorAll(".nav-btn").forEach((b) => b.classList.remove("active"));
    btn.classList.add("active");
    activeTab = btn.dataset.tab;
    render();
  });
});

(async () => {
  if (invoke) {
    appState = await invoke("get_state");
    if (!appState.home && appState.activeProvider) {
      appState = await invoke("dispatch", {
        event: { type: "loadHome", provider: appState.activeProvider, page: 1 },
      });
    }
  }
  render();
})();
