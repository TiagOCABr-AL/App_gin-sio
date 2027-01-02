package pt.bigorna.core.biblioteca

import pt.bigorna.core.modelo.ExRotina
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op

/**
 * Biblioteca de exercícios embutida na aplicação (cópia exata de `static/biblioteca.js`, do lado do Rust).
 *
 * Os ids são `"b-" + slug` e ficam gravados nos treinos, rotinas e notas: nunca os mudar.
 * A ordem de [EXERCICIOS] é a do ficheiro original (as listas ordenam por nome ao mostrar).
 */
object Biblioteca {
    /** Grupos musculares, por esta ordem (seletores e filtros). */
    val GRUPOS: List<String>

    /** Equipamentos, por esta ordem. */
    val EQUIPAMENTOS: List<String>

    /**
     * Parte aproximada do peso corporal que cada exercício levanta, para o volume do treino (slug sem `b-` → fração).
     * Exercícios fora desta lista não contam o peso corporal.
     */
    val PCT_CORPORAL: Map<String, Double>

    init {
        val (g, e, p) = Nativo.op(Op.BIBLIOTECA_LISTAS, {}) { Triple(textos(), textos(), lista { texto() to real() }) }
        GRUPOS = g
        EQUIPAMENTOS = e
        PCT_CORPORAL = p.toMap()
    }

    /** Os 126 exercícios da biblioteca (base = true). */
    val EXERCICIOS: List<Exercicio> = Nativo.op(Op.BIBLIOTECA_EXERCICIOS, {}) { lista { exercicio(base = true) } }

    /** As rotinas de exemplo ("Usar 4 rotinas de exemplo"), ainda sem id, notas nem ordem. */
    val ROTINAS_EXEMPLO: List<Rotina> = Nativo.op(Op.BIBLIOTECA_ROTINAS, {}) {
        lista { Rotina(id = "", nome = texto(), exercicios = lista { ExRotina(exId = texto(), series = int(), reps = texto()) }) }
    }
}
