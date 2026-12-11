import hashlib
import hmac
import logging
import os
import re
import time
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any
from urllib.parse import quote

import httpx
import yt_dlp
from fastapi import FastAPI, HTTPException, Query, Request
from fastapi.responses import FileResponse, StreamingResponse
from pydantic import BaseModel
from starlette.background import BackgroundTask
from yt_dlp import YoutubeDL

MEDIA_SECRET = os.environ.get("MEDIA_SECRET", "dev-only-secret")
STATIC_DIR = Path(__file__).resolve().parent.parent / "static"
FORMAT = (
    "bv*[height<=720][vcodec^=avc1]+ba[ext=m4a]/"
    "bv*[height<=720]+ba/"
    "b[height<=720]"
)
CACHE_TTL_SECONDS = 300.0
USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) "
    "Chrome/131.0.0.0 Safari/537.36"
)

logger = logging.getLogger("biritbox")
logging.basicConfig(level=logging.INFO)

_resolve_cache: dict[str, tuple[float, "ResolveResponse"]] = {}
_egress_cache: tuple[float, str | None] = (0.0, None)


class ResolveResponse(BaseModel):
    video_id: str
    title: str
    duration: int | None
    video_url: str
    audio_url: str | None
    video_mime: str | None
    audio_mime: str | None
    video_format_id: str | None = None
    audio_format_id: str | None = None
    video_bytes: int | None = None
    audio_bytes: int | None = None


def make_token(target: str) -> str:
    return hmac.new(
        MEDIA_SECRET.encode("utf-8"),
        target.encode("utf-8"),
        hashlib.sha256,
    ).hexdigest()


def verify_token(target: str, token: str) -> None:
    if not hmac.compare_digest(make_token(target), token):
        raise HTTPException(status_code=403, detail="Invalid media token")


def clean_error(error: BaseException) -> str:
    text = re.sub(r"\x1b\[[0-9;]*m", "", str(error))
    return text.strip()[:800] or error.__class__.__name__


def extract(video_id: str, client: str | None = None) -> dict[str, Any]:
    url = f"https://www.youtube.com/watch?v={video_id}"
    options: dict[str, Any] = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "noplaylist": True,
        "format": FORMAT,
        "socket_timeout": 20,
        "retries": 2,
        "extractor_retries": 2,
        "noprogress": True,
        # Same as --force-ipv4; Render has no working IPv6 route.
        "source_address": "0.0.0.0",
    }
    if client and client != "default":
        options["extractor_args"] = {"youtube": {"player_client": [client]}}
    with YoutubeDL(options) as ydl:
        return ydl.extract_info(url, download=False)


def proxied(target: str) -> str:
    return f"/api/media?url={quote(target, safe='')}&token={make_token(target)}"


def pick_streams(info: dict[str, Any]) -> tuple[dict[str, Any], dict[str, Any] | None]:
    requested = info.get("requested_formats") or []
    video = next((item for item in requested if item.get("vcodec") != "none"), None)
    audio = next((item for item in requested if item.get("acodec") != "none"), None)

    if video is None:
        if not info.get("url"):
            raise HTTPException(status_code=422, detail="No playable video found")
        video = info
        audio = None
    return video, audio


def mime_for(stream: dict[str, Any] | None, default_prefix: str) -> str | None:
    if not stream:
        return None
    if stream.get("mime_type"):
        return stream["mime_type"]
    ext = stream.get("ext") or ""
    if default_prefix == "audio":
        return {
            "m4a": "audio/mp4",
            "mp4": "audio/mp4",
            "webm": "audio/webm",
            "opus": "audio/opus",
        }.get(ext, f"audio/{ext}")
    return f"video/{ext}"


async def egress_ip(request: Request) -> str | None:
    global _egress_cache
    now = time.monotonic()
    if now - _egress_cache[0] < 60 and _egress_cache[1]:
        return _egress_cache[1]

    client: httpx.AsyncClient = request.app.state.http
    try:
        response = await client.get(
            "https://api.ipify.org?format=json",
            timeout=httpx.Timeout(8.0, connect=5.0),
        )
        response.raise_for_status()
        ip = response.json().get("ip")
    except Exception as error:  # noqa: BLE001 - diagnostic endpoint
        logger.warning("egress IP lookup failed: %s", error)
        ip = None

    _egress_cache = (now, ip)
    return ip


@asynccontextmanager
async def lifespan(_: FastAPI):
    async with httpx.AsyncClient(
        timeout=httpx.Timeout(30.0, connect=15.0),
        follow_redirects=True,
    ) as client:
        app.state.http = client
        yield


app = FastAPI(title="BiritBox cloud playback test", lifespan=lifespan)


@app.get("/health")
async def health() -> dict[str, str]:
    return {"status": "ok"}


@app.get("/api/resolve/{video_id}", response_model=ResolveResponse)
async def resolve(video_id: str) -> ResolveResponse:
    if not (len(video_id) == 11 and all(c.isalnum() or c in "-_" for c in video_id)):
        raise HTTPException(status_code=400, detail="Invalid video ID")

    cached = _resolve_cache.get(video_id)
    if cached and time.monotonic() - cached[0] < CACHE_TTL_SECONDS:
        return cached[1]

    import anyio

    started = time.perf_counter()
    try:
        info = await anyio.to_thread.run_sync(extract, video_id)
    except Exception as error:  # noqa: BLE001 - surface the real YouTube error
        logger.exception("extraction failed for %s", video_id)
        raise HTTPException(
            status_code=502,
            detail=f"YouTube extraction failed: {clean_error(error)}",
        ) from error

    video, audio = pick_streams(info)
    video_url = video.get("url")
    if not video_url:
        raise HTTPException(status_code=422, detail="Video URL missing")

    audio_url = audio.get("url") if audio else None
    elapsed = int((time.perf_counter() - started) * 1000)
    logger.info(
        "resolved %s in %sms video=%s audio=%s title=%s",
        video_id,
        elapsed,
        video.get("format_id"),
        audio.get("format_id") if audio else None,
        info.get("title"),
    )

    response = ResolveResponse(
        video_id=video_id,
        title=info.get("title") or "(unknown)",
        duration=info.get("duration"),
        video_url=proxied(video_url),
        audio_url=proxied(audio_url) if audio_url else None,
        video_mime=mime_for(video, "video"),
        audio_mime=mime_for(audio, "audio"),
        video_format_id=video.get("format_id"),
        audio_format_id=audio.get("format_id") if audio else None,
        video_bytes=video.get("filesize") or video.get("filesize_approx"),
        audio_bytes=(audio.get("filesize") or audio.get("filesize_approx")) if audio else None,
    )
    _resolve_cache[video_id] = (time.monotonic(), response)
    return response


@app.get("/api/diag")
async def diag(
    request: Request,
    video_id: str = "9Lxm0iSnKNc",
    client: str | None = None,
) -> dict[str, Any]:
    if not (len(video_id) == 11 and all(c.isalnum() or c in "-_" for c in video_id)):
        raise HTTPException(status_code=400, detail="Invalid video ID")

    import anyio

    started = time.perf_counter()
    result: dict[str, Any] = {
        "yt_dlp": yt_dlp.version.__version__,
        "egress_ip": await egress_ip(request),
        "video_id": video_id,
        "client": client or "default",
        "extract_ok": False,
        "extract_ms": None,
        "title": None,
        "duration": None,
        "error": None,
        "selected": [],
        "formats_count": None,
    }

    try:
        info = await anyio.to_thread.run_sync(extract, video_id, client)
    except Exception as error:  # noqa: BLE001 - diagnostics report the error
        result["extract_ms"] = int((time.perf_counter() - started) * 1000)
        result["error"] = clean_error(error)
        return result

    video, audio = pick_streams(info)
    result.update(
        {
            "extract_ok": True,
            "extract_ms": int((time.perf_counter() - started) * 1000),
            "title": info.get("title"),
            "duration": info.get("duration"),
            "formats_count": len(info.get("formats") or []),
        }
    )
    for role, stream in (("video", video), ("audio", audio)):
        if not stream:
            continue
        result["selected"].append(
            {
                "role": role,
                "format_id": stream.get("format_id"),
                "protocol": stream.get("protocol"),
                "ext": stream.get("ext"),
                "height": stream.get("height"),
                "vcodec": stream.get("vcodec"),
                "acodec": stream.get("acodec"),
                "bytes": stream.get("filesize") or stream.get("filesize_approx"),
            }
        )
    return result


@app.get("/api/search")
async def search(q: str, limit: int = 10) -> dict[str, Any]:
    query = q.strip()
    if not query:
        raise HTTPException(status_code=400, detail="Empty query")
    if not 1 <= limit <= 20:
        raise HTTPException(status_code=400, detail="limit must be 1-20")

    import anyio

    def run() -> list[dict[str, Any]]:
        options: dict[str, Any] = {
            "quiet": True,
            "no_warnings": True,
            "skip_download": True,
            "noplaylist": True,
            "extract_flat": "in_playlist",
            "socket_timeout": 20,
            "retries": 2,
            "source_address": "0.0.0.0",
        }
        with YoutubeDL(options) as ydl:
            info = ydl.extract_info(f"ytsearch{limit}:{query}", download=False)
        return info.get("entries") or []

    entries = await anyio.to_thread.run_sync(run)
    return {
        "query": query,
        "results": [
            {
                "id": entry.get("id"),
                "title": entry.get("title"),
                "duration": entry.get("duration"),
                "channel": entry.get("channel") or entry.get("uploader"),
            }
            for entry in entries
        ],
    }


@app.get("/api/media")
async def media(
    request: Request,
    url: str = Query(...),
    token: str = Query(...),
) -> StreamingResponse:
    verify_token(url, token)

    headers: dict[str, str] = {
        "User-Agent": USER_AGENT,
        "Accept": "*/*",
    }
    range_header = request.headers.get("range")
    if range_header:
        headers["Range"] = range_header

    client: httpx.AsyncClient = request.app.state.http
    upstream = await client.send(
        client.build_request("GET", url, headers=headers),
        stream=True,
    )

    response_headers = {
        "Accept-Ranges": upstream.headers.get("accept-ranges", "bytes"),
        "Content-Type": upstream.headers.get("content-type", "application/octet-stream"),
        "Cache-Control": "no-store",
        "Access-Control-Allow-Origin": "*",
    }
    if upstream.headers.get("content-range"):
        response_headers["Content-Range"] = upstream.headers["content-range"]
    if upstream.headers.get("content-length"):
        response_headers["Content-Length"] = upstream.headers["content-length"]

    return StreamingResponse(
        upstream.aiter_raw(),
        status_code=upstream.status_code,
        headers=response_headers,
        background=BackgroundTask(upstream.aclose),
    )


@app.get("/")
async def spike_page() -> FileResponse:
    return FileResponse(STATIC_DIR / "spike.html")
