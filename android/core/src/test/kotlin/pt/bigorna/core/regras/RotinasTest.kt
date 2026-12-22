package pt.bigorna.core.regras

import org.junit.jupiter.api.Test
import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.modelo.ExRotina
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.regras.Fx.FLEXOES
import pt.bigorna.core.regras.Fx.GOBLET
import pt.bigorna.core.regras.Fx.PRANCHA
import pt.bigorna.core.regras.Fx.REMADA
import pt.bigorna.core.regras.Fx.SUPINO
import pt.bigorna.core.regras.Fx.T0
import pt.bigorna.core.regras.Fx.a
import pt.bigorna.core.regras.Fx.contador
import pt.bigorna.core.regras.Fx.ex
import pt.bigorna.core.regras.Fx.s
import pt.bigorna.core.regras.Fx.treino
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RotinasTest {
    private val cat = Catalogo(emptyList())
    private fun r(id: String, nome: String, ordem: Int) = Rotina(id, nome, ordem = ordem)

    @Test
    fun `ordenar por ordem e nome pt`() {
        val l = listOf(r("1", "Superior", 1), r("2", "Ábdómen", 1), r("3", "Braços", 1), r("4", "Pernas", 0))
        assertEquals(listOf("Pernas", "Ábdómen", "Braços", "Superior"), Rotinas.ordenar(l).map { it.nome })
    }

    @Test
    fun `proxima ordem e reordenar`() {
        assertEquals(0, Rotinas.proximaOrdem(emptyList()))
        assertEquals(6, Rotinas.proximaOrdem(listOf(r("a", "A", 0), r("b", "B", 5))))
        assertEquals(0, Rotinas.proximaOrdem(listOf(r("a", "A", -3))))
        val l = listOf(r("a", "A", 0), r("b", "B", 1), r("c", "C", 5))
        assertEquals(listOf(r("b", "B", 0), r("a", "A", 1), r("c", "C", 2)), Rotinas.reordenar(l, listOf("b", "a", "c")))
        assertEquals(listOf(r("c", "C", 2)), Rotinas.reordenar(l, listOf("a", "b", "c")))
        assertEquals(listOf(r("b", "B", 0), r("a", "A", 1)), Rotinas.mover(l.take(2), "a", 1))
        assertTrue(Rotinas.mover(l, "a", -1).isEmpty())
        assertEquals(listOf(r("c", "C", 0), r("a", "A", 1), r("b", "B", 2)), Rotinas.arrastar(l, 2, 0))
    }

    @Test
    fun `exemplos duplicar e nova`() {
        val ex = Rotinas.exemplos(2, contador("r"))
        assertEquals(listOf("r1", "r2", "r3", "r4"), ex.map { it.id })
        assertEquals(listOf(2, 3, 4, 5), ex.map { it.ordem })
        assertTrue(ex.all { it.notas == "Rotina de exemplo: ajusta à tua vontade." })
        assertEquals(ExRotina("b-agachamento-goblet", 3, "10", null, 90, null), ex[0].exercicios[0])
        val base = Rotina("x", "Pernas", "n", 0, listOf(ExRotina(GOBLET)))
        val d = Rotinas.duplicar(base, listOf(base, r("y", "Y", 4)), "z")
        assertEquals(Rotina("z", "Pernas (cópia)", "n", 5, base.exercicios), d)
        assertEquals(Rotina("n", "", "", 0), Rotinas.nova(emptyList(), "n"))
    }

    @Test
    fun `rotina a partir de um treino`() {
        val t = treino(
            "t", T0,
            ex(SUPINO, a(10.0, 5.0), s(20.0, 10.0), s(22.5, 8.0), descanso = 120, ss = "q"),
            ex(PRANCHA, s(seg = 45.0), descanso = null, ss = "q"),
            ex(REMADA, a(10.0, 5.0)),
            ex(FLEXOES, s(reps = 8.5)),
        )
        val r = Rotinas.deTreino(t, listOf(r("a", "A", 3)), "nova")
        assertEquals("Treino t", r.nome)
        assertEquals("", r.notas)
        assertEquals(4, r.ordem)
        assertEquals(
            listOf(
                ExRotina(SUPINO, 2, "8", 22.5, 120, "q"),
                ExRotina(PRANCHA, 1, "45", null, 90, "q"),
                ExRotina(REMADA, 1, "5", 10.0, 90, null),
                ExRotina(FLEXOES, 1, "8.5", null, 90, null),
            ),
            r.exercicios,
        )
    }

    @Test
    fun `editor`() {
        val def = Definicoes(descanso = 75)
        val r0 = Rotinas.adicionar(Rotinas.nova(emptyList(), "n"), listOf(SUPINO, PRANCHA, REMADA), cat, def)
        assertEquals(listOf(ExRotina(SUPINO, 3, "10", null, 75), ExRotina(PRANCHA, 3, "30", null, 75), ExRotina(REMADA, 3, "10", null, 75)), r0.exercicios)
        val g = contador()
        val r1 = Rotinas.alternarSuperset(r0, 0, g)
        assertEquals(listOf("s2", "s2", null), r1.exercicios.map { it.ss })
        val r2 = Rotinas.moverEx(r1, 2, -1, g)
        assertEquals(listOf(SUPINO, REMADA, PRANCHA), r2.exercicios.map { it.exId })
        assertTrue(r2.exercicios.all { it.ss == null })
        assertEquals(r1, Rotinas.moverEx(r1, 0, -1, g))
        assertEquals(listOf(PRANCHA, REMADA), Rotinas.removerEx(r1, 0, g).exercicios.map { it.exId })
        assertEquals(listOf(1, 1, 20, 4, 2, 1), listOf("", "0", "25", "4", "2,7", "-3").map { Rotinas.lerSeries(it) })
        assertEquals(5, Rotinas.mudarSeries(r0, 0, "5").exercicios[0].series)
        assertEquals("8-12", Rotinas.mudarReps(r0, 0, "8-12").exercicios[0].reps)
        assertEquals(22.5, Rotinas.mudarKg(r0, 0, "22,5").exercicios[0].kg)
        assertNull(Rotinas.mudarKg(r0, 0, "").exercicios[0].kg)
        assertEquals(0, Rotinas.mudarDescanso(r0, 0, 0).exercicios[0].descanso)
        assertNull(Rotinas.paraGuardar(r0.copy(nome = "   ")))
        assertEquals("Pernas", Rotinas.paraGuardar(r0.copy(nome = " Pernas "))?.nome)
        assertEquals("Apagar a rotina \"Pernas\"? Os treinos já feitos ficam no histórico.", Rotinas.confirmarApagar(r0.copy(nome = "Pernas")))
    }

    @Test
    fun `meta e subtitulo`() {
        val r = Rotina("x", "X", exercicios = listOf(ExRotina(GOBLET), ExRotina(SUPINO), ExRotina(REMADA), ExRotina("b-curl-halteres"), ExRotina("b-xx")))
        assertEquals("5 exercícios · Quadríceps, Peito, Costas…", Rotinas.meta(r, cat))
        assertEquals("1 exercício · Peito", Rotinas.meta(Rotina("y", "Y", exercicios = listOf(ExRotina(SUPINO))), cat))
        assertEquals("1 exercício", Rotinas.meta(Rotina("y", "Y", exercicios = listOf(ExRotina("b-xx"))), cat))
        assertEquals("2 exercícios · Peito", Rotinas.meta(Rotina("y", "Y", exercicios = listOf(ExRotina(SUPINO), ExRotina(SUPINO))), cat))
        assertEquals("Sem exercícios", Rotinas.meta(Rotina("z", "Z"), cat))
        assertEquals("1 rotina, sem limite", Rotinas.subtitulo(1))
        assertEquals("3 rotinas, sem limite", Rotinas.subtitulo(3))
    }

    @Test
    fun `estrutura mudou e rotina atualizada`() {
        val rot = Rotina("r1", "Sup", "n", 2, listOf(ExRotina(SUPINO, 3, "8-12", 22.5, 90, null), ExRotina(FLEXOES, 2, "10", null, 60, null)))
        val igual = treino("t", T0, ex(SUPINO, s(), s(), s()), ex(FLEXOES, s(), s()))
        assertFalse(Rotinas.estruturaMudou(rot, igual))
        assertTrue(Rotinas.estruturaMudou(rot, treino("t", T0, ex(SUPINO, s(), s()), ex(FLEXOES, s(), s()))))
        assertTrue(Rotinas.estruturaMudou(rot, treino("t", T0, ex(SUPINO, s(), s(), s(), ss = "q"), ex(FLEXOES, s(), s(), ss = "q"))))
        assertTrue(Rotinas.estruturaMudou(rot, treino("t", T0, ex(FLEXOES, s(), s()), ex(SUPINO, s(), s(), s()))))
        val final = treino(
            "t", T0,
            ex(SUPINO, a(10.0, 5.0), s(25.0, 10.0), s(25.0, 9.0), descanso = 120),
            ex(PRANCHA, s(seg = 50.0), descanso = 30),
            ex(REMADA, a(10.0, 5.0)),
        )
        val at = Rotinas.atualizada(rot, final)
        assertEquals("Sup", at.nome)
        assertEquals("n", at.notas)
        assertEquals(2, at.ordem)
        assertEquals(
            listOf(
                ExRotina(SUPINO, 2, "8-12", 22.5, 120, null),
                ExRotina(PRANCHA, 1, "50", null, 30, null),
                ExRotina(REMADA, 1, "5", null, 90, null),
            ),
            at.exercicios,
        )
    }
}
