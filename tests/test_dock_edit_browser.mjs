// The Night dock with home.dock_classic on and off (spec D3, docs/SPEC-GAP-ANALYSIS.md 1.9), in a real
// browser at 1920x1080 (the TV home's ?mock preview):
//  1. Back while an app is picked up: classic puts it down where it is and saves; the new dock cancels the
//     move, puts the old order back and saves nothing;
//  2. Hold OK menu: the new dock has Remove from dock, which takes the app out of the dock into All apps
//     (still installed, a badge marks the dock's apps there, sorted by name); classic has no such item;
//  3. a new app: classic pins it at the end of a dock with room; the new dock leaves it in All apps;
//  4. the last tile: All apps with a four squares icon (new), More apps with three dots (classic), and the
//     default: new on the on-TV app (?ontv=1), classic everywhere else; a design's dock widget draws its All apps
//     tile the same way.
// Needs Playwright (Chromium). Without it the test says so and passes:
//   COUCHTV_PLAYWRIGHT=<a folder whose node_modules has playwright> node tests/test_dock_edit_browser.mjs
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
const PLEX = "com.plexapp.android";

async function open(query, before) {
  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
  page.errors = [];
  page.on("pageerror", (e) => page.errors.push(String(e)));
  await page.goto(BASE + "?mock=1&reset=1");
  await page.evaluate((b) => { localStorage.clear(); Object.keys(b || {}).forEach((k) => localStorage.setItem(k, JSON.stringify(b[k]))); }, before);
  await page.goto(BASE + "?mock=1&" + query);
  await page.waitForFunction(() => window.tv && document.querySelectorAll("#grid .app").length > 3);
  await page.waitForTimeout(900);
  return page;
}
const press = async (page, k, wait) => { await page.keyboard.press(k); await page.waitForTimeout(wait || 220); };
async function hold(page) { await page.keyboard.down("Enter"); await page.waitForTimeout(900); await page.keyboard.up("Enter"); await page.waitForTimeout(350); }
// the dock's tiles: [package or kind, name]
const tiles = (page) => page.evaluate(() => [...document.querySelectorAll("#grid .app")].map((e) => [e.getAttribute("data-pkg"), (e.querySelector(".label") || e).textContent.trim(), e.classList.contains("pinned")]));
const dockApps = async (page) => (await tiles(page)).map((x) => x[0]).filter((p) => p && p.indexOf(".") > 0 && p !== "com.android.tv.settings");
const focusAt = (page) => page.evaluate(() => [...document.querySelectorAll("#grid .app")].findIndex((e) => e.classList.contains("focus")));
async function toDock(page, i) {
  for (let k = 0; k < 6 && (await focusAt(page)) < 0; k++) await press(page, "ArrowDown", 250);
  let at = await focusAt(page);
  for (let k = 0; k < 20 && at !== i; k++) { await press(page, at < i ? "ArrowRight" : "ArrowLeft", 150); at = await focusAt(page); }
  return at === i;
}
const menu = (page) => page.evaluate(() => document.querySelector("#app-pop.on") ? [...document.querySelectorAll("#app-pop .grow b")].map((b) => b.textContent) : null);
async function choose(page, label) {
  const items = await menu(page) || [];
  const i = items.indexOf(label);
  if (i < 0) return false;
  for (let k = 0; k < i; k++) await press(page, "ArrowDown", 120);
  await press(page, "Enter", 450);
  return true;
}
const savedOrder = (page) => page.evaluate(() => { try { return JSON.parse(localStorage.getItem("mock:tvhome.order.tv") || "null"); } catch (e) { return null; } });
const hint = (page) => page.evaluate(() => document.getElementById("hint").textContent);

try {
  for (const classic of [false, true]) {
    const label = classic ? "dock_classic on" : "dock_classic off";
    // ---- 1. Back while an app is picked up
    {
      const page = await open("dockclassic=" + (classic ? 1 : 0));
      const before = await dockApps(page);
      ok(await toDock(page, 0), label + ": the remote reaches the first app in the dock");
      await hold(page);
      const m = await menu(page);
      ok(m && m[0] === "Move", label + ": hold OK opens the app menu with Move first (" + (m || []).join(", ") + ")");
      ok(m && (m.indexOf("Remove from dock") >= 0) === !classic, label + ": Remove from dock is " + (classic ? "not " : "") + "in the menu (" + (m || []).join(", ") + ")");
      await choose(page, "Move");
      ok(await page.evaluate(() => !!document.querySelector("#grid .app.lifted")), label + ": Move picks the app up");
      ok(/Back/.test(await hint(page)) === !classic, label + ": the hint " + (classic ? "does not mention" : "says") + " Back (" + await hint(page) + ")");
      await press(page, "ArrowRight", 300);
      const moved = await dockApps(page);
      ok(moved[0] === before[1] && moved[1] === before[0], label + ": Right moves it one place (" + moved.slice(0, 3).join(", ") + ")");
      await press(page, "Escape", 400);
      ok(!(await page.evaluate(() => !!document.querySelector("#grid .app.lifted"))), label + ": Back puts the app down");
      const after = await dockApps(page);
      if (classic) {
        ok(after[0] === before[1] && after[1] === before[0], label + ": Back keeps the move (" + after.slice(0, 3).join(", ") + ")");
        const so = await savedOrder(page);
        ok(so && so.packages[0] === before[1], label + ": and saves it");
      } else {
        ok(JSON.stringify(after) === JSON.stringify(before), label + ": Back cancels, the dock is as it was (" + after.slice(0, 3).join(", ") + ")");
        ok(await savedOrder(page) === null, label + ": nothing was saved");
        ok(/cancelled/i.test(await hint(page)), label + ": it says the move was cancelled (" + await hint(page) + ")");
        ok(after[await focusAt(page)] === before[0], label + ": the focus stays on the app that was picked up");
        // OK still commits a move
        await hold(page); await choose(page, "Move"); await press(page, "ArrowRight", 300); await press(page, "Enter", 400);
        const committed = await dockApps(page);
        ok(committed[1] === before[0] && (await savedOrder(page) || { packages: [] }).packages[1] === before[0], label + ": OK puts it down and saves the move");
      }
      ok(page.errors.length === 0, label + ": no page errors (" + page.errors.join(" | ") + ")");
      await page.close();
    }
    // ---- 2. Remove from dock, All apps
    {
      const page = await open("dockclassic=" + (classic ? 1 : 0));
      const all = await tiles(page);
      const last = all[all.length - 1];
      ok(last[0] === "more" && last[1] === (classic ? "More apps" : "All apps"), label + ": the last tile is " + (classic ? "More apps" : "All apps") + " (" + last[1] + ")");
      const icon = await page.evaluate(() => { const e = [...document.querySelectorAll('#grid .app[data-pkg="more"] svg')][0]; return e ? { rects: e.querySelectorAll("rect").length, circles: e.querySelectorAll("circle").length } : null; });
      ok(icon && (classic ? icon.circles === 3 && icon.rects === 0 : icon.rects === 4 && icon.circles === 0), label + ": its icon is " + (classic ? "three dots" : "four squares") + " (" + JSON.stringify(icon) + ")");
      if (!classic) {
        const before = await dockApps(page);
        const gone = before[1];
        await toDock(page, 1);
        await hold(page);
        ok(await choose(page, "Remove from dock"), label + ": Remove from dock is chosen");
        const after = await dockApps(page);
        ok(after.indexOf(gone) < 0 && after.length >= before.length - 1, label + ": the app is out of the dock (" + gone + ")");
        ok(/All apps/.test(await hint(page)), label + ": it says where the app went (" + await hint(page) + ")");
        const so = await savedOrder(page);
        ok(so && so.packages.indexOf(gone) === so.line, label + ": saved first in line behind All apps");
        // All apps: every app, by name, the dock's ones with a badge, the removed one without
        const t2 = await tiles(page);
        await toDock(page, t2.length - 1);
        await press(page, "Enter", 600);
        ok(await page.evaluate(() => document.documentElement.classList.contains("expanded")), label + ": OK on All apps opens it");
        const lib = (await tiles(page)).filter((x) => x[0] && x[0].indexOf(".") > 0 && x[0] !== "com.android.tv.settings");
        const names = lib.map((x) => x[1]);
        const sorted = names.slice().sort((a, b) => a.localeCompare(b, undefined, { sensitivity: "base" }));
        ok(JSON.stringify(names) === JSON.stringify(sorted), label + ": All apps is in name order (" + names.slice(0, 5).join(", ") + ")");
        const removed = lib.filter((x) => x[0] === gone)[0];
        ok(removed && !removed[2], label + ": the removed app is still in All apps, without the dock badge");
        ok(after.every((p) => (lib.filter((x) => x[0] === p)[0] || [])[2] === true), label + ": every app in the dock has the badge in All apps");
        ok(await page.evaluate(() => document.querySelectorAll("#grid .app.pinned .pin").length) === after.length, label + ": one badge per dock app");
        await press(page, "Escape", 500);
        ok(!(await page.evaluate(() => document.documentElement.classList.contains("expanded"))), label + ": Back closes All apps");
      } else {
        ok(!(await tiles(page)).some((x) => x[2]), label + ": no badges");
      }
      ok(page.errors.length === 0, label + ": no page errors (" + page.errors.join(" | ") + ")");
      await page.close();
    }
    // ---- 3. a new app (Plex) on a dock with room
    {
      const order = { order: ["com.google.android.youtube.tv", "com.netflix.ninja", "au.net.abc.iview"], line: 3 };
      const page = await open("newapp=1&dockclassic=" + (classic ? 1 : 0), { "mock:api.order": order });
      await page.waitForTimeout(600);
      const dock = await dockApps(page);
      if (classic) ok(dock.indexOf(PLEX) === 3, label + ": the new app joins the end of the dock (" + dock.join(", ") + ")");
      else {
        ok(dock.indexOf(PLEX) < 0 && dock.length === 3, label + ": the new app is not pinned, the dock is as it was (" + dock.join(", ") + ")");
        const so = await savedOrder(page);
        ok(so && so.line === 3 && so.packages[3] === PLEX, label + ": it waits first in line in All apps");
        const t2 = await tiles(page);
        await toDock(page, t2.length - 1);
        await press(page, "Enter", 600);
        const lib = await tiles(page);
        ok(lib.some((x) => x[0] === PLEX), label + ": All apps has it");
        ok(await page.evaluate((p) => !!document.querySelector('#grid .app[data-pkg="' + p + '"] .dot'), PLEX), label + ": with the New dot");
      }
      ok(page.errors.length === 0, label + ": no page errors (" + page.errors.join(" | ") + ")");
      await page.close();
    }
  }
  // ---- 4b. a Couch TV Studio design's dock widget: its All apps tile follows the same setting
  const design = { v: 1, background: { colour: "#26303f" }, objects: [
    { id: "d", type: "widget", kind: "dock", x: 80, y: 760, w: 1160, h: 160, opts: { apps: ["netflix", "stan"] } }] };
  for (const classic of [false, true]) {
    const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
    const errors = [];
    page.on("pageerror", (e) => errors.push(String(e)));
    await page.goto(BASE + "?mock=1&reset=1");
    await page.evaluate((d) => { localStorage.clear(); localStorage.setItem("tvdesigner.design", JSON.stringify(d)); }, design);
    await page.goto(BASE + "?mock=1&design=local&dockclassic=" + (classic ? 1 : 0));
    await page.waitForFunction(() => document.querySelector('.cw-o[data-obj="d"] .cw-more svg'));
    const icon = await page.evaluate(() => { const s = document.querySelector('.cw-o[data-obj="d"] .cw-more svg'); return { rects: s.querySelectorAll("rect").length, circles: s.querySelectorAll("circle").length }; });
    ok(classic ? icon.circles === 3 : icon.rects === 4, "design dock, dock_classic " + (classic ? "on" : "off") + ": the All apps tile is " + (classic ? "three dots" : "four squares") + " (" + JSON.stringify(icon) + ")");
    ok(errors.length === 0, "design dock: no page errors (" + errors.join(" | ") + ")");
    await page.close();
  }
  // ---- 4. the default: new on the on-TV app, classic elsewhere
  for (const ontv of [true, false]) {
    const page = await open(ontv ? "ontv=1" : "");
    const all = await tiles(page);
    const want = ontv ? "All apps" : "More apps";
    ok(all[all.length - 1][1] === want, (ontv ? "on-TV app" : "bridge or preview") + ": the last tile is " + want + " by default (" + all[all.length - 1][1] + ")");
    ok(page.errors.length === 0, "default " + ontv + ": no page errors (" + page.errors.join(" | ") + ")");
    await page.close();
  }
} finally {
  await browser.close();
  server.close();
}
console.log(fails.length ? "FAILED " + fails.length + ", passed " + n : "dock edit: " + n + " checks passed");
process.exit(fails.length ? 1 : 0);
