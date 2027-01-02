package pt.bigorna.core.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pt.bigorna.core.dados.Ligacao
import pt.bigorna.core.dados.Pacote
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.modelo.Conta
import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Treino
import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

const val RELOGIO_BASE = 1_765_000_000_000L

private val escopos = java.util.Collections.synchronizedMap(java.util.WeakHashMap<TestScope, CoroutineScope>())
private val pastas = java.util.Collections.synchronizedMap(java.util.WeakHashMap<TestScope, File>())

/** Armazenamento novo, apagado no fim do teste. */
fun TestScope.armazemNovo() =
    ArmazemFicheiros(Files.createTempDirectory(pastas.getOrPut(this) { Files.createTempDirectory("bigorna").toFile() }.toPath(), "tel").toFile())

/**
 * Escopo "da aplicação" para os repositórios nos testes: usa o relógio virtual, mas não é `backgroundScope`
 * (o `advanceUntilIdle()` ignora trabalho em segundo plano). É cancelado no fim de cada teste.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun TestScope.escopoApp(): CoroutineScope =
    escopos.getOrPut(this) { CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)) }

fun testeSync(bloco: suspend TestScope.() -> Unit) = runTest {
    try {
        bloco()
    } finally {
        escopos.remove(this)?.cancel()
        pastas.remove(this)?.deleteRecursively()
    }
}

/** Um "telemóvel": repositório + sessão + armazenamento. */
class Telemovel(val sessao: MutableStateFlow<Sessao>, val armazem: ArmazemFicheiros, var token: String?) {
    lateinit var repo: RepositorioSync
    val expirou = ArrayList<String>()
    val erros = ArrayList<String>()
    var ligarRede = 0
}

@OptIn(ExperimentalCoroutinesApi::class)
fun TestScope.telemovel(
    srv: ServidorFalso,
    u: ServidorFalso.Utilizador,
    armazem: ArmazemFicheiros = armazemNovo(),
    config: ConfigSync = ConfigSync(),
    token: String? = srv.novaSessao(u),
    comLigador: Boolean = false,
): Telemovel {
    val disp = StandardTestDispatcher(testScheduler)
    val t = Telemovel(MutableStateFlow(Sessao.Ativa(Conta(u.uid.toString(), u.nome, u.admin, 0))), armazem, token)
    val ligador = if (comLigador) LigadorRede({ t.ligarRede++ }, 60_000) { testScheduler.currentTime } else null
    t.repo = RepositorioSync(
        transporte = srv.transporte(),
        armazem = armazem,
        sessao = t.sessao,
        token = { t.token },
        aoExpirar = { t.expirou += it },
        escopo = escopoApp(),
        ligador = ligador,
        io = disp,
        calculo = disp,
        relogio = { RELOGIO_BASE + testScheduler.currentTime },
        config = config,
    )
    escopoApp().launch { t.repo.erros.collect { t.erros += it } }
    return t
}

private fun rotina(id: String, nome: String = id, ordem: Int = 0) = Rotina(id = id, nome = nome, ordem = ordem)
private fun treino(id: String, inicio: Long) = Treino(id = id, nome = "T $id", inicio = inicio, fim = inicio + 3_600_000)

@OptIn(ExperimentalCoroutinesApi::class)
class RepositorioSyncTest {

    @Test
    fun escritaLocalAplicaJaEEnviaComEco() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        assertTrue(a.repo.estado.value.carregado)
        a.repo.gravarRotina(rotina("r1", "Peito"))
        // aplicado já, antes de qualquer rede
        assertEquals(listOf("r1"), a.repo.estado.value.rotinas.map { it.id })
        assertEquals(1, a.repo.porEnviar)
        advanceUntilIdle()
        assertEquals(0, a.repo.porEnviar)
        assertEquals("Peito", (srv.doc(u, Chave("rotinas", "r1"))!!.dados!!["nome"] as JsonPrimitive).content)
        assertEquals(srv.utilizador(1).seq, a.repo.cursorAtual)
        assertEquals(Ligacao.LIGADO, a.repo.ligacao.value)
        assertTrue(a.erros.isEmpty())
    }

    @Test
    fun filaJuntaAlteracoesDoMesmoDocumentoSemRede() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        srv.offline = true
        repeat(5) { i ->
            a.repo.gravarRotina(rotina("r1", "v$i"))
            advanceTimeBy(10)
        }
        a.repo.gravarMedida(Medida("m1", data = 5, peso = 80.0))
        advanceUntilIdle()
        assertEquals(2, a.repo.porEnviar)
        assertEquals(Ligacao.SEM_LIGACAO, a.repo.ligacao.value)
        assertEquals("v4", a.repo.estado.value.rotinas.single().nome)
        srv.offline = false
        val antes = srv.pedidosSync.size
        a.repo.sincronizarAgora()
        advanceUntilIdle()
        assertEquals(0, a.repo.porEnviar)
        val enviados = srv.pedidosSync.drop(antes).flatMap { (it["mudancas"] as JsonArray).toList() }
        assertEquals(2, enviados.size, "uma mudança por documento")
        assertEquals("v4", (srv.doc(u, Chave("rotinas", "r1"))!!.dados!!["nome"] as JsonPrimitive).content)
    }

    @Test
    fun alteracoesSemRedeSobrevivemAoReinicioEEnviamDepois() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val dir = Files.createTempDirectory("bigorna").toFile()
        try {
            val tok = srv.novaSessao(u)
            val a = telemovel(srv, u, ArmazemFicheiros(dir), token = tok)
            advanceUntilIdle()
            a.repo.gravarTreino(treino("t1", 1000))
            advanceUntilIdle()
            srv.offline = true
            a.repo.gravarTreino(treino("t2", 2000))
            a.repo.apagarTreino("t1")
            a.repo.gravarNotaEx("b-supino", "  pega larga  ")
            advanceUntilIdle()
            assertEquals(3, a.repo.porEnviar)
            // "matar" a app: a sessão acaba (pára tudo) e outro processo abre os mesmos ficheiros
            a.sessao.value = Sessao.SemSessao
            advanceUntilIdle()
            srv.offline = false
            val b = telemovel(srv, u, ArmazemFicheiros(dir), token = tok)
            advanceUntilIdle()
            assertEquals(0, b.repo.porEnviar)
            assertEquals(listOf("t2"), b.repo.estado.value.treinos.map { it.id })
            assertEquals(mapOf("b-supino" to "pega larga"), b.repo.estado.value.notasEx)
            assertTrue(srv.doc(u, Chave("treinos", "t1"))!!.apagado)
            assertNotNull(srv.doc(u, Chave("treinos", "t2"))!!.dados)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun lwwRemotoMaisRecenteGanhaEPendenteMaisRecenteSobrevive() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        val agora = RELOGIO_BASE + testScheduler.currentTime
        // Outro dispositivo grava r1 com ts no futuro: ganha.
        srv.escrever(u, Chave("rotinas", "r1"), buildJsonObject { put("nome", "remota") }, agora + 10_000)
        a.repo.sincronizarAgora()
        advanceUntilIdle()
        assertEquals("remota", a.repo.estado.value.rotinas.single().nome)
        // Edição local depois de ver a remota: o ts local é maior do que o dela (mesmo com relógio atrasado).
        a.repo.gravarRotina(rotina("r1", "local"))
        advanceUntilIdle()
        assertEquals("local", a.repo.estado.value.rotinas.single().nome)
        assertTrue(srv.doc(u, Chave("rotinas", "r1"))!!.ts > agora + 10_000)

        // Pendente local mais recente não é substituído por um remoto mais antigo que chega entretanto.
        srv.offline = true
        a.repo.gravarRotina(rotina("r2", "local-nova"))
        advanceUntilIdle()
        srv.offline = false
        srv.escrever(u, Chave("rotinas", "r2"), buildJsonObject { put("nome", "remota-velha") }, 1)
        a.repo.sincronizarAgora()
        advanceUntilIdle()
        assertEquals("local-nova", a.repo.estado.value.rotinas.first { it.id == "r2" }.nome)
        assertEquals("local-nova", (srv.doc(u, Chave("rotinas", "r2"))!!.dados!!["nome"] as JsonPrimitive).content)
        assertTrue(a.erros.isEmpty(), a.erros.toString())
    }

    @Test
    fun conflitoPerdidoNoServidorTiraPendenteSemErro() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        srv.offline = true
        a.repo.gravarRotina(rotina("r1", "minha"))
        advanceUntilIdle()
        srv.offline = false
        // Entretanto, outro telemóvel gravou mais tarde (ts maior).
        srv.escrever(u, Chave("rotinas", "r1"), buildJsonObject { put("nome", "dele") }, RELOGIO_BASE + testScheduler.currentTime + 60_000)
        a.repo.sincronizarAgora()
        advanceUntilIdle()
        assertEquals("dele", a.repo.estado.value.rotinas.single().nome)
        assertEquals(0, a.repo.porEnviar)
        assertTrue(a.erros.isEmpty())
    }

    @Test
    fun tombstonesRemotosApagamELocaisSaoEnviados() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        srv.escrever(u, Chave("medidas", "m1"), buildJsonObject { put("data", 10); put("peso", 70) }, 5)
        srv.escrever(u, Chave("medidas", "m2"), buildJsonObject { put("data", 5); put("peso", 71) }, 5)
        val a = telemovel(srv, u)
        advanceUntilIdle()
        assertEquals(listOf("m2", "m1"), a.repo.estado.value.medidas.map { it.id })
        srv.escrever(u, Chave("medidas", "m2"), null, 6)
        a.repo.sincronizarAgora()
        advanceUntilIdle()
        assertEquals(listOf("m1"), a.repo.estado.value.medidas.map { it.id })
        a.repo.apagarMedida("m1")
        assertTrue(a.repo.estado.value.medidas.isEmpty())
        advanceUntilIdle()
        assertTrue(srv.doc(u, Chave("medidas", "m1"))!!.apagado)
        // Um telemóvel atrasado com a versão antiga não ressuscita (o servidor recusa e devolve a tombstone).
        val b = telemovel(srv, u)
        advanceUntilIdle()
        assertTrue(b.repo.estado.value.medidas.isEmpty())
    }

    @Test
    fun treinoTerminadoNoutroTelemovelLimpaAtivoENaoRessuscita() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        val b = telemovel(srv, u)
        advanceUntilIdle()
        val t = Treino(id = "x1", nome = "Pernas", inicio = 100)
        a.repo.gravarAtivo(t)
        advanceUntilIdle()
        b.repo.sincronizarAgora()
        advanceUntilIdle()
        assertEquals("x1", b.repo.estado.value.ativo?.id)
        // A continua a mexer no treino (fica à espera do atraso) e B termina-o.
        a.repo.gravarAtivo(t.copy(nome = "Pernas 2"))
        advanceTimeBy(100)
        b.repo.terminarAtivo(t.copy(fim = 200), Rotina("r", "Rot"))
        assertNull(b.repo.estado.value.ativo)
        advanceTimeBy(50)
        runCurrent()
        // A recebe: o treino terminado mata o ativo local pendente.
        a.repo.sincronizarAgora()
        advanceUntilIdle()
        assertNull(a.repo.estado.value.ativo)
        assertEquals(listOf("x1"), a.repo.estado.value.treinos.map { it.id })
        assertEquals(0, a.repo.porEnviar)
        assertTrue(srv.doc(u, Documentos.ATIVO)!!.apagado)
        assertTrue(a.erros.isEmpty() && b.erros.isEmpty())
    }

    @Test
    fun ativoRecusadoPeloServidorDesapareceEmSilencio() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        srv.offline = true
        a.repo.gravarAtivo(Treino(id = "x9", inicio = 1))
        a.repo.descarregar()
        advanceUntilIdle()
        // Noutro dispositivo o treino x9 foi terminado (e a app web apagou o ativo com ts antigo).
        srv.offline = false
        srv.escrever(u, Chave("treinos", "x9"), buildJsonObject { put("inicio", 1) }, 1)
        a.repo.sincronizarAgora()
        advanceUntilIdle()
        assertNull(a.repo.estado.value.ativo)
        assertEquals(0, a.repo.porEnviar)
        assertTrue(a.erros.isEmpty())
        assertNull(srv.doc(u, Documentos.ATIVO))
    }

    @Test
    fun ativoRecusadoDeduzidoPeloEcoSemListaDeRejeitadas() = testeSync {
        val srv = ServidorFalso()
        srv.semRejeitadas = true
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        srv.offline = true
        a.repo.gravarAtivo(Treino(id = "x9", inicio = 1))
        a.repo.gravarRotina(rotina("r1"))
        a.repo.descarregar()
        advanceUntilIdle()
        srv.offline = false
        srv.escrever(u, Chave("treinos", "x9"), buildJsonObject { put("inicio", 1) }, 1)
        a.repo.sincronizarAgora()
        advanceUntilIdle()
        assertNull(a.repo.estado.value.ativo)
        assertEquals(0, a.repo.porEnviar)
        assertNotNull(srv.doc(u, Chave("rotinas", "r1")))
        assertTrue(a.erros.isEmpty())
    }

    @Test
    fun ativoAgrupaToquesETerminarEnviaTudoComOMesmoTs() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        val n0 = srv.pedidosSync.size
        val t = Treino(id = "w1", inicio = 1)
        a.repo.gravarAtivo(t)
        runCurrent()
        assertEquals(n0 + 1, srv.pedidosSync.size, "o primeiro toque segue já")
        repeat(10) { i ->
            a.repo.gravarAtivo(t.copy(nome = "n$i"))
            assertEquals("n$i", a.repo.estado.value.ativo?.nome, "aplicado já")
            advanceTimeBy(25)
        }
        assertEquals(n0 + 3, srv.pedidosSync.size, "os seguintes juntam-se, um envio a cada 100 ms")
        advanceUntilIdle()
        assertEquals(n0 + 4, srv.pedidosSync.size)
        assertEquals("n9", ((srv.doc(u, Documentos.ATIVO)!!.dados!!["nome"]) as JsonPrimitive).content)

        a.repo.gravarAtivo(t.copy(nome = "ultimo"))
        a.repo.terminarAtivo(t.copy(fim = 99), rotina("r1"))
        runCurrent()
        advanceUntilIdle()
        val ult = srv.pedidosSync.last()["mudancas"] as JsonArray
        assertEquals(setOf("treinos/w1", "estado/ativo", "rotinas/r1"), ult.map { val o = it as JsonObject; "${(o["colecao"] as JsonPrimitive).content}/${(o["id"] as JsonPrimitive).content}" }.toSet())
        assertEquals(1, ult.map { ((it as JsonObject)["ts"] as JsonPrimitive).content }.toSet().size, "mesmo ts")
        assertTrue(srv.doc(u, Documentos.ATIVO)!!.apagado)
        assertNull(a.repo.estado.value.ativo)
    }

    @Test
    fun descarregarEnviaAtivoSemEsperar() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        a.repo.gravarAtivo(Treino(id = "w1", inicio = 1, nome = "x"))
        a.repo.descarregar()
        runCurrent()
        assertNotNull(srv.doc(u, Documentos.ATIVO))
    }

    @Test
    fun notasDeExerciciosJuntamChavesDeTelemoveisDiferentes() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        val b = telemovel(srv, u)
        advanceUntilIdle()
        a.repo.gravarNotaEx("e1", "a1")
        advanceUntilIdle()
        b.repo.sincronizarAgora()
        advanceUntilIdle()
        // Ambos mudam chaves diferentes sem ver o outro.
        srv.offline = true
        a.repo.gravarNotaEx("e2", "de A")
        advanceTimeBy(5)
        b.repo.gravarNotaEx("e3", "de B")
        b.repo.gravarNotaEx("e1", null)
        advanceUntilIdle()
        srv.offline = false
        a.repo.sincronizarAgora(); advanceUntilIdle()
        b.repo.sincronizarAgora(); advanceUntilIdle()
        a.repo.sincronizarAgora(); advanceUntilIdle()
        val esperado = mapOf("e2" to "de A", "e3" to "de B")
        assertEquals(esperado, a.repo.estado.value.notasEx)
        assertEquals(esperado, b.repo.estado.value.notasEx)
        assertEquals(esperado, (srv.doc(u, Documentos.NOTAS)!!.dados!!["notas"] as JsonObject).mapValues { (it.value as JsonPrimitive).content })
        assertEquals(0, a.repo.porEnviar + b.repo.porEnviar)
    }

    @Test
    fun ordenacaoIncrementalIgualAOrdenarTudo() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        val rnd = Random(42)
        val ids = (1..40).map { "t$it" }
        repeat(300) {
            val id = ids[rnd.nextInt(ids.size)]
            when (rnd.nextInt(5)) {
                0 -> a.repo.apagarTreino(id)
                1 -> srv.escrever(u, Chave("treinos", id), buildJsonObject { put("inicio", rnd.nextLong(0, 50)) }, RELOGIO_BASE * 2 + it)
                else -> a.repo.gravarTreino(treino(id, rnd.nextLong(0, 50)))
            }
            if (it % 7 == 0) { a.repo.sincronizarAgora(); advanceUntilIdle() }
            val l = a.repo.estado.value.treinos
            assertEquals(l.sortedWith(compareByDescending<Treino> { t -> t.inicio }.thenBy { t -> t.id }), l)
            assertEquals(l.map { t -> t.id }.toSet().size, l.size)
        }
        val r = listOf(rotina("b", "Beta", 1), rotina("a", "alfa", 1), rotina("c", "Zeta", 0), rotina("d", "Ágil", 1))
        r.forEach { a.repo.gravarRotina(it) }
        assertEquals(listOf("c", "d", "a", "b"), a.repo.estado.value.rotinas.map { it.id })
        a.repo.gravarExercicio(Exercicio("c-2", nome = "Remada"))
        a.repo.gravarExercicio(Exercicio("c-1", nome = "Agachamento"))
        assertEquals(listOf("c-1", "c-2"), a.repo.estado.value.exercicios.map { it.id })
    }

    @Test
    fun colecoesQueNaoMudamMantemAMesmaLista() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        a.repo.gravarTreino(treino("t1", 1))
        a.repo.gravarRotina(rotina("r1"))
        advanceUntilIdle()
        val treinos = a.repo.estado.value.treinos
        val rotinas = a.repo.estado.value.rotinas
        a.repo.gravarAtivo(Treino(id = "w", inicio = 5))
        a.repo.gravarDefinicoes(Definicoes(descanso = 120))
        advanceUntilIdle()
        assertSame(treinos, a.repo.estado.value.treinos)
        assertSame(rotinas, a.repo.estado.value.rotinas)
        assertEquals(120, a.repo.estado.value.def.descanso)
        // escrita igual ao que se vê não vai para a fila
        a.repo.gravarRotina(rotina("r1"))
        assertEquals(0, a.repo.porEnviar)
    }

    @Test
    fun envioEmBlocosEPaginasComMais() = testeSync {
        val srv = ServidorFalso(pagina = 7, maxMudancas = 2000)
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u, config = ConfigSync(maxMudancasPedido = 10))
        advanceUntilIdle()
        srv.offline = true
        val n = 45
        val t0 = srv.pedidosSync.size
        val pacote = Pacote(treinos = (1..n).map { treino("t$it", it.toLong()) })
        assertEquals(n, a.repo.importar(pacote))
        srv.offline = false
        a.repo.sincronizarAgora()
        advanceUntilIdle()
        val tamanhos = srv.pedidosSync.drop(t0).map { (it["mudancas"] as JsonArray).size }.filter { it > 0 }
        assertEquals(listOf(10, 10, 10, 10, 5), tamanhos)
        assertEquals(n, srv.utilizador(1).docs.size)
        assertEquals(0, a.repo.porEnviar)
        assertTrue(a.erros.isEmpty(), a.erros.toString())
        // Um telemóvel novo recebe tudo em páginas de 7.
        val b = telemovel(srv, u)
        advanceUntilIdle()
        assertEquals(n, b.repo.estado.value.treinos.size)
        assertEquals(srv.utilizador(1).seq, b.repo.cursorAtual)
    }

    @Test
    fun loteRecusadoEPartidoAteIsolarOCulpado() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        srv.recusar = { m -> if ((m["id"] as JsonPrimitive).content == "mau") "Mudança inválida: dados estranhos" else null }
        srv.offline = true
        (1..9).forEach { a.repo.gravarMedida(Medida("m$it", data = it.toLong())) }
        a.repo.gravarMedida(Medida("mau", data = 99))
        advanceUntilIdle()
        srv.offline = false
        a.repo.sincronizarAgora()
        advanceUntilIdle()
        assertEquals(9, srv.utilizador(1).docs.size)
        assertEquals(listOf("Não foi possível guardar: Mudança inválida: dados estranhos"), a.erros)
        assertEquals((1..9).map { "m$it" }, a.repo.estado.value.medidas.map { it.id }, "a recusada volta à versão do servidor (nenhuma)")
        assertEquals(0, a.repo.porEnviar)
    }

    @Test
    fun dadosEstranhosDoServidorNaoRebentam() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        srv.escrever(u, Chave("treinos", "ok"), buildJsonObject { put("inicio", 5) }, 1)
        srv.escrever(u, Chave("treinos", "mau"), buildJsonObject { put("exercicios", "isto não é lista") }, 1)
        srv.escrever(u, Chave("definicoes", "outra"), buildJsonObject { put("x", 1) }, 1)
        srv.escrever(u, Chave("definicoes", "geral"), buildJsonObject { put("descanso", "abc"); put("tema", "escuro") }, 1)
        srv.escrever(u, Chave("estado", "ativo"), buildJsonObject { put("nome", "sem id") }, 1)
        val a = telemovel(srv, u)
        advanceUntilIdle()
        val e = a.repo.estado.value
        // O documento com um campo estragado não se perde: só esse campo fica com o valor por defeito.
        assertEquals(setOf("ok", "mau"), e.treinos.map { it.id }.toSet())
        assertTrue(e.treinos.first { it.id == "mau" }.exercicios.isEmpty())
        assertEquals(90, e.def.descanso)
        assertEquals("escuro", e.def.tema)
        assertNull(e.ativo)
        assertEquals(srv.utilizador(1).seq, a.repo.cursorAtual)
    }

    @Test
    fun esperaExponencialELigarRedeNoMaximoUmaVezPorMinuto() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        srv.offline = true
        val a = telemovel(srv, u, comLigador = true)
        advanceUntilIdle()
        a.repo.emPrimeiroPlano(true)
        val sondas = ArrayList<Pair<Long, Int>>()
        repeat(200) {
            advanceTimeBy(1000)
            runCurrent()
            sondas += testScheduler.currentTime to a.ligarRede
        }
        assertTrue(srv.pedidos.isEmpty()) // offline: nenhum pedido chegou
        // ligarRede: 1.ª vez logo, depois no máx. 1×/60 s
        val momentos = sondas.zipWithNext().filter { (x, y) -> y.second > x.second }.map { it.second.first }
        assertTrue(a.ligarRede in 3..4, "ligarRede=${a.ligarRede} em $momentos")
        momentos.zipWithNext().forEach { (x, y) -> assertTrue(y - x >= 60_000, "$momentos") }
        assertEquals(Ligacao.SEM_LIGACAO, a.repo.ligacao.value)
        // Volta a rede: na tentativa seguinte (≤ 30 s) liga e fica ao vivo.
        srv.offline = false
        advanceTimeBy(31_000)
        runCurrent()
        assertEquals(Ligacao.LIGADO, a.repo.ligacao.value)
        assertEquals(1, srv.eventosAbertos)
        // Em segundo plano fecha o canal.
        a.repo.emPrimeiroPlano(false)
        runCurrent()
        assertEquals(0, srv.eventosAbertos)
    }

    @Test
    fun temposDaEsperaExponencial() = testeSync {
        // Transporte que regista quando é chamado e falha sempre por falta de rede.
        val momentos = ArrayList<Long>()
        val falso = object : Transporte {
            override suspend fun pedir(metodo: String, caminho: String, corpo: String?, token: String?): kotlinx.serialization.json.JsonElement {
                momentos += testScheduler.currentTime
                throw SemLigacao()
            }
            override fun eventos(caminho: String, token: String) = kotlinx.coroutines.flow.flow<String> { throw SemLigacao() }
        }
        val disp = StandardTestDispatcher(testScheduler)
        val sessao = MutableStateFlow<Sessao>(Sessao.Ativa(Conta("1", "ana", false, 0)))
        var ligar = 0
        val repo = RepositorioSync(
            falso, armazemNovo(), sessao, { "t" }, {}, escopoApp(),
            LigadorRede({ ligar++ }, 60_000) { testScheduler.currentTime }, disp, disp,
            { RELOGIO_BASE + testScheduler.currentTime },
        )
        advanceUntilIdle()
        momentos.clear()
        repo.emPrimeiroPlano(true)
        advanceTimeBy(140_000)
        // 0: falha → liga a rede → 4 tentativas rápidas de 2 s → 1, 2, 4, 8, 16, 30 s… → aos 69 s e aos 137 s volta
        // a ligar a rede (≥ 60 s depois da anterior), cada vez seguida de tentativas rápidas.
        val esperado = listOf(
            0L, 2_000, 4_000, 6_000, 8_000, 9_000, 11_000, 15_000, 23_000, 39_000,
            69_000, 71_000, 73_000, 75_000, 77_000, 107_000,
            137_000, 139_000,
        )
        assertEquals(esperado, momentos.map { it - momentos.first() })
        assertEquals(3, ligar)
        repo.emPrimeiroPlano(false)
    }

    @Test
    fun eventoComSeqNovoSincronizaEOAntigoNao() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        a.repo.emPrimeiroPlano(true)
        advanceTimeBy(10); runCurrent()
        assertEquals(1, srv.eventosAbertos)
        assertEquals(Ligacao.LIGADO, a.repo.ligacao.value)
        val n = srv.pedidosSync.size
        srv.escrever(u, Chave("rotinas", "r9"), buildJsonObject { put("nome", "de fora") }, 5)
        advanceTimeBy(10); runCurrent()
        assertEquals(n + 1, srv.pedidosSync.size)
        assertEquals("de fora", a.repo.estado.value.rotinas.single().nome)
        // A própria escrita gera um evento cujo seq já é conhecido: não há sincronização extra.
        a.repo.gravarRotina(rotina("r1"))
        advanceTimeBy(10); runCurrent()
        assertEquals(n + 2, srv.pedidosSync.size)
        // Queda do canal: religa (1 s) e sincroniza ao religar.
        srv.cairEventos()
        advanceTimeBy(1_100); runCurrent()
        assertEquals(1, srv.eventosAbertos)
        assertEquals(2, srv.eventosAbertosTotal)
        a.repo.emPrimeiroPlano(false)
        runCurrent()
        assertEquals(0, srv.eventosAbertos)
    }

    @Test
    fun sessaoExpiradaGuardaDadosEReenviaDepoisDeEntrar() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        val tokVelho = a.token!!
        srv.sessoes.clear()
        a.repo.gravarRotina(rotina("r1"))
        advanceUntilIdle()
        assertEquals(listOf(tokVelho), a.expirou)
        assertEquals(1, a.repo.porEnviar)
        // As contas passam a SemSessao; os dados ficam no armazém.
        a.sessao.value = Sessao.SemSessao
        advanceUntilIdle()
        assertTrue(a.repo.estado.value.rotinas.isEmpty())
        a.token = srv.novaSessao(u)
        a.sessao.value = Sessao.Ativa(Conta("1", "ana", true, 0))
        advanceUntilIdle()
        assertEquals(0, a.repo.porEnviar)
        assertNotNull(srv.doc(u, Chave("rotinas", "r1")))
    }

    @Test
    fun escritasDuranteOCarregamentoNaoSePerdem() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        srv.escrever(u, Chave("rotinas", "r0"), buildJsonObject { put("nome", "antiga") }, 1)
        val arm = armazemNovo()
        telemovel(srv, u, arm).also { advanceUntilIdle() }.sessao.value = Sessao.SemSessao
        advanceUntilIdle()
        val a = telemovel(srv, u, arm)
        a.repo.gravarRotina(rotina("r1")) // antes de os dados locais estarem carregados
        advanceUntilIdle()
        assertEquals(setOf("r0", "r1"), a.repo.estado.value.rotinas.map { it.id }.toSet(), "erros=${a.erros} srv=${srv.pedidos} pend=${a.repo.porEnviar}")
        assertNotNull(srv.doc(u, Chave("rotinas", "r1")))
    }

    @Test
    fun carregadoNumTelemovelNovoEsperaPelaPrimeiraSincronizacao() = testeSync {
        val srv = ServidorFalso()
        srv.latenciaMs = 1_000
        val u = srv.criarConta("ana")
        srv.escrever(u, Chave("rotinas", "r1"), buildJsonObject { put("nome", "x") }, 1)
        val a = telemovel(srv, u)
        advanceTimeBy(500); runCurrent()
        assertFalse(a.repo.estado.value.carregado)
        advanceUntilIdle()
        assertTrue(a.repo.estado.value.carregado)
        assertEquals(1, a.repo.estado.value.rotinas.size)
        // Sem rede nenhuma: ao fim de 3 s mostra o que houver.
        srv.offline = true
        srv.latenciaMs = 60_000
        val b = telemovel(srv, u)
        advanceTimeBy(3_100); runCurrent()
        assertTrue(b.repo.estado.value.carregado)
    }

    @Test
    fun importarDevolveONumeroDeDocumentos() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        val p = Pacote(
            rotinas = listOf(rotina("r1")),
            treinos = listOf(treino("t1", 5), treino("inválido!", 6)),
            exercicios = listOf(Exercicio("c-1", nome = "X"), Exercicio("b-supino", nome = "base")),
            medidas = listOf(Medida("m1", 3)),
            def = Definicoes(tema = "claro"),
            notasEx = mapOf("e1" to "nota", "e2" to "  "),
        )
        assertEquals(6, a.repo.importar(p))
        advanceUntilIdle()
        assertEquals(6, srv.utilizador(1).docs.size)
        assertEquals("claro", a.repo.estado.value.def.tema)
        assertEquals(mapOf("e1" to "nota"), a.repo.estado.value.notasEx)
    }

    @Test
    fun idsInvalidosESemSessaoDaoErro() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        a.repo.gravarRotina(rotina("com espaço"))
        a.sessao.value = Sessao.SemSessao
        advanceUntilIdle()
        a.repo.gravarRotina(rotina("ok"))
        runCurrent()
        assertEquals(listOf("Não foi possível guardar: identificador inválido", "Não foi possível guardar: sessão terminada"), a.erros)
    }

    @Test
    fun apagarDadosLocaisLimpaMemoriaEDisco() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val dir = Files.createTempDirectory("bigorna").toFile()
        try {
            val a = telemovel(srv, u, ArmazemFicheiros(dir))
            advanceUntilIdle()
            a.repo.gravarRotina(rotina("r1"))
            advanceUntilIdle()
            a.sessao.value = Sessao.SemSessao
            advanceUntilIdle()
            a.repo.apagarDadosLocais()
            advanceUntilIdle()
            assertTrue(dir.list()!!.isEmpty())
            assertTrue(a.repo.estado.value.rotinas.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun enviarPendentesAntesDeSair() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        a.repo.gravarAtivo(Treino(id = "w", inicio = 1))
        assertTrue(a.repo.enviarPendentes(4_000))
        assertNotNull(srv.doc(u, Documentos.ATIVO))
        srv.offline = true
        a.repo.gravarRotina(rotina("r1"))
        assertFalse(a.repo.enviarPendentes(4_000))
    }

    @Test
    fun servidorRepostoRecomecaDoZero() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        repeat(5) { srv.escrever(u, Chave("rotinas", "r$it"), buildJsonObject { put("nome", "n$it") }, 1) }
        val a = telemovel(srv, u)
        advanceUntilIdle()
        assertEquals(5, a.repo.cursorAtual)
        // O servidor perde tudo (cópia antiga reposta) e tem só 2 documentos.
        u.docs.clear(); u.seq = 0
        srv.escrever(u, Chave("rotinas", "z1"), buildJsonObject { put("nome", "z") }, 1)
        a.repo.sincronizarAgora()
        advanceUntilIdle()
        assertEquals(1, a.repo.cursorAtual)
        assertTrue(a.repo.estado.value.rotinas.any { it.id == "z1" })
    }

    // ---------- servidor em Rust: eventos com os documentos ----------

    @Test
    fun alteracaoChegaAoOutroTelemovelNumaSoViagem() = testeSync {
        val srv = ServidorFalso(moderno = true)
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        val b = telemovel(srv, u)
        advanceUntilIdle()
        a.repo.emPrimeiroPlano(true)
        b.repo.emPrimeiroPlano(true)
        advanceTimeBy(10); runCurrent()
        srv.latenciaMs = 20
        val n = srv.pedidosSync.size
        val t = Treino(id = "w1", nome = "Pernas", inicio = 1)
        a.repo.gravarAtivo(t)
        advanceTimeBy(41); runCurrent()
        assertEquals("Pernas", b.repo.estado.value.ativo?.nome, "20 ms até ao servidor + 20 ms até ao outro telemóvel")
        a.repo.terminarAtivo(t.copy(fim = 2), rotina("r1"))
        advanceTimeBy(41); runCurrent()
        assertNull(b.repo.estado.value.ativo)
        assertEquals(listOf("w1"), b.repo.estado.value.treinos.map { it.id })
        advanceTimeBy(1_000); runCurrent()
        assertEquals(n + 2, srv.pedidosSync.size, "só os dois envios de A; nem A nem B pediram mais nada")
        assertEquals(0, a.repo.porEnviar)
        assertEquals(srv.utilizador(1).seq, a.repo.cursorAtual)
        assertEquals(srv.utilizador(1).seq, b.repo.cursorAtual)
        a.repo.emPrimeiroPlano(false); b.repo.emPrimeiroPlano(false)
    }

    @Test
    fun respostaPerdidaNaoPerdeNemDuplicaNada() = testeSync {
        val srv = ServidorFalso(moderno = true)
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        val b = telemovel(srv, u)
        advanceUntilIdle()
        a.repo.emPrimeiroPlano(true)
        b.repo.emPrimeiroPlano(true)
        advanceTimeBy(10); runCurrent()
        srv.latenciaMs = 20
        srv.perderRespostas = 1
        a.repo.gravarRotina(rotina("r1", "Peito"))
        advanceTimeBy(5_000); runCurrent()
        assertEquals(0, a.repo.porEnviar)
        assertEquals("Peito", a.repo.estado.value.rotinas.single().nome)
        assertEquals("Peito", b.repo.estado.value.rotinas.single().nome)
        assertEquals(srv.utilizador(1).seq, a.repo.cursorAtual)
        assertEquals(srv.utilizador(1).seq, b.repo.cursorAtual)
        assertTrue(a.erros.isEmpty() && b.erros.isEmpty())
        a.repo.emPrimeiroPlano(false); b.repo.emPrimeiroPlano(false)
    }

    @Test
    fun eventoComFalhaPeloMeioPedeOQueFalta() = testeSync {
        val srv = ServidorFalso(moderno = true)
        val u = srv.criarConta("ana")
        val a = telemovel(srv, u)
        advanceUntilIdle()
        a.repo.emPrimeiroPlano(true)
        advanceTimeBy(10); runCurrent()
        srv.eventosSemDados = true
        srv.perderRespostas = 1
        srv.escrever(u, Chave("rotinas", "r1"), buildJsonObject { put("nome", "1") }, 1)
        runCurrent()
        assertEquals(0, a.repo.cursorAtual, "o pedido desta alteração perdeu-se")
        srv.eventosSemDados = false
        srv.escrever(u, Chave("rotinas", "r2"), buildJsonObject { put("nome", "2") }, 1)
        runCurrent()
        assertEquals(listOf("r1", "r2"), a.repo.estado.value.rotinas.map { it.id })
        assertEquals(2, a.repo.cursorAtual)
        a.repo.emPrimeiroPlano(false)
    }

    /** Três telemóveis a escrever ao acaso, com quedas de rede, respostas perdidas e reinícios: acabam todos iguais, com a última alteração de cada documento. */
    @Test
    fun aoAcasoAcabaTudoIgual() {
        for (moderno in listOf(true, false)) for (semente in 1..12) testeSync {
            val rnd = Random(semente)
            val srv = ServidorFalso(moderno = moderno)
            srv.latenciaMs = rnd.nextLong(0, 30)
            val u = srv.criarConta("ana")
            val t = Array(3) { telemovel(srv, u).also { x -> x.repo.emPrimeiroPlano(true) } }
            fun id() = "x${rnd.nextInt(6)}"
            val ultimas = HashMap<String, Any?>() // documento → nome da rotina ou fim do treino
            repeat(250) { n ->
                val k = rnd.nextInt(t.size)
                val r = t[k].repo
                when (rnd.nextInt(15)) {
                    0, 1, 2 -> r.gravarAtivo(Treino(id = id(), nome = "a$n", inicio = n.toLong()))
                    3 -> r.estado.value.ativo?.let { a -> 
                        val rot = rotina(id(), "r$n")
                        r.terminarAtivo(a.copy(fim = n.toLong()), rot)
                        ultimas["treinos/${a.id}"] = n.toLong()
                        ultimas["rotinas/${rot.id}"] = rot.nome
                    }
                    4 -> rotina(id(), "r$n", rnd.nextInt(3)).let { r.gravarRotina(it); ultimas["rotinas/${it.id}"] = it.nome }
                    5 -> r.estado.value.rotinas.randomOrNull(rnd)?.let { r.apagarRotina(it.id); ultimas["rotinas/${it.id}"] = null }
                    6 -> treino(id(), n.toLong()).let { r.gravarTreino(it); ultimas["treinos/${it.id}"] = it.fim }
                    7 -> r.estado.value.treinos.randomOrNull(rnd)?.let { r.apagarTreino(it.id); ultimas["treinos/${it.id}"] = null }
                    8 -> r.gravarNotaEx("e${rnd.nextInt(4)}", if (rnd.nextInt(3) == 0) null else "n$n")
                    9 -> r.gravarDefinicoes(Definicoes(descanso = n))
                    10 -> srv.offline = rnd.nextInt(3) == 0
                    11 -> srv.perderRespostas = rnd.nextInt(2)
                    12 -> if (rnd.nextInt(3) == 0) srv.cairEventos()
                    14 -> srv.eventosSemDados = rnd.nextBoolean()
                    13 -> if (rnd.nextInt(3) == 0) { // fechar e voltar a abrir a app
                        r.descarregar()
                        t[k].sessao.value = Sessao.SemSessao
                        advanceTimeBy(1); runCurrent()
                        t[k] = telemovel(srv, u, t[k].armazem).also { x -> x.repo.emPrimeiroPlano(true) }
                    }
                }
                advanceTimeBy(rnd.nextLong(1, 120)); runCurrent()
            }
            srv.offline = false
            srv.perderRespostas = 0
            advanceTimeBy(70_000); runCurrent()
            val onde = "moderno=$moderno semente=$semente"
            for (x in t) {
                assertEquals(0, x.repo.porEnviar, onde)
                assertEquals(u.seq, x.repo.cursorAtual, onde)
                assertEquals(t[0].repo.estado.value, x.repo.estado.value, onde)
            }
            val e = t[0].repo.estado.value
            val vistas = e.rotinas.associate { "rotinas/${it.id}" to it.nome as Any } + e.treinos.associate { "treinos/${it.id}" to it.fim as Any }
            assertEquals(ultimas.filterValues { it != null }, vistas, onde)
            // O mesmo depois de reabrir só com o que está no telemóvel.
            for (x in t) { x.repo.emPrimeiroPlano(false); x.repo.descarregar() }
            runCurrent()
            t[0].sessao.value = Sessao.SemSessao
            runCurrent()
            srv.offline = true
            val reaberto = telemovel(srv, u, t[0].armazem)
            runCurrent()
            assertEquals(e, reaberto.repo.estado.value, onde)
        }
    }
}

/** Para testes de ficheiros: pasta temporária apagada no fim. */
inline fun <T> comPasta(bloco: (File) -> T): T {
    val d = Files.createTempDirectory("bigorna").toFile()
    try {
        return bloco(d)
    } finally {
        d.deleteRecursively()
    }
}
