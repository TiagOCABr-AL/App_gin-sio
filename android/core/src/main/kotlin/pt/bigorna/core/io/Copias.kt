package pt.bigorna.core.io

import java.time.ZoneId
import pt.bigorna.core.dados.JsonBigorna
import pt.bigorna.core.dados.Pacote
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.Perfil
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import pt.bigorna.core.util.Datas

/** Erro ao ler uma cópia; [message] vem pronta a mostrar (a UI acrescenta "Ficheiro inválido: "). */
class CopiaInvalida(mensagem: String) : IllegalArgumentException(mensagem)

/**
 * Dados de uma conta dentro de uma cópia.
 * @property nome nome de utilizador (`conta` na v1, `nome` na v2); pode faltar (cópias antigas).
 * @property perfil só nas cópias v2.
 * @property ignorados documentos que não eram objetos, sem id válido ou ilegíveis (saltados em silêncio, como no servidor).
 */
data class ContaCopia(val nome: String?, val perfil: Perfil?, val pacote: Pacote, val ignorados: Int)

/**
 * Cópia lida.
 * @property formato `treinos-v1` (uma conta) ou `treinos-v2` (cópia completa do servidor, várias contas).
 * @property exportado data da cópia tal como está no ficheiro (`"2026-12-15 08:30"`), ou null.
 */
data class Copia(val formato: String, val exportado: String?, val contas: List<ContaCopia>) {

    /** Texto do diálogo de confirmação ("Repor"). */
    val textoConfirmar: String
        get() = "Repor a cópia de ${exportado?.takeIf { it.isNotEmpty() } ?: "data desconhecida"}? " +
            "Treinos, rotinas e exercícios com o mesmo identificador são substituídos; os outros mantêm-se."

    /**
     * O que importar para a conta [nome] (como o servidor): numa v1, a única conta (seja qual for o nome);
     * numa v2, a conta com esse nome, senão [CopiaInvalida] "Esta cópia não tem dados da tua conta".
     * Para deixar o utilizador escolher outra conta da v2, usar [contas] diretamente.
     */
    fun daConta(nome: String?): Pacote {
        if (formato == Copias.V1) return contas.first().pacote
        return contas.firstOrNull { it.nome == nome }?.pacote ?: throw CopiaInvalida(Copias.SEM_CONTA)
    }
}

/**
 * Cópias de segurança em JSON, compatíveis com o servidor da app web (spec 01 §5):
 * ler `treinos-v1`/`treinos-v2` de forma tolerante e escrever `treinos-v1` como `GET /api/exportar`.
 */
object Copias {
    const val V1 = "treinos-v1"
    const val V2 = "treinos-v2"
    const val INVALIDA = "Ficheiro de cópia inválido"
    const val SEM_CONTA = "Esta cópia não tem dados da tua conta"
    const val REPOSTA = "Cópia reposta"

    /** Ids aceites (como `ID_VALIDO` no servidor). */
    val ID_VALIDO = Regex("^[A-Za-z0-9_-]{1,64}$")

    /** Mensagem de erro para a UI: `"Ficheiro inválido: {mensagem}"`. */
    fun erro(e: Throwable): String = "Ficheiro inválido: ${e.message ?: INVALIDA}"

    // ------------------------------------------------------------------ ler

    /**
     * Lê uma cópia. Lança [CopiaInvalida] se não for JSON, se não for um objeto ou se o `formato` não for v1/v2.
     * Documentos inválidos dentro das coleções são saltados (contados em [ContaCopia.ignorados]).
     */
    fun ler(texto: String): Copia = Nativo.op(Op.COPIA_LER, { texto(texto) }) {
        if (!sim()) throw CopiaInvalida(texto())
        Copia(
            formato = if (sim()) V2 else V1,
            exportado = textoOu(),
            contas = lista {
                ContaCopia(
                    nome = textoOu(),
                    perfil = textoOu()?.let { runCatching { JsonBigorna.decodeFromString(Perfil.serializer(), it) }.getOrNull() },
                    pacote = pacote(),
                    ignorados = int(),
                )
            },
        )
    }

    // ------------------------------------------------------------------ escrever

    /**
     * Cópia `treinos-v1` da conta, como `GET /api/exportar` (JSON com indentação de 1 espaço):
     * `rotinas, treinos, exercicios (só os próprios), medidas, definicoes [geral, notas-ex], ativo, agora (s),
     * formato, conta, exportado ("AAAA-MM-DD HH:MM" local)`. Números inteiros sem ".0", como na web.
     */
    fun escrever(estado: Estado, conta: String?, agora: Long, zona: ZoneId = ZoneId.systemDefault()): String = Nativo.op(
        Op.COPIA_ESCREVER,
        {
            lista(estado.rotinas) { rotina(it) }; treinos(estado.treinos); lista(estado.exercicios) { exercicio(it) }; medidas(estado.medidas)
            definicoes(estado.def); notas(estado.notasEx); talvez(estado.ativo) { treino(it) }; textoOu(conta); longo(agora); zona(zona)
        },
    ) { texto() }

    /** `"AAAA-MM-DD HH:MM"` na hora local. */
    fun dataExportado(agora: Long, zona: ZoneId = ZoneId.systemDefault()): String = Datas.isoMinutos(agora, zona)

    /** Nome do ficheiro: `bigorna-copia-AAAA-MM-DD.json` (data local). */
    fun nomeFicheiro(agora: Long, zona: ZoneId = ZoneId.systemDefault()): String = "bigorna-copia-${Datas.isoDia(agora, zona)}.json"
}
