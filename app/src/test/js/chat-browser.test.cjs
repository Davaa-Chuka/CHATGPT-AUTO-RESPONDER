const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {execFileSync} = require('node:child_process');

// Real Chromium DOM and event handling, local HTML only; never connects to ChatGPT.
const dir = path.join(__dirname,'../../main/java/mn/auto/responder');
const helpers = fs.readFileSync(path.join(dir,'ChatDomScript.kt'),'utf8')
  .match(/val helpers = """([\s\S]*?)"""\.trimIndent\(\)/)[1];
const source = fs.readFileSync(path.join(dir,'ChatSendScript.kt'),'utf8');
let body = source.match(/fun build\([^]*?\): String = """([\s\S]*?)"""/)[1];
const url = 'https://chatgpt.com/c/test-chat';
const bindings = {
  'ChatDomScript.helpers':helpers,
  'JSONObject.quote(assistantText)':JSON.stringify('done'),
  'JSONObject.quote(state.lastUserText)':JSON.stringify('3'),
  'JSONObject.quote(state.lastUserKey)':JSON.stringify(''),
    'JSONObject.quote(state.lastAssistantKey)':JSON.stringify(''),
    'state.lastUserCount':'1',
  'state.lastAssistantCount':'1',
  'JSONObject.quote(profileUrl)':JSON.stringify(url)
};
for(const [key,value] of Object.entries(bindings)){
  const token=String.fromCharCode(36,123)+key+'}';
  assert.ok(body.includes(token),key);
  body=body.split(token).join(value);
}
assert.ok(!body.includes(String.fromCharCode(36,123)));
function fixture(options={}){
  const folder=fs.mkdtempSync(path.join(os.tmpdir(),'chat-browser-'));
  try{
    const html='<!doctype html><meta charset="utf-8">'+
      (options.modern?'<main><div class="group/user-message flex">3</div><div data-chatgpt-assistant-response data-final-response><div data-response-body>done</div></div></main><div data-composer-body>':'<main><div data-message-author-role="user">3</div><div data-message-author-role="assistant">done</div></main><form>')+
      (options.modern?'<div class="ProseMirror" data-composer-markdown role="textbox" contenteditable="true" style="min-height:24px">'+(options.draft||'')+'</div>':options.editable?'<div id="prompt-textarea" contenteditable="true" style="min-height:24px">'+(options.draft||'')+'</div>':'<textarea id="prompt-textarea">'+(options.draft||'')+'</textarea>')+
      '<button type="button" '+(options.modern?'aria-label="Send prompt"':'data-testid="send-button"')+' '+(options.disabled?'disabled':'')+'>Send</button>'+(options.modern?'<button aria-label="Start Voice">Voice</button></div>':'</form>')+
      (options.streaming?'<button data-testid="stop-button">Stop</button>':'')+
      '<pre id="result"></pre><script>'+
      'let clicks=0;const editor=document.querySelector("#prompt-textarea,[data-composer-markdown]");const button=document.querySelector("[data-testid=send-button],[aria-label=\\\"Send prompt\\\"]");'+
      'button.addEventListener("click",()=>{clicks++});'+
      (options.enableOnInput?'button.disabled=true;editor.addEventListener("input",()=>{button.disabled=false});':'')+
      // Supply only the fixture URL, keeping native URL parsing, DOM and events.
      'const fixtureLocation={href:'+JSON.stringify(options.wrongChat?'https://chatgpt.com/c/other':url)+'};'+
      'try{const result=JSON.parse((function(location){return '+body+'})(fixtureLocation));'+
      'document.getElementById("result").textContent=JSON.stringify({status:result.status,clicks,draft:editor.tagName==="TEXTAREA"?editor.value:editor.innerText});}'+
      'catch(e){document.getElementById("result").textContent=JSON.stringify({error:String(e)});}</script>';
    const file=path.join(folder,'fixture.html');
    fs.writeFileSync(file,html);
    const browser=process.env.CHROME_BIN||'google-chrome';
    const output=execFileSync(browser,['--headless','--no-sandbox','--disable-dev-shm-usage','--disable-gpu','--no-first-run','--no-default-browser-check','--disable-background-networking','--user-data-dir='+path.join(folder,'profile'),'--dump-dom','file://'+file],{encoding:'utf8',timeout:20000,stdio:['ignore','pipe','pipe']});
    const match=output.match(/<pre id="result">([^<]*)<\/pre>/);
    assert.ok(match,'Missing browser result');
    return JSON.parse(match[1].replaceAll('&amp;','&').replaceAll('&lt;','<').replaceAll('&gt;','>'));
  }finally{fs.rmSync(folder,{recursive:true,force:true});}
}
test('real textarea receives one click',()=>assert.deepEqual(fixture(),{status:'clicked',clicks:1,draft:'3'}));
test('real contenteditable receives one click',()=>assert.deepEqual(fixture({editable:true}),{status:'clicked',clicks:1,draft:'3'}));
test('real input event enables send',()=>assert.deepEqual(fixture({enableOnInput:true}),{status:'clicked',clicks:1,draft:'3'}));
test('real disabled button rolls back input',()=>assert.deepEqual(fixture({disabled:true}),{status:'safety_check_failed',clicks:0,draft:''}));
test('real manual draft stays unchanged',()=>assert.deepEqual(fixture({editable:true,draft:'manual draft'}),{status:'draft_present',clicks:0,draft:'manual draft'}));
test('real DOM streaming prevents send',()=>assert.deepEqual(fixture({streaming:true}),{status:'streaming',clicks:0,draft:''}));
test('wrong fixture URL prevents send',()=>assert.deepEqual(fixture({wrongChat:true}),{status:'conversation_changed',clicks:0,draft:''}));

test('modern observed DOM and editable composer send exactly once',()=>assert.deepEqual(fixture({modern:true,enableOnInput:true}),{status:'clicked',clicks:1,draft:'3'}));
test('modern manual draft is preserved',()=>assert.deepEqual(fixture({modern:true,draft:'manual draft'}),{status:'draft_present',clicks:0,draft:'manual draft'}));
test('modern disabled send undoes its own insertion',()=>assert.deepEqual(fixture({modern:true,disabled:true}),{status:'safety_check_failed',clicks:0,draft:''}));
