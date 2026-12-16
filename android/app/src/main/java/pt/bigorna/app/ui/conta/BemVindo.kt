package pt.bigorna.app.ui.conta

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.bigorna.app.ui.comp.AspetoNumero
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.CampoNumero
import pt.bigorna.app.ui.comp.Cartao
import pt.bigorna.app.ui.comp.Rotulo
import pt.bigorna.app.ui.definicoes.EstadoFormPerfil
import pt.bigorna.app.ui.definicoes.FormPerfil
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.progresso.TituloCartao
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.estatisticas.CampoMed
import pt.bigorna.core.estatisticas.Medidas
import pt.bigorna.core.util.Ids

/** Ecrã Bem-vindo, logo depois de criar a conta (spec 03 §11.4). */
@Composable
fun EcraBemVindo(args: ArgsEcra) {
    val vm = args.vm
    val c = Bigorna.cores
    val sessao by vm.sessao.collectAsStateWithLifecycle()
    val estado by vm.estado.collectAsStateWithLifecycle()
    val conta = (sessao as? Sessao.Ativa)?.conta ?: return
    val form = remember(conta.uid) { EstadoFormPerfil(conta.perfil) }
    val textos = remember { mutableStateMapOf<CampoMed, String>() }
    // Decide uma vez se pede as medidas iniciais (não as esconde a meio se chegar um registo).
    val pedirMedidas = remember(estado.carregado) { estado.medidas.isEmpty() }
    var aGravar by remember { mutableStateOf(false) }
    val nome = conta.perfil.nome?.takeIf { it.isNotBlank() } ?: conta.nome

    fun sair() = args.nav.voltarOu(Rota.Rotinas)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(args.padding),
    ) {
        Cabecalho(
            titulo = "Olá, $nome!",
            grande = false,
            subtitulo = "Conta-nos um pouco sobre ti. É tudo opcional e podes mudar mais tarde em Definições → Perfil.",
        )
        Cartao(Modifier.padding(bottom = 16.dp)) {
            TituloCartao("Sobre ti")
            FormPerfil(form)
        }
        if (pedirMedidas) {
            Cartao(Modifier.padding(bottom = 16.dp)) {
                TituloCartao("Medidas iniciais")
                Text(
                    "Ficam como o primeiro registo em Medidas, para veres a evolução. O peso entra no volume dos exercícios de peso corporal.",
                    style = Bigorna.tipo.bodyMedium,
                    color = c.sub,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Medidas.CAMPOS_MED.chunked(2).forEach { par ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        par.forEach { k ->
                            Column(Modifier.weight(1f)) {
                                Rotulo(k.rotuloForm)
                                CampoNumero(
                                    valor = textos[k].orEmpty(),
                                    onValor = { textos[k] = it },
                                    aspeto = AspetoNumero.Formulario,
                                    descricao = k.rotuloForm,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotaoTexto("Saltar", onClick = { sair() })
            BotaoPrimario(
                "Guardar e começar",
                ativo = !aGravar,
                altura = 48.dp,
                onClick = {
                    val p = form.perfil().getOrElse {
                        vm.aviso(it.message.orEmpty())
                        return@BotaoPrimario
                    }
                    aGravar = true
                    vm.lancar({ gravarPerfil(p) }) { r ->
                        aGravar = false
                        r.onSuccess {
                            if (pedirMedidas) {
                                Medidas.criar(
                                    id = null,
                                    data = null,
                                    notas = "Medidas iniciais",
                                    textos = textos.toMap(),
                                    agora = System.currentTimeMillis(),
                                    novoId = Ids::novo,
                                )?.let(vm::gravarMedida)
                            }
                            vm.aviso("Perfil guardado")
                            sair()
                        }.onFailure { vm.aviso(it.message ?: "Não foi possível guardar") }
                    }
                },
            )
        }
    }
}
