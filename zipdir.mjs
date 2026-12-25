// Minimal deterministic zip writer for the DSH Mobile app assets (deflate, UTF-8 names, no symlinks).
// usage: node zipdir.mjs <srcDir> <outZip>
import fs from 'node:fs'
import path from 'node:path'
import zlib from 'node:zlib'
const [srcRoot, outZip] = process.argv.slice(2)
if (!srcRoot || !outZip) { console.error('usage: node zipdir.mjs <srcDir> <outZip>'); process.exit(1) }
const CRC = (() => { const t = new Uint32Array(256); for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = (c & 1) ? (0xEDB88320 ^ (c >>> 1)) : (c >>> 1); t[n] = c >>> 0 } return t })()
const crc32 = b => { let c = 0xFFFFFFFF; for (let i = 0; i < b.length; i++) c = CRC[(c ^ b[i]) & 0xFF] ^ (c >>> 8); return (c ^ 0xFFFFFFFF) >>> 0 }
function walk(dir, rel, out) {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    const r = rel ? rel + '/' + e.name : e.name
    const p = path.join(dir, e.name)
    if (e.isSymbolicLink()) continue
    if (e.isDirectory()) walk(p, r, out)
    else if (e.isFile()) out.push({ rel: r, abs: p })
  }
}
const files = []
walk(srcRoot, '', files)
files.sort((a, b) => a.rel < b.rel ? -1 : a.rel > b.rel ? 1 : 0)
const fd = fs.openSync(outZip, 'w')
let offset = 0
const central = []
const write = b => { fs.writeSync(fd, b, 0, b.length, offset); offset += b.length }
for (const f of files) {
  const buf = fs.readFileSync(f.abs)
  const crc = crc32(buf)
  const comp = zlib.deflateRawSync(buf, { level: 6 })
  const name = Buffer.from(f.rel, 'utf8')
  const lh = Buffer.alloc(30)
  lh.writeUInt32LE(0x04034b50, 0); lh.writeUInt16LE(20, 4); lh.writeUInt16LE(0x0800, 6); lh.writeUInt16LE(8, 8)
  lh.writeUInt16LE(0, 10); lh.writeUInt16LE(23073, 12) // 2025-01-01
  lh.writeUInt32LE(crc, 14); lh.writeUInt32LE(comp.length, 18); lh.writeUInt32LE(buf.length, 22)
  lh.writeUInt16LE(name.length, 26); lh.writeUInt16LE(0, 28)
  const lo = offset; write(lh); write(name); write(comp)
  central.push({ name, crc, csize: comp.length, usize: buf.length, lo })
}
const cdStart = offset
for (const e of central) {
  const ch = Buffer.alloc(46)
  ch.writeUInt32LE(0x02014b50, 0); ch.writeUInt16LE((3 << 8) | 20, 4); ch.writeUInt16LE(20, 6); ch.writeUInt16LE(0x0800, 8); ch.writeUInt16LE(8, 10)
  ch.writeUInt16LE(0, 12); ch.writeUInt16LE(23073, 14); ch.writeUInt32LE(e.crc, 16); ch.writeUInt32LE(e.csize, 20); ch.writeUInt32LE(e.usize, 24)
  ch.writeUInt16LE(e.name.length, 28); ch.writeUInt16LE(0, 30); ch.writeUInt16LE(0, 32); ch.writeUInt16LE(0, 34); ch.writeUInt16LE(0, 36)
  ch.writeUInt32LE((0o100644 << 16) >>> 0, 38); ch.writeUInt32LE(e.lo, 42)
  write(ch); write(e.name)
}
const cdSize = offset - cdStart
const eocd = Buffer.alloc(22)
eocd.writeUInt32LE(0x06054b50, 0); eocd.writeUInt16LE(0, 4); eocd.writeUInt16LE(0, 6)
eocd.writeUInt16LE(central.length, 8); eocd.writeUInt16LE(central.length, 10); eocd.writeUInt32LE(cdSize, 12); eocd.writeUInt32LE(cdStart, 16); eocd.writeUInt16LE(0, 20)
write(eocd); fs.closeSync(fd)
console.log('zip', outZip, offset, 'bytes', central.length, 'files')
