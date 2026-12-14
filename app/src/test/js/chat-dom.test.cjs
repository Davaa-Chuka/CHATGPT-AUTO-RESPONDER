const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

// Exercise the exact JavaScript bundled in the Kotlin source, with synthetic
// DOM fixtures. This is not a real-device or live ChatGPT browser test.
const kotlin = fs.readFileSync(path.join(__dirname, '../../main/java/mn/auto/responder/ChatDomScript.kt'), 'utf8');
const helpers = kotlin.match(/val helpers = """([\s\S]*?)"""\.trimIndent\(\)/)[1];
function node(attrs, text, opts = {}) {
  return {
    attrs, innerText: text, isConnected: opts.connected !== false,
    getAttribute(k) { return attrs[k] ?? null; },
    getClientRects() { return opts.hidden ? [] : [{}]; },
    closest(selector) {
      if(selector === '[aria-hidden="true"],[hidden]') return opts.ariaHidden ? this : null;
      const attr=selector.slice(1,-1);
      if(this.getAttribute(attr)!==null) return this;
      if(opts.ancestor && Object.hasOwn(opts.ancestor,attr))
        return {getAttribute:k=>opts.ancestor[k]??null};
      return null;
    },
    contains(other) { return (opts.children || []).includes(other); },
    querySelectorAll(selector) {
      return selector === 'a[href]' ? (opts.links || []).map(href => ({href})) : [];
    }
  };
}
function matches(e, selector) {
  return selector.split(',').some(s => {
    if (s === '[class~="group/user-message"]') return (e.getAttribute('class') || '').split(/\s+/).includes('group/user-message');
    if (s === '[data-chatgpt-assistant-response][data-final-response]') return e.getAttribute('data-chatgpt-assistant-response') !== null && e.getAttribute('data-final-response') !== null;
    const match = s.match(/^\[([^=]+)="([^"]+)"\]$/);
    if (!match) throw Error('Unexpected selector ' + s);
    return e.getAttribute(match[1]) === match[2];
  });
}
function detect(nodes) {
  const scope = { querySelectorAll: s => nodes.filter(e => matches(e,s)) };
  const document = {querySelector: () => scope};
  return JSON.parse(vm.runInNewContext(helpers + '\nconst r=readTurns();JSON.stringify({users:r.users.length,assistants:r.assistants.length,lastRole:r.lastRole,source:r.source,text:messageText(r.assistants.at(-1)),keys:r.ordered.map(turnKey)})', {document}));
}
const author = (role,text,opts) => node({'data-message-author-role':role},text,opts);
const turn = (role,text,opts) => node({'data-turn':role},text,opts);
const testid = (role,text,opts) => node({'data-testid':role+'-message'},text,opts);
test('primary roles distinguish assistant and user',()=>{
  const r=detect([author('user','3'),author('assistant','  done   now ')]);
  assert.deepEqual([r.users,r.assistants,r.lastRole,r.text],[1,1,'assistant','done now']);
});
test('explicit data-turn fallback',()=>{
  const r=detect([turn('user','3'),turn('assistant','done')]);
  assert.equal(r.lastRole,'assistant');
  assert.match(r.source,/data-turn/);
});
test('explicit test-id fallback',()=>{
  const r=detect([testid('user','3'),testid('assistant','done')]);
  assert.match(r.source,/data-testid/);
});
test('unknown roles fail closed',()=>{
  const r=detect([node({},'3'),node({},'answer')]);
  assert.equal(r.lastRole,'');
});
test('a final user message is not a completed assistant turn',()=>{
  const r=detect([author('user','3'),author('assistant','old'),author('user','3')]);
  assert.equal(r.lastRole,'user');
});
test('nested role marker is counted only once',()=>{
  const child=author('assistant','done');
  const r=detect([author('user','3'),author('assistant','done',{children:[child]}),child]);
  assert.equal(r.assistants,1);
});
test('hidden or detached messages are excluded',()=>{
  const r=detect([author('user','3'),author('assistant','done'),author('user','hidden',{hidden:true}),author('user','detached',{connected:false}),author('user','aria hidden',{ariaHidden:true})]);
  assert.equal(r.users,1);
  assert.equal(r.lastRole,'assistant');
});
test('actual APK anchor URL is included in reply text',()=>{
  const r=detect([author('user','3'),author('assistant','Download',{links:['https://example.com/app.apk']})]);
  assert.match(r.text,/app\.apk$/);
});
test('partial primary selector does not hide complete fallback',()=>{
  const r=detect([author('user','3'),turn('user','3'),turn('assistant','done')]);
  assert.equal(r.lastRole,'assistant');
  assert.match(r.source,/data-turn/);
});
test('conflicting complete selectors fail closed',()=>{
  const r=detect([author('user','3'),author('assistant','done'),turn('user','3'),turn('assistant','done'),turn('user','new question')]);
  assert.equal(r.lastRole,'');
});

test('observed current DOM identifies explicit user and final response',()=>{
  const r=detect([node({class:'group/user-message flex'},'3'),node({'data-chatgpt-assistant-response':'','data-final-response':''},'done')]);
  assert.deepEqual([r.users,r.assistants,r.lastRole,r.text],[1,1,'assistant','done']);
});
test('observed current DOM excludes unfinished response',()=>{
  const r=detect([node({class:'group/user-message flex'},'3'),node({'data-chatgpt-assistant-response':''},'working')]);
  assert.equal(r.lastRole,'user');
  assert.equal(r.assistants,0);
});

test('observed modern content-unit attributes distinguish user and assistant',()=>{
  const r=detect([
    node({class:'group/user-message flex'},'3',{ancestor:{'data-content-search-unit-key':'u-123','data-turn-key':'shared'}}),
    node({'data-chatgpt-assistant-response':'','data-final-response':'','data-content-search-unit-key':'a-456'},'done',{ancestor:{'data-turn-key':'shared'}})
  ]);
  assert.deepEqual(r.keys,['v2:user:data-content-search-unit-key:u-123','v2:assistant:data-content-search-unit-key:a-456']);
});
test('shared turn key is role-qualified without inventing missing keys',()=>{
  const r=detect([author('user','3',{ancestor:{'data-turn-key':'same'}}),author('assistant','done',{ancestor:{'data-turn-key':'same'}})]);
  assert.deepEqual(r.keys,['v2:user:data-turn-key:same','v2:assistant:data-turn-key:same']);
  assert.deepEqual(detect([author('user','3'),author('assistant','done')]).keys,['','']);
});
