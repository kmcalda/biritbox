import http from "node:http";
import { Readable } from "node:stream";

const PORT = Number(process.env.PROXY_PORT ?? 8787);
const TARGET_PARAM = "/proxy?url=";

function copyHeaders(source, extra = {}) {
  const headers = new Headers();
  for (const [name, value] of Object.entries(source)) {
    if (["host", "connection", "origin", "referer", "content-length", "accept-encoding"].includes(name.toLowerCase())) continue;
    if (Array.isArray(value)) value.forEach((item) => headers.append(name, item));
    else if (value != null) headers.set(name, String(value));
  }
  for (const [name, value] of Object.entries(extra)) headers.set(name, value);
  return headers;
}

const server = http.createServer(async (req, res) => {
  if (req.method === "OPTIONS") {
    res.writeHead(204, {
      "access-control-allow-origin": "*",
      "access-control-allow-methods": "GET,POST,HEAD,OPTIONS",
      "access-control-allow-headers": "*",
      "access-control-max-age": "86400",
    });
    res.end();
    return;
  }

  if (!req.url?.startsWith(TARGET_PARAM)) {
    res.writeHead(404, { "access-control-allow-origin": "*" });
    res.end("Not found");
    return;
  }

  const target = decodeURIComponent(req.url.slice(TARGET_PARAM.length));
  if (!/^https?:\/\//.test(target)) {
    res.writeHead(400, { "access-control-allow-origin": "*" });
    res.end("Invalid target");
    return;
  }

  try {
    let body;
    if (req.method !== "GET" && req.method !== "HEAD") {
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      body = Buffer.concat(chunks);
    }

    const upstream = await fetch(target, {
      method: req.method,
      headers: copyHeaders(req.headers),
      body,
      redirect: "follow",
    });

    const headers = {};
    upstream.headers.forEach((value, name) => {
      if (["content-encoding", "content-length", "transfer-encoding", "connection"].includes(name.toLowerCase())) return;
      headers[name] = value;
    });
    headers["access-control-allow-origin"] = "*";
    headers["access-control-expose-headers"] = "*";

    res.writeHead(upstream.status, headers);
    if (!upstream.body) {
      res.end();
      return;
    }
    Readable.fromWeb(upstream.body).pipe(res);
  } catch (error) {
    res.writeHead(502, {
      "access-control-allow-origin": "*",
      "content-type": "text/plain",
    });
    res.end(error instanceof Error ? error.stack ?? error.message : String(error));
  }
});

server.listen(PORT, "127.0.0.1", () => {
  console.log(`Metadata proxy listening on http://127.0.0.1:${PORT}`);
});
