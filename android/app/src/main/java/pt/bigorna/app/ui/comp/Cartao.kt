package pt.bigorna.app.ui.comp

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.BigornaTema
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.Duracoes

/**
 * Barra vertical à esquerda (superset 3 dp, nota fixa 3 dp ouro, banner de recorde 4 dp). Desenhada por
 * trás do conteúdo, sem mudar o layout: acrescentar o recuo do conteúdo à parte (12 dp nos supersets).
 */
fun Modifier.barraEsquerda(cor: Color?, largura: Dp = 3.dp): Modifier =
    if (cor == null) this else this.drawBehind {
        drawRect(cor, topLeft = Offset.Zero, size = Size(largura.toPx(), size.height))
    }

/**
 * Cartão (`.cartao`): fundo sup, contorno 1 dp linha, cantos 2 dp, padding 20, sem sombra.
 *
 * @param onClick torna o cartão tocável: o contorno passa a neutro enquanto premido.
 * @param barra cor da barra de 3 dp à esquerda (superset, aviso dourado) ou null.
 * @param padding padding interior (20 por defeito).
 * @param borda cor do contorno (linha por defeito).
 */
@Composable
fun Cartao(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    barra: Color? = null,
    padding: PaddingValues = PaddingValues(20.dp),
    descricaoClique: String? = null,
    borda: Color? = null,
    conteudo: @Composable ColumnScope.() -> Unit,
) {
    val c = Bigorna.cores
    val interacao = remember { MutableInteractionSource() }
    val premido by interacao.collectIsPressedAsState()
    val corBorda by animateColorAsState(
        if (premido && onClick != null) c.neutro else borda ?: c.linha, tween(Duracoes.ESTADO), label = "borda",
    )
    Column(
        modifier
            .fillMaxWidth()
            .clip(Canto)
            .background(c.sup)
            .border(1.dp, corBorda, Canto)
            .barraEsquerda(barra)
            .then(
                if (onClick != null) Modifier.clickable(
                    interacao, indication = null, onClickLabel = descricaoClique, role = Role.Button, onClick = onClick,
                ) else Modifier,
            )
            .padding(padding),
        content = conteudo,
    )
}

/**
 * Cartão de navegação com chevron "›" à direita (ex.: "62,5 kg / peso a 7/12/2026 · ver medidas").
 * @param titulo linha principal (Plex Sans 600 17), [meta] por baixo (14 sub).
 */
@Composable
fun CartaoNavegacao(
    titulo: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    meta: String? = null,
) {
    Cartao(modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(titulo, style = Bigorna.tipo.titleSmall, color = Bigorna.cores.ink)
                if (meta != null) {
                    Text(meta, style = Bigorna.tipo.bodyMedium, color = Bigorna.cores.sub, modifier = Modifier.padding(top = 4.dp))
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                tint = Bigorna.cores.sub, modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Contentor de lista (`.lista-rot`): um só cartão com as linhas separadas por 1 dp linha. Colocar
 * [LinhaLista] (ou linhas próprias) lá dentro; usar [Divisoria] entre elas.
 *
 * Para listas longas preferir `LazyColumn` com linhas que desenham o próprio contorno.
 */
@Composable
fun ListaCartao(modifier: Modifier = Modifier, conteudo: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(Canto)
            .background(Bigorna.cores.sup)
            .border(1.dp, Bigorna.cores.linha, Canto),
        content = conteudo,
    )
}

/** Linha fina horizontal de 1 dp na cor `linha`. */
@Composable
fun Divisoria(modifier: Modifier = Modifier, cor: Color = Bigorna.cores.linha) =
    HorizontalDivider(modifier, thickness = 1.dp, color = cor)

/**
 * Linha de lista genérica: [inicio] opcional (ex.: quadrado `.bolinha`, pega de arrastar), título + meta,
 * [fim] opcional (••• ou chevron). Fundo accF quando [selecionada]; sup2 enquanto premida.
 *
 * @param titulo Plex Sans 600 17 (estilo `titleSmall`), uma linha com reticências se [umaLinha].
 * @param meta linha secundária 14 sp sub, uma linha com reticências.
 */
@Composable
fun LinhaLista(
    titulo: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    onClick: (() -> Unit)? = null,
    selecionada: Boolean = false,
    umaLinha: Boolean = false,
    padding: PaddingValues = PaddingValues(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
    inicio: (@Composable () -> Unit)? = null,
    fim: (@Composable RowScope.() -> Unit)? = null,
    abaixo: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = Bigorna.cores
    val interacao = remember { MutableInteractionSource() }
    val premido by interacao.collectIsPressedAsState()
    val fundo by animateColorAsState(
        when {
            selecionada -> c.accF
            premido && onClick != null -> c.sup2
            else -> Color.Transparent
        },
        tween(Duracoes.ESTADO), label = "fundo",
    )
    Column(
        modifier
            .fillMaxWidth()
            .background(fundo)
            .then(
                if (onClick != null) Modifier.clickable(interacao, indication = null, role = Role.Button, onClick = onClick)
                else Modifier,
            )
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            inicio?.invoke()
            Column(Modifier.weight(1f)) {
                Text(
                    titulo, style = Bigorna.tipo.titleSmall, color = c.ink,
                    maxLines = if (umaLinha) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
                )
                if (meta != null) {
                    Text(
                        meta, style = Bigorna.tipo.bodyMedium, color = c.sub, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            fim?.invoke(this)
        }
        abaixo?.invoke(this)
    }
}

/**
 * Quadrado `.bolinha` (36 dp, cantos 2, fundo sup2, Mono 14 sub) usado no seletor de exercícios e em
 * "Por exercício". [selecionada] → fundo acc / texto accInk.
 */
@Composable
fun Bolinha(texto: String, modifier: Modifier = Modifier, selecionada: Boolean = false) {
    val c = Bigorna.cores
    Box(
        modifier.size(36.dp).background(if (selecionada) c.acc else c.sup2, Canto),
        contentAlignment = Alignment.Center,
    ) {
        Text(texto, style = Bigorna.letra.monoSerie, color = if (selecionada) c.accInk else c.sub, maxLines = 1)
    }
}

@Preview(widthDp = 380)
@Composable
private fun PreCartoes() = BigornaTema(escuro = false) {
    Column(Modifier.background(Bigorna.cores.bg).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CartaoNavegacao("62,5 kg", {}, meta = "peso a 7/12/2026 · ver medidas")
        ListaCartao {
            LinhaLista(
                "Treino 1- Peito/Biceps/Ombros", meta = "6 exercícios · Peito, Ombros, Bíceps",
                fim = { BotaoMais({}, "Opções da rotina") },
                abaixo = { BotaoComecar("Começar", {}) },
            )
            Divisoria()
            LinhaLista("Peito teste", meta = "2 exercícios · Peito, Costas", inicio = { Bolinha("Pe") }, selecionada = true)
        }
        Cartao(barra = Bigorna.cores.superset(0)) {
            Text("Cartão com barra de superset", style = Bigorna.tipo.bodyLarge)
        }
        Box(Modifier.heightIn(min = 1.dp))
    }
}
