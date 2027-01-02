package pt.bigorna.core.regras

import pt.bigorna.core.biblioteca.TiposEx
import pt.bigorna.core.modelo.CampoSerie
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.nativo.Alca
import pt.bigorna.core.nativo.Escritor
import pt.bigorna.core.nativo.Leitor
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import pt.bigorna.core.regras.Analise.Companion.recordeVivo
import pt.bigorna.core.regras.Analise.Companion.recordes
import pt.bigorna.core.util.Ids
import pt.bigorna.core.util.Num

/**
 * Objetivo de um exercício ao começar um treino (vem da rotina, de "Repetir" ou de nada).
 * Campos null = não definidos (como `undefined` na web).
 */
data class AlvoEx(
    val exId: String,
    val series: Int? = null,
    val reps: String? = null,
    val kg: Double? = null,
    val descanso: Int? = null,
    val ss: String? = null,
)

/** O que se passa a `comecar(...)`: nome, rotina de origem e exercícios. */
data class ModeloTreino(
    val nome: String? = null,
    val rotinaId: String? = null,
    val exercicios: List<AlvoEx> = emptyList(),
) {
    companion object {
        /** "Começar" uma rotina: séries, reps, kg, descanso e superset da rotina. */
        fun deRotina(r: Rotina): ModeloTreino = ModeloTreino(
            nome = r.nome, rotinaId = r.id,
            exercicios = r.exercicios.map { AlvoEx(it.exId, it.series, it.reps, it.kg, it.descanso, it.ss) },
        )

        /** "Repetir este treino": mesmo nome e rotina; por exercício o nº de séries, descanso e superset (sem objetivo). */
        fun repetir(t: Treino): ModeloTreino = ModeloTreino(
            nome = t.nome, rotinaId = t.rotinaId,
            exercicios = t.exercicios.map { AlvoEx(it.exId, series = it.series.size, descanso = it.descanso, ss = it.ss?.ifEmpty { null }) },
        )
    }
}

/**
 * Resultado de tocar no ✓ de uma série.
 * - [treino]: o treino novo (mesmo com [erro]: os campos vazios já foram preenchidos com os placeholders, como na web);
 * - [erro]: aviso a mostrar (`"Preenche kg e Reps antes de marcar"`), a série não foi marcada;
 * - [recorde]: novo recorde ao vivo (mostrar o aviso dourado);
 * - [descanso]: segundos de descanso a iniciar (null = não iniciar);
 * - [irPara]: índice do exercício para onde fazer scroll (primeira série por fazer, centrada).
 */
data class ResultadoMarcar(
    val treino: Treino,
    val feita: Boolean,
    val erro: String? = null,
    val recorde: RecordeVivo? = null,
    val descanso: Int? = null,
    val irPara: Int? = null,
)

/** Sugestão de sobrecarga progressiva: [texto] e, quando é para subir a carga, o [kg] a aplicar. */
data class Sugestao(val texto: String, val kg: Double? = null)

/** O que mostrar na dica de sobrecarga: [texto] e botão "Aplicar" quando [kgAplicar] ≠ null. */
data class DicaSugestao(val texto: String, val kgAplicar: Double?)

/** Dica de aquecimento: `"Aquecimento sugerido: 30 kg × 8 · 42,5 kg × 5 · 50 kg × 3"` e as séries a inserir. */
data class DicaAquecimento(val texto: String, val series: List<Serie>)

/** Uma linha da tabela de séries, já calculada para desenhar. */
data class LinhaSerie(
    val serie: Serie,
    /** `"1"`, `"2"`… nas normais; `"A"`, `"F"`, `"D"` nas outras. */
    val rotulo: String,
    /** a11y do círculo: `"Série {j+1}, {Normal|Aquecimento|…}"`. */
    val descricao: String,
    /** Série equivalente do último treino (null = botão "Anterior" desativado). */
    val anterior: Serie?,
    /** Texto da coluna "Anterior" (`"—"` quando vazio). */
    val textoAnterior: String,
    /** Placeholder de cada coluna do tipo (null = sem placeholder). Mostrar com `Num.fmtN`. */
    val placeholders: Map<CampoSerie, Double?>,
    /** Esta série é o recorde do exercício (etiqueta "PR"). */
    val recorde: Boolean,
    /** Linha extra (RPE / nota) ou `""`. */
    val extra: String,
)

/** Opção escolhida no menu "Não marcaste nenhuma série". */
enum class EscolhaTerminar { MARCAR, VAZIO }

/** Contagens usadas ao tocar em "Terminar". */
data class ContagemTerminar(val nFeitas: Int, val nPreench: Int, val haNaoFeitas: Boolean) {
    /** Abrir primeiro o menu "Não marcaste nenhuma série". */
    val pedirEscolha: Boolean get() = nFeitas == 0

    /** Texto da opção "marcar" desse menu (null se não há séries preenchidas). */
    val opcaoMarcar: String?
        get() = when (nPreench) {
            0 -> null
            1 -> "Marcar a série preenchida como feita e guardar"
            else -> "Marcar as $nPreench séries preenchidas como feitas e guardar"
        }
}

/** Dados do diálogo "Terminar treino". */
data class ResumoTerminar(
    val final: Treino,
    val recordes: Map<Int, Int>,
    val nomesRecordes: List<String>,
    /** `fmtDur(fim - inicio)`. */
    val duracao: String,
    val volume: Double,
    val series: Int,
    /** Rótulo da checkbox "Guardar também …" (null = não mostrar). */
    val checkPreench: String?,
    /** Texto informativo (vazio / séries não marcadas) ou null. */
    val aviso: String?,
    /** Rotina a oferecer atualizar (checkbox `Atualizar a rotina "{nome}" …`), ou null. */
    val rotina: Rotina?,
) {
    /** `"recorde"` / `"recordes"` por baixo do número. */
    val rotuloRecordes: String get() = if (recordes.size == 1) "recorde" else "recordes"

    /** `"Recordes: A, B."` ou null. */
    val textoRecordes: String? get() = if (nomesRecordes.isEmpty()) null else "Recordes: ${nomesRecordes.joinToString(", ")}."

    /** Rótulo da checkbox de atualizar a rotina. */
    val checkRotina: String? get() = rotina?.let { "Atualizar a rotina \"${it.nome}\" com estes exercícios e séries" }
}

/**
 * Regras do treino em curso e da edição de um treino passado (o mesmo editor), como funções puras:
 * cada operação recebe o treino atual e devolve um treino novo.
 *
 * [edicao] = true quando o treino é um treino passado a ser editado: "Anterior"/placeholders vêm de treinos
 * anteriores ao seu início; sem sugestões, aquecimento, descanso nem recorde ao vivo.
 *
 * Construir uma vez por [Analise] (por Estado). [novoSs] gera ids de superset (injetável para testes).
 */
class TreinoEmCurso(
    val analise: Analise,
    private val novoSs: () -> String = Ids::superset,
) {
    private val h: Alca get() = analise.alca

    // ---------- começar ----------

    /**
     * `novoExTreino`: séries = `alvo.series` || nº de séries da última vez || 3, todas por fazer e sem valores
     * (aquecimento onde a última vez era aquecimento); descanso = alvo → último → definições;
     * alvo = `{reps: alvo.reps || "", kg: alvo.kg}` ou null sem alvo.
     */
    fun novoExTreino(exId: String, alvo: AlvoEx? = null): ExTreino =
        Nativo.op(Op.TREINO_EX_NOVO, { alca(h); texto(exId); talvez(alvo) { alvoEx(it) } }) { exTreino() }

    private fun Escritor.alvoEx(a: AlvoEx) {
        texto(a.exId); intOu(a.series); textoOu(a.reps); realOu(a.kg); intOu(a.descanso); textoOu(a.ss)
    }

    /**
     * `comecar(modelo)`: treino novo (nome por defeito "Treino"). A confirmação "Já tens um treino em curso…"
     * fica com a UI.
     */
    fun comecar(modelo: ModeloTreino?, agora: Long, id: String = Ids.novo()): Treino = Nativo.op(
        Op.TREINO_COMECAR,
        {
            alca(h); textoOu(modelo?.nome); textoOu(modelo?.rotinaId); lista(modelo?.exercicios.orEmpty()) { alvoEx(it) }
            longo(agora); texto(id)
        },
    ) { treino() }

    // ---------- anterior e placeholders ----------

    /** Ocorrência do exercício [i] no último treino (antes do início editado, em edição; nunca o próprio). */
    fun anteriorDoEx(t: Treino, i: Int, edicao: Boolean = false): ExTreino? =
        analise.ultimo(t.exercicios[i].exId, if (edicao) t.inicio else Long.MAX_VALUE, t.id)

    /** Série equivalente do último treino para a série [j] do exercício [i] ([serieAnterior]). */
    fun anterior(t: Treino, i: Int, j: Int, edicao: Boolean = false): Serie? =
        Nativo.op(Op.TREINO_ANTERIOR, { umEx(t, i); int(j); sim(edicao) }) { talvez { serie() } }

    /** Argumentos das regras que só olham para o exercício [i]: o histórico, o treino só com esse exercício e a posição 0. */
    private fun Escritor.umEx(t: Treino, i: Int) { alca(h); treino(t, so = i); int(0) }

    /** Argumentos das operações sobre o treino inteiro no exercício [i]. */
    private fun Escritor.em(t: Treino, i: Int) { alca(h); treino(t); int(i) }

    /**
     * `placeholder(e, j, campo)`, por prioridade:
     * 1. sugestão aplicada (`sugKg`) e série não‑A: kg → sugKg; reps → primeiro número do objetivo (se há alvo);
     * 2. valor do campo na série equivalente anterior;
     * 3. sem alvo → null; kg → `alvo.kg`; reps/seg → primeiro número de `alvo.reps`; outros → null.
     */
    fun placeholder(t: Treino, i: Int, j: Int, campo: CampoSerie, edicao: Boolean = false): Double? =
        Nativo.op(Op.TREINO_PLACEHOLDER, { umEx(t, i); int(j); byte(campo.ordinal); sim(edicao) }) { realOu() }

    /** Colunas da tabela do exercício [i]. */
    fun colunas(t: Treino, i: Int): List<CampoSerie> = TiposEx.colunas(analise.ex(t.exercicios[i].exId).tipo)

    /**
     * Todas as linhas da tabela do exercício [i] (rótulo, anterior, placeholders, PR, extra), calculadas de uma vez.
     * [recordes] = `analise.recordes(t)` (calcular uma vez por treino).
     */
    fun linhas(t: Treino, i: Int, recordes: Map<Int, Int> = emptyMap(), edicao: Boolean = false): List<LinhaSerie> {
        val e = t.exercicios[i]
        val cols = colunas(t, i)
        var j = 0
        return Nativo.op(Op.TREINO_LINHAS, { umEx(t, i); intOu(recordes[i]); sim(edicao) }) {
            lista {
                LinhaSerie(
                    serie = e.series[j++],
                    rotulo = texto(),
                    descricao = texto(),
                    anterior = talvez { serie() },
                    textoAnterior = texto(),
                    placeholders = realOuPorColuna(cols),
                    recorde = sim(),
                    extra = texto(),
                )
            }
        }
    }

    private fun Leitor.realOuPorColuna(cols: List<CampoSerie>): Map<CampoSerie, Double?> {
        int()
        return cols.associateWith { realOu() }
    }

    // ---------- séries ----------

    private inline fun mudaEx(t: Treino, i: Int, f: (ExTreino) -> ExTreino): Treino {
        if (i !in t.exercicios.indices) return t
        return t.copy(exercicios = t.exercicios.toMutableList().also { it[i] = f(it[i]) })
    }

    private inline fun mudaSerie(t: Treino, i: Int, j: Int, crossinline f: (Serie) -> Serie): Treino = mudaEx(t, i) { e ->
        if (j !in e.series.indices) e else e.copy(series = e.series.toMutableList().also { it[j] = f(it[j]) })
    }

    /** Escreveu num campo: guarda `num(texto)` (vazio → null). */
    fun definirValor(t: Treino, i: Int, j: Int, campo: CampoSerie, texto: String?): Treino =
        mudaSerie(t, i, j) { it.com(campo, Num.ler(texto)) }

    /** Tocou em "Anterior": copia os placeholders (não nulos) de todas as colunas para a série. */
    fun usarAnterior(t: Treino, i: Int, j: Int, edicao: Boolean = false): Treino =
        if (t.semSerie(i, j)) t else Nativo.op(Op.TREINO_USAR_ANTERIOR, { em(t, i); int(j); sim(edicao) }) { treino(t) }

    private fun Treino.semSerie(i: Int, j: Int) = exercicios.getOrNull(i)?.series?.getOrNull(j) == null

    /** "+ Adicionar série": série normal por fazer, com os valores não nulos (das colunas do tipo) da última série. */
    fun novaSerie(t: Treino, i: Int): Treino =
        if (i !in t.exercicios.indices) t else Nativo.op(Op.TREINO_NOVA_SERIE, { em(t, i) }) { treino(t) }

    /**
     * Toque no ✓ (`feito`). Se a série não está feita: preenche os campos vazios com os placeholders, exige os
     * campos obrigatórios (senão [ResultadoMarcar.erro]), marca, e (fora de edição) calcula o recorde ao vivo,
     * o descanso a iniciar e o scroll (superset). Se já está feita: desmarca.
     */
    fun alternarFeito(t: Treino, i: Int, j: Int, edicao: Boolean = false): ResultadoMarcar = marca(Op.TREINO_ALTERNAR_FEITO, t, i, j, edicao)

    private fun marca(op: Op, t: Treino, i: Int, j: Int, edicao: Boolean): ResultadoMarcar =
        if (t.semSerie(i, j)) ResultadoMarcar(t, false)
        else Nativo.op(op, { em(t, i); int(j); sim(edicao) }) {
            ResultadoMarcar(treino(t), sim(), textoOu(), recordeVivo(), intOu(), intOu())
        }

    /** Marca a série como feita (ver [alternarFeito]). Se já estava feita, não muda nada. */
    fun marcar(t: Treino, i: Int, j: Int, edicao: Boolean = false): ResultadoMarcar = marca(Op.TREINO_MARCAR, t, i, j, edicao)

    /** Desmarca a série (`feito = false`), sem mais nada. */
    fun desmarcar(t: Treino, i: Int, j: Int): ResultadoMarcar =
        ResultadoMarcar(mudaSerie(t, i, j) { it.copy(feito = false) }, false)

    /** Muda o tipo da série (Normal, Aquecimento, Até à falha, Drop set). */
    fun mudarTipoSerie(t: Treino, i: Int, j: Int, tipo: TipoSerie): Treino = mudaSerie(t, i, j) { it.copy(tipo = tipo) }

    /** Define o RPE (null ou 0 = "Sem RPE", remove). */
    fun mudarRpe(t: Treino, i: Int, j: Int, rpe: Double?): Treino =
        mudaSerie(t, i, j) { it.copy(rpe = rpe?.takeIf { r -> r != 0.0 && !r.isNaN() }) }

    /** Define a nota da série (aparada; vazia remove). */
    fun mudarNotaSerie(t: Treino, i: Int, j: Int, nota: String?): Treino =
        mudaSerie(t, i, j) { it.copy(nota = nota?.trim()?.ifEmpty { null }) }

    /** "Remover série" (sem confirmação). */
    fun removerSerie(t: Treino, i: Int, j: Int): Treino = mudaEx(t, i) { e ->
        if (j !in e.series.indices) e else e.copy(series = e.series.filterIndexed { k, _ -> k != j })
    }

    /** Nota deste treino no exercício [i] ("Notas deste treino"). */
    fun mudarNotaEx(t: Treino, i: Int, nota: String): Treino = mudaEx(t, i) { it.copy(nota = nota) }

    /** Nome do treino. */
    fun mudarNome(t: Treino, nome: String): Treino = t.copy(nome = nome)

    // ---------- sobrecarga progressiva ----------

    /**
     * `sugestao(e)`: só fora de edição, com alvo, sugestões ligadas, objetivo com número (topo) e tipo
     * kg/pc/reps/tempo. Exige que nas 2 sessões mais recentes **todas** as séries não‑A tenham chegado ao topo
     * (reps, ou seg em tempo) com a mesma carga máxima.
     */
    fun sugestao(t: Treino, i: Int, edicao: Boolean = false): Sugestao? =
        if (i !in t.exercicios.indices) null
        else Nativo.op(Op.TREINO_SUGESTAO, { umEx(t, i); sim(edicao) }) { talvez { Sugestao(texto(), realOu()) } }

    /**
     * O que a dica de sobrecarga mostra: null se dispensada (`semSug`) ou sem sugestão; depois de aplicada,
     * `"Sugestão aplicada: {kg} kg."` sem botão.
     */
    fun dicaSugestao(t: Treino, i: Int, edicao: Boolean = false): DicaSugestao? =
        if (i !in t.exercicios.indices) null
        else Nativo.op(Op.TREINO_DICA_SUGESTAO, { umEx(t, i); sim(edicao) }) { talvez { DicaSugestao(texto(), realOu()) } }

    /** "Aplicar": `sugKg = kg` (os placeholders passam a usá-lo). */
    fun aplicarSugestao(t: Treino, i: Int, kg: Double): Treino = mudaEx(t, i) { it.copy(sugKg = kg) }

    /** "×" na dica de sobrecarga: `semSug = true`. */
    fun dispensarSugestao(t: Treino, i: Int): Treino = mudaEx(t, i) { it.copy(semSug = true) }

    // ---------- aquecimento ----------

    /**
     * `aquecimento(e)`: só tipo kg; base = kg da primeira série não‑A (ou o seu placeholder) ≥ 20 kg;
     * passo 2,5 kg (base ≥ 40) ou 1 kg; séries A de 50% × 8, 70% × 5 e 85% × 3, arredondadas ao passo
     * (`Math.round`, metades para cima) e nunca abaixo do passo.
     */
    fun aquecimento(t: Treino, i: Int, edicao: Boolean = false): List<Serie>? =
        if (i !in t.exercicios.indices) null
        else Nativo.op(Op.TREINO_AQUECIMENTO, { umEx(t, i); sim(edicao) }) { talvez { series() } }

    /** Dica de aquecimento a mostrar (não dispensada, sem aquecimentos nem séries feitas, fora de edição). */
    fun dicaAquecimento(t: Treino, i: Int, edicao: Boolean = false): DicaAquecimento? =
        if (i !in t.exercicios.indices) null
        else Nativo.op(Op.TREINO_DICA_AQUECIMENTO, { umEx(t, i); sim(edicao) }) { talvez { DicaAquecimento(texto(), series()) } }

    /** "Adicionar" na dica: insere as séries de aquecimento no início. */
    fun adicionarAquecimento(t: Treino, i: Int, edicao: Boolean = false): Treino {
        val aq = aquecimento(t, i, edicao) ?: return t
        return mudaEx(t, i) { it.copy(series = aq + it.series) }
    }

    /** "×" na dica de aquecimento: `semAq = true`. */
    fun dispensarAquecimento(t: Treino, i: Int): Treino = mudaEx(t, i) { it.copy(semAq = true) }

    // ---------- exercícios ----------

    /** "Adicionar exercício": acrescenta cada id (pela ordem) com [novoExTreino] sem alvo. */
    fun adicionarExercicios(t: Treino, ids: List<String>): Treino =
        Nativo.op(Op.TREINO_JUNTAR_EXS, { alca(h); treino(t); textos(ids) }) { treino(t) }

    private fun normalizado(t: Treino, exs: List<ExTreino>): Treino = t.copy(exercicios = Supersets.normalizar(exs, novoSs))

    /** "Subir" ([d] = -1) / "Descer" ([d] = +1); nos extremos não muda nada. */
    fun moverExercicio(t: Treino, i: Int, d: Int): Treino =
        Supersets.mover(t.exercicios, i, d, novoSs)?.let { t.copy(exercicios = it) } ?: t

    /** "Remover exercício" (sem confirmação). */
    fun removerExercicio(t: Treino, i: Int): Treino =
        if (i !in t.exercicios.indices) t else t.copy(exercicios = Supersets.remover(t.exercicios, i, novoSs))

    /**
     * "Trocar exercício": [novoExTreino] do novo id com os mesmos tipos de série (sem valores, por fazer) e o mesmo
     * superset; perde notas e valores.
     */
    fun trocarExercicio(t: Treino, i: Int, novoId: String): Treino =
        if (i !in t.exercicios.indices) t
        else Nativo.op(Op.TREINO_TROCAR_EX, { em(t, i); texto(novoId) }) { comIds(novoSs) { treino(t) } }

    /** "Tempo de descanso": define o descanso (s) do exercício. */
    fun mudarDescanso(t: Treino, i: Int, seg: Int): Treino {
        if (i !in t.exercicios.indices) return t
        return normalizado(t, t.exercicios.toMutableList().also { it[i] = it[i].copy(descanso = seg) })
    }

    /** "Fazer superset com o seguinte" / "Separar do exercício seguinte". */
    fun alternarSuperset(t: Treino, i: Int): Treino = normalizado(t, Supersets.alternar(t.exercicios, i, novoSs))

    /** "Tirar do superset". */
    fun tirarSuperset(t: Treino, i: Int): Treino = normalizado(t, Supersets.tirar(t.exercicios, i, novoSs))

    /**
     * Meta do cartão: `"Sem descanso: segue para o próximo"` (ligado ao seguinte) ou `"Descanso {M:SS}"`,
     * mais `" · objetivo {reps}"` + `" a {kg} kg"` se o alvo tem reps ou kg.
     */
    fun metaExercicio(t: Treino, i: Int): String = Nativo.op(Op.TREINO_META_EX, { treino(t); int(i) }) { texto() }

    /**
     * `proximaSerie()`: primeira série por fazer → `"{nome}, aquecimento"` ou `"{nome}, série {n}"` (n conta as
     * séries não‑A até ela); tudo feito → `""`.
     */
    fun proximaSerie(t: Treino?): String = if (t == null) "" else Nativo.op(Op.TREINO_PROXIMA, { alca(h); treino(t) }) { texto() }

    // ---------- terminar ----------

    /** Contagens de "Terminar": séries feitas, preenchidas (não feitas com algum valor) e se há séries por fazer. */
    fun contagem(t: Treino): ContagemTerminar =
        Nativo.op(Op.TREINO_CONTAGEM, { treino(t) }) { ContagemTerminar(int(), int(), sim()) }

    /**
     * `construir(marcar)`: com [marcar], as séries preenchidas recebem os placeholders nos campos vazios e ficam
     * feitas; [vazio] → sem exercícios; senão só séries feitas e sem exercícios vazios. Normaliza os supersets e
     * define `fim = agora`.
     */
    fun construir(t: Treino, marcar: Boolean, vazio: Boolean, agora: Long): Treino =
        Nativo.op(Op.TREINO_CONSTRUIR, { alca(h); treino(t); sim(marcar); sim(vazio); longo(agora) }) { comIds(novoSs) { treino(t) } }

    /**
     * Prepara o diálogo "Terminar treino" a partir do treino em curso e da [escolha] do menu
     * "Não marcaste nenhuma série" (null quando há séries feitas).
     */
    fun prepararTerminar(t: Treino, escolha: EscolhaTerminar?, agora: Long, rotinas: List<Rotina>): ResumoTerminar = Nativo.op(
        Op.TREINO_PREPARAR_FIM,
        {
            alca(h); treino(t); sim(escolha == EscolhaTerminar.MARCAR); sim(escolha == EscolhaTerminar.VAZIO); longo(agora)
            lista(rotinas) { rotina(it) }
        },
    ) {
        comIds(novoSs) {
            ResumoTerminar(treino(t), recordes(), textos(), texto(), real(), int(), textoOu(), textoOu(), talvez { rotinas[int()] })
        }
    }

    /**
     * "Guardar treino": reconstrói (marcando as preenchidas se [escolha] = MARCAR ou [guardarPreenchidas]),
     * junta as [notas] (aparadas), calcula `prs` e remove o `alvo` de cada exercício. Gravar o resultado e, se
     * pedido, `Rotinas.atualizada(rotina, final)`.
     */
    fun finalizar(t: Treino, escolha: EscolhaTerminar?, guardarPreenchidas: Boolean, notas: String, agora: Long): Treino = Nativo.op(
        Op.TREINO_FINALIZAR,
        {
            alca(h); treino(t); sim(escolha == EscolhaTerminar.MARCAR || guardarPreenchidas); sim(escolha == EscolhaTerminar.VAZIO)
            texto(notas); longo(agora)
        },
    ) { comIds(novoSs) { treino(t) } }

    // ---------- edição de treino passado ----------

    /**
     * "Guardar" na edição: só séries feitas, sem exercícios vazios, supersets normalizados e `prs` recalculado.
     * null se não sobra nenhuma série (aviso [SEM_SERIES]).
     */
    fun guardarEdicao(t: Treino): Treino? =
        Nativo.op(Op.TREINO_GUARDAR_EDICAO, { alca(h); treino(t) }) { comIds(novoSs) { talvez { treino(t) } } }

    companion object {
        /** Aviso ao guardar uma edição sem séries feitas. */
        const val SEM_SERIES = "O treino tem de ter pelo menos uma série feita"

        /** Aviso depois de guardar uma edição. */
        const val EDICAO_GUARDADA = "Alterações guardadas"

        /** Confirmação ao começar com outro treino em curso (botão "Descartar e começar"). */
        const val JA_EM_CURSO = "Já tens um treino em curso. Queres descartá-lo e começar outro?"

        /** Confirmação de "Descartar treino" (botão "Descartar"). */
        const val DESCARTAR = "Descartar este treino? O que registaste perde-se."

        /**
         * `serieAnterior(prev, e, j)`: série equivalente no último treino — aquecimentos com aquecimentos, as
         * restantes pela ordem; séries de trabalho a mais repetem a **última** de trabalho; aquecimento sem par → null.
         */
        fun serieAnterior(prev: ExTreino?, e: ExTreino, j: Int): Serie? =
            if (prev == null || j < 0) null
            else Nativo.op(Op.TREINO_SERIE_ANTERIOR, { exTreino(prev); exTreino(e); int(j) }) { intOu() }?.let { prev.series[it] }

        /** Série "preenchida": não feita e com algum valor em kg/reps/seg/km/min. */
        fun preenchida(s: Serie): Boolean = s.feito != true && TiposEx.TODOS_CAMPOS.any { s.valor(it) != null }

        /** Séries de aquecimento para uma carga de trabalho [base] (kg), sem verificar o mínimo de 20 kg. */
        fun series(base: Double): List<Serie> = Nativo.op(Op.TREINO_SERIES_AQUECIMENTO, { real(base) }) { series() }

        /** `"Aquecimento sugerido: {kg} kg × 8 · {kg} kg × 5 · {kg} kg × 3"`. */
        fun textoAquecimento(series: List<Serie>): String =
            Nativo.op(Op.TREINO_TEXTO_AQUECIMENTO, { series(series) }) { texto() }

        /** Ao entrar em "Editar" um treino passado: as séries sem `feito` ficam feitas. */
        fun prepararEdicao(t: Treino): Treino = Nativo.op(Op.TREINO_PREPARAR_EDICAO, { treino(t) }) { treino(t) }

        /** Muda o início mantendo a duração (o fim acompanha). */
        fun mudarInicio(t: Treino, inicio: Long): Treino {
            val dur = (t.fim ?: t.inicio) - t.inicio
            return t.copy(inicio = inicio, fim = inicio + dur)
        }

        /** "Duração (min)": `fim = inicio + min × 60 000`; texto inválido → sem mudança. */
        fun mudarDuracao(t: Treino, texto: String?): Treino =
            Nativo.op(Op.TREINO_MUDAR_DURACAO, { treino(t); texto(texto.orEmpty()) }) { treino(t) }

        /** Duração em minutos arredondados (valor do campo "Duração (min)"). */
        fun duracaoMin(t: Treino): Long = Num.arredondarInt(((t.fim ?: t.inicio) - t.inicio) / 60000.0)

        /** Aviso depois de guardar: `"Treino guardado, com 1 recorde!"`, `"… 2 recordes!"` ou `"Treino guardado"`. */
        fun avisoGuardado(prs: Int?): String = when {
            prs == null || prs == 0 -> "Treino guardado"
            prs == 1 -> "Treino guardado, com 1 recorde!"
            else -> "Treino guardado, com $prs recordes!"
        }
    }
}
