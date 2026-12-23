#!/usr/bin/env bash
# Runs the check, then builds tvhome.apk with the plain SDK tools (no Gradle). Run from Git Bash.
set -e
cd "$(dirname "$0")"
SDK="$LOCALAPPDATA/Android/Sdk"; BT="$SDK/build-tools/34.0.0"; JAR="$SDK/platforms/android-34/android.jar"
rm -rf out && mkdir -p out/cls out/test out/gen
javac -d out/test Order.java test/OrderTest.java
java -cp out/test io.github.lettuceketchup.tvhome.OrderTest
"$BT/aapt2.exe" compile --dir res -o out/res.zip
"$BT/aapt2.exe" link --java out/gen --manifest AndroidManifest.xml -I "$JAR" --min-sdk-version 26 --target-sdk-version 30 -o out/base.apk out/res.zip
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$JAR;$BT/core-lambda-stubs.jar" -d out/cls *.java out/gen/io/github/lettuceketchup/tvhome/R.java
"$BT/d8.bat" --min-api 26 --lib "$JAR" --output out out/cls/io/github/lettuceketchup/tvhome/*.class
(cd out && jar uf base.apk classes.dex)
"$BT/zipalign.exe" -f 4 out/base.apk out/aligned.apk
"$BT/apksigner.bat" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --key-pass pass:android --out tvhome.apk out/aligned.apk
rm -rf out tvhome.apk.idsig
ls -l tvhome.apk
