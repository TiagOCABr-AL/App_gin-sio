package pt.bigorna.core.io

import kotlin.test.Test
import kotlin.test.assertEquals

/** Valores esperados obtidos a correr `String(n)` e `Math.round` no node. */
class NumeroJsTest {

    @Test
    fun `texto igual a String(n) do JavaScript`() {
        val casos = listOf(
            0.0 to "0", -0.0 to "0", 1.0 to "1", -1.0 to "-1", 0.1 to "0.1", 0.5 to "0.5", 2.5 to "2.5",
            12.5 to "12.5", 7.25 to "7.25", 1e21 to "1e+21", 1e-7 to "1e-7", 1.5e-7 to "1.5e-7",
            123456789012.0 to "123456789012", 0.000001 to "0.000001", 1.0 / 3 to "0.3333333333333333",
            100.0 to "100", 1e20 to "100000000000000000000", 123e-20 to "1.23e-18", 5.2 to "5.2", 30.5 to "30.5",
            -12.75 to "-12.75", 0.1 + 0.2 to "0.30000000000000004", 9007199254740992.0 to "9007199254740992",
            1e300 to "1e+300", Double.NaN to "NaN", Double.POSITIVE_INFINITY to "Infinity",
        )
        for ((n, esperado) in casos) assertEquals(esperado, NumeroJs.texto(n), "String($n)")
    }

    @Test
    fun `arredondar igual a Math round`() {
        assertEquals(3.0, NumeroJs.arredondar(2.5))
        assertEquals(-2.0, NumeroJs.arredondar(-2.5))
        assertEquals(1833.0, NumeroJs.arredondar(30.55 * 60))
        assertEquals(0.0, NumeroJs.arredondar(0.49999999999999994))
        assertEquals(305.0, NumeroJs.arredondar(1830.0 / 6))
    }
}
