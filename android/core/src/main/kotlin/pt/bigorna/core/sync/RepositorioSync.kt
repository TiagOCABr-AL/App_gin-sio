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
import java.io.IOException

/** Ligação entre as contas e os dados locais (implementada por [RepositorioSync]). */
interface DadosLocais {
    /** Envia o que estiver por enviar, esperando no máximo [limiteMs]. true se ficou tudo confirmado. */
    suspend fun enviarPendentes(limiteMs: Long): Boolean

    /** Apaga os dados locais (base e fila de envio) e limpa o estado em memória. */
    suspend fun apagarDadosLocais()
}

/** Tempos e limites da sincronização (os valores por defeito são os da app). */
data class ConfigSync(
    /** Intervalo mínimo entre dois envios do treino em curso: o primeiro toque segue já, os seguintes juntam-se. */
    val intervaloAtivoMs: Long = 100,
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
 * Os dados e as regras (quem ganha, o que falta enviar, o que se vê) estão no [Motor], em Rust. Esta classe trata do que
 * depende da app: a sessão, a rede, os tempos e a publicação em [estado] logo a seguir a cada escrita.
 *
 * ## Envio
 * Cada alteração é aplicada logo e segue para o servidor no mesmo instante; o que se escrever enquanto um pedido está em
 * curso vai no seguinte. O treino em curso ([gravarAtivo]), que muda a cada toque, é enviado no máximo uma vez a cada
 * [ConfigSync.intervaloAtivoMs].
 *
 * ## Ao vivo
 * Com a app em primeiro plano ([emPrimeiroPlano]) mantém aberto `GET /api/eventos`. Os eventos trazem os próprios
 * documentos, que são aplicados sem mais nenhum pedido; se não trouxerem (servidor antigo, alteração muito grande) ou
 * faltar algum pelo meio, sincroniza. Religa com espera exponencial (1 s → 30 s). Sem ligação, pede ao [ligador] para
 * ligar a rede (Tailscale, no máx. 1×/min) e tenta de novo rapidamente algumas vezes.
 *
 * ## Persistência
 * As gravações no [armazem] são agrupadas (no máx. uma a cada [ConfigSync.atrasoGravarMs]); [descarregar] grava já
 * (chamar ao ir para segundo plano).
 *
 * ## Sessão
 * Segue [sessao]: com uma conta ativa carrega os dados locais (de forma assíncrona; escritas feitas entretanto são
 * aplicadas a seguir) e começa a sincronizar; sem sessão pára e limpa a memória (o disco fica, até
 * [apagarDadosLocais]). Um 401 chama [aoExpirar] com o token usado.
 *
 * Thread-safety: as funções públicas podem ser chamadas de qualquer thread. O estado interno é protegido por um
 * trinco; rede e disco correm fora dele.
 *
 * @param token sessão atual (Bearer), ou null.
 * @param escopo escopo com a vida da aplicação (atrasos, ciclo ao vivo, gravações).
 * @param relogio hora atual em ms (carimbos `ts`).
 */
class RepositorioSync(
    private val transporte: Transporte,
    private val armazem: ArmazemFicheiros,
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
    /** Um acesso ao [armazem] de cada vez. */
    private val gravacao = Mutex()
    private val pedidos = Channel<Unit>(Channel.CONFLATED)
    private val despertar = Channel<Unit>(Channel.CONFLATED)

    // ---- tudo dentro do trinco ----
    /** Muda a cada troca de conta: o que começou antes é deitado fora. */
    private var geracao = 0L
    private var uid: String? = null
    /** Null enquanto os dados locais não estiverem lidos. */
    private var motor: Motor? = null
    private val adiadas = ArrayList<() -> Unit>()
    private var primeiroPlano = false
    private var vivo: Job? = null
    /** O ciclo ao vivo tem o canal de eventos aberto e já recebeu algo. */
    private var vivoLigado = false
    private var esperaCarregar: Job? = null
    /** Corre enquanto não passar o intervalo desde o último envio do treino em curso. */
    private var esperaAtivo: Job? = null
    private var trabalhoGravar: Job? = null
    private var ultimoErro: String? = null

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
     * do intervalo. Não bloqueia. Chamar quando a app vai para segundo plano (o processo pode ser morto a seguir).
     */
    fun descarregar() {
        synchronized(trinco) { enviarAtivoJa() }
        escopo.launch(io) { gravarAgora() }
        pedirSync()
    }

    /** Nº de alterações locais por enviar (para diagnóstico / testes). */
    val porEnviar: Int get() = synchronized(trinco) { motor?.situacao()?.first ?: 0 }

    /** Cursor `seq` atual (para diagnóstico / testes). */
    val cursorAtual: Long get() = synchronized(trinco) { motor?.situacao()?.second ?: 0L }

    override fun sincronizarAgora() {
        val acordou = synchronized(trinco) { vivo?.isActive == true }
        if (acordou) despertar.trySend(Unit)
        pedirSync()
    }

    // =====================================================================================================
    // DadosLocais
    // =====================================================================================================

    override suspend fun enviarPendentes(limiteMs: Long): Boolean {
        synchronized(trinco) { enviarAtivoJa() }
        val r = withTimeoutOrNull(limiteMs) { escopo.async(io) { sincronizar() }.await() }
        return r == Resultado.OK && porEnviar == 0
    }

    override suspend fun apagarDadosLocais() {
        val (u, ger) = gravacao.withLock {
            val r = synchronized(trinco) {
                limparMemoria()
                uid to geracao
            }
            withContext(NonCancellable + io) {
                try {
                    armazem.apagar()
                } catch (e: IOException) {
                    _erros.tryEmit(Mensagens.FICHEIRO_LOCAL + e.message)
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
            val esperar = t != null && esperaAtivo?.isActive == true
            escrever(listOf(Documentos.ATIVO to t), prontos = !esperar)
            if (t == null) esperaAtivo?.cancel()
            else if (!esperar) {
                val ger = geracao
                esperaAtivo = escopo.launch {
                    do delay(config.intervaloAtivoMs) while (synchronized(trinco) { ger == geracao && enviarAtivo() })
                }
            }
        }
    }

    override fun terminarAtivo(treino: Treino, rotina: Rotina?) {
        if (!Documentos.idValido(treino.id) || (rotina != null && !Documentos.idValido(rotina.id))) return erroIdInvalido()
        synchronized(trinco) {
            esperaAtivo?.cancel()
            val itens = ArrayList<Pair<Chave, Any?>>(3)
            itens += Chave(Documentos.TREINOS, treino.id) to treino
            itens += Documentos.ATIVO to null
            if (rotina != null) itens += Chave(Documentos.ROTINAS, rotina.id) to rotina
            escrever(itens, ignorarIguais = false)
        }
    }

    override suspend fun importar(pacote: Pacote): Int = withContext(calculo) {
        val itens: List<Pair<Chave, Any?>> = buildList {
            pacote.rotinas.filter { Documentos.idValido(it.id) }.forEach { add(Chave(Documentos.ROTINAS, it.id) to it) }
            pacote.treinos.filter { Documentos.idValido(it.id) }.forEach { add(Chave(Documentos.TREINOS, it.id) to it) }
            pacote.exercicios.filter { Documentos.idValido(it.id) && !it.id.startsWith("b-") }
                .forEach { add(Chave(Documentos.EXERCICIOS, it.id) to it.copy(base = false)) }
            pacote.medidas.filter { Documentos.idValido(it.id) }.forEach { add(Chave(Documentos.MEDIDAS, it.id) to it) }
            pacote.def?.let { add(Documentos.GERAL to it) }
        }
        val notas = pacote.notasEx.filterKeys { it.isNotEmpty() }
            .mapValues { Documentos.limparNota(it.value) }.filterValues { it != null }
        synchronized(trinco) {
            if (uid == null) throw IllegalStateException(Mensagens.NAO_GUARDOU + Mensagens.SEM_SESSAO)
            if (itens.isNotEmpty()) escrever(itens)
            if (notas.isNotEmpty()) editarNotas(notas)
        }
        gravarAgora()
        itens.size + (if (notas.isNotEmpty()) 1 else 0)
    }

    private fun gravarDoc(k: Chave, valor: Any?) {
        if (!Documentos.idValido(k.id)) return erroIdInvalido()
        escrever(listOf(k to valor))
    }

    /**
     * Põe alterações na fila (todas com o mesmo `ts`) e aplica-as já ao estado.
     * @param prontos false só para o treino em curso, enquanto não passar o intervalo entre envios.
     * @param ignorarIguais não enfileira documentos iguais ao que já se vê.
     */
    private fun escrever(itens: List<Pair<Chave, Any?>>, prontos: Boolean = true, ignorarIguais: Boolean = true) =
        alterar { it.escrever(_estado.value, relogio(), itens, prontos, ignorarIguais) }

    /** Altera notas fixas (exId → texto, ou null para apagar), juntando às alterações já na fila. */
    private fun editarNotas(edicoes: Map<String, String?>) = alterar { it.notas(_estado.value, relogio(), edicoes) }

    /** Corre [f] no motor, ou assim que os dados locais estiverem lidos. */
    private fun alterar(f: (Motor) -> Efeitos) {
        synchronized(trinco) {
            val m = motor
            when {
                uid == null -> _erros.tryEmit(Mensagens.NAO_GUARDOU + Mensagens.SEM_SESSAO)
                m == null -> adiadas += { alterar(f) }
                else -> aplicar(f(m))
            }
        }
    }

    /** Dentro do trinco: publica o que mudou e trata do resto. */
    private fun aplicar(e: Efeitos) {
        if (e.estado !== _estado.value) _estado.value = e.estado
        for (motivo in e.recusadas) _erros.tryEmit(Mensagens.NAO_GUARDOU + (motivo ?: Mensagens.RECUSADA))
        if (e.gravar) agendarGravacao()
        if (e.sincronizar) pedirSync()
    }

    /** Dentro do trinco: envia o treino em curso que esteja à espera do intervalo. false se não havia nada à espera. */
    private fun enviarAtivo(): Boolean = (motor?.ativoPronto() == true).also { if (it) pedirSync() }

    private fun enviarAtivoJa() {
        esperaAtivo?.cancel()
        enviarAtivo()
    }

    private fun erroIdInvalido() {
        _erros.tryEmit(Mensagens.NAO_GUARDOU + Mensagens.ID_INVALIDO)
    }

    private fun pedirSync() {
        pedidos.trySend(Unit)
    }

    private fun marcarCarregado(ger: Long) {
        synchronized(trinco) {
            if (ger != geracao || motor == null || _estado.value.carregado) return
            esperaCarregar?.cancel()
            _estado.value = _estado.value.copy(carregado = true)
        }
    }

    // =====================================================================================================
    // Sessão e carregamento
    // =====================================================================================================

    private suspend fun trocarConta(novo: String?) {
        val ger = gravacao.withLock {
            val (anterior, g) = synchronized(trinco) {
                if (novo == uid) return
                val m = motor
                limparMemoria()
                uid = novo
                _ligacao.value = if (novo == null) Ligacao.SEM_LIGACAO else Ligacao.A_LIGAR
                m to geracao
            }
            if (anterior != null) gravar(anterior)
            g
        }
        if (novo != null) carregar(ger)
    }

    /** Dentro do trinco: esquece tudo o que está em memória (o disco fica). */
    private fun limparMemoria() {
        geracao++
        vivo?.cancel()
        vivo = null
        vivoLigado = false
        esperaAtivo?.cancel()
        esperaCarregar?.cancel()
        adiadas.clear()
        motor = null
        ultimoErro = null
        _estado.value = Estado()
    }

    /** Lê os dados locais e instala-os (se a sessão não tiver mudado entretanto). */
    private suspend fun carregar(ger: Long) {
        val lido = gravacao.withLock {
            if (!mesma(ger)) return
            withContext(io) { Motor.abrir(armazem) }
        }
        synchronized(trinco) {
            if (ger != geracao) return
            motor = lido.motor
            aplicar(lido.efeitos)
            if (!_estado.value.carregado) {
                esperaCarregar = escopo.launch {
                    delay(config.esperaCarregarMs)
                    marcarCarregado(ger)
                }
            }
            val repor = ArrayList(adiadas)
            adiadas.clear()
            repor.forEach { it() }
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
            if (motor == null) return@withLock Resultado.SEM_SESSAO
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

    /** Corre [f] no motor desta sessão, dentro do trinco. */
    private inline fun <T> noMotor(ger: Long, f: (Motor) -> T): T = synchronized(trinco) {
        f(motor?.takeIf { ger == geracao } ?: throw Abandonada())
    }

    private suspend fun executarSync(ger: Long, tok: String) {
        noMotor(ger) { it.comecarRonda(config.maxMudancasPedido, config.maxBytesPedido) }
        try {
            while (true) {
                val corpo = noMotor(ger) { m ->
                    val (corpo, e) = m.pedido(_estado.value)
                    aplicar(e)
                    // O que já tinha sido pedido fica satisfeito com este pedido ou com os seguintes desta ronda.
                    if (corpo != null) pedidos.tryReceive()
                    corpo
                } ?: return
                val texto = try {
                    transporte.pedirTexto("POST", "/api/sync", corpo, tok)
                } catch (e: ErroServidor) {
                    if (e.estado != 400 && e.estado != 413) throw e
                    noMotor(ger) { aplicar(it.recusado(_estado.value, e.message.orEmpty()) ?: throw e) }
                    continue
                }
                noMotor(ger) {
                    aplicar(it.resposta(_estado.value, relogio(), texto) ?: throw ErroServidor(200, Mensagens.RESPOSTA_INVALIDA))
                }
            }
        } finally {
            synchronized(trinco) { if (ger == geracao) motor?.largarRonda() }
        }
    }

    // =====================================================================================================
    // Ao vivo
    // =====================================================================================================

    /** Dentro do trinco. */
    private fun iniciarVivo() {
        if (motor == null || !primeiroPlano || vivo?.isActive == true) return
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
                        val caminho = "/api/eventos?dados=1&desde=$cursorAtual" + transporte.dispositivo?.let { "&disp=$it" }.orEmpty()
                        transporte.eventos(caminho, tok).collect { dados ->
                            espera = config.esperaMinMs
                            rapidas = 0
                            val aviso = noMotor(ger) { m ->
                                vivoLigado = true
                                m.evento(_estado.value, relogio(), dados).also { aplicar(it.second) }.first
                            }
                            if (aviso == Aviso.SINCRONIZAR) {
                                val r = sincronizarSemInterromper()
                                if (r == Resultado.EXPIROU || r == Resultado.SEM_SESSAO) throw Parar()
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Parar) {
                        return
                    } catch (e: Abandonada) {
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

    /** Dentro do trinco: agenda uma gravação (no máx. uma a cada [ConfigSync.atrasoGravarMs]). */
    private fun agendarGravacao() {
        if (trabalhoGravar?.isActive == true) return
        trabalhoGravar = escopo.launch(io) {
            delay(config.atrasoGravarMs)
            // O que mudar a partir daqui já pede outra gravação.
            synchronized(trinco) { trabalhoGravar = null }
            gravarAgora()
        }
    }

    /** Grava já o que houver. */
    private suspend fun gravarAgora() = withContext(NonCancellable) {
        gravacao.withLock { synchronized(trinco) { motor }?.let { gravar(it) } }
    }

    /** Com [gravacao] na mão; nunca é interrompida a meio. */
    private suspend fun gravar(m: Motor) = withContext(NonCancellable + io) {
        m.gravar(armazem)?.let { _erros.tryEmit(Mensagens.FICHEIRO_LOCAL + it) }
        Unit
    }
}
