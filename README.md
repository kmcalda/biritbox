# BiritBox

> **Current direction:** a browser-hosted web app with a cloud playback proxy.
> The Android TV app described below is the original working implementation and
> remains the fallback if cloud YouTube extraction is blocked.
>
> Start with [`backend/README.md`](backend/README.md) for the Render playback
> test. The laptop only needs a browser; the Render service does extraction and
> media proxying.

BiritBox is a self-contained Android TV karaoke host. The TV app runs both the
player and the room server; guests join from their phones by scanning a QR code,
search for karaoke songs, and add them to the queue. Playback is ad-free:
InnerTubeX handles search, and NewPipeExtractor resolves a playable HLS stream.

## Features

- Android TV host app (Mi TV Stick / Google TV / Android TV)
- QR join, 6-character room code, 10-guest limit
- Host can show/hide the QR and lock new joins
- Guests can leave to free a slot; the host can clear stale guest sessions
- Guests search karaoke-only results and add up to 3 songs each
- Live queue on the TV and every phone
- Host controls: play/pause, skip, stop, reorder, remove, clear queue
- Native Media3 playback with automatic next-song handling
- Room state survives app restarts (SharedPreferences)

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

1. Open **BiritBox** on the TV. A room is created automatically.
2. Leave the host screen open. The app keeps the screen awake while it is
   visible; if the app is killed or backgrounded long enough, the server stops.
3. Guests scan the QR, enter a name, and search for a song.
4. The host presses **Play** for the first song. Later songs advance automatically
   when playback ends.
5. Use **Show QR** to open a large QR overlay, **Hide QR** to hide it, and
   **Lock joins** to reject new guests. The room code is still shown.
   The QR overlay also has **Clear guest sessions** for stale slots.

The QR contains the TV's current LAN address, for example
`http://192.168.1.20:8080/join/ABC123`. It must never use `localhost`; phones
cannot reach the TV through their own loopback interface.

## Architecture

```text
Android TV APK
├── Compose for TV host UI
├── Ktor server on 0.0.0.0:8080
│   ├── guest remote at /join/<code> and /room/<code>
│   ├── REST APIs for join, search, and queue
│   └── WebSocket snapshots at /ws/<code>
├── InnerTubeX search
├── NewPipeExtractor stream resolution
├── Media3 ExoPlayer
└── SharedPreferences room persistence
```

The host UI talks to `RoomService` directly. Guests authenticate with a random
guest token stored in browser localStorage and receive room snapshots over the
WebSocket.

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
& $adb shell am start -n com.biritbox.tv/.MainActivity --es publicBaseUrl "http://<PC-LAN-IP>:8081"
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
- **A song fails:** the app marks it failed and advances. Some videos are
  region-blocked, age-restricted, or no longer embeddable/extractable.
- **Room disappears after restart:** guests rejoin; the queue and settings are
  restored, but guest tokens are intentionally not persisted.

## License

This project is licensed under the GNU General Public License v3.0 because it
uses InnerTubeX. See [LICENSE](LICENSE). This is a personal-use project and is
not affiliated with YouTube or Google.
