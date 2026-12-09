#!/usr/bin/env bash
# Instala a aplicação Treinos como serviço que arranca sozinho.
# Uso, dentro da pasta do projeto:  sudo ./instalar.sh
set -euo pipefail

if [ "$(id -u)" -ne 0 ]; then echo "Corre com sudo: sudo ./instalar.sh"; exit 1; fi
UTILIZADOR="${SUDO_USER:-$(stat -c %U "$(dirname "$0")")}"
PASTA="$(cd "$(dirname "$0")" && pwd)"
DADOS=/var/lib/treinos
PORTA="${PORTA:-80}"

command -v python3 >/dev/null || { echo "Falta o python3: sudo apt install python3"; exit 1; }

echo "» Pasta da aplicação: $PASTA"
echo "» Dados: $DADOS (cópias diárias em $DADOS/copias)"
mkdir -p "$DADOS/copias"
chown -R "$UTILIZADOR":"$UTILIZADOR" "$DADOS"
chmod 750 "$DADOS"

if [ ! -f /etc/treinos.env ]; then
  echo
  echo "Queres proteger a aplicação com uma palavra-passe?"
  echo "Escreve-a e carrega em Enter. Para não usar palavra-passe, carrega só em Enter."
  read -r -s -p "Palavra-passe: " SENHA; echo
  umask 077
  printf 'TREINOS_SENHA=%s\n' "$SENHA" > /etc/treinos.env
  chown root:"$UTILIZADOR" /etc/treinos.env
  chmod 640 /etc/treinos.env
fi

cat > /etc/systemd/system/treinos.service <<UNIT
[Unit]
Description=Aplicação Treinos
After=network-online.target
Wants=network-online.target

[Service]
User=$UTILIZADOR
WorkingDirectory=$PASTA
Environment=TREINOS_PORTA=$PORTA
Environment=TREINOS_DADOS=$DADOS
EnvironmentFile=-/etc/treinos.env
ExecStart=/usr/bin/python3 $PASTA/server.py
AmbientCapabilities=CAP_NET_BIND_SERVICE
Restart=always
RestartSec=3
NoNewPrivileges=true
ProtectSystem=full
PrivateTmp=true

[Install]
WantedBy=multi-user.target
UNIT

cat > /etc/systemd/system/treinos-copia.service <<UNIT
[Unit]
Description=Cópia de segurança da aplicação Treinos

[Service]
Type=oneshot
User=$UTILIZADOR
Environment=TREINOS_DADOS=$DADOS
EnvironmentFile=-/etc/treinos.env
ExecStart=/usr/bin/python3 $PASTA/copia.py
UNIT

cat > /etc/systemd/system/treinos-copia.timer <<UNIT
[Unit]
Description=Cópia de segurança diária da aplicação Treinos

[Timer]
OnCalendar=*-*-* 03:30
Persistent=true

[Install]
WantedBy=timers.target
UNIT

systemctl daemon-reload
systemctl enable --now treinos.service
systemctl enable --now treinos-copia.timer
systemctl restart treinos.service

if command -v ufw >/dev/null && ufw status | grep -q "Status: active"; then
  ufw allow "$PORTA"/tcp >/dev/null
  echo "» Firewall: porta $PORTA aberta"
fi

sleep 2
if systemctl is-active --quiet treinos.service; then
  IP="$(hostname -I | awk '{print $1}')"
  SUFIXO=""; [ "$PORTA" != "80" ] && SUFIXO=":$PORTA"
  echo
  echo "✔ Instalado. Abre no telemóvel ou no computador:  http://$IP$SUFIXO"
else
  echo "✘ O serviço não arrancou. Vê o erro com: journalctl -u treinos -n 30"
  exit 1
fi
