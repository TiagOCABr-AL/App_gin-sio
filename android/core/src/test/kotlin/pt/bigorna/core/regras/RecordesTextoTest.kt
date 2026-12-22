package pt.bigorna.core.regras

import org.junit.jupiter.api.Test
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.regras.Fx.a
import pt.bigorna.core.regras.Fx.s
import kotlin.test.assertEquals

class RecordesTest {
    @Test
    fun e1rm() {
        assertEquals(100.0, Recordes.e1rm(s(100.0, 1.0)))
        assertEquals(100.0 * (1 + 10.0 / 30), Recordes.e1rm(s(100.0, 10.0)))
        assertEquals(0.0, Recordes.e1rm(s(null, 10.0)))
        assertEquals(0.0, Recordes.e1rm(s(50.0, 0.0)))
        assertEquals(0.0, Recordes.e1rm(s(0.0, 5.0)))
    }

    @Test
    fun principal() {
        assertEquals(10008.0, Recordes.principal(TipoEx.PC, s(10.0, 8.0)))
        assertEquals(8.0, Recordes.principal(TipoEx.PC, s(null, 8.0)))
        assertEquals(12.0, Recordes.principal(TipoEx.REPS, s(99.0, 12.0)))
        assertEquals(45.0, Recordes.principal(TipoEx.TEMPO, s(seg = 45.0)))
        assertEquals(5.2, Recordes.principal(TipoEx.DIST, s(km = 5.2, min = 30.0)))
        assertEquals(Recordes.e1rm(s(60.0, 5.0)), Recordes.principal(TipoEx.KG, s(60.0, 5.0)))
        assertEquals(66.5, Recordes.meioKg(66.6666))
        assertEquals(67.0, Recordes.meioKg(66.75)) // metade arredonda para cima
    }
}

class TextoSerieTest {
    @Test
    fun `textoSerie por tipo`() {
        assertEquals("22,5 kg × 10", TextoSerie.de(TipoEx.KG, s(22.5, 10.0)))
        assertEquals("0 kg × 8", TextoSerie.de(TipoEx.KG, s(null, 8.0)))
        assertEquals("20 kg × 0", TextoSerie.de(TipoEx.KG, s(20.0, null)))
        assertEquals("12 345,5 kg × 1", TextoSerie.de(TipoEx.KG, s(12345.5, 1.0)))
        assertEquals("", TextoSerie.de(TipoEx.KG, s()))
        assertEquals("", TextoSerie.de(TipoEx.KG, null))
        assertEquals("12 reps", TextoSerie.de(TipoEx.REPS, s(reps = 12.0)))
        assertEquals("8.5 reps", TextoSerie.de(TipoEx.REPS, s(reps = 8.5))) // String(n) do JS
        assertEquals("8 reps +5 kg", TextoSerie.de(TipoEx.PC, s(5.0, 8.0)))
        assertEquals("8 reps +2,5 kg", TextoSerie.de(TipoEx.PC, s(2.5, 8.0)))
        assertEquals("8 reps", TextoSerie.de(TipoEx.PC, s(0.0, 8.0)))
        assertEquals("", TextoSerie.de(TipoEx.PC, s(5.0, null)))
        assertEquals("45 s", TextoSerie.de(TipoEx.TEMPO, s(seg = 45.0)))
        assertEquals("5,25 km · 30 min", TextoSerie.de(TipoEx.DIST, s(km = 5.25, min = 30.0)))
        assertEquals("0 km · 12,5 min", TextoSerie.de(TipoEx.DIST, s(min = 12.5)))
        assertEquals("—", TextoSerie.anterior(TipoEx.KG, null))
    }

    @Test
    fun `rotulos extra e detalhe`() {
        val l = listOf(a(), s(), s(), s(tipo = TipoSerie.F), s(), s(tipo = TipoSerie.D))
        assertEquals(listOf("A", "1", "2", "F", "3", "D"), TextoSerie.rotulos(l))
        assertEquals("RPE 8,5", TextoSerie.extra(s(rpe = 8.5)))
        assertEquals("RPE 9 · custou", TextoSerie.extra(s(rpe = 9.0, nota = "custou")))
        assertEquals("custou", TextoSerie.extra(s(nota = "custou")))
        assertEquals("", TextoSerie.extra(s()))
        assertEquals("RPE 8 · 1RM ≈ 66,7 kg", TextoSerie.detalhe(TipoEx.KG, s(50.0, 10.0, rpe = 8.0)))
        assertEquals("", TextoSerie.detalhe(TipoEx.PC, s(50.0, 10.0)))
    }

    @Test
    fun `linha do aviso de recorde`() {
        val r = RecordeVivo("Supino", "30 kg × 10", 40.0, 36.6667, TipoEx.KG)
        assertEquals("30 kg × 10 · 1RM estimado 40 kg (antes 36,5 kg)", r.linha)
        assertEquals("12 reps", RecordeVivo("Flexões", "12 reps", 0.0, 0.0, TipoEx.REPS).linha)
    }
}
