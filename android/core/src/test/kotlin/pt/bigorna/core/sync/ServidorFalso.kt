package pt.bigorna.core.sync

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Servidor falso em memória com as mesmas regras do `server.py` (`/api/sync`, `/api/eventos`, contas).
 * Vários "telemóveis" podem partilhar a mesma instância. Tudo síncrono (corre no tempo virtual dos testes).
 */
class ServidorFalso(
    /** Máx. de documentos por resposta (o real tem 5000). */
    var pagina: Int = 5000,
    var maxMudancas: Int = 2000,
    /** Como o servidor em Rust: eventos com os documentos, confirmações em vez de eco. Senão, como o `server.py`. */
    val moderno: Boolean = false,
) {
    class Doc(val ts: Long, val apagado: Boolean, val dados: JsonObject?, val seq: Long)
    class Utilizador(val uid: Long, val nome: String, var senha: String, val admin: Boolean) {
        val docs = HashMap<Chave, Doc>()
        var seq = 0L
        var partilha = true
    }

    @Volatile var offline = false
    var latenciaMs = 0L
    val utilizadores = LinkedHashMap<String, Utilizador>()
    val sessoes = HashMap<String, Long>()
    private var proximoToken = 0
    private var proximoUid = 1L

    /** Corpos recebidos em /api/sync (para verificar blocos e conteúdos). */
    val pedidosSync = ArrayList<JsonObject>()
    val pedidos = ArrayList<String>()
    /** Simula um servidor que não envia a lista `rejeitadas` (a app deduz pelo eco). */
    var semRejeitadas = false
    /** Recusa (HTTP 400) uma mudança se devolver uma mensagem. */
    var recusar: (JsonObject) -> String? = { null }

    private sealed interface Aviso
    private data class NovoSeq(val uid: Long, val antes: Long, val seq: Long, val origem: String?) : Aviso
    private data object Cair : Aviso
    private val avisos = MutableSharedFlow<Aviso>(extraBufferCapacity = 1000, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Ligações SSE abertas agora. */
    @Volatile var eventosAbertos = 0
    var eventosAbertosTotal = 0

    fun criarConta(nome: String, senha: String = "palavra-passe"): Utilizador {
        val u = Utilizador(proximoUid++, nome, senha, admin = utilizadores.isEmpty())
        utilizadores[nome] = u
        return u
    }

    fun novaSessao(u: Utilizador): String {
        val t = "tok${++proximoToken}"
        sessoes[t] = u.uid
        return t
    }

    fun utilizador(uid: Long) = utilizadores.values.first { it.uid == uid }

    /** Corta as ligações SSE abertas (como uma queda de rede). */
    fun cairEventos() {
        avisos.tryEmit(Cair)
    }

    /** Escrita direta (outro dispositivo / app web). */
    fun escrever(u: Utilizador, c: Chave, dados: JsonObject?, ts: Long) {
        gravar(u, c, dados, ts, dados == null)
        avisos.tryEmit(NovoSeq(u.uid, u.seq - 1, u.seq, null))
    }

    fun doc(u: Utilizador, c: Chave): Doc? = u.docs[c]

    private fun gravar(u: Utilizador, c: Chave, dados: JsonObject?, ts: Long, apagado: Boolean) {
        u.seq++
        u.docs[c] = Doc(ts, apagado, if (apagado) null else dados, u.seq)
    }

    private var proximoDispositivo = 0

    /** Um transporte por telemóvel. */
    fun transporte(): Transporte = object : Transporte {
        override val dispositivo = "disp${++proximoDispositivo}"

        override suspend fun pedir(metodo: String, caminho: String, corpo: String?, token: String?): JsonElement {
            if (latenciaMs > 0) delay(latenciaMs)
            if (offline) throw SemLigacao()
            pedidos += "$metodo $caminho"
            val json = corpo?.let { Json.parseToJsonElement(it) } ?: JsonNull
            val r = tratar(metodo, caminho, json, token, dispositivo)
            if (latenciaMs > 0) delay(latenciaMs)
            if (perderRespostas > 0) {
                perderRespostas--
                throw SemLigacao()
            }
            return r
        }

        override fun eventos(caminho: String, token: String): Flow<String> = flow {
            if (offline) throw SemLigacao()
            val u = sessoes[token]?.let { utilizador(it) } ?: throw SessaoExpirada()
            val desde = Regex("desde=(\\d+)").find(caminho)?.groupValues?.get(1)?.toLong()?.takeIf { moderno && "dados=1" in caminho }
            eventosAbertos++
            eventosAbertosTotal++
            try {
                emit(if (desde != null && desde < u.seq) evento(u, desde, u.seq) else "{\"seq\": ${u.seq}}")
                avisos.collect { a ->
                    when (a) {
                        Cair -> throw SemLigacao()
                        is NovoSeq -> if (a.uid == u.uid) {
                            if (latenciaMs > 0) delay(latenciaMs)
                            emit(
                                when {
                                    desde == null || eventosSemDados -> "{\"seq\": ${a.seq}}"
                                    a.origem == dispositivo && "disp=$dispositivo" in caminho -> "{\"seq\":${a.seq},\"desde\":${a.antes},\"proprio\":true}"
                                    else -> evento(u, a.antes, a.seq)
                                },
                            )
                        }
                    }
                }
            } finally {
                eventosAbertos--
            }
        }
    }

    /** Como quando uma alteração é grande demais para ir num evento: avisa só do contador. */
    var eventosSemDados = false

    /** Nº de respostas a perder pelo caminho (o servidor grava, mas a app não chega a saber). */
    var perderRespostas = 0

    private fun evento(u: Utilizador, desde: Long, ate: Long) = buildJsonObject {
        put("seq", ate)
        put("desde", desde)
        put("mudancas", buildJsonArray { u.docs.entries.filter { it.value.seq in desde + 1..ate }.sortedBy { it.value.seq }.forEach { add(json(it.key, it.value)) } })
    }.toString()

    private fun json(c: Chave, d: Doc) = buildJsonObject {
        put("colecao", c.colecao); put("id", c.id); put("ts", d.ts); put("apagado", d.apagado); put("seq", d.seq)
        if (!d.apagado && d.dados != null) put("dados", d.dados)
    }

    private fun quem(token: String?): Utilizador =
        token?.let { sessoes[it] }?.let { utilizador(it) } ?: throw SessaoExpirada()

    private fun tratar(metodo: String, caminho: String, corpo: JsonElement, token: String?, dispositivo: String?): JsonElement {
        val o = corpo as? JsonObject
        when ("$metodo $caminho") {
            "POST /api/entrar" -> {
                val nome = (o?.get("nome") as? JsonPrimitive)?.content?.trim()?.lowercase() ?: ""
                val u = utilizadores[nome]
                if (u == null || u.senha != (o?.get("senha") as? JsonPrimitive)?.content) {
                    throw ErroServidor(403, "Nome de utilizador ou palavra-passe errados.")
                }
                return buildJsonObject { put("ok", true); if (o?.get("cliente") != null) put("token", novaSessao(u)) }
            }
            "POST /api/registar" -> {
                val nome = (o?.get("nome") as? JsonPrimitive)?.content?.trim()?.lowercase() ?: ""
                if (nome in utilizadores) throw ErroServidor(409, "Esse nome de utilizador já existe.")
                val primeira = utilizadores.isEmpty()
                val u = criarConta(nome, (o?.get("senha") as? JsonPrimitive)?.content ?: "")
                return buildJsonObject { put("ok", true); put("primeira", primeira); put("token", novaSessao(u)) }
            }
            "GET /api/registo" -> return buildJsonObject { put("abertos", true); put("primeira", utilizadores.isEmpty()) }
            "GET /api/conta" -> {
                val u = quem(token)
                return buildJsonObject {
                    put("id", u.uid); put("nome", u.nome); put("admin", u.admin); put("criado", 1765000000.5)
                    put("perfil", buildJsonObject { put("altura", 170.0) })
                    if (!semPartilha) put("partilha", u.partilha)
                }
            }
            "POST /api/sair" -> {
                quem(token)
                sessoes.remove(token)
                return buildJsonObject { put("ok", true) }
            }
            "POST /api/sync" -> return sync(quem(token), o ?: throw ErroServidor(400, "Pedido inválido"), dispositivo)
            "POST /api/sair-outros" -> {
                val u = quem(token)
                val outros = sessoes.filter { it.value == u.uid && it.key != token }.keys
                outros.forEach { sessoes.remove(it) }
                return buildJsonObject { put("ok", true); put("terminadas", outros.size) }
            }
            "PUT /api/partilha" -> {
                val u = quem(token)
                u.partilha = Documentos.booleano(o?.get("ligada")) ?: throw ErroServidor(400, "Pedido inválido")
                return buildJsonObject { put("ok", true); put("partilha", u.partilha) }
            }
            "PUT /api/perfil" -> {
                quem(token)
                return buildJsonObject { put("ok", true); put("perfil", o ?: JsonObject(emptyMap())) }
            }
        }
        if (metodo == "GET" && caminho.startsWith("/api/partilhados") && !semPartilha) return partilhados(quem(token), caminho)
        quem(token)
        throw ErroServidor(404, "Não encontrado")
    }

    /** Servidor de antes da partilha entre contas. */
    var semPartilha = false

    private fun partilhados(u: Utilizador, caminho: String): JsonObject {
        fun arg(nome: String) = Regex("[?&]$nome=(\\d+)").find(caminho)?.groupValues?.get(1)?.toLong()
        fun inicio(d: JsonObject) = Documentos.numero(d["inicio"]) ?: 0
        val outros = utilizadores.values.filter { it.uid != u.uid && it.partilha }
        val todos = outros.flatMap { o -> o.docs.filter { it.key.colecao == "treinos" && !it.value.apagado }.values.map { o.uid to it.dados!! } }
            .filter { (_, d) -> inicio(d) < (arg("antes") ?: Long.MAX_VALUE) }.sortedByDescending { inicio(it.second) }
        val n = arg("n")!!.toInt()
        return buildJsonObject {
            put("pessoas", buildJsonArray { outros.forEach { add(buildJsonObject { put("id", it.uid); put("nome", it.nome) }) } })
            put("treinos", buildJsonArray { todos.take(n).forEach { (uid, d) -> add(JsonObject(d + ("pessoa" to JsonPrimitive(uid)))) } })
            put("mais", todos.size > n)
        }
    }

    private fun sync(u: Utilizador, corpo: JsonObject, dispositivo: String?): JsonObject {
        val antes = u.seq
        pedidosSync += corpo
        var desde = Documentos.numero(corpo["desde"]) ?: throw ErroServidor(400, "Pedido inválido")
        val mudancas = corpo["mudancas"] as? JsonArray ?: JsonArray(emptyList())
        if (mudancas.size > maxMudancas) throw ErroServidor(400, "Demasiadas mudanças num pedido (máximo $maxMudancas)")
        // Validação antes de aplicar (transação: tudo ou nada).
        for ((i, m) in mudancas.withIndex()) {
            val mo = m as? JsonObject ?: throw ErroServidor(400, "Mudança n.º ${i + 1} inválida")
            val c = (mo["colecao"] as? JsonPrimitive)?.content
            val id = (mo["id"] as? JsonPrimitive)?.content
            if (c !in Documentos.COLECOES || !Documentos.idValido(id)) throw ErroServidor(400, "Mudança n.º ${i + 1} inválida")
            val apagado = Documentos.booleano(mo["apagado"]) ?: false
            if (!apagado && mo["dados"] !is JsonObject) throw ErroServidor(400, "Mudança n.º ${i + 1} inválida: dados têm de ser um objeto")
            recusar(mo)?.let { throw ErroServidor(400, it) }
        }
        var aplicadas = 0
        val rejeitadas = ArrayList<Chave>()
        for (m in mudancas) {
            val mo = m as JsonObject
            val c = Chave((mo["colecao"] as JsonPrimitive).content, (mo["id"] as JsonPrimitive).content)
            val ts = Documentos.numero(mo["ts"])!!
            val apagado = Documentos.booleano(mo["apagado"]) ?: false
            var dados = mo["dados"] as? JsonObject
            val g = u.docs[c]
            if (g != null && ts < g.ts) { rejeitadas += c; continue }
            if (c.colecao == "estado" && !apagado) {
                val tid = (dados?.get("id") as? JsonPrimitive)?.content
                val t = tid?.let { u.docs[Chave("treinos", it)] }
                if (t != null && !t.apagado) { rejeitadas += c; continue }
            }
            if (!apagado && c.colecao != "estado") dados = JsonObject(dados!! + ("id" to JsonPrimitive(c.id)))
            gravar(u, c, dados, ts, apagado)
            aplicadas++
        }
        if (desde > u.seq) desde = 0
        val todos = u.docs.entries.filter { it.value.seq > desde }.sortedBy { it.value.seq }
        val mais = todos.size > pagina
        val docs = todos.take(pagina)
        val vistos = docs.map { it.key }.toSet()
        val extra = rejeitadas.distinct().filter { it !in vistos }.mapNotNull { c -> u.docs[c]?.takeIf { it.seq <= desde }?.let { c to it } }
        if (aplicadas > 0) avisos.tryEmit(NovoSeq(u.uid, antes, u.seq, dispositivo))
        val semEco = moderno && Documentos.booleano(corpo["eco"]) == false
        val nossos = mudancas.map { Chave(((it as JsonObject)["colecao"] as JsonPrimitive).content, (it["id"] as JsonPrimitive).content) }.toSet()
        val (confirmadas, devolver) = docs.partition { semEco && it.value.seq > antes && it.key in nossos }
        return buildJsonObject {
            put("seq", if (docs.isEmpty()) u.seq else docs.last().value.seq)
            put("aplicadas", aplicadas)
            if (!semRejeitadas) put("rejeitadas", buildJsonArray { rejeitadas.forEach { add(buildJsonObject { put("colecao", it.colecao); put("id", it.id) }) } })
            put("mudancas", buildJsonArray {
                extra.sortedBy { it.second.seq }.forEach { add(json(it.first, it.second)) }
                devolver.forEach { add(json(it.key, it.value)) }
            })
            if (semEco) put("confirmadas", buildJsonArray {
                confirmadas.forEach { (c, d) -> add(buildJsonObject { put("colecao", c.colecao); put("id", c.id); put("ts", d.ts); put("seq", d.seq) }) }
            })
            put("mais", mais)
            put("agora", 1765794201.5)
        }
    }
}
