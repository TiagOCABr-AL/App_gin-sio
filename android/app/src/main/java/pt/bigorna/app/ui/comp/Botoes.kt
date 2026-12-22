package pt.bigorna.app.ui.comp

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.BigornaTema
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.CoresBigorna
import pt.bigorna.app.ui.tema.Curvas
import pt.bigorna.app.ui.tema.Duracoes

/** Variantes de botão (spec 04-design §5.3). */
enum class VarianteBotao {
    /** `.btn.pri`: fundo acc, texto accInk. */
    Primario,
    /** `.btn` (por defeito): fundo sup, contorno linha, texto ink. */
    Secundario,
    /** `.btn.lig`: sem fundo nem contorno, texto ink; premido → sup2. */
    Texto,
    /** `.btn.lig.perigo`: como [Texto] mas com texto perigo ("Apagar"). */
    Perigo,
    /** `.btn.perigo` em listas de opções: como [Secundario] mas com texto perigo. */
    PerigoContorno,
    /** Botão "Começar" das rotinas: fundo acc 20 %, contorno acc 55 %, texto acc 85 %. Altura 48. */
    Comecar,
    /** Primário dentro de grelhas de cartões: fundo accF, sem contorno, texto acc 78 % + ink. */
    Grelha,
    /** "+ Adicionar série": sem fundo, texto sub 500, alinhado à esquerda; premido → texto acc. */
    Subtil,
    /** Botões da barra de descanso (sempre escuros): fundo/contorno #262422, texto #F1EDE6, Mono 500. */
    Cromo,
}

@Immutable
private data class CoresBotao(val fundo: Color, val borda: Color, val texto: Color)

private fun coresBotao(v: VarianteBotao, c: CoresBigorna, premido: Boolean): CoresBotao = when (v) {
    VarianteBotao.Primario -> CoresBotao(if (premido) c.primarioPremido else c.acc, if (premido) c.primarioPremido else c.acc, c.accInk)
    VarianteBotao.Secundario -> CoresBotao(if (premido) c.sup2 else c.sup, c.linha, c.ink)
    VarianteBotao.Texto -> CoresBotao(if (premido) c.sup2 else Color.Transparent, Color.Transparent, c.ink)
    VarianteBotao.Perigo -> CoresBotao(if (premido) c.sup2 else Color.Transparent, Color.Transparent, c.perigo)
    VarianteBotao.PerigoContorno -> CoresBotao(if (premido) c.sup2 else c.sup, c.linha, c.perigo)
    VarianteBotao.Comecar -> CoresBotao(if (premido) c.accF else c.comecarFundo, c.comecarBorda, c.comecarTexto)
    VarianteBotao.Grelha -> CoresBotao(if (premido) c.comecarFundo else c.accF, Color.Transparent, c.grelhaTexto)
    VarianteBotao.Subtil -> CoresBotao(Color.Transparent, Color.Transparent, if (premido) c.acc else c.sub)
    VarianteBotao.Cromo -> CoresBotao(if (premido) c.cromoLinha.compositeOver(c.cromo2) else c.cromo2, c.cromo2, c.cromoInk)
}

/**
 * Base de todos os botões: forma 2 dp, contorno 1 dp, altura mínima [altura], escala 0,98 ao premir
 * (100 ms), cor de fundo animada 150 ms, opacidade 0,5 quando inativo. Sem ripple (como a web).
 *
 * @param variante cores (ver [VarianteBotao]).
 * @param larga ocupa toda a largura (`.larga`).
 * @param altura altura mínima: 44 normal, 48 "Começar", 56 CTA grande, 40 barra de descanso.
 * @param descricao descrição para leitores de ecrã (substitui o texto do conteúdo).
 * @param conteudo conteúdo (ícone + texto) já com a cor certa em `LocalContentColor`.
 */
@Composable
fun BotaoBase(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variante: VarianteBotao = VarianteBotao.Secundario,
    ativo: Boolean = true,
    larga: Boolean = false,
    altura: Dp = 44.dp,
    padding: PaddingValues = paddingVariante(variante),
    alinhamento: Arrangement.Horizontal = if (variante == VarianteBotao.Subtil) Arrangement.spacedBy(8.dp)
    else Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    descricao: String? = null,
    conteudo: @Composable RowScope.(cor: Color) -> Unit,
) {
    val interacao = remember { MutableInteractionSource() }
    val premido by interacao.collectIsPressedAsState()
    val c = Bigorna.cores
    val alvo = coresBotao(variante, c, premido && ativo)
    val fundo by animateColorAsState(alvo.fundo, tween(Duracoes.ESTADO), label = "fundo")
    val texto by animateColorAsState(alvo.texto, tween(Duracoes.ESTADO), label = "texto")
    val escala by animateFloatAsState(
        if (premido && ativo) 0.98f else 1f,
        tween(Duracoes.PREMIR, easing = Curvas.Curva),
        label = "escala",
    )
    Row(
        modifier = modifier
            .then(if (larga) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = altura)
            .graphicsLayer {
                scaleX = escala
                scaleY = escala
                alpha = if (ativo) 1f else 0.5f
            }
            .clip(Canto)
            .background(fundo)
            .border(1.dp, alvo.borda, Canto)
            .clickable(
                interactionSource = interacao,
                indication = null,
                enabled = ativo,
                role = Role.Button,
                onClick = onClick,
            )
            .then(if (descricao != null) Modifier.semantics { contentDescription = descricao } else Modifier)
            .padding(padding),
        horizontalArrangement = alinhamento,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        conteudo(texto)
    }
}

private fun paddingVariante(v: VarianteBotao): PaddingValues = when (v) {
    VarianteBotao.Texto, VarianteBotao.Perigo -> PaddingValues(horizontal = 12.dp)
    VarianteBotao.Subtil -> PaddingValues(horizontal = 4.dp)
    VarianteBotao.Cromo -> PaddingValues(horizontal = 12.dp)
    else -> PaddingValues(horizontal = 16.dp)
}

/**
 * Botão de texto (com ícone opcional) — o mais usado. Ver os atalhos [BotaoPrimario], [BotaoSecundario],
 * [BotaoTexto], [BotaoPerigo], [BotaoComecar].
 *
 * @param estilo estilo do texto; por defeito Plex Sans 600 16 (Mono 500 16 na variante [VarianteBotao.Cromo],
 *   Plex Sans 500 16 na [VarianteBotao.Subtil], 17 sp se [altura] ≥ 56).
 */
@Composable
fun BotaoBigorna(
    texto: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variante: VarianteBotao = VarianteBotao.Secundario,
    ativo: Boolean = true,
    larga: Boolean = false,
    altura: Dp = if (variante == VarianteBotao.Comecar) 48.dp else 44.dp,
    icone: ImageVector? = null,
    estilo: TextStyle? = null,
    descricao: String? = null,
) {
    val base = estilo ?: when {
        variante == VarianteBotao.Cromo -> Bigorna.letra.monoBotao
        variante == VarianteBotao.Subtil -> Bigorna.tipo.labelLarge.copy(fontWeight = FontWeight.Medium)
        altura >= 56.dp -> Bigorna.tipo.labelLarge.copy(fontSize = 17.sp)
        else -> Bigorna.tipo.labelLarge
    }
    BotaoBase(
        onClick = onClick,
        modifier = modifier,
        variante = variante,
        ativo = ativo,
        larga = larga,
        altura = altura,
        descricao = descricao,
    ) { cor ->
        if (icone != null) Icon(icone, contentDescription = null, tint = cor, modifier = Modifier.size(20.dp))
        Text(texto, style = base, color = cor, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Botão primário (fundo destaque). [altura] 56 = CTA grande ("Começar treino vazio"). */
@Composable
fun BotaoPrimario(
    texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, ativo: Boolean = true,
    larga: Boolean = false, altura: Dp = 44.dp, icone: ImageVector? = null,
) = BotaoBigorna(texto, onClick, modifier, VarianteBotao.Primario, ativo, larga, altura, icone)

/** Botão secundário (fundo sup, contorno linha). */
@Composable
fun BotaoSecundario(
    texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, ativo: Boolean = true,
    larga: Boolean = false, icone: ImageVector? = null,
) = BotaoBigorna(texto, onClick, modifier, VarianteBotao.Secundario, ativo, larga, 44.dp, icone)

/** Botão só texto (ghost): "Cancelar", "Ordenar", "Gerir". */
@Composable
fun BotaoTexto(
    texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, ativo: Boolean = true,
    larga: Boolean = false, icone: ImageVector? = null,
) = BotaoBigorna(texto, onClick, modifier, VarianteBotao.Texto, ativo, larga, 44.dp, icone)

/**
 * Botão de perigo ("Apagar", "Descartar"). Por defeito só texto (vermelho); [contorno] = true para o
 * aspeto de botão secundário com texto vermelho (listas de opções).
 */
@Composable
fun BotaoPerigo(
    texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, ativo: Boolean = true,
    larga: Boolean = false, contorno: Boolean = false,
) = BotaoBigorna(
    texto, onClick, modifier, if (contorno) VarianteBotao.PerigoContorno else VarianteBotao.Perigo, ativo, larga, 44.dp,
)

/** Botão "Começar" das rotinas (largura total, 48 dp, tom de destaque). */
@Composable
fun BotaoComecar(texto: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    BotaoBigorna(texto, onClick, modifier, VarianteBotao.Comecar, larga = true, altura = 48.dp)

/**
 * Botão de ícone com área de toque [toque] (≥ 44 dp) e fundo sup2 ao premir.
 * @param descricao descrição obrigatória para leitores de ecrã (pt-PT).
 */
@Composable
fun BotaoIcone(
    icone: ImageVector,
    descricao: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Bigorna.cores.sub,
    tamanhoIcone: Dp = 24.dp,
    toque: Dp = 44.dp,
    ativo: Boolean = true,
) {
    val interacao = remember { MutableInteractionSource() }
    val premido by interacao.collectIsPressedAsState()
    val fundo by animateColorAsState(
        if (premido) Bigorna.cores.sup2 else Color.Transparent, tween(Duracoes.ESTADO), label = "fundo",
    )
    Box(
        modifier = modifier
            .size(toque)
            .graphicsLayer { alpha = if (ativo) 1f else 0.5f }
            .clip(Canto)
            .background(fundo)
            .clickable(interacao, indication = null, enabled = ativo, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = descricao },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icone, contentDescription = null, tint = tint, modifier = Modifier.size(tamanhoIcone))
    }
}

/**
 * Botão "•••" (opções). 44 × 44, cor sub.
 * @param descricao ex.: "Opções do exercício", "Opções da rotina".
 */
@Composable
fun BotaoMais(onClick: () -> Unit, descricao: String, modifier: Modifier = Modifier) =
    BotaoIcone(Icons.Filled.MoreHoriz, descricao, onClick, modifier, tamanhoIcone = 24.dp)

/** Roda dentada das Definições (48 × 48, ícone 26, sub). Descrição "Definições". */
@Composable
fun BotaoDefinicoes(onClick: () -> Unit, modifier: Modifier = Modifier) =
    BotaoIcone(Icons.Filled.Settings, "Definições", onClick, modifier, tamanhoIcone = 26.dp, toque = 48.dp)

/** Ligação "‹ Voltar" no topo dos ecrãs de detalhe (15 sp, sub; premido → ink sobre sup2). */
@Composable
fun BotaoVoltar(onClick: () -> Unit, modifier: Modifier = Modifier, texto: String = "Voltar") {
    val interacao = remember { MutableInteractionSource() }
    val premido by interacao.collectIsPressedAsState()
    val c = Bigorna.cores
    val cor by animateColorAsState(if (premido) c.ink else c.sub, tween(Duracoes.ESTADO), label = "cor")
    Row(
        modifier = modifier
            .padding(bottom = 12.dp)
            .heightIn(min = 36.dp)
            .clip(Canto)
            .background(if (premido) c.sup2 else Color.Transparent)
            .clickable(interacao, indication = null, role = Role.Button, onClick = onClick)
            .padding(start = 0.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(IconesBigorna.Voltar, contentDescription = null, tint = cor, modifier = Modifier.size(18.dp))
        Text(texto, style = Bigorna.tipo.bodyLarge.copy(fontSize = 15.sp), color = cor)
    }
}

@Preview(name = "Botões — claro", widthDp = 360)
@Composable
private fun PreBotoesClaro() = BigornaTema(escuro = false) { AmostraBotoes() }

@Preview(name = "Botões — escuro", widthDp = 360)
@Composable
private fun PreBotoesEscuro() = BigornaTema(escuro = true) { AmostraBotoes() }

@Composable
private fun AmostraBotoes() {
    Column(
        Modifier.background(Bigorna.cores.bg).padding(16.dp).widthIn(max = 400.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BotaoPrimario("Começar treino vazio", {}, larga = true, altura = 56.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotaoTexto("Ordenar", {})
            BotaoPrimario("Nova rotina", {})
        }
        BotaoComecar("Começar", {})
        BotaoSecundario("Trocar exercício", {}, larga = true)
        BotaoPerigo("Remover exercício", {}, larga = true, contorno = true)
        BotaoBigorna("+ Adicionar série", {}, variante = VarianteBotao.Subtil, larga = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotaoBigorna("−15", {}, variante = VarianteBotao.Cromo, altura = 40.dp)
            BotaoBigorna("Saltar", {}, variante = VarianteBotao.Cromo, altura = 40.dp)
            BotaoMais({}, "Opções")
            BotaoDefinicoes({})
        }
        BotaoVoltar({})
        BotaoPrimario("Inativo", {}, ativo = false)
    }
}
