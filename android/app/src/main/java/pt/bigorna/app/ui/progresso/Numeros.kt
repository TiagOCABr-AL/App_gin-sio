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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import pt.bigorna.app.ui.tema.Bigorna

/** Um número de uma [LinhaNumeros]: [valor] grande, [rotulo] pequeno por baixo; [cor] substitui ink no valor. */
@Immutable
data class Numero(val valor: String, val rotulo: String, val cor: Color? = null)

/**
 * Fila de números (`.numeros`, spec 04 §4.5): itens com a mesma largura, separados por uma linha vertical de 1 dp,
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
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        numeros.forEachIndexed { i, n ->
            if (i > 0) Box(Modifier.fillMaxHeight().width(1.dp).background(c.linha))
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = if (i > 0) 12.dp else 0.dp, end = 8.dp)
                    .semantics(mergeDescendants = true) {},
            ) {
                Text(n.valor, style = estiloValor, color = n.cor ?: c.ink, maxLines = 2)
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
