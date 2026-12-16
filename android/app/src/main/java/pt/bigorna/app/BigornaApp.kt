package pt.bigorna.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import pt.bigorna.app.dados.Contentor
import pt.bigorna.app.servico.DescansoServico

/**
 * Application da BIGorna.
 *
 * Em `onCreate`, por esta ordem:
 * 1. cria os canais de notificação do descanso;
 * 2. cria o [contentor] (contas e repositório do servidor de casa, descanso, avisos); a sessão guardada é lida
 *    logo e, se existir, a app abre com os dados locais mesmo sem rede;
 * 3. liga o ciclo de vida do processo (ProcessLifecycleOwner):
 *    - app visível → ligação ao vivo ao servidor (liga o Tailscale se o servidor não responder) e
 *      [pt.bigorna.app.servico.Descanso.appVisivel];
 *    - app escondida → grava já tudo no telemóvel, envia o treino em curso pendente (o processo pode ser morto a
 *      seguir) e fecha a ligação ao vivo (sem gastar bateria em segundo plano).
 */
class BigornaApp : Application() {

    /** Dependências da app. Ver [Contentor]. */
    lateinit var contentor: Contentor
        private set

    override fun onCreate() {
        super.onCreate()
        DescansoServico.criarCanais(this)
        contentor = Contentor(this)

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                contentor.aoAbrir()
            }

            override fun onStop(owner: LifecycleOwner) {
                contentor.aoFechar()
            }
        })
    }
}
