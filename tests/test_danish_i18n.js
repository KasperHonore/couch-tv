// Danish (da) on the TV home: every word English has, the same {placeholders}, a TV set to Danish
// picks it by itself, and the Backgrounds (Immich) rows, the dock words and the At home dates go
// through the words rather than English typed into app.js.
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const assert = require('assert');

console.log('Running Danish i18n tests...');

const src = fs.readFileSync(path.join(__dirname, '../tv-home/web/i18n.js'), 'utf8').replace(/\r\n/g, '\n');
function loadTv(language) {
  const sandbox = { window: {}, navigator: { language }, document: { documentElement: {} } };
  vm.runInNewContext(src, sandbox);
  return { I18N: sandbox.window.I18N, html: sandbox.document.documentElement };
}

const tv = loadTv('da-DK');
const I18N = tv.I18N;
const S = I18N.strings;
assert(S.da, 'the TV home has a Danish (da) block');
const lang = I18N.langs.filter((l) => l.id === 'da')[0];
assert(lang && lang.name === 'Dansk', 'da is in LANGS as Dansk');

// every key, the bridge's err_ and note_ ones too
const holes = (text) => (String(text).match(/\{\w+\}/g) || []).slice().sort().join(',');
Object.keys(S.en).forEach((key) => {
  assert(key in S.da, `S.da is missing ${key}`);
  assert.strictEqual(typeof S.da[key], 'string', `${key} is a plain string`);
  assert.strictEqual(holes(S.da[key]), holes(S.en[key]), `placeholders differ for ${key}: "${S.da[key]}"`);
  assert(!/[–—]/.test(S.da[key]), `${key} has a long dash`);
});
Object.keys(S.da).forEach((key) => assert(key in S.en, `S.da has ${key}, which English does not`));
// a few that should not have stayed English by mistake
['keep_watching', 'settings', 'more_apps', 'all_apps', 'ctx_unpin', 'sec_backgrounds', 'bg_scenes', 'bg_head', 'gear_home', 'kids_pin_title']
  .forEach((key) => assert.notStrictEqual(S.da[key], S.en[key], `${key} is still English: "${S.da[key]}"`));

assert.strictEqual(I18N.device(), 'da', 'da-DK picks Danish');
assert.strictEqual(loadTv('da').I18N.device(), 'da', 'bare da picks Danish');

I18N.set('da');
assert.strictEqual(I18N.lang(), 'da');
assert.strictEqual(tv.html.lang, 'da-DK');
assert.strictEqual(tv.html.dir, 'ltr');
assert.strictEqual(I18N.clock(), '24h', 'Danish TVs use the 24 hour clock');
assert.strictEqual(I18N.country(), 'DK');
assert.strictEqual(I18N.locale(), 'da-DK');
assert.strictEqual(I18N.t('keep_watching'), 'Fortsæt med at se');
assert.strictEqual(I18N.t('kids_ep', { s: 2, e: 4 }), 'Sæson 2, afsnit 4');
assert.strictEqual(I18N.t('bg_n_photos', { n: 12 }), '12 billeder');
assert.strictEqual(I18N.t('ctx_unpinned', { name: 'Netflix' }), 'Netflix er nu i Alle apps.');

// the new dock and Backgrounds words exist in every language whose test asks for all of English
['ro', 'ar', 'pl', 'zh-CN', 'ko'].forEach((l) => {
  ['all_apps', 'ctx_unpin', 'move_cancelled', 'app_lift_hint_back', 'sec_backgrounds', 'bg_qr_sub'].forEach((key) =>
    assert(key in S[l], `${l} has ${key}`));
});

// app.js: the Backgrounds rows and the dock go through t(), not English typed in
const app = fs.readFileSync(path.join(__dirname, '../tv-home/web/app.js'), 'utf8');
const bg = app.slice(app.indexOf('// ---- Backgrounds: built-in scenes'), app.indexOf('  function inboxRows() {'));
assert(bg.length > 1000, 'found the Backgrounds rows in app.js');
['"Behind the clock"', '"Built-in scenes"', '"Change album"', '"Choose an album"', '"Sign out of Immich"', '"Use another Immich account"',
  '"Getting your albums..."', '"No albums yet"', '" photos"', '"Done"', '"Immich did not answer."', '"Backgrounds"', '"Waiting for your phone..."']
  .forEach((s) => assert(bg.indexOf(s) < 0, `the Backgrounds rows still say ${s} in English`));
assert(!/return "Backgrounds"/.test(app), 'the Backgrounds section name is translated');
assert(!/"Showing your Immich album: "/.test(app), 'the Look row about the Immich album is translated');
// timeStr and shortDay: the am/pm word comes from the language, other languages write the date their own way
const ts = app.slice(app.indexOf('  function timeStr(d)'), app.indexOf('  function openList(li)'));
assert(/t\(h < 12 \? "am" : "pm"\)/.test(ts), 'timeStr takes am and pm from the words');
assert(/toLocaleDateString\(I18N\.locale\(\)/.test(ts), 'shortDay writes other languages their own way');
// shortDay itself, in Danish and English
const ctx = { window: {}, I18N: null, t: (k) => k, CLOCK24: true, Date };
ctx.window.I18N = ctx.I18N = I18N;
vm.createContext(ctx);
vm.runInContext(ts, ctx);
const ms = new Date(2027, 0, 1, 14, 5).getTime();   // a Friday
I18N.set('da');
const daDay = ctx.shortDay(ms);
assert(/fre/i.test(daDay) && /jan/i.test(daDay) && !/Fri|Jan /.test(daDay), 'shortDay in Danish: ' + daDay);
assert.strictEqual(ctx.timeStr(new Date(ms)), '14:05');
I18N.set('en');
assert.strictEqual(ctx.shortDay(ms), 'Fri 1 Jan', 'English stays as it was');

console.log('Danish i18n tests passed.');
