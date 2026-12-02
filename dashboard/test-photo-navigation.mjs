import {readFileSync} from 'node:fs';
import vm from 'node:vm';
import assert from 'node:assert/strict';
const source = readFileSync(new URL('./js/signal-v6.js', import.meta.url), 'utf8');
function extract(name) {
  const start = source.indexOf('  function ' + name + '(');
  const open = source.indexOf('{', start);
  let end = open + 1, depth = 1;
  while (depth) { depth += (source[end] === '{') - (source[end] === '}'); end++; }
  return source.slice(start, end);
}
let next = 0, renders = 0;
const timers = new Map();
const context = vm.createContext({
  Date, photoNavigationTimer: null, photoIndex: 0, photoElapsed: 0, lastPhotoTick: 0,
  photoSlides: Array(37), localPhotos: [], render() { renders++; },
  setTimeout(fn, delay) { assert.equal(delay, 60); timers.set(++next, fn); return next; },
  clearTimeout(id) { timers.delete(id); },
});
vm.runInContext(extract('advancePhoto'), context);
function flush() { const tasks = [...timers.values()]; timers.clear(); tasks.forEach(fn => fn()); }
for (let i = 0; i < 1000; i++) context.advancePhoto(1);
assert.equal(context.photoIndex, 1000 % 37);
assert.equal(timers.size, 1); assert.equal(renders, 0);
flush(); assert.equal(renders, 1); assert.equal(context.photoNavigationTimer, null);
for (let i = 0; i < 1000; i++) context.advancePhoto(-1);
assert.equal(context.photoIndex, 0); flush(); assert.equal(renders, 2);
context.advancePhoto(1); context.advancePhoto(-1); flush(); assert.equal(context.photoIndex, 0);
context.photoSlides = []; context.advancePhoto(1); flush(); assert.equal(context.photoIndex, 0);
// A tab change must discard a queued media render.
Object.assign(context, {updatePhotoTime() {}, idx: 0, tabs: Array(5), photoUI() {},
  nav: {children: []}, photoControlsAt: 0, rotationAt: 0});
vm.runInContext(extract('go'), context);
context.advancePhoto(1); context.go(0);
assert.equal(timers.size, 0); assert.equal(context.photoNavigationTimer, null);
console.log('PASS: 2,000 rapid swipes, direction reversal, wraparound, empty library, and tab-change cancellation');
