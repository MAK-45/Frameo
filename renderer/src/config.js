import fs from "node:fs";

const DEFAULTS = { width: 1280, height: 800, fps: 15, quality: 75 };
const LIMITS = { width: [160, 1920], height: [160, 1920], fps: [1, 30], quality: [30, 95] };

/**
 * Lit la liste des scènes. Seules ces pages peuvent être affichées : le serveur n'ouvre jamais une adresse
 * demandée par un client. Une faute dans le fichier arrête le démarrage avec un message clair.
 */
export function loadScenes(file) {
  const scenes = new Map();
  for (const [name, raw] of Object.entries(JSON.parse(fs.readFileSync(file, "utf8")))) {
    if (!/^[a-z0-9-]+$/.test(name)) throw new Error(`Scène « ${name} » : le nom n'accepte que a-z, 0-9 et -`);
    scenes.set(name, { name, ...DEFAULTS, ...check(name, raw) });
  }
  return scenes;
}

function check(name, raw) {
  const { url, ...options } = raw;
  if (typeof url !== "string" || !/^(https?:\/\/|\/scenes\/)/.test(url)) {
    throw new Error(`Scène « ${name} » : « url » doit commencer par http://, https:// ou /scenes/`);
  }
  for (const [key, value] of Object.entries(options)) {
    const limits = LIMITS[key];
    if (!limits) throw new Error(`Scène « ${name} » : réglage inconnu « ${key} »`);
    if (!Number.isInteger(value) || value < limits[0] || value > limits[1]) {
      throw new Error(`Scène « ${name} » : « ${key} » doit être un entier entre ${limits[0]} et ${limits[1]}`);
    }
  }
  return raw;
}
