package pt.bigorna.app.ui.comp

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.BigornaTema
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.Circulo
import pt.bigorna.app.ui.tema.Cromo
import pt.bigorna.app.ui.tema.Curvas
import pt.bigorna.app.ui.tema.Duracoes
import pt.bigorna.app.ui.tema.LocalReduzirMovimento
import pt.bigorna.app.ui.tema.maiusculas
import pt.bigorna.core.util.Num
import kotlin.math.roundToInt

/**
 * Recorde ao vivo para o banner (resultado de `recordeAoVivo` da spec 02 §3.4).
 *
 * @param id identificador único deste aviso (ex.: `System.nanoTime()`): um novo id reinicia animação e tempo.
 * @param nome nome do exercício.
 * @param serie texto da série (`TextoSerie.de(tipo, s)`), ex.: "26 kg × 21".
 * @param rm 1RM estimado (só tipo kg; 0 = não mostrar).
 * @param antes melhor 1RM anterior (só tipo kg; 0 = não mostrar).
 */
@Immutable
data class RecordeUi(val id: Long, val nome: String, val serie: String, val rm: Double = 0.0, val antes: Double = 0.0)

/**
 * Banner "NOVO RECORDE" (spec §5.11): no topo (12 dp abaixo da barra de estado), largura min(440, ecrã − 24),
 * cromado escuro com contorno dourado 1 dp + 4 dp à esquerda, troféu num círculo dourado que pulsa 2 vezes.
 * Entra de cima com mola com ressalto (≈ 450 ms) e desaparece sozinho aos 5 s (chama [onFechar]).
 * Tocar também fecha. Anunciado a leitores de ecrã.
 *
 * A vibração ([60,40,60,40,120] ms) é responsabilidade de quem cria o recorde.
 *
 * @param recorde recorde a mostrar ou null (esconde com animação).
 * @param onFechar recebe o id do recorde a esconder.
 */
@Composable
fun BannerRecorde(recorde: RecordeUi?, onFechar: (Long) -> Unit, modifier: Modifier = Modifier) {
    val memoria = remember { arrayOfNulls<RecordeUi>(1) }
    if (recorde != null) memoria[0] = recorde
    val r = recorde ?: memoria[0] ?: return
    val fechar by rememberUpdatedState(onFechar)
    val reduzir = LocalReduzirMovimento.current
    Box(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = 12.dp, start = 12.dp, end = 12.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        key(r.id) {
            val visivel = remember { MutableTransitionState(false) }
            SideEffect { visivel.targetState = recorde?.id == r.id }
            LaunchedEffect(Unit) {
                delay(Duracoes.RECORDE_VISIVEL)
                fechar(r.id)
            }
            AnimatedVisibility(
                visibleState = visivel,
                enter = slideInVertically(
                    if (reduzir) tween(0) else spring(dampingRatio = 0.6f, stiffness = 400f),
                ) { -(it * 1.4f).roundToInt() } + fadeIn(tween(250)),
                exit = slideOutVertically(tween(300, easing = Curvas.Acelera)) { -(it * 1.4f).roundToInt() } +
                    fadeOut(tween(250)),
            ) {
                CaixaRecorde(r, pulsar = !reduzir, onClick = { fechar(r.id) })
            }
        }
    }
}

@Composable
private fun CaixaRecorde(r: RecordeUi, pulsar: Boolean, onClick: () -> Unit) {
    val ouro = Bigorna.cores.ouro
    val pulso = remember { Animatable(0f) }
    LaunchedEffect(pulsar) {
        if (!pulsar) return@LaunchedEffect
        delay(250)
        repeat(2) {
            pulso.snapTo(0f)
            pulso.animateTo(1f, tween(900, easing = LinearOutSlowInEasing))
        }
        pulso.snapTo(0f)
    }
    val detalhe = remember(r, ouro) {
        buildAnnotatedString {
            append(r.serie)
            if (r.rm > 0) {
                append(" · 1RM estimado ")
                withStyle(SpanStyle(color = ouro, fontWeight = FontWeight.Bold)) {
                    append("${Num.fmtKg((r.rm * 2).roundToInt() / 2.0)} kg")
                }
            }
            if (r.antes > 0) {
                withStyle(SpanStyle(color = Cromo.texto.copy(alpha = 0.6f / 0.85f))) {
                    append(" (antes ${Num.fmtKg((r.antes * 2).roundToInt() / 2.0)} kg)")
                }
            }
        }
    }
    Row(
        Modifier
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .shadow(14.dp, Canto, ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.35f))
            .background(Cromo.fundo, Canto)
            .border(1.dp, ouro, Canto)
            .barraEsquerda(ouro, 4.dp)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Fechar", onClick = onClick)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive }
            .padding(start = 12.dp + 4.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(34.dp)
                .drawBehind {
                    val p = pulso.value
                    if (p > 0f) {
                        drawCircle(
                            ouro.copy(alpha = 0.6f * (1f - p)),
                            radius = size.minDimension / 2f + 14.dp.toPx() * p,
                        )
                    }
                }
                .background(ouro, Circulo)
                .padding(6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(IconesBigorna.Trofeu, contentDescription = null, tint = Cromo.fundo, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(maiusculas("Novo recorde"), style = Bigorna.letra.kicker, color = ouro)
            Text(
                r.nome,
                style = Bigorna.tipo.bodyLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
                color = Cromo.texto,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                detalhe,
                style = Bigorna.tipo.bodyMedium.copy(lineHeight = 20.sp),
                color = Cromo.texto.copy(alpha = 0.85f),
            )
        }
    }
}

@Preview(widthDp = 380)
@Composable
private fun PreRecorde() = BigornaTema(escuro = true) {
    Box(Modifier.background(Bigorna.cores.bg).padding(vertical = 16.dp)) {
        CaixaRecorde(RecordeUi(1, "Elevação lateral inclinada a um braço", "26 kg × 21", rm = 44.2, antes = 41.0), false) {}
    }
}
