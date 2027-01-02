package pt.bigorna.core.sync

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import pt.bigorna.core.dados.Partilhados
import pt.bigorna.core.dados.Sessao
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PartilhadosServidorTest {
    private val pasta = Files.createTempDirectory("partilhados").toFile()
    private val ficheiro = File(pasta, "partilhados.json")

    @AfterTest
    fun limpar() {
        pasta.deleteRecursively()
    }

    private val srv = ServidorFalso()
    private val ana = srv.criarConta("ana")
    private val rui = srv.criarConta("rui")

    private fun treino(id: String, inicio: Long) {
        val d = """{"id":"$id","nome":"$id","inicio":$inicio,"fim":${inicio + 1},"exercicios":[{"exId":"b-supino","ss":null,"series":[{"tipo":"N","kg":50,"reps":10}]}]}"""
        srv.escrever(rui, Chave("treinos", id), Json.parseToJsonElement(d) as JsonObject, 1)
    }

    /** A app da Ana, com o que já estiver guardado em [ficheiro]. */
    private fun TestScope.app(sessao: SessaoMemoria = SessaoMemoria(DadosSessao("x", srv.novaSessao(ana), ContaGuardada("1", "ana"), "1"))): Pair<ContasServidor, PartilhadosServidor> {
        val disp = StandardTestDispatcher(testScheduler)
        val c = ContasServidor(sessao, escopoApp(), "x", { srv.transporte() }, io = disp)
        val p = PartilhadosServidor(c.sessao, c::pedirComSessao, ficheiro, escopoApp(), disp)
        advanceUntilIdle()
        return c to p
    }

    private fun Partilhados.ids() = treinos.map { it.treino.id }

    @Test
    fun leAsPaginasDoMaisRecenteParaOMaisAntigo() = testeSync {
        for (k in 1..70) treino("t$k", k * 1000L)
        val (_, p) = app()
        assertEquals(Partilhados(), p.partilhados.value)
        p.atualizar().getOrThrow()
        assertEquals((70 downTo 41).map { "t$it" }, p.partilhados.value.ids())
        p.maisAntigos().getOrThrow()
        p.maisAntigos().getOrThrow()
        assertEquals((70 downTo 1).map { "t$it" }, p.partilhados.value.ids())
        assertFalse(p.partilhados.value.mais)
        val n = srv.pedidos.size
        p.maisAntigos().getOrThrow()
        assertEquals(n, srv.pedidos.size, "não há mais: não pergunta")
        assertEquals("rui", p.partilhados.value.nomeDe(rui.uid))
    }

    @Test
    fun semRedeFicaOUltimoGuardadoAteSairDaConta() = testeSync {
        treino("t1", 1000)
        app().second.atualizar().getOrThrow()
        srv.offline = true
        val (c, p) = app()
        assertEquals(listOf("t1"), p.partilhados.value.ids())
        assertIs<SemLigacao>(p.atualizar().exceptionOrNull())
        assertEquals(listOf("t1"), p.partilhados.value.ids())
        c.sair()
        advanceUntilIdle()
        assertEquals(Partilhados(), p.partilhados.value)
        assertFalse(ficheiro.exists())
    }

    @Test
    fun oQueFoiGuardadoPorOutraContaNaoAparece() = testeSync {
        treino("t1", 1000)
        app().second.atualizar().getOrThrow()
        srv.offline = true
        val (_, p) = app(SessaoMemoria(DadosSessao("x", "tok", ContaGuardada("3", "eva"), "3")))
        assertEquals(Partilhados(), p.partilhados.value)
        assertFalse(ficheiro.exists())
    }

    @Test
    fun servidorPorAtualizarNaoEFalha() = testeSync {
        srv.semPartilha = true
        val (c, p) = app()
        p.atualizar().getOrThrow()
        assertEquals(Partilhados(lido = true), p.partilhados.value)
        assertNull(assertIs<Sessao.Ativa>(c.sessao.value).conta.partilha)
    }

    @Test
    fun desligarAPartilhaFicaNaSessaoGuardada() = testeSync {
        val s = SessaoMemoria(DadosSessao("x", srv.novaSessao(ana), ContaGuardada("1", "ana"), "1"))
        val (c, _) = app(s)
        assertEquals(true, assertIs<Sessao.Ativa>(c.sessao.value).conta.partilha)
        c.mudarPartilha(false).getOrThrow()
        assertEquals(false, assertIs<Sessao.Ativa>(c.sessao.value).conta.partilha)
        assertEquals(false, s.dados?.conta?.partilha)
        assertFalse(ana.partilha)
        srv.offline = true
        assertTrue(c.mudarPartilha(true).isFailure)
        assertEquals(false, assertIs<Sessao.Ativa>(c.sessao.value).conta.partilha)
    }

    @Test
    fun respostasEstranhasNaoRebentam() {
        fun ler(t: String) = PartilhadosServidor.pagina(Json.parseToJsonElement(t))
        assertNull(ler("[]"))
        assertNull(ler("{}"))
        val r = ler("""{"pessoas":[1,{"id":2},{"nome":"x"}],"treinos":[null,{"pessoa":2},{"pessoa":2,"id":"a","exercicios":[3]},{"pessoa":2,"id":"b","inicio":5,"exercicios":null}]}""")!!
        assertEquals(listOf(2L), r.pessoas.map { it.id })
        assertEquals(listOf("b"), r.ids())
        assertFalse(r.mais)
    }
}
