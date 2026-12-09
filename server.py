#!/usr/bin/env python3
"""Servidor da aplicação BIGorna.

Só usa a biblioteca padrão do Python: não há nada para instalar.
Guarda tudo numa base de dados SQLite dentro da pasta de dados.

Cada pessoa tem a sua conta (nome de utilizador + palavra-passe) e só vê os
seus próprios dados. A primeira conta criada fica com os dados que já
existiam antes das contas e é a conta principal (pode gerir as outras).

Variáveis de ambiente:
  TREINOS_PORTA   porta onde escuta (por omissão 8080)
  TREINOS_DADOS   pasta da base de dados (por omissão ./dados)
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
from urllib.parse import urlparse

AQUI = Path(__file__).resolve().parent
ESTATICOS = AQUI / "static"
PORTA = int(os.environ.get("TREINOS_PORTA", "8080"))
DADOS = Path(os.environ.get("TREINOS_DADOS", AQUI / "dados")).resolve()
MAX_CORPO = 25 * 1024 * 1024
COLECOES = ("rotinas", "treinos", "exercicios", "medidas", "definicoes")
PUBLICOS = {"/entrar.html", "/estilo.css", "/icone.svg", "/icone-180.png", "/icone-192.png", "/icone-512.png", "/manifest.webmanifest", "/sw.js"}
ID_VALIDO = re.compile(r"^[A-Za-z0-9_-]{1,64}$")
NOME_VALIDO = re.compile(r"^[a-z0-9._-]{3,30}$")
BISCOITO = "bigorna"
SESSAO_DIAS = 180

# Palavras-passe: scrypt (resistente a ataques com placas gráficas), com sal próprio.
SCRYPT_N, SCRYPT_R, SCRYPT_P = 2 ** 15, 8, 1

# Limite de tentativas: 5 falhas seguidas no mesmo nome ou 20 do mesmo endereço
# em 15 minutos bloqueiam novas tentativas durante 15 minutos.
JANELA = 15 * 60
MAX_FALHAS_NOME, MAX_FALHAS_IP, MAX_CONTAS_IP_HORA = 5, 20, 5

# Perfil: só estes campos, todos opcionais.
PERFIL_TEXTO = {"nome": 60, "sexo": 30, "nascimento": 10, "objetivo": 60, "experiencia": 30}
PERFIL_NUM = {"altura": (50, 260)}

DADOS.mkdir(parents=True, exist_ok=True)
BD = DADOS / "treinos.db"
_lock = threading.Lock()


def ligar():
    con = sqlite3.connect(BD, timeout=10)
    con.execute("PRAGMA journal_mode=WAL")
    con.execute("PRAGMA foreign_keys=ON")
    return con


def colunas(con, tabela):
    return {r[1] for r in con.execute(f"PRAGMA table_info({tabela})")}


def preparar():
    novo = not BD.exists()
    con = ligar()
    tabelas = {r[0] for r in con.execute("SELECT name FROM sqlite_master WHERE type='table'")}
    antigas = [c for c in COLECOES if c in tabelas and "uid" not in colunas(con, c)]
    if antigas and not novo:
        # Antes de mexer na estrutura, guarda uma cópia intacta da base de dados.
        copia = DADOS / time.strftime("treinos-antes-das-contas-%Y-%m-%d-%H%M%S.db")
        destino = sqlite3.connect(copia)
        con.backup(destino)
        destino.close()
        print(f"Cópia de segurança antes de criar as contas: {copia}", flush=True)
    with con:
        con.execute(
            "CREATE TABLE IF NOT EXISTS estado (chave TEXT PRIMARY KEY, valor TEXT NOT NULL)"
        )
        con.execute(
            "CREATE TABLE IF NOT EXISTS utilizadores ("
            "id INTEGER PRIMARY KEY AUTOINCREMENT, nome TEXT NOT NULL UNIQUE, senha TEXT NOT NULL, "
            "admin INTEGER NOT NULL DEFAULT 0, criado REAL NOT NULL, perfil TEXT NOT NULL DEFAULT '{}')"
        )
        con.execute(
            "CREATE TABLE IF NOT EXISTS sessoes ("
            "token TEXT PRIMARY KEY, uid INTEGER NOT NULL, criado REAL NOT NULL, visto REAL NOT NULL, agente TEXT)"
        )
        con.execute("CREATE TABLE IF NOT EXISTS ativos (uid INTEGER PRIMARY KEY, dados TEXT NOT NULL)")
        # Os dados que já existiam passam a pertencer ao utilizador n.º 1 (a primeira conta criada).
        for c in COLECOES:
            if c in antigas:
                con.execute(f"ALTER TABLE {c} RENAME TO {c}_antigo")
            con.execute(
                f"CREATE TABLE IF NOT EXISTS {c} (uid INTEGER NOT NULL, id TEXT NOT NULL, "
                "dados TEXT NOT NULL, atualizado REAL NOT NULL, PRIMARY KEY (uid, id))"
            )
            if c in antigas:
                con.execute(f"INSERT INTO {c} (uid, id, dados, atualizado) SELECT 1, id, dados, atualizado FROM {c}_antigo")
                con.execute(f"DROP TABLE {c}_antigo")
        linha = con.execute("SELECT valor FROM estado WHERE chave='ativo'").fetchone()
        if linha:
            con.execute("INSERT OR REPLACE INTO ativos VALUES (1, ?)", (linha[0],))
            con.execute("DELETE FROM estado WHERE chave='ativo'")
        con.execute("DELETE FROM estado WHERE chave='segredo'")  # da palavra-passe global antiga
        con.execute("DELETE FROM sessoes WHERE visto < ?", (time.time() - SESSAO_DIAS * 86400,))
    con.close()


# ---------- palavras-passe ----------
def fazer_hash(senha):
    sal = secrets.token_bytes(16)
    h = hashlib.scrypt(senha.encode(), salt=sal, n=SCRYPT_N, r=SCRYPT_R, p=SCRYPT_P, maxmem=64 * 1024 * 1024)
    return f"scrypt${SCRYPT_N}${SCRYPT_R}${SCRYPT_P}${sal.hex()}${h.hex()}"


def confere(senha, guardado):
    try:
        _, n, r, p, sal, h = guardado.split("$")
        calc = hashlib.scrypt(senha.encode(), salt=bytes.fromhex(sal), n=int(n), r=int(r), p=int(p), maxmem=64 * 1024 * 1024)
        return hmac.compare_digest(calc.hex(), h)
    except (ValueError, TypeError):
        return False


HASH_FALSO = fazer_hash(secrets.token_hex(8))  # para o tempo de resposta não revelar se um nome existe


def senha_valida(senha, nome=""):
    if not isinstance(senha, str) or len(senha) < 8:
        return "A palavra-passe tem de ter pelo menos 8 caracteres."
    if len(senha) > 200:
        return "A palavra-passe é demasiado comprida."
    if nome and senha.lower() == nome.lower():
        return "A palavra-passe não pode ser igual ao nome de utilizador."
    return None


# ---------- limite de tentativas ----------
_falhas = {}
_flock = threading.Lock()


def _recentes(chave):
    agora = time.time()
    lista = [t for t in _falhas.get(chave, []) if agora - t < JANELA]
    if lista:
        _falhas[chave] = lista
    else:
        _falhas.pop(chave, None)
    return lista


def bloqueado(*pares):
    with _flock:
        return any(len(_recentes(k)) >= limite for k, limite in pares)


def falhou(*chaves):
    with _flock:
        for k in chaves:
            _falhas.setdefault(k, []).append(time.time())


def limpar_falhas(chave):
    with _flock:
        _falhas.pop(chave, None)


# ---------- contas e sessões ----------
def num_contas():
    with ligar() as con:
        return con.execute("SELECT COUNT(*) FROM utilizadores").fetchone()[0]


def registos_abertos():
    with ligar() as con:
        linha = con.execute("SELECT valor FROM estado WHERE chave='registos'").fetchone()
    return not linha or linha[0] == "1"


def criar_conta(nome, senha):
    h = fazer_hash(senha)
    with _lock, ligar() as con:
        primeira = con.execute("SELECT COUNT(*) FROM utilizadores").fetchone()[0] == 0
        if con.execute("SELECT 1 FROM utilizadores WHERE nome=?", (nome,)).fetchone():
            return None, False
        if primeira:
            # A primeira conta é a n.º 1: fica com os dados de antes das contas e gere as outras.
            con.execute("INSERT INTO utilizadores (id, nome, senha, admin, criado) VALUES (1, ?, ?, 1, ?)", (nome, h, time.time()))
            return 1, True
        cur = con.execute("INSERT INTO utilizadores (nome, senha, admin, criado) VALUES (?, ?, 0, ?)", (nome, h, time.time()))
        return cur.lastrowid, False


def conta(uid):
    with ligar() as con:
        linha = con.execute("SELECT id, nome, admin, criado, perfil FROM utilizadores WHERE id=?", (uid,)).fetchone()
    if not linha:
        return None
    return {"id": linha[0], "nome": linha[1], "admin": bool(linha[2]), "criado": linha[3], "perfil": json.loads(linha[4] or "{}")}


def nova_sessao(uid, agente):
    token = secrets.token_urlsafe(32)
    agora = time.time()
    with _lock, ligar() as con:
        con.execute("INSERT INTO sessoes VALUES (?, ?, ?, ?, ?)", (hashlib.sha256(token.encode()).hexdigest(), uid, agora, agora, (agente or "")[:200]))
    return token


def sessao(token):
    if not token:
        return None
    th = hashlib.sha256(token.encode()).hexdigest()
    agora = time.time()
    with ligar() as con:
        linha = con.execute("SELECT uid, visto FROM sessoes WHERE token=?", (th,)).fetchone()
        if not linha:
            return None
        if agora - linha[1] > SESSAO_DIAS * 86400:
            con.execute("DELETE FROM sessoes WHERE token=?", (th,))
            return None
        if agora - linha[1] > 3600:
            con.execute("UPDATE sessoes SET visto=? WHERE token=?", (agora, th))
    return linha[0], th


def apagar_conta(uid):
    with _lock, ligar() as con:
        for c in COLECOES:
            con.execute(f"DELETE FROM {c} WHERE uid=?", (uid,))
        con.execute("DELETE FROM ativos WHERE uid=?", (uid,))
        con.execute("DELETE FROM sessoes WHERE uid=?", (uid,))
        con.execute("DELETE FROM utilizadores WHERE id=?", (uid,))


def limpar_perfil(p):
    if not isinstance(p, dict):
        raise ValueError("Perfil inválido")
    out = {}
    for k, maximo in PERFIL_TEXTO.items():
        v = p.get(k)
        if isinstance(v, str) and v.strip():
            out[k] = v.strip()[:maximo]
    if "nascimento" in out and not re.match(r"^\d{4}-\d{2}-\d{2}$", out["nascimento"]):
        del out["nascimento"]
    for k, (a, b) in PERFIL_NUM.items():
        v = p.get(k)
        if isinstance(v, (int, float)) and not isinstance(v, bool) and a <= v <= b:
            out[k] = round(float(v), 1)
    return out


# ---------- dados de cada pessoa ----------
def tudo(uid):
    with ligar() as con:
        out = {}
        for c in COLECOES:
            out[c] = [json.loads(r[0]) for r in con.execute(f"SELECT dados FROM {c} WHERE uid=?", (uid,))]
        linha = con.execute("SELECT dados FROM ativos WHERE uid=?", (uid,)).fetchone()
        out["ativo"] = json.loads(linha[0]) if linha else None
        out["agora"] = time.time()
        return out


def gravar(uid, colecao, ident, doc):
    doc["id"] = ident
    with _lock, ligar() as con:
        con.execute(
            f"INSERT INTO {colecao} (uid, id, dados, atualizado) VALUES (?, ?, ?, ?) "
            "ON CONFLICT(uid, id) DO UPDATE SET dados=excluded.dados, atualizado=excluded.atualizado",
            (uid, ident, json.dumps(doc, ensure_ascii=False), time.time()),
        )


def apagar(uid, colecao, ident):
    with _lock, ligar() as con:
        con.execute(f"DELETE FROM {colecao} WHERE uid=? AND id=?", (uid, ident))


def gravar_ativo(uid, doc):
    with _lock, ligar() as con:
        if doc is None:
            con.execute("DELETE FROM ativos WHERE uid=?", (uid,))
        else:
            con.execute(
                "INSERT INTO ativos VALUES (?, ?) ON CONFLICT(uid) DO UPDATE SET dados=excluded.dados",
                (uid, json.dumps(doc, ensure_ascii=False)),
            )


def importar(uid, nome, pacote):
    if isinstance(pacote, dict) and pacote.get("formato") == "treinos-v2":
        # cópia completa do servidor (feita todas as noites): usa só a parte desta conta
        pacote = next((c for c in pacote.get("contas", []) if c.get("nome") == nome), None)
        if pacote is None:
            raise ValueError("Esta cópia não tem dados da tua conta")
    elif not isinstance(pacote, dict) or pacote.get("formato") != "treinos-v1":
        raise ValueError("Ficheiro de cópia inválido")
    with _lock, ligar() as con:
        for c in COLECOES:
            for doc in pacote.get(c, []):
                if not isinstance(doc, dict):
                    continue
                ident = str(doc.get("id", ""))
                if not ID_VALIDO.match(ident):
                    continue
                con.execute(
                    f"INSERT INTO {c} (uid, id, dados, atualizado) VALUES (?, ?, ?, ?) "
                    "ON CONFLICT(uid, id) DO UPDATE SET dados=excluded.dados, atualizado=excluded.atualizado",
                    (uid, ident, json.dumps(doc, ensure_ascii=False), time.time()),
                )


class Pedido(BaseHTTPRequestHandler):
    server_version = "BIGorna/2"

    def log_message(self, fmt, *args):
        sys.stderr.write("%s %s\n" % (self.ip(), fmt % args))

    # ---------- utilitários ----------
    def ip(self):
        ip = self.client_address[0]
        # Atrás do Tailscale (serve/funnel) os pedidos chegam de 127.0.0.1; o endereço real vem no cabeçalho.
        if ip in ("127.0.0.1", "::1") and self.headers.get("X-Forwarded-For"):
            return self.headers["X-Forwarded-For"].split(",")[-1].strip()[:64]
        return ip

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
        self.send_header("X-Frame-Options", "DENY")
        self.send_header("Referrer-Policy", "same-origin")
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

    def biscoito(self, token, max_age=SESSAO_DIAS * 86400):
        seguro = "; Secure" if self.headers.get("X-Forwarded-Proto", "").lower() == "https" else ""
        return {"Set-Cookie": f"{BISCOITO}={token}; Path=/; Max-Age={max_age}; HttpOnly; SameSite=Lax{seguro}"}

    def token(self):
        c = cookies.SimpleCookie()
        try:
            c.load(self.headers.get("Cookie", ""))
        except cookies.CookieError:
            return None
        v = c.get(BISCOITO)
        return v.value if v else None

    def utilizador(self):
        """Devolve (uid, hash da sessão) ou None."""
        if not hasattr(self, "_sessao"):
            self._sessao = sessao(self.token())
        return self._sessao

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
            if not self.utilizador() and url.path not in PUBLICOS and not url.path.startswith("/fonts/"):
                return self.responder(302, b"", "text/plain", {"Location": "/entrar.html"})
            return self.estatico(url.path)
        if partes == ["api", "saude"]:
            return self.responder(200, {"ok": True})
        if partes == ["api", "registo"]:
            return self.responder(200, {"abertos": registos_abertos(), "primeira": num_contas() == 0})
        s = self.utilizador()
        if not s:
            return self.responder(401, {"erro": "Sessão expirada"})
        uid = s[0]
        eu = conta(uid)
        if not eu:
            return self.responder(401, {"erro": "Sessão expirada"})
        if partes == ["api", "conta"]:
            if eu["admin"]:
                eu["registos_abertos"] = registos_abertos()
            return self.responder(200, eu)
        if partes == ["api", "dados"]:
            return self.responder(200, tudo(uid))
        if partes == ["api", "exportar"]:
            pacote = tudo(uid)
            pacote["formato"] = "treinos-v1"
            pacote["conta"] = eu["nome"]
            pacote["exportado"] = time.strftime("%Y-%m-%d %H:%M")
            nome = time.strftime("bigorna-copia-%Y-%m-%d.json")
            return self.responder(
                200,
                json.dumps(pacote, ensure_ascii=False, indent=1).encode(),
                "application/json; charset=utf-8",
                {"Content-Disposition": f'attachment; filename="{nome}"'},
            )
        if not eu["admin"]:
            return self.responder(403 if partes in (["api", "copias"], ["api", "contas"]) else 404, {"erro": "Sem permissão"})
        if partes == ["api", "copias"]:
            try:
                estado = json.loads((DADOS / "estado-copias.json").read_text())
            except (OSError, ValueError):
                estado = {}
            estado["fora_configurada"] = bool(os.environ.get("TREINOS_COPIA_GIT"))
            estado["disco_configurado"] = bool(os.environ.get("TREINOS_COPIA_DISCO"))
            return self.responder(200, estado)
        if partes == ["api", "contas"]:
            with ligar() as con:
                lista = [
                    {"id": r[0], "nome": r[1], "admin": bool(r[2]), "criado": r[3], "treinos": r[4], "visto": r[5]}
                    for r in con.execute(
                        "SELECT u.id, u.nome, u.admin, u.criado, "
                        "(SELECT COUNT(*) FROM treinos t WHERE t.uid=u.id), "
                        "(SELECT MAX(visto) FROM sessoes s WHERE s.uid=u.id) "
                        "FROM utilizadores u ORDER BY u.id"
                    )
                ]
            return self.responder(200, lista)
        self.responder(404, {"erro": "Não encontrado"})

    def corpo_json(self):
        # Exigir JSON obriga o navegador a pedir licença antes de um pedido vindo de outro site.
        if not self.headers.get("Content-Type", "").startswith("application/json"):
            raise ValueError("Formato inválido")
        return self.ler_json()

    def do_POST(self):
        url, partes = self.rota()
        try:
            corpo = self.corpo_json()
        except (ValueError, json.JSONDecodeError):
            return self.responder(400, {"erro": "Pedido inválido"})
        if partes in (["api", "entrar"], ["api", "registar"]):
            if not isinstance(corpo, dict):
                return self.responder(400, {"erro": "Pedido inválido"})
            nome = str(corpo.get("nome", "")).strip().lower()
            senha = corpo.get("senha", "")
            if partes == ["api", "entrar"]:
                return self.entrar(nome, senha)
            return self.registar(nome, senha)
        s = self.utilizador()
        if not s:
            return self.responder(401, {"erro": "Sessão expirada"})
        uid, th = s
        eu = conta(uid)
        if not eu:
            return self.responder(401, {"erro": "Sessão expirada"})
        if partes == ["api", "sair"]:
            with _lock, ligar() as con:
                con.execute("DELETE FROM sessoes WHERE token=?", (th,))
            return self.responder(200, {"ok": True}, extra=self.biscoito("", 0))
        if partes == ["api", "sair-outros"]:
            with _lock, ligar() as con:
                n = con.execute("DELETE FROM sessoes WHERE uid=? AND token<>?", (uid, th)).rowcount
            return self.responder(200, {"ok": True, "terminadas": n})
        if partes == ["api", "senha"]:
            corpo = corpo if isinstance(corpo, dict) else {}
            chave = "nome:" + eu["nome"]
            if bloqueado((chave, MAX_FALHAS_NOME)):
                return self.responder(429, {"erro": "Demasiadas tentativas. Espera 15 minutos."})
            with ligar() as con:
                guardado = con.execute("SELECT senha FROM utilizadores WHERE id=?", (uid,)).fetchone()[0]
            if not confere(str(corpo.get("atual", "")), guardado):
                falhou(chave)
                return self.responder(403, {"erro": "A palavra-passe atual está errada."})
            erro = senha_valida(corpo.get("nova"), eu["nome"])
            if erro:
                return self.responder(400, {"erro": erro})
            with _lock, ligar() as con:
                con.execute("UPDATE utilizadores SET senha=? WHERE id=?", (fazer_hash(corpo["nova"]), uid))
                con.execute("DELETE FROM sessoes WHERE uid=? AND token<>?", (uid, th))
            return self.responder(200, {"ok": True})
        if partes == ["api", "apagar-conta"]:
            corpo = corpo if isinstance(corpo, dict) else {}
            if eu["admin"]:
                return self.responder(400, {"erro": "A conta principal não pode ser apagada."})
            chave = "nome:" + eu["nome"]
            if bloqueado((chave, MAX_FALHAS_NOME)):
                return self.responder(429, {"erro": "Demasiadas tentativas. Espera 15 minutos."})
            with ligar() as con:
                guardado = con.execute("SELECT senha FROM utilizadores WHERE id=?", (uid,)).fetchone()[0]
            if not confere(str(corpo.get("senha", "")), guardado):
                falhou(chave)
                return self.responder(403, {"erro": "Palavra-passe errada."})
            apagar_conta(uid)
            return self.responder(200, {"ok": True}, extra=self.biscoito("", 0))
        if partes == ["api", "importar"]:
            try:
                importar(uid, eu["nome"], corpo)
            except ValueError as e:
                return self.responder(400, {"erro": str(e)})
            return self.responder(200, {"ok": True})
        # ----- só para a conta principal -----
        if eu["admin"] and len(partes) == 4 and partes[:2] == ["api", "contas"] and partes[3] == "senha" and partes[2].isdigit():
            alvo = int(partes[2])
            if alvo == uid or not conta(alvo):
                return self.responder(404, {"erro": "Conta não encontrada"})
            temporaria = "-".join(secrets.token_hex(2) for _ in range(3))
            with _lock, ligar() as con:
                con.execute("UPDATE utilizadores SET senha=? WHERE id=?", (fazer_hash(temporaria), alvo))
                con.execute("DELETE FROM sessoes WHERE uid=?", (alvo,))
            return self.responder(200, {"ok": True, "senha": temporaria})
        self.responder(404, {"erro": "Não encontrado"})

    def entrar(self, nome, senha):
        ip = "ip:" + self.ip()
        if bloqueado(("nome:" + nome, MAX_FALHAS_NOME), (ip, MAX_FALHAS_IP)):
            return self.responder(429, {"erro": "Demasiadas tentativas erradas. Espera 15 minutos e tenta outra vez."})
        with ligar() as con:
            linha = con.execute("SELECT id, senha FROM utilizadores WHERE nome=?", (nome,)).fetchone()
        ok = confere(str(senha), linha[1] if linha else HASH_FALSO) and linha is not None
        if not ok:
            falhou("nome:" + nome, ip)
            return self.responder(403, {"erro": "Nome de utilizador ou palavra-passe errados."})
        limpar_falhas("nome:" + nome)
        token = nova_sessao(linha[0], self.headers.get("User-Agent"))
        return self.responder(200, {"ok": True}, extra=self.biscoito(token))

    def registar(self, nome, senha):
        primeira = num_contas() == 0
        if not primeira and not registos_abertos():
            return self.responder(403, {"erro": "A criação de contas novas está fechada. Pede a quem gere a BIGorna para a abrir."})
        chave = "registo:" + self.ip()
        with _flock:
            if len([t for t in _falhas.get(chave, []) if time.time() - t < 3600]) >= MAX_CONTAS_IP_HORA:
                return self.responder(429, {"erro": "Foram criadas demasiadas contas a partir daqui. Tenta mais tarde."})
        if not NOME_VALIDO.match(nome):
            return self.responder(400, {"erro": "O nome de utilizador deve ter 3 a 30 caracteres: letras sem acentos, números, ponto, hífen ou _."})
        erro = senha_valida(senha, nome)
        if erro:
            return self.responder(400, {"erro": erro})
        uid, primeira = criar_conta(nome, senha)
        if uid is None:
            return self.responder(409, {"erro": "Esse nome de utilizador já existe. Escolhe outro."})
        falhou(chave)  # conta para o limite de contas por hora
        token = nova_sessao(uid, self.headers.get("User-Agent"))
        return self.responder(200, {"ok": True, "primeira": primeira}, extra=self.biscoito(token))

    def do_PUT(self):
        url, partes = self.rota()
        s = self.utilizador()
        if not s:
            return self.responder(401, {"erro": "Sessão expirada"})
        uid = s[0]
        eu = conta(uid)
        if not eu:
            return self.responder(401, {"erro": "Sessão expirada"})
        try:
            corpo = self.corpo_json()
        except (ValueError, json.JSONDecodeError):
            return self.responder(400, {"erro": "JSON inválido"})
        if partes == ["api", "ativo"]:
            if corpo is not None and not isinstance(corpo, dict):
                return self.responder(400, {"erro": "Formato inválido"})
            gravar_ativo(uid, corpo)
            return self.responder(200, {"ok": True})
        if partes == ["api", "perfil"]:
            try:
                perfil = limpar_perfil(corpo)
            except ValueError as e:
                return self.responder(400, {"erro": str(e)})
            with _lock, ligar() as con:
                con.execute("UPDATE utilizadores SET perfil=? WHERE id=?", (json.dumps(perfil, ensure_ascii=False), uid))
            return self.responder(200, {"ok": True, "perfil": perfil})
        if partes == ["api", "registos"] and eu["admin"]:
            abertos = bool(isinstance(corpo, dict) and corpo.get("abertos"))
            with _lock, ligar() as con:
                con.execute("INSERT OR REPLACE INTO estado VALUES ('registos', ?)", ("1" if abertos else "0",))
            return self.responder(200, {"ok": True, "abertos": abertos})
        if len(partes) == 3 and partes[0] == "api" and partes[1] in COLECOES and ID_VALIDO.match(partes[2]):
            if not isinstance(corpo, dict):
                return self.responder(400, {"erro": "Formato inválido"})
            gravar(uid, partes[1], partes[2], corpo)
            return self.responder(200, {"ok": True})
        self.responder(404, {"erro": "Não encontrado"})

    def do_DELETE(self):
        url, partes = self.rota()
        s = self.utilizador()
        if not s:
            return self.responder(401, {"erro": "Sessão expirada"})
        uid = s[0]
        eu = conta(uid)
        if not eu:
            return self.responder(401, {"erro": "Sessão expirada"})
        if partes == ["api", "ativo"]:
            gravar_ativo(uid, None)
            return self.responder(200, {"ok": True})
        if eu["admin"] and len(partes) == 3 and partes[:2] == ["api", "contas"] and partes[2].isdigit():
            alvo = int(partes[2])
            if alvo == uid or not conta(alvo):
                return self.responder(404, {"erro": "Conta não encontrada"})
            apagar_conta(alvo)
            return self.responder(200, {"ok": True})
        if len(partes) == 3 and partes[0] == "api" and partes[1] in COLECOES and ID_VALIDO.match(partes[2]):
            apagar(uid, partes[1], partes[2])
            return self.responder(200, {"ok": True})
        self.responder(404, {"erro": "Não encontrado"})


def main():
    preparar()
    servidor = ThreadingHTTPServer(("0.0.0.0", PORTA), Pedido)
    n = num_contas()
    print(f"BIGorna a correr na porta {PORTA}. Dados em {BD}. Contas: {n}", flush=True)
    if n == 0:
        print("Ainda não há contas: a primeira conta criada fica com os dados que já existem.", flush=True)
    try:
        servidor.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
