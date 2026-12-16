package pt.bigorna.app.ui.exercicios

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.bigorna.app.ui.comp.BotaoPerigo
import pt.bigorna.app.ui.comp.BotaoSecundario
import pt.bigorna.app.ui.comp.BotaoVoltar
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.Cartao
import pt.bigorna.app.ui.comp.Dialogo
import pt.bigorna.app.ui.comp.DialogoTexto
import pt.bigorna.app.ui.comp.GraficoLinhas
import pt.bigorna.app.ui.comp.IconesBigorna
import pt.bigorna.app.ui.comp.NotaFixa
import pt.bigorna.app.ui.comp.PontoGrafico
import pt.bigorna.app.ui.comp.Segmentos
import pt.bigorna.app.ui.comp.TituloSecao
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.nav.semDeslizarSecoes
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.core.estatisticas.Grafico
import pt.bigorna.core.estatisticas.MetricaEx
import pt.bigorna.core.estatisticas.MosaicoRecorde
import pt.bigorna.core.estatisticas.ProgressoExercicio
import pt.bigorna.core.util.Constantes
import pt.bigorna.core.util.Num

private const val DIA_MS = 86_400_000.0
private const val LONGO_MS = 300 * 86_400_000L

/**
 * Detalhe / progresso de um exercício (spec 03 §5.8): nome, "{grupo} · {equip} · {tipo}", Editar/Apagar (próprios),
 * nota fixa, recordes, gráfico por métrica e histórico (toque → detalhe do treino).
 */
@Composable
fun EcraExercicioDetalhe(args: ArgsEcra, id: String) {
    val vm = args.vm
    val d by vm.derivados.collectAsStateWithLifecycle()
    val estado = d.estado
    val catalogo = d.catalogo
    val p by produceState<ProgressoExercicio?>(null, id, estado.treinos, estado.exercicios, catalogo) {
        value = withContext(Dispatchers.Default) { ProgressoExercicio(id, estado, catalogo) }
    }
    val ex = p?.exercicio ?: catalogo.ex(id)
    val nota = estado.notasEx[id]?.takeIf { it.isNotBlank() }
    var chave by rememberSaveable { mutableStateOf<String?>(null) }
    var editarNota by remember { mutableStateOf(false) }
    var editar by remember { mutableStateOf(false) }
    var apagar by remember { mutableStateOf(false) }
    val c = Bigorna.cores

    LazyColumn(Modifier.fillMaxSize(), contentPadding = args.padding) {
        item("cabecalho") {
            Column {
                BotaoVoltar(onClick = { args.nav.voltarOu() })
                Cabecalho(
                    titulo = ex.nome,
                    grande = false,
                    subtitulo = p?.subtitulo,
                    acoes = if (p?.editavel == true) {
                        {
                            BotaoSecundario("Editar", { editar = true })
                            BotaoPerigo("Apagar", { apagar = true })
                        }
                    } else null,
                )
            }
        }
        item("nota") {
            if (nota != null) {
                NotaFixa(nota, { editarNota = true }, grande = true)
            } else {
                BotaoSecundario("Adicionar nota fixa", { editarNota = true }, icone = IconesBigorna.Piones)
            }
        }
        val prog = p
        if (prog != null) {
            if (!prog.feito) {
                item("nunca") {
                    Text(
                        "Ainda não fizeste este exercício.",
                        style = Bigorna.tipo.bodyLarge,
                        color = c.sub,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            } else {
                item("recordes") { Recordes(prog.recordes, Modifier.padding(top = 16.dp)) }
                item("grafico") {
                    val m = prog.metrica(MetricaEx.entries.firstOrNull { it.chave == chave })
                    CartaoGrafico(prog, m, onMetrica = { chave = it.chave }, modifier = Modifier.padding(top = 16.dp))
                }
                item("historicoTitulo") { TituloSecao("Histórico") }
                items(prog.historico, key = { it.treino.id }, contentType = { "sessao" }) { s ->
                    val texto = remember(s) {
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = c.ink)) { append(s.dataTexto) }
                            append(" · ")
                            append(s.nome)
                        }
                    }
                    Cartao(
                        Modifier.padding(bottom = 12.dp),
                        onClick = { args.nav.abrir(Rota.TreinoDetalhe(s.treino.id)) },
                        descricaoClique = "Ver o treino",
                    ) {
                        Text(texto, style = Bigorna.tipo.bodyMedium, color = c.sub)
                        Text(s.series, style = Bigorna.tipo.bodyMedium, color = c.ink, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }

    if (editarNota) {
        DialogoTexto(
            titulo = "Nota fixa",
            valorInicial = nota.orEmpty(),
            onGuardar = { vm.gravarNotaEx(id, it.ifEmpty { null }) },
            onFechar = { editarNota = false },
            maximo = Constantes.MAX_NOTA_FIXA,
            placeholder = "Ex.: banco na posição 4, pega média, cuidado com o ombro esquerdo",
            multilinha = true,
            descricao = "${ex.nome} · aparece sempre que fizeres este exercício",
            onApagar = if (nota != null) ({ vm.gravarNotaEx(id, null) }) else null,
        )
    }
    if (editar) {
        FormularioExercicio(vm, existente = ex, onFechar = { editar = false })
    }
    if (apagar) {
        Dialogo(
            texto = "Apagar \"${ex.nome}\"? Os treinos antigos continuam a mostrá-lo.",
            confirmar = "Apagar",
            perigo = true,
            onConfirmar = {
                vm.gravarExercicio(ex.copy(apagado = true))
                args.nav.voltarOu()
            },
            onFechar = { apagar = false },
        )
    }
}

/** Grelha de recordes (3 colunas): valor Mono 500 18, rótulo, data. */
@Composable
private fun Recordes(recordes: List<MosaicoRecorde>, modifier: Modifier = Modifier) {
    val c = Bigorna.cores
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (k in 0 until 3) {
            val r = recordes.getOrNull(k)
            if (r == null) {
                Spacer(Modifier.weight(1f))
                continue
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(c.sup, Canto)
                    .border(1.dp, c.linha, Canto)
                    .padding(12.dp),
            ) {
                Text(r.texto, style = Bigorna.letra.monoRecorde, color = c.ink)
                Text(r.rotulo, style = Bigorna.tipo.bodySmall, color = c.ink, modifier = Modifier.padding(top = 6.dp))
                r.dataTexto?.let {
                    Text(it, style = Bigorna.letra.monoAnterior, color = c.sub, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

/** Cartão do gráfico: separadores das métricas e gráfico de linhas (ou a mensagem de menos de 2 pontos). */
@Composable
private fun CartaoGrafico(
    p: ProgressoExercicio,
    m: MetricaEx,
    onMetrica: (MetricaEx) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pontos = remember(p, m) {
        val serie = p.serie(m)
        val longo = serie.size >= 2 && serie.last().x - serie.first().x > LONGO_MS
        serie.map { PontoGrafico((it.x / DIA_MS).toFloat(), it.y.toFloat(), Grafico.rotuloData(it.x, longo)) }
    }
    Cartao(modifier.semDeslizarSecoes()) {
        if (p.metricas.size > 1) {
            Segmentos(
                opcoes = p.metricas.map { it.rotulo },
                selecionado = p.metricas.indexOf(m).coerceAtLeast(0),
                onEscolher = { onMetrica(p.metricas[it]) },
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
        if (pontos.size >= 2) {
            GraficoLinhas(
                pontos = pontos,
                unidade = m.unidade,
                marcarRecorde = true,
                formatar = { Num.fmtN(it.toDouble(), 1) },
            )
        } else {
            Text(
                "O gráfico aparece a partir do segundo treino com este exercício.",
                style = Bigorna.tipo.bodyMedium,
                color = Bigorna.cores.sub,
            )
        }
    }
}
