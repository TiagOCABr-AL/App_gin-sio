package pt.bigorna.core.sync

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LeitorSseTest {
    @Test
    fun eventosComentariosEVariasLinhas() {
        val l = LeitorSse()
        val saida = listOf(
            ": ping", "", "data: {\"seq\": 1}", "", "event: x", "id: 3", "data:a", "data: b\r", "", "retry: 5", "", "data", "",
        ).mapNotNull { l.linha(it) }
        assertEquals(listOf("{\"seq\": 1}", "a\nb", ""), saida)
    }
}

class ServidoresTest {
    @Test
    fun normalizar() {
        assertEquals("https://bxtjservidor.tail1234.ts.net", Servidores.normalizar("  bxtjservidor.tail1234.ts.net/ "))
        assertEquals("http://192.168.1.122", Servidores.normalizar("192.168.1.122"))
        assertEquals("http://192.168.1.122:8080", Servidores.normalizar("192.168.1.122:8080/"))
        assertEquals("http://localhost:8080", Servidores.normalizar("localhost:8080"))
        assertEquals("https://x.ts.net/base", Servidores.normalizar("HTTPS://x.ts.net/base//"))
        assertEquals("http://100.101.102.103", Servidores.normalizar("http://100.101.102.103"))
        assertEquals("http://100.86.103.70", Servidores.normalizar(" 100.86.103.70 "))
        assertEquals("http://bxtjservidor", Servidores.normalizar("bxtjservidor/"))
        assertEquals("", Servidores.normalizar("   "))
        assertTrue(Servidores.valido("https://x.ts.net"))
        assertTrue(!Servidores.valido("https://"))
        assertTrue(!Servidores.valido("ftp://x"))
    }

    @Test
    fun corrigirIpComHttps() {
        assertEquals("http://100.86.103.70", Servidores.corrigirIpComHttps("https://100.86.103.70"))
        assertEquals("http://192.168.1.122:8080", Servidores.corrigirIpComHttps("https://192.168.1.122:8080"))
        assertEquals("http://192.168.1.122", Servidores.corrigirIpComHttps("http://192.168.1.122"))
        assertEquals("https://x.ts.net", Servidores.corrigirIpComHttps("https://x.ts.net"))
        assertEquals("", Servidores.corrigirIpComHttps(""))
    }

    @Test
    fun precisaTailscale() {
        assertTrue(Servidores.precisaTailscale("https://bxtjservidor.tail1234.ts.net"))
        assertTrue(Servidores.precisaTailscale("bxtjservidor"))
        assertTrue(Servidores.precisaTailscale("http://100.101.102.103:8080"))
        assertTrue(!Servidores.precisaTailscale("http://192.168.1.122"))
        assertTrue(!Servidores.precisaTailscale("http://100.200.1.1"))
        assertTrue(!Servidores.precisaTailscale("localhost:8080"))
        assertTrue(!Servidores.precisaTailscale(""))
    }

    @Test
    fun ligadorRespeitaIntervalo() {
        var t = 0L
        var n = 0
        val l = LigadorRede({ n++; throw IllegalStateException("sem tailscale") }, 60_000) { t }
        assertTrue(l.tentar())
        t = 59_999
        assertTrue(!l.tentar())
        t = 60_000
        assertTrue(l.tentar())
        assertEquals(2, n)
    }
}

class HttpTransporteTest {
    private lateinit var srv: HttpServer
    private var porta = 0
    private val ultimo = AtomicReference<Map<String, String>>()
    private val sseFechada = CountDownLatch(1)

    @BeforeTest
    fun antes() {
        srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        srv.executor = Executors.newCachedThreadPool()
        porta = srv.address.port
        fun responder(x: HttpExchange, codigo: Int, corpo: String, tipo: String = "application/json") {
            val b = corpo.toByteArray()
            x.responseHeaders.add("Content-Type", tipo)
            x.sendResponseHeaders(codigo, if (b.isEmpty()) -1 else b.size.toLong())
            if (b.isNotEmpty()) x.responseBody.use { it.write(b) } else x.close()
        }
        srv.createContext("/eco") { x ->
            val corpo = x.requestBody.readBytes().decodeToString()
            ultimo.set(
                mapOf(
                    "auth" to (x.requestHeaders.getFirst("Authorization") ?: ""),
                    "tipo" to (x.requestHeaders.getFirst("Content-Type") ?: ""),
                    "metodo" to x.requestMethod,
                    "corpo" to corpo,
                ),
            )
            responder(x, 200, "{\"ok\":true,\"recebi\":${corpo.ifEmpty { "null" }}}")
        }
        // Como uma ligação reaproveitada que o outro lado já tinha fechado: o 1.º pedido morre sem resposta.
        val cortados = java.util.concurrent.atomic.AtomicInteger()
        for (caminho in listOf("/api/sync", "/api/entrar")) srv.createContext(caminho) { x ->
            if (cortados.getAndIncrement() % 2 == 0) x.close() else responder(x, 200, "{\"ok\":true}")
        }
        srv.createContext("/erro400") { x -> responder(x, 400, "{\"erro\":\"Pedido inválido: \\\"desde\\\"\"}") }
        srv.createContext("/erro401") { x -> responder(x, 401, "{\"erro\":\"Sessão expirada\"}") }
        srv.createContext("/erro502") { x -> responder(x, 502, "<html>Bad Gateway</html>", "text/html") }
        srv.createContext("/erro500") { x -> responder(x, 500, "oops", "text/plain") }
        srv.createContext("/html") { x -> responder(x, 200, "<html>portal</html>", "text/html") }
        srv.createContext("/vazio") { x -> responder(x, 200, "") }
        srv.createContext("/pendurado") { x -> Thread.sleep(20_000); responder(x, 200, "{}") }
        srv.createContext("/eventos") { x ->
            x.responseHeaders.add("Content-Type", "text/event-stream")
            x.sendResponseHeaders(200, 0)
            val o = x.responseBody
            try {
                o.write("data: {\"seq\": 1}\n\n: ping\n\n".toByteArray()); o.flush()
                Thread.sleep(100)
                o.write("data: {\"seq\": 2}\n\n".toByteArray()); o.flush()
                while (true) {
                    Thread.sleep(100)
                    o.write(": ping\n\n".toByteArray()); o.flush()
                }
            } catch (e: Exception) {
                sseFechada.countDown()
            } finally {
                runCatching { x.close() }
            }
        }
        srv.createContext("/eventos-mudos") { x ->
            x.sendResponseHeaders(200, 0)
            try { Thread.sleep(10_000) } catch (e: InterruptedException) { }
            runCatching { x.close() }
        }
        srv.start()
    }

    @AfterTest
    fun depois() {
        srv.stop(0)
        (srv.executor as java.util.concurrent.ExecutorService).shutdownNow()
    }

    private fun transporte(lerEventosMs: Int = 60_000, lerMs: Int = 60_000) =
        HttpTransporte({ "127.0.0.1:$porta" }, Dispatchers.IO, 2_000, lerMs, lerEventosMs)

    @Test
    fun pedidoJsonComBearerEContentType() = runBlocking<Unit> {
        val r = transporte().pedir("POST", "/eco", "{\"a\":\"ç\"}", "tok123") as JsonObject
        assertEquals(JsonPrimitive(true), r["ok"])
        assertEquals("ç", ((r["recebi"] as JsonObject)["a"] as JsonPrimitive).content)
        val h = ultimo.get()
        assertEquals("Bearer tok123", h["auth"])
        assertTrue(h.getValue("tipo").startsWith("application/json"))
        transporte().pedir("GET", "/eco")
        assertEquals("", ultimo.get()["auth"])
        assertEquals("GET", ultimo.get()["metodo"])
    }

    @Test
    fun errosDoServidor() = runBlocking<Unit> {
        val t = transporte()
        val e400 = assertFailsWith<ErroServidor> { t.pedir("POST", "/erro400", "{}") }
        assertEquals(400, e400.estado)
        assertEquals("Pedido inválido: \"desde\"", e400.message)
        assertEquals("Sessão expirada", assertFailsWith<SessaoExpirada> { t.pedir("GET", "/erro401") }.message)
        assertFailsWith<SemLigacao> { t.pedir("GET", "/erro502") }
        assertEquals("Erro do servidor (HTTP 500)", assertFailsWith<ErroServidor> { t.pedir("GET", "/erro500") }.message)
        assertEquals(Mensagens.RESPOSTA_INVALIDA, assertFailsWith<ErroServidor> { t.pedir("GET", "/html") }.message)
        assertEquals(kotlinx.serialization.json.JsonNull, t.pedir("GET", "/vazio"))
    }

    @Test
    fun semServidorOuSemLigacao() = runBlocking<Unit> {
        assertEquals(Mensagens.SEM_SERVIDOR, assertFailsWith<ErroServidor> { HttpTransporte({ "" }).pedir("GET", "/x") }.message)
        val livre = ServerSocket(0).use { it.localPort }
        val e = assertFailsWith<SemLigacao> { HttpTransporte({ "http://127.0.0.1:$livre" }).pedir("GET", "/x") }
        assertEquals("Sem ligação ao servidor", e.message)
    }

    @Test
    fun ligacaoCortadaRepeteSoOQueNaoFazMalRepetir() = runBlocking<Unit> {
        val t = transporte()
        assertEquals("{\"ok\":true}", t.pedirTexto("POST", "/api/sync", "{}", null))
        assertFailsWith<SemLigacao> { t.pedir("POST", "/api/entrar", "{}") }
    }

    @Test
    fun cancelarFechaALigacaoLogo() = runBlocking<Unit> {
        val t = transporte()
        val inicio = System.nanoTime()
        val job = launch(Dispatchers.IO) { t.pedir("GET", "/pendurado") }
        delay(300)
        job.cancel()
        withTimeout(2_000) { job.join() }
        assertTrue((System.nanoTime() - inicio) / 1_000_000 < 3_000)
    }

    @Test
    fun eventosSseECancelamento() = runBlocking<Unit> {
        val eventos = withTimeout(5_000) { transporte().eventos("/eventos", "t").take(2).toList() }
        assertEquals(listOf("{\"seq\": 1}", "{\"seq\": 2}"), eventos)
        // Ao cancelar (take), a ligação fecha: o servidor nota ao escrever o próximo ping.
        assertTrue(sseFechada.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun eventosSemNadaDaoSemLigacaoAoFimDoTempoDeLeitura() = runBlocking<Unit> {
        val inicio = System.nanoTime()
        assertFailsWith<SemLigacao> { withTimeout(5_000) { transporte(lerEventosMs = 500).eventos("/eventos-mudos", "t").toList() } }
        assertTrue((System.nanoTime() - inicio) / 1_000_000 < 4_000)
    }

    @Test
    fun eventos401() = runBlocking<Unit> {
        assertFailsWith<SessaoExpirada> { transporte().eventos("/erro401", "t").toList() }
    }
}
