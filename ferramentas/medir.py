#!/usr/bin/env python3
"""Mede o servidor com um histórico parecido com um verdadeiro (138 treinos).

    python3 ferramentas/medir.py python            # o server.py
    python3 ferramentas/medir.py bin/bigorna-servidor   # o servidor em Rust
    ... --atraso 20     # junta 20 ms em cada sentido (telemóvel fora de casa, por Tailscale)

"antigo" = como a app 1.0 sincroniza (ligação nova em cada pedido, o evento só avisa e o outro telemóvel tem de ir
buscar os dados). "novo" = ligação aberta e dados dentro do evento (só existe no servidor em Rust).
Usa uma pasta temporária: nunca toca nos dados verdadeiros.
"""
import argparse
import http.client
import json
import os
import random
import socket
import statistics
import subprocess
import sys
import tempfile
import threading
import time
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
ap = argparse.ArgumentParser()
ap.add_argument("servidor")
ap.add_argument("--atraso", type=float, default=0, help="ms em cada sentido")
ap.add_argument("-n", type=int, default=40)
arg = ap.parse_args()


def porta_livre():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def treino(i, n_ex=6):
    random.seed(i)
    t0 = 1_700_000_000_000 + i * 200_000_000
    return {"id": f"t{i}", "nome": "Peito e tríceps", "rotinaId": "r1", "inicio": t0, "fim": t0 + 3_600_000, "notas": "", "prs": 1,
            "exercicios": [{"exId": f"b-exercicio-numero-{random.randrange(40)}", "nota": "", "ss": None, "descanso": 90,
                            "series": [{"tipo": "N", "feito": True, "kg": random.randrange(10, 200) / 2, "reps": random.randrange(5, 15)} for _ in range(4)]}
                           for _ in range(n_ex)]}


class Atraso:
    """Intermediário TCP que atrasa os dados (e o início da ligação) em cada sentido."""

    def __init__(self, destino, seg):
        self.destino, self.seg = destino, seg
        self.s = socket.create_server(("127.0.0.1", 0), backlog=64)
        self.porta = self.s.getsockname()[1]
        threading.Thread(target=self.aceitar, daemon=True).start()

    def aceitar(self):
        while True:
            c, _ = self.s.accept()
            threading.Thread(target=self.ligar, args=(c,), daemon=True).start()

    def ligar(self, c):
        time.sleep(2 * self.seg)  # aperto de mão do TCP: uma ida e volta
        d = socket.create_connection(("127.0.0.1", self.destino))
        for a, b in ((c, d), (d, c)):
            a.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            threading.Thread(target=self.passar, args=(a, b), daemon=True).start()

    def passar(self, a, b):
        import queue
        fila = queue.Queue()

        def escrever():
            while True:
                quando, dados = fila.get()
                time.sleep(max(0, quando - time.perf_counter()))
                try:
                    if not dados:
                        return b.shutdown(socket.SHUT_WR)
                    b.sendall(dados)
                except OSError:
                    return
        threading.Thread(target=escrever, daemon=True).start()
        while True:
            try:
                dados = a.recv(65536)
            except OSError:
                dados = b""
            fila.put((time.perf_counter() + self.seg, dados))
            if not dados:
                return


pasta = tempfile.mkdtemp(prefix="medir-")
porta = porta_livre()
amb = {**os.environ, "TREINOS_DADOS": pasta, "TREINOS_PORTA": str(porta), "TREINOS_SITE": str(RAIZ / "static"), "TREINOS_SERVIDOR": "python"}
cmd = [sys.executable, str(RAIZ / "server.py")] if arg.servidor == "python" else [str(Path(arg.servidor).resolve())]
rust = arg.servidor != "python"
t = time.perf_counter()
proc = subprocess.Popen(cmd, env=amb, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
while True:
    try:
        socket.create_connection(("127.0.0.1", porta), timeout=1).close()
        break
    except OSError:
        time.sleep(0.002)
print(f"arranque                                {1000 * (time.perf_counter() - t):8.1f} ms")
if arg.atraso:
    porta = Atraso(porta, arg.atraso / 1000).porta


def pedir(con, metodo, caminho, corpo=None, cab=None):
    con.request(metodo, caminho, body=None if corpo is None else json.dumps(corpo), headers={**H, **(cab or {})})
    return con.getresponse()


def novo():
    return http.client.HTTPConnection("127.0.0.1", porta, timeout=20)


def resumo(nome, ts):
    ts = sorted(1000 * x for x in ts)
    print(f"{nome:<38}  {statistics.median(ts):8.1f} ms  (95% abaixo de {ts[int(len(ts) * .95) - 1]:.1f})")


H = {"Content-Type": "application/json"}
r = pedir(novo(), "POST", "/api/registar", {"nome": "medir", "senha": "senha-de-teste", "cliente": "x"})
H["Authorization"] = "Bearer " + json.load(r)["token"]
muds = [{"colecao": "treinos", "id": f"t{i}", "ts": 1, "dados": treino(i)} for i in range(138)]
t = time.perf_counter()
seq = json.load(pedir(novo(), "POST", "/api/sync", {"desde": 0, "mudancas": muds}))["seq"]
print(f"enviar 138 treinos                      {1000 * (time.perf_counter() - t):8.1f} ms")


def varias(f, n=arg.n):
    out = []
    for _ in range(n):
        t = time.perf_counter()
        f()
        out.append(time.perf_counter() - t)
    return out


def dados(cab=None):
    global tamanho
    tamanho = len(pedir(novo(), "GET", "/api/dados", cab=cab).read())


resumo("abrir o site: todos os dados", varias(lambda: dados({"Accept-Encoding": "gzip"})))
print(f"  tamanho pela rede                     {tamanho / 1024:8.1f} KB")


class Ouvinte:
    def __init__(self, param=""):
        self.con = novo()
        self.r = pedir(self.con, "GET", "/api/eventos" + param)
        self.proximo()

    def proximo(self):
        while True:
            l = self.r.readline()
            if l.startswith(b"data: "):
                return json.loads(l[6:])


def antigo():
    """Telemóvel A marca uma série; conta até o telemóvel B ter os dados."""
    global seq
    o = Ouvinte()
    out = []
    for k in range(arg.n):
        t = time.perf_counter()
        corpo = {"desde": seq, "mudancas": [{"colecao": "estado", "id": "ativo", "ts": 1000 + k, "dados": {**treino(k), "id": "ativo1"}}]}
        threading.Thread(target=lambda: pedir(novo(), "POST", "/api/sync", corpo).read()).start()
        o.proximo()
        r = json.load(pedir(novo(), "POST", "/api/sync", {"desde": seq, "mudancas": []}))
        assert r["mudancas"][0]["ts"] == 1000 + k
        out.append(time.perf_counter() - t)
        seq = r["seq"]
        time.sleep(0.005)
    return out


def moderno():
    global seq
    o = Ouvinte(f"?dados=1&desde={seq}&disp=b")
    a = novo()
    out = []
    for k in range(arg.n):
        corpo = {"desde": seq, "eco": False, "mudancas": [{"colecao": "estado", "id": "ativo", "ts": 5000 + k, "dados": {**treino(k), "id": "ativo1"}}]}
        t = time.perf_counter()
        h = threading.Thread(target=lambda: pedir(a, "POST", "/api/sync", corpo, {"X-Dispositivo": "a"}).read())
        h.start()
        e = o.proximo()
        assert e["mudancas"][0]["ts"] == 5000 + k
        out.append(time.perf_counter() - t)
        h.join()
        seq = e["seq"]
    return out


resumo("de um telemóvel ao outro (antigo)", antigo())
if rust:
    resumo("de um telemóvel ao outro (novo)", moderno())
with open(f"/proc/{proc.pid}/status") as f:
    print("memória do servidor                    ", next(int(l.split()[1]) / 1024 for l in f if l.startswith("VmRSS")).__format__("8.1f"), "MB")
proc.terminate()
proc.wait(10)
