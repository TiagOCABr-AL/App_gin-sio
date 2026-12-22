package pt.bigorna.core.sync

/**
 * Falhas de comunicação com o servidor de casa. A [message] vem sempre pronta a mostrar, em pt-PT.
 *
 * - [SemLigacao]: o servidor não respondeu (sem rede, Tailscale desligado, servidor parado, proxy sem servidor).
 * - [SessaoExpirada]: HTTP 401; a sessão acabou (a app volta ao ecrã de entrada, os dados locais ficam).
 * - [ErroServidor]: o servidor respondeu com erro (mensagem do campo `"erro"` da resposta) ou com algo inválido.
 */
sealed class ErroSync(mensagem: String, causa: Throwable? = null) : Exception(mensagem, causa)

/** Não foi possível falar com o servidor. */
class SemLigacao(causa: Throwable? = null) : ErroSync(Mensagens.SEM_LIGACAO, causa)

/** HTTP 401: sessão expirada ou terminada noutro dispositivo. */
class SessaoExpirada(mensagem: String = Mensagens.SESSAO_EXPIRADA) : ErroSync(mensagem)

/**
 * O servidor recusou o pedido (ou a resposta é inválida).
 * @property estado código HTTP (0 quando o erro é local, ex.: endereço do servidor em falta).
 */
class ErroServidor(val estado: Int, mensagem: String, causa: Throwable? = null) : ErroSync(mensagem, causa)

/** Textos fixos (pt-PT) usados pela sincronização e pelas contas. */
object Mensagens {
    const val SEM_LIGACAO = "Sem ligação ao servidor"
    const val SESSAO_EXPIRADA = "Sessão expirada"
    const val SEM_SERVIDOR = "Indica o endereço do servidor."
    const val SERVIDOR_INVALIDO = "Endereço do servidor inválido."
    const val RESPOSTA_INVALIDA = "Resposta inválida do servidor"
    const val SERVIDOR_ANTIGO = "O servidor tem de ser atualizado para funcionar com a app Android."
    const val NAO_GUARDOU = "Não foi possível guardar: "
    const val NAO_SINCRONIZOU = "Não foi possível sincronizar: "
    const val RECUSADA = "o servidor recusou a alteração"
    const val ID_INVALIDO = "identificador inválido"
    const val SEM_SESSAO = "sessão terminada"
    const val FICHEIRO_LOCAL = "Não foi possível guardar no telemóvel: "
    const val CONTA_NAO_ENCONTRADA = "Conta não encontrada"
}
