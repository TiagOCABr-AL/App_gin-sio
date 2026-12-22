package pt.bigorna.app.ui.treino

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.comp.Dialogo
import pt.bigorna.app.ui.nav.Separador
import pt.bigorna.core.regras.ModeloTreino
import pt.bigorna.core.regras.TreinoEmCurso

/**
 * Devolve a ação "começar um treino" (treino vazio com `null`, rotina com `ModeloTreino.deRotina(r)`, "Repetir este
 * treino" com `ModeloTreino.repetir(t)`), com a confirmação da spec quando já há um treino em curso
 * ("Já tens um treino em curso. Queres descartá-lo e começar outro?" → "Descartar e começar").
 *
 * Depois de começar vai para o separador Treino. Este composable desenha o diálogo de confirmação quando é preciso,
 * por isso deve ficar na composição do ecrã que o usa.
 *
 * ```kotlin
 * val comecar = rememberComecarTreino(args.vm)
 * BotaoPrimario("Repetir este treino", { comecar(ModeloTreino.repetir(treino)) })
 * ```
 */
@Composable
fun rememberComecarTreino(vm: AppViewModel): (ModeloTreino?) -> Unit {
    var pendente by remember { mutableStateOf<Pendente?>(null) }
    val acao = remember(vm) {
        { modelo: ModeloTreino? ->
            if (vm.ativo.value != null) pendente = Pendente(modelo) else comecarAgora(vm, modelo)
        }
    }
    pendente?.let { p ->
        Dialogo(
            texto = TreinoEmCurso.JA_EM_CURSO,
            confirmar = "Descartar e começar",
            perigo = true,
            onConfirmar = { comecarAgora(vm, p.modelo) },
            onFechar = { pendente = null },
        )
    }
    return acao
}

private class Pendente(val modelo: ModeloTreino?)

private fun comecarAgora(vm: AppViewModel, modelo: ModeloTreino?) {
    TreinoViewModel.de(vm).comecar(modelo)
    vm.nav.irPara(Separador.Treino)
}
