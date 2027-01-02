package pt.bigorna.core.nativo

import pt.bigorna.core.modelo.Alvo
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.regras.Analise
import pt.bigorna.core.regras.TreinoEmCurso
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

/** A ponte para o Rust: numeração das operações, formato binário, memória. */
class NativoTest {
    @Test
    fun `as operacoes tem os mesmos numeros dos dois lados`() {
        assertEquals(Nativo.op(Op.NOMES, {}) { textos() }, Op.entries.map { it.name })
    }

    @Test
    fun `um treino completo vai e volta igual`() {
        val t = Treino(
            id = "t1", nome = "Peito — ção 💪", rotinaId = "r", inicio = 1_783_321_500_000, notas = "a\nb",
            exercicios = listOf(
                ExTreino("b-supino-halteres", nota = "ñ", ss = "s1", descanso = 90, alvo = Alvo("8-12", 22.5), sugKg = 25.0, semSug = true, semAq = false,
                    series = listOf(Serie(TipoSerie.A, true, 10.0, 8.0), Serie(TipoSerie.D, false, seg = 30.0, km = 1.5, min = 2.0, rpe = 8.5, nota = "é"), Serie())),
                ExTreino("x"),
            ),
        )
        assertEquals(t, TreinoEmCurso.prepararEdicao(t).let { e ->
            // a única diferença é o `feito` que faltava
            e.copy(exercicios = e.exercicios.toMutableList().also { l -> l[0] = l[0].copy(series = l[0].series.toMutableList().also { it[2] = Serie() }) })
        })
        val feito = t.copy(exercicios = listOf(t.exercicios[1]))
        assertSame(feito, TreinoEmCurso.prepararEdicao(feito))
    }

    @Test
    fun `so os exercicios que mudam sao objetos novos`() {
        val t = Treino("t", exercicios = listOf(ExTreino("a", series = listOf(Serie(feito = false, kg = 1.0, reps = 2.0))), ExTreino("b"), ExTreino("c")))
        val r = TreinoEmCurso(Analise(Estado(), Catalogo(emptyList()))).alternarFeito(t, 0, 0).treino
        assertEquals(true, r.exercicios[0].series[0].feito)
        assertSame(t.exercicios[1], r.exercicios[1])
        assertSame(t.exercicios[2], r.exercicios[2])
    }

    @Test
    fun `um erro do lado do Rust da uma excecao e nao estraga a chamada seguinte`() {
        assertFailsWith<IllegalStateException> { Nativo.op(Op.PROGRESSO_DIA, { longo(-5); longo(0) }) { int() } }
        assertFailsWith<IllegalStateException> { Nativo.op(Op.NUM_LER, {}) { int() } }
        assertEquals("8", pt.bigorna.core.util.Num.js(8.0))
    }

    @Test
    fun `os objetos do lado do Rust sao libertados`() {
        val ids = (1..50).map { Catalogo(emptyList()).also { c -> c.visiveis }.alca.id }
        for (tentativa in 1..50) {
            System.gc()
            Alca.libertarMortas()
            val vivos = ids.count { id -> runCatching { Nativo.op(Op.CATALOGO_VISIVEIS, { longo(id) }) { int() } }.isSuccess }
            if (vivos <= 1) return
            Thread.sleep(20)
        }
        error("os catálogos não foram libertados")
    }
}
