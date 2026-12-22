package pt.bigorna.app.ui.tema

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import pt.bigorna.core.modelo.Definicoes

/**
 * true se o utilizador pediu menos movimento (escala de animações do sistema = 0). As animações do Compose já
 * respeitam essa escala; isto serve para saltar efeitos "decorativos" (pulsar do troféu, entradas de secção).
 */
val LocalReduzirMovimento = staticCompositionLocalOf { false }

/**
 * Decide se o tema é escuro: `def.tema` "claro" → não, "escuro" → sim, "auto" (ou outro) → segue o sistema.
 */
@Composable
@ReadOnlyComposable
fun temaEscuro(def: Definicoes): Boolean = when (def.tema) {
    "claro" -> false
    "escuro" -> true
    else -> isSystemInDarkTheme()
}

/**
 * Tema da app. Envolve todo o conteúdo (MainActivity).
 *
 * Fornece:
 * - `MaterialTheme` (colorScheme, [TipografiaBigorna], [FormasBigorna]);
 * - [LocalCoresBigorna] e [LocalLetraBigorna] (aceder com [Bigorna.cores] / [Bigorna.letra]);
 * - [LocalReduzirMovimento].
 *
 * Não desenha fundo: usar `Modifier.fundoBigorna()` na raiz.
 *
 * @param def definições do utilizador (usa `tema` e `cor`). Só recompõe o conteúdo quando estes mudam.
 */
@Composable
fun BigornaTema(def: Definicoes, content: @Composable () -> Unit) {
    val escuro = temaEscuro(def)
    BigornaTema(escuro = escuro, cor = def.cor, content = content)
}

/** Variante explícita (pré-visualizações e ecrã de entrada sem definições). */
@Composable
fun BigornaTema(escuro: Boolean = isSystemInDarkTheme(), cor: String = "", content: @Composable () -> Unit) {
    val cores = remember(escuro, cor) { coresBigorna(escuro, cor) }
    val esquema = remember(cores) { cores.esquemaMaterial() }
    val contexto = LocalContext.current
    val reduzir = remember(contexto) {
        runCatching {
            Settings.Global.getFloat(contexto.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    MaterialTheme(colorScheme = esquema, typography = TipografiaBigorna, shapes = FormasBigorna) {
        CompositionLocalProvider(
            LocalCoresBigorna provides cores,
            LocalLetraBigorna provides LetraBigornaPadrao,
            LocalReduzirMovimento provides reduzir,
            LocalContentColor provides cores.ink,
            content = content,
        )
    }
}

/** Atalhos para os tokens do tema: `Bigorna.cores.acc`, `Bigorna.letra.monoRelogio`. */
object Bigorna {
    val cores: CoresBigorna
        @Composable @ReadOnlyComposable get() = LocalCoresBigorna.current
    val letra: LetraBigorna
        @Composable @ReadOnlyComposable get() = LocalLetraBigorna.current
    val tipo: androidx.compose.material3.Typography
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography
}
