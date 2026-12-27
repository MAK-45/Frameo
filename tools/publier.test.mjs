import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { beforeEach, test } from "node:test";
import { prepare } from "./publier.mjs";

let root;
let output;

/** Un vrai dépôt Git, dans un dossier temporaire, avec un APK « compilé ». */
beforeEach(() => {
  root = fs.mkdtempSync(path.join(os.tmpdir(), "cadre-"));
  output = path.join(root, "publication");
  git("init", "-q");
  compile(179_844_552); // 28 décembre 2026, 9 h 12 à Paris
});

const git = (...words) => execFileSync("git", ["-c", "user.name=Essai", "-c", "user.email=essai@example.com", ...words], { cwd: root, stdio: "pipe" });
const read = (name) => fs.readFileSync(path.join(output, name), "utf8");

function commit(subject, file = "app/src/main/kotlin/Cadre.kt") {
  fs.mkdirSync(path.dirname(path.join(root, file)), { recursive: true });
  fs.appendFileSync(path.join(root, file), `${subject}\n`);
  git("add", file);
  git("commit", "-q", "-m", subject);
}

function compile(versionCode) {
  const build = path.join(root, "app/build/outputs/apk/release");
  fs.mkdirSync(build, { recursive: true });
  fs.writeFileSync(path.join(build, "app-release.apk"), "un APK");
  fs.writeFileSync(path.join(build, "output-metadata.json"), JSON.stringify({ elements: [{ versionCode, outputFile: "app-release.apk" }] }));
}

test("la première version décrit les derniers commits, et porte la date du dernier", () => {
  for (let i = 1; i <= 14; i++) commit(`Changement ${i}`);
  prepare(root, output);
  const version = JSON.parse(read("version.json"));
  assert.equal(version.code, 179_844_552);
  assert.equal(version.title, "Version du 28 décembre 2026 à 09:12");
  assert.equal(version.size, 6);
  assert.deepEqual(version.changes, Array.from({ length: 10 }, (_, i) => `Changement ${14 - i}`));
  assert.equal(read("cadre.apk"), "un APK");
  assert.match(read("notes.md"), /^- Changement 14\n- Changement 13\n/);
});

test("les suivantes ne disent que ce qui a changé depuis, sans les fusions", () => {
  commit("Montre les trains");
  git("tag", "v179844000");
  git("tag", "essai"); // une étiquette sans rapport ne compte pas
  const main = execFileSync("git", ["branch", "--show-current"], { cwd: root, encoding: "utf8" }).trim();
  git("switch", "-q", "-c", "idee");
  commit("Corrige la météo");
  git("switch", "-q", main);
  git("merge", "-q", "--no-ff", "-m", "Merge branch 'idee'", "idee");
  assert.deepEqual(prepare(root, output).changes, ["Corrige la météo"]);

  git("tag", "v179844552"); // compilation relancée pour une version déjà publiée
  assert.deepEqual(prepare(root, output).changes, ["Corrige la météo"]);
});

test("la documentation, les outils et les tests ne font pas une nouvelle version", () => {
  commit("Montre les trains");
  git("tag", "v179844000");
  for (const file of ["README.md", "docs/installation.md", "tools/cadre.mjs", "app/src/test/kotlin/AppTest.kt", ".github/workflows/build.yml"]) commit(file, file);
  assert.deepEqual(prepare(root, output).changes, []);
  commit("Accélère l'horloge", "gradle/libs.versions.toml");
  assert.deepEqual(prepare(root, output).changes, ["Accélère l'horloge"], "et la suivante n'en parle pas");
});

test("une longue liste est abrégée", () => {
  commit("Départ");
  git("tag", "v179844000");
  for (let i = 1; i <= 13; i++) commit(`Changement ${i}`);
  const { changes } = prepare(root, output);
  assert.equal(changes.length, 11);
  assert.equal(changes.at(-1), "et 3 autres changements");
});

test("une version sans date n'est jamais publiée : aucun cadre ne la croirait plus récente", () => {
  commit("Départ");
  compile(1);
  assert.throws(() => prepare(root, output), /hors d'un dépôt Git/);
});
