package pt.bigorna.app.ui.progresso

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch
import pt.bigorna.app.ui.comp.AspetoNumero
import pt.bigorna.app.ui.comp.BotaoPerigo
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoSecundario
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.comp.BotaoVoltar
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.CampoNumero
import pt.bigorna.app.ui.comp.CampoTexto
import pt.bigorna.app.ui.comp.Cartao
import pt.bigorna.app.ui.comp.Dialogo
import pt.bigorna.app.ui.comp.EstadoVazio
import pt.bigorna.app.ui.comp.GraficoLinhas
import pt.bigorna.app.ui.comp.PontoGrafico
import pt.bigorna.app.ui.comp.Rotulo
import pt.bigorna.app.ui.comp.Segmentos
import pt.bigorna.app.ui.comp.TituloSecao
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.semDeslizarSecoes
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.core.estatisticas.CampoMed
import pt.bigorna.core.estatisticas.Grafico
import pt.bigorna.core.estatisticas.Medidas
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.util.Datas
import pt.bigorna.core.util.Ids

/** Pontos do gráfico de um campo das medidas (x em dias; rótulos das pontas como na web). */
internal fun pontosMedida(medidas: List<Medida>, campo: CampoMed): List<PontoGrafico> {
    val serie = Medidas.serie(medidas, campo)
    if (serie.size < 2) return emptyList()
    val longo = serie.last().x - serie.first().x > 300 * 86_400_000L
    return serie.map { PontoGrafico((it.x / 86_400_000.0).toFloat(), it.y.toFloat(), Grafico.rotuloData(it.x, longo)) }
}

/** Ecrã Medidas (spec 03 §7.4): mosaicos, formulário, gráfico e registos. */
@Composable
fun EcraMedidas(args: ArgsEcra) {
    val vm = args.vm
    val estado by vm.estado.collectAsStateWithLifecycle()
    val medidas = estado.medidas
    val c = Bigorna.cores
    val lista = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Formulário
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var dataEpoch by rememberSaveable { mutableStateOf(LocalDate.now().toEpochDay()) }
    var notas by rememberSaveable { mutableStateOf("") }
    val textos = remember { mutableStateMapOf<CampoMed, String>() }
    var apagar by remember { mutableStateOf<Medida?>(null) }

    val usados = remember(medidas) { Medidas.usados(medidas) }
    val mosaicos = remember(medidas) { Medidas.mosaicos(medidas) }
    val ultimos = remember(medidas) { Medidas.ultimos(medidas) }
    val campo = Medidas.metrica(MemoriaProgresso.campoMedidas, usados)
    val pontos = remember(medidas, campo) { pontosMedida(medidas, campo) }
    val registos = remember(medidas) { medidas.asReversed().map { it to Medidas.textoRegisto(it) } }

    fun limpar() {
        editId = null
        dataEpoch = LocalDate.now().toEpochDay()
        notas = ""
        textos.clear()
    }

    fun editar(m: Medida) {
        editId = m.id
        dataEpoch = Instant.ofEpochMilli(m.data).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        notas = m.notas
        textos.clear()
        Medidas.CAMPOS_MED.forEach { k -> k.valor(m)?.let { textos[k] = Medidas.textoCampo(it) } }
        scope.launch { lista.animateScrollToItem(0) }
    }

    fun guardar() {
        val m = Medidas.criar(
            id = editId,
            data = LocalDate.ofEpochDay(dataEpoch),
            notas = notas,
            textos = textos.toMap(),
            agora = System.currentTimeMillis(),
            novoId = Ids::novo,
        )
        if (m == null) {
            vm.aviso("Preenche pelo menos uma medida")
            return
        }
        vm.gravarMedida(m)
        vm.aviso("Medidas guardadas")
        limpar()
    }

    LazyColumn(Modifier.fillMaxSize(), state = lista, contentPadding = args.padding) {
        item(key = "cabecalho") {
            Column {
                BotaoVoltar(onClick = { args.nav.voltarOu() })
                Cabecalho(
                    titulo = "Medidas",
                    grande = false,
                    subtitulo = "O teu peso mais recente entra no volume dos exercícios de peso corporal.",
                )
            }
        }
        if (mosaicos.isNotEmpty()) {
            item(key = "mosaicos") {
                Column(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    mosaicos.chunked(2).forEach { par ->
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            par.forEach { m ->
                                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                                    val tam = Bigorna.tipo.bodyLarge.fontSize
                                    val valor = remember(m, c, tam) {
                                        buildAnnotatedString {
                                            append(m.valor)
                                            withStyle(SpanStyle(fontSize = tam, color = c.sub)) { append(" ${m.unidade}") }
                                        }
                                    }
                                    Text(valor, style = Bigorna.tipo.displaySmall, color = c.ink, maxLines = 1)
                                    Text(m.rotulo, style = Bigorna.tipo.bodySmall, color = c.sub, modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                            if (par.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        item(key = "form") {
            Cartao(Modifier.padding(bottom = 16.dp)) {
                TituloCartao(if (editId == null) "Novo registo" else "Editar registo")
                CampoData(
                    valor = LocalDate.ofEpochDay(dataEpoch),
                    onValor = { dataEpoch = it.toEpochDay() },
                    rotulo = "Data",
                )
                Medidas.CAMPOS_MED.chunked(2).forEach { par ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        par.forEach { k ->
                            Column(Modifier.weight(1f)) {
                                Rotulo(k.rotuloForm)
                                CampoNumero(
                                    valor = textos[k].orEmpty(),
                                    onValor = { textos[k] = it },
                                    placeholder = ultimos[k]?.let { Medidas.textoCampo(it) },
                                    aspeto = AspetoNumero.Formulario,
                                    descricao = k.rotuloForm,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
                CampoTexto(
                    valor = notas,
                    onValor = { notas = it },
                    rotulo = "Notas",
                    placeholder = "Opcional (ex.: em jejum, de manhã)",
                    maximo = 200,
                    teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    if (editId != null) BotaoTexto("Cancelar", onClick = { limpar() })
                    BotaoPrimario("Guardar", onClick = { guardar() })
                }
            }
        }
        if (usados.isNotEmpty()) {
            item(key = "grafico") {
                Cartao(Modifier.padding(bottom = 16.dp)) {
                    Segmentos(
                        opcoes = usados.map { it.rotulo },
                        selecionado = usados.indexOf(campo).coerceAtLeast(0),
                        onEscolher = { MemoriaProgresso.campoMedidas = usados[it] },
                        modifier = Modifier.padding(bottom = 16.dp),
                    )
                    if (pontos.size >= 2) {
                        GraficoLinhas(pontos, unidade = campo.unidade, modifier = Modifier.semDeslizarSecoes())
                    } else {
                        Text("O gráfico aparece a partir do segundo registo.", style = Bigorna.tipo.bodyMedium, color = c.sub)
                    }
                }
            }
        }
        item(key = "registos-titulo") { TituloSecao("Registos") }
        if (registos.isEmpty()) {
            item(key = "vazio") {
                EstadoVazio("Ainda não tens registos. Começa pelo peso: é o que entra no volume dos treinos.")
            }
        }
        items(registos, key = { it.first.id }) { (m, texto) ->
            Cartao(Modifier.padding(bottom = 12.dp).animateItem()) {
                Text(Datas.fDataAno(m.data), style = Bigorna.letra.monoMeta, color = c.ink)
                Text(texto, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 4.dp))
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotaoSecundario("Editar", onClick = { editar(m) })
                    BotaoPerigo("Apagar", onClick = { apagar = m })
                }
            }
        }
    }

    apagar?.let { m ->
        Dialogo(
            texto = "Apagar este registo de medidas?",
            confirmar = "Apagar",
            onConfirmar = {
                vm.apagarMedida(m.id)
                if (editId == m.id) limpar()
            },
            onFechar = { apagar = null },
        )
    }
}
