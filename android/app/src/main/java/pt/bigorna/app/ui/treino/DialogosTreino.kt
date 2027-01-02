package pt.bigorna.app.ui.treino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.comp.CaixaOpcao
import pt.bigorna.app.ui.comp.CampoTexto
import pt.bigorna.app.ui.comp.FolhaBigorna
import pt.bigorna.app.ui.comp.RodapeFolha
import pt.bigorna.app.ui.comp.Rotulo
import pt.bigorna.app.ui.progresso.colunas
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.core.util.Constantes
import pt.bigorna.core.util.Num
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Um número de uma linha de números (resumo ao vivo, diálogo "Terminar treino"). */
@Immutable
internal data class Numero(val valor: String, val rotulo: String, val unidade: String? = null, val cor: Color? = null)

/** Largura aproximada de um número, em sp: a letra do valor é de largura fixa (0,6 em), a do rótulo anda pelos 6,8. */
private fun Numero.largura() = maxOf(valor.length * 13.2f + (unidade?.let { (it.length + 1) * 7.3f } ?: 0f), rotulo.length * 6.8f)

/**
 * Linha de números (`.resumo-vivo`): valor Mono 500 22 (unidade 0,55 em sub), rótulo 13 sp sub, separadores
 * verticais de 1 dp. Os números compridos ("1038,5 kg") cabem sempre: ver [colunas].
 */
@Composable
internal fun LinhaNumeros(numeros: List<Numero>, modifier: Modifier = Modifier) {
    val c = Bigorna.cores
    // Margens do ecrã (16 de cada lado) e da caixa do resumo (12 de cada lado).
    val col = colunas(numeros.map { it.largura() }, margens = 56f)
    val estilo = Bigorna.letra.monoRelogio.let { it.copy(fontSize = it.fontSize * col.escala) }
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        numeros.forEachIndexed { k, n ->
            if (k > 0) {
                Box(Modifier.padding(vertical = 2.dp).width(1.dp).fillMaxHeight().background(c.linha))
            }
            Column(Modifier.weight(col.pesos[k]).padding(start = if (k > 0) 12.dp else 0.dp, end = 8.dp)) {
                val texto = remember(n, c) {
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = n.cor ?: c.ink)) { append(n.valor) }
                        if (n.unidade != null) {
                            withStyle(SpanStyle(color = c.sub, fontSize = 0.55.em, fontWeight = FontWeight.Medium)) {
                                append(" " + n.unidade)
                            }
                        }
                    }
                }
                Text(texto, style = estilo, maxLines = 1, softWrap = false)
                Text(n.rotulo, style = Bigorna.tipo.bodySmall, color = c.sub)
            }
        }
    }
}

/**
 * Diálogo "Terminar treino" (spec 02 §5.15 passo 4): números, recordes, aviso ou caixa "Guardar também…", notas,
 * caixa "Atualizar a rotina…", "Continuar a treinar" / "Guardar treino".
 */
@Composable
internal fun FolhaTerminar(
    p: TerminarUi,
    onGuardar: (guardarPreenchidas: Boolean, notas: String, atualizarRotina: Boolean) -> Unit,
    onFechar: () -> Unit,
) {
    val r = p.resumo
    val c = Bigorna.cores
    var preench by remember { mutableStateOf(false) }
    var rotina by remember { mutableStateOf(false) }
    var notas by remember { mutableStateOf("") }
    FolhaBigorna(onFechar = onFechar, titulo = "Terminar treino") {
        val numeros = buildList {
            add(Numero(r.duracao, "duração"))
            add(Numero(Num.fmtKg(r.volume), "kg de volume"))
            add(Numero(r.series.toString(), "séries"))
            if (r.recordes.isNotEmpty()) add(Numero(r.recordes.size.toString(), r.rotuloRecordes, cor = c.ouroT))
        }
        LinhaNumeros(numeros, Modifier.padding(top = 8.dp, bottom = 8.dp))
        r.textoRecordes?.let {
            Text(it, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 8.dp))
        }
        r.aviso?.let {
            Text(it, style = Bigorna.tipo.bodyMedium, color = c.sub, modifier = Modifier.padding(top = 8.dp))
        }
        r.checkPreench?.let {
            CaixaOpcao(it, preench, { v -> preench = v }, Modifier.padding(top = 8.dp))
        }
        CampoTexto(
            valor = notas,
            onValor = { notas = it },
            rotulo = "Notas do treino",
            placeholder = "Como correu?",
            linhas = 2,
            maximo = Constantes.MAX_TEXTO * 5,
            teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        r.checkRotina?.let {
            CaixaOpcao(it, rotina, { v -> rotina = v }, Modifier.padding(top = 8.dp))
        }
        RodapeFolha {
            BotaoTexto("Continuar a treinar", onClick = { fechar() })
            BotaoPrimario("Guardar treino", onClick = { fechar { onGuardar(preench, notas, rotina) } })
        }
    }
}

/**
 * Escolha do "Início" de um treino passado (data + hora locais). [inicio] em ms; devolve o novo início em ms.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FolhaInicio(inicio: Long, onEscolher: (Long) -> Unit, onFechar: () -> Unit) {
    val zona = remember { ZoneId.systemDefault() }
    val local = remember(inicio) { Instant.ofEpochMilli(inicio).atZone(zona) }
    val data = rememberDatePickerState(
        initialSelectedDateMillis = local.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    val hora = rememberTimePickerState(local.hour, local.minute, is24Hour = true)
    val c = Bigorna.cores
    FolhaBigorna(onFechar = onFechar, titulo = "Início") {
        DatePicker(
            state = data,
            title = null,
            headline = null,
            showModeToggle = false,
            colors = DatePickerDefaults.colors(
                containerColor = c.sup,
                selectedDayContainerColor = c.acc,
                selectedDayContentColor = c.accInk,
                todayDateBorderColor = c.acc,
                todayContentColor = c.acc,
            ),
        )
        Rotulo("Hora")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            TimeInput(
                state = hora,
                colors = TimePickerDefaults.colors(
                    timeSelectorSelectedContainerColor = c.accF,
                    timeSelectorSelectedContentColor = c.ink,
                    timeSelectorUnselectedContainerColor = c.sup2,
                    timeSelectorUnselectedContentColor = c.ink,
                ),
            )
        }
        RodapeFolha {
            BotaoTexto("Cancelar", onClick = { fechar() })
            BotaoPrimario("Guardar", onClick = {
                val dia = data.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    ?: local.toLocalDate()
                val novo = LocalDate.from(dia).atTime(LocalTime.of(hora.hour, hora.minute)).atZone(zona).toInstant().toEpochMilli()
                fechar { onEscolher(novo) }
            })
        }
    }
}
