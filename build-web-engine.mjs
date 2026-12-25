#!/usr/bin/env node
// Build a pruned engine tree suitable for the standalone DSH Mobile app (web profile GUI + full plugin support).
// Input: installed self-built engine (0.3.0-rc.5); Output: stage-web/ tree + optional zip.
import fs from 'node:fs'
import path from 'node:path'
import { spawnSync } from 'node:child_process'

const HERE = path.dirname(new URL(import.meta.url).pathname)
const SRC = '/data/user/0/io.github.jackwener.dsh/files/engine/3f20c741b0a99b80'
const OUT = process.env.DSHTOP_OUT || '/sdcard/Download/dshtop-build'
const STAGE = path.join(HERE, 'stage-web')
const log = (...a) => console.error('[web-engine]', ...a)

fs.rmSync(STAGE, { recursive: true, force: true })
fs.mkdirSync(STAGE, { recursive: true })
log('copying engine tree...')
for (const f of ['node_modules', 'package.json', 'engine-version.txt']) {
  spawnSync('cp', ['-a', path.join(SRC, f), path.join(STAGE, f)], { stdio: 'inherit' })
}
const NM = path.join(STAGE, 'node_modules')
const rm = p => fs.rmSync(p, { recursive: true, force: true })
const exists = p => fs.existsSync(p)

// 1) big / unused packages
const dropPkgs = [
  '@deepseek-ai/dsh-experimental-inspector',
  '@deepseek-ai/libreoffice-kit',
  '@deepseek-ai/node-addon-system-linux-arm64', '@deepseek-ai/node-addon-system-linux-x64',
  '@deepseek-ai/node-addon-system-darwin-arm64', '@deepseek-ai/node-addon-system-darwin-x64',
  '@deepseek-ai/node-addon-system-win32-x64',
  'openai', '@anthropic-ai', '@google', '@aws-sdk', '@smithy', '@earendil-works', '@agentclientprotocol',
  '@esbuild', 'esbuild', '@koromix', '@vscode/ripgrep',
  'sherpa-onnx-node', 'sherpa-onnx-win-x64', 'sherpa-onnx-linux-x64', 'sherpa-onnx-darwin-arm64',
  '@deepseek-ai/dsh-experimental-cua-win32-x64', '@deepseek-ai/dsh-experimental-cua-darwin-arm64',
  '@deepseek-ai/dsh-experimental-cua-linux-x64', '@deepseek-ai/dsh-experimental-cua-linux-arm64',
]
for (const p of dropPkgs) { if (exists(path.join(NM, p))) { rm(path.join(NM, p)); log('drop', p) } }
for (const e of fs.readdirSync(path.join(NM, '@deepseek-ai'), { withFileTypes: true })) {
  if (/^(libreoffice-kit-|dsh-experimental-cua-)/.test(e.name)) { rm(path.join(NM, '@deepseek-ai', e.name)); log('drop', '@deepseek-ai/' + e.name) }
}

// 2) conservative pruning of non-runtime files (only package-root test/docs dirs, not nested code dirs like yaml/dist/doc)
let removed = 0
const PKG_ROOT_DROP = new Set(['test', 'tests', 'docs', 'doc', '__tests__', 'example', 'examples', 'benchmark', 'benchmarks', '.github', 'prebuilds'])
function prunePkg(pkgDir, pkgRel) {
  // drop package-level test/docs directories
  for (const ent of fs.readdirSync(pkgDir, { withFileTypes: true })) {
    if (ent.isDirectory() && PKG_ROOT_DROP.has(ent.name)) { rm(path.join(pkgDir, ent.name)); removed++ }
  }
  for (const rel of ['node-pty/prebuilds', 'node-pty/build', 'node-pty/third_party', 'node-pty/src', 'node-pty/deps',
    'koffi/build', 'koffi/src',
    'pnpm/dist/node_modules/node-gyp', 'pnpm/dist/node-gyp-bin', 'pnpm/dist/vendor']) {
    if (rel.startsWith(pkgRel + '/')) {
      const sub = path.join(NM, rel)
      if (exists(sub)) { rm(sub); removed++ }
    }
  }
  if (pkgRel === 'pnpm') {
    for (const d of ['pnpm/dist/node_modules/@reflink']) { const p = path.join(NM, d); if (exists(p)) { rm(p); removed++ } }
  }
  ;(function walk(dir) {
    let ents = []
    try { ents = fs.readdirSync(dir, { withFileTypes: true }) } catch { return }
    for (const e of ents) {
      const p = path.join(dir, e.name)
      const rel = path.relative(NM, p)
      if (e.isSymbolicLink()) { fs.unlinkSync(p); removed++; continue }
      if (e.isDirectory()) { walk(p); continue }
      if (e.isFile()) {
        const n = e.name
        const inWasmSharp = rel.startsWith('@img/sharp-wasm32/') || rel.startsWith('@img/sharp-freebsd-wasm32/')
        if (/\.(map|d\.ts|d\.mts|d\.cts|tsbuildinfo|dylib|dll|exe|pdb)$/.test(n)) { rm(p); removed++; continue }
        if (/^(README|CHANGELOG|HISTORY|CONTRIBUTING)/i.test(n)) { rm(p); removed++; continue }
        if (/\.i18n\.yaml$/.test(n)) { rm(p); removed++; continue }
        if (n.endsWith('.node') && !inWasmSharp) { rm(p); removed++; continue }
      }
    }
  })(pkgDir)
}
rm(path.join(NM, '.bin'))
for (const e of fs.readdirSync(NM, { withFileTypes: true })) {
  if (!e.isDirectory() || e.name === '.pnpm') continue
  if (e.name.startsWith('@')) {
    for (const s of fs.readdirSync(path.join(NM, e.name), { withFileTypes: true })) {
      if (s.isDirectory()) prunePkg(path.join(NM, e.name, s.name), e.name + '/' + s.name)
    }
  } else {
    prunePkg(path.join(NM, e.name), e.name)
  }
}
log('pruned files', removed)

// 3) report size
const du = spawnSync('du', ['-sk', STAGE], { encoding: 'utf8' })
log('stage size KB:', (du.stdout || '').trim().split(/\s+/)[0])

// 4) smoke-test boot of web profile on the pruned tree
const testHome = path.join(HERE, 'web-smoke')
rm(testHome); fs.mkdirSync(testHome, { recursive: true })
const NATIVE = '/data/app/~~5w991BIvBMspZOEOCJMryQ==/io.github.jackwener.dsh-MYoG0n_ul6qcqZ1YtvmHuQ==/lib/arm64'
const realHome = '/data/user/0/io.github.jackwener.dsh/files/home'
const { spawn } = await import('node:child_process')
const child = spawn(process.execPath, ['--expose-internals', path.join(STAGE, 'node_modules/@deepseek-ai/dsh/lib/bin.js'), '--profile', 'web', '--no-open', '--port', '18082'], {
  cwd: testHome, env: { ...process.env, HOME: realHome, TMPDIR: realHome, TZ: 'Asia/Shanghai', DSH_HOME: testHome, DSH_NODE_BIN: process.execPath, DSH_NATIVE_DIR: NATIVE },
})
let out = ''
let found = false
const done = new Promise(resolve => {
  const timer = setTimeout(() => resolve('timeout'), 45000)
  const onData = d => {
    out += d.toString()
    if (!found && /dsh web: (http:\/\/127\.0\.0\.1:18082\/[^\s]*)/.test(out)) {
      found = true; clearTimeout(timer); resolve('ok')
    }
  }
  child.stdout.on('data', onData); child.stderr.on('data', onData)
  child.on('exit', code => { if (!found) { clearTimeout(timer); resolve('exit ' + code) } })
})
const r = await done
try { child.kill('SIGTERM') } catch {}
if (r !== 'ok') { log('WEB SMOKE FAILED:', r); console.error(out.slice(0, 4000)); process.exit(1) }
log('web smoke OK:', out.match(/dsh web: (http:\/\/127\.0\.0\.1:18082\/[^\s]*)/)[1].slice(0, 60) + '...')
await new Promise(r2 => setTimeout(r2, 500))
process.exit(0)
