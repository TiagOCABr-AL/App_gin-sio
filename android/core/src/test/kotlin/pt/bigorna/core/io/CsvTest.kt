package pt.bigorna.core.io

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.dados.JsonBigorna
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.Treino
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Os ficheiros `csv/treinos.csv` e `csv/medidas.csv` foram gerados pelas funções originais `csvTreinos` e
 * `csvMedidas` de `static/app.js` (node, `TZ=Europe/Lisbon`) a partir de `csv/estado.json`.
 */
class CsvTest {
    private val zona = ZoneId.of("Europe/Lisbon")

    private fun recurso(nome: String): String =
        requireNotNull(javaClass.getResource(nome)) { nome }.readText(Charsets.UTF_8)

    private val estado = JsonBigorna.parseToJsonElement(recurso("/csv/estado.json")) as JsonObject
    private val treinos = JsonBigorna.decodeFromJsonElement(ListSerializer(Treino.serializer()), estado["treinos"]!!)
    private val exercicios = JsonBigorna.decodeFromJsonElement(ListSerializer(Exercicio.serializer()), estado["exercicios"]!!)
    private val medidas = JsonBigorna.decodeFromJsonElement(ListSerializer(Medida.serializer()), estado["medidas"]!!)

    @Test
    fun `CSV dos treinos igual ao da web`() {
        val csv = Csv.treinos(treinos, Catalogo(exercicios), zona)
        assertEquals(recurso("/csv/treinos.csv"), csv)
        assertTrue(csv.startsWith("﻿title,start_time,"))
        assertTrue(csv.endsWith("\r\n"))
    }

    @Test
    fun `CSV das medidas igual ao da web`() {
        assertEquals(recurso("/csv/medidas.csv"), Csv.medidas(medidas, zona))
    }

    @Test
    fun `CSV vazio tem so o cabecalho`() {
        assertEquals(
            "﻿title,start_time,end_time,description,exercise_title,superset_id,exercise_notes,set_index,set_type," +
                "weight_kg,reps,distance_km,duration_seconds,rpe,set_notes,muscle_group\r\n",
            Csv.treinos(emptyList(), Catalogo(emptyList()), zona),
        )
        assertEquals(
            "﻿data,Peso (kg),Gordura (%),Cintura (cm),Peito (cm),Anca (cm),Braço (cm),Coxa (cm),Gémeo (cm),notas\r\n",
            Csv.medidas(emptyList(), zona),
        )
    }

    @Test
    fun `celulas e numeros`() {
        assertEquals("", Csv.celula(null))
        assertEquals("", Csv.celula(""))
        assertEquals("0", Csv.celula(0.0))
        assertEquals("22.5", Csv.celula(22.5))
        assertEquals("3", Csv.celula(3))
        assertEquals("\"a,b\"", Csv.celula("a,b"))
        assertEquals("\"a\"\"b\"", Csv.celula("a\"b"))
        assertEquals("\"a\rb\"", Csv.celula("a\rb"))
        assertEquals("a;b", Csv.celula("a;b"))
    }

    @Test
    fun `duracao a partir dos minutos e datas locais`() {
        val t = Treino(
            id = "x", nome = "T", inicio = 1785045960000L, fim = null,
            exercicios = listOf(pt.bigorna.core.modelo.ExTreino("b-corrida", series = listOf(Serie(km = 1.0, min = 0.5)))),
        )
        val linha = Csv.treinos(listOf(t), Catalogo(emptyList()), zona).split("\r\n")[1]
        assertEquals("T,2026-07-26 07:06:00,2026-07-26 07:06:00,,Corrida,,,0,normal,,,1,30,,,Cardio", linha)
        assertEquals("treinos-2026-07-26.csv", Csv.nomeFicheiro("treinos", 1785045960000L, zona))
        assertEquals("2026-07-26 07:06:00", Csv.isoLocal(1785045999999L, zona), "segundos sempre 00")
    }
}
