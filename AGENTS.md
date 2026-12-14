# AGENTS.md

## Project

BiritBox is a single **Android TV APK** that hosts a karaoke room. The TV app
contains the Compose host UI, a Ktor server, room persistence, InnerTubeX search
and extraction, and Media3 playback. Guests use a browser remote served by the
TV. There is no FastAPI/backend service and no YouTube Data API key.

## Build and verify

Run from the repo root on Windows. Android Studio's JDK is required because
`java` is not on PATH:

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
```

APK: `app\build\outputs\apk\debug\app-debug.apk`.

Live network tests are opt-in and hit YouTube's private API:

```powershell
$env:BIRITBOX_LIVE_TEST='1'
.\gradlew.bat :app:testDebugUnitTest --tests com.biritbox.tv.LiveYouTubeSmokeTest
```

Install on a TV:

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb connect <TV-IP>:5555
& $adb install -r .\app\build\outputs\apk\debug\app-debug.apk
& $adb shell am start -n com.biritbox.tv/.MainActivity
```

## Toolchain constraints

- AGP **9.5.3** uses built-in Kotlin. The Kotlin compiler is pinned to **2.5.0**
  via the root `buildscript`; do not add the old
  `org.jetbrains.kotlin.android` plugin.
- Compose BOM is pinned to **2026.09.00**. Compose 1.13+ requires compileSdk
  37.1, but this machine only has platform `android-37.0`. Install 37.1 before
  upgrading the BOM.
- `compileSdk = 37`, `minSdk = 28`, `targetSdk = 36`.
- JVM target is 17. Core library desugaring is enabled for NewPipeExtractor;
  keep `desugar_jdk_libs_nio` and the Rhino ProGuard rules.
- `local.properties` contains the machine-specific SDK path and is gitignored.
- `npm` is not needed. The guest UI is plain HTML/CSS/JS under
  `app/src/main/assets/web`.

## Runtime architecture

- `BiritBoxApp` creates `KaraokeRuntime` and starts `BiritBoxServer` before the
  Activity.
- `RoomService` is the single source of truth. The Compose host UI and the
  PIN-gated browser host panel both call it; guests use Ktor REST and one
  WebSocket snapshot stream.
- Guest snapshots include `RoomSnapshot.playback`, `playbackPositionMs`, and
  `playbackDurationMs`. The WebSocket combines room state with
  `playbackStatusFlow` and `playbackProgressFlow` so pause/resume and the song
  clock reach phones immediately. The host and guest web panels pulse their
  `playing` pill and show an elapsed/total progress bar. Progress snapshots
  arrive every 500ms, so only re-render the queue/results when their contents
  actually change; otherwise the marquees restart constantly.
- Guest snapshots also carry `guestIsSinging` and `guestSongsAhead`, which drive
  the guest Home turn banner ("You're singing now" / "You're up after N songs").
  The guest web also shows the 4-song quota, recent searches (only while the
  search input is empty), a result count and key/type badges, a sticky search
  header, genre pills (All/OPM/Love/Pop/Rock/Dance/80s/90s/Duets/Christmas), and a
  bottom now-playing bar on Search and Favorites with a scrolling title. The
  guest navigation is a fixed bottom bar with Home, Search, and Favorites icons
  and labels. Tapping the room code copies it. A missing room (404) routes the
  guest back to the room-code screen; an expired guest token (401) only returns
  to the name/join screen.
- Branding sources live in `branding/`. `drawable-nodpi/tv_banner.png` is the TV
  banner, `ic_launcher.png` is the launcher icon, and `brand_logo.png` is the
  transparent in-app logo. Web pages use `assets/web/icon.png` for the favicon
  and header brand mark.
- Browser host panel: `GET /host` (assets `web/host.html`, `host.css`, `host.js`),
  host API under `/api/host/*`, QR PNG at `/api/host/qr.png`. It polls
  `/api/host/state`; there is no host WebSocket.
- Host API auth is a 6-digit PIN generated on each app start and displayed on
  the TV. Send it as `X-Host-Pin` or `?pin=`. Never expose the PIN to guests.
- **All host commands that touch `RoomService` or ExoPlayer must run on the
  Android main thread.** `KaraokeRuntime.onMainSync` handles this; without it
  Media3 throws "Player is accessed on the wrong thread".
- Server binds `0.0.0.0:8080`. Guests join via the TV's LAN IP; never use
  `localhost` in a QR code.
- The host screen calls `FLAG_KEEP_SCREEN_ON`. The server is not a background
  service; if the app process dies, the room stops. Settings persist in
  SharedPreferences. The room code, host PIN, queue, now-playing song, and guest
  tokens are session-only and reset when the app restarts.
- TV remote focus must stay with the Compose HUD. Keep the embedded `PlayerView`
  non-focusable, keep the play/pause control focusable while `LOADING`, and
  re-request play focus whenever playback status changes. The hidden-HUD focus
  catcher wakes the controls on the first keypress.
- The playback HUD starts hidden on every new song. Only a tap or keypress shows
  it, and it hides again after 4 seconds. Do not auto-show it when playback
  becomes `PLAYING`. With the controls visible the HUD shows the brand logo and
  transport controls only (no song title) and avoids a full-screen scrim so the
  video stays bright. When it hides nothing is left on the video except the
  video itself. On short TV layouts the HUD, the queue/up-next panels, and the
  left QR panel render inside a 0.8x local `Density` so their text and controls
  stay proportional on small (32-inch) TVs.
- Max 20 guests, 4 queued songs per guest, 10 searches/minute per guest.
  Guests can `DELETE /api/rooms/{code}/guest` to free a slot; the host QR dialog
  can clear all stale guest sessions.
- The queue is rotation-only and locked against manual reordering. Each guest
  gets up to 2 songs per turn; host-added songs form their own group. One guest
  alone receives all of their songs. Removing a song re-sequences the rotation.
  The host panel has a one-time shuffle override; the next add/remove re-applies
  rotation. Clearing the queue removes only upcoming songs; it never stops
  `nowPlaying` (use Stop for that).
- Only the guest who owns `nowPlaying` or the host can skip. The server checks
  the guest token, never the display name, and exposes the result as
  `RoomSnapshot.canSkip` on the guest WebSocket and REST responses.
- QR visibility is cosmetic. `Lock joins` is the functional access control.

## Playback

- Search: `InnerTubeYouTubeGateway` uses `InnerTube.search(YouTubeClient.WEB,
  ...)` and parses `videoRenderer` objects from the raw JSON. Do not parse only
  `SearchResponse.contents.sectionListRenderer`; YouTube nests results under
  `twoColumnSearchResultsRenderer`.
- Guest search pages 15 results at a time. Continuation requests use the token
  under `twoColumnSearchResultsRenderer...continuationItemRenderer`, not the
  filter-chip tokens. The server stores YouTube tokens behind short, guest-bound
  cursors (10-minute expiry); the guest remote loads the next page with an
  `IntersectionObserver` spinner near the bottom.
- Guest favorites are stored in browser `localStorage` under
  `biritbox.favorites`, not per room. The guest stores display metadata only;
  adding a favorite re-searches the saved title on the server to revalidate the
  `videoId`, then adds it through the normal queue endpoint. Clear all only
  clears local storage.
- `KaraokeFilter` is strict: karaoke/instrumental/minus-one/backing-track terms
  are required, and reaction/tutorial/concert terms are rejected.
- Playback: **NewPipeExtractor v0.27.1** resolves an HLS manifest, which
  `PlaybackController` feeds to Media3. Do not switch playback back to
  InnerTubeX extraction: it returned `sabr-video` bootstrap URLs that Media3
  cannot open without a custom SABR data source.
- NewPipeExtractor needs core library desugaring (`desugar_jdk_libs_nio`) for
  minSdk 28. The downloader is implemented with `HttpURLConnection`; keep the
  Rhino ProGuard rules in `app/proguard-rules.pro`.
- Playback failures retry the same song 3 times (fresh stream resolution,
  1 second apart) and show a RETRYING card on the TV. After the last failure the
  song is skipped and a notice explains why. This keeps one dead video from
  stalling a party.
- Queueing auto-plays only when `nowPlaying == null` and playback is `IDLE`.
  Do not auto-play over a paused, loading, or playing song; the host may have
  paused intentionally.
- In the final 15 seconds of a playing/paused song, a read-only up-next side
  panel slides in and shrinks the video. It lists the full queue for the room
  and has no host controls; the interactive queue remains behind the Queue
  button.
- Starting the first song (or manually starting from idle) enters a 13-second
  `NEXT` intro: a 10-to-1 countdown, then 3 seconds of the centered scrolling
  song title. Both stages share an animated backdrop of drifting particles,
  moving glows, and a pulsing halo behind the countdown number. The pre-song
  pages show the full 16:9 video thumbnail rather than a square crop. The song
  stays queued until the countdown finishes. Long titles scroll with `basicMarquee` on
  every TV title surface (intro, score, and queue rows). The guest remote and
  host panel use JS-measured overflow marquees for now-playing, queue, and
  search-result titles.
- Guest search suggestions use `GET /api/rooms/{code}/suggest`, backed by
  YouTube's public suggest endpoint. Results are cached for 60 seconds and
  limited to 60 requests/minute/guest.
- Queue thumbnails load through `HttpURLConnection` into a 24-entry `LruCache`.
  A placeholder gradient/initial is shown while loading or on failure.
- A natural song end shows the score page (`HostPhase.SCORE`) for 5 seconds,
  then the same 13-second next-singer intro, then playback.
  The applause fades out when the score is left. Skip skips the score but still
  runs the 13-second pre-song intro before the next song. Opening the TV queue
  pauses the countdown; closing it resumes. The host panel can pause/resume it
  explicitly.
- Scores are a fun random 1–100, weighted toward high scores with a rare flop
  tier. Three stars at 85+, two at 55+, one below. Real microphone/manual
  scoring is not implemented.
- `ScoreSounds` plays the score applause plus chime, next-page ticks, and start
  tone from `app/src/main/res/raw/`. Ticks are not played while the countdown is
  paused, and leaving the score stops the applause.
- Do not remove YouTube ads by modifying the player UI; the ad-free behavior
  comes from playing the resolved stream. This path is unofficial and can
  break when YouTube changes its API.

## Known environment notes

- Android Studio is installed; `adb` is at
  `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe` but is not on PATH.
- Only a phone AVD (`Medium_Phone_API_37.0`) exists. For real TV testing, create
  an Android TV AVD or use the Mi TV Stick via ADB.
- Emulator networking may require:
  `adb shell cmd wifi set-wifi-enabled enabled` and
  `adb shell cmd wifi connect-network AndroidWifi open`.
  If emulator DNS fails, cold-boot with `-dns-server 8.8.8.8` and set
  `private_dns_mode off`; the default `10.0.2.3` resolver may forward to an
  unreachable host DNS server. Verify with `adb shell ping www.youtube.com`.
  This fix enabled live search and HLS playback in the emulator.
- `adb forward tcp:8080 tcp:8080` exposes the in-emulator guest server to the
  development PC. For a real phone, run `node scripts/lan-proxy.mjs 8081 8080`
  and launch the activity with
  `am start ... --activity-single-top --es publicBaseUrl http://<PC-LAN-IP>:8081`;
  without `--activity-single-top` the running activity may not receive the extra.
  The QR then points at the proxy.
  Test WebSockets with Node's global `WebSocket`; PowerShell's
  `ClientWebSocket` can abort against the Ktor endpoint.
- Room persistence is SharedPreferences JSON, not Room/SQLite. Do not add Room
  unless there is a concrete need; it would require KSP and more build setup.
- Cloud-only ad-free extraction is not the production path: YouTube rejects
  datacenter IPs (tested on Render Singapore) for every player client. Keep
  playback on the Android device; do not rebuild a cloud media proxy.
- The host UI has been exercised on the phone AVD; the browser host panel was
  exercised with Playwright against the emulator. Physical Mi TV Stick playback,
  5 GHz behavior, QR scanning, and remote focus still need validation.
- In-app updates use the stable `version.json` asset from the latest GitHub
  release and check once per app process after the UI is ready. There are no
  foreground or daily re-checks; restart the app to check again. `UpdateManager`
  verifies the APK SHA-256, package name, versionCode, and signing certificate
  before opening the system installer. The TV waiting screen shows the installed
  version and animated checking/up-to-date/update-available state in the
  top-right corner, and auto-opens the update dialog when a newer version is
  available. The host panel and guest footer only show the installed version.
  The installer requires `REQUEST_INSTALL_PACKAGES` plus a `FileProvider` at
  `${applicationId}.updates`; the first update needs the TV user to allow
  installs for BiritBox. Never publish `version.json` without the matching APK.
- Release signing uses `keystore.properties` and a keystore outside the repo.
  `scripts/publish-release.ps1` builds, tags, creates the GitHub release, and
  uploads both the APK and `version.json`. Bump `versionCode` every release.
