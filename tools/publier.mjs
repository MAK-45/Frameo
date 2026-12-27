#!/usr/bin/env node
// Prépare ce que GitHub publie à chaque changement de main : l'APK, et version.json que les cadres consultent.
// Lancé par .github/workflows/build.yml, après la compilation : node tools/publier.mjs <dossier>

import { execFileSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const ROOT = fileURLToPath(new URL("..", import.meta.url));
const MAX_CHANGES = 10;

/** Ce qui ne change rien à l'appli. Tout autre fichier compte : mieux vaut une version de trop qu'une version oubliée. */
const ELSEWHERE = ["docs", "tools", "renderer", ".claude", ".github", "*.md", "*/src/test/*"];

/**
 * `root` : le projet, déjà compilé. `output` : le dossier où écrire. Sans aucun changement dans la liste, il n'y a rien à
 * publier : les cadres redémarreraient pour rien.
 */
export function prepare(root, output) {
  const build = path.join(root, "app/build/outputs/apk/release");
  // Le numéro vient de l'APK lui-même. Recalculé ici, il pourrait différer, et les cadres réinstalleraient sans fin la même version.
  const [{ versionCode: code, outputFile }] = JSON.parse(fs.readFileSync(path.join(build, "output-metadata.json"), "utf8")).elements;
  if (code === 1) throw new Error("Version sans date : l'appli a été compilée hors d'un dépôt Git.");
  const apk = path.join(build, outputFile);
  const changes = changesSinceLastVersion((...words) => execFileSync("git", words, { cwd: root, encoding: "utf8", stdio: "pipe" }));
  const version = { code, title: titleOf(code), size: fs.statSync(apk).size, changes };
  fs.mkdirSync(output, { recursive: true });
  fs.copyFileSync(apk, path.join(output, "cadre.apk"));
  fs.writeFileSync(path.join(output, "version.json"), JSON.stringify(version, null, 2));
  fs.writeFileSync(path.join(output, "notes.md"), changes.map((change) => `- ${change}\n`).join(""));
  return version;
}

/** Une version porte la date de son dernier commit : son numéro est cette heure, en dizaines de secondes depuis 1970. */
function titleOf(code) {
  const text = (options) => new Intl.DateTimeFormat("fr-FR", { timeZone: "Europe/Paris", ...options }).format(new Date(code * 10_000));
  const day = text({ day: "numeric", month: "long", year: "numeric" }).replace(/^1 /, "1er ");
  return `Version du ${day} à ${text({ hour: "2-digit", minute: "2-digit" })}`;
}

/** Les titres des commits qui ont changé l'appli depuis la version précédente, du plus récent au plus ancien. */
function changesSinceLastVersion(git) {
  let range = ["-n", String(MAX_CHANGES)]; // toute première version : les derniers commits, pas les cent d'avant
  try {
    range = [`${git("describe", "--tags", "--abbrev=0", "--match", "v[0-9]*", "HEAD^").trim()}..HEAD`];
  } catch {
    // Aucune étiquette.
  }
  const files = [".", ...ELSEWHERE.map((name) => `:(exclude)${name}`)];
  const subjects = git("log", "--no-merges", "--format=%s", ...range, "--", ...files).split("\n").filter(Boolean);
  const others = subjects.length - MAX_CHANGES;
  return others > 0 ? [...subjects.slice(0, MAX_CHANGES), others === 1 ? "et un autre changement" : `et ${others} autres changements`] : subjects;
}

if (process.argv[1] && import.meta.url === pathToFileURL(fs.realpathSync(process.argv[1])).href) {
  const { title, code, changes } = prepare(ROOT, path.resolve(process.argv[2] ?? "publication"));
  console.log(`${title} (${code})\n${changes.map((change) => `- ${change}`).join("\n")}`);
}
