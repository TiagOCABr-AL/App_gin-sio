package pt.bigorna.core.estatisticas

import pt.bigorna.core.util.Num
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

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
    fun valoresGrelha(): List<Double> {
        val out = ArrayList<Double>()
        if (!(passo > 0) || !passo.isFinite()) return out
        var v = ceil(y0 / passo) * passo
        while (v <= y1 && out.size < 1000) { out += v; v += passo }
        return out
    }
}

/**
 * Algoritmo do gráfico de linhas partilhado pelo progresso de um exercício e pelas medidas (`desenharLinha` da web).
 * Puro: devolve posições e textos; a UI desenha com Canvas.
 */
object Grafico {
    /** Margens em dp: esquerda, direita, cima, baixo. */
    const val MARGEM_ESQ = 48f
    const val MARGEM_DIR = 18f
    const val MARGEM_CIMA = 18f
    const val MARGEM_BAIXO = 30f

    /** Máximo de pontos com marcador. */
    const val MAX_MARCADORES = 40

    private const val DIA_MS = 86_400_000L

    /**
     * Intervalo vertical: [mín, máx] com margem `(máx−mín)×0,15` (ou `máx×0,1` se plano, ou 1), mínimo nunca abaixo de 0;
     * passo da grelha `r = (y1−y0)/4`, `e = 10^⌊log10 r⌋`, `n = r/e` → `(n<1,5?1 : n<3?2 : n<7?5 : 10) × e`.
     */
    fun escala(valores: List<Double>): EscalaY {
        var y0 = valores.min()
        var y1 = valores.max()
        val pad = ((y1 - y0) * .15).ouSe { y1 * .1 }.ouSe { 1.0 }
        y0 = max(0.0, y0 - pad)
        y1 += pad
        val r = (y1 - y0) / 4
        val e = 10.0.pow(floor(log10(r)))
        val n = r / e
        val passo = (if (n < 1.5) 1.0 else if (n < 3) 2.0 else if (n < 7) 5.0 else 10.0) * e
        return EscalaY(y0, y1, passo)
    }

    /**
     * Texto das datas nos extremos do eixo X, como o `Intl.DateTimeFormat('pt-PT')` atual (o mesmo CLDR de [Datas]):
     * se o intervalo passa de 300 dias `{month:'short', year}` → `"01/2026"`, senão `{day, month:'short'}` → `"5/01"`.
     */
    fun rotuloData(ms: Long, longo: Boolean, zona: ZoneId = ZoneId.systemDefault()): String {
        val d = LocalDate.ofInstant(Instant.ofEpochMilli(ms), zona)
        val mes = if (d.monthValue < 10) "0${d.monthValue}" else d.monthValue.toString()
        return if (longo) "$mes/${d.year}" else "${d.dayOfMonth}/$mes"
    }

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
    ): DesenhoGrafico? {
        if (largura <= 0f || pontos.size < 2) return null
        val ml = MARGEM_ESQ * densidade
        val mr = MARGEM_DIR * densidade
        val mt = MARGEM_CIMA * densidade
        val mb = MARGEM_BAIXO * densidade
        val esc = escala(pontos.map { it.y })
        val (y0, y1, passo) = esc
        val x0 = pontos.first().x
        val x1 = pontos.last().x
        val dx = (x1 - x0).toDouble().ouSe { 1.0 }
        val w = largura.toDouble()
        val h = altura.toDouble()
        fun px(v: Long): Float = (ml + (w - ml - mr) * (v - x0) / dx).toFloat()
        fun py(v: Double): Float = (mt + (h - mt - mb) * (1 - (v - y0) / (y1 - y0))).toFloat()

        val xs = FloatArray(pontos.size) { px(pontos[it].x) }
        val ys = FloatArray(pontos.size) { py(pontos[it].y) }
        val grelha = esc.valoresGrelha().map { LinhaGrelha(it, py(it), Num.fmtN(it, 1)) }
        val longo = x1 - x0 > 300 * DIA_MS
        var topo = 0
        for (i in 1 until pontos.size) if (pontos[i].y >= pontos[topo].y) topo = i
        val u = pontos.last()
        return DesenhoGrafico(
            largura = largura,
            altura = altura,
            y0 = y0,
            y1 = y1,
            passo = passo,
            xs = xs,
            ys = ys,
            base = (h - mb).toFloat(),
            grelha = grelha,
            grelhaX0 = ml,
            grelhaX1 = (w - mr).toFloat(),
            xTextoGrelha = ml - 8 * densidade,
            dyTextoGrelha = 4 * densidade,
            rotuloInicio = rotuloData(x0, longo, zona),
            rotuloFim = rotuloData(x1, longo, zona),
            yRotulosX = (h - 8 * densidade).toFloat(),
            marcadores = pontos.size <= MAX_MARCADORES,
            recorde = if (comRecorde) topo else null,
            textoUltimo = "${Num.fmtN(u.y, 1)} $unidade",
            xTextoUltimo = xs.last() - 8 * densidade,
            yTextoUltimo = ys.last() - 10 * densidade,
        )
    }

    /** `a || b` do JavaScript para números: 0 e NaN contam como falso. */
    private inline fun Double.ouSe(b: () -> Double): Double = if (this == 0.0 || isNaN()) b() else this
}
