package pt.bigorna.core.util

import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Cor de destaque: a partir da cor que a pessoa escolheu, acerta tudo o que depende dela num tema.
 *
 * As mesmas contas da web (`static/cores.js`); `testes/cores.json` confirma que dão o mesmo.
 * As cores são `0xRRGGBB`. Sem cor escolhida ("") não se usa: ficam as cores de origem do tema.
 *
 * @property acc o destaque, clareado (tema escuro) ou escurecido (tema claro) até se ler bem sobre o fundo.
 * @property tinta texto e ícones por cima de [acc]: escuro ou branco, o que se ler melhor.
 * @property ss as seis cores dos supersets, rodadas com o destaque (guardam a distância entre si e em relação a ele).
 */
data class PaletaDestaque(val acc: Int, val tinta: Int, val ss: List<Int>) {

    private class Tema(val bg: Int, val sup: Int, val laranja: Int, val min: Double, val ss: List<Int>)

    /** Claridade, intensidade e matiz (graus), como o olho as vê. */
    private class Lch(val l: Double, val c: Double, val h: Double)

    companion object {
        /** Cores dos supersets de origem (com o laranja), por tema. */
        val SS_CLARO = listOf(0x0F7D78, 0x6D3FC4, 0x1D5FD1, 0x2F7A2A, 0xB0236A, 0x8A6400)
        val SS_ESCURO = listOf(0x3CC9C0, 0xA887F0, 0x6C9FF5, 0x6CCB5F, 0xF27AB7, 0xE0B234)

        private val CLARO = Tema(0xF6F3EE, 0xFFFFFF, 0xC63F0B, 4.5, SS_CLARO)
        private val ESCURO = Tema(0x121110, 0x1B1A18, 0xFF6A2B, 5.0, SS_ESCURO)
        private const val TINTA_ESCURA = 0x1B1916
        private const val TINTA_CLARA = 0xFFFFFF

        /** A paleta para o destaque [cor] (`0xRRGGBB`) no tema [escuro] ou claro. */
        fun de(cor: Int, escuro: Boolean): PaletaDestaque {
            val t = if (escuro) ESCURO else CLARO
            val lch = oklch(cor)
            val acc = legivel(cor, lch, t.bg, t.min, escuro)
            val roda = if (lch.c < .03) 0.0 else lch.h - oklch(t.laranja).h // cinzentos não têm matiz
            val ss = if (roda == 0.0) t.ss else t.ss.map { s ->
                val o = oklch(s)
                val novo = Lch(o.l, o.c, o.h + roda)
                legivel(deOklch(novo.l, novo.c, novo.h), novo, t.sup, t.min, escuro)
            }
            return PaletaDestaque(acc, if (contraste(acc, TINTA_ESCURA) > contraste(acc, TINTA_CLARA)) TINTA_ESCURA else TINTA_CLARA, ss)
        }

        /** Contraste entre duas cores (WCAG, 1 a 21). */
        fun contraste(a: Int, b: Int): Double {
            val x = luz(a)
            val y = luz(b)
            return (max(x, y) + .05) / (min(x, y) + .05)
        }

        private fun canais(cor: Int) = DoubleArray(3) { linear((cor shr (16 - 8 * it) and 0xFF) / 255.0) }

        private fun linear(v: Double) = if (v <= .04045) v / 12.92 else ((v + .055) / 1.055).pow(2.4)

        private fun gama(v: Double) = if (v <= .0031308) 12.92 * v else 1.055 * v.pow(1 / 2.4) - .055

        private fun luz(cor: Int): Double = canais(cor).let { (r, g, b) -> .2126 * r + .7152 * g + .0722 * b }

        private fun oklch(cor: Int): Lch {
            val (r, g, b) = canais(cor)
            val l = cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b)
            val m = cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b)
            val s = cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b)
            val x = 1.9779984951 * l - 2.428592205 * m + .4505937099 * s
            val y = .0259040371 * l + .7827717662 * m - .808675766 * s
            return Lch(.2104542553 * l + .793617785 * m - .0040720468 * s, hypot(x, y), Math.toDegrees(atan2(y, x)))
        }

        /** Volta a RGB; se a cor não existir no ecrã com essa intensidade, baixa-a até existir. */
        private fun deOklch(claridade: Double, intensidade: Double, matiz: Double): Int {
            var c0 = intensidade
            val rad = Math.toRadians(matiz)
            while (true) {
                val c = max(0.0, c0)
                val a = c * cos(rad)
                val b = c * sin(rad)
                val l = (claridade + .3963377774 * a + .2158037573 * b).pow(3)
                val m = (claridade - .1055613458 * a - .0638541728 * b).pow(3)
                val s = (claridade - .0894841775 * a - 1.291485548 * b).pow(3)
                val rgb = doubleArrayOf(
                    4.0767416621 * l - 3.3077115913 * m + .2309699292 * s,
                    -1.2684380046 * l + 2.6097574011 * m - .3413193965 * s,
                    -.0041960863 * l - .7034186147 * m + 1.707614701 * s,
                )
                if (c == 0.0 || rgb.all { it > -.0005 && it < 1.0005 }) {
                    return rgb.fold(0) { cor, v -> (cor shl 8) or floor(gama(v.coerceIn(0.0, 1.0)) * 255 + .5).toInt().coerceIn(0, 255) }
                }
                c0 -= .004
            }
        }

        /** Clareia (tema escuro) ou escurece (tema claro) até se ler bem sobre [fundo]. */
        private fun legivel(cor: Int, lch: Lch, fundo: Int, minimo: Double, escuro: Boolean): Int {
            var hex = cor
            var l = lch.l
            while (contraste(hex, fundo) < minimo && if (escuro) l < 1 else l > 0) {
                l += if (escuro) .01 else -.01
                hex = deOklch(l, lch.c, lch.h)
            }
            return hex
        }
    }
}
