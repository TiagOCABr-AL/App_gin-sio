package pt.bigorna.core.sync

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** Identifica um documento: coleção + id. */
data class Chave(val colecao: String, val id: String) {
    override fun toString(): String = "$colecao/$id"
}

/** Coleções e identificadores dos documentos sincronizados. */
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

    /** Pela ordem do Rust (`Colecao`). */
    val COLECOES: List<String> = listOf(ROTINAS, TREINOS, EXERCICIOS, MEDIDAS, DEFINICOES, ESTADO)

    /** Máx. de caracteres de uma nota fixa de exercício. */
    const val MAX_NOTA = 500

    private val ID_VALIDO = Regex("^[A-Za-z0-9_-]{1,64}$")

    /** Mesmo critério do servidor (`ID_VALIDO`). */
    fun idValido(id: String?): Boolean = id != null && ID_VALIDO.matches(id)

    /** Limpa uma nota fixa: sem espaços nas pontas, máx. [MAX_NOTA]; vazia → null (apagar). */
    fun limparNota(texto: String?): String? = texto?.trim()?.take(MAX_NOTA)?.trim()?.takeIf { it.isNotEmpty() }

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
}
