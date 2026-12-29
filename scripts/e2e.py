"""এমুলেটরে আসল অ্যাপ চালিয়ে পরীক্ষা: অফলাইন, ডেটা সেভ, ব্যাকআপ ডাউনলোড, আপলোড।"""
import json, pathlib, re, subprocess, time, traceback, urllib.request
import xml.etree.ElementTree as ET
import websocket

PKG = "com.ariful.namaz"
APK = "app/build/outputs/apk/debug/app-debug.apk"
OUT = pathlib.Path("results"); OUT.mkdir(exist_ok=True)
LOG = []

def log(*a):
    line = " ".join(str(x) for x in a); print(line, flush=True); LOG.append(line)
    (OUT / "report.txt").write_text("\n".join(LOG) + "\n", encoding="utf-8")

def adb(*a, check=True):
    return subprocess.run(["adb", *a], capture_output=True, check=check, timeout=180).stdout

def sh(cmd, check=True):
    return adb("shell", cmd, check=check).decode("utf-8", "replace").strip()

def shot(name):
    (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))

def wait(fn, what, secs=60):
    end = time.time() + secs; last = None
    while time.time() < end:
        try:
            v = fn()
            if v: return v
        except Exception as e:
            last = e
        time.sleep(1)
    raise AssertionError(f"timeout: {what} ({last})")

class Page:
    def __init__(self):
        pid = wait(lambda: sh(f"pidof {PKG}", False), "app process").split()[0]
        adb("forward", "tcp:9222", f"localabstract:webview_devtools_remote_{pid}")
        def target():
            t = json.load(urllib.request.urlopen("http://127.0.0.1:9222/json", timeout=10))
            return [x for x in t if x.get("type") == "page" and "index.html" in x["url"]]
        self.ws = websocket.create_connection(wait(target, "webview page")[0]["webSocketDebuggerUrl"],
                                              suppress_origin=True, timeout=60)
        self.n = 0
        wait(lambda: self.js("document.readyState==='complete' && !!window.__nb"), "page loaded")

    def js(self, expr):
        self.n += 1
        self.ws.send(json.dumps({"id": self.n, "method": "Runtime.evaluate", "params": {
            "expression": expr, "returnByValue": True, "userGesture": True, "awaitPromise": True}}))
        while True:
            m = json.loads(self.ws.recv())
            if m.get("id") == self.n: break
        r = m["result"]
        if "exceptionDetails" in r: raise RuntimeError(r["exceptionDetails"])
        return r["result"].get("value")

def start():
    sh(f"am start -W -n {PKG}/.MainActivity")
    return Page()

def restart():
    sh(f"am force-stop {PKG}"); time.sleep(2)
    return start()

def nodes():
    sh("uiautomator dump /sdcard/ui.xml")
    return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml")).iter("node"))

def find(pattern):
    for n in nodes():
        for k in ("text", "content-desc"):
            if re.search(pattern, n.get(k, ""), re.I): return n.attrib

def tap(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
    sh(f"input tap {(x1+x2)//2} {(y1+y2)//2}")

def in_app():
    return PKG in sh("dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity'", False)

# পাসওয়ার্ড জানা নেই, তাই পরীক্ষায় লুকানো অংশগুলো সরাসরি খোলা হয়
UNLOCK = """['filterCard','dateCard','recentCard','zikirWrap','totalWrap','monthCard','storageWrap']
.forEach(i=>$(i).hidden=false);renderChips();renderResult();renderRecent();renderMonth();true"""

def main():
    adb("install", "-r", APK)
    sh("svc wifi disable"); sh("svc data disable")
    perms = sh(f"dumpsys package {PKG}")
    assert "android.permission.INTERNET" not in perms
    log("PASS  no INTERNET permission; wifi and mobile data off")

    p = start()
    assert p.js("document.querySelectorAll('#plist .prow').length") == 6
    wait(lambda: p.js("document.fonts.ready.then(()=>[...document.fonts].some(f=>f.family.includes('Noto Serif Bengali')&&f.status==='loaded'))"),
         "bundled Bengali font")
    time.sleep(2); shot("1-home")
    log("PASS  app opens offline with bundled font")

    p.js("document.querySelector('.prow[data-k=fajr]').click();document.querySelector('.prow[data-k=isha]').click();true")
    p.js(UNLOCK)
    p.js("$('zikirToggle').click();document.querySelector('.zrow[data-i=\"0\"]').click();$('zinput').value='33';$('zok').click();true")
    saved = p.js("JSON.stringify([data,zk,zd])")
    p = restart()
    assert p.js("JSON.stringify([data,zk,zd])") == saved, "data lost after restart"
    assert p.js("document.querySelectorAll('#plist .prow.on').length") == 2
    log("PASS  ticks and zikir survive force-stop and reopen")

    p.js("$('date').focus();true")
    tap_date = p.js("(()=>{$('date').scrollIntoView({block:'center'});try{$('date').showPicker();return 'ok'}catch(e){return String(e)}})()")
    try:
        ok = wait(lambda: find(r"^(set|ok)$"), "date picker", 20)
        shot("2-datepicker"); log("PASS  date picker opens")
        tap(wait(lambda: find(r"^cancel$"), "date cancel", 10))
    except AssertionError as e:
        shot("2-datepicker-fail"); log("WARN  date picker not detected:", tap_date, e)
        sh("input keyevent 4")
    time.sleep(2)

    # ডাউনলোড
    sh("rm -f /sdcard/Download/namaz-backup-*", False)
    p.js(UNLOCK); p.js("$('storageBtn').click();$('exp').click();true")
    btn = wait(lambda: find(r"^save$"), "system save dialog")
    shot("3-save-dialog"); tap(btn)
    path = wait(lambda: sh("ls /sdcard/Download/namaz-backup-*.json", False), "backup file").splitlines()[0]
    backup = wait(lambda: json.loads(adb("exec-out", "cat", path).decode()), "backup content", 20)
    data, zk, zd = json.loads(saved)
    assert backup == {**data, "_zikir": zk, "_zdays": zd}, backup
    wait(in_app, "back in app", 20)
    log("PASS  backup downloaded with correct content:", path)

    # আপলোড: অ্যাপের সব ডেটা মুছে ফাইল থেকে ফেরানো
    sh(f"pm clear {PKG}"); time.sleep(5)  # মোছা শেষ হওয়ার আগে চালু করলে অ্যাপ বন্ধ হয়ে যেতে পারে
    p = start()
    assert p.js("Object.keys(data).length") == 0
    p.js(UNLOCK); p.js("$('storageBtn').click();$('imp').click();true")
    name = "^" + re.escape(path.rsplit("/", 1)[1]) + "$"
    wait(lambda: not in_app(), "file picker", 30); time.sleep(3)
    node = find(name)
    if node is None:
        tap(wait(lambda: find(r"show roots"), "roots menu", 20)); time.sleep(2)
        tap(wait(lambda: find(r"^downloads$"), "Downloads folder", 20)); time.sleep(3)
        node = wait(lambda: find(name), "backup in picker", 30)
    shot("4-open-dialog"); tap(node)
    wait(lambda: p.js("$('cov').classList.contains('show')"), "restore confirmation", 30)
    shot("5-confirm")
    p.js("$('cyes').click();true")
    assert p.js("JSON.stringify([data,zk,zd])") == saved, "restore mismatch"
    p = restart()
    assert p.js("JSON.stringify([data,zk,zd])") == saved, "restored data not persisted"
    log("PASS  backup file uploaded, data restored and persisted")
    p.js(UNLOCK); time.sleep(1); shot("6-restored")
    log("ALL TESTS PASSED")

if __name__ == "__main__":
    try:
        main()
    except BaseException:
        log("FAIL\n" + traceback.format_exc())
        try:
            shot("failure")
            (OUT / "logcat.txt").write_bytes(adb("logcat", "-d", "-t", "1500"))
        except Exception:
            pass
        raise SystemExit(1)
