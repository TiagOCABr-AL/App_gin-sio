package pt.bigorna.core.io

import java.math.BigDecimal
import kotlin.math.abs
import kotlin.math.floor

/**
 * Números escritos e arredondados como em JavaScript, para paridade exata com a app web
 * (CSV, textos que usam `String(n)` ou `${n}`, `Math.round`).
 */
object NumeroJs {

    /**
     * Igual a `String(n)` em JavaScript: ponto decimal, sem separador de milhares, inteiros sem ".0",
     * notação exponencial só fora de [1e-7, 1e21) (ex.: `1e+21`, `1.5e-7`), `-0` escreve-se `0`.
     */
    fun texto(n: Double): String {
        if (n.isNaN()) return "NaN"
        if (n == Double.POSITIVE_INFINITY) return "Infinity"
        if (n == Double.NEGATIVE_INFINITY) return "-Infinity"
        if (n == 0.0) return "0"
        val sinal = if (n < 0) "-" else ""
        // Double.toString dá a representação mais curta que volta ao mesmo double (como o JS).
        val bd = BigDecimal(abs(n).toString()).stripTrailingZeros()
        val dig = bd.unscaledValue().toString()
        val k = dig.length
        val e = k - bd.scale() // valor = 0.dig × 10^e  (o "n" do algoritmo do ECMAScript)
        val corpo = when {
            e in k..21 -> dig + "0".repeat(e - k)
            e in 1..21 -> dig.substring(0, e) + "." + dig.substring(e)
            e in -5..0 -> "0." + "0".repeat(-e) + dig
            else -> {
                val exp = e - 1
                val s = if (exp >= 0) "+" else "-"
                val mant = if (k == 1) dig else dig[0] + "." + dig.substring(1)
                mant + "e" + s + abs(exp)
            }
        }
        return sinal + corpo
    }

    /** Igual a `String(n)` em JavaScript para um inteiro. */
    fun texto(n: Int): String = n.toString()

    /** Igual a `Math.round(x)` em JavaScript (metades arredondam para +∞: `Math.round(-2.5) = -2`). */
    fun arredondar(x: Double): Double {
        if (x.isNaN() || x.isInfinite()) return x
        val f = floor(x)
        return if (x - f >= 0.5) f + 1 else f
    }
}
