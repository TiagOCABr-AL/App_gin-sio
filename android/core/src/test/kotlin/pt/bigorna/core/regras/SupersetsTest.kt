package pt.bigorna.core.regras

import org.junit.jupiter.api.Test
import pt.bigorna.core.modelo.ExRotina
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.regras.Fx.contador
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SupersetsTest {
    private fun l(vararg ss: String?) = ss.mapIndexed { k, s -> ExTreino(exId = "e$k", ss = s) }
    private fun List<ExTreino>.ss() = map { it.ss }

    @Test
    fun `normalizar da ids novos aos grupos e null aos isolados`() {
        val r = Supersets.normalizar(l("x", "x", "y", null, "z", "z", "z", "x", "", ""), contador())
        assertEquals(listOf("s1", "s1", null, null, "s2", "s2", "s2", null, null, null), r.ss())
        // mesmo ss não consecutivo não forma superset
        assertEquals(listOf(null, null, null), Supersets.normalizar(l("x", "y", "x"), contador()).ss())
        assertEquals(emptyList(), Supersets.normalizar(emptyList<ExTreino>(), contador()))
    }

    @Test
    fun `letras pela ordem de aparicao e cor`() {
        val m = Supersets.letras(l("p", "p", null, "q", "q", "r", "r"))
        assertEquals(mapOf("p" to 'A', "q" to 'B', "r" to 'C'), m)
        assertEquals(0, Supersets.indiceCor('A'))
        assertEquals(5, Supersets.indiceCor('F'))
        assertEquals(0, Supersets.indiceCor('G'))
    }

    @Test
    fun ligadoAoSeguinte() {
        val x = l("p", "p", null, "q")
        assertTrue(Supersets.ligadoAoSeguinte(x, 0))
        assertFalse(Supersets.ligadoAoSeguinte(x, 1))
        assertFalse(Supersets.ligadoAoSeguinte(x, 2))
        assertFalse(Supersets.ligadoAoSeguinte(x, 3))
        assertFalse(Supersets.ligadoAoSeguinte(l("", ""), 0))
    }

    @Test
    fun `alternar liga e separa`() {
        val g = contador()
        val a = Supersets.alternar(l(null, null, null), 0, g)
        assertEquals(listOf("s2", "s2", null), a.ss()) // s1 = id do grupo, s2 = normalização
        val b = Supersets.alternar(a, 1, g)           // liga o 3.º ao grupo
        assertEquals(listOf("s3", "s3", "s3"), b.ss())
        val c = Supersets.alternar(b, 0, g)           // separa: 2.º e 3.º ficam noutro superset
        assertEquals(listOf(null, "s5", "s5"), c.ss())
        // sem seguinte: fica igual (sem normalizar)
        val d = l("x", null)
        assertSame(d, Supersets.alternar(d, 1, g))
    }

    @Test
    fun `ligar a um exercicio que ja esta em superset junta o grupo todo`() {
        val r = Supersets.alternar(l(null, "q", "q", null), 0, contador())
        assertEquals(1, r.subList(0, 3).map { it.ss }.toSet().size)
        assertTrue(r[0].ss != null)
        assertEquals(null, r[3].ss)
    }

    @Test
    fun `separar a meio de um superset`() {
        val r = Supersets.alternar(l("q", "q", "q", "q"), 1, contador())
        assertEquals(r[0].ss, r[1].ss)
        assertEquals(r[2].ss, r[3].ss)
        assertTrue(r[0].ss != r[2].ss && r[0].ss != null && r[2].ss != null)
    }

    @Test
    fun `tirar do superset`() {
        assertEquals(listOf(null, null, null), Supersets.tirar(l("q", "q", "q"), 1, contador()).ss())
        val r = Supersets.tirar(l("q", "q", "q"), 0, contador())
        assertEquals(null, r[0].ss)
        assertEquals(r[1].ss, r[2].ss)
    }

    @Test
    fun `versao para rotinas`() {
        val r = listOf(ExRotina("a"), ExRotina("b"), ExRotina("c"))
        val x = Supersets.alternar(r, 1, contador())
        assertEquals(listOf(null, "s2", "s2"), x.map { it.ss })
        assertTrue(Supersets.ligadoAoSeguinte(x, 1))
        assertEquals(mapOf("s2" to 'A'), Supersets.letras(x))
        assertEquals(listOf(null, null, null), Supersets.tirar(x, 2, contador()).map { it.ss })
        assertEquals(listOf(null, null), Supersets.normalizar(listOf(ExRotina("a", ss = "z"), ExRotina("b")), contador()).map { it.ss })
    }

    /** [feitas] de [total] séries feitas. */
    private fun ex(ss: String?, feitas: Int, total: Int) =
        ExTreino(exId = "e", ss = ss, series = List(total) { Serie(feito = it < feitas) })

    @Test
    fun `exercicio atual e o primeiro com series por fazer`() {
        assertEquals(0, Supersets.exAtual(listOf(ex(null, 1, 3), ex(null, 0, 3))))
        assertEquals(1, Supersets.exAtual(listOf(ex(null, 3, 3), ex(null, 0, 3))))
        assertEquals(-1, Supersets.exAtual(listOf(ex(null, 3, 3), ex(null, 2, 2))))
        assertEquals(-1, Supersets.exAtual(emptyList()))
        assertEquals(1, Supersets.exAtual(listOf(ex(null, 0, 0), ex(null, 0, 1))))
    }

    @Test
    fun `num superset o atual e o que tem menos series feitas`() {
        assertEquals(1, Supersets.exAtual(listOf(ex("p", 1, 3), ex("p", 0, 3), ex(null, 0, 3))))
        assertEquals(0, Supersets.exAtual(listOf(ex("p", 1, 3), ex("p", 1, 3))))
        assertEquals(0, Supersets.exAtual(listOf(ex("p", 2, 3), ex("p", 1, 1))))
        assertEquals(0, Supersets.exAtual(listOf(ex("p", 2, 3), ex("q", 0, 3))))
    }
}
