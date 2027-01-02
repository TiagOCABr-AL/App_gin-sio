package pt.bigorna.app.ui.comp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.maiusculas

/** Espaço entre as caixas de dois exercícios (as de um superset colam-se). */
val ENTRE_CAIXAS = 20.dp

private val CONTORNO = 1.5.dp
private val CONTORNO_ATUAL = 2.5.dp
private val BARRA_SS = 5.dp

/**
 * O que muda no contorno da caixa de um exercício.
 *
 * @property ss índice do superset (0 = A) ou null: barra da cor dele à esquerda.
 * @property ligadoAnterior, [ligadoSeguinte] vizinhos no mesmo superset (as caixas colam-se).
 * @property atual é o exercício em que a pessoa vai: contorno na cor de destaque.
 */
@Immutable
data class Moldura(
    val ss: Int? = null,
    val ligadoAnterior: Boolean = false,
    val ligadoSeguinte: Boolean = false,
    val atual: Boolean = false,
) {
    /** Cor das linhas da caixa. */
    val cor: Color @Composable get() = if (atual) Bigorna.cores.acc else Bigorna.cores.neutro
}

/** Parte da caixa que um elemento desenha: numa `LazyColumn` a caixa reparte-se por vários itens. */
enum class Parte { Cima, Meio, Baixo, Toda }

/** Caixa de um exercício (`.ex`): fundo sup e contorno, desenhados por cima do conteúdo. */
@Composable
fun Modifier.caixaExercicio(m: Moldura, parte: Parte, fundo: Color = Bigorna.cores.sup): Modifier {
    val cor = m.cor
    val corSs = m.ss?.let { Bigorna.cores.superset(it) }
    return this.fillMaxWidth().background(fundo).drawWithContent {
        drawContent()
        val fino = CONTORNO.toPx()
        val e = if (m.atual) CONTORNO_ATUAL.toPx() else fino
        val l = size.width
        val a = size.height
        drawRect(cor, Offset(l - e, 0f), Size(e, a))
        if (parte == Parte.Cima || parte == Parte.Toda) drawRect(cor, Offset.Zero, Size(l, if (m.ligadoAnterior && !m.atual) fino else e))
        if ((parte == Parte.Baixo || parte == Parte.Toda) && (!m.ligadoSeguinte || m.atual)) drawRect(cor, Offset(0f, a - e), Size(l, e))
        if (corSs != null) drawRect(corSs, Offset.Zero, Size(BARRA_SS.toPx(), a)) else drawRect(cor, Offset.Zero, Size(e, a))
    }
}

/** Linha de 1,5 dp por dentro da caixa, em cima ou em baixo. */
fun Modifier.linhaCaixa(cor: Color, emBaixo: Boolean): Modifier = drawWithContent {
    drawContent()
    val e = CONTORNO.toPx()
    drawRect(cor, Offset(0f, if (emBaixo) size.height - e else 0f), Size(size.width, e))
}

/** Caixa de números do topo do treino (`.resumo-vivo`): fundo sup, contorno 1,5 dp linha. */
@Composable
fun Modifier.caixaResumo(): Modifier =
    this.fillMaxWidth().background(Bigorna.cores.sup, Canto).border(CONTORNO, Bigorna.cores.linha, Canto).padding(horizontal = 12.dp, vertical = 10.dp)

/**
 * Cabeçalho da caixa (`.ex-cab`): quadrado com o número (ou visto, se [completo]), "Superset A", nome, meta e, à
 * direita, o que vier em [fim].
 *
 * @param onNome toque no nome ([rotuloNome] para leitores de ecrã) ou null.
 */
@Composable
fun CabecaCaixa(
    numero: Int,
    nome: String,
    m: Moldura,
    modifier: Modifier = Modifier,
    meta: String = "",
    completo: Boolean = false,
    onNome: (() -> Unit)? = null,
    rotuloNome: String? = null,
    fim: @Composable RowScope.() -> Unit = {},
) {
    val c = Bigorna.cores
    Row(
        modifier
            .fillMaxWidth()
            .background(c.sup2)
            .linhaCaixa(m.cor, emBaixo = true)
            .padding(start = if (m.ss != null) 16.dp else 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .align(Alignment.Top)
                .size(36.dp)
                .background(if (m.atual) c.acc else c.bg, Canto)
                .border(CONTORNO, if (m.atual || completo) c.acc else c.neutro, Canto),
            contentAlignment = Alignment.Center,
        ) {
            val cor = if (m.atual) c.accInk else if (completo) c.acc else c.ink
            if (completo) {
                Icon(IconesBigorna.Visto, contentDescription = "Feito", tint = cor, modifier = Modifier.size(20.dp))
            } else {
                Text(
                    numero.toString().padStart(2, '0'),
                    style = Bigorna.letra.monoSerie.copy(fontSize = 15.sp),
                    color = cor,
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            if (m.ss != null) {
                Text(
                    "Superset ${letraSuperset(m.ss)}",
                    style = Bigorna.letra.monoEtiqueta,
                    color = c.superset(m.ss),
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            Text(
                maiusculas(nome),
                style = Bigorna.tipo.titleMedium,
                color = c.ink,
                modifier = Modifier
                    .semantics { heading() }
                    .then(if (onNome != null) Modifier.clickable(role = Role.Button, onClickLabel = rotuloNome, onClick = onNome) else Modifier),
            )
            if (meta.isNotEmpty()) {
                Text(meta, style = Bigorna.tipo.bodySmall.copy(lineHeight = 18.sp), color = c.sub, modifier = Modifier.padding(top = 3.dp))
            }
        }
        fim()
    }
}
