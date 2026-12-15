package pt.bigorna.app.ui.nav

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.comp.ACarregar
import pt.bigorna.app.ui.comp.AvisoHost
import pt.bigorna.app.ui.comp.BannerRecorde
import pt.bigorna.app.ui.comp.BarraDescanso
import pt.bigorna.app.ui.comp.DescansoUi
import pt.bigorna.app.ui.comp.FaixaTreinoEmCurso
import pt.bigorna.app.ui.comp.LocalModaisAbertos
import pt.bigorna.app.ui.comp.ModaisAbertos
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.Curvas
import pt.bigorna.app.ui.tema.Duracoes
import pt.bigorna.app.ui.tema.LocalReduzirMovimento
import pt.bigorna.app.ui.tema.Pilula
import pt.bigorna.app.ui.tema.fundoBigorna
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/** Altura da barra de descanso (40 + 2 × 12 + 1 dp de linha). */
private val ALTURA_DESCANSO = 65.dp
/** Espaço reservado em baixo para a faixa "treino em curso" (≈ 42 dp + 7 dp de folga + arredondamento). */
private val ESPACO_FAIXA = 56.dp

/**
 * Raiz da app com sessão iniciada (spec 03 §1):
 *
 * - **Barra de navegação** em baixo (5 separadores, pílula accF no ativo; escondida com o teclado aberto).
 * - **Secções principais** num `HorizontalPager` (deslizar entre Treino, Rotinas, Histórico, Progresso,
 *   Exercícios; desligado em ecrãs de detalhe, com modais abertos ou com o teclado aberto; zonas com
 *   [semDeslizarSecoes] também não deslizam). Mudar de separador por toque salta diretamente e faz a entrada da
 *   web (de ±56 dp + opacidade, 320 ms).
 * - **Ecrãs de detalhe** por cima do pager, com animação de entrada/saída; o estado de cada um (scroll,
 *   `rememberSaveable`) é guardado enquanto estiver na pilha.
 * - **Voltar** do sistema segue a pilha de [Navegacao] ("Rotinas é a base"); na base, a app fecha.
 * - Sobreposições: faixa "treino em curso" (fora do Treino), barra de descanso (por cima da navegação),
 *   aviso (toast) e banner de recorde.
 *
 * @param ecras os ecrãs (ver [EcrasBigorna]; [EcrasProvisorios] para testar).
 */
@Composable
fun Raiz(vm: AppViewModel, ecras: EcrasBigorna, modifier: Modifier = Modifier) {
    val nav = vm.nav
    // Só o que a Raiz precisa (evita recompor a cada toque no treino em curso).
    val carregado by remember(vm) { vm.derivados.map { it.estado.carregado }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = vm.derivados.value.estado.carregado)
    val ativo by remember(vm) { vm.ativo.map { t -> t?.let { (it.nome.ifBlank { "Treino" }) to it.inicio } }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = vm.ativo.value?.let { (it.nome.ifBlank { "Treino" }) to it.inicio })
    val descansoEstado by vm.descanso.collectAsStateWithLifecycle()
    val recorde by vm.recorde.collectAsStateWithLifecycle()
    val edicaoPassada by vm.edicaoPassada.collectAsStateWithLifecycle()
    val modais = remember { ModaisAbertos() }
    val densidade = LocalDensity.current
    // derivedStateOf: só recompõe quando o teclado abre/fecha, não a cada fotograma da animação do teclado.
    val insetsTeclado = WindowInsets.ime
    val tecladoAberto by remember(insetsTeclado, densidade) { derivedStateOf { insetsTeclado.getBottom(densidade) > 0 } }

    val atual = nav.atual
    val descanso = descansoEstado?.let { DescansoUi(it.fim, it.total * 1000L, it.proxima) }
    val ativoAgora = ativo
    val mostrarFaixa = ativoAgora != null && !edicaoPassada && atual != Rota.Treino && !tecladoAberto

    BackHandler(enabled = nav.profundidade > 0) { nav.voltar() }

    // Margens para os ecrãs: barra de estado em cima; faixa e barra de descanso em baixo.
    val topo = with(densidade) { WindowInsets.statusBars.getTop(this).toDp() }
    val fundo = (if (mostrarFaixa) ESPACO_FAIXA else 0.dp) + (if (descanso != null) ALTURA_DESCANSO else 0.dp)
    val args = remember(vm, topo, fundo) { ArgsEcra(vm, PaddingValues(top = topo, bottom = fundo)) }

    CompositionLocalProvider(LocalModaisAbertos provides modais) {
        Box(modifier.fillMaxSize().fundoBigorna()) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (!carregado) {
                        ACarregar(Modifier.padding(args.padding))
                    } else {
                        Seccoes(
                            nav, ecras, args,
                            deslizar = nav.emSecaoPrincipal && !modais.algum && !tecladoAberto,
                            coberto = !nav.emSecaoPrincipal,
                        )
                        Detalhes(nav, ecras, args)
                    }

                    // Faixa "treino em curso" + barra de descanso, encostadas ao fundo da área.
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                        AnimatedVisibility(
                            visible = mostrarFaixa,
                            enter = fadeIn(tween(Duracoes.ESTADO)),
                            exit = fadeOut(tween(Duracoes.ESTADO)),
                        ) {
                            val memoria = remember { arrayOfNulls<Pair<String, Long>>(1) }
                            if (ativoAgora != null) memoria[0] = ativoAgora
                            val (nome, inicio) = memoria[0] ?: ("Treino" to 0L)
                            FaixaTreinoEmCurso(
                                nome = nome,
                                inicio = inicio,
                                onClick = { nav.irPara(Separador.Treino) },
                                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = if (descanso != null) 6.dp else 7.dp),
                            )
                        }
                        AnimatedVisibility(
                            visible = descanso != null,
                            enter = slideInVertically(tween(Duracoes.BARRA_DESCANSO, easing = Curvas.Suave)) { it },
                            exit = slideOutVertically(tween(Duracoes.SAIDA_SECCAO, easing = Curvas.Acelera)) { it } +
                                fadeOut(tween(Duracoes.SAIDA_SECCAO)),
                        ) {
                            val memoria = remember { arrayOfNulls<DescansoUi>(1) }
                            if (descanso != null) memoria[0] = descanso
                            memoria[0]?.let { d ->
                                BarraDescanso(
                                    descanso = d,
                                    onMenos15 = { vm.ajustarDescanso(-15) },
                                    onMais15 = { vm.ajustarDescanso(15) },
                                    onSaltar = { vm.saltarDescanso() },
                                )
                            }
                        }
                    }

                    AvisoHost(vm.avisos, Modifier.align(Alignment.BottomCenter).padding(bottom = 19.dp))
                }
                if (!tecladoAberto) {
                    BarraNavegacao(realcado = nav.separadorRealcado, onEscolher = { nav.irPara(it) })
                }
            }

            // Faixa opaca por trás da barra de estado (como a theme-color da web).
            Box(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.statusBars)
                    .background(Bigorna.cores.bg),
            )

            BannerRecorde(recorde, onFechar = vm::fecharRecorde, modifier = Modifier.align(Alignment.TopCenter))
        }
    }
}

/** As cinco secções principais num pager horizontal. */
@Composable
private fun Seccoes(nav: Navegacao, ecras: EcrasBigorna, args: ArgsEcra, deslizar: Boolean, coberto: Boolean) {
    val pagina = nav.secaoPrincipal.indice
    val pager = rememberPagerState(initialPage = pagina) { Separador.entries.size }
    val entrada = remember { Animatable(0f) }
    val reduzir = LocalReduzirMovimento.current
    val densidade = LocalDensity.current
    val desvio = with(densidade) { 56.dp.toPx() }

    // Pager → navegação: quando o utilizador desliza e a página assenta.
    LaunchedEffect(pager, nav) {
        snapshotFlow { pager.settledPage }.collect { p ->
            if (nav.emSecaoPrincipal && p != nav.secaoPrincipal.indice) nav.irPara(Separador.entries[p])
        }
    }
    // Navegação → pager: toque num separador (salta e faz a entrada da web).
    LaunchedEffect(pagina) {
        if (pager.currentPage != pagina) {
            val dir = sign((pagina - pager.currentPage).toFloat())
            pager.scrollToPage(pagina)
            if (!reduzir && nav.emSecaoPrincipal) {
                entrada.snapTo(dir)
                entrada.animateTo(0f, tween(Duracoes.ENTRADA_SECCAO, easing = Curvas.Suave))
            }
        }
    }

    HorizontalPager(
        state = pager,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val e = entrada.value
                translationX = e * desvio
                alpha = 1f - abs(e)
            }
            // Tapado por um ecrã de detalhe: fora da árvore de acessibilidade.
            .then(if (coberto) Modifier.clearAndSetSemantics { } else Modifier),
        userScrollEnabled = deslizar,
        key = { it },
        flingBehavior = PagerDefaults.flingBehavior(
            state = pager,
            snapAnimationSpec = tween(300, easing = Curvas.Suave),
            snapPositionalThreshold = 0.28f,
        ),
    ) { p ->
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // Opacidade enquanto se arrasta: 1 − min(0,35, |dx|/largura × 0,5).
                    val off = abs((pager.currentPage - p) + pager.currentPageOffsetFraction)
                    alpha = 1f - min(0.35f, off * 0.5f)
                },
        ) {
            ecras.Ecra(Separador.entries[p].rota, args)
        }
    }
}

/** Ecrãs de detalhe por cima das secções, com animação e estado guardado enquanto estão na pilha. */
@Composable
private fun Detalhes(nav: Navegacao, ecras: EcrasBigorna, args: ArgsEcra) {
    val guardados = rememberSaveableStateHolder()
    val pilha = nav.pilha
    // Esquecer o estado de ecrãs que saíram da pilha.
    val naPilha = remember(pilha) { pilha.mapTo(HashSet()) { it.codigo } }
    val conhecidos = remember { HashSet<String>() }
    LaunchedEffect(naPilha) {
        val sair = conhecidos.filter { it !in naPilha }
        sair.forEach { guardados.removeState(it) }
        conhecidos.removeAll(sair.toSet())
        conhecidos.addAll(naPilha)
    }

    val detalhe: Rota? = nav.atual.takeUnless { it.principal }
    val sentido = nav.sentido
    AnimatedContent(
        targetState = detalhe,
        modifier = Modifier.fillMaxSize(),
        contentKey = { it?.codigo },
        transitionSpec = { transicaoDetalhe(initialState, targetState, sentido) },
        label = "detalhe",
    ) { rota ->
        if (rota != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .fundoBigorna()
                    // Recebe os toques para não chegarem ao pager por baixo.
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
            ) {
                guardados.SaveableStateProvider(rota.codigo) {
                    ecras.Ecra(rota, args)
                }
            }
        }
    }
}

private fun transicaoDetalhe(de: Rota?, para: Rota?, sentido: Int): ContentTransform {
    val avancar = when {
        de == null -> true
        para == null -> false
        else -> sentido >= 0
    }
    val entrada = fadeIn(tween(Duracoes.ENTRADA_SECCAO, easing = Curvas.Suave)) +
        slideInHorizontally(tween(Duracoes.ENTRADA_SECCAO, easing = Curvas.Suave)) { largura ->
            val d = (largura * 0.15f).toInt()
            if (avancar) d else -d
        }
    val saida = fadeOut(tween(Duracoes.SAIDA_SECCAO, easing = Curvas.Acelera)) +
        slideOutHorizontally(tween(Duracoes.SAIDA_SECCAO, easing = Curvas.Acelera)) { largura ->
            val d = (largura * 0.15f).toInt()
            if (avancar) -d else d
        }
    return (if (para == null) fadeIn(tween(0)) else entrada) togetherWith (if (de == null) fadeOut(tween(0)) else saida)
}

/**
 * Barra de navegação de baixo (spec 04 §5.1): fundo bg, linha de 1 dp em cima, 5 colunas iguais (mín. 56 dp);
 * ícone 22 dp sub; ativo → pílula 54 × 28 em accF (200 ms), ícone acc, rótulo ink 700.
 */
@Composable
fun BarraNavegacao(realcado: Separador?, onEscolher: (Separador) -> Unit, modifier: Modifier = Modifier) {
    val c = Bigorna.cores
    Row(
        modifier
            .fillMaxWidth()
            .background(c.bg)
            .drawBehind { drawRect(c.linha, Offset.Zero, Size(size.width, 1.dp.toPx())) }
            .navigationBarsPadding()
            .padding(top = 1.dp)
            .selectableGroup(),
    ) {
        Separador.entries.forEach { s ->
            ItemNavegacao(s, ativo = s == realcado, onClick = { onEscolher(s) }, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ItemNavegacao(s: Separador, ativo: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val c = Bigorna.cores
    val pilula by animateColorAsState(if (ativo) c.accF else Color.Transparent, tween(Duracoes.PILULA), label = "pilula")
    val icone by animateColorAsState(if (ativo) c.acc else c.sub, tween(Duracoes.ESTADO), label = "icone")
    val texto by animateColorAsState(if (ativo) c.ink else c.sub, tween(Duracoes.ESTADO), label = "texto")
    Column(
        modifier
            .heightIn(min = 56.dp)
            .selectable(
                selected = ativo,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(top = 6.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier.size(54.dp, 28.dp).background(pilula, Pilula),
            contentAlignment = Alignment.Center,
        ) {
            Icon(s.icone, contentDescription = null, tint = icone, modifier = Modifier.size(22.dp))
        }
        Text(
            s.rotulo,
            style = Bigorna.tipo.labelSmall.copy(
                fontWeight = if (ativo) FontWeight.Bold else FontWeight.Normal,
                lineHeight = 13.sp,
            ),
            color = texto,
            maxLines = 1,
        )
    }
}
