// Télécommande du cadre. Aucune bibliothèque : la page est servie par le cadre et doit marcher sans Internet.
// Les formulaires sont construits à partir de /api/schema : un réglage ajouté dans l'appli apparaît ici tout seul.

const STATE_EVERY_MS = 4000;

const page = document.getElementById("page");
const tabs = document.getElementById("tabs");

const TABS = [["now", "À l'écran"], ["screens", "Écrans"], ["settings", "Réglages"], ["info", "Infos"]];

let code = readCode();
let schema, config, state;
let tab = "now";
let editing = null; // identifiant de l'écran en cours de réglage
let previewUrl = null;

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
}

async function act(action) {
  try {
    await call("POST", "/api/action", { action });
    await new Promise((done) => setTimeout(done, 700)); // le temps du fondu, pour un aperçu à jour
    await refreshState();
    render();
  } catch (error) {
    fail(error);
  }
}

async function refreshState() {
  try {
    state = await get("/api/state");
    if (state.revision !== config.revision) config = await get("/api/config");
  } catch (error) {
    fail(error);
  }
}

async function refreshPreview() {
  const image = document.querySelector(".frame img");
  if (!image) return;
  try {
    const picture = await (await call("GET", "/api/preview.jpg")).blob();
    if (previewUrl) URL.revokeObjectURL(previewUrl);
    previewUrl = URL.createObjectURL(picture);
    image.src = previewUrl;
    image.hidden = false;
    image.nextElementSibling.hidden = true;
  } catch {
    image.hidden = true;
    image.nextElementSibling.hidden = false;
  }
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

function render() {
  if (!code) return renderLogin();
  tabs.hidden = false;
  tabs.replaceChildren(...TABS.map(([id, label]) =>
    h("button", { "aria-current": tab === id ? "page" : null, onclick: () => open(id) }, label)));
  const views = { now: viewNow, screens: viewScreens, settings: viewSettings, info: viewInfo };
  page.replaceChildren(...views[tab]().filter(Boolean));
  if (tab === "now") refreshPreview();
}

function open(id) {
  tab = id;
  editing = null;
  scrollTo(0, 0);
  render();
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
  const [width, height] = (state.device.screen.match(/\d+/g) ?? [16, 10]).map(Number);
  const asleep = state.mode !== "DAY";
  const shown = config.screens.find((screen) => screen.id === state.screen);
  const brightness = schema.groups.find((group) => group.id === "display").fields.find((field) => field.key === "brightness");
  const choose = (id) => () => save({ pinned: id });
  return [
    h("div", { class: "frame", style: `--ratio: ${width} / ${height}` },
      h("div", {}, h("img", { alt: "Ce que montre le cadre en ce moment", hidden: true }), h("span", {}, asleep ? "Écran en veille" : "Aperçu…"))),
    h("p", { class: "now" }, state.mode === "NIGHT_CLOCK" ? "Le cadre est en mode nuit." : asleep ? "L'écran du cadre est éteint." : shown ? `En ce moment : ${name(shown)}` : ""),
    state.safeMode && h("p", { class: "warning" }, "Mode sans échec : l'affichage a planté plusieurs fois de suite."),
    state.safeMode && h("div", { class: "actions" }, h("button", { class: "primary", onclick: () => act("leaveSafeMode") }, "Reprendre l'affichage normal")),
    asleep
      ? h("div", { class: "actions" }, h("button", { class: "primary", onclick: () => act("wake") }, "Rallumer"))
      : h("div", { class: "controls" },
        h("button", { "aria-label": "Précédent", onclick: () => act("previous") }, "‹"),
        h("button", { onclick: () => act(state.paused ? "resume" : "pause") }, state.paused ? "Reprendre" : "Pause"),
        h("button", { "aria-label": "Suivant", onclick: () => act("next") }, "›")),
    h("div", { class: "card" }, field(brightness, config.display.brightness, (value) => save({ display: { brightness: value } }))),
    h("h2", {}, "Afficher"),
    h("div", { class: "choices" },
      h("button", { "aria-pressed": String(config.pinned === ""), onclick: choose("") },
        h("span", {}, "Défilement", h("small", {}, "Tous les écrans, à tour de rôle"))),
      config.screens.map((screen) => h("button", { "aria-pressed": String(config.pinned === screen.id), onclick: choose(screen.id) },
        h("span", {}, name(screen), problem(screen))))),
  ];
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
      h("button", { onclick: () => edit(item.id) }, name(item),
        problem(item) ?? subtitle(item)),
      h("button", { class: "plain move", "aria-label": `Monter ${name(item)}`, disabled: i === 0, onclick: move(i, i - 1) }, "↑"),
      h("button", { class: "plain move", "aria-label": `Descendre ${name(item)}`, disabled: i === screens.length - 1, onclick: move(i, i + 1) }, "↓")))),
    h("h2", {}, "Ajouter"),
    h("div", { class: "results" }, schema.screenTypes.map((type) =>
      h("button", { onclick: () => addScreen(type) }, h("strong", {}, type.label), h("br"), h("small", { class: "hint" }, type.about)))),
  ];
}

function viewScreen(screen) {
  const type = typeOf(screen);
  const change = (values) => save({ screens: config.screens.map((item) => (item.id === screen.id ? { ...item, ...values } : item)) });
  return [
    h("button", { class: "plain", onclick: () => edit(null) }, "‹ Écrans"),
    h("h1", {}, name(screen)),
    h("p", { class: "hint" }, type.about),
    problem(screen) && h("p", { class: "warning" }, state.problems[screen.id]),
    h("div", { class: "card" }, type.fields.map((item) => field(item, screen[item.key], (value) => change({ [item.key]: value })))),
    h("div", { class: "actions" },
      h("button", { class: "primary", onclick: () => { save({ pinned: screen.id }); toast("Affiché sur le cadre"); } }, "Afficher maintenant"),
      h("button", { class: "danger", onclick: () => removeScreen(screen) }, "Supprimer")),
  ];
}

function viewSettings() {
  return [
    h("h1", {}, "Réglages"),
    ...schema.groups.flatMap((group) => [
      h("h2", {}, group.label),
      h("div", { class: "card" }, group.fields.map((item) =>
        field(item, config[group.id][item.key], (value) => saveSetting(group.id, item.key, value)))),
    ]),
  ];
}

function viewInfo() {
  const { device, photos } = state;
  const lines = [
    ["Android", `${device.android} (API ${device.api})`], ["Modèle", device.model], ["Processeur", device.chip],
    ["Système", device.firmware], ["Écran", device.screen], ["Navigateur intégré", device.webview],
    ["Mémoire", `${device.freeMb} Mo libres sur ${device.ramMb} Mo`],
    ["Cette appli", `version ${device.app}, ${device.appMb} Mo utilisés`],
    ["Photos", `${photos.count} ${photos.card ? "sur la carte SD" : "en mémoire interne"}`],
  ];
  if (photos.unreadable) lines.push(["Photos ignorées", `${photos.unreadable} au format HEIC, illisible sur cet Android`]);
  return [
    h("h1", {}, "Infos"),
    h("dl", { class: "card" }, lines.flatMap(([label, value]) => [h("dt", {}, label), h("dd", {}, value)])),
    state.lastCrash && h("h2", {}, "Dernière erreur"),
    state.lastCrash && h("pre", { class: "card" }, state.lastCrash),
  ];
}

const typeOf = (screen) => schema.screenTypes.find((type) => type.id === screen.type);
const name = (screen) => screen.name || typeOf(screen).label;
const subtitle = (screen) => {
  const text = !screen.enabled ? "Hors du défilement" : screen.name ? typeOf(screen).label : null;
  return text && h("small", {}, text);
};
const problem = (screen) => (state.problems[screen.id] ? h("small", { class: "warning" }, state.problems[screen.id]) : null);

function edit(id) {
  editing = id;
  scrollTo(0, 0);
  render();
}

async function addScreen(type) {
  const before = new Set(config.screens.map((screen) => screen.id));
  await save({ screens: [...config.screens, { type: type.id }] });
  const added = config.screens.find((screen) => !before.has(screen.id));
  if (added) edit(added.id);
  else toast("Nombre maximum d'écrans atteint");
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

function field(description, value, change) {
  const id = `champ-${++fieldCount}`;
  const { kind, label, help } = description;
  const wide = ["slider", "text", "url", "place"].includes(kind);
  const input = INPUTS[kind](description, value, change, id);
  const current = kind === "slider" ? `${value} ${description.unit}` : kind === "place" ? value.name : "";
  const heading = h("div", { class: "heading" }, h("label", { for: id }, label), current && h("output", { for: id }, current));
  return h("div", { class: wide ? "field wide" : "field" }, heading, input, help && h("p", { class: "help" }, help));
}

const INPUTS = {
  toggle: (_, value, change, id) => h("input", { id, type: "checkbox", role: "switch", checked: value, onchange: (event) => change(event.target.checked) }),

  slider: ({ min, max, step, unit }, value, change, id) => h("input", {
    id, type: "range", min, max, step, value,
    oninput: (event) => { event.target.closest(".field").querySelector("output").textContent = `${event.target.value} ${unit}`; },
    onchange: (event) => change(Number(event.target.value)),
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
    render();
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

/** Suit les changements faits sur le cadre, sans redessiner pendant que l'utilisateur remplit un champ. */
setInterval(async () => {
  if (document.hidden || !config || !code) return;
  const before = JSON.stringify([config.revision, state.screen, state.mode, state.paused, state.problems, state.safeMode]);
  await refreshState();
  if (!code) return;
  const after = JSON.stringify([config.revision, state.screen, state.mode, state.paused, state.problems, state.safeMode]);
  const busy = page.contains(document.activeElement) && document.activeElement.matches("input, select");
  if (before !== after && !busy) render();
  else if (tab === "now") refreshPreview();
}, STATE_EVERY_MS);

load();
