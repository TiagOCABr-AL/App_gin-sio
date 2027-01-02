#!/usr/bin/env python3
"""Espera que a aplicação responda depois de reiniciar e diz que servidor está a funcionar (usado pelo atualizar.sh)."""
import json
import sys
import time
import urllib.request

url = f"http://127.0.0.1:{sys.argv[1]}/api/saude"
fim = time.monotonic() + 30
while time.monotonic() < fim:
    try:
        with urllib.request.urlopen(url, timeout=3) as r:
            d = json.load(r)
        if d.get("ok"):
            rust = d.get("servidor") == "rust"
            print("✔ Aplicação atualizada e a funcionar. Servidor: " + (f"Rust {d['versao']}" if rust else "Python (reserva)"))
            if not rust:
                print("  O servidor em Rust não arrancou. A aplicação funciona na mesma; para ver porquê:")
                print("    journalctl -u treinos -n 30 --no-pager")
            sys.exit(0)
    except (OSError, ValueError):
        pass
    time.sleep(0.5)
sys.exit(1)
