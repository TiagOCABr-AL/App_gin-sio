package pt.bigorna.core.estatisticas

import java.time.ZoneId
import kotlin.math.log10
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op

/** Ponto de uma série temporal: [x] em ms, [y] no valor da métrica. */
data class Ponto(val x: Long, val y: Double)

/** Linha horizontal da grelha: [valor], posição [y] (px) e o texto do eixo (`fmtN(v, 1)`). */
data class LinhaGrelha(val valor: Double, val y: Float, val texto: String)

/**
 * Tudo o que o gráfico de linhas desenha, já em píxeis (a UI só desenha; ver spec §5.9).
 *
 * - [xs]/[ys]: posição de cada ponto (a linha liga-os por ordem; espessura 2,5 dp, junções redondas).
 * - Área: polígono pelos pontos e depois ([xs].last, [base]) → ([xs].first, [base]), azul com 8 % de opacidade.
 * - [grelha]: linhas de [grelhaX0] a [grelhaX1], com o texto alinhado à direita em [xTextoGrelha], 4 dp abaixo da linha
 *   (já somado em [LinhaGrelha.y] + [dyTextoGrelha]).
 * - [rotuloInicio] em ([grelhaX0], [yRotulosX]) alinhado à esquerda; [rotuloFim] em ([grelhaX1], [yRotulosX]) alinhado à direita.
 * - [marcadores]: desenhar círculos r 3 em cada ponto (só com ≤ 40 pontos).
 * - [recorde]: índice do ponto mais alto (o último em caso de empate), marcador vermelho r 5 ("Recorde"); null se não pedido.
 * - [textoUltimo] (negrito, com halo) alinhado à direita em ([xTextoUltimo], [yTextoUltimo]).
 */
class DesenhoGrafico(
    val largura: Float,
    val altura: Float,
    val y0: Double,
    val y1: Double,
    val passo: Double,
    val xs: FloatArray,
    val ys: FloatArray,
    val base: Float,
    val grelha: List<LinhaGrelha>,
    val grelhaX0: Float,
    val grelhaX1: Float,
    val xTextoGrelha: Float,
    val dyTextoGrelha: Float,
    val rotuloInicio: String,
    val rotuloFim: String,
    val yRotulosX: Float,
    val marcadores: Boolean,
    val recorde: Int?,
    val textoUltimo: String,
    val xTextoUltimo: Float,
    val yTextoUltimo: Float,
)

/** Escala vertical do gráfico: intervalo [y0, y1] e o passo da grelha. */
data class EscalaY(val y0: Double, val y1: Double, val passo: Double) {
    /** Valores das linhas da grelha: múltiplos do passo dentro do intervalo (soma acumulada, como na web). */
    fun valoresGrelha(): List<Double> = Nativo.op(Op.GRAFICO_GRELHA, { real(y0); real(y1); real(passo) }) { lista { real() } }
}

/**
 * Algoritmo do gráfico de linhas partilhado pelo progresso de um exercício e pelas medidas (`desenharLinha` da web).
 * Puro: devolve posições e textos; a UI desenha com Canvas.
 */
object Grafico {
    /** Máximo de pontos com marcador. */
    const val MAX_MARCADORES = 40

    /**
     * Intervalo vertical: [mín, máx] com margem `(máx−mín)×0,15` (ou `máx×0,1` se plano, ou 1), mínimo nunca abaixo de 0;
     * passo da grelha `r = (y1−y0)/4`, `e = 10^⌊log10 r⌋`, `n = r/e` → `(n<1,5?1 : n<3?2 : n<7?5 : 10) × e`.
     */
    fun escala(valores: List<Double>): EscalaY =
        Nativo.op(Op.GRAFICO_ESCALA, { lista(valores) { real(it) } }) { EscalaY(real(), real(), real()) }

    /**
     * Texto das datas nos extremos do eixo X, como o `Intl.DateTimeFormat('pt-PT')` atual (o mesmo CLDR de [Datas]):
     * se o intervalo passa de 300 dias `{month:'short', year}` → `"01/2026"`, senão `{day, month:'short'}` → `"5/01"`.
     */
    fun rotuloData(ms: Long, longo: Boolean, zona: ZoneId = ZoneId.systemDefault()): String =
        Nativo.op(Op.GRAFICO_ROTULO, { longo(ms); sim(longo); zona(zona) }) { texto() }

    /**
     * Calcula o desenho para uma área de [largura]×[altura] px. As margens e os desvios dos textos (em dp) são
     * multiplicados por [densidade]. Devolve null se não houver espaço ou houver menos de 2 pontos.
     * @param pontos por ordem cronológica.
     * @param unidade acrescentada ao texto do último ponto (`"{fmtN(y,1)} {unidade}"`).
     * @param comRecorde true no gráfico de um exercício (marca o ponto mais alto).
     */
    fun desenhar(
        pontos: List<Ponto>,
        largura: Float,
        altura: Float,
        unidade: String,
        comRecorde: Boolean,
        densidade: Float = 1f,
        zona: ZoneId = ZoneId.systemDefault(),
    ): DesenhoGrafico? = Nativo.op(
        Op.GRAFICO_DESENHAR,
        {
            lista(pontos) { longo(it.x); real(it.y) }
            real32(largura); real32(altura); texto(unidade); sim(comRecorde); real32(densidade); zona(zona)
        },
    ) {
        talvez {
            DesenhoGrafico(
                largura = largura,
                altura = altura,
                y0 = real(),
                y1 = real(),
                passo = real(),
                xs = reais32(),
                ys = reais32(),
                base = real32(),
                grelha = lista { LinhaGrelha(real(), real32(), texto()) },
                grelhaX0 = real32(),
                grelhaX1 = real32(),
                xTextoGrelha = real32(),
                dyTextoGrelha = real32(),
                rotuloInicio = texto(),
                rotuloFim = texto(),
                yRotulosX = real32(),
                marcadores = sim(),
                recorde = intOu(),
                textoUltimo = texto(),
                xTextoUltimo = real32(),
                yTextoUltimo = real32(),
            )
        }
    }
}
