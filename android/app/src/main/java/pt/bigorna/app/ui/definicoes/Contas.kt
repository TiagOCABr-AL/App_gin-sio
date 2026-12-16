package pt.bigorna.app.ui.definicoes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.bigorna.app.ui.comp.BotaoPerigo
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoSecundario
import pt.bigorna.app.ui.comp.BotaoVoltar
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.CaixaOpcao
import pt.bigorna.app.ui.comp.Cartao
import pt.bigorna.app.ui.comp.Dialogo
import pt.bigorna.app.ui.comp.EstadoVazio
import pt.bigorna.app.ui.comp.FolhaBigorna
import pt.bigorna.app.ui.comp.RodapeFolha
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.modelo.ResumoConta
import pt.bigorna.core.util.Datas

/** Ecrã Contas (spec 03 §11.3, só conta principal). */
@Composable
fun EcraContas(args: ArgsEcra) {
    val vm = args.vm
    val c = Bigorna.cores
    val sessao by vm.sessao.collectAsStateWithLifecycle()
    val eu = (sessao as? Sessao.Ativa)?.conta

    var contas by remember { mutableStateOf<List<ResumoConta>?>(null) }
    var abertos by remember { mutableStateOf<Boolean?>(null) }
    var recarregar by remember { mutableIntStateOf(0) }
    var novaSenhaPara by remember { mutableStateOf<ResumoConta?>(null) }
    var senhaTemp by remember { mutableStateOf<Pair<ResumoConta, String>?>(null) }
    var apagarDe by remember { mutableStateOf<ResumoConta?>(null) }

    LaunchedEffect(eu?.admin, recarregar) {
        if (eu?.admin != true) return@LaunchedEffect
        vm.lancar({ listarContas() }) { r -> r.onSuccess { contas = it }.onFailure { vm.aviso(it.message.orEmpty()) } }
        vm.lancar({ estadoRegistos() }) { r -> r.onSuccess { abertos = it.abertos } }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = args.padding) {
        item(key = "voltar") { BotaoVoltar(onClick = { args.nav.voltarOu() }) }
        if (eu?.admin != true) {
            item(key = "sem") { EstadoVazio("Só a conta principal pode gerir contas.") }
            return@LazyColumn
        }
        item(key = "cabecalho") {
            val n = contas?.size
            Cabecalho(
                titulo = "Contas",
                grande = false,
                subtitulo = when (n) {
                    null -> "A carregar…"
                    1 -> "1 conta"
                    else -> "$n contas"
                },
            )
        }
        item(key = "registos") {
            Cartao(Modifier.padding(bottom = 16.dp)) {
                CaixaOpcao(
                    texto = "Permitir criar contas novas",
                    marcada = abertos == true,
                    descricao = "Desliga quando os teus amigos já tiverem conta. Quem já tem conta continua a entrar normalmente.",
                    onMudar = { v ->
                        val antes = abertos
                        abertos = v
                        vm.lancar({ abrirRegistos(v) }) { r ->
                            r.onSuccess { vm.aviso(if (v) "Já se podem criar contas novas" else "Criação de contas novas fechada") }
                                .onFailure { abertos = antes; vm.aviso(it.message.orEmpty()) }
                        }
                    },
                )
            }
        }
        items(contas.orEmpty(), key = { it.uid }) { ct ->
            Cartao(Modifier.padding(bottom = 16.dp).animateItem()) {
                Text(
                    "@${ct.nome}" + if (ct.admin) " · conta principal (tu)" else "",
                    style = Bigorna.tipo.titleSmall,
                    color = c.ink,
                )
                val nt = ct.treinos
                Text(
                    "$nt ${if (nt == 1) "treino" else "treinos"} · criada a ${if (ct.criado > 0) Datas.fDataAno(ct.criado) else "nunca"}" +
                        " · última entrada ${ct.visto?.let { Datas.fDataAno(it) } ?: "nunca"}",
                    style = Bigorna.tipo.bodyMedium,
                    color = c.sub,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (!ct.admin) {
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BotaoSecundario("Nova palavra-passe", onClick = { novaSenhaPara = ct })
                        BotaoPerigo("Apagar", onClick = { apagarDe = ct })
                    }
                }
            }
        }
        item(key = "rodape") {
            val texto = remember {
                buildAnnotatedString {
                    append("Se alguém se esquecer da palavra-passe, carrega em ")
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("Nova palavra-passe") }
                    append(": aparece uma palavra-passe temporária para lhe dares. Depois de entrar, a pessoa muda-a em Definições → Perfil.")
                }
            }
            Text(texto, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 8.dp))
        }
    }

    novaSenhaPara?.let { ct ->
        Dialogo(
            texto = "Criar uma palavra-passe temporária para @${ct.nome}? A atual deixa de funcionar e a pessoa sai de todos os dispositivos.",
            confirmar = "Criar",
            perigo = false,
            onConfirmar = {
                vm.lancar({ senhaTemporaria(ct.uid) }) { r ->
                    r.onSuccess { senhaTemp = ct to it }.onFailure { vm.aviso(it.message.orEmpty()) }
                }
            },
            onFechar = { novaSenhaPara = null },
        )
    }
    senhaTemp?.let { (ct, senha) ->
        FolhaBigorna(onFechar = { senhaTemp = null }, titulo = "Palavra-passe temporária") {
            val texto = remember(ct.nome) {
                buildAnnotatedString {
                    append("Dá esta palavra-passe a ")
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("@${ct.nome}") }
                    append(":")
                }
            }
            Text(texto, style = Bigorna.tipo.bodyLarge, color = c.ink)
            SelectionContainer {
                Text(
                    senha,
                    style = Bigorna.letra.monoRelogio.copy(fontSize = 28.sp),
                    color = c.ink,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                )
            }
            Text(
                "Depois de entrar, a pessoa deve mudá-la em Definições → Perfil. Esta palavra-passe não volta a aparecer.",
                style = Bigorna.tipo.bodyMedium,
                color = c.sub,
            )
            RodapeFolha { BotaoPrimario("Feito", onClick = { fechar() }) }
        }
    }
    apagarDe?.let { ct ->
        Dialogo(
            texto = "Apagar a conta @${ct.nome} e todos os treinos dessa pessoa? Não dá para desfazer.",
            confirmar = "Apagar conta",
            onConfirmar = {
                vm.lancar({ apagarContaDe(ct.uid) }) { r ->
                    r.onSuccess {
                        vm.aviso("Conta apagada")
                        contas = contas?.filter { it.uid != ct.uid }
                        recarregar++
                    }.onFailure { vm.aviso(it.message.orEmpty()) }
                }
            },
            onFechar = { apagarDe = null },
        )
    }
}
