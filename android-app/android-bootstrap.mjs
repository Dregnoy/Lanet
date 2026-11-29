import { createRequire } from 'node:module';
import { pathToFileURL } from 'node:url';
import path from 'node:path';
import fs from 'node:fs';

const rootDir = path.dirname(new URL(import.meta.url).pathname);
const portArg = Number(process.argv[2] || 17410);
const megaPort = Number.isFinite(portArg) && portArg > 0 ? portArg : 17410;
const ffmpegArg = process.argv[3] || '';
const ffprobeArg = process.argv[4] || '';

if (ffmpegArg && fs.existsSync(ffmpegArg)) {
  process.env.FFMPEG_PATH = ffmpegArg;
}
if (ffprobeArg && fs.existsSync(ffprobeArg)) {
  process.env.FFPROBE_PATH = ffprobeArg;
  process.env.MEGA_FFPROBE = ffprobeArg;
}

process.env.HOME = process.env.HOME || rootDir;
process.env.IS_TERMUX = '1';
process.env.IS_LOW_MEM = '1';
process.env.BB_PORT = process.env.BB_PORT || '7200';
process.env.BB_HOST = process.env.BB_HOST || 'http://127.0.0.1:7200';
process.env.EGRESS_PORT = process.env.EGRESS_PORT || '7301';
process.env.EGRESS_HOST = '127.0.0.1';
process.env.BRIDGE_PORT = process.env.BRIDGE_PORT || '7000';
process.env.BRIDGE_HOST = '127.0.0.1';
process.env.BRIDGE_ORIGIN = 'http://127.0.0.1:' + process.env.BRIDGE_PORT;
process.env.HUB_PORT = process.env.HUB_PORT || '7100';
process.env.HUB_HOST = '127.0.0.1';
process.env.UNIFIED_PORT = process.env.HUB_PORT;
process.env.HUB_URL = 'http://127.0.0.1:' + process.env.HUB_PORT;
process.env.PORT = String(megaPort);
process.env.HOST = '127.0.0.1';
process.env.MEGA_PORT = String(megaPort);
process.env.MEGA_HOST = '127.0.0.1';
process.env.NU_CONC = process.env.NU_CONC || '8';
process.env.TRHUB_PREFETCH = '0';
process.env.TRHUB_SPEED_PROBE = '0';
process.env.EGRESS_CACHE_MB = '16';
process.env.MEGA_FFPROBE_CONC = '2';

const logDir = path.join(rootDir, '.runtime', 'logs');
fs.mkdirSync(logDir, { recursive: true });
const logFile = path.join(logDir, 'android-node.log');
function logMsg(msg) {
  try {
    fs.appendFileSync(logFile, new Date().toISOString() + ' ' + msg + '\n');
  } catch {}
}

process.on('uncaughtException', (err) => {
  logMsg('uncaughtException: ' + (err && err.stack ? err.stack : String(err)));
});
process.on('unhandledRejection', (err) => {
  logMsg('unhandledRejection: ' + (err && err.stack ? err.stack : String(err)));
});

const delay = (ms) => new Promise((r) => setTimeout(r, ms));

async function boot() {
  logMsg('Booting Lanettirr services on port ' + megaPort + ' ffprobe=' + (process.env.FFPROBE_PATH || 'none'));

  try {
    await import(pathToFileURL(path.join(rootDir, 'egress', 'egress.mjs')).href);
    logMsg('egress loaded');
  } catch (e) {
    logMsg('egress error: ' + e.message);
  }
  await delay(250);

  try {
    await import(pathToFileURL(path.join(rootDir, 'kraptor-bridge', 'server.mjs')).href);
    logMsg('kraptor-bridge loaded');
  } catch (e) {
    logMsg('kraptor-bridge error: ' + e.message);
  }
  await delay(250);

  try {
    await import(pathToFileURL(path.join(rootDir, 'trhub', 'hub.mjs')).href);
    logMsg('trhub loaded');
  } catch (e) {
    logMsg('trhub error: ' + e.message);
  }
  await delay(400);

  try {
    const require = createRequire(import.meta.url);
    require(path.join(rootDir, 'mega-bridge', 'index.js'));
    logMsg('mega-bridge loaded');
  } catch (e) {
    logMsg('mega-bridge error: ' + e.message);
  }
}

boot();
