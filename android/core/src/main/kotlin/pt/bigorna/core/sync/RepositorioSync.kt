package pt.bigorna.core.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
import java.text.Collator
import java.util.Collections
import java.util.Locale

/** Ligação entre as contas e os dados locais (implementada por [RepositorioSync]). */
interface DadosLocais {
    /** Envia o que estiver por enviar, esperando no máximo [limiteMs]. true se ficou tudo confirmado. */
    suspend fun enviarPendentes(limiteMs: Long): Boolean

    /** Apaga os dados locais (base e fila de envio) e limpa o estado em memória. */
    suspend fun apagarDadosLocais()
}

/** Tempos e limites da sincronização (os valores por defeito são os da app). */
data class ConfigSync(
    /** Atraso de envio do treino em curso (agrupa toques seguidos). */
    val atrasoAtivoMs: Long = 400,
    /** Intervalo mínimo entre gravações no armazenamento local. */
    val atrasoGravarMs: Long = 300,
    /** Espera exponencial da ligação ao vivo: mínimo e máximo. */
    val esperaMinMs: Long = 1_000,
    val esperaMaxMs: Long = 30_000,
    /** Depois de pedir para ligar a rede (Tailscale): quantas tentativas rápidas e com que intervalo. */
    val tentativasRapidas: Int = 4,
    val esperaRapidaMs: Long = 2_000,
    /** Máx. de mudanças por pedido `/api/sync` (o servidor aceita 2000). */
    val maxMudancasPedido: Int = 2_000,
    /** Máx. aproximado de bytes por pedido (o servidor aceita 25 MiB). */
    val maxBytesPedido: Int = 8 * 1024 * 1024,
    /** Num telemóvel sem dados locais, tempo máximo à espera da 1.ª sincronização antes de mostrar o que houver. */
    val esperaCarregarMs: Long = 3_000,
)

/**
 * [Repositorio] local primeiro, sincronizado com o servidor de casa (`docs/PROTOCOLO.md`).
 *
 * ## Modelo
 * - **Base**: o último estado de cada documento confirmado pelo servidor (com `ts` e tombstones) e o cursor `seq`.
 * - **Fila de envio** (pendentes): alterações locais ainda não confirmadas, uma por documento (uma nova alteração
 *   substitui a anterior do mesmo documento), cada uma com `ts` = hora da edição (estritamente crescente e sempre
 *   maior que o `ts` da versão que se via ao editar).
 * - **Estado visível** = base ⊕ pendentes, publicado em [estado] logo a seguir a cada escrita. As listas são
 *   atualizadas por inserção ordenada (sem reordenar nem descodificar tudo) e as coleções que não mudaram mantêm a
 *   mesma instância de lista (os derivados da UI reaproveitam-se por identidade).
 *
 * ## Sincronização (`POST /api/sync`)
 * Envia a fila em blocos (máx. [ConfigSync.maxMudancasPedido]) e recebe tudo com `seq > cursor`. Cada documento
 * recebido entra na base; um pendente do mesmo documento só sobrevive se for mais recente (`ts` maior) — é a mesma
 * regra do servidor (*last-write-wins*), por isso o eco das nossas escritas confirma-as e retira-as da fila.
 * Uma escrita que o servidor lista em `rejeitadas` (ou, num servidor sem essa lista, que não volta no eco) sai da
 * fila: se o servidor tem uma versão mais recente, essa versão chega na mesma resposta e substitui a local sem
 * aviso (conflito normal); senão chega a [erros]. O treino em curso recusado (já terminado noutro telemóvel)
 * desaparece sempre em silêncio. Um bloco recusado com 400/413 é partido ao meio até isolar o documento culpado
 * (que sai da fila com a mensagem do servidor). Se o contador do servidor andar para trás (cópia reposta), a app
 * recebe tudo de novo.
 *
 * Casos especiais:
 * - **Treino em curso** (`estado/ativo`): [gravarAtivo] aplica-se logo ao estado mas só é enviado ao fim de
 *   [ConfigSync.atrasoAtivoMs] sem alterações. [terminarAtivo] põe na fila, com o mesmo `ts`, o treino, o apagar do
 *   ativo e a rotina, e sincroniza já. Um ativo cujo id já existe em `treinos` nunca é mostrado (treino terminado
 *   noutro telemóvel).
 * - **Notas fixas** (`definicoes/notas-ex`): a fila guarda só as chaves alteradas; o documento enviado é a base mais
 *   essas chaves, e uma nota mudada noutro telemóvel (outra chave) não se perde.
 *
 * ## Ao vivo
 * Com a app em primeiro plano ([emPrimeiroPlano]) mantém aberto `GET /api/eventos` e sincroniza ao (re)ligar e a
 * cada evento com `seq` maior que o cursor. Religa com espera exponencial (1 s → 30 s). Sem ligação, pede ao
 * [ligador] para ligar a rede (Tailscale, no máx. 1×/min) e tenta de novo rapidamente algumas vezes.
 *
 * ## Persistência
 * Tudo vai para o [armazem]: a base por acrescento (diário) com compactação ocasional, a fila por inteiro.
 * As gravações são agrupadas (no máx. uma a cada [ConfigSync.atrasoGravarMs]); [descarregar] grava já (chamar ao
 * ir para segundo plano). A ordem das gravações garante que um corte a meio nunca perde alterações locais.
 *
 * ## Sessão
 * Segue [sessao]: com uma conta ativa carrega os dados locais (de forma assíncrona; escritas feitas entretanto são
 * aplicadas a seguir) e começa a sincronizar; sem sessão pára e limpa a memória (o disco fica, até
 * [apagarDadosLocais]). Um 401 chama [aoExpirar] com o token usado.
 *
 * Thread-safety: as funções públicas podem ser chamadas de qualquer thread. O estado interno é protegido por um
 * trinco; rede, disco e descodificação correm fora dele.
 *
 * @param token sessão atual (Bearer), ou null.
 * @param escopo escopo com a vida da aplicação (atrasos, ciclo ao vivo, gravações).
 * @param relogio hora atual em ms (carimbos `ts`).
 */
class RepositorioSync(
    private val transporte: Transporte,
    private val armazem: Armazem,
    sessao: StateFlow<Sessao>,
    private val token: () -> String?,
    private val aoExpirar: (tokenUsado: String) -> Unit,
    private val escopo: CoroutineScope,
    private val ligador: LigadorRede? = null,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val calculo: CoroutineDispatcher = Dispatchers.Default,
    private val relogio: () -> Long = System::currentTimeMillis,
    private val config: ConfigSync = ConfigSync(),
) : Repositorio, DadosLocais {

    private val _estado = MutableStateFlow(Estado())
    override val estado: StateFlow<Estado> = _estado.asStateFlow()

    private val _erros = MutableSharedFlow<String>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val erros: SharedFlow<String> = _erros.asSharedFlow()

    private val _ligacao = MutableStateFlow(Ligacao.SEM_LIGACAO)
    override val ligacao: StateFlow<Ligacao> = _ligacao.asStateFlow()

    /** Protege todo o estado mutável abaixo. Nunca se faz rede nem disco com ele. */
    private val trinco = Any()
    /** Uma sincronização de cada vez. */
    private val mutexSync = Mutex()
    /** Um acesso ao [armazem] de cada vez (e pela ordem em que os instantâneos foram tirados). */
    private val gravacao = Mutex()
    private val pedidos = Channel<Unit>(Channel.CONFLATED)
    private val despertar = Channel<Unit>(Channel.CONFLATED)

    /** Collator não é thread-safe: usar só dentro do [trinco]. */
    private val collator: Collator = Collator.getInstance(Locale.forLanguageTag("pt-PT")).apply { strength = Collator.SECONDARY }

    // ---- sessão (dentro do trinco) ----
    private var geracao = 0L
    private var uid: String? = null
    private var pronto = false
    private var carregado = false
    private val adiadas = ArrayList<() -> Unit>()
    private var primeiroPlano = false
    private var vivo: Job? = null
    /** O ciclo ao vivo tem o canal de eventos aberto e já recebeu algo. */
    private var vivoLigado = false
    private var esperaCarregar: Job? = null

    // ---- dados (dentro do trinco) ----
    private val base = HashMap<Chave, Base>()
    private val pendentes = LinkedHashMap<Chave, Pendente>()
    private var cursor = 0L
    private var ultimoTs = 0L
    private var trabalhoAtivo: Job? = null
    private var ultimoErro: String? = null

    // ---- gravação (dentro do trinco) ----
    private var pendentesSujos = false
    private val diarioFila = ArrayList<DocGuardado>()
    private var cursorSujo = false
    private var compactarJa = false
    private var trabalhoGravar: Job? = null

    private val vRotinas = Vista<Rotina>(Documentos.ROTINAS, { it.id }, Comparator { a, b ->
        a.ordem.compareTo(b.ordem).takeIf { it != 0 } ?: collator.compare(a.nome, b.nome).takeIf { it != 0 } ?: a.id.compareTo(b.id)
    }) { e, l -> e.copy(rotinas = l) }
    private val vTreinos = Vista<Treino>(Documentos.TREINOS, { it.id }, Comparator { a, b ->
        b.inicio.compareTo(a.inicio).takeIf { it != 0 } ?: a.id.compareTo(b.id)
    }) { e, l -> e.copy(treinos = l) }
    private val vExercicios = Vista<Exercicio>(Documentos.EXERCICIOS, { it.id }, Comparator { a, b ->
        collator.compare(a.nome, b.nome).takeIf { it != 0 } ?: a.id.compareTo(b.id)
    }) { e, l -> e.copy(exercicios = l) }
    private val vMedidas = Vista<Medida>(Documentos.MEDIDAS, { it.id }, Comparator { a, b ->
        a.data.compareTo(b.data).takeIf { it != 0 } ?: a.id.compareTo(b.id)
    }) { e, l -> e.copy(medidas = l) }
    private val vistas: Map<String, Vista<*>> = listOf(vRotinas, vTreinos, vExercicios, vMedidas).associateBy { it.colecao }

    init {
        escopo.launch(io) {
            for (x in pedidos) sincronizar(doVivo = false)
        }
        // Sessão já ativa ao criar (app aberta com sessão guardada): fica já com a conta, para que nenhuma escrita
        // feita antes de o fluxo da sessão ser recolhido seja recusada.
        (sessao.value as? Sessao.Ativa)?.conta?.uid?.let { u ->
            val ger = synchronized(trinco) {
                uid = u
                geracao++
                _ligacao.value = Ligacao.A_LIGAR
                geracao
            }
            escopo.launch { carregar(ger) }
        }
        escopo.launch {
            sessao.map { (it as? Sessao.Ativa)?.conta?.uid }.distinctUntilChanged().collect { trocarConta(it) }
        }
    }

    // =====================================================================================================
    // API pública extra
    // =====================================================================================================

    /**
     * A app está visível (true) ou foi para segundo plano (false). Em primeiro plano mantém a ligação ao vivo;
     * em segundo plano fecha-a (sem gastar bateria). Chamar também [descarregar] ao ir para segundo plano.
     */
    fun emPrimeiroPlano(sim: Boolean) {
        synchronized(trinco) {
            primeiroPlano = sim
            if (sim) iniciarVivo() else {
                vivo?.cancel()
                vivo = null
                vivoLigado = false
            }
        }
    }

    /**
     * Grava já no armazenamento local o que estiver por gravar e envia já o treino em curso que esteja à espera
     * do atraso. Não bloqueia. Chamar quando a app vai para segundo plano (o processo pode ser morto a seguir).
     */
    fun descarregar() {
        synchronized(trinco) { prepararEnvioAtivo() }
        escopo.launch(io) { gravarAgora() }
        pedirSync()
    }

    /** Como [descarregar], mas espera que a gravação local termine. */
    suspend fun gravarJa() {
        synchronized(trinco) { prepararEnvioAtivo() }
        gravarAgora()
    }

    /** Nº de alterações locais por enviar (para diagnóstico / testes). */
    val porEnviar: Int get() = synchronized(trinco) { pendentes.size }

    /** Cursor `seq` atual (para diagnóstico / testes). */
    val cursorAtual: Long get() = synchronized(trinco) { cursor }

    override fun sincronizarAgora() {
        val acordou = synchronized(trinco) { vivo?.isActive == true }
        if (acordou) despertar.trySend(Unit)
        pedirSync()
    }

    // =====================================================================================================
    // DadosLocais
    // =====================================================================================================

    override suspend fun enviarPendentes(limiteMs: Long): Boolean {
        synchronized(trinco) { prepararEnvioAtivo() }
        val r = withTimeoutOrNull(limiteMs) { escopo.async(io) { sincronizar() }.await() }
        return r == Resultado.OK && synchronized(trinco) { pendentes.isEmpty() }
    }

    override suspend fun apagarDadosLocais() {
        val (u, ger) = gravacao.withLock {
            val r = synchronized(trinco) {
                limparMemoria()
                geracao++
                uid to geracao
            }
            withContext(NonCancellable + io) {
                try {
                    armazem.apagar()
                } catch (e: Exception) {
                    _erros.tryEmit(Mensagens.FICHEIRO_LOCAL + (e.message ?: e.javaClass.simpleName))
                }
            }
            r
        }
        if (u != null) carregar(ger)
    }

    // =====================================================================================================
    // Escritas (locais primeiro)
    // =====================================================================================================

    override fun gravarRotina(r: Rotina) = gravarDoc(Chave(Documentos.ROTINAS, r.id), r)
    override fun apagarRotina(id: String) = gravarDoc(Chave(Documentos.ROTINAS, id), null)

    override fun gravarRotinas(rs: List<Rotina>) {
        if (rs.isEmpty()) return
        val validas = rs.filter { Documentos.idValido(it.id) }
        if (validas.size != rs.size) erroIdInvalido()
        if (validas.isNotEmpty()) escrever(validas.map { Chave(Documentos.ROTINAS, it.id) to it })
    }

    override fun gravarTreino(t: Treino) = gravarDoc(Chave(Documentos.TREINOS, t.id), t)
    override fun apagarTreino(id: String) = gravarDoc(Chave(Documentos.TREINOS, id), null)
    override fun gravarExercicio(e: Exercicio) = gravarDoc(Chave(Documentos.EXERCICIOS, e.id), e)
    override fun gravarMedida(m: Medida) = gravarDoc(Chave(Documentos.MEDIDAS, m.id), m)
    override fun apagarMedida(id: String) = gravarDoc(Chave(Documentos.MEDIDAS, id), null)
    override fun gravarDefinicoes(d: Definicoes) = escrever(listOf(Documentos.GERAL to d))

    override fun gravarNotaEx(exId: String, texto: String?) {
        if (exId.isEmpty()) return
        editarNotas(mapOf(exId to Documentos.limparNota(texto)))
    }

    override fun gravarAtivo(t: Treino?) {
        if (t != null && !Documentos.idValido(t.id)) return erroIdInvalido()
        synchronized(trinco) {
            // Descartar (null) segue já; cada alteração do treino espera um pouco (agrupa toques seguidos).
            escrever(listOf(Documentos.ATIVO to t), prontos = t == null)
            trabalhoAtivo?.cancel()
            trabalhoAtivo = null
            if (pendentes[Documentos.ATIVO]?.pronto == false) {
                val ger = geracao
                trabalhoAtivo = escopo.launch {
                    delay(config.atrasoAtivoMs)
                    synchronized(trinco) {
                        if (ger == geracao) prepararEnvioAtivo()
                    }
                }
            }
        }
    }

    override fun terminarAtivo(treino: Treino, rotina: Rotina?) {
        if (!Documentos.idValido(treino.id) || (rotina != null && !Documentos.idValido(rotina.id))) return erroIdInvalido()
        synchronized(trinco) {
            trabalhoAtivo?.cancel()
            trabalhoAtivo = null
            val itens = ArrayList<Pair<Chave, Any?>>(3)
            itens += Chave(Documentos.TREINOS, treino.id) to treino
            itens += Documentos.ATIVO to null
            if (rotina != null) itens += Chave(Documentos.ROTINAS, rotina.id) to rotina
            escrever(itens, ignorarIguais = false)
        }
    }

    override suspend fun importar(pacote: Pacote): Int {
        val itens: List<Pair<Chave, Any?>> = withContext(calculo) {
            buildList {
                pacote.rotinas.filter { Documentos.idValido(it.id) }.forEach { add(Chave(Documentos.ROTINAS, it.id) to it) }
                pacote.treinos.filter { Documentos.idValido(it.id) }.forEach { add(Chave(Documentos.TREINOS, it.id) to it) }
                pacote.exercicios.filter { Documentos.idValido(it.id) && !it.id.startsWith("b-") }
                    .forEach { add(Chave(Documentos.EXERCICIOS, it.id) to it.copy(base = false)) }
                pacote.medidas.filter { Documentos.idValido(it.id) }.forEach { add(Chave(Documentos.MEDIDAS, it.id) to it) }
                pacote.def?.let { add(Documentos.GERAL to it) }
            }
        }
        val notas = pacote.notasEx.filterKeys { it.isNotEmpty() }
            .mapValues { Documentos.limparNota(it.value) }.filterValues { it != null }
        synchronized(trinco) {
            if (uid == null) throw IllegalStateException(Mensagens.NAO_GUARDOU + Mensagens.SEM_SESSAO)
        }
        if (itens.isNotEmpty()) escrever(itens)
        if (notas.isNotEmpty()) editarNotas(notas)
        gravarAgora()
        pedirSync()
        return itens.size + (if (notas.isNotEmpty()) 1 else 0)
    }

    private fun gravarDoc(k: Chave, valor: Any?) {
        if (!Documentos.idValido(k.id)) return erroIdInvalido()
        escrever(listOf(k to valor))
    }

    /**
     * Põe alterações na fila (todas com o mesmo `ts`) e aplica-as já ao estado.
     * @param prontos false só para o treino em curso (enviado depois do atraso).
     * @param ignorarIguais não enfileira documentos iguais ao que já se vê.
     */
    private fun escrever(itens: List<Pair<Chave, Any?>>, prontos: Boolean = true, ignorarIguais: Boolean = true) {
        synchronized(trinco) {
            if (uid == null) return erroSemSessao()
            if (!pronto) {
                adiadas += { escrever(itens, true, ignorarIguais) }
                return
            }
            val reais = if (ignorarIguais) itens.filter { (k, v) -> efetivo(k) != v } else itens
            if (reais.isEmpty()) return
            val ts = proximoTs(reais.map { it.first })
            for ((k, v) in reais) {
                val dados = v?.let { Documentos.codificar(k, it) }
                pendentes.remove(k)
                pendentes[k] = Pendente(k, ts, v == null, dados, null, v, prontos)
            }
            pendentesSujos = true
            atualizarVista(reais.map { it.first })
            agendarGravacao()
            if (prontos) pedirSync()
        }
    }

    /** Altera notas fixas (exId → texto, ou null para apagar), juntando às alterações já na fila. */
    private fun editarNotas(edicoes: Map<String, String?>) {
        synchronized(trinco) {
            if (uid == null) return erroSemSessao()
            if (!pronto) {
                adiadas += { editarNotas(edicoes) }
                return
            }
            val atuais = notasEfetivas()
            val reais = edicoes.filter { (k, v) -> atuais[k] != v }
            if (reais.isEmpty()) return
            val k = Documentos.NOTAS
            val juntas = HashMap<String, String?>(pendentes[k]?.notas ?: emptyMap())
            juntas.putAll(reais)
            val ts = proximoTs(listOf(k))
            pendentes.remove(k)
            pendentes[k] = Pendente(k, ts, false, null, juntas, null, true)
            pendentesSujos = true
            atualizarVista(listOf(k))
            agendarGravacao()
            pedirSync()
        }
    }

    /** Dentro do trinco: o treino em curso à espera do atraso fica pronto a enviar. */
    private fun prepararEnvioAtivo() {
        trabalhoAtivo?.cancel()
        trabalhoAtivo = null
        val p = pendentes[Documentos.ATIVO] ?: return
        if (!p.pronto) {
            pendentes[Documentos.ATIVO] = p.copy(pronto = true)
            pedirSync()
        }
    }

    /** Dentro do trinco: `ts` para uma edição — hora atual, mas sempre maior que tudo o que se conhece. */
    private fun proximoTs(chaves: Collection<Chave>): Long {
        var t = maxOf(relogio(), ultimoTs + 1)
        for (k in chaves) {
            base[k]?.let { if (it.ts >= t) t = it.ts + 1 }
            pendentes[k]?.let { if (it.ts >= t) t = it.ts + 1 }
        }
        ultimoTs = t
        return t
    }

    private fun erroIdInvalido() {
        _erros.tryEmit(Mensagens.NAO_GUARDOU + Mensagens.ID_INVALIDO)
    }

    private fun erroSemSessao() {
        _erros.tryEmit(Mensagens.NAO_GUARDOU + Mensagens.SEM_SESSAO)
    }

    private fun pedirSync() {
        pedidos.trySend(Unit)
    }

    // =====================================================================================================
    // Estado visível
    // =====================================================================================================

    /** Dentro do trinco: valor visível de um documento (pendente, senão base). */
    private fun efetivo(k: Chave): Any? {
        if (k == Documentos.NOTAS) return notasEfetivas()
        val p = pendentes[k]
        if (p != null) return if (p.apagado) null else p.valor
        val b = base[k] ?: return null
        return if (b.apagado) null else b.valor
    }

    /** Dentro do trinco: notas da base com as alterações da fila por cima. */
    private fun notasEfetivas(): Map<String, String> {
        @Suppress("UNCHECKED_CAST")
        val daBase = base[Documentos.NOTAS]?.takeUnless { it.apagado }?.valor as? Map<String, String> ?: emptyMap()
        val ed = pendentes[Documentos.NOTAS]?.notas ?: return daBase
        if (ed.isEmpty()) return daBase
        val r = HashMap(daBase)
        for ((k, v) in ed) if (v == null) r.remove(k) else r[k] = v
        return r
    }

    /** Dentro do trinco: recalcula o que se vê para estes documentos e publica um novo [Estado] se algo mudou. */
    private fun atualizarVista(chaves: Collection<Chave>) {
        var e = _estado.value
        val porColecao = HashMap<String, HashMap<String, Any?>>()
        var tocouAtivo = false
        var tocouDef = false
        var tocouNotas = false
        for (k in chaves) {
            when (k.colecao) {
                Documentos.DEFINICOES -> when (k.id) {
                    Documentos.ID_GERAL -> tocouDef = true
                    Documentos.ID_NOTAS -> tocouNotas = true
                }
                Documentos.ESTADO -> if (k.id == Documentos.ID_ATIVO) tocouAtivo = true
                else -> if (k.colecao in vistas) porColecao.getOrPut(k.colecao) { HashMap() }[k.id] = efetivo(k)
            }
        }
        for ((c, m) in porColecao) {
            val v = vistas.getValue(c)
            if (v.aplicar(m)) e = v.noEstado(e)
        }
        if (Documentos.TREINOS in porColecao) tocouAtivo = true
        if (tocouDef) {
            val d = efetivo(Documentos.GERAL) as? Definicoes ?: Definicoes()
            if (d != e.def) e = e.copy(def = d)
        }
        if (tocouNotas) {
            val n = notasEfetivas()
            if (n != e.notasEx) e = e.copy(notasEx = n)
        }
        if (tocouAtivo) {
            val a = ativoVisivel()
            if (a != e.ativo) e = e.copy(ativo = a)
        }
        if (e !== _estado.value) _estado.value = e
    }

    /** Dentro do trinco: o treino em curso, exceto se já estiver terminado (id em `treinos`). */
    private fun ativoVisivel(): Treino? =
        (efetivo(Documentos.ATIVO) as? Treino)?.takeUnless { vTreinos.mapa.containsKey(it.id) }

    /** Dentro do trinco: reconstrói todas as vistas a partir da base e da fila (ao carregar). */
    private fun reconstruirVista() {
        val porColecao = HashMap<String, HashMap<String, Any?>>()
        for (k in base.keys) if (k.colecao in vistas) porColecao.getOrPut(k.colecao) { HashMap() }[k.id] = null
        for (k in pendentes.keys) if (k.colecao in vistas) porColecao.getOrPut(k.colecao) { HashMap() }[k.id] = null
        var e = Estado(carregado = carregado)
        for (v in vistas.values) {
            v.limpar()
            val m = porColecao[v.colecao] ?: continue
            for (id in m.keys) m[id] = efetivo(Chave(v.colecao, id))
            v.aplicar(m)
            e = v.noEstado(e)
        }
        e = e.copy(
            def = efetivo(Documentos.GERAL) as? Definicoes ?: Definicoes(),
            notasEx = notasEfetivas(),
            ativo = ativoVisivel(),
        )
        _estado.value = e
    }

    private fun marcarCarregado(ger: Long) {
        synchronized(trinco) {
            if (ger != geracao || !pronto || carregado) return
            carregado = true
            esperaCarregar?.cancel()
            esperaCarregar = null
            _estado.value = _estado.value.copy(carregado = true)
        }
    }

    // =====================================================================================================
    // Sessão e carregamento
    // =====================================================================================================

    private suspend fun trocarConta(novo: String?) {
        val ger = gravacao.withLock {
            val (g, instantaneo) = synchronized(trinco) {
                if (novo == uid) return
                val inst = recolher(false)
                limparMemoria()
                geracao++
                uid = novo
                _ligacao.value = if (novo == null) Ligacao.SEM_LIGACAO else Ligacao.A_LIGAR
                geracao to inst
            }
            if (instantaneo != null) withContext(NonCancellable + io) { escreverInstantaneo(instantaneo) }
            g
        }
        if (novo != null) carregar(ger)
    }

    /** Dentro do trinco: esquece tudo o que está em memória (o disco fica). */
    private fun limparMemoria() {
        vivo?.cancel(); vivo = null
        vivoLigado = false
        trabalhoAtivo?.cancel(); trabalhoAtivo = null
        esperaCarregar?.cancel(); esperaCarregar = null
        pronto = false
        carregado = false
        adiadas.clear()
        base.clear()
        pendentes.clear()
        cursor = 0L
        ultimoErro = null
        pendentesSujos = false
        diarioFila.clear()
        cursorSujo = false
        compactarJa = false
        vistas.values.forEach { it.limpar() }
        _estado.value = Estado()
    }

    /** Lê os dados locais e instala-os (se a sessão não tiver mudado entretanto). */
    private suspend fun carregar(ger: Long) {
        val lidos = gravacao.withLock {
            if (synchronized(trinco) { ger != geracao }) return
            withContext(io) {
                try {
                    armazem.ler()
                } catch (e: Exception) {
                    DadosGuardados()
                }
            }
        }
        val docs = withContext(calculo) {
            lidos.docs.map { d ->
                val k = Chave(d.colecao, d.id)
                val valor = if (d.apagado || d.dados == null) null else Documentos.descodificar(k, d.dados)
                k to Base(d.ts, d.apagado || d.dados == null, valor, if (valor == null && !d.apagado) d.dados else null)
            }
        }
        val fila = withContext(calculo) {
            lidos.pendentes.mapNotNull { p ->
                if (p.colecao !in Documentos.COLECOES || !Documentos.idValido(p.id)) return@mapNotNull null
                val k = Chave(p.colecao, p.id)
                val valor = if (p.apagado || p.dados == null) null else Documentos.descodificar(k, p.dados)
                if (!p.apagado && p.notas == null && valor == null) return@mapNotNull null
                Pendente(k, p.ts, p.apagado, if (p.apagado) null else p.dados, p.notas, valor, true)
            }
        }
        synchronized(trinco) {
            if (ger != geracao) return
            for ((k, b) in docs) base[k] = b
            cursor = lidos.cursor
            for (p in fila) {
                val b = base[p.chave]
                // Já ultrapassado por uma versão confirmada (ex.: corte entre gravar a base e gravar a fila).
                if (b != null && p.notas == null && p.ts <= b.ts) {
                    pendentesSujos = true
                    continue
                }
                pendentes[p.chave] = p
                if (p.ts > ultimoTs) ultimoTs = p.ts
            }
            pronto = true
            carregado = base.isNotEmpty() || cursor > 0 || pendentes.isNotEmpty()
            reconstruirVista()
            val repor = ArrayList(adiadas)
            adiadas.clear()
            repor.forEach { it() }
            if (!carregado) {
                esperaCarregar = escopo.launch {
                    delay(config.esperaCarregarMs)
                    marcarCarregado(ger)
                }
            }
            if (pendentesSujos) agendarGravacao()
            pedirSync()
            iniciarVivo()
        }
    }

    // =====================================================================================================
    // Sincronização
    // =====================================================================================================

    private enum class Resultado { OK, SEM_LIGACAO, EXPIROU, ERRO, SEM_SESSAO }

    /** A sessão mudou a meio de uma sincronização: o resultado é deitado fora. */
    private class Abandonada : Exception()

    /**
     * Uma sincronização completa (envia tudo o que está pronto e recebe tudo o que há de novo).
     * @param doVivo chamada pelo ciclo ao vivo (que trata ele próprio das falhas de rede).
     */
    private suspend fun sincronizar(doVivo: Boolean = false): Resultado = mutexSync.withLock {
        val (ger, tok) = synchronized(trinco) {
            if (uid == null || !pronto) return@withLock Resultado.SEM_SESSAO
            geracao to token()
        }
        if (tok == null) return@withLock Resultado.SEM_SESSAO
        try {
            executarSync(ger, tok)
            marcarCarregado(ger)
            synchronized(trinco) {
                if (ger == geracao) {
                    ultimoErro = null
                    _ligacao.value = Ligacao.LIGADO
                }
            }
            Resultado.OK
        } catch (e: CancellationException) {
            throw e
        } catch (e: Abandonada) {
            Resultado.SEM_SESSAO
        } catch (e: SessaoExpirada) {
            aoExpirar(tok)
            Resultado.EXPIROU
        } catch (e: SemLigacao) {
            synchronized(trinco) {
                if (ger == geracao) {
                    _ligacao.value = Ligacao.SEM_LIGACAO
                    // O canal ao vivo ainda parece aberto mas a rede foi-se (ex.: mudou de Wi-Fi para dados móveis e o
                    // Tailscale caiu): recomeçar o ciclo, que pede para ligar a rede e volta a tentar depressa, em vez
                    // de esperar que a leitura do canal expire.
                    if (!doVivo && vivoLigado) {
                        vivoLigado = false
                        vivo?.cancel()
                        vivo = null
                        iniciarVivo()
                    }
                }
            }
            marcarCarregado(ger)
            Resultado.SEM_LIGACAO
        } catch (e: Exception) {
            erroUmaVez(ger, Mensagens.NAO_SINCRONIZOU + (e.message ?: e.javaClass.simpleName))
            marcarCarregado(ger)
            Resultado.ERRO
        }
    }

    private fun erroUmaVez(ger: Long, msg: String) {
        synchronized(trinco) {
            if (ger != geracao || msg == ultimoErro) return
            ultimoErro = msg
        }
        _erros.tryEmit(msg)
    }

    private fun verificar(ger: Long) {
        if (ger != geracao) throw Abandonada()
    }

    /**
     * O que foi enviado numa ronda de sincronização.
     * @property enviados chave → ts enviado (não se reenvia na mesma ronda).
     * @property porConfirmar só quando o servidor não manda `rejeitadas`: enviados cujo eco ainda não chegou.
     */
    private class Ronda {
        val enviados = HashMap<Chave, Long>()
        val porConfirmar = HashMap<Chave, Long>()
    }

    private suspend fun executarSync(ger: Long, tok: String) {
        val ronda = Ronda()
        val porConfirmar = ronda.porConfirmar
        var mais = true
        var primeiro = true
        // Notas fixas por enviar: receber primeiro, para juntar as chaves às do servidor mais recente.
        if (synchronized(trinco) { pendentes[Documentos.NOTAS]?.pronto == true }) {
            do mais = enviarEAplicar(ger, tok, emptyList(), ronda) while (mais)
            primeiro = false
        }
        while (true) {
            val lote = synchronized(trinco) {
                verificar(ger)
                escolherLote(ronda.enviados)
            }
            if (lote.isEmpty() && !mais && !primeiro) break
            primeiro = false
            mais = enviarEAplicar(ger, tok, lote, ronda)
        }
        // Servidor sem lista de rejeitadas: o que foi enviado e não voltou no eco foi recusado.
        synchronized(trinco) {
            verificar(ger)
            val mudadas = ArrayList<Chave>()
            for ((k, ts) in porConfirmar) {
                val p = pendentes[k] ?: continue
                if (p.ts == ts) {
                    rejeitar(p, null)
                    mudadas += k
                }
            }
            if (mudadas.isNotEmpty()) {
                atualizarVista(mudadas)
                agendarGravacao()
            }
        }
    }

    /** Uma entrada da fila tirada para enviar. */
    private class Envio(val chave: Chave, val ts: Long, val apagado: Boolean, val dados: JsonObject?) {
        fun json(): String = JsonObject(
            buildMap {
                put("colecao", JsonPrimitive(chave.colecao))
                put("id", JsonPrimitive(chave.id))
                put("ts", JsonPrimitive(ts))
                put("apagado", JsonPrimitive(apagado))
                if (!apagado && dados != null) put("dados", dados)
            },
        ).toString()
    }

    /** Dentro do trinco: até [ConfigSync.maxMudancasPedido] pendentes prontos ainda não enviados nesta ronda. */
    private fun escolherLote(enviados: Map<Chave, Long>): List<Envio> {
        val r = ArrayList<Envio>()
        for (p in pendentes.values) {
            if (r.size >= config.maxMudancasPedido) break
            if (!p.pronto || enviados[p.chave] == p.ts) continue
            val dados = when {
                p.apagado -> null
                p.notas != null -> Documentos.notasParaJson(notasEfetivas())
                else -> p.dados
            }
            r += Envio(p.chave, p.ts, p.apagado, dados)
        }
        return r
    }

    /**
     * Envia [lote] (pode ser vazio: só receber) e aplica a resposta. Devolve `mais` (há mais por receber).
     * Um lote recusado com 400/413 é partido ao meio; um documento sozinho recusado sai da fila com o erro.
     */
    private suspend fun enviarEAplicar(ger: Long, tok: String, lote: List<Envio>, ronda: Ronda): Boolean {
        val textos = withContext(calculo) { lote.map { it.json() } }
        var n = 0
        var bytes = 0L
        while (n < textos.size && (n == 0 || bytes + textos[n].length <= config.maxBytesPedido)) {
            bytes += textos[n].length + 1
            n++
        }
        val enviar = lote.subList(0, n)
        val desde = synchronized(trinco) { verificar(ger); cursor }
        val corpo = buildString(bytes.toInt().coerceAtMost(Int.MAX_VALUE - 64) + 64) {
            append("{\"desde\":").append(desde).append(",\"mudancas\":[")
            for (i in 0 until n) {
                if (i > 0) append(',')
                append(textos[i])
            }
            append("]}")
        }
        val json = try {
            transporte.pedir("POST", "/api/sync", corpo, tok)
        } catch (e: ErroServidor) {
            if ((e.estado == 400 || e.estado == 413) && enviar.isNotEmpty()) {
                if (enviar.size == 1) {
                    synchronized(trinco) {
                        verificar(ger)
                        val p = pendentes[enviar[0].chave]
                        if (p != null && p.ts == enviar[0].ts) {
                            rejeitar(p, e.message)
                            atualizarVista(listOf(p.chave))
                            agendarGravacao()
                        }
                    }
                    return true
                }
                val meio = enviar.size / 2
                enviarEAplicar(ger, tok, enviar.subList(0, meio), ronda)
                return enviarEAplicar(ger, tok, enviar.subList(meio, enviar.size), ronda)
            }
            throw e
        }
        val (resposta, valores) = withContext(calculo) {
            val r = Documentos.lerRespostaSync(json)
            r to r.mudancas.map { m -> if (m.apagado || m.dados == null) null else Documentos.descodificar(m.chave, m.dados) }
        }
        for (e in enviar) {
            ronda.enviados[e.chave] = e.ts
            if (resposta.rejeitadas == null) ronda.porConfirmar[e.chave] = e.ts
        }
        return synchronized(trinco) {
            verificar(ger)
            aplicarRemotas(resposta, valores, ronda.porConfirmar)
            val mudadas = ArrayList<Chave>()
            resposta.rejeitadas?.forEach { k ->
                val ts = ronda.enviados[k] ?: return@forEach
                val p = pendentes[k]
                if (p != null && p.ts == ts && enviar.any { it.chave == k }) {
                    rejeitar(p, null)
                    mudadas += k
                }
            }
            if (mudadas.isNotEmpty()) atualizarVista(mudadas)
            when {
                resposta.seq < desde -> {
                    // O servidor tem menos do que já recebemos (cópia reposta): ele próprio recomeça do zero e manda
                    // tudo; o cursor acompanha-o.
                    cursor = resposta.seq
                    cursorSujo = true
                    agendarGravacao()
                    resposta.mais
                }
                enviar.isNotEmpty() && resposta.aplicadas > 0 && resposta.seq <= desde -> {
                    // Gravou, mas o contador não passou do nosso cursor: o contador do servidor andou para trás.
                    // Receber tudo de novo (os ecos vêm aí e confirmam o que foi enviado).
                    cursor = 0L
                    cursorSujo = true
                    agendarGravacao()
                    true
                }
                else -> resposta.mais
            }
        }
    }

    /** Dentro do trinco: aplica documentos recebidos (base + resolução com a fila). */
    private fun aplicarRemotas(r: RespostaSync, valores: List<Any?>, porConfirmar: MutableMap<Chave, Long>) {
        val mudadas = LinkedHashSet<Chave>()
        for ((i, m) in r.mudancas.withIndex()) {
            val k = m.chave
            val valor = valores[i]
            val antes = base[k]
            base[k] = Base(m.ts, m.apagado, valor, if (valor == null && !m.apagado) m.dados else null)
            diarioFila += DocGuardado(k.colecao, k.id, m.ts, m.apagado, m.dados)
            if (porConfirmar[k] == m.ts) porConfirmar.remove(k)
            val p = pendentes[k]
            if (p != null) {
                if (p.notas != null) juntarNotas(p, antes, m, valor)
                else if (p.ts <= m.ts) {
                    pendentes.remove(k)
                    pendentesSujos = true
                }
            }
            // Treino terminado noutro telemóvel: o treino em curso local com o mesmo id deixa de existir.
            if (k.colecao == Documentos.TREINOS && !m.apagado) {
                val pa = pendentes[Documentos.ATIVO]
                if (pa != null && !pa.apagado && (pa.valor as? Treino)?.id == k.id) {
                    pendentes.remove(Documentos.ATIVO)
                    trabalhoAtivo?.cancel()
                    trabalhoAtivo = null
                    pendentesSujos = true
                    mudadas += Documentos.ATIVO
                }
            }
            mudadas += k
        }
        if (r.seq > cursor) cursor = r.seq
        cursorSujo = true
        if (mudadas.isNotEmpty()) atualizarVista(mudadas)
        agendarGravacao()
    }

    /**
     * Dentro do trinco: chegou uma versão de `notas-ex`. Junção a três: as chaves que o servidor mudou (em relação à
     * base anterior) ou que já têm o nosso valor saem da fila; as outras ficam e são reenviadas com `ts` novo.
     */
    private fun juntarNotas(p: Pendente, antes: Base?, m: MudancaRemota, valor: Any?) {
        if (p.ts > m.ts) return
        @Suppress("UNCHECKED_CAST")
        val antigo = antes?.takeUnless { it.apagado }?.valor as? Map<String, String> ?: emptyMap()
        @Suppress("UNCHECKED_CAST")
        val novo = (if (m.apagado) null else valor as? Map<String, String>) ?: emptyMap()
        val restantes = p.notas.orEmpty().filter { (k, v) -> novo[k] == antigo[k] && novo[k] != v }
        pendentesSujos = true
        if (restantes.isEmpty()) {
            pendentes.remove(p.chave)
        } else {
            pendentes[p.chave] = p.copy(ts = proximoTs(listOf(p.chave)), notas = restantes)
        }
    }

    /** Dentro do trinco: tira da fila uma escrita recusada e avisa (exceto o treino em curso). */
    private fun rejeitar(p: Pendente, motivo: String?) {
        pendentes.remove(p.chave)
        pendentesSujos = true
        if (p.chave.colecao != Documentos.ESTADO) _erros.tryEmit(Mensagens.NAO_GUARDOU + (motivo ?: Mensagens.RECUSADA))
    }

    // =====================================================================================================
    // Ao vivo
    // =====================================================================================================

    /** Dentro do trinco. */
    private fun iniciarVivo() {
        if (uid == null || !pronto || !primeiroPlano || vivo?.isActive == true) return
        val ger = geracao
        vivo = escopo.launch(io) { cicloVivo(ger) }
    }

    private fun mesma(ger: Long) = synchronized(trinco) { ger == geracao }

    /** Sincroniza num trabalho à parte: cancelar o ciclo ao vivo não interrompe uma sincronização a meio. */
    private suspend fun sincronizarSemInterromper(): Resultado = escopo.async(io) { sincronizar(doVivo = true) }.await()

    private class Parar : Exception()

    private suspend fun cicloVivo(ger: Long) {
        var espera = config.esperaMinMs
        var rapidas = 0
        while (mesma(ger)) {
            if (_ligacao.value != Ligacao.LIGADO) _ligacao.value = Ligacao.A_LIGAR
            when (sincronizarSemInterromper()) {
                Resultado.EXPIROU, Resultado.SEM_SESSAO -> return
                Resultado.SEM_LIGACAO -> if (ligador?.tentar() == true) rapidas = config.tentativasRapidas
                Resultado.OK, Resultado.ERRO -> {
                    val tok = token() ?: return
                    try {
                        transporte.eventos("/api/eventos", tok).collect { dados ->
                            espera = config.esperaMinMs
                            rapidas = 0
                            synchronized(trinco) { if (ger == geracao) vivoLigado = true }
                            val seq = Documentos.lerSeqEvento(dados)
                            if (seq == null || seq > cursorAtual) {
                                val r = sincronizarSemInterromper()
                                if (r == Resultado.EXPIROU || r == Resultado.SEM_SESSAO) throw Parar()
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Parar) {
                        return
                    } catch (e: SessaoExpirada) {
                        aoExpirar(tok)
                        return
                    } catch (e: Exception) {
                        // Canal caiu (ou o servidor não tem /api/eventos): volta a tentar; a sincronização seguinte
                        // decide o estado da ligação.
                    } finally {
                        synchronized(trinco) { if (ger == geracao) vivoLigado = false }
                    }
                }
            }
            val d = if (rapidas > 0) {
                rapidas--
                config.esperaRapidaMs
            } else {
                espera.also { espera = minOf(espera * 2, config.esperaMaxMs) }
            }
            withTimeoutOrNull(d) { despertar.receive() }
        }
    }

    // =====================================================================================================
    // Gravação local
    // =====================================================================================================

    /** Instantâneo do que há por gravar. */
    private class Gravacao(
        val pendentes: List<PendenteGuardado>?,
        val diario: List<DocGuardado>?,
        val compactar: List<Pair<Chave, Base>>?,
        val cursor: Long,
    )

    /** Dentro do trinco: agenda uma gravação (no máx. uma a cada [ConfigSync.atrasoGravarMs]). */
    private fun agendarGravacao() {
        if (trabalhoGravar?.isActive == true) return
        trabalhoGravar = escopo.launch(io) {
            delay(config.atrasoGravarMs)
            gravarAgora()
        }
    }

    /** Grava já o que houver (serializado com as outras gravações; nunca é interrompido a meio). */
    private suspend fun gravarAgora() {
        withContext(NonCancellable + io) {
            gravacao.withLock {
                val compactar = try {
                    armazem.precisaCompactar()
                } catch (e: Exception) {
                    false
                }
                val g = synchronized(trinco) { recolher(compactar) } ?: return@withLock
                escreverInstantaneo(g)
            }
        }
    }

    /** Dentro do trinco: tira o instantâneo do que está sujo e limpa as marcas. */
    private fun recolher(compactar: Boolean): Gravacao? {
        val comp = (compactar || compactarJa || diarioFila.size > LIMITE_DIARIO_LOTE) && (diarioFila.isNotEmpty() || cursorSujo || compactarJa)
        val pend = if (pendentesSujos) pendentes.values.map { it.guardado() } else null
        val diario = if (!comp && (diarioFila.isNotEmpty() || cursorSujo)) ArrayList(diarioFila) else null
        val docs = if (comp) base.entries.map { it.key to it.value } else null
        if (pend == null && diario == null && docs == null) return null
        pendentesSujos = false
        diarioFila.clear()
        cursorSujo = false
        compactarJa = false
        return Gravacao(pend, diario, docs, cursor)
    }

    /** Escreve um instantâneo: primeiro a base, depois a fila (ver ordem segura na documentação da classe). */
    private fun escreverInstantaneo(g: Gravacao) {
        try {
            if (g.compactar != null) {
                armazem.reescrever(g.compactar.asSequence().map { (k, b) -> b.guardado(k) }, g.cursor)
            } else if (g.diario != null) {
                armazem.acrescentar(g.diario, g.cursor)
            }
            if (g.pendentes != null) armazem.gravarPendentes(g.pendentes)
        } catch (e: Exception) {
            synchronized(trinco) {
                // Na próxima: reescrever tudo (o diário perdido fica incluído) e a fila inteira.
                compactarJa = true
                pendentesSujos = true
            }
            _erros.tryEmit(Mensagens.FICHEIRO_LOCAL + (e.message ?: e.javaClass.simpleName))
        }
    }

    // =====================================================================================================
    // Tipos internos
    // =====================================================================================================

    /** Versão confirmada de um documento. [bruto] só existe se [valor] não se conseguiu descodificar. */
    private class Base(val ts: Long, val apagado: Boolean, val valor: Any?, val bruto: JsonObject?) {
        fun guardado(k: Chave): DocGuardado {
            val dados = when {
                apagado -> null
                valor != null -> Documentos.codificar(k, valor)
                else -> bruto
            }
            return DocGuardado(k.colecao, k.id, ts, apagado || dados == null, dados)
        }
    }

    /** Entrada da fila. [valor] é o modelo (para o estado visível); [pronto] = pode ser enviado. */
    private data class Pendente(
        val chave: Chave,
        val ts: Long,
        val apagado: Boolean,
        val dados: JsonObject?,
        val notas: Map<String, String?>?,
        val valor: Any?,
        val pronto: Boolean,
    ) {
        fun guardado() = PendenteGuardado(chave.colecao, chave.id, ts, apagado, dados, notas)
    }

    /**
     * Lista ordenada de uma coleção, atualizada por inserção (poucas mudanças) ou reordenada (muitas).
     * Só usada dentro do trinco.
     */
    private class Vista<T : Any>(
        val colecao: String,
        val idDe: (T) -> String,
        val ordem: Comparator<T>,
        val juntar: (Estado, List<T>) -> Estado,
    ) {
        val mapa = HashMap<String, T>()
        var lista: List<T> = emptyList()
            private set

        fun limpar() {
            mapa.clear()
            lista = emptyList()
        }

        fun noEstado(e: Estado): Estado = juntar(e, lista)

        /** Aplica (id → novo valor, ou null para retirar). Devolve true se a lista mudou. */
        @Suppress("UNCHECKED_CAST")
        fun aplicar(m: Map<String, Any?>): Boolean {
            val reais = ArrayList<Pair<T?, T?>>()
            for ((id, n) in m) {
                val novo = n as? T
                val antigo = mapa[id]
                if (antigo == novo) continue
                reais += antigo to novo
                if (novo == null) mapa.remove(id) else mapa[id] = novo
            }
            if (reais.isEmpty()) return false
            if (reais.size > LIMITE_INCREMENTAL || lista.isEmpty()) {
                lista = Collections.unmodifiableList(mapa.values.sortedWith(ordem))
                return true
            }
            val nova = ArrayList(lista)
            for ((antigo, novo) in reais) {
                if (antigo != null) {
                    var i = Collections.binarySearch(nova, antigo, ordem)
                    if (i < 0 || idDe(nova[i]) != idDe(antigo)) {
                        val id = idDe(antigo)
                        i = nova.indexOfFirst { idDe(it) == id }
                    }
                    if (i >= 0) nova.removeAt(i)
                }
                if (novo != null) {
                    val i = Collections.binarySearch(nova, novo, ordem)
                    nova.add(if (i < 0) -i - 1 else i, novo)
                }
            }
            lista = Collections.unmodifiableList(nova)
            return true
        }
    }

    private companion object {
        /** Acima disto, reordenar tudo é mais barato do que inserir uma a uma. */
        const val LIMITE_INCREMENTAL = 32
        /** Acima disto (documentos recebidos de uma vez), reescrever a base em vez de acrescentar ao diário. */
        const val LIMITE_DIARIO_LOTE = 2_000
    }
}
