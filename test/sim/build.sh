#!/usr/bin/env bash
# Junta a app verdadeira a um Android de faz de conta, em build/sim/classes.
set -euo pipefail
cd "$(dirname "$0")/../.."
JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
rm -rf build/sim; mkdir -p build/sim/classes
java --add-exports java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED test/sim/tool/MockJar.java "$JAR" build/sim/mock.jar
L=$(find test/sim/android -name '*.java')
for f in $(cd test/shim && find android -name '*.java'); do [ -f "test/sim/$f" ] || L="$L test/shim/$f"; done
for f in $(cd stubs && find android -name '*.java'); do [ -f "test/sim/$f" ] || L="$L stubs/$f"; done
javac -nowarn -Xlint:-options,-deprecation -encoding UTF-8 -cp build/sim/mock.jar -d build/sim/classes $L src/io/github/datharniel/lente/*.java \
  test/io/github/datharniel/lente/{FusionTest,RawFusionTest}.java $(find test/sim/io -name '*.java')
