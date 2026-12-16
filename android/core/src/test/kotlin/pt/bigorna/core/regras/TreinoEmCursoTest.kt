package pt.bigorna.core.regras

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import pt.bigorna.core.modelo.Alvo
import pt.bigorna.core.modelo.CampoSerie
import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.modelo.ExRotina
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.regras.Fx.CORRIDA
import pt.bigorna.core.regras.Fx.DIA
import pt.bigorna.core.regras.Fx.FLEXOES
import pt.bigorna.core.regras.Fx.FUNDOS
import pt.bigorna.core.regras.Fx.PRANCHA
import pt.bigorna.core.regras.Fx.PUXADA_EL
import pt.bigorna.core.regras.Fx.REMADA
import pt.bigorna.core.regras.Fx.SUPERMAN
import pt.bigorna.core.regras.Fx.SUPINO
import pt.bigorna.core.regras.Fx.T0
import pt.bigorna.core.regras.Fx.a
import pt.bigorna.core.regras.Fx.analise
import pt.bigorna.core.regras.Fx.ativo
import pt.bigorna.core.regras.Fx.ex
import pt.bigorna.core.regras.Fx.p
import pt.bigorna.core.regras.Fx.s
import pt.bigorna.core.regras.Fx.tec
import pt.bigorna.core.regras.Fx.treino
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TreinoEmCursoTest {
    private val alvo812 = Alvo("8-12", 60.0)

    @Nested
    inner class Comecar {
        private val hist = treino("h", T0, ex(SUPINO, a(10.0, 8.0), s(20.0, 10.0), s(22.5, 8.0), s(22.5, 8.0), descanso = 120))

        @Test
        fun `novoExTreino usa o ultimo treino e as definicoes`() {
            val t = tec(analise(hist, def = Definicoes(descanso = 60)))
            val e = t.novoExTreino(SUPINO)
            assertEquals(4, e.series.size)
            assertEquals(listOf(TipoSerie.A, TipoSerie.N, TipoSerie.N, TipoSerie.N), e.series.map { it.tipo })
            assertTrue(e.series.all { it.feito == false && it.kg == null && it.reps == null })
            assertEquals(120, e.descanso)
            assertNull(e.alvo)
            assertNull(e.ss)
            assertEquals("", e.nota)
            // sem histórico: 3 séries normais e o descanso das definições
            val n = t.novoExTreino(REMADA)
            assertEquals(3, n.series.size)
            assertEquals(60, n.descanso)
            // alvo da rotina manda
            val r = t.novoExTreino(SUPINO, AlvoEx(SUPINO, series = 2, reps = "8-12", kg = 22.5, descanso = 75, ss = "x"))
            assertEquals(listOf(TipoSerie.A, TipoSerie.N), r.series.map { it.tipo })
            assertEquals(75, r.descanso)
            assertEquals(Alvo("8-12", 22.5), r.alvo)
            assertEquals("x", r.ss)
            // series 0 conta como "não definido"; reps null → ""
            val z = t.novoExTreino(SUPINO, AlvoEx(SUPINO, series = 0, ss = ""))
            assertEquals(4, z.series.size)
            assertEquals(Alvo("", null), z.alvo)
            assertNull(z.ss)
        }

        @Test
        fun `comecar vazio rotina e repetir`() {
            val t = tec(analise(hist))
            val v = t.comecar(null, 123L, "id1")
            assertEquals("Treino", v.nome)
            assertNull(v.rotinaId)
            assertEquals(123L, v.inicio)
            assertTrue(v.exercicios.isEmpty())
            assertNull(v.fim)
            val r = Rotina("r1", "Superior", exercicios = listOf(ExRotina(SUPINO, 3, "8-12", 22.5, 90, "q"), ExRotina(REMADA, 3, "10", null, 60, "q")))
            val tr = t.comecar(ModeloTreino.deRotina(r), 5L, "id2")
            assertEquals("Superior", tr.nome)
            assertEquals("r1", tr.rotinaId)
            assertEquals(listOf(3, 3), tr.exercicios.map { it.series.size })
            assertEquals(listOf(90, 60), tr.exercicios.map { it.descanso })
            assertEquals(Alvo("10", null), tr.exercicios[1].alvo)
            assertEquals(listOf("q", "q"), tr.exercicios.map { it.ss })
            val rep = t.comecar(ModeloTreino.repetir(hist.copy(rotinaId = "r1")), 6L, "id3")
            assertEquals("Treino h", rep.nome)
            assertEquals("r1", rep.rotinaId)
            assertEquals(Alvo("", null), rep.exercicios[0].alvo)
            assertEquals(4, rep.exercicios[0].series.size)
            assertEquals(120, rep.exercicios[0].descanso)
            assertEquals("Treino", t.comecar(ModeloTreino(nome = ""), 1, "x").nome)
        }
    }

    @Nested
    inner class AnteriorEPlaceholders {
        private val prev = ex(SUPINO, a(10.0, 8.0), s(20.0, 10.0), s(22.5, 8.0))

        @Test
        fun `serieAnterior emparelha aquecimentos e repete a ultima de trabalho`() {
            val e = ex(SUPINO, p(tipo = TipoSerie.A), p(tipo = TipoSerie.A), p(), p(), p(), p(tipo = TipoSerie.F))
            val r = (0 until 6).map { TreinoEmCurso.serieAnterior(prev, e, it)?.let { s -> s.kg } }
            assertEquals(listOf(10.0, null, 20.0, 22.5, 22.5, 22.5), r)
            assertNull(TreinoEmCurso.serieAnterior(null, e, 0))
            assertNull(TreinoEmCurso.serieAnterior(ex(SUPINO, s(1.0, 1.0)), ex(SUPINO, p(tipo = TipoSerie.A)), 0))
        }

        @Test
        fun `linhas da tabela`() {
            val an = analise(treino("h", T0, prev))
            val t = tec(an)
            val at = ativo(t.novoExTreino(SUPINO))
            val at2 = t.novaSerie(at, 0)
            val l = t.linhas(at2, 0)
            assertEquals(listOf("A", "1", "2", "3"), l.map { it.rotulo })
            assertEquals(listOf("10 kg × 8", "20 kg × 10", "22,5 kg × 8", "22,5 kg × 8"), l.map { it.textoAnterior })
            assertEquals(listOf(10.0, 20.0, 22.5, 22.5), l.map { it.placeholders[CampoSerie.KG] })
            assertEquals(listOf(8.0, 10.0, 8.0, 8.0), l.map { it.placeholders[CampoSerie.REPS] })
            assertEquals("Série 1, Aquecimento", l[0].descricao)
            assertEquals("Série 2, Normal", l[1].descricao)
            // sem histórico: "—" e sem anterior
            val l2 = t.linhas(ativo(ex(REMADA, p())), 0)
            assertEquals("—", l2[0].textoAnterior)
            assertNull(l2[0].anterior)
            // marca de PR
            val l3 = t.linhas(at2, 0, recordes = mapOf(0 to 2))
            assertEquals(listOf(false, false, true, false), l3.map { it.recorde })
        }

        @Test
        fun `placeholder por prioridade`() {
            val an = analise(treino("h", T0, prev))
            val t = tec(an)
            // anterior antes do alvo
            val at = ativo(ex(SUPINO, p(), alvo = Alvo("8-12", 60.0)))
            assertEquals(20.0, t.placeholder(at, 0, 0, CampoSerie.KG))
            assertEquals(10.0, t.placeholder(at, 0, 0, CampoSerie.REPS))
            // sem histórico: alvo (kg; reps = primeiro número)
            val at2 = ativo(ex(REMADA, p(), alvo = Alvo("8-12", 30.0)))
            assertEquals(30.0, t.placeholder(at2, 0, 0, CampoSerie.KG))
            assertEquals(8.0, t.placeholder(at2, 0, 0, CampoSerie.REPS))
            assertNull(t.placeholder(ativo(ex(REMADA, p())), 0, 0, CampoSerie.KG))
            assertEquals(45.0, t.placeholder(ativo(ex(PRANCHA, p(), alvo = Alvo("45"))), 0, 0, CampoSerie.SEG))
            assertNull(t.placeholder(ativo(ex(CORRIDA, p(), alvo = Alvo("5"))), 0, 0, CampoSerie.KM))
            // sugestão aplicada manda nas séries não‑A
            val at3 = ativo(ex(SUPINO, p(tipo = TipoSerie.A), p(), alvo = Alvo("8-12", 60.0), sugKg = 62.5))
            assertEquals(62.5, t.placeholder(at3, 0, 1, CampoSerie.KG))
            assertEquals(8.0, t.placeholder(at3, 0, 1, CampoSerie.REPS))
            assertEquals(10.0, t.placeholder(at3, 0, 0, CampoSerie.KG)) // aquecimento: anterior
            // sugKg sem alvo: reps vem do anterior
            val at4 = ativo(ex(SUPINO, p(), sugKg = 62.5))
            assertEquals(10.0, t.placeholder(at4, 0, 0, CampoSerie.REPS))
            // sugKg com alvo sem números: reps null (não cai no anterior), como na web
            val at5 = ativo(ex(SUPINO, p(), sugKg = 62.5, alvo = Alvo("")))
            assertNull(t.placeholder(at5, 0, 0, CampoSerie.REPS))
        }

        @Test
        fun `em edicao o anterior vem de treinos antes do inicio editado`() {
            val an = analise(
                treino("a", T0, ex(SUPINO, s(20.0, 10.0))),
                treino("b", T0 + DIA, ex(SUPINO, s(30.0, 10.0))),
                treino("c", T0 + 2 * DIA, ex(SUPINO, s(40.0, 10.0))),
            )
            val t = tec(an)
            val b = TreinoEmCurso.prepararEdicao(an.treinos.first { it.id == "b" })
            assertEquals(20.0, t.placeholder(b, 0, 0, CampoSerie.KG, edicao = true))
            assertEquals("20 kg × 10", t.linhas(b, 0, edicao = true)[0].textoAnterior)
            // treino em curso: o mais recente
            assertEquals(40.0, t.placeholder(ativo(ex(SUPINO, p())), 0, 0, CampoSerie.KG))
        }

        @Test
        fun `usar anterior e nova serie`() {
            val t = tec(analise(treino("h", T0, prev)))
            val at = ativo(ex(SUPINO, p(tipo = TipoSerie.A), p(kg = 99.0)))
            val u = t.usarAnterior(at, 0, 1)
            assertEquals(s(20.0, 10.0, feito = false), u.exercicios[0].series[1]) // copia os placeholders
            val n = t.novaSerie(ativo(ex(SUPINO, s(25.0, 8.0, rpe = 9.0, nota = "x"))), 0)
            assertEquals(Serie(tipo = TipoSerie.N, feito = false, kg = 25.0, reps = 8.0), n.exercicios[0].series[1])
            val n2 = t.novaSerie(ativo(ex(PRANCHA, s(5.0, seg = 40.0))), 0)
            assertEquals(Serie(tipo = TipoSerie.N, feito = false, seg = 40.0), n2.exercicios[0].series[1]) // só colunas do tipo
            assertEquals(Serie(tipo = TipoSerie.N, feito = false), t.novaSerie(ativo(ex(SUPINO)), 0).exercicios[0].series[0])
            assertEquals(12.5, t.definirValor(at, 0, 1, CampoSerie.KG, "12,5").exercicios[0].series[1].kg)
            assertNull(t.definirValor(at, 0, 1, CampoSerie.KG, "").exercicios[0].series[1].kg)
        }
    }

    @Nested
    inner class Marcar {
        @Test
        fun `preenche com placeholders e inicia descanso`() {
            val t = tec(analise())
            val at = ativo(ex(SUPINO, p(), p(), alvo = alvo812, descanso = 120))
            val r = t.alternarFeito(at, 0, 0)
            assertTrue(r.feita)
            assertNull(r.erro)
            assertEquals(Serie(TipoSerie.N, true, kg = 60.0, reps = 8.0), r.treino.exercicios[0].series[0])
            assertEquals(120, r.descanso)
            assertNull(r.irPara)
            assertNull(r.recorde) // nunca feito antes
            // tocar outra vez desmarca
            val d = t.alternarFeito(r.treino, 0, 0)
            assertFalse(d.feita)
            assertEquals(false, d.treino.exercicios[0].series[0].feito)
            assertEquals(60.0, d.treino.exercicios[0].series[0].kg)
            assertNull(d.descanso)
        }

        @Test
        fun `campos obrigatorios em falta`() {
            val t = tec(analise())
            val r = t.alternarFeito(ativo(ex(SUPINO, p())), 0, 0)
            assertFalse(r.feita)
            assertEquals("Preenche kg e Reps antes de marcar", r.erro)
            // o que foi preenchido fica (como na web), mas a série não fica feita
            val r2 = t.alternarFeito(ativo(ex(SUPINO, p(), alvo = Alvo("", 50.0))), 0, 0)
            assertEquals("Preenche Reps antes de marcar", r2.erro)
            assertEquals(50.0, r2.treino.exercicios[0].series[0].kg)
            assertEquals(false, r2.treino.exercicios[0].series[0].feito)
            assertEquals("Preenche Reps antes de marcar", t.alternarFeito(ativo(ex(FUNDOS, p())), 0, 0).erro)
            assertEquals("Preenche Seg antes de marcar", t.alternarFeito(ativo(ex(PRANCHA, p())), 0, 0).erro)
            assertEquals("Preenche km e Min antes de marcar", t.alternarFeito(ativo(ex(CORRIDA, p())), 0, 0).erro)
            // pc: kg é opcional
            val pc = t.alternarFeito(ativo(ex(FUNDOS, p(reps = 10.0))), 0, 0)
            assertTrue(pc.feita)
            assertNull(pc.treino.exercicios[0].series[0].kg)
        }

        @Test
        fun `superset nao inicia descanso e salta para o seguinte`() {
            val t = tec(analise())
            val at = ativo(
                ex(SUPINO, p(20.0, 10.0), p(20.0, 10.0), ss = "x", descanso = 90),
                ex(REMADA, p(20.0, 10.0), p(20.0, 10.0), ss = "x", descanso = 60),
                ex(PRANCHA, p(seg = 30.0), descanso = 0),
            )
            val r1 = t.alternarFeito(at, 0, 0)
            assertNull(r1.descanso)
            assertEquals(1, r1.irPara)
            // último do superset: inicia o descanso e volta ao primeiro, que tem séries por fazer
            val r2 = t.alternarFeito(r1.treino, 1, 0)
            assertEquals(60, r2.descanso)
            assertEquals(0, r2.irPara)
            // quando o primeiro já está todo feito, não há scroll
            val r3 = t.alternarFeito(t.alternarFeito(r2.treino, 0, 1).treino, 1, 1)
            assertEquals(60, r3.descanso)
            assertNull(r3.irPara)
            // descanso 0 → não inicia
            assertNull(t.alternarFeito(at, 2, 0).descanso)
        }

        @Test
        fun `recorde ao vivo e edicao`() {
            val an = analise(treino("h", T0, ex(SUPINO, s(20.0, 10.0))))
            val t = tec(an)
            val r = t.alternarFeito(ativo(ex(SUPINO, p(25.0, 10.0))), 0, 0)
            assertEquals("25 kg × 10", assertNotNull(r.recorde).serie)
            assertEquals(90, r.descanso)
            // em edição: marca, sem recorde, descanso nem scroll
            val ed = t.alternarFeito(ativo(ex(SUPINO, p(25.0, 10.0), ss = "x"), ex(REMADA, p(1.0, 1.0), ss = "x")), 0, 0, edicao = true)
            assertTrue(ed.feita)
            assertNull(ed.recorde)
            assertNull(ed.descanso)
            assertNull(ed.irPara)
        }
    }

    @Nested
    inner class Sugestao {
        private fun hist(vararg sess: List<Serie>, exId: String = SUPINO) =
            sess.mapIndexed { k, ss -> treino("h$k", T0 + k * DIA, ex(exId, *ss.toTypedArray())) }.toTypedArray()

        @Test
        fun `subir a carga em kg`() {
            val an = analise(*hist(listOf(a(30.0, 12.0), s(60.0, 12.0), s(60.0, 13.0)), listOf(s(60.0, 12.0), s(55.0, 12.0))))
            val t = tec(an)
            val at = ativo(ex(SUPINO, p(), alvo = Alvo("8-12", 60.0)))
            val sg = assertNotNull(t.sugestao(at, 0))
            assertEquals("Fizeste 12 repetições em todas as séries nas últimas 2 vezes com 60 kg. Sobe para 62,5 kg.", sg.texto)
            assertEquals(62.5, sg.kg)
            assertEquals(DicaSugestao(sg.texto, 62.5), t.dicaSugestao(at, 0))
            val ap = t.aplicarSugestao(at, 0, 62.5)
            assertEquals(DicaSugestao("Sugestão aplicada: 62,5 kg.", null), t.dicaSugestao(ap, 0))
            assertEquals(62.5, t.placeholder(ap, 0, 0, CampoSerie.KG))
            assertNull(t.dicaSugestao(t.dispensarSugestao(at, 0), 0))
            // incremento configurável
            val t5 = tec(analise(Fx.estado(an.treinos, def = Definicoes(incKg = 5.0))))
            assertEquals(65.0, t5.sugestao(at, 0)?.kg)
            assertEquals(61.0, tec(analise(Fx.estado(an.treinos, def = Definicoes(incKg = 1.0)))).sugestao(at, 0)?.kg)
        }

        @Test
        fun `condicoes que impedem a sugestao`() {
            val ok = hist(listOf(s(60.0, 12.0)), listOf(s(60.0, 12.0)))
            val at = ativo(ex(SUPINO, p(), alvo = Alvo("8-12")))
            assertNotNull(tec(analise(*ok)).sugestao(at, 0))
            assertNull(tec(analise(*hist(listOf(s(60.0, 12.0)), listOf(s(60.0, 11.0))))).sugestao(at, 0)) // uma série abaixo
            assertNull(tec(analise(*hist(listOf(s(60.0, 12.0)), listOf(s(57.5, 12.0))))).sugestao(at, 0)) // cargas diferentes
            assertNull(tec(analise(*hist(listOf(s(60.0, 12.0))))).sugestao(at, 0))                        // só 1 sessão
            assertNull(tec(analise(Fx.estado(ok.toList(), def = Definicoes(sugestoes = false)))).sugestao(at, 0))
            assertNull(tec(analise(*ok)).sugestao(at, 0, edicao = true))
            assertNull(tec(analise(*ok)).sugestao(ativo(ex(SUPINO, p())), 0))                         // sem alvo
            assertNull(tec(analise(*ok)).sugestao(ativo(ex(SUPINO, p(), alvo = Alvo("máx"))), 0))     // sem número
            assertNull(tec(analise(*ok)).sugestao(ativo(ex(SUPINO, p(), alvo = Alvo("0"))), 0))       // topo 0
            // reps de aquecimento não contam
            assertNotNull(tec(analise(*hist(listOf(a(20.0, 5.0), s(60.0, 12.0)), listOf(s(60.0, 12.0))))).sugestao(at, 0))
            // o próprio treino (mesmo id) não conta como sessão
            val comAtivo = ok + treino("ativo", T0 + 10 * DIA, ex(SUPINO, s(70.0, 12.0)))
            assertEquals(62.5, tec(analise(*comAtivo)).sugestao(at, 0)?.kg)
            // distância: nunca
            assertNull(tec(analise(*hist(listOf(s(km = 5.0)), listOf(s(km = 5.0)), exId = CORRIDA))).sugestao(ativo(ex(CORRIDA, p(), alvo = Alvo("5"))), 0))
        }

        @Test
        fun `textos de tempo reps e peso corporal`() {
            val tempo = tec(analise(*hist(listOf(s(seg = 45.0)), listOf(s(seg = 50.0)), exId = PRANCHA)))
            assertEquals(
                Sugestao("Aguentaste 45 s em todas as séries nas últimas 2 vezes. Tenta 50 s."),
                tempo.sugestao(ativo(ex(PRANCHA, p(), alvo = Alvo("45"))), 0),
            )
            val flex = tec(analise(*hist(listOf(s(reps = 10.0)), listOf(s(reps = 12.0)), exId = FLEXOES)))
            assertEquals(
                "Fizeste 10 repetições em todas as séries nas últimas 2 vezes. Tenta 11 por série, ou passa para a versão com peso.",
                flex.sugestao(ativo(ex(FLEXOES, p(), alvo = Alvo("10"))), 0)?.texto,
            )
            assertEquals(
                "Fizeste 8.5 repetições em todas as séries nas últimas 2 vezes. Tenta 9.5 por série, ou passa para a versão com peso.",
                flex.sugestao(ativo(ex(FLEXOES, p(), alvo = Alvo("8,5"))), 0)?.texto,
            )
            val pux = tec(analise(*hist(listOf(s(reps = 15.0)), listOf(s(reps = 15.0)), exId = PUXADA_EL)))
            assertEquals(
                "Fizeste 15 repetições em todas as séries nas últimas 2 vezes. Tenta 16 por série.",
                pux.sugestao(ativo(ex(PUXADA_EL, p(), alvo = Alvo("12-15"))), 0)?.texto,
            )
            val fundos = tec(analise(*hist(listOf(s(5.0, 10.0)), listOf(s(5.0, 10.0)), exId = FUNDOS)))
            assertEquals(
                Sugestao("Fizeste 10 repetições em todas as séries nas últimas 2 vezes com 5 kg. Sobe para 7,5 kg.", 7.5),
                fundos.sugestao(ativo(ex(FUNDOS, p(), alvo = Alvo("10"))), 0),
            )
            val sm = tec(analise(*hist(listOf(s(reps = 10.0)), listOf(s(reps = 10.0)), exId = SUPERMAN)))
            assertEquals(
                Sugestao("Fizeste 10 repetições em todas as séries nas últimas 2 vezes. Tenta 11 por série."),
                sm.sugestao(ativo(ex(SUPERMAN, p(), alvo = Alvo("10"))), 0),
            )
        }
    }

    @Nested
    inner class Aquecimento {
        private val t = tec(analise())
        private fun kgs(base: Double) = TreinoEmCurso.series(base).map { it.kg }

        @Test
        fun `exemplos da spec com Math round metade para cima`() {
            assertEquals(listOf(30.0, 42.5, 50.0), kgs(60.0))
            assertEquals(listOf(13.0, 18.0, 21.0), kgs(25.0))
            assertEquals(listOf(20.0, 27.5, 35.0), kgs(40.0))
            assertEquals(listOf(10.0, 14.0, 17.0), kgs(20.0))
            assertEquals(listOf(8.0, 5.0, 3.0), TreinoEmCurso.series(60.0).map { it.reps })
            assertTrue(TreinoEmCurso.series(60.0).all { it.tipo == TipoSerie.A && it.feito == false })
        }

        @Test
        fun `dica e adicionar`() {
            val at = ativo(ex(SUPINO, p(), p(), alvo = Alvo("8", 60.0)))
            val d = assertNotNull(t.dicaAquecimento(at, 0))
            assertEquals("Aquecimento sugerido: 30 kg × 8 · 42,5 kg × 5 · 50 kg × 3", d.texto)
            val com = t.adicionarAquecimento(at, 0)
            assertEquals(listOf(TipoSerie.A, TipoSerie.A, TipoSerie.A, TipoSerie.N, TipoSerie.N), com.exercicios[0].series.map { it.tipo })
            assertEquals(listOf(30.0, 42.5, 50.0, null, null), com.exercicios[0].series.map { it.kg })
            assertNull(t.dicaAquecimento(com, 0))                                   // já tem aquecimento
            assertNull(t.dicaAquecimento(t.dispensarAquecimento(at, 0), 0))          // dispensado
            assertNull(t.dicaAquecimento(ativo(ex(SUPINO, s(60.0, 8.0), p())), 0))  // já há série feita
            assertNull(t.dicaAquecimento(at, 0, edicao = true))
            // o valor da série manda sobre o placeholder
            assertEquals("Aquecimento sugerido: 13 kg × 8 · 18 kg × 5 · 21 kg × 3", t.dicaAquecimento(ativo(ex(SUPINO, p(25.0), alvo = Alvo("", 60.0))), 0)?.texto)
            assertNull(t.dicaAquecimento(ativo(ex(SUPINO, p(19.5))), 0))            // < 20 kg
            assertNull(t.dicaAquecimento(ativo(ex(FUNDOS, p(30.0, 10.0))), 0))      // só tipo kg
            assertNull(t.dicaAquecimento(ativo(ex(SUPINO, p())), 0))                // sem base
            assertEquals(at, t.adicionarAquecimento(ativo(ex(SUPINO, p())), 0).let { at }) // sem base: igual
        }
    }

    @Nested
    inner class Exercicios {
        private val t = tec(analise(treino("h", T0, ex(REMADA, a(10.0, 5.0), s(30.0, 10.0), descanso = 45))))

        @Test
        fun `mover remover trocar e superset`() {
            val at = ativo(ex(SUPINO, s(20.0, 10.0), ss = "x"), ex(FLEXOES, p(), ss = "x"), ex(PRANCHA, p()))
            val m = t.moverExercicio(at, 2, -1)
            assertEquals(listOf(SUPINO, PRANCHA, FLEXOES), m.exercicios.map { it.exExId() })
            assertEquals(listOf(null, null, null), m.exercicios.map { it.ss }) // superset desfeito
            assertEquals(at, t.moverExercicio(at, 0, -1))
            assertEquals(at, t.moverExercicio(at, 2, 1))
            val r = t.removerExercicio(at, 1)
            assertEquals(listOf(SUPINO, PRANCHA), r.exercicios.map { it.exId })
            assertNull(r.exercicios[0].ss)
            val tr = t.trocarExercicio(at, 0, REMADA)
            assertEquals(REMADA, tr.exercicios[0].exId)
            assertEquals(listOf(Serie(TipoSerie.N, false)), tr.exercicios[0].series)
            assertEquals(45, tr.exercicios[0].descanso)
            assertEquals("n1", tr.exercicios[0].ss)
            assertEquals("n1", tr.exercicios[1].ss)
            val ss = t.alternarSuperset(at, 1)
            assertEquals(1, ss.exercicios.map { it.ss }.toSet().size)
            val tirado = t.tirarSuperset(at, 0)
            assertTrue(tirado.exercicios.all { it.ss == null })
            val add = t.adicionarExercicios(ativo(), listOf(REMADA, SUPINO))
            assertEquals(listOf(REMADA, SUPINO), add.exercicios.map { it.exId })
            assertEquals(listOf(TipoSerie.A, TipoSerie.N), add.exercicios[0].series.map { it.tipo })
            assertEquals(30, t.mudarDescanso(at, 2, 30).exercicios[2].descanso)
        }

        private fun pt.bigorna.core.modelo.ExTreino.exExId() = exId

        @Test
        fun `menu da serie`() {
            val at = ativo(ex(SUPINO, p(), p()))
            assertEquals(TipoSerie.D, t.mudarTipoSerie(at, 0, 1, TipoSerie.D).exercicios[0].series[1].tipo)
            assertEquals(8.5, t.mudarRpe(at, 0, 0, 8.5).exercicios[0].series[0].rpe)
            assertNull(t.mudarRpe(t.mudarRpe(at, 0, 0, 8.5), 0, 0, 0.0).exercicios[0].series[0].rpe)
            assertEquals("ok", t.mudarNotaSerie(at, 0, 0, "  ok ").exercicios[0].series[0].nota)
            assertNull(t.mudarNotaSerie(at, 0, 0, "   ").exercicios[0].series[0].nota)
            assertEquals(1, t.removerSerie(at, 0, 0).exercicios[0].series.size)
            assertEquals("nota", t.mudarNotaEx(at, 0, "nota").exercicios[0].nota)
            assertEquals("Pernas", t.mudarNome(at, "Pernas").nome)
            assertEquals(at, t.removerSerie(at, 0, 9))
        }

        @Test
        fun `meta e proxima serie`() {
            val at = ativo(
                ex(SUPINO, a(10.0, 5.0), s(20.0, 10.0), p(), alvo = Alvo("8-12", 22.5), ss = "x"),
                ex(REMADA, p(tipo = TipoSerie.A), p(), alvo = Alvo("", null), ss = "x"),
                ex(PRANCHA, p(), descanso = 0, alvo = Alvo("45")),
            )
            assertEquals("Sem descanso: segue para o próximo · objetivo 8-12 a 22,5 kg", t.metaExercicio(at, 0))
            assertEquals("Descanso 1:30", t.metaExercicio(at, 1))
            assertEquals("Descanso sem descanso · objetivo 45", t.metaExercicio(at, 2))
            assertEquals("Supino com halteres, série 2", t.proximaSerie(at))
            val semSup = at.copy(exercicios = listOf(at.exercicios[1]))
            assertEquals("Remada unilateral com halter, aquecimento", t.proximaSerie(semSup))
            assertEquals("", t.proximaSerie(ativo(ex(SUPINO, s(1.0, 1.0)))))
            assertEquals("", t.proximaSerie(null))
        }
    }

    @Nested
    inner class Terminar {
        private val rot = Rotina("r1", "Superior", exercicios = listOf(ExRotina(SUPINO, 3, "8-12", 22.5, 90), ExRotina(FLEXOES, 3, "10", null, 60)))
        private val an = analise(treino("h", T0, ex(SUPINO, s(20.0, 10.0))))
        private val t = tec(an)
        private val at = ativo(
            ex(SUPINO, s(25.0, 10.0), p(22.5, null), p(), alvo = Alvo("8-12", 22.5), ss = "x"),
            ex(FLEXOES, p(reps = 12.0), ss = "x"),
            ex(PRANCHA, p()),
            rotinaId = "r1",
        )
        private val agora = T0 + 30 * DIA + 45 * 60_000

        @Test
        fun contagem() {
            val c = t.contagem(at)
            assertEquals(ContagemTerminar(1, 2, true), c)
            assertFalse(c.pedirEscolha)
            assertEquals("Marcar as 2 séries preenchidas como feitas e guardar", c.opcaoMarcar)
            assertEquals("Marcar a série preenchida como feita e guardar", ContagemTerminar(0, 1, true).opcaoMarcar)
            assertNull(ContagemTerminar(0, 0, true).opcaoMarcar)
            assertTrue(ContagemTerminar(0, 0, true).pedirEscolha)
        }

        @Test
        fun `construir so feitas marcar ou vazio`() {
            val f = t.construir(at, marcar = false, vazio = false, agora = agora)
            assertEquals(1, f.exercicios.size)
            assertEquals(listOf(s(25.0, 10.0)), f.exercicios[0].series)
            assertNull(f.exercicios[0].ss) // ficou sozinho
            assertEquals(agora, f.fim)
            val m = t.construir(at, marcar = true, vazio = false, agora = agora)
            assertEquals(listOf(SUPINO, FLEXOES), m.exercicios.map { it.exId })
            // a preenchida recebe os placeholders (reps = 1.º número do alvo; anterior 20×10 → reps 10)
            assertEquals(Serie(TipoSerie.N, true, kg = 22.5, reps = 10.0), m.exercicios[0].series[1])
            assertEquals(2, m.exercicios[0].series.size)
            assertEquals(m.exercicios[0].ss, m.exercicios[1].ss)
            assertEquals("n1", m.exercicios[0].ss)
            val v = t.construir(at, marcar = false, vazio = true, agora = agora)
            assertTrue(v.exercicios.isEmpty())
        }

        @Test
        fun `resumo do dialogo terminar`() {
            val r = t.prepararTerminar(at, null, agora, listOf(rot))
            assertEquals("45 min", r.duracao)
            assertEquals(250.0, r.volume)
            assertEquals(1, r.series)
            assertEquals(mapOf(0 to 0), r.recordes)
            assertEquals("Recordes: Supino com halteres.", r.textoRecordes)
            assertEquals("recorde", r.rotuloRecordes)
            assertEquals("Guardar também as 2 séries preenchidas que não marcaste", r.checkPreench)
            assertNull(r.aviso)
            assertEquals(rot, r.rotina)
            assertEquals("Atualizar a rotina \"Superior\" com estes exercícios e séries", r.checkRotina)
            // só uma preenchida
            val um = at.copy(exercicios = at.exercicios.take(1))
            assertEquals("Guardar também a série preenchida que não marcaste", t.prepararTerminar(um, null, agora, emptyList()).checkPreench)
            // sem preenchidas mas com séries por fazer
            val semP = ativo(ex(SUPINO, s(25.0, 10.0), p()))
            val r2 = t.prepararTerminar(semP, null, agora, emptyList())
            assertNull(r2.checkPreench)
            assertEquals("As séries não marcadas não são guardadas.", r2.aviso)
            assertNull(r2.rotina)
            assertNull(t.prepararTerminar(ativo(ex(SUPINO, s(25.0, 10.0))), null, agora, emptyList()).aviso)
            // vazio
            val v = t.prepararTerminar(ativo(ex(SUPINO, p()), rotinaId = "r1"), EscolhaTerminar.VAZIO, agora, listOf(rot))
            assertEquals("O treino fica no histórico com a duração e as notas, sem séries.", v.aviso)
            assertNull(v.rotina)
            assertTrue(v.final.exercicios.isEmpty())
            assertNull(v.textoRecordes)
            // marcar
            val mk = t.prepararTerminar(ativo(ex(SUPINO, p(30.0, 5.0))), EscolhaTerminar.MARCAR, agora, emptyList())
            assertEquals(1, mk.series)
            assertNull(mk.checkPreench)
        }

        @Test
        fun `finalizar remove alvo calcula prs e guarda notas`() {
            val f = t.finalizar(at, null, guardarPreenchidas = true, notas = "  Boa sessão \n", agora = agora)
            assertEquals("Boa sessão", f.notas)
            assertEquals(1, f.prs)
            assertTrue(f.exercicios.all { it.alvo == null })
            assertEquals(2, f.exercicios[0].series.size)
            val f2 = t.finalizar(at, null, guardarPreenchidas = false, notas = "", agora = agora)
            assertEquals(1, f2.exercicios.size)
            assertEquals(0, t.finalizar(at, EscolhaTerminar.VAZIO, false, "", agora).prs)
            assertEquals("Treino guardado", TreinoEmCurso.avisoGuardado(0))
            assertEquals("Treino guardado, com 1 recorde!", TreinoEmCurso.avisoGuardado(1))
            assertEquals("Treino guardado, com 3 recordes!", TreinoEmCurso.avisoGuardado(3))
        }
    }

    @Nested
    inner class Edicao {
        @Test
        fun `preparar guardar e datas`() {
            val orig = treino("b", T0 + DIA, ex(SUPINO, s(30.0, 10.0, feito = null), s(32.0, 10.0, feito = null)), fim = T0 + DIA + 50 * 60_000)
            val an = analise(treino("a", T0, ex(SUPINO, s(20.0, 10.0))), orig)
            val t = tec(an)
            val ed = TreinoEmCurso.prepararEdicao(orig)
            assertTrue(ed.exercicios[0].series.all { it.feito == true })
            val desm = t.alternarFeito(ed, 0, 1, edicao = true).treino
            val g = assertNotNull(t.guardarEdicao(desm))
            assertEquals(1, g.exercicios[0].series.size)
            assertEquals(1, g.prs)
            assertNull(t.guardarEdicao(t.alternarFeito(desm, 0, 0, edicao = true).treino))
            assertEquals(50L, TreinoEmCurso.duracaoMin(ed))
            val mi = TreinoEmCurso.mudarInicio(ed, T0 + 3 * DIA)
            assertEquals(T0 + 3 * DIA + 50 * 60_000, mi.fim)
            assertEquals(T0 + DIA + 45 * 60_000, TreinoEmCurso.mudarDuracao(ed, "45").fim)
            assertEquals(T0 + DIA + 90_000, TreinoEmCurso.mudarDuracao(ed, "1,5").fim)
            assertEquals(ed, TreinoEmCurso.mudarDuracao(ed, "x"))
        }
    }
}
