// The picture frame (the frame button at the top right: photos only, the TV kept awake, kept after a restart) and
// the on-TV app's start on the first app. The on-TV app's preview, ?mock=1&ontv=1.
// Needs Playwright (Chromium). Without it the test says so and passes:
//   COUCHTV_PLAYWRIGHT=<a folder whose node_modules has playwright> node tests/test_frame_browser.mjs
import { createRequire } from "node:module";
import http from "node:http"; import fs from "node:fs"; import path from "node:path";
import { fileURLToPath } from "node:url";
const ROOT = path.join(path.dirname(fileURLToPath(import.meta.url)), "..");
let chromium;
try { chromium = createRequire(path.join(process.env.COUCHTV_PLAYWRIGHT || process.cwd(), "package.json"))("playwright").chromium; }
catch (e) { console.log("SKIP: Playwright is not installed (set COUCHTV_PLAYWRIGHT to a folder that has it)"); process.exit(0); }
const server = http.createServer((req, res) => {
  const f = path.join(ROOT, path.normalize(decodeURIComponent(req.url.split("?")[0])).replace(/^(\.\.[/\\])+/, ""));
  if (!fs.existsSync(f) || fs.statSync(f).isDirectory()) { res.writeHead(404); res.end(); return; }
  const ty = { ".js": "text/javascript", ".css": "text/css", ".html": "text/html" }[path.extname(f)] || "application/octet-stream";
  res.writeHead(200, { "content-type": ty }); fs.createReadStream(f).pipe(res);
});
await new Promise((r) => server.listen(0, "127.0.0.1", r));
const BASE = "http://127.0.0.1:" + server.address().port + "/tv-home/web/index.html";
const b = await chromium.launch();
const ctx = await b.newContext({ viewport: { width: 1920, height: 1080 } });
let fails = 0, n = 0; const ok = (c, m) => { if (c) n++; else { fails++; console.log("FAIL " + m); } };
async function open(fresh, settings) {
  const page = await ctx.newPage();
  page.errs = []; page.on("pageerror", (e) => page.errs.push(String(e)));
  await page.route("http://tvos.invalid/**", (r) => r.fulfill({ status: 404, body: "" }));
  await page.route("http://tvos.invalid/immich/**", (r) => r.fulfill({ status: 200, contentType: "image/svg+xml",
    body: '<svg xmlns="http://www.w3.org/2000/svg" width="1600" height="900"><rect width="1600" height="900" fill="#456"/></svg>' }));
  if (fresh) {
    await page.goto(BASE + "?mock=1&reset=1");
    await page.evaluate((st) => { localStorage.clear(); if (st) localStorage.setItem("mock:tvhome.settings", JSON.stringify({ s: st, updated: Date.now(), pending: true })); }, settings || null);
  }
  await page.goto(BASE + "?mock=1&ontv=1&immich=pairs&dockclassic=0&plex=1");
  await page.waitForFunction(() => window.tv && document.querySelectorAll("#grid .app").length > 2);
  await page.waitForTimeout(1500);
  return page;
}
const press = async (page, k, w) => { await page.keyboard.press(k); await page.waitForTimeout(w || 220); };
const where = (page) => page.evaluate(() => {
  const q = document.querySelector("#qbtns .qbtn.focus"); if (q) return "quick:" + q.id;
  const g = [...document.querySelectorAll("#grid .app")].findIndex((e) => e.classList.contains("focus")); if (g >= 0) return "grid:" + g;
  if (document.querySelector("#people.focus, #people > .focus")) return "people";
  const s = [...document.querySelectorAll("#shelf > *")].findIndex((e) => e.classList.contains("focus")); if (s >= 0) return "shelf:" + s;
  return "?";
});
const cls = (page) => page.evaluate(() => document.documentElement.className);
const kept = (page) => page.evaluate(() => { try { return JSON.parse(localStorage.getItem("mock:tvhome.settings")).s.frame_mode; } catch (e) { return null; } });
// up to the top row (the people switch, or a round button), then along it to the frame button
async function toFrame(page) {
  for (let k = 0; k < 8 && !/^(quick|people)/.test(await where(page)); k++) await press(page, "ArrowUp", 200);
  // past each person in the switch, then into the round buttons
  for (let k = 0; k < 6 && (await where(page)) === "people"; k++) await press(page, "ArrowRight", 200);
  for (let k = 0; k < 6 && (await where(page)) !== "quick:q-frame"; k++) await press(page, "ArrowLeft", 150);
  return (await where(page)) === "quick:q-frame";
}

try {
  // ---- the start: the first app, also after Home
  {
    const page = await open(true, { idle_photo_seconds: 5 });
    ok((await where(page)) === "grid:0", "the home starts on the first app (" + (await where(page)) + ")");
    await press(page, "ArrowUp", 200); await press(page, "ArrowUp", 200);
    await page.evaluate(() => window.tv.home()); await page.waitForTimeout(400);
    ok((await where(page)) === "grid:0", "Home: back on the first app (" + (await where(page)) + ")");
    // ---- the picture frame: a button before Photo information
    const order = await page.evaluate(() => [...document.querySelectorAll("#qbtns .qbtn")].map((e) => e.id));
    ok(order.slice(-3).join() === "q-frame,q-photoinfo,q-settings", "the frame button sits before i and the gear (" + order.join() + ")");
    ok(await toFrame(page), "the remote reaches the frame button (" + (await where(page)) + ")");
    await press(page, "Enter", 400);
    ok(/\bframe-mode\b/.test(await cls(page)), "OK: a picture frame");
    ok(/Picture frame on/.test(await page.evaluate(() => document.body.innerText)), "it says so");
    await page.waitForTimeout(1800);
    ok(/\bidle-photo\b/.test(await cls(page)), "straight to the photos only");
    ok((await kept(page)) === true, "kept on this TV (" + (await kept(page)) + ")");
    // a key: the rows come back, the frame stays; then they go again by themselves
    await press(page, "ArrowDown", 400);
    ok(!/\bidle-photo\b/.test(await cls(page)) && /\bframe-mode\b/.test(await cls(page)), "a key brings the rows back, still a frame");
    await page.waitForTimeout(5600);
    ok(/\bidle-photo\b/.test(await cls(page)), "and they go again after the idle time");
    ok(page.errs.length === 0, "no page errors " + page.errs.join(" | "));
    await page.close();
  }
  // ---- a restart: still a picture frame; the button again: back to normal
  {
    const page = await open(false);
    ok(/\bframe-mode\b/.test(await cls(page)) && /\bidle-photo\b/.test(await cls(page)), "after a restart: still a picture frame, photos only (" + (await cls(page)) + ")");
    await press(page, "ArrowDown", 400);   // wake
    ok(await toFrame(page), "to the frame button");
    ok(await page.evaluate(() => document.getElementById("q-frame").classList.contains("set")), "the button shows it is on");
    await press(page, "Enter", 500);
    ok(!/\bframe-mode\b/.test(await cls(page)), "OK again: back to normal");
    await page.waitForTimeout(2000);
    ok(!/\bidle-photo\b/.test(await cls(page)), "and the rows stay");
    ok((await kept(page)) === false, "kept off");
    await page.close();
  }
  // ---- a computer at home (not the on-TV app): upstream's default, the main content (keep watching) first
  {
    const page = await ctx.newPage();
    await page.goto(BASE + "?mock=1&reset=1"); await page.evaluate(() => localStorage.clear());
    await page.goto(BASE + "?mock=1");
    await page.waitForFunction(() => window.tv && document.querySelectorAll("#grid .app").length > 2); await page.waitForTimeout(1200);
    ok((await where(page)) === "shelf:0", "away from the on-TV app the start is upstream's: the first card (" + (await where(page)) + ")");
    await page.close();
  }
} catch (e) { fails++; console.log("FAIL " + (e && e.stack || e)); }
await b.close(); server.close();
if (fails) { console.log(fails + " failed, " + n + " passed"); process.exit(1); }
console.log("Picture frame and the first app: " + n + " checks passed");
