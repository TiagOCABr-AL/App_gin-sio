package pt.bigorna.app.ui.definicoes

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoSecundario
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.comp.CaixaOpcao
import pt.bigorna.app.ui.comp.Cartao
import pt.bigorna.app.ui.comp.Dialogo
import pt.bigorna.app.ui.comp.FolhaBigorna
import pt.bigorna.app.ui.comp.MenuOpcoes
import pt.bigorna.app.ui.comp.Opcao
import pt.bigorna.app.ui.comp.PontoVivo
import pt.bigorna.app.ui.comp.RodapeFolha
import pt.bigorna.app.ui.comp.TituloSecao
import pt.bigorna.app.ui.progresso.LinhaNumeros
import pt.bigorna.app.ui.progresso.Numero
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.core.dados.Ligacao
import pt.bigorna.core.dados.Pacote
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.io.Copia
import pt.bigorna.core.io.Copias
import pt.bigorna.core.io.Csv
import pt.bigorna.core.io.HevyCsv
import pt.bigorna.core.io.ImportacaoHevy
import pt.bigorna.core.modelo.Treino

// ------------------------------------------------------------------------------------------------
// Ficheiros (Storage Access Framework)
// ------------------------------------------------------------------------------------------------

/** Lê um ficheiro escolhido pelo utilizador (UTF-8), fora da thread principal. */
internal suspend fun lerFicheiro(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val entrada = ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("não foi possível abrir o ficheiro")
    entrada.use { it.readBytes().toString(Charsets.UTF_8) }
}

/** Escreve [texto] (UTF-8) no documento criado pelo utilizador, fora da thread principal. */
internal suspend fun escreverFicheiro(ctx: Context, uri: Uri, texto: String) = withContext(Dispatchers.IO) {
    val saida = ctx.contentResolver.openOutputStream(uri) ?: throw IllegalStateException("não foi possível criar o ficheiro")
    saida.use { it.write(texto.toByteArray(Charsets.UTF_8)) }
}

private const val FICHEIRO_GUARDADO = "Ficheiro guardado"
private fun naoGuardado(e: Throwable) = "Não foi possível guardar o ficheiro: ${e.message.orEmpty()}"

// ------------------------------------------------------------------------------------------------
// Servidor
// ------------------------------------------------------------------------------------------------

/** Secção "Servidor": endereço do servidor de casa, estado da ligação e "Sincronizar agora". */
@Composable
internal fun SecaoServidor(vm: AppViewModel) {
    val c = Bigorna.cores
    val servidor by vm.contas.servidor.collectAsStateWithLifecycle()
    val ligacao by vm.repositorio.ligacao.collectAsStateWithLifecycle()
    TituloSecao("Servidor", divisoria = true)
    Cartao(Modifier.padding(bottom = 16.dp)) {
        Text(servidor.ifEmpty { "Sem endereço" }, style = Bigorna.letra.monoMeta, color = c.ink)
        Row(
            Modifier.padding(top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(8.dp)) {
                PontoVivo(
                    cor = when (ligacao) {
                        Ligacao.LIGADO -> c.ss[3]
                        Ligacao.A_LIGAR -> c.ouroT
                        Ligacao.SEM_LIGACAO -> c.perigo
                    },
                )
            }
            Text(
                when (ligacao) {
                    Ligacao.LIGADO -> "Ligado e sincronizado"
                    Ligacao.A_LIGAR -> "A ligar ao servidor…"
                    Ligacao.SEM_LIGACAO -> "Sem ligação: tudo fica guardado no telemóvel e é enviado quando voltar."
                },
                style = Bigorna.tipo.bodyMedium,
                color = c.sub,
            )
        }
        BotaoSecundario(
            "Sincronizar agora",
            onClick = {
                vm.repositorio.sincronizarAgora()
                vm.aviso("A sincronizar…")
            },
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

// ------------------------------------------------------------------------------------------------
// Cópias, CSV e Hevy
// ------------------------------------------------------------------------------------------------

/** Secções "Cópias de segurança", "Exportar para folha de cálculo" e "Importar do Hevy" (spec 03 §8.3, adaptadas). */
@Composable
internal fun SecoesDados(vm: AppViewModel) {
    val c = Bigorna.cores
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sessao by vm.sessao.collectAsStateWithLifecycle()
    val conta = (sessao as? Sessao.Ativa)?.conta

    var escolherConta by remember { mutableStateOf<Copia?>(null) }
    var repor by remember { mutableStateOf<Pair<Copia, Pacote>?>(null) }
    var hevy by remember { mutableStateOf<ImportacaoHevy?>(null) }
    var ocupado by remember { mutableStateOf(false) }

    fun guardarComo(uri: Uri?, gerar: () -> String) {
        if (uri == null) return
        scope.launch {
            try {
                val texto = withContext(Dispatchers.Default) { gerar() }
                escreverFicheiro(ctx, uri, texto)
                vm.aviso(FICHEIRO_GUARDADO)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                vm.aviso(naoGuardado(e))
            }
        }
    }

    val exportarCopia = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        guardarComo(uri) { Copias.escrever(vm.estado.value, conta?.nome, System.currentTimeMillis()) }
    }
    val exportarTreinos = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        guardarComo(uri) { Csv.treinos(vm.derivados.value.estado.treinos, vm.derivados.value.catalogo) }
    }
    val exportarMedidas = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        guardarComo(uri) { Csv.medidas(vm.estado.value.medidas) }
    }
    val abrirCopia = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val texto = lerFicheiro(ctx, uri)
                val cp = withContext(Dispatchers.Default) { Copias.ler(texto) }
                when {
                    cp.formato == Copias.V2 && cp.contas.size > 1 -> escolherConta = cp
                    cp.contas.isEmpty() -> vm.aviso(Copias.erro(IllegalArgumentException(Copias.SEM_CONTA)))
                    else -> repor = cp to cp.contas.first().pacote
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                vm.aviso(Copias.erro(e))
            }
        }
    }
    val abrirHevy = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            ocupado = true
            try {
                val texto = lerFicheiro(ctx, uri)
                val estado = vm.estado.value
                val imp = withContext(Dispatchers.Default) { HevyCsv.analisar(texto, estado) }
                if (imp.treinos.isEmpty()) vm.aviso(HevyCsv.SEM_TREINOS) else hevy = imp
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                vm.aviso(HevyCsv.erroLeitura(e.message))
            } finally {
                ocupado = false
            }
        }
    }

    TituloSecao("Cópias de segurança", divisoria = true)
    Cartao(Modifier.padding(bottom = 16.dp)) {
        Text(
            "Podes descarregar uma cópia dos teus dados para guardares noutro sítio, ou repor uma cópia.",
            style = Bigorna.tipo.bodyLarge,
            color = c.ink,
        )
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotaoSecundario(
                "Exportar cópia (JSON)",
                onClick = { exportarCopia.launch(Copias.nomeFicheiro(System.currentTimeMillis())) },
                modifier = Modifier.weight(1.3f),
            )
            BotaoSecundario(
                "Repor cópia",
                onClick = { abrirCopia.launch(arrayOf("application/json", "application/octet-stream", "text/*")) },
                modifier = Modifier.weight(1f),
            )
        }
    }

    TituloSecao("Exportar para folha de cálculo", divisoria = true)
    Cartao(Modifier.padding(bottom = 16.dp)) {
        Text(
            "Ficheiros CSV que abrem no Excel ou no Google Sheets. O dos treinos usa as mesmas colunas do Hevy, por isso também serve para levar os dados para outra aplicação.",
            style = Bigorna.tipo.bodyLarge,
            color = c.ink,
        )
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotaoSecundario(
                "Treinos (CSV)",
                onClick = { exportarTreinos.launch(Csv.nomeFicheiro("treinos", System.currentTimeMillis())) },
                modifier = Modifier.weight(1f),
            )
            BotaoSecundario(
                "Medidas (CSV)",
                onClick = { exportarMedidas.launch(Csv.nomeFicheiro("medidas", System.currentTimeMillis())) },
                modifier = Modifier.weight(1f),
            )
        }
    }

    TituloSecao("Importar do Hevy", divisoria = true)
    Cartao(Modifier.padding(bottom = 16.dp)) {
        val texto = remember(c) {
            buildAnnotatedString {
                append("No Hevy: Perfil → Definições → Exportar e importar dados → Exportar treinos. Escolhe aqui o ficheiro ")
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("workouts.csv") }
                append(". Podes importar várias vezes: os treinos repetidos são atualizados, não duplicados.")
            }
        }
        Text(texto, style = Bigorna.tipo.bodyLarge, color = c.ink)
        BotaoPrimario(
            if (ocupado) "A ler…" else "Escolher ficheiro do Hevy",
            onClick = { abrirHevy.launch(arrayOf("text/*", "application/vnd.ms-excel", "application/octet-stream")) },
            ativo = !ocupado,
            larga = true,
            modifier = Modifier.padding(top = 16.dp),
        )
    }

    // --- diálogos ---

    escolherConta?.let { cp ->
        MenuOpcoes(
            titulo = "Repor cópia",
            opcoes = cp.contas.map { ct ->
                Opcao("@" + (ct.nome ?: "?") + if (ct.nome == conta?.nome) " (tu)" else "") { repor = cp to ct.pacote }
            },
            onFechar = { escolherConta = null },
        )
    }
    repor?.let { (cp, pacote) ->
        Dialogo(
            texto = cp.textoConfirmar,
            confirmar = "Repor",
            perigo = false,
            onConfirmar = {
                vm.importar(pacote) { r ->
                    r.onSuccess { vm.aviso(Copias.REPOSTA) }.onFailure { vm.aviso(Copias.erro(it)) }
                }
            },
            onFechar = { repor = null },
        )
    }
    hevy?.let { imp ->
        DialogoHevy(imp, onImportar = { escolhidas ->
            vm.aviso(HevyCsv.A_IMPORTAR)
            // No escopo do ViewModel: a importação continua mesmo que se saia das Definições.
            vm.viewModelScope.launch {
                val estado = vm.estado.value
                val pacote = withContext(Dispatchers.Default) { HevyCsv.pacote(imp, escolhidas, estado) }
                vm.importar(pacote) { r ->
                    r.onSuccess { vm.aviso(HevyCsv.mensagemImportados(pacote.treinos.size, pacote.rotinas.size)) }
                        .onFailure { vm.aviso("Não foi possível guardar: ${it.message.orEmpty()}") }
                }
            }
        }, onFechar = { hevy = null })
    }
}

/** Diálogo "Importar do Hevy" (spec 03 §10.6). */
@Composable
private fun DialogoHevy(imp: ImportacaoHevy, onImportar: (List<Treino>) -> Unit, onFechar: () -> Unit) {
    val c = Bigorna.cores
    val marcadas = remember(imp) { mutableStateListOf<String>().apply { addAll(imp.sugestoes.map { it.id }) } }
    FolhaBigorna(onFechar = onFechar, titulo = "Importar do Hevy") {
        LinhaNumeros(
            imp.mosaicos.map { (v, r) -> Numero(v, r) },
            estiloValor = Bigorna.tipo.headlineMedium,
            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
        )
        Text(imp.textoPeriodo, style = Bigorna.tipo.bodyLarge, color = c.ink)
        Text(imp.textoMeta, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 8.dp))
        if (imp.sugestoes.isNotEmpty()) {
            Text(
                imp.tituloSugestoes,
                style = Bigorna.tipo.labelMedium,
                color = c.sub,
                modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
            )
            Column {
                imp.sugestoes.forEach { t ->
                    CaixaOpcao(
                        texto = "${t.nome} ${imp.metaSugestao(t)}",
                        marcada = t.id in marcadas,
                        onMudar = { if (it) marcadas += t.id else marcadas -= t.id },
                    )
                }
            }
        }
        RodapeFolha {
            BotaoTexto("Cancelar", onClick = { fechar() })
            BotaoPrimario("Importar", onClick = {
                val escolhidas = imp.sugestoes.filter { it.id in marcadas }
                fechar { onImportar(escolhidas) }
            })
        }
    }
}
