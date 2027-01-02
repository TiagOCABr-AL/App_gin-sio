package pt.bigorna.core.dados

import kotlinx.coroutines.flow.StateFlow
import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.regras.Analise

/** Outra conta do servidor que partilha os treinos. */
data class Pessoa(val id: Long, val nome: String)

/**
 * Treino terminado de outra conta. Traz só o que o servidor deixa passar: sem notas, RPE, rotina nem dados do corpo.
 * @property proprios exercícios criados por essa pessoa (quem vê não os tem na sua biblioteca).
 */
data class TreinoDeOutro(val pessoa: Long, val treino: Treino, val proprios: List<Exercicio> = emptyList())

/**
 * Treinos das outras contas lidos até agora, do mais recente para o mais antigo. Os da própria pessoa não vêm aqui
 * (estão no [Repositorio.estado]).
 * @property mais há treinos mais antigos por ler (ver [TreinosPartilhados.maisAntigos]).
 * @property lido já houve uma resposta, do servidor ou guardada no telemóvel.
 */
data class Partilhados(
    val pessoas: List<Pessoa> = emptyList(),
    val treinos: List<TreinoDeOutro> = emptyList(),
    val mais: Boolean = false,
    val lido: Boolean = false,
) {
    /**
     * Nomes de exercícios e volumes dos treinos de cada pessoa. O peso corporal dela não é conhecido, por isso conta só
     * a carga. Os recordes não se podem tirar daqui (falta o histórico dela): usar `treino.prs`.
     */
    val analises: Map<Long, Analise> by lazy {
        treinos.groupBy { it.pessoa }.mapValues { (_, ts) ->
            val proprios = ts.flatMap { it.proprios }.distinctBy { it.id }
            Analise(Estado(treinos = ts.map { it.treino }, exercicios = proprios), Catalogo(proprios))
        }
    }

    fun nomeDe(pessoa: Long): String = pessoas.firstOrNull { it.id == pessoa }?.nome.orEmpty()
}

/** Treinos das outras contas, com a última página guardada no telemóvel para se ver sem rede. */
interface TreinosPartilhados {
    val partilhados: StateFlow<Partilhados>

    /** Volta a ler os mais recentes (ao abrir o menu). Em caso de falha fica o que já havia. */
    suspend fun atualizar(): Result<Unit>

    /** Junta a página seguinte, de treinos mais antigos. Não faz nada se não houver mais. */
    suspend fun maisAntigos(): Result<Unit>
}
