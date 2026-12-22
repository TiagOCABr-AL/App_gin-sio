package pt.bigorna.core.estatisticas

import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.regras.Analise
import pt.bigorna.core.regras.Recordes
import pt.bigorna.core.regras.TextoSerie
import pt.bigorna.core.util.Datas
import pt.bigorna.core.util.Num
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max

/** Mosaico de número: [valor] grande e [rotulo] por baixo. */
data class Mosaico(val valor: String, val rotulo: String)

/**
 * Mosaico do resumo semanal com a linha de comparação `"semana passada: {x}"`;
 * [sobe] = destacar (atual ≥ anterior e atual ≠ 0).
 */
data class MosaicoComparado(val valor: String, val rotulo: String, val comparacao: String, val sobe: Boolean)

/**
 * Números de uma semana.
 * @property dias dias de calendário (locais) distintos com início de treino.
 * @property volume soma dos volumes dos treinos (sem aquecimentos).
 * @property series séries que não são aquecimento e não estão marcadas como por fazer.
 * @property duracaoMs soma de `(fim ?: início) − início`.
 * @property grupos séries por grupo muscular ("Outro" se vazio), pela ordem em que aparecem (inclui zeros).
 */
data class EstatSemana(
    val treinos: Int,
    val dias: Int,
    val volume: Double,
    val series: Int,
    val duracaoMs: Long,
    val grupos: List<Pair<String, Int>>,
)

/**
 * Cartão "Esta semana".
 * @property inicio segunda-feira 00:00 locais (ms); [desde] = `"desde {fData(segunda)}"`.
 * @property musculos grupos com séries > 0, por nº de séries decrescente (para `"Séries por músculo: {Grupo} **{n}** · …"`);
 *   vazio → mostrar [SEM_TREINOS].
 */
data class ResumoSemana(
    val inicio: Long,
    val desde: String,
    val atual: EstatSemana,
    val anterior: EstatSemana,
    val mosaicos: List<MosaicoComparado>,
    val musculos: List<Pair<String, Int>>,
) {
    companion object {
        const val SEM_TREINOS = "Ainda não treinaste esta semana."
        const val PREFIXO_MUSCULOS = "Séries por músculo: "
    }
}

/** Dia do calendário: [treinos] = nº de treinos começados nesse dia; [hoje] = anel extra; [descricao] para acessibilidade. */
data class DiaCalendario(val dia: Int, val data: LocalDate, val treinos: Int, val hoje: Boolean) {
    val descricao: String get() = "$dia: $treinos ${if (treinos == 1) "treino" else "treinos"}"
}

/**
 * Mês do calendário.
 * @property titulo `"Janeiro 2026"`; [totalTexto] `"{n} treino|treinos"` (treinos começados no mês).
 * @property vazios células em branco antes do dia 1 (semana começa à segunda).
 * @property podeAvancar false quando já é o mês atual (botão `›` desativado).
 */
data class MesCalendario(
    val desloc: Int,
    val ano: Int,
    val mes: Int,
    val titulo: String,
    val total: Int,
    val totalTexto: String,
    val vazios: Int,
    val dias: List<DiaCalendario>,
    val podeAvancar: Boolean,
) {
    companion object {
        /** Cabeçalho dos dias da semana (segunda primeiro). */
        val DIAS_SEMANA: List<String> = listOf("S", "T", "Q", "Q", "S", "S", "D")
    }
}

/** Métrica do gráfico "Últimas 12 semanas". */
enum class MetricaSemanas(val rotulo: String) { TREINOS("Treinos"), VOLUME("Volume"), HORAS("Horas") }

/** Uma das 12 semanas: início (segunda 00:00 local), rótulo `"5/1"` e os três valores. */
data class Semana12(val inicio: Long, val rotulo: String, val treinos: Int, val volume: Double, val horas: Double) {
    fun valor(m: MetricaSemanas): Double = when (m) {
        MetricaSemanas.TREINOS -> treinos.toDouble()
        MetricaSemanas.VOLUME -> volume
        MetricaSemanas.HORAS -> horas
    }
}

/**
 * Barra do gráfico semanal.
 * @property altura fração da altura disponível (0,02..0,78): `max(2 %, 100 % × v / máx × 0,78)`.
 * @property texto por cima da barra ("" quando 0); [rotulo] por baixo (`"5/1"`); [zero] = estilo de barra vazia.
 */
data class Barra(val valor: Double, val altura: Float, val texto: String, val rotulo: String, val zero: Boolean)

/** Linha de "Séries por músculo, últimos 30 dias": [fracao] = largura da barra (n / máx). */
data class LinhaMusculo(val grupo: String, val series: Int, val fracao: Float)

/**
 * Linha de "Por exercício".
 * @property sigla 2 primeiros caracteres do grupo (ou "?").
 * @property sub `"{n} treino|treinos · melhor: {melhor}"`.
 */
data class LinhaExercicio(val exId: String, val nome: String, val sigla: String, val treinos: Int, val melhor: String, val sub: String)

/**
 * Tudo o que o ecrã Progresso mostra (spec §5.1–5.7), calculado numa só passagem pelos treinos.
 * Construir uma vez por [Estado] (e por minuto/dia, porque depende de [agora]).
 *
 * @param estado treinos por início DESCENDENTE, medidas por data ascendente.
 * @param agora instante atual (ms), injetado para testes.
 * @param zona fuso para dias, semanas e meses (as datas por extenso usam o fuso de [Datas]).
 */
class Progresso(
    private val estado: Estado,
    private val catalogo: Catalogo,
    private val analise: Analise,
    val agora: Long,
    private val zona: ZoneId = ZoneId.systemDefault(),
) {
    /** Nº total de treinos. */
    val total: Int = estado.treinos.size

    /** Treinos começados desde o dia 1 deste mês, 00:00 locais. */
    val esteMes: Int

    /** Semanas seguidas com treino (a semana atual sem treino ainda não quebra a sequência). */
    val semanasSeguidas: Int

    /** Horas a treinar (soma de `fim − início`). */
    val horas: Double

    /** Cartão de atalho para as Medidas. */
    val cartaoMedidas: CartaoMedidas = Medidas.cartao(estado.medidas, zona)

    /** Mosaicos do topo: total, este mês, semanas seguidas, horas. */
    val numeros: List<Mosaico>

    /** Cartão "Esta semana". */
    val semana: ResumoSemana

    /** As 12 semanas, da mais antiga para a atual. */
    val semanas: List<Semana12>

    /** "Séries por músculo, últimos 30 dias" (vazio → `"Sem treinos nos últimos 30 dias."`). */
    val musculos30: List<LinhaMusculo>

    /** Os 10 exercícios mais feitos (vazio → `"Termina o primeiro treino para veres aqui a tua evolução."`). */
    val topExercicios: List<LinhaExercicio>

    private val hoje: LocalDate = dia(agora)
    private val porDia: Map<LocalDate, List<Treino>>

    init {
        val iniMes = hoje.withDayOfMonth(1).atStartOfDay(zona).toInstant().toEpochMilli()
        val segunda = segundaDe(hoje)
        val iniSem = inicioDia(segunda)
        val iniSemAnt = inicioDia(segunda.minusDays(7))
        val inicios12 = LongArray(12) { i -> inicioDia(segunda.minusDays(7L * (11 - i))) }
        val lim30 = agora - 30 * DIA_MS

        val atual = AcumSemana()
        val anterior = AcumSemana()
        val n12 = IntArray(12)
        val v12 = DoubleArray(12)
        val h12 = DoubleArray(12)
        val semanasComTreino = HashSet<Long>()
        val dias = HashMap<LocalDate, MutableList<Treino>>()
        val grupos30 = LinkedHashMap<String, Int>()
        val porEx = LinkedHashMap<String, AcumEx>()
        var mes = 0
        var msTotal = 0L

        for (t in estado.treinos) {
            val d = dia(t.inicio)
            val durMs = (t.fim ?: t.inicio) - t.inicio
            msTotal += durMs
            if (t.inicio >= iniMes) mes++
            semanasComTreino += inicioDia(segundaDe(d))
            dias.getOrPut(d) { ArrayList(1) } += t

            // o volume só é preciso nas últimas 12 semanas (que incluem esta e a anterior)
            if (t.inicio >= inicios12[0]) {
                val vol = analise.volume(t)
                when {
                    t.inicio >= iniSem -> atual.juntar(t, d, vol, durMs)
                    t.inicio >= iniSemAnt -> anterior.juntar(t, d, vol, durMs)
                }
                var i = 11
                while (inicios12[i] > t.inicio) i--
                n12[i]++
                v12[i] += vol
                h12[i] += durMs / 36e5
            }
            val recente = t.inicio >= lim30
            for (e in t.exercicios) {
                val ac = porEx.getOrPut(e.exId) { AcumEx(catalogo.ex(e.exId).tipo) }
                ac.blocos++
                var naoAq = 0
                for (s in e.series) {
                    if (s.tipo == TipoSerie.A) continue
                    naoAq++
                    val v = if (ac.tipo == TipoEx.KG) (s.kg ?: 0.0) else Recordes.principal(ac.tipo, s)
                    if (v > ac.melhorV) { ac.melhorV = v; ac.melhor = s }
                }
                if (recente) {
                    val g = grupo(e.exId)
                    grupos30[g] = (grupos30[g] ?: 0) + naoAq
                }
            }
        }

        esteMes = mes
        horas = msTotal / 36e5
        porDia = dias

        var seq = 0
        var w = segunda
        if (inicioDia(w) !in semanasComTreino) w = w.minusDays(7)
        while (inicioDia(w) in semanasComTreino) { seq++; w = w.minusDays(7) }
        semanasSeguidas = seq

        numeros = listOf(
            Mosaico(total.toString(), "treinos no total"),
            Mosaico(esteMes.toString(), "este mês"),
            Mosaico(seq.toString(), if (seq == 1) "semana seguida" else "semanas seguidas"),
            Mosaico(Num.fmtN(horas, 1), "horas a treinar"),
        )

        val a = atual.estat()
        val b = anterior.estat()
        fun comp(x: Double, y: Double, texto: String) = "semana passada: $texto" to (x >= y && x != 0.0)
        val mosaicos = listOf(
            Triple(a.dias.toString(), if (a.dias == 1) "dia de treino" else "dias de treino", comp(a.dias.toDouble(), b.dias.toDouble(), b.dias.toString())),
            Triple(kgT(a.volume), "volume", comp(a.volume, b.volume, kgT(b.volume))),
            Triple(a.series.toString(), "séries", comp(a.series.toDouble(), b.series.toDouble(), b.series.toString())),
            Triple(Datas.fmtDur(a.duracaoMs), "a treinar", comp(a.duracaoMs.toDouble(), b.duracaoMs.toDouble(), Datas.fmtDur(b.duracaoMs))),
        ).map { (v, r, c) -> MosaicoComparado(v, r, c.first, c.second) }
        semana = ResumoSemana(
            inicio = iniSem,
            desde = "desde ${Datas.fData(iniSem, zona)}",
            atual = a,
            anterior = b,
            mosaicos = mosaicos,
            musculos = a.grupos.filter { it.second != 0 }.sortedByDescending { it.second },
        )

        semanas = List(12) { i ->
            val ds = segunda.minusDays(7L * (11 - i))
            Semana12(inicios12[i], "${ds.dayOfMonth}/${ds.monthValue}", n12[i], v12[i], h12[i])
        }

        val gl = grupos30.entries.map { it.key to it.value }.sortedByDescending { it.second }
        val gmax = max(1, gl.maxOfOrNull { it.second } ?: 0)
        musculos30 = gl.map { (g, n) -> LinhaMusculo(g, n, n.toFloat() / gmax) }

        topExercicios = porEx.entries.sortedByDescending { it.value.blocos }.take(10).map { (id, ac) ->
            val x = catalogo.ex(id)
            val melhor = ac.melhor?.let { TextoSerie.de(ac.tipo, it) } ?: "—"
            LinhaExercicio(
                exId = id,
                nome = x.nome,
                sigla = x.grupo.ifEmpty { "?" }.take(2),
                treinos = ac.blocos,
                melhor = melhor,
                sub = "${ac.blocos} ${if (ac.blocos == 1) "treino" else "treinos"} · melhor: $melhor",
            )
        }
    }

    /** Barras do gráfico das 12 semanas para a métrica escolhida. */
    fun barras(m: MetricaSemanas): List<Barra> {
        val valores = semanas.map { it.valor(m) }
        val maximo = max(valores.max(), 1.0)
        return semanas.mapIndexed { i, s ->
            val v = valores[i]
            Barra(
                valor = v,
                altura = max(2.0, 100 * v / maximo * .78).toFloat() / 100f,
                texto = if (v == 0.0) "" else textoBarra(m, v),
                rotulo = s.rotulo,
                zero = v == 0.0,
            )
        }
    }

    /**
     * Mês do calendário com deslocamento [desloc] em meses (0 = mês atual, -1 = anterior, …). O botão `›` só fica
     * ativo com [desloc] < 0 ([MesCalendario.podeAvancar]).
     */
    fun calendario(desloc: Int): MesCalendario {
        val m = hoje.withDayOfMonth(1).plusMonths(desloc.toLong())
        var total = 0
        val dias = (1..m.lengthOfMonth()).map { d ->
            val data = m.withDayOfMonth(d)
            val n = porDia[data]?.size ?: 0
            total += n
            DiaCalendario(d, data, n, data == hoje)
        }
        return MesCalendario(
            desloc = desloc,
            ano = m.year,
            mes = m.monthValue,
            titulo = "${MESES[m.monthValue - 1].replaceFirstChar { it.uppercaseChar() }} ${m.year}",
            total = total,
            totalTexto = "$total ${if (total == 1) "treino" else "treinos"}",
            vazios = m.dayOfWeek.value - 1,
            dias = dias,
            podeAvancar = desloc < 0,
        )
    }

    /**
     * Treinos começados num dia (pela ordem do histórico, mais recente primeiro). Se for só um, abre-se o detalhe;
     * senão mostra-se o diálogo "Treinos deste dia" com [textoOpcaoDia].
     */
    fun treinosDoDia(data: LocalDate): List<Treino> = porDia[data].orEmpty()

    /** Opção do diálogo "Treinos deste dia": `"{HH:MM} · {nome}"`. */
    fun textoOpcaoDia(t: Treino): String = "${Datas.fHora(t.inicio, zona)} · ${t.nome}"

    /** Detalhe e progresso de um exercício. */
    fun exercicio(exId: String): ProgressoExercicio = ProgressoExercicio(exId, estado, catalogo, zona)

    private fun grupo(exId: String): String = catalogo.ex(exId).grupo.ifEmpty { "Outro" }

    private fun dia(ms: Long): LocalDate = LocalDate.ofInstant(Instant.ofEpochMilli(ms), zona)

    private fun inicioDia(d: LocalDate): Long = d.atStartOfDay(zona).toInstant().toEpochMilli()

    private fun segundaDe(d: LocalDate): LocalDate = d.minusDays((d.dayOfWeek.value - 1).toLong())

    private inner class AcumSemana {
        var n = 0
        val dias = HashSet<LocalDate>()
        var v = 0.0
        var s = 0
        var d = 0L
        val g = LinkedHashMap<String, Int>()

        fun juntar(t: Treino, dia: LocalDate, vol: Double, dur: Long) {
            n++
            dias += dia
            v += vol
            d += dur
            for (e in t.exercicios) {
                val k = e.series.count { it.tipo != TipoSerie.A && it.feita }
                s += k
                val gr = grupo(e.exId)
                g[gr] = (g[gr] ?: 0) + k
            }
        }

        fun estat() = EstatSemana(n, dias.size, v, s, d, g.entries.map { it.key to it.value })
    }

    private class AcumEx(val tipo: TipoEx) {
        var blocos = 0
        var melhorV = 0.0
        var melhor: Serie? = null
    }

    companion object {
        private const val DIA_MS = 86_400_000L

        /** Nomes dos meses (minúsculas, pt-PT). */
        val MESES: List<String> = listOf(
            "janeiro", "fevereiro", "março", "abril", "maio", "junho",
            "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
        )

        /** Volume em toneladas a partir de 1000 kg: `"1,2 t"`, senão `"850 kg"`. */
        fun kgT(v: Double): String = if (v >= 1000) "${Num.fmtN(v / 1000, 1)} t" else "${Num.fmtKg(v)} kg"

        /** Texto por cima de uma barra semanal (valor ≠ 0). */
        fun textoBarra(m: MetricaSemanas, v: Double): String = when (m) {
            MetricaSemanas.TREINOS -> v.toLong().toString()
            MetricaSemanas.VOLUME -> if (v >= 1000) "${Num.fmtN(v / 1000, 1)} t" else Num.fmtKg(v)
            MetricaSemanas.HORAS -> Num.fmtN(v, 1)
        }
    }
}
