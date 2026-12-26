import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { beforeEach, test } from "node:test";
import { main, Problem } from "./cadre.mjs";

const APP = "io.github.mak45.cadre";
const FRAMEO = "net.frameo.frame";

/** Cadre simulé : répond comme l'ADB d'un Android 8.1, avec l'écriture différée de 10 s des applis désactivées. */
class FakeFrame {
  devices = "SERIE1\tdevice";
  api = 27;
  installed = new Set([FRAMEO]);
  disabled = new Set();
  unsaved = null;
  home = `${FRAMEO}/.MainActivity`;
  settings = { "system/screen_off_timeout": "2147483647", "global/stay_on_while_plugged_in": "null" };
  installResult = "Performing Streamed Install\nSuccess\n";
  wifi = true;
  answer = true;
  crashing = false;
  crashLog = "E AndroidRuntime: Process: io.github.mak45.cadre, PID: 101\n"; // ancien plantage, déjà corrigé
  calls = [];
  printed = "";
  stateFile = path.join(fs.mkdtempSync(path.join(os.tmpdir(), "cadre-")), "etat.json");

  adb = (words) => {
    this.calls.push(words.join(" "));
    const [first, ...rest] = words;
    if (first === "devices") return `List of devices attached\n${this.devices}\n\n`;
    if (first === "get-serialno") return "SERIE1\n";
    if (first === "install") {
      if (/Success/.test(this.installResult)) this.installed.add(APP);
      return this.installResult;
    }
    if (first === "uninstall") return this.installed.delete(rest[0]) ? "Success\n" : "Failure\n";
    if (first === "exec-out") return Buffer.alloc(500, 1);
    return this.shell(rest);
  };

  shell(words) {
    const line = words.join(" ");
    const list = (apps) => [...apps].filter((app) => app.includes(words.at(-1))).map((app) => `package:${app}\n`).join("");
    if (line === "getprop") {
      return `[ro.build.version.sdk]: [${this.api}]\n[ro.build.version.release]: [8.1.0]\n[ro.product.model]: [RAM]\n[ro.board.platform]: [rk3326]\n`;
    }
    if (line === "cat /proc/meminfo") return "MemTotal:        1005568 kB\nMemFree:  50000 kB\nMemAvailable:     349184 kB\n";
    if (line === "wm size") return "Physical size: 1280x800\n";
    if (line === "wm density") return "Physical density: 160\n";
    if (line === "ls /storage") return "1A2B-3C4D\nemulated\nself\n";
    if (line.startsWith("dumpsys package")) return this.installed.has(words[2]) ? "    versionName=1.30.4 \n" : "";
    if (line.startsWith("dumpsys meminfo")) return "           TOTAL    48640    40000\n";
    if (line.startsWith("pm list packages -d")) return list(this.disabled);
    if (line.startsWith("pm list packages")) return list(this.installed);
    if (line.startsWith("pm disable-user")) {
      this.unsaved = FRAMEO;
      this.wifi = false;
    }
    if (line.startsWith("pm enable")) this.disabled.delete(FRAMEO);
    if (line.startsWith("cmd package set-home-activity")) this.home = words[3];
    if (line.startsWith("cmd package resolve-activity")) return `priority=0 preferredOrder=0 isDefault=true\n${this.home}\n`;
    if (line.startsWith("settings get")) return `${this.settings[`${words[2]}/${words[3]}`]}\n`;
    if (line.startsWith("settings put")) this.settings[`${words[2]}/${words[3]}`] = words[4];
    if (line.startsWith("settings delete")) this.settings[`${words[2]}/${words[3]}`] = "null";
    if (line.startsWith("logcat -b crash")) return this.crashLog;
    if (line.startsWith("am start") && this.crashing) this.crashLog += "E AndroidRuntime: Process: io.github.mak45.cadre, PID: 102\n";
    if (line.startsWith("pidof")) return this.installed.has(APP) ? "4242\n" : "";
    if (line.startsWith("ip addr")) return this.wifi ? "    inet 192.168.1.50/24 brd 192.168.1.255\n" : "    link/ether\n";
    return "";
  }

  wait = async (ms) => {
    if (this.unsaved && ms > 10_000) {
      this.disabled.add(this.unsaved);
      this.unsaved = null;
    }
  };
  print = (text) => { this.printed += `${text}\n`; };
  confirm = async () => this.answer;
  state = () => JSON.stringify({ home: this.home, settings: this.settings, disabled: [...this.disabled], installed: [...this.installed] });
}

let frame;
let apk;
beforeEach(() => {
  frame = new FakeFrame();
  apk = path.join(path.dirname(frame.stateFile), "cadre.apk");
  fs.writeFileSync(apk, "apk");
});

const run = (...words) => main(words, frame);

test("identifier décrit le cadre et conclut", async () => {
  await run("identifier");
  assert.match(frame.printed, /Android +8\.1\.0 \(API 27\)/);
  assert.match(frame.printed, /Mémoire +982 Mo, dont 341 Mo libres/);
  assert.match(frame.printed, /Écran +1280x800, densité 160/);
  assert.match(frame.printed, /Carte SD +1A2B-3C4D/);
  assert.match(frame.printed, /\nCompatible\./);
});

test("un Android trop ancien est refusé", async () => {
  frame.api = 22;
  await assert.rejects(run("identifier"), /pas compatible/);
  await assert.rejects(run("installer", apk), /pas compatible/);
});

test("un cadre absent ou non autorisé est expliqué", async () => {
  frame.devices = "";
  await assert.rejects(run("identifier"), /Aucun cadre détecté/);
  frame.devices = "SERIE1\tunauthorized";
  await assert.rejects(run("identifier"), /n'a pas autorisé ce PC/);
  frame.devices = "SERIE1\toffline";
  await assert.rejects(run("identifier"), /ne répond pas \(offline\)/);
  frame.devices = "SERIE1\tdevice\nSERIE2\tdevice";
  await assert.rejects(run("identifier"), /--serie/);
});

test("installer met l'appli en écran d'accueil sans toucher à Frameo", async () => {
  await run("installer", apk);
  assert.equal(frame.home, `${APP}/.MainActivity`);
  assert.ok(frame.calls.includes(`install -r -g ${apk}`));
  assert.deepEqual([...frame.disabled], []);
  assert.match(frame.printed, /écran d'accueil du cadre/);
});

test("installer réveille l'écran, et signale une appli qui plante en boucle", async () => {
  await run("installer", apk);
  assert.ok(frame.calls.indexOf("shell input keyevent KEYCODE_WAKEUP") < frame.calls.findIndex((call) => call.startsWith("shell am start")));
  frame.crashing = true;
  await assert.rejects(run("installer", apk), /s'arrête aussitôt/);
});

test("un refus d'installation est traduit", async () => {
  frame.installResult = "adb: failed to install: Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match]";
  await assert.rejects(run("installer", apk), /autre clé/);
  frame.installResult = "Failure [INSTALL_FAILED_INVALID_APK: io.github.mak45.cadre is not allow to install]";
  await assert.rejects(run("installer", apk), /refuse les applis/);
  assert.equal(frame.home, `${FRAMEO}/.MainActivity`, "rien d'autre n'a été changé");
});

test("remplacer attend que l'appli soit en place et que l'utilisateur accepte", async () => {
  await assert.rejects(run("remplacer"), /Installe d'abord/);
  await run("installer", apk);
  frame.home = `${FRAMEO}/.MainActivity`;
  await assert.rejects(run("remplacer"), /pas encore l'écran d'accueil/);
  await run("installer", apk);
  frame.answer = false;
  await run("remplacer");
  assert.deepEqual([...frame.disabled], []);
});

test("remplacer attend l'enregistrement et aide à retrouver le Wi-Fi", async () => {
  await run("installer", apk);
  await run("remplacer");
  assert.deepEqual([...frame.disabled], [FRAMEO]);
  assert.match(frame.printed, /Le Wi-Fi est tombé/);
  assert.ok(frame.calls.includes("shell am start -a android.settings.WIFI_SETTINGS"));
});

test("restaurer rend le cadre exactement comme avant", async () => {
  const before = frame.state();
  await run("installer", apk);
  await run("installer", apk); // une mise à jour ne doit pas écraser l'état d'origine
  await run("remplacer", "--oui");
  assert.notEqual(frame.state(), before);
  await run("restaurer", "--desinstaller");
  assert.equal(frame.state(), before);
});

test("une nouvelle installation note l'état du moment, pas celui de la précédente", async () => {
  await run("installer", apk);
  await run("restaurer", "--desinstaller");
  frame.settings["system/screen_off_timeout"] = "1800000"; // changé entre-temps sur le cadre
  const before = frame.state();
  await run("installer", apk);
  await run("restaurer", "--desinstaller");
  assert.equal(frame.state(), before);
});

test("restaurer se débrouille quand l'état d'origine a été noté sur un autre PC", async () => {
  await run("installer", apk);
  await run("remplacer", "--oui");
  fs.rmSync(frame.stateFile);
  await run("installer", apk); // mise à jour : notre propre état n'est pas celui d'origine
  assert.ok(!fs.existsSync(frame.stateFile));
  await run("restaurer");
  assert.deepEqual([...frame.disabled], []);
  assert.equal(frame.settings["system/screen_off_timeout"], "2147483647");
  assert.match(frame.printed, /choisis « Frameo »/);
});

test("aucune commande ne demande le root ni ne touche au système", async () => {
  await run("identifier");
  await run("installer", apk);
  await run("remplacer");
  await run("memoire");
  await run("restaurer");
  assert.deepEqual(frame.calls.filter((call) => /\b(su|root|remount|disable-verity|fastboot|sideload)\b|\/system/.test(call)), []);
});

test("une commande inconnue montre l'aide", async () => {
  await assert.rejects(run("instaler"), Problem);
  assert.match(frame.printed, /Usage/);
  assert.deepEqual(frame.calls, []);
});
