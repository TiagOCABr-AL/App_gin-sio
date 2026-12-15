package pt.bigorna.core.estatisticas

import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.biblioteca.TiposEx
import pt.bigorna.core.io.NumeroJs
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.regras.Recordes
import pt.bigorna.core.regras.TextoSerie
import pt.bigorna.core.util.Datas
import pt.bigorna.core.util.Num
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min

/** Métrica do gráfico de um exercício: [chave] estável (para guardar a escolha), [rotulo] do separador e [unidade]. */
enum class MetricaEx(val chave: String, val rotulo: String, val unidade: String) {
    PESO_MAX("kg", "Peso máximo", "kg"),
    RM("1rm", "1RM estimado", "kg"),
    VOLUME("vol", "Volume", "kg"),
    REPS_MAX("reps", "Reps máximas", ""),
    REPS_TOTAL("tot", "Total de reps", ""),
    CARGA_EXTRA("kg", "Carga extra", "kg"),
    TEMPO_MAX("seg", "Tempo máximo", "s"),
    DISTANCIA("km", "Distância", "km"),
    RITMO("ritmo", "Ritmo", "min/km");

    /** Valor de um treino a partir das suas séries deste exercício que não são aquecimento (0 = sem ponto). */
    fun valor(series: List<Serie>): Double = when (this) {
        PESO_MAX, CARGA_EXTRA -> series.maxDe { it.kg ?: 0.0 }
        RM -> series.maxDe { Recordes.e1rm(it) }
        VOLUME -> series.sumOf { volKg(it) }
        REPS_MAX -> series.maxDe { it.reps ?: 0.0 }
        REPS_TOTAL -> series.sumOf { it.reps ?: 0.0 }
        TEMPO_MAX -> series.maxDe { it.seg ?: 0.0 }
        DISTANCIA -> series.maxDe { it.km ?: 0.0 }
        RITMO -> {
            var r = Double.POSITIVE_INFINITY
            for (s in series) {
                val km = s.km ?: 0.0
                val mn = s.min ?: 0.0
                if (km != 0.0 && mn != 0.0) r = min(r, mn / km)
            }
            if (r == Double.POSITIVE_INFINITY) 0.0 else r
        }
    }

    companion object {
        /** Separadores do gráfico por tipo de exercício (o primeiro é o predefinido). */
        fun de(tipo: TipoEx): List<MetricaEx> = when (tipo) {
            TipoEx.KG -> listOf(PESO_MAX, RM, VOLUME)
            TipoEx.PC -> listOf(REPS_MAX, REPS_TOTAL, CARGA_EXTRA)
            TipoEx.REPS -> listOf(REPS_MAX, REPS_TOTAL)
            TipoEx.TEMPO -> listOf(TEMPO_MAX)
            TipoEx.DIST -> listOf(DISTANCIA, RITMO)
        }

        private inline fun List<Serie>.maxDe(f: (Serie) -> Double): Double {
            var m = 0.0
            for (s in this) m = max(m, f(s))
            return m
        }
    }
}

/** Mosaico de recorde: [texto] (ou "—"), [rotulo] e a data do treino ([dataTexto] = `fDataAno`), null se não houver. */
data class MosaicoRecorde(val rotulo: String, val texto: String, val data: Long?, val dataTexto: String?)

/** Cartão do histórico de um exercício: `**{dataTexto}** · {nome}` e as séries em [series] (`textoSerie` juntos por " · "). */
data class SessaoEx(val treino: Treino, val dataTexto: String, val nome: String, val series: String)

/**
 * Detalhe e progresso de um exercício (spec §5.8). Construir com [Progresso.exercicio] ou diretamente.
 * Uma passagem pelos treinos recolhe as sessões; o resto calcula-se sobre elas.
 *
 * @param estado treinos por início DESCENDENTE.
 */
class ProgressoExercicio(
    val exId: String,
    estado: Estado,
    catalogo: Catalogo,
    private val zona: ZoneId = ZoneId.systemDefault(),
) {
    /** O exercício (ou "Exercício removido"). */
    val exercicio: Exercicio = catalogo.ex(exId)

    private val tipo: TipoEx = exercicio.tipo

    /** `"{grupo} · {equipamento} · {tipo por extenso}"`. */
    val subtitulo: String = "${exercicio.grupo} · ${exercicio.equip} · ${TiposEx.nome(tipo)}"

    /** Exercício criado pelo utilizador (não da biblioteca). */
    val proprio: Boolean = !exercicio.base && estado.exercicios.any { it.id == exId }

    /** Mostra "Editar" e "Apagar": exercício próprio e não apagado. */
    val editavel: Boolean = proprio && !exercicio.apagado

    /**
     * Treinos com este exercício (mais recente primeiro) e as séries dele em cada um (todos os blocos, por ordem).
     */
    private val sessoes: List<Pair<Treino, List<Serie>>> = estado.treinos.mapNotNull { t ->
        var series: MutableList<Serie>? = null
        for (e in t.exercicios) if (e.exId == exId) {
            if (series == null) series = ArrayList()
            series.addAll(e.series)
        }
        series?.let { t to it }
    }

    /** false → mostrar só `"Ainda não fizeste este exercício."`. */
    val feito: Boolean get() = sessoes.isNotEmpty()

    /** Separadores do gráfico. */
    val metricas: List<MetricaEx> = MetricaEx.de(tipo)

    /**
     * A métrica a mostrar: a de [atual] se a sua chave for válida para o tipo, senão a primeira. Como na web, a escolha
     * guarda-se pela chave: "kg" passa de "Peso máximo" para "Carga extra" ao mudar para um exercício de peso corporal.
     */
    fun metrica(atual: MetricaEx?): MetricaEx = metricas.firstOrNull { it.chave == atual?.chave } ?: metricas.first()

    /** Mosaicos de recordes (só séries que não são aquecimento; a primeira a chegar a um valor estritamente maior ganha). */
    val recordes: List<MosaicoRecorde> = when (tipo) {
        TipoEx.KG -> listOf(
            melhorPor("Peso máximo", { it.kg ?: 0.0 }) { "${Num.fmtKg(it.kg)} kg × ${repsTexto(it)}" },
            melhorPor("1RM estimado", { Recordes.e1rm(it) }) { "${Num.fmtKg(Recordes.e1rm(it))} kg" },
            melhorPor("Melhor série", ::volKg) { "${Num.fmtKg(volKg(it))} kg" },
        )
        TipoEx.PC -> listOf(
            melhorPor("Mais repetições", { it.reps ?: 0.0 }) { TextoSerie.de(TipoEx.PC, it) },
            melhorPor("Mais carga extra", { (it.kg ?: 0.0) * 1000 + (it.reps ?: 0.0) }) {
                if ((it.kg ?: 0.0) != 0.0) TextoSerie.de(TipoEx.PC, it) else "sem carga"
            },
        )
        else -> listOf(melhorPor("Melhor marca", { Recordes.principal(tipo, it) }) { TextoSerie.de(tipo, it) })
    }

    /**
     * Pontos do gráfico da métrica [m], do treino mais antigo para o mais recente; pontos ≤ 0 ficam de fora.
     * O gráfico só aparece com ≥ 2 pontos (senão `"O gráfico aparece a partir do segundo treino com este exercício."`).
     */
    fun serie(m: MetricaEx): List<Ponto> {
        val out = ArrayList<Ponto>(sessoes.size)
        for (i in sessoes.indices.reversed()) {
            val (t, series) = sessoes[i]
            val y = m.valor(series.filter { it.tipo != TipoSerie.A })
            if (y > 0) out += Ponto(t.inicio, y)
        }
        return out
    }

    /** Desenho do gráfico (com o marcador de recorde) para a métrica [m]. */
    fun grafico(m: MetricaEx, largura: Float, altura: Float, densidade: Float = 1f): DesenhoGrafico? =
        Grafico.desenhar(serie(m), largura, altura, m.unidade, comRecorde = true, densidade = densidade, zona = zona)

    /** Secção "Histórico": mais recente primeiro; todas as séries (aquecimentos incluídos). */
    val historico: List<SessaoEx> by lazy {
        sessoes.map { (t, series) ->
            SessaoEx(t, Datas.fDataAno(t.inicio, zona), t.nome, series.joinToString(" · ") { TextoSerie.de(tipo, it) })
        }
    }

    private inline fun melhorPor(rotulo: String, f: (Serie) -> Double, txt: (Serie) -> String): MosaicoRecorde {
        var mv = 0.0
        var m: Serie? = null
        var q = 0L
        for ((t, series) in sessoes) for (s in series) {
            if (s.tipo == TipoSerie.A) continue
            val v = f(s)
            if (v > mv) { mv = v; m = s; q = t.inicio }
        }
        return if (m == null) MosaicoRecorde(rotulo, "—", null, null)
        else MosaicoRecorde(rotulo, txt(m), q, Datas.fDataAno(q, zona))
    }

    private fun repsTexto(s: Serie): String = NumeroJs.texto(s.reps ?: 0.0)
}

/** `vol('kg', s)` da web: kg × reps (vazios contam 0). */
internal fun volKg(s: Serie): Double = (s.kg ?: 0.0) * (s.reps ?: 0.0)
