package mn.auto.responder

import org.json.JSONObject

/** One production send script shared with browser and Android fixture tests. */
object ChatSendScript {
    fun build(profileUrl: String, state: ProfileMessageState, assistantText: String): String = """(function(){
          const buttons=[...document.querySelectorAll('button')];
          const label=b=>[b.getAttribute('aria-label'),b.getAttribute('title'),b.innerText,b.getAttribute('data-testid')].join(' ').toLowerCase();
          const streaming=buttons.some(b=>{const t=label(b);return t.includes('stop generating')||t.includes('stop streaming')||t.includes('stop-button');});
          if(streaming) return JSON.stringify({status:'streaming'});
          ${ChatDomScript.helpers}
          const legacyEditor=document.querySelector('#prompt-textarea');
          const modernEditors=legacyEditor?[]:[...document.querySelectorAll('[data-composer-markdown][contenteditable="true"][role="textbox"]')].filter(visible);
          const editor=legacyEditor||(modernEditors.length===1?modernEditors[0]:null);
          if(!editor || !visible(editor) || !(editor.isContentEditable || editor.tagName==='TEXTAREA'))
            return JSON.stringify({status:'no_editor'});
          const readDraft=e=>(e.tagName==='TEXTAREA'?e.value:e.innerText||e.textContent||'').trim();
          const draft=readDraft(editor);
          if(draft.length>0) return JSON.stringify({status:'draft_present'});
          const expectedUserKey=${JSONObject.quote(state.lastUserKey)};
          const expectedAssistantKey=${JSONObject.quote(state.lastAssistantKey)};
          const identityMatches=t=>expectedUserKey||expectedAssistantKey?
            !!expectedUserKey && !!expectedAssistantKey &&
            turnKey(t.users[t.users.length-1])===expectedUserKey &&
            turnKey(t.assistants[t.assistants.length-1])===expectedAssistantKey:
            t.users.length===${state.lastUserCount} &&
            (${state.lastAssistantCount}<0 || t.assistants.length===${state.lastAssistantCount});
          const turns=readTurns();
          const latestText=messageText(turns.assistants[turns.assistants.length-1]);
          const lastUser=norm(turns.users[turns.users.length-1]);
          if(turns.lastRole!=='assistant' || latestText!==${JSONObject.quote(assistantText)} ||
             lastUser!==${JSONObject.quote(state.lastUserText)} || !identityMatches(turns))
            return JSON.stringify({status:'response_changed'});
          // No timer: revalidate the current URL, composer and streaming state,
          // populate the composer, and click in one synchronous JS task.
          const currentUrl=new URL(location.href);
          const expectedUrl=new URL(${JSONObject.quote(profileUrl)});
          const effectivePort=u=>u.port || '443';
          const normalizedPath=u=>u.pathname.replace(/\/+$/,'');
          if(currentUrl.protocol!=='https:' || expectedUrl.protocol!=='https:' ||
             currentUrl.username!=='' || currentUrl.password!=='' || currentUrl.hash!=='' ||
             currentUrl.hostname.toLowerCase()!==expectedUrl.hostname.toLowerCase() ||
             effectivePort(currentUrl)!==effectivePort(expectedUrl) ||
             normalizedPath(currentUrl)!==normalizedPath(expectedUrl))
            return JSON.stringify({status:'conversation_changed'});
          editor.focus();
          if(editor.isContentEditable && !legacyEditor){
            // ProseMirror needs a real editing transaction, not a raw textContent mutation.
            if(typeof document.execCommand!=='function' || !document.execCommand('insertText',false,'3'))
              return JSON.stringify({status:'editor_input_failed'});
          }
          else if(editor.isContentEditable){ editor.textContent='3'; }
          else {
            const proto=Object.getPrototypeOf(editor);
            const setter=Object.getOwnPropertyDescriptor(proto,'value')?.set;
            if(setter) setter.call(editor,'3'); else editor.value='3';
          }
          editor.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:'3'}));
          editor.dispatchEvent(new Event('change',{bubbles:true}));
          const currentDraft=readDraft(editor);
          const currentButtons=[...document.querySelectorAll('button')];
          const nowStreaming=currentButtons.some(b=>{const t=label(b);return t.includes('stop generating')||t.includes('stop streaming')||t.includes('stop-button');});
          const composer=editor.closest('[data-composer-body]')||editor.closest('form');
          const sendCandidates=[...(composer||document).querySelectorAll('button[data-testid="send-button"]')].filter(visible);
          if(composer){
            for(const b of composer.querySelectorAll('button[aria-label="Send prompt"],button[aria-label="Send message"]')){
              if(visible(b)&&!sendCandidates.includes(b)) sendCandidates.push(b);
            }
          }
          const currentSend=sendCandidates.length===1?sendCandidates[0]:null;
          const finalTurns=readTurns();
          const sameFinalResponse=finalTurns.lastRole==='assistant' &&
            identityMatches(finalTurns) &&
            norm(finalTurns.users[finalTurns.users.length-1])===${JSONObject.quote(state.lastUserText)} &&
            messageText(finalTurns.assistants[finalTurns.assistants.length-1])===${JSONObject.quote(assistantText)};
          if(location.href!==currentUrl.href || !sameFinalResponse ||
             !editor.isConnected || currentDraft!=='3' || nowStreaming || !currentSend ||
             !currentSend.isConnected || currentSend.disabled || currentSend.getAttribute('aria-disabled')==='true'){
            // The composer was empty before this task, so remove only the text
            // inserted by this task if the final safety check fails.
            if(editor.isConnected && currentDraft==='3'){
              if(editor.isContentEditable && !legacyEditor){
                if(!document.execCommand('undo',false,null) || readDraft(editor)!=='')
                  return JSON.stringify({status:'draft_cleanup_failed'});
              }
              else if(editor.isContentEditable) editor.textContent='';
              else {
                const proto=Object.getPrototypeOf(editor);
                const setter=Object.getOwnPropertyDescriptor(proto,'value')?.set;
                if(setter) setter.call(editor,''); else editor.value='';
              }
              editor.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'deleteContentBackward',data:null}));
              editor.dispatchEvent(new Event('change',{bubbles:true}));
            }
            return JSON.stringify({status:'safety_check_failed'});
          }
          currentSend.click();
          return JSON.stringify({status:'clicked'});
        })()"""
}
