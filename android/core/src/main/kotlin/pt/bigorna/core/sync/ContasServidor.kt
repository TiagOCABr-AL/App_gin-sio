package pt.bigorna.core.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pt.bigorna.core.dados.Contas
import pt.bigorna.core.dados.EstadoRegistos
import pt.bigorna.core.dados.JsonBigorna
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.modelo.Conta
import pt.bigorna.core.modelo.Perfil
import pt.bigorna.core.modelo.ResumoConta

/**
 * [Contas] no servidor de casa (`server.py`), com sessão por token (`Authorization: Bearer`).
 *
 * - **Arranque**: lê a sessão guardada ([ArmazemSessao]). Com token e conta guardados fica logo
 *   [Sessao.Ativa] (a app abre sem rede) e confirma a conta em segundo plano (`GET /api/conta`).
 * - **Entrar / criar conta**: `POST /api/entrar` / `/api/registar` com `"cliente": "android"` → token; depois
 *   `GET /api/conta`. Se os dados locais forem de outra conta, são apagados antes de entrar; se forem da mesma
 *   (ex.: depois de a sessão expirar) ficam, com a fila de envio, e nada se perde.
 * - **401 em qualquer pedido** (também os da sincronização, via [expirar]): [Sessao.SemSessao] com o aviso
 *   "Sessão expirada". Os dados locais ficam até [sair].
 * - **Sair**: tenta enviar o que falta (até 4 s), `POST /api/sair` (sem esperar pelo resultado), e apaga os dados
 *   locais.
 * - Sem ligação no ecrã de entrada, pede ao [ligador] para ligar a rede (Tailscale).
 *
 * As mensagens de erro são as do servidor (já em pt-PT), ou [Mensagens.SEM_LIGACAO].
 *
 * @param servidorPorDefeito endereço usado enquanto o utilizador não escolher outro.
 * @param criarTransporte cria o [Transporte] a partir do endereço atual (nos testes, um servidor falso).
 */
class ContasServidor(
    private val armazemSessao: ArmazemSessao,
    private val escopo: CoroutineScope,
    servidorPorDefeito: String = "",
    criarTransporte: (servidor: () -> String) -> Transporte = { HttpTransporte(it) },
    private val ligador: LigadorRede? = null,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : Contas {

    private val _sessao = MutableStateFlow<Sessao>(Sessao.ACarregar)
    override val sessao: StateFlow<Sessao> = _sessao.asStateFlow()

    private val _servidor = MutableStateFlow(Servidores.normalizar(servidorPorDefeito))
    override val servidor: StateFlow<String> = _servidor.asStateFlow()

    private val _aviso = MutableStateFlow<String?>(null)
    override val aviso: StateFlow<String?> = _aviso.asStateFlow()

    /** Transporte partilhado com o repositório (usa sempre o [servidor] atual). */
    val transporte: Transporte = criarTransporte { _servidor.value }

    /** Dados locais a apagar ao sair / ao entrar noutra conta. Ligado pelo contentor (o repositório). */
    @Volatile
    var dadosLocais: DadosLocais? = null

    /** Chamado no início de [sair] e de [apagarConta] (ex.: parar o temporizador de descanso). */
    @Volatile
    var antesDeSair: (() -> Unit)? = null

    /** Token da sessão atual (Bearer), ou null. */
    @Volatile
    var token: String? = null
        private set

    /** Sessão guardada (protegida por [mutex]; gravada em [io]). */
    private var guardada = DadosSessao(servidor = _servidor.value)
    private val mutex = Mutex()

    init {
        escopo.launch(io) { arrancar() }
    }

    private suspend fun arrancar() {
        val lida = try {
            armazemSessao.ler()
        } catch (e: Exception) {
            null
        }
        mutex.withLock {
            if (_sessao.value != Sessao.ACarregar) return@withLock // já se entrou entretanto
            if (lida != null) {
                val endereco = Servidores.normalizar(lida.servidor).ifEmpty { _servidor.value }
                // Só sem sessão: com sessão iniciada, o endereço guardado já funcionou.
                guardada = lida.copy(servidor = if (lida.token == null) Servidores.corrigirIpComHttps(endereco) else endereco)
                _servidor.value = guardada.servidor
            }
            val tok = guardada.token
            val conta = guardada.conta
            if (tok != null && conta != null) {
                token = tok
                _sessao.value = Sessao.Ativa(conta.paraConta())
            } else {
                _sessao.value = Sessao.SemSessao
            }
        }
        if (token != null) atualizarConta()
    }

    // =====================================================================================================
    // Servidor e avisos
    // =====================================================================================================

    override fun definirServidor(url: String) {
        val n = Servidores.normalizar(url)
        if (n == _servidor.value) return
        _servidor.value = n
        escopo.launch(io) {
            mutex.withLock {
                guardada = guardada.copy(servidor = n)
                gravar()
            }
        }
    }

    override fun esquecerAviso() {
        _aviso.value = null
    }

    /**
     * A sessão [tokenUsado] acabou (HTTP 401): volta ao ecrã de entrada com "Sessão expirada". Ignorado se entretanto
     * já houver outra sessão (resposta atrasada de um token antigo). Os dados locais e a fila de envio ficam.
     */
    fun expirar(tokenUsado: String?) {
        escopo.launch(io) {
            mutex.withLock {
                if (token == null || (tokenUsado != null && tokenUsado != token)) return@withLock
                token = null
                guardada = guardada.copy(token = null)
                gravar()
                _aviso.value = Mensagens.SESSAO_EXPIRADA
                _sessao.value = Sessao.SemSessao
            }
        }
    }

    // =====================================================================================================
    // Entrar / registar / sair
    // =====================================================================================================

    override suspend fun entrar(nome: String, senha: String): Result<Unit> = tentar(semSessao = true) {
        val r = pedirSemSessao("POST", "/api/entrar", credenciais(nome, senha))
        iniciarSessao(tokenDe(r))
    }

    override suspend fun registar(nome: String, senha: String): Result<Boolean> = tentar(semSessao = true) {
        val r = pedirSemSessao("POST", "/api/registar", credenciais(nome, senha))
        val primeira = Documentos.booleano((r as? JsonObject)?.get("primeira")) ?: false
        iniciarSessao(tokenDe(r))
        primeira
    }

    private fun credenciais(nome: String, senha: String): String = buildJsonObject {
        put("nome", nome.trim())
        put("senha", senha)
        put("cliente", "android")
    }.toString()

    private fun tokenDe(r: JsonElement): String =
        ((r as? JsonObject)?.get("token") as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotEmpty() }?.content
            ?: throw ErroServidor(200, Mensagens.SERVIDOR_ANTIGO)

    /** Com o token novo: lê a conta, apaga dados locais de outra conta, guarda e ativa a sessão. */
    private suspend fun iniciarSessao(tok: String) {
        val conta = lerConta(transporte.pedir("GET", "/api/conta", null, tok))
        mutex.withLock {
            val dono = guardada.dono
            if (dono != null && dono != conta.uid) {
                // Dados de outra conta neste telemóvel: apagar antes de mostrar a nova.
                dadosLocais?.apagarDadosLocais()
            }
            token = tok
            guardada = guardada.copy(token = tok, conta = ContaGuardada.de(conta), dono = conta.uid)
            gravar()
            _aviso.value = null
            _sessao.value = Sessao.Ativa(conta)
        }
    }

    override suspend fun sair() {
        try {
            antesDeSair?.invoke()
        } catch (e: Exception) {
            // não impede a saída
        }
        val tok = token
        if (tok != null) {
            withContext(NonCancellable) {
                // Último esforço para não perder alterações feitas sem rede.
                try {
                    dadosLocais?.enviarPendentes(ESPERA_SAIR_MS)
                } catch (e: Exception) {
                    // segue
                }
                escopo.launch(io) {
                    try {
                        withTimeoutOrNull(ESPERA_SAIR_MS) { transporte.pedir("POST", "/api/sair", "null", tok) }
                    } catch (e: Exception) {
                        // a sessão no servidor expira sozinha
                    }
                }
            }
        }
        terminarLocalmente()
    }

    /** Esquece a sessão e apaga os dados locais. */
    private suspend fun terminarLocalmente() {
        withContext(NonCancellable) {
            mutex.withLock {
                token = null
                guardada = DadosSessao(servidor = guardada.servidor)
                gravar()
                _aviso.value = null
                _sessao.value = Sessao.SemSessao
            }
            try {
                dadosLocais?.apagarDadosLocais()
            } catch (e: Exception) {
                // o repositório já avisa as falhas de disco
            }
        }
    }

    override suspend fun sairOutros(): Result<Int> = tentar {
        val r = pedirComSessao("POST", "/api/sair-outros", "null")
        Documentos.numero((r as? JsonObject)?.get("terminadas"))?.toInt() ?: 0
    }

    override suspend fun mudarSenha(atual: String, nova: String): Result<Unit> = tentar {
        pedirComSessao("POST", "/api/senha", buildJsonObject { put("atual", atual); put("nova", nova) }.toString())
        Unit
    }

    override suspend fun apagarConta(senha: String): Result<Unit> = tentar {
        pedirComSessao("POST", "/api/apagar-conta", buildJsonObject { put("senha", senha) }.toString())
        try {
            antesDeSair?.invoke()
        } catch (e: Exception) {
            // segue
        }
        terminarLocalmente()
    }

    override suspend fun gravarPerfil(p: Perfil): Result<Perfil> = tentar {
        val corpo = JsonBigorna.encodeToString(Perfil.serializer(), p)
        val r = pedirComSessao("PUT", "/api/perfil", corpo)
        val perfil = ((r as? JsonObject)?.get("perfil") as? JsonObject)?.let { lerPerfil(it) } ?: p
        mudarConta { it.copy(perfil = perfil) }
        perfil
    }

    override suspend fun mudarPartilha(ligada: Boolean): Result<Unit> = tentar {
        val r = pedirComSessao("PUT", "/api/partilha", buildJsonObject { put("ligada", ligada) }.toString())
        val ficou = Documentos.booleano((r as? JsonObject)?.get("partilha")) ?: ligada
        mudarConta { it.copy(partilha = ficou) }
    }

    /** Muda a conta da sessão atual, em memória e no ficheiro. */
    private suspend fun mudarConta(mudar: (Conta) -> Conta) = mutex.withLock {
        val s = _sessao.value
        if (s is Sessao.Ativa) {
            val c = mudar(s.conta)
            guardada = guardada.copy(conta = ContaGuardada.de(c))
            gravar()
            _sessao.value = Sessao.Ativa(c)
        }
    }

    override suspend fun estadoRegistos(): Result<EstadoRegistos> = tentar(semSessao = true) {
        val o = pedirSemSessao("GET", "/api/registo", null) as? JsonObject ?: throw ErroServidor(200, Mensagens.RESPOSTA_INVALIDA)
        EstadoRegistos(
            abertos = Documentos.booleano(o["abertos"]) ?: false,
            primeira = Documentos.booleano(o["primeira"]) ?: false,
        )
    }

    override suspend fun abrirRegistos(abertos: Boolean): Result<Unit> = tentar {
        pedirComSessao("PUT", "/api/registos", buildJsonObject { put("abertos", abertos) }.toString())
        Unit
    }

    override suspend fun listarContas(): Result<List<ResumoConta>> = tentar {
        val lista = pedirComSessao("GET", "/api/contas", null) as? JsonArray ?: throw ErroServidor(200, Mensagens.RESPOSTA_INVALIDA)
        lista.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = Documentos.numero(o["id"]) ?: return@mapNotNull null
            ResumoConta(
                uid = id.toString(),
                nome = texto(o["nome"]) ?: "",
                admin = Documentos.booleano(o["admin"]) ?: false,
                criado = segundosParaMs(o["criado"]) ?: 0L,
                treinos = Documentos.numero(o["treinos"])?.toInt() ?: 0,
                visto = segundosParaMs(o["visto"]),
            )
        }
    }

    override suspend fun senhaTemporaria(uid: String): Result<String> = tentar {
        val id = uidNumerico(uid)
        val r = pedirComSessao("POST", "/api/contas/$id/senha", "null")
        texto((r as? JsonObject)?.get("senha")) ?: throw ErroServidor(200, Mensagens.RESPOSTA_INVALIDA)
    }

    override suspend fun apagarContaDe(uid: String): Result<Unit> = tentar {
        pedirComSessao("DELETE", "/api/contas/${uidNumerico(uid)}", null)
        Unit
    }

    /**
     * Confirma a conta no servidor (`GET /api/conta`) e atualiza a sessão (nome, admin, perfil). Sem rede não muda
     * nada (a sessão guardada continua válida); 401 → sessão expirada.
     */
    suspend fun atualizarConta(): Result<Conta> = tentar {
        val tok = token ?: throw SessaoExpirada()
        val conta = lerConta(pedirComSessao("GET", "/api/conta", null))
        mutex.withLock {
            if (token == tok && _sessao.value is Sessao.Ativa) {
                guardada = guardada.copy(conta = ContaGuardada.de(conta))
                gravar()
                if ((_sessao.value as? Sessao.Ativa)?.conta != conta) _sessao.value = Sessao.Ativa(conta)
            }
        }
        conta
    }

    // =====================================================================================================
    // Auxiliares
    // =====================================================================================================

    private suspend fun pedirSemSessao(metodo: String, caminho: String, corpo: String?): JsonElement =
        transporte.pedir(metodo, caminho, corpo, null)

    /** Pedido com a sessão atual; 401 → [expirar]. */
    suspend fun pedirComSessao(metodo: String, caminho: String, corpo: String?): JsonElement {
        val tok = token ?: throw SessaoExpirada()
        try {
            return transporte.pedir(metodo, caminho, corpo, tok)
        } catch (e: SessaoExpirada) {
            expirar(tok)
            throw e
        }
    }

    /**
     * Corre [bloco] e converte falhas em Result com a mensagem pronta a mostrar.
     * @param semSessao pedidos do ecrã de entrada: sem ligação, pede para ligar a rede (Tailscale).
     */
    private suspend fun <T> tentar(semSessao: Boolean = false, bloco: suspend () -> T): Result<T> =
        try {
            Result.success(bloco())
        } catch (e: CancellationException) {
            throw e
        } catch (e: SemLigacao) {
            if (semSessao) ligador?.tentar()
            Result.failure(e)
        } catch (e: ErroSync) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(ErroServidor(0, e.message ?: Mensagens.RESPOSTA_INVALIDA, e))
        }

    /** Dentro de [mutex]. Falhas de disco não impedem a sessão em memória. */
    private suspend fun gravar() {
        val d = guardada
        try {
            withContext(io) { armazemSessao.gravar(d) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // fica só em memória até à próxima gravação
        }
    }

    private fun uidNumerico(uid: String): Long =
        uid.trim().toLongOrNull()?.takeIf { it > 0 } ?: throw ErroServidor(404, Mensagens.CONTA_NAO_ENCONTRADA)

    private companion object {
        const val ESPERA_SAIR_MS = 4_000L

        fun texto(e: JsonElement?): String? = (e as? JsonPrimitive)?.takeIf { it.isString }?.content

        /** Segundos (float, como o servidor) → ms. */
        fun segundosParaMs(e: JsonElement?): Long? {
            if (e == null || e is JsonNull) return null
            val d = (e as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return null
            return if (d.isFinite()) (d * 1000).toLong() else null
        }

        fun lerPerfil(o: JsonObject): Perfil = try {
            JsonBigorna.decodeFromJsonElement(Perfil.serializer(), o)
        } catch (e: Exception) {
            Perfil()
        }

        /** `{"id":1,"nome":"ana","admin":true,"criado":1765000000.5,"perfil":{...}}` → [Conta]. */
        fun lerConta(e: JsonElement): Conta {
            val o = e as? JsonObject ?: throw ErroServidor(200, Mensagens.RESPOSTA_INVALIDA)
            val id = Documentos.numero(o["id"]) ?: throw ErroServidor(200, Mensagens.RESPOSTA_INVALIDA)
            return Conta(
                uid = id.toString(),
                nome = texto(o["nome"]) ?: "",
                admin = Documentos.booleano(o["admin"]) ?: false,
                criado = segundosParaMs(o["criado"]) ?: 0L,
                perfil = (o["perfil"] as? JsonObject)?.let { lerPerfil(it) } ?: Perfil(),
                partilha = Documentos.booleano(o["partilha"]),
            )
        }
    }
}
