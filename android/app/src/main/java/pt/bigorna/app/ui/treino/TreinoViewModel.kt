package pt.bigorna.app.ui.treino

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.Derivados
import pt.bigorna.app.ui.comp.Moldura
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.core.biblioteca.TiposEx
import pt.bigorna.core.dados.Sessao
import pt.bigorna.core.modelo.CampoSerie
import pt.bigorna.core.modelo.ExTreino
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.modelo.TipoSerie
import pt.bigorna.core.modelo.Treino
import pt.bigorna.core.regras.ContagemTerminar
import pt.bigorna.core.regras.DicaAquecimento
import pt.bigorna.core.regras.DicaSugestao
import pt.bigorna.core.regras.EscolhaTerminar
import pt.bigorna.core.regras.LinhaSerie
import pt.bigorna.core.regras.ModeloTreino
import pt.bigorna.core.regras.ResultadoMarcar
import pt.bigorna.core.regras.ResumoTerminar
import pt.bigorna.core.regras.ResumoVivo
import pt.bigorna.core.regras.Rotinas
import pt.bigorna.core.regras.Supersets
import pt.bigorna.core.regras.TreinoEmCurso
import pt.bigorna.core.util.Num
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

// ------------------------------------------------------------------------------------------------------------
// Modelos de UI (imutáveis, calculados fora da thread principal)
// ------------------------------------------------------------------------------------------------------------

/**
 * Cabeçalho de um exercício do treino (tudo o que o cartão mostra antes da tabela de séries).
 *
 * @property moldura contorno da caixa: superset (e vizinhos dele) e se é o exercício em que a pessoa vai.
 * @property feitas séries feitas, de [total]; [completo] = todas (nunca numa edição).
 */
@Immutable
data class UiEx(
    val i: Int,
    val exId: String,
    val nome: String,
    val tipo: TipoEx,
    val moldura: Moldura,
    val feitas: Int,
    val total: Int,
    val completo: Boolean,
    val temSeguinte: Boolean,
    val meta: String,
    val descanso: Int,
    val notaFixa: String?,
    val dicaSug: DicaSugestao?,
    val dicaAq: DicaAquecimento?,
    val colunas: List<CampoSerie>,
    val cabecalhos: List<String>,
)

/** Uma linha da tabela de séries (a [linha] vem de `TreinoEmCurso.linhas`). */
@Immutable
data class UiLinha(
    val i: Int,
    val j: Int,
    val moldura: Moldura,
    val ultima: Boolean,
    val tipo: TipoEx,
    val colunas: List<CampoSerie>,
    val cabecalhos: List<String>,
    val linha: LinhaSerie,
) {
    val feita: Boolean get() = linha.serie.feito == true
}

/** Elementos da lista do treino (cada um é um item da `LazyColumn`, com chave estável). */
@Immutable
sealed interface ItemTreino {
    val chave: String

    data class Cabeca(val ex: UiEx) : ItemTreino {
        override val chave: String get() = "ex-${ex.i}"
    }

    data class Linha(val l: UiLinha) : ItemTreino {
        override val chave: String get() = "s-${l.i}-${l.j}"
    }

    data class Pe(val i: Int, val moldura: Moldura) : ItemTreino {
        override val chave: String get() = "pe-$i"
    }
}

/** Estado desenhável do treino (em curso ou em edição). */
@Immutable
data class UiTreino(
    val treino: Treino,
    val edicao: Boolean,
    val resumo: ResumoVivo,
    val itens: List<ItemTreino>,
)

/** Diálogo "Terminar treino" preparado (ver [TreinoViewModel.prepararTerminar]). */
@Immutable
data class TerminarUi(val resumo: ResumoTerminar, val escolha: EscolhaTerminar?, val agora: Long)

// ------------------------------------------------------------------------------------------------------------
// ViewModel
// ------------------------------------------------------------------------------------------------------------

/**
 * Estado de UI do ecrã Treino: treino em curso (espelho local de `vm.ativo`) ou edição de um treino passado.
 *
 * Todas as alterações passam pelas funções de [TreinoEmCurso] (core) e, no treino em curso, são gravadas logo com
 * `vm.gravarAtivo`. A edição de um treino passado só é gravada em "Guardar".
 *
 * As linhas da tabela ([ui]) são calculadas fora da thread principal e memorizadas por exercício. O texto dos
 * campos é lido de forma síncrona ([textoCampo], [atual]) para a escrita nunca "saltar".
 *
 * Uma instância por [AppViewModel] ([de]); vive no escopo do AppViewModel (sobrevive a rotações).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Stable
class TreinoViewModel private constructor(val vm: AppViewModel) {

    private val escopo = vm.viewModelScope

    /** Treino em curso (espelho local, atualizado já a cada alteração). */
    private var ativoLocal by mutableStateOf(vm.ativo.value)

    /** Treino passado em edição (cópia) ou null. */
    var edicao by mutableStateOf<Treino?>(null)
        private set

    /** O treino mostrado: o da edição, se houver, senão o em curso. Estado Compose (leitura observável). */
    val atual: Treino? get() = edicao ?: ativoLocal

    /** true enquanto se edita um treino passado. */
    val emEdicao: Boolean get() = edicao != null

    /** Textos escritos nos campos (chave [chaveCampo]); só valem enquanto `Num.ler(texto)` = valor guardado. */
    private val textos = mutableStateMapOf<String, String>()

    /** Últimos valores gravados no ativo (para ignorar o "eco" do repositório). */
    private val escritos = ArrayDeque<Treino?>()

    private val _rolar = MutableSharedFlow<Int>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Pedidos de scroll para o exercício `i` (primeira série por fazer, centrada). */
    val rolar: SharedFlow<Int> = _rolar.asSharedFlow()

    private val regras: TreinoEmCurso get() = vm.derivados.value.treino

    // Memória por exercício: chave → itens já calculados.
    private val memo = ConcurrentHashMap<Int, Pair<ChaveEx, List<ItemTreino>>>()
    private var memoAnalise: Any? = null

    /** Estado desenhável (null enquanto não há treino ou ainda se está a calcular o primeiro). */
    val ui: StateFlow<UiTreino?> =
        combine(snapshotFlow { atual to emEdicao }, vm.derivados) { (t, ed), d -> Triple(t, ed, d) }
            .distinctUntilChanged { a, b -> a.first === b.first && a.second == b.second && a.third === b.third }
            .mapLatest { (t, ed, d) -> if (t == null) null else construir(t, ed, d) }
            .flowOn(Dispatchers.Default)
            .stateIn(escopo, SharingStarted.Eagerly, null)

    init {
        // Alterações vindas de fora (outro dispositivo, terminar/descartar noutro sítio).
        // Um eco consome a escrita correspondente e as anteriores (o repositório já passou por elas); um valor que
        // não é eco vem de fora e esquece todas. Assim um "null" antigo (descartar/terminar de há pouco) não
        // esconde o fim do treino feito noutro dispositivo.
        escopo.launch {
            vm.ativo.collect { t ->
                val eco = synchronized(escritos) {
                    val k = escritos.indexOfLast { it == t }
                    if (k >= 0) repeat(k + 1) { escritos.removeFirst() } else escritos.clear()
                    k >= 0
                }
                if (!eco && t != ativoLocal) ativoLocal = t
            }
        }
        // Sair da conta / sessão expirada: a edição de um treino passado não passa para a conta seguinte.
        escopo.launch {
            vm.sessao.collect { s ->
                if (s !is Sessao.Ativa && edicao != null) terminarEdicao()
            }
        }
        // Sair do ecrã do treino (ir a um exercício e voltar não conta) descarta a edição.
        escopo.launch {
            snapshotFlow { Rota.Treino in vm.nav.pilha }.collect { aberto ->
                if (!aberto && edicao != null) terminarEdicao()
            }
        }
    }

    // --------------------------------------------------------------------------------------------------------
    // Cálculo da UI
    // --------------------------------------------------------------------------------------------------------

    private data class ChaveEx(
        val e: ExTreino,
        val n: Int,
        val rec: Int?,
        val ligAnt: Boolean,
        val ligSeg: Boolean,
        val temSeg: Boolean,
        val letra: Char?,
        val atual: Boolean,
        val notaFixa: String?,
        val edicao: Boolean,
        val idTreino: String,
        val inicio: Long,
    )

    private fun construir(t: Treino, edicao: Boolean, d: Derivados): UiTreino {
        if (memoAnalise !== d.treino) {
            memo.clear()
            memoAnalise = d.treino
        }
        val r = d.treino
        val lista = t.exercicios
        val recordes = d.analise.recordes(t)
        val letras = Supersets.letras(lista)
        val exAtual = if (edicao) -1 else Supersets.exAtual(lista)
        val itens = ArrayList<ItemTreino>(lista.sumOf { it.series.size + 2 })
        for (i in lista.indices) {
            val e = lista[i]
            val ligSeg = Supersets.ligadoAoSeguinte(lista, i)
            val ligAnt = i > 0 && Supersets.ligadoAoSeguinte(lista, i - 1)
            val letra = e.ss?.takeIf { it.isNotEmpty() }?.let { letras[it] }
            val chave = ChaveEx(
                e, i + 1, recordes[i], ligAnt, ligSeg, i < lista.lastIndex, letra, i == exAtual,
                d.estado.notasEx[e.exId]?.takeIf { it.isNotBlank() }, edicao, t.id, t.inicio,
            )
            val antes = memo[i]
            if (antes != null && antes.first == chave) {
                itens += antes.second
                continue
            }
            val novos = itensEx(r, t, i, chave, recordes)
            memo[i] = chave to novos
            itens += novos
        }
        // Esquecer exercícios que já não existem.
        memo.keys.filter { it >= lista.size }.forEach { memo.remove(it) }
        return UiTreino(t, edicao, d.analise.resumoVivo(t), itens)
    }

    private fun itensEx(r: TreinoEmCurso, t: Treino, i: Int, k: ChaveEx, recordes: Map<Int, Int>): List<ItemTreino> {
        val e = t.exercicios[i]
        val x = r.analise.ex(e.exId)
        val cols = TiposEx.colunas(x.tipo)
        val cabs = cols.map { TiposEx.cabecalho(x.tipo, it) }
        val moldura = Moldura(k.letra?.let { it - 'A' }, k.ligAnt, k.ligSeg, k.atual)
        val feitas = e.series.count { it.feito == true }
        val ex = UiEx(
            i = i,
            exId = e.exId,
            nome = x.nome,
            tipo = x.tipo,
            moldura = moldura,
            feitas = feitas,
            total = e.series.size,
            completo = !k.edicao && feitas > 0 && feitas == e.series.size,
            temSeguinte = k.temSeg,
            meta = r.metaExercicio(t, i),
            descanso = e.descanso ?: 0,
            notaFixa = k.notaFixa,
            dicaSug = if (k.edicao) null else r.dicaSugestao(t, i, false),
            dicaAq = if (k.edicao) null else r.dicaAquecimento(t, i, false),
            colunas = cols,
            cabecalhos = cabs,
        )
        val linhas = r.linhas(t, i, recordes, k.edicao)
        val out = ArrayList<ItemTreino>(linhas.size + 2)
        out += ItemTreino.Cabeca(ex)
        linhas.forEachIndexed { j, l -> out += ItemTreino.Linha(UiLinha(i, j, moldura, j == linhas.lastIndex, x.tipo, cols, cabs, l)) }
        out += ItemTreino.Pe(i, moldura)
        return out
    }

    // --------------------------------------------------------------------------------------------------------
    // Escrita
    // --------------------------------------------------------------------------------------------------------

    private fun aplicar(novo: Treino?) {
        if (edicao != null) {
            if (novo != null) edicao = novo
            return
        }
        ativoLocal = novo
        synchronized(escritos) {
            escritos.addLast(novo)
            while (escritos.size > 40) escritos.removeFirst()
        }
        vm.gravarAtivo(novo)
    }

    private inline fun mudar(f: (TreinoEmCurso, Treino) -> Treino) {
        val t = atual ?: return
        val novo = f(regras, t)
        if (novo !== t) aplicar(novo)
    }

    // --------------------------------------------------------------------------------------------------------
    // Texto dos campos
    // --------------------------------------------------------------------------------------------------------

    private fun chaveCampo(i: Int, j: Int, c: CampoSerie) = "$i|$j|${c.chave}"

    /** Texto a mostrar no campo [c] da série [j] do exercício [i] (o que foi escrito, ou o valor formatado). */
    fun textoCampo(i: Int, j: Int, c: CampoSerie): String {
        val v = atual?.exercicios?.getOrNull(i)?.series?.getOrNull(j)?.valor(c)
        val escrito = textos[chaveCampo(i, j, c)]
        if (escrito != null && Num.ler(escrito) == v) return escrito
        return if (v == null) "" else Num.fmtN(v)
    }

    /** Escreveu num campo numérico. */
    fun definirValor(i: Int, j: Int, c: CampoSerie, texto: String) {
        textos[chaveCampo(i, j, c)] = texto
        mudar { r, t -> r.definirValor(t, i, j, c, texto) }
    }

    fun mudarNome(nome: String) = mudar { r, t -> r.mudarNome(t, nome) }

    fun mudarNotaEx(i: Int, nota: String) = mudar { r, t -> r.mudarNotaEx(t, i, nota) }

    // --------------------------------------------------------------------------------------------------------
    // Séries
    // --------------------------------------------------------------------------------------------------------

    /** Toque no ✓. Devolve os segundos de descanso que o ecrã deve iniciar (ou null). */
    fun alternarFeito(i: Int, j: Int): ResultadoMarcar? {
        val t = atual ?: return null
        val ed = emEdicao
        val r = regras.alternarFeito(t, i, j, ed)
        if (r.treino !== t) aplicar(r.treino)
        r.erro?.let { vm.aviso(it) }
        if (!ed) {
            r.recorde?.let { vm.mostrarRecorde(it) }
            r.irPara?.let { _rolar.tryEmit(it) }
        }
        return r
    }

    /** Começa o descanso de [seg] s com a próxima série na notificação. */
    fun iniciarDescanso(seg: Int) {
        vm.iniciarDescanso(seg, proximaSerie())
    }

    /** Atualiza o "A seguir" do descanso em curso (se houver). */
    fun atualizarProxima() {
        if (vm.descanso.value != null) vm.mudarProximaDescanso(proximaSerie())
    }

    private fun proximaSerie(): String? = regras.proximaSerie(ativoLocal).ifEmpty { null }

    fun usarAnterior(i: Int, j: Int) = mudar { r, t -> r.usarAnterior(t, i, j, emEdicao) }
    fun novaSerie(i: Int) = mudar { r, t -> r.novaSerie(t, i) }
    fun mudarTipoSerie(i: Int, j: Int, tipo: TipoSerie) = mudar { r, t -> r.mudarTipoSerie(t, i, j, tipo) }
    fun mudarRpe(i: Int, j: Int, rpe: Double?) = mudar { r, t -> r.mudarRpe(t, i, j, rpe) }
    fun mudarNotaSerie(i: Int, j: Int, nota: String?) = mudar { r, t -> r.mudarNotaSerie(t, i, j, nota) }
    fun removerSerie(i: Int, j: Int) = mudar { r, t -> r.removerSerie(t, i, j) }

    // --------------------------------------------------------------------------------------------------------
    // Dicas
    // --------------------------------------------------------------------------------------------------------

    fun aplicarSugestao(i: Int, kg: Double) = mudar { r, t -> r.aplicarSugestao(t, i, kg) }
    fun dispensarSugestao(i: Int) = mudar { r, t -> r.dispensarSugestao(t, i) }
    fun adicionarAquecimento(i: Int) = mudar { r, t -> r.adicionarAquecimento(t, i, emEdicao) }
    fun dispensarAquecimento(i: Int) = mudar { r, t -> r.dispensarAquecimento(t, i) }

    // --------------------------------------------------------------------------------------------------------
    // Exercícios
    // --------------------------------------------------------------------------------------------------------

    fun adicionarExercicios(ids: List<String>) {
        if (ids.isNotEmpty()) mudar { r, t -> r.adicionarExercicios(t, ids) }
    }

    fun moverExercicio(i: Int, d: Int) = mudar { r, t -> r.moverExercicio(t, i, d) }
    fun removerExercicio(i: Int) = mudar { r, t -> r.removerExercicio(t, i) }
    fun trocarExercicio(i: Int, id: String) = mudar { r, t -> r.trocarExercicio(t, i, id) }
    fun mudarDescanso(i: Int, seg: Int) = mudar { r, t -> r.mudarDescanso(t, i, seg) }
    fun alternarSuperset(i: Int) = mudar { r, t -> r.alternarSuperset(t, i) }
    fun tirarSuperset(i: Int) = mudar { r, t -> r.tirarSuperset(t, i) }

    // --------------------------------------------------------------------------------------------------------
    // Começar / descartar / terminar
    // --------------------------------------------------------------------------------------------------------

    /** Começa um treino novo (substitui o atual sem perguntar: a confirmação é do ecrã). */
    fun comecar(modelo: ModeloTreino?) {
        // Começar a partir de outro ecrã a meio da edição de um treino passado: a edição é descartada (senão o
        // treino novo iria substituir a cópia em edição em vez de ficar em curso).
        if (edicao != null) terminarEdicao()
        val novo = regras.comecar(modelo, System.currentTimeMillis())
        if (ativoLocal != null) vm.saltarDescanso()
        textos.clear()
        memo.clear()
        aplicar(novo)
    }

    /** Descarta o treino em curso (e pára o descanso). */
    fun descartar() {
        ativoLocal = null
        synchronized(escritos) { escritos.addLast(null) }
        textos.clear()
        vm.descartarAtivo()
    }

    /** Contagens para "Terminar". */
    fun contagem(): ContagemTerminar? = ativoLocal?.let { regras.contagem(it) }

    /** Prepara o diálogo "Terminar treino". */
    fun prepararTerminar(escolha: EscolhaTerminar?): TerminarUi? {
        val t = ativoLocal ?: return null
        val agora = System.currentTimeMillis()
        val rotinas = vm.derivados.value.estado.rotinas
        return TerminarUi(regras.prepararTerminar(t, escolha, agora, rotinas), escolha, agora)
    }

    /** "Guardar treino": grava, atualiza a rotina se pedido, avisa e abre o detalhe do treino. */
    fun guardarTreino(p: TerminarUi, guardarPreenchidas: Boolean, notas: String, atualizarRotina: Boolean) {
        val t = ativoLocal ?: return
        val final = regras.finalizar(t, p.escolha, guardarPreenchidas, notas, p.agora)
        val rotina = p.resumo.rotina?.takeIf { atualizarRotina }?.let { Rotinas.atualizada(it, final) }
        ativoLocal = null
        synchronized(escritos) { escritos.addLast(null) }
        textos.clear()
        vm.terminarAtivo(final, rotina)
        vm.aviso(TreinoEmCurso.avisoGuardado(final.prs))
        // O detalhe fica no lugar do treino: voltar não pode dar num ecrã sem treino.
        vm.nav.abrir(Rota.Treino)
        vm.nav.substituir(Rota.TreinoDetalhe(final.id))
    }

    // --------------------------------------------------------------------------------------------------------
    // Edição de treino passado
    // --------------------------------------------------------------------------------------------------------

    /** Entra na edição do treino [id] (ignora se não existir). */
    fun editar(id: String): Boolean {
        val t = vm.derivados.value.estado.treinos.firstOrNull { it.id == id } ?: return false
        textos.clear()
        memo.clear()
        edicao = TreinoEmCurso.prepararEdicao(t)
        vm.definirEdicaoPassada(true)
        return true
    }

    fun mudarInicio(inicio: Long) {
        val t = edicao ?: return
        edicao = TreinoEmCurso.mudarInicio(t, inicio)
    }

    fun mudarDuracao(texto: String) {
        val t = edicao ?: return
        edicao = TreinoEmCurso.mudarDuracao(t, texto)
    }

    /** "Guardar" da edição. Devolve true se gravou. */
    fun guardarEdicao(): Boolean {
        val t = edicao ?: return false
        val f = regras.guardarEdicao(t)
        if (f == null) {
            vm.aviso(TreinoEmCurso.SEM_SERIES)
            return false
        }
        vm.gravarTreino(f)
        vm.aviso(TreinoEmCurso.EDICAO_GUARDADA)
        terminarEdicao()
        voltarAoDetalhe(f.id)
        return true
    }

    /** "Cancelar" da edição. */
    fun cancelarEdicao() {
        val id = edicao?.id
        terminarEdicao()
        if (id != null) voltarAoDetalhe(id)
    }

    private fun terminarEdicao() {
        edicao = null
        textos.clear()
        memo.clear()
        vm.definirEdicaoPassada(false)
    }

    /** Sai da edição para o detalhe do treino: o que já estava por baixo ou, se não houver, um novo. */
    private fun voltarAoDetalhe(id: String) {
        val detalhe = Rota.TreinoDetalhe(id)
        while (vm.nav.atual != Rota.Treino && vm.nav.voltar()) Unit
        if (vm.nav.pilha.getOrNull(vm.nav.pilha.size - 2) == detalhe) vm.nav.voltar() else vm.nav.substituir(detalhe)
    }

    companion object {
        private val instancias = WeakHashMap<AppViewModel, TreinoViewModel>()

        /** A instância associada a [vm] (criada na primeira chamada, na thread principal). */
        fun de(vm: AppViewModel): TreinoViewModel = synchronized(instancias) {
            instancias.getOrPut(vm) { TreinoViewModel(vm) }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------
// Entradas públicas para outros ecrãs
// ------------------------------------------------------------------------------------------------------------

/**
 * Abre o ecrã do treino em modo de edição do treino passado [treinoId] (botão "Editar" do detalhe).
 * "Guardar"/"Cancelar" voltam ao detalhe desse treino; sair do ecrã descarta a edição.
 */
fun editarTreinoPassado(vm: AppViewModel, treinoId: String) {
    if (TreinoViewModel.de(vm).editar(treinoId)) vm.nav.abrir(Rota.Treino)
}
