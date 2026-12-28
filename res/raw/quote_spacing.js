(function(){
  try{
    if(window.__dshQuoteSpacing)return;
    window.__dshQuoteSpacing=true;
    var pending=false;
    function bounds(s){
      var top=0,bottom=window.innerHeight;
      for(var n=s.parentElement;n&&n!==document.body;n=n.parentElement){
        try{
          var st=getComputedStyle(n);
          if(/(auto|scroll|hidden|clip)/.test(st.overflowY)){
            var r=n.getBoundingClientRect();
            if(r.height>0){top=Math.max(top,r.top);bottom=Math.min(bottom,r.bottom);}
          }
        }catch(e){}
      }
      var seat=document.querySelector('[data-composer-seat]');
      if(seat){
        var cr=seat.getBoundingClientRect();
        if(cr.height>0&&cr.top>top&&cr.top<bottom)bottom=Math.min(bottom,cr.top);
      }
      return {top:top,bottom:bottom};
    }
    function visibleRects(sel,b){
      if(!sel||sel.rangeCount!==1||sel.isCollapsed)return null;
      var rs=sel.getRangeAt(0).getClientRects();
      var first=null,last=null;
      for(var i=0;i<rs.length;i++){
        var r=rs[i];
        if(!(r.width>0&&r.height>0))continue;
        if(r.bottom<=b.top||r.top>=b.bottom)continue;
        if(!first)first=r;
        last=r;
      }
      return first&&last?{first:first,last:last}:null;
    }
    function apply(){
      try{
        var s=document.querySelector('[data-text-interaction-surface]');
        if(!s)return;
        var bar=s.querySelector('[data-selection-action-bar]');
        if(!bar)return;
        var st=getComputedStyle(s);
        if(st.visibility==='hidden'||st.display==='none')return;
        var bnd=bounds(s);
        var vis=visibleRects(window.getSelection(),bnd);
        if(!vis)return;
        var br=bar.getBoundingClientRect();
        var cur=parseFloat(bar.getAttribute('data-dsh-quote-offset')||'0');
        var baseTop=br.top-cur;
        var height=br.height||bar.offsetHeight||30;
        var topLimit=bnd.top+4;
        var bottomLimit=bnd.bottom-4;
        var gapBelow=28;
        var gapAbove=8;
        var targetBelow=vis.last.bottom+gapBelow;
        var fitsBelow=targetBelow>=topLimit&&targetBelow+height<=bottomLimit;
        var targetAbove=vis.first.top-gapAbove-height-72;
        var fitsAbove=targetAbove>=topLimit&&targetAbove+height<=bottomLimit;
        var target;
        if(fitsBelow)target=targetBelow;
        else if(fitsAbove)target=targetAbove;
        else{
          var roomAbove=vis.first.top-bnd.top;
          var roomBelow=bnd.bottom-vis.last.bottom;
          target=(roomBelow>=roomAbove?targetBelow:targetAbove);
          target=Math.max(topLimit,Math.min(target,bottomLimit-height));
        }
        var off=Math.round(target-baseTop);
        if(cur===off&&bar.style.transform)return;
        if(off===0)bar.style.removeProperty('transform');
        else bar.style.transform='translateY('+off+'px)';
        bar.setAttribute('data-dsh-quote-offset',String(off));
        try{console.log('dsh-quote-spacing '+(fitsBelow?'below':fitsAbove?'above':'fallback')+' '+off);}catch(e){}
      }catch(e){}
    }
    function schedule(){
      if(pending)return;
      pending=true;
      requestAnimationFrame(function(){pending=false;apply();});
    }
    document.addEventListener('selectionchange',schedule,true);
    document.addEventListener('scroll',schedule,true);
    window.addEventListener('resize',schedule);
    try{
      new MutationObserver(schedule).observe(document.body,{childList:true,subtree:true,attributes:true,attributeFilter:['style','aria-hidden']});
    }catch(e){}
    setInterval(schedule,1200);
    try{console.log('dsh-quote-spacing armed');}catch(e){}
    schedule();
  }catch(e){}
})();
