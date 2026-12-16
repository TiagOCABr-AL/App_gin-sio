package pt.bigorna.core.util

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

/**
 * Números como na app web: leitura tolerante (`num()`), formatação pt-PT (`fmtN`, `fmtKg`)
 * e as particularidades do JavaScript (`Math.round`, `String(n)`).
 */
object Num {
    /** Espaço não quebrável U+00A0: separador de milhares do pt-PT. */
    const val NBSP = ' '

    private val PREFIXO_NUM = Regex("^[+-]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?")
    private val UM_NUM = Regex("\\d+([.,]\\d+)?")

    /**
     * Igual a `num()` da web: `null`/`""` → null; senão troca a **primeira** vírgula por ponto e lê o prefixo
     * numérico como `parseFloat` (ignora espaços no início e lixo no fim: `"12abc"` → 12; `"12,5"` → 12.5;
     * `"1,2,3"` → 1.2). Sem número ou não finito → null.
     */
    fun ler(texto: String?): Double? {
        if (texto.isNullOrEmpty()) return null
        val s = texto.replaceFirst(',', '.').trimStart { eEspacoJs(it) }
        val m = PREFIXO_NUM.find(s) ?: return null
        val v = m.value.toDoubleOrNull() ?: return null
        return if (v.isFinite()) v else null
    }

    /**
     * Igual a `fmtN(n, d)` da web: arredonda a [casas] casas como `Math.round(n*10^d)/10^d` e escreve em pt-PT:
     * vírgula decimal, sem zeros à direita (no máximo 3 casas), separador de milhares U+00A0 **só a partir de
     * 10 000** (`1234,5` mas `12 345`). `null` → `""`.
     */
    fun fmtN(n: Double?, casas: Int = 2): String {
        if (n == null) return ""
        val f = 10.0.pow(casas)
        return ptPT(arredondar(n * f) / f)
    }

    /** Igual a `fmtKg(n)`: `fmtN(n, 1)` com espaço normal em vez do U+00A0 (ex.: `"12 345,5"`). */
    fun fmtKg(n: Double?): String = fmtN(n, 1).replace(NBSP, ' ')

    /** Primeiro número de um texto (ponto ou vírgula decimal): `"8-12"` → 8; sem números → null. */
    fun primeiroNum(t: String?): Double? = UM_NUM.find(t ?: "")?.let { ler(it.value) }

    /** Maior número de um texto: `"8-12"` → 12, `"10"` → 10; sem números → null. */
    fun topoAlvo(t: String?): Double? = UM_NUM.findAll(t ?: "").mapNotNull { ler(it.value) }.maxOrNull()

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
    fun js(n: Double): String {
        if (n.isNaN()) return "NaN"
        if (n.isInfinite()) return if (n > 0) "Infinity" else "-Infinity"
        if (n == 0.0) return "0"
        val sinal = if (n < 0) "-" else ""
        val bd = BigDecimal(abs(n).toString()).stripTrailingZeros()
        val dig = bd.unscaledValue().toString()
        val k = dig.length
        val e = k - bd.scale()
        val corpo = when {
            e in k..21 -> dig + "0".repeat(e - k)
            e in 1..21 -> dig.substring(0, e) + "." + dig.substring(e)
            e in -5..0 -> "0." + "0".repeat(-e) + dig
            else -> {
                val exp = e - 1
                val mant = if (k == 1) dig else dig[0] + "." + dig.substring(1)
                mant + "e" + (if (exp >= 0) "+" else "-") + abs(exp)
            }
        }
        return sinal + corpo
    }

    /** `String(n)` do JavaScript para um número opcional (`null` → `""`). */
    fun js(n: Double?): String = if (n == null) "" else js(n as Double)

    /**
     * `toLocaleString('pt-PT')` de um número já arredondado: até 3 casas (metade para o par, como o ICU),
     * vírgula decimal, grupos de 3 com U+00A0 só quando a parte inteira tem 5 ou mais algarismos.
     */
    private fun ptPT(v: Double): String {
        if (v.isNaN()) return "NaN"
        if (v.isInfinite()) return if (v > 0) "∞" else "-∞"
        val negativo = v < 0 || (v == 0.0 && 1.0 / v < 0)
        val bd = BigDecimal(abs(v).toString()).setScale(3, RoundingMode.HALF_EVEN).stripTrailingZeros()
        val txt = bd.toPlainString()
        val ponto = txt.indexOf('.')
        val inteiro = if (ponto < 0) txt else txt.substring(0, ponto)
        val frac = if (ponto < 0) "" else txt.substring(ponto + 1)
        val sb = StringBuilder()
        if (negativo) sb.append('-')
        if (inteiro.length >= 5) {
            val primeiro = inteiro.length % 3
            for ((k, c) in inteiro.withIndex()) {
                if (k > 0 && (k - primeiro) % 3 == 0) sb.append(NBSP)
                sb.append(c)
            }
        } else sb.append(inteiro)
        if (frac.isNotEmpty()) sb.append(',').append(frac)
        return sb.toString()
    }

    /** Espaços que o `parseFloat` do JS ignora no início (StrWhiteSpaceChar). */
    private fun eEspacoJs(c: Char): Boolean =
        c.isWhitespace() || c == ' ' || c == '﻿' || Character.getType(c) == Character.SPACE_SEPARATOR.toInt()
}
