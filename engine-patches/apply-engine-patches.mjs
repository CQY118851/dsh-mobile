#!/usr/bin/env node
// Apply the Android compatibility patches to a DSH engine directory.
// Usage: node engine-patches/apply-engine-patches.mjs [engineDir]
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const here = path.dirname(fileURLToPath(import.meta.url))
const target = process.argv[2] || '/data/data/dev.dsh.mobile/files/engine'
const srcRoot = path.join(here, 'node_modules')
const dstRoot = path.join(target, 'node_modules')

if (!fs.existsSync(path.join(dstRoot, '@deepseek-ai/dsh/package.json'))) {
  console.error(`[engine-patches] not a dsh engine directory: ${target}`)
  process.exit(1)
}
try {
  const v = JSON.parse(fs.readFileSync(path.join(dstRoot, '@deepseek-ai/dsh/package.json'), 'utf8')).version
  if (!String(v).startsWith('0.3.0-rc.5')) console.warn(`[engine-patches] warning: engine version ${v} (patches target 0.3.0-rc.5)`)
} catch {}

let count = 0
function walk(dir) {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    const p = path.join(dir, e.name)
    if (e.isDirectory()) { walk(p); continue }
    if (!e.isFile()) continue
    const rel = path.relative(srcRoot, p)
    const dst = path.join(dstRoot, rel)
    fs.mkdirSync(path.dirname(dst), { recursive: true })
    fs.copyFileSync(p, dst)
    console.log(`[engine-patches] ${rel}`)
    count++
  }
}
walk(srcRoot)
console.log(`[engine-patches] applied ${count} file(s) to ${target}; restart the engine to take effect.`)
