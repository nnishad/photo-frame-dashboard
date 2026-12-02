import { chromium } from '@playwright/test';
import { Input, BufferSource, ALL_FORMATS } from 'mediabunny';
import fs from 'node:fs/promises';
import assert from 'node:assert/strict';
const fixture = process.argv[2] || process.env.TEMP + '/homehq-multiple-audio.mp4';
const browser = await chromium.launch();
try {
 const context = await browser.newContext();
 // AAC passthrough must work even when the sender lacks native audio encoding.
 await context.route('**/compress-worker.js', async route => {
  const response = await route.fetch();
  await route.fulfill({ response, body: 'Object.defineProperty(self,"AudioEncoder",{value:undefined});\n' + await response.text() });
 });
 const page = await context.newPage();
 await page.goto('http://127.0.0.1:18888/remote.html');
 await page.setContent('<input type="file" id="fixture">');
 await page.locator('#fixture').setInputFiles(fixture);
 const result = await page.evaluate(() => new Promise((resolve, reject) => {
  const events = [];
  const worker = new Worker('/compress-worker.js', {type:'module'});
  const timer = setTimeout(() => { worker.terminate(); reject(Error('Worker timed out')); },60000);
  worker.onerror = e => {clearTimeout(timer);worker.terminate();reject(Error(e.message));};
  worker.onmessage = async ({data}) => {
   if(data.diagnostic) events.push(data);
   if(data.error || data.result) {
    clearTimeout(timer); worker.terminate();
    if(data.error) {reject(Error(data.error + JSON.stringify(events)));return;}
    resolve({bytes:[...new Uint8Array(await data.result.blob.arrayBuffer())],events});
   }
  };
  worker.postMessage({file:document.getElementById('fixture').files[0], key:crypto.randomUUID().replaceAll('-','')});
 }));
 const selection=result.events.find(x=>x.diagnostic==='audio-selection').details;
 assert.equal(selection.mode,'copy-aac');
 assert.equal(selection.skippedTracks,1);
 const discarded=result.events.find(x=>x.diagnostic==='track-conversion').details.discarded;
 assert(discarded.some(x=>x.type==='audio'&&x.reason==='discarded_by_user'));
 const output=new Uint8Array(result.bytes);
 const input=new Input({source:new BufferSource(output),formats:ALL_FORMATS});
 const audio=await input.getAudioTracks();
 assert.equal(audio.length,1);assert.equal(await audio[0].getCodec(),'aac');
 await fs.writeFile(process.env.TEMP+'/homehq-audio-regression.mp4',output);
 input.dispose();
 console.log('PASS unsupported alternate audio skipped, AAC retained without AudioEncoder, single output audio track, conversion completed');
} finally {await browser.close();}
