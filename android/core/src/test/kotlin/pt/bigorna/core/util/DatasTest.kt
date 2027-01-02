package pt.bigorna.core.util

import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DatasTest {
    private val lx = ZoneId.of("Europe/Lisbon")
    private fun ms(a: Int, m: Int, d: Int, h: Int = 0, mi: Int = 0, s: Int = 0) =
        LocalDateTime.of(a, m, d, h, mi, s).atZone(lx).toInstant().toEpochMilli()

    @Test
    fun `formatos de data iguais ao Intl pt-PT`() {
        // referências obtidas com Intl.DateTimeFormat('pt-PT') (ICU 78 / CLDR 48)
        val t = ms(2026, 1, 5, 8, 5, 9)
        assertEquals("segunda, 5/01", Datas.fData(t, lx))
        assertEquals("5/01/2026", Datas.fDataAno(t, lx))
        assertEquals("janeiro de 2026", Datas.fMes(t, lx))
        assertEquals("08:05", Datas.fHora(t, lx))
        assertEquals("08:05:09", Datas.fHoraSeg(t, lx))
        assertEquals("segunda-feira, 5 de janeiro", Datas.fHoje(t, lx))
        val u = ms(2026, 12, 15, 23, 59, 59)
        assertEquals("terça, 15/12", Datas.fData(u, lx))
        assertEquals("15/12/2026", Datas.fDataAno(u, lx))
        assertEquals("dezembro de 2026", Datas.fMes(u, lx))
        assertEquals("terça-feira, 15 de dezembro", Datas.fHoje(u, lx))
        assertEquals("00:00", Datas.fHora(ms(2026, 7, 1), lx))
        assertEquals("sábado, 15/08", Datas.fData(ms(2026, 8, 15), lx))
        assertEquals("março de 2026", Datas.fMes(ms(2026, 3, 1), lx))
        assertEquals("Março de 2026", Datas.capitalizar(Datas.fMes(ms(2026, 3, 1), lx)))
    }

    @Test
    fun `quandoFoi conta dias do calendario`() {
        val agora = ms(2026, 1, 6, 0, 10)
        assertEquals("Hoje, 00:05", Datas.quandoFoi(ms(2026, 1, 6, 0, 5), agora, lx))
        assertEquals("Ontem, 23:55", Datas.quandoFoi(ms(2026, 1, 5, 23, 55), agora, lx))
        assertEquals("Domingo, 4/01, 08:05", Datas.quandoFoi(ms(2026, 1, 4, 8, 5), agora, lx))
        assertEquals("Ontem, 12:00", Datas.quandoFoi(ms(2026, 3, 28, 12), ms(2026, 3, 29, 12), lx)) // muda a hora
    }

    @Test
    fun `fmtDur fmtRelogio fmtDesc`() {
        assertEquals("45 min", Datas.fmtDur(45 * 60000L))
        assertEquals("1 h 05 min", Datas.fmtDur(65 * 60000L))
        assertEquals("0 min", Datas.fmtDur(-5000))
        assertEquals("1 min", Datas.fmtDur(30000)) // Math.round(0.5) = 1
        assertEquals("0 min", Datas.fmtDur(29999))
        assertEquals("1 h 00 min", Datas.fmtDur(3_570_000)) // 59,5 → 60
        assertEquals("0:07", Datas.fmtRelogio(7999))
        assertEquals("12:30", Datas.fmtRelogio(750_000))
        assertEquals("1:02:03", Datas.fmtRelogio(3_723_000))
        assertEquals("0:00", Datas.fmtRelogio(-10))
        assertEquals("sem descanso", Datas.fmtDesc(0))
        assertEquals("1:30", Datas.fmtDesc(90))
        assertEquals("0:45", Datas.fmtDesc(45))
        assertEquals("5:00", Datas.fmtDesc(300))
    }

    @Test
    fun `semana comeca na segunda 00h locais`() {
        assertEquals(ms(2026, 12, 14), Datas.semana(ms(2026, 12, 15, 18), lx)) // terça → segunda 14
        assertEquals(ms(2026, 12, 14), Datas.semana(ms(2026, 12, 14), lx))
        assertEquals(ms(2026, 12, 14), Datas.semana(ms(2026, 12, 20, 23, 59), lx)) // domingo
        assertEquals(ms(2026, 3, 23), Datas.semana(ms(2026, 3, 29, 12), lx)) // semana com mudança de hora
    }

    @Test
    fun `dtLocal ida e volta`() {
        val t = ms(2026, 1, 5, 8, 5)
        assertEquals("2026-01-05T08:05", Datas.dtLocal(t, lx))
        assertEquals(t, Datas.lerDtLocal("2026-01-05T08:05", lx))
        assertNull(Datas.lerDtLocal("lixo", lx))
    }
}
