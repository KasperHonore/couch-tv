// The Immich photo's place and date line and its portrait check (tv-home/web/app.js; docs/SPEC-GAP-ANALYSIS.md
// 1.2), run from the page's own code without a browser: missing parts are left out with no separator left
// hanging, the time zone Immich gives is used when the browser knows it, coordinates never show, and a photo
// taller than wide as shown (the app turned its size already) counts as a portrait.
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const assert = require('assert');

console.log('Running photo meta line tests...');
const source = fs.readFileSync(path.join(__dirname, '../tv-home/web/app.js'), 'utf8');
function part(from, to) {
  const a = source.indexOf(from), b = source.indexOf(to, a);
  assert(a >= 0 && b > a, 'app.js has ' + from.trim());
  return source.slice(a, b);
}
const context = { window: { I18N: { locale: () => 'en-GB' } }, I18N: { locale: () => 'en-GB' }, Object, String, Date, isNaN, IM_META: {},
  PHOTO_CAP_ALBUM: false, PHOTO_CAP_BY: 'off', t: (k, v) => k === 'cap_by' ? 'Added by ' + v.name : k };
context.window.I18N = context.I18N;
vm.createContext(context);
vm.runInContext(part('  function portraitMeta(m) {', '  // the built-in scenes, your own'), context);
vm.runInContext(part('  function photoMetaOf(s) {', '  // the line under the scene on screen now'), context);
const { photoPlace, photoDate, photoLine, portraitMeta } = context;

// the place: the city (or the state when there is no city), then the country
assert.strictEqual(photoPlace({ city: 'Copenhagen', state: 'Capital Region', country: 'Denmark' }), 'Copenhagen, Denmark');
assert.strictEqual(photoPlace({ state: 'Tuscany', country: 'Italy' }), 'Tuscany, Italy');
assert.strictEqual(photoPlace({ country: 'Italy' }), 'Italy');
assert.strictEqual(photoPlace({ city: 'Singapore', country: 'Singapore' }), 'Singapore', 'a city that is its own country once');
assert.strictEqual(photoPlace({ city: '  ', country: '' }), '');
assert.strictEqual(photoPlace(null), '');

// the date: in the time zone it was taken in, when the browser knows it
assert.strictEqual(photoDate({ date: '2023-07-14T16:32:10.000Z', tz: 'Europe/Copenhagen' }), '14 July 2023');
assert.strictEqual(photoDate({ date: '2023-12-31T23:30:00.000Z', tz: 'Europe/Copenhagen' }), '1 January 2024', 'the day where it was taken');
assert.strictEqual(photoDate({ date: '2023-07-14T16:32:10.000Z', tz: 'Not/AZone' }), new Date('2023-07-14T16:32:10.000Z').toLocaleDateString('en-GB', { day: 'numeric', month: 'long', year: 'numeric' }), 'an unknown zone: the browser\'s own');
assert.strictEqual(photoDate({ date: 'not a date' }), '');
assert.strictEqual(photoDate({}), '');

// the line: both parts, one of them, or nothing; never a separator at either end
assert.strictEqual(photoLine({ city: 'Copenhagen', country: 'Denmark', date: '2023-07-14T16:32:10.000Z', tz: 'Europe/Copenhagen' }), 'Copenhagen, Denmark · 14 July 2023');
assert.strictEqual(photoLine({ country: 'Italy' }), 'Italy');
assert.strictEqual(photoLine({ date: '2021-12-24T12:00:00.000Z', tz: 'UTC' }), '24 December 2021');
assert.strictEqual(photoLine({}), '');
assert.strictEqual(photoLine(null), '');
// coordinates are never part of it, even when something sends them
assert(!/55\.67|12\.56/.test(photoLine({ city: 'Copenhagen', country: 'Denmark', lat: 55.676, lon: 12.568, latitude: 55.676 })), 'no coordinates');
// the scene's own meta, by its Immich id; a built-in scene has none
context.IM_META = { abc: { country: 'Italy' } };
assert.strictEqual(context.photoMetaOf({ immich: true, imId: 'abc' }).country, 'Italy');
assert.strictEqual(context.photoMetaOf({ id: 'night' }), null);

// the album and who added it, only when switched on (Home settings, Backgrounds)
const withBy = { city: 'Aarhus', country: 'Denmark', date: '2023-07-14T16:32:10.000Z', tz: 'Europe/Copenhagen', album: 'Summer', by: 'Lene Marie Hansen' };
assert.ok(!/Summer|Lene/.test(context.photoLine(withBy)), 'off: place and date only');
context.PHOTO_CAP_ALBUM = true; context.PHOTO_CAP_BY = 'full';
assert.ok(/ · Summer · Added by Lene Marie Hansen$/.test(context.photoLine(withBy)), 'full name: ' + context.photoLine(withBy));
context.PHOTO_CAP_BY = 'first';
assert.ok(/ · Summer · Added by Lene$/.test(context.photoLine(withBy)), 'first name only: ' + context.photoLine(withBy));
assert.ok(!/Added by/.test(context.photoLine({ city: 'Aarhus', album: 'Summer' })), 'no name known: nothing about it');
context.PHOTO_CAP_ALBUM = false; context.PHOTO_CAP_BY = 'off';

// portrait: from the size as shown. The app (Immich.metaOf) already turned w and h by the EXIF orientation,
// so the page never turns them again (turning twice made every upright phone photo look wide: no pairs)
assert.strictEqual(portraitMeta({ w: 3024, h: 4032, orientation: '1' }), true);
assert.strictEqual(portraitMeta({ w: 3024, h: 4032, orientation: '6' }), true, 'orientation 6: the size is already as shown, upright');
assert.strictEqual(portraitMeta({ w: 3024, h: 4032, orientation: 8 }), true);
assert.strictEqual(portraitMeta({ w: 4032, h: 3024 }), false);
assert.strictEqual(portraitMeta({ w: 4032, h: 3024, orientation: '6' }), false, 'never turned a second time');
assert.strictEqual(portraitMeta({ h: 4032 }), false, 'no width: not known, not a portrait');
assert.strictEqual(portraitMeta(null), false);

// the CSS: a portrait is contained over its blurred copy, a lighter home has no blurred copy
const css = fs.readFileSync(path.join(__dirname, '../tv-home/web/app.css'), 'utf8');
assert(/\.scene\.portrait \.sbg \{ object-fit: contain; \}/.test(css), 'a portrait is shown whole');
assert(/html\.lighter \.scene\.portrait \.sblur \{ display: none; \}/.test(css), 'no blurred copy on a lighter home');
assert(/if \(b && s\.src && !LIGHTER/.test(source), 'a lighter home does not load the blurred copy at all');
console.log('Photo meta line tests passed.');
