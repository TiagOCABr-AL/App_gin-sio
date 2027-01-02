package pt.bigorna.core.io

import java.time.ZoneId
import pt.bigorna.core.biblioteca.Catalogo
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import pt.bigorna.core.util.Datas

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

    /**
     * CSV dos treinos: uma linha por série, treinos do mais antigo para o mais recente.
     * @param treinos ordenados por início DESCENDENTE (como em `Estado.treinos`); são percorridos ao contrário.
     * @param catalogo para o nome e o grupo de cada exercício ("Exercício removido" se desconhecido).
     */
    fun treinos(treinos: List<Treino>, catalogo: Catalogo, zona: ZoneId = ZoneId.systemDefault()): String =
        Nativo.op(Op.CSV_TREINOS, { alca(catalogo.alca); treinos(treinos); zona(zona) }) { texto() }

    /** CSV das medidas, por data ascendente (como em `Estado.medidas`): data local, um campo por medida, notas. */
    fun medidas(medidas: List<Medida>, zona: ZoneId = ZoneId.systemDefault()): String =
        Nativo.op(Op.CSV_MEDIDAS, { medidas(medidas); zona(zona) }) { texto() }

    /** Nome do ficheiro com a data local de hoje: `treinos-AAAA-MM-DD.csv`. */
    fun nomeFicheiro(base: String, agora: Long, zona: ZoneId = ZoneId.systemDefault()): String =
        "$base-${Datas.isoDia(agora, zona)}.csv"

    /** Uma célula: null/"" → vazio; números à JavaScript; aspas quando é preciso. */
    fun celula(v: Any?): String = when (v) {
        null -> ""
        is Double -> NumeroJs.texto(v)
        is Float -> NumeroJs.texto(v.toDouble())
        else -> Nativo.op(Op.CSV_CELULA, { texto(v.toString()) }) { texto() }
    }

    /** `AAAA-MM-DD HH:MM:00` na hora local (os segundos são sempre 00, como na web). */
    fun isoLocal(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String = Datas.isoMinutos(ms, zona) + ":00"
}
