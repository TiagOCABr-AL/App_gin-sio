package pt.bigorna.app.ui.historico

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.bigorna.app.ui.Derivados
import pt.bigorna.app.ui.comp.BotaoPerigo
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoSecundario
import pt.bigorna.app.ui.comp.BotaoVoltar
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.Cartao
import pt.bigorna.app.ui.comp.CirculoMini
import pt.bigorna.app.ui.comp.Dialogo
import pt.bigorna.app.ui.comp.Divisoria
import pt.bigorna.app.ui.comp.EstadoVazio
import pt.bigorna.app.ui.comp.EtiquetaPR
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.progresso.LinhaNumeros
import pt.bigorna.app.ui.progresso.Numero
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.maiusculas
import pt.bigorna.app.ui.treino.rememberComecarTreino
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.regras.ModeloTreino
import pt.bigorna.core.regras.Rotinas
import pt.bigorna.core.regras.Supersets
import pt.bigorna.core.regras.TextoSerie
import pt.bigorna.core.util.Datas
import pt.bigorna.core.util.Num

/** Uma série já formatada para a tabela do detalhe. */
@Immutable
private data class LinhaSerieDetalhe(val rotulo: String, val tipo: pt.bigorna.core.modelo.TipoSerie, val texto: String, val extra: String, val recorde: Boolean)

/** Um bloco de exercício do detalhe. */
@Immutable
private data class BlocoDetalhe(
    val exId: String,
    val nome: String,
    val nota: String,
    val superset: Char?,
    val series: List<LinhaSerieDetalhe>,
)

/** Tudo o que o detalhe mostra, calculado uma vez por (treino, análise). */
@Immutable
private data class Detalhe(
    val treino: Treino,
    val subtitulo: String,
    val numeros: List<Numero>,
    val blocos: List<BlocoDetalhe>,
)

private fun detalhe(t: Treino, d: Derivados, corRecordes: androidx.compose.ui.graphics.Color): Detalhe {
    val a = d.analise
    val est = a.estat(t)
    val prs = t.prs ?: 0
    val letras = Supersets.letras(t.exercicios)
    val recordes = a.recordes(t)
    val numeros = buildList {
        add(Numero(Datas.fmtDur((t.fim ?: t.inicio) - t.inicio), "duração"))
        add(Numero(Num.fmtKg(est.volume), "kg de volume"))
        add(Numero(est.series.toString(), "séries"))
        if (prs > 0) add(Numero(prs.toString(), "recordes", corRecordes))
    }
    val blocos = t.exercicios.mapIndexed { i, e: ExTreino ->
        val x = a.ex(e.exId)
        val rotulos = TextoSerie.rotulos(e.series)
        BlocoDetalhe(
            exId = e.exId,
            nome = x.nome,
            nota = e.nota,
            superset = e.ss?.let { letras[it] },
            series = e.series.mapIndexed { j, s ->
                LinhaSerieDetalhe(
                    rotulo = rotulos[j],
                    tipo = s.tipo,
                    texto = TextoSerie.de(x.tipo, s).ifEmpty { "—" },
                    extra = TextoSerie.detalhe(x.tipo, s).removeSuffix(" · "),
                    recorde = recordes[i] == j,
                )
            },
        )
    }
    return Detalhe(t, "${Datas.fDataAno(t.inicio)}, ${Datas.fHora(t.inicio)}", numeros, blocos)
}

/** Detalhe de um treino terminado (spec 03 §4.3). */
@Composable
fun EcraTreinoDetalhe(args: ArgsEcra, id: String) {
    val vm = args.vm
    val d by vm.derivados.collectAsStateWithLifecycle()
    val c = Bigorna.cores
    // Acabado de terminar, o treino pode ainda não estar nos derivados (calculados fora da thread principal).
    val treino = remember(d.estado.treinos, id) {
        d.estado.treinos.firstOrNull { it.id == id } ?: vm.estado.value.treinos.firstOrNull { it.id == id }
    }
    val det = remember(treino, d.analise, c.ouroT) { treino?.let { detalhe(it, d, c.ouroT) } }
    var confirmarApagar by remember { mutableStateOf(false) }
    val comecar = rememberComecarTreino(vm)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = args.padding) {
        item(key = "voltar") { BotaoVoltar(onClick = { irParaHistorico(args.nav) }, texto = "Histórico") }
        if (det == null) {
            item(key = "nada") {
                EstadoVazio(if (d.estado.carregado) "Treino não encontrado." else "A carregar…")
            }
            return@LazyColumn
        }
        val t = det.treino
        item(key = "cabecalho") {
            Cabecalho(titulo = t.nome, grande = false, subtitulo = det.subtitulo)
        }
        item(key = "numeros") {
            LinhaNumeros(det.numeros, estiloValor = Bigorna.tipo.headlineSmall, modifier = Modifier.padding(bottom = 24.dp))
        }
        if (t.notas.isNotBlank()) {
            item(key = "notas") {
                Text(t.notas, style = Bigorna.tipo.bodyLarge, color = c.ink, modifier = Modifier.padding(bottom = 20.dp))
            }
        }
        itemsIndexed(det.blocos, key = { i, _ -> "ex$i" }) { _, b ->
            BlocoExercicio(b, onExercicio = { args.nav.abrir(Rota.ExercicioDetalhe(b.exId)) })
        }
        item(key = "acoes") {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BotaoPrimario(
                    "Repetir este treino",
                    onClick = { comecar(ModeloTreino.repetir(t)) },
                    larga = true,
                    altura = 48.dp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotaoSecundario("Editar", onClick = { editarTreino(vm, t.id) }, modifier = Modifier.weight(1f))
                    BotaoSecundario(
                        "Guardar como rotina",
                        onClick = {
                            val r = Rotinas.deTreino(t, d.estado.rotinas)
                            vm.gravarRotina(r)
                            args.nav.abrir(Rota.RotinaEditor(r.id))
                        },
                        modifier = Modifier.weight(1.6f),
                    )
                }
                BotaoPerigo("Apagar treino", onClick = { confirmarApagar = true }, larga = true)
            }
        }
    }

    if (confirmarApagar && det != null) {
        Dialogo(
            texto = "Apagar este treino do histórico? Não dá para desfazer.",
            confirmar = "Apagar",
            onConfirmar = {
                args.nav.voltarOu()
                vm.apagarTreino(id)
            },
            onFechar = { confirmarApagar = false },
        )
    }
}

@Composable
private fun BlocoExercicio(b: BlocoDetalhe, onExercicio: () -> Unit) {
    val c = Bigorna.cores
    val corSs = b.superset?.let { c.superset(Supersets.indiceCor(it)) }
    Cartao(Modifier.padding(bottom = 16.dp), barra = corSs) {
        if (b.superset != null && corSs != null) {
            Text("Superset ${b.superset}", style = Bigorna.letra.monoEtiqueta, color = corSs, modifier = Modifier.padding(bottom = 8.dp))
        }
        Text(
            maiusculas(b.nome),
            style = Bigorna.tipo.titleLarge,
            color = c.ink,
            modifier = Modifier
                .clickable(role = Role.Button, onClickLabel = "Ver o progresso do exercício", onClick = onExercicio)
                .padding(vertical = 4.dp),
        )
        if (b.nota.isNotBlank()) {
            Text(b.nota, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 4.dp))
        }
        Column(Modifier.padding(top = 12.dp)) {
            b.series.forEachIndexed { j, s ->
                if (j > 0) Divisoria()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Série ${s.rotulo}: ${s.texto}" +
                                (if (s.extra.isNotEmpty()) ", ${s.extra}" else "") + (if (s.recorde) ", recorde" else "")
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(40.dp)) { CirculoMini(s.rotulo, s.tipo) }
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.texto, style = Bigorna.letra.monoMeta, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (s.recorde) EtiquetaPR()
                    }
                    if (s.extra.isNotEmpty()) {
                        Text(s.extra, style = Bigorna.letra.monoAnterior, color = c.sub, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}
