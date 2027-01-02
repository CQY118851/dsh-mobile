(function(){
  try{
    if(window.__dshmUiInstalled){
      if(window.__dshmUiApply) window.__dshmUiApply();
      return;
    }
    window.__dshmUiInstalled = true;
    var STYLE_ID = 'dshm-mobile-ui-style';
    var CSS = `
@media (max-width:767px){
  [data-shortcut-modal="settings"]{position:relative!important;display:flex!important;flex-direction:column!important;width:100vw!important;max-width:none!important;height:100%!important;max-height:none!important;border-radius:0!important;overflow:hidden!important;padding:0!important;margin:0!important;background:var(--dsw-alias-bg-layer-2,#fff)!important;}
  [data-shortcut-modal="settings"][data-dshm-detail="1"]::before{content:"";position:absolute;top:0;left:0;right:0;height:56px;background:var(--dsw-alias-bg-layer-2,#fff);z-index:5;pointer-events:none;}
  [data-shortcut-modal="settings"] > [class*="_navTitle"]{order:1;flex:none!important;display:block!important;height:auto!important;padding:18px 64px 8px 20px!important;margin:0!important;font-size:22px!important;line-height:30px!important;white-space:nowrap!important;overflow:hidden!important;text-overflow:ellipsis!important;}
  [data-shortcut-modal="settings"] > [class*="_header"]{position:absolute!important;top:0!important;right:0!important;left:auto!important;width:auto!important;height:56px!important;padding:16px 12px 0 0!important;background:transparent!important;z-index:7!important;display:flex!important;align-items:flex-start!important;justify-content:flex-end!important;}
  [data-shortcut-modal="settings"] > nav{order:2;flex:1 1 auto!important;min-height:0!important;width:100%!important;max-width:none!important;overflow-y:auto!important;overflow-x:hidden!important;padding:0!important;border-right:none!important;display:block!important;}
  [data-shortcut-modal="settings"] > nav [class*="_navList"]{display:flex!important;flex-direction:column!important;gap:4px!important;width:100%!important;box-sizing:border-box!important;padding:8px 12px 24px!important;overflow:visible!important;}
  [data-shortcut-modal="settings"] > nav [class*="_navCell"]{flex:0 0 auto!important;width:100%!important;min-width:0!important;height:52px!important;box-sizing:border-box!important;justify-content:flex-start!important;gap:12px!important;padding:0 12px!important;border-radius:12px!important;font-size:16px!important;line-height:24px!important;}
  [data-shortcut-modal="settings"] > nav [class*="_navLabel"]{flex:1 1 auto!important;min-width:0!important;white-space:normal!important;}
  [data-shortcut-modal="settings"] > [class*="_options"]{order:2;flex:1 1 auto!important;min-height:0!important;width:100%!important;max-width:none!important;box-sizing:border-box!important;padding:0 16px 28px!important;overflow-y:auto!important;overflow-x:hidden!important;}
  [data-shortcut-modal="settings"][data-dshm-detail="0"] > [class*="_options"]{display:none!important;}
  [data-shortcut-modal="settings"][data-dshm-detail="1"] > nav,
  [data-shortcut-modal="settings"][data-dshm-detail="1"] > [class*="_navTitle"]{display:none!important;}
  [data-shortcut-modal="settings"][data-dshm-detail="1"] > [class*="_options"]{display:block!important;padding-top:60px!important;}
  [data-dshm-settings-bar]{position:absolute;top:0;left:0;height:56px;max-width:calc(100% - 64px);display:none;align-items:center;gap:2px;padding:8px 0;box-sizing:border-box;background:var(--dsw-alias-bg-layer-2,#fff);z-index:6;}
  [data-shortcut-modal="settings"][data-dshm-detail="1"] > [data-dshm-settings-bar]{display:flex;}
}
[data-composer-dock]{display:block!important;text-align:center!important;max-width:100%!important;padding:0 2px 1px!important;}
[data-composer-dock] dialog,[data-composer-dock] [role="dialog"]{text-align:start!important;font-size:13px!important;line-height:20px!important;}
[data-composer-dock] > [hidden],
[data-composer-dock] > [style*="display:none"],
[data-composer-dock] > [style*="display: none"]{display:none!important;}
[data-composer-dock] *:not(dialog):not([role="dialog"]):not(dialog *):not([role="dialog"] *){display:inline!important;font-size:12px!important;line-height:18px!important;white-space:normal!important;overflow-wrap:anywhere!important;word-break:break-word!important;}
[data-composer-dock] button:not(dialog):not([role="dialog"]):not(dialog *):not([role="dialog"] *){display:contents!important;height:auto!important;padding:0!important;margin:0!important;min-width:0!important;max-width:none!important;white-space:normal!important;vertical-align:baseline!important;align-items:baseline!important;}
[data-composer-dock] svg:not(dialog):not([role="dialog"]):not(dialog *):not([role="dialog"] *){display:inline-block!important;width:12px!important;height:12px!important;vertical-align:-2px!important;margin:0 2px 0 0!important;}
[data-composer-dock] [data-composer-stat]{display:inline!important;padding:0 2px!important;flex:none!important;}
[data-composer-dock] [data-composer-stat] .pill,
[data-composer-dock] [data-composer-stat] .label{display:inline!important;overflow:visible!important;text-overflow:clip!important;max-width:none!important;min-width:0!important;}
[data-composer-dock] [data-composer-stat] .sep{margin:0 2px!important;}
[data-composer-dock] .dshsc_anchor,
[data-composer-dock] .dshsc_label{display:inline!important;flex:none!important;max-width:none!important;min-width:0!important;overflow:visible!important;text-overflow:clip!important;}
[data-composer-dock] .dshsc_pill{display:contents!important;flex:none!important;max-width:none!important;min-width:0!important;overflow:visible!important;text-overflow:clip!important;}
[data-composer-dock] .dshsc_anchor{padding:0 2px!important;}
[data-composer-dock] .dshsc_model{margin-left:3px!important;}
[data-composer-dock] .cm-dl{display:inline!important;width:auto!important;max-width:none!important;flex:none!important;}
[data-composer-dock] .cm-dp{display:contents!important;}
[data-composer-dock] .cm-dl{padding:0 2px!important;}
[data-composer-dock] > span{display:inline!important;padding:0 2px!important;}
[data-composer-dock] > span > button{display:contents!important;}
`;
    function installStyle(){
      try{
        if(document.getElementById(STYLE_ID)) return;
        var s=document.createElement('style');
        s.id=STYLE_ID;
        s.textContent=CSS;
        (document.head||document.documentElement).appendChild(s);
      }catch(e){}
    }
    function hasClassToken(el,name){
      try{
        var c=' '+(el&&el.getAttribute?el.getAttribute('class')||'':'')+' ';
        return c.indexOf(' '+name+' ')>=0 || c.indexOf('_'+name+' ')>=0;
      }catch(e){return false;}
    }
    function directChildByClass(panel,name){
      try{
        if(!panel) return null;
        for(var i=0;i<panel.children.length;i++){
          var ch=panel.children[i];
          if(hasClassToken(ch,name)) return ch;
        }
      }catch(e){}
      return null;
    }
    function isMobile(){
      try{return window.matchMedia('(max-width:767px)').matches;}catch(e){return window.innerWidth<=767;}
    }
    function setDetail(panel,on,label){
      try{
        panel.setAttribute('data-dshm-detail',on?'1':'0');
        if(label) panel.setAttribute('data-dshm-section',label);
        var title=panel.querySelector('[data-dshm-settings-title]');
        if(title) title.textContent=label||panel.getAttribute('data-dshm-section')||'';
        if(on){
          var opt=directChildByClass(panel,'options');
          if(opt){try{opt.scrollTop=0;}catch(e){}}
        }
      }catch(e){}
    }
    function ensureBar(panel){
      try{
        if(!panel||panel.querySelector('[data-dshm-settings-bar]')) return;
        var bar=document.createElement('div');
        bar.setAttribute('data-dshm-settings-bar','1');
        var b=document.createElement('button');
        b.type='button';
        b.setAttribute('data-dshm-settings-back','1');
        b.style.cssText='display:flex;align-items:center;gap:2px;height:40px;padding:0 8px;border:none;background:none;color:var(--dsw-alias-label-primary,#1f2328);font-size:16px;font-weight:500;font-family:inherit;cursor:pointer;-webkit-tap-highlight-color:transparent;';
        b.innerHTML='<span style="font-size:24px;line-height:1;margin-top:-2px">\u2039</span><span>\u8fd4\u56de</span>';
        var t=document.createElement('span');
        t.setAttribute('data-dshm-settings-title','1');
        t.style.cssText='font-size:16px;font-weight:500;color:var(--dsw-alias-label-primary,#1f2328);overflow:hidden;text-overflow:ellipsis;white-space:nowrap;max-width:58vw;';
        bar.appendChild(b);
        bar.appendChild(t);
        bar.addEventListener('click',function(e){
          try{
            var target=e.target;
            if(target&&target.closest&&target.closest('[data-dshm-settings-back]')){
              e.preventDefault();e.stopPropagation();e.stopImmediatePropagation();
              setDetail(panel,false,'');
            }
          }catch(_){}
        },true);
        panel.appendChild(bar);
      }catch(e){}
    }
    function mount(panel){
      try{
        ensureBar(panel);
        if(!panel||panel.getAttribute('data-dshm-mounted')==='1') return;
        panel.setAttribute('data-dshm-mounted','1');
        panel.setAttribute('data-dshm-detail','0');
        panel.addEventListener('click',function(e){
          try{
            var target=e.target;
            if(target&&target.closest&&target.closest('[data-dshm-extra-cell]')) return;
            var cell=target&&target.closest?target.closest('button[class*="_navCell"],[class*="_navCell"]'):null;
            if(!cell||!panel.contains(cell)) return;
            var label=String(cell.innerText||cell.textContent||'').replace(/\s+/g,' ').trim();
            setTimeout(function(){
              try{ if(panel.parentNode) setDetail(panel,true,label); }catch(_){}
            },0);
          }catch(_){}
        },true);
      }catch(e){}
    }
    function ensureExtraEntries(panel){
      try{
        if(!panel) return;
        var nav=panel.querySelector('nav [class*="_navList"]');
        if(!nav) return;
        var cells=nav.querySelectorAll('button[class*="_navCell"]');
        if(!cells||!cells.length) return;
        var base=cells[cells.length-1];
        var defs=[
          {attr:'data-dshm-adb-cell',label:'ADB \u6865',icon:'<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="5" y="2" width="14" height="20" rx="3"/><path d="M9 7h6M9 11h6M10 17h4"/></svg>',
            run:function(){
              if(window.DSHMobile&&window.DSHMobile.openAdbSettings) window.DSHMobile.openAdbSettings();
              else alert('\u5f53\u524d\u7248\u672c\u4e0d\u652f\u6301 ADB \u6865\u8bbe\u7f6e');
            }},
          {attr:'data-dshm-termux-cell',label:'Termux',icon:'<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4" width="18" height="16" rx="3"/><path d="m7 9 3 3-3 3M12 15h5"/></svg>',
            run:function(){
              if(window.DSHMobile&&window.DSHMobile.openTermuxSettings) window.DSHMobile.openTermuxSettings();
              else alert('\u5f53\u524d\u7248\u672c\u4e0d\u652f\u6301 Termux \u8bbe\u7f6e');
            }},
          {attr:'data-dshm-prompt-cell',label:'\u7cfb\u7edf\u63d0\u793a\u8bcd',icon:'<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 20h4l11-11-4-4L4 16v4Z"/><path d="m13.5 6.5 4 4"/></svg>',
            run:function(){
              if(window.DSHMobile&&window.DSHMobile.openSystemPromptSettings) window.DSHMobile.openSystemPromptSettings();
              else alert('\u5f53\u524d\u7248\u672c\u4e0d\u652f\u6301\u7cfb\u7edf\u63d0\u793a\u8bcd\u8bbe\u7f6e');
            }},
          {attr:'data-dshm-update-cell',label:'\u8f6f\u4ef6\u66f4\u65b0',icon:'<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M21 12a9 9 0 1 1-2.64-6.36"/><path d="M21 3v6h-6"/></svg>',
            run:function(){
              if(window.DSHMobile&&window.DSHMobile.checkForUpdate) window.DSHMobile.checkForUpdate();
              else alert('\u5f53\u524d\u7248\u672c\u4e0d\u652f\u6301\u5e94\u7528\u66f4\u65b0');
            }}
        ];
        defs.forEach(function(def){
          try{
            if(nav.querySelector('['+def.attr+']')) return;
            var b=base.cloneNode(true);
            b.removeAttribute('aria-current');
            b.removeAttribute('data-modal-autofocus');
            b.removeAttribute('data-dsh-automatic-focus');
            b.removeAttribute('data-dsh-pointer-focus');
            b.setAttribute('data-dshm-extra-cell','1');
            b.setAttribute(def.attr,'1');
            var label=b.querySelector('[class*="_navLabel"]');
            if(label) label.textContent=def.label;
            var icon=b.querySelector('[class*="_navIcon"]');
            if(icon) icon.innerHTML=def.icon;
            b.addEventListener('click',function(ev){
              try{ev.preventDefault();ev.stopPropagation();ev.stopImmediatePropagation();}catch(_){}
              if(Date.now()<(b.__dshmReadyAt||0)) return;
              try{def.run();}catch(_){}
            },true);
            b.__dshmReadyAt=Date.now()+800;
            nav.appendChild(b);
          }catch(_){}
        });
      }catch(e){}
    }
    function closePanel(panel){
      try{
        var b=panel.querySelector('button[class*="_close"]')||panel.querySelector('[class*="_header"] button');
        if(b){b.click();return true;}
      }catch(e){}
      return false;
    }
    window.__dshmSettingsBack=function(){
      try{
        if(!isMobile()) return false;
        var p=document.querySelector('[data-shortcut-modal="settings"]');
        if(!p) return false;
        if(p.getAttribute('data-dshm-detail')==='1'){
          setDetail(p,false,'');
          return true;
        }
        if(closePanel(p)) return true;
        return false;
      }catch(e){return false;}
    };
    window.__dshmOpenSettings=function(){
      try{
        if(document.querySelector('[data-shortcut-modal="settings"]')) return true;
        var buttons=document.querySelectorAll('button,[role=button],a');
        for(var i=0;i<buttons.length;i++){
          var b=buttons[i];
          var txt=String(b.innerText||b.textContent||'').trim();
          var al=String(b.getAttribute('aria-label')||'').trim();
          if(txt==='\u8bbe\u7f6e'||al==='\u8bbe\u7f6e'||al==='\u6253\u5f00\u8bbe\u7f6e'){
            b.click();
            return true;
          }
        }
        return false;
      }catch(e){return false;}
    };
    function scan(){
      installStyle();
      try{
        var panels=document.querySelectorAll('[data-shortcut-modal="settings"]');
        for(var i=0;i<panels.length;i++){ mount(panels[i]); ensureExtraEntries(panels[i]); }
      }catch(e){}
    }
    window.__dshmUiApply=scan;
    try{
      if(!window.__dshmUiObserver){
        window.__dshmUiObserver=true;
        try{new MutationObserver(function(){scan();}).observe(document.documentElement,{childList:true,subtree:true});}catch(e){}
        try{window.addEventListener('resize',scan);}catch(e){}
        setInterval(scan,1500);
      }
    }catch(e){}
    scan();
    try{
      if(!window.__dshmAutoUpdateAsked){
        window.__dshmAutoUpdateAsked=true;
        setTimeout(function(){try{if(window.DSHMobile&&window.DSHMobile.autoCheckUpdate)window.DSHMobile.autoCheckUpdate();}catch(e){}},4000);
      }
    }catch(e){}
    try{console.log('dsh-mobile-ui armed');}catch(e){}
  }catch(e){}
})();
