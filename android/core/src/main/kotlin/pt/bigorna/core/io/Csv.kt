package pt.bigorna.core.io

import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.estatisticas.Medidas
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * Exportação para folha de cálculo (CSV), igual à app web (`csvTreinos`, `csvMedidas`):
 * - UTF-8 com BOM (o texto devolvido já começa por U+FEFF; gravar em UTF-8 dá `EF BB BF`);
 * - linhas terminadas em CRLF, incluindo a última;
 * - células vazias para null/""; aspas à volta quando o texto tem `"`, `,`, LF ou CR (aspas internas duplicadas);
 * - números como `String(n)` do JavaScript (ponto decimal, inteiros sem ".0").
 */
object Csv {

    /** Marca de ordem de bytes que abre os ficheiros (o Excel precisa dela para ler UTF-8). */
    const val BOM = "﻿"

    /** Cabeçalho do CSV dos treinos (as mesmas colunas do Hevy). */
    val COLUNAS_TREINOS: List<String> = listOf(
        "title", "start_time", "end_time", "description", "exercise_title", "superset_id", "exercise_notes",
        "set_index", "set_type", "weight_kg", "reps", "distance_km", "duration_seconds", "rpe", "set_notes", "muscle_group",
    )

    /** Tipo de série no formato do Hevy. */
    fun tipoHevy(t: TipoSerie): String = when (t) {
        TipoSerie.N -> "normal"
        TipoSerie.A -> "warmup"
        TipoSerie.F -> "failure"
        TipoSerie.D -> "dropset"
    }

    /**
     * CSV dos treinos: uma linha por série, treinos do mais antigo para o mais recente.
     * @param treinos ordenados por início DESCENDENTE (como em `Estado.treinos`); são percorridos ao contrário.
     * @param catalogo para o nome e o grupo de cada exercício ("Exercício removido" se desconhecido).
     */
    fun treinos(treinos: List<Treino>, catalogo: Catalogo, zona: ZoneId = ZoneId.systemDefault()): String {
        val sb = StringBuilder(BOM)
        linha(sb, COLUNAS_TREINOS)
        val celulas = ArrayList<Any?>(16)
        for (i in treinos.indices.reversed()) {
            val t = treinos[i]
            val ini = isoLocal(t.inicio, zona)
            val fim = isoLocal(t.fim?.takeIf { it != 0L } ?: t.inicio, zona)
            val ssNum = HashMap<String, Int>()
            for (e in t.exercicios) {
                val x = catalogo.ex(e.exId)
                val ss = e.ss?.takeIf { it.isNotEmpty() }
                if (ss != null && ss !in ssNum) ssNum[ss] = ssNum.size
                e.series.forEachIndexed { j, s ->
                    celulas.clear()
                    celulas += t.nome
                    celulas += ini
                    celulas += fim
                    celulas += t.notas
                    celulas += x.nome
                    celulas += ss?.let { ssNum[it] }
                    celulas += e.nota
                    celulas += j
                    celulas += tipoHevy(s.tipo)
                    celulas += s.kg
                    celulas += s.reps
                    celulas += s.km
                    celulas += s.seg ?: s.min?.let { NumeroJs.arredondar(it * 60) }
                    celulas += s.rpe
                    celulas += s.nota
                    celulas += x.grupo
                    linha(sb, celulas)
                }
            }
        }
        return sb.toString()
    }

    /** CSV das medidas, por data ascendente (como em `Estado.medidas`): data local, um campo por medida, notas. */
    fun medidas(medidas: List<Medida>, zona: ZoneId = ZoneId.systemDefault()): String {
        val sb = StringBuilder(BOM)
        linha(sb, buildList { add("data"); Medidas.CAMPOS_MED.forEach { add("${it.rotulo} (${it.unidade})") }; add("notas") })
        val celulas = ArrayList<Any?>(10)
        for (m in medidas) {
            celulas.clear()
            celulas += local(m.data, zona).toLocalDate().toString()
            Medidas.CAMPOS_MED.forEach { celulas += it.valor(m) }
            celulas += m.notas
            linha(sb, celulas)
        }
        return sb.toString()
    }

    /** Nome do ficheiro com a data local de hoje: `treinos-AAAA-MM-DD.csv`. */
    fun nomeFicheiro(base: String, agora: Long, zona: ZoneId = ZoneId.systemDefault()): String =
        "$base-${local(agora, zona).toLocalDate()}.csv"

    /** Uma célula: null/"" → vazio; números à JavaScript; aspas quando é preciso. */
    fun celula(v: Any?): String {
        val t = when (v) {
            null -> return ""
            is Double -> NumeroJs.texto(v)
            is Float -> NumeroJs.texto(v.toDouble())
            else -> v.toString()
        }
        if (t.isEmpty()) return ""
        return if (t.any { it == '"' || it == ',' || it == '\n' || it == '\r' }) "\"" + t.replace("\"", "\"\"") + "\"" else t
    }

    /** `AAAA-MM-DD HH:MM:00` na hora local (os segundos são sempre 00, como na web). */
    fun isoLocal(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String {
        val d = local(ms, zona)
        return String.format(Locale.ROOT, "%04d-%02d-%02d %02d:%02d:00", d.year, d.monthValue, d.dayOfMonth, d.hour, d.minute)
    }

    private fun local(ms: Long, zona: ZoneId): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zona)

    private fun linha(sb: StringBuilder, celulas: List<Any?>) {
        celulas.forEachIndexed { i, c -> if (i > 0) sb.append(','); sb.append(celula(c)) }
        sb.append("\r\n")
    }
}
