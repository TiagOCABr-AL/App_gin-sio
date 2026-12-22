package pt.bigorna.app.ui

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.bigorna.app.BigornaApp
import pt.bigorna.app.dados.Contentor
import pt.bigorna.app.servico.EstadoDescanso
import pt.bigorna.app.ui.comp.AvisosUi
import pt.bigorna.app.ui.comp.RecordeUi
import pt.bigorna.app.ui.nav.Navegacao
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.dados.Contas
import pt.bigorna.core.dados.Ligacao
import pt.bigorna.core.dados.Pacote
import pt.bigorna.core.dados.Repositorio
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.regras.Analise
import pt.bigorna.core.regras.RecordeVivo
import pt.bigorna.core.regras.TreinoEmCurso

/**
 * Derivados do [Estado] calculados UMA vez por estado, fora da thread principal.
 *
 * Usar sempre [estado] daqui (e não `analise.estado`) para ler rotinas, treino em curso, notas, etc.: por
 * desempenho a [analise] (índices do histórico) só é reconstruída quando mudam os treinos, as medidas, os
 * exercícios próprios ou as definições — não a cada toque no treino em curso.
 *
 * @property estado o estado a que estes derivados correspondem (consistente com [catalogo] e [analise]).
 * @property catalogo resolução de ids de exercícios (biblioteca + próprios).
 * @property analise índices do histórico: volume, último treino, recordes, peso corporal…
 * @property treino regras do treino em curso / edição de treino passado (construídas sobre [analise]).
 */
@Immutable
data class Derivados(
    val estado: Estado,
    val catalogo: Catalogo,
    val analise: Analise,
    val treino: TreinoEmCurso,
)

/**
 * ViewModel da app (um só, ao nível da Activity). Todos os ecrãs o recebem em `ArgsEcra.vm`.
 *
 * ## Dados (StateFlow — recolher com `collectAsStateWithLifecycle()`)
 * - [sessao]: `ACarregar` / `SemSessao` / `Ativa(conta)`.
 * - [estado]: o [Estado] bruto do repositório (muda a cada escrita local ou remota).
 * - [derivados]: estado + [Catalogo] + [Analise] + [TreinoEmCurso], calculados em `Dispatchers.Default` uma vez
 *   por estado. **É o que os ecrãs devem usar** (consistente e barato). [catalogo] e [analise] são atalhos.
 * - [def]: definições (distintas), [ativo]: treino em curso ou null.
 * - [descanso]: descanso em curso ou null (`fim` ms, `total` s, `proxima`).
 * - [recorde]: banner de recorde a mostrar (a Raiz desenha-o).
 * - [edicaoPassada]: true enquanto o ecrã Treino edita um treino passado (esconde a faixa "treino em curso").
 * - [ligacao]: estado da ligação ao servidor de casa; [servidor]: endereço do servidor; [avisoConta]: aviso para o
 *   ecrã de entrada ("Sessão expirada").
 *
 * ## Interface
 * - [nav]: navegação (pilha "Rotinas é a base"): `vm.nav.abrir(Rota.TreinoDetalhe(id))`, `vm.nav.voltarOu()`…
 * - [avisos]: toasts — `vm.aviso("Rotina gravada")`. Os erros do repositório ([Repositorio.erros]) e o fim do
 *   descanso ("Descanso terminado") já são mostrados aqui.
 *
 * ## Ações
 * Passagens diretas para o [Repositorio] (locais primeiro, nunca bloqueiam), para o temporizador de descanso e
 * para as [Contas] ([lancar] corre uma operação `suspend` e devolve o `Result` na thread principal).
 * Lógica de negócio NÃO vive aqui: está no `:core` (Analise, TreinoEmCurso, Rotinas, …).
 *
 * Para dependências menos usadas (Avisos de som/vibração, contas e repositório concretos…) usar [contentor].
 */
class AppViewModel(app: Application, private val salvo: SavedStateHandle) : AndroidViewModel(app) {

    /** Dependências da app (repositório, contas, descanso, avisos de som/vibração). */
    val contentor: Contentor = (app as BigornaApp).contentor

    val repositorio: Repositorio get() = contentor.repositorio
    val contas: Contas get() = contentor.contas

    // ------------------------------------------------------------------------------------------------
    // Dados
    // ------------------------------------------------------------------------------------------------

    /** Sessão atual. */
    val sessao: StateFlow<Sessao> = contentor.contas.sessao

    /** Estado bruto (ver [derivados]). */
    val estado: StateFlow<Estado> = contentor.repositorio.estado

    /**
     * Estado + catálogo + análise + regras do treino, recalculados fora da thread principal.
     * Valor inicial: derivados de um estado vazio (`carregado = false`), por isso nunca é null.
     */
    val derivados: StateFlow<Derivados> = run {
        var ultimo: Derivados? = null
        estado
            .map { e -> derivar(e, ultimo).also { ultimo = it } }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, derivar(Estado(), null))
    }

    /** Catálogo de exercícios do estado atual (atalho de [derivados]). */
    val catalogo: StateFlow<Catalogo> = derivados.map { it.catalogo }.distinctUntilChanged { a, b -> a === b }
        .stateIn(viewModelScope, SharingStarted.Eagerly, derivados.value.catalogo)

    /** Análise do histórico do estado atual (atalho de [derivados]). */
    val analise: StateFlow<Analise> = derivados.map { it.analise }.distinctUntilChanged { a, b -> a === b }
        .stateIn(viewModelScope, SharingStarted.Eagerly, derivados.value.analise)

    /** Definições (só emite quando mudam). */
    val def: StateFlow<Definicoes> = estado.map { it.def }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, estado.value.def)

    /** Treino em curso, ou null. */
    val ativo: StateFlow<Treino?> = estado.map { it.ativo }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, estado.value.ativo)

    /** Descanso em curso, ou null. */
    val descanso: StateFlow<EstadoDescanso?> = contentor.descanso.estado

    /**
     * Mensagem da conta para o ecrã de entrada (ex.: "Sessão expirada"), ou null.
     * Limpar com [esquecerAvisoConta] depois de mostrar.
     */
    val avisoConta: StateFlow<String?> = contentor.contas.aviso

    fun esquecerAvisoConta() = contentor.contas.esquecerAviso()

    /** Ligação ao servidor de casa (indicador discreto: ligado / a ligar / sem ligação — os dados ficam no telemóvel). */
    val ligacao: StateFlow<Ligacao> = contentor.repositorio.ligacao

    /** Endereço do servidor (ex.: "https://bxtjservidor.tail1234.ts.net" ou "http://192.168.1.122"). */
    val servidor: StateFlow<String> = contentor.contas.servidor

    /** Muda o endereço do servidor (normalizado: sem esquema leva https://, exceto IPs; sem barra final). */
    fun definirServidor(url: String) = contentor.contas.definirServidor(url)

    /** Sincroniza já (ex.: "puxar para atualizar"); sem ligação, volta a tentar já (e liga o Tailscale). */
    fun sincronizarAgora() = repositorio.sincronizarAgora()

    private val _recorde = MutableStateFlow<RecordeUi?>(null)
    /** Banner de recorde visível (ou null). */
    val recorde: StateFlow<RecordeUi?> = _recorde.asStateFlow()

    private val _edicaoPassada = MutableStateFlow(false)
    /** true enquanto se edita um treino passado no ecrã Treino. */
    val edicaoPassada: StateFlow<Boolean> = _edicaoPassada.asStateFlow()

    // ------------------------------------------------------------------------------------------------
    // Interface
    // ------------------------------------------------------------------------------------------------

    /** Navegação (sobrevive a rotações; guardada no SavedStateHandle para sobreviver à morte do processo). */
    val nav: Navegacao = Navegacao(Navegacao.deCodigos(salvo.get<List<String>>(CHAVE_PILHA))) { pilha ->
        salvo[CHAVE_PILHA] = ArrayList(pilha.map { it.codigo })
    }

    /** Avisos (toasts) — desenhados pela Raiz. */
    val avisos = AvisosUi()

    init {
        viewModelScope.launch { repositorio.erros.collect { avisos.mostrar(it) } }
        viewModelScope.launch { contentor.descanso.terminou.collect { avisos.mostrar("Descanso terminado") } }
        // Ao entrar numa conta (depois de "sem sessão"), recomeça a navegação no Treino — ou na rota pedida com
        // [abrirAoEntrar] (ex.: Bem-vindo depois de criar a conta).
        viewModelScope.launch {
            var antes: Sessao? = null
            sessao.collect { s ->
                if (s is Sessao.Ativa && antes is Sessao.SemSessao) {
                    val alvo = rotaAoEntrar ?: Rota.Treino
                    rotaAoEntrar = null
                    nav.reiniciar(alvo)
                }
                antes = s
            }
        }
    }

    /** Rota a abrir quando a próxima sessão começar (null = Treino). Ver [abrirAoEntrar]. */
    private var rotaAoEntrar: Rota? = null

    /**
     * Pede que a navegação recomece em [rota] (em vez do Treino) quando a sessão que está a ser iniciada ficar
     * ativa. Chamar ANTES de `entrar`/`registar`; se a operação falhar, chamar com null.
     */
    fun abrirAoEntrar(rota: Rota?) {
        rotaAoEntrar = rota
    }

    /** Mostra um aviso (toast) de 3,2 s. */
    fun aviso(texto: String) = avisos.mostrar(texto)

    /** Mostra o banner "Novo recorde" (reinicia se já houver um) e vibra se a definição o permitir. */
    fun mostrarRecorde(r: RecordeVivo) {
        _recorde.value = RecordeUi(id = System.nanoTime(), nome = r.nome, serie = r.serie, rm = r.rm, antes = r.antes)
        contentor.avisos.recorde()
    }

    /** Esconde o banner de recorde [id] (se ainda for o atual). */
    fun fecharRecorde(id: Long) {
        if (_recorde.value?.id == id) _recorde.value = null
    }

    private val _ordenarRotinas = MutableStateFlow(false)
    /** Pedido (uma vez) para o ecrã Rotinas abrir no modo ordenar ("Mudar a ordem" no ecrã Treinar). */
    val ordenarRotinas: StateFlow<Boolean> = _ordenarRotinas.asStateFlow()

    /** "Mudar a ordem" fora do separador Rotinas: vai para Rotinas já no modo ordenar (spec 02 §6.2). */
    fun abrirOrdenarRotinas() {
        _ordenarRotinas.value = true
        nav.irPara(pt.bigorna.app.ui.nav.Separador.Rotinas)
    }

    /** O ecrã Rotinas já tratou o pedido de [ordenarRotinas]. */
    fun esquecerOrdenarRotinas() {
        _ordenarRotinas.value = false
    }

    /** O ecrã Treino indica se está a editar um treino passado (true) ou não (false). */
    fun definirEdicaoPassada(ativa: Boolean) {
        _edicaoPassada.value = ativa
    }

    // ------------------------------------------------------------------------------------------------
    // Repositório (locais primeiro; erros chegam como aviso)
    // ------------------------------------------------------------------------------------------------

    fun gravarRotina(r: Rotina) = repositorio.gravarRotina(r)
    fun apagarRotina(id: String) = repositorio.apagarRotina(id)
    fun gravarRotinas(rs: List<Rotina>) = repositorio.gravarRotinas(rs)
    fun gravarTreino(t: Treino) = repositorio.gravarTreino(t)
    fun apagarTreino(id: String) = repositorio.apagarTreino(id)
    fun gravarExercicio(e: Exercicio) = repositorio.gravarExercicio(e)
    fun gravarMedida(m: Medida) = repositorio.gravarMedida(m)
    fun apagarMedida(id: String) = repositorio.apagarMedida(id)
    fun gravarDefinicoes(d: Definicoes) = repositorio.gravarDefinicoes(d)
    fun gravarNotaEx(exId: String, texto: String?) = repositorio.gravarNotaEx(exId, texto)

    /** Grava o treino em curso (a cada alteração; null = descartar). */
    fun gravarAtivo(t: Treino?) = repositorio.gravarAtivo(t)

    /** Termina o treino em curso (atómico) e pára o descanso. */
    fun terminarAtivo(treino: Treino, rotina: Rotina? = null) {
        repositorio.terminarAtivo(treino, rotina)
        contentor.descanso.saltar()
    }

    /** Descarta o treino em curso e pára o descanso. */
    fun descartarAtivo() {
        repositorio.gravarAtivo(null)
        contentor.descanso.saltar()
    }

    /** Importa uma cópia / Hevy; [aoFim] recebe o nº de documentos gravados (na thread principal). */
    fun importar(pacote: Pacote, aoFim: (Result<Int>) -> Unit) {
        viewModelScope.launch { aoFim(runCatching { repositorio.importar(pacote) }) }
    }

    // ------------------------------------------------------------------------------------------------
    // Descanso
    // ------------------------------------------------------------------------------------------------

    /** Começa um descanso de [seg] s (0 = nada). [proxima] = "A seguir: …" da notificação. */
    fun iniciarDescanso(seg: Int, proxima: String?) = contentor.descanso.iniciar(seg, proxima)

    /** ±15 s (ou outro valor). */
    fun ajustarDescanso(deltaSeg: Int) = contentor.descanso.ajustar(deltaSeg)

    fun saltarDescanso() = contentor.descanso.saltar()

    fun mudarProximaDescanso(proxima: String?) = contentor.descanso.mudarProxima(proxima)

    /** true se é preciso pedir a permissão de notificações (Android 13+) antes de um descanso. */
    fun precisaPermissaoNotificacoes(): Boolean =
        def.value.notif && contentor.descanso.precisaPermissaoNotificacoes()

    // ------------------------------------------------------------------------------------------------
    // Contas
    // ------------------------------------------------------------------------------------------------

    /**
     * Corre uma operação das [Contas] (ou outra `suspend` que devolve Result) no escopo do ViewModel e entrega
     * o resultado na thread principal. As mensagens de erro já vêm em pt-PT (`it.exceptionOrNull()?.message`).
     *
     * Ex.: `vm.lancar({ contas.entrar(nome, senha) }) { r -> r.onFailure { erro = it.message } }`
     */
    fun <T> lancar(operacao: suspend Contas.() -> Result<T>, aoFim: (Result<T>) -> Unit = {}) {
        viewModelScope.launch {
            val r = try {
                contas.operacao()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Result.failure(e)
            }
            aoFim(r)
        }
    }

    /** Sai da conta (o Contentor já envia pendentes e pára o descanso). */
    fun sair() {
        viewModelScope.launch { contas.sair() }
    }

    companion object {
        private const val CHAVE_PILHA = "nav.pilha"

        /** Fábrica: `viewModels { AppViewModel.Fabrica }` / `viewModel(factory = AppViewModel.Fabrica)`. */
        val Fabrica: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                AppViewModel(app, createSavedStateHandle())
            }
        }

        /**
         * Calcula os derivados reaproveitando o que não mudou de [antes]: o catálogo só muda com os exercícios
         * próprios; a análise com treinos, medidas, catálogo ou definições.
         */
        internal fun derivar(e: Estado, antes: Derivados?): Derivados {
            val catalogo = if (antes != null && antes.estado.exercicios === e.exercicios) antes.catalogo
            else Catalogo(e.exercicios)
            val reaproveitar = antes != null &&
                catalogo === antes.catalogo &&
                antes.estado.treinos === e.treinos &&
                antes.estado.medidas === e.medidas &&
                antes.estado.def == e.def
            return if (reaproveitar) {
                antes.copy(estado = e)
            } else {
                val analise = Analise(e, catalogo)
                Derivados(e, catalogo, analise, TreinoEmCurso(analise))
            }
        }
    }
}
