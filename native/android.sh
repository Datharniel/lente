#!/usr/bin/env bash
# Compila a biblioteca para Android sem o NDK: não usa nada da libc a não ser as rotinas que o compilador chama sozinho.
#   apt install clang lld
set -euo pipefail
cd "$(dirname "$0")"; OUT=${1:-../build/lib/arm64-v8a}; mkdir -p "$OUT"
JNI=${JNI_INCLUDE:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")/include}
T="--target=aarch64-linux-android29 -fuse-ld=lld -nostdlib -shared"
# Uma libc de faz de conta, só para o ligador saber que esses nomes estão na libc.so do telemóvel.
S=$(mktemp -d); trap 'rm -rf "$S"' EXIT
echo 'void *memcpy(void *a, const void *b, unsigned long n) { return a; } void *memset(void *a, int c, unsigned long n) { return a; } void *memmove(void *a, const void *b, unsigned long n) { return a; } void __stack_chk_fail(void) {}' > "$S/c.c"
: > "$S/stdio.h"   # o jni.h inclui-o sem precisar dele
clang $T -ffreestanding -fno-builtin -fPIC -Wl,-soname,libc.so -o "$S/libc.so" "$S/c.c"
# Páginas de 16 KB, exigidas pelos telemóveis novos e pela Play Store. Pilha protegida e tabelas só de leitura.
clang $T -O3 -ffreestanding -fPIC -fvisibility=hidden -fno-math-errno -fno-trapping-math -fno-signed-zeros -ffp-contract=fast \
  -fstack-protector-strong -mbranch-protection=standard -Wall -Werror -Wno-unused-parameter -isystem "$S" -isystem "$JNI" -isystem "$JNI/linux" \
  -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384 -Wl,-z,relro -Wl,-z,now -Wl,-z,noexecstack -Wl,--hash-style=both -Wl,--build-id=none -Wl,-s \
  -Wl,-soname,liblente.so -o "$OUT/liblente.so" lente.c -L"$S" -lc
