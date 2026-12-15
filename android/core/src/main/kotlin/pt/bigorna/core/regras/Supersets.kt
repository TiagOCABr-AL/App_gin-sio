package pt.bigorna.core.regras

import pt.bigorna.core.modelo.ExRotina
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.util.Ids

/**
 * Supersets: exercícios **consecutivos** com o mesmo `ss` formam um superset (rotinas e treinos).
 *
 * Todas as funções são puras: recebem uma lista e devolvem uma lista nova. Há versões para `List<ExTreino>`
 * e `List<ExRotina>`; o gerador de ids (`"s" + uid()`) pode ser injetado para testes.
 */
object Supersets {
    /** Lente sobre o campo `ss` de um tipo de elemento. */
    private class Lente<T>(val ler: (T) -> String?, val escrever: (T, String?) -> T)

    private val TREINO = Lente<ExTreino>({ it.ss }, { e, s -> if (e.ss == s) e else e.copy(ss = s) })
    private val ROTINA = Lente<ExRotina>({ it.ss }, { e, s -> if (e.ss == s) e else e.copy(ss = s) })

    /** `ss` efetivo: `""` conta como sem superset (como `e.ss || null`). */
    private fun <T> Lente<T>.de(e: T): String? = ler(e)?.takeIf { it.isNotEmpty() }

    // ---------- genéricas ----------

    private fun <T> normalizar(l: Lente<T>, lista: List<T>, novoId: () -> String): List<T> {
        val orig = lista.map { l.de(it) }
        val out = ArrayList<T>(lista.size)
        var i = 0
        while (i < lista.size) {
            val o = orig[i]
            if (o == null) { out.add(l.escrever(lista[i], null)); i++; continue }
            var j = i
            while (j + 1 < lista.size && orig[j + 1] == o) j++
            val id = if (j > i) novoId() else null
            for (k in i..j) out.add(l.escrever(lista[k], id))
            i = j + 1
        }
        return out
    }

    private fun <T> letras(l: Lente<T>, lista: List<T>): Map<String, Char> {
        val m = LinkedHashMap<String, Char>()
        for (e in lista) {
            val s = l.de(e) ?: continue
            if (s !in m) m[s] = 'A' + m.size % 26
        }
        return m
    }

    private fun <T> ligado(l: Lente<T>, lista: List<T>, i: Int): Boolean {
        val s = lista.getOrNull(i)?.let { l.de(it) } ?: return false
        return lista.getOrNull(i + 1)?.let { l.ler(it) } == s
    }

    private fun <T> alternar(l: Lente<T>, lista: List<T>, i: Int, novoId: () -> String): List<T> {
        if (i < 0 || i + 1 >= lista.size) return lista
        val m = lista.toMutableList()
        if (ligado(l, lista, i)) {
            // separar: o seguinte e os que continuam o mesmo superset passam a outro id
            val velho = l.ler(m[i])
            val novo = novoId()
            var k = i + 1
            while (k < m.size && l.ler(m[k]) == velho) { m[k] = l.escrever(m[k], novo); k++ }
        } else {
            // ligar: o seguinte (e o resto do superset dele, se tiver) junta-se a este
            val id = l.de(m[i]) ?: novoId()
            val velho = l.ler(m[i + 1])
            var k = i + 1
            while (k < m.size && (k == i + 1 || (!velho.isNullOrEmpty() && l.ler(m[k]) == velho))) { m[k] = l.escrever(m[k], id); k++ }
            m[i] = l.escrever(m[i], id)
        }
        return normalizar(l, m, novoId)
    }

    private fun <T> tirar(l: Lente<T>, lista: List<T>, i: Int, novoId: () -> String): List<T> {
        if (i !in lista.indices) return lista
        val m = lista.toMutableList()
        m[i] = l.escrever(m[i], null)
        return normalizar(l, m, novoId)
    }

    // ---------- treino ----------

    /**
     * `normalizarSS`: cada sequência de ≥ 2 exercícios seguidos com o mesmo `ss` recebe um id **novo**;
     * um exercício isolado fica com `ss = null`.
     */
    @JvmName("normalizarTreino")
    fun normalizar(lista: List<ExTreino>, novoId: () -> String = Ids::superset): List<ExTreino> = normalizar(TREINO, lista, novoId)

    /** Letra de cada superset (`ss` → 'A', 'B'…) pela ordem da primeira aparição (`letrasSS`). */
    @JvmName("letrasTreino")
    fun letras(lista: List<ExTreino>): Map<String, Char> = letras(TREINO, lista)

    /** O exercício [i] está em superset com o seguinte (`ligadoAoSeguinte`). */
    @JvmName("ligadoTreino")
    fun ligadoAoSeguinte(lista: List<ExTreino>, i: Int): Boolean = ligado(TREINO, lista, i)

    /**
     * `alternarSS`: se [i] está ligado ao seguinte, separa-os; senão liga o seguinte (e o superset dele) a [i].
     * Sem seguinte → a lista fica igual. Depois normaliza.
     */
    @JvmName("alternarTreino")
    fun alternar(lista: List<ExTreino>, i: Int, novoId: () -> String = Ids::superset): List<ExTreino> = alternar(TREINO, lista, i, novoId)

    /** "Tirar do superset": `ss = null` no exercício [i] e normaliza. */
    @JvmName("tirarTreino")
    fun tirar(lista: List<ExTreino>, i: Int, novoId: () -> String = Ids::superset): List<ExTreino> = tirar(TREINO, lista, i, novoId)

    // ---------- rotina ----------

    /** Como [normalizar] para os exercícios de uma rotina. */
    @JvmName("normalizarRotina")
    fun normalizar(lista: List<ExRotina>, novoId: () -> String = Ids::superset): List<ExRotina> = normalizar(ROTINA, lista, novoId)

    /** Como [letras] para os exercícios de uma rotina. */
    @JvmName("letrasRotina")
    fun letras(lista: List<ExRotina>): Map<String, Char> = letras(ROTINA, lista)

    /** Como [ligadoAoSeguinte] para os exercícios de uma rotina. */
    @JvmName("ligadoRotina")
    fun ligadoAoSeguinte(lista: List<ExRotina>, i: Int): Boolean = ligado(ROTINA, lista, i)

    /** Como [alternar] para os exercícios de uma rotina. */
    @JvmName("alternarRotina")
    fun alternar(lista: List<ExRotina>, i: Int, novoId: () -> String = Ids::superset): List<ExRotina> = alternar(ROTINA, lista, i, novoId)

    /** Como [tirar] para os exercícios de uma rotina. */
    @JvmName("tirarRotina")
    fun tirar(lista: List<ExRotina>, i: Int, novoId: () -> String = Ids::superset): List<ExRotina> = tirar(ROTINA, lista, i, novoId)

    // ---------- cores ----------

    /** Índice da cor do superset (0..5) a partir da letra: `(letra - 'A') % 6` (paleta `--ss0`…`--ss5`). */
    fun indiceCor(letra: Char): Int = (letra - 'A') % 6
}
