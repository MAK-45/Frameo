import assert from "node:assert/strict";
import { once } from "node:events";
import http from "node:http";
import { after, before, test } from "node:test";
import { Browser } from "../src/browser.js";
import { loadScenes } from "../src/config.js";
import { createServer } from "../src/server.js";

const scenes = loadScenes(new URL("../scenes.json", import.meta.url));
scenes.set("en-panne", { ...scenes.get("horloge-3d"), name: "en-panne", url: "http://eteint/" });
const opened = [];
const fakeBrowser = {
  async open(scene, url, onImage) {
    if (url === "http://eteint/") throw new Error("page injoignable");
    opened.push(url);
    onImage(Buffer.from("image"));
    return () => {};
  },
};

let server;
before(async () => {
  server = createServer(scenes, fakeBrowser, { settleMs: 0, idleMs: 10 }).listen(0, "127.0.0.1");
  await once(server, "listening");
});
after(() => {
  server.close();
  server.closeAllConnections();
});

/** Requête brute : `fetch` nettoierait les « .. » avant de les envoyer. */
function get(path, method = "GET", target = server) {
  return new Promise((resolve, reject) => {
    http.request({ port: target.address().port, host: "127.0.0.1", path, method }, async (response) => {
      const chunks = [];
      for await (const chunk of response) chunks.push(chunk);
      resolve({ status: response.statusCode, type: response.headers["content-type"], body: Buffer.concat(chunks) });
    }).on("error", reject).end();
  });
}

test("la liste, les pages et three.js sont servis", async () => {
  assert.match(String((await get("/")).body), /horloge-3d/);
  assert.match(String((await get("/scenes/horloge-3d/")).body), /importmap/);
  assert.match((await get("/three/build/three.module.js")).type, /javascript/);
});

test("on ne peut ni sortir des dossiers ni écrire", async () => {
  for (const path of ["/scenes/../package.json", "/scenes/%2e%2e/package.json", "/three/../../scenes.json", "/scenes/x.js", "/flux/x", "/src/main.js"]) {
    assert.equal((await get(path)).status, 404, path);
  }
  assert.equal((await get("/", "POST")).status, 405);
});

test("seules les adresses du fichier scenes.json sont ouvertes", async () => {
  assert.equal(String((await get("/image/horloge-3d.jpg?url=http://ailleurs")).body), "image");
  assert.deepEqual(opened, [`http://127.0.0.1:${server.address().port}/scenes/horloge-3d/`]);
});

test("une page injoignable donne une erreur lisible, pas un flux vide", async () => {
  for (const path of ["/flux/en-panne", "/image/en-panne.jpg"]) {
    const { status, body } = await get(path);
    assert.deepEqual([status, String(body)], [502, "page injoignable"], path);
  }
});

test("l'horloge 3D s'affiche vraiment dans Chromium", async (t) => {
  const browser = new Browser();
  const real = createServer(scenes, browser).listen(0, "127.0.0.1");
  await once(real, "listening");
  t.after(async () => {
    real.close();
    real.closeAllConnections();
    await browser.close();
  });
  const { status, body } = await get("/image/horloge-3d.jpg", "GET", real);
  if (status === 502 && /Aucun navigateur/.test(body)) return t.skip("aucun navigateur sur cette machine");
  assert.equal(status, 200);
  assert.deepEqual(jpegSize(body), { width: 1280, height: 800 });
  assert.ok(body.length > 30_000, `l'image est vide (${body.length} octets)`);
});

function jpegSize(jpeg) {
  for (let i = 2; i < jpeg.length; i += 2 + jpeg.readUInt16BE(i + 2)) {
    if (jpeg[i + 1] >= 0xc0 && jpeg[i + 1] <= 0xc2) return { width: jpeg.readUInt16BE(i + 7), height: jpeg.readUInt16BE(i + 5) };
  }
  return null;
}
