#!/usr/bin/env bash
# অ্যাপের বাংলা ফন্ট APK-র ভেতরে রাখা হয়, যাতে অফলাইনেও ডিজাইন একই থাকে
set -euo pipefail
dir=app/src/main/assets/fonts
mkdir -p "$dir"
css=$(curl -fsSL -A "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36" \
  "https://fonts.googleapis.com/css2?family=Noto+Serif+Bengali:wght@400;600;700;800&display=swap")
n=0
for url in $(grep -o 'https://fonts.gstatic.com[^)]*' <<<"$css" | sort -u); do
  n=$((n+1))
  curl -fsSL "$url" -o "$dir/f$n.ttf"
  css=${css//"$url"/"https://appassets.androidplatform.net/fonts/f$n.ttf"}
done
test "$n" -gt 0
printf '%s\n' "$css" > "$dir/fonts.css"
echo "fonts: $n"
