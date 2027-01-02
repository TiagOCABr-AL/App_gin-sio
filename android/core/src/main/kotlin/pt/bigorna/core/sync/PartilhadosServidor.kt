package pt.bigorna.core.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import pt.bigorna.core.dados.JsonBigorna
import pt.bigorna.core.dados.Partilhados
import pt.bigorna.core.dados.Pessoa
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.dados.TreinoDeOutro
import pt.bigorna.core.dados.TreinosPartilhados
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.Treino
import java.io.File

/**
 * [TreinosPartilhados] no servidor de casa (`GET /api/partilhados`).
 *
 * A primeira página fica em [ficheiro] com o uid de quem a pediu: aparece logo ao abrir a app, também sem rede. Ao sair
 * da conta (ou se a sessão acabar) é apagada, porque são dados de outras pessoas.
 *
 * @param pedir pedido com a sessão atual (ver [ContasServidor.pedirComSessao]).
 */
class PartilhadosServidor(
    private val sessao: StateFlow<Sessao>,
    private val pedir: suspend (metodo: String, caminho: String, corpo: String?) -> JsonElement,
    private val ficheiro: File?,
    escopo: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : TreinosPartilhados {

    private val _partilhados = MutableStateFlow(Partilhados())
    override val partilhados: StateFlow<Partilhados> = _partilhados.asStateFlow()

    /** Um pedido de cada vez; a resposta só conta se a conta ainda for a mesma. */
    private val mutex = Mutex()

    init {
        escopo.launch {
            sessao.map { s -> s to (s as? Sessao.Ativa)?.conta?.uid }.distinctUntilChanged { a, b -> a.second == b.second && a.first::class == b.first::class }
                .collect { (s, uid) -> if (s != Sessao.ACarregar) mutex.withLock { mudarDeConta(uid) } }
        }
    }

    private val uid: String? get() = (sessao.value as? Sessao.Ativa)?.conta?.uid

    private suspend fun mudarDeConta(uid: String?) {
        val guardada = withContext(io) { ler()?.takeIf { uid != null && it.dono == uid } ?: null.also { ficheiro?.delete() } }
        _partilhados.value = guardada?.let { pagina(it.pagina) } ?: Partilhados()
    }

    override suspend fun atualizar(): Result<Unit> = ler(seguinte = false)

    override suspend fun maisAntigos(): Result<Unit> = ler(seguinte = true)

    private suspend fun ler(seguinte: Boolean): Result<Unit> = mutex.withLock {
        val dono = uid ?: return Result.failure(SessaoExpirada())
        val antes = _partilhados.value
        if (seguinte && !antes.mais) return Result.success(Unit)
        try {
            val ate = antes.treinos.lastOrNull()?.treino?.inicio?.takeIf { seguinte }
            val r = pedir("GET", "/api/partilhados?n=$PAGINA" + if (ate != null) "&antes=$ate" else "", null)
            if (uid != dono) return Result.success(Unit)
            val nova = withContext(io) { pagina(r) ?: throw ErroServidor(200, Mensagens.RESPOSTA_INVALIDA) }
            if (seguinte) {
                _partilhados.value = nova.copy(treinos = antes.treinos + nova.treinos)
            } else {
                _partilhados.value = nova
                withContext(io) { guardar(Guardada(dono, r)) }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ErroServidor) {
            // Servidor ainda por atualizar: não há treinos de outros para mostrar, e não é uma falha.
            if (e.estado != 404) return Result.failure(e)
            _partilhados.value = Partilhados(lido = true)
            Result.success(Unit)
        } catch (e: ErroSync) {
            Result.failure(e)
        }
    }

    @Serializable
    private data class Guardada(val dono: String, val pagina: JsonElement)

    private fun ler(): Guardada? = try {
        ficheiro?.takeIf { it.isFile }?.let { JsonLocal.decodeFromString(Guardada.serializer(), it.readText(Charsets.UTF_8)) }
    } catch (e: Exception) {
        null
    }

    private fun guardar(g: Guardada) {
        try {
            ficheiro?.let { f -> escreverAtomico(f) { it.write(JsonLocal.encodeToString(Guardada.serializer(), g)) } }
        } catch (e: Exception) {
            // sem a cópia, volta a ler-se do servidor
        }
    }

    internal companion object {
        const val PAGINA = 30

        private fun texto(e: JsonElement?): String? = (e as? JsonPrimitive)?.takeIf { it.isString }?.content

        /** Resposta do servidor → [Partilhados]; null se não tiver a forma esperada. Treinos inválidos são ignorados. */
        fun pagina(e: JsonElement): Partilhados? {
            val o = e as? JsonObject ?: return null
            val treinos = o["treinos"] as? JsonArray ?: return null
            val pessoas = (o["pessoas"] as? JsonArray).orEmpty().mapNotNull { p ->
                val x = p as? JsonObject ?: return@mapNotNull null
                Pessoa(Documentos.numero(x["id"]) ?: return@mapNotNull null, texto(x["nome"]).orEmpty())
            }
            return Partilhados(pessoas, treinos.mapNotNull(::treino), Documentos.booleano(o["mais"]) ?: false, lido = true)
        }

        private fun treino(e: JsonElement): TreinoDeOutro? {
            val o = e as? JsonObject ?: return null
            val pessoa = Documentos.numero(o["pessoa"]) ?: return null
            val t = try {
                JsonBigorna.decodeFromJsonElement(Treino.serializer(), o)
            } catch (e: Exception) {
                return null
            }
            val proprios = (o["exercicios"] as? JsonArray).orEmpty().mapNotNull { x ->
                val ex = x as? JsonObject
                val nome = texto(ex?.get("nome"))?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Exercicio(
                    id = texto(ex?.get("exId")) ?: return@mapNotNull null,
                    nome = nome, grupo = texto(ex?.get("grupo")).orEmpty(), tipo = TipoEx.de(texto(ex?.get("tipo"))),
                )
            }
            return TreinoDeOutro(pessoa, t, proprios)
        }
    }
}
