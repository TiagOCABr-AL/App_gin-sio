package pt.bigorna.core.regras

import pt.bigorna.core.biblioteca.Biblioteca
import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.biblioteca.TiposEx
import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.modelo.ExRotina
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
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
    fun ordenar(lista: List<Rotina>): List<Rotina> {
        val c = Catalogo.comparadorTexto()
        return lista.sortedWith(compareBy<Rotina> { it.ordem }.thenComparing({ it.nome }, c))
    }

    /** `ordem` de uma rotina nova: `max(-1, ordens) + 1` (0 sem rotinas). */
    fun proximaOrdem(lista: List<Rotina>): Int = maxOf(-1, lista.maxOfOrNull { it.ordem } ?: -1) + 1

    /**
     * Aplica uma nova ordem ([ids] pela ordem desejada): devolve **só** as rotinas cuja `ordem` muda
     * (`ordem = índice`), para gravar uma a uma.
     */
    fun reordenar(rotinas: List<Rotina>, ids: List<String>): List<Rotina> {
        val mapa = rotinas.associateBy { it.id }
        return ids.mapIndexedNotNull { k, id -> mapa[id]?.takeIf { it.ordem != k }?.copy(ordem = k) }
    }

    /**
     * Setas "↑"/"↓" no modo ordenar: troca a rotina [id] com a vizinha ([d] = -1 ou +1) na lista [ordenadas]
     * (pela ordem mostrada) e devolve as rotinas a gravar (vazio se não há vizinha).
     */
    fun mover(ordenadas: List<Rotina>, id: String, d: Int): List<Rotina> {
        val ids = ordenadas.map { it.id }.toMutableList()
        val k = ids.indexOf(id)
        val j = k + d
        if (k < 0 || j !in ids.indices) return emptyList()
        ids[k] = ids[j].also { ids[j] = ids[k] }
        return reordenar(ordenadas, ids)
    }

    /** Move a rotina da posição [de] para [para] (arrastar) e devolve as rotinas a gravar. */
    fun arrastar(ordenadas: List<Rotina>, de: Int, para: Int): List<Rotina> {
        if (de !in ordenadas.indices || para !in ordenadas.indices || de == para) return emptyList()
        val ids = ordenadas.map { it.id }.toMutableList()
        ids.add(para, ids.removeAt(de))
        return reordenar(ordenadas, ids)
    }

    // ---------- criar ----------

    /** Rotina nova vazia (editor "Nova rotina"). */
    fun nova(rotinas: List<Rotina>, id: String = Ids.novo()): Rotina =
        Rotina(id = id, nome = "", notas = "", ordem = proximaOrdem(rotinas), exercicios = emptyList())

    /** As 4 rotinas de exemplo, com notas de exemplo, `ordem = existentes + k`, kg null e descanso 90. */
    fun exemplos(existentes: Int, novoId: () -> String = Ids::novo): List<Rotina> =
        Biblioteca.ROTINAS_EXEMPLO.mapIndexed { k, r ->
            r.copy(
                id = novoId(),
                notas = Constantes.NOTAS_EXEMPLO,
                ordem = existentes + k,
                exercicios = r.exercicios.map { ExRotina(exId = it.exId, series = it.series, reps = it.reps, kg = null, descanso = 90, ss = null) },
            )
        }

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
        exercicios = t.exercicios.map { e ->
            val u = e.series.lastOrNull()
            ExRotina(
                exId = e.exId,
                series = e.series.count { it.tipo != TipoSerie.A }.takeIf { it != 0 } ?: e.series.size,
                reps = (u?.reps ?: u?.seg)?.let { Num.js(it) } ?: "",
                kg = u?.kg,
                descanso = e.descanso ?: Constantes.DESCANSO_DEF,
                ss = e.ss?.ifEmpty { null },
            )
        },
    )

    // ---------- editor ----------

    /** Exercício acrescentado no editor: 3 séries, `"30"` (tempo) ou `"10"`, sem kg, descanso das definições. */
    fun exNovo(exId: String, catalogo: Catalogo, def: Definicoes): ExRotina =
        ExRotina(exId = exId, series = Constantes.SERIES_DEF, reps = TiposEx.repsPorDefeito(catalogo.ex(exId).tipo), kg = null, descanso = def.descanso)

    /** "Adicionar exercícios": acrescenta cada id pela ordem de seleção. */
    fun adicionar(r: Rotina, ids: List<String>, catalogo: Catalogo, def: Definicoes): Rotina =
        r.copy(exercicios = r.exercicios + ids.map { exNovo(it, catalogo, def) })

    /** "↑"/"↓" no editor ([d] = -1/+1); nos extremos não muda. Normaliza os supersets. */
    fun moverEx(r: Rotina, i: Int, d: Int, novoSs: () -> String = Ids::superset): Rotina {
        val k = i + d
        if (i !in r.exercicios.indices || k !in r.exercicios.indices || d == 0) return r
        val l = r.exercicios.toMutableList()
        l.add(k, l.removeAt(i))
        return r.copy(exercicios = Supersets.normalizar(l, novoSs))
    }

    /** "×" (remover, sem confirmação). Normaliza os supersets. */
    fun removerEx(r: Rotina, i: Int, novoSs: () -> String = Ids::superset): Rotina {
        if (i !in r.exercicios.indices) return r
        return r.copy(exercicios = Supersets.normalizar(r.exercicios.filterIndexed { k, _ -> k != i }, novoSs))
    }

    /** "+ Superset com o seguinte" / "Separar do seguinte". */
    fun alternarSuperset(r: Rotina, i: Int, novoSs: () -> String = Ids::superset): Rotina =
        r.copy(exercicios = Supersets.alternar(r.exercicios, i, novoSs))

    private inline fun mudaEx(r: Rotina, i: Int, f: (ExRotina) -> ExRotina): Rotina {
        if (i !in r.exercicios.indices) return r
        return r.copy(exercicios = r.exercicios.toMutableList().also { it[i] = f(it[i]) })
    }

    /** Campo "Séries": `num(texto) || 1`, limitado a 1..20 (inteiro). */
    fun lerSeries(texto: String?): Int {
        val v = Num.ler(texto)?.takeIf { it != 0.0 } ?: 1.0
        return v.coerceIn(Constantes.SERIES_MIN.toDouble(), Constantes.SERIES_MAX.toDouble()).toInt()
    }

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
    fun meta(r: Rotina, catalogo: Catalogo): String {
        val n = r.exercicios.size
        if (n == 0) return "Sem exercícios"
        val grupos = r.exercicios.map { catalogo.ex(it.exId).grupo }.filter { it.isNotEmpty() }.distinct()
        val g = if (grupos.isEmpty()) "" else " · " + grupos.take(3).joinToString(", ") + if (grupos.size > 3) "…" else ""
        return "$n ${if (n == 1) "exercício" else "exercícios"}$g"
    }

    /** Subtítulo da lista: `"{n} rotina, sem limite"` / `"{n} rotinas, sem limite"`. */
    fun subtitulo(n: Int): String = "$n ${if (n == 1) "rotina" else "rotinas"}, sem limite"

    // ---------- terminar treino ----------

    /**
     * A estrutura do treino final difere da rotina? Compara `[exId, nº de séries, tem superset]` de cada
     * exercício, pela ordem.
     */
    fun estruturaMudou(rotina: Rotina, final: Treino): Boolean {
        val a = rotina.exercicios.map { Triple(it.exId, it.series, !it.ss.isNullOrEmpty()) }
        val b = final.exercicios.map { Triple(it.exId, it.series.size, !it.ss.isNullOrEmpty()) }
        return a != b
    }

    /**
     * "Atualizar a rotina … com estes exercícios e séries": por exercício final, séries = nº não‑A (ou todas),
     * reps e kg antigos da rotina para esse exId (a primeira ocorrência), ou da última série; descanso e
     * superset do treino.
     */
    fun atualizada(rotina: Rotina, final: Treino): Rotina = rotina.copy(
        exercicios = final.exercicios.map { e ->
            val old = rotina.exercicios.firstOrNull { it.exId == e.exId }
            val u = e.series.lastOrNull()
            ExRotina(
                exId = e.exId,
                series = e.series.count { it.tipo != TipoSerie.A }.takeIf { it != 0 } ?: e.series.size,
                reps = old?.reps ?: ((u?.reps ?: u?.seg)?.let { Num.js(it) } ?: ""),
                kg = old?.kg,
                descanso = e.descanso ?: Constantes.DESCANSO_DEF,
                ss = e.ss?.ifEmpty { null },
            )
        },
    )
}
