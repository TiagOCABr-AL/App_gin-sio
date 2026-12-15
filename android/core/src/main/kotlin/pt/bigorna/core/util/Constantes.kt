package pt.bigorna.core.util

import pt.bigorna.core.modelo.TipoSerie

/** Constantes da app web (valores e textos verbatim). */
object Constantes {
    /** Tempos de descanso possíveis, em segundos (`DESCANSOS`). */
    val DESCANSOS: List<Int> = listOf(0, 30, 45, 60, 75, 90, 120, 150, 180, 240, 300)

    /** Descanso por defeito (s) quando não há rotina nem treino anterior (`DEF_BASE.descanso`). */
    const val DESCANSO_DEF: Int = 90

    /** Incremento por defeito da sobrecarga progressiva, em kg (`DEF_BASE.incKg`). */
    const val INC_KG: Double = 2.5

    /** Nº de séries por defeito de um exercício novo (treino sem histórico, rotina). */
    const val SERIES_DEF: Int = 3
    const val SERIES_MIN: Int = 1
    const val SERIES_MAX: Int = 20

    /** Nome de um treino começado sem nome (treino vazio). */
    const val NOME_TREINO: String = "Treino"

    /** Notas das rotinas criadas por "Usar 4 rotinas de exemplo". */
    const val NOTAS_EXEMPLO: String = "Rotina de exemplo: ajusta à tua vontade."

    /** Nome de um exercício cujo id não existe. */
    const val EX_REMOVIDO: String = "Exercício removido"

    // limites de texto (maxlength dos campos da web)
    const val MAX_NOME_ROTINA: Int = 60
    const val MAX_NOME_EX: Int = 80
    const val MAX_NOTA_FIXA: Int = 500
    const val MAX_TEXTO: Int = 200

    /** Nome de cada tipo de série (`NOME_SERIE`). */
    val NOME_SERIE: Map<TipoSerie, String> = linkedMapOf(
        TipoSerie.N to "Normal",
        TipoSerie.A to "Aquecimento",
        TipoSerie.F to "Até à falha",
        TipoSerie.D to "Drop set",
    )

    /** Valores de RPE oferecidos, por esta ordem (depois de "Sem RPE"). */
    val RPES: List<Double> = listOf(10.0, 9.5, 9.0, 8.5, 8.0, 7.5, 7.0, 6.5, 6.0)

    /** Rótulo de um RPE no menu "Esforço (RPE)": `"10 · nada mais"`, `"9,5"`, `"9 · mais 1 repetição"`… */
    fun rotuloRpe(rpe: Double): String = Num.fmtN(rpe) + when (rpe) {
        10.0 -> " · nada mais"
        9.0 -> " · mais 1 repetição"
        8.0 -> " · mais 2"
        7.0 -> " · mais 3"
        6.0 -> " · mais 4"
        else -> ""
    }

    /** Opções de "Peso corporal no volume" do formulário de exercício (fração → texto). */
    val PCT_CORPORAL_OPCOES: List<Pair<Double, String>> = listOf(
        0.0 to "Não conta",
        0.5 to "50% do teu peso",
        0.65 to "65% (como nas flexões)",
        0.85 to "85% (como no agachamento)",
        1.0 to "100% (como nas elevações)",
    )

    /** Rótulo de um descanso nos menus: 0 → `"Sem descanso"`, senão `"M:SS"`. */
    fun rotuloDescanso(seg: Int): String = if (seg == 0) "Sem descanso" else Datas.fmtDesc(seg)

    /** Rótulo de um descanso no editor de rotina: 0 → `"nenhum"`, senão `"M:SS"`. */
    fun rotuloDescansoRotina(seg: Int): String = if (seg == 0) "nenhum" else Datas.fmtDesc(seg)
}
