package pt.bigorna.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as CorAndroid
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.bigorna.app.servico.DescansoServico
import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.nav.EcrasBigorna
import pt.bigorna.app.ui.EcrasReais
import pt.bigorna.app.ui.nav.Raiz
import pt.bigorna.app.ui.nav.Separador
import pt.bigorna.app.ui.tema.BigornaTema
import pt.bigorna.app.ui.tema.fundoBigorna
import pt.bigorna.app.ui.tema.temaEscuro
import pt.bigorna.core.dados.Sessao

/**
 * Atividade única da app.
 *
 * - Ecrã de arranque (core-splashscreen, tema `Theme.Bigorna.Splash`) enquanto a sessão está a carregar.
 * - Edge-to-edge, com os ícones das barras do sistema claros/escuros conforme o tema escolhido na app.
 * - Sem sessão → ecrã de entrada ([EcrasBigorna.entrada]); com sessão → [Raiz].
 * - Ecrã ligado enquanto há treino em curso e `def.ecra` (spec 02 §5.13).
 *
 * A visibilidade da app para o temporizador de descanso (`Descanso.appVisivel`) é tratada na [BigornaApp]
 * (ProcessLifecycleOwner), não aqui.
 *
 * Para ligar os ecrãs reais, preencher [ECRAS] (ver [EcrasBigorna]).
 */
class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels { AppViewModel.Fabrica }

    override fun onCreate(savedInstanceState: Bundle?) {
        val arranque = installSplashScreen()
        super.onCreate(savedInstanceState)
        arranque.setKeepOnScreenCondition { vm.sessao.value is Sessao.ACarregar }
        enableEdgeToEdge()
        // Aberta pela notificação do descanso: ir para o treino (só no primeiro arranque, não numa rotação).
        if (savedInstanceState == null) tratarIntent(intent)

        setContent {
            val def by vm.def.collectAsStateWithLifecycle()
            val sessao by vm.sessao.collectAsStateWithLifecycle()
            val ativo by vm.ativo.collectAsStateWithLifecycle()

            // Ícones das barras do sistema conforme o tema da app (não o do sistema).
            val escuro = temaEscuro(def)
            LaunchedEffect(escuro) {
                val estilo = if (escuro) {
                    SystemBarStyle.dark(CorAndroid.TRANSPARENT)
                } else {
                    SystemBarStyle.light(CorAndroid.TRANSPARENT, CorAndroid.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = estilo, navigationBarStyle = estilo)
            }

            ManterEcraLigado(ligado = ativo != null && def.ecra && sessao is Sessao.Ativa)

            BigornaTema(def) {
                when (sessao) {
                    is Sessao.Ativa -> Raiz(vm, ECRAS)
                    Sessao.SemSessao -> Box(Modifier.fillMaxSize().fundoBigorna().imePadding()) { ECRAS.entrada(vm) }
                    Sessao.ACarregar -> Box(Modifier.fillMaxSize().fundoBigorna())
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        tratarIntent(intent)
    }

    /** Notificações do descanso (`EXTRA_ABRIR = treino`) abrem o separador Treino. */
    private fun tratarIntent(intent: Intent?) {
        if (intent?.getStringExtra(DescansoServico.EXTRA_ABRIR) == DescansoServico.ABRIR_TREINO) {
            intent.removeExtra(DescansoServico.EXTRA_ABRIR)
            if (vm.sessao.value !is Sessao.SemSessao) vm.nav.irPara(Separador.Treino)
        }
    }

    companion object {
        /**
         * Os ecrãs da app. Cada ecrã novo liga-se aqui, ex.: `EcrasBigorna(treino = { EcraTreino(it) }, …)`.
         * As rotas não preenchidas mostram um ecrã provisório.
         */
        val ECRAS: EcrasBigorna = EcrasReais
    }
}

/** Mantém o ecrã ligado (View.keepScreenOn) enquanto [ligado] for true e este composable estiver visível. */
@Composable
fun ManterEcraLigado(ligado: Boolean) {
    val vista = LocalView.current
    DisposableEffect(vista, ligado) {
        vista.keepScreenOn = ligado
        onDispose { vista.keepScreenOn = false }
    }
}

private const val PREFS_PERMISSOES = "permissoes"
private const val K_NOTIF_PEDIDA = "notif_pedida"

/**
 * Pedido "preguiçoso" da permissão de notificações (Android 13+), para o ecrã do treino chamar ao iniciar um
 * descanso (spec 02 §5.12: "pede permissão de notificações se `DEF.notif` e ainda não decidido").
 *
 * Devolve uma função: chamá-la pede a permissão **só** se for Android 13+, a definição `notif` estiver ligada,
 * a permissão ainda não tiver sido concedida e ainda não tiver sido pedida nesta instalação (o sistema também
 * deixa de mostrar o pedido depois de duas recusas). Em qualquer outro caso não faz nada.
 *
 * ```kotlin
 * val pedirNotificacoes = rememberPedirNotificacoes(args.vm)
 * … ao marcar a série: pedirNotificacoes(); vm.iniciarDescanso(seg, proxima)
 * ```
 */
@Composable
fun rememberPedirNotificacoes(vm: AppViewModel): () -> Unit {
    val contexto = LocalContext.current
    val lancador = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val vmAtual by rememberUpdatedState(vm)
    return remember(contexto, lancador) {
        {
            if (Build.VERSION.SDK_INT >= 33 && vmAtual.def.value.notif && !temPermissaoNotificacoes(contexto)) {
                val prefs = contexto.getSharedPreferences(PREFS_PERMISSOES, Context.MODE_PRIVATE)
                if (!prefs.getBoolean(K_NOTIF_PEDIDA, false)) {
                    prefs.edit().putBoolean(K_NOTIF_PEDIDA, true).apply()
                    lancador.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }
}

/** true se a app pode mostrar notificações (sempre true antes do Android 13). */
fun temPermissaoNotificacoes(contexto: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(contexto, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
