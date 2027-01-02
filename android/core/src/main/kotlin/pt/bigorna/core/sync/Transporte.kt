package pt.bigorna.core.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import java.util.UUID

/**
 * Canal de comunicação com o servidor de casa (JSON sobre HTTP + eventos SSE).
 *
 * Todas as falhas chegam como [ErroSync] (mensagem pt-PT pronta a mostrar):
 * [SemLigacao], [SessaoExpirada] (HTTP 401) ou [ErroServidor] (`{"erro": "..."}` do servidor).
 * Implementações: [HttpTransporte] (real) e um servidor falso nos testes.
 */
interface Transporte {
    /**
     * Faz um pedido e devolve o corpo da resposta já lido como JSON ([JsonNull] se vier vazio).
     *
     * @param metodo "GET", "POST", "PUT" ou "DELETE".
     * @param caminho a partir da raiz do servidor, ex.: "/api/sync".
     * @param corpo JSON já codificado (enviado com `Content-Type: application/json`), ou null sem corpo.
     * @param token sessão (`Authorization: Bearer`), ou null nos pedidos sem sessão.
     */
    suspend fun pedir(metodo: String, caminho: String, corpo: String? = null, token: String? = null): JsonElement

    /** Como [pedir], mas devolve o corpo da resposta tal como chegou. */
    suspend fun pedirTexto(metodo: String, caminho: String, corpo: String?, token: String?): String =
        pedir(metodo, caminho, corpo, token).toString()

    /**
     * Identifica esta app aberta perante o servidor (vai em todos os pedidos), para ele não lhe devolver pelo canal de
     * eventos o que ela própria gravou. Null se não se identificar.
     */
    val dispositivo: String? get() = null

    /**
     * Abre o canal de eventos (Server-Sent Events) e emite o conteúdo de cada evento `data:`.
     * O fluxo é frio: liga ao ser recolhido e desliga ao ser cancelado. Termina normalmente se o servidor fechar
     * a ligação, ou com [ErroSync] em caso de falha (incluindo silêncio maior que o tempo de leitura).
     */
    fun eventos(caminho: String, token: String): Flow<String>
}

/**
 * [Transporte] sobre `java.net.HttpURLConnection` (existe no Android e em qualquer JVM; sem dependências).
 *
 * - Pedidos: `Accept`/`Content-Type: application/json`, `Content-Length` fixo, `Authorization: Bearer <token>`.
 *   Tempo para ligar [ligarMs]; tempo de leitura [lerMs].
 * - Eventos: tempo de leitura [lerEventosMs] (> intervalo de `: ping` do servidor, 25 s), por isso uma ligação
 *   "morta" (ex.: o telemóvel mudou de rede) é detetada e refeita.
 * - O trabalho bloqueante corre em [io]; cancelar a corrotina fecha a ligação (não fica nenhuma thread presa).
 * - 502/503/504 sem JSON (o proxy do Tailscale sem o servidor por trás) conta como [SemLigacao].
 *
 * @param servidor endereço base atual (lido a cada pedido; ver [Servidores.normalizar]).
 */
class HttpTransporte(
    private val servidor: () -> String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val ligarMs: Int = 10_000,
    private val lerMs: Int = 20_000,
    private val lerEventosMs: Int = 60_000,
) : Transporte {

    override val dispositivo: String = UUID.randomUUID().toString()

    override suspend fun pedir(metodo: String, caminho: String, corpo: String?, token: String?): JsonElement {
        val texto = pedirTexto(metodo, caminho, corpo, token)
        if (texto.isBlank()) return JsonNull
        val json = try {
            LEITOR.parseToJsonElement(texto)
        } catch (e: Exception) {
            throw ErroServidor(200, Mensagens.RESPOSTA_INVALIDA, e)
        }
        // Só objetos e listas (uma página HTML, ex.: portal de rede, não é resposta do servidor).
        if (json !is JsonObject && json !is JsonArray) throw ErroServidor(200, Mensagens.RESPOSTA_INVALIDA)
        return json
    }

    override suspend fun pedirTexto(metodo: String, caminho: String, corpo: String?, token: String?): String =
        try {
            fazer(metodo, caminho, corpo, token)
        } catch (e: IOException) {
            // A ligação reaproveitada de um pedido anterior podia já estar fechada do outro lado. Repetir não faz mal:
            // ler não muda nada e sincronizar duas vezes o mesmo dá o mesmo.
            val seguro = metodo == "GET" || caminho == "/api/sync"
            val semRede = e is SocketTimeoutException || e is ConnectException || e is NoRouteToHostException || e is UnknownHostException
            if (!seguro || semRede) throw SemLigacao(e)
            try {
                fazer(metodo, caminho, corpo, token)
            } catch (e: IOException) {
                throw SemLigacao(e)
            }
        }

    /** @throws IOException se a rede falhar. */
    private suspend fun fazer(metodo: String, caminho: String, corpo: String?, token: String?): String {
        val conn = abrir(metodo, caminho, token, lerMs)
        return bloqueante(conn) {
            try {
                conn.setRequestProperty("Accept", "application/json")
                if (corpo != null) {
                    val bytes = corpo.toByteArray(Charsets.UTF_8)
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.setFixedLengthStreamingMode(bytes.size)
                    conn.outputStream.use { it.write(bytes) }
                }
                val codigo = conn.responseCode
                val texto = lerTudo(if (codigo >= 400) conn.errorStream else conn.inputStream)
                if (codigo >= 400) throw erroHttp(codigo, texto)
                texto
            } catch (e: IOException) {
                conn.disconnect()
                throw e
            }
        }
    }

    override fun eventos(caminho: String, token: String): Flow<String> = callbackFlow {
        val conn = abrir("GET", caminho, token, lerEventosMs)
        conn.setRequestProperty("Accept", "text/event-stream")
        conn.setRequestProperty("Cache-Control", "no-cache")
        // Sem compressão: cada evento tem de chegar no momento em que é enviado.
        conn.setRequestProperty("Accept-Encoding", "identity")
        val leitor = launch(io) {
            try {
                val codigo = conn.responseCode
                if (codigo != 200) throw erroHttp(codigo, lerTudo(if (codigo >= 400) conn.errorStream else conn.inputStream))
                val sse = LeitorSse()
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                    while (true) {
                        val linha = r.readLine() ?: break
                        sse.linha(linha)?.let { send(it) }
                    }
                }
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                close(SemLigacao(e))
            } catch (e: Exception) {
                close(e)
            }
        }
        awaitClose {
            leitor.cancel()
            conn.disconnect()
        }
    }

    /** Cria a ligação (ainda sem ligar à rede). */
    private fun abrir(metodo: String, caminho: String, token: String?, leituraMs: Int): HttpURLConnection {
        val base = Servidores.normalizar(servidor())
        if (base.isEmpty()) throw ErroServidor(0, Mensagens.SEM_SERVIDOR)
        val url = try {
            URL(base + caminho)
        } catch (e: MalformedURLException) {
            throw ErroServidor(0, Mensagens.SERVIDOR_INVALIDO, e)
        }
        val conn = try {
            url.openConnection() as HttpURLConnection
        } catch (e: IOException) {
            throw SemLigacao(e)
        } catch (e: ClassCastException) {
            throw ErroServidor(0, Mensagens.SERVIDOR_INVALIDO, e)
        }
        conn.requestMethod = metodo
        conn.connectTimeout = ligarMs
        conn.readTimeout = leituraMs
        conn.useCaches = false
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "BIGorna-Android")
        conn.setRequestProperty("X-Dispositivo", dispositivo)
        if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
        return conn
    }

    /**
     * Corre [bloco] (bloqueante) em [io]. Se a corrotina for cancelada a meio, fecha a ligação: a leitura
     * bloqueada falha logo e a thread fica livre.
     */
    private suspend fun <T> bloqueante(conn: HttpURLConnection, bloco: () -> T): T = coroutineScope {
        val trabalho = async(io) {
            try {
                bloco()
            } catch (e: Exception) {
                // Falha provocada por fechar a ligação ao cancelar: é cancelamento, não erro de rede.
                if (!isActive) throw CancellationException("cancelado").apply { initCause(e) }
                throw e
            }
        }
        try {
            trabalho.await()
        } catch (e: CancellationException) {
            conn.disconnect()
            throw e
        }
    }

    companion object {
        private val LEITOR = Json { isLenient = false }

        private fun lerTudo(s: InputStream?): String = s?.use { String(it.readBytes(), Charsets.UTF_8) } ?: ""

        /** Converte uma resposta de erro HTTP na exceção certa. */
        internal fun erroHttp(codigo: Int, texto: String): ErroSync {
            val msg = mensagemErro(texto)
            return when {
                codigo == 401 -> SessaoExpirada(msg ?: Mensagens.SESSAO_EXPIRADA)
                msg == null && (codigo == 502 || codigo == 503 || codigo == 504) -> SemLigacao()
                else -> ErroServidor(codigo, msg ?: "Erro do servidor (HTTP $codigo)")
            }
        }

        /** O campo `"erro"` de um corpo JSON de erro, ou null. */
        internal fun mensagemErro(texto: String): String? = try {
            ((LEITOR.parseToJsonElement(texto) as? JsonObject)?.get("erro") as? JsonPrimitive)
                ?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Leitor de Server-Sent Events, linha a linha (sem threads, testável).
 * Junta as linhas `data:` de um evento e devolve-o na linha vazia que o termina; ignora comentários (`: ping`)
 * e os outros campos (`event`, `id`, `retry`).
 */
class LeitorSse {
    private val dados = StringBuilder()
    private var temDados = false

    /** Processa uma linha (sem o fim de linha). Devolve o conteúdo de um evento completo, ou null. */
    fun linha(texto: String): String? {
        val l = texto.removeSuffix("\r")
        if (l.isEmpty()) {
            if (!temDados) return null
            val r = dados.toString()
            dados.setLength(0)
            temDados = false
            return r
        }
        if (l.startsWith(":")) return null
        val i = l.indexOf(':')
        val campo = if (i < 0) l else l.substring(0, i)
        if (campo != "data") return null
        var valor = if (i < 0) "" else l.substring(i + 1)
        if (valor.startsWith(" ")) valor = valor.substring(1)
        if (temDados) dados.append('\n')
        dados.append(valor)
        temDados = true
        return null
    }
}

/** Endereços do servidor. */
object Servidores {
    private val ESQUEMA = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    /**
     * Normaliza o endereço escrito pelo utilizador:
     * - tira espaços e as barras finais;
     * - sem esquema, junta `https://` — exceto para endereços IP e nomes sem pontos (`localhost`, nome curto do
     *   Tailscale), que levam `http://` (o `server.py` não tem HTTPS; o HTTPS vem do `tailscale serve`, cujo
     *   certificado só vale para o nome completo `*.ts.net`);
     * - o esquema fica em minúsculas. Vazio continua vazio.
     *
     * Ex.: "bxtjservidor.tail1234.ts.net/" → "https://bxtjservidor.tail1234.ts.net";
     * "192.168.1.122" → "http://192.168.1.122".
     */
    fun normalizar(url: String): String {
        var u = url.trim().trimEnd('/')
        if (u.isEmpty()) return ""
        val m = ESQUEMA.find(u)
        u = if (m == null) {
            val anfitriao = u.substringBefore('/').substringBefore(':')
            val local = IPV4.matches(anfitriao) || !anfitriao.contains('.') || u.startsWith("[")
            (if (local) "http://" else "https://") + u
        } else {
            m.value.lowercase() + u.substring(m.value.length)
        }
        return u.trimEnd('/')
    }

    /**
     * A versão 1.0 juntava `https://` também aos IPs e guardava o endereço assim; o servidor não tem HTTPS por IP.
     * Devolve esses endereços com `http://`; os outros ficam iguais.
     */
    fun corrigirIpComHttps(url: String): String {
        val resto = url.removePrefix("https://")
        if (resto == url || !IPV4.matches(resto.substringBefore('/').substringBefore(':'))) return url
        return "http://$resto"
    }

    /**
     * true se o endereço só se alcança pelo Tailscale: nomes `*.ts.net`, nomes curtos MagicDNS (sem pontos) e IPs do
     * tailnet (100.64.0.0/10). Endereços da rede de casa (ex.: 192.168.1.122) não precisam.
     */
    fun precisaTailscale(url: String): Boolean {
        val anfitriao = try {
            URI(normalizar(url)).host
        } catch (e: Exception) {
            null
        }?.lowercase()?.trimEnd('.') ?: return false
        if (anfitriao == "localhost") return false
        if (anfitriao.endsWith(".ts.net")) return true
        if (IPV4.matches(anfitriao)) {
            val p = anfitriao.split('.').map { it.toInt() }
            return p[0] == 100 && p[1] in 64..127
        }
        return !anfitriao.contains('.') && !anfitriao.contains(':')
    }

    /** true se [url] (já normalizado) parece um endereço HTTP(S) utilizável. */
    fun valido(url: String): Boolean = try {
        val uri = URI(url)
        (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrEmpty()
    } catch (e: Exception) {
        false
    }
}

/**
 * Pede à rede para ligar (no Android: ligar o Tailscale), no máximo uma vez por [intervaloMs].
 * Partilhado pelas contas (ecrã de entrada) e pelo repositório (ligação ao vivo).
 *
 * @param acao o que fazer (ex.: `Tailscale.ligar(context)`); falhas da ação são ignoradas.
 * @param agora relógio monotónico em ms (nos testes, o tempo virtual).
 */
class LigadorRede(
    private val acao: () -> Unit,
    private val intervaloMs: Long = 60_000,
    private val agora: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var ultimo: Long? = null

    /** Corre a ação se a última foi há mais de [intervaloMs]. Devolve true se correu. */
    @Synchronized
    fun tentar(): Boolean {
        val t = agora()
        val u = ultimo
        if (u != null && t - u < intervaloMs) return false
        ultimo = t
        try {
            acao()
        } catch (e: Exception) {
            // ex.: Tailscale desinstalado entretanto; não é um erro da app
        }
        return true
    }
}
