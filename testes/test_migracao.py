"""Migração automática em preparar(): bases de dados de antes das contas e de antes da sincronização."""
import json
import os
import sqlite3
import time
import unittest

from base import SENHA, ServidorTeste, server, copia, usar_pasta
import tempfile
from pathlib import Path

COLECOES = ("rotinas", "treinos", "exercicios", "medidas", "definicoes")


def bd_antes_das_contas(pasta):
    """Esquema original (uma só pessoa): coleções sem uid e o treino em curso em estado.ativo."""
    con = sqlite3.connect(pasta / "treinos.db")
    con.execute("CREATE TABLE estado (chave TEXT PRIMARY KEY, valor TEXT NOT NULL)")
    for c in COLECOES:
        con.execute(f"CREATE TABLE {c} (id TEXT PRIMARY KEY, dados TEXT NOT NULL, atualizado REAL NOT NULL)")
    con.execute("INSERT INTO rotinas VALUES ('r1', ?, 1000.5)", (json.dumps({"id": "r1", "nome": "Superior"}),))
    con.execute("INSERT INTO treinos VALUES ('t1', ?, 900)", (json.dumps({"id": "t1", "nome": "Velho"}),))
    con.execute("INSERT INTO medidas VALUES ('m1', ?, 1100)", (json.dumps({"id": "m1", "peso": 80}),))
    con.execute("INSERT INTO estado VALUES ('ativo', ?)", (json.dumps({"id": "a1", "nome": "Em curso"}),))
    con.execute("INSERT INTO estado VALUES ('segredo', 'xyz')")
    con.commit()
    con.close()


def bd_antes_da_sincronizacao(pasta):
    """Esquema com contas (DDL exato de antes da app Android)."""
    con = sqlite3.connect(pasta / "treinos.db")
    con.execute("CREATE TABLE IF NOT EXISTS estado (chave TEXT PRIMARY KEY, valor TEXT NOT NULL)")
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
    for c in COLECOES:
        con.execute(
            f"CREATE TABLE IF NOT EXISTS {c} (uid INTEGER NOT NULL, id TEXT NOT NULL, "
            "dados TEXT NOT NULL, atualizado REAL NOT NULL, PRIMARY KEY (uid, id))"
        )
    h = server.fazer_hash(SENHA)
    con.execute("INSERT INTO utilizadores VALUES (1, 'ana', ?, 1, 1.0, '{}')", (h,))
    con.execute("INSERT INTO utilizadores VALUES (2, 'rui', ?, 0, 2.0, '{}')", (h,))
    con.execute("INSERT INTO estado VALUES ('registos', '1')")
    docs = [
        ("treinos", 1, "t2", 2000.0), ("rotinas", 1, "r1", 1500.0), ("treinos", 1, "t1", 1000.0),
        ("definicoes", 1, "geral", 3000.0), ("medidas", 2, "m1", 500.0), ("exercicios", 2, "e1", 700.0),
    ]
    for c, uid, i, at in docs:
        con.execute(f"INSERT INTO {c} VALUES (?, ?, ?, ?)", (uid, i, json.dumps({"id": i, "x": at}), at))
    con.execute("INSERT INTO ativos VALUES (2, ?)", (json.dumps({"id": "w9", "nome": "Pernas"}),))
    con.commit()
    con.close()


class TestAntesDasContas(unittest.TestCase):
    def test_migra_e_e_idempotente(self):
        pasta = Path(tempfile.mkdtemp(prefix="pre-contas-", dir=os.environ["TREINOS_DADOS"]))
        usar_pasta(pasta)
        bd_antes_das_contas(pasta)
        server.preparar()
        copias = list(pasta.glob("treinos-antes-das-contas-*.db"))
        self.assertEqual(len(copias), 1)
        # a cópia está intacta (esquema antigo)
        c0 = sqlite3.connect(copias[0])
        self.assertNotIn("uid", {r[1] for r in c0.execute("PRAGMA table_info(rotinas)")})
        c0.close()
        con = sqlite3.connect(pasta / "treinos.db")
        tabelas = {r[0] for r in con.execute("SELECT name FROM sqlite_master WHERE type='table'")}
        self.assertNotIn("ativos", tabelas)
        self.assertIn("estados", tabelas)
        self.assertIn("seqs", tabelas)
        for c in COLECOES + ("estados",):
            self.assertTrue({"uid", "ts", "apagado", "seq"} <= {r[1] for r in con.execute(f"PRAGMA table_info({c})")}, c)
        # seq por ordem de "atualizado": t1 (900) < r1 (1000.5) < m1 (1100) < ativo (agora)
        linhas = {}
        for c in COLECOES + ("estados",):
            for uid, i, ts, apagado, seq in con.execute(f"SELECT uid, id, ts, apagado, seq FROM {c}"):
                linhas[i] = (uid, ts, apagado, seq)
        self.assertEqual([linhas[i][3] for i in ("t1", "r1", "m1", "ativo")], [1, 2, 3, 4])
        self.assertEqual(linhas["r1"], (1, 1000500.0, 0, 2))
        self.assertTrue(all(v[0] == 1 for v in linhas.values()))
        self.assertEqual(con.execute("SELECT valor FROM seqs WHERE uid=1").fetchone()[0], 4)
        self.assertEqual(json.loads(con.execute("SELECT dados FROM estados WHERE uid=1 AND id='ativo'").fetchone()[0])["id"], "a1")
        self.assertIsNone(con.execute("SELECT 1 FROM estado WHERE chave IN ('ativo','segredo')").fetchone())
        indices = {r[0] for r in con.execute("SELECT name FROM sqlite_master WHERE type='index'")}
        self.assertTrue({"rotinas_uid_seq", "estados_uid_seq", "sessoes_uid"} <= indices)
        antes = con.execute("SELECT * FROM rotinas").fetchall()
        con.close()
        # segunda vez: nada muda e não há cópia nova
        server.preparar()
        self.assertEqual(len(list(pasta.glob("treinos-antes-*.db"))), 1)
        con = sqlite3.connect(pasta / "treinos.db")
        self.assertEqual(con.execute("SELECT * FROM rotinas").fetchall(), antes)
        self.assertEqual(con.execute("SELECT valor FROM seqs WHERE uid=1").fetchone()[0], 4)
        con.close()


class TestAntesDaSincronizacao(ServidorTeste):
    pasta_inicial = staticmethod(bd_antes_da_sincronizacao)

    def test_0_copia_de_seguranca(self):
        copias = list(self.pasta.glob("treinos-antes-da-sincronizacao-*.db"))
        self.assertEqual(len(copias), 1)
        c0 = sqlite3.connect(copias[0])
        self.assertIn("ativos", {r[0] for r in c0.execute("SELECT name FROM sqlite_master WHERE type='table'")})
        c0.close()

    def test_0_seq_por_pessoa_e_ts(self):
        con = sqlite3.connect(self.pasta / "treinos.db")
        q = lambda c, i: con.execute(f"SELECT ts, seq, apagado FROM {c} WHERE id=?", (i,)).fetchone()
        # ana: t1 (1000) r1 (1500) t2 (2000) geral (3000)
        self.assertEqual([q("treinos", "t1")[1], q("rotinas", "r1")[1], q("treinos", "t2")[1], q("definicoes", "geral")[1]], [1, 2, 3, 4])
        # rui: m1 (500) e1 (700) ativo (agora)
        self.assertEqual([q("medidas", "m1")[1], q("exercicios", "e1")[1]], [1, 2])
        self.assertEqual(con.execute("SELECT seq FROM estados WHERE uid=2 AND id='ativo'").fetchone()[0], 3)
        self.assertEqual(q("treinos", "t1"), (1000000.0, 1, 0))
        self.assertEqual(dict(con.execute("SELECT uid, valor FROM seqs")), {1: 4, 2: 3})
        con.close()

    def test_web_e_sync_veem_os_dados_migrados(self):
        web = self.entrar_web("rui")
        st, d, _ = web.pedido("GET", "/api/dados")
        self.assertEqual(st, 200)
        self.assertEqual(d["ativo"], {"id": "w9", "nome": "Pernas"})
        self.assertEqual([x["id"] for x in d["medidas"]], ["m1"])
        app = self.entrar_android("rui")
        r = app.sync(0)
        self.assertEqual([(m["colecao"], m["id"], m["seq"]) for m in r["mudancas"]],
                         [("medidas", "m1", 1), ("exercicios", "e1", 2), ("estado", "ativo", 3)])
        self.assertEqual(r["mudancas"][0]["ts"], 500000)
        self.assertIsInstance(r["mudancas"][0]["ts"], int)
        self.assertEqual(r["seq"], 3)
        self.assertFalse(r["mais"])
        # a contagem de treinos da gestão de contas não conta os apagados
        ana = self.entrar_android("ana")
        ana.sync(0, [{"colecao": "treinos", "id": "t1", "ts": 2_000_000_000_000, "apagado": True}])
        st, contas, _ = ana.pedido("GET", "/api/contas")
        self.assertEqual({c["nome"]: c["treinos"] for c in contas}, {"ana": 1, "rui": 0})

    def test_copia_noturna_sem_tombstones_nem_ativo(self):
        ana = self.entrar_android("ana")
        ana.sync(0, [{"colecao": "rotinas", "id": "rx", "ts": 1, "dados": {"nome": "x"}},
                     {"colecao": "rotinas", "id": "rx", "ts": 2, "apagado": True}])
        pacote = copia.exportar()
        self.assertEqual(pacote["formato"], "treinos-v2")
        sec = {c["nome"]: c for c in pacote["contas"]}
        self.assertEqual([r["id"] for r in sec["ana"]["rotinas"]], ["r1"])  # sem o tombstone "rx"
        self.assertNotIn("ativo", sec["rui"])
        self.assertNotIn("estado", sec["rui"])
        destino = copia.copia_local()
        self.assertTrue(destino.exists())


class TestCopiaBdAntiga(unittest.TestCase):
    def test_exportar_bd_antes_das_contas(self):
        # o copia.py continua a ler uma base de dados que ainda não foi migrada
        pasta = Path(tempfile.mkdtemp(prefix="copia-antiga-", dir=os.environ["TREINOS_DADOS"]))
        usar_pasta(pasta)
        bd_antes_das_contas(pasta)
        pacote = copia.exportar()
        self.assertEqual(pacote["formato"], "treinos-v1")
        self.assertEqual([r["id"] for r in pacote["rotinas"]], ["r1"])


if __name__ == "__main__":
    unittest.main()
