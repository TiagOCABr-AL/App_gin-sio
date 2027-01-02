package pt.bigorna.core.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PaletaDestaqueTest {
    private fun hex(v: Int) = "#%06x".format(v)

    /** `testes/cores.json` é escrito pelas contas da web (`node testes/cores.js --gravar`). */
    @Test
    fun `da as mesmas cores que a web`() {
        val casos = Json.parseToJsonElement(File("../../testes/cores.json").readText()).jsonArray.map { it.jsonObject }
        assertTrue(casos.size >= 20)
        for (c in casos) {
            fun texto(k: String) = c.getValue(k).jsonPrimitive.content
            val cor = texto("cor")
            val escuro = c.getValue("escuro").jsonPrimitive.boolean
            val p = PaletaDestaque.de(cor.drop(1).toInt(16), escuro)
            val nome = "$cor escuro=$escuro"
            assertEquals(texto("acc"), hex(p.acc), nome)
            assertEquals(texto("tinta"), hex(p.tinta), nome)
            assertEquals(c.getValue("ss").jsonArray.map { it.jsonPrimitive.content }, p.ss.map(::hex), nome)
        }
    }

    @Test
    fun `le-se bem com qualquer cor`() {
        for (cor in listOf(0x000000, 0xFFFFFF, 0xFFFF00, 0x0000FF, 0x00FF00, 0x808080, 0x3B0A45)) for (escuro in listOf(true, false)) {
            val p = PaletaDestaque.de(cor, escuro)
            val (bg, sup) = if (escuro) 0x121110 to 0x1B1A18 else 0xF6F3EE to 0xFFFFFF
            val nome = "${hex(cor)} escuro=$escuro"
            assertTrue(PaletaDestaque.contraste(p.acc, bg) >= 4.5, nome)
            assertTrue(PaletaDestaque.contraste(p.acc, p.tinta) >= 4.4, nome)
            p.ss.forEach { assertTrue(PaletaDestaque.contraste(it, sup) >= 4.4, "$nome ${hex(it)}") }
        }
    }

    @Test
    fun `cinzentos nao mudam as cores dos supersets`() {
        assertEquals(PaletaDestaque.SS_ESCURO, PaletaDestaque.de(0x9A9A9A, true).ss)
        assertEquals(PaletaDestaque.SS_CLARO, PaletaDestaque.de(0x444444, false).ss)
    }
}
