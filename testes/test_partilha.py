"""Treinos partilhados entre contas: quem vê o quê, o que nunca sai, e as páginas."""
import unittest

from base import ServidorTeste

T0 = 1_798_000_000_000


def treino(i, inicio, **extra):
    return {"id": i, "nome": "Pernas", "inicio": inicio, "fim": inicio + 3_600_000, "prs": 1, "rotinaId": "r1", "notas": "dói o joelho",
            "exercicios": [{"exId": "b-prancha", "nota": "privado", "descanso": 90, "ss": None,
                            "series": [{"tipo": "N", "feito": True, "seg": 60, "rpe": 9, "nota": "privado"}, {"tipo": "N", "feito": False, "seg": 1}]}], **extra}


class TestPartilha(ServidorTeste):
    def nova(self, utilizador, **perfil):
        c = self.conta_android(utilizador)
        if perfil:
            self.assertEqual(c.pedido("PUT", "/api/perfil", perfil)[0], 200)
        return c

    def ver(self, c, pergunta=""):
        st, j, _ = c.pedido("GET", "/api/partilhados" + pergunta)
        self.assertEqual(st, 200)
        return j

    def test_ver_os_dos_outros_e_so_o_que_pode_sair(self):
        a, b = self.nova("ana"), self.nova("bruno", nome="Bruno", altura=180, nascimento="1990-01-31")
        ida, idb = (c.pedido("GET", "/api/conta")[1]["id"] for c in (a, b))
        a.pedido("PUT", "/api/treinos/a1", treino("a1", T0))
        b.pedido("PUT", "/api/treinos/b1", treino("b1", T0 + 1000, exercicios=[
            {"exId": "c-meu", "ss": "s1", "nota": "privado", "series": [{"tipo": "A", "feito": True, "kg": 12.5, "reps": 8}, "lixo"]}, {"semId": 1}, 7]))
        b.pedido("PUT", "/api/exercicios/c-meu", {"id": "c-meu", "nome": "Remada do Bruno", "grupo": "Costas", "tipo": "kg", "equip": "Outro"})
        b.pedido("PUT", "/api/medidas/m1", {"id": "m1", "data": T0, "peso": 81})
        b.pedido("PUT", "/api/ativo", {"id": "x", "nome": "A meio", "inicio": T0 + 5000, "exercicios": []})
        j = self.ver(a)
        self.assertEqual([p for p in j["pessoas"] if p["id"] == idb], [{"id": idb, "nome": "Bruno"}])
        self.assertEqual([t for t in j["treinos"] if t["pessoa"] == idb], [{
            "pessoa": idb, "id": "b1", "nome": "Pernas", "inicio": T0 + 1000, "fim": T0 + 3_601_000, "prs": 1,
            "exercicios": [{"exId": "c-meu", "ss": "s1", "nome": "Remada do Bruno", "grupo": "Costas", "tipo": "kg",
                            "series": [{"tipo": "A", "kg": 12.5, "reps": 8}]}]}])
        self.assertNotIn(ida, [p["id"] for p in j["pessoas"]] + [t["pessoa"] for t in j["treinos"]])  # os meus não vêm daqui
        dela = [t for t in self.ver(b)["treinos"] if t["pessoa"] == ida]
        self.assertEqual(dela[0]["exercicios"], [{"exId": "b-prancha", "ss": None, "series": [{"tipo": "N", "seg": 60}]}])
        self.assertNotIn("privado", str(dela))
        self.assertNotIn("joelho", str(dela))
        # sem perfil, aparece o nome de utilizador; apagar o treino tira-o de lá
        self.assertIn({"id": ida, "nome": "ana"}, self.ver(b)["pessoas"])
        a.pedido("DELETE", "/api/treinos/a1")
        self.assertEqual([t for t in self.ver(b)["treinos"] if t["pessoa"] == ida], [])

    def test_desligar_a_partilha(self):
        a, b = self.nova("carla"), self.nova("dinis")
        idb = b.pedido("GET", "/api/conta")[1]["id"]
        b.pedido("PUT", "/api/treinos/d1", treino("d1", T0))
        self.assertIs(b.pedido("GET", "/api/conta")[1]["partilha"], True)
        tem = lambda: (idb in [p["id"] for p in self.ver(a)["pessoas"]], idb in [t["pessoa"] for t in self.ver(a)["treinos"]])
        self.assertEqual(tem(), (True, True))
        self.assertEqual(b.pedido("PUT", "/api/partilha", {"ligada": False})[1], {"ok": True, "partilha": False})
        self.assertIs(b.pedido("GET", "/api/conta")[1]["partilha"], False)
        self.assertEqual(tem(), (False, False))
        for mau in (None, [], {}, {"ligada": 1}, {"ligada": "não"}):
            self.assertEqual(b.pedido("PUT", "/api/partilha", mau)[0], 400)
        self.assertEqual(tem(), (False, False))
        b.pedido("PUT", "/api/partilha", {"ligada": True})
        self.assertEqual(tem(), (True, True))

    def test_sem_sessao(self):
        self.assertEqual(self.cliente().pedido("GET", "/api/partilhados")[0], 401)
        self.assertEqual(self.cliente().pedido("PUT", "/api/partilha", {"ligada": True})[0], 401)

    def test_paginas(self):
        a, b, c = self.nova("eva"), self.nova("filipe"), self.nova("guida")
        base = T0 + 10_000_000  # mais recentes do que os dos outros testes
        for i in range(5):
            b.pedido("PUT", f"/api/treinos/f{i}", treino(f"f{i}", base + i * 1000))
        c.pedido("PUT", "/api/treinos/g3", treino("g3", base + 3000))  # à mesma hora que o f3
        c.pedido("PUT", "/api/treinos/mau", {"id": "mau", "nome": 3, "inicio": "ontem", "exercicios": "x"})
        j = self.ver(a, "?n=2")
        self.assertEqual(([t["id"] for t in j["treinos"]], j["mais"]), (["f4", "f3", "g3"], True))
        j = self.ver(a, f"?n=2&antes={j['treinos'][-1]['inicio']}")
        self.assertEqual([t["id"] for t in j["treinos"]], ["f2", "f1"])
        j = self.ver(a, f"?n=100&antes={base + 1000}")
        self.assertEqual((j["treinos"][0]["id"], j["mais"]), ("f0", False))
        self.assertNotIn("mau", [t["id"] for t in j["treinos"]])
        for mau in ("?n=x", "?antes=x", "?antes=nan"):
            self.assertEqual(a.pedido("GET", "/api/partilhados" + mau)[0], 400)


if __name__ == "__main__":
    unittest.main()
