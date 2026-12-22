package pt.bigorna.app.ui.rotinas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.comp.ACarregar
import pt.bigorna.app.ui.comp.AspetoNumero
import pt.bigorna.app.ui.comp.BotaoIcone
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
import pt.bigorna.app.ui.comp.Rotulo
import pt.bigorna.app.ui.comp.Seletor
import pt.bigorna.app.ui.comp.TituloSecao
import pt.bigorna.app.ui.comp.letraSuperset
import pt.bigorna.app.ui.exercicios.SeletorExercicios
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.core.biblioteca.TiposEx
import pt.bigorna.core.dados.JsonBigorna
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.regras.Rotinas
import pt.bigorna.core.regras.Supersets
import pt.bigorna.core.util.Constantes
import pt.bigorna.core.util.Num

/** Guarda o rascunho da rotina como JSON (sobrevive à navegação e à morte do processo). */
private val GuardarRotina: Saver<Rotina, String> = Saver(
    save = { JsonBigorna.encodeToString(Rotina.serializer(), it) },
    restore = { JsonBigorna.decodeFromString(Rotina.serializer(), it) },
)

/** Cópias acabadas de gravar por "Duplicar rotina" (o editor da cópia abre antes de o estado as trazer). */
private val copiasRecentes = java.util.concurrent.ConcurrentHashMap<String, Rotina>()

/**
 * Editor de rotina (spec 02 §6.4): "Nova rotina" / "Editar rotina", "Cancelar" / "Guardar", Nome, Notas, exercícios
 * (superset, ↑ ↓ ×, Séries, Reps/Segundos, kg/+kg, Descanso), "Adicionar exercícios" e, para rotinas existentes,
 * "Duplicar rotina" e "Apagar rotina". O rascunho só é gravado em "Guardar" (sair descarta).
 *
 * @param id rotina a editar, ou null para uma rotina nova.
 */
@Composable
fun EditorRotina(args: ArgsEcra, id: String?) {
    val vm = args.vm
    val d by vm.derivados.collectAsStateWithLifecycle()
    if (!d.estado.carregado) {
        ACarregar(Modifier.padding(args.padding))
        return
    }
    // Os derivados são calculados fora da thread principal e podem ainda não ter uma rotina acabada de gravar
    // ("Guardar como rotina", "Duplicar rotina"): procurar também no estado bruto do repositório.
    val original = remember(id) {
        id?.let { i ->
            d.estado.rotinas.firstOrNull { it.id == i }
                ?: vm.estado.value.rotinas.firstOrNull { it.id == i }
                ?: copiasRecentes[i]
        }
    }
    if (id != null && original == null) {
        Column(Modifier.fillMaxSize().padding(args.padding)) {
            BotaoVoltar(onClick = { args.nav.voltarOu() })
            EstadoVazio("Rotina não encontrada.")
        }
        return
    }
    Editor(args, vm, original)
}

@Composable
private fun Editor(args: ArgsEcra, vm: AppViewModel, original: Rotina?) {
    val d by vm.derivados.collectAsStateWithLifecycle()
    val catalogo = d.catalogo
    var r by rememberSaveable(original?.id, stateSaver = GuardarRotina) {
        mutableStateOf(original ?: Rotinas.nova(d.estado.rotinas))
    }
    // Textos dos campos numéricos (só valem enquanto coincidem com o valor guardado no rascunho).
    val textos = remember { mutableStateMapOf<String, String>() }
    var seletor by remember { mutableStateOf(false) }
    var apagar by remember { mutableStateOf(false) }
    val letras = remember(r.exercicios) { Supersets.letras(r.exercicios) }
    val c = Bigorna.cores

    fun guardar() {
        val g = Rotinas.paraGuardar(r)
        if (g == null) {
            vm.aviso(Rotinas.SEM_NOME)
            return
        }
        vm.gravarRotina(g)
        vm.aviso(Rotinas.GUARDADA)
        args.nav.voltarOu()
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = args.padding) {
        item("cabecalho") {
            Cabecalho(
                titulo = if (original == null) "Nova rotina" else "Editar rotina",
                grande = false,
                acoes = {
                    BotaoTexto("Cancelar", { args.nav.voltarOu() })
                    BotaoPrimario("Guardar", { guardar() })
                },
            )
        }
        item("campos") {
            Column {
                CampoTexto(
                    valor = r.nome,
                    onValor = { r = r.copy(nome = it) },
                    rotulo = "Nome",
                    placeholder = "Ex.: Pernas e glúteos",
                    maximo = Constantes.MAX_NOME_ROTINA,
                    teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                )
                CampoTexto(
                    valor = r.notas,
                    onValor = { r = r.copy(notas = it) },
                    rotulo = "Notas",
                    placeholder = "Opcional",
                    linhas = 2,
                    maximo = Constantes.MAX_TEXTO * 5,
                    teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
        }
        item("exTitulo") { TituloSecao("Exercícios") }
        if (r.exercicios.isEmpty()) {
            item("semEx") { Text("Sem exercícios.", style = Bigorna.tipo.bodyLarge, color = c.sub) }
        }
        itemsIndexed(r.exercicios, key = { i, e -> "$i-${e.exId}" }, contentType = { _, _ -> "ex" }) { i, e ->
            val x = catalogo.ex(e.exId)
            val letra = e.ss?.takeIf { it.isNotEmpty() }?.let { letras[it] }
            val ss = letra?.let { it - 'A' }
            val ultimo = i == r.exercicios.lastIndex
            val ligado = Supersets.ligadoAoSeguinte(r.exercicios, i)
            Cartao(
                Modifier.padding(bottom = if (ligado) 4.dp else 12.dp),
                barra = ss?.let { c.superset(it) },
                padding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(top = 4.dp)) {
                        if (ss != null) {
                            Text("Superset ${letraSuperset(ss)}", style = Bigorna.letra.monoEtiqueta, color = c.superset(ss))
                        }
                        Text(x.nome, style = Bigorna.tipo.titleSmall, color = c.ink, modifier = Modifier.padding(top = if (ss != null) 6.dp else 0.dp))
                        Text(x.grupo, style = Bigorna.tipo.bodyMedium, color = c.sub)
                    }
                    BotaoIcone(Icons.Filled.ArrowUpward, "Subir", { r = Rotinas.moverEx(r, i, -1); textos.clear() }, tint = c.ink, tamanhoIcone = 20.dp, ativo = i > 0)
                    BotaoIcone(Icons.Filled.ArrowDownward, "Descer", { r = Rotinas.moverEx(r, i, 1); textos.clear() }, tint = c.ink, tamanhoIcone = 20.dp, ativo = !ultimo)
                    BotaoIcone(Icons.Filled.Close, "Remover", { r = Rotinas.removerEx(r, i); textos.clear() }, tint = c.perigo, tamanhoIcone = 20.dp)
                }
                Row(
                    Modifier.fillMaxWidth().padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(0.8f)) {
                        Rotulo("Séries")
                        val k = "$i|series"
                        val t = textos[k]?.takeIf { Rotinas.lerSeries(it) == e.series } ?: e.series.toString()
                        CampoNumero(
                            valor = t,
                            onValor = { v -> textos[k] = v; r = Rotinas.mudarSeries(r, i, v) },
                            decimal = false,
                            aspeto = AspetoNumero.Formulario,
                            maximo = 2,
                            descricao = "Séries",
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        val rot = TiposEx.rotuloAlvo(x.tipo)
                        Rotulo(rot)
                        CampoTexto(
                            valor = e.reps,
                            onValor = { v -> r = Rotinas.mudarReps(r, i, v) },
                            placeholder = "8-12",
                            maximo = 20,
                            estilo = Bigorna.letra.monoCampo,
                        )
                    }
                    TiposEx.rotuloKgRotina(x.tipo)?.let { rotKg ->
                        Column(Modifier.weight(1f)) {
                            Rotulo(rotKg)
                            val k = "$i|kg"
                            val t = textos[k]?.takeIf { Num.ler(it) == e.kg } ?: e.kg?.let { Num.fmtN(it) }.orEmpty()
                            CampoNumero(
                                valor = t,
                                onValor = { v -> textos[k] = v; r = Rotinas.mudarKg(r, i, v) },
                                aspeto = AspetoNumero.Formulario,
                                descricao = rotKg,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                Seletor(
                    valor = e.descanso,
                    opcoes = Constantes.DESCANSOS.let { if (e.descanso in it) it else (it + e.descanso).sorted() },
                    texto = { Constantes.rotuloDescansoRotina(it) },
                    onEscolher = { s -> r = Rotinas.mudarDescanso(r, i, s) },
                    rotulo = "Descanso",
                    modifier = Modifier.padding(end = 8.dp),
                )
                if (!ultimo) {
                    BotaoTexto(
                        if (ligado) "Separar do seguinte" else "+ Superset com o seguinte",
                        { r = Rotinas.alternarSuperset(r, i) },
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        item("acoes") {
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BotaoPrimario("Adicionar exercícios", { seletor = true }, larga = true)
                if (original != null) {
                    BotaoSecundario("Duplicar rotina", {
                        val copia = Rotinas.duplicar(r, d.estado.rotinas)
                        copiasRecentes[copia.id] = copia
                        vm.gravarRotina(copia)
                        args.nav.substituir(Rota.RotinaEditor(copia.id))
                    }, larga = true)
                    BotaoPerigo("Apagar rotina", { apagar = true }, larga = true, contorno = true)
                }
            }
        }
    }

    if (seletor) {
        SeletorExercicios(
            vm = vm,
            multiplo = true,
            onEscolher = { ids -> r = Rotinas.adicionar(r, ids, catalogo, d.estado.def) },
            onFechar = { seletor = false },
        )
    }
    if (apagar && original != null) {
        Dialogo(
            texto = Rotinas.confirmarApagar(original),
            confirmar = "Apagar",
            perigo = true,
            onConfirmar = {
                vm.apagarRotina(original.id)
                args.nav.voltarOu()
            },
            onFechar = { apagar = false },
        )
    }
}
