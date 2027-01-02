package pt.bigorna.app.ui

import pt.bigorna.app.ui.conta.EcraBemVindo
import pt.bigorna.app.ui.conta.EcraEntrada
import pt.bigorna.app.ui.definicoes.EcraContas
import pt.bigorna.app.ui.definicoes.EcraDefinicoes
import pt.bigorna.app.ui.definicoes.EcraPerfil
import pt.bigorna.app.ui.exercicios.EcraExercicioDetalhe
import pt.bigorna.app.ui.exercicios.EcraExercicios
import pt.bigorna.app.ui.historico.EcraHistorico
import pt.bigorna.app.ui.historico.EcraTreinoDeOutro
import pt.bigorna.app.ui.historico.EcraTreinoDetalhe
import pt.bigorna.app.ui.nav.EcrasBigorna
import pt.bigorna.app.ui.progresso.EcraMedidas
import pt.bigorna.app.ui.progresso.EcraProgresso
import pt.bigorna.app.ui.rotinas.EcraRotinas
import pt.bigorna.app.ui.rotinas.EditorRotina
import pt.bigorna.app.ui.treino.EcraTreino
import pt.bigorna.app.ui.treinos.EcraTreinos

/** Todos os ecrãs da app, ligados às rotas. */
val EcrasReais = EcrasBigorna(
    entrada = { EcraEntrada(it) },
    treinos = { EcraTreinos(it) },
    treino = { EcraTreino(it) },
    treinoDeOutro = { a, pessoa, id -> EcraTreinoDeOutro(a, pessoa, id) },
    rotinas = { EcraRotinas(it) },
    historico = { EcraHistorico(it) },
    progresso = { EcraProgresso(it) },
    exercicios = { EcraExercicios(it) },
    rotinaEditor = { a, id -> EditorRotina(a, id) },
    treinoDetalhe = { a, id -> EcraTreinoDetalhe(a, id) },
    exercicioDetalhe = { a, id -> EcraExercicioDetalhe(a, id) },
    medidas = { EcraMedidas(it) },
    definicoes = { EcraDefinicoes(it) },
    perfil = { EcraPerfil(it) },
    contas = { EcraContas(it) },
    bemVindo = { EcraBemVindo(it) },
)
