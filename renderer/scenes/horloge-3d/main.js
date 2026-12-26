// Horloge 3D : un mur de blocs qui avancent et s'éclairent pour dessiner l'heure.
//
// Exemple à copier pour tes propres scènes. Ouvre http://localhost:8090/scenes/horloge-3d/ pour la mettre au point ;
// ajoute ?heure=10:08 pour figer l'heure.

import * as THREE from "three";
import { RoundedBoxGeometry } from "three/addons/geometries/RoundedBoxGeometry.js";

/** Chiffres sur une grille de 5 × 7. */
const GLYPHS = {
  0: [".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."],
  1: ["..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."],
  2: [".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"],
  3: [".###.", "#...#", "....#", "..##.", "....#", "#...#", ".###."],
  4: ["...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."],
  5: ["#####", "#....", "####.", "....#", "....#", "#...#", ".###."],
  6: [".###.", "#....", "#....", "####.", "#...#", "#...#", ".###."],
  7: ["#####", "....#", "...#.", "..#..", "..#..", ".#...", ".#..."],
  8: [".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."],
  9: [".###.", "#...#", "#...#", ".####", "....#", "....#", ".###."],
  ":": [".", ".", "#", ".", "#", ".", "."],
};

const RISE = 1.5; // avancée d'un bloc allumé
const REST = new THREE.Color("#232a36");

/** Couleur des chiffres selon l'heure : rose à l'aube, ivoire en journée, ambre le soir, braise la nuit. */
const HOURS = [
  [0, "#d2452b"], [5, "#d2452b"], [7, "#ff8f7a"], [10, "#ffe7c2"], [16, "#ffe0ae"], [19, "#ffab4a"], [22, "#f06a35"], [24, "#d2452b"],
].map(([hour, color]) => [hour, new THREE.Color(color)]);

const frozen = new URLSearchParams(location.search).get("heure");
const portrait = innerHeight > innerWidth;

// Partie du mur que voit la caméra, puis mur complet : il déborde pour qu'on n'en voie jamais le bord.
const view = portrait ? { columns: 13, rows: 21 } : { columns: 28, rows: 17 };
const columns = view.columns + (portrait ? 6 : 9);
const rows = view.rows + 6;
const middle = { x: (columns - 1) / 2, y: (rows - 1) / 2 };

const renderer = new THREE.WebGLRenderer({ antialias: true });
renderer.setSize(innerWidth, innerHeight);
renderer.toneMapping = THREE.ACESFilmicToneMapping;
renderer.shadowMap.enabled = true;
document.body.append(renderer.domElement);

const scene = new THREE.Scene();
scene.background = new THREE.Color("#07090d");
const camera = new THREE.PerspectiveCamera(26, innerWidth / innerHeight, 1, 200);
const distance = Math.max(view.rows, view.columns / camera.aspect) / 2 / Math.tan(THREE.MathUtils.degToRad(camera.fov / 2));

scene.add(new THREE.HemisphereLight("#9db4d8", "#0b0d12", 1.1));
const sun = new THREE.DirectionalLight("#fff1dc", 3.4);
sun.position.set(-14, 16, 20);
sun.castShadow = true;
sun.shadow.mapSize.set(1024, 1024);
Object.assign(sun.shadow.camera, { left: -20, right: 20, top: 16, bottom: -16, near: 1, far: 60 });
scene.add(sun);

// Tous les blocs partagent une seule géométrie et un seul appel de dessin : c'est ce qui rend la scène légère.
const count = columns * rows;
const blocks = new THREE.InstancedMesh(
  new RoundedBoxGeometry(0.9, 0.9, 2, 1, 0.1),
  new THREE.MeshStandardMaterial({ roughness: 0.55 }),
  count,
);
blocks.castShadow = blocks.receiveShadow = true;
scene.add(blocks);

const target = new Float32Array(count); // 0 = au repos, 1 = allumé
const level = new Float32Array(count); // où en est chaque bloc, entre les deux
const speed = new Float32Array(count);

/** Allume les blocs qui dessinent `text`, centré, à `top` lignes du milieu. */
function write(text, top) {
  const width = [...text].reduce((sum, char) => sum + GLYPHS[char][0].length + 1, -1);
  let x = Math.round(middle.x - (width - 1) / 2);
  for (const char of text) {
    GLYPHS[char].forEach((line, y) => [...line].forEach((dot, i) => {
      if (dot === "#") target[(Math.round(middle.y) + top + y) * columns + x + i] = 1;
    }));
    x += GLYPHS[char][0].length + 1;
  }
}

function readClock() {
  const now = new Date();
  if (frozen) now.setHours(...frozen.split(":").map(Number), 20);
  return now;
}

function layOut(now) {
  const [hours, minutes] = [now.getHours(), now.getMinutes()].map((n) => String(n).padStart(2, "0"));
  target.fill(0);
  if (portrait) {
    write(hours, -8);
    write(minutes, 1);
  } else {
    write(`${hours}:${minutes}`, -3);
  }
  // Les secondes avancent discrètement en bas : une minute, une ligne.
  const line = (Math.round(middle.y) + (portrait ? 10 : 7)) * columns;
  const length = portrait ? 11 : 25;
  const progress = ((now.getSeconds() + 1) / 60) * length;
  for (let n = 0; n < length; n++) {
    target[line + Math.round(middle.x - (length - 1) / 2) + n] = 0.3 * THREE.MathUtils.clamp(progress - n, 0, 1);
  }
}

const accent = new THREE.Color();
function updateAccent(now) {
  const hour = now.getHours() + now.getMinutes() / 60;
  const next = HOURS.findIndex(([at]) => at > hour);
  const [from, to] = [HOURS[next - 1], HOURS[next]];
  accent.lerpColors(from[1], to[1], (hour - from[0]) / (to[0] - from[0]));
}

const matrix = new THREE.Matrix4();
const color = new THREE.Color();
let shownSecond = -1;
let before = performance.now();

renderer.setAnimationLoop((time) => {
  const delta = Math.min((time - before) / 1000, 0.1);
  before = time;
  const now = readClock();
  if (now.getSeconds() !== shownSecond) {
    shownSecond = now.getSeconds();
    layOut(now);
    updateAccent(now);
  }

  // Une onde part du centre à chaque seconde et traverse le mur.
  const wave = ((frozen ? time : now.getMilliseconds()) % 1000) / 1000 * 26;
  for (let i = 0; i < count; i++) {
    const x = i % columns;
    const y = Math.floor(i / columns);
    const dx = x - middle.x;
    const dy = y - middle.y;
    // Ressort amorti, un peu plus lent à droite : les chiffres se retournent en cascade.
    speed[i] += ((target[i] - level[i]) * (90 - x) - speed[i] * 13) * delta;
    level[i] += speed[i] * delta;
    const gap = Math.hypot(dx, dy) - wave;
    const ripple = Math.exp(-gap * gap * 0.35) * 0.25;
    const swell = Math.sin(dx * 0.35 + time / 2300) * Math.cos(dy * 0.4 - time / 3100) * 0.12;
    matrix.makeTranslation(dx, -dy, level[i] * RISE + ripple + swell);
    blocks.setMatrixAt(i, matrix);
    blocks.setColorAt(i, color.lerpColors(REST, accent, THREE.MathUtils.clamp(level[i] + ripple * 0.2, 0, 1)));
  }
  blocks.instanceMatrix.needsUpdate = true;
  blocks.instanceColor.needsUpdate = true;

  // La caméra dérive lentement : le relief se voit, et l'image ne reste jamais figée au même endroit.
  camera.position.set(Math.sin(time / 9000) * 6, 2 + Math.sin(time / 13000) * 2.5, distance);
  camera.lookAt(0, 0, 0);
  renderer.render(scene, camera);
});
