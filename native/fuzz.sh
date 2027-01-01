#!/usr/bin/env bash
# Testes de segurança da biblioteca: acessos fora de sítio e contas indefinidas param isto com erro.
set -euo pipefail
cd "$(dirname "$0")"; OUT=../build/fuzz; mkdir -p "$OUT"
JNI=${JNI_INCLUDE:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")/include}
clang -O1 -g -fsanitize=address,undefined -fno-sanitize-recover=all -fno-sanitize=float-divide-by-zero -Wno-everything -isystem "$JNI" -isystem "$JNI/linux" -o "$OUT/fuzz" fuzz.c -lm
"$OUT/fuzz" "${1:-4000}" "${2:-0}" > "$OUT/x86.txt"
