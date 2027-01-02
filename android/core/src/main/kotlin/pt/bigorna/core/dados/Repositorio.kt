package pt.bigorna.core.dados

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import pt.bigorna.core.modelo.Conta
import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.Perfil
import pt.bigorna.core.modelo.ResumoConta
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Treino

/**
 * Acesso aos dados do utilizador autenticado.
 *
 * Contrato:
 * - Local primeiro: as escritas aplicam-se logo a [estado] (e ao armazenamento local) e sincronizam em
 *   segundo plano. Nenhuma escrita bloqueia a UI; erros chegam por [erros] em texto pt-PT.
 * - Alterações feitas noutro dispositivo chegam a [estado] em tempo real.
 */
interface Repositorio {
    val estado: StateFlow<Estado>

    /** Mensagens de erro para mostrar num aviso ("Não foi possível guardar: ..."). */
    val erros: SharedFlow<String>

    /** Estado da ligação ao servidor (para um indicador discreto na UI). */
    val ligacao: StateFlow<Ligacao>

    /** Pede uma sincronização já (ex.: ao voltar à app ou num "puxar para atualizar"). */
    fun sincronizarAgora()

    fun gravarRotina(r: Rotina)
    fun apagarRotina(id: String)
    /** Grava várias rotinas de uma vez (ex.: nova ordem). Só as alteradas precisam de ser passadas. */
    fun gravarRotinas(rs: List<Rotina>)

    fun gravarTreino(t: Treino)
    fun apagarTreino(id: String)

    /** Exercícios próprios. Apagar = gravar com apagado = true (nunca apagar fisicamente). */
    fun gravarExercicio(e: Exercicio)

    fun gravarMedida(m: Medida)
    fun apagarMedida(id: String)

    fun gravarDefinicoes(d: Definicoes)

    /** Nota fixa de um exercício; texto vazio ou null apaga. Grava só esta chave (não o mapa inteiro). */
    fun gravarNotaEx(exId: String, texto: String?)

    /**
     * Treino em curso. Chamar a cada alteração: aplica-se já ao [estado] e é enviado com um pequeno atraso
     * (agrupa toques seguidos). null apaga (descartar).
     */
    fun gravarAtivo(t: Treino?)

    /**
     * Termina o treino em curso numa só operação atómica: grava o treino em "treinos", apaga o "ativo"
     * e, se [rotina] não for null, grava a rotina atualizada. Cancela qualquer envio pendente do ativo.
     */
    fun terminarAtivo(treino: Treino, rotina: Rotina? = null)

    /**
     * Junta (upsert por id, nunca apaga) os documentos de uma cópia ou de uma importação do Hevy.
     * Devolve o nº de documentos gravados.
     */
    suspend fun importar(pacote: Pacote): Int
}

/** Conjunto de documentos para importar (cópia treinos-v1/v2 ou Hevy). */
data class Pacote(
    val rotinas: List<Rotina> = emptyList(),
    val treinos: List<Treino> = emptyList(),
    val exercicios: List<Exercicio> = emptyList(),
    val medidas: List<Medida> = emptyList(),
    val def: Definicoes? = null,
    val notasEx: Map<String, String> = emptyMap(),
) {
    val total: Int get() = rotinas.size + treinos.size + exercicios.size + medidas.size +
        (if (def != null) 1 else 0) + (if (notasEx.isNotEmpty()) 1 else 0)
}

/** Estado da sessão. */
sealed interface Sessao {
    data object ACarregar : Sessao
    data object SemSessao : Sessao
    data class Ativa(val conta: Conta) : Sessao
}

/**
 * Contas de utilizador no servidor de casa (nome de utilizador + palavra-passe).
 * Todas as funções devolvem Result; a mensagem da exceção vem pronta a mostrar, em pt-PT
 * (as mensagens do servidor, ou "Sem ligação ao servidor").
 */
interface Contas {
    val sessao: StateFlow<Sessao>

    /** Endereço do servidor, ex.: "https://bxtjservidor.tail1234.ts.net" ou "http://192.168.1.122". */
    val servidor: StateFlow<String>
    fun definirServidor(url: String)

    /** Mensagem a mostrar no ecrã de entrada quando a sessão acabou (ex.: "Sessão expirada"), ou null. */
    val aviso: StateFlow<String?>
    fun esquecerAviso()

    suspend fun entrar(nome: String, senha: String): Result<Unit>

    /** Cria a conta. A primeira conta criada fica conta principal (admin). Devolve true se for a primeira. */
    suspend fun registar(nome: String, senha: String): Result<Boolean>

    suspend fun sair()
    /** Termina as sessões noutros dispositivos. Devolve quantas terminou. */
    suspend fun sairOutros(): Result<Int>
    suspend fun mudarSenha(atual: String, nova: String): Result<Unit>
    /** Apaga a conta e todos os dados. A conta principal não pode ser apagada. */
    suspend fun apagarConta(senha: String): Result<Unit>
    suspend fun gravarPerfil(p: Perfil): Result<Perfil>
    /** Mostra ([ligada]) ou esconde às outras contas os treinos desta. */
    suspend fun mudarPartilha(ligada: Boolean): Result<Unit>

    /** Registo aberto a novas contas? (Também indica se ainda não há nenhuma conta.) */
    suspend fun estadoRegistos(): Result<EstadoRegistos>

    // Só conta principal (admin):
    suspend fun abrirRegistos(abertos: Boolean): Result<Unit>
    suspend fun listarContas(): Result<List<ResumoConta>>
    /** Gera uma palavra-passe temporária ("xxxx-xxxx-xxxx") para outra conta e termina as sessões dela. */
    suspend fun senhaTemporaria(uid: String): Result<String>
    /** Apaga outra conta e todos os dados dela. */
    suspend fun apagarContaDe(uid: String): Result<Unit>
}

data class EstadoRegistos(val abertos: Boolean, val primeira: Boolean)

/** Ligação ao servidor de casa. */
enum class Ligacao {
    /** Sincronizado e a receber alterações ao vivo. */
    LIGADO,
    /** A tentar ligar (ou a ligar o Tailscale). */
    A_LIGAR,
    /** Sem ligação: tudo fica guardado no telemóvel e é enviado quando voltar. */
    SEM_LIGACAO,
}
