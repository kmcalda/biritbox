# BiritBox cloud playback test

This is the proof that a **laptop browser can host an ad-free BiritBox party
without running a local server**. The Render service extracts a YouTube karaoke
video with `yt-dlp`, proxies the video and audio through FastAPI, and the browser
plays them as two synchronized elements. No YouTube iframe, no ads, no native
player, no local backend.

## What it proves

- YouTube extraction works from the cloud server's IP.
- The browser can play the proxied 720p H.264 video and M4A audio.
- The free Render instance can sustain playback.
- Karaoke egress is small: a 6-minute static-background karaoke video measured
  **2.5 MB of video + 6.1 MB of audio**, so a 30-song party is roughly 250 MB,
  well inside Render's 5 GB/month.

## What it does not prove yet

- Two-element audio/video sync over long songs (the page gently corrects drift).
- YouTube extraction reliability over weeks of API changes.
- Search, queue, QR, or multi-guest rooms. Those are the next build step.

## Local test

Requires Docker Desktop.

```powershell
cd backend
docker build -t biritbox-backend-spike .
docker run --rm -p 8000:8000 -e MEDIA_SECRET=spike-secret biritbox-backend-spike
```

Open <http://127.0.0.1:8000> and press **Start playback**.

The page accepts a YouTube video ID or a full watch URL. **Diagnostics** returns
the `yt-dlp` version, the server's egress IP, and whether extraction works.

## Deploy to Render

The repository includes `render.yaml` at the root. Render reads it as a
Blueprint.

### One-click path

[Deploy to Render](https://render.com/deploy?repo=https://github.com/kmcalda/biritbox)

Sign in with GitHub, approve the repository, and create the Blueprint. Render
generates `MEDIA_SECRET`. No credit card is required for the Free plan.

### Manual path

1. Create a free Render account and connect GitHub.
2. **New → Blueprint**.
3. Select the `kmcalda/biritbox` repository and the `main` branch.
4. Apply the Blueprint. It creates the `biritbox-spike` Docker web service.
5. Wait for the deploy, then open:

   ```text
   https://biritbox-spike.onrender.com/health
   https://biritbox-spike.onrender.com/
   ```

   The exact hostname is shown in the Render dashboard.

The first request after 15 idle minutes takes about a minute to wake the service.

## Render result (2026-12-11)

The deployed service at `https://biritbox-spike.onrender.com` uses Render
Singapore egress `74.220.52.69` (AWS AS16509). YouTube blocks that datacenter
IP:

| Player client | Result |
|---|---|
| `default` | Failed to extract any player response |
| `ios_producer` | Failed to extract any player response |
| `visionos` | Failed to extract any player response |
| `android_vr` | Failed to extract any player response |
| `tv_samsung` / `tv` / `tv_downgraded` / `tv_simply` | Failed to extract any player response |
| `mweb` / `web_safari` / `web_embedded` | Failed to extract any player response |

Forcing IPv4 (`source_address=0.0.0.0`) did not help. The same code and
`yt-dlp` version work from a residential connection. This is IP reputation, not
an extractor bug.

**Conclusion:** cloud-only ad-free extraction on Render Free is not viable.
The page, media proxy, and diagnostics work; only YouTube extraction is blocked.
The full app needs one of these paths:

1. Official YouTube iframe with a YouTube Premium host browser (no extraction).
2. Native Android player on the tablet/TV, with the browser as the host UI.
3. A small local helper on the laptop for extraction and media proxying.
4. A paid residential proxy or VPS with a clean egress IP.

## Manual test

On the deployed page:

1. Press **Diagnostics**.
2. Check `extract_ok` and `egress_ip`.
3. Press **Load**, then **Start playback**.
4. Confirm audio and video play together, with no ads.

The page accepts `?client=ios_producer` (or another yt-dlp client) on
`/api/diag` for per-client diagnostics.

## Bandwidth and limits

- Render Free: 512 MB RAM, 0.1 CPU, 5 GB/month outbound, 750 instance hours.
- The service sleeps after 15 minutes without traffic; a WebSocket during a
  party keeps it awake.
- Media URLs expire; the page resolves per song and caches for 5 minutes.
- 720p is capped in the extractor format selector. Do not raise it on Free.

## Architecture

```text
Laptop browser
├── host UI, queue, QR, hls-less player
└── two synchronized elements (video + audio)
        │ HTTPS
Render Free: FastAPI
├── GET /api/resolve/{video_id}  → yt-dlp extraction
├── GET /api/media?url=…&token=… → range-aware media proxy
└── GET /api/diag                → extraction/IP diagnostics

Guest phones
└── web remote (next build step)
```

Why the proxy is required: YouTube ties stream URLs to the extracting IP
(`ip=` in the `videoplayback` URL). The browser cannot fetch them directly, and
the browser cannot open the SABR streams YouTube returns to web clients.

## Next build step

Cloud extraction is blocked, so the playback layer must change. The room,
queue, search, and QR UI can still be a web app. The remaining choice is where
the video decoder lives:

- **YouTube Premium iframe:** host browser only, no extraction, no proxy.
- **Native Android player:** tablet/TV plays with NewPipe + Media3 from the home
  IP; laptop and guests use the web UI.
- **Local helper:** a small executable on the laptop extracts and proxies video
  to the cloud-hosted host page.

Do not build the full playback proxy on Render.
