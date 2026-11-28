// Immich photos on the home (docs/SPEC-GAP-ANALYSIS.md 1.2 and 1.3), in a real browser at 1920x1080: the TV
// home's ?mock preview served as the on-TV app (?ontv=1&immich=1, four pretend photos, mock.js), with
// http://tvos.invalid/immich/<id> answered here (a landscape JPEG, and an SVG taller than wide for the portrait):
//  1. the place and date line: "Copenhagen, Denmark · <date>", "Italy" alone, nothing for a photo Immich knows
//     nothing about, the date alone with no separator left hanging; never coordinates; Home settings can turn it off;
//  2. a portrait photo is shown whole (.portrait, object-fit contain) over a blurred copy of itself, a landscape
//     one is not; on a lighter home the blurred copy is not loaded (a dark backdrop instead);
//  3. Photo information (the i at the top right): the card is about the photo on screen, not the one readied
//     for the next turn (data-asset); the photos wait while it is open; Next photo moves on and the card
//     follows; Hide from this TV posts /api/immich/hide for that photo, moves on, and the home is not loaded
//     again; Back closes it and the focus is on the i again;
//  4. built-in scenes: the card shows the scene's name, with no Hide;
//  5. no picture comes (offline, cold cache): the built-in scenes, not a black screen; a page opened for a guest
//     (no album in config.js) is not loaded again on every resume, and is once a person takes over;
//  6. away from the on-TV app nothing of this shows;
//  7. the new layout (html.redesign): no clock in the wallpaper, and no picture in it moves, is refitted or changes
//     while the clock ticks, the focus moves and the rows hide when idle and come back.
// Needs Playwright (Chromium). Without it the test says so and passes:
//   COUCHTV_PLAYWRIGHT=<a folder whose node_modules has playwright> node tests/test_immich_photos_browser.mjs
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

const LAND = fs.readFileSync(path.join(ROOT, "tv-home/web/backgrounds/scene-golden.jpg"));
const TALL = '<svg xmlns="http://www.w3.org/2000/svg" width="600" height="1000"><rect width="600" height="1000" fill="#3a6"/><circle cx="300" cy="400" r="180" fill="#fc3"/></svg>';
const PORTRAIT_ID = "22222222-2222-4222-8222-222222222222";
const ID = { cph: "11111111-1111-4111-8111-111111111111", italy: PORTRAIT_ID, none: "33333333-3333-4333-8333-333333333333", dateOnly: "44444444-4444-4444-8444-444444444444" };

async function open(query, pictures) {
  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
  page.errors = [];
  page.on("pageerror", (e) => page.errors.push(String(e)));
  await page.route("http://tvos.invalid/immich/**", (route) => {
    if (pictures === "none") return route.abort("internetdisconnected");
    const id = decodeURIComponent(route.request().url().split("/").pop().split("?")[0]);
    return id === PORTRAIT_ID ? route.fulfill({ status: 200, contentType: "image/svg+xml", body: TALL }) : route.fulfill({ status: 200, contentType: "image/jpeg", body: LAND });
  });
  await page.goto(BASE + "?mock=1&reset=1");
  await page.evaluate(() => localStorage.clear());
  await page.goto(BASE + "?mock=1&quick=look&" + query);
  await page.waitForFunction(() => window.tv && document.querySelectorAll("#grid .app").length > 3);
  await page.waitForTimeout(1500);
  await page.evaluate(() => { window.__loadedOnce = true; window.__posts = []; const real = window.MOCK_API; window.MOCK_API = function (m, p, b) { if (m === "POST") window.__posts.push({ path: p, body: b }); return real(m, p, b); }; });
  return page;
}
const press = async (page, k, wait) => { await page.keyboard.press(k); await page.waitForTimeout(wait || 220); };
const onAsset = (page) => page.evaluate(() => { const e = document.querySelector("#scenes .scene.on"); return e ? e.getAttribute("data-asset") : null; });
const metaText = (page) => page.evaluate(() => { const e = document.getElementById("photo-meta"); return e && e.classList.contains("on") ? e.textContent : ""; });
const panel = (page) => page.evaluate(() => {
  const p = document.getElementById("photo-info");
  if (!p || !p.classList.contains("on")) return null;
  return { asset: p.getAttribute("data-asset"), scene: p.getAttribute("data-scene"), head: (p.querySelector(".ask-h b") || {}).textContent || "",
    sub: (p.querySelector(".ask-h small") || {}).textContent || "", rows: [...p.querySelectorAll(".pi-rows div")].map((d) => d.textContent),
    acts: [...p.querySelectorAll(".grow")].map((g) => g.getAttribute("data-act")), focus: (p.querySelector(".grow.focus") || { getAttribute: () => "" }).getAttribute("data-act"),
    msg: (p.querySelector(".pi-msg") || {}).textContent || "" };
});
const focusId = (page) => page.evaluate(() => { const q = document.querySelector("#qbtns .qbtn.focus"); return q ? q.id : ""; });
async function toInfo(page) {
  // Up to the people at the top left, then Right along the names to the buttons
  for (let k = 0; k < 10 && !(await focusId(page)); k++) {
    const onPerson = await page.evaluate(() => !!document.querySelector("#people .focus, #people.focus"));
    await press(page, onPerson ? "ArrowRight" : "ArrowUp", 180);
  }
  for (let k = 0; k < 6 && (await focusId(page)) !== "q-photoinfo"; k++) await press(page, (await focusId(page)) === "q-settings" ? "ArrowLeft" : "ArrowRight", 150);
  return focusId(page);
}
// the line for each pretend photo (mock.js), the way the page should write it
function expected(id, dateText) {
  if (id === ID.cph) return "Copenhagen, Denmark · " + dateText;
  if (id === ID.italy) return "Italy";
  if (id === ID.none) return "";
  return dateText;
}

try {
  // ---- 1 to 3
  {
    const page = await open("ontv=1&immich=1&dockclassic=0&secs=6");
    const dates = await page.evaluate(() => {
      const f = (iso, tz) => { const o = { day: "numeric", month: "long", year: "numeric" }; if (tz) o.timeZone = tz; return new Date(iso).toLocaleDateString(window.I18N.locale(), o); };
      return { cph: f("2023-07-14T16:32:10.000Z", "Europe/Copenhagen"), xmas: f("2021-12-24T19:05:00.000Z") };
    });
    ok(await page.evaluate(() => document.querySelectorAll("#scenes .scene[data-asset]").length) === 4, "the four photos are the scenes");
    ok(await page.evaluate(() => !document.querySelector("#scenes .s-night")), "no built-in scene while the album shows");
    // the portrait from what Immich says (orientation 6 turns 4032x3024), the landscape not
    ok(await page.evaluate((id) => document.querySelector('#scenes .scene[data-asset="' + id + '"]').classList.contains("portrait"), PORTRAIT_ID), "the turned photo is a portrait before it loads");
    ok(await page.evaluate((id) => !document.querySelector('#scenes .scene[data-asset="' + id + '"]').classList.contains("portrait"), ID.cph), "the landscape one is not");

    // step through every photo with Photo information's Next photo, checking the line under each
    ok((await toInfo(page)) === "q-photoinfo", "Up reaches Photo information at the top right");
    const seen = {};
    for (let k = 0; k < 6 && Object.keys(seen).length < 4; k++) {
      const id = await onAsset(page);
      const line = await page.evaluate(() => (document.getElementById("photo-meta") || {}).textContent || "");
      seen[id] = line;
      ok(line === expected(id, id === ID.cph ? dates.cph : dates.xmas), "the line for " + id.slice(0, 4) + ": \"" + line + "\"");
      ok(!/^\s*·|·\s*$/.test(line) && !/\d+\.\d{3,}/.test(line), "no separator left hanging and no coordinates (" + line + ")");
      await press(page, "Enter", 400);
      let p = await panel(page);
      ok(p && p.asset === id, "the card is about the photo on screen (" + (p && p.asset) + " vs " + id + ")");
      if (id === ID.cph) {
        ok(p.head === "Copenhagen, Denmark" && p.sub === dates.cph, "its place and date at the top (" + p.head + " / " + p.sub + ")");
        ok(p.rows.some((r) => /Summer/.test(r)) && p.rows.some((r) => /Apple iPhone 14 Pro$/.test(r)) && p.rows.some((r) => /4032 × 3024/.test(r)) && p.rows.some((r) => /triple camera/.test(r)),
          "album, camera, size and lens (" + p.rows.join(" | ") + ")");
      }
      if (id === ID.italy) ok(p.rows.some((r) => /3024 × 4032/.test(r)) && p.rows.some((r) => /Canon EOS R6/.test(r) && !/Canon Canon/.test(r)), "a turned photo's size is as it is seen (" + p.rows.join(" | ") + ")");
      if (id === ID.none) ok(p.head === "Photo" && /no details/.test(p.sub), "a photo Immich knows nothing about says so (" + p.head + " / " + p.sub + ")");
      ok(p.acts.join() === "next,hide" && p.focus === "next", "Next photo, then Hide from this TV (" + p.acts.join() + ")");
      await press(page, "Enter", 200);   // Next photo
      await page.waitForTimeout(2600);
      const now = await onAsset(page);
      p = await panel(page);
      ok(now !== id && p && p.asset === now, "Next photo moves on and the card follows (" + id.slice(0, 4) + " -> " + (now || "").slice(0, 4) + ", card " + (p && p.asset || "").slice(0, 4) + ")");
      await press(page, "Escape", 300);   // Back
      ok(!(await panel(page)) && (await focusId(page)) === "q-photoinfo", "Back closes it and the focus is on the i again (" + (await focusId(page)) + ")");
    }
    ok(Object.keys(seen).length === 4, "every photo was seen (" + Object.keys(seen).length + ")");

    // the portrait on screen: shown whole over its blurred copy
    for (let k = 0; k < 4 && (await onAsset(page)) !== PORTRAIT_ID; k++) { await press(page, "Enter", 300); await press(page, "Enter", 200); await page.waitForTimeout(2600); await press(page, "Escape", 300); }
    const tall = await page.evaluate((id) => {
      const el = document.querySelector('#scenes .scene[data-asset="' + id + '"]'), sbg = el.querySelector(".sbg"), blur = el.querySelector(".sblur");
      return { on: el.classList.contains("on"), portrait: el.classList.contains("portrait"), fit: getComputedStyle(sbg).objectFit, blur: !!blur.getAttribute("src") && getComputedStyle(blur).display !== "none", filter: getComputedStyle(blur).filter };
    }, PORTRAIT_ID);
    ok(tall.on && tall.portrait && tall.fit === "contain", "the portrait is shown whole (" + JSON.stringify(tall) + ")");
    ok(tall.blur && /blur/.test(tall.filter), "over a blurred copy of itself");
    const land = await page.evaluate((id) => getComputedStyle(document.querySelector('#scenes .scene[data-asset="' + id + '"] .sbg')).objectFit, ID.cph);
    ok(land === "cover", "a landscape photo still fills the screen (" + land + ")");

    // the photos wait while the card is open: secs=6, open for 8 s
    await press(page, "Enter", 400);
    const before = await onAsset(page);
    // a later scene readied meanwhile is not what the card is about
    await page.waitForTimeout(8000);
    ok((await onAsset(page)) === before, "the photo stays while Photo information is open");
    ok((await panel(page)).asset === before, "and the card is still about it");
    await press(page, "Escape", 300);
    // the card is about the photo on screen even when the next one has been readied
    await page.waitForFunction(() => [...document.querySelectorAll("#scenes .scene.ready")].some((e) => !e.classList.contains("on")), null, { timeout: 12000 }).catch(() => {});
    const readied = await page.evaluate(() => [...document.querySelectorAll("#scenes .scene.ready")].filter((e) => !e.classList.contains("on")).map((e) => e.getAttribute("data-asset")));
    const shownNow = await onAsset(page);
    await press(page, "Enter", 400);
    const pr = await panel(page);
    ok(readied.length > 0 && readied.indexOf(shownNow) < 0 && pr.asset === shownNow, "with the next photo readied, the card is still about the one on screen (" + readied.join() + " / " + (pr && pr.asset) + ")");

    // Hide from this TV
    await press(page, "ArrowDown", 250);
    ok((await panel(page)).focus === "hide", "Down reaches Hide from this TV");
    const hid = await onAsset(page);
    await press(page, "Enter", 400);
    await page.waitForTimeout(2800);
    const posts = await page.evaluate(() => window.__posts.filter((x) => x.path === "/api/immich/hide"));
    ok(posts.length === 1 && posts[0].body.id === hid, "Hide posts /api/immich/hide with the photo on screen (" + JSON.stringify(posts) + ")");
    const after = await panel(page);
    ok((await onAsset(page)) !== hid && after && after.asset !== hid && /Hidden/.test(after.msg), "the home moves on and says so (" + JSON.stringify(after) + ")");
    await page.waitForTimeout(500);
    ok(await page.evaluate(() => window.__loadedOnce === true), "the home was not loaded again for it");
    await press(page, "Escape", 300);
    // a hidden photo does not come back in the turns
    const left = [];
    for (let k = 0; k < 4; k++) { await press(page, "Enter", 300); await press(page, "ArrowUp", 100); await press(page, "Enter", 200); await page.waitForTimeout(2400); left.push(await onAsset(page)); await press(page, "Escape", 300); }
    ok(left.indexOf(hid) < 0, "the hidden photo does not come round again (" + left.map((x) => (x || "").slice(0, 4)).join() + ")");

    ok(page.errors.length === 0, "no page errors (" + page.errors.join(" | ") + ")");
    await page.close();
  }

  // ---- 1b: the line can be switched off (Home settings, Backgrounds, Place and date: ST.photo_meta_line)
  {
    const page = await open("ontv=1&immich=1&dockclassic=0");
    ok((await metaText(page)) !== "" || (await onAsset(page)) === ID.none, "the line is on by default");
    await page.evaluate(() => localStorage.setItem("mock:tvhome.settings", JSON.stringify({ s: { photo_meta_line: false }, updated: Date.now(), pending: true })));
    await page.reload();
    await page.waitForFunction(() => window.tv && document.querySelectorAll("#grid .app").length > 3);
    await page.waitForTimeout(2500);
    ok(await page.evaluate(() => !!document.querySelector("#scenes .scene.on[data-asset]")), "the photos still show");
    ok((await metaText(page)) === "", "Place and date switched off: no line (" + (await metaText(page)) + ")");
    await page.close();
  }

  // ---- 2b: a lighter home: no blurred copy is loaded for a portrait
  {
    const page = await open("ontv=1&immich=1&dockclassic=0&lighter=1");
    const b = await page.evaluate((id) => { const el = document.querySelector('#scenes .scene[data-asset="' + id + '"]'); return { portrait: el.classList.contains("portrait"), blur: el.querySelector(".sblur").getAttribute("src") }; }, PORTRAIT_ID);
    ok(b.portrait && !b.blur, "lighter: the portrait has no blurred copy (" + JSON.stringify(b) + ")");
    await page.close();
  }

  // ---- 4: built-in scenes: the card shows the scene's name, with no Hide
  {
    const page = await open("ontv=1&dockclassic=0");
    ok((await toInfo(page)) === "q-photoinfo", "built-in: Photo information is there");
    await press(page, "Enter", 400);
    const p = await panel(page);
    const names = await page.evaluate(() => ["night", "golden", "water", "fog", "dawn"].map((id) => window.I18N.t("scene_" + id)));
    ok(p && names.indexOf(p.head) >= 0 && !p.asset && p.acts.indexOf("hide") < 0, "the scene's name, no Hide (" + JSON.stringify(p) + ")");
    ok(!(await page.evaluate(() => document.getElementById("photo-meta"))), "no place and date line for the built-in scenes");
    await press(page, "Escape", 300);
    ok(!(await panel(page)) && (await focusId(page)) === "q-photoinfo", "Back closes it (built-in)");
    ok(page.errors.length === 0, "no page errors (4): " + page.errors.join(" | "));
    await page.close();
  }

  // ---- 5: no picture comes: the built-in scenes instead of black
  {
    const page = await open("ontv=1&immich=1&dockclassic=0", "none");
    await page.waitForTimeout(2000);
    const st = await page.evaluate(() => ({ immich: document.querySelectorAll("#scenes .scene[data-asset]").length, builtin: document.querySelectorAll("#scenes .s-night, #scenes .s-golden, #scenes .s-water, #scenes .s-fog, #scenes .s-dawn").length,
      on: (document.querySelector("#scenes .scene.on") || { className: "" }).className }));
    ok(st.immich === 0 && st.builtin > 0 && /s-(night|golden|water|fog|dawn)/.test(st.on), "offline with nothing cached: the built-in scenes show (" + JSON.stringify(st) + ")");
    ok((await metaText(page)) === "", "and no photo line");
    ok(page.errors.length === 0, "no page errors (5): " + page.errors.join(" | "));
    await page.close();
  }

  // ---- 5b: opened for a guest: config.js has no album, the app has one. Coming back never loads the home
  // again for the guest (that would only bring the same page back, on every resume); a switch to a person does
  {
    const page = await open("ontv=1&immichguest=1&dockclassic=0");
    ok(await page.evaluate(() => !document.querySelector("#scenes .scene[data-asset]")), "guest: the built-in scenes");
    for (let k = 0; k < 3; k++) { await page.evaluate(() => window.tv.resume()); await page.waitForTimeout(700); }
    ok(await page.evaluate(() => window.__loadedOnce === true), "guest: coming back does not load the home again");
    const reload = page.waitForEvent("framenavigated", { timeout: 8000 }).then(() => true, () => false);
    // the people at the top left (Up until a name has the outline), then Right to Person 2, OK
    for (let k = 0; k < 10 && !(await page.evaluate(() => !!document.querySelector("#people .focus, #people.focus"))); k++) {
      await press(page, (await focusId(page)) ? "ArrowLeft" : "ArrowUp", 180);
    }
    await press(page, "ArrowRight", 150); await press(page, "Enter", 100);
    ok(await reload, "guest to a person: the home starts again, to get the album");
    await page.close();
  }

  // ---- 7: the new layout (html.redesign): the wallpaper is its own layer. Nothing in #scenes changes, and no
  // picture moves, while the clock ticks (tv.resume draws the clock again, as coming back from an app does), the
  // focus moves along the rows and up to the buttons, and the rows hide when idle and come back
  {
    const page = await open("ontv=1&immich=1&dockclassic=0&secs=60&idle=5");
    ok(await page.evaluate(() => document.documentElement.classList.contains("redesign")), "7: the new layout is on");
    ok(await page.evaluate(() => !document.querySelector("#scenes .gclock, #scenes .fg, #scenes [data-hm]")), "no clock drawn in the wallpaper");
    const geo = () => page.evaluate(() => {
      const e = document.querySelector("#scenes .scene.on");
      return [e].concat([...e.querySelectorAll("img")]).map((x) => {
        const r = x.getBoundingClientRect(), cs = getComputedStyle(x);
        return [x.className.replace(/\b(focus)\b/g, ""), r.left, r.top, r.width, r.height, cs.objectFit, cs.objectPosition, cs.transform, x.getAttribute("src") || ""].join(" ");
      }).join("\n");
    });
    await page.evaluate(() => {
      // (a class list written back unchanged, as the end of the first fade does, is not a change)
      window.__wallMuts = [];
      new MutationObserver((ms) => ms.forEach((m) => {
        if (m.type === "attributes" && m.oldValue === m.target.getAttribute(m.attributeName)) return;
        window.__wallMuts.push((m.target.className || m.target.nodeName) + ":" + (m.attributeName || m.type) + " was " + m.oldValue);
      })).observe(document.getElementById("scenes"), { subtree: true, attributes: true, attributeOldValue: true, childList: true });
    });
    const before = await geo();
    await page.evaluate(() => window.tv.resume()); await page.waitForTimeout(400);
    for (const k of ["ArrowRight", "ArrowRight", "ArrowLeft", "ArrowUp", "ArrowRight", "ArrowDown", "ArrowDown", "ArrowRight"]) await press(page, k, 200);
    const mid = await geo();
    await page.waitForTimeout(6500);
    const idle = await page.evaluate(() => document.documentElement.classList.contains("idle-photo"));
    const during = await geo();
    await press(page, "ArrowLeft", 600);
    const woke = await page.evaluate(() => !document.documentElement.classList.contains("idle-photo"));
    await page.evaluate(() => window.tv.resume()); await page.waitForTimeout(400);
    const after = await geo();
    ok(idle && woke, "the rows hid when idle and came back on a key (" + idle + ", " + woke + ")");
    ok(mid === before && during === before && after === before, "no picture moved, was resized or refitted:\n" + before + "\n--\n" + mid + "\n--\n" + during + "\n--\n" + after);
    const muts = await page.evaluate(() => window.__wallMuts);
    ok(muts.length === 0, "and nothing in the wallpaper changed at all (" + muts.slice(0, 8).join(", ") + ")");
    ok(page.errors.length === 0, "no page errors (7): " + page.errors.join(" | "));
    await page.close();
  }

  // ---- 6: a home a computer serves: none of this
  {
    const page = await open("immich=1");
    ok(await page.evaluate(() => !document.querySelector("#scenes .scene[data-asset]") && !document.getElementById("photo-meta")), "away from the on-TV app: no Immich photos, no line");
    await page.close();
  }
} finally {
  await browser.close();
  server.close();
}
console.log(fails.length ? "FAILED " + fails.length + ", passed " + n : "Immich photos on the home: " + n + " checks passed");
process.exit(fails.length ? 1 : 0);
