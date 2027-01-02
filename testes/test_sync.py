"""Autenticação por Bearer, POST /api/sync e convivência com os endpoints da app web."""
import json
import socket
import threading
import time
import unittest

from base import SENHA, ServidorTeste

T0 = 1_765_794_200_000  # ms


def doc(colecao, ident, ts, apagado=False, **dados):
    m = {"colecao": colecao, "id": ident, "ts": ts, "apagado": apagado}
    if not apagado:
        m["dados"] = dados
    return m


def por_id(resposta):
    return {(m["colecao"], m["id"]): m for m in resposta["mudancas"]}


class TestAutenticacao(ServidorTeste):
    def test_token_so_com_cliente(self):
        j, r = self.registar("admin1", cliente=False)
        self.assertNotIn("token", j)
        self.assertIn("bigorna=", r.getheader("Set-Cookie"))
        j, r = self.registar("bea")
        self.assertEqual(j["ok"], True)
        self.assertEqual(len(j["token"]), 43)
        self.assertIn("bigorna=" + j["token"], r.getheader("Set-Cookie"))
        st, j2, _ = self.cliente().pedido("POST", "/api/entrar", {"nome": "bea", "senha": SENHA})
        self.assertEqual(j2, {"ok": True})

    def test_bearer(self):
        app = self.conta_android("carla")
        st, eu, _ = app.pedido("GET", "/api/conta")
        self.assertEqual((st, eu["nome"]), (200, "carla"))
        st, j, _ = self.cliente(token="invalido").pedido("GET", "/api/conta")
        self.assertEqual((st, j), (401, {"erro": "Sessão expirada"}))
        st, j, _ = self.cliente().pedido("POST", "/api/sync", {"desde": 0})
        self.assertEqual((st, j), (401, {"erro": "Sessão expirada"}))
        # o cookie continua a funcionar
        web = self.entrar_web("carla")
        self.assertEqual(web.pedido("GET", "/api/conta")[0], 200)
        # sair com Bearer termina só essa sessão
        self.assertEqual(app.pedido("POST", "/api/sair", None)[0], 200)
        self.assertEqual(app.pedido("GET", "/api/conta")[0], 401)
        self.assertEqual(web.pedido("GET", "/api/conta")[0], 200)

    def test_limite_de_tentativas_igual(self):
        self.registar("duarte")
        for _ in range(5):
            st, j, _ = self.cliente().pedido("POST", "/api/entrar", {"nome": "duarte", "senha": "errada!!", "cliente": "android"})
            self.assertEqual(st, 403)
            self.assertNotIn("token", j)
        st, j, _ = self.cliente().pedido("POST", "/api/entrar", {"nome": "duarte", "senha": SENHA, "cliente": "android"})
        self.assertEqual(st, 429)
        self.assertNotIn("token", j)


class TestSync(ServidorTeste):
    def test_ida_e_volta(self):
        a = self.conta_android("sara")
        b = self.entrar_android("sara")
        r = a.sync(0, [doc("rotinas", "r1", T0, nome="Superior", id="outro"), doc("medidas", "m1", T0, peso=80)])
        self.assertEqual(r["aplicadas"], 2)
        self.assertEqual(r["seq"], 2)
        self.assertFalse(r["mais"])
        self.assertIsInstance(r["agora"], float)
        self.assertEqual(r["rejeitadas"], [])
        self.assertEqual(r["mudancas"], [
            {"colecao": "rotinas", "id": "r1", "ts": T0, "apagado": False, "seq": 1, "dados": {"nome": "Superior", "id": "r1"}},
            {"colecao": "medidas", "id": "m1", "ts": T0, "apagado": False, "seq": 2, "dados": {"peso": 80, "id": "m1"}},
        ])
        r = b.sync(0)
        self.assertEqual([m["id"] for m in r["mudancas"]], ["r1", "m1"])
        r = b.sync(2)
        self.assertEqual((r["mudancas"], r["seq"], r["aplicadas"]), ([], 2, 0))
        # outra pessoa não vê nada
        self.assertEqual(self.conta_android("tome").sync(0)["mudancas"], [])

    def test_lww(self):
        a = self.conta_android("ulisses")
        a.sync(0, [doc("rotinas", "r1", T0 + 100, nome="nova")])
        r = a.sync(1, [doc("rotinas", "r1", T0, nome="velha")])  # mais antiga: perde
        self.assertEqual(r["aplicadas"], 0)
        self.assertEqual(r["rejeitadas"], [{"colecao": "rotinas", "id": "r1"}])
        # a versão do servidor vem na resposta para a app corrigir a sua cópia
        self.assertEqual(r["mudancas"], [{"colecao": "rotinas", "id": "r1", "ts": T0 + 100, "apagado": False, "seq": 1, "dados": {"nome": "nova", "id": "r1"}}])
        self.assertEqual(r["seq"], 1)
        # empate: ganha a que chega depois
        r = a.sync(1, [doc("rotinas", "r1", T0 + 100, nome="empate")])
        self.assertEqual(r["aplicadas"], 1)
        self.assertEqual(por_id(r)[("rotinas", "r1")]["dados"]["nome"], "empate")
        # no mesmo pedido, aplicadas por ordem
        r = a.sync(2, [doc("medidas", "m", T0 + 5, peso=1), doc("medidas", "m", T0 + 1, peso=2), doc("medidas", "m", T0 + 9, peso=3)])
        self.assertEqual(r["aplicadas"], 2)
        self.assertEqual([m["dados"]["peso"] for m in r["mudancas"]], [3])

    def test_tombstones(self):
        a = self.conta_android("vasco")
        web = self.entrar_web("vasco")
        a.sync(0, [doc("treinos", "t1", T0, nome="A"), doc("treinos", "t2", T0, nome="B")])
        r = a.sync(2, [doc("treinos", "t1", T0 + 1, apagado=True)])
        self.assertEqual(r["mudancas"], [{"colecao": "treinos", "id": "t1", "ts": T0 + 1, "apagado": True, "seq": 3}])
        d = web.pedido("GET", "/api/dados")[1]
        self.assertEqual([t["id"] for t in d["treinos"]], ["t2"])
        st, exp, r_ = web.pedido("GET", "/api/exportar")
        self.assertEqual([t["id"] for t in exp["treinos"]], ["t2"])
        # um dispositivo atrasado não ressuscita o documento
        r = a.sync(3, [doc("treinos", "t1", T0, nome="A")])
        self.assertEqual(r["aplicadas"], 0)
        self.assertTrue(r["mudancas"][0]["apagado"])
        # tombstone de um documento que nunca existiu também fica guardado
        r = a.sync(3, [doc("rotinas", "nunca", T0, apagado=True)])
        self.assertEqual(r["aplicadas"], 1)
        r = a.sync(4, [doc("rotinas", "nunca", T0 - 1, nome="x")])
        self.assertEqual(r["aplicadas"], 0)
        # mas uma edição mais recente volta a criá-lo
        r = a.sync(4, [doc("treinos", "t1", T0 + 2, nome="A de novo")])
        self.assertEqual(r["aplicadas"], 1)
        self.assertEqual(sorted(t["id"] for t in web.pedido("GET", "/api/dados")[1]["treinos"]), ["t1", "t2"])

    def test_paginas(self):
        a = self.conta_android("wanda")
        total = 0
        for bloco in range(3):
            muds = [doc("medidas", f"m{bloco}-{i}", T0, peso=i) for i in range(2000)]
            r = a.sync(total, muds)
            self.assertEqual(r["aplicadas"], 2000)
            total += 2000
        self.assertEqual(len(r["mudancas"]), 2000)
        b = self.entrar_android("wanda")
        r = b.sync(0)
        self.assertTrue(r["mais"])
        self.assertEqual(len(r["mudancas"]), 5000)
        self.assertEqual(r["seq"], 5000)
        self.assertEqual([m["seq"] for m in r["mudancas"]], list(range(1, 5001)))
        r = b.sync(r["seq"])
        self.assertFalse(r["mais"])
        self.assertEqual(len(r["mudancas"]), 1000)
        self.assertEqual(r["seq"], 6000)
        # mudanças a mais num só pedido
        st, j, _ = a.pedido("POST", "/api/sync", {"desde": 0, "mudancas": [doc("medidas", "x", 1, peso=1)] * 2001})
        self.assertEqual(st, 400)
        self.assertIn("2000", j["erro"])

    def test_pedidos_invalidos(self):
        a = self.conta_android("xavier")
        casos = [
            [], {"desde": -1}, {"desde": "3"}, {"desde": True}, {"mudancas": {}},
            {"mudancas": [doc("outra", "x", 1, a=1)]},
            {"mudancas": [doc("rotinas", "com espaço", 1, a=1)]},
            {"mudancas": [doc("estado", "outro", 1, a=1)]},
            {"mudancas": [doc("rotinas", "r", "1", a=1)]},
            {"mudancas": [doc("rotinas", "r", True, a=1)]},
            {"mudancas": [{"colecao": "rotinas", "id": "r", "ts": 1, "dados": [1]}]},
            {"mudancas": [{"colecao": "rotinas", "id": "r", "ts": 1}]},
            {"mudancas": [{"colecao": "rotinas", "id": "r", "ts": 1, "apagado": "sim"}]},
            {"mudancas": [doc("rotinas", "ok", 1, a=1), "x"]},
        ]
        for corpo in casos:
            st, j, _ = a.pedido("POST", "/api/sync", corpo)
            self.assertEqual(st, 400, corpo)
            self.assertIn("erro", j)
        # nada foi aplicado (nem a primeira mudança válida do último caso)
        self.assertEqual(a.sync(0)["mudancas"], [])
        # Content-Type obrigatório
        st, j, _ = a.pedido("POST", "/api/sync", {"desde": 0}, tipo="text/plain")
        self.assertEqual((st, j), (400, {"erro": "Pedido inválido"}))
        # sem "mudancas" nem "desde": é só um pull
        st, j, _ = a.pedido("POST", "/api/sync", {})
        self.assertEqual(st, 200)
        # apagado pode vir sem dados, e 0/1 valem como falso/verdadeiro
        r = a.sync(0, [{"colecao": "rotinas", "id": "z", "ts": 5, "apagado": 1}])
        self.assertEqual(r["aplicadas"], 1)

    def test_corpo_demasiado_grande(self):
        a = self.conta_android("yara")
        s = socket.create_connection(("127.0.0.1", self.porta), timeout=10)
        s.sendall((f"POST /api/sync HTTP/1.1\r\nHost: x\r\nAuthorization: Bearer {a.token}\r\n"
                   f"Content-Type: application/json\r\nContent-Length: {26 * 1024 * 1024}\r\n\r\n").encode())
        resposta = s.makefile("rb").read().decode()
        s.close()
        self.assertTrue(resposta.split(" ", 1)[1].startswith("413"), resposta[:40])
        self.assertIn('"Pedido demasiado grande"', resposta)

    def test_desde_maior_que_o_servidor(self):
        # p. ex. o servidor foi reposto de uma cópia antiga: a app recebe tudo outra vez
        a = self.conta_android("zeca")
        a.sync(0, [doc("rotinas", "r1", T0, nome="a")])
        r = a.sync(999)
        self.assertEqual([m["id"] for m in r["mudancas"]], ["r1"])
        self.assertEqual(r["seq"], 1)


class TestTreinoEmCurso(ServidorTeste):
    def test_regra_do_treino_ressuscitado(self):
        a = self.conta_android("ines")
        a.sync(0, [doc("treinos", "w1", T0, nome="Feito", inicio=T0)])
        r = a.sync(1, [doc("estado", "ativo", T0 + 50, id="w1", nome="Feito")])
        self.assertEqual(r["aplicadas"], 0)
        self.assertEqual(r["rejeitadas"], [{"colecao": "estado", "id": "ativo"}])
        # o servidor não força dados.id no estado; um treino novo é aceite
        r = a.sync(1, [doc("estado", "ativo", T0 + 60, id="w2", nome="Novo")])
        self.assertEqual(r["aplicadas"], 1)
        self.assertEqual(por_id(r)[("estado", "ativo")]["dados"], {"id": "w2", "nome": "Novo"})
        # um treino apagado já não bloqueia
        a.sync(2, [doc("treinos", "w1", T0 + 70, apagado=True)])
        r = a.sync(3, [doc("estado", "ativo", T0 + 80, id="w1")])
        self.assertEqual(r["aplicadas"], 1)

    def test_terminar_num_so_sync(self):
        a = self.conta_android("joana")
        b = self.entrar_android("joana")
        web = self.entrar_web("joana")
        r = a.sync(0, [doc("estado", "ativo", T0, id="w5", nome="Pernas", inicio=T0)])
        self.assertEqual(web.pedido("GET", "/api/dados")[1]["ativo"]["id"], "w5")
        r = a.sync(r["seq"], [doc("treinos", "w5", T0 + 1000, id="w5", nome="Pernas", inicio=T0, fim=T0 + 1000),
                              doc("estado", "ativo", T0 + 1000, apagado=True)])
        self.assertEqual(r["aplicadas"], 2)
        self.assertEqual([(m["colecao"], m["apagado"]) for m in r["mudancas"]], [("treinos", False), ("estado", True)])
        d = web.pedido("GET", "/api/dados")[1]
        self.assertIsNone(d["ativo"])
        self.assertEqual([t["id"] for t in d["treinos"]], ["w5"])
        # o outro telemóvel ainda tinha o treino aberto e envia uma alteração (com ts mais recente)
        r = b.sync(1, [doc("estado", "ativo", T0 + 5000, id="w5", nome="Pernas")])
        self.assertEqual(r["aplicadas"], 0)
        self.assertEqual(r["rejeitadas"], [{"colecao": "estado", "id": "ativo"}])
        self.assertEqual({(m["colecao"], m["apagado"]) for m in r["mudancas"]}, {("treinos", False), ("estado", True)})
        # mesmo que já conhecesse tudo, recebe o tombstone do estado para corrigir
        r = b.sync(3, [doc("estado", "ativo", T0 + 6000, id="w5", nome="Pernas")])
        self.assertEqual(r["mudancas"], [{"colecao": "estado", "id": "ativo", "ts": T0 + 1000, "apagado": True, "seq": 3}])
        self.assertEqual(r["seq"], 3)
        # e a app web também não o consegue ressuscitar com um PUT atrasado
        self.assertEqual(web.pedido("PUT", "/api/ativo", {"id": "w5", "nome": "Pernas"})[:2], (200, {"ok": True}))
        self.assertIsNone(web.pedido("GET", "/api/dados")[1]["ativo"])


class TestAppWeb(ServidorTeste):
    def test_escritas_da_web_chegam_ao_sync(self):
        a = self.conta_android("kiko")
        web = self.entrar_web("kiko")
        self.assertEqual(web.pedido("PUT", "/api/rotinas/r1", {"nome": "Web", "id": "x"})[:2], (200, {"ok": True}))
        r = a.sync(0)
        m = por_id(r)[("rotinas", "r1")]
        self.assertEqual(m["dados"], {"nome": "Web", "id": "r1"})
        self.assertAlmostEqual(m["ts"], time.time() * 1000, delta=5000)
        self.assertIsInstance(m["ts"], int)
        desde = r["seq"]
        web.pedido("DELETE", "/api/rotinas/r1")
        web.pedido("PUT", "/api/ativo", {"id": "w1", "nome": "Peito"})
        r = a.sync(desde)
        self.assertEqual([(m["colecao"], m["id"], m["apagado"]) for m in r["mudancas"]],
                         [("rotinas", "r1", True), ("estado", "ativo", False)])
        self.assertEqual(r["mudancas"][1]["dados"], {"id": "w1", "nome": "Peito"})
        desde = r["seq"]
        web.pedido("DELETE", "/api/ativo")
        r = a.sync(desde)
        self.assertEqual([(m["colecao"], m["apagado"]) for m in r["mudancas"]], [("estado", True)])
        # apagar o que já está apagado não gera mudanças novas
        web.pedido("DELETE", "/api/ativo")
        web.pedido("DELETE", "/api/rotinas/r1")
        self.assertEqual(a.sync(r["seq"])["mudancas"], [])
        # PUT /api/ativo com null também apaga
        web.pedido("PUT", "/api/ativo", {"id": "w2"})
        web.pedido("PUT", "/api/ativo", None)
        self.assertIsNone(web.pedido("GET", "/api/dados")[1]["ativo"])

    def test_web_ganha_a_relogio_adiantado(self):
        # um dispositivo com o relógio adiantado gravou com ts no futuro; a web grava depois e tem de ganhar
        a = self.conta_android("lara")
        web = self.entrar_web("lara")
        futuro = int(time.time() * 1000) + 3_600_000
        a.sync(0, [doc("rotinas", "r1", futuro, nome="android")])
        web.pedido("PUT", "/api/rotinas/r1", {"nome": "web"})
        r = a.sync(1)
        self.assertEqual(r["mudancas"][0]["dados"]["nome"], "web")
        self.assertGreater(r["mudancas"][0]["ts"], futuro)

    def test_sync_chega_a_web(self):
        a = self.conta_android("miguel")
        web = self.entrar_web("miguel")
        a.sync(0, [doc("exercicios", "e1", T0, nome="Supino"), doc("definicoes", "geral", T0, tema="escuro"),
                   doc("estado", "ativo", T0, id="w3", nome="Costas")])
        d = web.pedido("GET", "/api/dados")[1]
        self.assertEqual(d["exercicios"], [{"nome": "Supino", "id": "e1"}])
        self.assertEqual(d["definicoes"], [{"tema": "escuro", "id": "geral"}])
        self.assertEqual(d["ativo"], {"id": "w3", "nome": "Costas"})
        self.assertNotIn("estado", d)

    def test_importar(self):
        a = self.conta_android("nuno")
        web = self.entrar_web("nuno")
        a.sync(0, [doc("treinos", "t1", T0, nome="velho")])
        pacote = {"formato": "treinos-v1", "treinos": [{"id": "t1", "nome": "importado"}, {"id": "t2"}, {"id": "mau id"}, 5],
                  "ativo": {"id": "zz"}}
        self.assertEqual(web.pedido("POST", "/api/importar", pacote)[:2], (200, {"ok": True}))
        r = a.sync(1)
        self.assertEqual([(m["id"], m["seq"]) for m in r["mudancas"]], [("t1", 2), ("t2", 3)])
        self.assertEqual(r["mudancas"][0]["dados"]["nome"], "importado")
        self.assertIsNone(web.pedido("GET", "/api/dados")[1]["ativo"])
        st, j, _ = web.pedido("POST", "/api/importar", {"formato": "x"})
        self.assertEqual((st, j), (400, {"erro": "Ficheiro de cópia inválido"}))

    def test_apagar_conta(self):
        if self.cliente().pedido("GET", "/api/registo")[1]["primeira"]:
            self.conta_android("dono")  # a primeira conta é a principal e não pode ser apagada
        a = self.conta_android("olga")
        a.sync(0, [doc("estado", "ativo", T0, id="w"), doc("rotinas", "r", T0, n=1)])
        uid = a.pedido("GET", "/api/conta")[1]["id"]
        st, j, _ = a.pedido("POST", "/api/apagar-conta", {"senha": SENHA})
        self.assertEqual((st, j), (200, {"ok": True}))
        con = self.bd()
        for t in ("estados", "rotinas", "seqs"):
            self.assertEqual(con.execute(f"SELECT COUNT(*) FROM {t} WHERE uid=?", (uid,)).fetchone()[0], 0, t)
        con.close()
        self.assertEqual(a.pedido("POST", "/api/sync", {})[0], 401)


class TestConcorrencia(ServidorTeste):
    def test_dois_clientes_ao_mesmo_tempo(self):
        a = self.conta_android("pedro")
        b = self.entrar_android("pedro")
        erros, respostas = [], {}

        def trabalhar(nome, cli):
            try:
                desde = 0
                for lote in range(10):
                    muds = [doc("medidas", f"{nome}-{lote}-{i}", T0 + lote, peso=i) for i in range(50)]
                    muds.append(doc("definicoes", "geral", T0 + lote, quem=nome))
                    r = cli.sync(desde, muds)
                    desde = r["seq"]
                    respostas.setdefault(nome, []).append(r)
            except Exception as e:  # noqa: BLE001
                erros.append(e)

        ts = [threading.Thread(target=trabalhar, args=(n, c)) for n, c in (("a", a), ("b", b))]
        for t in ts:
            t.start()
        for t in ts:
            t.join(60)
        self.assertEqual(erros, [])
        final = a.sync(0)
        seqs = [m["seq"] for m in final["mudancas"]]
        self.assertEqual(len(seqs), len(set(seqs)))
        self.assertEqual(len([m for m in final["mudancas"] if m["colecao"] == "medidas"]), 1000)
        # o contador avançou exatamente uma vez por mudança aplicada; as de "geral" com ts mais
        # antigo que a do outro cliente são rejeitadas (LWW), as medidas entram todas
        aplicadas = sum(r["aplicadas"] for rs in respostas.values() for r in rs)
        rejeitadas = sum(len(r["rejeitadas"]) for rs in respostas.values() for r in rs)
        self.assertEqual(final["seq"], aplicadas)
        self.assertEqual(aplicadas + rejeitadas, 1020)
        self.assertTrue(all(x["id"] == "geral" for rs in respostas.values() for r in rs for x in r["rejeitadas"]))
        geral = [m for m in final["mudancas"] if m["id"] == "geral"][0]
        self.assertEqual(geral["ts"], T0 + 9)
        # cada resposta trouxe as suas próprias mudanças (para confirmar)
        for nome, rs in respostas.items():
            for lote, r in enumerate(rs):
                ids = {m["id"] for m in r["mudancas"]}
                self.assertTrue({f"{nome}-{lote}-{i}" for i in range(50)} <= ids)


if __name__ == "__main__":
    unittest.main()
