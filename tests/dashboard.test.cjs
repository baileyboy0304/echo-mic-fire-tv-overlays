// SPDX-License-Identifier: Apache-2.0
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const asset = name => fs.readFileSync(path.join(__dirname,'../assets',name),'utf8');

function harness({path='weather', imageReady=true, wait=false, finished=false}={}) {
  let now=0, queue=[], ready=[], failed=[];
  const view={localName:'hui-view',_config:{path,ks_overlay:{defaults:{width:70,duration:0},devices:{mic:{height:45,position:'right'}}}},getBoundingClientRect:()=>({width:100}),querySelectorAll:()=>[{localName:'img',complete:imageReady}]};
  const context = vm.createContext({JSON,Date:{now:()=>now},setTimeout:f=>{queue.push(f);return f;},clearTimeout:f=>{queue=queue.filter(x=>x!==f);},requestAnimationFrame:f=>queue.push(f),location:{pathname:'/test/weather'},document:{querySelector:()=>null,querySelectorAll:()=>[view]},KSDashboard:{ready:(token,layout)=>ready.push({token,layout:JSON.parse(layout)}),failed:token=>failed.push(token)}});
  context.window=context;context.ksDashboardPopup={path:'test/weather',token:'1',device:'mic',wait_ready:wait};context.ksDashboardReadyToken=finished?'1':null;
  context.KSPresentation={apply:(_view,mode)=>{context.appliedPresentation=mode;}};
  vm.runInContext(asset('overlay-settings.js'),context);
  const run=()=>vm.runInContext(asset('dashboard-ready.js'),context);
  const advance=(milliseconds=100)=>{now+=milliseconds;const batch=queue;queue=[];batch.forEach(f=>f());};
  return {context,view,ready,failed,run,advance};
}

test('device settings override defaults; invalid fields cannot escape bounds',()=>{
  const {context}=harness();
  const settings=context.KSOverlaySettings;
  assert.deepEqual(JSON.parse(JSON.stringify(settings.resolve({defaults:{width:500,height:80,duration:-1,position:'center'},devices:{mic:{height:5,position:'bottom-left',duration:0}}},'mic'))),{width:100,height:20,duration:0,position:'bottom-left'});
  assert.deepEqual(JSON.parse(JSON.stringify(settings.clean({width:'90',height:Infinity,position:'offscreen',duration:NaN}))),{});
});
test('matching rendered view reveals once with the selected device layout',()=>{
  const h=harness();h.run();for(let i=0;i<8;i++)h.advance();
  assert.deepEqual(h.ready,[{token:'1',layout:{width:70,duration:0,height:45,position:'right'}}]);
});
test('presentation inherits device default and explicit per-display choices',()=>{
  const h=harness(), s=h.context.KSOverlaySettings;
  assert.equal(s.presentation({},'mic','display-only'),'display-only');
  assert.equal(s.presentation({},'mic'),'interactive');
  assert.equal(s.presentation({defaults:{presentation:'display-only'},devices:{mic:{presentation:'interactive'}}},'mic','display-only'),'interactive');
  assert.equal(s.presentation({defaults:{presentation:'interactive'},devices:{mic:{presentation:'auto'}}},'mic','display-only'),'display-only');
  assert.deepEqual(JSON.parse(JSON.stringify(s.clean({presentation:'javascript:bad'}))),{});
  h.context.ksDashboardPopup.presentation='display-only';h.run();for(let i=0;i<8;i++)h.advance();
  assert.equal(h.context.appliedPresentation,'display-only');
});
test('stale view and unfinished images remain hidden',()=>{
  for(const options of [{path:'old-result'},{imageReady:false}]) {
    const h=harness(options);h.run();for(let i=0;i<12;i++)h.advance();assert.equal(h.ready.length,0);
  }
});
test('data cards must acknowledge the current request, not the previous result',()=>{
  const h=harness({wait:true});h.context.ksDashboardReadyToken='previous';h.run();for(let i=0;i<8;i++)h.advance();assert.equal(h.ready.length,0);
  h.context.ksDashboardReadyToken='1';for(let i=0;i<8;i++)h.advance();assert.equal(h.ready.length,1);
});
test('a new request cancels stale callbacks and stalled views fail closed',()=>{
  const h=harness();h.run();h.context.ksDashboardPopup.token='2';for(let i=0;i<8;i++)h.advance();assert.equal(h.ready.length,0);
  const stalled=harness({path:'wrong'});stalled.run();stalled.advance(21000);assert.deepEqual(stalled.failed,['1']);assert.equal(stalled.ready.length,0);
});

test('camera view waits for async card construction and decoded video',()=>{
  const h=harness();
  h.view._config.cards=[{type:'custom:ks-dashboard-shell',cards:[{type:'custom:home-camera-card'}]}];
  let nodes=[];h.view.querySelectorAll=()=>nodes;
  h.run();for(let i=0;i<8;i++)h.advance();assert.equal(h.ready.length,0);
  const video={readyState:1,videoWidth:0,currentTime:0};
  nodes=[{localName:'home-camera-card',querySelectorAll:()=>[],frame:{contentDocument:{querySelector:()=>video}}}];
  for(let i=0;i<8;i++)h.advance();assert.equal(h.ready.length,0);
  Object.assign(video,{readyState:4,videoWidth:1920,currentTime:1});
  for(let i=0;i<8;i++)h.advance();assert.equal(h.ready.length,1);
});
test('configuration error never counts as a ready dashboard',()=>{
  const h=harness();h.view.querySelectorAll=()=>[{localName:'hui-error-card'}];
  h.run();for(let i=0;i<8;i++)h.advance();assert.equal(h.ready.length,0);
});
