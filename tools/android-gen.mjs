/* The Android app's content from index.html, never typed twice (docs/ANDROID-PLAN.md gate 7, critic G12).
   Reads the web app's own tables (top-level const literals, the :root and html.ui2 colour tokens, the tab bar's icons)
   and writes them as Kotlin into the app's build folder (generated, never committed). Gradle runs it before every
   compile (task pnGen in android/app/build.gradle.kts); a table that disappears or changes shape fails the build here,
   with its name, instead of drifting quietly.
   node tools/android-gen.mjs [--out <dir>] [--page index.html]   (default out: android/app/build/generated/pn) */
import fs from "node:fs";
import path from "node:path";
import vm from "node:vm";

const ROOT = path.resolve(path.dirname(new URL(import.meta.url).pathname), "..");
const arg = n => { const i = process.argv.indexOf("--" + n); return i > 0 ? process.argv[i + 1] : null; };
const PAGE = path.resolve(arg("page") || path.join(ROOT, "index.html"));
const OUT = path.resolve(arg("out") || path.join(ROOT, "android/app/build/generated/pn"));
const src = fs.readFileSync(PAGE, "utf8");
const fail = m => { console.error("android-gen: " + m); process.exit(1); };

/* ---------- top-level const statements, evaluated with nothing in scope ---------- */
/* From "const NAME" to its ";" at depth 0, skipping strings, template literals and comments. */
function statement(name) {
  const m = new RegExp("^const (?:[A-Za-z_$][\\w$]* = [^\\n]*?, )*?" + name + " = ", "m").exec(src)
    || new RegExp("^const " + name + " = ", "m").exec(src);
  if (!m) fail(`no top-level const ${name} in index.html`);
  let i = m.index, depth = 0;
  for (; i < src.length; i++) {
    const c = src[i];
    if (c === '"' || c === "'" || c === "`") { for (i++; i < src.length && src[i] !== c; i++) if (src[i] === "\\") i++; continue; }
    if (c === "/" && src[i + 1] === "/") { i = src.indexOf("\n", i); continue; }
    if (c === "/" && src[i + 1] === "*") { i = src.indexOf("*/", i) + 1; continue; }
    if ("([{".includes(c)) depth++;
    else if (")]}".includes(c)) depth--;
    else if (c === ";" && depth === 0) return src.slice(m.index, i + 1);
  }
  fail(`const ${name}: no end`);
}
/* Only literals pass: any name the table refers to is a ReferenceError in the empty context. */
function table(name) {
  const ctx = vm.createContext(Object.create(null));
  try { vm.runInContext(statement(name).replace(/^const /, "var "), ctx, { timeout: 1000 }); }
  catch (e) { fail(`const ${name} is no longer a plain literal (${e.message})`); }
  return JSON.parse(JSON.stringify(ctx[name]));
}

/* ---------- shapes: a change here is a change the app must follow ---------- */
const HEX = /^#[0-9A-Fa-f]{6}$/;
const need = (ok, what) => { if (!ok) fail(what); };
const PALETTE = table("PALETTE");
const DX_RING = table("DX_RING");
need(Array.isArray(DX_RING) && DX_RING.length === 4 && DX_RING.every(h => HEX.test(h)), "DX_RING: four #RRGGBB colours");
/* SPOT lives inside dxHome (not a top-level const): read its literal straight from the line */
const DX_SPOT = JSON.parse((/const SPOT = (\[\[[-\d, \[\]]+\]\]);/.exec(src) || [, "null"])[1]);
need(Array.isArray(DX_SPOT) && DX_SPOT.length >= 1 && DX_SPOT.every(s => Array.isArray(s) && s.length === 4 && s.every(Number.isInteger)), "SPOT in dxHome: [x, y, size, turn]…");
need(Array.isArray(PALETTE) && PALETTE.length >= 16 && PALETTE.every(h => HEX.test(h)), "PALETTE: a list of #RRGGBB colours (16+)");
const THEMES = table("THEMES");
need(THEMES && THEMES.midnight && Object.values(THEMES).every(t => typeof t.n === "string" && HEX.test(t.a) && HEX.test(t.b)),
  "THEMES: { key: { n, a: #hex, b: #hex } } with midnight");
const BG_BASE = table("BG_BASE"), BG_TINT = table("BG_TINT"), BG_GRAD = table("BG_GRAD");
need(HEX.test(BG_BASE) && HEX.test(BG_TINT) && Number.isInteger(BG_GRAD) && BG_GRAD >= 0 && BG_GRAD <= 100, "BG_BASE / BG_TINT / BG_GRAD");
const CB_ALPHA = table("CB_ALPHA");
need(typeof CB_ALPHA === "string" && CB_ALPHA.length === 32 && new Set(CB_ALPHA).size === 32, "CB_ALPHA: 32 different symbols");
const BK_SECRET = table("BK_SECRET");
need(Array.isArray(BK_SECRET) && BK_SECRET.every(k => typeof k === "string") && BK_SECRET.includes("rawgKey"), "BK_SECRET: a list of key names");
const STATES = table("STATES");
/* Edit's Pull and pictures (piece 2b): RAWG tag/genre names (`TAG_ALIAS`, `GMAP`), the shop region by time zone (`PX_TZ`),
   the PlayStation regions (`PS_NONE`, `PS_ARAB`, Sets of plain codes) and the store backdrops Auto-pick trusts (`ART_HERO_OK`) */
const setOf = name => {
  const m = new RegExp("^const " + name + " = new Set\\((\\[[^\\n]*?\\])\\);", "m").exec(src);
  need(m, `const ${name} = new Set([...]);`);
  const l = JSON.parse(m[1]);
  need(Array.isArray(l) && l.every(w => typeof w === "string"), `${name}: a list of codes`);
  return l;
};
const PS_NONE = setOf("PS_NONE"), PS_ARAB = setOf("PS_ARAB");
/* Prices (piece 4, `pxCard`, 2-edit.md §7b): how often, each region's currency, the pegged Gulf rates until the helper's,
   currencies with no cents, where the eShop sells, the PS Plus tiers, the regions' names, the stores' names and logos */
const PX_GAP = table("PX_GAP"), PX_RELOOK = (() => { const c = vm.createContext(Object.create(null)); vm.runInContext(statement("PX_GAP").replace(/^const /, "var "), c); return c.PX_RELOOK; })();
const PX_CUR = table("PX_CUR"), FX_PEG = table("FX_PEG"), PX_ZD = setOf("PX_ZD"), NS_OK = setOf("NS_OK"), PS_PLUS = table("PS_PLUS");
const PX_REGIONS = table("PX_REGIONS"), PX_NAME = table("PX_NAME"), PX_LOGO = table("PX_LOGO");
need(Number.isInteger(PX_GAP) && Number.isInteger(PX_RELOOK), "PX_GAP, PX_RELOOK: whole ms");
need(Object.values(PX_CUR).every(c => /^[A-Z]{3}$/.test(c)) && Object.values(FX_PEG).every(v => typeof v === "number" && v > 0), "PX_CUR: { cc: CUR }, FX_PEG: { CUR: rate }");
need(Array.isArray(PS_PLUS) && PS_PLUS.length === 4 && Array.isArray(PX_REGIONS) && PX_REGIONS.every(r => r.length === 2), "PS_PLUS: 4 names, PX_REGIONS: [cc, name]…");
need(["st", "ps", "ns"].every(k => typeof PX_NAME[k] === "string" && typeof PX_LOGO[k] === "string" && /^M[\d.\-\s\w,]+$/i.test(PX_LOGO[k])), "PX_NAME / PX_LOGO: st, ps, ns (one path each)");
/* Score and notes (piece 3): Where was I's quick chips and how many notes a game keeps (v212), and the finish burst's
   colours (`celebrate`: the game's colour, or its fallback, then three more) */
const WI_QUICK = table("WI_QUICK"), WI_MAX = table("WI_MAX");
need(Array.isArray(WI_QUICK) && WI_QUICK.length && WI_QUICK.every(w => typeof w === "string") && Number.isInteger(WI_MAX), "WI_QUICK: plain words, WI_MAX: a whole number");
const CELE = (() => {
  const m = /function celebrate\(g\) \{[\s\S]{0,200}?const c0 = g\.colour \|\| "(#[0-9A-Fa-f]{6})", cols = \[c0, "(#[0-9A-Fa-f]{6})", "(#[0-9A-Fa-f]{6})", "(#[0-9A-Fa-f]{6})"\]/.exec(src);
  need(m, "celebrate(): const c0 = g.colour || \"#hex\", cols = [c0, three #hex]");
  return m.slice(1);
})();
const ART_HERO_OK = (() => {
  const m = /^const ART_HERO_OK = \/([^\n]+)\/;/m.exec(src);
  need(m && !/[\\[(]/.test(m[1].replace(/\|/g, "")), "const ART_HERO_OK = /a|b|c/; (plain words only)");
  return m[1].split("|");
})();
/* Steam players' tags the game page leaves out (`ST_GENERIC`, a Set of plain words: only its list is read), and the broad
   ones that still count when Similar compares games (`ST_BROAD`, index.html 20096, stSimTags) */
const wordSet = name => {
  const m = new RegExp(`^const ${name} = new Set\\((\\[[\\s\\S]*?\\])\\);`, "m").exec(src);
  need(m, `const ${name} = new Set([...]);`);
  const ctx = vm.createContext(Object.create(null));
  try { vm.runInContext("var L = " + m[1] + ";", ctx, { timeout: 1000 }); } catch (e) { fail(`${name} is no longer a list of plain words (${e.message})`); }
  const l = JSON.parse(JSON.stringify(ctx.L));
  need(Array.isArray(l) && l.length > 10 && l.every(w => typeof w === "string"), `${name}: a list of words`);
  return l;
};
const ST_GENERIC = wordSet("ST_GENERIC");
const ST_BROAD = wordSet("ST_BROAD");
need(Array.isArray(STATES) && STATES.every(s => Array.isArray(s) && s.length === 2) && STATES[0][0] === "upcoming", "STATES: [[key, label]…], upcoming first");
const APP_V = (/^const APP_V = "(\d+)"/m.exec(src) || [])[1];
need(APP_V, "APP_V");

/* ---------- the views inside a tab (SUBS / SUBDEF / SUBKEY), with the later scripts' changes applied in order
   (v205 swapped Taste's views for Insights, the book added Book): every top-level SUBS.x.splice/push and SUBDEF.x = "…" ---------- */
const VIEWS = (() => {
  const ctx = vm.createContext(Object.create(null));
  const later = [...src.matchAll(/^(SUBS\.\w+\.(?:splice|push)\([^;\n]*\);|SUBDEF\.\w+ = "[^"\n]*";)/gm)].map(m => m[1]);
  try { vm.runInContext([statement("SUBS"), statement("SUBDEF"), ...later].join("\n").replace(/^const /gm, "var "), ctx, { timeout: 1000 }); }
  catch (e) { fail(`SUBS/SUBDEF and their later changes no longer run as plain literals (${e.message})`); }
  return { subs: JSON.parse(JSON.stringify(ctx.SUBS)), def: JSON.parse(JSON.stringify(ctx.SUBDEF)) };
})();
const SUBKEY = table("SUBKEY");
need(["games", "plan", "taste"].every(t => Array.isArray(VIEWS.subs[t]) && VIEWS.subs[t].every(v => Array.isArray(v) && v.length === 2)
  && VIEWS.subs[t].some(v => v[0] === VIEWS.def[t]) && typeof SUBKEY[t] === "string"), "SUBS / SUBDEF / SUBKEY: games, plan and taste, each default one of its views");
need(VIEWS.subs.plan.some(v => v[0] === "timer"), "SUBS.plan holds timer (shown only with S.timerOn)");

/* ---------- colours written straight into a CSS rule (the pill, the header card, the Queue): in the first
   "<selector> {" block with the property, its [n]th #hex, rgba() or rgb() (negative counts from the end) ---------- */
const LITERAL = /#[0-9A-Fa-f]{6}\b|#[0-9A-Fa-f]{3}\b|rgba\(\d+,\s*\d+,\s*\d+,\s*[\d.]+\)|rgb\(\d+(?:,\s*|\s+)\d+(?:,\s*|\s+)\d+\)/g;
const lit = c => { const m = /^rgb\((\d+)(?:,\s*|\s+)(\d+)(?:,\s*|\s+)(\d+)\)$/.exec(c); return m ? `rgba(${m[1]},${m[2]},${m[3]},1)` : c.replace(/\s+/g, ""); };
function cssColour(sel, prop, n = 0, lineStart = false) {
  const esc = sel.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  /* lineStart: only a rule that starts a line (".gp {", not "#grumpop .gp {") */
  for (const m of src.matchAll(new RegExp((lineStart ? "(?:^|\\n)" : "(?:^|[\\s},])") + esc + "\\s*\\{([^}]*)\\}", "g"))) {
    const d = new RegExp("(?:^|[;{\\s])" + prop + "\\s*:\\s*([^;}]+)").exec(m[1]);
    const c = d && [...d[1].matchAll(LITERAL)].map(x => x[0]).at(n);
    if (c) return argb(lit(c), `${sel} ${prop}`);
  }
  fail(`no colour ${n} for ${prop} in "${sel} { … }"`);
}
/* a `color-mix(in oklab, var(--accent…) A%, white B%)` in a rule: the accent's share of the mix (A / (A + B)) and the
   alpha the missing part leaves ((A + B) / 100), as the browser mixes it */
function cssMix(sel, prop) {
  const esc = sel.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  for (const m of src.matchAll(new RegExp("(?:^|[\\s},])" + esc + "\\s*\\{([^}]*)\\}", "g"))) {
    const d = new RegExp("(?:^|[;{\\s])" + prop + "\\s*:\\s*([^;}]+)").exec(m[1]);
    const x = d && /color-mix\(in oklab,\s*var\(--accent[^)]*\)\)?\s+([\d.]+)%,\s*white\s+([\d.]+)%\)/.exec(d[1]);
    if (x) { const a = +x[1], b = +x[2]; return [r4(a / (a + b)), r4((a + b) / 100)]; }
  }
  fail(`no accent/white color-mix for ${prop} in "${sel} { … }"`);
}
const r4 = n => +n.toFixed(4);
const PLACEHOLDER_BG = (/function placeholder\(g\)[\s\S]{0,400}?<rect width="300" height="400" fill="(#[0-9A-Fa-f]{6})"/.exec(src) || [])[1];
need(PLACEHOLDER_BG, "placeholder(): the cover's #hex ground");
const STEAM_CDN = table("STEAM_CDN");
need(/^https:\/\/[^"]+\/$/.test(STEAM_CDN), "STEAM_CDN: an https address ending in /");

/* ---------- colour tokens (CSS custom properties) ---------- */
function cssVars(selector) {
  const m = new RegExp("(^|\\n)\\s*" + selector.replace(/[.]/g, "\\.") + "\\s*\\{([^}]*)\\}").exec(src);
  if (!m) fail(`no "${selector} { … }" block`);
  return Object.fromEntries([...m[2].matchAll(/--([\w-]+):\s*([^;]+);/g)].map(x => [x[1], x[2].trim()]));
}
function argb(v, name) {
  if (/^#[0-9a-f]{3}$/i.test(v)) v = "#" + [...v.slice(1)].map(c => c + c).join("");
  let m = /^#([0-9a-f]{6})$/i.exec(v);
  if (m) return "0xFF" + m[1].toUpperCase();
  m = /^rgba\((\d+),\s*(\d+),\s*(\d+),\s*([\d.]+)\)$/.exec(v);
  if (m) return "0x" + [Math.round(+m[4] * 255), +m[1], +m[2], +m[3]].map(n => n.toString(16).padStart(2, "0")).join("").toUpperCase();
  fail(`colour token --${name}: "${v}" isn't #RRGGBB or rgba()`);
}
const ROOTV = cssVars(":root"), UI2 = cssVars("html.ui2");
const COLOURS = {};
for (const k of ["void", "ink", "steel", "edge", "volt", "volt2", "ice", "mute", "hot"]) { need(ROOTV[k], `:root --${k}`); COLOURS[k] = argb(ROOTV[k], k); }
for (const k of ["u-pan", "u-card", "u-card2", "u-line", "u-line2"]) { need(UI2[k], `html.ui2 --${k}`); COLOURS[k] = argb(UI2[k], k); }
const RADII = {};
for (const k of ["u-r", "u-rs"]) { const m = /^(\d+)px$/.exec(UI2[k] || ""); need(m, `html.ui2 --${k}: Npx`); RADII[k] = +m[1]; }
/* the view pill (Speed boost's solid ground: no blur natively) and the header card (v194/v210) */
/* the dust on a game left too long (DUST_BASE, v280s): its dots, then its veil */
function dust(n) {
  const c = [...statement("DUST_BASE").matchAll(LITERAL)].map(x => x[0])[n];
  need(c, `DUST_BASE: colour ${n}`);
  return argb(lit(c), "DUST_BASE");
}
const RULES = {
  /* Prices (v224 `.px-c`): a store chip's ground, the PS Plus green (its ring, logo and ✓) and the sale badge's words */
  PX_CHIP: cssColour(".px-c", "background"), PX_GREEN: cssColour(".px-c.incl svg", "fill"), PX_ON_GREEN: cssColour(".px-c em", "color"),
  PILL_BG: cssColour("html.fast .vpill", "background"), PILL_EDGE: cssColour(".vpill", "border"),
  SHX_EDGE: cssColour("html.ui2 .tabbar.shx", "border"), SHX_COVER: cssColour(".shx-fan button", "background"),
  SHX_TAG: cssColour(".shx-tg span", "background"), SHX_TAG_EDGE: cssColour(".shx-tg span", "border"),
  SHX_BAR: cssColour(".shx-ch > div i", "background"),
  SHX_MIX3: cssColour('.shx-mx i[data-c="3"]', "background"), SHX_MIX4: cssColour('.shx-mx i[data-c="4"]', "background"),
  COVER_BG: argb(PLACEHOLDER_BG, "placeholder"),
  /* the slash's slab (#000) and the shadows under covers, the pill and the cards (rgba(0,0,0,a): black, the strength
     comes from the elevation natively) */
  SLAB: cssColour(".pnw-slab", "background"), SHADOW: cssColour(".shx-fan button", "box-shadow"),
  /* the Queue's closed rows and On deck (v301, v303): written as literals in its CSS, so read from there */
  QS_PLAYING: cssColour("#p-queue .row.qs-playing", "--qsc"), QS_COMING: cssColour("#p-queue .row.qs-coming", "--qsc"),
  QS_PLAYED: cssColour("#p-queue .row.qs-played", "--qsc"),
  Q_SHADE: cssColour("#p-queue .qs-played .qsbg::before", "background"), Q_SHADE_DEEP: cssColour("#p-queue .qsbg::before", "background", -1),
  Q_TICKET: cssColour("#p-queue .qstk > span", "background"), Q_PALE: cssColour("#p-queue .qstk small", "color"),
  Q_PHOTO: cssColour(".dzd-ph", "background"), Q_ON_VOLT: cssColour(".dzd-s .dzd-btn2", "color"),
  Q_DUST: dust(0), Q_DUST_VEIL: dust(2),
  /* Character select (v301): the panel's veil (`.qfsel::before`: the shade mixed with the game's colour, the far shade,
     the foot along the panel and the covers) and a bar's unlit segment */
  QF_SHADE: cssColour("#p-queue .qfsel::before", "background", 0), QF_SHADE_FAR: cssColour("#p-queue .qfsel::before", "background", 1),
  // Add's preview card (v195): the picture fades to near-black at its foot, the hit's plus has a dark shadow
  ADD_FOOT: cssColour("#p-add.anew .aw-prev::after", "background", 1), ADD_PLUS_SHADE: cssColour("#p-add.anew .hitadd", "box-shadow"),
  QF_FOOT: cssColour("#p-queue .qfsel::before", "background", 2), QF_SEG_OFF: cssColour("#p-queue .qfseg i", "background"),
  /* the panel's box art: its 2px light edge (`.qfcv`'s second box-shadow) */
  QF_CV_EDGE: cssColour("#p-queue .qfcv", "box-shadow", 1),
  /* the open card (v299/v300): its status dots and the two near-blacks its strap and ticket mix the game's colour with */
  QK_OUT: cssColour(".qk-out", "--qsc"), QK_PLAYING: cssColour(".qk-playing", "--qsc"), QK_PLAYED: cssColour(".qk-played", "--qsc"),
  QK_DEEP: cssColour(".qkstrap", "background"), QK_TICKET: cssColour(".qktk > div", "background"),
  /* Nexi (v85 #pnbub): his face's ground (near, far), cheeks, eyes and their glow, mouth, the night's z, his ring (two
     colours between the accent's and its soft edge; on a release day its four), his shadow, the badge's words and shadow, his line's shadow */
  NX_FACE: cssColour("#pnbub .face", "background", 0), NX_FACE_FAR: cssColour("#pnbub .face", "background", 1),
  NX_CHEEK: cssColour("#pnbub .face::after", "background"), NX_EYE: cssColour("#pnbub .eye", "background"),
  NX_GLOW: cssColour("#pnbub .eye", "box-shadow"), NX_MOUTH: cssColour("#pnbub .mouth", "border"), NX_ZZ: cssColour("#pnbub .zz", "color"),
  NX_AURA_A: cssColour("#pnbub .aura", "background", 0), NX_AURA_B: cssColour("#pnbub .aura", "background", 1),
  NX_AURA_G2: cssColour("#pnbub .aura", "background", 2), NX_AURA_EDGE: cssColour("#pnbub .aura", "box-shadow"),
  NX_PARTY_0: cssColour("#pnbub.party .aura", "background", 0), NX_PARTY_1: cssColour("#pnbub.party .aura", "background", 1),
  NX_PARTY_2: cssColour("#pnbub.party .aura", "background", 2), NX_PARTY_3: cssColour("#pnbub.party .aura", "background", 3),
  NX_SHADE: cssColour("#pnbub .core", "box-shadow"), NX_BADGE_INK: cssColour("#pnbub .badge", "color"),
  NX_BADGE_SHADE: cssColour("#pnbub .badge", "box-shadow"), NX_SAY_SHADE: cssColour("#pnbubmsg", "box-shadow"),
  /* a game's page, New style (v195, v232-v234) */
  GD_BG: cssColour(".gd-bg", "background"), GD_HERO_TOP: cssColour(".gd-hero::after", "background", 0),
  GD_KICK_INK: cssColour("#full .gd-tt .hub-kick", "color"), GD_ACC_BASE: cssColour(".gd-tags span.acc", "background"),
  GD_DESC: cssColour(".gd-desc", "color"), GD_DROP: cssColour(".gd-st.drop i", "background"),
  GD_LIFT: cssColour(".gd-sec .wis", "background"), GD_WI: cssColour(".gd-sec .wi, .gd-sec .wi.back", "background"),
  /* the story so far (v216), Finish forecast's clash (v220), Then & now's cells (v220) and the Drifting card (v222) */
  WIS_INK: cssColour(".wis-t", "color"), WIS_DOT: cssColour(".wis-load .wis-t i", "background"),
  ETA_CLASH: cssColour(".eta .clash", "background"), ETA_CLASH_EDGE: cssColour(".eta .clash", "border"),
  CAP_CELL: cssColour(".cap-c", "background"), DW_LIFT: cssColour(".gd-sec .dwc", "background"),
  /* the finish moment (v120s: the PLAYED stamp, the burst's card) and the tier badges (`.tier`, v184) */
  STAMP: cssColour("#pnstamp b", "border"), STAMP_BG: cssColour("#pnstamp b", "background"), CELE_BG: cssColour("#cele .msg", "background"),
  /* Home's top (v174 `.dxw`, Phase 3 piece 1): the search box's edge and its results' ground, the big card's shade (top,
     foot) and avatar shadow, its round buttons, the play button's mark, a row's genre tag veil, the empty card's two
     colours, and Nexi's Home face (v131 `.nxh-face`: near, far, eyes) */
  DX_SEARCH_EDGE: cssColour(".dxs", "border"), DX_RES: cssColour(".dxres", "background"),
  DX_SHADE_TOP: cssColour(".dxhero::after", "background", 0), DX_SHADE_FOOT: cssColour(".dxhero::after", "background", -1),
  DX_AV_SHADE: cssColour(".dxhero .av", "box-shadow"), DX_CB: cssColour(".cb", "background"), DX_PLAY_INK: cssColour(".play", "color"),
  DX_GP_VEIL: cssColour(".gp", "background", 0, true), DX_EMPTY_A: cssColour(".dxhero.empty", "background", 0), DX_EMPTY_B: cssColour(".dxhero.empty", "background", 1),
  /* Home's middle tiles (piece 3): Your queue's covers (ground, shadow) and its orb (the blob's three fixed colours after
     the accent, its glow, the core's ring and shadow); Playing now's colour card (the dark it mixes the game's colour
     into, its arrow chip, its bar's track) and the Classic card (its shade, the hype pill, stars on and off, the
     progress pill's track, words and play chip, the Competitive pill); the donut (track, core near and far); the
     ticket's countdown boxes and its Open game button */
  DX_Q_PIC: cssColour(".dxq .box img", "background"), DX_Q_PIC_SHADE: cssColour(".dxq .box img", "box-shadow"),
  DX_ORB_A: cssColour(".dxorb .blob", "background", 0), DX_ORB_B: cssColour(".dxorb .blob", "background", 1), DX_ORB_C: cssColour(".dxorb .blob", "background", 2),
  DX_ORB_GLOW: cssColour(".dxorb .blob", "box-shadow"), DX_ORB_RING: cssColour(".dxorb .core", "box-shadow", 0), DX_ORB_SHADE: cssColour(".dxorb .core", "box-shadow", 1),
  DZ_BASE: cssColour(".dzp", "background"), DZ_GO: cssColour(".dzp-go", "background"), DZ_TRACK: cssColour(".dzp-bar", "background"),
  DX_C_SHADE: cssColour(".dxc::after", "background", 1), DX_VB: cssColour(".dxc .vb", "background"),
  DX_STAR: cssColour(".dxc .stars", "color"), DX_STAR_OFF: cssColour(".dxc .stars i", "color"),
  DX_PB_TRACK: cssColour(".dxpb .tr", "background"), DX_PB_INK: cssColour(".dxpb em", "color"), DX_PB_GO: cssColour(".dxpb .go", "background"),
  DX_COMP: cssColour(".dxcomp", "background"),
  DX_DONUT_TRACK: cssColour(".donut circle.trk", "stroke"), DX_CORE_A: cssColour(".donut .core", "background", 0), DX_CORE_B: cssColour(".donut .core", "background", 1),
  DX_CDB: cssColour(".dxtick .cdb", "background"), DX_TK_BTN: cssColour(".dxtick .tk button", "background"),
  /* More for you (piece 4): a card on its game's picture is darkened up from its foot (`.dxbg`: three stops), the
     sideways stack's cards more evenly (`.stkw.sC`) */
  MF_FOOT: cssColour(".dash .tile.dxbg", "background-image", 0), MF_MID: cssColour(".dash .tile.dxbg", "background-image", 1),
  MF_TOP: cssColour(".dash .tile.dxbg", "background-image", 2),
  MF_SC_FOOT: cssColour(".stkw.sC .stk > .tile.dxbg", "background-image", 0), MF_SC_MID: cssColour(".stkw.sC .stk > .tile.dxbg", "background-image", 1),
  MF_SC_TOP: cssColour(".stkw.sC .stk > .tile.dxbg", "background-image", 2),
  /* Tonight (piece 5) sits on its pick's picture under its own shade (`.imgcard`: three stops) */
  MF_IMG_FOOT: cssColour(".imgcard", "background-image", 0), MF_IMG_MID: cssColour(".imgcard", "background-image", 1),
  MF_IMG_TOP: cssColour(".imgcard", "background-image", 2),
  NXH_FACE: cssColour(".nxh-face", "background", 0), NXH_FACE_FAR: cssColour(".nxh-face", "background", 1), NXH_EYE: cssColour(".nxh-face .eyes i", "background"),
  TIER_S: cssColour(":root", "--tS"), TIER_S_INK: cssColour(".tier.tS", "color"), GD_DOT_EDGE: cssColour(".gd-st i", "border"), GD_VIEWER: cssColour("#shv", "background"),
  /* Pick for me's reveal (`pnReveal`, Phase 3 piece 2): the black ground, the white flash (also the crack's lines and the
     blink before the shards), the white slash, the picture's shade (foot, middle), the tag's ground and words, the name */
  RV_BG: cssColour("#pnrev .pvbg", "background"), RV_FLASH: cssColour("#pnrev .pvflash", "background"), RV_SLASH_B: cssColour(".pvsl.b", "background"),
  RV_SHADE_FOOT: cssColour(".pvart::after", "background", 0), RV_SHADE_MID: cssColour(".pvart::after", "background", 1),
  RV_TAG: cssColour(".pvtag", "background"), RV_TAG_INK: cssColour(".pvtag", "color"), RV_NAME: cssColour(".pvname", "color"),
};
/* Nexi's distance from the screen's edge when he floats (v198) and the finished-and-scored counts each stage of his ring needs (v131) */
const PN_EDGE = table("PN_EDGE"), PN_EVO = table("PN_EVO");
/* Character select: the picked cover's ring (`.qfc.on`'s first box-shadow), the P1 tag (`.qfp1`) and a bar's lit
   segment (`.qfseg i.on`), each the game's colour mixed with white: [accent share, alpha] */
const QF_RING = cssMix("#p-queue .qfc.on", "box-shadow"), QF_P1 = cssMix("#p-queue .qfp1", "background"),
  QF_SEG = cssMix("#p-queue .qfseg i.on", "background");
need(Number.isFinite(PN_EDGE) && Array.isArray(PN_EVO) && PN_EVO.length === 5 && PN_EVO.every(Number.isInteger), "PN_EDGE: a number, PN_EVO: five whole numbers");

/* ---------- the tab bar's icons (the web nav's inline SVGs, v247 style) ---------- */
const NAV = (/\n  <nav>([\s\S]*?)<\/nav>/.exec(src) || [])[1];
need(NAV, "the <nav> tab bar");
const num = s => +s;
const r2 = n => +n.toFixed(4);
/* every shape becomes path data, so the app draws them all the same way */
function shapeD(tag, at) {
  if (tag === "path") return at.d;
  if (tag === "circle") {
    const cx = num(at.cx), cy = num(at.cy), r = num(at.r);
    return `M${r2(cx - r)} ${cy}a${r} ${r} 0 1 0 ${r2(2 * r)} 0a${r} ${r} 0 1 0 ${r2(-2 * r)} 0z`;
  }
  if (tag === "ellipse") {
    const cx = num(at.cx), cy = num(at.cy), rx = num(at.rx), ry = num(at.ry);
    return `M${r2(cx - rx)} ${cy}a${rx} ${ry} 0 1 0 ${r2(2 * rx)} 0a${rx} ${ry} 0 1 0 ${r2(-2 * rx)} 0z`;
  }
  if (tag === "rect") {
    const x = num(at.x || 0), y = num(at.y || 0), w = num(at.width), h = num(at.height), rx = Math.min(num(at.rx || at.ry || 0), w / 2, h / 2);
    if (!rx) return `M${x} ${y}h${w}v${h}h${-w}z`;
    return `M${r2(x + rx)} ${y}h${r2(w - 2 * rx)}a${rx} ${rx} 0 0 1 ${rx} ${rx}v${r2(h - 2 * rx)}a${rx} ${rx} 0 0 1 ${-rx} ${rx}` +
      `h${r2(-(w - 2 * rx))}a${rx} ${rx} 0 0 1 ${-rx} ${-rx}v${r2(-(h - 2 * rx))}a${rx} ${rx} 0 0 1 ${rx} ${-rx}z`;
  }
  fail(`tab icon: a <${tag}> (only path, rect and circle are drawn)`);
}
/* a rect turned about a point (`transform='rotate(-45 17.4 18.4)'`, the magnifier's handle): its corners turned, since
   the app draws paths, not transforms (until android-v64 the turn was silently dropped and the handle hung straight) */
function turnedRect(at, deg, ox, oy) {
  const x = num(at.x || 0), y = num(at.y || 0), w = num(at.width), h = num(at.height), r = Math.min(num(at.rx || at.ry || 0), w / 2, h / 2);
  const c = Math.cos(deg * Math.PI / 180), n = Math.sin(deg * Math.PI / 180);
  const p = (px, py) => `${r2(ox + (px - ox) * c - (py - oy) * n)} ${r2(oy + (px - ox) * n + (py - oy) * c)}`;
  const bend = (px, py) => r ? `A${r} ${r} 0 0 1 ${p(px, py)}` : "";
  return `M${p(x + r, y)}L${p(x + w - r, y)}${bend(x + w, y + r)}L${p(x + w, y + h - r)}${bend(x + w - r, y + h)}` +
    `L${p(x + r, y + h)}${bend(x, y + h - r)}L${p(x, y + r)}${bend(x + r, y)}z`;
}
function icon(svg, what) {
  need(/viewBox="0 0 24 24"/.test(svg), `${what}: a 24x24 viewBox`);
  const parts = [...svg.matchAll(/<(path|rect|circle|ellipse|polygon|line|g)\b([^>]*?)\/?>/g)].map(([, tag, a]) => {
    const at = Object.fromEntries([...a.matchAll(/([\w-]+)="([^"]*)"/g)].map(x => [x[1], x[2]]));
    const alpha = at.opacity === undefined ? 1 : +at.opacity;
    need(alpha === 1 || alpha === 0.35, `${what}: a part at opacity ${at.opacity} (1 or .35 only)`);
    const turn = /^rotate\((-?[\d.]+) ([\d.]+) ([\d.]+)\)$/.exec(at.transform || "");
    need(!at.transform || (turn && tag === "rect"), `${what}: transform="${at.transform}" on a <${tag}> (only a rect turned about a point is drawn)`);
    return { d: turn ? turnedRect(at, +turn[1], +turn[2], +turn[3]) : shapeD(tag, at), alpha, evenOdd: at["fill-rule"] === "evenodd" };
  });
  need(parts.length, `${what}: no shapes`);
  return parts;
}
const TABS = [...NAV.matchAll(/<button data-tab="(\w+)"[^>]*>(<svg[\s\S]*?<\/svg>)<span>([^<]+)<\/span><\/button>/g)]
  .map(([, key, svg, label]) => ({ key, label, parts: icon(svg, `tab ${key}`) }));
need(TABS.map(t => t.key).join() === "home,games,plan,taste,add", `tabs: home, games, plan, taste, add (found ${TABS.map(t => t.key)})`);
const GEAR = (/<button id="gear"[^>]*>(<svg[\s\S]*?<\/svg>)/.exec(NAV) || [])[1];
need(GEAR, "the Settings gear in the tab bar");
/* uiIc's icons the app draws too (`UIC`, index.html): a <g opacity> group hands its opacity to the shapes inside it */
const UIC_SRC = (/\nconst UIC = \{([\s\S]*?)\n\};/.exec(src) || [])[1];
need(UIC_SRC, "const UIC (uiIc's icons)");
function uicIcon(name) {
  const m = new RegExp(`\\n\\s*${name}: "([^"]*)"`).exec(UIC_SRC);
  need(m, `uiIc's ${name} icon`);
  const flat = m[1].replace(/'/g, '"').replace(/<g opacity="([^"]*)">([\s\S]*?)<\/g>/g, (_, o, inner) => inner.replace(/<(path|rect|circle|ellipse)\b/g, `<$1 opacity="${o}"`));
  return icon(`<svg viewBox="0 0 24 24">${flat}</svg>`, `uiIc ${name}`);
}
/* gIcon's drawings (`GICON`, index.html: Settings' group icons), by their group name */
const GICON_SRC = (/\nconst GICON = \{([\s\S]*?)\n\};/.exec(src) || [])[1];
need(GICON_SRC, "const GICON (gIcon's icons)");
function giconIcon(name) {
  const m = new RegExp(`\\n\\s*"${name.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")}": "([^"]*)"`).exec(GICON_SRC);
  need(m, `gIcon's "${name}" icon`);
  const flat = m[1].replace(/'/g, '"').replace(/<g opacity="([^"]*)">([\s\S]*?)<\/g>/g, (_, o, inner) => inner.replace(/<(path|rect|circle|ellipse)\b/g, `<$1 opacity="${o}"`));
  return icon(`<svg viewBox="0 0 24 24">${flat}</svg>`, `gIcon ${name}`);
}

/* A list's mark (`LIST_EMO`, index.html: the emoji a list wears on the web, kept in the backup as `e`). The app never
   shows emoji (T56, L220): each one is drawn instead, in the same order. Seven come from the web's own drawings; the
   five the web never drew are drawn here (24x24, fill-only, one part at .35, the v247 style). A new or moved emoji
   on the web fails the build here until it has a drawing. */
const LIST_EMO = table("LIST_EMO");
const LIST_DRAWN = {
  couch: '<rect opacity=".35" x="4" y="5" width="16" height="8.6" rx="2.6"/><rect x="1.6" y="10" width="4.4" height="8.4" rx="2.2"/>' +
    '<rect x="18" y="10" width="4.4" height="8.4" rx="2.2"/><rect x="5" y="13" width="14" height="5.4" rx="1.4"/>' +
    '<rect x="3.8" y="18" width="2.2" height="2.8" rx=".8"/><rect x="18" y="18" width="2.2" height="2.8" rx=".8"/>',
  friends: '<circle opacity=".35" cx="16" cy="7.4" r="3.3"/><path opacity=".35" d="M10.6 20a5.4 5.4 0 0 1 10.8 0z"/>' +
    '<circle cx="9" cy="8.6" r="3.7"/><path d="M2 21.2a7 7 0 0 1 14 0z"/>',
  puzzle: '<rect opacity=".35" x="12.6" y="2.4" width="9" height="9" rx="1.8"/>' +
    '<path d="M3 8h4.6a2.4 2.4 0 1 1 4.8 0H15v4.6a2.4 2.4 0 1 1 0 4.8V21H3z"/>',
  ghost: '<path fill-rule="evenodd" d="M4.5 10a7.5 7.5 0 0 1 15 0v10.6l-2.5-2-2.5 2-2.5-2-2.5 2-2.5-2-2.5 2z' +
    'M7.4 10.2a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0-3.6 0zM13 10.2a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0-3.6 0z"/>' +
    '<rect opacity=".35" x="5.5" y="21.4" width="13" height="1.6" rx=".8"/>',
  sleep: '<path d="M4.4 9h8.8v2.4l-5.4 6.2h5.4V20H4v-2.4l5.4-6.2h-5z"/>' +
    '<path opacity=".35" d="M14.2 3h6v1.7l-3.6 4.1h3.6v1.7h-6.3V8.8l3.6-4.1h-3.3z"/>',
};
/* [the emoji's code points (no FE0F), icon name, what TalkBack says, its drawing] */
const LIST_MARKS = [
  ["2b50", "star", "Star", () => uicIcon("star")],
  ["1f6cb", "couch", "Couch", "couch"],
  ["1f91d", "friends", "Friends", "friends"],
  ["26a1", "bolt", "Lightning", () => giconIcon("Speed boost")],
  ["1f319", "moon", "Moon", () => giconIcon("Your evening")],
  ["1f525", "fire", "Fire", () => giconIcon("Hype")],
  ["1f3af", "target", "Target", () => uicIcon("target")],
  ["1f4da", "books", "Books", () => uicIcon("books")],
  ["1f9e9", "puzzle", "Puzzle", "puzzle"],
  ["1f47b", "ghost", "Ghost", "ghost"],
  ["1f3c6", "trophy", "Trophy", () => giconIcon("Top board")],
  ["1f4a4", "sleep", "Sleep", "sleep"],
];
const cps = s => [...s].map(c => c.codePointAt(0)).filter(c => c !== 0xfe0f).map(c => c.toString(16)).join(" ");
need(Array.isArray(LIST_EMO) && LIST_EMO.length === LIST_MARKS.length && LIST_EMO.every((e, i) => cps(e) === LIST_MARKS[i][0]),
  `LIST_EMO changed (now ${LIST_EMO.map(cps).join(", ")}): give each emoji its drawing in LIST_MARKS, in the same order`);
const LIST_ICONS = LIST_MARKS.map(([, n, , d]) => ["list:" + n, typeof d === "function" ? d() : icon(`<svg viewBox="0 0 24 24">${LIST_DRAWN[d]}</svg>`, `list mark ${n}`)]);

/* the app's own drawings for things the web shows with a character (the picker's "in this list" tick, the web's ✓),
   in the v247 style: 24x24, fill-only, one part at .35 */
const APP_DRAWN = {
  /* Add's empty preview (the web's 🎮): a controller, its body faint, the cross and two buttons solid */
  pad: '<path opacity=".35" d="M7.2 6h9.6a5 5 0 0 1 4.9 4l1.1 5.6a2.7 2.7 0 0 1-4.7 2.3L15.9 15.5H8.1l-2.2 2.4a2.7 2.7 0 0 1-4.7-2.3L2.3 10a5 5 0 0 1 4.9-4z"/><path d="M7 8.6h1.7v1.8h1.8v1.7H8.7v1.8H7v-1.8H5.2v-1.7H7zM15.8 10.4a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4zm2.6-1.9a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4z"/>',
  tick: '<circle opacity=".35" cx="12" cy="12" r="10.2"/><path d="M10.4 17.2 5.8 12.6l1.7-1.7 2.9 2.9 6.1-6.1 1.7 1.7z"/>',
  /* a game's page (the web's emoji: ◀ Back, 🧭 Your progress, 📖 About, 📷 Screenshots, ▶ Start playing / the trailer,
     🏁 I finished it, ✕ closing the screenshot viewer) */
  back: '<path d="M14.6 4.2 16.4 6l-6 6 6 6-1.8 1.8L6.8 12z"/>',
  compass: '<circle opacity=".35" cx="12" cy="12" r="10"/><path d="M16.6 7.4 13.8 13.8 7.4 16.6l2.8-6.4z"/>',
  book: '<path opacity=".35" d="M11 6.4C9 4.9 6.2 4.3 2.6 4.4v14.4c3.6-.1 6.4.5 8.4 2z"/><path d="M13 6.4c2-1.5 4.8-2.1 8.4-2v14.4c-3.6-.1-6.4.5-8.4 2z"/>',
  camera: '<path opacity=".35" d="M8.6 4.4h6.8l1.7 2.4H20a2 2 0 0 1 2 2v9.4a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V8.8a2 2 0 0 1 2-2h2.9z"/><circle cx="12" cy="13.4" r="4.3"/>',
  /* the camera's light (Phase 4 piece 8, new on Android): a bolt */
  bolt: '<circle opacity=".35" cx="12" cy="12" r="10.2"/><path d="M13.4 4.4 6.8 13.2h4.4l-1 6.4 6.8-9h-4.5z"/>',
  play: '<circle opacity=".35" cx="12" cy="12" r="10.2"/><path d="M9.6 7.4v9.2l7.2-4.6z"/>',
  flag: '<rect x="4" y="2.6" width="2.2" height="19" rx="1.1"/><path opacity=".35" d="M6.2 3.6h13.2l-3 4.6 3 4.6H6.2z"/>',
  /* Where was I's 📍 (v212): a map pin, its head lit */
  pin: '<path opacity=".35" d="M12 2a7.2 7.2 0 0 0-7.2 7.2c0 5.3 7.2 12.8 7.2 12.8s7.2-7.5 7.2-12.8A7.2 7.2 0 0 0 12 2z"/><circle cx="12" cy="9.2" r="2.8"/>',
  /* piece 3b (v216-v222's 📖 🏁 📉 🌿 ⚠️): Drifting's falling line, Something short's
     leaf, a clash's warning */
  drift: '<path opacity=".35" d="M2.5 19.4h19v2h-19z"/><path d="M3.9 4.6 9 9.7l3-3 6.1 6.1v-2.9h2v6.3h-6.3v-2h2.9L12 9.5l-3 3-6.5-6.5z"/>',
  leaf: '<path opacity=".35" d="M20.5 3C10 3 4 8.5 4 15.5c0 1.8.5 3.4 1.3 4.7C11 20.5 20.5 17 20.5 3z"/><path d="M5.6 21.4 4.2 20C8 14.5 12 10.8 17 8.2l.8 1.5C13 12.3 9.2 15.8 5.6 21.4z"/>',
  warn: '<path opacity=".35" d="M12 2.6 22.8 21.2H1.2z"/><path d="M11 8.6h2v6.2h-2zm0 7.8h2v2.1h-2z"/>',
  close: '<path d="m6.3 4.7 5.7 5.6 5.7-5.6 1.6 1.6-5.6 5.7 5.6 5.7-1.6 1.6-5.7-5.6-5.7 5.6-1.6-1.6 5.6-5.7-5.6-5.7z"/>',
  /* piece 4 (the web's ⏱ How long to beat): a stopwatch, its face lit */
  /* the web's ↗ (a link out, the length tile's corner) */
  out: '<path opacity=".35" d="M5 7.6h6.2v2.2H7.2v7h7v-4h2.2v6.2H5z"/><path d="M13 3.6h7.4V11h-2.2V7.4l-6.7 6.7-1.6-1.6 6.7-6.7H13z"/>',
  /* Prices on a game's page (the web's 💸): a price tag */
  tag: '<path opacity=".35" d="M2.4 12.4V3.6c0-.66.54-1.2 1.2-1.2h8.8l9.2 9.2-10 10z"/><circle cx="7.6" cy="7.6" r="2"/>',
  /* the page's ⋯ drawer (piece 5; the web's 🃏 Calling card, ↺ Reset scores, and Show in queue): a card with a second
     behind it, an arrow round, the queue's rows with the first lit */
  card: '<path opacity=".35" d="M8.4 2.4h10.8a2 2 0 0 1 2 2v13.4H19V4.6H8.4z"/><rect x="2.8" y="6.2" width="13.6" height="15.4" rx="2"/>',
  reset: '<circle opacity=".35" cx="12" cy="12" r="3"/><path d="M12 4a8 8 0 1 1-7.6 5.5l2.1.7A5.8 5.8 0 1 0 12 6.2V9L7.6 5.1 12 1.2z"/>',
  queue: '<rect x="3" y="3.8" width="18" height="4.6" rx="1.4"/><rect opacity=".35" x="3" y="9.8" width="18" height="4.4" rx="1.4"/><rect opacity=".35" x="3" y="15.6" width="18" height="4.4" rx="1.4"/>',
  clock: '<rect x="9.4" y="1" width="5.2" height="2.2" rx="1.1"/><circle opacity=".35" cx="12" cy="13.6" r="8.6"/><path d="M11 8.4h2v5l3.4 2.1-1.1 1.7-4.3-2.7z"/>',
  /* Home's top (the web's stroke `DX_ICO`, v174, redrawn fill-only): Pick for me's dice, the hype flame, Shuffle's
     crossing arrows, Customise's sliders, the big card's play mark and a row's clock */
  dice: '<rect opacity=".35" x="3.2" y="3.2" width="17.6" height="17.6" rx="4"/><circle cx="8.4" cy="8.4" r="1.8"/><circle cx="12" cy="12" r="1.8"/><circle cx="15.6" cy="15.6" r="1.8"/>',
  flame: '<path opacity=".35" d="M12 2.4c1.2 3.8 5.8 6.1 5.8 11.2a5.8 5.8 0 0 1-11.6 0c0-2.6 1.4-4.2 2.6-5.3.3 1.6 1.1 2.7 2.2 3.2C10.8 8.4 11.1 5.4 12 2.4z"/><path d="M12.2 11.8c.9 1.5 2.6 2.4 2.6 4.4a2.7 2.7 0 0 1-5.4 0c0-1.1.6-1.8 1.2-2.3.2.7.6 1.1 1 1.3-.1-1.2.2-2.3.6-3.4z"/>',
  shuffle: '<path opacity=".35" d="M3 6.2h4c2.5 0 3.6 1.4 4.8 3.4l1.2 2c1 1.8 2 3.8 4 3.8h.4v-3l4.6 4.2-4.6 4.2v-3h-.4c-3.2 0-4.6-2-6-4.4l-1.2-2C9 10 8.4 8.6 7 8.6H3z"/><path d="M3 15.4h4c1 0 1.6-.4 2.2-1.2l1.4 2c-1 1.1-2.1 1.6-3.6 1.6H3zm9.8-7.8c1-1 2.2-1.4 4.2-1.4h.4v-3L22 7.4l-4.6 4.2v-3H17c-1.2 0-2 .3-2.7 1z"/>',
  sliders: '<path opacity=".35" d="M3 5.8h18v2.4H3zm0 10h18v2.4H3z"/><rect x="12.4" y="3.2" width="5" height="7.6" rx="2.5"/><rect x="6.6" y="13.2" width="5" height="7.6" rx="2.5"/>',
  go: '<path d="M8 4.6v14.8c0 .8.9 1.3 1.6.9l11.2-7.4c.6-.4.6-1.3 0-1.7L9.6 3.7C8.9 3.3 8 3.8 8 4.6z"/>',
  hour: '<circle opacity=".35" cx="12" cy="12" r="9.6"/><path d="M11 6.6h2v5l3.4 2.1-1.1 1.7-4.3-2.7z"/>',
  /* Home's middle tiles (piece 3): Your statistic's chart button (`DX_ICO.chart`) and a colour card's corner arrow
     (`DZ_ARROW`), redrawn fill-only */
  chart: '<rect opacity=".35" x="3" y="3" width="18" height="18" rx="5"/><path d="M6.2 14.8 10.4 9.9l2.6 2.1 3.2-4.1 1.6 1.2-4.4 5.6-2.6-2.1-3 3.5z"/>',
  arrow: '<path d="M8.6 6.4h9v9h-2.2v-5.2l-8.2 8.2-1.6-1.6 8.2-8.2H8.6z"/>',
  /* the rail's live strip (Phase 3 piece 6): a release tile's 📅 (a calendar, its day lit) and the backlog's ⏳ (an
     hourglass, the sand at its foot lit) */
  cal: '<rect opacity=".35" x="3" y="4.6" width="18" height="16.6" rx="3"/><rect x="6.6" y="2.2" width="2.4" height="5" rx="1.2"/><rect x="15" y="2.2" width="2.4" height="5" rx="1.2"/><rect x="6.4" y="11.2" width="4.6" height="4.6" rx="1"/>',
  hglass: '<path opacity=".35" d="M5.6 2.4h12.8v2.2h-1.3c-.1 3.3-2 5.4-3.5 7.4 1.5 2 3.4 4.1 3.5 7.4h1.3v2.2H5.6v-2.2h1.3c.1-3.3 2-5.4 3.5-7.4-1.5-2-3.4-4.1-3.5-7.4H5.6z"/><path d="M8.9 19.4c.3-1.9 1.6-3.2 3.1-4.6 1.5 1.4 2.8 2.7 3.1 4.6z"/>',
};
/* the platforms' logos (`PLAT_LOGO`, one path each, 24x24) and the card back's drawn buttons (`QB_IC`: Edit, ⋯) */
const PLAT_LOGO = table("PLAT_LOGO");
need(PLAT_LOGO && ["ps", "sw", "xb", "pc", "dk", "ap", "an", "lx"].every(k => typeof PLAT_LOGO[k] === "string"), "PLAT_LOGO: ps, sw, xb, pc, dk, ap, an, lx");
const PLAT_ICONS = Object.entries(PLAT_LOGO).map(([k, d]) => ["plat:" + k, [{ d, alpha: 1, evenOdd: false }]]);
const QB_SRC = (/\nconst QB_IC = \{([\s\S]*?)\};/.exec(src) || [])[1];
need(QB_SRC, "const QB_IC (the card back's icons)");
const qbIcon = n => { const m = new RegExp(`\\b${n}: '([^']*)'`).exec(QB_SRC); need(m, `QB_IC.${n}`); return icon(`<svg viewBox="0 0 24 24">${m[1]}</svg>`, `QB_IC ${n}`); };
const QB_PATHS = Object.fromEntries(["QB_PAD", "QB_BTN", "QB_WAVE"].map(n => { const m = new RegExp(`\\b${n} = "([^"]+)"`).exec(src); need(m, n); return [n, m[1]]; }));
const RING_CAP = table("RING_CAP");
/* Edit (Phase 2 piece 2, android/parity/2-map/2-edit.md): its groups (each drawn by gIcon), the 8 areas and their parts,
   what got you about a game, the genre picker's three groups, the platform picker's names and the play styles */
const EDIT_GROUPS = ["Name", "Release", "Where it stands", "Platforms", "Genres and tags", "Notes", "Hype", "Critics", "My rating", "Played",
  "Art from SteamGridDB and the stores", "Cover and colour", "Backdrop", "Logo / character art"];
const RATINGS = table("RATINGS"), SUBRATE = table("SUBRATE"), WHY_GROUPS = table("WHY_GROUPS"), GENRE_GROUPS = table("GENRE_GROUPS");
const PLAY_STYLES = table("PLAY_STYLES"), PLATS = table("PLATS");
const TAG_ALIAS = table("TAG_ALIAS"), GMAP = table("GMAP"), PX_TZ = table("PX_TZ");
const strMap = o => o && typeof o === "object" && !Array.isArray(o) && Object.values(o).every(v => typeof v === "string");
need(strMap(TAG_ALIAS) && strMap(GMAP) && strMap(PX_TZ), "TAG_ALIAS / GMAP / PX_TZ: { word: word }");
/* gIcon's "Name" pencil is a <g transform="rotate(45 12 12)">: the same drawing with its corners turned here (the app
   draws paths, not transforms); a changed pencil on the web fails the build until this follows it */
need(/^"<g transform='rotate\(45 12 12\)'><rect x='9\.6' y='1\.2' width='4\.8' height='15' rx='1\.2'\/><path d='M9\.6 17\.6h4\.8L12 21\.6z'\/><\/g><g opacity='\.35'><rect x='13' y='19\.4' width='8\.5' height='2\.2' rx='1\.1'\/><\/g>"/.test((/\n\s*"Name": ("[^\n]*"),?\n/.exec(GICON_SRC) || [])[1] || ""),
  `gIcon's "Name" pencil changed: turn its new corners in NAME_PEN`);
const NAME_PEN = icon(`<svg viewBox="0 0 24 24"><path d="M17.94 2.67L21.33 6.06L10.73 16.67L7.33 13.27z"/><path d="M6.34 14.26L9.74 17.66L5.21 18.79z"/><rect opacity=".35" x="13" y="19.4" width="8.5" height="2.2" rx="1.1"/></svg>`, "Name pencil");
const pairs = l => Array.isArray(l) && l.every(x => Array.isArray(x) && typeof x[0] === "string" && typeof x[1] === "string");
need(pairs(RATINGS) && RATINGS.length === 8 && RATINGS.every(([k]) => pairs(SUBRATE[k]) && SUBRATE[k].length === 3), "RATINGS: 8 [key, label], SUBRATE: 3 parts each");
need(Array.isArray(WHY_GROUPS) && WHY_GROUPS.every(([h, l]) => typeof h === "string" && pairs(l)), "WHY_GROUPS: [heading, [[key, label]…]]…");
need(Array.isArray(GENRE_GROUPS) && GENRE_GROUPS.length === 3 && GENRE_GROUPS.every(([h, l]) => typeof h === "string" && l.every(x => typeof x === "string")), "GENRE_GROUPS: 3 [heading, [names]]");
need(pairs(PLAY_STYLES) && PLAY_STYLES[0][0] === "main", "PLAY_STYLES: [key, label]…, main first");
need(Array.isArray(PLATS) && PLATS.every(x => typeof x[0] === "string"), "PLATS: [name, …]…");
const ICONS = [...TABS.map(t => [t.key, t.parts]), ["settings", icon(GEAR, "gear")], ...["list", "edit", "trash", "plus", "search"].map(n => ["ui:" + n, uicIcon(n)]),
  ...Object.entries(APP_DRAWN).map(([n, d]) => ["ui:" + n, icon(`<svg viewBox="0 0 24 24">${d}</svg>`, `app icon ${n}`)]), ...LIST_ICONS, ...PLAT_ICONS, ...["st", "ps", "ns"].map(k => ["px:" + k, [{ d: PX_LOGO[k], alpha: 1, evenOdd: false }]]),
  ...["edit", "more", "comp"].map(n => ["qb:" + n, qbIcon(n)]), ...["unsure", "spark", "star"].map(n => ["ui:" + n, uicIcon(n)]),
  ...EDIT_GROUPS.map(n => ["gi:" + n, n === "Name" ? NAME_PEN : giconIcon(n)])];

/* ---------- Kotlin ---------- */
const ks = s => JSON.stringify(s).replace(/\$/g, "\\$");   // a JSON string is a valid Kotlin string once $ is escaped
const kl = list => "listOf(" + list.join(", ") + ")";
const kmap = o => "mapOf(" + Object.entries(o).map(([k, v]) => `${ks(k)} to ${ks(v)}`).join(", ") + ")";
const lines = [
  "// Generated by tools/android-gen.mjs from index.html (web v" + APP_V + "). Don't edit: change index.html and rebuild.",
  "package io.github.shamlawy.playnext.gen",
  "",
  "/** One drawn part of a 24x24 icon: path data, its alpha (1 or .35, the v247 style) and its fill rule. */",
  "class IconPart(val d: String, val alpha: Float, val evenOdd: Boolean)",
  "",
  "class WebTheme(val key: String, val name: String, val a: Long, val b: Long)",
  "",
  "class WebTab(val key: String, val label: String)",
  "",
  "/** A list's mark: the emoji the web stores ([emo], `LIST_EMO`), the drawn icon the app shows instead and its name for TalkBack. */",
  "class WebListMark(val emo: String, val icon: String, val label: String)",
  "",
  "object Web {",
  "",
  "    // colour tokens: :root and html.ui2 (ARGB)",
  ...Object.entries(COLOURS).map(([k, v]) => `    const val ${k.toUpperCase().replace(/-/g, "_")} = ${v}L`),
  ...Object.entries(RULES).map(([k, v]) => `    const val ${k} = ${v}L`),
  `    const val U_R = ${RADII["u-r"]} // px = dp`,
  `    const val U_RS = ${RADII["u-rs"]}`,
  "",
  "    // the background (v276/v277)",
  `    const val BG_BASE = ${argb(BG_BASE)}L`,
  `    const val BG_TINT = ${argb(BG_TINT)}L`,
  `    const val BG_GRAD = ${BG_GRAD}`,
  `    val PALETTE: List<Long> = ${kl(PALETTE.map(h => argb(h) + "L"))}`,
  "    // Home's middle tiles (piece 3): the donut's four colours (`DX_RING`) and where Your queue's covers sit round the orb",
  "    // (`SPOT` in dxHome: left %, top %, size px, turn in degrees)",
  `    val DX_RING: List<Long> = ${kl(DX_RING.map(h => argb(h) + "L"))}`,
  `    val DX_SPOT: List<List<Int>> = listOf(${DX_SPOT.map(s => "listOf(" + s.join(", ") + ")").join(", ")})`,
  `    val THEMES: List<WebTheme> = listOf(\n${Object.entries(THEMES).map(([k, t]) => `        WebTheme(${ks(k)}, ${ks(t.n)}, ${argb(t.a)}L, ${argb(t.b)}L),`).join("\n")}\n    )`,
  "",
  "    // pictures: Steam's picture store (bgSource's hero), and where the web app's own files live",
  "    // the open card's back (v300): the controller, a round button and the liquid's wave (`QB_PAD`, `QB_BTN`, `QB_WAVE`), the areas' short names",
  ...Object.entries(QB_PATHS).map(([k, v]) => `    const val ${k} = ${ks(v)}`),
  `    val RING_CAP: Map<String, String> = mapOf(${Object.entries(RING_CAP).map(([k, v]) => `${ks(k)} to ${ks(v)}`).join(", ")})`,
  "",
  "    // Nexi: how far he floats from the edge (v198) and the scored finishes each stage of his ring needs (v131)",
  `    const val PN_EDGE = ${PN_EDGE}`,
  `    val PN_EVO: List<Int> = listOf(${PN_EVO.join(", ")})`,
  "",
  "    // Character select: the game's colour's share of its white mix and the mix's alpha (the picked cover's ring, P1, a lit bar)",
  `    const val QF_RING_MIX = ${QF_RING[0]}f`,
  `    const val QF_RING_ALPHA = ${QF_RING[1]}f`,
  `    const val QF_P1_MIX = ${QF_P1[0]}f`,
  `    const val QF_P1_ALPHA = ${QF_P1[1]}f`,
  `    const val QF_SEG_MIX = ${QF_SEG[0]}f`,
  `    const val QF_SEG_ALPHA = ${QF_SEG[1]}f`,
  "",
  `    const val STEAM_CDN = ${ks(STEAM_CDN)}`,
  "",
  "    // the cloud backup (v211)",
  `    const val CB_ALPHA = ${ks(CB_ALPHA)}`,
  `    val BK_SECRET: List<String> = ${kl(BK_SECRET.map(ks))}`,
  `    val STATES: List<Pair<String, String>> = ${kl(STATES.map(([k, n]) => `${ks(k)} to ${ks(n)}`))}`,
  `    val RATINGS: List<Pair<String, String>> = ${kl(RATINGS.map(([k, n]) => `${ks(k)} to ${ks(n)}`))}`,
  `    val SUBRATE: Map<String, List<Pair<String, String>>> = mapOf(${RATINGS.map(([k]) => `${ks(k)} to ${kl(SUBRATE[k].map(([a, b]) => `${ks(a)} to ${ks(b)}`))}`).join(", ")})`,
  `    val WHY_GROUPS: List<Pair<String, List<Pair<String, String>>>> = ${kl(WHY_GROUPS.map(([h, l]) => `${ks(h)} to ${kl(l.map(([a, b]) => `${ks(a)} to ${ks(b)}`))}`))}`,
  `    val GENRE_GROUPS: List<Pair<String, List<String>>> = ${kl(GENRE_GROUPS.map(([h, l]) => `${ks(h)} to ${kl(l.map(ks))}`))}`,
  `    val PLAY_STYLES: List<Pair<String, String>> = ${kl(PLAY_STYLES.map(([k, n]) => `${ks(k)} to ${ks(n)}`))}`,
  `    val PLATS: List<String> = ${kl(PLATS.map(x => ks(x[0])))}`,
  `    val ST_GENERIC: List<String> = ${kl(ST_GENERIC.map(ks))}`,
  `    val ST_BROAD: List<String> = ${kl(ST_BROAD.map(ks))}`,
  `    val TAG_ALIAS: Map<String, String> = ${kmap(TAG_ALIAS)}`,
  `    val GMAP: Map<String, String> = ${kmap(GMAP)}`,
  `    val PX_TZ: Map<String, String> = ${kmap(PX_TZ)}`,
  `    val PS_NONE: Set<String> = setOf(${PS_NONE.map(ks).join(", ")})`,
  `    val PS_ARAB: Set<String> = setOf(${PS_ARAB.map(ks).join(", ")})`,
  `    const val PX_GAP = ${PX_GAP}L`,
  `    const val PX_RELOOK = ${PX_RELOOK}L`,
  `    val PX_CUR: Map<String, String> = ${kmap(PX_CUR)}`,
  `    val FX_PEG: Map<String, Double> = mapOf(${Object.entries(FX_PEG).map(([k, v]) => `${ks(k)} to ${String(v).includes(".") || String(v).includes("e") ? v : v + ".0"}`).join(", ")})`,
  `    val PX_ZD: Set<String> = setOf(${PX_ZD.map(ks).join(", ")})`,
  `    val NS_OK: Set<String> = setOf(${NS_OK.map(ks).join(", ")})`,
  `    val PS_PLUS: List<String> = ${kl(PS_PLUS.map(ks))}`,
  `    val PX_REGIONS: List<Pair<String, String>> = ${kl(PX_REGIONS.map(([a, b]) => `${ks(a)} to ${ks(b)}`))}`,
  `    val PX_NAME: Map<String, String> = ${kmap(PX_NAME)}`,
  `    val ART_HERO_OK: List<String> = ${kl(ART_HERO_OK.map(ks))}`,
  `    val WI_QUICK: List<String> = ${kl(WI_QUICK.map(ks))}`,
  `    const val WI_MAX = ${WI_MAX}`,
  `    val CELE: List<Long> = ${kl(CELE.map(h => argb(h) + "L"))}`,
  "",
  "    // the views inside a tab, in the pill's order (SUBS after the later scripts' changes), each tab's default and its saved key",
  `    val VIEWS: Map<String, List<Pair<String, String>>> = mapOf(${Object.entries(VIEWS.subs).map(([t, l]) => `${ks(t)} to ${kl(l.map(([k, n]) => `${ks(k)} to ${ks(n)}`))}`).join(", ")})`,
  `    val VIEW_DEF: Map<String, String> = mapOf(${Object.entries(VIEWS.def).map(([t, v]) => `${ks(t)} to ${ks(v)}`).join(", ")})`,
  `    val VIEW_KEY: Map<String, String> = mapOf(${Object.entries(SUBKEY).map(([t, v]) => `${ks(t)} to ${ks(v)}`).join(", ")})`,
  "",
  "    // the tab bar (index.html <nav>): the five tabs in order, then Settings",
  `    val TABS: List<WebTab> = ${kl(TABS.map(t => `WebTab(${ks(t.key)}, ${ks(t.label)})`))}`,
  `    val LIST_MARKS: List<WebListMark> = listOf(\n${LIST_MARKS.map(([, n, l], i) => `        WebListMark(${ks(LIST_EMO[i])}, ${ks("list:" + n)}, ${ks(l)}),`).join("\n")}\n    )`,
  "    val ICONS: Map<String, List<IconPart>> = mapOf(",
  ...ICONS.map(([k, parts]) => `        ${ks(k)} to listOf(\n${parts.map(p => `            IconPart(${ks(p.d)}, ${p.alpha}f, ${p.evenOdd}),`).join("\n")}\n        ),`),
  "    )",
  "}",
  "",
];
const file = path.join(OUT, "io/github/shamlawy/playnext/gen/Web.kt");
fs.mkdirSync(path.dirname(file), { recursive: true });
const text = lines.join("\n");
if (!fs.existsSync(file) || fs.readFileSync(file, "utf8") !== text) fs.writeFileSync(file, text);
console.log(`android-gen: web v${APP_V} → ${path.relative(ROOT, file)} (${Object.keys(COLOURS).length} colours, ${PALETTE.length} palette, ${Object.keys(THEMES).length} themes, ${ICONS.length} icons)`);
