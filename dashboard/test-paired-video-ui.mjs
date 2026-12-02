import {chromium} from '@playwright/test';
import {readFile} from 'node:fs/promises';
import assert from 'node:assert/strict';
const browser=await chromium.launch();
try {
  const page=await browser.newPage({viewport:{width:1280,height:800}});
  await page.clock.install();
  await page.addInitScript(()=>{
    HTMLMediaElement.prototype.play=function(){return Promise.resolve();};
    HTMLMediaElement.prototype.pause=function(){};
    HTMLMediaElement.prototype.load=function(){};
    window.nativeShows=[];
    window.HomeHQPhotos={show:json=>window.nativeShows.push(JSON.parse(json)),hide(){},prefetch(){},updateClock(){},setNightDim(){}};
  });
  const media=Array.from({length:4},(_,i)=>({id:String(i),filename:i+'.mp4',type:'video',w:600,h:800,date:i<2?'2024-01-01':'2024-01-02'}));
  await page.route('**/*',async route=>{
    const url=new URL(route.request().url());
    const headers={'Access-Control-Allow-Origin':'*'};
    if(url.pathname==='/api/media')return route.fulfill({headers,json:media});
    if(url.pathname==='/api/state')return route.fulfill({headers,json:{photo_seconds:30,quiet_hours:{enabled:false}}});
    if(url.pathname.startsWith('/api/'))return route.fulfill({headers,json:{}});
    if(url.hostname!=='playlist.test')return route.fulfill({headers,status:404,body:''});
    try {return route.fulfill({body:await readFile(new URL('./dist'+(url.pathname==='/'?'/index.html':url.pathname),import.meta.url)),contentType:url.pathname.endsWith('.js')?'text/javascript':url.pathname.endsWith('.css')?'text/css':'text/html'});}
    catch{return route.fulfill({status:404,body:''});}
  });
  await page.goto('http://playlist.test/');
  await page.getByRole('button',{name:'Photos',exact:true}).click();
  await page.clock.runFor(200);
  assert.equal(await page.locator('.tab-active video[data-pair-src]').count(),2);
  assert.equal(await page.locator('.tab-active video[src]').count(),1);
  const first=await page.locator('.tab-active video[src]').getAttribute('src');
  await page.clock.fastForward(15000);
  assert.equal(await page.locator('.tab-active video[src]').count(),1);
  assert.notEqual(await page.locator('.tab-active video[src]').getAttribute('src'),first);
  assert.equal(await page.evaluate(()=>window.nativeShows.length),0);
  await page.locator('#photo-home').dispatchEvent('click');
  assert.equal(await page.locator('video[src]').count(),0);
  console.log('PASS browser portrait video pair, one loaded source, timed alternation, native exclusion, cleanup and safe home previews');
}finally{await browser.close();}
