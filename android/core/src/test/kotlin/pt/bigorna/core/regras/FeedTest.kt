package pt.bigorna.core.regras

import org.junit.jupiter.api.Test
import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.dados.Partilhados
import pt.bigorna.core.dados.Pessoa
import pt.bigorna.core.dados.TreinoDeOutro
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeedTest {
    private fun t(id: String, inicio: Long, exs: List<ExTreino> = emptyList()) =
        Treino(id = id, nome = id, inicio = inicio, fim = inicio + 3_600_000, exercicios = exs)

    private val outros = Partilhados(
        pessoas = listOf(Pessoa(2, "Marta"), Pessoa(3, "Rui")),
        treinos = listOf(TreinoDeOutro(2, t("m1", 90)), TreinoDeOutro(3, t("r1", 50))),
        mais = true,
        lido = true,
    )
    private val meus = listOf(t("a1", 100), t("a2", 60), t("a3", 10))

    private fun ids(quem: Quem, p: Partilhados = outros) = Feed.juntar(meus, p, quem).map { it.treino.id }

    @Test
    fun `junta por ordem e nao mostra os meus antes de ler os dos outros dessa altura`() {
        assertEquals(listOf("a1", "m1", "a2", "r1"), ids(Quem.Todos))
        assertEquals(listOf("a1", "m1", "a2", "r1", "a3"), ids(Quem.Todos, outros.copy(mais = false)))
        assertEquals(listOf("a1", "a2", "a3"), ids(Quem.Eu))
        assertEquals(listOf("r1"), ids(Quem.Outro(3)))
        assertEquals(listOf("a1", "a2", "a3"), ids(Quem.Todos, Partilhados()))
        assertEquals(listOf(null, 2L, null, 3L), Feed.juntar(meus, outros, Quem.Todos).map { it.pessoa })
    }

    @Test
    fun haMais() {
        assertTrue(Feed.haMais(4, 30, outros, Quem.Todos))
        assertFalse(Feed.haMais(3, 30, outros, Quem.Eu))
        assertTrue(Feed.haMais(31, 30, outros, Quem.Eu))
        assertFalse(Feed.haMais(30, 30, outros.copy(mais = false), Quem.Todos))
    }

    @Test
    fun `cartao com volume, melhor serie e exercicios que nao couberam`() {
        val proprios = (1..6).map { Exercicio(id = "c-$it", nome = "Ex $it", tipo = TipoEx.KG) }
        val a = Analise(Estado(exercicios = proprios), Catalogo(proprios))
        val series = listOf(
            Serie(TipoSerie.A, true, kg = 60.0, reps = 10.0),
            Serie(TipoSerie.N, true, kg = 20.0, reps = 10.0),
            Serie(TipoSerie.N, true, kg = 22.5, reps = 10.0),
        )
        val treino = t("x", 0, (1..6).map { ExTreino("c-$it", series = if (it == 1) series else series.take(1)) }).copy(prs = 1)
        val c = Feed.cartao(ItemFeed(2, treino), "marta", a, 0)
        assertEquals("M", c.inicial)
        assertEquals("425 kg", c.volume)
        assertEquals(8, c.series)
        assertEquals(1, c.prs)
        assertEquals("1 h 00 min", c.duracao)
        assertEquals(listOf("3 × Ex 1", "1 × Ex 2", "1 × Ex 3", "1 × Ex 4"), c.linhas.map { it.texto })
        assertEquals("22,5 kg × 10", c.linhas[0].melhor)
        assertEquals("60 kg × 10", c.linhas[1].melhor) // só aquecimento
        assertEquals("e mais 2 exercícios", c.resto)
        assertNull(Feed.cartao(ItemFeed(null, t("y", 0)), "", a, 0).volume)
        assertEquals("?", Feed.cartao(ItemFeed(null, t("y", 0)), "", a, 0).inicial)
    }
}
