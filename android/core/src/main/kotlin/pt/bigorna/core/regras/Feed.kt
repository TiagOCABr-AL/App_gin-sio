package pt.bigorna.core.regras

import pt.bigorna.core.dados.Partilhados
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.util.Datas
import pt.bigorna.core.util.Num

/** De quem se veem os treinos no menu Treinos. */
sealed interface Quem {
    data object Todos : Quem
    data object Eu : Quem
    data class Outro(val pessoa: Long) : Quem
}

/** Um treino do menu Treinos; [pessoa] null = da própria pessoa. */
data class ItemFeed(val pessoa: Long?, val treino: Treino)

/** Linha de exercício de um cartão do menu: `"3 × Supino com halteres"` e a melhor série. */
data class LinhaFeed(val texto: String, val melhor: String)

/**
 * Cartão de um treino no menu Treinos, com os textos prontos.
 * @property volume null se não houver carga.
 * @property resto exercícios que não couberam em [linhas] (`"e mais 2 exercícios"`) ou null.
 */
data class CartaoFeed(
    val pessoa: Long?,
    val id: String,
    val quem: String,
    val quando: String,
    val nome: String,
    val prs: Int,
    val duracao: String,
    val volume: String?,
    val series: Int,
    val linhas: List<LinhaFeed>,
    val resto: String?,
) {
    val inicial: String get() = quem.trim().take(1).uppercase(Datas.PT).ifEmpty { "?" }
}

/** Menu Treinos: os treinos de toda a gente, do mais recente para o mais antigo (`vTreinos` e `cartaoFeed` da web). */
object Feed {
    const val PAGINA = 30
    private const val MAX_LINHAS = 4

    /**
     * Junta os treinos da própria pessoa ([meus]) com os dos [outros]. Enquanto houver treinos dos outros por ler, os
     * meus só vão até ao mais antigo que já se leu, para não aparecerem fora de ordem.
     */
    fun juntar(meus: List<Treino>, outros: Partilhados, quem: Quem): List<ItemFeed> {
        val ate = if (outros.mais) outros.treinos.lastOrNull()?.treino?.inicio ?: Long.MAX_VALUE else Long.MIN_VALUE
        val deles = when (quem) {
            Quem.Todos -> outros.treinos
            Quem.Eu -> emptyList()
            is Quem.Outro -> outros.treinos.filter { it.pessoa == quem.pessoa }
        }.map { ItemFeed(it.pessoa, it.treino) }
        val proprios = when (quem) {
            Quem.Todos -> meus.filter { it.inicio >= ate }
            Quem.Eu -> meus
            is Quem.Outro -> emptyList()
        }.map { ItemFeed(null, it) }
        return (proprios + deles).sortedByDescending { it.treino.inicio }
    }

    /** Há treinos mais antigos para mostrar, além dos [ver] que se veem? */
    fun haMais(itens: Int, ver: Int, outros: Partilhados, quem: Quem): Boolean = itens > ver || (quem != Quem.Eu && outros.mais)

    /** Subtítulo do menu. */
    fun subtitulo(pessoas: Int): String = when (pessoas) {
        0 -> "Do mais recente para o mais antigo"
        1 -> "Os teus e os de 1 pessoa, do mais recente para o mais antigo"
        else -> "Os teus e os de $pessoas pessoas, do mais recente para o mais antigo"
    }

    /** Cartão de [item]; [quem] é o nome da pessoa e [analise] a que conhece os exercícios dela. */
    fun cartao(item: ItemFeed, quem: String, analise: Analise, agora: Long): CartaoFeed {
        val t = item.treino
        val est = analise.estat(t)
        val resto = t.exercicios.size - MAX_LINHAS
        return CartaoFeed(
            pessoa = item.pessoa,
            id = t.id,
            quem = quem,
            quando = Datas.quandoFoi(t.inicio, agora),
            nome = t.nome.ifBlank { "Treino" },
            prs = t.prs ?: 0,
            duracao = Datas.fmtDur((t.fim ?: t.inicio) - t.inicio),
            volume = if (est.volume > 0) "${Num.fmtKg(est.volume)} kg" else null,
            series = est.series,
            linhas = t.exercicios.take(MAX_LINHAS).map { e ->
                val x = analise.ex(e.exId)
                LinhaFeed("${e.series.size} × ${x.nome}", TextoSerie.de(x.tipo, melhorSerie(x.tipo, e.series)))
            },
            resto = if (resto > 0) "e mais $resto ${if (resto == 1) "exercício" else "exercícios"}" else null,
        )
    }

    /** A melhor série sem contar aquecimentos (a primeira em caso de empate); só com aquecimentos, a primeira. */
    fun melhorSerie(tipo: TipoEx, series: List<Serie>): Serie? =
        series.filter { it.tipo != TipoSerie.A }.maxByOrNull { Recordes.principal(tipo, it) } ?: series.firstOrNull()
}
