package pt.bigorna.app.ui.definicoes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.comp.BotaoBigorna
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoSecundario
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.comp.BotaoVoltar
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.CampoSenha
import pt.bigorna.app.ui.comp.Cartao
import pt.bigorna.app.ui.comp.CartaoNavegacao
import pt.bigorna.app.ui.comp.Dialogo
import pt.bigorna.app.ui.comp.DicaCampo
import pt.bigorna.app.ui.comp.FolhaBigorna
import pt.bigorna.app.ui.comp.RodapeFolha
import pt.bigorna.app.ui.comp.TituloSecao
import pt.bigorna.app.ui.comp.VarianteBotao
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.progresso.TituloCartao
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.estatisticas.Medidas
import pt.bigorna.core.util.Datas
import pt.bigorna.core.util.Num

/** Grava o perfil do formulário (valida a altura) e mostra "Perfil guardado"; [depois] só corre se gravou. */
internal fun gravarPerfil(vm: AppViewModel, f: EstadoFormPerfil, depois: () -> Unit = {}) {
    val p = f.perfil().getOrElse {
        vm.aviso(it.message.orEmpty())
        return
    }
    vm.lancar({ gravarPerfil(p) }) { r ->
        r.onSuccess {
            vm.aviso("Perfil guardado")
            depois()
        }.onFailure { vm.aviso(it.message ?: "Não foi possível guardar") }
    }
}

/** Ecrã Perfil (spec 03 §11.2). */
@Composable
fun EcraPerfil(args: ArgsEcra) {
    val vm = args.vm
    val c = Bigorna.cores
    val sessao by vm.sessao.collectAsStateWithLifecycle()
    val estado by vm.estado.collectAsStateWithLifecycle()
    val conta = (sessao as? Sessao.Ativa)?.conta ?: return
    val form = remember(conta.uid) { EstadoFormPerfil(conta.perfil) }

    var atual by remember { mutableStateOf("") }
    var nova by remember { mutableStateOf("") }
    var repete by remember { mutableStateOf("") }
    var aMudar by remember { mutableStateOf(false) }
    var confirmarSair by remember { mutableStateOf(false) }
    var apagarConta by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(args.padding),
    ) {
        BotaoVoltar(onClick = { args.nav.voltarOu() })
        Cabecalho(
            titulo = "Perfil",
            grande = false,
            subtitulo = "@${conta.nome}" + (if (conta.admin) " · conta principal" else "") +
                (if (conta.criado > 0) " · desde ${Datas.fDataAno(conta.criado)}" else ""),
        )

        Cartao(Modifier.padding(bottom = 16.dp)) {
            TituloCartao("Sobre ti")
            Text("Tudo opcional. Os outros só veem o teu nome, no menu Treinos.", style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 4.dp))
            FormPerfil(form)
            BotaoPrimario("Guardar", onClick = { gravarPerfil(vm, form) }, modifier = Modifier.padding(top = 20.dp))
        }

        val peso = remember(estado.medidas) { Medidas.pesoAtual(estado.medidas) }
        CartaoNavegacao(
            titulo = "Medidas e peso corporal",
            meta = if (peso != null) "Peso atual: ${Num.fmtKg(peso.peso)} kg" else "Ainda sem medidas registadas",
            onClick = { args.nav.abrir(Rota.Medidas) },
            modifier = Modifier.padding(bottom = 16.dp),
        )

        TituloSecao("Conta", divisoria = true)

        Cartao(Modifier.padding(bottom = 16.dp)) {
            TituloCartao("Mudar a palavra-passe")
            val teclado = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next)
            CampoSenha(atual, { atual = it }, rotulo = "Palavra-passe atual", teclado = teclado)
            CampoSenha(nova, { nova = it }, rotulo = "Nova palavra-passe (mínimo 8 caracteres)", teclado = teclado)
            CampoSenha(repete, { repete = it }, rotulo = "Repete a nova palavra-passe")
            BotaoSecundario(
                "Mudar palavra-passe",
                ativo = !aMudar,
                onClick = {
                    when {
                        atual.isEmpty() || nova.isEmpty() -> vm.aviso("Preenche a palavra-passe atual e a nova")
                        nova.length < 8 -> vm.aviso("A nova palavra-passe tem de ter pelo menos 8 caracteres")
                        nova != repete -> vm.aviso("As duas palavras-passe novas não são iguais")
                        else -> {
                            aMudar = true
                            vm.lancar({ mudarSenha(atual, nova) }) { r ->
                                aMudar = false
                                r.onSuccess {
                                    atual = ""; nova = ""; repete = ""
                                    vm.aviso("Palavra-passe mudada. As outras sessões foram terminadas.")
                                }.onFailure { vm.aviso(it.message ?: "Não foi possível mudar a palavra-passe") }
                            }
                        }
                    }
                },
                modifier = Modifier.padding(top = 20.dp),
            )
        }

        Cartao(Modifier.padding(bottom = 16.dp)) {
            TituloCartao("Sessão")
            Text(
                "Se entraste num telemóvel ou computador que não é teu, termina lá a sessão, ou termina-a aqui em todos os outros.",
                style = Bigorna.tipo.bodyLarge,
                color = c.ink,
                modifier = Modifier.padding(top = 8.dp),
            )
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BotaoSecundario("Terminar sessão", onClick = { confirmarSair = true }, larga = true)
                BotaoSecundario(
                    "Terminar nos outros dispositivos",
                    larga = true,
                    onClick = {
                        vm.lancar({ sairOutros() }) { r ->
                            r.onSuccess { n ->
                                vm.aviso(
                                    when (n) {
                                        0 -> "Não havia outras sessões abertas"
                                        1 -> "Terminadas 1 sessão"
                                        else -> "Terminadas $n sessões"
                                    },
                                )
                            }.onFailure { vm.aviso(it.message.orEmpty()) }
                        }
                    },
                )
            }
        }

        if (!conta.admin) {
            Cartao(Modifier.padding(bottom = 16.dp)) {
                TituloCartao("Apagar conta")
                Text(
                    "Apaga a conta e todos os teus treinos, rotinas e medidas. Não dá para desfazer: se quiseres guardar os dados, descarrega primeiro uma cópia em Definições.",
                    style = Bigorna.tipo.bodyLarge,
                    color = c.ink,
                    modifier = Modifier.padding(top = 8.dp),
                )
                BotaoBigorna(
                    "Apagar a minha conta",
                    onClick = { apagarConta = true },
                    variante = VarianteBotao.PerigoContorno,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }

    if (confirmarSair) {
        Dialogo(
            texto = "Terminar a sessão neste dispositivo?",
            confirmar = "Terminar sessão",
            perigo = false,
            onConfirmar = { vm.sair() },
            onFechar = { confirmarSair = false },
        )
    }
    if (apagarConta) DialogoApagarConta(vm, onFechar = { apagarConta = false })
}

/** Diálogo "Apagar a conta" com a palavra-passe. */
@Composable
private fun DialogoApagarConta(vm: AppViewModel, onFechar: () -> Unit) {
    val c = Bigorna.cores
    var senha by remember { mutableStateOf("") }
    var erro by remember { mutableStateOf<String?>(null) }
    var aApagar by remember { mutableStateOf(false) }
    FolhaBigorna(onFechar = onFechar, titulo = "Apagar a conta") {
        Text(
            "Todos os teus treinos, rotinas e medidas vão ser apagados. Escreve a tua palavra-passe para confirmar.",
            style = Bigorna.tipo.bodyLarge,
            color = c.ink,
        )
        CampoSenha(senha, { senha = it; erro = null }, rotulo = "Palavra-passe")
        erro?.let { DicaCampo(it, cor = c.perigo) }
        RodapeFolha {
            BotaoTexto("Cancelar", onClick = { fechar() })
            BotaoBigorna(
                "Apagar tudo",
                variante = VarianteBotao.PerigoContorno,
                ativo = !aApagar && senha.isNotEmpty(),
                onClick = {
                    aApagar = true
                    vm.lancar({ apagarConta(senha) }) { r ->
                        aApagar = false
                        r.onSuccess { onFechar() }.onFailure { erro = it.message ?: "Não foi possível apagar a conta." }
                    }
                },
            )
        }
    }
}
