// Après chaque modification de fichier : signale tout de suite une erreur de syntaxe JavaScript ou JSON,
// au lieu de la découvrir plus tard dans la page du téléphone. Le code 2 renvoie le message à Claude.
import { spawnSync } from "node:child_process";
import fs from "node:fs";

const file = JSON.parse(fs.readFileSync(0, "utf8")).tool_input?.file_path ?? "";

function problem() {
  if (/\.m?js$/.test(file)) return spawnSync(process.execPath, ["--check", file], { encoding: "utf8" }).stderr;
  if (/\.(json|webmanifest)$/.test(file)) {
    try {
      JSON.parse(fs.readFileSync(file, "utf8"));
    } catch (error) {
      return error.message;
    }
  }
  return "";
}

const message = fs.existsSync(file) ? problem() : "";
if (message) {
  console.error(`Erreur de syntaxe dans ${file} :\n${message}`);
  process.exit(2);
}
