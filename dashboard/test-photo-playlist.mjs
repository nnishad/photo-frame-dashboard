import assert from 'node:assert/strict';
import {makePlaylist} from './js/photo-playlist.js';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';
const aspect = m => m.w/m.h;
const make = (id,date,type='image',portrait=true) => ({id,filename:id+'.mp4',date,type,w:portrait?600:1280,h:800});
const options = {aspect,seed:'test'};
const media=[make('a','2024-01-01'),make('b','2024-01-01','video'),make('c','2024-01-02'),make('d','2024-01-03','video'),make('e','2024-01-04'),make('wide','2024-01-01','image',false)];
const slides=makePlaylist(media,options);
assert.ok(slides.some(s=>s.items.map(m=>m.id).join(',')==='a,b'));
assert.ok(slides.some(s=>s.items.map(m=>m.id).join(',')==='e,a'));
for(const s of slides) if(s.items.some(m=>aspect(m)<1)) assert.equal(s.items.length,2);
assert.deepEqual(new Set(slides.flatMap(s=>s.items.map(m=>m.id))),new Set(media.map(m=>m.id)));
assert.deepEqual(makePlaylist(media,options),slides);
assert.equal(makePlaylist([media[0]],options).length,0);
assert.equal(makePlaylist([media[0],media[5]],options).length,1); // A landscape is never a portrait companion.
media[0].fav=true;
const favourites=makePlaylist(media,{...options,favouritesOnly:true});
assert.equal(favourites[0].items.length,2);assert.equal(favourites[0].items[0].id,'a');assert.notEqual(favourites[0].items[1].id,'a');
const large=Array.from({length:10000},(_,i)=>make(String(i),'2024-01-'+String(1+i%28).padStart(2,'0'),i%2?'video':'image'));
const t=performance.now();assert.equal(makePlaylist(large,options).length,5000);
console.log('PASS date pairing, odd portrait reuse, portrait video pairs, no landscape fallback, favourite fallback, stable ordering; 10k items in '+Math.round(performance.now()-t)+' ms');

// Exercise the actual playback scheduler without opening hardware decoders.
const source=readFileSync(new URL('./js/signal-v6.js',import.meta.url),'utf8');
function extract(name){const start=source.indexOf('  function '+name+'(');let end=source.indexOf('{',start)+1,depth=1;while(depth){depth+=(source[end]==='{')-(source[end]==='}');end++;}return source.slice(start,end);}
let timer,interval;
const videos=[0,1].map(i=>({src:null,pause(){},removeAttribute(){this.src=null;},load(){},getAttribute(){return 'video-'+i;},play(){assert.equal(videos.filter(v=>v.src).length,1);return Promise.resolve();}}));
const root={classList:{contains:()=>true},querySelectorAll:()=>videos};
const context=vm.createContext({Array,Math,Number,document:{hidden:false},config:{photo_seconds:30},content:root,
  setTimeout:fn=>(timer=fn,1),setInterval:fn=>(interval=fn,2),clearTimeout:()=>{timer=null;},clearInterval:()=>{interval=null;}});
vm.runInContext(extract('releaseVideos')+extract('startPairedVideos'),context);
context.startPairedVideos(root);timer();assert.equal(videos[0].src,'video-0');
interval();assert.equal(videos[1].src,'video-1');assert.equal(videos[0].src,null);
context.releaseVideos(root);assert.equal(videos.filter(v=>v.src).length,0);assert.equal(timer,null);assert.equal(interval,null);
console.log('PASS one active paired video source, alternating playback and cleanup on navigation');

if(process.env.HOMEHQ_TEST_FRAME || process.argv.includes('--frame')){
  const actual=await(await fetch((process.env.HOMEHQ_TEST_FRAME || 'http://127.0.0.1:18766')+'/api/media')).json();
  const ratio=m=>m.w&&m.h?m.w/m.h:m.o==='p'?0.67:1.5;
  const planned=makePlaylist(actual,{aspect:ratio,seed:'device-preflight'});
  for(const slide of planned) if(slide.items.some(m=>ratio(m)<1)) {
    assert.equal(slide.items.length,2);assert.ok(slide.items.every(m=>ratio(m)<1));
    assert.notEqual(slide.items[0].id,slide.items[1].id);
  }
  const included=new Set(planned.flatMap(s=>s.items.map(m=>m.id)));
  if(actual.filter(m=>ratio(m)<1).length>1) actual.forEach(m=>assert.ok(included.has(m.id)));
  console.log('PASS actual frame library: '+actual.length+' items → '+planned.length+' slides; all portrait slides have two distinct portraits');
}
