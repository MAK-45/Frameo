// Télécommande du cadre. Aucune bibliothèque : la page est servie par le cadre et doit marcher sans Internet.
// Les formulaires sont construits à partir de /api/schema : un réglage ajouté dans l'appli apparaît ici tout seul.

const STATE_EVERY_MS = 4000;
const BUSY_EVERY_MS = 1000; // une mise à jour avance : on la suit de plus près
const RESTART_MS = 90_000; // le temps laissé au cadre pour redémarrer l'appli

const page = document.getElementById("page");
const tabs = document.getElementById("tabs");

const TABS = [["now", "À l'écran"], ["screens", "Écrans"], ["settings", "Réglages"], ["info", "Infos"]];

let code = readCode();
let schema, config, state;
let tab = "now";
let editing = null; // identifiant de l'écran en cours de réglage
let previewUrl = null; // dernière image reçue
let previewTimer;
let dragging = false; // un curseur suit le doigt : ne rien redessiner sous lui
let version; // celle de l'appli quand cette page a été chargée
let heardAt = 0; // dernière réponse du cadre

// ---------------------------------------------------------------- Échanges avec le cadre

/** Le QR code du cadre contient `#code=123456` : on le retient, puis on l'efface de la barre d'adresse. */
function readCode() {
  const fromLink = new URLSearchParams(location.hash.slice(1)).get("code");
  if (fromLink) {
    localStorage.setItem("code", fromLink);
    history.replaceState(null, "", location.pathname);
  }
  return fromLink ?? localStorage.getItem("code") ?? "";
}

class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

async function call(method, path, body) {
  let response;
  try {
    response = await fetch(path, {
      method,
      headers: { "X-Pin": code },
      body: body && JSON.stringify(body),
      signal: AbortSignal.timeout(12000),
    });
  } catch {
    throw new ApiError(0, "Le cadre ne répond pas. Le téléphone est-il sur le même Wi-Fi ?");
  }
  if (!response.ok) {
    const { error } = await response.json().catch(() => ({}));
    throw new ApiError(response.status, error ?? `Erreur ${response.status}`);
  }
  return response;
}

const get = async (path) => (await call("GET", path)).json();

/** Modifie les réglages puis redessine. `change` est partiel : `{display: {brightness: 40}}`. */
async function save(change) {
  try {
    config = await (await call("PATCH", "/api/config", change)).json();
  } catch (error) {
    fail(error);
  }
  await refreshState();
  render();
  refreshPreviewSoon();
}

/** Affiche un écran sur le cadre, ou le défilement (""). S'il est éteint, il se rallume, même si c'était déjà cet écran-là. */
async function display(id, change) {
  await save({ ...change, pinned: id });
  if (state.mode !== "DAY") await act("wake");
}

async function act(action) {
  try {
    await call("POST", "/api/action", { action });
    await refreshState();
    render();
    refreshPreviewSoon();
  } catch (error) {
    fail(error);
  }
}

async function refreshState() {
  try {
    state = await get("/api/state");
    heardAt = Date.now();
    if (state.revision !== config.revision) config = await get("/api/config");
  } catch (error) {
    // Pendant une mise à jour, l'appli s'arrête quelques secondes : la page dit déjà pourquoi.
    if (error.status !== 0 || !state.update.busy || Date.now() - heardAt > RESTART_MS) fail(error);
  }
}

/** Redemande l'image. `again` : si le cadre n'est pas prêt, réessayer une fois sans attendre la prochaine mise à jour. */
async function refreshPreview(again) {
  if (tab !== "now" || isDark()) return;
  try {
    const picture = await (await call("GET", "/api/preview.jpg")).blob();
    const old = previewUrl;
    previewUrl = URL.createObjectURL(picture);
    document.querySelector(".frame")?.replaceWith(viewPreview().firstChild);
    if (old) URL.revokeObjectURL(old);
  } catch {
    // L'écran est en train de changer : on garde l'image précédente.
    if (again) previewTimer = setTimeout(refreshPreview, 1200);
  }
}

/** Après un changement, le cadre fait un fondu au noir puis prépare le nouvel écran : inutile de le photographier avant. */
function refreshPreviewSoon() {
  clearTimeout(previewTimer);
  previewTimer = setTimeout(refreshPreview, 1200, true);
}

function fail(error) {
  if (error.status === 401) {
    code = "";
    localStorage.removeItem("code");
    renderLogin("Ce code n'est plus valable.");
  } else {
    toast(error.message);
  }
}

let toastTimer;
function toast(message) {
  const element = document.getElementById("toast");
  element.textContent = message;
  element.classList.add("visible");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => element.classList.remove("visible"), 4000);
}

// ---------------------------------------------------------------- Construction de la page

/** Crée un élément. Les textes passent toujours par `append`, jamais par du HTML : un nom d'écran ne peut rien injecter. */
function h(tag, attributes = {}, ...children) {
  const element = document.createElement(tag);
  for (const [name, value] of Object.entries(attributes)) {
    if (name.startsWith("on")) element.addEventListener(name.slice(2), value);
    else if (value === true) element.setAttribute(name, "");
    else if (value !== false && value != null) element.setAttribute(name, value);
  }
  element.append(...children.flat().filter((child) => child != null && child !== false));
  return element;
}

/** Pictogramme au trait, écrit dans l'appli une seule fois pour l'écran du cadre et pour cette page. */
function icon(path) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("aria-hidden", "true");
  const line = document.createElementNS(svg.namespaceURI, "path");
  line.setAttribute("d", path);
  svg.append(line);
  return svg;
}

function render() {
  if (!code) return renderLogin();
  const focused = document.activeElement?.id;
  tabs.hidden = false;
  tabs.replaceChildren(...TABS.map(([id, label]) =>
    h("button", { "aria-current": tab === id ? "page" : null, onclick: () => open(id) }, label)));
  const views = { now: viewNow, screens: viewScreens, settings: viewSettings, info: viewInfo };
  fieldCount = 0; // un réglage garde ainsi le même identifiant d'un affichage à l'autre
  page.replaceChildren(...views[tab]().filter(Boolean));
  const again = focused && document.getElementById(focused);
  if (again && !again.matches(TYPED)) again.focus({ preventScroll: true });
}

function open(id) {
  tab = id;
  editing = null;
  scrollTo(0, 0);
  render();
  refreshPreview();
}

function renderLogin(message) {
  tabs.hidden = true;
  const input = h("input", {
    type: "text", inputmode: "numeric", autocomplete: "off", maxlength: 8, "aria-label": "Code du cadre", required: true,
  });
  const form = h("form", {
    onsubmit: async (event) => {
      event.preventDefault();
      code = input.value.trim();
      await load();
    },
  },
    h("div", { class: "card" }, h("div", { class: "field wide" }, input)),
    h("div", { class: "actions" }, h("button", { class: "primary" }, "Ouvrir")));
  page.replaceChildren(
    h("h1", {}, "Code du cadre"),
    h("p", { class: "hint" }, "Touche l'écran du cadre, puis « Téléphone » : le code et un QR code s'affichent."),
    message ? h("p", { class: "warning" }, message) : "",
    form);
  input.focus();
}

function viewNow() {
  const asleep = state.mode !== "DAY" && !isInstalling();
  const pinned = config.screens.find((screen) => screen.id === config.pinned);
  const shown = config.screens.find((screen) => screen.id === state.screen);
  const unused = schema.screenTypes.filter((type) => !config.screens.some((screen) => screen.type === type.id));
  const brightness = schema.groups.find((group) => group.id === "display").fields.find((item) => item.key === "brightness");
  const choose = (id) => () => display(id);
  return [
    viewPreview(),
    viewNews(),
    asleep && h("p", { class: "now" }, state.mode === "NIGHT_CLOCK" ? "Le cadre est en mode nuit." : "L'écran du cadre est éteint."),
    asleep && h("div", { class: "actions" }, h("button", { class: "primary", onclick: () => act("wake") }, "Rallumer")),
    state.safeMode && h("p", { class: "warning" }, "Mode sans échec : l'affichage a planté plusieurs fois de suite."),
    state.safeMode && h("div", { class: "actions" }, h("button", { class: "primary", onclick: () => act("leaveSafeMode") }, "Reprendre l'affichage normal")),
    h("div", { class: "tiles" },
      tile("rotation", schema.rotationIcon, "Défilement", pinned ? "À tour de rôle" : shown && name(shown), choose(""),
        { "aria-pressed": String(!pinned) }),
      config.screens.map((screen) => tile(screen.id, typeOf(screen).icon, name(screen),
        state.problems[screen.id] ? "À régler" : distinction(screen), choose(screen.id), { "aria-pressed": String(screen === pinned) })),
      // Le premier écran d'un type s'appelle toujours ainsi : une fois ajouté, sa touche garde le même identifiant.
      unused.map((type) => tile(`${type.id}-1`, type.icon, type.label, "Ajouter", () => addScreen(type, true), { class: "unused" }))),
    !asleep && (!pinned || typeOf(pinned).plays) && h("div", { class: "controls" },
      h("button", { id: "previous", "aria-label": "Précédent", onclick: () => act("previous") }, "‹"),
      h("button", { id: "pause", onclick: () => act(state.paused ? "resume" : "pause") }, state.paused ? "Reprendre" : "Pause"),
      h("button", { id: "next", "aria-label": "Suivant", onclick: () => act("next") }, "›")),
    pinned && state.problems[pinned.id] && h("p", { class: "warning now" }, state.problems[pinned.id]),
    pinned && screenFields(pinned, typeOf(pinned).fields),
    h("div", { class: "card" }, field(brightness, config.display.brightness, (value) => save({ display: { brightness: value } }))),
  ];
}

/** Une nouvelle version attend un accord, ou s'installe. Rien à dire si le cadre s'en occupera tout seul. */
function viewNews() {
  const { waiting, alone, busy, status, trouble } = state.update;
  return waiting && (busy || !alone) && h("div", { class: "card news" },
    h("p", {}, busy ? status : `Nouvelle ${waiting}`, trouble && h("small", { class: "warning" }, trouble)),
    !busy && h("button", { id: "news-install", class: "primary", onclick: () => act("installUpdate") }, "Installer"));
}

/** Android passe alors devant l'appli pour demander un accord : le cadre ne montre plus rien, mais il n'est pas éteint. */
const isInstalling = () => state.update.waiting && state.update.busy;

/** Ce que montre le cadre, gardé en haut de la page : on voit l'effet de chaque réglage sans quitter le doigt des yeux. */
function viewPreview() {
  const [width, height] = (state.device.screen.match(/\d+/g) ?? [16, 10]).map(Number);
  const dark = isDark();
  const visible = !dark && previewUrl;
  return h("div", { class: "stage" }, h("div", { class: "frame", style: `--ratio: ${width / height}` },
    h("div", {},
      h("img", { alt: "Ce que montre le cadre en ce moment", src: visible, hidden: !visible }),
      h("span", { hidden: visible }, isInstalling() ? "Mise à jour…" : dark ? "Écran éteint" : "Aperçu…"))));
}

/** Écran noir ou coupé : rien à photographier. */
const isDark = () => state.mode === "BLACK" || state.mode === "NIGHT_OFF";

/** Grande touche pour un mode du cadre, comme dans le menu de l'écran tactile. */
function tile(id, path, label, hint, onclick, attributes) {
  return h("button", { id: `mode-${id}`, onclick, ...attributes }, icon(path), h("span", {}, label), hint && h("small", {}, hint));
}

function viewScreens() {
  const screen = config.screens.find((item) => item.id === editing);
  if (screen) return viewScreen(screen);
  const screens = config.screens;
  const move = (from, to) => () => {
    const list = [...screens];
    list.splice(to, 0, ...list.splice(from, 1));
    save({ screens: list });
  };
  return [
    h("h1", {}, "Écrans"),
    h("p", { class: "hint" }, "Ils défilent dans cet ordre."),
    screens.length > 0 && h("div", { class: "card" }, screens.map((item, i) => h("div", { class: "screen" },
      h("button", { onclick: () => edit(item.id) }, icon(typeOf(item).icon), h("span", {}, name(item), problem(item) ?? subtitle(item))),
      h("button", { class: "plain move", "aria-label": `Monter ${name(item)}`, disabled: i === 0, onclick: move(i, i - 1) }, "↑"),
      h("button", { class: "plain move", "aria-label": `Descendre ${name(item)}`, disabled: i === screens.length - 1, onclick: move(i, i + 1) }, "↓")))),
    h("h2", {}, "Ajouter"),
    h("div", { class: "results" }, schema.screenTypes.map((type) =>
      h("button", { onclick: () => addScreen(type, false) }, icon(type.icon), h("span", {}, h("strong", {}, type.label), h("small", {}, type.about))))),
  ];
}

function viewScreen(screen) {
  const type = typeOf(screen);
  return [
    h("button", { class: "plain", onclick: () => edit(null) }, "‹ Écrans"),
    h("h1", {}, name(screen)),
    h("p", { class: "hint" }, type.about),
    problem(screen) && h("p", { class: "warning" }, state.problems[screen.id]),
    screenFields(screen, type.fields),
    screenFields(screen, schema.commonFields),
    h("div", { class: "actions" },
      h("button", { class: "primary", onclick: () => { display(screen.id); open("now"); } }, "Afficher maintenant"),
      h("button", { class: "danger", onclick: () => removeScreen(screen) }, "Supprimer")),
  ];
}

/** Les réglages d'un écran qui ont un sens avec ses choix actuels, ou rien s'il n'en a aucun. */
function screenFields(screen, fields) {
  // Le cadre garde les valeurs qu'on ne lui envoie pas : deux réglages changés coup sur coup ne s'effacent donc pas.
  const change = (values) => save({ screens: config.screens.map(({ id, type }) => ({ id, type, ...(id === screen.id && values) })) });
  const useful = usefulFields(fields, screen);
  return useful.length > 0 && h("div", { class: "card" }, useful.map((item) => field(item, screen[item.key], (value) => change({ [item.key]: value }))));
}

/** Les réglages qui ont un sens avec les valeurs actuelles. Un réglage se cache avec celui dont il dépend. */
function usefulFields(fields, values) {
  const shows = ({ onlyIf }) => !onlyIf ||
    (onlyIf.values.includes(String(values[onlyIf.key])) && shows(fields.find((item) => item.key === onlyIf.key)));
  return fields.filter(shows);
}

function viewSettings() {
  return [
    h("h1", {}, "Réglages"),
    ...schema.groups.flatMap((group) => [
      h("h2", {}, group.label),
      h("div", { class: "card" }, usefulFields(group.fields, config[group.id]).map((item) =>
        field(item, config[group.id][item.key], (value) => saveSetting(group.id, item.key, value)))),
      group.id === "update" && viewUpdate(),
    ]),
  ];
}

/** La version qui tourne, celle qui attend, et de quoi ne pas attendre la prochaine recherche. */
function viewUpdate() {
  const { version, waiting, changes, status, trouble, hint, busy } = state.update;
  return h("div", { class: "update" },
    h("p", {}, `Sur ce cadre : ${version}. ${status}`),
    waiting && h("p", {}, h("strong", {}, `Nouvelle ${waiting}`)),
    changes.length > 0 && h("ul", {}, changes.map((change) => h("li", {}, change))),
    trouble && h("p", { class: "warning" }, trouble),
    !busy && h("div", { class: "actions" },
      waiting && h("button", { id: "install", class: "primary", onclick: () => act("installUpdate") }, "Installer"),
      h("button", { id: "search", onclick: () => act("searchUpdate") }, "Chercher maintenant")),
    hint && h("p", { class: "hint" }, hint));
}

function viewInfo() {
  const { device, photos, update } = state;
  const lines = [
    ["Android", `${device.android} (API ${device.api})`], ["Modèle", device.model], ["Processeur", device.chip],
    ["Système", device.firmware], ["Écran", device.screen], ["Navigateur intégré", device.webview],
    ["Mémoire", `${device.freeMb} Mo libres sur ${device.ramMb} Mo`],
    ["Cette appli", `${update.version}, ${device.appMb} Mo utilisés`],
    state.solid.rate > 0 && ["Horloges en relief", `${state.solid.rate} images par seconde, finesse ${state.solid.percent} %`],
    ["Photos", `${photos.count} ${photos.card ? "sur la carte SD" : "en mémoire interne"}`],
  ];
  if (photos.unreadable) lines.push(["Photos ignorées", `${photos.unreadable} au format HEIC, illisible sur cet Android`]);
  return [
    h("h1", {}, "Infos"),
    h("dl", { class: "card" }, lines.filter(Boolean).flatMap(([label, value]) => [h("dt", {}, label), h("dd", {}, value)])),
    state.lastCrash && h("h2", {}, "Dernière erreur"),
    state.lastCrash && h("pre", { class: "card" }, state.lastCrash),
  ];
}

const typeOf = (screen) => schema.screenTypes.find((type) => type.id === screen.type);
const name = (screen) => screen.name || typeOf(screen).label;
const subtitle = (screen) => {
  const text = [distinction(screen), !screen.enabled ? "Hors du défilement" : screen.name && typeOf(screen).label].filter(Boolean).join(" · ");
  return text && h("small", {}, text);
};

/** Ce qui distingue un écran des autres de même nom, comme `Config.distinction` : ce qu'il vaut pour le premier choix où ils diffèrent. */
function distinction(screen) {
  const namesakes = config.screens.filter((other) => other.type === screen.type && name(other) === name(screen));
  const item = typeOf(screen).fields.find(({ kind, key }) => kind === "choice" && namesakes.some((other) => other[key] !== screen[key]));
  return item?.options.find((option) => option.value === screen[item.key]).label;
}

const problem = (screen) => (state.problems[screen.id] ? h("small", { class: "warning" }, state.problems[screen.id]) : null);

function edit(id) {
  editing = id;
  scrollTo(0, 0);
  render();
}

/** Ajoute un écran, puis l'affiche sur le cadre (`show`) ou ouvre ses réglages. */
async function addScreen(type, show) {
  // On cherche souvent à régler un écran qu'on a déjà : un second du même type doit être voulu.
  const twin = config.screens.find((screen) => screen.type === type.id);
  if (twin && !confirm(`Tu as déjà l'écran « ${name(twin)} ». Un second ne sert que si tu le règles autrement. En ajouter un ?`)) return;
  const taken = new Set(config.screens.map((screen) => screen.id));
  let number = 1;
  while (taken.has(`${type.id}-${number}`)) number++;
  const id = `${type.id}-${number}`;
  const change = { screens: [...config.screens, { id, type: type.id }] };
  await (show ? display(id, change) : save(change));
  if (!config.screens.some((screen) => screen.id === id)) toast("Nombre maximum d'écrans atteint");
  else if (!show) edit(id);
}

function removeScreen(screen) {
  if (!confirm(`Supprimer « ${name(screen)} » ?`)) return;
  editing = null;
  save({ screens: config.screens.filter((item) => item.id !== screen.id) });
}

async function saveSetting(group, key, value) {
  await save({ [group]: { [key]: value } });
  // Après un changement de code, ce téléphone doit garder l'accès.
  if (group === "remote" && key === "pin" && config.remote.pin === value) {
    code = value;
    localStorage.setItem("code", value);
    await refreshState();
    render();
  }
}

// ---------------------------------------------------------------- Un réglage, selon son type

let fieldCount = 0;

/** Champs qu'on remplit : tant que l'un d'eux est ouvert, la page ne se redessine pas toute seule. */
const TYPED = 'input:not([type="radio"], [type="checkbox"], [type="range"]), select';

function field(description, value, change) {
  const id = `champ-${++fieldCount}`;
  const { kind, label, help, options } = description;
  const option = options?.find((item) => item.value === value);
  const pictured = Boolean(option?.image || option?.color);
  const wide = pictured || ["slider", "text", "url", "place"].includes(kind);
  const input = (pictured ? pictures : INPUTS[kind])(description, value, change, id);
  const current = kind === "slider" ? `${value} ${description.unit}` : kind === "place" ? value.name : pictured ? option.label : "";
  const heading = h("div", { class: "heading" },
    pictured ? h("span", { id }, label) : h("label", { for: id }, label), current && h("output", { for: id }, current));
  return h("div", { class: wide ? "field wide" : "field" }, heading, input, help && h("p", { class: "help" }, help));
}

const INPUTS = {
  toggle: (_, value, change, id) => h("input", { id, type: "checkbox", role: "switch", checked: value, onchange: (event) => change(event.target.checked) }),

  slider: ({ min, max, step, unit }, value, change, id) => h("input", {
    id, type: "range", min, max, step, value,
    oninput: (event) => {
      dragging = true;
      event.target.closest(".field").querySelector("output").textContent = `${event.target.value} ${unit}`;
    },
    onchange: (event) => {
      dragging = false;
      change(Number(event.target.value));
    },
  }),

  choice: ({ options }, value, change, id) => select(id, options, value, change),

  text: ({ hint }, value, change, id) => typed(id, { type: "text", placeholder: hint }, value, change),
  // Pas de type="url" : le navigateur refuserait « 192.168.1.20:3000 », que le cadre sait compléter.
  url: ({ hint }, value, change, id) =>
    typed(id, { type: "text", inputmode: "url", placeholder: hint, autocapitalize: "off", autocorrect: "off", spellcheck: "false" }, value, change),
  pin: (_, value, change, id) => typed(id, { type: "text", inputmode: "numeric", pattern: "[0-9]{4,8}", size: 8 }, value, change),
  time: (_, value, change, id) => typed(id, { type: "time", required: true }, value, change),

  /** Dossiers réellement présents sur la carte, demandés au cadre. */
  folder: (_, value, change, id) => {
    const everything = { value: "", label: "Toute la carte" };
    const list = select(id, value ? [everything, { value, label: value }] : [everything], value, change);
    get("/api/folders").then(({ folders }) => {
      const all = [...new Set([...folders, value])].filter(Boolean).sort();
      list.replaceWith(select(id, [everything, ...all.map((path) => ({ value: path, label: path }))], value, change));
    }).catch(fail);
    return list;
  },

  place: (_, value, change, id) => {
    const results = h("div", { class: "results" });
    const input = h("input", { id, type: "search", placeholder: "Chercher une ville", autocomplete: "off", enterkeyhint: "search" });
    const search = async (event) => {
      event.preventDefault();
      if (!input.value.trim()) return;
      results.replaceChildren(h("p", { class: "hint" }, "Recherche…"));
      try {
        const { places } = await get(`/api/places?q=${encodeURIComponent(input.value.trim())}`);
        results.replaceChildren(...places.map((place) => h("button", { type: "button", onclick: () => change(place) }, `${place.name} — ${place.details}`)));
        if (!places.length) results.replaceChildren(h("p", { class: "hint" }, "Aucune ville trouvée."));
      } catch (error) {
        results.replaceChildren();
        fail(error);
      }
    };
    return h("form", { onsubmit: search }, input, results);
  },
};

/** Un choix qui se montre : une galerie d'images, ou des pastilles de couleur. */
function pictures({ options }, value, change, id) {
  return h("div", { class: options.some((option) => option.image) ? "gallery" : "swatches", role: "radiogroup", "aria-labelledby": id },
    options.map((option) => h("label", {},
      h("input", {
        type: "radio", id: `${id}-${option.value}`, name: `${id}-choix`, checked: option.value === value, "aria-label": option.label,
        onchange: () => change(option.value),
      }),
      option.image ? h("img", { src: option.image, alt: "", width: 480, height: 300 }) : h("i", { style: `background: ${option.color}` }),
      option.image && h("span", {}, option.label))));
}

function select(id, options, value, change) {
  return h("select", { id, onchange: (event) => change(event.target.value) },
    options.map((option) => h("option", { value: option.value, selected: option.value === value }, option.label)));
}

/** Champ à taper : enregistré quand on le quitte, et seulement si la saisie est valable. */
function typed(id, attributes, value, change) {
  return h("input", {
    id, ...attributes, value,
    onchange: async (event) => {
      if (!event.target.reportValidity()) return;
      const before = config.revision;
      await change(event.target.value);
      if (config.revision === before && event.target.value.trim() !== value) toast("Le cadre n'a pas accepté cette valeur.");
    },
    onkeydown: (event) => event.key === "Enter" && event.target.blur(),
  });
}

// ---------------------------------------------------------------- Démarrage

async function load() {
  if (!code) return renderLogin();
  try {
    [schema, config, state] = await Promise.all([get("/api/schema"), get("/api/config"), get("/api/state")]);
    localStorage.setItem("code", code);
    heardAt = Date.now();
    version = state.update.installed;
    render();
    refreshPreview();
    announceUpdate();
  } catch (error) {
    if (error.status === 401) {
      code = "";
      localStorage.removeItem("code");
      renderLogin("Code incorrect.");
    } else {
      page.replaceChildren(h("h1", {}, "Cadre injoignable"), h("p", { class: "hint" }, error.message),
        h("div", { class: "actions" }, h("button", { class: "primary", onclick: load }, "Réessayer")));
    }
  }
}

/** Quand la page s'est rechargée parce que l'appli a changé de version, autant le dire. */
function announceUpdate() {
  const before = sessionStorage.getItem("version");
  sessionStorage.setItem("version", version);
  if (before && before !== String(version)) toast(`Le cadre est à jour : ${state.update.version}.`);
}

/** Suit les changements faits sur le cadre, sans redessiner pendant que l'utilisateur remplit un champ. */
async function follow() {
  if (document.hidden || !config || !code) return;
  const summary = () => JSON.stringify([config.revision, state.screen, state.mode, state.paused, state.problems, state.safeMode, state.update]);
  const before = summary();
  await refreshState();
  if (!code) return;
  const typing = dragging || (page.contains(document.activeElement) && document.activeElement.matches(TYPED));
  if (state.update.installed !== version && !typing) return location.reload(); // la nouvelle version a peut-être une nouvelle page
  if (before !== summary() && !typing) render();
  refreshPreview();
}

(function again() {
  setTimeout(() => follow().finally(again), state?.update.busy ? BUSY_EVERY_MS : STATE_EVERY_MS);
})();

load();
