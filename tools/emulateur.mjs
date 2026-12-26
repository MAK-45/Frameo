// Un Android 8.1 émulé, la version probable du cadre, pour essayer l'appli sans le cadre. Pour Linux et macOS.
// Usage : node tools/emulateur.mjs (sans argument, affiche l'aide)
import { execFileSync, spawn } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const PORT = 5580; // à part, pour ne jamais viser un vrai cadre par erreur
const SERIAL = `emulator-${PORT}`;
const HELP = `Usage : node tools/emulateur.mjs <commande>

  demarrer          Installe l'émulateur la première fois (4 Go), puis le démarre. --fenetre pour le voir
  carte <dossier>   Insère une carte SD virtuelle contenant ces photos
  retirer           Retire la carte SD, comme à la main
  toucher [texte]   Touche le bouton qui porte ce texte. Sans texte, liste ce qui est affiché
  arreter           Éteint l'émulateur

Les outils habituels le visent avec --serie : node tools/cadre.mjs installer --serie ${SERIAL}`;

const SDK = process.env.ANDROID_HOME ?? "/opt/android-sdk";
const IMAGE = ["system-images", "android-27", "default", process.arch === "arm64" ? "arm64-v8a" : "x86_64"];
const FOLDER = fileURLToPath(new URL("../.cadre/emulateur", import.meta.url));

const sdk = (...parts) => path.join(SDK, ...parts);
const adb = (...words) =>
  execFileSync(sdk("platform-tools", "adb"), ["-s", SERIAL, ...words], { encoding: "utf8", timeout: 60_000, stdio: ["ignore", "pipe", "pipe"] }).trim();
const shell = (...words) => adb("shell", ...words);

/** Répète `check` jusqu'à obtenir une réponse : pendant le démarrage, ADB échoue ou ne répond pas. */
async function until(what, seconds, check) {
  for (const end = Date.now() + seconds * 1000; Date.now() < end; await new Promise((resolve) => setTimeout(resolve, 3_000))) {
    try {
      const answer = check();
      if (answer) return answer;
    } catch {
      // pas encore prêt
    }
  }
  throw new Error(`${what} : toujours rien après ${seconds} s.`);
}

async function start(visible) {
  const manager = sdk("cmdline-tools", "latest", "bin", "sdkmanager");
  if (!fs.existsSync(manager)) throw new Error(`SDK Android introuvable dans ${SDK}. Indique son dossier dans ANDROID_HOME.`);
  if (!fs.existsSync(sdk(...IMAGE)) || !fs.existsSync(sdk("emulator"))) {
    execFileSync(manager, ["platform-tools", "emulator", IMAGE.join(";")], { input: "y\n".repeat(20), stdio: ["pipe", "ignore", "inherit"] });
  }

  const device = path.join(FOLDER, "cadre.avd");
  if (!fs.existsSync(device)) {
    const settings = {
      "abi.type": IMAGE[3], "hw.cpu.arch": process.arch === "arm64" ? "arm64" : "x86_64", "hw.cpu.ncore": 4, "hw.ramSize": 1024,
      "hw.lcd.width": 1280, "hw.lcd.height": 800, "hw.lcd.density": 160, "hw.initialOrientation": "landscape",
      "hw.keyboard": "no", "hw.gpu.enabled": "yes", "image.sysdir.1": `${IMAGE.join("/")}/`, "tag.id": "default", "vm.heapSize": 128,
    };
    fs.mkdirSync(device, { recursive: true });
    fs.writeFileSync(path.join(FOLDER, "cadre.ini"), `path=${device}\ntarget=android-27\n`);
    fs.writeFileSync(path.join(device, "config.ini"), Object.entries(settings).map(([key, value]) => `${key}=${value}\n`).join(""));
  }

  const options = ["-avd", "cadre", "-port", PORT, "-skin", "1280x800", "-no-audio", "-no-boot-anim", "-no-snapshot"];
  if (!visible) options.push("-no-window", "-gpu", "swiftshader_indirect");
  if (process.platform === "linux" && !fs.existsSync("/dev/kvm")) options.push("-accel", "off");
  const environment = { ...process.env, ANDROID_HOME: SDK, ANDROID_AVD_HOME: FOLDER, ANDROID_I_WANT_MY_TCG: "yes" };
  const log = fs.openSync(path.join(FOLDER, "journal.txt"), "w");
  spawn(sdk("emulator", "emulator"), options, { detached: true, stdio: ["ignore", log, log], env: environment }).unref();
  await until("Démarrage", 600, () => shell("getprop", "sys.boot_completed") === "1");
  // Sans accélération, Android se croit sans cesse bloqué et l'annonce par-dessus l'appli. Ce réglage l'en empêche,
  // mais il n'est relu qu'à un changement d'affichage : on en provoque un.
  shell("settings", "put", "global", "hide_error_dialogs", "1");
  for (const scale of ["1.1", "1.0"]) shell("settings", "put", "system", "font_scale", scale);
  try {
    tap("Wait");
  } catch {
    // aucune annonce à l'écran
  }
  console.log(`Prêt. Numéro de série : ${SERIAL}`);
}

/** Identifiant de la carte SD virtuelle, son état, et son nom sous `/storage`. */
const card = () => shell("sm", "list-volumes", "public").match(/^(\S+) (\S+) (\S+)/m)?.slice(1) ?? [];
const isMounted = () => card()[1] === "mounted";

async function insertCard(folder) {
  if (!card()[0]) {
    shell("sm", "set-virtual-disk", "true");
    shell("sm", "partition", await until("Carte SD", 60, () => shell("sm", "list-disks").split("\n")[0]), "public");
    await until("Carte SD", 60, isMounted);
  } else if (!isMounted()) {
    shell("sm", "mount", card()[0]);
  }
  if (folder) {
    for (const entry of fs.readdirSync(folder)) adb("push", path.join(folder, entry), `/storage/${card()[2]}/`);
    shell("sm", "unmount", card()[0]); // l'appli a lu la carte à son insertion, avant la copie : on la remet
    shell("sm", "mount", card()[0]);
  }
  console.log(`Carte insérée : /storage/${card()[2]}`);
}

function tap(text) {
  shell("uiautomator", "dump", "/sdcard/ecran.xml");
  const decode = (value) => value.replace(/&#(\d+);/g, (_, code) => String.fromCodePoint(code)).replace(/&quot;/g, '"').replace(/&amp;/g, "&");
  const found = [...shell("cat", "/sdcard/ecran.xml").matchAll(/<node [^>]*>/g)].flatMap(([node]) => {
    const label = decode(node.match(/ text="([^"]+)"/)?.[1] ?? node.match(/ content-desc="([^"]+)"/)?.[1] ?? "");
    const [left, top, right, bottom] = node.match(/ bounds="(.+?)"/)[1].match(/-?\d+/g).map(Number);
    return label ? [{ label, x: Math.round((left + right) / 2), y: Math.round((top + bottom) / 2) }] : [];
  });
  if (!text) return console.log(found.map(({ label, x, y }) => `${label}  (${x}, ${y})`).join("\n"));
  const target = found.find(({ label }) => label === text) ?? found.find(({ label }) => label.includes(text));
  if (!target) throw new Error(`« ${text} » n'est pas à l'écran.`);
  shell("input", "tap", target.x, target.y);
}

const [command, ...words] = process.argv.slice(2);
const commands = {
  demarrer: () => start(words.includes("--fenetre")),
  carte: () => insertCard(words[0]),
  retirer: () => shell("sm", "unmount", card()[0]),
  toucher: () => tap(words.join(" ")),
  arreter: () => adb("emu", "kill"),
};
try {
  if (!Object.hasOwn(commands, command ?? "")) throw new Error(HELP);
  await commands[command]();
} catch (error) {
  console.error(error.stderr || error.message);
  process.exitCode = 1;
}
