package pt.bigorna.app.servico

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import pt.bigorna.app.BigornaApp
import pt.bigorna.app.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Notificações e alarme do temporizador de descanso (a lógica está em [Descanso]).
 *
 * **Porque não um foreground service.** Um descanso dura tipicamente 30 s a 5 min:
 * - `shortService` tem limite de ~3 min (o sistema pára-o e pode dar ANR) — não serve para descansos de 5 min;
 * - `specialUse` exige justificação na Play Store e um serviço sempre vivo só para mostrar uma contagem;
 * - nada disto é preciso: a contagem na notificação é desenhada pelo próprio sistema
 *   (`setUsesChronometer` + `setChronometerCountDown`), por isso não é preciso atualizar a notificação a cada
 *   segundo nem manter o processo acordado. O fim é garantido por um alarme do [AlarmManager] que acorda a app
 *   (mesmo que o processo tenha sido morto ou congelado) e entrega a [DescansoRecetor], que toca, vibra e mostra
 *   "Descanso terminado".
 *
 * **Alarme exato.** Usa `setExactAndAllowWhileIdle` quando [AlarmManager.canScheduleExactAlarms] (permissão
 * `SCHEDULE_EXACT_ALARM`, que o utilizador pode conceder; não se usa `USE_EXACT_ALARM`, reservado pela Play Store
 * a apps de despertador/calendário). Sem essa permissão usa `setAndAllowWhileIdle` (pode atrasar uns segundos em
 * Doze, mas com o telemóvel em uso no ginásio raramente acontece). Com a app em primeiro plano o fim é dado por
 * um temporizador interno, não pelo alarme.
 */
class DescansoServico(contexto: Context) {
    private val app = contexto.applicationContext
    private val gestor = NotificationManagerCompat.from(app)
    private val alarmes: AlarmManager? = app.getSystemService(AlarmManager::class.java)

    /** Pode mostrar notificações (permissão concedida e notificações da app ligadas)? */
    fun podeNotificar(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return gestor.areNotificationsEnabled()
    }

    /** Android 13+ e a permissão de notificações ainda não foi concedida (a UI deve pedi-la). */
    fun precisaPermissao(): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    /** Pode agendar alarmes exatos? (Android < 12: sempre.) */
    fun podeAlarmeExato(): Boolean =
        Build.VERSION.SDK_INT < 31 || runCatching { alarmes?.canScheduleExactAlarms() == true }.getOrDefault(false)

    /** Intent para o ecrã de sistema onde se autoriza "Alarmes e lembretes" (Android 12+), ou null. */
    fun intentAlarmesExatos(): Intent? =
        if (Build.VERSION.SDK_INT >= 31) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + app.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else null

    // ---- notificação contínua ----

    /** Mostra (ou atualiza) a contagem. Silenciosa; desaparece sozinha no fim. */
    @SuppressLint("MissingPermission")
    fun mostrarContagem(e: EstadoDescanso, agora: Long = System.currentTimeMillis()) {
        if (!podeNotificar()) return
        val fimTexto = app.getString(R.string.notif_descanso_termina, HORA.get()!!.format(Date(e.fim)))
        val texto = if (e.proxima.isNullOrBlank()) fimTexto else fimTexto + "\n" + app.getString(R.string.notif_a_seguir, e.proxima)
        val n = NotificationCompat.Builder(app, CANAL_DESCANSO)
            .setSmallIcon(R.drawable.ic_notificacao)
            .setContentTitle(app.getString(R.string.notif_descanso_titulo))
            .setContentText(fimTexto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setWhen(e.fim)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(abrirApp())
            .setTimeoutAfter((e.fim - agora).coerceAtLeast(0L) + 1_000L)
            .addAction(0, app.getString(R.string.notif_mais15), acao(ACAO_MAIS15))
            .addAction(0, app.getString(R.string.notif_saltar), acao(ACAO_SALTAR))
            .build()
        semFalhas { gestor.notify(TAG, ID_CONTAGEM, n) }
    }

    fun esconderContagem() {
        semFalhas { gestor.cancel(TAG, ID_CONTAGEM) }
    }

    // ---- notificação de fim ----

    /**
     * "Descanso terminado" / "A seguir: …" ou "Bora para a próxima série.".
     * @param silenciosa true quando o som/vibração são tratados à parte (definições com só um dos dois ligado);
     *   false deixa o canal tocar e vibrar [300, 150, 300].
     * @return true se a notificação foi mostrada.
     */
    @SuppressLint("MissingPermission")
    fun mostrarFim(proxima: String?, silenciosa: Boolean): Boolean {
        if (!podeNotificar()) return false
        val texto = if (proxima.isNullOrBlank()) app.getString(R.string.notif_fim_texto) else app.getString(R.string.notif_a_seguir, proxima)
        val n = NotificationCompat.Builder(app, CANAL_FIM)
            .setSmallIcon(R.drawable.ic_notificacao)
            .setContentTitle(app.getString(R.string.notif_fim_titulo))
            .setContentText(texto)
            .setAutoCancel(true)
            .setSilent(silenciosa)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setVibrate(VIBRACAO_CANAL)
            .setContentIntent(abrirApp())
            .setTimeoutAfter(TEMPO_NOTIF_FIM_MS)
            .build()
        return runCatching { gestor.notify(TAG, ID_FIM, n) }.isSuccess
    }

    fun esconderFim() {
        semFalhas { gestor.cancel(TAG, ID_FIM) }
    }

    // ---- alarme ----

    /** Agenda (ou reagenda) o alarme de fim para [fim] (ms, relógio de parede). */
    fun agendarAlarme(fim: Long) {
        val am = alarmes ?: return
        val pi = intentAlarme()
        runCatching {
            if (podeAlarmeExato()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fim, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fim, pi)
        }.onFailure {
            // SecurityException se a permissão de alarmes exatos for retirada entre a verificação e o pedido.
            semFalhas { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fim, pi) }
        }
    }

    fun cancelarAlarme() {
        semFalhas { alarmes?.cancel(intentAlarme()) }
    }

    // ---- intents ----

    private fun intentAlarme(): PendingIntent =
        PendingIntent.getBroadcast(
            app, PEDIDO_FIM,
            Intent(app, DescansoRecetor::class.java).setAction(ACAO_FIM),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun acao(acao: String): PendingIntent =
        PendingIntent.getBroadcast(
            app, if (acao == ACAO_MAIS15) PEDIDO_MAIS15 else PEDIDO_SALTAR,
            Intent(app, DescansoRecetor::class.java).setAction(acao),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Abre a app (a atividade de entrada) no ecrã do treino: extra [EXTRA_ABRIR] = [ABRIR_TREINO]. */
    private fun abrirApp(): PendingIntent {
        val intent = (app.packageManager.getLaunchIntentForPackage(app.packageName) ?: Intent())
            .setPackage(app.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            .putExtra(EXTRA_ABRIR, ABRIR_TREINO)
        return PendingIntent.getActivity(
            app, PEDIDO_ABRIR, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        const val CANAL_DESCANSO = "descanso"
        const val CANAL_FIM = "descanso_fim"
        const val TAG = "descanso"
        const val ID_CONTAGEM = 1
        const val ID_FIM = 2

        /** Extra do Intent que abre a app a partir das notificações; valor [ABRIR_TREINO]. */
        const val EXTRA_ABRIR = "pt.bigorna.app.ABRIR"
        const val ABRIR_TREINO = "treino"

        const val ACAO_MAIS15 = "pt.bigorna.app.descanso.MAIS15"
        const val ACAO_SALTAR = "pt.bigorna.app.descanso.SALTAR"
        const val ACAO_FIM = "pt.bigorna.app.descanso.FIM"

        private const val PEDIDO_FIM = 100
        private const val PEDIDO_MAIS15 = 101
        private const val PEDIDO_SALTAR = 102
        private const val PEDIDO_ABRIR = 103
        private const val TEMPO_NOTIF_FIM_MS = 10 * 60_000L

        /** [0, 300, 150, 300]: pausa inicial + padrão da web. */
        private val VIBRACAO_CANAL = longArrayOf(0, 300, 150, 300)

        private val HORA = ThreadLocal.withInitial { SimpleDateFormat("HH:mm:ss", Locale.forLanguageTag("pt-PT")) }

        /**
         * Cria os canais de notificação (idempotente; chamar em Application.onCreate):
         * - [CANAL_DESCANSO]: contagem, importância baixa, sem som nem vibração;
         * - [CANAL_FIM]: fim do descanso, importância alta (aparece por cima), som por defeito e vibração [300,150,300].
         */
        fun criarCanais(contexto: Context) {
            val nm = contexto.getSystemService(NotificationManager::class.java) ?: return
            val contagem = NotificationChannel(CANAL_DESCANSO, contexto.getString(R.string.canal_descanso_nome), NotificationManager.IMPORTANCE_LOW).apply {
                description = contexto.getString(R.string.canal_descanso_desc)
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            val fim = NotificationChannel(CANAL_FIM, contexto.getString(R.string.canal_fim_nome), NotificationManager.IMPORTANCE_HIGH).apply {
                description = contexto.getString(R.string.canal_fim_desc)
                enableVibration(true)
                vibrationPattern = VIBRACAO_CANAL
                setShowBadge(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            semFalhas { nm.createNotificationChannels(listOf(contagem, fim)) }
        }
    }
}

/**
 * Recebe as ações da notificação ("+15 s", "Saltar") e o alarme de fim. Não exportado: só a própria app lhe
 * envia intents (PendingIntents explícitos). Se o processo tinha sido morto, a Application é recriada e o
 * [Descanso] repõe o descanso guardado antes de tratar a ação.
 */
class DescansoRecetor : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? BigornaApp ?: return
        val acao = intent.action ?: return
        // Dá tempo aos bips (≈0,9 s) antes de o sistema poder congelar o processo.
        val pendente = goAsync()
        try {
            app.contentor.descanso.aoReceber(acao)
        } finally {
            Handler(Looper.getMainLooper()).postDelayed({ semFalhas { pendente.finish() } }, 1_200L)
        }
    }
}

/** Corre [bloco] ignorando falhas (exceto cancelamento de corrotinas). */
private inline fun semFalhas(bloco: () -> Unit) {
    try {
        bloco()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        // ignorado de propósito
    }
}
