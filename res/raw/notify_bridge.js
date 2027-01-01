(function () {
  if (window.__dshmNotifyBridgeInstalled) return;
  window.__dshmNotifyBridgeInstalled = true;
  var bridge = window.DSHMobile || null;
  function shown(el) {
    var p = el;
    while (p && p.nodeType === 1) {
      if (p.hidden) return false;
      if (p.getAttribute && p.getAttribute('aria-hidden') === 'true') return false;
      var cs = null;
      try { cs = getComputedStyle(p); } catch (e) {}
      if (cs && (cs.display === 'none' || cs.visibility === 'hidden')) return false;
      p = p.parentElement;
    }
    return true;
  }
  function limit(s, n) {
    s = String(s == null ? '' : s);
    if (s.length > n) s = s.slice(0, n) + '...';
    return s;
  }
  function currentSessionId() {
    try {
      var el = document.querySelector('[data-conversation-session]');
      return el ? (el.getAttribute('data-conversation-session') || '') : '';
    } catch (e) { return ''; }
  }
  function convoTitle() {
    try {
      var sel = document.querySelector('[role="treeitem"][aria-selected="true"] [class*="_title"]');
      if (sel) {
        var t = (sel.innerText || sel.textContent || '').trim();
        if (t) return t;
      }
    } catch (e) {}
    try {
      var h = document.querySelector('[data-session-title]');
      if (h) {
        var ht = (h.innerText || '').trim();
        if (ht) return ht;
      }
    } catch (e) {}
    var dt = String(document.title || '').trim();
    return dt || 'DSH Mobile';
  }
  function latestAssistant() {
    var ns = document.querySelectorAll('[data-chat-flow-kind="assistant-step"][data-chat-group-part="response"]');
    for (var i = ns.length - 1; i >= 0; i--) {
      var el = ns[i];
      if (!shown(el)) continue;
      var t = (el.innerText || '').trim();
      if (!t) continue;
      var k = el.getAttribute('data-chat-flow-key') || el.getAttribute('data-chat-node-key') || '';
      return { key: k, text: t };
    }
    ns = document.querySelectorAll('[data-chat-flow-kind="assistant-step"]');
    for (var j = ns.length - 1; j >= 0; j--) {
      var e2 = ns[j];
      if (e2.closest('[data-step-process]')) continue;
      if (!shown(e2)) continue;
      var t2 = (e2.innerText || '').trim();
      if (!t2) continue;
      var k2 = e2.getAttribute('data-chat-flow-key') || e2.getAttribute('data-chat-node-key') || '';
      return { key: k2, text: t2 };
    }
    return null;
  }
  function latestUserSig() {
    var ns = document.querySelectorAll('[data-message-bubble], [data-chat-flow-kind="user"]');
    for (var i = ns.length - 1; i >= 0; i--) {
      var el = ns[i];
      if (!shown(el)) continue;
      var k = el.getAttribute('data-chat-flow-key') || el.getAttribute('data-chat-node-key') || '';
      if (k) return k;
      var t = (el.innerText || '').trim();
      if (t) return t.slice(0, 80);
    }
    return '';
  }
  function isRunning() {
    var ns = document.querySelectorAll('[data-chat-running]');
    for (var i = 0; i < ns.length; i++) {
      var el = ns[i];
      if (!shown(el)) continue;
      try { if (el.getClientRects().length === 0) continue; } catch (e) {}
      if (el.getAttribute('data-chat-running') !== 'false') return true;
    }
    return false;
  }
  function sig(a) { return a ? (a.key + '|' + a.text) : ''; }

  var lastSession = '', lastSig = '', lastUserSig = '', runningSeen = false, userChanged = false, stableTimer = null, initialized = false;
  function checkReply() {
    var sid = currentSessionId();
    var a = latestAssistant();
    var s = sig(a);
    var u = latestUserSig();
    var run = isRunning();
    if (run) runningSeen = true;
    if (!initialized || sid !== lastSession) {
      initialized = true;
      lastSession = sid;
      lastSig = s;
      lastUserSig = u;
      runningSeen = run;
      userChanged = false;
      if (stableTimer) { clearTimeout(stableTimer); stableTimer = null; }
      return;
    }
    if (u !== lastUserSig) { lastUserSig = u; userChanged = true; }
    if (run) {
      if (stableTimer) { clearTimeout(stableTimer); stableTimer = null; }
      return;
    }
    if (!a || !s || s === lastSig) return;
    if (stableTimer) return;
    var sessionAtStart = sid;
    stableTimer = setTimeout(function () {
      stableTimer = null;
      try {
        if (isRunning()) { runningSeen = true; return; }
        if (currentSessionId() !== sessionAtStart) return;
        var b = latestAssistant();
        var sb = sig(b);
        if (!b || sb === lastSig) return;
        if (!(runningSeen || userChanged)) return;
        lastSig = sb;
        runningSeen = false;
        userChanged = false;
        if (bridge && bridge.notifyReply) {
          bridge.notifyReply(sessionAtStart, convoTitle(), limit(b.text, 1500), b.key || '');
        }
      } catch (e) {}
    }, 850);
  }

  var lastActionKey = '', lastActionSession = '';
  function checkAction() {
    var cards = document.querySelectorAll('[data-question-key],[data-plan-review-key]');
    var found = null;
    for (var i = cards.length - 1; i >= 0; i--) {
      var el = cards[i];
      if (!shown(el)) continue;
      var plan = el.hasAttribute('data-plan-review-key');
      var raw = el.getAttribute(plan ? 'data-plan-review-key' : 'data-question-key') || '';
      if (raw.length < 1) continue;
      found = {
        type: plan ? 'plan' : 'question',
        raw: raw,
        key: (plan ? 'plan:' : 'question:') + raw,
        text: limit((el.innerText || '').trim(), 1300)
      };
      break;
    }
    var sid = currentSessionId();
    if (!found) {
      if (lastActionKey && (sid === lastActionSession || !sid)) {
        lastActionKey = '';
        lastActionSession = '';
        try {
          if (bridge && bridge.setPendingAction) bridge.setPendingAction(sid, '', '', '', '', '');
        } catch (e) {}
      }
      return;
    }
    if (found.key === lastActionKey && sid === lastActionSession) return;
    lastActionKey = found.key;
    lastActionSession = sid;
    try {
      if (bridge && bridge.setPendingAction) {
        bridge.setPendingAction(sid, found.key, convoTitle(), found.text || '请回到 DSH 查看需要你处理的问题', found.type, found.raw);
      }
    } catch (e) {}
  }

  function cssEsc(v) {
    try { if (window.CSS && CSS.escape) return CSS.escape(String(v)); } catch (e) {}
    return String(v).replace(/["\\]/g, '\\$&');
  }
  window.__dshmJumpToTarget = function (sessionId, type, key) {
    try {
      sessionId = String(sessionId || '');
      type = String(type || '');
      key = String(key || '');
      var started = Date.now();
      var lastToggle = 0, lastRowClick = 0, scrolledOnce = false;
      function targetEl() {
        try {
          if (!key) return null;
          if (type === 'question') return document.querySelector('[data-question-key="' + cssEsc(key) + '"]');
          if (type === 'plan') return document.querySelector('[data-plan-review-key="' + cssEsc(key) + '"]');
          var el = document.querySelector('[data-chat-flow-key="' + cssEsc(key) + '"]');
          if (!el) el = document.querySelector('[data-chat-node-key="' + cssEsc(key) + '"]');
          return el;
        } catch (e) { return null; }
      }
      function rowEl() {
        if (!sessionId) return null;
        try { return document.querySelector('[data-row-key="session:' + cssEsc(sessionId) + '"]'); } catch (e) { return null; }
      }
      function highlight(el) {
        try {
          if (el.scrollIntoView) {
            try { el.scrollIntoView({ block: 'center', behavior: 'smooth' }); } catch (e) { el.scrollIntoView(); }
          }
          el.classList.add('dshm-notify-target');
          setTimeout(function () { try { el.classList.remove('dshm-notify-target'); } catch (e) {} }, 3500);
        } catch (e) {}
      }
      function finish() {
        try { if (bridge && bridge.markSessionViewed) bridge.markSessionViewed(sessionId); } catch (e) {}
      }
      function tick() {
        try {
          if (Date.now() - started > 20000) return;
          var conv = document.querySelector('[data-conversation-session]');
          var cur = conv ? (conv.getAttribute('data-conversation-session') || '') : '';
          if (!sessionId || (cur && cur === sessionId)) {
            var mask = document.querySelector('[data-sidebar-mask]');
            if (mask) { try { mask.click(); } catch (e) {} }
            var el = targetEl();
            if (el) { highlight(el); finish(); return; }
            if (!key) { finish(); return; }
            if (!scrolledOnce && Date.now() - started > 5000) {
              scrolledOnce = true;
              try {
                var sc = document.querySelector('[data-chat-scroll]') || document.scrollingElement || document.documentElement;
                if (sc) sc.scrollTop = sc.scrollHeight;
              } catch (e) {}
            }
            setTimeout(tick, 300);
            return;
          }
          var row = rowEl();
          var now = Date.now();
          if (row) {
            if (now - lastRowClick > 1200) { lastRowClick = now; try { row.click(); } catch (e) {} }
          } else if (now - lastToggle > 1200) {
            lastToggle = now;
            var toggle = document.querySelector('[data-sidebar-toggle],[data-sidebar-opener]');
            if (toggle) { try { toggle.click(); } catch (e) {} }
          }
          setTimeout(tick, 350);
        } catch (e) { setTimeout(tick, 500); }
      }
      tick();
      return true;
    } catch (e) { return false; }
  };

  try {
    if (!document.getElementById('dshm-notify-style')) {
      var st = document.createElement('style');
      st.id = 'dshm-notify-style';
      st.textContent = '.dshm-notify-target{animation:dshmNotifyFlash 2.8s ease-out!important;border-radius:14px!important}@keyframes dshmNotifyFlash{0%{box-shadow:0 0 0 0 rgba(77,107,254,.75);background-color:rgba(77,107,254,.18)}70%{box-shadow:0 0 0 9px rgba(77,107,254,0)}100%{box-shadow:none}}';
      (document.head || document.documentElement).appendChild(st);
    }
  } catch (e) {}

  function schedule() {
    if (window.__dshmNotifyScheduled) return;
    window.__dshmNotifyScheduled = true;
    Promise.resolve().then(function () {
      window.__dshmNotifyScheduled = false;
      checkReply();
      checkAction();
    });
  }
  try {
    var mo = new MutationObserver(schedule);
    mo.observe(document.body, {
      subtree: true,
      childList: true,
      characterData: true,
      attributes: true,
      attributeFilter: ['data-chat-running', 'data-chat-flow-kind', 'data-chat-flow-key', 'data-chat-node-key', 'data-question-key', 'data-plan-review-key', 'aria-hidden', 'hidden']
    });
    window.__dshmNotifyMO = mo;
    setInterval(schedule, 1500);
  } catch (e) {}
  checkReply();
  checkAction();
})();
