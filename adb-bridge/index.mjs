// MCP stdio server: ADB shell over wireless debugging (no Shizuku).
import readline from 'node:readline';
import fs from 'node:fs';
import { connectAny } from '/data/user/0/dev.dsh.mobile/files/home/adb-lib/adb-cli.mjs';

const SERVER = { name: 'adb-bridge', version: '1.0.0' };

async function run(cmd, timeout = 30000) {
  const { ch, port } = await connectAny();
  try { return { text: await ch.shell(cmd, timeout), port }; }
  finally { ch.close(); }
}
const q = s => `'${String(s).replace(/'/g, `'\\''`)}'`;

const TOOLS = [
  { name: 'adb_shell', description: 'Run a shell command with ADB shell (uid 2000) privileges via wireless debugging.',
    inputSchema: { type: 'object', properties: { command: { type: 'string' } }, required: ['command'] } },
  { name: 'adb_settings_get', description: 'Read a global/secure/system setting.',
    inputSchema: { type: 'object', properties: { namespace: { type: 'string' }, key: { type: 'string' } }, required: ['namespace', 'key'] } },
  { name: 'adb_settings_put', description: 'Write a setting (global/secure/system).',
    inputSchema: { type: 'object', properties: { namespace: { type: 'string' }, key: { type: 'string' }, value: { type: 'string' } }, required: ['namespace', 'key', 'value'] } },
  { name: 'adb_pm_list', description: 'List installed packages, optional substring filter.',
    inputSchema: { type: 'object', properties: { filter: { type: 'string' } } } },
  { name: 'adb_am_start', description: 'Start an activity via am.',
    inputSchema: { type: 'object', properties: { action: { type: 'string' }, component: { type: 'string' }, data: { type: 'string' } } } },
  { name: 'adb_dumpsys', description: 'Run dumpsys for a service.',
    inputSchema: { type: 'object', properties: { service: { type: 'string' } }, required: ['service'] } },
  { name: 'adb_input', description: 'Send input events: tap/swipe/keyevent/text.',
    inputSchema: { type: 'object', properties: { kind: { type: 'string', enum: ['tap', 'swipe', 'keyevent', 'text'] }, args: { type: 'array', items: { type: 'string' } } }, required: ['kind', 'args'] } },
  { name: 'screenshot', description: 'Take a screenshot with the ADB shell and save it to shared storage (Pictures/DSH Mobile/screenshot-<time>.png). Returns the file path.',
    inputSchema: { type: 'object', properties: {} } },
  { name: 'screen_ui', description: 'Dump the current screen UI hierarchy via uiautomator and return a compact list of visible controls (class / text / content-desc / clickable / bounds).',
    inputSchema: { type: 'object', properties: { max: { type: 'number' } } } },
  { name: 'tap_text', description: 'Find a visible control whose text or content-desc contains the given string and tap its center (uiautomator dump + input tap).',
    inputSchema: { type: 'object', properties: { text: { type: 'string' } }, required: ['text'] } },
  { name: 'open_app', description: 'Launch an app by package name (monkey launcher intent), or start a specific component.',
    inputSchema: { type: 'object', properties: { package: { type: 'string' }, component: { type: 'string' } }, required: ['package'] } },
  { name: 'current_window', description: 'Show the current foreground app / focused window (mCurrentFocus / mFocusedApp) from dumpsys window.', inputSchema: { type: 'object', properties: {} } },
  { name: 'termux_run', description: 'Run a command inside Termux via adb shell (run-as com.termux bash -lc); works without Shizuku while the ADB bridge is connected.', inputSchema: { type: 'object', properties: { command: { type: 'string' }, cwd: { type: 'string' } }, required: ['command'] } },
  { name: 'vscreen_start', description: 'Start (or reuse) the virtual display bound to the current DSH conversation; each conversation keeps its own screen. Apps launched there do not disturb the main screen. Optional args: width (720), height (1600), dpi (320).', inputSchema: { type: 'object', properties: { width: { type: 'number' }, height: { type: 'number' }, dpi: { type: 'number' } } } },
  { name: 'vscreen_status', description: 'Show the current conversation id and all session-bound virtual displays.', inputSchema: { type: 'object', properties: {} } },
  { name: 'vscreen_launch', description: 'Launch an app on the current conversation\'s virtual display: package (launcher activity resolved automatically), component, or action.', inputSchema: { type: 'object', properties: { package: { type: 'string' }, component: { type: 'string' }, action: { type: 'string' } } } },
  { name: 'vscreen_shot', description: 'Save a screenshot of the current conversation\'s virtual display to /sdcard/Pictures/DSH Mobile/vscreen-<ts>.png and return the path.', inputSchema: { type: 'object', properties: {} } },
  { name: 'vscreen_tap', description: 'Tap (x,y) on the current conversation\'s virtual display (input -d <display> tap).', inputSchema: { type: 'object', properties: { x: { type: 'number' }, y: { type: 'number' } }, required: ['x', 'y'] } },
  { name: 'vscreen_swipe', description: 'Swipe on the current conversation\'s virtual display (input -d <display> swipe).', inputSchema: { type: 'object', properties: { x1: { type: 'number' }, y1: { type: 'number' }, x2: { type: 'number' }, y2: { type: 'number' }, ms: { type: 'number' } }, required: ['x1', 'y1', 'x2', 'y2'] } },
  { name: 'vscreen_text', description: 'Paste text into the current conversation\'s virtual display: sets the app clipboard then sends KEYCODE_PASTE (no IME switch).', inputSchema: { type: 'object', properties: { text: { type: 'string' } }, required: ['text'] } },
  { name: 'vscreen_key', description: 'Send a keyevent to the current conversation\'s virtual display (e.g. KEYCODE_BACK).', inputSchema: { type: 'object', properties: { keycode: { type: 'string' } }, required: ['keycode'] } },
  { name: 'vscreen_stop', description: 'Stop the virtual display bound to the current conversation (other conversations keep theirs).', inputSchema: { type: 'object', properties: {} } },
];

// One virtual display per DSH conversation. The app reports the visible session id and the
// registry below maps that id to the runner/display/live-preview. The old global display
// (dir=/data/local/tmp/dsh_vscreen, live=.../vscreen-live.jpg) can still be represented as
// a registry entry with legacy:true so an already-open screen survives the migration.
const VDIR_ROOT = '/data/local/tmp/dsh_vscreen';
const APP_FILES = '/data/user/0/dev.dsh.mobile/files';
const ACTIVE_SESSION_FILE = APP_FILES + '/active-session.txt';
const REGISTRY_FILE = APP_FILES + '/vscreen-sessions.json';
const PREVIEW_ROOT = '/sdcard/Android/data/dev.dsh.mobile/files/vscreen';
const DEVICE_BRIDGE = 'http://127.0.0.1:38472';

function readActiveSession() {
  try {
    const s = fs.readFileSync(ACTIVE_SESSION_FILE, 'utf8').trim();
    return /^[A-Za-z0-9._:-]{1,160}$/.test(s) ? s : '';
  } catch { return ''; }
}
function sessionFromArgs(args) {
  const s = String((args && args.__dshSessionId) || '').trim();
  return /^[A-Za-z0-9._:-]{1,160}$/.test(s) ? s : '';
}
function readRegistry() {
  try {
    const j = JSON.parse(fs.readFileSync(REGISTRY_FILE, 'utf8'));
    if (j && typeof j === 'object') {
      if (!j.sessions || typeof j.sessions !== 'object') j.sessions = {};
      return j;
    }
  } catch {}
  return { sessions: {} };
}
function writeRegistry(reg) {
  try {
    fs.mkdirSync(APP_FILES, { recursive: true });
    const tmp = REGISTRY_FILE + '.tmp';
    fs.writeFileSync(tmp, JSON.stringify(reg, null, 2));
    fs.renameSync(tmp, REGISTRY_FILE);
  } catch {}
}
function safeSession(s) {
  return String(s || '').replace(/[^A-Za-z0-9._-]/g, '_').slice(0, 96) || 'session';
}
function liveFresh(entry) {
  try { return Date.now() - fs.statSync(entry.live).mtimeMs < 6000; } catch { return false; }
}
function sleep(ms) { return new Promise(resolve => setTimeout(resolve, ms)); }
async function activeEntry(args) {
  const session = sessionFromArgs(args) || readActiveSession();
  if (!session) return { error: 'ERROR: 当前页面没有识别到对话会话（active-session 为空）；等页面加载完成后再试。' };
  const reg = readRegistry();
  const entry = reg.sessions[session];
  if (!entry) return { error: `ERROR: 当前对话 ${session} 还没有后台屏；先调用 vscreen_start。`, session };
  if (!liveFresh(entry) && !(await runnerAlive(entry))) {
    delete reg.sessions[session];
    writeRegistry(reg);
    return { error: `ERROR: 当前对话 ${session} 的后台屏进程已停止，已清理；请重新调用 vscreen_start。`, session };
  }
  return { session, entry, displayId: elementId(entry), port: null, reg };
}
async function runnerAlive(entry) {
  if (!entry || !entry.dir) return false;
  try {
    const r = await run('ps -A -o ARGS 2>/dev/null | grep -F ' + q(entry.dir) + ' | grep -v grep | head -1', 8000);
    return String(r.text || '').includes(entry.dir);
  } catch { return false; }
}
function elementId(entry) {
  const n = Number(entry && entry.displayId);
  return Number.isFinite(n) && n >= 0 ? Math.trunc(n) : -1;
}
async function setClipboard(text) {
  try {
    const token = fs.readFileSync(APP_FILES + '/device-bridge.token', 'utf8').trim();
    const url = DEVICE_BRIDGE + '/clipboard?token=' + encodeURIComponent(token) + '&text=' + encodeURIComponent(String(text ?? ''));
    const r = await fetch(url, { signal: AbortSignal.timeout(5000) });
    const j = await r.json().catch(() => ({}));
    if (!r.ok || !j.ok) throw new Error(j.error || ('HTTP ' + r.status));
  } catch (e) {
    throw new Error('设置剪贴板失败: ' + e.message);
  }
}
async function handleCall(name, args) {
  switch (name) {
    case 'adb_shell': return run(args.command);
    case 'adb_settings_get': return run(`settings get ${q(args.namespace)} ${q(args.key)}`);
    case 'adb_settings_put': return run(`settings put ${q(args.namespace)} ${q(args.key)} ${q(args.value)}`);
    case 'adb_pm_list': return run(`pm list packages${args.filter ? ' | grep -F ' + q(args.filter) : ''}`);
    case 'adb_am_start': {
      let cmd = 'am start';
      if (args.action) cmd += ' -a ' + q(args.action);
      if (args.component) cmd += ' -n ' + q(args.component);
      if (args.data) cmd += ' -d ' + q(args.data);
      return run(cmd);
    }
    case 'adb_dumpsys': return run(`dumpsys ${q(args.service)}`);
    case 'adb_input': {
      const a = (args.args || []).map(q).join(' ');
      return run(`input ${args.kind} ${a}`);
    }
    case 'current_window': {
      const r = await run('dumpsys window 2>/dev/null | grep -E "mCurrentFocus|mFocusedApp" | head -4');
      return r;
    }
    case 'termux_run': {
      const cwd = String(args.cwd || '/data/data/com.termux/files/home');
      const inner = 'cd ' + q(cwd) + ' && ' + String(args.command ?? '');
      return run('run-as com.termux /data/data/com.termux/files/usr/bin/bash -lc ' + q(inner), 60000);
    }
    case 'screenshot': {
      const p = `/sdcard/Pictures/DSH Mobile/screenshot-${Date.now()}.png`;
      const r = await run(`mkdir -p '/sdcard/Pictures/DSH Mobile' && screencap -p ${q(p)} && ls -la ${q(p)}`);
      return { text: r.text + '\n' + p, port: r.port };
    }
    case 'screen_ui': {
      const max = Math.max(1, Math.min(Number(args.max) || 80, 300));
      const r = await run('for i in 1 2 3; do uiautomator dump --compressed /data/local/tmp/dsh_ui.xml >/dev/null 2>&1; [ -s /data/local/tmp/dsh_ui.xml ] && break; sleep 0.7; done; cat /data/local/tmp/dsh_ui.xml 2>/dev/null');
      const xml = r.text || '';
      const rows = [];
      const re = /<node\b[^>]*>/g;
      let m;
      while ((m = re.exec(xml)) && rows.length < max) {
        const a = m[0];
        const get = k => { const mm = a.match(new RegExp(k + '="([^"]*)"')); return mm ? mm[1] : ''; };
        const t = get('text'), cd = get('content-desc'), cls = get('class'), b = get('bounds'), ck = get('clickable');
        if (t || cd || ck === 'true') rows.push(`${cls.split('.').pop()} text=${JSON.stringify(t)} desc=${JSON.stringify(cd)} clickable=${ck} bounds=${b}`);
      }
      return { text: rows.length ? rows.join('\n') : '(uiautomator dump 未返回控件：界面可能在动画中，可稍后重试；或用 screenshot / current_window 查看)', port: r.port };
    }
    case 'tap_text': {
      const w = String(args.text ?? '');
      const r = await run('for i in 1 2 3; do uiautomator dump --compressed /data/local/tmp/dsh_ui.xml >/dev/null 2>&1; [ -s /data/local/tmp/dsh_ui.xml ] && break; sleep 0.7; done; cat /data/local/tmp/dsh_ui.xml 2>/dev/null');
      const xml = r.text || '';
      const re = /<node\b[^>]*>/g;
      let m, hit = null;
      while ((m = re.exec(xml))) {
        const a = m[0];
        const get = k => { const mm = a.match(new RegExp(k + '="([^"]*)"')); return mm ? mm[1] : ''; };
        if (get('text').includes(w) || get('content-desc').includes(w)) { hit = { bounds: get('bounds'), text: get('text'), desc: get('content-desc') }; break; }
      }
      const bm = hit && hit.bounds.match(/\[(\d+),(\d+)\]\[(\d+),(\d+)\]/);
      if (!bm) return { text: 'ERROR: 未找到包含 "' + w + '" 的控件（可先调用 screen_ui 查看当前界面）', port: r.port };
      const cx = Math.round((Number(bm[1]) + Number(bm[3])) / 2), cy = Math.round((Number(bm[2]) + Number(bm[4])) / 2);
      const r2 = await run(`input tap ${cx} ${cy}`);
      return { text: `tapped ${cx},${cy} @ ${hit.bounds} text=${JSON.stringify(hit.text)} desc=${JSON.stringify(hit.desc)}\n` + r2.text, port: r2.port };
    }
    case 'open_app': {
      const pkg = String(args.package ?? '');
      const cmd = args.component ? `am start -n ${q(args.component)}` : `monkey -p ${q(pkg)} -c android.intent.category.LAUNCHER 1`;
      return run(cmd);
    }
    case 'vscreen_start': {
      const session = sessionFromArgs(args) || readActiveSession();
      if (!session) return { text: 'ERROR: 当前页面没有识别到对话会话（active-session 为空）；等页面加载完成后再试。', port: null };
      const reg = readRegistry();
      let entry = reg.sessions[session];
      if (entry && (liveFresh(entry) || await runnerAlive(entry))) {
        return { text: 'already running (session ' + session + '): display #' + elementId(entry) + ' live=' + entry.live, port: null };
      }
      if (entry && entry.dir) {
        try { await run('echo stop > ' + q(entry.dir + '/cmd.txt') + '; sleep 0.5', 5000); } catch {}
        delete reg.sessions[session];
        writeRegistry(reg);
      }
      const w = Math.round(Number(args.width) || 720), h = Math.round(Number(args.height) || 1600), dpi = Math.round(Number(args.dpi) || 320);
      const safe = safeSession(session);
      const dir = VDIR_ROOT + '/sessions/' + safe;
      const previewDir = PREVIEW_ROOT + '/' + safe;
      const live = previewDir + '/live.jpg';
      const meta = previewDir + '/meta.txt';
      const label = 'dsh-' + safe.slice(0, 24);
      const cmd = `APK=$(pm path dev.dsh.mobile | cut -d: -f2); mkdir -p ${q(dir)} ${q(previewDir)}; rm -f ${q(dir)}/display.txt ${q(dir)}/result.txt ${q(dir)}/cmd.txt; (CLASSPATH=$APK nohup app_process /system/bin dev.dsh.mobile.VirtualScreenRunner ${w} ${h} ${dpi} ${q(dir)} ${q(previewDir)} ${q(label)} > ${q(dir)}/log.txt 2>&1 < /dev/null &); sleep 3; chmod -R a+rX ${q(previewDir)} 2>/dev/null; cat ${q(dir)}/display.txt 2>/dev/null || echo NO_DISPLAY; tail -2 ${q(dir)}/log.txt 2>/dev/null`;
      const r = await run(cmd, 30000);
      const m = String(r.text || '').match(/(?:^|\n)\s*(\d+)\s+(\d+)\s+(\d+)\s+(\d+)/);
      if (!m) return { text: 'ERROR: 后台屏启动失败\n' + (r.text || ''), port: r.port };
      const displayId = parseInt(m[1], 10);
      entry = { sessionId: session, displayId, width: w, height: h, dpi, dir, previewDir, live, meta, updatedAt: Date.now(), legacy: false };
      reg.sessions[session] = entry;
      writeRegistry(reg);
      return { text: 'started (session ' + session + '): display #' + displayId + ' live=' + live + ' dir=' + dir + '\n' + (r.text || ''), port: r.port };
    }
    case 'vscreen_status': {
      const session = readActiveSession();
      const caller = sessionFromArgs(args);
      const reg = readRegistry();
      const lines = [];
      if (caller) lines.push('caller session: ' + caller);
      if (!session) lines.push('active session: (unknown)');
      else {
        const e = reg.sessions[session];
        lines.push('active session: ' + session + (e ? ' -> display #' + elementId(e) + ' liveFresh=' + liveFresh(e) + (e.legacy ? ' legacy=true' : '') : ' -> (no background screen)'));
      }
      for (const [sid, e] of Object.entries(reg.sessions)) {
        lines.push('- ' + sid + ': display #' + elementId(e) + ' live=' + (e.live || '') + ' fresh=' + liveFresh(e) + (e.legacy ? ' legacy=true' : ''));
      }
      const chk = await run('ps -A -o PID,ARGS 2>/dev/null | grep VirtualScreenRunner | grep -v grep | head -8', 10000);
      return { text: lines.join('\n') + '\n' + (chk.text || ''), port: chk.port };
    }
    case 'vscreen_launch': {
      const s = await activeEntry(args);
      if (s.error) return { text: s.error, port: null };
      const id = s.displayId;
      let cmd
      if (args.action) cmd = `am start --display ${id} -a ${q(args.action)}`
      else if (args.component) cmd = `am start --display ${id} -n ${q(args.component)}`
      else {
        const pkg = String(args.package || '')
        if (!pkg) return { text: 'ERROR: 需要 package / component / action', port: null }
        cmd = `C=$(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER ${q(pkg)} | tail -1); echo "component=$C"; am start --display ${id} -n "$C"`
      }
      return run(cmd)
    }
    case 'vscreen_shot': {
      const s = await activeEntry(args);
      if (s.error) return { text: s.error, port: null };
      const out = '/sdcard/Pictures/DSH Mobile/vscreen-' + Date.now() + '.png'
      const r = await run(`echo ${q('shot ' + out)} > ${q(s.entry.dir + '/cmd.txt')}; sleep 2; cat ${q(s.entry.dir + '/result.txt')} 2>/dev/null; ls -la ${q(out)} 2>/dev/null`, 15000)
      return { text: 'screenshot: ' + out + '\n' + (r.text || ''), port: r.port }
    }
    case 'vscreen_tap': {
      const s = await activeEntry(args);
      if (s.error) return { text: s.error, port: null };
      return run(`input -d ${s.displayId} tap ${Math.round(Number(args.x))} ${Math.round(Number(args.y))}`)
    }
    case 'vscreen_swipe': {
      const s = await activeEntry(args);
      if (s.error) return { text: s.error, port: null };
      return run(`input -d ${s.displayId} swipe ${Math.round(Number(args.x1))} ${Math.round(Number(args.y1))} ${Math.round(Number(args.x2))} ${Math.round(Number(args.y2))} ${Math.round(Number(args.ms) || 300)}`)
    }
    case 'vscreen_text': {
      const s = await activeEntry(args);
      if (s.error) return { text: s.error, port: null };
      try { await setClipboard(String(args.text ?? '')); } catch (e) { return { text: 'ERROR: ' + e.message, port: null }; }
      await sleep(180);
      return run(`input -d ${s.displayId} keyevent KEYCODE_PASTE`)
    }
    case 'vscreen_key': {
      const s = await activeEntry(args);
      if (s.error) return { text: s.error, port: null };
      return run(`input -d ${s.displayId} keyevent ${q(String(args.keycode ?? 'KEYCODE_BACK'))}`)
    }
    case 'vscreen_stop': {
      const session = sessionFromArgs(args) || readActiveSession();
      if (!session) return { text: 'ERROR: 当前页面没有识别到对话会话（active-session 为空）', port: null };
      const reg = readRegistry();
      const entry = reg.sessions[session];
      if (!entry) return { text: '当前对话没有后台屏', port: null };
      const r = await run(`echo stop > ${q(entry.dir + '/cmd.txt')}; sleep 1; cat ${q(entry.dir + '/result.txt')} 2>/dev/null; echo`, 10000);
      delete reg.sessions[session];
      writeRegistry(reg);
      return { text: 'stopped (session ' + session + ')\n' + (r.text || ''), port: r.port };
    }
    default: throw new Error('unknown tool ' + name);
  }
}

function send(obj) { process.stdout.write(JSON.stringify(obj) + '\n'); }

const rl = readline.createInterface({ input: process.stdin });
rl.on('line', async line => {
  if (!line.trim()) return;
  let msg;
  try { msg = JSON.parse(line); } catch { return; }
  const { id, method, params } = msg;
  if (id === undefined || id === null) return;
  try {
    if (method === 'initialize') {
      send({ jsonrpc: '2.0', id, result: { protocolVersion: '2024-11-05', capabilities: { tools: {} }, serverInfo: SERVER } });
    } else if (method === 'tools/list') {
      send({ jsonrpc: '2.0', id, result: { tools: TOOLS } });
    } else if (method === 'tools/call') {
      const { name, arguments: args } = params || {};
      const { text, port } = await handleCall(name, args || {});
      send({ jsonrpc: '2.0', id, result: { content: [{ type: 'text', text: `[adb port ${port}]\n${text}` }], isError: false } });
    } else if (method === 'ping') {
      send({ jsonrpc: '2.0', id, result: {} });
    } else {
      send({ jsonrpc: '2.0', id, error: { code: -32601, message: 'method not found: ' + method } });
    }
  } catch (e) {
    send({ jsonrpc: '2.0', id, result: { content: [{ type: 'text', text: 'ERROR: ' + e.message }], isError: true } });
  }
});
rl.on('close', () => process.exit(0));
process.stderr.write('adb-bridge MCP running on stdio\n');
