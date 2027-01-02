package pt.bigorna.app.ui.nav

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Pilha de navegação "Rotinas é a base" (spec 03 §1.3).
 *
 * > Rotinas é a base. As outras secções ficam por cima dela, por isso o "voltar" do telemóvel leva sempre a
 * > Rotinas; os ecrãs de detalhe voltam ao ecrã de onde vieste.
 *
 * - Arranque: `[Rotinas]` (voltar → sai da app); com um treino em curso, `[Rotinas, Treino]`.
 * - [irPara] (toque ou deslizar para uma secção):
 *   - para Rotinas → volta à base `[Rotinas]`;
 *   - de profundidade 0 → empilha;
 *   - de profundidade 1 → substitui o topo;
 *   - de profundidade > 1 (dentro de detalhes) → volta à profundidade 1 e substitui;
 *   - tocar no separador da rota atual não faz nada.
 * - [abrir] empilha um ecrã de detalhe (o treino em curso nunca fica duas vezes na pilha: volta-se a ele); [voltar] desempilha; [voltarOu] é o botão "Voltar" dos ecrãs de
 *   detalhe (se não houver nada por baixo, vai para a rota de recurso).
 *
 * Os modais (folhas, diálogos) NÃO entram nesta pilha: fecham-se com o "voltar" através do próprio
 * `ModalBottomSheet` / `BackHandler`.
 *
 * Vive no [pt.bigorna.app.ui.AppViewModel] (sobrevive a rotações) e é guardada no SavedStateHandle pelos
 * [codigos] (sobrevive à morte do processo). Ler [pilha]/[atual] na composição é observável (estado Compose).
 * Chamar só a partir da thread principal.
 *
 * @param inicial pilha inicial (normalizada para começar em Rotinas).
 * @param aoMudar chamado após cada mudança com a nova pilha (para a guardar).
 */
@Stable
class Navegacao(
    inicial: List<Rota> = ARRANQUE,
    private val aoMudar: (List<Rota>) -> Unit = {},
) {
    /** A pilha completa; o último elemento é o ecrã visível. Nunca vazia; o primeiro é sempre Rotinas. */
    var pilha: List<Rota> by mutableStateOf(normalizar(inicial))
        private set

    /**
     * Sentido da última mudança: +1 = avançou (empilhou/trocou para a direita), −1 = recuou. Usado pelas
     * animações da [Raiz].
     */
    var sentido: Int by mutableIntStateOf(1)
        private set

    /** Ecrã visível. */
    val atual: Rota get() = pilha.last()

    /** 0 = na base (Rotinas). */
    val profundidade: Int get() = pilha.size - 1

    /** Separador realçado na barra de baixo (null nas Definições, Perfil, Contas, Bem-vindo). */
    val separadorRealcado: Separador? get() = atual.separador

    /**
     * Secção principal que está "por baixo" (página do pager): a última secção principal da pilha.
     * Ex.: `[Rotinas, Histórico, TreinoDetalhe]` → Histórico; `[Rotinas, Definições]` → Rotinas.
     */
    val secaoPrincipal: Separador
        get() = pilha.lastOrNull { it.principal }?.separador ?: Separador.Rotinas

    /** true se o ecrã visível é uma secção principal (o pager está à vista e pode deslizar). */
    val emSecaoPrincipal: Boolean get() = atual.principal

    /** Vai para a secção [s] com as regras da web (ver a descrição da classe). */
    fun irPara(s: Separador) {
        val alvo = s.rota
        if (atual == alvo) return
        val antes = (atual.separador ?: secaoPrincipal).indice
        val nova = when {
            s == Separador.Rotinas -> listOf(Rota.Rotinas)
            profundidade == 0 -> pilha + alvo
            else -> listOf(pilha[0], alvo)
        }
        mudar(nova, if (s.indice >= antes) 1 else -1)
    }

    /**
     * Abre [r]. Secções principais seguem [irPara]; ecrãs de detalhe são empilhados (abrir o mesmo ecrã que
     * já está no topo não faz nada).
     */
    fun abrir(r: Rota) {
        if (r.principal) {
            irPara(r.separador!!)
            return
        }
        if (atual == r) return
        val k = if (r == Rota.Treino) pilha.indexOf(r) else -1
        if (k >= 0) mudar(pilha.take(k + 1), -1) else mudar(pilha + r, 1)
    }

    /** Troca o ecrã do topo por [r] (ex.: depois de gravar uma rotina nova, `rotina/nova` → `rotina/{id}`). */
    fun substituir(r: Rota) {
        if (pilha.size == 1) {
            if (r == Rota.Rotinas) return
            mudar(listOf(Rota.Rotinas, r), 1)
        } else {
            mudar(pilha.dropLast(1) + r, 0)
        }
    }

    /**
     * "Voltar" do sistema: desempilha. Devolve false se já está na base (a app deve fechar / ir para segundo
     * plano).
     */
    fun voltar(): Boolean {
        if (pilha.size <= 1) return false
        mudar(pilha.dropLast(1), -1)
        return true
    }

    /**
     * Botão "Voltar" de um ecrã de detalhe: volta ao ecrã anterior ou, se não houver, vai para [recurso]
     * (por defeito a rota de recurso da spec: editor → Rotinas, treino → Histórico, exercício → Exercícios,
     * medidas → Progresso).
     */
    fun voltarOu(recurso: Rota = Rota.recurso(atual)) {
        if (!voltar()) abrir(recurso)
    }

    /** Recomeça a pilha (ex.: depois de entrar na conta): `[Rotinas]` + [alvo]. */
    fun reiniciar(alvo: Rota = Rota.Rotinas) {
        mudar(normalizar(listOf(alvo)), 1)
    }

    /** Códigos das rotas da pilha (para guardar). */
    fun codigos(): List<String> = pilha.map { it.codigo }

    private fun mudar(nova: List<Rota>, s: Int) {
        if (nova == pilha) return
        sentido = s
        pilha = nova
        aoMudar(nova)
    }

    companion object {
        /** Pilha de arranque (o AppViewModel acrescenta o treino em curso, se houver). */
        val ARRANQUE: List<Rota> = listOf(Rota.Rotinas)

        /** Reconstrói a pilha a partir de [codigos] guardados (ou o arranque, se vazios). */
        fun deCodigos(codigos: List<String>?): List<Rota> =
            if (codigos.isNullOrEmpty()) ARRANQUE else normalizar(codigos.map(Rota::de))

        /** Garante que a pilha começa em Rotinas e não tem secções principais repetidas seguidas. */
        fun normalizar(rs: List<Rota>): List<Rota> {
            val semBase = rs.dropWhile { it == Rota.Rotinas }
            val out = ArrayList<Rota>(semBase.size + 1)
            out += Rota.Rotinas
            for (r in semBase) if (out.last() != r) out += r
            return out
        }
    }
}
