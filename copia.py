#!/usr/bin/env python3
"""Cópia de segurança diária da base de dados (corre sozinha todas as noites às 03:30).

1. Guarda uma cópia da base de dados por dia em <pasta de dados>/copias e apaga
   as que tenham mais de 60 dias.
2. Se TREINOS_COPIA_GIT apontar para um repositório git (por exemplo, um
   repositório privado no GitHub), grava lá todos os dados em treinos.json e
   envia-os (git push). É a cópia fora de casa: se o portátil avariar, os
   dados continuam no GitHub. Ver docs/3-copia-fora-de-casa.md.

Pode ser corrido à mão: python3 copia.py
"""
import json
import os
import sqlite3
import subprocess
import time
from pathlib import Path

DADOS = Path(os.environ.get("TREINOS_DADOS", Path(__file__).resolve().parent / "dados"))
BD = DADOS / "treinos.db"
PASTA = DADOS / "copias"
ESTADO = DADOS / "estado-copias.json"
GIT = os.environ.get("TREINOS_COPIA_GIT", "").strip()
MANTER_DIAS = 60
COLECOES = ("rotinas", "treinos", "exercicios", "medidas", "definicoes")


def ler_estado():
    try:
        return json.loads(ESTADO.read_text())
    except (OSError, ValueError):
        return {}


def gravar_estado(**valores):
    estado = ler_estado()
    estado.update(valores)
    ESTADO.write_text(json.dumps(estado, ensure_ascii=False))


def copia_local():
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
    gravar_estado(local=time.time(), local_ficheiro=destino.name)
    print(f"Cópia local feita: {destino}")


def exportar():
    con = sqlite3.connect(BD)
    pacote = {"formato": "treinos-v1", "exportado": time.strftime("%Y-%m-%d %H:%M")}
    tabelas = {r[0] for r in con.execute("SELECT name FROM sqlite_master WHERE type='table'")}
    for c in COLECOES:
        docs = [json.loads(r[0]) for r in con.execute(f"SELECT dados FROM {c} ORDER BY id")] if c in tabelas else []
        pacote[c] = docs
    con.close()
    return pacote


def git(*args):
    return subprocess.run(["git", "-C", GIT, *args], capture_output=True, text=True, timeout=120)


def copia_fora():
    if not GIT:
        return
    if not (Path(GIT) / ".git").is_dir():
        gravar_estado(fora_erro=f"{GIT} não é um repositório git")
        print(f"Aviso: {GIT} não é um repositório git; cópia fora de casa não feita.")
        return
    (Path(GIT) / "treinos.json").write_text(json.dumps(exportar(), ensure_ascii=False, indent=1, sort_keys=True))
    git("add", "treinos.json")
    if git("diff", "--cached", "--quiet").returncode != 0:
        r = git("commit", "-q", "-m", time.strftime("Cópia de %Y-%m-%d"))
        if r.returncode != 0:
            gravar_estado(fora_erro=r.stderr.strip()[-300:])
            print(r.stderr)
            return
    r = git("push", "-q", "origin", "HEAD")
    if r.returncode != 0:
        gravar_estado(fora_erro=r.stderr.strip()[-300:])
        print("Erro no envio para fora de casa:", r.stderr)
        return
    gravar_estado(fora=time.time(), fora_erro="")
    print("Cópia fora de casa enviada.")


if __name__ == "__main__":
    if not BD.exists():
        raise SystemExit(f"Não encontrei a base de dados em {BD}")
    copia_local()
    copia_fora()
