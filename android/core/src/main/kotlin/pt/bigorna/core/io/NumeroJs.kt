package pt.bigorna.core.io

import pt.bigorna.core.util.Num

/** Números escritos e arredondados como em JavaScript (CSV e textos que usam `String(n)`); ver [Num]. */
object NumeroJs {
    /** Igual a `String(n)` em JavaScript. */
    fun texto(n: Double): String = Num.js(n)

    /** Igual a `String(n)` em JavaScript para um inteiro. */
    fun texto(n: Int): String = n.toString()

    /** Igual a `Math.round(x)` em JavaScript (metades arredondam para +∞). */
    fun arredondar(x: Double): Double = Num.arredondar(x)
}
