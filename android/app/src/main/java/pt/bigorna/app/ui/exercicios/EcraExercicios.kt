package pt.bigorna.app.ui.exercicios

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.CampoTexto
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.nav.semDeslizarSecoes
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.core.modelo.Exercicio

/**
 * Separador "Exercícios" (spec 03 §6): "{total} exercícios, {n} criados por ti", "Criar exercício", pesquisa sem
 * acentos, filtros "Músculos" / "Equipamento" e a lista por nome (toque → detalhe).
 */
@Composable
fun EcraExercicios(args: ArgsEcra) {
    val vm = args.vm
    val d by vm.derivados.collectAsStateWithLifecycle()
    var pesquisa by rememberSaveable { mutableStateOf("") }
    var grupo by rememberSaveable { mutableStateOf("") }
    var equip by rememberSaveable { mutableStateOf("") }
    var criar by remember { mutableStateOf(false) }
    val catalogo = d.catalogo
    // Ordem por nome: sem treinos, a ordenação por uso de `pesquisar` mantém a ordem alfabética (estável).
    val lista by produceState(initialValue = catalogo.visiveis, catalogo, pesquisa, grupo, equip) {
        value = withContext(Dispatchers.Default) { catalogo.pesquisar(pesquisa, grupo, equip, emptyList()) }
    }
    val proprios = remember(d.estado.exercicios) { d.estado.exercicios.count { !it.apagado } }
    val total = catalogo.visiveis.size

    LazyColumn(Modifier.fillMaxSize(), contentPadding = args.padding) {
        item("cabecalho") {
            Cabecalho(
                titulo = "Exercícios",
                subtitulo = "$total exercícios, $proprios criados por ti",
                onDefinicoes = { args.nav.abrir(Rota.Definicoes) },
                acoes = { BotaoPrimario("Criar exercício", { criar = true }) },
            )
        }
        item("filtros") {
            Column(Modifier.semDeslizarSecoes().padding(bottom = 8.dp)) {
                CampoTexto(
                    valor = pesquisa,
                    onValor = { pesquisa = it },
                    placeholder = "Procurar",
                    maximo = 60,
                    teclado = KeyboardOptions(imeAction = ImeAction.Search),
                )
                FiltrosExercicios(grupo, equip, { grupo = it }, { equip = it }, Modifier.padding(top = 12.dp))
            }
        }
        if (lista.isEmpty()) {
            item("vazio") {
                Text(
                    "Nenhum exercício encontrado",
                    style = Bigorna.tipo.bodyLarge,
                    color = Bigorna.cores.sub,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
        items(lista, key = { it.id }, contentType = { "ex" }) { ex: Exercicio ->
            LinhaExercicio(ex, selecionada = false, numero = null, onClick = { args.nav.abrir(Rota.ExercicioDetalhe(ex.id)) })
        }
    }

    if (criar) {
        FormularioExercicio(vm, existente = null, onFechar = { criar = false })
    }
}
