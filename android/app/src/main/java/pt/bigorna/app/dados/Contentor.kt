package pt.bigorna.app.dados

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import pt.bigorna.app.servico.Avisos
import pt.bigorna.app.servico.Descanso
import pt.bigorna.app.servico.Tailscale
import pt.bigorna.core.dados.Contas
import pt.bigorna.core.dados.Repositorio
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.dados.TreinosPartilhados
import pt.bigorna.core.sync.ArmazemFicheiros
import pt.bigorna.core.sync.ContasServidor
import pt.bigorna.core.sync.LigadorRede
import pt.bigorna.core.sync.PartilhadosServidor
import pt.bigorna.core.sync.RepositorioSync
import pt.bigorna.core.sync.Servidores
import pt.bigorna.core.sync.SessaoFicheiro
import java.io.File

/**
 * Injeção de dependências manual: um único objeto, criado em `BigornaApp.onCreate()`, com tudo o que vive
 * enquanto o processo viver. Acesso: `(application as BigornaApp).contentor` (ou `context.applicationContext`).
 *
 * Num ViewModel: passar o contentor (ou só o que for preciso) por uma `ViewModelProvider.Factory`, ou usar
 * `(this.application as BigornaApp).contentor` num `AndroidViewModel`.
 *
 * Dados (ver `docs/PROTOCOLO.md` e ARQUITETURA.md):
 * - [contas]: sessão no servidor de casa (token guardado em `filesDir/bigorna/sessao.json`);
 * - [repositorio]: dados locais primeiro em `filesDir/bigorna/dados/`, sincronizados com o servidor;
 * - quando o servidor não responde com a app aberta, pede ao Tailscale para ligar ([ligador], 1×/min no máx.).
 */
class Contentor(contexto: Context) {
    private val app = contexto.applicationContext

    /** Escopo com a vida da aplicação (thread principal; falhas de uma tarefa não cancelam as outras). */
    val escopo: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val pasta = File(app.filesDir, "bigorna")

    /** Liga o Tailscale (se estiver instalado), no máximo uma vez por minuto. Partilhado por contas e repositório. */
    val ligador: LigadorRede = LigadorRede({ Tailscale.ligar(app) })

    /**
     * Implementação concreta das contas: além de [Contas] tem `atualizarConta()`, `token`, `expirar()`.
     * O endereço do servidor começa vazio (o ecrã de entrada pede-o) e fica guardado.
     */
    val contasServidor: ContasServidor = ContasServidor(
        armazemSessao = SessaoFicheiro(File(pasta, "sessao.json")),
        escopo = escopo,
        servidorPorDefeito = SERVIDOR_POR_DEFEITO,
        ligador = ligador,
    )
    val contas: Contas get() = contasServidor

    /** Implementação concreta do repositório: além de [Repositorio] tem `emPrimeiroPlano()` e `descarregar()`. */
    val repositorioSync: RepositorioSync = RepositorioSync(
        transporte = contasServidor.transporte,
        armazem = ArmazemFicheiros(File(pasta, "dados")),
        sessao = contasServidor.sessao,
        token = { contasServidor.token },
        aoExpirar = { contasServidor.expirar(it) },
        escopo = escopo,
        ligador = ligador,
    )
    val repositorio: Repositorio get() = repositorioSync

    /** Treinos das outras contas que os partilham. */
    val partilhados: TreinosPartilhados = PartilhadosServidor(
        sessao = contasServidor.sessao,
        pedir = contasServidor::pedirComSessao,
        ficheiro = File(pasta, "partilhados.json"),
        escopo = escopo,
    )

    /** Definições atuais, ou null enquanto o estado não estiver carregado. */
    private val definicoes = { repositorioSync.estado.value.takeIf { it.carregado }?.def }

    val avisos: Avisos = Avisos(app, definicoes)
    val descanso: Descanso = Descanso(app, avisos, definicoes, escopo)

    @Volatile
    private var visivel = false

    init {
        contasServidor.dadosLocais = repositorioSync
        contasServidor.antesDeSair = { descanso.saltar() }
        // A sessão guardada é lida depois de a app abrir (ou a pessoa acabou de entrar): ligar o Tailscale nessa altura.
        escopo.launch {
            contasServidor.sessao.map { it is Sessao.Ativa }.distinctUntilChanged().collect { ativa ->
                if (ativa) talvezLigarTailscale()
            }
        }
    }

    private fun talvezLigarTailscale() {
        if (visivel && contasServidor.sessao.value is Sessao.Ativa && Servidores.precisaTailscale(contasServidor.servidor.value)) {
            ligador.tentar()
        }
    }

    /**
     * A app ficou visível: se o servidor só se alcança pelo Tailscale (`*.ts.net`, IP 100.x), pede já ao Tailscale
     * para ligar (não faz nada se já estiver ligado); depois abre a ligação ao vivo ao servidor. Com um endereço da
     * rede de casa, o Tailscale só é ligado se o servidor não responder.
     */
    fun aoAbrir() {
        visivel = true
        talvezLigarTailscale()
        repositorioSync.emPrimeiroPlano(true)
        descanso.appVisivel(true)
    }

    /** A app foi para segundo plano: grava já tudo, envia o treino em curso e fecha a ligação ao vivo. */
    fun aoFechar() {
        visivel = false
        repositorioSync.descarregar()
        repositorioSync.emPrimeiroPlano(false)
        descanso.appVisivel(false)
    }

    companion object {
        /** Endereço inicial do servidor ("" = o utilizador escreve-o no ecrã de entrada). */
        const val SERVIDOR_POR_DEFEITO = ""
    }
}
