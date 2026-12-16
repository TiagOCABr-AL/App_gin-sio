package pt.bigorna.app.ui.treino

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.bigorna.app.rememberPedirNotificacoes
import pt.bigorna.app.ui.comp.AspetoNumero
import pt.bigorna.app.ui.comp.BotaoBigorna
import pt.bigorna.app.ui.comp.BotaoIcone
import pt.bigorna.app.ui.comp.BotaoMais
import pt.bigorna.app.ui.comp.BotaoPerigo
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.comp.CaixaDica
import pt.bigorna.app.ui.comp.CampoNumero
import pt.bigorna.app.ui.comp.Dialogo
import pt.bigorna.app.ui.comp.DialogoTexto
import pt.bigorna.app.ui.comp.Divisoria
import pt.bigorna.app.ui.comp.EtiquetaExercicio
import pt.bigorna.app.ui.comp.MenuOpcoes
import pt.bigorna.app.ui.comp.NotaFixa
import pt.bigorna.app.ui.comp.Opcao
import pt.bigorna.app.ui.comp.PontoVivo
import pt.bigorna.app.ui.comp.RelogioDesde
import pt.bigorna.app.ui.comp.Rotulo
import pt.bigorna.app.ui.comp.VarianteBotao
import pt.bigorna.app.ui.comp.barraSuperset
import pt.bigorna.app.ui.exercicios.SeletorExercicios
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.maiusculas
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.regras.ContagemTerminar
import pt.bigorna.core.regras.EscolhaTerminar
import pt.bigorna.core.regras.TreinoEmCurso
import pt.bigorna.core.util.Constantes
import pt.bigorna.core.util.Datas
import pt.bigorna.core.util.Num

/** Identidade do treino mostrado (muda raramente). */
private data class InfoTreino(val id: String, val inicio: Long, val semExercicios: Boolean)

/** Modais do ecrã do treino (um de cada vez). */
private sealed interface Modal {
    data class MenuEx(val ex: UiEx) : Modal
    data class Descanso(val i: Int) : Modal
    data class NotaFixa(val exId: String, val nome: String, val texto: String?) : Modal
    /** Seletor de exercícios: [trocar] = índice a trocar (escolha única) ou null (adicionar, escolha múltipla). */
    data class Seletor(val trocar: Int?) : Modal
    data class MenuSerie(val i: Int, val j: Int, val serie: Serie) : Modal
    data class Rpe(val i: Int, val j: Int) : Modal
    data class NotaSerie(val i: Int, val j: Int, val texto: String) : Modal
    data object Descartar : Modal
    data class Escolha(val c: ContagemTerminar) : Modal
    data class Terminar(val p: TerminarUi) : Modal
    data object Inicio : Modal
}

/** Treino em curso / edição de treino passado (spec 02 §5.4–5.16). */
@Composable
internal fun TreinoAoVivo(args: ArgsEcra, tvm: TreinoViewModel) {
    val vm = args.vm
    val ui by tvm.ui.collectAsStateWithLifecycle()
    val edicao = tvm.emEdicao
    // Só o que este nível precisa (não recompor o ecrã inteiro a cada tecla).
    val t by remember(tvm) { derivedStateOf { tvm.atual?.let { InfoTreino(it.id, it.inicio, it.exercicios.isEmpty()) } } }
    val info = t ?: return
    // Só usar o estado calculado se for deste treino e deste modo (evita mostrar o anterior por um instante).
    val estado = ui?.takeIf { it.treino.id == info.id && it.edicao == edicao }
    // Saveable: a posição volta depois de ir a outra secção (a página do pager sai da composição) ou de uma rotação.
    val lista = rememberSaveable(info.id, saver = LazyListState.Saver) { LazyListState() }
    var modal by remember { mutableStateOf<Modal?>(null) }
    val pedirNotificacoes = rememberPedirNotificacoes(vm)
    val fixos = if (edicao) 3 else 2

    // Scroll para a primeira série por fazer de um exercício (supersets), centrada.
    LaunchedEffect(tvm, lista) {
        tvm.rolar.collect { i ->
            val atual = tvm.atual ?: return@collect
            val j = atual.exercicios.getOrNull(i)?.series?.indexOfFirst { it.feito != true } ?: return@collect
            val chave = if (j >= 0) "s-$i-$j" else "ex-$i"
            val k = tvm.ui.value?.itens?.indexOfFirst { it.chave == chave } ?: -1
            if (k < 0) return@collect
            val meio = lista.layoutInfo.viewportSize.height / 2
            lista.animateScrollToItem(k + fixos, -(meio - meio / 6))
        }
    }

    val marcar: (Int, Int) -> Unit = { i, j ->
        val r = tvm.alternarFeito(i, j)
        if (r != null && r.feita && !tvm.emEdicao) {
            val seg = r.descanso
            if (seg != null) {
                pedirNotificacoes()
                tvm.iniciarDescanso(seg)
            } else {
                tvm.atualizarProxima()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(args.margens.calculateTopPadding()))
        CabecaTreino(
            edicao = edicao,
            inicio = info.inicio,
            onTerminar = {
                val c = tvm.contagem()
                if (c != null) {
                    modal = if (c.pedirEscolha) Modal.Escolha(c) else tvm.prepararTerminar(null)?.let { Modal.Terminar(it) }
                }
            },
            onCancelar = { tvm.cancelarEdicao() },
            onGuardar = { tvm.guardarEdicao() },
        )
        LazyColumn(
            state = lista,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 20.dp,
                bottom = args.margens.calculateBottomPadding() + 32.dp,
            ),
        ) {
            item("nome", contentType = "nome") { NomeTreino(tvm) }
            if (edicao) item("edicao", contentType = "edicao") { CamposEdicao(tvm, onInicio = { modal = Modal.Inicio }) }
            item("resumo", contentType = "resumo") {
                val r = estado?.resumo
                LinhaNumeros(
                    listOf(
                        Numero(Num.fmtKg(r?.volume ?: 0.0), "volume", unidade = "kg"),
                        Numero((r?.seriesFeitas ?: 0).toString(), "séries feitas"),
                        Numero((r?.exercicios ?: 0).toString(), "exercícios"),
                    ),
                    Modifier.padding(top = 16.dp),
                )
            }
            if (info.semExercicios) {
                item("semEx", contentType = "semEx") {
                    Text(
                        "Ainda não há exercícios neste treino.",
                        style = Bigorna.tipo.bodyLarge,
                        color = Bigorna.cores.sub,
                        modifier = Modifier.padding(top = 32.dp),
                    )
                }
            }
            val itens = estado?.itens.orEmpty()
            items(
                itens,
                key = { it.chave },
                contentType = {
                    when (it) {
                        is ItemTreino.Cabeca -> 1
                        is ItemTreino.Linha -> 2
                        is ItemTreino.Pe -> 3
                    }
                },
            ) { item ->
                when (item) {
                    is ItemTreino.Cabeca -> CabecaExercicio(
                        ex = item.ex,
                        tvm = tvm,
                        onMenu = { modal = Modal.MenuEx(item.ex) },
                        onNome = { args.nav.abrir(Rota.ExercicioDetalhe(item.ex.exId)) },
                        onNotaFixa = { modal = Modal.NotaFixa(item.ex.exId, item.ex.nome, item.ex.notaFixa) },
                    )
                    is ItemTreino.Linha -> LinhaSerieUi(
                        l = item.l,
                        tvm = tvm,
                        onMarcar = marcar,
                        onMaisOpcoes = { i, j ->
                            val s = tvm.atual?.exercicios?.getOrNull(i)?.series?.getOrNull(j)
                            if (s != null) modal = Modal.MenuSerie(i, j, s)
                        },
                    )
                    is ItemTreino.Pe -> PeExercicio(item, onAdicionar = { tvm.novaSerie(item.i) })
                }
            }
            item("rodape", contentType = "rodape") {
                Column(Modifier.padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotaoPrimario("Adicionar exercício", { modal = Modal.Seletor(null) }, larga = true)
                    if (!edicao) BotaoPerigo("Descartar treino", { modal = Modal.Descartar }, larga = true)
                }
            }
        }
    }

    Modais(modal, args, tvm, onModal = { modal = it })
}

// ------------------------------------------------------------------------------------------------------------
// Cabeçalho, nome, campos da edição
// ------------------------------------------------------------------------------------------------------------

/** Cabeçalho fixo: "EM CURSO" + relógio + "Terminar"; em edição "Cancelar" + "Guardar". */
@Composable
private fun CabecaTreino(
    edicao: Boolean,
    inicio: Long,
    onTerminar: () -> Unit,
    onCancelar: () -> Unit,
    onGuardar: () -> Unit,
) {
    val c = Bigorna.cores
    Row(
        Modifier
            .fillMaxWidth()
            .background(c.bg)
            .drawBehind {
                val e = 1.dp.toPx()
                drawRect(c.linha, Offset(0f, size.height - e), Size(size.width, e))
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (edicao) {
            BotaoTexto("Cancelar", onCancelar)
            Spacer(Modifier.weight(1f))
            BotaoPrimario("Guardar", onGuardar)
        } else {
            PontoVivo()
            Text(
                maiusculas("Em curso"),
                style = Bigorna.letra.monoEtiquetaLarga,
                color = c.sub,
                modifier = Modifier.padding(start = 8.dp),
            )
            Spacer(Modifier.weight(1f))
            RelogioDesde(inicio, estilo = Bigorna.letra.monoRelogio, cor = c.sub, modifier = Modifier.padding(end = 12.dp))
            BotaoPrimario("Terminar", onTerminar)
        }
    }
}

/** Maiúsculas só no desenho (o texto guardado fica como escrito); mantém o comprimento (cursor certo). */
private object Maiusculas : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText =
        TransformedText(AnnotatedString(String(CharArray(text.length) { text[it].uppercaseChar() })), OffsetMapping.Identity)
}

/** Nome do treino editável (Chakra 700 28, maiúsculas; com foco, sublinhado tracejado acc). a11y "Nome do treino". */
@Composable
private fun NomeTreino(tvm: TreinoViewModel) {
    val c = Bigorna.cores
    val nome by remember(tvm) { derivedStateOf { tvm.atual?.nome.orEmpty() } }
    val interacao = remember { MutableInteractionSource() }
    val focado by interacao.collectIsFocusedAsState()
    BasicTextField(
        value = nome,
        onValueChange = { tvm.mudarNome(it.replace('\n', ' ').take(Constantes.MAX_NOME_ROTINA)) },
        textStyle = Bigorna.tipo.displayMedium.copy(color = c.ink, lineHeight = Bigorna.tipo.displayMedium.fontSize * 1.15f),
        visualTransformation = Maiusculas,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        cursorBrush = SolidColor(c.acc),
        interactionSource = interacao,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Nome do treino" }
            .drawBehind {
                if (focado) {
                    val e = 1.dp.toPx()
                    drawLine(
                        c.acc, Offset(0f, size.height - e / 2), Offset(size.width, size.height - e / 2), e,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
                    )
                }
            }
            .padding(bottom = 4.dp),
    )
}

/** Edição de treino passado: "Início" (data e hora) e "Duração (min)". */
@Composable
private fun CamposEdicao(tvm: TreinoViewModel, onInicio: () -> Unit) {
    val c = Bigorna.cores
    val inicio by remember(tvm) { derivedStateOf { tvm.atual?.inicio } }
    val id by remember(tvm) { derivedStateOf { tvm.atual?.id } }
    var duracao by remember(id) { mutableStateOf(tvm.atual?.let { TreinoEmCurso.duracaoMin(it).toString() }.orEmpty()) }
    val ini = inicio ?: return
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1.4f)) {
            Rotulo("Início")
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clip(Canto)
                    .background(c.sup)
                    .border(1.dp, c.linha, Canto)
                    .clickable(role = Role.Button, onClickLabel = "Mudar o início", onClick = onInicio)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text("${Datas.fDataAno(ini)}, ${Datas.fHora(ini)}", style = Bigorna.tipo.bodyLarge, color = c.ink, maxLines = 1)
            }
        }
        Column(Modifier.weight(1f)) {
            Rotulo("Duração (min)")
            CampoNumero(
                valor = duracao,
                onValor = { duracao = it; tvm.mudarDuracao(it) },
                decimal = false,
                aspeto = AspetoNumero.Formulario,
                descricao = "Duração (min)",
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ------------------------------------------------------------------------------------------------------------
// Exercício
// ------------------------------------------------------------------------------------------------------------

/**
 * Cabeçalho de um exercício (design §5.6/§5.9): separador (tracejado dentro de um superset), "01 · Superset A",
 * nome (toque → detalhe), meta, "•••", nota fixa, notas deste treino, dicas e cabeçalho da tabela.
 */
@Composable
private fun CabecaExercicio(
    ex: UiEx,
    tvm: TreinoViewModel,
    onMenu: () -> Unit,
    onNome: () -> Unit,
    onNotaFixa: () -> Unit,
) {
    val c = Bigorna.cores
    Column(Modifier.fillMaxWidth()) {
        if (!ex.ligadoAnterior) {
            Spacer(Modifier.height(24.dp))
            Divisoria()
        }
        Column(Modifier.fillMaxWidth().barraSuperset(ex.ss)) {
            if (ex.ligadoAnterior) LinhaTracejada(Modifier.padding(start = RECUO_SS))
            Column(Modifier.fillMaxWidth().padding(start = if (ex.ss != null) RECUO_SS else 0.dp, top = 28.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        EtiquetaExercicio(ex.i + 1, ex.ss)
                        Text(
                            maiusculas(ex.nome),
                            style = Bigorna.tipo.titleLarge,
                            color = c.ink,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .clickable(role = Role.Button, onClickLabel = "Ver histórico e progresso", onClick = onNome),
                        )
                        Text(ex.meta, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 4.dp))
                    }
                    BotaoMais(onMenu, "Opções do exercício", Modifier.offset(x = 8.dp, y = (-8).dp))
                }
                ex.notaFixa?.let { NotaFixa(it, onNotaFixa, Modifier.padding(top = 12.dp)) }
                NotaExercicio(tvm, ex.i)
                ex.dicaSug?.let { d ->
                    CaixaDica(d.texto, Modifier.padding(bottom = 8.dp)) {
                        d.kgAplicar?.let { kg -> BotaoTexto("Aplicar", { tvm.aplicarSugestao(ex.i, kg) }) }
                        BotaoIcone(Icons.Filled.Close, "Dispensar", { tvm.dispensarSugestao(ex.i) }, tint = c.ink, tamanhoIcone = 18.dp)
                    }
                }
                ex.dicaAq?.let { d ->
                    CaixaDica(d.texto, Modifier.padding(bottom = 8.dp)) {
                        BotaoTexto("Adicionar", { tvm.adicionarAquecimento(ex.i) })
                        BotaoIcone(Icons.Filled.Close, "Dispensar", { tvm.dispensarAquecimento(ex.i) }, tint = c.ink, tamanhoIcone = 18.dp)
                    }
                }
                CabecalhoTabela(ex.cabecalhos, Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** "Notas deste treino": campo sem contorno, 14 sp. */
@Composable
private fun NotaExercicio(tvm: TreinoViewModel, i: Int) {
    val c = Bigorna.cores
    val nota by remember(tvm, i) { derivedStateOf { tvm.atual?.exercicios?.getOrNull(i)?.nota.orEmpty() } }
    BasicTextField(
        value = nota,
        onValueChange = { tvm.mudarNotaEx(i, it.take(Constantes.MAX_TEXTO)) },
        textStyle = Bigorna.tipo.bodyMedium.copy(color = c.ink),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        cursorBrush = SolidColor(c.acc),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Notas deste treino" },
        decorationBox = { campo ->
            Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                if (nota.isEmpty()) Text("Notas deste treino", style = Bigorna.tipo.bodyMedium, color = c.sub)
                campo()
            }
        },
    )
}

/** Separador tracejado neutro de 1 dp entre exercícios do mesmo superset. */
@Composable
private fun LinhaTracejada(modifier: Modifier = Modifier) {
    val cor = Bigorna.cores.neutro
    Box(
        modifier.fillMaxWidth().height(1.dp).drawBehind {
            drawLine(
                cor, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), size.height,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
            )
        },
    )
}

/** "+ Adicionar série" e o fim do bloco do exercício. */
@Composable
private fun PeExercicio(p: ItemTreino.Pe, onAdicionar: () -> Unit) {
    Column(Modifier.blocoExercicio(p.ss)) {
        BotaoBigorna("+ Adicionar série", onAdicionar, variante = VarianteBotao.Subtil, larga = true, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(if (p.ligadoSeguinte) 4.dp else 12.dp))
    }
}

// ------------------------------------------------------------------------------------------------------------
// Modais
// ------------------------------------------------------------------------------------------------------------

@Composable
private fun Modais(modal: Modal?, args: ArgsEcra, tvm: TreinoViewModel, onModal: (Modal?) -> Unit) {
    val vm = args.vm
    val fechar = { onModal(null) }
    when (modal) {
        null -> Unit
        is Modal.MenuEx -> {
            val ex = modal.ex
            MenuOpcoes(
                titulo = ex.nome,
                opcoes = buildList {
                    add(Opcao("Tempo de descanso: ${Datas.fmtDesc(ex.descanso)}") { onModal(Modal.Descanso(ex.i)) })
                    if (ex.temSeguinte) {
                        add(Opcao(if (ex.ligadoSeguinte) "Separar do exercício seguinte" else "Fazer superset com o seguinte") {
                            tvm.alternarSuperset(ex.i)
                        })
                    }
                    if (ex.ss != null) add(Opcao("Tirar do superset") { tvm.tirarSuperset(ex.i) })
                    add(Opcao(if (ex.notaFixa != null) "Editar nota fixa" else "Adicionar nota fixa") {
                        onModal(Modal.NotaFixa(ex.exId, ex.nome, ex.notaFixa))
                    })
                    add(Opcao("Ver histórico e progresso") { args.nav.abrir(Rota.ExercicioDetalhe(ex.exId)) })
                    add(Opcao("Subir") { tvm.moverExercicio(ex.i, -1) })
                    add(Opcao("Descer") { tvm.moverExercicio(ex.i, 1) })
                    add(Opcao("Trocar exercício") { onModal(Modal.Seletor(ex.i)) })
                    add(Opcao("Remover exercício", perigo = true) { tvm.removerExercicio(ex.i) })
                },
                onFechar = fechar,
            )
        }
        is Modal.Descanso -> MenuOpcoes(
            titulo = "Descanso",
            opcoes = Constantes.DESCANSOS.map { s -> Opcao(Constantes.rotuloDescanso(s)) { tvm.mudarDescanso(modal.i, s) } },
            onFechar = fechar,
        )
        is Modal.NotaFixa -> DialogoTexto(
            titulo = "Nota fixa",
            valorInicial = modal.texto.orEmpty(),
            onGuardar = { vm.gravarNotaEx(modal.exId, it.ifEmpty { null }) },
            onFechar = fechar,
            maximo = Constantes.MAX_NOTA_FIXA,
            placeholder = "Ex.: banco na posição 4, pega média, cuidado com o ombro esquerdo",
            multilinha = true,
            descricao = "${modal.nome} · aparece sempre que fizeres este exercício",
            onApagar = if (modal.texto != null) ({ vm.gravarNotaEx(modal.exId, null) }) else null,
        )
        is Modal.Seletor -> SeletorExercicios(
            vm = vm,
            multiplo = modal.trocar == null,
            onEscolher = { ids ->
                val k = modal.trocar
                if (k == null) tvm.adicionarExercicios(ids) else ids.firstOrNull()?.let { tvm.trocarExercicio(k, it) }
            },
            onFechar = fechar,
        )
        is Modal.MenuSerie -> {
            val (i, j, s) = modal
            val rpe = s.rpe?.takeIf { it != 0.0 }
            MenuOpcoes(
                titulo = "Série",
                opcoes = buildList {
                    Constantes.NOME_SERIE.forEach { (tipo, nome) -> add(Opcao(nome) { tvm.mudarTipoSerie(i, j, tipo) }) }
                    add(Opcao(if (rpe != null) "Esforço (RPE): ${Num.fmtN(rpe)}" else "Esforço (RPE)…") { onModal(Modal.Rpe(i, j)) })
                    add(Opcao(if (!s.nota.isNullOrEmpty()) "Editar nota da série" else "Nota da série…") {
                        onModal(Modal.NotaSerie(i, j, s.nota.orEmpty()))
                    })
                    add(Opcao("Remover série", perigo = true) { tvm.removerSerie(i, j) })
                },
                onFechar = fechar,
            )
        }
        is Modal.Rpe -> MenuOpcoes(
            titulo = "Esforço (RPE)",
            opcoes = listOf(Opcao("Sem RPE") { tvm.mudarRpe(modal.i, modal.j, null) }) +
                Constantes.RPES.map { v -> Opcao(Constantes.rotuloRpe(v)) { tvm.mudarRpe(modal.i, modal.j, v) } },
            onFechar = fechar,
        )
        is Modal.NotaSerie -> DialogoTexto(
            titulo = "Nota da série",
            valorInicial = modal.texto,
            onGuardar = { tvm.mudarNotaSerie(modal.i, modal.j, it) },
            onFechar = fechar,
            maximo = Constantes.MAX_TEXTO,
        )
        Modal.Descartar -> Dialogo(
            texto = TreinoEmCurso.DESCARTAR,
            confirmar = "Descartar",
            perigo = true,
            onConfirmar = { tvm.descartar() },
            onFechar = fechar,
        )
        is Modal.Escolha -> MenuOpcoes(
            titulo = "Não marcaste nenhuma série",
            opcoes = buildList {
                modal.c.opcaoMarcar?.let { texto ->
                    add(Opcao(texto) { onModal(tvm.prepararTerminar(EscolhaTerminar.MARCAR)?.let { Modal.Terminar(it) }) })
                }
                add(Opcao("Guardar só a duração, sem séries") {
                    onModal(tvm.prepararTerminar(EscolhaTerminar.VAZIO)?.let { Modal.Terminar(it) })
                })
                add(Opcao("Descartar o treino", perigo = true) { onModal(Modal.Descartar) })
            },
            onFechar = fechar,
        )
        is Modal.Terminar -> FolhaTerminar(
            p = modal.p,
            onGuardar = { preench, notas, rotina -> tvm.guardarTreino(modal.p, preench, notas, rotina) },
            onFechar = fechar,
        )
        Modal.Inicio -> {
            val t = tvm.atual
            if (t == null) fechar() else FolhaInicio(t.inicio, onEscolher = { tvm.mudarInicio(it) }, onFechar = fechar)
        }
    }
}
