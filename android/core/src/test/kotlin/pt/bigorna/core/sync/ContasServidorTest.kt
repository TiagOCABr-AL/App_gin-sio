package pt.bigorna.core.sync

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.modelo.Perfil
import pt.bigorna.core.modelo.Rotina
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ContasServidorTest {

    private class DadosFalsos : DadosLocais {
        var apagados = 0
        var enviados = 0
        override suspend fun enviarPendentes(limiteMs: Long): Boolean { enviados++; return true }
        override suspend fun apagarDadosLocais() { apagados++ }
    }

    private fun TestScope.contas(srv: ServidorFalso, s: SessaoMemoria = SessaoMemoria(), ligar: (() -> Unit)? = null): Pair<ContasServidor, DadosFalsos> {
        val disp = StandardTestDispatcher(testScheduler)
        val c = ContasServidor(
            armazemSessao = s,
            escopo = escopoApp(),
            servidorPorDefeito = "casa.ts.net",
            criarTransporte = { srv.transporte() },
            ligador = ligar?.let { LigadorRede(it, 60_000) { testScheduler.currentTime } },
            io = disp,
        )
        val d = DadosFalsos()
        c.dadosLocais = d
        return c to d
    }

    @Test
    fun arranqueSemSessaoEEntrar() = testeSync {
        val srv = ServidorFalso()
        srv.criarConta("ana", "segredo123")
        val s = SessaoMemoria()
        val (c, d) = contas(srv, s)
        assertEquals(Sessao.ACarregar, c.sessao.value)
        advanceUntilIdle()
        assertEquals(Sessao.SemSessao, c.sessao.value)
        assertEquals("https://casa.ts.net", c.servidor.value)
        val r = c.entrar("  Ana ", "errada1234")
        assertEquals("Nome de utilizador ou palavra-passe errados.", r.exceptionOrNull()?.message)
        assertTrue(c.entrar("ana", "segredo123").isSuccess)
        val a = assertIs<Sessao.Ativa>(c.sessao.value)
        assertEquals("1", a.conta.uid)
        assertEquals(1_765_000_000_500L, a.conta.criado)
        assertEquals(170.0, a.conta.perfil.altura)
        advanceUntilIdle()
        assertNotNull(s.dados?.token)
        assertEquals("1", s.dados?.dono)
        assertEquals(0, d.apagados)
    }

    @Test
    fun enderecoGuardadoPelaVersao10PassaAHttp() = testeSync {
        // A 1.0 guardava "https://" nos IPs; sem sessão iniciada corrige-se ao abrir.
        val (semSessao, _) = contas(ServidorFalso(), SessaoMemoria(DadosSessao("https://100.86.103.70")))
        val (comSessao, _) = contas(
            ServidorFalso().also { it.offline = true },
            SessaoMemoria(DadosSessao("https://100.86.103.70", "tok9", ContaGuardada("3", "rui"), "3")),
        )
        advanceUntilIdle()
        assertEquals("http://100.86.103.70", semSessao.servidor.value)
        assertEquals("https://100.86.103.70", comSessao.servidor.value)
    }

    @Test
    fun abreSemRedeComASessaoGuardada() = testeSync {
        val srv = ServidorFalso()
        srv.offline = true
        val s = SessaoMemoria(DadosSessao("http://192.168.1.122", "tok9", ContaGuardada("3", "rui"), "3"))
        val (c, _) = contas(srv, s)
        advanceUntilIdle()
        val a = assertIs<Sessao.Ativa>(c.sessao.value)
        assertEquals("rui", a.conta.nome)
        assertEquals("http://192.168.1.122", c.servidor.value)
        assertEquals("tok9", c.token)
    }

    @Test
    fun sessaoExpiradaGuardaDonoEAvisa() = testeSync {
        val srv = ServidorFalso()
        val u = srv.criarConta("ana")
        val tok = srv.novaSessao(u)
        val s = SessaoMemoria(DadosSessao("x.ts.net", tok, ContaGuardada("1", "ana"), "1"))
        val (c, d) = contas(srv, s)
        advanceUntilIdle()
        assertIs<Sessao.Ativa>(c.sessao.value)
        srv.sessoes.clear()
        // Pedido com sessão → 401 → expira.
        assertIs<SessaoExpirada>(c.sairOutros().exceptionOrNull())
        advanceUntilIdle()
        assertEquals(Sessao.SemSessao, c.sessao.value)
        assertEquals("Sessão expirada", c.aviso.value)
        assertNull(s.dados?.token)
        assertEquals("1", s.dados?.dono)
        // Mesma conta outra vez: dados locais ficam.
        assertTrue(c.entrar("ana", "palavra-passe").isSuccess)
        assertEquals(0, d.apagados)
        assertNull(c.aviso.value)
    }

    @Test
    fun expiracaoDeTokenAntigoEIgnorada() = testeSync {
        val srv = ServidorFalso()
        srv.criarConta("ana")
        val (c, _) = contas(srv)
        advanceUntilIdle()
        c.entrar("ana", "palavra-passe")
        c.expirar("token-velho")
        advanceUntilIdle()
        assertIs<Sessao.Ativa>(c.sessao.value)
    }

    @Test
    fun outraContaApagaDadosLocais() = testeSync {
        val srv = ServidorFalso()
        srv.criarConta("ana")
        srv.criarConta("rui")
        val s = SessaoMemoria(DadosSessao("x.ts.net", null, ContaGuardada("1", "ana"), "1"))
        val (c, d) = contas(srv, s)
        advanceUntilIdle()
        assertTrue(c.entrar("rui", "palavra-passe").isSuccess)
        assertEquals(1, d.apagados)
        assertEquals("2", s.dados?.dono)
    }

    @Test
    fun sairEnviaPendentesTerminaNoServidorEApaga() = testeSync {
        val srv = ServidorFalso()
        srv.criarConta("ana")
        val s = SessaoMemoria()
        val (c, d) = contas(srv, s)
        advanceUntilIdle()
        c.entrar("ana", "palavra-passe")
        var parouDescanso = false
        c.antesDeSair = { parouDescanso = true }
        c.sair()
        advanceUntilIdle()
        assertTrue(parouDescanso)
        assertEquals(1, d.enviados)
        assertEquals(1, d.apagados)
        assertEquals(Sessao.SemSessao, c.sessao.value)
        assertTrue("POST /api/sair" in srv.pedidos)
        assertTrue(srv.sessoes.isEmpty())
        assertEquals(DadosSessao("https://casa.ts.net"), s.dados)
    }

    @Test
    fun servidorAntigoSemTokenESemLigacao() = testeSync {
        val srv = ServidorFalso()
        srv.criarConta("ana")
        var ligou = 0
        val (c, _) = contas(srv) { ligou++ }
        advanceUntilIdle()
        srv.offline = true
        assertEquals("Sem ligação ao servidor", c.entrar("ana", "palavra-passe").exceptionOrNull()?.message)
        assertEquals("Sem ligação ao servidor", c.estadoRegistos().exceptionOrNull()?.message)
        assertEquals(1, ligou, "liga o Tailscale no máx. 1×/min")
        srv.offline = false
        // Um transporte que devolve {"ok":true} sem token (servidor antigo):
        val antigo = object : Transporte by srv.transporte() {
            override suspend fun pedir(metodo: String, caminho: String, corpo: String?, token: String?) =
                kotlinx.serialization.json.buildJsonObject { put("ok", kotlinx.serialization.json.JsonPrimitive(true)) }
        }
        val c2 = ContasServidor(SessaoMemoria(), escopoApp(), "x", { antigo }, io = StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        assertEquals(Mensagens.SERVIDOR_ANTIGO, c2.entrar("ana", "x").exceptionOrNull()?.message)
    }

    @Test
    fun registarDevolvePrimeiraEDefinirServidorGrava() = testeSync {
        val srv = ServidorFalso()
        val s = SessaoMemoria()
        val (c, _) = contas(srv, s)
        advanceUntilIdle()
        assertEquals(true, c.estadoRegistos().getOrNull()?.primeira)
        assertEquals(true, c.registar("ana", "palavra-passe").getOrNull())
        assertEquals("Esse nome de utilizador já existe.", c.registar("ana", "palavra-passe").exceptionOrNull()?.message)
        c.definirServidor("192.168.1.122/")
        advanceUntilIdle()
        assertEquals("http://192.168.1.122", c.servidor.value)
        assertEquals("http://192.168.1.122", s.dados?.servidor)
        assertTrue(s.dados?.token != null, "mudar o endereço não termina a sessão")
    }

    @Test
    fun uidInvalidoNaoChegaAoServidor() = testeSync {
        val srv = ServidorFalso()
        srv.criarConta("ana")
        val (c, _) = contas(srv)
        advanceUntilIdle()
        c.entrar("ana", "palavra-passe")
        val n = srv.pedidos.size
        assertEquals(Mensagens.CONTA_NAO_ENCONTRADA, c.senhaTemporaria("../1").exceptionOrNull()?.message)
        assertEquals(n, srv.pedidos.size)
    }

    @Test
    fun contasERepositorioJuntos() = testeSync {
        // Fluxo completo: entrar → repositório carrega e sincroniza → sair apaga.
        val srv = ServidorFalso()
        srv.criarConta("ana")
        val s = SessaoMemoria()
        val disp = StandardTestDispatcher(testScheduler)
        val c = ContasServidor(s, escopoApp(), "x", { srv.transporte() }, io = disp)
        val pasta = Files.createTempDirectory("bigorna").toFile()
        val repo = RepositorioSync(c.transporte, ArmazemFicheiros(pasta), c.sessao, { c.token }, { c.expirar(it) }, escopoApp(), null, disp, disp)
        c.dadosLocais = repo
        advanceUntilIdle()
        c.entrar("ana", "palavra-passe")
        advanceUntilIdle()
        repo.gravarRotina(Rotina("r1", "Peito"))
        advanceUntilIdle()
        assertEquals(0, repo.porEnviar)
        srv.sessoes.clear()
        repo.gravarRotina(Rotina("r2", "Costas"))
        advanceUntilIdle()
        assertEquals(Sessao.SemSessao, c.sessao.value)
        assertEquals("Sessão expirada", c.aviso.value)
        assertTrue("\"id\":\"r2\"" in File(pasta, "pendentes.json").readText(), "a fila fica guardada")
        c.entrar("ana", "palavra-passe")
        advanceUntilIdle()
        assertEquals(0, repo.porEnviar)
        assertEquals(setOf("r1", "r2"), repo.estado.value.rotinas.map { it.id }.toSet())
        c.gravarPerfil(Perfil(nome = "Ana"))
        c.sair()
        advanceUntilIdle()
        assertTrue(pasta.delete(), "sem ficheiros lá dentro")
        assertTrue(repo.estado.value.rotinas.isEmpty())
    }
}
