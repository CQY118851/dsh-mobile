#!/usr/bin/env node
// Prepare the template home shipped in the DSH Mobile APK assets.
// Layout (extracted to files/):  home/adb-lib/...  and  dsh-home/...
import fs from 'node:fs'
import path from 'node:path'
import { spawnSync } from 'node:child_process'

const HERE = path.dirname(new URL(import.meta.url).pathname)
const OLD_DSH = '/data/user/0/io.github.jackwener.dsh/files/dsh-home'
const OLD_HOME = '/data/user/0/io.github.jackwener.dsh/files/home'
const APP = 'dev.dsh.mobile'
const FILES = `/data/user/0/${APP}/files`
const BASE = path.join(HERE, 'template')
const rm = p => fs.rmSync(p, { recursive: true, force: true })
const cp = (a, b) => spawnSync('cp', ['-a', a, b], { stdio: 'inherit' })
const log = (...a) => console.error('[dshhome]', ...a)

rm(BASE)
const home = path.join(BASE, 'home/adb-lib')
const dsh = path.join(BASE, 'dsh-home')
fs.mkdirSync(home, { recursive: true })
fs.mkdirSync(path.join(dsh, 'profiles/web'), { recursive: true })
fs.mkdirSync(path.join(BASE, 'certs'), { recursive: true })
try {
  const caSrc = '/data/user/0/io.github.jackwener.dsh/files/certs/android-ca.pem'
  if (fs.existsSync(caSrc)) cp(caSrc, path.join(BASE, 'certs/android-ca.pem'))
} catch (e) { log('ca copy failed', e.message) }

// 1. adb-lib core + paired keys (same keypair keeps the existing adb authorization)
for (const f of ['adb-cli.mjs', 'adb-channel.mjs', 'mdns-adb.mjs']) cp(path.join(OLD_HOME, 'adb-lib', f), path.join(home, f))
cp(path.join(OLD_HOME, 'adb-lib/keys'), path.join(home, 'keys'))

// 2. AGENTS.md + skills + memory (long-term memory continuity) + mcp-servers
cp(path.join(OLD_DSH, 'AGENTS.md'), path.join(dsh, 'AGENTS.md'))
cp(path.join(OLD_DSH, 'skills'), path.join(dsh, 'skills'))
cp(path.join(OLD_DSH, 'memory'), path.join(dsh, 'memory'))
cp(path.join(OLD_DSH, 'mcp-servers'), path.join(dsh, 'mcp-servers'))
cp(path.join(HERE, 'mcp/device-bridge'), path.join(dsh, 'mcp-servers/device-bridge'))
// NOTE: old DSH-Android credentials (.credentials.yaml / llm-deepseek) are NOT copied here:
// a stored DeepSeek account grant makes the standalone-node web engine SIGSEGV on this device.
// The new app generates its own empty credentials file on first start.

// 3. fix the adb-bridge import path for the new app
const bridge = path.join(dsh, 'mcp-servers/adb-bridge/index.mjs')
let s = fs.readFileSync(bridge, 'utf8')
s = s.replaceAll('/data/user/0/io.github.jackwener.dsh/files/home/adb-lib/adb-cli.mjs', `${FILES}/home/adb-lib/adb-cli.mjs`)
fs.writeFileSync(bridge, s)

// 4. web profile skeleton (same as the shipped web template)
fs.writeFileSync(path.join(dsh, 'profiles/web/package.json'), JSON.stringify({
  name: 'dsh-profile-web', private: true, dependencies: {},
  dsh: { profile: { bundles: ['@deepseek-ai/dsh-base', '@deepseek-ai/dsh-web-app'] } },
}, null, 2) + '\n')
fs.writeFileSync(path.join(dsh, 'profiles/web/cordis.yml'), '# dsh profile root — empty; the tree is composed from bundles + cordis.patch.yml\n[]\n')
fs.writeFileSync(path.join(dsh, 'profiles/web/pnpm-workspace.yaml'), 'packages: []\n')

// 5. web profile patch: persona, settings, MCP servers (paths point at the new app)
const oldPatch = fs.readFileSync(path.join(OLD_DSH, 'profiles/android/cordis.patch.yml'), 'utf8')
const personaEnd = oldPatch.indexOf('# ── 会话历史检索')
const persona = oldPatch.slice(oldPatch.indexOf('- id: system-prompt'), personaEnd).trimEnd()
const patch = `# DSH Mobile web profile patch layer
${persona}

- id: session-query-sqlite
  config:
    path: ':memory:'
    openAt: first-search

- id: llm-pi-ai
  disabled: true

- id: compaction-basic
  config:
    thresholdRatio: 0.9

- insert:
    - id: tool-session-query
      name: '@deepseek-ai/dsh-tool-session-query'
    - id: auto-review
      name: '@deepseek-ai/dsh-experimental-auto-review'
    - id: tool-present
      name: '@deepseek-ai/dsh-tool-present'

    - id: mcp-memory
      name: '@deepseek-ai/dsh-mcp-client'
      config:
        transport: stdio
        serverName: memory
        command: ${FILES}/bin/node
        args:
          - ${FILES}/dsh-home/mcp-servers/node_modules/@modelcontextprotocol/server-memory/dist/index.js
        cwd: ${FILES}/dsh-home/mcp-servers
        env:
          MEMORY_FILE_PATH: ${FILES}/dsh-home/memory/mcp-graph.json
        toolCallTimeoutMs: 30000
        reconnect:
          enabled: true
          initialDelayMs: 500
          maxDelayMs: 30000
          maxAttempts: 8

    - id: mcp-thinking
      name: '@deepseek-ai/dsh-mcp-client'
      config:
        transport: stdio
        serverName: thinking
        command: ${FILES}/bin/node
        args:
          - ${FILES}/dsh-home/mcp-servers/node_modules/@modelcontextprotocol/server-sequential-thinking/dist/index.js
        cwd: ${FILES}/dsh-home/mcp-servers
        toolCallTimeoutMs: 60000
        reconnect:
          enabled: true
          initialDelayMs: 500
          maxDelayMs: 30000
          maxAttempts: 8

    - id: mcp-adb
      name: '@deepseek-ai/dsh-mcp-client'
      config:
        transport: stdio
        serverName: adb
        command: ${FILES}/bin/node
        args:
          - ${FILES}/dsh-home/mcp-servers/adb-bridge/index.mjs
        cwd: ${FILES}/dsh-home/mcp-servers/adb-bridge
        toolCallTimeoutMs: 60000
        reconnect:
          enabled: true
          initialDelayMs: 500
          maxDelayMs: 30000
          maxAttempts: 8

    - id: mcp-device
      name: '@deepseek-ai/dsh-mcp-client'
      config:
        transport: stdio
        serverName: device
        command: ${FILES}/bin/node
        args:
          - ${FILES}/dsh-home/mcp-servers/device-bridge/index.mjs
        cwd: ${FILES}/dsh-home/mcp-servers/device-bridge
        toolCallTimeoutMs: 120000
        reconnect:
          enabled: true
          initialDelayMs: 500
          maxDelayMs: 30000
          maxAttempts: 8
`
fs.writeFileSync(path.join(dsh, 'profiles/web/cordis.patch.yml'), patch)

// 6. selfdev (agent self-extension / self-update interfaces, engine rebuild tooling, app source)
cp(path.join(HERE, 'selfdev'), path.join(dsh, 'selfdev'))
cp(path.join(HERE, '..', 'app'), path.join(dsh, 'selfdev', 'app-src'))
cp(path.join(HERE, '..', 'libs-java'), path.join(dsh, 'selfdev', 'app-src', 'libs-java'))

// 7. AGENTS.md preamble for this standalone app (old DSH-Android paths below are historical)
const agentsFile = path.join(dsh, 'AGENTS.md')
const oldAgents = fs.readFileSync(agentsFile, 'utf8')
const preamble = `# DSH Mobile（独立新软件）运行环境

- 这是独立软件 **DSH Mobile**（包名 dev.dsh.mobile）：官方 DeepSeek Harness 0.3.0-rc.5 完整引擎 + 官方 Web UI，已内嵌 Shizuku shell 与 Termux 命令能力。
- 路径：App 数据 \`/data/user/0/dev.dsh.mobile/files/\`；DSH_HOME=\`files/dsh-home\`；引擎=\`files/engine\`；内置 Node=\`files/bin/node\`；HOME=\`files/home\`（含 adb 配对密钥）。
- 工具：官方内置工具 + MCP \`memory\`、\`thinking\`、\`adb\`（无线调试 adb_shell 等）、\`device\`（device_info / shizuku_status / shizuku_request_permission / shizuku_shell / termux_run / engine_restart / engine_log）。
- 自扩展/自更新接口与文档：\`files/dsh-home/selfdev/README.md\`、\`UPDATE-ENGINE.md\`、\`REBUILD-APP.md\`；检查官网更新：\`files/bin/node files/dsh-home/selfdev/check-official.mjs\`。
- 注意：下文旧路径 \`/data/user/0/io.github.jackwener.dsh/...\` 与旧 DSH-Android 软件相关说明属于历史记录，本软件不适用；个人档案、技能、考公、HiFi、命理等长期记忆仍然有效。

---

`
fs.writeFileSync(agentsFile, preamble + oldAgents)
log('template ready at', BASE)
const du = spawnSync('du', ['-sh', BASE], { encoding: 'utf8' })
log('template size', (du.stdout || '').trim())
