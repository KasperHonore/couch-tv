// Profile session isolation in what the home saves and reads back (tv-home/web/app.js; docs/SPEC-GAP-ANALYSIS.md
// 1.5), from the page's own code without a browser: the saved copy holds only the person watching's cards
// (with whose they are) and a yes or no for everyone else, never other people's cards; an answer for someone
// else, or asked for before the last switch, is dropped; the dock is kept per person on the on-TV app only.
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const assert = require('assert');

console.log('Running session cache tests...');
const source = fs.readFileSync(path.join(__dirname, '../tv-home/web/app.js'), 'utf8');
function part(from, to) {
  const a = source.indexOf(from), b = source.indexOf(to, a);
  assert(a >= 0 && b > a, 'app.js has ' + from.trim());
  return source.slice(a, b);
}

// ---- save(): only the person watching's lists
const stored = {};
const ctx = {
  JSON, Object, String,
  MOCK: false, PREVIEW: false, OFFLINE: false, CACHE_KEY: 'tvhome.cache', TV: null,
  localStorage: { setItem: (k, v) => { stored[k] = v; } },
  who: 'ana', KW_HAS: { ana: true, ben: true },
  data: { showsBy: { ana: [{ id: 'a1', title: 'Ana show' }], ben: [{ id: 'b1', title: 'Ben show' }] }, videosBy: { ana: [], ben: [{ id: 'bv' }] }, screens: [], order: null },
};
vm.createContext(ctx);
vm.runInContext(part('  function save() {', '  function mark(name)'), ctx);
ctx.save();
const saved = JSON.parse(stored['tvhome.cache']);
assert.strictEqual(saved.who, 'ana', 'the saved copy says whose cards it holds');
assert.deepStrictEqual(Object.keys(saved.showsBy), ['ana'], 'only the person watching has cards in it');
assert.deepStrictEqual(Object.keys(saved.videosBy), ['ana'], 'and videos');
assert(!/Ben show|bv/.test(stored['tvhome.cache']), "nothing of Ben's is saved");
assert.deepStrictEqual(saved.has, { ana: true, ben: true }, 'everyone else only as a yes or no');

// ---- the start: a saved copy is read back only for its own person (an old copy held everyone's)
const start = part('    if (cached) {\n      // the saved row only', '    setPeople(PEOPLE);');
function readBack(cached, who) {
  const c = { cached, who, data: { showsBy: {}, videosBy: {}, screens: [], order: null }, KW_HAS: {}, Object, Array };
  vm.createContext(c);
  vm.runInContext(start, c);
  return c;
}
let r = readBack({ who: 'ana', showsBy: { ana: [{ id: 'a1' }] }, videosBy: { ana: [] }, has: { ana: true, ben: false } }, 'ana');
assert.strictEqual(r.data.showsBy.ana.length, 1, "the person watching gets their saved row");
r = readBack({ who: 'ana', showsBy: { ana: [{ id: 'a1' }] }, videosBy: {}, has: { ana: true } }, 'ben');
assert(!r.data.showsBy.ana && !r.data.showsBy.ben, "someone else watching now gets nobody's saved cards");
r = readBack({ showsBy: { ana: [{ id: 'a1' }], ben: [] }, videosBy: {} }, 'ben');   // a copy saved before 1.5
assert(!r.data.showsBy.ana, "an old copy's other people's cards are not taken");
assert.deepStrictEqual(r.KW_HAS, { ana: true, ben: false }, 'only whether they had anything');

// ---- freshFor: whose answer it is, and from before which switch
const f = { WHO_GEN: 3, who: 'ben', String };
vm.createContext(f);
vm.runInContext(part('  function freshFor(j, me, gen, srv) {', '  function notDismissed(list)'), f);
assert.strictEqual(f.freshFor({ who: 'ben', gen: 9 }, 'ben', 3, 9), true, 'the answer for the person watching, since the last switch');
assert.strictEqual(f.freshFor({ who: 'ben' }, 'ben', 2, -1), false, 'asked for before the last switch: dropped');
assert.strictEqual(f.freshFor({ who: 'ana' }, 'ben', 3, -1), false, "stamped for someone else: dropped");
assert.strictEqual(f.freshFor({ items: [] }, 'ana', 3, -1), false, 'asked for someone who is not watching now: dropped');
assert.strictEqual(f.freshFor({ items: [] }, 'ben', 3, -1), true, 'a bridge sends no who or gen: the page count decides');
assert.strictEqual(f.freshFor({ gen: 4 }, 'ben', 3, 5), false, 'no who, and older than the app count when asked: dropped');
assert.strictEqual(f.freshFor({ who: 'ben', gen: 4 }, 'ben', 3, 5), true, "with who, the app's own word for whose list it is");

// ---- the dock: one per person on the on-TV app, one per TV elsewhere
const d = { ON_TV: true, NOBODY: false, who: 'ana', String, encodeURIComponent, keptMap: {}, kept: (k) => d.keptMap[k] || null };
vm.createContext(d);
vm.runInContext(part('  function dockWho() {', '  // on a switch: the new person'), d);
assert.strictEqual(d.orderKey(d.dockWho()), 'tvhome.order.tv.ana');
assert.strictEqual(d.orderPath(), '/api/app-order?who=ana');
d.keptMap['tvhome.order.tv'] = { line: 5, packages: ['tv-wide'] };
assert.deepStrictEqual(d.keptOrder().packages, ['tv-wide'], "a person with no dock of their own starts from the TV's");
d.keptMap['tvhome.order.tv.ana'] = { line: 4, packages: ['ana-own'] };
assert.deepStrictEqual(d.keptOrder().packages, ['ana-own'], 'then their own');
d.ON_TV = false;
assert.strictEqual(d.orderKey(d.dockWho()), 'tvhome.order.tv', 'a computer-served home keeps one dock per TV');
assert.strictEqual(d.orderPath(), '/api/app-order');
console.log('Session cache tests passed.');
