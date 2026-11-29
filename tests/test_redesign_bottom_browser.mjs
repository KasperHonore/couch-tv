// The new layout's lower half (html.redesign: home.dock_classic off, the Night look, no design), in a real browser
// at 1920x1080 on the TV home's ?mock preview served as the on-TV app:
//  1. Continue watching: the heading says so (Keep watching stays on the classic dock; Danish has its own words);
//     the heading, the first card and the dock's glass all start on the margin (4.5rem, 72 px);
//  2. the dock is as wide as its tiles, not centred, with 3 apps and with 10; a dock wider than the screen keeps
//     its left edge and slides its tiles so the focused one stays in full view;
//  3. the photo captions under the dock: one photo bottom left; two photos with different places, the left one's
//     bottom left and the right one's bottom right, never overlapping; the same place and day, one in the middle;
//  4. idle (Home settings, Look, Hide rows when idle): the row, the dock and the buttons fade out, the clock and
//     the captions stay, the wallpaper does not move; the first key brings it all back, with the focus where it
//     was and nothing opened.
// Needs Playwright (Chromium). Without it the test says so and passes:
//   COUCHTV_PLAYWRIGHT=<a folder whose node_modules has playwright> node tests/test_redesign_bottom_browser.mjs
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
const near = (a, b, d) => Math.abs(a - b) <= (d == null ? 1.5 : d);
const browser = await chromium.launch();

const LAND = fs.readFileSync(path.join(ROOT, "tv-home/web/backgrounds/scene-golden.jpg"));
const svg = (w, h, c) => '<svg xmlns="http://www.w3.org/2000/svg" width="' + w + '" height="' + h + '"><rect width="' + w + '" height="' + h + '" fill="' + c + '"/></svg>';
const A = (k) => "aaaaaaaa-0000-4000-8000-00000000000" + k;
const PIC = { [A(1)]: svg(600, 800, "#36a"), [A(2)]: svg(600, 800, "#a63"), [A(3)]: svg(800, 800, "#3a6"), [A(4)]: svg(600, 800, "#a36"), [A(5)]: svg(800, 1000, "#6a3") };
const MARGIN = 72;   // --rd-margin, 4.5rem at 1920 px wide

async function open(query, settings) {
  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
  page.errors = [];
  page.on("pageerror", (e) => page.errors.push(String(e)));
  await page.route("http://tvos.invalid/immich/**", (route) => {
    const id = decodeURIComponent(route.request().url().split("/").pop().split("?")[0]);
    return PIC[id] ? route.fulfill({ status: 200, contentType: "image/svg+xml", body: PIC[id] }) : route.fulfill({ status: 200, contentType: "image/jpeg", body: LAND });
  });
  await page.route("http://tvos.invalid/plex/**", (r) => r.fulfill({ status: 404, body: "" }));
  await page.goto(BASE + "?mock=1&reset=1");
  await page.evaluate((s) => { localStorage.clear(); if (s) localStorage.setItem("mock:tvhome.settings", JSON.stringify({ s: s, updated: Date.now(), pending: true })); }, settings || null);
  await page.goto(BASE + "?mock=1&" + query);
  await page.waitForFunction(() => window.tv && document.querySelectorAll("#grid .app").length > 1);
  await page.waitForTimeout(1500);
  await page.evaluate(() => { window.__posts = []; const real = window.MOCK_API; window.MOCK_API = function (m, p, b) { if (m === "POST") window.__posts.push(p); return real(m, p, b); }; });
  return page;
}
const press = async (page, k, wait) => { await page.keyboard.press(k); await page.waitForTimeout(wait || 260); };
const box = (page, sel) => page.evaluate((s) => { const e = document.querySelector(s); if (!e) return null; const r = e.getBoundingClientRect(); return { left: r.left, right: r.right, top: r.top, bottom: r.bottom, width: r.width }; }, sel);
const onScene = (page) => page.evaluate(() => { const e = document.querySelector("#scenes .scene.on"); return e ? { asset: e.getAttribute("data-asset") || "", pair: e.getAttribute("data-pair") === "1" } : null; });
async function waitScene(page, test, ms) {
  const end = Date.now() + (ms || 45000);
  while (Date.now() < end) {
    const s = await onScene(page);
    if (s && test(s)) { await page.waitForTimeout(1200); return s; }   // the captions follow 600 ms into the fade, then fade in
    await page.waitForTimeout(400);
  }
  return null;
}
const caps = (page) => page.evaluate(() => {
  const m = document.getElementById("photo-meta");
  if (!m || !m.classList.contains("on")) return null;
  const one = (c) => { const e = m.querySelector(".rd-cap-" + c); if (!e) return null; const r = e.getBoundingClientRect(); return { text: e.textContent, left: r.left, right: r.right, top: r.top, bottom: r.bottom }; };
  return { l: one("l"), r: one("r"), c: one("c"), text: m.textContent, opacity: getComputedStyle(m).opacity };
});
const focusAt = (page) => page.evaluate(() => {
  const g = [...document.querySelectorAll("#grid .app")].findIndex((e) => e.classList.contains("focus"));
  if (g >= 0) return "grid:" + g;
  const s = [...document.querySelectorAll("#shelf > *")].findIndex((e) => e.classList.contains("focus"));
  if (s >= 0) return "shelf:" + s;
  const q = document.querySelector("#qbtns .qbtn.focus");
  if (q) return "quick:" + q.id;
  return document.querySelector("#people .focus, #people.focus") ? "people" : "";
});
async function toZone(page, zone) {
  for (let k = 0; k < 6 && !(await focusAt(page)).startsWith(zone); k++) await press(page, "ArrowDown");
  return focusAt(page);
}

try {
  // ---- 1 and 2: the heading, one left edge, a dock as wide as its tiles (3 apps, then 10)
  for (const dock of [3, 10]) {
    const page = await open("ontv=1&immich=pairs&dockclassic=0&plex=1&dock=" + dock);
    ok(await page.evaluate(() => document.documentElement.classList.contains("redesign")), "dock=" + dock + ": the new layout is on");
    ok((await page.evaluate(() => document.getElementById("shelf-title").textContent)).indexOf("Continue watching") === 0, "the row says Continue watching");
    // the on-TV app starts on the first app, which is drawn 1.07 times bigger: measured with nothing focused
    await page.evaluate(() => document.querySelectorAll(".focus").forEach((e) => e.classList.remove("focus")));
    await page.waitForTimeout(400);
    const grid = await box(page, "#grid"), card = await box(page, "#shelf .ncard"), head = await box(page, "#shelf-title");
    const tiles = await page.evaluate(() => document.querySelectorAll("#grid .app").length);
    const first = await box(page, "#grid .app");
    ok(first && near(first.left, MARGIN), "the first app icon's left edge is on the margin (" + (first && first.left) + ")");
    ok(await page.evaluate(() => { const cs = getComputedStyle(document.getElementById("grid"));
      return cs.backgroundImage === "none" && /rgba\(0, 0, 0, 0\)|transparent/.test(cs.backgroundColor) && cs.boxShadow === "none" && !/blur/.test(cs.backdropFilter || cs.webkitBackdropFilter || ""); }),
      "the app row has no shared glass (no background, shadow or blur)");
    ok(card && near(card.left, MARGIN), "the first card's left edge is on the margin (" + (card && card.left) + ")");
    ok(head && near(head.left, MARGIN), "the heading starts on the margin (" + (head && head.left) + ")");
    // as wide as its tiles: n icons of 120 (never resized for how many there are), fixed gaps of 24, and 12 each
    // side (--rd-row-inset) for a focused icon to grow into
    const want = tiles * 120 + (tiles - 1) * 24 + 24;
    ok(near(grid.width, want, 2), dock + " apps: the row is as wide as its " + tiles + " tiles (" + grid.width + ", want " + want + ")");
    const sizes = await page.evaluate(() => [...document.querySelectorAll("#grid .app")].map((e) => Math.round(e.getBoundingClientRect().width)));
    const gaps = await page.evaluate(() => { const r = [...document.querySelectorAll("#grid .app")].map((e) => e.getBoundingClientRect()); return r.slice(1).map((b, i) => Math.round(b.left - r[i].right)); });
    ok(sizes.every((w) => w === 120), dock + " apps: every icon 120 wide (" + sizes.join() + ")");
    ok(gaps.every((x) => x === 24), dock + " apps: every gap 24 (" + gaps.join() + ")");
    ok(Math.abs((grid.left + grid.right) / 2 - 960) > 40, "the dock is not centred (" + grid.left + " to " + grid.right + ")");
    ok(grid.right <= 1920 - MARGIN + 12 + 1, "the row ends inside the right margin");
    ok(await page.evaluate(() => getComputedStyle(document.getElementById("apps-section")).transform === "none"), "no centring transform on the dock");
    const shelf = await box(page, "#shelf-section");
    ok(shelf.bottom <= grid.top, "Continue watching sits above the dock (" + shelf.bottom + " / " + grid.top + ")");
    const gap = await page.evaluate(() => { const c = document.querySelector("#shelf .ncard").getBoundingClientRect(), g = document.getElementById("grid").getBoundingClientRect(); return g.top - c.bottom; });
    ok(gap >= 24 && gap <= 32, "a section gap between the cards and the dock (" + gap + ")");
    // Down into the dock and back up into the row: the remote moves between the two
    ok((await toZone(page, "grid")).startsWith("grid"), "Down reaches the dock");
    await press(page, "ArrowUp");
    ok((await focusAt(page)).startsWith("shelf"), "Up from the dock reaches the cards (" + (await focusAt(page)) + ")");
    const f = await page.evaluate(() => { const e = document.querySelector("#shelf .ncard.focus"); const r = e.getBoundingClientRect(); return { w: r.width, ow: e.offsetWidth, ring: getComputedStyle(e).boxShadow }; });
    ok(near(f.w / f.ow, 1.07, 0.01), "a focused card grows a little (" + (f.w / f.ow).toFixed(3) + ")");
    ok(/rgba\(255, 255, 255, 0\.9\) 0px 0px 0px 2px/.test(f.ring), "and has the soft 2 px ring (" + f.ring + ")");
    ok(page.errors.length === 0, "no page errors (" + page.errors.join(" | ") + ")");
    await page.close();
  }

  // ---- a card's lines: title, episode, time left, bar, the app's mark
  {
    const page = await open("ontv=1&dockclassic=0&plex=1");
    const c = await page.evaluate(() => [...document.querySelectorAll("#shelf .ncard.rd-card")].map((e) => ({
      title: (e.querySelector(".t > b") || {}).textContent || "", ep: (e.querySelector(".rd-ep") || {}).textContent || "", left: (e.querySelector(".rd-left") || {}).textContent || "",
      bar: !!e.querySelector(".nbar"), mark: !!e.querySelector(".rd-art .rd-mark"), plex: e.classList.contains("plex") })));
    ok(c.length >= 3 && c.every((x) => x.mark), "every card has the app's mark on its artwork (" + c.length + ")");
    const film = c.find((x) => /Paddington/.test(x.title));
    ok(film && film.ep === "Film" && /left/.test(film.left) && film.bar, "a Plex film: Film, the time left, the bar (" + JSON.stringify(film) + ")");
    const next = c.find((x) => /Next episode/.test(x.ep));
    ok(next && !next.bar && !next.left, "a next episode: no bar, no time left (" + JSON.stringify(next) + ")");
    await page.close();
  }

  // ---- other looks keep Keep watching; Danish has its own heading
  {
    let page = await open("ontv=1&dockclassic=1&plex=1");
    ok(await page.evaluate(() => !document.documentElement.classList.contains("redesign") && document.getElementById("shelf-title").textContent.indexOf("Keep watching") === 0), "the classic dock keeps Keep watching, and no new layout");
    await page.close();
    page = await open("ontv=1&dockclassic=0&plex=1&lang=da");
    ok((await page.evaluate(() => document.getElementById("shelf-title").textContent)).indexOf("Fortsæt med at se") === 0, "Danish: Fortsæt med at se");
    await page.close();
  }

  // ---- a dock wider than the content area: its left edge stays, the focused tile stays in view
  {
    const page = await open("ontv=1&immich=pairs&dockclassic=0");
    await page.evaluate(() => { document.documentElement.style.setProperty("--rd-icon", "11rem"); });
    await toZone(page, "grid");
    let worst = 0, all = true;
    const tiles = await page.evaluate(() => document.querySelectorAll("#grid .app").length);
    for (let k = 0; k < tiles; k++) {
      const r = await page.evaluate(() => { const g = document.getElementById("grid").getBoundingClientRect(), f = document.querySelector("#grid .app.focus").getBoundingClientRect(); return { gl: g.left, gr: g.right, fl: f.left, fr: f.right }; });
      worst = Math.max(worst, Math.abs(r.gl - (MARGIN - 12)));
      if (r.fl < r.gl - 1 || r.fr > r.gr + 1) all = false;
      await press(page, "ArrowRight", 300);
    }
    ok(await page.evaluate(() => document.getElementById("grid").classList.contains("rd-scroll")), "a dock too wide for the screen slides its tiles");
    ok(worst < 1.5, "its left edge stays on the margin (" + worst + ")");
    ok(all, "the focused tile is always in full view inside the dock");
    await page.close();
  }

  // ---- 3: the captions
  {
    const page = await open("ontv=1&immich=pairs&dockclassic=0&secs=5");
    // what each narrow photo's caption starts with (mock.js, immich=pairs): its place, or for A4 (no place) its year
    const START = { [A(1)]: "Copenhagen, Denmark", [A(2)]: "Italy", [A(3)]: "Aarhus, Denmark", [A(4)]: "", [A(5)]: "Oslo, Norway" };
    const pairSc = await waitScene(page, (s) => s.pair);
    ok(!!pairSc, "two photos side by side come on (" + (pairSc && pairSc.asset) + ")");
    const ids = pairSc.asset.split(",");
    let c = await caps(page);
    const grid = await box(page, "#grid");
    ok(c && c.l && c.r && !c.c, "two captions, left and right (" + JSON.stringify(c) + ")");
    const says = (cap, id) => START[id] ? cap.text.indexOf(START[id]) === 0 : /2021/.test(cap.text);
    ok(says(c.l, ids[0]) && says(c.r, ids[1]), "each says its own photo's place, left for the left one (" + c.l.text + " / " + c.r.text + " for " + ids.join() + ")");
    ok(near(c.l.left, MARGIN), "the left one starts on the left margin (" + c.l.left + ")");
    ok(near(c.r.right, 1920 - MARGIN), "the right one ends on the right margin (" + c.r.right + ")");
    ok(c.l.right < c.r.left, "they do not overlap");
    ok(c.l.top >= grid.bottom && c.r.top >= grid.bottom, "both sit under the dock (" + c.l.top + " / " + grid.bottom + ")");
    ok(c.text.replace(/\s+/g, " ") === (c.l.text + " · " + c.r.text).replace(/\s+/g, " "),"the line still reads as one (" + c.text + ")");
    const single = await waitScene(page, (s) => !s.pair && s.asset === "bbbbbbbb-0000-4000-8000-000000000006");
    ok(!!single, "a single landscape photo comes on");
    c = await caps(page);
    ok(c && c.l && !c.r && !c.c && c.l.text === "Berlin, Germany" && near(c.l.left, MARGIN), "one caption, bottom left (" + JSON.stringify(c) + ")");
    ok(+c.opacity === 1, "faded back in");
    await page.close();
  }
  {
    const page = await open("ontv=1&immich=pairs&pairsame=1&dockclassic=0&secs=5");
    const s = await waitScene(page, (x) => x.pair);
    ok(!!s, "two photos taken at the same place on the same day come on");
    const c = await caps(page);
    ok(c && c.c && !c.l && !c.r, "one caption for both (" + JSON.stringify(c) + ")");
    ok(c && c.c.text.indexOf("Copenhagen, Denmark") === 0 && near((c.c.left + c.c.right) / 2, 960, 2), "in the middle (" + (c && (c.c.left + c.c.right) / 2) + ")");
    await page.close();
  }

  // ---- 4: idle and back
  {
    const page = await open("ontv=1&immich=pairs&dockclassic=0&plex=1&secs=120", { idle_photo_seconds: 5 });
    await toZone(page, "grid");
    await press(page, "ArrowRight");
    const before = await focusAt(page);
    const wall = () => page.evaluate(() => { const e = document.querySelector("#scenes .scene.on"); if (!e) return ""; const i = e.querySelector("img"); const r = (i || e).getBoundingClientRect(); return [e.getAttribute("data-asset"), i && i.getAttribute("src"), r.left, r.top, r.width, r.height].join("|"); });
    const w0 = await wall();
    const meta0 = await caps(page);
    await page.waitForTimeout(5800);
    const idle = await page.evaluate(() => ({ on: document.documentElement.classList.contains("idle-photo"),
      apps: getComputedStyle(document.getElementById("apps-section")).opacity, shelf: getComputedStyle(document.getElementById("shelf-section")).opacity,
      quick: getComputedStyle(document.getElementById("quick")).visibility, meta: (document.getElementById("photo-meta") || { textContent: "" }).textContent,
      clock: getComputedStyle(document.querySelector(".top .clock")).visibility }));
    ok(idle.on, "idle comes on");
    ok(+idle.apps === 0 && +idle.shelf === 0, "the dock and the row fade out (" + idle.apps + ", " + idle.shelf + ")");
    ok(idle.quick === "hidden", "the buttons at the top right go too");
    // (one of the pretend photos has no place or date: then there is no caption before or after)
    ok(meta0 ? idle.meta === meta0.text && +(await caps(page)).opacity === 1 : idle.meta === "", "the caption stays as it was (" + JSON.stringify(idle) + ")");
    ok(idle.clock !== "hidden", "the clock stays");
    ok((await wall()) === w0, "the wallpaper did not move or change (" + w0 + ")");
    await press(page, "ArrowDown", 600);
    const back = await page.evaluate(() => ({ on: document.documentElement.classList.contains("idle-photo"), apps: getComputedStyle(document.getElementById("apps-section")).opacity }));
    ok(!back.on && +back.apps === 1, "the first key brings it back (" + JSON.stringify(back) + ")");
    ok((await focusAt(page)) === before, "with the focus where it was (" + before + ")");
    ok((await page.evaluate(() => window.__posts.filter((p) => p.indexOf("/api/launch") === 0).length)) === 0, "and nothing opened");
    ok((await wall()) === w0, "the wallpaper is still the same");
    ok(page.errors.length === 0, "no page errors (" + page.errors.join(" | ") + ")");
    await page.close();
  }
} catch (e) {
  fails.push(String(e && e.stack || e));
  console.log("FAIL " + (e && e.stack || e));
}
await browser.close();
server.close();
if (fails.length) { console.log(fails.length + " failed, " + n + " passed"); process.exit(1); }
console.log("redesign bottom: " + n + " checks passed");
