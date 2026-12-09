#!/usr/bin/env python3
"""Servidor da aplicação Treinos.

Só usa a biblioteca padrão do Python: não há nada para instalar.
Guarda tudo numa base de dados SQLite dentro da pasta de dados.

Variáveis de ambiente:
  TREINOS_PORTA   porta onde escuta (por omissão 8080)
  TREINOS_DADOS   pasta da base de dados (por omissão ./dados)
  TREINOS_SENHA   se definida, a aplicação pede esta palavra-passe
"""
import hashlib
import hmac
import json
import mimetypes
import os
import re
import secrets
import sqlite3
import sys
import threading
import time
from http import cookies
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

AQUI = Path(__file__).resolve().parent
ESTATICOS = AQUI / "static"
PORTA = int(os.environ.get("TREINOS_PORTA", "8080"))
DADOS = Path(os.environ.get("TREINOS_DADOS", AQUI / "dados")).resolve()
SENHA = os.environ.get("TREINOS_SENHA", "")
MAX_CORPO = 25 * 1024 * 1024
COLECOES = {"rotinas", "treinos", "exercicios", "medidas", "definicoes"}
PUBLICOS = {"/entrar.html", "/estilo.css", "/icone.svg", "/icone-180.png", "/icone-192.png", "/icone-512.png", "/manifest.webmanifest", "/sw.js"}
ID_VALIDO = re.compile(r"^[A-Za-z0-9_-]{1,64}$")

DADOS.mkdir(parents=True, exist_ok=True)
BD = DADOS / "treinos.db"
_lock = threading.Lock()


def ligar():
    con = sqlite3.connect(BD, timeout=10)
    con.execute("PRAGMA journal_mode=WAL")
    con.execute("PRAGMA foreign_keys=ON")
    return con


def preparar():
    with ligar() as con:
        for c in COLECOES:
            con.execute(
                f"CREATE TABLE IF NOT EXISTS {c} ("
                "id TEXT PRIMARY KEY, dados TEXT NOT NULL, atualizado REAL NOT NULL)"
            )
        con.execute(
            "CREATE TABLE IF NOT EXISTS estado (chave TEXT PRIMARY KEY, valor TEXT NOT NULL)"
        )
        linha = con.execute("SELECT valor FROM estado WHERE chave='segredo'").fetchone()
        if not linha:
            con.execute(
                "INSERT INTO estado VALUES ('segredo', ?)", (secrets.token_hex(32),)
            )


def segredo():
    with ligar() as con:
        return con.execute("SELECT valor FROM estado WHERE chave='segredo'").fetchone()[0]


def tudo():
    with ligar() as con:
        out = {}
        for c in COLECOES:
            out[c] = [json.loads(r[0]) for r in con.execute(f"SELECT dados FROM {c}")]
        linha = con.execute("SELECT valor FROM estado WHERE chave='ativo'").fetchone()
        out["ativo"] = json.loads(linha[0]) if linha else None
        out["agora"] = time.time()
        return out


def gravar(colecao, ident, doc):
    doc["id"] = ident
    with _lock, ligar() as con:
        con.execute(
            f"INSERT INTO {colecao} (id, dados, atualizado) VALUES (?, ?, ?) "
            "ON CONFLICT(id) DO UPDATE SET dados=excluded.dados, atualizado=excluded.atualizado",
            (ident, json.dumps(doc, ensure_ascii=False), time.time()),
        )


def apagar(colecao, ident):
    with _lock, ligar() as con:
        con.execute(f"DELETE FROM {colecao} WHERE id=?", (ident,))


def gravar_ativo(doc):
    with _lock, ligar() as con:
        if doc is None:
            con.execute("DELETE FROM estado WHERE chave='ativo'")
        else:
            con.execute(
                "INSERT INTO estado VALUES ('ativo', ?) "
                "ON CONFLICT(chave) DO UPDATE SET valor=excluded.valor",
                (json.dumps(doc, ensure_ascii=False),),
            )


def importar(pacote):
    if not isinstance(pacote, dict) or pacote.get("formato") != "treinos-v1":
        raise ValueError("Ficheiro de cópia inválido")
    with _lock, ligar() as con:
        for c in COLECOES:
            for doc in pacote.get(c, []):
                ident = str(doc.get("id", ""))
                if not ID_VALIDO.match(ident):
                    continue
                con.execute(
                    f"INSERT INTO {c} (id, dados, atualizado) VALUES (?, ?, ?) "
                    "ON CONFLICT(id) DO UPDATE SET dados=excluded.dados, atualizado=excluded.atualizado",
                    (ident, json.dumps(doc, ensure_ascii=False), time.time()),
                )


def assinatura():
    return hmac.new(segredo().encode(), b"sessao-ok", hashlib.sha256).hexdigest()


class Pedido(BaseHTTPRequestHandler):
    server_version = "Treinos/1"

    def log_message(self, fmt, *args):
        sys.stderr.write("%s %s\n" % (self.address_string(), fmt % args))

    # ---------- utilitários ----------
    def responder(self, codigo, corpo=b"", tipo="application/json; charset=utf-8", extra=None):
        if isinstance(corpo, (dict, list)) or corpo is None:
            corpo = json.dumps(corpo, ensure_ascii=False).encode()
        elif isinstance(corpo, str):
            corpo = corpo.encode()
        self.send_response(codigo)
        self.send_header("Content-Type", tipo)
        self.send_header("Content-Length", str(len(corpo)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(corpo)

    def ler_json(self):
        n = int(self.headers.get("Content-Length") or 0)
        if n > MAX_CORPO:
            raise ValueError("Pedido demasiado grande")
        dados = self.rfile.read(n) if n else b"null"
        return json.loads(dados or b"null")

    def autenticado(self):
        if not SENHA:
            return True
        c = cookies.SimpleCookie(self.headers.get("Cookie", ""))
        valor = c.get("treinos")
        return bool(valor) and hmac.compare_digest(valor.value, assinatura())

    def estatico(self, caminho):
        if caminho in ("", "/"):
            caminho = "/index.html"
        alvo = (ESTATICOS / caminho.lstrip("/")).resolve()
        if ESTATICOS not in alvo.parents or not alvo.is_file():
            return self.responder(404, {"erro": "Não encontrado"})
        tipo = mimetypes.guess_type(alvo.name)[0] or "application/octet-stream"
        if alvo.suffix == ".webmanifest":
            tipo = "application/manifest+json"
        if tipo.startswith("text/") or tipo.endswith(("javascript", "json")):
            tipo += "; charset=utf-8"
        self.responder(200, alvo.read_bytes(), tipo)

    def rota(self):
        url = urlparse(self.path)
        partes = [p for p in url.path.split("/") if p]
        return url, partes

    # ---------- métodos ----------
    def do_HEAD(self):
        self.do_GET()

    def do_GET(self):
        url, partes = self.rota()
        if not partes or partes[0] != "api":
            if not self.autenticado() and url.path not in PUBLICOS and not url.path.startswith("/fonts/"):
                return self.responder(302, b"", "text/plain", {"Location": "/entrar.html"})
            return self.estatico(url.path)
        if not self.autenticado():
            return self.responder(401, {"erro": "Sessão expirada"})
        if partes == ["api", "dados"]:
            return self.responder(200, tudo())
        if partes == ["api", "exportar"]:
            pacote = tudo()
            pacote["formato"] = "treinos-v1"
            pacote["exportado"] = time.strftime("%Y-%m-%d %H:%M")
            nome = time.strftime("treinos-copia-%Y-%m-%d.json")
            return self.responder(
                200,
                json.dumps(pacote, ensure_ascii=False, indent=1).encode(),
                "application/json; charset=utf-8",
                {"Content-Disposition": f'attachment; filename="{nome}"'},
            )
        if partes == ["api", "copias"]:
            try:
                estado = json.loads((DADOS / "estado-copias.json").read_text())
            except (OSError, ValueError):
                estado = {}
            estado["fora_configurada"] = bool(os.environ.get("TREINOS_COPIA_GIT"))
            estado["disco_configurado"] = bool(os.environ.get("TREINOS_COPIA_DISCO"))
            return self.responder(200, estado)
        if partes == ["api", "saude"]:
            return self.responder(200, {"ok": True})
        self.responder(404, {"erro": "Não encontrado"})

    def do_POST(self):
        url, partes = self.rota()
        if partes == ["api", "entrar"]:
            try:
                corpo = self.ler_json() or {}
            except ValueError:
                corpo = {}
            if SENHA and hmac.compare_digest(str(corpo.get("senha", "")), SENHA):
                biscoito = f"treinos={assinatura()}; Path=/; Max-Age=31536000; HttpOnly; SameSite=Lax"
                return self.responder(200, {"ok": True}, extra={"Set-Cookie": biscoito})
            time.sleep(1)
            return self.responder(403, {"erro": "Palavra-passe errada"})
        if not self.autenticado():
            return self.responder(401, {"erro": "Sessão expirada"})
        if partes == ["api", "importar"]:
            try:
                importar(self.ler_json())
            except (ValueError, json.JSONDecodeError) as e:
                return self.responder(400, {"erro": str(e)})
            return self.responder(200, {"ok": True})
        self.responder(404, {"erro": "Não encontrado"})

    def do_PUT(self):
        url, partes = self.rota()
        if not self.autenticado():
            return self.responder(401, {"erro": "Sessão expirada"})
        try:
            corpo = self.ler_json()
        except (ValueError, json.JSONDecodeError):
            return self.responder(400, {"erro": "JSON inválido"})
        if partes == ["api", "ativo"]:
            if corpo is not None and not isinstance(corpo, dict):
                return self.responder(400, {"erro": "Formato inválido"})
            gravar_ativo(corpo)
            return self.responder(200, {"ok": True})
        if len(partes) == 3 and partes[0] == "api" and partes[1] in COLECOES and ID_VALIDO.match(partes[2]):
            if not isinstance(corpo, dict):
                return self.responder(400, {"erro": "Formato inválido"})
            gravar(partes[1], partes[2], corpo)
            return self.responder(200, {"ok": True})
        self.responder(404, {"erro": "Não encontrado"})

    def do_DELETE(self):
        url, partes = self.rota()
        if not self.autenticado():
            return self.responder(401, {"erro": "Sessão expirada"})
        if partes == ["api", "ativo"]:
            gravar_ativo(None)
            return self.responder(200, {"ok": True})
        if len(partes) == 3 and partes[0] == "api" and partes[1] in COLECOES and ID_VALIDO.match(partes[2]):
            apagar(partes[1], partes[2])
            return self.responder(200, {"ok": True})
        self.responder(404, {"erro": "Não encontrado"})


def main():
    preparar()
    servidor = ThreadingHTTPServer(("0.0.0.0", PORTA), Pedido)
    print(f"Treinos a correr na porta {PORTA}. Dados em {BD}", flush=True)
    try:
        servidor.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
