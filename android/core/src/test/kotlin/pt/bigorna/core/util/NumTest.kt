package pt.bigorna.core.util

import org.junit.jupiter.api.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NumTest {
    private val nb = ' '

    /** valor, fmtN(v), fmtN(v,1), fmtKg(v), fmtN(v,0) — valores tirados do Node (ICU) com o código da web. */
    private val tabela = listOf(
        row(0.0, "0", "0", "0", "0"),
        row(1.0, "1", "1", "1", "1"),
        row(1234.5, "1234,5", "1234,5", "1234,5", "1235"),
        row(12345.0, "12 345", "12 345", "12 345", "12 345"),
        row(12345.678, "12 345,68", "12 345,7", "12 345,7", "12 346"),
        row(1000000.0, "1 000 000", "1 000 000", "1 000 000", "1 000 000"),
        row(-12345.5, "-12 345,5", "-12 345,5", "-12 345,5", "-12 345"),
        row(0.005, "0,01", "0", "0", "0"),
        row(2.675, "2,68", "2,7", "2,7", "3"),
        row(1.005, "1", "1", "1", "1"),
        row(0.125, "0,13", "0,1", "0,1", "0"),
        row(-0.5, "-0,5", "-0,5", "-0,5", "-0"),
        row(-0.004, "-0", "-0", "-0", "-0"),
        row(9999.99, "9999,99", "10 000", "10 000", "10 000"),
        row(9999.996, "10 000", "10 000", "10 000", "10 000"),
        row(99999.5, "99 999,5", "99 999,5", "99 999,5", "100 000"),
        row(0.1 + 0.2, "0,3", "0,3", "0,3", "0"),
        row(22.5, "22,5", "22,5", "22,5", "23"),
        row(42.5, "42,5", "42,5", "42,5", "43"),
        row(1.25, "1,25", "1,3", "1,3", "1"),
        row(1.35, "1,35", "1,4", "1,4", "1"),
        row(-1.25, "-1,25", "-1,2", "-1,2", "-1"),
        row(123456789.123, "123 456 789,12", "123 456 789,1", "123 456 789,1", "123 456 789"),
        row(1e15, "1 000 000 000 000 000", "1 000 000 000 000 000", "1 000 000 000 000 000", "1 000 000 000 000 000"),
        row(0.045, "0,05", "0", "0", "0"),
        row(10.005, "10,01", "10", "10", "10"),
    )

    private data class Linha(val v: Double, val n2: String, val n1: String, val kg: String, val n0: String)
    private fun row(v: Double, n2: String, n1: String, kg: String, n0: String) =
        Linha(v, n2.replace(' ', nb), n1.replace(' ', nb), kg, n0.replace(' ', nb))

    @Test
    fun `fmtN e fmtKg iguais ao toLocaleString pt-PT da web`() {
        for (l in tabela) {
            assertEquals(l.n2, Num.fmtN(l.v), "fmtN(${l.v})")
            assertEquals(l.n1, Num.fmtN(l.v, 1), "fmtN(${l.v}, 1)")
            assertEquals(l.kg, Num.fmtKg(l.v), "fmtKg(${l.v})")
            assertEquals(l.n0, Num.fmtN(l.v, 0), "fmtN(${l.v}, 0)")
        }
    }

    @Test
    fun `milhares so a partir de 10 000 e com espaco nao quebravel`() {
        assertEquals("1234,5", Num.fmtN(1234.5))
        assertEquals("12${nb}345", Num.fmtN(12345.0))
        assertEquals("12 345", Num.fmtKg(12345.0))
        assertEquals("", Num.fmtN(null))
        assertEquals("", Num.fmtKg(null))
    }

    @Test
    fun `ler igual a num() da web`() {
        val casos = mapOf(
            "12,5" to 12.5, "12.5" to 12.5, " 7" to 7.0, "12abc" to 12.0, "1,2,3" to 1.2, "-3,5" to -3.5,
            ".5" to 0.5, "5." to 5.0, "1e3" to 1000.0, "1e" to 1.0, "+4" to 4.0, "0" to 0.0, "0,0" to 0.0,
            "12,5kg" to 12.5, "  8" to 8.0,
        )
        for ((t, v) in casos) assertEquals(v, Num.ler(t), "ler($t)")
        for (t in listOf(null, "", "abc", "Infinity", "  ", "-", ",")) assertNull(Num.ler(t), "ler($t)")
    }

    @Test
    fun `primeiroNum e topoAlvo`() {
        assertEquals(8.0, Num.primeiroNum("8-12"))
        assertEquals(12.0, Num.topoAlvo("8-12"))
        assertEquals(10.0, Num.primeiroNum("10"))
        assertEquals(10.0, Num.topoAlvo("10"))
        assertEquals(7.5, Num.primeiroNum("7,5 a 10"))
        assertEquals(10.0, Num.topoAlvo("7,5 a 10"))
        assertEquals(45.0, Num.topoAlvo("30-45 s"))
        assertNull(Num.primeiroNum(""))
        assertNull(Num.primeiroNum(null))
        assertNull(Num.topoAlvo("máx"))
    }

    @Test
    fun `arredondar como Math round do JS`() {
        assertEquals(13.0, Num.arredondar(12.5))
        assertEquals(18.0, Num.arredondar(17.5))
        assertEquals(21.0, Num.arredondar(21.25))
        assertEquals(-2.0, Num.arredondar(-2.5))
        assertEquals(3.0, Num.arredondar(2.5))
        assertEquals(0.0, Num.arredondar(0.49999999999999994))
        val z = Num.arredondar(-0.4)
        assertTrue(z == 0.0 && 1.0 / z < 0, "Math.round(-0.4) = -0")
        assertEquals(2.68, Num.arredondar2(2.675))
    }

    @Test
    fun `js igual a String(n)`() {
        assertEquals("8", Num.js(8.0))
        assertEquals("8.5", Num.js(8.5))
        assertEquals("0.30000000000000004", Num.js(0.1 + 0.2))
        assertEquals("1e+21", Num.js(1e21))
        assertEquals("1e-7", Num.js(1e-7))
        assertEquals("123456789012", Num.js(123456789012.0))
        assertEquals("0", Num.js(-0.0))
        assertEquals("100", Num.js(100.0))
        assertEquals("0.000001", Num.js(0.000001))
        assertEquals("", Num.js(null as Double?))
    }
}

class IdsTest {
    @Test
    fun `formato do uid`() {
        val id = Ids.novo(1765790000000L, Random(1))
        assertTrue(id.startsWith(java.lang.Long.toString(1765790000000L, 36)))
        assertEquals(java.lang.Long.toString(1765790000000L, 36).length + 6, id.length)
        val re = Regex("^[A-Za-z0-9_-]{1,64}$")
        assertTrue(re.matches(Ids.novo()))
        assertTrue(Ids.superset().startsWith("s"))
        assertTrue(Ids.exercicio().startsWith("c-"))
        assertTrue(Regex("^[0-9a-z]+$").matches(Ids.novo()))
    }
}
