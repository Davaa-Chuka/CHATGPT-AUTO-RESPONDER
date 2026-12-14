package mn.auto.responder

/**
 * Shared, explicit-role-only DOM extraction for inspection, send and verification.
 * No guessing based on message text, colours or alternating element positions.
 */
object ChatDomScript {
    val helpers = """
        const norm=e=>(e?.innerText||e?.textContent||'').replace(/\s+/g,' ').trim();
        const messageText=e=>e?norm(e)+[...e.querySelectorAll('a[href]')].map(a=>' '+a.href).join(''):'';
        const visible=e=>e.isConnected && e.getClientRects().length>0 &&
          !e.closest('[aria-hidden="true"],[hidden]');
        const turnKey=e=>{
          if(!e) return '';
          const role=e.getAttribute('data-message-author-role')||e.getAttribute('data-turn')||
            (e.getAttribute('data-testid')==='user-message'?'user':e.getAttribute('data-testid')==='assistant-message'?'assistant':
            (e.getAttribute('data-chatgpt-assistant-response')!==null?'assistant':
              (e.getAttribute('class')||'').split(/\s+/).includes('group/user-message')?'user':''));
          if(role!=='user' && role!=='assistant') return '';
          // Prefer the explicit content unit. A shared parent turn identifier
          // alone cannot distinguish a user and an assistant message.
          for(const attr of ['data-content-search-unit-key','data-message-id','data-turn-key']){
            const value=e.closest('['+attr+']')?.getAttribute?.(attr)?.trim();
            if(value) return 'v2:'+role+':'+attr+':'+value;
          }
          return '';
        };
        const roots=[
          {selector:'[data-message-author-role="user"],[data-message-author-role="assistant"]',role:e=>e.getAttribute('data-message-author-role')},
          {selector:'[data-turn="user"],[data-turn="assistant"]',role:e=>e.getAttribute('data-turn')},
          {selector:'[data-testid="user-message"],[data-testid="assistant-message"]',role:e=>e.getAttribute('data-testid')==='user-message'?'user':'assistant'},
          {selector:'[class~="group/user-message"],[data-chatgpt-assistant-response][data-final-response]',role:e=>e.getAttribute('data-chatgpt-assistant-response')!==null?'assistant':'user'}
        ];
        const readTurns=()=>{
          const scope=document.querySelector('main')||document;
          const matches=[];
          for(const candidate of roots){
            const all=[...scope.querySelectorAll(candidate.selector)].filter(visible);
            const outer=all.filter(e=>!all.some(other=>other!==e && other.contains(e)));
            const users=outer.filter(e=>candidate.role(e)==='user');
            const assistants=outer.filter(e=>candidate.role(e)==='assistant');
            if(users.length && (assistants.length || outer.length===1))
              matches.push({users,assistants,ordered:outer,lastRole:candidate.role(outer[outer.length-1]),source:candidate.selector});
          }
          const empty={users:[],assistants:[],ordered:[],lastRole:'',source:''};
          const complete=matches.filter(m=>m.assistants.length>0);
          const best=complete[0]||matches[0];
          if(!best) return empty;
          // A partial selector must not mask an explicitly marked completed conversation.
          // Conflicting complete views are unsafe: do not infer which one is correct.
          if(complete.some(m=>m.users.length!==best.users.length ||
              m.assistants.length!==best.assistants.length || m.lastRole!==best.lastRole ||
              norm(m.users[m.users.length-1])!==norm(best.users[best.users.length-1])))
            return empty;
          return best;
        };
    """.trimIndent()
}
