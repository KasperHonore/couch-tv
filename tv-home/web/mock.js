// Development only. ?preview=1: the real bridge for Keep watching, these stand-in apps for the grid.
// ?mock=1: everything below, no bridge needed. Serve the repo root (any static server) and open
// /tv-home/web/index.html?mock=1, so the app logos in remote/src/app-logos/ load as the icons.
// The shows in MOCK_API are SYNTHETIC history.
//
// Presets for previews, all optional (see docs/CONFIG.md for what each setting means):
//   people=0..8         that many sample people (default: Person 1 and Person 2)
//   quick=sleep,look    tvs[].quick, in order (sleep, picture, look, soundscape, input)
//   soundscape=rain     home.soundscape: the sound its button starts with (rain, fire, waves, brown)
//   picture=1           this TV has a picture mode switch (Calibrated and Dynamic)
//   look=oled           home.look (night, oled, classic, loop)   clock=24h   home.clock     dock=6   home.dock_size
//                       look=loop: the Loop look with no loop files (home.loop has no variants), so the page
//                       shows backgrounds/scene-night.jpg as a stand-in for the clip, to check the layout,
//                       with the clock behind the peak (depth=0: without the depth cut-out)
//   scenes=fog,dawn     home.scenes     secs=8      home.scene_seconds     sunsync=1   home.sun_sync
//   sunrotate=25        home.sun_rotate_minutes (own scenes tagged "when")     datebars=1   home.date_bars
//   myscenes=[...]      home.my_scenes, as JSON (docs/MAKE-A-SCENE.md), for your own scenes
//   iconset=solid       home.icon_set (g24): Settings and More apps drawn from an icon set
//   lang=it             home.language (en, es, es-MX, it, de, tr, sr-Latn-RS, pl, pt); without it, the browser's own language
//   glass=on            home.glass (on, lite: no blur)      video=<link>   home.video_url, an MP4 or MOV
//   moving=off          home.moving_tiles: the focused tile's slow sway (off, or on)
//   dock=mac            home.dock: the Mac-style dock (mac, or classic)
//   ambient=1           home.ambient_music: the full screen music view (needs music=1; ambient=off: off)
//   lighter=1           home.lighter: Lighter home for a slow box (no blur, no soft shadows, a still photo)
//   showclock=off       home.show_clock: no clock on the home   hires=always|off   home.hi_res (the 4K pictures)
//   icons=glass         home.glass_icons: Apple style clear app icons on glass
//   amount=1..5         home.glass_amount, how clear the glass is (1 frosted, 3 the default, 5 very clear)
//   clockstyle=liquid   home.clock_style: the Night clock as liquid glass
//   unit=f              home.wx_unit: temperatures in Fahrenheit
//   wxfx=1              home.ambient_weather: rain, snow and fog over the scenes (off unless set)
//   sungrade=1          home.ambient_sun_grade: the sun's colour over the scenes (off unless set)
//                       (also ?test_wx=<WMO code, 63 rain, 73 snow, 45 fog, 95 storm> and ?test_alt=<sun height, degrees>)
//   idle=<seconds|off>   home.idle_photo_seconds: hide the rows after 5, 10, 15, 30 or 60 seconds
//   smartidle=1          home.smart_idle.enabled: enable Smart Idle (smartidle_sec=5 sets test timeout in seconds)
//   inputs=4            the Input button lists four HDMI ports (one eARC), as the launcher reads them
//   gfocus=glass        home.glass_focus: with glass app icons, the focused app stays glass
//   banners=1           home.dock_banners: the Night dock shows each app's wide TV banner
//   kwstyle=poster      home.keep_watching_style: the Night row as Classic poster tiles
//   music=1             Now playing: a pretend song in Spotify (music=paused: paused; music=noart: no cover)
//   newapp=1            an app turns up that this TV has not seen before (the New dot)
//   dockclassic=0|1     home.dock_classic: 0 the new dock (Back cancels a move, All apps, no auto-pin), 1 the old one
//   plex=1              with ontv=1: Person 1's Plex is linked (as "Sam"): their Keep watching starts with two
//                       Plex cards (a film half watched, a next episode not started), then their other apps.
//                       plex=relink: Person 1's Plex sign-in ended; plex=offline: the server is not answering
//                       (the last list, marked). Home settings, More, Plex links and unlinks; a link code turns
//                       linked once a test sets window.__plexLink = "linked" (or "expired"). Use a Plex Home user
//                       lists Person 1's Plex Home (Sam the admin, Teen with no PIN, Kid with the PIN 4071)
//   immich=1            with ontv=1: an Immich album of four pretend photos behind the clock, with what Immich
//                       knows about each (place, date, camera; some parts missing on purpose). The pictures come
//                       from http://tvos.invalid/immich/<id>, which only the on-TV app answers: here they do not
//                       come, so the home falls back to the built-in scenes (the tests answer them themselves)
//   immich=pairs        the same with seven photos, five of them narrow (two photos side by side)
//   pairsame=1          with immich=pairs: the narrow photos were all taken at the same place on the same day
//   immichguest=1       with ontv=1: opened for a guest, so config.js has no album while the app has one
//   down                the bridge is not answering      offline=1   the saved copy, no bridge at all
//   reset=1             forget everything this preview saved (orders, people, the look, Home settings)
//   ha=1                smart home: a pretend Home Assistant with two rooms and three scenes
//                       (ha=down: it is not answering; ha=scenes: scenes only, no rooms)
//   kids=1              kids mode: Ruby, a kids profile on the couch, with a shelf of sample shows (all
//                       animated, so no real faces) and two allowed apps. The parent PIN is 1234.
//                       kids=empty: the same profile with nothing on the shelf yet
//   cards=1             custom cards (home.custom_cards): three sample cards at the end of the row
//   follow=1            home.shelf_follows_app: on an app tile the row shows only that app's cards, as
//                       "Recently on <app>" (YouTube: two pretend videos, the way the bridge sends them)
//   update=1            Home settings, Updates, with a pretend 0.4 waiting (update=latest: none
//                       newer; update=allow: the TV has not let Home install apps yet;
//                       update=ask: nobody has answered "tell you about new versions?" yet;
//                       update=ontv: the on-TV app's steps and QR code; update=ontv-self: its
//                       Update to button; update=ontv-space: that button, then short of space)
//   remoteart=1         the real show posters from JustWatch (otherwise every picture is from this server)
//   wx=24,2             pretend weather: 24 degrees, Open-Meteo code 2 (partly cloudy)
//   place=Riverside    weather.place, the name shown beside the weather
//   design=local        design: Couch TV Studio's current design (tools/tv-designer), read from
//                       this browser's localStorage ("tvdesigner.design"); designer=1 takes live edits
(function () {
  var q = location.search;
  // Every picture is made right here: a preview never asks another site for anything, so nobody's
  // address goes to an image host, and no show's real poster is copied. Each show gets a plain
  // placeholder (two colours and soft shapes, picked from its name), wide for a backdrop, tall for
  // a poster. ?remoteart=1 shows the real posters from JustWatch, for development only.
  var PALETTE = [["#2b3a55", "#c9746b"], ["#1f3d3a", "#d9b26f"], ["#3a2b4f", "#7fa7c9"], ["#4a3426", "#e0a96d"],
    ["#203040", "#9cc5a1"], ["#3d2233", "#f0b6a0"], ["#26323a", "#b9a7e0"], ["#33402a", "#e6cf8b"]];
  var localArt = function (p, tall) {
    if (/[?&]remoteart=1\b/.test(q)) return "";
    var h = 0; for (var i = 0; i < p.length; i++) h = (h * 31 + p.charCodeAt(i)) >>> 0;
    var c = PALETTE[h % PALETTE.length], w = tall ? 400 : 640, ht = tall ? 600 : 360, r = (h >>> 8) % 40;
    var svg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + w + " " + ht + '" preserveAspectRatio="xMidYMid slice">' +
      '<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="' + c[0] + '"/><stop offset="1" stop-color="' + c[1] + '"/></linearGradient></defs>' +
      '<rect width="' + w + '" height="' + ht + '" fill="url(#g)"/>' +
      '<circle cx="' + Math.round(w * (0.62 + r / 200)) + '" cy="' + Math.round(ht * 0.38) + '" r="' + Math.round(ht * 0.3) + '" fill="#fff" opacity=".14"/>' +
      '<circle cx="' + Math.round(w * 0.22) + '" cy="' + Math.round(ht * 0.86) + '" r="' + Math.round(ht * 0.42) + '" fill="#000" opacity=".16"/></svg>';
    return "data:image/svg+xml," + encodeURIComponent(svg);
  };
  // a query string writes a space as "+" (URLSearchParams, Couch TV Studio's preview: "Your+town", launch audit 0.13.9)
  var arg = function (name) { var m = q.match(new RegExp("[?&]" + name + "=([^&]*)")); if (!m) return null; try { return decodeURIComponent(m[1].replace(/\+/g, " ")); } catch (e) { return null; } };
  // the Home settings keys the bridge keeps (bridge/server.py clean_settings); keep the two lists alike
  var BRIDGE_KEYS = ["lang", "place", "wx_show", "wx_unit", "wx_every", "look", "idle_photo_seconds", "keep_photo", "keep_photo_pick", "glass", "glass_icons",
    "moving_tiles", "dock", "lighter", "glass_amount", "clock_style", "digits", "now_playing", "keep_watching", "keep_watching_style", "spotify", "ambient_music", "sun_sync", "ambient_weather",
    "ambient_sun_grade", "nav_sound", "start_focus", "glass_focus", "video", "video_url", "scene_order", "scenes_off", "scene_seconds", "clock", "photos",
    "hidden_apps", "quick", "soundscape", "smart_idle", "input_tile", "shelf_follows_app", "widgets", "widgets_design", "widgets_base", "show_clock", "hi_res", "icon_set"];
  if (arg("reset")) {
    try { Object.keys(localStorage).forEach(function (k) { if (k.indexOf("mock:") === 0) localStorage.removeItem(k); }); } catch (e) {}
  }
  var store = {
    get: function (k) { try { return JSON.parse(localStorage.getItem("mock:" + k) || "null"); } catch (e) { return null; } },
    set: function (k, v) { try { localStorage.setItem("mock:" + k, JSON.stringify(v)); } catch (e) {} }
  };

  // ---------- the settings config.js would carry ----------
  var NAMES = ["Alex", "Sam", "Jordan", "Riley", "Casey", "Morgan", "Taylor", "Jamie"];
  var cfg = { weather: { lat: -33.8688, lon: 151.2093, place: "Sydney", timezone: "Australia/Sydney" },
    default_tv: "living-room", tvs: [{ id: "living-room", name: "Living room" }], home: {} };
  var n = arg("people");
  if (n !== null) {
    cfg.people = NAMES.slice(0, Math.max(0, Math.min(8, parseInt(n, 10) || 0))).map(function (name) {
      return { id: name.toLowerCase(), name: name };
    });
  }
  if (arg("quick") !== null) cfg.tvs[0].quick = arg("quick").split(",").filter(Boolean);
  if (arg("banners")) cfg.home.dock_banners = true;
  if (arg("kwstyle")) cfg.home.keep_watching_style = arg("kwstyle");   // home.keep_watching_style: card or poster (#192)
  if (arg("inputs")) {
    window.MOCK_INPUTS = [
      { id: "mock/hdmi1", label: "HDMI 1", type: "hdmi", devices: ["PlayStation 5"] },
      { id: "mock/hdmi2", label: "HDMI 2", type: "hdmi", devices: [] },
      { id: "mock/hdmi3", label: "HDMI 3 (eARC)", type: "hdmi", devices: ["Soundbar"] },
      { id: "mock/hdmi4", label: "HDMI 4", type: "hdmi", devices: ["Apple TV"] }
    ].slice(0, Math.max(1, Math.min(4, parseInt(arg("inputs"), 10) || 4)));
  }
  if (arg("picture")) cfg.tvs[0].picture_modes = ["Calibrated", "Dynamic"];
  if (arg("look")) cfg.home.look = arg("look");
  // the Loop look: what the bridge sends when make-loop.sh has not run, no variants and no blur copy (docs/LOOP.md),
  // and depth on (depth=0: off), with loop.json's meta: the page then stands the Night look's whole frame
  // cut-out, backgrounds/scene-night-fg.webp, over the backgrounds/scene-night.jpg stand-in, at the full
  // screen and with no motion, to check the layering and where the clock sits. That cut-out has no scrim
  // baked in, so it looks brighter than the TV's, whose make-loop.sh cut-out carries it
  if (arg("look") === "loop") {
    cfg.home.loop = { variants: [], blur: false, fg: arg("depth") !== "0",
      meta: { still: true, seconds: 34, fps: 30, zoom: 0, sway: 0, fg: { x: 0, y: 0, w: 1920, h: 1080 } } };
  }
  if (arg("idle")) cfg.home.idle_photo_seconds = arg("idle") === "off" ? 0 : Number(arg("idle"));
  if (arg("smartidle")) {
    cfg.home.smart_idle = { enabled: arg("smartidle") !== "off", home_idle_minutes: 15, home_action: "ambient_clock", paused_idle_minutes: 30, quiet_hours: { enabled: false, start: "23:00", end: "06:00", idle_minutes: 15 } };
  }
  if (arg("smartidle_sec")) window.MOCK_SMART_IDLE_MS = Math.max(1000, (parseInt(arg("smartidle_sec"), 10) || 5) * 1000);
  if (arg("soundscape")) cfg.home.soundscape = arg("soundscape");
  if (arg("clock")) cfg.home.clock = arg("clock");
  if (arg("lang")) cfg.home.language = arg("lang");
  if (arg("dock")) cfg.home.dock_size = parseInt(arg("dock"), 10);
  if (arg("scenes")) cfg.home.scenes = arg("scenes").split(",");
  if (arg("secs")) cfg.home.scene_seconds = parseInt(arg("secs"), 10);
  if (arg("sunsync")) cfg.home.sun_sync = arg("sunsync") === "1" || arg("sunsync") === "true";
  // zoom=1   home.scene_zoom
  if (arg("zoom")) cfg.home.scene_zoom = arg("zoom") === "1" || arg("zoom") === "true";
  if (arg("sunrotate")) cfg.home.sun_rotate_minutes = parseInt(arg("sunrotate"), 10);   // home.sun_rotate_minutes
  if (arg("datebars")) cfg.home.date_bars = arg("datebars") !== "off";   // home.date_bars
  if (arg("myscenes")) try { cfg.home.my_scenes = JSON.parse(arg("myscenes")); } catch (e) {}
  if (arg("iconset")) cfg.home.icon_set = arg("iconset");   // g24
  // greeting=1   home.greeting; styles=person1:gentle,person2:electric   home.person_styles
  if (arg("greeting")) cfg.home.greeting = true;
  if (arg("styles")) cfg.home.person_styles = arg("styles").split(",").reduce(function (o, kv) { var p = kv.split(":"); if (p[1]) o[p[0]] = p[1]; return o; }, {});
  if (arg("glass")) cfg.home.glass = arg("glass");
  if (arg("moving")) cfg.home.moving_tiles = arg("moving") !== "off";
  if (arg("dock")) cfg.home.dock = arg("dock");
  if (arg("lighter")) cfg.home.lighter = arg("lighter") !== "off";
  if (arg("showclock")) cfg.home.show_clock = arg("showclock") !== "off";   // home.show_clock
  if (arg("hires")) cfg.home.hi_res = arg("hires") === "always" ? "always" : arg("hires") === "off" ? false : true;   // home.hi_res
  if (arg("ambient")) cfg.home.ambient_music = arg("ambient") !== "off";   // the full screen music view (off unless set)
  if (arg("icons") === "glass") cfg.home.glass_icons = true;
  if (arg("gfocus")) cfg.home.glass_focus = arg("gfocus");   // glass: the focused app stays glass (#32)
  if (arg("amount")) cfg.home.glass_amount = parseInt(arg("amount"), 10);
  if (arg("clockstyle")) cfg.home.clock_style = arg("clockstyle");
  if (arg("digits")) cfg.home.digits = arg("digits");
  if (arg("wxfx")) cfg.home.ambient_weather = arg("wxfx") !== "off";
  if (arg("sungrade")) cfg.home.ambient_sun_grade = arg("sungrade") !== "off";
  if (arg("unit")) cfg.home.wx_unit = arg("unit");   // home.wx_unit: c or f (#56)
  if (arg("video")) cfg.home.video_url = arg("video");
  // ---------- kids mode, for ?kids= (bridge/kids.py makes the same shape; the PIN here is 1234) ----------
  var KIDS = null;
  if (arg("kids")) {
    var jwp = function (path) { return localArt(path, true) || "https://images.justwatch.com/poster/" + path; };
    var iview = { id: "abc-iview", name: "ABC iview", package: "au.net.abc.iview" };
    var shelf = arg("kids") === "empty" ? [] : [
      { id: "bluey", title: "Bluey", service: "abc-iview", app: iview, poster: jwp("185497966/s592/bluey-2018.jpg") },
      { id: "hey-duggee", title: "Hey Duggee", service: "abc-iview", app: iview, poster: jwp("346323994/s592/hey-duggee.jpg") },
      { id: "peppa-pig-1-3", title: "Peppa Pig", service: "abc-iview", season: 1, episode: 3, app: iview, poster: jwp("207234640/s592/peppa-pig.jpg") },
      { id: "octonauts", title: "Octonauts", service: "abc-iview", app: iview, poster: jwp("174932116/s592/the-octonauts.jpg") },
      { id: "puffin-rock", title: "Puffin Rock", service: "netflix", app: { id: "netflix", name: "Netflix", package: "com.netflix.ninja" }, poster: jwp("177142154/s592/puffin-rock.jpg") },
      { id: "sarah-duck", title: "Sarah & Duck", poster: jwp("116976329/s592/sarah-and-duck.jpg") }
    ];
    KIDS = { id: "ruby", name: "Ruby", colour: "#ff9f0a", shows: shelf, apps: ["au.net.abc.iview", "com.google.android.youtube.tv"],
      pin_salt: "0a1b2c3d4e5f6a7b8c9d0e1f", pin_rounds: 4000,
      pin_hash: "79a9e80ea8547f9bfa6fc47647eb62c9d5cd284c1454f717e5d0f4178ad75d72" };
    cfg.people = (cfg.people || [{ id: "person1", name: "Person 1" }, { id: "person2", name: "Person 2" }]).concat([
      { id: "ruby", name: "Ruby", colour: "#ff9f0a", kid: true, kids_mode: { shows: shelf, apps: KIDS.apps,
        pin_hash: KIDS.pin_hash, pin_salt: KIDS.pin_salt, pin_rounds: KIDS.pin_rounds } }]);
  }
  // ?cards=1: home.custom_cards with three sample cards (docs/TV-HOME.md, Custom cards); the third has a
  // javascript: link and a script in its title, which must show as plain text and open nothing
  if (arg("cards")) cfg.home.custom_cards = true;
  if (arg("place")) cfg.weather.place = arg("place");
  // ?nowx=1: no place set (a TV set up with just a phone): the home asks for a town, never a sample one
  if (arg("nowx")) cfg.weather = null;
  if (arg("design") === "local") {
    try { var dz = JSON.parse(localStorage.getItem("tvdesigner.design") || "null"); if (dz && typeof dz === "object") cfg.design = dz; } catch (e) {}
  }
  if (arg("follow")) cfg.home.shelf_follows_app = arg("follow") !== "off";   // home.shelf_follows_app
  if (arg("inputtile")) cfg.home.input_tile = arg("inputtile") !== "off";   // home.input_tile (#154)
  if (arg("ontv")) cfg.mode = "on-tv";   // ?ontv=1: served by the on-TV app (no computer behind it)
  if (arg("dockclassic")) cfg.home.dock_classic = arg("dockclassic") !== "0";   // home.dock_classic: 1 the old dock, 0 the new one
  // ?immich=1: COUCH_CONFIG.immich as the on-TV app's Immich.forPage() writes it (contract C4)
  var IMG = { hidden: [] };
  IMG.photos = ["11111111-1111-4111-8111-111111111111", "22222222-2222-4222-8222-222222222222",
    "33333333-3333-4333-8333-333333333333", "44444444-4444-4444-8444-444444444444"];
  IMG.meta = {
    "11111111-1111-4111-8111-111111111111": { city: "Copenhagen", country: "Denmark", date: "2023-07-14T16:32:10.000Z", tz: "Europe/Copenhagen",
      w: 4032, h: 3024, orientation: "1", make: "Apple", model: "iPhone 14 Pro", lens: "iPhone 14 Pro back triple camera 6.86mm f/1.78", album: "Summer" },
    // a portrait turned by its EXIF orientation 6: the app sends the size as shown
    "22222222-2222-4222-8222-222222222222": { country: "Italy", w: 3024, h: 4032, orientation: "6", make: "Canon", model: "Canon EOS R6" },
    "44444444-4444-4444-8444-444444444444": { date: "2021-12-24T19:05:00.000Z" }
  };
  // ?immich=pairs: seven photos for two photos side by side: five narrow ones (one turned by orientation 6, one by
  // 8, a square one), one wide one, one Immich gave no size for. Five narrow: two pairs and one left alone.
  if (arg("immich") === "pairs") {
    IMG.photos = ["aaaaaaaa-0000-4000-8000-000000000001", "aaaaaaaa-0000-4000-8000-000000000002", "aaaaaaaa-0000-4000-8000-000000000003",
      "aaaaaaaa-0000-4000-8000-000000000004", "aaaaaaaa-0000-4000-8000-000000000005", "bbbbbbbb-0000-4000-8000-000000000006",
      "cccccccc-0000-4000-8000-000000000007"];
    IMG.meta = {
      "aaaaaaaa-0000-4000-8000-000000000001": { city: "Copenhagen", country: "Denmark", date: "2023-07-14T16:32:10.000Z", tz: "Europe/Copenhagen",
        w: 3024, h: 4032, orientation: "6", make: "Apple", model: "iPhone 14 Pro", album: "Summer", by: "Sam Taylor" },
      "aaaaaaaa-0000-4000-8000-000000000002": { country: "Italy", date: "2022-05-02T10:00:00.000Z", w: 3000, h: 4000, orientation: "1", make: "Canon", model: "Canon EOS R6" },
      "aaaaaaaa-0000-4000-8000-000000000003": { city: "Aarhus", country: "Denmark", w: 2000, h: 2000 },
      "aaaaaaaa-0000-4000-8000-000000000004": { date: "2021-12-24T19:05:00.000Z", w: 3000, h: 4000, orientation: "8" },
      "aaaaaaaa-0000-4000-8000-000000000005": { city: "Oslo", country: "Norway", w: 1080, h: 1350 },
      "bbbbbbbb-0000-4000-8000-000000000006": { city: "Berlin", country: "Germany", w: 4000, h: 2250, orientation: "1" }
    };
    // ?pairsame=1: the narrow photos were all taken at the same place on the same day (one caption for a pair)
    if (arg("pairsame")) {
      var p1 = IMG.meta["aaaaaaaa-0000-4000-8000-000000000001"];
      ["2", "3", "4", "5"].forEach(function (k) {
        var m = IMG.meta["aaaaaaaa-0000-4000-8000-00000000000" + k];
        m.city = p1.city; m.country = p1.country; m.date = "2023-07-14T09:10:00.000Z"; m.tz = p1.tz;
      });
    }
  }
  IMG.sig = function () { var v = IMG.photos.filter(function (id) { return IMG.hidden.indexOf(id) < 0; }); return "sig-" + v.length + "-" + IMG.hidden.join(""); };
  if (arg("immich") && arg("ontv")) cfg.immich = { album: "Summer", photos: IMG.photos.slice(), sig: IMG.sig(), meta: IMG.meta };
  // ?immichguest=1 (with ontv=1): the page was opened while a guest (Guest, the first person) was on the couch, so
  // config.js has no album (Immich.forPage leaves it out for a guest) while the app itself has one (/api/immich)
  if (arg("immichguest") && arg("ontv")) {
    cfg.people = [{ id: "guest", name: "Guest", guest: true }, { id: "person2", name: "Person 2" }];
    IMG.server = true;
  }
  window.__mockImmich = IMG;
  window.COUCH_CONFIG = cfg;

  // ---------- the launcher's updater (Updater.kt), for ?update= ----------
  // Downloads in about three seconds, shows the installer's question for three more, then reports
  // it cancelled: a preview never installs anything.
  if (arg("update")) {
    var kind = arg("update");
    var up = { supported: true, current: "0.3", latest: kind === "latest" ? "0.3" : "0.4",
      title: kind === "latest" ? "" : "0.4: a pretend release for the preview", available: kind !== "latest",
      checked: Date.now() - 20 * 3600000, auto: kind !== "ask", answered: kind !== "ask", busy: "", progress: 0, error: "" };
    // ?update=ontv: the on-TV app from a phone, which cannot install an update itself (OnTvUpdate.kt):
    // it hands over the steps instead
    // ?update=ontv-self: the on-TV app with its own ADB link connected, which installs it by itself
    // (Update.kt); ?update=ontv-space: the same, but the TV is short of space, so the steps come back
    var self = kind === "ontv-self" || kind === "ontv-space";
    if (self) { up.self = true; up.can_install = true; up.manual = false; }
    if (kind === "ontv" || self) {
      up.self = true; up.help_url = "https://couchtv.joshuaseage.com/help/update-couch-tv/";
      if (!self) up.manual = true;
      up.code = "8180170";
      up.how = "Couch TV cannot install an update by itself on this TV right now. Put the new version on the same way as before, over this one. Your settings stay.";
      // the real app's eight steps (UpdateRules.kt), so a preview shows how long the page really is
      up.steps = [
        "Press Home, then open Downloader from your apps. Not there? Find Downloader by AFTVnews in the TV's app store and install it first.",
        "If Downloader opens on a news page, press Up again and again until the Downloader button at the top left turns light. Then press Right twice, to the # button, and press OK.",
        "Type 8180170 and press the tick (or Go). If the TV asks whether Downloader may install apps, allow it.",
        "Press Install, then Done. Your settings stay.",
        "If it says App not installed, the TV is usually short of space. In Downloader, open Files, delete the old couch-tv-ontv files, then type 8180170 again.",
        "Open Couch TV again from your apps.",
        "If the code gives the version you already have, type this address in the box instead: github.com/Seagey/couch-tv/releases/latest/download/couch-tv-ontv.apk",
        "Next time it is one button: open Couch TV, press Settings, Phone remote, then Set it up. After that, Home settings, Updates, Update to."];
    }
    var tell = function () { if (window.tv && window.tv.update) window.tv.update(JSON.parse(JSON.stringify(up))); };
    window.MOCK_UPDATER = {
      state: function () { return JSON.stringify(up); },
      check: function () {
        up.busy = "checking"; up.error = ""; tell();
        setTimeout(function () { up.busy = ""; up.checked = Date.now(); tell(); }, 900);
      },
      install: function () {
        if (kind === "allow") { up.error = "allow"; tell(); return; }
        up.busy = "downloading"; up.progress = 0; up.error = ""; tell();
        var timer = setInterval(function () {
          up.progress += 10;
          if (up.progress < 100) { tell(); return; }
          clearInterval(timer);
          up.busy = "installing"; tell();
          setTimeout(function () {
            up.busy = ""; up.progress = 0;
            if (kind === "ontv-space") { up.error = "space"; up.can_install = false; up.manual = true; }
            else if (kind === "ontv-self") { up.current = up.updated = up.latest; up.available = false; }   // the app would restart here
            else up.error = "cancelled";
            tell();
          }, 3000);
        }, 300);
      },
      auto: function (on) { up.auto = !!on; up.answered = true; tell(); }
    };
  }

  // ---------- Make Home open Couch TV (the on-TV app's HomeKey.kt), for ?homekey= ----------
  // ready: one press, downloads, installs, switches the watch on, done. steps: no link, the QR code.
  // done: already done. watch: the Home button version is on, its watch is off. fail: the watch never connects.
  if (arg("homekey")) {
    var hkKind = arg("homekey");
    var hks = { view: hkKind === "watch" || hkKind === "fail" ? "ready" : hkKind, phase: "", progress: 0, error: "",
      watch_apk: hkKind === "watch", help_url: "https://couchtv.joshuaseage.com/help/home-button/" };
    // fire: a Fire TV that blocks the link. otherkey, updbusy: a try that stopped, with its reason. slow: pm install still going
    if (hkKind === "fire") { hks.view = "steps"; hks.fire_tv = true; hks.fire_blocked = true; }
    if (hkKind === "otherkey" || hkKind === "updbusy" || hkKind === "slow") { hks.view = "ready"; hks.error = hkKind === "otherkey" ? "other_key" : hkKind === "slow" ? "slow" : "update_busy"; }
    var hkTell = function () { if (window.tv && window.tv.homekey) window.tv.homekey(JSON.parse(JSON.stringify(hks))); };
    window.MOCK_HOMEKEY = {
      state: function () { return JSON.stringify(hks); },
      start: function () {
        if (hks.view !== "ready") return;
        hks.error = ""; hks.view = "busy";
        var end = function () {
          hks.phase = "switching"; hks.progress = 0; hkTell();
          setTimeout(function () {
            hks.phase = "";
            if (hkKind === "fail") { hks.view = "ready"; hks.error = "not_bound"; }
            else { hks.view = "done"; hks.watch_apk = true; }
            hkTell();
          }, 1200);
        };
        if (hks.watch_apk) { end(); return; }
        hks.phase = "downloading"; hkTell();
        var timer = setInterval(function () {
          hks.progress += 20;
          if (hks.progress < 100) { hkTell(); return; }
          clearInterval(timer);
          hks.phase = "installing"; hkTell();
          setTimeout(end, 1200);   // the app would close and open again here
        }, 300);
      }
    };
  }

  // ---------- Remote buttons (family fork #9, the on-TV app's RemoteButtons.kt), for ?remotebuttons= ----------
  // chromecast | benq: the watch on, that remote connected (the next learn hears its YouTube or Prime Video button).
  // set: the Chromecast with YouTube already set to open the first app. nowatch: the watch off. phone: the phone version.
  // refused: the next learn hears Back. timeout: it hears nothing.
  if (arg("remotebuttons")) {
    var rbKind = arg("remotebuttons");
    var rbProfile = rbKind === "benq" ? "benq" : "chromecast";
    var rbYouTube = { id: "18d1:9450/190/0", remote: "18d1:9450", key: "KEYCODE_BUTTON_3", scan: 0, label: "YouTube" };
    var rbPrime = { id: "1d5a:c080/135/63", remote: "1d5a:c080", key: "KEYCODE_F5", scan: 63, label: "Prime Video" };
    var rbs = { watch_apk: rbKind !== "phone", watch: rbKind !== "nowatch" && rbKind !== "phone", learning: false, heard: "",
      learned: null, buttons: [], profile: rbProfile };
    if (rbKind === "set") rbs.buttons.push(Object.assign({ action: "app:" + ((window.MOCK_APPS || [])[0] || { package: "com.plexapp.android" }).package }, rbYouTube));
    var rbTell = function () { if (window.tv && window.tv.remotebuttons) window.tv.remotebuttons(); };
    var rbTimer = null;
    window.MOCK_REMOTEBUTTONS = {
      state: function () { return JSON.stringify(rbs); },
      learn: function () {
        rbs.learning = true; rbs.heard = ""; rbs.learned = null; rbTell();
        clearTimeout(rbTimer);
        rbTimer = setTimeout(function () {
          rbs.learning = false;
          if (rbKind === "refused") rbs.heard = "refused";
          else if (rbKind === "timeout") rbs.heard = "timeout";
          else {
            var b = Object.assign({}, rbProfile === "benq" ? rbPrime : rbYouTube);
            var had = rbs.buttons.filter(function (x) { return x.id === b.id; })[0];
            b.action = had ? had.action : "default";
            rbs.heard = "learned"; rbs.learned = b;
          }
          rbTell();
        }, 900);
      },
      stop: function () { clearTimeout(rbTimer); rbs.learning = false; rbTell(); },
      set: function (id, action) {
        var b = rbs.buttons.filter(function (x) { return x.id === id; })[0] || (rbs.learned && rbs.learned.id === id ? rbs.learned : null);
        if (!b) return false;
        rbs.buttons = rbs.buttons.filter(function (x) { return x.id !== id; });
        if (action && action !== "default") rbs.buttons.push(Object.assign({}, b, { action: action }));
        rbTell();
        return true;
      },
      clear: function () { rbs.buttons = []; rbTell(); }
    };
  }

  // ---------- Google home off (family fork #2, the on-TV app's GoogleHome.kt), for ?googlehome=ready|off|fail ----------
  if (arg("googlehome")) {
    var ghKind = arg("googlehome");
    var ghs = { view: ghKind === "fail" ? "ready" : ghKind, phase: "", error: "" };
    var ghTell = function () { if (window.tv && window.tv.googlehome) window.tv.googlehome(); };
    var ghRun = function (phase, next) {
      ghs.error = ""; ghs.view = "busy"; ghs.phase = phase; ghTell();
      setTimeout(function () {
        ghs.phase = "";
        if (ghKind === "fail") { ghs.view = phase === "off" ? "ready" : "off"; ghs.error = phase === "off" ? "off_failed" : "on_failed"; }
        else ghs.view = next;
        ghTell();
      }, 1200);
    };
    window.MOCK_GOOGLEHOME = {
      state: function () { return JSON.stringify(ghs); },
      off: function () { if (ghs.view === "ready") ghRun("off", "off"); },
      on: function () { if (ghs.view === "off") ghRun("on", "ready"); }
    };
  }

  // ---------- the TV's apps ----------
  var apps = [
    ["com.google.android.youtube.tv", "YouTube", "#f2f2f2"], ["com.netflix.ninja", "Netflix", "#ffffff"],
    ["au.net.abc.iview", "ABC iview", "#2bbfb6"], ["com.disney.disneyplus", "Disney+", "#0b3f4f"],
    ["au.com.stan.and", "Stan", "#0b6cf2"], ["au.com.streamotion.ares.tv", "Binge", "#3a1d8c"],
    ["com.amazon.amazonvideo.livingroom", "Prime Video", "#0f2a3d"], ["com.sbs.ondemand.tv", "SBS On Demand", "#111111"],
    ["com.apple.atve.androidtv.appletv", "Apple TV", "#111111"], ["com.cbs.ca", "Paramount+", "#0a3b9c"],
    ["au.com.ninenow.ctv", "9Now", "#0c7fb0"], ["com.swm.live", "7plus", "#b8102a"],
    ["au.com.tenplay", "10", "#111111"], ["au.com.kayosports.tv", "Kayo", "#0c0c0c"],
    ["au.com.foxtel.atv", "Foxtel", "#1b1b1b"], ["com.wbd.stream", "HBO Max", "#1c1c6b"],
    ["com.spotify.tv.android", "Spotify", "#121212"], ["com.google.android.youtube.tvmusic", "YouTube Music", "#141414"],
    ["tv.twitch.android.app", "Twitch", "#4b2a8c"], ["com.mediatek.wwtv.tvcenter", "Live TV", "#2a2a30"],
    ["com.android.vending", "App Store", "#2a2a30"], ["com.android.tv.settings", "Settings", "#2a2a30"]
  ];
  var fresh = ["com.plexapp.android", "Plex", "#1f1f1f"];
  if (arg("newapp")) {
    // this TV last listed its apps before Plex was installed
    if (!store.get("tvhome.apps.seen")) store.set("tvhome.apps.seen", apps.map(function (a) { return a[0]; }));
    apps.splice(apps.length - 2, 0, fresh);
  }
  var LOGOS = ["au.com.foxtel.atv", "au.com.kayosports.tv", "au.com.ninenow.ctv", "au.com.stan.and",
    "au.com.streamotion.ares.tv", "au.com.tenplay", "au.net.abc.iview", "com.amazon.amazonvideo.livingroom",
    "com.apple.atve.androidtv.appletv", "com.cbs.ca", "com.disney.disneyplus", "com.google.android.youtube.tv",
    "com.netflix.ninja", "com.sbs.ondemand.tv", "com.spotify.tv.android", "com.swm.live", "com.wbd.stream",
    "tv.twitch.android.app"];
  window.MOCK_ICON = function (pkg) {
    return LOGOS.indexOf(pkg) >= 0 ? "../../remote/src/app-logos/" + pkg + ".png" : null;
  };
  window.MOCK_APPS = apps.map(function (a) { return { kind: "app", name: a[1], package: a[0], colour: a[2] }; });

  // ---------- a pretend Home Assistant (smart home, smarthome.js) ----------
  // Stands in for the launcher's window.TVHA. Made up rooms and scenes, nothing real is switched.
  var ha = arg("ha");
  if (ha) {
    var rooms = [
      { entity: "climate.living_room", name: "Living room", state: "cool", action: "cooling", current: 24.5, target: 22,
        min: 16, max: 30, step: 0.5, modes: ["off", "cool", "heat", "dry", "fan_only", "auto"], fan_modes: ["low", "medium", "high", "auto"], fan: "auto" },
      { entity: "climate.bedroom", name: "Bedroom", state: "off", action: "off", current: 19, target: 21,
        min: 16, max: 30, step: 0.5, modes: ["off", "cool", "heat", "auto"] }
    ];
    if (ha === "scenes") rooms = [];
    // the last two open the house: the TV never lists them (smarthome.js houseSafe)
    var scenes = [{ entity: "scene.movie_night", name: "Movie night" }, { entity: "scene.lights_off", name: "Lights off" },
      { entity: "script.good_morning", name: "Good morning" }, { entity: "script.open_garage", name: "Open garage" }, { entity: "scene.disarm_alarm", name: "Disarm alarm" }];
    var reply = function (id, r) { setTimeout(function () { if (window.smartHome) window.smartHome.reply(id, r); }, 150); };
    var room = function (e) { return rooms.filter(function (r) { return r.entity === e; })[0]; };
    // the smart home widgets (HomeAssistant.kt widgets()): the same answers, made up. ?ha=1 has them all;
    // ?ha=scenes has none of them
    var W = ha === "scenes" ? null : {
      controls: [
        { entity: "light.lounge", name: "Lounge", ok: true, kind: "light", state: "on", on: true, level: 80 },
        { entity: "light.lamp", name: "Lamp", ok: true, kind: "light", state: "off", on: false },
        { entity: "fan.bedroom", name: "Ceiling fan", ok: true, kind: "fan", state: "on", on: true, level: 33 },
        { entity: "cover.blinds", name: "Blinds", ok: true, kind: "cover", state: "closed", on: false, level: 0 },
        { entity: "switch.heater", name: "Heater", ok: false, kind: "switch" },
        { entity: "cover.garage", name: "Garage", ok: true, kind: "cover", state: "closed", on: false, blocked: true },
        // a garage door Home Assistant calls one, with a name that does not say so: "blocked" when read
        { entity: "cover.big_roller", name: "Big roller", ok: true, kind: "cover", state: "closed", on: false, blocked: true }],
      cameras: [{ entity: "camera.backyard", name: "Backyard" }, { entity: "camera.driveway", name: "Driveway" }],
      sensors: [{ entity: "sensor.pool", name: "Pool", ok: true, value: "26.4", num: 26.4, unit: "°C", cls: "temperature" },
        { entity: "sensor.rain_today", name: "Rain gauge", ok: true, value: "12", num: 12, unit: "mm" }],
      speakers: [{ entity: "media_player.kitchen", name: "Kitchen", ok: true, state: "playing", volume: 35, can_volume: true, can_pause: true, title: "Low Tide", artist: "Saltwater Radio" },
        { entity: "media_player.deck", name: "Deck", ok: true, state: "idle", volume: 20, can_volume: true, can_pause: true }],
      bellAt: Date.now() - 2 * 3600000
    };
    var names = function (l) { return l.map(function (x) { return { entity: x.entity, name: x.name }; }); };
    function mockStill(entity) {
      // a made up picture drawn here (never a real camera): sky and a moving bar, so a new still shows
      var c = document.createElement("canvas"); c.width = 320; c.height = 180;
      var g = c.getContext && c.getContext("2d");
      if (!g) return null;
      g.fillStyle = entity === "doorbell" ? "#4b5563" : "#2f5d50"; g.fillRect(0, 0, 320, 180);
      g.fillStyle = "#cfe3ff"; g.fillRect(0, 0, 320, 70);
      g.fillStyle = "#f2c14e"; g.fillRect((Date.now() / 40) % 320, 110, 40, 40);
      return c.toDataURL("image/jpeg", 0.7);
    }
    window.TVHA = {
      info: function () {
        var o = { climate: rooms.map(function (r) { return { entity: r.entity, name: r.name }; }), scenes: scenes, doorbell: true };
        if (W) { o.controls = names(W.controls); o.cameras = W.cameras; o.sensors = names(W.sensors); o.speakers = names(W.speakers); o.energy = true; o.doorbell_camera = true; }
        return JSON.stringify(o);
      },
      request: function (id, action, entity, value) {
        if (ha === "down") return reply(id, action === "climate"
          ? { ok: true, rooms: rooms.map(function (r) { return { entity: r.entity, name: r.name, ok: false }; }) }
          : { ok: false, error: "failed" });
        if (W) {
          var ctl = W.controls.filter(function (c) { return c.entity === entity; })[0], sp = W.speakers.filter(function (c) { return c.entity === entity; })[0];
          if (action === "controls") return reply(id, { ok: true, controls: JSON.parse(JSON.stringify(W.controls)) });
          if (action === "set") {
            if (!ctl || !ctl.ok || ctl.blocked) return reply(id, { ok: false, error: "refused" });
            ctl.on = value === "on" || value === "open"; ctl.state = ctl.kind === "cover" ? (ctl.on ? "open" : "closed") : ctl.on ? "on" : "off";
            window.MOCK_HA_LAST = action + " " + entity + " " + value;
            return reply(id, { ok: true });
          }
          if (action === "sensors") return reply(id, { ok: true, sensors: W.sensors });
          if (action === "history") return reply(id, { ok: true, start: Date.now() - 23 * 3600000, points: Array.apply(null, Array(24)).map(function (x, i) { return i < 3 ? null : Math.round((24 + 3 * Math.sin(i / 3.5)) * 10) / 10; }) });
          if (action === "energy") return reply(id, { ok: true, name: "Solar", start: Date.now() - 14 * 3600000, total: 18.4, battery: 86, power: 2.4, power_unit: "kW",
            hours: [0, 0, 0, 0, 0, 0, 0.2, 0.9, 1.8, 2.6, 3.1, 3.2, 2.9, 2.2, 1.5].concat([null, null, null, null, null, null, null, null, null]) });
          if (action === "speakers") return reply(id, { ok: true, speakers: JSON.parse(JSON.stringify(W.speakers)) });
          if (action === "volume" && sp) { sp.volume = Math.max(0, Math.min(100, parseInt(value, 10) || 0)); window.MOCK_HA_LAST = "volume " + entity + " " + sp.volume; return reply(id, { ok: true }); }
          if (action === "playpause" && sp) { sp.state = sp.state === "playing" ? "paused" : "playing"; window.MOCK_HA_LAST = "playpause " + entity; return reply(id, { ok: true }); }
          if (action === "bell") return reply(id, { ok: true, name: "Front door", at: W.bellAt, ringing: false, camera: true, kept: false });
          if (action === "ringstill") return reply(id, { ok: false, error: "none" });
          if (action === "still" && (entity === "doorbell" || W.cameras.some(function (c) { return c.entity === entity; }))) { var src = mockStill(entity); return reply(id, src ? { ok: true, src: src } : { ok: false, error: "failed" }); }
        }
        var r = room(entity);
        if (action === "climate") return reply(id, { ok: true, rooms: rooms.map(function (x) { return Object.assign({ ok: true }, x); }) });
        if (action === "temp" && r) { r.target = Math.max(r.min, Math.min(r.max, parseFloat(value))); return reply(id, { ok: true }); }
        if (action === "mode" && r && r.modes.indexOf(value) >= 0) { r.state = value; r.action = value === "heat" ? "heating" : value === "cool" ? "cooling" : "idle"; return reply(id, { ok: true }); }
        if (action === "fan" && r && (r.fan_modes || []).indexOf(value) >= 0) { r.fan = value; return reply(id, { ok: true }); }
        if ((action === "on" || action === "off") && r) { r.state = action === "off" ? "off" : "cool"; r.action = action === "off" ? "off" : "cooling"; return reply(id, { ok: true }); }
        if (action === "scene" && scenes.some(function (x) { return x.entity === entity; })) return reply(id, { ok: true });
        reply(id, { ok: false, error: "refused" });
      }
    };
  }
  // ?hasetup=1: a launcher with nothing set up yet, for Home settings, Smart home (HomeAssistant.kt
  // setupCheck, setupSave, setupForget). The token "test-token-for-the-preview-only" is the right one.
  if (arg("hasetup")) {
    var kept = null, fromAcct = false, haStats = { saves: 0, forgotten: 0 };
    // the pretend launcher keeps its state in page storage, so a restart of the page keeps it (tests: ?haown=1 starts with a set up made by hand)
    try { var hs = JSON.parse(localStorage.getItem("mock:ha.state") || "null"); if (hs) { kept = hs.kept; fromAcct = !!hs.fromAcct; haStats = hs.stats || haStats; } } catch (e) {}
    if (arg("haown") && !kept) { kept = { scenes: [{ entity: "scene.movie_night", name: "Movie night" }] }; fromAcct = false; }
    var persist = function () { try { localStorage.setItem("mock:ha.state", JSON.stringify({ kept: kept, fromAcct: fromAcct, stats: haStats })); } catch (e) {} window.MOCK_HA_STATS = haStats; };
    persist();
    var sreply = function (id, r) { setTimeout(function () { if (window.smartHome) window.smartHome.setupReply(id, r); }, 120); };
    var ENTS = [{ entity: "climate.lounge", name: "Lounge aircon" }, { entity: "scene.movie_night", name: "Movie night" },
      { entity: "light.lounge", name: "Lounge lamp" }, { entity: "cover.blinds", name: "Blinds" }, { entity: "camera.front", name: "Front door" },
      { entity: "sensor.pool", name: "Pool", unit: "°C", cls: "temperature" }, { entity: "sensor.solar_today", name: "Solar today", unit: "kWh", cls: "energy" },
      { entity: "media_player.kitchen", name: "Kitchen speaker" }, { entity: "event.front_door_ding", name: "Front door ding" }];
    window.TVHA = {
      info: function () {
        if (!kept) return "{}";
        var nm = function (l) { return (l || []).map(function (x) { return { entity: x.entity, name: x.name || x.entity }; }); };
        return JSON.stringify({ climate: nm(kept.climate), scenes: nm(kept.scenes), controls: nm(kept.controls), cameras: nm(kept.cameras), sensors: nm(kept.sensors), speakers: nm(kept.speakers), energy: !!kept.energy, doorbell: !!kept.doorbell });
      },
      request: function (id) { setTimeout(function () { if (window.smartHome) window.smartHome.reply(id, { ok: false, error: "failed" }); }, 100); },
      setupStatus: function () { return JSON.stringify(kept ? { set: true, host: "homeassistant.local", made_on_tv: !fromAcct, from_account: fromAcct } : { set: false }); },
      setupCheck: function (id, url, token) {
        if (!/^https?:\/\/[a-z0-9.-]+(:\d+)?\/?$/i.test(url)) return sreply(id, { ok: false, error: "address" });
        if (token !== "test-token-for-the-preview-only" && !(token === "" && kept)) return sreply(id, { ok: false, error: "token" });
        sreply(id, { ok: true, entities: ENTS });
      },
      setupSave: function (id, picks) { kept = JSON.parse(picks); fromAcct = false; window.MOCK_HA_SAVED = kept; persist(); sreply(id, { ok: true }); },
      setupForget: function (id) { kept = null; fromAcct = false; persist(); sreply(id, { ok: true }); },
      // the account's own (HaPage.kt setupSaveFromAccount): only when nothing is set up or it came from the account; the ticks kept stay
      setupSaveFromAccount: function (id, picks) {
        if (kept && !fromAcct) return sreply(id, { ok: false, error: "own" });
        var add = JSON.parse(picks), old = kept || {};
        Object.keys(add).forEach(function (g) { var have = (old[g] || []).map(function (x) { return x.entity; }); old[g] = (old[g] || []).concat((add[g] || []).filter(function (x) { return have.indexOf(x.entity) < 0; })); });
        kept = old; fromAcct = true; window.MOCK_HA_SAVED = kept; haStats.saves++; persist(); sreply(id, { ok: true });
      },
      setupForgetFromAccount: function (id) { if (kept && fromAcct) { kept = null; fromAcct = false; haStats.forgotten++; persist(); return sreply(id, { ok: true }); } sreply(id, { ok: false }); }
    };
    // test helper: a set up made on this TV itself (by hand), with these ticks
    window.MOCK_HA_OWN = function (ticks) { kept = ticks || {}; fromAcct = false; };
    // ?hasetup=phone: the launcher with its phone set up (HaPage.kt phone(), HaPhone.kt): the QR address,
    // and MOCK_HA_PHONE_SIGN_IN() plays a phone that signed in and saved the lamp
    if (arg("hasetup") === "phone") {
      var seen = false, again = false;
      window.TVHA.phone = function (id) {
        sreply(id, { ok: true, url: "http://192.168.1.50:5401/ha/?k=preview-key-only", seen: seen, set: !!kept, host: kept ? "homeassistant.local" : "", count: kept ? 1 : 0, signin_again: again });
      };
      window.MOCK_HA_PHONE_SIGN_IN = function () { seen = true; again = false; kept = { controls: [{ entity: "light.lounge", name: "Lounge lamp" }] }; if (window.smartHome) window.smartHome.phoneChanged(); };
      // MOCK_HA_SIGNED_OUT(): Home Assistant refused the TV's refresh token (HomeAssistant.kt signin_again)
      window.MOCK_HA_SIGNED_OUT = function () { again = true; };
    }
  }

  // ---------- a pretend Matter controller (matter.js, the Matter contract's /api/matter/*) ----------
  // ?matter=1: a light, a plug, a fan, a blind, a thermostat and two sensors already shared, plus a lock
  // and a garage door the page must never show. The code 34970112332 (the test code of Matter's
  // example light) adds one more light; any other right code answers "expired". ?matter=empty: nothing
  // shared yet. ?matter=down: the controller does not answer.
  var mt = arg("matter");
  if (mt) {
    var MD = mt === "empty" ? [] : [
      { id: "matter:1:1", name: "Lounge lamp", domain: "light", state: "on", attributes: { brightness: 204 } },
      { id: "matter:2:1", name: "Heater plug", domain: "switch", state: "off", attributes: {} },
      { id: "matter:3:1", name: "Ceiling fan", domain: "fan", state: "on", attributes: { percentage: 50 } },
      { id: "matter:4:1", name: "Study blind", domain: "cover", state: "closed", attributes: { current_position: 0 } },
      { id: "matter:5:1", name: "Hallway", domain: "climate", state: "heat", attributes: { current_temperature: 18.5, temperature: 21, min_temp: 7, max_temp: 30, target_temp_step: 0.5, hvac_modes: ["off", "heat", "cool", "auto"], hvac_action: "heating" } },
      { id: "matter:6:1", name: "Nursery temperature", domain: "sensor", state: "22.4", attributes: { unit_of_measurement: "°C", device_class: "temperature" } },
      { id: "matter:6:2", name: "Nursery humidity", domain: "sensor", state: "48", attributes: { unit_of_measurement: "%", device_class: "humidity" } },
      { id: "matter:7:1", name: "Front door lock", domain: "lock", state: "locked", attributes: {} },
      { id: "matter:8:1", name: "Garage", domain: "cover", state: "closed", attributes: { device_class: "garage" } }
    ];
    window.MOCK_MATTER_LOG = [];
    window.MOCK_MATTER = function (method, path, body) {
      window.MOCK_MATTER_LOG.push(method + " " + path + (body ? " " + JSON.stringify(body) : ""));
      var dev = function (id) { return MD.filter(function (d) { return d.id === id; })[0]; };
      return new Promise(function (resolve, reject) {
        setTimeout(function () {
          if (mt === "down") return reject(new Error("bridge_down"));
          // ?matter=nodeold: the home computer's Node.js is too old (bridge/matter.py's reason key); ?matter=androidold: an Android 6 TV (the on-TV app's reason key)
          if (path.indexOf("/api/matter/devices") === 0) return resolve(mt === "nodeold" || mt === "androidold" ? { ok: true, devices: [], ready: false, reason: mt === "nodeold" ? "node_old" : "android_old", note: "Node.js 18 or newer is needed (found 16)." } : { devices: JSON.parse(JSON.stringify(MD)), ready: true });
          if (path === "/api/matter/commission") {
            var code = String(body && body.code || "");
            if (code === "34970112332" || /^MT:/.test(code)) {
              var node = 20 + MD.length;
              MD.push({ id: "matter:" + node + ":1", name: "Matter light", domain: "light", state: "off", attributes: {} });
              return resolve({ ok: true, device_ids: ["matter:" + node + ":1"] });
            }
            // 20000000000: a lock shared by mistake (the bridge's answer, 400 not_allowed)
            return reject(new Error(code === "20000000000" ? "not_allowed" : "expired"));
          }
          var d = dev(body && body.id);
          if (!d) return reject(new Error("refused"));
          if (path === "/api/matter/remove") { MD.splice(MD.indexOf(d), 1); return resolve({ ok: true }); }
          if (path === "/api/matter/rename") { d.name = String(body.name); return resolve({ ok: true }); }
          if (path === "/api/matter/command") {
            var a = body.action, v = body.value;
            if (a === "on" || a === "off") d.state = d.domain === "climate" && a === "on" ? "heat" : a;
            else if (a === "toggle") d.state = d.state === "on" ? "off" : "on";
            else if (a === "position") { d.attributes.current_position = v; d.state = v > 0 ? "open" : "closed"; }
            else if (a === "target") d.attributes.temperature = v;
            else if (a === "mode") d.state = v;
            else return reject(new Error("refused"));
            return resolve({ ok: true, state: d.state });
          }
          reject(new Error("refused"));
        }, 80);
      });
    };
    if (window.CouchMatter) window.CouchMatter.use(window.MOCK_MATTER);
  }

  // ---------- a pretend bridge ----------
  var jw = function (p) { return localArt(p) || "https://images.justwatch.com/" + p + ".webp"; };
  var app = function (id, name, pkg) { return { id: id, name: name, package: pkg }; };
  var shows = [
    { id: "m2", title: "The Bear", season: 3, episode: 2, app: app("disney-plus", "Disney+", "com.disney.disneyplus"), backdrop: jw("backdrop/346664278/s1440/the-bear-2022"), progress: 0.7 },
    { id: "m3", title: "Colin from Accounts", season: 2, episode: 6, app: app("binge", "Binge", "au.com.streamotion.ares.tv"), backdrop: jw("backdrop/320179990/s1440/colin-from-accounts"), progress: 0.15 },
    { id: "m4", title: "Fisk", season: 3, episode: 1, app: app("abc-iview", "ABC iview", "au.net.abc.iview"), backdrop: jw("backdrop/301043232/s1440/fisk"), progress: 0.55 },
    { id: "m5", title: "Slow Horses", season: 4, episode: 3, app: app("apple-tv", "Apple TV", "com.apple.atve.androidtv.appletv"), backdrop: jw("backdrop/272750278/s1440/slow-horses"), progress: 0.3 }
  ];
  // ?plex=1 with ?ontv=1: the on-TV app's own Plex list for Person 1 (contract C2), pictures through
  // http://tvos.invalid/plex/<id> as the app serves them (here they do not come: the card shows its title)
  var PLEX_CAP = { native_launch: true, item_deeplink: false, verified_handoff: false };
  var plexApp = app("plex", "Plex", "com.plexapp.android");
  var plexItems = [
    { id: "plex:abc123:101", source: "plex", plex_user: "Sam", kind: "continue", media_type: "movie", title: "Paddington 2", year: 2017,
      progress: 0.42, remaining_ms: 3720000, duration_ms: 6240000, app: plexApp, poster: "http://tvos.invalid/plex/p101", backdrop: "http://tvos.invalid/plex/b101", capability: PLEX_CAP },
    { id: "plex:abc123:202", source: "plex", plex_user: "Sam", kind: "next", media_type: "episode", title: "Bluey", season: 3, episode: 12, episode_title: "Dad Baby",
      progress: null, remaining_ms: null, duration_ms: 420000, app: plexApp, poster: null, backdrop: null, capability: PLEX_CAP }
  ];
  var PLEX = null;
  function plexMock() {
    if (PLEX || !arg("plex") || !arg("ontv")) return PLEX;
    var st = arg("plex") === "relink" ? "relink" : arg("plex") === "offline" ? "offline" : "ok";
    PLEX = { person1: { linked: true, user: "Sam", server: "Home server", status: st }, person2: { linked: false, user: null, server: null, status: "none" } };
    return PLEX;
  }
  var screens = [{ id: "desktop", name: "Desktop", kind: "moonlight", ready: true, note: "" }];
  var people = function () {
    return store.get("api.people") || cfg.people || [{ id: "person1", name: "Person 1" }, { id: "person2", name: "Person 2" }];
  };

  var sleepEnds = /[?&]sleep\b/.test(q) ? new Date(Date.now() + 42 * 60000).toISOString() : null;
  var picture = "calibrated";
  // pretend songs for ?music= (made up, with the scenes as covers)
  var SONGS = [["Golden Hour Drive", "The Weekend Shifts", "scene-golden"], ["Low Tide", "Saltwater Radio", "scene-water"],
               ["Fog Lights", "Northern Rivers Club", "scene-fog"]];
  var songAt = 0, songPlaying = arg("music") !== "paused";
  function mockSong() {
    var x = SONGS[songAt];
    return { title: x[0], artist: x[1], album: null, state: songPlaying ? "playing" : "paused",
             app: { id: "spotify", name: "Spotify", package: "com.spotify.tv.android" },
             art: arg("music") === "noart" ? null : "backgrounds/" + x[2] + ".jpg",
             position: 45, duration: 210 };
  }
  window.MOCK_API = function (method, path, body) {
    var empty = /[?&]empty\b/.test(q), down = /[?&]down\b/.test(q);
    return new Promise(function (resolve, reject) {
      setTimeout(function () {
        if (down) return reject(new Error("The computer isn't answering."));
        // ?ontv=1: Home settings' Change this on your phone QR (the on-TV app's /api/phone-link)
        // ?phonepage=bridge: the home computer serves the page (bridge/phonepage.py); bridge2: for its
        // second TV (?tv=); anything else that is not the on-TV app: an older computer with no such page
        if (path.indexOf("/api/phone-link") === 0 && arg("phonepage") === "bridge") return resolve({ ok: true, url: "http://my-computer.local:5400/setup#pin=482913", pin_expires_in: 170 });
        if (path.indexOf("/api/phone-link") === 0 && arg("phonepage") === "bridge2") return resolve({ ok: true, url: "http://my-computer.local:5400/setup?tv=bedroom#pin=482913", pin_expires_in: 170 });
        if (path.indexOf("/api/phone-link") === 0) {
          if (cfg.mode !== "on-tv") return reject(new Error("no such endpoint"));
          // the tests change the code (mock:phonePin) or make the call fail (mock:phoneLinkFail)
          var mp = null, mf = null; try { mp = localStorage.getItem("mock:phonePin"); mf = localStorage.getItem("mock:phoneLinkFail"); } catch (e) {}
          if (mf) return reject(new Error("Too many wrong codes. Wait 10 min, then try again."));
          return resolve({ ok: true, url: "http://tv.example:5400/setup#pin=" + (/^\d{6}$/.test(mp || "") ? mp : "482913"), pin_expires_in: 170, phones: 1 });
        }
        // Now playing (#31): ?music=1, a song that previous and next step through, play and pause toggle
        if (path.indexOf("/api/weather") === 0 && arg("wx")) {
          var wp = arg("wx").split(",");
          // with a pretend forecast too, for the widgets (hourly, the week, rain soon, UV)
          var t0 = parseInt(wp[0], 10) || 22, c0 = parseInt(wp[1], 10) || 0, nw = new Date(), iso = function (d) { return d.getFullYear() + "-" + ("0" + (d.getMonth() + 1)).slice(-2) + "-" + ("0" + d.getDate()).slice(-2); };
          var hourly = [0, 1, 2, 3, 4, 5, 6, 7].map(function (i) { var d = new Date(nw.getTime() + i * 3600000); return { time: iso(d) + "T" + ("0" + d.getHours()).slice(-2) + ":00", temp: t0 + [0, 1, 2, 3, 3, 1, -1, -2][i], code: [c0, 0, 0, 2, 3, 61, 95, 80][i], uv: 6, pop: [0, 0, 5, 10, 20, 60, 80, 70][i] }; });
          var daily = [0, 1, 2, 3, 4, 5, 6].map(function (i) { var d = new Date(nw.getTime() + i * 86400000); return { date: iso(d), code: [c0, 95, 61, 2, 0, 0, 3][i], hi: t0 + [3, 1, -2, 0, 2, 4, 2][i], lo: t0 - [7, 6, 7, 8, 9, 7, 6][i], sunrise: iso(d) + "T04:41", sunset: iso(d) + "T18:22", uv: 11 }; });
          return resolve({ ok: true, temp: t0, code: c0, text: "", is_day: true, hourly: hourly, daily: daily, hi: daily[0].hi, lo: daily[0].lo, uv: 11, rain15: [0, 0, 0.1, 0.4, 1.2, 2.8, 3, 1, 0.4, 0, 0, 0] });
        }
        // the pool through the home computer (?pool=1: a pretend Connect 10; none: no approval code on this computer)
        if (path.indexOf("/api/pool") === 0) {
          if (!arg("pool")) return resolve({ ok: true, pool: { ok: false, error: "computer_key" } });
          var PL = window.__mockPool || (window.__mockPool = { ok: true, unit: "c", temp: 28, pump: { n: 1, name: "Filter Pump", mode: 1 }, heater: { n: 1, mode: 0, set: 29 }, light: { n: 1, name: "Pool lights", mode: 2, colour: "Blue" } });
          var pa = body && body.action;
          if (pa && pa.kind === "heater") PL.heater.mode = pa.value === 1 ? 1 : 0;
          if (pa && pa.kind === "light") PL.light.mode = pa.value | 0;
          if (pa && pa.kind === "pump") PL.pump.mode = (PL.pump.mode + 1) % 3;
          return resolve({ ok: true, pool: JSON.parse(JSON.stringify(PL)) });
        }
        // AirPlay speakers (?airplay=1: a pretend Mac with three speakers, the same as the bridge's FAKE_AIRPLAY; none: no AirPlay here)
        if (path.indexOf("/api/airplay") === 0) {
          if (!arg("airplay")) return resolve({ ok: true, airplay: { available: false, reason: "off" } });
          var AP = window.__mockAirplay || (window.__mockAirplay = { available: true, name: "Whole House", active: false, playing: false, spotify: false, selected: [], groups: [{ name: "Downstairs", speakers: ["Lounge", "Kitchen"] }],
            speakers: [{ name: "Lounge", available: true, selected: false, volume: 40 }, { name: "Kitchen", available: true, selected: false, volume: 30 }, { name: "Deck", available: false, selected: false, volume: 55 }] });
          var apPath = path.split("?")[0];
          if (apPath === "/api/airplay/play") {
            var want = (body && body.speakers) || [], got = AP.speakers.filter(function (x) { return x.available && want.indexOf(x.name) >= 0; });
            if (!got.length) return resolve({ ok: true, result: { ok: false, error: "speakers" }, airplay: AP });
            AP.selected = got.map(function (x) { return x.name; }); AP.active = AP.playing = true;
            AP.speakers.forEach(function (x) { x.selected = AP.selected.indexOf(x.name) >= 0; });
          } else if (apPath === "/api/airplay/stop") { AP.active = AP.playing = false; AP.speakers.forEach(function (x) { x.selected = false; }); }
          else if (apPath === "/api/airplay/volume") { AP.speakers.forEach(function (x) { if (body && x.name === body.name) x.volume = Math.max(0, Math.min(100, body.value | 0)); }); }
          return resolve({ ok: true, result: { ok: true }, airplay: JSON.parse(JSON.stringify(AP)) });
        }
        // Immich (?immich=1): its state, and Hide from this TV (a list here only)
        if (path.indexOf("/api/immich/hide") === 0) {
          if (body && body.id && IMG.hidden.indexOf(body.id) < 0) IMG.hidden.push(body.id);
          return resolve({ ok: true });
        }
        if (path.indexOf("/api/immich") === 0 && method === "GET" && path.split("?")[0] === "/api/immich") {
          if (!cfg.immich && !IMG.server) return resolve({ ok: true, immich: { signed_in: false, album: null, count: 0, sig: "" } });
          var vis = IMG.photos.filter(function (id) { return IMG.hidden.indexOf(id) < 0; });
          var chosen = IMG.chosen || [{ id: "a1", name: "Summer" }];
          return resolve({ ok: true, immich: { signed_in: true, user: "Sam", server: "https://photos.example",
            album: { id: chosen[0].id, name: chosen.map(function (x) { return x.name; }).join(", ") }, albums: chosen, count: vis.length, hidden: IMG.hidden.length, sig: IMG.sig(),
            offline: /[?&]imoffline/.test(q), cached: Math.min(vis.length, 40), cached_mb: 18, cache_mb: 300 } });
        }
        // the albums to tick (Home settings, Backgrounds, Choose albums), and the ones chosen (window.__imChose for the tests)
        if (path.indexOf("/api/immich/albums") === 0) return resolve({ ok: true, albums: [{ id: "a1", name: "Summer", count: 7 }, { id: "a2", name: "Winter", count: 12 }, { id: "a3", name: "Family", count: 40, shared: true }] });
        if (path.indexOf("/api/immich/album") === 0 && method === "POST") {
          var names = { a1: "Summer", a2: "Winter", a3: "Family" }, ids = (body && body.ids) || [body && body.id];
          window.__imChose = ids.slice();
          try { sessionStorage.setItem("mock:imChose", JSON.stringify(ids)); } catch (e) {}   // the home starts again after a choice
          IMG.chosen = ids.filter(function (x) { return names[x]; }).map(function (x) { return { id: x, name: names[x] }; });
          var visible = IMG.photos.filter(function (id) { return IMG.hidden.indexOf(id) < 0; });
          return resolve({ ok: true, immich: { signed_in: true, user: "Sam", album: { id: ids[0], name: IMG.chosen.map(function (x) { return x.name; }).join(", ") }, albums: IMG.chosen, count: visible.length, sig: IMG.sig() } });
        }
        // the photos the home shows next (the app fetches them ahead); window.__imAhead keeps the last list for the tests
        if (path.indexOf("/api/immich/ahead") === 0) { window.__imAhead = (body && body.ids) || []; return resolve({ ok: true }); }
        if (path.indexOf("/api/music") === 0) return resolve({ ok: true, music: arg("music") ? mockSong() : null });
        if (path.indexOf("/api/custom-cards") === 0) return resolve({ ok: true, cards: arg("cards") ? [
          { title: "Solar today", subtitle: "Roof panels", value: "18.4 kWh", app: "com.google.android.youtube.tv" },
          { title: "Bin night", subtitle: "Put out by 7 pm", value: "Recycling", url: "https://example.com/bins" },
          { title: "<b>not bold</b><script>alert(1)</script>", value: "Plain text", url: "javascript:alert(1)" }] : [] });
        if (path.indexOf("/api/key") === 0) {
          var k = body && body.key;
          if (k === "play_pause") songPlaying = !songPlaying;
          if (k === "next") songAt = (songAt + 1) % SONGS.length;
          if (k === "previous") songAt = (songAt + SONGS.length - 1) % SONGS.length;
          return resolve({ ok: true, key: k });
        }
        if (path.indexOf("/api/continue/open") === 0) return resolve({ ok: true, note: "" });
        // the on-TV app's Plex link per person (contract C3)
        if (path.indexOf("/api/plex") === 0 && plexMock()) {
          var pp = path.split("?")[0], pw = (body && body.who) || decodeURIComponent((path.match(/[?&]who=([^&]+)/) || [])[1] || "");
          if (pp === "/api/plex/link" && method === "POST") {
            window.__plexLink = "waiting"; window.__plexLinkWho = pw;
            return resolve({ ok: true, code: "K7QX", url: "https://plex.tv/link", expires_s: 900,
              qr_svg: '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 4 4"><rect width="2" height="2"/><rect x="2" y="2" width="2" height="2"/></svg>' });
          }
          if (pp === "/api/plex/link") {
            var ls = window.__plexLink || "waiting";
            if (ls === "linked" && PLEX[pw] && !PLEX[pw].linked) PLEX[pw] = { linked: true, user: "Alex", server: "Home server", status: "ok" };
            if (ls === "linked" && PLEX[pw]) PLEX[pw].status = "ok";
            return resolve({ ok: true, state: ls });
          }
          if (pp === "/api/plex/unlink") { PLEX[pw] = { linked: false, user: null, server: null, status: "none" }; return resolve({ ok: true }); }
          // Plex Home: Person 1's Plex Home has Sam (the admin, Person 1 themself), Teen (no PIN) and Kid (PIN 4071)
          var HOME_USERS = [{ id: 11, title: "Sam", admin: true, protected: true, managed: false, linked_to: "person1" },
            { id: 22, title: "Teen", admin: false, protected: false, managed: true }, { id: 33, title: "Kid", admin: false, protected: true, managed: true }];
          var plexNo = function (key) { var e = new Error(key); e.reply = { ok: false, error: key }; return reject(e); };
          if (pp === "/api/plex/home") {
            var hf = decodeURIComponent((path.match(/[?&]from=([^&]+)/) || [])[1] || "");
            if (!PLEX[hf] || !PLEX[hf].linked) return plexNo("from_none");
            return resolve({ ok: true, from: hf, users: HOME_USERS.map(function (u) {
              var o = Object.assign({}, u);
              Object.keys(PLEX).forEach(function (k) { if (PLEX[k].home_user_id === u.id) o.linked_to = k; });
              return o;
            }) });
          }
          if (pp === "/api/plex/home/use") {
            var hu = HOME_USERS.filter(function (u) { return u.id === (body && body.user_id); })[0];
            if (!hu) return plexNo("no_user");
            if (hu.protected && !(body && body.pin)) return plexNo("pin_required");
            if (hu.protected && body.pin !== "4071") return plexNo("pin");
            var taken = (hu.linked_to && hu.linked_to !== pw) || Object.keys(PLEX).some(function (k) { return k !== pw && PLEX[k].home_user_id === hu.id; });
            if (taken) return plexNo("taken");
            if (hu.admin && body.from === pw) { PLEX[pw] = { linked: true, user: hu.title, server: "Home server", status: "ok" }; return resolve({ ok: true, who: pw, user: hu.title, server: "Home server", profiles: JSON.parse(JSON.stringify(PLEX)) }); }
            PLEX[pw] = { linked: true, user: hu.title, server: "Home server", status: "ok", home: true, via: body.from, home_user_id: hu.id };
            return resolve({ ok: true, who: pw, user: hu.title, server: "Home server", profiles: JSON.parse(JSON.stringify(PLEX)) });
          }
          return resolve({ ok: true, profiles: JSON.parse(JSON.stringify(PLEX)) });
        }
        if (path.indexOf("/api/continue") === 0) {
          var w = (path.match(/who=([^&]+)/) || [])[1];
          var ids = people().map(function (p) { return p.id; }), at = ids.indexOf(w), count = Math.max(1, ids.length);
          var mine = empty ? [] : shows.filter(function (x, i) { return w === "both" || at < 0 || i % count === at || count > shows.length; });
          // ?keep=11: that many shows for everyone (made-up titles over the four pictures), to see the row slide
          var keepN = parseInt((q.match(/[?&]keep=(\d+)/) || [])[1], 10);
          if (keepN) mine = Array.apply(null, Array(keepN)).map(function (_, i) {
            var b = shows[i % shows.length];
            return { id: "k" + i, title: "Show " + (i + 1), season: 1, episode: i + 1, app: b.app, backdrop: b.backdrop };
          });
          // the videos next to the items, as GET /api/continue sends them (bridge/API.md): made-up titles, no picture
          var videos = empty ? [] : [
            { id: "v1", title: "How a Sydney ferry is built", kind: "video", app: app("youtube", "YouTube", "com.google.android.youtube.tv"), poster: null, backdrop: null, progress: null },
            { id: "v2", title: "Sourdough for beginners", kind: "video", app: app("youtube", "YouTube", "com.google.android.youtube.tv"), poster: null, backdrop: null, progress: null },
            // a live stream carries live: true (the Loop look's card says "YouTube · Live")
            { id: "v3", title: "Harbour webcam", kind: "video", live: true, app: app("youtube", "YouTube", "com.google.android.youtube.tv"), poster: null, backdrop: null, progress: null }
          ];
          // ?plex=1: Person 1's Plex cards first (none while their sign-in has ended), then their other apps
          var pm = plexMock(), pwho = w ? decodeURIComponent(w) : "";
          if (pm && pm[pwho] && pm[pwho].linked && pm[pwho].status !== "relink" && !empty) {
            mine = plexItems.map(function (x) { return Object.assign({}, x, { plex_user: pm[pwho].user || x.plex_user }); })
              .concat(mine.map(function (x) { return Object.assign({ source: "bridge" }, x); }));
          }
          // the on-TV app says whose list it is and its profile count (contract C1)
          if (cfg.mode === "on-tv") return resolve({ ok: true, items: mine, videos: videos, who: w ? decodeURIComponent(w) : null, gen: store.get("api.gen") || 0 });
          return resolve({ ok: true, items: mine, videos: videos });
        }
        if (path.indexOf("/api/people") === 0) {
          if (method === "POST") {
            var list = people();
            if (body.people) list = body.people;
            else if (body.order) {
              list = body.order.map(function (id) { return list.filter(function (p) { return p.id === id; })[0]; }).filter(Boolean)
                .concat(list.filter(function (p) { return body.order.indexOf(p.id) < 0; }));
            }
            store.set("api.people", list);
          }
          return resolve({ ok: true, people: people() });
        }
        if (path.indexOf("/api/app-order") === 0) {
          // the on-TV app keeps one dock per person ("who", contract C5); a bridge one per TV
          var ow = method === "POST" ? body && body.who : (path.match(/[?&]who=([^&]+)/) || [])[1];
          if (cfg.mode === "on-tv" && !ow) ow = store.get("api.who") || "";
          var okey = cfg.mode === "on-tv" && ow ? "api.order." + decodeURIComponent(ow) : "api.order";
          if (method === "POST") store.set(okey, { order: body.order, line: body.line });
          var o = store.get(okey) || (okey !== "api.order" ? store.get("api.order") : null);
          if (!o) return resolve({ ok: true, saved: false, line: 10, apps: [], dock_max: 10 });
          return resolve({ ok: true, saved: true, line: o.line, dock_max: 10,
            apps: o.order.map(function (p) { return { package: p, name: p }; }) });
        }
        if (path.indexOf("/api/who") === 0) {
          if (method === "POST") { if (body.who !== store.get("api.who")) store.set("api.gen", (store.get("api.gen") || 0) + 1); store.set("api.who", body.who); }
          if (cfg.mode === "on-tv") return resolve({ ok: true, who: store.get("api.who") || (KIDS ? "ruby" : null), gen: store.get("api.gen") || 0 });
          return resolve({ ok: true, who: store.get("api.who") || (KIDS ? "ruby" : null) });
        }
        if (path.indexOf("/api/kids") === 0) {
          var named = { "au.net.abc.iview": "ABC iview", "com.google.android.youtube.tv": "YouTube" };
          return resolve({ ok: true, kids: KIDS ? [{ id: KIDS.id, name: KIDS.name, shows: KIDS.shows, pin_hash: KIDS.pin_hash,
            pin_salt: KIDS.pin_salt, pin_rounds: KIDS.pin_rounds,
            apps: KIDS.apps.map(function (p) { return { package: p, name: named[p] }; }) }] : [] });
        }
        if (path.indexOf("/api/play") === 0) return resolve({ ok: true, note: body.title + " is playing." });
        if (path.indexOf("/api/settings") === 0) {
          if (method === "POST") {
            // as the on-TV app does (Server.kt): a TV that saves an older copy than the server's keeps the
            // server's town and photos, which the phone's Home settings page may have changed since
            var was = store.get("api.settings"), next = Object.assign({}, body.settings || {});
            // a computer at home (the bridge, server.py clean_settings) keeps only the keys it knows: a
            // preview drops the rest the same way, so a key the bridge would lose shows up here first
            if (!arg("ontv")) Object.keys(next).forEach(function (k) { if (BRIDGE_KEYS.indexOf(k) < 0) delete next[k]; });
            if (body.seen && was && was.updated && body.seen !== was.updated) ["place", "photos"].forEach(function (k) { if (was.settings && k in was.settings) next[k] = was.settings[k]; else delete next[k]; });
            store.set("api.settings", { settings: next, updated: new Date(Math.max(Date.now(), was && was.updated ? Date.parse(was.updated) + 1 : 0)).toISOString() });
          }
          var st = store.get("api.settings") || { settings: {}, updated: null };
          return resolve({ ok: true, settings: st.settings, updated: st.updated, mode: arg("phonepage") ? "bridge" : undefined });
        }
        if (path.indexOf("/api/sleep") === 0) {
          if (method === "POST") sleepEnds = body.minutes ? new Date(Date.now() + body.minutes * 60000).toISOString() : null;
          return resolve({ ok: true, ends: sleepEnds });
        }
        if (path.indexOf("/api/picture") === 0) {
          var has = arg("picture") || path.indexOf("tv=bedroom-tv") > 0 || (body && body.tv === "bedroom-tv");
          if (!has) return resolve({ ok: true, mode: null, supported: false, can_set: false });
          if (method === "POST") picture = body.mode === "toggle" ? (picture === "calibrated" ? "dynamic" : "calibrated") : body.mode;
          return resolve({ ok: true, mode: picture, supported: true, can_set: true,
            modes: [{ id: "calibrated", name: "Calibrated" }, { id: "dynamic", name: "Dynamic" }] });
        }
        if (path.indexOf("/api/bluetooth-audio") === 0) {
          return resolve({ ok: true, supported: true });
        }
        if (path.indexOf("/api/screens/open") === 0) return resolve({ ok: true, note: "" });
        if (path.indexOf("/api/screens") === 0) return resolve({ ok: true, screens: screens });
        resolve({ ok: true });
      }, 60);
    });
  };
})();
