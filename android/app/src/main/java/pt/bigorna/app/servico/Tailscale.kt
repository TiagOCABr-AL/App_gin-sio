package pt.bigorna.app.servico

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log

/**
 * Ligar o Tailscale a partir da app, para chegar ao servidor de casa fora da rede de casa.
 *
 * O Tailscale para Android aceita a ação `com.tailscale.ipn.CONNECT_VPN`:
 * - versões atuais: `AutomationActivity` exportada (sem ecrã; liga a VPN e fecha-se) → `startActivity`;
 * - versões antigas: `IPNReceiver` (broadcast explícito) → `sendBroadcast`.
 * Se a VPN já estiver ligada não faz nada. O Android só deixa abrir atividades com a app em primeiro plano, por
 * isso isto só é chamado com a app visível (ver `RepositorioSync.emPrimeiroPlano`).
 *
 * Requer `<queries><package android:name="com.tailscale.ipn"/></queries>` no manifesto (visibilidade de pacotes,
 * Android 11+).
 */
object Tailscale {
    const val PACOTE = "com.tailscale.ipn"
    const val ACAO_LIGAR = "com.tailscale.ipn.CONNECT_VPN"
    private const val RECETOR = "com.tailscale.ipn.IPNReceiver"

    /** true se o Tailscale está instalado. */
    fun instalado(contexto: Context): Boolean = try {
        contexto.packageManager.getPackageInfo(PACOTE, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    } catch (e: RuntimeException) {
        false
    }

    /** Pede ao Tailscale para ligar a VPN. Nunca lança exceções. Devolve true se o pedido foi entregue. */
    fun ligar(contexto: Context): Boolean {
        if (!instalado(contexto)) return false
        try {
            contexto.startActivity(
                Intent(ACAO_LIGAR).setPackage(PACOTE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return true
        } catch (e: ActivityNotFoundException) {
            // versão antiga: só tem o recetor
        } catch (e: RuntimeException) {
            Log.w("Tailscale", "Não foi possível abrir o Tailscale", e)
        }
        return try {
            contexto.sendBroadcast(Intent(ACAO_LIGAR).setClassName(PACOTE, RECETOR))
            true
        } catch (e: RuntimeException) {
            Log.w("Tailscale", "Não foi possível pedir ao Tailscale para ligar", e)
            false
        }
    }
}
