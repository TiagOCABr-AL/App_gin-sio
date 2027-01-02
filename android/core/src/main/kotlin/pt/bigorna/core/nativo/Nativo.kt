package pt.bigorna.core.nativo

import java.lang.ref.PhantomReference
import java.lang.ref.ReferenceQueue
import java.util.concurrent.ConcurrentHashMap

/** Operações da biblioteca em Rust, pela ordem de `rust/android/src/ops.rs` (o teste `NativoTest` compara os nomes). */
internal enum class Op {
    NOMES, LIBERTAR, NUM_LER, NUM_FMT, NUM_KG, NUM_PRIMEIRO, NUM_TOPO, NUM_JS, DATA_TEXTO, DATA_SEMANA, DATA_LER, DURACAO_TEXTO,
    TEXTO_SEM_ACENTOS, TEXTO_COMPARAR, TEXTO_ORDENAR, BIBLIOTECA_EXERCICIOS, BIBLIOTECA_LISTAS, BIBLIOTECA_ROTINAS, BIBLIOTECA_HEVY,
    CATALOGO_NOVO, CATALOGO_VISIVEIS, CATALOGO_PESQUISAR, ANALISE_NOVA, ANALISE_ORDEM, ANALISE_PESO, ANALISE_ESTAT, ANALISE_ESTATS,
    ANALISE_ULTIMO, ANALISE_JA_FEITO, ANALISE_SESSOES, ANALISE_OCORRENCIAS, ANALISE_MELHOR_ANTES, ANALISE_RECORDES,
    ANALISE_RECORDE_VIVO, SERIE_TEXTO, SERIE_EXTRA, SERIE_DETALHE, SERIE_ROTULOS, SERIE_1RM, SERIE_PRINCIPAL, SERIE_VOLUME,
    SS_NORMALIZAR, SS_ALTERNAR, SS_TIRAR, SS_LIGADO, SS_LETRAS, SS_MOVER, SS_REMOVER, TREINO_EX_NOVO, TREINO_COMECAR,
    TREINO_SERIE_ANTERIOR, TREINO_ANTERIOR, TREINO_PLACEHOLDER, TREINO_LINHAS, TREINO_USAR_ANTERIOR, TREINO_NOVA_SERIE,
    TREINO_ALTERNAR_FEITO, TREINO_MARCAR, TREINO_SUGESTAO, TREINO_DICA_SUGESTAO, TREINO_AQUECIMENTO, TREINO_DICA_AQUECIMENTO,
    TREINO_SERIES_AQUECIMENTO, TREINO_TEXTO_AQUECIMENTO, TREINO_JUNTAR_EXS, TREINO_TROCAR_EX, TREINO_META_EX, TREINO_PROXIMA,
    TREINO_CONTAGEM, TREINO_CONSTRUIR, TREINO_PREPARAR_FIM, TREINO_FINALIZAR, TREINO_GUARDAR_EDICAO, TREINO_PREPARAR_EDICAO,
    TREINO_MUDAR_DURACAO, ROTINAS_ORDENAR, ROTINAS_REORDENAR, ROTINAS_MOVER, ROTINAS_ARRASTAR, ROTINAS_PROXIMA_ORDEM,
    ROTINAS_EXEMPLOS, ROTINAS_DE_TREINO, ROTINAS_ATUALIZADA, ROTINAS_MUDOU, ROTINAS_LER_SERIES, ROTINAS_META, PROGRESSO_NOVO,
    PROGRESSO_BARRAS, PROGRESSO_CALENDARIO, PROGRESSO_DIA, PROGRESSO_KG_T, PROGRESSO_TEXTO_BARRA, EXERCICIO_NOVO, EXERCICIO_SERIE,
    EXERCICIO_HISTORICO, EXERCICIO_VALOR, GRAFICO_ESCALA, GRAFICO_GRELHA, GRAFICO_ROTULO, GRAFICO_DESENHAR, MEDIDAS_ULTIMOS,
    MEDIDAS_VARIACAO, MEDIDAS_MOSAICOS, MEDIDAS_TEXTO, MEDIDAS_CARTAO, MEDIDAS_CRIAR, CSV_TREINOS, CSV_MEDIDAS, CSV_CELULA,
    HEVY_LER_CSV, HEVY_DATA, HEVY_ID, HEVY_SLUG, HEVY_RESUMO, HEVY_CONVERTER, HEVY_ANALISAR, HEVY_PACOTE, COPIA_LER, COPIA_ESCREVER,
    ARMAZEM_NOVO, ARMAZEM_APAGAR, MOTOR_ABRIR, MOTOR_ESTADO, MOTOR_ESCREVER, MOTOR_NOTAS, MOTOR_ATIVO_PRONTO, MOTOR_RONDA,
    MOTOR_LARGAR, MOTOR_PEDIDO, MOTOR_RESPOSTA, MOTOR_RECUSADO, MOTOR_EVENTO, MOTOR_GRAVAR,
}

/**
 * Entrada para a lógica em Rust (`rust/nucleo`): uma só função nativa, com os argumentos e o resultado no formato
 * binário de [Escritor] e [Leitor].
 */
internal object Nativo {
    init {
        System.loadLibrary("bigorna")
    }

    /** Corre a operação [op] com os primeiros [n] bytes de [args]. Um erro na lógica nativa dá `IllegalStateException`. */
    @JvmStatic
    private external fun chamar(op: Int, args: ByteArray, n: Int): ByteArray

    private val escritores = ThreadLocal<Escritor>()

    /** Escreve os argumentos com [args], corre [op] e lê o resultado com [ler]. */
    inline fun <T> op(op: Op, args: Escritor.() -> Unit, ler: Leitor.() -> T): T = Leitor(executar(op, args)).ler()

    /** Como [op], sem resultado para ler. */
    inline fun executar(op: Op, args: Escritor.() -> Unit): ByteArray {
        // o escritor da thread sai do sítio enquanto está a ser usado: os argumentos podem eles próprios chamar o Rust
        val w = tirar()
        try {
            w.args()
            return correr(op, w)
        } finally {
            devolver(w)
        }
    }

    fun tirar(): Escritor = escritores.get()?.also { escritores.set(null) } ?: Escritor()

    fun devolver(w: Escritor) {
        if (w.limpar()) escritores.set(w)
    }

    fun correr(op: Op, w: Escritor): ByteArray = chamar(op.ordinal, w.b, w.n)
}

/**
 * Objeto que vive do lado do Rust (histórico analisado, catálogo…). É libertado quando o Kotlin deixa de o usar: cada
 * [Alca] nova aproveita para libertar as que o coletor de lixo já recolheu.
 */
internal class Alca(val id: Long) {
    private class Ref(a: Alca, val id: Long) : PhantomReference<Alca>(a, fila)

    init {
        libertarMortas()
        vivas += Ref(this, id)
    }

    companion object {
        private val fila = ReferenceQueue<Alca>()
        private val vivas: MutableSet<Ref> = ConcurrentHashMap.newKeySet()

        fun libertarMortas() {
            while (true) {
                val r = fila.poll() as Ref? ?: return
                if (vivas.remove(r)) Nativo.executar(Op.LIBERTAR) { longo(r.id) }
            }
        }
    }
}
