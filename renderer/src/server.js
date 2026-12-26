import fs from "node:fs";
import http from "node:http";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { Stream } from "./stream.js";

const ROOT = fileURLToPath(new URL("..", import.meta.url));

/** Dossiers servis tels quels, pour les scènes écrites ici. */
const FOLDERS = {
  scenes: path.join(ROOT, "scenes"),
  three: path.join(ROOT, "node_modules", "three"),
};

const TYPES = {
  ".html": "text/html; charset=utf-8", ".js": "text/javascript; charset=utf-8", ".css": "text/css; charset=utf-8",
  ".json": "application/json", ".svg": "image/svg+xml", ".png": "image/png", ".jpg": "image/jpeg", ".webp": "image/webp",
  ".woff2": "font/woff2", ".glb": "model/gltf-binary", ".hdr": "application/octet-stream", ".wasm": "application/wasm",
};

/**
 * - `/flux/<scène>` : images en continu, l'adresse à donner au cadre ;
 * - `/image/<scène>.jpg` : une seule image ;
 * - `/scenes/…` : les pages elles-mêmes, pour les mettre au point dans un navigateur ;
 * - `/` : la liste.
 */
export function createServer(scenes, browser, streamOptions) {
  const streams = new Map();
  const server = http.createServer((request, response) => {
    answer(request, response).catch((error) => {
      if (response.headersSent) return response.destroy();
      console.error(error.message);
      text(response, 502, error.message);
    });
  });

  async function answer(request, response) {
    if (request.method !== "GET") return text(response, 405, "Lecture seule");
    const parts = decodeURI(new URL(request.url, "http://x").pathname).split("/").slice(1);
    const [area, name] = parts;
    if (area === "") return page(response, scenes);
    if (area === "flux" && scenes.has(name)) return streamOf(name).watch(response);
    if (area === "image" && scenes.has(name?.replace(/\.jpg$/, ""))) {
      const jpeg = await streamOf(name.replace(/\.jpg$/, "")).image();
      response.writeHead(200, { "Content-Type": "image/jpeg", "Content-Length": jpeg.length, "Cache-Control": "no-store" });
      return response.end(jpeg);
    }
    if (Object.hasOwn(FOLDERS, area)) return file(response, FOLDERS[area], parts.slice(1));
    return text(response, 404, "Rien à cette adresse");
  }

  function streamOf(name) {
    if (!streams.has(name)) {
      const scene = scenes.get(name);
      streams.set(name, new Stream((onImage, onEnd) => {
        const url = new URL(scene.url, `http://127.0.0.1:${server.address().port}`).href;
        return browser.open(scene, url, onImage, onEnd);
      }, streamOptions));
    }
    return streams.get(name);
  }

  server.on("close", () => streams.forEach((stream) => stream.close()));
  return server;
}

function file(response, folder, parts) {
  const wanted = path.join(folder, ...parts);
  const target = wanted.endsWith(path.sep) || parts.at(-1) === "" ? path.join(wanted, "index.html") : wanted;
  const type = TYPES[path.extname(target)];
  if (!target.startsWith(folder + path.sep) || !type) return text(response, 404, "Fichier inconnu");
  const stream = fs.createReadStream(target);
  stream.on("error", () => text(response, 404, "Fichier inconnu"));
  stream.on("open", () => {
    response.writeHead(200, { "Content-Type": type, "Cache-Control": "no-cache" });
    stream.pipe(response);
  });
}

function text(response, status, message) {
  response.writeHead(status, { "Content-Type": "text/plain; charset=utf-8" });
  response.end(message);
}

function page(response, scenes) {
  const items = [...scenes.values()].map(({ name, width, height, fps }) => `
    <li><a href="/flux/${name}"><img src="/image/${name}.jpg" alt="" width="${width}" height="${height}">${name}</a>
    <p>${width} × ${height}, ${fps} images/s au plus. Adresse pour le cadre : <code>/flux/${name}</code></p></li>`);
  response.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
  response.end(`<!doctype html><html lang="fr"><meta charset="utf-8">
    <meta name="viewport" content="width=device-width"><title>Scènes du cadre</title>
    <style>
      body { max-width: 760px; margin: 32px auto; padding: 0 16px; background: #0e1116; color: #f2f4f7; font: 17px/1.5 system-ui; }
      ul { padding: 0; list-style: none; } a { color: #ffb454; font-size: 20px; } p { color: #9aa4b2; }
      img { display: block; width: 100%; height: auto; border-radius: 8px; background: #000; margin-bottom: 10px; }
    </style>
    <h1>Scènes du cadre</h1><ul>${items.join("")}</ul></html>`);
}
