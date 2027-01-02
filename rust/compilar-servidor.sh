#!/usr/bin/env bash
# Compila o servidor e põe o executável em bin/ (é esse que vai para o portátil com o ./atualizar.sh).
# Executável estático: não depende de nada instalado no portátil. Precisa de: rustup, musl-tools.
set -euo pipefail
cd "$(dirname "$0")"
ALVO=x86_64-unknown-linux-musl
rustup target add "$ALVO" >/dev/null 2>&1 || true
# Sem os caminhos desta máquina dentro do executável.
export RUSTFLAGS="--remap-path-prefix=$HOME=/ --remap-path-prefix=$PWD=/bigorna"
cargo build --release --locked -p bigorna-servidor --target "$ALVO"
mkdir -p ../bin
install -m 755 "target/$ALVO/release/bigorna-servidor" ../bin/bigorna-servidor
./fontes.sh servidor > ../bin/FONTES
(cd ../bin && sha256sum bigorna-servidor > SHA256SUMS && cat SHA256SUMS)
