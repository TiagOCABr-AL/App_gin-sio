package pt.bigorna.app.ui.historico

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.bigorna.app.ui.comp.ACarregar
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.Cartao
import pt.bigorna.app.ui.comp.Divisoria
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.CoresBigorna
import pt.bigorna.app.ui.tema.Cromo
import pt.bigorna.app.ui.tema.PlexMono
import pt.bigorna.app.ui.tema.maiusculas
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.regras.Analise
import pt.bigorna.core.util.Datas
import pt.bigorna.core.util.Num

/**
 * Cartão de um treino (spec 03 §4.1), já com os textos prontos (calculados fora da thread principal).
 * @property duracao, [volume] partes a negrito da meta ([volume] null se 0); [prs] 0 = sem etiqueta.
 * @property linhas `"{nº de séries} × {exercício}"`, uma por exercício.
 */
@Immutable
data class ResumoCartaoTreino(
    val id: String,
    val nome: String,
    val data: String,
    val duracao: String,
    val volume: String?,
    val prs: Int,
    val linhas: List<String>,
) {
    companion object {
        /** Prepara o cartão de [t] com os índices da [analise] (barato; pode correr em qualquer thread). */
        fun de(t: Treino, analise: Analise): ResumoCartaoTreino {
            val est = analise.estat(t)
            return ResumoCartaoTreino(
                id = t.id,
                nome = t.nome,
                data = Datas.fData(t.inicio),
                duracao = Datas.fmtDur((t.fim ?: t.inicio) - t.inicio),
                volume = if (est.volume > 0) "${Num.fmtKg(est.volume)} kg" else null,
                prs = t.prs ?: 0,
                linhas = t.exercicios.map { e -> "${e.series.size} × ${analise.ex(e.exId).nome}" },
            )
        }
    }
}

/** Meta do cartão: `"{data} · **{duração}** · **{kg} kg** · {n} PR"` (negritos em Mono 500 13 ink; PR em dourado). */
fun metaCartaoTreino(r: ResumoCartaoTreino, c: CoresBigorna): AnnotatedString = buildAnnotatedString {
    val negrito = SpanStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = c.ink)
    append(r.data)
    append(" · ")
    withStyle(negrito) { append(r.duracao) }
    if (r.volume != null) {
        append(" · ")
        withStyle(negrito) { append(r.volume) }
    }
    if (r.prs > 0) {
        append(" · ")
        withStyle(
            SpanStyle(
                fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 11.sp,
                color = Cromo.sobreOuro, background = c.ouro,
            ),
        ) { append(" ${r.prs} PR ") }
    }
}

/**
 * Cartão de treino tocável (Histórico e "Último treino" do Treinar): título Chakra maiúsculas, meta e uma linha
 * por exercício.
 */
@Composable
fun CartaoTreino(resumo: ResumoCartaoTreino, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Bigorna.cores
    val meta = remember(resumo, c) { metaCartaoTreino(resumo, c) }
    Cartao(modifier, onClick = onClick, descricaoClique = "Abrir treino") {
        Text(maiusculas(resumo.nome), style = Bigorna.tipo.titleMedium, color = c.ink)
        Text(meta, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 6.dp))
        if (resumo.linhas.isNotEmpty()) {
            Column(Modifier.padding(top = 10.dp)) {
                resumo.linhas.forEach { l ->
                    Text(l, style = Bigorna.tipo.bodyMedium, color = c.sub, maxLines = 1)
                }
            }
        }
    }
}

/** Linhas da lista do histórico: cabeçalho de mês ou cartão. */
@Immutable
private sealed interface LinhaHistorico {
    val chave: String

    data class Mes(override val chave: String, val texto: String) : LinhaHistorico
    data class Cartao(override val chave: String, val resumo: ResumoCartaoTreino) : LinhaHistorico
}

private fun linhasHistorico(treinos: List<Treino>, analise: Analise): List<LinhaHistorico> {
    val out = ArrayList<LinhaHistorico>(treinos.size + 24)
    var i = 0
    while (i < treinos.size) {
        val mes = Datas.fMes(treinos[i].inicio)
        var j = i
        while (j < treinos.size && Datas.fMes(treinos[j].inicio) == mes) j++
        val n = j - i
        out += LinhaHistorico.Mes("m:$mes:$i", "${Datas.capitalizar(mes)} · $n ${if (n == 1) "treino" else "treinos"}")
        for (k in i until j) out += LinhaHistorico.Cartao(treinos[k].id, ResumoCartaoTreino.de(treinos[k], analise))
        i = j
    }
    return out
}

/** Última lista calculada (evita "A carregar…" ao voltar ao separador sem mudanças). */
private object CacheHistorico {
    @Volatile private var ultimo: Pair<Analise, List<LinhaHistorico>>? = null
    fun de(a: Analise): List<LinhaHistorico>? = ultimo?.takeIf { it.first === a }?.second
    fun guardar(a: Analise, l: List<LinhaHistorico>) { ultimo = a to l }
}

/** Ecrã Histórico (spec 03 §4.2): treinos do mais recente para o mais antigo, agrupados por mês. */
@Composable
fun EcraHistorico(args: ArgsEcra) {
    val vm = args.vm
    val d by vm.derivados.collectAsStateWithLifecycle()
    val c = Bigorna.cores
    // A lista (com volumes e textos) é recalculada fora da thread principal só quando muda a análise.
    val linhas by produceState(CacheHistorico.de(d.analise), d.analise) {
        val a = d.analise
        value = CacheHistorico.de(a)
            ?: withContext(Dispatchers.Default) { linhasHistorico(a.treinos, a) }.also { CacheHistorico.guardar(a, it) }
    }
    val lista = rememberLazyListState()
    val n = d.analise.treinos.size

    LazyColumn(Modifier.fillMaxSize(), state = lista, contentPadding = args.padding) {
        item(key = "cabecalho", contentType = "cabecalho") {
            Cabecalho(
                titulo = "Histórico",
                subtitulo = if (n > 0) "$n treinos registados" else null,
                onDefinicoes = { args.nav.abrir(Rota.Definicoes) },
            )
        }
        val l = linhas
        when {
            !d.estado.carregado -> item(key = "carregar") { ACarregar() }
            n == 0 -> item(key = "vazio") {
                val texto = remember(c) {
                    buildAnnotatedString {
                        append("Os teus treinos terminados aparecem aqui. Para trazer o histórico do Hevy, vai a ")
                        withLink(
                            LinkAnnotation.Clickable(
                                tag = "definicoes",
                                styles = TextLinkStyles(SpanStyle(color = c.acc, textDecoration = TextDecoration.Underline)),
                                linkInteractionListener = { args.nav.abrir(Rota.Definicoes) },
                            ),
                        ) { append("Definições") }
                        append(".")
                    }
                }
                Text(texto, style = Bigorna.tipo.bodyLarge, color = c.sub)
            }
            l == null -> item(key = "carregar") { ACarregar() }
            else -> items(l, key = { it.chave }, contentType = { if (it is LinhaHistorico.Mes) "mes" else "cartao" }) { linha ->
                when (linha) {
                    is LinhaHistorico.Mes -> Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp)) {
                        Text(
                            linha.texto,
                            style = Bigorna.letra.monoMeta.copy(fontWeight = FontWeight.Normal),
                            color = c.sub,
                            modifier = Modifier.padding(bottom = 8.dp).semantics { heading() },
                        )
                        Divisoria()
                    }
                    is LinhaHistorico.Cartao -> CartaoTreino(
                        linha.resumo,
                        onClick = { args.nav.abrir(Rota.TreinoDetalhe(linha.resumo.id)) },
                        modifier = Modifier.padding(bottom = 16.dp).animateItem(),
                    )
                }
            }
        }
    }
}
