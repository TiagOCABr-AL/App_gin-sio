package pt.bigorna.app.ui.treino

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.bigorna.app.ui.comp.AspetoNumero
import pt.bigorna.app.ui.comp.CampoNumero
import pt.bigorna.app.ui.comp.CirculoCheck
import pt.bigorna.app.ui.comp.CirculoMini
import pt.bigorna.app.ui.comp.CirculoSerie
import pt.bigorna.app.ui.comp.EtiquetaPR
import pt.bigorna.app.ui.comp.Moldura
import pt.bigorna.app.ui.comp.Parte
import pt.bigorna.app.ui.comp.caixaExercicio
import pt.bigorna.app.ui.nav.semDeslizarSecoes
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.Duracoes
import pt.bigorna.app.ui.tema.misturar
import pt.bigorna.core.biblioteca.TiposEx
import pt.bigorna.core.modelo.CampoSerie
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.util.Constantes
import pt.bigorna.core.util.Num

/** Largura da coluna "Série" (círculo de 32 + 2 dp de cada lado). */
private val LARG_SERIE = 36.dp
/** Largura da coluna do ✓ (círculo de 40 numa área de 44). */
private val LARG_CHECK = 44.dp
/** Largura máxima de um campo numérico. */
private val MAX_CAMPO = 84.dp
/** Peso da coluna "Anterior" face a cada campo (1). */
private const val PESO_ANTERIOR = 1.25f

/** Margem de dentro da caixa de um exercício (com barra de superset, mais 4 dp do lado dela). */
internal fun margemCaixa(m: Moldura): Dp = if (m.ss != null) 16.dp else 12.dp

/** Margens da tabela de séries dentro da caixa. */
private fun margensTabela(m: Moldura) = PaddingValues(start = margemCaixa(m) - 4.dp, end = 8.dp)

/** Linha de 1 dp em baixo (as "linhas pautadas" da tabela). */
private fun Modifier.linhaEmBaixo(cor: androidx.compose.ui.graphics.Color): Modifier = drawBehind {
    val e = 1.dp.toPx()
    drawRect(cor, Offset(0f, size.height - e), Size(size.width, e))
}

/** Grelha comum ao cabeçalho e às linhas: Série | Anterior | campos | ✓. */
@Composable
private fun GrelhaSerie(
    nCampos: Int,
    modifier: Modifier = Modifier,
    serie: @Composable () -> Unit,
    anterior: @Composable RowScope.() -> Unit,
    campo: @Composable (Int) -> Unit,
    check: @Composable () -> Unit,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(LARG_SERIE), contentAlignment = Alignment.Center) { serie() }
        Row(
            Modifier.weight(PESO_ANTERIOR).padding(start = 4.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = anterior,
        )
        for (k in 0 until nCampos) {
            Box(Modifier.weight(1f).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.widthIn(max = MAX_CAMPO).fillMaxWidth(), contentAlignment = Alignment.Center) { campo(k) }
            }
        }
        Box(Modifier.width(LARG_CHECK), contentAlignment = Alignment.Center) { check() }
    }
}

/** Cabeçalho da tabela: "Série", "Anterior", colunas do tipo (Mono 11 sub), linha de 1 dp em baixo. */
@Composable
internal fun CabecalhoTabela(cabecalhos: List<String>, m: Moldura) {
    val c = Bigorna.cores
    val estilo = Bigorna.letra.monoCabecalho
    GrelhaSerie(
        nCampos = cabecalhos.size,
        modifier = Modifier.linhaEmBaixo(c.linha).padding(margensTabela(m)).padding(vertical = 8.dp),
        serie = { Text("Série", style = estilo, color = c.sub, maxLines = 1) },
        anterior = { Text("Anterior", style = estilo, color = c.sub, maxLines = 1) },
        campo = { k -> Text(cabecalhos[k], style = estilo, color = c.sub, textAlign = TextAlign.Center, maxLines = 1) },
        check = { },
    )
}

/**
 * Uma série (spec 02 §5.4, design §5.7): círculo do nº (toque → menu do tipo), "Anterior" (toque = usar anterior;
 * etiqueta PR), campos numéricos com placeholders e IME "Seguinte", ✓ e linha extra (RPE / nota).
 */
@Composable
internal fun LinhaSerieUi(
    l: UiLinha,
    tvm: TreinoViewModel,
    onMarcar: (Int, Int) -> Unit,
    onMaisOpcoes: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Bigorna.cores
    val linha = l.linha
    val feita = l.feita
    val fundo by animateColorAsState(if (feita) misturar(c.acc, 0.09f, c.sup) else c.sup, tween(Duracoes.ESTADO), label = "feita")
    Column(modifier.caixaExercicio(l.moldura, Parte.Meio, fundo).semDeslizarSecoes()) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (l.ultima) Modifier else Modifier.linhaEmBaixo(c.linha))
                .padding(margensTabela(l.moldura))
                .padding(vertical = 8.dp),
        ) {
            GrelhaSerie(
                nCampos = l.colunas.size,
                serie = {
                    CelulaSerie(
                        rotulo = linha.rotulo,
                        tipo = linha.serie.tipo,
                        feita = feita,
                        descricao = linha.descricao,
                        onTipo = { tvm.mudarTipoSerie(l.i, l.j, it) },
                        onMais = { onMaisOpcoes(l.i, l.j) },
                    )
                },
                anterior = {
                    Row(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(Canto)
                            .clickable(
                                enabled = linha.anterior != null,
                                onClickLabel = "Usar anterior",
                                role = Role.Button,
                            ) { tvm.usarAnterior(l.i, l.j) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            linha.textoAnterior,
                            style = Bigorna.letra.monoAnterior,
                            color = c.sub,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (linha.recorde) EtiquetaPR()
                    }
                },
                campo = { k ->
                    val campo = l.colunas[k]
                    CampoSerieUi(
                        tvm = tvm,
                        i = l.i,
                        j = l.j,
                        campo = campo,
                        cabecalho = l.cabecalhos[k],
                        placeholder = linha.placeholders[campo]?.let { Num.fmtN(it) },
                        feita = feita,
                    )
                },
                check = { CirculoCheck(feita = feita, onClick = { onMarcar(l.i, l.j) }) },
            )
            if (linha.extra.isNotEmpty()) {
                Text(
                    linha.extra,
                    style = Bigorna.letra.monoAnterior,
                    color = c.sub,
                    modifier = Modifier.padding(start = LARG_SERIE + 4.dp, top = 2.dp),
                )
            }
        }
    }
}

/** Campo numérico de uma série: o texto é lido de forma síncrona do ViewModel (a escrita nunca salta). */
@Composable
private fun CampoSerieUi(
    tvm: TreinoViewModel,
    i: Int,
    j: Int,
    campo: CampoSerie,
    cabecalho: String,
    placeholder: String?,
    feita: Boolean,
) {
    val texto by remember(tvm, i, j, campo) { derivedStateOf { tvm.textoCampo(i, j, campo) } }
    CampoNumero(
        valor = texto,
        onValor = { tvm.definirValor(i, j, campo, it) },
        modifier = Modifier.fillMaxWidth(),
        placeholder = placeholder,
        decimal = !TiposEx.inteiro(campo),
        aspeto = AspetoNumero.Serie,
        feita = feita,
        descricao = "$cabecalho da série ${j + 1}",
    )
}

/** Círculo da série com o menu rápido do tipo (popup ancorado, design §5.5). */
@Composable
private fun CelulaSerie(
    rotulo: String,
    tipo: TipoSerie,
    feita: Boolean,
    descricao: String,
    onTipo: (TipoSerie) -> Unit,
    onMais: () -> Unit,
) {
    var aberto by remember { mutableStateOf(false) }
    Box {
        CirculoSerie(texto = rotulo, tipo = tipo, feita = feita, descricao = descricao, onClick = { aberto = true })
        MenuTipoSerie(
            aberto = aberto,
            atual = tipo,
            onEscolher = { aberto = false; if (it != tipo) onTipo(it) },
            onMais = { aberto = false; onMais() },
            onFechar = { aberto = false },
        )
    }
}

/** Popup do tipo de série: 1 Normal, A Aquecimento, F Até à falha, D Drop set, "Mais opções…". */
@Composable
private fun MenuTipoSerie(
    aberto: Boolean,
    atual: TipoSerie,
    onEscolher: (TipoSerie) -> Unit,
    onMais: () -> Unit,
    onFechar: () -> Unit,
) {
    val c = Bigorna.cores
    DropdownMenu(
        expanded = aberto,
        onDismissRequest = onFechar,
        offset = DpOffset(0.dp, 4.dp),
        modifier = Modifier.widthIn(min = 200.dp).padding(horizontal = 6.dp),
        shape = Canto,
        containerColor = c.sup,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, c.linha),
    ) {
        Constantes.NOME_SERIE.forEach { (t, nome) ->
            val sel = t == atual
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 42.dp)
                    .clip(Canto)
                    .background(if (sel) c.sup2 else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable(role = Role.Button) { onEscolher(t) }
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CirculoMini(if (t == TipoSerie.N) "1" else t.name, t)
                Text(
                    nome,
                    style = Bigorna.tipo.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    color = c.ink,
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .drawBehind { drawRect(c.linha, Offset.Zero, Size(size.width, 1.dp.toPx())) }
                .heightIn(min = 42.dp)
                .clickable(role = Role.Button) { onMais() }
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text("Mais opções…", style = Bigorna.tipo.bodyMedium, color = c.sub)
        }
    }
}
