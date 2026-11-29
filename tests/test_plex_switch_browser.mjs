// tests/test_plex_switch_browser.mjs (the on-TV app's preview, ?mock=1&ontv=1):
// Person 2 through Person 1's Plex Home gets Switch Plex user; Person 1's own (admin) user needs its PIN and is
// never offered to Person 2; no Back to row; an empty Continue watching goes whole in the new layout.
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
let fails = 0; const ok = (c, m) => { console.log((c ? "ok   " : "FAIL ") + m); if (!c) fails++; };
async function open(q) {
  const page = await b.newPage({ viewport: { width: 1920, height: 1080 } });
  page.errs = []; page.on("pageerror", (e) => page.errs.push(String(e)));
  await page.route("http://tvos.invalid/**", (r) => r.fulfill({ status: 404, body: "" }));
  await page.goto(BASE + "?mock=1&reset=1"); await page.evaluate(() => localStorage.clear());
  await page.goto(BASE + "?mock=1&ontv=1&" + q);
  await page.waitForFunction(() => window.tv && document.querySelectorAll("#grid .app").length > 3);
  await page.waitForTimeout(1200);
  return page;
}
const H = (page) => ({
  press: async (k, w) => { await page.keyboard.press(k); await page.waitForTimeout(w || 200); },
  txt: () => page.evaluate(() => document.getElementById("set-rows").textContent.replace(/\s+/g, " ").trim()),
  foc: () => page.evaluate(() => { const f = document.querySelector("#set-rows .srow.focus"); return f ? f.textContent.replace(/\s+/g, " ").trim() : ""; }),
});
async function toPlex(page) {
  const h = H(page);
  await page.evaluate(() => window.tv.settingsKey()); await page.waitForTimeout(300);
  if (!(await page.evaluate(() => document.getElementById("settings").classList.contains("on")))) await h.press("Enter", 400);
  await page.evaluate(() => window.tv.settingsMore()); await page.waitForTimeout(200);
  for (let k = 0; k < 20; k++) { const f = await page.evaluate(() => ((document.querySelector("#set-secs .ssec.focus") || {}).textContent || "").trim()); if (f === "Plex") break; await h.press("ArrowDown", 120); }
  await h.press("ArrowRight", 600);
}
async function toRow(page, n) { const h = H(page); for (let k = 0; k < 14; k++) { if ((await h.foc()).indexOf(n) >= 0) return true; await h.press("ArrowDown", 150); } return false; }
async function toRowUp(page, n) { const h = H(page); for (let k = 0; k < 14; k++) { if ((await h.foc()).indexOf(n) >= 0) return true; await h.press("ArrowUp", 150); } return false; }
async function pin(page, d) { for (const c of d) await H(page).press(c, 150); await page.waitForTimeout(1200); }

{
  const page = await open("plex=1"), h = H(page);
  await toPlex(page);
  // Person 2 through Person 1's Plex Home: Teen
  ok(await toRow(page, "Person 2"), "on Person 2"); await h.press("Enter", 400);
  ok(await toRow(page, "Use a Plex Home user"), "Person 2 not linked: Use a Plex Home user"); await h.press("Enter", 900);
  let t = await h.txt();
  ok(/Sam/.test(t) && /Already linked for Person 1/.test(t), "Person 1's own user shows as taken for Person 2 (" + t + ")");
  ok(await toRow(page, "Teen"), "on Teen"); await h.press("Enter", 1000);
  t = await h.txt();
  ok(/Teen/.test(t) && /Switch Plex user/.test(t), "Person 2, linked through Person 1, has Switch Plex user (" + t + ")");
  ok(!/Back to/.test(t), "no Back to row");
  ok(await toRowUp(page, "Switch Plex user"), "on Switch Plex user"); await h.press("Enter", 900);
  t = await h.txt();
  ok(/Already linked for Person 1/.test(t) && /Kid/.test(t), "Person 2's list: Sam taken, Kid offered (" + t + ")");
  await toRow(page, "Kid"); await h.press("Enter", 500); await pin(page, "4071");
  t = await h.txt(); ok(/Linked to Kid/.test(t), "Person 2 switched to Kid with its PIN (" + t + ")");
  // Person 1: Teen is free again now; then back to Sam, through Sam's PIN
  await h.press("Escape", 400);
  ok(await toRowUp(page, "Person 1"), "back on the list, Person 1"); await h.press("Enter", 400);
  ok(await toRow(page, "Switch Plex user"), "Person 1 has Switch Plex user"); await h.press("Enter", 900);
  t = await h.txt(); ok(/Sam/.test(t) && !/Already linked for Person 1/.test(t) && /Already linked for Person 2/.test(t), "Person 1's list: Sam offered, Kid taken by Person 2 (" + t + ")");
  await toRow(page, "Teen"); await h.press("Enter", 1000);
  t = await h.txt(); ok(/Linked to Teen/.test(t) && !/Back to/.test(t), "Person 1 shows Teen, no Back to (" + t + ")");
  await toRowUp(page, "Switch Plex user"); await h.press("Enter", 900);
  await toRowUp(page, "Sam"); await h.press("Enter", 500);
  const pad = await page.evaluate(() => document.body.textContent.indexOf("PIN for Sam") >= 0);
  ok(pad, "Sam (the account's own user) asks for its PIN");
  await pin(page, "4071");
  t = await h.txt(); ok(/Linked to Sam/.test(t) && !/Plex Home\)/.test(t.split("Switch")[0]), "Person 1 back to Sam (" + t + ")");
  ok(page.errs.length === 0, "no page errors " + page.errs.join(" | "));
  await page.close();
}
{
  const page = await open("plex=0&empty");
  const st = await page.evaluate(() => { const e = document.getElementById("shelf-section"); return { cls: e.className, shown: getComputedStyle(e).display !== "none" && e.getBoundingClientRect().height > 0, text: e.textContent.replace(/\s+/g, " ").trim() }; });
  ok(!st.shown || st.text === "", "empty Continue watching: no row at all (" + JSON.stringify(st) + ")");
  await page.close();
}
await b.close(); server.close();
if (fails) { console.log(fails + " failed"); process.exit(1); }
console.log("Switch Plex user and the empty row: all checks passed");
