import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { test } from "node:test";
import { loadScenes } from "../src/config.js";

function load(content) {
  const file = path.join(fs.mkdtempSync(path.join(os.tmpdir(), "scenes-")), "scenes.json");
  fs.writeFileSync(file, JSON.stringify(content));
  return loadScenes(file);
}

test("les scènes livrées avec le projet sont valides", () => {
  assert.ok(loadScenes(new URL("../scenes.json", import.meta.url)).has("horloge-3d"));
});

test("les valeurs par défaut correspondent à l'écran du cadre", () => {
  const scene = load({ meteo: { url: "http://nas:3000", fps: 5 } }).get("meteo");
  assert.deepEqual(scene, { name: "meteo", url: "http://nas:3000", width: 1280, height: 800, fps: 5, quality: 75 });
});

test("une faute est expliquée au démarrage", () => {
  assert.throws(() => load({ "../x": { url: "http://a" } }), /le nom n'accepte que/);
  assert.throws(() => load({ x: { url: "file:///etc/passwd" } }), /doit commencer par/);
  assert.throws(() => load({ x: { url: "http://a", fsp: 10 } }), /réglage inconnu « fsp »/);
  assert.throws(() => load({ x: { url: "http://a", fps: 200 } }), /entre 1 et 30/);
});
