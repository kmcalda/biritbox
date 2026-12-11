import { Innertube, Platform } from "youtubei.js/web";
import { MediaPlayer } from "dashjs";

const status = document.getElementById("status")!;
const details = document.getElementById("details")!;
const video = document.getElementById("player") as HTMLVideoElement;

const PROXY = "http://127.0.0.1:8787/proxy?url=";

const proxiedFetch: typeof fetch = async (input, init) => {
  const request = input instanceof Request ? input : null;
  const url = request ? request.url : input.toString();
  const method = init?.method ?? request?.method ?? "GET";
  const headers = new Headers(init?.headers ?? request?.headers);
  const body =
    method === "GET" || method === "HEAD"
      ? undefined
      : init?.body ?? (request ? await request.arrayBuffer() : undefined);

  return fetch(PROXY + encodeURIComponent(url), {
    method,
    headers,
    body,
    signal: init?.signal ?? request?.signal,
    redirect: "follow",
  });
};

async function main() {
  try {
    Platform.shim.eval = async (data: { output: string }) => new Function(data.output)();

    status.textContent = "Creating InnerTube session through local proxy…";
    const youtube = await Innertube.create({
      retrieve_player: true,
      fetch: proxiedFetch,
    });

    status.textContent = "Resolving karaoke video…";
    const info = await youtube.getInfo("9Lxm0iSnKNc");
    const title = info.basic_info.title ?? "(unknown)";

    status.textContent = "Building DASH manifest…";
    const manifest = await info.toDash({
      url_transformer: (url: URL) => new URL(PROXY + encodeURIComponent(url.toString())),
    });
    const dataUri = "data:application/dash+xml;base64," + btoa(manifest);

    details.textContent = [
      `title: ${title}`,
      `manifest bytes: ${manifest.length}`,
      `adaptive video formats: ${info.streaming_data?.adaptive_formats.filter((format) => format.has_video).length ?? 0}`,
      `adaptive audio formats: ${info.streaming_data?.adaptive_formats.filter((format) => format.has_audio).length ?? 0}`,
    ].join("\n");

    status.textContent = "Starting DASH playback…";
    const player = MediaPlayer().create();
    player.initialize(video, dataUri, true);

    video.addEventListener("error", () => {
      status.textContent = `Video error: ${video.error?.message ?? "unknown"}`;
    });
    video.addEventListener("playing", () => {
      status.textContent = "Playing";
    });

    await video.play().catch((error) => {
      status.textContent = `Autoplay blocked: ${error instanceof Error ? error.message : String(error)}`;
    });
  } catch (error) {
    status.textContent = `Failed: ${error instanceof Error ? error.message : String(error)}`;
    details.textContent = error instanceof Error ? (error.stack ?? "") : "";
    console.error(error);
  }
}

main();
