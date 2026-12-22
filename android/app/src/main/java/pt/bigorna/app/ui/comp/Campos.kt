package pt.bigorna.app.ui.comp

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.BigornaTema
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.Duracoes

/** Rótulo de campo (`.rotulo`): 14 sp sub, 16 dp acima, 8 dp abaixo. */
@Composable
fun Rotulo(texto: String, modifier: Modifier = Modifier) {
    Text(texto, style = Bigorna.tipo.labelMedium, color = Bigorna.cores.sub, modifier = modifier.padding(top = 16.dp, bottom = 8.dp))
}

/** Ajuda por baixo do campo (`.dica-campo`): 13 sp sub, 6 dp acima. */
@Composable
fun DicaCampo(texto: String, modifier: Modifier = Modifier, cor: Color = Bigorna.cores.sub) {
    Text(texto, style = Bigorna.tipo.bodySmall, color = cor, modifier = modifier.padding(top = 6.dp))
}

/** Moldura comum dos campos `.entrada`: 44 dp, cantos 2, contorno linha (acc com foco), fundo sup. */
@Composable
private fun MolduraEntrada(
    focado: Boolean,
    vazio: Boolean,
    placeholder: String?,
    estilo: TextStyle,
    linhas: Int,
    fim: (@Composable () -> Unit)?,
    campo: @Composable () -> Unit,
) {
    val c = Bigorna.cores
    val borda by animateColorAsState(if (focado) c.acc else c.linha, tween(Duracoes.ESTADO), label = "borda")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(Canto)
            .background(c.sup)
            .border(1.dp, borda, Canto)
            .padding(start = 12.dp, end = if (fim != null) 0.dp else 12.dp),
        verticalAlignment = if (linhas > 1) Alignment.Top else Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
            if (vazio && placeholder != null) {
                Text(placeholder, style = estilo, color = c.sub, maxLines = linhas, overflow = TextOverflow.Ellipsis)
            }
            campo()
        }
        fim?.invoke()
    }
}

/**
 * Campo de texto (`.entrada`): 44 dp, contorno 1 dp linha → acc com foco, fundo sup, 16 sp ink.
 *
 * @param rotulo se não null, desenha um [Rotulo] por cima.
 * @param maximo limite de caracteres (corta o excesso).
 * @param linhas > 1 = campo de várias linhas (textarea) com essa altura mínima em linhas.
 */
@Composable
fun CampoTexto(
    valor: String,
    onValor: (String) -> Unit,
    modifier: Modifier = Modifier,
    rotulo: String? = null,
    placeholder: String? = null,
    maximo: Int = Int.MAX_VALUE,
    linhas: Int = 1,
    ativo: Boolean = true,
    teclado: KeyboardOptions = KeyboardOptions(imeAction = if (linhas > 1) ImeAction.Default else ImeAction.Next),
    acoesTeclado: KeyboardActions = KeyboardActions.Default,
    transformacao: VisualTransformation = VisualTransformation.None,
    fim: (@Composable () -> Unit)? = null,
    estilo: TextStyle = Bigorna.tipo.bodyLarge,
) {
    val c = Bigorna.cores
    val interacao = remember { MutableInteractionSource() }
    val focado by interacao.collectIsFocusedAsState()
    Column(modifier) {
        if (rotulo != null) Rotulo(rotulo)
        BasicTextField(
            value = valor,
            onValueChange = { onValor(if (it.length > maximo) it.take(maximo) else it) },
            enabled = ativo,
            singleLine = linhas == 1,
            minLines = linhas,
            textStyle = estilo.copy(color = c.ink),
            keyboardOptions = teclado,
            keyboardActions = acoesTeclado,
            visualTransformation = transformacao,
            interactionSource = interacao,
            cursorBrush = SolidColor(c.acc),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { campo ->
                MolduraEntrada(focado, valor.isEmpty(), placeholder, estilo, linhas, fim, campo)
            },
        )
    }
}

/** Como [CampoTexto] mas com [TextFieldValue] (controlo do cursor/seleção). Sem rótulo. */
@Composable
fun CampoTextoValor(
    valor: TextFieldValue,
    onValor: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    linhas: Int = 1,
    teclado: KeyboardOptions = KeyboardOptions.Default,
    acoesTeclado: KeyboardActions = KeyboardActions.Default,
    estilo: TextStyle = Bigorna.tipo.bodyLarge,
) {
    val c = Bigorna.cores
    val interacao = remember { MutableInteractionSource() }
    val focado by interacao.collectIsFocusedAsState()
    BasicTextField(
        value = valor,
        onValueChange = onValor,
        singleLine = linhas == 1,
        minLines = linhas,
        textStyle = estilo.copy(color = c.ink),
        keyboardOptions = teclado,
        keyboardActions = acoesTeclado,
        interactionSource = interacao,
        cursorBrush = SolidColor(c.acc),
        modifier = modifier,
        decorationBox = { campo ->
            MolduraEntrada(focado, valor.text.isEmpty(), placeholder, estilo, linhas, null, campo)
        },
    )
}

/**
 * Palavra-passe com botão olho (48 dp, ícone 22, sub) para mostrar/esconder.
 * Descrições: "Mostrar palavra-passe" / "Esconder palavra-passe".
 */
@Composable
fun CampoSenha(
    valor: String,
    onValor: (String) -> Unit,
    modifier: Modifier = Modifier,
    rotulo: String? = null,
    teclado: KeyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
    acoesTeclado: KeyboardActions = KeyboardActions.Default,
) {
    var ver by remember { mutableStateOf(false) }
    CampoTexto(
        valor = valor,
        onValor = onValor,
        modifier = modifier,
        rotulo = rotulo,
        teclado = teclado,
        acoesTeclado = acoesTeclado,
        transformacao = if (ver) VisualTransformation.None else PasswordVisualTransformation(),
        fim = {
            BotaoIcone(
                icone = if (ver) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                descricao = if (ver) "Esconder palavra-passe" else "Mostrar palavra-passe",
                onClick = { ver = !ver },
                tamanhoIcone = 22.dp,
                toque = 44.dp,
            )
        },
    )
}

/** Aspeto de um [CampoNumero]. */
enum class AspetoNumero {
    /** Campo da tabela de séries (`.campo`): fundo sup2, Mono 500 18 centrado, sem contorno visível. */
    Serie,
    /** Campo de formulário (`.entrada`) com Mono 500 18, alinhado à esquerda. */
    Formulario,
}

/**
 * Filtra o texto de um campo numérico: só dígitos e (se [decimal]) UM separador ("," ou "."), até [maximo]
 * caracteres. Mantém o que o utilizador escreveu (vírgula ou ponto); converter com `Num.ler` do core.
 */
fun filtrarNumero(texto: String, decimal: Boolean, maximo: Int = 7): String {
    val sb = StringBuilder()
    var sep = false
    for (ch in texto) {
        when {
            ch.isDigit() -> sb.append(ch)
            decimal && (ch == ',' || ch == '.') && !sep -> { sep = true; sb.append(',') }
        }
        if (sb.length >= maximo) break
    }
    return sb.toString()
}

/**
 * Campo numérico (kg, reps, seg, km, min, medidas): aceita vírgula decimal, letra Mono, teclado numérico e
 * ação "Seguinte" (IME Next) por defeito.
 *
 * O valor é texto (como escrito); o ecrã converte com `Num.ler(texto)`. Um "." é trocado por ",".
 *
 * Aspeto [AspetoNumero.Serie] (spec §5.7): fundo sup2, cantos 2, 44 dp de altura, Mono 500 18 centrado;
 * com foco → fundo sup e contorno acc; [feita] → fundo transparente com contorno linha.
 * O [placeholder] (valor anterior / objetivo) aparece em ink a 62 %.
 *
 * @param decimal aceita casas decimais (kg, km, min); false para reps/seg.
 * @param descricao a11y, ex.: "kg da série 2".
 */
@Composable
fun CampoNumero(
    valor: String,
    onValor: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    decimal: Boolean = true,
    aspeto: AspetoNumero = AspetoNumero.Serie,
    feita: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    acoesTeclado: KeyboardActions = KeyboardActions.Default,
    descricao: String? = null,
    maximo: Int = 7,
    altura: Dp = 44.dp,
) {
    val c = Bigorna.cores
    val interacao = remember { MutableInteractionSource() }
    val focado by interacao.collectIsFocusedAsState()
    val serie = aspeto == AspetoNumero.Serie
    val fundo by animateColorAsState(
        when {
            !serie -> c.sup
            focado -> c.sup
            feita -> Color.Transparent
            else -> c.sup2
        },
        tween(Duracoes.ESTADO), label = "fundo",
    )
    val borda by animateColorAsState(
        when {
            focado -> c.acc
            serie && !feita -> Color.Transparent
            else -> c.linha
        },
        tween(Duracoes.ESTADO), label = "borda",
    )
    val estilo = Bigorna.letra.monoCampo.copy(
        color = c.ink,
        textAlign = if (serie) TextAlign.Center else TextAlign.Start,
    )
    BasicTextField(
        value = valor,
        onValueChange = { onValor(filtrarNumero(it, decimal, maximo)) },
        singleLine = true,
        textStyle = estilo,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
            imeAction = imeAction,
        ),
        keyboardActions = acoesTeclado,
        interactionSource = interacao,
        cursorBrush = SolidColor(c.acc),
        modifier = modifier
            .heightIn(min = altura)
            .then(if (descricao != null) Modifier.semantics { contentDescription = descricao } else Modifier),
        decorationBox = { campo ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = altura)
                    .clip(Canto)
                    .background(fundo)
                    .border(1.dp, borda, Canto)
                    .padding(horizontal = if (serie) 4.dp else 12.dp),
                contentAlignment = if (serie) Alignment.Center else Alignment.CenterStart,
            ) {
                if (valor.isEmpty() && placeholder != null) {
                    Text(placeholder, style = estilo.copy(color = c.placeholder), maxLines = 1, modifier = Modifier.fillMaxWidth())
                }
                campo()
            }
        },
    )
}

/**
 * Seletor (`select`): parece um campo `.entrada` com seta; abre um menu suspenso.
 *
 * @param opcoes valores possíveis; [texto] dá o rótulo de cada um.
 */
@Composable
fun <T> Seletor(
    valor: T,
    opcoes: List<T>,
    texto: (T) -> String,
    onEscolher: (T) -> Unit,
    modifier: Modifier = Modifier,
    rotulo: String? = null,
) {
    val c = Bigorna.cores
    var aberto by remember { mutableStateOf(false) }
    Column(modifier) {
        if (rotulo != null) Rotulo(rotulo)
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clip(Canto)
                    .background(c.sup)
                    .border(1.dp, if (aberto) c.acc else c.linha, Canto)
                    .clickable(role = Role.DropdownList, onClickLabel = rotulo) { aberto = true }
                    .padding(start = 12.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    texto(valor), style = Bigorna.tipo.bodyLarge, color = c.ink, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = c.sub, modifier = Modifier.size(20.dp))
            }
            DropdownMenu(
                expanded = aberto,
                onDismissRequest = { aberto = false },
                modifier = Modifier.background(c.sup),
            ) {
                opcoes.forEach { o ->
                    val sel = o == valor
                    DropdownMenuItem(
                        text = {
                            Text(
                                texto(o),
                                style = Bigorna.tipo.bodyLarge.copy(fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal),
                                color = if (sel) c.acc else c.ink,
                            )
                        },
                        onClick = { aberto = false; onEscolher(o) },
                        modifier = if (sel) Modifier.background(c.accF) else Modifier,
                        colors = MenuDefaults.itemColors(textColor = c.ink),
                    )
                }
            }
        }
    }
}

/**
 * Linha com interruptor (definições): texto + descrição opcional (meta) à esquerda, `Switch` em acc à direita.
 * A linha inteira é tocável (mín. 44 dp).
 */
@Composable
fun Interruptor(
    texto: String,
    ligado: Boolean,
    onMudar: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    descricao: String? = null,
    ativo: Boolean = true,
) {
    val c = Bigorna.cores
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .toggleable(value = ligado, enabled = ativo, role = Role.Switch, onValueChange = onMudar)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(texto, style = Bigorna.tipo.bodyLarge, color = c.ink)
            if (descricao != null) {
                Text(descricao, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 4.dp))
            }
        }
        Switch(
            checked = ligado,
            onCheckedChange = null,
            enabled = ativo,
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.accInk,
                checkedTrackColor = c.acc,
                checkedBorderColor = c.acc,
                uncheckedThumbColor = c.neutro,
                uncheckedTrackColor = c.sup2,
                uncheckedBorderColor = c.neutro,
            ),
        )
    }
}

/**
 * Opção com caixa de verificação (`.opcao`): caixa 20 dp em acc, texto e descrição (meta); linha mín. 44 dp.
 */
@Composable
fun CaixaOpcao(
    texto: String,
    marcada: Boolean,
    onMudar: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    descricao: String? = null,
) {
    val c = Bigorna.cores
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .toggleable(value = marcada, role = Role.Checkbox, onValueChange = onMudar)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(
            checked = marcada,
            onCheckedChange = null,
            modifier = Modifier.size(20.dp),
            colors = CheckboxDefaults.colors(checkedColor = c.acc, uncheckedColor = c.neutro, checkmarkColor = c.accInk),
        )
        Column(Modifier.weight(1f)) {
            Text(texto, style = Bigorna.tipo.bodyLarge.copy(lineHeight = 22.sp), color = c.ink)
            if (descricao != null) {
                Text(descricao, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/**
 * Abas segmentadas (`.tabs`): trilho sup2 (padding 2, gap 2), itens 32 dp, 14 sp sub; selecionado → fundo ink,
 * texto bg, 500. Faz scroll horizontal se não couber. Usado em Tema, métrica de gráficos, Entrar/Criar conta.
 * (Também desliga o deslizar entre secções por cima dele, porque consome o gesto horizontal quando faz scroll.)
 */
@Composable
fun Segmentos(
    opcoes: List<String>,
    selecionado: Int,
    onEscolher: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Bigorna.cores
    Row(
        modifier
            .clip(Canto)
            .background(c.sup2)
            .horizontalScroll(rememberScrollState())
            .padding(2.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        opcoes.forEachIndexed { i, t ->
            val sel = i == selecionado
            val fundo by animateColorAsState(if (sel) c.ink else Color.Transparent, tween(Duracoes.ESTADO), label = "fundo")
            val cor by animateColorAsState(if (sel) c.bg else c.sub, tween(Duracoes.ESTADO), label = "cor")
            Box(
                Modifier
                    .heightIn(min = 32.dp)
                    .clip(Canto)
                    .background(fundo)
                    .selectable(selected = sel, role = Role.Tab, onClick = { onEscolher(i) })
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    t,
                    style = Bigorna.tipo.labelMedium.copy(fontWeight = if (sel) FontWeight.Medium else FontWeight.Normal),
                    color = cor,
                    maxLines = 1,
                )
            }
        }
    }
}

@Preview(widthDp = 380)
@Composable
private fun PreCampos() = BigornaTema(escuro = false) {
    Column(Modifier.background(Bigorna.cores.bg).padding(16.dp)) {
        CampoTexto("", {}, rotulo = "Nome", placeholder = "Ex.: Pernas")
        CampoSenha("segredo", {}, rotulo = "Palavra-passe")
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CampoNumero("15", {}, Modifier.weight(1f), feita = true)
            CampoNumero("", {}, Modifier.weight(1f), placeholder = "10,5")
            CampoNumero("", {}, Modifier.weight(1f), placeholder = "8", decimal = false)
        }
        Seletor("Peito", listOf("Peito", "Costas", "Pernas"), { it }, {}, rotulo = "Grupo muscular")
        Interruptor("Manter o ecrã ligado", true, {}, descricao = "Durante o treino")
        CaixaOpcao("Marcar as preenchidas como feitas", false, {})
        Segmentos(listOf("Automático", "Claro", "Escuro"), 0, {})
    }
}
