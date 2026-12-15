package pt.bigorna.core.estatisticas

import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GraficoTest {
    private val zona = ZoneId.of("Europe/Lisbon")
    private fun ms(a: Int, m: Int, d: Int) = LocalDateTime.of(a, m, d, 12, 0).atZone(zona).toInstant().toEpochMilli()

    @Test
    fun `escala vertical e passo da grelha`() {
        val e = Grafico.escala(listOf(10.0, 20.0))
        assertEquals(8.5, e.y0)
        assertEquals(21.5, e.y1)
        assertEquals(5.0, e.passo)
        assertEquals(listOf(10.0, 15.0, 20.0), e.valoresGrelha())

        val plano = Grafico.escala(listOf(5.0, 5.0)) // pad = 5 × 0,1
        assertEquals(4.5, plano.y0)
        assertEquals(5.5, plano.y1)
        assertEquals(0.2, plano.passo, 1e-12)
        assertEquals(5, plano.valoresGrelha().size)

        val zero = Grafico.escala(listOf(0.0, 0.0)) // pad = 1, mínimo em 0
        assertEquals(0.0, zero.y0)
        assertEquals(1.0, zero.y1)

        val grande = Grafico.escala(listOf(60.0, 140.0)) // pad 12 → 48..152, r = 26 → n = 2,6 → 2 × 10
        assertEquals(20.0, grande.passo)
        assertEquals(listOf(60.0, 80.0, 100.0, 120.0, 140.0), grande.valoresGrelha())
        assertEquals(10.0, Grafico.escala(listOf(0.5, 30.0)).passo, "r ≈ 8,2 → n ≥ 7 → 10")
    }

    @Test
    fun `desenho em pixeis`() {
        val pts = listOf(Ponto(ms(2026, 1, 1), 1.0), Ponto(ms(2026, 1, 6), 3.0), Ponto(ms(2026, 1, 11), 3.0), Ponto(ms(2026, 1, 21), 2.0))
        val d = Grafico.desenhar(pts, 300f, 200f, "kg", comRecorde = true, zona = zona)!!
        assertEquals(48f, d.xs.first())
        assertEquals(282f, d.xs.last())
        assertEquals(48f + 234f * 5 / 20, d.xs[1], 1e-3f)
        assertEquals(170f, d.base)
        // y0 = max(0, 1 − 0,3) = 0,7; y1 = 3,3
        assertEquals(18f + 152f * (1 - (1.0 - 0.7) / 2.6).toFloat(), d.ys[0], 1e-3f)
        assertEquals(18f + 152f * (1 - (3.0 - 0.7) / 2.6).toFloat(), d.ys[1], 1e-3f)
        assertEquals(2, d.recorde, "o último dos empatados")
        assertTrue(d.marcadores)
        assertEquals("2 kg", d.textoUltimo)
        assertEquals(d.xs.last() - 8f, d.xTextoUltimo)
        assertEquals(d.ys.last() - 10f, d.yTextoUltimo)
        assertEquals("1/01", d.rotuloInicio)
        assertEquals("21/01", d.rotuloFim)
        assertEquals(192f, d.yRotulosX)
        assertEquals(40f, d.xTextoGrelha)
        assertEquals(listOf("1", "1,5", "2", "2,5", "3"), d.grelha.map { it.texto })
        assertEquals(48f, d.grelhaX0)
        assertEquals(282f, d.grelhaX1)
    }

    @Test
    fun `casos limite`() {
        assertNull(Grafico.desenhar(listOf(Ponto(0, 1.0)), 300f, 200f, "kg", true))
        assertNull(Grafico.desenhar(listOf(Ponto(0, 1.0), Ponto(1, 2.0)), 0f, 200f, "kg", true))
        val muitos = (0 until 41).map { Ponto(ms(2025, 1, 1) + it * 86_400_000L * 10, it.toDouble() + 1) }
        val d = Grafico.desenhar(muitos, 300f, 200f, "", comRecorde = false, densidade = 2f, zona = zona)!!
        assertFalse(d.marcadores)
        assertNull(d.recorde)
        assertEquals("01/2025", d.rotuloInicio, "mais de 300 dias")
        assertEquals("02/2026", d.rotuloFim)
        assertEquals(96f, d.xs.first())
        assertEquals(264f, d.xs.last())
        assertEquals("41 ", d.textoUltimo)
        // dois pontos no mesmo instante não dividem por zero
        val iguais = Grafico.desenhar(listOf(Ponto(5, 1.0), Ponto(5, 2.0)), 100f, 100f, "s", false)!!
        assertEquals(48f, iguais.xs[0])
    }
}
