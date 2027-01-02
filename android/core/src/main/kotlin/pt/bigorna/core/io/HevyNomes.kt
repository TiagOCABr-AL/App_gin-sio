package pt.bigorna.core.io

import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op

/**
 * Nomes de exercícios do Hevy (em inglês, correspondência exata, sensível a maiúsculas) e o slug do exercício
 * correspondente na biblioteca (o id é "b-" + slug). A tabela está do lado do Rust, gerada de `static/biblioteca.js`.
 *
 * Elevações e flexões com peso são exercícios à parte; nos restantes, a versão "(Weighted)" junta-se à
 * versão sem carga e a carga fica no campo +kg.
 */
object HevyNomes {
    /** 87 entradas, pela ordem da app web. */
    val MAPA: Map<String, String> by lazy { Nativo.op(Op.BIBLIOTECA_HEVY, {}) { lista { texto() to texto() } }.toMap() }

    /** Id na biblioteca de um nome do Hevy, ou null. */
    fun id(nome: String): String? = MAPA[nome]?.let { "b-$it" }
}
