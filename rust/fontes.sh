#!/usr/bin/env bash
# Resumo do código de que depende um executável. Fica guardado ao lado dele, e testes/test_binarios.py confirma que
# ninguém mudou o código sem voltar a compilar.  Uso: fontes.sh servidor | fontes.sh nucleo android
set -euo pipefail
cd "$(dirname "$0")"
LC_ALL=C; export LC_ALL
find Cargo.toml Cargo.lock "$@" -type f \( -name '*.rs' -o -name '*.toml' -o -name '*.lock' -o -name '*.sql' \) | sort | xargs sha256sum | sha256sum | cut -d' ' -f1
