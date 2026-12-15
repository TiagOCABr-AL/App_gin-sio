package pt.bigorna.core.estatisticas

import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.regras.Analise
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Progresso com datas fixas: "agora" = terça 15/12/2026 10:00 em Lisboa. */
class ProgressoTest {
    private val zona = ZoneId.of("Europe/Lisbon")
    private fun ms(a: Int, m: Int, d: Int, h: Int = 0, mi: Int = 0) = LocalDateTime.of(a, m, d, h, mi).atZone(zona).toInstant().toEpochMilli()
    private fun min(n: Int) = n * 60_000L

    private val agora = ms(2026, 12, 15, 10)

    private fun s(kg: Double? = null, reps: Double? = null, tipo: TipoSerie = TipoSerie.N, feito: Boolean? = true, seg: Double? = null, km: Double? = null, min: Double? = null) =
        Serie(tipo = tipo, feito = feito, kg = kg, reps = reps, seg = seg, km = km, min = min)

    private fun t(id: String, nome: String, inicio: Long, dur: Int, vararg exs: ExTreino) =
        Treino(id = id, nome = nome, inicio = inicio, fim = inicio + min(dur), exercicios = exs.toList())

    private val a = t(
        "A", "Pernas", ms(2026, 12, 15, 8), 60,
        ExTreino("b-agachamento-barra", series = listOf(s(60.0, 10.0, TipoSerie.A), s(100.0, 5.0), s(100.0, 5.0))),
        ExTreino("b-prancha", series = listOf(s(seg = 60.0))),
    )
    private val b = t(
        "B", "Superior", ms(2026, 12, 14, 18), 45,
        ExTreino("b-supino-barra", series = listOf(s(80.0, 8.0), s(80.0, 8.0, feito = false))),
        ExTreino("b-fundos-paralelas", series = listOf(s(reps = 10.0))),
    )
    private val d = t("D", "Cardio", ms(2026, 12, 9, 19), 40, ExTreino("b-corrida", series = listOf(s(km = 5.0, min = 30.0))))
    private val c = t("C", "Superior", ms(2026, 12, 9, 7), 30, ExTreino("b-supino-barra", series = listOf(s(70.0, 8.0))))
    private val e = t("E", "Superior", ms(2026, 11, 30, 10), 50, ExTreino("b-supino-barra", series = listOf(s(60.0, 10.0))))
    private val f = t("F", "Pernas", ms(2026, 11, 16, 10), 20, ExTreino("b-agachamento-barra", series = listOf(s(90.0, 5.0))))
    private val g = t("G", "Antigo", ms(2026, 9, 1, 10), 60, ExTreino("b-supino-barra", series = listOf(s(50.0, 10.0))))

    private val estado = Estado(
        carregado = true,
        treinos = listOf(a, b, d, c, e, f, g),
        medidas = listOf(Medida("m0", ms(2026, 10, 1, 12), peso = 0.0), Medida("m1", ms(2026, 11, 1, 12), peso = 80.0), Medida("m2", ms(2026, 11, 2, 12), cintura = 80.0)),
    )
    private val catalogo = Catalogo(estado.exercicios)
    private val p = Progresso(estado, catalogo, Analise(estado, catalogo), agora, zona)

    @Test
    fun `numeros do topo`() {
        assertEquals(7, p.total)
        assertEquals(4, p.esteMes)
        assertEquals(3, p.semanasSeguidas)
        assertEquals(305 / 60.0, p.horas, 1e-9)
        assertEquals(
            listOf(Mosaico("7", "treinos no total"), Mosaico("4", "este mês"), Mosaico("3", "semanas seguidas"), Mosaico("5,1", "horas a treinar")),
            p.numeros,
        )
        assertEquals(CartaoMedidas("80 kg", "peso a 1/11/2026 · ver medidas", estado.medidas[1]), p.cartaoMedidas)
    }

    @Test
    fun `sequencia de semanas`() {
        fun seq(vararg ts: Treino, quando: Long = agora): Int {
            val e = Estado(treinos = ts.toList())
            val cat = Catalogo(emptyList())
            return Progresso(e, cat, Analise(e, cat), quando, zona).semanasSeguidas
        }
        assertEquals(0, seq())
        // sem treino esta semana: a sequência conta a partir da semana passada
        assertEquals(2, seq(c, e))
        assertEquals(1, seq(a))
        assertEquals(0, seq(e), "a semana passada também não teve treino")
        assertEquals("semana seguida", Progresso(Estado(treinos = listOf(a)), catalogo, Analise(Estado(treinos = listOf(a)), catalogo), agora, zona).numeros[2].rotulo)
    }

    @Test
    fun `resumo desta semana comparado com a anterior`() {
        val r = p.semana
        assertEquals(ms(2026, 12, 14), r.inicio)
        assertEquals("desde segunda, 14/12", r.desde)
        assertEquals(EstatSemana(2, 2, 1000.0 + 1280.0 + 800.0, 5, min(105), listOf("Quadríceps" to 2, "Abdominais" to 1, "Peito" to 2)), r.atual)
        assertEquals(EstatSemana(2, 1, 560.0, 2, min(70), listOf("Cardio" to 1, "Peito" to 1)), r.anterior)
        assertEquals(
            listOf(
                MosaicoComparado("2", "dias de treino", "semana passada: 1", true),
                MosaicoComparado("3,1 t", "volume", "semana passada: 560 kg", true),
                MosaicoComparado("5", "séries", "semana passada: 2", true),
                MosaicoComparado("1 h 45 min", "a treinar", "semana passada: 1 h 10 min", true),
            ),
            r.mosaicos,
        )
        assertEquals(listOf("Quadríceps" to 2, "Peito" to 2, "Abdominais" to 1), r.musculos)
    }

    @Test
    fun `semana vazia`() {
        val e2 = Estado(treinos = listOf(c))
        val r = Progresso(e2, catalogo, Analise(e2, catalogo), agora, zona).semana
        assertTrue(r.musculos.isEmpty())
        assertEquals(MosaicoComparado("0", "dias de treino", "semana passada: 1", false), r.mosaicos[0])
        assertEquals(MosaicoComparado("0 kg", "volume", "semana passada: 560 kg", false), r.mosaicos[1])
        assertEquals(MosaicoComparado("0 min", "a treinar", "semana passada: 30 min", false), r.mosaicos[3])
        assertEquals("Ainda não treinaste esta semana.", ResumoSemana.SEM_TREINOS)
    }

    @Test
    fun `calendario`() {
        val dez = p.calendario(0)
        assertEquals("Dezembro 2026", dez.titulo)
        assertEquals(4, dez.total)
        assertEquals("4 treinos", dez.totalTexto)
        assertEquals(1, dez.vazios, "1 de dezembro de 2026 é terça")
        assertEquals(31, dez.dias.size)
        assertFalse(dez.podeAvancar)
        assertEquals(DiaCalendario(9, LocalDate.of(2026, 12, 9), 2, false), dez.dias[8])
        assertEquals("9: 2 treinos", dez.dias[8].descricao)
        assertTrue(dez.dias[14].hoje)
        assertEquals("15: 1 treino", dez.dias[14].descricao)
        assertEquals(0, dez.dias[0].treinos)

        val nov = p.calendario(-1)
        assertEquals("Novembro 2026", nov.titulo)
        assertEquals(6, nov.vazios, "1 de novembro de 2026 é domingo")
        assertEquals("2 treinos", nov.totalTexto)
        assertTrue(nov.podeAvancar)
        assertEquals("1 treino", p.calendario(-3).totalTexto)
        assertEquals("Janeiro 2026", p.calendario(-11).titulo)

        assertEquals(listOf(d, c), p.treinosDoDia(LocalDate.of(2026, 12, 9)))
        assertEquals("19:00 · Cardio", p.textoOpcaoDia(d))
        assertTrue(p.treinosDoDia(LocalDate.of(2026, 12, 10)).isEmpty())
    }

    @Test
    fun `ultimas 12 semanas`() {
        assertEquals(12, p.semanas.size)
        assertEquals("28/9", p.semanas.first().rotulo)
        assertEquals(ms(2026, 9, 28), p.semanas.first().inicio)
        assertEquals("14/12", p.semanas.last().rotulo)
        assertEquals("5/10", p.semanas[1].rotulo)
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 0, 1, 0, 1, 2, 2), p.semanas.map { it.treinos })

        val bt = p.barras(MetricaSemanas.TREINOS)
        assertEquals(Barra(2.0, 0.78f, "2", "14/12", false), bt[11])
        assertEquals(Barra(0.0, 0.02f, "", "28/9", true), bt[0])
        assertEquals(0.39f, bt[7].altura, 1e-6f)

        val bv = p.barras(MetricaSemanas.VOLUME)
        assertEquals("3,1 t", bv[11].texto)
        assertEquals("560", bv[10].texto)
        assertEquals("450", bv[7].texto)

        val bh = p.barras(MetricaSemanas.HORAS)
        assertEquals("1,8", bh[11].texto)
        assertEquals("1,2", bh[10].texto)
        assertEquals(1.75, p.semanas[11].horas, 1e-9)
    }

    @Test
    fun `series por musculo nos ultimos 30 dias`() {
        assertEquals(
            listOf(LinhaMusculo("Peito", 5, 1f), LinhaMusculo("Quadríceps", 3, .6f), LinhaMusculo("Abdominais", 1, .2f), LinhaMusculo("Cardio", 1, .2f)),
            p.musculos30,
        )
        val vazio = Progresso(Estado(treinos = listOf(g)), catalogo, Analise(Estado(treinos = listOf(g)), catalogo), agora, zona)
        assertTrue(vazio.musculos30.isEmpty())
    }

    @Test
    fun `exercicios mais feitos`() {
        assertEquals(
            listOf(
                LinhaExercicio("b-supino-barra", "Supino com barra", "Pe", 4, "80 kg × 8", "4 treinos · melhor: 80 kg × 8"),
                LinhaExercicio("b-agachamento-barra", "Agachamento com barra", "Qu", 2, "100 kg × 5", "2 treinos · melhor: 100 kg × 5"),
                LinhaExercicio("b-prancha", "Prancha", "Ab", 1, "60 s", "1 treino · melhor: 60 s"),
                LinhaExercicio("b-fundos-paralelas", "Fundos nas paralelas", "Pe", 1, "10 reps", "1 treino · melhor: 10 reps"),
                LinhaExercicio("b-corrida", "Corrida", "Ca", 1, "5 km · 30 min", "1 treino · melhor: 5 km · 30 min"),
            ),
            p.topExercicios,
        )
        val soAquecimento = Estado(treinos = listOf(t("Z", "Z", agora, 10, ExTreino("c-x", series = listOf(s(10.0, 1.0, TipoSerie.A))))))
        val pz = Progresso(soAquecimento, catalogo, Analise(soAquecimento, catalogo), agora, zona)
        assertEquals(LinhaExercicio("c-x", "Exercício removido", "?", 1, "—", "1 treino · melhor: —"), pz.topExercicios.single())
        // aquecimentos contam 0 séries mas o grupo aparece (como na web)
        assertEquals(listOf(LinhaMusculo("Outro", 0, 0f)), pz.musculos30)
    }

    @Test
    fun `detalhe de um exercicio de peso`() {
        val x = p.exercicio("b-supino-barra")
        assertTrue(x.feito)
        assertEquals("Peito · Barra · Peso e repetições", x.subtitulo)
        assertFalse(x.proprio)
        assertEquals(listOf(MetricaEx.PESO_MAX, MetricaEx.RM, MetricaEx.VOLUME), x.metricas)
        assertEquals(MetricaEx.PESO_MAX, x.metrica(null))
        assertEquals(MetricaEx.PESO_MAX, x.metrica(MetricaEx.CARGA_EXTRA), "a chave kg mantém-se")
        assertEquals(MetricaEx.PESO_MAX, x.metrica(MetricaEx.RITMO))
        assertEquals(
            listOf(
                MosaicoRecorde("Peso máximo", "80 kg × 8", b.inicio, "14/12/2026"),
                MosaicoRecorde("1RM estimado", "101,3 kg", b.inicio, "14/12/2026"),
                MosaicoRecorde("Melhor série", "640 kg", b.inicio, "14/12/2026"),
            ),
            x.recordes,
        )
        assertEquals(listOf(Ponto(g.inicio, 50.0), Ponto(e.inicio, 60.0), Ponto(c.inicio, 70.0), Ponto(b.inicio, 80.0)), x.serie(MetricaEx.PESO_MAX))
        assertEquals(listOf(500.0, 600.0, 560.0, 1280.0), x.serie(MetricaEx.VOLUME).map { it.y })
        assertEquals(80 * (1 + 8 / 30.0), x.serie(MetricaEx.RM).last().y, 1e-9)
        assertEquals(
            SessaoEx(b, "14/12/2026", "Superior", "80 kg × 8 · 80 kg × 8"),
            x.historico.first(),
        )
        assertEquals(listOf("B", "C", "E", "G"), x.historico.map { it.treino.id })
        val gr = x.grafico(MetricaEx.PESO_MAX, 300f, 200f)!!
        assertEquals(3, gr.recorde)
        assertEquals("80 kg", gr.textoUltimo)
        assertEquals("1/09", gr.rotuloInicio, "104 dias: formato curto")
        assertEquals("14/12", gr.rotuloFim)
    }

    @Test
    fun `detalhe de outros tipos`() {
        val pc = p.exercicio("b-fundos-paralelas")
        assertEquals(
            listOf(MosaicoRecorde("Mais repetições", "10 reps", b.inicio, "14/12/2026"), MosaicoRecorde("Mais carga extra", "sem carga", b.inicio, "14/12/2026")),
            pc.recordes,
        )
        assertEquals(listOf(MetricaEx.REPS_MAX, MetricaEx.REPS_TOTAL, MetricaEx.CARGA_EXTRA), pc.metricas)
        assertEquals(MetricaEx.CARGA_EXTRA, pc.metrica(MetricaEx.PESO_MAX))
        assertTrue(pc.serie(MetricaEx.CARGA_EXTRA).isEmpty(), "pontos ≤ 0 ficam de fora")
        assertNull(pc.grafico(MetricaEx.REPS_MAX, 300f, 200f), "só 1 ponto")

        val tempo = p.exercicio("b-prancha")
        assertEquals(listOf(MosaicoRecorde("Melhor marca", "60 s", a.inicio, "15/12/2026")), tempo.recordes)
        assertEquals(listOf(MetricaEx.TEMPO_MAX), tempo.metricas)

        val dist = p.exercicio("b-corrida")
        assertEquals(listOf(Ponto(d.inicio, 6.0)), dist.serie(MetricaEx.RITMO))
        assertEquals("min/km", MetricaEx.RITMO.unidade)
        assertEquals(listOf(MosaicoRecorde("Melhor marca", "5 km · 30 min", d.inicio, "9/12/2026")), dist.recordes)

        val nada = p.exercicio("c-nao-existe")
        assertFalse(nada.feito)
        assertEquals("Exercício removido", nada.exercicio.nome)
        assertEquals(listOf("—", "—", "—"), nada.recordes.map { it.texto })
        assertTrue(nada.historico.isEmpty())
    }

    @Test
    fun `exercicio proprio editavel e apagado`() {
        val ex = pt.bigorna.core.modelo.Exercicio("c-1", "Meu", "Costas", "Outro", TipoEx.REPS)
        val e1 = Estado(exercicios = listOf(ex, ex.copy(id = "c-2", apagado = true)))
        val cat = Catalogo(e1.exercicios)
        assertTrue(ProgressoExercicio("c-1", e1, cat, zona).editavel)
        val apagado = ProgressoExercicio("c-2", e1, cat, zona)
        assertTrue(apagado.proprio)
        assertFalse(apagado.editavel)
        assertFalse(ProgressoExercicio("b-prancha", e1, cat, zona).proprio)
    }
}
