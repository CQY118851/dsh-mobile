#!/usr/bin/env node
// Check official DeepSeek Harness updates for the standalone DSH Mobile app.
// Usage: /data/user/0/dev.dsh.mobile/files/bin/node <this file>
import fs from 'node:fs'

const ENGINE = '/data/user/0/dev.dsh.mobile/files/engine'
const APP = 'dev.dsh.mobile'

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
async function getJson(url, timeoutMs = 20000) {
  const ac = new AbortController()
  const t = setTimeout(() => ac.abort(), timeoutMs)
  try {
    const r = await fetch(url, { headers: { 'user-agent': 'dsh-mobile-selfdev', accept: 'application/json' }, signal: ac.signal })
    if (!r.ok) throw new Error('HTTP ' + r.status)
    return await r.json()
  } finally { clearTimeout(t) }
}
const out = { checkedAt: new Date().toISOString(), app: APP }
try {
  out.installedEngine = fs.readFileSync(ENGINE + '/engine-version.txt', 'utf8').trim()
  out.current = (out.installedEngine.match(/^\d+\.\d+\.\d+(?:-[0-9A-Za-z.]+)?/) || ['unknown'])[0]
} catch { out.current = 'unknown' }
try {
  let data = null, source = null
  for (const base of ['https://registry.npmmirror.com', 'https://registry.npmjs.org']) {
    try { data = await getJson(base + '/@deepseek-ai%2Fdsh'); source = base; break } catch (e) {}
  }
  if (!data) throw new Error('npm registry unreachable')
  out.distTags = data['dist-tags']
  out.registry = source
  const cands = [...new Set(Object.values(data['dist-tags']).filter(v => /^\d+\.\d+\.\d+/.test(v) && !/alpha|beta/i.test(v)))]
  cands.sort(cmpVersion)
  out.recommended = cands[cands.length - 1] || null
  out.updateAvailable = !!out.recommended && out.current !== 'unknown' && cmpVersion(out.recommended, out.current) > 0
} catch (e) { out.error = e.message; out.updateAvailable = null }
try {
  const rel = await getJson('https://api.github.com/repos/jackwener/DSH-Android/releases/latest')
  out.appRelease = { latestTag: String(rel.tag_name || '').replace(/^v/, ''), publishedAt: rel.published_at, url: rel.html_url }
} catch (e) { out.appReleaseError = e.message }
try {
  const c = await getJson('https://api.github.com/repos/jackwener/DSH-Android/commits?per_page=1')
  if (Array.isArray(c) && c[0]) out.upstream = { mainSha: c[0].sha, date: c[0].commit?.author?.date, message: (c[0].commit?.message || '').split('\n')[0] }
} catch (e) { out.upstreamError = e.message }
console.log(JSON.stringify(out, null, 2))
if (out.error) process.exit(1)
