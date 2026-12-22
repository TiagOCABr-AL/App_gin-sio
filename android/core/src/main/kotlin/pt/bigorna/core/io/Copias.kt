package pt.bigorna.core.io

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pt.bigorna.core.dados.JsonBigorna
import pt.bigorna.core.dados.Mapas
import pt.bigorna.core.dados.Pacote
import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.Perfil
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Treino
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** Erro ao ler uma cópia; [message] vem pronta a mostrar (a UI acrescenta "Ficheiro inválido: "). */
class CopiaInvalida(mensagem: String) : IllegalArgumentException(mensagem)

/**
 * Dados de uma conta dentro de uma cópia.
 * @property nome nome de utilizador (`conta` na v1, `nome` na v2); pode faltar (cópias antigas).
 * @property perfil só nas cópias v2.
 * @property ignorados documentos que não eram objetos, sem id válido ou ilegíveis (saltados em silêncio, como no servidor).
 */
data class ContaCopia(val nome: String?, val perfil: Perfil?, val pacote: Pacote, val ignorados: Int)

/**
 * Cópia lida.
 * @property formato `treinos-v1` (uma conta) ou `treinos-v2` (cópia completa do servidor, várias contas).
 * @property exportado data da cópia tal como está no ficheiro (`"2026-12-15 08:30"`), ou null.
 */
data class Copia(val formato: String, val exportado: String?, val contas: List<ContaCopia>) {

    /** Texto do diálogo de confirmação ("Repor"). */
    val textoConfirmar: String
        get() = "Repor a cópia de ${exportado?.takeIf { it.isNotEmpty() } ?: "data desconhecida"}? " +
            "Treinos, rotinas e exercícios com o mesmo identificador são substituídos; os outros mantêm-se."

    /**
     * O que importar para a conta [nome] (como o servidor): numa v1, a única conta (seja qual for o nome);
     * numa v2, a conta com esse nome, senão [CopiaInvalida] "Esta cópia não tem dados da tua conta".
     * Para deixar o utilizador escolher outra conta da v2, usar [contas] diretamente.
     */
    fun daConta(nome: String?): Pacote {
        if (formato == Copias.V1) return contas.first().pacote
        return contas.firstOrNull { it.nome == nome }?.pacote ?: throw CopiaInvalida(Copias.SEM_CONTA)
    }
}

/**
 * Cópias de segurança em JSON, compatíveis com o servidor da app web (spec 01 §5):
 * ler `treinos-v1`/`treinos-v2` de forma tolerante e escrever `treinos-v1` como `GET /api/exportar`.
 */
object Copias {
    const val V1 = "treinos-v1"
    const val V2 = "treinos-v2"
    const val INVALIDA = "Ficheiro de cópia inválido"
    const val SEM_CONTA = "Esta cópia não tem dados da tua conta"
    const val REPOSTA = "Cópia reposta"

    /** Ids aceites (como `ID_VALIDO` no servidor). */
    val ID_VALIDO = Regex("^[A-Za-z0-9_-]{1,64}$")

    @OptIn(ExperimentalSerializationApi::class)
    private val jsonEscrita = Json(JsonBigorna) {
        prettyPrint = true
        prettyPrintIndent = " "
    }

    /** Mensagem de erro para a UI: `"Ficheiro inválido: {mensagem}"`. */
    fun erro(e: Throwable): String = "Ficheiro inválido: ${e.message ?: INVALIDA}"

    // ------------------------------------------------------------------ ler

    /**
     * Lê uma cópia. Lança [CopiaInvalida] se não for JSON, se não for um objeto ou se o `formato` não for v1/v2.
     * Documentos inválidos dentro das coleções são saltados (contados em [ContaCopia.ignorados]).
     */
    fun ler(texto: String): Copia {
        val raiz = try {
            JsonBigorna.parseToJsonElement(texto.removePrefix("﻿"))
        } catch (e: Exception) {
            throw CopiaInvalida(INVALIDA)
        }
        if (raiz !is JsonObject) throw CopiaInvalida(INVALIDA)
        val exportado = (raiz["exportado"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
        return when (texto(raiz["formato"])) {
            V2 -> {
                val contas = (raiz["contas"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map { c ->
                    val perfil = (c["perfil"] as? JsonObject)?.let { runCatching { JsonBigorna.decodeFromJsonElement(Perfil.serializer(), it) }.getOrNull() }
                    lerConta(c, texto(c["nome"]), perfil)
                }
                Copia(V2, exportado, contas)
            }
            V1 -> Copia(V1, exportado, listOf(lerConta(raiz, texto(raiz["conta"]), null)))
            else -> throw CopiaInvalida(INVALIDA)
        }
    }

    private fun texto(e: JsonElement?): String? = (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun lerConta(o: JsonObject, nome: String?, perfil: Perfil?): ContaCopia {
        var ignorados = 0
        fun <T> docs(col: String, ser: KSerializer<T>): List<T> {
            val lista = o[col] as? JsonArray ?: return emptyList()
            val out = ArrayList<T>(lista.size)
            for (d in lista) {
                val doc = docValido(d)
                val v = doc?.let { runCatching { JsonBigorna.decodeFromJsonElement(ser, it) }.getOrNull() }
                if (v == null) ignorados++ else out += v
            }
            return out
        }
        val rotinas = docs("rotinas", Rotina.serializer())
        val treinos = docs("treinos", Treino.serializer())
        val exercicios = docs("exercicios", Exercicio.serializer())
        val medidas = docs("medidas", Medida.serializer())
        var def: Definicoes? = null
        var notas: Map<String, String> = emptyMap()
        (o["definicoes"] as? JsonArray)?.forEach { d ->
            val doc = docValido(d)
            when (doc?.let { texto(it["id"]) }) {
                "geral" -> runCatching { JsonBigorna.decodeFromJsonElement(Definicoes.serializer(), doc) }
                    .onSuccess { def = it }.onFailure { ignorados++ }
                "notas-ex" -> {
                    val m = doc["notas"] as? JsonObject
                    if (m == null) ignorados++
                    else notas = m.entries.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.let { k to it.content } }.toMap()
                }
                else -> ignorados++ // outros documentos de definições não têm onde ficar
            }
        }
        return ContaCopia(nome, perfil, Pacote(rotinas, treinos, exercicios, medidas, def, notas), ignorados)
    }

    /** Objeto com id válido (o id passa a texto, como `str(doc["id"])` no servidor), ou null. */
    private fun docValido(d: JsonElement): JsonObject? {
        if (d !is JsonObject) return null
        val id = texto(d["id"]) ?: return null
        if (!ID_VALIDO.matches(id)) return null
        return if ((d["id"] as JsonPrimitive).isString) d else JsonObject(d + ("id" to JsonPrimitive(id)))
    }

    // ------------------------------------------------------------------ escrever

    /**
     * Cópia `treinos-v1` da conta, como `GET /api/exportar` (JSON com indentação de 1 espaço):
     * `rotinas, treinos, exercicios (só os próprios), medidas, definicoes [geral, notas-ex], ativo, agora (s),
     * formato, conta, exportado ("AAAA-MM-DD HH:MM" local)`. Números inteiros sem ".0", como na web.
     */
    fun escrever(estado: Estado, conta: String?, agora: Long, zona: ZoneId = ZoneId.systemDefault()): String {
        val raiz = buildJsonObject {
            put("rotinas", lista(estado.rotinas, Rotina.serializer()))
            put("treinos", lista(estado.treinos, Treino.serializer()))
            put("exercicios", lista(estado.exercicios, Exercicio.serializer()))
            put("medidas", lista(estado.medidas, Medida.serializer()))
            put("definicoes", JsonArray(listOf(
                JsonObject(mapOf("id" to JsonPrimitive("geral")) + doc(estado.def, Definicoes.serializer())),
                buildJsonObject {
                    put("id", "notas-ex")
                    put("notas", JsonObject(estado.notasEx.mapValues { JsonPrimitive(it.value) }))
                },
            )))
            put("ativo", estado.ativo?.let { doc(it, Treino.serializer()) } ?: JsonNull)
            @OptIn(ExperimentalSerializationApi::class)
            put("agora", JsonUnquotedLiteral(BigDecimal.valueOf(agora).movePointLeft(3).stripTrailingZeros().toPlainString()))
            put("formato", V1)
            put("conta", conta)
            put("exportado", dataExportado(agora, zona))
        }
        return jsonEscrita.encodeToString(JsonElement.serializer(), raiz)
    }

    /** `"AAAA-MM-DD HH:MM"` na hora local. */
    fun dataExportado(agora: Long, zona: ZoneId = ZoneId.systemDefault()): String {
        val d = LocalDateTime.ofInstant(Instant.ofEpochMilli(agora), zona)
        return String.format(Locale.ROOT, "%04d-%02d-%02d %02d:%02d", d.year, d.monthValue, d.dayOfMonth, d.hour, d.minute)
    }

    /** Nome do ficheiro: `bigorna-copia-AAAA-MM-DD.json` (data local). */
    fun nomeFicheiro(agora: Long, zona: ZoneId = ZoneId.systemDefault()): String =
        "bigorna-copia-${LocalDateTime.ofInstant(Instant.ofEpochMilli(agora), zona).toLocalDate()}.json"

    private fun <T> lista(l: List<T>, ser: KSerializer<T>): JsonArray = JsonArray(l.map { doc(it, ser) })

    /** Documento com os números inteiros escritos sem ".0" (25.0 → 25), como o JSON da web. */
    private fun <T> doc(v: T, ser: KSerializer<T>): JsonObject =
        Mapas.paraJson(Mapas.deJson(JsonBigorna.encodeToJsonElement(ser, v))) as JsonObject
}
