package pt.bigorna.core.sync

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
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
            val linhas = File(dir, "base.jsonl").readLines()
            assertTrue("""{"c":"definicoes","i":"futuro","t":1,"d":{"x":1}}""" in linhas)
            assertEquals(1 + 2101, linhas.size)
            a.sessao.value = pt.bigorna.core.dados.Sessao.SemSessao
            advanceUntilIdle()
        }
    }
}
