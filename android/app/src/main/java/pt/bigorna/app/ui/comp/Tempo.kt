package pt.bigorna.app.ui.comp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay

/**
 * Hora atual (ms desde a época) que se atualiza a cada [intervaloMs], alinhada às fronteiras do intervalo
 * (com 1000 ms, muda exatamente quando muda o segundo — os relógios não "saltam").
 *
 * Ler o valor só onde é preciso (idealmente num composable pequeno, ex.: o texto do relógio) para não
 * recompor ecrãs inteiros a cada segundo.
 */
@Composable
fun rememberAgora(intervaloMs: Long = 1000L): State<Long> =
    produceState(initialValue = System.currentTimeMillis(), intervaloMs) {
        while (true) {
            val agora = System.currentTimeMillis()
            value = agora
            delay(intervaloMs - agora % intervaloMs + 5)
        }
    }
