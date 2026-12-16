package pt.bigorna.core.biblioteca

import pt.bigorna.core.modelo.CampoSerie
import pt.bigorna.core.modelo.TipoEx

/**
 * O que cada tipo de exercício regista (`COLS`, `OPCIONAL`, `TIPOS` da web).
 *
 * | tipo  | colunas (cabeçalho)  | opcionais |
 * |-------|----------------------|-----------|
 * | kg    | kg "kg", reps "Reps" | —         |
 * | pc    | kg "+kg", reps "Reps"| kg        |
 * | reps  | reps "Reps"          | —         |
 * | tempo | seg "Seg"            | —         |
 * | dist  | km "km", min "Min"   | —         |
 */
object TiposEx {
    private val COLS: Map<TipoEx, List<CampoSerie>> = mapOf(
        TipoEx.KG to listOf(CampoSerie.KG, CampoSerie.REPS),
        TipoEx.PC to listOf(CampoSerie.KG, CampoSerie.REPS),
        TipoEx.REPS to listOf(CampoSerie.REPS),
        TipoEx.TEMPO to listOf(CampoSerie.SEG),
        TipoEx.DIST to listOf(CampoSerie.KM, CampoSerie.MIN),
    )

    /** Todos os campos numéricos de uma série (para "série preenchida"). */
    val TODOS_CAMPOS: List<CampoSerie> = CampoSerie.entries

    /** Colunas (campos) que uma série deste tipo regista, pela ordem da tabela. */
    fun colunas(t: TipoEx): List<CampoSerie> = COLS.getValue(t)

    /** Campos que podem ficar vazios ao marcar a série (só `kg` em `pc`). */
    fun opcionais(t: TipoEx): Set<CampoSerie> = if (t == TipoEx.PC) setOf(CampoSerie.KG) else emptySet()

    /** Cabeçalho genérico de uma coluna: `"kg"`, `"Reps"`, `"Seg"`, `"km"`, `"Min"`. Ver também [cabecalho] com tipo. */
    fun cabecalho(c: CampoSerie): String = when (c) {
        CampoSerie.KG -> "kg"
        CampoSerie.REPS -> "Reps"
        CampoSerie.SEG -> "Seg"
        CampoSerie.KM -> "km"
        CampoSerie.MIN -> "Min"
    }

    /** Cabeçalho da coluna na tabela de séries deste tipo (em `pc`, o `kg` é `"+kg"`). */
    fun cabecalho(t: TipoEx, c: CampoSerie): String =
        if (t == TipoEx.PC && c == CampoSerie.KG) "+kg" else cabecalho(c)

    /** Nome do tipo (`TIPOS`), por exemplo `"Peso e repetições"`. */
    fun nome(t: TipoEx): String = when (t) {
        TipoEx.KG -> "Peso e repetições"
        TipoEx.PC -> "Peso corporal + carga extra (opcional)"
        TipoEx.REPS -> "Só repetições"
        TipoEx.TEMPO -> "Tempo"
        TipoEx.DIST -> "Distância e tempo"
    }

    /** Teclado do campo: `reps` e `seg` inteiros (numérico); os restantes decimais. */
    fun inteiro(c: CampoSerie): Boolean = c == CampoSerie.REPS || c == CampoSerie.SEG

    /** Rótulo do objetivo no editor de rotina: `"Segundos"` em tempo, senão `"Reps"`. */
    fun rotuloAlvo(t: TipoEx): String = if (t == TipoEx.TEMPO) "Segundos" else "Reps"

    /** Rótulo do campo de carga no editor de rotina: `"kg"` (kg), `"+kg"` (pc) ou null (sem campo). */
    fun rotuloKgRotina(t: TipoEx): String? = when (t) {
        TipoEx.KG -> "kg"
        TipoEx.PC -> "+kg"
        else -> null
    }

    /** Objetivo por defeito de um exercício acrescentado a uma rotina: `"30"` em tempo, senão `"10"`. */
    fun repsPorDefeito(t: TipoEx): String = if (t == TipoEx.TEMPO) "30" else "10"
}
