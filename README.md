# BiritBox

![BiritBox karaoke app](branding/applogo.jpg)

**Turn an Android TV or tablet into a self-contained karaoke room.** Guests scan
a QR code, queue karaoke songs from their phones, and the TV handles playback,
scoring, and the queue.

[![Download the latest APK](https://img.shields.io/badge/Download-APK-FF5CA8?style=for-the-badge)](https://github.com/kmcalda/biritbox/releases/latest)

<p align="center">
  <img src="docs/screenshots/tv-waiting.jpg" alt="BiritBox TV waiting screen with QR code, room code, queue, and top-right version status" width="900" />
  <br />
  <sub>TV waiting screen</sub>
</p>

BiritBox runs both the player and the room server on the TV. A PIN-gated browser
host panel controls playback and the queue from any device on the same LAN.
Playback is ad-free.

## Download

Get the latest signed APK from
[GitHub Releases](https://github.com/kmcalda/biritbox/releases/latest). The
current release is [v0.1.7](https://github.com/kmcalda/biritbox/releases/tag/v0.1.7)
(46 MB):

- [BiritBox-0.1.7.apk](https://github.com/kmcalda/biritbox/releases/download/v0.1.7/BiritBox-0.1.7.apk)

Installed copies can update themselves from the idle TV screen.

## Install on the TV

1. Download `BiritBox-0.1.7.apk` on the TV with the Android TV **Downloader**
   app, or copy it over with a USB drive.
2. Open the APK and install it. Allow installs from the Downloader/file manager
   if Android asks.
3. If you prefer ADB, enable **Developer options** and **ADB debugging** on the
   TV, then run:

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb connect <TV-IP>:5555
& $adb install -r .\BiritBox-0.1.7.apk
```

The TV needs internet access for YouTube search and playback. The TV and all
guest phones must be on the same LAN. Guest networks with AP/client isolation
will block QR joins.

## Start a party

1. Open **BiritBox** on the TV/tablet. A room is created automatically.
2. Read the host URL and PIN in the TV footer, for example
   `http://192.168.1.20:8080/host · PIN 123456`.
3. On a phone or laptop on the same Wi-Fi, open that URL and enter the PIN. The
   browser host panel is the main control surface.
4. Guests scan the TV QR, enter a name, and search for a song.
5. The first queued song starts automatically when nothing is playing.
6. When a song ends, the TV shows a score with three stars, then a next-singer
   countdown. The score page lasts 5 seconds, then the intro lasts 13 seconds:
   a 10-to-1 countdown, then the scrolling title. **Continue**/**Start now**
   skips the wait, and opening the TV queue pauses the countdown.
7. Guests sing in rotation: up to 2 songs per singer per turn, and the queue is
   re-sequenced whenever a song is added or removed. In the final 15 seconds,
   the TV slides in a read-only panel with the full up-next list. Only the guest
   who queued the current song (or the host) sees **Skip**.
8. Use the host panel's **TV display** card to show/hide the TV QR and lock
   joins. The TV QR overlay also has **Clear guest sessions** for stale slots.

Keep the TV/tablet app in the foreground during the party. The TV/tablet is the
server and player; the browser is only the control surface.

The QR contains the TV's current LAN address, for example
`http://192.168.1.20:8080/join/ABC123`. It never uses `localhost` because phones
cannot reach the TV through their own loopback interface.

## Browser host panel

The panel is served by the Android app. No cloud server, APK, or install is
needed on the control device.

- **URL:** `http://<TV-LAN-IP>:8080/host`
- **PIN:** displayed in the TV footer and in the panel
- The PIN is regenerated each time the app starts
- Controls: play/pause/continue, skip, stop, clear queue, shuffle the remaining
  queue, remove songs, host search/add, show/hide the TV QR, lock joins, clear
  guest sessions, pause/resume the countdown, and show the TV up-next panel
- The panel has **Home** (now playing + queue) and **Search** tabs
- The guest QR, TV display controls, and host PIN stay visible on both tabs
- It works on a laptop, tablet, or phone

Do not expose port 8080 to the internet. Anyone with the host PIN can control
playback and the queue.

## Updates

BiritBox checks the latest GitHub release once when the app opens, after the
waiting UI is ready. The installed version and update status are shown in the
top-right corner of the waiting screen. Restart BiritBox to check again.

- **Checking for updates** appears with a spinner during the check.
- **Up to date** fades away after a few seconds when the app is current.
- When a newer version exists, the TV automatically opens an update dialog on
  the waiting screen. It lists the release notes and offers **Download &
  install** and **Close**.
- **Close** hides the dialog for the current session. An **Update 0.1.x** chip
  remains in the top-right corner; the dialog returns the next time the app
  launches.
- The dialog waits until the TV returns to the waiting screen, so it does not
  interrupt a song or score.
- The host panel and guest remote only display the installed version.

The first update requires allowing **Install unknown apps** for BiritBox on the
TV. Android does not allow a sideloaded app to install silently, so the system
installer always asks for confirmation. Installing an update restarts the app
and ends the current room.

## Features

- Android TV host app (Mi TV Stick / Google TV / Android TV)
- **Browser host panel** at `/host` - control the TV from any device on the LAN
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
- Live queue on the TV, the host panel, and every phone, with video thumbnails
- Long song titles scroll on TV, guest remote, and host-panel title surfaces
- Read-only up-next side panel with the full queue during the final 15 seconds
  of each song
- Guest remote with bottom icon navigation for Home (now playing + queue), Search,
  and Favorites, plus a pulsing PLAYING indicator shared with the host panel
- Guest search includes genre pills (All, OPM, Love Songs, Pop, Rock, Dance, 80s,
  90s, Duets, Christmas), live YouTube autocomplete, and infinite-scroll results
- Device-local Favorites tab with star buttons, one-tap re-add, and Clear all
- Animated score card with crowd applause/whistles, a count-up score from 1 to 100,
  three stars, confetti, and a fun badge; then a separate next-singer page with a
  countdown
- Host controls: play/pause, continue/start, skip, stop, remove, clear queue
  (keeps the current song playing), pause the intermission timer
- Automatic update check with an in-app download and the Android installer
- Native Media3 playback with automatic next-song handling
- Settings survive app restarts; the room code, host PIN, songs, and queue reset
  when the app closes
- Host PIN is displayed on the TV

## Screenshots

### Guest remote (phone)

| Home | Search | Favorites |
| :---: | :---: | :---: |
| <img src="docs/screenshots/guest-remote.jpg" alt="Guest remote Home showing a playing song, progress bar, turn banner, song queue, and app version" width="260" /> | <img src="docs/screenshots/guest-search.jpg" alt="Guest remote Search showing the search field, genre pills, karaoke results, Playing badge, star buttons, and now-playing bar" width="260" /> | <img src="docs/screenshots/guest-favorites.jpg" alt="Guest remote Favorites showing a saved playing song and the Clear all button" width="260" /> |
| <sub>Home: now playing and queue</sub> | <sub>Search: genres, playing state, and results</sub> | <sub>Favorites: saved songs and Clear all</sub> |

### Host panel (laptop or desktop)

![Host panel on a laptop or desktop showing a playing song, progress, queue, join QR, TV display controls, and host PIN](docs/screenshots/host-panel.jpg)

## Requirements

- Android TV 9 (API 28) or newer
- Internet access on the TV for YouTube search and playback
- TV/tablet and guest phones on the same LAN
- A phone, tablet, or laptop browser for the host panel and guest remotes
- Optional: a phone for each guest

## Troubleshooting

- **QR opens nothing:** confirm the TV and phone are on the same SSID, AP
  isolation is off, and port 8080 is not blocked by the router.
- **QR uses 127.0.0.1:** the TV had no LAN IPv4 when the screen started; connect
  Wi-Fi/Ethernet and reopen the host screen.
- **A song fails:** the app retries it three times with a retry card on the TV,
  then skips it with a notice. Some videos are region-blocked, age-restricted, or
  no longer embeddable/extractable.
- **Host panel says the PIN is wrong:** use the PIN currently shown on the TV.
  Restarting the app generates a new PIN.
- **Host panel cannot connect:** use the TV's LAN IP, not `127.0.0.1`, and make
  sure the control device is on the same Wi-Fi and port 8080 is not blocked.
- **Update check fails:** the TV needs GitHub access. A `403` or timeout leaves
  the installed app running; tap **Update check failed** to retry, or restart
  BiritBox.
- **Update will not install:** allow **Install unknown apps** for BiritBox on the
  TV and tap Install again. A debug-signed or differently signed APK cannot
  update the release build; uninstall it once.
- **Room disappears after restart:** guests rejoin using the new room code. The
  room code, host PIN, songs, queue, and guest tokens are intentionally reset
  when the app closes. Settings are restored.

## Development

Build instructions, release signing, architecture, playback notes, emulator
testing, and technical troubleshooting are in
[docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## Sound effect credits

- Score applause: "Cheering crowd loud whistle" from
  [Mixkit](https://mixkit.co/free-sound-effects/applause/), used under the
  Mixkit License.

## License

This project is licensed under the GNU General Public License v3.0 because it
uses InnerTubeX. See [LICENSE](LICENSE). This is a personal-use project and is
not affiliated with YouTube or Google.
