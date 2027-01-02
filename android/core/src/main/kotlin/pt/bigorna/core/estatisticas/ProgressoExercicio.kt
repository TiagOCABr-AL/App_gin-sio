package pt.bigorna.core.estatisticas

import java.time.ZoneId
import kotlin.math.min
import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.nativo.Alca
import pt.bigorna.core.nativo.Leitor
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import pt.bigorna.core.regras.Analise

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
    fun valor(series: List<Serie>): Double = Nativo.op(Op.EXERCICIO_VALOR, { byte(ordinal); series(series) }) { real() }

    companion object {
        /** Separadores do gráfico por tipo de exercício (o primeiro é o predefinido). */
        fun de(tipo: TipoEx): List<MetricaEx> = when (tipo) {
            TipoEx.KG -> listOf(PESO_MAX, RM, VOLUME)
            TipoEx.PC -> listOf(REPS_MAX, REPS_TOTAL, CARGA_EXTRA)
            TipoEx.REPS -> listOf(REPS_MAX, REPS_TOTAL)
            TipoEx.TEMPO -> listOf(TEMPO_MAX)
            TipoEx.DIST -> listOf(DISTANCIA, RITMO)
        }
    }
}

/** Mosaico de recorde: [texto] (ou "—"), [rotulo] e a data do treino ([dataTexto] = `fDataAno`), null se não houver. */
data class MosaicoRecorde(val rotulo: String, val texto: String, val data: Long?, val dataTexto: String?)

/** Cartão do histórico de um exercício: `**{dataTexto}** · {nome}` e as séries em [series] (`textoSerie` juntos por " · "). */
data class SessaoEx(val treino: Treino, val dataTexto: String, val nome: String, val series: String)

/**
 * Detalhe e progresso de um exercício (spec §5.8). Construir com [Progresso.exercicio] ou diretamente.
 * As sessões vêm dos índices da [Analise]; o resto calcula-se sobre elas.
 */
class ProgressoExercicio internal constructor(val exId: String, private val analise: Analise, private val zona: ZoneId) {

    /** @param estado treinos por início DESCENDENTE. */
    constructor(exId: String, estado: Estado, catalogo: Catalogo, zona: ZoneId = ZoneId.systemDefault()) :
        this(exId, Analise(estado, catalogo), zona)

    /** O exercício (ou "Exercício removido"). */
    val exercicio: Exercicio = analise.ex(exId)

    private val tipo: TipoEx = exercicio.tipo

    /** `"{grupo} · {equipamento} · {tipo por extenso}"`. */
    val subtitulo: String

    /** Exercício criado pelo utilizador (não da biblioteca). */
    val proprio: Boolean = !exercicio.base && analise.estado.exercicios.any { it.id == exId }

    /** Mostra "Editar" e "Apagar": exercício próprio e não apagado. */
    val editavel: Boolean = proprio && !exercicio.apagado

    /** As sessões deste exercício, do lado do Rust. */
    private val alca: Alca

    /** false → mostrar só `"Ainda não fizeste este exercício."`. */
    val feito: Boolean

    /** Separadores do gráfico. */
    val metricas: List<MetricaEx> = MetricaEx.de(tipo)

    /**
     * A métrica a mostrar: a de [atual] se a sua chave for válida para o tipo, senão a primeira. Como na web, a escolha
     * guarda-se pela chave: "kg" passa de "Peso máximo" para "Carga extra" ao mudar para um exercício de peso corporal.
     */
    fun metrica(atual: MetricaEx?): MetricaEx = metricas.firstOrNull { it.chave == atual?.chave } ?: metricas.first()

    /** Mosaicos de recordes (só séries que não são aquecimento; a primeira a chegar a um valor estritamente maior ganha). */
    val recordes: List<MosaicoRecorde>

    init {
        val r = Nativo.executar(Op.EXERCICIO_NOVO) { texto(exId); alca(analise.alca); zona(zona) }
        with(Leitor(r)) {
            alca = Alca(longo())
            subtitulo = texto()
            feito = !sim()
            recordes = lista { MosaicoRecorde(texto(), texto(), longoOu(), textoOu()) }
        }
    }

    /**
     * Pontos do gráfico da métrica [m], do treino mais antigo para o mais recente; pontos ≤ 0 ficam de fora.
     * O gráfico só aparece com ≥ 2 pontos (senão `"O gráfico aparece a partir do segundo treino com este exercício."`).
     */
    fun serie(m: MetricaEx): List<Ponto> =
        Nativo.op(Op.EXERCICIO_SERIE, { alca(alca); byte(m.ordinal) }) { lista { Ponto(longo(), real()) } }

    /** Desenho do gráfico (com o marcador de recorde) para a métrica [m]. */
    fun grafico(m: MetricaEx, largura: Float, altura: Float, densidade: Float = 1f): DesenhoGrafico? =
        Grafico.desenhar(serie(m), largura, altura, m.unidade, comRecorde = true, densidade = densidade, zona = zona)

    /** Secção "Histórico": mais recente primeiro; todas as séries (aquecimentos incluídos). */
    val historico: List<SessaoEx> by lazy {
        Nativo.op(Op.EXERCICIO_HISTORICO, { alca(alca) }) {
            lista { analise.estado.treinos[int()].let { SessaoEx(it, texto(), it.nome, texto()) } }
        }
    }
}
