package pt.bigorna.app.ui.historico

import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.treino.editarTreinoPassado

/** "Editar" no detalhe do treino (spec 03 §4.4): abre o ecrã do treino em modo de edição. */
fun editarTreino(vm: AppViewModel, id: String) = editarTreinoPassado(vm, id)
