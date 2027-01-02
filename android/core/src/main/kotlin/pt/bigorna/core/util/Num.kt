package pt.bigorna.core.util

import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import kotlin.math.floor

/**
 * Números como na app web: leitura tolerante (`num()`), formatação pt-PT (`fmtN`, `fmtKg`)
 * e as particularidades do JavaScript (`Math.round`, `String(n)`).
 */
object Num {
    /** Espaço não quebrável U+00A0: separador de milhares do pt-PT. */
    const val NBSP = ' '

    /**
     * Igual a `num()` da web: `null`/`""` → null; senão troca a **primeira** vírgula por ponto e lê o prefixo
     * numérico como `parseFloat` (ignora espaços no início e lixo no fim: `"12abc"` → 12; `"12,5"` → 12.5;
     * `"1,2,3"` → 1.2). Sem número ou não finito → null.
     */
    fun ler(texto: String?): Double? =
        if (texto.isNullOrEmpty()) null else Nativo.op(Op.NUM_LER, { texto(texto) }) { realOu() }

    /**
     * Igual a `fmtN(n, d)` da web: arredonda a [casas] casas como `Math.round(n*10^d)/10^d` e escreve em pt-PT:
     * vírgula decimal, sem zeros à direita (no máximo 3 casas), separador de milhares U+00A0 **só a partir de
     * 10 000** (`1234,5` mas `12 345`). `null` → `""`.
     */
    fun fmtN(n: Double?, casas: Int = 2): String =
        if (n == null) "" else Nativo.op(Op.NUM_FMT, { real(n); int(casas) }) { texto() }

    /** Igual a `fmtKg(n)`: `fmtN(n, 1)` com espaço normal em vez do U+00A0 (ex.: `"12 345,5"`). */
    fun fmtKg(n: Double?): String = if (n == null) "" else Nativo.op(Op.NUM_KG, { real(n) }) { texto() }

    /** Primeiro número de um texto (ponto ou vírgula decimal): `"8-12"` → 8; sem números → null. */
    fun primeiroNum(t: String?): Double? =
        if (t.isNullOrEmpty()) null else Nativo.op(Op.NUM_PRIMEIRO, { texto(t) }) { realOu() }

    /** Maior número de um texto: `"8-12"` → 12, `"10"` → 10; sem números → null. */
    fun topoAlvo(t: String?): Double? =
        if (t.isNullOrEmpty()) null else Nativo.op(Op.NUM_TOPO, { texto(t) }) { realOu() }

    /**
     * Igual a `Math.round(x)` do JavaScript: o inteiro mais próximo, metades para +∞
     * (`2.5` → 3, `-2.5` → -2, `-0.4` → -0). Diferente de [kotlin.math.round] (metades para o par).
     */
    fun arredondar(x: Double): Double {
        if (x.isNaN() || x.isInfinite()) return x
        val f = floor(x)
        val r = if (x - f >= 0.5) f + 1 else f
        // o JS devolve -0 para valores em [-0.5, 0)
        return if (r == 0.0 && (x < 0 || 1.0 / x < 0)) -0.0 else r
    }

    /** `Math.round(x)` como inteiro. */
    fun arredondarInt(x: Double): Long = arredondar(x).toLong()

    /** Arredonda a 2 casas como a web (`Math.round(x*100)/100`). */
    fun arredondar2(x: Double): Double = arredondar(x * 100) / 100

    /**
     * Igual a `String(n)` / `` `${n}` `` em JavaScript: ponto decimal, inteiros sem ".0", sem separadores
     * (ex.: `8.0` → `"8"`, `8.5` → `"8.5"`); notação exponencial só fora de [1e-6, 1e21).
     */
    fun js(n: Double): String = Nativo.op(Op.NUM_JS, { real(n) }) { texto() }

    /** `String(n)` do JavaScript para um número opcional (`null` → `""`). */
    fun js(n: Double?): String = if (n == null) "" else js(n as Double)
}
