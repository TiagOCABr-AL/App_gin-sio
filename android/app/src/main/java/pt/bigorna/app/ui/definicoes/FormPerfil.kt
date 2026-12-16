package pt.bigorna.app.ui.definicoes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import java.time.LocalDate
import java.time.Period
import pt.bigorna.app.ui.comp.AspetoNumero
import pt.bigorna.app.ui.comp.CampoNumero
import pt.bigorna.app.ui.comp.CampoTexto
import pt.bigorna.app.ui.comp.Rotulo
import pt.bigorna.app.ui.comp.Seletor
import pt.bigorna.app.ui.progresso.CampoData
import pt.bigorna.core.modelo.Perfil
import pt.bigorna.core.util.Num

/** Opções dos seletores do perfil (spec 03 §11.1); "" = "Não indicar". */
internal object OpcoesPerfil {
    val SEXO = listOf("", "Feminino", "Masculino", "Outro", "Prefiro não dizer")
    val OBJETIVO = listOf(
        "", "Ganhar força", "Ganhar massa muscular", "Perder gordura", "Melhorar a resistência", "Manter a forma e a saúde",
    )
    val EXPERIENCIA = listOf("", "Iniciante (menos de 1 ano)", "Intermédio (1 a 3 anos)", "Avançado (mais de 3 anos)")
    const val ALTURA_INVALIDA = "A altura deve estar entre 50 e 260 cm"
}

/**
 * Estado do formulário do perfil (partilhado por Perfil e Bem-vindo). Criar com `remember(conta.uid) { EstadoFormPerfil(perfil) }`.
 */
@Stable
class EstadoFormPerfil(p: Perfil) {
    var nome by mutableStateOf(p.nome.orEmpty())
    var sexo by mutableStateOf(p.sexo.orEmpty())
    var nascimento by mutableStateOf(p.nascimento?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
    var altura by mutableStateOf(p.altura?.let { Num.fmtN(it, 1) }.orEmpty())
    var objetivo by mutableStateOf(p.objetivo.orEmpty())
    var experiencia by mutableStateOf(p.experiencia.orEmpty())

    /** Idade em anos completos, ou null (fora de 0–129). */
    val idade: Int?
        get() = nascimento?.let { Period.between(it, LocalDate.now()).years }?.takeIf { it in 0..129 }

    /** O perfil a gravar, ou a mensagem de erro (altura fora de 50–260). */
    fun perfil(): Result<Perfil> {
        val alt = Num.ler(altura)
        if (altura.isNotBlank() && (alt == null || alt < 50 || alt > 260)) {
            return Result.failure(IllegalArgumentException(OpcoesPerfil.ALTURA_INVALIDA))
        }
        return Result.success(
            Perfil(
                nome = nome.trim().take(60).ifEmpty { null },
                sexo = sexo.ifEmpty { null },
                nascimento = nascimento?.toString(),
                objetivo = objetivo.ifEmpty { null },
                experiencia = experiencia.ifEmpty { null },
                altura = alt?.let { Num.arredondar(it * 10) / 10 },
            ),
        )
    }
}

private fun textoOpcao(v: String) = v.ifEmpty { "Não indicar" }

/** Formulário "Sobre ti" (spec 03 §11.1). */
@Composable
internal fun FormPerfil(f: EstadoFormPerfil, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        CampoTexto(
            valor = f.nome,
            onValor = { f.nome = it },
            rotulo = "Nome",
            placeholder = "Como queres ser tratada/o",
            maximo = 60,
            teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
        )
        Seletor(f.sexo, (OpcoesPerfil.SEXO + f.sexo).distinct(), ::textoOpcao, { f.sexo = it }, rotulo = "Sexo")
        val idade = f.idade
        CampoData(
            valor = f.nascimento,
            onValor = { f.nascimento = it },
            rotulo = "Data de nascimento" + if (idade != null) " ($idade anos)" else "",
            maximo = LocalDate.now(),
        )
        Rotulo("Altura (cm)")
        CampoNumero(
            valor = f.altura,
            onValor = { f.altura = it },
            aspeto = AspetoNumero.Formulario,
            descricao = "Altura (cm)",
            maximo = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        Seletor(f.objetivo, (OpcoesPerfil.OBJETIVO + f.objetivo).distinct(), ::textoOpcao, { f.objetivo = it }, rotulo = "Objetivo principal")
        Seletor(
            f.experiencia, (OpcoesPerfil.EXPERIENCIA + f.experiencia).distinct(), ::textoOpcao, { f.experiencia = it },
            rotulo = "Experiência de treino",
        )
    }
}
