import {chromium} from '@playwright/test';
const browser=await chromium.launch();
const page=await browser.newPage({ignoreHTTPSErrors:process.env.HOMEHQ_TEST_SELFSIGNED==='1'});
try {
 await page.goto(process.env.HOMEHQ_TEST_URL || 'http://127.0.0.1:18766/remote.html');
 const before=await page.evaluate(async()=> (await(await fetch('/api/media')).json()).map(x=>x.id));
 await page.locator('#fileInput').setInputFiles(process.env.TEMP+'/homehq-source.mp4');
 await page.waitForFunction(()=>document.getElementById('upStatus').textContent.includes('Uploaded '),{},{timeout:120000});
 console.log(await page.locator('#upStatus').textContent());
 const status=await page.locator('#upStatus').textContent();
 if(!status.includes('Uploaded 1, failed 0'))throw Error(status);
 await page.evaluate(async(before)=>{const items=await(await fetch('/api/media')).json();const item=items.find(x=>!before.includes(x.id));if(!item)throw Error('No output');await fetch('/api/media/update',{method:'POST',body:JSON.stringify({action:'delete',id:item.id})});},before);
}finally{await browser.close();}
