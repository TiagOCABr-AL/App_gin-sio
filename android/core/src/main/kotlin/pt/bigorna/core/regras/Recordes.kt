package pt.bigorna.core.regras

import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import pt.bigorna.core.util.Num

/** Métricas de recorde (`e1rm`, `principal` da web). */
object Recordes {
    /**
     * 1RM estimado (Epley): 0 se `kg` ou `reps` são nulos/zero; `reps == 1` → `kg`; senão `kg × (1 + reps/30)`.
     */
    fun e1rm(s: Serie): Double = Nativo.op(Op.SERIE_1RM, { serie(s) }) { real() }

    /**
     * Valor que decide o recorde de uma série, conforme o tipo do exercício:
     * kg → [e1rm]; pc → `kg×1000 + reps` (a carga extra domina); reps → reps; tempo → seg; dist → km.
     */
    fun principal(tipo: TipoEx, s: Serie): Double = Nativo.op(Op.SERIE_PRINCIPAL, { tipo(tipo); serie(s) }) { real() }

    /** Arredonda a 0,5 kg como o aviso de recorde (`Math.round(x*2)/2`). */
    fun meioKg(x: Double): Double = Num.arredondar(x * 2) / 2
}
