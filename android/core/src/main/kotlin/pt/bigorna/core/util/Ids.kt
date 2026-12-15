package pt.bigorna.core.util

import kotlin.random.Random

/**
 * Gerador de ids, igual ao `uid()` da app web:
 * `Date.now().toString(36) + Math.random().toString(36).slice(2, 8)`
 * (epoch em ms em base 36 seguido de 6 caracteres aleatórios `[0-9a-z]`, ex.: `"m4x9k2abc1de"`).
 *
 * Os ids satisfazem `^[A-Za-z0-9_-]{1,64}$` (ids aceites pelo servidor e pelo Firestore).
 */
object Ids {
    private const val ALFABETO = "0123456789abcdefghijklmnopqrstuvwxyz"

    /** Id novo para treinos, rotinas e medidas. */
    fun novo(): String = novo(System.currentTimeMillis(), Random.Default)

    /** Versão determinística de [novo], para testes: [agora] em ms e a fonte de aleatoriedade. */
    fun novo(agora: Long, aleatorio: Random): String {
        val sb = StringBuilder(java.lang.Long.toString(agora, 36))
        repeat(6) { sb.append(ALFABETO[aleatorio.nextInt(36)]) }
        return sb.toString()
    }

    /** Id de superset: `"s" + novo()`. */
    fun superset(): String = "s" + novo()

    /** Id de exercício criado pelo utilizador: `"c-" + novo()`. */
    fun exercicio(): String = "c-" + novo()
}
