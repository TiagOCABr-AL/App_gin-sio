package pt.bigorna.app.ui.comp

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.BigornaTema
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.Cromo
import pt.bigorna.core.util.Datas

/**
 * Dados do descanso a desenhar (independente do serviço `Descanso`).
 * @param fim instante do fim (ms desde a época).
 * @param total duração total atual (ms) — muda com ±15 s.
 * @param proxima "A seguir: …" (não é mostrado na barra; vai para a notificação).
 */
@Immutable
data class DescansoUi(val fim: Long, val total: Long, val proxima: String? = null)

/**
 * Barra de descanso (spec §5.10, 02 §5.12): SEMPRE escura (#1B1A18 / #F1EDE6), linha de 1 dp em cima, linha de
 * progresso de 3 dp em acc com largura = falta/total (animação linear), "Descanso M:SS" (Mono 500 22, arredonda
 * para cima) e botões "−15", "+15", "Saltar" (40 dp, #262422, Mono 500).
 *
 * Se o texto não couber (ecrãs estreitos), mostra só "M:SS" (a descrição acessível mantém "Descanso M:SS").
 * A animação de entrada (subir 320 ms) é feita por quem a mostra (a [pt.bigorna.app.ui.nav.Raiz]).
 */
@Composable
fun BarraDescanso(
    descanso: DescansoUi,
    onMenos15: () -> Unit,
    onMais15: () -> Unit,
    onSaltar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Relógio a 4 Hz (como a web); só o texto e a linha leem o tempo.
    val agora by rememberAgora(250L)
    val falta by remember(descanso.fim) { derivedStateOf { (descanso.fim - agora).coerceAtLeast(0L) } }
    val texto by remember(descanso.fim) { derivedStateOf { Datas.fmtRelogio(falta + 999) } }
    val fracao by remember(descanso) {
        derivedStateOf { if (descanso.total <= 0) 0f else (falta.toFloat() / descanso.total).coerceIn(0f, 1f) }
    }
    val progresso = animateFloatAsState(fracao, tween(1000, easing = LinearEasing), label = "progresso")
    val acc = Bigorna.cores.acc
    var compacto by remember { mutableStateOf(false) }

    Row(
        modifier
            .fillMaxWidth()
            .background(Cromo.fundo)
            .drawWithContent {
                drawContent()
                // contorno superior (1 dp) e linha de progresso (3 dp, sobreposta, a partir de −1 dp).
                drawRect(Cromo.linha, Offset.Zero, Size(size.width, 1.dp.toPx()))
                drawRect(acc, Offset(0f, -1.dp.toPx()), Size(size.width * progresso.value, 3.dp.toPx()))
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            if (compacto) texto else "Descanso $texto",
            style = Bigorna.letra.monoRelogio,
            color = Cromo.texto,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            onTextLayout = { if (!compacto && it.didOverflowWidth) compacto = true },
            modifier = Modifier
                .weight(1f)
                .clearAndSetSemantics { contentDescription = "Descanso $texto" },
        )
        BotaoBigorna("−15", onMenos15, variante = VarianteBotao.Cromo, altura = 40.dp, descricao = "Menos 15 segundos")
        BotaoBigorna("+15", onMais15, variante = VarianteBotao.Cromo, altura = 40.dp, descricao = "Mais 15 segundos")
        BotaoBigorna("Saltar", onSaltar, variante = VarianteBotao.Cromo, altura = 40.dp)
    }
}

/**
 * Faixa "treino em curso" (mini-player, spec §5.12 / 03 §1.4): fundo sup, contorno acc 45 % + linha, sombra,
 * ponto acc + "Treino em curso: **{nome}**" (13 sp, uma linha) e relógio Mono 500 15 a contar desde [inicio].
 * Tocar abre o Treino.
 */
@Composable
fun FaixaTreinoEmCurso(nome: String, inicio: Long, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Bigorna.cores
    val texto = remember(nome, c.ink) {
        buildAnnotatedString {
            append("Treino em curso: ")
            withStyle(SpanStyle(color = c.ink, fontWeight = FontWeight.SemiBold)) { append(nome) }
        }
    }
    Cartao(
        modifier = modifier.shadow(
            10.dp, Canto, ambientColor = Color.Black.copy(alpha = 0.22f), spotColor = Color.Black.copy(alpha = 0.22f),
        ),
        onClick = onClick,
        descricaoClique = "Abrir o treino em curso",
        padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        borda = c.faixaBorda,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                PontoVivo(Modifier.padding(end = 8.dp))
                Text(texto, style = Bigorna.tipo.bodySmall, color = c.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            RelogioDesde(inicio)
        }
    }
}

/**
 * Relógio "m:ss" / "h:mm:ss" desde [inicio] (ms), atualizado a cada segundo — só este texto recompõe.
 * Por defeito Mono 500 15 ink (faixa); no cabeçalho do treino usar `Bigorna.letra.monoRelogio` e cor sub.
 */
@Composable
fun RelogioDesde(
    inicio: Long,
    modifier: Modifier = Modifier,
    estilo: TextStyle = Bigorna.letra.monoBotao.copy(fontSize = 15.sp),
    cor: Color = Bigorna.cores.ink,
) {
    val agora by rememberAgora(1000L)
    Text(Datas.fmtRelogio((agora - inicio).coerceAtLeast(0L)), style = estilo, color = cor, maxLines = 1, modifier = modifier)
}

@Preview(widthDp = 360)
@Composable
private fun PreBarras() = BigornaTema(escuro = false) {
    Column(Modifier.background(Bigorna.cores.bg).padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.padding(horizontal = 8.dp)) {
            FaixaTreinoEmCurso("Treino 1- Peito/Biceps/Ombros", System.currentTimeMillis() - 3_600_000, {})
        }
        BarraDescanso(DescansoUi(System.currentTimeMillis() + 75_000, 90_000), {}, {}, {})
    }
}
