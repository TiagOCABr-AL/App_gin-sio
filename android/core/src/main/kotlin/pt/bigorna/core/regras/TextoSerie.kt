package pt.bigorna.core.regras

import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op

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
    fun de(tipo: TipoEx, s: Serie?): String =
        if (s == null) "" else Nativo.op(Op.SERIE_TEXTO, { tipo(tipo); talvez(s) { serie(it) } }) { texto() }

    /** Texto da coluna "Anterior": [de] ou `"—"` quando vazio. */
    fun anterior(tipo: TipoEx, s: Serie?): String = de(tipo, s).ifEmpty { "—" }

    /**
     * Rótulos do círculo de cada série: as normais numeradas `"1"`, `"2"`… (só contam as `N`),
     * as outras pela letra `"A"`, `"F"`, `"D"`.
     */
    fun rotulos(series: List<Serie>): List<String> =
        Nativo.op(Op.SERIE_ROTULOS, { lista(series) { byte(it.tipo.ordinal) } }) { textos() }

    /**
     * Linha extra por baixo da série quando tem RPE e/ou nota: `"RPE 8,5"`, `"RPE 8,5 · nota"` ou `"nota"`;
     * sem nenhum → `""`.
     */
    fun extra(s: Serie): String =
        if (s.rpe == null && s.nota == null) "" else Nativo.op(Op.SERIE_EXTRA, { serie(s) }) { texto() }

    /**
     * Terceira coluna do detalhe do treino: `"RPE {x} · "` se há RPE, mais `"1RM ≈ {fmtKg(e1rm)} kg"` nos
     * exercícios kg com kg e reps.
     */
    fun detalhe(tipo: TipoEx, s: Serie): String = Nativo.op(Op.SERIE_DETALHE, { tipo(tipo); serie(s) }) { texto() }
}
