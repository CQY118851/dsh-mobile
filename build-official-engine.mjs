// Build the DSH Mobile engine from the pristine official @deepseek-ai/dsh 0.3.0-rc.5 tree
// (only the mandatory Android glue: require-builtin exposes --expose-internals, flock via DSH_NATIVE_DIR,
// sharp wasm). Full package set is kept, only docs/tests/types/maps are removed.
import fs from 'node:fs'
import path from 'node:path'
import { spawnSync } from 'node:child_process'
const SRC = '/data/user/0/io.github.jackwener.dsh/files/home/tmp/official-test/node_modules'
const ADAPTED = '/data/data/io.github.jackwener.dsh/files/home/dsh-android-src/build/adapted/files'
const STAGE = '/data/data/io.github.jackwener.dsh/files/home/dshtop-app/build/stage-official'
const OUT = '/sdcard/Download/dshtop-build/engine.zip'
const log = (...a) => console.error('[official-engine]', ...a)
fs.rmSync(STAGE, { recursive: true, force: true }); fs.mkdirSync(STAGE, { recursive: true })
log('copying official tree...')
const cp = spawnSync('cp', ['-a', SRC, path.join(STAGE, 'node_modules')], { stdio: 'inherit' })
if (cp.status !== 0) process.exit(1)
// Android glue
for (const rel of ['node-addon-require-builtin/lib/index.js', '@deepseek-ai/node-addon-system/lib/flock.js']) {
  const s = path.join('/data/data/io.github.jackwener.dsh/files/home/dshtop-app/build/stage-web/node_modules', rel); const d = path.join(STAGE, 'node_modules', rel)
  if (!fs.existsSync(s)) { log('missing adapted', rel); process.exit(1) }
  fs.copyFileSync(s, d)
}
for (const rel of ['@img/sharp-wasm32', '@img/sharp-freebsd-wasm32', '@img/colour', '@emnapi/runtime']) {
  const s = path.join(ADAPTED, rel); const d = path.join(STAGE, 'node_modules', rel)
  fs.rmSync(d, { recursive: true, force: true }); fs.cpSync(s, d, { recursive: true })
}
for (const f of ['dist/sharp.cjs', 'dist/sharp.mjs']) fs.copyFileSync(path.join(ADAPTED, 'sharp', f), path.join(STAGE, 'node_modules/sharp', f))
fs.writeFileSync(path.join(STAGE, 'package.json'), JSON.stringify({ name: 'dshtop-engine', version: '0.1.0', private: true, dependencies: { '@deepseek-ai/dsh': '0.3.0-rc.5' } }, null, 2) + '\n')
fs.writeFileSync(path.join(STAGE, 'engine-version.txt'), '0.3.0-rc.5-official\n')
// light prune: docs/tests/types/maps only, never package dirs
let removed = 0
const rm = p => { fs.rmSync(p, { recursive: true, force: true }); removed++ }
const PKG_ROOT_DROP = new Set(['test', 'tests', 'docs', 'doc', '__tests__', 'example', 'examples', 'benchmark', 'benchmarks', '.github', 'prebuilds'])
function walkDir(dir, pkgDir) {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    const p = path.join(dir, e.name)
    if (e.isSymbolicLink()) { fs.unlinkSync(p); removed++; continue }
    if (e.isDirectory()) {
      if (dir === pkgDir && (PKG_ROOT_DROP.has(e.name) || e.name === '.bin')) { rm(p); continue }
      walkDir(p, pkgDir)
    } else {
      const n = e.name
      if (/\.(map|d\.ts|d\.mts|d\.cts|tsbuildinfo)$/.test(n)) { rm(p); continue }
      if (/^(README|CHANGELOG|HISTORY|CONTRIBUTING)/i.test(n) || /\.i18n\.yaml$/.test(n)) { rm(p); continue }
    }
  }
}
const NM = path.join(STAGE, 'node_modules')
for (const e of fs.readdirSync(NM, { withFileTypes: true })) {
  if (!e.isDirectory()) continue
  if (e.name.startsWith('@')) {
    for (const s of fs.readdirSync(path.join(NM, e.name), { withFileTypes: true })) if (s.isDirectory()) walkDir(path.join(NM, e.name, s.name), path.join(NM, e.name, s.name))
  } else walkDir(path.join(NM, e.name), path.join(NM, e.name))
}
log('removed', removed, 'non-runtime items')
const du = spawnSync('du', ['-sh', STAGE], { encoding: 'utf8' }); log('stage', (du.stdout || '').trim())
const z = spawnSync(process.execPath, ['/data/user/0/io.github.jackwener.dsh/files/home/dsh-android-src/build/engine-zip.mjs', STAGE, OUT, '/sdcard/Download/dshtop-build/engine.sha256', '/sdcard/Download/dshtop-build/engine-version.txt'], { stdio: 'inherit' })
process.exit(z.status || 0)
