package pt.bigorna.core.sync

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import pt.bigorna.core.dados.JsonBigorna
import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Treino

/** Identifica um documento: coleção + id. */
data class Chave(val colecao: String, val id: String) {
    override fun toString(): String = "$colecao/$id"
}

/** Um documento recebido do servidor em `/api/sync` (já validado; `dados` só existe se não estiver apagado). */
data class MudancaRemota(
    val colecao: String,
    val id: String,
    val ts: Long,
    val apagado: Boolean,
    val seq: Long,
    val dados: JsonObject?,
) {
    val chave: Chave get() = Chave(colecao, id)
}

/**
 * Resposta de `POST /api/sync`.
 * @property rejeitadas documentos do pedido que o servidor não gravou (null se o servidor não enviar a lista).
 */
data class RespostaSync(
    val seq: Long,
    val mudancas: List<MudancaRemota>,
    val mais: Boolean,
    val aplicadas: Int,
    val rejeitadas: List<Chave>? = null,
)

/**
 * Coleções, ids e conversão documento ↔ modelo, com a forma JSON da app web (spec 01 §2).
 *
 * Nada aqui lança exceções por causa de dados vindos de fora: documentos inválidos dão null.
 */
object Documentos {
    const val ROTINAS = "rotinas"
    const val TREINOS = "treinos"
    const val EXERCICIOS = "exercicios"
    const val MEDIDAS = "medidas"
    const val DEFINICOES = "definicoes"
    const val ESTADO = "estado"

    const val ID_GERAL = "geral"
    const val ID_NOTAS = "notas-ex"
    const val ID_ATIVO = "ativo"

    val GERAL = Chave(DEFINICOES, ID_GERAL)
    val NOTAS = Chave(DEFINICOES, ID_NOTAS)
    val ATIVO = Chave(ESTADO, ID_ATIVO)

    val COLECOES: Set<String> = setOf(ROTINAS, TREINOS, EXERCICIOS, MEDIDAS, DEFINICOES, ESTADO)

    /** Máx. de caracteres de uma nota fixa de exercício. */
    const val MAX_NOTA = 500

    private val ID_VALIDO = Regex("^[A-Za-z0-9_-]{1,64}$")

    /** Mesmo critério do servidor (`ID_VALIDO`). */
    fun idValido(id: String?): Boolean = id != null && ID_VALIDO.matches(id)

    /**
     * Documento → modelo: [Rotina], [Treino], [Exercicio], [Medida], [Definicoes] (`definicoes/geral`),
     * `Map<String, String>` (`definicoes/notas-ex`) ou [Treino] (`estado/ativo`). Null se for inválido ou de um
     * tipo que a app não conhece (ex.: outro id em `definicoes`). Nas coleções normais o id do documento é imposto
     * (como faz o servidor); no `ativo` o id é o do treino, dentro dos dados.
     */
    fun descodificar(c: Chave, dados: JsonObject): Any? = when (c.colecao) {
        ROTINAS -> ler(Rotina.serializer(), comId(dados, c.id))
        TREINOS -> ler(Treino.serializer(), comId(dados, c.id))
        EXERCICIOS -> ler(Exercicio.serializer(), comId(dados, c.id))
        MEDIDAS -> ler(Medida.serializer(), comId(dados, c.id))
        DEFINICOES -> when (c.id) {
            ID_GERAL -> ler(Definicoes.serializer(), dados) ?: Definicoes()
            ID_NOTAS -> lerNotas(dados["notas"])
            else -> null
        }
        ESTADO -> if (c.id == ID_ATIVO) ler(Treino.serializer(), dados)?.takeIf { idValido(it.id) } else null
        else -> null
    }

    /** Modelo → documento (inverso de [descodificar]). */
    fun codificar(c: Chave, valor: Any): JsonObject = when (valor) {
        is Rotina -> escrever(Rotina.serializer(), valor)
        is Treino -> escrever(Treino.serializer(), valor)
        is Exercicio -> escrever(Exercicio.serializer(), valor)
        is Medida -> escrever(Medida.serializer(), valor)
        is Definicoes -> JsonObject(escrever(Definicoes.serializer(), valor) + ("id" to JsonPrimitive(ID_GERAL)))
        is JsonObject -> valor
        is Map<*, *> -> notasParaJson(valor.entries.mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }.toMap())
        else -> throw IllegalArgumentException("Documento desconhecido em $c: ${valor::class.simpleName}")
    }

    /** `{"id": "notas-ex", "notas": {...}}`. */
    fun notasParaJson(notas: Map<String, String>): JsonObject = JsonObject(
        mapOf("id" to JsonPrimitive(ID_NOTAS), "notas" to JsonObject(notas.mapValues { JsonPrimitive(it.value) })),
    )

    /** Notas fixas de um documento `notas-ex` (só pares texto → texto não vazio). */
    fun lerNotas(v: JsonElement?): Map<String, String> {
        val m = v as? JsonObject ?: return emptyMap()
        val r = HashMap<String, String>(m.size)
        for ((k, t) in m) {
            val p = t as? JsonPrimitive ?: continue
            if (p.isString && p.content.isNotBlank()) r[k] = p.content
        }
        return r
    }

    /** Limpa uma nota fixa: sem espaços nas pontas, máx. [MAX_NOTA]; vazia → null (apagar). */
    fun limparNota(texto: String?): String? = texto?.trim()?.take(MAX_NOTA)?.trim()?.takeIf { it.isNotEmpty() }

    private fun comId(dados: JsonObject, id: String): JsonObject =
        if ((dados["id"] as? JsonPrimitive)?.content == id) dados else JsonObject(dados + ("id" to JsonPrimitive(id)))

    /**
     * Descodifica sem nunca falhar. Se o documento inteiro não for válido (ex.: um campo com tipo errado escrito por
     * outra versão da app), tira só os campos de topo que falham e tenta de novo, em vez de perder o documento todo.
     */
    private fun <T> ler(ser: KSerializer<T>, dados: JsonObject): T? {
        try {
            return JsonBigorna.decodeFromJsonElement(ser, dados)
        } catch (e: Exception) {
            // segue para a leitura campo a campo
        }
        val id = dados["id"]
        val base = if (id != null) mapOf("id" to id) else emptyMap()
        val bons = HashMap<String, JsonElement>(base)
        for ((k, v) in dados) {
            if (k == "id") continue
            val ok = try {
                JsonBigorna.decodeFromJsonElement(ser, JsonObject(base + (k to v)))
                true
            } catch (e: Exception) {
                false
            }
            if (ok) bons[k] = v
        }
        return try {
            JsonBigorna.decodeFromJsonElement(ser, JsonObject(bons))
        } catch (e: Exception) {
            null
        }
    }

    private fun <T> escrever(ser: KSerializer<T>, valor: T): JsonObject =
        JsonBigorna.encodeToJsonElement(ser, valor) as JsonObject

    // ------------------------------------------------------------------------------------------------
    // Protocolo (respostas do servidor), tolerante a dados estranhos
    // ------------------------------------------------------------------------------------------------

    /**
     * Lê a resposta de `/api/sync`. Entradas inválidas são ignoradas (nunca rebenta por causa de um documento).
     * @throws ErroServidor se a resposta nem sequer for um objeto com `seq`.
     */
    fun lerRespostaSync(e: JsonElement): RespostaSync {
        val o = e as? JsonObject ?: throw ErroServidor(200, Mensagens.RESPOSTA_INVALIDA)
        val seq = numero(o["seq"]) ?: throw ErroServidor(200, Mensagens.RESPOSTA_INVALIDA)
        val lista = o["mudancas"] as? JsonArray ?: JsonArray(emptyList())
        val mudancas = ArrayList<MudancaRemota>(lista.size)
        for (item in lista) lerMudanca(item)?.let { mudancas += it }
        return RespostaSync(
            seq = seq,
            mudancas = mudancas,
            mais = booleano(o["mais"]) ?: false,
            aplicadas = numero(o["aplicadas"])?.toInt() ?: 0,
            rejeitadas = (o["rejeitadas"] as? JsonArray)?.mapNotNull { r ->
                val ro = r as? JsonObject ?: return@mapNotNull null
                val c = (ro["colecao"] as? JsonPrimitive)?.content ?: return@mapNotNull null
                val i = (ro["id"] as? JsonPrimitive)?.content ?: return@mapNotNull null
                Chave(c, i)
            },
        )
    }

    /** Uma entrada de `mudancas`, ou null se for inválida (coleção desconhecida, id inválido, sem `ts`…). */
    fun lerMudanca(e: JsonElement): MudancaRemota? {
        val o = e as? JsonObject ?: return null
        val colecao = (o["colecao"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val id = (o["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        if (colecao !in COLECOES || !idValido(id)) return null
        val ts = numero(o["ts"]) ?: return null
        val apagado = booleano(o["apagado"]) ?: false
        val dados = o["dados"] as? JsonObject
        return MudancaRemota(colecao, id, ts, apagado || dados == null, numero(o["seq"]) ?: 0L, if (apagado) null else dados)
    }

    /** Número inteiro (aceita 12, 12.0, "12"). */
    fun numero(e: JsonElement?): Long? {
        val p = e as? JsonPrimitive ?: return null
        p.longOrNull?.let { return it }
        val d = p.doubleOrNull ?: return null
        return if (d.isFinite()) d.toLong() else null
    }

    /** Booleano (aceita true/false, 1/0, "1"/"0"). */
    fun booleano(e: JsonElement?): Boolean? {
        val p = e as? JsonPrimitive ?: return null
        p.booleanOrNull?.let { return it }
        return numero(p)?.let { it != 0L }
    }

    /** `{"seq": N}` de um evento SSE, ou null. */
    fun lerSeqEvento(dados: String): Long? = try {
        numero((kotlinx.serialization.json.Json.parseToJsonElement(dados) as? JsonObject)?.get("seq"))
    } catch (e: Exception) {
        null
    }
}
