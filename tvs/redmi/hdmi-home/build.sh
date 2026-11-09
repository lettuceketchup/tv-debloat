#!/usr/bin/env bash
# Builds hdmihome.apk with the plain SDK tools (no Gradle). Run from Git Bash.
set -e
cd "$(dirname "$0")"
SDK="$LOCALAPPDATA/Android/Sdk"; BT="$SDK/build-tools/34.0.0"; JAR="$SDK/platforms/android-34/android.jar"
rm -rf out && mkdir -p out/cls
javac -source 8 -target 8 -Xlint:-options -bootclasspath "$JAR" -d out/cls *.java
"$BT/d8.bat" --min-api 21 --lib "$JAR" --output out out/cls/io/github/lettuceketchup/hdmihome/*.class
"$BT/aapt2.exe" compile --dir res -o out/res.zip
"$BT/aapt2.exe" link --manifest AndroidManifest.xml -I "$JAR" --min-sdk-version 21 --target-sdk-version 30 -o out/base.apk out/res.zip
(cd out && jar uf base.apk classes.dex)
"$BT/zipalign.exe" -f 4 out/base.apk out/aligned.apk
"$BT/apksigner.bat" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --key-pass pass:android --out hdmihome.apk out/aligned.apk
rm -rf out
rm -f hdmihome.apk.idsig
ls -l hdmihome.apk
