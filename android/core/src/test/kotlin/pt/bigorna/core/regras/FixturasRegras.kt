package pt.bigorna.core.regras

import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.modelo.Alvo
import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino

/** Construtores curtos para os testes das regras. */
internal object Fx {
    const val DIA = 86_400_000L
    const val T0 = 1_765_000_000_000L

    const val SUPINO = "b-supino-halteres"      // kg
    const val FLEXOES = "b-flexoes"             // reps, 65%
    const val FUNDOS = "b-fundos-paralelas"     // pc, 100%
    const val SUPERMAN = "b-superman"           // pc, 0%
    const val PRANCHA = "b-prancha"             // tempo
    const val CORRIDA = "b-corrida"             // dist
    const val REMADA = "b-remada-halter"        // kg
    const val GOBLET = "b-agachamento-goblet"   // kg
    const val PUXADA_EL = "b-puxada-elastico"   // reps, sem versão com peso

    fun s(
        kg: Double? = null, reps: Double? = null, tipo: TipoSerie = TipoSerie.N, feito: Boolean? = true,
        seg: Double? = null, km: Double? = null, min: Double? = null, rpe: Double? = null, nota: String? = null,
    ) = Serie(tipo = tipo, feito = feito, kg = kg, reps = reps, seg = seg, km = km, min = min, rpe = rpe, nota = nota)

    fun a(kg: Double? = null, reps: Double? = null, feito: Boolean? = true) = s(kg, reps, TipoSerie.A, feito)

    /** Série por fazer (treino em curso). */
    fun p(kg: Double? = null, reps: Double? = null, tipo: TipoSerie = TipoSerie.N, seg: Double? = null, km: Double? = null, min: Double? = null) =
        s(kg, reps, tipo, false, seg, km, min)

    fun ex(
        exId: String, vararg series: Serie, descanso: Int? = 90, ss: String? = null, alvo: Alvo? = null,
        sugKg: Double? = null, semSug: Boolean? = null, semAq: Boolean? = null, nota: String = "",
    ) = ExTreino(exId = exId, nota = nota, ss = ss, descanso = descanso, alvo = alvo, sugKg = sugKg, semSug = semSug, semAq = semAq, series = series.toList())

    fun treino(id: String, inicio: Long, vararg exs: ExTreino, rotinaId: String? = null, fim: Long? = inicio + 3_600_000) =
        Treino(id = id, nome = "Treino $id", rotinaId = rotinaId, inicio = inicio, fim = fim, exercicios = exs.toList())

    fun ativo(vararg exs: ExTreino, inicio: Long = T0 + 30 * DIA, rotinaId: String? = null) =
        Treino(id = "ativo", nome = "Ativo", rotinaId = rotinaId, inicio = inicio, exercicios = exs.toList())

    fun estado(
        treinos: List<Treino> = emptyList(), medidas: List<Medida> = emptyList(), proprios: List<Exercicio> = emptyList(),
        def: Definicoes = Definicoes(), rotinas: List<Rotina> = emptyList(),
    ) = Estado(carregado = true, exercicios = proprios, rotinas = rotinas, treinos = treinos.sortedByDescending { it.inicio }, medidas = medidas, def = def)

    fun analise(e: Estado) = Analise(e, Catalogo(e.exercicios))

    fun analise(vararg treinos: Treino, def: Definicoes = Definicoes(), medidas: List<Medida> = emptyList()) =
        analise(estado(treinos.toList(), medidas = medidas, def = def))

    /** Gerador determinístico de ids de superset: s1, s2, … */
    fun contador(prefixo: String = "s"): () -> String {
        var n = 0
        return { prefixo + (++n) }
    }

    fun tec(a: Analise) = TreinoEmCurso(a, contador("n"))
}
