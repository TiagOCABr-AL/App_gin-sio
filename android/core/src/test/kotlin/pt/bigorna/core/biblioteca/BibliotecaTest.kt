package pt.bigorna.core.biblioteca

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import pt.bigorna.core.modelo.CampoSerie
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.modelo.ExTreino
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BibliotecaTest {
    private val ex = Biblioteca.EXERCICIOS

    @Test
    fun `contagens da spec 12-1`() {
        assertEquals(126, ex.size)
        assertEquals(126, ex.map { it.id }.toSet().size, "ids únicos")
        assertTrue(ex.all { it.base && it.id.startsWith("b-") && !it.apagado })
        val porGrupo = ex.groupingBy { it.grupo }.eachCount()
        assertEquals(
            mapOf("Peito" to 15, "Costas" to 19, "Ombros" to 12, "Bíceps" to 7, "Tríceps" to 10, "Antebraço" to 4,
                "Quadríceps" to 15, "Posteriores" to 7, "Glúteos" to 9, "Gémeos" to 3, "Abdominais" to 11, "Cardio" to 7,
                "Corpo inteiro" to 5, "Pescoço" to 2),
            porGrupo,
        )
        val porTipo = ex.groupingBy { it.tipo }.eachCount()
        assertEquals(mapOf(TipoEx.KG to 63, TipoEx.PC to 31, TipoEx.REPS to 20, TipoEx.TEMPO to 7, TipoEx.DIST to 5), porTipo)
        val porEquip = ex.groupingBy { it.equip }.eachCount()
        assertEquals(
            mapOf("Peso corporal" to 40, "Halteres" to 37, "Elástico" to 16, "Barra" to 14, "Máquina" to 6, "Kettlebell" to 5,
                "Outro" to 4, "Suspensão" to 2, "Banco" to 1, "Polia" to 1),
            porEquip,
        )
        assertTrue(ex.all { it.grupo in Biblioteca.GRUPOS && it.equip in Biblioteca.EQUIPAMENTOS })
        assertEquals("Corpo inteiro", ex.first { it.id == "b-burpees" }.grupo)
    }

    @Test
    fun `listas fixas e PCT_CORPORAL`() {
        assertEquals(15, Biblioteca.GRUPOS.size)
        assertEquals("Peito", Biblioteca.GRUPOS.first())
        assertEquals("Outro", Biblioteca.GRUPOS.last())
        assertEquals(listOf("Halteres", "Barra", "Kettlebell", "Elástico", "Peso corporal", "Banco", "Suspensão", "Máquina", "Polia", "Outro"), Biblioteca.EQUIPAMENTOS)
        assertEquals(26, Biblioteca.PCT_CORPORAL.size)
        assertEquals(0.65, ex.first { it.id == "b-flexoes" }.pctCorp)
        assertEquals(1.0, ex.first { it.id == "b-elevacoes" }.pctCorp)
        assertEquals(0.85, ex.first { it.id == "b-agachamento-livre" }.pctCorp)
        assertEquals(0.0, ex.first { it.id == "b-supino-halteres" }.pctCorp)
        // todas as chaves existem na biblioteca
        assertTrue(Biblioteca.PCT_CORPORAL.keys.all { k -> ex.any { it.id == "b-$k" } })
    }

    @Test
    fun `rotinas de exemplo`() {
        val r = Biblioteca.ROTINAS_EXEMPLO
        assertEquals(listOf("Corpo inteiro A", "Corpo inteiro B", "Superior", "Inferior"), r.map { it.nome })
        assertEquals(listOf(5, 5, 6, 6), r.map { it.exercicios.size })
        val ids = ex.map { it.id }.toSet()
        assertTrue(r.all { it.exercicios.all { e -> e.exId in ids && e.kg == null && e.descanso == 90 && e.ss == null } })
        assertEquals("45", r[3].exercicios.last().reps)
        assertEquals(4, r[2].exercicios[0].series)
    }

    /** Compara byte a byte com `static/biblioteca.js` quando o ficheiro está no repositório. */
    @Test
    fun `igual ao biblioteca js original`() {
        val f = sequenceOf("../../static/biblioteca.js", "../static/biblioteca.js", "static/biblioteca.js").map(::File).firstOrNull { it.isFile }
        assumeTrue(f != null, "static/biblioteca.js não encontrado")
        val src = f!!.readText()
        val corpo = src.substringAfter("const BIBLIOTECA = [").substringBefore("].map(")
        val tuplo = Regex("""\[\s*"([^"]+)",\s*"([^"]+)",\s*"([^"]+)",\s*"([^"]+)",\s*"([^"]+)"\s*]""")
        val js = tuplo.findAll(corpo).map { it.groupValues.drop(1) }.toList()
        assertEquals(126, js.size)
        js.forEachIndexed { k, (slug, nome, grupo, equip, tipo) ->
            val e = ex[k]
            assertEquals("b-$slug", e.id)
            assertEquals(nome, e.nome)
            assertEquals(grupo, e.grupo)
            assertEquals(equip, e.equip)
            assertEquals(tipo, e.tipo.cod)
        }
        val pct = Regex(""""([a-z0-9-]+)":\s*([0-9.]+)""").findAll(src.substringAfter("const PCT_CORPORAL = {").substringBefore("};"))
            .associate { it.groupValues[1] to it.groupValues[2].toDouble() }
        assertEquals(pct, Biblioteca.PCT_CORPORAL)
    }
}

class CatalogoTest {
    private val proprio = Exercicio(id = "c-1", nome = "Abdominal na bola", grupo = "Abdominais", equip = "Outro", tipo = TipoEx.REPS)
    private val apagado = Exercicio(id = "c-2", nome = "Antigo", grupo = "Peito", equip = "Outro", apagado = true)

    @Test
    fun `resolve ids e exercicio removido`() {
        val c = Catalogo(listOf(proprio, apagado))
        assertEquals("Supino com halteres", c.ex("b-supino-halteres").nome)
        assertEquals("Antigo", c.ex("c-2").nome)
        val r = c.ex("nao-existe")
        assertEquals("Exercício removido", r.nome)
        assertEquals("", r.grupo)
        assertEquals("", r.equip)
        assertEquals(TipoEx.KG, r.tipo)
        assertEquals("nao-existe", r.id)
        assertTrue(c.existe("c-2"))
        assertFalse(c.visivel("c-2"))
        assertTrue(c.visivel("b-flexoes-peso"))
    }

    @Test
    fun `visiveis por ordem alfabetica portuguesa sem apagados`() {
        val c = Catalogo(listOf(proprio, apagado))
        assertEquals(127, c.visiveis.size)
        assertFalse(c.visiveis.any { it.id == "c-2" })
        val nomes = c.visiveis.map { it.nome }
        assertEquals(nomes.sortedWith(Catalogo.comparadorTexto()), nomes)
        // a mesma ordem que `localeCompare(…, 'pt')` dá no browser
        val casos = listOf("10 kg", "2 kg", "a b", "ab", "Abdominal", "Abdominal (crunch)", "Ágil", "alfa", "Alfa", "álfa", "ca", "çe", "cz", "Zeta")
        assertEquals(casos, casos.shuffled().sortedWith(Catalogo.comparadorTexto()))
        // acentos não vão para o fim: "Elevação…" antes de "Extensão…"
        assertTrue(nomes.indexOfFirst { it.startsWith("Elevação") } < nomes.indexOfFirst { it.startsWith("Extensão") })
    }

    @Test
    fun `proprio sobrepoe-se a biblioteca com o mesmo id`() {
        val c = Catalogo(listOf(Exercicio(id = "b-flexoes", nome = "Outra", tipo = TipoEx.PC)))
        assertEquals("Outra", c.ex("b-flexoes").nome)
    }

    @Test
    fun `pesquisa sem acentos e ordem por uso`() {
        val c = Catalogo(listOf(proprio))
        val l = c.pesquisar("elevacao", null, null, emptyList())
        assertTrue(l.isNotEmpty() && l.all { Catalogo.semAcentos(it.nome).contains("elevacao") })
        assertTrue(c.pesquisar("  SUPINO ", "Peito", "Barra", emptyList()).map { it.id }.containsAll(listOf("b-supino-barra", "b-supino-inclinado-barra")))
        assertTrue(c.pesquisar("", "Pescoço", null, emptyList()).size == 2)
        // uso nos treinos recentes manda
        val treinos = listOf(Treino(id = "t", exercicios = listOf(ExTreino("b-supino-inclinado-barra"), ExTreino("b-supino-inclinado-barra"), ExTreino("b-supino-barra"))))
        val ord = c.pesquisar("supino", null, "Barra", treinos).map { it.id }
        assertEquals(listOf("b-supino-inclinado-barra", "b-supino-barra"), ord.take(2))
        assertEquals("elevacao lateral", Catalogo.semAcentos("Elevação Lateral"))
    }
}

class TiposExTest {
    @Test
    fun `colunas cabecalhos e opcionais`() {
        val k = CampoSerie.KG
        val r = CampoSerie.REPS
        assertEquals(listOf(k, r), TiposEx.colunas(TipoEx.KG))
        assertEquals(listOf(k, r), TiposEx.colunas(TipoEx.PC))
        assertEquals(listOf(r), TiposEx.colunas(TipoEx.REPS))
        assertEquals(listOf(CampoSerie.SEG), TiposEx.colunas(TipoEx.TEMPO))
        assertEquals(listOf(CampoSerie.KM, CampoSerie.MIN), TiposEx.colunas(TipoEx.DIST))
        assertEquals(setOf(k), TiposEx.opcionais(TipoEx.PC))
        assertTrue(TiposEx.opcionais(TipoEx.KG).isEmpty())
        assertEquals("+kg", TiposEx.cabecalho(TipoEx.PC, k))
        assertEquals("kg", TiposEx.cabecalho(TipoEx.KG, k))
        assertEquals(listOf("kg", "Reps", "Seg", "km", "Min"), CampoSerie.entries.map { TiposEx.cabecalho(it) })
        assertEquals("Peso corporal + carga extra (opcional)", TiposEx.nome(TipoEx.PC))
        assertEquals("Distância e tempo", TiposEx.nome(TipoEx.DIST))
        assertEquals("Segundos", TiposEx.rotuloAlvo(TipoEx.TEMPO))
        assertEquals(null, TiposEx.rotuloKgRotina(TipoEx.REPS))
        assertEquals("30", TiposEx.repsPorDefeito(TipoEx.TEMPO))
        assertTrue(TiposEx.inteiro(r))
        assertFalse(TiposEx.inteiro(k))
    }
}
