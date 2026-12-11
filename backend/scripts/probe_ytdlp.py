import json
import sys

import yt_dlp


def main(video_id: str) -> None:
    url = f"https://www.youtube.com/watch?v={video_id}"
    options = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "noplaylist": True,
        "format": "b[height<=720]/b/bv*[height<=720]+ba/bv*+ba",
    }
    with yt_dlp.YoutubeDL(options) as ydl:
        info = ydl.extract_info(url, download=False)

    print("title:", info.get("title"))
    requested = info.get("requested_formats") or []
    print("requested_formats:", len(requested))
    for fmt in requested:
        print("selected:", fmt.get("format_id"), fmt.get("protocol"), fmt.get("ext"), fmt.get("height"), fmt.get("acodec"), fmt.get("vcodec"), "url=", bool(fmt.get("url")))
    formats = info.get("formats") or []
    for fmt in formats:
        protocol = fmt.get("protocol") or ""
        format_id = fmt.get("format_id") or ""
        if protocol.startswith("m3u8") or format_id in {"18", "22"} or fmt.get("acodec") != "none":
            print(
                "format:", format_id, protocol, fmt.get("ext"), fmt.get("height"),
                "a=", fmt.get("acodec"), "v=", fmt.get("vcodec"),
                "url=", bool(fmt.get("url")), "ext", fmt.get("ext"),
            )


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "9Lxm0iSnKNc")
