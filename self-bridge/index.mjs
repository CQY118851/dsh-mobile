// self-bridge: MCP stdio server + local self-modification HTTP port for DSH Mobile.
//
// Port: 127.0.0.1:38473 (localhost only), auth with the device-bridge token (files/device-bridge.token).
// Run modes:
//   node index.mjs              -> MCP stdio + HTTP port (normal, started by the engine)
//   node index.mjs --http-only  -> HTTP port only (daemon)
//   node index.mjs --no-http    -> MCP stdio only
//
// Endpoints: /health, /self/info, /self/exec, /self/read, /self/write, /self/list, /self/restart-engine
import http from 'node:http'
import fs from 'node:fs'
import fsp from 'node:fs/promises'
import path from 'node:path'
import { spawn } from 'node:child_process'
import readline from 'node:readline'

const FILES = '/data/user/0/dev.dsh.mobile/files'
const HOME = FILES + '/home'
const DSH_HOME = FILES + '/dsh-home'
const ENGINE = FILES + '/engine'
const TOKEN_FILE = FILES + '/device-bridge.token'
const BRIDGE = 'http://127.0.0.1:38472'
const PORT = 38473
const BASH = fs.existsSync(FILES + '/bin/bash') ? FILES + '/bin/bash' : '/system/bin/sh'
const SERVER = { name: 'self-bridge', version: '1.0.0' }
const MAX_BODY = 16 * 1024 * 1024
const MAX_OUTPUT = 2 * 1024 * 1024

const log = (...a) => { try { process.stderr.write('[self-bridge] ' + a.join(' ') + '\n') } catch {} }
const token = () => { try { return fs.readFileSync(TOKEN_FILE, 'utf8').trim() } catch { return '' } }
const uid = () => { try { return process.getuid() } catch { return null } }

function stamp() {
  const d = new Date()
  const p = n => String(n).padStart(2, '0')
  return d.getFullYear() + p(d.getMonth() + 1) + p(d.getDate()) + '-' + p(d.getHours()) + p(d.getMinutes()) + p(d.getSeconds())
}

/** Resolve a path and only allow files under the app's data dir. Relative paths are under files/. */
function safePath(p) {
  if (!p) throw new Error('path required')
  let abs = String(p).startsWith('/') ? path.resolve(String(p)) : path.resolve(FILES, String(p))
  const norm = abs.replace('/data/data/dev.dsh.mobile/files', '/data/user/0/dev.dsh.mobile/files')
  const root = '/data/user/0/dev.dsh.mobile/files'
  if (norm !== root && !norm.startsWith(root + '/')) throw new Error('path outside app files dir: ' + p)
  return abs
}

function normCwd(cwd) {
  if (!cwd) return HOME
  const abs = String(cwd).startsWith('/') ? path.resolve(String(cwd)) : path.resolve(HOME, String(cwd))
  return abs
}

function childEnv() {
  const env = {
    ...process.env,
    HOME,
    DSH_HOME,
    TMPDIR: FILES + '/cache/tmp',
    SHELL: '/system/bin/sh',
    LANG: 'C.UTF-8',
    PATH: FILES + '/bin:/system/bin:/system/xbin',
    GIT_EXEC_PATH: FILES + '/git-core',
    GIT_TEMPLATE_DIR: FILES + '/git-templates',
    GIT_SSL_CAINFO: FILES + '/certs/android-ca.pem',
    GIT_TERMINAL_PROMPT: '0',
  }
  if (!env.LD_LIBRARY_PATH) {
    try {
      // best effort: nativeLibraryDir symlink target of files/bin/node
      const real = fs.realpathSync(FILES + '/bin/node')
      env.LD_LIBRARY_PATH = path.dirname(real)
    } catch {}
  }
  return env
}

function runExec(command, opts = {}) {
  const timeout = Math.min(Math.max(Number(opts.timeoutMs || opts.timeout || 60000), 1000), 600000)
  const cwd = normCwd(opts.cwd)
  return new Promise(resolve => {
    const started = Date.now()
    let stdout = '', stderr = '', timedOut = false, done = false, child
    try {
      child = spawn(BASH, ['-lc', String(command)], { cwd, env: childEnv(), stdio: ['ignore', 'pipe', 'pipe'] })
    } catch (e) {
      resolve({ ok: false, code: null, timedOut: false, cwd, durationMs: 0, error: String(e), stdout: '', stderr: '' })
      return
    }
    const add = (cur, chunk) => cur.length >= MAX_OUTPUT ? cur : cur + chunk.toString('utf8').slice(0, MAX_OUTPUT - cur.length)
    child.stdout.on('data', c => { stdout = add(stdout, c) })
    child.stderr.on('data', c => { stderr = add(stderr, c) })
    const timer = setTimeout(() => { timedOut = true; try { child.kill('SIGKILL') } catch {} }, timeout)
    const finish = (code, signal, error) => {
      if (done) return
      done = true
      clearTimeout(timer)
      resolve({ ok: code === 0 && !timedOut, code, signal: signal || null, timedOut, cwd, durationMs: Date.now() - started, error: error || null, stdout, stderr })
    }
    child.on('error', e => finish(null, null, String(e)))
    child.on('close', (code, signal) => finish(code, signal, timedOut ? 'timeout after ' + timeout + 'ms' : (code === 0 ? null : 'exit code ' + code)))
  })
}

function readGitHead(repo) {
  try {
    const gitDir = path.join(repo, '.git')
    let head = fs.readFileSync(path.join(gitDir, 'HEAD'), 'utf8').trim()
    if (head.startsWith('ref: ')) {
      const ref = head.slice(5)
      const refFile = path.join(gitDir, ref)
      if (fs.existsSync(refFile)) head = fs.readFileSync(refFile, 'utf8').trim()
      else {
        const packed = path.join(gitDir, 'packed-refs')
        if (fs.existsSync(packed)) {
          for (const line of fs.readFileSync(packed, 'utf8').split('\n')) {
            if (line.endsWith(' ' + ref)) { head = line.split(' ')[0]; break }
          }
        }
      }
    }
    return head
  } catch { return null }
}

function info() {
  let engineVersion = null
  try { engineVersion = fs.readFileSync(ENGINE + '/engine-version.txt', 'utf8').trim() } catch {}
  let engineUrl = null
  try { engineUrl = fs.readFileSync(FILES + '/engine-url.txt', 'utf8').trim() } catch {}
  const repo = HOME + '/projects/dsh-mobile'
  return {
    ok: true,
    app: 'DSH Mobile',
    package: 'dev.dsh.mobile',
    pid: process.pid,
    uid: uid(),
    node: process.version,
    engineVersion,
    engineUrl,
    port: PORT,
    base: 'http://127.0.0.1:' + PORT,
    tokenFile: TOKEN_FILE,
    paths: { files: FILES, home: HOME, dshHome: DSH_HOME, engine: ENGINE },
    repo: { path: repo, head: readGitHead(repo) },
    rules: DSH_HOME + '/AGENTS.md',
    note: 'self port: POST/GET /self/exec, /self/read, /self/write, /self/list, /self/info, /self/restart-engine (x-dsh-token header)',
  }
}

async function readPath(p, opts = {}) {
  const abs = safePath(p)
  const st = await fsp.stat(abs)
  if (!st.isFile()) throw new Error('not a file: ' + p)
  const maxBytes = Math.min(Math.max(Number(opts.maxBytes) || 1024 * 1024, 1), 8 * 1024 * 1024)
  const buf = await fsp.readFile(abs)
  const slice = buf.length > maxBytes ? buf.subarray(0, maxBytes) : buf
  const encoding = opts.encoding === 'base64' ? 'base64' : 'utf8'
  return { ok: true, path: abs, size: buf.length, truncated: buf.length > maxBytes, encoding, content: slice.toString(encoding) }
}

async function writePath(p, content, opts = {}) {
  const abs = safePath(p)
  const encoding = opts.encoding === 'base64' ? 'base64' : 'utf8'
  const buf = Buffer.from(String(content ?? ''), encoding)
  await fsp.mkdir(path.dirname(abs), { recursive: true })
  let backup = null
  if (opts.backup !== false) {
    try {
      if (fs.existsSync(abs)) {
        backup = abs + '.bak-' + stamp()
        await fsp.copyFile(abs, backup)
      }
    } catch {}
  }
  await fsp.writeFile(abs, buf)
  return { ok: true, path: abs, bytes: buf.length, backup }
}

async function listPath(p) {
  const abs = safePath(p || '')
  const entries = await fsp.readdir(abs, { withFileTypes: true })
  const out = []
  for (const e of entries) {
    let size = null, mtime = null
    try { const st = await fsp.stat(path.join(abs, e.name)); size = st.size; mtime = st.mtime.toISOString() } catch {}
    out.push({ name: e.name, type: e.isDirectory() ? 'dir' : e.isSymbolicLink() ? 'link' : 'file', size, mtime })
  }
  return { ok: true, path: abs, entries: out }
}

async function restartEngine() {
  try {
    const ac = new AbortController()
    const t = setTimeout(() => ac.abort(), 8000)
    try {
      const r = await fetch(BRIDGE + '/engine/restart', { headers: { 'x-dsh-token': token() }, signal: ac.signal })
      const text = await r.text()
      return { ok: r.ok, status: r.status, body: text }
    } finally { clearTimeout(t) }
  } catch (e) {
    return { ok: false, error: String(e && e.message || e) }
  }
}

const TOOLS = [
  { name: 'self_info', description: 'Show DSH Mobile self-bridge info: self port 127.0.0.1:38473, engine version/URL, app paths, source repo HEAD, pid. Use this to discover the self-modification port.', inputSchema: { type: 'object', properties: {} } },
  { name: 'self_exec', description: 'Run a bash command as the app uid (HOME=files/home, internal bash/git/node available, same env as the engine). This is the self-modification shell: edit files, run git, rebuild the APK through Termux, etc. Returns stdout/stderr/exit code. Long build commands: raise timeoutMs.', inputSchema: { type: 'object', properties: { command: { type: 'string' }, cwd: { type: 'string' }, timeoutMs: { type: 'number' } }, required: ['command'] } },
  { name: 'self_read', description: 'Read a text file under the app files dir. Path relative to /data/user/0/dev.dsh.mobile/files (e.g. dsh-home/profiles/web/cordis.patch.yml or home/projects/dsh-mobile/README.md).', inputSchema: { type: 'object', properties: { path: { type: 'string' }, encoding: { type: 'string', enum: ['utf8', 'base64'] }, maxBytes: { type: 'number' } }, required: ['path'] } },
  { name: 'self_write', description: 'Write a file under the app files dir (auto backup unless backup=false; encoding utf8 or base64). Use this for self-config and source edits you are sure about.', inputSchema: { type: 'object', properties: { path: { type: 'string' }, content: { type: 'string' }, encoding: { type: 'string', enum: ['utf8', 'base64'] }, backup: { type: 'boolean' } }, required: ['path', 'content'] } },
  { name: 'self_list', description: 'List a directory under the app files dir.', inputSchema: { type: 'object', properties: { path: { type: 'string' } } } },
  { name: 'self_restart_engine', description: 'Restart the DSH engine via the device bridge (equivalent to device engine_restart; profile/plugin changes take effect).', inputSchema: { type: 'object', properties: {} } },
]

async function handleCall(name, args) {
  switch (name) {
    case 'self_info': return JSON.stringify(info(), null, 2)
    case 'self_exec': return JSON.stringify(await runExec(String(args.command ?? ''), { cwd: args.cwd, timeoutMs: args.timeoutMs }), null, 2)
    case 'self_read': return JSON.stringify(await readPath(args.path, args), null, 2)
    case 'self_write': return JSON.stringify(await writePath(args.path, args.content, args), null, 2)
    case 'self_list': return JSON.stringify(await listPath(args.path), null, 2)
    case 'self_restart_engine': return JSON.stringify(await restartEngine(), null, 2)
    default: throw new Error('unknown tool: ' + name)
  }
}

function json(res, code, obj) {
  const b = Buffer.from(typeof obj === 'string' ? obj : JSON.stringify(obj))
  res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8', 'Content-Length': b.length, 'Connection': 'close' })
  res.end(b)
}

async function readBody(req) {
  const chunks = []
  let size = 0
  for await (const c of req) {
    size += c.length
    if (size > MAX_BODY) throw new Error('body too large')
    chunks.push(c)
  }
  return Buffer.concat(chunks)
}

async function handleHttp(req, res) {
  try {
    const u = new URL(req.url, 'http://127.0.0.1')
    const p = u.pathname
    if (p === '/health') return json(res, 200, { ok: true, app: 'DSH Mobile', service: 'self-bridge', port: PORT, pid: process.pid })
    const provided = req.headers['x-dsh-token'] || u.searchParams.get('token')
    if (!provided || provided !== token()) return json(res, 403, { error: 'forbidden' })

    if (p === '/self/info') return json(res, 200, info())
    if (p === '/self/exec' || (p === '/' && u.searchParams.get('cmd'))) {
      let cmd = u.searchParams.get('cmd'), cwd = u.searchParams.get('cwd'), timeoutMs = Number(u.searchParams.get('timeout') || 0) || undefined
      if (req.method === 'POST') {
        const raw = (await readBody(req)).toString('utf8')
        if ((req.headers['content-type'] || '').includes('json')) {
          const j = JSON.parse(raw || '{}')
          cmd = j.command ?? j.cmd ?? cmd; cwd = j.cwd ?? cwd; timeoutMs = j.timeoutMs ?? timeoutMs
        } else if (raw) cmd = raw
      }
      if (!cmd) return json(res, 400, { error: 'command required (cmd=... or POST body)' })
      return json(res, 200, await runExec(cmd, { cwd, timeoutMs }))
    }
    if (p === '/self/read') {
      let args = { path: u.searchParams.get('path'), encoding: u.searchParams.get('encoding') || undefined, maxBytes: u.searchParams.get('maxBytes') || undefined }
      if (req.method === 'POST') {
        const raw = (await readBody(req)).toString('utf8')
        const j = JSON.parse(raw || '{}')
        args = { ...args, ...j }
      }
      return json(res, 200, await readPath(args.path, args))
    }
    if (p === '/self/write') {
      if (req.method !== 'POST') return json(res, 405, { error: 'POST required' })
      const raw = await readBody(req)
      let pathArg = u.searchParams.get('path'), content, encoding = u.searchParams.get('encoding') || undefined, backup = u.searchParams.get('backup') === '0' ? false : true
      if ((req.headers['content-type'] || '').includes('json')) {
        const j = JSON.parse(raw.toString('utf8') || '{}')
        pathArg = j.path ?? pathArg; content = j.content; encoding = j.encoding ?? encoding; if (j.backup === false) backup = false
      } else {
        content = raw.toString(encoding === 'base64' ? 'base64' : 'utf8')
      }
      if (!pathArg || content === undefined) return json(res, 400, { error: 'path and content required' })
      return json(res, 200, await writePath(pathArg, content, { encoding, backup }))
    }
    if (p === '/self/list') return json(res, 200, await listPath(u.searchParams.get('path')))
    if (p === '/self/restart-engine') return json(res, 200, await restartEngine())
    return json(res, 404, { error: 'not_found' })
  } catch (e) {
    try { json(res, 500, { ok: false, error: String(e && e.message || e) }) } catch {}
  }
}

function startHttp() {
  const srv = http.createServer((req, res) => { handleHttp(req, res) })
  srv.on('error', e => log('http error: ' + e.message))
  srv.listen(PORT, '127.0.0.1', () => log('HTTP self port listening on 127.0.0.1:' + PORT))
  return srv
}

function startMcp() {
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
      send({ jsonrpc: '2.0', id, result: { content: [{ type: 'text', text: 'ERROR: ' + (e && e.stack || e) }], isError: true } })
    }
  })
  rl.on('close', () => process.exit(0))
}

const httpOnly = process.argv.includes('--http-only')
const noHttp = process.argv.includes('--no-http')
if (!noHttp) startHttp()
if (httpOnly) {
  log('running HTTP only (port ' + PORT + ')')
  setInterval(() => {}, 1 << 30)
} else {
  startMcp()
  log('MCP running on stdio' + (noHttp ? '' : ' + HTTP port ' + PORT))
}
