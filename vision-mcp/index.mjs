// MCP stdio server: local image understanding via llama.cpp mtmd + MiniCPM-V 4.7 1B.
// The runtime lives in the APK native lib dir and the model files live in files/models.
import readline from 'node:readline'
import fs from 'node:fs'
import path from 'node:path'
import { spawn } from 'node:child_process'

const HOME = process.env.HOME || '/data/user/0/dev.dsh.mobile/files/home'
const DSH_HOME = process.env.DSH_HOME || path.join(path.dirname(HOME), 'dsh-home')
const DATA = path.dirname(DSH_HOME)
const NATIVE = process.env.DSH_NATIVE_DIR || ''
const MODEL = process.env.DSH_VISION_MODEL || path.join(DATA, 'models', 'MiniCPM-V-4_7-1B-Q4_K_M.gguf')
const MMPROJ = process.env.DSH_VISION_MMPROJ || path.join(DATA, 'models', 'mmproj-model-f16.gguf')
const BIN_CANDIDATES = [
  process.env.DSH_VISION_BIN,
  NATIVE ? path.join(NATIVE, 'libllama_mtmd_cli.so') : '',
  path.join(DATA, 'bin', 'llama-mtmd-cli'),
  path.join(HOME, 'bin', 'llama-mtmd-cli'),
].filter(Boolean)
const BIN = BIN_CANDIDATES.find(p => { try { return fs.existsSync(p) } catch { return false } }) || BIN_CANDIDATES[0] || ''
const CTX = Math.max(1024, Math.min(32768, Number(process.env.DSH_VISION_CTX) || 4096))
const THREADS = Math.max(1, Math.min(8, Number(process.env.DSH_VISION_THREADS) || 4))
const IMAGE_MAX = Math.max(64, Math.min(4096, Number(process.env.DSH_VISION_IMAGE_MAX_TOKENS) || 1024))
const TIMEOUT = Math.max(30000, Math.min(1100000, Number(process.env.DSH_VISION_TIMEOUT_MS) || 600000))
const SERVER = { name: 'vision', version: '1.0.0' }
const LOG = path.join(DATA, 'vision.log')
const LLAMA_LOG = path.join(DATA, 'vision-llama.log')

const TOOLS = [
  {
    name: 'vision_status',
    description: '检查本机视觉模型（MiniCPM-V 4.7 1B，llama.cpp mtmd）的运行时与模型文件是否就绪。',
    inputSchema: { type: 'object', properties: {} },
  },
  {
    name: 'analyze_image',
    description: '用本机 MiniCPM-V 4.7 1B（约 1B，离线、不走网络）理解图片：识别截图内容、OCR 文字、描述照片。图片读取/视觉编码较慢，通常需几十秒到数分钟。image 可为绝对路径，或相对工作目录/home 的路径。',
    inputSchema: {
      type: 'object',
      properties: {
        image: { type: 'string', description: '图片路径（PNG/JPEG/WebP），需 App 进程可读' },
        prompt: { type: 'string', description: '可选问题或任务；默认用简短中文描述图片并逐字识别可见文字' },
        max_tokens: { type: 'number', description: '最多生成 token 数，默认 256，范围 16-1024' },
      },
      required: ['image'],
    },
  },
]

function appendLog(line) {
  try { fs.appendFileSync(LOG, new Date().toISOString() + ' ' + line + '\n') } catch {}
}

function fileInfo(p) {
  try { const st = fs.statSync(p); return { path: p, exists: true, bytes: st.size } } catch { return { path: p, exists: false, bytes: 0 } }
}

function resolveImage(input) {
  const raw = String(input ?? '').trim()
  if (!raw) throw new Error('image 参数为空')
  const cands = path.isAbsolute(raw) ? [raw] : [path.resolve(HOME, raw), path.resolve(DATA, raw), path.resolve(process.cwd(), raw)]
  for (const c of cands) {
    try {
      if (fs.statSync(c).isFile()) return fs.realpathSync(c)
    } catch {}
  }
  throw new Error('找不到可读的图片文件: ' + raw)
}

function runVision(image, prompt, maxTokens) {
  if (!BIN || !fs.existsSync(BIN)) throw new Error('本地视觉运行时不存在: ' + (BIN || '(未配置 DSH_NATIVE_DIR)'))
  if (!fs.existsSync(MODEL)) throw new Error('视觉模型文件缺失: ' + MODEL)
  if (!fs.existsSync(MMPROJ)) throw new Error('视觉投影文件缺失: ' + MMPROJ)
  const args = [
    '-m', MODEL, '--mmproj', MMPROJ,
    '-c', String(CTX), '-n', String(maxTokens), '-t', String(THREADS),
    '--temp', '0.2', '--top-p', '0.9',
    '--image-max-tokens', String(IMAGE_MAX),
    '--log-file', LLAMA_LOG,
    '--image', image, '-p', prompt,
  ]
  const env = { ...process.env, LD_LIBRARY_PATH: [NATIVE, process.env.LD_LIBRARY_PATH].filter(Boolean).join(':') }
  try { fs.writeFileSync(LLAMA_LOG, '') } catch {}
  return new Promise((resolve, reject) => {
    const t0 = Date.now()
    const child = spawn(BIN, args, { env, stdio: ['ignore', 'pipe', 'pipe'] })
    let out = ''
    let err = ''
    let done = false
    const timer = setTimeout(() => {
      try { child.kill('SIGKILL') } catch {}
      finish(reject, new Error('本地视觉推理超时（' + Math.round(TIMEOUT / 1000) + '秒）'))
    }, TIMEOUT)
    const finish = (fn, value) => {
      if (done) return
      done = true
      clearTimeout(timer)
      fn(value)
    }
    child.stdout.setEncoding('utf8')
    child.stderr.setEncoding('utf8')
    child.stdout.on('data', d => {
      out += d
      if (out.length > 4 * 1024 * 1024) {
        try { child.kill('SIGKILL') } catch {}
        finish(reject, new Error('视觉模型输出过大'))
      }
    })
    child.stderr.on('data', d => {
      err += d
      if (err.length > 2 * 1024 * 1024) err = err.slice(-1024 * 1024)
    })
    child.on('error', e => finish(reject, e))
    child.on('close', code => {
      const secs = ((Date.now() - t0) / 1000).toFixed(1)
      if (code === 0) {
        let text = out.trim() || err.trim()
        if (!text) {
          try { text = fs.readFileSync(LLAMA_LOG, 'utf8').slice(-2000) } catch {}
          text = text.trim() ? ('（标准输出为空，附模型日志末尾）\n' + text.trim()) : '(模型没有输出)'
        }
        finish(resolve, { text, seconds: secs })
      }
      else finish(reject, new Error('llama-mtmd-cli 退出码 ' + code + '（' + secs + '秒）：' + String(err || out).trim().slice(-1500)))
    })
  })
}

async function handleCall(name, args) {
  if (name === 'vision_status') {
    const mi = fileInfo(MODEL)
    const pi = fileInfo(MMPROJ)
    return JSON.stringify({
      ready: !!(BIN && fs.existsSync(BIN) && mi.exists && pi.exists),
      engine: 'llama.cpp mtmd 1.2.0',
      model: 'MiniCPM-V 4.7 1B Q4_K_M',
      runtime: BIN,
      modelFile: mi,
      mmprojFile: pi,
      context: CTX,
      threads: THREADS,
      imageMaxTokens: IMAGE_MAX,
      timeoutSeconds: Math.round(TIMEOUT / 1000),
      llamaLog: LLAMA_LOG,
      note: '模型文件未打入 APK（约 1.8 GB），本体在 files/models；缺失时可用 ModelScope 的 OpenBMB/MiniCPM-V-4.7-1B-gguf 补齐。',
    }, null, 2)
  }
  if (name === 'analyze_image') {
    const image = resolveImage(args.image)
    const prompt = String(args.prompt || '请用简短中文描述这张图片，并逐字识别其中可见文字。')
    const maxTokens = Math.max(16, Math.min(1024, Number(args.max_tokens) || 256))
    appendLog('analyze start image=' + image + ' prompt=' + prompt.slice(0, 120))
    const r = await runVision(image, prompt, maxTokens)
    appendLog('analyze done ' + r.seconds + 's chars=' + r.text.length)
    return '本地视觉模型（MiniCPM-V 4.7 1B，' + r.seconds + '秒）：\n' + r.text
  }
  throw new Error('unknown tool: ' + name)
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
    send({ jsonrpc: '2.0', id, result: { content: [{ type: 'text', text: 'ERROR: ' + (e && e.message ? e.message : String(e)) }], isError: true } })
  }
})
rl.on('close', () => process.exit(0))
process.stderr.write('vision MCP running on stdio\n')
