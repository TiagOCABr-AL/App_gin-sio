#!/usr/bin/env python3
"""Cópia de segurança diária da base de dados (corre sozinha todas as noites).

Guarda uma cópia por dia em <pasta de dados>/copias e apaga as que tenham
mais de 60 dias. Pode ser corrido à mão: python3 copia.py
"""
import os
import sqlite3
import time
from pathlib import Path

DADOS = Path(os.environ.get("TREINOS_DADOS", Path(__file__).resolve().parent / "dados"))
BD = DADOS / "treinos.db"
PASTA = DADOS / "copias"
MANTER_DIAS = 60

if not BD.exists():
    raise SystemExit(f"Não encontrei a base de dados em {BD}")
PASTA.mkdir(parents=True, exist_ok=True)
destino = PASTA / time.strftime("treinos-%Y-%m-%d.db")
origem = sqlite3.connect(BD)
copia = sqlite3.connect(destino)
with copia:
    origem.backup(copia)
copia.close()
origem.close()
limite = time.time() - MANTER_DIAS * 86400
for f in PASTA.glob("treinos-*.db"):
    if f.stat().st_mtime < limite:
        f.unlink()
print(f"Cópia feita: {destino}")
