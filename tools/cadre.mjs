#!/usr/bin/env node
// Outil d'installation du cadre, par câble USB et ADB. Aucun root, rien n'est modifié dans le système d'Android.
// Aide : node tools/cadre.mjs

import { execFileSync, spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { createInterface } from "node:readline/promises";
import { setTimeout as delay } from "node:timers/promises";
import { fileURLToPath, pathToFileURL } from "node:url";

const APP = "io.github.mak45.cadre";
const HOME = `${APP}/.MainActivity`;
const FRAMEO = "net.frameo.frame";
const OWNER = `${APP}/.system.OwnerReceiver`;
const DISOWN = `${APP}/.system.DisownReceiver`;
const ROOT = fileURLToPath(new URL("..", import.meta.url));

/** Android n'écrit l'état des applis sur le disque qu'après 10 s : couper le courant avant annulerait tout. */
const WRITE_DELAY_MS = 15_000;

const HELP = `Usage : node tools/cadre.mjs <commande>

  identifier          Version d'Android, processeur, mémoire, écran : le projet est-il possible ?
  installer [apk]     Installe l'appli et en fait l'écran d'accueil. Frameo reste en place.
  remplacer           Désactive l'appli Frameo, une fois que tout te convient. Réversible.
  automatiser         Laisse l'appli installer ses nouvelles versions sans te demander. Réversible.
  restaurer           Remet Frameo comme avant. Ajoute --desinstaller pour retirer aussi l'appli.

  capture [fichier]   Photo de l'écran du cadre.
  memoire             Mémoire utilisée par l'appli et mémoire libre.
  journal             Messages de l'appli en direct (Ctrl+C pour arrêter).

Plusieurs appareils branchés ? Ajoute --serie <numéro>, donné par « adb devices ».`;

/** Problème expliqué à l'utilisateur, sans trace technique. */
export class Problem extends Error {}

/**
 * Point d'entrée. `tools` permet aux tests de remplacer ADB, l'attente et les questions.
 * `tools.adb(arguments, {binary})` renvoie ce qu'ADB affiche, même en cas d'échec.
 */
export async function main(argv, tools) {
  const options = argv.filter((word) => word.startsWith("--"));
  const [command, argument] = argv.filter((word) => !word.startsWith("--"));
  const commands = {
    identifier: () => identify(tools),
    installer: () => install(tools, argument),
    remplacer: () => replaceFrameo(tools, options.includes("--oui")),
    automatiser: () => automate(tools, options.includes("--oui")),
    restaurer: () => restore(tools, options.includes("--desinstaller")),
    capture: () => capture(tools, argument),
    memoire: () => memory(tools),
    journal: () => follow(tools),
  };
  if (!Object.hasOwn(commands, command ?? "")) {
    tools.print(HELP);
    if (command) throw new Problem(`Commande inconnue : ${command}`);
    return;
  }
  checkConnection(tools);
  await commands[command]();
}

// ---------------------------------------------------------------- Connexion

function checkConnection({ adb }) {
  const devices = adb(["devices"]).split("\n").slice(1).map((line) => line.trim().split(/\s+/)).filter(([serial]) => serial && !serial.startsWith("*"));
  if (devices.length === 0) {
    throw new Problem(`Aucun cadre détecté. Vérifie dans l'ordre :
  1. sur le cadre, dans Frameo : Paramètres → À propos → Programme bêta, active-le, puis active « Accès ADB » ;
  2. le câble : beaucoup de câbles USB ne transportent que le courant, essaies-en un autre, côté PC en USB-A ;
  3. sous Windows : installe le pilote « Google USB Driver » (voir docs/installation.md).`);
  }
  if (devices.length > 1 && !process.env.ANDROID_SERIAL) {
    throw new Problem(`Plusieurs appareils branchés : ajoute --serie <numéro>.\n  ${devices.map((device) => device.join("  ")).join("\n  ")}`);
  }
  const state = devices.length === 1 ? devices[0][1] : devices.find(([serial]) => serial === process.env.ANDROID_SERIAL)?.[1];
  if (state === "device") return;
  if (state === "unauthorized") {
    throw new Problem(`Le cadre est branché mais n'a pas autorisé ce PC. Accepte la demande affichée sur le cadre.
Rien ne s'affiche ? Désactive puis réactive « Accès ADB » sur le cadre, et rebranche le câble.`);
  }
  throw new Problem(`Le cadre est branché mais ne répond pas (${state ?? "introuvable"}). Rebranche le câble, ou redémarre le cadre.`);
}

function read({ adb }) {
  const shell = (...words) => adb(["shell", ...words]).trim();
  const properties = new Map([...shell("getprop").matchAll(/^\[(.+?)\]: \[(.*)\]\s*$/gm)].map((match) => [match[1], match[2]]));
  return { shell, property: (name) => properties.get(name) || "?", api: Number(properties.get("ro.build.version.sdk")) };
}

// ---------------------------------------------------------------- Commandes

function identify(tools) {
  const { shell, property, api } = read(tools);
  const meminfo = shell("cat", "/proc/meminfo");
  const megabytes = (key) => Math.round(Number(meminfo.match(new RegExp(`${key}:\\s+(\\d+)`))?.[1] ?? 0) / 1024);
  const version = (app) => shell("dumpsys", "package", app).match(/versionName=(\S+)/)?.[1];
  const webview = ["com.google.android.webview", "com.android.webview", "com.android.chrome"].map(version).find(Boolean);
  const lines = {
    "Android": `${property("ro.build.version.release")} (API ${api})`,
    "Modèle": `${property("ro.product.manufacturer")} ${property("ro.product.model")}`,
    "Processeur": `${property("ro.board.platform")}, ${property("ro.product.cpu.abi")}`,
    "Mémoire": `${megabytes("MemTotal")} Mo, dont ${megabytes("MemAvailable")} Mo libres`,
    "Écran": `${lastWord(shell("wm", "size"))}, densité ${lastWord(shell("wm", "density"))}`,
    "Système": property("ro.build.display.id"),
    "Navigateur intégré": webview ?? "absent",
    "Appli Frameo": version(FRAMEO) ?? "absente",
    "Écran d'accueil": currentHome(shell, api) ?? "?",
    "Carte SD": shell("ls", "/storage").split(/\s+/).find((name) => /^[0-9A-F]{4}-[0-9A-F]{4}$/i.test(name)) ?? "absente",
  };
  for (const [label, value] of Object.entries(lines)) tools.print(`${label.padEnd(20)}${value}`);
  if (!(api >= 23)) throw new Problem("\nCe cadre n'est pas compatible : l'appli demande Android 6 (API 23) au minimum.");
  tools.print("\nCompatible. Étape suivante : node tools/cadre.mjs installer");
  if (api === 23) tools.print("Android 6 : la météo peut échouer, ses certificats sont trop anciens.");
  if (api >= 30) tools.print("Android 11 ou plus : certains de ces cadres refusent les applis inconnues, l'installation le dira.");
}

async function install(tools, argument) {
  const { print } = tools;
  const apk = findApk(argument);
  const { shell, api } = read(tools);
  if (!(api >= 23)) throw new Problem("Ce cadre n'est pas compatible : l'appli demande Android 6 au minimum.");
  saveOriginalState(tools, shell, api);

  print(`Installation de ${path.relative(process.cwd(), apk) || apk}…`);
  const result = tools.adb(["install", "-r", "-g", apk]);
  if (!/^Success/m.test(result)) throw new Problem(explainInstallFailure(result));

  shell("appops", "set", APP, "SYSTEM_ALERT_WINDOW", "allow"); // bouton « Retour au cadre »
  shell("dumpsys", "deviceidle", "whitelist", `+${APP}`); // télécommande joignable écran éteint
  // Le droit d'installer des applis, pour se mettre à jour. Avant Android 8, il se donne à toutes les applis à la fois.
  if (api >= 26) shell("appops", "set", APP, "REQUEST_INSTALL_PACKAGES", "allow");
  else shell("settings", "put", "secure", "install_non_market_apps", "1");
  shell("settings", "put", "system", "screen_off_timeout", "60000"); // « Écran coupé » : Android l'éteint au bout d'une minute
  shell("settings", "put", "global", "stay_on_while_plugged_in", "0");

  if (api >= 24) shell("cmd", "package", "set-home-activity", HOME);
  // Android relance sans fin un écran d'accueil qui plante : on le voit à son numéro de processus, et au journal.
  const crashes = () => shell("logcat", "-b", "crash", "-d").split(`Process: ${APP},`).length;
  const before = crashes();
  shell("input", "keyevent", "KEYCODE_WAKEUP"); // sur un cadre en veille, rien ne s'afficherait
  shell("am", "start", "-n", HOME);
  await tools.wait(4_000);
  const pid = shell("pidof", APP);
  await tools.wait(4_000);
  if (!pid || shell("pidof", APP) !== pid || crashes() > before) {
    throw new Problem("L'appli est installée mais s'arrête aussitôt. Regarde pourquoi avec : adb logcat -b crash -d");
  }

  const home = currentHome(shell, api);
  if (home === HOME) {
    print("L'appli est installée, et c'est maintenant l'écran d'accueil du cadre.");
  } else {
    shell("am", "start", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME");
    print("L'appli est installée. Le cadre demande quel écran d'accueil utiliser : choisis « Cadre », puis « Toujours ».");
  }
  print(`
Sur le cadre, touche l'écran : le menu s'ouvre. « Téléphone » affiche le QR code de la télécommande.
Redémarre le cadre pour vérifier que l'appli se lance toute seule. Si Frameo revient au premier plan :
  node tools/cadre.mjs remplacer`);
  if (ownerOf(shell) === APP) return print("Les prochaines versions s'installeront toutes seules.");
  print(`Le cadre cherche lui-même les prochaines versions : il suffira de toucher « Installer ». Pour ne plus rien avoir à toucher :
  node tools/cadre.mjs automatiser`);
}

async function replaceFrameo(tools, confirmed) {
  const { print } = tools;
  const { shell, api } = read(tools);
  if (!isInstalled(shell, APP)) throw new Problem("Installe d'abord l'appli : node tools/cadre.mjs installer");
  if (api >= 24 && currentHome(shell, api) !== HOME) {
    throw new Problem("L'appli n'est pas encore l'écran d'accueil. Relance : node tools/cadre.mjs installer");
  }
  if (!isInstalled(shell, FRAMEO)) throw new Problem("L'appli Frameo n'est pas sur ce cadre : rien à faire.");
  print(`Frameo va être désactivée, pas supprimée : « restaurer » la remet à l'identique.
Le Wi-Fi enregistré par Frameo peut disparaître avec elle. Garde le mot de passe sous la main.`);
  if (!confirmed && !(await tools.confirm("Continuer ?"))) return print("Rien n'a été changé.");

  saveOriginalState(tools, shell, api);
  shell("pm", "disable-user", "--user", "0", FRAMEO);
  shell("am", "start", "-n", HOME);
  print("Enregistrement… ne débranche pas le cadre.");
  await tools.wait(WRITE_DELAY_MS);
  if (!isDisabled(shell, FRAMEO)) throw new Problem("Android a refusé de désactiver Frameo. Le cadre n'a pas changé.");
  print("Frameo est désactivée.");
  if (!hasWifi(shell)) {
    shell("am", "start", "-a", "android.settings.WIFI_SETTINGS");
    print(`Le Wi-Fi est tombé avec Frameo. Les réglages Wi-Fi sont ouverts sur le cadre : choisis ton réseau.
Reviens ensuite à l'appli avec : adb shell am start -n ${HOME}`);
  }
}

/** Android ne laisse une appli en installer une autre sans demander que si elle est « propriétaire » de l'appareil. */
async function automate(tools, confirmed) {
  const { print } = tools;
  const { shell } = read(tools);
  if (!isInstalled(shell, APP)) throw new Problem("Installe d'abord l'appli : node tools/cadre.mjs installer");
  const owner = ownerOf(shell);
  if (owner === APP) return print("C'est déjà fait : les nouvelles versions s'installent toutes seules.");
  if (owner) throw new Problem(`Une autre appli est déjà propriétaire de ce cadre : ${owner}. ${ONE_TAP}`);
  print(`L'appli va devenir « propriétaire » du cadre, comme dit Android : c'est le seul moyen, sans root, qu'elle installe ses
nouvelles versions sans te demander à chaque fois. Rien d'autre ne change, et « restaurer » l'annule.`);
  if (!confirmed && !(await tools.confirm("Continuer ?"))) return print("Rien n'a été changé.");

  const answer = shell("dpm", "set-device-owner", OWNER);
  if (ownerOf(shell) !== APP) throw new Problem(explainOwnerRefusal(answer));
  print("C'est fait. Les nouvelles versions s'installeront toutes seules, quand personne ne se sert du cadre.");
}

const ONE_TAP = "Les mises à jour marchent quand même : touche « Installer » sur le cadre quand il en annonce une.";

function explainOwnerRefusal(answer) {
  const reasons = [
    [/account/i, `Un compte est enregistré sur le cadre. Retire-le (touche l'écran, puis Réglages → Tablette → Réglages d'Android →
Utilisateurs et comptes), relance cette commande, et remets-le ensuite si tu en as besoin.`],
    [/several users/i, "Le cadre a plusieurs utilisateurs. Supprime les autres dans les réglages d'Android, puis relance cette commande."],
    [/unknown admin/i, "La version installée est trop ancienne. Lance d'abord : node tools/cadre.mjs installer"],
    [/can't set package/i, "Son Android est une version allégée, sans gestion d'appareil : ce cadre ne pourra pas s'en passer."],
  ];
  // La raison tient en une ligne, perdue dans le mode d'emploi de la commande ou une trace technique.
  const reason = answer.split("\n").find((line) => /^(Error|java)/.test(line)) ?? answer;
  const advice = reasons.find(([pattern]) => pattern.test(reason))?.[1] ?? "";
  return `Android a refusé, et rien n'a changé. ${advice}\n${ONE_TAP}\n\nRéponse du cadre : ${reason}`;
}

/** L'appli que le cadre considère comme sa propriétaire, s'il y en a une. */
const ownerOf = (shell) => shell("dumpsys", "device_policy").match(/Device Owner:[^]*?package=(\S+)/)?.[1];

async function restore(tools, uninstall) {
  const { print } = tools;
  const { shell, api } = read(tools);
  if (ownerOf(shell) === APP) {
    shell("am", "broadcast", "--include-stopped-packages", "-n", DISOWN);
    if (ownerOf(shell) === APP) throw new Problem("L'appli est restée propriétaire du cadre. Redémarre-le, puis réessaie.");
  }
  const states = readState(tools);
  const id = serial(tools);
  // État inconnu si l'appli a été installée depuis un autre PC : un cadre d'origine, lui, ne s'éteint pas tout seul.
  const original = states[id] ?? (currentHome(shell, api) === HOME ? { settings: { "system/screen_off_timeout": "2147483647" } } : {});
  const hasFrameo = isInstalled(shell, FRAMEO);
  if (hasFrameo) shell("pm", "enable", FRAMEO);
  for (const [name, value] of Object.entries(original.settings ?? {})) {
    const [namespace, key] = name.split("/");
    if (value === "null") shell("settings", "delete", namespace, key);
    else shell("settings", "put", namespace, key, value);
  }
  if (api >= 24 && original.home) shell("cmd", "package", "set-home-activity", original.home);
  if (uninstall) tools.adb(["uninstall", APP]);
  shell("am", "start", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME");
  print("Enregistrement… ne débranche pas le cadre.");
  await tools.wait(WRITE_DELAY_MS);
  if (isDisabled(shell, FRAMEO)) throw new Problem("Frameo est encore désactivée. Réessaie, ou réinitialise le cadre avec son bouton RESET.");
  delete states[id]; // la prochaine installation notera l'état du moment
  writeState(tools, states);
  print(`${hasFrameo ? "Frameo est de retour" : "Le cadre est comme avant"}${uninstall ? ", l'appli est désinstallée" : ""}.`);
  const home = currentHome(shell, api);
  if (!home || home === HOME) print("Si le cadre demande quel écran d'accueil utiliser, choisis « Frameo », puis « Toujours ».");
}

function capture({ adb, print }, file = "capture-cadre.png") {
  const image = adb(["exec-out", "screencap", "-p"], { binary: true });
  if (image.length < 100) throw new Problem("Le cadre n'a pas renvoyé d'image. Son écran est-il allumé ?");
  fs.writeFileSync(file, image);
  print(`Capture enregistrée : ${path.resolve(file)}`);
}

function memory(tools) {
  const { shell } = read(tools);
  const used = shell("dumpsys", "meminfo", APP).match(/TOTAL(?: PSS)?:?\s+(\d+)/)?.[1];
  if (!used) throw new Problem("L'appli ne tourne pas sur le cadre.");
  const meminfo = shell("cat", "/proc/meminfo");
  const free = meminfo.match(/MemAvailable:\s+(\d+)/)?.[1];
  tools.print(`Appli : ${Math.round(used / 1024)} Mo   Mémoire libre : ${Math.round(free / 1024)} Mo`);
}

function follow(tools) {
  const { shell } = read(tools);
  const pid = shell("pidof", APP);
  if (!pid) throw new Problem("L'appli ne tourne pas sur le cadre. Dernier plantage : adb logcat -b crash -d");
  tools.stream(["logcat", "-v", "time", `--pid=${pid}`]);
}

// ---------------------------------------------------------------- État du cadre

const lastWord = (text) => text.split(/\s+/).at(-1);
const isInstalled = (shell, app) => shell("pm", "list", "packages", app).split(/\s+/).includes(`package:${app}`);
const isDisabled = (shell, app) => shell("pm", "list", "packages", "-d", app).split(/\s+/).includes(`package:${app}`);
const hasWifi = (shell) => /inet \d/.test(shell("ip", "addr", "show", "wlan0"));

function currentHome(shell, api) {
  if (api < 24) return null;
  const answer = shell("cmd", "package", "resolve-activity", "--brief", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME");
  const component = lastWord(answer);
  return component.includes("/") && !component.includes("ResolverActivity") ? component : null;
}

const serial = ({ adb }) => adb(["get-serialno"]).trim();

/** Note une seule fois ce qu'il faudra remettre : une réinstallation ne doit pas écraser l'état d'origine. */
function saveOriginalState(tools, shell, api) {
  const states = readState(tools);
  const id = serial(tools);
  const home = currentHome(shell, api);
  if (states[id] || home === HOME) return;
  const changed = ["system/screen_off_timeout", "global/stay_on_while_plugged_in"];
  if (api < 26) changed.push("secure/install_non_market_apps");
  states[id] = { home, settings: Object.fromEntries(changed.map((name) => [name, shell("settings", "get", ...name.split("/"))])) };
  writeState(tools, states);
}

function writeState({ stateFile }, states) {
  fs.mkdirSync(path.dirname(stateFile), { recursive: true });
  fs.writeFileSync(stateFile, JSON.stringify(states, null, 2));
}

function readState({ stateFile }) {
  return fs.existsSync(stateFile) ? JSON.parse(fs.readFileSync(stateFile, "utf8")) : {};
}

function findApk(argument) {
  const places = argument ? [path.resolve(argument)] : [path.join(ROOT, "app/build/outputs/apk/release/app-release.apk"), path.join(ROOT, "cadre.apk")];
  const found = places.find((file) => fs.existsSync(file));
  if (!found) {
    throw new Problem(argument
      ? `Fichier introuvable : ${argument}`
      : "Aucun APK trouvé. Télécharge « cadre.apk » (voir docs/installation.md) et place-le à la racine du projet, ou compile-le : ./gradlew assembleRelease");
  }
  return found;
}

function explainInstallFailure(result) {
  const remove = "retire-la d'abord (ses réglages seront perdus) :\n  node tools/cadre.mjs restaurer --desinstaller";
  const reasons = [
    [/UPDATE_INCOMPATIBLE|INCONSISTENT_CERTIFICATES/, `Une version signée avec une autre clé est déjà installée : ${remove}`],
    [/not allow/i, "Ce cadre refuse les applis qui ne viennent pas de son fabricant. C'est un blocage de son système, connu sur des modèles Android 11."],
    [/VERSION_DOWNGRADE/, `Le cadre a déjà une version plus récente, qu'il a pu trouver lui-même. Pour mettre celle-ci quand même, ${remove}`],
    [/INSUFFICIENT_STORAGE/, "Il n'y a plus de place dans la mémoire interne du cadre."],
    [/OLDER_SDK/, "Cette version d'Android est trop ancienne."],
  ];
  const known = reasons.find(([pattern]) => pattern.test(result))?.[1];
  return `L'installation a échoué. ${known ?? ""}\n\nRéponse du cadre :\n${result.trim()}`;
}

// ---------------------------------------------------------------- Le vrai ADB

function findAdb() {
  const name = process.platform === "win32" ? "adb.exe" : "adb";
  const sdks = [
    process.env.ANDROID_HOME,
    process.env.LOCALAPPDATA && path.join(process.env.LOCALAPPDATA, "Android", "Sdk"),
    path.join(os.homedir(), "Library", "Android", "sdk"),
    path.join(os.homedir(), "Android", "Sdk"),
  ].filter(Boolean);
  const files = [process.env.ADB, path.join(ROOT, "platform-tools", name), ...sdks.map((sdk) => path.join(sdk, "platform-tools", name))];
  const found = files.find((file) => file && fs.existsSync(file));
  if (found) return found;
  if (spawnSync(name, ["version"]).status === 0) return name;
  throw new Problem(`ADB est introuvable. Télécharge « SDK Platform-Tools » sur developer.android.com/tools/releases/platform-tools,
et décompresse-le à la racine du projet : le dossier doit s'appeler « platform-tools ».`);
}

function realTools() {
  let found;
  const program = () => (found ??= findAdb());
  return {
    adb(words, { binary = false } = {}) {
      const file = program();
      try {
        return execFileSync(file, words, { encoding: binary ? "buffer" : "utf8", stdio: ["ignore", "pipe", "pipe"], maxBuffer: 64 * 1024 * 1024 });
      } catch (error) {
        if (binary) return Buffer.alloc(0);
        return `${error.stdout ?? ""}${error.stderr ?? ""}`; // les échecs d'ADB s'expliquent dans ce qu'il affiche
      }
    },
    stream: (words) => spawnSync(program(), words, { stdio: "inherit" }),
    wait: delay,
    print: (text) => console.log(text),
    async confirm(question) {
      const terminal = createInterface({ input: process.stdin, output: process.stdout });
      const answer = await terminal.question(`${question} [o/N] `);
      terminal.close();
      return /^(o|oui)$/i.test(answer.trim());
    },
    stateFile: path.join(ROOT, ".cadre", "etat-origine.json"),
  };
}

if (process.argv[1] && import.meta.url === pathToFileURL(fs.realpathSync(process.argv[1])).href) {
  const argv = process.argv.slice(2);
  const at = argv.indexOf("--serie");
  if (at >= 0) process.env.ANDROID_SERIAL = argv.splice(at, 2)[1]; // variable lue par ADB lui-même
  try {
    await main(argv, realTools());
  } catch (error) {
    if (!(error instanceof Problem)) throw error;
    console.error(error.message);
    process.exitCode = 1;
  }
}
