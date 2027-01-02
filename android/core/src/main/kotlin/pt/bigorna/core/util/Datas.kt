package pt.bigorna.core.util

import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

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

    /** [formato]: posição na lista de `DATA_TEXTO` (Rust). */
    private fun data(formato: Int, ms: Long, zona: ZoneId): String =
        Nativo.op(Op.DATA_TEXTO, { byte(formato); longo(ms); zona(zona) }) { texto() }

    private fun duracao(formato: Int, v: Long): String = Nativo.op(Op.DURACAO_TEXTO, { byte(formato); longo(v) }) { texto() }

    /** Dia da semana curto + dia/mês: `"segunda, 5/01"` (cartões de treino). */
    fun fData(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String = data(0, ms, zona)

    /** Data com ano: `"5/01/2026"` (detalhe do treino, medidas). */
    fun fDataAno(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String = data(1, ms, zona)

    /** Mês e ano: `"janeiro de 2026"` (o histórico capitaliza a 1.ª letra com [capitalizar]). */
    fun fMes(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String = data(2, ms, zona)

    /** Hora 24 h com 2 dígitos: `"08:05"`. */
    fun fHora(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String = data(3, ms, zona)

    /** Hora com segundos: `"08:05:09"` (notificação "Termina às …"). */
    fun fHoraSeg(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String = data(4, ms, zona)

    /** Data longa do ecrã Treinar: `"segunda-feira, 5 de janeiro"`. */
    fun fHoje(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String = data(5, ms, zona)

    /** Primeira letra em maiúscula (`"janeiro de 2026"` → `"Janeiro de 2026"`). */
    fun capitalizar(t: String): String = if (t.isEmpty()) t else t.substring(0, 1).uppercase(PT) + t.substring(1)

    /** Há quanto tempo foi, para os cartões do menu Treinos: `"Hoje, 19:05"`, `"Ontem, 08:30"`, `"Segunda, 5/01, 08:05"`. */
    fun quandoFoi(ms: Long, agora: Long, zona: ZoneId = ZoneId.systemDefault()): String {
        fun dia(t: Long) = Instant.ofEpochMilli(t).atZone(zona).toLocalDate()
        val quando = when (ChronoUnit.DAYS.between(dia(ms), dia(agora))) {
            0L -> "Hoje"
            1L -> "Ontem"
            else -> capitalizar(fData(ms, zona))
        }
        return "$quando, ${fHora(ms, zona)}"
    }

    /**
     * Duração em minutos arredondados (`Math.round`): `< 60` → `"45 min"`; senão `"1 h 05 min"`.
     * Negativos contam como 0.
     */
    fun fmtDur(ms: Long): String = duracao(0, ms)

    /** Relógio `"M:SS"` ou `"H:MM:SS"` (segundos truncados; negativos = 0): `"0:07"`, `"12:30"`, `"1:02:03"`. */
    fun fmtRelogio(ms: Long): String = duracao(1, ms)

    /** Tempo de descanso: `0` → `"sem descanso"`; senão `"M:SS"` (90 → `"1:30"`, 45 → `"0:45"`). */
    fun fmtDesc(seg: Int): String = duracao(2, seg.toLong())

    /** Instante (ms) da 00:00 local da segunda-feira da semana de [ms]. */
    fun semana(ms: Long, zona: ZoneId = ZoneId.systemDefault()): Long =
        Nativo.op(Op.DATA_SEMANA, { longo(ms); zona(zona) }) { longo() }

    /** Texto `yyyy-MM-ddTHH:mm` em hora local (valor do campo "Início" ao editar um treino). */
    fun dtLocal(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String = data(6, ms, zona)

    /** Inverso de [dtLocal] (`"2026-01-05T08:05"` → ms); texto inválido → null. */
    fun lerDtLocal(t: String, zona: ZoneId = ZoneId.systemDefault()): Long? =
        Nativo.op(Op.DATA_LER, { texto(t); zona(zona) }) { longoOu() }

    /** Dia local `AAAA-MM-DD` (nomes de ficheiros). */
    internal fun isoDia(ms: Long, zona: ZoneId): String = data(8, ms, zona)

    /** `AAAA-MM-DD HH:MM` na hora local. */
    internal fun isoMinutos(ms: Long, zona: ZoneId): String = data(7, ms, zona)
}
