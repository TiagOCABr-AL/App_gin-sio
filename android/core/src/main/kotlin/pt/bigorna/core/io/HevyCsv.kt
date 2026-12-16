package pt.bigorna.core.io

import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.dados.Pacote
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.ExRotina
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.regras.Analise
import pt.bigorna.core.util.Datas
import pt.bigorna.core.util.Ids
import pt.bigorna.core.util.Num
import java.text.Normalizer
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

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
    fun lerCsv(texto: String): List<Map<String, String>> {
        val linhas = ArrayList<List<String>>()
        val campo = StringBuilder()
        var linha = ArrayList<String>()
        var aspas = false
        var i = 0
        val n = texto.length
        while (i < n) {
            val c = texto[i]
            if (aspas) {
                if (c == '"') {
                    if (i + 1 < n && texto[i + 1] == '"') { campo.append('"'); i++ } else aspas = false
                } else campo.append(c)
            } else when (c) {
                '"' -> aspas = true
                ',' -> { linha += campo.toString(); campo.setLength(0) }
                '\n', '\r' -> {
                    if (c == '\r' && i + 1 < n && texto[i + 1] == '\n') i++
                    linha += campo.toString(); linhas += linha
                    linha = ArrayList(); campo.setLength(0)
                }
                else -> campo.append(c)
            }
            i++
        }
        if (campo.isNotEmpty() || linha.isNotEmpty()) { linha += campo.toString(); linhas += linha }
        if (linhas.isEmpty()) return emptyList()
        val cab = linhas[0].map { aparar(it).removePrefix("﻿") }
        val out = ArrayList<Map<String, String>>(linhas.size - 1)
        for (k in 1 until linhas.size) {
            val l = linhas[k]
            if (l.size <= 1) continue
            val m = LinkedHashMap<String, String>(cab.size * 2)
            cab.forEachIndexed { j, h -> m[h] = l.getOrElse(j) { "" } }
            out += m
        }
        return out
    }

    // ------------------------------------------------------------------ datas

    /** Espaço em branco como o `\s` do JavaScript (inclui NBSP e U+202F, que o Hevy pode pôr antes de AM/PM). */
    private const val ESP = "[\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]"
    private val RE_MES_DIA = Regex("([A-Za-z]{3})[a-z]*\\.?$ESP+(\\d{1,2}),?$ESP+(\\d{4}),?$ESP+(\\d{1,2}):(\\d{2})$ESP*([AaPp][Mm])?")
    private val RE_DIA_MES = Regex("(\\d{1,2})$ESP+([A-Za-z]{3})[a-z]*\\.?$ESP+(\\d{4}),?$ESP+(\\d{1,2}):(\\d{2})$ESP*([AaPp][Mm])?")
    private val RE_ISO = Regex("([+-]\\d{6}|\\d{4})(?:-(\\d{2})(?:-(\\d{2}))?)?(?:[Tt](\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.(\\d+))?)?)?([Zz]|[+-]\\d{2}:\\d{2})?")
    private val RE_ISO_SOLTO = Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})(?:[ Tt](\\d{1,2}):(\\d{2})(?::(\\d{2})(?:\\.(\\d+))?)?(?: *([AaPp][Mm]))?)? *([Zz]|[+-]\\d{2}:?\\d{2})?")
    private val RE_EUA = Regex("(\\d{1,2})/(\\d{1,2})/(\\d{4})(?: +(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?: *([AaPp][Mm]))?)?")

    private val MESES = mapOf(
        "jan" to 0, "feb" to 1, "fev" to 1, "mar" to 2, "apr" to 3, "abr" to 3, "may" to 4, "mai" to 4, "jun" to 5,
        "jul" to 6, "aug" to 7, "ago" to 7, "sep" to 8, "set" to 8, "oct" to 9, "out" to 9, "nov" to 10, "dec" to 11, "dez" to 11,
    )

    /**
     * Data do Hevy em ms (`dataHevy`), por esta ordem (hora local de [zona]):
     * 1. `Nov 26, 2026, 7:06 AM` (procura em qualquer ponto do texto);
     * 2. `26 Nov 2026, 07:06`;
     * 3. ISO 8601 (só data = UTC, com hora e sem fuso = local, como `Date.parse`), `AAAA-MM-DD HH:MM[:SS]` (o formato do
     *    nosso CSV) e `MM/DD/AAAA HH:MM`. Outra coisa → null.
     * Meses em inglês ou português (3 primeiras letras). 12 h: PM e h < 12 → +12; AM e h = 12 → 0.
     */
    fun data(t: String, zona: ZoneId = ZoneId.systemDefault()): Long? {
        val m1 = RE_MES_DIA.find(t)
        val (d, mes, ano, h, mi, ap) = if (m1 != null) {
            val g = m1.groupValues
            Partes(g[2], g[1], g[3], g[4], g[5], g[6])
        } else {
            val m2 = RE_DIA_MES.find(t) ?: return dataIso(t, zona)
            val g = m2.groupValues
            Partes(g[1], g[2], g[3], g[4], g[5], g[6])
        }
        val mm = MESES[mes.lowercase()] ?: return null
        return local(ano.toInt(), mm, d.toInt(), hora12(h.toInt(), ap), mi.toInt(), 0, 0, zona, seculo = true)
    }

    private data class Partes(val d: String, val mes: String, val ano: String, val h: String, val mi: String, val ap: String)

    private fun hora12(h: Int, ap: String): Int = when {
        ap.isEmpty() -> h
        ap.equals("PM", ignoreCase = true) && h < 12 -> h + 12
        ap.equals("AM", ignoreCase = true) && h == 12 -> 0
        else -> h
    }

    /**
     * `new Date(ano, mês, dia, h, min, s, ms)` do JavaScript: valores fora do intervalo transbordam; com [seculo], anos
     * 0–99 → 19xx (como no construtor; as datas ISO não fazem isso).
     */
    private fun local(ano: Int, mes0: Int, dia: Int, h: Int, mi: Int, s: Int, ms: Int, zona: ZoneId, seculo: Boolean = false): Long {
        val a = if (seculo && ano in 0..99) 1900 + ano else ano
        val ldt = LocalDateTime.of(a, 1, 1, 0, 0)
            .plusMonths(mes0.toLong()).plusDays(dia - 1L).plusHours(h.toLong()).plusMinutes(mi.toLong())
            .plusSeconds(s.toLong()).plusNanos(ms * 1_000_000L)
        return ldt.atZone(zona).toInstant().toEpochMilli()
    }

    private fun dataIso(t: String, zona: ZoneId): Long? = runCatching {
        RE_ISO.matchEntire(t)?.let { m ->
            val g = m.groupValues
            val ano = g[1].toInt()
            val mes = g[2].ifEmpty { "01" }.toInt()
            val dia = g[3].ifEmpty { "01" }.toInt()
            if (mes !in 1..12 || dia !in 1..31) return null
            val temHora = g[4].isNotEmpty()
            val h = g[4].ifEmpty { "0" }.toInt()
            val mi = g[5].ifEmpty { "0" }.toInt()
            val s = g[6].ifEmpty { "0" }.toInt()
            val ms = g[7].take(3).padEnd(3, '0').toInt()
            if (h > 24 || mi > 59 || s > 59 || (h == 24 && (mi > 0 || s > 0 || ms > 0))) return null
            val fuso = g[8]
            return when {
                fuso.isNotEmpty() -> local(ano, mes - 1, dia, h, mi, s, ms, ZoneOffset.of(if (fuso == "Z" || fuso == "z") "Z" else fuso))
                temHora -> local(ano, mes - 1, dia, h, mi, s, ms, zona)
                else -> local(ano, mes - 1, dia, 0, 0, 0, 0, ZoneOffset.UTC) // só data: UTC
            }
        }
        RE_ISO_SOLTO.matchEntire(t)?.let { m ->
            val g = m.groupValues
            val mes = g[2].toInt()
            val dia = g[3].toInt()
            if (mes !in 1..12 || dia !in 1..31) return null
            val h = hora12(g[4].ifEmpty { "0" }.toInt(), g[8])
            val mi = g[5].ifEmpty { "0" }.toInt()
            val s = g[6].ifEmpty { "0" }.toInt()
            val ms = g[7].take(3).padEnd(3, '0').toInt()
            if (h > 24 || mi > 59 || s > 59) return null
            val fuso = g[9]
            val z: ZoneId = when {
                fuso.isEmpty() -> zona
                fuso == "Z" || fuso == "z" -> ZoneOffset.UTC
                else -> ZoneOffset.of(if (fuso.length == 5) fuso.substring(0, 3) + ":" + fuso.substring(3) else fuso)
            }
            return local(g[1].toInt(), mes - 1, dia, h, mi, s, ms, z)
        }
        RE_EUA.matchEntire(t)?.let { m ->
            val g = m.groupValues
            val mes = g[1].toInt()
            val dia = g[2].toInt()
            if (mes !in 1..12 || dia !in 1..31) return null
            val h = hora12(g[4].ifEmpty { "0" }.toInt(), g[7])
            val mi = g[5].ifEmpty { "0" }.toInt()
            val s = g[6].ifEmpty { "0" }.toInt()
            if (h > 24 || mi > 59 || s > 59) return null
            return local(g[3].toInt(), mes - 1, dia, h, mi, s, 0, zona)
        }
        null
    }.getOrNull()

    // ------------------------------------------------------------------ ids

    /**
     * djb2 com a semântica de 32 bits do JavaScript (`resumoHash`): `h = 5381`; por cada unidade UTF-16 `c`:
     * `h = (Math.imul(h, 33) ^ c) >>> 0`; resultado em base 36, minúsculas.
     */
    fun resumoHash(t: String): String {
        var h = 5381
        for (c in t) h = (h * 33) xor c.code
        return (h.toLong() and 0xFFFFFFFFL).toString(36)
    }

    /** Id do treino importado: `"h" + resumoHash(title + "|" + start_time)` (textos em bruto). */
    fun idTreino(titulo: String, inicio: String): String = "h" + resumoHash("$titulo|$inicio")

    private val MARCAS = Regex("\\p{M}+")
    private val NAO_ALFANUM = Regex("[^a-z0-9]+")

    /**
     * Slug como na web: minúsculas, NFD, sem marcas combinantes, cada sequência fora de `[a-z0-9]` vira `-`,
     * sem `-` no início/fim, no máximo 50 caracteres (cortado depois, por isso pode acabar em `-`).
     */
    fun slug(t: String): String {
        val s = Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD)
            .replace(MARCAS, "")
            .replace(NAO_ALFANUM, "-")
            .removePrefix("-").removeSuffix("-")
        return if (s.length > 50) s.substring(0, 50) else s
    }

    /** Id do exercício para um nome do Hevy (já aparado): da tabela [HevyNomes] ou `"c-hevy-" + slug`. */
    fun idExercicio(titulo: String): String = HevyNomes.id(titulo) ?: ("c-hevy-" + slug(titulo))

    // ------------------------------------------------------------------ conversão

    private fun tipoSerie(t: String?): TipoSerie = when (t) {
        "normal" -> TipoSerie.N
        "warmup" -> TipoSerie.A
        "failure" -> TipoSerie.F
        "dropset" -> TipoSerie.D
        else -> TipoSerie.N
    }

    private class Bloco(val exId: String, val titulo: String, val nota: String, val ss: String?) {
        val series = ArrayList<Serie>()
    }

    private class TreinoH(val id: String, val nome: String, val inicio: Long, val fim: Long, val notas: String) {
        val blocos = ArrayList<Bloco>()
    }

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
    ): ConversaoHevy {
        val treinos = LinkedHashMap<String, TreinoH>()
        val novos = LinkedHashMap<String, Pair<String, MutableList<Serie>>>() // id → (nome, amostras)
        var ignoradas = 0
        for (l in linhas) {
            val inicioTxt = l["start_time"].orEmpty()
            val ini = data(inicioTxt, zona)
            val titulo = aparar(l["exercise_title"].orEmpty())
            if (ini == null || ini == 0L || titulo.isEmpty()) { ignoradas++; continue }
            val tituloTreino = l["title"].orEmpty()
            val chave = "$tituloTreino|$inicioTxt"
            val t = treinos.getOrPut(chave) {
                val fim = data(l["end_time"].orEmpty(), zona)?.takeIf { it != 0L } ?: (ini + 3_600_000L)
                TreinoH(
                    id = "h" + resumoHash(chave),
                    nome = aparar(tituloTreino.ifEmpty { "Treino" }),
                    inicio = ini,
                    fim = maxOf(fim, ini + 60_000L),
                    notas = l["description"].orEmpty(),
                )
            }
            var exId = HevyNomes.id(titulo)
            if (exId == null) {
                exId = "c-hevy-" + slug(titulo)
                if (exId !in existentes && exId !in novos) novos[exId] = titulo to ArrayList()
            }
            val ssTxt = l["superset_id"].orEmpty()
            val ss = if (ssTxt.isNotEmpty()) "h$ssTxt" else null
            var e = t.blocos.lastOrNull()
            if (e == null || e.titulo != titulo || e.ss != ss) {
                e = Bloco(exId, titulo, l["exercise_notes"].orEmpty(), ss)
                t.blocos += e
            }
            val kg = Num.ler(l["weight_kg"])
            val reps = Num.ler(l["reps"])
            val km = Num.ler(l["distance_km"])
            val seg = Num.ler(l["duration_seconds"])
            val rpe = Num.ler(l["rpe"])
            val temKm = km != null && km != 0.0
            val temSeg = seg != null && seg != 0.0
            val s = Serie(
                tipo = tipoSerie(l["set_type"]),
                feito = true,
                kg = kg?.takeIf { it != 0.0 },
                reps = reps,
                km = if (temKm) km else null,
                min = if (temKm && temSeg) NumeroJs.arredondar(seg!! / 6) / 10 else null,
                seg = if (!temKm && temSeg) seg else null,
                rpe = rpe?.takeIf { it != 0.0 },
            )
            e.series += s
            novos[exId]?.second?.add(s)
        }
        val exNovos = novos.map { (id, v) ->
            val (nome, a) = v
            val tipo = when {
                a.any { (it.km ?: 0.0) != 0.0 } -> TipoEx.DIST
                a.any { (it.seg ?: 0.0) != 0.0 && (it.reps ?: 0.0) == 0.0 } -> TipoEx.TEMPO
                a.all { (it.kg ?: 0.0) != 0.0 } -> TipoEx.KG
                else -> TipoEx.PC
            }
            Exercicio(id = id, nome = nome, grupo = "Outro", equip = "Outro", tipo = tipo)
        }
        val lista = treinos.values.map { t ->
            val exs = t.blocos.map { b -> ExTreino(exId = b.exId, nota = b.nota, ss = b.ss, descanso = 90, series = b.series.toList()) }
            Treino(
                id = t.id, nome = t.nome, inicio = t.inicio, fim = t.fim, notas = t.notas, importado = "hevy",
                exercicios = normalizarSS(exs, novoSs),
            )
        }
        return ConversaoHevy(lista, exNovos, ignoradas)
    }

    /**
     * Supersets: exercícios seguidos com o mesmo `ss` formam um superset com um id novo; um `ss` isolado fica null
     * (`normalizarSS` da web).
     */
    internal fun normalizarSS(lista: List<ExTreino>, novoSs: () -> String): List<ExTreino> {
        val out = ArrayList<ExTreino>(lista.size)
        var i = 0
        while (i < lista.size) {
            val orig = lista[i].ss?.takeIf { it.isNotEmpty() }
            if (orig == null) { out += lista[i].copy(ss = null); i++; continue }
            var j = i
            while (j + 1 < lista.size && lista[j + 1].ss == orig) j++
            val id = if (j > i) novoSs() else null
            for (k in i..j) out += lista[k].copy(ss = id)
            i = j + 1
        }
        return out
    }

    /**
     * Lê o ficheiro e prepara o diálogo de confirmação, comparando com o [estado] atual.
     * Não lança exceções para CSV mal formado (o leitor é tolerante); um ficheiro sem treinos dá [ImportacaoHevy.treinos] vazio.
     */
    fun analisar(
        texto: String,
        estado: Estado,
        zona: ZoneId = ZoneId.systemDefault(),
        novoSs: () -> String = Ids::superset,
    ): ImportacaoHevy {
        val r = converter(lerCsv(texto), estado.exercicios.mapTo(HashSet()) { it.id }, zona, novoSs)
        val ids = estado.treinos.mapTo(HashSet()) { it.id }
        var ini = Long.MAX_VALUE
        var fim = Long.MIN_VALUE
        var series = 0
        val exIds = HashSet<String>()
        var repetidos = 0
        for (t in r.treinos) {
            if (t.id in ids) repetidos++
            ini = minOf(ini, t.inicio)
            fim = maxOf(fim, t.inicio)
            for (e in t.exercicios) { exIds += e.exId; series += e.series.size }
        }
        if (r.treinos.isEmpty()) { ini = 0; fim = 0 }
        val nomesRot = estado.rotinas.mapTo(HashSet()) { it.nome }
        val porNome = LinkedHashMap<String, Treino>()
        val limite = fim - 60 * 86_400_000L
        for (t in r.treinos.sortedByDescending { it.inicio }) {
            if (t.inicio > limite && t.nome !in porNome && t.nome !in nomesRot) porNome[t.nome] = t
        }
        return ImportacaoHevy(
            treinos = r.treinos, novos = r.novos, ignoradas = r.ignoradas, repetidos = repetidos,
            exercicios = exIds.size, series = series, inicio = ini, fim = fim, sugestoes = porNome.values.toList(),
        )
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
    ): Pacote {
        val exercicios = estado.exercicios + imp.novos
        val novosIds = imp.treinos.mapTo(HashSet()) { it.id }
        val treinos = (estado.treinos.filter { it.id !in novosIds } + imp.treinos).sortedByDescending { it.inicio }
        val catalogo = Catalogo(exercicios)
        val analise = Analise(estado.copy(exercicios = exercicios, treinos = treinos), catalogo)
        val comPrs = imp.treinos.map { it.copy(prs = analise.recordes(it).size) }
        val base = estado.rotinas.size
        val rotinas = escolhidas.mapIndexed { k, t ->
            Rotina(
                id = novoId(),
                nome = t.nome,
                notas = NOTAS_ROTINA,
                ordem = base + k,
                exercicios = t.exercicios.map { e -> exRotina(e, catalogo) },
            )
        }
        return Pacote(rotinas = rotinas, treinos = comPrs, exercicios = imp.novos)
    }

    private fun exRotina(e: ExTreino, catalogo: Catalogo): ExRotina {
        val ns = e.series.filter { it.tipo != TipoSerie.A }
        val u = e.series.firstOrNull { it.tipo == TipoSerie.N } ?: ns.firstOrNull() ?: e.series.firstOrNull() ?: Serie()
        return ExRotina(
            exId = e.exId,
            series = if (ns.isNotEmpty()) ns.size else e.series.size,
            reps = (u.reps ?: u.seg)?.let { NumeroJs.texto(it) } ?: "",
            kg = if (catalogo.ex(e.exId).tipo == TipoEx.KG) u.kg else null,
            descanso = 90,
            ss = e.ss,
        )
    }

    /** `String.prototype.trim` do JavaScript (também tira NBSP, BOM e os outros espaços Unicode). */
    internal fun aparar(s: String): String {
        var a = 0
        var b = s.length
        while (a < b && espacoJs(s[a])) a++
        while (b > a && espacoJs(s[b - 1])) b--
        return s.substring(a, b)
    }

    private fun espacoJs(c: Char): Boolean = when (c) {
        '\t', '\n', '\u000B', '\u000C', '\r', ' ', ' ', ' ', ' ', ' ', ' ', ' ', '　', '﻿' -> true
        else -> c in ' '..' '
    }
}
