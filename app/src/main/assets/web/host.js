(() => {
  "use strict";

  const $ = (id) => document.getElementById(id);
  const PIN_KEY = "biritbox.hostPin";

  const screens = {
    pin: $("pin-screen"),
    host: $("host-screen"),
  };

  const state = {
    pin: "",
    room: null,
    playback: "IDLE",
    phase: "PLAYBACK",
    countdownSeconds: 0,
    countdownPaused: false,
    playbackError: null,
    joinUrl: "",
    hostPin: "",
    updateState: "IDLE",
    updateVersionName: "",
    updateNotes: "",
    updateProgress: 0,
    updateError: null,
    currentVersionName: "",
    results: [],
    searching: false,
    pollTimer: null,
    toastTimer: null,
    busy: false,
    version: 0,
    queueKey: "",
    busyKey: "",
    hostTab: "home",
  };

  function show(screen) {
    Object.values(screens).forEach((element) => element.classList.add("hidden"));
    screen.classList.remove("hidden");
  }

  function showPinScreen(message) {
    clearTimeout(state.pollTimer);
    state.pollTimer = null;
    show(screens.pin);
    const error = $("pin-error");
    error.textContent = message || "";
    error.classList.toggle("hidden", !message);
    $("pin-input").focus();
  }

  function setHostTab(name) {
    const home = name === "home";
    state.hostTab = home ? "home" : "search";
    $("host-home-panel").classList.toggle("hidden", !home);
    $("host-search-panel").classList.toggle("hidden", home);
    $("host-tab-home").classList.toggle("active", home);
    $("host-tab-search").classList.toggle("active", !home);
    $("host-tab-home").setAttribute("aria-selected", String(home));
    $("host-tab-search").setAttribute("aria-selected", String(!home));
    requestAnimationFrame(() => refreshMarquees(home ? $("host-home-panel") : $("host-search-panel")));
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
    const element = $("toast");
    element.textContent = message;
    element.classList.remove("hidden");
    clearTimeout(state.toastTimer);
    state.toastTimer = setTimeout(() => element.classList.add("hidden"), 3200);
  }

  async function copyText(text) {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch {
      // Clipboard API needs HTTPS; LAN host panels are plain HTTP.
    }
    const area = document.createElement("textarea");
    area.value = text;
    area.style.position = "fixed";
    area.style.opacity = "0";
    document.body.appendChild(area);
    area.select();
    try {
      return document.execCommand("copy");
    } catch {
      return false;
    } finally {
      area.remove();
    }
  }

  function setConnection(status) {
    const pill = $("connection-pill");
    pill.textContent = status;
    pill.classList.toggle("online", status === "online");
  }

  async function api(pathname, options = {}) {
    const response = await fetch(pathname, {
      ...options,
      cache: "no-store",
      headers: {
        "Content-Type": "application/json",
        "X-Host-Pin": state.pin,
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

  function schedulePoll(delay) {
    clearTimeout(state.pollTimer);
    state.pollTimer = setTimeout(poll, delay);
  }

  async function poll() {
    if (document.visibilityState === "hidden") {
      schedulePoll(3000);
      return;
    }
    if (state.busy) {
      schedulePoll(500);
      return;
    }
    const version = state.version;
    try {
      const snapshot = await api("/api/host/state");
      if (version !== state.version) return;
      apply(snapshot);
      setConnection("online");
      schedulePoll(1600);
    } catch (error) {
      if (error.status === 401) {
        logout("The host PIN is no longer valid. Check the TV.");
        return;
      }
      setConnection("offline");
      schedulePoll(3000);
    }
  }

  async function sendCommand(payload) {
    if (state.busy) return;
    state.busy = true;
    const version = ++state.version;
    try {
      const snapshot = await api("/api/host/command", {
        method: "POST",
        body: JSON.stringify(payload),
      });
      if (version === state.version) apply(snapshot);
      setConnection("online");
      schedulePoll(800);
    } catch (error) {
      if (error.status === 401) {
        logout("The host PIN is no longer valid. Check the TV.");
        return;
      }
      toast(error.message);
    } finally {
      state.busy = false;
    }
  }

  function apply(snapshot) {
    const room = snapshot.room;
    state.room = room;
    state.playback = snapshot.playback || "IDLE";
    state.playbackError = snapshot.playbackError || null;
    state.joinUrl = snapshot.joinUrl || "";
    state.hostPin = snapshot.hostPin || "";

    $("room-code").textContent = room.code;
    $("guest-count").textContent = `${room.guestCount}/${room.maxGuests}`;
    $("host-pin").textContent = state.hostPin;
    $("join-url").textContent = state.joinUrl;
    renderUpdate(snapshot);

    const qrSrc = `/api/host/qr.png?pin=${encodeURIComponent(state.pin)}&v=${encodeURIComponent(state.joinUrl)}`;
    if ($("qr-image").getAttribute("src") !== qrSrc) {
      $("qr-image").src = qrSrc;
    }

    const phase = snapshot.phase || "PLAYBACK";
    state.phase = phase;
    state.countdownSeconds = Number(snapshot.countdownSeconds) || 0;
    state.countdownPaused = Boolean(snapshot.countdownPaused);
    const playback = phase === "PLAYBACK" ? (snapshot.playback || "IDLE").toLowerCase() : phase.toLowerCase();
    const pill = $("playback-pill");
    pill.textContent = phase === "PLAYBACK"
      ? playback
      : `${playback} · ${state.countdownSeconds}s${state.countdownPaused ? " paused" : ""}`;
    pill.className = `pill ${playback}`;

    const timerButton = $("timer-button");
    timerButton.classList.toggle("hidden", phase === "PLAYBACK");
    timerButton.textContent = state.countdownPaused ? "Resume timer" : "Pause timer";

    const now = room.nowPlaying;
    setMarqueeText($("now-title"), now ? now.title : "Nothing playing");
    $("now-meta").textContent = now
      ? `${now.channel} · added by ${now.addedBy}`
      : (room.queue.length ? "Press Play to start the next song." : "Add a song to get started.");
    const durationMs = now
      ? (Number(snapshot.playbackDurationMs) || now.durationSeconds * 1000)
      : 0;
    renderPlaybackProgress(snapshot.playbackPositionMs, durationMs);

    const playbackError = state.playbackError;
    $("playback-error").textContent = playbackError || "";
    $("playback-error").classList.toggle("hidden", !playbackError);

    $("play-button").textContent = phase === "SCORE"
      ? "Continue"
      : phase === "NEXT"
        ? "Start next"
        : (state.playback === "PLAYING" ? "Pause" : "Play");
    $("play-button").disabled = phase === "PLAYBACK" && !now && room.queue.length === 0;
    $("clear-button").disabled = !now && room.queue.length === 0;

    const locked = Boolean(room.settings && room.settings.joinsLocked);
    $("lock-button").textContent = locked ? "Unlock joins" : "Lock joins";
    $("lock-side-button").textContent = locked ? "Unlock" : "Lock";

    const qrVisible = Boolean(room.settings && room.settings.qrVisible);
    $("qr-button").textContent = qrVisible ? "Hide" : "Show";

    const queue = room.queue || [];
    $("queue-count").textContent = `${queue.length} song${queue.length === 1 ? "" : "s"}`;
    $("queue-empty").classList.toggle("hidden", queue.length > 0);
    $("shuffle-button").disabled = queue.length < 2;

    const queueKey = JSON.stringify(queue.map((item) => [item.id, item.title, item.addedBy, item.durationSeconds]));
    if (queueKey !== state.queueKey) {
      state.queueKey = queueKey;
      renderQueue(queue);
    }

    const busyKey = [now ? now.videoId : "", ...queue.map((item) => item.videoId)].join("|");
    if (busyKey !== state.busyKey) {
      state.busyKey = busyKey;
      renderResults();
    }
  }

  function renderUpdate(snapshot) {
    const updateState = snapshot.updateState || "IDLE";
    const current = snapshot.currentVersionName || "?";
    const latest = snapshot.updateVersionName || "";
    const progress = Math.max(0, Math.min(100, Number(snapshot.updateProgress) || 0));
    const notes = (snapshot.updateNotes || "").trim();
    const error = updateState === "FAILED" ? (snapshot.updateError || "Update failed.") : "";

    state.updateState = updateState;
    state.updateVersionName = latest;
    state.updateNotes = notes;
    state.updateProgress = progress;
    state.updateError = error || null;
    state.currentVersionName = current;

    $("update-pill").textContent = `v${current}`;
    const summary = {
      IDLE: "Update checks run automatically.",
      CHECKING: "Checking GitHub for the latest release…",
      UP_TO_DATE: `BiritBox v${current} is up to date.`,
      AVAILABLE: `Version ${latest} is available for download.`,
      DOWNLOADING: `Downloading BiritBox v${latest}…`,
      READY: `v${latest} downloaded. Opening the installer…`,
      NEEDS_PERMISSION: "Allow installs for BiritBox on the TV, then tap Install.",
      INSTALLING: "Installer opened. Confirm the update on the TV.",
      FAILED: "The update could not be checked or installed.",
    }[updateState] || "Update checks run automatically.";
    $("update-summary").textContent = summary;

    const progressBox = $("update-progress");
    progressBox.classList.toggle("hidden", updateState !== "DOWNLOADING");
    $("update-progress-fill").style.width = `${progress}%`;
    $("update-progress-text").textContent = `${progress}%`;

    $("update-notes").textContent = latest && notes ? notes : "";
    $("update-notes").classList.toggle("hidden", !(latest && notes));
    $("update-error").textContent = error;
    $("update-error").classList.toggle("hidden", !error);

    const checkButton = $("update-check");
    checkButton.disabled = updateState === "CHECKING" || updateState === "DOWNLOADING";
    checkButton.textContent = updateState === "CHECKING" ? "Checking…" : "Check for updates";

    const installButton = $("update-install");
    const showInstall = ["AVAILABLE", "READY", "NEEDS_PERMISSION", "FAILED"].includes(updateState)
      && Boolean(latest);
    installButton.classList.toggle("hidden", !showInstall);
    installButton.disabled = updateState === "FAILED" && !latest;
    installButton.textContent = updateState === "AVAILABLE"
      ? "Download & install"
      : updateState === "FAILED"
        ? "Try again"
        : updateState === "NEEDS_PERMISSION"
          ? "Install on TV"
          : "Open installer";
  }

  function renderQueue(queue) {
    $("queue-list").innerHTML = queue.map((item, index) => `
      <div class="queue-item">
        <div class="queue-index">${index + 1}</div>
        <div class="queue-main">
          <div class="queue-title marquee"><span class="marquee-content">${escapeHtml(item.title)}</span></div>
          <div class="queue-meta">${escapeHtml(item.addedBy)} · ${formatDuration(item.durationSeconds)}</div>
        </div>
        <div class="queue-actions">
          <button class="ghost danger" type="button" data-remove="${escapeHtml(item.id)}">Remove</button>
        </div>
      </div>`).join("");
    refreshMarquees($("queue-list"));
  }

  function renderResults() {
    if (!state.results.length) {
      $("results").innerHTML = "";
      return;
    }

    const room = state.room;
    const busy = new Set();
    if (room && room.nowPlaying) busy.add(room.nowPlaying.videoId);
    if (room) (room.queue || []).forEach((item) => busy.add(item.videoId));

    $("results").innerHTML = state.results.map((item) => {
      const isBusy = busy.has(item.videoId);
      return `
        <div class="result">
          <img src="${escapeHtml(item.thumbnailUrl)}" alt="" loading="lazy">
          <div class="result-main">
            <div class="result-title marquee"><span class="marquee-content">${escapeHtml(item.title)}</span></div>
            <div class="result-meta">${escapeHtml(item.channel)} · ${formatDuration(item.durationSeconds)}</div>
          </div>
          <button class="add" type="button" data-add="${escapeHtml(item.videoId)}" ${isBusy ? "disabled" : ""}>
            ${isBusy ? "Queued" : "Add"}
          </button>
        </div>`;
    }).join("");
    refreshMarquees($("results"));
  }

  async function search(event) {
    event.preventDefault();
    const query = $("search-input").value.trim();
    if (query.length < 2 || state.searching) return;

    state.searching = true;
    $("search-status").textContent = "Searching karaoke…";
    $("results").innerHTML = "";

    try {
      const results = await api(`/api/host/search?q=${encodeURIComponent(query)}`);
      state.results = results;
      state.busyKey = "";
      renderResults();
      $("search-status").textContent = results.length
        ? `${results.length} karaoke result${results.length === 1 ? "" : "s"}`
        : "No karaoke results. Try a simpler song title.";
    } catch (error) {
      if (error.status === 401) {
        logout("The host PIN is no longer valid. Check the TV.");
        return;
      }
      $("search-status").textContent = error.message;
    } finally {
      state.searching = false;
    }
  }

  async function openHost(pin) {
    state.pin = pin;
    try {
      const snapshot = await api("/api/host/state");
      sessionStorage.setItem(PIN_KEY, pin);
      history.replaceState({}, "", "/host");
      apply(snapshot);
      show(screens.host);
      setHostTab(state.hostTab || "home");
      setConnection("online");
      schedulePoll(1200);
    } catch (error) {
      sessionStorage.removeItem(PIN_KEY);
      state.pin = "";
      if (error.status === 401) {
        showPinScreen("That PIN did not work. Check the TV and try again.");
      } else {
        showPinScreen("Could not reach the TV. Make sure BiritBox is running.");
      }
    }
  }

  function logout(message) {
    sessionStorage.removeItem(PIN_KEY);
    state.pin = "";
    state.busy = false;
    showPinScreen(message || "Enter the host PIN shown on the TV.");
  }

  function toggleLock() {
    if (!state.room) return;
    sendCommand({ command: "set_lock", locked: !state.room.settings.joinsLocked });
  }

  function toggleQr() {
    if (!state.room) return;
    sendCommand({ command: "set_qr", visible: !state.room.settings.qrVisible });
  }

  $("pin-form").addEventListener("submit", (event) => {
    event.preventDefault();
    const pin = $("pin-input").value.trim();
    if (!/^\d{6}$/.test(pin)) {
      showPinScreen("Enter the 6-digit PIN shown on the TV.");
      return;
    }
    $("pin-error").classList.add("hidden");
    openHost(pin);
  });

  $("host-tab-home").addEventListener("click", () => setHostTab("home"));
  $("host-tab-search").addEventListener("click", () => {
    setHostTab("search");
    setTimeout(() => $("search-input").focus(), 40);
  });

  $("play-button").addEventListener("click", () => sendCommand({ command: "play_pause" }));
  $("show-queue-button").addEventListener("click", () => sendCommand({ command: "show_queue" }));
  $("shuffle-button").addEventListener("click", () => {
    if (state.room && state.room.queue.length > 1) {
      if (window.confirm("Shuffle the remaining queue? Rotation resumes on the next add/remove.")) {
        sendCommand({ command: "shuffle_queue" });
      }
    }
  });
  $("timer-button").addEventListener("click", () => {
    if (state.phase === "PLAYBACK") return;
    sendCommand({ command: "set_countdown_paused", paused: !state.countdownPaused });
  });
  $("skip-button").addEventListener("click", () => sendCommand({ command: "skip" }));
  $("stop-button").addEventListener("click", () => sendCommand({ command: "stop" }));
  $("clear-button").addEventListener("click", () => {
    if (state.room && (state.room.queue.length || state.room.nowPlaying)) {
      if (window.confirm("Clear the queue and stop playback?")) {
        sendCommand({ command: "clear_queue" });
      }
    }
  });

  $("lock-button").addEventListener("click", toggleLock);
  $("lock-side-button").addEventListener("click", toggleLock);
  $("qr-button").addEventListener("click", toggleQr);

  $("update-check").addEventListener("click", () => sendCommand({ command: "check_updates" }));
  $("update-install").addEventListener("click", () => sendCommand({ command: "install_update" }));

  $("clear-guests").addEventListener("click", () => {
    if (state.room && state.room.guestCount > 0) {
      if (window.confirm("Clear all guest sessions? Guests will need to join again.")) {
        sendCommand({ command: "clear_guests" });
      }
    }
  });

  $("copy-join").addEventListener("click", async () => {
    if (!state.joinUrl) return;
    const copied = await copyText(state.joinUrl);
    if (copied) {
      toast("Guest link copied");
    } else {
      window.prompt("Copy this link:", state.joinUrl);
    }
  });

  $("search-form").addEventListener("submit", search);

  $("queue-list").addEventListener("click", (event) => {
    const remove = event.target.closest("[data-remove]");
    if (remove) {
      sendCommand({ command: "remove", itemId: remove.dataset.remove });
    }
  });

  $("results").addEventListener("click", (event) => {
    const button = event.target.closest("[data-add]");
    if (button && !button.disabled) {
      sendCommand({ command: "add_song", videoId: button.dataset.add });
    }
  });

  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "visible" && !screens.host.classList.contains("hidden")) {
      poll();
    }
  });

  let resizeTimer = null;
  window.addEventListener("resize", () => {
    clearTimeout(resizeTimer);
    resizeTimer = setTimeout(() => {
      refreshMarquees($("host-home-panel"));
      refreshMarquees($("host-search-panel"));
    }, 150);
  });

  const params = new URLSearchParams(location.search);
  const queryPin = (params.get("pin") || "").trim();
  const storedPin = sessionStorage.getItem(PIN_KEY) || "";
  const initialPin = queryPin || storedPin;

  if (initialPin) {
    $("pin-input").value = initialPin;
    openHost(initialPin);
  } else {
    showPinScreen("");
  }
})();
