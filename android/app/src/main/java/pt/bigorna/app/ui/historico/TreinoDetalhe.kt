package pt.bigorna.app.ui.historico

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.bigorna.app.ui.comp.BotaoPerigo
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoSecundario
import pt.bigorna.app.ui.comp.BotaoVoltar
import pt.bigorna.app.ui.comp.CabecaCaixa
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.CirculoMini
import pt.bigorna.app.ui.comp.Dialogo
import pt.bigorna.app.ui.comp.Divisoria
import pt.bigorna.app.ui.comp.ENTRE_CAIXAS
import pt.bigorna.app.ui.comp.EstadoVazio
import pt.bigorna.app.ui.comp.EtiquetaPR
import pt.bigorna.app.ui.comp.Moldura
import pt.bigorna.app.ui.comp.Parte
import pt.bigorna.app.ui.comp.caixaExercicio
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.progresso.LinhaNumeros
import pt.bigorna.app.ui.progresso.Numero
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.treino.rememberComecarTreino
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.regras.Analise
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
    val grupo: String,
    val nota: String,
    val moldura: Moldura,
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

/**
 * @param quem nome da pessoa, num treino de outra conta: aí os recordes de cada série não se conhecem (falta o histórico
 *   dela) e o volume pode não existir (o peso do corpo não é partilhado).
 */
private fun detalhe(t: Treino, a: Analise, corRecordes: Color, quem: String? = null): Detalhe {
    val est = a.estat(t)
    val prs = t.prs ?: 0
    val letras = Supersets.letras(t.exercicios)
    val recordes = if (quem == null) a.recordes(t) else emptyMap()
    val numeros = buildList {
        add(Numero(Datas.fmtDur((t.fim ?: t.inicio) - t.inicio), "duração"))
        if (quem == null || est.volume > 0) add(Numero(Num.fmtKg(est.volume), "kg de volume"))
        add(Numero(est.series.toString(), "séries"))
        if (prs > 0) add(Numero(prs.toString(), if (prs == 1) "recorde" else "recordes", corRecordes))
    }
    val blocos = t.exercicios.mapIndexed { i, e: ExTreino ->
        val x = a.ex(e.exId)
        val rotulos = TextoSerie.rotulos(e.series)
        BlocoDetalhe(
            exId = e.exId,
            nome = x.nome,
            grupo = x.grupo,
            nota = e.nota,
            moldura = Moldura(
                ss = e.ss?.let { letras[it] }?.let { it - 'A' },
                ligadoAnterior = i > 0 && Supersets.ligadoAoSeguinte(t.exercicios, i - 1),
                ligadoSeguinte = Supersets.ligadoAoSeguinte(t.exercicios, i),
            ),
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
    val quando = "${Datas.fDataAno(t.inicio)}, ${Datas.fHora(t.inicio)}"
    return Detalhe(t, if (quem.isNullOrEmpty()) quando else "$quem · $quando", numeros, blocos)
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
    val det = remember(treino, d.analise, c.ouroT) { treino?.let { detalhe(it, d.analise, c.ouroT) } }
    var confirmarApagar by remember { mutableStateOf(false) }
    val comecar = rememberComecarTreino(vm)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = args.padding) {
        item(key = "voltar") { BotaoVoltar(onClick = { args.nav.voltarOu() }) }
        if (det == null) {
            item(key = "nada") {
                EstadoVazio(if (d.estado.carregado) "Treino não encontrado." else "A carregar…")
            }
            return@LazyColumn
        }
        val t = det.treino
        conteudo(det, onExercicio = { args.nav.abrir(Rota.ExercicioDetalhe(it)) })
        item(key = "acoes") {
            Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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

/** Treino de outra conta, só para ver: sem ligações para o progresso nem ações. */
@Composable
fun EcraTreinoDeOutro(args: ArgsEcra, pessoa: Long, id: String) {
    val partilhados = args.vm.contentor.partilhados
    val p by partilhados.partilhados.collectAsStateWithLifecycle()
    val c = Bigorna.cores
    val det = remember(p, pessoa, id, c.ouroT) {
        val t = p.treinos.firstOrNull { it.pessoa == pessoa && it.treino.id == id }
        val a = p.analises[pessoa]
        if (t == null || a == null) null else detalhe(t.treino, a, c.ouroT, quem = p.nomeDe(pessoa))
    }
    LaunchedEffect(Unit) { if (!p.lido) partilhados.atualizar() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = args.padding) {
        item(key = "voltar") { BotaoVoltar(onClick = { args.nav.voltarOu() }) }
        if (det == null) {
            item(key = "nada") { EstadoVazio(if (p.lido) "Este treino já não está disponível." else "A carregar…") }
        } else {
            conteudo(det, onExercicio = null)
        }
    }
}

/** Cabeçalho, números, notas e exercícios (igual para os treinos da própria pessoa e os dos outros). */
private fun LazyListScope.conteudo(det: Detalhe, onExercicio: ((String) -> Unit)?) {
    val t = det.treino
    item(key = "cabecalho") {
        Cabecalho(titulo = t.nome, grande = false, subtitulo = det.subtitulo)
    }
    item(key = "numeros") {
        LinhaNumeros(det.numeros, estiloValor = Bigorna.tipo.headlineSmall, modifier = Modifier.padding(bottom = 24.dp))
    }
    if (t.notas.isNotBlank()) {
        item(key = "notas") {
            Text(t.notas, style = Bigorna.tipo.bodyLarge, color = Bigorna.cores.ink, modifier = Modifier.padding(bottom = 20.dp))
        }
    }
    itemsIndexed(det.blocos, key = { i, _ -> "ex$i" }) { i, b ->
        BlocoExercicio(i + 1, b, onExercicio?.let { abrir -> { abrir(b.exId) } })
    }
}

@Composable
private fun BlocoExercicio(numero: Int, b: BlocoDetalhe, onExercicio: (() -> Unit)?) {
    val c = Bigorna.cores
    val margem = PaddingValues(start = if (b.moldura.ss != null) 16.dp else 12.dp, end = 12.dp)
    Column(Modifier.padding(bottom = if (b.moldura.ligadoSeguinte) 0.dp else ENTRE_CAIXAS).caixaExercicio(b.moldura, Parte.Toda)) {
        CabecaCaixa(numero, b.nome, b.moldura, meta = b.grupo, onNome = onExercicio, rotuloNome = "Ver o progresso do exercício")
        if (b.nota.isNotBlank()) {
            Text(b.nota, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(margem).padding(top = 12.dp, bottom = 4.dp))
        }
        b.series.forEachIndexed { j, s ->
            if (j > 0) Divisoria()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(margem)
                    .heightIn(min = 44.dp)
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
