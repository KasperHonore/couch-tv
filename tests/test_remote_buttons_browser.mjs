// Remote buttons (family fork #9, the on-TV app's RemoteButtons.kt): Home settings, Remote and buttons, Remote
// buttons. Checked in a real browser against mock.js's stand-in (?remotebuttons=...):
//  1. The Chromecast: the remote's drawing, Change a button, the YouTube button arrives, its choices open by
//     themselves, Open the Couch TV home is saved, and the page lists YouTube with what it does now.
//  2. Back to Default takes it out; Set every button back asks first.
//  3. A key that never changes, and no button at all, each say so. The watch off, and the phone version, say what
//     is missing instead of offering learn mode.
//  4. The BenQ: its own drawing, Prime Video by name.
//  5. Every language the family checks has its own words for the page.
// Needs Playwright (Chromium). Without it the test says so and passes:
//   COUCHTV_PLAYWRIGHT=<a folder whose node_modules has playwright> node tests/test_remote_buttons_browser.mjs
import { createRequire } from "node:module";
import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import assert from "node:assert";
import { fileURLToPath } from "node:url";

const ROOT = path.join(path.dirname(fileURLToPath(import.meta.url)), "..");
let chromium;
try { chromium = createRequire(path.join(process.env.COUCHTV_PLAYWRIGHT || process.cwd(), "package.json"))("playwright").chromium; }
catch (e) { console.log("SKIP: Playwright is not installed (set COUCHTV_PLAYWRIGHT to a folder that has it)"); process.exit(0); }
let n = 0;
const ok = (c, m) => { assert.ok(c, m); n++; };

const TYPES = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".json": "application/json", ".jpg": "image/jpeg",
  ".png": "image/png", ".webp": "image/webp", ".svg": "image/svg+xml", ".woff2": "font/woff2", ".ttf": "font/ttf" };
const server = http.createServer((req, res) => {
  const u = new URL(req.url, "http://x");
  const f = path.join(ROOT, decodeURIComponent(u.pathname));
  if (!f.startsWith(ROOT) || !fs.existsSync(f) || fs.statSync(f).isDirectory()) { res.writeHead(404); res.end(); return; }
  res.writeHead(200, { "content-type": TYPES[path.extname(f)] || "application/octet-stream" });
  fs.createReadStream(f).pipe(res);
});
await new Promise((r) => server.listen(0, "127.0.0.1", r));
const HOME = "http://127.0.0.1:" + server.address().port + "/tv-home/web/index.html";
const browser = await chromium.launch();

const rows = (page) => page.evaluate(() => document.getElementById("set-rows").textContent);
const focused = (page) => page.evaluate(() => (document.querySelector(".srow.focus") || {}).textContent || "");
const title = (page) => page.evaluate(() => (document.getElementById("settings").textContent || ""));
async function focusRow(page, re) {
  for (let i = 0; i < 40 && !re.test(await focused(page)); i++) { await page.keyboard.press("ArrowDown"); await page.waitForTimeout(80); }
  ok(re.test(await focused(page)), "the row " + re + " is there");
}

// Home settings, Remote and buttons, then Remote buttons
async function open(kind) {
  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
  page.errors = [];
  page.on("pageerror", (e) => page.errors.push(String(e)));
  await page.goto(HOME + "?mock=1&reset=1");
  await page.evaluate(() => localStorage.clear());
  await page.goto(HOME + "?mock=1&ontv=1&update=latest&remotebuttons=" + kind);
  await page.waitForFunction(() => window.tv && document.getElementById("date") && document.getElementById("date").textContent.length > 0);
  await page.waitForTimeout(800);
  await page.evaluate(() => { const p = document.getElementById("gear-pop"); if (p && p.classList.contains("ask")) window.MOCK_UPDATER.auto(true); });
  await page.keyboard.press("Escape"); await page.waitForTimeout(300);
  await page.evaluate(() => window.tv.settingsKey()); await page.waitForTimeout(300); await page.keyboard.press("Enter"); await page.waitForTimeout(400);
  for (let i = 0; i < 25 && !(await page.evaluate(() => /^Remote and buttons/.test(((document.querySelector(".ssec.focus") || {}).textContent || "").trim()))); i++) {
    await page.keyboard.press("ArrowDown"); await page.waitForTimeout(100);
  }
  await page.keyboard.press("ArrowRight"); await page.waitForTimeout(300);
  await focusRow(page, /^Remote buttons/);
  await page.keyboard.press("Enter"); await page.waitForTimeout(300);
  return page;
}

// ---- 1 and 2: the Chromecast ----
{
  const page = await open("chromecast");
  ok(await page.evaluate(() => { const p = document.getElementById("rb-art"); return !!p && !p.hidden && /Chromecast remote/.test(p.querySelector("img").alt); }),
    "the Chromecast remote's own line art, beside the list");
  ok(await page.evaluate(() => !document.querySelector(".sqr img.sqr-img")), "and no placeholder drawing in the list");
  ok(/No buttons changed yet/.test(await rows(page)), "nothing changed yet");
  await focusRow(page, /^Change a button/);
  await page.keyboard.press("Enter"); await page.waitForTimeout(200);
  ok(/Press the button you want to change/.test(await rows(page)), "learn mode says what to do");
  await page.waitForTimeout(1200);
  ok(/YouTube/.test(await title(page)) && /^Default/.test((await rows(page)).trim()), "the YouTube button arrived: its choices, Default first");
  ok(/Open an app/.test(await rows(page)), "and the TV's apps");
  await focusRow(page, /^Open the Couch TV home/);
  await page.keyboard.press("Enter"); await page.waitForTimeout(300);
  const r = await rows(page);
  ok(/Changed buttons/.test(r) && /YouTube.*Open the Couch TV home/.test(r), "back on the page: YouTube opens the Couch TV home");
  ok(/Saved/.test(await title(page)), "and it says it is saved");
  const cc = await page.evaluate(() => {
    const p = document.getElementById("rb-art"), i = p && p.querySelector("img");
    return { text: p && !p.hidden ? p.textContent : "", svg: i ? decodeURIComponent(i.getAttribute("src").split(",")[1]) : "" };
  });
  ok(/YouTube/.test(cc.text) && /Open the Couch TV home/.test(cc.text) && (cc.svg.match(/#f2c14e"/g) || []).length >= 2,
    "the drawing lights YouTube, labelled with what it does now");
  ok(/viewBox="8 6 64 138"/.test(cc.svg) && /YouTube/.test(cc.svg) && /NETFLIX/.test(cc.svg), "drawn as the Chromecast remote, not the BenQ");
  if (process.env.SHOT_CC) await page.screenshot({ path: process.env.SHOT_CC });
  // back to Default
  await focusRow(page, /^YouTube/);
  await page.keyboard.press("Enter"); await page.waitForTimeout(300);
  ok(/^Default/.test(await focused(page)), "the choices open on Default");
  ok(await page.evaluate(() => /Open the Couch TV home/.test((document.querySelector(".srow.k-choice .smark") || {}).parentElement?.textContent || "")),
    "the choice it has now is ticked");
  await focusRow(page, /^Default/);
  await page.keyboard.press("Enter"); await page.waitForTimeout(300);
  ok(/No buttons changed yet/.test(await rows(page)), "Default takes it out");
  ok(!page.errors.length, "no page errors: " + page.errors.join("; "));
  await page.close();
}
{
  const page = await open("set");
  ok(/YouTube/.test(await rows(page)) && /Set every button back/.test(await rows(page)), "a button already set, and the reset");
  await focusRow(page, /^Set every button back/);
  await page.keyboard.press("Enter"); await page.waitForTimeout(200);
  ok(/Press OK again/.test(await focused(page)), "the reset asks first");
  await page.keyboard.press("Enter"); await page.waitForTimeout(300);
  ok(/No buttons changed yet/.test(await rows(page)), "then every button is back");
  ok(!page.errors.length, "no page errors: " + page.errors.join("; "));
  await page.close();
}

// ---- 3: what cannot be learned, and what is missing ----
for (const [kind, re] of [["refused", /always stays as it is/], ["timeout", /No button arrived/]]) {
  const page = await open(kind);
  await focusRow(page, /^Change a button/);
  await page.keyboard.press("Enter"); await page.waitForTimeout(1400);
  ok(re.test(await rows(page)), kind + ": says so");
  await page.close();
}
for (const [kind, re] of [["nowatch", /Switch on Couch TV home watch first/], ["phone", /needs the Home button version/]]) {
  const page = await open(kind);
  const r = await rows(page);
  ok(re.test(r) && !/Change a button/.test(r), kind + ": says what is missing, no learn mode");
  await page.close();
}

// ---- 4: the BenQ ----
{
  const page = await open("benq");
  ok(await page.evaluate(() => { const p = document.getElementById("rb-art"); return !!p && !p.hidden && /BenQ GP520 remote/.test(p.querySelector("img").alt); }), "the BenQ's own line art");
  await focusRow(page, /^Change a button/);
  await page.keyboard.press("Enter"); await page.waitForTimeout(1300);
  ok(/Prime Video/.test(await title(page)), "Prime Video by name");
  await focusRow(page, /^Open the Couch TV home/);
  await page.keyboard.press("Enter"); await page.waitForTimeout(300);
  const art = await page.evaluate(() => {
    const p = document.getElementById("rb-art"), i = p && p.querySelector("img");
    return { text: p && !p.hidden ? p.textContent : "", svg: i ? decodeURIComponent(i.getAttribute("src").split(",")[1]) : "" };
  });
  ok(/Prime Video/.test(art.text) && /Open the Couch TV home/.test(art.text), "beside the remote: Prime Video, with what it does now");
  ok((art.svg.match(/#f2c14e"/g) || []).length >= 2, "and the drawing lights it, with a line to the label");
  ok(await page.evaluate(() => { const p = document.getElementById("rb-art").getBoundingClientRect(), r = document.getElementById("set-rows").getBoundingClientRect(); return p.left >= r.right - 1; }),
    "the drawing sits beside the list, not over it");
  if (process.env.SHOT) await page.screenshot({ path: process.env.SHOT });
  await page.close();
}

// ---- 5: the words ----
{
  const page = await browser.newPage();
  await page.goto(HOME + "?mock=1");
  await page.waitForFunction(() => window.I18N && window.I18N.strings);
  const missing = await page.evaluate(() => {
    const S = window.I18N.strings, out = [];
    Object.keys(S.en).filter((k) => k.indexOf("rb_") === 0).forEach((k) => {
      ["da", "ko", "pl", "zh-CN", "ar", "ro"].forEach((l) => { if (!S[l] || !S[l][k] || S[l][k] === S.en[k]) out.push(l + ":" + k); });
    });
    return out;
  });
  ok(missing.length === 0 || missing.every((m) => /rb_remote_|rb_app$/.test(m)), "every family language has the page's words: " + missing.join(", "));
  await page.close();
}

await browser.close();
server.close();
console.log("remote buttons browser tests passed (" + n + " checks)");
