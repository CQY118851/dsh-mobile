try {
  const fs = require('node:fs')
  const ws = require('/data/user/0/io.github.jackwener.dsh/files/home/dshtop-app/build/stage-web/node_modules/ws')
  const logFile = '/data/user/0/io.github.jackwener.dsh/files/home/tmp/ws-frames.log'
  const WebSocket = ws.WebSocket || ws
  const origEmit = WebSocket.prototype.emit
  WebSocket.prototype.emit = function (event, ...args) {
    if (event === 'message') {
      try {
        const data = args[0]
        const t = Buffer.isBuffer(data) ? data.toString('utf8') : String(data)
        fs.appendFileSync(logFile, 'C2S ' + t.slice(0, 6000) + '\n')
      } catch {}
    }
    return origEmit.call(this, event, ...args)
  }
  fs.appendFileSync(logFile, 'WSLOG ready\n')
} catch (e) { try { require('node:fs').appendFileSync('/data/user/0/io.github.jackwener.dsh/files/home/tmp/ws-frames.log', 'WSLOG ERR ' + e.message + '\n') } catch {} }
