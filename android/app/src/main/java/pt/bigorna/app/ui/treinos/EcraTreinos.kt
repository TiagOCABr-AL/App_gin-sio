package pt.bigorna.app.ui.treinos

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.bigorna.app.ui.comp.ACarregar
import pt.bigorna.app.ui.comp.BotaoSecundario
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.Cartao
import pt.bigorna.app.ui.comp.Divisoria
import pt.bigorna.app.ui.comp.EtiquetaPR
import pt.bigorna.app.ui.comp.EstadoVazio
import pt.bigorna.app.ui.comp.Segmentos
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.nav.Separador
import pt.bigorna.app.ui.nav.semDeslizarSecoes
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.maiusculas
import pt.bigorna.core.dados.Partilhados
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.regras.Analise
import pt.bigorna.core.regras.CartaoFeed
import pt.bigorna.core.regras.Feed
import pt.bigorna.core.regras.Quem

/** O filtro escolhido num texto (para sobreviver a rotações): "" todos, "eu", ou o id da pessoa. */
private fun quemDe(codigo: String): Quem = when (codigo) {
    "" -> Quem.Todos
    "eu" -> Quem.Eu
    else -> codigo.toLongOrNull()?.let { Quem.Outro(it) } ?: Quem.Todos
}

/** Os cartões a mostrar e se há mais para trás. */
private class Pagina(val cartoes: List<CartaoFeed>, val mais: Boolean)

private fun pagina(a: Analise, p: Partilhados, quem: Quem, ver: Int, meuNome: String): Pagina {
    val agora = System.currentTimeMillis()
    val itens = Feed.juntar(a.treinos, p, quem)
    val cartoes = itens.take(ver).map { i ->
        val dele = i.pessoa
        Feed.cartao(i, if (dele == null) meuNome else p.nomeDe(dele), if (dele == null) a else p.analises[dele] ?: a, agora)
    }
    return Pagina(cartoes, Feed.haMais(itens.size, ver, p, quem))
}

/**
 * Menu Treinos: os treinos terminados de todas as contas que os partilham, do mais recente para o mais antigo.
 * Os da própria pessoa vêm do telemóvel; os das outras, do servidor (a última leitura fica guardada para se ver sem
 * rede). Lê-se de novo sempre que se chega a este separador ou se volta à app.
 */
@Composable
fun EcraTreinos(args: ArgsEcra) {
    val vm = args.vm
    val d by vm.derivados.collectAsStateWithLifecycle()
    val p by vm.contentor.partilhados.partilhados.collectAsStateWithLifecycle()
    val sessao by vm.sessao.collectAsStateWithLifecycle()
    val conta = (sessao as? Sessao.Ativa)?.conta
    val meuNome = conta?.perfil?.nome?.takeIf { it.isNotBlank() } ?: conta?.nome ?: "Eu"
    val escopo = rememberCoroutineScope()
    var filtro by rememberSaveable { mutableStateOf("") }
    var ver by rememberSaveable { mutableIntStateOf(Feed.PAGINA) }
    var aLer by remember { mutableStateOf(false) }
    // Uma pessoa que deixou de partilhar sai do filtro.
    val quem = quemDe(filtro).let { q -> if (q is Quem.Outro && p.pessoas.none { it.id == q.pessoa }) Quem.Todos else q }

    val aVista = vm.nav.secaoPrincipal == Separador.Treinos
    LaunchedEffect(aVista) { if (aVista) vm.contentor.partilhados.atualizar() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (aVista) escopo.launch { vm.contentor.partilhados.atualizar() }
    }

    val dados by produceState<Pagina?>(null, d.analise, p, quem, ver, meuNome) {
        value = withContext(Dispatchers.Default) { pagina(d.analise, p, quem, ver, meuNome) }
    }
    val lista = rememberLazyListState()

    LazyColumn(Modifier.fillMaxSize(), state = lista, contentPadding = args.padding) {
        item("cabecalho") {
            Cabecalho(titulo = "Treinos", subtitulo = Feed.subtitulo(p.pessoas.size), onDefinicoes = { args.nav.abrir(Rota.Definicoes) })
        }
        if (p.pessoas.isNotEmpty()) {
            item("quem") {
                val codigos = listOf("", "eu") + p.pessoas.map { it.id.toString() }
                val atual = when (quem) { Quem.Todos -> ""; Quem.Eu -> "eu"; is Quem.Outro -> quem.pessoa.toString() }
                Segmentos(
                    opcoes = listOf("Todos", "Só os meus") + p.pessoas.map { it.nome },
                    selecionado = codigos.indexOf(atual),
                    onEscolher = { i ->
                        filtro = codigos[i]
                        ver = Feed.PAGINA
                        escopo.launch { lista.scrollToItem(0) }
                    },
                    modifier = Modifier.padding(bottom = 16.dp).semDeslizarSecoes(),
                )
            }
        }
        val pag = dados
        when {
            pag == null || !d.estado.carregado -> item("carregar") { ACarregar() }
            pag.cartoes.isEmpty() && !pag.mais -> item("vazio") {
                EstadoVazio(if (quem is Quem.Outro) "Ainda não há treinos terminados." else "Ainda não há treinos terminados. Começa um em Rotinas.")
            }
            else -> {
                items(pag.cartoes, key = { "${it.pessoa ?: "eu"}/${it.id}" }, contentType = { "cartao" }) { t ->
                    CartaoTreinoFeed(
                        t,
                        onClick = { args.nav.abrir(t.pessoa?.let { Rota.TreinoDeOutro(it, t.id) } ?: Rota.TreinoDetalhe(t.id)) },
                        modifier = Modifier.padding(bottom = 16.dp).animateItem(),
                    )
                }
                if (pag.mais) {
                    item("mais") {
                        BotaoSecundario(
                            if (aLer) "A carregar…" else "Ver mais antigos",
                            onClick = {
                                aLer = true
                                escopo.launch {
                                    // Só se pede ao servidor quando o que já está no telemóvel não chega.
                                    val falta = Feed.juntar(d.analise.treinos, p, quem).size <= ver
                                    val r = if (falta && quem != Quem.Eu) vm.contentor.partilhados.maisAntigos() else Result.success(Unit)
                                    r.onSuccess { ver += Feed.PAGINA }
                                        .onFailure { vm.aviso("Não consegui ver os treinos dos outros: " + (it.message ?: "sem ligação")) }
                                    aLer = false
                                }
                            },
                            larga = true,
                            ativo = !aLer,
                        )
                    }
                }
            }
        }
    }
}

/** Cartão de um treino no menu Treinos (`.feed`): de quem é, quando, números e os primeiros exercícios. */
@Composable
private fun CartaoTreinoFeed(t: CartaoFeed, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Bigorna.cores
    val meu = t.pessoa == null
    Cartao(modifier, onClick = onClick, padding = PaddingValues(16.dp), descricaoClique = "Ver o treino") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier
                    .size(40.dp)
                    .background(if (meu) c.acc else c.sup2, Canto)
                    .border(1.5.dp, if (meu) c.acc else c.neutro, Canto)
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                Text(t.inicial, style = Bigorna.tipo.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.sp), color = if (meu) c.accInk else c.ink)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    buildAnnotatedString {
                        append(t.quem)
                        if (meu) withStyle(SpanStyle(color = c.sub, fontSize = 13.sp, fontWeight = FontWeight.Normal)) { append("  (tu)") }
                    },
                    style = Bigorna.tipo.bodyLarge.copy(fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
                    color = c.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(t.quando, style = Bigorna.tipo.bodySmall, color = c.sub)
            }
            if (t.prs > 0) EtiquetaPR(texto = "${t.prs} PR")
        }
        Text(
            maiusculas(t.nome),
            style = Bigorna.tipo.titleMedium.copy(fontSize = 20.sp, lineHeight = 24.sp),
            color = c.ink,
            modifier = Modifier.padding(top = 14.dp, bottom = 10.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            NumeroFeed(t.duracao, "duração")
            t.volume?.let { NumeroFeed(it, "volume") }
            NumeroFeed(t.series.toString(), if (t.series == 1) "série" else "séries")
        }
        if (t.linhas.isNotEmpty()) {
            Divisoria(Modifier.padding(top = 12.dp, bottom = 7.dp))
            t.linhas.forEach { l ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(l.texto, style = Bigorna.tipo.bodyMedium, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(l.melhor, style = Bigorna.letra.monoMeta.copy(fontWeight = FontWeight.Normal), color = c.sub, maxLines = 1)
                }
            }
            t.resto?.let { Text(it, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 3.dp)) }
        }
    }
}

@Composable
private fun NumeroFeed(valor: String, rotulo: String) {
    Column {
        Text(valor, style = Bigorna.letra.monoBotao, color = Bigorna.cores.ink, maxLines = 1)
        Text(rotulo, style = Bigorna.tipo.bodySmall, color = Bigorna.cores.sub)
    }
}
