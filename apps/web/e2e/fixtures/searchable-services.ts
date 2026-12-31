import { expect, type Page } from "@playwright/test";
import { createServer } from "node:http";
import type { AddressInfo } from "node:net";
import type { Schema } from "../../src/shared/schema";
import { uniqueLoopbackHost } from "./loopback";

export const ARTIST = "Cedar Arcade";
const song = (id: string, title: string, artist = ARTIST) => ({
  id,
  title,
  artist,
  duration_ms: 184_000,
  artists: [{ name: artist, role: "main" }],
});
const CATALOG = [
  song("catalog/paper-boats", "Paper Boats"),
  song("catalog/salt-glass", "Salt Glass"),
  song("catalog/low-water", "Low Water"),
  song("catalog/iron-orchard", "Iron Orchard"),
];
export const OWNED = CATALOG.map((track) => track.title);
export const LIKED = "Salt Glass";
const MUSIC = {
  name: "Harbour Music",
  tracks: [
    ...CATALOG,
    song("catalog/morning-ferry", "Morning Ferry"),
    song("catalog/stone-pier", "Stone Pier"),
  ],
};
const VIDEO = {
  name: "Lantern Video",
  tracks: [
    song(
      "video/paper-boats",
      `${ARTIST} - Paper Boats (Official Video)`,
      "Channel: Cedar Arcade TV",
    ),
    song("video/morning-ferry", "Morning Ferry (Official Audio)"),
    song("video/morning-ferry-live", "Morning Ferry (Live)"),
    song("video/night-crossing", "Night Crossing"),
  ],
};

async function serve({ name, tracks }: typeof MUSIC) {
  const queries: string[] = [];
  const server = createServer(async (request, response) => {
    let body = "";
    for await (const chunk of request) body += chunk;
    const sent = body ? JSON.parse(body) : {};
    const track = tracks.find((item) => item.id === sent.recording_id);
    const path = new URL(request.url!, "http://service.invalid").pathname;
    if (path === "/service/v1/search") queries.push(sent.query);
    const replies: Record<string, unknown> = {
      "/service/v1/manifest": {
        id: `org.hito.${name.toLowerCase().replace(" ", "-")}`,
        name,
        protocol_version: 1,
        capabilities: ["search", "sources"],
      },
      "/service/v1/search": { items: tracks, next_cursor: null },
      "/service/v1/recordings/detail": track,
      "/service/v1/sources": track && {
        items: [{ id: `${track.id}/audio`, label: "Owned audio", ready: true }],
      },
    };
    const reply = replies[path];
    if (!reply) {
      response.writeHead(404).end();
      return;
    }
    response
      .writeHead(200, { "content-type": "application/json" })
      .end(JSON.stringify(reply));
  });
  const host = uniqueLoopbackHost();
  await new Promise<void>((resolve) => server.listen(0, host, resolve));
  return {
    name,
    queries,
    address: `http://${host}:${(server.address() as AddressInfo).port}/service/`,
    close: () =>
      new Promise<void>((resolve) => {
        server.close(() => resolve());
        server.closeAllConnections();
      }),
  };
}

export async function connectSearchableServices(page: Page, baseURL: string) {
  const headers = { "x-hito-request": "1", origin: new URL(baseURL).origin };
  const running = [await serve(MUSIC), await serve(VIDEO)];
  const connections: Schema<"PluginInstallation">[] = [];
  const close = async () => {
    for (const connection of connections)
      await page.request.delete(`/api/v1/plugins/${connection.id}`, {
        headers,
        data: { revision: connection.revision },
      });
    for (const service of running) await service.close();
  };
  const post = async (path: string, data: unknown) => {
    const response = await page.request.post(path, { headers, data });
    expect(response.ok(), path).toBe(true);
    return response.json();
  };
  try {
    for (const service of running) {
      const offer: Schema<"PluginService"> = await post(
        "/api/v1/plugins/services",
        { name: service.name, base_url: service.address },
      );
      connections.push(
        await post("/api/v1/plugins", {
          service_id: offer.id,
          service_revision: offer.revision,
          bearer_token: null,
        }),
      );
    }
    for (const track of CATALOG) {
      const saved: Schema<"Recording"> = await post(
        `/api/v1/plugins/${connections[0].id}/recordings`,
        {
          installation_revision: connections[0].revision,
          provider_recording_id: track.id,
        },
      );
      if (saved.title === LIKED && !saved.liked)
        await post("/api/v1/sync", {
          device_id: "searchable-services",
          operations: [
            {
              id: crypto.randomUUID(),
              action: {
                kind: "like_set",
                recording_id: saved.id,
                liked: true,
              },
            },
          ],
        });
    }
  } catch (error) {
    await close();
    throw error;
  }
  return { music: running[0], video: running[1], close };
}
