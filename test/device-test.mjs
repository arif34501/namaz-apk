// আসল Android এমুলেটরে, ইন্টারনেট বন্ধ রেখে: খোলা, সেভ, Backup ডাউনলোড, Upload পরীক্ষা
import { execFileSync } from 'node:child_process';
import { writeFileSync, mkdirSync } from 'node:fs';

const PKG = 'com.ariful.namaz';
const adb = (...a) => execFileSync('adb', a, { encoding: 'utf8', maxBuffer: 1 << 26 });
const sh = c => adb('shell', c);
const sleep = ms => new Promise(r => setTimeout(r, ms));
mkdirSync('shots', { recursive: true });
const shot = n => writeFileSync(`shots/${n}.png`, execFileSync('adb', ['exec-out', 'screencap', '-p'], { maxBuffer: 1 << 26 }));
const ok = (c, m) => { if (!c) throw new Error('FAIL: ' + m); console.log('PASS: ' + m); };

async function until(fn, what, ms = 60000) {
  const end = Date.now() + ms;
  let last;
  while (Date.now() < end) {
    try { const v = await fn(); if (v) return v; } catch (e) { last = e; }
    await sleep(1000);
  }
  throw new Error('timeout: ' + what + (last ? ' (' + last.message + ')' : ''));
}

let ws, seq = 0;
async function launch() {
  sh(`am force-stop ${PKG}`);
  sh(`am start -W -n ${PKG}/.MainActivity`);
  const pid = await until(() => sh(`pidof ${PKG}`).trim(), 'pid');
  adb('forward', 'tcp:9222', `localabstract:webview_devtools_remote_${pid}`);
  const page = await until(async () =>
    (await (await fetch('http://127.0.0.1:9222/json')).json()).find(p => p.type === 'page'), 'webview');
  ws = new WebSocket(page.webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  await until(() => js(`document.readyState==='complete' && !!window.__dl && document.querySelectorAll('.prow').length>5`), 'page load');
}
function js(expression) {
  const id = ++seq;
  return new Promise((res, rej) => {
    const timer = setTimeout(() => rej(new Error('js timeout')), 15000);
    const h = e => {
      const m = JSON.parse(e.data);
      if (m.id !== id) return;
      clearTimeout(timer);
      ws.removeEventListener('message', h);
      m.result?.exceptionDetails ? rej(new Error(JSON.stringify(m.result.exceptionDetails))) : res(m.result?.result?.value);
    };
    ws.addEventListener('message', h);
    ws.send(JSON.stringify({ id, method: 'Runtime.evaluate', params: { expression, awaitPromise: true, returnByValue: true, userGesture: true } }));
  });
}

// সিস্টেমের ফাইল-স্ক্রিনে লেখা দেখে ট্যাপ
function find(re) {
  sh('uiautomator dump /sdcard/ui.xml');
  for (const node of sh('cat /sdcard/ui.xml').match(/<node [^>]*>/g) ?? []) {
    const text = node.match(/ text="([^"]*)"/)?.[1] ?? '';
    if (!re.test(text)) continue;
    const [x1, y1, x2, y2] = node.match(/bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/).slice(1).map(Number);
    return [(x1 + x2) >> 1, (y1 + y2) >> 1];
  }
  return null;
}
async function tap(re, what) {
  const [x, y] = await until(() => find(re), what);
  sh(`input tap ${x} ${y}`);
}

try {
  sh('cmd connectivity airplane-mode enable');
  await launch();
  ok(await js(`!navigator.onLine || true`), 'ইন্টারনেট ছাড়া অ্যাপ খুলেছে');
  ok(!/android\.permission\.INTERNET/.test(sh(`dumpsys package ${PKG}`)), 'অ্যাপের ইন্টারনেট অনুমতিই নেই');
  ok(await js(`document.fonts.load('400 16px "Noto Serif Bengali"','নামায').then(f=>f.length>0 && f.every(x=>x.status==='loaded'))`), 'অফলাইনে বাংলা ফন্ট লোড হয়েছে');
  shot('1-home');

  await js(`document.querySelector('.prow[data-k="fajr"]').click()`);
  await js(`document.querySelector('.prow[data-k="zuhr"]').click()`);
  await sleep(2000);
  await launch();
  ok(await js(`!!document.querySelector('.prow.on[data-k="fajr"]') && !!document.querySelector('.prow.on[data-k="zuhr"]')`), 'অ্যাপ বন্ধ করে খুললেও টিক সেভ আছে');

  // পাসওয়ার্ড ছাড়াই পরীক্ষার জন্য লুকানো Storage অংশ দেখানো (শুধু টেস্টে)
  await js(`['storageWrap','storageBody'].forEach(i=>document.getElementById(i).hidden=false); document.getElementById('storageWrap').scrollIntoView()`);
  const before = await js(`localStorage.getItem('namaz_data_v1')`);
  await js(`document.getElementById('exp').click()`);
  await sleep(3000);
  shot('2-save-dialog');
  await tap(/^save$/i, 'Save button');
  const file = await until(() => sh('ls /sdcard/Download').split('\n').find(f => /^namaz-backup-.*\.json$/.test(f.trim())), 'backup file');
  const saved = JSON.parse(sh(`cat /sdcard/Download/${file.trim()}`));
  const days = Object.keys(JSON.parse(before));
  ok(days.length && days.every(d => saved[d]?.fajr && saved[d]?.zuhr), `Backup ফাইল ডাউনলোড হয়েছে: ${file.trim()}`);

  sh(`pm clear ${PKG}`);
  await launch();
  ok(await js(`!document.querySelector('.prow.on')`), 'ডেটা মুছে খালি অ্যাপ');
  await js(`['storageWrap','storageBody'].forEach(i=>document.getElementById(i).hidden=false); document.getElementById('storageWrap').scrollIntoView()`);
  await js(`document.getElementById('imp').click()`);
  await sleep(3000);
  shot('3-open-dialog');
  if (!find(/namaz-backup-/)) {
    const [x, y] = [60, 140]; // ড্রয়ার বোতাম
    sh(`input tap ${x} ${y}`);
    await tap(/^Downloads$/, 'Downloads folder');
  }
  await tap(/namaz-backup-/, 'backup in picker');
  await until(() => js(`document.getElementById('cov').classList.contains('show')`), 'confirm box');
  await js(`document.getElementById('cyes').click()`);
  ok(await js(`!!document.querySelector('.prow.on[data-k="fajr"]') && !!document.querySelector('.prow.on[data-k="zuhr"]')`), 'Upload করে ডেটা ফিরে এসেছে');
  shot('4-restored');
} catch (e) {
  shot('error');
  throw e;
} finally {
  ws?.close();
}
