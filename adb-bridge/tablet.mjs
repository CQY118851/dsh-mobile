// Xiaomi Pad 6 connection helper for phone-side MCP tools and CLI.
// Resolution order: explicit address -> saved address -> mDNS -> scan the last IP for a changed port.
import fs from 'node:fs';
import os from 'node:os';
import net from 'node:net';
import dgram from 'node:dgram';
import { fileURLToPath } from 'node:url';
import { parseResponses } from '/data/user/0/dev.dsh.mobile/files/home/adb-lib/mdns-adb.mjs';

const HOME = '/data/user/0/dev.dsh.mobile/files/home';
const APP_FILES = '/data/user/0/dev.dsh.mobile/files';
const STATE_FILE = APP_FILES + '/tablet-adb.json';
const ADB_ROOT = '/data/local/tmp/adbroot/data/data/com.termux/files/usr';
const ADB_ENV = `P=${ADB_ROOT}; export HOME=/data/local/tmp/adbhome LD_LIBRARY_PATH=$P/lib; `;
const TABLET_MODEL = '23043RP34C';
const TABLET_NAME = 'Xiaomi Pad 6';
const SCAN_START = 30000;
const SCAN_END = 61000;
const SCAN_CONCURRENCY = 1000;
const SCAN_PORT_TIMEOUT = 120;
const q = s => `'${String(s).replace(/'/g, `'\\''`)}'`;
const short = (s, n = 220) => String(s ?? '').replace(/\s+/g, ' ').trim().slice(0, n);

if (!process.env.HOME || !fs.existsSync(process.env.HOME + '/adb-lib/keys/dsh-adb.key.pem')) process.env.HOME = HOME;
const { connectAny } = await import(HOME + '/adb-lib/adb-cli.mjs');

export async function phoneShell(cmd, timeout = 30000) {
  const { ch } = await connectAny();
  try { return await ch.shell(cmd, timeout); } finally { ch.close(); }
}

async function adbOnPhone(args, timeout = 30000) {
  if (!Array.isArray(args)) args = [String(args)];
  return phoneShell(`${ADB_ENV}$P/bin/adb ${args.map(q).join(' ')} 2>&1`, timeout);
}

function normalizeAddr(input) {
  const m = String(input ?? '').trim().match(/^(\d{1,3}(?:\.\d{1,3}){3}):(\d{1,5})$/);
  if (!m) return null;
  const ip = m[1], port = Number(m[2]);
  if (port < 1 || port > 65535 || !ip.split('.').every(p => Number(p) >= 0 && Number(p) <= 255)) return null;
  return { ip, port, address: ip + ':' + port };
}

export function readTabletState() {
  try {
    const j = JSON.parse(fs.readFileSync(STATE_FILE, 'utf8'));
    if (!j || !normalizeAddr(j.address)) return null;
    return j;
  } catch { return null; }
}

function saveTabletState(state) {
  try { fs.writeFileSync(STATE_FILE, JSON.stringify(state, null, 2) + '\n'); fs.chmodSync(STATE_FILE, 0o600); } catch {}
}

function localIPv4s() {
  const out = new Set();
  try {
    for (const iface of Object.values(os.networkInterfaces())) {
      for (const a of iface || []) if (a && a.family === 'IPv4' && !a.internal) out.add(a.address);
    }
  } catch {}
  return out;
}

function qname(n) {
  const out = [];
  for (const p of n.split('.')) { const b = Buffer.from(p); out.push(Buffer.from([b.length]), b); }
  out.push(Buffer.from([0]));
  return Buffer.concat(out);
}
function mkQuery(name) {
  const h = Buffer.alloc(12); h.writeUInt16BE(1, 4);
  return Buffer.concat([h, qname(name), Buffer.from([0, 12, 0, 1])]);
}

export function discoverAdbServices(timeoutMs = 3500) {
  return new Promise(resolve => {
    let sock;
    try { sock = dgram.createSocket({ type: 'udp4', reuseAddr: true }); } catch { resolve([]); return; }
    const found = []; let done = false; let timer = null;
    const finish = () => {
      if (done) return; done = true;
      if (timer) clearTimeout(timer);
      try { sock.close(); } catch {}
      resolve(found);
    };
    sock.on('error', finish);
    sock.on('message', (msg, rinfo) => {
      try { for (const r of parseResponses(msg)) { r.from = rinfo.address; found.push(r); } } catch {}
    });
    timer = setTimeout(finish, timeoutMs);
    try {
      sock.bind(5353, () => {
        for (const svc of ['_adb-tls-connect._tcp.local', '_adb-tls-pairing._tcp.local']) {
          try { sock.send(mkQuery(svc), 5353, '224.0.0.251'); } catch {}
        }
      });
    } catch { finish(); }
  });
}

export async function discoverTabletCandidates(timeoutMs = 3500) {
  const recs = await discoverAdbServices(timeoutMs);
  const local = localIPv4s();
  const out = new Map();
  for (const r of recs) {
    if (r.type !== 'SRV' || !r.port || !r.from) continue;
    if (!r.name || !r.name.includes('_adb-tls-connect')) continue;
    if (local.has(r.from)) continue;
    const key = r.from + ':' + r.port;
    if (!out.has(key)) out.set(key, { ip: r.from, port: r.port, service: r.name });
  }
  return [...out.values()];
}

async function hostPing(host) {
  try {
    const out = await phoneShell(`ping -c 1 -W 1 ${q(host)} >/dev/null 2>&1; echo $?`, 4500);
    return String(out).trim().split(/\r?\n/).filter(Boolean).pop() === '0';
  } catch { return false; }
}

export async function scanHostPorts(host, opts = {}) {
  const start = Number.isFinite(Number(opts.start)) ? Math.max(1, Math.trunc(Number(opts.start))) : SCAN_START;
  const end = Number.isFinite(Number(opts.end)) ? Math.min(65535, Math.trunc(Number(opts.end))) : SCAN_END;
  const concurrency = Math.max(1, Math.min(2000, Math.trunc(Number(opts.concurrency) || SCAN_CONCURRENCY)));
  const timeout = Math.max(20, Math.min(2000, Math.trunc(Number(opts.timeoutMs) || SCAN_PORT_TIMEOUT)));
  const open = [];
  let next = start;
  const probe = port => new Promise(resolve => {
    const s = net.connect({ host, port });
    let done = false;
    const finish = ok => {
      if (done) return; done = true;
      try { s.destroy(); } catch {}
      if (ok) open.push(port);
      resolve();
    };
    s.setTimeout(timeout);
    s.once('connect', () => finish(true));
    s.once('timeout', () => finish(false));
    s.once('error', () => finish(false));
  });
  async function worker() {
    for (;;) { const p = next++; if (p > end) return; await probe(p); }
  }
  await Promise.all(Array.from({ length: concurrency }, worker));
  open.sort((a, b) => a - b);
  return open;
}

async function connectAndVerify(addr, source) {
  const a = normalizeAddr(addr);
  if (!a) return { ok: false, error: 'invalid address ' + addr };
  let conn = '';
  try { conn = await adbOnPhone(['connect', a.address], 8000); }
  catch (e) { return { ok: false, error: 'adb connect error: ' + short(e.message) }; }
  if (!/connected to/i.test(conn) || /failed|unable|cannot|refused/i.test(conn)) {
    return { ok: false, error: 'adb connect: ' + short(conn) };
  }
  let rawModel = '';
  try { rawModel = await adbOnPhone(['-s', a.address, 'shell', 'getprop ro.product.model'], 8000); }
  catch (e) { return { ok: false, error: 'model query failed: ' + short(e.message) }; }
  if (/unauthorized/i.test(rawModel)) return { ok: false, error: 'unauthorized (需要重新配对调试授权)' };
  const lines = String(rawModel).split(/\r?\n/).map(x => x.trim()).filter(Boolean);
  const model = lines.length ? lines[lines.length - 1] : '';
  if (model !== TABLET_MODEL) {
    try { await adbOnPhone(['disconnect', a.address], 4000); } catch {}
    return { ok: false, error: 'model ' + JSON.stringify(short(model, 80)) + ' != ' + TABLET_MODEL };
  }
  let android = '';
  try {
    const out = await adbOnPhone(['-s', a.address, 'shell', 'getprop ro.build.version.release'], 6000);
    android = String(out).split(/\r?\n/).map(x => x.trim()).filter(Boolean).pop() || '';
  } catch {}
  const state = { address: a.address, ip: a.ip, port: a.port, model, android, source: source || 'unknown' };
  saveTabletState(state);
  return { ok: true, ...state };
}

export async function resolveTablet(opts = {}) {
  const errors = [];
  const tried = new Set();
  const scan = opts.scan !== false;
  const explicit = opts.address ? normalizeAddr(opts.address) : null;
  if (opts.address && !explicit) {
    return { ok: false, error: '地址格式应为 IP:端口（示例 192.168.1.106:45977）', errors: [] };
  }
  const tryCand = async (addr, source) => {
    const a = normalizeAddr(addr);
    if (!a || tried.has(a.address)) return null;
    tried.add(a.address);
    const r = await connectAndVerify(a.address, source);
    if (!r.ok) errors.push(a.address + ' [' + source + ']: ' + r.error);
    return r.ok ? r : null;
  };
  if (explicit) { const r = await tryCand(explicit.address, 'argument'); if (r) return r; }
  const saved = readTabletState();
  if (saved && saved.address) { const r = await tryCand(saved.address, 'saved'); if (r) return r; }
  let services = [];
  if (!opts.noMdns) {
    try { services = await discoverTabletCandidates(opts.mdnsMs || 3500); }
    catch (e) { errors.push('mDNS: ' + short(e.message)); }
    for (const svc of services) {
      const r = await tryCand(svc.ip + ':' + svc.port, 'mdns');
      if (r) return r;
    }
  }
  if (scan) {
    const host = (explicit && explicit.ip) || (saved && saved.ip) || (services[0] && services[0].ip) || '';
    if (host) {
      if (await hostPing(host)) {
        let ports = [];
        try { ports = await scanHostPorts(host); } catch (e) { errors.push('scan ' + host + ': ' + short(e.message)); }
        for (const port of ports) {
          const r = await tryCand(host + ':' + port, 'scan');
          if (r) return r;
        }
        if (!ports.length) errors.push('scan ' + host + ': no open port');
      } else errors.push('scan ' + host + ': ping failed');
    }
  }
  return {
    ok: false,
    error: '无法连接 ' + TABLET_NAME + '：' + (errors.join('；') || '没有可用地址') +
      '。请确认平板亮屏、连同一 Wi-Fi、无线调试已开启；若仍失败，让用户把平板上显示的「IP 地址和端口」发来，再用 tablet_connect 指定。',
    errors,
    discovered: services.map(s => s.ip + ':' + s.port),
  };
}

export function formatTabletResult(r) {
  if (!r || !r.ok) return 'ERROR: ' + ((r && r.error) || 'tablet connection failed');
  return `tablet: ${r.address} model=${r.model} android=${r.android || '?'} source=${r.source || 'unknown'}`;
}

function clampTimeout(value, def = 30000) {
  const n = Number(value);
  if (!Number.isFinite(n) || n <= 0) return def;
  return Math.min(180000, Math.max(1000, Math.trunc(n)));
}

export async function tabletShellCmd(command, opts = {}) {
  if (!command) return { ok: false, error: 'command required' };
  const r = await resolveTablet(opts);
  if (!r.ok) return r;
  try {
    const out = await adbOnPhone(['-s', r.address, 'shell', String(command)], clampTimeout(opts.timeoutMs));
    return { ...r, ok: true, output: out };
  } catch (e) {
    return { ...r, ok: false, error: 'shell failed: ' + short(e.message) };
  }
}

export async function tabletAdbCmd(args, opts = {}) {
  if (!Array.isArray(args) || !args.length) return { ok: false, error: 'args array required' };
  const r = await resolveTablet(opts);
  if (!r.ok) return r;
  try {
    const out = await adbOnPhone(['-s', r.address, ...args.map(String)], clampTimeout(opts.timeoutMs));
    return { ...r, ok: true, output: out };
  } catch (e) {
    return { ...r, ok: false, error: 'adb failed: ' + short(e.message) };
  }
}

export async function tabletDiscovery() {
  const services = await discoverTabletCandidates(3000);
  const state = readTabletState();
  let devices = '';
  try { devices = await adbOnPhone(['devices'], 8000); }
  catch (e) { devices = 'ERROR: ' + e.message; }
  return { services, state, devices };
}

export async function runCli(argv = process.argv.slice(2)) {
  const noScan = argv.includes('--no-scan');
  const args = argv.filter(a => a !== '--no-scan');
  const [cmd = 'status', ...rest] = args;
  if (cmd === 'status' || cmd === 'connect') {
    const address = cmd === 'connect' ? (rest.find(a => !a.startsWith('-')) || '') : '';
    const r = await resolveTablet({ address: address || undefined, scan: !noScan });
    console.log(formatTabletResult(r));
    if (!r.ok) process.exitCode = 1;
    return;
  }
  if (cmd === 'shell') {
    const r = await tabletShellCmd(rest.join(' '), { scan: !noScan });
    if (!r.ok) { console.error('ERROR: ' + r.error); process.exitCode = 1; return; }
    process.stdout.write(String(r.output ?? ''));
    return;
  }
  if (cmd === 'adb') {
    const r = await tabletAdbCmd(rest, { scan: !noScan });
    if (!r.ok) { console.error('ERROR: ' + r.error); process.exitCode = 1; return; }
    process.stdout.write(String(r.output ?? ''));
    return;
  }
  if (cmd === 'discover') {
    const d = await tabletDiscovery();
    console.log('saved: ' + (d.state?.address || '(none)'));
    console.log('mdns: ' + (d.services.map(s => s.ip + ':' + s.port).join(' ') || '(none)'));
    console.log('adb devices:');
    process.stdout.write(d.devices);
    return;
  }
  if (cmd === 'scan') {
    const host = rest[0] || readTabletState()?.ip;
    if (!host) { console.error('no host (pass one or connect first)'); process.exitCode = 2; return; }
    const ports = await scanHostPorts(host);
    console.log(ports.join('\n'));
    return;
  }
  console.error('usage: node tablet.mjs status [--no-scan] | connect [IP:PORT] [--no-scan] | shell <cmd> | adb <args...> | discover | scan [host]');
  process.exitCode = 2;
}

let main = false;
try {
  main = !!(process.argv[1] && fs.realpathSync(process.argv[1]) === fs.realpathSync(fileURLToPath(import.meta.url)));
} catch {}
if (main) {
  runCli().catch(e => { console.error(e && e.stack || e); process.exitCode = 1; });
}
