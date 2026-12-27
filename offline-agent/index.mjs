#!/usr/bin/env node
// 轻量断网工作保护：只用 Node 内置模块，常量级内存，不加载本地大模型。
// 启动由 EngineService 负责；也可以手动执行 `node index.mjs --now` 立即保存。
import fs from 'node:fs'
import path from 'node:path'
import { execFileSync } from 'node:child_process'

const HOME = process.env.HOME || '/data/data/dev.dsh.mobile/files/home'
const DSH_HOME = process.env.DSH_HOME || path.join(path.dirname(HOME), 'dsh-home')
const FILES = path.dirname(DSH_HOME)
const ROOT = path.join(DSH_HOME, 'offline-agent')
const CKPTS = path.join(ROOT, 'checkpoints')
const LOG = path.join(ROOT, 'offline-agent.log')
const GIT = path.join(FILES, 'bin', 'git')
const CHECK_MS = 60 * 1000
const SNAP_MS = 5 * 60 * 1000
const KEEP = 20
const GIT_ENV = { ...process.env }
if (!GIT_ENV.GIT_EXEC_PATH) GIT_ENV.GIT_EXEC_PATH = path.join(FILES, 'git-core')
if (!GIT_ENV.GIT_TERMINAL_PROMPT) GIT_ENV.GIT_TERMINAL_PROMPT = '0'
const GIT_CMD = fs.existsSync(GIT) ? GIT : 'git'

function log(msg) {
  try {
    fs.mkdirSync(ROOT, { recursive: true })
    fs.appendFileSync(LOG, new Date().toISOString() + ' ' + msg + '\n')
  } catch {}
}

function stamp() {
  return new Date().toISOString().replace(/[:.]/g, '-')
}

function localTime() {
  try { return new Date().toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai' }) } catch { return new Date().toISOString() }
}

function git(args) {
  try {
    return execFileSync(GIT_CMD, args, { encoding: 'utf8', env: GIT_ENV, maxBuffer: 32 * 1024 * 1024 })
  } catch (e) {
    return null
  }
}

async function isOnline() {
  for (const url of ['https://api.deepseek.com/', 'https://www.baidu.com/']) {
    const ac = new AbortController()
    const timer = setTimeout(() => ac.abort(), 4000)
    try {
      const r = await fetch(url, { method: 'HEAD', signal: ac.signal })
      if (r && r.status) return true
    } catch { } finally {
      clearTimeout(timer)
    }
  }
  return false
}

function findGitRepos() {
  const found = new Set()
  const dirs = [HOME, path.join(HOME, 'projects'), path.join(HOME, 'dsh-android-src'), path.join(HOME, 'dshtop-app')]
  for (const d of dirs) {
    try {
      if (fs.existsSync(path.join(d, '.git'))) found.add(d)
      if (fs.existsSync(path.join(d, 'projects'))) continue
      if (fs.existsSync(d)) {
        for (const e of fs.readdirSync(d, { withFileTypes: true })) {
          if (e.isDirectory() && fs.existsSync(path.join(d, e.name, '.git'))) found.add(path.join(d, e.name))
        }
      }
    } catch {}
  }
  try {
    for (const e of fs.readdirSync(path.join(HOME, 'projects'), { withFileTypes: true })) {
      if (e.isDirectory() && fs.existsSync(path.join(HOME, 'projects', e.name, '.git'))) found.add(path.join(HOME, 'projects', e.name))
    }
  } catch {}
  return [...found].slice(0, 10)
}

function copyLimited(src, dst, maxBytes) {
  try {
    const st = fs.statSync(src)
    if (!st.isFile()) return 0
    const fd = fs.openSync(src, 'r')
    const len = Math.min(st.size, maxBytes)
    const buf = Buffer.allocUnsafe(len)
    const off = Math.max(0, st.size - len)
    fs.readSync(fd, buf, 0, len, off)
    fs.closeSync(fd)
    fs.mkdirSync(path.dirname(dst), { recursive: true })
    fs.writeFileSync(dst, buf)
    return len
  } catch {
    return 0
  }
}

function snapshotRepo(repo, snapDir) {
  const name = path.basename(repo).replace(/[^A-Za-z0-9._-]/g, '_')
  const out = path.join(snapDir, 'repos', name)
  fs.mkdirSync(out, { recursive: true })
  const branch = (git(['-C', repo, 'rev-parse', '--abbrev-ref', 'HEAD']) || '').trim()
  const status = git(['-C', repo, 'status', '--porcelain=v1']) || ''
  const diff = git(['-C', repo, 'diff', '--binary', 'HEAD']) || ''
  fs.writeFileSync(path.join(out, 'git-status.txt'), status)
  fs.writeFileSync(path.join(out, 'git-diff.patch'), diff)
  const untracked = (git(['-C', repo, 'ls-files', '--others', '--exclude-standard', '-z']) || '').split('\0').filter(Boolean)
  let copied = 0
  for (const rel of untracked.slice(0, 80)) {
    const abs = path.resolve(repo, rel)
    if (!abs.startsWith(repo + path.sep)) continue
    let st
    try { st = fs.statSync(abs) } catch { continue }
    if (!st.isFile() || st.size > 2 * 1024 * 1024) continue
    try {
      const dst = path.join(out, 'untracked', rel)
      fs.mkdirSync(path.dirname(dst), { recursive: true })
      fs.copyFileSync(abs, dst)
      copied++
    } catch {}
  }
  const head = (git(['-C', repo, 'rev-parse', '--short', 'HEAD']) || '').trim()
  return { name, branch, head, statusLines: status.split('\n').filter(Boolean), diffBytes: diff.length, untrackedCount: untracked.length, copied }
}

function findLatestSession() {
  const base = path.join(DSH_HOME, 'sessions')
  let best = null
  function walk(dir, depth) {
    if (depth > 6) return
    let ents
    try { ents = fs.readdirSync(dir, { withFileTypes: true }) } catch { return }
    for (const e of ents) {
      const p = path.join(dir, e.name)
      if (e.isDirectory()) walk(p, depth + 1)
      else if (e.isFile() && /\.(jsonl|json|zstd)$/.test(e.name)) {
        try {
          const st = fs.statSync(p)
          if (!best || st.mtimeMs > best.mtimeMs) best = { path: p, size: st.size, mtimeMs: st.mtimeMs }
        } catch {}
      }
    }
  }
  walk(base, 0)
  return best
}

function recentFiles() {
  const cutoff = Date.now() - 2 * 3600 * 1000
  const skip = new Set(['models', 'cache', 'node_modules', '.git', 'sessions', 'engine', 'logs', 'backups', 'offline-agent'])
  const out = []
  function walk(dir, depth) {
    if (depth > 4 || out.length > 80) return
    let ents
    try { ents = fs.readdirSync(dir, { withFileTypes: true }) } catch { return }
    for (const e of ents) {
      if (skip.has(e.name)) continue
      const p = path.join(dir, e.name)
      if (e.isDirectory()) walk(p, depth + 1)
      else if (e.isFile()) {
        try {
          const st = fs.statSync(p)
          if (st.mtimeMs > cutoff && st.size < 20 * 1024 * 1024) {
            out.push({ path: path.relative(HOME, p), mtimeMs: st.mtimeMs, size: st.size })
          }
        } catch {}
      }
    }
  }
  walk(HOME, 0)
  out.sort((a, b) => b.mtimeMs - a.mtimeMs)
  return out.slice(0, 40)
}

function prune() {
  try {
    const dirs = fs.readdirSync(CKPTS, { withFileTypes: true }).filter(e => e.isDirectory()).map(e => e.name).sort()
    for (const old of dirs.slice(0, Math.max(0, dirs.length - KEEP))) {
      try { fs.rmSync(path.join(CKPTS, old), { recursive: true, force: true }) } catch {}
    }
  } catch {}
}

async function snapshot(reason, online) {
  fs.mkdirSync(CKPTS, { recursive: true })
  const id = stamp()
  const dir = path.join(CKPTS, id)
  fs.mkdirSync(dir, { recursive: true })
  const lines = [
    '# 断网工作快照',
    '',
    '- 时间: ' + localTime(),
    '- 原因: ' + reason,
    '- 网络: ' + (online ? '在线' : '离线'),
    '- 主目录: ' + HOME,
    '- 说明: 轻量守护只用 Node 内置模块保存快照；不加载本地大模型。',
    '',
  ]
  const latest = findLatestSession()
  lines.push('## 最近会话')
  if (latest) {
    const backupName = latest.path.endsWith('.zstd') ? 'session-latest.jsonl.zstd' : 'session-latest.jsonl'
    const copied = copyLimited(latest.path, path.join(dir, backupName), 8 * 1024 * 1024)
    lines.push('- 源文件: ' + latest.path)
    lines.push('- 大小: ' + latest.size + ' 字节；备份: ' + copied + ' 字节（' + backupName + '）')
  } else lines.push('- 未找到会话文件')
  lines.push('')
  lines.push('## 未提交代码')
  const repos = findGitRepos()
  if (!repos.length) lines.push('- 未找到 Git 仓库')
  for (const repo of repos) {
    let r
    try { r = snapshotRepo(repo, dir) } catch (e) { lines.push('- ' + repo + '：快照失败 ' + e.message); continue }
    lines.push('### ' + r.name + ' (' + repo + ')')
    lines.push('- 分支: ' + (r.branch || '?') + '；HEAD: ' + (r.head || '?') + '；变更行数: ' + r.statusLines.length)
    lines.push('- diff: ' + r.diffBytes + ' 字节；未跟踪文件: ' + r.untrackedCount + '（已备份 ' + r.copied + ' 个小文件）')
    for (const s of r.statusLines.slice(0, 30)) lines.push('  - ' + s)
    lines.push('- 快照目录: repos/' + r.name + '/')
  }
  lines.push('')
  lines.push('## 最近 2 小时修改的其它文件')
  const recent = recentFiles()
  if (!recent.length) lines.push('- 无')
  for (const f of recent) lines.push('- ' + f.path + ' (' + f.size + 'B)')
  lines.push('')
  lines.push('## 恢复提示')
  lines.push('- 先看 session-latest*（当前会话为 zstd 压缩）和 recent 文件列表；Git 改动在 repos/*/git-diff.patch 与 untracked/。')
  lines.push('- 若引擎/会话已重启，读取本文件即可知道刚才在做的事情和未提交修改。')
  fs.writeFileSync(path.join(dir, 'resume.md'), lines.join('\n'))
  fs.writeFileSync(path.join(ROOT, 'latest.md'), lines.join('\n') + '\n\n快照目录: ' + dir + '\n')
  prune()
  log('snapshot reason=' + reason + ' online=' + online + ' files=' + latest?.size + ' gitRepos=' + repos.length + ' dir=' + dir)
  return dir
}

async function main() {
  fs.mkdirSync(ROOT, { recursive: true })
  if (process.argv.includes('--now')) {
    const online = await isOnline()
    console.log(await snapshot('手动保存', online))
    return
  }
  log('offline-agent started')
  let lastNet = null
  let lastSnap = 0
  for (;;) {
    let net = false
    try { net = await isOnline() } catch {}
    if (lastNet !== null && lastNet !== net) log('network ' + (net ? 'online' : 'OFFLINE'))
    const justOffline = lastNet !== false && net === false
    const trigger = fs.existsSync(path.join(ROOT, 'trigger'))
    if (justOffline || trigger || Date.now() - lastSnap > SNAP_MS) {
      const reason = trigger ? '外部触发' : justOffline ? '检测到断网' : (net ? '定时快照' : '断网定时快照')
      try {
        await snapshot(reason, net)
        lastSnap = Date.now()
      } catch (e) { log('snapshot error ' + e.message) }
      if (trigger) {
        try { fs.unlinkSync(path.join(ROOT, 'trigger')) } catch {}
      }
    }
    lastNet = net
    await new Promise(r => setTimeout(r, CHECK_MS))
  }
}

main().catch(e => { log('fatal ' + (e && e.message ? e.message : e)); process.exit(1) })
