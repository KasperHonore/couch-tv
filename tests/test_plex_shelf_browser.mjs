// Plex on the on-TV app's home (docs/SPEC-GAP-ANALYSIS.md 1.4 and 1.6, contracts C2 and C3), in a real browser
// at 1920x1080 (the TV home's ?mock preview served as the on-TV app, ?ontv=1&plex=..., mock.js's pretend Plex):
//  1. Keep watching: the Plex cards first, a next episode says Next episode with no bar, a film says Film with
//     the time left from remaining_ms and a bar, then the person's other apps;
//  2. OK on a Plex card opens the sheet first ("Plex plays as whoever is signed in to the Plex app. Choose Sam
//     in Plex."), never the word verified; Cancel and Back open nothing; Open Plex opens the Plex app the way
//     its tile does (/api/launch); "Don't ask again" is a tick that is kept on this TV only once Open Plex is
//     pressed, and from then on OK opens Plex straight away;
//  3. plex=relink: one "Plex sign-in ended" line in place of the cards; plex=offline: the cards stay, marked;
//  4. Home settings, More, Plex: each person's state; Link shows the code, plex.tv/link and the app's QR,
//     asks GET /api/plex/link?who= until linked (back to the person, linked) or expired (a new code); Unlink;
//  5. away from the on-TV app there is no Plex section; in Danish the words are Danish.
// Needs Playwright (Chromium). Without it the test says so and passes:
//   COUCHTV_PLAYWRIGHT=<a folder whose node_modules has playwright> node tests/test_plex_shelf_browser.mjs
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
  // the pretend Plex pictures (http://tvos.invalid/plex/<id>) are the app's to serve: none here
  await page.route("http://tvos.invalid/**", (r) => r.fulfill({ status: 404, body: "" }));
  await page.goto(BASE + "?mock=1&reset=1");
  await page.evaluate(() => localStorage.clear());
  await page.goto(BASE + "?mock=1&" + query);
  await page.waitForFunction(() => window.tv && document.querySelectorAll("#grid .app").length > 3);
  await page.evaluate(() => {
    const real = window.MOCK_API;
    window.__calls = [];
    window.MOCK_API = function (method, p, body) {
      window.__calls.push({ method, path: p, body: body ? JSON.parse(JSON.stringify(body)) : null });
      return real(method, p, body);
    };
  });
  await page.waitForTimeout(1200);
  return page;
}
const press = async (page, k, wait) => { await page.keyboard.press(k); await page.waitForTimeout(wait || 220); };
const calls = (page, p, method) => page.evaluate(([p, m]) => window.__calls.filter((c) => c.path.indexOf(p) === 0 && (!m || c.method === m)), [p, method]);
const cards = (page) => page.evaluate(() => [...document.querySelectorAll("#shelf > .tile")].map((e) => ({
  cls: e.className, text: e.textContent.replace(/\s+/g, " ").trim(), bar: !!e.querySelector(".bar, .nbar, .lbar"),
  title: (e.querySelector("b") || {}).textContent || "" })));
const focus = (page) => page.evaluate(() => {
  const q = document.querySelector("#qbtns .qbtn.focus");
  if (q) return ["quick", q.id];
  const cs = [...document.querySelectorAll("#shelf > *")], c = cs.findIndex((e) => e.classList.contains("focus"));
  if (c >= 0) return ["shelf", c];
  const tiles = [...document.querySelectorAll("#grid .app")], t = tiles.findIndex((e) => e.classList.contains("focus"));
  if (t >= 0) return ["grid", t];
  if (document.querySelector("#people.focus, #people > .focus")) return ["people"];
  return [null];
});
async function toFirstCard(page) {
  for (let k = 0; k < 6 && (await focus(page))[0] !== "shelf"; k++) await press(page, (await focus(page))[0] === "grid" ? "ArrowUp" : "ArrowDown", 250);
  for (let k = 0; k < 8 && (await focus(page))[1] !== 0; k++) await press(page, "ArrowLeft", 120);
  return focus(page);
}
const sheet = (page) => page.evaluate(() => {
  const p = document.getElementById("gear-pop");
  return { on: p.classList.contains("on") && p.classList.contains("plex-ask"), text: p.textContent.replace(/\s+/g, " ").trim(),
    rows: [...p.querySelectorAll(".grow")].map((r) => r.getAttribute("data-act")), focus: [...p.querySelectorAll(".grow")].findIndex((r) => r.classList.contains("focus")) };
});
const launches = async (page) => (await calls(page, "/api/launch", "POST")).length;
const noask = (page) => page.evaluate(() => { try { return localStorage.getItem("mock:tvhome.plex.noask"); } catch (e) { return null; } });

// Home settings, More, Plex (section list, then into its rows)
const setText = (page) => page.evaluate(() => document.getElementById("set-rows").textContent.replace(/\s+/g, " ").trim());
const setFocus = (page) => page.evaluate(() => { const f = document.querySelector("#set-rows .srow.focus"); return f ? f.textContent.replace(/\s+/g, " ").trim() : ""; });
const secs = (page) => page.evaluate(() => [...document.querySelectorAll("#set-secs .ssec")].map((e) => e.textContent.replace(/\s+/g, " ").trim()));
async function openSettings(page) {
  await page.evaluate(() => window.tv.settingsKey());
  await page.waitForTimeout(300);
  if (!(await page.evaluate(() => document.getElementById("settings").classList.contains("on")))) {
    // the gear menu: Home settings is its first row
    await press(page, "Enter", 400);
  }
  await page.evaluate(() => window.tv.settingsMore());
  await page.waitForTimeout(200);
  return page.evaluate(() => document.getElementById("settings").classList.contains("on"));
}
async function toSection(page, name) {
  for (let k = 0; k < 20; k++) {
    const f = await page.evaluate(() => { const e = document.querySelector("#set-secs .ssec.focus"); return e ? e.textContent.replace(/\s+/g, " ").trim() : ""; });
    if (f === name) return true;
    await press(page, "ArrowDown", 120);
  }
  return false;
}
async function toRow(page, start) {
  for (let k = 0; k < 12; k++) {
    if ((await setFocus(page)).indexOf(start) >= 0) return true;
    await press(page, "ArrowDown", 150);
  }
  return false;
}

try {
  // ---- 1 and 2: the cards and the sheet
  {
    const page = await open("ontv=1&plex=1");
    let c = await cards(page);
    ok(c.length >= 3, "plex=1: Plex cards and the other apps' cards (" + c.length + ")");
    ok(/\bplex\b/.test(c[0].cls) && /\bplex\b/.test(c[1].cls), "the two Plex cards come first (" + c.map((x) => x.title).join() + ")");
    ok(c.slice(2).every((x) => !/\bplex\b/.test(x.cls)), "then the person's other apps, not marked Plex");
    const film = c[0], next = c[1];
    ok(/Paddington 2/.test(film.text) && /Film/.test(film.text), "a film says Film (" + film.text + ")");
    ok(/1 h 2 min left/.test(film.text), "a film half watched: the time left from remaining_ms (" + film.text + ")");
    ok(film.bar, "a film half watched has its bar");
    ok(/\bnext\b/.test(next.cls) && /Next episode/.test(next.text), "the next episode says Next episode (" + next.text + ")");
    ok(!next.bar, "a next episode has no bar (nothing of it watched)");
    ok(!/left/.test(next.text), "a next episode has no time left");
    ok(c.every((x) => !/\bstale\b/.test(x.cls)), "plex=1: nothing marked stale");

    const f = await toFirstCard(page);
    ok(f[0] === "shelf" && f[1] === 0, "on the first card (" + f.join() + ")");
    const before = await launches(page);
    await press(page, "Enter", 350);
    let sh = await sheet(page);
    ok(sh.on, "OK on a Plex card opens the sheet first");
    ok(/Plex plays as whoever is signed in to the Plex app\./.test(sh.text) && /Choose Sam in Plex\./.test(sh.text), "the sheet says who Plex plays as (" + sh.text + ")");
    ok(!/verif/i.test(sh.text), "the sheet never says verified");
    ok(sh.rows.join() === "open,noask,cancel", "Open Plex, Don't ask again, Cancel (" + sh.rows.join() + ")");
    ok(sh.focus === 0, "the focus starts on Open Plex");
    ok((await launches(page)) === before, "nothing opened before an answer");
    // Cancel
    await press(page, "ArrowDown"); await press(page, "ArrowDown");
    await press(page, "Enter", 350);
    ok(!(await sheet(page)).on, "Cancel closes the sheet");
    ok((await launches(page)) === before, "Cancel opens nothing");
    ok((await focus(page))[0] === "shelf", "Cancel: back on the card");
    // Back
    await press(page, "Enter", 350);
    ok((await sheet(page)).on, "the sheet again on OK");
    await press(page, "Escape", 350);
    ok(!(await sheet(page)).on, "Back closes the sheet");
    ok((await launches(page)) === before, "Back opens nothing");
    // Open Plex
    await press(page, "Enter", 350);
    await press(page, "Enter", 400);
    ok(!(await sheet(page)).on, "Open Plex closes the sheet");
    let l = await calls(page, "/api/launch", "POST");
    ok(l.length === before + 1 && l[l.length - 1].body.app === "plex", "Open Plex opens the Plex app like its tile (" + JSON.stringify(l[l.length - 1] && l[l.length - 1].body) + ")");
    ok((await calls(page, "/api/continue/open")).length === 0, "a Plex card never goes through /api/continue/open");
    ok((await noask(page)) === null, "Open Plex alone keeps asking");
    // Don't ask again: a tick that waits for Open Plex
    await press(page, "Enter", 350);
    ok((await sheet(page)).on, "still asked the next time");
    await press(page, "ArrowDown");
    await press(page, "Enter", 300);
    sh = await sheet(page);
    ok(sh.on && /Ticked/.test(sh.text), "Don't ask again ticks, the sheet stays (" + sh.text + ")");
    ok((await noask(page)) === null, "the tick alone saves nothing");
    await press(page, "Escape", 300);
    ok((await noask(page)) === null, "Back after the tick saves nothing");
    await press(page, "Enter", 350);
    sh = await sheet(page);
    ok(sh.on && !/Ticked/.test(sh.text), "the tick starts off again");
    await press(page, "ArrowDown"); await press(page, "Enter", 300);
    await press(page, "ArrowUp"); await press(page, "Enter", 400);
    ok((await noask(page)) === "1", "the tick, then Open Plex: kept on this TV");
    const now = await launches(page);
    ok(now === before + 2, "and Plex opened (" + now + ")");
    await press(page, "Enter", 400);
    ok(!(await sheet(page)).on, "after Don't ask again: no sheet");
    ok((await launches(page)) === now + 1, "after Don't ask again: OK opens Plex straight away");
    // a card from another app still opens the old way
    await press(page, "ArrowRight", 200); await press(page, "ArrowRight", 200);
    await press(page, "Enter", 400);
    ok(!(await sheet(page)).on && (await calls(page, "/api/continue/open")).length === 1, "another app's card opens as before, no sheet");
    ok(page.errors.length === 0, "no page errors (" + page.errors.join(" | ") + ")");
    await page.close();
  }

  // ---- 3: sign-in ended, and the server not answering
  {
    const page = await open("ontv=1&plex=relink");
    const line = await page.evaluate(() => { const e = document.querySelector("#shelf .plex-relink"); return e ? e.textContent : ""; });
    ok(line === "Plex sign-in ended. Link again in Settings.", "plex=relink: the line in place of the cards (" + line + ")");
    ok((await cards(page)).length === 0, "plex=relink: no cards at all");
    ok(await page.evaluate(() => !document.getElementById("shelf-section").classList.contains("empty")), "plex=relink: the row shows, with its line");
    await page.close();
  }
  {
    const page = await open("ontv=1&plex=offline");
    const c = await cards(page);
    ok(c.filter((x) => /\bplex\b/.test(x.cls)).every((x) => /\bstale\b/.test(x.cls)) && c.some((x) => /\bstale\b/.test(x.cls)), "plex=offline: the Plex cards are marked stale");
    ok(c.filter((x) => !/\bplex\b/.test(x.cls)).every((x) => !/\bstale\b/.test(x.cls)), "plex=offline: the other cards are not");
    const head = await page.evaluate(() => document.getElementById("shelf-title").textContent);
    ok(/Plex is offline, last list/.test(head), "plex=offline: the heading says so, quietly (" + head + ")");
    await page.close();
  }

  // ---- 4: Home settings, Plex
  {
    const page = await open("ontv=1&plex=1");
    ok(await openSettings(page), "Home settings open");
    ok((await secs(page)).indexOf("Plex") >= 0, "on the on-TV app: a Plex section under More (" + (await secs(page)).join() + ")");
    ok(await toSection(page, "Plex"), "on the Plex section");
    await press(page, "ArrowRight", 600);
    let tx = await setText(page);
    ok(/Person 1/.test(tx) && /Linked to Sam/.test(tx) && /Person 2/.test(tx) && /Not linked/.test(tx), "each person with their state (" + tx + ")");
    // the states are asked for again on the section once they are a few seconds old
    await page.waitForTimeout(5200);
    await press(page, "ArrowDown", 150); await press(page, "ArrowUp", 400);
    ok((await calls(page, "/api/plex", "GET")).filter((c) => c.path === "/api/plex").length >= 1, "the states come from GET /api/plex, asked again on the section");
    // Person 2: Link
    ok(await toRow(page, "Person 2"), "on Person 2");
    await press(page, "Enter", 400);
    ok(/Link Plex/.test(await setText(page)), "Person 2's page offers Link Plex (" + (await setText(page)) + ")");
    ok(await toRow(page, "Link Plex"), "on Link Plex");
    await press(page, "Enter", 700);
    const link = await calls(page, "/api/plex/link", "POST");
    ok(link.length === 1 && link[0].body.who === "person2", "Link asks the app for a code for that person (" + JSON.stringify(link[0] && link[0].body) + ")");
    tx = await setText(page);
    ok(/K7QX/.test(await page.evaluate(() => (document.querySelector("#set-rows .sqr .sqr-big") || document.querySelector("#set-rows .scode") || {}).textContent || "")), "the code, big, beside the QR (" + tx + ")");
    ok(/plex\.tv\/link/.test(tx), "where to type it: plex.tv/link");
    const qr = await page.evaluate(() => { const i = document.querySelector("#set-rows img.sqr-img"); return i ? i.getAttribute("src") : ""; });
    ok(/^data:image\/svg\+xml/.test(qr), "the app's QR, shown as a picture (" + qr.slice(0, 40) + ")");
    await page.waitForTimeout(2600);
    const polls = await calls(page, "/api/plex/link?who=person2", "GET");
    ok(polls.length >= 1, "it asks GET /api/plex/link?who=person2 while the code is up (" + polls.length + ")");
    ok(/K7QX/.test(await setText(page)), "still waiting: the code stays");
    await page.evaluate(() => { window.__plexLink = "linked"; });
    await page.waitForTimeout(2800);
    tx = await setText(page);
    ok(/Linked to Alex/.test(tx) && /Unlink Plex/.test(tx), "linked: back on Person 2's page, linked (" + tx + ")");
    ok(!/K7QX/.test(tx), "linked: the code is gone");
    // Unlink: OK twice (a question first)
    ok(await toRow(page, "Unlink Plex"), "on Unlink Plex");
    await press(page, "Enter", 300);
    ok(/Press OK again to unlink/.test(await setFocus(page)), "Unlink asks first");
    await press(page, "Enter", 600);
    const un = await calls(page, "/api/plex/unlink", "POST");
    ok(un.length === 1 && un[0].body.who === "person2", "Unlink tells the app, for that person");
    ok(/Not linked/.test(await setText(page)), "unlinked: Not linked (" + (await setText(page)) + ")");
    // Person 1: Link again, and the code runs out
    await press(page, "Escape", 400);
    ok(await toRow(page, "Person 1"), "back on the list, on Person 1");
    await press(page, "Enter", 400);
    ok(await toRow(page, "Link again"), "Person 1 (linked) has Link again");
    await press(page, "Enter", 700);
    await page.evaluate(() => { window.__plexLink = "expired"; });
    await page.waitForTimeout(2800);
    tx = await setText(page);
    ok(/That code ran out\./.test(tx) && /Get a new code/.test(tx), "expired: says so, with Get a new code (" + tx + ")");
    const asked = (await calls(page, "/api/plex/link", "POST")).length;
    ok(await toRow(page, "Get a new code"), "on Get a new code");
    await press(page, "Enter", 700);
    ok((await calls(page, "/api/plex/link", "POST")).length === asked + 1 && /K7QX/.test(await setText(page)), "Get a new code asks again");
    // Cancel leaves the code
    ok(await toRow(page, "Cancel"), "on Cancel");
    await press(page, "Enter", 400);
    tx = await setText(page);
    ok(/Link again/.test(tx) && !/K7QX/.test(tx), "Cancel: back on the person (" + tx + ")");
    const polled = (await calls(page, "/api/plex/link?who=", "GET")).length;
    await page.waitForTimeout(2600);
    ok((await calls(page, "/api/plex/link?who=", "GET")).length === polled, "Cancel: no more asking");
    ok(page.errors.length === 0, "no page errors (" + page.errors.join(" | ") + ")");
    await page.close();
  }

  // ---- 5: away from the on-TV app, and in Danish
  {
    const page = await open("plex=1");
    await openSettings(page);
    ok((await secs(page)).indexOf("Plex") < 0, "a computer at home: no Plex section (" + (await secs(page)).join() + ")");
    ok((await calls(page, "/api/plex")).length === 0, "a computer at home: /api/plex is never asked");
    await page.close();
  }
  {
    const page = await open("ontv=1&plex=1&lang=da");
    const c = await cards(page);
    ok(c.length > 1 && /Næste afsnit/.test(c[1].text), "Danish: Næste afsnit (" + (c[1] && c[1].text) + ")");
    ok(/1 t 2 min tilbage/.test(c[0].text), "Danish: the time left (" + c[0].text + ")");
    await toFirstCard(page);
    await press(page, "Enter", 350);
    const sh = await sheet(page);
    ok(sh.on && /Plex afspiller som den, der er logget ind i Plex-appen\./.test(sh.text) && /Vælg Sam i Plex\./.test(sh.text), "Danish: the sheet (" + sh.text + ")");
    await page.close();
  }
} catch (e) {
  fails.push(String(e && e.stack || e));
  console.log("FAIL " + (e && e.stack || e));
}
await browser.close();
server.close();
if (fails.length) { console.log(fails.length + " failed, " + n + " passed"); process.exit(1); }
console.log("Plex on Keep watching and in Home settings: " + n + " checks passed");
