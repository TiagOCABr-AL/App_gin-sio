package pt.bigorna.app.ui.tema

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import pt.bigorna.app.R
import java.util.Locale

/*
 * Tipografia "Industrial" (spec 04-design §2):
 * - Chakra Petch: títulos, SEMPRE em maiúsculas (aplicar [maiusculas] ao texto — o estilo não o faz sozinho).
 * - IBM Plex Sans: corpo, botões, rótulos.
 * - IBM Plex Mono: todos os números e valores (relógios, kg, reps, "01", cabeçalhos de colunas, gráficos).
 * - Archivo (600, largura 125 %): só a marca "BIGorna".
 */

/** Chakra Petch 600/700 — títulos (maiúsculas). */
val Chakra = FontFamily(
    Font(R.font.chakra_petch_semibold, FontWeight.SemiBold),
    Font(R.font.chakra_petch_bold, FontWeight.Bold),
)

/** IBM Plex Sans 400/500/600/700 — texto. */
val PlexSans = FontFamily(
    Font(R.font.ibm_plex_sans_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_semibold, FontWeight.SemiBold),
    Font(R.font.ibm_plex_sans_bold, FontWeight.Bold),
)

/** IBM Plex Mono 400/500 — números. */
val PlexMono = FontFamily(
    Font(R.font.ibm_plex_mono_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_mono_medium, FontWeight.Medium),
)

/** Archivo SemiBold Expanded (instância estática wght 600 / wdth 125) — só a marca. */
val ArchivoMarca = FontFamily(Font(R.font.archivo_semibold_expanded, FontWeight.SemiBold))

private const val TNUM = "tnum"

/**
 * Typography Material 3 (spec §2.3). Estilos Chakra: aplicar [maiusculas] ao texto.
 *
 * | estilo | uso |
 * |---|---|
 * | displayLarge | título do ecrã principal (TREINO, ROTINAS…) 38 sp |
 * | displayMedium | nome do treino em curso 28 sp |
 * | displaySmall | números grandes do Progresso 30 sp |
 * | headlineLarge | título genérico h1 de ecrãs de detalhe 32 sp |
 * | headlineSmall | secção h2 / título de folha 22 sp |
 * | titleLarge | h3, nome do exercício 18 sp |
 * | titleMedium | título de cartão (histórico) 17 sp |
 * | titleSmall | nome da rotina na lista (Plex Sans 600 17) |
 * | bodyLarge / bodyMedium / bodySmall | corpo 16 / meta 14 / pequeno 13 |
 * | labelLarge | botões 16 (600) |
 * | labelMedium | abas, rótulos de campos 14 |
 * | labelSmall | rótulos da navegação 11 |
 */
val TipografiaBigorna = Typography(
    displayLarge = TextStyle(fontFamily = Chakra, fontWeight = FontWeight.Bold, fontSize = 38.sp, lineHeight = 42.sp, letterSpacing = 0.03.em),
    displayMedium = TextStyle(fontFamily = Chakra, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 32.sp, letterSpacing = 0.03.em),
    displaySmall = TextStyle(fontFamily = Chakra, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 33.sp),
    headlineLarge = TextStyle(fontFamily = Chakra, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = 0.03.em),
    headlineMedium = TextStyle(fontFamily = Chakra, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 27.sp, letterSpacing = 0.04.em),
    headlineSmall = TextStyle(fontFamily = Chakra, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 24.sp, letterSpacing = 0.04.em),
    titleLarge = TextStyle(fontFamily = Chakra, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 20.sp, letterSpacing = 0.04.em),
    titleMedium = TextStyle(fontFamily = Chakra, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 19.sp, letterSpacing = 0.03.em),
    titleSmall = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp, fontFeatureSettings = TNUM),
    bodyLarge = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp, fontFeatureSettings = TNUM),
    bodyMedium = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp, fontFeatureSettings = TNUM),
    bodySmall = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp, fontFeatureSettings = TNUM),
    labelLarge = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp, fontFeatureSettings = TNUM),
    labelMedium = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 18.sp, fontFeatureSettings = TNUM),
    labelSmall = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 14.sp, fontFeatureSettings = TNUM),
)

/**
 * Estilos extra que o Material 3 não tem (sobretudo os números em IBM Plex Mono). Usar via [Bigorna.letra].
 * A cor não está definida: vem do `LocalContentColor` ou do parâmetro `color` do `Text`.
 */
@Immutable
data class LetraBigorna(
    /** Relógios, tempo do descanso, números do resumo ao vivo: Mono 500 22. */
    val monoRelogio: TextStyle,
    /** Valor dos campos das séries: Mono 500 18. */
    val monoCampo: TextStyle,
    /** Relógio da faixa "treino em curso", botões −15/+15/Saltar: Mono 500 15–16. */
    val monoBotao: TextStyle,
    /** Número dentro do círculo da série: Mono 500 14. */
    val monoSerie: TextStyle,
    /** Valores em linhas de meta (negrito do histórico "1 h 00 min"), mês do histórico: Mono 500 13. */
    val monoMeta: TextStyle,
    /** Coluna "Anterior" ("15 kg × 10"), linha de RPE/nota: Mono 400 12. */
    val monoAnterior: TextStyle,
    /** "01", "· Superset A", "EM CURSO" (este último com [monoEtiquetaLarga]): Mono 500 12, altura 12. */
    val monoEtiqueta: TextStyle,
    /** "EM CURSO": Mono 500 12 com +0,08 em (maiúsculas no texto). */
    val monoEtiquetaLarga: TextStyle,
    /** Cabeçalho da tabela de séries (Série, Anterior, kg, Reps), eixos dos gráficos: Mono 400 11. */
    val monoCabecalho: TextStyle,
    /** Rótulos dos gráficos: Mono 400 10. */
    val monoGrafico: TextStyle,
    /** Etiqueta "PR": Mono 500 10, altura 16. */
    val monoChip: TextStyle,
    /** Grelha de recordes do exercício: Mono 500 18, −0,02 em. */
    val monoRecorde: TextStyle,
    /** Título do topo de ecrã principal (igual a displayLarge). */
    val tituloTopo: TextStyle,
    /** Pequeno "NOVO RECORDE": Plex Sans 700 11, +0,08 em. */
    val kicker: TextStyle,
    /** Aviso (toast): Plex Sans 400 15. */
    val aviso: TextStyle,
    /** Marca "BIGorna" (Archivo 600 expandida 22, −0,01 em). */
    val marca: TextStyle,
)

val LetraBigornaPadrao = LetraBigorna(
    monoRelogio = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 26.sp),
    monoCampo = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 18.sp, lineHeight = 22.sp),
    monoBotao = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 20.sp),
    monoSerie = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 16.sp),
    monoMeta = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    monoAnterior = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    monoEtiqueta = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 12.sp),
    monoEtiquetaLarga = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 12.sp, letterSpacing = 0.08.em),
    monoCabecalho = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 14.sp),
    monoGrafico = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Normal, fontSize = 10.sp, lineHeight = 12.sp),
    monoChip = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 16.sp),
    monoRecorde = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 18.sp, lineHeight = 22.sp, letterSpacing = (-0.02).em),
    tituloTopo = TipografiaBigorna.displayLarge,
    kicker = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.08.em),
    aviso = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    marca = TextStyle(fontFamily = ArchivoMarca, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 26.sp, letterSpacing = (-0.01).em),
)

val LocalLetraBigorna = staticCompositionLocalOf { LetraBigornaPadrao }

/** Locale pt-PT (maiúsculas, datas). */
val PT: Locale = Locale.forLanguageTag("pt-PT")

/** Maiúsculas pt-PT, para todos os textos em Chakra Petch. */
fun maiusculas(texto: String): String = texto.uppercase(PT)
