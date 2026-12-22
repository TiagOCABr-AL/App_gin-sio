package pt.bigorna.app.ui.comp

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.BigornaTema
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.Cromo
import pt.bigorna.app.ui.tema.Curvas
import pt.bigorna.app.ui.tema.Duracoes

/** Um aviso (toast). [id] distingue avisos com o mesmo texto (reinicia o temporizador). */
@Immutable
data class Aviso(val id: Long, val texto: String)

/**
 * Estado dos avisos (toasts) da app: só há um de cada vez; um novo substitui o anterior e reinicia os
 * 3200 ms. Vive no [pt.bigorna.app.ui.AppViewModel] (`vm.avisos`); qualquer ecrã chama `vm.avisos.mostrar("…")`
 * (ou `vm.aviso("…")`). Desenhado por [AvisoHost] na raiz.
 *
 * Seguro para chamar de qualquer thread (estado Compose/snapshot).
 */
@Stable
class AvisosUi {
    var atual: Aviso? by mutableStateOf(null)
        private set
    private var seq = 0L

    /** Mostra [texto] durante 3,2 s (substitui o aviso atual). */
    fun mostrar(texto: String) {
        val id = synchronized(this) { ++seq }
        atual = Aviso(id, texto)
    }

    /** Esconde o aviso [id] (se ainda for o atual). */
    fun esconder(id: Long) {
        if (atual?.id == id) atual = null
    }
}

/**
 * Desenha o aviso atual: cromado escuro (#1B1A18 / #F1EDE6, contorno rgba(241,237,230,.09)), cantos 2,
 * padding 12 × 16, 15 sp, centrado; entra e sai com opacidade + 10 dp na vertical (300 ms `--curva`).
 * Esconde-se sozinho ao fim de 3,2 s. Anunciado a leitores de ecrã (live region educada).
 *
 * Posicionar em baixo, ao centro (a [pt.bigorna.app.ui.nav.Raiz] põe-no a 76 dp + barra do sistema).
 */
@Composable
fun AvisoHost(avisos: AvisosUi, modifier: Modifier = Modifier) {
    val atual = avisos.atual
    // Último aviso mostrado (não é estado: só serve para desenhar o texto durante a animação de saída).
    val memoria = remember { arrayOfNulls<Aviso>(1) }
    if (atual != null) memoria[0] = atual
    val mostrado = atual ?: memoria[0]
    LaunchedEffect(atual?.id) {
        if (atual != null) {
            delay(Duracoes.AVISO_VISIVEL)
            avisos.esconder(atual.id)
        }
    }
    val dezDp = with(LocalDensity.current) { 10.dp.roundToPx() }
    AnimatedVisibility(
        visible = atual != null,
        modifier = modifier,
        enter = fadeIn(tween(Duracoes.AVISO, easing = Curvas.Curva)) +
            slideInVertically(tween(Duracoes.AVISO, easing = Curvas.Curva)) { dezDp },
        exit = fadeOut(tween(Duracoes.AVISO, easing = Curvas.Curva)) +
            slideOutVertically(tween(Duracoes.AVISO, easing = Curvas.Curva)) { dezDp },
    ) {
        CaixaAviso(mostrado?.texto.orEmpty())
    }
}

@Composable
private fun CaixaAviso(texto: String) {
    Box(
        Modifier
            .padding(horizontal = 16.dp)
            .widthIn(max = 560.dp)
            .background(Cromo.fundo, Canto)
            .border(1.dp, Cromo.linha, Canto)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center,
    ) {
        Text(texto, style = Bigorna.letra.aviso, color = Cromo.texto, textAlign = TextAlign.Center)
    }
}

@Preview
@Composable
private fun PreAviso() = BigornaTema(escuro = false) {
    Box(Modifier.background(Bigorna.cores.bg).padding(24.dp)) { CaixaAviso("Descanso terminado") }
}
