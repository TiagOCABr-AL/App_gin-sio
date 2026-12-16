package pt.bigorna.app.ui.comp

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.BigornaTema
import pt.bigorna.app.ui.tema.Chakra

/** Símbolo da marca (bigorna com braços), pintado com a cor de destaque atual. */
@Composable
fun SimboloBigorna(modifier: Modifier = Modifier, tamanho: Dp = 32.dp, descricao: String? = null) {
    Icon(
        IconesBigorna.Bigorna,
        contentDescription = descricao,
        tint = Bigorna.cores.acc,
        modifier = modifier.size(tamanho),
    )
}

/** Estilo da marca: [MarcaEstilo.Archivo] (barra lateral / bem-vindo) ou [MarcaEstilo.Titulo] (ecrã de entrada). */
enum class MarcaEstilo { Archivo, Titulo }

/**
 * Marca "BIGorna": "BIG" em acc (700) + "orna" em ink (500).
 *
 * - [MarcaEstilo.Archivo]: Archivo 600 expandida 22 sp, maiúsculas/minúsculas como escrito.
 * - [MarcaEstilo.Titulo]: h1 do ecrã de entrada (Chakra Petch 32, maiúsculas → "BIGORNA" com "BIG" laranja).
 *
 * @param comSimbolo mostra o símbolo (32 dp) à esquerda, como na barra lateral.
 */
@Composable
fun Logo(
    modifier: Modifier = Modifier,
    estilo: MarcaEstilo = MarcaEstilo.Archivo,
    comSimbolo: Boolean = false,
    tamanhoTexto: TextStyle? = null,
) {
    val c = Bigorna.cores
    val texto = remember(c.acc, c.ink, estilo) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = c.acc, fontWeight = FontWeight.Bold)) { append("BIG") }
            withStyle(SpanStyle(color = c.ink, fontWeight = FontWeight.Medium)) {
                append(if (estilo == MarcaEstilo.Titulo) "ORNA" else "orna")
            }
        }
    }
    val base = tamanhoTexto ?: when (estilo) {
        MarcaEstilo.Archivo -> Bigorna.letra.marca
        MarcaEstilo.Titulo -> Bigorna.tipo.headlineLarge.copy(fontFamily = Chakra)
    }
    Row(
        modifier.semantics(mergeDescendants = true) { contentDescription = "BIGorna" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (comSimbolo) SimboloBigorna(tamanho = 32.dp)
        Text(texto, style = base)
    }
}

/**
 * Estado vazio (`.vazio`): texto centrado em sub com 32 dp de padding vertical e uma ação opcional por baixo.
 * Ex.: "Ainda não tens rotinas…" + [BotaoPrimario] "Criar rotina".
 */
@Composable
fun EstadoVazio(
    texto: String,
    modifier: Modifier = Modifier,
    acao: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(texto, style = Bigorna.tipo.bodyLarge, color = Bigorna.cores.sub, textAlign = TextAlign.Center)
        acao?.invoke()
    }
}

/** "A carregar…" centrado (ecrã inicial enquanto o estado ainda não carregou). */
@Composable
fun ACarregar(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(top = 96.dp), contentAlignment = Alignment.TopCenter) {
        EstadoVazio("A carregar…")
    }
}

@Preview
@Composable
private fun PreLogo() = BigornaTema(escuro = true) {
    Column(Modifier.background(Bigorna.cores.bg).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Logo(comSimbolo = true)
        Logo(estilo = MarcaEstilo.Titulo)
        SimboloBigorna(tamanho = 72.dp)
        EstadoVazio("Ainda não tens rotinas.") { BotaoPrimario("Criar rotina", {}) }
    }
}
