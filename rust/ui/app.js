const invoke = window.__TAURI__?.core?.invoke;
let activeTab = "home";
let showingDetail = false;
let searchQuery = "";
let toastMsg = null;
let appState = {
  providers: [],
  activeProvider: null,
  home: null,
  searchResults: [],
  detail: null,
  links: [],
  playback: { isPlaying: false },
  bookmarks: [],
  downloads: [],
};

function notify(msg) {
  toastMsg = msg;
  render();
  setTimeout(() => {
    toastMsg = null;
    render();
  }, 2800);
}

async function dispatch(event) {
  if (!invoke) return;
  try {
    appState = await invoke("dispatch", { event });
    if (event.type === "loadDetail") showingDetail = true;
    if (event.type === "playEpisode") notify("Launching playback...");
    if (event.type === "toggleBookmark") notify("Updated library bookmark");
    render();
  } catch (err) {
    notify(String(err));
  }
}

function posterCard(item) {
  const badge = item.quality || item.type || "HD";
  const img = item.posterUrl ? `<img src="${item.posterUrl}" alt="" loading="lazy" />` : "";
  return `
    <button class="poster-card" onclick='dispatch({type:"loadDetail",provider:${JSON.stringify(item.apiName)},url:${JSON.stringify(item.url)}})'>
      <div class="poster-art">${img}<span class="poster-badge">${badge}</span></div>
      <div class="poster-title">${item.name}</div>
      <div class="poster-sub">${item.apiName}${item.year ? ` · ${item.year}` : ""}</div>
    </button>`;
}

function renderHome() {
  const rows = appState.home?.items || [];
  const featured = rows[0]?.list?.[0];
  const hero = featured
    ? `
      <section class="hero">
        <div class="hero-meta">
          <span class="pill primary">${featured.apiName}</span>
          <span class="pill ongoing">${featured.type}</span>
          ${featured.year ? `<span class="pill">${featured.year}</span>` : ""}
        </div>
        <h1>${featured.name}</h1>
        <p>Powered by RustStream Core · Extensions, SQLite Library, DoH Networking &amp; Local Playback.</p>
        <div class="hero-actions">
          <button class="btn btn-primary" onclick='dispatch({type:"loadDetail",provider:${JSON.stringify(featured.apiName)},url:${JSON.stringify(featured.url)}})'>▶ Watch Now</button>
          <button class="btn btn-secondary" onclick='dispatch({type:"loadDetail",provider:${JSON.stringify(featured.apiName)},url:${JSON.stringify(featured.url)}})'>ⓘ Details</button>
        </div>
      </section>`
    : `<section class="hero"><h1>RustStream</h1><p>Install a WASM extension or select a provider to load your home feed.</p></section>`;

  const providerChips = appState.providers.length
    ? `<div class="chips">${appState.providers
        .map(
          (p) =>
            `<button class="chip ${p.name === appState.activeProvider ? "active" : ""}" onclick='dispatch({type:"loadHome",provider:${JSON.stringify(p.name)},page:1})'>${p.name}</button>`
        )
        .join("")}</div>`
    : "";

  const carousels = rows
    .map(
      (r) => `
      <section class="section">
        <div class="section-header"><h2 class="section-title">${r.name}</h2></div>
        <div class="carousel">${r.list.map(posterCard).join("")}</div>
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
          <strong>${ep.name || `Episode ${ep.episode ?? i + 1}`}</strong>
          <div style="color:var(--muted);font-size:12px">${ep.season ? `Season ${ep.season}` : d.type}</div>
        </div>
        <button class="btn btn-primary" onclick='dispatch({type:"playEpisode",provider:${JSON.stringify(d.apiName)},data:${JSON.stringify(ep.data)}})'>▶ Play</button>
      </div>`
    )
    .join("");

  return `
    <div class="detail-page">
      <button class="back-btn" onclick="showingDetail=false;render()">← Back</button>
      <div class="detail-header">
        <div class="detail-poster">${d.posterUrl ? `<img src="${d.posterUrl}" style="width:100%;height:100%;object-fit:cover;border-radius:12px"/>` : d.type}</div>
        <div class="detail-info">
          <div class="hero-meta">
            <span class="pill primary">${d.apiName}</span>
            <span class="pill">${d.type}</span>
            ${d.year ? `<span class="pill">${d.year}</span>` : ""}
          </div>
          <h1>${d.name}</h1>
          <p>${d.plot || "No synopsis available."}</p>
          <div class="hero-actions">
            ${d.episodes?.[0] ? `<button class="btn btn-primary" onclick='dispatch({type:"playEpisode",provider:${JSON.stringify(d.apiName)},data:${JSON.stringify(d.episodes[0].data)}})'>▶ Play</button>` : ""}
            <button class="btn btn-secondary" onclick='dispatch({type:"toggleBookmark",status:"Watching"})'>${isBookmarked ? "✓ In Library" : "+ Add to Library"}</button>
          </div>
        </div>
      </div>
      <h2>Episodes (${d.episodes?.length || 0})</h2>
      <div class="episode-list">${episodes || `<p style="color:var(--muted)">No episodes listed.</p>`}</div>
    </div>`;
}

function renderSearch() {
  return `
    <div class="search-bar">
      <input id="q" class="search-input" value="${searchQuery}" placeholder="Search movies, series, anime..." onkeydown="if(event.key==='Enter'){searchQuery=this.value;dispatch({type:'search',query:this.value,page:1})}" />
      <button class="btn btn-primary" onclick="const v=document.getElementById('q').value;searchQuery=v;dispatch({type:'search',query:v,page:1})">Search</button>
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
    .map((j) => `<div class="setting-item"><div><strong>${j.url}</strong><small>${j.downloadedBytes} bytes · ${j.state}</small></div></div>`)
    .join("");
  return `<section class="section"><h1>Downloads</h1><div class="settings-group">${rows || `<div class="setting-item"><small>No active or completed downloads.</small></div>`}</div></section>`;
}

function renderSettings() {
  const provs = (appState.providers || [])
    .map((p) => `<div class="setting-item"><div><strong>${p.name}</strong><small>${p.mainUrl} · ${p.lang}</small></div><span class="pill">Active</span></div>`)
    .join("");
  return `
    <section class="section">
      <h1>Settings &amp; Extensions</h1>
      <div class="settings-group">
        <div class="setting-item"><div><strong>Theme</strong><small>CloudStream Dark (#111111 / #3D50FA)</small></div><span class="pill primary">Dark</span></div>
        <div class="setting-item"><div><strong>Playback Engine</strong><small>External mpv (headers + subtitles)</small></div><span class="pill">mpv</span></div>
        <div class="setting-item"><div><strong>Storage</strong><small>SQLite (ruststream.db)</small></div><span class="pill">Ready</span></div>
      </div>
      <h2 style="margin-top:24px">Installed Providers</h2>
      <div class="settings-group">${provs || `<div class="setting-item"><small>No providers loaded.</small></div>`}</div>
    </section>`;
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
  if (toastMsg) html += `<div class="toast">${toastMsg}</div>`;
  view.innerHTML = html;
}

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
