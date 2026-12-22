package pt.bigorna.core.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import pt.bigorna.core.modelo.Conta
import pt.bigorna.core.modelo.Perfil
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.io.Writer
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Documento guardado no telemóvel tal como o servidor o confirmou (a "base"). */
data class DocGuardado(val colecao: String, val id: String, val ts: Long, val apagado: Boolean, val dados: JsonObject?)

/**
 * Alteração local ainda não confirmada pelo servidor (fila de envio).
 * @property notas só em `definicoes/notas-ex`: alterações por chave (exId → texto, ou null para apagar), juntas ao
 *   documento do servidor no momento do envio (assim duas notas mudadas em telemóveis diferentes não se perdem).
 */
@Serializable
data class PendenteGuardado(
    val colecao: String,
    val id: String,
    val ts: Long,
    val apagado: Boolean = false,
    val dados: JsonObject? = null,
    val notas: Map<String, String?>? = null,
)

/** O que estava guardado: a base (último estado conhecido de cada documento), o cursor e a fila de envio. */
data class DadosGuardados(
    val docs: Collection<DocGuardado> = emptyList(),
    val cursor: Long = 0,
    val pendentes: List<PendenteGuardado> = emptyList(),
)

/**
 * Armazenamento local dos dados de UMA conta (a dona está registada na sessão, ver [DadosSessao.dono]).
 *
 * As funções são bloqueantes (IO) e chamadas sempre pela mesma corrotina de gravação, uma de cada vez.
 * Nenhuma leitura falha por causa de ficheiros estragados: o que não se consegue ler conta como inexistente
 * (o cursor volta a 0 e o servidor reenvia tudo; a fila de envio tem ficheiro próprio).
 */
interface Armazem {
    fun ler(): DadosGuardados

    /** Junta à base documentos confirmados pelo servidor e o novo cursor (barato: só acrescenta ao fim). */
    fun acrescentar(docs: List<DocGuardado>, cursor: Long)

    /** Reescreve a base inteira (compactação). */
    fun reescrever(docs: Sequence<DocGuardado>, cursor: Long)

    /** true quando o que foi acrescentado já justifica reescrever a base. */
    fun precisaCompactar(): Boolean

    fun gravarPendentes(p: List<PendenteGuardado>)

    /** Apaga todos os dados desta conta (base e fila). */
    fun apagar()
}

/** Conta guardada (para abrir a app sem rede). */
@Serializable
data class ContaGuardada(
    val uid: String,
    val nome: String,
    val admin: Boolean = false,
    val criado: Long = 0,
    val perfil: Perfil = Perfil(),
) {
    fun paraConta(): Conta = Conta(uid = uid, nome = nome, admin = admin, criado = criado, perfil = perfil)

    companion object {
        fun de(c: Conta) = ContaGuardada(c.uid, c.nome, c.admin, c.criado, c.perfil)
    }
}

/**
 * Sessão guardada.
 * @property servidor endereço do servidor (normalizado).
 * @property token sessão atual, ou null (sem sessão ou expirada).
 * @property conta última conta conhecida (mantém-se quando a sessão expira, para comparar na entrada seguinte).
 * @property dono uid da conta a que pertencem os dados locais (base + fila), ou null se não houver dados.
 */
@Serializable
data class DadosSessao(
    val servidor: String = "",
    val token: String? = null,
    val conta: ContaGuardada? = null,
    val dono: String? = null,
)

/** Onde se guarda a [DadosSessao] (ficheiro pequeno, escrito por inteiro). */
interface ArmazemSessao {
    fun ler(): DadosSessao?
    fun gravar(d: DadosSessao)
}

// =========================================================================================================
// Ficheiros
// =========================================================================================================

/** JSON dos ficheiros locais (estrito a escrever, tolerante a ler). */
internal val JsonLocal: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = false
    coerceInputValues = true
}

/**
 * Escreve [f] de forma atómica: ficheiro temporário + `fsync` + mudança de nome. Um corte de energia a meio deixa
 * o ficheiro antigo intacto (nunca meio escrito).
 */
internal fun escreverAtomico(f: File, escrever: (Writer) -> Unit) {
    val pasta = f.absoluteFile.parentFile
    pasta.mkdirs()
    val tmp = File(pasta, f.name + ".tmp")
    FileOutputStream(tmp).use { fos ->
        val w = BufferedWriter(OutputStreamWriter(fos, Charsets.UTF_8), 1 shl 16)
        escrever(w)
        w.flush()
        fos.fd.sync()
    }
    try {
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (e: AtomicMoveNotSupportedException) {
        if (!tmp.renameTo(f)) throw IOException("Não foi possível substituir ${f.name}")
    }
}

/** [ArmazemSessao] num ficheiro JSON. */
class SessaoFicheiro(private val ficheiro: File) : ArmazemSessao {
    @Synchronized
    override fun ler(): DadosSessao? = try {
        if (ficheiro.isFile) JsonLocal.decodeFromString(DadosSessao.serializer(), ficheiro.readText(Charsets.UTF_8)) else null
    } catch (e: Exception) {
        null
    }

    @Synchronized
    override fun gravar(d: DadosSessao) {
        escreverAtomico(ficheiro) { it.write(JsonLocal.encodeToString(DadosSessao.serializer(), d)) }
    }
}

/**
 * [Armazem] numa pasta (no Android: `filesDir/bigorna/dados`).
 *
 * Ficheiros:
 * - `base.jsonl`: 1.ª linha `{"gen":G,"cursor":N}`, depois uma linha por documento
 *   `{"c":colecao,"i":id,"t":ts,"x":apagado,"d":{...}}`. Escrito só ao compactar (atómico).
 * - `diario.jsonl`: 1.ª linha `{"gen":G}`, depois documentos e marcas `{"cursor":N}` acrescentados a cada
 *   sincronização. Só conta se `G` for igual ao da base (uma compactação interrompida a meio nunca reaplica
 *   documentos antigos por cima dos novos). Uma última linha cortada (corte de energia) é ignorada.
 * - `pendentes.json`: a fila de envio, reescrita por inteiro (atómico); normalmente é pequena.
 *
 * Assim, uma alteração recebida custa uma linha acrescentada, não reescrever o histórico todo.
 */
class ArmazemFicheiros(private val pasta: File) : Armazem {
    private val fBase = File(pasta, "base.jsonl")
    private val fDiario = File(pasta, "diario.jsonl")
    private val fPendentes = File(pasta, "pendentes.json")

    private var gen = 0L
    private var bytesBase = 0L
    private var bytesDiario = 0L
    /** [gen] e tamanhos já conhecidos (por [ler] ou [iniciar]). */
    private var iniciado = false

    @Serializable
    private data class Linha(
        val c: String? = null,
        val i: String? = null,
        val t: Long = 0,
        val x: Boolean = false,
        val d: JsonObject? = null,
        val gen: Long? = null,
        val cursor: Long? = null,
    )

    @Serializable
    private data class FicheiroPendentes(val v: Int = 1, val pendentes: List<PendenteGuardado> = emptyList())

    @Synchronized
    override fun ler(): DadosGuardados {
        val docs = LinkedHashMap<Chave, DocGuardado>()
        var cursor = 0L
        gen = 0L
        bytesBase = 0L
        bytesDiario = 0L
        if (fBase.isFile) {
            bytesBase = fBase.length()
            try {
                fBase.bufferedReader(Charsets.UTF_8).useLines { linhas ->
                    var primeira = true
                    for (texto in linhas) {
                        val l = lerLinha(texto) ?: continue
                        if (primeira) {
                            primeira = false
                            gen = l.gen ?: 0L
                            cursor = l.cursor ?: 0L
                            continue
                        }
                        aplicar(l, docs)
                    }
                }
            } catch (e: IOException) {
                docs.clear(); cursor = 0L
            }
        }
        if (fDiario.isFile) {
            var valido = false
            try {
                fDiario.bufferedReader(Charsets.UTF_8).useLines { linhas ->
                    var primeira = true
                    for (texto in linhas) {
                        val l = lerLinha(texto) ?: continue
                        if (primeira) {
                            primeira = false
                            valido = l.gen == gen
                            if (!valido) break
                            continue
                        }
                        l.cursor?.let { cursor = maxOf(cursor, it) }
                        aplicar(l, docs)
                    }
                }
            } catch (e: IOException) {
                // o que já foi lido conta; o cursor só avançou com marcas completas
            }
            if (valido) bytesDiario = fDiario.length() else fDiario.delete()
        }
        iniciado = true
        return DadosGuardados(docs.values, cursor, lerPendentes())
    }

    /** Sem [ler] antes: lê só o cabeçalho da base e do diário (para nunca escrever por cima de um diário válido). */
    private fun iniciar() {
        if (iniciado) return
        gen = 0L
        bytesBase = if (fBase.isFile) fBase.length() else 0L
        if (fBase.isFile) {
            try {
                fBase.bufferedReader(Charsets.UTF_8).use { r -> r.readLine()?.let { lerLinha(it) }?.gen?.let { gen = it } }
            } catch (e: IOException) {
                // fica gen 0
            }
        }
        bytesDiario = 0L
        if (fDiario.isFile) {
            val g = try {
                fDiario.bufferedReader(Charsets.UTF_8).use { r -> r.readLine()?.let { lerLinha(it) }?.gen }
            } catch (e: IOException) {
                null
            }
            if (g == gen) bytesDiario = fDiario.length() else fDiario.delete()
        }
        iniciado = true
    }

    private fun lerLinha(texto: String): Linha? =
        if (texto.isBlank()) null else try {
            JsonLocal.decodeFromString(Linha.serializer(), texto)
        } catch (e: Exception) {
            null
        }

    private fun aplicar(l: Linha, docs: MutableMap<Chave, DocGuardado>) {
        val c = l.c ?: return
        val i = l.i ?: return
        docs[Chave(c, i)] = DocGuardado(c, i, l.t, l.x || l.d == null, if (l.x) null else l.d)
    }

    private fun lerPendentes(): List<PendenteGuardado> = try {
        if (fPendentes.isFile) JsonLocal.decodeFromString(FicheiroPendentes.serializer(), fPendentes.readText(Charsets.UTF_8)).pendentes
        else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    @Synchronized
    override fun acrescentar(docs: List<DocGuardado>, cursor: Long) {
        iniciar()
        pasta.mkdirs()
        val novo = !fDiario.isFile || bytesDiario == 0L
        val sb = StringBuilder()
        if (novo) sb.append(JsonLocal.encodeToString(Linha.serializer(), Linha(gen = gen))).append('\n')
        for (d in docs) sb.append(JsonLocal.encodeToString(Linha.serializer(), linhaDe(d))).append('\n')
        sb.append(JsonLocal.encodeToString(Linha.serializer(), Linha(cursor = cursor))).append('\n')
        val bytes = sb.toString().toByteArray(Charsets.UTF_8)
        FileOutputStream(fDiario, !novo).use { fos ->
            fos.write(bytes)
            fos.fd.sync()
        }
        bytesDiario = if (novo) bytes.size.toLong() else bytesDiario + bytes.size
    }

    @Synchronized
    override fun reescrever(docs: Sequence<DocGuardado>, cursor: Long) {
        iniciar()
        val novaGen = gen + 1
        escreverAtomico(fBase) { w ->
            w.write(JsonLocal.encodeToString(Linha.serializer(), Linha(gen = novaGen, cursor = cursor)))
            w.write("\n")
            for (d in docs) {
                w.write(JsonLocal.encodeToString(Linha.serializer(), linhaDe(d)))
                w.write("\n")
            }
        }
        gen = novaGen
        bytesBase = fBase.length()
        fDiario.delete()
        bytesDiario = 0L
    }

    private fun linhaDe(d: DocGuardado) = Linha(c = d.colecao, i = d.id, t = d.ts, x = d.apagado, d = if (d.apagado) null else d.dados)

    @Synchronized
    override fun precisaCompactar(): Boolean {
        iniciar()
        return bytesDiario > maxOf(LIMITE_DIARIO_MIN, bytesBase)
    }

    @Synchronized
    override fun gravarPendentes(p: List<PendenteGuardado>) {
        if (p.isEmpty()) {
            if (fPendentes.exists() && !fPendentes.delete()) {
                escreverAtomico(fPendentes) { it.write(JsonLocal.encodeToString(FicheiroPendentes.serializer(), FicheiroPendentes())) }
            }
            return
        }
        escreverAtomico(fPendentes) { it.write(JsonLocal.encodeToString(FicheiroPendentes.serializer(), FicheiroPendentes(pendentes = p))) }
    }

    @Synchronized
    override fun apagar() {
        fBase.delete(); fDiario.delete(); fPendentes.delete()
        File(pasta, fBase.name + ".tmp").delete()
        File(pasta, fPendentes.name + ".tmp").delete()
        gen = 0L; bytesBase = 0L; bytesDiario = 0L
        iniciado = true
    }

    companion object {
        /** O diário só é compactado depois de passar este tamanho (e o tamanho da base). */
        const val LIMITE_DIARIO_MIN = 512L * 1024
    }
}

/** [Armazem] em memória (testes, ou sem armazenamento). */
class ArmazemMemoria : Armazem {
    private val docs = LinkedHashMap<Chave, DocGuardado>()
    private var cursor = 0L
    private var pendentes: List<PendenteGuardado> = emptyList()
    /** Nº de reescritas completas (testes). */
    var compactacoes = 0; private set
    var acrescentos = 0; private set
    var gravacoesPendentes = 0; private set

    @Synchronized
    override fun ler() = DadosGuardados(docs.values.toList(), cursor, pendentes)

    @Synchronized
    override fun acrescentar(docs: List<DocGuardado>, cursor: Long) {
        for (d in docs) this.docs[Chave(d.colecao, d.id)] = d
        this.cursor = cursor
        acrescentos++
    }

    @Synchronized
    override fun reescrever(docs: Sequence<DocGuardado>, cursor: Long) {
        this.docs.clear()
        for (d in docs) this.docs[Chave(d.colecao, d.id)] = d
        this.cursor = cursor
        compactacoes++
    }

    override fun precisaCompactar() = false

    @Synchronized
    override fun gravarPendentes(p: List<PendenteGuardado>) {
        pendentes = p.toList()
        gravacoesPendentes++
    }

    @Synchronized
    override fun apagar() {
        docs.clear(); cursor = 0; pendentes = emptyList()
    }
}

/** [ArmazemSessao] em memória (testes). */
class SessaoMemoria(@Volatile var dados: DadosSessao? = null) : ArmazemSessao {
    override fun ler() = dados
    override fun gravar(d: DadosSessao) { dados = d }
}
