package pt.bigorna.app.ui.nav

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import pt.bigorna.app.ui.comp.IconesBigorna

/**
 * As cinco secções principais (barra de baixo), pela ordem fixa da web (`PRINCIPAIS`).
 * [indice] é também a página do pager.
 */
enum class Separador(val rotulo: String, val icone: ImageVector) {
    Treinos("Treinos", IconesBigorna.Treinos),
    Rotinas("Rotinas", IconesBigorna.Rotinas),
    Historico("Histórico", IconesBigorna.Historico),
    Progresso("Progresso", IconesBigorna.Progresso),
    Exercicios("Exercícios", IconesBigorna.Exercicios);

    val indice: Int get() = ordinal

    /** Rota principal deste separador. */
    val rota: Rota
        get() = when (this) {
            Treinos -> Rota.Treinos
            Rotinas -> Rota.Rotinas
            Historico -> Rota.Historico
            Progresso -> Rota.Progresso
            Exercicios -> Rota.Exercicios
        }
}

/**
 * Rotas da app (spec 03 §1.2). As cinco primeiras são secções principais (vivem no pager); as outras são
 * ecrãs de detalhe empilhados por cima.
 *
 * Cada rota sabe codificar-se num texto igual ao "hash" da web (`rotina/nova`, `treinoH/{id}`…), usado para
 * guardar a pilha entre mudanças de configuração e morte do processo.
 */
@Immutable
sealed interface Rota {
    /** Texto estável que identifica a rota (também serve de chave de estado). */
    val codigo: String

    /** Separador realçado na barra de baixo (null = nenhum: treino em curso, Definições, Perfil, Contas, Bem-vindo). */
    val separador: Separador?

    /** true nas cinco secções principais. */
    val principal: Boolean get() = false

    // Secções principais
    /** Os treinos de toda a gente, do mais recente para o mais antigo. */
    data object Treinos : Rota {
        override val codigo = "treinos"; override val separador = Separador.Treinos; override val principal = true
    }
    data object Rotinas : Rota {
        override val codigo = "rotinas"; override val separador = Separador.Rotinas; override val principal = true
    }
    data object Historico : Rota {
        override val codigo = "historico"; override val separador = Separador.Historico; override val principal = true
    }
    data object Progresso : Rota {
        override val codigo = "progresso"; override val separador = Separador.Progresso; override val principal = true
    }
    data object Exercicios : Rota {
        override val codigo = "exercicios"; override val separador = Separador.Exercicios; override val principal = true
    }

    // Detalhe
    /** Treino em curso ou edição de um treino passado. Abre-se ao começar um treino ou pela faixa. Fallback: Rotinas. */
    data object Treino : Rota {
        override val codigo = "treino"; override val separador: Separador? = null
    }
    /** Treino de outra conta (só ver). Fallback: Treinos. */
    data class TreinoDeOutro(val pessoa: Long, val id: String) : Rota {
        override val codigo get() = "amigo/$pessoa/$id"
        override val separador get() = Separador.Treinos
    }
    /** Editor de rotina; [id] null = nova rotina. Fallback do "Voltar": Rotinas. */
    data class RotinaEditor(val id: String?) : Rota {
        override val codigo get() = if (id == null) "rotina/nova" else "rotina/$id"
        override val separador get() = Separador.Rotinas
    }
    /** Detalhe de um treino terminado. Fallback: Histórico. */
    data class TreinoDetalhe(val id: String) : Rota {
        override val codigo get() = "treinoH/$id"
        override val separador get() = Separador.Historico
    }
    /** Detalhe / progresso de um exercício. Fallback: Exercícios. */
    data class ExercicioDetalhe(val id: String) : Rota {
        override val codigo get() = "exercicio/$id"
        override val separador get() = Separador.Exercicios
    }
    /** Medidas do corpo. Fallback: Progresso. */
    data object Medidas : Rota {
        override val codigo = "medidas"; override val separador = Separador.Progresso
    }
    data object Definicoes : Rota {
        override val codigo = "definicoes"; override val separador: Separador? = null
    }
    data object Perfil : Rota {
        override val codigo = "perfil"; override val separador: Separador? = null
    }
    data object Contas : Rota {
        override val codigo = "contas"; override val separador: Separador? = null
    }
    data object BemVindo : Rota {
        override val codigo = "bemvindo"; override val separador: Separador? = null
    }

    companion object {
        /** Inverso de [codigo]. Rotas desconhecidas → [Rotinas] (como a web). */
        fun de(codigo: String): Rota {
            val (base, resto) = codigo.substringBefore('/') to codigo.substringAfter('/', "")
            return when (base) {
                "treino" -> Treino
                "treinos" -> Treinos
                "amigo" -> resto.substringBefore('/').toLongOrNull()
                    ?.let { p -> TreinoDeOutro(p, resto.substringAfter('/', "")) } ?: Treinos
                "rotinas" -> Rotinas
                "historico" -> Historico
                "progresso" -> Progresso
                "exercicios" -> Exercicios
                "rotina" -> RotinaEditor(if (resto.isEmpty() || resto == "nova") null else resto)
                "treinoH" -> if (resto.isNotEmpty()) TreinoDetalhe(resto) else Historico
                "exercicio" -> if (resto.isNotEmpty()) ExercicioDetalhe(resto) else Exercicios
                "medidas" -> Medidas
                "definicoes" -> Definicoes
                "perfil" -> Perfil
                "contas" -> Contas
                "bemvindo" -> BemVindo
                else -> Rotinas
            }
        }

        /** Para onde vai o "Voltar" de um ecrã de detalhe quando não há nada por baixo na pilha. */
        fun recurso(r: Rota): Rota = when (r) {
            is RotinaEditor -> Rotinas
            is TreinoDetalhe -> Historico
            is ExercicioDetalhe -> Exercicios
            Medidas -> Progresso
            Perfil, Contas -> Definicoes
            is TreinoDeOutro -> Treinos
            else -> Rotinas
        }
    }
}
