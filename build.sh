#!/usr/bin/env bash
# Compila e assina o APK só com pacotes do Ubuntu 24.04:
#   apt install default-jdk-headless libandroid-23-java aapt dalvik-exchange zipalign apksigner clang lld
# Assinatura: KEYSTORE=/caminho/chave.jks KEYSTORE_PASS=... ./build.sh
set -euo pipefail
cd "$(dirname "$0")"
VERSION_NAME=$(cat VERSION); VERSION_CODE=${VERSION_CODE:-$(echo "$VERSION_NAME" | awk -F. '{print $1*10000+$2*100+$3}')}
JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
rm -rf build; mkdir -p build/classes build/stubs
javac -nowarn -Xlint:-options -encoding UTF-8 -source 8 -target 8 -bootclasspath "$JAR" -d build/stubs $(find stubs -name '*.java')
javac -nowarn -Xlint:-options -encoding UTF-8 -source 8 -target 8 -bootclasspath "$JAR" -cp build/stubs -d build/classes $(find src -name '*.java')
dalvik-exchange --dex --min-sdk-version=29 --output=build/classes.dex build/classes
aapt package -f -M AndroidManifest.xml -S res -I "$JAR" -0 arsc --min-sdk-version 29 --target-sdk-version 35 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" -F build/raw.apk
native/android.sh
(cd build && aapt add raw.apk classes.dex lib/arm64-v8a/liblente.so >/dev/null)
zipalign -f 4 build/raw.apk build/aligned.apk
if [ -z "${KEYSTORE:-}" ]; then echo "Sem KEYSTORE: APK por assinar em build/aligned.apk"; exit 0; fi
apksigner sign --ks "$KEYSTORE" --ks-pass env:KEYSTORE_PASS --min-sdk-version 29 --out build/Lente.apk build/aligned.apk
apksigner verify --min-sdk-version 29 build/Lente.apk && echo "build/Lente.apk"
