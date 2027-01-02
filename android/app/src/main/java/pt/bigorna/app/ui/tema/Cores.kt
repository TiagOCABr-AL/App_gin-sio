package pt.bigorna.app.ui.tema

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import pt.bigorna.core.util.PaletaDestaque

/**
 * Todas as cores da BIGorna (spec 04-design §1), já resolvidas para o tema atual (claro ou escuro) e para a
 * cor de destaque escolhida pelo utilizador.
 *
 * Usar sempre através de [Bigorna.cores] (ou `LocalCoresBigorna.current`) — nunca escrever hexadecimais nos
 * ecrãs. O `MaterialTheme.colorScheme` também é preenchido a partir daqui (ver [esquemaMaterial]), mas o
 * Material 3 não tem lugar para vários destes tokens (sup2, neutro, linha, ouro, supersets…).
 *
 * Nomes iguais às variáveis CSS da app web (`--bg`, `--sup`, …) para ser fácil comparar com `estilo.css`.
 */
@Immutable
data class CoresBigorna(
    val escuro: Boolean,
    /** Fundo do ecrã (papel quente / borracha preta), barra de navegação, cabeçalho fixo do treino. */
    val bg: Color,
    /** Superfície: cartões, listas, campos de texto, folhas (bottom sheets), faixa "treino em curso". */
    val sup: Color,
    /** Superfície secundária: campos das séries em repouso, trilho das abas, linhas pressionadas. */
    val sup2: Color,
    /** Texto principal. */
    val ink: Color,
    /** Texto secundário: meta, rótulos, cabeçalhos de colunas, navegação inativa, ícones neutros. */
    val sub: Color,
    /** Traços neutros: contorno dos círculos de série e de check, barras dos gráficos, separador tracejado. */
    val neutro: Color,
    /** Linhas finas (1 dp): divisórias e contornos de cartões. Translúcida. */
    val linha: Color,
    /** Cor de destaque (laranja por defeito), já acertada ao tema: ação, seleção, série feita, barra do título. */
    val acc: Color,
    /** Conteúdo sobre [acc] (texto de botão primário, números nos círculos feitos, visto). */
    val accInk: Color,
    /** Tom claro do destaque: pílula da navegação ativa, linha selecionada, caixa de sugestão. */
    val accF: Color,
    /** Dourado (ambos os temas): só recordes e notas fixas. */
    val ouro: Color,
    /** Dourado como texto/traço sobre o fundo da página (ícone do pionés). */
    val ouroT: Color,
    /** Texto de perigo ("Apagar", erros). */
    val perigo: Color,
    /** Cores dos supersets A..F (índice = (letra − 'A') % 6), a condizer com [acc]. Usar [superset]. */
    val ss: List<Color>,
    /** Botão "Começar" das rotinas: fundo (acc 20 % + sup). */
    val comecarFundo: Color,
    /** Botão "Começar" das rotinas: contorno (acc a 55 %). */
    val comecarBorda: Color,
    /** Botão "Começar" das rotinas: texto (acc 85 % + ink). */
    val comecarTexto: Color,
    /** Botão primário pressionado (acc 88 % + ink). */
    val primarioPremido: Color,
    /** Contorno da faixa "treino em curso" (acc 45 % + linha). */
    val faixaBorda: Color,
    /** Texto do botão primário dentro de grelhas de cartões (acc 78 % + ink), com fundo [accF]. */
    val grelhaTexto: Color,
    /** Valores "fantasma" pré-preenchidos nas séries (ink a 62 %). */
    val placeholder: Color,
    /** Fundo da nota fixa (ouro a 12 %). */
    val notaFundo: Color,
) {
    /** Cromado escuro fixo (barra de descanso, aviso, banner de recorde): fundo. Igual nos dois temas. */
    val cromo: Color get() = Cromo.fundo
    /** Cromado escuro fixo: botões da barra de descanso. */
    val cromo2: Color get() = Cromo.fundo2
    /** Cromado escuro fixo: texto. */
    val cromoInk: Color get() = Cromo.texto
    /** Cromado escuro fixo: linha superior/contorno. */
    val cromoLinha: Color get() = Cromo.linha

    /** Cor do superset de índice [indice] (0 = A). Aceita qualquer inteiro (faz módulo 6). */
    fun superset(indice: Int): Color = ss[((indice % ss.size) + ss.size) % ss.size]

    /** Cor do superset pela letra ('A', 'B', …). */
    fun superset(letra: Char): Color = superset(letra.uppercaseChar() - 'A')
}

/** Cores fixas "cromado escuro", iguais nos dois temas (spec §1.1, tabela "Theme-independent"). */
object Cromo {
    val fundo = Color(0xFF1B1A18)
    val fundo2 = Color(0xFF262422)
    val texto = Color(0xFFF1EDE6)
    val linha = Color(0x17F1EDE6)
    /** Texto escuro sobre dourado (etiqueta PR, ícone do troféu). */
    val sobreOuro = Color(0xFF1B1916)
    /** Véu dos modais: rgba(10,9,8,.60). */
    val veu = Color(0x990A0908)
    /** Fundo do ecrã de arranque. */
    val arranque = Color(0xFF121110)
}

/** Cores de destaque pré-definidas em Definições → Cor de destaque ("" = laranja do tema). */
object CoresDestaque {
    val PREDEFINIDAS: List<Pair<String, String>> = listOf(
        "" to "Laranja",
        "#D7263D" to "Vermelho",
        "#D6336C" to "Rosa",
        "#7B4FD6" to "Roxo",
        "#2563EB" to "Azul",
        "#0E9F9A" to "Turquesa",
        "#2F9E44" to "Verde",
        "#C98A00" to "Mostarda",
    )

    /** Gradiente cónico do botão "cor livre". */
    val ARCO_IRIS: List<Color> = listOf(
        Color(0xFFD7263D), Color(0xFFC98A00), Color(0xFF2F9E44), Color(0xFF0E9F9A),
        Color(0xFF2563EB), Color(0xFF7B4FD6), Color(0xFFD6336C), Color(0xFFD7263D),
    )
}

private val OURO = Color(0xFFF2B705)

/**
 * Calcula a paleta para o tema e a cor de destaque.
 *
 * @param escuro tema escuro?
 * @param cor `Definicoes.cor`: "" = laranja padrão (#C63F0B claro / #FF6A2B escuro); senão "#rrggbb". Com cor
 *   própria, o destaque é acertado para se ler bem no tema e as cores dos supersets rodam com ele
 *   ([PaletaDestaque], as mesmas contas da web); `accF = mix(acc 16 %, bg)`. Valores inválidos são tratados como "".
 */
fun coresBigorna(escuro: Boolean, cor: String): CoresBigorna {
    val bg = if (escuro) Color(0xFF121110) else Color(0xFFF6F3EE)
    val sup = if (escuro) Color(0xFF1B1A18) else Color(0xFFFFFFFF)
    val sup2 = if (escuro) Color(0xFF262422) else Color(0xFFEBE6DE)
    val ink = if (escuro) Color(0xFFF1EDE6) else Color(0xFF1B1916)
    val sub = if (escuro) Color(0xFFA39D94) else Color(0xFF67625A)
    val neutro = if (escuro) Color(0xFF4A4642) else Color(0xFFC9C2B7)
    val linha = if (escuro) Color(0x17F1EDE6) else Color(0x1A1B1916)

    val propria = lerCor(cor)?.let { PaletaDestaque.de(it.toArgb() and 0xFFFFFF, escuro) }
    val acc: Color
    val accInk: Color
    val accF: Color
    if (propria == null) {
        acc = if (escuro) Color(0xFFFF6A2B) else Color(0xFFC63F0B)
        accInk = if (escuro) Color(0xFF1A0C05) else Color(0xFFFFFFFF)
        accF = if (escuro) Color(0xFF2C1A10) else Color(0xFFF8E4D9)
    } else {
        acc = opaca(propria.acc)
        accInk = opaca(propria.tinta)
        accF = misturar(acc, 0.16f, bg)
    }
    val ss = propria?.ss ?: if (escuro) PaletaDestaque.SS_ESCURO else PaletaDestaque.SS_CLARO

    return CoresBigorna(
        escuro = escuro,
        bg = bg, sup = sup, sup2 = sup2, ink = ink, sub = sub, neutro = neutro, linha = linha,
        acc = acc, accInk = accInk, accF = accF,
        ouro = OURO,
        ouroT = if (escuro) OURO else Color(0xFF8A6400),
        perigo = if (escuro) Color(0xFFFF7B72) else Color(0xFFB3261E),
        ss = ss.map(::opaca),
        comecarFundo = misturar(acc, 0.20f, sup),
        comecarBorda = acc.copy(alpha = 0.55f),
        comecarTexto = misturar(acc, 0.85f, ink),
        primarioPremido = misturar(acc, 0.88f, ink),
        faixaBorda = misturar(acc, 0.45f, linha),
        grelhaTexto = misturar(acc, 0.78f, ink),
        placeholder = ink.copy(alpha = 0.62f),
        notaFundo = OURO.copy(alpha = 0.12f),
    )
}

/** `0xRRGGBB` → Color. */
private fun opaca(rgb: Int) = Color(0xFF000000L or rgb.toLong())

/**
 * `color-mix(in srgb, a p, b)` do CSS: interpolação em sRGB com alfa pré-multiplicado.
 * @param p fração de [a] (0..1).
 */
fun misturar(a: Color, p: Float, b: Color): Color {
    val q = 1f - p
    val alfa = a.alpha * p + b.alpha * q
    if (alfa <= 0f) return Color.Transparent
    fun canal(x: Float, y: Float) = ((x * a.alpha * p + y * b.alpha * q) / alfa).coerceIn(0f, 1f)
    return Color(canal(a.red, b.red), canal(a.green, b.green), canal(a.blue, b.blue), alfa.coerceIn(0f, 1f))
}

/** Luminância simples da web: (0,299 R + 0,587 G + 0,114 B), 0..1. */
fun luma(c: Color): Float = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue

/** "#rrggbb" (ou "#rgb") → Color; null se vazio ou inválido. */
fun lerCor(texto: String?): Color? {
    val t = texto?.trim()?.removePrefix("#") ?: return null
    val hex = when (t.length) {
        3 -> t.map { "$it$it" }.joinToString("")
        6 -> t
        else -> return null
    }
    val v = hex.toLongOrNull(16) ?: return null
    return Color(0xFF000000 or v)
}

/** Esquema Material 3 a partir das cores BIGorna (spec §1.3). Sem tonal elevation: superfícies são hexes exatos. */
fun CoresBigorna.esquemaMaterial(): ColorScheme = if (escuro) {
    darkColorScheme(
        primary = acc, onPrimary = accInk,
        primaryContainer = accF, onPrimaryContainer = comecarTexto,
        inversePrimary = Color(0xFFC63F0B),
        secondary = sub, onSecondary = bg,
        secondaryContainer = sup2, onSecondaryContainer = ink,
        tertiary = ouro, onTertiary = Cromo.sobreOuro,
        tertiaryContainer = notaFundo, onTertiaryContainer = ink,
        background = bg, onBackground = ink,
        surface = bg, onSurface = ink,
        surfaceVariant = sup2, onSurfaceVariant = sub,
        surfaceTint = Color.Transparent,
        inverseSurface = Cromo.fundo, inverseOnSurface = Cromo.texto,
        error = perigo, onError = bg,
        errorContainer = sup2, onErrorContainer = perigo,
        outline = neutro, outlineVariant = linha,
        scrim = Color(0xFF0A0908),
        surfaceBright = sup2, surfaceDim = bg,
        surfaceContainer = sup, surfaceContainerHigh = sup2, surfaceContainerHighest = sup2,
        surfaceContainerLow = sup, surfaceContainerLowest = sup,
    )
} else {
    lightColorScheme(
        primary = acc, onPrimary = accInk,
        primaryContainer = accF, onPrimaryContainer = comecarTexto,
        inversePrimary = Color(0xFFFF6A2B),
        secondary = sub, onSecondary = Color.White,
        secondaryContainer = sup2, onSecondaryContainer = ink,
        tertiary = ouro, onTertiary = Cromo.sobreOuro,
        tertiaryContainer = notaFundo, onTertiaryContainer = ink,
        background = bg, onBackground = ink,
        surface = bg, onSurface = ink,
        surfaceVariant = sup2, onSurfaceVariant = sub,
        surfaceTint = Color.Transparent,
        inverseSurface = Cromo.fundo, inverseOnSurface = Cromo.texto,
        error = perigo, onError = Color.White,
        errorContainer = sup2, onErrorContainer = perigo,
        outline = neutro, outlineVariant = linha,
        scrim = Color(0xFF0A0908),
        surfaceBright = sup, surfaceDim = sup2,
        surfaceContainer = sup, surfaceContainerHigh = sup2, surfaceContainerHighest = sup2,
        surfaceContainerLow = sup, surfaceContainerLowest = sup,
    )
}

/** Cores do tema atual. Fornecido por [BigornaTema]; por defeito (pré-visualizações sem tema) usa o claro. */
val LocalCoresBigorna = staticCompositionLocalOf { coresBigorna(escuro = false, cor = "") }
