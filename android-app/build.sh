#!/bin/sh
# Сборка APK без Gradle. Нужны: JDK, Android SDK (build-tools 35, platform android-35) и ключ подписи.
# Файлы игры берутся из корня репозитория (веб-версия из Godot).
# SDK_BT=…/build-tools SDK_JAR=…/android.jar KEYSTORE=…/key.jks KEYPASS=… sh build.sh out.apk
# Новая версия: поднять versionCode и versionName в AndroidManifest.xml, положить APK в ветку archives
# репозитория maymani (cows/) и обновить там же в main файл updates/korovy.json.
set -e
OUT=$(realpath -m "$1")
cd "$(dirname "$0")"
T=$(mktemp -d)
mkdir -p "$T/assets/www" "$T/classes" "$T/dex"
cp ../index.html ../index.js ../index.pck ../index.wasm ../index.png ../index.icon.png ../index.apple-touch-icon.png \
   ../index.audio.worklet.js ../index.audio.position.worklet.js ../mm-account.js ../mm-korovy.js assets-extra/mk-app.js "$T/assets/www/"
"$SDK_BT/aapt2" compile --dir res -o "$T/res.zip"
"$SDK_BT/aapt2" link -o "$T/base.apk" -I "$SDK_JAR" --manifest AndroidManifest.xml --java "$T/gen" -A "$T/assets" "$T/res.zip"
javac -encoding utf-8 --release 11 -classpath "$SDK_JAR" -d "$T/classes" src/kz/drakkkkon/moekorovy/*.java "$T/gen/kz/drakkkkon/moekorovy/R.java"
"$SDK_BT/d8" --release --min-api 26 --lib "$SDK_JAR" --output "$T/dex" $(find "$T/classes" -name '*.class')
(cd "$T/dex" && zip -q "$T/base.apk" classes.dex)
"$SDK_BT/zipalign" -f -p 4 "$T/base.apk" "$T/aligned.apk"
"$SDK_BT/apksigner" sign --ks "$KEYSTORE" --ks-pass env:KEYPASS --out "$OUT" "$T/aligned.apk"
"$SDK_BT/apksigner" verify "$OUT"
rm -rf "$T" "$OUT.idsig"
