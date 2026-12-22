package pt.bigorna.app.ui.nav

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity

/** Fica com o resto horizontal de scrolls/flings interiores, para não chegar ao pager das secções. */
private object BloqueioHorizontal : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        Offset(available.x, 0f)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        Velocity(available.x, 0f)
}

/**
 * Desliga o deslizar entre secções quando o gesto começa nesta zona (spec 03 §1.5: tabela de séries,
 * gráficos, calendário, filtros, lista a ordenar, campos). O deslizar vertical (scroll) continua a funcionar.
 *
 * Consome os arrastos horizontais que começam aqui e o resto horizontal de scrolls interiores (ex.: uma
 * `LazyRow` que chegou ao fim). Os toques (cliques) não são afetados.
 */
fun Modifier.semDeslizarSecoes(): Modifier = this
    .nestedScroll(BloqueioHorizontal)
    .pointerInput(Unit) {
        awaitEachGesture {
            val baixo = awaitFirstDown(requireUnconsumed = false)
            val inicio = awaitHorizontalTouchSlopOrCancellation(baixo.id) { mudanca, _ -> mudanca.consume() }
            if (inicio != null) horizontalDrag(inicio.id) { it.consume() }
        }
    }
