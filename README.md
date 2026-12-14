# BiritBox

![BiritBox karaoke app](branding/applogo.jpg)

[![Download the latest APK](https://img.shields.io/badge/Download-APK-FF5CA8?style=for-the-badge)](https://github.com/kmcalda/biritbox/releases/latest)

> **Current playback path:** the Android TV/tablet app is the player and room
> server. A PIN-gated browser host panel controls it from any laptop or phone on
> the same LAN.

BiritBox is a self-contained Android TV karaoke host. The TV app runs both the
player and the room server; guests join from their phones by scanning a QR code,
search for karaoke songs, and add them to the queue. A PIN-gated host panel in a
browser controls playback and the queue. Playback is ad-free: InnerTubeX
handles search, and NewPipeExtractor resolves a playable HLS stream.

## Download

Get the latest signed APK from
[GitHub Releases](https://github.com/kmcalda/biritbox/releases/latest). The
current release is [v0.1.5](https://github.com/kmcalda/biritbox/releases/tag/v0.1.5)
(46 MB):

- [BiritBox-0.1.5.apk](https://github.com/kmcalda/biritbox/releases/download/v0.1.5/BiritBox-0.1.5.apk)

Installed copies can update themselves from the idle TV screen. Install a new
copy on the TV with the **Downloader** app, or sideload it:

```powershell
adb install -r BiritBox-0.1.5.apk
```

The TV/tablet needs internet access for YouTube search and playback. Guests and
the host panel must be on the same LAN as the TV.

## Features

- Android TV host app (Mi TV Stick / Google TV / Android TV)
- **Browser host panel** at `/host` — control the TV from any device on the LAN
- Animated join screen with QR, 6-character room code, floating music notes,
  and a moving ambient background
- A 13-second pre-song intro before the first/manual start: a 10-to-1 countdown,
  then the long title scrolls across the screen
- 20-guest limit
- Host can show/hide the QR and lock new joins
- Guests can leave to free a slot; the host can clear stale guest sessions
- Guests search karaoke-only results and add up to 4 songs each
- Rotation queue: up to 2 songs per singer per turn; host-added songs get
  their own turn
- The current singer (or the host) can skip; skipping runs the countdown intro
  before the next song
- Host can search and add songs from the browser
- The first queued song starts automatically when playback is idle
- Live queue on the TV, the host panel, and every phone, with real video
  thumbnails in the queue lists
- Long song titles scroll on TV, guest remote, and host-panel title surfaces
- Read-only up-next side panel with the full queue during the final 15 seconds
  of each song
- Guest remote with separate Home (now playing + queue) and Search tabs, plus
  a pulsing PLAYING indicator shared with the host panel
- Guest search includes genre pills (All, OPM, Love Songs, Pop, Rock, Dance, 80s,
  90s, Duets, Christmas) and live YouTube autocomplete
- Animated score card with crowd applause/whistles, a count-up score out of 100,
  three stars, confetti, and a fun badge; then a separate next-singer page with a
  countdown
- Host controls: play/pause, continue/start, skip, stop, remove, clear queue
  (keeps the current song playing), pause the intermission timer
- Automatic update check against the latest GitHub release, with an in-app
  download, checksum/signature verification, and the Android system installer
- Native Media3 playback with automatic next-song handling
- Settings survive app restarts; the room code, host PIN, songs, and queue reset
  when the app closes
- Host PIN is displayed on the TV

## Requirements

- Android TV 9 (API 28) or newer
- ADB access to the TV
- Android Studio with Android SDK 37, build-tools 36.0.0
- Optional: 5 GHz Wi-Fi and a phone for each guest

The host TV and all guest phones must be on the same LAN. Guest networks with
AP/client isolation will block QR joins.

## Build

The build runs on Windows with Android Studio's bundled JDK:

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:assembleDebug
```

The APK is written to:

```text
app\build\outputs\apk\debug\app-debug.apk
```

Run the unit tests:

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:testDebugUnitTest
```

### Live YouTube smoke test

Network tests are skipped by default. To verify YouTube search and extraction
against the current private API:

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
$env:BIRITBOX_LIVE_TEST='1'
.\gradlew.bat :app:testDebugUnitTest --tests com.biritbox.tv.LiveYouTubeSmokeTest
```

## Install on the TV

1. Enable **Developer options** on the TV (usually Settings → Device Preferences
   → About → tap **Build** seven times).
2. Enable **ADB debugging** / **USB debugging**.
3. Put the TV and your development PC on the same network.
4. Install:

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb connect <TV-IP>:5555
& $adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

If network ADB is unavailable, use the Android TV **Downloader** app or a USB
drive to install the same APK.

## Run a party

1. Open **BiritBox** on the TV/tablet. A room is created automatically.
2. Read the host URL and PIN in the TV header, for example
   `Host http://192.168.1.20:8080/host · PIN 123456`.
3. On a phone or laptop on the same Wi-Fi, open that URL and enter the PIN. The
   browser host panel is the main control surface.
4. Guests scan the QR, enter a name, and search for a song.
5. The first queued song starts automatically when nothing is playing. When a
   song ends, the TV shows a fun score with three stars, then a next-singer
   countdown. The score page lasts 5 seconds, then the next-singer intro lasts
   13 seconds: a 10-to-1 countdown, then the scrolling title. **Continue**/**Start
   now** skips the wait, and opening the TV queue pauses the countdown.
6. Guests sing in rotation: up to 2 songs per singer per turn, and the whole
   queue is re-sequenced whenever a song is added or removed. In the final 15
   seconds, the TV slides in a read-only panel with the full up-next list. Only
   the guest who queued the current song (or the host) sees **Skip**.
7. Use the host panel's **TV display** card to show/hide the TV QR and lock joins.
   The TV QR overlay also has **Clear guest sessions** for stale slots.

Keep the TV/tablet app in the foreground and keep the control device awake
during the party. The TV/tablet is the server and player; the browser is only
the control surface.

The QR contains the TV's current LAN address, for example
`http://192.168.1.20:8080/join/ABC123`. It must never use `localhost`; phones
cannot reach the TV through their own loopback interface.

## Browser host panel

The panel is served by the Android app. No cloud server, APK, or install is
needed on the control device.

- **URL:** `http://<TV-LAN-IP>:8080/host`
- **PIN:** displayed in the TV header and in the panel
- The PIN is randomly regenerated each time the app starts and is shown on the TV.
- Controls: play/pause/continue, skip, stop, clear queue, shuffle the remaining
  queue (one-time; rotation resumes on the next add/remove), remove,
  host search/add, show/hide the TV QR, lock joins, clear guest sessions,
  pause/resume the score or next-singer countdown, and show the TV up-next
  queue panel for eight seconds.
- The panel uses **Home** (now playing + queue) and **Search** tabs; the join
  QR, TV display controls, and host PIN stay visible on both.
- The panel polls the TV about every 1.6 seconds. It works on a laptop, tablet,
  or phone.
- The panel is plain HTTP on the LAN. The copy button falls back to a prompt on
  browsers that require HTTPS for the Clipboard API.
- The Android app marshals host commands onto the main thread before touching
  Media3/ExoPlayer, so browser and TV controls cannot race the player.

Do not expose port 8080 to the internet. Anyone with the host PIN can control
playback and the queue.

## Updates

BiritBox checks the stable manifest at
`https://github.com/kmcalda/biritbox/releases/latest/download/version.json`
whenever the app comes to the foreground and once a day while it stays open.
The check starts after the waiting UI is ready. The installed version and an
animated **Checking for updates** chip appear in the top-right corner. If the
app is current, the chip reads **Up to date** and fades out after a few seconds.

When a newer `versionCode` exists, the TV automatically opens an update dialog on
the waiting screen. It lists the release notes and offers **Download & install**
and **Close**:

- **Close** hides the dialog for the current session and leaves an
  **Update 0.1.x** chip in the top-right corner.
- The dialog returns on the next app open or foreground return if the update is
  still available.
- If an update is found during a song or score screen, the dialog waits until the
  TV returns to the waiting screen.
- The browser host panel and guest remote only show the installed version.
  Update checks and installs stay on the TV.

The TV downloads the APK, verifies its SHA-256 and version, and checks that the
APK is signed with the same release key as the installed app. It then opens the
Android package installer. The first update requires allowing **Install unknown
apps** for BiritBox on the TV. A normal sideloaded app cannot install silently,
so the system installer always asks for confirmation. Installing an update
restarts the app and ends the current room.

### Publishing a release

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Build, tag, create the GitHub release, and upload both the APK and
   `version.json`:

```powershell
.\scripts\publish-release.ps1 -Notes "What changed in this release"
```

The script reads the version from Gradle, runs `:app:assembleRelease`, writes
`build\release\version.json`, creates/pushes the `v<versionName>` tag, and
uploads `BiritBox-<versionName>.apk` plus `version.json` as release assets. It
uses `GITHUB_TOKEN` when set, otherwise the stored `git` credential. If your
PowerShell blocks local scripts, run it with:

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\publish-release.ps1 -Notes "What changed"
```

`version.json` is the only update contract:

```json
{
  "versionCode": 2,
  "versionName": "0.1.1",
  "apk": "BiritBox-0.1.1.apk",
  "sha256": "…",
  "sizeBytes": 46312111,
  "notes": "What changed"
}
```

The `apk` value can be a filename next to `version.json` or an absolute URL.
Never publish the keystore or `keystore.properties`.

## Architecture

```text
Android TV/tablet APK
├── Compose for TV host UI
├── Browser host panel at /host (PIN-gated)
├── Ktor server on 0.0.0.0:8080
│   ├── guest remote at /join/<code> and /room/<code>
│   ├── host REST API at /api/host/*
│   ├── host QR PNG at /api/host/qr.png
│   ├── REST APIs for join, search, and queue
│   └── WebSocket snapshots at /ws/<code>
├── InnerTubeX search
├── NewPipeExtractor stream resolution
├── Media3 ExoPlayer (main thread only)
├── UpdateManager (version.json, APK digest/signature checks)
└── SharedPreferences settings persistence
```

The host UI and browser host panel both call `RoomService`; the web panel
reaches it through the PIN-gated host API. Guests authenticate with a random
guest token stored in browser localStorage and receive room snapshots over the
WebSocket. The host PIN is generated per app session and is never sent to guests.

### Playback notes

- Search uses regular YouTube `WEB` results through InnerTubeX and a strict
  karaoke title/channel filter. Search results are cached for 10 minutes.
- Playback is resolved through **NewPipeExtractor**, which currently returns an
  HLS manifest for karaoke videos. Media3's HLS source plays it directly.
- The previous InnerTubeX extraction path returned SABR bootstrap URLs that
  Media3 could not open; NewPipe is intentionally used for playback instead.
- Ads are not part of the resolved stream path.
- Both InnerTubeX and NewPipeExtractor are **GPL-3.0**, unofficial, and can
  break when YouTube changes its API. Pin both versions and re-run the live
  smoke test before upgrading.

## Emulator development

There is no Android TV AVD installed by default. A phone AVD works for UI and
server testing, but not for validating TV remote focus or hardware decoding.

### Test from a phone (NAT bridge)

The emulator is behind NAT, so its `10.0.2.x` address is not reachable from your
phone. Use a host-side TCP proxy and a QR URL override:

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb forward tcp:8080 tcp:8080
node .\scripts\lan-proxy.mjs 8081 8080
```

The proxy prints your PC's LAN IPv4 address. Keep it running, then restart the
app with the override (replace the IP with the printed address):

```powershell
& $adb shell am force-stop com.biritbox.tv
& $adb shell am start -n com.biritbox.tv/.MainActivity --activity-single-top --es publicBaseUrl "http://<PC-LAN-IP>:8081"
```

The TV screen now shows a QR code pointing at the PC proxy. The phone must be on
the same Wi-Fi. Allow Node through the Windows firewall on private networks if
prompted.

This bridge only fixes LAN reachability. Search and playback still run inside the
emulator and need working emulator internet access.

If emulator DNS fails (the default `10.0.2.3` resolver times out), cold-boot the
emulator with a reachable DNS server and disable Private DNS:

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
$emulator = "$env:LOCALAPPDATA\Android\Sdk\emulator\emulator.exe"
& $adb emu kill
Start-Process $emulator -ArgumentList '-avd','Medium_Phone_API_37.0','-no-snapshot','-no-boot-anim','-dns-server','8.8.8.8'
& $adb shell settings put global private_dns_mode off
& $adb shell svc wifi enable
& $adb shell cmd wifi connect-network AndroidWifi open
& $adb shell ping -c 1 www.youtube.com
```

Use `1.1.1.1` or another reachable resolver if `8.8.8.8` is blocked.

To test locally without a phone, open the guest UI on the PC:

```powershell
Start-Process "http://127.0.0.1:8080/join/<ROOM-CODE>"
```

### Test the browser host panel

With `adb forward tcp:8080 tcp:8080` active, open:

```text
http://127.0.0.1:8080/host
```

Enter the PIN shown in the TV header. The panel can search, add songs, control
playback, pause the intermission timer, toggle the TV QR, and lock joins. On a
real TV, replace `127.0.0.1` with the TV's LAN IP.

On a cold emulator, Wi-Fi may need to be connected explicitly:

```powershell
& $adb shell cmd wifi set-wifi-enabled enabled
& $adb shell cmd wifi connect-network AndroidWifi open
```

## Troubleshooting

- **QR opens nothing:** confirm the TV and phone are on the same SSID, AP
  isolation is off, and port 8080 is not blocked by the router.
- **QR uses 127.0.0.1:** the TV had no LAN IPv4 when the screen started; connect
  Wi-Fi/Ethernet and reopen the host screen.
- **Search fails:** check the TV's internet access and run the live smoke test.
  YouTube's private API changes can also require an InnerTubeX update.
- **A song fails:** the app retries it three times with a retry card on the TV,
  then skips it with a notice. Some videos are region-blocked, age-restricted, or
  no longer embeddable/extractable.
- **Host panel says the PIN is wrong:** use the PIN currently shown in the TV
  header. Restarting the app generates a new PIN.
- **Host panel cannot connect:** use the TV's LAN IP, not `127.0.0.1`, and make
  sure the control device is on the same Wi-Fi and port 8080 is not blocked.
- **Update check fails:** the TV needs GitHub access. A `403` or timeout leaves
  the installed app running; bring the app to the foreground again to retry.
- **Update will not install:** allow **Install unknown apps** for BiritBox on the
  TV and tap Install again. A debug-signed or differently signed APK cannot
  update the release build; uninstall it once.
- **Room disappears after restart:** guests rejoin using the new room code. The
  room code, host PIN, songs, queue, and guest tokens are intentionally reset
  when the app closes. Settings are restored.

## Sound effect credits

- Score applause: “Cheering crowd loud whistle” from
  [Mixkit](https://mixkit.co/free-sound-effects/applause/), used under the
  Mixkit License.

## License

This project is licensed under the GNU General Public License v3.0 because it
uses InnerTubeX. See [LICENSE](LICENSE). This is a personal-use project and is
not affiliated with YouTube or Google.
