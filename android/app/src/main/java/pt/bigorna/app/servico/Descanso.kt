package pt.bigorna.app.servico

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pt.bigorna.core.modelo.Definicoes
import kotlin.math.max

/**
 * Descanso em curso.
 * @property fim instante do fim (ms, relógio de parede, `System.currentTimeMillis()`).
 * @property total duração total em segundos (para a barra de progresso: `falta / total`).
 * @property proxima texto "A seguir" (ex.: "Supino, série 2"), ou null.
 */
data class EstadoDescanso(val fim: Long, val total: Int, val proxima: String?)

/**
 * Temporizador de descanso entre séries (spec 02 §5.12).
 *
 * - [iniciar] substitui qualquer descanso em curso (0 s ou menos não inicia nada).
 * - [ajustar]: ±15 s → `fim += Δ`, `total = max(total + Δ, 1)`; se o fim passar para o passado, termina.
 * - [saltar]: pára, esconde e fecha a notificação, sem som.
 * - Fim com a app **visível**: 3 bips (se `som`) + vibração [300,150,300] (se `vibrar`) e emite [terminou]
 *   (a UI mostra o aviso "Descanso terminado").
 * - Fim com a app **em segundo plano**: notificação "Descanso terminado" (se `notif` e houver permissão), com som
 *   e vibração conforme as definições; sem notificação possível, toca/vibra na mesma.
 * - Notificação contínua com contagem só enquanto a app está em segundo plano (e `notif` ligado); fecha-se ao
 *   voltar à app. Ver [DescansoServico] para a escolha alarme + notificação em vez de foreground service.
 * - O descanso é guardado em SharedPreferences: sobrevive à morte do processo (o alarme e as ações da
 *   notificação recriam a app e encontram o estado).
 *
 * Usar só na thread principal (a UI e o [DescansoRecetor] já correm lá).
 *
 * @param definicoes definições atuais, ou null se ainda não carregadas (usa as últimas guardadas).
 * @param escopo escopo da aplicação (Dispatchers.Main).
 */
class Descanso(
    contexto: Context,
    private val avisos: Avisos,
    private val definicoes: () -> Definicoes?,
    private val escopo: CoroutineScope,
) {
    private val app = contexto.applicationContext
    private val servico = DescansoServico(app)
    private val prefs = app.getSharedPreferences("descanso", Context.MODE_PRIVATE)

    private val _estado = MutableStateFlow<EstadoDescanso?>(null)
    /** Descanso em curso, ou null. */
    val estado: StateFlow<EstadoDescanso?> = _estado.asStateFlow()

    private val _terminou = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Emite quando um descanso termina com a app visível (mostrar o aviso "Descanso terminado"). */
    val terminou: SharedFlow<Unit> = _terminou.asSharedFlow()

    private var visivel = false
    private var relogio: Job? = null

    init {
        repor()
    }

    // =====================================================================================================
    // API pública
    // =====================================================================================================

    /** Começa um descanso de [seg] segundos (substitui o atual). [proxima] = texto "A seguir". */
    fun iniciar(seg: Int, proxima: String?) {
        if (seg <= 0) return
        lembrarDefinicoes()
        servico.esconderFim()
        mudar(EstadoDescanso(fim = agora() + seg * 1000L, total = seg, proxima = proxima?.takeIf { it.isNotBlank() }))
    }

    /** Soma [deltaSeg] segundos (pode ser negativo) ao fim e ao total. */
    fun ajustar(deltaSeg: Int) {
        val e = _estado.value ?: return
        val novo = e.copy(fim = e.fim + deltaSeg * 1000L, total = max(e.total + deltaSeg, 1))
        if (novo.fim <= agora()) {
            _estado.value = novo
            terminar()
        } else {
            mudar(novo)
        }
    }

    /** Muda o texto "A seguir" do descanso em curso (ex.: o utilizador marcou outra série). */
    fun mudarProxima(proxima: String?) {
        val e = _estado.value ?: return
        val p = proxima?.takeIf { it.isNotBlank() }
        if (p != e.proxima) mudar(e.copy(proxima = p))
    }

    /** Pára o descanso sem som nem notificação de fim. */
    fun saltar() {
        relogio?.cancel(); relogio = null
        _estado.value = null
        guardar(null)
        servico.cancelarAlarme()
        servico.esconderContagem()
    }

    /**
     * A app ficou visível / deixou de estar (ligado ao ProcessLifecycleOwner na BigornaApp; a UI não precisa
     * de chamar). Visível: fecha as notificações de descanso. Em segundo plano: mostra a contagem.
     */
    fun appVisivel(visivel: Boolean) {
        this.visivel = visivel
        if (visivel) {
            servico.esconderContagem()
            servico.esconderFim()
            // Um descanso que acabou enquanto o processo estava congelado termina agora.
            _estado.value?.let { if (it.fim <= agora()) terminar() }
        } else {
            atualizarNotificacao()
        }
    }

    /** Android 13+ sem permissão de notificações: a UI deve pedi-la ao iniciar o descanso se `def.notif`. */
    fun precisaPermissaoNotificacoes(): Boolean = servico.precisaPermissao()

    /** O fim é exato? (Android 12+ precisa de "Alarmes e lembretes"; sem isso o fim pode atrasar uns segundos.) */
    fun alarmeExato(): Boolean = servico.podeAlarmeExato()

    /** Intent para o utilizador autorizar alarmes exatos (Android 12+), ou null. */
    fun intentAlarmeExato() = servico.intentAlarmesExatos()

    /** Chamado pelo [DescansoRecetor]. */
    internal fun aoReceber(acao: String) {
        when (acao) {
            DescansoServico.ACAO_MAIS15 -> ajustar(15)
            DescansoServico.ACAO_SALTAR -> saltar()
            DescansoServico.ACAO_FIM -> {
                val e = _estado.value ?: return
                // Alarme antigo (o fim foi adiado entretanto): reagenda.
                if (e.fim - agora() > TOLERANCIA_MS) servico.agendarAlarme(e.fim) else terminar()
            }
        }
    }

    // =====================================================================================================
    // Interno
    // =====================================================================================================

    private fun agora() = System.currentTimeMillis()

    private fun mudar(e: EstadoDescanso) {
        _estado.value = e
        guardar(e)
        servico.agendarAlarme(e.fim)
        armarRelogio(e)
        atualizarNotificacao()
    }

    /** Temporizador interno (funciona enquanto o processo não estiver congelado; o alarme cobre o resto). */
    private fun armarRelogio(e: EstadoDescanso) {
        relogio?.cancel()
        relogio = escopo.launch {
            delay((e.fim - agora()).coerceAtLeast(0L))
            if (_estado.value == e) terminar()
        }
    }

    private fun atualizarNotificacao() {
        val e = _estado.value
        if (e == null || visivel || !defs().notif) servico.esconderContagem()
        else servico.mostrarContagem(e)
    }

    private fun terminar() {
        val e = _estado.value ?: return
        relogio?.cancel(); relogio = null
        _estado.value = null
        guardar(null)
        servico.cancelarAlarme()
        servico.esconderContagem()
        val d = defs()
        if (visivel) {
            if (d.som) avisos.bip()
            if (d.vibrar) avisos.vibrar(Avisos.PADRAO_DESCANSO, alarme = true)
            _terminou.tryEmit(Unit)
            return
        }
        // Segundo plano: o canal toca e vibra quando ambos estão ligados; senão notificação silenciosa e
        // só a parte ligada é feita à mão.
        val canalCompleto = d.som && d.vibrar
        val mostrada = d.notif && servico.mostrarFim(e.proxima, silenciosa = !canalCompleto)
        if (!mostrada || !canalCompleto) {
            if (d.som) avisos.bip()
            if (d.vibrar) avisos.vibrar(Avisos.PADRAO_DESCANSO, alarme = true)
        }
    }

    // ---- definições (com cópia local para quando a app arranca só por causa do alarme) ----

    private fun defs(): Definicoes {
        val d = runCatching { definicoes() }.getOrNull()
        if (d != null) return d
        return Definicoes(
            som = prefs.getBoolean(K_SOM, true),
            vibrar = prefs.getBoolean(K_VIBRAR, true),
            notif = prefs.getBoolean(K_NOTIF, true),
        )
    }

    private fun lembrarDefinicoes() {
        val d = runCatching { definicoes() }.getOrNull() ?: return
        prefs.edit().putBoolean(K_SOM, d.som).putBoolean(K_VIBRAR, d.vibrar).putBoolean(K_NOTIF, d.notif).apply()
    }

    // ---- persistência ----

    private fun guardar(e: EstadoDescanso?) {
        val ed = prefs.edit()
        if (e == null) ed.remove(K_FIM).remove(K_TOTAL).remove(K_PROXIMA)
        else ed.putLong(K_FIM, e.fim).putInt(K_TOTAL, e.total).putString(K_PROXIMA, e.proxima)
        ed.apply()
    }

    /** Repõe um descanso guardado (processo recriado). Descansos que acabaram há muito são descartados. */
    private fun repor() {
        val fim = prefs.getLong(K_FIM, 0L)
        if (fim <= 0L) return
        val total = prefs.getInt(K_TOTAL, 0)
        if (total <= 0 || fim < agora() - MAX_ATRASO_REPOR_MS) {
            guardar(null)
            servico.cancelarAlarme()
            servico.esconderContagem()
            return
        }
        val e = EstadoDescanso(fim, total, prefs.getString(K_PROXIMA, null))
        _estado.value = e
        if (fim > agora()) {
            servico.agendarAlarme(fim)
            armarRelogio(e)
        } else {
            // Já passou: normalmente o alarme (que recriou o processo) ou appVisivel(true) terminam-no logo;
            // dá-lhes um instante para decidirem se a app está visível, e termina na mesma se ninguém o fizer.
            relogio = escopo.launch {
                delay(1_500L)
                if (_estado.value == e) terminar()
            }
        }
    }

    private companion object {
        const val TOLERANCIA_MS = 1_000L
        /** Um descanso que acabou há mais de 1 min quando o processo renasce é esquecido sem avisar. */
        const val MAX_ATRASO_REPOR_MS = 60_000L
        const val K_FIM = "fim"
        const val K_TOTAL = "total"
        const val K_PROXIMA = "proxima"
        const val K_SOM = "som"
        const val K_VIBRAR = "vibrar"
        const val K_NOTIF = "notif"
    }
}
