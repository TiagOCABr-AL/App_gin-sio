#!/usr/bin/env bash
# Compila a lógica em Rust para os telemóveis e põe-na em android/app/src/main/jniLibs/ (é daí que vai para o APK).
# Correr depois de mudar rust/nucleo ou rust/android. Precisa de: rustup e o NDK do Android (ANDROID_HOME ou ANDROID_NDK_HOME).
set -euo pipefail
cd "$(dirname "$0")"
NDK="${ANDROID_NDK_HOME:-$(ls -d "${ANDROID_HOME:?falta ANDROID_HOME}"/ndk/* | sort -V | tail -1)}"
CLANG="$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)"
DESTINO=../android/app/src/main/jniLibs
MIN_SDK=26
compilar() { # alvo do Rust, prefixo do clang, pasta no APK
  local var
  var="CARGO_TARGET_$(echo "$1" | tr 'a-z-' 'A-Z_')_LINKER"
  rustup target add "$1" >/dev/null 2>&1 || true
  # Páginas de 16 KB: exigidas pelos telemóveis mais recentes.
  env "$var=$CLANG/$2$MIN_SDK-clang" \
    RUSTFLAGS="--remap-path-prefix=$HOME=/ --remap-path-prefix=$PWD=/bigorna -C link-arg=-Wl,-z,max-page-size=16384" \
    cargo build --release --locked -p bigorna-android --target "$1"
  install -D -m 644 "target/$1/release/libbigorna.so" "$DESTINO/$3/libbigorna.so"
}
compilar aarch64-linux-android aarch64-linux-android arm64-v8a
compilar armv7-linux-androideabi armv7a-linux-androideabi armeabi-v7a
compilar x86_64-linux-android x86_64-linux-android x86_64
./fontes.sh nucleo android > "$DESTINO/FONTES"
ls -l "$DESTINO"/*/*.so
