const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = fs.readFileSync(require('node:path').join(__dirname, 'public/remote.html'), 'utf8');
for (const match of source.matchAll(/<script(?:\s[^>]*)?>([\s\S]*?)<\/script>/g)) new vm.Script(match[1]);
const nodes = new Map();
let active = 0, peak = 0, calls = [];
const context = {
  Array, Date, Promise, URLSearchParams, setTimeout, window: {isSecureContext:false},
  document: { getElementById(id) { if (!nodes.has(id)) nodes.set(id, { classList: { remove() {} }, style: {} }); return nodes.get(id); } },
  uploadLog() {}, toast() {}, esc: s => s, loadMedia() {}, refreshStatus() {},
  readExif: async () => ({ date: '2026-12-02', lat: null, lon: null }), lookupPlace: async () => '',
  optimizeImage: async f => { active++; peak = Math.max(peak, active); return { blob: f, ext: '.jpg' }; },
  prepareVideo: async f => ({blob:f,ext:'.mp4'}),
  resumableUpload: async (url, blob, progress) => {
    if (blob.type.startsWith('video')) { active++; peak = Math.max(peak, active); }
    calls.push(blob.name);
    await new Promise(r => setTimeout(r, 2));
    active--; if (blob.name === 'bad.jpg') throw Error('Disconnected');
    progress(blob.size, blob.size);
  }
};
vm.createContext(context);
vm.runInContext(source.slice(source.indexOf('    var uploadBusy'), source.indexOf("    document.getElementById('fileInput').addEventListener")), context);
(async () => {
 const files = [{name:'huge.mp4',type:'video/mp4',size:8*1024**3}, {name:'bad.jpg',type:'image/jpeg'}, {name:'good.jpg',type:'image/jpeg'}];
 const run = context.handleFiles(files);
 await context.handleFiles(files); // Reentrant selections cannot replace active queue DOM.
 await run;
 assert.ok(peak <= 2); assert.deepEqual(calls,files.map(f=>f.name));
 assert.match(nodes.get('upStatus').textContent,/Uploaded 2, failed 1/);
 assert.equal(vm.runInContext('uploadBusy', context),false);
 console.log('PASS: inline syntax, bounded pipeline, >4GB video Blob passthrough, failure continuation, reentry guard');
})().catch(e=>{console.error(e);process.exitCode=1;});
