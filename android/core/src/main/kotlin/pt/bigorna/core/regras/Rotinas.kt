package pt.bigorna.core.regras

import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.biblioteca.TiposEx
import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.modelo.ExRotina
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.nativo.Escritor
import pt.bigorna.core.nativo.Leitor
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import pt.bigorna.core.util.Constantes
import pt.bigorna.core.util.Ids
import pt.bigorna.core.util.Num

/** Regras das rotinas: ordem, editor, exemplos, criar a partir de um treino e atualizar ao terminar. */
object Rotinas {
    /** Aviso ao guardar sem nome. */
    const val SEM_NOME = "Dá um nome à rotina"
    const val GUARDADA = "Rotina guardada"
    const val EXEMPLOS_CRIADOS = "Rotinas de exemplo criadas"
    const val ERRO_ORDEM = "Não consegui guardar a ordem"

    /** Confirmação de "Apagar rotina" (botão "Apagar"). */
    fun confirmarApagar(r: Rotina): String = "Apagar a rotina \"${r.nome}\"? Os treinos já feitos ficam no histórico."

    // ---------- ordem ----------

    /** Ordena por `ordem` ascendente, depois por nome (Collator pt). */
    fun ordenar(lista: List<Rotina>): List<Rotina> =
        Nativo.op(Op.ROTINAS_ORDENAR, { lista(lista) { int(it.ordem); texto(it.nome) } }) { lista { lista[int()] } }

    /** `ordem` de uma rotina nova: `max(-1, ordens) + 1` (0 sem rotinas). */
    fun proximaOrdem(lista: List<Rotina>): Int = Nativo.op(Op.ROTINAS_PROXIMA_ORDEM, { lista(lista) { int(it.ordem) } }) { int() }

    private fun Escritor.ordens(l: List<Rotina>) = lista(l) { texto(it.id); int(it.ordem) }

    /** Resultado das mudanças de ordem: posição da rotina e a `ordem` nova. */
    private fun Leitor.mudadas(l: List<Rotina>): List<Rotina> = lista { l[int()].copy(ordem = int()) }

    /**
     * Aplica uma nova ordem ([ids] pela ordem desejada): devolve **só** as rotinas cuja `ordem` muda
     * (`ordem = índice`), para gravar uma a uma.
     */
    fun reordenar(rotinas: List<Rotina>, ids: List<String>): List<Rotina> =
        Nativo.op(Op.ROTINAS_REORDENAR, { ordens(rotinas); textos(ids) }) { mudadas(rotinas) }

    /**
     * Setas "↑"/"↓" no modo ordenar: troca a rotina [id] com a vizinha ([d] = -1 ou +1) na lista [ordenadas]
     * (pela ordem mostrada) e devolve as rotinas a gravar (vazio se não há vizinha).
     */
    fun mover(ordenadas: List<Rotina>, id: String, d: Int): List<Rotina> =
        Nativo.op(Op.ROTINAS_MOVER, { ordens(ordenadas); texto(id); int(d) }) { mudadas(ordenadas) }

    /** Move a rotina da posição [de] para [para] (arrastar) e devolve as rotinas a gravar. */
    fun arrastar(ordenadas: List<Rotina>, de: Int, para: Int): List<Rotina> =
        Nativo.op(Op.ROTINAS_ARRASTAR, { ordens(ordenadas); int(de); int(para) }) { mudadas(ordenadas) }

    // ---------- criar ----------

    /** Rotina nova vazia (editor "Nova rotina"). */
    fun nova(rotinas: List<Rotina>, id: String = Ids.novo()): Rotina =
        Rotina(id = id, nome = "", notas = "", ordem = proximaOrdem(rotinas), exercicios = emptyList())

    /** As 4 rotinas de exemplo, com notas de exemplo, `ordem = existentes + k`, kg null e descanso 90. */
    fun exemplos(existentes: Int, novoId: () -> String = Ids::novo): List<Rotina> =
        Nativo.op(Op.ROTINAS_EXEMPLOS, { int(existentes) }) { comIds(novoId) { lista { rotina() } } }

    /** "Duplicar rotina": cópia com novo id, nome `"{nome} (cópia)"` e `ordem` no fim. */
    fun duplicar(r: Rotina, rotinas: List<Rotina>, id: String = Ids.novo()): Rotina =
        r.copy(id = id, nome = r.nome + " (cópia)", ordem = proximaOrdem(rotinas))

    /**
     * "Guardar como rotina" (`paraRotina`): nome do treino, notas vazias, `ordem` no fim; por exercício
     * séries = nº de séries não‑A (ou todas), reps = `String(última.reps ?? última.seg ?? "")`,
     * kg = última.kg, descanso (ou 90) e superset.
     */
    fun deTreino(t: Treino, rotinas: List<Rotina>, id: String = Ids.novo()): Rotina = Rotina(
        id = id,
        nome = t.nome,
        notas = "",
        ordem = proximaOrdem(rotinas),
        exercicios = Nativo.op(Op.ROTINAS_DE_TREINO, { treino(t) }) { lista { exRotina() } },
    )

    // ---------- editor ----------

    /** Exercício acrescentado no editor: 3 séries, `"30"` (tempo) ou `"10"`, sem kg, descanso das definições. */
    fun exNovo(exId: String, catalogo: Catalogo, def: Definicoes): ExRotina =
        ExRotina(exId = exId, series = Constantes.SERIES_DEF, reps = TiposEx.repsPorDefeito(catalogo.ex(exId).tipo), kg = null, descanso = def.descanso)

    /** "Adicionar exercícios": acrescenta cada id pela ordem de seleção. */
    fun adicionar(r: Rotina, ids: List<String>, catalogo: Catalogo, def: Definicoes): Rotina =
        r.copy(exercicios = r.exercicios + ids.map { exNovo(it, catalogo, def) })

    /** "↑"/"↓" no editor ([d] = -1/+1); nos extremos não muda. Normaliza os supersets. */
    fun moverEx(r: Rotina, i: Int, d: Int, novoSs: () -> String = Ids::superset): Rotina =
        Supersets.mover(r.exercicios, i, d, novoSs)?.let { r.copy(exercicios = it) } ?: r

    /** "×" (remover, sem confirmação). Normaliza os supersets. */
    fun removerEx(r: Rotina, i: Int, novoSs: () -> String = Ids::superset): Rotina =
        if (i !in r.exercicios.indices) r else r.copy(exercicios = Supersets.remover(r.exercicios, i, novoSs))

    /** "+ Superset com o seguinte" / "Separar do seguinte". */
    fun alternarSuperset(r: Rotina, i: Int, novoSs: () -> String = Ids::superset): Rotina =
        r.copy(exercicios = Supersets.alternar(r.exercicios, i, novoSs))

    private inline fun mudaEx(r: Rotina, i: Int, f: (ExRotina) -> ExRotina): Rotina {
        if (i !in r.exercicios.indices) return r
        return r.copy(exercicios = r.exercicios.toMutableList().also { it[i] = f(it[i]) })
    }

    /** Campo "Séries": `num(texto) || 1`, limitado a 1..20 (inteiro). */
    fun lerSeries(texto: String?): Int = Nativo.op(Op.ROTINAS_LER_SERIES, { texto(texto.orEmpty()) }) { int() }

    fun mudarSeries(r: Rotina, i: Int, texto: String?): Rotina = mudaEx(r, i) { it.copy(series = lerSeries(texto)) }

    /** Campo "Reps"/"Segundos" (texto livre). */
    fun mudarReps(r: Rotina, i: Int, reps: String): Rotina = mudaEx(r, i) { it.copy(reps = reps) }

    /** Campo "kg"/"+kg": `num(texto)` (vazio → null). */
    fun mudarKg(r: Rotina, i: Int, texto: String?): Rotina = mudaEx(r, i) { it.copy(kg = Num.ler(texto)) }

    /** Seletor "Descanso". */
    fun mudarDescanso(r: Rotina, i: Int, seg: Int): Rotina = mudaEx(r, i) { it.copy(descanso = seg) }

    /** "Guardar": nome aparado; null se ficar vazio (aviso [SEM_NOME]). */
    fun paraGuardar(r: Rotina): Rotina? {
        val nome = r.nome.trim()
        return if (nome.isEmpty()) null else r.copy(nome = nome)
    }

    // ---------- lista ----------

    /**
     * Meta do cartão: `"{n} exercício|exercícios"` + `" · "` + até 3 grupos distintos (ordem de aparição,
     * `", "`, `"…"` se mais) ou `"Sem exercícios"`.
     */
    fun meta(r: Rotina, catalogo: Catalogo): String =
        Nativo.op(Op.ROTINAS_META, { alca(catalogo.alca); lista(r.exercicios) { texto(it.exId) } }) { texto() }

    /** Subtítulo da lista: `"{n} rotina, sem limite"` / `"{n} rotinas, sem limite"`. */
    fun subtitulo(n: Int): String = "$n ${if (n == 1) "rotina" else "rotinas"}, sem limite"

    // ---------- terminar treino ----------

    /**
     * A estrutura do treino final difere da rotina? Compara `[exId, nº de séries, tem superset]` de cada
     * exercício, pela ordem.
     */
    fun estruturaMudou(rotina: Rotina, final: Treino): Boolean =
        Nativo.op(Op.ROTINAS_MUDOU, { rotina(rotina); treino(final) }) { sim() }

    /**
     * "Atualizar a rotina … com estes exercícios e séries": por exercício final, séries = nº não‑A (ou todas),
     * reps e kg antigos da rotina para esse exId (a primeira ocorrência), ou da última série; descanso e
     * superset do treino.
     */
    fun atualizada(rotina: Rotina, final: Treino): Rotina =
        rotina.copy(exercicios = Nativo.op(Op.ROTINAS_ATUALIZADA, { rotina(rotina); treino(final) }) { lista { exRotina() } })
}
