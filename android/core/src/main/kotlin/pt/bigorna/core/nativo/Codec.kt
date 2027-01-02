package pt.bigorna.core.nativo

import pt.bigorna.core.dados.Pacote
import pt.bigorna.core.modelo.Alvo
import pt.bigorna.core.modelo.Definicoes
import pt.bigorna.core.modelo.ExRotina
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.Serie
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.ZoneId

/*
 * Formato binário entre o Kotlin e o Rust (o par deste ficheiro é `rust/nucleo/src/codec.rs` e `modelo.rs`; a ordem dos
 * campos tem de ser a mesma). Inteiros em little-endian, textos em UTF-8 com o tamanho antes, opcionais com um byte antes.
 */

private val TIPOS_EX = TipoEx.entries.toTypedArray()
private val TIPOS_SERIE = TipoSerie.entries.toTypedArray()

/** Acima disto a memória não fica guardada para a chamada seguinte. */
private const val MAX_GUARDADO = 1 shl 20

internal class Escritor {
    var b = ByteArray(4096); private set
    var n = 0; private set
    private var bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)

    /** Objetos nativos usados na chamada: ficam referidos até ela acabar, para o coletor de lixo não os libertar a meio. */
    private val alcas = ArrayList<Alca>(2)

    /** Pronto para outra chamada; false se ficou grande demais para guardar. */
    fun limpar(): Boolean {
        n = 0
        alcas.clear()
        return b.size <= MAX_GUARDADO
    }

    private fun lugar(mais: Int) {
        if (n + mais > b.size) {
            b = b.copyOf(maxOf(b.size * 2, n + mais))
            bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        }
    }

    fun byte(v: Int) { lugar(1); b[n++] = v.toByte() }
    fun sim(v: Boolean) = byte(if (v) 1 else 0)
    fun int(v: Int) { lugar(4); bb.putInt(n, v); n += 4 }
    fun longo(v: Long) { lugar(8); bb.putLong(n, v); n += 8 }
    fun real(v: Double) { lugar(8); bb.putDouble(n, v); n += 8 }
    fun real32(v: Float) { lugar(4); bb.putFloat(n, v); n += 4 }
    fun alca(a: Alca) { alcas += a; longo(a.id) }
    fun zona(z: ZoneId) = texto(z.id)

    fun texto(t: String) {
        val k = t.length
        lugar(4 + k)
        for (i in 0 until k) {
            val c = t[i].code
            if (c >= 0x80) return textoUtf8(t)
            b[n + 4 + i] = c.toByte()
        }
        bb.putInt(n, k)
        n += 4 + k
    }

    private fun textoUtf8(t: String) {
        val u = t.encodeToByteArray()
        lugar(4 + u.size)
        bb.putInt(n, u.size)
        u.copyInto(b, n + 4)
        n += 4 + u.size
    }

    inline fun <T : Any> talvez(v: T?, f: (T) -> Unit) {
        sim(v != null)
        if (v != null) f(v)
    }

    inline fun <T> lista(l: Collection<T>, f: (T) -> Unit) {
        int(l.size)
        for (x in l) f(x)
    }

    fun textoOu(t: String?) = talvez(t) { texto(it) }
    fun realOu(v: Double?) = talvez(v) { real(it) }
    fun intOu(v: Int?) = talvez(v) { int(it) }
    fun longoOu(v: Long?) = talvez(v) { longo(it) }
    fun textos(l: Collection<String>) = lista(l) { texto(it) }

    // ---------- modelos ----------

    fun tipo(t: TipoEx) = byte(t.ordinal)

    fun exercicio(e: Exercicio) {
        texto(e.id); texto(e.nome); texto(e.grupo); texto(e.equip); tipo(e.tipo); real(e.pctCorp); sim(e.apagado)
    }

    fun serie(s: Serie) {
        var m = s.tipo.ordinal or ((if (s.feito == null) 0 else if (s.feito) 2 else 1) shl 2)
        if (s.kg != null) m = m or 0x10
        if (s.reps != null) m = m or 0x20
        if (s.seg != null) m = m or 0x40
        if (s.km != null) m = m or 0x80
        if (s.min != null) m = m or 0x100
        if (s.rpe != null) m = m or 0x200
        if (s.nota != null) m = m or 0x400
        lugar(2)
        bb.putShort(n, m.toShort())
        n += 2
        s.kg?.let { real(it) }
        s.reps?.let { real(it) }
        s.seg?.let { real(it) }
        s.km?.let { real(it) }
        s.min?.let { real(it) }
        s.rpe?.let { real(it) }
        s.nota?.let { texto(it) }
    }

    fun series(l: List<Serie>) = lista(l) { serie(it) }

    fun alvo(a: Alvo) { texto(a.reps); realOu(a.kg) }

    fun exTreino(e: ExTreino) {
        texto(e.exId); texto(e.nota); textoOu(e.ss); intOu(e.descanso); talvez(e.alvo) { alvo(it) }; realOu(e.sugKg)
        talvez(e.semSug) { sim(it) }; talvez(e.semAq) { sim(it) }; series(e.series)
    }

    /** [so]: só o exercício nesta posição (as regras de um exercício não olham para os outros). */
    fun treino(t: Treino, so: Int = -1) {
        texto(t.id); texto(t.nome); textoOu(t.rotinaId); longo(t.inicio); longoOu(t.fim); texto(t.notas); intOu(t.prs); textoOu(t.importado)
        if (so < 0) lista(t.exercicios) { exTreino(it) } else { int(1); exTreino(t.exercicios[so]) }
    }

    fun treinos(l: Collection<Treino>) = lista(l) { treino(it) }

    fun exRotina(e: ExRotina) {
        texto(e.exId); int(e.series); texto(e.reps); realOu(e.kg); int(e.descanso); textoOu(e.ss)
    }

    fun rotina(r: Rotina) { texto(r.id); texto(r.nome); texto(r.notas); int(r.ordem); lista(r.exercicios) { exRotina(it) } }

    fun medida(m: Medida) {
        texto(m.id); longo(m.data); texto(m.notas)
        realOu(m.peso); realOu(m.gordura); realOu(m.cintura); realOu(m.peito); realOu(m.anca); realOu(m.braco); realOu(m.coxa); realOu(m.gemeo)
    }

    fun medidas(l: List<Medida>) = lista(l) { medida(it) }

    fun definicoes(d: Definicoes) {
        texto(d.cor); texto(d.tema); int(d.descanso); real(d.incKg); sim(d.sugestoes); sim(d.som); sim(d.vibrar); sim(d.ecra); sim(d.notif)
    }

    fun notas(m: Map<String, String>) = lista(m.entries) { texto(it.key); texto(it.value) }
}

internal class Leitor(private val b: ByteArray) {
    private val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)

    /** Identificadores novos pedidos pelo Rust (ver [comIds]). */
    private var ids: Array<String>? = null

    fun byte(): Int = bb.get().toInt()
    fun sim(): Boolean = bb.get().toInt() != 0
    fun int(): Int = bb.getInt()
    fun longo(): Long = bb.getLong()
    fun real(): Double = bb.getDouble()
    fun real32(): Float = bb.getFloat()

    fun texto(): String {
        val k = int()
        if (k == 0) return ""
        val p = bb.position()
        bb.position(p + k)
        val ids = ids
        if (ids != null && b[p].toInt() == 1) return ids[String(b, p + 1, k - 1, Charsets.US_ASCII).toInt()]
        return String(b, p, k, Charsets.UTF_8)
    }

    /**
     * Resultado com identificadores novos: o Rust diz quantos usou e deixa o lugar deles marcado; aqui pede-se cada um a
     * [novo], pela mesma ordem.
     */
    inline fun <T> comIds(novo: () -> String, ler: Leitor.() -> T): T {
        porIds(Array(int()) { novo() })
        return ler()
    }

    fun porIds(v: Array<String>) { ids = v }

    inline fun <T> talvez(f: () -> T): T? = if (sim()) f() else null

    inline fun <T> lista(f: () -> T): List<T> {
        val k = int()
        val l = ArrayList<T>(k)
        for (i in 0 until k) l += f()
        return l
    }

    fun textoOu(): String? = talvez { texto() }
    fun realOu(): Double? = talvez { real() }
    fun intOu(): Int? = talvez { int() }
    fun longoOu(): Long? = talvez { longo() }
    fun textos(): List<String> = lista { texto() }
    fun ints(): IntArray = IntArray(int()) { int() }
    fun reais32(): FloatArray = FloatArray(int()) { real32() }

    // ---------- modelos ----------

    fun tipo(): TipoEx = TIPOS_EX[byte()]

    fun exercicio(base: Boolean = false) =
        Exercicio(texto(), texto(), texto(), texto(), tipo(), real(), sim(), base)

    fun serie(): Serie {
        val m = bb.getShort().toInt()
        return Serie(
            tipo = TIPOS_SERIE[m and 3],
            feito = when (m shr 2 and 3) { 0 -> null; 1 -> false; else -> true },
            kg = if (m and 0x10 != 0) real() else null,
            reps = if (m and 0x20 != 0) real() else null,
            seg = if (m and 0x40 != 0) real() else null,
            km = if (m and 0x80 != 0) real() else null,
            min = if (m and 0x100 != 0) real() else null,
            rpe = if (m and 0x200 != 0) real() else null,
            nota = if (m and 0x400 != 0) texto() else null,
        )
    }

    fun series(): List<Serie> = lista { serie() }

    fun exTreino() = ExTreino(
        texto(), texto(), textoOu(), intOu(), talvez { Alvo(texto(), realOu()) }, realOu(), talvez { sim() }, talvez { sim() }, series(),
    )

    private inline fun treinoCom(exs: () -> List<ExTreino>) =
        Treino(texto(), texto(), textoOu(), longo(), longoOu(), texto(), intOu(), textoOu(), exs())

    fun treino(): Treino = treinoCom { lista { exTreino() } }

    /** Treino mudado a partir de [base]: os exercícios que ficaram iguais são os mesmos objetos. */
    fun treino(base: Treino): Treino {
        val t = treinoCom {
            int() // a lista do cabeçalho vem sempre vazia
            lista { int().let { k -> if (k >= 0) base.exercicios[k] else exTreino() } }
        }
        return if (t == base) base else t
    }

    fun exRotina() = ExRotina(texto(), int(), texto(), realOu(), int(), textoOu())

    fun rotina() = Rotina(texto(), texto(), texto(), int(), lista { exRotina() })

    fun medida() = Medida(
        texto(), longo(), texto(), realOu(), realOu(), realOu(), realOu(), realOu(), realOu(), realOu(), realOu(),
    )

    fun definicoes() = Definicoes(texto(), texto(), int(), real(), sim(), sim(), sim(), sim(), sim())

    fun notas(): Map<String, String> {
        val k = int()
        val m = LinkedHashMap<String, String>(k * 2)
        for (i in 0 until k) m[texto()] = texto()
        return m
    }

    fun pacote() = Pacote(
        rotinas = lista { rotina() }, treinos = lista { treino() }, exercicios = lista { exercicio() }, medidas = lista { medida() },
        def = talvez { definicoes() }, notasEx = notas(),
    )
}
