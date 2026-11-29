// Profile session isolation and the per-person dock (docs/SPEC-GAP-ANALYSIS.md 1.5 and 1.8), in a real
// browser at 1920x1080 (the TV home's ?mock preview served as the on-TV app, ?ontv=1):
//  1. Keep watching asks only for the person watching (never everyone's list up front);
//  2. A -> B -> A -> B with a slow answer for A: right after each switch the row is empty (no other person's
//     cards), B never shows A's cards, and A's late answer, asked for before the last switch, is dropped;
//  3. an answer the on-TV app stamps with another person's "who" is dropped;
//  4. each person has their own dock: Remove from dock for Person 1 saves with "who" (and in
//     tvhome.order.tv.person1), Person 2's dock is unchanged, and switching back brings Person 1's again;
//  5. away from the on-TV app the dock stays one per TV (no "who" sent, the old tvhome.order.tv key).
// Needs Playwright (Chromium). Without it the test says so and passes:
//   COUCHTV_PLAYWRIGHT=<a folder whose node_modules has playwright> node tests/test_profile_session_browser.mjs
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

// every call the page makes goes through window.MOCK_API: record them, and slow some down
async function spy(page) {
  await page.evaluate(() => {
    const real = window.MOCK_API;
    window.__calls = [];
    window.__slow = {};      // "/api/continue?who=person1" -> extra milliseconds
    window.__forge = null;   // a function(path, answer) that may change the answer
    window.MOCK_API = function (method, p, body) {
      window.__calls.push({ method, path: p, body: body ? JSON.parse(JSON.stringify(body)) : null, at: Date.now() });
      const extra = Object.keys(window.__slow).filter((k) => p.indexOf(k) === 0).map((k) => window.__slow[k])[0] || 0;
      return real(method, p, body).then((j) => new Promise((r) => setTimeout(() => r(window.__forge ? window.__forge(p, j) : j), extra)));
    };
  });
}
async function open(query) {
  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
  page.errors = [];
  page.on("pageerror", (e) => page.errors.push(String(e)));
  await page.goto(BASE + "?mock=1&reset=1");
  await page.evaluate(() => localStorage.clear());
  await page.goto(BASE + "?mock=1&" + query);
  await page.waitForFunction(() => window.tv && document.querySelectorAll("#grid .app").length > 3);
  await page.waitForTimeout(1200);
  return page;
}
const press = async (page, k, wait) => { await page.keyboard.press(k); await page.waitForTimeout(wait || 200); };
const titles = (page) => page.evaluate(() => [...document.querySelectorAll("#shelf > .tile b")].map((b) => b.textContent));
const waiting = (page) => page.evaluate(() => !!document.querySelector("#shelf .shelf-wait"));
const zoneOf = (page) => page.evaluate(() => {
  if (document.querySelector("#qbtns .qbtn.focus")) return "quick";
  if (document.querySelector("#people .focus, #people.focus")) return "people";
  if (document.querySelector("#shelf > .focus")) return "shelf";
  if (document.querySelector("#grid .app.focus")) return "grid";
  return "";
});
// to the people switch at the top left (from a quick button, Left goes there)
async function toPeople(page) {
  for (let k = 0; k < 8; k++) {
    const z = await zoneOf(page);
    if (z === "people") return true;
    await press(page, z === "quick" ? "ArrowLeft" : "ArrowUp", 180);
  }
  return (await zoneOf(page)) === "people";
}
// the two-person switch: OK on the name picks it (Left and Right only move the outline)
async function pick(page, idx) {
  await press(page, idx === 1 ? "ArrowRight" : "ArrowLeft", 120);
  await press(page, "Enter", 40);
}
const continueCalls = (page) => page.evaluate(() => window.__calls.filter((c) => c.path.indexOf("/api/continue?") === 0).map((c) => c.path));
// what the mock gives each person: the sample shows split between them (mock.js /api/continue)
async function listOf(page, who) {
  return page.evaluate((w) => window.MOCK_API("GET", "/api/continue?who=" + w).then((j) => j.items.map((x) => x.title)), who);
}

try {
  // ---- 1 and 2: only the person watching, and A -> B -> A -> B with a slow A
  {
    const page = await open("ontv=1&dockclassic=0&quick=look");
    await spy(page);
    const A = await listOf(page, "person1"), B = await listOf(page, "person2");
    ok(A.length && B.length && A.every((x) => B.indexOf(x) < 0), "the two people have different shows (" + A.join() + " / " + B.join() + ")");
    await page.evaluate(() => { window.__calls = []; window.tv.resume && window.tv.resume(); });
    await page.waitForTimeout(1500);
    const asked = await continueCalls(page);
    ok(asked.length >= 1 && asked.every((p) => /who=person1\b/.test(p)), "a refresh asks only for the person watching (" + asked.join(" ") + ")");
    let shown = await titles(page);
    ok(shown.length && shown.every((x) => A.indexOf(x) >= 0), "Person 1's own cards to start (" + shown.join() + ")");

    ok(await toPeople(page), "the people switch can be reached");
    await page.evaluate(() => { window.__slow = { "/api/continue?who=person1": 1500, "/api/continue?who=person2": 400 }; window.__seen = []; });
    // watch the row on every frame from now on: which cards it ever shows
    await page.evaluate(() => {
      const look = () => { window.__seen.push([...document.querySelectorAll("#shelf > .tile b")].map((b) => b.textContent).join("|")); if (window.__watching) requestAnimationFrame(look); };
      window.__watching = true; look();
    });
    await pick(page, 1);   // A -> B
    shown = await titles(page);
    ok(shown.length === 0, "right after the switch to Person 2 the row is empty, not Person 1's (" + shown.join() + ")");
    ok(await waiting(page), "and it shows the neutral waiting state");
    await page.waitForTimeout(800);
    shown = await titles(page);
    ok(shown.length && shown.every((x) => B.indexOf(x) >= 0), "Person 2's own cards once they come (" + shown.join() + ")");
    await pick(page, 0);   // B -> A (A's answer takes 1.5 s)
    await page.waitForTimeout(250);
    shown = await titles(page);
    ok(shown.length === 0, "right after the switch back to Person 1 the row is empty, not Person 2's (" + shown.join() + ")");
    // A -> B again before A's answer came; B's own answer now takes longer than A's late one
    await page.evaluate(() => { window.__slow["/api/continue?who=person2"] = 2600; });
    await pick(page, 1);
    await page.waitForTimeout(1900);   // A's late answer has come by now, B's has not
    ok(await waiting(page), "Person 1's late answer does not end Person 2's wait (no \"Nothing for Person 2\" yet)");
    ok((await titles(page)).length === 0, "nor puts any cards in Person 2's row");
    await page.waitForTimeout(1300);   // and now B's has come
    await page.evaluate(() => { window.__watching = false; });
    shown = await titles(page);
    ok(shown.length && shown.every((x) => B.indexOf(x) >= 0), "Person 2 still sees their own cards after Person 1's late answer (" + shown.join() + ")");
    const seen = await page.evaluate(() => window.__seen);
    // from the first switch on: the row is Person 2's, empty, or (only while Person 1 is on the couch) Person 1's
    const bFrames = seen.filter((f) => f && f.split("|").some((x) => B.indexOf(x) >= 0));
    ok(seen.every((f) => !f || f.split("|").every((x) => A.indexOf(x) >= 0) || f.split("|").every((x) => B.indexOf(x) >= 0)), "no frame mixes two people's cards");
    ok(bFrames.length > 0, "Person 2's cards were seen");
    const last = seen.slice(-30);
    ok(last.every((f) => !f || f.split("|").every((x) => B.indexOf(x) >= 0)), "after the late answer the row never showed Person 1's cards again");
    ok(page.errors.length === 0, "no page errors (" + page.errors.join(" | ") + ")");
    await page.close();
  }

  // ---- 3: an answer for someone else (the on-TV app's "who") is dropped
  {
    const page = await open("ontv=1&dockclassic=0&quick=look");
    await spy(page);
    const A = await listOf(page, "person1");
    ok(await toPeople(page), "people reachable (3)");
    // the app answers Person 2's question with Person 1's list, stamped who: person1
    await page.evaluate((a) => {
      window.__forge = (p, j) => (p.indexOf("/api/continue?who=person2") === 0 ? Object.assign({}, j, { who: "person1", items: a.map((t, i) => ({ id: "x" + i, title: t, app: { package: "com.netflix.ninja", name: "Netflix" } })) }) : j);
    }, A);
    await pick(page, 1);
    await page.waitForTimeout(900);
    const shown = await titles(page);
    ok(shown.every((x) => A.indexOf(x) < 0), "an answer stamped for another person never shows (" + shown.join() + ")");
    ok(page.errors.length === 0, "no page errors (3): " + page.errors.join(" | "));
    await page.close();
  }

  // ---- 4: one dock per person on the on-TV app
  {
    const page = await open("ontv=1&dockclassic=0&quick=look");
    await spy(page);
    const dock = () => page.evaluate(() => [...document.querySelectorAll("#grid .app")].map((e) => e.getAttribute("data-pkg")));
    const first = (await dock())[0];
    // hold OK on the first app, Remove from dock
    // the first app: Home puts the focus there (the on-TV app also starts there; Left from it wraps to All apps)
    await page.evaluate(() => window.tv.home()); await page.waitForTimeout(400);
    const at = await page.evaluate(() => { const f = document.querySelector("#grid .app.focus"); return f && f.getAttribute("data-pkg"); });
    await page.keyboard.down("Enter"); await page.waitForTimeout(900); await page.keyboard.up("Enter"); await page.waitForTimeout(400);
    const items = await page.evaluate(() => [...document.querySelectorAll("#app-pop .grow b, .app-pop.on .grow b")].map((b) => b.textContent));
    const idx = items.indexOf("Remove from dock");
    ok(idx >= 0, "the hold menu has Remove from dock (" + items.join() + ")");
    for (let k = 0; k < idx; k++) await press(page, "ArrowDown", 120);
    await press(page, "Enter", 500);
    const p1 = await dock();
    ok(at && p1.indexOf(at) !== 0 && p1[0] !== at, "Person 1's dock lost " + at + " (" + p1.slice(0, 3).join() + ")");
    const posted = await page.evaluate(() => window.__calls.filter((c) => c.method === "POST" && c.path.indexOf("/api/app-order") === 0).map((c) => c.body));
    ok(posted.length && posted[posted.length - 1].who === "person1", "the change is saved with who: person1 (" + JSON.stringify(posted[posted.length - 1] || null) + ")");
    const keys = await page.evaluate(() => Object.keys(localStorage).filter((k) => k.indexOf("mock:tvhome.order.tv") === 0).map((k) => k.slice(5)));
    ok(keys.indexOf("tvhome.order.tv.person1") >= 0, "this TV keeps Person 1's copy under its own key (" + keys.join() + ")");

    ok(await toPeople(page), "people reachable (4)");
    await pick(page, 1);
    await page.waitForTimeout(900);
    const p2 = await dock();
    ok(p2[0] === first, "Person 2's dock is as it was (" + p2.slice(0, 3).join() + ")");
    const asked = await page.evaluate(() => window.__calls.filter((c) => c.method === "GET" && c.path.indexOf("/api/app-order") === 0).map((c) => c.path));
    ok(asked.some((p) => /who=person2/.test(p)), "the switch asks for Person 2's dock (" + asked.join(" ") + ")");
    await pick(page, 0);
    await page.waitForTimeout(900);
    const back = await dock();
    ok(back[0] !== at && back.slice(0, 3).join() === p1.slice(0, 3).join(), "switching back brings Person 1's dock again (" + back.slice(0, 3).join() + ")");
    ok(page.errors.length === 0, "no page errors (4): " + page.errors.join(" | "));
    await page.close();
  }

  // ---- 5: away from the on-TV app the dock is one per TV, as before
  {
    const page = await open("dockclassic=0&quick=look");
    await spy(page);
    for (let k = 0; k < 6 && (await zoneOf(page)) !== "grid"; k++) await press(page, "ArrowDown", 180);
    await page.keyboard.down("Enter"); await page.waitForTimeout(900); await page.keyboard.up("Enter"); await page.waitForTimeout(400);
    const items = await page.evaluate(() => [...document.querySelectorAll(".app-pop.on .grow b")].map((b) => b.textContent));
    const idx = items.indexOf("Remove from dock");
    for (let k = 0; k < idx; k++) await press(page, "ArrowDown", 120);
    await press(page, "Enter", 500);
    const posted = await page.evaluate(() => window.__calls.filter((c) => c.method === "POST" && c.path.indexOf("/api/app-order") === 0).map((c) => c.body));
    ok(idx >= 0 && posted.length && !("who" in posted[posted.length - 1]), "a bridge-served home sends no who (" + JSON.stringify(posted[posted.length - 1] || null) + ")");
    const keys = await page.evaluate(() => Object.keys(localStorage).filter((k) => k.indexOf("mock:tvhome.order.tv") === 0).map((k) => k.slice(5)));
    ok(keys.length === 1 && keys[0] === "tvhome.order.tv", "and keeps the one tvhome.order.tv key (" + keys.join() + ")");
    ok(page.errors.length === 0, "no page errors (5): " + page.errors.join(" | "));
    await page.close();
  }
} finally {
  await browser.close();
  server.close();
}
console.log(fails.length ? "FAILED " + fails.length + ", passed " + n : "profile session and dock: " + n + " checks passed");
process.exit(fails.length ? 1 : 0);
