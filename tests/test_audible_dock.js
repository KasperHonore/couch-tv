const fs = require('fs');
const vm = require('vm');
const assert = require('assert');
const source = fs.readFileSync(require('path').join(__dirname, '../tv-home/web/app.js'), 'utf8');

const context = {
  data: { apps: [], screens: [], order: null }, expanded: false,
  STANDALONE: false, NIGHT: true, HIDDEN_TV: [], g: 0, lift: null, DOCK_CLASSIC: true, DOCK_APPS: 10,
  newApps: [], store: {}, kept: (k) => context.store[k] || null, keep: (k, v) => { context.store[k] = v; },
  gridItems: [], gridEls: Array(12), hintFlash: '',
  resolveInputs: () => [], inputsTileItem: () => null, toolItems: () => [{ kind: 'gear' }],
  moreItem: () => ({ kind: 'more' }), t: key => key,
  renderGrid() { context.gridItems = context.dockList(); },
  paintFocus() {}, persistOrder() {}, flash() {},
  openAppMenu(app) { context.menuApp = app; }
};
vm.createContext(context);
vm.runInContext(source.slice(source.indexOf('  var APP_ORDER ='), source.indexOf('  var HOLD_MS =')), context);
for (const name of ['sortApps', 'tucked', 'shownApps', 'arrangeItems', 'dockList', 'materialise', 'nameOf', 'holdApp', 'startMove', 'moveLift', 'dropLift',
  'backLift', 'unpin', 'libraryOrder', 'inDock', 'detectNew', 'waitInAllApps']) {
  const start = source.indexOf('  function ' + name + '(');
  assert(start >= 0, 'function exists: ' + name);
  const firstLine = source.slice(start, source.indexOf('\n', start)).trimEnd();
  const body = firstLine.endsWith('}') ? firstLine : source.slice(start, source.indexOf('\n  }', start) + 4);
  vm.runInContext(body, context);
}

const app = (pkg, name = pkg) => ({ kind: 'app', package: pkg, name });
const packages = items => Array.from(items, item => item.package);

// Audible app on Fire TV
const audiblePkg = 'com.audible.application.firetv';
const audible = app(audiblePkg, 'Audible');
const netflix = app('com.netflix.ninja', 'Netflix');
const youtube = app('com.amazon.firetv.youtube', 'YouTube');
const prime = app('com.amazon.amazonvideo.livingroom', 'Prime Video');

// 1. Initial discovery and default sort
context.data = { apps: context.sortApps([prime, audible, netflix, youtube]), screens: [], order: null };
context.expanded = false;

// Audible is sorted with ordinary apps
const allSorted = packages(context.arrangeItems().items);
assert(allSorted.includes(audiblePkg), 'Audible is in the arranged app items');

// 2. Audible can be placed in the dock via saved order
context.data.order = { packages: [netflix.package, audiblePkg, prime.package, youtube.package], line: 3, saved: true };
const dock = packages(context.dockList());
assert(dock.includes(audiblePkg), 'Audible appears in dock when ordered');
assert.equal(dock[1], audiblePkg, 'Audible is in second position in dock');
assert.equal(context.arrangeItems().line, 3, 'Dock line is 3');

// 3. Reordering Audible in dock
context.renderGrid();
context.g = packages(context.gridItems).indexOf(audiblePkg);
assert(context.holdApp(), 'Audible can be picked up');
assert(context.startMove(), 'Audible can be moved');
context.moveLift(-1, 0); // move left
assert.equal(packages(context.dockList())[0], audiblePkg, 'Audible moves to first position');
context.dropLift();
assert.equal(context.data.order.packages[0], audiblePkg, 'Audible saved in first position');


// 4. home.dock_classic: Back keeps a move (dropLift); with it off, Back puts the old order back
const pick = () => { context.renderGrid(); context.g = packages(context.gridItems).indexOf(audiblePkg); context.startMove(); };
context.data.order = { packages: [netflix.package, audiblePkg, prime.package, youtube.package], line: 3, saved: true };
pick(); context.moveLift(-1, 0); context.backLift();
assert.equal(context.data.order.packages[0], audiblePkg, 'dock_classic on: Back keeps the move');
context.DOCK_CLASSIC = false;
context.data.order = { packages: [netflix.package, audiblePkg, prime.package, youtube.package], line: 3, saved: true };
pick(); context.moveLift(-1, 0);
assert.equal(packages(context.dockList())[0], audiblePkg, 'the move shows while the app is picked up');
context.backLift();
assert.equal(context.lift, null, 'Back puts the app down');
assert.deepEqual(packages(context.dockList()).slice(0, 3), [netflix.package, audiblePkg, prime.package], 'dock_classic off: Back cancels the move');
assert.equal(packages(context.gridItems)[context.g], audiblePkg, 'and the focus stays on the app');
// a move from no saved order: Back leaves no saved order behind
context.data.order = null;
pick(); context.moveLift(1, 0); context.backLift();
assert.equal(context.data.order, null, 'Back with no saved order leaves none');

// 5. Remove from dock: out of the dock, first in line behind All apps, still in the app list
context.data.order = { packages: [netflix.package, audiblePkg, prime.package, youtube.package], line: 3, saved: true };
context.renderGrid();
assert(context.inDock(audiblePkg) && !context.inDock(youtube.package), 'inDock knows the dock');
context.unpin(audible);
assert.deepEqual(context.dockList().filter((x) => x.kind === 'app').map((x) => x.package), [netflix.package, prime.package], 'the dock lost Audible');
assert.equal(context.data.order.line, 2, 'the dock is one shorter');
assert.equal(context.data.order.packages[2], audiblePkg, 'Audible is first behind All apps');
assert(packages(context.arrangeItems().items).includes(audiblePkg), 'Audible is still in All apps');
// All apps: by name, the dock's apps marked
const lib = context.libraryOrder(context.arrangeItems());
assert.deepEqual(lib.map((x) => x.name), ['Audible', 'Netflix', 'Prime Video', 'YouTube'], 'All apps is in name order');
assert.deepEqual(lib.filter((x) => x.pinned).map((x) => x.name), ['Netflix', 'Prime Video'], 'the dock apps are marked');

// 6. a new app: classic pins it at the end of a dock with room; with dock_classic off it waits in All apps
const plex = app('com.plexapp.android', 'Plex');
for (const classic of [true, false]) {
  context.DOCK_CLASSIC = classic;
  context.store = { 'tvhome.apps.seen': [netflix.package, audiblePkg, prime.package, youtube.package] };
  context.newApps = [];
  context.data = { apps: context.sortApps([prime, audible, netflix, youtube, plex]), screens: [], order: { packages: [netflix.package, audiblePkg], line: 2, saved: true } };
  context.detectNew();
  const o = context.data.order;
  if (classic) assert.equal(o.packages.indexOf(plex.package), 2, 'dock_classic on: Plex joins the dock');
  else {
    assert.equal(o.line, 2, 'dock_classic off: the dock keeps its two apps');
    assert.equal(o.packages[2], plex.package, 'Plex waits first in line in All apps');
  }
  assert(context.newApps.includes(plex.package), 'Plex has the New dot');
}
// no saved order yet: the dock is the one shown before Plex came
context.DOCK_CLASSIC = false;
context.store = { 'tvhome.apps.seen': [netflix.package, audiblePkg, prime.package, youtube.package] };
context.data = { apps: context.sortApps([prime, audible, netflix, youtube, plex]), screens: [], order: null };
context.DOCK_APPS = 3;
context.detectNew();
assert.deepEqual(context.data.order.packages.slice(0, context.data.order.line), packages(context.sortApps([prime, audible, netflix, youtube])).slice(0, 3), 'the dock is as it was before Plex');
assert.equal(context.data.order.packages[3], plex.package, 'Plex is first behind All apps');
context.DOCK_APPS = 10;

console.log('Audible dock ordering and movement tests passed.');
