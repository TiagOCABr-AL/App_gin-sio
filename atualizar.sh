#!/usr/bin/env bash
# Vai buscar a versão mais recente ao GitHub, reinicia a aplicação e confirma que ficou a funcionar.
# Uso, dentro da pasta do projeto:  ./atualizar.sh
set -euo pipefail
cd "$(dirname "$0")"
git pull --ff-only
sudo systemctl restart treinos
PORTA="$(systemctl show treinos -p Environment 2>/dev/null | grep -o 'TREINOS_PORTA=[0-9]*' | cut -d= -f2 || true)"
python3 ferramentas/confirmar.py "${PORTA:-80}" || {
  echo "✘ A aplicação não respondeu. Envia-me o que aparece com este comando:"
  echo "    journalctl -u treinos -n 30 --no-pager"
  exit 1
}
