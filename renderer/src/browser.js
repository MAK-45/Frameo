import fs from "node:fs";
import { chromium } from "playwright-core";

const OPEN_TIMEOUT_MS = 30_000;

/** Un seul Chromium pour toutes les scènes, lancé à la première demande et relancé s'il s'arrête. */
export class Browser {
  #running = null;

  /** Ouvre la page et appelle [onImage] à chaque changement visible, au plus `scene.fps` fois par seconde. */
  async open(scene, url, onImage, onEnd) {
    const browser = await this.#launch();
    const context = await browser.newContext({
      viewport: { width: scene.width, height: scene.height },
      locale: "fr-FR",
      colorScheme: "dark",
    });
    try {
      const page = await context.newPage();
      page.on("pageerror", (error) => console.error(`${scene.name} : erreur dans la page : ${error.message}`));
      page.on("crash", onEnd);
      context.on("close", onEnd);
      await page.addInitScript(limitFrameRate, scene.fps);
      await page.goto(url, { timeout: OPEN_TIMEOUT_MS });
      await capture(await context.newCDPSession(page), scene, onImage);
    } catch (error) {
      await context.close();
      throw error;
    }
    return () => context.close();
  }

  async close() {
    const browser = await this.#running?.catch(() => null);
    await browser?.close();
  }

  #launch() {
    this.#running ??= launch().then(
      (browser) => browser.on("disconnected", () => { this.#running = null; }),
      (error) => {
        this.#running = null;
        throw error;
      },
    );
    return this.#running;
  }
}

/** Chromium envoie une image à chaque changement, puis attend notre accusé de réception : c'est lui qui règle la cadence. */
async function capture(session, { width, height, fps, quality }, onImage) {
  let nextAt = 0;
  session.on("Page.screencastFrame", ({ data, sessionId }) => {
    onImage(Buffer.from(data, "base64"));
    nextAt = Math.max(nextAt + 1000 / fps, performance.now());
    setTimeout(() => {
      session.send("Page.screencastFrameAck", { sessionId }).catch(() => {}); // la page vient de se fermer
    }, nextAt - performance.now());
  });
  await session.send("Page.startScreencast", { format: "jpeg", quality, maxWidth: width, maxHeight: height });
}

/** Exécuté dans la page : inutile de calculer 60 images par seconde si le cadre en reçoit 15. */
function limitFrameRate(fps) {
  const native = window.requestAnimationFrame.bind(window);
  const callbacks = new Map();
  let id = 0;
  let nextAt = 0;
  let waiting = false;
  const tick = (now) => {
    if (now < nextAt - 1) return native(tick);
    nextAt = Math.max(nextAt + 1000 / fps, now);
    waiting = false;
    const due = [...callbacks.values()];
    callbacks.clear();
    due.forEach((callback) => callback(now));
  };
  window.requestAnimationFrame = (callback) => {
    callbacks.set(++id, callback);
    if (!waiting) {
      waiting = true;
      native(tick);
    }
    return id;
  };
  window.cancelAnimationFrame = (handle) => callbacks.delete(handle);
}

async function launch() {
  const failures = [];
  for (const candidate of candidates()) {
    try {
      return await chromium.launch({
        ...candidate,
        chromiumSandbox: process.getuid?.() !== 0 && !process.env.CADRE_SANS_SANDBOX,
        // Sans carte graphique, WebGL est calculé par le processeur au lieu d'être refusé.
        args: ["--ignore-gpu-blocklist", "--enable-unsafe-swiftshader", "--autoplay-policy=no-user-gesture-required"],
      });
    } catch (error) {
      failures.push(`${candidate.executablePath ?? candidate.channel} : ${error.message.split("\n")[0]}`);
      if (/sandbox/i.test(error.message)) failures.push("  → relance avec CADRE_SANS_SANDBOX=1 si tu fais confiance à tes pages");
    }
  }
  throw new Error(`Aucun navigateur utilisable. Installe Chrome, Edge ou Chromium, ou indique son chemin dans NAVIGATEUR.\n${failures.join("\n")}`);
}

function candidates() {
  if (process.env.NAVIGATEUR) return [{ executablePath: process.env.NAVIGATEUR }];
  const files = [chromium.executablePath(), "/usr/bin/chromium", "/usr/bin/chromium-browser"];
  return [
    { channel: "chrome" },
    { channel: "msedge" },
    ...files.filter((file) => file && fs.existsSync(file)).map((executablePath) => ({ executablePath })),
  ];
}
