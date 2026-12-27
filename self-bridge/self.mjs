#!/usr/bin/env node
// DSH Mobile self-modification port client (127.0.0.1:38473).
// Usage:
//   node ~/self.mjs info
//   node ~/self.mjs exec "<command>" [timeoutMs]
//   node ~/self.mjs read <path> [--base64]
//   node ~/self.mjs write <path> [content]     (content from argument, or stdin when omitted; env SELF_B64=1 for base64)
//   node ~/self.mjs list [path]
//   node ~/self.mjs restart-engine
import fs from 'node:fs'

const FILES = '/data/user/0/dev.dsh.mobile/files'
const BASE = 'http://127.0.0.1:38473'
const token = (() => { try { return fs.readFileSync(FILES + '/device-bridge.token', 'utf8').trim() } catch { return '' } })()

async function call(method, path, body) {
  const r = await fetch(BASE + path, {
    method,
    headers: { 'x-dsh-token': token, ...(body !== undefined ? { 'content-type': 'text/plain' } : {}) },
    body,
  })
  const text = await r.text()
  try { return { status: r.status, json: JSON.parse(text) } } catch { return { status: r.status, json: { raw: text } } }
}

const [cmd, ...rest] = process.argv.slice(2)
let res
if (cmd === 'info') res = await call('GET', '/self/info')
else if (cmd === 'exec') res = await call('POST', '/self/exec', rest.join(' '))
else if (cmd === 'read') res = await call('GET', '/self/read?path=' + encodeURIComponent(rest[0] || '') + (rest.includes('--base64') ? '&encoding=base64' : ''))
else if (cmd === 'write') {
  const content = rest.length > 1 ? rest.slice(1).join(' ') : fs.readFileSync(0, 'utf8')
  res = await call('POST', '/self/write?path=' + encodeURIComponent(rest[0] || '') + (process.env.SELF_B64 === '1' ? '&encoding=base64' : ''), content)
} else if (cmd === 'list') res = await call('GET', '/self/list?path=' + encodeURIComponent(rest[0] || ''))
else if (cmd === 'restart-engine') res = await call('POST', '/self/restart-engine')
else {
  console.error('usage: node ~/self.mjs info|exec <cmd> [timeoutMs]|read <path>|write <path> [content]|list [path]|restart-engine')
  process.exit(2)
}
console.log(JSON.stringify(res.json, null, 2))
process.exit(res.status >= 400 || (res.json && res.json.ok === false) ? 1 : 0)
