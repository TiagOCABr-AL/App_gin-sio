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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.BigornaTema
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.Circulo
import pt.bigorna.app.ui.tema.Cromo
import pt.bigorna.app.ui.tema.Duracoes

/** Etiqueta dourada "PR" (célula "Anterior" da série recorde): Mono 500 10/16, #1B1916 sobre ouro, 6 dp à esquerda. */
@Composable
fun EtiquetaPR(modifier: Modifier = Modifier) {
    Text(
        "PR",
        style = Bigorna.letra.monoChip,
        color = Cromo.sobreOuro,
        modifier = modifier
            .padding(start = 6.dp)
            .background(Bigorna.cores.ouro, Canto)
            .padding(horizontal = 4.dp),
    )
}

/** Ponto "vivo" de 8 dp na cor de destaque (EM CURSO, faixa do treino em curso). */
@Composable
fun PontoVivo(modifier: Modifier = Modifier, cor: Color = Bigorna.cores.acc) {
    Box(modifier.size(8.dp).background(cor, Circulo))
}

/** Letra do superset pelo índice (0 → "A"). */
fun letraSuperset(indice: Int): Char = 'A' + (indice.coerceAtLeast(0) % 26)

/**
 * Barra de superset (spec §5.9): 3 dp à esquerda na cor do superset [indice] (0 = A); null = sem barra.
 * O conteúdo deve ter 12 dp de recuo extra (a barra não ocupa espaço no layout).
 * Para obter só a cor: `Bigorna.cores.superset(indice)`; a letra: [letraSuperset].
 */
@Composable
fun Modifier.barraSuperset(indice: Int?): Modifier =
    if (indice == null) this else this.barraEsquerda(Bigorna.cores.superset(indice))

/**
 * Linha "01 · Superset A" por cima do nome do exercício (Mono 500 12): número em acc com 2 dígitos, "· " em sub,
 * "Superset A" na cor do superset.
 *
 * @param numero posição do exercício (1-based).
 * @param superset índice do superset (0 = A) ou null se não estiver em superset.
 */
@Composable
fun EtiquetaExercicio(numero: Int, superset: Int?, modifier: Modifier = Modifier) {
    val c = Bigorna.cores
    val texto = remember(numero, superset, c) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = c.acc)) { append(numero.toString().padStart(2, '0')) }
            if (superset != null) {
                withStyle(SpanStyle(color = c.sub)) { append(" · ") }
                withStyle(SpanStyle(color = c.superset(superset))) { append("Superset ${letraSuperset(superset)}") }
            }
        }
    }
    Text(texto, style = Bigorna.letra.monoEtiqueta, modifier = modifier)
}

/**
 * Chip tocável (filtros, escolhas rápidas): 32 dp, contorno linha, Plex Sans 14; [selecionado] → fundo accF,
 * contorno e texto acc.
 */
@Composable
fun Chip(texto: String, selecionado: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Bigorna.cores
    val interacao = remember { MutableInteractionSource() }
    val premido by interacao.collectIsPressedAsState()
    val fundo by animateColorAsState(
        when { selecionado -> c.accF; premido -> c.sup2; else -> c.sup }, tween(Duracoes.ESTADO), label = "fundo",
    )
    Box(
        modifier
            .heightIn(min = 32.dp)
            .clip(Canto)
            .background(fundo)
            .border(1.dp, if (selecionado) c.acc else c.linha, Canto)
            .clickable(interacao, indication = null, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(texto, style = Bigorna.tipo.labelMedium, color = if (selecionado) c.acc else c.ink, maxLines = 1)
    }
}

/**
 * Nota fixa de um exercício (`.nota-fixa`): botão largura total, fundo ouro 12 %, barra ouro 3 dp, pionés.
 * @param grande variante maior do detalhe do exercício (padding 12 × 14, 15 sp).
 * @param onClick editar a nota.
 */
@Composable
fun NotaFixa(texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, grande: Boolean = false) {
    val c = Bigorna.cores
    Row(
        modifier
            .fillMaxWidth()
            .clip(Canto)
            .background(c.notaFundo)
            .barraEsquerda(c.ouro)
            .clickable(role = Role.Button, onClickLabel = "Editar nota fixa", onClick = onClick)
            .padding(
                start = if (grande) 14.dp + 3.dp else 10.dp + 3.dp,
                end = if (grande) 14.dp else 10.dp,
                top = if (grande) 12.dp else 8.dp,
                bottom = if (grande) 12.dp else 8.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(IconesBigorna.Piones, contentDescription = null, tint = c.ouroT, modifier = Modifier.padding(top = 2.dp).size(16.dp))
        Text(
            texto,
            style = Bigorna.tipo.bodyMedium.copy(
                fontSize = if (grande) 15.sp else 14.sp,
                lineHeight = if (grande) 20.sp else 19.sp,
            ),
            color = c.ink,
        )
    }
}

/**
 * Caixa de sugestão (`.dica`): barra acc 3 dp, fundo accF, padding 12, 14 sp; [acoes] à direita (ex.:
 * [BotaoTexto] "Aplicar" + [BotaoIcone] "×" com descrição "Dispensar").
 */
@Composable
fun CaixaDica(texto: String, modifier: Modifier = Modifier, acoes: @Composable RowScope.() -> Unit = {}) {
    val c = Bigorna.cores
    Row(
        modifier
            .fillMaxWidth()
            .clip(Canto)
            .background(c.accF)
            .barraEsquerda(c.acc)
            .padding(start = 15.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            texto,
            style = Bigorna.tipo.bodyMedium.copy(lineHeight = 19.sp),
            color = c.ink,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
        acoes()
    }
}

@Preview(widthDp = 380)
@Composable
private fun PreEtiquetas() = BigornaTema(escuro = true) {
    Column(Modifier.background(Bigorna.cores.bg).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("24 kg × 9", style = Bigorna.letra.monoAnterior, color = Bigorna.cores.sub)
            EtiquetaPR()
        }
        EtiquetaExercicio(1, superset = 0)
        EtiquetaExercicio(3, superset = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Peito", true, {})
            Chip("Costas", false, {})
        }
        NotaFixa("Banco inclinado na posição 3. Cotovelos ligeiramente fletidos.", {})
        CaixaDica("Aquecimento sugerido: 18 kg × 8 · 25 kg × 5 · 30 kg × 3") { BotaoTexto("Adicionar", {}) }
    }
}
