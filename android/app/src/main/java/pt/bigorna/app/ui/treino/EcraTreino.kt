package pt.bigorna.app.ui.treino

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.Cartao
import pt.bigorna.app.ui.comp.MenuOpcoes
import pt.bigorna.app.ui.comp.Opcao
import pt.bigorna.app.ui.comp.TituloSecao
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.nav.Separador
import pt.bigorna.app.ui.rotinas.CartaoSemRotinas
import pt.bigorna.app.ui.rotinas.LinhaRotina
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.CoresBigorna
import pt.bigorna.app.ui.tema.LetraBigorna
import pt.bigorna.app.ui.tema.maiusculas
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.regras.Analise
import pt.bigorna.core.regras.ModeloTreino
import pt.bigorna.core.regras.Rotinas
import pt.bigorna.core.util.Datas
import pt.bigorna.core.util.Num

/**
 * Separador "Treino": o ecrã Treinar (sem treino em curso, spec 03 §2) ou o treino em curso / edição de um treino
 * passado (spec 02 §5).
 */
@Composable
fun EcraTreino(args: ArgsEcra) {
    val tvm = remember(args.vm) { TreinoViewModel.de(args.vm) }
    if (tvm.atual != null) TreinoAoVivo(args, tvm) else Treinar(args)
}

/** Ecrã Treinar: data, "Começar treino vazio", as minhas rotinas, último treino. */
@Composable
private fun Treinar(args: ArgsEcra) {
    val vm = args.vm
    val d by vm.derivados.collectAsStateWithLifecycle()
    val comecar = rememberComecarTreino(vm)
    val rotinas = remember(d.estado.rotinas) { Rotinas.ordenar(d.estado.rotinas) }
    val metas = remember(d.estado.rotinas, d.catalogo) { rotinas.associate { it.id to Rotinas.meta(it, d.catalogo) } }
    val subtitulo = remember(d.estado.treinos) {
        val agora = System.currentTimeMillis()
        val desde = Datas.semana(agora)
        val n = d.estado.treinos.count { it.inicio >= desde }
        Datas.fHoje(agora) + " · " + if (n == 1) "1 treino esta semana" else "$n treinos esta semana"
    }
    val ultimo = d.estado.treinos.firstOrNull()
    var menu by remember { mutableStateOf<Rotina?>(null) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = args.padding) {
        item("cabecalho") {
            Cabecalho("Treinar", subtitulo = subtitulo, onDefinicoes = { args.nav.abrir(Rota.Definicoes) })
        }
        item("vazio") {
            BotaoPrimario("Começar treino vazio", { comecar(null) }, larga = true, altura = 56.dp)
        }
        item("rotinas") {
            TituloSecao("As minhas rotinas", divisoria = true, acao = {
                BotaoTexto("Gerir", { args.nav.irPara(Separador.Rotinas) })
            })
        }
        if (rotinas.isEmpty()) {
            if (d.estado.carregado) item("semRotinas") { CartaoSemRotinas(vm) }
        } else {
            itemsIndexed(rotinas, key = { _, r -> "r-" + r.id }, contentType = { _, _ -> "rotina" }) { k, r ->
                LinhaRotina(
                    nome = r.nome,
                    meta = metas[r.id].orEmpty(),
                    primeira = k == 0,
                    onMais = { menu = r },
                    onComecar = { comecar(ModeloTreino.deRotina(r)) },
                )
            }
        }
        if (ultimo != null) {
            item("ultimoTitulo") {
                TituloSecao("Último treino", divisoria = true, acao = {
                    BotaoTexto("Ver todos", { args.nav.irPara(Separador.Historico) })
                })
            }
            item("ultimo") {
                CartaoTreino(ultimo, d.analise, onClick = { args.nav.abrir(Rota.TreinoDetalhe(ultimo.id)) })
            }
        }
    }

    menu?.let { r ->
        MenuOpcoes(
            titulo = r.nome,
            opcoes = buildList {
                add(Opcao("Editar") { args.nav.abrir(Rota.RotinaEditor(r.id)) })
                if (rotinas.size >= 2) add(Opcao("Mudar a ordem") { args.nav.irPara(Separador.Rotinas) })
            },
            onFechar = { menu = null },
        )
    }
}

/**
 * Cartão de um treino (spec 03 §4.1): título em maiúsculas, meta `{fData} · **{duração}** · **{volume} kg** · {n} PR`
 * e uma linha por exercício `{nº de séries} × {nome}`.
 */
@Composable
internal fun CartaoTreino(t: Treino, analise: Analise, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Bigorna.cores
    val l = Bigorna.letra
    val meta = remember(t, analise, c) { metaTreino(t, analise, c, l) }
    val linhas = remember(t, analise) { t.exercicios.map { "${it.series.size} × ${analise.ex(it.exId).nome}" } }
    Cartao(modifier, onClick = onClick, descricaoClique = "Ver o treino") {
        Text(maiusculas(t.nome.ifBlank { "Treino" }), style = Bigorna.tipo.titleMedium, color = c.ink)
        Text(meta, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 6.dp))
        if (linhas.isNotEmpty()) {
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                linhas.forEach { Text(it, style = Bigorna.tipo.bodyMedium, color = c.sub) }
            }
        }
    }
}

private fun metaTreino(t: Treino, analise: Analise, c: CoresBigorna, l: LetraBigorna): AnnotatedString {
    val forte = SpanStyle(fontFamily = l.monoMeta.fontFamily, fontWeight = l.monoMeta.fontWeight, fontSize = l.monoMeta.fontSize, color = c.ink)
    val v = analise.volume(t)
    val prs = t.prs ?: 0
    return buildAnnotatedString {
        append(Datas.fData(t.inicio))
        append(" · ")
        withStyle(forte) { append(Datas.fmtDur((t.fim ?: t.inicio) - t.inicio)) }
        if (v > 0) {
            append(" · ")
            withStyle(forte) { append("${Num.fmtKg(v)} kg") }
        }
        if (prs > 0) {
            append(" · ")
            withStyle(SpanStyle(color = c.acc, fontWeight = FontWeight.SemiBold)) { append("$prs PR") }
        }
    }
}
