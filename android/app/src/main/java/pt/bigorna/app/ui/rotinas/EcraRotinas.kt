package pt.bigorna.app.ui.rotinas

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import pt.bigorna.app.ui.tema.Canto
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.isActive
import pt.bigorna.app.ui.comp.BotaoIcone
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoSecundario
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.MenuOpcoes
import pt.bigorna.app.ui.comp.Opcao
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.nav.Separador
import pt.bigorna.app.ui.nav.semDeslizarSecoes
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.Duracoes
import pt.bigorna.app.ui.treino.rememberComecarTreino
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.regras.ModeloTreino
import pt.bigorna.core.regras.Rotinas

/**
 * Separador "Rotinas" (spec 02 §6.2, 03 §3, design §5.4): lista de rotinas com "•••" e "Começar", modo
 * "Ordenar" (arrastar pela pega ou setas ↑/↓) e cartão "sem rotinas".
 */
@Composable
fun EcraRotinas(args: ArgsEcra) {
    val vm = args.vm
    val d by vm.derivados.collectAsStateWithLifecycle()
    val rotinas = remember(d.estado.rotinas) { Rotinas.ordenar(d.estado.rotinas) }
    val metas = remember(d.estado.rotinas, d.catalogo) { rotinas.associate { it.id to Rotinas.meta(it, d.catalogo) } }
    var pedidoOrdenar by rememberSaveable { mutableStateOf(false) }
    // Com menos de 2 rotinas o modo ordenar desliga-se.
    val ordenar = pedidoOrdenar && rotinas.size >= 2
    var menu by remember { mutableStateOf<Rotina?>(null) }
    val comecar = rememberComecarTreino(vm)
    val lista = rememberLazyListState()

    // Sair do separador desliga o modo ordenar.
    LaunchedEffect(vm) {
        snapshotFlow { vm.nav.secaoPrincipal }.collect { if (it != Separador.Rotinas) pedidoOrdenar = false }
    }
    val semTreino = d.estado.ativo == null

    LazyColumn(
        state = lista,
        modifier = Modifier.fillMaxSize().then(if (ordenar) Modifier.semDeslizarSecoes() else Modifier),
        contentPadding = args.padding,
    ) {
        item("cabecalho") {
            Cabecalho(
                titulo = "Rotinas",
                subtitulo = if (ordenar) "Arrasta pela pega ou usa as setas" else Rotinas.subtitulo(rotinas.size),
                onDefinicoes = { args.nav.abrir(Rota.Definicoes) },
                acoes = {
                    if (ordenar) {
                        BotaoPrimario("Concluído", { pedidoOrdenar = false })
                    } else {
                        if (rotinas.size >= 2) BotaoTexto("Ordenar", { pedidoOrdenar = true })
                        BotaoPrimario("Nova rotina", { args.nav.abrir(Rota.RotinaEditor(null)) })
                    }
                },
            )
        }
        // O treino sem rotina começa aqui (com um em curso, a faixa em baixo leva a ele).
        if (!ordenar && semTreino) {
            item("treinoVazio") {
                BotaoSecundario(
                    "Começar treino vazio", { comecar(null) },
                    larga = true, modifier = Modifier.padding(bottom = 20.dp).animateItem(),
                )
            }
        }
        if (rotinas.isEmpty()) {
            if (d.estado.carregado) item("vazio") { CartaoSemRotinas(vm) }
        } else if (!ordenar) {
            itemsIndexed(rotinas, key = { _, r -> r.id }, contentType = { _, _ -> "rotina" }) { k, r ->
                LinhaRotina(
                    nome = r.nome,
                    meta = metas[r.id].orEmpty(),
                    primeira = k == 0,
                    onMais = { menu = r },
                    onComecar = { comecar(ModeloTreino.deRotina(r)) },
                    modifier = Modifier.animateItem(),
                )
            }
        } else {
            listaOrdenar(this, rotinas, lista, onGravar = { mudadas -> if (mudadas.isNotEmpty()) vm.gravarRotinas(mudadas) })
        }
    }

    menu?.let { r ->
        MenuOpcoes(
            titulo = r.nome,
            opcoes = buildList {
                add(Opcao("Editar") { args.nav.abrir(Rota.RotinaEditor(r.id)) })
                if (rotinas.size >= 2) add(Opcao("Mudar a ordem") { pedidoOrdenar = true })
            },
            onFechar = { menu = null },
        )
    }
}

/** Estado do arrastar (partilhado pelas linhas do modo ordenar). */
private class Arrasto {
    var id by mutableStateOf<String?>(null)
    var desvio by mutableFloatStateOf(0f)
    var ordem by mutableStateOf<List<String>>(emptyList())
    /** Ordem gravada mas ainda não refletida nas rotinas do estado (evita o "salto" para trás ao largar). */
    var pendente by mutableStateOf(false)
}

private val CantoArrasto = RoundedCornerShape(10.dp)

private fun listaOrdenar(
    escopo: LazyListScope,
    rotinas: List<Rotina>,
    lista: LazyListState,
    onGravar: (List<Rotina>) -> Unit,
) {
    escopo.item("ordenar") { ListaOrdenar(rotinas, lista, onGravar) }
}

/**
 * Lista do modo ordenar (design §5.4: pega de 6 pontos, nome, ↑/↓). Fica num só item da LazyColumn (as rotinas são
 * poucas) para o arrastar não depender da reciclagem de itens; o scroll automático usa o estado da lista de fora.
 * Ao largar (ou numa seta), grava só as rotinas cuja ordem mudou (`Rotinas.reordenar` / `Rotinas.mover`).
 */
@Composable
private fun ListaOrdenar(rotinas: List<Rotina>, lista: LazyListState, onGravar: (List<Rotina>) -> Unit) {
    val arrasto = remember { Arrasto() }
    val porId = remember(rotinas) { rotinas.associateBy { it.id } }
    val ids = remember(rotinas) { rotinas.map { it.id } }
    LaunchedEffect(ids) { if (arrasto.id == null) arrasto.pendente = false }
    val ordem = if (arrasto.id != null || arrasto.pendente) arrasto.ordem else ids
    // Os gestos vivem mais do que uma composição: ler sempre os valores atuais.
    val ordemAtual by rememberUpdatedState(ordem)
    val rotinasAtuais by rememberUpdatedState(rotinas)
    val onGravarAtual by rememberUpdatedState(onGravar)
    val alturas = remember { HashMap<String, Int>() }
    val posicoes = remember { HashMap<String, Float>() }
    val densidade = LocalDensity.current
    var dedoY by remember { mutableFloatStateOf(0f) }

    fun soltar() {
        val nova = arrasto.ordem
        arrasto.id = null
        arrasto.desvio = 0f
        val mudadas = Rotinas.reordenar(rotinasAtuais, nova)
        arrasto.pendente = mudadas.isNotEmpty()
        onGravarAtual(mudadas)
    }

    fun mover(id: String, d: Int) {
        val mudadas = Rotinas.mover(ordem.mapNotNull { porId[it] }, id, d)
        if (mudadas.isEmpty()) return
        val nova = ordem.toMutableList()
        val k = nova.indexOf(id)
        nova[k] = nova[k + d].also { nova[k + d] = nova[k] }
        arrasto.ordem = nova
        arrasto.pendente = true
        onGravar(mudadas)
    }

    // Troca com a vizinha quando o centro da linha arrastada passa o meio dela.
    fun trocar() {
        val id = arrasto.id ?: return
        val ordem = arrasto.ordem.toMutableList()
        val k = ordem.indexOf(id)
        val h = alturas[id] ?: return
        if (k < 0) return
        val centro = (posicoes[id] ?: 0f) + arrasto.desvio + h / 2f
        if (k < ordem.lastIndex) {
            val prox = ordem[k + 1]
            val pTop = posicoes[prox]
            val ph = alturas[prox]
            if (pTop != null && ph != null && centro > pTop + ph / 2f) {
                ordem.add(k + 1, ordem.removeAt(k))
                arrasto.ordem = ordem
                arrasto.desvio -= ph
                posicoes[id] = (posicoes[id] ?: 0f) + ph
                posicoes[prox] = pTop - h
                return
            }
        }
        if (k > 0) {
            val ant = ordem[k - 1]
            val aTop = posicoes[ant]
            val ah = alturas[ant]
            if (aTop != null && ah != null && centro < aTop + ah / 2f) {
                ordem.add(k - 1, ordem.removeAt(k))
                arrasto.ordem = ordem
                arrasto.desvio += ah
                posicoes[id] = aTop
                posicoes[ant] = aTop + h
            }
        }
    }

    // Scroll automático perto das margens (80 dp em cima, 120 dp em baixo; 8 dp por fotograma).
    LaunchedEffect(arrasto.id) {
        if (arrasto.id == null) return@LaunchedEffect
        val passo = with(densidade) { 8.dp.toPx() }
        val cima = with(densidade) { 80.dp.toPx() }
        val baixo = with(densidade) { 120.dp.toPx() }
        while (isActive && arrasto.id != null) {
            withFrameNanos { }
            val altura = lista.layoutInfo.viewportEndOffset.toFloat()
            val delta = when {
                dedoY < cima && lista.canScrollBackward -> -passo
                dedoY > altura - baixo && lista.canScrollForward -> passo
                else -> 0f
            }
            if (delta != 0f) {
                arrasto.desvio += lista.scrollBy(delta)
                trocar()
            }
        }
    }

    val c = Bigorna.cores
    Column(Modifier.fillMaxWidth()) {
        ordem.forEachIndexed { k, id ->
            val r = porId[id] ?: return@forEachIndexed
            key(id) {
                val aArrastar = arrasto.id == id
                val sombra by animateDpAsState(if (aArrastar) 10.dp else 0.dp, tween(Duracoes.PILULA), label = "sombra")
                val fundo by animateColorAsState(if (aArrastar) c.bg else c.sup, tween(Duracoes.PILULA), label = "fundo")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .onSizeChanged { alturas[id] = it.height }
                        .onPlaced { if (arrasto.id != id) posicoes[id] = it.positionInParent().y }
                        .zIndex(if (aArrastar) 1f else 0f)
                        .graphicsLayer { translationY = if (aArrastar) arrasto.desvio else 0f }
                        .then(if (aArrastar) Modifier.shadow(sombra, CantoArrasto).clip(CantoArrasto) else Modifier)
                        .segmentoLista(k == 0, fundo, if (aArrastar) Color.Transparent else c.linha)
                        .padding(start = 8.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier
                            .size(40.dp, 44.dp)
                            .clip(Canto)
                            .background(if (aArrastar) c.sup2 else Color.Transparent)
                            .semantics { contentDescription = "Arrastar ${r.nome}" }
                            .pointerInput(id) {
                                detectDragGestures(
                                    onDragStart = { o ->
                                        arrasto.ordem = ordemAtual
                                        arrasto.id = id
                                        arrasto.desvio = 0f
                                        dedoY = topoDoItem(lista) + (posicoes[id] ?: 0f) + o.y
                                    },
                                    onDrag = { mudanca, quanto ->
                                        mudanca.consume()
                                        arrasto.desvio += quanto.y
                                        dedoY += quanto.y
                                        trocar()
                                    },
                                    onDragEnd = { soltar() },
                                    onDragCancel = { soltar() },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.DragIndicator, contentDescription = null,
                            tint = if (aArrastar) c.acc else c.sub, modifier = Modifier.size(22.dp),
                        )
                    }
                    Text(r.nome, style = Bigorna.tipo.titleSmall, color = c.ink, modifier = Modifier.weight(1f))
                    BotaoIcone(
                        Icons.Filled.ArrowUpward, "Subir",
                        onClick = { mover(id, -1) },
                        tint = c.ink, tamanhoIcone = 20.dp, ativo = k > 0,
                    )
                    BotaoIcone(
                        Icons.Filled.ArrowDownward, "Descer",
                        onClick = { mover(id, 1) },
                        tint = c.ink, tamanhoIcone = 20.dp, ativo = k < ordem.lastIndex,
                    )
                }
            }
        }
    }
}

/** Posição (px) do topo do item "ordenar" dentro da janela da lista. */
private fun topoDoItem(lista: LazyListState): Float =
    lista.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "ordenar" }?.offset?.toFloat() ?: 0f
