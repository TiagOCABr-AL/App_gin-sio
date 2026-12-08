#!/usr/bin/env bash
# Vai buscar a versão mais recente ao GitHub e reinicia a aplicação.
# Uso, dentro da pasta do projeto:  ./atualizar.sh
set -euo pipefail
cd "$(dirname "$0")"
git pull --ff-only
sudo systemctl restart treinos
echo "✔ Aplicação atualizada e reiniciada."
