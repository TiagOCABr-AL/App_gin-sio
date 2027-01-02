package pt.bigorna.core.io

import java.time.ZoneId
import pt.bigorna.core.dados.Pacote
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import pt.bigorna.core.util.Datas
import pt.bigorna.core.util.Ids

/** Resultado da conversão das linhas do CSV (antes de olhar para o estado atual, exceto os exercícios existentes). */
data class ConversaoHevy(
    /** Treinos pela ordem em que aparecem no ficheiro, com `importado = "hevy"` e supersets normalizados. */
    val treinos: List<Treino>,
    /** Exercícios próprios a criar (nomes que não estão na tabela do Hevy nem já existem), pela ordem de aparição. */
    val novos: List<Exercicio>,
    /** Linhas sem data de início válida ou sem nome de exercício. */
    val ignoradas: Int,
)

/**
 * Tudo o que o diálogo "Importar do Hevy" mostra (spec §10.6). Obter com [HevyCsv.analisar]; se [treinos] estiver vazio,
 * mostrar [HevyCsv.SEM_TREINOS] em vez do diálogo.
 */
data class ImportacaoHevy(
    val treinos: List<Treino>,
    val novos: List<Exercicio>,
    val ignoradas: Int,
    /** Treinos com um id que já existe (vão ser atualizados). */
    val repetidos: Int,
    /** Nº de exercícios distintos. */
    val exercicios: Int,
    /** Nº total de séries (aquecimentos incluídos). */
    val series: Int,
    /** Menor e maior início (ms); 0 se não houver treinos. */
    val inicio: Long,
    val fim: Long,
    /**
     * Rotinas sugeridas: treinos começados nos 60 dias antes do último (estritamente depois de `fim − 60 d`), mais recente
     * primeiro, um por nome, sem os nomes que já são rotinas. Na UI vêm todas marcadas.
     */
    val sugestoes: List<Treino>,
) {
    /** Mosaicos `{n}` / rótulo: treinos, exercícios, séries. */
    val mosaicos: List<Pair<String, String>>
        get() = listOf(treinos.size.toString() to "treinos", exercicios.toString() to "exercícios", series.toString() to "séries")

    /** `"De {fDataAno} a {fDataAno}."` + aviso dos repetidos. */
    val textoPeriodo: String get() = textoPeriodo(ZoneId.systemDefault())

    /** [textoPeriodo] com o fuso indicado. */
    fun textoPeriodo(zona: ZoneId): String =
        "De ${Datas.fDataAno(inicio, zona)} a ${Datas.fDataAno(fim, zona)}." +
            (if (repetidos > 0) " $repetidos destes treinos já tinham sido importados e vão ser atualizados, sem duplicar." else "")

    /** Texto pequeno: exercícios novos (ou todos reconhecidos), aviso das versões com peso, linhas ignoradas. */
    val textoMeta: String
        get() = buildString {
            if (novos.isNotEmpty()) {
                append("${novos.size} exercícios não estão na biblioteca e vão ser criados com o nome do Hevy: ")
                append(novos.joinToString(", ") { it.nome })
                append(". Depois podes editá-los em Exercícios.")
            } else {
                append("Todos os exercícios foram reconhecidos e associados aos da biblioteca.")
            }
            append(" Elevações e flexões com peso ficam como exercícios separados das versões sem peso.")
            if (ignoradas > 0) append(" $ignoradas linhas sem data ou exercício foram ignoradas.")
        }

    /** Título da lista de sugestões (só se [sugestoes] não estiver vazia). */
    val tituloSugestoes: String get() = "Criar rotinas a partir dos treinos dos últimos 60 dias"

    /** Texto pequeno ao lado do nome de uma sugestão: `"({n} exercícios)"`. */
    fun metaSugestao(t: Treino): String = "(${t.exercicios.size} exercícios)"
}

/**
 * Importação do `workouts.csv` do Hevy, com paridade exata com a app web (`lerCSV`, `dataHevy`, `converterHevy`,
 * `importarHevy`): os ids dos treinos (`"h" + djb2`) e dos exercícios (`"c-hevy-" + slug`) são iguais bit a bit,
 * para que voltar a importar atualize em vez de duplicar, também com dados importados pela web.
 */
object HevyCsv {

    const val SEM_TREINOS = "Não encontrei treinos neste ficheiro. Confirma que é o workouts.csv do Hevy."
    const val A_IMPORTAR = "A importar…"
    const val NOTAS_ROTINA = "Criada a partir do Hevy."

    /** Mensagem de erro de leitura: `"Não consegui ler o ficheiro: {mensagem}"`. */
    fun erroLeitura(mensagem: String?): String = "Não consegui ler o ficheiro: ${mensagem.orEmpty()}"

    /** Mensagem final: `"Importados {n} treinos"` + `" e {k} rotinas"` + `"."`. */
    fun mensagemImportados(treinos: Int, rotinas: Int): String =
        "Importados $treinos treinos" + (if (rotinas > 0) " e $rotinas rotinas" else "") + "."

    // ------------------------------------------------------------------ CSV

    /**
     * Lê CSV (RFC 4180 tolerante): `"` alterna o modo entre aspas, `""` dentro de aspas é uma aspa, `,` separa,
     * `\n`, `\r` ou `\r\n` terminam a linha fora de aspas; a última linha conta se não estiver vazia.
     * A primeira linha é o cabeçalho (cada nome sem espaços à volta e sem BOM). Linhas com menos de 2 células são
     * ignoradas; células em falta ficam "".
     */
    fun lerCsv(texto: String): List<Map<String, String>> = Nativo.op(Op.HEVY_LER_CSV, { texto(texto) }) {
        val cab = textos()
        lista { textos() }.map { l -> cab.withIndex().associateTo(LinkedHashMap()) { (j, h) -> h to l.getOrElse(j) { "" } } }
    }

    // ------------------------------------------------------------------ datas

    /**
     * Data do Hevy em ms (`dataHevy`), por esta ordem (hora local de [zona]):
     * 1. `Nov 26, 2026, 7:06 AM` (procura em qualquer ponto do texto);
     * 2. `26 Nov 2026, 07:06`;
     * 3. ISO 8601 (só data = UTC, com hora e sem fuso = local, como `Date.parse`), `AAAA-MM-DD HH:MM[:SS]` (o formato do
     *    nosso CSV) e `MM/DD/AAAA HH:MM`. Outra coisa → null.
     * Meses em inglês ou português (3 primeiras letras). 12 h: PM e h < 12 → +12; AM e h = 12 → 0.
     */
    fun data(t: String, zona: ZoneId = ZoneId.systemDefault()): Long? =
        Nativo.op(Op.HEVY_DATA, { texto(t); zona(zona) }) { longoOu() }

    // ------------------------------------------------------------------ ids

    /**
     * djb2 com a semântica de 32 bits do JavaScript (`resumoHash`): `h = 5381`; por cada unidade UTF-16 `c`:
     * `h = (Math.imul(h, 33) ^ c) >>> 0`; resultado em base 36, minúsculas.
     */
    fun resumoHash(t: String): String = Nativo.op(Op.HEVY_RESUMO, { texto(t) }) { texto() }

    /** Id do treino importado: `"h" + resumoHash(title + "|" + start_time)` (textos em bruto). */
    fun idTreino(titulo: String, inicio: String): String = "h" + resumoHash("$titulo|$inicio")

    /**
     * Slug como na web: minúsculas, NFD, sem marcas combinantes, cada sequência fora de `[a-z0-9]` vira `-`,
     * sem `-` no início/fim, no máximo 50 caracteres (cortado depois, por isso pode acabar em `-`).
     */
    fun slug(t: String): String = Nativo.op(Op.HEVY_SLUG, { texto(t) }) { texto() }

    /** Id do exercício para um nome do Hevy (já aparado): da tabela [HevyNomes] ou `"c-hevy-" + slug`. */
    fun idExercicio(titulo: String): String = Nativo.op(Op.HEVY_ID, { texto(titulo) }) { texto() }

    // ------------------------------------------------------------------ conversão

    /**
     * Converte as linhas do CSV em treinos e exercícios novos (`converterHevy`).
     * @param existentes ids dos exercícios próprios que já existem (apagados incluídos): esses não são criados de novo.
     * @param novoSs gerador de ids de superset (`"s" + uid`), para testes.
     */
    fun converter(
        linhas: List<Map<String, String>>,
        existentes: Set<String>,
        zona: ZoneId = ZoneId.systemDefault(),
        novoSs: () -> String = Ids::superset,
    ): ConversaoHevy = Nativo.op(
        Op.HEVY_CONVERTER,
        { lista(linhas) { l -> lista(l.entries) { texto(it.key); texto(it.value) } }; textos(existentes); zona(zona) },
    ) { comIds(novoSs) { ConversaoHevy(lista { treino() }, lista { exercicio() }, int()) } }

    /**
     * Lê o ficheiro e prepara o diálogo de confirmação, comparando com o [estado] atual.
     * Não lança exceções para CSV mal formado (o leitor é tolerante); um ficheiro sem treinos dá [ImportacaoHevy.treinos] vazio.
     */
    fun analisar(
        texto: String,
        estado: Estado,
        zona: ZoneId = ZoneId.systemDefault(),
        novoSs: () -> String = Ids::superset,
    ): ImportacaoHevy = Nativo.op(
        Op.HEVY_ANALISAR,
        {
            texto(texto)
            lista(estado.exercicios) { texto(it.id) }; lista(estado.treinos) { texto(it.id) }; lista(estado.rotinas) { texto(it.nome) }
            zona(zona)
        },
    ) {
        comIds(novoSs) {
            val treinos = lista { treino() }
            ImportacaoHevy(treinos, lista { exercicio() }, int(), int(), int(), int(), longo(), longo(), lista { treinos[int()] })
        }
    }

    /**
     * O que gravar depois de "Importar" (upsert por id com `Repositorio.importar`):
     * - exercícios novos;
     * - os treinos, com `prs` recalculado contra o histórico junto (os treinos com o mesmo id são substituídos);
     * - uma rotina por cada sugestão escolhida ([escolhidas]), com `ordem` a seguir às existentes.
     * Para a mensagem final usar [mensagemImportados] com `pacote.treinos.size` e `pacote.rotinas.size`.
     */
    fun pacote(
        imp: ImportacaoHevy,
        escolhidas: List<Treino>,
        estado: Estado,
        novoId: () -> String = Ids::novo,
    ): Pacote = Nativo.op(
        Op.HEVY_PACOTE,
        {
            treinos(imp.treinos); lista(imp.novos) { exercicio(it) }; treinos(escolhidas)
            treinos(estado.treinos); lista(estado.exercicios) { exercicio(it) }
        },
    ) {
        val comPrs = ints().mapIndexed { k, prs -> imp.treinos[k].copy(prs = prs) }
        val base = estado.rotinas.size
        var k = 0
        val rotinas = lista {
            Rotina(novoId(), escolhidas[k].nome, NOTAS_ROTINA, base + k++, lista { exRotina() })
        }
        Pacote(rotinas = rotinas, treinos = comPrs, exercicios = imp.novos)
    }
}
