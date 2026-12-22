package pt.bigorna.app.servico

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import pt.bigorna.core.modelo.Definicoes
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Som e vibração da app.
 *
 * - [bip]: 3 bips de 880 Hz, ganho 0,25, 180 ms cada, aos 0 / 0,35 / 0,7 s (igual à app web). Gerado com
 *   [AudioTrack] em modo estático (frequência exata, ao contrário do ToneGenerator); pede foco de áudio
 *   "transitório com redução" para baixar a música por instantes em vez de a parar.
 * - [vibrar]: padrões no formato da web (`navigator.vibrate`: ligado, parado, ligado, …).
 * - [recorde] e [fimDescanso] respeitam as definições (`som`, `vibrar`); [bip] e [vibrar] não.
 *
 * Seguro de chamar de qualquer thread; nunca lança exceções (falhas de áudio/vibração são ignoradas).
 *
 * @param definicoes definições atuais, ou null se ainda não carregadas (usa os valores por defeito).
 */
class Avisos(
    contexto: Context,
    private val definicoes: () -> Definicoes?,
) {
    private val app = contexto.applicationContext
    private val principal = Handler(Looper.getMainLooper())

    private val vibrador: Vibrator? by lazy {
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) app.getSystemService(VibratorManager::class.java)?.defaultVibrator
            else app.getSystemService(Vibrator::class.java)
        }.getOrNull()
    }

    private val audio: AudioManager? by lazy { app.getSystemService(AudioManager::class.java) }

    private val atributosSom: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /** PCM mono 16 bits dos 3 bips (calculado uma vez). */
    private val amostras: ShortArray by lazy { gerarBips() }

    /** Vibração de recorde ([PADRAO_RECORDE]) se a definição "vibrar" estiver ligada. */
    fun recorde() {
        if (def().vibrar) vibrar(PADRAO_RECORDE, alarme = false)
    }

    /** Som e vibração de fim de descanso, conforme as definições. */
    fun fimDescanso() {
        val d = def()
        if (d.som) bip()
        if (d.vibrar) vibrar(PADRAO_DESCANSO, alarme = true)
    }

    /**
     * Vibra com um padrão no formato da web: [ligado, parado, ligado, …] em ms.
     * @param alarme true usa atributos de alarme (vibra mesmo com a app em segundo plano em mais aparelhos).
     */
    fun vibrar(padrao: LongArray, alarme: Boolean = false) {
        if (padrao.isEmpty()) return
        semFalhas {
            val v = vibrador ?: return
            if (!v.hasVibrator()) return
            // Android começa com uma pausa: [0, ligado, parado, ligado, …]
            val efeito = VibrationEffect.createWaveform(longArrayOf(0L) + padrao, -1)
            if (Build.VERSION.SDK_INT >= 33) {
                val uso = if (alarme) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_NOTIFICATION
                v.vibrate(efeito, VibrationAttributes.createForUsage(uso))
            } else {
                val uso = if (alarme) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION
                @Suppress("DEPRECATION")
                v.vibrate(efeito, AudioAttributes.Builder().setUsage(uso).build())
            }
        }
    }

    /** Toca os 3 bips (ignora a definição "som"). */
    fun bip() {
        semFalhas {
            val dados = amostras
            val pista = AudioTrack.Builder()
                .setAudioAttributes(atributosSom)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(TAXA)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(dados.size * 2)
                .build()
            if (pista.write(dados, 0, dados.size) != dados.size) { pista.release(); return }
            val foco = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(atributosSom)
                .build()
            semFalhas { audio?.requestAudioFocus(foco) }
            pista.play()
            principal.postDelayed({
                semFalhas { pista.stop() }
                semFalhas { pista.release() }
                semFalhas { audio?.abandonAudioFocusRequest(foco) }
            }, DURACAO_MS + 150L)
        }
    }

    private fun def(): Definicoes = runCatching { definicoes() }.getOrNull() ?: Definicoes()

    companion object {
        /** Vibração de recorde (web). */
        val PADRAO_RECORDE = longArrayOf(60, 40, 60, 40, 120)
        /** Vibração de fim de descanso (web). */
        val PADRAO_DESCANSO = longArrayOf(300, 150, 300)

        private const val TAXA = 44_100
        private const val FREQ = 880.0
        private const val GANHO = 0.25
        private const val BIP_MS = 180
        private val INICIOS_MS = intArrayOf(0, 350, 700)
        private const val DURACAO_MS = 700L + BIP_MS
        /** Rampa de entrada/saída para evitar estalidos. */
        private const val RAMPA_MS = 5

        private fun gerarBips(): ShortArray {
            val total = (TAXA * DURACAO_MS / 1000).toInt()
            val out = ShortArray(total)
            val porBip = TAXA * BIP_MS / 1000
            val rampa = TAXA * RAMPA_MS / 1000
            for (inicioMs in INICIOS_MS) {
                val i0 = TAXA * inicioMs / 1000
                for (k in 0 until porBip) {
                    val i = i0 + k
                    if (i >= total) break
                    val env = min(1.0, min(k.toDouble() / rampa, (porBip - k).toDouble() / rampa))
                    out[i] = (sin(2 * PI * FREQ * k / TAXA) * GANHO * env * Short.MAX_VALUE).toInt().toShort()
                }
            }
            return out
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
