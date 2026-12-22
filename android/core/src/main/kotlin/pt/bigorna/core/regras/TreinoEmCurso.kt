package pt.bigorna.core.regras

import pt.bigorna.core.biblioteca.TiposEx
import pt.bigorna.core.modelo.Alvo
import pt.bigorna.core.modelo.CampoSerie
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.util.Constantes
import pt.bigorna.core.util.Datas
import pt.bigorna.core.util.Ids
import pt.bigorna.core.util.Num
import kotlin.math.max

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
    private val def get() = analise.estado.def

    // ---------- começar ----------

    /**
     * `novoExTreino`: séries = `alvo.series` || nº de séries da última vez || 3, todas por fazer e sem valores
     * (aquecimento onde a última vez era aquecimento); descanso = alvo → último → definições;
     * alvo = `{reps: alvo.reps || "", kg: alvo.kg}` ou null sem alvo.
     */
    fun novoExTreino(exId: String, alvo: AlvoEx? = null): ExTreino {
        val prev = analise.ultimo(exId)
        val n = alvo?.series?.takeIf { it != 0 } ?: prev?.series?.size?.takeIf { it != 0 } ?: Constantes.SERIES_DEF
        val series = List(n) { j -> Serie(tipo = if (prev?.series?.getOrNull(j)?.tipo == TipoSerie.A) TipoSerie.A else TipoSerie.N, feito = false) }
        return ExTreino(
            exId = exId,
            nota = "",
            ss = alvo?.ss?.ifEmpty { null },
            descanso = alvo?.descanso ?: prev?.descanso ?: def.descanso,
            alvo = alvo?.let { Alvo(reps = it.reps.orEmpty(), kg = it.kg) },
            series = series,
        )
    }

    /**
     * `comecar(modelo)`: treino novo (nome por defeito "Treino"). A confirmação "Já tens um treino em curso…"
     * fica com a UI.
     */
    fun comecar(modelo: ModeloTreino?, agora: Long, id: String = Ids.novo()): Treino = Treino(
        id = id,
        nome = modelo?.nome?.ifEmpty { null } ?: Constantes.NOME_TREINO,
        rotinaId = modelo?.rotinaId?.ifEmpty { null },
        inicio = agora,
        exercicios = modelo?.exercicios.orEmpty().map { novoExTreino(it.exId, it) },
    )

    // ---------- anterior e placeholders ----------

    /** Ocorrência do exercício [i] no último treino (antes do início editado, em edição; nunca o próprio). */
    fun anteriorDoEx(t: Treino, i: Int, edicao: Boolean = false): ExTreino? =
        analise.ultimo(t.exercicios[i].exId, if (edicao) t.inicio else Long.MAX_VALUE, t.id)

    /** Série equivalente do último treino para a série [j] do exercício [i] ([serieAnterior]). */
    fun anterior(t: Treino, i: Int, j: Int, edicao: Boolean = false): Serie? =
        serieAnterior(anteriorDoEx(t, i, edicao), t.exercicios[i], j)

    /**
     * `placeholder(e, j, campo)`, por prioridade:
     * 1. sugestão aplicada (`sugKg`) e série não‑A: kg → sugKg; reps → primeiro número do objetivo (se há alvo);
     * 2. valor do campo na série equivalente anterior;
     * 3. sem alvo → null; kg → `alvo.kg`; reps/seg → primeiro número de `alvo.reps`; outros → null.
     */
    fun placeholder(t: Treino, i: Int, j: Int, campo: CampoSerie, edicao: Boolean = false): Double? =
        placeholder(t.exercicios[i], j, campo, anteriorDoEx(t, i, edicao))

    private fun placeholder(e: ExTreino, j: Int, campo: CampoSerie, prev: ExTreino?): Double? {
        val sug = e.sugKg
        if (sug != null && sug != 0.0 && !sug.isNaN() && e.series.getOrNull(j)?.tipo != TipoSerie.A) {
            if (campo == CampoSerie.KG) return sug
            if (campo == CampoSerie.REPS && e.alvo != null) return Num.primeiroNum(e.alvo.reps)
        }
        serieAnterior(prev, e, j)?.valor(campo)?.let { return it }
        val alvo = e.alvo ?: return null
        return when (campo) {
            CampoSerie.KG -> alvo.kg
            CampoSerie.REPS, CampoSerie.SEG -> Num.primeiroNum(alvo.reps)
            else -> null
        }
    }

    /** Colunas da tabela do exercício [i]. */
    fun colunas(t: Treino, i: Int): List<CampoSerie> = TiposEx.colunas(analise.ex(t.exercicios[i].exId).tipo)

    /**
     * Todas as linhas da tabela do exercício [i] (rótulo, anterior, placeholders, PR, extra), calculadas de uma vez.
     * [recordes] = `analise.recordes(t)` (calcular uma vez por treino).
     */
    fun linhas(t: Treino, i: Int, recordes: Map<Int, Int> = emptyMap(), edicao: Boolean = false): List<LinhaSerie> {
        val e = t.exercicios[i]
        val tipo = analise.ex(e.exId).tipo
        val cols = TiposEx.colunas(tipo)
        val prev = anteriorDoEx(t, i, edicao)
        val rotulos = TextoSerie.rotulos(e.series)
        val rec = recordes[i]
        return e.series.mapIndexed { j, s ->
            val p = serieAnterior(prev, e, j)
            LinhaSerie(
                serie = s,
                rotulo = rotulos[j],
                descricao = "Série ${j + 1}, ${Constantes.NOME_SERIE.getValue(s.tipo)}",
                anterior = p,
                textoAnterior = TextoSerie.anterior(tipo, p),
                placeholders = cols.associateWith { c -> placeholder(e, j, c, prev) },
                recorde = rec == j,
                extra = TextoSerie.extra(s),
            )
        }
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
    fun usarAnterior(t: Treino, i: Int, j: Int, edicao: Boolean = false): Treino {
        if (i !in t.exercicios.indices || j !in t.exercicios[i].series.indices) return t
        val prev = anteriorDoEx(t, i, edicao)
        val e = t.exercicios[i]
        var s = e.series[j]
        for (c in colunas(t, i)) placeholder(e, j, c, prev)?.let { s = s.com(c, it) }
        val novo = s
        return mudaSerie(t, i, j) { novo }
    }

    /** "+ Adicionar série": série normal por fazer, com os valores não nulos (das colunas do tipo) da última série. */
    fun novaSerie(t: Treino, i: Int): Treino = mudaEx(t, i) { e ->
        val u = e.series.lastOrNull()
        var nova = Serie(tipo = TipoSerie.N, feito = false)
        if (u != null) for (c in TiposEx.colunas(analise.ex(e.exId).tipo)) u.valor(c)?.let { nova = nova.com(c, it) }
        e.copy(series = e.series + nova)
    }

    /**
     * Toque no ✓ (`feito`). Se a série não está feita: preenche os campos vazios com os placeholders, exige os
     * campos obrigatórios (senão [ResultadoMarcar.erro]), marca, e (fora de edição) calcula o recorde ao vivo,
     * o descanso a iniciar e o scroll (superset). Se já está feita: desmarca.
     */
    fun alternarFeito(t: Treino, i: Int, j: Int, edicao: Boolean = false): ResultadoMarcar {
        val s = t.exercicios.getOrNull(i)?.series?.getOrNull(j) ?: return ResultadoMarcar(t, false)
        return if (s.feito != true) marcar(t, i, j, edicao) else desmarcar(t, i, j)
    }

    /** Marca a série como feita (ver [alternarFeito]). Se já estava feita, não muda nada. */
    fun marcar(t: Treino, i: Int, j: Int, edicao: Boolean = false): ResultadoMarcar {
        val e = t.exercicios.getOrNull(i) ?: return ResultadoMarcar(t, false)
        val s0 = e.series.getOrNull(j) ?: return ResultadoMarcar(t, false)
        if (s0.feito == true) return ResultadoMarcar(t, true)
        val tipo = analise.ex(e.exId).tipo
        val cols = TiposEx.colunas(tipo)
        val prev = anteriorDoEx(t, i, edicao)
        var s = s0
        for (c in cols) if (s.valor(c) == null) placeholder(e, j, c, prev)?.let { s = s.com(c, it) }
        val opc = TiposEx.opcionais(tipo)
        val faltam = cols.filter { s.valor(it) == null && it !in opc }
        if (faltam.isNotEmpty()) {
            val preenchida = s
            return ResultadoMarcar(
                treino = mudaSerie(t, i, j) { preenchida },
                feita = false,
                erro = "Preenche ${faltam.joinToString(" e ") { TiposEx.cabecalho(tipo, it) }} antes de marcar",
            )
        }
        val feita = s.copy(feito = true)
        val t2 = mudaSerie(t, i, j) { feita }
        if (edicao) return ResultadoMarcar(t2, true)
        val recorde = analise.recordeAoVivo(t2, i, j)
        val lista = t2.exercicios
        if (Supersets.ligadoAoSeguinte(lista, i)) return ResultadoMarcar(t2, true, recorde = recorde, irPara = i + 1)
        val descanso = e.descanso?.takeIf { it > 0 }
        var g = i
        while (g > 0 && Supersets.ligadoAoSeguinte(lista, g - 1)) g--
        val irPara = if (g < i && lista[g].series.any { it.feito != true }) g else null
        return ResultadoMarcar(t2, true, recorde = recorde, descanso = descanso, irPara = irPara)
    }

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
    fun sugestao(t: Treino, i: Int, edicao: Boolean = false): Sugestao? {
        val e = t.exercicios.getOrNull(i) ?: return null
        val alvo = e.alvo
        if (edicao || alvo == null || !def.sugestoes) return null
        val x = analise.ex(e.exId)
        val topo = Num.topoAlvo(alvo.reps)
        if (topo == null || topo == 0.0) return null
        val campo = if (x.tipo == TipoEx.TEMPO) CampoSerie.SEG else CampoSerie.REPS
        if (x.tipo == TipoEx.DIST) return null
        val sess = analise.sessoesRecentes(e.exId, t.id, 2)
        if (sess.size < 2 || sess.any { ss -> ss.any { (it.valor(campo) ?: 0.0) < topo } }) return null
        val kgs = sess.map { ss -> ss.maxOf { it.kg ?: 0.0 } }
        if (kgs[0] != kgs[1]) return null
        val un = if (campo == CampoSerie.SEG) "${Num.js(topo)} s" else "${Num.js(topo)} repetições"
        if (x.tipo == TipoEx.KG || (x.tipo == TipoEx.PC && kgs[0] > 0)) {
            val novo = Num.arredondar2(kgs[0] + def.incKg)
            return Sugestao(
                "Fizeste $un em todas as séries nas últimas 2 vezes com ${Num.fmtKg(kgs[0])} kg. Sobe para ${Num.fmtKg(novo)} kg.",
                novo,
            )
        }
        if (campo == CampoSerie.SEG) return Sugestao("Aguentaste $un em todas as séries nas últimas 2 vezes. Tenta ${Num.js(topo + 5)} s.")
        val peso = if (x.tipo == TipoEx.REPS && analise.catalogo.visivel(e.exId + "-peso")) ", ou passa para a versão com peso" else ""
        return Sugestao("Fizeste $un em todas as séries nas últimas 2 vezes. Tenta ${Num.js(topo + 1)} por série$peso.")
    }

    /**
     * O que a dica de sobrecarga mostra: null se dispensada (`semSug`) ou sem sugestão; depois de aplicada,
     * `"Sugestão aplicada: {kg} kg."` sem botão.
     */
    fun dicaSugestao(t: Treino, i: Int, edicao: Boolean = false): DicaSugestao? {
        val e = t.exercicios.getOrNull(i) ?: return null
        if (e.semSug == true) return null
        val sg = sugestao(t, i, edicao) ?: return null
        val aplicada = e.sugKg?.takeIf { it != 0.0 && !it.isNaN() }
        return if (aplicada != null) DicaSugestao("Sugestão aplicada: ${Num.fmtKg(aplicada)} kg.", null)
        else DicaSugestao(sg.texto, sg.kg)
    }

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
    fun aquecimento(t: Treino, i: Int, edicao: Boolean = false): List<Serie>? {
        val e = t.exercicios.getOrNull(i) ?: return null
        if (analise.ex(e.exId).tipo != TipoEx.KG) return null
        val j = e.series.indexOfFirst { it.tipo != TipoSerie.A }
        if (j < 0) return null
        val base = e.series[j].kg ?: placeholder(t, i, j, CampoSerie.KG, edicao)
        if (base == null || base == 0.0 || base.isNaN() || base < 20) return null
        return series(base)
    }

    /** Dica de aquecimento a mostrar (não dispensada, sem aquecimentos nem séries feitas, fora de edição). */
    fun dicaAquecimento(t: Treino, i: Int, edicao: Boolean = false): DicaAquecimento? {
        val e = t.exercicios.getOrNull(i) ?: return null
        if (e.semAq == true || edicao || e.series.any { it.tipo == TipoSerie.A } || e.series.any { it.feito == true }) return null
        val aq = aquecimento(t, i, edicao) ?: return null
        return DicaAquecimento(textoAquecimento(aq), aq)
    }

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
        t.copy(exercicios = t.exercicios + ids.map { novoExTreino(it) })

    private fun normalizado(t: Treino, exs: List<ExTreino>): Treino = t.copy(exercicios = Supersets.normalizar(exs, novoSs))

    /** "Subir" ([d] = -1) / "Descer" ([d] = +1); nos extremos não muda nada. */
    fun moverExercicio(t: Treino, i: Int, d: Int): Treino {
        val k = i + d
        if (i !in t.exercicios.indices || k !in t.exercicios.indices || d == 0) return t
        val l = t.exercicios.toMutableList()
        l.add(k, l.removeAt(i))
        return normalizado(t, l)
    }

    /** "Remover exercício" (sem confirmação). */
    fun removerExercicio(t: Treino, i: Int): Treino {
        if (i !in t.exercicios.indices) return t
        return normalizado(t, t.exercicios.filterIndexed { k, _ -> k != i })
    }

    /**
     * "Trocar exercício": [novoExTreino] do novo id com os mesmos tipos de série (sem valores, por fazer) e o mesmo
     * superset; perde notas e valores.
     */
    fun trocarExercicio(t: Treino, i: Int, novoId: String): Treino {
        val e = t.exercicios.getOrNull(i) ?: return t
        val n = novoExTreino(novoId).copy(series = e.series.map { Serie(tipo = it.tipo, feito = false) }, ss = e.ss)
        return normalizado(t, t.exercicios.toMutableList().also { it[i] = n })
    }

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
    fun metaExercicio(t: Treino, i: Int): String {
        val e = t.exercicios[i]
        val desc = if (Supersets.ligadoAoSeguinte(t.exercicios, i)) "Sem descanso: segue para o próximo"
        else "Descanso " + Datas.fmtDesc(e.descanso ?: 0)
        val a = e.alvo
        val kg = a?.kg?.takeIf { it != 0.0 && !it.isNaN() }
        val alvo = if (a != null && (a.reps.isNotEmpty() || kg != null)) " · objetivo ${a.reps}" + (if (kg != null) " a ${Num.fmtKg(kg)} kg" else "") else ""
        return desc + alvo
    }

    /**
     * `proximaSerie()`: primeira série por fazer → `"{nome}, aquecimento"` ou `"{nome}, série {n}"` (n conta as
     * séries não‑A até ela); tudo feito → `""`.
     */
    fun proximaSerie(t: Treino?): String {
        if (t == null) return ""
        for (e in t.exercicios) {
            val j = e.series.indexOfFirst { it.feito != true }
            if (j >= 0) {
                val nome = analise.ex(e.exId).nome
                if (e.series[j].tipo == TipoSerie.A) return "$nome, aquecimento"
                val n = e.series.subList(0, j + 1).count { it.tipo != TipoSerie.A }
                return "$nome, série $n"
            }
        }
        return ""
    }

    // ---------- terminar ----------

    /** Contagens de "Terminar": séries feitas, preenchidas (não feitas com algum valor) e se há séries por fazer. */
    fun contagem(t: Treino): ContagemTerminar {
        var feitas = 0
        var preench = 0
        var naoFeitas = false
        for (e in t.exercicios) for (s in e.series) {
            if (s.feito == true) feitas++ else naoFeitas = true
            if (preenchida(s)) preench++
        }
        return ContagemTerminar(feitas, preench, naoFeitas)
    }

    /**
     * `construir(marcar)`: com [marcar], as séries preenchidas recebem os placeholders nos campos vazios e ficam
     * feitas; [vazio] → sem exercícios; senão só séries feitas e sem exercícios vazios. Normaliza os supersets e
     * define `fim = agora`.
     */
    fun construir(t: Treino, marcar: Boolean, vazio: Boolean, agora: Long): Treino {
        var exs = t.exercicios
        if (marcar) exs = exs.mapIndexed { i, e ->
            val cols = TiposEx.colunas(analise.ex(e.exId).tipo)
            val prev = anteriorDoEx(t, i, false)
            e.copy(series = e.series.mapIndexed { j, s0 ->
                if (!preenchida(s0)) s0 else {
                    var s = s0
                    for (c in cols) if (s.valor(c) == null) placeholder(e, j, c, prev)?.let { s = s.com(c, it) }
                    s.copy(feito = true)
                }
            })
        }
        exs = if (vazio) emptyList()
        else exs.map { e -> e.copy(series = e.series.filter { it.feito == true }) }.filter { it.series.isNotEmpty() }
        return t.copy(exercicios = Supersets.normalizar(exs, novoSs), fim = agora)
    }

    /**
     * Prepara o diálogo "Terminar treino" a partir do treino em curso e da [escolha] do menu
     * "Não marcaste nenhuma série" (null quando há séries feitas).
     */
    fun prepararTerminar(t: Treino, escolha: EscolhaTerminar?, agora: Long, rotinas: List<Rotina>): ResumoTerminar {
        val c = contagem(t)
        val vazio = escolha == EscolhaTerminar.VAZIO
        val final = construir(t, escolha == EscolhaTerminar.MARCAR, vazio, agora)
        val recs = analise.recordes(final)
        val est = analise.estat(final)
        val rot = t.rotinaId?.let { id -> rotinas.firstOrNull { it.id == id } }
        val mudou = rot != null && !vazio && Rotinas.estruturaMudou(rot, final)
        val checkPreench = if (!vazio && c.nFeitas > 0 && c.nPreench > 0) {
            if (c.nPreench == 1) "Guardar também a série preenchida que não marcaste"
            else "Guardar também as ${c.nPreench} séries preenchidas que não marcaste"
        } else null
        val aviso = when {
            vazio -> "O treino fica no histórico com a duração e as notas, sem séries."
            checkPreench != null -> null
            c.haNaoFeitas -> "As séries não marcadas não são guardadas."
            else -> null
        }
        return ResumoTerminar(
            final = final,
            recordes = recs,
            nomesRecordes = analise.nomesRecordes(final, recs),
            duracao = Datas.fmtDur((final.fim ?: agora) - final.inicio),
            volume = est.volume,
            series = est.series,
            checkPreench = checkPreench,
            aviso = aviso,
            rotina = if (mudou) rot else null,
        )
    }

    /**
     * "Guardar treino": reconstrói (marcando as preenchidas se [escolha] = MARCAR ou [guardarPreenchidas]),
     * junta as [notas] (aparadas), calcula `prs` e remove o `alvo` de cada exercício. Gravar o resultado e, se
     * pedido, `Rotinas.atualizada(rotina, final)`.
     */
    fun finalizar(t: Treino, escolha: EscolhaTerminar?, guardarPreenchidas: Boolean, notas: String, agora: Long): Treino {
        val f = construir(t, escolha == EscolhaTerminar.MARCAR || guardarPreenchidas, escolha == EscolhaTerminar.VAZIO, agora)
            .copy(notas = notas.trim())
        val prs = analise.recordes(f).size
        return f.copy(prs = prs, exercicios = f.exercicios.map { if (it.alvo == null) it else it.copy(alvo = null) })
    }

    // ---------- edição de treino passado ----------

    /**
     * "Guardar" na edição: só séries feitas, sem exercícios vazios, supersets normalizados e `prs` recalculado.
     * null se não sobra nenhuma série (aviso [SEM_SERIES]).
     */
    fun guardarEdicao(t: Treino): Treino? {
        val exs = t.exercicios.map { e -> e.copy(series = e.series.filter { it.feito == true }) }.filter { it.series.isNotEmpty() }
        if (exs.isEmpty()) return null
        val f = t.copy(exercicios = Supersets.normalizar(exs, novoSs))
        return f.copy(prs = analise.recordes(f).size)
    }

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
        fun serieAnterior(prev: ExTreino?, e: ExTreino, j: Int): Serie? {
            if (prev == null) return null
            val eA = e.series.getOrNull(j)?.tipo == TipoSerie.A
            var ord = 0
            for (k in 0 until minOf(j, e.series.size)) if ((e.series[k].tipo == TipoSerie.A) == eA) ord++
            val lista = prev.series.filter { (it.tipo == TipoSerie.A) == eA }
            return lista.getOrNull(ord) ?: if (eA) null else lista.lastOrNull()
        }

        /** Série "preenchida": não feita e com algum valor em kg/reps/seg/km/min. */
        fun preenchida(s: Serie): Boolean = s.feito != true && TiposEx.TODOS_CAMPOS.any { s.valor(it) != null }

        /** Séries de aquecimento para uma carga de trabalho [base] (kg), sem verificar o mínimo de 20 kg. */
        fun series(base: Double): List<Serie> {
            val passo = if (base >= 40) 2.5 else 1.0
            fun arr(v: Double) = max(passo, Num.arredondar(v / passo) * passo)
            return listOf(0.5 to 8, 0.7 to 5, 0.85 to 3).map { (f, r) ->
                Serie(tipo = TipoSerie.A, feito = false, kg = arr(base * f), reps = r.toDouble())
            }
        }

        /** `"Aquecimento sugerido: {kg} kg × 8 · {kg} kg × 5 · {kg} kg × 3"`. */
        fun textoAquecimento(series: List<Serie>): String =
            "Aquecimento sugerido: " + series.joinToString(" · ") { "${Num.fmtKg(it.kg)} kg × ${Num.js(it.reps)}" }

        /** Ao entrar em "Editar" um treino passado: as séries sem `feito` ficam feitas. */
        fun prepararEdicao(t: Treino): Treino = t.copy(exercicios = t.exercicios.map { e ->
            if (e.series.none { it.feito == null }) e else e.copy(series = e.series.map { if (it.feito == null) it.copy(feito = true) else it })
        })

        /** Muda o início mantendo a duração (o fim acompanha). */
        fun mudarInicio(t: Treino, inicio: Long): Treino {
            val dur = (t.fim ?: t.inicio) - t.inicio
            return t.copy(inicio = inicio, fim = inicio + dur)
        }

        /** "Duração (min)": `fim = inicio + min × 60 000`; texto inválido → sem mudança. */
        fun mudarDuracao(t: Treino, texto: String?): Treino {
            val m = Num.ler(texto) ?: return t
            return t.copy(fim = t.inicio + Num.arredondarInt(m * 60000))
        }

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
