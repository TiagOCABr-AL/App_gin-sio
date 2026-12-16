package pt.bigorna.app.ui.progresso

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.bigorna.app.ui.comp.ACarregar
import pt.bigorna.app.ui.comp.BarraGrafico
import pt.bigorna.app.ui.comp.BarraProporcao
import pt.bigorna.app.ui.comp.Bolinha
import pt.bigorna.app.ui.comp.BotaoIcone
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.Cartao
import pt.bigorna.app.ui.comp.CartaoNavegacao
import pt.bigorna.app.ui.comp.Divisoria
import pt.bigorna.app.ui.comp.EstadoVazio
import pt.bigorna.app.ui.comp.GraficoBarras
import pt.bigorna.app.ui.comp.LinhaLista
import pt.bigorna.app.ui.comp.ListaCartao
import pt.bigorna.app.ui.comp.MenuOpcoes
import pt.bigorna.app.ui.comp.Opcao
import pt.bigorna.app.ui.comp.Segmentos
import pt.bigorna.app.ui.comp.TituloSecao
import pt.bigorna.app.ui.comp.rememberAgora
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.nav.semDeslizarSecoes
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.Circulo
import pt.bigorna.app.ui.tema.PlexMono
import pt.bigorna.app.ui.tema.maiusculas
import pt.bigorna.core.estatisticas.DiaCalendario
import pt.bigorna.core.estatisticas.MesCalendario
import pt.bigorna.core.estatisticas.MetricaSemanas
import pt.bigorna.core.estatisticas.Progresso
import pt.bigorna.core.estatisticas.ResumoSemana
import pt.bigorna.core.modelo.Treino

/**
 * Estado de interface que dura enquanto a app estiver viva (spec 03 §14: deslocamento do calendário, métrica das
 * 12 semanas e métrica das medidas ficam só em memória).
 */
internal object MemoriaProgresso {
    var deslocCalendario by mutableIntStateOf(0)
    var metricaSemanas by mutableStateOf(MetricaSemanas.TREINOS)
    var campoMedidas by mutableStateOf<pt.bigorna.core.estatisticas.CampoMed?>(null)

    /** Último Progresso calculado (evita "A carregar…" ao voltar ao separador sem mudanças). */
    @Volatile private var ultimo: Triple<Any, Long, Progresso>? = null
    fun cache(analise: Any, hora: Long): Progresso? = ultimo?.takeIf { it.first === analise && it.second == hora }?.third
    fun guardar(analise: Any, hora: Long, p: Progresso) { ultimo = Triple(analise, hora, p) }
}

/** Ecrã Progresso (spec 03 §5.1–5.7). Os números são calculados uma vez por análise (e por hora), fora da thread principal. */
@Composable
fun EcraProgresso(args: ArgsEcra) {
    val vm = args.vm
    val d by vm.derivados.collectAsStateWithLifecycle()
    // Recalcula ao mudar de hora (mudança de dia / semana / mês sem novos dados).
    val agora by rememberAgora(60_000L)
    val hora = agora / 3_600_000L
    val prog by produceState(MemoriaProgresso.cache(d.analise, hora), d.analise, hora) {
        val a = d.analise
        value = MemoriaProgresso.cache(a, hora)
            ?: withContext(Dispatchers.Default) { Progresso(a.estado, a.catalogo, a, System.currentTimeMillis()) }
                .also { MemoriaProgresso.guardar(a, hora, it) }
    }
    var diaEscolhido by remember { mutableStateOf<List<Treino>?>(null) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = args.padding) {
        item(key = "cabecalho") {
            Cabecalho(titulo = "Progresso", onDefinicoes = { args.nav.abrir(Rota.Definicoes) })
        }
        val p = prog
        if (p == null || !d.estado.carregado) {
            item(key = "carregar") { ACarregar() }
            return@LazyColumn
        }
        item(key = "medidas") {
            CartaoNavegacao(
                titulo = p.cartaoMedidas.titulo,
                meta = p.cartaoMedidas.meta,
                onClick = { args.nav.abrir(Rota.Medidas) },
                modifier = Modifier.padding(bottom = 24.dp),
            )
        }
        item(key = "numeros") {
            LinhaNumeros(p.numeros.map { Numero(it.valor, it.rotulo) }, modifier = Modifier.padding(bottom = 24.dp))
        }
        item(key = "semana") { CartaoSemana(p.semana) }
        item(key = "calendario") {
            CartaoCalendario(p, onDia = { dia ->
                val ts = p.treinosDoDia(dia.data)
                when (ts.size) {
                    0 -> Unit
                    1 -> args.nav.abrir(Rota.TreinoDetalhe(ts[0].id))
                    else -> diaEscolhido = ts
                }
            })
        }
        item(key = "semanas") { CartaoSemanas(p) }
        item(key = "musculos") { CartaoMusculos(p) }
        item(key = "porex-titulo") {
            TituloSecao("Por exercício", acao = { BotaoTexto("Todos", onClick = { args.nav.abrir(Rota.Exercicios) }) })
        }
        item(key = "porex") {
            if (p.topExercicios.isEmpty()) {
                EstadoVazio("Termina o primeiro treino para veres aqui a tua evolução.")
            } else {
                ListaCartao {
                    p.topExercicios.forEachIndexed { i, l ->
                        if (i > 0) Divisoria()
                        LinhaLista(
                            titulo = l.nome,
                            meta = l.sub,
                            umaLinha = true,
                            onClick = { args.nav.abrir(Rota.ExercicioDetalhe(l.exId)) },
                            inicio = { Bolinha(l.sigla) },
                        )
                    }
                }
            }
        }
    }

    val ts = diaEscolhido
    val p = prog
    if (ts != null && p != null) {
        MenuOpcoes(
            titulo = "Treinos deste dia",
            opcoes = ts.map { t -> Opcao(p.textoOpcaoDia(t)) { args.nav.abrir(Rota.TreinoDetalhe(t.id)) } },
            onFechar = { diaEscolhido = null },
        )
    }
}

/** Título de cartão (h3 Chakra 18 maiúsculas). */
@Composable
internal fun TituloCartao(texto: String, modifier: Modifier = Modifier) {
    Text(
        maiusculas(texto),
        style = Bigorna.tipo.titleLarge,
        color = Bigorna.cores.ink,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
private fun CartaoSemana(s: ResumoSemana) {
    val c = Bigorna.cores
    Cartao(Modifier.padding(bottom = 16.dp)) {
        TituloCartao("Esta semana")
        Text(s.desde, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
        s.mosaicos.chunked(2).forEachIndexed { k, par ->
            if (k > 0) Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                par.forEach { m ->
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                        Text(m.valor, style = Bigorna.tipo.headlineMedium, color = c.ink, maxLines = 1)
                        Text(m.rotulo, style = Bigorna.tipo.bodySmall, color = c.sub, modifier = Modifier.padding(top = 2.dp))
                        Text(
                            m.comparacao,
                            style = Bigorna.tipo.bodySmall.copy(fontWeight = if (m.sobe) FontWeight.SemiBold else FontWeight.Normal),
                            color = if (m.sobe) c.acc else c.sub,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                if (par.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Divisoria(Modifier.padding(top = 16.dp, bottom = 12.dp))
        if (s.musculos.isEmpty()) {
            Text(ResumoSemana.SEM_TREINOS, style = Bigorna.tipo.bodyMedium, color = c.sub)
        } else {
            val texto = remember(s.musculos, c) {
                buildAnnotatedString {
                    append(ResumoSemana.PREFIXO_MUSCULOS)
                    s.musculos.forEachIndexed { i, (g, n) ->
                        if (i > 0) append(" · ")
                        append("$g ")
                        withStyle(SpanStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = c.ink)) {
                            append(n.toString())
                        }
                    }
                }
            }
            Text(texto, style = Bigorna.tipo.bodyMedium, color = c.sub)
        }
    }
}

@Composable
private fun CartaoCalendario(p: Progresso, onDia: (DiaCalendario) -> Unit) {
    val c = Bigorna.cores
    val desloc = MemoriaProgresso.deslocCalendario.coerceAtMost(0)
    val mes: MesCalendario = remember(p, desloc) { p.calendario(desloc) }
    Cartao(Modifier.padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BotaoIcone(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Mês anterior",
                onClick = { MemoriaProgresso.deslocCalendario = desloc - 1 },
            )
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(maiusculas(mes.titulo), style = Bigorna.tipo.titleLarge, color = c.ink, modifier = Modifier.semantics { heading() })
                Text(mes.totalTexto, style = Bigorna.tipo.bodySmall, color = c.sub)
            }
            BotaoIcone(
                Icons.AutoMirrored.Filled.KeyboardArrowRight, "Mês seguinte",
                onClick = { MemoriaProgresso.deslocCalendario = (desloc + 1).coerceAtMost(0) },
                ativo = mes.podeAvancar,
            )
        }
        Column(Modifier.padding(top = 12.dp).semDeslizarSecoes()) {
            Row(Modifier.fillMaxWidth()) {
                MesCalendario.DIAS_SEMANA.forEach { l ->
                    Text(
                        l, style = Bigorna.letra.monoCabecalho, color = c.sub, textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).padding(bottom = 6.dp),
                    )
                }
            }
            val celulas: List<DiaCalendario?> = List(mes.vazios) { null } + mes.dias
            celulas.chunked(7).forEach { semana ->
                Row(Modifier.fillMaxWidth()) {
                    for (k in 0 until 7) {
                        Box(Modifier.weight(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                            val dia = semana.getOrNull(k)
                            if (dia != null) DiaCal(dia, onClick = { onDia(dia) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiaCal(dia: DiaCalendario, onClick: () -> Unit) {
    val c = Bigorna.cores
    val treinou = dia.treinos > 0
    var m = Modifier
        .sizeIn(maxWidth = 44.dp, maxHeight = 44.dp)
        .fillMaxWidth()
        .aspectRatio(1f)
        .clip(Circulo)
    if (treinou) m = m.background(c.acc, Circulo)
    if (dia.hoje) m = m.border(2.dp, c.ink, Circulo)
    m = if (treinou) {
        m.clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = dia.descricao }
    } else {
        m.semantics { contentDescription = dia.dia.toString() }
    }
    Box(m, contentAlignment = Alignment.Center) {
        Text(
            dia.dia.toString(),
            style = Bigorna.letra.monoMeta.copy(fontWeight = if (treinou) FontWeight.SemiBold else FontWeight.Normal),
            color = if (treinou) c.accInk else c.sub,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun CartaoSemanas(p: Progresso) {
    val metrica = MemoriaProgresso.metricaSemanas
    val barras = remember(p, metrica) {
        p.barras(metrica).mapIndexed { i, b ->
            BarraGrafico(b.valor.toFloat(), b.texto, b.rotulo, destaque = i == p.semanas.lastIndex)
        }
    }
    Cartao(Modifier.padding(bottom = 16.dp)) {
        TituloCartao("Últimas 12 semanas")
        Segmentos(
            opcoes = MetricaSemanas.entries.map { it.rotulo },
            selecionado = metrica.ordinal,
            onEscolher = { MemoriaProgresso.metricaSemanas = MetricaSemanas.entries[it] },
            modifier = Modifier.padding(top = 16.dp, bottom = 20.dp),
        )
        GraficoBarras(
            barras,
            modifier = Modifier.semDeslizarSecoes(),
            descricao = "Últimas 12 semanas: " + barras.joinToString(", ") { "${it.rotuloBaixo} ${it.rotuloCima.ifEmpty { "0" }}" },
        )
    }
}

@Composable
private fun CartaoMusculos(p: Progresso) {
    val c = Bigorna.cores
    Cartao(Modifier.padding(bottom = 16.dp)) {
        TituloCartao("Séries por músculo, últimos 30 dias", Modifier.padding(bottom = 12.dp))
        if (p.musculos30.isEmpty()) {
            Text("Sem treinos nos últimos 30 dias.", style = Bigorna.tipo.bodyMedium, color = c.sub)
        } else {
            p.musculos30.forEach { l ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) {
                        contentDescription = "${l.grupo}: ${l.series} séries"
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(l.grupo, style = Bigorna.tipo.bodyLarge, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.42f))
                    BarraProporcao(l.fracao, Modifier.weight(0.46f))
                    Text(
                        l.series.toString(), style = Bigorna.letra.monoMeta, color = c.sub, textAlign = TextAlign.End,
                        modifier = Modifier.width(40.dp),
                    )
                }
            }
        }
    }
}
