// Plex Home users in Home settings, More, Plex, on the on-TV app (on-tv/README.md, Plex), in a real browser at
// 1920x1080 (the TV home's ?mock preview served as the on-TV app, ?ontv=1&plex=1, mock.js's pretend Plex Home:
// Sam the admin is Person 1, Teen has no PIN, Kid has the PIN 4071):
//  1. a person not linked, with someone else linked: "Use a Plex Home user" beside Link Plex;
//  2. it lists that Plex Home from GET /api/plex/home?from=person1, without the admin, a PIN user marked;
//  3. a user with a PIN: kids.js's number pad over Home settings, digits only as dots; a wrong PIN says
//     "Wrong PIN, try again" and empties the dots; Back closes the pad and stays on the list; the right PIN
//     links them (POST /api/plex/home/use with the PIN in that one call), shown as "Kid (Plex Home)";
//  4. a user with no PIN links straight away, no PIN sent; the PIN is kept nowhere on the page;
//  5. in Danish the words are Danish.
// Needs Playwright (Chromium). Without it the test says so and passes:
//   COUCHTV_PLAYWRIGHT=<a folder whose node_modules has playwright> node tests/test_plex_home_browser.mjs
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
  await page.waitForTimeout(1000);
  return page;
}
const press = async (page, k, wait) => { await page.keyboard.press(k); await page.waitForTimeout(wait || 220); };
const calls = (page, p, method) => page.evaluate(([p, m]) => window.__calls.filter((c) => c.path.indexOf(p) === 0 && (!m || c.method === m)), [p, method]);
const setText = (page) => page.evaluate(() => document.getElementById("set-rows").textContent.replace(/\s+/g, " ").trim());
const setFocus = (page) => page.evaluate(() => { const f = document.querySelector("#set-rows .srow.focus"); return f ? f.textContent.replace(/\s+/g, " ").trim() : ""; });
const settingsOn = (page) => page.evaluate(() => document.getElementById("settings").classList.contains("on"));
const pad = (page) => page.evaluate(() => {
  const p = document.querySelector(".numpad .kpin");
  if (!p) return null;
  return { text: p.textContent.replace(/\s+/g, " ").trim(), dots: p.querySelectorAll(".kdots i").length, on: p.querySelectorAll(".kdots i.on").length,
    msg: (p.querySelector(".kpin-msg") || {}).textContent || "", shake: p.classList.contains("shake"), focus: p.querySelectorAll(".kkey.focus").length };
});
async function openSettings(page) {
  await page.evaluate(() => window.tv.settingsKey());
  await page.waitForTimeout(300);
  if (!(await settingsOn(page))) await press(page, "Enter", 400);
  await page.evaluate(() => window.tv.settingsMore());
  await page.waitForTimeout(200);
  return settingsOn(page);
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
  for (let k = 0; k < 14; k++) {
    if ((await setFocus(page)).indexOf(start) >= 0) return true;
    await press(page, "ArrowDown", 150);
  }
  return false;
}
async function toPersonTwo(page, section) {
  ok(await openSettings(page), "Home settings open");
  ok(await toSection(page, section || "Plex"), "on the Plex section");
  await press(page, "ArrowRight", 600);
  ok(await toRow(page, "Person 2"), "on Person 2");
  await press(page, "Enter", 400);
}

try {
  // ---- 1 to 3: a Plex Home user with a PIN
  {
    const page = await open("ontv=1&plex=1");
    await toPersonTwo(page);
    let tx = await setText(page);
    ok(/Link Plex/.test(tx) && /Use a Plex Home user/.test(tx), "a person not linked: Link Plex and Use a Plex Home user (" + tx + ")");
    ok(/from Person 1's Plex Home/.test(tx), "it says whose Plex Home (" + tx + ")");
    ok(await toRow(page, "Use a Plex Home user"), "on Use a Plex Home user");
    await press(page, "Enter", 600);
    const list = await calls(page, "/api/plex/home?from=", "GET");
    ok(list.length === 1 && list[0].path === "/api/plex/home?from=person1", "the list comes from GET /api/plex/home?from=person1 (" + JSON.stringify(list) + ")");
    tx = await setText(page);
    ok(/Teen/.test(tx) && /Kid/.test(tx), "the Home users (" + tx + ")");
    ok(!/\bSam\b/.test(tx), "the admin is left out (" + tx + ")");
    ok(/Has a Plex Home PIN/.test(tx) && /No PIN/.test(tx), "a PIN user is marked (" + tx + ")");
    ok(/^Teen/.test(await setFocus(page)), "the focus on the first Home user (" + (await setFocus(page)) + ")");
    ok(await toRow(page, "Kid"), "on Kid");
    await press(page, "Enter", 400);
    let p = await pad(page);
    ok(!!p, "a PIN user: the number pad opens");
    ok(p && /PIN for Kid/.test(p.text), "the pad says whose PIN (" + (p && p.text) + ")");
    ok(p && p.dots === 4 && p.on === 0, "four empty dots");
    ok(await settingsOn(page), "Home settings stays behind the pad");
    ok((await calls(page, "/api/plex/home/use")).length === 0, "nothing sent before a PIN");
    // two digits: dots, never the digits
    await press(page, "5", 150); await press(page, "9", 200);
    p = await pad(page);
    ok(p && p.on === 2, "two digits typed: two dots (" + (p && p.on) + ")");
    ok(p && !/59/.test(p.text), "the digits never show");
    // a wrong PIN, sent once the fourth digit is in
    await press(page, "3", 150); await press(page, "0", 600);
    let use = await calls(page, "/api/plex/home/use", "POST");
    ok(use.length === 1 && use[0].body.pin === "5930" && use[0].body.who === "person2" && use[0].body.from === "person1" && use[0].body.user_id === 33,
      "the fourth digit sends it: POST /api/plex/home/use (" + JSON.stringify(use[0] && use[0].body) + ")");
    p = await pad(page);
    ok(p && p.msg === "Wrong PIN, try again" && p.on === 0, "wrong PIN: says so, the dots empty (" + JSON.stringify(p) + ")");
    // Back closes the pad, the list stays
    await press(page, "Escape", 400);
    ok(!(await pad(page)), "Back closes the pad");
    ok(await settingsOn(page) && /Teen/.test(await setText(page)), "and the Home users are still there");
    // again, with the arrows and OK too: 4 0 7 1
    ok(await toRow(page, "Kid"), "on Kid again");
    await press(page, "Enter", 400);
    ok(!!(await pad(page)), "the pad again");
    // the pad's focus starts on 1: down three times is the delete key, right of it is 0
    await press(page, "4", 150);
    await press(page, "ArrowDown", 120); await press(page, "ArrowDown", 120); await press(page, "ArrowDown", 120); await press(page, "ArrowRight", 120);
    await press(page, "Enter", 200);   // 0
    p = await pad(page);
    ok(p && p.on === 2, "a digit with the arrows and OK: a dot (" + (p && p.on) + ")");
    await press(page, "7", 150);
    await press(page, "1", 800);
    use = await calls(page, "/api/plex/home/use", "POST");
    ok(use.length === 2 && use[1].body.pin === "4071", "the right PIN sent (" + (use[1] && use[1].body.pin) + ")");
    ok(!(await pad(page)), "linked: the pad is gone");
    tx = await setText(page);
    ok(/Linked to Kid \(Plex Home\)/.test(tx) && !/Person 1/.test(tx), "linked: Kid (Plex Home) on Person 2's page (" + tx + ")");
    ok(/Unlink Plex/.test(tx), "and Unlink Plex (" + tx + ")");
    const msg = await page.evaluate(() => document.getElementById("settings").textContent);
    ok(/Plex is linked for Person 2, as Kid\./.test(msg), "the message says so");
    const kept = await page.evaluate(() => { let all = ""; for (let i = 0; i < localStorage.length; i++) { const k = localStorage.key(i); all += k + "=" + localStorage.getItem(k) + ";"; } return all; });
    ok(!/4071|5930/.test(kept), "no PIN in the page's storage");
    ok(!/4071|5930/.test(await page.evaluate(() => document.body.innerHTML)), "no PIN anywhere on the page");
    // back on the list: Person 2 linked as Kid (Plex Home)
    await press(page, "Escape", 400);
    ok(/Linked to Kid \(Plex Home\)/.test(await setText(page)), "the list says it too (" + (await setText(page)) + ")");
    ok(page.errors.length === 0, "no page errors (" + page.errors.join(" | ") + ")");
    await page.close();
  }

  // ---- 4: a Home user with no PIN
  {
    const page = await open("ontv=1&plex=1");
    await toPersonTwo(page);
    ok(await toRow(page, "Use a Plex Home user"), "on Use a Plex Home user");
    await press(page, "Enter", 600);
    ok(await toRow(page, "Teen"), "on Teen");
    await press(page, "Enter", 800);
    ok(!(await pad(page)), "no PIN: no pad");
    const use = await calls(page, "/api/plex/home/use", "POST");
    ok(use.length === 1 && use[0].body.user_id === 22 && !("pin" in use[0].body), "sent without a PIN (" + JSON.stringify(use[0] && use[0].body) + ")");
    ok(/Linked to Teen \(Plex Home\)/.test(await setText(page)), "linked as Teen (Plex Home) (" + (await setText(page)) + ")");
    ok(page.errors.length === 0, "no page errors (" + page.errors.join(" | ") + ")");
    await page.close();
  }
  {
    // nobody else linked: no Plex Home row
    const page = await open("ontv=1&plex=1");
    ok(await openSettings(page), "Home settings open");
    ok(await toSection(page, "Plex"), "on the Plex section");
    await press(page, "ArrowRight", 600);
    ok(await toRow(page, "Person 1"), "on Person 1");
    await press(page, "Enter", 400);
    ok(!/Use a Plex Home user/.test(await setText(page)), "a linked person has no Use a Plex Home user (" + (await setText(page)) + ")");
    await page.close();
  }

  // ---- 5: Danish
  {
    const page = await open("ontv=1&plex=1&lang=da");
    await toPersonTwo(page, "Plex");
    const tx = await setText(page);
    ok(/Brug en Plex Home-bruger/.test(tx), "Danish: Brug en Plex Home-bruger (" + tx + ")");
    ok(await toRow(page, "Brug en Plex Home-bruger"), "on it");
    await press(page, "Enter", 600);
    ok(await toRow(page, "Kid"), "on Kid");
    await press(page, "Enter", 400);
    const p = await pad(page);
    ok(p && /PIN til Kid/.test(p.text), "Danish: the pad (" + (p && p.text) + ")");
    await press(page, "1", 100); await press(page, "1", 100); await press(page, "1", 100); await press(page, "1", 600);
    ok(((await pad(page)) || {}).msg === "Forkert PIN, prøv igen", "Danish: wrong PIN");
    await page.close();
  }
} catch (e) {
  fails.push(String(e && e.stack || e));
  console.log("FAIL " + (e && e.stack || e));
}
await browser.close();
server.close();
if (fails.length) { console.log(fails.length + " failed, " + n + " passed"); process.exit(1); }
console.log("Plex Home users in Home settings: " + n + " checks passed");
