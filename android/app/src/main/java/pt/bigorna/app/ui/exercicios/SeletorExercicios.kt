package pt.bigorna.app.ui.exercicios

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.comp.Bolinha
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.comp.CampoTexto
import pt.bigorna.app.ui.comp.RegistarModal
import pt.bigorna.app.ui.comp.Seletor
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.CantoFolha
import pt.bigorna.app.ui.tema.Cromo
import pt.bigorna.app.ui.tema.Duracoes
import pt.bigorna.app.ui.tema.maiusculas
import pt.bigorna.core.biblioteca.Biblioteca
import pt.bigorna.core.modelo.Exercicio

/**
 * Seletor de exercícios (spec 02 §7.1): folha alta com "Fechar", "Escolher exercício", pesquisa sem acentos,
 * filtros "Músculos" / "Equipamento", "+ Criar exercício novo" e a lista ordenada por uso recente
 * (`Catalogo.pesquisar`).
 *
 * - [multiplo]: tocar alterna a seleção (nº de ordem à direita) e o botão "Adicionar" / "Adicionar {n} exercícios"
 *   devolve os ids pela ordem de seleção.
 * - Escolha única (trocar): tocar devolve logo `[id]`.
 * - "+ Criar exercício novo" abre o [FormularioExercicio]; na escolha única o exercício criado é devolvido; na múltipla
 *   (ou se cancelar) o seletor volta a abrir (a seleção perde-se).
 *
 * [onFechar] é chamado sempre que o seletor fecha; [onEscolher] logo a seguir, só quando houve escolha.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeletorExercicios(
    vm: AppViewModel,
    multiplo: Boolean,
    onEscolher: (List<String>) -> Unit,
    onFechar: () -> Unit,
) {
    var aCriar by remember { mutableStateOf(false) }
    if (aCriar) {
        FormularioExercicio(
            vm = vm,
            existente = null,
            onGuardado = { ex ->
                if (!multiplo) {
                    onFechar()
                    onEscolher(listOf(ex.id))
                }
            },
            onFechar = { aCriar = false },
        )
        return
    }

    RegistarModal()
    val estado = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val escopo = rememberCoroutineScope()
    val c = Bigorna.cores
    val d by vm.derivados.collectAsStateWithLifecycle()
    var pesquisa by rememberSaveable { mutableStateOf("") }
    var grupo by rememberSaveable { mutableStateOf("") }
    var equip by rememberSaveable { mutableStateOf("") }
    val selecao = remember { mutableStateListOf<String>() }
    val catalogo = d.catalogo
    val treinos = d.estado.treinos
    val lista by produceState(initialValue = emptyList<Exercicio>(), catalogo, treinos, pesquisa, grupo, equip) {
        value = withContext(Dispatchers.Default) { catalogo.pesquisar(pesquisa, grupo, equip, treinos) }
    }

    fun fecharEntao(depois: () -> Unit) {
        escopo.launch { estado.hide() }.invokeOnCompletion { depois() }
    }

    ModalBottomSheet(
        onDismissRequest = onFechar,
        sheetState = estado,
        sheetMaxWidth = 560.dp,
        shape = CantoFolha,
        containerColor = c.sup,
        contentColor = c.ink,
        scrimColor = Cromo.veu,
        dragHandle = null,
        sheetGesturesEnabled = false,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .imePadding()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    maiusculas("Escolher exercício"),
                    style = Bigorna.tipo.headlineSmall,
                    color = c.ink,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                BotaoTexto("Fechar", { fecharEntao(onFechar) })
            }
            CampoTexto(
                valor = pesquisa,
                onValor = { pesquisa = it },
                placeholder = "Procurar",
                maximo = 60,
                teclado = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.padding(top = 12.dp),
            )
            FiltrosExercicios(grupo, equip, { grupo = it }, { equip = it }, Modifier.padding(top = 8.dp))
            BotaoTexto(
                "+ Criar exercício novo",
                { fecharEntao { aCriar = true } },
                modifier = Modifier.padding(top = 4.dp),
            )
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if (lista.isEmpty()) {
                    item("vazio") {
                        Text(
                            "Nenhum exercício encontrado",
                            style = Bigorna.tipo.bodyLarge,
                            color = c.sub,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
                items(lista, key = { it.id }, contentType = { "ex" }) { ex ->
                    val ordem = if (multiplo) selecao.indexOf(ex.id) else -1
                    LinhaExercicio(
                        ex = ex,
                        selecionada = ordem >= 0,
                        numero = if (ordem >= 0) ordem + 1 else null,
                        onClick = {
                            if (multiplo) {
                                if (!selecao.remove(ex.id)) selecao.add(ex.id)
                            } else {
                                fecharEntao { onFechar(); onEscolher(listOf(ex.id)) }
                            }
                        },
                    )
                }
            }
            if (multiplo) {
                val n = selecao.size
                BotaoPrimario(
                    if (n > 1) "Adicionar $n exercícios" else "Adicionar",
                    {
                        val ids = selecao.toList()
                        fecharEntao { onFechar(); onEscolher(ids) }
                    },
                    ativo = n > 0,
                    larga = true,
                    modifier = Modifier.padding(top = 12.dp, bottom = 16.dp).navigationBarsPadding(),
                )
            } else {
                androidx.compose.foundation.layout.Spacer(Modifier.navigationBarsPadding().padding(bottom = 8.dp))
            }
        }
    }
}

/** Filtros "Músculos" e "Equipamento" ("" = todos). */
@Composable
internal fun FiltrosExercicios(
    grupo: String,
    equip: String,
    onGrupo: (String) -> Unit,
    onEquip: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Seletor(
            valor = grupo,
            opcoes = remember { listOf("") + Biblioteca.GRUPOS },
            texto = { it.ifEmpty { "Músculos" } },
            onEscolher = onGrupo,
            modifier = Modifier.weight(1f),
        )
        Seletor(
            valor = equip,
            opcoes = remember { listOf("") + Biblioteca.EQUIPAMENTOS },
            texto = { it.ifEmpty { "Equipamento" } },
            onEscolher = onEquip,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Linha de exercício (`.esc-lista`, design §5.16): quadrado com as 2 primeiras letras do grupo, nome e
 * `"{grupo} · {equip}"` (+ `" · criado por ti"`); selecionada → fundo accF, quadrado acc; [numero] à direita.
 */
@Composable
internal fun LinhaExercicio(
    ex: Exercicio,
    selecionada: Boolean,
    numero: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Bigorna.cores
    val fundo by animateColorAsState(if (selecionada) c.accF else Color.Transparent, tween(Duracoes.ESTADO), label = "fundo")
    val meta = remember(ex) { "${ex.grupo} · ${ex.equip}" + if (!ex.base) " · criado por ti" else "" }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(fundo)
            .drawBehind {
                val e = 1.dp.toPx()
                drawRect(c.linha, Offset(0f, size.height - e), Size(size.width, e))
            }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selecionada }
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Bolinha(ex.grupo.take(2), selecionada = selecionada)
        Column(Modifier.weight(1f)) {
            Text(ex.nome, style = Bigorna.tipo.bodyLarge, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(meta, style = Bigorna.tipo.bodyMedium, color = c.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (numero != null) {
            Text(numero.toString(), style = Bigorna.letra.monoSerie, color = c.acc, modifier = Modifier.padding(end = 8.dp))
        }
    }
}
