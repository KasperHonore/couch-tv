// Two Immich photos side by side (Home settings, Backgrounds, Two photos side by side; home.photo_pairs), in a
// real browser at 1920x1080: the TV home's ?mock preview served as the on-TV app (?ontv=1&immich=pairs, seven
// pretend photos, mock.js), with http://tvos.invalid/immich/<id> answered here:
//  1. the pairing rule: a photo narrower than 1.2 (width over height after the EXIF turn, so orientation 6 and 8
//     count as turned) shares a scene with the next narrow one; a wide photo and one with no size stay single;
//     five narrow photos make two pairs and one left alone;
//  2. a pair is drawn as two halves with a small gap, each filling its half (object-fit cover), no blurred copy;
//     a pair scene only fades in once both pictures are in;
//  3. one of the two does not come: the other is shown alone (a portrait over its blurred copy);
//  4. the place and date line names both; Photo information lists both, left and right, and offers Hide for
//     each; hiding one leaves the other as a single photo, without loading the home again;
//  5. a lighter home: no blurred copy for a pair either;
//  6. the setting switched off: every photo single, as before;
//  7. the new layout (html.redesign): a partner taken the same day first, then within three days, the same album,
//     town, country (CouchWall.mate), never the photo itself; a 9:16 half and a 4:3 landscape are shown whole, a
//     16:9 one fills; no glass clock or cut-out in the wallpaper; CouchWall.current() and onChange follow the photo.
// Needs Playwright (Chromium). Without it the test says so and passes:
//   COUCHTV_PLAYWRIGHT=<a folder whose node_modules has playwright> node tests/test_immich_pairs_browser.mjs
import { createRequire } from "node:module";
import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = path.join(path.dirname(fileURLToPath(import.meta.url)), "..");
let chromium;
try { chromium = createRequire(path.join(process.env.COUCHTV_PLAYWRIGHT || process.cwd(), "package.json"))("playwright").chromium; }
catch (e) { console.log("SKIP: Playwright is not installed (set COUCHTV_PLAYWRIGHT to a folder that has it)"); process.exit(0); }

const TYPES = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".json": "application/json", ".jpg": "image/jpeg", ".png": "image/png", ".webp": "image/webp", ".svg": "image/svg+xml", ".woff2": "font/woff2", ".ttf": "font/ttf" };
const server = http.createServer((req, res) => {
  const p = path.normalize(decodeURIComponent(req.url.split("?")[0])).replace(/^(\.\.[/\\])+/, "");
  const f = path.join(ROOT, p);
  if (!f.startsWith(ROOT) || !fs.existsSync(f) || fs.statSync(f).isDirectory()) { res.writeHead(404); res.end(); return; }
  res.writeHead(200, { "content-type": TYPES[path.extname(f)] || "application/octet-stream" });
  fs.createReadStream(f).pipe(res);
});
await new Promise((r) => server.listen(0, "127.0.0.1", r));
const BASE = "http://127.0.0.1:" + server.address().port + "/tv-home/web/index.html";
let n = 0;
const fails = [];
const ok = (c, m) => { if (c) n++; else { fails.push(m); console.log("FAIL " + m); } };
const browser = await chromium.launch();

const LAND = fs.readFileSync(path.join(ROOT, "tv-home/web/backgrounds/scene-golden.jpg"));
const svg = (w, h, c) => '<svg xmlns="http://www.w3.org/2000/svg" width="' + w + '" height="' + h + '"><rect width="' + w + '" height="' + h + '" fill="' + c + '"/><circle cx="' + w / 2 + '" cy="' + h * 0.4 + '" r="' + w / 4 + '" fill="#fc3"/></svg>';
const A = (k) => "aaaaaaaa-0000-4000-8000-00000000000" + k;
const NARROW = [A(1), A(2), A(3), A(4), A(5)], WIDE = "bbbbbbbb-0000-4000-8000-000000000006", NOSIZE = "cccccccc-0000-4000-8000-000000000007";
const SQUARE = A(3);
const PIC = { [A(1)]: svg(600, 800, "#36a"), [A(2)]: svg(600, 800, "#a63"), [A(3)]: svg(800, 800, "#3a6"), [A(4)]: svg(600, 800, "#a36"), [A(5)]: svg(800, 1000, "#6a3") };

// records, every time a scene with two photos comes on, whether both of its pictures were in
const WATCH = () => {
  window.__pairOn = [];
  new MutationObserver((ms) => {
    for (const m of ms) {
      const e = m.target;
      if (!e.classList || !e.classList.contains("scene")) continue;
      const on = e.classList.contains("on");
      if (on && !e.__on && e.getAttribute("data-pair")) {
        const a = e.querySelector(".sbg"), b = e.querySelector(".sbg2");
        window.__pairOn.push(!!(a && b && a.complete && a.naturalWidth > 0 && b.complete && b.naturalWidth > 0));
      }
      e.__on = on;
    }
  }).observe(document, { subtree: true, attributes: true, attributeFilter: ["class"] });
};

async function open(query, opt) {
  opt = opt || {};
  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
  page.errors = [];
  page.on("pageerror", (e) => page.errors.push(String(e)));
  await page.addInitScript(WATCH);
  await page.route("http://tvos.invalid/immich/**", async (route) => {
    const id = decodeURIComponent(route.request().url().split("/").pop().split("?")[0]);
    if ((opt.fail || []).indexOf(id) >= 0) return route.abort("connectionrefused");
    // the right one of a pair often comes later: half the narrow photos are slow
    if (opt.slow && /[24]$/.test(id)) await new Promise((r) => setTimeout(r, 900));
    const pic = (opt.pics || {})[id] || PIC[id];
    return pic ? route.fulfill({ status: 200, contentType: "image/svg+xml", body: pic }) : route.fulfill({ status: 200, contentType: "image/jpeg", body: LAND });
  });
  await page.goto(BASE + "?mock=1&reset=1");
  await page.evaluate((s) => { localStorage.clear(); if (s) localStorage.setItem("mock:tvhome.settings", JSON.stringify({ s: s, updated: Date.now(), pending: true })); }, opt.settings || null);
  await page.goto(BASE + "?mock=1&quick=look&" + query);
  await page.waitForFunction(() => window.tv && document.querySelectorAll("#grid .app").length > 3);
  await page.waitForTimeout(1500);
  await page.evaluate(() => { window.__loadedOnce = true; window.__posts = []; const real = window.MOCK_API; window.MOCK_API = function (m, p, b) { if (m === "POST") window.__posts.push({ path: p, body: b }); return real(m, p, b); }; });
  return page;
}
const press = async (page, k, wait) => { await page.keyboard.press(k); await page.waitForTimeout(wait || 220); };
const scenes = (page) => page.evaluate(() => [...document.querySelectorAll("#scenes .scene[data-asset]")].map((e) => ({ asset: e.getAttribute("data-asset"), pair: e.getAttribute("data-pair") === "1", cls: e.className })));
const onScene = (page) => page.evaluate(() => { const e = document.querySelector("#scenes .scene.on"); return e ? { asset: e.getAttribute("data-asset"), pair: e.getAttribute("data-pair") === "1" } : null; });
const metaText = (page) => page.evaluate(() => { const e = document.getElementById("photo-meta"); return e && e.classList.contains("on") ? e.textContent : ""; });
const panel = (page) => page.evaluate(() => {
  const p = document.getElementById("photo-info");
  if (!p || !p.classList.contains("on")) return null;
  return { asset: p.getAttribute("data-asset"), pair: p.getAttribute("data-pair"), head: (p.querySelector(".ask-h b") || {}).textContent || "",
    sides: [...p.querySelectorAll(".pi-side")].map((d) => ({ side: d.getAttribute("data-side"), rows: [...d.querySelectorAll("div")].map((x) => x.textContent) })),
    rows: [...p.querySelectorAll(".pi-rows div")].map((d) => d.textContent),
    acts: [...p.querySelectorAll(".grow")].map((g) => g.getAttribute("data-act") + (g.getAttribute("data-id") ? ":" + g.getAttribute("data-id") : "")),
    focus: (p.querySelector(".grow.focus") || { getAttribute: () => "" }).getAttribute("data-act"), msg: (p.querySelector(".pi-msg") || {}).textContent || "" };
});
const focusId = (page) => page.evaluate(() => { const q = document.querySelector("#qbtns .qbtn.focus"); return q ? q.id : ""; });
async function toInfo(page) {
  for (let k = 0; k < 10 && !(await focusId(page)); k++) {
    const onPerson = await page.evaluate(() => !!document.querySelector("#people .focus, #people.focus"));
    await press(page, onPerson ? "ArrowRight" : "ArrowUp", 180);
  }
  for (let k = 0; k < 6 && (await focusId(page)) !== "q-photoinfo"; k++) await press(page, (await focusId(page)) === "q-settings" ? "ArrowLeft" : "ArrowRight", 150);
  return focusId(page);
}
// Photo information, Next photo, until test(scene on screen) holds (the focus on the i at the top right)
async function stepTo(page, test, max) {
  for (let k = 0; k < (max || 8); k++) {
    const s = await onScene(page);
    if (s && test(s)) return s;
    await press(page, "Enter", 350); await press(page, "Enter", 200); await page.waitForTimeout(2600); await press(page, "Escape", 300);
  }
  return null;
}
const pairs = (list) => list.filter((s) => s.pair).map((s) => s.asset.split(","));
const singles = (list) => list.filter((s) => !s.pair).map((s) => s.asset);

try {
  // ---- 1 and 2: the rule, the drawing, both in before the fade
  {
    const page = await open("ontv=1&immich=pairs&dockclassic=0&secs=6", { slow: true });
    const list = await scenes(page);
    const ps = pairs(list), ss = singles(list);
    ok(list.length === 5, "seven photos make five scenes (" + list.map((s) => s.asset.replace(/-0000-4000-8000-0+/g, "")).join(" | ") + ")");
    ok(ps.length === 2 && ps.every((p) => p.length === 2 && NARROW.indexOf(p[0]) >= 0 && NARROW.indexOf(p[1]) >= 0), "two pairs, each of two narrow photos (" + JSON.stringify(ps) + ")");
    const lone = ss.filter((id) => NARROW.indexOf(id) >= 0);
    ok(lone.length === 1, "five narrow photos: one is left alone (" + lone.join() + ")");
    ok([].concat(...ps).concat(lone).sort().join() === NARROW.slice().sort().join(), "orientation 6 and 8 count as narrow, the square one too (all five used once)");
    ok(ss.indexOf(WIDE) >= 0 && ss.indexOf(NOSIZE) >= 0, "the wide photo and the one with no size stay single");
    ok(list.filter((s) => s.pair).every((s) => /\bpair\b/.test(s.cls) && !/\bportrait\b/.test(s.cls)), "a pair scene is .pair, not .portrait");
    ok(await page.evaluate(() => [...document.querySelectorAll("#scenes .scene[data-pair]")].every((e) => e.getAttribute("data-asset").split(",").length === 2 && !!e.querySelector(".sbg2"))), "data-asset holds both ids, and there are two pictures");

    ok((await toInfo(page)) === "q-photoinfo", "Up reaches Photo information");
    let s = await stepTo(page, (x) => x.pair);
    ok(!!s, "a pair comes on screen");
    const look = await page.evaluate(() => {
      const e = document.querySelector("#scenes .scene.on"), a = e.querySelector(".sbg"), b = e.querySelector(".sbg2"), blur = e.querySelector(".sblur");
      const ra = a.getBoundingClientRect(), rb = b.getBoundingClientRect();
      return { aw: ra.width, bw: rb.width, al: ra.left, br: rb.right, gap: rb.left - ra.right, h: ra.height, fitA: getComputedStyle(a).objectFit, fitB: getComputedStyle(b).objectFit,
        inA: a.complete && a.naturalWidth > 0, inB: b.complete && b.naturalWidth > 0, blur: !!(blur && blur.getAttribute("src")) && getComputedStyle(blur).display !== "none",
        anim: getComputedStyle(a).animationName };
    });
    ok(Math.abs(look.aw - look.bw) < 1 && look.aw > 940 && look.aw < 960 && look.al === 0 && Math.abs(look.br - 1920) < 1, "two equal halves across the screen (" + JSON.stringify(look) + ")");
    ok(look.gap > 6 && look.gap < 14 && look.h === 1080, "with a small gap, full height (" + look.gap + ")");
    ok(look.fitA === "cover" && look.fitB === "cover", "each photo fills its half");
    ok(look.inA && look.inB && !look.blur, "both pictures in, no blurred copy");
    ok(look.anim === "none", "no motion on a pair (" + look.anim + ")");

    // the line names both
    const dates = await page.evaluate(() => {
      const f = (iso, tz) => { const o = { day: "numeric", month: "long", year: "numeric" }; if (tz) o.timeZone = tz; return new Date(iso).toLocaleDateString(window.I18N.locale(), o); };
      return [f("2023-07-14T16:32:10.000Z", "Europe/Copenhagen"), f("2022-05-02T10:00:00.000Z"), f("2021-12-24T19:05:00.000Z")];
    }).then((d) => ({ [A(1)]: d[0], [A(2)]: d[1], [A(4)]: d[2] }));
    const LINE = { [A(1)]: "Copenhagen, Denmark · " + dates[A(1)], [A(2)]: "Italy · " + dates[A(2)], [A(3)]: "Aarhus, Denmark", [A(4)]: dates[A(4)], [A(5)]: "Oslo, Norway" };
    const SHORT = { [A(1)]: "Copenhagen · 2023", [A(2)]: "Italy · 2022", [A(3)]: "Aarhus", [A(4)]: "2021", [A(5)]: "Oslo" };
    const SEP = "  ·  ";
    const want = (ids) => { const full = ids.map((id) => LINE[id]).join(SEP); return full.length <= 64 ? full : ids.map((id) => SHORT[id]).join(SEP); };
    const ids = s.asset.split(",");
    const line = await metaText(page);
    ok(line === want(ids), "the line names both photos: \"" + line + "\" (want \"" + want(ids) + "\")");
    ok(!/^\s*·|·\s*$/.test(line.trim()), "no separator left hanging");

    // Photo information: both photos, left and right, and Hide for each
    await press(page, "Enter", 400);
    let p = await panel(page);
    ok(p && p.asset === ids.join(",") && p.pair === "1", "the card is about both photos (" + (p && p.asset) + ")");
    ok(p.sides.length === 2 && p.sides[0].side === "left" && p.sides[1].side === "right", "a left and a right part (" + JSON.stringify(p.sides) + ")");
    ok(/^Left/.test(p.sides[0].rows[0]) && p.sides[0].rows[0].indexOf(LINE[ids[0]]) >= 0 && /^Right/.test(p.sides[1].rows[0]) && p.sides[1].rows[0].indexOf(LINE[ids[1]]) >= 0,
      "each with its place and date (" + p.sides.map((x) => x.rows[0]).join(" / ") + ")");
    ok(p.sides.every((x) => x.rows.some((r) => /Summer/.test(r))), "the album for each");
    if (ids.indexOf(A(1)) >= 0) ok(p.sides[ids.indexOf(A(1))].rows.some((r) => /Apple iPhone 14 Pro/.test(r)), "the camera for the one that has it");
    ok(p.acts.join() === "next,hide:" + ids[0] + ",hide:" + ids[1], "Next photo, then Hide for each (" + p.acts.join() + ")");
    // Hide the right photo
    await press(page, "ArrowDown", 200); await press(page, "ArrowDown", 200);
    await press(page, "Enter", 400);
    await page.waitForTimeout(1200);
    const posts = await page.evaluate(() => window.__posts.filter((x) => x.path === "/api/immich/hide"));
    ok(posts.length === 1 && posts[0].body.id === ids[1], "Hide posts the right photo (" + JSON.stringify(posts) + ")");
    const now = await onScene(page);
    ok(now && !now.pair && now.asset === ids[0], "the left photo stays, alone (" + JSON.stringify(now) + ")");
    p = await panel(page);
    ok(p && p.asset === ids[0] && !p.pair && /Hidden/.test(p.msg) && p.acts.join() === "next,hide:" + ids[0], "the card is about it now (" + JSON.stringify(p) + ")");
    ok(await page.evaluate(() => !document.querySelector("#scenes .scene.on .sbg2")), "no second picture left behind");
    ok((await metaText(page)) === LINE[ids[0]], "the line is about it alone (" + (await metaText(page)) + ")");
    ok(await page.evaluate(() => window.__loadedOnce === true), "the home was not loaded again for it");
    await press(page, "Escape", 300);

    // the other pair comes round: both in before its fade
    await stepTo(page, (x) => x.pair, 8);
    await stepTo(page, (x) => !x.pair, 3);
    await stepTo(page, (x) => x.pair, 8);
    const checks = await page.evaluate(() => window.__pairOn);
    ok(checks.length >= 2 && checks.every(Boolean), "every pair faded in with both pictures in (" + JSON.stringify(checks) + ")");
    ok(page.errors.length === 0, "no page errors (" + page.errors.join(" | ") + ")");
    await page.close();
  }

  // ---- 3: one of the two does not come: the other alone
  {
    const BAD = A(2);
    let page = null, partner = null;
    for (let k = 0; k < 12 && !partner; k++) {
      page = await open("ontv=1&immich=pairs&dockclassic=0", { fail: [BAD] });
      const pr = pairs(await scenes(page)).filter((p) => p.indexOf(BAD) >= 0)[0];
      if (pr) partner = pr[0] === BAD ? pr[1] : pr[0];
      else await page.close();
    }
    ok(!!partner, "the failing photo was dealt into a pair");
    if (partner) {
      ok((await toInfo(page)) === "q-photoinfo", "fallback: Photo information");
      const s = await stepTo(page, (x) => x.asset === partner || x.asset.split(",").indexOf(BAD) >= 0, 8);
      await page.waitForTimeout(800);
      const st = await page.evaluate(() => {
        const e = document.querySelector("#scenes .scene.on"), a = e.querySelector(".sbg"), blur = e.querySelector(".sblur");
        return { asset: e.getAttribute("data-asset"), pair: e.getAttribute("data-pair"), two: !!e.querySelector(".sbg2"), portrait: e.classList.contains("portrait"), in: a.complete && a.naturalWidth > 0,
          blur: !!(blur && blur.getAttribute("src")) && getComputedStyle(blur).display !== "none", fit: getComputedStyle(a).objectFit };
      });
      ok(!!s && st.asset === partner && !st.pair && !st.two && st.in, "the other photo shows alone (" + JSON.stringify(st) + ")");
      if (partner !== SQUARE) ok(st.portrait && st.blur && st.fit === "contain", "as a portrait over its blurred copy (" + JSON.stringify(st) + ")");
      ok(page.errors.length === 0, "no page errors (3): " + page.errors.join(" | "));
      await page.close();
    }
  }

  // ---- 5: a lighter home: no blurred copy for a pair
  {
    const page = await open("ontv=1&immich=pairs&dockclassic=0&lighter=1");
    const b = await page.evaluate(() => [...document.querySelectorAll("#scenes .scene[data-pair]")].map((e) => ({ blur: e.querySelector(".sblur").getAttribute("src") })));
    ok(b.length === 2 && b.every((x) => !x.blur), "lighter: pairs, and no blurred copy (" + JSON.stringify(b) + ")");
    ok(page.errors.length === 0, "no page errors (5): " + page.errors.join(" | "));
    await page.close();
  }

  // ---- 6: switched off: every photo single, as before
  {
    const page = await open("ontv=1&immich=pairs&dockclassic=0", { settings: { photo_pairs: false } });
    const list = await scenes(page);
    ok(list.length === 7 && list.every((s) => !s.pair), "Two photos side by side off: seven single photos (" + list.length + ")");
    ok(await page.evaluate(() => !document.querySelector("#scenes .sbg2")), "and no second picture anywhere");
    const words = await page.evaluate(() => [window.I18N.t("bg_pairs"), window.I18N.t("pi_hide_left")]);
    ok(words[0] === "Two photos side by side" && words[1] === "Hide the left photo", "its words (" + words.join(" / ") + ")");
    await page.close();
  }

  // ---- 7: the new layout (html.redesign): the partner rule, how each photo is fitted, no clock in the wallpaper,
  // and window.CouchWall for the captions
  {
    // A(5) a tall 9:16 phone photo (a half it would lose a third of: shown whole in its half, or whole on the
    // screen when it is the one left alone), the wide photo really 4:3 (shown whole), the one with no size 16:9
    const page = await open("ontv=1&immich=pairs&dockclassic=0&secs=6", { pics: { [A(5)]: svg(540, 960, "#6a3"), [WIDE]: svg(1200, 900, "#a3a") } });
    ok(await page.evaluate(() => document.documentElement.classList.contains("redesign")), "7: the new layout is on (html.redesign)");
    const parts = await page.evaluate(() => ({ clocks: document.querySelectorAll("#scenes .gclock, #scenes .fg, #scenes .edge").length, hm: document.querySelectorAll("#scenes [data-hm]").length,
      rd: getComputedStyle(document.querySelector(".rd-scrim")).display, old: getComputedStyle(document.querySelector(".scrim")).display,
      zoom: document.documentElement.classList.contains("depth-zoom") }));
    ok(parts.clocks === 0 && parts.hm === 0, "no glass clock, cut-out or clock time in any scene (" + JSON.stringify(parts) + ")");
    ok(parts.rd === "block" && parts.old === "none", "the readability gradient is the redesign's own layer (" + JSON.stringify(parts) + ")");

    // the partner rule on its own (CouchWall.mate: the partner chosen for the first id)
    const R = await page.evaluate(() => {
      const M = (o) => o, id = (k) => "dddddddd-0000-4000-8000-0000000000" + (k < 10 ? "0" : "") + k;
      const X = { city: "Holstebro", country: "Denmark", album: "Summer", date: "2020-07-11T10:00:00.000Z", tz: "Europe/Copenhagen" };
      const mate = (list) => { const meta = {}; list.forEach((m, k) => { meta[id(k)] = m; }); const got = window.CouchWall.mate(list.map((m, k) => id(k)), meta); return got ? parseInt(got.slice(-2), 10) : -1; };
      return {
        sameDay: mate([X, M({}), M({ city: "Holstebro", country: "Denmark" }), M({ date: "2020-07-11T18:00:00.000Z", tz: "Europe/Copenhagen" })]),
        nearDays: mate([X, M({ album: "Summer" }), M({ date: "2020-07-13T09:00:00.000Z" })]),
        nearer: mate([X, M({ date: "2020-07-13T12:00:00.000Z" }), M({ date: "2020-07-12T12:00:00.000Z" })]),
        farDays: mate([X, M({ date: "2020-07-20T10:00:00.000Z" }), M({ country: "Denmark" })]),
        album: mate([X, M({ city: "Holstebro", country: "Denmark", album: "Winter" }), M({ album: "summer" })]),
        town: mate([X, M({ country: "Denmark" }), M({ city: "Holstebro", country: "Denmark" })]),
        none: mate([X, M({ city: "Oslo" }), M({ country: "Norway" })]),
        // the day where it was taken: 23:30 and 08:00 on 11 July in Copenhagen are one day, 00:30 on the 12th is not
        localDay: mate([M({ date: "2020-07-11T21:30:00.000Z", tz: "Europe/Copenhagen" }), M({ date: "2020-07-11T22:30:00.000Z", tz: "Europe/Copenhagen" }), M({ date: "2020-07-11T06:00:00.000Z", tz: "Europe/Copenhagen" })]),
        self: (() => { const a = id(1), b = id(2); return window.CouchWall.mate([a, a, b], { [a]: X, [b]: {} }) === b; })()
      };
    });
    ok(R.sameDay === 3, "the same day first, before the same town (" + JSON.stringify(R) + ")");
    ok(R.nearDays === 2 && R.nearer === 2, "then within three days, the nearer the better, before the same album");
    ok(R.farDays === 2, "a week apart is not near: the same country wins");
    ok(R.album === 2 && R.town === 2, "then the same album (any case), then the same town before the same country");
    ok(R.none === 1, "nothing in common: the next one in the shuffled order, as before");
    ok(R.localDay === 2, "the day is the day where the photo was taken (" + R.localDay + ")");
    ok(R.self === true, "a photo is never its own partner");

    // the hook: current() is the scene on screen, onChange fires once the crossfade is over
    const cur = await page.evaluate(() => { const e = document.querySelector("#scenes .scene.on"), c = window.CouchWall.current(); return { asset: e.getAttribute("data-asset"), pair: e.getAttribute("data-pair") === "1", c: c }; });
    ok(cur.c.ids.join(",") === cur.asset && cur.c.pair === cur.pair && cur.c.immich === true, "CouchWall.current() is the photo on screen (" + JSON.stringify(cur) + ")");
    ok(cur.pair ? !!cur.c.left && "right" in cur.c : cur.c.right === null, "with the left photo's details (and the right one's for a pair)");
    await page.evaluate(() => { window.__wall = []; window.CouchWall.onChange((w) => window.__wall.push({ ids: w.ids.join(","), on: document.querySelector("#scenes .scene.on").getAttribute("data-asset"), at: Date.now(), from: window.__swapAt })); });
    ok((await toInfo(page)) === "q-photoinfo", "7: Photo information");
    const seen = {};
    for (let k = 0; k < 8 && Object.keys(seen).length < 5; k++) {
      const s = await onScene(page);
      if (s) {
        const look = await page.evaluate(() => {
          const e = document.querySelector("#scenes .scene.on"), a = e.querySelector(".sbg"), b = e.querySelector(".sbg2"), blur = e.querySelector(".sblur");
          const fit = (img) => img ? getComputedStyle(img).objectFit + " " + getComputedStyle(img).objectPosition : "";
          return { cls: e.className, a: fit(a), b: fit(b), blur: !!(blur && blur.getAttribute("src")) && getComputedStyle(blur).display !== "none", tf: getComputedStyle(blur).transform };
        });
        seen[s.asset] = look;
      }
      await press(page, "Enter", 350); await press(page, "Enter", 200); await page.waitForTimeout(2600); await press(page, "Escape", 300);
    }
    const ids = Object.keys(seen);
    const tallPair = ids.filter((x) => x.split(",").length === 2 && x.split(",").indexOf(A(5)) >= 0)[0];
    if (tallPair) {
      const k = tallPair.split(",").indexOf(A(5)), L = seen[tallPair];
      ok(new RegExp("\\bfit" + k + "\\b").test(L.cls) && !new RegExp("\\bfit" + (1 - k) + "\\b").test(L.cls), "a 9:16 half is shown whole, its partner fills (" + L.cls + ")");
      ok((k ? L.b : L.a).indexOf("contain") === 0 && (k ? L.a : L.b) === "cover 50% 38%", "contain for it, cover a little above the middle for the other (" + L.a + " / " + L.b + ")");
      ok(!L.blur, "and no blurred panel behind a pair");
    } else if (seen[A(5)]) {
      ok(/\bfit\b/.test(seen[A(5)].cls) && seen[A(5)].a.indexOf("contain") === 0 && seen[A(5)].blur, "the tall photo left alone: whole, over its soft copy (" + JSON.stringify(seen[A(5)]) + ")");
    } else ok(false, "the tall photo came on screen (" + ids.join(" | ") + ")");
    if (seen[WIDE]) {
      ok(/\bfit\b/.test(seen[WIDE].cls) && seen[WIDE].a === "contain 50% 50%" && seen[WIDE].blur && seen[WIDE].tf === "none", "a 4:3 landscape is shown whole, centred, over its soft copy (" + JSON.stringify(seen[WIDE]) + ")");
    } else ok(false, "the 4:3 photo came on screen (" + ids.join(" | ") + ")");
    if (seen[NOSIZE]) ok(!/\bfit\b/.test(seen[NOSIZE].cls) && seen[NOSIZE].a === "cover 50% 50%", "a 16:9 photo fills the screen, centred (" + JSON.stringify(seen[NOSIZE]) + ")");
    const calls = await page.evaluate(() => window.__wall);
    ok(calls.length >= 3 && calls.every((c) => c.ids === c.on), "onChange followed every photo on screen (" + calls.length + ")");
    ok(page.errors.length === 0, "no page errors (7): " + page.errors.join(" | "));
    await page.close();
  }
} finally {
  await browser.close();
  server.close();
}
console.log(fails.length ? "FAILED " + fails.length + ", passed " + n : "Immich photos side by side: " + n + " checks passed");
process.exit(fails.length ? 1 : 0);
