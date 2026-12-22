package pt.bigorna.app.ui.comp

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.BigornaTema
import pt.bigorna.app.ui.tema.Duracoes
import pt.bigorna.core.modelo.TipoSerie

/** Desenha um círculo com contorno de 1,5 dp (tracejado se [tracejado]) e preenchimento opcional. */
private fun Modifier.circuloContorno(fundo: () -> Color, borda: () -> Color, tracejado: Boolean): Modifier =
    drawBehind {
        val e = 1.5.dp.toPx()
        val raio = (size.minDimension - e) / 2f
        val f = fundo()
        if (f.alpha > 0f) drawCircle(f, radius = size.minDimension / 2f)
        drawCircle(
            color = borda(),
            radius = raio,
            style = Stroke(
                width = e,
                pathEffect = if (tracejado) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())) else null,
            ),
        )
    }

/**
 * Círculo do número da série (32 dp) — spec 04-design §5.8.
 *
 * | estado | aspeto |
 * |---|---|
 * | normal por fazer | contorno neutro, texto ink ("1", "2"…) |
 * | aquecimento (A) por fazer | contorno **tracejado** neutro, texto "A" sub |
 * | falha (F) / drop (D) por fazer | contorno neutro, texto "F"/"D" sub |
 * | feita (qualquer tipo) | preenchido acc, texto accInk |
 *
 * Toque abre o menu do tipo de série; toque longo opcional.
 *
 * @param texto "1", "2"… para séries normais; "A", "F", "D" para as outras.
 * @param descricao a11y, ex.: "Série 2, Normal" (spec: `Série {n}, {tipo}`).
 * @param toque lado da área de toque (o círculo tem sempre 32 dp).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CirculoSerie(
    texto: String,
    tipo: TipoSerie,
    feita: Boolean,
    descricao: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    toque: Dp = 36.dp,
) {
    val c = Bigorna.cores
    val interacao = remember { MutableInteractionSource() }
    val premido by interacao.collectIsPressedAsState()
    val escala by animateFloatAsState(if (premido) 0.92f else 1f, tween(Duracoes.PREMIR), label = "escala")
    val fundo by animateColorAsState(if (feita) c.acc else Color.Transparent, tween(Duracoes.ESTADO), label = "fundo")
    val borda by animateColorAsState(if (feita) c.acc else c.neutro, tween(Duracoes.ESTADO), label = "borda")
    val corTexto by animateColorAsState(
        when {
            feita -> c.accInk
            tipo == TipoSerie.N -> c.ink
            else -> c.sub
        },
        tween(Duracoes.ESTADO), label = "texto",
    )
    Box(
        modifier
            .size(toque)
            .combinedClickable(
                interactionSource = interacao,
                indication = null,
                role = Role.Button,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .semantics { contentDescription = descricao },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(32.dp)
                .graphicsLayer { scaleX = escala; scaleY = escala }
                .circuloContorno({ fundo }, { borda }, tracejado = tipo == TipoSerie.A && !feita),
            contentAlignment = Alignment.Center,
        ) {
            Text(texto, style = Bigorna.letra.monoSerie, color = corTexto, maxLines = 1)
        }
    }
}

/**
 * Círculo de check da série (40 dp, numa área de 44): por fazer → contorno e visto neutros; feita →
 * preenchido acc com visto accInk. Escala 0,92 ao premir, cores 150 ms. Semântica de caixa de verificação.
 *
 * @param descricao a11y (spec: "Marcar série como feita").
 * @param onClick alterna o estado (o ecrã decide; também deve iniciar o descanso).
 */
@Composable
fun CirculoCheck(
    feita: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    descricao: String = "Marcar série como feita",
    ativo: Boolean = true,
) {
    val c = Bigorna.cores
    val interacao = remember { MutableInteractionSource() }
    val premido by interacao.collectIsPressedAsState()
    val escala by animateFloatAsState(if (premido) 0.92f else 1f, tween(Duracoes.PREMIR), label = "escala")
    val fundo by animateColorAsState(if (feita) c.acc else Color.Transparent, tween(Duracoes.ESTADO), label = "fundo")
    val borda by animateColorAsState(if (feita) c.acc else c.neutro, tween(Duracoes.ESTADO), label = "borda")
    val visto by animateColorAsState(if (feita) c.accInk else c.neutro, tween(Duracoes.ESTADO), label = "visto")
    Box(
        modifier
            .size(44.dp)
            .toggleable(
                value = feita,
                interactionSource = interacao,
                indication = null,
                enabled = ativo,
                role = Role.Checkbox,
                onValueChange = { onClick() },
            )
            .semantics { contentDescription = descricao },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .graphicsLayer { scaleX = escala; scaleY = escala }
                .circuloContorno({ fundo }, { borda }, tracejado = false),
            contentAlignment = Alignment.Center,
        ) {
            Icon(IconesBigorna.Visto, contentDescription = null, tint = visto, modifier = Modifier.size(18.dp))
        }
    }
}

/** Mini-círculo (26 dp, 12 sp) usado no menu de tipo de série para mostrar 1 / A / F / D. */
@Composable
fun CirculoMini(texto: String, tipo: TipoSerie, modifier: Modifier = Modifier) {
    val c = Bigorna.cores
    Box(
        modifier.size(26.dp).circuloContorno({ Color.Transparent }, { c.neutro }, tracejado = tipo == TipoSerie.A),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            texto, style = Bigorna.letra.monoEtiqueta,
            color = if (tipo == TipoSerie.N) c.ink else c.sub,
        )
    }
}

@Preview
@Composable
private fun PreCirculos() = BigornaTema(escuro = false) {
    Row(
        Modifier.background(Bigorna.cores.bg).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CirculoSerie("1", TipoSerie.N, feita = true, "Série 1, Normal", {})
        CirculoSerie("2", TipoSerie.N, feita = false, "Série 2, Normal", {})
        CirculoSerie("A", TipoSerie.A, feita = false, "Série 1, Aquecimento", {})
        CirculoSerie("F", TipoSerie.F, feita = false, "Série 3, Até à falha", {})
        CirculoCheck(feita = true, {})
        CirculoCheck(feita = false, {})
        CirculoMini("D", TipoSerie.D)
    }
}
