// compose-cast in a browser (ADR 0066): the shell of app-shell, small. Uses the app's endpoints
// (/brand, /navigation, /screens, /updates, /events) and plays documents with the community Wasm player.
const base = location.pathname.replace(/\/play\/?$/, "");
const query = new URLSearchParams(location.search);
// The page may answer the password form's POST (ADR 0068): make a reload a plain GET. A frame keeps its
// `#password=…`, which it needs again; a tab has the cookie, so the password leaves the address bar.
history.replaceState(null, "", location.pathname + location.search + (window.top === window ? "" : location.hash));
// The pass of a locked server (ADR 0069), sent with every request: a frame on another site has no cookies.
const pass = document.body.dataset.pass;
const request = (path, options = {}) => fetch(base + path, {
  ...options, headers: { ...options.headers, ...(pass && { "X-Composecast-Pass": pass }) },
}).then((response) => {
  if (response.status === 401) location.reload(); // the password changed or the pass expired
  return response;
});
const $ = (id) => document.getElementById(id);
const dark = query.get("theme") ? query.get("theme") === "dark" : matchMedia("(prefers-color-scheme: dark)").matches;
const framed = query.get("frame") !== "0" && innerWidth > 600;
const icons = await fetch("/play/icons.json").then((r) => r.json()).catch(() => ({}));

const PHONE = { width: 411, height: 891 };
let player = null;
let tabs = []; // [{ id, label, icon, stack: ["screen?x=1"] }]; one unnamed tab without a navigation
let selected = 0;
let shown = null; // { path, bytes, chrome, title }
let loadSeq = 0;
let liveSocket = null;
let target = null; // the last /updates message
let phoneScale = 1;

document.body.classList.toggle("dark", dark);
document.body.classList.toggle("framed", framed);

// ---- layout ----

function layout() {
  phoneScale = framed ? Math.min(1, (innerHeight - 48) / PHONE.height, (innerWidth - 48) / PHONE.width) : 1;
  if (framed) {
    $("phone").style.width = PHONE.width + "px";
    $("phone").style.height = PHONE.height + "px";
    $("phone").style.flex = "none";
    $("phone").style.transform = `scale(${phoneScale})`;
  }
}

function icon(name, label) {
  const button = document.createElement("button");
  button.className = "icon";
  button.setAttribute("aria-label", label);
  if (icons[name]) button.append(svg(icons[name]));
  else button.textContent = label;
  return button;
}

function svg(path) {
  const el = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  el.setAttribute("viewBox", "0 0 24 24");
  const p = document.createElementNS("http://www.w3.org/2000/svg", "path");
  p.setAttribute("d", path);
  el.append(p);
  return el;
}

function drawChrome() {
  const stack = tabs[selected].stack;
  const toolbar = shown?.chrome.toolbar ?? {};
  const bar = $("topbar");
  bar.hidden = !shown || toolbar.hidden === true;
  bar.replaceChildren();
  if (stack.length > 1 && toolbar.navigation !== "none") {
    const close = toolbar.navigation === "close";
    const back = icon(close ? "close" : "arrow_back", close ? "Close" : "Back");
    back.onclick = pop;
    bar.append(back);
  }
  const title = document.createElement("div");
  title.id = "title";
  title.textContent = shown?.title ?? "";
  bar.append(title);
  for (const item of toolbar.actions ?? []) {
    const button = icon(item.icon, item.label);
    button.onclick = () => perform(item.action);
    bar.append(button);
  }
  const nav = $("tabs");
  nav.hidden = tabs.length < 2 || shown?.chrome.bottomBar === false;
  nav.replaceChildren(...tabs.map((tab, i) => {
    const button = document.createElement("button");
    button.setAttribute("role", "tab");
    button.setAttribute("aria-selected", String(i === selected));
    if (icons[tab.icon]) button.append(svg(icons[tab.icon]));
    const label = document.createElement("span");
    label.textContent = tab.label;
    button.append(label);
    button.onclick = () => {
      if (i === selected) tab.stack.length = 1;
      selected = i;
      show();
    };
    return button;
  }));
}

function status(text, retry) {
  const el = $("status");
  el.hidden = text === null;
  el.replaceChildren(text ?? "");
  if (retry) {
    const button = document.createElement("button");
    button.textContent = "Retry";
    button.onclick = retry;
    el.append(button);
  }
}

// ---- loading ----

const json = async (path) => {
  const response = await request(path, { cache: "no-cache" });
  if (!response.ok) throw new Error(`HTTP ${response.status}`);
  return response.json();
};
const headerText = (response, name) => {
  const value = response.headers.get(name);
  return value === null ? null : decodeURIComponent(value.replace(/\+/g, " "));
};

/** Brand, navigation and the first screen. [keep] = a publish: unchanged tabs keep their stacks. */
async function start(keep) {
  const seq = ++loadSeq;
  if (!keep) status("…");
  try {
    const [brand, navigation] = await Promise.all([json("/brand").catch(() => ({})), json("/navigation").catch(() => ({}))]);
    if (seq !== loadSeq) return;
    applyBrand(brand);
    const items = navigation.items ?? [];
    const home = query.get("screen") ?? brand.homeScreen ?? "main";
    const next = (items.length ? items : [{ id: "", label: "", icon: "", screen: home }]).map((item) => {
      const root = path(item.screen, item.params);
      const old = keep && tabs.find((t) => t.id === item.id && t.stack[0] === root);
      return { id: item.id, label: item.label, icon: item.icon, stack: old ? old.stack : [root] };
    });
    // A live link may open another screen than the tabs do: on top of the first tab.
    const wanted = query.get("screen") ?? target?.screen;
    if (!keep && wanted && items.length) {
      const tab = next.findIndex((t) => t.stack[0] === wanted);
      if (tab < 0) next[0].stack.push(wanted);
      selected = Math.max(tab, 0);
    } else {
      const id = keep ? tabs[selected]?.id : undefined;
      selected = Math.max(0, next.findIndex((t) => t.id === id));
    }
    tabs = next;
    await show(keep);
  } catch (error) {
    if (seq === loadSeq) status(`Cannot reach the app (${error.message})`, () => start(false));
  }
}

function applyBrand(brand) {
  const pick = (light, darkColor, fallback) => (dark ? darkColor ?? fallback : light) ?? null;
  const set = (name, value) => value && $("phone").parentElement.style.setProperty(name, cssColor(value));
  set("--bg", pick(brand.backgroundColor, brand.darkBackgroundColor, "#141218"));
  set("--fg", pick(brand.textColor ?? "#1C1B1F", brand.darkTextColor, "#E6E0E9"));
  set("--accent", pick(brand.primaryColor, brand.darkPrimaryColor, brand.primaryColor));
  document.title = brand.name ?? "compose-cast";
}
/** `#AARRGGBB` → CSS `#RRGGBBAA`. */
const cssColor = (c) => (c.length === 9 ? `#${c.slice(3)}${c.slice(1, 3)}` : c);

/** Shows the top of the selected tab's stack. [quiet] = refresh: no spinner, nothing when unchanged. */
async function show(quiet = false) {
  const seq = ++loadSeq;
  const current = tabs[selected].stack.at(-1);
  liveSocket?.close();
  if (!quiet && shown?.path !== current) status("");
  try {
    const response = await request(`/screens/${current}`, { cache: "no-cache" });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    const bytes = new Uint8Array(await response.arrayBuffer());
    if (seq !== loadSeq) return;
    const next = {
      path: current,
      bytes,
      title: headerText(response, "X-Composecast-Screen-Title") ?? "",
      chrome: JSON.parse(headerText(response, "X-Composecast-Screen-Chrome") ?? "{}"),
    };
    const same = quiet && shown?.path === current && equal(shown.bytes, bytes);
    shown = next;
    drawChrome();
    if (!same) await play(bytes);
    if (seq !== loadSeq) return;
    status(null);
    if (response.headers.get("X-Composecast-Live")) openLive(current, Number(response.headers.get("X-Composecast-Live")));
  } catch (error) {
    if (seq !== loadSeq || error.name === "AbortError") return;
    if (!quiet) status(`Cannot show this screen (${error.message})`, () => show());
  }
}

async function play(bytes) {
  const host = $("host");
  if (!player) {
    player = RcCmp.createPlayer(host, {
      // 3D operations are opt-in in this player (model3d, T-105); its page lies next to its script.
      playerUrl: new URL("index.html?extensions=3d", $("player").src).href,
      width: host.clientWidth, height: host.clientHeight, density: 1, theme: dark ? "dark" : "light",
      lenient: true, handoffDelayMs: 0, onEvent,
    });
    new ResizeObserver(() => player.resize(host.clientWidth, host.clientHeight)).observe(host);
  }
  await player.loadFromArrayBuffer(bytes);
}

const equal = (a, b) => a.length === b.length && a.every((x, i) => x === b[i]);

// ---- WebSockets ----

/** Keeps a socket open, waiting 1 s, 2 s … 15 s between attempts, until [closed] returns true. */
function connect(path, onMessage, closed = () => false) {
  let socket;
  let wait = 1000;
  let stopped = false;
  const open = () => {
    if (stopped || closed()) return;
    const url = new URL(location.origin.replace(/^http/, "ws") + base + path);
    if (pass) url.searchParams.set("composecast_pass", pass);
    socket = new WebSocket(url);
    socket.binaryType = "arraybuffer";
    socket.onmessage = (event) => { wait = 1000; onMessage(event.data); };
    socket.onclose = () => { setTimeout(open, wait); wait = Math.min(wait * 2, 15000); };
  };
  open();
  return { close() { stopped = true; socket?.close(); } };
}

/** The player takes whole documents only, so every update of a live screen is fetched whole. */
function openLive(current, everyMs) {
  const [id, params] = current.split("?");
  let timer = null;
  let first = true;
  liveSocket = connect(`/screens/${id}/live${params ? "?" + params : ""}`, (data) => {
    if (first) {
      first = false;
      if (equal(shown.bytes, new Uint8Array(data))) return;
    }
    timer ??= setTimeout(async () => {
      timer = null;
      const response = await request(`/screens/${current}`, { cache: "no-cache" }).catch(() => null);
      if (!response?.ok || shown?.path !== current || tabs[selected].stack.at(-1) !== current) return;
      const bytes = new Uint8Array(await response.arrayBuffer());
      if (shown.path !== current || equal(shown.bytes, bytes)) return;
      shown.bytes = bytes;
      play(bytes).catch(() => {});
    }, Math.min(500, everyMs));
  });
}

/** Resolves with the first message, so the app starts from what the address shows now. */
const connected = new Promise((resolve) => {
  setTimeout(resolve, 1500);
  connect("/updates", (data) => {
    const next = JSON.parse(data);
    const previous = target;
    target = next;
    resolve();
    if (!previous) return;
    if (next.app !== previous.app || next.screen !== previous.screen) start(false);
    else if (next.revision !== previous.revision) start(true);
  });
});

// ---- actions ----

const enc = encodeURIComponent;
const path = (screen, params) => {
  const pairs = Object.entries(params ?? {}).map(([k, v]) => `${enc(k)}=${enc(v)}`);
  return enc(screen) + (pairs.length ? "?" + pairs.join("&") : "");
};

function pop() {
  const stack = tabs[selected].stack;
  if (stack.length > 1) stack.pop();
  show();
}

function onEvent(message) {
  if (message.type !== "cp-rc-host-named-action") return;
  const colon = message.name.indexOf(":");
  const kind = message.name.slice(0, colon);
  const rest = message.name.slice(colon + 1);
  const [name, search] = [rest.split("?")[0], rest.slice(rest.split("?")[0].length + 1)];
  // Form encoding, as `ActionCodec` writes it: a space is `+`.
  const decode = (text) => decodeURIComponent(text.replace(/\+/g, " "));
  const params = Object.fromEntries(search.split("&").filter(Boolean).map((pair) => {
    const at = pair.indexOf("=");
    return at < 0 ? [decode(pair), ""] : [decode(pair.slice(0, at)), decode(pair.slice(at + 1))];
  }));
  if (kind === "navigate") perform({ type: "navigate", screen: decode(name), params });
  else if (kind === "event") perform({ type: "event", name: decode(name), args: params }, message.value);
  else if (kind === "open_url") perform({ type: "open_url", url: rest });
  else if (kind === "reload") perform({ type: "reload" });
  else if (kind === "custom") snackbar(`Custom: ${rest}`);
}

/** A short message at the bottom, as the Android shell shows for a `custom` action. */
function snackbar(text) {
  const el = $("snackbar");
  el.textContent = text;
  el.hidden = false;
  clearTimeout(snackbar.timer);
  snackbar.timer = setTimeout(() => { el.hidden = true; }, 4000);
}

async function perform(action, value = null) {
  if (action.type === "navigate") {
    const params = await withInputs(action.params ?? {});
    if (!params) return;
    tabs[selected].stack.push(path(action.screen, params));
    show();
  } else if (action.type === "reload") {
    show();
  } else if (action.type === "open_url") {
    if (/^https?:/i.test(action.url)) open(action.url, "_blank", "noopener");
  } else if (action.type === "event") {
    const screen = decodeURIComponent(tabs[selected].stack.at(-1).split("?")[0]);
    const args = await withInputs(action.args ?? {});
    if (args) sendEvent({ name: action.name, args, value: value === null ? undefined : String(value), screen, clientId });
  }
}

async function sendEvent(event) {
  const seq = loadSeq;
  const response = await request("/events", {
    method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(event),
  }).catch(() => null);
  if (!response?.ok) return; // no webhook, too many events or not delivered: nothing to do next
  const reply = await response.json();
  // The app moved on meanwhile: a late answer must not navigate another screen.
  if (reply.action && seq === loadSeq) perform(reply.action);
}

/** This player draws text fields but cannot edit them: ask for each `{{inputs.x}}` when it is used. */
async function withInputs(values) {
  const out = {};
  const typed = {};
  for (const [key, raw] of Object.entries(values)) {
    let text = raw;
    for (const [placeholder, name] of raw.matchAll(/\{\{\s*inputs\.([\w-]+)\s*\}\}/g)) {
      typed[name] ??= await ask();
      if (typed[name] === null) return null;
      text = text.replace(placeholder, () => typed[name]);
    }
    out[key] = text;
  }
  return out;
}

function ask() {
  const dialog = $("ask");
  $("ask-text").value = "";
  dialog.returnValue = "cancel";
  dialog.showModal();
  return new Promise((resolve) => {
    dialog.addEventListener("close", () => resolve(dialog.returnValue === "ok" ? $("ask-text").value : null), { once: true });
  });
}
// Enter submits with the first button; the first one is Cancel.
$("ask-text").addEventListener("keydown", (event) => {
  if (event.key !== "Enter" || event.isComposing) return;
  event.preventDefault();
  $("ask").close("ok");
});

const clientId = (() => {
  const fresh = [...crypto.getRandomValues(new Uint8Array(16))].map((b) => b.toString(16).padStart(2, "0")).join("");
  try {
    const stored = localStorage.getItem("composecast.clientId") ?? fresh;
    localStorage.setItem("composecast.clientId", stored);
    return stored;
  } catch {
    return fresh; // storage blocked (a frame on another site)
  }
})();

layout();
addEventListener("resize", layout);
await connected;
start(false);
