package pt.bigorna.core.regras

import pt.bigorna.core.modelo.ExRotina
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.nativo.Escritor
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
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

    // ---------- genéricas ----------

    /** Corre [op] sobre os `ss` da lista; só mudam de objeto os elementos cujo `ss` muda. */
    private inline fun <T> mudar(op: Op, l: Lente<T>, lista: List<T>, novoId: () -> String, args: Escritor.() -> Unit = {}): List<T> {
        val ss = Nativo.op(op, { lista(lista) { textoOu(l.ler(it)) }; args() }) { comIds(novoId) { lista { textoOu() } } }
        return lista.mapIndexed { k, e -> l.escrever(e, ss[k]) }
    }

    private fun <T> letras(l: Lente<T>, lista: List<T>): Map<String, Char> =
        Nativo.op(Op.SS_LETRAS, { lista(lista) { textoOu(l.ler(it)) } }) { lista { texto() to int().toChar() } }.toMap()

    private fun <T> ligado(l: Lente<T>, lista: List<T>, i: Int): Boolean =
        i in lista.indices && Nativo.op(Op.SS_LIGADO, { lista(lista) { textoOu(l.ler(it)) }; int(i) }) { sim() }

    private fun <T> alternar(l: Lente<T>, lista: List<T>, i: Int, novoId: () -> String): List<T> =
        if (i < 0 || i + 1 >= lista.size) lista else mudar(Op.SS_ALTERNAR, l, lista, novoId) { int(i) }

    private fun <T> tirar(l: Lente<T>, lista: List<T>, i: Int, novoId: () -> String): List<T> =
        if (i !in lista.indices) lista else mudar(Op.SS_TIRAR, l, lista, novoId) { int(i) }

    private fun <T> normalizar(l: Lente<T>, lista: List<T>, novoId: () -> String): List<T> = mudar(Op.SS_NORMALIZAR, l, lista, novoId)

    /** Muda o elemento [i] de posição ([d] = -1 ou +1) e normaliza; null se não há para onde. */
    private fun <T> mover(l: Lente<T>, lista: List<T>, i: Int, d: Int, novoId: () -> String): List<T>? {
        if (i !in lista.indices || i + d !in lista.indices || d == 0) return null
        return Nativo.op(Op.SS_MOVER, { lista(lista) { textoOu(l.ler(it)) }; int(i); int(d) }) {
            comIds(novoId) { lista { l.escrever(lista[int()], textoOu()) } }
        }
    }

    private fun <T> remover(l: Lente<T>, lista: List<T>, i: Int, novoId: () -> String): List<T> =
        Nativo.op(Op.SS_REMOVER, { lista(lista) { textoOu(l.ler(it)) }; int(i) }) {
            comIds(novoId) { lista { l.escrever(lista[int()], textoOu()) } }
        }

    @JvmName("moverTreino")
    internal fun mover(lista: List<ExTreino>, i: Int, d: Int, novoId: () -> String): List<ExTreino>? = mover(TREINO, lista, i, d, novoId)

    @JvmName("removerTreino")
    internal fun remover(lista: List<ExTreino>, i: Int, novoId: () -> String): List<ExTreino> = remover(TREINO, lista, i, novoId)

    @JvmName("moverRotina")
    internal fun mover(lista: List<ExRotina>, i: Int, d: Int, novoId: () -> String): List<ExRotina>? = mover(ROTINA, lista, i, d, novoId)

    @JvmName("removerRotina")
    internal fun remover(lista: List<ExRotina>, i: Int, novoId: () -> String): List<ExRotina> = remover(ROTINA, lista, i, novoId)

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

    // ---------- exercício atual ----------

    /**
     * O exercício em que a pessoa vai (`exAtual` da web): o primeiro com séries por fazer; num superset, entre esse e
     * os seguintes do mesmo grupo que ainda têm séries por fazer, o que tem menos feitas. Tudo feito → -1.
     */
    fun exAtual(lista: List<ExTreino>): Int {
        fun falta(e: ExTreino) = e.series.any { it.feito != true }
        fun feitas(e: ExTreino) = e.series.count { it.feito == true }
        val i = lista.indexOfFirst(::falta)
        val ss = lista.getOrNull(i)?.ss
        if (ss.isNullOrEmpty()) return i
        var m = i
        for (k in i + 1..lista.lastIndex) {
            if (lista[k].ss != ss) break
            if (falta(lista[k]) && feitas(lista[k]) < feitas(lista[m])) m = k
        }
        return m
    }

    // ---------- cores ----------

    /** Índice da cor do superset (0..5) a partir da letra: `(letra - 'A') % 6` (paleta `--ss0`…`--ss5`). */
    fun indiceCor(letra: Char): Int = (letra - 'A') % 6
}
