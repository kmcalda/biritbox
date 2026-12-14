# BiritBox development

This guide covers building, releasing, architecture, playback, and emulator
testing. The user guide is in the [README](../README.md).

## Build and test

The project is built on Windows with Android Studio's bundled JDK:

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
```

Requires Android Studio with Android SDK 37 and build-tools 36.0.0.
`local.properties` is machine-specific and gitignored.

The debug APK is written to:

```text
app\build\outputs\apk\debug\app-debug.apk
```

The release build is written to:

```text
app\build\outputs\apk\release\app-release.apk
```

### Live YouTube smoke test

Network tests are skipped by default. To verify YouTube search and extraction
against the current private API:

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
$env:BIRITBOX_LIVE_TEST='1'
.\gradlew.bat :app:testDebugUnitTest --tests com.biritbox.tv.LiveYouTubeSmokeTest
```

### Install a development build

Enable **Developer options** and **ADB debugging** on the TV, then:

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb connect <TV-IP>:5555
& $adb install -r .\app\build\outputs\apk\debug\app-debug.apk
& $adb shell am start -n com.biritbox.tv/.MainActivity
```

If network ADB is unavailable, use the Android TV **Downloader** app or a USB
drive to install the APK.

## Release signing and publishing

Release signing uses `keystore.properties` in the repository root:

```properties
storeFile=C:/Users/<user>/biritbox-keys/biritbox-release.jks
storePassword=<store-password>
keyAlias=biritbox
keyPassword=<key-password>
```

`keystore.properties`, `*.jks`, and `*.keystore` are gitignored. Keep the
keystore and passwords backed up outside the repository. Losing them prevents
future APKs from installing over an existing BiritBox install.

Build and publish a release with:

```powershell
.\scripts\publish-release.ps1 -Notes "What changed in this release"
```

If PowerShell blocks local scripts:

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\publish-release.ps1 -Notes "What changed"
```

The script:

1. Reads `versionCode` and `versionName` from `app/build.gradle.kts`.
2. Runs `:app:assembleRelease`.
3. Copies the APK to `build\release\BiritBox-<versionName>.apk`.
4. Generates `build\release\version.json` with the SHA-256 and size.
5. Creates and pushes the `v<versionName>` tag.
6. Creates the GitHub release and uploads the APK plus `version.json`.

It uses `GITHUB_TOKEN` when set, otherwise the stored `git` credential. Bump
`versionCode` and `versionName` before every release.

### The update contract

`version.json` is the only update manifest. The stable URL is:

```text
https://github.com/kmcalda/biritbox/releases/latest/download/version.json
```

Example:

```json
{
  "versionCode": 8,
  "versionName": "0.1.7",
  "apk": "BiritBox-0.1.7.apk",
  "sha256": "…",
  "sizeBytes": 46394719,
  "notes": "What changed in this release"
}
```

The `apk` value can be a filename next to `version.json` or an absolute URL.
Never publish `version.json` without the matching APK.

### Update internals

`UpdateManager` checks once per app process, after the waiting UI is ready.
There are no foreground or daily re-checks; restart the app to check again. It
verifies:

- APK SHA-256 and size
- package name (`com.biritbox.tv`)
- `versionCode` from the manifest against the APK
- `versionCode` is newer than the installed version
- the APK signing certificate matches the installed app

Verified files are served through a `FileProvider` at
`${applicationId}.updates` and opened with the Android package installer. This
requires `REQUEST_INSTALL_PACKAGES` in the manifest. The TV user must allow
**Install unknown apps** for BiritBox before the first update.

The update dialog opens automatically on the waiting screen. Closing it keeps
the top-right update chip; the dialog returns the next time the app launches.
The check state is held for at least 700 ms so the animated
**Checking for updates** chip is visible.

Release metadata and signing must stay in sync:

- `versionCode` must increase for every release
- `versionName` must match the release tag without the `v`
- the APK must be signed with the same release key as the installed app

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

### Browser host panel internals

- The panel is served by the Android app; no cloud server is involved.
- It polls `/api/host/state` about every 1.6 seconds.
- Host commands are marshalled onto the Android main thread before touching
  Media3/ExoPlayer, so browser and TV controls cannot race the player.
- The panel is plain HTTP on the LAN. The copy button falls back to a prompt on
  browsers that require HTTPS for the Clipboard API.
- Do not expose port 8080 to the internet. Anyone with the host PIN can control
  playback and the queue.

### Guest search and favorites

- The guest navigation is a fixed bottom bar with Home, Search, and Favorites
  icons and labels. The now-playing bar sits above it on Search and Favorites.
- The first search returns 15 filtered karaoke results.
- The server returns a short cursor instead of exposing YouTube's continuation
  token. Cursors are guest-bound and expire after 10 minutes.
- The guest remote uses an `IntersectionObserver` sentinel and loads the next
  page with a small spinner near the bottom.
- Favorites live in browser `localStorage` under `biritbox.favorites`, so they
  are per phone/browser and survive room changes.
- Tapping **Add** on a favorite re-searches the saved title, verifies the
  `videoId`, then uses the normal queue endpoint. **Clear all** only clears local
  storage.

### Playback notes

- Search uses regular YouTube `WEB` results through InnerTubeX and a strict
  karaoke title/channel filter. The first page is cached for 10 minutes.
- Guest search fetches 15 results per page. The guest remote uses an
  `IntersectionObserver` sentinel to load the next page with a spinner as the
  user reaches the bottom. The server stores YouTube continuation tokens behind
  short, guest-bound cursors with a 10-minute expiry.
- Playback is resolved through **NewPipeExtractor**, which currently returns an
  HLS manifest for karaoke videos. Media3's HLS source plays it directly.
- The previous InnerTubeX extraction path returned SABR bootstrap URLs that
  Media3 could not open; NewPipe is intentionally used for playback instead.
- Ads are not part of the resolved stream path.
- Both InnerTubeX and NewPipeExtractor are **GPL-3.0**, unofficial, and can
  break when YouTube changes its API. Pin both versions and re-run the live
  smoke test before upgrading.
- Playback failures retry the same song three times with a fresh stream
  resolution and a retry card on the TV. After the last failure the song is
  skipped with a notice.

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

Enter the PIN shown in the TV footer. The panel can search, add songs, control
playback, pause the intermission timer, toggle the TV QR, and lock joins. On a
real TV, replace `127.0.0.1` with the TV's LAN IP.

On a cold emulator, Wi-Fi may need to be connected explicitly:

```powershell
& $adb shell cmd wifi set-wifi-enabled enabled
& $adb shell cmd wifi connect-network AndroidWifi open
```

## Technical troubleshooting

- **Search fails:** check the TV's internet access and run the live smoke test.
  YouTube's private API changes can also require an InnerTubeX update.
- **A song fails even after retries:** some videos are region-blocked,
  age-restricted, or no longer embeddable/extractable.
- **Host panel cannot connect:** use the TV's LAN IP, not `127.0.0.1`, and make
  sure the control device is on the same Wi-Fi and port 8080 is not blocked.
- **The emulator has no DNS:** see the cold-boot command in
  [Emulator development](#emulator-development).
- **The update check fails:** the TV needs GitHub access. The app keeps running;
  tap **Update check failed** to retry, or restart the app.

## Project constraints

The repository-level `AGENTS.md` documents the pinned toolchain, runtime
threading rules, and project-specific constraints. Keep both files in sync when
changing build, release, or update behavior.
