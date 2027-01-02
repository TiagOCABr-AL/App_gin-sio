"""Arranque com o servidor em Rust e volta automática ao servidor de reserva, em Python (server.escolher_servidor)."""
import http.client
import json
import os
import shutil
import signal
import socket
import sqlite3
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
BINARIO = RAIZ / "bin" / "bigorna-servidor"


@unittest.skipUnless(os.access(BINARIO, os.X_OK), "falta bin/bigorna-servidor")
class TestArranque(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(prefix="bigorna-arranque-"))
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.site, self.dados = self.tmp / "site", self.tmp / "dados"
        (self.site / "bin").mkdir(parents=True)
        self.dados.mkdir()
        shutil.copy(RAIZ / "server.py", self.site)
        os.symlink(RAIZ / "static", self.site / "static")
        shutil.copy(BINARIO, self.site / "bin")
        self.procs = []
        self.addCleanup(self.parar)

    def parar(self):
        for p in self.procs:
            if p.poll() is None:
                p.kill()
            p.wait()
            p.stdout.close()

    def arrancar(self, **amb):
        """Como o systemd: python3 server.py. Devolve (processo, o que /api/saude responde)."""
        with socket.socket() as s:
            s.bind(("127.0.0.1", 0))
            self.porta = s.getsockname()[1]
        env = {k: v for k, v in os.environ.items() if not k.startswith("TREINOS_")}
        env |= {"TREINOS_DADOS": str(self.dados), "TREINOS_PORTA": str(self.porta), **amb}
        p = subprocess.Popen([sys.executable, str(self.site / "server.py")], env=env, text=True,
                             stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        self.procs.append(p)
        fim = time.monotonic() + 15
        while time.monotonic() < fim:
            try:
                return p, self.pedido("GET", "/api/saude")
            except OSError:
                if p.poll() is not None:
                    break
                time.sleep(0.03)
        self.fail(f"não arrancou: {p.stdout.read() if p.poll() is not None else 'sem resposta'}")

    def pedido(self, metodo, caminho, corpo=None, token=None):
        con = http.client.HTTPConnection("127.0.0.1", self.porta, timeout=5)
        h = {"Content-Type": "application/json"} | ({"Authorization": f"Bearer {token}"} if token else {})
        con.request(metodo, caminho, json.dumps(corpo) if corpo is not None else None, h)
        r = con.getresponse()
        j = json.loads(r.read())
        con.close()
        return j

    def terminar(self, p):
        p.send_signal(signal.SIGTERM)
        p.wait(10)
        return p.stdout.read()

    def test_usa_o_rust_no_mesmo_processo(self):
        p, saude = self.arrancar()
        self.assertEqual(saude.get("servidor"), "rust")
        # o systemd segue o PID original: o executável tem de ficar no lugar do Python
        self.assertEqual(Path(os.readlink(f"/proc/{p.pid}/exe")).name, "bigorna-servidor")
        self.assertEqual(len(json.loads((self.dados / "arranques-rust.json").read_text())), 1)
        self.terminar(p)
        self.assertEqual(p.returncode, 0)

    def test_opcao_para_ficar_no_python(self):
        p, saude = self.arrancar(TREINOS_SERVIDOR="python")
        self.assertNotIn("servidor", saude)
        self.assertIn("escolhido nas opções", self.terminar(p))

    def test_executavel_estragado_ou_em_falta(self):
        alvo = self.site / "bin" / "bigorna-servidor"
        for preparar, motivo in (
            (lambda: alvo.write_bytes(b"\x7fELF lixo"), "servidor em Rust"),       # não é um executável válido
            (lambda: alvo.write_text("#!/bin/sh\nkill -ILL $$\n"), "verificação"),  # processador sem suporte
            (lambda: alvo.chmod(0o644), "falta"),                                    # sem permissão
            (alvo.unlink, "falta"),
        ):
            preparar()
            p, saude = self.arrancar()
            self.assertTrue(saude["ok"])
            self.assertNotIn("servidor", saude)
            self.assertIn(motivo, self.terminar(p))

    def test_a_cair_seguidamente(self):
        # passa na verificação, mas cai logo a seguir a arrancar
        (self.site / "bin" / "bigorna-servidor").write_text('#!/bin/sh\n[ "$1" = --verificar ] && exit 0\nexit 9\n')
        for _ in range(3):
            with self.assertRaises(self.failureException):
                self.arrancar()
        p, saude = self.arrancar()  # o systemd volta a arrancar: à 4.ª fica o Python
        self.assertNotIn("servidor", saude)
        self.assertIn("caiu 3 vezes", self.terminar(p))
        # passados os 2 minutos volta a tentar o Rust
        marca = self.dados / "arranques-rust.json"
        marca.write_text(json.dumps([t - 130 for t in json.loads(marca.read_text())]))
        shutil.copy(BINARIO, self.site / "bin")
        _, saude = self.arrancar()
        self.assertEqual(saude.get("servidor"), "rust")

    def test_trocar_de_servidor_mantem_tudo(self):
        doc = {"id": "t1", "nome": "Peito", "inicio": 1_760_000_000_000, "exercicios": []}
        muda = lambda i, ts: {"colecao": "treinos", "id": i, "ts": ts, "dados": {**doc, "id": i}}
        p, _ = self.arrancar(TREINOS_SERVIDOR="python")
        tk = self.pedido("POST", "/api/registar", {"nome": "ana", "senha": "uma-senha-boa-1", "cliente": "android"})["token"]
        s1 = self.pedido("POST", "/api/sync", {"desde": 0, "mudancas": [muda("t1", 10)]}, tk)["seq"]
        self.terminar(p)
        p, saude = self.arrancar()
        self.assertEqual(saude.get("servidor"), "rust")
        s2 = self.pedido("POST", "/api/sync", {"desde": s1, "mudancas": [muda("t2", 11)]}, tk)["seq"]
        self.assertGreater(s2, s1)
        p.kill()  # corte de energia
        p.wait()
        p, _ = self.arrancar(TREINOS_SERVIDOR="python")
        r = self.pedido("POST", "/api/sync", {"desde": 0, "mudancas": []}, tk)
        self.assertEqual({m["id"] for m in r["mudancas"]}, {"t1", "t2"})
        self.assertEqual(r["seq"], s2)
        self.assertIn("token", self.pedido("POST", "/api/entrar", {"nome": "ana", "senha": "uma-senha-boa-1", "cliente": "android"}))
        self.terminar(p)
        with sqlite3.connect(self.dados / "treinos.db") as con:
            self.assertEqual(con.execute("PRAGMA integrity_check").fetchone()[0], "ok")
        con.close()


if __name__ == "__main__":
    unittest.main()
