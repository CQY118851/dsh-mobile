#!/usr/bin/env node
// Rebuild the self-built DSH-Android engine from official @deepseek-ai/dsh + this repo's
// Android adaptation (js/packages + build/adapted/), verify it, then optionally install it.
//
// Usage:
//   node rebuild-engine.mjs --version 0.3.0-rc.5            # build + verify only
//   node rebuild-engine.mjs --version 0.3.0-rc.5 --install  # build + verify + atomic install
//   node rebuild-engine.mjs --version 0.3.0-rc.5 --force    # ignore adaptation version mismatch
//
// Exit codes: 0 ok; 1 build/verify error; 2 adaptation version mismatch (re-adapt needed).
import fs from 'node:fs'
import path from 'node:path'
import { spawnSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'

const HERE = path.dirname(fileURLToPath(import.meta.url))
const SRC = HERE
const PKG_SRC = path.join(HERE, 'js-packages')
const ADAPTED = path.join(HERE, 'adapted')
const FILES_ROOT = '/data/user/0/dev.dsh.mobile/files'
const ENGINE = path.join(FILES_ROOT, 'engine')
const DSH_HOME = process.env.DSH_HOME || path.join(FILES_ROOT, 'dsh-home')
const BACKUPS = path.join(HERE, 'backups')
const NODE = process.execPath

const args = process.argv.slice(2)
const hasFlag = n => args.includes(n)
const getOpt = (n, d) => { const i = args.indexOf(n); return i >= 0 ? args[i + 1] : d }
const VERSION = getOpt('--version')
const FORCE = hasFlag('--force')
const INSTALL = hasFlag('--install')
if (!VERSION || !/^\d+\.\d+\.\d+(-[0-9A-Za-z.]+)?$/.test(VERSION)) {
  console.error('usage: node rebuild-engine.mjs --version <exact dsh version> [--install] [--force]')
  process.exit(1)
}
const STAGE = getOpt('--stage', path.join(HERE, 'stage-' + VERSION))
const log = (...a) => console.error('[rebuild]', ...a)
const fail = msg => { console.error('[rebuild] ERROR:', msg); process.exit(1) }
const cp = (src, dst) => fs.cpSync(src, dst, { recursive: true, force: true })
const rm = p => fs.rmSync(p, { recursive: true, force: true })

function cmpVersion(a, b) {
  const pa = String(a).split('-')[0].split('.').map(Number)
  const pb = String(b).split('-')[0].split('.').map(Number)
  for (let i = 0; i < 3; i++) if ((pa[i] || 0) !== (pb[i] || 0)) return (pa[i] || 0) - (pb[i] || 0)
  const ra = String(a).includes('-') ? String(a).split('-').slice(1).join('-') : ''
  const rb = String(b).includes('-') ? String(b).split('-').slice(1).join('-') : ''
  if (ra === rb) return 0
  if (!ra) return 1
  if (!rb) return -1
  const na = ra.split(/[.-]/), nb = rb.split(/[.-]/)
  for (let i = 0; i < Math.max(na.length, nb.length); i++) {
    if (na[i] === undefined) return -1
    if (nb[i] === undefined) return 1
    const x = /^\d+$/.test(na[i]) ? +na[i] : na[i]
    const y = /^\d+$/.test(nb[i]) ? +nb[i] : nb[i]
    if (x === y) continue
    if (typeof x === 'number' && typeof y === 'number') return x - y
    return String(x) < String(y) ? -1 : 1
  }
  return 0
}
function satisfies(version, range) {
  if (!range || range === '*' || range === 'latest') return true
  const base = version.split('-')[0].split('.').map(Number)
  if (range.startsWith('~')) {
    const b = range.slice(1).split('.').map(Number)
    return base[0] === b[0] && (b[1] === undefined || base[1] === b[1]) && cmpVersion(version, range.slice(1)) >= 0
  }
  if (range.startsWith('^')) {
    const b = range.slice(1).split('.').map(Number)
    return base[0] === b[0] && cmpVersion(version, range.slice(1)) >= 0
  }
  return version === range
}

// ── 1. pnpm install the official tree ─────────────────────────────────────────
log('stage', STAGE, 'dsh', VERSION)
rm(STAGE)
fs.mkdirSync(STAGE, { recursive: true })
fs.writeFileSync(path.join(STAGE, 'package.json'), JSON.stringify({
  name: 'dsh-android-engine',
  version: '0.1.0',
  private: true,
  dependencies: { '@deepseek-ai/dsh': VERSION, 'pnpm': '11.28.9' },
  overrides: { zod: '4.6.6' },
}, null, 2) + '\n')
fs.writeFileSync(path.join(STAGE, 'pnpm-workspace.yaml'), 'nodeLinker: hoisted\npackageImportMethod: copy\n')
const pnpmCandidates = [
  path.join(ENGINE, 'node_modules/pnpm/bin/pnpm.mjs'),
  path.join(HERE, 'stage-0.3.0-rc.5/node_modules/pnpm/bin/pnpm.mjs'),
]
const pnpm = pnpmCandidates.find(p => fs.existsSync(p))
if (!pnpm) fail('pnpm not found (looked in ' + pnpmCandidates.join(', ') + ')')
const dshPkg = path.join(STAGE, 'node_modules/@deepseek-ai/dsh/package.json')
let installedOk = false
for (const reg of ['https://registry.npmmirror.com', 'https://registry.npmjs.org']) {
  fs.writeFileSync(path.join(STAGE, '.npmrc'), `registry=${reg}\n`)
  rm(path.join(STAGE, 'node_modules')); rm(path.join(STAGE, 'pnpm-lock.yaml'))
  const inst = spawnSync(NODE, [pnpm, 'install'], { cwd: STAGE, encoding: 'utf8', timeout: 15 * 60 * 1000, maxBuffer: 32 * 1024 * 1024 })
  log('pnpm', reg, 'exit', inst.status, 'stdout tail:', (inst.stdout || '').trim().split('\n').slice(-2).join(' | '))
  if (fs.existsSync(dshPkg) && JSON.parse(fs.readFileSync(dshPkg, 'utf8')).version === VERSION) { installedOk = true; break }
}
if (!installedOk) fail('pnpm install did not produce @deepseek-ai/dsh@' + VERSION + ' from either registry')

// ── 2. copy our Android packages from js/packages ────────────────────────────
for (const dir of fs.readdirSync(PKG_SRC, { withFileTypes: true }).filter(d => d.isDirectory())) {
  const pkgDir = path.join(PKG_SRC, dir.name)
  const manifest = JSON.parse(fs.readFileSync(path.join(pkgDir, 'package.json'), 'utf8'))
  const dst = path.join(STAGE, 'node_modules', manifest.name)
  rm(dst)
  fs.mkdirSync(dst, { recursive: true })
  for (const f of manifest.files || []) {
    const s = path.join(pkgDir, f)
    if (!fs.existsSync(s)) fail('missing package file ' + path.join(manifest.name, f))
    cp(s, path.join(dst, f))
  }
  // engines.dsh + exact @deepseek-ai/dsh-* peer versions follow the engine version
  const pj = path.join(dst, 'package.json')
  const m2 = JSON.parse(fs.readFileSync(pj, 'utf8'))
  if (m2.engines?.dsh !== undefined) m2.engines.dsh = VERSION
  if (m2.peerDependencies) {
    for (const k of Object.keys(m2.peerDependencies)) {
      if (k.startsWith('@deepseek-ai/') && /^\d+\.\d+\.\d+/.test(m2.peerDependencies[k])) m2.peerDependencies[k] = VERSION
    }
  }
  fs.writeFileSync(pj, JSON.stringify(m2, null, 2) + '\n')
  log('copied package', manifest.name)
}

// ── 3. apply adaptation files + sharp wasm packages ──────────────────────────
const manifest = JSON.parse(fs.readFileSync(path.join(ADAPTED, 'manifest.json'), 'utf8'))
let mismatch = 0
for (const [pkg, want] of Object.entries(manifest.packages)) {
  const pj = path.join(STAGE, 'node_modules', pkg, 'package.json')
  if (!fs.existsSync(pj)) { log('MISSING package in stage:', pkg); mismatch++; continue }
  const have = JSON.parse(fs.readFileSync(pj, 'utf8')).version
  if (have !== want) { log(`ADAPTATION_VERSION_MISMATCH ${pkg}: stage=${have} adaptedFor=${want}`); mismatch++ }
}
if (mismatch > 0) {
  const msg = `${mismatch} adaptation package version mismatch(es); re-adapt build/adapted/ (and js/packages APIs) for dsh ${VERSION} before installing. Use --force to override.`
  if (!FORCE) { console.error('[rebuild] ' + msg); process.exit(2) }
  log('WARNING: --force with ' + msg)
}
for (const rel of Object.keys(manifest.files)) {
  const src = path.join(ADAPTED, 'files', rel)
  const dst = path.join(STAGE, 'node_modules', rel)
  if (!fs.existsSync(src)) fail('adapted file missing: ' + rel)
  fs.mkdirSync(path.dirname(dst), { recursive: true })
  cp(src, dst)
}
// the wasm sharp closure and its runtime dependency (pnpm drops them on android)
for (const rel of ['@img/sharp-wasm32', '@img/sharp-freebsd-wasm32', '@img/colour', '@emnapi/runtime']) {
  const src = path.join(ADAPTED, 'files', rel)
  if (!fs.existsSync(src)) fail('adapted dependency missing: ' + rel)
  cp(src, path.join(STAGE, 'node_modules', rel))
}
log('applied adapted files:', Object.keys(manifest.files).length, 'files')

// ── 4. remove symlinks and .bin dirs (android trees must be plain files) ─────
function cleanLinks(dir) {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    const p = path.join(dir, e.name)
    if (e.isSymbolicLink()) { fs.unlinkSync(p); continue }
    if (e.isDirectory()) {
      if (e.name === '.bin') { rm(p); continue }
      cleanLinks(p)
    }
  }
}
cleanLinks(path.join(STAGE, 'node_modules'))
log('symlinks removed')

// ── 5. verify ────────────────────────────────────────────────────────────────
let failed = false
const dc = spawnSync(NODE, [path.join(STAGE, 'node_modules/@deepseek-ai/dsh/lib/bin.js'), '--profile', 'android', '--dump-config'], {
  cwd: DSH_HOME, env: { ...process.env, DSH_HOME }, encoding: 'utf8', timeout: 120000,
})
const dcLines = (dc.stdout || '').split('\n').filter(Boolean).length
const dcBad = /skipping profile bundle|Error:/i.test(dc.stderr || '')
log('dump-config exit', dc.status, 'lines', dcLines, 'bad', dcBad)
if (dc.status !== 0 || dcLines < 300 || dcBad) { failed = true; console.error((dc.stderr || '').slice(0, 1500)) }

const sharpTest = spawnSync(NODE, ['--input-type=module', '-e', `import sharp from 'sharp'; const b = await sharp({ create: { width: 64, height: 48, channels: 3, background: { r: 200, g: 100, b: 50 } } }).jpeg().toBuffer(); console.log('SHARP_OK', b.length, sharp.versions.vips)`], {
  cwd: path.join(STAGE, 'node_modules'), encoding: 'utf8', timeout: 120000,
})
const sharpOk = /SHARP_OK/.test(sharpTest.stdout || '')
log('sharp self-test', sharpOk ? 'OK' : 'FAILED', (sharpTest.stdout || '').trim().slice(0, 100), (sharpTest.stderr || '').trim().slice(0, 200))
if (!sharpOk) failed = true

// peer sanity: cordis / loader must satisfy llm-service-lite's declared ranges
try {
  const lite = JSON.parse(fs.readFileSync(path.join(STAGE, 'node_modules/@snnh/dsh-llm-service-lite/package.json'), 'utf8'))
  for (const [dep, range] of Object.entries(lite.peerDependencies || {})) {
    if (!dep.startsWith('@deepseek-ai/')) continue
    const v = JSON.parse(fs.readFileSync(path.join(STAGE, 'node_modules', dep, 'package.json'), 'utf8')).version
    if (!satisfies(v, range)) { log(`PEER_MISMATCH ${dep}: have ${v}, llm-service-lite wants ${range}`); failed = true }
  }
} catch (e) { log('peer check skipped:', e.message) }

if (failed) fail('verification failed; installed engine untouched')

// ── 6. optional atomic install ───────────────────────────────────────────────
const summary = { ok: true, version: VERSION, stage: STAGE, dumpLines: dcLines, installed: false }
if (INSTALL) {
  const oldVersion = fs.existsSync(path.join(ENGINE, 'engine-version.txt')) ? fs.readFileSync(path.join(ENGINE, 'engine-version.txt'), 'utf8').trim() : 'unknown'
  const stamp = new Date().toISOString().replace(/[-:T]/g, '').slice(0, 14)
  const safeOld = oldVersion.replace(/[^0-9A-Za-z._-]/g, '_')
  const bak = path.join(BACKUPS, `${stamp}-engine-${safeOld}`)
  // prepare the complete new tree first (long part), then swap by rename
  const NEW = ENGINE + '.new'
  rm(NEW); fs.mkdirSync(NEW, { recursive: true })
  cp(path.join(STAGE, 'node_modules'), path.join(NEW, 'node_modules'))
  for (const f of ['package.json', 'pnpm-lock.yaml', 'pnpm-workspace.yaml']) fs.copyFileSync(path.join(STAGE, f), path.join(NEW, f))
  fs.writeFileSync(path.join(NEW, 'engine-version.txt'), VERSION + '-selfbuild\n')
  // DSH Mobile only skips the bundled-engine extraction when `.extracted` exists; preserve both markers.
  for (const marker of ['.extracted', '.installed']) if (fs.existsSync(path.join(ENGINE, marker))) fs.copyFileSync(path.join(ENGINE, marker), path.join(NEW, marker))
  fs.mkdirSync(bak, { recursive: true })
  const OLD = path.join(bak, 'engine-' + safeOld)
  fs.renameSync(ENGINE, OLD)
  try {
    fs.renameSync(NEW, ENGINE)
  } catch (e) {
    fs.renameSync(OLD, ENGINE)
    throw e
  }
  summary.installed = true
  summary.backup = OLD
  log('INSTALLED', VERSION + '-selfbuild (previous engine moved to ' + OLD + ') → restart the DSH app to take effect')
}
console.log(JSON.stringify(summary))
