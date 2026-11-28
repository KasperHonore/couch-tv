// The Plex card words and order on Keep watching (docs/SPEC-GAP-ANALYSIS.md 1.4, D11; contract C2), straight from
// tv-home/web/app.js: the time left, Next episode with no bar, Film, and Plex first with the person's other apps
// after it (Plex's own launch-history cards go once Plex has items). Also: the page never says the handoff is
// verified, and every Plex word goes through t().
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const assert = require('assert');

console.log('Running Plex cards tests...');
const app = fs.readFileSync(path.join(__dirname, '../tv-home/web/app.js'), 'utf8');
const from = app.indexOf('  var PLEX_PKG = ');
const to = app.indexOf('  // ---- Plex link state per person');
assert(from > 0 && to > from, 'the Plex card helpers are in app.js');
const i18n = fs.readFileSync(path.join(__dirname, '../tv-home/web/i18n.js'), 'utf8');
const box = { window: {}, navigator: { language: 'en' }, document: { documentElement: {} } };
vm.runInNewContext(i18n, box);
const I18N = box.window.I18N;
const ctx = { t: I18N.t, pkgOf: (it) => (it.app && it.app.package) || it.package || '', plexStale: () => false };
vm.runInNewContext(app.slice(from, to) + '\nthis.api = { plexLeft, plexBits, barOf, plexFirst, isPlex, plexCls };', ctx);
const P = ctx.api;

// the time left
assert.strictEqual(P.plexLeft(3720000), '1 h 2 min left');
assert.strictEqual(P.plexLeft(3600000), '1 h left');
assert.strictEqual(P.plexLeft(40 * 60000), '40 min left');
assert.strictEqual(P.plexLeft(20000), 'Almost done');

const plexApp = { id: 'plex', name: 'Plex', package: 'com.plexapp.android' };
const film = { id: 'plex:m:1', source: 'plex', kind: 'continue', media_type: 'movie', title: 'Paddington 2', progress: 0.4, remaining_ms: 3720000, app: plexApp };
const next = { id: 'plex:m:2', source: 'plex', kind: 'next', media_type: 'episode', title: 'Bluey', season: 3, episode: 12, episode_title: 'Dad Baby', progress: 0.3, remaining_ms: 400000, app: plexApp };
const ep = { id: 'plex:m:3', source: 'plex', kind: 'continue', media_type: 'episode', title: 'Bluey', season: 3, episode: 11, progress: 0.5, remaining_ms: null, app: plexApp };
assert.deepStrictEqual(Array.from(P.plexBits(film)), ['Film', '1 h 2 min left']);
assert.deepStrictEqual(Array.from(P.plexBits(next, ', ')), ['Next episode', 'S3, E12', 'Dad Baby'], 'a next episode: no time left');
assert.deepStrictEqual(Array.from(P.plexBits(ep)), ['S3 E11'], 'no remaining_ms: no time left');
assert.strictEqual(P.barOf(next), 0, 'a next episode has no bar, even with a progress');
assert.strictEqual(P.barOf(film), 0.4);
assert.strictEqual(P.barOf({ progress: null }), 0);
assert.strictEqual(P.barOf({ progress: 1.7 }), 1);
assert.strictEqual(P.plexCls(next), ' plex next');
assert.strictEqual(P.plexCls({ source: 'bridge' }), '');

// D11: Plex first, then the person's other apps; Plex's own history cards go once Plex has items
const netflix = { id: 'h1', source: 'bridge', title: 'Wednesday', app: { package: 'com.netflix.ninja' } };
const plexHist = { id: 'h2', source: 'bridge', title: 'Plex', app: plexApp };
assert.deepStrictEqual(P.plexFirst([netflix, plexHist, film, next]).map((x) => x.id), ['plex:m:1', 'plex:m:2', 'h1']);
assert.deepStrictEqual(P.plexFirst([netflix, plexHist]).map((x) => x.id), ['h1', 'h2'], 'no Plex items: the history stays as it is');
assert.deepStrictEqual(P.plexFirst([]).map((x) => x.id), []);

// Danish
I18N.set('da');
assert.strictEqual(P.plexLeft(3720000), '1 t 2 min tilbage');
assert.strictEqual(P.plexBits(next)[0], 'Næste afsnit');

// never "verified", and the Plex words through t()
const plexCode = app.slice(from, to) + app.slice(app.indexOf('  // ---- Plex: an honest handoff'), app.indexOf('  function answerAsk(yes)')) +
  app.slice(app.indexOf('  // ---- Plex: each person links'), app.indexOf('  function inboxRows()'));
assert(!/verified/i.test(Object.keys(I18N.strings.en).filter((k) => /^plex_/.test(k)).map((k) => I18N.strings.en[k]).join(' ')), 'no Plex word says verified');
assert(!/(label|sub|ti):\s*"[A-Z]/.test(plexCode), 'no English typed into the Plex rows');
assert(!/=>|\blet\b|\bconst\b|`/.test(plexCode), 'the Plex code is ES5');
console.log('Plex cards tests passed.');
