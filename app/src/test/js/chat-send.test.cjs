const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const dir = path.join(__dirname, '../../main/java/mn/auto/responder');
const helpers = fs.readFileSync(path.join(dir,'ChatDomScript.kt'),'utf8')
  .match(/val helpers = """([\s\S]*?)"""\.trimIndent\(\)/)[1];
const source = fs.readFileSync(path.join(dir,'ChatSendScript.kt'),'utf8');
const body = source.match(/fun build\([^]*?\): String = """([\s\S]*?)"""/)[1];
const url = 'https://chatgpt.com/c/test-chat';
function fixture(options={}) {
  const visible = {isConnected:true,getClientRects:()=>[{}],closest:()=>null};
  const role = (r,text)=>({...visible,innerText:text,getAttribute:k=>k==='data-message-author-role'?r:null,contains:()=>false,querySelectorAll:()=>[]});
  const turns=[role('user','3'),role('assistant',options.answer??'done')];
  if(options.extraAssistant) turns.unshift(role('assistant','older answer'));
  if(options.newTurn) turns.push(role('user','another'));
  let clicks=0;
  const location={href:options.wrongChat?'https://chatgpt.com/c/other':url};
  const send={...visible,disabled:!!options.disabled,innerText:'',getAttribute:k=>options.modern?(k==='aria-label'?'Send prompt':null):(k==='data-testid'?'send-button':null),click(){clicks++}};
  const stop={...visible,innerText:'',getAttribute:k=>k==='data-testid'?'stop-button':null};
  const form={querySelectorAll:s=>options.noSend?[]:options.modern?(s.includes('aria-label')?(options.duplicate?[send,send]:[send]):[]):options.duplicate?[send,send]:[send]};
  const editor={...visible,tagName:'TEXTAREA',isContentEditable:false,value:options.draft??'',innerText:options.staleText??'',focus(){},closest:selector=>(options.modern?selector==='[data-composer-body]':selector==='form')?form:null,
    dispatchEvent(e){if(options.navigateOnInput && e.type==='input') location.href='https://chatgpt.com/c/other';}};
  const scope={querySelectorAll:s=>s.includes('data-message-author-role')?turns:[]};
  const document={querySelector:s=>s==='main'?scope:s==='#prompt-textarea'?(options.noEditor||options.modern?null:editor):null,
    querySelectorAll:s=>s==='button'?(options.streaming?[stop,send]:[send]):s.includes('data-composer-markdown')&&options.modern&&!options.noEditor?[editor]:[]};
  class FakeEvent {constructor(type){this.type=type;}}
  let script=body;
  const bindings={
    'ChatDomScript.helpers':helpers,
    'JSONObject.quote(assistantText)':JSON.stringify('done'),
    'JSONObject.quote(state.lastUserText)':JSON.stringify('3'),
    'JSONObject.quote(state.lastUserKey)':JSON.stringify(''),
    'JSONObject.quote(state.lastAssistantKey)':JSON.stringify(''),
    'state.lastUserCount':'1',
    'state.lastAssistantCount':'1',
    'JSONObject.quote(profileUrl)':JSON.stringify(url)
  };
  for(const [key,value] of Object.entries(bindings)) {
    const placeholder = String.fromCharCode(36,123) + key + '}';
    assert.ok(script.includes(placeholder), 'Missing Kotlin interpolation: ' + key);
    script = script.split(placeholder).join(value);
  }
  assert.ok(!script.includes(String.fromCharCode(36,123)), 'Unresolved Kotlin interpolation');
  const result=JSON.parse(vm.runInNewContext(script,{document,location,URL,InputEvent:FakeEvent,Event:FakeEvent}));
  return {status:result.status,clicks,draft:editor.value};
}
test('eligible completed response clicks send once',()=>assert.deepEqual(fixture(),{status:'clicked',clicks:1,draft:'3'}));
test('wrong conversation never clicks',()=>assert.deepEqual(fixture({wrongChat:true}),{status:'conversation_changed',clicks:0,draft:''}));
test('manual draft is preserved',()=>assert.deepEqual(fixture({draft:'my draft'}),{status:'draft_present',clicks:0,draft:'my draft'}));
test('streaming never clicks',()=>assert.deepEqual(fixture({streaming:true}),{status:'streaming',clicks:0,draft:''}));
test('changed assistant response never clicks',()=>assert.deepEqual(fixture({answer:'changed'}),{status:'response_changed',clicks:0,draft:''}));
test('new user turn never clicks',()=>assert.deepEqual(fixture({newTurn:true}),{status:'response_changed',clicks:0,draft:''}));
test('missing composer never clicks',()=>assert.deepEqual(fixture({noEditor:true}),{status:'no_editor',clicks:0,draft:''}));
test('disabled or missing send rolls back inserted text',()=>{
  for(const options of [{disabled:true},{noSend:true},{duplicate:true}])
    assert.deepEqual(fixture(options),{status:'safety_check_failed',clicks:0,draft:''});
});
test('navigation during input never clicks',()=>assert.deepEqual(fixture({navigateOnInput:true}),{status:'safety_check_failed',clicks:0,draft:''}));
test('textarea draft uses value rather than stale innerText',()=>assert.equal(fixture({staleText:'stale'}).clicks,1));

test('different assistant count invalidates send decision',()=>assert.deepEqual(fixture({extraAssistant:true}),{status:'response_changed',clicks:0,draft:''}));

test('modern composer and explicit send label click once',()=>assert.deepEqual(fixture({modern:true}),{status:'clicked',clicks:1,draft:'3'}));
test('modern composer without send control rolls back',()=>assert.deepEqual(fixture({modern:true,noSend:true}),{status:'safety_check_failed',clicks:0,draft:''}));
