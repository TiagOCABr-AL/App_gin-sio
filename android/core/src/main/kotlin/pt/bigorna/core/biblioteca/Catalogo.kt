package pt.bigorna.core.biblioteca

import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.nativo.Alca
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import pt.bigorna.core.util.Constantes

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

    /** O catálogo do lado do Rust. */
    internal val alca: Alca by lazy { Alca(Nativo.op(Op.CATALOGO_NOVO, { lista(proprios) { exercicio(it) } }) { longo() }) }

    /** Biblioteca + próprios, pela ordem das posições que o Rust devolve. */
    private val todos: List<Exercicio> = Biblioteca.EXERCICIOS + proprios

    /** O exercício existe (biblioteca ou próprio, mesmo apagado). */
    fun existe(id: String): Boolean = mapa.containsKey(id)

    /**
     * Biblioteca + próprios não apagados, por nome (`todosEx()` da web).
     */
    val visiveis: List<Exercicio> by lazy { Nativo.op(Op.CATALOGO_VISIVEIS, { alca(alca) }) { lista { todos[int()] } } }

    /** O exercício aparece nas listas (existe e não está apagado). */
    fun visivel(id: String): Boolean = mapa[id]?.let { !it.apagado || Biblioteca.EXERCICIOS.any { b -> b.id == id } } ?: false

    /**
     * Lista do seletor de exercícios (`escolherEx`): filtra por grupo e equipamento (vazio/null = todos) e por
     * [pesquisa] (contém, em minúsculas e sem acentos), e ordena pelo nº de usos nos 60 treinos mais recentes
     * (desc; desempate estável pela ordem alfabética). [treinos] por início descendente.
     */
    fun pesquisar(pesquisa: String, grupo: String?, equip: String?, treinos: List<Treino>): List<Exercicio> = Nativo.op(
        Op.CATALOGO_PESQUISAR,
        {
            alca(alca); texto(pesquisa); texto(grupo.orEmpty()); texto(equip.orEmpty())
            textos(treinos.subList(0, minOf(60, treinos.size)).flatMap { t -> t.exercicios.map { it.exId } })
        },
    ) { lista { todos[int()] } }

    companion object {
        /** Exercício que substitui um id desconhecido. */
        fun removido(id: String): Exercicio =
            Exercicio(id = id, nome = Constantes.EX_REMOVIDO, grupo = "", equip = "", tipo = TipoEx.KG)

        /** Comparador de textos como `localeCompare(…, 'pt')`. */
        fun comparadorTexto(): Comparator<String> =
            Comparator { a, b -> Nativo.op(Op.TEXTO_COMPARAR, { texto(a); texto(b) }) { int() } }

        /** Ordena exercícios por nome (ordem alfabética portuguesa). */
        fun ordenarPorNome(lista: List<Exercicio>): List<Exercicio> =
            Nativo.op(Op.TEXTO_ORDENAR, { lista(lista) { texto(it.nome) } }) { lista { lista[int()] } }

        /** Minúsculas e sem acentos (NFD sem marcas), para pesquisar: `"Elevação"` → `"elevacao"`. */
        fun semAcentos(t: String): String = Nativo.op(Op.TEXTO_SEM_ACENTOS, { texto(t) }) { texto() }
    }
}
