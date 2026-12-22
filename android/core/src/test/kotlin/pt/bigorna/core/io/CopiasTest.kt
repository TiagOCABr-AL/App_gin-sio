package pt.bigorna.core.io

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import pt.bigorna.core.dados.JsonBigorna
import pt.bigorna.core.dados.Pacote
import pt.bigorna.core.modelo.Alvo
import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.modelo.Estado
import pt.bigorna.core.modelo.ExRotina
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.Perfil
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CopiasTest {
    private val zona = ZoneId.of("Europe/Lisbon")
    private val agora = 1765787400123L // 2025-12-15 08:30:00.123 (UTC = Lisboa no inverno)

    private val estado = Estado(
        carregado = true,
        exercicios = listOf(Exercicio("c-trx", "Remada TRX", "Costas", "Suspensão", TipoEx.PC, pctCorp = 0.6, apagado = true)),
        rotinas = listOf(Rotina("r1", "Superior", "", 2, listOf(ExRotina("b-supino-halteres", 4, "8-12", 22.5, 90, "sX"), ExRotina("b-prancha", 3, "45", null, 60)))),
        treinos = listOf(
            Treino(
                id = "t1", nome = "Superior", rotinaId = "r1", inicio = 1765790000000L, fim = 1765794200000L, notas = "Boa", prs = 1,
                exercicios = listOf(
                    ExTreino(
                        "b-supino-halteres", nota = "pega neutra", descanso = 90, sugKg = 25.0, semSug = true,
                        series = listOf(Serie(TipoSerie.A, true, 12.0, 8.0), Serie(TipoSerie.N, true, 25.0, 10.0, rpe = 8.5, nota = "última custou")),
                    ),
                ),
            ),
            Treino(id = "h1abc", nome = "Hevy", inicio = 1765000000000L, fim = 1765003600000L, importado = "hevy"),
        ),
        medidas = listOf(Medida("m1", 1765796400000L, "em jejum", peso = 72.4, gordura = 18.5, cintura = 80.0)),
        def = Definicoes(cor = "#2563eb", tema = "escuro", descanso = 120, incKg = 1.25, som = false),
        notasEx = mapOf("b-supino-halteres" to "banco na posição 4"),
        ativo = Treino("a1", "Em curso", inicio = 1765800000000L, exercicios = listOf(ExTreino("b-prancha", alvo = Alvo("45"), series = listOf(Serie(feito = false))))),
    )

    @Test
    fun `escreve treinos-v1 como o servidor e volta a ler igual`() {
        val texto = Copias.escrever(estado, "tiago", agora, zona)
        val raiz = JsonBigorna.parseToJsonElement(texto).jsonObject
        assertEquals(
            listOf("rotinas", "treinos", "exercicios", "medidas", "definicoes", "ativo", "agora", "formato", "conta", "exportado"),
            raiz.keys.toList(),
        )
        assertEquals("treinos-v1", raiz["formato"]!!.jsonPrimitive.content)
        assertEquals("tiago", raiz["conta"]!!.jsonPrimitive.content)
        assertEquals("2025-12-15 08:30", raiz["exportado"]!!.jsonPrimitive.content)
        assertTrue("\"agora\": 1765787400.123" in texto, texto.lines().first { "agora" in it })
        assertTrue(texto.startsWith("{\n \"rotinas\": [\n  {\n   \"id\": \"r1\","), texto.take(80))
        assertTrue("\"kg\": 25," in texto, "inteiros sem .0")
        assertTrue("\"kg\": 22.5," in texto)
        assertTrue("posição" in texto, "UTF-8 sem escapes")
        val defs = raiz["definicoes"] as JsonArray
        assertEquals("geral", defs[0].jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals("#2563eb", defs[0].jsonObject["cor"]!!.jsonPrimitive.content)
        assertEquals(JsonPrimitive("banco na posição 4"), defs[1].jsonObject["notas"]!!.jsonObject["b-supino-halteres"])
        assertEquals("a1", raiz["ativo"]!!.jsonObject["id"]!!.jsonPrimitive.content)

        val c = Copias.ler(texto)
        assertEquals(Copias.V1, c.formato)
        assertEquals("2025-12-15 08:30", c.exportado)
        val conta = c.contas.single()
        assertEquals("tiago", conta.nome)
        assertEquals(0, conta.ignorados)
        assertEquals(
            Pacote(estado.rotinas, estado.treinos, estado.exercicios, estado.medidas, estado.def, estado.notasEx),
            conta.pacote,
        )
        assertEquals(conta.pacote, c.daConta("outro nome qualquer"), "v1: a conta do ficheiro não interessa")
        assertEquals(
            "Repor a cópia de 2025-12-15 08:30? Treinos, rotinas e exercícios com o mesmo identificador são substituídos; os outros mantêm-se.",
            c.textoConfirmar,
        )
        assertEquals("bigorna-copia-2025-12-15.json", Copias.nomeFicheiro(agora, zona))
    }

    @Test
    fun `sem treino em curso escreve null e agora exato`() {
        val texto = Copias.escrever(Estado(), null, 1765787400000L, zona)
        val raiz = JsonBigorna.parseToJsonElement(texto).jsonObject
        assertEquals("null", raiz["ativo"].toString())
        assertEquals("null", raiz["conta"].toString())
        assertTrue("\"agora\": 1765787400," in texto, texto)
        val p = Copias.ler(texto).contas.single().pacote
        assertEquals(Definicoes(), p.def)
        assertTrue(p.notasEx.isEmpty())
        assertEquals(1, p.total)
    }

    private val v2 = """
        {
         "contas": [
          {
           "definicoes": [{"id": "geral", "tema": "claro", "descanso": 60}, {"id": "notas-ex", "notas": {"b-prancha": "costas direitas", "b-x": 5}}, {"id": "outro"}],
           "exercicios": [{"id": "c-a", "nome": "A", "tipo": "reps"}, {"id": "c a", "nome": "id inválido"}, "não é objeto", {"nome": "sem id"}],
           "formato": "treinos-v1",
           "medidas": [{"id": "m1", "data": 1765796400000, "peso": 70}],
           "nome": "ana",
           "perfil": {"nome": "Ana", "altura": 165.0},
           "rotinas": [{"id": "r1", "nome": "Pernas", "exercicios": [{"exId": "b-agachamento-goblet", "series": 3, "reps": 10}]}],
           "treinos": [
            {"id": "t1", "nome": "Pernas", "inicio": 1765000000000, "fim": 1765003600000, "exercicios": [{"exId": "b-agachamento-goblet", "series": [{"tipo": "N", "kg": 20, "reps": 10}]}], "campoNovo": {"x": 1}},
            {"id": 12345, "nome": "id numérico", "inicio": 1764000000000},
            {"id": "${"x".repeat(65)}", "nome": "id comprido"},
            {"id": "t-mau", "inicio": "não é número"}
           ]
          },
          {"formato": "treinos-v1", "nome": "tiago", "treinos": [{"id": "t9", "nome": "Outro"}]},
          {"formato": "treinos-v1", "nome": null, "rotinas": {"id": "x"}}
         ],
         "exportado": "2026-12-15 03:30",
         "formato": "treinos-v2"
        }
    """.trimIndent()

    @Test
    fun `le treinos-v2 com varias contas e documentos invalidos`() {
        val c = Copias.ler(v2)
        assertEquals(Copias.V2, c.formato)
        assertEquals(listOf("ana", "tiago", null), c.contas.map { it.nome })
        val ana = c.contas[0]
        assertEquals(Perfil(nome = "Ana", altura = 165.0), ana.perfil)
        val p = ana.pacote
        assertEquals(listOf("c-a"), p.exercicios.map { it.id })
        assertEquals(TipoEx.REPS, p.exercicios[0].tipo)
        assertEquals(listOf("t1", "12345"), p.treinos.map { it.id }, "id numérico vira texto, como str() no servidor")
        assertNull(p.treinos[0].exercicios[0].series[0].feito)
        assertTrue(p.treinos[0].exercicios[0].series[0].feita, "feito ausente conta como feito")
        assertEquals("10", p.rotinas[0].exercicios[0].reps, "reps numérico lido como texto")
        assertEquals(Definicoes(tema = "claro", descanso = 60), p.def)
        assertEquals(mapOf("b-prancha" to "costas direitas"), p.notasEx)
        assertEquals(70.0, p.medidas[0].peso)
        // ignorados: 3 exercícios + 2 treinos + definição "outro"
        assertEquals(6, ana.ignorados)
        assertEquals(p, c.daConta("ana"))
        assertEquals(listOf("t9"), c.daConta("tiago").treinos.map { it.id })
        assertEquals(Pacote(), c.daConta(null), "coleção que não é lista fica vazia")
        val e = assertFailsWith<CopiaInvalida> { c.daConta("rui") }
        assertEquals("Esta cópia não tem dados da tua conta", e.message)
        assertEquals("Ficheiro inválido: Esta cópia não tem dados da tua conta", Copias.erro(e))
    }

    @Test
    fun `ficheiros invalidos`() {
        for (t in listOf("", "isto não é json", "[]", "{\"formato\": \"treinos-v3\"}", "{}", "null")) {
            val e = assertFailsWith<CopiaInvalida>(t) { Copias.ler(t) }
            assertEquals("Ficheiro de cópia inválido", e.message)
        }
        val semData = Copias.ler("﻿{\"formato\": \"treinos-v1\"}")
        assertNull(semData.exportado)
        assertTrue(semData.textoConfirmar.startsWith("Repor a cópia de data desconhecida? "))
        assertEquals(Pacote(), semData.daConta("x"))
    }

    @Test
    fun `ids validos`() {
        assertTrue(Copias.ID_VALIDO.matches("m4x9k2abc1de"))
        assertTrue(Copias.ID_VALIDO.matches("c-hevy-cable_1"))
        assertFalse(Copias.ID_VALIDO.matches(""))
        assertFalse(Copias.ID_VALIDO.matches("a/b"))
        assertFalse(Copias.ID_VALIDO.matches("x".repeat(65)))
    }
}
