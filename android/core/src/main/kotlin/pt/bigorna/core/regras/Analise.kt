package pt.bigorna.core.regras

import java.util.IdentityHashMap
import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.nativo.Alca
import pt.bigorna.core.nativo.Leitor
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import pt.bigorna.core.util.Num

/** Novo recorde ao marcar uma série (aviso "Novo recorde"). [rm] e [antes] só nos exercícios kg (senão 0). */
data class RecordeVivo(
    val nome: String,
    /** [TextoSerie.de] da série. */
    val serie: String,
    /** 1RM estimado da série (kg) ou 0. */
    val rm: Double,
    /** Melhor 1RM anterior (kg) ou 0. */
    val antes: Double,
    val tipo: TipoEx,
) {
    /**
     * Linha do aviso: `"{serie}"` + `" · 1RM estimado {x} kg"` (se rm) + `" (antes {y} kg)"` (se antes),
     * com valores arredondados a 0,5 kg.
     */
    val linha: String
        get() = serie +
            (if (rm != 0.0) " · 1RM estimado ${Num.fmtKg(Recordes.meioKg(rm))} kg" else "") +
            (if (antes != 0.0) " (antes ${Num.fmtKg(Recordes.meioKg(antes))} kg)" else "")
}

/** Volume e nº de séries de um treino (`estatTreino`). */
data class EstatTreino(val volume: Double, val series: Int)

/** Resumo ao vivo do treino em curso (`htmlResumo`): volume das séries feitas, séries feitas, exercícios. */
data class ResumoVivo(val volume: Double, val seriesFeitas: Int, val exercicios: Int)

/**
 * Índices do histórico e regras que dependem dele (volume, peso corporal, último treino, recordes).
 * Construir **uma vez por Estado** (é imutável e seguro entre threads).
 *
 * Os treinos são considerados por `inicio` descendente (ordem estável, como `S.treinos` da web).
 */
class Analise(val estado: Estado, val catalogo: Catalogo) {
    /** O histórico do lado do Rust, já com os índices. */
    internal val alca: Alca = Alca(
        Nativo.op(Op.ANALISE_NOVA, { alca(catalogo.alca); treinos(estado.treinos); medidas(estado.medidas); definicoes(estado.def) }) { longo() },
    )

    /** Treinos guardados por início descendente. */
    val treinos: List<Treino> by lazy { Nativo.op(Op.ANALISE_ORDEM, { alca(alca) }) { lista { estado.treinos[int()] } } }

    /** Volume e séries de cada treino guardado (calculados todos de uma vez quando o primeiro é pedido). */
    private val estats: Map<Treino, EstatTreino> by lazy {
        val m = IdentityHashMap<Treino, EstatTreino>(estado.treinos.size * 2)
        Nativo.op(Op.ANALISE_ESTATS, { alca(alca) }) {
            lista { EstatTreino(real(), int()) }.forEachIndexed { k, e -> m[estado.treinos[k]] = e }
        }
        m
    }

    // ---------- exercícios ----------

    /** Exercício por id (atalho para [Catalogo.ex]). */
    fun ex(id: String): Exercicio = catalogo.ex(id)

    // ---------- peso corporal e volume ----------

    /**
     * Peso corporal à data [ms] (`pesoEm`): o último peso registado com `data <= ms + 24 h`; se nenhum, o
     * **primeiro** peso registado; sem pesos → 0 (o corpo não conta para o volume).
     */
    fun pesoEm(ms: Long): Double = pesoEmOuNull(ms) ?: 0.0

    /** Como [pesoEm], mas null quando não há nenhum peso registado (`pesoEm` da web devolve null). */
    fun pesoEmOuNull(ms: Long): Double? = Nativo.op(Op.ANALISE_PESO, { alca(alca); longo(ms) }) { realOu() }

    /** Volume de um treino (`estatTreino(t).v`): soma de [volTotal] das séries não aquecimento. */
    fun volume(t: Treino): Double = estat(t).volume

    /** `estatTreino(t)`: volume das séries não‑A e nº de séries (todas, incluindo aquecimento). */
    fun estat(t: Treino): EstatTreino =
        estats[t] ?: Nativo.op(Op.ANALISE_ESTAT, { alca(alca); treino(t); sim(false) }) { EstatTreino(real(), int()) }

    /** Resumo ao vivo (`htmlResumo`): volume das séries feitas não‑A, nº de séries feitas, nº de exercícios. */
    fun resumoVivo(t: Treino): ResumoVivo =
        Nativo.op(Op.ANALISE_ESTAT, { alca(alca); treino(t); sim(true) }) { ResumoVivo(real(), int(), t.exercicios.size) }

    // ---------- histórico por exercício ----------

    /**
     * `ultimo(exId, antesDe, semId)`: a ocorrência do exercício no treino guardado mais recente com
     * `inicio < antesDe` e `id != semId`. Como na web, conta a **primeira** ocorrência em cada treino e salta
     * o treino se essa ocorrência não tem séries.
     */
    fun ultimo(exId: String, antesDe: Long = Long.MAX_VALUE, semId: String? = null): ExTreino? =
        Nativo.op(Op.ANALISE_ULTIMO, { alca(alca); texto(exId); longo(antesDe); textoOu(semId) }) { talvez { ocorrencia() } }

    private fun Leitor.ocorrencia(): ExTreino = estado.treinos[int()].exercicios[int()]

    /** O exercício aparece num treino guardado com `inicio < antesDe` e `id != semId` (mesmo sem séries). */
    fun jaFeito(exId: String, antesDe: Long, semId: String?): Boolean =
        Nativo.op(Op.ANALISE_JA_FEITO, { alca(alca); texto(exId); longo(antesDe); textoOu(semId) }) { sim() }

    /**
     * As [n] sessões mais recentes (treinos guardados com `id != semId`, sem limite de data) com séries não‑A
     * deste exercício; cada sessão junta as séries não‑A de todas as ocorrências no treino.
     */
    fun sessoesRecentes(exId: String, semId: String?, n: Int = 2): List<List<Serie>> =
        Nativo.op(Op.ANALISE_SESSOES, { alca(alca); texto(exId); textoOu(semId); int(n) }) { lista { series() } }

    /** Todas as ocorrências do exercício nos treinos guardados (treino, ocorrência), por início descendente. */
    fun ocorrencias(exId: String): List<Pair<Treino, ExTreino>> =
        Nativo.op(Op.ANALISE_OCORRENCIAS, { alca(alca); texto(exId) }) {
            lista { estado.treinos[int()].let { it to it.exercicios[int()] } }
        }

    /**
     * `melhorAntes`: máximo de [Recordes.principal] nas séries feitas (`feito != false`) não‑A do exercício,
     * em treinos com `inicio < antesDe` e `id != semId`; 0 se nenhuma.
     */
    fun melhorAntes(exId: String, tipo: TipoEx, antesDe: Long, semId: String?): Double =
        Nativo.op(Op.ANALISE_MELHOR_ANTES, { alca(alca); texto(exId); tipo(tipo); longo(antesDe); textoOu(semId) }) { real() }

    /**
     * `recordes(T)`: para cada exercício `i` do treino, a série feita (`feito == true`) não‑A com maior
     * [Recordes.principal] (a primeira em caso de empate). Conta se > 0, se o exercício **já tinha sido feito**
     * antes (treino com `inicio < T.inicio`, `id != T.id`) e se bate [melhorAntes]. Devolve `i → índice da série`.
     * Cada ocorrência repetida do mesmo exercício é avaliada à parte.
     */
    fun recordes(t: Treino): Map<Int, Int> =
        Nativo.op(Op.ANALISE_RECORDES, { alca(alca); treino(t) }) { recordes() }

    /**
     * `recordeAoVivo(T, e, j)`: a série [j] do exercício [i] acabou de ser marcada. É recorde se não é
     * aquecimento, vale > 0, o exercício já foi feito antes e bate tanto o melhor anterior ([melhorAntes]) como o
     * melhor das outras séries feitas deste exercício no treino atual.
     */
    fun recordeAoVivo(t: Treino, i: Int, j: Int): RecordeVivo? =
        if (i < 0 || j < 0) null
        else Nativo.op(Op.ANALISE_RECORDE_VIVO, { alca(alca); treino(t); int(i); int(j) }) { recordeVivo() }

    /** Nomes dos exercícios com recorde, pela ordem do treino (`"Recordes: {nomes}."`). */
    fun nomesRecordes(t: Treino, recs: Map<Int, Int> = recordes(t)): List<String> =
        recs.keys.sorted().map { ex(t.exercicios[it].exId).nome }

    companion object {
        /** Volume simples por série (`vol`): kg e pc → `kg × reps`; restantes 0. */
        fun vol(tipo: TipoEx, s: Serie): Double =
            if (tipo == TipoEx.KG || tipo == TipoEx.PC) (s.kg ?: 0.0) * (s.reps ?: 0.0) else 0.0

        /**
         * Volume de uma série nos resumos (`volTotal`): só kg, pc e reps;
         * `(extra + pctCorp × peso) × reps`, com `extra = 0` em reps, senão `kg`.
         */
        fun volTotal(x: Exercicio, s: Serie, peso: Double?): Double =
            Nativo.op(Op.SERIE_VOLUME, { exercicio(x); serie(s); realOu(peso) }) { real() }

        /** Exercício → série com recorde. */
        internal fun Leitor.recordes(): Map<Int, Int> = lista { int() to int() }.toMap()

        internal fun Leitor.recordeVivo(): RecordeVivo? = talvez { RecordeVivo(texto(), texto(), real(), real(), tipo()) }
    }
}
