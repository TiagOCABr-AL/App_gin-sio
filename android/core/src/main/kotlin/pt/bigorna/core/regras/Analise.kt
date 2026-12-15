package pt.bigorna.core.regras

import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.util.Num
import java.util.concurrent.ConcurrentHashMap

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

    /** Treinos guardados por início descendente. */
    val treinos: List<Treino> = estado.treinos.sortedByDescending { it.inicio }

    /** Um treino que contém o exercício: [primeiro] = primeira ocorrência, [todas] = todas as ocorrências. */
    private class Entrada(val treino: Treino, val primeiro: ExTreino, val todas: List<ExTreino>)

    /** exId → treinos que o contêm, por início descendente. */
    private val porEx: Map<String, List<Entrada>> = run {
        val m = HashMap<String, MutableList<Entrada>>()
        for (t in treinos) {
            val vistos = LinkedHashMap<String, MutableList<ExTreino>>()
            for (e in t.exercicios) vistos.getOrPut(e.exId) { ArrayList(1) }.add(e)
            for ((id, l) in vistos) m.getOrPut(id) { ArrayList() }.add(Entrada(t, l[0], l))
        }
        m
    }

    /** Pesos corporais (medidas com peso ≠ 0) por data ascendente. */
    private val pesos: List<Pair<Long, Double>> = estado.medidas
        .filter { (it.peso ?: 0.0).let { p -> p != 0.0 && !p.isNaN() } }
        .sortedBy { it.data }
        .map { it.data to it.peso!! }

    /** Cache do melhor valor por treino (exId|tipo → valores e máximos dos sufixos). */
    private class Melhores(val valores: DoubleArray, val maxSufixo: DoubleArray)
    private val cacheMelhores = ConcurrentHashMap<String, Melhores>()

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
    fun pesoEmOuNull(ms: Long): Double? {
        if (pesos.isEmpty()) return null
        val lim = ms + 86_400_000L
        // último índice com data <= lim
        var lo = 0
        var hi = pesos.size - 1
        var r = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (pesos[mid].first <= lim) { r = mid; lo = mid + 1 } else hi = mid - 1
        }
        return if (r >= 0) pesos[r].second else pesos[0].second
    }

    /** Volume de um treino (`estatTreino(t).v`): soma de [volTotal] das séries não aquecimento. */
    fun volume(t: Treino): Double = estat(t).volume

    /** `estatTreino(t)`: volume das séries não‑A e nº de séries (todas, incluindo aquecimento). */
    fun estat(t: Treino): EstatTreino {
        var v = 0.0
        var n = 0
        val peso = pesoEm(t.inicio)
        for (e in t.exercicios) {
            val x = ex(e.exId)
            for (s in e.series) {
                n++
                if (s.tipo != TipoSerie.A) v += volTotal(x, s, peso)
            }
        }
        return EstatTreino(v, n)
    }

    /** Resumo ao vivo (`htmlResumo`): volume das séries feitas não‑A, nº de séries feitas, nº de exercícios. */
    fun resumoVivo(t: Treino): ResumoVivo {
        var v = 0.0
        var n = 0
        val peso = pesoEm(t.inicio)
        for (e in t.exercicios) {
            val x = ex(e.exId)
            for (s in e.series) if (s.feito == true) {
                n++
                if (s.tipo != TipoSerie.A) v += volTotal(x, s, peso)
            }
        }
        return ResumoVivo(v, n, t.exercicios.size)
    }

    // ---------- histórico por exercício ----------

    /** Primeiro índice (na lista descendente) de um treino com `inicio < antesDe`. */
    private fun inicioSufixo(l: List<Entrada>, antesDe: Long): Int {
        var lo = 0
        var hi = l.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (l[mid].treino.inicio < antesDe) hi = mid else lo = mid + 1
        }
        return lo
    }

    /**
     * `ultimo(exId, antesDe, semId)`: a ocorrência do exercício no treino guardado mais recente com
     * `inicio < antesDe` e `id != semId`. Como na web, conta a **primeira** ocorrência em cada treino e salta
     * o treino se essa ocorrência não tem séries.
     */
    fun ultimo(exId: String, antesDe: Long = Long.MAX_VALUE, semId: String? = null): ExTreino? {
        val l = porEx[exId] ?: return null
        for (k in inicioSufixo(l, antesDe) until l.size) {
            val en = l[k]
            if (en.treino.id == semId) continue
            if (en.primeiro.series.isNotEmpty()) return en.primeiro
        }
        return null
    }

    /** O exercício aparece num treino guardado com `inicio < antesDe` e `id != semId` (mesmo sem séries). */
    fun jaFeito(exId: String, antesDe: Long, semId: String?): Boolean {
        val l = porEx[exId] ?: return false
        for (k in inicioSufixo(l, antesDe) until l.size) if (l[k].treino.id != semId) return true
        return false
    }

    /**
     * As [n] sessões mais recentes (treinos guardados com `id != semId`, sem limite de data) com séries não‑A
     * deste exercício; cada sessão junta as séries não‑A de todas as ocorrências no treino.
     */
    fun sessoesRecentes(exId: String, semId: String?, n: Int = 2): List<List<Serie>> {
        val l = porEx[exId] ?: return emptyList()
        val out = ArrayList<List<Serie>>(n)
        for (en in l) {
            if (en.treino.id == semId) continue
            val ss = en.todas.flatMap { it.series }.filter { it.tipo != TipoSerie.A }
            if (ss.isNotEmpty()) out.add(ss)
            if (out.size == n) break
        }
        return out
    }

    /** Todas as ocorrências do exercício nos treinos guardados (treino, ocorrência), por início descendente. */
    fun ocorrencias(exId: String): List<Pair<Treino, ExTreino>> =
        porEx[exId].orEmpty().flatMap { en -> en.todas.map { en.treino to it } }

    private fun melhores(exId: String, tipo: TipoEx, l: List<Entrada>): Melhores =
        cacheMelhores.getOrPut("$exId|${tipo.cod}") {
            val v = DoubleArray(l.size) { k -> melhorNoTreino(l[k], tipo) }
            val suf = DoubleArray(l.size)
            var m = 0.0
            for (k in l.indices.reversed()) { m = maxOf(m, v[k]); suf[k] = m }
            Melhores(v, suf)
        }

    private fun melhorNoTreino(en: Entrada, tipo: TipoEx): Double {
        var m = 0.0
        for (e in en.todas) for (s in e.series) if (s.feita && s.tipo != TipoSerie.A) m = maxOf(m, Recordes.principal(tipo, s))
        return m
    }

    /**
     * `melhorAntes`: máximo de [Recordes.principal] nas séries feitas (`feito != false`) não‑A do exercício,
     * em treinos com `inicio < antesDe` e `id != semId`; 0 se nenhuma.
     */
    fun melhorAntes(exId: String, tipo: TipoEx, antesDe: Long, semId: String?): Double {
        val l = porEx[exId] ?: return 0.0
        val k0 = inicioSufixo(l, antesDe)
        if (k0 >= l.size) return 0.0
        val mel = melhores(exId, tipo, l)
        var excluido = -1
        if (semId != null) for (k in k0 until l.size) if (l[k].treino.id == semId) { excluido = k; break }
        if (excluido < 0) return mel.maxSufixo[k0]
        var m = 0.0
        for (k in k0 until l.size) if (k != excluido && l[k].treino.id != semId) m = maxOf(m, mel.valores[k])
        return m
    }

    /**
     * `recordes(T)`: para cada exercício `i` do treino, a série feita (`feito == true`) não‑A com maior
     * [Recordes.principal] (a primeira em caso de empate). Conta se > 0, se o exercício **já tinha sido feito**
     * antes (treino com `inicio < T.inicio`, `id != T.id`) e se bate [melhorAntes]. Devolve `i → índice da série`.
     * Cada ocorrência repetida do mesmo exercício é avaliada à parte.
     */
    fun recordes(t: Treino): Map<Int, Int> {
        val out = LinkedHashMap<Int, Int>()
        t.exercicios.forEachIndexed { i, e ->
            val tipo = ex(e.exId).tipo
            var melhor = -1.0
            var idx = -1
            e.series.forEachIndexed { j, s ->
                if (s.feito == true && s.tipo != TipoSerie.A) {
                    val v = Recordes.principal(tipo, s)
                    if (v > melhor) { melhor = v; idx = j }
                }
            }
            if (idx < 0 || melhor <= 0) return@forEachIndexed
            if (jaFeito(e.exId, t.inicio, t.id) && melhor > melhorAntes(e.exId, tipo, t.inicio, t.id)) out[i] = idx
        }
        return out
    }

    /**
     * `recordeAoVivo(T, e, j)`: a série [j] do exercício [i] acabou de ser marcada. É recorde se não é
     * aquecimento, vale > 0, o exercício já foi feito antes e bate tanto o melhor anterior ([melhorAntes]) como o
     * melhor das outras séries feitas deste exercício no treino atual.
     */
    fun recordeAoVivo(t: Treino, i: Int, j: Int): RecordeVivo? {
        val e = t.exercicios.getOrNull(i) ?: return null
        val s = e.series.getOrNull(j) ?: return null
        val x = ex(e.exId)
        if (s.tipo == TipoSerie.A) return null
        val v = Recordes.principal(x.tipo, s)
        if (v <= 0) return null
        if (!jaFeito(e.exId, t.inicio, t.id)) return null
        var hoje = 0.0
        t.exercicios.forEachIndexed { a, y ->
            if (y.exId == e.exId) y.series.forEachIndexed { k, z ->
                if (z.feito == true && z.tipo != TipoSerie.A && !(a == i && k == j)) hoje = maxOf(hoje, Recordes.principal(x.tipo, z))
            }
        }
        val antes = melhorAntes(e.exId, x.tipo, t.inicio, t.id)
        if (v <= maxOf(antes, hoje)) return null
        val kg = x.tipo == TipoEx.KG
        return RecordeVivo(x.nome, TextoSerie.de(x.tipo, s), if (kg) Recordes.e1rm(s) else 0.0, if (kg) antes else 0.0, x.tipo)
    }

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
        fun volTotal(x: Exercicio, s: Serie, peso: Double?): Double {
            if (x.tipo != TipoEx.KG && x.tipo != TipoEx.PC && x.tipo != TipoEx.REPS) return 0.0
            val extra = if (x.tipo == TipoEx.REPS) 0.0 else (s.kg ?: 0.0)
            val corp = if (x.pctCorp != 0.0 && peso != null && peso != 0.0) x.pctCorp * peso else 0.0
            return (extra + corp) * (s.reps ?: 0.0)
        }
    }
}
