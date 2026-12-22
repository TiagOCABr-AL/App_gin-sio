package pt.bigorna.app.ui.historico

import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.nav.Navegacao
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.treino.editarTreinoPassado

/**
 * "Editar" no detalhe do treino (spec 03 §4.4: a rota `treino` em modo de edição): entra na edição do treino passado
 * no [TreinoViewModel] do ecrã Treino e vai para a secção Treino.
 */
fun editarTreino(vm: AppViewModel, id: String) = editarTreinoPassado(vm, id)

/**
 * Ligação "‹ Histórico" do detalhe do treino: como na web navega para o Histórico; se ele já estiver na pilha,
 * volta até lá (em vez de empilhar outro).
 */
fun irParaHistorico(nav: Navegacao) {
    if (Rota.Historico in nav.pilha) {
        while (nav.atual != Rota.Historico) {
            if (!nav.voltar()) break
        }
    } else {
        nav.abrir(Rota.Historico)
    }
}
