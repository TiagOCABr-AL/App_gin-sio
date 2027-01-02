package pt.bigorna.core.estatisticas

import java.time.LocalDate
import java.time.ZoneId
import pt.bigorna.core.modelo.Medida
import pt.bigorna.core.nativo.Nativo
import pt.bigorna.core.nativo.Op
import pt.bigorna.core.util.Num

/** Campo de medida corporal (`CAMPOS_MED` da web): chave JSON, rótulo e unidade. */
enum class CampoMed(val chave: String, val rotulo: String, val unidade: String) {
    PESO("peso", "Peso", "kg"),
    GORDURA("gordura", "Gordura", "%"),
    CINTURA("cintura", "Cintura", "cm"),
    PEITO("peito", "Peito", "cm"),
    ANCA("anca", "Anca", "cm"),
    BRACO("braco", "Braço", "cm"),
    COXA("coxa", "Coxa", "cm"),
    GEMEO("gemeo", "Gémeo", "cm");

    /** Rótulo do campo no formulário: `"Peso (kg)"`. */
    val rotuloForm: String get() = "$rotulo ($unidade)"

    fun valor(m: Medida): Double? = when (this) {
        PESO -> m.peso
        GORDURA -> m.gordura
        CINTURA -> m.cintura
        PEITO -> m.peito
        ANCA -> m.anca
        BRACO -> m.braco
        COXA -> m.coxa
        GEMEO -> m.gemeo
    }

    fun com(m: Medida, v: Double?): Medida = when (this) {
        PESO -> m.copy(peso = v)
        GORDURA -> m.copy(gordura = v)
        CINTURA -> m.copy(cintura = v)
        PEITO -> m.copy(peito = v)
        ANCA -> m.copy(anca = v)
        BRACO -> m.copy(braco = v)
        COXA -> m.copy(coxa = v)
        GEMEO -> m.copy(gemeo = v)
    }

    companion object {
        fun de(chave: String?): CampoMed? = entries.firstOrNull { it.chave == chave }
    }
}

/** Mosaico do topo do ecrã Medidas: `{valor}` grande + ` {unidade}` pequeno; [rotulo] = `Campo` + ` · {variação}`. */
data class MosaicoMedida(val campo: CampoMed, val valor: String, val unidade: String, val rotulo: String)

/** Cartão "Medidas" do Progresso: [titulo] a negrito e [meta] por baixo. */
data class CartaoMedidas(val titulo: String, val meta: String, val peso: Medida?)

/**
 * Cálculos do ecrã Medidas (spec §7). Todas as funções recebem as medidas por data ASCENDENTE (como em `Estado.medidas`).
 */
object Medidas {
    /** Os 8 campos, por esta ordem. */
    val CAMPOS_MED: List<CampoMed> = CampoMed.entries

    /** Campos que aparecem em pelo menos um registo, pela ordem de [CAMPOS_MED]. */
    fun usados(medidas: List<Medida>): List<CampoMed> = ultimos(medidas).keys.toList()

    /** Último valor registado de cada campo (campos nunca registados ficam de fora). */
    fun ultimos(medidas: List<Medida>): Map<CampoMed, Double> =
        Nativo.op(Op.MEDIDAS_ULTIMOS, { medidas(medidas) }) { lista { CAMPOS_MED[int()] to real() } }.toMap()

    /**
     * Variação entre os dois últimos registos com o campo: `"+0,5 desde {fDataAno(penúltimo)}"`, `"−0,5 desde …"` (U+2212),
     * `"igual ao registo anterior"`; "" se houver menos de 2 registos com o campo.
     */
    fun variacao(medidas: List<Medida>, campo: CampoMed, zona: ZoneId = ZoneId.systemDefault()): String =
        Nativo.op(Op.MEDIDAS_VARIACAO, { medidas(medidas); int(campo.ordinal); zona(zona) }) { texto() }

    /** Mosaicos dos campos usados: valor `fmtN(último, 1)`, rótulo com a variação quando existe. */
    fun mosaicos(medidas: List<Medida>, zona: ZoneId = ZoneId.systemDefault()): List<MosaicoMedida> =
        Nativo.op(Op.MEDIDAS_MOSAICOS, { medidas(medidas); zona(zona) }) {
            lista { CAMPOS_MED[int()].let { MosaicoMedida(it, texto(), it.unidade, texto()) } }
        }

    /**
     * Métrica do gráfico: mantém [atual] se for um campo usado; senão o primeiro usado; sem nenhum usado, `PESO`
     * (o separador por defeito da web é `peso`).
     */
    fun metrica(atual: CampoMed?, usados: List<CampoMed>): CampoMed =
        if (atual != null && atual in usados) atual else usados.firstOrNull() ?: CampoMed.PESO

    /** Pontos do gráfico de um campo (registos com esse campo, por data). O gráfico só aparece com ≥ 2 pontos. */
    fun serie(medidas: List<Medida>, campo: CampoMed): List<Ponto> =
        medidas.mapNotNull { m -> campo.valor(m)?.let { Ponto(m.data, it) } }

    /** Texto de um registo na lista: `"Peso 72,4 kg · Cintura 80 cm"` + `" · {notas}"`. */
    fun textoRegisto(m: Medida): String = Nativo.op(Op.MEDIDAS_TEXTO, { medida(m) }) { texto() }

    /** Valor de um campo para o formulário (edição ou placeholder do último valor): `fmtN(v)` com 2 casas; "" se null. */
    fun textoCampo(v: Double?): String = Num.fmtN(v)

    /** Último registo com peso (não nulo e diferente de 0), ou null. */
    fun pesoAtual(medidas: List<Medida>): Medida? = medidas.lastOrNull { (it.peso ?: 0.0) != 0.0 }

    /** Cartão de atalho para as medidas no ecrã Progresso. */
    fun cartao(medidas: List<Medida>, zona: ZoneId = ZoneId.systemDefault()): CartaoMedidas =
        Nativo.op(Op.MEDIDAS_CARTAO, { medidas(medidas); zona(zona) }) { CartaoMedidas(texto(), texto(), talvez { medidas[int()] }) }

    /**
     * Constrói o registo a gravar a partir do formulário (`medGuardar` da web). Devolve null se nenhum campo tiver
     * número (a UI mostra "Preenche pelo menos uma medida").
     * @param id id do registo em edição, ou null para um novo (gera-se com [novoId]).
     * @param data dia escolhido (o registo fica às 12:00 locais); null ou inválido → [agora].
     * @param textos texto de cada campo, como escrito (vírgula ou ponto).
     */
    fun criar(
        id: String?,
        data: LocalDate?,
        notas: String,
        textos: Map<CampoMed, String?>,
        agora: Long,
        novoId: () -> String,
        zona: ZoneId = ZoneId.systemDefault(),
    ): Medida? = Nativo.op(
        Op.MEDIDAS_CRIAR,
        {
            texto(id ?: novoId()); longoOu(data?.toEpochDay()); texto(notas); lista(CAMPOS_MED) { textoOu(textos[it]) }
            longo(agora); zona(zona)
        },
    ) { talvez { medida() } }

    /** Junta (ou substitui pelo id) um registo à lista e volta a ordenar por data ascendente. */
    fun juntar(medidas: List<Medida>, m: Medida): List<Medida> =
        (medidas.filter { it.id != m.id } + m).sortedBy { it.data }
}
