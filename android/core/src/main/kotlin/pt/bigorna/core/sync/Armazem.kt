package pt.bigorna.core.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pt.bigorna.core.modelo.Conta
import pt.bigorna.core.modelo.Perfil
import pt.bigorna.core.nativo.Alca
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.io.Writer
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Dados de UMA conta guardados no telemóvel (a dona está registada na sessão, ver [DadosSessao.dono]), numa pasta: a base
 * confirmada pelo servidor e a fila de envio. Quem lê e escreve os ficheiros é o Rust (`rust/nucleo/src/sinc/armazem.rs`,
 * onde está o formato).
 *
 * O que não se consegue ler conta como inexistente: o servidor reenvia.
 */
class ArmazemFicheiros(pasta: File) {
    internal val alca = Alca(Nativo.op(Op.ARMAZEM_NOVO, { texto(pasta.path) }) { longo() })

    /** Apaga todos os dados desta conta (base e fila). */
    internal fun apagar() {
        Nativo.op(Op.ARMAZEM_APAGAR, { alca(alca) }) { textoOu() }?.let { throw IOException(it) }
    }
}

/** Conta guardada (para abrir a app sem rede). */
@Serializable
data class ContaGuardada(
    val uid: String,
    val nome: String,
    val admin: Boolean = false,
    val criado: Long = 0,
    val perfil: Perfil = Perfil(),
    val partilha: Boolean? = null,
) {
    fun paraConta(): Conta = Conta(uid, nome, admin, criado, perfil, partilha)

    companion object {
        fun de(c: Conta) = ContaGuardada(c.uid, c.nome, c.admin, c.criado, c.perfil, c.partilha)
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

/** [ArmazemSessao] em memória (testes). */
class SessaoMemoria(@Volatile var dados: DadosSessao? = null) : ArmazemSessao {
    override fun ler() = dados
    override fun gravar(d: DadosSessao) { dados = d }
}
