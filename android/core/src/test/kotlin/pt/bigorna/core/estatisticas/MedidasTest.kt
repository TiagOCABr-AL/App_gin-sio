package pt.bigorna.core.estatisticas

import pt.bigorna.core.modelo.Medida
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MedidasTest {
    private val zona = ZoneId.of("Europe/Lisbon")
    private fun ms(a: Int, m: Int, d: Int) = LocalDateTime.of(a, m, d, 12, 0).atZone(zona).toInstant().toEpochMilli()

    private val medidas = listOf(
        Medida("m1", ms(2026, 1, 1), "Medidas iniciais", peso = 72.4, gordura = 18.5, cintura = 80.0),
        Medida("m2", ms(2026, 1, 8), "em jejum", peso = 71.95, cintura = 80.0),
        Medida("m3", ms(2026, 1, 15), "", peso = 72.5, braco = 35.0),
    )

    @Test
    fun `campos na ordem da web`() {
        assertEquals(listOf("peso", "gordura", "cintura", "peito", "anca", "braco", "coxa", "gemeo"), Medidas.CAMPOS_MED.map { it.chave })
        assertEquals(listOf("Peso", "Gordura", "Cintura", "Peito", "Anca", "Braço", "Coxa", "Gémeo"), Medidas.CAMPOS_MED.map { it.rotulo })
        assertEquals(listOf("kg", "%", "cm", "cm", "cm", "cm", "cm", "cm"), Medidas.CAMPOS_MED.map { it.unidade })
        assertEquals("Braço (cm)", CampoMed.BRACO.rotuloForm)
        assertEquals(CampoMed.GEMEO, CampoMed.de("gemeo"))
        assertNull(CampoMed.de("x"))
        for (c in CampoMed.entries) assertEquals(1.5, c.valor(c.com(Medida("x"), 1.5)))
    }

    @Test
    fun `usados, ultimos e variacao`() {
        // 72,5 − 71,95 = 0,5499999999999972 em double → "0,5", como no JavaScript
        assertEquals(listOf(CampoMed.PESO, CampoMed.GORDURA, CampoMed.CINTURA, CampoMed.BRACO), Medidas.usados(medidas))
        assertEquals(mapOf(CampoMed.PESO to 72.5, CampoMed.GORDURA to 18.5, CampoMed.CINTURA to 80.0, CampoMed.BRACO to 35.0), Medidas.ultimos(medidas))
        assertEquals("+0,5 desde 8/01/2026", Medidas.variacao(medidas, CampoMed.PESO, zona))
        assertEquals("−0,5 desde 1/01/2026", Medidas.variacao(medidas.take(2), CampoMed.PESO, zona))
        assertEquals("igual ao registo anterior", Medidas.variacao(medidas, CampoMed.CINTURA, zona))
        assertEquals("", Medidas.variacao(medidas, CampoMed.GORDURA, zona))
        assertEquals("", Medidas.variacao(medidas, CampoMed.PEITO, zona))
    }

    @Test
    fun `mosaicos`() {
        assertEquals(
            listOf(
                MosaicoMedida(CampoMed.PESO, "72,5", "kg", "Peso · +0,5 desde 8/01/2026"),
                MosaicoMedida(CampoMed.GORDURA, "18,5", "%", "Gordura"),
                MosaicoMedida(CampoMed.CINTURA, "80", "cm", "Cintura · igual ao registo anterior"),
                MosaicoMedida(CampoMed.BRACO, "35", "cm", "Braço"),
            ),
            Medidas.mosaicos(medidas, zona),
        )
    }

    @Test
    fun `metrica, serie e textos`() {
        val usados = Medidas.usados(medidas)
        assertEquals(CampoMed.PESO, Medidas.metrica(null, usados))
        assertEquals(CampoMed.BRACO, Medidas.metrica(CampoMed.BRACO, usados))
        assertEquals(CampoMed.PESO, Medidas.metrica(CampoMed.COXA, usados))
        assertEquals(CampoMed.CINTURA, Medidas.metrica(CampoMed.PESO, listOf(CampoMed.CINTURA)))
        assertEquals(CampoMed.PESO, Medidas.metrica(CampoMed.COXA, emptyList()))
        assertEquals(listOf(Ponto(ms(2026, 1, 1), 80.0), Ponto(ms(2026, 1, 8), 80.0)), Medidas.serie(medidas, CampoMed.CINTURA))
        assertEquals("Peso 72,4 kg · Gordura 18,5 % · Cintura 80 cm · Medidas iniciais", Medidas.textoRegisto(medidas[0]))
        assertEquals("Peso 72,5 kg · Braço 35 cm", Medidas.textoRegisto(medidas[2]))
        assertEquals("71,95", Medidas.textoCampo(71.95))
        assertEquals("", Medidas.textoCampo(null))
    }

    @Test
    fun `cartao do progresso`() {
        assertEquals(CartaoMedidas("Medidas", "Regista o teu peso e as tuas medidas", null), Medidas.cartao(emptyList(), zona))
        assertEquals(CartaoMedidas("72,5 kg", "peso a 15/01/2026 · ver medidas", medidas[2]), Medidas.cartao(medidas, zona))
        assertEquals(medidas[1], Medidas.pesoAtual(medidas.take(2) + Medida("m4", ms(2026, 2, 1), cintura = 79.0)))
    }

    @Test
    fun `criar registo a partir do formulario`() {
        val m = Medidas.criar(
            id = null, data = LocalDate.of(2026, 3, 2), notas = "  de manhã ",
            textos = mapOf(CampoMed.PESO to "71,3", CampoMed.CINTURA to "79.5", CampoMed.ANCA to "", CampoMed.COXA to "abc"),
            agora = 0L, novoId = { "novo" }, zona = zona,
        )
        assertEquals(Medida("novo", ms(2026, 3, 2), "de manhã", peso = 71.3, cintura = 79.5), m)
        assertNull(Medidas.criar("m1", null, "", mapOf(CampoMed.PESO to " "), 5L, { "x" }, zona), "nenhuma medida")
        assertEquals(5L, Medidas.criar("m1", null, "", mapOf(CampoMed.PESO to "0"), 5L, { "x" }, zona)!!.data, "sem data → agora")
        val juntas = Medidas.juntar(medidas, Medida("m1", ms(2026, 2, 1), peso = 70.0))
        assertEquals(listOf("m2", "m3", "m1"), juntas.map { it.id })
    }
}
