#!/bin/sh
# Builds AcidTunes.apk with Ubuntu's packages: aapt apksigner zipalign dalvik-exchange libandroid-23-java openjdk-17-jdk-headless
set -e; cd "$(dirname "$0")"; J=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}; KEY=${KEY:-acidtunes.keystore}; PASS=${PASS:-acidtunes}
JAVAC=${JAVAC:-/usr/lib/jvm/java-17-openjdk-amd64/bin/javac}
python3 shaders.py; rm -rf build; mkdir -p build/cls build/gen
aapt package -f -M AndroidManifest.xml -S res -I "$J" -J build/gen -A assets -0 arsc -F build/a.apk
$JAVAC -nowarn -source 8 -target 8 -bootclasspath "$J" -classpath "$J" -d build/cls src/com/acidtunes/*.java
dalvik-exchange --dex --min-sdk-version=21 --output=build/classes.dex build/cls
(cd build && aapt add a.apk classes.dex >/dev/null); zipalign -f 4 build/a.apk build/b.apk
[ -f "$KEY" ] || keytool -genkeypair -keystore "$KEY" -storepass "$PASS" -keypass "$PASS" -alias acidtunes -keyalg RSA -keysize 2048 -validity 20000 -dname "CN=AcidTunes"
apksigner sign --ks "$KEY" --ks-pass "pass:$PASS" --min-sdk-version 21 --out AcidTunes.apk build/b.apk; rm -f AcidTunes.apk.idsig
