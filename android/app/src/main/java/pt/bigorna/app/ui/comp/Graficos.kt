package pt.bigorna.app.ui.comp

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.BigornaTema
import pt.bigorna.core.util.Num
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/**
 * Ponto de um [GraficoLinhas].
 * @param x posição no eixo X (ex.: dias ou ms desde a época — o eixo é linear).
 * @param y valor.
 * @param rotulo texto do eixo X para este ponto (só o 1.º e o último são mostrados), ex.: "5 jan." ou "jan. 2026".
 */
@Immutable
data class PontoGrafico(val x: Float, val y: Float, val rotulo: String)

/** Formatação por defeito dos valores dos gráficos: `fmtN(v, 1)` (vírgula decimal pt-PT). */
fun formatarValorGrafico(v: Float): String = Num.fmtN(v.toDouble(), 1)

/**
 * Gráfico de linhas (spec 03 §5.9), partilhado pelo progresso por exercício e pelas medidas. Recebe os dados
 * já calculados (ordem crescente de x); não faz cálculos de negócio.
 *
 * - Margens 48 / 18 / 18 / 30 dp; eixo Y com folga de 15 % (ou 10 % se plano), limite inferior ≥ 0, grelha com
 *   passos "redondos" (1/2/5/10 × 10ⁿ) e rótulos `fmtN(v,1)`.
 * - Área por baixo em acc a 8 %, linha acc 2,5 dp com junções redondas, pontos (r 3) se ≤ 40 pontos.
 * - [marcarRecorde]: ponto dourado (r 5) no valor mais alto (o último em caso de empate).
 * - Rótulo do último ponto "{valor} {unidade}" em negrito com halo; rótulos X só no 1.º e no último.
 *
 * Com menos de 2 pontos não desenha nada (o ecrã mostra a mensagem própria).
 *
 * @param descricao descrição acessível (spec: "Evolução").
 */
@Composable
fun GraficoLinhas(
    pontos: List<PontoGrafico>,
    modifier: Modifier = Modifier,
    unidade: String = "",
    marcarRecorde: Boolean = false,
    altura: Dp = 260.dp,
    formatar: (Float) -> String = ::formatarValorGrafico,
    descricao: String = "Evolução",
) {
    val c = Bigorna.cores
    val medidor = rememberTextMeasurer()
    val estiloEixo = Bigorna.letra.monoGrafico.copy(color = c.sub)
    val estiloUltimo = Bigorna.letra.monoCabecalho.copy(color = c.ink, fontWeight = FontWeight.Medium)
    Box(
        modifier
            .fillMaxWidth()
            .height(altura)
            .semantics { contentDescription = descricao }
            .drawWithCache {
                val esq = 48.dp.toPx(); val dir = 18.dp.toPx(); val cima = 18.dp.toPx(); val baixo = 30.dp.toPx()
                val w = size.width - esq - dir
                val h = size.height - cima - baixo
                if (pontos.size < 2 || w <= 0f || h <= 0f) return@drawWithCache onDrawBehind { }

                val ys = pontos.map { it.y }
                val mn = ys.min(); val mx = ys.max()
                val folga = when {
                    mx > mn -> (mx - mn) * 0.15f
                    mx != 0f -> kotlin.math.abs(mx) * 0.1f
                    else -> 1f
                }
                val y0 = max(0f, mn - folga)
                val y1 = mx + folga
                val x0 = pontos.first().x; val x1 = pontos.last().x
                fun px(x: Float) = if (x1 == x0) esq + w / 2f else esq + (x - x0) / (x1 - x0) * w
                fun py(y: Float) = cima + h - (y - y0) / (y1 - y0) * h

                // Passo da grelha.
                val r = (y1 - y0) / 4f
                val e = 10.0.pow(floor(log10(r.toDouble()))).toFloat()
                val n = r / e
                val passo = (if (n < 1.5f) 1f else if (n < 3f) 2f else if (n < 7f) 5f else 10f) * e
                val linhasGrelha = buildList {
                    var v = ceil(y0 / passo) * passo
                    while (v <= y1 + passo * 1e-3f && size < 20) { add(v); v += passo }
                }
                val rotulosY = linhasGrelha.map { medidor.measure(formatar(it), estiloEixo) }

                val coords = pontos.map { Offset(px(it.x), py(it.y)) }
                val linha = Path().apply {
                    moveTo(coords[0].x, coords[0].y)
                    for (i in 1 until coords.size) lineTo(coords[i].x, coords[i].y)
                }
                val area = Path().apply {
                    addPath(linha)
                    lineTo(coords.last().x, cima + h)
                    lineTo(coords.first().x, cima + h)
                    close()
                }
                val iRecorde = if (marcarRecorde) ys.indices.maxWith(compareBy<Int> { ys[it] }.thenBy { it }) else -1
                val rotuloIni = medidor.measure(pontos.first().rotulo, estiloEixo)
                val rotuloFim = medidor.measure(pontos.last().rotulo, estiloEixo)
                val ultimoTexto = listOf(formatar(pontos.last().y), unidade).filter { it.isNotEmpty() }.joinToString(" ")
                val halo = medidor.measure(
                    ultimoTexto,
                    estiloUltimo.copy(color = c.sup, drawStyle = Stroke(width = 3.dp.toPx(), join = StrokeJoin.Round)),
                )
                // Fill explícito: o medidor reaproveita o texto do halo e, sem isto, as letras também saíam a traço grosso.
                val ultimo = medidor.measure(ultimoTexto, estiloUltimo.copy(drawStyle = Fill))
                val traco = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val raio = 3.dp.toPx()
                val raioRec = 5.dp.toPx()
                val linhaGrelha = 1.dp.toPx()

                onDrawBehind {
                    linhasGrelha.forEachIndexed { i, v ->
                        val y = py(v)
                        drawLine(c.linha, Offset(esq, y), Offset(esq + w, y), strokeWidth = linhaGrelha)
                        val t = rotulosY[i]
                        drawText(t, topLeft = Offset(esq - 6.dp.toPx() - t.size.width, y - t.size.height / 2f))
                    }
                    drawPath(area, c.acc.copy(alpha = 0.08f))
                    drawPath(linha, c.acc, style = traco)
                    if (coords.size <= 40) coords.forEach { drawCircle(c.acc, raio, it) }
                    if (iRecorde >= 0) {
                        drawCircle(c.sup, raioRec + 1.5.dp.toPx(), coords[iRecorde])
                        drawCircle(c.ouro, raioRec, coords[iRecorde])
                    }
                    // Rótulos do eixo X (1.º à esquerda, último à direita).
                    val yx = cima + h + 8.dp.toPx()
                    drawText(rotuloIni, topLeft = Offset((coords.first().x - 4.dp.toPx()).coerceAtLeast(0f), yx))
                    drawText(
                        rotuloFim,
                        topLeft = Offset((coords.last().x - rotuloFim.size.width + 4.dp.toPx()).coerceAtMost(size.width - rotuloFim.size.width), yx),
                    )
                    // Valor do último ponto, por cima dele, sem sair do gráfico.
                    val p = coords.last()
                    val tx = (p.x - ultimo.size.width / 2f).coerceIn(0f, size.width - ultimo.size.width)
                    val ty = (p.y - ultimo.size.height - 8.dp.toPx()).coerceAtLeast(0f)
                    drawText(halo, topLeft = Offset(tx, ty))
                    drawText(ultimo, topLeft = Offset(tx, ty))
                }
            },
    )
}

/**
 * Barra de um [GraficoBarras].
 * @param valor valor (≥ 0).
 * @param rotuloCima texto por cima da barra ("" para 0), ex.: "3", "6,6 t".
 * @param rotuloBaixo texto por baixo, ex.: "5/1".
 * @param destaque barra em acc (semana atual); as outras são neutras e as de valor 0 ficam sup2 com 2 dp.
 */
@Immutable
data class BarraGrafico(val valor: Float, val rotuloCima: String, val rotuloBaixo: String, val destaque: Boolean = false)

/**
 * Gráfico de barras verticais (spec 03 §5.5 "Últimas 12 semanas"): colunas iguais, barras até 28 dp de largura,
 * cantos 2, altura = max(2 %, valor / máx × 78 %) da área; rótulos Mono 10 sub por cima e por baixo (os de
 * baixo são saltados alternadamente se não couberem).
 *
 * @param altura altura da área das barras (160 dp); os rótulos de baixo acrescentam ≈ 20 dp.
 */
@Composable
fun GraficoBarras(
    barras: List<BarraGrafico>,
    modifier: Modifier = Modifier,
    altura: Dp = 160.dp,
    descricao: String? = null,
) {
    val c = Bigorna.cores
    val medidor = rememberTextMeasurer()
    val estilo: TextStyle = Bigorna.letra.monoGrafico.copy(color = c.sub)
    Box(
        modifier
            .fillMaxWidth()
            .height(altura + 20.dp)
            .then(if (descricao != null) Modifier.semantics { contentDescription = descricao } else Modifier)
            .drawWithCache {
                val n = barras.size
                if (n == 0) return@drawWithCache onDrawBehind { }
                val areaH = altura.toPx()
                val colW = size.width / n
                val barW = minOf(28.dp.toPx(), colW * 0.72f)
                val maximo = max(barras.maxOf { it.valor }, 1f)
                val cimas = barras.map { if (it.rotuloCima.isEmpty()) null else medidor.measure(it.rotuloCima, estilo) }
                val baixos = barras.map { medidor.measure(it.rotuloBaixo, estilo) }
                val largMax = baixos.maxOf { it.size.width }.toFloat()
                val salto = max(1, ceil((largMax + 4.dp.toPx()) / colW).toInt())
                val canto = CornerRadius(2.dp.toPx())
                val min2 = 2.dp.toPx()
                onDrawBehind {
                    barras.forEachIndexed { i, b ->
                        val cx = colW * i + colW / 2f
                        val zero = b.valor <= 0f
                        val bh = if (zero) min2 else max(areaH * 0.02f, areaH * (b.valor / maximo) * 0.78f)
                        val cor = when { zero -> c.sup2; b.destaque -> c.acc; else -> c.neutro }
                        drawRoundRect(cor, Offset(cx - barW / 2f, areaH - bh), Size(barW, bh), canto)
                        cimas[i]?.let { t ->
                            drawText(t, topLeft = Offset(cx - t.size.width / 2f, areaH - bh - t.size.height - 4.dp.toPx()))
                        }
                        // Rótulos de baixo: sempre o último; os outros de [salto] em [salto] a contar do fim.
                        if ((n - 1 - i) % salto == 0) {
                            val t = baixos[i]
                            drawText(
                                t,
                                topLeft = Offset(
                                    (cx - t.size.width / 2f).coerceIn(0f, size.width - t.size.width),
                                    areaH + 6.dp.toPx(),
                                ),
                            )
                        }
                    }
                }
            },
    )
}

/**
 * Barra horizontal fina de proporção ("Séries por músculo"): 4 dp, neutro sobre transparente, largura =
 * [fracao] (0..1) da linha.
 */
@Composable
fun BarraProporcao(fracao: Float, modifier: Modifier = Modifier, cor: androidx.compose.ui.graphics.Color = Bigorna.cores.neutro) {
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .drawWithCache {
                val r = CornerRadius(2.dp.toPx())
                onDrawBehind {
                    drawRoundRect(cor, size = Size(size.width * fracao.coerceIn(0f, 1f), size.height), cornerRadius = r)
                }
            },
    )
}

@Preview(widthDp = 360)
@Composable
private fun PreGraficos() = BigornaTema(escuro = true) {
    Column(Modifier.background(Bigorna.cores.sup).padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        GraficoLinhas(
            pontos = listOf(20f, 22f, 22f, 24f, 23f, 26f).mapIndexed { i, v -> PontoGrafico(i * 7f, v, "${1 + i * 7} out.") },
            unidade = "kg",
            marcarRecorde = true,
        )
        GraficoBarras(
            barras = (0 until 12).map { i ->
                val v = listOf(0, 2, 3, 1, 0, 4, 3, 2, 3, 3, 4, 1)[i].toFloat()
                BarraGrafico(v, if (v > 0) v.toInt().toString() else "", "${6 + i}/10", destaque = i == 11)
            },
        )
        BarraProporcao(0.6f)
    }
}
