package pt.bigorna.core.dados

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * JSON tolerante, compatível com os documentos da app web:
 * - ignora campos desconhecidos e valores com tipo errado (usa o valor por defeito);
 * - não escreve campos null (a web omite-os), mas escreve os valores por defeito.
 */
val JsonBigorna: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
    isLenient = true
    allowSpecialFloatingPointValues = false
}

/**
 * Conversão entre documentos e mapas simples (Map/List/String/Long/Double/Boolean/null).
 */
object Mapas {
    fun <T> paraMapa(ser: KSerializer<T>, valor: T): Map<String, Any?> =
        @Suppress("UNCHECKED_CAST")
        (deJson(JsonBigorna.encodeToJsonElement(ser, valor)) as Map<String, Any?>)

    fun <T> deMapa(ser: KSerializer<T>, mapa: Map<String, Any?>): T =
        JsonBigorna.decodeFromJsonElement(ser, paraJson(mapa))

    /** Igual a [deMapa], mas devolve null se o documento for inválido (nunca falha). */
    fun <T> deMapaOuNull(ser: KSerializer<T>, mapa: Map<String, Any?>): T? =
        runCatching { deMapa(ser, mapa) }.getOrNull()

    fun deJson(e: JsonElement): Any? = when (e) {
        is JsonNull -> null
        is JsonObject -> e.mapValues { deJson(it.value) }
        is JsonArray -> e.map { deJson(it) }
        is JsonPrimitive -> when {
            e.isString -> e.content
            e.booleanOrNull != null -> e.booleanOrNull
            // inteiros ficam Long, decimais ficam Double (25 → 25L, 22.5 → 22.5)
            e.longOrNull != null -> e.longOrNull
            else -> e.doubleOrNull
        }
    }

    fun paraJson(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is JsonElement -> v
        is String -> JsonPrimitive(v)
        is Boolean -> JsonPrimitive(v)
        is Double -> if (v.isFinite() && v == Math.rint(v) && kotlin.math.abs(v) < 9.0E15) JsonPrimitive(v.toLong()) else JsonPrimitive(v)
        is Float -> paraJson(v.toDouble())
        is Number -> JsonPrimitive(v.toLong())
        is Map<*, *> -> JsonObject(v.entries.associate { (k, x) -> k.toString() to paraJson(x) })
        is Iterable<*> -> JsonArray(v.map { paraJson(it) })
        is Array<*> -> JsonArray(v.map { paraJson(it) })
        else -> JsonPrimitive(v.toString())
    }
}
