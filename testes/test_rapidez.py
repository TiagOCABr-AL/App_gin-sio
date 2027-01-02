"""O que só o servidor em Rust tem: eventos com dados, sincronização sem eco, compressão, ETag e ligações abertas."""
import gzip
import http.client
import json
import time
import unittest

from base import RUST, SENHA, Eventos, ServidorTeste
from test_sync import doc

T0 = 1_765_794_200_000


@unittest.skipUnless(RUST, "só no servidor em Rust")
class TestEventosComDados(ServidorTeste):
    def test_evento_traz_o_documento(self):
        a = self.conta_android("ana")
        b = self.entrar_android("ana")
        web = self.entrar_web("ana")
        a.sync(0, [doc("rotinas", "r1", T0, nome="A")])
        ev = Eventos(self.porta, b.token, "?dados=1&desde=0&disp=tele-b")
        try:
            self.assertTrue(ev.esperar_seq(1))
            # o primeiro evento já traz o que faltava
            self.assertEqual(ev.eventos()[0], {"seq": 1, "desde": 0, "mudancas": [
                {"colecao": "rotinas", "id": "r1", "ts": T0, "apagado": False, "seq": 1, "dados": {"nome": "A", "id": "r1"}}]})
            a.sync(1, [doc("estado", "ativo", T0, id="w1"), doc("rotinas", "r1", T0 + 1, apagado=True)])
            self.assertTrue(ev.esperar_seq(3))
            e = ev.eventos()[1]
            self.assertEqual((e["desde"], e["seq"]), (1, 3))
            self.assertEqual([(m["colecao"], m["apagado"], m["seq"]) for m in e["mudancas"]], [("estado", False, 2), ("rotinas", True, 3)])
            # escritas da web: também com dados
            self.assertEqual(web.pedido("PUT", "/api/medidas/m1", {"peso": 70.5})[1], {"ok": True, "seq": 4})
            self.assertTrue(ev.esperar_seq(4))
            self.assertEqual(ev.eventos()[2]["mudancas"][0]["dados"], {"peso": 70.5, "id": "m1"})
            # o que este dispositivo gravou só traz o contador
            b.pedido("POST", "/api/sync", {"desde": 4, "mudancas": [doc("rotinas", "r2", T0, nome="B")]}, {"X-Dispositivo": "tele-b"})
            self.assertTrue(ev.esperar_seq(5))
            self.assertEqual(ev.eventos()[3], {"seq": 5, "desde": 4, "proprio": True})
        finally:
            ev.fechar()

    def test_ligacao_em_dia_e_importacao_grande(self):
        a = self.conta_android("rui")
        a.sync(0, [doc("rotinas", "r1", T0, nome="A")])
        ev = Eventos(self.porta, a.token, "?dados=1&desde=1")
        try:
            self.assertTrue(ev.esperar_seq(1))
            self.assertEqual(ev.eventos(), [{"seq": 1}])
            # grande demais para um evento: só o contador
            a.sync(1, [doc("treinos", f"t{i}", T0, notas="x" * 2000) for i in range(300)])
            self.assertTrue(ev.esperar_seq(301))
            self.assertEqual(ev.eventos()[1], {"seq": 301})
        finally:
            ev.fechar()
        ev = Eventos(self.porta, a.token, "?dados=1&desde=0")
        self.assertTrue(ev.esperar_seq(301))
        self.assertEqual(ev.eventos(), [{"seq": 301}])
        ev.fechar()

    def test_religar_substitui_a_ligacao_do_mesmo_dispositivo(self):
        a = self.conta_android("eva")
        e1 = Eventos(self.porta, a.token, "?dados=1&desde=0&disp=x1")
        self.assertTrue(e1.esperar_seq(0))
        e2 = Eventos(self.porta, a.token, "?dados=1&desde=0&disp=x1")
        self.assertTrue(e1.fechado.wait(2))
        self.assertTrue(e2.esperar_seq(0))
        self.assertFalse(e2.fechado.is_set())
        e1.fechar()
        e2.fechar()


@unittest.skipUnless(RUST, "só no servidor em Rust")
class TestSemEco(ServidorTeste):
    def sync(self, c, desde, muds):
        st, j, _ = c.pedido("POST", "/api/sync", {"desde": desde, "mudancas": muds, "eco": False})
        self.assertEqual(st, 200, j)
        return j

    def test_confirmadas(self):
        a = self.conta_android("ana")
        b = self.entrar_android("ana")
        b.sync(0, [doc("rotinas", "rb", T0, nome="de b")])
        r = self.sync(a, 0, [doc("rotinas", "ra", T0, nome="de a"), doc("medidas", "m", T0, apagado=True)])
        self.assertEqual(r["seq"], 3)
        self.assertEqual([m["id"] for m in r["mudancas"]], ["rb"])  # só o que a app não conhece
        self.assertEqual(r["confirmadas"], [{"colecao": "rotinas", "id": "ra", "ts": T0, "seq": 2},
                                            {"colecao": "medidas", "id": "m", "ts": T0, "seq": 3}])
        # rejeitada: vem a versão do servidor, e não conta como confirmada
        r = self.sync(a, 3, [doc("rotinas", "rb", T0 - 5, nome="velha")])
        self.assertEqual((r["aplicadas"], r["confirmadas"]), (0, []))
        self.assertEqual(r["mudancas"][0]["dados"]["nome"], "de b")
        self.assertEqual(r["rejeitadas"], [{"colecao": "rotinas", "id": "rb"}])
        # só receber
        self.assertEqual(self.sync(a, 3, [])["confirmadas"], [])

    def test_contador_reposto(self):
        a = self.conta_android("bia")
        self.sync(a, 0, [doc("rotinas", "r1", T0, nome="a")])
        r = self.sync(a, 999, [doc("rotinas", "r2", T0, nome="b")])
        self.assertEqual([m["id"] for m in r["mudancas"]], ["r1"])
        self.assertEqual([c["id"] for c in r["confirmadas"]], ["r2"])
        self.assertEqual(r["seq"], 2)


@unittest.skipUnless(RUST, "só no servidor em Rust")
class TestHttp(ServidorTeste):
    def test_ligacao_aberta_compressao_e_etag(self):
        a = self.conta_android("alda")
        a.sync(0, [doc("treinos", f"t{i}", T0, nome="Peito é às 2.ªs", kg=82.5) for i in range(50)])
        con = http.client.HTTPConnection("127.0.0.1", self.porta, timeout=5)
        h = {"Authorization": "Bearer " + a.token, "Accept-Encoding": "gzip"}
        con.request("GET", "/api/dados", headers=h)
        r = con.getresponse()
        self.assertEqual((r.version, r.getheader("Content-Encoding"), r.getheader("Cache-Control")), (11, "gzip", "no-store"))
        d = json.loads(gzip.decompress(r.read()))
        self.assertEqual((len(d["treinos"]), d["treinos"][0]["kg"], d["treinos"][0]["nome"], d["seq"]), (50, 82.5, "Peito é às 2.ªs", 50))
        sock = con.sock
        con.request("GET", "/app.js", headers=h)
        r = con.getresponse()
        corpo = r.read()
        self.assertIs(con.sock, sock)  # a mesma ligação
        self.assertEqual(r.getheader("Cache-Control"), "no-cache")
        self.assertGreater(len(gzip.decompress(corpo)), 100_000)
        con.request("GET", "/app.js", headers={**h, "If-None-Match": r.getheader("ETag")})
        r = con.getresponse()
        self.assertEqual((r.status, r.read()), (304, b""))
        con.request("GET", "/fonts/archivo.woff2")
        r = con.getresponse()
        self.assertEqual((r.status, r.getheader("Content-Type"), len(r.read())), (200, "font/woff2", 90104))
        con.close()

    def test_site_so_com_sessao_e_sem_fugas(self):
        c = self.cliente()
        st, _, r = c.pedido("GET", "/")
        self.assertEqual((st, r.getheader("Location")), (302, "/entrar.html"))
        self.assertEqual(c.pedido("GET", "/app.js")[0], 302)
        self.assertEqual(c.pedido("GET", "/entrar.html")[0], 200)
        for mau in ("/fonts/../../server.py", "/fonts/..%2f..%2fserver.py", "/fonts//etc/passwd", "/fonts/.git/config", "/fonts/"):
            self.assertEqual(c.pedido("GET", mau)[0], 404, mau)
        a = self.conta_android("amelia")
        self.assertEqual(a.pedido("GET", "/../server.py")[0], 404)
        self.assertEqual(a.pedido("GET", "/")[0], 200)

    def test_exportar_importar(self):
        a = self.conta_android("ana")
        a.sync(0, [doc("rotinas", "r1", T0, nome="A", kg=20.0), doc("estado", "ativo", T0, id="w")])
        st, exp, r = a.pedido("GET", "/api/exportar")
        self.assertEqual((st, exp["formato"], exp["conta"], exp["ativo"]), (200, "treinos-v1", "ana", {"id": "w"}))
        self.assertIn("bigorna-copia-", r.getheader("Content-Disposition"))
        b = self.conta_android("bela")
        self.assertEqual(b.pedido("POST", "/api/importar", exp)[0], 200)
        self.assertEqual(b.pedido("GET", "/api/dados")[1]["rotinas"], exp["rotinas"])


@unittest.skipUnless(RUST, "só no servidor em Rust")
class TestGestao(ServidorTeste):
    def test_gestao_de_contas(self):
        dona = self.conta_android("dona")
        self.assertTrue(dona.pedido("GET", "/api/conta")[1]["admin"])
        ana = self.conta_android("anabela")
        uid = ana.pedido("GET", "/api/conta")[1]["id"]
        self.assertEqual(ana.pedido("GET", "/api/contas")[0], 403)
        self.assertEqual(ana.pedido("PUT", "/api/perfil", {"nome": " Ana ", "altura": 165})[1], {"ok": True, "perfil": {"nome": "Ana", "altura": 165.0}})
        nova = dona.pedido("POST", f"/api/contas/{uid}/senha", None)[1]["senha"]
        self.assertRegex(nova, r"^[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}$")
        self.assertEqual(ana.pedido("GET", "/api/conta")[0], 401)
        self.assertEqual(self.cliente().pedido("POST", "/api/entrar", {"nome": "ANABELA ", "senha": nova})[0], 200)
        self.assertEqual(dona.pedido("PUT", "/api/registos", {"abertos": False})[1]["abertos"], False)
        self.assertEqual(self.cliente().pedido("POST", "/api/registar", {"nome": "ze.ninguem", "senha": SENHA})[0], 403)
        dona.pedido("PUT", "/api/registos", {"abertos": True})
        self.assertEqual(dona.pedido("DELETE", f"/api/contas/{uid}")[0], 200)
        self.assertEqual(dona.pedido("DELETE", f"/api/contas/{uid}")[0], 404)
        self.assertNotIn("anabela", [c["nome"] for c in dona.pedido("GET", "/api/contas")[1]])
        self.assertIn("fora_configurada", dona.pedido("GET", "/api/copias")[1])


if __name__ == "__main__":
    unittest.main()
