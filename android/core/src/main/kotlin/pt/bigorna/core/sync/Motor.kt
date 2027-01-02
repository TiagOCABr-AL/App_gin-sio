package pt.bigorna.core.sync

import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.nativo.Alca
import pt.bigorna.core.nativo.Escritor
import pt.bigorna.core.nativo.Leitor
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import java.util.Collections

/**
 * O que uma operação do [Motor] mudou.
 * @property estado o estado novo; as coleções que não mudaram são as mesmas listas.
 * @property recusadas alterações que o servidor recusou, com o motivo que deu.
 * @property sincronizar há coisas novas para enviar.
 * @property gravar há coisas novas para gravar no telemóvel.
 */
internal class Efeitos(val estado: Estado, val recusadas: List<String?>, val sincronizar: Boolean, val gravar: Boolean)

/** O que fazer com um evento do canal ao vivo, pela ordem do Rust. */
internal enum class Aviso { NADA, APLICADO, SINCRONIZAR }

/**
 * Dados de uma conta em memória, a fila de envio e as regras da sincronização. Tudo isto vive no Rust
 * (`rust/nucleo/src/sinc/motor.rs`, onde está explicado); aqui só se converte.
 *
 * Cada operação recebe o [Estado] visível e devolve o seguinte: têm de ser chamadas uma de cada vez e pela ordem em que
 * os estados são publicados.
 */
internal class Motor private constructor(private val alca: Alca) {
    /** Nº de alterações por confirmar e contador até onde já se recebeu. */
    fun situacao(): Pair<Int, Long> = Nativo.op(Op.MOTOR_ESTADO, { alca(alca) }) { int() to longo() }

    fun escrever(e: Estado, agora: Long, itens: List<Pair<Chave, Any?>>, pronto: Boolean, ignorarIguais: Boolean): Efeitos =
        Nativo.op(Op.MOTOR_ESCREVER, {
            alca(alca); longo(agora); sim(pronto); sim(ignorarIguais)
            lista(itens) { (k, v) ->
                byte(Documentos.COLECOES.indexOf(k.colecao)); texto(k.id)
                talvez(v) { documento(it) }
            }
        }) { efeitos(e, itens) }

    /** Notas fixas mudadas: exercício → texto, ou null para apagar. */
    fun notas(e: Estado, agora: Long, edicoes: Map<String, String?>): Efeitos =
        Nativo.op(Op.MOTOR_NOTAS, { alca(alca); longo(agora); lista(edicoes.entries) { texto(it.key); textoOu(it.value) } }) { efeitos(e) }

    /** O treino em curso à espera passa a poder ser enviado; false se não havia nada à espera. */
    fun ativoPronto(): Boolean = Nativo.op(Op.MOTOR_ATIVO_PRONTO, { alca(alca) }) { sim() }

    fun comecarRonda(maxMudancas: Int, maxBytes: Int) {
        Nativo.executar(Op.MOTOR_RONDA) { alca(alca); int(maxMudancas); int(maxBytes) }
    }

    fun largarRonda() {
        Nativo.executar(Op.MOTOR_LARGAR) { alca(alca) }
    }

    /** Corpo do próximo `POST /api/sync`, ou null se já está tudo enviado e recebido. */
    fun pedido(e: Estado): Pair<String?, Efeitos> = Nativo.op(Op.MOTOR_PEDIDO, { alca(alca) }) { textoOu() to efeitos(e) }

    /** Aplica a resposta ao último pedido; null se não se perceber. */
    fun resposta(e: Estado, agora: Long, texto: String): Efeitos? =
        Nativo.op(Op.MOTOR_RESPOSTA, { alca(alca); longo(agora); texto(texto) }) { talvez { efeitos(e) } }

    /** O servidor recusou o último pedido inteiro; null se não levava nada que pudesse ser recusado. */
    fun recusado(e: Estado, motivo: String): Efeitos? =
        Nativo.op(Op.MOTOR_RECUSADO, { alca(alca); texto(motivo) }) { talvez { efeitos(e) } }

    fun evento(e: Estado, agora: Long, texto: String): Pair<Aviso, Efeitos> =
        Nativo.op(Op.MOTOR_EVENTO, { alca(alca); longo(agora); texto(texto) }) { Aviso.entries[byte()] to efeitos(e) }

    /** Grava o que houver por gravar. Bloqueante, mas não impede as outras operações. Devolve o erro, se falhar. */
    fun gravar(a: ArmazemFicheiros): String? = Nativo.op(Op.MOTOR_GRAVAR, { alca(alca); alca(a.alca) }) { textoOu() }

    class Aberto(val motor: Motor, val efeitos: Efeitos)

    companion object {
        /** Lê os dados guardados (bloqueante). O estado só vem `carregado` se já houve dados desta conta neste telemóvel. */
        fun abrir(a: ArmazemFicheiros): Aberto =
            Nativo.op(Op.MOTOR_ABRIR, { alca(a.alca) }) { Aberto(Motor(Alca(longo())), efeitos(Estado(carregado = sim()))) }
    }
}

private fun Escritor.documento(v: Any) = when (v) {
    is Rotina -> rotina(v)
    is Treino -> treino(v)
    is Exercicio -> exercicio(v)
    is Medida -> medida(v)
    is Definicoes -> definicoes(v)
    else -> throw IllegalArgumentException("Documento desconhecido: ${v::class.simpleName}")
}

/** [escritos]: o que se acabou de escrever; o Rust devolve só a posição, e fica o mesmo objeto no estado. */
private fun Leitor.efeitos(e: Estado, escritos: List<Pair<Chave, Any?>> = emptyList()): Efeitos {
    val rotinas = mudar(e.rotinas, escritos) { rotina() }
    val treinos = mudar(e.treinos, escritos) { treino() }
    val exercicios = mudar(e.exercicios, escritos) { exercicio() }
    val medidas = mudar(e.medidas, escritos) { medida() }
    val def = talvez { definicoes() } ?: e.def
    val notas = talvez { notas() } ?: e.notasEx
    val ativo = when (byte()) {
        0 -> e.ativo
        1 -> null
        else -> documento(int(), escritos) { treino() }
    }
    val igual = rotinas === e.rotinas && treinos === e.treinos && exercicios === e.exercicios && medidas === e.medidas &&
        def === e.def && notas === e.notasEx && ativo === e.ativo
    val novo = if (igual) e else Estado(e.carregado, exercicios, rotinas, treinos, medidas, def, notas, ativo)
    return Efeitos(novo, lista { textoOu() }, sim(), sim())
}

@Suppress("UNCHECKED_CAST")
private inline fun <T> documento(k: Int, escritos: List<Pair<Chave, Any?>>, ler: () -> T): T =
    if (k >= 0) escritos[k].second as T else ler()

/** Lista nova a partir da anterior: igual, inteira, ou por passos (tirar e pôr em posições). */
private inline fun <T> Leitor.mudar(antes: List<T>, escritos: List<Pair<Chave, Any?>>, ler: () -> T): List<T> = when (byte()) {
    0 -> antes
    1 -> Collections.unmodifiableList(lista { documento(int(), escritos, ler) })
    else -> {
        val l = ArrayList(antes)
        repeat(int()) {
            val i = int()
            val k = int()
            if (k == -2) l.removeAt(i) else l.add(i, documento(k, escritos, ler))
        }
        Collections.unmodifiableList(l)
    }
}
