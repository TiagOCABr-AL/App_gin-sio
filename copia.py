#!/usr/bin/env python3
"""Cópia de segurança diária da base de dados (corre sozinha todas as noites às 03:30).

1. Guarda uma cópia da base de dados por dia em <pasta de dados>/copias e apaga
   as que tenham mais de 60 dias.
2. Se TREINOS_COPIA_DISCO apontar para uma pasta num disco externo (montado
   com configurar-disco.sh), copia para lá a base de dados e um treinos.json
   legível. Se o disco não estiver ligado, regista o erro e a aplicação avisa.
   Ver docs/3-disco-externo.md.
3. Opcional: se TREINOS_COPIA_GIT apontar para um repositório git (por exemplo, um
   repositório privado no GitHub), grava lá todos os dados em treinos.json e
   envia-os (git push). É a cópia fora de casa: se o portátil avariar, os
   dados continuam no GitHub. Ver docs/extra-copia-github.md.

Pode ser corrido à mão: python3 copia.py
"""
import json
import shutil
import os
import sqlite3
import subprocess
import time
from pathlib import Path

DADOS = Path(os.environ.get("TREINOS_DADOS", Path(__file__).resolve().parent / "dados"))
BD = DADOS / "treinos.db"
PASTA = DADOS / "copias"
ESTADO = DADOS / "estado-copias.json"
DISCO = os.environ.get("TREINOS_COPIA_DISCO", "").strip()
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
    return destino


def exportar():
    """Todos os dados em JSON legível: uma secção por conta (sem as palavras-passe)."""
    con = sqlite3.connect(BD)
    tabelas = {r[0] for r in con.execute("SELECT name FROM sqlite_master WHERE type='table'")}
    com_contas = "utilizadores" in tabelas and "rotinas" in tabelas and "uid" in {r[1] for r in con.execute("PRAGMA table_info(rotinas)")}
    if not com_contas:  # base de dados de antes das contas
        pacote = {"formato": "treinos-v1", "exportado": time.strftime("%Y-%m-%d %H:%M")}
        for c in COLECOES:
            pacote[c] = [json.loads(r[0]) for r in con.execute(f"SELECT dados FROM {c} ORDER BY id")] if c in tabelas else []
        con.close()
        return pacote
    # documentos apagados (tombstones da sincronização) não entram na cópia legível
    vivos = " AND apagado=0" if "apagado" in {r[1] for r in con.execute("PRAGMA table_info(rotinas)")} else ""
    pacote = {"formato": "treinos-v2", "exportado": time.strftime("%Y-%m-%d %H:%M"), "contas": []}
    for uid, nome, perfil in con.execute("SELECT id, nome, perfil FROM utilizadores ORDER BY id").fetchall():
        sec = {"formato": "treinos-v1", "nome": nome, "perfil": json.loads(perfil or "{}")}
        for c in COLECOES:
            sec[c] = [json.loads(r[0]) for r in con.execute(f"SELECT dados FROM {c} WHERE uid=?{vivos} ORDER BY id", (uid,))]
        pacote["contas"].append(sec)
    # dados de antes das contas que ainda não têm dono (ninguém criou a primeira conta)
    if not pacote["contas"]:
        sec = {"formato": "treinos-v1", "nome": None}
        for c in COLECOES:
            sec[c] = [json.loads(r[0]) for r in con.execute(f"SELECT dados FROM {c} WHERE uid=1{vivos} ORDER BY id")]
        pacote["contas"].append(sec)
    con.close()
    return pacote


def montado(pasta):
    """Verdadeiro se a pasta está num disco montado a sério (não no SSD nem num automount vazio)."""
    pontos = {}
    with open("/proc/self/mounts") as f:
        for linha in f:
            partes = linha.split()
            pontos[partes[1].replace("\\040", " ")] = partes[2]
    p = Path(pasta).resolve()
    for cand in [p, *p.parents]:
        tipo = pontos.get(str(cand))
        if tipo and tipo != "autofs":
            return str(cand) != "/"
    return False


def copia_disco(ficheiro_bd):
    if not DISCO:
        return
    raiz = Path(DISCO)
    try:
        # aceder ao ponto de montagem acorda o automount; sem disco dá erro
        os.listdir(raiz.parent)
        ok = montado(raiz.parent)
    except OSError:
        ok = False
    if not ok:
        gravar_estado(disco_erro="O disco externo não está ligado")
        print("Aviso: o disco externo não está ligado; cópia para o disco não feita.")
        return
    try:
        raiz.mkdir(parents=True, exist_ok=True)
        dia = time.strftime("%Y-%m-%d")
        shutil.copyfile(ficheiro_bd, raiz / ficheiro_bd.name)
        (raiz / f"treinos-{dia}.json").write_text(json.dumps(exportar(), ensure_ascii=False, indent=1, sort_keys=True))
        livre = shutil.disk_usage(raiz).free
    except OSError as e:
        gravar_estado(disco_erro=f"Erro a escrever no disco: {e}")
        print("Erro a escrever no disco externo:", e)
        return
    gravar_estado(disco=time.time(), disco_erro="", disco_livre=livre)
    print(f"Cópia no disco externo feita: {raiz}")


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
    destino = copia_local()
    copia_disco(destino)
    copia_fora()
