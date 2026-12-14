(() => {
  "use strict";

  const $ = (id) => document.getElementById(id);
  const screens = {
    code: $("code-screen"),
    join: $("join-screen"),
    remote: $("remote-screen"),
  };

  const state = {
    code: "",
    token: "",
    name: "",
    room: null,
    results: [],
    searching: false,
    searchController: null,
    suggestTimer: null,
    suggestController: null,
    socket: null,
    reconnectTimer: null,
    reconnectDelay: 800,
    toastTimer: null,
    remoteTab: "home",
    lastQuery: "",
    queueKey: null,
    busyKey: null,
  };

  const path = window.location.pathname.replace(/\/+$/, "");
  const pathMatch = path.match(/^\/(join|room)\/([A-Za-z0-9]+)$/i);

  if (pathMatch) {
    state.code = pathMatch[2].toUpperCase();
    state.token = localStorage.getItem(tokenKey(state.code)) || "";
    state.name = localStorage.getItem(nameKey(state.code)) || "";
  }

  function tokenKey(code) {
    return `biritbox.token.${code}`;
  }

  function nameKey(code) {
    return `biritbox.name.${code}`;
  }

  function show(screen) {
    Object.values(screens).forEach((el) => el.classList.add("hidden"));
    screen.classList.remove("hidden");
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  function setRemoteTab(name) {
    const home = name === "home";
    state.remoteTab = home ? "home" : "search";
    if (home) hideSuggestions();
    $("home-panel").classList.toggle("hidden", !home);
    $("search-panel").classList.toggle("hidden", home);
    $("tab-home").classList.toggle("active", home);
    $("tab-search").classList.toggle("active", !home);
    $("tab-home").setAttribute("aria-selected", String(home));
    $("tab-search").setAttribute("aria-selected", String(!home));
    $("now-bar").classList.toggle("hidden", home);
    if (!home) renderRecent();
    if (state.room) renderNowBar(state.room);
    requestAnimationFrame(() => {
      refreshMarquees(home ? $("home-panel") : $("search-panel"));
      if (!home) refreshMarquees($("now-bar"));
    });
  }

  function showRemote() {
    show(screens.remote);
    setRemoteTab(state.remoteTab || "home");
  }

  function escapeHtml(value) {
    return String(value ?? "")
      .replaceAll("&", "&amp;")
      .replaceAll("<", "&lt;")
      .replaceAll(">", "&gt;")
      .replaceAll('"', "&quot;")
      .replaceAll("'", "&#039;");
  }

  function refreshMarquee(element) {
    const content = element.querySelector(".marquee-content");
    if (!content) return;
    element.classList.remove("scrolling");
    content.style.removeProperty("--marquee-distance");
    content.style.removeProperty("--marquee-duration");
    requestAnimationFrame(() => {
      if (!element.isConnected || element.clientWidth <= 0) return;
      const overflow = content.scrollWidth - element.clientWidth;
      if (overflow > 8) {
        const distance = Math.max(overflow + 10, 40);
        content.style.setProperty("--marquee-distance", `-${distance}px`);
        content.style.setProperty(
          "--marquee-duration",
          `${Math.max(3.2, distance / 34)}s`,
        );
        element.classList.add("scrolling");
      }
    });
  }

  function refreshMarquees(root = document) {
    root.querySelectorAll(".marquee").forEach(refreshMarquee);
  }

  function setMarqueeText(element, text) {
    const content = element.querySelector(".marquee-content");
    if (!content) {
      element.textContent = text;
      return;
    }
    if (content.textContent !== text) {
      content.textContent = text;
      refreshMarquee(element);
    }
  }

  function formatDuration(seconds) {
    const total = Number(seconds) || 0;
    return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, "0")}`;
  }

  function formatMillis(ms) {
    const total = Math.max(0, Math.floor((Number(ms) || 0) / 1000));
    return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, "0")}`;
  }

  function renderPlaybackProgress(positionMs, durationMs) {
    const container = $("now-progress");
    const duration = Math.max(0, Number(durationMs) || 0);
    if (duration <= 0) {
      container.classList.add("hidden");
      return;
    }
    container.classList.remove("hidden");
    const position = Math.min(Math.max(0, Number(positionMs) || 0), duration);
    $("now-progress-fill").style.width = `${(position / duration) * 100}%`;
    $("now-elapsed").textContent = formatMillis(position);
    $("now-duration").textContent = formatMillis(duration);
  }

  function toast(message) {
    const el = $("toast");
    el.textContent = message;
    el.classList.remove("hidden");
    clearTimeout(state.toastTimer);
    state.toastTimer = setTimeout(() => el.classList.add("hidden"), 3200);
  }

  function authHeaders() {
    return state.token ? { Authorization: `Bearer ${state.token}` } : {};
  }

  async function api(pathname, options = {}) {
    const response = await fetch(pathname, {
      ...options,
      headers: {
        "Content-Type": "application/json",
        ...authHeaders(),
        ...(options.headers || {}),
      },
    });
    const text = await response.text();
    let body = null;
    if (text) {
      try { body = JSON.parse(text); } catch { body = null; }
    }
    if (!response.ok) {
      const message = body && body.error ? body.error : `Request failed (${response.status})`;
      const error = new Error(message);
      error.status = response.status;
      throw error;
    }
    return body;
  }

  function start() {
    prepareShare();
    if (!pathMatch) {
      show(screens.code);
      $("code-input").focus();
      return;
    }

    $("join-code").textContent = state.code;
    $("remote-code").textContent = state.code;

    if (state.token) {
      showRemote();
      loadRoomAndConnect();
    } else {
      show(screens.join);
      checkRoom();
      $("name-input").value = state.name;
      $("name-input").focus();
    }
  }

  function prepareShare() {
    if (!state.code) return;
    const url = `${window.location.origin}/join/${encodeURIComponent(state.code)}`;
    $("share-url").textContent = url;
    $("share-qr").src = `/api/rooms/${encodeURIComponent(state.code)}/qr.png`;
  }

  async function checkRoom() {
    try {
      const room = await api(`/api/rooms/${encodeURIComponent(state.code)}`);
      if (room.settings && room.settings.joinsLocked) {
        const error = $("join-error");
        error.textContent = "This room is locked. Ask the host to unlock it.";
        error.classList.remove("hidden");
      }
      if (room.guestCount >= room.maxGuests) {
        const error = $("join-error");
        error.textContent = `This room is full (${room.maxGuests} guests).`;
        error.classList.remove("hidden");
      }
    } catch (error) {
      if (error.status === 404) {
        showCodeEntry("That room code wasn't found. Check the code on the TV.");
      }
    }
  }

  async function loadRoomAndConnect() {
    try {
      const room = await api(`/api/rooms/${encodeURIComponent(state.code)}`);
      applyRoom(room);
      connectSocket();
      showRemote();
    } catch (error) {
      if (error.status === 404) {
        showCodeEntry("That room is no longer available. Enter the room code again.");
      } else if (error.status === 401) {
        leaveLocal();
        show(screens.join);
        $("join-error").textContent = "Your session expired. Join again.";
        $("join-error").classList.remove("hidden");
      } else {
        showRemote();
        toast(error.message);
      }
    }
  }

  function leaveLocal() {
    state.token = "";
    state.name = "";
    localStorage.removeItem(tokenKey(state.code));
    localStorage.removeItem(nameKey(state.code));
    disconnectSocket();
  }

  function showCodeEntry(message = "") {
    leaveLocal();
    state.code = "";
    history.replaceState({}, "", "/");
    show(screens.code);
    $("code-input").value = "";
    const error = $("code-error");
    if (message) {
      error.textContent = message;
      error.classList.remove("hidden");
    } else {
      error.textContent = "";
      error.classList.add("hidden");
    }
    $("code-input").focus();
  }

  async function join(event) {
    event.preventDefault();
    const name = $("name-input").value.trim();
    if (!name) return;
    const button = $("join-button");
    button.disabled = true;
    $("join-error").classList.add("hidden");
    try {
      const response = await api(`/api/rooms/${encodeURIComponent(state.code)}/join`, {
        method: "POST",
        body: JSON.stringify({ name }),
      });
      state.token = response.token;
      state.name = name;
      localStorage.setItem(tokenKey(state.code), state.token);
      localStorage.setItem(nameKey(state.code), state.name);
      history.replaceState({}, "", `/room/${encodeURIComponent(state.code)}`);
      applyRoom(response.room);
      connectSocket();
      state.remoteTab = "home";
      showRemote();
      toast(`Welcome, ${name}!`);
    } catch (error) {
      if (error.status === 404) {
        showCodeEntry("That room code wasn't found. Check the code on the TV.");
      } else {
        $("join-error").textContent = error.message;
        $("join-error").classList.remove("hidden");
      }
    } finally {
      button.disabled = false;
    }
  }

  function connectSocket() {
    disconnectSocket();
    const protocol = window.location.protocol === "https:" ? "wss:" : "ws:";
    const url = `${protocol}//${window.location.host}/ws/${encodeURIComponent(state.code)}?token=${encodeURIComponent(state.token)}`;
    const socket = new WebSocket(url);
    state.socket = socket;
    setConnection("connecting");

    socket.addEventListener("open", () => {
      state.reconnectDelay = 800;
      setConnection("online");
    });

    socket.addEventListener("message", (event) => {
      try {
        const payload = JSON.parse(event.data);
        if (payload.type === "snapshot" && payload.room) applyRoom(payload.room);
      } catch {
        // Ignore malformed frames.
      }
    });

    socket.addEventListener("close", () => {
      if (state.socket !== socket) return;
      state.socket = null;
      setConnection("offline");
      scheduleReconnect();
    });

    socket.addEventListener("error", () => {
      socket.close();
    });
  }

  function disconnectSocket() {
    clearTimeout(state.reconnectTimer);
    state.reconnectTimer = null;
    if (state.socket) {
      const socket = state.socket;
      state.socket = null;
      socket.close();
    }
  }

  function scheduleReconnect() {
    clearTimeout(state.reconnectTimer);
    state.reconnectTimer = setTimeout(async () => {
      if (!state.token) return;
      try {
        const room = await api(`/api/rooms/${encodeURIComponent(state.code)}`);
        applyRoom(room);
        connectSocket();
      } catch (error) {
        if (error.status === 404) {
          showCodeEntry("The room ended. Enter the room code again.");
        } else if (error.status === 401) {
          leaveLocal();
          show(screens.join);
          $("join-error").textContent = "Your session expired. Join again.";
          $("join-error").classList.remove("hidden");
        } else {
          state.reconnectDelay = Math.min(state.reconnectDelay * 1.6, 8000);
          scheduleReconnect();
        }
      }
    }, state.reconnectDelay);
  }

  function setConnection(status) {
    const pill = $("connection-pill");
    pill.textContent = status;
    pill.classList.toggle("online", status === "online");
  }

  function renderTurn(room) {
    const element = $("guest-turn");
    if (!room || !state.name) {
      element.classList.add("hidden");
      return;
    }
    let text;
    if (room.guestIsSinging) {
      text = "You're singing now";
    } else if (typeof room.guestSongsAhead === "number") {
      const ahead = room.guestSongsAhead;
      text = ahead === 0
        ? "You're up next"
        : `You're up after ${ahead} song${ahead === 1 ? "" : "s"}`;
    } else if (room.nowPlaying) {
      text = "You're not in line yet. Add a song";
    } else {
      text = "Add a song to get started";
    }
    element.textContent = text;
    element.classList.remove("hidden");
  }

  function renderQuota(room) {
    if (!state.name) {
      $("guest-quota").textContent = "";
      return;
    }
    const mine = (room.queue || []).filter((item) => item.addedBy === state.name).length;
    $("guest-quota").textContent = `You've queued ${mine} of 4 songs`;
  }

  function renderNowBar(room) {
    const now = room ? room.nowPlaying : null;
    setMarqueeText($("bar-title"), now ? now.title : "Nothing playing");
    const count = room && room.queue ? room.queue.length : 0;
    $("bar-queue").textContent = `Queue ${count}`;
  }

  function resultBadge(title) {
    const value = String(title || "").toLowerCase();
    if (value.includes("female key") || value.includes("female version")) return "Female key";
    if (value.includes("male key") || value.includes("male version")) return "Male key";
    if (value.includes("duet")) return "Duet";
    if (value.includes("instrumental") || value.includes("minus one") || value.includes("backing track")) {
      return "Instrumental";
    }
    if (value.includes("acoustic")) return "Acoustic";
    return "";
  }

  function recentKey() {
    return `biritbox.recent.${state.code}`;
  }

  function loadRecent() {
    try {
      const list = JSON.parse(localStorage.getItem(recentKey()) || "[]");
      return Array.isArray(list) ? list.filter((item) => typeof item === "string" && item).slice(0, 5) : [];
    } catch {
      return [];
    }
  }

  function renderRecent() {
    const box = $("recent-searches");
    if ($("search-input").value.trim()) {
      box.classList.add("hidden");
      return;
    }
    const list = loadRecent();
    const target = $("recent-list");
    target.innerHTML = "";
    if (!list.length) {
      box.classList.add("hidden");
      return;
    }
    box.classList.remove("hidden");
    list.forEach((query) => {
      const button = document.createElement("button");
      button.type = "button";
      button.dataset.recent = query;
      button.textContent = query;
      target.appendChild(button);
    });
  }

  function rememberSearch(query) {
    const value = query.trim();
    if (value.length < 2) return;
    const list = [value, ...loadRecent().filter((item) => item.toLowerCase() !== value.toLowerCase())].slice(0, 5);
    try {
      localStorage.setItem(recentKey(), JSON.stringify(list));
    } catch {
      // Recent searches are a nicety; private mode can reject storage.
    }
    renderRecent();
  }

  function setActiveGenre(query) {
    document.querySelectorAll("#genre-pills [data-genre]").forEach((pill) => {
      const active = query !== null && (pill.dataset.genre || "") === query;
      pill.classList.toggle("on", active);
      pill.setAttribute("aria-pressed", String(active));
    });
  }

  function copyText(text) {
    if (navigator.clipboard && window.isSecureContext) {
      return navigator.clipboard.writeText(text);
    }
    const area = document.createElement("textarea");
    area.value = text;
    area.style.position = "fixed";
    area.style.opacity = "0";
    document.body.appendChild(area);
    area.select();
    try {
      document.execCommand("copy");
    } catch {
      // Ignore; the caller falls back to showing the code.
    }
    area.remove();
    return Promise.resolve();
  }

  function applyRoom(room) {
    state.room = room;
    if (typeof room.guestCount === "number") {
      $("guest-count").textContent = `${room.guestCount}/${room.maxGuests}`;
    }
    $("app-version").textContent = room.appVersion ? `v${room.appVersion}` : "";

    const playback = String(room.playback || "IDLE").toLowerCase();
    const playbackPill = $("guest-playback-pill");
    playbackPill.textContent = playback;
    playbackPill.className = `pill ${playback}`;

    const now = room.nowPlaying;
    setMarqueeText($("now-title"), now ? now.title : "Waiting for the first song");
    $("now-meta").textContent = now ? `${now.channel} · added by ${now.addedBy}` : "";
    const durationMs = now
      ? (Number(room.playbackDurationMs) || now.durationSeconds * 1000)
      : 0;
    renderPlaybackProgress(room.playbackPositionMs, durationMs);
    $("now-empty").classList.toggle("hidden", Boolean(now));
    $("skip-button").classList.toggle("hidden", !(room.canSkip && now));

    const queue = room.queue || [];
    const queueKey = JSON.stringify(
      queue.map((item) => [item.id, item.title, item.addedBy, item.durationSeconds]),
    );
    if (queueKey !== state.queueKey) {
      state.queueKey = queueKey;
      renderQueue(room);
    }

    const busyKey = [now ? now.videoId : "", ...queue.map((item) => item.videoId)].join("|");
    if (state.results.length && busyKey !== state.busyKey) {
      state.busyKey = busyKey;
      renderResults();
    }

    renderTurn(room);
    renderQuota(room);
    renderNowBar(room);
  }

  function renderQueue(room) {
    const queue = room.queue || [];
    const list = $("queue-list");
    $("queue-count").textContent = `${queue.length} song${queue.length === 1 ? "" : "s"}`;
    $("queue-empty").classList.toggle("hidden", queue.length > 0);
    renderQuota(room);

    if (!queue.length) {
      list.innerHTML = "";
      return;
    }

    list.innerHTML = queue.map((item, index) => {
      const mine = item.addedBy === state.name;
      return `
        <div class="queue-item">
          <div class="queue-index">${index + 1}</div>
          <div class="queue-main">
            <div class="queue-title marquee"><span class="marquee-content">${escapeHtml(item.title)}</span></div>
            <div class="queue-meta">${escapeHtml(item.addedBy)} · ${formatDuration(item.durationSeconds)}</div>
          </div>
          ${mine ? `<button class="ghost" data-remove="${escapeHtml(item.id)}">Remove</button>` : ""}
        </div>`;
    }).join("");
    refreshMarquees(list);
  }

  function hideSuggestions() {
    clearTimeout(state.suggestTimer);
    state.suggestTimer = null;
    if (state.suggestController) {
      state.suggestController.abort();
      state.suggestController = null;
    }
    const suggestions = $("suggestions");
    suggestions.classList.add("hidden");
    suggestions.innerHTML = "";
  }

  function renderSuggestions(items) {
    const box = $("suggestions");
    if (!items.length) {
      hideSuggestions();
      return;
    }
    box.innerHTML = items.map((item) => `
      <button class="suggestion" type="button" role="option" data-suggestion="${escapeHtml(item)}">
        ${escapeHtml(item)}
      </button>`).join("");
    box.classList.remove("hidden");
  }

  async function loadSuggestions(query) {
    const controller = new AbortController();
    state.suggestController = controller;
    try {
      const items = await api(
        `/api/rooms/${encodeURIComponent(state.code)}/suggest?q=${encodeURIComponent(query)}`,
        { signal: controller.signal },
      );
      if (controller.signal.aborted) return;
      renderSuggestions(Array.isArray(items) ? items : []);
    } catch (error) {
      if (error.name !== "AbortError") hideSuggestions();
    }
  }

  function scheduleSuggestions() {
    const query = $("search-input").value.trim();
    clearTimeout(state.suggestTimer);
    if (state.suggestController) {
      state.suggestController.abort();
      state.suggestController = null;
    }
    if (query.length < 2) {
      hideSuggestions();
      return;
    }
    state.suggestTimer = setTimeout(() => loadSuggestions(query), 250);
  }

  async function search(event) {
    event.preventDefault();
    hideSuggestions();
    setActiveGenre(null);
    renderRecent();
    await runSearch($("search-input").value.trim());
  }

  async function runSearch(query, remember = true) {
    if (query.length < 2 || state.searching) return;

    state.searching = true;
    state.lastQuery = query;
    if (remember) rememberSearch(query);
    $("search-status").textContent = "Searching karaoke…";
    $("results-count").textContent = "";
    $("results").innerHTML = "";

    if (state.searchController) state.searchController.abort();
    state.searchController = new AbortController();

    try {
      const results = await api(
        `/api/rooms/${encodeURIComponent(state.code)}/search?q=${encodeURIComponent(query)}`,
        { signal: state.searchController.signal },
      );
      state.results = results;
      renderResults();
      $("search-status").textContent = results.length
        ? ""
        : "No karaoke results. Try a simpler song title.";
    } catch (error) {
      if (error.name !== "AbortError") {
        $("search-status").textContent = error.message;
      }
    } finally {
      state.searching = false;
    }
  }

  function renderResults() {
    const results = state.results;
    const room = state.room;
    const busyIds = new Set();
    const positions = new Map();
    if (room) {
      if (room.nowPlaying) busyIds.add(room.nowPlaying.videoId);
      (room.queue || []).forEach((item, index) => {
        busyIds.add(item.videoId);
        if (!positions.has(item.videoId)) positions.set(item.videoId, index + 1);
      });
    }

    const count = $("results-count");
    if (state.lastQuery) {
      count.textContent = `${results.length} karaoke result${results.length === 1 ? "" : "s"}`;
      count.classList.toggle("hidden", results.length === 0);
    } else {
      count.textContent = "";
      count.classList.add("hidden");
    }

    $("results").innerHTML = results.map((item) => {
      const busy = busyIds.has(item.videoId);
      const badge = resultBadge(item.title);
      const position = positions.get(item.videoId);
      return `
        <div class="result">
          <img src="${escapeHtml(item.thumbnailUrl)}" alt="" loading="lazy">
          <div class="result-main">
            <div class="result-title marquee"><span class="marquee-content">${escapeHtml(item.title)}</span></div>
            <div class="result-meta">${escapeHtml(item.channel)} · ${formatDuration(item.durationSeconds)}${badge ? ` <span class="badge">${escapeHtml(badge)}</span>` : ""}${position ? ` <span class="queued">Queued #${position}</span>` : ""}</div>
          </div>
          <button class="add" data-add="${escapeHtml(item.videoId)}" ${busy ? "disabled" : ""}>
            ${busy ? "Queued" : "Add"}
          </button>
        </div>`;
    }).join("");
    refreshMarquees($("results"));
  }

  async function addSong(videoId) {
    try {
      const room = await api(`/api/rooms/${encodeURIComponent(state.code)}/queue`, {
        method: "POST",
        body: JSON.stringify({ videoId }),
      });
      applyRoom(room);
      renderResults();
      toast("Added to the queue");
    } catch (error) {
      toast(error.message);
    }
  }

  async function leaveRoom() {
    try {
      if (state.token) {
        await api(`/api/rooms/${encodeURIComponent(state.code)}/guest`, { method: "DELETE" });
      }
    } catch {
      // Leaving should be local-first; the server may already be gone.
    }
    leaveLocal();
    history.replaceState({}, "", `/join/${encodeURIComponent(state.code)}`);
    show(screens.join);
    $("join-error").classList.add("hidden");
    $("name-input").value = "";
    $("name-input").focus();
  }

  async function removeSong(itemId) {
    try {
      const room = await api(
        `/api/rooms/${encodeURIComponent(state.code)}/queue/${encodeURIComponent(itemId)}`,
        { method: "DELETE" },
      );
      applyRoom(room);
      renderResults();
      toast("Song removed");
    } catch (error) {
      toast(error.message);
    }
  }

  async function skipSong() {
    try {
      const room = await api(`/api/rooms/${encodeURIComponent(state.code)}/skip`, {
        method: "POST",
      });
      applyRoom(room);
      toast("Skipped");
    } catch (error) {
      toast(error.message);
    }
  }

  function openShare() {
    prepareShare();
    $("share-modal").classList.remove("hidden");
    $("share-close").focus();
  }

  function closeShare() {
    $("share-modal").classList.add("hidden");
    $("share-button").focus();
  }

  async function copyShare() {
    const url = $("share-url").textContent;
    let copied = false;
    try {
      await navigator.clipboard.writeText(url);
      copied = true;
    } catch {
      const area = document.createElement("textarea");
      area.value = url;
      area.style.position = "fixed";
      area.style.opacity = "0";
      document.body.appendChild(area);
      area.select();
      try {
        copied = document.execCommand("copy");
      } finally {
        area.remove();
      }
    }
    if (copied) {
      toast("Join link copied");
    } else {
      window.prompt("Copy this link:", url);
    }
  }

  $("code-form").addEventListener("submit", (event) => {
    event.preventDefault();
    const code = $("code-input").value.trim().toUpperCase().replace(/[^A-Z0-9]/g, "");
    if (!code) return;
    window.location.href = `/join/${encodeURIComponent(code)}`;
  });

  $("join-form").addEventListener("submit", join);
  $("tab-home").addEventListener("click", () => setRemoteTab("home"));
  $("tab-search").addEventListener("click", () => {
    setRemoteTab("search");
    setTimeout(() => $("search-input").focus(), 40);
  });
  $("search-form").addEventListener("submit", search);
  $("search-input").addEventListener("input", () => {
    setActiveGenre(null);
    renderRecent();
    scheduleSuggestions();
  });
  $("suggestions").addEventListener("click", (event) => {
    const choice = event.target.closest("[data-suggestion]");
    if (!choice) return;
    $("search-input").value = choice.dataset.suggestion;
    setActiveGenre(null);
    renderRecent();
    hideSuggestions();
    runSearch(choice.dataset.suggestion);
  });
  $("genre-pills").addEventListener("click", (event) => {
    const pill = event.target.closest("[data-genre]");
    if (!pill) return;
    const query = pill.dataset.genre || "";
    setActiveGenre(query);
    hideSuggestions();
    if (!query) {
      $("search-input").value = "";
      renderRecent();
      state.results = [];
      state.lastQuery = "";
      $("search-status").textContent = "";
      renderResults();
      $("search-input").focus();
      return;
    }
    $("search-input").value = query;
    renderRecent();
    runSearch(query, false);
  });
  $("leave-button").addEventListener("click", leaveRoom);
  $("share-button").addEventListener("click", openShare);
  $("room-code-button").addEventListener("click", () => {
    copyText(state.code)
      .then(() => toast("Room code copied"))
      .catch(() => toast(`Room code: ${state.code}`));
  });
  $("add-more-button").addEventListener("click", () => {
    setRemoteTab("search");
    setTimeout(() => $("search-input").focus(), 40);
  });
  $("bar-queue").addEventListener("click", () => {
    setRemoteTab("home");
    window.scrollTo({ top: 0, behavior: "smooth" });
  });
  $("recent-list").addEventListener("click", (event) => {
    const button = event.target.closest("[data-recent]");
    if (!button) return;
    const query = button.dataset.recent;
    $("search-input").value = query;
    setActiveGenre(null);
    renderRecent();
    hideSuggestions();
    runSearch(query);
  });
  $("share-close").addEventListener("click", closeShare);
  $("share-copy").addEventListener("click", copyShare);
  $("share-modal").addEventListener("click", (event) => {
    if (event.target === $("share-modal")) closeShare();
  });
  $("skip-button").addEventListener("click", skipSong);
  document.addEventListener("keydown", (event) => {
    if (event.key === "Escape" && !$("share-modal").classList.contains("hidden")) {
      closeShare();
    }
  });

  let resizeTimer = null;
  window.addEventListener("resize", () => {
    clearTimeout(resizeTimer);
    resizeTimer = setTimeout(() => {
      refreshMarquees($("home-panel"));
      refreshMarquees($("search-panel"));
    }, 150);
  });

  $("queue-list").addEventListener("click", (event) => {
    const button = event.target.closest("[data-remove]");
    if (button) removeSong(button.dataset.remove);
  });

  $("results").addEventListener("click", (event) => {
    const button = event.target.closest("[data-add]");
    if (button && !button.disabled) addSong(button.dataset.add);
  });

  renderRecent();
  start();
})();
