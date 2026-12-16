package pt.bigorna.core.io

import pt.bigorna.core.biblioteca.Biblioteca
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Os valores esperados (ids, datas, conversão completa de `workouts.csv`) foram obtidos a correr as funções
 * originais de `static/app.js` (`lerCSV`, `dataHevy`, `resumoHash`, `slug`, `converterHevy`) no node com
 * `TZ=Europe/Lisbon`.
 */
class HevyCsvTest {
    private val zona = ZoneId.of("Europe/Lisbon")

    private fun recurso(nome: String): String =
        requireNotNull(javaClass.getResource(nome)) { nome }.readText(Charsets.UTF_8)

    private fun ssSeq(): () -> String { var k = 0; return { "s${k++}" } }

    // ------------------------------------------------------------------ tabela

    @Test
    fun `tabela HEVY tem 87 entradas e todas apontam para a biblioteca`() {
        assertEquals(87, HevyNomes.MAPA.size)
        val ids = Biblioteca.EXERCICIOS.mapTo(HashSet()) { it.id }
        for ((nome, slug) in HevyNomes.MAPA) assertTrue("b-$slug" in ids, "$nome → b-$slug")
        assertEquals("b-elevacoes-peso", HevyNomes.id("Pull Up (Weighted)"))
        assertEquals("b-elevacoes", HevyNomes.id("Pull Up"))
        assertEquals("b-flexoes-diamante-peso", HevyNomes.id("Weighted Diamond Push Up"))
        assertEquals("b-russian-twist", HevyNomes.id("Russian Twist (Bodyweight)"))
        assertEquals("b-caminhada", HevyNomes.id("Walking"))
        assertNull(HevyNomes.id("pull up"), "sensível a maiúsculas")
        assertEquals("Assisted Pistol Squats", HevyNomes.MAPA.keys.first())
    }

    // ------------------------------------------------------------------ hash e slug

    @Test
    fun `resumoHash igual ao djb2 de 32 bits do JavaScript`() {
        val casos = mapOf(
            "" to "45h",
            "a" to "3t1g",
            "Upper A|Nov 26, 2026, 7:06 AM" to "1mal4js",
            "Treino|2026-01-05 08:00:00" to "17m6048",
            "Pernas e glúteos|26 Nov 2026, 07:06" to "7ibtl",
            "💪 Força|Jan 1, 2025, 12:00 PM" to "jeujja",
            "x".repeat(1000) to "6zcirp",
            "Ação ñ ü 日本" to "assdn",
        )
        for ((t, h) in casos) assertEquals(h, HevyCsv.resumoHash(t), t.take(40))
        assertEquals("h1mal4js", HevyCsv.idTreino("Upper A", "Nov 26, 2026, 7:06 AM"))
    }

    @Test
    fun `slug igual ao da web`() {
        val casos = mapOf(
            "Cable Crossover" to "cable-crossover",
            "Supino Máquina (Hammer)" to "supino-maquina-hammer",
            "  Ab---Wheel!!  " to "ab-wheel",
            "FInal ß Straße" to "final-stra-e",
            "Élévation Latérale (Câble)" to "elevation-laterale-cable",
            "İstanbul Curl" to "istanbul-curl",
            "日本語" to "",
            "Exercise With A Really Long Name That Goes Beyond Fifty Characters For Sure" to "exercise-with-a-really-long-name-that-goes-beyond-",
            "Abc-".repeat(20) to "abc-abc-abc-abc-abc-abc-abc-abc-abc-abc-abc-abc-ab",
            "Crème brûlée – 3×10 @ 80%" to "creme-brulee-3-10-80",
        )
        for ((t, s) in casos) assertEquals(s, HevyCsv.slug(t), t)
        assertEquals("c-hevy-cable-crossover", HevyCsv.idExercicio("Cable Crossover"))
        assertEquals("b-supino-barra", HevyCsv.idExercicio("Bench Press (Barbell)"))
        // variantes "(Weighted)" fora da tabela seguem o caminho dos exercícios próprios
        assertEquals("c-hevy-bench-dip-weighted", HevyCsv.idExercicio("Bench Dip (Weighted)"))
        assertEquals("b-sit-up", HevyCsv.idExercicio("Sit Up (Weighted)"))
    }

    // ------------------------------------------------------------------ datas

    @Test
    fun `datas nos formatos do Hevy e ISO`() {
        val casos = mapOf(
            "26 Nov 2026, 07:06" to 1795676760000L,
            "Nov 26, 2026, 7:06 AM" to 1795676760000L,
            "Sept 3, 2026, 12:00 PM" to 1788433200000L,
            "3 set 2026, 14:00" to 1788440400000L,
            "Mar 29, 2026, 1:30 AM" to 1774747800000L, // hora que não existe (muda a hora): avança
            "Oct 25, 2026, 1:30 AM" to 1792888200000L, // hora repetida: a primeira
            "Jan 1, 2026, 12:00 AM" to 1767225600000L,
            "Feb 30, 2026, 10:00" to 1772445600000L, // transborda para março, como new Date()
            "Dec. 5, 2026 9:05 pm" to 1796504700000L,
            "x 5 Dez. 2026 21:05 y" to 1796504700000L,
            "Dec 10, 2026, 6:05 PM" to 1796925900000L,
            "2026-07-26T07:06" to 1785045960000L,
            "2026-07-26" to 1785024000000L, // só data: UTC
            "2026-07-26 07:06" to 1785045960000L,
            "2026-07-26 07:06:00" to 1785045960000L,
            "2026-07-26T07:06:00.123Z" to 1785049560123L,
            "2026-07-26T07:06:00+01:00" to 1785045960000L,
            "2026-7-5" to 1783206000000L,
            "07/26/2026 07:06" to 1785045960000L,
            "2026-07-26 07:06 PM" to 1785089160000L,
        )
        for ((t, ms) in casos) assertEquals(ms, HevyCsv.data(t, zona), t)
        for (t in listOf("Foo 3, 2026, 1:00", "2026-07-26T07", "lixo", "")) assertNull(HevyCsv.data(t, zona), t)
    }

    // ------------------------------------------------------------------ CSV

    @Test
    fun `leitor de CSV com aspas, quebras de linha e BOM`() {
        val t = "﻿ a ,b,c\r\n1,\"x,\"\"y\"\"\nz\",3\n\n4\r5,6\n7,8"
        val l = HevyCsv.lerCsv(t)
        // "4" (1 célula) e a linha vazia são ignoradas; "5,6" tem só 2 células → c = ""
        assertEquals(
            listOf(
                mapOf("a" to "1", "b" to "x,\"y\"\nz", "c" to "3"),
                mapOf("a" to "5", "b" to "6", "c" to ""),
                mapOf("a" to "7", "b" to "8", "c" to ""),
            ),
            l,
        )
        assertEquals(emptyList(), HevyCsv.lerCsv(""))
        assertEquals(emptyList(), HevyCsv.lerCsv("só,cabeçalho"))
    }

    // ------------------------------------------------------------------ conversão

    private val existentes = setOf("c-hevy-hollow-hold") // já existe (apagado): não é criado de novo

    @Test
    fun `converte o workouts csv como a web`() {
        val r = HevyCsv.converter(HevyCsv.lerCsv(recurso("/hevy/workouts.csv")), existentes, zona, ssSeq())
        assertEquals(2, r.ignoradas)
        assertEquals(listOf("h1mal4js", "h2xsi34", "ht9mob9", "h3p5swm"), r.treinos.map { it.id })

        val t1 = r.treinos[0]
        assertEquals("Upper A", t1.nome)
        assertEquals(1795676760000L, t1.inicio)
        assertEquals(1795680900000L, t1.fim)
        assertEquals("Boa sessão, \"pesada\"\nsegunda linha", t1.notas)
        assertEquals("hevy", t1.importado)
        assertNull(t1.rotinaId)
        assertEquals(
            listOf("b-supino-barra", "b-elevacoes-peso", "c-hevy-cable-crossover", "b-elevacoes-peso", "c-hevy-cable-crossover", "b-prancha", "b-pescoco-flexao"),
            t1.exercicios.map { it.exId },
        )
        // os 4 blocos seguidos com superset_id 0 formam um só superset (id novo); os outros ficam sem
        assertEquals(listOf(null, "s0", "s0", "s0", "s0", null, null), t1.exercicios.map { it.ss })
        assertEquals(
            ExTreino(
                exId = "b-supino-barra", nota = "pega média", ss = null, descanso = 90,
                series = listOf(
                    Serie(tipo = TipoSerie.A, feito = true, kg = 40.0, reps = 10.0),
                    Serie(tipo = TipoSerie.N, feito = true, kg = 80.0, reps = 8.0, rpe = 8.0),
                    Serie(tipo = TipoSerie.F, feito = true, kg = 80.0, reps = 6.5, rpe = 9.5),
                ),
            ),
            t1.exercicios[0],
        )
        assertEquals(listOf(Serie(tipo = TipoSerie.N, feito = true, kg = 15.5, reps = 12.0)), t1.exercicios[2].series, "vírgula decimal")
        assertEquals(listOf(Serie(tipo = TipoSerie.D, feito = true, kg = 5.0, reps = 5.0)), t1.exercicios[3].series)
        assertEquals(listOf(Serie(tipo = TipoSerie.N, feito = true, seg = 60.0)), t1.exercicios[5].series)
        assertEquals(listOf(Serie(tipo = TipoSerie.N, feito = true, kg = 5.0, reps = 15.0)), t1.exercicios[6].series, "Lying Neck Curls (Weighted) → mesmo exercício, carga em kg")

        val t2 = r.treinos[1]
        assertEquals(1796236200000L, t2.inicio)
        assertEquals(1796236260000L, t2.fim, "fim = início + 60 s quando o fim é igual ao início")
        assertEquals(listOf(Serie(feito = true, reps = 10.0), Serie(feito = true, reps = 8.0)), t2.exercicios[0].series, "kg 0 não fica")
        assertEquals("c-hevy-supino-maquina-hammer", t2.exercicios[1].exId)
        assertEquals(listOf(Serie(feito = true, kg = 50.0, reps = 10.0, rpe = 7.0), Serie(feito = true, reps = 12.0)), t2.exercicios[1].series)

        val t3 = r.treinos[2]
        assertEquals("Cardio", t3.nome)
        assertEquals(1796925900000L, t3.inicio)
        assertEquals(1796928600000L, t3.fim)
        assertEquals(listOf(Serie(feito = true, km = 5.2, min = 30.5)), t3.exercicios[0].series, "distância + duração → km e min")
        assertEquals(listOf(Serie(feito = true, seg = 45.0), Serie(feito = true, seg = 40.0)), t3.exercicios[1].series)
        assertEquals("b-flexoes-diamante-peso", t3.exercicios[2].exId)
        assertEquals(listOf(Serie(feito = true, km = 1.5)), t3.exercicios[3].series)

        val t4 = r.treinos[3]
        assertEquals(1785540600000L, t4.inicio, "12:30 AM → 00:30")
        assertEquals(1785544200000L, t4.fim)

        assertEquals(
            listOf(
                Exercicio(id = "c-hevy-cable-crossover", nome = "Cable Crossover", grupo = "Outro", equip = "Outro", tipo = TipoEx.KG),
                Exercicio(id = "c-hevy-supino-maquina-hammer", nome = "Supino Máquina (Hammer)", grupo = "Outro", equip = "Outro", tipo = TipoEx.PC),
                Exercicio(id = "c-hevy-treadmill-walk", nome = "Treadmill Walk", grupo = "Outro", equip = "Outro", tipo = TipoEx.DIST),
            ),
            r.novos,
        )
    }

    @Test
    fun `tipo inferido dos exercicios novos`() {
        fun tipo(vararg linhas: String): TipoEx {
            val csv = "title,start_time,exercise_title,weight_kg,reps,distance_km,duration_seconds\n" +
                linhas.joinToString("\n") { "T,2026-01-05 08:00,X,$it" }
            return HevyCsv.converter(HevyCsv.lerCsv(csv), emptySet(), zona).novos.single().tipo
        }
        assertEquals(TipoEx.DIST, tipo("0,0,0,60", "0,0,1,0"))
        assertEquals(TipoEx.TEMPO, tipo("0,10,0,0", "0,0,0,30"), "seg sem reps (0 conta como sem)")
        assertEquals(TipoEx.TEMPO, tipo("0,0,0,30"))
        assertEquals(TipoEx.KG, tipo("10,5,,", "12,5,,"))
        assertEquals(TipoEx.PC, tipo("10,5,,", ",8,,"))
        assertEquals(TipoEx.PC, tipo(",8,,"))
    }

    @Test
    fun `titulo vazio vira Treino e espacos contam como no JS`() {
        val csv = "title,start_time,exercise_title,superset_id\n,2026-01-05 08:00,Plank,1\n\"  \",2026-01-05 09:00,Plank,\n"
        val r = HevyCsv.converter(HevyCsv.lerCsv(csv), emptySet(), zona)
        assertEquals(listOf("Treino", ""), r.treinos.map { it.nome })
        assertEquals("h" + HevyCsv.resumoHash("|2026-01-05 08:00"), r.treinos[0].id)
        assertNull(r.treinos[0].exercicios.single().ss, "superset isolado fica null")
        assertEquals(1767600000000L + 3_600_000L, r.treinos[0].fim, "sem fim → início + 1 h")
    }

    // ------------------------------------------------------------------ diálogo e pacote

    private val antigo = Treino(
        id = "t-antigo", nome = "Antigo", inicio = 1782900000000L /* 2026-07-01 */, fim = 1782903600000L,
        exercicios = listOf(
            ExTreino("b-supino-barra", series = listOf(Serie(kg = 70.0, reps = 8.0, feito = true))),
            ExTreino("b-agachamento-barra", series = listOf(Serie(kg = 90.0, reps = 5.0, feito = true))),
        ),
    )
    private val jaImportado = Treino(
        id = "h3p5swm", nome = "Legs", inicio = 1785540600000L, fim = 1785544200000L, importado = "hevy",
        exercicios = listOf(ExTreino("b-agachamento-barra", series = listOf(Serie(kg = 50.0, reps = 5.0, feito = true)))),
    )
    private val estado = Estado(
        carregado = true,
        exercicios = listOf(Exercicio("c-hevy-hollow-hold", "Hollow Hold", tipo = TipoEx.TEMPO, apagado = true)),
        rotinas = listOf(Rotina("r1", "Cardio")),
        treinos = listOf(jaImportado, antigo),
    )

    @Test
    fun `resumo do dialogo de importacao`() {
        val imp = HevyCsv.analisar(recurso("/hevy/workouts.csv"), estado, zona, ssSeq())
        assertEquals(4, imp.treinos.size)
        assertEquals(1, imp.repetidos)
        assertEquals(12, imp.exercicios)
        assertEquals(19, imp.series)
        assertEquals(1785540600000L, imp.inicio)
        assertEquals(1796925900000L, imp.fim)
        assertEquals(listOf("4" to "treinos", "12" to "exercícios", "19" to "séries"), imp.mosaicos)
        assertEquals(
            "De 1/08/2026 a 10/12/2026. 1 destes treinos já tinham sido importados e vão ser atualizados, sem duplicar.",
            imp.textoPeriodo(zona),
        )
        assertEquals(
            "3 exercícios não estão na biblioteca e vão ser criados com o nome do Hevy: Cable Crossover, " +
                "Supino Máquina (Hammer), Treadmill Walk. Depois podes editá-los em Exercícios. " +
                "Elevações e flexões com peso ficam como exercícios separados das versões sem peso. " +
                "2 linhas sem data ou exercício foram ignoradas.",
            imp.textoMeta,
        )
        // Cardio já é rotina; Upper A mais recente (2 dez); Legs fica fora dos 60 dias
        assertEquals(listOf("h2xsi34"), imp.sugestoes.map { it.id })
        assertEquals("(2 exercícios)", imp.metaSugestao(imp.sugestoes[0]))
    }

    @Test
    fun `dialogo sem exercicios novos nem linhas ignoradas`() {
        val csv = "title,start_time,exercise_title,weight_kg,reps\nA,2026-01-05 08:00,Plank,,\n"
        val imp = HevyCsv.analisar(csv, Estado(), zona)
        assertEquals(
            "Todos os exercícios foram reconhecidos e associados aos da biblioteca. " +
                "Elevações e flexões com peso ficam como exercícios separados das versões sem peso.",
            imp.textoMeta,
        )
        assertEquals("De 5/01/2026 a 5/01/2026.", imp.textoPeriodo(zona))
        assertTrue(HevyCsv.analisar("isto não é um csv", Estado(), zona).treinos.isEmpty())
    }

    @Test
    fun `pacote final com recordes e rotinas`() {
        val imp = HevyCsv.analisar(recurso("/hevy/workouts.csv"), estado, zona, ssSeq())
        var k = 0
        val p = HevyCsv.pacote(imp, listOf(imp.sugestoes[0], imp.treinos[0]), estado) { "r${k++}" }
        assertEquals(imp.novos, p.exercicios)
        assertEquals(listOf("h1mal4js", "h2xsi34", "ht9mob9", "h3p5swm"), p.treinos.map { it.id })
        // supino 80×8 bate 70×8; agachamento 100×5 bate 90×5 (a versão antiga do mesmo treino é substituída)
        assertEquals(listOf(1, 0, 0, 1), p.treinos.map { it.prs })
        assertEquals(2, p.rotinas.size)

        val r0 = p.rotinas[0]
        assertEquals(Rotina(id = "r0", nome = "Upper A", notas = "Criada a partir do Hevy.", ordem = 1, exercicios = r0.exercicios), r0)
        assertEquals(listOf("b-elevacoes", "c-hevy-supino-maquina-hammer"), r0.exercicios.map { it.exId })
        assertEquals(listOf(2, 2), r0.exercicios.map { it.series })
        assertEquals(listOf("10", "10"), r0.exercicios.map { it.reps })
        assertEquals(listOf(null, null), r0.exercicios.map { it.kg }, "kg só em exercícios do tipo kg")

        val r1 = p.rotinas[1]
        assertEquals(2, r1.ordem)
        val sup = r1.exercicios[0]
        assertEquals(2, sup.series, "sem aquecimentos")
        assertEquals("8", sup.reps, "primeira série normal")
        assertEquals(80.0, sup.kg)
        assertEquals(90, sup.descanso)
        assertEquals("s0", r1.exercicios[1].ss)
        assertEquals(15.5, r1.exercicios[2].kg, "exercício novo inferido como kg")
        assertEquals("60", r1.exercicios[5].reps, "tempo: os segundos")
        assertEquals(null, r1.exercicios[5].kg)

        assertEquals("Importados 4 treinos e 2 rotinas.", HevyCsv.mensagemImportados(p.treinos.size, p.rotinas.size))
        assertEquals("Importados 1 treinos.", HevyCsv.mensagemImportados(1, 0))
    }
}
