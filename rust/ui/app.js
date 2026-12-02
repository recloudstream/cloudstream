const invoke = window.__TAURI__?.core?.invoke;
let activeTab = "home";
let appState = { home: null, searchResults: [], bookmarks: [], downloads: [], providers: [] };

async function dispatch(event) {
  if (!invoke) return;
  appState = await invoke("dispatch", { event });
  render();
}

function renderCards(items) {
  if (!items || !items.length) return `<p style="color:var(--muted)">No items yet.</p>`;
  return `<div class="grid">${items
    .map(
      (x) =>
        `<button class="card" onclick='dispatch({type:"loadDetail",provider:${JSON.stringify(x.apiName)},url:${JSON.stringify(x.url)}})'>
          <div>${x.name}</div>
          <small style="color:var(--muted)">${x.apiName} · ${x.type}</small>
        </button>`
    )
    .join("")}</div>`;
}

function render() {
  const view = document.getElementById("view");
  if (activeTab === "home") {
    const rows = appState.home?.items || [];
    view.innerHTML = `<h1>Home</h1>` + (rows.map((r) => `<h3>${r.name}</h3>${renderCards(r.list)}`).join("") || renderCards([]));
  } else if (activeTab === "search") {
    view.innerHTML = `<h1>Search</h1><input id="q" placeholder="Search..." /><button onclick='dispatch({type:"search",query:document.getElementById("q").value,page:1})'>Go</button>${renderCards(appState.searchResults)}`;
  } else if (activeTab === "library") {
    view.innerHTML = `<h1>Library</h1>${renderCards(appState.bookmarks)}`;
  } else if (activeTab === "downloads") {
    view.innerHTML = `<h1>Downloads</h1><pre>${JSON.stringify(appState.downloads, null, 2)}</pre>`;
  } else if (activeTab === "extensions") {
    view.innerHTML = `<h1>Extensions</h1><pre>${JSON.stringify(appState.providers, null, 2)}</pre>`;
  } else {
    view.innerHTML = `<h1>Settings</h1><p>RustStream Desktop &amp; Android (Tauri v2)</p>`;
  }
}

document.querySelectorAll(".nav-btn").forEach((btn) => {
  btn.addEventListener("click", () => {
    document.querySelectorAll(".nav-btn").forEach((b) => b.classList.remove("active"));
    btn.classList.add("active");
    activeTab = btn.dataset.tab;
    render();
  });
});

render();
