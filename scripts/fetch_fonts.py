"""বিল্ডের সময় ওয়েব অ্যাপের ফন্ট নামিয়ে APK-র ভেতরে রাখে, যাতে অফলাইনেও একই দেখায়।"""
import pathlib, re, urllib.request

html = pathlib.Path("app/src/main/assets/www/index.html").read_text(encoding="utf-8")
url = re.search(r'href="(https://fonts\.googleapis\.com/css2[^"]+)"', html).group(1)
UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"

def get(u):
    return urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA}), timeout=60).read()

out = pathlib.Path("app/src/main/assets/fonts")
out.mkdir(parents=True, exist_ok=True)
css = get(url).decode()
files = sorted(set(re.findall(r"url\((https://fonts\.gstatic\.com/[^)]+\.woff2)\)", css)))
assert files, "no woff2 fonts found"
for n, u in enumerate(files):
    (out / f"f{n}.woff2").write_bytes(get(u))
    css = css.replace(u, f"https://fonts.gstatic.com/local/f{n}.woff2")
(out / "fonts.css").write_text(css, encoding="utf-8")
print(len(files), "font files bundled")
