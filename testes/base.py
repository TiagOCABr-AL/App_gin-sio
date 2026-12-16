"""Utilitários dos testes: arranca o servidor verdadeiro numa thread, com uma pasta de dados temporária.

Correr, na pasta do projeto:  python3 -m unittest discover -s testes -v
"""
import http.client
import atexit
import json
import os
import shutil
import socket
import sys
import tempfile
import threading
import time
import unittest
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
_TMP = tempfile.mkdtemp(prefix="bigorna-testes-")
os.environ["TREINOS_DADOS"] = _TMP          # lido quando o server.py é importado
os.environ.setdefault("TREINOS_PING", "0.5")  # pings rápidos para os testes
sys.path.insert(0, str(RAIZ))

import server  # noqa: E402
import copia   # noqa: E402

SENHA = "senha-de-teste-123"

if not os.environ.get("TESTES_LOG"):  # TESTES_LOG=1 mostra os pedidos
    server.Pedido.log_message = lambda self, *a: None


def usar_pasta(pasta):
    """Aponta o servidor (e o copia.py) para outra pasta de dados."""
    pasta = Path(pasta)
    server.DADOS, server.BD = pasta, pasta / "treinos.db"
    copia.DADOS, copia.BD = pasta, pasta / "treinos.db"
    copia.PASTA, copia.ESTADO = pasta / "copias", pasta / "estado-copias.json"


class Cliente:
    """Cliente HTTP mínimo: guarda o token (Bearer) ou o cookie (como a app web)."""

    def __init__(self, porta, token=None, cookie=None):
        self.porta, self.token, self.cookie = porta, token, cookie

    def pedido(self, metodo, caminho, corpo=None, cabecalhos=None, tipo="application/json"):
        con = http.client.HTTPConnection("127.0.0.1", self.porta, timeout=30)
        h = dict(cabecalhos or {})
        if self.token:
            h["Authorization"] = "Bearer " + self.token
        if self.cookie:
            h["Cookie"] = "bigorna=" + self.cookie
        dados = None
        if metodo in ("POST", "PUT"):
            dados = json.dumps(corpo).encode()
            h["Content-Type"] = tipo
        con.request(metodo, caminho, body=dados, headers=h)
        r = con.getresponse()
        bruto = r.read()
        con.close()
        try:
            j = json.loads(bruto) if bruto else None
        except ValueError:
            j = bruto
        return r.status, j, r

    def sync(self, desde=0, mudancas=None, esperado=200):
        st, j, _ = self.pedido("POST", "/api/sync", {"desde": desde, "mudancas": mudancas or []})
        assert st == esperado, (st, j)
        return j


class Eventos:
    """Cliente SSE: lê o canal numa thread e guarda as linhas recebidas."""

    def __init__(self, porta, token):
        self.sock = socket.create_connection(("127.0.0.1", porta), timeout=10)
        self.sock.sendall(
            f"GET /api/eventos HTTP/1.1\r\nHost: x\r\nAuthorization: Bearer {token}\r\nAccept: text/event-stream\r\n\r\n".encode()
        )
        self.f = self.sock.makefile("rb")
        self.estado = self.f.readline().decode().strip()
        self.cabecalhos = {}
        while True:
            linha = self.f.readline().decode().strip()
            if not linha:
                break
            k, v = linha.split(":", 1)
            self.cabecalhos[k.strip().lower()] = v.strip()
        self.linhas = []
        self.fechado = threading.Event()
        self.cond = threading.Condition()
        threading.Thread(target=self._ler, daemon=True).start()

    def _ler(self):
        try:
            while True:
                linha = self.f.readline()
                if not linha:
                    break
                with self.cond:
                    self.linhas.append(linha.decode().rstrip("\n"))
                    self.cond.notify_all()
        except (OSError, ValueError):
            pass
        finally:
            self.fechado.set()
            with self.cond:
                self.cond.notify_all()

    def seqs(self):
        with self.cond:
            return [json.loads(l[6:])["seq"] for l in self.linhas if l.startswith("data: ")]

    def esperar(self, condicao, segundos=3.0):
        fim = time.monotonic() + segundos
        with self.cond:
            while not condicao():
                falta = fim - time.monotonic()
                if falta <= 0:
                    return False
                self.cond.wait(falta)
            return True

    def esperar_seq(self, seq, segundos=3.0):
        return self.esperar(lambda: any(s >= seq for s in self._seqs_sem_lock()), segundos)

    def _seqs_sem_lock(self):
        return [json.loads(l[6:])["seq"] for l in self.linhas if l.startswith("data: ")]

    def fechar(self):
        try:
            self.sock.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass
        self.sock.close()


class ServidorTeste(unittest.TestCase):
    """Cada classe de testes tem a sua pasta de dados e o seu servidor numa porta livre."""

    pasta_inicial = None  # função(pasta) que prepara uma base de dados antes de arrancar

    @classmethod
    def setUpClass(cls):
        cls.pasta = Path(tempfile.mkdtemp(prefix="bigorna-", dir=_TMP))
        usar_pasta(cls.pasta)
        if cls.pasta_inicial:
            cls.pasta_inicial(cls.pasta)
        server.canal = server.Canal()
        server.preparar()
        cls.srv = server.Servidor(("127.0.0.1", 0), server.Pedido)
        cls.porta = cls.srv.server_address[1]
        cls.thread = threading.Thread(target=cls.srv.serve_forever, kwargs={"poll_interval": 0.1}, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        server.canal.fechar()
        cls.srv.shutdown()
        cls.srv.server_close()
        cls.thread.join(5)

    def setUp(self):
        with server._flock:
            server._falhas.clear()

    def cliente(self, **kw):
        return Cliente(self.porta, **kw)

    def registar(self, nome, cliente=True):
        corpo = {"nome": nome, "senha": SENHA}
        if cliente:
            corpo["cliente"] = "android"
        st, j, r = self.cliente().pedido("POST", "/api/registar", corpo)
        self.assertEqual(st, 200, j)
        return j, r

    def conta_android(self, nome):
        j, _ = self.registar(nome)
        return self.cliente(token=j["token"])

    def entrar_android(self, nome):
        st, j, _ = self.cliente().pedido("POST", "/api/entrar", {"nome": nome, "senha": SENHA, "cliente": "android"})
        self.assertEqual(st, 200, j)
        return self.cliente(token=j["token"])

    def entrar_web(self, nome):
        st, j, r = self.cliente().pedido("POST", "/api/entrar", {"nome": nome, "senha": SENHA})
        self.assertEqual(st, 200, j)
        biscoito = r.getheader("Set-Cookie").split(";")[0].split("=", 1)[1]
        return self.cliente(cookie=biscoito)


def apagar_tudo():
    shutil.rmtree(_TMP, ignore_errors=True)


atexit.register(apagar_tudo)
