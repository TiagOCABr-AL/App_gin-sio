package pt.bigorna.core.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import pt.bigorna.core.dados.Ligacao
import pt.bigorna.core.dados.Pacote
import pt.bigorna.core.dados.Partilhados
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.regras.EstatTreino
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Servidor em Rust (o do dia a dia), arrancado pelo `server.py` como faz o systemd. */
class IntegracaoServidorRustTest : IntegracaoServidorTest("rust")

/** Servidor Python de reserva. */
class IntegracaoServidorPythonTest : IntegracaoServidorTest("python")

/**
 * Testes contra o servidor real (subprocesso numa porta livre, dados numa pasta temporária).
 * São ignorados (não falham) se não houver `python3` ou o servidor.
 *
 * Dois "telemóveis" (A e B), cada um com as suas contas, repositório e ficheiros, ligados ao mesmo servidor por
 * HTTP real, com o canal de eventos ao vivo.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
abstract class IntegracaoServidorTest(private val servidor: String) {

    // O Gradle corre os testes a partir de android/core; o server.py está na raiz do repositório.
    private val servidorPy = File(System.getProperty("bigorna.servidor") ?: "../../server.py").canonicalFile
    private var processo: Process? = null
    private var porta = 0
    private lateinit var dados: File
    private lateinit var pastas: File
    private val log by lazy { File(pastas, "servidor.log") }
    private lateinit var a: Fone
    private lateinit var b: Fone

    /** Um telemóvel: contas + repositório reais. */
    inner class Fone(nome: String) {
        val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val pasta = File(pastas, nome).apply { mkdirs() }
        var endereco = "http://127.0.0.1:$porta"
        var ligou = 0
        val ligador = LigadorRede({ ligou++ }, 60_000)
        val contas = ContasServidor(
            SessaoFicheiro(File(pasta, "sessao.json")), escopo, endereco,
            criarTransporte = { HttpTransporte({ endereco }, ligarMs = 2_000, lerMs = 20_000, lerEventosMs = 10_000) },
            ligador = ligador,
        )
        val repo = RepositorioSync(
            contas.transporte, ArmazemFicheiros(File(pasta, "dados")), contas.sessao, { contas.token }, { contas.expirar(it) },
            escopo, ligador,
        ).also { contas.dadosLocais = it }
        val erros = ArrayList<String>()

        init {
            escopo.launch { repo.erros.collect { synchronized(erros) { erros += it } } }
        }

        suspend fun espera(ms: Long = 2_000, cond: (Estado) -> Boolean): Estado = withTimeout(ms) { repo.estado.first(cond) }

        /** Espera (consultando a cada 20 ms) que [cond] seja verdade. */
        suspend fun esperaQue(ms: Long, cond: () -> Boolean) = withTimeout(ms) {
            while (!cond()) delay(20)
        }

        fun fechar() = escopo.cancel()
    }

    @BeforeAll
    fun arrancar() {
        val temPython = runCatching { ProcessBuilder("python3", "--version").start().waitFor(10, TimeUnit.SECONDS) }.getOrDefault(false)
        assumeTrue(temPython && servidorPy.isFile, "sem python3 ou sem server.py: testes de integração ignorados")
        pastas = Files.createTempDirectory("bigorna-integracao").toFile()
        dados = File(pastas, "servidor").apply { mkdirs() }
        porta = ServerSocket(0).use { it.localPort }
        iniciarServidor()
    }

    private fun iniciarServidor() {
        val pb = ProcessBuilder("python3", servidorPy.absolutePath)
        pb.environment()["TREINOS_PORTA"] = porta.toString()
        pb.environment()["TREINOS_DADOS"] = dados.absolutePath
        pb.environment()["TREINOS_PING"] = "2"
        if (servidor == "python") pb.environment()["TREINOS_SERVIDOR"] = "python"
        pb.redirectErrorStream(true)
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(log))
        processo = pb.start()
        val ate = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < ate) {
            if (saude()) return
            Thread.sleep(100)
        }
        error("O servidor não arrancou: " + log.readText().takeLast(2000))
    }

    private fun pararServidor() {
        processo?.let {
            it.destroy()
            if (!it.waitFor(5, TimeUnit.SECONDS)) it.destroyForcibly().waitFor()
        }
        processo = null
    }

    private fun saude(): Boolean = try {
        val c = URL("http://127.0.0.1:$porta/api/saude").openConnection() as HttpURLConnection
        c.connectTimeout = 500; c.readTimeout = 500
        c.responseCode == 200
    } catch (e: Exception) {
        false
    }

    @AfterAll
    fun parar() {
        if (::a.isInitialized) a.fechar()
        if (::b.isInitialized) b.fechar()
        pararServidor()
        if (::pastas.isInitialized) pastas.deleteRecursively()
    }

    private suspend fun ligados(vararg f: Fone) = withTimeout(10_000) {
        for (x in f) x.repo.ligacao.first { it == Ligacao.LIGADO }
    }

    @Test
    @Order(1)
    fun registarEEntrarNosDoisTelemoveis() = runBlocking<Unit> {
        assertEquals(servidor == "rust", "\"servidor\":\"rust\"" in URL("http://127.0.0.1:$porta/api/saude").readText().replace(" ", ""))
        a = Fone("a")
        b = Fone("b")
        withTimeout(5_000) { a.contas.sessao.first { it != Sessao.ACarregar } }
        assertEquals(true, a.contas.estadoRegistos().getOrThrow().primeira)
        assertEquals(true, a.contas.registar("ana", "palavra-segura").getOrThrow())
        val s = assertIs<Sessao.Ativa>(a.contas.sessao.value)
        assertEquals("1", s.conta.uid)
        assertTrue(s.conta.admin)
        withTimeout(5_000) { b.contas.sessao.first { it != Sessao.ACarregar } }
        assertEquals("Nome de utilizador ou palavra-passe errados.", b.contas.entrar("ana", "errada-errada").exceptionOrNull()?.message)
        b.contas.entrar("ana", "palavra-segura").getOrThrow()
        a.repo.emPrimeiroPlano(true)
        b.repo.emPrimeiroPlano(true)
        ligados(a, b)
        a.espera { it.carregado }
        b.espera { it.carregado }
    }

    @Test
    @Order(2)
    fun alteracaoEmAChegaABEmMenosDe2s() = runBlocking<Unit> {
        val t0 = System.nanoTime()
        a.repo.gravarRotina(Rotina("r1", "Peito", ordem = 1))
        val e = b.espera { st -> st.rotinas.any { it.id == "r1" } }
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals("Peito", e.rotinas.single { it.id == "r1" }.nome)
        assertTrue(ms < 2_000, "demorou $ms ms")
        // e no sentido contrário, com uma nota fixa
        b.repo.gravarNotaEx("b-supino", "Banco a 30º")
        a.espera { it.notasEx["b-supino"] == "Banco a 30º" }
        assertTrue(a.erros.isEmpty() && b.erros.isEmpty(), "${a.erros} ${b.erros}")
    }

    @Test
    @Order(3)
    fun terminarTreinoEmALimpaOAtivoEmB() = runBlocking<Unit> {
        val t = Treino(
            id = "w1", nome = "Pernas", inicio = System.currentTimeMillis(),
            exercicios = listOf(ExTreino("b-agachamento", series = listOf(Serie(kg = 100.0, reps = 5.0, feito = true)))),
        )
        a.repo.gravarAtivo(t)
        b.espera(3_000) { it.ativo?.id == "w1" }
        // várias alterações seguidas: B acaba por ver a última
        for (i in 1..5) a.repo.gravarAtivo(t.copy(nome = "Pernas $i"))
        b.espera(3_000) { it.ativo?.nome == "Pernas 5" }
        val t0 = System.nanoTime()
        a.repo.terminarAtivo(t.copy(nome = "Pernas 5", fim = System.currentTimeMillis()), Rotina("r1", "Peito", ordem = 1, notas = "atualizada"))
        assertNull(a.repo.estado.value.ativo)
        val e = b.espera { it.ativo == null && it.treinos.any { x -> x.id == "w1" } }
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 2_000)
        assertEquals("atualizada", e.rotinas.single { it.id == "r1" }.notas)
        assertEquals(100.0, e.treinos.single { it.id == "w1" }.exercicios[0].series[0].kg)
        // Um envio atrasado do ativo (B ainda tinha o treino) não o ressuscita.
        b.repo.gravarAtivo(t.copy(nome = "fantasma"))
        b.repo.descarregar()
        delay(1_000)
        assertNull(b.repo.estado.value.ativo)
        assertNull(a.repo.estado.value.ativo)
        assertTrue(a.erros.isEmpty() && b.erros.isEmpty(), "${a.erros} ${b.erros}")
        // A app web vê o mesmo (GET /api/dados).
        val web = a.contas.transporte.pedir("GET", "/api/dados", null, a.contas.token) as JsonObject
        assertEquals(JsonNull, web["ativo"])
        assertTrue((web["treinos"] as JsonArray).any { ((it as JsonObject)["id"] as JsonPrimitive).content == "w1" })
    }

    @Test
    @Order(4)
    fun edicoesSemRedeJuntamDepoisDeReligar() = runBlocking<Unit> {
        // B perde a rede (endereço para uma porta fechada).
        val fechada = ServerSocket(0).use { it.localPort }
        b.endereco = "http://127.0.0.1:$fechada"
        b.repo.gravarRotina(Rotina("r1", "Peito (B)", ordem = 1)) // vai perder: A edita depois
        b.repo.gravarRotina(Rotina("rb", "Só de B"))
        b.repo.apagarTreino("w1")
        withTimeout(5_000) { b.repo.ligacao.first { it == Ligacao.SEM_LIGACAO } }
        b.esperaQue(5_000) { b.ligou >= 1 } // pediu para ligar o Tailscale
        delay(20)
        a.repo.gravarRotina(Rotina("r1", "Peito (A)", ordem = 1))
        a.repo.gravarRotina(Rotina("ra", "Só de A"))
        a.espera { st -> st.rotinas.any { it.id == "ra" } }
        delay(300)
        assertEquals(3, b.repo.porEnviar)
        assertEquals("Peito (B)", b.repo.estado.value.rotinas.single { it.id == "r1" }.nome)
        // Volta a rede.
        b.endereco = "http://127.0.0.1:$porta"
        b.repo.sincronizarAgora()
        val fim = { st: Estado ->
            st.rotinas.map { it.id }.toSet() == setOf("r1", "ra", "rb") &&
                st.rotinas.single { it.id == "r1" }.nome == "Peito (A)" && st.treinos.none { it.id == "w1" }
        }
        b.espera(10_000, fim)
        a.espera(3_000, fim)
        b.esperaQue(3_000) { b.repo.porEnviar == 0 }
        assertTrue(a.erros.isEmpty() && b.erros.isEmpty(), "${a.erros} ${b.erros}")
    }

    @Test
    @Order(5)
    fun importacaoGrandeEmBlocos() = runBlocking<Unit> {
        val n = 2_300
        val treinos = (1..n).map { Treino(id = "h$it", nome = "Hevy $it", inicio = it * 86_400_000L, importado = "hevy") }
        assertEquals(n, a.repo.importar(Pacote(treinos = treinos)))
        a.esperaQue(20_000) { a.repo.estado.value.treinos.size == n && a.repo.porEnviar == 0 }
        b.espera(20_000) { it.treinos.size == n }
        assertEquals(b.repo.estado.value.treinos.map { it.id }, a.repo.estado.value.treinos.map { it.id })
        assertEquals("h$n", b.repo.estado.value.treinos.first().id, "inicio descendente")
    }

    @Test
    @Order(6)
    fun servidorReiniciadoReligaSozinho() = runBlocking<Unit> {
        pararServidor()
        withTimeout(10_000) { a.repo.ligacao.first { it != Ligacao.LIGADO } }
        a.repo.gravarRotina(Rotina("rx", "Durante a falha"))
        delay(500)
        iniciarServidor()
        b.espera(40_000) { st -> st.rotinas.any { it.id == "rx" } }
        ligados(a, b)
    }

    @Test
    @Order(7)
    fun sessaoTerminadaNoutroTelemovelPedeParaEntrarSemPerderDados() = runBlocking<Unit> {
        assertEquals(1, a.contas.sairOutros().getOrThrow())
        // B nota pelo canal de eventos (fecha) e pela sincronização seguinte (401).
        b.repo.gravarRotina(Rotina("rz", "Depois de expirar"))
        withTimeout(10_000) { b.contas.sessao.first { it == Sessao.SemSessao } }
        assertEquals("Sessão expirada", b.contas.aviso.value)
        b.contas.entrar("ana", "palavra-segura").getOrThrow()
        a.espera(5_000) { st -> st.rotinas.any { it.id == "rz" } }
        b.esperaQue(3_000) { b.repo.porEnviar == 0 }
    }

    @Test
    @Order(8)
    fun sairApagaDadosLocais() = runBlocking<Unit> {
        b.contas.sair()
        assertEquals(Sessao.SemSessao, b.contas.sessao.value)
        assertTrue(b.repo.estado.value.rotinas.isEmpty())
        assertTrue(File(b.pasta, "dados").list().isNullOrEmpty())
        assertNull(SessaoFicheiro(File(b.pasta, "sessao.json")).ler()?.token)
    }

    @Test
    @Order(9)
    fun treinosPartilhadosEntreContas() = runBlocking<Unit> {
        // B passa a ser outra pessoa, com um exercício criado por ela.
        b.contas.registar("rui", "palavra-segura").getOrThrow()
        b.espera(5_000) { it.carregado }
        b.repo.gravarExercicio(Exercicio("c-caixa", "Saltos à caixa", "Pernas", tipo = TipoEx.REPS))
        b.repo.gravarTreino(
            Treino(
                "wr", "Pernas do Rui", inicio = 9_000_000_000_000, fim = 9_000_000_060_000, notas = "segredo",
                exercicios = listOf(
                    ExTreino("b-agachamento", nota = "segredo", series = listOf(Serie(kg = 80.0, reps = 5.0, rpe = 9.0, feito = true))),
                    ExTreino("c-caixa", series = listOf(Serie(reps = 12.0, feito = true))),
                ),
            ),
        )
        b.esperaQue(5_000) { b.repo.porEnviar == 0 }
        val p = PartilhadosServidor(a.contas.sessao, a.contas::pedirComSessao, File(a.pasta, "partilhados.json"), a.escopo)
        p.atualizar().getOrThrow()
        val v = p.partilhados.value
        assertEquals(listOf("rui"), v.pessoas.map { it.nome })
        val t = v.treinos.single()
        assertEquals("Pernas do Rui", t.treino.nome)
        assertEquals("", t.treino.notas + t.treino.exercicios[0].nota)
        assertNull(t.treino.exercicios[0].series[0].rpe)
        assertEquals(EstatTreino(400.0, 2), v.analises.getValue(t.pessoa).estat(t.treino))
        assertEquals("Saltos à caixa", v.analises.getValue(t.pessoa).ex("c-caixa").nome)
        // O Rui deixa de partilhar.
        assertEquals(true, assertIs<Sessao.Ativa>(b.contas.sessao.value).conta.partilha)
        b.contas.mudarPartilha(false).getOrThrow()
        assertEquals(false, b.contas.atualizarConta().getOrThrow().partilha)
        p.atualizar().getOrThrow()
        assertEquals(Partilhados(lido = true), p.partilhados.value)
    }
}
