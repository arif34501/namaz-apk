# নামায — Android APK

`app/src/main/assets/web/` হলো https://arif34501.github.io/namaz-hisab/ এর হুবহু কপি।
প্রতি push-এ GitHub Actions অফলাইন, ডেটা সেভ, Backup ও Upload পরীক্ষা করে।
Signed APK-র জন্য দুটি secret লাগে: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD` (key alias: `namaz`)।
keystore ফাইল কখনো রিপোতে রাখবেন না।
