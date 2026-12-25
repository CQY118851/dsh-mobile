#!/data/data/com.termux/files/usr/bin/bash
set -e
export HOME=/data/data/com.termux/files/home
export PREFIX=/data/data/com.termux/files/usr
export PATH=$PREFIX/bin:/system/bin:/system/xbin
export TMPDIR=$PREFIX/tmp
export LANG=en_US.UTF-8
ANDROID_JAR=$HOME/android.jar
PROJ=$(cd "$1" && pwd)
KS=$HOME/debug.keystore
cd "$PROJ"
rm -rf build && mkdir -p build/gen build/classes build/dex build/stage/assets build/stage/lib/arm64-v8a
echo "== aapt2 link"
RESARG=""
if [ -d res ] && [ -n "$(find res -type f 2>/dev/null)" ]; then
  aapt2 compile --dir res -o build/res.zip
  RESARG="build/res.zip"
fi
aapt2 link -o build/unsigned.apk -I "$ANDROID_JAR" --manifest AndroidManifest.xml --java build/gen --auto-add-overlay $RESARG
echo "== javac"
JARS=$(ls libs-java/*.jar 2>/dev/null | tr '\n' ':' )
KOTLIN_STDLIB=/data/data/com.termux/files/usr/opt/kotlin/lib/kotlin-stdlib.jar
KTS=$(find src -name '*.kt' 2>/dev/null)
if [ -n "$KTS" ]; then
  echo "== kotlinc ($(echo "$KTS" | wc -l) file(s))"
  kotlinc -jvm-target 11 -nowarn -classpath "$ANDROID_JAR${JARS:+:$JARS}" -d build/classes $KTS $(find src build/gen -name '*.java')
fi
echo "== javac"
javac --release 11 -encoding UTF-8 -classpath "$ANDROID_JAR${JARS:+:$JARS}:build/classes" -d build/classes $(find src build/gen -name '*.java')
echo "== d8"
d8 --lib "$ANDROID_JAR" --release --output build/dex $(find build/classes -name '*.class') $(ls libs-java/*.jar 2>/dev/null) $KOTLIN_STDLIB
echo "== add dex"
(cd build/dex && jar uf ../unsigned.apk classes.dex)
echo "== add assets"
cp assets/engine.zip assets/dshhome.zip build/stage/assets/
(cd build/stage && jar uf0 ../unsigned.apk assets)
echo "== add libs"
cp libs/* build/stage/lib/arm64-v8a/
(cd build/stage && jar uf ../unsigned.apk lib)
echo "== sign"
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
apksigner sign --ks "$KS" --ks-pass pass:android --key-pass pass:android --out build/app-signed.apk build/unsigned.apk
ls -la build/app-signed.apk
echo "== OK: build/app-signed.apk"
