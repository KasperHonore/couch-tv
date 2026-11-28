// Settings and Photo information at the top right (spec D3, docs/SPEC-GAP-ANALYSIS.md 1.10), in a real browser
// at 1920x1080 (the TV home's ?mock preview), with home.dock_classic off and on:
//  1. off: the gear tile leaves the dock, the top right has Photo information (i) and Settings after the other
//     quick buttons, and the moon (Sleep timer) is not there; on: the moon is there, the gear is in the dock;
//  2. focus (off): Up from a card under the top right reaches its buttons, Right and Left move across them, Down
//     goes back to the card it came from; Back from the gear menu and from Home settings puts the focus back on
//     the Settings button at the top right; on: closing Home settings lands on the gear tile, as before;
//  3. Photo information: its card opens, Back closes it on the i; a page part can take it over (window.CouchPhotoInfo.open);
//  4. the Sleep timer is in Home settings, This TV (off only), OK goes 15, 30, 60, 90 minutes, then Off;
//  5. the Classic look and the default away from the on-TV app keep the gear tile and the moon.
// Needs Playwright (Chromium). Without it the test says so and passes:
//   COUCHTV_PLAYWRIGHT=<a folder whose node_modules has playwright> node tests/test_top_gear_browser.mjs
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

async function open(query) {
  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
  page.errors = [];
  page.on("pageerror", (e) => page.errors.push(String(e)));
  await page.goto(BASE + "?mock=1&reset=1");
  await page.evaluate(() => localStorage.clear());
  await page.goto(BASE + "?mock=1&quick=sleep,look&" + query);
  await page.waitForFunction(() => window.tv && document.querySelectorAll("#grid .app").length > 3);
  await page.waitForTimeout(900);
  return page;
}
const press = async (page, k, wait) => { await page.keyboard.press(k); await page.waitForTimeout(wait || 220); };
const quickIds = (page) => page.evaluate(() => [...document.querySelectorAll("#qbtns .qbtn")].map((e) => e.id));
const GEAR = "com.android.tv.settings";   // the gear tile carries the TV's settings package
const gearTile = (page) => page.evaluate((p) => !!document.querySelector('#grid .app[data-pkg="' + p + '"]'), GEAR);
// where the focus is: ["quick", "q-settings"], ["shelf", 2], ["grid", 4], ["people", 0] or [null]
const focus = (page) => page.evaluate(() => {
  const q = document.querySelector("#qbtns .qbtn.focus");
  if (q) return ["quick", q.id];
  const cards = [...document.querySelectorAll("#shelf > *")], c = cards.findIndex((e) => e.classList.contains("focus"));
  if (c >= 0) return ["shelf", c];
  const tiles = [...document.querySelectorAll("#grid .app")], t = tiles.findIndex((e) => e.classList.contains("focus"));
  if (t >= 0) return ["grid", t, tiles[t].getAttribute("data-pkg")];
  if (document.querySelector("#people.focus, #people > .focus")) return ["people"];
  return [null];
});
const gearOpen = (page) => page.evaluate(() => document.getElementById("gear-pop").classList.contains("on"));
const settingsOpen = (page) => page.evaluate(() => document.getElementById("settings").classList.contains("on"));
// from wherever the remote starts: onto the last card in the row
async function toLastCard(page) {
  for (let k = 0; k < 6 && (await focus(page))[0] !== "shelf"; k++) await press(page, (await focus(page))[0] === "grid" ? "ArrowUp" : "ArrowDown", 250);
  for (let k = 0; k < 12; k++) await press(page, "ArrowRight", 120);
  return focus(page);
}
async function toQuick(page, id) {
  for (let k = 0; k < 10; k++) {
    const f = await focus(page);
    if (f[0] !== "quick" || f[1] === id) break;
    const ids = await quickIds(page);
    await press(page, ids.indexOf(f[1]) < ids.indexOf(id) ? "ArrowRight" : "ArrowLeft", 150);
  }
  return focus(page);
}
async function closeSettings(page) {
  for (let k = 0; k < 4 && await settingsOpen(page); k++) await press(page, "Escape", 350);
}

try {
  // ---- 1 to 4, home.dock_classic off (the on-TV app's default)
  {
    const page = await open("ontv=1");
    const ids = await quickIds(page);
    ok(ids.slice(-2).join() === "q-photoinfo,q-settings", "off: Photo information and Settings at the end of the top right (" + ids.join() + ")");
    ok(ids.indexOf("q-sleep") < 0, "off: no moon at the top right");
    ok(ids.indexOf("q-look") < 0, "off: no look switch at the top right (it is in Home settings)");
    ok(!(await gearTile(page)), "off: no gear tile in the dock");
    const tiles = await page.evaluate(() => [...document.querySelectorAll("#grid .app")].map((e) => e.getAttribute("data-pkg")));
    ok(tiles[tiles.length - 1] === "more", "off: All apps is still the last tile");
    ok(await page.evaluate(() => document.getElementById("q-settings").getAttribute("aria-label")) === "Settings", "off: the Settings button says what it is");

    // Up from the last card (at the left, under the people): the people; Right along them to the top right;
    // Down: back to that card
    const card = await toLastCard(page);
    ok(card[0] === "shelf", "off: on a card in the row (" + card.join() + ")");
    await press(page, "ArrowUp");
    let f = await focus(page);
    ok(f[0] === "people", "off: Up from a card on the left: the people (" + f.join() + ")");
    for (let k = 0; k < 6 && (await focus(page))[0] !== "quick"; k++) await press(page, "ArrowRight", 150);
    f = await focus(page);
    ok(f[0] === "quick" && f[1] === "q-photoinfo", "off: Right past the people: the first button at the top right (" + f.join() + ")");
    await press(page, "ArrowDown");
    f = await focus(page);
    ok(f[0] === "shelf" && f[1] === card[1], "off: Down from the top right goes back to that card (" + f.join() + ")");
    // Up from the last dock tile (All apps, no card above it): straight to the nearest button at the top right
    for (let k = 0; k < 4 && (await focus(page))[0] !== "grid"; k++) await press(page, "ArrowDown", 200);
    for (let k = 0; k < 14 && (await focus(page))[2] !== "more"; k++) await press(page, "ArrowRight", 120);
    const last = await focus(page);
    ok(last[2] === "more", "off: on All apps (" + last.join() + ")");
    await press(page, "ArrowUp");
    f = await focus(page);
    ok(f[0] === "quick", "off: Up from a tile under the top right reaches its buttons (" + f.join() + ")");
    f = await toQuick(page, "q-settings");
    ok(f[1] === "q-settings", "off: Right reaches Settings");
    await press(page, "ArrowLeft");
    ok((await focus(page))[1] === "q-photoinfo", "off: Left from Settings: Photo information");
    await press(page, "ArrowRight");
    await press(page, "ArrowDown");
    f = await focus(page);
    ok(f[0] === "grid" && f[1] === last[1], "off: Down goes back to the tile it came from (" + f.join() + ")");

    // the gear menu under the button, and Back puts the focus back on it
    await press(page, "ArrowUp");
    await toQuick(page, "q-settings");
    await press(page, "Enter", 350);
    ok(await gearOpen(page), "off: OK on Settings opens the gear menu");
    ok((await focus(page))[1] === "q-settings", "off: the Settings button stays lit while its menu is open");
    const pos = await page.evaluate(() => { const p = document.getElementById("gear-pop").getBoundingClientRect(), b = document.getElementById("q-settings").getBoundingClientRect(); return [p.top, b.bottom, p.right, innerWidth]; });
    ok(pos[0] >= pos[1] && pos[2] <= pos[3], "off: the menu opens under the button, on the screen (" + pos.join() + ")");
    await press(page, "Escape", 350);
    ok(!(await gearOpen(page)), "off: Back closes the gear menu");
    f = await focus(page);
    ok(f[0] === "quick" && f[1] === "q-settings", "off: Back from the gear menu: on Settings again (" + f.join() + ")");

    // Home settings, and Back out of it: on Settings again
    await press(page, "Enter", 350);
    await press(page, "Enter", 600);
    ok(await settingsOpen(page), "off: Home settings opens from the gear menu");
    await closeSettings(page);
    ok(!(await settingsOpen(page)), "off: Back closes Home settings");
    f = await focus(page);
    ok(f[0] === "quick" && f[1] === "q-settings", "off: Back from Home settings restores the exact focus (" + f.join() + ")");

    // Photo information: its card about the scene on screen (tests/test_immich_photos_browser.mjs has the rest),
    // Back closes it on the i again; a page part can still take the button over
    await toQuick(page, "q-photoinfo");
    await press(page, "Enter", 300);
    ok(await page.evaluate(() => { const p = document.getElementById("photo-info"); return !!p && p.classList.contains("on") && !!p.getAttribute("data-scene"); }), "off: Photo information opens its card");
    await press(page, "Escape", 300);
    f = await focus(page);
    ok(f[0] === "quick" && f[1] === "q-photoinfo" && await page.evaluate(() => !document.getElementById("photo-info").classList.contains("on")), "off: Back closes it, on the i again (" + f.join() + ")");
    await page.evaluate(() => { window.__pi = 0; window.CouchPhotoInfo = { open: () => { window.__pi++; } }; });
    await press(page, "Enter", 300);
    ok(await page.evaluate(() => window.__pi) === 1, "off: window.CouchPhotoInfo.open takes over the button");

    // the Settings key on the remote (the TV's own gear key) still opens the menu from the dock, and Back returns there
    await press(page, "ArrowDown");
    for (let k = 0; k < 4 && (await focus(page))[0] !== "grid"; k++) await press(page, "ArrowDown", 200);
    const tile = await focus(page);
    await page.evaluate(() => window.tv.settingsKey());
    await page.waitForTimeout(300);
    ok(await gearOpen(page), "off: the Settings key opens the gear menu from the dock");
    await press(page, "Escape", 350);
    f = await focus(page);
    ok(f[0] === "grid" && f[1] === tile[1], "off: Back from it: the same app tile (" + f.join() + " / " + tile.join() + ")");

    // the Sleep timer row in This TV
    await page.evaluate(() => window.tv.settingsKey());
    await page.waitForTimeout(300);
    await press(page, "Enter", 600);
    const secs = await page.evaluate(() => [...document.querySelectorAll("#set-secs .ssec")].map((e) => e.textContent.trim()));
    const ti = secs.findIndex((x) => /^This TV/.test(x));
    ok(ti >= 0, "off: Home settings has This TV (" + secs.join(" | ") + ")");
    for (let k = 0; k < ti; k++) await press(page, "ArrowDown", 120);
    await press(page, "ArrowRight", 300);
    const rows = () => page.evaluate(() => [...document.querySelectorAll("#set-rows .srow")].map((e) => [e.textContent.trim(), e.classList.contains("focus")]));
    let r = await rows();
    const si = r.findIndex((x) => /^Sleep timer/.test(x[0]));
    ok(si >= 0 && /Off/.test(r[si][0]), "off: This TV has the Sleep timer, Off (" + (r[si] || [""])[0] + ")");
    for (let k = 0; k < 8 && !(await rows())[si][1]; k++) await press(page, "ArrowDown", 120);
    await press(page, "Enter", 300);
    r = await rows();
    ok(/15 min/.test(r[si][0]), "off: OK sets 15 minutes (" + r[si][0] + ")");
    await press(page, "Enter", 300);
    ok(/30 min/.test((await rows())[si][0]), "off: then 30");
    for (let k = 0; k < 3; k++) await press(page, "Enter", 300);
    ok(/Off$/.test((await rows())[si][0]) && !/min$/.test((await rows())[si][0]), "off: after 90 it is Off again (" + (await rows())[si][0] + ")");
    await closeSettings(page);
    ok(!page.errors.length, "off: no page errors (" + page.errors.join("; ") + ")");
    await page.close();
  }

  // ---- home.dock_classic on (the default away from the on-TV app): as it always was
  for (const q of ["ontv=1&dockclassic=1", ""]) {
    const label = q ? "on (dockclassic=1)" : "on (the default, no on-TV app)";
    const page = await open(q);
    const ids = await quickIds(page);
    ok(ids.join() === "q-sleep,q-look", label + ": the top right as before (" + ids.join() + ")");
    ok(await gearTile(page), label + ": the gear tile is in the dock");
    const card = await toLastCard(page);
    await press(page, "ArrowUp");
    const up = await focus(page);
    ok(up[0] === "people", label + ": Up from a card goes to the people, as before (" + up.join() + ")");
    // the gear tile, Home settings, Back: on the gear tile
    for (let k = 0; k < 4 && (await focus(page))[0] !== "grid"; k++) await press(page, "ArrowDown", 200);
    for (let k = 0; k < 14 && (await focus(page))[2] !== GEAR; k++) await press(page, "ArrowRight", 120);
    ok((await focus(page))[2] === GEAR, label + ": the gear tile is reachable");
    const at = (await focus(page))[1];
    await press(page, "Enter", 350);
    ok(await gearOpen(page), label + ": OK on the gear tile opens its menu");
    await press(page, "Enter", 600);
    await closeSettings(page);
    const f = await focus(page);
    ok(f[0] === "grid" && f[1] === at, label + ": closing Home settings lands on the gear tile (" + f.join() + ")");
    ok(!page.errors.length, label + ": no page errors (" + page.errors.join("; ") + ")");
    void card;
    await page.close();
  }

  // ---- the Loop look (a Night layout) moves the gear too, and its glass mask follows the buttons
  {
    const page = await open("ontv=1&theme=loop");
    const ids = await quickIds(page);
    ok(ids.slice(-2).join() === "q-photoinfo,q-settings" && ids.indexOf("q-sleep") < 0, "Loop look: Photo information and Settings at the top right (" + ids.join() + ")");
    ok(!(await gearTile(page)), "Loop look: no gear tile");
    ok(!page.errors.length, "Loop look: no page errors (" + page.errors.join("; ") + ")");
    await page.close();
  }

  // ---- the Classic look keeps its gear tile and the moon even with dock_classic off
  {
    const page = await open("ontv=1&theme=classic");
    const ids = await quickIds(page);
    ok(ids.indexOf("q-sleep") >= 0 && ids.indexOf("q-settings") < 0, "Classic look: the quick buttons as before (" + ids.join() + ")");
    // the Classic look's tiles carry no data-pkg: find the gear tile by its name
    ok(await page.evaluate(() => [...document.querySelectorAll("#grid .app")].some((e) => /^Settings$/.test(e.textContent.trim()))), "Classic look: the gear tile is still there");
    ok(!page.errors.length, "Classic look: no page errors (" + page.errors.join("; ") + ")");
    await page.close();
  }
} finally {
  await browser.close();
  server.close();
}
console.log(fails.length ? "FAILED " + fails.length + ", passed " + n : "top right Settings: " + n + " checks passed");
process.exit(fails.length ? 1 : 0);
