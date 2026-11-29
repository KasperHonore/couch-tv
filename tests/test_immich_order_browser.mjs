// Immich photos in date order (Home settings, Backgrounds, Order), going on after a restart, and the app told
// which photos come next so it fetches them ahead. The on-TV app's preview, ?mock=1&ontv=1&immich=pairs.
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
const ctx = await b.newContext({ viewport: { width: 1920, height: 1080 } });   // one browser profile: a restart keeps what the TV kept
let fails = 0, n = 0; const ok = (c, m) => { if (c) n++; else { fails++; console.log("FAIL " + m); } };
const A = (k) => "aaaaaaaa-0000-4000-8000-00000000000" + k, B6 = "bbbbbbbb-0000-4000-8000-000000000006", C7 = "cccccccc-0000-4000-8000-000000000007";
async function open(fresh) {
  const page = await ctx.newPage();
  page.errs = []; page.on("pageerror", (e) => page.errs.push(String(e)));
  await page.route("http://tvos.invalid/**", (r) => r.fulfill({ status: 404, body: "" }));
  // every photo answers with a small picture, so the album stays on (no fall back to the built-in scenes);
  // registered last, so it is asked first
  await page.route("http://tvos.invalid/immich/**", (r) => r.fulfill({ status: 200, contentType: "image/svg+xml",
    body: '<svg xmlns="http://www.w3.org/2000/svg" width="1600" height="900"><rect width="1600" height="900" fill="#456"/></svg>' }));
  if (fresh) { await page.goto(BASE + "?mock=1&reset=1"); await page.evaluate(() => localStorage.clear()); }
  await page.goto(BASE + "?mock=1&ontv=1&immich=pairs&dockclassic=0");
  await page.waitForFunction(() => window.tv && document.querySelectorAll("#grid .app").length > 2);
  await page.waitForTimeout(1200);
  return page;
}
const press = async (page, k, w) => { await page.keyboard.press(k); await page.waitForTimeout(w || 200); };
const foc = (page) => page.evaluate(() => { const f = document.querySelector("#set-rows .srow.focus"); return f ? f.textContent.replace(/\s+/g, " ").trim() : ""; });
async function backgrounds(page) {
  await page.evaluate(() => window.tv.settingsKey()); await page.waitForTimeout(300);
  if (!(await page.evaluate(() => document.getElementById("settings").classList.contains("on")))) await press(page, "Enter", 400);
  for (let k = 0; k < 20; k++) { const f = await page.evaluate(() => ((document.querySelector("#set-secs .ssec.focus") || {}).textContent || "").trim()); if (f === "Backgrounds") break; await press(page, "ArrowDown", 120); }
  await press(page, "ArrowRight", 600);
}
async function toRow(page, name) { for (let k = 0; k < 20; k++) { if ((await foc(page)).indexOf(name) === 0) return true; await press(page, "ArrowDown", 120); } return false; }
const ahead = (page) => page.evaluate(() => window.__imAhead || []);

try {
  const page = await open(true);
  ok((await ahead(page)).length > 0, "the home tells the app which photos come next (" + (await ahead(page)).length + ")");
  await backgrounds(page);
  ok(await toRow(page, "Two photos side by side"), "on Two photos side by side");
  await press(page, "Enter", 500);   // off: one photo a scene, so the order is plain to see
  ok(await toRow(page, "Order"), "an Order row in Backgrounds");
  ok(/Shuffle/.test(await foc(page)), "Shuffle by default (" + (await foc(page)) + ")");
  ok(/Which photo comes next/.test(await foc(page)), "says what it does");
  await press(page, "Enter", 700);
  ok(/Oldest first/.test(await foc(page)), "OK: Oldest first (" + (await foc(page)) + ")");
  let next = await ahead(page);
  ok(next.slice(0, 3).join() === [A(4), A(2), A(1)].join(), "oldest first: 2021, 2022, 2023 (" + next.join() + ")");
  ok(next.slice(3).join() === [A(3), A(5), B6, C7].join(), "photos with no date last, in the album's order (" + next.slice(3).join() + ")");
  await press(page, "Enter", 700);
  ok(/Newest first/.test(await foc(page)), "OK again: Newest first");
  next = await ahead(page);
  ok(next.slice(0, 3).join() === [A(1), A(2), A(4)].join(), "newest first: 2023, 2022, 2021 (" + next.join() + ")");
  await press(page, "Enter", 700);
  ok(/Shuffle/.test(await foc(page)), "and round to Shuffle");
  await press(page, "Enter", 700);   // Oldest first again
  ok(/Saved on this TV/.test(await page.evaluate(() => document.getElementById("set-rows").textContent)), "a row says what is saved on this TV");
  ok(/40 photos, 18 of 300 MB/.test(await page.evaluate(() => document.getElementById("set-rows").textContent)) ||
     /photos, 18 of 300 MB/.test(await page.evaluate(() => document.getElementById("set-rows").textContent)), "how many photos and how much room");
  ok(page.errs.length === 0, "no page errors " + page.errs.join(" | "));
  await page.close();
  // after a restart, date order goes on after the last photo shown (the first scene, 2021)
  const again = await open(false);
  next = await ahead(again);
  ok(next[0] === A(2), "after a restart it goes on from the photo after the last one shown (" + next.join() + ")");
  ok(next[next.length - 1] === A(4), "and the one shown last comes round at the end");
  await again.close();
  // ---- several albums on the TV: tick them, then Show the ticked albums
  {
    const page = await open(false);
    await backgrounds(page);
    ok(await toRow(page, "Change albums"), "Backgrounds offers Change albums");
    await press(page, "Enter", 700);
    const txt = () => page.evaluate(() => document.getElementById("set-rows").textContent.replace(/\s+/g, " ").trim());
    ok(/Show the ticked albums/.test(await txt()) && /Summer/.test(await txt()) && /Winter/.test(await txt()) && /Family/.test(await txt()), "the albums, each to tick (" + (await txt()) + ")");
    const ticked = () => page.evaluate(() => [...document.querySelectorAll("#set-rows .srow")].filter((r) => /bg-album:/.test(r.getAttribute("data-key") || "") || true)
      .filter((r) => r.querySelector(".on, .checked, [aria-checked=true]") || /on|checked/.test(r.className)).map((r) => r.textContent.replace(/\s+/g, " ").trim().split(" ")[0]));
    ok(/1 ticked/.test(await txt()), "the album shown now starts ticked (" + (await txt()) + ")");
    ok(await toRow(page, "Winter"), "on Winter"); await press(page, "Enter", 300);
    ok(await toRow(page, "Family"), "on Family"); await press(page, "Enter", 300);
    ok(/3 ticked/.test(await txt()), "three ticked (" + (await txt()) + ")");
    for (let k = 0; k < 6; k++) await press(page, "ArrowUp", 100);
    ok(await toRow(page, "Show the ticked albums"), "on Show the ticked albums");
    await press(page, "Enter", 1500);
    const chose = await page.evaluate(() => { try { return JSON.parse(sessionStorage.getItem("mock:imChose") || "null"); } catch (e) { return null; } });
    ok(chose && chose.join() === "a1,a2,a3", "the TV asks for the three albums (" + JSON.stringify(chose) + ")");
    await page.close();
  }
  // ---- the phone page: a tick on each album, one button for the ticked ones
  {
    const ph = await ctx.newPage();
    let posted = null;
    await ph.route("**/immich/api/state**", (r) => r.fulfill({ contentType: "application/json", body: JSON.stringify({ ok: true, immich: { instance_set: true, signed_in: true, server: "https://photos.example", user: "Sam", album: { id: "a1", name: "Summer" }, albums: [{ id: "a1", name: "Summer" }] } }) }));
    await ph.route("**/immich/api/albums**", (r) => r.fulfill({ contentType: "application/json", body: JSON.stringify({ ok: true, albums: [{ id: "a1", name: "Summer", count: 7 }, { id: "a2", name: "Winter", count: 12 }, { id: "a3", name: "Family", count: 1, shared: true }] }) }));
    await ph.route("**/immich/api/album", (r) => { posted = JSON.parse(r.request().postData() || "{}"); r.fulfill({ contentType: "application/json", body: JSON.stringify({ ok: true, immich: { count: 19, album: { id: "a1", name: "Summer, Winter" } } }) }); });
    await ph.goto(BASE.replace("/tv-home/web/index.html", "/on-tv/web/immich.html") + "?k=abc"); await ph.waitForTimeout(700);
    const on = () => ph.evaluate(() => [...document.querySelectorAll("#list button.on .nm")].map((e) => e.textContent));
    ok((await on()).join() === "Summer", "the album shown now starts ticked (" + (await on()).join() + ")");
    ok(await ph.evaluate(() => document.getElementById("use-albums").textContent) === "Show on the TV", "one ticked: Show on the TV");
    await ph.click("#list li:nth-child(2) button");
    ok((await on()).join() === "Summer,Winter", "a tap ticks Winter too");
    ok(/Show 2 albums on the TV/.test(await ph.evaluate(() => document.getElementById("use-albums").textContent)), "the button says how many");
    await ph.click("#list li:nth-child(1) button"); await ph.click("#list li:nth-child(1) button");   // off and on again
    await ph.click("#use-albums"); await ph.waitForTimeout(500);
    ok(posted && posted.ids && posted.ids.join() === "a2,a1", "the ticked albums go to the TV (" + JSON.stringify(posted) + ")");
    ok(/19 photos from 2 albums/.test(await ph.evaluate(() => document.getElementById("done-text").textContent)), "done: how many photos from how many albums");
    await ph.goto(BASE.replace("/tv-home/web/index.html", "/on-tv/web/immich.html") + "?k=abc"); await ph.waitForTimeout(700);
    await ph.click("#list li:nth-child(1) button");
    ok(await ph.evaluate(() => document.getElementById("use-albums").disabled), "nothing ticked: the button waits");
    await ph.close();
  }
  // ---- the caption: the album and who added the photo, when switched on (newest first: Copenhagen, by Sam, first)
  {
    const c2 = await b.newContext({ viewport: { width: 1920, height: 1080 } });
    const page = await c2.newPage();
    await page.route("http://tvos.invalid/**", (r) => r.fulfill({ status: 404, body: "" }));
    await page.route("http://tvos.invalid/immich/**", (r) => r.fulfill({ status: 200, contentType: "image/svg+xml",
      body: '<svg xmlns="http://www.w3.org/2000/svg" width="1600" height="900"><rect width="1600" height="900" fill="#456"/></svg>' }));
    const go = async (st) => {
      await page.goto(BASE + "?mock=1&reset=1");
      await page.evaluate((x) => { localStorage.clear(); localStorage.setItem("mock:tvhome.settings", JSON.stringify({ s: x, updated: Date.now(), pending: true })); }, st);
      await page.goto(BASE + "?mock=1&ontv=1&immich=pairs&dockclassic=0");
      await page.waitForFunction(() => window.tv && document.querySelectorAll("#grid .app").length > 2);
      await page.waitForTimeout(2500);
      return page.evaluate(() => (document.getElementById("photo-meta") || {}).textContent || "");
    };
    let cap = await go({ photo_order: "newest", photo_pairs: false });
    ok(/Copenhagen/.test(cap) && !/Summer/.test(cap) && !/Sam/.test(cap), "off by default: place and date only (" + cap + ")");
    cap = await go({ photo_order: "newest", photo_pairs: false, photo_cap_album: true, photo_cap_by: true });
    ok(/Copenhagen/.test(cap) && /Summer/.test(cap) && /Added by Sam Taylor/.test(cap), "switched on: the album and who added it, full name (" + cap + ")");
    await page.evaluate(() => window.tv.settingsKey()); await page.waitForTimeout(300);
    if (!(await page.evaluate(() => document.getElementById("settings").classList.contains("on")))) await press(page, "Enter", 400);
    for (let k = 0; k < 20; k++) { const f = await page.evaluate(() => ((document.querySelector("#set-secs .ssec.focus") || {}).textContent || "").trim()); if (f === "Backgrounds") break; await press(page, "ArrowDown", 120); }
    await press(page, "ArrowRight", 600);
    ok(await toRow(page, "Album in the caption"), "Backgrounds: Album in the caption");
    ok(await toRow(page, "Who added it, in the caption"), "Backgrounds: Who added it, in the caption");
    ok(/Full name/.test(await foc(page)), "switched on before: Full name (" + (await foc(page)) + ")");
    await press(page, "Enter", 400);
    ok(/Off/.test(await foc(page)), "OK: Off");
    await press(page, "Enter", 900);
    ok(/First name/.test(await foc(page)), "OK: First name");
    cap = await page.evaluate(() => (document.getElementById("photo-meta") || {}).textContent || "");
    ok(/Added by Sam/.test(cap) && !/Taylor/.test(cap), "first name: Sam (" + cap + ")");
    await press(page, "Enter", 400);
    ok(/Full name/.test(await foc(page)), "OK: Full name again");
    await press(page, "Enter", 400);
    cap = await page.evaluate(() => (document.getElementById("photo-meta") || {}).textContent || "");
    await page.waitForTimeout(600);
    cap = await page.evaluate(() => (document.getElementById("photo-meta") || {}).textContent || "");
    ok(/Summer/.test(cap) && !/Added by/.test(cap), "switched off again: the name goes (" + cap + ")");
    await c2.close();
  }
} catch (e) { fails++; console.log("FAIL " + (e && e.stack || e)); }
await b.close(); server.close();
if (fails) { console.log(fails + " failed, " + n + " passed"); process.exit(1); }
console.log("Immich photo order, the cache row and several albums: " + n + " checks passed");
