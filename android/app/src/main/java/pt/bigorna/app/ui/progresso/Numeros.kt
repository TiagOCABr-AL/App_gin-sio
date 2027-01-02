package pt.bigorna.app.ui.progresso

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import pt.bigorna.app.ui.tema.Bigorna

/** Um número de uma [LinhaNumeros]: [valor] grande, [rotulo] pequeno por baixo; [cor] substitui ink no valor. */
@Immutable
data class Numero(val valor: String, val rotulo: String, val cor: Color? = null)

/** Peso de cada coluna e quanto a letra do valor tem de encolher (1 = nada). */
@Immutable
internal class Colunas(val pesos: List<Float>, val escala: Float)

/**
 * Reparte a largura por colunas de números. São iguais enquanto tudo cabe; com um número comprido ("1036,5") cada uma
 * leva o espaço de que precisa. Se nem assim couber, os valores com espaços ("1 h 25 min") passam a duas linhas e, em
 * último caso, a letra encolhe: nenhum algarismo fica cortado nem noutra linha.
 * @param inteiras largura de cada coluna em sp, com o valor numa só linha e sem os recuos.
 * @param minimas o mesmo, contando só a maior palavra do valor.
 * @param margens o que o ecrã perde dos lados, em dp.
 */
@Composable
internal fun colunas(inteiras: List<Float>, margens: Float, minimas: List<Float> = inteiras): Colunas {
    val letra = LocalDensity.current.fontScale
    val espaco = LocalConfiguration.current.screenWidthDp - margens
    for (larguras in listOf(inteiras, minimas).map { l -> l.map { it * letra + RECUOS } }) {
        if (larguras.all { it <= espaco / larguras.size }) return Colunas(larguras.map { 1f }, 1f)
        if (larguras.sum() <= espaco) return Colunas(larguras, 1f)
    }
    val larguras = minimas.map { it * letra + RECUOS }
    return Colunas(larguras, (espaco / larguras.sum()).coerceAtLeast(0.7f))
}

/** Recuos de uma coluna (12 + 8) e a linha que a separa da anterior, em dp. */
private const val RECUOS = 21f

private fun maiorPalavra(t: String) = t.split(' ').maxOf { it.length }

/**
 * Fila de números (`.numeros`, spec 04 §4.5): itens com a mesma largura (ver [colunas]), separados por uma linha vertical de 1 dp,
 * 12 dp de recuo (o primeiro sem linha nem recuo). Valor em Chakra 600 30 (ou [estiloValor]); rótulo 13 sp sub.
 * Cada item é lido como um só elemento pelos leitores de ecrã ("16 treinos no total").
 */
@Composable
fun LinhaNumeros(
    numeros: List<Numero>,
    modifier: Modifier = Modifier,
    estiloValor: TextStyle = Bigorna.tipo.displaySmall,
) {
    val c = Bigorna.cores
    val algarismo = estiloValor.fontSize.value * 0.64f
    val col = colunas(
        inteiras = numeros.map { maxOf(it.valor.length * algarismo, maiorPalavra(it.rotulo) * 6.8f) },
        minimas = numeros.map { maxOf(maiorPalavra(it.valor) * algarismo, maiorPalavra(it.rotulo) * 6.8f) },
        margens = 32f,
    )
    val estilo = estiloValor.copy(fontSize = estiloValor.fontSize * col.escala)
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        numeros.forEachIndexed { i, n ->
            if (i > 0) Box(Modifier.fillMaxHeight().width(1.dp).background(c.linha))
            Column(
                Modifier
                    .weight(col.pesos[i])
                    .padding(start = if (i > 0) 12.dp else 0.dp, end = 8.dp)
                    .semantics(mergeDescendants = true) {},
            ) {
                Text(n.valor, style = estilo, color = n.cor ?: c.ink, maxLines = 2)
                Text(
                    n.rotulo,
                    style = Bigorna.tipo.bodySmall,
                    color = c.sub,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
