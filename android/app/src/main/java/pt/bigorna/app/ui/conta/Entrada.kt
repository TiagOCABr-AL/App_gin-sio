package pt.bigorna.app.ui.conta

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.comp.BotaoIcone
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.CaixaDica
import pt.bigorna.app.ui.comp.CampoSenha
import pt.bigorna.app.ui.comp.CampoTexto
import pt.bigorna.app.ui.comp.DicaCampo
import pt.bigorna.app.ui.comp.Logo
import pt.bigorna.app.ui.comp.MarcaEstilo
import pt.bigorna.app.ui.comp.SimboloBigorna
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.fundoBigorna
import pt.bigorna.core.dados.EstadoRegistos
import pt.bigorna.core.dados.Sessao

private val NOME_VALIDO = Regex("^[a-z0-9._-]{3,30}$")
private val URL_PLAUSIVEL = Regex("^https?://[^\\s/]+.*$", RegexOption.IGNORE_CASE)

/** Normaliza o endereço escrito: sem espaços, sem "/" no fim, com "https://" se não tiver esquema. */
internal fun normalizarServidor(t: String): String {
    val s = t.trim().trimEnd('/')
    if (s.isEmpty()) return s
    return if (s.startsWith("http://", true) || s.startsWith("https://", true)) s else "https://$s"
}

/**
 * Ecrã "Entrar / Criar conta" (spec 03 §11.5, maquetas `entrar-sem-separador` e `contas-criar`), com o campo
 * "Endereço do servidor" do servidor de casa por cima do nome e da palavra-passe.
 */
@Composable
fun EcraEntrada(vm: AppViewModel) {
    val c = Bigorna.cores
    val contas = vm.contas
    val servidorAtual by contas.servidor.collectAsStateWithLifecycle()
    val aviso by contas.aviso.collectAsStateWithLifecycle()
    val foco = LocalFocusManager.current

    var servidor by rememberSaveable { mutableStateOf(servidorAtual) }
    var nome by rememberSaveable { mutableStateOf("") }
    var senha by rememberSaveable { mutableStateOf("") }
    var repete by rememberSaveable { mutableStateOf("") }
    var criar by rememberSaveable { mutableStateOf(false) }
    var erro by remember { mutableStateOf<String?>(null) }
    var aEsperar by remember { mutableStateOf(false) }
    var registos by remember { mutableStateOf<EstadoRegistos?>(null) }

    // Estado dos registos (primeira conta? registos abertos?) do servidor indicado; espera que se pare de escrever.
    val alvo = normalizarServidor(servidor)
    LaunchedEffect(alvo) {
        if (!URL_PLAUSIVEL.matches(alvo)) return@LaunchedEffect
        if (alvo != servidorAtual) {
            delay(900)
            contas.definirServidor(alvo)
        }
        registos = try {
            contas.estadoRegistos().getOrNull()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    val primeira = registos?.primeira == true
    val abertos = registos?.abertos != false
    val modoCriar = primeira || (criar && abertos)

    fun submeter() {
        if (aEsperar) return
        erro = null
        contas.esquecerAviso()
        val n = nome.trim().lowercase()
        val url = normalizarServidor(servidor)
        when {
            !URL_PLAUSIVEL.matches(url) -> { erro = "Escreve o endereço do servidor."; return }
            n.isEmpty() || senha.isEmpty() -> { erro = "Preenche o nome de utilizador e a palavra-passe."; return }
            modoCriar && !NOME_VALIDO.matches(n) -> {
                erro = "O nome de utilizador deve ter 3 a 30 caracteres: letras sem acentos, números, ponto, hífen ou _."
                return
            }
            modoCriar && senha.length < 8 -> { erro = "A palavra-passe tem de ter pelo menos 8 caracteres."; return }
            modoCriar && senha != repete -> { erro = "As duas palavras-passe não são iguais."; return }
        }
        if (url != servidorAtual) contas.definirServidor(url)
        foco.clearFocus()
        aEsperar = true
        if (modoCriar) {
            vm.lancar({ registar(n, senha) }) { r ->
                aEsperar = false
                r.onSuccess { irParaBemVindo(vm) }
                    .onFailure { erro = it.message?.takeIf { m -> m.isNotBlank() } ?: "Não foi possível entrar." }
            }
        } else {
            vm.lancar({ entrar(n, senha) }) { r ->
                aEsperar = false
                r.onFailure { erro = it.message?.takeIf { m -> m.isNotBlank() } ?: "Não foi possível entrar." }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .fundoBigorna()
            .systemBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            SimboloBigorna(tamanho = 64.dp)
            Logo(
                estilo = MarcaEstilo.Archivo,
                tamanhoTexto = Bigorna.letra.marca.copy(fontSize = 30.sp, lineHeight = 36.sp),
                modifier = Modifier.padding(top = 20.dp, bottom = 12.dp),
            )

            Column(Modifier.fillMaxWidth()) {
                aviso?.let { a ->
                    CaixaDica(a, Modifier.padding(top = 8.dp)) {
                        BotaoIcone(Icons.Filled.Close, "Dispensar", onClick = { contas.esquecerAviso() }, tamanhoIcone = 18.dp)
                    }
                }
                if (modoCriar) {
                    val intro = when {
                        primeira -> "Ainda não há contas. Esta será a conta principal: fica com todos os treinos que já estão na aplicação e pode gerir as contas dos outros."
                        else -> null
                    }
                    if (intro != null) {
                        Text(intro, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 12.dp))
                    }
                }
                if (criar && !abertos && !primeira) {
                    Text(
                        "A criação de contas novas está fechada. Pede a quem gere a BIGorna para a abrir.",
                        style = Bigorna.tipo.bodyMedium,
                        color = c.sub,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }

                CampoTexto(
                    valor = servidor,
                    onValor = { servidor = it },
                    rotulo = "Endereço do servidor",
                    placeholder = "https://bxtjservidor.….ts.net",
                    teclado = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                )
                CampoTexto(
                    valor = nome,
                    onValor = { nome = it; erro = null },
                    rotulo = "Nome de utilizador",
                    maximo = 30,
                    teclado = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Next,
                    ),
                )
                if (modoCriar) {
                    DicaCampo("3 a 30 caracteres: letras sem acentos, números, ponto, hífen ou _. É com ele que entras.")
                }
                CampoSenha(
                    valor = senha,
                    onValor = { senha = it; erro = null },
                    rotulo = "Palavra-passe",
                    teclado = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = if (modoCriar) ImeAction.Next else ImeAction.Done,
                    ),
                    acoesTeclado = KeyboardActions(onDone = { submeter() }),
                )
                if (modoCriar) {
                    DicaCampo("Pelo menos 8 caracteres. Uma frase curta é mais fácil de lembrar e mais segura.")
                    CampoSenha(
                        valor = repete,
                        onValor = { repete = it; erro = null },
                        rotulo = "Repete a palavra-passe",
                        acoesTeclado = KeyboardActions(onDone = { submeter() }),
                    )
                }

                BotaoPrimario(
                    texto = if (modoCriar) "Criar conta" else "Entrar",
                    onClick = { submeter() },
                    ativo = !aEsperar,
                    larga = true,
                    altura = 48.dp,
                    modifier = Modifier.padding(top = 24.dp),
                )
                erro?.let {
                    Text(
                        it,
                        style = Bigorna.tipo.bodyMedium,
                        color = c.perigo,
                        modifier = Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            }

            // Trocar de modo (sem separador): "Ainda não tens conta? Criar conta" / "Já tens conta? Entrar".
            if (!primeira && (abertos || criar)) {
                Row(
                    Modifier.padding(top = 40.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        if (modoCriar || criar) "Já tens conta?" else "Ainda não tens conta?",
                        style = Bigorna.tipo.bodyLarge,
                        color = c.sub,
                    )
                    Text(
                        if (modoCriar || criar) "Entrar" else "Criar conta",
                        style = Bigorna.tipo.bodyLarge.copy(fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline),
                        color = c.acc,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clickable(role = Role.Button) { criar = !criar; erro = null }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                    )
                }
            }
        }
    }
}

/**
 * Depois de criar a conta, abre o Bem-vindo. O AppViewModel recomeça a navegação no Treino quando a sessão fica
 * ativa; espera-se por isso e só depois se troca para o Bem-vindo.
 */
private fun irParaBemVindo(vm: AppViewModel) {
    vm.viewModelScope.launch {
        withTimeoutOrNull(5_000) { vm.sessao.first { it is Sessao.Ativa } } ?: return@launch
        delay(300)
        if (vm.sessao.value is Sessao.Ativa) vm.nav.reiniciar(Rota.BemVindo)
    }
}
