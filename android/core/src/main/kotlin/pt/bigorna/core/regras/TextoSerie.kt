package pt.bigorna.core.regras

import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.util.Num

/** Textos de uma série (coluna "Anterior", aviso de recorde, detalhe do treino). */
object TextoSerie {
    /**
     * `textoSerie(tipo, s)` da web:
     * - kg: `"{fmtKg(kg ?: 0)} kg × {reps ?: 0}"` se kg ou reps existem;
     * - reps: `"{reps} reps"`; pc: `"{reps} reps"` + `" +{fmtKg(kg)} kg"` se kg ≠ 0;
     * - tempo: `"{seg} s"`; dist: `"{fmtN(km ?: 0)} km · {fmtN(min ?: 0)} min"`.
     * Sem valores (ou série null) → `""` (a coluna "Anterior" mostra então `"—"`).
     * Reps e segundos escrevem-se como `String(n)` do JS (`8`, `8.5`).
     */
    fun de(tipo: TipoEx, s: Serie?): String {
        if (s == null) return ""
        return when (tipo) {
            TipoEx.KG -> if (s.kg != null || s.reps != null) "${Num.fmtKg(s.kg ?: 0.0)} kg × ${Num.js(s.reps ?: 0.0)}" else ""
            TipoEx.REPS -> s.reps?.let { "${Num.js(it)} reps" } ?: ""
            TipoEx.PC -> s.reps?.let { r ->
                val kg = s.kg
                "${Num.js(r)} reps" + if (kg != null && kg != 0.0 && !kg.isNaN()) " +${Num.fmtKg(kg)} kg" else ""
            } ?: ""
            TipoEx.TEMPO -> s.seg?.let { "${Num.js(it)} s" } ?: ""
            TipoEx.DIST -> if (s.km != null || s.min != null) "${Num.fmtN(s.km ?: 0.0)} km · ${Num.fmtN(s.min ?: 0.0)} min" else ""
        }
    }

    /** Texto da coluna "Anterior": [de] ou `"—"` quando vazio. */
    fun anterior(tipo: TipoEx, s: Serie?): String = de(tipo, s).ifEmpty { "—" }

    /**
     * Rótulos do círculo de cada série: as normais numeradas `"1"`, `"2"`… (só contam as `N`),
     * as outras pela letra `"A"`, `"F"`, `"D"`.
     */
    fun rotulos(series: List<Serie>): List<String> {
        var n = 0
        return series.map { if (it.tipo == TipoSerie.N) (++n).toString() else it.tipo.name }
    }

    /**
     * Linha extra por baixo da série quando tem RPE e/ou nota: `"RPE 8,5"`, `"RPE 8,5 · nota"` ou `"nota"`;
     * sem nenhum → `""`.
     */
    fun extra(s: Serie): String {
        val rpe = s.rpe?.takeIf { it != 0.0 && !it.isNaN() }
        val nota = s.nota.orEmpty()
        val a = if (rpe != null) "RPE " + Num.fmtN(rpe) else ""
        return a + (if (rpe != null && nota.isNotEmpty()) " · " else "") + nota
    }

    /**
     * Terceira coluna do detalhe do treino: `"RPE {x} · "` se há RPE, mais `"1RM ≈ {fmtKg(e1rm)} kg"` nos
     * exercícios kg com kg e reps.
     */
    fun detalhe(tipo: TipoEx, s: Serie): String {
        val rpe = s.rpe?.takeIf { it != 0.0 && !it.isNaN() }
        val a = if (rpe != null) "RPE ${Num.fmtN(rpe)} · " else ""
        val rm = Recordes.e1rm(s)
        return a + if (tipo == TipoEx.KG && rm != 0.0) "1RM ≈ ${Num.fmtKg(rm)} kg" else ""
    }
}
