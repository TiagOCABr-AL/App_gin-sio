package pt.bigorna.core.regras

import org.junit.jupiter.api.Test
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.regras.Fx.DIA
import pt.bigorna.core.regras.Fx.FLEXOES
import pt.bigorna.core.regras.Fx.FUNDOS
import pt.bigorna.core.regras.Fx.PRANCHA
import pt.bigorna.core.regras.Fx.SUPERMAN
import pt.bigorna.core.regras.Fx.SUPINO
import pt.bigorna.core.regras.Fx.T0
import pt.bigorna.core.regras.Fx.a
import pt.bigorna.core.regras.Fx.analise
import pt.bigorna.core.regras.Fx.ex
import pt.bigorna.core.regras.Fx.p
import pt.bigorna.core.regras.Fx.s
import pt.bigorna.core.regras.Fx.treino
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AnaliseTest {
    private val medidas = listOf(
        Medida("m1", data = T0, peso = 80.0),
        Medida("m2", data = T0 + 5 * DIA, peso = 0.0),      // peso 0 ignorado (como `!m.peso`)
        Medida("m3", data = T0 + 10 * DIA, gordura = 15.0), // sem peso
        Medida("m4", data = T0 + 20 * DIA, peso = 82.0),
    )

    @Test
    fun pesoEm() {
        val an = analise(medidas = medidas)
        assertEquals(80.0, an.pesoEm(T0 - 30 * DIA))         // antes de tudo → o primeiro
        assertEquals(80.0, an.pesoEm(T0 - DIA))              // data <= ms + 24 h
        assertEquals(80.0, an.pesoEm(T0 + 18 * DIA))
        assertEquals(82.0, an.pesoEm(T0 + 19 * DIA))         // 24 h de folga
        assertEquals(82.0, an.pesoEm(T0 + 100 * DIA))
        val sem = analise()
        assertEquals(0.0, sem.pesoEm(T0))
        assertNull(sem.pesoEmOuNull(T0))
        // medidas fora de ordem também funcionam
        assertEquals(82.0, analise(medidas = medidas.reversed()).pesoEm(T0 + 50 * DIA))
    }

    @Test
    fun `volume com fracoes do peso corporal e sem aquecimentos`() {
        val an = analise(medidas = medidas)
        val t = treino(
            "t", T0 + DIA,
            ex(SUPINO, a(10.0, 10.0), s(20.0, 10.0), s(22.5, 8.0)),   // 200 + 180
            ex(FLEXOES, s(reps = 10.0), s(5.0, 10.0)),               // reps: extra ignorado → 0,65×80×10 ×2 = 1040
            ex(FUNDOS, s(10.0, 5.0)),                                // pc 100%: (10+80)×5 = 450
            ex(SUPERMAN, s(2.0, 10.0)),                              // pc 0%: 20
            ex(PRANCHA, s(seg = 60.0)),                              // tempo: 0
        )
        val e = an.estat(t)
        assertEquals(200.0 + 180.0 + 1040.0 + 450.0 + 20.0, e.volume, 1e-9)
        assertEquals(8, e.series) // inclui o aquecimento
        assertEquals(e.volume, an.volume(t))
        // sem peso registado o corpo não conta
        assertEquals(200.0 + 180.0 + 50.0 + 20.0, analise().volume(t), 1e-9)
    }

    @Test
    fun `resumo ao vivo so conta feitas`() {
        val an = analise()
        val t = Fx.ativo(ex(SUPINO, a(10.0, 10.0), s(20.0, 10.0), p(30.0, 10.0)), ex(PRANCHA, p(seg = 30.0)))
        val r = an.resumoVivo(t)
        assertEquals(ResumoVivo(200.0, 2, 2), r)
    }

    @Test
    fun `ultimo usa a primeira ocorrencia com series antesDe e semId`() {
        val e1 = ex(SUPINO, s(20.0, 10.0))
        val vazio = ex(SUPINO)
        val e3 = ex(SUPINO, s(25.0, 10.0))
        val an = analise(
            treino("a", T0, e1),
            treino("b", T0 + DIA, vazio, ex(SUPINO, s(99.0, 1.0))), // 1.ª ocorrência sem séries → salta o treino
            treino("c", T0 + 2 * DIA, e3),
        )
        assertSame(e3, an.ultimo(SUPINO))
        assertSame(e1, an.ultimo(SUPINO, antesDe = T0 + 2 * DIA))
        assertSame(e1, an.ultimo(SUPINO, semId = "c"))
        assertNull(an.ultimo(SUPINO, antesDe = T0))
        assertNull(an.ultimo("b-nada"))
        assertTrue(an.jaFeito(SUPINO, T0 + DIA + 1, null))
        assertFalse(an.jaFeito(SUPINO, T0, null))
        assertFalse(an.jaFeito(SUPINO, T0 + 1, "a"))
    }

    @Test
    fun melhorAntes() {
        val an = analise(
            treino("a", T0, ex(SUPINO, s(40.0, 10.0), s(60.0, 1.0, feito = null))),  // feito ausente conta
            treino("b", T0 + DIA, ex(SUPINO, s(100.0, 5.0, feito = false), a(90.0, 5.0))), // não feita e aquecimento não contam
            treino("c", T0 + 2 * DIA, ex(SUPINO, s(50.0, 10.0))),
        )
        val rmA = 60.0 // a 2.ª série (feito ausente, 60×1) bate 40×10
        assertEquals(rmA, an.melhorAntes(SUPINO, TipoEx.KG, T0 + DIA, null))
        assertEquals(0.0, an.melhorAntes(SUPINO, TipoEx.KG, T0, null))
        assertEquals(50.0 * (1 + 10.0 / 30), an.melhorAntes(SUPINO, TipoEx.KG, Long.MAX_VALUE, null))
        assertEquals(rmA, an.melhorAntes(SUPINO, TipoEx.KG, Long.MAX_VALUE, "c"))
        assertEquals(50.0 * (1 + 10.0 / 30), an.melhorAntes(SUPINO, TipoEx.KG, Long.MAX_VALUE, "a"))
        assertEquals(10.0, an.melhorAntes(SUPINO, TipoEx.REPS, Long.MAX_VALUE, null)) // por outro tipo
    }

    @Test
    fun `recordes so se ja feito antes e a bater o melhor`() {
        val h = treino("h", T0, ex(SUPINO, s(20.0, 10.0)))
        val an = analise(h)
        // primeira vez de um exercício: nunca é recorde
        val t1 = treino("x", T0 + DIA, ex(FLEXOES, s(reps = 30.0)), ex(SUPINO, s(20.0, 10.0), s(22.5, 10.0), s(22.5, 10.0)))
        assertEquals(mapOf(1 to 1), an.recordes(t1)) // primeira das empatadas
        // empate com o anterior não conta
        assertEquals(emptyMap(), an.recordes(treino("y", T0 + DIA, ex(SUPINO, s(20.0, 10.0)))))
        // só séries feitas (feito == true) e não aquecimento
        assertEquals(emptyMap(), an.recordes(treino("z", T0 + DIA, ex(SUPINO, s(30.0, 10.0, feito = false), a(30.0, 10.0)))))
        assertEquals(emptyMap(), an.recordes(treino("z", T0 + DIA, ex(SUPINO, s(30.0, 10.0, feito = null)))))
        // treino anterior ao histórico: não é recorde
        assertEquals(emptyMap(), an.recordes(treino("w", T0 - DIA, ex(SUPINO, s(90.0, 10.0)))))
        // o próprio treino (editado) não conta como histórico
        assertEquals(emptyMap(), an.recordes(treino("h", T0, ex(SUPINO, s(90.0, 10.0)))))
        // ocorrências repetidas avaliadas à parte
        assertEquals(mapOf(0 to 0, 1 to 0), an.recordes(treino("v", T0 + DIA, ex(SUPINO, s(21.0, 10.0)), ex(SUPINO, s(25.0, 10.0)))))
        assertEquals(listOf("Supino com halteres"), an.nomesRecordes(t1))
    }

    @Test
    fun `recorde ao vivo`() {
        val an = analise(treino("h", T0, ex(SUPINO, s(20.0, 10.0))), treino("g", T0 - DIA, ex(FUNDOS, s(5.0, 8.0))))
        // bate o anterior
        val t = Fx.ativo(ex(SUPINO, s(25.0, 10.0), p(20.0, 10.0)))
        val r = assertNotNull(an.recordeAoVivo(t, 0, 0))
        assertEquals("Supino com halteres", r.nome)
        assertEquals("25 kg × 10", r.serie)
        assertEquals(25.0 * (1 + 10.0 / 30), r.rm)
        assertEquals(20.0 * (1 + 10.0 / 30), r.antes)
        // não bate a melhor de hoje
        val t2 = Fx.ativo(ex(SUPINO, s(30.0, 10.0)), ex(SUPINO, s(25.0, 10.0)))
        assertNull(an.recordeAoVivo(t2, 1, 0))
        assertNotNull(an.recordeAoVivo(t2, 0, 0))
        // aquecimento, valor 0 e exercício novo → nada
        assertNull(an.recordeAoVivo(Fx.ativo(ex(SUPINO, a(90.0, 10.0))), 0, 0))
        assertNull(an.recordeAoVivo(Fx.ativo(ex(SUPINO, s(0.0, 10.0))), 0, 0))
        assertNull(an.recordeAoVivo(Fx.ativo(ex(FLEXOES, s(reps = 50.0))), 0, 0))
        // pc: sem 1RM
        val pc = assertNotNull(an.recordeAoVivo(Fx.ativo(ex(FUNDOS, s(5.0, 9.0))), 0, 0))
        assertEquals(0.0, pc.rm)
        assertEquals(0.0, pc.antes)
        assertEquals("9 reps +5 kg", pc.serie)
    }

    @Test
    fun `sessoes recentes juntam ocorrencias e ignoram aquecimento`() {
        val an = analise(
            treino("a", T0, ex(SUPINO, s(20.0, 10.0))),
            treino("b", T0 + DIA, ex(SUPINO, a(10.0, 5.0))),                 // só aquecimento → não conta
            treino("c", T0 + 2 * DIA, ex(SUPINO, s(22.0, 10.0)), ex(SUPINO, s(23.0, 9.0))),
        )
        val ss = an.sessoesRecentes(SUPINO, null)
        assertEquals(2, ss.size)
        assertEquals(listOf(22.0, 23.0), ss[0].map { it.kg })
        assertEquals(listOf(20.0), ss[1].map { it.kg })
        assertEquals(1, an.sessoesRecentes(SUPINO, "c").size)
        assertEquals(4, an.ocorrencias(SUPINO).size) // a, b, c ×2
    }
}
