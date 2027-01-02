package pt.bigorna.app.ui.treino

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.first
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota

/**
 * O treino em curso ou a edição de um treino passado (spec 02 §5). Abre-se ao começar um treino, pela faixa "treino em
 * curso" ou pela notificação do descanso. Quando deixa de haver treino (descartado, ou terminado noutro dispositivo),
 * volta ao ecrã anterior.
 */
@Composable
fun EcraTreino(args: ArgsEcra) {
    val tvm = remember(args.vm) { TreinoViewModel.de(args.vm) }
    val semTreino = tvm.atual == null
    LaunchedEffect(semTreino) {
        if (!semTreino) return@LaunchedEffect
        // Ao arrancar, o treino guardado pode ainda não ter chegado aqui.
        args.vm.estado.first { it.carregado && it.ativo == null }
        if (tvm.atual == null && args.nav.atual == Rota.Treino) args.nav.voltar()
    }
    if (!semTreino) TreinoAoVivo(args, tvm)
}
