#!/usr/bin/env node
/*
 * Expose the emulator's Ktor server to the LAN for phone testing.
 *
 * Usage:
 *   1. adb forward tcp:8080 tcp:8080
 *   2. node scripts/lan-proxy.mjs 8081 8080
 *   3. Start the TV app with:
 *      adb shell am start -n com.biritbox.tv/.MainActivity \
 *        --es publicBaseUrl http://<PC-LAN-IP>:8081
 *
 * This is a TCP proxy, so HTTP and WebSocket traffic both pass through.
 */
import net from "node:net";
import os from "node:os";

const listenPort = Number(process.argv[2] ?? 8081);
const targetPort = Number(process.argv[3] ?? 8080);
const targetHost = "127.0.0.1";

function lanAddresses() {
  const result = [];
  for (const [name, addresses] of Object.entries(os.networkInterfaces())) {
    for (const address of addresses ?? []) {
      if (address.family === "IPv4" && !address.internal) {
        result.push(`${name}: ${address.address}`);
      }
    }
  }
  return result;
}

const server = net.createServer((client) => {
  client.setNoDelay(true);
  const upstream = net.connect(targetPort, targetHost);
  upstream.setNoDelay(true);

  const close = () => {
    client.destroy();
    upstream.destroy();
  };

  client.on("error", close);
  upstream.on("error", close);
  client.on("close", () => upstream.destroy());
  upstream.on("close", () => client.destroy());

  client.pipe(upstream);
  upstream.pipe(client);
});

server.on("error", (error) => {
  console.error(`Proxy failed: ${error.message}`);
  process.exitCode = 1;
});

server.listen(listenPort, "0.0.0.0", () => {
  console.log(`BiritBox LAN proxy: 0.0.0.0:${listenPort} -> ${targetHost}:${targetPort}`);
  for (const address of lanAddresses()) {
    console.log(`  http://${address.split(": ")[1]}:${listenPort}/join/<ROOM-CODE>  (${address.split(": ")[0]})`);
  }
  console.log("Set publicBaseUrl to http://<PC-LAN-IP>:" + listenPort);
});
