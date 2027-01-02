#!/usr/bin/env python3
"""Servidor da aplicação BIGorna: arranque e servidor de reserva.

O servidor do dia a dia está em Rust (código em rust/servidor, executável em bin/). Este ficheiro é o que o
systemd arranca: confirma que o executável funciona e consegue ler a base de dados, e passa-lhe o serviço. Se algo
falhar, continua ele próprio a servir a aplicação, com os mesmos dados (ver escolher_servidor).

Só usa a biblioteca padrão do Python: não há nada para instalar.
Guarda tudo numa base de dados SQLite dentro da pasta de dados.

Cada pessoa tem a sua conta (nome de utilizador + palavra-passe) e só vê os
seus próprios dados. A primeira conta criada fica com os dados que já
existiam antes das contas e é a conta principal (pode gerir as outras).

Sincronização com a app Android (ver android/docs/PROTOCOLO.md): cada documento
tem um carimbo `ts` (ms, do dispositivo que o editou), `apagado` (tombstone) e
`seq` (contador por utilizador). `POST /api/sync` envia e recebe mudanças e
`GET /api/eventos` (Server-Sent Events) avisa quando há dados novos.

Variáveis de ambiente:
  TREINOS_PORTA   porta onde escuta (por omissão 8080)
  TREINOS_DADOS   pasta da base de dados (por omissão ./dados)
  TREINOS_PING    segundos entre pings no canal de eventos (por omissão 25)
  TREINOS_SERVIDOR  "python" = usar sempre este servidor em vez do servidor em Rust
"""
import contextlib
import hashlib
import hmac
import json
import mimetypes
import os
import re
import secrets
import select
import socket
import sqlite3
import subprocess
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
MAX_CORPO = 25 * 1024 * 1024
COLECOES = ("rotinas", "treinos", "exercicios", "medidas", "definicoes")
# Coleções sincronizadas: as cinco de sempre e "estado" (só o documento "ativo" = treino em curso).
# A tabela de "estado" chama-se "estados" porque "estado" já guarda as opções do servidor.
TABELAS = {**{c: c for c in COLECOES}, "estado": "estados"}
SYNC_MAX_MUDANCAS = 2000   # por pedido a /api/sync
SYNC_MAX_DEVOLVER = 5000   # documentos por resposta (o resto vem com "mais": true)
PING = float(os.environ.get("TREINOS_PING", "25"))
MAX_EVENTOS_CONTA, MAX_EVENTOS_TOTAL = 8, 64   # ligações abertas a /api/eventos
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
# Partilha dos treinos entre contas. Vale para quem ainda não escolheu; cada pessoa liga ou desliga a sua em Definições.
PARTILHA_INICIAL = True
TIPOS_SERIE = ("N", "A", "F", "D")
CAMPOS_SERIE = ("kg", "reps", "seg", "km", "min")

DADOS.mkdir(parents=True, exist_ok=True)
BD = DADOS / "treinos.db"
_lock = threading.Lock()


class _Con(sqlite3.Connection):
    """Ligação que, usada em `with`, grava (ou desfaz) e depois fecha."""

    def __exit__(self, *erro):
        try:
            return super().__exit__(*erro)
        finally:
            self.close()


def ligar():
    con = sqlite3.connect(BD, timeout=10, factory=_Con)
    con.execute("PRAGMA journal_mode=WAL")
    con.execute("PRAGMA foreign_keys=ON")
    return con


def colunas(con, tabela):
    return {r[1] for r in con.execute(f"PRAGMA table_info({tabela})")}


def _ddl_colecao(tabela):
    return (
        f"CREATE TABLE IF NOT EXISTS {tabela} (uid INTEGER NOT NULL, id TEXT NOT NULL, "
        "dados TEXT NOT NULL, atualizado REAL NOT NULL, ts REAL, apagado INTEGER NOT NULL DEFAULT 0, "
        "seq INTEGER, PRIMARY KEY (uid, id))"
    )


def _copia_seguranca(con, prefixo, motivo):
    copia = DADOS / time.strftime(f"{prefixo}-%Y-%m-%d-%H%M%S.db")
    destino = sqlite3.connect(copia)
    con.backup(destino)
    destino.close()
    print(f"Cópia de segurança {motivo}: {copia}", flush=True)


def preparar():
    novo = not BD.exists()
    con = ligar()
    tabelas = {r[0] for r in con.execute("SELECT name FROM sqlite_master WHERE type='table'")}
    antigas = [c for c in COLECOES if c in tabelas and "uid" not in colunas(con, c)]
    sem_sync = [c for c in COLECOES if c in tabelas and "seq" not in colunas(con, c)]
    # Antes de mexer na estrutura, guarda uma cópia intacta da base de dados.
    if antigas and not novo:
        _copia_seguranca(con, "treinos-antes-das-contas", "antes de criar as contas")
    elif (sem_sync or "ativos" in tabelas) and not novo:
        _copia_seguranca(con, "treinos-antes-da-sincronizacao", "antes de preparar a sincronização")
    con.isolation_level = None  # transação explícita: a migração aplica-se toda ou nada
    con.execute("BEGIN IMMEDIATE")
    try:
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
        # Partilha dos treinos com as outras contas: 1 = sim, 0 = não, vazio = ainda não escolheu (vale PARTILHA_INICIAL).
        if "partilha" not in colunas(con, "utilizadores"):
            con.execute("ALTER TABLE utilizadores ADD COLUMN partilha INTEGER")
        # Contador de sincronização de cada pessoa (cada documento gravado recebe o seguinte).
        con.execute("CREATE TABLE IF NOT EXISTS seqs (uid INTEGER PRIMARY KEY, valor INTEGER NOT NULL)")
        # Os dados que já existiam passam a pertencer ao utilizador n.º 1 (a primeira conta criada).
        for c in COLECOES:
            if c in antigas:
                con.execute(f"ALTER TABLE {c} RENAME TO {c}_antigo")
            con.execute(_ddl_colecao(c))
            if c in antigas:
                con.execute(f"INSERT INTO {c} (uid, id, dados, atualizado) SELECT 1, id, dados, atualizado FROM {c}_antigo")
                con.execute(f"DROP TABLE {c}_antigo")
            # Colunas da sincronização (bases de dados de antes da app Android).
            cols = colunas(con, c)
            if "ts" not in cols:
                con.execute(f"ALTER TABLE {c} ADD COLUMN ts REAL")
            if "apagado" not in cols:
                con.execute(f"ALTER TABLE {c} ADD COLUMN apagado INTEGER NOT NULL DEFAULT 0")
            if "seq" not in cols:
                con.execute(f"ALTER TABLE {c} ADD COLUMN seq INTEGER")
        con.execute(_ddl_colecao("estados"))
        agora = time.time()
        # Treino em curso de antes das contas (guardado em estado.ativo) -> utilizador n.º 1.
        linha = con.execute("SELECT valor FROM estado WHERE chave='ativo'").fetchone()
        if linha:
            con.execute(
                "INSERT OR REPLACE INTO estados (uid, id, dados, atualizado) VALUES (1, 'ativo', ?, ?)", (linha[0], agora)
            )
            con.execute("DELETE FROM estado WHERE chave='ativo'")
        # Tabela antiga dos treinos em curso -> coleção "estado", documento "ativo".
        if "ativos" in tabelas:
            con.execute(
                "INSERT OR IGNORE INTO estados (uid, id, dados, atualizado) SELECT uid, 'ativo', dados, ? FROM ativos", (agora,)
            )
            con.execute("DROP TABLE ativos")
        for t in TABELAS.values():
            con.execute(f"UPDATE {t} SET ts = CAST(atualizado * 1000 AS INTEGER) WHERE ts IS NULL")
            con.execute(f"CREATE INDEX IF NOT EXISTS {t}_uid_seq ON {t}(uid, seq)")
        _numerar(con)
        con.execute("CREATE INDEX IF NOT EXISTS sessoes_uid ON sessoes(uid)")
        con.execute("DELETE FROM estado WHERE chave='segredo'")  # da palavra-passe global antiga
        con.execute("DELETE FROM sessoes WHERE visto < ?", (time.time() - SESSAO_DIAS * 86400,))
        con.execute("COMMIT")
    except BaseException:
        con.execute("ROLLBACK")
        raise
    finally:
        con.close()


def _numerar(con):
    """Dá `seq` aos documentos que ainda não têm, por ordem de `atualizado`, e acerta os contadores."""
    sem = []
    for i, t in enumerate(TABELAS.values()):
        sem += [(uid, atual, i, rid, t) for uid, atual, rid in con.execute(f"SELECT uid, atualizado, rowid FROM {t} WHERE seq IS NULL")]
    maximos = {}
    for t in TABELAS.values():
        for uid, m in con.execute(f"SELECT uid, MAX(seq) FROM {t} WHERE seq IS NOT NULL GROUP BY uid"):
            maximos[uid] = max(maximos.get(uid, 0), m)
    for uid, valor in con.execute("SELECT uid, valor FROM seqs"):
        maximos[uid] = max(maximos.get(uid, 0), valor)
    for uid, _, _, rid, t in sorted(sem, key=lambda x: x[:4]):
        maximos[uid] = maximos.get(uid, 0) + 1
        con.execute(f"UPDATE {t} SET seq=? WHERE rowid=?", (maximos[uid], rid))
    for uid, valor in maximos.items():
        con.execute(
            "INSERT INTO seqs (uid, valor) VALUES (?, ?) ON CONFLICT(uid) DO UPDATE SET valor=MAX(valor, excluded.valor)",
            (uid, valor),
        )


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
        linha = con.execute("SELECT id, nome, admin, criado, perfil, partilha FROM utilizadores WHERE id=?", (uid,)).fetchone()
    if not linha:
        return None
    return {
        "id": linha[0], "nome": linha[1], "admin": bool(linha[2]), "criado": linha[3], "perfil": json.loads(linha[4] or "{}"),
        "partilha": PARTILHA_INICIAL if linha[5] is None else bool(linha[5]),
    }


def nova_sessao(uid, agente):
    token = secrets.token_urlsafe(32)
    agora = time.time()
    with _lock, ligar() as con:
        con.execute("INSERT INTO sessoes VALUES (?, ?, ?, ?, ?)", (hashlib.sha256(token.encode()).hexdigest(), uid, agora, agora, (agente or "")[:200]))
    return token


def sessao_ativa(th, uid):
    with ligar() as con:
        return con.execute("SELECT 1 FROM sessoes WHERE token=? AND uid=?", (th, uid)).fetchone() is not None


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
        for t in TABELAS.values():
            con.execute(f"DELETE FROM {t} WHERE uid=?", (uid,))
        con.execute("DELETE FROM seqs WHERE uid=?", (uid,))
        con.execute("DELETE FROM sessoes WHERE uid=?", (uid,))
        con.execute("DELETE FROM utilizadores WHERE id=?", (uid,))
    canal.avisar(uid)  # fecha os canais de eventos desta conta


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


# ---------- canal de eventos (avisa as apps quando os dados mudam) ----------
class Ligacao:
    def __init__(self, uid):
        self.uid = uid
        self.expulsa = False


class Canal:
    """Cada ligação a /api/eventos espera aqui; avisar(uid) acorda as dessa pessoa."""

    def __init__(self):
        self.cond = threading.Condition()
        self.geracao = {}   # uid -> n.º que muda sempre que há dados novos ou sessões terminadas
        self.ligacoes = {}  # uid -> [Ligacao], da mais antiga para a mais recente
        self.fechado = False

    def avisar(self, uid):
        with self.cond:
            self.geracao[uid] = self.geracao.get(uid, 0) + 1
            self.cond.notify_all()

    def entrar(self, uid):
        """Regista uma ligação nova; devolve None se o servidor já tem ligações a mais."""
        with self.cond:
            lista = self.ligacoes.setdefault(uid, [])
            if sum(len(v) for v in self.ligacoes.values()) >= MAX_EVENTOS_TOTAL and len(lista) < MAX_EVENTOS_CONTA:
                if not lista:
                    del self.ligacoes[uid]
                return None
            # Demasiadas ligações desta pessoa (p. ex. ligações mortas que ainda não deram erro):
            # a mais antiga dá lugar à nova.
            vivas = [x for x in lista if not x.expulsa]
            while len(vivas) >= MAX_EVENTOS_CONTA:
                vivas.pop(0).expulsa = True
            lig = Ligacao(uid)
            lista.append(lig)
            self.cond.notify_all()
            return lig

    def sair(self, lig):
        with self.cond:
            lista = self.ligacoes.get(lig.uid, [])
            if lig in lista:
                lista.remove(lig)
            if not lista:
                self.ligacoes.pop(lig.uid, None)

    def abertas(self, uid=None):
        with self.cond:
            if uid is None:
                return sum(len(v) for v in self.ligacoes.values())
            return len(self.ligacoes.get(uid, []))

    def esperar(self, lig, geracao, segundos):
        """Espera até haver novidades para esta pessoa (ou o tempo acabar); devolve a geração atual."""
        with self.cond:
            self.cond.wait_for(
                lambda: self.geracao.get(lig.uid, 0) != geracao or lig.expulsa or self.fechado, timeout=segundos
            )
            return self.geracao.get(lig.uid, 0)

    def fechar(self):
        with self.cond:
            self.fechado = True
            self.cond.notify_all()


canal = Canal()


# ---------- dados de cada pessoa ----------
def agora_ms():
    return int(time.time() * 1000)


def seq_atual(con, uid):
    linha = con.execute("SELECT valor FROM seqs WHERE uid=?", (uid,)).fetchone()
    return linha[0] if linha else 0


def escrever(con, uid, colecao, ident, dados, ts, apagado=False):
    """Grava um documento (ou tombstone) com o seq seguinte da pessoa. Chamar dentro de uma transação."""
    con.execute("INSERT INTO seqs (uid, valor) VALUES (?, 1) ON CONFLICT(uid) DO UPDATE SET valor = valor + 1", (uid,))
    seq = seq_atual(con, uid)
    corpo = "{}" if apagado else json.dumps(dados, ensure_ascii=False)
    con.execute(
        f"INSERT INTO {TABELAS[colecao]} (uid, id, dados, atualizado, ts, apagado, seq) VALUES (?, ?, ?, ?, ?, ?, ?) "
        "ON CONFLICT(uid, id) DO UPDATE SET dados=excluded.dados, atualizado=excluded.atualizado, "
        "ts=excluded.ts, apagado=excluded.apagado, seq=excluded.seq",
        (uid, ident, corpo, time.time(), ts, 1 if apagado else 0, seq),
    )
    return seq


def guardado(con, uid, colecao, ident):
    """(ts, apagado, seq) do documento guardado, ou None."""
    return con.execute(f"SELECT ts, apagado, seq FROM {TABELAS[colecao]} WHERE uid=? AND id=?", (uid, ident)).fetchone()


def ts_servidor(con, uid, colecao, ident):
    """Carimbo de uma escrita da app web: agora, mas nunca antes do que já está guardado
    (a web grava por ordem de chegada; um relógio adiantado noutro dispositivo não a pode esconder)."""
    linha = guardado(con, uid, colecao, ident)
    return max(agora_ms(), int(linha[0] or 0) + 1) if linha else agora_ms()


def treino_terminado(con, uid, ativo):
    """Verdadeiro se o treino em curso já está guardado em `treinos` (não deixa ressuscitá-lo)."""
    tid = ativo.get("id") if isinstance(ativo, dict) else None
    return isinstance(tid, str) and con.execute(
        "SELECT 1 FROM treinos WHERE uid=? AND id=? AND apagado=0", (uid, tid)
    ).fetchone() is not None


def tudo(uid):
    with ligar() as con:
        out = {}
        for c in COLECOES:
            out[c] = [json.loads(r[0]) for r in con.execute(f"SELECT dados FROM {c} WHERE uid=? AND apagado=0", (uid,))]
        linha = con.execute("SELECT dados FROM estados WHERE uid=? AND id='ativo' AND apagado=0", (uid,)).fetchone()
        out["ativo"] = json.loads(linha[0]) if linha else None
        out["agora"] = time.time()
        return out


# ---------- treinos partilhados entre contas ----------
def _serie_publica(s):
    fora = {"tipo": s["tipo"] if s.get("tipo") in TIPOS_SERIE else "N"}
    for k in CAMPOS_SERIE:
        if _numero(s.get(k)):
            fora[k] = s[k]
    return fora


def treino_publico(doc, pessoa, exercicios):
    """O que os outros veem de um treino. Só passa o que está aqui: notas, RPE, rotina e dados do corpo ficam de fora."""
    texto = lambda v, n: v[:n] if isinstance(v, str) else ""
    dicts = lambda v: [x for x in v if isinstance(x, dict)] if isinstance(v, list) else []
    lista = []
    for e in dicts(doc.get("exercicios")):
        if not isinstance(e.get("exId"), str):
            continue
        x = {"exId": e["exId"], "ss": e["ss"] if isinstance(e.get("ss"), str) else None}
        meu = exercicios.get(e["exId"])  # exercício criado por essa pessoa: quem vê não o tem na sua biblioteca
        if meu:
            x.update({k: texto(meu.get(k), 80) for k in ("nome", "grupo", "tipo")})
        x["series"] = [_serie_publica(s) for s in dicts(e.get("series")) if s.get("feito") is not False]
        lista.append(x)
    inicio, fim = doc["inicio"], doc.get("fim")
    return {
        "pessoa": pessoa, "id": texto(doc.get("id"), 80), "nome": texto(doc.get("nome"), 200), "inicio": inicio,
        "fim": fim if _numero(fim) else inicio, "prs": doc["prs"] if _numero(doc.get("prs")) else 0, "exercicios": lista,
    }


def partilhados(uid, antes, quantos):
    """Treinos terminados das outras contas que partilham, do mais recente para o mais antigo."""
    with ligar() as con:
        pessoas = {
            r[0]: (json.loads(r[2] or "{}").get("nome") or r[1])
            for r in con.execute(
                "SELECT id, nome, perfil FROM utilizadores WHERE id<>? AND COALESCE(partilha, ?)=1 ORDER BY id", (uid, int(PARTILHA_INICIAL))
            )
        }
        base = (
            "SELECT * FROM (SELECT t.uid AS uid, t.dados AS dados, CASE WHEN json_valid(t.dados) THEN json_extract(t.dados, '$.inicio') END AS ini "
            "FROM treinos t JOIN utilizadores u ON u.id=t.uid WHERE t.apagado=0 AND t.uid<>? AND COALESCE(u.partilha, ?)=1) "
            "WHERE typeof(ini) IN ('integer', 'real') AND ini<? "
        )
        args = (uid, int(PARTILHA_INICIAL), antes)
        # A página acaba num instante, não num número certo de treinos: dois que começaram ao mesmo tempo vêm juntos.
        corte = con.execute(base + "ORDER BY ini DESC LIMIT 1 OFFSET ?", args + (quantos - 1,)).fetchone()
        desde = corte[2] if corte else float("-inf")
        linhas = con.execute(base + "AND ini>=? ORDER BY ini DESC, uid", args + (desde,)).fetchall()
        mais = corte is not None and con.execute(base + "LIMIT 1", args[:2] + (desde,)).fetchone() is not None
        criados = {}
        for p in {r[0] for r in linhas}:
            criados[p] = {i: json.loads(d) for i, d in con.execute("SELECT id, dados FROM exercicios WHERE uid=? AND apagado=0", (p,))}
    return {
        "pessoas": [{"id": i, "nome": n} for i, n in pessoas.items()],
        "treinos": [treino_publico(json.loads(r[1]), r[0], criados[r[0]]) for r in linhas],
        "mais": mais,
    }


def gravar(uid, colecao, ident, doc):
    doc["id"] = ident
    with _lock, ligar() as con:
        escrever(con, uid, colecao, ident, doc, ts_servidor(con, uid, colecao, ident))
    canal.avisar(uid)


def apagar(uid, colecao, ident):
    with _lock, ligar() as con:
        linha = guardado(con, uid, colecao, ident)
        if linha and linha[1]:
            return  # já estava apagado
        escrever(con, uid, colecao, ident, None, ts_servidor(con, uid, colecao, ident), apagado=True)
    canal.avisar(uid)


def gravar_ativo(uid, doc):
    with _lock, ligar() as con:
        if doc is None:
            linha = guardado(con, uid, "estado", "ativo")
            if linha and linha[1]:
                return
            escrever(con, uid, "estado", "ativo", None, ts_servidor(con, uid, "estado", "ativo"), apagado=True)
        elif treino_terminado(con, uid, doc):
            return  # PUT atrasado de um treino que já foi terminado: ignora
        else:
            escrever(con, uid, "estado", "ativo", doc, ts_servidor(con, uid, "estado", "ativo"))
    canal.avisar(uid)


def importar(uid, nome, pacote):
    if isinstance(pacote, dict) and pacote.get("formato") == "treinos-v2":
        # cópia completa do servidor (feita todas as noites): usa só a parte desta conta
        pacote = next((c for c in pacote.get("contas", []) if c.get("nome") == nome), None)
        if pacote is None:
            raise ValueError("Esta cópia não tem dados da tua conta")
    elif not isinstance(pacote, dict) or pacote.get("formato") != "treinos-v1":
        raise ValueError("Ficheiro de cópia inválido")
    n = 0
    with _lock, ligar() as con:
        for c in COLECOES:
            for doc in pacote.get(c, []):
                if not isinstance(doc, dict):
                    continue
                ident = str(doc.get("id", ""))
                if not ID_VALIDO.match(ident):
                    continue
                escrever(con, uid, c, ident, doc, ts_servidor(con, uid, c, ident))
                n += 1
    if n:
        canal.avisar(uid)


def _numero(v):
    return isinstance(v, (int, float)) and not isinstance(v, bool) and v == v and abs(v) != float("inf")


def validar_sync(corpo):
    """Confere o pedido de /api/sync; devolve (desde, mudancas) ou levanta ValueError com a mensagem."""
    if not isinstance(corpo, dict):
        raise ValueError("Pedido inválido")
    desde = corpo.get("desde", 0)
    if not isinstance(desde, int) or isinstance(desde, bool) or desde < 0:
        raise ValueError("Pedido inválido: \"desde\" tem de ser um número inteiro")
    mudancas = corpo.get("mudancas", [])
    if mudancas is None:
        mudancas = []
    if not isinstance(mudancas, list):
        raise ValueError("Pedido inválido: \"mudancas\" tem de ser uma lista")
    if len(mudancas) > SYNC_MAX_MUDANCAS:
        raise ValueError(f"Demasiadas mudanças num pedido (máximo {SYNC_MAX_MUDANCAS})")
    limpas = []
    for i, m in enumerate(mudancas, 1):
        erro = f"Mudança n.º {i} inválida"
        if not isinstance(m, dict):
            raise ValueError(erro)
        colecao, ident, ts, apagado = m.get("colecao"), m.get("id"), m.get("ts"), m.get("apagado", False)
        if colecao not in TABELAS:
            raise ValueError(erro + ": coleção desconhecida")
        if not isinstance(ident, str) or not ID_VALIDO.match(ident) or (colecao == "estado" and ident != "ativo"):
            raise ValueError(erro + ": id inválido")
        if not _numero(ts) or ts < 0:
            raise ValueError(erro + ": ts inválido")
        if apagado in (0, 1) and not isinstance(apagado, float):
            apagado = bool(apagado)
        if not isinstance(apagado, bool):
            raise ValueError(erro + ": apagado inválido")
        dados = m.get("dados")
        if not apagado:
            if not isinstance(dados, dict):
                raise ValueError(erro + ": dados têm de ser um objeto")
            if colecao != "estado":
                dados["id"] = ident
        limpas.append((colecao, ident, ts, apagado, None if apagado else dados))
    return desde, limpas


def _ts_json(ts):
    ts = ts or 0
    return int(ts) if float(ts).is_integer() else ts


def _doc_sync(colecao, ident, dados, ts, apagado, seq):
    d = {"colecao": colecao, "id": ident, "ts": _ts_json(ts), "apagado": bool(apagado), "seq": seq}
    if not apagado:
        d["dados"] = json.loads(dados)
    return d


def sincronizar(uid, desde, mudancas):
    """Aplica as mudanças (last-write-wins pelo ts) numa só transação e devolve o que mudou desde `desde`."""
    aplicadas, rejeitadas = 0, []
    con = ligar()
    try:
        with _lock if mudancas else contextlib.nullcontext(), con:
            con.execute("BEGIN IMMEDIATE" if mudancas else "BEGIN")
            for colecao, ident, ts, apagado, dados in mudancas:
                linha = guardado(con, uid, colecao, ident)
                if linha and ts < (linha[0] or 0):
                    rejeitadas.append((colecao, ident))  # o servidor tem uma versão mais recente
                    continue
                if colecao == "estado" and not apagado and treino_terminado(con, uid, dados):
                    rejeitadas.append((colecao, ident))  # treino em curso que já foi terminado
                    continue
                escrever(con, uid, colecao, ident, dados, ts, apagado)
                aplicadas += 1
            atual = seq_atual(con, uid)
            if desde > atual:
                desde = 0  # a app conhece um contador que o servidor não tem (p. ex. cópia reposta): manda tudo
            uniao = " UNION ALL ".join(
                f"SELECT '{c}', id, dados, ts, apagado, seq FROM {t} WHERE uid=:uid AND seq>:desde" for c, t in TABELAS.items()
            )
            linhas = con.execute(f"{uniao} ORDER BY seq LIMIT :lim", {"uid": uid, "desde": desde, "lim": SYNC_MAX_DEVOLVER + 1}).fetchall()
            mais = len(linhas) > SYNC_MAX_DEVOLVER
            linhas = linhas[:SYNC_MAX_DEVOLVER]
            docs = [_doc_sync(*r) for r in linhas]
            # Para as mudanças rejeitadas, a app recebe a versão do servidor mesmo que já a conhecesse.
            vistos = {(d["colecao"], d["id"]) for d in docs}
            extra = []
            for colecao, ident in dict.fromkeys(rejeitadas):
                if (colecao, ident) in vistos:
                    continue
                r = con.execute(
                    f"SELECT id, dados, ts, apagado, seq FROM {TABELAS[colecao]} WHERE uid=? AND id=? AND seq<=?",
                    (uid, ident, desde),
                ).fetchone()
                if r:
                    extra.append(_doc_sync(colecao, *r))
    finally:
        con.close()
    if aplicadas:
        canal.avisar(uid)
    return {
        "seq": linhas[-1][5] if linhas else atual,
        "aplicadas": aplicadas,
        "rejeitadas": [{"colecao": c, "id": i} for c, i in rejeitadas],
        "mudancas": sorted(extra, key=lambda d: d["seq"]) + docs,
        "mais": mais,
        "agora": time.time(),
    }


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
        # App Android: "Authorization: Bearer <token>"; app web: cookie.
        auth = self.headers.get("Authorization", "")
        if auth[:7].lower() == "bearer ":
            return auth[7:].strip() or None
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
        if partes == ["api", "partilhados"]:
            q = parse_qs(url.query)
            try:
                antes, quantos = float(q.get("antes", ["inf"])[0]), int(q.get("n", ["30"])[0])
            except ValueError:
                return self.responder(400, {"erro": "Pedido inválido"})
            if antes != antes:
                return self.responder(400, {"erro": "Pedido inválido"})
            return self.responder(200, partilhados(uid, antes, max(1, min(100, quantos))))
        if partes == ["api", "eventos"]:
            return self.eventos(uid, s[1])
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
                        "(SELECT COUNT(*) FROM treinos t WHERE t.uid=u.id AND t.apagado=0), "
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
        if partes == ["api", "sync"] and int(self.headers.get("Content-Length") or 0) > MAX_CORPO:
            self.close_connection = True
            return self.responder(413, {"erro": "Pedido demasiado grande"})
        try:
            corpo = self.corpo_json()
        except (ValueError, json.JSONDecodeError):
            return self.responder(400, {"erro": "Pedido inválido"})
        if partes in (["api", "entrar"], ["api", "registar"]):
            if not isinstance(corpo, dict):
                return self.responder(400, {"erro": "Pedido inválido"})
            nome = str(corpo.get("nome", "")).strip().lower()
            senha = corpo.get("senha", "")
            # Com "cliente" (app Android) a resposta inclui o token, para usar em "Authorization: Bearer".
            self._com_token = bool(corpo.get("cliente"))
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
            canal.avisar(uid)
            return self.responder(200, {"ok": True}, extra=self.biscoito("", 0))
        if partes == ["api", "sair-outros"]:
            with _lock, ligar() as con:
                n = con.execute("DELETE FROM sessoes WHERE uid=? AND token<>?", (uid, th)).rowcount
            canal.avisar(uid)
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
            canal.avisar(uid)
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
        if partes == ["api", "sync"]:
            try:
                desde, mudancas = validar_sync(corpo)
            except ValueError as e:
                return self.responder(400, {"erro": str(e)})
            return self.responder(200, sincronizar(uid, desde, mudancas))
        # ----- só para a conta principal -----
        if eu["admin"] and len(partes) == 4 and partes[:2] == ["api", "contas"] and partes[3] == "senha" and partes[2].isdigit():
            alvo = int(partes[2])
            if alvo == uid or not conta(alvo):
                return self.responder(404, {"erro": "Conta não encontrada"})
            temporaria = "-".join(secrets.token_hex(2) for _ in range(3))
            with _lock, ligar() as con:
                con.execute("UPDATE utilizadores SET senha=? WHERE id=?", (fazer_hash(temporaria), alvo))
                con.execute("DELETE FROM sessoes WHERE uid=?", (alvo,))
            canal.avisar(alvo)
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
        resposta = {"ok": True, "token": token} if getattr(self, "_com_token", False) else {"ok": True}
        return self.responder(200, resposta, extra=self.biscoito(token))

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
        resposta = {"ok": True, "primeira": primeira}
        if getattr(self, "_com_token", False):
            resposta["token"] = token
        return self.responder(200, resposta, extra=self.biscoito(token))

    # ---------- canal de eventos (Server-Sent Events) ----------
    def ligacao_fechada(self):
        """Verdadeiro se o outro lado fechou a ligação (sem bloquear)."""
        try:
            pronto, _, _ = select.select([self.connection], [], [], 0)
            return bool(pronto) and self.connection.recv(1, socket.MSG_PEEK) == b""
        except (OSError, ValueError):
            return True

    def eventos(self, uid, th):
        if self.command == "HEAD":
            return self.responder(200, b"", "text/event-stream")
        lig = canal.entrar(uid)
        if lig is None:
            return self.responder(503, {"erro": "Demasiadas ligações abertas. Tenta mais tarde."}, extra={"Retry-After": "30"})
        self.close_connection = True
        try:
            # Sem Content-Length: a resposta fica aberta e cada evento segue logo (HTTP/1.0, fecha no fim).
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream")
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Accel-Buffering", "no")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.end_headers()
            geracao = canal.esperar(lig, None, 0)

            def enviar(texto):
                self.wfile.write(texto.encode())
                self.wfile.flush()

            with ligar() as con:
                enviado = seq_atual(con, uid)
            enviar(f"data: {json.dumps({'seq': enviado})}\n\n")
            ultimo = time.monotonic()
            while True:
                falta = PING - (time.monotonic() - ultimo)
                nova = canal.esperar(lig, geracao, max(0.0, min(1.0, falta)))
                if lig.expulsa or canal.fechado or self.ligacao_fechada():
                    break
                if nova != geracao:
                    geracao = nova
                    if not sessao_ativa(th, uid):
                        break  # saiu, mudou a palavra-passe ou a conta foi apagada
                    with ligar() as con:
                        seq = seq_atual(con, uid)
                    if seq != enviado:
                        enviado = seq
                        enviar(f"data: {json.dumps({'seq': seq})}\n\n")
                        ultimo = time.monotonic()
                if time.monotonic() - ultimo >= PING:
                    if not sessao_ativa(th, uid):
                        break
                    enviar(": ping\n\n")
                    ultimo = time.monotonic()
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError, socket.timeout):
            pass  # a app fechou a ligação
        finally:
            canal.sair(lig)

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
        if partes == ["api", "partilha"]:
            if not isinstance(corpo, dict) or not isinstance(corpo.get("ligada"), bool):
                return self.responder(400, {"erro": "Formato inválido"})
            with _lock, ligar() as con:
                con.execute("UPDATE utilizadores SET partilha=? WHERE id=?", (int(corpo["ligada"]), uid))
            return self.responder(200, {"ok": True, "partilha": corpo["ligada"]})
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


class Servidor(ThreadingHTTPServer):
    # Uma thread por pedido; as ligações de eventos ficam abertas, por isso as threads
    # não podem impedir o processo de terminar.
    daemon_threads = True
    block_on_close = False


# ---------- arranque ----------
BINARIO = AQUI / "bin" / "bigorna-servidor"
MAX_ARRANQUES, JANELA_ARRANQUES = 3, 120  # 3 arranques falhados em 2 minutos: fica o servidor de reserva


def escolher_servidor():
    """Passa o serviço para o servidor em Rust (o processo é substituído: esta função só regressa se não o puder usar).

    O servidor em Rust apaga `arranques-rust.json` ao fim de 20 s a funcionar. Se o ficheiro acumular 3 arranques em
    2 minutos é porque está a cair, e este servidor fica no lugar dele até ao próximo reinício.
    """
    if os.environ.get("TREINOS_SERVIDOR", "").strip().lower() == "python":
        return "escolhido nas opções"
    if not os.access(BINARIO, os.X_OK):
        return f"falta {BINARIO}"
    marca = DADOS / "arranques-rust.json"
    agora = time.time()
    try:
        anteriores = [t for t in json.loads(marca.read_text()) if 0 <= agora - t < JANELA_ARRANQUES]
    except (OSError, ValueError, TypeError):
        anteriores = []
    if len(anteriores) >= MAX_ARRANQUES:
        return f"o servidor em Rust caiu {len(anteriores)} vezes seguidas"
    ambiente = {**os.environ, "TREINOS_DADOS": str(DADOS), "TREINOS_PORTA": str(PORTA), "TREINOS_SITE": str(ESTATICOS)}
    try:
        r = subprocess.run([str(BINARIO), "--verificar"], env=ambiente, capture_output=True, text=True, timeout=60)
        if r.returncode != 0:
            return f"a verificação do servidor em Rust falhou ({r.returncode}): {r.stderr.strip()[-300:]}"
        marca.write_text(json.dumps([*anteriores, agora]))
        sys.stdout.flush()
        os.execve(BINARIO, [str(BINARIO)], ambiente)
    except (OSError, subprocess.SubprocessError) as e:
        return f"não consegui arrancar o servidor em Rust: {e}"


def main():
    motivo = escolher_servidor()
    print(f"A usar o servidor de reserva, em Python: {motivo}", flush=True)
    preparar()
    servidor = Servidor(("0.0.0.0", PORTA), Pedido)
    n = num_contas()
    print(f"BIGorna a correr na porta {PORTA}. Dados em {BD}. Contas: {n}", flush=True)
    if n == 0:
        print("Ainda não há contas: a primeira conta criada fica com os dados que já existem.", flush=True)
    try:
        servidor.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        canal.fechar()
        servidor.server_close()


if __name__ == "__main__":
    main()
