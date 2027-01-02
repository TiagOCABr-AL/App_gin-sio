package pt.bigorna.app.ui.definicoes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import java.util.Locale
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.comp.CampoTexto
import pt.bigorna.app.ui.comp.FolhaBigorna
import pt.bigorna.app.ui.comp.IconesBigorna
import pt.bigorna.app.ui.comp.RodapeFolha
import pt.bigorna.app.ui.comp.Rotulo
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.Circulo
import pt.bigorna.app.ui.tema.CoresDestaque
import pt.bigorna.app.ui.tema.coresBigorna
import pt.bigorna.app.ui.tema.lerCor
import pt.bigorna.app.ui.tema.luma

/** Laranja padrão como aparece na amostra (spec 03 §8.2: "Laranja" mostrado como #c63f0b). */
private val LARANJA = Color(0xFFC63F0B)

/** "#rrggbb" (minúsculas) de uma cor. */
internal fun hexDe(cor: Color): String = String.format(Locale.ROOT, "#%06x", cor.toArgb() and 0xFFFFFF)

/**
 * Amostras da cor de destaque: as 8 pré-definidas e "Outra cor" (círculo arco-íris que abre o seletor livre).
 * A escolhida tem um anel ink à volta.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AmostrasCor(atual: String, onEscolher: (String) -> Unit) {
    val c = Bigorna.cores
    var livre by remember { mutableStateOf(false) }
    val atualNorm = atual.trim().lowercase(Locale.ROOT)
    val predefinida = CoresDestaque.PREDEFINIDAS.any { it.first.lowercase(Locale.ROOT) == atualNorm }
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 16.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CoresDestaque.PREDEFINIDAS.forEach { (hex, nome) ->
            val cor = if (hex.isEmpty()) LARANJA else lerCor(hex) ?: LARANJA
            Amostra(
                fundo = Brush.linearGradient(listOf(cor, cor)),
                nome = nome,
                escolhida = hex.lowercase(Locale.ROOT) == atualNorm,
                marca = if (luma(cor) > 0.6f) Color(0xFF1B1916) else Color.White,
                onClick = { onEscolher(hex.lowercase(Locale.ROOT)) },
            )
        }
        Amostra(
            fundo = Brush.sweepGradient(CoresDestaque.ARCO_IRIS),
            nome = "Outra cor",
            escolhida = !predefinida,
            marca = Color.White,
            onClick = { livre = true },
        )
    }
    if (livre) {
        SeletorCorLivre(
            inicial = lerCor(atual) ?: c.acc,
            onGuardar = { onEscolher(hexDe(it)) },
            onFechar = { livre = false },
        )
    }
}

@Composable
private fun Amostra(fundo: Brush, nome: String, escolhida: Boolean, marca: Color, onClick: () -> Unit) {
    val c = Bigorna.cores
    Box(
        Modifier
            .size(44.dp)
            .border(2.dp, if (escolhida) c.ink else Color.Transparent, Circulo)
            .padding(4.dp)
            .clip(Circulo)
            .background(fundo)
            .selectable(selected = escolhida, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = nome },
        contentAlignment = Alignment.Center,
    ) {
        if (escolhida) Icon(IconesBigorna.Visto, contentDescription = null, tint = marca, modifier = Modifier.size(18.dp))
    }
}

/** Folha "Outra cor": matiz, saturação e brilho + "#rrggbb", com pré-visualização. */
@Composable
private fun SeletorCorLivre(inicial: Color, onGuardar: (Color) -> Unit, onFechar: () -> Unit) {
    val c = Bigorna.cores
    val hsv0 = remember { hsv(inicial) }
    var h by remember { mutableFloatStateOf(hsv0[0]) }
    var s by remember { mutableFloatStateOf(hsv0[1]) }
    var v by remember { mutableFloatStateOf(hsv0[2]) }
    val cor = Color.hsv(h, s, v)
    // Como a cor fica neste tema (clareada ou escurecida para se ler bem).
    val como = remember(cor, c.escuro) { coresBigorna(c.escuro, hexDe(cor)) }
    var texto by remember { mutableStateOf(hexDe(inicial)) }
    FolhaBigorna(onFechar = onFechar, titulo = "Outra cor") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(56.dp).clip(Circulo).background(cor))
            Box(
                Modifier.weight(1f).height(44.dp).clip(Canto).background(como.acc),
                contentAlignment = Alignment.Center,
            ) {
                Text("Começar", style = Bigorna.tipo.labelLarge, color = como.accInk)
            }
        }
        // As cores dos supersets acompanham o destaque.
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Supersets", style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(end = 4.dp))
            como.ss.forEach { Box(Modifier.weight(1f).height(12.dp).clip(Canto).background(it)) }
        }
        val coresSlider = SliderDefaults.colors(thumbColor = c.ink, activeTrackColor = c.ink, inactiveTrackColor = c.sup2)
        Column {
            Rotulo("Matiz")
            Box(Modifier.fillMaxWidth().height(8.dp).clip(Canto).background(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) })))
            Slider(h, { h = it; texto = hexDe(Color.hsv(h, s, v)) }, valueRange = 0f..359f, colors = coresSlider, modifier = Modifier.semantics { contentDescription = "Matiz" })
            Rotulo("Saturação")
            Slider(s, { s = it; texto = hexDe(Color.hsv(h, s, v)) }, valueRange = 0f..1f, colors = coresSlider, modifier = Modifier.semantics { contentDescription = "Saturação" })
            Rotulo("Brilho")
            Slider(v, { v = it; texto = hexDe(Color.hsv(h, s, v)) }, valueRange = 0f..1f, colors = coresSlider, modifier = Modifier.semantics { contentDescription = "Brilho" })
            CampoTexto(
                valor = texto,
                onValor = { t ->
                    texto = t
                    lerCor(t)?.let { val x = hsv(it); h = x[0]; s = x[1]; v = x[2] }
                },
                rotulo = "Código",
                maximo = 7,
                teclado = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done),
            )
        }
        RodapeFolha {
            BotaoTexto("Cancelar", onClick = { fechar() })
            BotaoPrimario("Guardar", onClick = { fechar { onGuardar(cor) } })
        }
    }
}

/** RGB → HSV (h 0..360, s 0..1, v 0..1). */
private fun hsv(cor: Color): FloatArray {
    val r = cor.red; val g = cor.green; val b = cor.blue
    val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val d = mx - mn
    val h = when {
        d == 0f -> 0f
        mx == r -> 60f * (((g - b) / d) % 6f)
        mx == g -> 60f * (((b - r) / d) + 2f)
        else -> 60f * (((r - g) / d) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    return floatArrayOf(h.coerceIn(0f, 359f), if (mx == 0f) 0f else d / mx, mx)
}
