package pt.bigorna.app.ui.exercicios

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.comp.CampoTexto
import pt.bigorna.app.ui.comp.FolhaBigorna
import pt.bigorna.app.ui.comp.RodapeFolha
import pt.bigorna.app.ui.comp.Seletor
import pt.bigorna.core.biblioteca.Biblioteca
import pt.bigorna.core.biblioteca.TiposEx
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.TipoEx
import pt.bigorna.core.util.Constantes
import pt.bigorna.core.util.Ids
import pt.bigorna.core.util.Num

/** Aviso ao guardar um exercício sem nome. */
private const val SEM_NOME = "Dá um nome ao exercício"

/**
 * Formulário de exercício (spec 02 §7.2): "Novo exercício" / "Editar exercício"; Nome (máx. 80), Músculo principal
 * (Peito), Equipamento (Halteres), Peso corporal no volume (Não conta), O que registas (Peso e repetições).
 * Grava com `vm.gravarExercicio` e chama [onGuardado] com o exercício gravado (depois de a folha fechar).
 *
 * @param existente exercício a editar (próprio) ou null para criar um novo (`c-{uid}`).
 */
@Composable
fun FormularioExercicio(
    vm: AppViewModel,
    existente: Exercicio?,
    onGuardado: (Exercicio) -> Unit = {},
    onFechar: () -> Unit,
) {
    var nome by rememberSaveable { mutableStateOf(existente?.nome.orEmpty()) }
    var grupo by rememberSaveable { mutableStateOf(existente?.grupo?.takeIf { it.isNotEmpty() } ?: "Peito") }
    var equip by rememberSaveable { mutableStateOf(existente?.equip?.takeIf { it.isNotEmpty() } ?: "Halteres") }
    var pct by rememberSaveable { mutableStateOf(existente?.pctCorp ?: 0.0) }
    var tipo by rememberSaveable { mutableStateOf(existente?.tipo ?: TipoEx.KG) }
    val opcoesPct = remember(existente) {
        val base = Constantes.PCT_CORPORAL_OPCOES
        val v = existente?.pctCorp
        if (v == null || base.any { it.first == v }) base else listOf(v to "${Num.fmtN(v * 100, 0)}%") + base
    }
    val grupos = remember(grupo) { if (grupo in Biblioteca.GRUPOS) Biblioteca.GRUPOS else Biblioteca.GRUPOS + grupo }
    val equips = remember(equip) { if (equip in Biblioteca.EQUIPAMENTOS) Biblioteca.EQUIPAMENTOS else Biblioteca.EQUIPAMENTOS + equip }

    FolhaBigorna(onFechar = onFechar, titulo = if (existente == null) "Novo exercício" else "Editar exercício") {
        CampoTexto(
            valor = nome,
            onValor = { nome = it },
            rotulo = "Nome",
            maximo = Constantes.MAX_NOME_EX,
            teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        )
        Seletor(grupo, grupos, { it }, { grupo = it }, rotulo = "Músculo principal")
        Seletor(equip, equips, { it }, { equip = it }, rotulo = "Equipamento")
        Seletor(
            valor = opcoesPct.firstOrNull { it.first == pct } ?: opcoesPct.first(),
            opcoes = opcoesPct,
            texto = { it.second },
            onEscolher = { pct = it.first },
            rotulo = "Peso corporal no volume",
        )
        Seletor(tipo, TipoEx.entries, { TiposEx.nome(it) }, { tipo = it }, rotulo = "O que registas")
        RodapeFolha {
            BotaoTexto("Cancelar", onClick = { fechar() })
            BotaoPrimario("Guardar", onClick = {
                val n = nome.trim()
                if (n.isEmpty()) {
                    vm.aviso(SEM_NOME)
                } else {
                    val ex = (existente ?: Exercicio(id = Ids.exercicio())).copy(
                        nome = n, grupo = grupo, equip = equip, pctCorp = pct, tipo = tipo, base = false,
                    )
                    vm.gravarExercicio(ex)
                    fechar { onGuardado(ex) }
                }
            })
        }
    }
}
