package pt.bigorna.core.util

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.max

/**
 * Datas e durações formatadas como na app web (`Intl.DateTimeFormat('pt-PT', …)`).
 *
 * Os textos reproduzem o que o ICU/CLDR atual (o dos browsers) escreve em pt-PT, com os nomes escritos aqui
 * (não dependem dos dados de locale do Android/JVM, que variam entre versões):
 * - [fData]   `{weekday:'short', day, month:'short'}` → `"segunda, 5/01"`
 * - [fDataAno] `{day, month:'short', year}` → `"5/01/2026"`
 * - [fMes]    `{month:'long', year}` → `"janeiro de 2026"`
 * - [fHora]   `"08:05"`; [fHoraSeg] `"08:05:09"`
 * - [fHoje]   `{weekday:'long', day, month:'long'}` → `"segunda-feira, 5 de janeiro"`
 *
 * Todas as funções aceitam o fuso (por defeito o do sistema, como o browser).
 */
object Datas {
    /** Locale pt-PT (para quem precise de `Collator`/`String.format`). */
    val PT: Locale = Locale.forLanguageTag("pt-PT")

    /** Nomes curtos dos dias, de segunda (índice 0) a domingo, como o CLDR pt-PT. */
    private val DIA_CURTO = arrayOf("segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo")
    private val DIA_LONGO = arrayOf("segunda-feira", "terça-feira", "quarta-feira", "quinta-feira", "sexta-feira", "sábado", "domingo")
    private val MES_LONGO = arrayOf(
        "janeiro", "fevereiro", "março", "abril", "maio", "junho",
        "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
    )

    private fun z(ms: Long, zona: ZoneId): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(zona)
    private fun d2(n: Int) = if (n < 10) "0$n" else n.toString()

    /** Dia da semana curto + dia/mês: `"segunda, 5/01"` (cartões de treino). */
    fun fData(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String {
        val d = z(ms, zona)
        return "${DIA_CURTO[d.dayOfWeek.value - 1]}, ${d.dayOfMonth}/${d2(d.monthValue)}"
    }

    /** Data com ano: `"5/01/2026"` (detalhe do treino, medidas). */
    fun fDataAno(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String {
        val d = z(ms, zona)
        return "${d.dayOfMonth}/${d2(d.monthValue)}/${d.year}"
    }

    /** Mês e ano: `"janeiro de 2026"` (o histórico capitaliza a 1.ª letra com [capitalizar]). */
    fun fMes(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String {
        val d = z(ms, zona)
        return "${MES_LONGO[d.monthValue - 1]} de ${d.year}"
    }

    /** Hora 24 h com 2 dígitos: `"08:05"`. */
    fun fHora(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String {
        val d = z(ms, zona)
        return "${d2(d.hour)}:${d2(d.minute)}"
    }

    /** Hora com segundos: `"08:05:09"` (notificação "Termina às …"). */
    fun fHoraSeg(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String {
        val d = z(ms, zona)
        return "${d2(d.hour)}:${d2(d.minute)}:${d2(d.second)}"
    }

    /** Data longa do ecrã Treinar: `"segunda-feira, 5 de janeiro"`. */
    fun fHoje(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String {
        val d = z(ms, zona)
        return "${DIA_LONGO[d.dayOfWeek.value - 1]}, ${d.dayOfMonth} de ${MES_LONGO[d.monthValue - 1]}"
    }

    /** Primeira letra em maiúscula (`"janeiro de 2026"` → `"Janeiro de 2026"`). */
    fun capitalizar(t: String): String = if (t.isEmpty()) t else t.substring(0, 1).uppercase(PT) + t.substring(1)

    /**
     * Duração em minutos arredondados (`Math.round`): `< 60` → `"45 min"`; senão `"1 h 05 min"`.
     * Negativos contam como 0.
     */
    fun fmtDur(ms: Long): String {
        val m = max(0L, Num.arredondarInt(ms / 60000.0))
        return if (m < 60) "$m min" else "${m / 60} h ${d2((m % 60).toInt())} min"
    }

    /** Relógio `"M:SS"` ou `"H:MM:SS"` (segundos truncados; negativos = 0): `"0:07"`, `"12:30"`, `"1:02:03"`. */
    fun fmtRelogio(ms: Long): String {
        val s = max(0L, Math.floorDiv(ms, 1000L))
        val h = s / 3600
        val m = (s / 60) % 60
        val ss = d2((s % 60).toInt())
        return if (h > 0) "$h:${d2(m.toInt())}:$ss" else "$m:$ss"
    }

    /** Tempo de descanso: `0` → `"sem descanso"`; senão `"M:SS"` (90 → `"1:30"`, 45 → `"0:45"`). */
    fun fmtDesc(seg: Int): String =
        if (seg == 0) "sem descanso" else "${Math.floorDiv(seg, 60)}:${(seg % 60).toString().padStart(2, '0')}"

    /** Instante (ms) da 00:00 local da segunda-feira da semana de [ms]. */
    fun semana(ms: Long, zona: ZoneId = ZoneId.systemDefault()): Long =
        z(ms, zona).toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .atStartOfDay(zona).toInstant().toEpochMilli()

    /** Texto `yyyy-MM-ddTHH:mm` em hora local (valor do campo "Início" ao editar um treino). */
    fun dtLocal(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String {
        val d = z(ms, zona)
        return "${d.year.toString().padStart(4, '0')}-${d2(d.monthValue)}-${d2(d.dayOfMonth)}T${d2(d.hour)}:${d2(d.minute)}"
    }

    /** Inverso de [dtLocal] (`"2026-01-05T08:05"` → ms); texto inválido → null. */
    fun lerDtLocal(t: String, zona: ZoneId = ZoneId.systemDefault()): Long? =
        runCatching { LocalDateTime.parse(t).atZone(zona).toInstant().toEpochMilli() }.getOrNull()
}
