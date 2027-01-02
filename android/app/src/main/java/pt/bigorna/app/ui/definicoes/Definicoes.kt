package pt.bigorna.app.ui.definicoes

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.comp.BotaoVoltar
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.CaixaOpcao
import pt.bigorna.app.ui.comp.Cartao
import pt.bigorna.app.ui.comp.CartaoNavegacao
import pt.bigorna.app.ui.comp.Segmentos
import pt.bigorna.app.ui.comp.Seletor
import pt.bigorna.app.ui.nav.ArgsEcra
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.progresso.TituloCartao
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.util.Constantes
import pt.bigorna.core.util.Num

private val TEMAS = listOf("auto" to "Automático", "claro" to "Claro", "escuro" to "Escuro")
private val INCREMENTOS = listOf(0.5, 1.0, 1.25, 2.0, 2.5, 5.0)

/** Ecrã Definições (spec 03 §8.2, com as cópias/servidor adaptados à app nativa). */
@Composable
fun EcraDefinicoes(args: ArgsEcra) {
    val vm = args.vm
    val def by vm.def.collectAsStateWithLifecycle()
    val sessao by vm.sessao.collectAsStateWithLifecycle()
    val analise by vm.analise.collectAsStateWithLifecycle()
    val conta = (sessao as? Sessao.Ativa)?.conta
    val ctx = LocalContext.current

    fun mudar(f: (Definicoes) -> Definicoes) = vm.gravarDefinicoes(f(def))

    // Notificações: estado da permissão / bloqueio, revisto sempre que se volta à app.
    fun notificacoesPermitidas(): Boolean {
        val permissao = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return permissao && NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }
    var permitidas by remember { mutableStateOf(notificacoesPermitidas()) }
    var pedida by remember { mutableStateOf(false) }
    // Android 12+: sem "Alarmes e lembretes" o alarme do fim do descanso é inexato e, com a app em segundo plano
    // (processo congelado), o aviso pode chegar minutos depois.
    val descanso = vm.contentor.descanso
    var alarmeExato by remember { mutableStateOf(descanso.alarmeExato()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        permitidas = notificacoesPermitidas()
        alarmeExato = descanso.alarmeExato()
    }
    val pedirPermissao = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        pedida = true
        permitidas = ok && notificacoesPermitidas()
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(args.padding),
    ) {
        BotaoVoltar(onClick = { args.nav.voltarOu() })
        Cabecalho(titulo = "Definições", grande = false)

        CartaoNavegacao(
            titulo = "Perfil",
            meta = "${conta?.perfil?.nome?.takeIf { it.isNotBlank() } ?: "@" + (conta?.nome ?: "")} · dados pessoais, palavra-passe e sessão",
            onClick = { args.nav.abrir(Rota.Perfil) },
            modifier = Modifier.padding(bottom = 16.dp),
        )
        if (conta?.admin == true) {
            CartaoNavegacao(
                titulo = "Contas",
                meta = "Gerir as contas dos outros e a criação de contas novas",
                onClick = { args.nav.abrir(Rota.Contas) },
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }

        Cartao(Modifier.padding(bottom = 16.dp)) {
            TituloCartao("Cor de destaque")
            AmostrasCor(def.cor, onEscolher = { cor -> mudar { it.copy(cor = cor) } })
        }

        Cartao(Modifier.padding(bottom = 16.dp)) {
            TituloCartao("Tema")
            Segmentos(
                opcoes = TEMAS.map { it.second },
                selecionado = TEMAS.indexOfFirst { it.first == def.tema }.takeIf { it >= 0 } ?: 0,
                onEscolher = { i -> mudar { it.copy(tema = TEMAS[i].first) } },
                modifier = Modifier.padding(top = 16.dp),
            )
        }

        Cartao(Modifier.padding(bottom = 16.dp)) {
            TituloCartao("Treino")
            Seletor(
                valor = def.descanso,
                opcoes = (Constantes.DESCANSOS + def.descanso).distinct().sorted(),
                texto = Constantes::rotuloDescanso,
                onEscolher = { s -> mudar { it.copy(descanso = s) } },
                rotulo = "Descanso por defeito nos exercícios novos",
            )
            Seletor(
                valor = def.incKg,
                opcoes = (INCREMENTOS + def.incKg).distinct().sorted(),
                texto = { "${Num.fmtKg(it)} kg" },
                onEscolher = { v -> mudar { it.copy(incKg = v) } },
                rotulo = "Aumento de peso sugerido",
            )
            Column(Modifier.padding(top = 12.dp)) {
                CaixaOpcao(
                    "Sugerir quando subir o peso ou as repetições",
                    def.sugestoes,
                    { v -> mudar { it.copy(sugestoes = v) } },
                    descricao = "Aparece quando chegas ao topo das repetições da rotina em todas as séries, duas vezes seguidas.",
                )
                CaixaOpcao("Som no fim do descanso", def.som, { v -> mudar { it.copy(som = v) } })
                CaixaOpcao("Vibrar no fim do descanso", def.vibrar, { v -> mudar { it.copy(vibrar = v) } })
                CaixaOpcao(
                    "Notificação com o tempo de descanso",
                    def.notif,
                    { v ->
                        mudar { it.copy(notif = v) }
                        if (v && !permitidas && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !pedida) {
                            pedirPermissao.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    descricao = if (def.notif && !permitidas) {
                        "Bloqueaste as notificações: ativa-as nas definições do Android para a BIGorna."
                    } else {
                        "Mostra a contagem quando sais da aplicação ou bloqueias o ecrã, com +15 s e Saltar."
                    },
                )
                if (def.notif && !permitidas) {
                    BotaoTexto(
                        "Abrir as definições do Android",
                        onClick = {
                            val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            try {
                                ctx.startActivity(i)
                            } catch (_: RuntimeException) {
                                // Sem ecrã de definições de notificações: nada a fazer.
                            }
                        },
                        modifier = Modifier.padding(start = 20.dp),
                    )
                }
                if ((def.som || def.vibrar || def.notif) && !alarmeExato) {
                    descanso.intentAlarmeExato()?.let { i ->
                        Text(
                            "Para o fim do descanso avisar a horas com a aplicação fechada, permite “Alarmes e lembretes”.",
                            style = Bigorna.tipo.bodyMedium,
                            color = Bigorna.cores.sub,
                            modifier = Modifier.padding(start = 20.dp, top = 4.dp),
                        )
                        BotaoTexto(
                            "Permitir alarmes e lembretes",
                            onClick = {
                                try {
                                    ctx.startActivity(i)
                                } catch (_: RuntimeException) {
                                    // Sem esse ecrã de definições: fica o alarme inexato.
                                }
                            },
                            modifier = Modifier.padding(start = 20.dp),
                        )
                    }
                }
                CaixaOpcao("Manter o ecrã ligado durante o treino", def.ecra, { v -> mudar { it.copy(ecra = v) } })
            }
        }

        // Só com um servidor que já saiba partilhar (null = antigo).
        conta?.partilha?.let { ligada ->
            // O visto muda logo; se o servidor recusar, volta atrás.
            var pedido by remember(ligada) { mutableStateOf(ligada) }
            Cartao(Modifier.padding(bottom = 16.dp)) {
                TituloCartao("Partilha")
                CaixaOpcao(
                    "Mostrar os meus treinos às outras contas",
                    pedido,
                    { v ->
                        pedido = v
                        vm.lancar({ mudarPartilha(v) }) { r ->
                            r.onSuccess { vm.aviso(if (v) "Os outros já veem os teus treinos" else "Os outros deixaram de ver os teus treinos") }
                                .onFailure { pedido = !v; vm.aviso(it.message?.takeIf { m -> m.isNotBlank() } ?: "Não foi possível mudar a partilha.") }
                        }
                    },
                    Modifier.padding(top = 8.dp),
                    descricao = "Aparecem no menu Treinos de quem tem conta nesta BIGorna: nome, data, exercícios e séries. As notas, o peso, as medidas e o perfil nunca são mostrados.",
                )
            }
        }

        val peso = remember(analise) { analise.pesoEmOuNull(System.currentTimeMillis()) }
        CartaoNavegacao(
            titulo = "Medidas e peso corporal",
            meta = if (peso != null && peso != 0.0) "Peso atual: ${Num.fmtKg(peso)} kg" else "Ainda sem peso registado",
            onClick = { args.nav.abrir(Rota.Medidas) },
            modifier = Modifier.padding(bottom = 16.dp),
        )

        SecaoServidor(vm)
        SecoesDados(vm)
    }
}
