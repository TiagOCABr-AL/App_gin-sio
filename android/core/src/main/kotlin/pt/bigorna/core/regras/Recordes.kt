package pt.bigorna.core.regras

import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.util.Num

/** Métricas de recorde (`e1rm`, `principal` da web). */
object Recordes {
    /**
     * 1RM estimado (Epley): 0 se `kg` ou `reps` são nulos/zero; `reps == 1` → `kg`; senão `kg × (1 + reps/30)`.
     */
    fun e1rm(s: Serie): Double {
        val kg = s.kg
        val reps = s.reps
        if (kg == null || reps == null || kg == 0.0 || reps == 0.0 || kg.isNaN() || reps.isNaN()) return 0.0
        return if (reps == 1.0) kg else kg * (1 + reps / 30)
    }

    /**
     * Valor que decide o recorde de uma série, conforme o tipo do exercício:
     * kg → [e1rm]; pc → `kg×1000 + reps` (a carga extra domina); reps → reps; tempo → seg; dist → km.
     */
    fun principal(tipo: TipoEx, s: Serie): Double = when (tipo) {
        TipoEx.KG -> e1rm(s)
        TipoEx.PC -> (s.kg ?: 0.0) * 1000 + (s.reps ?: 0.0)
        TipoEx.REPS -> s.reps ?: 0.0
        TipoEx.TEMPO -> s.seg ?: 0.0
        TipoEx.DIST -> s.km ?: 0.0
    }

    /** Arredonda a 0,5 kg como o aviso de recorde (`Math.round(x*2)/2`). */
    fun meioKg(x: Double): Double = Num.arredondar(x * 2) / 2
}
