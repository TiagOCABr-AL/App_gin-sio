package pt.bigorna.app.ui.comp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.CantoFolha
import pt.bigorna.app.ui.tema.Cromo
import pt.bigorna.app.ui.tema.maiusculas

/**
 * Conta as folhas/diálogos abertos. A [pt.bigorna.app.ui.nav.Raiz] usa-a para desligar o deslizar entre secções
 * e o "voltar" da navegação enquanto há um modal aberto. As folhas deste ficheiro registam-se sozinhas; um
 * modal feito à mão pode usar [RegistarModal].
 */
@Stable
class ModaisAbertos {
    var quantos by mutableIntStateOf(0)
        internal set
    val algum: Boolean get() = quantos > 0
}

val LocalModaisAbertos = staticCompositionLocalOf { ModaisAbertos() }

/** Regista um modal como aberto enquanto este composable estiver na composição. */
@Composable
fun RegistarModal() {
    val modais = LocalModaisAbertos.current
    DisposableEffect(modais) {
        modais.quantos++
        onDispose { modais.quantos-- }
    }
}

/**
 * Âmbito do conteúdo de uma [FolhaBigorna]: [fechar] anima a saída e, no fim, chama `onFechar` e depois
 * [depois] (útil para abrir outro modal só quando este já fechou — "um modal de cada vez").
 */
@Stable
interface FolhaScope : ColumnScope {
    fun fechar(depois: (() -> Unit)? = null)
}

/**
 * Folha de baixo (`.modal` + `.caixa`, spec §5.14): fundo sup, cantos de cima 14 dp, véu rgba(10,9,8,.6),
 * sem pega, padding 24/16/24 + barra de sistema, conteúdo com scroll e acima do teclado.
 *
 * O "voltar" do sistema e o toque no véu cancelam (chamam [onFechar]). Para fechar a partir de um botão
 * usar `fechar()` do [FolhaScope] (anima a saída).
 *
 * Uso típico: `if (aberto) FolhaBigorna(onFechar = { aberto = false }, titulo = "Descanso") { ... }`.
 *
 * @param titulo h2 (Chakra 22 maiúsculas) com 12 dp por baixo; null = sem título.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolhaBigorna(
    onFechar: () -> Unit,
    titulo: String? = null,
    modifier: Modifier = Modifier,
    conteudo: @Composable FolhaScope.() -> Unit,
) {
    RegistarModal()
    val estado = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val c = Bigorna.cores
    ModalBottomSheet(
        onDismissRequest = onFechar,
        sheetState = estado,
        sheetMaxWidth = 560.dp,
        shape = CantoFolha,
        containerColor = c.sup,
        contentColor = c.ink,
        scrimColor = Cromo.veu,
        dragHandle = null,
    ) {
        Column(
            modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 24.dp),
        ) {
            val ambito = remember(this, estado) {
                object : FolhaScope, ColumnScope by this {
                    /** Um toque duplo num botão não pode correr a ação duas vezes (ex.: remover duas séries). */
                    private var aFechar = false

                    override fun fechar(depois: (() -> Unit)?) {
                        if (aFechar) return
                        aFechar = true
                        scope.launch { estado.hide() }.invokeOnCompletion {
                            if (!estado.isVisible) {
                                onFechar()
                                depois?.invoke()
                            } else {
                                aFechar = false
                            }
                        }
                    }
                }
            }
            if (titulo != null) {
                Text(
                    maiusculas(titulo),
                    style = Bigorna.tipo.headlineSmall,
                    color = c.ink,
                    modifier = Modifier.padding(bottom = 12.dp).semantics { heading() },
                )
            }
            ambito.conteudo()
        }
    }
}

/**
 * Linha de botões do rodapé de uma folha: alinhada à direita, gap 8, 14 dp acima. [perigo] (ex.: "Apagar")
 * fica encostado à esquerda.
 */
@Composable
fun RodapeFolha(
    modifier: Modifier = Modifier,
    perigo: (@Composable () -> Unit)? = null,
    botoes: @Composable () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (perigo != null) {
            perigo()
            Spacer(Modifier.weight(1f))
        }
        botoes()
    }
}

/** Uma opção de [MenuOpcoes]. [perigo] = texto vermelho (ex.: "Remover exercício"). */
@Immutable
data class Opcao(val texto: String, val perigo: Boolean = false, val acao: () -> Unit)

/**
 * Menu "•••" (`opcoes(titulo, lista)`): título h2, lista vertical de botões de largura total (gap 12, 32 dp
 * abaixo do título) e "Cancelar" no fim. Tocar numa opção fecha a folha e SÓ DEPOIS corre a ação (pode abrir
 * outro modal com segurança). Cancelar / voltar / véu chamam só [onFechar].
 */
@Composable
fun MenuOpcoes(titulo: String, opcoes: List<Opcao>, onFechar: () -> Unit) {
    FolhaBigorna(onFechar = onFechar, titulo = titulo) {
        val folha = this
        Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            opcoes.forEach { o ->
                BotaoBigorna(
                    texto = o.texto,
                    onClick = { folha.fechar(o.acao) },
                    variante = if (o.perigo) VarianteBotao.PerigoContorno else VarianteBotao.Secundario,
                    larga = true,
                )
            }
            BotaoTexto("Cancelar", onClick = { folha.fechar() }, larga = true)
        }
    }
}

/**
 * Diálogo de confirmação (`confirmar(texto, sim, perigo)`): texto 17 sp e botões "Cancelar" + [confirmar]
 * (perigo → texto vermelho; senão primário). Mostrado como folha de baixo, como na web.
 *
 * Para um simples alerta, passar [cancelar] = null e [confirmar] = "OK".
 *
 * @param onConfirmar corre depois de a folha fechar.
 * @param onFechar chamado sempre que fecha (confirmar, cancelar, voltar, véu).
 */
@Composable
fun Dialogo(
    texto: String,
    onConfirmar: () -> Unit,
    onFechar: () -> Unit,
    confirmar: String = "Confirmar",
    perigo: Boolean = true,
    titulo: String? = null,
    cancelar: String? = "Cancelar",
) {
    FolhaBigorna(onFechar = onFechar, titulo = titulo) {
        Text(
            texto,
            style = Bigorna.tipo.bodyLarge.copy(fontSize = 17.sp, lineHeight = 25.sp),
            color = Bigorna.cores.ink,
            modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
        )
        RodapeFolha {
            if (cancelar != null) BotaoTexto(cancelar, onClick = { fechar() })
            BotaoBigorna(
                confirmar,
                onClick = { fechar(onConfirmar) },
                variante = if (perigo) VarianteBotao.PerigoContorno else VarianteBotao.Primario,
            )
        }
    }
}

/**
 * Pedir texto (`pedirTexto(titulo, valor)`): título, campo com foco e teclado abertos, máx. [maximo]
 * caracteres, "Cancelar"/"Guardar"; Enter = Guardar. Devolve o texto aparado (trim).
 *
 * @param multilinha campo de várias linhas (notas); Enter passa a mudar de linha.
 * @param onApagar se não null, mostra "Apagar" (vermelho) à esquerda (ex.: nota fixa existente).
 * @param descricao linha meta por baixo do título (ex.: "{nome} · aparece sempre que fizeres este exercício").
 */
@Composable
fun DialogoTexto(
    titulo: String,
    valorInicial: String,
    onGuardar: (String) -> Unit,
    onFechar: () -> Unit,
    maximo: Int = 200,
    placeholder: String? = null,
    multilinha: Boolean = false,
    descricao: String? = null,
    guardar: String = "Guardar",
    onApagar: (() -> Unit)? = null,
) {
    var valor by remember {
        mutableStateOf(TextFieldValue(valorInicial.take(maximo), selection = TextRange(valorInicial.length.coerceAtMost(maximo))))
    }
    val foco = remember { FocusRequester() }
    FolhaBigorna(onFechar = onFechar, titulo = titulo) {
        if (descricao != null) {
            Text(
                descricao, style = Bigorna.tipo.bodyMedium, color = Bigorna.cores.sub,
                modifier = Modifier.padding(top = 0.dp, bottom = 10.dp),
            )
        }
        val gravar = { fechar { onGuardar(valor.text.trim()) } }
        CampoTextoValor(
            valor = valor,
            onValor = { if (it.text.length <= maximo) valor = it },
            modifier = Modifier.fillMaxWidth().focusRequester(foco),
            placeholder = placeholder,
            linhas = if (multilinha) 4 else 1,
            teclado = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = if (multilinha) ImeAction.Default else ImeAction.Done,
            ),
            acoesTeclado = KeyboardActions(onDone = { gravar() }),
        )
        val botaoApagar: (@Composable () -> Unit)? =
            if (onApagar != null) {
                { BotaoPerigo("Apagar", onClick = { fechar(onApagar) }) }
            } else {
                null
            }
        RodapeFolha(perigo = botaoApagar) {
            BotaoTexto("Cancelar", onClick = { fechar() })
            BotaoPrimario(guardar, onClick = { gravar() })
        }
        val teclado = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) {
            // O campo já está na composição: pedir foco e abrir o teclado.
            try {
                foco.requestFocus()
                teclado?.show()
            } catch (_: IllegalStateException) {
                // O campo ainda não estava ligado: fica sem foco automático (o utilizador toca nele).
            }
        }
    }
}

/** Espaço vertical (atalho). */
@Composable
fun Espaco(altura: androidx.compose.ui.unit.Dp) = Spacer(Modifier.height(altura))
