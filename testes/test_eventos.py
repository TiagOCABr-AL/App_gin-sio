"""GET /api/eventos (Server-Sent Events): aviso inicial, avisos ao vivo, ping, fecho e limites."""
import threading
import time
import unittest

from base import RUST, SENHA, Eventos, ServidorTeste, server

T0 = 1_765_794_200_000


def mud(ident, ts=T0, **dados):
    return {"colecao": "rotinas", "id": ident, "ts": ts, "dados": dados or {"n": 1}}


class TestEventos(ServidorTeste):
    def esperar_abertas(self, uid, n, segundos=3.0):
        fim = time.monotonic() + segundos
        while time.monotonic() < fim:
            if self.abertas(uid) == n:
                return True
            time.sleep(0.05)
        return self.abertas(uid) == n

    def uid(self, cli):
        return cli.pedido("GET", "/api/conta")[1]["id"]

    def test_inicial_aviso_e_ping(self):
        a = self.conta_android("rita")
        b = self.entrar_android("rita")
        a.sync(0, [mud("r1")])
        ev = Eventos(self.porta, a.token)
        try:
            self.assertTrue(ev.estado.split(" ", 1)[1].startswith("200"), ev.estado)
            self.assertEqual(ev.cabecalhos["content-type"], "text/event-stream")
            self.assertEqual(ev.cabecalhos["cache-control"], "no-store")
            self.assertEqual(ev.cabecalhos["x-accel-buffering"], "no")
            self.assertNotIn("content-length", ev.cabecalhos)
            self.assertTrue(ev.esperar(lambda: ev.linhas[:2] == ['data: {"seq": 1}', ""], 2), ev.linhas)
            # mudança vinda de outro dispositivo: aviso em menos de 1 s
            t = time.monotonic()
            r = b.sync(1, [mud("r2")])
            self.assertTrue(ev.esperar_seq(r["seq"], 1.0), ev.linhas)
            self.assertLess(time.monotonic() - t, 1.0)
            # escrita da app web também avisa
            web = self.entrar_web("rita")
            web.pedido("PUT", "/api/ativo", {"id": "w1"})
            self.assertTrue(ev.esperar_seq(3, 1.0), ev.linhas)
            # ping (TREINOS_PING=0.5 nos testes)
            self.assertTrue(ev.esperar(lambda: ": ping" in ev.linhas, 2), ev.linhas)
            # um pull sem mudanças não gera aviso
            n = len(ev.seqs())
            b.sync(3)
            time.sleep(0.3)
            self.assertEqual(len(ev.seqs()), n)
            self.assertEqual(ev.seqs(), sorted(set(ev.seqs())))
        finally:
            ev.fechar()

    def test_so_avisa_a_propria_pessoa(self):
        a = self.conta_android("sofia")
        outro = self.conta_android("tiago")
        ev = Eventos(self.porta, a.token)
        try:
            self.assertTrue(ev.esperar(lambda: len(ev.seqs()) == 1, 2))
            outro.sync(0, [mud("x")])
            time.sleep(0.4)
            self.assertEqual(ev.seqs(), [0])
        finally:
            ev.fechar()

    def test_fecho_limpa_a_ligacao(self):
        a = self.conta_android("vera")
        uid = self.uid(a)
        antes = threading.active_count()
        evs = [Eventos(self.porta, a.token) for _ in range(3)]
        self.assertTrue(self.esperar_abertas(uid, 3))
        for ev in evs:
            ev.fechar()
        self.assertTrue(self.esperar_abertas(uid, 0, 3.0), self.abertas(uid))
        # as threads do servidor terminam (sem fugas)
        fim = time.monotonic() + 3
        while not RUST and threading.active_count() > antes and time.monotonic() < fim:
            time.sleep(0.05)
        if not RUST:
            self.assertLessEqual(threading.active_count(), antes)

    def test_sair_fecha_o_canal(self):
        a = self.conta_android("wilson")
        ev = Eventos(self.porta, a.token)
        self.assertTrue(ev.esperar(lambda: len(ev.seqs()) == 1, 2))
        a.pedido("POST", "/api/sair", None)
        self.assertTrue(ev.fechado.wait(2.0))
        ev.fechar()
        st, j, _ = a.pedido("GET", "/api/eventos")
        self.assertEqual((st, j), (401, {"erro": "Sessão expirada"}))

    def test_mudar_palavra_passe_fecha_os_outros(self):
        a = self.conta_android("xana")
        b = self.entrar_android("xana")
        ev_a, ev_b = Eventos(self.porta, a.token), Eventos(self.porta, b.token)
        try:
            self.assertTrue(ev_a.esperar(lambda: len(ev_a.seqs()) == 1, 2))
            self.assertTrue(ev_b.esperar(lambda: len(ev_b.seqs()) == 1, 2))
            st, j, _ = a.pedido("POST", "/api/senha", {"atual": SENHA, "nova": SENHA + "x"})
            self.assertEqual(st, 200, j)
            self.assertTrue(ev_b.fechado.wait(2.0))
            self.assertFalse(ev_a.fechado.is_set())
        finally:
            ev_a.fechar()
            ev_b.fechar()

    def test_limite_por_conta(self):
        a = self.conta_android("yolanda")
        uid = self.uid(a)
        evs = [Eventos(self.porta, a.token) for _ in range(server.MAX_EVENTOS_CONTA)]
        try:
            self.assertTrue(self.esperar_abertas(uid, server.MAX_EVENTOS_CONTA))
            nova = Eventos(self.porta, a.token)
            evs.append(nova)
            self.assertTrue(nova.estado.split(" ", 1)[1].startswith("200"))
            # a mais antiga dá lugar à nova
            self.assertTrue(evs[0].fechado.wait(3.0))
            self.assertTrue(self.esperar_abertas(uid, server.MAX_EVENTOS_CONTA))
            self.assertTrue(nova.esperar(lambda: len(nova.seqs()) == 1, 2))
        finally:
            for ev in evs:
                ev.fechar()
        self.assertTrue(self.esperar_abertas(uid, 0))

    def test_cookie_e_head(self):
        self.conta_android("zulmira")
        web = self.entrar_web("zulmira")
        st, _, r = web.pedido("HEAD", "/api/eventos")
        self.assertEqual(st, 200)
        self.assertEqual(r.getheader("Content-Type"), "text/event-stream")


class TestDesligar(ServidorTeste):
    def test_desligar_com_canais_abertos_nao_bloqueia(self):
        a = self.conta_android("ana")
        evs = [Eventos(self.porta, a.token) for _ in range(3)]
        self.assertTrue(evs[0].esperar(lambda: len(evs[0].seqs()) == 1, 2))
        t = time.monotonic()
        if RUST:
            self.assertEqual(self.srv.terminar(), 0)
        else:
            server.canal.fechar()
            self.srv.shutdown()
            self.srv.server_close()
        self.assertLess(time.monotonic() - t, 3)
        for ev in evs:
            self.assertTrue(ev.fechado.wait(3))
            ev.fechar()


if __name__ == "__main__":
    unittest.main()
