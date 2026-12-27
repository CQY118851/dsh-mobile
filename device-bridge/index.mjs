// MCP stdio server: bridge to the DSH Mobile app's local device service (local ADB shell first, Termux, engine control).
// The app exposes 127.0.0.1:38472 guarded by files/device-bridge.token.
import readline from 'node:readline'
import fs from 'node:fs'

const FILES = '/data/user/0/dev.dsh.mobile/files'
const TOKEN_FILE = FILES + '/device-bridge.token'
const BASE = 'http://127.0.0.1:38472'
const SERVER = { name: 'device-bridge', version: '1.0.0' }
const q = s => `'${String(s).replace(/'/g, `'\\''`)}'`

function token() {
  try { return fs.readFileSync(TOKEN_FILE, 'utf8').trim() } catch { return '' }
}

async function call(path, timeoutMs = 120000) {
  const ac = new AbortController()
  const t = setTimeout(() => ac.abort(), timeoutMs)
  try {
    const r = await fetch(BASE + path, { headers: { 'x-dsh-token': token() }, signal: ac.signal })
    const text = await r.text()
    let j
    try { j = JSON.parse(text) } catch { j = { raw: text } }
    return { status: r.status, json: j }
  } finally { clearTimeout(t) }
}

const TOOLS = [
  { name: 'device_info', description: 'Show the DSH Mobile app device bridge status: Shizuku binder state, permission, recent engine log.',
    inputSchema: { type: 'object', properties: { logLines: { type: 'number' } } } },
  { name: 'shizuku_status', description: 'Check whether Shizuku is running and this app has the shell permission.',
    inputSchema: { type: 'object', properties: {} } },
  { name: 'shizuku_request_permission', description: 'Ask Shizuku to show its permission dialog for this app (the user must tap Allow once).',
    inputSchema: { type: 'object', properties: {} } },
  { name: 'shizuku_shell', description: 'Run a shell command with shell (uid 2000) privileges via the device bridge: embedded local ADB first, Shizuku only as fallback when local ADB is unavailable.',
    inputSchema: { type: 'object', properties: { command: { type: 'string' }, timeoutMs: { type: 'number' } }, required: ['command'] } },
  { name: 'termux_run', description: 'Run a command in the Termux environment (bash, cwd=Termux home or given path, timeout) via the shell bridge (run-as com.termux).',
    inputSchema: { type: 'object', properties: { command: { type: 'string' }, cwd: { type: 'string' }, timeoutMs: { type: 'number' } }, required: ['command'] } },
  { name: 'get_system_prompt', description: 'Read the current system prompt (system-prompt personaPrefix) from files/dsh-home/profiles/web/cordis.patch.yml.', inputSchema: { type: 'object', properties: {} } },
  { name: 'set_system_prompt', description: 'Replace the system prompt (personaPrefix) in files/dsh-home/profiles/web/cordis.patch.yml (backup kept). The user can customize the system prompt freely — no jailbreak needed. Call engine_restart afterwards to apply (or the caller may call it).', inputSchema: { type: 'object', properties: { text: { type: 'string' } }, required: ['text'] } },
  { name: 'engine_restart', description: 'Restart the DSH engine process (reloads profile/plugins/MCP configuration). The web UI reloads when the new engine URL is ready.',
    inputSchema: { type: 'object', properties: {} } },
  { name: 'engine_log', description: 'Read the tail of the engine log file.',
    inputSchema: { type: 'object', properties: { lines: { type: 'number' } } } },
  { name: 'ui_add_button', description: 'Add (or replace) a quick button shown in the DSH Mobile web UI (like a plugin-added button). type: "js" (action = JS code executed in the page), "url" (open URL), or "settings" (open the native settings panel). Injected immediately and on every page load; persists in files/ui-buttons.json.', inputSchema: { type: 'object', properties: { label: { type: 'string' }, action: { type: 'string' }, type: { type: 'string', enum: ['js', 'url', 'settings'] } }, required: ['label'] } },
  { name: 'ui_list_buttons', description: 'List the AI-added quick buttons currently configured for the web UI.', inputSchema: { type: 'object', properties: {} } },
  { name: 'ui_clear_buttons', description: 'Remove all AI-added quick buttons from the web UI.', inputSchema: { type: 'object', properties: {} } },
  { name: 'check_official_updates', description: 'Check official DeepSeek Harness updates: the bundled engine version (files/engine/engine-version.txt) vs npm dist-tags of @deepseek-ai/dsh, with update hints.', inputSchema: { type: 'object', properties: {} } },
  { name: 'a11y_status', description: 'Check whether the DSH Mobile Accessibility screen-helper service is enabled and what window it last saw.', inputSchema: { type: 'object', properties: {} } },
  { name: 'a11y_dump', description: 'Dump the current screen UI tree (class/text/desc/clickable/editable/bounds/view-id) through the Accessibility service (no ADB needed).', inputSchema: { type: 'object', properties: {} } },
  { name: 'a11y_tap_text', description: 'Tap a visible control whose text/desc contains the string (Accessibility click action, fallback gesture tap).', inputSchema: { type: 'object', properties: { text: { type: 'string' } }, required: ['text'] } },
  { name: 'a11y_tap', description: 'Tap screen coordinates (x,y) via an Accessibility gesture.', inputSchema: { type: 'object', properties: { x: { type: 'number' }, y: { type: 'number' } }, required: ['x', 'y'] } },
  { name: 'a11y_swipe', description: 'Swipe between two screen points via an Accessibility gesture.', inputSchema: { type: 'object', properties: { x1: { type: 'number' }, y1: { type: 'number' }, x2: { type: 'number' }, y2: { type: 'number' }, ms: { type: 'number' } }, required: ['x1', 'y1', 'x2', 'y2'] } },
  { name: 'a11y_type', description: 'Set text in the focused/editable field through the Accessibility service.', inputSchema: { type: 'object', properties: { text: { type: 'string' } }, required: ['text'] } },
  { name: 'a11y_back', description: 'Global back action (Accessibility).', inputSchema: { type: 'object', properties: {} } },
  { name: 'a11y_home', description: 'Global home action (Accessibility).', inputSchema: { type: 'object', properties: {} } },
  { name: 'a11y_open_settings', description: 'Open the Android Accessibility settings page to enable the DSH Mobile screen helper.', inputSchema: { type: 'object', properties: {} } },
  { name: 'enable_accessibility', description: 'Enable the DSH Mobile Accessibility screen-helper automatically through local ADB first (Shizuku fallback only; writes secure enabled_accessibility_services + accessibility_enabled).', inputSchema: { type: 'object', properties: {} } },
]

async function handleCall(name, args) {
  switch (name) {
    case 'device_info': {
      const h = await call('/health', 8000).catch(e => ({ json: { error: e.message } }))
      const s = await call('/shizuku', 8000).catch(e => ({ json: { error: e.message } }))
      const l = await call('/log?n=' + Math.min(Number(args.logLines) || 20, 200), 8000).catch(e => ({ json: { error: e.message } }))
      return JSON.stringify({ health: h.json, shizuku: s.json, log: l.json.log ?? l.json }, null, 2)
    }
    case 'shizuku_status': {
      const s = await call('/shizuku', 8000)
      return JSON.stringify(s.json)
    }
    case 'shizuku_request_permission': {
      const s = await call('/shizuku/request', 8000)
      return JSON.stringify(s.json) + '\n等待用户在 Shizuku 弹窗中点击「允许」，然后用 shizuku_status 验证 granted=true。'
    }
    case 'shizuku_shell': {
      const to = Math.max(1000, Math.min(Number(args.timeoutMs) || 30000, 120000))
      const r = await call('/shell?timeout=' + to + '&cmd=' + encodeURIComponent(String(args.command ?? '')), to + 15000)
      const j = r.json
      if (j.error) return 'ERROR: ' + j.error + (j.message ? ' — ' + j.message : '') + (j.status ? '\n' + JSON.stringify(j.status) : '')
      return JSON.stringify({ code: j.code, timedOut: j.timedOut, stdout: j.stdout, stderr: j.stderr })
    }
    case 'termux_run': {
      const to = Math.max(1000, Math.min(Number(args.timeoutMs) || 30000, 120000))
      let path = '/termux?timeout=' + to + '&cmd=' + encodeURIComponent(String(args.command ?? ''))
      if (args.cwd) path += '&cwd=' + encodeURIComponent(String(args.cwd))
      const r = await call(path, to + 15000)
      const j = r.json
      if (j.error) return 'ERROR: ' + j.error + (j.message ? ' — ' + j.message : '') + (j.status ? '\n' + JSON.stringify(j.status) : '')
      return JSON.stringify({ code: j.code, timedOut: j.timedOut, stdout: j.stdout, stderr: j.stderr })
    }
    case 'get_system_prompt': {
      const cur = extractPrompt(readPatch())
      return cur === null || cur === undefined ? '(未找到 system-prompt personaPrefix；当前 profile 文件：' + PATCH_FILE + ')' : cur
    }
    case 'set_system_prompt': {
      const text = String(args.text ?? '')
      if (!text.trim()) return 'ERROR: text 为空；未修改'
      const before = readPatch()
      try { if (before) fs.writeFileSync(PATCH_FILE + '.bak.' + Date.now(), before) } catch {}
      fs.mkdirSync(PATCH_FILE.slice(0, PATCH_FILE.lastIndexOf('/')), { recursive: true })
      fs.writeFileSync(PATCH_FILE, writePrompt(before, text))
      return '系统提示词已写入 ' + PATCH_FILE + '（已备份）。请调用 engine_restart 使其生效。'
    }
    case 'engine_restart': {
      const r = await call('/engine/restart', 8000)
      return JSON.stringify(r.json)
    }
    case 'engine_log': {
      const r = await call('/log?n=' + Math.min(Number(args.lines) || 60, 500), 8000)
      return String(r.json.log ?? JSON.stringify(r.json))
    }
    case 'ui_add_button': {
      const label = String(args.label ?? '').trim()
      if (!label) return 'ERROR: label 为空'
      const type = ['js', 'url', 'settings'].includes(args.type) ? args.type : 'js'
      const action = String(args.action ?? '')
      const r = await call('/ui/button?op=add&label=' + encodeURIComponent(label) + '&type=' + encodeURIComponent(type) + '&action=' + encodeURIComponent(action), 8000)
      return JSON.stringify(r.json)
    }
    case 'ui_list_buttons': {
      const r = await call('/ui/button?op=list', 8000)
      return JSON.stringify(r.json)
    }
    case 'ui_clear_buttons': {
      const r = await call('/ui/button?op=clear', 8000)
      return JSON.stringify(r.json)
    }
    case 'check_official_updates': {
      let cur = '(unknown)'
      try { cur = fs.readFileSync(FILES + '/engine/engine-version.txt', 'utf8').trim() } catch {}
      let tags = null
      let err = null
      try {
        const r = await fetch('https://registry.npmjs.org/-/package/@deepseek-ai~dsh/dist-tags', { signal: AbortSignal.timeout(15000) })
        tags = await r.json()
      } catch (e) { err = e.message }
      const curBase = cur.replace(/-official$/, '')
      const latest = tags && (tags.latest || Object.values(tags)[0])
      return JSON.stringify({
        currentBuiltIn: cur,
        npmDistTags: tags,
        updateAvailable: latest ? (latest !== curBase) : null,
        error: err,
        note: '内置引擎为官方 @deepseek-ai/dsh 0.3.0-rc.5（官方 Web 完整插件树）。升级：用 pnpm 安装新版 @deepseek-ai/dsh 到临时目录，替换 files/engine/node_modules 并保留 Android glue（require-builtin 适配、flock、sharp wasm），或等新 APK；随后调用 engine_restart。详见 dsh-home/selfdev/UPDATE-ENGINE.md。'
      }, null, 2)
    }
    case 'a11y_status': { const r = await call('/a11y/status', 8000); return JSON.stringify(r.json) }
    case 'a11y_dump': { const r = await call('/a11y/dump', 12000); return String(r.json.ui ?? JSON.stringify(r.json)) }
    case 'a11y_tap_text': { const r = await call('/a11y/tap?text=' + encodeURIComponent(String(args.text ?? '')), 12000); return JSON.stringify(r.json) }
    case 'a11y_tap': { const r = await call('/a11y/tapxy?x=' + Math.round(Number(args.x)) + '&y=' + Math.round(Number(args.y)), 8000); return JSON.stringify(r.json) }
    case 'a11y_swipe': { const r = await call('/a11y/swipe?x1=' + Math.round(Number(args.x1)) + '&y1=' + Math.round(Number(args.y1)) + '&x2=' + Math.round(Number(args.x2)) + '&y2=' + Math.round(Number(args.y2)) + '&ms=' + Math.round(Number(args.ms) || 300), 8000); return JSON.stringify(r.json) }
    case 'a11y_type': { const r = await call('/a11y/type?text=' + encodeURIComponent(String(args.text ?? '')), 8000); return JSON.stringify(r.json) }
    case 'a11y_back': { const r = await call('/a11y/back', 8000); return JSON.stringify(r.json) }
    case 'a11y_home': { const r = await call('/a11y/home', 8000); return JSON.stringify(r.json) }
    case 'a11y_open_settings': { const r = await call('/a11y/settings', 8000); return JSON.stringify(r.json) }
    case 'enable_accessibility': { const r = await call('/a11y/enable', 20000); return JSON.stringify(r.json) }
    default: throw new Error('unknown tool ' + name)
  }
}

const PATCH_FILE = FILES + '/dsh-home/profiles/web/cordis.patch.yml'
function readPatch() { try { return fs.readFileSync(PATCH_FILE, 'utf8') } catch { return '' } }
function extractPrompt(src) {
  const lines = src.split('\n')
  const i = lines.findIndex(l => /^-\s+id:\s*system-prompt\s*$/.test(l.trim()) || /^\s*-\s+id:\s*system-prompt\s*$/.test(l))
  if (i < 0) return null
  let j = -1
  for (let k = i + 1; k < lines.length; k++) {
    if (/^\s*-\s+id:/.test(lines[k]) && /^\s*-/.test(lines[k])) break
    if (/^\s*personaPrefix:/.test(lines[k])) { j = k; break }
  }
  if (j < 0) return ''
  const m = lines[j].match(/^(\s*)personaPrefix:\s*(.*)$/)
  const base = m[1].length
  const val = m[2].trim()
  if (val && !/^[|>][-+]?$/.test(val)) return val.replace(/^['"]|['"]$/g, '')
  const out = []
  for (let k = j + 1; k < lines.length; k++) {
    const l = lines[k]
    if (l.trim() === '') { out.push(''); continue }
    const ind = l.match(/^\s*/)[0].length
    if (ind <= base) break
    out.push(l.slice(Math.min(ind, base + 2)))
  }
  while (out.length && out[out.length - 1] === '') out.pop()
  return out.join('\n')
}
function writePrompt(src, text) {
  const block = String(text ?? '').replace(/\r\n/g, '\n').replace(/\s+$/, '').split('\n')
  const ind = '      '
  const lines = src ? src.split('\n') : []
  let i = lines.findIndex(l => /^\s*-\s+id:\s*system-prompt\s*$/.test(l))
  const rendered = ['    personaPrefix: |-', ...block.map(l => l.length ? ind + l : '')]
  if (i < 0) {
    const add = ['- id: system-prompt', '  config:', ...rendered]
    return (src.trimEnd() + '\n\n' + add.join('\n') + '\n').replace(/^\n+/, '')
  }
  let j = -1
  for (let k = i + 1; k < lines.length; k++) {
    if (/^\s*-\s+id:/.test(lines[k])) break
    if (/^\s*personaPrefix:/.test(lines[k])) { j = k; break }
  }
  if (j >= 0) {
    const base = lines[j].match(/^\s*/)[0].length
    let end = j + 1
    while (end < lines.length) {
      const l = lines[end]
      if (l.trim() === '') { end++; continue }
      if (l.match(/^\s*/)[0].length <= base) break
      end++
    }
    const out = [...lines.slice(0, j), ...rendered, ...lines.slice(end)]
    return out.join('\n')
  }
  // system-prompt exists without personaPrefix: insert after its config: line
  let c = -1
  for (let k = i + 1; k < lines.length; k++) {
    if (/^\s*-\s+id:/.test(lines[k])) break
    if (/^\s*config:\s*$/.test(lines[k])) { c = k; break }
  }
  if (c >= 0) return [...lines.slice(0, c + 1), ...rendered, ...lines.slice(c + 1)].join('\n')
  return [...lines.slice(0, i + 1), '  config:', ...rendered, ...lines.slice(i + 1)].join('\n')
}

function send(obj) { process.stdout.write(JSON.stringify(obj) + '\n') }
const rl = readline.createInterface({ input: process.stdin })
rl.on('line', async line => {
  if (!line.trim()) return
  let msg
  try { msg = JSON.parse(line) } catch { return }
  const { id, method, params } = msg
  if (id === undefined || id === null) return
  try {
    if (method === 'initialize') {
      send({ jsonrpc: '2.0', id, result: { protocolVersion: '2024-11-05', capabilities: { tools: {} }, serverInfo: SERVER } })
    } else if (method === 'tools/list') {
      send({ jsonrpc: '2.0', id, result: { tools: TOOLS } })
    } else if (method === 'tools/call') {
      const { name, arguments: args } = params || {}
      const text = await handleCall(name, args || {})
      send({ jsonrpc: '2.0', id, result: { content: [{ type: 'text', text }], isError: false } })
    } else if (method === 'ping') {
      send({ jsonrpc: '2.0', id, result: {} })
    } else {
      send({ jsonrpc: '2.0', id, error: { code: -32601, message: 'method not found: ' + method } })
    }
  } catch (e) {
    send({ jsonrpc: '2.0', id, result: { content: [{ type: 'text', text: 'ERROR: ' + e.message }], isError: true } })
  }
})
rl.on('close', () => process.exit(0))
process.stderr.write('device-bridge MCP running on stdio\n')
