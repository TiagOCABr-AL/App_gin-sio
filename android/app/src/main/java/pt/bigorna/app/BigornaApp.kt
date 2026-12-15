package pt.bigorna.app

import android.app.Application
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings
import pt.bigorna.app.dados.Contentor
import pt.bigorna.app.servico.DescansoServico

/**
 * Application da BIGorna.
 *
 * Em `onCreate`, por esta ordem:
 * 1. configura o Firestore com **cache persistente de tamanho ilimitado** (a app funciona sem rede e nunca
 *    perde dados locais por limpeza da cache) — tem de ser antes de qualquer outro uso do Firestore;
 * 2. cria os canais de notificação do descanso;
 * 3. cria o [contentor] (repositório, contas, descanso, avisos);
 * 4. liga o ciclo de vida do processo: app visível/escondida → [pt.bigorna.app.servico.Descanso.appVisivel];
 *    ao ir para segundo plano envia já o treino em curso pendente (o processo pode ser morto a seguir).
 *
 * O Firebase em si é inicializado automaticamente (FirebaseInitProvider) a partir de `app/google-services.json`.
 */
class BigornaApp : Application() {

    /** Dependências da app. Ver [Contentor]. */
    lateinit var contentor: Contentor
        private set

    override fun onCreate() {
        super.onCreate()
        configurarFirestore()
        DescansoServico.criarCanais(this)
        contentor = Contentor(this)

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                contentor.descanso.appVisivel(true)
            }

            override fun onStop(owner: LifecycleOwner) {
                contentor.firestoreRepositorio.descarregar()
                contentor.descanso.appVisivel(false)
            }
        })
    }

    private fun configurarFirestore() {
        try {
            FirebaseFirestore.getInstance().firestoreSettings = FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(
                    PersistentCacheSettings.newBuilder()
                        .setSizeBytes(FirebaseFirestoreSettings.CACHE_SIZE_UNLIMITED)
                        .build(),
                )
                .build()
        } catch (e: IllegalStateException) {
            // Só acontece se o Firestore já tiver sido usado antes daqui; fica com a configuração por defeito
            // (que também é persistente, com limite de 100 MB).
            Log.w("BigornaApp", "Firestore já iniciado; configuração da cache ignorada", e)
        }
    }
}
