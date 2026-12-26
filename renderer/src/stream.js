import { setTimeout as delay } from "node:timers/promises";

const BOUNDARY = "image";
const FIRST_IMAGE_TIMEOUT_MS = 20_000;

/**
 * Envoie les images d'une source à tous ceux qui la regardent.
 *
 * La source n'est ouverte que s'il y a quelqu'un, et fermée [idleMs] après le dernier départ. Un client lent saute
 * des images au lieu de prendre du retard. `open(onImage, onEnd)` ouvre la source et renvoie la fonction qui la ferme.
 */
export class Stream {
  #open;
  #idleMs;
  #repeatMs;
  #settleMs;
  #viewers = new Set();
  #waiting = new Set();
  #source = null;
  #latest = null;
  #idleTimer;
  #repeatTimer;

  constructor(open, { idleMs = 30_000, repeatMs = 10_000, settleMs = 1_500 } = {}) {
    this.#open = open;
    this.#idleMs = idleMs;
    this.#repeatMs = repeatMs;
    this.#settleMs = settleMs;
  }

  /** Branche une réponse HTTP sur le flux, au format MJPEG. Lève une erreur si la source ne s'ouvre pas. */
  async watch(response) {
    this.#viewers.add(response);
    response.once("close", () => this.#leave(response));
    try {
      await this.#start();
    } catch (error) {
      this.#leave(response);
      throw error;
    }
    if (response.destroyed) return;
    response.writeHead(200, {
      "Content-Type": `multipart/x-mixed-replace; boundary=${BOUNDARY}`,
      "Cache-Control": "no-store",
    });
    response.flushHeaders();
    if (this.#latest) this.#send(response, this.#latest);
  }

  /** Dernière image, en ouvrant la source s'il le faut. */
  async image() {
    try {
      const wasOpen = this.#source !== null;
      await this.#start();
      if (!wasOpen) await delay(this.#settleMs); // la toute première image est souvent encore vide
      return this.#latest ?? (await this.#nextImage());
    } finally {
      this.#closeSoon();
    }
  }

  async close() {
    clearTimeout(this.#idleTimer);
    clearTimeout(this.#repeatTimer);
    const source = this.#source;
    this.#source = null;
    this.#latest = null;
    for (const response of this.#viewers) {
      if (response.headersSent) response.end(); // les autres attendent encore : `watch` leur donnera l'erreur
    }
    await source?.then((stop) => stop()).catch(() => {});
  }

  #start() {
    clearTimeout(this.#idleTimer);
    if (!this.#source) {
      // Une page qu'on ferme envoie parfois une dernière image : elle relancerait la répétition, sans fin.
      const show = (jpeg) => { if (this.#source === source) this.#publish(jpeg); };
      const source = Promise.resolve().then(() => this.#open(show, () => this.#ended(source)));
      this.#source = source;
      source.catch(() => this.#ended(source));
    }
    return this.#source;
  }

  /** La page a planté ou ne s'est pas ouverte : on raccroche, le cadre se reconnectera tout seul. */
  #ended(source) {
    if (this.#source === source) this.close();
  }

  #leave(response) {
    this.#viewers.delete(response);
    this.#closeSoon();
  }

  #closeSoon() {
    clearTimeout(this.#idleTimer);
    if (this.#viewers.size === 0 && this.#source) this.#idleTimer = setTimeout(() => this.close(), this.#idleMs);
  }

  #nextImage() {
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        this.#waiting.delete(done);
        reject(new Error("la page n'affiche rien"));
      }, FIRST_IMAGE_TIMEOUT_MS);
      const done = (jpeg) => {
        clearTimeout(timer);
        resolve(jpeg);
      };
      this.#waiting.add(done);
    });
  }

  #publish(jpeg) {
    this.#latest = jpeg;
    this.#waiting.forEach((done) => done(jpeg));
    this.#waiting.clear();
    this.#viewers.forEach((response) => this.#send(response, jpeg));
    // Une page immobile ne produit plus d'image : on répète la dernière, sinon le cadre croit la connexion coupée.
    clearTimeout(this.#repeatTimer);
    this.#repeatTimer = setTimeout(() => this.#publish(jpeg), this.#repeatMs);
  }

  #send(response, jpeg) {
    if (!response.headersSent || response.writableLength > 0) return; // image précédente pas encore partie
    response.cork();
    response.write(`--${BOUNDARY}\r\nContent-Type: image/jpeg\r\nContent-Length: ${jpeg.length}\r\n\r\n`);
    response.write(jpeg);
    response.write("\r\n");
    response.uncork();
  }
}
