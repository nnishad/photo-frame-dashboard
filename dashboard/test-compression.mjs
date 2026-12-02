import { chromium } from '@playwright/test';
import fs from 'node:fs/promises';
const browser = await chromium.launch({headless:true});
try {
 const page = await browser.newPage();
 await page.goto('http://127.0.0.1:18888/remote.html');
 const bytes = (await fs.readFile(process.env.TEMP + '/homehq-source.mp4')).toString('base64');
 const result = await page.evaluate(bytes => new Promise((resolve,reject)=>{
   const worker = new Worker('/compress-worker.js',{type:'module'});
   worker.onerror=e=>reject(Error(e.message));
   worker.onmessage=async({data})=>{
     if(data.error){worker.terminate();reject(Error(data.error));}
     if(data.result){const r=data.result;worker.terminate();resolve({...r,blob:[...new Uint8Array(await r.blob.arrayBuffer())]});}
   };
   worker.postMessage({file:new File([Uint8Array.from(atob(bytes), c => c.charCodeAt(0))],'source.mp4'),key:'0123456789abcdef0123456789abcdef'});
 }),bytes);
 await fs.writeFile(process.env.TEMP+'/homehq-compressed.mp4',new Uint8Array(result.blob));
 console.log(JSON.stringify({...result,blob:result.blob.length}));
} finally {await browser.close();}
