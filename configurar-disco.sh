#!/usr/bin/env bash
# Prepara um disco externo USB para as cópias de segurança da aplicação Treinos.
# Uso, dentro da pasta do projeto, com o disco ligado:  sudo ./configurar-disco.sh
# Não formata nem apaga nada no disco: usa-o tal como está (NTFS, exFAT ou ext4).
set -euo pipefail

if [ "$(id -u)" -ne 0 ]; then echo "Corre com sudo: sudo ./configurar-disco.sh"; exit 1; fi
PASTA="$(cd "$(dirname "$0")" && pwd)"
UTILIZADOR="${SUDO_USER:-$(stat -c %U "$PASTA")}"
UID_U="$(id -u "$UTILIZADOR")"; GID_U="$(id -g "$UTILIZADOR")"
PONTO=/mnt/disco
if ! grep -qs EnvironmentFile /etc/systemd/system/treinos-copia.service; then
  echo "✘ Falta instalar (ou reinstalar) a aplicação. Corre primeiro: sudo ./instalar.sh"; exit 1
fi
DESTINO="$PONTO/treinos-copias"

# Partições com sistema de ficheiros em discos ligados por USB
PARTS=()
for d in $(lsblk -dpno NAME,TRAN | awk '$2=="usb"{print $1}'); do
  PARTS+=("$d")
  mapfile -t -O "${#PARTS[@]}" PARTS < <(lsblk -lpno NAME,TYPE "$d" | awk '$2=="part"{print $1}')
done
CAND=()
for p in "${PARTS[@]}"; do
  [ -n "$(blkid -s UUID -o value "$p" 2>/dev/null)" ] && CAND+=("$p")
done
if [ ${#CAND[@]} -eq 0 ]; then
  echo "✘ Não encontrei nenhum disco USB com partição. Confirma que o disco está ligado à corrente e ao portátil e tenta de novo."
  echo "  Para ver os discos: lsblk -o NAME,SIZE,TRAN,FSTYPE,LABEL"
  exit 1
fi
if [ ${#CAND[@]} -eq 1 ]; then
  PART="${CAND[0]}"
else
  echo "Encontrei várias partições em discos USB:"
  i=1; for p in "${CAND[@]}"; do echo "  $i) $p  $(lsblk -dno SIZE,FSTYPE,LABEL "$p")"; i=$((i+1)); done
  read -r -p "Qual queres usar? (número) " N
  PART="${CAND[$((N-1))]}"
fi

UUID="$(blkid -s UUID -o value "$PART")"
FS="$(blkid -s TYPE -o value "$PART")"
echo "» Disco: $PART  $(lsblk -dno SIZE,LABEL "$PART")  sistema de ficheiros: $FS  UUID: $UUID"

COMUNS="nofail,noatime,x-systemd.automount,x-systemd.idle-timeout=600,x-systemd.device-timeout=5s"
case "$FS" in
  ntfs|ntfs3) TIPO=ntfs3; OPCOES="uid=$UID_U,gid=$GID_U,umask=0022,$COMUNS" ;;
  exfat)      TIPO=exfat; OPCOES="uid=$UID_U,gid=$GID_U,umask=0022,$COMUNS" ;;
  ext4)       TIPO=ext4;  OPCOES="$COMUNS" ;;
  *) echo "✘ Sistema de ficheiros '$FS' não suportado por este script (só NTFS, exFAT ou ext4)."; exit 1 ;;
esac

# Se o Ubuntu o montou noutro sítio, desmonta
for m in $(lsblk -rno MOUNTPOINTS "$PART"); do [ -n "$m" ] && [ "$m" != "$PONTO" ] && umount "$m" || true; done

mkdir -p "$PONTO"
cp /etc/fstab "/etc/fstab.antes-disco-$(date +%Y%m%d%H%M%S)"
grep -v -e "UUID=$UUID " -e " $PONTO " /etc/fstab > /etc/fstab.novo || true
echo "UUID=$UUID $PONTO $TIPO $OPCOES 0 0" >> /etc/fstab.novo
mv /etc/fstab.novo /etc/fstab
systemctl daemon-reload
systemctl restart "$(systemd-escape -p --suffix=automount "$PONTO")"

if ! ls "$PONTO" >/dev/null 2>&1 || ! findmnt -rn -t "$TIPO" "$PONTO" >/dev/null; then
  echo "✘ Não consegui montar o disco. Vê o erro com: journalctl -b -n 30 | grep -i -e ntfs -e mnt-disco"
  [ "$TIPO" = ntfs3 ] && echo "  Se o disco foi desligado do Windows sem 'Ejetar', liga-o ao PC, ejeta-o e tenta de novo."
  exit 1
fi
mkdir -p "$DESTINO"
[ "$TIPO" = ext4 ] && chown "$UTILIZADOR":"$UTILIZADOR" "$DESTINO"
sudo -u "$UTILIZADOR" touch "$DESTINO/.teste" && rm -f "$DESTINO/.teste" || { echo "✘ O utilizador $UTILIZADOR não consegue escrever em $DESTINO."; exit 1; }
echo "» Montado em $PONTO ($(df -h --output=avail "$PONTO" | tail -1 | tr -d ' ') livres)"

touch /etc/treinos.env
grep -v '^TREINOS_COPIA_DISCO=' /etc/treinos.env > /etc/treinos.env.novo || true
echo "TREINOS_COPIA_DISCO=$DESTINO" >> /etc/treinos.env.novo
cat /etc/treinos.env.novo > /etc/treinos.env && rm /etc/treinos.env.novo

systemctl restart treinos.service
echo "» A fazer a primeira cópia..."
if systemctl start treinos-copia.service; then
  echo
  echo "✔ Pronto. Todas as noites às 03:30 a cópia vai para o disco, em $DESTINO."
  ls -1 "$DESTINO" | tail -3 | sed 's/^/   /'
else
  echo "✘ A cópia falhou. Vê o erro com: journalctl -u treinos-copia -n 30"
  exit 1
fi
