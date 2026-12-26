import assert from "node:assert/strict";
import { EventEmitter, once } from "node:events";
import { test } from "node:test";
import { setTimeout as delay } from "node:timers/promises";
import { Stream } from "../src/stream.js";

/** Source d'images pilotée à la main, qui compte ses ouvertures et fermetures. */
function fakeSource() {
  const source = { opened: 0, closed: 0, failNext: false };
  source.open = async (onImage, onEnd) => {
    source.opened++;
    if (source.failNext) {
      source.failNext = false;
      throw new Error("page introuvable");
    }
    source.show = (text) => onImage(Buffer.from(text));
    source.crash = onEnd;
    return () => { source.closed++; };
  };
  return source;
}

/** Flux d'une source simulée. Il est refermé même si le test échoue, sinon ses minuteries bloqueraient le programme. */
function openStream(t, options) {
  const source = fakeSource();
  const stream = new Stream(source.open, options);
  t.after(() => stream.close());
  return { source, stream };
}

/** Réponse HTTP réduite à ce que [Stream] utilise. `busy` imite un client qui n'a pas fini de recevoir. */
class FakeResponse extends EventEmitter {
  headersSent = false;
  destroyed = false;
  busy = false;
  body = "";
  get writableLength() { return this.busy ? 1 : 0; }
  writeHead() { this.headersSent = true; }
  flushHeaders() {}
  cork() {}
  uncork() {}
  write(chunk) { this.body += chunk; }
  end() { this.leave(); }
  leave() {
    this.destroyed = true;
    this.emit("close");
  }
  get images() { return [...this.body.matchAll(/\r\n\r\n(.*)\r\n/g)].map((match) => match[1]); }
}

test("la page ne tourne que quand quelqu'un regarde", async (t) => {
  const { source, stream } = openStream(t, { idleMs: 20 });
  assert.equal(source.opened, 0);
  const viewer = new FakeResponse();
  await stream.watch(viewer);
  viewer.leave();
  await delay(5);
  assert.equal(source.closed, 0, "une coupure de quelques instants ne relance pas la page");
  await delay(40);
  assert.equal(source.closed, 1);
});

test("deux cadres partagent la même page", async (t) => {
  const { source, stream } = openStream(t);
  const [first, second] = [new FakeResponse(), new FakeResponse()];
  await Promise.all([stream.watch(first), stream.watch(second)]);
  source.show("A");
  source.show("B");
  assert.equal(source.opened, 1);
  assert.deepEqual(first.images, ["A", "B"]);
  assert.deepEqual(second.images, ["A", "B"]);
  const late = new FakeResponse();
  await stream.watch(late);
  assert.deepEqual(late.images, ["B"], "un nouveau venu voit tout de suite la dernière image");
});

test("un client lent saute des images au lieu de prendre du retard", async (t) => {
  const { source, stream } = openStream(t);
  const viewer = new FakeResponse();
  await stream.watch(viewer);
  source.show("A");
  viewer.busy = true;
  source.show("B");
  source.show("C");
  viewer.busy = false;
  source.show("D");
  assert.deepEqual(viewer.images, ["A", "D"]);
});

test("une page immobile continue d'envoyer sa dernière image", async (t) => {
  const { source, stream } = openStream(t, { repeatMs: 10 });
  const viewer = new FakeResponse();
  await stream.watch(viewer);
  source.show("A");
  for (let i = 0; i < 200 && viewer.images.length < 3; i++) await delay(5);
  assert.deepEqual(viewer.images.slice(0, 3), ["A", "A", "A"]);
});

test("une image arrivée pendant la fermeture est oubliée", async (t) => {
  const { source, stream } = openStream(t);
  await stream.watch(new FakeResponse());
  const showLate = source.show;
  await stream.close();
  const timers = () => process.getActiveResourcesInfo().filter((it) => it === "Timeout").length;
  const before = timers();
  showLate("vieille");
  assert.equal(timers(), before, "la répétition ne doit pas repartir");
  const viewer = new FakeResponse();
  await stream.watch(viewer);
  showLate("vieille");
  source.show("A");
  assert.deepEqual(viewer.images, ["A"]);
});

test("une page qui plante raccroche, puis se rouvre à la demande suivante", async (t) => {
  const { source, stream } = openStream(t);
  const viewer = new FakeResponse();
  await stream.watch(viewer);
  const closed = once(viewer, "close");
  source.crash();
  await closed;
  await stream.watch(new FakeResponse());
  assert.equal(source.opened, 2);
});

test("une page introuvable donne une erreur, sans bloquer l'essai suivant", async (t) => {
  const { source, stream } = openStream(t);
  source.failNext = true;
  await assert.rejects(stream.watch(new FakeResponse()), /page introuvable/);
  const viewer = new FakeResponse();
  await stream.watch(viewer);
  source.show("A");
  assert.deepEqual(viewer.images, ["A"]);
});

test("une image seule attend que la page soit prête", async (t) => {
  const { source, stream } = openStream(t, { settleMs: 20, idleMs: 20 });
  const wanted = stream.image();
  await delay(1);
  source.show("vide");
  source.show("prête");
  assert.equal(String(await wanted), "prête");
  await delay(40);
  assert.equal(source.closed, 1, "la page est refermée ensuite");
});
