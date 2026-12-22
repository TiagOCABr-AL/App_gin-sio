package pt.bigorna.core.biblioteca

import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.util.Constantes
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * Resolução de exercícios por id (biblioteca + criados pelo utilizador). Construir **uma vez por Estado**.
 *
 * Como `ex(id)`/`todosEx()` da web: os próprios sobrepõem-se à biblioteca se tiverem o mesmo id; os apagados
 * (soft delete) continuam resolvíveis por id mas não aparecem em [visiveis].
 */
class Catalogo(proprios: List<Exercicio>) {
    private val mapa: HashMap<String, Exercicio> = HashMap<String, Exercicio>((Biblioteca.EXERCICIOS.size + proprios.size) * 2).apply {
        for (e in Biblioteca.EXERCICIOS) put(e.id, e)
        for (e in proprios) put(e.id, e)
    }

    /** Exercício com este id; desconhecido → `"Exercício removido"` (grupo e equipamento vazios, tipo kg). */
    fun ex(id: String): Exercicio = mapa[id] ?: removido(id)

    /** O exercício existe (biblioteca ou próprio, mesmo apagado). */
    fun existe(id: String): Boolean = mapa.containsKey(id)

    /**
     * Biblioteca + próprios não apagados, por nome com `Collator` pt-PT (`todosEx()` da web).
     */
    val visiveis: List<Exercicio> by lazy {
        ordenarPorNome(Biblioteca.EXERCICIOS + proprios.filter { !it.apagado })
    }

    private val idsVisiveis: Set<String> by lazy { visiveis.mapTo(HashSet()) { it.id } }

    /** O exercício aparece nas listas (existe e não está apagado). */
    fun visivel(id: String): Boolean = id in idsVisiveis

    /**
     * Lista do seletor de exercícios (`escolherEx`): filtra por grupo e equipamento (vazio/null = todos) e por
     * [pesquisa] (contém, em minúsculas e sem acentos), e ordena pelo nº de usos nos 60 treinos mais recentes
     * (desc; desempate estável pela ordem alfabética). [treinos] por início descendente.
     */
    fun pesquisar(pesquisa: String, grupo: String?, equip: String?, treinos: List<Treino>): List<Exercicio> {
        val q = semAcentos(pesquisa.trim())
        val usados = HashMap<String, Int>()
        for (t in treinos.asSequence().take(60)) for (x in t.exercicios) usados.merge(x.exId, 1, Int::plus)
        return visiveis
            .filter { x ->
                (grupo.isNullOrEmpty() || x.grupo == grupo) &&
                    (equip.isNullOrEmpty() || x.equip == equip) &&
                    (q.isEmpty() || semAcentos(x.nome).contains(q))
            }
            .sortedByDescending { usados[it.id] ?: 0 }
    }

    companion object {
        /** Exercício que substitui um id desconhecido. */
        fun removido(id: String): Exercicio =
            Exercicio(id = id, nome = Constantes.EX_REMOVIDO, grupo = "", equip = "", tipo = TipoEx.KG)

        private val LOCALE_PT: Locale = Locale.forLanguageTag("pt-PT")
        private val MARCAS = Regex("\\p{M}+")

        /** Novo `Collator` pt-PT (o `Collator` não é seguro entre threads: criar um por ordenação). */
        fun collator(): Collator = Collator.getInstance(LOCALE_PT)

        /** Comparador de textos como `localeCompare(…, 'pt')`. */
        fun comparadorTexto(): Comparator<String> {
            val c = collator()
            return Comparator { a, b -> c.compare(a, b) }
        }

        /** Ordena exercícios por nome (Collator pt-PT), com chaves de colação pré-calculadas. */
        fun ordenarPorNome(lista: List<Exercicio>): List<Exercicio> {
            val c = collator()
            return lista.map { c.getCollationKey(it.nome) to it }.sortedBy { it.first }.map { it.second }
        }

        /** Minúsculas e sem acentos (NFD sem marcas), para pesquisar: `"Elevação"` → `"elevacao"`. */
        fun semAcentos(t: String): String =
            MARCAS.replace(Normalizer.normalize(t.lowercase(Locale.ROOT), Normalizer.Form.NFD), "")
    }
}
