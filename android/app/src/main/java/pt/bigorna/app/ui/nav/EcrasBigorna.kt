package pt.bigorna.app.ui.nav

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.comp.BotaoVoltar
import pt.bigorna.app.ui.comp.Cabecalho
import pt.bigorna.app.ui.comp.Logo
import pt.bigorna.app.ui.comp.MarcaEstilo
import pt.bigorna.app.ui.tema.Bigorna

/**
 * Argumentos que a [Raiz] passa a cada ecrã.
 *
 * @property vm o ViewModel da app (dados, ações, navegação, avisos).
 * @property margens só o espaço ocupado por elementos do sistema/da Raiz: em cima a barra de estado; em baixo
 *   a faixa "treino em curso" e a barra de descanso, quando visíveis (a barra de navegação já está fora da
 *   área do ecrã). Não inclui o padding de desenho.
 */
@Stable
class ArgsEcra(val vm: AppViewModel, val margens: PaddingValues) {
    /** Navegação (atalho de `vm.nav`). */
    val nav: Navegacao get() = vm.nav

    /**
     * [margens] + padding de desenho do ecrã (spec §3: 24 em cima, 16 dos lados, 32 em baixo). Usar como
     * `contentPadding` de uma `LazyColumn` ou `Modifier.padding(args.padding)` numa coluna com scroll.
     */
    val padding: PaddingValues = PaddingValues(
        start = 16.dp,
        end = 16.dp,
        top = margens.calculateTopPadding() + 24.dp,
        bottom = margens.calculateBottomPadding() + 32.dp,
    )

    override fun equals(other: Any?): Boolean = other is ArgsEcra && other.vm === vm && other.margens == margens
    override fun hashCode(): Int = 31 * System.identityHashCode(vm) + margens.hashCode()
}

/**
 * Os ecrãs da app, um por rota. A [Raiz] não conhece nenhum ecrã concreto: recebe este objeto e chama a
 * função da rota visível. Quem faz um ecrã só tem de o ligar aqui (em `MainActivity`), por exemplo:
 *
 * ```kotlin
 * val ecras = EcrasBigorna(
 *     treino = { args -> EcraTreino(args) },
 *     rotinaEditor = { args, id -> EditorRotina(args, id) },
 *     // … as rotas não indicadas mostram um ecrã provisório com o nome da rota
 * )
 * ```
 *
 * Cada ecrã deve: aplicar `args.padding` (ou `args.margens` + o seu próprio padding), ter o seu próprio scroll
 * (a Raiz não faz scroll), e usar `args.nav` para navegar. Os ecrãs principais desenham o [Cabecalho] com
 * `onDefinicoes = { args.nav.abrir(Rota.Definicoes) }`; os de detalhe um [BotaoVoltar] com
 * `args.nav.voltarOu()`.
 *
 * @property entrada ecrã "Entrar / Criar conta" (sem sessão; sem barra de navegação).
 */
@Immutable
class EcrasBigorna(
    val entrada: @Composable (vm: AppViewModel) -> Unit = { EcraEntradaProvisorio() },
    val treinos: @Composable (args: ArgsEcra) -> Unit = { EcraProvisorio("Treinos", it, principal = true) },
    val rotinas: @Composable (args: ArgsEcra) -> Unit = { EcraProvisorio("Rotinas", it, principal = true) },
    val historico: @Composable (args: ArgsEcra) -> Unit = { EcraProvisorio("Histórico", it, principal = true) },
    val progresso: @Composable (args: ArgsEcra) -> Unit = { EcraProvisorio("Progresso", it, principal = true) },
    val exercicios: @Composable (args: ArgsEcra) -> Unit = { EcraProvisorio("Exercícios", it, principal = true) },
    /** Treino em curso ou edição de um treino passado. */
    val treino: @Composable (args: ArgsEcra) -> Unit = { EcraProvisorio("Treino", it) },
    val treinoDeOutro: @Composable (args: ArgsEcra, pessoa: Long, id: String) -> Unit = { a, _, id -> EcraProvisorio("Treino $id", a) },
    /** Editor de rotina: `id` null = nova rotina. */
    val rotinaEditor: @Composable (args: ArgsEcra, id: String?) -> Unit = { a, id -> EcraProvisorio("Rotina ${id ?: "nova"}", a) },
    val treinoDetalhe: @Composable (args: ArgsEcra, id: String) -> Unit = { a, id -> EcraProvisorio("Treino $id", a) },
    val exercicioDetalhe: @Composable (args: ArgsEcra, id: String) -> Unit = { a, id -> EcraProvisorio("Exercício $id", a) },
    val medidas: @Composable (args: ArgsEcra) -> Unit = { EcraProvisorio("Medidas", it) },
    val definicoes: @Composable (args: ArgsEcra) -> Unit = { EcraProvisorio("Definições", it) },
    val perfil: @Composable (args: ArgsEcra) -> Unit = { EcraProvisorio("Perfil", it) },
    val contas: @Composable (args: ArgsEcra) -> Unit = { EcraProvisorio("Contas", it) },
    val bemVindo: @Composable (args: ArgsEcra) -> Unit = { EcraProvisorio("Bem-vindo", it) },
) {
    /** Desenha o ecrã da [rota]. */
    @Composable
    fun Ecra(rota: Rota, args: ArgsEcra) {
        when (rota) {
            Rota.Treinos -> treinos(args)
            Rota.Rotinas -> rotinas(args)
            Rota.Historico -> historico(args)
            Rota.Progresso -> progresso(args)
            Rota.Exercicios -> exercicios(args)
            Rota.Treino -> treino(args)
            is Rota.TreinoDeOutro -> treinoDeOutro(args, rota.pessoa, rota.id)
            is Rota.RotinaEditor -> rotinaEditor(args, rota.id)
            is Rota.TreinoDetalhe -> treinoDetalhe(args, rota.id)
            is Rota.ExercicioDetalhe -> exercicioDetalhe(args, rota.id)
            Rota.Medidas -> medidas(args)
            Rota.Definicoes -> definicoes(args)
            Rota.Perfil -> perfil(args)
            Rota.Contas -> contas(args)
            Rota.BemVindo -> bemVindo(args)
        }
    }
}

/** Todos os ecrãs provisórios (mostram o nome da rota). */
val EcrasProvisorios = EcrasBigorna()

/** Ecrã provisório: cabeçalho com o nome da rota (e "Voltar" nos ecrãs de detalhe). */
@Composable
fun EcraProvisorio(nome: String, args: ArgsEcra, principal: Boolean = false) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(args.padding),
    ) {
        if (!principal) BotaoVoltar(onClick = { args.nav.voltarOu() })
        Cabecalho(
            titulo = nome,
            grande = principal,
            subtitulo = "Ecrã por fazer",
            onDefinicoes = if (principal) ({ args.nav.abrir(Rota.Definicoes) }) else null,
        )
    }
}

@Composable
private fun EcraEntradaProvisorio() {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Logo(estilo = MarcaEstilo.Titulo)
        Text("Ecrã de entrada por fazer", style = Bigorna.tipo.bodyLarge, color = Bigorna.cores.sub)
    }
}
