package pt.bigorna.core.sync

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pt.bigorna.core.modelo.Perfil
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArmazemTest {

    private fun doc(c: String, id: String, ts: Long, nome: String? = null) =
        DocGuardado(c, id, ts, nome == null, nome?.let { buildJsonObject { put("nome", it) } })

    private fun mapa(d: DadosGuardados) = d.docs.associate { "${it.colecao}/${it.id}" to it }

    @Test
    fun diarioAcrescentaEUltimaVersaoGanha() = comPasta { dir ->
        val a = ArmazemFicheiros(dir)
        a.acrescentar(listOf(doc("rotinas", "r1", 1, "a"), doc("rotinas", "r2", 1, "b")), 2)
        a.acrescentar(listOf(doc("rotinas", "r1", 5, "a2"), doc("rotinas", "r2", 6)), 4)
        val l = ArmazemFicheiros(dir).ler()
        assertEquals(4, l.cursor)
        val m = mapa(l)
        assertEquals("a2", (m.getValue("rotinas/r1").dados!!["nome"] as JsonPrimitive).content)
        assertTrue(m.getValue("rotinas/r2").apagado)
    }

    @Test
    fun compactarReescreveEIgnoraDiarioAntigo() = comPasta { dir ->
        val a = ArmazemFicheiros(dir)
        a.ler()
        a.acrescentar(listOf(doc("treinos", "t1", 1, "velho")), 1)
        val diarioVelho = File(dir, "diario.jsonl").readBytes()
        a.reescrever(sequenceOf(doc("treinos", "t1", 9, "novo")), 7)
        assertFalse(File(dir, "diario.jsonl").exists())
        // Corte de energia entre a mudança de nome da base e o apagar do diário: o diário velho reaparece.
        File(dir, "diario.jsonl").writeBytes(diarioVelho)
        val l = ArmazemFicheiros(dir).ler()
        assertEquals(7, l.cursor)
        assertEquals("novo", (mapa(l).getValue("treinos/t1").dados!!["nome"] as JsonPrimitive).content)
        assertFalse(File(dir, "diario.jsonl").exists(), "diário de outra geração é apagado")
        // E o diário seguinte (geração nova) conta.
        val b = ArmazemFicheiros(dir)
        b.ler()
        b.acrescentar(listOf(doc("treinos", "t2", 1, "x")), 8)
        assertEquals(setOf("treinos/t1", "treinos/t2"), mapa(ArmazemFicheiros(dir).ler()).keys)
    }

    @Test
    fun outraInstanciaSemLerNaoApagaODiario() = comPasta { dir ->
        ArmazemFicheiros(dir).acrescentar(listOf(doc("rotinas", "r1", 1, "a")), 1)
        ArmazemFicheiros(dir).acrescentar(listOf(doc("rotinas", "r2", 1, "b")), 2)
        val l = ArmazemFicheiros(dir).ler()
        assertEquals(2, l.cursor)
        assertEquals(setOf("rotinas/r1", "rotinas/r2"), mapa(l).keys)
    }

    @Test
    fun linhaCortadaNoFimEIgnorada() = comPasta { dir ->
        val a = ArmazemFicheiros(dir)
        a.ler()
        a.acrescentar(listOf(doc("rotinas", "r1", 1, "a")), 3)
        File(dir, "diario.jsonl").appendText("{\"c\":\"rotinas\",\"i\":\"r2\",\"t\":2,\"d\":{\"nom")
        val l = ArmazemFicheiros(dir).ler()
        assertEquals(3, l.cursor)
        assertEquals(setOf("rotinas/r1"), mapa(l).keys)
    }

    @Test
    fun documentosDepoisDaUltimaMarcaContamMasOCursorNao() = comPasta { dir ->
        val a = ArmazemFicheiros(dir)
        a.ler()
        a.acrescentar(listOf(doc("rotinas", "r1", 1, "a")), 3)
        File(dir, "diario.jsonl").appendText("{\"c\":\"rotinas\",\"i\":\"r2\",\"t\":2,\"d\":{\"nome\":\"b\"}}\n")
        val l = ArmazemFicheiros(dir).ler()
        assertEquals(3, l.cursor)
        assertEquals(setOf("rotinas/r1", "rotinas/r2"), mapa(l).keys)
    }

    @Test
    fun ficheirosEstragadosContamComoVazios() = comPasta { dir ->
        File(dir, "base.jsonl").writeText("isto não é json\n{{{\n")
        File(dir, "pendentes.json").writeText("[1,2")
        val l = ArmazemFicheiros(dir).ler()
        assertEquals(0, l.cursor)
        assertTrue(l.docs.isEmpty())
        assertTrue(l.pendentes.isEmpty())
    }

    @Test
    fun pendentesIdaEVolta() = comPasta { dir ->
        val a = ArmazemFicheiros(dir)
        val p = listOf(
            PendenteGuardado("treinos", "t1", 10, false, buildJsonObject { put("inicio", 5) }),
            PendenteGuardado("treinos", "t2", 11, true),
            PendenteGuardado("definicoes", "notas-ex", 12, notas = mapOf("e1" to "x", "e2" to null)),
        )
        a.gravarPendentes(p)
        assertEquals(p, ArmazemFicheiros(dir).ler().pendentes)
        a.gravarPendentes(emptyList())
        assertFalse(File(dir, "pendentes.json").exists())
        assertTrue(ArmazemFicheiros(dir).ler().pendentes.isEmpty())
    }

    @Test
    fun precisaCompactarQuandoODiarioCresce() = comPasta { dir ->
        val a = ArmazemFicheiros(dir)
        a.ler()
        assertFalse(a.precisaCompactar())
        val grande = "x".repeat(2000)
        repeat(300) { a.acrescentar(listOf(doc("rotinas", "r$it", 1, grande)), it.toLong()) }
        assertTrue(a.precisaCompactar())
        a.reescrever(ArmazemFicheiros(dir).ler().docs.asSequence(), 300)
        assertFalse(a.precisaCompactar())
        assertEquals(300, ArmazemFicheiros(dir).ler().docs.size)
    }

    @Test
    fun apagarLimpaTudo() = comPasta { dir ->
        val a = ArmazemFicheiros(dir)
        a.acrescentar(listOf(doc("rotinas", "r1", 1, "a")), 3)
        a.gravarPendentes(listOf(PendenteGuardado("rotinas", "r2", 4)))
        a.apagar()
        val l = ArmazemFicheiros(dir).ler()
        assertTrue(l.docs.isEmpty() && l.pendentes.isEmpty() && l.cursor == 0L)
    }

    @Test
    fun sessaoIdaEVoltaEEstragadaDaNull() = comPasta { dir ->
        val f = File(dir, "sessao.json")
        val s = SessaoFicheiro(f)
        assertNull(s.ler())
        val d = DadosSessao("https://x.ts.net", "tok", ContaGuardada("1", "ana", true, 5, Perfil(altura = 170.0)), "1")
        s.gravar(d)
        assertEquals(d, SessaoFicheiro(f).ler())
        f.writeText("{nada")
        assertNull(SessaoFicheiro(f).ler())
        assertFalse(File(dir, "sessao.json.tmp").exists())
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ArmazemRepositorioTest {
    @Test
    fun loteGrandeCompactaEReabreIgual() = testeSync {
        comPasta { dir ->
            val srv = ServidorFalso()
            val u = srv.criarConta("ana")
            repeat(2500) { srv.escrever(u, Chave("medidas", "m$it"), buildJsonObject { put("data", it); put("peso", 70.5) }, 1) }
            val tok = srv.novaSessao(u)
            val a = telemovel(srv, u, ArmazemFicheiros(dir), token = tok)
            advanceUntilIdle()
            assertEquals(2500, a.repo.estado.value.medidas.size)
            assertTrue(File(dir, "base.jsonl").exists())
            assertFalse(File(dir, "diario.jsonl").exists(), "2500 docs de uma vez → reescrita, não diário")
            srv.escrever(u, Chave("medidas", "m0"), null, 2)
            a.repo.sincronizarAgora()
            advanceUntilIdle()
            assertTrue(File(dir, "diario.jsonl").exists(), "alteração pequena → diário")
            a.sessao.value = pt.bigorna.core.dados.Sessao.SemSessao
            advanceUntilIdle()
            // Reabrir sem rede: tudo igual.
            srv.offline = true
            val b = telemovel(srv, u, ArmazemFicheiros(dir), token = tok)
            advanceUntilIdle()
            assertEquals(2499, b.repo.estado.value.medidas.size)
            assertTrue(b.repo.estado.value.carregado)
            assertEquals(70.5, b.repo.estado.value.medidas.first().peso)
            assertEquals(srv.utilizador(1).seq, b.repo.cursorAtual)
        }
    }

    @Test
    fun documentoDesconhecidoSobreviveACompactacao() = testeSync {
        comPasta { dir ->
            val srv = ServidorFalso()
            val u = srv.criarConta("ana")
            srv.escrever(u, Chave("definicoes", "futuro"), buildJsonObject { put("x", 1) }, 1)
            repeat(2100) { srv.escrever(u, Chave("rotinas", "r$it"), buildJsonObject { put("nome", "n") }, 1) }
            val a = telemovel(srv, u, ArmazemFicheiros(dir))
            advanceUntilIdle()
            val l = ArmazemFicheiros(dir).ler()
            val d = l.docs.first { it.id == "futuro" }
            assertEquals(JsonPrimitive(1), (d.dados as JsonObject)["x"])
            assertEquals(2101, l.docs.size)
            a.sessao.value = pt.bigorna.core.dados.Sessao.SemSessao
            advanceUntilIdle()
        }
    }
}
