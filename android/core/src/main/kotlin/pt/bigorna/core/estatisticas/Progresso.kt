package pt.bigorna.core.estatisticas

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.nativo.Alca
import pt.bigorna.core.nativo.Leitor
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import pt.bigorna.core.regras.Analise
import pt.bigorna.core.util.Datas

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
    catalogo: Catalogo,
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

    /** Os treinos por dia e os totais, do lado do Rust. */
    private val alca: Alca

    init {
        val r = Nativo.executar(Op.PROGRESSO_NOVO) { alca(analise.alca); longo(agora); zona(zona) }
        with(Leitor(r)) {
            alca = Alca(longo())
            int() // total
            esteMes = int()
            semanasSeguidas = int()
            horas = real()
            numeros = lista { Mosaico(texto(), texto()) }
            semana = ResumoSemana(
                inicio = longo(),
                desde = texto(),
                atual = estatSemana(),
                anterior = estatSemana(),
                mosaicos = lista { MosaicoComparado(texto(), texto(), texto(), sim()) },
                musculos = lista { texto() to int() },
            )
            semanas = lista { Semana12(longo(), texto(), int(), real(), real()) }
            musculos30 = lista { LinhaMusculo(texto(), int(), real32()) }
            topExercicios = lista { LinhaExercicio(texto(), texto(), texto(), int(), texto(), texto()) }
        }
    }

    private fun Leitor.estatSemana() = EstatSemana(int(), int(), real(), int(), longo(), lista { texto() to int() })

    /** Barras do gráfico das 12 semanas para a métrica escolhida. */
    fun barras(m: MetricaSemanas): List<Barra> {
        var i = 0
        return Nativo.op(Op.PROGRESSO_BARRAS, { alca(alca); byte(m.ordinal) }) {
            lista { Barra(valor = real(), altura = real32(), texto = texto(), rotulo = semanas[i++].rotulo, zero = sim()) }
        }
    }

    /**
     * Mês do calendário com deslocamento [desloc] em meses (0 = mês atual, -1 = anterior, …). O botão `›` só fica
     * ativo com [desloc] < 0 ([MesCalendario.podeAvancar]).
     */
    fun calendario(desloc: Int): MesCalendario = Nativo.op(Op.PROGRESSO_CALENDARIO, { alca(alca); int(desloc) }) {
        val ano = int()
        val mes = int()
        var d = 0
        MesCalendario(
            desloc = desloc,
            ano = ano,
            mes = mes,
            titulo = texto(),
            total = int(),
            totalTexto = texto(),
            vazios = int(),
            dias = lista { d++; DiaCalendario(d, LocalDate.of(ano, mes, d), int(), sim()) },
            podeAvancar = desloc < 0,
        )
    }

    /**
     * Treinos começados num dia (pela ordem do histórico, mais recente primeiro). Se for só um, abre-se o detalhe;
     * senão mostra-se o diálogo "Treinos deste dia" com [textoOpcaoDia].
     */
    fun treinosDoDia(data: LocalDate): List<Treino> =
        Nativo.op(Op.PROGRESSO_DIA, { alca(alca); longo(data.toEpochDay()) }) { lista { estado.treinos[int()] } }

    /** Opção do diálogo "Treinos deste dia": `"{HH:MM} · {nome}"`. */
    fun textoOpcaoDia(t: Treino): String = "${Datas.fHora(t.inicio, zona)} · ${t.nome}"

    /** Detalhe e progresso de um exercício. */
    fun exercicio(exId: String): ProgressoExercicio = ProgressoExercicio(exId, analise, zona)

    companion object {
        /** Nomes dos meses (minúsculas, pt-PT). */
        val MESES: List<String> = listOf(
            "janeiro", "fevereiro", "março", "abril", "maio", "junho",
            "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
        )

        /** Volume em toneladas a partir de 1000 kg: `"1,2 t"`, senão `"850 kg"`. */
        fun kgT(v: Double): String = Nativo.op(Op.PROGRESSO_KG_T, { real(v) }) { texto() }

        /** Texto por cima de uma barra semanal (valor ≠ 0). */
        fun textoBarra(m: MetricaSemanas, v: Double): String =
            Nativo.op(Op.PROGRESSO_TEXTO_BARRA, { byte(m.ordinal); real(v) }) { texto() }
    }
}
