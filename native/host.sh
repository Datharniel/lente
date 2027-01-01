#!/usr/bin/env bash
# A mesma biblioteca para o computador, para os testes compararem o C com o Java.
set -euo pipefail
cd "$(dirname "$0")"; OUT=${1:-../build/native}; mkdir -p "$OUT"
JNI=${JNI_INCLUDE:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")/include}
clang -O3 -shared -fPIC -fvisibility=hidden -fno-math-errno -fno-trapping-math -fno-signed-zeros -ffp-contract=fast ${HOST_FLAGS:-} -isystem "$JNI" -isystem "$JNI/linux" -o "$OUT/liblente.so" lente.c
